import com.meowlish.stickerkeyboard.stickers.AnimatedGifResizer
import com.meowlish.stickerkeyboard.stickers.AnimatedImage
import com.meowlish.stickerkeyboard.stickers.StickerSendPlanner
import com.meowlish.stickerkeyboard.telex.TelexEngine
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import javax.imageio.ImageTypeSpecifier
import javax.imageio.metadata.IIOMetadataNode
import kotlin.math.abs
import kotlin.random.Random

/**
 * Harness audit cuối v2.9 (coder sửa 4 cụm chặn):
 * 1. Gõ nhanh đoạn audit tester 117 từ (soos=số) + đoạn dài khác
 *    87 từ + đoạn re-audit tester 112 từ (tawts mays. = tắt máy.),
 *    mô phỏng ~80 từ/phút jitter + rollover, TelexEngine thật,
 *    đường chốt token như Service. Kỳ vọng 0 lỗi ký tự.
 * 2. Planner kích thước gửi ra từng app đích (Zalo/Messenger/
 *    Telegram/WhatsApp): trần cứng 512 trước MIME, Zalo <=384.
 * 3. GIF động re-encode giữ tỉ lệ về cạnh đích (v3.4: gửi đi
 *    240), giữ frame/loop/alpha, trong trần mềm byte; GIF nhỏ
 *    220 trong suốt giữ nguyên byte, nền đục đồng nhất tách nền.
 *
 * Chạy: biên dịch cùng TelexEngine+MediaMime+
 * StickerSendPlanner+AnimatedImage+AnimatedGifResizer rồi chạy main.
 */
object AuditV29FinalHarness {
    private var failures = 0

    private fun check(name: String, cond: Boolean) {
        println((if (cond) "PASS " else "FAIL ") + name)
        if (!cond) failures++
    }

    private fun levenshtein(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                cur[j] = minOf(
                    prev[j] + 1, cur[j - 1] + 1,
                    prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1,
                )
            }
            prev = cur
        }
        return prev[b.length]
    }

    private fun typeFast(
        label: String, target: String, keys: String, seed: Int,
    ) {
        val words = target.split(' ').size
        val totalMs = words / 80.0 * 60_000.0
        val meanIntervalMs = totalMs / keys.length
        val random = Random(seed)
        var rollover = 0
        var simulatedMs = 0.0
        val out = StringBuilder()
        val buffer = StringBuilder()
        fun commitBuffer() {
            if (buffer.isNotEmpty()) {
                out.append(TelexEngine.compose(buffer.toString()))
                buffer.setLength(0)
            }
        }
        for (key in keys) {
            val interval = maxOf(
                25.0, meanIntervalMs * (0.65 + random.nextDouble() * 0.7),
            )
            simulatedMs += interval
            if (interval < 90.0 && random.nextDouble() < 0.5) rollover++
            if (key.isLetter()) {
                buffer.append(key)
            } else {
                commitBuffer()
                out.append(key)
            }
        }
        commitBuffer()
        val result = out.toString()
        val errors = levenshtein(target, result)
        val wpm = words / (simulatedMs / 60_000.0)
        println(
            "$label words=$words keys=${keys.length} " +
                "wpm=${"%.1f".format(wpm)} rolloverKeys=$rollover " +
                "charErrors=$errors exact=${result == target}",
        )
        if (result != target) println("$label result=$result")
        check("$label 0 lỗi ký tự", errors == 0 && result == target)
        check("$label tốc độ ~80 từ/phút", abs(wpm - 80.0) < 8.0)
    }

    private fun candidate(
        id: String, mime: String, w: Int, h: Int,
        bytes: Long = 0, animated: Boolean = true,
    ) = StickerSendPlanner.Candidate(id, mime, animated, w, h, bytes)

    private fun plannerCases() {
        val zalo = "com.zing.zalo"
        val messenger = "com.facebook.orca"
        val telegram = "org.telegram.messenger"
        val whatsapp = "com.whatsapp"
        val all = arrayOf("image/webp", "image/gif", "image/png")
        fun chosenId(pkg: String, vararg cands: StickerSendPlanner.Candidate) =
            StickerSendPlanner.choose(pkg, all, cands.toList())
                ?.candidate?.id
        // Ca đo audit: webp 800 + tinygif 220 ở Zalo -> bản 220.
        check(
            "Zalo webp800+tinygif220 -> tinygif220",
            chosenId(
                zalo,
                candidate("webp800", "image/webp", 800, 800),
                candidate("tinygif220", "image/gif", 220, 165),
            ) == "tinygif220",
        )
        // GIF 1024 một mình: chọn nhưng gắn needsResize, không gửi nguyên.
        val solo = StickerSendPlanner.choose(
            zalo, all,
            listOf(candidate("gif1024", "image/gif", 1024, 768)),
        )
        check(
            "Zalo gif1024 một mình needsResize",
            solo?.candidate?.id == "gif1024" && solo.needsResize,
        )
        // WebP 512 + tinywebp 220 ở Zalo -> 220 (ưu tiên <=384).
        check(
            "Zalo webp512+tinywebp220 -> tinywebp220",
            chosenId(
                zalo,
                candidate("webp512", "image/webp", 512, 512),
                candidate("tinywebp220", "image/webp", 220, 220),
            ) == "tinywebp220",
        )
        // Messenger gif800 + tinywebp220 -> tinywebp (trần cứng).
        check(
            "Messenger gif800+tinywebp220 -> tinywebp220",
            chosenId(
                messenger,
                candidate("gif800", "image/gif", 800, 600),
                candidate("tinywebp220", "image/webp", 220, 220),
            ) == "tinywebp220",
        )
        // Trong trần: MIME đúng app thắng.
        check(
            "Messenger gif480 thắng webp320",
            chosenId(
                messenger,
                candidate("gif480", "image/gif", 480, 480),
                candidate("webp320", "image/webp", 320, 320),
            ) == "gif480",
        )
        check(
            "Telegram gif480 thắng webp512 một khung (v3.4)",
            chosenId(
                telegram,
                candidate("gif480", "image/gif", 480, 480),
                candidate("webp512", "image/webp", 512, 512),
            ) == "gif480",
        )
        check(
            "WhatsApp webp512 wasticker",
            StickerSendPlanner.choose(
                whatsapp, arrayOf("image/webp.wasticker"),
                listOf(candidate("webp512", "image/webp", 512, 512)),
            )?.candidate?.id == "webp512",
        )
        // Trần mềm byte: bản 512 nặng 3MB thua bản 220 nhẹ cùng MIME.
        check(
            "Zalo webp512/3MB thua webp220/200KB",
            chosenId(
                zalo,
                candidate("webp512", "image/webp", 512, 512, 3_000_000),
                candidate("webp220", "image/webp", 220, 220, 200_000),
            ) == "webp220",
        )
        // isIdeal v3.4: GIF <=240 lý tưởng app thường, GIF 480
        // chưa; WebP 512 chỉ lý tưởng WhatsApp.
        check(
            "isIdeal GIF240=true GIF480=false WebP512 WhatsApp=true",
            StickerSendPlanner.isIdeal(
                candidate("g240", "image/gif", 240, 240), telegram,
            ) && !StickerSendPlanner.isIdeal(
                candidate("g480", "image/gif", 480, 480), telegram,
            ) && StickerSendPlanner.isIdeal(
                candidate("w512", "image/webp", 512, 512), whatsapp,
            ) && !StickerSendPlanner.isIdeal(
                candidate("w512", "image/webp", 512, 512), telegram,
            ),
        )
        check(
            "targetSidePx Zalo=384 Messenger/Telegram=512",
            StickerSendPlanner.targetSidePx(zalo) == 384 &&
                StickerSendPlanner.targetSidePx(messenger) == 512 &&
                StickerSendPlanner.targetSidePx(telegram) == 512,
        )
    }

    /** GIF động tổng hợp trong suốt, hình chữ nhật chạy ngang. */
    private fun syntheticGif(width: Int, height: Int, frames: Int): ByteArray {
        val writer = ImageIO.getImageWritersByFormatName("gif").next()
        val out = ByteArrayOutputStream()
        val ios = ImageIO.createImageOutputStream(out)
        writer.output = ios
        val params = writer.defaultWriteParam
        val type = ImageTypeSpecifier.createFromBufferedImageType(
            BufferedImage.TYPE_INT_ARGB,
        )
        val metadata = writer.getDefaultImageMetadata(type, params)
        val root = metadata.getAsTree(
            "javax_imageio_gif_image_1.0",
        ) as IIOMetadataNode
        val gce = IIOMetadataNode("GraphicControlExtension")
        gce.setAttribute("disposalMethod", "restoreToBackgroundColor")
        gce.setAttribute("userInputFlag", "FALSE")
        gce.setAttribute("transparentColorFlag", "TRUE")
        gce.setAttribute("delayTime", "10")
        gce.setAttribute("transparentColorIndex", "0")
        root.appendChild(gce)
        metadata.setFromTree("javax_imageio_gif_image_1.0", root)
        writer.prepareWriteSequence(null)
        for (frame in 0 until frames) {
            val image = BufferedImage(
                width, height, BufferedImage.TYPE_INT_ARGB,
            )
            val g = image.createGraphics()
            g.color = Color(30, 160, 120, 255)
            val rectW = width / 3
            val rectH = height / 3
            g.fillRect(
                (frame * (width - rectW) / maxOf(1, frames - 1)),
                height / 3, rectW, rectH,
            )
            g.color = Color(240, 120, 40, 255)
            g.fillOval(width / 4, height / 5, width / 5, height / 5)
            g.dispose()
            writer.writeToSequence(
                javax.imageio.IIOImage(image, null, metadata), params,
            )
        }
        writer.endWriteSequence()
        ios.close()
        writer.dispose()
        return out.toByteArray()
    }

    /** Chèn NETSCAPE2.0 loop vào GIF tổng hợp (sau header+LSD+GCT). */
    private fun withLoop(gif: ByteArray, loop: Int): ByteArray {
        val packed = gif[10].toInt() and 0xFF
        val gct = if (packed and 0x80 != 0) {
            3 * (1 shl ((packed and 0x07) + 1))
        } else {
            0
        }
        val insertAt = 13 + gct
        val ext = byteArrayOf(0x21, 0xFF.toByte(), 11) +
            "NETSCAPE2.0".toByteArray(Charsets.US_ASCII) +
            byteArrayOf(
                3, 1, (loop and 0xFF).toByte(),
                ((loop shr 8) and 0xFF).toByte(), 0,
            )
        return gif.copyOfRange(0, insertAt) + ext +
            gif.copyOfRange(insertAt, gif.size)
    }

    private fun gifCases() {
        val big = syntheticGif(1024, 768, 6)
        check(
            "GIF gốc 1024x768 động",
            AnimatedImage.dimensions(big) == (1024 to 768) &&
                AnimatedImage.isAnimated(big),
        )
        val zalo = AnimatedGifResizer.resize(big, 384)
        check(
            "GIF re-encode 384x288 giữ tỉ lệ động byte=${zalo?.bytes?.size}",
            zalo != null && zalo.width == 384 && zalo.height == 288 &&
                AnimatedImage.dimensions(zalo.bytes) == (384 to 288) &&
                AnimatedImage.isAnimated(zalo.bytes) &&
                zalo.frameCount == 6 &&
                zalo.bytes.size <= StickerSendPlanner.SOFT_MAX_BYTES,
        )
        val compact = AnimatedGifResizer.resize(big)
        check(
            "GIF gửi đi mặc định 240x180 trong suốt byte=${compact?.bytes?.size}",
            compact != null && compact.width == 240 &&
                compact.height == 180 &&
                AnimatedImage.isAnimated(compact.bytes) &&
                compact.transparentFraction >= 0.10 &&
                compact.bytes.size <= AnimatedGifResizer.MAX_OUTPUT_BYTES,
        )
        // Không phóng to file nhỏ: 220 trong suốt giữ nguyên byte.
        val small = syntheticGif(220, 165, 4)
        val smallResized = AnimatedGifResizer.resize(small)
        check(
            "GIF nhỏ 220 giữ nguyên (canvas ${smallResized?.width})",
            smallResized != null && smallResized.width == 220 &&
                smallResized.unchanged &&
                smallResized.bytes.contentEquals(small),
        )
        check(
            "bytes hỏng resize null",
            AnimatedGifResizer.resize(byteArrayOf(1, 2, 3), 384) == null,
        )
        // Loop gốc giữ nguyên: hữu hạn 3, vô hạn 0, không extension.
        val loop3 = AnimatedGifResizer.resize(withLoop(big, 3), 384)
        check(
            "GIF loop=3 giữ hữu hạn (loopCount=${loop3?.loopCount})",
            loop3 != null && loop3.loopCount == 3 &&
                String(loop3.bytes, Charsets.ISO_8859_1)
                    .contains("NETSCAPE2.0"),
        )
        val loop0 = AnimatedGifResizer.resize(withLoop(big, 0), 384)
        check(
            "GIF loop=0 giữ vô hạn",
            loop0 != null && loop0.loopCount == 0,
        )
        check(
            "GIF không loop extension giữ chạy 1 lần",
            zalo != null && zalo.loopCount == null &&
                !String(zalo.bytes, Charsets.ISO_8859_1)
                    .contains("NETSCAPE2.0"),
        )
    }

    @JvmStatic
    fun main(args: Array<String>) {
        // Họ lỗi audit + Anh thật giữ nguyên.
        val family = mapOf(
            "soos" to "số", "saas" to "sấ", "sees" to "sế",
            "saws" to "sắ", "foos" to "fố", "roos" to "rố",
            "jooj" to "jộ", "caas" to "cấ", "maas" to "mấ",
            "beef" to "bề", "door" to "dổ", "bees" to "bế",
            "java" to "java",
            "casa" to "casa", "casaa" to "cáaa",
            // Re-audit: Việt cực thường thắng phái sinh Anh.
            "mays" to "máy", "Mays" to "Máy", "MAYS" to "MÁY",
            "trais" to "trái", "vias" to "vía",
            "may" to "may", "mary" to "mary", "marys" to "marys",
            "via" to "via", "chaos" to "chaos", "hair" to "hair",
            "chair" to "chair", "vary" to "vary",
            "days" to "days", "pays" to "pays", "says" to "says",
            "meooof" to "mèooo", "online" to "online",
        )
        for ((raw, expected) in family) {
            check(
                "compose $raw -> $expected",
                TelexEngine.compose(raw) == expected,
            )
        }
        typeFast(
            "audit117",
            "Sáng nay mình dậy sớm, pha một ấm trà nóng rồi ngồi " +
                "kiểm tra lịch làm việc trong tuần. Chiều thứ sáu cả " +
                "nhóm sẽ họp trực tuyến để chốt phương án mới, ai " +
                "cũng phải chuẩn bị trước tài liệu và số liệu thật " +
                "kỹ. Ngoài trời mưa lất phất, đường phố ướt nhẹp nên " +
                "mình quyết định ở nhà, mở laptop làm việc online, " +
                "nghe nhạc nhẹ và uống thêm ly cà phê sữa đá. Tối " +
                "đến, mình dành 45 phút học tiếng Anh, đọc truyện " +
                "ngắn, ghi lại những từ khó rồi ôn tập thật chậm " +
                "rãi. Mệt thì nghỉ một chút, khoẻ rồi học tiếp, cố " +
                "lênnn nhé, đừng bỏ cuộc giữa chừng!",
            "Sangs nay minhf daayj sowms, pha mootj aams traf nongs " +
                "rooif ngooif kieemr tra lichj lamf vieecj trong " +
                "tuaanf. Chieeuf thuws saus car nhoms sex hopj truwcj " +
                "tuyeens ddeer choots phuwowng ans mowis, ai cungx " +
                "phair chuaanr bij truwowcs taif lieeuj vaf soos " +
                "lieeuj thaatj kyx. Ngoaif trowif muwa laats phaats, " +
                "dduwowngf phoos uwowts nhepj neen minhf quyeets " +
                "ddinhj owr nhaf, mowr laptop lamf vieecj online, " +
                "nghe nhacj nhej vaf uoongs theem ly caf phee suwax " +
                "ddas. Toois ddeens, minhf danhf 45 phuts hocj " +
                "tieengs Anh, ddocj truyeenj ngawns, ghi laij nhuwngx " +
                "tuwf khos rooif oon taapj thaatj chaamj raix. Meetj " +
                "thif nghir mootj chuts, khoer rooif hocj tieeps, " +
                "coos leennn nhes, dduwngf bor cuoocj giuwax chuwngf!",
            20261217,
        )
        typeFast(
            "other87",
            "Hôm nay trời đẹp quá, chúng mình đi uống cà phê ở quán " +
                "quen gần nhà nhé! Buổi chiều mình sẽ ghé siêu thị mua " +
                "ít đồ ăn, rồi về nấu cơm cho cả nhà. Đừng quên mang " +
                "theo điện thoại và sạc dự phòng, pin còn 20% thôi. " +
                "Tối nay mình học tiếng Anh online lúc 8 giờ, học xong " +
                "thì xem phim thư giãn một chút. Món này ngon quáaaa, " +
                "đẹp thật sự luônnn! Chúc bạn một ngày thật vui vẻ và " +
                "nhiều năng lượng!",
            "Hoom nay trowif ddepj quas, chungs minhf ddi uoongs caf " +
                "phee owr quans quen gaanf nhaf nhes! Buooir chieeuf " +
                "minhf sex ghes sieeu thij mua ist ddoof awn, rooif " +
                "veef naaus cowm cho car nhaf. DDuwngf queen mang theo " +
                "ddieenj thoaij vaf sacj duwj phongf, pin conf 20% " +
                "thooi. Toois nay minhf hocj tieengs Anh online lucs 8 " +
                "giowf, hocj xong thif xem phim thuw gianx mootj chuts. " +
                "Mons nayf ngon quasaaa, ddepj thaatj suwj luoonnn! " +
                "Chucs banj mootj ngayf thaatj vui ver vaf nhieeuf " +
                "nawng luwowngj!",
            20261218,
        )
        typeFast(
            "reaudit112",
            "Buổi sáng bố mẹ dậy sớm, bé ngồi ghế ăn sáng rồi kể " +
                "chuyện ở lớp. Mẹ nhớ mua sữa, cá, lá chanh và mấy " +
                "quả bơ chín. Bố mở cửa sổ, chờ xe tới rồi chở cả " +
                "nhà đi chợ gần phố. Số tiền còn lại để dành mua " +
                "sách, vở mới và một chiếc mũ đỏ cho bé. Chiều nay " +
                "trời mát, gió nhẹ, cả nhà ra bờ hồ đi dạo, uống " +
                "nước mía, ăn bánh cốm, nghe nhạc và chụp mấy tấm " +
                "hình thật đẹp. Bố mở laptop xem java, đọc email " +
                "rồi tắt máy. Tối về bé học bài, đọc thơ, rồi ngủ " +
                "sớm để mai dậy khoẻ.",
            "Buooir sangs boos mej daayj sowms, bes ngooif ghees awn " +
                "sangs rooif keer chuyeenj owr lowps. Mej nhows mua " +
                "suwax, cas, las chanh vaf maays quar bow chins. Boos " +
                "mowr cuwra soor, chowf xe towis rooif chowr car nhaf " +
                "ddi chowj gaanf phoos. Soos tieenf conf laij ddeer " +
                "danhf mua sacsh, vowr mowis vaf mootj chieecs mux " +
                "ddor cho bes. Chieeuf nay trowif mats, gios nhej, " +
                "car nhaf ra bowf hoof ddi daoj, uoongs nuwowcs " +
                "mias, awn banhs cooms, nghe nhacj vaf chupj maays " +
                "taams hinhf thaatj ddepj. Boos mowr laptop xem " +
                "java, ddocj email rooif tawts mays. Toois veef bes " +
                "hocj baif, ddocj thow, rooif ngur sowms ddeer mai " +
                "daayj khoer.",
            20261219,
        )
        plannerCases()
        gifCases()
        println("AuditV29FinalHarness failures=$failures")
        if (failures > 0) kotlin.system.exitProcess(1)
    }
}
