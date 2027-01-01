import com.meowlish.stickerkeyboard.DeterministicEditor
import com.meowlish.stickerkeyboard.telex.TelexEngine
import java.text.Normalizer

/**
 * Harness v7.1 vong 4 (tester FAIL ngoai cong chinh):
 * 1. Append false-not-do van ban dai >=512 (prefix600,
 *    mat space chao+cook) repair moi do dai.
 * 2. replaceText throw-after-do/throw-partial-delete di
 *    hau kiem NOT_DONE/PARTIAL nhu false, khong fallback mu.
 * 3. Partial insert-only/truncated/delete1+insert NFD
 *    (co^k/coo/coook) repair chung minh duoc.
 * 4. Editor phan ra mot phan tone-only (co sac = co^ +
 *    dau sac) hoc dang tung ky tu/thanh phan, lag2 doan
 *    Anh-Viet khong mismatch.
 * Residual: readback null false hoan hau kiem, stale
 * readback false-after-do xac nhan extracted, DeleteBefore
 * nuot, clear echo tre sau token moi + replay.
 * Sim mirror executeDetOps/verify Service vong 4.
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

private enum class Form { NFC, NFD, TONE_ONLY, MODIFIER_ONLY }

private fun storedForm(form: Form, s: String): String {
    if (form == Form.NFC) return nfc(s)
    if (form == Form.NFD) return nfd(s)
    // Gom base + cac dau ket hop: modifier/tone tach hay
    // gop doc lap bat ke thu tu canonical cua dau.
    val out = StringBuilder()
    val decomposed = nfd(s)
    var i = 0
    while (i < decomposed.length) {
        val base = decomposed[i].toString()
        i++
        val marks = mutableListOf<Char>()
        while (i < decomposed.length &&
            Character.getType(decomposed[i]) ==
            Character.NON_SPACING_MARK.toInt()
        ) {
            marks.add(decomposed[i])
            i++
        }
        var composedBase = base
        val separate = mutableListOf<Char>()
        for (mark in marks) {
            val isModifier = mark.code in
                setOf(0x0302, 0x0306, 0x031B)
            // Modifier-only: chu co modifier thi full tach
            // (tone gop truoc modifier khong tuong duong
            // canonical), chu chi tone thi gop.
            val decompose = if (form == Form.TONE_ONLY) {
                !isModifier
            } else {
                isModifier || marks.any {
                    it.code in setOf(0x0302, 0x0306, 0x031B)
                }
            }
            if (decompose) {
                separate.add(mark)
            } else {
                val composed = nfc(composedBase + mark)
                if (composed.length == 1) {
                    composedBase = composed
                } else {
                    separate.add(mark)
                }
            }
        }
        out.append(composedBase)
        for (mark in separate) out.append(mark)
    }
    return out.toString()
}

private enum class ReplaceMode {
    OK,
    FALSE_NOT_DO,
    FALSE_AFTER_DO,
    THROW_NOT_DO,
    THROW_AFTER_DO,
    THROW_PARTIAL_DELETE,
    PARTIAL_INSERT_ONLY,
    PARTIAL_INSERT_LAST,
    PARTIAL_TRUNCATED,
    PARTIAL_DELETE1_INSERT,
    FALSE_NOT_DO_ONCE,
}

private enum class AppendMode {
    OK,
    FALSE_NOT_DO_ONCE,
    FALSE_AFTER_DO_ONCE,
    THROW_NOT_DO_ONCE,
    THROW_AFTER_DO_ONCE,
    PARTIAL_TRUNCATED_ONCE,
}

private enum class Outcome { DONE, READBACK_NULL, ABANDONED }

private data class Pending(
    val op: DeterministicEditor.Op,
    val commandFailed: Boolean,
    val expectedCursor: Int,
    val batchId: Int,
)

private class Sim(
    val api34: Boolean = true,
    val form: Form = Form.NFC,
    var replaceMode: ReplaceMode = ReplaceMode.OK,
    var appendMode: AppendMode = AppendMode.OK,
) {
    val det = DeterministicEditor()
    val text = StringBuilder()
    var selStart = 0
    var selEnd = 0
    var raw = StringBuilder()
    val echoQueue = ArrayDeque<IntArray>()
    var mismatch = 0
    var echoLag = 0
    var coalesceEchoes = false
    var extractedCursorAvailable = true
    var readbackNullOnce = false
    var staleSnapshotOnce: Pair<String, Int>? = null
    var deleteFalseOnce = false
    var deleteThrowAfterDoOnce = false
    var deletePartialOnce = false
    private var replaceFalseOnceUsed = false
    private var appendModeUsed = false
    private val pending = mutableListOf<Pending>()
    private var retryingPending = false

    init {
        det.seedInitialSelection(0, 0)
    }

    private fun stored(s: String): String = storedForm(form, s)

    fun seedPrefix(prefix: String) {
        text.append(stored(prefix))
        selStart = text.length
        selEnd = selStart
        det.resetForFieldChange()
        det.seedInitialSelection(selStart, selEnd)
    }

    fun deliverEchoes(force: Boolean = false) {
        if (coalesceEchoes && echoQueue.size > 1) {
            val first = echoQueue.first()
            val last = echoQueue.last()
            echoQueue.clear()
            echoQueue.addLast(
                intArrayOf(first[0], first[1], last[2], last[3]),
            )
        }
        while (echoQueue.isNotEmpty() &&
            (force || echoQueue.size > echoLag)
        ) {
            val e = echoQueue.removeFirst()
            val v = det.onSelection(e[0], e[1], e[2], e[3])
            if (v == DeterministicEditor.SelectionVerdict
                    .MISMATCH_RESET
            ) {
                mismatch++
                if (System.getenv("V74_DEBUG") != null) {
                    println(
                        "DEBUG mismatch echo " +
                            e.joinToString(",") +
                            " display=${det.sentDisplay} " +
                            "expected=${det.expectedCursor}",
                    )
                }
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

    private fun snapshotBefore(window: Int): String =
        text.substring(maxOf(0, selStart - window), selStart)

    private data class Snap(val text: String, val cursor: Int)

    private fun readSnapshot(window: Int): Snap? {
        if (readbackNullOnce) {
            readbackNullOnce = false
            return null
        }
        staleSnapshotOnce?.let { (staleText, staleCursor) ->
            staleSnapshotOnce = null
            return Snap(staleText, staleCursor)
        }
        val before = snapshotBefore(window)
        val cursor = when {
            before.length < window -> before.length
            extractedCursorAvailable -> selStart
            else -> -1
        }
        return Snap(before, cursor)
    }

    private fun extractedSnapshot(window: Int): Snap =
        Snap(snapshotBefore(window), selStart)

    fun execute(ops: List<DeterministicEditor.Op>) {
        if (ops.isEmpty()) return
        if (!retryingPending && pending.isNotEmpty()) {
            val items = pending.toList()
            pending.clear()
            retryingPending = true
            try {
                for (item in items) {
                    val outcome = when (val op = item.op) {
                        is DeterministicEditor.Op.Replace ->
                            verifyReplace(
                                op, item.commandFailed,
                                item.expectedCursor, item.batchId,
                            )
                        is DeterministicEditor.Op.Append ->
                            verifyAppend(
                                op, item.commandFailed,
                                item.expectedCursor, item.batchId,
                            )
                        is DeterministicEditor.Op.DeleteBefore ->
                            verifyDelete(
                                op, item.commandFailed,
                                item.batchId,
                            )
                        is DeterministicEditor.Op.DeleteSelection ->
                            Outcome.DONE
                    }
                    if (outcome != Outcome.DONE) {
                        if (outcome == Outcome.READBACK_NULL) {
                            det.abandonToken()
                            raw.clear()
                        }
                        return
                    }
                }
            } finally {
                retryingPending = false
            }
        }
        val replaceVerify = mutableListOf<
            Pair<DeterministicEditor.Op.Replace, Boolean>>()
        val appendVerify = mutableListOf<
            Pair<DeterministicEditor.Op.Append, Boolean>>()
        val deleteVerify = mutableListOf<
            Pair<DeterministicEditor.Op.DeleteBefore, Boolean>>()
        for (op in ops) {
            val oldS = selStart
            val oldE = selEnd
            when (op) {
                is DeterministicEditor.Op.Append -> {
                    if (op.text.isNotEmpty() ||
                        op.selectionLength > 0
                    ) {
                        val mode = if (appendModeUsed) {
                            AppendMode.OK
                        } else {
                            appendMode
                        }
                        when (mode) {
                            AppendMode.OK -> {
                                commitAtSelection(op.text)
                                if ((!det.formKnownFor(op.text) &&
                                        det.hasDecomposable(
                                            op.text,
                                        )) ||
                                    op.text.length > 1 ||
                                    op.selectionLength > 0
                                ) {
                                    appendVerify.add(op to false)
                                }
                            }
                            AppendMode.FALSE_NOT_DO_ONCE,
                            AppendMode.THROW_NOT_DO_ONCE -> {
                                appendModeUsed = true
                                appendVerify.add(op to true)
                            }
                            AppendMode.FALSE_AFTER_DO_ONCE,
                            AppendMode.THROW_AFTER_DO_ONCE -> {
                                appendModeUsed = true
                                commitAtSelection(op.text)
                                appendVerify.add(op to true)
                            }
                            AppendMode.PARTIAL_TRUNCATED_ONCE -> {
                                appendModeUsed = true
                                commitAtSelection(
                                    op.text.dropLast(1),
                                )
                                appendVerify.add(op to true)
                            }
                        }
                    }
                }
                is DeterministicEditor.Op.Replace -> {
                    var effectiveOp = op
                    var commandFailed = false
                    val snapshotWindow =
                        det.nfdLength(op.oldDisplay) + 2
                    val snapshot = if (op.oldDisplay.isNotEmpty()) {
                        snapshotBefore(snapshotWindow)
                    } else {
                        null
                    }
                    if (snapshot != null) {
                        effectiveOp = det.analyzeReplaceBefore(
                            snapshot, op,
                        )
                    }
                    val suffixMismatch = snapshot != null &&
                        op.oldDisplay.isNotEmpty() &&
                        !det.nfc(snapshot)
                            .endsWith(op.oldDisplay)
                    val rangeStale = api34 &&
                        effectiveOp.replaceStart >= 0 &&
                        (suffixMismatch ||
                            (snapshot?.let {
                                it.length < snapshotWindow &&
                                    it.length <
                                    effectiveOp.replaceEnd -
                                    effectiveOp.selectionLength
                            } == true) ||
                            selStart !=
                            effectiveOp.replaceStart +
                            effectiveOp.deleteCount ||
                            selEnd != effectiveOp.replaceEnd)
                    val useReplace = api34 &&
                        effectiveOp.replaceStart >= 0 &&
                        effectiveOp.replaceEnd >=
                        effectiveOp.replaceStart &&
                        !rangeStale
                    val mode = if (
                        replaceMode ==
                        ReplaceMode.FALSE_NOT_DO_ONCE &&
                        replaceFalseOnceUsed
                    ) {
                        ReplaceMode.OK
                    } else {
                        replaceMode
                    }
                    fun doReplace() {
                        if (useReplace) {
                            val storedText =
                                stored(effectiveOp.text)
                            text.replace(
                                effectiveOp.replaceStart,
                                effectiveOp.replaceEnd,
                                storedText,
                            )
                            selStart = effectiveOp.replaceStart +
                                storedText.length
                            selEnd = selStart
                        } else {
                            deleteBeforeSelection(
                                effectiveOp.deleteCount,
                            )
                            if (effectiveOp.text.isNotEmpty() ||
                                effectiveOp.selectionLength > 0
                            ) {
                                commitAtSelection(effectiveOp.text)
                            }
                        }
                    }
                    when (mode) {
                        ReplaceMode.OK -> doReplace()
                        ReplaceMode.FALSE_AFTER_DO,
                        ReplaceMode.THROW_AFTER_DO -> {
                            doReplace()
                            commandFailed = true
                        }
                        ReplaceMode.FALSE_NOT_DO,
                        ReplaceMode.THROW_NOT_DO,
                        ReplaceMode.FALSE_NOT_DO_ONCE -> {
                            replaceFalseOnceUsed = true
                            commandFailed = true
                        }
                        ReplaceMode.THROW_PARTIAL_DELETE -> {
                            deleteBeforeSelection(
                                effectiveOp.deleteCount,
                            )
                            commandFailed = true
                        }
                        ReplaceMode.PARTIAL_INSERT_ONLY -> {
                            commitAtSelection(effectiveOp.text)
                            commandFailed = true
                        }
                        ReplaceMode.PARTIAL_INSERT_LAST -> {
                            commitAtSelection(
                                effectiveOp.text.takeLast(1),
                            )
                            commandFailed = true
                        }
                        ReplaceMode.PARTIAL_TRUNCATED -> {
                            deleteBeforeSelection(
                                effectiveOp.deleteCount,
                            )
                            commitAtSelection(
                                effectiveOp.text.dropLast(1),
                            )
                            commandFailed = true
                        }
                        ReplaceMode.PARTIAL_DELETE1_INSERT -> {
                            deleteBeforeSelection(1)
                            commitAtSelection(effectiveOp.text)
                            commandFailed = true
                        }
                    }
                    record(oldS, oldE)
                    replaceVerify.add(effectiveOp to commandFailed)
                    continue
                }
                is DeterministicEditor.Op.DeleteBefore -> {
                    when {
                        deleteFalseOnce -> {
                            deleteFalseOnce = false
                            deleteVerify.add(op to true)
                        }
                        deleteThrowAfterDoOnce -> {
                            deleteThrowAfterDoOnce = false
                            deleteBeforeSelection(op.count)
                            deleteVerify.add(op to true)
                        }
                        deletePartialOnce -> {
                            deletePartialOnce = false
                            deleteBeforeSelection(
                                (op.count - 1).coerceAtLeast(0),
                            )
                            deleteVerify.add(op to true)
                        }
                        else -> {
                            deleteBeforeSelection(op.count)
                            if (op.count > 1 ||
                                (op.deletedText.isNotEmpty() &&
                                    !det.formKnownFor(
                                        op.deletedText,
                                    ) &&
                                    det.hasDecomposable(
                                        op.deletedText,
                                    ))
                            ) {
                                deleteVerify.add(op to false)
                            }
                        }
                    }
                }
                is DeterministicEditor.Op.DeleteSelection -> {
                    text.delete(selStart, selEnd)
                    selEnd = selStart
                }
            }
            record(oldS, oldE)
        }
        for ((op, failedFlag) in replaceVerify) {
            val outcome = verifyReplace(op, failedFlag)
            if (outcome == Outcome.READBACK_NULL && failedFlag) {
                pending.add(
                    Pending(
                        op, failedFlag, det.expectedCursor,
                        det.lastCreatedBatchId(),
                    ),
                )
            }
        }
        for ((op, failedFlag) in appendVerify) {
            val outcome = verifyAppend(op, failedFlag)
            if (outcome == Outcome.READBACK_NULL && failedFlag) {
                pending.add(
                    Pending(
                        op, failedFlag, det.expectedCursor,
                        det.lastCreatedBatchId(),
                    ),
                )
            }
        }
        for ((op, failedFlag) in deleteVerify) {
            val outcome = verifyDelete(op, failedFlag)
            if (outcome == Outcome.READBACK_NULL && failedFlag) {
                pending.add(
                    Pending(
                        op, failedFlag, det.expectedCursor,
                        det.lastCreatedBatchId(),
                    ),
                )
            }
        }
    }

    private fun repairDeleteCommit(
        deleteCount: Int,
        textToCommit: String,
        selectionLength: Int = 0,
    ) {
        val oldS = selStart
        val oldE = selEnd
        if (deleteCount > 0) {
            deleteBeforeSelection(deleteCount)
            record(oldS, oldE)
        }
        if (textToCommit.isNotEmpty() || selectionLength > 0) {
            val midS = selStart
            val midE = selEnd
            commitAtSelection(textToCommit)
            record(midS, midE)
        }
    }

    private fun verifyReplace(
        op: DeterministicEditor.Op.Replace,
        commandFailed: Boolean,
        expectedOverride: Int? = null,
        batchId: Int? = null,
    ): Outcome {
        val expectedPos = expectedOverride ?: det.expectedCursor
        val detAtStart = det.expectedCursor
        fun currentExpected(): Int =
            if (detAtStart >= 0 && expectedPos >= 0) {
                expectedPos + (det.expectedCursor - detAtStart)
            } else {
                expectedPos
            }
        val window = maxOf(
            det.nfdLength(op.newDisplay),
            det.nfdLength(op.oldDisplay) +
                det.nfdLength(op.text),
        ) + 2
        fun classify(
            snap: Snap,
            failed: Boolean = commandFailed,
        ) = det.classifyReplaceReadback(
            snap.text, op, snap.cursor, currentExpected(),
            failed,
        )
        var snap = readSnapshot(window)
            ?: return Outcome.READBACK_NULL
        var verdict = classify(snap)
        if (verdict !=
            DeterministicEditor.ReadbackVerdict.OK &&
            snap.cursor < 0 &&
            expectedPos >= 0 && snap.text.length >= window
        ) {
            readSnapshot(expectedPos + window)?.let {
                val expandedVerdict = classify(it)
                if (expandedVerdict !=
                    DeterministicEditor.ReadbackVerdict.UNKNOWN ||
                    verdict ==
                    DeterministicEditor.ReadbackVerdict.UNKNOWN
                ) {
                    snap = it
                    verdict = expandedVerdict
                }
            }
        }
        val repairVerdicts = setOf(
            DeterministicEditor.ReadbackVerdict.NOT_DONE,
            DeterministicEditor.ReadbackVerdict.PARTIAL,
            DeterministicEditor.ReadbackVerdict.DELETE_SWALLOWED,
            DeterministicEditor.ReadbackVerdict.COMMIT_SWALLOWED,
        )
        if (commandFailed && verdict in repairVerdicts) {
            val extracted = extractedSnapshot(window)
            val extractedVerdict = classify(extracted)
            if (extractedVerdict ==
                DeterministicEditor.ReadbackVerdict.OK
            ) {
                return Outcome.DONE
            }
            if (extractedVerdict != verdict &&
                extractedVerdict !=
                DeterministicEditor.ReadbackVerdict.UNKNOWN
            ) {
                snap = extracted
                verdict = extractedVerdict
            }
        }
        fun correctedDelete(): Int =
            det.actualDeletedSuffixLength(snap.text, op)
        fun afterVerdict():
            DeterministicEditor.ReadbackVerdict? {
            val after = readSnapshot(window) ?: return null
            return classify(after, failed = true)
        }
        return when (verdict) {
            DeterministicEditor.ReadbackVerdict.OK,
            DeterministicEditor.ReadbackVerdict.UNKNOWN ->
                Outcome.DONE
            DeterministicEditor.ReadbackVerdict.NOT_DONE -> {
                det.noteReadbackForm(snap.text, op.oldDisplay)
                repairDeleteCommit(
                    correctedDelete(), op.text,
                    op.selectionLength,
                )
                val after = afterVerdict()
                    ?: return Outcome.READBACK_NULL
                if (after !=
                    DeterministicEditor.ReadbackVerdict.OK &&
                    after !=
                    DeterministicEditor.ReadbackVerdict.UNKNOWN
                ) {
                    det.abandonToken(); raw.clear()
                    Outcome.ABANDONED
                } else {
                    Outcome.DONE
                }
            }
            DeterministicEditor.ReadbackVerdict
                .DELETE_SWALLOWED -> {
                val rawPlan = det.deleteSwallowedRepairPlan(
                    snap.text, op, currentExpected(),
                )
                val plan = det.shiftRepairPlan(
                    rawPlan,
                    det.noteReadbackForm(
                        snap.text, op.oldDisplay + op.text,
                    ),
                )
                val tailLength =
                    plan.actualCursor - plan.oldCursor
                val deleteCount = plan.deleteCount - tailLength
                repairDeleteCommit(
                    plan.deleteCount, op.text,
                    op.selectionLength,
                )
                if (plan.oldCursor >= 0) {
                    det.noteDeleteSwallowedRepair(
                        plan.oldCursor, tailLength, deleteCount,
                        batchId, currentExpected(),
                    )
                }
                val after = afterVerdict()
                    ?: return Outcome.READBACK_NULL
                if (after in repairVerdicts) {
                    det.abandonToken(); raw.clear()
                    Outcome.ABANDONED
                } else {
                    Outcome.DONE
                }
            }
            DeterministicEditor.ReadbackVerdict
                .COMMIT_SWALLOWED -> {
                det.noteReadbackForm(
                    snap.text,
                    op.newDisplay.dropLast(op.text.length),
                )
                repairDeleteCommit(0, op.text, op.selectionLength)
                val after = afterVerdict()
                    ?: return Outcome.READBACK_NULL
                if (after ==
                    DeterministicEditor.ReadbackVerdict
                        .COMMIT_SWALLOWED &&
                    batchId == null
                ) {
                    det.noteVerifiedDisplay(
                        op.newDisplay.dropLast(op.text.length),
                    )
                }
                Outcome.DONE
            }
            DeterministicEditor.ReadbackVerdict.PARTIAL -> {
                val rawPlan = det.partialReplaceRepair(
                    snap.text, op, snap.cursor,
                    currentExpected(), commandFailed,
                ) ?: return Outcome.DONE
                val plan = det.shiftRepairPlan(
                    rawPlan,
                    det.noteReadbackForm(
                        snap.text, rawPlan.actualDisplay,
                    ),
                )
                repairDeleteCommit(
                    plan.deleteCount, plan.text,
                    op.selectionLength,
                )
                if (plan.oldCursor >= 0) {
                    det.noteRepairEcho(plan, batchId)
                }
                val after = afterVerdict()
                    ?: return Outcome.READBACK_NULL
                if (after in repairVerdicts) {
                    det.abandonToken(); raw.clear()
                    Outcome.ABANDONED
                } else {
                    Outcome.DONE
                }
            }
        }
    }

    private fun verifyAppend(
        op: DeterministicEditor.Op.Append,
        commandFailed: Boolean,
        expectedOverride: Int? = null,
        batchId: Int? = null,
    ): Outcome {
        if (op.text.isEmpty()) return Outcome.DONE
        val expectedPos = expectedOverride ?: det.expectedCursor
        val detAtStart = det.expectedCursor
        fun currentExpected(): Int =
            if (detAtStart >= 0 && expectedPos >= 0) {
                expectedPos + (det.expectedCursor - detAtStart)
            } else {
                expectedPos
            }
        val window = det.nfdLength(op.text) +
            det.nfdLength(op.newDisplay) +
            det.nfdLength(op.oldDisplay) + 2
        fun classify(
            snap: Snap,
            failed: Boolean = commandFailed,
        ) = det.classifyAppendReadback(
            snap.text, op, snap.cursor, currentExpected(),
            failed,
        )
        var snap = readSnapshot(window)
            ?: return Outcome.READBACK_NULL
        var verdict = classify(snap)
        if (verdict !=
            DeterministicEditor.AppendReadbackVerdict.OK &&
            snap.cursor < 0 &&
            expectedPos >= 0 && snap.text.length >= window
        ) {
            readSnapshot(expectedPos + window)?.let {
                val expandedVerdict = classify(it)
                if (expandedVerdict !=
                    DeterministicEditor.AppendReadbackVerdict
                        .UNKNOWN ||
                    verdict ==
                    DeterministicEditor.AppendReadbackVerdict
                        .UNKNOWN
                ) {
                    snap = it
                    verdict = expandedVerdict
                }
            }
        }
        if (commandFailed &&
            (verdict ==
                DeterministicEditor.AppendReadbackVerdict
                    .NOT_DONE ||
                verdict ==
                DeterministicEditor.AppendReadbackVerdict
                    .PARTIAL) &&
            true
        ) {
            val extracted = extractedSnapshot(window)
            val extractedVerdict = classify(extracted)
            if (extractedVerdict ==
                DeterministicEditor.AppendReadbackVerdict.OK
            ) {
                return Outcome.DONE
            }
            if (extractedVerdict != verdict &&
                extractedVerdict !=
                DeterministicEditor.AppendReadbackVerdict.UNKNOWN
            ) {
                snap = extracted
                verdict = extractedVerdict
            }
        }
        return when (verdict) {
            DeterministicEditor.AppendReadbackVerdict.OK,
            DeterministicEditor.AppendReadbackVerdict.UNKNOWN ->
                Outcome.DONE
            DeterministicEditor.AppendReadbackVerdict
                .NOT_DONE -> {
                det.noteReadbackForm(snap.text, op.oldDisplay)
                val oldS = selStart; val oldE = selEnd
                commitAtSelection(op.text)
                record(oldS, oldE)
                val after = readSnapshot(window)
                    ?: return Outcome.READBACK_NULL
                if (classify(after, failed = true) ==
                    DeterministicEditor.AppendReadbackVerdict
                        .NOT_DONE &&
                    batchId == null &&
                    op.newDisplay.isNotEmpty() &&
                    det.sentDisplay == op.newDisplay
                ) {
                    det.noteVerifiedDisplay(op.oldDisplay)
                }
                Outcome.DONE
            }
            DeterministicEditor.AppendReadbackVerdict
                .PARTIAL -> {
                val rawPlan = det.partialAppendRepair(
                    snap.text, op, snap.cursor,
                    currentExpected(), commandFailed,
                ) ?: return Outcome.DONE
                val plan = det.shiftRepairPlan(
                    rawPlan,
                    det.noteReadbackForm(
                        snap.text, rawPlan.actualDisplay,
                    ),
                )
                repairDeleteCommit(plan.deleteCount, plan.text)
                if (plan.oldCursor >= 0) {
                    det.noteRepairEcho(plan, batchId)
                }
                val after = readSnapshot(window)
                    ?: return Outcome.READBACK_NULL
                val afterVerdict = classify(after, failed = true)
                if (afterVerdict ==
                    DeterministicEditor.AppendReadbackVerdict
                        .PARTIAL ||
                    afterVerdict ==
                    DeterministicEditor.AppendReadbackVerdict
                        .NOT_DONE
                ) {
                    if (batchId == null &&
                        det.sentDisplay
                            .startsWith(plan.actualDisplay)
                    ) {
                        det.noteVerifiedDisplay(
                            plan.actualDisplay,
                        )
                        Outcome.DONE
                    } else {
                        det.abandonToken(); raw.clear()
                        Outcome.ABANDONED
                    }
                } else {
                    Outcome.DONE
                }
            }
        }
    }

    private fun verifyDelete(
        op: DeterministicEditor.Op.DeleteBefore,
        commandFailed: Boolean,
        batchId: Int? = null,
    ): Outcome {
        val window = det.nfdLength(op.tailBefore) +
            det.nfdLength(op.deletedText) + op.count + 2
        fun classify(
            snap: Snap,
            failed: Boolean = commandFailed,
        ) = det.classifyDeleteReadback(
            snap.text, op, snap.cursor, failed,
        )
        var snap = readSnapshot(window)
            ?: return Outcome.READBACK_NULL
        var verdict = classify(snap)
        if (verdict !=
            DeterministicEditor.DeleteReadbackVerdict.OK &&
            snap.cursor < 0 &&
            op.cursorBefore >= 0 && snap.text.length >= window
        ) {
            readSnapshot(op.cursorBefore + window)?.let {
                val expandedVerdict = classify(it)
                if (expandedVerdict !=
                    DeterministicEditor.DeleteReadbackVerdict
                        .UNKNOWN ||
                    verdict ==
                    DeterministicEditor.DeleteReadbackVerdict
                        .UNKNOWN
                ) {
                    snap = it
                    verdict = expandedVerdict
                }
            }
        }
        if (commandFailed &&
            (verdict ==
                DeterministicEditor.DeleteReadbackVerdict
                    .NOT_DONE ||
                verdict ==
                DeterministicEditor.DeleteReadbackVerdict
                    .PARTIAL) &&
            true
        ) {
            val extracted = extractedSnapshot(window)
            val extractedVerdict = classify(extracted)
            if (extractedVerdict ==
                DeterministicEditor.DeleteReadbackVerdict.OK
            ) {
                return Outcome.DONE
            }
            if (extractedVerdict != verdict &&
                extractedVerdict !=
                DeterministicEditor.DeleteReadbackVerdict.UNKNOWN
            ) {
                snap = extracted
                verdict = extractedVerdict
            }
        }
        return when (verdict) {
            DeterministicEditor.DeleteReadbackVerdict.OK,
            DeterministicEditor.DeleteReadbackVerdict.UNKNOWN ->
                Outcome.DONE
            DeterministicEditor.DeleteReadbackVerdict.NOT_DONE,
            DeterministicEditor.DeleteReadbackVerdict.PARTIAL -> {
                val repairCount = det.deleteRepairCount(
                    op, verdict, snap.cursor,
                )
                if (repairCount <= 0) return Outcome.DONE
                val learnDelta = det.noteReadbackForm(
                    snap.text, op.tailBefore,
                )
                val oldS = selStart; val oldE = selEnd
                deleteBeforeSelection(repairCount)
                record(oldS, oldE)
                if (verdict ==
                    DeterministicEditor.DeleteReadbackVerdict
                        .PARTIAL &&
                    op.cursorBefore >= 0 && op.cursorAfter >= 0
                ) {
                    det.noteRepairEcho(
                        DeterministicEditor.RepairPlan(
                            repairCount, "", op.deletedText,
                            op.cursorBefore,
                            op.cursorAfter + repairCount,
                            op.cursorAfter + learnDelta,
                        ),
                        batchId,
                    )
                }
                val after = readSnapshot(window)
                    ?: return Outcome.READBACK_NULL
                val afterVerdict = classify(after, failed = true)
                if (afterVerdict ==
                    DeterministicEditor.DeleteReadbackVerdict
                        .NOT_DONE ||
                    afterVerdict ==
                    DeterministicEditor.DeleteReadbackVerdict
                        .PARTIAL
                ) {
                    det.noteCursorMoved(); raw.clear()
                    Outcome.ABANDONED
                } else {
                    Outcome.DONE
                }
            }
        }
    }

    fun key(ch: Char) {
        raw.append(ch)
        execute(det.syncTo(TelexEngine.compose(raw.toString())))
        deliverEchoes()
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

    fun boundary(s: String) {
        execute(det.commitBoundary(s))
        deliverEchoes()
    }

    fun typeWord(rawWord: String) {
        type(rawWord)
        finalize()
        boundary(" ")
    }
}

fun main() {
    // 1. Append false-not-do prefix600: mat space chao+cook
    // va append dau tien, extracted cursor co/khong co.
    for (form in Form.values()) {
        for (extracted in listOf(true, false)) {
            val sim = Sim(form = form)
            sim.extractedCursorAvailable = extracted
            sim.seedPrefix("x".repeat(600))
            sim.type("chaof")
            sim.finalize()
            sim.appendMode = AppendMode.FALSE_NOT_DO_ONCE
            sim.boundary(" ")
            sim.appendMode = AppendMode.OK
            sim.type("cook")
            sim.deliverEchoes(force = true)
            checkEq(
                "prefix600 space append false form=$form " +
                    "extracted=$extracted",
                sim.text.toString(),
                "x".repeat(600) + "chào cook",
            )
            check(
                "prefix600 no mismatch form=$form " +
                    "extracted=$extracted",
                sim.mismatch == 0,
                "mismatch=${sim.mismatch}",
            )
        }
        val sim = Sim(form = form)
        sim.seedPrefix("y".repeat(600))
        sim.appendMode = AppendMode.FALSE_NOT_DO_ONCE
        sim.type("cook")
        sim.deliverEchoes(force = true)
        checkEq(
            "prefix600 cook append false form=$form",
            sim.text.toString(), "y".repeat(600) + "cook",
        )
    }

    // 2+3. Throw/partial replace moi dang editor/echo.
    for (form in Form.values()) {
        for (api34 in listOf(false, true)) {
            for (mode in ReplaceMode.values()) {
                for (lag in listOf(0, 2)) {
                    val sim = Sim(
                        api34 = api34, form = form,
                        replaceMode = mode,
                    )
                    sim.echoLag = lag
                    sim.type("cook")
                    sim.deliverEchoes(force = true)
                    val label = "cook form=$form api34=$api34 " +
                        "mode=$mode lag=$lag"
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
                }
            }
        }
    }

    // Partial truc tiep: co^ k insert-only, coo truncated,
    // coook delete1+insert NFD.
    run {
        val det = DeterministicEditor()
        det.seedInitialSelection(0, 0)
        det.syncTo("coô")
        val op = det.syncTo("cook").single()
            as DeterministicEditor.Op.Replace
        check(
            "partial co^k classify",
            det.classifyReplaceReadback(
                "coôk", op, actualCursor = 4,
                expectedCursorPos = 4, commandFailed = true,
            ) == DeterministicEditor.ReadbackVerdict.PARTIAL,
        )
        val plan = det.partialReplaceRepair(
            "coôk", op, 4, 4, true,
        )
        check(
            "partial co^k plan",
            plan != null && plan.deleteCount == 2 &&
                plan.text == "ok",
            "plan=$plan",
        )
    }
    run {
        val det = DeterministicEditor()
        det.seedInitialSelection(0, 0)
        det.syncTo("cô")
        val op = det.syncTo("cook").single()
            as DeterministicEditor.Op.Replace
        check(
            "partial coo truncated classify",
            det.classifyReplaceReadback(
                "coo", op, actualCursor = 3,
                expectedCursorPos = 4, commandFailed = true,
            ) == DeterministicEditor.ReadbackVerdict.PARTIAL,
        )
        check(
            "partial coook delete1 NFD classify",
            det.classifyReplaceReadback(
                "coook", op, actualCursor = 5,
                expectedCursorPos = 4, commandFailed = true,
            ) == DeterministicEditor.ReadbackVerdict.PARTIAL,
        )
        check(
            "true anh chup cu van UNKNOWN",
            det.classifyReplaceReadback(
                "cô", op, actualCursor = 2,
                expectedCursorPos = 4, commandFailed = false,
            ) == DeterministicEditor.ReadbackVerdict.UNKNOWN,
        )
    }

    // 4. Tone-only/modifier-only: co sac dang raw thuc te,
    // corpus + doan Anh-Viet lag2 + replace false/throw.
    run {
        val sim = Sim(form = Form.TONE_ONLY)
        sim.type("coos")
        check(
            "tone-only co sac stored co^ + dau sac",
            sim.text.toString() == "cô\u0301" &&
                sim.selStart == 3 &&
                sim.det.expectedCursor == 3,
            "codes=${sim.text.toString().map { it.code }} " +
                "sel=${sim.selStart} " +
                "expected=${sim.det.expectedCursor}",
        )
        sim.deliverEchoes(force = true)
        check(
            "tone-only co sac no mismatch",
            sim.mismatch == 0 && sim.det.sentDisplay == "cố",
            "mismatch=${sim.mismatch} " +
                "display=${sim.det.sentDisplay}",
        )
    }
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
        "office" to "office", "coffee" to "coffee",
        "database" to "database", "cook" to "cook",
    )
    for (form in Form.values()) {
        for (mode in listOf(
            ReplaceMode.OK,
            ReplaceMode.FALSE_NOT_DO,
            ReplaceMode.THROW_AFTER_DO,
            ReplaceMode.PARTIAL_TRUNCATED,
        )) {
            for ((rawWord, expected) in words) {
                val sim = Sim(form = form, replaceMode = mode)
                sim.echoLag = 2
                sim.type(rawWord)
                sim.deliverEchoes(force = true)
                checkEq(
                    "corpus form=$form mode=$mode $rawWord",
                    sim.text.toString(), expected,
                )
                check(
                    "corpus no mismatch form=$form " +
                        "mode=$mode $rawWord",
                    sim.mismatch == 0,
                    "mismatch=${sim.mismatch}",
                )
                sim.finalize()
                sim.boundary(" ")
                sim.deliverEchoes(force = true)
                checkEq(
                    "corpus space form=$form mode=$mode $rawWord",
                    sim.text.toString(),
                    TelexEngine.composeForCommit(rawWord) + " ",
                )
            }
        }
    }
    for (form in Form.values()) {
        for (api34 in listOf(false, true)) {
            val sim = Sim(
                api34 = api34, form = form,
                replaceMode = ReplaceMode.FALSE_NOT_DO_ONCE,
            )
            sim.echoLag = 2
            for (token in listOf(
                "xin", "chaof", "office", "cook", "tieengs",
                "Vieetj", "database", "dduwowcj", "coos",
            )) {
                sim.typeWord(token)
            }
            sim.deliverEchoes(force = true)
            checkEq(
                "doan Anh-Viet lag2 form=$form api34=$api34",
                sim.text.toString(),
                "xin chào office cook tiếng Việt database " +
                    "được cố ",
            )
            check(
                "doan Anh-Viet no mismatch form=$form " +
                    "api34=$api34",
                sim.mismatch == 0,
                "mismatch=${sim.mismatch}",
            )
            check(
                "doan Anh-Viet cursor form=$form api34=$api34",
                sim.det.expectedCursor == sim.selStart,
                "expected=${sim.det.expectedCursor} " +
                    "actual=${sim.selStart}",
            )
        }
    }

    // Residual readback null false: hoan hau kiem sang
    // phim sau, repair truoc khi op moi chay.
    for (form in Form.values()) {
        val sim = Sim(form = form)
        sim.appendMode = AppendMode.FALSE_NOT_DO_ONCE
        sim.readbackNullOnce = true
        sim.type("cook")
        sim.deliverEchoes(force = true)
        checkEq(
            "readback null append false form=$form",
            sim.text.toString(), "cook",
        )
        check(
            "readback null no mismatch form=$form",
            sim.mismatch == 0, "mismatch=${sim.mismatch}",
        )
    }
    run {
        // Readback null ca lan retry: bo token truoc op moi,
        // khong xoa nham cong don thanh coook.
        val sim = Sim()
        sim.appendMode = AppendMode.FALSE_NOT_DO_ONCE
        sim.readbackNullOnce = true
        sim.key('c')
        sim.readbackNullOnce = true
        sim.key('o')
        check(
            "readback null retry van null bo token",
            sim.det.sentDisplay.isEmpty(),
            "display=${sim.det.sentDisplay} text=${sim.text}",
        )
    }

    // Residual stale readback false-after-do: extracted
    // xac nhan display moi, khong repair nhan doi.
    for (form in Form.values()) {
        val sim = Sim(form = form)
        sim.appendMode = AppendMode.FALSE_AFTER_DO_ONCE
        sim.staleSnapshotOnce = "" to 0
        sim.type("cook")
        sim.deliverEchoes(force = true)
        checkEq(
            "stale append false-after-do form=$form",
            sim.text.toString(), "cook",
        )
        val sim2 = Sim(
            form = form,
            replaceMode = ReplaceMode.FALSE_AFTER_DO,
        )
        sim2.type("coo")
        sim2.staleSnapshotOnce =
            storedForm(form, "cô") to sim2.selStart
        sim2.key('k')
        sim2.deliverEchoes(force = true)
        checkEq(
            "stale replace false-after-do form=$form",
            sim2.text.toString(), "cook",
        )
    }

    // Residual DeleteBefore nuot/partial/throw-after-do.
    for (form in Form.values()) {
        val sim = Sim(form = form)
        sim.typeWord("chaof")
        sim.deleteFalseOnce = true
        sim.execute(sim.det.deleteBefore(1))
        sim.deliverEchoes(force = true)
        checkEq(
            "deleteBefore false nuot form=$form",
            sim.text.toString(), "chào",
        )
        val sim2 = Sim(form = form)
        sim2.typeWord("chaof")
        sim2.deleteThrowAfterDoOnce = true
        sim2.execute(sim2.det.deleteBefore(1))
        sim2.deliverEchoes(force = true)
        checkEq(
            "deleteBefore throw-after-do form=$form",
            sim2.text.toString(), "chào",
        )
        val sim3 = Sim(form = form)
        sim3.typeWord("chaof")
        sim3.deletePartialOnce = true
        // Xoa space + o (2 don vi), partial chi xoa 1.
        sim3.execute(sim3.det.deleteBefore(2, 2))
        sim3.deliverEchoes(force = true)
        checkEq(
            "deleteBefore partial form=$form",
            sim3.text.toString(), "chà",
        )
    }

    // Residual clear echo tre sau token moi (space + cook)
    // + replay clear echo khong nhan doi/reset.
    for (form in Form.values()) {
        val sim = Sim(form = form)
        sim.type("chaof")
        sim.finalize()
        val oldCursor = sim.selStart
        // App gui + xoa sach, echo clear den tre.
        sim.text.clear(); sim.selStart = 0; sim.selEnd = 0
        sim.echoQueue.clear()
        sim.echoLag = 100
        sim.boundary(" ")
        sim.type("cook")
        val v = sim.det.onSelection(oldCursor, oldCursor, 0, 0)
        check(
            "clear tre sau space+cook form=$form",
            v != DeterministicEditor.SelectionVerdict
                .MISMATCH_RESET &&
                sim.det.sentDisplay == "cook",
            "v=$v display=${sim.det.sentDisplay}",
        )
        val v2 = sim.det.onSelection(oldCursor, oldCursor, 0, 0)
        check(
            "replay clear tre form=$form",
            v2 != DeterministicEditor.SelectionVerdict
                .MISMATCH_RESET &&
                sim.det.sentDisplay == "cook",
            "v=$v2 display=${sim.det.sentDisplay}",
        )
        sim.echoLag = 0
        sim.deliverEchoes(force = true)
        sim.boundary(" ")
        sim.deliverEchoes(force = true)
        checkEq(
            "clear tre go tiep form=$form",
            sim.text.toString(), " cook ",
        )
        check(
            "clear tre no mismatch form=$form",
            sim.mismatch == 0, "mismatch=${sim.mismatch}",
        )
    }

    // Enter khong hoi chu + clear tre, moi dang editor.
    for (form in Form.values()) {
        val sim = Sim(form = form)
        sim.type("chaof")
        sim.finalize()
        sim.det.noteEnterKey()
        val oldCursor = sim.selStart
        sim.text.clear(); sim.selStart = 0; sim.selEnd = 0
        sim.echoQueue.clear()
        sim.echoLag = 100
        sim.type("aa")
        val v = sim.det.onSelection(oldCursor, oldCursor, 0, 0)
        sim.echoLag = 0
        sim.deliverEchoes(force = true)
        check(
            "enter clear tre form=$form",
            v != DeterministicEditor.SelectionVerdict
                .MISMATCH_RESET &&
                sim.det.sentDisplay == "â",
            "v=$v display=${sim.det.sentDisplay}",
        )
        sim.type("ns")
        sim.deliverEchoes(force = true)
        checkEq(
            "enter go tiep form=$form",
            sim.text.toString(), "ấn",
        )
    }

    // Append partial text nhieu ky tu (boundary/paste).
    run {
        val sim = Sim(form = Form.TONE_ONLY)
        sim.appendMode = AppendMode.PARTIAL_TRUNCATED_ONCE
        sim.det.noteExternalCommit("chào ")
        sim.execute(
            listOf(
                DeterministicEditor.Op.Append(
                    "chào ", 0, oldDisplay = "",
                    newDisplay = "chào ",
                ),
            ),
        )
        sim.deliverEchoes(force = true)
        checkEq(
            "append partial truncated",
            sim.text.toString(), "chào ",
        )
    }

    // Double-space append false: con tro cu chung minh
    // chua chen du hau to da la space.
    run {
        val sim = Sim()
        sim.typeWord("chaof")
        sim.appendMode = AppendMode.FALSE_NOT_DO_ONCE
        sim.boundary(" ")
        sim.deliverEchoes(force = true)
        checkEq(
            "double space append false",
            sim.text.toString(), "chào  ",
        )
    }
    // DeleteBefore partial grapheme NFD: xoa o^ 2 don vi,
    // partial xoa dau ket hop con o, repair xoa tiep.
    run {
        val sim = Sim(form = Form.NFD)
        sim.type("coo")
        sim.finalize()
        sim.deletePartialOnce = true
        sim.execute(sim.det.deleteBefore(2, 1))
        sim.deliverEchoes(force = true)
        checkEq(
            "deleteBefore partial NFD grapheme",
            sim.text.toString(), "c",
        )
    }
    // Readback null replace false: pending repair o op sau.
    run {
        val sim = Sim(
            form = Form.TONE_ONLY,
            replaceMode = ReplaceMode.FALSE_NOT_DO_ONCE,
        )
        sim.type("coo")
        sim.readbackNullOnce = true
        sim.key('k')
        sim.boundary(" ")
        sim.deliverEchoes(force = true)
        checkEq(
            "readback null replace false pending",
            sim.text.toString(), "cook ",
        )
        check(
            "readback null replace no mismatch",
            sim.mismatch == 0, "mismatch=${sim.mismatch}",
        )
    }
    // Partial xoa token: co^ -> rong partial con co.
    run {
        val det = DeterministicEditor()
        det.seedInitialSelection(0, 0)
        det.syncTo("cô")
        val op = det.syncTo("").single()
            as DeterministicEditor.Op.Replace
        check(
            "partial xoa token classify",
            det.classifyReplaceReadback(
                "co", op, actualCursor = 2,
                expectedCursorPos = 0, commandFailed = true,
            ) == DeterministicEditor.ReadbackVerdict.PARTIAL,
        )
    }

    println("v74 harness: $passed pass, $failed fail")
    if (failed > 0) kotlin.system.exitProcess(1)
}
