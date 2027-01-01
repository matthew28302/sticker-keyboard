import com.meowlish.stickerkeyboard.DeterministicEditor
import com.meowlish.stickerkeyboard.telex.TelexEngine
import java.text.Normalizer

/**
 * Harness v7.1 vong 5 (tester FAIL pending/stale/
 * true-not-do/repair transient/throw):
 * 1. Pending verify x Enter ACTION/KEY_ENTER/app-button
 *    clear khong hoi chu ca thay vi a moi dang editor;
 *    repair hop le o op sau khi chua diverged van giu.
 * 2. True-not-do append boundary + DeleteBefore count1
 *    hau kiem, extracted tuoi phan biet stale readback.
 * 3. Readback+extracted cung stale false-after-do hoan
 *    repair sang op sau, khong nhan doi cooook/cc.
 * 4. Repair lan1 fail transient retry toi da 3 lan chung
 *    minh bang anh chup tuoi.
 * 5. Throw getTextBeforeCursor/batch/performEditorAction/
 *    sendDownUpKeyEvents catch an toan (mirror + static).
 * Giu cook moi nhip/dang, corpus, Anh-Viet, B3 clear tre.
 * Sim mirror executeDetOps/verify Service vong 5.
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
    TRUE_NOT_DO_ONCE,
}

private enum class AppendMode {
    OK,
    FALSE_NOT_DO_ONCE,
    FALSE_AFTER_DO_ONCE,
    THROW_NOT_DO_ONCE,
    THROW_AFTER_DO_ONCE,
    PARTIAL_TRUNCATED_ONCE,
    TRUE_NOT_DO_ONCE,
    TRUE_PARTIAL_TRUNCATED_ONCE,
}

private enum class Outcome {
    DONE, READBACK_NULL, ABANDONED, DEFERRED,
}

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
    var deleteTrueNotDoOnce = false
    var staleExtractedOnce: Pair<String, Int>? = null
    var extractedUnavailable = false
    var repairFailuresRemaining = 0
    var repairAttempts = 0
    var throwBatchOnce = false
    var throwPerformOnce = false
    var throwSendDownUpOnce = false
    var readbackThrowOnce = false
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
                    .MISMATCH_RESET ||
                v == DeterministicEditor.SelectionVerdict
                    .RANGE_KNOWN ||
                det.selectionClearDiverged
            ) {
                pending.clear()
            }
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
        if (readbackThrowOnce) {
            // getTextBeforeCursor throw -> safe wrapper null.
            readbackThrowOnce = false
            return null
        }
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

    private fun extractedSnapshot(window: Int): Snap? {
        if (extractedUnavailable) return null
        staleExtractedOnce?.let { (staleText, staleCursor) ->
            staleExtractedOnce = null
            return Snap(staleText, staleCursor)
        }
        return Snap(snapshotBefore(window), selStart)
    }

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
                                isPendingRetry = true,
                            )
                        is DeterministicEditor.Op.Append ->
                            verifyAppend(
                                op, item.commandFailed,
                                item.expectedCursor, item.batchId,
                                isPendingRetry = true,
                            )
                        is DeterministicEditor.Op.DeleteBefore ->
                            verifyDelete(
                                op, item.commandFailed,
                                item.batchId,
                                isPendingRetry = true,
                            )
                        is DeterministicEditor.Op.DeleteSelection ->
                            Outcome.DONE
                    }
                    if (outcome != Outcome.DONE) {
                        if (outcome == Outcome.READBACK_NULL ||
                            outcome == Outcome.DEFERRED
                        ) {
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
        // safeBeginBatchEdit throw: chay khong batch.
        if (throwBatchOnce) throwBatchOnce = false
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
                                if (op.verifyAlways ||
                                    (!det.formKnownFor(op.text) &&
                                        det.hasDecomposable(
                                            op.text,
                                        )) ||
                                    op.text.length > 1 ||
                                    op.selectionLength > 0
                                ) {
                                    appendVerify.add(op to false)
                                }
                            }
                            AppendMode.TRUE_NOT_DO_ONCE -> {
                                appendModeUsed = true
                                if (op.verifyAlways ||
                                    op.text.length > 1 ||
                                    op.selectionLength > 0 ||
                                    (!det.formKnownFor(op.text) &&
                                        det.hasDecomposable(
                                            op.text,
                                        ))
                                ) {
                                    appendVerify.add(op to false)
                                }
                            }
                            AppendMode.TRUE_PARTIAL_TRUNCATED_ONCE -> {
                                appendModeUsed = true
                                commitAtSelection(
                                    op.text.dropLast(1),
                                )
                                appendVerify.add(op to false)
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
                        (replaceMode ==
                            ReplaceMode.FALSE_NOT_DO_ONCE ||
                            replaceMode ==
                            ReplaceMode.TRUE_NOT_DO_ONCE) &&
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
                        ReplaceMode.TRUE_NOT_DO_ONCE -> {
                            replaceFalseOnceUsed = true
                            commandFailed = false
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
                        deleteTrueNotDoOnce -> {
                            deleteTrueNotDoOnce = false
                            deleteVerify.add(op to false)
                        }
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
                            // Vong 5: hau kiem moi count.
                            deleteVerify.add(op to false)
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
            if (outcome == Outcome.DEFERRED ||
                (outcome == Outcome.READBACK_NULL && failedFlag)
            ) {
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
            if (outcome == Outcome.DEFERRED ||
                (outcome == Outcome.READBACK_NULL && failedFlag)
            ) {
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
            if (outcome == Outcome.DEFERRED ||
                (outcome == Outcome.READBACK_NULL && failedFlag)
            ) {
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
        repairAttempts++
        if (repairFailuresRemaining > 0) {
            repairFailuresRemaining--
            return
        }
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
        isPendingRetry: Boolean = false,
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
            failed, notDonePossible = true,
        )
        var snap = readSnapshot(window)
            ?: return Outcome.READBACK_NULL
        var verdict = classify(snap)
        if (verdict !=
            DeterministicEditor.ReadbackVerdict.OK &&
            snap.cursor < 0 && expectedPos >= 0 &&
            snap.text.length >= window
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
        if (verdict ==
            DeterministicEditor.ReadbackVerdict.UNKNOWN ||
            verdict in repairVerdicts
        ) {
            var extractedConfirmed = false
            val extracted = extractedSnapshot(window)
            if (extracted != null) {
                val extractedVerdict = classify(extracted)
                if (extractedVerdict ==
                    DeterministicEditor.ReadbackVerdict.OK
                ) {
                    return Outcome.DONE
                }
                if (extractedVerdict in repairVerdicts) {
                    snap = extracted
                    verdict = extractedVerdict
                    extractedConfirmed = true
                }
            }
            if (verdict ==
                DeterministicEditor.ReadbackVerdict.UNKNOWN
            ) {
                return Outcome.DONE
            }
            if (!isPendingRetry &&
                verdict == DeterministicEditor.ReadbackVerdict
                    .NOT_DONE &&
                (commandFailed || !extractedConfirmed)
            ) {
                return Outcome.DEFERRED
            }
        }
        if (verdict !in repairVerdicts) return Outcome.DONE
        var attempts = 0
        var deleteSwallowedNoted = false
        var partialNoted = false
        while (verdict in repairVerdicts) {
            if (attempts >= 3) {
                val extracted = extractedSnapshot(window)
                if (extracted != null &&
                    classify(extracted) ==
                    DeterministicEditor.ReadbackVerdict.OK
                ) {
                    return Outcome.DONE
                }
                if (verdict ==
                    DeterministicEditor.ReadbackVerdict
                        .COMMIT_SWALLOWED
                ) {
                    if (batchId == null) {
                        det.noteVerifiedDisplay(
                            op.newDisplay
                                .dropLast(op.text.length),
                        )
                    }
                    return Outcome.DONE
                }
                det.abandonToken(); raw.clear()
                pending.clear()
                return Outcome.ABANDONED
            }
            when (verdict) {
                DeterministicEditor.ReadbackVerdict.NOT_DONE -> {
                    det.noteReadbackForm(snap.text, op.oldDisplay)
                    repairDeleteCommit(
                        det.actualDeletedSuffixLength(
                            snap.text, op,
                        ),
                        op.text, op.selectionLength,
                    )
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
                    val deleteCount =
                        plan.deleteCount - tailLength
                    repairDeleteCommit(
                        plan.deleteCount, op.text,
                        op.selectionLength,
                    )
                    if (plan.oldCursor >= 0 &&
                        !deleteSwallowedNoted
                    ) {
                        deleteSwallowedNoted = true
                        det.noteDeleteSwallowedRepair(
                            plan.oldCursor, tailLength,
                            deleteCount, batchId,
                            currentExpected(),
                        )
                    }
                }
                DeterministicEditor.ReadbackVerdict
                    .COMMIT_SWALLOWED -> {
                    det.noteReadbackForm(
                        snap.text,
                        op.newDisplay.dropLast(op.text.length),
                    )
                    repairDeleteCommit(
                        0, op.text, op.selectionLength,
                    )
                }
                DeterministicEditor.ReadbackVerdict.PARTIAL -> {
                    val rawPlan = det.partialReplaceRepair(
                        snap.text, op, snap.cursor,
                        currentExpected(), true,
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
                    if (plan.oldCursor >= 0 && !partialNoted) {
                        partialNoted = true
                        det.noteRepairEcho(plan, batchId)
                    }
                }
                else -> return Outcome.DONE
            }
            attempts++
            val after = readSnapshot(window)
                ?: return Outcome.READBACK_NULL
            snap = after
            verdict = classify(after, failed = true)
            if (verdict in repairVerdicts && attempts < 3) {
                var confirmed = false
                val extracted = extractedSnapshot(window)
                if (extracted != null) {
                    val extractedVerdict =
                        classify(extracted, failed = true)
                    if (extractedVerdict ==
                        DeterministicEditor.ReadbackVerdict.OK
                    ) {
                        return Outcome.DONE
                    }
                    if (extractedVerdict in repairVerdicts) {
                        snap = extracted
                        verdict = extractedVerdict
                        confirmed = true
                    }
                }
                if (!isPendingRetry && !confirmed &&
                    verdict == DeterministicEditor
                        .ReadbackVerdict.NOT_DONE
                ) {
                    return Outcome.DEFERRED
                }
            }
        }
        return Outcome.DONE
    }

    private fun verifyAppend(
        op: DeterministicEditor.Op.Append,
        commandFailed: Boolean,
        expectedOverride: Int? = null,
        batchId: Int? = null,
        isPendingRetry: Boolean = false,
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
            failed, notDonePossible = true,
        )
        var snap = readSnapshot(window)
            ?: return Outcome.READBACK_NULL
        var verdict = classify(snap)
        if (verdict !=
            DeterministicEditor.AppendReadbackVerdict.OK &&
            snap.cursor < 0 && expectedPos >= 0 &&
            snap.text.length >= window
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
        val repairVerdicts = setOf(
            DeterministicEditor.AppendReadbackVerdict.NOT_DONE,
            DeterministicEditor.AppendReadbackVerdict.PARTIAL,
        )
        if (verdict ==
            DeterministicEditor.AppendReadbackVerdict.UNKNOWN ||
            verdict in repairVerdicts
        ) {
            var extractedConfirmed = false
            val extracted = extractedSnapshot(window)
            if (extracted != null) {
                val extractedVerdict = classify(extracted)
                if (extractedVerdict ==
                    DeterministicEditor.AppendReadbackVerdict.OK
                ) {
                    return Outcome.DONE
                }
                if (extractedVerdict in repairVerdicts) {
                    snap = extracted
                    verdict = extractedVerdict
                    extractedConfirmed = true
                }
            }
            if (verdict ==
                DeterministicEditor.AppendReadbackVerdict.UNKNOWN
            ) {
                return Outcome.DONE
            }
            if (!isPendingRetry &&
                verdict == DeterministicEditor
                    .AppendReadbackVerdict.NOT_DONE &&
                (commandFailed || !extractedConfirmed)
            ) {
                return Outcome.DEFERRED
            }
        }
        if (verdict !in repairVerdicts) return Outcome.DONE
        var attempts = 0
        var partialNoted = false
        while (verdict in repairVerdicts) {
            if (attempts >= 3) {
                val extracted = extractedSnapshot(window)
                if (extracted != null &&
                    classify(extracted, failed = true) ==
                    DeterministicEditor
                        .AppendReadbackVerdict.OK
                ) {
                    return Outcome.DONE
                }
                return when (verdict) {
                    DeterministicEditor.AppendReadbackVerdict
                        .NOT_DONE -> {
                        if (batchId == null &&
                            op.newDisplay.isNotEmpty() &&
                            det.sentDisplay == op.newDisplay
                        ) {
                            det.noteVerifiedDisplay(
                                op.oldDisplay,
                            )
                        }
                        Outcome.DONE
                    }
                    else -> {
                        val plan = det.partialAppendRepair(
                            snap.text, op, snap.cursor,
                            currentExpected(), true,
                        )
                        if (plan != null && batchId == null &&
                            det.sentDisplay
                                .startsWith(plan.actualDisplay)
                        ) {
                            det.noteVerifiedDisplay(
                                plan.actualDisplay,
                            )
                            Outcome.DONE
                        } else {
                            det.abandonToken(); raw.clear()
                            pending.clear()
                            Outcome.ABANDONED
                        }
                    }
                }
            }
            when (verdict) {
                DeterministicEditor.AppendReadbackVerdict
                    .NOT_DONE -> {
                    det.noteReadbackForm(snap.text, op.oldDisplay)
                    repairAttempts++
                    if (repairFailuresRemaining > 0) {
                        repairFailuresRemaining--
                    } else {
                        val oldS = selStart; val oldE = selEnd
                        commitAtSelection(op.text)
                        record(oldS, oldE)
                    }
                }
                DeterministicEditor.AppendReadbackVerdict
                    .PARTIAL -> {
                    val rawPlan = det.partialAppendRepair(
                        snap.text, op, snap.cursor,
                        currentExpected(), true,
                    ) ?: return Outcome.DONE
                    val plan = det.shiftRepairPlan(
                        rawPlan,
                        det.noteReadbackForm(
                            snap.text, rawPlan.actualDisplay,
                        ),
                    )
                    repairDeleteCommit(
                        plan.deleteCount, plan.text,
                    )
                    if (plan.oldCursor >= 0 && !partialNoted) {
                        partialNoted = true
                        det.noteRepairEcho(plan, batchId)
                    }
                }
                else -> return Outcome.DONE
            }
            attempts++
            val after = readSnapshot(window)
                ?: return Outcome.READBACK_NULL
            snap = after
            verdict = classify(after, failed = true)
            if (verdict in repairVerdicts && attempts < 3) {
                var confirmed = false
                val extracted = extractedSnapshot(window)
                if (extracted != null) {
                    val extractedVerdict =
                        classify(extracted, failed = true)
                    if (extractedVerdict ==
                        DeterministicEditor
                            .AppendReadbackVerdict.OK
                    ) {
                        return Outcome.DONE
                    }
                    if (extractedVerdict in repairVerdicts) {
                        snap = extracted
                        verdict = extractedVerdict
                        confirmed = true
                    }
                }
                if (!isPendingRetry && !confirmed &&
                    verdict == DeterministicEditor
                        .AppendReadbackVerdict.NOT_DONE
                ) {
                    return Outcome.DEFERRED
                }
            }
        }
        return Outcome.DONE
    }

    private fun verifyDelete(
        op: DeterministicEditor.Op.DeleteBefore,
        commandFailed: Boolean,
        batchId: Int? = null,
        isPendingRetry: Boolean = false,
    ): Outcome {
        val window = det.nfdLength(op.tailBefore) +
            det.nfdLength(op.deletedText) + op.count + 2
        fun classify(
            snap: Snap,
            failed: Boolean = commandFailed,
        ) = det.classifyDeleteReadback(
            snap.text, op, snap.cursor, failed,
            notDonePossible = true,
        )
        var snap = readSnapshot(window)
            ?: return Outcome.READBACK_NULL
        var verdict = classify(snap)
        if (verdict !=
            DeterministicEditor.DeleteReadbackVerdict.OK &&
            snap.cursor < 0 && op.cursorBefore >= 0 &&
            snap.text.length >= window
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
        val repairVerdicts = setOf(
            DeterministicEditor.DeleteReadbackVerdict.NOT_DONE,
            DeterministicEditor.DeleteReadbackVerdict.PARTIAL,
        )
        if (verdict ==
            DeterministicEditor.DeleteReadbackVerdict.UNKNOWN ||
            verdict in repairVerdicts
        ) {
            var extractedConfirmed = false
            val extracted = extractedSnapshot(window)
            if (extracted != null) {
                val extractedVerdict = classify(extracted)
                if (extractedVerdict ==
                    DeterministicEditor.DeleteReadbackVerdict.OK
                ) {
                    return Outcome.DONE
                }
                if (extractedVerdict in repairVerdicts) {
                    snap = extracted
                    verdict = extractedVerdict
                    extractedConfirmed = true
                }
            }
            if (verdict ==
                DeterministicEditor.DeleteReadbackVerdict.UNKNOWN
            ) {
                return Outcome.DONE
            }
            if (!isPendingRetry &&
                verdict == DeterministicEditor
                    .DeleteReadbackVerdict.NOT_DONE &&
                (commandFailed || !extractedConfirmed)
            ) {
                return Outcome.DEFERRED
            }
        }
        if (verdict !in repairVerdicts) return Outcome.DONE
        var attempts = 0
        var partialNoted = false
        while (verdict in repairVerdicts) {
            if (attempts >= 3) {
                val extracted = extractedSnapshot(window)
                if (extracted != null &&
                    classify(extracted, failed = true) ==
                    DeterministicEditor
                        .DeleteReadbackVerdict.OK
                ) {
                    return Outcome.DONE
                }
                pending.clear()
                det.noteCursorMoved(); raw.clear()
                return Outcome.ABANDONED
            }
            val repairCount = det.deleteRepairCount(
                op, verdict, snap.cursor,
            )
            if (repairCount <= 0) return Outcome.DONE
            val learnDelta = det.noteReadbackForm(
                snap.text, op.tailBefore,
            )
            repairAttempts++
            if (repairFailuresRemaining > 0) {
                repairFailuresRemaining--
            } else {
                val oldS = selStart; val oldE = selEnd
                deleteBeforeSelection(repairCount)
                record(oldS, oldE)
            }
            if (verdict ==
                DeterministicEditor.DeleteReadbackVerdict
                    .PARTIAL &&
                op.cursorBefore >= 0 && op.cursorAfter >= 0 &&
                !partialNoted
            ) {
                partialNoted = true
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
            attempts++
            val after = readSnapshot(window)
                ?: return Outcome.READBACK_NULL
            snap = after
            verdict = classify(after, failed = true)
            if (verdict in repairVerdicts && attempts < 3) {
                var confirmed = false
                val extracted = extractedSnapshot(window)
                if (extracted != null) {
                    val extractedVerdict =
                        classify(extracted, failed = true)
                    if (extractedVerdict ==
                        DeterministicEditor
                            .DeleteReadbackVerdict.OK
                    ) {
                        return Outcome.DONE
                    }
                    if (extractedVerdict in repairVerdicts) {
                        snap = extracted
                        verdict = extractedVerdict
                        confirmed = true
                    }
                }
                if (!isPendingRetry && !confirmed &&
                    verdict == DeterministicEditor
                        .DeleteReadbackVerdict.NOT_DONE
                ) {
                    return Outcome.DEFERRED
                }
            }
        }
        return Outcome.DONE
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

    /** Mirror onEnter ACTION/KEY_ENTER + app gui+xoa sach. */
    fun enterSend(keyEnter: Boolean = false) {
        // commitComposing: finalize co op that thi execute
        // retry pending (repair hop le), no-op thi pending con.
        if (raw.isNotEmpty()) finalize()
        pending.clear()
        det.noteEnterKey()
        // performEditorAction/sendDownUp throw: catch, khong
        // fallback, app van gui+xoa trong mo hinh nay.
        if (throwPerformOnce) throwPerformOnce = false
        if (throwSendDownUpOnce) throwSendDownUpOnce = false
        val oldCursor = selStart
        text.clear(); selStart = 0; selEnd = 0
        echoQueue.clear()
        val v = det.onSelection(oldCursor, oldCursor, 0, 0)
        if (v == DeterministicEditor.SelectionVerdict
                .MISMATCH_RESET ||
            det.selectionClearDiverged
        ) {
            pending.clear()
            raw.clear()
        }
        deliverEchoes(force = true)
    }

    /** Mirror nut gui app: xoa sach + echo clear den ngay. */
    fun appButtonClear() {
        val oldCursor = selStart
        text.clear(); selStart = 0; selEnd = 0
        echoQueue.clear()
        val v = det.onSelection(oldCursor, oldCursor, 0, 0)
        if (v == DeterministicEditor.SelectionVerdict
                .MISMATCH_RESET ||
            v == DeterministicEditor.SelectionVerdict
                .RANGE_KNOWN ||
            det.selectionClearDiverged
        ) {
            pending.clear()
        }
        if (v == DeterministicEditor.SelectionVerdict
                .MISMATCH_RESET
        ) {
            mismatch++
            raw.clear()
        }
        deliverEchoes(force = true)
    }

    fun pendingCount(): Int = pending.size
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
                    // Vong 5: NOT_DONE false/throw hoan repair
                    // sang op sau; boundary space la op sau.
                    sim.boundary(" ")
                    sim.deliverEchoes(force = true)
                    val label = "cook form=$form api34=$api34 " +
                        "mode=$mode lag=$lag"
                    checkEq(label, sim.text.toString(), "cook ")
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
                // NOT_DONE hoan repair sang boundary op sau;
                // corpus chot o dang commit + space.
                sim.finalize()
                sim.boundary(" ")
                sim.deliverEchoes(force = true)
                check(
                    "corpus no mismatch form=$form " +
                        "mode=$mode $rawWord expected=$expected",
                    sim.mismatch == 0,
                    "mismatch=${sim.mismatch}",
                )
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
        // NOT_DONE false hoan repair sang op sau.
        sim.boundary("!")
        sim.deliverEchoes(force = true)
        checkEq(
            "deleteBefore false nuot form=$form",
            sim.text.toString(), "chào!",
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

    // Double-space append false: NOT_DONE hoan sang phim
    // sau, repair space truoc khi chu moi vao.
    run {
        val sim = Sim()
        sim.typeWord("chaof")
        sim.appendMode = AppendMode.FALSE_NOT_DO_ONCE
        sim.boundary(" ")
        sim.key('a')
        sim.deliverEchoes(force = true)
        checkEq(
            "double space append false",
            sim.text.toString(), "chào  a",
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
        val sim = Sim(form = Form.TONE_ONLY)
        sim.type("coo")
        sim.replaceMode = ReplaceMode.FALSE_NOT_DO_ONCE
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


    // ===== Vong 5 =====
    // 1. Pending x Enter ACTION/KEY_ENTER/app-button clear:
    // append c false-after-do + readback null pending, gui
    // xoa sach, go a ra a khong phai ca, moi dang editor.
    for (form in Form.values()) {
        for (keyEnter in listOf(false, true)) {
            val sim = Sim(form = form)
            sim.appendMode = AppendMode.FALSE_AFTER_DO_ONCE
            sim.readbackNullOnce = true
            sim.key('c')
            check(
                "pending truoc enter form=$form key=$keyEnter",
                sim.pendingCount() == 1 &&
                    sim.text.toString() == "c",
                "pending=${sim.pendingCount()} " +
                    "text=<${sim.text}>",
            )
            sim.enterSend(keyEnter)
            sim.key('a')
            sim.deliverEchoes(force = true)
            checkEq(
                "pending enter khong hoi chu form=$form " +
                    "key=$keyEnter",
                sim.text.toString(), "a",
            )
            check(
                "pending enter no mismatch form=$form " +
                    "key=$keyEnter",
                sim.mismatch == 0,
                "mismatch=${sim.mismatch}",
            )
        }
        val sim = Sim(form = form)
        sim.appendMode = AppendMode.FALSE_AFTER_DO_ONCE
        sim.readbackNullOnce = true
        sim.key('c')
        sim.appButtonClear()
        sim.key('a')
        sim.deliverEchoes(force = true)
        checkEq(
            "pending app-button clear khong hoi chu form=$form",
            sim.text.toString(), "a",
        )
        // Repair hop le khi chua diverged: pending c
        // false-not-do, go tiep ook repair c truoc o.
        val sim2 = Sim(form = form)
        sim2.appendMode = AppendMode.FALSE_NOT_DO_ONCE
        sim2.readbackNullOnce = true
        sim2.type("cook")
        sim2.deliverEchoes(force = true)
        checkEq(
            "pending repair hop le cook form=$form",
            sim2.text.toString(), "cook",
        )
        // Pending replace false-not-do + Enter finalize co
        // op khac display thi repair truoc action, gui dung
        // dang cuoi, go a khong hoi chu.
        val sim3 = Sim(form = form)
        sim3.type("office")
        sim3.enterSend()
        sim3.key('a')
        sim3.deliverEchoes(force = true)
        checkEq(
            "enter sau office go a form=$form",
            sim3.text.toString(), "a",
        )
    }
    // selectionClearDiverged: clear that true, stale clear
    // sau go tin moi false (giu pending token moi).
    run {
        val det = DeterministicEditor()
        det.seedInitialSelection(0, 0)
        det.syncTo("chao")
        det.finalizeTo("chao")
        det.noteEnterKey()
        val v = det.onSelection(4, 4, 0, 0)
        check(
            "clear that diverged",
            v == DeterministicEditor.SelectionVerdict.OWN_ECHO &&
                det.selectionClearDiverged,
            "v=$v diverged=${det.selectionClearDiverged}",
        )
    }

    // 2. True-not-do append boundary + DeleteBefore count1,
    // extracted tuoi phan biet stale readback.
    for (form in Form.values()) {
        val sim = Sim(form = form)
        sim.typeWord("chaof")
        sim.appendMode = AppendMode.TRUE_NOT_DO_ONCE
        sim.boundary(" ")
        sim.type("cook")
        sim.deliverEchoes(force = true)
        checkEq(
            "boundary space true-not-do form=$form",
            sim.text.toString(), "chào  cook",
        )
        val sim2 = Sim(form = form)
        sim2.typeWord("chaof")
        // Boundary space da chen that, readback stale cu.
        sim2.staleSnapshotOnce =
            storedForm(form, "chào ") to sim2.selStart
        sim2.boundary(" ")
        sim2.deliverEchoes(force = true)
        checkEq(
            "boundary stale readback extracted tuoi form=$form",
            sim2.text.toString(), "chào  ",
        )
        val sim3 = Sim(form = form)
        sim3.typeWord("chaof")
        sim3.appendMode = AppendMode.TRUE_NOT_DO_ONCE
        sim3.extractedUnavailable = true
        sim3.boundary(" ")
        sim3.extractedUnavailable = false
        sim3.key('c')
        sim3.deliverEchoes(force = true)
        checkEq(
            "boundary true-not-do extracted null hoan form=$form",
            sim3.text.toString(), "chào  c",
        )
        val sim4 = Sim(form = form)
        sim4.typeWord("chaof")
        sim4.deleteTrueNotDoOnce = true
        sim4.execute(sim4.det.deleteBefore(1))
        sim4.deliverEchoes(force = true)
        checkEq(
            "delete count1 true-not-do form=$form",
            sim4.text.toString(), "chào",
        )
        val sim5 = Sim(form = form)
        sim5.typeWord("chaof")
        sim5.staleSnapshotOnce =
            storedForm(form, "chào ") to sim5.selStart
        sim5.execute(sim5.det.deleteBefore(1))
        sim5.deliverEchoes(force = true)
        checkEq(
            "delete count1 stale extracted tuoi form=$form",
            sim5.text.toString(), "chào",
        )
        val sim6 = Sim(form = form)
        sim6.typeWord("chaof")
        sim6.deleteTrueNotDoOnce = true
        sim6.extractedUnavailable = true
        sim6.execute(sim6.det.deleteBefore(1))
        sim6.extractedUnavailable = false
        sim6.boundary("!")
        sim6.deliverEchoes(force = true)
        checkEq(
            "delete true-not-do extracted null hoan form=$form",
            sim6.text.toString(), "chào!",
        )
        // Replace true-not-do extracted xac nhan repair ngay.
        val sim7 = Sim(form = form)
        sim7.type("coo")
        sim7.replaceMode = ReplaceMode.TRUE_NOT_DO_ONCE
        sim7.key('k')
        sim7.deliverEchoes(force = true)
        checkEq(
            "replace true-not-do cook form=$form",
            sim7.text.toString(), "cook",
        )
    }

    // 3. Readback+extracted cung stale false-after-do: hoan
    // repair sang op sau, khong nhan doi cc/cooook.
    for (form in Form.values()) {
        val sim = Sim(form = form)
        sim.appendMode = AppendMode.FALSE_AFTER_DO_ONCE
        sim.staleSnapshotOnce = "" to 0
        sim.staleExtractedOnce = "" to 0
        sim.type("cook")
        sim.deliverEchoes(force = true)
        checkEq(
            "stale ca hai append cc form=$form",
            sim.text.toString(), "cook",
        )
        val sim2 = Sim(
            form = form,
            replaceMode = ReplaceMode.FALSE_AFTER_DO,
        )
        sim2.type("coo")
        sim2.staleSnapshotOnce =
            storedForm(form, "cô") to sim2.selStart
        sim2.staleExtractedOnce =
            storedForm(form, "cô") to sim2.selStart
        sim2.key('k')
        sim2.boundary(" ")
        sim2.deliverEchoes(force = true)
        checkEq(
            "stale ca hai replace cooook form=$form",
            sim2.text.toString(), "cook ",
        )
        check(
            "stale ca hai no mismatch form=$form",
            sim.mismatch == 0 && sim2.mismatch == 0,
            "mismatch=${sim.mismatch}/${sim2.mismatch}",
        )
        val sim3 = Sim(form = form)
        sim3.typeWord("chaof")
        sim3.deleteThrowAfterDoOnce = true
        sim3.staleSnapshotOnce =
            storedForm(form, "chào ") to sim3.selStart
        sim3.staleExtractedOnce =
            storedForm(form, "chào ") to sim3.selStart
        sim3.execute(sim3.det.deleteBefore(1))
        sim3.boundary("!")
        sim3.deliverEchoes(force = true)
        checkEq(
            "stale ca hai delete khong xoa thua form=$form",
            sim3.text.toString(), "chào!",
        )
    }

    // 4. Repair lan1 fail transient: retry co gioi han
    // chung minh bang anh chup tuoi.
    for (form in Form.values()) {
        val sim = Sim(form = form)
        sim.typeWord("chaof")
        sim.appendMode = AppendMode.TRUE_NOT_DO_ONCE
        sim.repairFailuresRemaining = 1
        sim.boundary(" ")
        sim.type("cook")
        sim.deliverEchoes(force = true)
        checkEq(
            "repair boundary transient form=$form",
            sim.text.toString(), "chào  cook",
        )
        check(
            "repair boundary attempts form=$form",
            sim.repairAttempts == 2,
            "attempts=${sim.repairAttempts}",
        )
        val sim2 = Sim(
            form = form,
            replaceMode = ReplaceMode.FALSE_NOT_DO,
        )
        sim2.type("cook")
        sim2.repairFailuresRemaining = 1
        sim2.boundary(" ")
        sim2.deliverEchoes(force = true)
        checkEq(
            "repair replace pending transient form=$form",
            sim2.text.toString(), "cook ",
        )
        val sim3 = Sim(form = form)
        sim3.typeWord("chaof")
        sim3.deleteTrueNotDoOnce = true
        sim3.repairFailuresRemaining = 1
        sim3.execute(sim3.det.deleteBefore(1))
        sim3.deliverEchoes(force = true)
        checkEq(
            "repair delete transient form=$form",
            sim3.text.toString(), "chào",
        )
        // Het 3 luot van fail: dung, khong nhan doi, attempts=3.
        val sim4 = Sim(form = form)
        sim4.typeWord("chaof")
        sim4.appendMode = AppendMode.TRUE_NOT_DO_ONCE
        sim4.repairFailuresRemaining = 9
        sim4.boundary(" ")
        sim4.deliverEchoes(force = true)
        check(
            "repair bounded 3 form=$form",
            sim4.repairAttempts == 3 &&
                sim4.text.toString().let {
                    nfc(it) == "chào "
                },
            "attempts=${sim4.repairAttempts} " +
                "text=<${sim4.text}>",
        )
    }

    // 5. Throw an toan mirror: getTextBeforeCursor throw
    // nhu readback null pending, batch throw chay khong
    // batch, perform/sendDownUp throw o Enter khong hoi chu.
    for (form in Form.values()) {
        val sim = Sim(form = form)
        sim.appendMode = AppendMode.FALSE_NOT_DO_ONCE
        sim.readbackThrowOnce = true
        sim.type("cook")
        sim.deliverEchoes(force = true)
        checkEq(
            "getTextBeforeCursor throw cook form=$form",
            sim.text.toString(), "cook",
        )
        val sim2 = Sim(form = form)
        sim2.throwBatchOnce = true
        sim2.type("cook")
        sim2.boundary(" ")
        sim2.deliverEchoes(force = true)
        checkEq(
            "batch throw cook form=$form",
            sim2.text.toString(), "cook ",
        )
        val sim3 = Sim(form = form)
        sim3.appendMode = AppendMode.FALSE_AFTER_DO_ONCE
        sim3.readbackNullOnce = true
        sim3.key('c')
        sim3.throwPerformOnce = true
        sim3.throwSendDownUpOnce = true
        sim3.enterSend()
        sim3.key('a')
        sim3.deliverEchoes(force = true)
        checkEq(
            "perform/sendDownUp throw enter form=$form",
            sim3.text.toString(), "a",
        )
    }

    // Cook moi nhip: cham/nhanh lag echo + boundary/enter.
    for (form in Form.values()) {
        for (lag in listOf(0, 1, 2, 4)) {
            val sim = Sim(form = form)
            sim.echoLag = lag
            sim.type("cook")
            sim.boundary(" ")
            sim.type("cook")
            sim.enterSend()
            sim.type("cook")
            sim.deliverEchoes(force = true)
            checkEq(
                "cook moi nhip form=$form lag=$lag",
                sim.text.toString(), "cook",
            )
            check(
                "cook moi nhip no mismatch form=$form lag=$lag",
                sim.mismatch == 0,
                "mismatch=${sim.mismatch}",
            )
        }
    }

    println("v75 harness: $passed pass, $failed fail")
    if (failed > 0) kotlin.system.exitProcess(1)
}
