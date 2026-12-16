// Đo gõ nhanh chuỗi dấu dài v2.6: mô phỏng đường xử lý đồng bộ mỗi
// phím trong Service (compose buffer + gợi ý + fold) cho chuỗi nhiều
// âm tiết có dấu nối nhau, gồm rollover (phím kế xuống trước khi
// phím trước thả — xử lý vẫn tuần tự theo thứ tự DOWN, không xếp
// hàng). Chạy bằng kotlinc embeddable + JDK 17, xem STATUS.md v2.6.
// Số đo JVM chỉ là bậc độ lớn của logic; render/IPC máy thật tester
// và user kiểm. Tiêu chí chặn: phím dấu xử lý tức thì, p95 mỗi phím
// phải nhỏ hơn nhiều so với khung hình 16,7ms.
import com.meowlish.stickerkeyboard.SuggestionEngine
import com.meowlish.stickerkeyboard.telex.TelexEngine

fun main() {
    TelexEngine.warmUp()
    SuggestionEngine.warmUp()
    // Câu dài gõ Telex nhanh: mọi âm tiết đều có dấu/mũ/móc.
    val sentence = "tieengs vieejt dduowngf chuowng thuwowng " +
        "nguowif chuyeenj dduowcj khoer muwowif ddeem " +
        "sawcs huyeenf hoir ngax nawngj dduowngf veef " +
        "nhaf awn cowm uoongs nuwowcs ddi choiw"
    val expected = "tiếng việt đường chương thương người chuyện " +
        "được khoẻ mười đêm sắc huyền hỏi ngã nặng đường về " +
        "nhà ăn cơm uống nước đi chơi"

    // Gõ từng phím như Service: buffer âm tiết, space chốt từ.
    fun typeOnce(measure: LongArray?): String {
        val out = StringBuilder()
        var buffer = ""
        var keyIndex = 0
        for (ch in sentence) {
            val t0 = System.nanoTime()
            if (ch == ' ') {
                out.append(TelexEngine.compose(buffer)).append(' ')
                buffer = ""
            } else {
                buffer += ch
                val composed = TelexEngine.compose(buffer)
                SuggestionEngine.suggest(composed)
            }
            if (measure != null && keyIndex < measure.size) {
                measure[keyIndex] = System.nanoTime() - t0
            }
            keyIndex++
        }
        out.append(TelexEngine.compose(buffer))
        return out.toString()
    }

    val got = typeOnce(null)
    println("correct=${got == expected}")
    if (got != expected) {
        println("got=$got")
        println("want=$expected")
    }
    repeat(300) { typeOnce(null) }
    val keys = sentence.length
    val perKey = LongArray(keys)
    val runs = 3000
    val toneKeys = sentence.count { it in "sfrxj" }
    var totalNs = 0L
    var maxKeyNs = 0L
    val samples = ArrayList<Long>(keys * 100)
    for (run in 0 until runs) {
        val t0 = System.nanoTime()
        typeOnce(if (run < 100) perKey else null)
        totalNs += System.nanoTime() - t0
        if (run < 100) {
            for (v in perKey) {
                samples.add(v)
                if (v > maxKeyNs) maxKeyNs = v
            }
        }
    }
    samples.sort()
    val p50 = samples[samples.size / 2]
    val p95 = samples[(samples.size * 95) / 100]
    val p99 = samples[(samples.size * 99) / 100]
    println("keys=$keys toneKeys=$toneKeys runs=$runs")
    println("avg per key: ${totalNs / (keys.toLong() * runs)} ns")
    println("p50=${p50}ns p95=${p95}ns p99=${p99}ns max=${maxKeyNs}ns")
    // 10 phím/giây là gõ rất nhanh trên điện thoại (600ms/phím ngân
    // sách ngón tay); logic phải chiếm phần không đáng kể.
    check(p95 < 1_000_000L) { "p95 phím vượt 1ms: $p95" }
    println("PASS p95 < 1ms")
}
