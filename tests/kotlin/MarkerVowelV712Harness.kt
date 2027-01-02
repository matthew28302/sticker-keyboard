import com.meowlish.stickerkeyboard.DeterministicEditor
import com.meowlish.stickerkeyboard.telex.TelexEngine
import java.text.Normalizer

/**
 * Harness v7.12: rule chung duy nhat khoi phuc marker.
 * Marker s/f/r/x/j dung ngay truoc nguyen am la chu
 * literal vo dieu kien (khong dau/huy/thay dau), moi
 * onset/khong onset/V1/V2/caps, display = commit moi
 * bien. i-s-o = iso, a-s-i = asi (danh doi: ai sac go
 * sau cum ais, hoa go hoaf). Mot diem duy nhat o
 * designation parseSyllable, khong nhanh onset.
 */

private var passed = 0
private var failed = 0

private fun check(name: String, cond: Boolean, detail: String = "") {
    if (cond) passed++ else {
        failed++
        println("FAIL $name $detail")
    }
}

private fun nfc(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFC)

private fun checkEq(name: String, actual: String, expected: String) =
    check(
        name, nfc(actual) == nfc(expected),
        "actual=<$actual> expected=<$expected>",
    )

private fun keys(raw: String, wants: List<String>) {
    check("keys len $raw", wants.size == raw.length)
    for (i in raw.indices) {
        val prefix = raw.substring(0, i + 1)
        checkEq(
            "display $prefix",
            TelexEngine.tokenDisplayForm(prefix), wants[i],
        )
        checkEq(
            "commit=display $prefix",
            TelexEngine.tokenCommitForm(prefix), wants[i],
        )
    }
}

private fun applyOps(
    field: String,
    ops: List<DeterministicEditor.Op>,
): String {
    var out = field
    for (op in ops) {
        out = when (op) {
            is DeterministicEditor.Op.Append -> out + op.text
            is DeterministicEditor.Op.Replace ->
                out.dropLast(
                    op.deleteCount.coerceAtMost(out.length),
                ) + op.text
            is DeterministicEditor.Op.DeleteBefore ->
                out.dropLast(op.count.coerceAtMost(out.length))
            is DeterministicEditor.Op.DeleteSelection -> out
        }
    }
    return out
}

/** Go tung phim qua DeterministicEditor that, roi bien
 *  commit (space/Enter/dau cau/so): field phai dung
 *  display tung phim + ky tu bien, khong nhan doi marker. */
private fun editorBoundary(raw: String, want: String) {
    for (sep in listOf(" ", "\n", ".", ",", "1")) {
        val ed = DeterministicEditor()
        var field = ""
        for (i in raw.indices) {
            val disp = TelexEngine.tokenDisplayForm(
                raw.substring(0, i + 1),
            )
            field = applyOps(field, ed.syncTo(disp))
            checkEq("editor $raw prefix $i", field, disp)
        }
        checkEq("editor $raw final", field, want)
        field = applyOps(field, ed.commitBoundary(sep))
        checkEq("editor $raw boundary <$sep>", field, want + sep)
    }
}

fun main() {
    // Ma tran VMV day du: onset (ke ca khong onset va
    // onset ket marker) x V1 x marker x V2 x caps.
    val onsets = listOf(
        "", "b", "c", "ch", "d", "f", "g", "gh", "gi", "h",
        "j", "k", "kh", "l", "m", "n", "ng", "ngh", "nh",
        "p", "ph", "qu", "r", "s", "t", "th", "tr", "v", "x",
    )
    var matrix = 0
    var bad = 0
    val badExamples = mutableListOf<String>()
    for (onset in onsets) {
        for (v1 in "aeiouy") {
            for (m in "sfrxj") {
                for (v2 in "aeiouy") {
                    val base = "$onset$v1$m$v2"
                    for (raw in listOf(
                        base, base.uppercase(),
                        base.replaceFirstChar { it.uppercaseChar() },
                    )) {
                        matrix++
                        val disp = TelexEngine.tokenDisplayForm(raw)
                        val commit = TelexEngine.tokenCommitForm(raw)
                        if (disp != raw || commit != raw) {
                            bad++
                            if (badExamples.size < 10) {
                                badExamples.add("$raw->$disp/$commit")
                            }
                        }
                    }
                }
            }
        }
    }
    check(
        "VMV matrix $matrix identity display=commit",
        bad == 0, "bad=$bad $badExamples",
    )
    println("VMV matrix: $matrix combos, $bad bad")

    // Modifier pair + marker + nguyen am: identity nguyen
    // van (marker literal, khong dau, khong mat chu).
    var modBad = 0
    var modN = 0
    for (mod in listOf("aa", "ee", "oo", "aw", "ow", "uw")) {
        for (m in "sfrxj") {
            for (v2 in "aeiouy") {
                val raw = "$mod$m$v2"
                modN++
                if (TelexEngine.tokenDisplayForm(raw) != raw ||
                    TelexEngine.tokenCommitForm(raw) != raw
                ) modBad++
            }
        }
    }
    check("modifier VMV $modN identity", modBad == 0, "bad=$modBad")

    // Case user tung phim + danh doi + giu oracle cu.
    keys("iso", listOf("i", "í", "iso"))
    keys("asi", listOf("a", "á", "asi"))
    keys("ais", listOf("a", "ai", "ái"))
    keys("hoaf", listOf("h", "ho", "hoa", "hoà"))
    keys(
        "character",
        listOf(
            "c", "ch", "cha", "chả", "chara", "charac",
            "charact", "characte", "character",
        ),
    )
    keys(
        "whatsapp",
        listOf(
            "w", "wh", "wha", "what", "whats", "whatsa",
            "whatsap", "whatsapp",
        ),
    )
    keys("phuo", listOf("p", "ph", "phu", "phuo"))
    keys("cook", listOf("c", "co", "cô", "cook"))
    keys(
        "casse",
        listOf("c", "ca", "cá", "cas", "case"),
    )
    keys(
        "office",
        listOf("o", "ò", "of", "offi", "offic", "office"),
    )
    keys(
        "coffee",
        listOf("c", "co", "cò", "cof", "coffe", "coffee"),
    )
    keys(
        "staffs",
        listOf("s", "st", "sta", "staf", "staf", "staffs"),
    )
    keys(
        "buzzed",
        listOf("b", "bu", "buz", "buz", "buze", "buzzed"),
    )
    for ((raw, want) in listOf(
        "dataa" to "dataa", "degree" to "degree",
        "daddy" to "daddy", "vieets" to "viết",
        "tieengs" to "tiếng", "dduowngf" to "đường",
        "present" to "present", "reason" to "reason",
        "lesson" to "lesson", "messenger" to "messenger",
        "giraffe" to "giraffe", "pizza" to "pizza",
        "music" to "music", "basic" to "basic",
        "casino" to "casino", "asia" to "asia",
        "taxi" to "taxi", "lisa" to "lisa",
        "aasu" to "aasu", "aaus" to "ấu",
        "hoasi" to "hoasi", "hoas" to "hoá",
        "ASI" to "ASI", "Asi" to "Asi", "ISO" to "ISO",
        "dasaa" to "dáaa", "dasa" to "dasa",
    )) {
        checkEq(
            "final $raw",
            TelexEngine.tokenDisplayForm(raw), want,
        )
        checkEq(
            "final commit $raw",
            TelexEngine.tokenCommitForm(raw), want,
        )
    }

    // Bien editor that: space/Enter/dau cau/so.
    editorBoundary("iso", "iso")
    editorBoundary("asi", "asi")
    editorBoundary("character", "character")
    editorBoundary("office", "office")
    editorBoundary("casse", "case")

    // Xoa-go lai o tang raw/display: xoa phim cuoi roi go
    // lai dung phim do ra dung display cu; xoa het go lai.
    for (raw in listOf(
        "iso", "asi", "eso", "aasi", "character", "office",
    )) {
        val full = TelexEngine.tokenDisplayForm(raw)
        val prefix = raw.dropLast(1)
        checkEq(
            "del-retype $raw",
            TelexEngine.tokenDisplayForm(prefix + raw.last()),
            full,
        )
    }

    println("marker vowel v7.12 harness: $passed pass, $failed fail")
    if (failed > 0) kotlin.system.exitProcess(1)
}
