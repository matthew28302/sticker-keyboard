// Harness Kotlin thật v3.9: gợi ý sticker đúng chủ đề emoji
// (😋 ăn ngon -> anuong/yummy, khớp đúng đoạn biểu cảm, độ phủ
// toàn catalog). Biên dịch cùng EmojiCatalog.kt bằng
// kotlin-compiler-embeddable 1.9.22 + JDK 17 rồi chạy main.
import com.meowlish.stickerkeyboard.EmojiCatalog
fun main() {
    var checks = 0; var failures = 0
    fun check(name: String, cond: Boolean) {
        checks++; if (!cond) { failures++; println("FAIL $name") }
    }
    check("yum anuong", EmojiCatalog.stickerKeywords("😋") == listOf("anuong"))
    check("yum query", EmojiCatalog.klipyQuery("😋") == "yummy delicious food")
    check("drool anuong", EmojiCatalog.stickerKeywords("🤤") == listOf("anuong"))
    check("tongue cuoi", EmojiCatalog.stickerKeywords("😛") == listOf("cuoi"))
    check("match anuong", EmojiCatalog.matchesSticker("pack30_anuong_meo-an-mi.webp", "😋"))
    check("no match cuoi", !EmojiCatalog.matchesSticker("pack30_cuoi_meo-cuoi.webp", "😋"))
    check("dl match", EmojiCatalog.matchesSticker("packdl_anuong_x.webp", "🍔"))
    check("substring no match", !EmojiCatalog.matchesSticker("pack30_cuoi_cheems-om.webp", "🥰"))
    check("rank primary", EmojiCatalog.suggestionRank("pack30_yeu_a.webp", "🥰") == 0)
    check("rank secondary", EmojiCatalog.suggestionRank("pack30_dethuong_a.webp", "🥰") == 1)
    val all = EmojiCatalog.CATEGORIES.flatMap { it.emojis }.toSet()
    check("coverage", all.all { EmojiCatalog.stickerKeywords(it).isNotEmpty() })
    check("food anuong", EmojiCatalog.category("food").emojis
        .filter { it != "🎂" }
        .all { EmojiCatalog.stickerKeywords(it).first() == "anuong" })
    println("checks=$checks failures=$failures emoji=${all.size}")
    if (failures > 0) kotlin.system.exitProcess(1)
}
