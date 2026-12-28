package com.meowlish.stickerkeyboard

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Hình học panel v4.8 (user báo "sắp xếp khó ấn" kèm ảnh máy
 * thật v4.7: lưới 6 cột sticker nhỏ, chip/tab nhỏ): mọi số đo
 * dp của panel sticker / biểu cảm / KLIPY / clipboard nằm ở
 * đây, logic thuần để test geometry độc lập
 * (tests/panel_v48_test.py mirror đúng các hàm này).
 *
 * Nguyên tắc v4.8: MỌI phần tử bấm được có vùng chạm >= 48dp
 * (ô sticker, chip bộ/cha, tab, nút quay lại, tìm kiếm, xóa
 * hết, danh mục emoji, nút đóng gợi ý, nút clipboard). Lưới
 * sticker ít cột hơn (4 cột ở màn 360-411dp thay vì 5-6) nên
 * ô to rõ (~94x77dp ở 390dp). Để tab + chip cùng 48dp mà
 * lưới vẫn đủ 3 hàng trọn, panel cao hơn bàn phím chữ đúng
 * một hàng phím (mặc định 272 -> 328dp) thay vì khớp tuyệt
 * đối như v2.9: mở panel nhảy một hàng nhưng sticker/chip
 * bấm trúng ngay, đúng yêu cầu user. Hình vẽ pill vẫn gọn
 * hơn vùng chạm nhờ drawable inset (pill tab/chip cao 38dp).
 * Chiều cao ô lưới chia đều cho số hàng nguyên nên trạng
 * thái mặc định không cắt nửa hàng ở đáy panel, kể cả khi
 * hàng tìm kiếm local hiện thêm trên lưới.
 */
object PanelGeometry {

    /** Thanh tab trên cùng: vùng chạm 48dp, pill vẽ cao 38dp. */
    const val TAB_BAR_DP = 48
    const val TAB_VISUAL_DP = 38
    const val BACK_TAB_WIDTH_DP = 56

    /** Vạch ngăn 1dp dưới thanh tab/header clipboard: phải trừ
     *  khỏi chiều cao lưới thì hàng trọn mới đúng tuyệt đối
     *  (audit v2.9: bản đầu hụt đúng 1dp mọi tab). */
    const val DIVIDER_DP = 1

    /** Hàng chip nhóm sticker: chạm 48dp, pill vẽ cao 38dp,
     *  chữ 14sp, đệm ngang 14dp, cách nhau 8dp (lề 4+4) để
     *  không bấm nhầm chip kề (v4.8). Chip to nên hàng cha
     *  cuộn ngang ở màn hẹp; Gần đây/Ghim đứng đầu nên luôn
     *  thấy ngay, chip đang chọn được cuộn vào tầm nhìn.
     *  v4.5 một hàng drill-down cha -> con (8 nhóm cha tab
     *  Sticker: Gần đây/Ghim/Mèo/Chó/Meme/Cute/Thú/AI) nên
     *  lưới giữ nguyên chiều cao/số hàng, panel không nhảy
     *  khi chuyển nhóm/tab. */
    const val CHIP_ROW_DP = 48
    const val CHIP_VISUAL_DP = 38
    const val CHIP_MIN_WIDTH_DP = 64
    const val STICKER_PARENT_COUNT = 8
    const val STICKER_CHIP_ROWS = 1

    /** Hàng danh mục emoji: chạm 48dp, mỗi mục rộng 52dp,
     *  pill vẽ cao 38dp, 10 danh mục cuộn ngang ở phần còn
     *  lại của hàng, nút xóa ghim cố định 52x48dp cuối hàng
     *  luôn thấy (tester v4.8; 11 x 52dp không vừa màn hẹp
     *  mà vẫn >= 48dp mỗi mục như v4.8 yêu cầu). */
    const val CATEGORY_ROW_DP = 48
    const val CATEGORY_VISUAL_DP = 38
    const val CATEGORY_ITEM_WIDTH_DP = 52
    const val CATEGORY_COUNT = 11

    /** Hàng tìm KLIPY/local: chạm 48dp, ô nhập vẽ cao 48dp
     *  (pill bo tròn), nút tìm/xóa cao 48dp. */
    const val SEARCH_ROW_DP = 48
    const val SEARCH_VISUAL_DP = 48

    /** Dải gợi ý sticker/GIF phủ đáy lưới emoji: 1dp vạch
     *  ngăn + 48dp hàng tiêu đề (nút đóng 48x48dp nằm trong
     *  hàng, không phủ lên thumbnail) + 64dp thumbnail cuộn
     *  ngang. Chỉ hiện trạng thái: 1 + 48 = 49dp. */
    const val SUGGEST_STRIP_DP = 113
    const val SUGGEST_STATUS_DP = 49
    const val SUGGEST_THUMB_DP = 64

    const val EMOJI_COLUMNS = 7
    const val EMOJI_TARGET_CELL_DP = 52

    // v6.3 (user: "cach bo tri sticker kho nhin va chon
    // qua"): 3 cot o lon o man 360-411dp thay 4 cot chat,
    // o ~126x90dp o 390dp (truoc ~94x77dp), hang tron
    // khong cat nua, cham toan o >= 48dp moi chieu.
    const val STICKER_TARGET_ROW_DP = 96
    const val STICKER_TARGET_COL_DP = 124
    /** Panel cao them ngoai mot hang phim de luoi 3 cot
     *  van du 3 hang tron o lon (mac dinh panel 368dp,
     *  luoi 271dp = 3 hang x 90,3dp). Danh doi: panel
     *  cao hon ban phim chu 96dp thay 56dp, mo panel
     *  nhay cao hon mot chut de sticker de nhin/chon. */
    const val PANEL_EXTRA_DP = 40
    /** Icon sticker dai dien tren chip bo/nhom (v6.3):
     *  anh 30dp + ten ngan, chip cham 48dp nhu cu. */
    const val CHIP_ICON_DP = 30
    /** Canh anh xem truoc lon khi nhan giu sticker. */
    const val PREVIEW_IMAGE_DP = 220
    const val STICKER_MIN_COLUMNS = 3
    const val STICKER_MAX_COLUMNS = 8

    /** Clipboard: header 48dp, mỗi hàng 54dp (thẻ 50dp +
     *  lề dọc 2+2dp), nút trong hàng 48x48dp. */
    const val CLIPBOARD_HEADER_DP = 48
    const val CLIPBOARD_ROW_DP = 54

    /** Strip gợi ý/toolbar trên cùng bàn phím (khi hiện/giữ chỗ). */
    const val STRIP_DP = 44

    /** Đệm đáy dưới hàng phím cuối. */
    const val BOTTOM_PAD_DP = 4

    /** Số hàng phím gốc mọi trang: 3 hàng nội dung + hàng đáy. */
    const val BASE_ROW_COUNT = 4

    /**
     * Số hàng phím CHUNG cho trang chữ và cả hai trang ký tự
     * (?123 / =\<) — v3.2, user chốt "chiều cao phím chữ và ký
     * tự không đổi". Trước đây trang chữ bật hàng số có 5 hàng
     * còn trang ký tự luôn 4 hàng nên chuyển trang bàn phím co
     * lại đúng một hàng (48–72dp tùy cài đặt). Nay bật hàng số
     * thì trang ký tự cũng đủ 5 hàng (trang 1 thêm hàng ký tự
     * phụ dưới hàng số, trang 2 thêm hàng số trên cùng), tắt
     * hàng số thì mọi trang 4 hàng như cũ. Số hàng KHÔNG phụ
     * thuộc trang đang mở.
     */
    fun keyboardRowCount(numberRow: Boolean): Int =
        BASE_ROW_COUNT + if (numberRow) 1 else 0

    /**
     * Tổng chiều cao bàn phím (strip + các hàng + đệm đáy), bằng
     * nhau tuyệt đối giữa trang chữ và trang ký tự ở mọi chiều
     * cao phím / hàng số / strip hiện hay ẩn: mọi hàng cao đúng
     * keyHeightDp, strip 44dp khi hiện/giữ chỗ và 0 khi ẩn hẳn,
     * đệm đáy 4dp — không thành phần nào đổi theo trang.
     */
    fun keyboardHeightDp(
        keyHeightDp: Int,
        numberRow: Boolean,
        stripVisible: Boolean,
    ): Int = (if (stripVisible) STRIP_DP else 0) +
        keyboardRowCount(numberRow) * keyHeightDp + BOTTOM_PAD_DP

    /**
     * Chiều cao panel v4.8: cao hơn bàn phím chữ đúng một
     * hàng phím (keyHeightDp) để tab 48dp + chip 48dp mà
     * lưới sticker vẫn 3 hàng trọn ô to. Mặc định (phím
     * 56dp, không hàng số): bàn phím 272dp, panel 328dp;
     * lưới = 328 - 48 tab - 1 divider - 48 chip = 231dp,
     * 3 hàng x 77dp. Đổi chiều cao phím/hàng số trong Cài
     * đặt thì panel đổi theo cùng tỉ lệ.
     */
    fun panelHeightDp(keyHeightDp: Int, numberRow: Boolean): Int =
        keyboardHeightDp(keyHeightDp, numberRow, stripVisible = true) +
            keyHeightDp + PANEL_EXTRA_DP

    /** Chiều cao lưới emoji thật: panel - tab - divider -
     *  danh mục (mặc định 328 - 48 - 1 - 48 = 231dp). */
    fun emojiGridHeightDp(panelHeightDp: Int): Int =
        panelHeightDp - TAB_BAR_DP - DIVIDER_DP - CATEGORY_ROW_DP

    /** Số hàng emoji nguyên vừa lưới, ô cao >= 48dp: chia
     *  floor theo ô đích 52dp (mặc định 231dp -> 4 hàng x
     *  57,75dp; làm tròn lên như v2.9 cho ô 46dp < 48dp). */
    fun emojiRows(panelHeightDp: Int): Int = max(
        3,
        floor(
            emojiGridHeightDp(panelHeightDp).toFloat() /
                EMOJI_TARGET_CELL_DP,
        ).toInt(),
    )

    /** Chiều cao 1 ô emoji: chia đều, không cắt nửa hàng. */
    fun emojiCellHeightDp(panelHeightDp: Int): Float =
        emojiGridHeightDp(panelHeightDp).toFloat() /
            emojiRows(panelHeightDp)

    /**
     * Chiều cao lưới sticker theo tab: bundled + Của tôi có
     * hàng chip, KLIPY có hàng tìm kiếm. Tìm bộ local ở tab
     * bundled/mine hiện THÊM hàng tìm trên hàng chip nên
     * phải trừ cả hai, nếu không hàng đáy bị cắt nửa khi
     * đang xem kết quả tìm (lỗi cũ từ v4.4).
     */
    fun stickerGridHeightDp(
        panelHeightDp: Int,
        packId: String,
        searchRowVisible: Boolean = false,
    ): Int = panelHeightDp - TAB_BAR_DP - DIVIDER_DP - when (packId) {
        "bundled", "mine" -> CHIP_ROW_DP +
            if (searchRowVisible) SEARCH_ROW_DP else 0
        "klipy" -> SEARCH_ROW_DP
        else -> 0
    }

    /** Số hàng sticker nguyên vừa lưới (mặc định bundled
     *  -> 3 hàng x 77dp; đang tìm local -> 2 hàng x 91,5dp). */
    fun stickerRows(
        panelHeightDp: Int,
        packId: String,
        searchRowVisible: Boolean = false,
    ): Int = max(
        2,
        (stickerGridHeightDp(panelHeightDp, packId, searchRowVisible)
            .toFloat() / STICKER_TARGET_ROW_DP).roundToInt(),
    )

    /** Chiều cao 1 ô sticker: chia đều, không cắt nửa hàng. */
    fun stickerCellHeightDp(
        panelHeightDp: Int,
        packId: String,
        searchRowVisible: Boolean = false,
    ): Float =
        stickerGridHeightDp(panelHeightDp, packId, searchRowVisible)
            .toFloat() /
            stickerRows(panelHeightDp, packId, searchRowVisible)

    /**
     * Số cột sticker theo bề ngang màn hình v6.3: ô đích
     * ~124dp (320/360/390/411dp -> 3 cột, 480dp -> 4,
     * 600dp -> 5, ngang 800dp -> 6), kẹp 3..8. Máy user
     * ~411dp ô rộng ~133dp — sticker to, ít ô mỗi hàng
     * nên quét mắt/chọn nhanh hơn 4 cột cũ.
     */
    fun stickerColumns(widthDp: Int): Int =
        (widthDp.toFloat() / STICKER_TARGET_COL_DP).roundToInt()
            .coerceIn(STICKER_MIN_COLUMNS, STICKER_MAX_COLUMNS)

    /**
     * Số cột emoji theo bề ngang v4.8: ô đích ~52dp, chia
     * floor để ô rộng không tụt dưới 48dp (360dp -> 6 cột,
     * 390/411dp -> 7 cột, ngang/tablet nhiều cột hơn),
     * kẹp 6..12.
     */
    fun emojiColumns(widthDp: Int): Int =
        floor(widthDp.toFloat() / EMOJI_TARGET_CELL_DP).toInt()
            .coerceIn(6, 12)

    /** Số hàng clipboard nguyên thấy trọn: trừ header, divider
     *  1dp và đệm đáy panel 4dp (mặc định panel 328dp: 5
     *  hàng trọn, phím 64dp + hàng số: 7 hàng). */
    fun clipboardFullRows(panelHeightDp: Int): Int =
        (panelHeightDp - CLIPBOARD_HEADER_DP - DIVIDER_DP - 4) /
            CLIPBOARD_ROW_DP
}
