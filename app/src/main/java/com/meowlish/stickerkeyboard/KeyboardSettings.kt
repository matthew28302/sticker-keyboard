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
    // Clipboard ảnh (v2.9 hoàn thiện): siêu dữ liệu ảnh đã copy;
    // file ảnh thật ở filesDir/clipboard-images. Dữ liệu như
    // KEY_CLIPBOARD_HISTORY: không reset cùng settings.
    const val KEY_CLIPBOARD_IMAGE_HISTORY = "clipboard_image_history"

    // Dịch tại bàn phím (ML Kit on-device, không key): ngôn ngữ
    // đích gần nhất user chọn (mã ML Kit, vd "en").
    const val KEY_TRANSLATE_TARGET = "translate_target"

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

    // Biểu cảm gần đây (v2.8, dữ liệu như clipboard history)
    const val KEY_EMOJI_RECENT = "emoji_recent"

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
        // v2.6 hệ Gboard: vạch ngăn gợi ý, nhãn phụ, bóng phím 1px.
        val divider: Int,
        val hintText: Int,
        val keyShadow: Int,
    )

    fun paletteFor(theme: ThemeId): Palette = when (theme) {
        // Sáng kiểu Gboard (v2.6): nền xám-xanh, phím trắng, chức năng
        // tông xám, không hộp hồng/kem của v2.5 bị chê xấu.
        ThemeId.CREAM -> Palette(
            keyboardBg = Color.parseColor("#EEF0F4"),
            keyBg = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#D3DAE6"),
            keyText = Color.parseColor("#202124"),
            keyStroke = Color.parseColor("#D8DEE8"),
            funcBg = Color.parseColor("#DDE3EC"),
            funcPressed = Color.parseColor("#C4CFDE"),
            funcText = Color.parseColor("#3C4043"),
            accent = Color.parseColor("#0F766E"),
            accentPressed = Color.parseColor("#0B5E57"),
            onAccent = Color.WHITE,
            panelBg = Color.parseColor("#EEF0F4"),
            mutedText = Color.parseColor("#5F6368"),
            divider = Color.parseColor("#C9D2DE"),
            hintText = Color.parseColor("#66707E"),
            keyShadow = Color.parseColor("#1F000000"),
        )
        ThemeId.TEAL -> Palette(
            keyboardBg = Color.parseColor("#E3EFEC"),
            keyBg = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#BFE0D8"),
            keyText = Color.parseColor("#123B37"),
            keyStroke = Color.parseColor("#C4DDD8"),
            funcBg = Color.parseColor("#CBE3DE"),
            funcPressed = Color.parseColor("#A9CFC7"),
            funcText = Color.parseColor("#2C4F4A"),
            accent = Color.parseColor("#0F766E"),
            accentPressed = Color.parseColor("#0B5E57"),
            onAccent = Color.WHITE,
            panelBg = Color.parseColor("#E3EFEC"),
            mutedText = Color.parseColor("#4E6E6A"),
            divider = Color.parseColor("#B9D4CE"),
            hintText = Color.parseColor("#557A74"),
            keyShadow = Color.parseColor("#1F000000"),
        )
        ThemeId.PINK -> Palette(
            keyboardBg = Color.parseColor("#F7E8EE"),
            keyBg = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#F3CBD8"),
            keyText = Color.parseColor("#4A2432"),
            keyStroke = Color.parseColor("#EAD3DC"),
            funcBg = Color.parseColor("#EFD3DE"),
            funcPressed = Color.parseColor("#E2B4C6"),
            funcText = Color.parseColor("#5C3546"),
            // Accent đậm hơn (audit cuối v2.9): #D6336C trên nền
            // panel Hồng tương phản 3,90 -> #C2255C đạt 4,78,
            // chữ trắng trên accent 5,66.
            accent = Color.parseColor("#C2255C"),
            accentPressed = Color.parseColor("#A61E4D"),
            onAccent = Color.WHITE,
            panelBg = Color.parseColor("#F7E8EE"),
            mutedText = Color.parseColor("#7A5563"),
            divider = Color.parseColor("#E3C3D0"),
            hintText = Color.parseColor("#8A6272"),
            keyShadow = Color.parseColor("#1F000000"),
        )
        ThemeId.DARK -> Palette(
            keyboardBg = Color.parseColor("#202124"),
            keyBg = Color.parseColor("#303134"),
            keyPressed = Color.parseColor("#4A4D52"),
            keyText = Color.parseColor("#E8EAED"),
            keyStroke = Color.parseColor("#3C4043"),
            funcBg = Color.parseColor("#3C4043"),
            funcPressed = Color.parseColor("#55595F"),
            funcText = Color.parseColor("#DADCE0"),
            accent = Color.parseColor("#14B8A6"),
            accentPressed = Color.parseColor("#0F766E"),
            onAccent = Color.parseColor("#06231F"),
            panelBg = Color.parseColor("#202124"),
            mutedText = Color.parseColor("#9AA0A6"),
            divider = Color.parseColor("#3C4043"),
            hintText = Color.parseColor("#9AA0A6"),
            keyShadow = Color.parseColor("#00000000"),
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
