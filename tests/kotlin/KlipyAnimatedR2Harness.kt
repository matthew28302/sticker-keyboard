import android.content.Context
import com.meowlish.stickerkeyboard.stickers.KlipyClient
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.Base64
import kotlin.system.exitProcess

/**
 * Harness Kotlin thật R2 v3.4 (KLIPY mất chuyển động im lặng):
 * gọi thẳng KlipyClient.prepareForSend với file GIF/WebP động
 * thật đặt sẵn trong cache KLIPY (đường cache-hit thật của
 * downloadFormatToCache: isCacheUsable kiểm trailer/RIFF rồi
 * dùng file; GIF tự encode trong file này, WebP động lossless
 * sinh bằng PIL nhúng base64). Format lỗi mô phỏng bằng URL
 * file:// không cast được HttpURLConnection nên tải thất bại
 * ngay như lỗi mạng/404 ở tầng chọn format. Không dùng server
 * HTTP local vì loopback của JVM bị chặn trong môi trường
 * kiểm chứng này (kết nối treo, request không tới server).
 *
 * Ca chặn của tester (non-WhatsApp, WebP động vào Telegram/
 * Messenger chỉ hiện một khung):
 * 1. tinygif thiếu/lỗi + tinywebp động + gif thường động
 *    -> phải trả gif thường chờ thu 240, không trả tinywebp.
 * 2. không tiny + gif thường quá khổ + webp động
 *    -> gif chờ thu 240 thắng webp.
 * 3. tinygif >240 + tinywebp động -> tinygif chờ thu 240.
 * Kèm: WhatsApp giữ tinywebp trước; GIF lỗi hẳn mới rơi
 * tinywebp; GIF app không nhận MIME thì tinywebp được trả;
 * không format nào được nhận thì clipboard fallback là GIF.
 *
 * Biên dịch (JDK 17 + kotlin-compiler-embeddable 1.9.22):
 * KlipyClient/AnimatedImage/MediaMime/StickerSendPlanner +
 * tests/kotlin/stubs/ContextStub.kt + JsonStub.kt + file này,
 * KHÔNG kèm android.jar (stub thay Context/org.json).
 */
object KlipyAnimatedR2Harness {
    private var failures = 0
    private var checks = 0
    private fun check(name: String, cond: Boolean) {
        checks++
        println((if (cond) "PASS " else "FAIL ") + name)
        if (!cond) failures++
    }

    private class TestContext(dir: File) : Context() {
        override val cacheDir: File = dir
    }

    // ---------- GIF động thật (clear trước mỗi pixel) ----------

    private fun makeGif(size: Int, frames: Int = 3): ByteArray {
        val out = ByteArrayOutputStream()
        fun u16(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
        }
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        u16(size)
        u16(size)
        out.write(0xF1) // GCT 4 màu
        out.write(0)
        out.write(0)
        // 0 trong suốt, 1 đỏ, 2 trắng, 3 tối
        for (c in arrayOf(
            intArrayOf(0, 0, 0), intArrayOf(214, 60, 50),
            intArrayOf(255, 255, 255), intArrayOf(30, 30, 40),
        )) {
            out.write(c[0]); out.write(c[1]); out.write(c[2])
        }
        out.write(0x21); out.write(0xFF); out.write(11)
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(3); out.write(1); u16(0); out.write(0)
        for (frame in 0 until frames) {
            out.write(0x21); out.write(0xF9); out.write(4)
            out.write((2 shl 2) or 0x01)
            u16(8)
            out.write(0)
            out.write(0)
            out.write(0x2C)
            u16(0); u16(0); u16(size); u16(size)
            out.write(0)
            out.write(2) // LZW min code size, code cố định 3 bit
            val data = ByteArrayOutputStream()
            var bitBuffer = 0
            var bitCount = 0
            fun emit(code: Int) {
                bitBuffer = bitBuffer or (code shl bitCount)
                bitCount += 3
                while (bitCount >= 8) {
                    data.write(bitBuffer and 0xFF)
                    bitBuffer = bitBuffer ushr 8
                    bitCount -= 8
                }
            }
            val r = size / 4
            val cx = size / 2 + frame * 4
            for (y in 0 until size) {
                for (x in 0 until size) {
                    val dx = x - cx
                    val dy = y - size / 2
                    emit(4) // clear
                    emit(if (dx * dx + dy * dy <= r * r) 1 else 0)
                }
            }
            emit(5) // eoi
            if (bitCount > 0) data.write(bitBuffer and 0xFF)
            val compressed = data.toByteArray()
            var offset = 0
            while (offset < compressed.size) {
                val chunk = minOf(255, compressed.size - offset)
                out.write(chunk)
                out.write(compressed, offset, chunk)
                offset += chunk
            }
            out.write(0)
        }
        out.write(0x3B)
        return out.toByteArray()
    }

    // WebP động lossless 220x220 / 512x512, 3 frame, đĩa đỏ
    // trên nền trong suốt (sinh bằng PIL, nhúng base64).
    private val tinyWebpAnimated: ByteArray = Base64.getDecoder().decode(
        "UklGRqIDAABXRUJQVlA4WAoAAAASAAAA2wAA2wAAQU5JTQYAAAAAAAAAAABBTk1GIgEAABsAABsAAG8AAG8AAFAAAA" +
        "NWUDhMCQEAAC9vwBsQDzA8Yz0y8x/wcBPbtqsccokEpCANpCEFCZSZO9x/7jn83Eb0n5HbtpGMzikLEE3j/gEAAAAA" +
        "AAAAviG/W8RBKSJiUb9ro33VvdFRZeepyecgrUSEAiIiA2/WSU1Jk5ZMmXip2hEcViIqlaWwVJZCwYOYcC/RinqJVt" +
        "RLtHIq5Ao9GlqMTUOLsZ0IgYBACAQEpwaIROKUeCQgp8QjATklLInLKdFJeO2UICXKLpXIJfT+9Ps5+syDhvI/+rsN" +
        "Xd63dre23W1vtyXttqvVVrr9bbfpzhOcX7RzFudBzp+Mdzlfc57n/NB5pfNR57HGf503O992nm783r0F7p1wb4h5X/" +
        "55ewAAQU5NRiIBAAAfAAAbAABvAABvAABQAAABVlA4TAkBAAAvb8AbEA8wPGM9MvMf8HAT27arHHKJBKQgDaQhBQmU" +
        "mTvcf+45/NxG9J+R27aRjM4pCxBN4/4BAAAAAAAAAL4hv1vEQSkiYlG/a6N91b3RUWXnqcnnIK1EhAIiIgNv1klNSZ" +
        "OWTJl4qdoRHFYiKpWlsFSWQsGDmHAv0Yp6iVbUS7RyKuQKPRpajE1Di7GdCIGAQAgEBKcGiETilHgkIKfEIwE5JSyJ" +
        "yynRSXjtlCAlyi6VyCX0/vT7OfrMg4byP/q7DV3et3a3tt1tb7cl7bar1Va6/W236c4TnF+0cxbnQc6fjHc5X3Oe5/" +
        "zQeaXzUeexxn+dNzvfdp5u/N69Be6dcG+IeV/+eXsAAEFOTUYiAQAAIwAAGwAAbwAAbwAAUAAAAFZQOEwJAQAAL2/A" +
        "GxAPMDxjPTLzH/BwE9u2qxxyiQSkIA2kIQUJlJk73H/uOfzcRvSfkdu2kYzOKQsQTeP+AQAAAAAAAAC+Ib9bxEEpIm" +
        "JRv2ujfdW90VFl56nJ5yCtRIQCIiIDb9ZJTUmTlkyZeKnaERxWIiqVpbBUlkLBg5hwL9GKeolW1Eu0cirkCj0aWoxN" +
        "Q4uxnQiBgEAIBASnBohE4pR4JCCnxCMBOSUsicsp0Ul47ZQgJcoulcgl9P70+zn6zIOG8j/6uw1d3rd2t7bdbW+3Je" +
        "22q9VWuv1tt+nOE5xftHMW50HOn4x3OV9znuf80Hml81HnscZ/nTc733aebvzevQXunXBviHlf/nl7AAA=",
    )

    private val webpAnimated512: ByteArray = Base64.getDecoder().decode(
        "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",
    )

    @JvmStatic
    fun main(args: Array<String>) {
        val telegram = "org.telegram.messenger"
        val messenger = "com.facebook.orca"
        val whatsapp = "com.whatsapp"
        val supportedAll = arrayOf("image/gif", "image/webp", "image/png")
        var caseNo = 0

        // seed: format key -> byte file đặt sẵn cache (cache-hit
        // thật); urlKeys: format có URL (thiếu seed + có URL =
        // tải lỗi). Format không có URL = KLIPY không trả.
        fun run(
            name: String,
            target: String,
            supported: Array<String>?,
            seed: Map<String, ByteArray>,
            urlKeys: Set<String>,
        ): KlipyClient.PreparedSticker? {
            caseNo++
            val id = "r2case$caseNo"
            val cacheDir = Files.createTempDirectory(
                "klipy-r2-$caseNo-",
            ).toFile()
            val klipyDir = File(cacheDir, "klipy").apply { mkdirs() }
            for ((key, bytes) in seed) {
                val ext = if (key.contains("gif")) "gif" else "webp"
                File(klipyDir, "${id}_$key.$ext").writeBytes(bytes)
            }
            fun url(key: String): String? = if (key in urlKeys) {
                if (key in seed) {
                    "https://example.invalid/$key"
                } else {
                    // Tải lỗi ngay (không phải HttpURLConnection),
                    // như 404/lỗi mạng ở tầng chọn format.
                    "file:///nonexistent-$key"
                }
            } else {
                null
            }
            val result = KlipyClient.KlipyResult(
                id = id,
                webpUrl = url("webp"),
                gifUrl = url("gif"),
                thumbUrl = "https://example.invalid/thumb",
                tinyWebpUrl = url("tinywebp"),
                tinyGifUrl = url("tinygif"),
            )
            val prepared = KlipyClient.prepareForSend(
                TestContext(cacheDir), result, target, supported,
            )
            println(
                "  $name -> mime=${prepared?.mimeType} " +
                    "animated=${prepared?.animated} " +
                    "size=${prepared?.width}x${prepared?.height} " +
                    "needsResize=${prepared?.needsResize} " +
                    "staticFallback=${prepared?.staticFallback} " +
                    "file=${prepared?.file?.name}",
            )
            return prepared
        }

        val gif800 = makeGif(800)
        val allKeys = setOf("tinygif", "tinywebp", "gif", "webp")

        // Ca 1a: tinygif thiếu + tinywebp động + gif 800 động.
        var prepared = run(
            "R2-1a tinygif thiếu", telegram, supportedAll,
            seed = mapOf(
                "tinywebp" to tinyWebpAnimated,
                "gif" to gif800,
                "webp" to webpAnimated512,
            ),
            urlKeys = setOf("tinywebp", "gif", "webp"),
        )
        check(
            "R2-1a trả gif 800 chờ thu 240, không tinywebp",
            prepared?.mimeType == "image/gif" &&
                prepared.animated && prepared.width == 800 &&
                prepared.needsResize,
        )

        // Ca 1b: tinygif lỗi tải + tinywebp động + gif 800 động.
        prepared = run(
            "R2-1b tinygif lỗi", messenger, supportedAll,
            seed = mapOf(
                "tinywebp" to tinyWebpAnimated,
                "gif" to gif800,
                "webp" to webpAnimated512,
            ),
            urlKeys = allKeys,
        )
        check(
            "R2-1b trả gif 800 chờ thu 240, không tinywebp",
            prepared?.mimeType == "image/gif" &&
                prepared.animated && prepared.width == 800 &&
                prepared.needsResize,
        )

        // Ca 2: không tiny + gif 800 quá khổ + webp 512 động.
        prepared = run(
            "R2-2 không tiny", telegram, supportedAll,
            seed = mapOf(
                "gif" to gif800,
                "webp" to webpAnimated512,
            ),
            urlKeys = setOf("gif", "webp"),
        )
        check(
            "R2-2 gif quá khổ chờ thu thắng webp động",
            prepared?.mimeType == "image/gif" &&
                prepared.animated && prepared.width == 800 &&
                prepared.needsResize,
        )

        // Ca 3: tinygif 300 (>240) + tinywebp động + gif/webp.
        prepared = run(
            "R2-3 tinygif 300", telegram, supportedAll,
            seed = mapOf(
                "tinygif" to makeGif(300),
                "tinywebp" to tinyWebpAnimated,
                "gif" to gif800,
                "webp" to webpAnimated512,
            ),
            urlKeys = allKeys,
        )
        check(
            "R2-3 tinygif 300 chờ thu 240 thắng tinywebp",
            prepared?.mimeType == "image/gif" &&
                prepared.animated && prepared.width == 300 &&
                prepared.needsResize,
        )

        // WhatsApp giữ nguyên: tinywebp động trước.
        prepared = run(
            "WhatsApp tinywebp trước", whatsapp,
            arrayOf("image/webp.wasticker", "image/gif", "image/png"),
            seed = mapOf(
                "tinygif" to makeGif(220),
                "tinywebp" to tinyWebpAnimated,
                "gif" to gif800,
                "webp" to webpAnimated512,
            ),
            urlKeys = allKeys,
        )
        check(
            "WhatsApp vẫn trả tinywebp động 220",
            prepared?.mimeType == "image/webp" &&
                prepared.animated && prepared.width == 220 &&
                !prepared.needsResize,
        )

        // GIF lỗi hẳn (tinygif thiếu, gif tải lỗi): tinywebp là
        // bản động duy nhất còn lại sau khi đã thử GIF.
        prepared = run(
            "GIF lỗi hẳn rơi tinywebp", telegram, supportedAll,
            seed = mapOf(
                "tinywebp" to tinyWebpAnimated,
                "webp" to webpAnimated512,
            ),
            urlKeys = setOf("tinywebp", "gif", "webp"),
        )
        check(
            "GIF đã thử và lỗi mới trả tinywebp",
            prepared?.mimeType == "image/webp" &&
                prepared.animated && prepared.width == 220,
        )

        // App không nhận GIF: tinywebp được trả, không chờ GIF
        // không dùng được.
        prepared = run(
            "app không nhận GIF", telegram,
            arrayOf("image/webp", "image/png"),
            seed = mapOf(
                "tinywebp" to tinyWebpAnimated,
                "gif" to gif800,
                "webp" to webpAnimated512,
            ),
            urlKeys = setOf("tinywebp", "gif", "webp"),
        )
        check(
            "GIF không được nhận MIME thì trả tinywebp",
            prepared?.mimeType == "image/webp" &&
                prepared.animated && prepared.width == 220,
        )

        // Không format động nào được nhận: bản clipboard
        // fallback phải là GIF (animatedMimeRank), không WebP.
        prepared = run(
            "clipboard fallback GIF", telegram,
            arrayOf("image/png"),
            seed = mapOf(
                "tinywebp" to tinyWebpAnimated,
                "gif" to gif800,
                "webp" to webpAnimated512,
            ),
            urlKeys = setOf("tinywebp", "gif", "webp"),
        )
        check(
            "không MIME động được nhận: fallback GIF 800",
            prepared?.mimeType == "image/gif" &&
                prepared.animated && prepared.width == 800,
        )

        // Tinygif tĩnh + tinywebp động + gif thường động:
        // vẫn chờ GIF, không trả tinywebp một khung.
        prepared = run(
            "tinygif tĩnh + tinywebp động", telegram, supportedAll,
            seed = mapOf(
                "tinygif" to makeGif(220, frames = 1),
                "tinywebp" to tinyWebpAnimated,
                "gif" to gif800,
                "webp" to webpAnimated512,
            ),
            urlKeys = allKeys,
        )
        check(
            "tinygif tĩnh vẫn trả gif 800 chờ thu",
            prepared?.mimeType == "image/gif" &&
                prepared.animated && prepared.width == 800 &&
                prepared.needsResize,
        )

        // Tinygif lý tưởng 220 vẫn gửi thẳng.
        prepared = run(
            "tinygif 220 lý tưởng", telegram, supportedAll,
            seed = mapOf(
                "tinygif" to makeGif(220),
                "tinywebp" to tinyWebpAnimated,
                "gif" to gif800,
                "webp" to webpAnimated512,
            ),
            urlKeys = allKeys,
        )
        check(
            "tinygif 220 động gửi thẳng không thu",
            prepared?.mimeType == "image/gif" &&
                prepared.animated && prepared.width == 220 &&
                !prepared.needsResize,
        )

        println("KlipyAnimatedR2Harness checks=$checks failures=$failures")
        if (failures > 0) exitProcess(1)
    }
}
