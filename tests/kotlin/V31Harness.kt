import com.meowlish.stickerkeyboard.ComposingEchoGuard
import com.meowlish.stickerkeyboard.telex.TelexEngine
import kotlin.random.Random

/**
 * Harness v3.1: họ lỗi phím dấu chen trước phụ âm cuối/chữ gấp
 * đôi khi gõ nhanh (user v3.0 Telegram: lafm giữ nguyên, gafan
 * thay vì gần) + echo onUpdateSelection chốt tách token.
 * Biên dịch cùng TelexEngine+ComposingEchoGuard
 * bằng kotlinc embeddable rồi chạy main; failures=0 mới đạt.
 */
object V31Harness {
    private var failures = 0
    private var checks = 0

    private fun check(name: String, cond: Boolean) {
        checks++
        if (!cond) {
            failures++
            if (failures <= 40) println("FAIL $name")
        }
    }

    private fun eq(raw: String, expected: String) {
        val got = TelexEngine.compose(raw)
        check("$raw -> $expected (got $got)", got == expected)
    }

    @JvmStatic
    fun main(args: Array<String>) {
        // Ca cứng lỗi user + guard.
        val hard = mapOf(
            "lafm" to "làm", "lamf" to "làm",
            "gafan" to "gần", "gaafn" to "gần", "gaanf" to "gần",
            "gafn" to "gàn", "casan" to "cấn", "tefen" to "tền",
            "tofon" to "tồn", "cafau" to "cầu", "caafau" to "cầu",
            "cafay" to "cầy", "tefeu" to "tều", "tofoi" to "tồi",
            "giafan" to "giần", "quafan" to "quần",
            "giese" to "giế", "quoso" to "quố",
            "gafach" to "gầch", "gafanh" to "gầnh",
            "gafang" to "gầng", "Gafan" to "Gần",
            "GAFAN" to "GẦN", "phism" to "phím", "soos" to "số",
            "mays" to "máy",
            "casa" to "casa", "sara" to "sara", "gafa" to "gafa",
            "jojo" to "jojo", "info" to "info",
            "tourism" to "tourism", "artist" to "artist",
            "chest" to "chét", "list" to "lít", "beef" to "bề",
            "door" to "dổ", "java" to "java", "asap" to "ấp",
            "exec" to "ễc", "param" to "pẩm",
            "masan" to "mấn", "saran" to "sẩn",
            "asana" to "ấna", "reset" to "rết",
            "meooof" to "mèooo", "casaa" to "cáaa",
            // Chỉ tiếng Việt: ddos = đó mọi kiểu hoa.
            "ddos" to "đó", "Ddos" to "Đó", "DDoS" to "Đó",
            "DDOS" to "ĐÓ", "ddof" to "đò", "ddaay" to "đây",
        )
        for ((raw, expected) in hard) eq(raw, expected)
        check(
            "bs gafan -> gầ",
            TelexEngine.compose(TelexEngine.backspace("gafan")) == "gầ",
        )
        check(
            "bs cafau -> cầ",
            TelexEngine.compose(TelexEngine.backspace("cafau")) == "cầ",
        )
        check(
            "z gafan -> gân",
            TelexEngine.compose(
                TelexEngine.removeTone("gafan") ?: "",
            ) == "gân",
        )
        check("z asap gỡ dấu", TelexEngine.removeTone("asap") == "aap")
        check(
            "v3.3 bs ddos -> đ",
            TelexEngine.compose(TelexEngine.backspace("ddos")) == "đ",
        )
        check(
            "v3.3 z ddos -> đo",
            TelexEngine.compose(
                TelexEngine.removeTone("ddos") ?: "",
            ) == "đo",
        )
        check("z DDoS gỡ dấu",
            TelexEngine.removeTone("DDoS") == "DDo")
        check("literal ddos false",
            !TelexEngine.isLiteralToken("ddos"))
        check("literal DDoS false",
            !TelexEngine.isLiteralToken("DDoS"))
        check("literal DDOS false",
            !TelexEngine.isLiteralToken("DDOS"))

        // Corpus: mọi phụ âm đầu x cụm x phụ âm cuối x 5 dấu x
        // mọi vị trí chèn phím dấu (mirror test Python v3.1).
        val onsets = listOf(
            "", "b", "c", "ch", "d", "dd", "g", "gh", "h", "k",
            "kh", "l", "m", "n", "ng", "ngh", "nh", "ph", "qu",
            "r", "s", "t", "th", "tr", "v", "x", "gi",
        )
        val clusters = listOf(
            "a", "aw", "aa", "e", "ee", "i", "o", "oo", "ow",
            "u", "uw", "y", "ia", "ie", "ua", "uo", "uow", "uwa",
            "ye", "uee", "uy", "ai", "ao", "au", "ay", "eo", "iu",
            "oa", "oe", "oi", "ui", "aau", "aay", "eeu", "ooi",
            "iee", "yee", "ieu", "yeu", "uoi", "oai", "owi", "uwi",
        )
        val codas = listOf("", "c", "ch", "m", "n", "nh", "ng", "p", "t")
        var variants = 0
        var openLiteral = 0
        for (onset in onsets) for (cluster in clusters) {
            for (coda in codas) for (tone in "sfrxj") {
                val canonRaw = onset + cluster + coda + tone
                val canon = TelexEngine.compose(canonRaw)
                if (canon == canonRaw) continue
                val body = cluster + coda
                for (pos in 1..body.length) {
                    val variant = onset + body.substring(0, pos) +
                        tone + body.substring(pos)
                    if (variant == canonRaw) continue
                    variants++
                    val got = TelexEngine.compose(variant)
                    when {
                        got == canon -> checks++
                        cluster in setOf("aa", "ee", "oo") &&
                            coda.isEmpty() && pos == 1 &&
                            got == variant -> {
                            openLiteral++
                            checks++
                        }
                        else -> check(
                            "$variant -> $canon (got $got)",
                            false,
                        )
                    }
                }
            }
        }
        println(
            "corpus variants=$variants " +
                "openLiteral=$openLiteral",
        )

        // Gõ nhanh jitter + rollover: phím dấu/phụ âm cuối đua
        // nhau, chốt token bằng space/dấu câu như Service.
        val target = "làm gần cần tiền tồn cầu máy phím số vườn"
        val keysA = "lafm gafan cafan tiefn toofn caauf mays " +
            "phism soos vuowfn"
        val keysB = "lamf gaafn caanf tienf toonf cafau masy " +
            "phims soos vuwonf"
        for (keys in listOf(keysA, keysB)) {
            val random = Random(31017)
            var rollover = 0
            val out = StringBuilder()
            val buffer = StringBuilder()
            for (key in keys) {
                // Jitter khoảng phím + rollover ngón trước chưa
                // nhả: thứ tự xuống vẫn là thứ tự buffer.
                val interval = 45.0 + random.nextDouble() * 70.0
                if (interval < 70.0) rollover++
                if (key == ' ') {
                    if (buffer.isNotEmpty()) {
                        out.append(
                            TelexEngine.compose(buffer.toString()),
                        )
                        buffer.setLength(0)
                    }
                    out.append(' ')
                } else {
                    buffer.append(key)
                }
            }
            if (buffer.isNotEmpty()) {
                out.append(TelexEngine.compose(buffer.toString()))
            }
            check(
                "fast typing rollover=$rollover: $out",
                out.toString() == target,
            )
        }

        // Echo onUpdateSelection: echo trễ không chốt, nhảy thật
        // ra ngoài vùng kỳ vọng thì chốt.
        fun finish(
            raw: Int, composed: Int, known: Int,
            selStart: Int, selEnd: Int, candStart: Int, candEnd: Int,
        ) = ComposingEchoGuard.shouldFinishComposing(
            raw, composed, known, selStart, selEnd, candStart, candEnd,
        )
        check("echo stale lafm", !finish(4, 3, 0, 3, 3, 0, 2))
        check("echo stale gafan", !finish(5, 3, 5, 8, 8, 5, 7))
        check("echo current", !finish(4, 3, 0, 3, 3, 0, 3))
        check("tap inside", !finish(4, 3, 0, 1, 1, 0, 3))
        check("jump after", finish(2, 2, 0, 3, 3, 0, 2))
        check("jump before", finish(4, 3, 5, 2, 2, 5, 8))
        check("select beyond", finish(4, 3, 0, 1, 9, 0, 3))
        check("unknown region", !finish(4, 3, -1, 3, 3, -1, -1))
        check("span dropped echo", !finish(4, 3, 0, 3, 3, -1, -1))
        check("span dropped jump", finish(4, 3, 0, 10, 10, -1, -1))
        check("empty composing", !finish(0, 0, 0, 5, 5, -1, -1))
        // v4.7: đuôi autocomplete thanh địa chỉ bôi đen không
        // chốt; chỉ học đầu vùng từ candidates đúng độ dài.
        check("autocomplete suffix", !finish(7, 5, 0, 5, 12, 0, 5))
        check("stale autocomplete", !finish(7, 5, 0, 3, 9, 0, 3))
        check(
            "regionStartAfter candidates",
            ComposingEchoGuard.regionStartAfter(-1, 5, 8, 3, 8, 8) == 5,
        )
        check(
            "regionStartAfter stale candidates",
            ComposingEchoGuard.regionStartAfter(-1, 0, 5, 1, 5, 5) == -1,
        )
        check(
            "regionStartAfter keep known",
            ComposingEchoGuard.regionStartAfter(5, -1) == 5,
        )

        println("checks=$checks failures=$failures")
        if (failures > 0) kotlin.system.exitProcess(1)
    }
}
