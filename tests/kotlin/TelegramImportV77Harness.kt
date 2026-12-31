import com.meowlish.stickerkeyboard.stickers.AnimatedGifResizer
import com.meowlish.stickerkeyboard.stickers.TelegramStickerLogic

/**
 * v7.7: chuẩn hoá import Telegram — logic thuần + pipeline
 * GIF dùng cho .tgs/.webm. Chạy qua
 * tests/telegram_import_v77_test.py.
 */
private var passed = 0
private var failed = 0

private fun check(name: String, cond: Boolean, detail: String = "") {
    if (cond) {
        passed++
    } else {
        failed++
        println("FAIL $name $detail")
    }
}

private fun bytes(vararg values: Int): ByteArray =
    ByteArray(values.size) { values[it].toByte() }

private fun ascii(text: String): ByteArray =
    text.toByteArray(Charsets.US_ASCII)

fun main() {
    // Phân loại theo magic bytes, không tin cờ API.
    check(
        "tgs gzip",
        TelegramStickerLogic.classify(
            bytes(0x1F, 0x8B, 8, 0, 0, 0, 0, 0, 0, 0, 0, 0),
        ) == TelegramStickerLogic.SourceKind.TGS,
    )
    check(
        "webm ebml",
        TelegramStickerLogic.classify(
            bytes(0x1A, 0x45, 0xDF, 0xA3, 0, 0, 0, 0, 0, 0, 0, 0),
        ) == TelegramStickerLogic.SourceKind.WEBM,
    )
    val webpStatic = ascii("RIFF") + bytes(20, 0, 0, 0) +
        ascii("WEBP") + ascii("VP8L") + bytes(5, 0, 0, 0) +
        bytes(0x2F, 0, 0, 0, 0)
    check(
        "webp tinh",
        TelegramStickerLogic.classify(webpStatic) ==
            TelegramStickerLogic.SourceKind.STATIC_WEBP,
    )
    val webpAnim = ascii("RIFF") + bytes(30, 0, 0, 0) +
        ascii("WEBP") + ascii("VP8X") + bytes(10, 0, 0, 0) +
        bytes(0x02, 0, 0, 0, 0, 0, 0, 0, 0, 0)
    check(
        "webp dong",
        TelegramStickerLogic.classify(webpAnim) ==
            TelegramStickerLogic.SourceKind.ANIMATED_WEBP,
    )
    check(
        "png",
        TelegramStickerLogic.classify(
            bytes(0x89, 0x50, 0x4E, 0x47, 13, 10, 26, 10, 0, 0, 0, 0),
        ) == TelegramStickerLogic.SourceKind.STATIC_PNG,
    )
    check(
        "jpg",
        TelegramStickerLogic.classify(
            bytes(0xFF, 0xD8, 0xFF, 0xE0, 0, 0, 0, 0, 0, 0, 0, 0),
        ) == TelegramStickerLogic.SourceKind.STATIC_JPG,
    )
    check(
        "gif",
        TelegramStickerLogic.classify(
            ascii("GIF89a") + bytes(0, 2, 0, 2, 0, 0),
        ) == TelegramStickerLogic.SourceKind.ANIMATED_GIF,
    )
    check(
        "rac unknown",
        TelegramStickerLogic.classify(ByteArray(32) { 7 }) ==
            TelegramStickerLogic.SourceKind.UNKNOWN,
    )
    check(
        "ngan unknown",
        TelegramStickerLogic.classify(bytes(1, 2, 3)) ==
            TelegramStickerLogic.SourceKind.UNKNOWN,
    )

    // Kích thước tĩnh đích: giữ tỉ lệ, chuẩn 384..512.
    check(
        "512 giu nguyen",
        TelegramStickerLogic.staticTargetSize(512, 512) == null,
    )
    check(
        "384 giu nguyen",
        TelegramStickerLogic.staticTargetSize(384, 300) == null,
    )
    check(
        "512x480 giu nguyen",
        TelegramStickerLogic.staticTargetSize(512, 480) == null,
    )
    check(
        "thumbnail 320 phong 384",
        TelegramStickerLogic.staticTargetSize(320, 320) ==
            (384 to 384),
    )
    check(
        "thumbnail dong 128 phong 384",
        TelegramStickerLogic.staticTargetSize(128, 128) ==
            (384 to 384),
    )
    check(
        "emoji 100x80 phong giu ti le",
        TelegramStickerLogic.staticTargetSize(100, 80) ==
            (384 to 307),
    )
    check(
        "lon 1024x512 thu 512 giu ti le",
        TelegramStickerLogic.staticTargetSize(1024, 512) ==
            (512 to 256),
    )
    check(
        "0 khong hop le",
        TelegramStickerLogic.staticTargetSize(0, 512) == null,
    )

    // Hạng chất lượng nhập lại.
    check(
        "gif tot hon fallback",
        TelegramStickerLogic.qualityRank("animated-gif") >
            TelegramStickerLogic.qualityRank("static-fallback"),
    )
    check(
        "goc tot hon normalized",
        TelegramStickerLogic.qualityRank("static-original") >
            TelegramStickerLogic.qualityRank("static-normalized"),
    )
    check(
        "normalized tot hon fallback",
        TelegramStickerLogic.qualityRank("static-normalized") >
            TelegramStickerLogic.qualityRank("static-fallback"),
    )

    // Tên file + khóa thứ tự panel.
    val name = TelegramStickerLogic.fileName(
        "abc123", 27, "deadbeef", "webp",
    )
    check("ten file", name == "tg_abc123_027_deadbeef.webp", name)
    check(
        "orderKey",
        TelegramStickerLogic.orderKey(name) == ("abc123" to 27),
    )
    check(
        "orderKey file thuong null",
        TelegramStickerLogic.orderKey("imp_123_0_abcd.webp") == null,
    )
    check(
        "orderKey zip null",
        TelegramStickerLogic.orderKey("mofusand-01.png") == null,
    )
    // Thứ tự bộ: vị trí tăng dần, không đảo mtime.
    val names = listOf(120, 1, 27, 3).map {
        TelegramStickerLogic.fileName("abc123", it, "deadbeef", "gif")
    }
    val sorted = names.sortedBy {
        TelegramStickerLogic.orderKey(it)?.second ?: Int.MAX_VALUE
    }
    check(
        "sap dung thu tu bo",
        sorted.map {
            TelegramStickerLogic.orderKey(it)?.second
        } == listOf(1, 3, 27, 120),
    )

    // Pipeline GIF cho frame WebM mô phỏng: nền đen (vùng
    // trong suốt bị giải mã thành đen) + chủ thể màu di
    // chuyển -> GIF động, nền thành trong suốt.
    val w = 64
    val h = 64
    fun frame(cx: Int, bg: Int, subject: Int): IntArray {
        val pixels = IntArray(w * h) { bg }
        for (y in 16 until 48) {
            for (x in cx until cx + 24) {
                pixels[y * w + x] = subject
            }
        }
        return pixels
    }
    val black = (0xFF shl 24)
    val red = (0xFF shl 24) or (0xE0 shl 16) or 0x30
    val frames = (0 until 6).map {
        AnimatedGifResizer.FrameInput(
            frame(8 + it * 4, black, red), 66,
        )
    }
    val gif = AnimatedGifResizer.encodeFrames(
        frames, w, h, targetMaxPx = 256,
    )
    check("webm frame -> gif", gif != null)
    if (gif != null) {
        check("gif loop vo han", gif.loopCount == 0)
        check("gif nhieu frame", gif.frameCount >= 2)
        check(
            "nen den thanh trong suot",
            gif.transparentFraction > 0.3,
            "fraction=${gif.transparentFraction}",
        )
        check(
            "gif header",
            String(gif.bytes, 0, 6, Charsets.US_ASCII)
                .startsWith("GIF8"),
        )
    }
    // Video đục full-bleed: cấm tách nền thì nền đen thật
    // được giữ nguyên, không bị flood thành trong suốt.
    val opaqueGif = AnimatedGifResizer.encodeFrames(
        frames, w, h, targetMaxPx = 256,
        removeBackground = false,
    )
    check("opaque gif", opaqueGif != null)
    if (opaqueGif != null) {
        check(
            "cam tach nen giu duc",
            opaqueGif.transparentFraction < 0.01,
            "fraction=${opaqueGif.transparentFraction}",
        )
        check(
            "opaque khong backgroundRemoved",
            !opaqueGif.backgroundRemoved,
        )
    }
    // Frame alpha thật (TGS): giữ trong suốt.
    val alphaFrames = (0 until 6).map {
        AnimatedGifResizer.FrameInput(
            frame(8 + it * 4, 0, red), 50,
        )
    }
    val alphaGif = AnimatedGifResizer.encodeFrames(
        alphaFrames, w, h, targetMaxPx = 256,
    )
    check(
        "tgs alpha giu trong suot",
        alphaGif != null && alphaGif.transparentFraction > 0.3,
    )

    println("telegram import v7.7 harness: $passed pass, $failed fail")
    if (failed > 0) kotlin.system.exitProcess(1)
}
