package com.meowlish.stickerkeyboard

import android.content.SharedPreferences
import android.graphics.Color

/**
 * Nguồn sự thật duy nhất cho Settings (v2.3).
 *
 * MainActivity ghi, StickerKeyboardService đọc qua [load] mỗi lần bàn
 * phím hiện (onStartInputView/onWindowShown) nên đổi cài đặt trong app
 * rồi mở lại bàn phím là áp dụng ngay, không cần khởi động lại máy/app.
 * Mọi mục trong UI đều có đường áp dụng thật trong IME; mục chưa làm
 * tử tế được (VNI, emoji panel…) không xuất hiện trong UI.
 *
 * Khóa cũ giữ nguyên tên để không mất cài đặt của bản trước:
 * haptic / auto_capitalize / double_space_period / learned_words /
 * klipy_api_key.
 */
object KeyboardSettings {

    const val PREFS_NAME = "meowlish_keyboard"

    // Gõ tiếng Việt
    const val KEY_AUTO_CAPITALIZE = "auto_capitalize"
    const val KEY_DOUBLE_SPACE_PERIOD = "double_space_period"
    const val KEY_SPACE_AFTER_PUNCTUATION = "space_after_punctuation"

    // Gợi ý / học từ
    const val KEY_SHOW_SUGGESTIONS = "show_suggestions"
    const val KEY_LEARN_WORDS = "learn_words"
    const val KEY_LEARNED_WORDS = "learned_words"

    // Clipboard (v2.5): lịch sử copy kiểu Gboard. KEY_CLIPBOARD_HISTORY
    // là dữ liệu (không reset cùng settings, xóa bằng nút riêng);
    // KEY_CLIPBOARD_ENABLED là công tắc, tắt thì xóa lịch sử luôn.
    const val KEY_CLIPBOARD_ENABLED = "clipboard_enabled"
    const val KEY_CLIPBOARD_HISTORY = "clipboard_history"

    // Bàn phím
    const val KEY_NUMBER_ROW = "number_row"
    const val KEY_HAPTIC = "haptic"
    const val KEY_KEY_SOUND = "key_sound"
    const val KEY_KEY_PREVIEW = "key_preview_popup"
    const val KEY_LONG_PRESS_ALTERNATES = "long_press_alternates"
    const val KEY_SPACE_SWIPE_CURSOR = "space_swipe_cursor"
    const val KEY_DELETE_SWIPE_WORD = "delete_swipe_word"
    const val KEY_SHOW_STICKER_KEY = "show_sticker_key"
    const val KEY_KEYBOARD_HEIGHT = "keyboard_height"

    // Giao diện
    const val KEY_THEME = "keyboard_theme"
    const val KEY_KEY_FONT_SIZE = "key_font_size"

    // Sticker / KLIPY
    const val KEY_KLIPY_API_KEY = "klipy_api_key"

    /** Mọi khóa Settings được phép xóa khi "Đặt lại mặc định".
     *  KHÔNG gồm KLIPY key và từ đã học (xóa riêng, có nút riêng). */
    val RESETTABLE_KEYS: List<String> = listOf(
        KEY_AUTO_CAPITALIZE, KEY_DOUBLE_SPACE_PERIOD,
        KEY_SPACE_AFTER_PUNCTUATION, KEY_SHOW_SUGGESTIONS, KEY_LEARN_WORDS,
        KEY_NUMBER_ROW, KEY_HAPTIC, KEY_KEY_SOUND, KEY_KEY_PREVIEW,
        KEY_LONG_PRESS_ALTERNATES, KEY_SPACE_SWIPE_CURSOR,
        KEY_DELETE_SWIPE_WORD, KEY_SHOW_STICKER_KEY, KEY_KEYBOARD_HEIGHT,
        KEY_THEME, KEY_KEY_FONT_SIZE, KEY_CLIPBOARD_ENABLED,
    )

    /** Thư mục cache sticker thật trong cacheDir (xóa được ở Settings).
     *  Không gồm filesDir (sticker có sẵn + sticker tự tạo giữ nguyên). */
    val STICKER_CACHE_DIRS: List<String> = listOf(
        "klipy", "webp", "square", "png", "resized",
        "image_manager_disk_cache",
    )

    enum class ThemeId(val storage: String) {
        CREAM("cream"), TEAL("teal"), PINK("pink"), DARK("dark");

        companion object {
            fun fromStorage(value: String?): ThemeId =
                entries.firstOrNull { it.storage == value } ?: CREAM
        }
    }

    enum class KeyboardHeight(val storage: String, val keyHeightDp: Int) {
        LOW("low", 48), MEDIUM("medium", 56),
        HIGH("high", 64), EXTRA_HIGH("extra_high", 72);

        companion object {
            fun fromStorage(value: String?): KeyboardHeight =
                entries.firstOrNull { it.storage == value } ?: MEDIUM
        }
    }

    enum class KeyFontSize(
        val storage: String,
        val keySp: Float,
        val suggestionSp: Float,
        val previewSp: Float,
        val enterLabelSp: Float,
    ) {
        SMALL("small", 17f, 14f, 26f, 12f),
        MEDIUM("medium", 20f, 16f, 30f, 14f),
        LARGE("large", 23f, 18f, 34f, 16f);

        companion object {
            fun fromStorage(value: String?): KeyFontSize =
                entries.firstOrNull { it.storage == value } ?: MEDIUM
        }
    }

    /** Bảng màu 1 theme, dùng chung cho IME và preview trong app. */
    data class Palette(
        val keyboardBg: Int,
        val keyBg: Int,
        val keyPressed: Int,
        val keyText: Int,
        val keyStroke: Int,
        val funcBg: Int,
        val funcPressed: Int,
        val funcText: Int,
        val accent: Int,
        val accentPressed: Int,
        val onAccent: Int,
        val panelBg: Int,
        val mutedText: Int,
    )

    fun paletteFor(theme: ThemeId): Palette = when (theme) {
        // Kem đào: đúng màu mặc định từ v1.1 tới v2.2.
        ThemeId.CREAM -> Palette(
            keyboardBg = Color.parseColor("#FFF1E6"),
            keyBg = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#FFE3C2"),
            keyText = Color.parseColor("#33302E"),
            keyStroke = Color.parseColor("#EADFD3"),
            funcBg = Color.parseColor("#FDECEB"),
            funcPressed = Color.parseColor("#FADCDC"),
            funcText = Color.parseColor("#33302E"),
            accent = Color.parseColor("#0F766E"),
            accentPressed = Color.parseColor("#0B5E57"),
            onAccent = Color.WHITE,
            panelBg = Color.parseColor("#FFF6EE"),
            mutedText = Color.parseColor("#6B6560"),
        )
        ThemeId.TEAL -> Palette(
            keyboardBg = Color.parseColor("#E0F2F1"),
            keyBg = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#B2DFDB"),
            keyText = Color.parseColor("#123B37"),
            keyStroke = Color.parseColor("#BFE3DE"),
            funcBg = Color.parseColor("#CCECE8"),
            funcPressed = Color.parseColor("#A7D8D2"),
            funcText = Color.parseColor("#123B37"),
            accent = Color.parseColor("#0F766E"),
            accentPressed = Color.parseColor("#0B5E57"),
            onAccent = Color.WHITE,
            panelBg = Color.parseColor("#EAF6F4"),
            mutedText = Color.parseColor("#4E6E6A"),
        )
        ThemeId.PINK -> Palette(
            keyboardBg = Color.parseColor("#FDE8EF"),
            keyBg = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#FBCFE0"),
            keyText = Color.parseColor("#4A2432"),
            keyStroke = Color.parseColor("#F3CBD8"),
            funcBg = Color.parseColor("#FADCE7"),
            funcPressed = Color.parseColor("#F5BCD2"),
            funcText = Color.parseColor("#4A2432"),
            accent = Color.parseColor("#D6336C"),
            accentPressed = Color.parseColor("#B02557"),
            onAccent = Color.WHITE,
            panelBg = Color.parseColor("#FFF0F5"),
            mutedText = Color.parseColor("#7A5563"),
        )
        ThemeId.DARK -> Palette(
            keyboardBg = Color.parseColor("#1C1B1A"),
            keyBg = Color.parseColor("#2E2C2A"),
            keyPressed = Color.parseColor("#45413D"),
            keyText = Color.parseColor("#F5F0EA"),
            keyStroke = Color.parseColor("#3D3A37"),
            funcBg = Color.parseColor("#3A3532"),
            funcPressed = Color.parseColor("#4E4843"),
            funcText = Color.parseColor("#F5F0EA"),
            accent = Color.parseColor("#14B8A6"),
            accentPressed = Color.parseColor("#0F766E"),
            onAccent = Color.parseColor("#06231F"),
            panelBg = Color.parseColor("#242221"),
            mutedText = Color.parseColor("#B8AEA4"),
        )
    }

    data class Snapshot(
        val autoCapitalize: Boolean = true,
        val doubleSpacePeriod: Boolean = true,
        val spaceAfterPunctuation: Boolean = false,
        val showSuggestions: Boolean = true,
        val learnWords: Boolean = true,
        val numberRow: Boolean = false,
        val haptic: Boolean = true,
        val keySound: Boolean = false,
        val keyPreview: Boolean = true,
        val longPressAlternates: Boolean = true,
        val spaceSwipeCursor: Boolean = true,
        val deleteSwipeWord: Boolean = true,
        val showStickerKey: Boolean = true,
        val clipboardEnabled: Boolean = true,
        val keyboardHeight: KeyboardHeight = KeyboardHeight.MEDIUM,
        val theme: ThemeId = ThemeId.CREAM,
        val keyFontSize: KeyFontSize = KeyFontSize.MEDIUM,
    ) {
        // Cache palette trong snapshot (v2.5): trước đây mỗi lần đọc
        // settings.palette là paletteFor() chạy lại 13 lần
        // Color.parseColor(String) — mà palette bị đọc ở refresh nhãn
        // Shift, tô sáng popup ký tự phụ (mỗi MOVE), preview phím...
        // Nay parse đúng 1 lần cho mỗi snapshot.
        val palette: Palette by lazy { paletteFor(theme) }
    }

    fun load(prefs: SharedPreferences): Snapshot = Snapshot(
        autoCapitalize = prefs.getBoolean(KEY_AUTO_CAPITALIZE, true),
        doubleSpacePeriod = prefs.getBoolean(KEY_DOUBLE_SPACE_PERIOD, true),
        spaceAfterPunctuation =
            prefs.getBoolean(KEY_SPACE_AFTER_PUNCTUATION, false),
        showSuggestions = prefs.getBoolean(KEY_SHOW_SUGGESTIONS, true),
        learnWords = prefs.getBoolean(KEY_LEARN_WORDS, true),
        numberRow = prefs.getBoolean(KEY_NUMBER_ROW, false),
        haptic = prefs.getBoolean(KEY_HAPTIC, true),
        keySound = prefs.getBoolean(KEY_KEY_SOUND, false),
        keyPreview = prefs.getBoolean(KEY_KEY_PREVIEW, true),
        longPressAlternates =
            prefs.getBoolean(KEY_LONG_PRESS_ALTERNATES, true),
        spaceSwipeCursor = prefs.getBoolean(KEY_SPACE_SWIPE_CURSOR, true),
        deleteSwipeWord = prefs.getBoolean(KEY_DELETE_SWIPE_WORD, true),
        showStickerKey = prefs.getBoolean(KEY_SHOW_STICKER_KEY, true),
        clipboardEnabled = prefs.getBoolean(KEY_CLIPBOARD_ENABLED, true),
        keyboardHeight = KeyboardHeight.fromStorage(
            prefs.getString(KEY_KEYBOARD_HEIGHT, null),
        ),
        theme = ThemeId.fromStorage(prefs.getString(KEY_THEME, null)),
        keyFontSize = KeyFontSize.fromStorage(
            prefs.getString(KEY_KEY_FONT_SIZE, null),
        ),
    )

    enum class KlipyKeyCheck { EMPTY, TOO_SHORT, HAS_WHITESPACE, OK }

    /** Validate key trước khi lưu: rỗng/ngắn/có khoảng trắng thì không lưu. */
    fun checkKlipyKey(raw: String): KlipyKeyCheck {
        val key = raw.trim()
        return when {
            key.isEmpty() -> KlipyKeyCheck.EMPTY
            key.any { it.isWhitespace() } -> KlipyKeyCheck.HAS_WHITESPACE
            key.length < 8 -> KlipyKeyCheck.TOO_SHORT
            else -> KlipyKeyCheck.OK
        }
    }
}
