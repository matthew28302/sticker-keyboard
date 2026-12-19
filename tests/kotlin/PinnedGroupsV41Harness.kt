import com.meowlish.stickerkeyboard.stickers.PinnedStickerGroups
import com.meowlish.stickerkeyboard.stickers.StickerStore
import kotlin.system.exitProcess

/**
 * Harness JVM v4.1: ghim bộ/nhóm sticker lên đầu hàng chip
 * (PinnedStickerGroups thật) + xóa hẳn Basic Dog Meme/BoysClub
 * khỏi bộ đóng gói (StickerStore thật). Chạy qua
 * tests/pinned_groups_v41_test.py.
 */

private var passed = 0
private var failed = 0

private fun check(name: String, cond: Boolean, detail: String = "") {
    if (cond) {
        passed++
        println("PASS $name")
    } else {
        failed++
        println("FAIL $name $detail")
    }
}

fun main() {
    // Thứ tự gốc tab Sticker v4.0 (rút gọn): bộ đóng gói rồi
    // bộ tải thêm.
    val base = listOf(
        "meowlish-ai", "meme-pepe", "lolanimals", "mochi",
        "pack:cinnamoroll", "pack:capoo",
    )

    // Chưa ghim: thứ tự gốc nguyên vẹn.
    check(
        "chua ghim giu thu tu goc",
        PinnedStickerGroups.ordered(base, emptyList()) == base,
    )

    // Ghim một bộ ở giữa: lên đầu, phần còn lại giữ thứ tự.
    var pinned = PinnedStickerGroups.toggle(emptyList(), "mochi")
    check("ghim mot bo", pinned == listOf("mochi"), "$pinned")
    check(
        "bo ghim len dau",
        PinnedStickerGroups.ordered(base, pinned) == listOf(
            "mochi", "meowlish-ai", "meme-pepe", "lolanimals",
            "pack:cinnamoroll", "pack:capoo",
        ),
    )

    // Ghim tiếp bộ tải thêm: mới nhất trước nhất, ghim cũ giữ
    // thứ tự tương đối phía sau.
    pinned = PinnedStickerGroups.toggle(pinned, "pack:capoo")
    pinned = PinnedStickerGroups.toggle(pinned, "meme-pepe")
    check(
        "ghim moi nhat truoc nhat",
        pinned == listOf("meme-pepe", "pack:capoo", "mochi"),
        "$pinned",
    )
    check(
        "nhieu bo ghim o dau dung thu tu ghim",
        PinnedStickerGroups.ordered(base, pinned).take(3) ==
            listOf("meme-pepe", "pack:capoo", "mochi"),
    )

    // Bỏ ghim bộ ở giữa danh sách ghim: quay về vị trí tự nhiên,
    // hai ghim còn lại không xáo trộn.
    pinned = PinnedStickerGroups.toggle(pinned, "pack:capoo")
    check(
        "bo ghim giua danh sach",
        pinned == listOf("meme-pepe", "mochi"), "$pinned",
    )
    check(
        "bo bo ghim ve vi tri tu nhien",
        PinnedStickerGroups.ordered(base, pinned) == listOf(
            "meme-pepe", "mochi", "meowlish-ai", "lolanimals",
            "pack:cinnamoroll", "pack:capoo",
        ),
    )

    // Ghim lại bộ vừa bỏ: thành ghim mới nhất, lên đầu.
    pinned = PinnedStickerGroups.toggle(pinned, "pack:capoo")
    check(
        "ghim lai len dau",
        pinned.first() == "pack:capoo", "$pinned",
    )

    // Bỏ hết ghim: thứ tự gốc v4.0 nguyên vẹn.
    pinned = PinnedStickerGroups.toggle(pinned, "pack:capoo")
    pinned = PinnedStickerGroups.toggle(pinned, "meme-pepe")
    pinned = PinnedStickerGroups.toggle(pinned, "mochi")
    check("bo het ghim rong", pinned.isEmpty(), "$pinned")
    check(
        "bo het ghim thu tu goc",
        PinnedStickerGroups.ordered(base, pinned) == base,
    )

    // Nhóm rỗng (chip hành động) không ghim được.
    check(
        "nhom rong khong ghim",
        PinnedStickerGroups.toggle(listOf("mochi"), "") ==
            listOf("mochi"),
    )

    // Tab Của tôi: Tự tạo + nhóm nhập, ghim nhóm nhập lên đầu.
    val mineBase = listOf("mine", "bubu-dudu", "loopy", "mofusand")
    val minePinned = PinnedStickerGroups.toggle(
        PinnedStickerGroups.toggle(emptyList(), "loopy"),
        "mofusand",
    )
    check(
        "tab cua toi ghim nhom import len dau",
        PinnedStickerGroups.ordered(mineBase, minePinned) ==
            listOf("mofusand", "loopy", "mine", "bubu-dudu"),
    )

    // Bộ ghim bị xóa (tải thêm bị gỡ/nhóm bị xóa): bỏ qua khi
    // sắp xếp, không làm mất các ghim còn lại; tải lại cùng id
    // thì ghim tự trở lại đầu.
    val withStale = listOf("pack:da-xoa", "mochi")
    check(
        "ghim bo da xoa bi bo qua",
        PinnedStickerGroups.ordered(base, withStale).first() ==
            "mochi",
    )
    check(
        "tai lai bo da xoa ghim tro lai",
        PinnedStickerGroups.ordered(
            base + "pack:da-xoa", withStale,
        ).first() == "pack:da-xoa",
    )

    // Nhóm trùng trong danh sách gốc chỉ hiện một lần.
    check(
        "nhom trung chi mot lan",
        PinnedStickerGroups.ordered(
            listOf("mochi", "mochi", "lolanimals"),
            listOf("mochi"),
        ) == listOf("mochi", "lolanimals"),
    )

    // Lưu/đọc prefs: round-trip giữ đúng thứ tự, kể cả id lạ.
    val saved = listOf("pack:capoo", "mochi", "nhom\\la\nx")
    check(
        "encode decode round trip",
        PinnedStickerGroups.decode(
            PinnedStickerGroups.encode(saved),
        ) == saved,
    )
    check(
        "decode null rong",
        PinnedStickerGroups.decode(null).isEmpty() &&
            PinnedStickerGroups.decode("").isEmpty(),
    )
    check(
        "decode du lieu hong loc trung va rong",
        PinnedStickerGroups.decode("\nmochi\n\nmochi\nlolanimals\n") ==
            listOf("mochi", "lolanimals"),
    )

    // Trần số ghim: ghim thứ 129 đẩy ghim cũ nhất ra, mới nhất
    // luôn giữ.
    var many = emptyList<String>()
    for (i in 1..129) {
        many = PinnedStickerGroups.toggle(many, "pack:p$i")
    }
    check(
        "tran ghim 128",
        many.size == PinnedStickerGroups.MAX_PINNED &&
            many.first() == "pack:p129" &&
            "pack:p1" !in many,
        "size=${many.size} first=${many.firstOrNull()}",
    )

    // --- Xóa hẳn Basic Dog Meme + BoysClub (v4.1) ---
    check(
        "khong con nhan Basic Dog Meme/BoysClub",
        "basicdogmeme" !in StickerStore.BUNDLED_PACK_LABELS &&
            "boysclub" !in StickerStore.BUNDLED_PACK_LABELS &&
            StickerStore.BUNDLED_PACK_LABELS.values.none {
                it == "Basic Dog Meme" || it == "BoysClub"
            },
    )
    check(
        "file basicdogmeme khong thuoc bo nao",
        StickerStore.bundledPackOf(
            "pack30_ngau_basicdogmeme-01.webp",
        ) == "" &&
            StickerStore.bundledPackOf(
                "pack30_cuoi_boysclub-05.webp",
            ) == "",
    )
    check(
        "file hai bo bi xoa khong phai bundled hop le",
        !StickerStore.isBundledName(
            "pack30_ngau_basicdogmeme-01.webp",
        ) && !StickerStore.isBundledName(
            "pack30_cuoi_boysclub-05.webp",
        ) && StickerStore.isRemovedBundledName(
            "pack30_anuong_basicdogmeme-27.webp",
        ) && StickerStore.isRemovedBundledName(
            "pack30_ngu_boysclub-10.webp",
        ),
    )
    // Bộ khác nguyên vẹn: tên bộ + file hợp lệ như cũ.
    check(
        "bo khac nguyen ven",
        StickerStore.bundledPackOf(
            "pack30_cuoi_lolanimals-01.webp",
        ) == "lolanimals" &&
            StickerStore.isBundledName(
                "pack30_cuoi_lolanimals-01.webp",
            ) &&
            StickerStore.BUNDLED_PACK_LABELS["lolanimals"] ==
            "LolAnimals" &&
            StickerStore.BUNDLED_PACK_LABELS["meowlish-ai"] ==
            "Meowlish AI",
    )
    // Sticker tải thêm/nhập trùng tên nguồn không bị chặn nhầm:
    // chỉ file đóng gói pack30_ mới thuộc diện xóa.
    check(
        "packdl va import khong bi chan nham",
        !StickerStore.isRemovedBundledName(
            "packdl_cuoi_basicdogmeme-01.webp",
        ) && StickerStore.bundledPackOf(
            "packdl_cuoi_boysclub-05.webp",
        ) == "",
    )

    println("checks=$passed failures=$failed")
    if (failed > 0) exitProcess(1)
}
