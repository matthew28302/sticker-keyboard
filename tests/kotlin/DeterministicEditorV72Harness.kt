import com.meowlish.stickerkeyboard.DeterministicEditor
import com.meowlish.stickerkeyboard.telex.TelexEngine

/**
 * Harness v7.1 vong 2 (tester FAIL e71be09):
 * B2 huy modifier + coda moi onset/aa/ee/oo/aw/ow/uw/dd,
 * B3 clear echo tre moi duong gui + go tin moi truoc echo,
 * residual replaceText/append hau kiem, stale replay,
 * tap settled khong bi stale nuot.
 * Sim mirror executeDetOps Service vong 2: replaceText
 * range chung minh ngoai bien/throw -> delete+commit
 * tuong doi, hau kiem replace/append chi sua khi chung
 * minh, false khong fallback phim cung.
 */

private var passed = 0
private var failed = 0

private fun check(name: String, cond: Boolean, detail: String = "") {
    if (cond) passed++ else {
        failed++
        println("FAIL $name $detail")
    }
}

private fun checkEq(name: String, actual: String, expected: String) =
    check(name, actual == expected, "actual=<$actual> expected=<$expected>")

private class Sim(
    val api34: Boolean = true,
    var swallowAppendOnce: Boolean = false,
    var replacePartialOnce: Boolean = false,
) {
    val det = DeterministicEditor()
    val text = StringBuilder()
    var selStart = 0
    var selEnd = 0
    var raw = StringBuilder()
    val echoQueue = ArrayDeque<IntArray>()
    var mismatch = 0
    var holdEchoes = false

    init {
        det.seedInitialSelection(0, 0)
    }

    fun deliverEchoes() {
        while (echoQueue.isNotEmpty()) {
            val e = echoQueue.removeFirst()
            val v = det.onSelection(e[0], e[1], e[2], e[3])
            if (v == DeterministicEditor.SelectionVerdict
                    .MISMATCH_RESET
            ) {
                mismatch++
                raw.clear()
            }
        }
    }

    private fun record(oldS: Int, oldE: Int) {
        echoQueue.addLast(intArrayOf(oldS, oldE, selStart, selEnd))
    }

    fun execute(ops: List<DeterministicEditor.Op>) {
        for (op in ops) {
            val oldS = selStart
            val oldE = selEnd
            when (op) {
                is DeterministicEditor.Op.Append -> {
                    if (op.text.isNotEmpty() ||
                        op.selectionLength > 0
                    ) {
                        if (swallowAppendOnce &&
                            op.text.isNotEmpty()
                        ) {
                            swallowAppendOnce = false
                            // false-not-doing: hau kiem sua 1 lan
                            verifyAppend(op)
                        } else {
                            text.replace(selStart, selEnd, op.text)
                            selStart += op.text.length
                            selEnd = selStart
                        }
                    }
                }
                is DeterministicEditor.Op.Replace -> {
                    val expectedBeforeLen =
                        op.replaceEnd - op.selectionLength
                    val rangeStale = api34 &&
                        op.replaceStart >= 0 &&
                        expectedBeforeLen > 0 &&
                        selStart < expectedBeforeLen
                    var usedReplace = false
                    if (api34 && op.replaceStart >= 0 &&
                        !rangeStale
                    ) {
                        if (op.replaceEnd > text.length) {
                            // editor chat throw ngoai bien:
                            // fallback delete+commit ben duoi
                        } else if (replacePartialOnce) {
                            replacePartialOnce = false
                            text.delete(
                                op.replaceStart, op.replaceEnd,
                            )
                            selStart = op.replaceStart
                            selEnd = selStart
                            usedReplace = true
                        } else {
                            text.replace(
                                op.replaceStart, op.replaceEnd,
                                op.text,
                            )
                            selStart =
                                op.replaceStart + op.text.length
                            selEnd = selStart
                            usedReplace = true
                        }
                    }
                    if (!usedReplace) {
                        val from = maxOf(
                            0, selStart - op.deleteCount,
                        )
                        text.delete(from, selStart)
                        selEnd -= (selStart - from)
                        selStart = from
                        if (op.text.isNotEmpty() ||
                            op.selectionLength > 0
                        ) {
                            text.replace(selStart, selEnd, op.text)
                            selStart += op.text.length
                            selEnd = selStart
                        }
                    }
                    record(oldS, oldE)
                    verifyReplace(op)
                    continue
                }
                is DeterministicEditor.Op.DeleteBefore -> {
                    val from = maxOf(0, selStart - op.count)
                    text.delete(from, selStart)
                    selEnd -= (selStart - from)
                    selStart = from
                }
                is DeterministicEditor.Op.DeleteSelection -> {
                    text.delete(selStart, selEnd)
                    selEnd = selStart
                }
            }
            record(oldS, oldE)
        }
    }

    private fun verifyReplace(op: DeterministicEditor.Op.Replace) {
        val before = text.substring(0, selStart)
        val verdict = det.classifyReplaceReadback(
            before, op,
            actualCursor = selStart,
            expectedCursorPos = det.expectedCursor,
        )
        if (verdict ==
            DeterministicEditor.ReadbackVerdict.COMMIT_SWALLOWED
        ) {
            text.replace(selStart, selEnd, op.text)
            selStart += op.text.length
            selEnd = selStart
        }
    }

    private fun verifyAppend(op: DeterministicEditor.Op.Append) {
        val expected = det.expectedCursor
        if (selStart == expected - op.text.length) {
            text.replace(selStart, selEnd, op.text)
            selStart += op.text.length
            selEnd = selStart
        }
    }

    fun key(ch: Char) {
        raw.append(ch)
        execute(det.syncTo(TelexEngine.compose(raw.toString())))
        // Echo giao dung FIFO thay doi: clear echo tre nam
        // truoc echo phim moi trong hang doi, giu ca hai khi
        // mo phong clear chua echo.
        if (!holdEchoes) deliverEchoes()
    }

    fun type(s: String) {
        for (ch in s) key(ch)
    }

    fun finalize() {
        execute(
            det.finalizeTo(
                TelexEngine.composeForCommit(raw.toString()),
            ),
        )
        raw.clear()
        deliverEchoes()
    }
}

fun main() {
    // B2 matrix: onset x family x coda
    val onsets = listOf(
        "", "b", "c", "ch", "d", "g", "h", "k", "kh", "l",
        "m", "n", "ng", "nh", "p", "ph", "qu", "r", "s", "t",
        "th", "tr", "v", "x", "gi",
    )
    val families = listOf(
        "aaa" to "aa", "eee" to "ee", "ooo" to "oo",
        "aww" to "aw", "oww" to "ow", "uww" to "uw",
    )
    val codas = listOf("c", "ch", "m", "n", "ng", "nh", "p", "t")
    var matrix = 0
    for (onset in onsets) {
        for ((cancelRaw, cancelForm) in families) {
            val prefix = onset + cancelRaw
            checkEq(
                "B2 cancel $prefix",
                TelexEngine.compose(prefix), onset + cancelForm,
            )
            for (coda in codas) {
                matrix++
                val rawWord = prefix + coda
                val expected = onset + cancelForm + coda
                checkEq(
                    "B2 $rawWord",
                    TelexEngine.compose(rawWord), expected,
                )
                checkEq(
                    "B2 commit $rawWord",
                    TelexEngine.composeForCommit(rawWord), expected,
                )
            }
        }
    }
    // dd family: dad + coda, moi coda
    for (coda in codas) {
        matrix++
        checkEq(
            "B2 dadd$coda",
            TelexEngine.compose("dadd$coda"), "dadd$coda",
        )
    }
    println("B2 matrix cases=$matrix")
    // Vi du tester + intermediate khong hoi chu
    for ((rawWord, expected) in mapOf(
        "caaac" to "caac", "cawwn" to "cawn",
        "cowwn" to "cown", "cuwwn" to "cuwn",
        "daddn" to "daddn", "hoawwc" to "hoawc",
        "caaacs" to "caacs", "caaas" to "caas",
        "cawnw" to "cawn", "hoawcw" to "hoawc",
        "dadnd" to "dadn", "cuwnw" to "cuwn",
    )) {
        checkEq("B2 ex $rawWord", TelexEngine.compose(rawWord), expected)
    }
    // Ho da chot giu nguyen
    for ((rawWord, expected) in mapOf(
        "cook" to "cook", "database" to "database",
        "daddy" to "daddy", "powwow" to "powow",
        "caaca" to "câc", "cassc" to "casc",
        "canssn" to "cansn", "chaof" to "chào",
        "tieengs" to "tiếng", "hoawjc" to "hoặc",
        "office" to "ofice", "coffee" to "cofee",
    )) {
        checkEq(
            "settled $rawWord",
            TelexEngine.compose(rawWord), expected,
        )
    }
    checkEq(
        "settled office commit",
        TelexEngine.composeForCommit("office"), "office",
    )

    // B3 app-button: chao gui, clear chua echo, go cook
    for (api34 in listOf(true, false)) {
        val sim = Sim(api34 = api34)
        sim.type("chaof")
        sim.finalize()
        checkEq("app truoc gui api34=$api34", sim.text.toString(), "chào")
        val oldCursor = sim.selStart
        sim.text.clear(); sim.selStart = 0; sim.selEnd = 0
        // echo clear tre, go tin moi truoc
        sim.holdEchoes = true
        sim.type("cook")
        checkEq(
            "app go cook truoc echo api34=$api34",
            sim.text.toString(), "cook",
        )
        val v = sim.det.onSelection(oldCursor, oldCursor, 0, 0)
        sim.holdEchoes = false
        sim.deliverEchoes()
        check(
            "app clear tre khong reset api34=$api34",
            v != DeterministicEditor.SelectionVerdict
                .MISMATCH_RESET &&
                sim.det.sentDisplay == "cook" &&
                sim.det.expectedCursor == 4,
            "v=$v display=${sim.det.sentDisplay} " +
                "cursor=${sim.det.expectedCursor}",
        )
        sim.key('s')
        checkEq(
            "app go tiep sau clear api34=$api34",
            sim.text.toString(), "cooks",
        )
    }

    // B3 NEWLINE app-gui: aa truoc clear echo, ns -> an sac
    for (api34 in listOf(true, false)) {
        val sim = Sim(api34 = api34)
        sim.type("cook")
        sim.finalize()
        sim.execute(sim.det.commitBoundary("\n"))
        sim.det.notePossibleExternalClear()
        sim.deliverEchoes()
        val oldCursor = sim.selStart
        sim.text.clear(); sim.selStart = 0; sim.selEnd = 0
        sim.holdEchoes = true
        sim.type("aa")
        checkEq(
            "newline aa truoc echo api34=$api34",
            sim.text.toString(), "â",
        )
        val v = sim.det.onSelection(oldCursor, oldCursor, 0, 0)
        sim.holdEchoes = false
        sim.deliverEchoes()
        check(
            "newline clear tre khong reset api34=$api34",
            v != DeterministicEditor.SelectionVerdict
                .MISMATCH_RESET &&
                sim.det.sentDisplay == "â" &&
                sim.det.expectedCursor == 1,
            "v=$v display=${sim.det.sentDisplay} " +
                "cursor=${sim.det.expectedCursor}",
        )
        sim.type("ns")
        checkEq(
            "newline aans api34=$api34",
            sim.text.toString(), "ấn",
        )
    }

    // B3 Enter ACTION giu nguyen
    run {
        val sim = Sim(api34 = false)
        sim.type("cook")
        sim.finalize()
        sim.det.noteEnterKey()
        val oldCursor = sim.selStart
        sim.text.clear(); sim.selStart = 0; sim.selEnd = 0
        sim.holdEchoes = true
        sim.type("aa")
        val v = sim.det.onSelection(oldCursor, oldCursor, 0, 0)
        check(
            "enter clear tre khong reset",
            v != DeterministicEditor.SelectionVerdict
                .MISMATCH_RESET &&
                sim.det.sentDisplay == "â",
            "v=$v display=${sim.det.sentDisplay}",
        )
        sim.key('n')
        checkEq("enter go tiep", sim.text.toString(), "ân")
    }

    // NEWLINE thuong + tap settled khong bi stale clear nuot
    run {
        val sim = Sim()
        sim.type("cook")
        sim.finalize()
        sim.execute(sim.det.commitBoundary("\n"))
        sim.det.notePossibleExternalClear()
        sim.deliverEchoes()
        sim.type("book")
        checkEq(
            "newline thuong", sim.text.toString(), "cook\nbook",
        )
        // tap ve 5 (diem sau newline) roi tap ve 0: ca hai
        // la tap that, khong phai echo clear stale.
        val v1 = sim.det.onSelection(9, 9, 5, 5)
        check(
            "tap ve 5 mismatch",
            v1 == DeterministicEditor.SelectionVerdict
                .MISMATCH_RESET,
            "v=$v1",
        )
        sim.raw.clear()
        val v2 = sim.det.onSelection(5, 5, 0, 0)
        check(
            "tap 5 ve 0 khong bi stale nuot",
            v2 == DeterministicEditor.SelectionVerdict
                .MISMATCH_RESET &&
                sim.det.expectedCursor == 0,
            "v=$v2 cursor=${sim.det.expectedCursor}",
        )
    }

    // Residual stale replay: echo trung lap khong reset
    run {
        val det = DeterministicEditor()
        det.seedInitialSelection(0, 0)
        det.syncTo("c")
        val v1 = det.onSelection(0, 0, 1, 1)
        val v2 = det.onSelection(0, 0, 1, 1)
        check(
            "stale replay khong reset",
            v1 == DeterministicEditor.SelectionVerdict.OWN_ECHO &&
                v2 == DeterministicEditor.SelectionVerdict
                    .OWN_ECHO &&
                det.sentDisplay == "c",
            "v1=$v1 v2=$v2 display=${det.sentDisplay}",
        )
    }

    // Residual append false-not-do hau kiem sua 1 lan
    run {
        val sim = Sim(swallowAppendOnce = true)
        sim.type("cook")
        checkEq(
            "append false-not-do repair",
            sim.text.toString(), "cook",
        )
    }

    // Residual replaceText nuot commit mot phan hau kiem
    run {
        val sim = Sim(replacePartialOnce = true)
        sim.type("cook")
        checkEq(
            "replaceText partial repair",
            sim.text.toString(), "cook",
        )
    }

    // Cook/cau Anh-Viet giu nguyen ca hai duong editor
    for (api34 in listOf(true, false)) {
        val sim = Sim(api34 = api34)
        for (token in listOf("xin", "chaof", "office", "cook")) {
            sim.type(token)
            sim.finalize()
            sim.execute(sim.det.commitBoundary(" "))
            sim.deliverEchoes()
        }
        checkEq(
            "cau api34=$api34", sim.text.toString(),
            "xin chào office cook ",
        )
        check(
            "cau khong mismatch api34=$api34",
            sim.mismatch == 0, "mismatch=${sim.mismatch}",
        )
    }

    println("v72 harness: $passed pass, $failed fail")
    if (failed > 0) kotlin.system.exitProcess(1)
}
