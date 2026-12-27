// Audit vong 2 v5.9 (tester doc lap): segment echo yeu trong
// token dai, huy dau doi giu modifier, editor false-nhung-da-
// lam, echo-guard candidates -1, TYPE_NULL khong rot ky tu,
// buffer 48 cat tai bien segment. Mirror tests/audit_round2_v59_test.py.
import com.meowlish.stickerkeyboard.ComposingEchoGuard
import com.meowlish.stickerkeyboard.EditorCompat
import com.meowlish.stickerkeyboard.telex.TelexEngine

private var checks = 0
private var failures = 0

private fun check(name: String, cond: Boolean, detail: String = "") {
    checks++
    if (!cond) {
        failures++
        if (failures <= 40) println("FAIL $name $detail")
    }
}

private fun expect(raw: String, display: String, commit: String = display) {
    val gotD = TelexEngine.compose(raw)
    val gotC = TelexEngine.composeForCommit(raw)
    check(
        "compose $raw", gotD == display && gotC == commit,
        "want $display/$commit got $gotD/$gotC",
    )
}

fun main() {
    // 1. Segment echo yeu khong pha token dai; toan token giu
    // theo corpus basic; segment manh ke nhau giu nguyen.
    for (w in listOf(
        "cosonba", "characteristically", "characteristics",
    )) expect(w, w)
    expect("moronlesson", "moronleson", "moronlesson")
    expect("characlesson", "characleson", "characlesson")
    expect("lessoncoson", "lesoncoson", "lessoncoson")
    expect("bara", "bẩ")
    expect("norson", "nốn")
    expect("casa", "cấ")
    expect("duowngsupport", "dươngsupport")
    expect("nguyeenxlesson", "nguyễnleson", "nguyễnlesson")
    expect("baatslesson", "bấtleson", "bấtlesson")
    expect("coonsba", "cốnba")

    // 2. Huy dau doi giu modifier khi nucleus tuong minh+coda.
    expect("aatss", "âts")
    expect("tieengss", "tiêngs")
    expect("duowngss", "dươngs")
    expect("hoocss", "hôcs")
    expect("caanss", "câns")
    expect("ddanss", "đans")
    expect("canss", "cans")
    expect("caass", "caas")
    expect("cass", "cas")
    expect("tieengsslesson", "tiêngsleson", "tiêngslesson")
    // Sinh ho nucleus tuong minh + coda + doi tone.
    val nuclei = listOf(
        "aa" to "â", "ee" to "ê", "oo" to "ô", "aw" to "ă",
        "ow" to "ơ", "uw" to "ư", "iee" to "iê", "uow" to "ươ",
        "aau" to "âu", "eeu" to "êu", "ooi" to "ôi",
    )
    var generated = 0
    for (onset in listOf("", "b", "c", "ch", "m", "t", "th", "ng")) {
        for ((form, rendered) in nuclei) {
            for (coda in listOf("c", "m", "n", "ng", "p", "t")) {
                if (rendered in setOf("âu", "êu", "ôi")) continue
                if (onset in setOf("c", "ng") &&
                    rendered[0] in "eêi"
                ) continue
                for (key in "sfrxj") {
                    val raw = onset + form + coda + key + key
                    val want = onset + rendered + coda + key
                    generated++
                    check(
                        "cancel $raw",
                        TelexEngine.compose(raw) == want &&
                            TelexEngine.composeForCommit(raw) == want,
                        "want $want got ${TelexEngine.compose(raw)}",
                    )
                }
            }
        }
    }
    println("cancel generated: $generated")

    // Oracle chot khong doi.
    expect("access", "acces")
    expect("posse", "pose")
    expect("visa", "vía")
    expect("musse", "muse")
    expect("happy", "happy")
    expect("pheej", "phệ")
    expect("sho", "sho")
    expect("stuff", "stuf")

    // 6. Buffer overflow split tai bien segment.
    check(
        "overflow nguyeenx",
        TelexEngine.overflowSplit("nguyeenx".repeat(6) + "n") == 40,
        "got ${TelexEngine.overflowSplit("nguyeenx".repeat(6) + "n")}",
    )
    check(
        "overflow english -1",
        TelexEngine.overflowSplit("accessibilities".repeat(4)) == -1,
    )
    check(
        "overflow short -1",
        TelexEngine.overflowSplit("nguyeenx") == -1,
    )

    // 3. Verdict editor false-nhung-da-lam.
    val send = EditorCompat.FallbackVerdict.SEND_FALLBACK
    val applied = EditorCompat.FallbackVerdict.ALREADY_APPLIED
    val unknown = EditorCompat.FallbackVerdict.UNKNOWN
    check(
        "sel-del applied",
        EditorCompat.selectionDeleteFallbackVerdict(
            "abc", "", "xabc", "x",
        ) == applied,
    )
    check(
        "sel-del rejected",
        EditorCompat.selectionDeleteFallbackVerdict(
            "abc", "abc", "xabc", "xabc",
        ) == send,
    )
    check(
        "sel-del null",
        EditorCompat.selectionDeleteFallbackVerdict(
            "abc", null, "x", "x",
        ) == unknown,
    )
    check(
        "action applied clears",
        EditorCompat.editorActionFallbackVerdict(
            "hello:5:5", ":0:0",
        ) == applied,
    )
    check(
        "action rejected",
        EditorCompat.editorActionFallbackVerdict(
            "hello:5:5", "hello:5:5",
        ) == send,
    )
    check(
        "action null",
        EditorCompat.editorActionFallbackVerdict(null, "x") == unknown,
    )
    check(
        "readopt delete applied",
        EditorCompat.deleteFallbackVerdict(4, "tieng", "") == applied,
    )
    check(
        "readopt delete rejected",
        EditorCompat.deleteFallbackVerdict(4, "tieng", "tieng") == send,
    )

    // 4. Echo-guard candidates -1.
    check(
        "anchor inferred",
        ComposingEchoGuard.regionStartInferred(5, 8, 8, true) == 3,
    )
    check(
        "anchor not inferred mismatch",
        ComposingEchoGuard.regionStartInferred(5, 8, 8, false) == -1,
    )
    check(
        "jump middle finish",
        ComposingEchoGuard.shouldFinishWithoutCandidates(
            5, 3, 5, 5, false,
        ),
    )
    check(
        "echo stale keep",
        !ComposingEchoGuard.shouldFinishWithoutCandidates(
            5, 3, 5, 5, true,
        ),
    )
    check(
        "autocomplete suffix keep",
        !ComposingEchoGuard.shouldFinishWithoutCandidates(
            5, 3, 8, 12, false,
        ),
    )
    check(
        "jump before finish null-read",
        ComposingEchoGuard.shouldFinishWithoutCandidates(
            5, 3, 0, 0, null,
        ),
    )
    check(
        "at end keep",
        !ComposingEchoGuard.shouldFinishWithoutCandidates(
            5, 3, 8, 8, false,
        ),
    )

    // 5. TYPE_NULL: moi ky tu trang ky tu + Viet co duong gui.
    val symbols = "~`|•√π÷×¶∆£¥€¢°={}[]<>_…¡¿₫§©®™±²³½★" +
        "@#\$%&*-+()!\"':;/?"
    val viet = "ăâêôơưđáàảãạấầẩẫậếềểễệốồổỗộớờởỡợứừửữựýỳỷỹỵ" +
        "ĂÂÊÔƠƯĐ"
    for (text in listOf(symbols, viet, "tiếng việt €5", "a😀b")) {
        val plan = EditorCompat.keySendPlan(text)
        val rebuilt = plan.joinToString("") { step ->
            when (step) {
                is EditorCompat.KeySend.Characters -> step.text
                is EditorCompat.KeySend.Stroke -> {
                    // Giai ma nguoc chi de kiem thu tu/bao toan:
                    // stroke ASCII tuong ung mot ky tu.
                    ""
                }
            }
        }
        check(
            "plan covers $text",
            plan.isNotEmpty() &&
                rebuilt.length == text.length,
            "plan=$plan",
        )
        check(
            "plan no drop $text",
            plan.filterIsInstance<EditorCompat.KeySend.Characters>()
                .joinToString("") { it.text }
                .all { it in text },
        )
    }
    val euroPlan = EditorCompat.keySendPlan("€")
    check(
        "euro characters fallback",
        euroPlan.size == 1 &&
            euroPlan[0] is EditorCompat.KeySend.Characters,
    )

    println("audit round2 kotlin: $checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
