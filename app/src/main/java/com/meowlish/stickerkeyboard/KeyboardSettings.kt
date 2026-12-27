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
    // Trạng thái đồng bộ clipboard v3.3 (audit B1/B2): chỉ lưu
    // HASH của clip đã thấy/bị chặn riêng tư + cờ pending +
    // thế hệ xóa, không lưu nội dung. Sống qua restart service/
    // đổi bàn phím: mục đã xóa/hết hạn không hồi sinh, clip copy
    // trong field mật khẩu không bị passive nạp sau restart.
    const val KEY_CLIPBOARD_LAST_SEEN_HASH =
        "clipboard_last_seen_hash"
    const val KEY_CLIPBOARD_SUPPRESSED_HASH =
        "clipboard_suppressed_hash"
    const val KEY_CLIPBOARD_PENDING_REFRESH =
        "clipboard_pending_refresh"
    const val KEY_CLIPBOARD_PENDING_BLOCKED =
        "clipboard_pending_blocked"
    // Mốc thời gian sự kiện pending (re-audit R2): pending chỉ
    // sống trong cửa sổ retry ngắn, quá hạn tự hết hiệu lực để
    // không khóa clip thường copy lúc đổi bàn phím / không hồi
    // sinh mục đã xóa. Chỉ lưu mốc thời gian, không nội dung.
    const val KEY_CLIPBOARD_PENDING_SINCE_MS =
        "clipboard_pending_since_ms"
    // Thế hệ Xóa tất cả: ảnh async bắt đầu trước lần xóa không
    // được ghi lại sau xóa (audit B4). Tách khỏi thế hệ tắt
    // lịch sử dưới đây (re-audit R3): tắt rồi bật lại nhanh thì
    // clip hiện tại được nạp lại như chủ đích bật lại, còn Xóa
    // tất cả thì không hồi sinh.
    const val KEY_CLIPBOARD_GENERATION = "clipboard_generation"
    const val KEY_CLIPBOARD_DISABLE_GENERATION =
        "clipboard_disable_generation"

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
    // v3.0: kiểu phím (bo góc/vuông/tròn/phẳng) + màu nhấn tùy chọn
    // độc lập với chủ đề ("theme" = theo chủ đề).
    const val KEY_KEY_STYLE = "key_style"
    const val KEY_ACCENT_COLOR = "accent_color"

    // Biểu cảm gần đây (v2.8, dữ liệu như clipboard history)
    const val KEY_EMOJI_RECENT = "emoji_recent"

    // Sticker / KLIPY
    const val KEY_KLIPY_API_KEY = "klipy_api_key"

    // Ghim bộ/nhóm sticker lên đầu hàng chip (v4.1): danh sách
    // id bộ ghim, mới nhất trước, mã hóa bởi PinnedStickerGroups.
    // Tab Sticker lưu id bộ đóng gói / "pack:<id>" bộ tải thêm,
    // tab Của tôi lưu "mine" / id nhóm nhập. Là dữ liệu của user
    // như emoji gần đây: không nằm trong RESETTABLE_KEYS, đặt lại
    // mặc định không làm mất ghim.
    const val KEY_PINNED_STICKER_GROUPS = "pinned_sticker_groups"
    const val KEY_PINNED_MINE_GROUPS = "pinned_mine_groups"

    // Nhóm cha/bộ sticker đang chọn (v4.4): nhớ qua đóng/mở
    // panel và khởi động lại, mở panel là sticker thường dùng
    // hiện ngay (<=1 chạm). Dữ liệu user, không reset cùng
    // Settings như ghim.
    const val KEY_STICKER_PARENT = "sticker_parent_v44"
    const val KEY_STICKER_PACK = "sticker_pack_v44"

    // Lựa chọn riêng từng tab (vòng tester v4.5): tab Sticker
    // nhớ nhóm cha + bộ của nó, tab Của tôi nhớ bộ import của
    // nó — chuyển tab/restart không mất lựa chọn tab kia.
    // Khóa cũ v44 giữ làm dự phòng đọc lần đầu + ghi kèm cho
    // rollback. Dữ liệu user, không reset cùng Settings.
    const val KEY_STICKER_PARENT_BUNDLED =
        "sticker_parent_bundled_v45"
    const val KEY_STICKER_PACK_BUNDLED =
        "sticker_pack_bundled_v45"
    const val KEY_STICKER_PACK_MINE = "sticker_pack_mine_v45"

    // Sticker dùng gần đây (v4.5): danh sách đường dẫn file
    // vừa gửi, mới nhất trước, mã hóa bởi RecentStickers.
    // Dữ liệu user như ghim/emoji gần đây: không reset cùng
    // Settings, nhớ qua khởi động lại/cập nhật app.
    const val KEY_STICKER_RECENT = "sticker_recent_v45"

    /** Mọi khóa Settings được phép xóa khi "Đặt lại mặc định".
     *  KHÔNG gồm KLIPY key và từ đã học (xóa riêng, có nút riêng). */
    val RESETTABLE_KEYS: List<String> = listOf(
        KEY_AUTO_CAPITALIZE, KEY_DOUBLE_SPACE_PERIOD,
        KEY_SPACE_AFTER_PUNCTUATION, KEY_SHOW_SUGGESTIONS, KEY_LEARN_WORDS,
        KEY_NUMBER_ROW, KEY_HAPTIC, KEY_KEY_SOUND, KEY_KEY_PREVIEW,
        KEY_LONG_PRESS_ALTERNATES, KEY_SPACE_SWIPE_CURSOR,
        KEY_DELETE_SWIPE_WORD, KEY_SHOW_STICKER_KEY, KEY_KEYBOARD_HEIGHT,
        KEY_THEME, KEY_KEY_FONT_SIZE, KEY_KEY_STYLE, KEY_ACCENT_COLOR,
        KEY_CLIPBOARD_ENABLED,
    )

    /** Thư mục cache sticker thật trong cacheDir (xóa được ở Settings).
     *  Không gồm filesDir (sticker có sẵn + sticker tự tạo giữ nguyên). */
    val STICKER_CACHE_DIRS: List<String> = listOf(
        "klipy", "webp", "square", "png", "resized", "gif-compact",
        "image_manager_disk_cache",
    )

    enum class ThemeId(val storage: String) {
        CREAM("cream"), TEAL("teal"), PINK("pink"), OCEAN("ocean"),
        SKY("sky"), LAVENDER("lavender"), MINT("mint"), MATCHA("matcha"),
        PEACH("peach"), LEMON("lemon"), SUNSET("sunset"), DARK("dark"),
        MIDNIGHT("midnight"), FOREST("forest"), PLUM("plum"),
        AMOLED("amoled");

        companion object {
            fun fromStorage(value: String?): ThemeId =
                entries.firstOrNull { it.storage == value } ?: CREAM
        }
    }

    /** Kiểu phím v3.0: bán kính bo góc + bóng/viền. FLAT bỏ bóng
     *  và viền, phím phẳng kiểu Gboard borderless. */
    enum class KeyStyle(
        val storage: String,
        val cornerDp: Float,
        val flat: Boolean,
    ) {
        ROUNDED("rounded", 10f, false),
        SQUARE("square", 2f, false),
        PILL("pill", 18f, false),
        FLAT("flat", 10f, true);

        companion object {
            fun fromStorage(value: String?): KeyStyle =
                entries.firstOrNull { it.storage == value } ?: ROUNDED
        }
    }

    /** Màu nhấn tùy chọn v3.0 (phím Enter/Shift/tab chọn). THEME =
     *  theo chủ đề. Màu chữ trên accent tự chọn trắng/đen theo
     *  tương phản, mọi màu ở đây đạt >=4,5 với một trong hai. */
    enum class AccentColor(val storage: String, val hex: String?) {
        THEME("theme", null),
        TEAL("teal", "#0F766E"),
        BLUE("blue", "#0F61B3"),
        PURPLE("purple", "#6837BE"),
        PINK("pink", "#C2255C"),
        RED("red", "#C83019"),
        ORANGE("orange", "#C14315"),
        GREEN("green", "#4A7E25"),
        BROWN("brown", "#8D5524"),
        BLACK("black", "#202124");

        companion object {
            fun fromStorage(value: String?): AccentColor =
                entries.firstOrNull { it.storage == value } ?: THEME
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
        // v6.0 redesign mac dinh: kem am Meowlish (nen kem,
        // phim trang am, chuc nang nau nhat, accent teal),
        // thay xam-xanh Gboard v2.6 bi che chua dep. Tuong
        // phan: chu phim tren trang am >12, muted/hint tren
        // nen kem/trang >4,6, trang tren accent >5.
        ThemeId.CREAM -> Palette(
            keyboardBg = Color.parseColor("#F3EADF"),
            keyBg = Color.parseColor("#FFFCF7"),
            keyPressed = Color.parseColor("#E9DCC6"),
            keyText = Color.parseColor("#2B2118"),
            keyStroke = Color.parseColor("#E0D0B8"),
            funcBg = Color.parseColor("#E7D9C4"),
            funcPressed = Color.parseColor("#D8C3A3"),
            funcText = Color.parseColor("#4A3A2A"),
            accent = Color.parseColor("#0F766E"),
            accentPressed = Color.parseColor("#0B5E57"),
            onAccent = Color.WHITE,
            panelBg = Color.parseColor("#F3EADF"),
            mutedText = Color.parseColor("#66543F"),
            divider = Color.parseColor("#D9C6A8"),
            hintText = Color.parseColor("#75624A"),
            keyShadow = Color.parseColor("#26000000"),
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

        // v3.0: 12 chủ đề mới, mọi cặp chữ/nền đo tương phản
        // WCAG: chữ phím >=10, muted/hint >=4,6, onAccent >=4,5,
        // accent trên panel >=3,7 (script kiểm trong tests).
        ThemeId.OCEAN -> Palette(
            keyboardBg = Color.parseColor("#E1EBF4"),
            keyBg = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#BCD1E6"),
            keyText = Color.parseColor("#172430"),
            keyStroke = Color.parseColor("#C4D6E9"),
            funcBg = Color.parseColor("#CBDBEB"),
            funcPressed = Color.parseColor("#A6C2DD"),
            funcText = Color.parseColor("#2B3D50"),
            accent = Color.parseColor("#0F61B3"),
            accentPressed = Color.parseColor("#0C4F92"),
            onAccent = Color.WHITE,
            panelBg = Color.parseColor("#E1EBF4"),
            mutedText = Color.parseColor("#455C73"),
            divider = Color.parseColor("#AEC7E0"),
            hintText = Color.parseColor("#50667C"),
            keyShadow = Color.parseColor("#1F000000"),
        )
        ThemeId.SKY -> Palette(
            keyboardBg = Color.parseColor("#DFF0F6"),
            keyBg = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#B8DEEA"),
            keyText = Color.parseColor("#172A30"),
            keyStroke = Color.parseColor("#C0E1ED"),
            funcBg = Color.parseColor("#C8E5EF"),
            funcPressed = Color.parseColor("#A0D3E3"),
            funcText = Color.parseColor("#2B4650"),
            accent = Color.parseColor("#0977AE"),
            accentPressed = Color.parseColor("#07608D"),
            onAccent = Color.WHITE,
            panelBg = Color.parseColor("#DFF0F6"),
            mutedText = Color.parseColor("#456773"),
            divider = Color.parseColor("#A8D6E6"),
            hintText = Color.parseColor("#50717C"),
            keyShadow = Color.parseColor("#1F000000"),
        )
        ThemeId.LAVENDER -> Palette(
            keyboardBg = Color.parseColor("#E8E1F4"),
            keyBg = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#CCBCE6"),
            keyText = Color.parseColor("#201730"),
            keyStroke = Color.parseColor("#D1C4E9"),
            funcBg = Color.parseColor("#D7CBEB"),
            funcPressed = Color.parseColor("#BAA6DD"),
            funcText = Color.parseColor("#382B50"),
            accent = Color.parseColor("#6837BE"),
            accentPressed = Color.parseColor("#592FA2"),
            onAccent = Color.WHITE,
            panelBg = Color.parseColor("#E8E1F4"),
            mutedText = Color.parseColor("#564573"),
            divider = Color.parseColor("#C0AEE0"),
            hintText = Color.parseColor("#60507C"),
            keyShadow = Color.parseColor("#1F000000"),
        )
        ThemeId.MINT -> Palette(
            keyboardBg = Color.parseColor("#E2F3EB"),
            keyBg = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#BFE3D1"),
            keyText = Color.parseColor("#173024"),
            keyStroke = Color.parseColor("#C6E7D6"),
            funcBg = Color.parseColor("#CDEADB"),
            funcPressed = Color.parseColor("#A9DAC2"),
            funcText = Color.parseColor("#2B503D"),
            accent = Color.parseColor("#0B7350"),
            accentPressed = Color.parseColor("#095C40"),
            onAccent = Color.WHITE,
            panelBg = Color.parseColor("#E2F3EB"),
            mutedText = Color.parseColor("#45735C"),
            divider = Color.parseColor("#B0DDC7"),
            hintText = Color.parseColor("#507C66"),
            keyShadow = Color.parseColor("#1F000000"),
        )
        ThemeId.MATCHA -> Palette(
            keyboardBg = Color.parseColor("#E9F2E3"),
            keyBg = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#CEE1C1"),
            keyText = Color.parseColor("#223017"),
            keyStroke = Color.parseColor("#D4E4C8"),
            funcBg = Color.parseColor("#D9E8CF"),
            funcPressed = Color.parseColor("#BED7AC"),
            funcText = Color.parseColor("#3A502B"),
            accent = Color.parseColor("#4A7E25"),
            accentPressed = Color.parseColor("#3A631D"),
            onAccent = Color.WHITE,
            panelBg = Color.parseColor("#E9F2E3"),
            mutedText = Color.parseColor("#587345"),
            divider = Color.parseColor("#C4DBB3"),
            hintText = Color.parseColor("#627C50"),
            keyShadow = Color.parseColor("#1F000000"),
        )
        ThemeId.PEACH -> Palette(
            keyboardBg = Color.parseColor("#F8E7DD"),
            keyBg = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#EFC9B3"),
            keyText = Color.parseColor("#302017"),
            keyStroke = Color.parseColor("#F1CFBC"),
            funcBg = Color.parseColor("#F3D5C4"),
            funcPressed = Color.parseColor("#EAB79A"),
            funcText = Color.parseColor("#50382B"),
            accent = Color.parseColor("#C14315"),
            accentPressed = Color.parseColor("#A13812"),
            onAccent = Color.WHITE,
            panelBg = Color.parseColor("#F8E7DD"),
            mutedText = Color.parseColor("#735645"),
            divider = Color.parseColor("#EBBDA2"),
            hintText = Color.parseColor("#7C6050"),
            keyShadow = Color.parseColor("#1F000000"),
        )
        ThemeId.LEMON -> Palette(
            keyboardBg = Color.parseColor("#F9F3DC"),
            keyBg = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#F1E4B1"),
            keyText = Color.parseColor("#302B17"),
            keyStroke = Color.parseColor("#F3E7BA"),
            funcBg = Color.parseColor("#F4EAC2"),
            funcPressed = Color.parseColor("#EDDC97"),
            funcText = Color.parseColor("#50482B"),
            accent = Color.parseColor("#A56609"),
            accentPressed = Color.parseColor("#835107"),
            onAccent = Color.WHITE,
            panelBg = Color.parseColor("#F9F3DC"),
            mutedText = Color.parseColor("#736A45"),
            divider = Color.parseColor("#EEDEA0"),
            hintText = Color.parseColor("#7C7350"),
            keyShadow = Color.parseColor("#1F000000"),
        )
        ThemeId.SUNSET -> Palette(
            keyboardBg = Color.parseColor("#F7E4DE"),
            keyBg = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#EDC2B6"),
            keyText = Color.parseColor("#301D17"),
            keyStroke = Color.parseColor("#EFC9BE"),
            funcBg = Color.parseColor("#F1D0C6"),
            funcPressed = Color.parseColor("#E7AE9D"),
            funcText = Color.parseColor("#50332B"),
            accent = Color.parseColor("#C83019"),
            accentPressed = Color.parseColor("#A82815"),
            onAccent = Color.WHITE,
            panelBg = Color.parseColor("#F7E4DE"),
            mutedText = Color.parseColor("#735045"),
            divider = Color.parseColor("#E9B5A5"),
            hintText = Color.parseColor("#7C5A50"),
            keyShadow = Color.parseColor("#1F000000"),
        )
        ThemeId.MIDNIGHT -> Palette(
            keyboardBg = Color.parseColor("#0F1729"),
            keyBg = Color.parseColor("#1B2846"),
            keyPressed = Color.parseColor("#2A3F6F"),
            keyText = Color.parseColor("#F2F4F7"),
            keyStroke = Color.parseColor("#243660"),
            funcBg = Color.parseColor("#223259"),
            funcPressed = Color.parseColor("#30477E"),
            funcText = Color.parseColor("#E4E7EC"),
            accent = Color.parseColor("#2BCDEE"),
            accentPressed = Color.parseColor("#12BCDE"),
            onAccent = Color.parseColor("#08252B"),
            panelBg = Color.parseColor("#0F1729"),
            mutedText = Color.parseColor("#9FA8BC"),
            divider = Color.parseColor("#223259"),
            hintText = Color.parseColor("#A0A8BA"),
            keyShadow = Color.parseColor("#00000000"),
        )
        ThemeId.FOREST -> Palette(
            keyboardBg = Color.parseColor("#12261C"),
            keyBg = Color.parseColor("#1F4130"),
            keyPressed = Color.parseColor("#32674D"),
            keyText = Color.parseColor("#F2F4F7"),
            keyStroke = Color.parseColor("#2B5A42"),
            funcBg = Color.parseColor("#28533D"),
            funcPressed = Color.parseColor("#387557"),
            funcText = Color.parseColor("#E4E7EC"),
            accent = Color.parseColor("#2DD280"),
            accentPressed = Color.parseColor("#25B16B"),
            onAccent = Color.parseColor("#082B1A"),
            panelBg = Color.parseColor("#12261C"),
            mutedText = Color.parseColor("#9FBCAD"),
            divider = Color.parseColor("#28533D"),
            hintText = Color.parseColor("#A0BAAD"),
            keyShadow = Color.parseColor("#00000000"),
        )
        ThemeId.PLUM -> Palette(
            keyboardBg = Color.parseColor("#221127"),
            keyBg = Color.parseColor("#3A1D44"),
            keyPressed = Color.parseColor("#5C2E6B"),
            keyText = Color.parseColor("#F2F4F7"),
            keyStroke = Color.parseColor("#50285D"),
            funcBg = Color.parseColor("#492556"),
            funcPressed = Color.parseColor("#683479"),
            funcText = Color.parseColor("#E4E7EC"),
            accent = Color.parseColor("#E755B6"),
            accentPressed = Color.parseColor("#E232A7"),
            onAccent = Color.parseColor("#2B081F"),
            panelBg = Color.parseColor("#221127"),
            mutedText = Color.parseColor("#B59FBC"),
            divider = Color.parseColor("#492556"),
            hintText = Color.parseColor("#B4A0BA"),
            keyShadow = Color.parseColor("#00000000"),
        )
        ThemeId.AMOLED -> Palette(
            keyboardBg = Color.parseColor("#000000"),
            keyBg = Color.parseColor("#1A1A1A"),
            keyPressed = Color.parseColor("#4C4C4C"),
            keyText = Color.parseColor("#F2F4F7"),
            keyStroke = Color.parseColor("#424242"),
            funcBg = Color.parseColor("#3D3D3D"),
            funcPressed = Color.parseColor("#575757"),
            funcText = Color.parseColor("#E4E7EC"),
            accent = Color.parseColor("#19E6D1"),
            accentPressed = Color.parseColor("#15C1B0"),
            onAccent = Color.parseColor("#082B28"),
            panelBg = Color.parseColor("#000000"),
            mutedText = Color.parseColor("#A8A8A8"),
            divider = Color.parseColor("#3D3D3D"),
            hintText = Color.parseColor("#A8A8A8"),
            keyShadow = Color.parseColor("#00000000"),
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
        val keyStyle: KeyStyle = KeyStyle.ROUNDED,
        val accentColor: AccentColor = AccentColor.THEME,
    ) {
        // Cache palette trong snapshot (v2.5): trước đây mỗi lần đọc
        // settings.palette là paletteFor() chạy lại 13 lần
        // Color.parseColor(String) — mà palette bị đọc ở refresh nhãn
        // Shift, tô sáng popup ký tự phụ (mỗi MOVE), preview phím...
        // Nay parse đúng 1 lần cho mỗi snapshot.
        val palette: Palette by lazy {
            val base = paletteFor(theme)
            val hex = accentColor.hex ?: return@lazy base
            // Vá audit v3.0 B5: accent tùy chọn phải đạt tương
            // phản >=3,2 với nền panel/bàn phím của theme đang
            // dùng (trước đây Đen trên theme Tối = 1,00, phím
            // Enter/chip chọn biến mất). Accent quá tối trên
            // theme tối được làm sáng dần về phía trắng, accent
            // quá sáng trên theme sáng được làm tối dần về phía
            // đen, giữ nguyên sắc độ gốc nhất có thể.
            val accent = ensureAccentContrast(
                Color.parseColor(hex), base.panelBg, base.keyboardBg,
            )
            // Chữ trên accent: trắng hay đen tùy tương phản cao hơn
            // (mọi màu đều đạt >=4,5 với một trong hai).
            val onAccent = if (contrastRatio(accent, Color.WHITE) >=
                contrastRatio(accent, Color.BLACK)
            ) {
                Color.WHITE
            } else {
                Color.BLACK
            }
            // Trạng thái nhấn đi xa nền hơn (theme tối: sáng hơn,
            // theme sáng: tối hơn) để không chìm vào nền.
            val pressed = if (luminance(base.panelBg) < 0.5) {
                blend(accent, Color.WHITE, 0.18f)
            } else {
                darken(accent, 0.82f)
            }
            base.copy(
                accent = accent,
                accentPressed = pressed,
                onAccent = onAccent,
            )
        }
    }

    /** Độ sáng tương đối WCAG của một màu. */
    fun luminance(c: Int): Double {
        fun chan(v: Int): Double {
            val x = v / 255.0
            return if (x <= 0.03928) {
                x / 12.92
            } else {
                Math.pow((x + 0.055) / 1.055, 2.4)
            }
        }
        return 0.2126 * chan(Color.red(c)) +
            0.7152 * chan(Color.green(c)) +
            0.0722 * chan(Color.blue(c))
    }

    /** Tương phản WCAG giữa 2 màu (dùng chọn chữ trên accent). */
    fun contrastRatio(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        val hi = maxOf(la, lb)
        val lo = minOf(la, lb)
        return (hi + 0.05) / (lo + 0.05)
    }

    /** Trộn màu [a] về phía [b] theo tỉ lệ [t] 0..1. */
    fun blend(a: Int, b: Int, t: Float): Int = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t)
            .toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
    )

    /**
     * Vá audit v3.0 B5: trả accent đạt tương phản >=3,2 với cả
     * hai nền (panel + bàn phím). Đã đạt thì giữ nguyên màu gốc;
     * chưa đạt thì trộn dần từng bước 5% về phía trắng (nền tối)
     * hoặc đen (nền sáng) tới khi đạt — luôn đạt được vì trắng
     * trên nền tối/đen trên nền sáng đều tương phản cao.
     */
    fun ensureAccentContrast(
        accent: Int, panelBg: Int, keyboardBg: Int,
    ): Int {
        fun ok(c: Int): Boolean =
            contrastRatio(c, panelBg) >= 3.2 &&
                contrastRatio(c, keyboardBg) >= 3.2
        if (ok(accent)) return accent
        val target = if (luminance(panelBg) < 0.5) {
            Color.WHITE
        } else {
            Color.BLACK
        }
        var step = 1
        while (step <= 20) {
            val candidate = blend(accent, target, step * 0.05f)
            if (ok(candidate)) return candidate
            step++
        }
        return target
    }

    private fun darken(color: Int, factor: Float): Int = Color.rgb(
        (Color.red(color) * factor).toInt(),
        (Color.green(color) * factor).toInt(),
        (Color.blue(color) * factor).toInt(),
    )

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
        keyStyle = KeyStyle.fromStorage(
            prefs.getString(KEY_KEY_STYLE, null),
        ),
        accentColor = AccentColor.fromStorage(
            prefs.getString(KEY_ACCENT_COLOR, null),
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
