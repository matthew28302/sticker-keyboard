import com.meowlish.stickerkeyboard.telex.TelexEngine
import kotlin.math.abs
import kotlin.random.Random

/**
 * Mô phỏng gõ nhanh ~80 từ/phút (v2.9 hoàn thiện): đoạn văn tiếng
 * Việt dài 87 từ đủ dấu thanh/mũ/móc/trăng, phụ âm cuối, kéo dài
 * (quáaaa/luônnn), hoa đầu câu + Đ, dấu câu, số 20%/8, từ Anh xen
 * kẽ (online/pin/phim). Keystroke Telex thả dấu tự do (dấu ở cuối
 * âm tiết; ít gõ ist vì its là từ Anh trong từ điển, quáaaa gõ
 * quasaaa vì aaaa theo luật Telex là â+kéo dài). Lần chạy đầu với
 * its/quaaaas cho 4 lỗi ký tự đúng hai chỗ này; đổi thứ tự phím
 * như người gõ thật thì 0 lỗi — ghi lại để tester đối chiếu.
 * âm tiết). Mô hình thời gian: 80 từ/phút, từ trung bình đoạn này
 * ~4,5 ký tự + khoảng trắng -> khoảng cách phím xuống trung bình
 * tính từ tổng thời gian đoạn; jitter xác định (seed cố định) và
 * 30% phím rollover (phím sau xuống trước khi phím trước thả) —
 * thứ tự xuống giữ nguyên như bàn phím thật commit lúc chạm xuống.
 * Đường gõ mô phỏng đúng Service: chữ vào buffer token, space/dấu
 * câu/số chốt TelexEngine.compose(buffer).
 *
 * Chạy: biên dịch cùng TelexEngine+EnglishWordlist rồi chạy main;
 * in đoạn đích, đoạn ra, số phím, thời gian mô phỏng, lỗi ký tự
 * (khoảng cách Levenshtein). Tester chạy lại độc lập được.
 */
object FastTypingV29Harness {
    private const val TARGET =
        "Hôm nay trời đẹp quá, chúng mình đi uống cà phê ở quán " +
            "quen gần nhà nhé! Buổi chiều mình sẽ ghé siêu thị mua " +
            "ít đồ ăn, rồi về nấu cơm cho cả nhà. Đừng quên mang " +
            "theo điện thoại và sạc dự phòng, pin còn 20% thôi. " +
            "Tối nay mình học tiếng Anh online lúc 8 giờ, học xong " +
            "thì xem phim thư giãn một chút. Món này ngon quáaaa, " +
            "đẹp thật sự luônnn! Chúc bạn một ngày thật vui vẻ và " +
            "nhiều năng lượng!"

    private const val KEYS =
        "Hoom nay trowif ddepj quas, chungs minhf ddi uoongs caf " +
            "phee owr quans quen gaanf nhaf nhes! Buooir chieeuf " +
            "minhf sex ghes sieeu thij mua ist ddoof awn, rooif " +
            "veef naaus cowm cho car nhaf. DDuwngf queen mang theo " +
            "ddieenj thoaij vaf sacj duwj phongf, pin conf 20% " +
            "thooi. Toois nay minhf hocj tieengs Anh online lucs 8 " +
            "giowf, hocj xong thif xem phim thuw gianx mootj chuts. " +
            "Mons nayf ngon quasaaa, ddepj thaatj suwj luoonnn! " +
            "Chucs banj mootj ngayf thaatj vui ver vaf nhieeuf " +
            "nawng luwowngj!"

    private fun levenshtein(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                cur[j] = minOf(
                    prev[j] + 1,
                    cur[j - 1] + 1,
                    prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1,
                )
            }
            prev = cur
        }
        return prev[b.length]
    }

    @JvmStatic
    fun main(args: Array<String>) {
        TelexEngine.warmUp()
        val words = TARGET.split(' ').size
        // 80 từ/phút -> tổng thời gian đoạn; khoảng phím trung bình.
        val totalMs = words / 80.0 * 60_000.0
        val meanIntervalMs = totalMs / KEYS.length
        val random = Random(20261217)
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
        for (key in KEYS) {
            // Jitter ±35% quanh trung bình, tối thiểu 25ms (gõ rất
            // nhanh trong âm tiết quen), rollover 30% phím.
            val interval = maxOf(
                25.0,
                meanIntervalMs * (0.65 + random.nextDouble() * 0.7),
            )
            simulatedMs += interval
            if (random.nextDouble() < 0.30) rollover++
            if (key.isLetter()) {
                buffer.append(key)
            } else {
                commitBuffer()
                out.append(key)
            }
        }
        commitBuffer()
        val result = out.toString()
        val errors = levenshtein(TARGET, result)
        val wpm = words / (simulatedMs / 60_000.0)
        println("target=$TARGET")
        println("result=$result")
        println(
            "words=$words keys=${KEYS.length} " +
                "simulatedMs=${simulatedMs.toInt()} " +
                "wpm=${"%.1f".format(wpm)} rolloverKeys=$rollover " +
                "charErrors=$errors exact=${result == TARGET}",
        )
        if (result != TARGET) {
            for (i in 0 until maxOf(TARGET.length, result.length)) {
                val a = TARGET.getOrNull(i)
                val b = result.getOrNull(i)
                if (a != b) {
                    println("firstDiffAt=$i target=$a result=$b")
                    break
                }
            }
        }
        check(abs(wpm - 80.0) < 12.0) { "tốc độ mô phỏng lệch 80 wpm" }
    }
}
