package com.meowlish.stickerkeyboard

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.bumptech.glide.Glide
import com.meowlish.stickerkeyboard.clipboard.ClipboardStore
import com.meowlish.stickerkeyboard.stickers.StickerMakerActivity
import java.io.File

/**
 * Màn hình chính + Settings đầy đủ theo nhóm (như Gboard
 * Preferences/Theme và Laban Kiểu gõ/Chủ đề/Hiệu ứng):
 * Bắt đầu, Giao diện (+xem trước), Gõ tiếng Việt, Gợi ý/học từ,
 * Bàn phím, Sticker/KLIPY, Hướng dẫn/giới thiệu.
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

    private lateinit var statusEnabled: TextView
    private lateinit var statusSelected: TextView
    private lateinit var learnedCount: TextView
    private lateinit var clipboardCount: TextView
    private lateinit var klipyKeyStatus: TextView
    private lateinit var cacheSize: TextView
    private lateinit var clearCacheBtn: Button
    private lateinit var deleteKeyBtn: Button
    private lateinit var keyInput: EditText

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
        buildGuideGroup()
        refreshPreview()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        refreshLearnedCount()
        refreshClipboardCount()
        refreshKlipyStatus()
        refreshCacheSize()
    }

    // ================= Dựng nhóm Settings =================

    private fun buildAppearanceGroup() {
        val group = findViewById<LinearLayout>(R.id.group_appearance)
        addChoiceGroup(
            group, R.string.settings_theme,
            listOf(
                KeyboardSettings.ThemeId.CREAM.storage to
                    R.string.settings_theme_cream,
                KeyboardSettings.ThemeId.TEAL.storage to
                    R.string.settings_theme_teal,
                KeyboardSettings.ThemeId.PINK.storage to
                    R.string.settings_theme_pink,
                KeyboardSettings.ThemeId.DARK.storage to
                    R.string.settings_theme_dark,
            ),
            KeyboardSettings.KEY_THEME,
            KeyboardSettings.ThemeId.CREAM.storage,
        )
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
                    ClipboardStore.clear(prefs)
                    refreshClipboardCount()
                }
            },
        )
        findViewById<Button>(R.id.btn_clear_clipboard)
            .setOnClickListener {
                ClipboardStore.clear(prefs)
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
        val pal = snap.palette
        container.removeAllViews()
        container.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(14).toFloat()
            setColor(pal.keyboardBg)
        }
        container.setPadding(dp(6), dp(6), dp(6), dp(6))

        val keyH = dp((snap.keyboardHeight.keyHeightDp * 0.62f).toInt())
        val rows = mutableListOf<List<String>>()
        if (snap.numberRow) {
            rows.add(listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"))
        }
        rows.add(listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"))
        rows.add(listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"))
        rows.add(listOf("⇧", "z", "x", "c", "v", "b", "n", "m", "⌫"))
        val bottom = mutableListOf("?123", ",")
        if (snap.showStickerKey) bottom.add("🐱")
        bottom.add("📋")
        bottom.addAll(listOf(" ", ".", "⏎"))
        rows.add(bottom)

        for (row in rows) {
            val rowView = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            }
            for (key in row) {
                val isEnter = key == "⏎"
                val isFunc = key in setOf("⇧", "⌫", "?123", "🐱", "📋")
                val weight = when (key) {
                    " " -> 2.8f
                    "⇧", "⌫", "?123", "⏎" -> 1.5f
                    "🐱", "📋" -> 1.1f
                    else -> 1f
                }
                rowView.addView(TextView(this).apply {
                    text = key
                    gravity = Gravity.CENTER
                    textSize = snap.keyFontSize.keySp * 0.8f
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(8).toFloat()
                        setColor(
                            when {
                                isEnter -> pal.accent
                                isFunc -> pal.funcBg
                                else -> pal.keyBg
                            },
                        )
                        if (!isEnter) setStroke(dp(1), pal.keyStroke)
                    }
                    setTextColor(
                        when {
                            isEnter -> pal.onAccent
                            isFunc -> pal.funcText
                            else -> pal.keyText
                        },
                    )
                    layoutParams = LinearLayout.LayoutParams(0, keyH, weight)
                        .apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
                })
            }
            container.addView(rowView)
        }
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

    private fun refreshClipboardCount() {
        val count = ClipboardStore.count(
            prefs, System.currentTimeMillis(),
        )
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
