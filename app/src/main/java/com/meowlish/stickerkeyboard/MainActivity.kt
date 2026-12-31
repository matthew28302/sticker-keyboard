package com.meowlish.stickerkeyboard

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.bumptech.glide.Glide
import com.meowlish.stickerkeyboard.clipboard.ClipboardImageHistory
import com.meowlish.stickerkeyboard.clipboard.ClipboardStore
import java.io.File
import com.meowlish.stickerkeyboard.stickers.StickerImporter
import com.meowlish.stickerkeyboard.stickers.StickerMakerActivity
import com.meowlish.stickerkeyboard.stickers.StickerPackCatalog
import com.meowlish.stickerkeyboard.stickers.StickerPackDownloader
import com.meowlish.stickerkeyboard.stickers.StickerStore
import com.meowlish.stickerkeyboard.stickers.TelegramStickerImporter
import com.meowlish.stickerkeyboard.stickers.WhatsAppStickerScanner
import com.meowlish.stickerkeyboard.update.UpdateManager

/**
 * Màn hình chính + Settings đầy đủ theo nhóm (như Gboard
 * Preferences/Theme và Laban Kiểu gõ/Chủ đề/Hiệu ứng):
 * Bắt đầu, Giao diện (+xem trước), Gõ tiếng Việt, Gợi ý/học từ,
 * Bàn phím, Sticker/KLIPY, Hướng dẫn/cập nhật/đặt lại.
 *
 * v3.9 (user báo mở app là cài đặt hiện thẳng xuống, kéo mệt):
 * màn đầu chỉ là danh sách mục; chạm mục nào chỉ hiện thẻ của
 * mục đó kèm nút "Tất cả mục" + phím Back hệ thống quay về danh
 * sách. Mọi thẻ vẫn dựng một lần như cũ (chỉ ẩn/hiện) nên không
 * mất tính năng/trạng thái nào.
 *
 * Mọi công tắc/lựa chọn ghi SharedPreferences qua khóa của
 * [KeyboardSettings]; IME đọc lại mỗi lần hiện nên áp dụng ngay khi mở
 * lại bàn phím. Không có nút trang trí: mục chưa làm tử tế (VNI,
 * emoji panel) không xuất hiện ở đây.
 */
class MainActivity : AppCompatActivity() {

    private val prefs by lazy {
        getSharedPreferences(KeyboardSettings.PREFS_NAME, MODE_PRIVATE)
    }

    // Tên nhóm sticker nhập gần nhất (v3.9, nhớ để khỏi đặt lại).
    private val PREF_IMPORT_GROUP = "import_last_group_name"
    // Thu muc WhatsApp Stickers da chon qua SAF (v7.5),
    // quyen doc ben giu bang takePersistableUriPermission.
    private val PREF_WHATSAPP_TREE = "whatsapp_stickers_tree_uri"

    private lateinit var statusEnabled: TextView
    private lateinit var statusSelected: TextView
    private lateinit var learnedCount: TextView
    private lateinit var clipboardCount: TextView
    private lateinit var klipyKeyStatus: TextView
    private lateinit var cacheSize: TextView
    private lateinit var clearCacheBtn: Button
    private lateinit var deleteKeyBtn: Button
    private lateinit var keyInput: EditText
    private lateinit var updateStatus: TextView
    private lateinit var checkUpdateBtn: Button
    private lateinit var installUpdateBtn: Button
    // OTA v3.3: chỉ tải/cài khi user bấm Cập nhật. Tự kiểm tra
    // khi mở app chỉ báo trạng thái/dialog một lần cho mỗi bản.
    private var availableUpdate: UpdateManager.UpdateInfo? = null
    private var updateBusy = false
    private var pendingPermissionUpdate:
        UpdateManager.UpdateInfo? = null
    // Theo dõi tải OTA đang chạy ở Activity trước (rotate):
    // trạng thái bền nằm ở UpdateManager, watcher chỉ vẽ lại.
    private var updateDownloadWatcherRunning = false

    // v3.0: picker nhập sticker + tên nhóm đang chờ (ảnh lẻ).
    // v3.9: nhập zip không hỏi tên nữa, nhóm tự đặt theo tên
    // file zip (meowlish-sticker-import-mofusand.zip -> nhóm
    // Mofusand); tên nhóm gần nhất được nhớ bền trong prefs để
    // lần sau không phải đặt lại.
    // v4.0: picker zip chọn NHIỀU file cùng lúc
    // (OpenMultipleDocuments, cùng cơ chế SAF/storage provider
    // như picker ảnh), mỗi zip một nhóm riêng, nhập tuần tự
    // kèm tiến độ + tổng kết từng file.
    private var pendingImportGroup: String = ""
    private val importFilesLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts
            .OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            runImport(
                uris,
                pendingImportGroup.ifBlank {
                    rememberedImportGroup()
                },
            )
        }
    }
    private val importZipLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts
            .OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            runImportZips(uris)
        }
    }
    // v7.5: chon thu muc WhatsApp Stickers qua SAF, giu
    // quyen doc ben de lan sau chi bam Quet WhatsApp.
    private val whatsAppTreeLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts
            .OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            WhatsAppStickerScanner
                .takePersistablePermission(this, uri)
            prefs.edit()
                .putString(PREF_WHATSAPP_TREE, uri.toString())
                .apply()
            runWhatsAppScan(uri)
        }
    }
    private var appearancePickers: LinearLayout? = null

    // v3.9: điều hướng cài đặt từng phần (cardId, tiêu đề, mô tả).
    private val settingsSections = listOf(
        Triple(
            R.id.card_setup, R.string.settings_group_setup,
            R.string.settings_nav_setup_desc,
        ),
        Triple(
            R.id.card_appearance,
            R.string.settings_group_appearance,
            R.string.settings_nav_appearance_desc,
        ),
        Triple(
            R.id.card_vietnamese,
            R.string.settings_group_vietnamese,
            R.string.settings_nav_vietnamese_desc,
        ),
        Triple(
            R.id.card_suggestions,
            R.string.settings_group_suggestions,
            R.string.settings_nav_suggestions_desc,
        ),
        Triple(
            R.id.card_keyboard, R.string.settings_group_keyboard,
            R.string.settings_nav_keyboard_desc,
        ),
        Triple(
            R.id.card_sticker, R.string.settings_group_sticker,
            R.string.settings_nav_sticker_desc,
        ),
        Triple(
            R.id.card_guide, R.string.settings_group_guide,
            R.string.settings_nav_guide_desc,
        ),
    )
    private var currentSectionCardId: Int? = null
    private lateinit var settingsBackCallback: OnBackPressedCallback

    // Để "Đặt lại mặc định" dựng lại UI đúng trạng thái mới.
    private val switchBindings = mutableListOf<Triple<Switch, String, Boolean>>()
    private val choiceBindings =
        mutableListOf<Triple<RadioGroup, String, String>>()

    // Đang đồng bộ UI sau reset: listener không ghi lại prefs/không
    // kích hoạt onChange (audit v2.5).
    private var refreshingBindings = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusEnabled = findViewById(R.id.status_enabled)
        statusSelected = findViewById(R.id.status_selected)
        learnedCount = findViewById(R.id.learned_count)
        clipboardCount = findViewById(R.id.clipboard_count)
        klipyKeyStatus = findViewById(R.id.klipy_key_status)
        cacheSize = findViewById(R.id.cache_size)
        clearCacheBtn = findViewById(R.id.btn_clear_cache)
        deleteKeyBtn = findViewById(R.id.btn_delete_key)
        keyInput = findViewById(R.id.klipy_key_input)
        updateStatus = findViewById(R.id.update_status)
        checkUpdateBtn = findViewById(R.id.btn_check_update)
        installUpdateBtn = findViewById(R.id.btn_install_update)

        findViewById<Button>(R.id.btn_enable).setOnClickListener {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        findViewById<Button>(R.id.btn_select).setOnClickListener {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE)
                as InputMethodManager
            imm.showInputMethodPicker()
        }
        findViewById<Button>(R.id.btn_maker).setOnClickListener {
            startActivity(Intent(this, StickerMakerActivity::class.java))
        }

        buildAppearanceGroup()
        buildVietnameseGroup()
        buildSuggestionsGroup()
        buildKeyboardGroup()
        buildKlipyGroup()
        buildImportGroup()
        buildPackGroup()
        buildGuideGroup()
        buildUpdateGroup()
        buildSettingsNav()
        restorePendingUpdate()
        syncUpdateDownloadState()
        refreshPreview()
        // Deep link từ bàn phím chỉ xử lý ở lần tạo đầu
        // (savedInstanceState == null) và tiêu thụ extra ngay:
        // xoay máy/process chết recreate ưu tiên mục đã lưu,
        // không kích hoạt lại dialog nhập/kiểm tra cập nhật
        // (tester v3.9: bản trước buildImportGroup/buildPackGroup
        // tự đọc intent nên dialog/scroll chạy trước khi hiện
        // đúng mục và lặp lại mỗi lần xoay).
        val deepLink = consumeDeepLinkExtras(intent)
        if (savedInstanceState == null && deepLink != null) {
            handleDeepLink(deepLink)
        } else {
            // Xoay máy/process chết: mở lại đúng mục đang xem,
            // không bắt kéo lại từ đầu; mặc định là danh sách mục.
            val restored = savedInstanceState
                ?.getInt("settings_section_card", 0) ?: 0
            if (settingsSections.any { it.first == restored }) {
                showSettingsSection(restored)
            } else {
                showSettingsHome()
            }
            maybeAutoCheckUpdate()
        }
    }

    /** Deep link một lần từ bàn phím; extra bị xóa ngay khi đọc
     *  để recreate không xử lý lại. */
    private enum class DeepLink { IMPORT, PACKS, UPDATE }

    private fun consumeDeepLinkExtras(source: Intent): DeepLink? {
        val openImport =
            source.getBooleanExtra("open_import", false)
        val openPacks =
            source.getBooleanExtra("open_packs", false)
        val openUpdate =
            source.getBooleanExtra("open_update", false)
        source.removeExtra("open_import")
        source.removeExtra("open_packs")
        source.removeExtra("open_update")
        return when {
            openImport -> DeepLink.IMPORT
            openPacks -> DeepLink.PACKS
            openUpdate -> DeepLink.UPDATE
            else -> null
        }
    }

    private fun handleDeepLink(deepLink: DeepLink) {
        when (deepLink) {
            DeepLink.IMPORT -> {
                showSettingsSection(R.id.card_sticker)
                askImportGroupName()
            }
            DeepLink.PACKS -> {
                showSettingsSection(R.id.card_sticker)
                scrollToPacks()
                maybeAutoCheckUpdate()
            }
            DeepLink.UPDATE -> {
                showSettingsSection(R.id.card_guide)
                scrollToUpdate()
                checkForUpdate(manual = true)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        refreshLearnedCount()
        refreshClipboardCount()
        refreshKlipyStatus()
        refreshCacheSize()
        refreshImportGroups()
        refreshPackList()
        refreshAppearancePickers()
        refreshPreview()
        if (availableUpdate == null) restorePendingUpdate()
        val pending = pendingPermissionUpdate
        if (pending != null && UpdateManager.canRequestInstall(this)) {
            pendingPermissionUpdate = null
            availableUpdate = pending
            // Đã có quyền: giữ bản ghi bản mới (rotate/process
            // chết vẫn còn nút Cập nhật), bỏ cờ chờ quyền.
            persistPendingUpdate(pending, awaitingPermission = false)
            updateStatus.text =
                getString(R.string.update_permission_ready)
            installUpdateBtn.visibility = View.VISIBLE
            installUpdateBtn.isEnabled = !updateBusy
        }
        syncUpdateDownloadState()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // App đang mở nhận deep link mới: xử lý một lần rồi
        // tiêu thụ extra như onCreate, xoay máy sau đó không
        // kích hoạt lại.
        consumeDeepLinkExtras(intent)?.let { handleDeepLink(it) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(
            "settings_section_card", currentSectionCardId ?: 0,
        )
    }

    // ================= Điều hướng cài đặt từng phần (v3.9) =====

    private fun buildSettingsNav() {
        val rows = findViewById<LinearLayout>(R.id.settings_nav_rows)
        rows.removeAllViews()
        for ((cardId, titleRes, descRes) in settingsSections) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(60)
                setPadding(dp(16), dp(10), dp(12), dp(10))
                isClickable = true
                isFocusable = true
                contentDescription = getString(titleRes)
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(
                        ContextCompat.getColor(
                            context, R.color.key_bg,
                        ),
                    )
                    setStroke(
                        dp(1),
                        ContextCompat.getColor(
                            context, R.color.card_stroke,
                        ),
                    )
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(8) }
                setOnClickListener { showSettingsSection(cardId) }
            }
            row.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                )
                addView(TextView(context).apply {
                    setText(titleRes)
                    textSize = 16f
                    setTypeface(
                        typeface, android.graphics.Typeface.BOLD,
                    )
                    setTextColor(
                        ContextCompat.getColor(
                            context, R.color.key_text,
                        ),
                    )
                })
                addView(TextView(context).apply {
                    setText(descRes)
                    textSize = 13f
                    setTextColor(
                        ContextCompat.getColor(
                            context, R.color.tab_text,
                        ),
                    )
                })
            })
            row.addView(TextView(this).apply {
                text = "›"
                textSize = 26f
                setTextColor(
                    ContextCompat.getColor(context, R.color.teal),
                )
                setPadding(dp(8), 0, dp(4), 0)
            })
            rows.addView(row)
        }
        findViewById<Button>(R.id.btn_settings_back)
            .setOnClickListener { showSettingsHome() }
        settingsBackCallback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                showSettingsHome()
            }
        }
        onBackPressedDispatcher.addCallback(
            this, settingsBackCallback,
        )
    }

    private fun showSettingsHome() {
        currentSectionCardId = null
        findViewById<View>(R.id.settings_nav).visibility =
            View.VISIBLE
        findViewById<View>(R.id.settings_back_bar).visibility =
            View.GONE
        for ((cardId, _, _) in settingsSections) {
            findViewById<View>(cardId).visibility = View.GONE
        }
        if (::settingsBackCallback.isInitialized) {
            settingsBackCallback.isEnabled = false
        }
        scrollSettingsToTop()
    }

    private fun showSettingsSection(cardId: Int) {
        val section = settingsSections
            .firstOrNull { it.first == cardId } ?: return
        currentSectionCardId = cardId
        findViewById<View>(R.id.settings_nav).visibility =
            View.GONE
        findViewById<View>(R.id.settings_back_bar).visibility =
            View.VISIBLE
        findViewById<TextView>(R.id.settings_section_title)
            .setText(section.second)
        for ((id, _, _) in settingsSections) {
            findViewById<View>(id).visibility =
                if (id == cardId) View.VISIBLE else View.GONE
        }
        if (::settingsBackCallback.isInitialized) {
            settingsBackCallback.isEnabled = true
        }
        scrollSettingsToTop()
    }

    private fun scrollSettingsToTop() {
        val scroll = findViewById<View>(R.id.main_scroll)
        scroll.post {
            (scroll as? android.widget.ScrollView)
                ?.scrollTo(0, 0)
        }
    }

    // ================= Dựng nhóm Settings =================

    private fun buildAppearanceGroup() {
        val group = findViewById<LinearLayout>(R.id.group_appearance)
        // v3.0: lưới chủ đề có màu xem trước (16 theme), kiểu phím
        // và màu nhấn — chạm là áp dụng + preview đổi ngay.
        val pickers = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        appearancePickers = pickers
        group.addView(pickers)
        refreshAppearancePickers()
        addChoiceGroup(
            group, R.string.settings_keyboard_height,
            listOf(
                KeyboardSettings.KeyboardHeight.LOW.storage to
                    R.string.settings_height_low,
                KeyboardSettings.KeyboardHeight.MEDIUM.storage to
                    R.string.settings_height_medium,
                KeyboardSettings.KeyboardHeight.HIGH.storage to
                    R.string.settings_height_high,
                KeyboardSettings.KeyboardHeight.EXTRA_HIGH.storage to
                    R.string.settings_height_extra_high,
            ),
            KeyboardSettings.KEY_KEYBOARD_HEIGHT,
            KeyboardSettings.KeyboardHeight.MEDIUM.storage,
        )
        addChoiceGroup(
            group, R.string.settings_key_font_size,
            listOf(
                KeyboardSettings.KeyFontSize.SMALL.storage to
                    R.string.settings_font_small,
                KeyboardSettings.KeyFontSize.MEDIUM.storage to
                    R.string.settings_font_medium,
                KeyboardSettings.KeyFontSize.LARGE.storage to
                    R.string.settings_font_large,
            ),
            KeyboardSettings.KEY_KEY_FONT_SIZE,
            KeyboardSettings.KeyFontSize.MEDIUM.storage,
        )
    }

    private fun themeLabel(theme: KeyboardSettings.ThemeId): Int =
        when (theme) {
            KeyboardSettings.ThemeId.CREAM -> R.string.settings_theme_cream
            KeyboardSettings.ThemeId.TEAL -> R.string.settings_theme_teal
            KeyboardSettings.ThemeId.PINK -> R.string.settings_theme_pink
            KeyboardSettings.ThemeId.OCEAN -> R.string.settings_theme_ocean
            KeyboardSettings.ThemeId.SKY -> R.string.settings_theme_sky
            KeyboardSettings.ThemeId.LAVENDER ->
                R.string.settings_theme_lavender
            KeyboardSettings.ThemeId.MINT -> R.string.settings_theme_mint
            KeyboardSettings.ThemeId.MATCHA ->
                R.string.settings_theme_matcha
            KeyboardSettings.ThemeId.PEACH -> R.string.settings_theme_peach
            KeyboardSettings.ThemeId.LEMON -> R.string.settings_theme_lemon
            KeyboardSettings.ThemeId.SUNSET ->
                R.string.settings_theme_sunset
            KeyboardSettings.ThemeId.DARK -> R.string.settings_theme_dark
            KeyboardSettings.ThemeId.MIDNIGHT ->
                R.string.settings_theme_midnight
            KeyboardSettings.ThemeId.FOREST ->
                R.string.settings_theme_forest
            KeyboardSettings.ThemeId.PLUM -> R.string.settings_theme_plum
            KeyboardSettings.ThemeId.AMOLED ->
                R.string.settings_theme_amoled
        }

    /** Dựng lại lưới theme/kiểu phím/màu nhấn theo prefs hiện tại
     *  (sau khi chọn, reset, hoặc quay lại app). */
    private fun refreshAppearancePickers() {
        val container = appearancePickers ?: return
        container.removeAllViews()
        fun label(res: Int) {
            container.addView(TextView(this).apply {
                setText(res)
                textSize = 15f
                setTextColor(
                    ContextCompat.getColor(context, R.color.key_text),
                )
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(12) }
            })
        }
        fun grid(
            options: List<Triple<String, String, Pair<Int, Int>>>,
            cols: Int,
            prefKey: String,
            default: String,
        ) {
            val current = prefs.getString(prefKey, default) ?: default
            var row: LinearLayout? = null
            for ((index, option) in options.withIndex()) {
                if (index % cols == 0) {
                    row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).apply { topMargin = dp(6) }
                    }
                    container.addView(row)
                }
                val (value, text, colors) = option
                val selected = value == current
                row?.addView(Button(this).apply {
                    this.text = text
                    textSize = 12f
                    isAllCaps = false
                    minWidth = 0
                    minHeight = 0
                    setPadding(dp(2), dp(8), dp(2), dp(8))
                    setTextColor(colors.second)
                    background = GradientDrawable().apply {
                        cornerRadius = dp(10).toFloat()
                        setColor(colors.first)
                        if (selected) {
                            setStroke(
                                dp(3),
                                ContextCompat.getColor(
                                    context, R.color.teal,
                                ),
                            )
                        }
                    }
                    contentDescription = text +
                        if (selected) " ✓" else ""
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                    ).apply {
                        if (index % cols > 0) leftMargin = dp(6)
                    }
                    setOnClickListener {
                        prefs.edit().putString(prefKey, value).apply()
                        refreshAppearancePickers()
                        refreshPreview()
                    }
                })
            }
        }
        label(R.string.settings_theme)
        grid(
            KeyboardSettings.ThemeId.entries.map { theme ->
                val pal = KeyboardSettings.paletteFor(theme)
                Triple(
                    theme.storage, getString(themeLabel(theme)),
                    pal.keyboardBg to pal.keyText,
                )
            },
            cols = 4,
            prefKey = KeyboardSettings.KEY_THEME,
            default = KeyboardSettings.ThemeId.CREAM.storage,
        )
        label(R.string.settings_key_style)
        grid(
            listOf(
                KeyboardSettings.KeyStyle.ROUNDED to
                    R.string.settings_key_style_rounded,
                KeyboardSettings.KeyStyle.SQUARE to
                    R.string.settings_key_style_square,
                KeyboardSettings.KeyStyle.PILL to
                    R.string.settings_key_style_pill,
                KeyboardSettings.KeyStyle.FLAT to
                    R.string.settings_key_style_flat,
            ).map { (style, res) ->
                Triple(
                    style.storage, getString(res),
                    ContextCompat.getColor(this, R.color.key_func_bg) to
                        ContextCompat.getColor(this, R.color.key_text),
                )
            },
            cols = 4,
            prefKey = KeyboardSettings.KEY_KEY_STYLE,
            default = KeyboardSettings.KeyStyle.ROUNDED.storage,
        )
        label(R.string.settings_accent)
        grid(
            KeyboardSettings.AccentColor.entries.map { accent ->
                val bg = accent.hex?.let {
                    android.graphics.Color.parseColor(it)
                } ?: ContextCompat.getColor(this, R.color.key_func_bg)
                val fg = if (accent.hex == null) {
                    ContextCompat.getColor(this, R.color.key_text)
                } else {
                    android.graphics.Color.WHITE
                }
                Triple(
                    accent.storage,
                    if (accent == KeyboardSettings.AccentColor.THEME) {
                        getString(R.string.settings_accent_theme)
                    } else {
                        "●"
                    },
                    bg to fg,
                )
            },
            cols = 5,
            prefKey = KeyboardSettings.KEY_ACCENT_COLOR,
            default = KeyboardSettings.AccentColor.THEME.storage,
        )
    }

    // ================= Nhập sticker (v3.0) =================

    private fun buildImportGroup() {
        findViewById<Button>(R.id.btn_import_files)
            .setOnClickListener { askImportGroupName() }
        // Zip: mở picker thẳng chọn nhiều file, mỗi zip một
        // nhóm tự đặt tên theo tên file zip.
        findViewById<Button>(R.id.btn_import_zip)
            .setOnClickListener {
                importZipLauncher.launch(
                    arrayOf(
                        "application/zip",
                        "application/x-zip-compressed",
                        "*/*",
                    ),
                )
            }
        // v7.5: dan link Telegram nhap ca bo mot cham +
        // quet sticker WhatsApp tren may qua SAF.
        findViewById<Button>(R.id.btn_import_telegram)
            .setOnClickListener {
                val input = findViewById<EditText>(
                    R.id.telegram_link_input,
                ).text.toString()
                runTelegramImport(input)
            }
        findViewById<Button>(R.id.btn_scan_whatsapp)
            .setOnClickListener { onScanWhatsAppClicked() }
        refreshImportGroups()
        // Deep link open_import do onCreate/onNewIntent xử lý
        // một lần sau khi hiện mục Sticker; không tự đọc intent
        // ở đây kẻo dialog hiện trên danh sách mục/lặp khi xoay.
    }

    /** Tên nhóm nhập gần nhất, nhớ bền qua các lần mở app. */
    private fun rememberedImportGroup(): String =
        prefs.getString(PREF_IMPORT_GROUP, null)
            ?.trim()?.ifBlank { null }
            ?: getString(R.string.import_group_default)

    private fun rememberImportGroup(name: String) {
        if (name.isNotBlank()) {
            prefs.edit().putString(PREF_IMPORT_GROUP, name)
                .apply()
        }
    }

    /** Tên hiển thị của file user chọn (để suy tên nhóm zip). */
    private fun displayNameOf(uri: Uri): String {
        try {
            contentResolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME),
                null, null, null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val name = cursor.getString(0)
                    if (!name.isNullOrBlank()) return name
                }
            }
        } catch (e: Exception) {
            // Không đọc được tên hiển thị thì dùng đoạn cuối URI.
        }
        return uri.lastPathSegment ?: ""
    }

    /**
     * Nhập ảnh lẻ: dialog tên nhóm điền sẵn tên đã nhớ lần trước
     * (user sửa được nếu muốn nhóm khác), xác nhận là nhớ luôn.
     */
    private fun askImportGroupName() {
        val input = EditText(this).apply {
            hint = getString(R.string.import_group_name_hint)
            setText(rememberedImportGroup())
            setSelection(text.length)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.import_group_name_title)
            .setView(input)
            .setNegativeButton(R.string.settings_cancel, null)
            .setPositiveButton(R.string.import_files) { _, _ ->
                pendingImportGroup = input.text.toString().trim()
                    .ifBlank { rememberedImportGroup() }
                rememberImportGroup(pendingImportGroup)
                importFilesLauncher.launch(
                    arrayOf(
                        "image/png", "image/webp", "image/gif",
                        "image/jpeg",
                    ),
                )
            }
            .show()
    }

    private fun runImport(uris: List<Uri>, group: String) {
        Toast.makeText(
            this, R.string.sticker_downloading, Toast.LENGTH_SHORT,
        ).show()
        Thread {
            val sources = uris.mapNotNull { uri ->
                try {
                    contentResolver.openInputStream(uri)
                        ?.let { uri.toString() to it }
                } catch (e: Exception) {
                    null
                }
            }
            val result = StickerImporter.importStreams(
                this, group, sources,
            )
            if (result.imported > 0) {
                rememberImportGroup(result.groupName)
            }
            runOnUiThread {
                refreshImportGroups()
                Toast.makeText(
                    this,
                    when {
                        result.imported == 0 ->
                            getString(R.string.import_failed)
                        result.skipped > 0 -> getString(
                            R.string.import_done_skipped,
                            result.imported, result.groupName,
                            result.skipped,
                        )
                        else -> getString(
                            R.string.import_done,
                            result.imported, result.groupName,
                        )
                    },
                    Toast.LENGTH_LONG,
                ).show()
            }
        }.start()
    }

    /**
     * Nhập nhiều file zip (v4.0): mỗi zip một nhóm riêng tự đặt
     * tên theo tên file, nhập tuần tự đúng thứ tự đã chọn, dialog
     * tiến độ rõ từng file (đang nhập file mấy/tổng, tên file,
     * nhóm đích, các file đã xong), cuối đợt dialog tổng kết
     * thành công/thất bại từng file/nhóm. Một file lỗi không
     * chặn các file còn lại (StickerImporter.importMultipleZips).
     * Tên nhóm dự phòng (file toàn từ kỹ thuật) chụp một lần
     * trước cả đợt; nhóm thành công gần nhất được nhớ cho lần
     * nhập sau. Chọn một zip duy nhất vẫn đi đúng đường này.
     */
    private fun runImportZips(uris: List<Uri>) {
        val fallbackGroup = rememberedImportGroup()
        val progressDialog = AlertDialog.Builder(this)
            .setTitle(R.string.import_zip_progress_title)
            .setMessage(
                getString(
                    R.string.import_zip_progress, 0, uris.size,
                    "", "",
                ),
            )
            .setCancelable(false)
            .create()
        progressDialog.show()
        Thread {
            // Tên hiển thị từng file đọc ở thread nền (query
            // provider có thể chậm), luồng mở lười từng file
            // ngay trước khi nhập file đó.
            val sources = uris.map { uri ->
                StickerImporter.ZipSource(displayNameOf(uri)) {
                    contentResolver.openInputStream(uri)
                }
            }
            val doneLines = ArrayList<String>()
            val result = StickerImporter.importMultipleZips(
                this, sources, fallbackGroup,
                onProgress = { index, total, fileName, group ->
                    val done = synchronized(doneLines) {
                        doneLines.joinToString("\n")
                    }
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            progressDialog.setMessage(
                                getString(
                                    R.string.import_zip_progress,
                                    index, total, fileName, group,
                                ) + if (done.isEmpty()) {
                                    ""
                                } else {
                                    "\n\n" + done
                                },
                            )
                        }
                    }
                },
                onFileDone = { outcome ->
                    synchronized(doneLines) {
                        doneLines.add(zipOutcomeLine(outcome))
                    }
                },
            )
            // Nhớ nhóm thành công gần nhất (kể cả nhập lại toàn
            // trùng) cho lần nhập sau; cả đợt hỏng thì giữ tên cũ.
            result.outcomes.lastOrNull {
                it.status != StickerImporter.ZipStatus.FAILED
            }?.let { rememberImportGroup(it.groupName) }
            runOnUiThread {
                try {
                    progressDialog.dismiss()
                } catch (e: Exception) {
                    // Dialog đã mất theo activity, bỏ qua.
                }
                refreshImportGroups()
                if (!isFinishing && !isDestroyed) {
                    AlertDialog.Builder(this)
                        .setTitle(R.string.import_zip_summary_title)
                        .setMessage(zipSummaryText(result))
                        .setPositiveButton(
                            android.R.string.ok, null,
                        )
                        .show()
                }
            }
        }.start()
    }

    /**
     * Nhập cả bộ Telegram từ link dán vào (v7.5): tải tuần tự
     * kèm tiến độ từng sticker, tĩnh WebP giữ nguyên, động
     * .tgs đổi GIF, khử trùng SHA vào một nhóm tên bộ ở tab
     * Của tôi. Lỗi mạng/máy chủ tải đưa đường thay thế mở
     * trang tải bộ + nhập ZIP sẵn có, không bắt user nhập
     * bot token.
     */
    private fun runTelegramImport(input: String) {
        if (TelegramStickerImporter.parseSetName(input) == null) {
            AlertDialog.Builder(this)
                .setMessage(R.string.import_telegram_fail_invalid)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        val progressDialog = AlertDialog.Builder(this)
            .setTitle(R.string.import_telegram_progress_title)
            .setMessage(
                getString(
                    R.string.import_telegram_progress, 0, 0, "",
                ),
            )
            .setCancelable(false)
            .create()
        progressDialog.show()
        Thread {
            val result = TelegramStickerImporter.importSet(
                this, input,
            ) { done, total, title ->
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        progressDialog.setMessage(
                            getString(
                                R.string
                                    .import_telegram_progress,
                                done, total, title,
                            ),
                        )
                    }
                }
            }
            runOnUiThread {
                try {
                    progressDialog.dismiss()
                } catch (e: Exception) {
                    // Dialog đã mất theo activity, bỏ qua.
                }
                refreshImportGroups()
                if (isFinishing || isDestroyed) {
                    return@runOnUiThread
                }
                when (result.failure) {
                    null -> {
                        rememberImportGroup(result.title)
                        val lines = ArrayList<String>()
                        lines.add(
                            getString(
                                R.string.import_telegram_done,
                                result.imported, result.total,
                                result.title,
                            ),
                        )
                        if (result.duplicates > 0) {
                            lines.add(
                                getString(
                                    R.string
                                        .import_telegram_extra_duplicates,
                                    result.duplicates,
                                ),
                            )
                        }
                        if (result.animatedConverted > 0) {
                            lines.add(
                                getString(
                                    R.string
                                        .import_telegram_extra_animated,
                                    result.animatedConverted,
                                ),
                            )
                        }
                        if (result.videoTruncated > 0) {
                            lines.add(
                                getString(
                                    R.string
                                        .import_telegram_extra_truncated,
                                    result.videoTruncated,
                                ),
                            )
                        }
                        if (result.staticFallback > 0) {
                            lines.add(
                                getString(
                                    R.string
                                        .import_telegram_extra_static,
                                    result.staticFallback,
                                ),
                            )
                        }
                        if (result.replaced > 0) {
                            lines.add(
                                getString(
                                    R.string
                                        .import_telegram_extra_replaced,
                                    result.replaced,
                                ),
                            )
                        }
                        if (result.downloadFailed > 0) {
                            lines.add(
                                getString(
                                    R.string
                                        .import_telegram_extra_failed,
                                    result.downloadFailed,
                                ),
                            )
                        }
                        AlertDialog.Builder(this)
                            .setMessage(lines.joinToString("\n"))
                            .setPositiveButton(
                                android.R.string.ok, null,
                            )
                            .show()
                    }
                    TelegramStickerImporter.Failure
                        .INVALID_LINK ->
                        AlertDialog.Builder(this)
                            .setMessage(
                                R.string
                                    .import_telegram_fail_invalid,
                            )
                            .setPositiveButton(
                                android.R.string.ok, null,
                            )
                            .show()
                    TelegramStickerImporter.Failure.NOT_FOUND ->
                        AlertDialog.Builder(this)
                            .setMessage(
                                getString(
                                    R.string
                                        .import_telegram_fail_not_found,
                                    result.setName,
                                ),
                            )
                            .setPositiveButton(
                                android.R.string.ok, null,
                            )
                            .show()
                    else -> {
                        // Đường thay thế dễ nhất khi máy chủ tải
                        // chặn/chậm: mở trang tải đúng bộ này
                        // lấy ZIP, hoặc nhập ZIP ngay trong app.
                        val message = if (
                            result.failure ==
                            TelegramStickerImporter.Failure.EMPTY
                        ) {
                            R.string.import_telegram_fail_empty
                        } else {
                            R.string.import_telegram_fail_network
                        }
                        AlertDialog.Builder(this)
                            .setMessage(message)
                            .setPositiveButton(
                                R.string
                                    .import_telegram_open_download,
                            ) { _, _ ->
                                try {
                                    startActivity(
                                        Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse(
                                                "https://stickerapi.sbs" +
                                                    "/tools/telegram-" +
                                                    "sticker-downloader",
                                            ),
                                        ),
                                    )
                                } catch (e: Exception) {
                                    // Không có trình duyệt: bỏ qua,
                                    // user vẫn nhập ZIP được.
                                }
                            }
                            .setNeutralButton(
                                R.string
                                    .import_telegram_import_zip,
                            ) { _, _ ->
                                importZipLauncher.launch(
                                    arrayOf(
                                        "application/zip",
                                        "application/x-zip-" +
                                            "compressed",
                                        "*/*",
                                    ),
                                )
                            }
                            .setNegativeButton(
                                R.string.settings_cancel, null,
                            )
                            .show()
                    }
                }
            }
        }.start()
    }

    /**
     * Quét WhatsApp (v7.5): đã có thư mục + quyền đọc bền thì
     * quét ngay; chưa có/mất quyền thì hướng dẫn chọn đúng
     * thư mục WhatsApp Stickers qua SAF.
     */
    private fun onScanWhatsAppClicked() {
        val saved = prefs.getString(PREF_WHATSAPP_TREE, null)
        val uri = saved?.let {
            try {
                Uri.parse(it)
            } catch (e: Exception) {
                null
            }
        }
        if (uri != null &&
            WhatsAppStickerScanner
                .hasPersistedPermission(this, uri)
        ) {
            runWhatsAppScan(uri)
        } else {
            pickWhatsAppFolder()
        }
    }

    private fun pickWhatsAppFolder() {
        AlertDialog.Builder(this)
            .setTitle(R.string.import_whatsapp_pick_title)
            .setMessage(R.string.import_whatsapp_pick_message)
            .setNegativeButton(R.string.settings_cancel, null)
            .setPositiveButton(
                R.string.import_whatsapp_pick_button,
            ) { _, _ ->
                try {
                    whatsAppTreeLauncher.launch(
                        WhatsAppStickerScanner
                            .suggestedTreeUri(),
                    )
                } catch (e: Exception) {
                    whatsAppTreeLauncher.launch(null)
                }
            }
            .show()
    }

    private fun runWhatsAppScan(treeUri: Uri) {
        val progressDialog = AlertDialog.Builder(this)
            .setTitle(R.string.import_whatsapp_progress_title)
            .setMessage(
                getString(
                    R.string.import_whatsapp_progress, 0, 0,
                ),
            )
            .setCancelable(false)
            .create()
        progressDialog.show()
        Thread {
            val result = WhatsAppStickerScanner.scanAndImport(
                this, treeUri,
            ) { done, total ->
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        progressDialog.setMessage(
                            getString(
                                R.string
                                    .import_whatsapp_progress,
                                done, total,
                            ),
                        )
                    }
                }
            }
            runOnUiThread {
                try {
                    progressDialog.dismiss()
                } catch (e: Exception) {
                    // Dialog đã mất theo activity, bỏ qua.
                }
                refreshImportGroups()
                if (isFinishing || isDestroyed) {
                    return@runOnUiThread
                }
                when (result.failure) {
                    null -> {
                        rememberImportGroup(
                            WhatsAppStickerScanner.GROUP_NAME,
                        )
                        val lines = ArrayList<String>()
                        lines.add(
                            getString(
                                R.string.import_whatsapp_done,
                                result.found, result.imported,
                                result.duplicates,
                            ),
                        )
                        if (result.skipped > 0) {
                            lines.add(
                                getString(
                                    R.string
                                        .import_whatsapp_done_skipped,
                                    result.skipped,
                                ),
                            )
                        }
                        AlertDialog.Builder(this)
                            .setMessage(lines.joinToString("\n"))
                            .setPositiveButton(
                                android.R.string.ok, null,
                            )
                            .show()
                    }
                    else -> {
                        // Mất quyền/thư mục sai/không đọc được:
                        // bỏ URI đã lưu, cho chọn lại ngay.
                        prefs.edit()
                            .remove(PREF_WHATSAPP_TREE).apply()
                        val message = when (result.failure) {
                            WhatsAppStickerScanner.Failure
                                .NO_PERMISSION ->
                                R.string
                                    .import_whatsapp_fail_permission
                            WhatsAppStickerScanner.Failure
                                .WRONG_FOLDER ->
                                R.string
                                    .import_whatsapp_fail_folder
                            else ->
                                R.string
                                    .import_whatsapp_fail_unreadable
                        }
                        AlertDialog.Builder(this)
                            .setMessage(message)
                            .setPositiveButton(
                                R.string.import_whatsapp_repick,
                            ) { _, _ -> pickWhatsAppFolder() }
                            .setNegativeButton(
                                R.string.settings_cancel, null,
                            )
                            .show()
                    }
                }
            }
        }.start()
    }

    /** Một dòng kết quả từng file zip cho tiến độ/tổng kết. */
    private fun zipOutcomeLine(
        outcome: StickerImporter.ZipOutcome,
    ): String = when (outcome.status) {
        StickerImporter.ZipStatus.SUCCESS -> getString(
            R.string.import_zip_line_success,
            outcome.fileName, outcome.groupName,
            outcome.imported,
        ) + zipOutcomeExtras(outcome)
        StickerImporter.ZipStatus.DUPLICATE_ONLY -> getString(
            R.string.import_zip_line_duplicate,
            outcome.fileName, outcome.groupName,
            outcome.duplicates,
        ) + zipOutcomeExtras(outcome)
        StickerImporter.ZipStatus.FAILED -> getString(
            R.string.import_zip_line_failed,
            outcome.fileName,
            getString(
                when (outcome.failure) {
                    StickerImporter.ZipFailure.OPEN_FAILED ->
                        R.string.import_zip_fail_open
                    StickerImporter.ZipFailure.EMPTY_FILE ->
                        R.string.import_zip_fail_empty
                    StickerImporter.ZipFailure.NOT_ZIP ->
                        R.string.import_zip_fail_not_zip
                    StickerImporter.ZipFailure.TOO_LARGE ->
                        R.string.import_zip_fail_too_large
                    else -> R.string.import_zip_fail_no_valid
                },
            ),
        )
    }

    /** Phần phụ một dòng: trùng/bỏ qua/đạt trần nếu có. */
    private fun zipOutcomeExtras(
        outcome: StickerImporter.ZipOutcome,
    ): String {
        val parts = ArrayList<String>()
        if (outcome.status == StickerImporter.ZipStatus.SUCCESS &&
            outcome.duplicates > 0
        ) {
            parts.add(
                getString(
                    R.string.import_zip_extra_duplicates,
                    outcome.duplicates,
                ),
            )
        }
        val invalidSkipped = outcome.skipped - outcome.duplicates
        if (invalidSkipped > 0) {
            parts.add(
                getString(
                    R.string.import_zip_extra_skipped,
                    invalidSkipped,
                ),
            )
        }
        if (outcome.truncated) {
            parts.add(getString(R.string.import_zip_extra_truncated))
        }
        return if (parts.isEmpty()) {
            ""
        } else {
            " (" + parts.joinToString(", ") + ")"
        }
    }

    /** Tổng kết cả đợt nhập nhiều zip. */
    private fun zipSummaryText(
        result: StickerImporter.MultiZipResult,
    ): String {
        val header = getString(
            R.string.import_zip_summary_header,
            result.successCount, result.outcomes.size,
            result.totalImported,
        )
        val lines = result.outcomes.joinToString("\n") {
            zipOutcomeLine(it)
        }
        return header + "\n\n" + lines + "\n\n" +
            getString(R.string.import_zip_summary_footer)
    }

    private fun refreshImportGroups() {
        val container = findViewById<LinearLayout>(
            R.id.import_groups_container,
        ) ?: return
        Thread {
            val groups = StickerStore.getImportedGroups(this)
            runOnUiThread {
                container.removeAllViews()
                if (groups.isEmpty()) {
                    container.addView(TextView(this).apply {
                        setText(R.string.import_groups_empty)
                        textSize = 13f
                        setTextColor(
                            ContextCompat.getColor(
                                context, R.color.tab_text,
                            ),
                        )
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).apply { topMargin = dp(6) }
                    })
                    return@runOnUiThread
                }
                for (group in groups) {
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).apply { topMargin = dp(8) }
                    }
                    row.addView(TextView(this).apply {
                        text = getString(
                            R.string.import_group_count,
                            group.name, group.stickers.size,
                        )
                        textSize = 14f
                        setTextColor(
                            ContextCompat.getColor(
                                context, R.color.key_text,
                            ),
                        )
                        layoutParams = LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                        )
                    })
                    row.addView(Button(this).apply {
                        setText(R.string.import_rename)
                        textSize = 13f
                        isAllCaps = false
                        setOnClickListener {
                            val input = EditText(this@MainActivity)
                                .apply {
                                    setText(group.name)
                                    setSelection(text.length)
                                }
                            AlertDialog.Builder(this@MainActivity)
                                .setTitle(
                                    R.string.import_group_name_title,
                                )
                                .setView(input)
                                .setNegativeButton(
                                    R.string.settings_cancel, null,
                                )
                                .setPositiveButton(
                                    R.string.import_rename,
                                ) { _, _ ->
                                    if (StickerStore
                                            .renameImportedGroup(
                                                this@MainActivity,
                                                group.id,
                                                input.text.toString(),
                                            )
                                    ) {
                                        refreshImportGroups()
                                        Toast.makeText(
                                            this@MainActivity,
                                            R.string.import_renamed,
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                }
                                .show()
                        }
                    })
                    row.addView(Button(this).apply {
                        setText(R.string.import_delete_group)
                        textSize = 13f
                        isAllCaps = false
                        setOnClickListener {
                            AlertDialog.Builder(this@MainActivity)
                                .setMessage(
                                    getString(
                                        R.string.import_delete_confirm,
                                        group.name,
                                        group.stickers.size,
                                    ),
                                )
                                .setNegativeButton(
                                    R.string.settings_cancel, null,
                                )
                                .setPositiveButton(
                                    R.string.import_delete_group,
                                ) { _, _ ->
                                    Thread {
                                        StickerStore
                                            .deleteImportedGroup(
                                                this@MainActivity,
                                                group.id,
                                            )
                                        runOnUiThread {
                                            refreshImportGroups()
                                            Toast.makeText(
                                                this@MainActivity,
                                                R.string.import_deleted,
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    }.start()
                                }
                                .show()
                        }
                    })
                    container.addView(row)
                }
            }
        }.start()
    }

    // ---------- Bộ sticker tải thêm (v3.0 bổ sung) ----------

    private var packCatalog: List<StickerPackDownloader.PackInfo> =
        StickerPackCatalog.PACKS
    private var downloadingPackId: String? = null
    private var downloadPercent = 0
    private val packPreviewCache =
        mutableMapOf<String, android.graphics.Bitmap>()

    private fun scrollToPacks() {
        val title = findViewById<TextView>(R.id.packs_title)
            ?: return
        title.post {
            title.requestRectangleOnScreen(
                android.graphics.Rect(
                    0, 0, title.width, title.height,
                ),
                false,
            )
        }
    }

    private fun buildPackGroup() {
        refreshPackList()
        // Deep link open_packs do onCreate/onNewIntent xử lý
        // một lần sau khi hiện mục Sticker; không tự đọc intent
        // ở đây kẻo scroll lúc thẻ còn ẩn/lặp khi xoay.
        // Thử lấy catalog mới nhất từ repo (bộ mới không cần cập
        // nhật app); lỗi mạng/404 thì giữ catalog nhúng, báo rõ.
        Thread {
            val remote = StickerPackDownloader.fetchRemoteCatalog()
            runOnUiThread {
                val status = findViewById<TextView>(
                    R.id.packs_status,
                )
                if (remote != null) {
                    // Bộ remote thắng bản nhúng cùng id (version/
                    // sha mới), bộ chỉ có ở bản nhúng vẫn giữ.
                    val merged = remote.toMutableList()
                    for (embedded in StickerPackCatalog.PACKS) {
                        if (merged.none { it.id == embedded.id }) {
                            merged.add(embedded)
                        }
                    }
                    packCatalog = merged
                    status?.setText(R.string.packs_status_remote)
                } else {
                    status?.setText(R.string.packs_status_offline)
                }
                refreshPackList()
            }
        }.start()
    }

    /** Vẽ lại danh sách bộ: xem trước, tên, số sticker, dung
     *  lượng tải, nút Tải về/Đã tải/Xóa/Cập nhật. */
    private fun refreshPackList() {
        val container = findViewById<LinearLayout>(
            R.id.pack_list_container,
        ) ?: return
        Thread {
            val installed = StickerStore.getDownloadedPacks(this)
                .associate { it.id to it.version }
            runOnUiThread {
                container.removeAllViews()
                for (pack in packCatalog) {
                    container.addView(
                        packRow(pack, installed[pack.id]),
                    )
                }
            }
        }.start()
    }

    private fun packRow(
        pack: StickerPackDownloader.PackInfo,
        installedVersion: Int?,
    ): View {
        val keyText = ContextCompat.getColor(
            this, R.color.key_text,
        )
        val tabText = ContextCompat.getColor(
            this, R.color.tab_text,
        )
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12) }
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(
                    ContextCompat.getColor(
                        this@MainActivity, R.color.key_func_bg,
                    ),
                )
            }
        }
        // Dải xem trước thật của bộ (4 sticker mẫu).
        if (pack.previews.isNotEmpty()) {
            val strip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            for (preview in pack.previews.take(4)) {
                val image = ImageView(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        dp(56), dp(56),
                    ).apply { marginEnd = dp(8) }
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    contentDescription = pack.name
                }
                loadPackPreview(image, preview)
                strip.addView(image)
            }
            card.addView(strip)
        }
        card.addView(TextView(this).apply {
            text = pack.name
            textSize = 16f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(keyText)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) }
        })
        if (pack.desc.isNotBlank()) {
            card.addView(TextView(this).apply {
                text = pack.desc
                textSize = 13f
                setTextColor(tabText)
            })
        }
        card.addView(TextView(this).apply {
            text = getString(
                R.string.packs_meta,
                pack.count, formatBytes(pack.downloadBytes),
            )
            textSize = 13f
            setTextColor(tabText)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(4) }
        })
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) }
        }
        val downloading = downloadingPackId == pack.id
        val mainButton = Button(this).apply {
            textSize = 14f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
            when {
                downloading -> {
                    text = getString(
                        R.string.packs_downloading, downloadPercent,
                    )
                    isEnabled = false
                }
                installedVersion == null -> {
                    setText(R.string.packs_download)
                    isEnabled = downloadingPackId == null
                    setOnClickListener { downloadPack(pack) }
                }
                installedVersion < pack.version -> {
                    setText(R.string.packs_update)
                    isEnabled = downloadingPackId == null
                    setOnClickListener { downloadPack(pack) }
                }
                else -> {
                    setText(R.string.packs_installed)
                    isEnabled = downloadingPackId == null
                    setOnClickListener { confirmDeletePack(pack) }
                }
            }
        }
        buttons.addView(mainButton)
        if (installedVersion != null &&
            installedVersion < pack.version && !downloading
        ) {
            buttons.addView(Button(this).apply {
                setText(R.string.import_delete_group)
                textSize = 14f
                isAllCaps = false
                setOnClickListener { confirmDeletePack(pack) }
            })
        }
        card.addView(buttons)
        return card
    }

    /** Xem trước: ưu tiên bản đóng gói trong app; bộ mới từ
     *  catalog remote chưa có trong APK thì tải bản xem trước
     *  (.webp.b64) từ cùng thư mục repo, giải mã rồi hiện. */
    private fun loadPackPreview(image: ImageView, preview: String) {
        packPreviewCache[preview]?.let {
            image.setImageBitmap(it)
            return
        }
        try {
            assets.open("pack-previews/$preview").close()
            Glide.with(this)
                .load("file:///android_asset/pack-previews/$preview")
                .into(image)
            return
        } catch (e: Exception) {
            // Chưa đóng gói: tải từ máy chủ ở luồng nền.
        }
        Thread {
            try {
                // Đọc có trần 300 KB trong lúc tải qua httpGet
                // dùng chung (F2): vượt trần dừng ngay, không đọc
                // toàn bộ vào RAM rồi mới kiểm.
                val b64 = StickerPackDownloader
                    .fetchRemotePreview(preview)
                if (b64 != null) {
                    val bytes = android.util.Base64.decode(
                        b64, android.util.Base64.DEFAULT,
                    )
                    // Xem trước thật 160x160: chặn ảnh khai kích
                    // thước khổng lồ làm OOM khi decode bitmap.
                    val bounds = android.graphics.BitmapFactory
                        .Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeByteArray(
                        bytes, 0, bytes.size, bounds,
                    )
                    if (bounds.outWidth in 1..512 &&
                        bounds.outHeight in 1..512
                    ) {
                        val bitmap =
                            android.graphics.BitmapFactory
                                .decodeByteArray(
                                    bytes, 0, bytes.size,
                                )
                        if (bitmap != null) {
                            runOnUiThread {
                                packPreviewCache[preview] = bitmap
                                image.setImageBitmap(bitmap)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                // Không có xem trước: giữ ô trống, nút tải vẫn thật.
            }
        }.start()
    }

    private fun downloadPack(
        pack: StickerPackDownloader.PackInfo,
    ) {
        if (downloadingPackId != null) return
        downloadingPackId = pack.id
        downloadPercent = 0
        refreshPackList()
        Thread {
            var lastShown = -1
            val outcome = StickerPackDownloader.download(
                this, pack,
            ) { percent ->
                downloadPercent = percent
                if (percent / 5 != lastShown / 5) {
                    lastShown = percent
                    runOnUiThread { refreshPackList() }
                }
            }
            runOnUiThread {
                downloadingPackId = null
                refreshPackList()
                Toast.makeText(
                    this,
                    when (outcome) {
                        is StickerPackDownloader.Outcome.Ok ->
                            getString(
                                R.string.packs_done,
                                pack.name, outcome.installed,
                            )
                        is StickerPackDownloader.Outcome.Fail ->
                            outcome.reason
                    },
                    Toast.LENGTH_LONG,
                ).show()
            }
        }.start()
    }

    private fun confirmDeletePack(
        pack: StickerPackDownloader.PackInfo,
    ) {
        AlertDialog.Builder(this)
            .setMessage(
                getString(
                    R.string.packs_delete_confirm, pack.name,
                ),
            )
            .setNegativeButton(R.string.settings_cancel, null)
            .setPositiveButton(R.string.import_delete_group) { _, _ ->
                Thread {
                    StickerPackDownloader.deletePack(this, pack.id)
                    runOnUiThread {
                        refreshPackList()
                        Toast.makeText(
                            this,
                            R.string.packs_deleted,
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }.start()
            }
            .show()
    }

    private fun buildVietnameseGroup() {
        val group = findViewById<LinearLayout>(R.id.group_vietnamese)
        // Kiểu gõ: chỉ Telex thật; VNI hoãn, không lựa chọn giả.
        addInfoRow(
            group, R.string.settings_input_method,
            R.string.settings_input_method_desc,
        )
        addSwitch(
            group, R.string.settings_autocap, R.string.settings_autocap_desc,
            KeyboardSettings.KEY_AUTO_CAPITALIZE, true,
        )
        addSwitch(
            group, R.string.settings_double_space,
            R.string.settings_double_space_desc,
            KeyboardSettings.KEY_DOUBLE_SPACE_PERIOD, true,
        )
        addSwitch(
            group, R.string.settings_space_after_punct,
            R.string.settings_space_after_punct_desc,
            KeyboardSettings.KEY_SPACE_AFTER_PUNCTUATION, false,
        )
    }

    private fun buildSuggestionsGroup() {
        val group = findViewById<LinearLayout>(R.id.group_suggestions)
        addSwitch(
            group, R.string.settings_show_suggestions,
            R.string.settings_show_suggestions_desc,
            KeyboardSettings.KEY_SHOW_SUGGESTIONS, true,
        )
        addSwitch(
            group, R.string.settings_learn_words,
            R.string.settings_learn_words_desc,
            KeyboardSettings.KEY_LEARN_WORDS, true,
        )
        addSwitch(
            group, R.string.settings_clipboard,
            R.string.settings_clipboard_desc,
            KeyboardSettings.KEY_CLIPBOARD_ENABLED, true,
            onChange = { checked ->
                // Tắt lịch sử bảng tạm thì xóa luôn lịch sử đã lưu
                // (như Gboard), không giữ dữ liệu copy cũ trên máy.
                if (!checked) {
                    clearClipboardAll(clearAll = false)
                    refreshClipboardCount()
                }
            },
        )
        findViewById<Button>(R.id.btn_clear_clipboard)
            .setOnClickListener {
                clearClipboardAll(clearAll = true)
                refreshClipboardCount()
                Toast.makeText(
                    this, R.string.settings_clipboard_cleared,
                    Toast.LENGTH_SHORT,
                ).show()
            }
        findViewById<Button>(R.id.btn_clear_learned).setOnClickListener {
            prefs.edit()
                .remove(KeyboardSettings.KEY_LEARNED_WORDS).apply()
            refreshLearnedCount()
            Toast.makeText(
                this, R.string.settings_learned_cleared, Toast.LENGTH_SHORT,
            ).show()
        }
    }

    private fun buildKeyboardGroup() {
        val group = findViewById<LinearLayout>(R.id.group_keyboard)
        addSwitch(
            group, R.string.settings_number_row,
            R.string.settings_number_row_desc,
            KeyboardSettings.KEY_NUMBER_ROW, false, refreshPreview = true,
        )
        addSwitch(
            group, R.string.settings_haptic, R.string.settings_haptic_desc,
            KeyboardSettings.KEY_HAPTIC, true,
        )
        addSwitch(
            group, R.string.settings_key_sound,
            R.string.settings_key_sound_desc,
            KeyboardSettings.KEY_KEY_SOUND, false,
        )
        addSwitch(
            group, R.string.settings_key_preview,
            R.string.settings_key_preview_desc,
            KeyboardSettings.KEY_KEY_PREVIEW, true,
        )
        addSwitch(
            group, R.string.settings_long_press,
            R.string.settings_long_press_desc,
            KeyboardSettings.KEY_LONG_PRESS_ALTERNATES, true,
        )
        addSwitch(
            group, R.string.settings_space_swipe,
            R.string.settings_space_swipe_desc,
            KeyboardSettings.KEY_SPACE_SWIPE_CURSOR, true,
        )
        addSwitch(
            group, R.string.settings_delete_swipe,
            R.string.settings_delete_swipe_desc,
            KeyboardSettings.KEY_DELETE_SWIPE_WORD, true,
        )
        addSwitch(
            group, R.string.settings_sticker_key,
            R.string.settings_sticker_key_desc,
            KeyboardSettings.KEY_SHOW_STICKER_KEY, true,
            refreshPreview = true,
        )
    }

    private fun buildKlipyGroup() {
        findViewById<Button>(R.id.btn_klipy_partner).setOnClickListener {
            try {
                startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://partner.klipy.com"))
                )
            } catch (e: Exception) {
                Toast.makeText(this, R.string.klipy_open_failed, Toast.LENGTH_LONG)
                    .show()
            }
        }
        keyInput.setText(
            prefs.getString(KeyboardSettings.KEY_KLIPY_API_KEY, "") ?: "",
        )
        findViewById<Button>(R.id.btn_save_key).setOnClickListener {
            val key = keyInput.text.toString().trim()
            when (KeyboardSettings.checkKlipyKey(key)) {
                KeyboardSettings.KlipyKeyCheck.EMPTY -> Toast.makeText(
                    this, R.string.klipy_key_empty, Toast.LENGTH_LONG,
                ).show()
                KeyboardSettings.KlipyKeyCheck.HAS_WHITESPACE ->
                    Toast.makeText(
                        this, R.string.klipy_key_whitespace, Toast.LENGTH_LONG,
                    ).show()
                KeyboardSettings.KlipyKeyCheck.TOO_SHORT -> Toast.makeText(
                    this, R.string.klipy_key_short, Toast.LENGTH_LONG,
                ).show()
                KeyboardSettings.KlipyKeyCheck.OK -> {
                    prefs.edit()
                        .putString(KeyboardSettings.KEY_KLIPY_API_KEY, key)
                        .apply()
                    refreshKlipyStatus()
                    Toast.makeText(this, R.string.klipy_saved, Toast.LENGTH_SHORT)
                        .show()
                }
            }
        }
        deleteKeyBtn.setOnClickListener {
            prefs.edit().remove(KeyboardSettings.KEY_KLIPY_API_KEY).apply()
            keyInput.setText("")
            refreshKlipyStatus()
            Toast.makeText(this, R.string.klipy_key_deleted, Toast.LENGTH_SHORT)
                .show()
        }
        clearCacheBtn.setOnClickListener { clearStickerCache() }
    }

    // ================= Cập nhật OTA từ GitHub (v3.3) =================

    private fun buildUpdateGroup() {
        val currentName = UpdateManager.currentVersionName(this)
        val currentCode = UpdateManager.currentVersionCode(this)
        updateStatus.text = getString(
            R.string.update_current_status,
            currentName,
            currentCode,
        )
        checkUpdateBtn.setOnClickListener {
            checkForUpdate(manual = true)
        }
        installUpdateBtn.setOnClickListener {
            val update = availableUpdate ?: return@setOnClickListener
            startUpdateDownload(update)
        }
    }

    private fun scrollToUpdate() {
        val scroll = findViewById<View>(R.id.main_scroll)
        val title = findViewById<View>(R.id.update_title)
        scroll.post {
            // Vị trí title trong ScrollView: cộng offset các cha
            // tới scroll content.
            var y = title.top
            var parent = title.parent as? View
            while (parent != null && parent != scroll) {
                y += parent.top
                parent = parent.parent as? View
            }
            (scroll as? android.widget.ScrollView)
                ?.smoothScrollTo(0, maxOf(0, y - dp(16)))
        }
    }

    /**
     * Lưu bản mới đang chờ (kèm cờ chờ quyền cài đặt) xuống
     * prefs: process bị giết/rotate lúc ở màn hình quyền cài
     * đặt không mất nút Cập nhật (lỗi nhỏ vòng 5). Chỉ lưu siêu
     * dữ liệu bản phát hành công khai, không token/key.
     */
    private fun persistPendingUpdate(
        update: UpdateManager.UpdateInfo,
        awaitingPermission: Boolean,
    ) {
        prefs.edit()
            .putLong("update_pending_version_code", update.versionCode)
            .putString("update_pending_version_name", update.versionName)
            .putString("update_pending_notes", update.notes)
            .putString("update_pending_apk_url", update.apkUrl)
            .putString("update_pending_sha256", update.sha256)
            .putLong("update_pending_size_bytes", update.sizeBytes)
            .putString("update_pending_release_url", update.releaseUrl)
            .putBoolean(
                "update_pending_awaiting_permission",
                awaitingPermission,
            )
            .apply()
    }

    private fun clearPendingUpdate() {
        prefs.edit()
            .remove("update_pending_version_code")
            .remove("update_pending_version_name")
            .remove("update_pending_notes")
            .remove("update_pending_apk_url")
            .remove("update_pending_sha256")
            .remove("update_pending_size_bytes")
            .remove("update_pending_release_url")
            .remove("update_pending_awaiting_permission")
            .apply()
    }

    /**
     * Khôi phục bản mới đang chờ từ prefs sau rotate/process
     * chết. Bản ghi hỏng/không còn mới hơn bản đang chạy (đã
     * cài xong) thì xóa, không hiện nút Cập nhật ma.
     */
    private fun restorePendingUpdate() {
        val code = prefs.getLong("update_pending_version_code", 0L)
        if (code <= 0L) return
        val info = UpdateManager.UpdateInfo(
            versionCode = code,
            versionName = prefs.getString(
                "update_pending_version_name", "",
            ) ?: "",
            notes = prefs.getString("update_pending_notes", "") ?: "",
            apkUrl = prefs.getString("update_pending_apk_url", "") ?: "",
            sha256 = prefs.getString("update_pending_sha256", "") ?: "",
            sizeBytes = prefs.getLong("update_pending_size_bytes", 0L),
            releaseUrl = prefs.getString(
                "update_pending_release_url",
                UpdateManager.RELEASES_URL,
            ) ?: UpdateManager.RELEASES_URL,
        )
        val currentCode = UpdateManager.currentVersionCode(this)
        if (code <= currentCode ||
            UpdateManager.validateDownloadInfo(info) != null
        ) {
            clearPendingUpdate()
            return
        }
        availableUpdate = info
        val awaiting = prefs.getBoolean(
            "update_pending_awaiting_permission", false,
        )
        if (awaiting) pendingPermissionUpdate = info
        installUpdateBtn.visibility = View.VISIBLE
        installUpdateBtn.isEnabled = !updateBusy &&
            !UpdateManager.isDownloading()
        installUpdateBtn.text = getString(R.string.update_now) +
            " " + info.versionName
        updateStatus.text = if (awaiting &&
            UpdateManager.canRequestInstall(this)
        ) {
            getString(R.string.update_permission_ready)
        } else {
            getString(
                R.string.update_available_status,
                info.versionName,
                info.versionCode,
                UpdateManager.currentVersionName(this),
                currentCode,
            )
        }
    }

    /** Tự kiểm tra nhẹ khi mở app: tối đa 6 giờ/lần, chỉ báo. */
    private fun maybeAutoCheckUpdate() {
        val last = prefs.getLong("update_last_check_ms", 0L)
        val now = System.currentTimeMillis()
        // Đồng hồ máy lùi (now < last): coi như tới hạn kiểm
        // tra, không hoãn tới khi đồng hồ bắt kịp mốc cũ.
        if (last > 0L && now >= last &&
            now - last < 6L * 60 * 60 * 1000
        ) return
        // Chỉ đóng dấu 6 giờ khi kiểm tra có kết quả (không lỗi)
        // ở checkForUpdate: mất mạng lần này thì mở app sau tự
        // kiểm lại, không chờ 6 giờ.
        checkForUpdate(manual = false)
    }

    private fun checkForUpdate(manual: Boolean) {
        if (UpdateManager.isDownloading()) {
            syncUpdateDownloadState()
            return
        }
        if (updateBusy) return
        updateBusy = true
        checkUpdateBtn.isEnabled = false
        installUpdateBtn.isEnabled = false
        updateStatus.text = getString(R.string.update_checking)
        val currentCode = UpdateManager.currentVersionCode(this)
        val currentName = UpdateManager.currentVersionName(this)
        Thread {
            val result = UpdateManager.checkForUpdate(currentCode)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                updateBusy = false
                checkUpdateBtn.isEnabled = true
                if (result !is UpdateManager.CheckResult.Error) {
                    prefs.edit().putLong(
                        "update_last_check_ms",
                        System.currentTimeMillis(),
                    ).apply()
                }
                when (result) {
                    is UpdateManager.CheckResult.UpToDate -> {
                        availableUpdate = null
                        pendingPermissionUpdate = null
                        clearPendingUpdate()
                        installUpdateBtn.visibility = View.GONE
                        updateStatus.text = getString(
                            R.string.update_up_to_date_server,
                            currentName,
                            currentCode,
                            result.latest.versionName,
                            result.latest.versionCode,
                        )
                        if (manual) {
                            Toast.makeText(
                                this,
                                updateStatus.text,
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                    }
                    is UpdateManager.CheckResult.Available -> {
                        val update = result.update
                        availableUpdate = update
                        persistPendingUpdate(
                            update,
                            awaitingPermission =
                                pendingPermissionUpdate
                                    ?.versionCode ==
                                    update.versionCode,
                        )
                        updateStatus.text = getString(
                            R.string.update_available_status,
                            update.versionName,
                            update.versionCode,
                            currentName,
                            currentCode,
                        )
                        installUpdateBtn.visibility = View.VISIBLE
                        installUpdateBtn.isEnabled = true
                        installUpdateBtn.text = getString(
                            R.string.update_now,
                        ) + " " + update.versionName
                        val notified = prefs.getLong(
                            "update_notified_version_code",
                            0L,
                        )
                        if (manual || notified != update.versionCode) {
                            prefs.edit().putLong(
                                "update_notified_version_code",
                                update.versionCode,
                            ).apply()
                            showUpdateAvailableDialog(
                                update,
                                currentName,
                                currentCode,
                            )
                        }
                    }
                    is UpdateManager.CheckResult.Error -> {
                        // Giữ nút Cập nhật cũ nếu đã biết bản mới;
                        // lỗi kiểm tra không xóa trạng thái đó.
                        installUpdateBtn.isEnabled =
                            availableUpdate != null
                        updateStatus.text = result.message
                        if (manual) {
                            showUpdateErrorDialog(result.message)
                        }
                    }
                }
            }
        }.start()
    }

    private fun showUpdateAvailableDialog(
        update: UpdateManager.UpdateInfo,
        currentName: String,
        currentCode: Long,
    ) {
        val notesPart = if (update.notes.isNotBlank()) {
            getString(R.string.update_notes_prefix, update.notes)
        } else {
            ""
        }
        AlertDialog.Builder(this)
            .setTitle(
                getString(
                    R.string.update_available_title,
                    update.versionName,
                ),
            )
            .setMessage(
                getString(
                    R.string.update_available_msg,
                    currentName,
                    currentCode,
                    update.versionName,
                    update.versionCode,
                    notesPart,
                ),
            )
            .setNegativeButton(R.string.update_later, null)
            .setPositiveButton(R.string.update_now) { _, _ ->
                startUpdateDownload(update)
            }
            .show()
    }

    private fun showUpdateErrorDialog(message: String) {
        AlertDialog.Builder(this)
            .setTitle(R.string.update_error_title)
            .setMessage(message)
            .setNegativeButton(R.string.update_later, null)
            .setPositiveButton(R.string.update_retry) { _, _ ->
                checkForUpdate(manual = true)
            }
            .show()
    }

    /**
     * Chỉ chạy khi user đã bấm Cập nhật: xin quyền cài đặt nếu
     * cần, tải + kiểm SHA/chữ ký, rồi mở trình cài Android.
     */
    private fun startUpdateDownload(
        update: UpdateManager.UpdateInfo,
    ) {
        // Bấm Cập nhật từ dialog tự kiểm tra ở danh sách mục:
        // mở đúng mục Hướng dẫn/cập nhật để thấy tiến trình.
        if (currentSectionCardId != R.id.card_guide) {
            showSettingsSection(R.id.card_guide)
            scrollToUpdate()
        }
        if (UpdateManager.isDownloading()) {
            syncUpdateDownloadState()
            return
        }
        if (updateBusy) return
        if (!UpdateManager.canRequestInstall(this)) {
            pendingPermissionUpdate = update
            availableUpdate = update
            persistPendingUpdate(update, awaitingPermission = true)
            installUpdateBtn.visibility = View.VISIBLE
            AlertDialog.Builder(this)
                .setTitle(R.string.update_permission_title)
                .setMessage(R.string.update_permission_msg)
                .setNegativeButton(R.string.update_later, null)
                .setPositiveButton(
                    R.string.update_permission_open,
                ) { _, _ ->
                    try {
                        startActivity(
                            UpdateManager.unknownSourcesIntent(this),
                        )
                    } catch (e: Exception) {
                        Toast.makeText(
                            this,
                            R.string.update_install_open_failed,
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
                .show()
            return
        }
        updateBusy = true
        checkUpdateBtn.isEnabled = false
        installUpdateBtn.isEnabled = false
        updateStatus.text = getString(
            R.string.update_downloading,
            update.versionName,
            0,
        )
        Thread {
            val result = UpdateManager.downloadApk(
                this@MainActivity,
                update,
            ) { percent ->
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        updateStatus.text = getString(
                            R.string.update_downloading,
                            update.versionName,
                            percent,
                        )
                    }
                }
            }
            // Kiểm package/version/chữ ký APK ở luồng nền,
            // không chặn UI thread (lỗi nhỏ vòng 5).
            val readiness =
                (result as? UpdateManager.DownloadResult.Ok)?.let {
                    UpdateManager.verifyApk(this, it.file, update)
                }
            runOnUiThread {
                if (isFinishing || isDestroyed) {
                    return@runOnUiThread
                }
                updateBusy = false
                checkUpdateBtn.isEnabled = true
                installUpdateBtn.isEnabled = true
                when (result) {
                    is UpdateManager.DownloadResult.Error -> {
                        updateStatus.text = result.message
                        AlertDialog.Builder(this)
                            .setTitle(R.string.update_error_title)
                            .setMessage(result.message)
                            .setNegativeButton(
                                R.string.update_later,
                                null,
                            )
                            .setPositiveButton(
                                R.string.update_retry,
                            ) { _, _ ->
                                startUpdateDownload(update)
                            }
                            .show()
                    }
                    is UpdateManager.DownloadResult.Ok -> {
                        when (readiness) {
                            UpdateManager.InstallReadiness.READY -> {
                                updateStatus.text = getString(
                                    R.string
                                        .update_downloaded_opening,
                                )
                                try {
                                    startActivity(
                                        UpdateManager.installIntent(
                                            this,
                                            result.file,
                                        ),
                                    )
                                } catch (e: Exception) {
                                    updateStatus.text = getString(
                                        R.string
                                            .update_install_open_failed,
                                    )
                                    Toast.makeText(
                                        this,
                                        R.string
                                            .update_install_open_failed,
                                        Toast.LENGTH_LONG,
                                    ).show()
                                }
                            }
                            UpdateManager.InstallReadiness
                                .SIGNATURE_MISMATCH -> {
                                val message = getString(
                                    R.string.update_signature_msg,
                                    update.versionName,
                                )
                                updateStatus.text = message
                                AlertDialog.Builder(this)
                                    .setTitle(
                                        R.string
                                            .update_signature_title,
                                    )
                                    .setMessage(message)
                                    .setNegativeButton(
                                        R.string.update_later,
                                        null,
                                    )
                                    .setPositiveButton(
                                        R.string
                                            .update_open_release,
                                    ) { _, _ ->
                                        try {
                                            startActivity(
                                                Intent(
                                                    Intent.ACTION_VIEW,
                                                    Uri.parse(
                                                        update
                                                            .releaseUrl,
                                                    ),
                                                ),
                                            )
                                        } catch (e: Exception) {
                                            Toast.makeText(
                                                this,
                                                R.string
                                                    .klipy_open_failed,
                                                Toast.LENGTH_LONG,
                                            ).show()
                                        }
                                    }
                                    .show()
                            }
                            UpdateManager.InstallReadiness
                                .PACKAGE_MISMATCH -> {
                                updateStatus.text = getString(
                                    R.string
                                        .update_package_mismatch,
                                )
                                showUpdateErrorDialog(
                                    updateStatus.text.toString(),
                                )
                            }
                            UpdateManager.InstallReadiness
                                .VERSION_MISMATCH -> {
                                updateStatus.text = getString(
                                    R.string
                                        .update_version_mismatch,
                                )
                                showUpdateErrorDialog(
                                    updateStatus.text.toString(),
                                )
                            }
                            UpdateManager.InstallReadiness
                                .INVALID_APK -> {
                                updateStatus.text = getString(
                                    R.string.update_invalid_apk,
                                )
                                showUpdateErrorDialog(
                                    updateStatus.text.toString(),
                                )
                            }
                            // readiness chỉ null khi tải lỗi,
                            // nhánh Ok này không tới được.
                            null -> Unit
                        }
                    }
                }
            }
        }.start()
    }

    /**
     * Đồng bộ UI với trạng thái tải OTA toàn process (vòng 6,
     * phần trăm sống vòng 7): rotate lúc đang tải thì Activity
     * mới thấy nút bị khóa + phần trăm đang tải, watcher poll
     * trạng thái dùng chung và cập nhật phần trăm lên UI mỗi
     * vòng (progress callback thuộc Activity cũ đã bị hủy nên
     * không dùng được), tải xong mở lại nút (không tự cài;
     * user bấm Cập nhật tiếp, file đã tải khớp SHA được dùng
     * lại). Lỗi tải của luồng cũ cũng hiện rõ.
     */
    private fun syncUpdateDownloadState() {
        val state = UpdateManager.currentDownloadState()
        if (!state.active) return
        updateBusy = true
        checkUpdateBtn.isEnabled = false
        installUpdateBtn.isEnabled = false
        if (availableUpdate != null) {
            installUpdateBtn.visibility = View.VISIBLE
        }
        updateStatus.text = getString(
            R.string.update_downloading,
            availableUpdate?.versionName
                ?: state.versionCode.toString(),
            state.percent,
        )
        if (updateDownloadWatcherRunning) return
        updateDownloadWatcherRunning = true
        Thread {
            var shownPercent = state.percent
            while (UpdateManager.isDownloading()) {
                try {
                    Thread.sleep(300)
                } catch (e: InterruptedException) {
                    break
                }
                val current =
                    UpdateManager.currentDownloadState()
                if (!current.active ||
                    current.percent == shownPercent
                ) {
                    continue
                }
                shownPercent = current.percent
                runOnUiThread {
                    if (isFinishing || isDestroyed) {
                        return@runOnUiThread
                    }
                    val live =
                        UpdateManager.currentDownloadState()
                    if (!live.active) {
                        return@runOnUiThread
                    }
                    updateBusy = true
                    checkUpdateBtn.isEnabled = false
                    installUpdateBtn.isEnabled = false
                    updateStatus.text = getString(
                        R.string.update_downloading,
                        availableUpdate?.versionName
                            ?: live.versionCode.toString(),
                        live.percent,
                    )
                }
            }
            runOnUiThread {
                updateDownloadWatcherRunning = false
                if (isFinishing || isDestroyed) {
                    return@runOnUiThread
                }
                updateBusy = false
                checkUpdateBtn.isEnabled = true
                if (availableUpdate == null) {
                    restorePendingUpdate()
                }
                val done = UpdateManager.currentDownloadState()
                installUpdateBtn.isEnabled =
                    availableUpdate != null
                updateStatus.text = when {
                    done.error != null -> done.error
                    availableUpdate != null -> getString(
                        R.string.update_downloaded_ready,
                        availableUpdate!!.versionName,
                    )
                    else -> updateStatus.text
                }
            }
        }.start()
    }

    private fun buildGuideGroup() {
        val info = try {
            packageManager.getPackageInfo(packageName, 0)
        } catch (e: Exception) {
            null
        }
        findViewById<TextView>(R.id.version_text).text = if (info != null) {
            @Suppress("DEPRECATION")
            getString(
                R.string.settings_version,
                info.versionName ?: "?", info.versionCode,
            )
        } else {
            ""
        }
        findViewById<Button>(R.id.btn_reset_settings).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle(R.string.settings_reset_confirm_title)
                .setMessage(R.string.settings_reset_confirm_msg)
                .setNegativeButton(R.string.settings_cancel, null)
                .setPositiveButton(R.string.settings_reset) { _, _ ->
                    val editor = prefs.edit()
                    for (key in KeyboardSettings.RESETTABLE_KEYS) {
                        editor.remove(key)
                    }
                    editor.apply()
                    refreshAllBindings()
                    refreshAppearancePickers()
                    refreshPreview()
                    // Reset không xóa lịch sử/từ đã học (giữ nguyên
                    // theo mô tả), đếm phải vẽ lại cho khớp thực tế.
                    refreshClipboardCount()
                    refreshLearnedCount()
                    Toast.makeText(
                        this, R.string.settings_reset_done, Toast.LENGTH_SHORT,
                    ).show()
                }
                .show()
        }
    }

    // ================= Helper dựng hàng Settings =================

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun addInfoRow(parent: LinearLayout, titleRes: Int, descRes: Int) {
        parent.addView(TextView(this).apply {
            setText(titleRes)
            textSize = 15f
            setTextColor(ContextCompat.getColor(context, R.color.key_text))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12) }
        })
        parent.addView(descText(descRes))
    }

    private fun descText(descRes: Int): TextView = TextView(this).apply {
        setText(descRes)
        textSize = 13f
        setTextColor(ContextCompat.getColor(context, R.color.tab_text))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    }

    private fun addSwitch(
        parent: LinearLayout,
        titleRes: Int,
        descRes: Int,
        prefKey: String,
        default: Boolean,
        refreshPreview: Boolean = false,
        onChange: ((Boolean) -> Unit)? = null,
    ) {
        val toggle = Switch(this).apply {
            setText(titleRes)
            textSize = 15f
            // Thẻ luôn nền sáng kể cả khi máy Dark mode: ép chữ tối.
            setTextColor(ContextCompat.getColor(context, R.color.key_text))
            isChecked = prefs.getBoolean(prefKey, default)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(10) }
            setOnCheckedChangeListener { _, checked ->
                if (refreshingBindings) return@setOnCheckedChangeListener
                prefs.edit().putBoolean(prefKey, checked).apply()
                if (refreshPreview) refreshPreview()
                onChange?.invoke(checked)
            }
        }
        switchBindings.add(Triple(toggle, prefKey, default))
        parent.addView(toggle)
        parent.addView(descText(descRes))
    }

    private fun addChoiceGroup(
        parent: LinearLayout,
        titleRes: Int,
        options: List<Pair<String, Int>>,
        prefKey: String,
        default: String,
    ) {
        parent.addView(TextView(this).apply {
            setText(titleRes)
            textSize = 15f
            setTextColor(ContextCompat.getColor(context, R.color.key_text))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12) }
        })
        val current = prefs.getString(prefKey, default) ?: default
        val radioGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        for ((value, labelRes) in options) {
            val radio = RadioButton(this).apply {
                setText(labelRes)
                textSize = 14f
                setTextColor(ContextCompat.getColor(context, R.color.key_text))
                tag = value
                isChecked = value == current
                layoutParams = RadioGroup.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                )
            }
            radioGroup.addView(radio)
        }
        radioGroup.setOnCheckedChangeListener { group, checkedId ->
            if (refreshingBindings) return@setOnCheckedChangeListener
            val value = group.findViewById<RadioButton>(checkedId)
                ?.tag as? String ?: return@setOnCheckedChangeListener
            prefs.edit().putString(prefKey, value).apply()
            refreshPreview()
        }
        choiceBindings.add(Triple(radioGroup, prefKey, default))
        parent.addView(radioGroup)
    }

    /** Sau khi đặt lại mặc định: đồng bộ lại mọi công tắc/lựa chọn
     *  mà không kích hoạt listener ghi prefs/onChange. */
    private fun refreshAllBindings() {
        refreshingBindings = true
        try {
            for ((toggle, key, default) in switchBindings) {
                val value = prefs.getBoolean(key, default)
                if (toggle.isChecked != value) toggle.isChecked = value
            }
            for ((group, key, default) in choiceBindings) {
                val current = prefs.getString(key, default) ?: default
                for (i in 0 until group.childCount) {
                    val radio = group.getChildAt(i) as? RadioButton ?: continue
                    radio.isChecked = radio.tag == current
                }
            }
        } finally {
            refreshingBindings = false
        }
    }

    // ================= Xem trước bàn phím =================

    /**
     * Preview dựng từ đúng Snapshot + Palette của IME nên đổi theme/
     * chiều cao/cỡ chữ/hàng số/phím sticker thấy ngay và khớp bàn phím
     * thật (chiều cao phím thu nhỏ theo tỉ lệ để vừa thẻ).
     */
    private fun refreshPreview() {
        val container = findViewById<LinearLayout>(R.id.preview_container)
            ?: return
        val snap = KeyboardSettings.load(prefs)
        container.removeAllViews()
        container.setPadding(0, 0, 0, 0)
        // Xem trước bằng đúng KeyboardCanvasView của IME (v2.6):
        // theme/chiều cao/cỡ chữ/hàng số/phím sticker khớp bàn phím
        // thật từng pixel, không còn bản vẽ tay lệch giao diện.
        container.addView(KeyboardCanvasView(this).apply {
            interactive = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            applyStyle(snap)
            setStripMode(KeyboardCanvasView.StripMode.TOOLBAR)
        })
    }

    // ================= Trạng thái =================

    private fun refreshStatus() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE)
            as InputMethodManager
        val myId = "$packageName/.StickerKeyboardService"
        val enabled = imm.enabledInputMethodList.any { it.id == myId }
        val current = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD,
        )
        setPill(statusEnabled, enabled, R.string.setup_enabled,
            R.string.setup_not_enabled)
        setPill(statusSelected, current == myId, R.string.setup_selected,
            R.string.setup_not_selected)
    }

    private fun setPill(view: TextView, on: Boolean, onRes: Int, offRes: Int) {
        view.setText(if (on) onRes else offRes)
        view.setBackgroundResource(
            if (on) R.drawable.status_pill_on else R.drawable.status_pill_off,
        )
        view.setTextColor(
            ContextCompat.getColor(
                this,
                if (on) android.R.color.white else R.color.tab_text,
            ),
        )
    }

    private fun refreshLearnedCount() {
        val raw = prefs.getString(KeyboardSettings.KEY_LEARNED_WORDS, "") ?: ""
        val count = if (raw.isEmpty()) 0 else raw.split("\n").count {
            it.isNotBlank()
        }
        learnedCount.text = if (count == 0) {
            getString(R.string.settings_learned_none)
        } else {
            getString(R.string.settings_learned_count, count)
        }
        findViewById<Button>(R.id.btn_clear_learned).isEnabled = count > 0
    }

    /** Xóa lịch sử bảng tạm gồm cả ảnh: siêu dữ liệu + file ảnh
     *  trong filesDir/clipboard-images (đồng bộ panel IME).
     *  [clearAll] true = nút Xóa tất cả (thế hệ xóa: ảnh async
     *  không ghi lại kể cả bật/tắt sau đó); false = tắt lịch sử
     *  (thế hệ tắt riêng, R3: còn tắt không ghi, bật lại nhanh
     *  clip hiện tại vẫn nạp). */
    private fun clearClipboardAll(clearAll: Boolean) {
        ClipboardStore.clear(prefs)
        // Hash lastSeen/suppressed giữ nguyên: không hồi sinh
        // mục đã xóa, không nạp clip bị chặn riêng tư.
        val generationKey = if (clearAll) {
            KeyboardSettings.KEY_CLIPBOARD_GENERATION
        } else {
            KeyboardSettings.KEY_CLIPBOARD_DISABLE_GENERATION
        }
        prefs.edit()
            .remove(KeyboardSettings.KEY_CLIPBOARD_IMAGE_HISTORY)
            .putLong(
                generationKey,
                prefs.getLong(generationKey, 0L) + 1,
            )
            .commit()
        File(filesDir, "clipboard-images").listFiles()
            ?.forEach { it.delete() }
    }

    private fun refreshClipboardCount() {
        val now = System.currentTimeMillis()
        val imageCount = ClipboardImageHistory.deserialize(
            prefs.getString(
                KeyboardSettings.KEY_CLIPBOARD_IMAGE_HISTORY, null,
            ),
        ).entries(now).size
        val count = ClipboardStore.count(prefs, now) + imageCount
        clipboardCount.text = if (count == 0) {
            getString(R.string.settings_clipboard_none)
        } else {
            getString(R.string.settings_clipboard_count, count)
        }
        findViewById<Button>(R.id.btn_clear_clipboard).isEnabled =
            count > 0
    }

    private fun refreshKlipyStatus() {
        val hasKey = !prefs.getString(
            KeyboardSettings.KEY_KLIPY_API_KEY, "",
        ).isNullOrBlank()
        setPill(
            klipyKeyStatus, hasKey,
            R.string.klipy_key_status_saved, R.string.klipy_key_status_none,
        )
        deleteKeyBtn.isEnabled = hasKey
    }

    private fun stickerCacheBytes(): Long =
        KeyboardSettings.STICKER_CACHE_DIRS.sumOf { name ->
            dirBytes(File(cacheDir, name))
        }

    private fun dirBytes(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf { dirBytes(it) } ?: 0L
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes <= 0L -> "0 KB"
        bytes < 1024L * 1024 -> "${(bytes + 1023) / 1024} KB"
        else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
    }

    private fun refreshCacheSize() {
        // Quét đệ quy dung lượng cache ở luồng nền: bản cũ quét trên
        // main thread mỗi onResume (audit v2.5).
        Thread {
            val bytes = stickerCacheBytes()
            runOnUiThread {
                cacheSize.text = getString(
                    R.string.settings_cache_size, formatBytes(bytes),
                )
                clearCacheBtn.isEnabled = bytes > 0
            }
        }.start()
    }

    /**
     * Xóa cache sticker thật: KLIPY đã tải + bản đổi định dạng
     * (webp/square/png) + thumbnail Glide. Không đụng sticker có sẵn,
     * sticker tự tạo (filesDir) hay key.
     */
    private fun clearStickerCache() {
        clearCacheBtn.isEnabled = false
        Thread {
            try {
                Glide.get(applicationContext).clearDiskCache()
            } catch (e: Exception) {
                // Glide cache xóa tay ở dưới vẫn chạy.
            }
            for (name in KeyboardSettings.STICKER_CACHE_DIRS) {
                File(cacheDir, name).deleteRecursively()
            }
            runOnUiThread {
                // Xóa cả thumbnail Glide trong bộ nhớ (bắt buộc main
                // thread) để panel không còn hiện ảnh cache cũ sau khi
                // cache đĩa đã về 0.
                try {
                    Glide.get(this@MainActivity).clearMemory()
                } catch (e: Exception) {
                    // Không chặn báo hoàn thành nếu Glide chưa khởi tạo.
                }
                refreshCacheSize()
                Toast.makeText(
                    this, R.string.settings_cache_cleared, Toast.LENGTH_SHORT,
                ).show()
            }
        }.start()
    }
}
