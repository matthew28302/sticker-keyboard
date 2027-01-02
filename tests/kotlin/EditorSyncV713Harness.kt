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
        // v7.13 mirror Service: ops rong van retry pending.
        if (ops.isEmpty() && pending.isEmpty()) return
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
                                // v7.13: hau kiem moi append.
                                appendVerify.add(op to false)
                            }
                            AppendMode.TRUE_NOT_DO_ONCE -> {
                                appendModeUsed = true
                                // v7.13: hau kiem moi append.
                                appendVerify.add(op to false)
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
        if (!isPendingRetry) {
            // v7.13 mirror Service: xac nhan doc lan hai
            // truoc repair, chong snapshot stale controlled.
            val confirm = readSnapshot(window)
            if (confirm != null) {
                val confirmVerdict = classify(confirm)
                when {
                    confirmVerdict ==
                        DeterministicEditor.ReadbackVerdict.OK ->
                        return Outcome.DONE
                    confirmVerdict == verdict -> snap = confirm
                    else -> return Outcome.DEFERRED
                }
            }
        }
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
        if (!isPendingRetry) {
            // v7.13 mirror Service: xac nhan doc lan hai
            // truoc repair, chong snapshot stale controlled.
            val confirm = readSnapshot(window)
            if (confirm != null) {
                val confirmVerdict = classify(confirm)
                when {
                    confirmVerdict ==
                        DeterministicEditor.AppendReadbackVerdict.OK ->
                        return Outcome.DONE
                    confirmVerdict == verdict -> snap = confirm
                    else -> return Outcome.DEFERRED
                }
            }
        }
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
        if (!isPendingRetry) {
            // v7.13 mirror Service: xac nhan doc lan hai
            // truoc repair, chong snapshot stale controlled.
            val confirm = readSnapshot(window)
            if (confirm != null) {
                val confirmVerdict = classify(confirm)
                when {
                    confirmVerdict ==
                        DeterministicEditor.DeleteReadbackVerdict.OK ->
                        return Outcome.DONE
                    confirmVerdict == verdict -> snap = confirm
                    else -> return Outcome.DEFERRED
                }
            }
        }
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
        execute(
            det.syncTo(
                TelexEngine.tokenDisplayForm(raw.toString()),
            ),
        )
        deliverEchoes()
    }

    fun backspace() {
        if (raw.isNotEmpty()) {
            raw.deleteCharAt(raw.length - 1)
        }
        execute(
            det.syncTo(
                TelexEngine.tokenDisplayForm(raw.toString()),
            ),
        )
        deliverEchoes()
    }

    fun type(s: String) {
        for (ch in s) key(ch)
    }

    fun finalize() {
        execute(
            det.finalizeTo(
                TelexEngine.tokenCommitForm(raw.toString()),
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


private fun traceWord(
    sim: Sim,
    word: String,
    label: String,
    assertTrace: Boolean = true,
): List<String> {
    val trace = mutableListOf<String>()
    for ((i, ch) in word.withIndex()) {
        sim.key(ch)
        val got = nfc(sim.text.toString())
        trace.add(got)
        if (assertTrace) {
            checkEq(
                "$label display ${word.substring(0, i + 1)}",
                got,
                TelexEngine.tokenDisplayForm(
                    word.substring(0, i + 1),
                ),
            )
        }
    }
    sim.finalize()
    checkEq(
        "$label commit=display $word",
        nfc(sim.text.toString()),
        TelexEngine.tokenCommitForm(word),
    )
    sim.boundary(" ")
    sim.deliverEchoes(true)
    checkEq(
        "$label final $word",
        nfc(sim.text.toString()),
        TelexEngine.tokenCommitForm(word) + " ",
    )
    return trace
}

fun main() {
    val oracle = listOf(
        "iso", "thisa", "character", "whatsapp", "phuo",
        "cook", "casse", "office", "coffee", "dataa",
        "staffs", "buzzed", "degree", "daddy", "chrrac",
    )
    // 1. Editor thuong + echo tre/gop + dang NFC/NFD/
    // tone-only/modifier-only + API34 replaceText va
    // delete+commit: tung phim display dung engine.
    for (api34 in listOf(true, false))
    for (form in Form.values())
    for (lag in listOf(0, 1, 2, 3))
    for (coal in listOf(false, true))
    for (word in oracle) {
        val sim = Sim(api34, form)
        sim.echoLag = lag
        sim.coalesceEchoes = coal
        traceWord(
            sim, word,
            "normal api34=$api34 form=$form lag=$lag " +
                "coal=$coal",
        )
    }
    // Log chung minh tung phim 3 case may that.
    for (word in listOf("iso", "thisa", "character")) {
        val sim = Sim(true, Form.NFC)
        val trace = traceWord(sim, word, "log $word")
        println("TRACE $word ${trace.joinToString(" -> ")}")
    }
    // 2. Ma tran editor loi mot lan: append/replace
    // false/throw/partial/true-not-do moi dang, moi
    // form/API/echo: final dung oracle, khong mat/
    // nhan doi chu. (Truoc v7.13 append true-not-do
    // chu don mat chu dau: character->haracter.)
    for (api34 in listOf(true, false))
    for (form in Form.values())
    for (rm in ReplaceMode.values())
    for (am in AppendMode.values())
    for (lag in listOf(0, 2))
    for (word in oracle) {
        val sim = Sim(api34, form, rm, am)
        sim.echoLag = lag
        // Fault mot lan ap vao op dau tien; trace trung
        // gian co the lech mot phim roi repair, chi
        // assert commit/final.
        traceWord(
            sim, word,
            "fault api34=$api34 form=$form rm=$rm am=$am " +
                "lag=$lag",
            assertTrace = false,
        )
    }
    // 3. Snapshot stale controlled: readback+extracted
    // cung stale dang partial is/this/ch/thi/rong tai
    // phim nguyen am khoi phuc marker. Truoc v7.13
    // repair ngay ra isoo/thisaa/isoiso; nay xac nhan
    // doc lan hai thay OK nen khong chen lai.
    val staleCases = listOf(
        Triple("iso", 2, "is" to 2),
        Triple("iso", 2, "i" to 1),
        Triple("iso", 2, "" to 0),
        Triple("thisa", 4, "this" to 4),
        Triple("thisa", 4, "thi" to 3),
        Triple("character", 3, "ch" to 2),
        Triple("character", 4, "chr" to 3),
        Triple("whatsapp", 4, "wha" to 3),
        Triple("cook", 3, "co" to 2),
    )
    for ((word, at, stale) in staleCases)
    for (api34 in listOf(true, false))
    for (form in Form.values()) {
        val sim = Sim(api34, form)
        for ((i, ch) in word.withIndex()) {
            if (i == at) {
                sim.staleSnapshotOnce = stale
                sim.staleExtractedOnce = stale
            }
            sim.key(ch)
        }
        sim.finalize(); sim.boundary(" ")
        sim.deliverEchoes(true)
        checkEq(
            "stale $word@$at api34=$api34 form=$form",
            nfc(sim.text.toString()),
            TelexEngine.tokenCommitForm(word) + " ",
        )
        if (api34 && form == Form.NFC) {
            println(
                "STALE $word stale=<${stale.first}> " +
                    "final=<${nfc(sim.text.toString())}>",
            )
        }
    }
    // 4. Doan van tron Anh-Viet qua editor controlled
    // echo tre + append nuot mot lan + stale partial.
    for (form in Form.values()) {
        val sim = Sim(true, form)
        sim.echoLag = 2
        sim.appendMode = AppendMode.TRUE_NOT_DO_ONCE
        val words = listOf(
            "iso", "thisa", "character", "whatsapp",
            "phuo", "cook", "casse", "office", "coffee",
            "dataa", "staffs", "tieengs", "vieetj",
        )
        for (word in words) sim.typeWord(word)
        sim.deliverEchoes(true)
        checkEq(
            "paragraph form=$form",
            nfc(sim.text.toString()),
            words.joinToString("") {
                TelexEngine.tokenCommitForm(it) + " "
            },
        )
    }
    // 5. Xoa-go lai tung phim sau khoi phuc marker.
    for (form in Form.values()) {
        val sim = Sim(true, form)
        sim.type("iso")
        sim.backspace()
        checkEq(
            "backspace iso->is form=$form",
            nfc(sim.text.toString()), "í",
        )
        sim.key('o')
        checkEq(
            "retype iso form=$form",
            nfc(sim.text.toString()), "iso",
        )
        sim.finalize(); sim.boundary(" ")
        checkEq(
            "retype final form=$form",
            nfc(sim.text.toString()), "iso ",
        )
    }
    println(
        "editor sync v7.13 harness: $passed pass, " +
            "$failed fail",
    )
    if (failed > 0) kotlin.system.exitProcess(1)
}
