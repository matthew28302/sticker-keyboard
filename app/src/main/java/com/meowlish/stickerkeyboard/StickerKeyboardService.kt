package com.meowlish.stickerkeyboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.media.AudioManager
import android.provider.Settings as AndroidSettings
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.net.Uri
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.widget.PopupWindow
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
import com.meowlish.stickerkeyboard.stickers.AnimatedImage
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
 *   Messenger vuông hóa 512 cho sticker tĩnh; sticker ĐỘNG gửi file
 *   gốc động (GIF/WebP động, không transcode/vuông hóa), cuối cùng
 *   fallback clipboard bằng chính file gốc (theo wmkeyboard).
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
    // Shift 3 trạng thái như Gboard: tắt / hoa 1 chữ / khóa hoa (double-tap).
    private enum class ShiftState { OFF, ONCE, LOCKED }
    private var shiftState = ShiftState.OFF
    private val shiftOn: Boolean get() = shiftState != ShiftState.OFF
    private var lastShiftTapMs = 0L
    private var symbolMode = false
    private var lastSpaceMs = 0L
    // Khoảng trắng vừa tự thêm sau dấu câu (hoặc double-space ra ". "):
    // bấm space ngay sau đó thì nuốt, không tạo khoảng trắng thứ hai.
    // Cờ bị xóa khi gõ phím khác/xóa/Enter/đổi field/ẩn bàn phím, và
    // onSpace còn kiểm tra văn bản trước con trỏ thật sự kết thúc bằng
    // dấu câu + khoảng trắng mới nuốt (không nuốt space hợp lệ khác).
    private var autoSpacePending = false
    private var autoSpaceAtMs = 0L

    private fun markAutoSpace() {
        autoSpacePending = true
        autoSpaceAtMs = System.currentTimeMillis()
    }

    private fun clearAutoSpace() {
        autoSpacePending = false
    }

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
    private val enterButtons = mutableListOf<Button>()
    private lateinit var suggestionStrip: LinearLayout
    private val suggestionButtons = mutableListOf<Button>()
    private var longPressPopup: PopupWindow? = null
    private val alternateButtons = mutableListOf<Button>()
    // Vị trí X thật của content popup ký tự phụ trên màn hình (sau khi
    // PopupWindow tự dịch vào trong ở mép màn hình), cập nhật trong
    // row.post{} sau show — không suy từ vị trí phím.
    private var alternatePopupContentX = 0f
    private var alternateLastRawX = 0f
    // Row popup ký tự phụ + bước ô thật (ô thu lại khi popup rộng hơn
    // màn hình) để alternateIndex/pickAlternate đọc vị trí content
    // đồng bộ, không phụ thuộc row.post{} đã chạy hay chưa.
    private var alternateRow: LinearLayout? = null
    private var alternateCellPx = 0f
    private var keyPreviewPopup: PopupWindow? = null
    private var keyPreviewLabel: TextView? = null

    // --- Sticker ---
    private var currentPack = "bundled"
    private var klipyResults: List<KlipyClient.KlipyResult> = emptyList()
    // Đang tải/gửi 1 sticker KLIPY: bấm đúp trong lúc chờ không gửi trùng.
    private var klipySendInFlight = false
    // Chống bấm đúp sticker file local: gửi đồng bộ nên cờ in-flight
    // không đủ (tap thứ hai xếp hàng chạy sau tap đầu), dùng mốc thời
    // gian — cùng 1 file trong 600ms chỉ gửi 1 lần (vòng sửa 3).
    private var lastFileSendPath: String? = null
    private var lastFileSendAtMs = 0L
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
        getSharedPreferences(KeyboardSettings.PREFS_NAME, MODE_PRIVATE)
    }

    // Settings hiện tại, nạp lại mỗi lần bàn phím hiện (applySettings)
    // để đổi trong app rồi mở lại bàn phím là ăn ngay.
    private var settings: KeyboardSettings.Snapshot =
        KeyboardSettings.Snapshot()

    // Mọi phím + vai trò màu để theme/chiều cao/cỡ chữ áp dụng đồng loạt.
    private enum class KeyKind { NORMAL, FUNC, ENTER }
    private data class KeyRef(val button: Button, val key: String, val kind: KeyKind)
    private val allKeyRefs = mutableListOf<KeyRef>()
    private val stickerKeyButtons = mutableListOf<Button>()
    private var numberRowView: LinearLayout? = null
    // View panel cần đổi màu theo theme.
    private var panelSearchBtn: Button? = null
    private var panelClearBtn: Button? = null
    private var panelBackBtn: Button? = null
    private var panelGetKeyBtn: Button? = null
    private var panelOpenAppBtn: Button? = null
    private var panelCreditView: TextView? = null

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
        // Hàng số riêng (Settings > Bàn phím): dựng sẵn 1 hàng 1-0 trên
        // cùng của trang chữ, bật/tắt chỉ ẩn/hiện, không dựng lại.
        numberRowView = buildRow(listOf("1","2","3","4","5","6","7","8","9","0"))
        lettersContainer.addView(numberRowView)
        buildRows(lettersContainer, lettersRows)
        buildRows(symbolsContainer, symbolsRows)
        refreshKeyLabels()
        updateEnterLabels(currentInputEditorInfo)

        keyboardContainer.addView(lettersContainer)
        keyboardContainer.addView(symbolsContainer)

        stickerPanel = layoutInflater.inflate(R.layout.sticker_panel, root, false)
        setupStickerPanel()

        suggestionStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42),
            )
            setBackgroundColor(ContextCompat.getColor(context, R.color.keyboard_bg))
        }
        repeat(3) {
            val btn = Button(this).apply {
                textSize = 16f
                backgroundTintList = null
                setBackgroundResource(R.drawable.key_background)
                setTextColor(ContextCompat.getColor(context, R.color.key_text))
                layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply {
                    setMargins(dp(3), dp(3), dp(3), dp(3))
                }
                visibility = View.INVISIBLE
                setOnClickListener { v ->
                    val word = (v as Button).text.toString()
                    if (word.isNotEmpty()) acceptSuggestion(word)
                }
            }
            suggestionButtons.add(btn)
            suggestionStrip.addView(btn)
        }

        // Panel ở TRÊN, bàn phím ở DƯỚI: khi tìm KLIPY (SEARCH) ô tìm
        // nằm trên bàn phím như Gboard, không bị bàn phím che ở trên
        // còn ô tìm tụt xuống đáy.
        root.addView(stickerPanel)
        root.addView(suggestionStrip)
        root.addView(keyboardContainer)
        stickerPanel.visibility = View.GONE
        rootView = root
        applySettings()
        return root
    }

    override fun onWindowShown() {
        super.onWindowShown()
        // Đổi Settings trong app rồi quay lại gõ: nạp lại + áp dụng ngay.
        if (rootView != null) {
            applySettings()
            refreshSuggestions()
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        applySettings()
        // Đổi field giữa chừng (app tự chuyển ô) cũng phải dừng repeat/
        // popup như khi ẩn bàn phím, kẻo repeat xóa tiếp ở ô mới.
        stopBackspaceRepeat()
        resetDeleteGesture()
        clearAutoSpace()
        longPressPopup?.dismiss()
        hideKeyPreview()
        // Ý định (1) CHỐT GIỮ chữ: finishComposingText chỉ gỡ gạch
        // chân, chữ composing thành chữ thường — đúng khi đổi field.
        finishComposingKeepText()
        // Visibility phải khớp imeMode: ẩn khi đang panel/SEARCH rồi
        // mở lại thì về bàn phím chữ, không để panel/ô tìm còn hiện
        // trong khi gõ đi vào app.
        resetInputViewToText()
        updateEnterLabels(info)
        // Ô số/điện thoại/ngày giờ: mở sẵn trang ký tự số.
        val cls = (info?.inputType ?: 0) and InputType.TYPE_MASK_CLASS
        if (::lettersContainer.isInitialized) {
            setSymbolMode(
                cls == InputType.TYPE_CLASS_NUMBER ||
                    cls == InputType.TYPE_CLASS_PHONE ||
                    cls == InputType.TYPE_CLASS_DATETIME
            )
        }
        maybeAutoCapitalize()
        refreshSuggestions()
    }

    /**
     * Ý định (1) CHỐT GIỮ chữ composing: finishComposingText() gỡ
     * gạch chân và giữ nguyên chữ thành chữ thường. Chỉ dùng khi đổi
     * field / nhảy con trỏ / ẩn bàn phím. TUYỆT ĐỐI không dùng để xóa
     * (xóa phải setComposingText("", 1) — xem deleteComposingFromEditor).
     */
    private fun finishComposingKeepText() {
        if (composing.isNotEmpty()) {
            currentInputConnection?.finishComposingText()
        }
        composing.clear()
    }

    /**
     * Ý định (2) XÓA chữ composing khỏi editor: thay vùng composing
     * bằng rỗng rồi mới finish gỡ span còn sót. finishComposingText()
     * một mình sẽ CHỐT chữ lại chứ không xóa (lỗi chặn audit r2).
     */
    private fun deleteComposingFromEditor(ic: android.view.inputmethod.InputConnection) {
        composing.clear()
        ic.setComposingText("", 1)
        ic.finishComposingText()
    }

    /** Reset visibility về bàn phím chữ, khớp imeMode = TEXT. */
    private fun resetInputViewToText() {
        imeMode = ImeMode.TEXT
        if (::stickerPanel.isInitialized) {
            stickerPanel.visibility = View.GONE
            setPanelExpanded(true)
        }
        if (::keyboardContainer.isInitialized) {
            keyboardContainer.visibility = View.VISIBLE
        }
        if (::stickerGrid.isInitialized) {
            stickerGrid.visibility = View.VISIBLE
        }
    }

    /** Loại ô đang nhập: mật khẩu / email-url / số / thường. */
    private fun fieldVariation(): Int =
        (currentInputEditorInfo?.inputType ?: 0) and InputType.TYPE_MASK_VARIATION

    private fun isPasswordField(): Boolean = fieldVariation() in setOf(
        InputType.TYPE_TEXT_VARIATION_PASSWORD,
        InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
        InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
    ) || (currentInputEditorInfo?.inputType ?: 0) and InputType.TYPE_MASK_CLASS ==
        InputType.TYPE_CLASS_NUMBER &&
        fieldVariation() == InputType.TYPE_NUMBER_VARIATION_PASSWORD

    /** Ô có cấu trúc (email/url/mật khẩu/số): tắt double-space, gợi ý, auto-cap. */
    private fun isStructuredField(): Boolean {
        val info = currentInputEditorInfo ?: return false
        if (isPasswordField()) return true
        if (info.inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) {
            return true
        }
        return fieldVariation() in setOf(
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_URI,
        )
    }

    private fun suggestionsAllowed(): Boolean {
        val info = currentInputEditorInfo ?: return false
        if (isStructuredField()) return false
        return info.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS == 0
    }

    /**
     * Con trỏ nhảy sang chỗ khác giữa chừng: chốt phần đang gõ rồi xóa
     * buffer, không để âm tiết cũ dính vào vị trí mới.
     */
    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int,
        newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(
            oldSelStart, oldSelEnd, newSelStart, newSelEnd,
            candidatesStart, candidatesEnd,
        )
        // Con trỏ bị dời đi nơi khác (chạm chọn vị trí) sau khi khoảng
        // trắng tự động đã ổn định: bỏ cờ nuốt space. Cập nhật chọn do
        // chính commit dấu câu + khoảng trắng gây ra đến ngay sau đó
        // (trong 500ms) thì giữ cờ.
        if (autoSpacePending &&
            System.currentTimeMillis() - autoSpaceAtMs > 500
        ) {
            clearAutoSpace()
        }
        if (composing.isNotEmpty() && candidatesEnd >= 0 &&
            newSelStart != candidatesEnd
        ) {
            // Nhảy con trỏ: chốt giữ chữ (ý định 1), không xóa.
            finishComposingKeepText()
            refreshSuggestions()
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        stopBackspaceRepeat()
        resetDeleteGesture()
        clearAutoSpace()
        longPressPopup?.dismiss()
        hideKeyPreview()
        // Ẩn bàn phím: chốt giữ chữ (ý định 1), không xóa âm tiết dở.
        finishComposingKeepText()
        // Panel/SEARCH visibility reset theo imeMode để lần mở sau
        // không thấy panel mở trong khi đang gõ vào app.
        resetInputViewToText()
    }

    // ================= Bàn phím =================

    private val lettersRows = listOf(
        listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"),
        listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"),
        listOf("SHIFT", "z", "x", "c", "v", "b", "n", "m", "DEL"),
        listOf("?123", ",", "STICKER", "SPACE", ".", "ENTER"),
    )

    private val symbolsRows = listOf(
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
        listOf("@", "#", "$", "%", "&", "*", "-", "+", "(", ")"),
        listOf("SHIFT", "!", "\"", "'", ":", ";", "/", "?", "DEL"),
        listOf("ABC", ",", "STICKER", "SPACE", ".", "ENTER"),
    )

    private fun buildRows(container: LinearLayout, rows: List<List<String>>) {
        for (row in rows) container.addView(buildRow(row))
    }

    private fun buildRow(row: List<String>): LinearLayout {
        val rowView = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        for (key in row) rowView.addView(makeKeyButton(key))
        return rowView
    }

    private fun makeKeyButton(key: String): Button {
        val weight = when (key) {
            "SPACE" -> 3.4f
            "SHIFT", "DEL", "?123", "ABC" -> 1.5f
            "ENTER" -> 1.5f
            "STICKER" -> 1.2f
            else -> 1f
        }
        val label = when (key) {
            "SHIFT" -> "⇧"
            "DEL" -> "⌫"
            "SPACE" -> ""
            "STICKER" -> "\uD83D\uDC31"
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
                // xóa cả từ — như Gboard. Vuốt trái từ Delete xóa cả từ
                // (Gboard/Laban). Chạm nhanh vẫn chỉ xóa 1 ký tự.
                // Trạng thái cử chỉ để ở field (delDownRawX/delSwiped/
                // delDriftPaused...) để onStart/onFinishInputView dừng
                // được cả repeat lẫn hẹn giờ resume khi đổi field.
                setOnTouchListener { v, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            v.isPressed = true
                            keyFeedback(v, "DEL")
                            delDownRawX = event.rawX
                            delStationaryRawX = event.rawX
                            delResumeAnchorRawX = event.rawX
                            delSwiped = false
                            delDriftPaused = false
                            startBackspaceRepeat()
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val left = delDownRawX - event.rawX
                            if (!delSwiped && settings.deleteSwipeWord && left > dp(60)) {
                                delSwiped = true
                                mainHandler.removeCallbacks(delResumeRunnable)
                                onDeleteSwipe()
                                haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
                            } else if (left > dp(12)) {
                                if (!delDriftPaused) {
                                    // Bắt đầu vuốt (hoặc ngón trôi khi
                                    // giữ): dừng repeat NGAY (hủy cả
                                    // lần xóa đầu đang chờ) để vuốt
                                    // không xóa thừa ngoài đúng 1 từ.
                                    // Nhưng nếu ngón đứng yên lại đủ
                                    // lâu thì đó là giữ, không phải
                                    // vuốt — hẹn resume (xem
                                    // delResumeRunnable). Sau khi đã
                                    // resume, chỉ trôi thêm >12dp nữa
                                    // mới pause lại (hysteresis, rung
                                    // nhẹ không giết repeat).
                                    val driftedFurther =
                                        delResumeAnchorRawX - event.rawX > dp(12)
                                    if (!delRepeatResumed || driftedFurther) {
                                        delDriftPaused = true
                                        delRepeatResumed = false
                                        delStationaryRawX = event.rawX
                                        stopBackspaceRepeat()
                                        mainHandler.postDelayed(
                                            delResumeRunnable, 500L,
                                        )
                                    }
                                } else if (kotlin.math.abs(
                                        event.rawX - delStationaryRawX,
                                    ) > dp(3)
                                ) {
                                    // Ngón còn đang dời: chưa phải
                                    // đứng yên, dời mốc + hẹn lại.
                                    delStationaryRawX = event.rawX
                                    mainHandler.removeCallbacks(delResumeRunnable)
                                    mainHandler.postDelayed(
                                        delResumeRunnable, 500L,
                                    )
                                }
                            }
                            true
                        }
                        MotionEvent.ACTION_UP -> {
                            v.isPressed = false
                            stopBackspaceRepeat()
                            // Chạm nhanh (thả trước khi lần xóa đầu kịp
                            // chạy) hoặc trượt nhẹ rồi thả: xóa đúng 1.
                            if (!delSwiped && !delFirstDeleteFired) onBackspace()
                            resetDeleteGesture()
                            true
                        }
                        MotionEvent.ACTION_CANCEL -> {
                            v.isPressed = false
                            stopBackspaceRepeat()
                            resetDeleteGesture()
                            true
                        }
                        else -> false
                    }
                }
            } else if (key == "SPACE") {
                // Vuốt ngang trên spacebar di chuyển con trỏ (Gboard);
                // chạm thả tại chỗ vẫn là khoảng trắng.
                var downX = 0f
                var cursorSteps = 0
                var cursorMoved = false
                setOnTouchListener { v, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            v.isPressed = true
                            keyFeedback(v, "SPACE")
                            downX = event.x
                            cursorSteps = 0
                            cursorMoved = false
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            // SEARCH: không dời con trỏ, cũng không đếm
                            // bước — thả ra vẫn chèn khoảng trắng.
                            if (imeMode != ImeMode.SEARCH && settings.spaceSwipeCursor) {
                                val steps = ((event.x - downX) / dp(18)).toInt()
                                if (steps != 0) cursorMoved = true
                                while (cursorSteps < steps) { moveCursor(1); cursorSteps++ }
                                while (cursorSteps > steps) { moveCursor(-1); cursorSteps-- }
                            }
                            true
                        }
                        MotionEvent.ACTION_UP -> {
                            v.isPressed = false
                            // Vuốt đi rồi về net 0 bước vẫn là vuốt
                            // con trỏ, không chèn khoảng trắng.
                            if (!cursorMoved) onKey(key)
                            true
                        }
                        MotionEvent.ACTION_CANCEL -> { v.isPressed = false; true }
                        else -> false
                    }
                }
            } else {
                setOnClickListener { v ->
                    keyFeedback(v, key)
                    onKey(key)
                }
                // Popup phóng to ký tự khi chạm (Gboard); nhấn giữ ra ký
                // tự phụ/số, trượt ngón chọn, thả ra chèn.
                val alternates = longPressAlternates(key)
                var altActive = false
                setOnTouchListener { v, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            altActive = false
                            showKeyPreview(v as Button, key)
                            false
                        }
                        MotionEvent.ACTION_MOVE -> {
                            if (altActive) {
                                highlightAlternate(event.rawX)
                                true
                            } else false
                        }
                        MotionEvent.ACTION_UP -> {
                            hideKeyPreview()
                            if (altActive) {
                                altActive = false
                                pickAlternate(event.rawX)
                                true
                            } else false
                        }
                        MotionEvent.ACTION_CANCEL -> {
                            hideKeyPreview()
                            if (altActive) {
                                altActive = false
                                longPressPopup?.dismiss()
                                true
                            } else false
                        }
                        else -> false
                    }
                }
                if (alternates.isNotEmpty()) {
                    setOnLongClickListener { v ->
                        // Tắt popup ký tự phụ trong Settings: nhấn giữ
                        // không hiện popup, cũng không chèn chữ khi thả.
                        if (!settings.longPressAlternates) return@setOnLongClickListener true
                        haptic(v, HapticFeedbackConstants.LONG_PRESS)
                        hideKeyPreview()
                        altActive = true
                        showAlternatesPopup(v, alternates)
                        true
                    }
                }
            }
            if (key == "ENTER") enterButtons.add(this)
            contentDescription = when (key) {
                "SHIFT" -> "Shift"
                "DEL" -> "Xóa"
                "SPACE" -> "Khoảng trắng"
                "ENTER" -> "Enter"
                "STICKER" -> "Sticker mèo"
                "?123" -> "Số và ký tự"
                "ABC" -> "Chữ cái"
                else -> key
            }
            if (key.length == 1 && key[0].isLetter()) {
                tag = key
                letterKeyButtons.add(this)
            }
            if (key == "SHIFT") shiftButtons.add(this)
            if (key == "STICKER") stickerKeyButtons.add(this)
            allKeyRefs.add(
                KeyRef(
                    this, key,
                    when {
                        isEnter -> KeyKind.ENTER
                        isFunc -> KeyKind.FUNC
                        else -> KeyKind.NORMAL
                    },
                ),
            )
        }
    }

    // ================= Settings: áp dụng thật =================

    private fun roundedBg(color: Int, strokeColor: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12).toFloat()
            setColor(color)
            if (strokeColor != null) setStroke(dp(1), strokeColor)
        }

    private fun keyBackground(kind: KeyKind): StateListDrawable {
        val pal = settings.palette
        val (normal, pressed, stroke) = when (kind) {
            KeyKind.NORMAL -> Triple(pal.keyBg, pal.keyPressed, pal.keyStroke)
            KeyKind.FUNC -> Triple(pal.funcBg, pal.funcPressed, pal.keyStroke)
            KeyKind.ENTER -> Triple(pal.accent, pal.accentPressed, null)
        }
        return StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_pressed),
                roundedBg(pressed, stroke),
            )
            addState(intArrayOf(), roundedBg(normal, stroke))
        }
    }

    /**
     * Nạp Settings từ SharedPreferences và áp dụng lên view đã dựng:
     * theme (phím/panel/gợi ý/popup), chiều cao + cỡ chữ phím, hàng số,
     * phím sticker. Các toggle hành vi đọc qua [settings] ngay tại luồng
     * phím. Gọi ở onCreateInputView/onStartInputView/onWindowShown.
     */
    private fun applySettings() {
        settings = KeyboardSettings.load(prefs)
        val pal = settings.palette
        rootView?.setBackgroundColor(pal.keyboardBg)
        if (::suggestionStrip.isInitialized) {
            suggestionStrip.setBackgroundColor(pal.keyboardBg)
            for (btn in suggestionButtons) {
                btn.backgroundTintList = null
                btn.background = keyBackground(KeyKind.NORMAL)
                btn.setTextColor(pal.keyText)
                btn.textSize = settings.keyFontSize.suggestionSp
            }
        }
        val keyHeight = dp(settings.keyboardHeight.keyHeightDp)
        for (ref in allKeyRefs) {
            val btn = ref.button
            (btn.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.height = keyHeight
                btn.layoutParams = lp
            }
            btn.backgroundTintList = null
            btn.background = keyBackground(ref.kind)
            btn.setTextColor(
                when (ref.kind) {
                    KeyKind.ENTER -> pal.onAccent
                    KeyKind.FUNC -> pal.funcText
                    KeyKind.NORMAL -> pal.keyText
                },
            )
            // Enter nhãn dài (actionLabel) cỡ nhỏ hơn, còn lại theo Settings.
            btn.textSize = if (ref.key == "ENTER" &&
                (btn.text?.length ?: 0) > 2
            ) {
                settings.keyFontSize.enterLabelSp
            } else {
                settings.keyFontSize.keySp
            }
            if (ref.key == "STICKER") {
                btn.visibility = if (settings.showStickerKey) {
                    View.VISIBLE
                } else {
                    View.GONE
                }
            }
        }
        numberRowView?.visibility = if (settings.numberRow) {
            View.VISIBLE
        } else {
            View.GONE
        }
        refreshKeyLabels()
        applyPanelTheme()
        // Popup xem trước đang tồn tại: đổi màu/cỡ theo theme mới.
        keyPreviewLabel?.let { label ->
            label.background = keyBackground(KeyKind.NORMAL)
            label.setTextColor(pal.keyText)
            label.textSize = settings.keyFontSize.previewSp
        }
    }

    /** Màu panel sticker theo theme: nền, tab, ô tìm, nút, chữ phụ. */
    private fun applyPanelTheme() {
        if (!::stickerPanel.isInitialized) return
        val pal = settings.palette
        stickerPanel.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = floatArrayOf(
                dp(16).toFloat(), dp(16).toFloat(),
                dp(16).toFloat(), dp(16).toFloat(),
                0f, 0f, 0f, 0f,
            )
            setColor(pal.panelBg)
        }
        if (::queryView.isInitialized) {
            queryView.background = roundedBg(pal.keyBg, pal.keyStroke)
            queryView.setTextColor(pal.mutedText)
        }
        if (::klipyStatus.isInitialized) {
            klipyStatus.setTextColor(pal.mutedText)
        }
        panelCreditView?.setTextColor(pal.mutedText)
        panelSearchBtn?.let {
            it.backgroundTintList = null
            it.background = keyBackground(KeyKind.ENTER)
            it.setTextColor(pal.onAccent)
        }
        panelGetKeyBtn?.let {
            it.backgroundTintList = null
            it.background = keyBackground(KeyKind.ENTER)
            it.setTextColor(pal.onAccent)
        }
        for (btn in listOfNotNull(panelClearBtn, panelBackBtn, panelOpenAppBtn)) {
            btn.backgroundTintList = null
            btn.background = keyBackground(KeyKind.NORMAL)
            btn.setTextColor(pal.mutedText)
        }
        if (::tabBundled.isInitialized) updateTabs(currentPack)
    }

    /** Chỉ đổi nhãn phím chữ + trạng thái phím Shift, không dựng lại bàn phím. */
    private fun refreshKeyLabels() {
        for (btn in letterKeyButtons) {
            val base = btn.tag as? String ?: continue
            btn.text = if (shiftOn) base.uppercase() else base
        }
        val pal = settings.palette
        for (btn in shiftButtons) {
            btn.text = if (shiftState == ShiftState.LOCKED) "⇪" else "⇧"
            btn.backgroundTintList = null
            btn.background = if (shiftOn) {
                roundedBg(pal.accent)
            } else {
                keyBackground(KeyKind.FUNC)
            }
            btn.setTextColor(if (shiftOn) pal.onAccent else pal.funcText)
        }
    }

    private fun setSymbolMode(on: Boolean) {
        symbolMode = on
        lettersContainer.visibility = if (on) View.GONE else View.VISIBLE
        symbolsContainer.visibility = if (on) View.VISIBLE else View.GONE
    }

    private fun haptic(v: View, kind: Int) {
        if (settings.haptic) v.performHapticFeedback(kind)
    }

    /**
     * Âm thanh khi gõ (Settings, mặc định tắt như Gboard): dùng hiệu ứng
     * phím hệ thống của Android, tôn trọng cài đặt âm thanh chạm của máy
     * (SOUND_EFFECTS_ENABLED tắt thì không kêu dù Settings bật).
     */
    private fun keySound(key: String) {
        if (!settings.keySound) return
        val systemOn = AndroidSettings.System.getInt(
            contentResolver, AndroidSettings.System.SOUND_EFFECTS_ENABLED, 1,
        ) != 0
        if (!systemOn) return
        val effect = when (key) {
            "DEL" -> AudioManager.FX_KEYPRESS_DELETE
            "SPACE" -> AudioManager.FX_KEYPRESS_SPACEBAR
            "ENTER" -> AudioManager.FX_KEYPRESS_RETURN
            else -> AudioManager.FX_KEYPRESS_STANDARD
        }
        (getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
            ?.playSoundEffect(effect)
    }

    /** Phản hồi 1 lần bấm phím: rung + âm thanh theo Settings. */
    private fun keyFeedback(v: View, key: String) {
        haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
        keySound(key)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // ================= Xử lý phím =================

    private fun onKey(key: String) {
        if (key != "SPACE") clearAutoSpace()
        when (key) {
            "SHIFT" -> {
                val now = System.currentTimeMillis()
                shiftState = when {
                    shiftState == ShiftState.LOCKED -> ShiftState.OFF
                    shiftState == ShiftState.ONCE && now - lastShiftTapMs < 350 ->
                        ShiftState.LOCKED
                    shiftState == ShiftState.ONCE -> ShiftState.OFF
                    else -> ShiftState.ONCE
                }
                lastShiftTapMs = now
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
            // Đang tìm KLIPY: gõ vào ô tìm kiếm thay vì app (Shift vẫn ăn).
            if (key.length == 1) {
                var ch = key
                if (shiftOn && ch[0].isLetter()) {
                    ch = ch.uppercase()
                    if (shiftState == ShiftState.ONCE) {
                        shiftState = ShiftState.OFF
                        refreshKeyLabels()
                    }
                }
                searchQuery.append(ch)
            }
            queryView.text = searchQuery.toString().ifEmpty { getString(R.string.klipy_search_hint) }
            return
        }
        if (isPasswordField()) {
            // Mật khẩu: commit thẳng từng ký tự, không composing lộ chữ,
            // không Telex, không gợi ý.
            val ic = currentInputConnection ?: return
            var ch = key
            if (shiftOn && ch.length == 1 && ch[0].isLetter()) {
                ch = ch.uppercase()
                if (shiftState == ShiftState.ONCE) {
                    shiftState = ShiftState.OFF
                    refreshKeyLabels()
                }
            }
            ic.commitText(ch, 1)
            return
        }
        val ic = currentInputConnection ?: return
        if (key in setOf(".", ",", "!", "?", ";", ":")) {
            // Dấu câu dính vào từ trước: xóa khoảng trắng thừa ("từ ." → "từ.").
            commitComposing()
            val before = ic.getTextBeforeCursor(2, 0)?.toString() ?: ""
            if (before.endsWith(" ") && before.length >= 2 &&
                (before[before.length - 2].isLetterOrDigit())
            ) {
                ic.deleteSurroundingText(1, 0)
            }
            // Khoảng trắng sau dấu câu (Settings, mặc định tắt): logic
            // dùng chung PunctuationSpacing nhận diện token email/url/
            // domain/scheme/số thập phân/giờ trong cả ô chat thường,
            // không chèn khoảng trắng phá token.
            val textBefore = ic.getTextBeforeCursor(64, 0)?.toString() ?: ""
            val addSpace = PunctuationSpacing.shouldAutoSpace(
                enabled = settings.spaceAfterPunctuation,
                structuredField = isStructuredField(),
                punct = key,
                textBeforePunct = textBefore,
            )
            ic.commitText(if (addSpace) "$key " else key, 1)
            if (key in setOf(".", "!", "?")) lastSpaceMs = 0L
            if (addSpace) {
                markAutoSpace()
                maybeAutoCapitalize()
            }
            refreshSuggestions()
            return
        }
        if (key.length == 1 && key[0].isDigit()) {
            // Hàng số riêng: số commit thẳng, không vào buffer Telex
            // (trang ký tự số cũng vậy qua nhánh symbolMode dưới).
            commitComposing()
            ic.commitText(key, 1)
            refreshSuggestions()
            return
        }
        if (symbolMode) {
            commitComposing()
            ic.commitText(key, 1)
            refreshSuggestions()
            return
        }
        var ch = key
        if (shiftOn && ch.length == 1 && ch[0].isLetter()) {
            ch = ch.uppercase()
            if (shiftState == ShiftState.ONCE) {
                shiftState = ShiftState.OFF
                refreshKeyLabels()
            }
        }
        if (ch == "z" || ch == "Z") {
            // z: gỡ toàn bộ dấu của âm tiết đang gõ (kể cả khi đã thay
            // dấu: casf+z→ca, không hồi dấu cũ), còn không thì gõ chữ z.
            val withoutTone = TelexEngine.removeTone(composing.toString())
            if (withoutTone != null) {
                composing.clear()
                composing.append(withoutTone)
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
        refreshSuggestions()
    }

    private fun updateComposing() {
        val ic = currentInputConnection ?: return
        if (composing.isEmpty()) {
            // Buffer rỗng ở đây nghĩa là vừa XÓA ký tự composing cuối
            // (backspace hết âm tiết, hoặc 'z' gỡ dấu cuối): phải xóa
            // vùng composing khỏi editor (ý định 2). Dùng
            // finishComposingText() ở đây sẽ chốt ký tự cuối lại,
            // không xóa — lỗi chặn audit r2.
            deleteComposingFromEditor(ic)
            return
        }
        val composed = TelexEngine.compose(composing.toString())
        ic.setComposingText(composed, 1)
    }

    private fun commitComposing() {
        val ic = currentInputConnection ?: return
        if (composing.isEmpty()) return
        // Ý định (3) COMMIT THAY THẾ: commitText thay vùng composing
        // bằng chữ đã compose, không finish trước (kẻo nhân đôi).
        ic.commitText(TelexEngine.compose(composing.toString()), 1)
        composing.clear()
    }

    /**
     * Xóa 1 ký tự hiển thị phía trước con trỏ. Trả về số đơn vị
     * UTF-16 đã xóa thật (để đếm trong cử chỉ giữ/vuốt Delete).
     */
    private fun onBackspace(): Int {
        clearAutoSpace()
        if (imeMode == ImeMode.SEARCH) {
            if (searchQuery.isEmpty()) return 0
            val count = graphemeLengthBefore(searchQuery.toString())
            searchQuery.delete(searchQuery.length - count, searchQuery.length)
            queryView.text = searchQuery.toString().ifEmpty { getString(R.string.klipy_search_hint) }
            noteGestureDeleted(count)
            return count
        }
        val ic = currentInputConnection ?: return 0
        val count: Int
        if (composing.isNotEmpty()) {
            // Xóa cả ký tự có dấu một lần (vd "cá"→"c", "ầ"→"", "â"→""),
            // không xóa từng phím thô (giống Gboard/Laban). Buffer hết
            // thì updateComposing xóa vùng composing khỏi editor.
            val beforeLen = TelexEngine.compose(composing.toString()).length
            val next = TelexEngine.backspace(composing.toString())
            composing.clear()
            composing.append(next)
            updateComposing()
            val afterLen = if (next.isEmpty()) 0
                else TelexEngine.compose(next).length
            count = maxOf(0, beforeLen - afterLen)
        } else {
            // Xóa theo grapheme cơ bản: emoji surrogate pair / ZWJ /
            // cờ / dấu tổ hợp không bị cắt nửa UTF-16.
            val before = ic.getTextBeforeCursor(64, 0)?.toString()
            count = when {
                before == null -> 1
                before.isEmpty() -> 0
                else -> graphemeLengthBefore(before)
            }
            if (count > 0) ic.deleteSurroundingText(count, 0)
        }
        noteGestureDeleted(count)
        refreshSuggestions()
        return count
    }

    /**
     * Độ dài UTF-16 của grapheme cluster cuối chuỗi (cơ bản): surrogate
     * pair, chuỗi ZWJ, cặp regional indicator (cờ), dấu tổ hợp /
     * variation selector / skin-tone modifier đi kèm ký tự gốc.
     */
    private fun graphemeLengthBefore(text: String): Int {
        if (text.isEmpty()) return 0
        // Danh sách code point + vị trí UTF-16 của từng cái.
        val cps = mutableListOf<Int>()
        val starts = mutableListOf<Int>()
        var i = 0
        while (i < text.length) {
            val cp = Character.codePointAt(text, i)
            cps.add(cp)
            starts.add(i)
            i += Character.charCount(cp)
        }
        fun isRegionalIndicator(cp: Int) = cp in 0x1F1E6..0x1F1FF
        fun isExtend(cp: Int): Boolean {
            val type = Character.getType(cp)
            return type == Character.NON_SPACING_MARK.toInt() ||
                type == Character.ENCLOSING_MARK.toInt() ||
                cp in 0xFE00..0xFE0F || cp in 0xE0100..0xE01EF ||
                cp in 0x1F3FB..0x1F3FF || cp == 0x200D
        }
        var idx = cps.size - 1
        if (isRegionalIndicator(cps[idx]) && idx >= 1 &&
            isRegionalIndicator(cps[idx - 1])
        ) {
            idx -= 1 // cờ = đúng 1 cặp RI
        } else {
            while (true) {
                while (idx > 0 && isExtend(cps[idx])) idx--
                // Chuỗi ZWJ: ký tự trước ZWJ thuộc cùng cluster.
                if (idx >= 2 && cps[idx - 1] == 0x200D) {
                    idx -= 2
                    continue
                }
                break
            }
        }
        return text.length - starts[idx]
    }

    // --- Giữ nút xóa: xóa liên tục như Gboard ---
    // Vuốt trái Delete xóa đúng 1 từ, không xóa thừa: lần xóa đầu tiên
    // được TRÌ HOÃN 100ms. Vuốt thật thì ngón tay dời >12dp trong khoảng
    // đó -> hủy lần xóa đầu + dừng repeat, tới 60dp mới deleteWord()
    // đúng 1 lần. Chạm nhanh thả trước 100ms thì ACTION_UP xóa 1 ký tự.
    // Giữ yên: xóa đầu ở 100ms, repeat tăng tốc từ 350ms như cũ. Nếu
    // ngón tay đứng yên >100ms (đã xóa 1 ký tự) rồi mới vuốt,
    // onDeleteSwipe() chỉ xóa phần còn lại của từ đó.
    // Hai guard chống lố khi vuốt sau khi đã xóa một phần:
    // (1) delInitialWasWholeWord: lần xóa đầu đã trọn từ 1 ký tự.
    // (2) Đếm ký tự đã xóa trong cử chỉ so với độ dài từ/âm tiết lúc
    //     ACTION_DOWN (delUnitCharsAtDown): repeat ăn hết từ ngắn rồi
    //     mới vuốt thì vuốt không xóa thêm sang từ trước.
    // Ngón trôi >12dp rồi đứng yên 500ms = giữ (không phải vuốt):
    // repeat resume với chu kỳ mới (xóa đầu +100ms, repeat +350ms),
    // không bùng xóa dồn. Trôi thêm >12dp nữa mới pause lại.
    private var backspaceRepeatCount = 0
    private var delFirstDeleteFired = false
    private var delInitialWasWholeWord = false
    private var delGestureActive = false
    private var delUnitCharsAtDown = 0
    private var delCharsDeletedInGesture = 0
    private var delDownRawX = 0f
    private var delStationaryRawX = 0f
    private var delResumeAnchorRawX = 0f
    private var delSwiped = false
    private var delDriftPaused = false
    private var delRepeatResumed = false

    private val backspaceFirstDeleteRunnable = Runnable {
        delFirstDeleteFired = true
        onBackspace()
    }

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

    /** Ngón trôi rồi đứng yên đủ lâu: coi là giữ, chạy lại chu kỳ xóa. */
    private val delResumeRunnable = Runnable {
        if (delGestureActive && delDriftPaused && !delSwiped) {
            delDriftPaused = false
            delRepeatResumed = true
            delResumeAnchorRawX = delStationaryRawX
            mainHandler.postDelayed(backspaceFirstDeleteRunnable, 100L)
            mainHandler.postDelayed(backspaceRepeatRunnable, 350L)
        }
    }

    private fun startBackspaceRepeat() {
        stopBackspaceRepeat()
        backspaceRepeatCount = 0
        delFirstDeleteFired = false
        delGestureActive = true
        delCharsDeletedInGesture = 0
        delRepeatResumed = false
        delUnitCharsAtDown = deleteUnitCharsAtDown()
        delInitialWasWholeWord = initialDeleteIsWholeWord()
        // Trì hoãn lần xóa đầu 100ms để nhận diện vuốt (xem trên).
        mainHandler.postDelayed(backspaceFirstDeleteRunnable, 100L)
        // Giữ quá 350ms mới bắt đầu lặp (chạm nhanh không bị xóa lố).
        mainHandler.postDelayed(backspaceRepeatRunnable, 350L)
    }

    private fun stopBackspaceRepeat() {
        mainHandler.removeCallbacks(backspaceFirstDeleteRunnable)
        mainHandler.removeCallbacks(backspaceRepeatRunnable)
        mainHandler.removeCallbacks(delResumeRunnable)
    }

    /** Kết thúc cử chỉ Delete (thả/hủy/đổi field/ẩn bàn phím). */
    private fun resetDeleteGesture() {
        delGestureActive = false
        delSwiped = false
        delDriftPaused = false
        delRepeatResumed = false
        delCharsDeletedInGesture = 0
        delUnitCharsAtDown = 0
    }

    /** Ghi nhận số ký tự một lần xóa trong cử chỉ đã xóa thật. */
    private fun noteGestureDeleted(count: Int) {
        if (delGestureActive && count > 0) {
            delCharsDeletedInGesture += count
        }
    }

    /**
     * Số ký tự UTF-16 deleteWord() sẽ xóa trên chuỗi [text] trước con
     * trỏ: bỏ qua khoảng trắng/tab cuối rồi xóa từ tới khoảng trắng/
     * tab/xuống dòng — KHÔNG lố qua xuống dòng sang dòng trước. Con
     * trỏ ngay sau xuống dòng thì chỉ xóa chính xuống dòng đó.
     */
    private fun wordDeleteCount(text: String): Int {
        if (text.isEmpty()) return 0
        if (text.endsWith("\r\n")) return 2
        val last = text[text.length - 1]
        if (last == '\n' || last == '\r') return 1
        var end = text.length
        while (end > 0 && (text[end - 1] == ' ' || text[end - 1] == '\t')) end--
        while (end > 0 && text[end - 1] !in " \t\n\r") end--
        return text.length - end
    }

    /** Độ dài từ/âm tiết đích của cử chỉ, chụp lúc ACTION_DOWN. */
    private fun deleteUnitCharsAtDown(): Int {
        if (imeMode == ImeMode.SEARCH) {
            return wordDeleteCount(searchQuery.toString())
        }
        if (composing.isNotEmpty()) {
            return TelexEngine.compose(composing.toString()).length
        }
        val before = currentInputConnection
            ?.getTextBeforeCursor(64, 0)?.toString() ?: return 0
        val count = wordDeleteCount(before)
        // Từ chạm đầu cửa sổ 64 ký tự thì còn dài hơn cửa sổ: coi như
        // chưa xóa hết được, vuốt vẫn được xóa phần còn lại.
        if (count == before.length && before.length == 64 &&
            before[0] !in " \t\n\r"
        ) {
            return Int.MAX_VALUE
        }
        return count
    }

    /**
     * Lần xóa đầu tiên có xóa trọn từ/âm tiết trước con trỏ không?
     * (Từ 1 grapheme, âm tiết composing 1 ký tự hiển thị, xuống dòng,
     * hoặc không có gì để xóa.) Nếu có mà sau đó vuốt thì không xóa
     * thêm nữa.
     */
    private fun initialDeleteIsWholeWord(): Boolean {
        if (imeMode == ImeMode.SEARCH) {
            if (searchQuery.isEmpty()) return true
            return wordDeleteCount(searchQuery.toString()) <=
                graphemeLengthBefore(searchQuery.toString())
        }
        if (composing.isNotEmpty()) {
            return TelexEngine.compose(composing.toString()).length == 1
        }
        val before = currentInputConnection
            ?.getTextBeforeCursor(64, 0)?.toString() ?: return true
        if (before.isEmpty()) return true
        if (deleteUnitCharsAtDown() == Int.MAX_VALUE) return false
        return wordDeleteCount(before) <= graphemeLengthBefore(before)
    }

    /** Vuốt Delete đủ 60dp: tổng xóa đúng 1 từ. */
    private fun onDeleteSwipe() {
        stopBackspaceRepeat()
        if (delFirstDeleteFired && delInitialWasWholeWord) {
            // Lần xóa đầu đã xóa trọn từ rồi — xóa thêm là lố sang từ trước.
            refreshSuggestions()
            return
        }
        if (delUnitCharsAtDown > 0 &&
            delCharsDeletedInGesture >= delUnitCharsAtDown
        ) {
            // Repeat/giữ đã ăn hết từ đích rồi mới vuốt: không lố nữa.
            refreshSuggestions()
            return
        }
        // Chưa xóa gì: deleteWord xóa cả từ. Đã xóa một phần:
        // deleteWord xóa phần còn lại của từ/âm tiết (dừng ở khoảng
        // trắng/xuống dòng), hoặc từ trước + khoảng trắng nếu phần đã
        // xóa là khoảng trắng cuối.
        deleteWord()
    }

    /**
     * Xóa cả từ phía trước con trỏ (khi giữ nút xóa lâu, như Gboard).
     * Trả về số đơn vị UTF-16 đã xóa thật.
     */
    private fun deleteWord(): Int {
        clearAutoSpace()
        if (imeMode == ImeMode.SEARCH) {
            val count = wordDeleteCount(searchQuery.toString())
            if (count == 0) return 0
            searchQuery.delete(searchQuery.length - count, searchQuery.length)
            queryView.text = searchQuery.toString().ifEmpty { getString(R.string.klipy_search_hint) }
            noteGestureDeleted(count)
            return count
        }
        val ic = currentInputConnection ?: return 0
        if (composing.isNotEmpty()) {
            // Xóa âm tiết composing khỏi editor (ý định 2):
            // setComposingText("", 1), KHÔNG finish (finish chốt chữ).
            val count = TelexEngine.compose(composing.toString()).length
            deleteComposingFromEditor(ic)
            noteGestureDeleted(count)
            refreshSuggestions()
            return count
        }
        val before = ic.getTextBeforeCursor(64, 0)?.toString() ?: return 0
        val count = wordDeleteCount(before)
        if (count > 0) ic.deleteSurroundingText(count, 0)
        noteGestureDeleted(count)
        refreshSuggestions()
        return count
    }

    private fun onSpace() {
        if (imeMode == ImeMode.SEARCH) {
            clearAutoSpace()
            searchQuery.append(' ')
            queryView.text = searchQuery.toString()
            return
        }
        val ic = currentInputConnection ?: return
        // Bấm space ngay sau khoảng trắng tự động (dấu câu tự thêm hoặc
        // double-space ra ". "): nuốt lần bấm này, không thành 2 khoảng
        // trắng. Chỉ nuốt khi đang không composing và văn bản trước con
        // trỏ thật sự kết thúc bằng dấu câu + khoảng trắng.
        if (autoSpacePending && composing.isEmpty()) {
            val beforeAuto = ic.getTextBeforeCursor(4, 0)?.toString() ?: ""
            clearAutoSpace()
            if (PunctuationSpacing.endsWithPunctuationSpace(beforeAuto)) {
                lastSpaceMs = 0L
                maybeAutoCapitalize()
                refreshSuggestions()
                return
            }
            // Con trỏ không còn ở chỗ cũ: rơi xuống chèn space bình thường.
        }
        val now = System.currentTimeMillis()
        val word = if (composing.isEmpty()) "" else
            TelexEngine.compose(composing.toString())
        commitComposing()
        if (word.length >= 2) learnWord(word)
        // Double-space ra dấu chấm (Gboard/Laban): "từ␣␣" → "từ. "
        val before = ic.getTextBeforeCursor(3, 0)?.toString() ?: ""
        if (word.isEmpty() && now - lastSpaceMs < 700 &&
            !isStructuredField() &&
            settings.doubleSpacePeriod &&
            before.length >= 2 && before.endsWith(" ") &&
            before[before.length - 2].isLetterOrDigit()
        ) {
            ic.deleteSurroundingText(1, 0)
            ic.commitText(". ", 1)
            lastSpaceMs = 0L
            // ". " của double-space cũng là khoảng trắng tự động: bấm
            // space tiếp theo bị nuốt như sau dấu câu tự thêm.
            markAutoSpace()
        } else {
            ic.commitText(" ", 1)
            lastSpaceMs = now
        }
        maybeAutoCapitalize()
        refreshSuggestions()
    }

    private fun onEnter() {
        clearAutoSpace()
        if (imeMode == ImeMode.SEARCH) {
            runKlipySearch()
            return
        }
        val ic = currentInputConnection ?: return
        commitComposing()
        val info = currentInputEditorInfo
        val decision = if (info == null)
            EnterAction.Decision(EnterAction.Kind.KEY_ENTER, 0, "⏎")
        else
            EnterAction.resolve(info.imeOptions, info.inputType, info.actionId, info.actionLabel)
        when (decision.kind) {
            EnterAction.Kind.ACTION -> ic.performEditorAction(decision.actionId)
            EnterAction.Kind.NEWLINE -> ic.commitText("\n", 1)
            // Ô một dòng không action: gửi KEYCODE_ENTER cho app tự xử lý,
            // không commit newline vào ô một dòng.
            EnterAction.Kind.KEY_ENTER ->
                sendDownUpKeyEvents(android.view.KeyEvent.KEYCODE_ENTER)
        }
        maybeAutoCapitalize()
        refreshSuggestions()
    }

    /** Đổi nhãn phím Enter theo action của ô đang nhập. */
    private fun updateEnterLabels(info: EditorInfo?) {
        val label = if (info == null) "⏎" else
            EnterAction.resolve(info.imeOptions, info.inputType, info.actionId, info.actionLabel).label
        for (btn in enterButtons) {
            btn.text = label
            btn.textSize = if (label.length > 2) {
                settings.keyFontSize.enterLabelSp
            } else {
                settings.keyFontSize.keySp
            }
        }
    }

    /** Tự viết hoa đầu câu như Gboard; không áp dụng cho mật khẩu/số. */
    private fun maybeAutoCapitalize() {
        if (imeMode != ImeMode.TEXT || shiftState == ShiftState.LOCKED) return
        if (!settings.autoCapitalize) return
        if (isStructuredField()) return
        val info = currentInputEditorInfo ?: return
        val type = info.inputType
        if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return
        val variation = type and InputType.TYPE_MASK_VARIATION
        if (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_URI
        ) return
        if (type and InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS != 0) {
            shiftState = ShiftState.LOCKED
            refreshKeyLabels()
            return
        }
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(4, 0)?.toString() ?: ""
        // Chỉ hoa đầu câu khi ô khai CAP_SENTENCES (ô username/tên người
        // không khai thì không tự hoa); CAP_WORDS hoa đầu mỗi từ.
        val capSentences = type and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES != 0
        val sentenceStart = capSentences &&
            (before.isEmpty() || before.endsWith("\n") ||
                Regex("[.!?]\\s+$").containsMatchIn(before))
        val wordStart = type and InputType.TYPE_TEXT_FLAG_CAP_WORDS != 0 &&
            (before.isEmpty() || before.endsWith(" "))
        if (sentenceStart || wordStart) {
            if (shiftState == ShiftState.OFF) {
                shiftState = ShiftState.ONCE
                refreshKeyLabels()
            }
        }
    }

    /** Di chuyển con trỏ 1 ký tự (vuốt spacebar). */
    private fun moveCursor(direction: Int) {
        clearAutoSpace()
        if (imeMode == ImeMode.SEARCH) return
        commitComposing()
        val keyCode = if (direction < 0)
            android.view.KeyEvent.KEYCODE_DPAD_LEFT
        else
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT
        sendDownUpKeyEvents(keyCode)
    }

    /** Ký tự phụ khi nhấn giữ phím (hàng trên ra số như Gboard). */
    private fun longPressAlternates(key: String): List<String> = when (key) {
        "q" -> listOf("1"); "w" -> listOf("2"); "e" -> listOf("3")
        "r" -> listOf("4"); "t" -> listOf("5"); "y" -> listOf("6")
        "u" -> listOf("7"); "i" -> listOf("8"); "o" -> listOf("9")
        "p" -> listOf("0")
        "a" -> listOf("@"); "s" -> listOf("#"); "d" -> listOf("$")
        "f" -> listOf("%"); "g" -> listOf("&"); "h" -> listOf("*")
        "j" -> listOf("-"); "k" -> listOf("+"); "l" -> listOf("=")
        "z" -> listOf("!"); "x" -> listOf("\""); "c" -> listOf("'")
        "v" -> listOf(":"); "b" -> listOf(";"); "n" -> listOf("/")
        "m" -> listOf("?"); "." -> listOf(",", "!", "?", ":", ";", "@", "…")
        "," -> listOf(";", ":")
        // Trang ký tự: nhấn giữ ra ASCII còn thiếu []{}<>\|=~^`_
        "-" -> listOf("_"); "(" -> listOf("[", "{", "<")
        ")" -> listOf("]", "}", ">"); "/" -> listOf("\\", "|")
        "+" -> listOf("="); "'" -> listOf("`"); "\"" -> listOf("~")
        "*" -> listOf("^"); "!" -> listOf("¡"); "?" -> listOf("¿")
        else -> emptyList()
    }

    /**
     * Popup chọn ký tự phụ phía trên phím vừa nhấn giữ.
     *
     * Ô mặc định (phần tử đầu, vd long-press "." -> ",") phải nằm
     * DƯỚI NGÓN khi đứng yên, kể cả phím mép phải: row được đặt sao
     * cho tâm ô mặc định trùng tâm phím rồi kẹp vào màn hình; nếu kẹp
     * làm ô mặc định lệch khỏi ngón (phím "."/"(") thì XOAY thứ tự ô
     * (giữ thứ tự vòng quanh ô mặc định) để ô mặc định rơi đúng ô
     * dưới ngón. Popup rộng hơn màn hình ("." 7 ô) thì thu bước ô
     * cho vừa màn, không để ô cuối tràn ra ngoài.
     */
    private fun showAlternatesPopup(anchor: View, alternates: List<String>) {
        longPressPopup?.dismiss()
        val n = alternates.size
        val screenW = resources.displayMetrics.widthPixels
        // Bước ô: chuẩn 56dp (ô 52 + margin 2+2), thu lại nếu row
        // (n ô + padding 4+4) rộng hơn màn hình.
        val cellPx = minOf(dp(56), (screenW - dp(8)) / maxOf(1, n))
            .coerceAtLeast(dp(28))
        alternateCellPx = cellPx.toFloat()
        val rowW = cellPx * n + dp(8)
        val loc = IntArray(2)
        anchor.getLocationOnScreen(loc)
        val anchorCenterX = loc[0] + anchor.width / 2f
        // Vị trí row mong muốn: tâm ô mặc định trùng tâm phím, kẹp
        // trong màn hình. Đây cũng là mốc content dự đoán đúng để
        // pick trước khi row.post{} chạy không bị lệch ở mép.
        val desiredStart = (anchorCenterX - dp(4) - cellPx / 2f).toInt()
        val clampedStart = desiredStart.coerceIn(0, maxOf(0, screenW - rowW))
        alternatePopupContentX = clampedStart.toFloat()
        // Ô hình học dưới ngón khi đứng yên -> xoay để ô mặc định ở đó.
        val defaultIdx = kotlin.math.floor(
            (anchorCenterX - (clampedStart + dp(4))) / cellPx.toFloat(),
        ).toInt().coerceIn(0, maxOf(0, n - 1))
        val placed = List(n) { i ->
            alternates[(i - defaultIdx).mod(n)]
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg(settings.palette.keyBg, settings.palette.keyStroke)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        alternateRow = row
        val popup = PopupWindow(
            row, ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT, false,
        )
        alternateButtons.clear()
        for (alt in placed) {
            val altBtn = Button(this).apply {
                text = alt
                textSize = settings.keyFontSize.keySp
                backgroundTintList = null
                background = keyBackground(KeyKind.NORMAL)
                setTextColor(settings.palette.keyText)
                layoutParams = LinearLayout.LayoutParams(
                    cellPx - dp(4), dp(52),
                ).apply {
                    setMargins(dp(2), dp(2), dp(2), dp(2))
                }
                setOnClickListener {
                    popup.dismiss()
                    onAlternatePicked(alt)
                }
            }
            alternateButtons.add(altBtn)
            row.addView(altBtn)
        }
        longPressPopup = popup
        popup.showAsDropDown(
            anchor, clampedStart - loc[0],
            -anchor.height - dp(64), Gravity.START,
        )
        highlightAlternate(anchorCenterX)
        row.post {
            val rowLoc = IntArray(2)
            row.getLocationOnScreen(rowLoc)
            alternatePopupContentX = rowLoc[0].toFloat()
            // Tô lại theo vị trí ngón tay mới nhất (user có thể đã trượt).
            highlightAlternate(alternateLastRawX)
        }
    }

    /** Tô sáng ký tự phụ dưới ngón tay khi trượt chọn. */
    private fun highlightAlternate(rawX: Float) {
        alternateLastRawX = rawX
        if (alternateButtons.isEmpty()) return
        val idx = alternateIndex(rawX)
        val pal = settings.palette
        for ((i, btn) in alternateButtons.withIndex()) {
            btn.backgroundTintList = null
            btn.background = if (i == idx) {
                roundedBg(pal.accent)
            } else {
                keyBackground(KeyKind.NORMAL)
            }
            btn.setTextColor(if (i == idx) pal.onAccent else pal.keyText)
        }
    }

    private fun alternateIndex(rawX: Float): Int {
        // Đọc vị trí content THẬT đồng bộ nếu row đã layout (thả ngón
        // trước row.post{} vẫn đúng); chưa layout thì dùng mốc kẹp đã
        // dự đoán lúc show. Bước ô là alternateCellPx thật (có thể đã
        // thu khi popup rộng hơn màn), row padding 4dp.
        alternateRow?.let { row ->
            if (row.width > 0) {
                val rowLoc = IntArray(2)
                row.getLocationOnScreen(rowLoc)
                alternatePopupContentX = rowLoc[0].toFloat()
            }
        }
        val cell = if (alternateCellPx > 0f) alternateCellPx
            else dp(56).toFloat()
        val origin = alternatePopupContentX + dp(4)
        val idx = kotlin.math.floor((rawX - origin) / cell).toInt()
        return idx.coerceIn(0, maxOf(0, alternateButtons.size - 1))
    }

    /** Thả ngón: chèn ký tự phụ đang tô sáng. */
    private fun pickAlternate(rawX: Float) {
        val idx = alternateIndex(rawX)
        val alt = alternateButtons.getOrNull(idx)?.text?.toString()
        longPressPopup?.dismiss()
        if (!alt.isNullOrEmpty()) onAlternatePicked(alt)
    }

    /**
     * Bong bóng phóng to ký tự phía trên phím đang chạm. Chỉ phím ký tự
     * (1 ký tự) mới có preview — phím chức năng (Shift/Enter/?123…)
     * không hiện. Tái dùng 1 PopupWindow + 1 TextView, không tạo mới
     * mỗi lần chạm.
     */
    private fun showKeyPreview(anchor: Button, key: String) {
        if (!settings.keyPreview) return
        if (key.length != 1 || anchor.text.isNullOrEmpty()) return
        val label = keyPreviewLabel ?: TextView(this).apply {
            gravity = Gravity.CENTER
        }.also {
            it.textSize = settings.keyFontSize.previewSp
            it.setTextColor(settings.palette.keyText)
            it.background = keyBackground(KeyKind.NORMAL)
            it.setPadding(dp(14), dp(6), dp(14), dp(6))
        }.also { keyPreviewLabel = it }
        // Theme/cỡ chữ có thể đã đổi từ lần hiện trước.
        label.textSize = settings.keyFontSize.previewSp
        label.setTextColor(settings.palette.keyText)
        label.background = keyBackground(KeyKind.NORMAL)
        label.text = anchor.text
        val popup = keyPreviewPopup ?: PopupWindow(
            label, ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT, false,
        ).apply { isTouchable = false }.also { keyPreviewPopup = it }
        if (popup.isShowing) popup.dismiss()
        popup.showAsDropDown(anchor, 0, -anchor.height - dp(58), Gravity.CENTER)
    }

    private fun hideKeyPreview() {
        // Giữ lại popup/label để tái dùng lần chạm sau.
        keyPreviewPopup?.dismiss()
    }

    private fun onAlternatePicked(text: String) {
        clearAutoSpace()
        if (imeMode == ImeMode.SEARCH) {
            searchQuery.append(text)
            queryView.text = searchQuery.toString()
            return
        }
        val ic = currentInputConnection ?: return
        commitComposing()
        if (text in setOf(".", ",", "!", "?", ";", ":", "…")) {
            // Dấu câu từ popup nhấn giữ cũng ăn khoảng trắng thừa như
            // gõ phím dấu câu trực tiếp ("từ !" -> "từ!").
            val before = ic.getTextBeforeCursor(2, 0)?.toString() ?: ""
            if (before.endsWith(" ") && before.length >= 2 &&
                before[before.length - 2].isLetterOrDigit()
            ) {
                ic.deleteSurroundingText(1, 0)
            }
            if (text in setOf(".", "!", "?")) lastSpaceMs = 0L
        }
        // Popup dấu câu dùng cùng logic nhận diện token như phím trực tiếp.
        val textBeforeAlt = ic.getTextBeforeCursor(64, 0)?.toString() ?: ""
        val addSpaceAlt = PunctuationSpacing.shouldAutoSpace(
            enabled = settings.spaceAfterPunctuation,
            structuredField = isStructuredField(),
            punct = text,
            textBeforePunct = textBeforeAlt,
        )
        ic.commitText(if (addSpaceAlt) "$text " else text, 1)
        if (addSpaceAlt) {
            markAutoSpace()
            maybeAutoCapitalize()
        }
        refreshSuggestions()
    }

    // --- Thanh gợi ý: hoàn thiện tiền tố + từ đã học ---
    private fun learnedWords(): Map<String, Int> {
        val raw = prefs.getString(KeyboardSettings.KEY_LEARNED_WORDS, "") ?: ""
        if (raw.isEmpty()) return emptyMap()
        return raw.split("\n").mapNotNull { line ->
            val parts = line.split("\t")
            if (parts.size == 2) parts[0] to (parts[1].toIntOrNull() ?: 0) else null
        }.toMap()
    }

    /**
     * Chỉ học từ khi ô cho phép gợi ý (không structured field như
     * email/username/mật khẩu/số, không NO_SUGGESTIONS) VÀ app không
     * gắn IME_FLAG_NO_PERSONALIZED_LEARNING (ô ẩn danh/riêng tư).
     */
    /** Ô ẩn danh/riêng tư: app gắn IME_FLAG_NO_PERSONALIZED_LEARNING. */
    private fun isNoPersonalizedLearning(): Boolean {
        val info = currentInputEditorInfo ?: return false
        return info.imeOptions and
            EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
    }

    private fun canLearnWords(): Boolean {
        // Tắt "Học từ đã gõ" trong Settings: không lưu từ mới nào nữa
        // (từ cũ vẫn gợi ý tới khi user bấm Xóa từ đã học).
        if (!settings.learnWords) return false
        if (!suggestionsAllowed()) return false
        return !isNoPersonalizedLearning()
    }

    private fun learnWord(word: String) {
        if (!canLearnWords()) return
        val w = word.lowercase()
        if (w.length < 2 || !w.all { it.isLetter() }) return
        val map = learnedWords().toMutableMap()
        map[w] = (map[w] ?: 0) + 1
        val trimmed = map.entries.sortedByDescending { it.value }.take(200)
        prefs.edit().putString(
            KeyboardSettings.KEY_LEARNED_WORDS,
            trimmed.joinToString("\n") { "${it.key}\t${it.value}" },
        ).apply()
    }

    /** Clipboard có chữ không — chỉ xem mô tả, không đọc nội dung. */
    private fun clipboardHasText(): Boolean {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        if (!cm.hasPrimaryClip()) return false
        val desc = cm.primaryClipDescription ?: return false
        return desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) ||
            desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
    }

    private fun refreshSuggestions() {
        if (!::suggestionStrip.isInitialized) return
        // Ô không cho gợi ý (password/email/url/số/NO_SUGGESTIONS):
        // strip GONE hẳn, không chiếm 42dp trống.
        val show = imeMode == ImeMode.TEXT && settings.showSuggestions &&
            suggestionsAllowed()
        suggestionStrip.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) return
        // Ô ẩn danh (NO_PERSONALIZED_LEARNING): không hiện gợi ý cá
        // nhân — từ đã học và nút Dán đều ẩn, chỉ còn từ điển chung.
        val personalized = !isNoPersonalizedLearning()
        val prefix = if (composing.isEmpty()) "" else
            TelexEngine.compose(composing.toString())
        var suggestions = SuggestionEngine.suggest(
            prefix,
            if (personalized) learnedWords() else emptyMap(),
        )
        if (personalized && prefix.isEmpty() && clipboardHasText()) {
            // Chưa gõ gì: hiện nút Dán nhanh nếu clipboard có chữ. Chỉ
            // kiểm tra mô tả clip ở đây, KHÔNG đọc nội dung (coerceToText
            // mỗi lần refresh gây toast truy cập clipboard); nội dung chỉ
            // đọc khi user bấm Dán trong acceptSuggestion().
            suggestions = listOf("📋 Dán")
        }
        for ((i, btn) in suggestionButtons.withIndex()) {
            val word = suggestions.getOrNull(i)
            btn.text = word ?: ""
            btn.visibility = if (word == null) View.INVISIBLE else View.VISIBLE
        }
    }

    private fun acceptSuggestion(word: String) {
        clearAutoSpace()
        val ic = currentInputConnection ?: return
        if (word == "📋 Dán") {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val text = cm.primaryClip?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)?.coerceToText(this)?.toString()
            if (!text.isNullOrEmpty()) ic.commitText(text, 1)
            refreshSuggestions()
            return
        }
        // Theo Shift/auto-cap: ONCE hoa chữ đầu và tiêu thụ Shift,
        // LOCKED hoa cả từ. Ý định (3) COMMIT THAY THẾ: commitText
        // thay vùng composing nên không finish trước (kẻo giữ tiền tố
        // rồi chèn trùng nhân đôi).
        val cased = when (shiftState) {
            ShiftState.LOCKED -> word.uppercase()
            ShiftState.ONCE -> word.replaceFirstChar { it.uppercaseChar() }
            ShiftState.OFF -> word
        }
        if (shiftState == ShiftState.ONCE) {
            shiftState = ShiftState.OFF
            refreshKeyLabels()
        }
        composing.clear()
        ic.commitText(cased + " ", 1)
        learnWord(word)
        maybeAutoCapitalize()
        refreshSuggestions()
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

        panelBackBtn = backBtn
        panelSearchBtn = searchBtn
        panelClearBtn = clearBtn
        panelCreditView = stickerPanel.findViewById(R.id.klipy_credit)
        tabBundled.setOnClickListener { showPack("bundled") }
        tabMine.setOnClickListener { showPack("mine") }
        tabKlipy.setOnClickListener { showPack("klipy") }
        backBtn.setOnClickListener { showKeyboard() }
        searchBtn.setOnClickListener { runKlipySearch() }
        clearBtn.setOnClickListener {
            searchQuery.clear()
            queryView.text = getString(R.string.klipy_search_hint)
        }
        panelGetKeyBtn = stickerPanel.findViewById(R.id.btn_klipy_get_key)
        panelGetKeyBtn?.setOnClickListener { openKlipyPartner() }
        panelOpenAppBtn = stickerPanel.findViewById(R.id.btn_klipy_open_app)
        panelOpenAppBtn?.setOnClickListener {
            val intent = Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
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
        clearAutoSpace()
        commitComposing()
        imeMode = ImeMode.MEDIA
        refreshSuggestions()
        keyboardContainer.visibility = View.GONE
        stickerPanel.visibility = View.VISIBLE
        showPack(currentPack)
    }

    private fun showKeyboard() {
        resetInputViewToText()
        refreshSuggestions()
    }

    /** Vào chế độ gõ tìm KLIPY: hiện bàn phím chữ, thu panel lại chỉ còn ô tìm kiếm. */
    private fun enterSearchMode() {
        imeMode = ImeMode.SEARCH
        refreshSuggestions()
        keyboardContainer.visibility = View.VISIBLE
        stickerGrid.visibility = View.GONE
        klipyStatus.visibility = View.GONE
        setPanelExpanded(false)
    }

    /** Rời chế độ tìm: ẩn bàn phím chữ, hiện lại lưới sticker, panel về cỡ đầy đủ. */
    private fun exitSearchMode() {
        imeMode = ImeMode.MEDIA
        refreshSuggestions()
        keyboardContainer.visibility = View.GONE
        stickerGrid.visibility = View.VISIBLE
        setPanelExpanded(true)
    }

    /** Panel thu (chỉ tab + ô tìm) hay mở đầy đủ (232dp, có lưới sticker). */
    private fun setPanelExpanded(expanded: Boolean) {
        if (!::stickerPanel.isInitialized) return
        val params = stickerPanel.layoutParams ?: return
        params.height = if (expanded) dp(232) else ViewGroup.LayoutParams.WRAP_CONTENT
        stickerPanel.layoutParams = params
    }

    private fun updateTabs(packId: String) {
        val tabs = listOf(
            tabBundled to "bundled",
            tabMine to "mine",
            tabKlipy to "klipy",
        )
        val pal = settings.palette
        for ((btn, id) in tabs) {
            val selected = id == packId
            btn.backgroundTintList = null
            btn.background = if (selected) {
                roundedBg(pal.accent)
            } else {
                keyBackground(KeyKind.NORMAL)
            }
            btn.setTextColor(if (selected) pal.onAccent else pal.mutedText)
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
        val needKey = textRes == R.string.klipy_status_no_key ||
            textRes == R.string.klipy_status_invalid
        stickerPanel.findViewById<View>(R.id.klipy_key_row).visibility =
            if (needKey) View.VISIBLE else View.GONE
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
                val hasKey = !prefs.getString(KeyboardSettings.KEY_KLIPY_API_KEY, "").isNullOrBlank()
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

    /** Mở thẳng trang lấy key KLIPY, khỏi phải tự Google. */
    private fun openKlipyPartner() {
        try {
            startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://partner.klipy.com"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            Toast.makeText(this, R.string.klipy_open_failed, Toast.LENGTH_LONG).show()
        }
    }

    private fun runKlipySearch() {
        val key = prefs.getString(KeyboardSettings.KEY_KLIPY_API_KEY, "") ?: ""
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
        val nowMs = SystemClock.elapsedRealtime()
        if (item.file.absolutePath == lastFileSendPath &&
            nowMs - lastFileSendAtMs < 600L
        ) return
        lastFileSendPath = item.file.absolutePath
        lastFileSendAtMs = nowMs
        try {
            sendStickerFile(item.file, item.mimeType)
        } catch (e: Exception) {
            Toast.makeText(this, R.string.klipy_error, Toast.LENGTH_SHORT).show()
        }
    }

    private fun onKlipyClicked(item: StickerAdapter.Item.KlipyItem) {
        // Bấm đúp trong lúc đang tải/gửi: bỏ qua, không gửi trùng 2 lần.
        if (klipySendInFlight) return
        klipySendInFlight = true
        // Toast/Thread.start nằm trong try: lỗi ở đây (trước khi thread
        // chạy) phải reset cờ, không kẹt mọi lần bấm KLIPY sau tới khi
        // service tạo lại (vòng sửa 3). Thread đã chạy thì finally ở
        // mainHandler.post reset như cũ — không reset ngay sau start().
        try {
            Toast.makeText(this, R.string.sticker_downloading, Toast.LENGTH_SHORT).show()
            // App đích quyết định format động ưu tiên (Telegram/WhatsApp:
            // WebP động; Zalo/Messenger/khác: GIF động) nên lấy package
            // trước khi tải, prepareForSend kiểm tra động thật trên file.
            val targetPkg = currentInputEditorInfo?.packageName ?: ""
            Thread {
                // Lỗi tải/đọc file phải ra toast, không chết thread im lặng
                // (vòng sửa 2: file WebP hỏng từng crash đúng đường này).
                val prepared = try {
                    KlipyClient.prepareForSend(this, item.result, targetPkg)
                } catch (e: Exception) {
                    null
                }
                mainHandler.post {
                    try {
                        if (prepared == null) {
                            Toast.makeText(this, R.string.klipy_error, Toast.LENGTH_SHORT).show()
                        } else {
                            sendStickerFile(prepared.file, prepared.mimeType)
                        }
                    } catch (e: Exception) {
                        Toast.makeText(this, R.string.klipy_error, Toast.LENGTH_SHORT).show()
                    } finally {
                        klipySendInFlight = false
                    }
                }
            }.start()
        } catch (e: Exception) {
            klipySendInFlight = false
            try {
                Toast.makeText(this, R.string.klipy_error, Toast.LENGTH_SHORT).show()
            } catch (ignored: Exception) {
                // Toast lỗi thì thôi, cờ đã reset là đủ.
            }
        }
    }

    private fun isMimeSupported(supported: Array<String>?, mimeType: String): Boolean {
        if (supported == null) return false
        val type = mimeType.substringBefore("/")
        // "*/*" = app nhận mọi loại (thiếu nó sticker động rơi clipboard).
        return supported.any {
            it == mimeType || it == "*/*" || it == "$type/*" || it == "image/*"
        }
    }

    /**
     * Gửi sticker — chuỗi gửi theo wmkeyboard (commitImageFile):
     * 1. Nhận diện động/tĩnh bằng nội dung file thật (AnimatedImage đọc
     *    frame GIF / chunk ANIM WebP, không đoán theo đuôi/MIME khai).
     *    Sticker ĐỘNG: gửi file gốc động với MIME đúng, tuyệt đối không
     *    transcode PNG-first (Zalo), không vuông hóa 512 (Messenger),
     *    không đổi sang WebP tĩnh — cả ba đều giết animation (lỗi v2.3
     *    user báo: KLIPY động gửi thành tĩnh).
     * 2. Sticker tĩnh giữ đường cũ: Messenger vuông hóa 512×512, PNG đổi
     *    sang WebP nếu app nhận (Telegram nhận sticker dạng WebP), thử
     *    MIME theo MediaMime.candidatesFor (WhatsApp: wasticker → webp
     *    → png; Zalo: png → webp; còn lại: webp → png).
     * 3. Tất cả đều thất bại: copy chính file gốc vào clipboard để user
     *    dán vào khung chat (sticker động vẫn là file động, không bị
     *    hạ thành tĩnh trong im lặng).
     * Lưu ý trung thực: app nhận (Messenger/Zalo) mới là bên quyết định
     * hiện dạng sticker hay ảnh động — bàn phím gửi đúng file động gốc;
     * app nào không nhận MIME động qua commitContent thì fallback
     * clipboard ở bước 3 và toast báo rõ.
     */
    private fun sendStickerFile(file: File, mimeType: String) {
        val ic = currentInputConnection ?: return
        val info = currentInputEditorInfo ?: return
        val supported = EditorInfoCompat.getContentMimeTypes(info)
        val targetPkg = info.packageName ?: ""
        // Động/tĩnh theo nội dung thật: GIF/WebP động không bao giờ đi
        // qua transcode/vuông hóa. GIF tĩnh vẫn gửi nguyên image/gif
        // như cũ (không đổi sang WebP).
        val animated = AnimatedImage.isAnimatedFile(file)
        // MIME gửi theo nội dung thật, không theo nhãn đuôi file/tham số
        // (FileItem lệch nhãn thì candidate từng sai, vòng sửa 2).
        val contentMime = AnimatedImage.mimeOfFile(file) ?: mimeType
        val isGif = contentMime == "image/gif"

        var sendFile = file
        var sendMime = contentMime
        if (!animated && !isGif) {
            if (MediaMime.isMessenger(targetPkg)) {
                toSquareWebPFile(file)?.let {
                    sendFile = it
                    sendMime = "image/webp"
                }
            } else if (contentMime == "image/png" && isMimeSupported(supported, "image/webp")) {
                toWebPFile(file)?.let {
                    sendFile = it
                    sendMime = "image/webp"
                }
            }
        }

        val candidates = if (animated) {
            MediaMime.candidatesForAnimated(sendMime, targetPkg)
        } else {
            MediaMime.candidatesFor(sendMime, targetPkg)
        }
        for (mime in candidates) {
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
            // Khai MIME thật trong ClipDescription thay vì để suy từ đuôi
            // file qua FileProvider (đuôi và nội dung có thể lệch nhau).
            val clip = ClipData(
                ClipDescription("sticker", arrayOf(mimeType)),
                ClipData.Item(uri),
            )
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
