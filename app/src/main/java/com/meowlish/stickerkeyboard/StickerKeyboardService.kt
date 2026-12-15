package com.meowlish.stickerkeyboard

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.util.Log
import android.view.WindowManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.media.AudioManager
import android.provider.Settings as AndroidSettings
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.Build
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
import android.widget.FrameLayout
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
import com.meowlish.stickerkeyboard.clipboard.ClipboardAdapter
import com.meowlish.stickerkeyboard.clipboard.ClipboardHistory
import com.meowlish.stickerkeyboard.clipboard.ClipboardSyncState
import com.meowlish.stickerkeyboard.stickers.StickerSendPlanner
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
 * Mượt (v2.5, ưu tiên số một): phím chữ commit ngay khi chạm xuống
 * (ACTION_DOWN như Gboard/FlorisBoard, không chờ thả ngón); đường
 * mỗi phím không I/O, không đọc SharedPreferences, không dựng lại
 * view/drawable, không Normalizer/Regex cho từng ứng viên gợi ý,
 * không PopupWindow cho preview phím (vẽ overlay trong cùng cửa sổ
 * IME), không truy vấn Settings.System/getSystemService theo phím.
 * Settings snapshot + palette + từ đã học + gợi ý đều cache và chỉ
 * áp dụng lại khi thật sự đổi. View bàn phím dựng 1 lần; lưới
 * sticker/clipboard dùng RecyclerView + DiffUtil + thumbnail đúng
 * cỡ. Clipboard lịch sử kiểu Gboard (ghim, hết hạn 1 giờ, không lưu
 * nội dung nhạy cảm) mở bằng phím 📋.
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
    // Đuôi token dài literal (vòng sửa 4): buffer chạm trần
    // MAX_COMPOSING_RAW thì phần đầu chốt thành chữ thường, phần
    // đuôi còn lại của CÙNG token giữ nguyên văn, không bị Telex
    // ăn dấu (accessibilities...tions không thành ...tión).
    // Cờ tắt ở mọi biên token: space/dấu câu/số thường/Enter/
    // gợi ý/đổi field/ẩn bàn phím (commitComposing/
    // finishComposingKeepText/acceptSuggestion).
    private var composingLiteralTail = false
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
    private var rootView: FrameLayout? = null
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
    // Preview phím là overlay trong cùng cửa sổ IME (v2.5), không
    // còn PopupWindow riêng: mỗi lần chạm không thêm/gỡ cửa sổ hệ
    // thống (binder + window manager) như bản cũ.
    private var keyPreviewLabel: TextView? = null
    private var keyPreviewText: String? = null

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
    // Cache pack mèo có sẵn: mở panel lần sau không đọc đĩa lại.
    @Volatile
    private var bundledItemsCache: List<StickerAdapter.Item>? = null
    private val searchQuery = StringBuilder()
    // Buffer Telex đang gõ trong ô tìm KLIPY (sửa audit v2.5: ô tìm
    // không gõ được tiếng Việt có dấu, "mèo" thành "meof").
    private val searchComposing = StringBuilder()
    // Đuôi token dài literal trong ô tìm KLIPY, như composing chính.
    private var searchLiteralTail = false
    private var stickerAdapter: StickerAdapter? = null
    private var packLoadSeq = 0
    private var klipySearchSeq = 0
    // Cache pack "Của tôi": mở panel không đọc đĩa mỗi lần; vô hiệu
    // khi bàn phím hiện lại (user có thể vừa tạo sticker trong app)
    // và sau khi xóa sticker trong panel.
    @Volatile
    private var mineItemsCache: List<StickerAdapter.Item>? = null
    private var mineEmptyRow: View? = null
    // Gửi sticker file local đang chuẩn bị ở luồng nền: bấm đúp
    // trong lúc chờ không gửi trùng.
    private var fileSendInFlight = false

    /**
     * Chế độ của input view — 1 enum duy nhất, không dùng boolean rời
     * rạc (theo FlorisBoard ImeUiMode). TEXT: bàn phím chữ. MEDIA:
     * panel sticker. SEARCH: đang gõ từ khóa tìm kiếm (bàn phím chữ
     * hiện lại dưới ô tìm). Đổi field / ẩn bàn phím thì reset về TEXT.
     */
    private enum class ImeMode { TEXT, MEDIA, SEARCH, CLIPBOARD }

    private val prefs by lazy {
        getSharedPreferences(KeyboardSettings.PREFS_NAME, MODE_PRIVATE)
    }

    // Settings hiện tại, nạp lại mỗi lần bàn phím hiện (applySettings)
    // để đổi trong app rồi mở lại bàn phím là ăn ngay.
    private var settings: KeyboardSettings.Snapshot =
        KeyboardSettings.Snapshot()

    // Snapshot đã áp dụng lên view: applySettings() được gọi ở cả
    // onStartInputView lẫn onWindowShown mỗi lần mở bàn phím; nếu
    // snapshot không đổi thì bỏ qua toàn bộ việc dựng drawable/gán
    // layoutParams cho ~80 phím (v2.5).
    private var appliedSnapshot: KeyboardSettings.Snapshot? = null

    // Âm thanh phím: AudioManager + cờ hệ thống cache, không
    // getSystemService/truy vấn content provider mỗi phím.
    private var audioManager: AudioManager? = null
    private var systemSoundOn = true
    private var systemSoundCheckedAtMs = 0L

    // Cache chuỗi đã compose: updateComposing + refreshSuggestions
    // dùng chung 1 lần TelexEngine.compose mỗi phím thay vì 2-3 lần.
    private var composedCacheRaw: String? = null
    private var composedCacheValue: String = ""
    private var composedCacheLiteralTail: Boolean = false

    // Từ đã học: cache bộ nhớ là nguồn sự thật (LearnedWordsState,
    // sửa B1 audit v2.5 — bản cũ refresh đọc prefs cũ revert cache,
    // từ vừa học mất). Refresh gợi ý chỉ đọc cache, không đọc prefs
    // mỗi phím; sync với prefs chỉ khi bàn phím hiện/settings đổi.
    private val learnedState = LearnedWordsState()
    private var learnedPersistPending = false

    // Settings đổi từ app (hoặc chính IME ghi prefs): listener đánh
    // dấu dirty, applySettings không nạp prefs lại khi không đổi.
    @Volatile
    private var settingsDirty = true
    private val prefsListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            settingsDirty = true
        }

    // Thế hệ field hiện tại + thứ tự phím xuống: chống residual
    // touch khi đổi field giữa cử chỉ và hoàn tác nhấn giữ sai khi
    // ngón thứ hai gõ chen (B7 audit v2.5).
    private var inputGeneration = 0
    private var keyDownSeq = 0

    // Space chờ chốt (B4): space xuống chưa commit ngay để vuốt
    // cursor/thả ngoài phím hủy được, nhưng phím kế tiếp xuống thì
    // flush space TRƯỚC phím đó — thứ tự a-space-b ra "a b".
    private var pendingSpace = false

    // Shift ONCE do auto-cap tự bật (phân biệt Shift user tự bấm):
    // con trỏ nhảy khỏi đầu câu thì tự tắt lại.
    private var autoCapShift = false

    // Preview phím thuộc phím nào: rollover ngón đầu thả không tắt
    // preview của ngón còn lại.
    private var previewOwnerKey: String? = null
    private val previewAnchorLoc = IntArray(2)
    private val previewRootLoc = IntArray(2)

    // Cache thanh gợi ý: chỉ chạm vào nút khi nội dung thật sự đổi.
    private var lastSuggestionWords: List<String>? = null
    private var lastSuggestionStripVisible: Int? = null

    // Cache "clipboard có chữ": không gọi binder clipboard mỗi lần
    // refresh gợi ý; vô hiệu khi clip đổi/bàn phím hiện lại.
    private var clipHasTextCache: Boolean? = null

    // --- Clipboard lịch sử (v2.5) ---
    // Đồng bộ với Settings qua ClipboardSyncState (sửa B2 audit
    // v2.5: đoạn đã xóa/tắt trong Settings hiện lại từ bộ nhớ IME).
    private val clipboardSync = ClipboardSyncState()
    private var clipboardPanel: LinearLayout? = null
    private var clipboardList: RecyclerView? = null
    private var clipboardAdapter: ClipboardAdapter? = null
    private var clipboardEmptyView: TextView? = null
    private var clipboardClearAllBtn: Button? = null
    private var clipboardBackBtn: Button? = null
    private var clipboardTitleView: TextView? = null
    private var imeWindowShown = false

    // Panel clipboard mở lâu: đoạn quá 1 giờ phải tự biến mất, không
    // dán được nữa (audit v2.5). Timer 30s chỉ chạy khi panel mở.
    private val clipboardExpiryRunnable = object : Runnable {
        override fun run() {
            if (imeMode != ImeMode.CLIPBOARD) return
            refreshClipboardPanel()
            mainHandler.postDelayed(this, 30_000L)
        }
    }

    private fun startClipboardExpiryTimer() {
        mainHandler.removeCallbacks(clipboardExpiryRunnable)
        mainHandler.postDelayed(clipboardExpiryRunnable, 30_000L)
    }

    private fun stopClipboardExpiryTimer() {
        mainHandler.removeCallbacks(clipboardExpiryRunnable)
    }

    /**
     * Nghe copy mới khi IME đang hiển thị. Android 10+ chặn app
     * không focus đọc clipboard; bàn phím mặc định đang hiện thì đọc
     * được qua listener này. Copy lúc bàn phím ẩn không đọc lén —
     * đoạn đó được nạp khi user tự mở panel clipboard (hành động rõ
     * ràng), giống cách Gboard chỉ hiện lịch sử trong panel.
     */
    private val clipChangedListener =
        ClipboardManager.OnPrimaryClipChangedListener {
            clipHasTextCache = null
            if (imeWindowShown) captureCurrentClip()
        }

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

        /**
         * Trần buffer composing thô. Âm tiết Việt tối đa ~9 phím,
         * nhưng token Anh dài (accessibilities 15,
         * responsibilities 16, congratulations 15) phải đối chiếu
         * từ điển trên TOÀN token nên trần nâng 12 -> 48 (vòng sửa
         * 4, audit r3: trần 12 làm đuôi -tions thành -tión).
         * Compose/backspace vẫn O(n) với n <= 48, token literal
         * xóa thẳng ký tự cuối; vượt trần thì chốt phần đầu +
         * cờ đuôi literal, buffer không phình vô hạn.
         */
        private const val MAX_COMPOSING_RAW = 48
    }

    override fun onCreate() {
        super.onCreate()
        settings = KeyboardSettings.load(prefs)
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        audioManager =
            getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val cm = getSystemService(Context.CLIPBOARD_SERVICE)
            as? ClipboardManager
        cm?.addPrimaryClipChangedListener(clipChangedListener)
        // Từ điển Anh hâm nóng ở luồng RIÊNG ngay từ đầu, không
        // xếp sau copy sticker: dựng HashSet 5.589 từ ngoài main
        // thread, phím gõ trước khi xong không chờ (contains trả
        // false ngay khi chưa sẵn, token tự đúng lại ở phím sau).
        Thread { TelexEngine.warmUp() }.start()
        // Hâm nóng ngoài main thread: sticker mèo có sẵn (mở panel
        // không chờ copy file), cache fold gợi ý, parse từ đã học,
        // nạp lịch sử clipboard (dọn đoạn hết hạn).
        Thread {
            StickerStore.getBundledStickers(this)
            SuggestionEngine.warmUp()
            syncLearnedFromPrefs()
            clipboardHistory()
        }.start()
    }

    override fun onDestroy() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE)
            as? ClipboardManager
        cm?.removePrimaryClipChangedListener(clipChangedListener)
        prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        flushLearnedWords()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ================= IME lifecycle =================

    override fun onCreateInputView(): View {
        rootView?.let { cached ->
            (cached.parent as? ViewGroup)?.removeView(cached)
            applySettings()
            return cached
        }
        // Root là FrameLayout: cột chính (panel + gợi ý + bàn phím)
        // cộng overlay preview phím vẽ trong cùng cửa sổ IME.
        val root = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setBackgroundColor(ContextCompat.getColor(context, R.color.keyboard_bg))
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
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

        stickerPanel = layoutInflater.inflate(R.layout.sticker_panel, column, false)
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
                    haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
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
        column.addView(stickerPanel)
        column.addView(suggestionStrip)
        column.addView(keyboardContainer)
        stickerPanel.visibility = View.GONE
        root.addView(column)
        // Overlay preview phím: 1 TextView duy nhất, ẩn/hiện + dời
        // vị trí bằng translation, không PopupWindow mỗi lần chạm.
        keyPreviewLabel = TextView(this).apply {
            gravity = Gravity.CENTER
            visibility = View.GONE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            // Kích thước cố định (sửa B5 audit v2.5): showKeyPreview
            // không measure()/bringToFront() mỗi chạm nữa — hai việc
            // đó hẹn layout toàn bàn phím ở mọi phím bấm. Label là
            // child cuối của root nên luôn nằm trên cùng sẵn.
            layoutParams = FrameLayout.LayoutParams(dp(56), dp(44))
            setPadding(dp(4), dp(2), dp(4), dp(2))
            elevation = dp(6).toFloat()
        }
        root.addView(keyPreviewLabel)
        rootView = root
        // View mới dựng: bắt buộc áp settings lên view này kể cả
        // snapshot không đổi (applySettings trước khi có view không
        // được đánh dấu đã áp dụng — audit v2.5).
        appliedSnapshot = null
        settingsDirty = true
        applySettings()
        return root
    }

    override fun onWindowShown() {
        super.onWindowShown()
        imeWindowShown = true
        clipHasTextCache = null
        mineItemsCache = null
        // Đổi Settings trong app rồi quay lại gõ: nạp lại + áp dụng
        // ngay (applySettings tự bỏ qua nếu snapshot không đổi).
        if (rootView != null) {
            applySettings()
            refreshSuggestions()
        }
    }

    override fun onWindowHidden() {
        imeWindowShown = false
        hideKeyPreview()
        flushLearnedWords()
        super.onWindowHidden()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        applySettings()
        // Đổi field: tăng thế hệ để touch stream đang giữ (popup ký
        // tự phụ/Delete/space) không chèn/xóa vào field mới.
        inputGeneration++
        pendingSpace = false
        // Shift không mang qua field khác (LOCKED ở ô cũ không khóa
        // hoa ô mới); auto-cap tính lại theo field mới ở dưới.
        if (!restarting) {
            shiftState = ShiftState.OFF
            autoCapShift = false
            refreshKeyLabels()
        }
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
        composingLiteralTail = false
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
        stopClipboardExpiryTimer()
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
        clipboardPanel?.let { it.visibility = View.GONE }
    }

    /** Loại ô đang nhập: mật khẩu / email-url / số / thường. */
    private fun fieldVariation(): Int =
        (currentInputEditorInfo?.inputType ?: 0) and InputType.TYPE_MASK_VARIATION

    private fun isPasswordField(): Boolean {
        // when thay setOf: không cấp phát Set ở mỗi phím (hot path).
        val variation = fieldVariation()
        if (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
        ) {
            return true
        }
        return (currentInputEditorInfo?.inputType ?: 0) and
            InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_NUMBER &&
            variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
    }

    /**
     * Ô username/email khai qua hintText (app thường không khai
     * variation riêng cho username): tắt Telex/gợi ý/học từ/auto-cap
     * như ô email, kẻo gõ "maisa" thành "máia" (audit v2.5).
     */
    private fun isUsernameLikeField(): Boolean {
        val hint = currentInputEditorInfo?.hintText?.toString()
            ?.lowercase() ?: return false
        return "username" in hint || "user name" in hint ||
            "tên đăng nhập" in hint || "ten dang nhap" in hint ||
            "email" in hint || "e-mail" in hint || "tài khoản" in hint
    }

    /** Ô có cấu trúc (email/url/username/mật khẩu/số): tắt Telex,
     *  double-space, gợi ý, học từ, auto-cap. */
    private fun isStructuredField(): Boolean {
        val info = currentInputEditorInfo ?: return false
        if (isPasswordField()) return true
        if (info.inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) {
            return true
        }
        val variation = fieldVariation()
        if (variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_URI
        ) {
            return true
        }
        return isUsernameLikeField()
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
        // Con trỏ nhảy/dán/xóa về đầu câu: auto-cap tính lại (chỉ khi
        // không đang composing để không đọc IPC mỗi phím).
        if (composing.isEmpty() && imeMode == ImeMode.TEXT) {
            maybeAutoCapitalize()
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        inputGeneration++
        pendingSpace = false
        stopClipboardExpiryTimer()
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
        listOf("?123", ",", "STICKER", "CLIP", "SPACE", ".", "ENTER"),
    )

    private val symbolsRows = listOf(
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
        listOf("@", "#", "$", "%", "&", "*", "-", "+", "(", ")"),
        listOf("SHIFT", "!", "\"", "'", ":", ";", "/", "?", "DEL"),
        listOf("ABC", ",", "STICKER", "CLIP", "SPACE", ".", "ENTER"),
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
            "SPACE" -> 2.8f
            "SHIFT", "DEL", "?123", "ABC" -> 1.5f
            "ENTER" -> 1.5f
            "STICKER", "CLIP" -> 1.1f
            else -> 1f
        }
        val label = when (key) {
            "SHIFT" -> "⇧"
            "DEL" -> "⌫"
            "SPACE" -> ""
            "STICKER" -> "\uD83D\uDC31"
            "CLIP" -> "\uD83D\uDCCB"
            "ENTER" -> "⏎"
            else -> key
        }
        val isEnter = key == "ENTER"
        val isFunc = key == "SHIFT" || key == "DEL" || key == "?123" ||
            key == "ABC" || key == "STICKER" || key == "CLIP"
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
                var delDownGeneration = -1
                setOnTouchListener { v, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            v.isPressed = true
                            keyFeedback(v, "DEL")
                            keyDownSeq++
                            delDownGeneration = inputGeneration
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
                            // Thả ngoài phím hoặc field đã đổi giữa cử
                            // chỉ thì không xóa (audit v2.5).
                            if (!delSwiped && !delFirstDeleteFired &&
                                delDownGeneration == inputGeneration &&
                                insideBounds(v, event)
                            ) {
                                onBackspace()
                            }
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
                // Space chờ chốt + khóa thứ tự phím (B4 audit v2.5):
                // chạm xuống chưa commit ngay để vuốt cursor/thả
                // ngoài phím hủy được, nhưng phím kế tiếp chạm xuống
                // thì flushPendingSpace() commit space TRƯỚC phím đó
                // — gõ nhanh a↓ space↓ b↓ space↑ ra "a b", không còn
                // "ab " như bản cũ commit space lúc thả.
                // Vuốt ngang trên spacebar di chuyển con trỏ (Gboard).
                var downX = 0f
                var cursorSteps = 0
                var cursorMoved = false
                var spaceDownGeneration = -1
                setOnTouchListener { v, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            v.isPressed = true
                            keyFeedback(v, "SPACE")
                            keyDownSeq++
                            spaceDownGeneration = inputGeneration
                            downX = event.x
                            cursorSteps = 0
                            cursorMoved = false
                            pendingSpace = true
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            // SEARCH: không dời con trỏ, cũng không đếm
                            // bước — thả trong phím vẫn chèn khoảng
                            // trắng, thả ngoài thì hủy.
                            if (pendingSpace &&
                                imeMode != ImeMode.SEARCH &&
                                settings.spaceSwipeCursor
                            ) {
                                val steps = ((event.x - downX) / dp(18)).toInt()
                                if (steps != 0) {
                                    cursorMoved = true
                                    pendingSpace = false
                                }
                                while (cursorSteps < steps) { moveCursor(1); cursorSteps++ }
                                while (cursorSteps > steps) { moveCursor(-1); cursorSteps-- }
                            }
                            true
                        }
                        MotionEvent.ACTION_UP -> {
                            v.isPressed = false
                            // Vuốt đi rồi về net 0 bước vẫn là vuốt
                            // con trỏ, không chèn khoảng trắng. Thả
                            // ngoài phím/field đã đổi: hủy space.
                            if (pendingSpace && !cursorMoved &&
                                spaceDownGeneration == inputGeneration &&
                                insideBounds(v, event)
                            ) {
                                pendingSpace = false
                                onSpace()
                            } else {
                                pendingSpace = false
                            }
                            true
                        }
                        MotionEvent.ACTION_CANCEL -> {
                            v.isPressed = false
                            pendingSpace = false
                            true
                        }
                        else -> false
                    }
                }
            } else {
                // Commit ngay khi chạm xuống (ACTION_DOWN) như
                // Gboard/FlorisBoard — MỌI phím kể cả Enter/?123/ABC/
                // STICKER/CLIP (B4 audit v2.5: bản cũ Enter/function
                // commit lúc thả nên chữ gõ chen trong lúc giữ Enter
                // bị chốt vào trước action). Chữ hiện tức thì, gõ
                // nhanh hai ngón (rollover) không chờ thả ngón.
                // Nhấn giữ ký tự phụ: ký tự đã commit lúc chạm xuống
                // được hoàn tác trước khi chèn ký tự phụ, trừ khi
                // ngón thứ hai đã gõ chen/field đã đổi (B7).
                var suppressClick = false
                var altActive = false
                var downSeqSnapshot = -1
                var downGeneration = -1
                setOnClickListener { v ->
                    if (suppressClick) {
                        suppressClick = false
                        return@setOnClickListener
                    }
                    keyFeedback(v, key)
                    onKey(key)
                }
                val alternates = longPressAlternates(key)
                setOnTouchListener { v, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN,
                        MotionEvent.ACTION_POINTER_DOWN -> {
                            altActive = false
                            downGeneration = inputGeneration
                            showKeyPreview(v as Button, key)
                            suppressClick = true
                            keyFeedback(v, key)
                            captureDownUndo(key, alternates)
                            onKey(key)
                            downUndoState.committedChars =
                                lastDownCommittedChars
                            downUndoState.seq = keyDownSeq
                            downSeqSnapshot = keyDownSeq
                            false
                        }
                        MotionEvent.ACTION_MOVE -> {
                            if (altActive) {
                                highlightAlternate(event.rawX)
                                true
                            } else false
                        }
                        MotionEvent.ACTION_UP,
                        MotionEvent.ACTION_POINTER_UP -> {
                            hideKeyPreview(key)
                            if (altActive) {
                                altActive = false
                                suppressClick = false
                                pickAlternate(
                                    event.rawX,
                                    downSeqSnapshot,
                                    downGeneration,
                                )
                                true
                            } else false
                        }
                        MotionEvent.ACTION_CANCEL -> {
                            hideKeyPreview(key)
                            suppressClick = false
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
                        // Field đã đổi giữa lúc giữ: không mở popup,
                        // không chèn ký tự phụ vào field mới.
                        if (downGeneration != inputGeneration) {
                            suppressClick = false
                            return@setOnLongClickListener true
                        }
                        // Tắt popup ký tự phụ trong Settings: nhấn giữ
                        // không hiện popup; ký tự gốc đã commit lúc
                        // chạm xuống vẫn giữ nguyên như Gboard.
                        if (!settings.longPressAlternates) {
                            suppressClick = false
                            return@setOnLongClickListener true
                        }
                        haptic(v, HapticFeedbackConstants.LONG_PRESS)
                        hideKeyPreview()
                        altActive = true
                        alternateDownSeq = downSeqSnapshot
                        alternateDownGeneration = downGeneration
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
                "CLIP" -> "Bảng tạm"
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
        // Đồng bộ dữ liệu Settings có thể đã đổi ngoài IME (xóa từ
        // đã học, tắt/xóa clipboard): chỉ ở đây khi bàn phím hiện,
        // không phải mỗi phím. Cache bộ nhớ là nguồn sự thật khi
        // prefs không đổi từ bên ngoài (B1/B2 audit v2.5).
        syncLearnedFromPrefs()
        syncClipboardFromPrefs()
        if (rootView == null) {
            // Chưa có view: nạp snapshot hành vi nhưng KHÔNG đánh dấu
            // đã áp dụng — onCreateInputView sẽ áp lên view mới dựng
            // (bản cũ đánh dấu rồi bỏ qua, theme/chiều cao không ăn).
            settings = KeyboardSettings.load(prefs)
            appliedSnapshot = null
            return
        }
        if (!settingsDirty && appliedSnapshot != null) {
            // Mở bàn phím gọi applySettings 2 lần (onStartInputView +
            // onWindowShown) và prefs không đổi: không nạp prefs,
            // không dựng lại drawable/layout cho ~80 phím.
            return
        }
        val loaded = KeyboardSettings.load(prefs)
        settingsDirty = false
        if (loaded == appliedSnapshot) {
            settings = loaded
            return
        }
        settings = loaded
        appliedSnapshot = loaded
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
        // Overlay xem trước: đổi màu/cỡ theo theme mới, 1 lần ở đây
        // thay vì tạo drawable mới mỗi lần chạm phím như bản cũ.
        keyPreviewLabel?.let { label ->
            label.background = keyBackground(KeyKind.NORMAL)
            label.setTextColor(pal.keyText)
            label.textSize = settings.keyFontSize.previewSp
            // Cỡ cố định theo cỡ chữ, đặt 1 lần ở đây: hot path
            // showKeyPreview không measure nữa (B5 audit v2.5).
            val lp = label.layoutParams as? FrameLayout.LayoutParams
            if (lp != null) {
                lp.width = dp(
                    (settings.keyFontSize.previewSp * 1.9f).toInt(),
                )
                lp.height = dp(44)
                label.layoutParams = lp
            }
        }
        keyPreviewText = null
        applyClipboardTheme()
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
    private var renderedShiftState: ShiftState? = null
    private var renderedShiftTheme: KeyboardSettings.ThemeId? = null

    private fun refreshKeyLabels() {
        // Chỉ chạm view khi trạng thái Shift/theme thật sự đổi:
        // setText 26 phím + tạo drawable mỗi lần gọi là layout thừa.
        if (renderedShiftState == shiftState &&
            renderedShiftTheme == settings.theme
        ) {
            return
        }
        renderedShiftState = shiftState
        renderedShiftTheme = settings.theme
        for (btn in letterKeyButtons) {
            val base = btn.tag as? String ?: continue
            val label = if (shiftOn) base.uppercase() else base
            if (btn.text != label) btn.text = label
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
        // Cờ âm thanh hệ thống cache 5 giây: bản cũ truy vấn content
        // provider + getSystemService ở MỖI phím bấm.
        val now = SystemClock.elapsedRealtime()
        if (now - systemSoundCheckedAtMs > 5_000L) {
            systemSoundCheckedAtMs = now
            systemSoundOn = AndroidSettings.System.getInt(
                contentResolver,
                AndroidSettings.System.SOUND_EFFECTS_ENABLED, 1,
            ) != 0
        }
        if (!systemSoundOn) return
        val effect = when (key) {
            "DEL" -> AudioManager.FX_KEYPRESS_DELETE
            "SPACE" -> AudioManager.FX_KEYPRESS_SPACEBAR
            "ENTER" -> AudioManager.FX_KEYPRESS_RETURN
            else -> AudioManager.FX_KEYPRESS_STANDARD
        }
        val manager = audioManager
            ?: (getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
                .also { audioManager = it }
        manager?.playSoundEffect(effect)
    }

    /** Phản hồi 1 lần bấm phím: rung + âm thanh theo Settings. */
    private fun keyFeedback(v: View, key: String) {
        haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
        keySound(key)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // ================= Xử lý phím =================

    /** Chốt space đang chờ trước phím kế tiếp (khóa thứ tự B4). */
    private fun flushPendingSpace() {
        if (pendingSpace) {
            pendingSpace = false
            onSpace()
        }
    }

    /** Ngón thả còn trong bounds phím không (thả ngoài = hủy). */
    private fun insideBounds(v: View, event: MotionEvent): Boolean =
        event.x >= 0f && event.x <= v.width &&
            event.y >= 0f && event.y <= v.height

    /** Tiêu thụ Shift ONCE (chữ/số/dấu câu/ký tự phụ đều tiêu thụ). */
    private fun consumeShiftOnce() {
        if (shiftState == ShiftState.ONCE) {
            shiftState = ShiftState.OFF
            autoCapShift = false
            refreshKeyLabels()
        }
    }

    private fun onKey(key: String) {
        if (key != "SPACE") {
            flushPendingSpace()
            clearAutoSpace()
        }
        keyDownSeq++
        when (key) {
            "SHIFT" -> {
                autoCapShift = false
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
            "CLIP" -> showClipboard()
            else -> lastDownCommittedChars = onTextKey(key)
        }
    }

    /**
     * Xử lý 1 phím ký tự. Trả về số ký tự đã commit thẳng vào editor
     * (dấu câu/ký tự/số/mật khẩu/ô có cấu trúc); 0 khi phím đi vào
     * buffer composing Telex (kể cả ô tìm KLIPY). Số này để hoàn tác
     * đúng khi nhấn giữ chọn ký tự phụ sau khi đã commit lúc chạm
     * xuống (v2.5).
     */
    private fun onTextKey(key: String): Int {
        if (imeMode == ImeMode.SEARCH) {
            return onSearchTextKey(key)
        }
        if (imeMode == ImeMode.MEDIA || imeMode == ImeMode.CLIPBOARD) {
            // Rollover: phím chữ chạm xuống đúng lúc panel vừa mở
            // bằng ngón kia — không gõ xuyên qua panel vào app.
            return 0
        }
        if (isPasswordField() || isStructuredField()) {
            // Mật khẩu/email/url/username/số: commit thẳng từng ký
            // tự, không composing lộ chữ, không Telex bỏ dấu
            // ("maisa" ở ô username giữ nguyên), không gợi ý.
            val ic = currentInputConnection ?: return 0
            var ch = key
            if (shiftOn && ch.length == 1 && ch[0].isLetter()) {
                ch = ch.uppercase()
                consumeShiftOnce()
            }
            ic.commitText(ch, 1)
            return ch.length
        }
        val ic = currentInputConnection ?: return 0
        if (key == "." || key == "," || key == "!" || key == "?" ||
            key == ";" || key == ":"
        ) {
            // Dấu câu dính vào từ trước: xóa khoảng trắng thừa
            // ("từ ." → "từ."). Chốt từ bằng dấu câu cũng học từ.
            commitComposing(learn = true)
            consumeShiftOnce()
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
            // Chỉ đọc 64 ký tự trước con trỏ (IPC sang app đích) khi
            // setting khoảng trắng sau dấu câu đang bật.
            val addSpace = settings.spaceAfterPunctuation &&
                PunctuationSpacing.shouldAutoSpace(
                    enabled = true,
                    structuredField = isStructuredField(),
                    punct = key,
                    textBeforePunct =
                        ic.getTextBeforeCursor(64, 0)?.toString() ?: "",
                )
            ic.commitText(if (addSpace) "$key " else key, 1)
            if (key == "." || key == "!" || key == "?") lastSpaceMs = 0L
            if (addSpace) {
                markAutoSpace()
                maybeAutoCapitalize()
            }
            refreshSuggestions()
            return if (addSpace) 2 else 1
        }
        if (key.length == 1 && key[0].isDigit()) {
            // Hàng số riêng: số commit thẳng, không vào buffer Telex
            // (trang ký tự số cũng vậy qua nhánh symbolMode dưới).
            // Số nằm giữa token dài literal (username123tions) thì
            // đuôi chữ sau số vẫn literal; số sau âm tiết Việt
            // thường thì biên token như cũ.
            val digitInLongToken = composingLiteralTail ||
                (composing.length > 12 &&
                    composedText() == composing.toString())
            commitComposing(learn = true)
            consumeShiftOnce()
            ic.commitText(key, 1)
            if (digitInLongToken) composingLiteralTail = true
            refreshSuggestions()
            return 1
        }
        if (symbolMode) {
            commitComposing(learn = true)
            consumeShiftOnce()
            ic.commitText(key, 1)
            refreshSuggestions()
            return 1
        }
        var ch = key
        if (shiftOn && ch.length == 1 && ch[0].isLetter()) {
            ch = ch.uppercase()
            consumeShiftOnce()
        }
        // Đuôi literal mà buffer đã xóa hết: chỉ còn literal khi
        // ký tự ngay trước con trỏ vẫn là chữ/số của token dài
        // (xóa lùi qua phần đã chốt); đã về khoảng trắng/đầu ô
        // hoặc con trỏ nhảy chỗ khác thì tắt cờ, gõ Việt bình
        // thường. Chỉ đọc IPC ở trạng thái hiếm này.
        if (composing.isEmpty() && composingLiteralTail) {
            val before = ic.getTextBeforeCursor(1, 0)?.toString()
            if (before.isNullOrEmpty() ||
                !before[before.length - 1].isLetterOrDigit()
            ) {
                composingLiteralTail = false
            }
        }
        composingLiteralTail = appendTelexKey(
            composing, ch, composingLiteralTail,
        ) { commitComposing() }
        updateComposing()
        refreshSuggestions()
        return 0
    }

    /**
     * Thêm 1 phím chữ vào buffer Telex [buffer] (composing chính
     * hoặc ô tìm KLIPY), gồm 'z' gỡ dấu và trần buffer. Trả về cờ
     * đuôi literal mới: buffer đạt [MAX_COMPOSING_RAW] thì chốt
     * phần đầu qua [commitOverflow] và phần đuôi của cùng token
     * giữ nguyên văn ([literalTail] true: append thẳng, 'z' cũng
     * là chữ z) — token dài hơn trần không bị Telex ăn đuôi như
     * trần 12 cũ (accessibilities -> accessibilitiế, audit r3),
     * đồng thời buffer không phình vô hạn làm compose/
     * setComposingText toàn chuỗi mỗi phím chậm dần.
     */
    private fun appendTelexKey(
        buffer: StringBuilder,
        ch: String,
        literalTail: Boolean,
        commitOverflow: () -> Unit,
    ): Boolean {
        var tail = literalTail
        if (buffer.length >= MAX_COMPOSING_RAW) {
            commitOverflow()
            tail = true
        }
        if (tail) {
            buffer.append(ch)
            return true
        }
        if (ch == "z" || ch == "Z") {
            // z: gỡ toàn bộ dấu của âm tiết đang gõ (kể cả khi đã thay
            // dấu: casf+z→ca, không hồi dấu cũ), còn không thì gõ z.
            val withoutTone = TelexEngine.removeTone(buffer.toString())
            if (withoutTone != null) {
                buffer.clear()
                buffer.append(withoutTone)
            } else {
                buffer.append(ch)
            }
        } else {
            // Gõ thường — kể cả phím dấu (s/f/r/x/j): chỉ append vào
            // buffer, TelexEngine.compose() lo bấm đúp thì hủy dấu,
            // bấm dấu khác thì thay dấu, tự ngừng khi không phải
            // tiếng Việt.
            buffer.append(ch)
        }
        return false
    }

    /** Chuỗi ô tìm đang compose, đuôi token dài giữ nguyên văn. */
    private fun searchComposedText(): String =
        if (searchLiteralTail) {
            searchComposing.toString()
        } else {
            TelexEngine.compose(searchComposing.toString())
        }

    /** Chốt buffer Telex ô tìm KLIPY vào query đã commit. */
    private fun commitSearchComposing() {
        if (searchComposing.isEmpty()) {
            searchLiteralTail = false
            return
        }
        searchQuery.append(searchComposedText())
        searchComposing.clear()
        searchLiteralTail = false
    }

    /** Vẽ lại ô tìm KLIPY: query đã chốt + âm tiết đang compose. */
    private fun updateSearchQueryView() {
        if (!::queryView.isInitialized) return
        val display = searchQuery.toString() +
            if (searchComposing.isEmpty()) "" else searchComposedText()
        queryView.text = display.ifEmpty {
            getString(R.string.klipy_search_hint)
        }
    }

    /**
     * Gõ trong ô tìm KLIPY: Telex compose như ô thường (gõ "meof"
     * ra "mèo" khớp hint), dấu câu/số/ký tự chốt âm tiết rồi thêm
     * thẳng. Trả về 0 khi phím vào buffer (hoàn tác nhấn giữ khôi
     * phục buffer), 1 khi commit thẳng vào query.
     */
    private fun onSearchTextKey(key: String): Int {
        if (key.length != 1) return 0
        val c = key[0]
        if (c.isLetter() && !symbolMode) {
            var ch = key
            if (shiftOn) {
                ch = ch.uppercase()
                consumeShiftOnce()
            }
            // Đuôi literal đã xóa hết buffer: chỉ còn literal khi
            // query đã chốt vẫn kết thúc bằng chữ/số của token dài.
            if (searchComposing.isEmpty() && searchLiteralTail &&
                (searchQuery.isEmpty() ||
                    !searchQuery[searchQuery.length - 1].isLetterOrDigit())
            ) {
                searchLiteralTail = false
            }
            searchLiteralTail = appendTelexKey(
                searchComposing, ch, searchLiteralTail,
            ) { commitSearchComposing() }
            updateSearchQueryView()
            return 0
        }
        // Số/ký tự giữa token dài literal: đuôi chữ sau vẫn literal.
        val keyInLongToken = c.isDigit() && (searchLiteralTail ||
            (searchComposing.length > 12 &&
                searchComposedText() == searchComposing.toString()))
        commitSearchComposing()
        consumeShiftOnce()
        searchQuery.append(key)
        if (keyInLongToken) searchLiteralTail = true
        updateSearchQueryView()
        return 1
    }

    /**
     * Trạng thái hoàn tác nhấn giữ ký tự phụ, dùng chung 1 instance
     * (chỉ 1 popup tại một thời điểm; ngón thứ hai gõ chen làm
     * [seq] lệch nên hoàn tác tự hủy — B7 audit v2.5, bản cũ khôi
     * phục buffer cũ làm mất chữ ngón kia vừa gõ). Chụp trước khi
     * commit lúc chạm xuống; [committedChars]/[seq] điền sau onKey.
     */
    private class DownUndoState {
        var valid = false
        var mode: ImeMode = ImeMode.TEXT
        var composingBefore: String = ""
        var composingLiteralTailBefore: Boolean = false
        var searchQueryLenBefore: Int = 0
        var searchComposingBefore: String = ""
        var searchLiteralTailBefore: Boolean = false
        var shiftBefore: ShiftState = ShiftState.OFF
        var committedChars: Int = 0
        var seq: Int = -1
    }

    private val downUndoState = DownUndoState()
    private var lastDownCommittedChars = 0

    private fun captureDownUndo(key: String, alternates: List<String>) {
        val st = downUndoState
        st.valid = alternates.isNotEmpty()
        if (!st.valid) return
        st.mode = imeMode
        st.composingBefore = composing.toString()
        st.composingLiteralTailBefore = composingLiteralTail
        st.searchQueryLenBefore = searchQuery.length
        st.searchComposingBefore = searchComposing.toString()
        st.searchLiteralTailBefore = searchLiteralTail
        st.shiftBefore = shiftState
        st.committedChars = 0
    }

    /**
     * Hoàn tác ký tự đã commit lúc chạm xuống (chỉ gọi khi không có
     * phím chen vào và field không đổi). Khôi phục Shift ở MỌI
     * nhánh — bản cũ chỉ nhánh Telex khôi phục, ô tìm/mật khẩu mất
     * Shift ONCE (B7 audit v2.5).
     */
    private fun undoDownCommit() {
        val st = downUndoState
        when {
            st.mode == ImeMode.SEARCH -> {
                if (searchQuery.length > st.searchQueryLenBefore) {
                    searchQuery.delete(
                        st.searchQueryLenBefore, searchQuery.length,
                    )
                }
                searchComposing.clear()
                searchComposing.append(st.searchComposingBefore)
                searchLiteralTail = st.searchLiteralTailBefore
                updateSearchQueryView()
            }
            st.committedChars > 0 -> {
                // Dấu câu/ký tự/mật khẩu đã commit thẳng: xóa đúng số
                // ký tự đó, phần composing trước đó đã chốt thành chữ
                // thường và giữ nguyên.
                currentInputConnection?.deleteSurroundingText(
                    st.committedChars, 0,
                )
                clearAutoSpace()
            }
            else -> {
                // Chữ Telex trong buffer: khôi phục buffer như trước
                // khi chạm, rồi cập nhật vùng composing.
                composing.clear()
                composing.append(st.composingBefore)
                composingLiteralTail = st.composingLiteralTailBefore
                val ic = currentInputConnection
                if (ic != null) {
                    if (composing.isEmpty()) {
                        deleteComposingFromEditor(ic)
                    } else {
                        ic.setComposingText(composedText(), 1)
                    }
                }
            }
        }
        if (shiftState != st.shiftBefore) {
            shiftState = st.shiftBefore
            refreshKeyLabels()
        }
        st.valid = false
    }

    /** Chuỗi composing đã compose, cache theo buffer thô hiện tại. */
    private fun composedText(): String {
        // So sánh tại chỗ với snapshot cache, không toString buffer
        // 2 lần/phím như bản cũ (hot path audit v2.5).
        val cachedRaw = composedCacheRaw
        if (cachedRaw != null && cachedRaw.length == composing.length &&
            composedCacheLiteralTail == composingLiteralTail
        ) {
            var same = true
            for (i in cachedRaw.indices) {
                if (cachedRaw[i] != composing[i]) {
                    same = false
                    break
                }
            }
            if (same) return composedCacheValue
        }
        val raw = composing.toString()
        // Đuôi token dài: nguyên văn, không compose Telex.
        val composed = if (composingLiteralTail) {
            raw
        } else {
            TelexEngine.compose(raw)
        }
        composedCacheRaw = raw
        composedCacheValue = composed
        composedCacheLiteralTail = composingLiteralTail
        return composed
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
        ic.setComposingText(composedText(), 1)
    }

    /**
     * Chốt âm tiết composing thành chữ thường. [learn] = chốt bằng
     * dấu câu/số/Enter/sticker/clipboard cũng học từ như bấm space
     * (audit v2.5: bản cũ chỉ học khi space/chạm gợi ý).
     */
    private fun commitComposing(learn: Boolean = false) {
        val ic = currentInputConnection ?: return
        if (composing.isEmpty()) {
            // Biên token (space/dấu câu/Enter...) kể cả khi đuôi
            // literal đã bị xóa hết buffer: tắt cờ đuôi.
            composingLiteralTail = false
            return
        }
        val word = composedText()
        val wasLiteralTail = composingLiteralTail
        // Ý định (3) COMMIT THAY THẾ: commitText thay vùng composing
        // bằng chữ đã compose, không finish trước (kẻo nhân đôi).
        ic.commitText(word, 1)
        composing.clear()
        composingLiteralTail = false
        // Đuôi token dài là mảnh token, không học thành từ.
        if (learn && !wasLiteralTail && word.length >= 2) {
            learnWord(word)
        }
    }

    /**
     * Xóa 1 ký tự hiển thị phía trước con trỏ. Trả về số đơn vị
     * UTF-16 đã xóa thật (để đếm trong cử chỉ giữ/vuốt Delete).
     */
    private fun onBackspace(): Int {
        clearAutoSpace()
        flushPendingSpace()
        if (imeMode == ImeMode.SEARCH) {
            if (searchComposing.isNotEmpty()) {
                // Xóa 1 ký tự hiển thị của âm tiết đang compose;
                // đuôi literal xóa thẳng ký tự cuối (backspace
                // Telex trên mảnh đuôi có thể bỏ hơn 1 phím).
                val beforeLen = searchComposedText().length
                // Xóa lùi từ token Anh/literal: tiền tố còn lại
                // giữ literal (congratulations -> congr... không
                // thành cỏng, way -> wa không thành ưa).
                if (!searchLiteralTail &&
                    TelexEngine.isLiteralToken(searchComposing.toString())
                ) {
                    searchLiteralTail = true
                }
                val next = if (searchLiteralTail) {
                    searchComposing.toString().dropLast(1)
                } else {
                    TelexEngine.backspace(searchComposing.toString())
                }
                searchComposing.clear()
                searchComposing.append(next)
                updateSearchQueryView()
                val count = maxOf(
                    0,
                    beforeLen - if (next.isEmpty()) 0 else
                        searchComposedText().length,
                )
                noteGestureDeleted(count)
                return count
            }
            if (searchQuery.isEmpty()) return 0
            val count = graphemeLengthBefore(searchQuery.toString())
            searchQuery.delete(searchQuery.length - count, searchQuery.length)
            updateSearchQueryView()
            noteGestureDeleted(count)
            return count
        }
        val ic = currentInputConnection ?: return 0
        val count: Int
        if (composing.isNotEmpty()) {
            // Xóa cả ký tự có dấu một lần (vd "cá"→"c", "ầ"→"", "â"→""),
            // không xóa từng phím thô (giống Gboard/Laban). Buffer hết
            // thì updateComposing xóa vùng composing khỏi editor.
            val beforeLen = composedText().length
            // Xóa lùi từ token Anh/literal: tiền tố còn lại giữ
            // literal (congratulations xóa dần nguyên văn, way ->
            // wa không thành ưa, different -> dif không thành dì).
            // Âm tiết Việt không dấu không vào nhánh này.
            if (!composingLiteralTail &&
                TelexEngine.isLiteralToken(composing.toString())
            ) {
                composingLiteralTail = true
            }
            // Đuôi literal xóa thẳng ký tự cuối, nhanh và đúng
            // (backspace Telex trên mảnh đuôi "tions" có thể bỏ
            // phím dấu và xóa lố hơn 1 ký tự hiển thị).
            val next = if (composingLiteralTail) {
                composing.toString().dropLast(1)
            } else {
                TelexEngine.backspace(composing.toString())
            }
            composing.clear()
            composing.append(next)
            updateComposing()
            val afterLen = if (next.isEmpty()) 0
                else composedText().length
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
        // Xóa về đầu câu thì auto-cap bật lại; xóa khỏi đầu câu thì
        // Shift auto-cap tự tắt (maybeAutoCapitalize tính lại).
        if (composing.isEmpty()) maybeAutoCapitalize()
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
            if (searchComposing.isNotEmpty()) {
                return searchComposedText().length
            }
            return wordDeleteCount(searchQuery.toString())
        }
        if (composing.isNotEmpty()) {
            return composedText().length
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
            if (searchComposing.isNotEmpty()) {
                return searchComposedText().length == 1
            }
            if (searchQuery.isEmpty()) return true
            return wordDeleteCount(searchQuery.toString()) <=
                graphemeLengthBefore(searchQuery.toString())
        }
        if (composing.isNotEmpty()) {
            return composedText().length == 1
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
        flushPendingSpace()
        if (imeMode == ImeMode.SEARCH) {
            if (searchComposing.isNotEmpty()) {
                val count = searchComposedText().length
                searchComposing.clear()
                updateSearchQueryView()
                noteGestureDeleted(count)
                return count
            }
            val count = wordDeleteCount(searchQuery.toString())
            if (count == 0) return 0
            searchQuery.delete(searchQuery.length - count, searchQuery.length)
            // Đã xóa cả từ đã chốt: tắt cờ đuôi literal
            searchLiteralTail = false
            updateSearchQueryView()
            noteGestureDeleted(count)
            return count
        }
        val ic = currentInputConnection ?: return 0
        if (composing.isNotEmpty()) {
            // Xóa âm tiết composing khỏi editor (ý định 2):
            // setComposingText("", 1), KHÔNG finish (finish chốt chữ).
            val count = composedText().length
            deleteComposingFromEditor(ic)
            noteGestureDeleted(count)
            refreshSuggestions()
            return count
        }
        val before = ic.getTextBeforeCursor(64, 0)?.toString() ?: return 0
        val count = wordDeleteCount(before)
        if (count > 0) ic.deleteSurroundingText(count, 0)
        // Đã xóa cả từ đã chốt (kể cả phần đầu token dài): tắt cờ
        // đuôi literal, từ gõ tiếp theo là từ mới.
        composingLiteralTail = false
        noteGestureDeleted(count)
        refreshSuggestions()
        return count
    }

    private fun onSpace() {
        if (imeMode == ImeMode.SEARCH) {
            clearAutoSpace()
            commitSearchComposing()
            searchQuery.append(' ')
            updateSearchQueryView()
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
        val word = if (composing.isEmpty()) "" else composedText()
        commitComposing(learn = true)
        // Double-space ra dấu chấm (Gboard/Laban): "từ␣␣" → "từ. ".
        // Chỉ đọc văn bản trước con trỏ (IPC) khi các điều kiện rẻ
        // đã thỏa, không đọc ở mọi lần bấm space.
        val before = if (word.isEmpty() && now - lastSpaceMs < 700 &&
            settings.doubleSpacePeriod && !isStructuredField()
        ) {
            ic.getTextBeforeCursor(3, 0)?.toString() ?: ""
        } else {
            ""
        }
        if (before.length >= 2 && before.endsWith(" ") &&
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
        commitComposing(learn = true)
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
        // Chỉ hoa đầu câu khi ô khai CAP_SENTENCES (ô username/tên
        // người không khai thì không tự hoa); CAP_WORDS hoa đầu mỗi
        // từ. Ô không khai cờ nào hoặc Shift đã bật sẵn thì thoát
        // trước khi đọc văn bản qua IPC; không biên dịch Regex mỗi
        // lần gọi như bản cũ.
        val capSentences = type and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES != 0
        val capWords = type and InputType.TYPE_TEXT_FLAG_CAP_WORDS != 0
        if (!capSentences && !capWords) return
        // Shift user tự bấm (ONCE không phải auto-cap) thì không đụng.
        if (shiftState == ShiftState.ONCE && !autoCapShift) return
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(8, 0)?.toString() ?: ""
        val trimmed = before.trimEnd()
        val sentenceStart = capSentences &&
            (before.isEmpty() || before.endsWith("\n") ||
                (before.length > trimmed.length &&
                    trimmed.isNotEmpty() &&
                    trimmed[trimmed.length - 1] in ".!?"))
        val wordStart = capWords &&
            (before.isEmpty() || before.endsWith(" "))
        if (sentenceStart || wordStart) {
            if (shiftState == ShiftState.OFF) {
                shiftState = ShiftState.ONCE
                autoCapShift = true
                refreshKeyLabels()
            }
        } else if (shiftState == ShiftState.ONCE && autoCapShift) {
            // Con trỏ nhảy/xóa/dán khỏi đầu câu: tắt Shift auto-cap,
            // không hoa chữ giữa câu (audit v2.5).
            shiftState = ShiftState.OFF
            autoCapShift = false
            refreshKeyLabels()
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
        lastAlternateIndex = -1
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
                    pickAlternateText(
                        alt, alternateDownSeq, alternateDownGeneration,
                    )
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

    private var lastAlternateIndex = -1
    // Seq/generation của lần nhấn giữ đang mở popup: chạm thẳng vào
    // ô popup (ngón thứ hai/accessibility) cũng qua pickAlternateText
    // để hoàn tác/chen ngón/đổi field xử lý như thả ngón.
    private var alternateDownSeq = -1
    private var alternateDownGeneration = -1
    private var alternateNormalBg: StateListDrawable? = null
    private var alternateAccentBg: GradientDrawable? = null
    private var alternateBgTheme: KeyboardSettings.ThemeId? = null

    /** Tô sáng ký tự phụ dưới ngón tay khi trượt chọn. */
    private fun highlightAlternate(rawX: Float) {
        alternateLastRawX = rawX
        if (alternateButtons.isEmpty()) return
        val idx = alternateIndex(rawX)
        // Mỗi MOVE chỉ đổi 2 ô (ô cũ tắt, ô mới sáng) với drawable
        // cache theo theme; bản cũ tạo drawable mới cho mọi ô ở
        // mỗi sự kiện MOVE.
        if (idx == lastAlternateIndex &&
            alternateBgTheme == settings.theme
        ) {
            return
        }
        if (alternateBgTheme != settings.theme) {
            alternateBgTheme = settings.theme
            alternateNormalBg = null
            alternateAccentBg = null
            lastAlternateIndex = -1
        }
        val pal = settings.palette
        val normalBg = alternateNormalBg
            ?: keyBackground(KeyKind.NORMAL).also { alternateNormalBg = it }
        val accentBg = alternateAccentBg
            ?: roundedBg(pal.accent).also { alternateAccentBg = it }
        for ((i, btn) in alternateButtons.withIndex()) {
            if (i != idx && i != lastAlternateIndex &&
                lastAlternateIndex != -1
            ) {
                continue
            }
            btn.backgroundTintList = null
            // Drawable dùng chung cần bản sao trạng thái riêng cho
            // từng nút (constantState.newDrawable), vẫn rẻ hơn dựng
            // GradientDrawable + parse màu lại mỗi MOVE.
            btn.background = (if (i == idx) accentBg else normalBg)
                .constantState?.newDrawable() ?: normalBg
            btn.setTextColor(if (i == idx) pal.onAccent else pal.keyText)
        }
        lastAlternateIndex = idx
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

    /**
     * Thả ngón chọn ký tự phụ. Hoàn tác ký tự commit lúc chạm xuống
     * CHỈ khi không có phím nào chen vào trong lúc giữ ([seq] còn
     * khớp) và field không đổi ([generation] còn khớp) — B7 audit
     * v2.5: bản cũ khôi phục buffer cũ làm mất chữ ngón kia vừa gõ
     * (giữ a, bấm s thành á, thả a chọn @ mất á; ô mật khẩu xóa
     * nhầm ký tự chen). Có phím chen: giữ nguyên chữ đã gõ, chèn ký
     * tự phụ tại vị trí hiện tại, không khôi phục Shift.
     */
    private fun pickAlternate(rawX: Float, seq: Int, generation: Int) {
        val idx = alternateIndex(rawX)
        val alt = alternateButtons.getOrNull(idx)?.text?.toString()
        longPressPopup?.dismiss()
        if (alt.isNullOrEmpty()) return
        pickAlternateText(alt, seq, generation)
    }

    private fun pickAlternateText(alt: String, seq: Int, generation: Int) {
        if (generation != inputGeneration) return
        flushPendingSpace()
        keyDownSeq++
        if (downUndoState.valid && downUndoState.seq == seq &&
            seq == keyDownSeq - 1
        ) {
            undoDownCommit()
        } else {
            downUndoState.valid = false
        }
        onAlternatePicked(alt)
    }

    /**
     * Bong bóng phóng to ký tự phía trên phím đang chạm, vẽ overlay
     * trong cùng cửa sổ IME: chỉ dời translation + ẩn/hiện 1
     * TextView cỡ cố định dựng sẵn. Sửa B5 audit v2.5: không
     * measure()/bringToFront() mỗi chạm (hai việc đó hẹn layout
     * toàn bàn phím ở mọi phím), không cấp phát IntArray/phím.
     * Hàng trên cùng: nhãn cao 44dp nằm gọn trong thanh gợi ý
     * 42dp + lề phím phía trên, không che phím; tắt gợi ý mà bật
     * preview thì thanh giữ chỗ INVISIBLE (refreshSuggestions),
     * không đủ chỗ thì ẩn preview thay vì đè phím. Chỉ phím ký
     * tự mới có preview.
     */
    private fun showKeyPreview(anchor: Button, key: String) {
        if (!settings.keyPreview) return
        if (key.length != 1 || anchor.text.isNullOrEmpty()) return
        val label = keyPreviewLabel ?: return
        val root = rootView ?: return
        previewOwnerKey = key
        val text = anchor.text.toString()
        if (keyPreviewText != text) {
            keyPreviewText = text
            label.text = text
        }
        val labelW = (label.layoutParams?.width ?: dp(56)).toFloat()
        val labelH = (label.layoutParams?.height ?: dp(44)).toFloat()
        anchor.getLocationOnScreen(previewAnchorLoc)
        root.getLocationOnScreen(previewRootLoc)
        val anchorLeft = previewAnchorLoc[0] - previewRootLoc[0]
        val anchorTop = previewAnchorLoc[1] - previewRootLoc[1]
        // Không đủ khoảng trống phía trên phím (thanh gợi ý ẩn và
        // không giữ chỗ, vd đang mở panel): ẩn preview thay vì che
        // phím hàng trên (audit r2 L2). Chỉ so sánh số, không
        // measure/layout thêm vào hot path.
        if (anchorTop < labelH + dp(1)) {
            hideKeyPreview()
            return
        }
        val maxX = maxOf(0f, root.width - labelW)
        label.translationX = (anchorLeft + (anchor.width - labelW) / 2f)
            .coerceIn(0f, maxX)
        label.translationY = anchorTop - labelH - dp(1).toFloat()
        if (label.visibility != View.VISIBLE) {
            label.visibility = View.VISIBLE
        }
    }

    /** Ẩn preview; [ownerKey] khác phím đang sở hữu thì giữ nguyên
     *  (rollover: ngón đầu thả không tắt preview ngón còn lại). */
    private fun hideKeyPreview(ownerKey: String? = null) {
        if (ownerKey != null && previewOwnerKey != ownerKey) return
        previewOwnerKey = null
        keyPreviewLabel?.let {
            if (it.visibility != View.GONE) it.visibility = View.GONE
        }
    }

    private fun onAlternatePicked(text: String) {
        clearAutoSpace()
        if (imeMode == ImeMode.SEARCH) {
            commitSearchComposing()
            consumeShiftOnce()
            searchQuery.append(text)
            updateSearchQueryView()
            return
        }
        val ic = currentInputConnection ?: return
        commitComposing(learn = true)
        consumeShiftOnce()
        val isPunct = text == "." || text == "," || text == "!" ||
            text == "?" || text == ";" || text == ":" || text == "…"
        if (isPunct) {
            // Dấu câu từ popup nhấn giữ cũng ăn khoảng trắng thừa như
            // gõ phím dấu câu trực tiếp ("từ !" -> "từ!").
            val before = ic.getTextBeforeCursor(2, 0)?.toString() ?: ""
            if (before.endsWith(" ") && before.length >= 2 &&
                before[before.length - 2].isLetterOrDigit()
            ) {
                ic.deleteSurroundingText(1, 0)
            }
            if (text == "." || text == "!" || text == "?") {
                lastSpaceMs = 0L
            }
        }
        // Popup dấu câu dùng cùng logic nhận diện token như phím
        // trực tiếp; chỉ đọc 64 ký tự (IPC) khi setting đang bật.
        val addSpaceAlt = settings.spaceAfterPunctuation &&
            PunctuationSpacing.shouldAutoSpace(
                enabled = true,
                structuredField = isStructuredField(),
                punct = text,
                textBeforePunct =
                    ic.getTextBeforeCursor(64, 0)?.toString() ?: "",
            )
        ic.commitText(if (addSpaceAlt) "$text " else text, 1)
        if (addSpaceAlt) {
            markAutoSpace()
            maybeAutoCapitalize()
        }
        refreshSuggestions()
    }

    // --- Thanh gợi ý: hoàn thiện tiền tố + từ đã học ---
    /**
     * Từ đã học từ cache bộ nhớ (nguồn sự thật, B1 audit v2.5):
     * refresh gợi ý mỗi phím chỉ đọc cache, KHÔNG đọc prefs — bản
     * cũ đọc prefs cũ revert từ vừa học. Sync với prefs chỉ ở
     * [syncLearnedFromPrefs] khi bàn phím hiện/settings đổi.
     */
    private fun learnedWords(): Map<String, Int> = learnedState.words

    /** Đối chiếu cache từ đã học với prefs (xóa từ trong Settings
     *  thắng persist đang chờ, không ghi ngược lại). */
    private fun syncLearnedFromPrefs() {
        val changed = learnedState.syncFromPrefs(
            prefs.getString(KeyboardSettings.KEY_LEARNED_WORDS, ""),
        )
        if (changed && !learnedState.dirty) {
            mainHandler.removeCallbacks(learnedPersistRunnable)
            learnedPersistPending = false
        }
    }

    /** Ghi từ đã học xuống prefs, gộp nhiều lần học liên tiếp. */
    private val learnedPersistRunnable = Runnable {
        learnedPersistPending = false
        // Bên ngoài vừa xóa từ đã học trong cửa sổ debounce: không
        // ghi ngược bản cache cũ vào prefs.
        val prefsRaw =
            prefs.getString(KeyboardSettings.KEY_LEARNED_WORDS, "") ?: ""
        if (prefsRaw != learnedState.persistedRaw && prefsRaw.isEmpty()) {
            syncLearnedFromPrefs()
            return@Runnable
        }
        val raw = learnedState.pendingPersistRaw() ?: return@Runnable
        prefs.edit()
            .putString(KeyboardSettings.KEY_LEARNED_WORDS, raw)
            .apply()
        learnedState.markPersisted(raw)
    }

    private fun scheduleLearnedPersist() {
        if (learnedPersistPending) return
        learnedPersistPending = true
        mainHandler.postDelayed(learnedPersistRunnable, 800L)
    }

    /** Ghi ngay từ đã học đang chờ (ẩn bàn phím/hủy service). */
    private fun flushLearnedWords() {
        if (!learnedPersistPending) return
        mainHandler.removeCallbacks(learnedPersistRunnable)
        learnedPersistRunnable.run()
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
        // Cập nhật cache bộ nhớ ngay (gợi ý dùng liền, nguồn sự
        // thật), serialize + ghi prefs gộp sau 800ms ở runnable —
        // không sort/serialize 200 từ mỗi lần bấm space như bản cũ.
        learnedState.learn(w)
        scheduleLearnedPersist()
    }

    /** Clipboard có chữ không — chỉ xem mô tả, không đọc nội dung. */
    private fun clipboardHasText(): Boolean {
        clipHasTextCache?.let { return it }
        val cm = getSystemService(Context.CLIPBOARD_SERVICE)
            as? ClipboardManager
        val has = if (cm == null || !cm.hasPrimaryClip()) {
            false
        } else {
            val desc = cm.primaryClipDescription
            desc != null &&
                (desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) ||
                    desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML))
        }
        clipHasTextCache = has
        return has
    }

    private fun refreshSuggestions() {
        if (!::suggestionStrip.isInitialized) return
        // Ô không cho gợi ý (password/email/url/số/NO_SUGGESTIONS)
        // hoặc tắt gợi ý: strip ẩn nội dung. Nhưng preview phóng to
        // phím cần khoảng trống phía trên hàng phím đầu — tắt gợi
        // ý mà bật preview thì giữ chỗ INVISIBLE 42dp cho bong
        // bóng, không che phím hàng trên (audit r2 L2); tắt cả
        // preview thì GONE hẳn, bàn phím gọn lại. Đang mở panel/
        // ô tìm thì phía trên đã có panel, không giữ chỗ thừa.
        val show = imeMode == ImeMode.TEXT && settings.showSuggestions &&
            suggestionsAllowed()
        val stripVisibility = when {
            show -> View.VISIBLE
            imeMode == ImeMode.TEXT && settings.keyPreview ->
                View.INVISIBLE
            else -> View.GONE
        }
        if (lastSuggestionStripVisible != stripVisibility) {
            lastSuggestionStripVisible = stripVisibility
            suggestionStrip.visibility = stripVisibility
        }
        if (!show) {
            lastSuggestionWords = null
            return
        }
        // Ô ẩn danh (NO_PERSONALIZED_LEARNING): không hiện gợi ý cá
        // nhân — từ đã học và nút Dán đều ẩn, chỉ còn từ điển chung.
        val personalized = !isNoPersonalizedLearning()
        val prefix = if (composing.isEmpty()) "" else composedText()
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
        // Chỉ chạm vào nút khi danh sách thật sự đổi: setText/
        // visibility thừa mỗi phím là đo/layout lại thanh gợi ý.
        if (suggestions == lastSuggestionWords) return
        lastSuggestionWords = suggestions
        for ((i, btn) in suggestionButtons.withIndex()) {
            val word = suggestions.getOrNull(i)
            val label = word ?: ""
            if (btn.text != label) btn.text = label
            val visibility =
                if (word == null) View.INVISIBLE else View.VISIBLE
            if (btn.visibility != visibility) btn.visibility = visibility
        }
    }

    private fun acceptSuggestion(word: String) {
        flushPendingSpace()
        clearAutoSpace()
        keyDownSeq++
        val ic = currentInputConnection ?: return
        if (word == "📋 Dán") {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val text = cm.primaryClip?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)?.coerceToText(this)?.toString()
            if (!text.isNullOrEmpty()) ic.commitText(text, 1)
            maybeAutoCapitalize()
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
        consumeShiftOnce()
        composing.clear()
        composingLiteralTail = false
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
        // Cuộn mượt: không animation đổi item, giữ sẵn vài ô ngoài
        // màn hình để cuộn ngược không bind/decode lại từ đầu.
        stickerGrid.itemAnimator = null
        stickerGrid.setItemViewCacheSize(12)

        stickerAdapter = StickerAdapter(
            items = emptyList(),
            // Thumbnail đúng cỡ ô lưới (màn hình/4), trần 256px.
            thumbPx = (resources.displayMetrics.widthPixels / 4)
                .coerceIn(96, 256),
            onClick = { item ->
                stickerPanel.let {
                    haptic(it, HapticFeedbackConstants.KEYBOARD_TAP)
                }
                if (item is StickerAdapter.Item.FileItem) onStickerFileClicked(item)
                else if (item is StickerAdapter.Item.KlipyItem) onKlipyClicked(item)
            },
            onLongClick = { item ->
                // Sticker file: pack Của tôi có Chia sẻ/Xóa, pack mèo
                // chia sẻ. KLIPY: không nuốt thao tác (trả false).
                if (item is StickerAdapter.Item.FileItem) {
                    if (currentPack == "mine") {
                        showMineStickerOptions(item)
                    } else {
                        shareStickerFile(item)
                    }
                    true
                } else {
                    false
                }
            },
        )
        stickerGrid.adapter = stickerAdapter

        panelBackBtn = backBtn
        panelSearchBtn = searchBtn
        panelClearBtn = clearBtn
        panelCreditView = stickerPanel.findViewById(R.id.klipy_credit)
        mineEmptyRow = stickerPanel.findViewById(R.id.mine_empty_row)
        stickerPanel.findViewById<Button>(R.id.btn_create_sticker)
            ?.setOnClickListener { v ->
                haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
                try {
                    startActivity(
                        Intent(
                            this,
                            com.meowlish.stickerkeyboard.stickers
                                .StickerMakerActivity::class.java,
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                } catch (e: Exception) {
                    Toast.makeText(
                        this, R.string.klipy_error, Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        tabBundled.setOnClickListener { v ->
            haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
            showPack("bundled")
        }
        tabMine.setOnClickListener { v ->
            haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
            showPack("mine")
        }
        tabKlipy.setOnClickListener { v ->
            haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
            showPack("klipy")
        }
        backBtn.setOnClickListener { v ->
            haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
            showKeyboard()
        }
        searchBtn.setOnClickListener { v ->
            haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
            runKlipySearch()
        }
        clearBtn.setOnClickListener { v ->
            haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
            searchQuery.clear()
            searchComposing.clear()
            searchLiteralTail = false
            klipyResults = emptyList()
            updateSearchQueryView()
            if (currentPack == "klipy") {
                stickerAdapter?.submitItems(emptyList())
                setKlipyStatus(R.string.klipy_status_hint)
            }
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
        commitComposing(learn = true)
        imeMode = ImeMode.MEDIA
        refreshSuggestions()
        keyboardContainer.visibility = View.GONE
        clipboardPanel?.let { it.visibility = View.GONE }
        stickerPanel.visibility = View.VISIBLE
        showPack(currentPack)
    }

    private fun showKeyboard() {
        resetInputViewToText()
        refreshSuggestions()
    }

    // ================= Panel clipboard (v2.5, kiểu Gboard) =================

    /**
     * Lịch sử clipboard hiện tại, đã đối chiếu prefs: Settings
     * tắt/xóa/reset đổi prefs từ bên ngoài thì bản bộ nhớ cũ bị bỏ
     * hẳn, đoạn đã xóa không hiện lại/ghi ngược (B2 audit v2.5).
     */
    private fun clipboardHistory(): ClipboardHistory {
        syncClipboardFromPrefs()
        return clipboardSync.history
    }

    private fun syncClipboardFromPrefs() {
        clipboardSync.syncFromPrefs(
            prefs.getString(KeyboardSettings.KEY_CLIPBOARD_HISTORY, null),
            System.currentTimeMillis(),
        )
    }

    /** Lưu lịch sử xuống prefs + ghi nhận chuỗi đã lưu để sync
     *  không coi chính lần ghi này là đổi từ bên ngoài. */
    private fun saveClipboardHistory() {
        val raw = clipboardSync.history.serialize()
        prefs.edit()
            .putString(KeyboardSettings.KEY_CLIPBOARD_HISTORY, raw)
            .apply()
        clipboardSync.markSaved(raw)
    }

    /**
     * Nạp đoạn copy hiện tại vào lịch sử nếu được phép: công tắc
     * đang bật, ô hiện tại không phải mật khẩu/riêng tư, clip không
     * gắn cờ nhạy cảm (EXTRA_IS_SENSITIVE của Android 13+, vd mật
     * khẩu/OTP từ trình quản lý mật khẩu), nội dung là chữ thật
     * (không lấy URI ảnh sticker của chính bàn phím). Chỉ gọi khi
     * IME đang hiển thị (listener) hoặc user tự mở panel clipboard.
     */
    private fun captureCurrentClip() {
        if (!settings.clipboardEnabled) return
        if (isPasswordField() || isNoPersonalizedLearning()) return
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE)
                as? ClipboardManager ?: return
            val clip = cm.primaryClip ?: return
            if (clip.itemCount == 0) return
            val desc = clip.description
            val sensitive = Build.VERSION.SDK_INT >=
                Build.VERSION_CODES.TIRAMISU &&
                desc.extras?.getBoolean(
                    ClipDescription.EXTRA_IS_SENSITIVE, false,
                ) == true
            if (sensitive) return
            val hasTextMime = desc.hasMimeType(
                ClipDescription.MIMETYPE_TEXT_PLAIN,
            ) || desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
            if (!hasTextMime) return
            // Chỉ lấy text trực tiếp, không coerce URI/nội dung lạ.
            val text = clip.getItemAt(0).text?.toString() ?: return
            // clipboardHistory() đã sync prefs: đoạn vừa xóa trong
            // Settings không bị ghi ngược lại ở lần capture này.
            val history = clipboardHistory()
            if (history.add(text, System.currentTimeMillis())) {
                saveClipboardHistory()
                if (imeMode == ImeMode.CLIPBOARD) {
                    refreshClipboardPanel()
                }
            }
        } catch (e: Exception) {
            // Android 10+ có thể chặn đọc khi IME chưa focus thật:
            // bỏ qua lần này, mở panel sẽ nạp lại.
        }
    }

    /** Mở panel clipboard từ phím 📋 (dựng view lười ở lần đầu). */
    private fun showClipboard() {
        clearAutoSpace()
        commitComposing(learn = true)
        imeMode = ImeMode.CLIPBOARD
        startClipboardExpiryTimer()
        // User tự mở panel: nạp đoạn vừa copy lúc bàn phím ẩn.
        captureCurrentClip()
        val panel = clipboardPanel ?: buildClipboardPanel()
        refreshSuggestions()
        keyboardContainer.visibility = View.GONE
        if (::stickerPanel.isInitialized) {
            stickerPanel.visibility = View.GONE
        }
        panel.visibility = View.VISIBLE
        refreshClipboardPanel()
    }

    private fun buildClipboardPanel(): LinearLayout {
        val pal = settings.palette
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(232),
            )
            setPadding(dp(8), dp(8), dp(8), dp(4))
            setBackgroundColor(pal.panelBg)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        clipboardTitleView = TextView(this).apply {
            text = getString(R.string.clipboard_title)
            textSize = 16f
            setTextColor(pal.keyText)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            ).apply { leftMargin = dp(8) }
        }
        clipboardClearAllBtn = Button(this).apply {
            text = getString(R.string.clipboard_clear_all)
            textSize = 14f
            backgroundTintList = null
            background = keyBackground(KeyKind.NORMAL)
            setTextColor(pal.mutedText)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40),
            ).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
            setOnClickListener { v ->
                haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
                val history = clipboardHistory()
                history.clear()
                saveClipboardHistory()
                refreshClipboardPanel()
            }
        }
        clipboardBackBtn = Button(this).apply {
            text = "ABC"
            textSize = 14f
            backgroundTintList = null
            background = keyBackground(KeyKind.NORMAL)
            setTextColor(pal.mutedText)
            contentDescription = getString(R.string.clipboard_back)
            layoutParams = LinearLayout.LayoutParams(dp(64), dp(40))
                .apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
            setOnClickListener { v ->
                haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
                showKeyboard()
            }
        }
        header.addView(clipboardTitleView)
        header.addView(clipboardClearAllBtn)
        header.addView(clipboardBackBtn)
        panel.addView(header)

        clipboardEmptyView = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 14f
            setTextColor(pal.mutedText)
            setPadding(dp(16), dp(24), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        panel.addView(clipboardEmptyView)

        clipboardAdapter = ClipboardAdapter(
            palette = { settings.palette },
            pinLabel = getString(R.string.clipboard_pin),
            unpinLabel = getString(R.string.clipboard_unpin),
            deleteLabel = getString(R.string.clipboard_delete),
            onPaste = { entry -> pasteClipboardEntry(entry) },
            onTogglePin = { entry ->
                clipboardPanel?.let {
                    haptic(it, HapticFeedbackConstants.KEYBOARD_TAP)
                }
                val history = clipboardHistory()
                when (history.setPinned(
                    entry.text, !entry.pinned,
                    System.currentTimeMillis(),
                )) {
                    ClipboardHistory.PinResult.PINNED_FULL -> {
                        // Đủ 50 đoạn ghim: báo rõ, đoạn giữ nguyên
                        // chưa ghim, không biến mất im lặng.
                        Toast.makeText(
                            this,
                            R.string.clipboard_pin_full,
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                    ClipboardHistory.PinResult.CHANGED,
                    ClipboardHistory.PinResult.EXPIRED_REMOVED -> {
                        saveClipboardHistory()
                        refreshClipboardPanel()
                    }
                    ClipboardHistory.PinResult.UNCHANGED -> Unit
                }
            },
            onDelete = { entry ->
                clipboardPanel?.let {
                    haptic(it, HapticFeedbackConstants.KEYBOARD_TAP)
                }
                val history = clipboardHistory()
                if (history.remove(entry.text)) {
                    saveClipboardHistory()
                    refreshClipboardPanel()
                }
            },
        )
        clipboardList = RecyclerView(this).apply {
            layoutManager =
                androidx.recyclerview.widget.LinearLayoutManager(
                    this@StickerKeyboardService,
                )
            setHasFixedSize(true)
            itemAnimator = null
            setItemViewCacheSize(8)
            adapter = clipboardAdapter
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            )
        }
        panel.addView(clipboardList)

        // Chèn panel vào cột chính ngay trên thanh gợi ý/bàn phím,
        // cùng vị trí panel sticker.
        val column = stickerPanel.parent as? LinearLayout
        if (column != null) {
            column.addView(panel, 0)
        }
        clipboardPanel = panel
        return panel
    }

    private fun refreshClipboardPanel() {
        val history = clipboardHistory()
        val now = System.currentTimeMillis()
        // Đoạn hết hạn bị prune thì ghi lại prefs ngay: bản cũ chỉ
        // prune trong bộ nhớ, đoạn quá 1 giờ nằm mãi trong prefs.
        if (history.prune(now)) saveClipboardHistory()
        val entries = if (settings.clipboardEnabled) {
            history.entries(now)
        } else {
            emptyList()
        }
        clipboardAdapter?.submitItems(entries)
        val empty = entries.isEmpty()
        clipboardEmptyView?.let {
            it.visibility = if (empty) View.VISIBLE else View.GONE
        }
        clipboardList?.let {
            it.visibility = if (empty) View.GONE else View.VISIBLE
        }
        clipboardEmptyView?.let { view -> view.text = getString(
            if (settings.clipboardEnabled) {
                R.string.clipboard_empty
            } else {
                R.string.clipboard_disabled
            },
        ) }
        clipboardClearAllBtn?.let { it.isEnabled = !empty }
    }

    /** Chạm đoạn clipboard: dán vào ô đang nhập rồi về bàn phím. */
    private fun pasteClipboardEntry(entry: ClipboardHistory.Entry) {
        // Panel mở lâu, đoạn chưa ghim có thể vừa quá 1 giờ: không
        // dán đoạn đã hết hạn, vẽ lại panel cho đúng.
        if (!entry.pinned &&
            System.currentTimeMillis() - entry.copiedAtMs >=
            ClipboardHistory.EXPIRY_MS
        ) {
            refreshClipboardPanel()
            return
        }
        clipboardPanel?.let {
            haptic(it, HapticFeedbackConstants.KEYBOARD_TAP)
        }
        val ic = currentInputConnection ?: return
        commitComposing(learn = true)
        ic.commitText(entry.text, 1)
        showKeyboard()
        maybeAutoCapitalize()
    }

    /** Màu panel clipboard theo theme (gọi từ applySettings). */
    private fun applyClipboardTheme() {
        val panel = clipboardPanel ?: return
        val pal = settings.palette
        panel.setBackgroundColor(pal.panelBg)
        clipboardTitleView?.setTextColor(pal.keyText)
        clipboardEmptyView?.setTextColor(pal.mutedText)
        for (btn in listOfNotNull(
            clipboardClearAllBtn, clipboardBackBtn,
        )) {
            btn.backgroundTintList = null
            btn.background = keyBackground(KeyKind.NORMAL)
            btn.setTextColor(pal.mutedText)
        }
        // Hàng clipboard đọc palette lúc bind: theme đổi thì bind lại.
        clipboardAdapter?.notifyDataSetChanged()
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

    /** Hàng hướng dẫn pack "Của tôi" trống: hiện khi pack mine rỗng. */
    private fun updateMineEmptyRow(items: List<StickerAdapter.Item>?) {
        val show = currentPack == "mine" && items != null && items.isEmpty()
        mineEmptyRow?.visibility = if (show) View.VISIBLE else View.GONE
        if (show) {
            stickerGrid.visibility = View.GONE
        } else if (imeMode != ImeMode.SEARCH) {
            stickerGrid.visibility = View.VISIBLE
        }
    }

    private fun showPack(packId: String) {
        currentPack = packId
        updateTabs(packId)
        // Đổi tab thì rời chế độ gõ tìm (nếu đang gõ).
        if (imeMode == ImeMode.SEARCH) exitSearchMode()
        searchRow.visibility = if (packId == "klipy") View.VISIBLE else View.GONE
        if (packId != "mine") updateMineEmptyRow(null)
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
                // Pack mèo + pack Của tôi đều cache trong phiên: mở
                // panel không đọc đĩa lại. Cache mine vô hiệu khi bàn
                // phím hiện lại/sau khi xóa sticker (audit v2.5).
                val cached = if (packId == "bundled") {
                    bundledItemsCache
                } else {
                    mineItemsCache
                }
                if (cached != null) {
                    stickerAdapter?.submitItems(cached)
                    updateMineEmptyRow(cached)
                } else {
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
                        if (packId == "bundled") {
                            bundledItemsCache = items
                        } else {
                            mineItemsCache = items
                        }
                        mainHandler.post {
                            if (seq == packLoadSeq) {
                                stickerAdapter?.submitItems(items)
                                updateMineEmptyRow(items)
                            }
                        }
                    }.start()
                }
            }
        }
    }

    /**
     * Nhấn giữ sticker tự tạo: Chia sẻ hoặc Xóa (audit v2.5: bản cũ
     * không có cách xóa sticker tự tạo). Dialog gắn vào cửa sổ IME
     * bằng TYPE_APPLICATION_ATTACHED_DIALOG.
     */
    private fun showMineStickerOptions(item: StickerAdapter.Item.FileItem) {
        try {
            val dialog = AlertDialog.Builder(this)
                .setItems(
                    arrayOf(
                        getString(R.string.sticker_share_option),
                        getString(R.string.sticker_delete_option),
                    ),
                ) { _, which ->
                    if (which == 0) {
                        shareStickerFile(item)
                    } else {
                        Thread {
                            val deleted =
                                StickerStore.deleteMySticker(this, item.file)
                            mainHandler.post {
                                if (deleted) {
                                    mineItemsCache = null
                                    Toast.makeText(
                                        this,
                                        R.string.sticker_deleted,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                    if (currentPack == "mine") {
                                        showPack("mine")
                                    }
                                } else {
                                    Toast.makeText(
                                        this,
                                        R.string.klipy_error,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }
                        }.start()
                    }
                }
                .create()
            dialog.window?.setType(
                WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG,
            )
            // Gắn token cửa sổ IME để dialog hiện được từ service.
            window?.window?.attributes?.token?.let { token ->
                dialog.window?.attributes?.token = token
            }
            dialog.show()
        } catch (e: Exception) {
            Log.w("MeowlishKeyboard", "mine options dialog failed", e)
            shareStickerFile(item)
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
        commitSearchComposing()
        val key = prefs.getString(KeyboardSettings.KEY_KLIPY_API_KEY, "") ?: ""
        if (key.isBlank()) {
            // Chưa có key: thoát chế độ gõ, hiện hướng dẫn ngay trong panel.
            // Toast thoáng qua dễ bị bỏ lỡ, user tưởng tìm không ra gì.
            if (imeMode == ImeMode.SEARCH) exitSearchMode()
            setKlipyStatus(R.string.klipy_status_no_key)
            return
        }
        val query = searchQuery.toString().trim()
        if (query.isEmpty()) {
            // Bấm Tìm khi query rỗng: phản hồi rõ + vào ô gõ tìm,
            // không im lặng như bản cũ (audit v2.5).
            setKlipyStatus(R.string.klipy_status_hint)
            if (imeMode != ImeMode.SEARCH) enterSearchMode()
            return
        }
        exitSearchMode()
        // Xóa kết quả cũ dưới dòng "Đang tìm…" và chống tìm chồng:
        // chỉ kết quả của lần tìm mới nhất được áp dụng.
        klipyResults = emptyList()
        stickerAdapter?.submitItems(emptyList())
        setKlipyStatus(R.string.klipy_status_searching)
        val seq = ++klipySearchSeq
        Thread {
            val outcome = KlipyClient.searchWithStatus(key, query)
            mainHandler.post {
                if (seq != klipySearchSeq) return@post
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
        if (fileSendInFlight) return
        if (item.file.absolutePath == lastFileSendPath &&
            nowMs - lastFileSendAtMs < 600L
        ) return
        lastFileSendPath = item.file.absolutePath
        lastFileSendAtMs = nowMs
        val info = currentInputEditorInfo ?: return
        val targetPkg = info.packageName ?: ""
        val supported = EditorInfoCompat.getContentMimeTypes(info)
        val generation = inputGeneration
        fileSendInFlight = true
        // Chuẩn bị gửi (đọc file nhận diện động, decode/transcode
        // tĩnh) ở luồng nền: bản cũ chạy trên main thread làm khựng
        // panel (audit v2.5). Commit vẫn trên main thread.
        Thread {
            val plan = try {
                prepareSendPlan(item.file, item.mimeType, targetPkg, supported)
            } catch (e: Exception) {
                Log.w("MeowlishKeyboard", "prepare sticker failed", e)
                null
            }
            mainHandler.post {
                fileSendInFlight = false
                if (plan == null) {
                    Toast.makeText(
                        this, R.string.klipy_error, Toast.LENGTH_SHORT,
                    ).show()
                } else if (generation == inputGeneration) {
                    commitSendPlan(plan)
                }
            }
        }.start()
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
            val info = currentInputEditorInfo
            val targetPkg = info?.packageName ?: ""
            val supportedMimes = if (info == null) {
                null
            } else {
                EditorInfoCompat.getContentMimeTypes(info)
            }
            val generation = inputGeneration
            Thread {
                // Tải + chọn format + chuẩn bị transcode đều ở luồng
                // nền; main thread chỉ commit + toast.
                val prepared = try {
                    KlipyClient.prepareForSend(
                        this, item.result, targetPkg, supportedMimes,
                    )
                } catch (e: Exception) {
                    null
                }
                val plan = prepared?.let {
                    try {
                        prepareSendPlan(
                            it.file, it.mimeType, targetPkg, supportedMimes,
                        )
                    } catch (e: Exception) {
                        Log.w("MeowlishKeyboard", "prepare klipy failed", e)
                        null
                    }
                }
                mainHandler.post {
                    try {
                        if (prepared == null || plan == null) {
                            Toast.makeText(this, R.string.klipy_error, Toast.LENGTH_SHORT).show()
                        } else if (generation == inputGeneration) {
                            if (prepared.staticFallback) {
                                // Có bản động nhưng app không nhận
                                // MIME động: báo rõ, không gửi tĩnh
                                // trong im lặng.
                                Toast.makeText(
                                    this,
                                    R.string.sticker_animated_static_fallback,
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                            commitSendPlan(plan)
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

    /** Kế hoạch gửi đã chuẩn bị ở luồng nền: file/MIME chính +
     *  ứng viên commit theo thứ tự (đã transcode sẵn). */
    private data class SendPlan(
        val file: File,
        val mimeType: String,
        val animated: Boolean,
        val candidates: List<Pair<File, String>>,
    )

    /**
     * Chuẩn bị gửi sticker (CHẠY Ở LUỒNG NỀN — đọc file, decode,
     * transcode): nhận diện động/tĩnh bằng nội dung thật, sticker
     * tĩnh về dáng <=512 trong suốt (Messenger vuông 512 theo MIME
     * app nhận, GIF tĩnh luôn sang PNG trong suốt ở mọi app vì GIF
     * 1-bit dễ bệt đen, bản >512 thu nhỏ), sticker động giữ nguyên
     * file gốc không transcode/vuông hóa. Ứng viên MIME theo
     * MediaMime, file từng ứng viên transcode sẵn ở đây.
     */
    private fun prepareSendPlan(
        file: File,
        mimeType: String,
        targetPkg: String,
        supported: Array<String>?,
    ): SendPlan {
        val animated = AnimatedImage.isAnimatedFile(file)
        // MIME gửi theo nội dung thật, không theo nhãn đuôi file/tham số
        // (FileItem lệch nhãn thì candidate từng sai, vòng sửa 2).
        val contentMime = AnimatedImage.mimeOfFile(file) ?: mimeType
        val isGif = contentMime == "image/gif"

        var sendFile = file
        var sendMime = contentMime
        if (!animated) {
            val dims = AnimatedImage.dimensionsOfFile(file)
            val maxDim = maxOf(dims?.first ?: 0, dims?.second ?: 0)
            when {
                MediaMime.isMessenger(targetPkg) -> {
                    // Vuông 512; app không nhận WebP thì vuông thẳng
                    // PNG, không vuông WebP rồi transcode vòng.
                    val squareMime = if (
                        isMimeSupported(supported, "image/webp")
                    ) {
                        "image/webp"
                    } else {
                        "image/png"
                    }
                    toSquareWebPFile(file, squareMime)?.let {
                        sendFile = it
                        sendMime = squareMime
                    }
                }
                isGif -> {
                    // GIF tĩnh ở MỌI app sang PNG trong suốt <=512
                    // (bản cũ chỉ Zalo/>512, app khác còn bệt đen).
                    toResizedTransparentFile(file, "image/png")?.let {
                        sendFile = it
                        sendMime = "image/png"
                    }
                }
                maxDim > StickerSendPlanner.STICKER_MAX_PX -> {
                    // Zalo ưu tiên PNG (alpha chắc chắn), app khác WebP.
                    val targetMime = if (MediaMime.isZalo(targetPkg)) {
                        "image/png"
                    } else {
                        "image/webp"
                    }
                    toResizedTransparentFile(file, targetMime)?.let {
                        sendFile = it
                        sendMime = targetMime
                    }
                }
                contentMime == "image/png" &&
                    isMimeSupported(supported, "image/webp") -> {
                    toWebPFile(file)?.let {
                        sendFile = it
                        sendMime = "image/webp"
                    }
                }
            }
        }

        val candidateMimes = if (animated) {
            MediaMime.candidatesForAnimated(sendMime, targetPkg)
        } else {
            MediaMime.candidatesFor(sendMime, targetPkg)
        }
        val candidates = mutableListOf<Pair<File, String>>()
        for (mime in candidateMimes) {
            if (!isMimeSupported(supported, mime)) continue
            val tryFile = fileForMime(sendFile, sendMime, mime) ?: continue
            candidates.add(tryFile to mime)
        }
        // GIF tĩnh đã sang PNG mà app chỉ nhận GIF: thử file GIF gốc
        // cuối cùng thay vì rơi thẳng clipboard.
        if (!animated && isGif && sendMime != "image/gif" &&
            isMimeSupported(supported, "image/gif")
        ) {
            candidates.add(file to "image/gif")
        }
        return SendPlan(sendFile, sendMime, animated, candidates)
    }

    /**
     * Commit kế hoạch gửi trên main thread: thử ứng viên theo thứ
     * tự, tất cả thất bại thì copy chính file đã chọn vào clipboard
     * (sticker động vẫn là file động) + toast báo rõ.
     * Lưu ý trung thực: app nhận (Messenger/Zalo) quyết định hiện
     * dạng sticker hay ảnh — bàn phím gửi đúng file dáng sticker.
     */
    private fun commitSendPlan(plan: SendPlan) {
        val ic = currentInputConnection ?: return
        val info = currentInputEditorInfo ?: return
        for ((tryFile, mime) in plan.candidates) {
            if (commitContentFile(ic, info, tryFile, mime)) return
        }
        if (copyStickerToClipboard(plan.file, plan.mimeType)) {
            Toast.makeText(
                this,
                if (plan.animated) {
                    R.string.sticker_animated_clipboard_fallback
                } else {
                    R.string.sticker_clipboard_fallback
                },
                Toast.LENGTH_LONG,
            ).show()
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
            // Không nuốt exception im lặng (B3 audit v2.5: thiếu
            // FileProvider path từng bị nuốt thành "app không nhận").
            Log.w("MeowlishKeyboard", "commitContent failed: $mimeType", e)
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

    /**
     * File cache transcode: tên gồm hash đường dẫn + độ dài + mốc
     * sửa của file nguồn — trùng basename khác pack/format không
     * lấy nhầm bản cũ, nguồn đổi thì tên đổi (audit v2.5).
     */
    private fun transcodeCacheFile(
        dirName: String,
        src: File,
        suffix: String,
        ext: String,
    ): File {
        val dir = File(cacheDir, dirName).apply { mkdirs() }
        val hash = (src.absolutePath.hashCode().toLong() and 0xFFFFFFFFL)
            .toString(16)
        return File(
            dir,
            src.nameWithoutExtension + "_" + hash + "_" +
                src.length() + "_" + src.lastModified() + suffix + "." + ext,
        )
    }

    /** Đổi PNG sang WebP (Telegram nhận dạng sticker), cache lại để khỏi đổi nhiều lần. */
    private fun toWebPFile(pngFile: File): File? {
        return try {
            val out = transcodeCacheFile("webp", pngFile, "", "webp")
            if (out.exists() && out.length() > 0) return out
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
    private fun toSquareWebPFile(
        srcFile: File,
        targetMime: String = "image/webp",
    ): File? {
        return try {
            val ext = if (targetMime == "image/png") "png" else "webp"
            val out = transcodeCacheFile("square", srcFile, "_512", ext)
            if (out.exists() && out.length() > 0) return out
            val src = BitmapFactory.decodeFile(srcFile.absolutePath) ?: return null
            val square = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(square)
            val scale = 512f / maxOf(src.width, src.height)
            val w = (src.width * scale).toInt()
            val h = (src.height * scale).toInt()
            val dst = android.graphics.Rect((512 - w) / 2, (512 - h) / 2, (512 + w) / 2, (512 + h) / 2)
            canvas.drawBitmap(src, null, dst, null)
            var bytes = ByteArray(0)
            if (targetMime == "image/png") {
                val stream = java.io.ByteArrayOutputStream()
                square.compress(Bitmap.CompressFormat.PNG, 100, stream)
                bytes = stream.toByteArray()
            } else {
                var quality = 85
                while (quality >= 40) {
                    val stream = java.io.ByteArrayOutputStream()
                    square.compress(Bitmap.CompressFormat.WEBP, quality, stream)
                    bytes = stream.toByteArray()
                    if (bytes.size <= 100 * 1024) break
                    quality -= 15
                }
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
            val out = transcodeCacheFile("png", webpFile, "", "png")
            if (out.exists() && out.length() > 0) return out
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

    /**
     * Thu sticker tĩnh về cạnh dài <=512, giữ nền trong suốt, xuất
     * PNG (Zalo) hoặc WebP lossy (app khác). Decode có lấy mẫu
     * (inSampleSize) để ảnh gốc to không tốn bộ nhớ; cache theo tên
     * + mốc sửa file. Chỉ dùng cho ảnh tĩnh — ảnh động không đi qua
     * đây (Android không encode lại được WebP/GIF động).
     */
    private fun toResizedTransparentFile(
        srcFile: File,
        targetMime: String,
    ): File? {
        return try {
            val ext = if (targetMime == "image/png") "png" else "webp"
            val out = transcodeCacheFile("resized", srcFile, "_512", ext)
            if (out.exists() && out.length() > 0) {
                return out
            }
            val bounds = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(srcFile.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null
            }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) /
                (sample * 2) >= StickerSendPlanner.STICKER_MAX_PX
            ) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
            }
            val decoded = BitmapFactory.decodeFile(
                srcFile.absolutePath, options,
            ) ?: return null
            val scale = StickerSendPlanner.STICKER_MAX_PX.toFloat() /
                maxOf(decoded.width, decoded.height)
            val bitmap = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    decoded,
                    maxOf(1, (decoded.width * scale).toInt()),
                    maxOf(1, (decoded.height * scale).toInt()),
                    true,
                )
            } else {
                decoded
            }
            FileOutputStream(out).use { stream ->
                if (targetMime == "image/png") {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                } else {
                    bitmap.compress(Bitmap.CompressFormat.WEBP, 90, stream)
                }
            }
            if (bitmap !== decoded) bitmap.recycle()
            decoded.recycle()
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
            Log.w("MeowlishKeyboard", "copy sticker clipboard failed", e)
            false
        }
    }

    /** Bấm giữ sticker: chia sẻ qua share sheet (dự phòng khi app không nhận commitContent). */
    private fun shareStickerFile(item: StickerAdapter.Item.FileItem) {
        try {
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
        } catch (e: Exception) {
            Log.w("MeowlishKeyboard", "share sticker failed", e)
            Toast.makeText(this, R.string.klipy_error, Toast.LENGTH_SHORT)
                .show()
        }
    }
}
