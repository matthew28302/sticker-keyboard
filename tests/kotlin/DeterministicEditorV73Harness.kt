import com.meowlish.stickerkeyboard.DeterministicEditor
import com.meowlish.stickerkeyboard.telex.TelexEngine
import java.text.Normalizer

/**
 * Harness v7.1 vong 3 (tester FAIL cook moi nhip):
 * 1. Editor NFD luu co^ = c+o+U+0302: echo settle 2->3
 *    khong mismatch-reset, echo tre thi deleteCount that
 *    xoa tron o^ phan ra, khong xoa rieng dau ket hop
 *    thanh co+ook. Moi nguyen am a^/e^/o^/o+/u+/a(/d- +
 *    dau thanh phan ra, huy modifier + coda.
 * 2. replaceText API34 tra false-not-doing: hau kiem chung
 *    minh chua lam thi fallback delete+commit 1 lan;
 *    false-sau-khi-da-lam khong nhan doi; throw fallback.
 * Sim mirror executeDetOps Service vong 3: analyzeReplace-
 * Before truoc Replace, hau kiem append co dau khi chua
 * biet dang editor, verify replace/append theo
 * commandFailed, repair NOT_DONE/DELETE/COMMIT_SWALLOWED.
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

private fun nfd(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD)

private fun checkEq(name: String, actual: String, expected: String) =
    check(
        name, nfc(actual) == nfc(expected),
        "actual=<$actual> nfc=<${nfc(actual)}> " +
            "expected=<$expected>",
    )

private enum class ReplaceMode {
    OK,
    FALSE_NOT_DO,
    FALSE_AFTER_DO,
    THROW_NOT_DO,
    PARTIAL_DELETE_ONLY,
    FALSE_NOT_DO_ONCE,
}

private class Sim(
    val api34: Boolean = true,
    val decomposes: Boolean = false,
    var replaceMode: ReplaceMode = ReplaceMode.OK,
    var swallowAppendOnce: Boolean = false,
    var appendFalseAfterDoOnce: Boolean = false,
) {
    val det = DeterministicEditor()
    val text = StringBuilder()
    var selStart = 0
    var selEnd = 0
    var raw = StringBuilder()
    val echoQueue = ArrayDeque<IntArray>()
    var mismatch = 0
    var holdEchoes = false
    var coalesceEchoes = false
    private var replaceFalseOnceUsed = false

    init {
        det.seedInitialSelection(0, 0)
    }

    private fun stored(s: String): String =
        if (decomposes) nfd(s) else s

    fun deliverEchoes() {
        if (coalesceEchoes && echoQueue.size > 1) {
            val first = echoQueue.first()
            val last = echoQueue.last()
            echoQueue.clear()
            echoQueue.addLast(
                intArrayOf(first[0], first[1], last[2], last[3]),
            )
        }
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
        if (oldS != selStart || oldE != selEnd) {
            echoQueue.addLast(intArrayOf(oldS, oldE, selStart, selEnd))
        }
    }

    private fun commitAtSelection(s: String) {
        val storedText = stored(s)
        text.replace(selStart, selEnd, storedText)
        selStart += storedText.length
        selEnd = selStart
    }

    private fun deleteBeforeSelection(count: Int) {
        val from = maxOf(0, selStart - count)
        text.delete(from, selStart)
        selEnd -= (selStart - from)
        selStart = from
    }

    fun execute(ops: List<DeterministicEditor.Op>) {
        val replaceVerify = mutableListOf<
            Pair<DeterministicEditor.Op.Replace, Boolean>>()
        val appendVerify = mutableListOf<
            Pair<DeterministicEditor.Op.Append, Boolean>>()
        for (op in ops) {
            val oldS = selStart
            val oldE = selEnd
            when (op) {
                is DeterministicEditor.Op.Append -> {
                    if (op.text.isNotEmpty() ||
                        op.selectionLength > 0
                    ) {
                        when {
                            swallowAppendOnce &&
                                op.text.isNotEmpty() -> {
                                swallowAppendOnce = false
                                appendVerify.add(op to true)
                            }
                            appendFalseAfterDoOnce &&
                                op.text.isNotEmpty() -> {
                                appendFalseAfterDoOnce = false
                                commitAtSelection(op.text)
                                appendVerify.add(op to true)
                            }
                            else -> {
                                commitAtSelection(op.text)
                                if (!det.editorFormKnown &&
                                    det.hasDecomposable(op.text)
                                ) {
                                    appendVerify.add(op to false)
                                }
                            }
                        }
                    }
                }
                is DeterministicEditor.Op.Replace -> {
                    var effectiveOp = op
                    var commandFailed = false
                    val expectedBeforeLen =
                        op.replaceEnd - op.selectionLength
                    val needSnapshot =
                        (api34 && op.replaceStart >= 0 &&
                            expectedBeforeLen > 0) ||
                            (!det.editorFormKnown &&
                                det.hasDecomposable(op.oldDisplay))
                    var snapshot: String? = null
                    var snapshotWindow = 0
                    if (needSnapshot) {
                        snapshotWindow = maxOf(
                            if (api34 && op.replaceStart >= 0) {
                                expectedBeforeLen + 1
                            } else {
                                0
                            },
                            det.nfdLength(op.oldDisplay) + 2,
                        )
                        snapshot = text.substring(
                            maxOf(0, selStart - snapshotWindow),
                            selStart,
                        )
                        effectiveOp = det.analyzeReplaceBefore(
                            snapshot, op,
                        )
                    }
                    val rangeStale = api34 &&
                        effectiveOp.replaceStart >= 0 &&
                        expectedBeforeLen > 0 &&
                        snapshot?.let {
                            it.length < snapshotWindow &&
                                it.length < expectedBeforeLen
                        } == true
                    var useReplace = api34 &&
                        effectiveOp.replaceStart >= 0 &&
                        effectiveOp.replaceEnd >=
                        effectiveOp.replaceStart &&
                        !rangeStale
                    if (useReplace) {
                        val mode = if (
                            replaceMode ==
                            ReplaceMode.FALSE_NOT_DO_ONCE &&
                            replaceFalseOnceUsed
                        ) {
                            ReplaceMode.OK
                        } else {
                            replaceMode
                        }
                        when (mode) {
                            ReplaceMode.OK,
                            ReplaceMode.FALSE_AFTER_DO -> {
                                val storedText =
                                    stored(effectiveOp.text)
                                text.replace(
                                    effectiveOp.replaceStart,
                                    effectiveOp.replaceEnd,
                                    storedText,
                                )
                                selStart =
                                    effectiveOp.replaceStart +
                                    storedText.length
                                selEnd = selStart
                                if (mode ==
                                    ReplaceMode.FALSE_AFTER_DO
                                ) {
                                    commandFailed = true
                                }
                            }
                            ReplaceMode.FALSE_NOT_DO,
                            ReplaceMode.FALSE_NOT_DO_ONCE -> {
                                replaceFalseOnceUsed = true
                                commandFailed = true
                            }
                            ReplaceMode.THROW_NOT_DO ->
                                useReplace = false
                            ReplaceMode.PARTIAL_DELETE_ONLY -> {
                                text.delete(
                                    effectiveOp.replaceStart,
                                    effectiveOp.replaceEnd,
                                )
                                selStart = effectiveOp.replaceStart
                                selEnd = selStart
                            }
                        }
                    }
                    if (!useReplace && !commandFailed) {
                        deleteBeforeSelection(
                            effectiveOp.deleteCount,
                        )
                        if (effectiveOp.text.isNotEmpty() ||
                            effectiveOp.selectionLength > 0
                        ) {
                            commitAtSelection(effectiveOp.text)
                        }
                    }
                    record(oldS, oldE)
                    replaceVerify.add(effectiveOp to commandFailed)
                    continue
                }
                is DeterministicEditor.Op.DeleteBefore -> {
                    deleteBeforeSelection(op.count)
                }
                is DeterministicEditor.Op.DeleteSelection -> {
                    text.delete(selStart, selEnd)
                    selEnd = selStart
                }
            }
            record(oldS, oldE)
        }
        for ((op, failedFlag) in replaceVerify) {
            verifyReplace(op, failedFlag)
        }
        for ((op, failedFlag) in appendVerify) {
            verifyAppend(op, failedFlag)
        }
    }

    private fun snapshotBefore(window: Int): String =
        text.substring(maxOf(0, selStart - window), selStart)

    private fun verifyReplace(
        op: DeterministicEditor.Op.Replace,
        commandFailed: Boolean,
    ) {
        val initialExpected = det.expectedCursor
        val window = maxOf(
            det.nfdLength(op.newDisplay),
            det.nfdLength(op.oldDisplay) + det.nfdLength(op.text),
        ) + 2 + if (initialExpected in 0..512) {
            initialExpected
        } else {
            0
        }
        fun classify(failed: Boolean) =
            det.classifyReplaceReadback(
                snapshotBefore(window), op,
                actualCursor = if (initialExpected in 0..512 &&
                    selStart < window
                ) {
                    selStart
                } else {
                    -1
                },
                expectedCursorPos = det.expectedCursor,
                commandFailed = failed,
            )
        fun correctedDelete(): Int {
            val prefixLength =
                (op.newDisplay.length - op.text.length)
                    .coerceIn(0, op.oldDisplay.length)
            val deleted = op.oldDisplay.substring(prefixLength)
            return if (det.editorDecomposes) {
                det.editorTextLength(deleted)
            } else {
                op.deleteCount
            }
        }
        val oldS = selStart
        val oldE = selEnd
        when (classify(commandFailed)) {
            DeterministicEditor.ReadbackVerdict.OK,
            DeterministicEditor.ReadbackVerdict.PARTIAL,
            DeterministicEditor.ReadbackVerdict.UNKNOWN -> Unit
            DeterministicEditor.ReadbackVerdict.NOT_DONE -> {
                deleteBeforeSelection(correctedDelete())
                if (op.text.isNotEmpty() ||
                    op.selectionLength > 0
                ) {
                    commitAtSelection(op.text)
                }
                record(oldS, oldE)
                val verdict = classify(true)
                if (verdict !=
                    DeterministicEditor.ReadbackVerdict.OK &&
                    verdict !=
                    DeterministicEditor.ReadbackVerdict.UNKNOWN
                ) {
                    det.abandonToken()
                    raw.clear()
                }
            }
            DeterministicEditor.ReadbackVerdict
                .DELETE_SWALLOWED -> {
                val deleteCount = correctedDelete()
                val tailLength = det.editorTextLength(op.text)
                val fromStart = if (det.expectedCursor >= 0) {
                    det.expectedCursor + deleteCount - tailLength
                } else {
                    -1
                }
                deleteBeforeSelection(tailLength + deleteCount)
                if (op.text.isNotEmpty() ||
                    op.selectionLength > 0
                ) {
                    commitAtSelection(op.text)
                }
                record(oldS, oldE)
                if (fromStart >= 0) {
                    det.noteDeleteSwallowedRepair(
                        fromStart, tailLength, deleteCount,
                    )
                }
            }
            DeterministicEditor.ReadbackVerdict
                .COMMIT_SWALLOWED -> {
                commitAtSelection(op.text)
                record(oldS, oldE)
            }
        }
    }

    private fun verifyAppend(
        op: DeterministicEditor.Op.Append,
        commandFailed: Boolean,
    ) {
        val initialExpected = det.expectedCursor
        if (initialExpected < 0) return
        val window = det.nfdLength(op.text) +
            det.nfdLength(op.newDisplay) + 2 +
            if (initialExpected in 0..512) initialExpected else 0
        fun classify(failed: Boolean) =
            det.classifyAppendReadback(
                snapshotBefore(window), op,
                actualCursor = if (initialExpected in 0..512 &&
                    selStart < window
                ) {
                    selStart
                } else {
                    -1
                },
                expectedCursorPos = det.expectedCursor,
                commandFailed = failed,
            )
        if (classify(commandFailed) !=
            DeterministicEditor.AppendReadbackVerdict.NOT_DONE
        ) {
            return
        }
        val oldS = selStart
        val oldE = selEnd
        commitAtSelection(op.text)
        record(oldS, oldE)
        if (classify(true) ==
            DeterministicEditor.AppendReadbackVerdict.NOT_DONE &&
            op.newDisplay.isNotEmpty() &&
            det.sentDisplay == op.newDisplay
        ) {
            det.noteVerifiedDisplay(op.oldDisplay)
        }
    }

    fun key(ch: Char) {
        raw.append(ch)
        execute(det.syncTo(TelexEngine.compose(raw.toString())))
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
        if (!holdEchoes) deliverEchoes()
    }

    fun boundary(s: String) {
        execute(det.commitBoundary(s))
        if (!holdEchoes) deliverEchoes()
    }
}

fun main() {
    // Cong chinh cook: NFD/NFC x api34 x echo settle/tre/gop
    // x replaceText false/throw/partial.
    for (decomposes in listOf(false, true)) {
        for (api34 in listOf(false, true)) {
            for (mode in ReplaceMode.values()) {
                for (echoMode in listOf("settle", "late", "coalesce")) {
                    val sim = Sim(
                        api34 = api34,
                        decomposes = decomposes,
                        replaceMode = mode,
                    )
                    sim.holdEchoes = echoMode == "late"
                    sim.coalesceEchoes = echoMode == "coalesce"
                    sim.type("cook")
                    if (echoMode == "late") {
                        sim.holdEchoes = false
                        sim.deliverEchoes()
                    }
                    val label = "cook nfd=$decomposes api34=$api34 " +
                        "mode=$mode echo=$echoMode"
                    checkEq(label, sim.text.toString(), "cook")
                    check(
                        "$label no mismatch",
                        sim.mismatch == 0,
                        "mismatch=${sim.mismatch} " +
                            "display=${sim.det.sentDisplay}",
                    )
                    check(
                        "$label cursor",
                        sim.det.expectedCursor == sim.selStart,
                        "expected=${sim.det.expectedCursor} " +
                            "actual=${sim.selStart}",
                    )
                    if (decomposes) {
                        check(
                            "$label learned decomposes",
                            sim.det.editorDecomposes,
                        )
                    }
                }
            }
        }
    }

    // Intermediate co^ dung dang that trong editor NFD.
    run {
        val sim = Sim(decomposes = true)
        sim.type("coo")
        check(
            "NFD co^ stored decomposed",
            sim.text.toString() == nfd("cô") &&
                sim.selStart == 3,
            "text codes=" +
                sim.text.toString().map { it.code } +
                " sel=${sim.selStart}",
        )
        sim.key('k')
        checkEq("NFD co^k -> cook", sim.text.toString(), "cook")
    }

    // Moi ho nguyen am + dau thanh + huy modifier + coda,
    // NFD + echo tre + replaceText false-not-do.
    val words = mapOf(
        "caa" to "câ", "mee" to "mê", "coo" to "cô",
        "cow" to "cơ", "cuw" to "cư", "caw" to "că",
        "dd" to "đ", "caas" to "cấ", "mees" to "mế",
        "coos" to "cố", "cows" to "cớ", "cuws" to "cứ",
        "caws" to "cắ", "ddas" to "đá", "caafn" to "cần",
        "tieengs" to "tiếng", "Vieetj" to "Việt",
        "dduwowcj" to "được", "nguoiwf" to "người",
        "caaac" to "caac", "meeen" to "meen",
        "cooon" to "coon", "cowwn" to "cown",
        "cuwwn" to "cuwn", "cawwn" to "cawn",
        "daddn" to "daddn", "caasz" to "câ",
        "coosf" to "cồ", "cowsx" to "cỡ",
        "office" to "ofice", "coffee" to "cofee",
        "database" to "database",
    )
    for ((rawWord, expected) in words) {
        for (api34 in listOf(false, true)) {
            val sim = Sim(
                api34 = api34,
                decomposes = true,
                replaceMode = ReplaceMode.FALSE_NOT_DO,
            )
            sim.holdEchoes = true
            sim.type(rawWord)
            sim.holdEchoes = false
            sim.deliverEchoes()
            checkEq(
                "NFD false $rawWord api34=$api34",
                sim.text.toString(), expected,
            )
            check(
                "NFD false $rawWord no mismatch api34=$api34",
                sim.mismatch == 0,
                "mismatch=${sim.mismatch}",
            )
            sim.finalize()
            sim.boundary(" ")
            checkEq(
                "NFD false $rawWord space api34=$api34",
                sim.text.toString(),
                TelexEngine.composeForCommit(rawWord) + " ",
            )
        }
    }

    // Doan Anh-Viet, NFD, echo tre, replace false mot lan.
    for (api34 in listOf(false, true)) {
        val sim = Sim(
            api34 = api34,
            decomposes = true,
            replaceMode = ReplaceMode.FALSE_NOT_DO_ONCE,
        )
        sim.holdEchoes = true
        for (token in listOf(
            "xin", "chaof", "office", "cook", "tieengs",
            "Vieetj", "database", "dduwowcj",
        )) {
            sim.type(token)
            sim.finalize()
            sim.boundary(" ")
        }
        sim.holdEchoes = false
        sim.deliverEchoes()
        checkEq(
            "doan Anh-Viet NFD api34=$api34",
            sim.text.toString(),
            "xin chào office cook tiếng Việt database được ",
        )
        check(
            "doan Anh-Viet no mismatch api34=$api34",
            sim.mismatch == 0, "mismatch=${sim.mismatch}",
        )
    }

    // Enter khong hoi chu + clear echo tre, NFD.
    for (api34 in listOf(false, true)) {
        val sim = Sim(api34 = api34, decomposes = true)
        sim.type("chaof")
        sim.finalize()
        checkEq(
            "enter truoc gui api34=$api34",
            sim.text.toString(), "chào",
        )
        sim.det.noteEnterKey()
        val oldCursor = sim.selStart
        sim.text.clear(); sim.selStart = 0; sim.selEnd = 0
        sim.holdEchoes = true
        sim.type("aa")
        val v = sim.det.onSelection(oldCursor, oldCursor, 0, 0)
        sim.holdEchoes = false
        sim.deliverEchoes()
        check(
            "enter clear tre NFD api34=$api34",
            v != DeterministicEditor.SelectionVerdict
                .MISMATCH_RESET &&
                sim.det.sentDisplay == "â",
            "v=$v display=${sim.det.sentDisplay}",
        )
        sim.type("ns")
        checkEq(
            "enter go tiep NFD api34=$api34",
            sim.text.toString(), "ấn",
        )
    }

    // Append co dau dau tien hoc dang, huy modifier sau do.
    run {
        val sim = Sim(decomposes = true)
        // Boi den x (0..1), token moi a^ thay vung chon.
        sim.text.append("x"); sim.selStart = 0; sim.selEnd = 1
        sim.det.onSelection(0, 0, 0, 1)
        sim.execute(sim.det.startTokenReplacingSelection("â"))
        sim.deliverEchoes()
        check(
            "append a^ NFD learned",
            sim.det.editorDecomposes &&
                sim.text.toString() == nfd("â") &&
                sim.det.expectedCursor == 2,
            "text=${sim.text} cursor=${sim.det.expectedCursor}",
        )
        sim.raw.append("aaa")
        sim.execute(sim.det.syncTo("aa"))
        sim.deliverEchoes()
        checkEq("huy a^ -> aa NFD", sim.text.toString(), "aa")
    }

    // External commit co dau roi go cook: range khong lech.
    run {
        val sim = Sim(decomposes = true)
        sim.det.noteExternalCommit("chào ")
        sim.execute(
            listOf(
                DeterministicEditor.Op.Append("chào ", 0),
            ),
        )
        sim.deliverEchoes()
        check(
            "external chao learned",
            sim.det.editorDecomposes &&
                sim.det.expectedCursor == sim.selStart,
            "expected=${sim.det.expectedCursor} " +
                "actual=${sim.selStart}",
        )
        sim.type("cook")
        checkEq(
            "external + cook NFD",
            sim.text.toString(), "chào cook",
        )
    }

    // Append false-not-do / false-after-do.
    for (decomposes in listOf(false, true)) {
        val sim = Sim(
            decomposes = decomposes, swallowAppendOnce = true,
        )
        sim.type("cook")
        checkEq(
            "append false-not-do nfd=$decomposes",
            sim.text.toString(), "cook",
        )
        val sim2 = Sim(
            decomposes = decomposes,
            appendFalseAfterDoOnce = true,
        )
        sim2.type("cook")
        checkEq(
            "append false-after-do nfd=$decomposes",
            sim2.text.toString(), "cook",
        )
    }

    // Classify truc tiep: false + anh chup cu = NOT_DONE,
    // true + anh chup cu = UNKNOWN (bat dong bo), false +
    // anh chup moi = OK.
    run {
        val det = DeterministicEditor()
        det.seedInitialSelection(0, 0)
        det.syncTo("c"); det.syncTo("co")
        val ops = det.syncTo("cô")
        val op = ops.single() as DeterministicEditor.Op.Replace
        check(
            "classify NOT_DONE khi false",
            det.classifyReplaceReadback(
                "co", op, actualCursor = 2,
                expectedCursorPos = 2, commandFailed = true,
            ) == DeterministicEditor.ReadbackVerdict.NOT_DONE,
        )
        check(
            "classify UNKNOWN khi true anh chup cu",
            det.classifyReplaceReadback(
                "co", op, actualCursor = 2,
                expectedCursorPos = 2, commandFailed = false,
            ) == DeterministicEditor.ReadbackVerdict.UNKNOWN,
        )
        check(
            "classify OK false-after-do NFD",
            det.classifyReplaceReadback(
                nfd("cô"), op, actualCursor = 3,
                expectedCursorPos = 2, commandFailed = true,
            ) == DeterministicEditor.ReadbackVerdict.OK &&
                det.editorDecomposes &&
                det.expectedCursor == 3,
            "expected=${det.expectedCursor}",
        )
        val ops2 = det.syncTo("cook")
        val op2 = ops2.single() as DeterministicEditor.Op.Replace
        check(
            "deleteCount o^ phan ra = 2",
            op2.deleteCount == 2 &&
                op2.replaceStart == 1 && op2.replaceEnd == 3,
            "op=$op2",
        )
    }

    // Readopt chu phan ra: xoa theo do dai that, them dau.
    run {
        val sim = Sim(decomposes = true)
        sim.text.append(nfd("cô"))
        sim.selStart = 3; sim.selEnd = 3
        sim.det.onSelection(0, 0, 3, 3)
        val beforeRaw = sim.text.toString()
        val word = nfc(beforeRaw)
        val actualLen =
            sim.det.suffixActualLength(beforeRaw, word)
        check(
            "readopt actual length co^ = 3",
            actualLen == 3, "actualLen=$actualLen",
        )
        sim.text.delete(3 - (actualLen ?: 0), 3)
        sim.selStart = 0; sim.selEnd = 0
        sim.det.noteReadopted(actualLen ?: 0, word.length)
        sim.raw.append("coos")
        sim.execute(
            sim.det.syncTo(TelexEngine.compose("coos")),
        )
        sim.deliverEchoes()
        checkEq("readopt co^ + s", sim.text.toString(), "cố")
    }

    // Surrogate: deleteCount cap surrogate = 2, prefix
    // khong cat giua cap.
    run {
        val det = DeterministicEditor()
        det.seedInitialSelection(0, 0)
        det.syncTo("😀")
        val ops = det.syncTo("a")
        val op = ops.single() as DeterministicEditor.Op.Replace
        check(
            "surrogate deleteCount=2",
            op.deleteCount == 2 && op.keyDeletePresses == 1,
            "op=$op",
        )
        val det2 = DeterministicEditor()
        det2.seedInitialSelection(0, 0)
        det2.syncTo("a😀")
        val ops2 = det2.syncTo("a😀b")
        check(
            "surrogate append sau emoji",
            ops2.single() is DeterministicEditor.Op.Append,
            "ops=$ops2",
        )
    }

    // Backspace grapheme phan ra qua deleteBefore count that.
    run {
        val sim = Sim(decomposes = true)
        sim.type("coo")
        sim.finalize()
        sim.deliverEchoes()
        // Token rong: xoa grapheme o^ (2 don vi phan ra).
        sim.execute(
            sim.det.deleteBefore(
                2, deletedDisplayLength = 1,
            ),
        )
        sim.deliverEchoes()
        checkEq(
            "backspace grapheme NFD",
            sim.text.toString(), "c",
        )
        check(
            "backspace tail NFC",
            sim.det.committedTail == "c",
            "tail=${sim.det.committedTail}",
        )
    }


    // Echo hoc NFD khi readback khong kha dung: settle va
    // tach buoc delete+commit.
    run {
        val det = DeterministicEditor()
        det.seedInitialSelection(0, 0)
        det.syncTo("c"); det.onSelection(0, 0, 1, 1)
        det.syncTo("co"); det.onSelection(1, 1, 2, 2)
        det.syncTo("cô")
        val v = det.onSelection(2, 2, 3, 3)
        check(
            "echo settle NFD hoc dang",
            v == DeterministicEditor.SelectionVerdict.OWN_ECHO &&
                det.editorDecomposes &&
                det.expectedCursor == 3 &&
                det.sentDisplay == "cô",
            "v=$v exp=${det.expectedCursor}",
        )
        val op = det.syncTo("cook").single()
            as DeterministicEditor.Op.Replace
        check(
            "echo settle deleteCount=2",
            op.deleteCount == 2, "op=$op",
        )
    }
    run {
        val det = DeterministicEditor()
        det.seedInitialSelection(0, 0)
        det.syncTo("c"); det.onSelection(0, 0, 1, 1)
        det.syncTo("co"); det.onSelection(1, 1, 2, 2)
        det.syncTo("cô")
        det.onSelection(2, 2, 1, 1)
        val v = det.onSelection(1, 1, 3, 3)
        check(
            "echo tach buoc NFD hoc dang",
            v == DeterministicEditor.SelectionVerdict.OWN_ECHO &&
                det.editorDecomposes &&
                det.expectedCursor == 3,
            "v=$v exp=${det.expectedCursor}",
        )
    }
    // Autocomplete tail bat dau tai con tro that NFD.
    run {
        val det = DeterministicEditor()
        det.seedInitialSelection(0, 0)
        det.syncTo("c"); det.syncTo("co"); det.syncTo("cô")
        val v = det.onSelection(3, 3, 3, 5)
        check(
            "autocomplete tail NFD",
            v == DeterministicEditor.SelectionVerdict
                .AUTOCOMPLETE_TAIL &&
                det.editorDecomposes &&
                det.expectedCursor == 3,
            "v=$v exp=${det.expectedCursor}",
        )
    }

    // Append co dau false-not-do: repair commit lai 1 lan.
    run {
        val sim = Sim(
            decomposes = true, swallowAppendOnce = true,
        )
        sim.det.noteExternalCommit("chào ")
        sim.execute(
            listOf(DeterministicEditor.Op.Append("chào ", 0)),
        )
        sim.deliverEchoes()
        checkEq(
            "append chao false-not-do repair",
            sim.text.toString(), "chào ",
        )
        sim.type("cook")
        checkEq(
            "append chao repair + cook",
            sim.text.toString(), "chào cook",
        )
    }

    // Uppercase + huy dau thanh giu mu.
    for ((rawWord, expected) in mapOf(
        "CAA" to "CÂ", "COOS" to "CỐ", "DDA" to "ĐA",
        "coosz" to "cô", "caasz" to "câ",
    )) {
        val sim = Sim(
            decomposes = true,
            replaceMode = ReplaceMode.FALSE_NOT_DO,
        )
        sim.holdEchoes = true
        sim.type(rawWord)
        sim.holdEchoes = false
        sim.deliverEchoes()
        checkEq(
            "upper/cancel $rawWord",
            sim.text.toString(), expected,
        )
    }

    // App-button clear echo tre NFD (khong Enter bao truoc).
    run {
        val sim = Sim(decomposes = true)
        sim.type("chaof")
        sim.finalize()
        val oldCursor = sim.selStart
        sim.text.clear(); sim.selStart = 0; sim.selEnd = 0
        sim.holdEchoes = true
        sim.type("cook")
        val v = sim.det.onSelection(oldCursor, oldCursor, 0, 0)
        sim.holdEchoes = false
        sim.deliverEchoes()
        check(
            "app-button clear tre NFD",
            v != DeterministicEditor.SelectionVerdict
                .MISMATCH_RESET &&
                sim.det.sentDisplay == "cook" &&
                sim.det.expectedCursor == 4,
            "v=$v exp=${sim.det.expectedCursor} " +
                "disp=${sim.det.sentDisplay}",
        )
        sim.key('s')
        checkEq(
            "app-button go tiep NFD",
            sim.text.toString(), "cooks",
        )
    }

    // NEWLINE app-gui clear echo tre NFD.
    run {
        val sim = Sim(decomposes = true)
        sim.type("cook")
        sim.finalize()
        sim.boundary("\n")
        sim.det.notePossibleExternalClear()
        sim.deliverEchoes()
        val oldCursor = sim.selStart
        sim.text.clear(); sim.selStart = 0; sim.selEnd = 0
        sim.holdEchoes = true
        sim.type("aa")
        val v = sim.det.onSelection(oldCursor, oldCursor, 0, 0)
        sim.holdEchoes = false
        sim.deliverEchoes()
        check(
            "newline clear tre NFD",
            v != DeterministicEditor.SelectionVerdict
                .MISMATCH_RESET &&
                sim.det.sentDisplay == "â",
            "v=$v disp=${sim.det.sentDisplay}",
        )
        sim.type("ns")
        checkEq(
            "newline aans NFD", sim.text.toString(), "ấn",
        )
    }

    // Van ban dai >512: hau kiem hinh dang NOT_DONE van sua.
    run {
        val sim = Sim(
            decomposes = true,
            replaceMode = ReplaceMode.FALSE_NOT_DO,
        )
        sim.text.append("x".repeat(600))
        sim.selStart = 600; sim.selEnd = 600
        sim.det.onSelection(0, 0, 600, 600)
        sim.mismatch = 0
        sim.type("cook")
        check(
            "van ban dai cook cuoi",
            nfc(sim.text.toString()).endsWith("cook") &&
                sim.mismatch == 0,
            "tail=${sim.text.takeLast(12)} " +
                "mismatch=${sim.mismatch}",
        )
    }

    // syncTo("")/rut token co dau, replaceText false.
    run {
        val sim = Sim(
            decomposes = true,
            replaceMode = ReplaceMode.FALSE_NOT_DO,
        )
        sim.type("coo")
        sim.execute(sim.det.syncTo("c"))
        sim.deliverEchoes()
        checkEq(
            "rut co^ -> c false-not-do",
            sim.text.toString(), "c",
        )
    }

    // Suggestion sync tu dang thuong sang dang co dau.
    run {
        val sim = Sim(
            decomposes = true,
            replaceMode = ReplaceMode.FALSE_NOT_DO,
        )
        sim.execute(sim.det.syncTo("chao"))
        sim.execute(sim.det.syncTo("chào"))
        sim.deliverEchoes()
        checkEq(
            "suggestion chao -> chào NFD false",
            sim.text.toString(), "chào",
        )
        sim.raw.append("chaof")
        sim.key('x')
        checkEq(
            "suggestion go tiep",
            sim.text.toString(), "chão",
        )
    }

    println("v73 harness: $passed pass, $failed fail")
    if (failed > 0) kotlin.system.exitProcess(1)
}
