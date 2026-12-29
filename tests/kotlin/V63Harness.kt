import com.meowlish.stickerkeyboard.ComposingEchoGuard
import com.meowlish.stickerkeyboard.EditorCompat
import com.meowlish.stickerkeyboard.PanelGeometry

var failures = 0
fun check(name: String, cond: Boolean, extra: String = "") {
    if (!cond) { failures++; println("FAIL $name $extra") }
}

fun main() {
    // --- Panel v6.4: 5 cot gon, hang tron, cham >=48dp ---
    check("cols360", PanelGeometry.stickerColumns(360) == 5)
    check("cols390", PanelGeometry.stickerColumns(390) == 5)
    check("cols411", PanelGeometry.stickerColumns(411) == 5)
    check("cols480", PanelGeometry.stickerColumns(480) == 6)
    check("cols800", PanelGeometry.stickerColumns(800) == 10)
    val panel = PanelGeometry.panelHeightDp(56, false)
    check("panel328", panel == 328, "$panel")
    check("rows3", PanelGeometry.stickerRows(panel, "bundled") == 3)
    val cellH = PanelGeometry.stickerCellHeightDp(panel, "bundled")
    check("cellH77", cellH in 76f..78f, "$cellH")
    check("cellW75", (390 - 12) / 5 == 75)
    check("visible15",
        PanelGeometry.stickerColumns(390) *
            PanelGeometry.stickerRows(panel, "bundled") == 15)
    // v6.4 bo tim bo local: searchRowVisible khong tru luoi.
    check("searchRows3",
        PanelGeometry.stickerRows(panel, "bundled", true) == 3)
    check("klipyRows3", PanelGeometry.stickerRows(panel, "klipy") == 3)
    check("emojiCell>=48",
        PanelGeometry.emojiCellHeightDp(panel) >= 48f)
    check("emojiCols390", PanelGeometry.emojiColumns(390) == 7)
    check("clipRows5", PanelGeometry.clipboardFullRows(panel) == 5)
    check("chipIcon24", PanelGeometry.CHIP_ICON_DP == 24)
    check("preview220", PanelGeometry.PREVIEW_IMAGE_DP == 220)
    // Moi chieu cao phim/hang so: o van >=48dp, hang tron
    for (kh in listOf(48, 52, 56, 60, 64, 72)) {
        for (nr in listOf(false, true)) {
            val p = PanelGeometry.panelHeightDp(kh, nr)
            val h = PanelGeometry.stickerCellHeightDp(p, "bundled")
            check("cell>=48 kh$kh nr$nr", h >= 48f, "$h")
            val rows = PanelGeometry.stickerRows(p, "bundled")
            val grid = PanelGeometry.stickerGridHeightDp(p, "bundled")
            check("fullRows kh$kh nr$nr",
                kotlin.math.abs(rows * h - grid) < 0.01f)
        }
    }

    // --- Span composing bi bao la vung chon (fi + x, chu + x) ---
    check("spanWhole",
        ComposingEchoGuard.isComposingSpanSelection(2, 65, 65, 67))
    check("spanWholeUnknownRegion",
        ComposingEchoGuard.isComposingSpanSelection(3, -1, 18, 21))
    check("spanPartialNotWhole",
        !ComposingEchoGuard.isComposingSpanSelection(3, 18, 20, 21))
    // v6.6: echo span tre lech offset van la span (xem
    // V66Harness), khong con doi offset khop neo vung.
    check("spanElsewhereDelayedEcho",
        ComposingEchoGuard.isComposingSpanSelection(2, 65, 10, 12))
    check("spanEmpty",
        !ComposingEchoGuard.isComposingSpanSelection(2, 65, 67, 67))

    // --- contextGone bao hoa cua so o cau dai ---
    val sentence = "cách bố trí sticker khó nhìn và chọn quá ta, " +
        "bạn xem có cách nào "
    check("sentence65", sentence.length == 65, "${sentence.length}")
    val window = 66
    val before = (sentence + "fi").takeLast(window)
    // Editor wipe am tiet, ngu canh con nguyen: khong gone
    check("wipeLongNotGone",
        !EditorCompat.contextGone(before, "fi", sentence, window))
    // Editor giu nguyen: khong gone
    check("honoredLongNotGone",
        !EditorCompat.contextGone(
            before, "fi", (sentence + "fĩ").takeLast(window), window))
    // Gui tin giu am tiet: ngu canh mat that -> gone
    // after == previous la revert dau (editor giu chu cu),
    // khong phai ngu canh mat: verifyPendingEcho viet-lai.
    check("revertNotGone",
        !EditorCompat.contextGone(before, "fi", "fi", window))
    check("unrelatedShortGone",
        EditorCompat.contextGone(before, "fi", "zz", window))
    check("sendEmptyGone",
        EditorCompat.contextGone(before, "fi", "", window))
    // Doan 1000+ ky tu: cung logic, khong gioi han do dai
    val long = sentence.repeat(20)
    val beforeLong = (long + "chư").takeLast(67)
    check("wipe1000NotGone",
        !EditorCompat.contextGone(beforeLong, "chư", long, 67))
    check("send1000Gone",
        EditorCompat.contextGone(beforeLong, "chư", "chữ", 67))
    // Ngu canh lap ngan van gone nhu v6.2 (khong bao hoa)
    check("gaGaStillGone",
        EditorCompat.contextGone("ga ga", "ga", "ga", 66))

    // --- stale bound: khong xoa duoi cau ---
    val ctx = sentence
    val judgedLong = EditorCompat.judgeTransformSnapshot(
        ctx + "fi", "fi", "fĩ",
        ctx + "fi" + "x".repeat(40), 200)
    check("staleBoundUnknown",
        judgedLong.verdict == EditorCompat.SnapshotVerdict.UNKNOWN,
        "${judgedLong.verdict} stale=${judgedLong.staleInEditor.length}")
    val judgedWipe = EditorCompat.judgeTransformSnapshot(
        ctx + "fi", "fi", "fĩ", ctx + "fi", 200)
    check("wipeDiscardedStaleFi",
        judgedWipe.verdict == EditorCompat.SnapshotVerdict.DISCARDED &&
            judgedWipe.staleInEditor == "fi")
    val judgedOk = EditorCompat.judgeTransformSnapshot(
        ctx + "fi", "fi", "fĩ", ctx + "fĩ", 200)
    check("honoredLong",
        judgedOk.verdict == EditorCompat.SnapshotVerdict.HONORED)

    println("V63Harness failures=$failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
