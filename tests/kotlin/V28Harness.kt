import com.meowlish.stickerkeyboard.EmojiCatalog
import com.meowlish.stickerkeyboard.stickers.MediaMime
import com.meowlish.stickerkeyboard.stickers.StickerSendPlanner
import com.meowlish.stickerkeyboard.telex.TelexEngine

/** Harness Kotlin thật v2.8: kéo dài sau dấu + planner GIF + emoji. */
fun main() {
    var pass = 0
    var fail = 0
    fun check(name: String, got: Any?, want: Any?) {
        if (got == want) pass++ else {
            fail++
            println("FAIL $name: got=$got want=$want")
        }
    }
    TelexEngine.warmUp()
    val composeCases = mapOf(
        "meof" to "mèo", "meofo" to "mèoo", "meofoo" to "mèooo",
        "meofooo" to "mèoooo", "meooof" to "mèooo", "mefooo" to "mèooo",
        "cuowifii" to "cườiii", "cuowiiif" to "cườiii",
        "depjpp" to "dẹppp", "depppj" to "dẹppp", "tamsmm" to "támmm",
        "casaa" to "cáaa", "chusuu" to "chúuu", "casa" to "casa",
        "sara" to "sara", "info" to "info", "laura" to "laura",
        "vertex" to "vertex", "tourism" to "tourism",
        "artist" to "artist", "chest" to "chest", "list" to "list",
        "phism" to "phím", "meoooff" to "meooof",
    )
    for ((raw, want) in composeCases) {
        check("compose $raw", TelexEngine.compose(raw), want)
    }
    check("backspace meofoo",
        TelexEngine.compose(TelexEngine.backspace("meofoo")), "mèoo")
    check("removeTone meofoo", TelexEngine.removeTone("meofoo"), "meooo")

    fun cand(id: String, mime: String, anim: Boolean, dim: Int) =
        StickerSendPlanner.Candidate(id, mime, anim, dim, dim)
    val both = listOf(
        cand("gif", "image/gif", true, 480),
        cand("webp", "image/webp", true, 320),
    )
    check("Telegram webp động",
        StickerSendPlanner.choose(
            "org.telegram.messenger",
            arrayOf("image/webp", "image/gif"), both,
        )?.candidate?.id, "webp")
    check("Messenger gif động",
        StickerSendPlanner.choose(
            "com.facebook.orca",
            arrayOf("image/webp", "image/gif"), both,
        )?.candidate?.id, "gif")
    check("Messenger Lite gif động",
        StickerSendPlanner.choose(
            "com.facebook.mlite",
            arrayOf("image/webp", "image/gif"), both,
        )?.candidate?.id, "gif")
    check("Zalo webp động",
        StickerSendPlanner.choose(
            "com.zing.zalo",
            arrayOf("image/webp", "image/gif"), both,
        )?.candidate?.id, "webp")
    check("không video",
        StickerSendPlanner.choose(
            "org.telegram.messenger",
            arrayOf("video/mp4", "image/webp"),
            listOf(cand("mp4", "video/mp4", true, 320),
                cand("webp", "image/webp", true, 512)),
        )?.candidate?.id, "webp")
    check("candidatesForAnimated video rỗng",
        MediaMime.candidatesForAnimated("video/mp4", "com.zing.zalo"),
        emptyList<String>())

    check("10 danh mục", EmojiCatalog.CATEGORIES.size, 10)
    check("recent dedupe",
        EmojiCatalog.addRecent(listOf("😭", "😂"), "😂"),
        listOf("😂", "😭"))
    check("gợi ý 😂 khớp sticker cười",
        EmojiCatalog.matchesSticker("pack28_meme_pepe-cuoi-deu.webp", "😂"),
        true)
    check("gợi ý 😭 khớp sticker khóc",
        EmojiCatalog.matchesSticker("pack28_meme_apu-khoc.webp", "😭"),
        true)
    check("klipy query 😂", EmojiCatalog.klipyQuery("😂"), "laughing funny")
    check("emoji tổng >= 600",
        EmojiCatalog.CATEGORIES.sumOf { it.emojis.size } >= 600, true)

    println("V28Harness: $pass pass, $fail fail")
    if (fail > 0) kotlin.system.exitProcess(1)
}
