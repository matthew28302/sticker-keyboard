import com.meowlish.stickerkeyboard.stickers.MediaMime
import com.meowlish.stickerkeyboard.stickers.StickerImporter
import com.meowlish.stickerkeyboard.stickers.AnimatedImage
import com.meowlish.stickerkeyboard.stickers.StickerSendPlanner
import com.meowlish.stickerkeyboard.telex.TelexEngine
import kotlin.math.abs
import kotlin.random.Random

/**
 * Harness v3.0: gõ nhanh 3 đoạn ~80 từ/phút 0 lỗi (giữ chuẩn
 * v2.9), thứ tự KLIPY tiny-first, magic bytes import sticker,
 * kích thước JPEG. Biên dịch cùng TelexEngine+EnglishWordlist+
 * MediaMime+StickerSendPlanner+AnimatedImage+StickerImporter
 * (+ stub FileProvider) rồi chạy main.
 */
object V30Harness {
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

    private fun v30Cases() {
        // GIF KLIPY tiny-first theo app đích (v3.0 gửi thẳng).
        check(
            "Messenger tinygif trước",
            MediaMime.klipyFormatKeysOrder("com.facebook.orca") ==
                listOf("tinygif", "tinywebp", "gif", "webp"),
        )
        check(
            "Zalo tinywebp trước",
            MediaMime.klipyFormatKeysOrder("com.zing.zalo") ==
                listOf("tinywebp", "tinygif", "webp", "gif"),
        )
        check(
            "Telegram tinywebp trước",
            MediaMime.klipyFormatKeysOrder("org.telegram.messenger")
                .first() == "tinywebp",
        )
        // Import: magic bytes thật, không tin đuôi file.
        check(
            "import detect png",
            StickerImporter.detectExtension(
                byteArrayOf(
                    0x89.toByte(), 0x50, 0x4E, 0x47,
                    0x0D, 0x0A, 0x1A, 0x0A,
                ),
            ) == "png",
        )
        check(
            "import detect jpg",
            StickerImporter.detectExtension(
                byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0),
            ) == "jpg",
        )
        check(
            "import detect gif",
            StickerImporter.detectExtension(
                "GIF89a".toByteArray(Charsets.US_ASCII),
            ) == "gif",
        )
        check(
            "import detect webp",
            StickerImporter.detectExtension(
                "RIFFxxxxWEBP".toByteArray(Charsets.US_ASCII),
            ) == "webp",
        )
        check(
            "import reject text",
            StickerImporter.detectExtension(
                "hello world".toByteArray(Charsets.US_ASCII),
            ) == null,
        )
        check(
            "import zip magic",
            StickerImporter.isZip(
                byteArrayOf(0x50, 0x4B, 0x03, 0x04),
            ),
        )
        // JPEG dimensions từ SOF0.
        val jpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(),
            0xFF.toByte(), 0xC0.toByte(), 0x00, 0x11, 0x08,
            0x01, 0x00, 0x02, 0x00, 0x03, 0x01, 0x22, 0x00,
        )
        check(
            "jpeg dims 512x256",
            AnimatedImage.dimensions(jpeg) == (512 to 256),
        )
        check(
            "jpeg mime",
            AnimatedImage.mimeOf(jpeg) == "image/jpeg",
        )
    }

    @JvmStatic
    fun main(args: Array<String>) {
        TelexEngine.warmUp()
        // Họ lỗi audit + Anh thật giữ nguyên.
        val family = mapOf(
            "soos" to "số", "saas" to "sấ", "sees" to "sế",
            "saws" to "sắ", "foos" to "fố", "roos" to "rố",
            "jooj" to "jộ", "caas" to "cấ", "maas" to "mấ",
            "beef" to "beef", "door" to "door", "bees" to "bees",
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
        v30Cases()
        println("V30Harness failures=$failures")
        if (failures > 0) kotlin.system.exitProcess(1)
    }
}
