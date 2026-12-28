import com.meowlish.stickerkeyboard.PanelGeometry
import kotlin.math.abs

/**
 * Harness Kotlin thật v4.8: biên dịch cùng PanelGeometry.kt
 * (logic thuần, không Android) để kiểm chứng geometry panel
 * dễ ấn bằng code thật, không chỉ mirror Python. Chạy qua
 * tests/panel_v48_test.py khi có JDK + kotlinc jar.
 */
private var failures = 0

private fun check(name: String, cond: Boolean) {
    if (!cond) {
        failures++
        println("FAIL: $name")
    }
}

fun main() {
    // Mọi vùng chạm chính >= 48dp.
    check("tab 48", PanelGeometry.TAB_BAR_DP >= 48)
    check("chip 48", PanelGeometry.CHIP_ROW_DP >= 48)
    check("chip min width 56", PanelGeometry.CHIP_MIN_WIDTH_DP >= 48)
    check("category 48x52", PanelGeometry.CATEGORY_ROW_DP >= 48 &&
        PanelGeometry.CATEGORY_ITEM_WIDTH_DP >= 48)
    check("search 48", PanelGeometry.SEARCH_ROW_DP >= 48)
    check("back 56x48", PanelGeometry.BACK_TAB_WIDTH_DP >= 48)
    check("suggest thumb 64", PanelGeometry.SUGGEST_THUMB_DP >= 48)
    check("clipboard header 48", PanelGeometry.CLIPBOARD_HEADER_DP >= 48)

    // Panel mặc định 328 = bàn phím 272 + 1 hàng phím 56.
    check("keyboard 272", PanelGeometry.keyboardHeightDp(56, false, true) == 272)
    check("panel 328", PanelGeometry.panelHeightDp(56, false) == 328)
    check("panel hang so 384", PanelGeometry.panelHeightDp(56, true) == 384)

    // Lưới sticker v6.4: 5 cột ở 360-411dp, 3 hàng trọn ô 77dp.
    for ((w, cols) in listOf(320 to 4, 360 to 5, 390 to 5, 411 to 5,
        480 to 6, 600 to 8, 800 to 10)) {
        check("sticker cols $w=$cols", PanelGeometry.stickerColumns(w) == cols)
    }
    check("grid bundled 231", PanelGeometry.stickerGridHeightDp(328, "bundled") == 231)
    check("rows bundled 3", PanelGeometry.stickerRows(328, "bundled") == 3)
    check("cell bundled 77", abs(PanelGeometry.stickerCellHeightDp(328, "bundled") - 77f) < 0.01f)
    check("grid klipy 231", PanelGeometry.stickerGridHeightDp(328, "klipy") == 231)
    // v6.4 bo tim bo local: searchRowVisible khong tru luoi nua.
    check("grid search 231",
        PanelGeometry.stickerGridHeightDp(328, "bundled", true) == 231)
    check("rows search 3", PanelGeometry.stickerRows(328, "bundled", true) == 3)
    check("cell search 77",
        abs(PanelGeometry.stickerCellHeightDp(328, "bundled", true) - 77f) < 0.01f)

    // Mọi cài đặt chiều cao phím/hàng số: ô sticker/emoji
    // >= 48dp và hàng trọn tuyệt đối (không cắt nửa hàng).
    for (keyH in listOf(48, 56, 64, 72)) {
        for (num in listOf(false, true)) {
            val ph = PanelGeometry.panelHeightDp(keyH, num)
            for (pack in listOf("bundled", "mine", "klipy")) {
                for (search in listOf(false, true)) {
                    val rows = PanelGeometry.stickerRows(ph, pack, search)
                    val cell = PanelGeometry.stickerCellHeightDp(ph, pack, search)
                    val grid = PanelGeometry.stickerGridHeightDp(ph, pack, search)
                    check("sticker tron $keyH/$num/$pack/$search",
                        abs(rows * cell - grid) < 0.01f && cell >= 48f)
                }
            }
            val erows = PanelGeometry.emojiRows(ph)
            val ecell = PanelGeometry.emojiCellHeightDp(ph)
            check("emoji tron $keyH/$num",
                abs(erows * ecell - PanelGeometry.emojiGridHeightDp(ph)) < 0.01f &&
                    ecell >= 48f)
        }
    }

    // Emoji: 7 cột ở 390dp, ô rộng >= 48dp mọi bề ngang phổ biến.
    for ((w, cols) in listOf(320 to 6, 360 to 6, 390 to 7, 411 to 7, 800 to 12)) {
        check("emoji cols $w=$cols", PanelGeometry.emojiColumns(w) == cols)
        check("emoji cell width $w", (w - 12).toFloat() / cols >= 48f)
    }
    check("emoji rows mac dinh 4", PanelGeometry.emojiRows(328) == 4)
    check("clipboard 5 hang tron", PanelGeometry.clipboardFullRows(328) == 5)

    println("PanelV48Harness failures=$failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
