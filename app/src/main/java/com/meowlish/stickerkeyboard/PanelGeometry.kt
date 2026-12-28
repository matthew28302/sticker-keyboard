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
 * Nguyên tắc giữ từ v4.8: MỌI phần tử bấm được có vùng chạm
 * >= 48dp (ô sticker, chip, tab, danh mục emoji, nút đóng
 * gợi ý, clipboard; tìm kiếm chỉ còn ở tab KLIPY từ v6.4).
 * v6.4 gọn lại theo user: lưới 5 cột x 3 hàng ô ~76x77dp ở
 * 390dp (thấy 15 sticker thay 9 của v6.3), panel 328dp =
 * bàn phím chữ 272dp + đúng một hàng phím, chip một cấp
 * phẳng cuộn ngang. Hình vẽ pill vẫn gọn hơn vùng chạm nhờ
 * drawable inset (pill tab/chip cao 38dp). Chiều cao ô lưới
 * chia đều cho số hàng nguyên nên không cắt nửa hàng.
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
    const val CHIP_MIN_WIDTH_DP = 56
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

    // v6.4 (user: "phan hien thi bo cuc sticker qua to,
    // nut tim kiem vo dung... bo cuc lai cho gon gang, de
    // thao tac va nhanh gon hon"): luoi 5 cot o ~76x77dp o
    // 390dp (v6.3: 3 cot 126x90dp, chi thay 9 sticker),
    // 3 hang tron = 15 sticker thay ngay, cham toan o
    // >= 48dp moi chieu, anh gan vuong de nhan dien nhanh.
    const val STICKER_TARGET_ROW_DP = 76
    const val STICKER_TARGET_COL_DP = 78
    /** Panel khong con cao them ngoai mot hang phim
     *  (v6.3 +40dp lam panel 368dp): mac dinh panel
     *  328dp = ban phim chu 272dp + 1 hang phim 56dp,
     *  luoi 231dp = 3 hang x 77dp. Danh doi: o nho hon
     *  v6.3 va emoji con 4 hang thay 5, doi lay panel
     *  gon, it nhay cao khi mo va thay 15 sticker. */
    const val PANEL_EXTRA_DP = 0
    /** Icon sticker dai dien tren chip bo/nhom (v6.4
     *  thu 30 -> 24dp + dem chip hep lai de hang chip
     *  phang mot cap thay duoc nhieu chip hon moi man). */
    const val CHIP_ICON_DP = 24
    /** Canh anh xem truoc lon khi nhan giu sticker. */
    const val PREVIEW_IMAGE_DP = 220
    const val STICKER_MIN_COLUMNS = 4
    const val STICKER_MAX_COLUMNS = 10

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
     *  danh mục (mặc định v6.4: 328 - 48 - 1 - 48 = 231dp). */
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
     * Chiều cao lưới sticker theo tab v6.4: bundled + Của
     * tôi có hàng chip phẳng, KLIPY có hàng tìm kiếm; không
     * còn hàng tìm bộ local chồng trên hàng chip.
     */
    fun stickerGridHeightDp(
        panelHeightDp: Int,
        packId: String,
        searchRowVisible: Boolean = false,
    ): Int = panelHeightDp - TAB_BAR_DP - DIVIDER_DP - when (packId) {
        // v6.4: tab Sticker/Cua toi khong con hang tim
        // kiem (chi KLIPY co o tim), searchRowVisible giu
        // trong chu ky cho tuong thich nhung khong tru nua.
        "bundled", "mine" -> CHIP_ROW_DP
        "klipy" -> SEARCH_ROW_DP
        else -> 0
    }

    /** Số hàng sticker nguyên vừa lưới (mặc định bundled
     *  -> 3 hàng x 77dp; 5 cột = 15 sticker thấy ngay). */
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
     * Số cột sticker theo bề ngang màn hình v6.4: ô đích
     * ~78dp (320dp -> 4 cột, 360/390/411dp -> 5 cột ô
     * rộng 72-82dp, 480dp -> 6, 600dp -> 8, ngang 800dp
     * -> 10), kẹp 4..10. Ô vẫn >= 48dp mọi chiều nên
     * bấm nhanh không nhầm ô kề.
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
