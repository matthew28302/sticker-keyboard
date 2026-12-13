package com.meowlish.stickerkeyboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.meowlish.stickerkeyboard.stickers.StickerAdapter
import com.meowlish.stickerkeyboard.stickers.StickerStore
import com.meowlish.stickerkeyboard.stickers.KlipyClient
import com.meowlish.stickerkeyboard.stickers.MediaMime
import com.meowlish.stickerkeyboard.telex.TelexEngine
import java.io.File
import java.io.FileOutputStream

/**
 * Bàn phím IME v2.0: gõ Telex chuẩn (UniKey/Laban) + panel sticker.
 *
 * Nền logic làm lại theo nghiên cứu Gboard/Laban Key/wmkeyboard/
 * FlorisBoard (xem báo cáo nghiên cứu 13/12/2026):
 * - Telex: TelexEngine.compose() lo bấm đúp hủy dấu, thay dấu, w→ư,
 *   tự ngừng khi không phải tiếng Việt; Service chỉ append phím.
 * - Chế độ input view là 1 enum ImeMode (TEXT/MEDIA/SEARCH), reset về
 *   TEXT khi đổi field/ẩn bàn phím (theo FlorisBoard).
 * - Gửi sticker: thử MIME theo thứ tự (WhatsApp wasticker trước),
 *   Messenger vuông hóa 512, GIF động giữ nguyên image/gif, cuối cùng
 *   fallback clipboard (theo wmkeyboard).
 * - Tìm sticker/GIF: KLIPY API v2 (Tenor API công khai đã chết
 *   30/06/2026).
 * Mượt: view bàn phím chỉ dựng 1 lần rồi dùng lại; bấm Shift/chữ hoa chỉ đổi
 * nhãn phím chứ không dựng lại cả bàn phím; sticker load ở luồng nền.
 *
 * Gửi sticker: kiểm tra app đang mở có hỗ trợ nhận ảnh từ bàn phím không
 * (EditorInfo.contentMimeTypes). Telegram nhận như sticker; Zalo/Messenger
 * nhận như ảnh (do app nhận quyết định, bàn phím chỉ gửi đúng định dạng
 * nhất: WebP vuông 512, nền trong suốt). Không hỗ trợ thì báo + cho bấm
 * giữ để chia sẻ.
 */
class StickerKeyboardService : InputMethodService() {

    private val mainHandler = Handler(Looper.getMainLooper())

    // --- Trạng thái gõ ---
    private val composing = StringBuilder()
    private var shiftOn = false
    private var symbolMode = false

    // --- View (dựng 1 lần, dùng lại) ---
    private var rootView: LinearLayout? = null
    private lateinit var keyboardContainer: LinearLayout
    private lateinit var lettersContainer: LinearLayout
    private lateinit var symbolsContainer: LinearLayout
    private lateinit var stickerPanel: View
    private lateinit var stickerGrid: RecyclerView
    private lateinit var searchRow: View
    private lateinit var queryView: TextView
    private lateinit var klipyStatus: TextView
    private lateinit var tabBundled: Button
    private lateinit var tabMine: Button
    private lateinit var tabKlipy: Button

    // Phím cần đổi nhãn/trạng thái khi Shift (không dựng lại view).
    private val letterKeyButtons = mutableListOf<Button>()
    private val shiftButtons = mutableListOf<Button>()

    // --- Sticker ---
    private var currentPack = "bundled"
    private var klipyResults: List<KlipyClient.KlipyResult> = emptyList()
    private var imeMode = ImeMode.TEXT
    private val searchQuery = StringBuilder()
    private var stickerAdapter: StickerAdapter? = null
    private var packLoadSeq = 0

    /**
     * Chế độ của input view — 1 enum duy nhất, không dùng boolean rời
     * rạc (theo FlorisBoard ImeUiMode). TEXT: bàn phím chữ. MEDIA:
     * panel sticker. SEARCH: đang gõ từ khóa tìm kiếm (bàn phím chữ
     * hiện lại dưới ô tìm). Đổi field / ẩn bàn phím thì reset về TEXT.
     */
    private enum class ImeMode { TEXT, MEDIA, SEARCH }

    private val prefs by lazy {
        getSharedPreferences("meowlish_keyboard", MODE_PRIVATE)
    }

    companion object {
        /** Giữ nút xóa đủ số lần lặp này thì chuyển sang xóa cả từ (như Gboard). */
        private const val WORD_DELETE_AFTER = 10
    }

    override fun onCreate() {
        super.onCreate()
        // Hâm nóng sticker mèo có sẵn ở luồng nền để mở panel không phải chờ copy file.
        Thread { StickerStore.getBundledStickers(this) }.start()
    }

    // ================= IME lifecycle =================

    override fun onCreateInputView(): View {
        rootView?.let { cached ->
            (cached.parent as? ViewGroup)?.removeView(cached)
            return cached
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setBackgroundColor(ContextCompat.getColor(context, R.color.keyboard_bg))
        }
        keyboardContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        lettersContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        symbolsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            visibility = View.GONE
        }
        buildRows(lettersContainer, lettersRows)
        buildRows(symbolsContainer, symbolsRows)
        refreshKeyLabels()

        keyboardContainer.addView(lettersContainer)
        keyboardContainer.addView(symbolsContainer)

        stickerPanel = layoutInflater.inflate(R.layout.sticker_panel, root, false)
        setupStickerPanel()

        // Panel ở TRÊN, bàn phím ở DƯỚI: khi tìm KLIPY (SEARCH) ô tìm
        // nằm trên bàn phím như Gboard, không bị bàn phím che ở trên
        // còn ô tìm tụt xuống đáy.
        root.addView(stickerPanel)
        root.addView(keyboardContainer)
        stickerPanel.visibility = View.GONE
        rootView = root
        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        composing.clear()
        imeMode = ImeMode.TEXT
        // Load lại pack "Của tôi" (có thể vừa tạo sticker mới).
        if (stickerPanel.visibility == View.VISIBLE) showPack(currentPack)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        stopBackspaceRepeat()
        composing.clear()
        imeMode = ImeMode.TEXT
    }

    // ================= Bàn phím =================

    private val lettersRows = listOf(
        listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"),
        listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"),
        listOf("SHIFT", "z", "x", "c", "v", "b", "n", "m", "DEL"),
        listOf("?123", "STICKER", "SPACE", ".", "ENTER"),
    )

    private val symbolsRows = listOf(
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
        listOf("@", "#", "$", "%", "&", "*", "-", "+", "(", ")"),
        listOf("SHIFT", "!", "\"", "'", ":", ";", "/", "?", "DEL"),
        listOf("ABC", "STICKER", "SPACE", ".", "ENTER"),
    )

    private fun buildRows(container: LinearLayout, rows: List<List<String>>) {
        for (row in rows) {
            val rowView = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }
            for (key in row) {
                rowView.addView(makeKeyButton(key))
            }
            container.addView(rowView)
        }
    }

    private fun makeKeyButton(key: String): Button {
        val weight = when (key) {
            "SPACE" -> 4f
            "SHIFT", "DEL", "?123", "ABC" -> 1.5f
            "ENTER" -> 1.5f
            "STICKER" -> 1.5f
            else -> 1f
        }
        val label = when (key) {
            "SHIFT" -> "⇧"
            "DEL" -> "⌫"
            "SPACE" -> ""
            "STICKER" -> "\uD83D\uDE00"
            "ENTER" -> "⏎"
            else -> key
        }
        val isEnter = key == "ENTER"
        val isFunc = key in setOf("SHIFT", "DEL", "?123", "ABC", "STICKER")
        return Button(this).apply {
            text = label
            textSize = 20f
            // Dùng đúng màu drawable của mình, không để Material tự nhuộm.
            backgroundTintList = null
            setBackgroundResource(
                when {
                    isEnter -> R.drawable.key_enter_background
                    isFunc -> R.drawable.key_func_background
                    else -> R.drawable.key_background
                }
            )
            setTextColor(
                ContextCompat.getColor(
                    context,
                    if (isEnter) android.R.color.white else R.color.key_text,
                )
            )
            layoutParams = LinearLayout.LayoutParams(0, dp(56), weight).apply {
                setMargins(dp(3), dp(3), dp(3), dp(3))
            }
            if (key == "DEL") {
                // Giữ nút xóa thì xóa liên tục, tăng tốc dần, giữ lâu thì
                // xóa cả từ — như Gboard. Chạm nhanh vẫn chỉ xóa 1 ký tự.
                setOnTouchListener { v, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            v.isPressed = true
                            startBackspaceRepeat()
                            true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            v.isPressed = false
                            stopBackspaceRepeat()
                            true
                        }
                        else -> false
                    }
                }
            } else {
                setOnClickListener { onKey(key) }
            }
            if (key.length == 1 && key[0].isLetter()) {
                tag = key
                letterKeyButtons.add(this)
            }
            if (key == "SHIFT") shiftButtons.add(this)
        }
    }

    /** Chỉ đổi nhãn phím chữ + trạng thái phím Shift, không dựng lại bàn phím. */
    private fun refreshKeyLabels() {
        for (btn in letterKeyButtons) {
            val base = btn.tag as? String ?: continue
            btn.text = if (shiftOn) base.uppercase() else base
        }
        for (btn in shiftButtons) {
            btn.setBackgroundResource(
                if (shiftOn) R.drawable.key_shift_on else R.drawable.key_func_background
            )
            btn.setTextColor(
                ContextCompat.getColor(
                    btn.context,
                    if (shiftOn) android.R.color.white else R.color.key_text,
                )
            )
        }
    }

    private fun setSymbolMode(on: Boolean) {
        symbolMode = on
        lettersContainer.visibility = if (on) View.GONE else View.VISIBLE
        symbolsContainer.visibility = if (on) View.VISIBLE else View.GONE
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // ================= Xử lý phím =================

    private fun onKey(key: String) {
        when (key) {
            "SHIFT" -> {
                shiftOn = !shiftOn
                refreshKeyLabels()
            }
            "DEL" -> onBackspace()
            "SPACE" -> onSpace()
            "ENTER" -> onEnter()
            "?123" -> setSymbolMode(true)
            "ABC" -> setSymbolMode(false)
            "STICKER" -> showStickers()
            else -> onTextKey(key)
        }
    }

    private fun onTextKey(key: String) {
        if (imeMode == ImeMode.SEARCH) {
            // Đang tìm KLIPY: gõ vào ô tìm kiếm thay vì app.
            if (key.length == 1) searchQuery.append(key)
            queryView.text = searchQuery.toString().ifEmpty { getString(R.string.klipy_search_hint) }
            return
        }
        val ic = currentInputConnection ?: return
        if (symbolMode) {
            commitComposing()
            ic.commitText(key, 1)
            return
        }
        var ch = key
        if (shiftOn && ch.length == 1 && ch[0].isLetter()) {
            ch = ch.uppercase()
            shiftOn = false
            refreshKeyLabels()
        }
        if (ch == "z" || ch == "Z") {
            // z: xóa dấu của âm tiết đang gõ (nếu có), còn không thì gõ chữ z.
            val toneIdx = TelexEngine.findToneKeyIndex(composing.toString())
            if (toneIdx >= 0) {
                composing.deleteCharAt(toneIdx)
            } else {
                composing.append(ch)
            }
        } else {
            // Gõ thường — kể cả phím dấu (s/f/r/x/j): chỉ append vào
            // buffer, TelexEngine.compose() lo bấm đúp thì hủy dấu,
            // bấm dấu khác thì thay dấu, tự ngừng khi không phải tiếng Việt.
            composing.append(ch)
        }
        updateComposing()
    }

    private fun updateComposing() {
        val ic = currentInputConnection ?: return
        if (composing.isEmpty()) {
            ic.finishComposingText()
            return
        }
        val composed = TelexEngine.compose(composing.toString())
        ic.setComposingText(composed, 1)
    }

    private fun commitComposing() {
        val ic = currentInputConnection ?: return
        if (composing.isEmpty()) return
        ic.commitText(TelexEngine.compose(composing.toString()), 1)
        composing.clear()
    }

    private fun onBackspace() {
        if (imeMode == ImeMode.SEARCH) {
            if (searchQuery.isNotEmpty()) searchQuery.deleteCharAt(searchQuery.length - 1)
            queryView.text = searchQuery.toString().ifEmpty { getString(R.string.klipy_search_hint) }
            return
        }
        val ic = currentInputConnection ?: return
        if (composing.isNotEmpty()) {
            // Xóa cả ký tự có dấu một lần (vd "cá"→"c", "ầ"→"", "â"→""),
            // không xóa từng phím thô (giống Gboard/Laban).
            val next = TelexEngine.backspace(composing.toString())
            composing.clear()
            composing.append(next)
            updateComposing()
        } else {
            ic.deleteSurroundingText(1, 0)
        }
    }

    // --- Giữ nút xóa: xóa liên tục như Gboard ---
    private var backspaceRepeatCount = 0

    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            backspaceRepeatCount++
            if (backspaceRepeatCount >= WORD_DELETE_AFTER) {
                deleteWord()
            } else {
                onBackspace()
            }
            // Tăng tốc dần: khoảng cách giảm từ ~90ms xuống tối thiểu 30ms.
            val delay = maxOf(30L, 90L - backspaceRepeatCount * 4L)
            mainHandler.postDelayed(this, delay)
        }
    }

    private fun startBackspaceRepeat() {
        stopBackspaceRepeat()
        backspaceRepeatCount = 0
        onBackspace() // chạm là xóa ngay 1 ký tự
        // Giữ quá 350ms mới bắt đầu lặp (chạm nhanh không bị xóa lố).
        mainHandler.postDelayed(backspaceRepeatRunnable, 350L)
    }

    private fun stopBackspaceRepeat() {
        mainHandler.removeCallbacks(backspaceRepeatRunnable)
    }

    /** Xóa cả từ phía trước con trỏ (khi giữ nút xóa lâu, như Gboard). */
    private fun deleteWord() {
        if (imeMode == ImeMode.SEARCH) {
            if (searchQuery.isEmpty()) return
            var end = searchQuery.length
            while (end > 0 && searchQuery[end - 1] == ' ') end--
            while (end > 0 && searchQuery[end - 1] != ' ') end--
            searchQuery.delete(end, searchQuery.length)
            queryView.text = searchQuery.toString().ifEmpty { getString(R.string.klipy_search_hint) }
            return
        }
        val ic = currentInputConnection ?: return
        if (composing.isNotEmpty()) {
            composing.clear()
            ic.finishComposingText()
            return
        }
        val before = ic.getTextBeforeCursor(64, 0)?.toString() ?: return
        if (before.isEmpty()) return
        var end = before.length
        while (end > 0 && before[end - 1] == ' ') end--
        while (end > 0 && before[end - 1] != ' ') end--
        val count = before.length - end
        if (count > 0) ic.deleteSurroundingText(count, 0)
    }

    private fun onSpace() {
        if (imeMode == ImeMode.SEARCH) {
            searchQuery.append(' ')
            queryView.text = searchQuery.toString()
            return
        }
        val ic = currentInputConnection ?: return
        commitComposing()
        ic.commitText(" ", 1)
    }

    private fun onEnter() {
        if (imeMode == ImeMode.SEARCH) {
            runKlipySearch()
            return
        }
        val ic = currentInputConnection ?: return
        // Enter qua commitText như Space (onSpace): commit phần đang gõ
        // rồi chèn "\n" bằng commitText, không dùng sendKeyEvent — vì
        // commit + sendKeyEvent có thể khiến một số editor chèn lại chữ
        // vừa commit (vd "hello" + Enter → "hellohello", lỗi đã ghi ở
        // AnySoftKeyboard commit 3c2ae19). Lưu ý: hành vi Enter (xuống
        // dòng hay gửi tin) ở app chat vẫn cần kiểm trên máy thật.
        commitComposing()
        ic.commitText("\n", 1)
    }

    // ================= Panel sticker =================

    private fun setupStickerPanel() {
        tabBundled = stickerPanel.findViewById(R.id.tab_bundled)
        tabMine = stickerPanel.findViewById(R.id.tab_mine)
        tabKlipy = stickerPanel.findViewById(R.id.tab_klipy)
        val backBtn = stickerPanel.findViewById<Button>(R.id.btn_back_keyboard)
        val searchBtn = stickerPanel.findViewById<Button>(R.id.btn_klipy_search)
        val clearBtn = stickerPanel.findViewById<Button>(R.id.btn_klipy_clear)
        searchRow = stickerPanel.findViewById(R.id.klipy_search_row)
        queryView = stickerPanel.findViewById(R.id.klipy_query)
        klipyStatus = stickerPanel.findViewById(R.id.klipy_status)
        stickerGrid = stickerPanel.findViewById(R.id.sticker_grid)
        stickerGrid.layoutManager = GridLayoutManager(this, 4)
        stickerGrid.setHasFixedSize(true)

        stickerAdapter = StickerAdapter(
            items = emptyList(),
            onClick = { item ->
                if (item is StickerAdapter.Item.FileItem) onStickerFileClicked(item)
                else if (item is StickerAdapter.Item.KlipyItem) onKlipyClicked(item)
            },
            onLongClick = { item ->
                if (item is StickerAdapter.Item.FileItem) shareStickerFile(item)
            },
        )
        stickerGrid.adapter = stickerAdapter

        tabBundled.setOnClickListener { showPack("bundled") }
        tabMine.setOnClickListener { showPack("mine") }
        tabKlipy.setOnClickListener { showPack("klipy") }
        backBtn.setOnClickListener { showKeyboard() }
        searchBtn.setOnClickListener { runKlipySearch() }
        clearBtn.setOnClickListener {
            searchQuery.clear()
            queryView.text = getString(R.string.klipy_search_hint)
        }
        queryView.setOnClickListener {
            // Bấm vào ô tìm kiếm: hiện bàn phím chữ để gõ từ khóa
            // (trước đây panel che mất bàn phím nên không gõ được).
            imeMode = ImeMode.SEARCH
            enterSearchMode()
        }
        showPack("bundled")
    }

    private fun showStickers() {
        commitComposing()
        imeMode = ImeMode.MEDIA
        keyboardContainer.visibility = View.GONE
        stickerPanel.visibility = View.VISIBLE
        showPack(currentPack)
    }

    private fun showKeyboard() {
        imeMode = ImeMode.TEXT
        stickerPanel.visibility = View.GONE
        keyboardContainer.visibility = View.VISIBLE
        stickerGrid.visibility = View.VISIBLE
        setPanelExpanded(true)
    }

    /** Vào chế độ gõ tìm KLIPY: hiện bàn phím chữ, thu panel lại chỉ còn ô tìm kiếm. */
    private fun enterSearchMode() {
        imeMode = ImeMode.SEARCH
        keyboardContainer.visibility = View.VISIBLE
        stickerGrid.visibility = View.GONE
        klipyStatus.visibility = View.GONE
        setPanelExpanded(false)
    }

    /** Rời chế độ tìm: ẩn bàn phím chữ, hiện lại lưới sticker, panel về cỡ đầy đủ. */
    private fun exitSearchMode() {
        imeMode = ImeMode.MEDIA
        keyboardContainer.visibility = View.GONE
        stickerGrid.visibility = View.VISIBLE
        setPanelExpanded(true)
    }

    /** Panel thu (chỉ tab + ô tìm) hay mở đầy đủ (232dp, có lưới sticker). */
    private fun setPanelExpanded(expanded: Boolean) {
        val params = stickerPanel.layoutParams
        params.height = if (expanded) dp(232) else ViewGroup.LayoutParams.WRAP_CONTENT
        stickerPanel.layoutParams = params
    }

    private fun updateTabs(packId: String) {
        val tabs = listOf(
            tabBundled to "bundled",
            tabMine to "mine",
            tabKlipy to "klipy",
        )
        for ((btn, id) in tabs) {
            val selected = id == packId
            btn.backgroundTintList = null
            btn.setBackgroundResource(
                if (selected) R.drawable.tab_selected else R.drawable.tab_unselected
            )
            btn.setTextColor(
                ContextCompat.getColor(
                    btn.context,
                    if (selected) android.R.color.white else R.color.tab_text,
                )
            )
        }
    }

    /** Hiện/ẩn dòng trạng thái KLIPY trong panel (hướng dẫn/lỗi), thay cho toast thoáng qua. */
    private fun setKlipyStatus(textRes: Int?) {
        if (textRes == null) {
            klipyStatus.visibility = View.GONE
        } else {
            klipyStatus.setText(textRes)
            klipyStatus.visibility = View.VISIBLE
        }
    }

    private fun showPack(packId: String) {
        currentPack = packId
        updateTabs(packId)
        // Đổi tab thì rời chế độ gõ tìm (nếu đang gõ).
        if (imeMode == ImeMode.SEARCH) exitSearchMode()
        searchRow.visibility = if (packId == "klipy") View.VISIBLE else View.GONE
        when (packId) {
            "klipy" -> {
                stickerAdapter?.submitItems(
                    klipyResults.map { StickerAdapter.Item.KlipyItem(it) }
                )
                val hasKey = !prefs.getString("klipy_api_key", "").isNullOrBlank()
                when {
                    !hasKey -> setKlipyStatus(R.string.klipy_status_no_key)
                    klipyResults.isEmpty() -> setKlipyStatus(R.string.klipy_status_hint)
                    else -> setKlipyStatus(null)
                }
            }
            else -> {
                setKlipyStatus(null)
                // Đọc/copy file ở luồng nền, xong mới gắn vào grid.
                val seq = ++packLoadSeq
                Thread {
                    val stickers = if (packId == "bundled") {
                        StickerStore.getBundledStickers(this)
                    } else {
                        StickerStore.getMyStickers(this)
                    }
                    val items = stickers.map {
                        StickerAdapter.Item.FileItem(it.file, it.mimeType)
                    }
                    mainHandler.post {
                        if (seq == packLoadSeq) stickerAdapter?.submitItems(items)
                    }
                }.start()
            }
        }
    }

    private fun runKlipySearch() {
        val key = prefs.getString("klipy_api_key", "") ?: ""
        if (key.isBlank()) {
            // Chưa có key: thoát chế độ gõ, hiện hướng dẫn ngay trong panel.
            // Toast thoáng qua dễ bị bỏ lỡ, user tưởng tìm không ra gì.
            if (imeMode == ImeMode.SEARCH) exitSearchMode()
            setKlipyStatus(R.string.klipy_status_no_key)
            return
        }
        val query = searchQuery.toString().trim()
        if (query.isEmpty()) return
        exitSearchMode()
        setKlipyStatus(R.string.klipy_status_searching)
        Thread {
            val outcome = KlipyClient.searchWithStatus(key, query)
            mainHandler.post {
                klipyResults = outcome.results
                showPack("klipy")
                // Ghi đè trạng thái theo lý do thật (showPack không biết
                // vì sao kết quả rỗng).
                when (outcome.error) {
                    "invalid_key" -> setKlipyStatus(R.string.klipy_status_invalid)
                    "network" -> setKlipyStatus(R.string.klipy_status_network)
                    "empty" -> setKlipyStatus(R.string.klipy_status_empty)
                }
            }
        }.start()
    }

    // ================= Gửi sticker =================

    private fun onStickerFileClicked(item: StickerAdapter.Item.FileItem) {
        sendStickerFile(item.file, item.mimeType)
    }

    private fun onKlipyClicked(item: StickerAdapter.Item.KlipyItem) {
        Toast.makeText(this, R.string.sticker_downloading, Toast.LENGTH_SHORT).show()
        Thread {
            val file = KlipyClient.downloadToCache(this, item.result)
            mainHandler.post {
                if (file == null) {
                    Toast.makeText(this, R.string.klipy_error, Toast.LENGTH_SHORT).show()
                } else {
                    sendStickerFile(file, item.result.mimeType)
                }
            }
        }.start()
    }

    private fun isMimeSupported(supported: Array<String>?, mimeType: String): Boolean {
        if (supported == null) return false
        val type = mimeType.substringBefore("/")
        return supported.any {
            it == mimeType || it == "$type/*" || it == "image/*"
        }
    }

    /**
     * Gửi sticker — chuỗi gửi theo wmkeyboard (commitImageFile):
     * 1. Chuẩn bị file: GIF động giữ nguyên dạng image/gif (không đổi
     *    sang WebP tĩnh — app nhận chỉ hiện 1 frame); Messenger thì
     *    vuông hóa 512×512 (Messenger bắt sticker vuông); PNG đổi sang
     *    WebP nếu app nhận (Telegram nhận sticker dạng WebP).
     * 2. Thử các MIME theo thứ tự ứng viên (MediaMime.candidatesFor):
     *    WhatsApp: wasticker → webp → png; còn lại: webp → png.
     *    MIME nào app từ chối thì thử MIME tiếp theo, không bỏ cuộc sớm.
     * 3. Tất cả đều thất bại: copy vào clipboard để user dán vào khung
     *    chat (cách các bàn phím khác vẫn làm).
     * Lưu ý trung thực: app nhận (Messenger/Zalo) mới là bên quyết định
     * hiện dạng sticker hay ảnh — bàn phím chỉ gửi đúng định dạng nhất
     * có thể (WebP vuông 512, nền trong suốt).
     */
    private fun sendStickerFile(file: File, mimeType: String) {
        val ic = currentInputConnection ?: return
        val info = currentInputEditorInfo ?: return
        val supported = EditorInfoCompat.getContentMimeTypes(info)
        val targetPkg = info.packageName ?: ""
        val isGif = mimeType == "image/gif"

        var sendFile = file
        var sendMime = mimeType
        if (!isGif) {
            if (MediaMime.isMessenger(targetPkg)) {
                toSquareWebPFile(file)?.let {
                    sendFile = it
                    sendMime = "image/webp"
                }
            } else if (mimeType == "image/png" && isMimeSupported(supported, "image/webp")) {
                toWebPFile(file)?.let {
                    sendFile = it
                    sendMime = "image/webp"
                }
            }
        }

        for (mime in MediaMime.candidatesFor(sendMime, targetPkg)) {
            if (!isMimeSupported(supported, mime)) continue
            val tryFile = fileForMime(sendFile, sendMime, mime) ?: continue
            if (commitContentFile(ic, info, tryFile, mime)) return
        }

        if (copyStickerToClipboard(sendFile, sendMime)) {
            Toast.makeText(this, "App này không nhận sticker, đã copy ảnh — dán vào khung chat nhé", Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(this, R.string.sticker_unsupported, Toast.LENGTH_LONG).show()
        }
    }

    /** Gửi 1 file bằng commitContent, trả về true nếu app nhận. */
    private fun commitContentFile(
        ic: android.view.inputmethod.InputConnection,
        info: EditorInfo,
        file: File,
        mimeType: String,
    ): Boolean {
        return try {
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
            val contentInfo = InputContentInfoCompat(
                uri,
                ClipDescription("sticker", arrayOf(mimeType)),
                null,
            )
            InputConnectionCompat.commitContent(
                ic, info, contentInfo,
                InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION,
                null,
            )
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Lấy file đúng định dạng cho MIME cần gửi:
     * - wasticker dùng chung file WebP (chỉ khác nhãn MIME).
     * - png từ webp: transcode sang PNG (khi app từ chối WebP).
     * - webp từ png: đổi sang WebP.
     * Trả về null khi không đổi được.
     */
    private fun fileForMime(file: File, fileMime: String, targetMime: String): File? {
        if (targetMime == fileMime) return file
        if (targetMime == MediaMime.WHATSAPP_STICKER && fileMime == "image/webp") return file
        if (targetMime == "image/png" && fileMime == "image/webp") return toPngFile(file)
        if (targetMime == "image/webp" && fileMime == "image/png") return toWebPFile(file)
        return null
    }

    /** Đổi PNG sang WebP (Telegram nhận dạng sticker), cache lại để khỏi đổi nhiều lần. */
    private fun toWebPFile(pngFile: File): File? {
        return try {
            val dir = File(cacheDir, "webp").apply { mkdirs() }
            val out = File(dir, pngFile.nameWithoutExtension + ".webp")
            if (out.exists() && out.lastModified() >= pngFile.lastModified()) return out
            val bitmap = BitmapFactory.decodeFile(pngFile.absolutePath) ?: return null
            // WebP lossy cho nhẹ (dưới giới hạn sticker của app chat) thay vì
            // lossless (file to, app chat có thể hạ thành ảnh).
            FileOutputStream(out).use { stream ->
                bitmap.compress(Bitmap.CompressFormat.WEBP, 85, stream)
            }
            bitmap.recycle()
            out
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Vuông hóa sticker về 512×512, nền trong suốt (Messenger bắt
     * sticker vuông 512). Ảnh không vuông thì đặt vào giữa khung vuông,
     * không cắt, không méo. Ép dung lượng ≤100KB (giới hạn sticker của
     * app chat): nén lần lượt quality 85 → 70 → 55 → 40 cho tới khi
     * đạt, cache lại để khỏi làm nhiều lần.
     */
    private fun toSquareWebPFile(srcFile: File): File? {
        return try {
            val dir = File(cacheDir, "square").apply { mkdirs() }
            val out = File(dir, srcFile.nameWithoutExtension + "_512.webp")
            if (out.exists() && out.lastModified() >= srcFile.lastModified()) return out
            val src = BitmapFactory.decodeFile(srcFile.absolutePath) ?: return null
            val square = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(square)
            val scale = 512f / maxOf(src.width, src.height)
            val w = (src.width * scale).toInt()
            val h = (src.height * scale).toInt()
            val dst = android.graphics.Rect((512 - w) / 2, (512 - h) / 2, (512 + w) / 2, (512 + h) / 2)
            canvas.drawBitmap(src, null, dst, null)
            var quality = 85
            var bytes = ByteArray(0)
            while (quality >= 40) {
                val stream = java.io.ByteArrayOutputStream()
                square.compress(Bitmap.CompressFormat.WEBP, quality, stream)
                bytes = stream.toByteArray()
                if (bytes.size <= 100 * 1024) break
                quality -= 15
            }
            FileOutputStream(out).use { it.write(bytes) }
            src.recycle()
            square.recycle()
            out
        } catch (e: Exception) {
            null
        }
    }

    /** Đổi WebP sang PNG (khi app nhận từ chối WebP nhưng nhận PNG). */
    private fun toPngFile(webpFile: File): File? {
        return try {
            val dir = File(cacheDir, "png").apply { mkdirs() }
            val out = File(dir, webpFile.nameWithoutExtension + ".png")
            if (out.exists() && out.lastModified() >= webpFile.lastModified()) return out
            val bitmap = BitmapFactory.decodeFile(webpFile.absolutePath) ?: return null
            FileOutputStream(out).use { stream ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            }
            bitmap.recycle()
            out
        } catch (e: Exception) {
            null
        }
    }

    /** Copy sticker vào clipboard để dán vào app không nhận commitContent. */
    private fun copyStickerToClipboard(file: File, mimeType: String): Boolean {
        return try {
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
            val clip = ClipData.newUri(contentResolver, "sticker", uri)
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(clip)
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Bấm giữ sticker: chia sẻ qua share sheet (dự phòng khi app không nhận commitContent). */
    private fun shareStickerFile(item: StickerAdapter.Item.FileItem) {
        val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", item.file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = item.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(
            Intent.createChooser(intent, getString(R.string.sticker_share))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
