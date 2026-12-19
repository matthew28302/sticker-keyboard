package com.meowlish.stickerkeyboard

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Hình học panel v2.9 (kiểu Gboard): mọi số đo dp của panel sticker /
 * biểu cảm / KLIPY / clipboard nằm ở đây, logic thuần để test
 * geometry độc lập (tests/panel_geometry_v29_test.py mirror đúng
 * các hàm này).
 *
 * Nguyên tắc: vùng chạm đủ ngón tay (tab 44dp, chip/danh mục 40dp)
 * nhưng hình vẽ gọn nhờ drawable inset (pill tab cao 34dp, pill
 * chip/danh mục cao 28dp); lưới là vùng chính và chiều cao ô được
 * chia đều cho số hàng nguyên nên trạng thái mặc định không cắt
 * nửa hàng; gợi ý sticker/GIF là dải ngang phủ đáy lưới emoji
 * (overlay 80dp, thumbnail 56dp) chứ không đẩy lưới mất hút.
 */
object PanelGeometry {

    /** Thanh tab trên cùng: vùng chạm 44dp, pill vẽ cao 34dp. */
    const val TAB_BAR_DP = 44
    const val TAB_VISUAL_DP = 34
    const val BACK_TAB_WIDTH_DP = 48

    /** Vạch ngăn 1dp dưới thanh tab/header clipboard: phải trừ
     *  khỏi chiều cao lưới thì hàng trọn mới đúng tuyệt đối
     *  (audit v2.9: bản đầu hụt đúng 1dp mọi tab). */
    const val DIVIDER_DP = 1

    /** Hàng chip nhóm sticker: chạm 40dp, pill vẽ cao 28dp.
     *  v4.5 một hàng drill-down cha -> con (8 nhóm cha tab
     *  Sticker: Gần đây/Ghim/Mèo/Chó/Meme/Cute/Thú/AI) nên
     *  lưới giữ nguyên chiều cao/số hàng, panel không nhảy
     *  khi chuyển nhóm/tab. */
    const val CHIP_ROW_DP = 40
    const val CHIP_VISUAL_DP = 28
    const val STICKER_PARENT_COUNT = 8
    const val STICKER_CHIP_ROWS = 1

    /** Hàng danh mục emoji: chạm 40dp, pill vẽ cao 28dp, 11 mục
     *  (10 danh mục + xóa) chia đều bề ngang, không cuộn ngang. */
    const val CATEGORY_ROW_DP = 40
    const val CATEGORY_VISUAL_DP = 28
    const val CATEGORY_COUNT = 11

    /** Hàng tìm KLIPY: chạm 44dp, ô nhập/nút vẽ cao 36dp. */
    const val SEARCH_ROW_DP = 44
    const val SEARCH_VISUAL_DP = 36

    /** Dải gợi ý sticker/GIF phủ đáy lưới emoji: 1dp vạch ngăn +
     *  23dp tiêu đề/đóng + 56dp thumbnail cuộn ngang. */
    const val SUGGEST_STRIP_DP = 80
    const val SUGGEST_THUMB_DP = 56

    const val EMOJI_COLUMNS = 8
    const val EMOJI_TARGET_CELL_DP = 38

    const val STICKER_TARGET_ROW_DP = 64
    const val STICKER_TARGET_COL_DP = 72
    const val STICKER_MIN_COLUMNS = 4
    const val STICKER_MAX_COLUMNS = 12

    /** Clipboard: header 44dp, mỗi hàng 50dp + lề dọc 2+2dp. */
    const val CLIPBOARD_HEADER_DP = 44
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
     * Chiều cao panel khớp tổng chiều cao bàn phím chữ hiện tại
     * (strip gợi ý 44dp + các hàng phím + đệm đáy 4dp) để mở/đóng
     * panel không nhảy chiều cao, kể cả khi user đổi chiều cao
     * phím hoặc bật hàng số trong Cài đặt.
     * Mặc định (phím 56dp, không hàng số): 44 + 4*56 + 4 = 272dp.
     */
    fun panelHeightDp(keyHeightDp: Int, numberRow: Boolean): Int =
        keyboardHeightDp(keyHeightDp, numberRow, stripVisible = true)

    /** Chiều cao lưới emoji thật: panel - tab - divider - danh mục
     *  (mặc định 272 - 44 - 1 - 40 = 187dp). */
    fun emojiGridHeightDp(panelHeightDp: Int): Int =
        panelHeightDp - TAB_BAR_DP - DIVIDER_DP - CATEGORY_ROW_DP

    /** Số hàng emoji nguyên vừa lưới (mặc định 272dp -> 5 hàng). */
    fun emojiRows(panelHeightDp: Int): Int = max(
        3,
        (emojiGridHeightDp(panelHeightDp).toFloat() /
            EMOJI_TARGET_CELL_DP).roundToInt(),
    )

    /** Chiều cao 1 ô emoji: chia đều, không cắt nửa hàng. */
    fun emojiCellHeightDp(panelHeightDp: Int): Float =
        emojiGridHeightDp(panelHeightDp).toFloat() /
            emojiRows(panelHeightDp)

    /**
     * Chiều cao lưới sticker theo tab: bundled + Của tôi có hàng
     * chip (biểu cảm / nhóm nhập, v3.0), KLIPY có hàng tìm kiếm.
     */
    fun stickerGridHeightDp(panelHeightDp: Int, packId: String): Int =
        panelHeightDp - TAB_BAR_DP - DIVIDER_DP - when (packId) {
            "bundled", "mine" -> CHIP_ROW_DP
            "klipy" -> SEARCH_ROW_DP
            else -> 0
        }

    /** Số hàng sticker nguyên vừa lưới (mặc định bundled -> 3). */
    fun stickerRows(panelHeightDp: Int, packId: String): Int = max(
        2,
        (stickerGridHeightDp(panelHeightDp, packId).toFloat() /
            STICKER_TARGET_ROW_DP).roundToInt(),
    )

    /** Chiều cao 1 ô sticker: chia đều, không cắt nửa hàng. */
    fun stickerCellHeightDp(panelHeightDp: Int, packId: String): Float =
        stickerGridHeightDp(panelHeightDp, packId).toFloat() /
            stickerRows(panelHeightDp, packId)

    /**
     * Số cột sticker theo bề ngang màn hình: ô đích ~72dp
     * (320dp -> 4 cột, 360dp -> 5, 411dp -> 6), kẹp 4..12.
     */
    fun stickerColumns(widthDp: Int): Int =
        (widthDp.toFloat() / STICKER_TARGET_COL_DP).roundToInt()
            .coerceIn(STICKER_MIN_COLUMNS, STICKER_MAX_COLUMNS)

    /**
     * Số cột emoji theo bề ngang: ô đích ~45dp (360dp -> 8 cột,
     * ngang màn hình/tablet nhiều cột hơn), kẹp 8..14.
     */
    fun emojiColumns(widthDp: Int): Int =
        (widthDp.toFloat() / 45f).roundToInt().coerceIn(8, 14)

    /** Số hàng clipboard nguyên thấy trọn: trừ header, divider
     *  1dp và đệm đáy panel 4dp (phím 64dp + hàng số: 5 hàng,
     *  không phải 6 như bản chưa trừ — audit v2.9). */
    fun clipboardFullRows(panelHeightDp: Int): Int =
        (panelHeightDp - CLIPBOARD_HEADER_DP - DIVIDER_DP - 4) /
            CLIPBOARD_ROW_DP
}
