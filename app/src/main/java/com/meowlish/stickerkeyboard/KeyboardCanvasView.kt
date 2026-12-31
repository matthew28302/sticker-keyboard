package com.meowlish.stickerkeyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider

/**
 * Tầng render bàn phím v2.6 — copy kiến trúc bàn phím thật
 * (AOSP LatinIME / Simple Keyboard / HeliBoard): MỘT custom view vẽ
 * Canvas duy nhất thay cây ~80 Button của v2.5.
 *
 * Vì sao cây Button khựng, nhất là phím dấu: mỗi lần chạm/thả,
 * preview overlay đổi visibility GONE<->VISIBLE (requestLayout toàn
 * bàn phím), Button chạy stateListAnimator + vẽ lại bóng elevation,
 * thanh gợi ý setText 3 Button gây measure/layout — tất cả tranh
 * frame với việc editor vẽ lại âm tiết vừa đổi dấu. Ở đây phím là
 * rect tính sẵn, chạm phím chỉ invalidate đúng rect phím + rect
 * preview, preview/gợi ý/toolbar vẽ ngay trong canvas, không
 * measure/layout/drawable mới trên đường gõ.
 *
 * Hình thức theo Gboard: nền xám, phím chữ trắng, phím chức năng
 * tông xám, bo góc 7dp, khe phím hẹp, nhãn phụ góc trên phải,
 * spacebar nhãn ngôn ngữ, thanh gợi ý chữ thường ngăn vạch dọc,
 * rảnh thì toolbar icon. Logic IME nằm ở Service qua [Listener];
 * view này chỉ hit-test + vẽ + theo dõi từng pointer (rollover).
 */
class KeyboardCanvasView(context: Context) : View(context) {

    enum class StripMode { SUGGESTIONS, TOOLBAR, TOOLBAR_PASTE, RESERVED, GONE }

    interface Listener {
        // pointerId để Service nhận diện ngón sở hữu cử chỉ
        // Delete/space: ngón thứ hai chạm cùng phím không khởi
        // động lại/xóa thêm cử chỉ của ngón đầu (B1 v2.6-fix).
        fun onKeyDown(key: String, pointerId: Int, rawX: Float)
        fun onKeyMove(
            key: String, pointerId: Int, xInKey: Float, rawX: Float,
        )
        fun onKeyUp(
            key: String, pointerId: Int, inside: Boolean, rawX: Float,
        )
        fun onKeyCancel(key: String, pointerId: Int)
        fun hasLongPress(key: String): Boolean
        fun onKeyLongPress(key: String): Boolean
        fun onSuggestion(word: String)
        fun onToolbar(action: String)
    }

    var listener: Listener? = null

    /** Preview trong Cài đặt: vẽ giống hệt IME nhưng không nhận chạm. */
    var interactive: Boolean = true

    private enum class Kind { NORMAL, FUNC, ENTER }

    private class KeyCell(
        val key: String,
        val kind: Kind,
        val hint: String?,
        val rect: RectF,
    )

    private class PointerState(
        val cell: KeyCell?,
        val stripIndex: Int,
        val downX: Float,
        val downY: Float,
    ) {
        var longPressFired = false
        var longPressRunnable: Runnable? = null
    }

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * density

    private var snapshot: KeyboardSettings.Snapshot =
        KeyboardSettings.Snapshot()
    private var symbolMode = false
    // Trang ký tự 2 kiểu Gboard (=\<): ~ ` | • √ π ÷ × ¶ ∆ £ ¥ € ¢
    // ^ ° = { } \ [ ] … — trang 1 không đủ chỗ cho các ký tự này.
    private var symbolPage2 = false
    private var shiftOn = false
    private var shiftLocked = false
    private var enterLabel = "⏎"
    private var stripMode = StripMode.TOOLBAR
    private var suggestions: List<String> = emptyList()

    private var cells: List<KeyCell> = emptyList()
    private val pointers = HashMap<Int, PointerState>()
    private var previewCell: KeyCell? = null
    // Ngón sở hữu preview hiện tại: thả ngón khác không tắt
    // preview của ngón đang giữ, rollover không để ghost (B2).
    private var previewPointerId = -1
    private var pressedStripIndex = -1
    private val viewLoc = IntArray(2)
    private val handler = Handler(Looper.getMainLooper())

    // Rect scratch dùng lại mãi: onDraw/invalidate không cấp phát
    // RectF mới mỗi phím mỗi frame (điểm trừ audit v2.6).
    private val keyScratch = RectF()
    private val shadowScratch = RectF()
    private val previewScratch = RectF()
    private val invalidateScratch = RectF()
    private val stripScratch = RectF()
    private val pressedScratch = arrayOfNulls<KeyCell>(8)
    // Toolbar icon vector (KeyboardIcons, không emoji): sticker,
    // biểu cảm, bảng tạm, dịch, cài đặt tại bàn phím — như Gboard.
    private val toolbarIcons = listOf(
        KeyboardIcons.Icon.STICKER to "STICKER",
        KeyboardIcons.Icon.EMOJI to "EMOJI",
        KeyboardIcons.Icon.CLIPBOARD to "CLIP",
        KeyboardIcons.Icon.TRANSLATE to "TRANSLATE",
        KeyboardIcons.Icon.SETTINGS to "SETTINGS",
    )

    // Paint dùng lại mãi, không cấp phát trên đường vẽ/gõ.
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    // TextPaint (không phải Paint thường) để TextUtils.ellipsize
    // cắt gợi ý/nhãn Enter dài.
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        contentDescription = "Bàn phím Meowlish"
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    // ================= Cấu hình từ Service =================

    fun applyStyle(snap: KeyboardSettings.Snapshot) {
        val changed = snap != snapshot
        snapshot = snap
        if (changed) {
            layoutKeys()
            requestLayout()
            invalidate()
        }
    }

    fun setSymbolMode(on: Boolean, page2: Boolean = false) {
        if (symbolMode == on && symbolPage2 == page2) return
        symbolMode = on
        symbolPage2 = on && page2
        clearPressed()
        layoutKeys()
        requestLayout()
        invalidate()
    }

    fun setShift(on: Boolean, locked: Boolean) {
        if (shiftOn == on && shiftLocked == locked) return
        shiftOn = on
        shiftLocked = locked
        invalidate()
    }

    fun setEnterLabel(label: String) {
        if (enterLabel == label) return
        enterLabel = label
        invalidate()
    }

    fun setStripMode(mode: StripMode) {
        if (stripMode == mode) return
        val heightChanged = (stripMode == StripMode.GONE) !=
            (mode == StripMode.GONE)
        stripMode = mode
        if (heightChanged) {
            layoutKeys()
            requestLayout()
        }
        invalidate()
    }

    fun setSuggestions(words: List<String>) {
        if (words == suggestions) return
        suggestions = words
        invalidate(0, 0, width, stripHeightPx())
    }

    fun clearPressed() {
        // Báo cancel cho từng pointer đang giữ: Service phải kết
        // thúc cử chỉ Delete/space (dừng repeat, nhả quyền sở
        // hữu pointer), kẻo đổi trang ký tự/ẩn bàn phím giữa cử
        // chỉ làm DEL/SPACE bị bỏ qua ở lần chạm sau (B1).
        val cancelled = pointers.entries.map { it.key to it.value }
        for ((_, p) in cancelled) {
            p.longPressRunnable?.let { handler.removeCallbacks(it) }
        }
        pointers.clear()
        previewCell = null
        previewPointerId = -1
        pressedStripIndex = -1
        invalidate()
        val l = listener ?: return
        for ((id, p) in cancelled) {
            p.cell?.let { l.onKeyCancel(it.key, id) }
        }
    }

    /** Rect phím trên màn hình (neo popup ký tự phụ). */
    fun keyRectOnScreen(key: String): Rect? {
        val cell = cells.firstOrNull { it.key == key } ?: return null
        getLocationOnScreen(viewLoc)
        return Rect(
            viewLoc[0] + cell.rect.left.toInt(),
            viewLoc[1] + cell.rect.top.toInt(),
            viewLoc[0] + cell.rect.right.toInt(),
            viewLoc[1] + cell.rect.bottom.toInt(),
        )
    }

    // ================= Đo / bố cục phím =================

    private fun stripHeightPx(): Int =
        if (stripMode == StripMode.GONE) {
            0
        } else {
            dp(PanelGeometry.STRIP_DP.toFloat()).toInt()
        }

    // v3.2: số hàng KHÔNG phụ thuộc trang chữ/ký tự (trước đây
    // bật hàng số trang chữ 5 hàng, trang ký tự 4 hàng nên bàn
    // phím co lại một hàng khi bấm ?123). Trang ký tự bù đủ hàng
    // trong rows() để tổng chiều cao + từng hàng bằng nhau tuyệt
    // đối ở mọi chiều cao phím/hàng số/strip.
    private fun rowCount(): Int =
        PanelGeometry.keyboardRowCount(snapshot.numberRow)

    private fun rowHeightPx(): Float =
        dp(snapshot.keyboardHeight.keyHeightDp.toFloat())

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val h = stripHeightPx() +
            (rowCount() * rowHeightPx()).toInt() +
            dp(PanelGeometry.BOTTOM_PAD_DP.toFloat()).toInt()
        setMeasuredDimension(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutKeys()
    }

    private fun hintFor(key: String): String? = when (key) {
        "q" -> "1"; "w" -> "2"; "e" -> "3"; "r" -> "4"; "t" -> "5"
        "y" -> "6"; "u" -> "7"; "i" -> "8"; "o" -> "9"; "p" -> "0"
        "a" -> "@"; "s" -> "#"; "d" -> "$"; "f" -> "%"; "g" -> "&"
        "h" -> "*"; "j" -> "-"; "k" -> "+"; "l" -> "="
        "z" -> "!"; "x" -> "\""; "c" -> "'"; "v" -> ":"; "b" -> ";"
        "n" -> "/"; "m" -> "?"
        else -> null
    }

    private fun kindFor(key: String): Kind = when (key) {
        "ENTER" -> Kind.ENTER
        "SHIFT", "DEL", "?123", "ABC", "STICKER", "=\\<" -> Kind.FUNC
        else -> Kind.NORMAL
    }

    /**
     * Trọng số phím theo hàng — bất biến v5.7: MỌI hàng ở mọi
     * trang (chữ / ký tự 1 / ký tự 2, bật hay tắt phím sticker,
     * hàng số) tổng đúng 10 đơn vị, nên 1 đơn vị = width/10 ở
     * mọi hàng và tâm phím mọi hàng nằm trên cùng một lưới cột
     * (0,5u / 1u / 1,5u / ... / 9,5u) như Gboard.
     *
     * Trước v5.7 hàng đáy chỉ 9,3 đơn vị (SPACE cố định 3,2,
     * STICKER 1,1) nên đơn vị hàng đáy phình ra (38,7dp thay vì
     * 36dp ở màn 360dp): tâm "," lệch +5,4dp so với cột z/s,
     * tâm "." lệch -5,4dp so với cột m/k, tâm ENTER lệch -2dp
     * so với DEL, space chỉ rộng 123,9dp (34%) — ngón tay quen
     * lưới hàng trên đáp xuống hàng đáy là hụt nhẹ khắp hàng,
     * đúng cảm giác "bố cục hơi lệch, gõ hụt hoài" user báo.
     * Tắt phím sticker còn tệ hơn (8,2 đơn vị, tâm "." lệch
     * -15,8dp), trang ký tự 10,8 đơn vị (đơn vị co 33,3dp,
     * tâm "." lệch +5,3dp) và hàng SHIFT trang ký tự 2 là 11
     * đơn vị (SHIFT/DEL co từ 54dp xuống 49dp, tâm dời 2,5dp).
     *
     * Nay: SHIFT/DEL/?123/ABC/ENTER = 1,5u ở mọi trang (vị trí
     * + kích thước không đổi khi chuyển trang), STICKER và
     * =\< = 1u như phím emoji Gboard, SPACE nhận phần còn lại
     * để đủ 10u (chữ+sticker 4u = 40% bề ngang, chữ không
     * sticker 5u, ký tự+sticker 3u, ký tự không sticker 4u)
     * nên mép phải space + tâm "."/ENTER đứng yên tuyệt đối
     * dù bật/tắt sticker hay chuyển trang. Hàng SHIFT trang
     * ký tự 2 có 8 ký tự giữa SHIFT/DEL: mỗi ký tự 0,875u để
     * SHIFT/DEL giữ nguyên 1,5u như trang chữ.
     */
    private fun weightFor(key: String, row: List<String>): Float =
        when (key) {
            "SHIFT", "DEL", "?123", "ABC", "ENTER" -> 1.5f
            // SPACE: layoutKeys cấp phần còn lại cho đủ 10u.
            "SPACE" -> 0f
            else -> if (row.size == 10 && row.first() == "SHIFT") {
                0.875f
            } else {
                1f
            }
        }

    /** Hàng phím: danh sách key + thụt lề trái tính theo đơn vị phím. */
    private fun rows(): List<Pair<List<String>, Float>> {
        val bottom = mutableListOf(
            if (symbolMode) "ABC" else "?123", ",",
        )
        // Trang ký tự có phím chuyển trang 2 (=\<) / về trang 1
        // (?123) như Gboard, đặt cạnh ABC.
        if (symbolMode) bottom.add(if (symbolPage2) "?123" else "=\\<")
        if (snapshot.showStickerKey) bottom.add("STICKER")
        bottom.addAll(listOf("SPACE", ".", "ENTER"))
        // v3.2: bật hàng số thì trang ký tự cũng đủ 5 hàng như
        // trang chữ, chuyển ?123/ABC không nhảy chiều cao. Trang
        // 1: hàng số giữ nguyên vị trí trên cùng như trang chữ,
        // bù một hàng ký tự phụ chưa có ở trang nào (đồng, pháp
        // lý, toán, phân số, sao) ngay dưới hàng số. Trang 2: bù
        // hàng số trên cùng. Tắt hàng số: cả hai trang giữ nguyên
        // 4 hàng như cũ.
        return if (symbolMode && symbolPage2) {
            val rows = mutableListOf<Pair<List<String>, Float>>()
            if (snapshot.numberRow) {
                rows.add(
                    listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0") to 0f,
                )
            }
            rows.addAll(
                listOf(
                    listOf("~", "`", "|", "•", "√", "π", "÷", "×", "¶", "∆") to 0f,
                    listOf("£", "¥", "€", "¢", "^", "°", "=", "{", "}", "\\") to 0f,
                    listOf(
                        "SHIFT", "[", "]", "<", ">", "_", "…", "¡", "¿", "DEL",
                    ) to 0f,
                    bottom to 0f,
                ),
            )
            rows
        } else if (symbolMode) {
            val rows = mutableListOf<Pair<List<String>, Float>>()
            rows.add(
                listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0") to 0f,
            )
            if (snapshot.numberRow) {
                rows.add(
                    listOf("₫", "§", "©", "®", "™", "±", "²", "³", "½", "★") to 0f,
                )
            }
            rows.addAll(
                listOf(
                    listOf("@", "#", "$", "%", "&", "*", "-", "+", "(", ")") to 0f,
                    listOf(
                        "SHIFT", "!", "\"", "'", ":", ";", "/", "?", "DEL",
                    ) to 0f,
                    bottom to 0f,
                ),
            )
            rows
        } else {
            val rows = mutableListOf<Pair<List<String>, Float>>()
            if (snapshot.numberRow) {
                rows.add(
                    listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0") to 0f,
                )
            }
            rows.add(
                listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p") to 0f,
            )
            // Hàng a-l thụt nửa phím mỗi bên như Gboard.
            rows.add(
                listOf("a", "s", "d", "f", "g", "h", "j", "k", "l") to 0.5f,
            )
            rows.add(
                listOf(
                    "SHIFT", "z", "x", "c", "v", "b", "n", "m", "DEL",
                ) to 0f,
            )
            rows.add(bottom to 0f)
            rows
        }
    }

    private fun layoutKeys() {
        if (width == 0) return
        val out = ArrayList<KeyCell>(48)
        val rowH = rowHeightPx()
        var y = stripHeightPx().toFloat()
        for ((row, insetUnits) in rows()) {
            val weights = row.map { weightFor(it, row) }
            // Hàng có SPACE: space lấy phần còn lại để tổng hàng
            // đúng 10u (bất biến lưới tâm v5.7 ở weightFor).
            // Hàng không space vốn đã đủ 10u kể cả thụt lề a-l.
            val others = weights.sum() + insetUnits * 2f
            val spaceWeight = if ("SPACE" in row) {
                (10f - others).coerceAtLeast(2f)
            } else {
                0f
            }
            val unit = width / (others + spaceWeight)
            var x = insetUnits * unit
            for ((i, key) in row.withIndex()) {
                val w = (if (key == "SPACE") {
                    spaceWeight
                } else {
                    weights[i]
                }) * unit
                out.add(
                    KeyCell(
                        key, kindFor(key),
                        if (symbolMode) null else hintFor(key),
                        RectF(x, y, x + w, y + rowH),
                    ),
                )
                x += w
            }
            y += rowH
        }
        cells = out
    }

    // ================= Vẽ =================

    private fun labelFor(cell: KeyCell): String = when (cell.key) {
        "SHIFT" -> "Shift"
        "DEL" -> "Xóa"
        "SPACE" -> "Tiếng Việt"
        "STICKER" -> "Sticker"
        "ENTER" -> enterLabel
        else -> if (shiftOn && cell.key.length == 1 &&
            cell.key[0].isLetter()
        ) {
            cell.key.uppercase()
        } else {
            cell.key
        }
    }

    override fun onDraw(canvas: Canvas) {
        val pal = snapshot.palette
        canvas.drawColor(pal.keyboardBg)
        drawStrip(canvas, pal)
        // v5.7: khe vẽ hẹp lại (ngang 4dp -> 3dp, dọc 5dp ->
        // 4dp giữa hai phím kề) cho mặt phím vẽ to gần vùng
        // chạm thật như Gboard — phím chữ vẽ 33x52dp thay vì
        // 32x51dp ở màn 360dp, mắt/ngón nhắm tâm tự tin hơn.
        // Chỉ hình học, không đổi màu/theme/kiểu phím.
        val gapX = dp(1.5f)
        val gapY = dp(2f)
        // v3.0 kiểu phím: bo góc/vuông/tròn/phẳng (phẳng bỏ bóng).
        val radius = dp(snapshot.keyStyle.cornerDp)
        // Phím đang nhấn gom vào mảng scratch, không cấp phát
        // list/RectF mỗi frame.
        var pressedCount = 0
        for (p in pointers.values) {
            val c = p.cell ?: continue
            if (pressedCount < pressedScratch.size) {
                pressedScratch[pressedCount++] = c
            }
        }
        for (cell in cells) {
            val r = keyScratch
            r.set(
                cell.rect.left + gapX, cell.rect.top + gapY,
                cell.rect.right - gapX, cell.rect.bottom - gapY,
            )
            var pressed = false
            for (i in 0 until pressedCount) {
                if (pressedScratch[i] == cell) {
                    pressed = true
                    break
                }
            }
            // Bóng phím 1px: vẽ rect lệch xuống, không elevation.
            // Kiểu FLAT (v3.0) bỏ bóng, phím phẳng không viền.
            if (!snapshot.keyStyle.flat) {
                fillPaint.color = pal.keyShadow
                shadowScratch.set(
                    r.left, r.top + dp(1.5f), r.right,
                    r.bottom + dp(1.5f),
                )
                canvas.drawRoundRect(
                    shadowScratch, radius, radius, fillPaint,
                )
            }
            fillPaint.color = when {
                cell.key == "SHIFT" && shiftOn -> pal.accent
                cell.kind == Kind.ENTER ->
                    if (pressed) pal.accentPressed else pal.accent
                cell.kind == Kind.FUNC ->
                    if (pressed) pal.funcPressed else pal.funcBg
                pressed -> pal.keyPressed
                else -> pal.keyBg
            }
            canvas.drawRoundRect(r, radius, radius, fillPaint)
            // v6.0: vien phim mong cung tong theme cho mat phim
            // tach nen ro ma khong cung nhu vien xam cu; hinh
            // hoc vung cham giu nguyen luoi 10u v5.7.
            if (!snapshot.keyStyle.flat &&
                cell.kind != Kind.ENTER
            ) {
                linePaint.color = pal.keyStroke
                linePaint.strokeWidth = dp(1f)
                linePaint.style = Paint.Style.STROKE
                canvas.drawRoundRect(r, radius, radius, linePaint)
                linePaint.style = Paint.Style.FILL
            }
            drawKeyLabel(canvas, cell, r, pal)
        }
        drawPreview(canvas, pal)
    }

    /** Icon vector cho phím chức năng; null = vẽ chữ như thường.
     *  Nhãn Enter tùy chỉnh của app (chữ) vẫn vẽ chữ. */
    private fun iconFor(cell: KeyCell): KeyboardIcons.Icon? =
        when (cell.key) {
            "SHIFT" -> if (shiftLocked) {
                KeyboardIcons.Icon.CAPS
            } else {
                KeyboardIcons.Icon.SHIFT
            }
            "DEL" -> KeyboardIcons.Icon.DELETE
            "STICKER" -> KeyboardIcons.Icon.STICKER
            "ENTER" -> when (enterLabel) {
                "⏎" -> KeyboardIcons.Icon.ENTER
                "🔍" -> KeyboardIcons.Icon.SEARCH
                "➤" -> KeyboardIcons.Icon.SEND
                "✓" -> KeyboardIcons.Icon.DONE
                "⇥" -> KeyboardIcons.Icon.NEXT
                "⇤" -> KeyboardIcons.Icon.PREVIOUS
                "→" -> KeyboardIcons.Icon.NEXT
                else -> null
            }
            else -> null
        }

    private fun drawKeyLabel(
        canvas: Canvas, cell: KeyCell, r: RectF,
        pal: KeyboardSettings.Palette,
    ) {
        val label = labelFor(cell)
        val icon = iconFor(cell)
        if (icon != null) {
            val color = when {
                cell.key == "SHIFT" && shiftOn -> pal.onAccent
                cell.kind == Kind.ENTER -> pal.onAccent
                else -> pal.funcText
            }
            KeyboardIcons.draw(
                canvas, icon, r.centerX(), r.centerY(),
                dp(24f), color,
            )
            return
        }
        val font = snapshot.keyFontSize
        textPaint.color = when {
            cell.key == "SHIFT" && shiftOn -> pal.onAccent
            cell.kind == Kind.ENTER -> pal.onAccent
            cell.kind == Kind.FUNC -> pal.funcText
            cell.key == "SPACE" -> pal.mutedText
            else -> pal.keyText
        }
        textPaint.textSize = dp(
            when {
                cell.key == "SPACE" -> 13f
                cell.key == "?123" || cell.key == "ABC" ||
                    cell.key == "=\\<" -> 14f
                cell.key == "ENTER" && label.length > 2 ->
                    font.enterLabelSp
                cell.kind == Kind.FUNC -> font.keySp - 2f
                else -> font.keySp
            },
        )
        textPaint.typeface = if (
            cell.key == "?123" || cell.key == "ABC" || cell.key == "=\\<"
        ) {
            Typeface.DEFAULT_BOLD
        } else if (cell.kind == Kind.NORMAL &&
            cell.key != "SPACE"
        ) {
            // Chu phim medium (v6.0) doc ro hon regular o co
            // nho, khong dam nhu bold.
            Typeface.create("sans-serif-medium", Typeface.NORMAL)
        } else {
            Typeface.DEFAULT
        }
        val baseline = r.centerY() -
            (textPaint.ascent() + textPaint.descent()) / 2f
        // Nhãn Enter tùy chỉnh dài: cắt … trong ô, không tràn
        // sang phím kề (điểm trừ audit v2.6).
        val maxLabelW = r.width() - dp(6f)
        val shownLabel = if (label.length > 2 &&
            textPaint.measureText(label) > maxLabelW
        ) {
            TextUtils.ellipsize(
                label, textPaint, maxLabelW, TextUtils.TruncateAt.END,
            ).toString()
        } else {
            label
        }
        canvas.drawText(shownLabel, r.centerX(), baseline, textPaint)
        if (cell.key == "SPACE") {
            // Dau chan meo Meowlish canh nhan space (v6.0),
            // ve bang hinh tron accent, khong emoji.
            val pawX = r.centerX() -
                textPaint.measureText(shownLabel) / 2f - dp(16f)
            val pawY = r.centerY()
            fillPaint.color = pal.accent
            canvas.drawOval(
                pawX - dp(5f), pawY - dp(1f),
                pawX + dp(5f), pawY + dp(6f), fillPaint,
            )
            for (dx in listOf(-6f, 0f, 6f)) {
                canvas.drawCircle(
                    pawX + dp(dx), pawY - dp(5f), dp(2.4f),
                    fillPaint,
                )
            }
        }
        val hint = cell.hint
        // Nhãn phụ là ký tự nhấn giữ: tắt nhấn giữ thì ẩn nhãn
        // (không hứa thao tác không có), bật thì hiện như Gboard
        // "long press for symbols".
        if (hint != null && !shiftOn && snapshot.longPressAlternates) {
            hintPaint.color = pal.hintText
            hintPaint.textSize = dp(9f)
            canvas.drawText(
                hint, r.right - dp(4f), r.top + dp(11f), hintPaint,
            )
        }
    }

    private fun drawStrip(canvas: Canvas, pal: KeyboardSettings.Palette) {
        if (stripMode == StripMode.GONE ||
            stripMode == StripMode.RESERVED
        ) {
            return
        }
        val stripH = stripHeightPx().toFloat()
        if (stripMode == StripMode.TOOLBAR ||
            stripMode == StripMode.TOOLBAR_PASTE
        ) {
            // Toolbar 5 mục kiểu Gboard (audit cuối v2.9): rảnh là
            // luôn tới được. Không Dán: 5 icon chia đều toàn bề
            // ngang (trước dồn trái 52dp/icon, phải trống 60-152dp
            // nhìn chưa xong). Có chữ copy: icon thu cell 44dp,
            // chip Dán chiếm phần còn lại bên phải — Dán không
            // còn che mất đường mở Bảng tạm/Cài đặt/Dịch/Biểu cảm.
            val icons = toolbarIcons
            val paste = stripMode == StripMode.TOOLBAR_PASTE
            val cellW = if (paste) dp(44f) else width / icons.size.toFloat()
            for ((i, icon) in icons.withIndex()) {
                val cx = cellW * i + cellW / 2f
                if (pressedStripIndex == i) {
                    fillPaint.color = pal.funcPressed
                    canvas.drawCircle(cx, stripH / 2f, dp(20f), fillPaint)
                }
                KeyboardIcons.draw(
                    canvas, icon.first, cx, stripH / 2f,
                    dp(24f), pal.mutedText,
                )
            }
            if (paste) {
                val left = cellW * icons.size + dp(4f)
                val right = width - dp(8f)
                fillPaint.color = if (pressedStripIndex == icons.size) {
                    pal.funcPressed
                } else {
                    pal.funcBg
                }
                stripScratch.set(left, dp(6f), right, stripH - dp(6f))
                canvas.drawRoundRect(
                    stripScratch, dp(16f), dp(16f), fillPaint,
                )
                textPaint.textSize = dp(snapshot.keyFontSize.suggestionSp)
                textPaint.color = pal.funcText
                textPaint.typeface = Typeface.DEFAULT_BOLD
                val baseline = stripH / 2f -
                    (textPaint.ascent() + textPaint.descent()) / 2f
                canvas.drawText(
                    "Dán", (left + right) / 2f, baseline, textPaint,
                )
                textPaint.typeface = Typeface.DEFAULT
            }
            return
        }
        // Goi y: 3 o, o giua la pill funcBg (v6.0) thay vach
        // doc, tu chinh noi bat mem hon; o ben chu thuong.
        val cellW = width / 3f
        if (suggestions.getOrNull(1) != null) {
            fillPaint.color = pal.funcBg
            stripScratch.set(
                cellW + dp(6f), dp(5f),
                cellW * 2 - dp(6f), stripH - dp(5f),
            )
            canvas.drawRoundRect(
                stripScratch, dp(18f), dp(18f), fillPaint,
            )
        }
        textPaint.textSize = dp(snapshot.keyFontSize.suggestionSp)
        for (i in 0 until 3) {
            val word = suggestions.getOrNull(i) ?: continue
            if (pressedStripIndex == i) {
                fillPaint.color = pal.funcPressed
                stripScratch.set(
                    cellW * i + dp(4f), dp(4f),
                    cellW * (i + 1) - dp(4f), stripH - dp(4f),
                )
                canvas.drawRoundRect(
                    stripScratch, dp(18f), dp(18f), fillPaint,
                )
            }
            textPaint.color = pal.keyText
            textPaint.typeface = if (i == 1) {
                Typeface.DEFAULT_BOLD
            } else {
                Typeface.DEFAULT
            }
            val baseline = stripH / 2f -
                (textPaint.ascent() + textPaint.descent()) / 2f
            // Gợi ý dài cắt … trong ô của nó, không tràn vạch ngăn.
            val maxWordW = cellW - dp(16f)
            val shownWord = if (textPaint.measureText(word) > maxWordW) {
                TextUtils.ellipsize(
                    word, textPaint, maxWordW, TextUtils.TruncateAt.END,
                ).toString()
            } else {
                word
            }
            canvas.drawText(
                shownWord, cellW * i + cellW / 2f, baseline, textPaint,
            )
        }
        textPaint.typeface = Typeface.DEFAULT
    }

    /**
     * Rect bong bóng preview ghi vào [out] (không cấp phát).
     * B3 v2.6-fix: cao 48dp, đáy chồng phím 6dp — hàng đầu
     * rowTop=44dp (strip) nên đỉnh ở +2dp, không còn bị cắt
     * 4dp như bản cao 54dp; kẹp đỉnh >= 0 cho mọi strip mode
     * (bong bóng trượt xuống chồng phím thêm thay vì mất đỉnh).
     */
    private fun previewRectInto(cell: KeyCell, out: RectF) {
        val w = maxOf(cell.rect.width(), dp(52f))
        val h = dp(48f)
        val left = (cell.rect.centerX() - w / 2f)
            .coerceIn(0f, maxOf(0f, width - w))
        var bottom = cell.rect.top + dp(6f)
        if (bottom - h < 0f) bottom = h
        out.set(left, bottom - h, left + w, bottom)
    }

    private fun drawPreview(
        canvas: Canvas, pal: KeyboardSettings.Palette,
    ) {
        val cell = previewCell ?: return
        if (!snapshot.keyPreview) return
        val r = previewScratch
        previewRectInto(cell, r)
        fillPaint.color = pal.keyShadow
        shadowScratch.set(r.left, r.top + dp(2f), r.right, r.bottom + dp(2f))
        canvas.drawRoundRect(
            shadowScratch, dp(9f), dp(9f), fillPaint,
        )
        fillPaint.color = pal.keyBg
        canvas.drawRoundRect(r, dp(9f), dp(9f), fillPaint)
        textPaint.color = pal.keyText
        textPaint.textSize = dp(snapshot.keyFontSize.previewSp)
        textPaint.typeface = Typeface.DEFAULT
        val baseline = r.centerY() -
            (textPaint.ascent() + textPaint.descent()) / 2f
        canvas.drawText(labelFor(cell), r.centerX(), baseline, textPaint)
    }

    /**
     * Invalidate ô phím; [includePreview] phủ thêm vùng bong
     * bóng phía trên. B2 v2.6-fix: khi tắt preview phải truyền
     * true TRƯỚC/SAU khi gán previewCell=null đều được — bản cũ
     * gán null trước rồi mới invalidate nên dirty-rect chỉ còn
     * ô phím, vệt bong bóng ở lại (ghost preview).
     */
    private fun invalidateCell(
        cell: KeyCell, includePreview: Boolean = previewCell == cell,
    ) {
        val r = invalidateScratch
        r.set(cell.rect)
        if (includePreview && snapshot.keyPreview) {
            previewRectInto(cell, previewScratch)
            // Bóng bong bóng lệch xuống 2dp: phủ cả bóng.
            previewScratch.bottom += dp(2f)
            r.union(previewScratch)
        }
        invalidate(
            r.left.toInt() - 2, r.top.toInt() - 2,
            r.right.toInt() + 2, r.bottom.toInt() + 2,
        )
    }

    /** Tắt preview của [cell] nếu nó đang sở hữu, vẽ lại đủ vùng. */
    private fun clearPreview(cell: KeyCell, pointerId: Int) {
        if (previewCell != cell || previewPointerId != pointerId) return
        previewCell = null
        previewPointerId = -1
        invalidateCell(cell, includePreview = true)
    }

    // ================= Chạm (PointerTracker kiểu AOSP) =================

    /**
     * Hit-test phím. B4 v2.6-fix: vùng thụt nửa phím mỗi bên
     * hàng a–l (18dp trên màn 360dp) và mép ngoài mọi hàng ánh
     * xạ về phím đầu/cuối của hàng đó như Gboard — vẽ giữ
     * nguyên thụt lề, chỉ hit-rect mở ra mép màn. Dải đệm 4dp
     * dưới hàng cuối cũng thuộc hàng cuối.
     *
     * v5.7: dải vớt 8dp ngay trên hàng đầu (đáy strip) thuộc
     * hàng đầu. Trước đây đó là vách đứng duy nhất của bàn
     * phím: mọi phía khác vùng chạm phủ kín không khe chết,
     * nhưng ngón nhắm q-p cao hơn mép trên 1dp là trúng
     * toolbar (mở panel sticker/cài đặt) hoặc chọn nhầm gợi
     * ý — hụt đắt nhất. Nay chạm đáy strip vẫn ra chữ hàng
     * đầu; toolbar/gợi ý còn 36dp phía trên (tâm icon/chữ ở
     * 22dp) nên chạm chủ đích không đổi. Ranh giới giữa các
     * hàng phím giữ đúng giữa hai tâm phím, không thiên vị.
     */
    private fun cellAt(x: Float, rawY: Float): KeyCell? {
        if (cells.isEmpty()) return null
        val firstTop = cells[0].rect.top
        val y = if (rawY < firstTop && rawY >= firstTop - dp(8f)) {
            firstTop + 0.5f
        } else {
            rawY
        }
        for (cell in cells) {
            if (cell.rect.contains(x, y)) return cell
        }
        val lastBottom = cells[cells.size - 1].rect.bottom
        var firstInRow: KeyCell? = null
        var lastInRow: KeyCell? = null
        for (cell in cells) {
            val inRow = (y >= cell.rect.top && y < cell.rect.bottom) ||
                (y >= lastBottom && y <= height &&
                    cell.rect.bottom == lastBottom)
            if (inRow) {
                // Đệm đáy dưới hàng cuối: x nằm trong cột phím nào
                // thì thuộc phím đó (contains dọc đã trượt ở trên).
                if (x >= cell.rect.left && x < cell.rect.right) {
                    return cell
                }
                if (firstInRow == null) firstInRow = cell
                lastInRow = cell
            }
        }
        val first = firstInRow ?: return null
        val last = lastInRow ?: return null
        return when {
            x < first.rect.left -> first
            x >= last.rect.right -> last
            else -> null
        }
    }

    private fun stripIndexAt(x: Float, y: Float): Int {
        // v5.7: 8dp đáy strip là dải vớt của hàng phím đầu
        // (xem cellAt), không tính là chạm strip nữa.
        if (y >= stripHeightPx() - dp(8f) ||
            stripMode == StripMode.GONE ||
            stripMode == StripMode.RESERVED
        ) {
            return -1
        }
        return if (stripMode == StripMode.TOOLBAR) {
            val idx = (x / (width / toolbarIcons.size.toFloat())).toInt()
            if (idx in toolbarIcons.indices) idx else -1
        } else if (stripMode == StripMode.TOOLBAR_PASTE) {
            // 5 icon cell 44dp + chip Dán (index 5) phần còn lại.
            val iconsW = dp(44f) * toolbarIcons.size
            if (x < iconsW) {
                (x / dp(44f)).toInt()
            } else {
                toolbarIcons.size
            }
        } else {
            (x / (width / 3f)).toInt().coerceIn(0, 2)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!interactive) return false
        val l = listener ?: return true
        getLocationOnScreen(viewLoc)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = event.actionIndex
                val id = event.getPointerId(idx)
                // Mot pointer mot phim: ACTION_DOWN la cu chi
                // moi, pointer cu con sot (CANCEL bi mat/view
                // reattach) phai cancel truoc, khong dispatch
                // lai. POINTER_DOWN trung pointerId dang giu
                // phim thi bo qua, tranh nhan doi phim (o -> oo)
                // khi rollover nhanh.
                if (event.actionMasked ==
                    MotionEvent.ACTION_DOWN &&
                    pointers.isNotEmpty()
                ) {
                    clearPressed()
                } else if (pointers.containsKey(id)) {
                    return true
                }
                val x = event.getX(idx)
                val y = event.getY(idx)
                val stripIdx = stripIndexAt(x, y)
                val cell = if (stripIdx >= 0) null else cellAt(x, y)
                val state = PointerState(cell, stripIdx, x, y)
                pointers[id] = state
                if (stripIdx >= 0) {
                    pressedStripIndex = stripIdx
                    invalidate(0, 0, width, stripHeightPx())
                } else if (cell != null) {
                    // Vẽ pressed + preview TRƯỚC khi commit: frame kế
                    // tiếp thấy phím sáng ngay, không chờ IPC editor.
                    // Rollover: preview cũ của ngón trước phải vẽ
                    // lại đủ vùng trước khi chuyển sang phím mới,
                    // kẻo ghost bong bóng cũ (B2).
                    if (snapshot.keyPreview && cell.key.length == 1) {
                        val oldPreview = previewCell
                        if (oldPreview != null && oldPreview != cell) {
                            invalidateCell(
                                oldPreview, includePreview = true,
                            )
                        }
                        previewCell = cell
                        previewPointerId = id
                    }
                    invalidateCell(cell)
                    l.onKeyDown(cell.key, id, x + viewLoc[0])
                    if (l.hasLongPress(cell.key)) {
                        val runnable = Runnable {
                            // Chi ban khi pointer con giu dung
                            // phim nay va chua ban lan nao: UP/
                            // CANCEL/clearPressed da huy runnable,
                            // day la luoi an toan cho runnable sot
                            // sau khi pointerId duoc tai dung.
                            if (pointers[id] !== state ||
                                state.longPressFired
                            ) {
                                return@Runnable
                            }
                            state.longPressFired =
                                l.onKeyLongPress(cell.key)
                            if (state.longPressFired) {
                                clearPreview(cell, id)
                            }
                        }
                        state.longPressRunnable = runnable
                        handler.postDelayed(runnable, 400L)
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val id = event.getPointerId(i)
                    val state = pointers[id] ?: continue
                    val cell = state.cell ?: continue
                    val x = event.getX(i)
                    // Trôi xa trước long-press: hủy nhấn giữ (vuốt
                    // Delete/space không mở popup ký tự phụ).
                    if (!state.longPressFired &&
                        kotlin.math.abs(x - state.downX) > dp(12f)
                    ) {
                        state.longPressRunnable?.let {
                            handler.removeCallbacks(it)
                        }
                        state.longPressRunnable = null
                    }
                    l.onKeyMove(
                        cell.key, id, x - cell.rect.left,
                        x + viewLoc[0],
                    )
                }
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                val id = event.getPointerId(idx)
                val state = pointers.remove(id) ?: return true
                state.longPressRunnable?.let {
                    handler.removeCallbacks(it)
                }
                val x = event.getX(idx)
                val y = event.getY(idx)
                if (state.stripIndex >= 0) {
                    pressedStripIndex = -1
                    invalidate(0, 0, width, stripHeightPx())
                    if (stripIndexAt(x, y) == state.stripIndex) {
                        if ((stripMode == StripMode.TOOLBAR ||
                                stripMode == StripMode.TOOLBAR_PASTE) &&
                            state.stripIndex in toolbarIcons.indices
                        ) {
                            val action =
                                toolbarIcons[state.stripIndex].second
                            l.onToolbar(action)
                        } else if (stripMode ==
                            StripMode.TOOLBAR_PASTE
                        ) {
                            l.onSuggestion("Dán")
                        } else {
                            suggestions.getOrNull(state.stripIndex)
                                ?.let { l.onSuggestion(it) }
                        }
                    }
                } else if (state.cell != null) {
                    val cell = state.cell
                    // B2: tắt preview kèm invalidate đủ vùng bong
                    // bóng; ngón còn giữ phím chữ khác thì preview
                    // chuyển sang phím đó thay vì biến mất.
                    val wasPreviewOwner =
                        previewCell == cell && previewPointerId == id
                    clearPreview(cell, id)
                    if (wasPreviewOwner && snapshot.keyPreview) {
                        for ((otherId, other) in pointers) {
                            val otherCell = other.cell ?: continue
                            if (otherCell.key.length == 1) {
                                previewCell = otherCell
                                previewPointerId = otherId
                                invalidateCell(otherCell)
                                break
                            }
                        }
                    }
                    invalidateCell(cell)
                    // inside theo hit-test mở rộng mép (B4): thả
                    // trong vùng thụt a/l vẫn tính trong phím.
                    l.onKeyUp(
                        cell.key, id, cellAt(x, y) == cell,
                        x + viewLoc[0],
                    )
                }
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    performClick()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                for ((id, state) in pointers) {
                    state.longPressRunnable?.let {
                        handler.removeCallbacks(it)
                    }
                    state.cell?.let { l.onKeyCancel(it.key, id) }
                }
                pointers.clear()
                previewCell = null
                previewPointerId = -1
                pressedStripIndex = -1
                invalidate()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onDetachedFromWindow() {
        clearPressed()
        super.onDetachedFromWindow()
    }

    // ================= Accessibility: phím ảo =================

    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider {
        return object : AccessibilityNodeProvider() {
            override fun createAccessibilityNodeInfo(
                virtualViewId: Int,
            ): AccessibilityNodeInfo? {
                if (virtualViewId == HOST_VIEW_ID) {
                    val info = AccessibilityNodeInfo.obtain(
                        this@KeyboardCanvasView,
                    )
                    onInitializeAccessibilityNodeInfo(info)
                    for (i in cells.indices) info.addChild(
                        this@KeyboardCanvasView, i,
                    )
                    return info
                }
                val cell = cells.getOrNull(virtualViewId) ?: return null
                val info = AccessibilityNodeInfo.obtain()
                info.className = "android.widget.Button"
                info.packageName = context.packageName
                info.text = labelFor(cell)
                info.contentDescription = when (cell.key) {
                    "SHIFT" -> "Shift"
                    "DEL" -> "Xóa"
                    "SPACE" -> "Khoảng trắng"
                    "ENTER" -> "Enter"
                    "STICKER" -> "Sticker"
                    "=\\<" -> "Thêm ký tự"
                    "?123" -> "Số và ký tự"
                    "ABC" -> "Chữ cái"
                    else -> cell.key
                }
                info.isClickable = true
                info.isEnabled = true
                info.isVisibleToUser = true
                @Suppress("DEPRECATION")
                info.setBoundsInParent(
                    Rect(
                        cell.rect.left.toInt(), cell.rect.top.toInt(),
                        cell.rect.right.toInt(), cell.rect.bottom.toInt(),
                    ),
                )
                info.setParent(this@KeyboardCanvasView, HOST_VIEW_ID)
                info.addAction(
                    AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK,
                )
                return info
            }

            override fun performAction(
                virtualViewId: Int, action: Int, arguments: Bundle?,
            ): Boolean {
                if (action !=
                    AccessibilityNodeInfo.ACTION_CLICK
                ) {
                    return false
                }
                val cell = cells.getOrNull(virtualViewId) ?: return false
                val l = listener ?: return false
                // pointerId -1: click accessibility, không tranh
                // quyền sở hữu cử chỉ với ngón thật đang giữ.
                l.onKeyDown(cell.key, -1, cell.rect.centerX())
                l.onKeyUp(cell.key, -1, true, cell.rect.centerX())
                return true
            }
        }
    }
}
