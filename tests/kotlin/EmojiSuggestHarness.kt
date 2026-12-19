import com.meowlish.stickerkeyboard.EmojiCatalog
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Base64
import java.util.zip.ZipInputStream

/**
 * Harness audit v3.0 F1: gợi ý sticker theo emoji phải hiện cả
 * bộ tải thêm (packdl_) lẫn đóng gói (pack30_) trong 24 ô.
 * Dùng tên file thật: 807 đóng gói từ sticker-pack-v30/
 * manifest.json + 779 tải thêm (15 bộ, gồm Cinnamoroll) từ các zip.b64 trong sticker-packs,
 * xếp đóng gói trước đúng loadStickerTabItems(), lọc bằng
 * EmojiCatalog.matchesSticker thật cho emoji đại diện đủ 14
 * biểu cảm. Trước sửa take(24) cho 0 sticker tải thêm ở cả 14;
 * sau sửa xen kẽ phải ra 12 tải thêm + 12 đóng gói mỗi biểu cảm
 * (mọi biểu cảm đều khớp >=24 đóng gói và >=13 tải thêm).
 * Biên dịch cùng EmojiCatalog.kt rồi chạy:
 *   java EmojiSuggestHarness <thư mục project>
 */
object EmojiSuggestHarness {
    private var failures = 0

    private fun check(name: String, cond: Boolean) {
        println((if (cond) "PASS " else "FAIL ") + name)
        if (!cond) failures++
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val root = File(args[0])
        val manifest = File(root, "sticker-pack-v30/manifest.json")
            .readText()
        val bundled = Regex(""""file":\s*"(pack30_[^"]+)"""")
            .findAll(manifest).map { it.groupValues[1] }.toList()
        val catalog = File(root, "sticker-packs/catalog.json")
            .readText()
        val downloaded = mutableListOf<String>()
        for (m in Regex(""""file":\s*"([^"]+\.zip\.b64)"""")
            .findAll(catalog)) {
            val b64 = File(root, "sticker-packs/" + m.groupValues[1])
                .readBytes()
            val zipBytes = Base64.getMimeDecoder().decode(b64)
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.name.endsWith(".webp")) {
                        downloaded.add(entry.name)
                    }
                }
            }
        }
        check("807 đóng gói thật", bundled.size == 807)
        check("779 tải thêm thật", downloaded.size == 779)
        check(
            "gợi ý không còn sticker Basic Dog Meme/BoysClub",
            bundled.none {
                "_basicdogmeme-" in it || "_boysclub-" in it
            },
        )

        // Emoji đại diện 14 biểu cảm (dethuong/chu đi qua từ khóa
        // danh mục animals/symbols, còn lại qua nhóm emoji riêng).
        val reps = linkedMapOf(
            "cuoi" to "😂", "dethuong" to "🐰", "yeu" to "❤️",
            "buon" to "😢", "gian" to "😡", "soc" to "😱",
            "ngu" to "😴", "nghi" to "🤔", "ngau" to "😎",
            "chao" to "👋", "anuong" to "🍔", "dilam" to "💻",
            "chucmung" to "🎉", "chu" to "💯",
        )
        // Thứ tự đúng loadStickerTabItems: đóng gói trước, tải sau.
        val all = bundled + downloaded
        for ((emotion, emoji) in reps) {
            val matched = all.filter {
                EmojiCatalog.matchesSticker(it, emoji)
            }
            val matchedDl = matched.filter {
                it.startsWith("packdl_")
            }
            val oldDl = matched.take(24).count {
                it.startsWith("packdl_")
            }
            val related = EmojiCatalog.interleaveSuggestions(
                matched, 24,
            ) { it.startsWith("packdl_") }
            val dlIn = related.count { it.startsWith("packdl_") }
            println(
                "INFO $emotion $emoji khớp đóng gói=" +
                    "${matched.size - matchedDl.size} tải=" +
                    "${matchedDl.size} take24_cũ_tải=$oldDl " +
                    "gợi_ý_tải=$dlIn/24",
            )
            check(
                "$emotion gợi ý 24 ô, 12 tải + 12 đóng gói",
                related.size == 24 && dlIn == 12,
            )
            check(
                "$emotion gợi ý không trùng, tải thêm đứng đầu",
                related.distinct().size == 24 &&
                    related.first().startsWith("packdl_"),
            )
            check(
                "$emotion giữ thứ tự trong từng nguồn",
                related.filter { it.startsWith("packdl_") } ==
                    matchedDl.take(12) &&
                    related.filter { !it.startsWith("packdl_") } ==
                    matched.filter { !it.startsWith("packdl_") }
                        .take(12),
            )
        }

        // Ca biên: chưa tải bộ nào / tải ít / đóng gói ít / rỗng.
        val onlyBundled = (1..100).map { "pack30_cuoi_$it.webp" }
        check(
            "chưa tải bộ: giữ nguyên 24 đóng gói đầu",
            EmojiCatalog.interleaveSuggestions(onlyBundled, 24) {
                it.startsWith("packdl_")
            } == onlyBundled.take(24),
        )
        val fewDl = onlyBundled +
            listOf("packdl_cuoi_a.webp", "packdl_cuoi_b.webp")
        val fewResult = EmojiCatalog.interleaveSuggestions(
            fewDl, 24,
        ) { it.startsWith("packdl_") }
        check(
            "tải ít (2): cả 2 lọt gợi ý, đóng gói lấp đủ 24",
            fewResult.size == 24 &&
                fewResult.count { it.startsWith("packdl_") } == 2,
        )
        val fewBundled = listOf("pack30_cuoi_a.webp") +
            (1..100).map { "packdl_cuoi_$it.webp" }
        val fewBundledResult =
            EmojiCatalog.interleaveSuggestions(fewBundled, 24) {
                it.startsWith("packdl_")
            }
        check(
            "đóng gói ít (1): tải thêm lấp đủ 24",
            fewBundledResult.size == 24 &&
                fewBundledResult.count {
                    it.startsWith("packdl_")
                } == 23,
        )
        check(
            "rỗng/trần 0",
            EmojiCatalog.interleaveSuggestions(
                emptyList<String>(), 24,
            ) { true }.isEmpty() &&
                EmojiCatalog.interleaveSuggestions(fewDl, 0) {
                    true
                }.isEmpty(),
        )

        println("EmojiSuggestHarness failures=$failures")
        if (failures > 0) kotlin.system.exitProcess(1)
    }
}
