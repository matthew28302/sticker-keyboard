import com.meowlish.stickerkeyboard.DeterministicEditor
import com.meowlish.stickerkeyboard.telex.TelexEngine
import java.text.Normalizer

/**
 * Harness v7.13 vong 3 (tester FAIL vong 2): loi that
 * bi stale che o phim dau (marker dao laji/nafy/cura/
 * cucng, partial truncated/insert-only) pending carry
 * qua space/Enter, repair khi actual fresh chung minh
 * sai (novel verdict/suffix proof; vong 4 settle khong
 * go), khong nhan doi khi stale keo qua boundary, deep
 * stale qua space roi go x, matrix partial x append
 * fault x stale, cau chu nay cung bi. Sim mirror
 * executeDetOps/retry/verify Service vong 3.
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
    MARKER_REORDERED,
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
    DEFERRED_AFTER_REPAIR,
}

private data class Pending(
    val op: DeterministicEditor.Op,
    val commandFailed: Boolean,
    val expectedCursor: Int,
    val batchId: Int,
    var suffix: String = "",
    var suffixKnown: Boolean = true,
    var deferrals: Int = 0,
    var repairAttempts: Int = 0,
    var settleAttempts: Int = 0,
    var lastRepairVerdict: String = "",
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
    // v7.13 vong 2: hang doi anh stale sau theo tung lan
    // doc (null = readback/extracted null hoac throw qua
    // safe wrapper). x2 = readback+extracted, x3 = them
    // confirm cung stale/null.
    val staleSnapshots = ArrayDeque<Pair<String, Int>?>()
    val staleExtracteds = ArrayDeque<Pair<String, Int>?>()
    var staleSelectedOnce: String? = null
    val staleSelectedQueue = ArrayDeque<String>()
    var selectedNullOnce = false
    var rangeNullOnce = false
    var replaceActualOnce: String? = null
    var deleteSelectionTrueNotDoOnce = false
    var deleteSelectionFalseAfterDoOnce = false
    var deleteSelectionFalseNotDoOnce = false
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
    private val maxRepairAttempts = 3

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
        if (staleSnapshots.isNotEmpty()) {
            val stale = staleSnapshots.removeFirst()
                ?: return null
            return Snap(stale.first, stale.second)
        }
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
        if (staleExtracteds.isNotEmpty()) {
            val stale = staleExtracteds.removeFirst()
                ?: return null
            return Snap(stale.first, stale.second)
        }
        if (extractedUnavailable) return null
        staleExtractedOnce?.let { (staleText, staleCursor) ->
            staleExtractedOnce = null
            return Snap(staleText, staleCursor)
        }
        return Snap(snapshotBefore(window), selStart)
    }


    /**
     * Mirror Service vong 4: readback null pending phai
     * note khoang echo kha thi, khong mismatch-reset.
     */
    private fun noteReadbackNullPending(
        op: DeterministicEditor.Op,
    ) {
        val intended = pendingIntendedDisplay(op)
        val oldDisplay = when (op) {
            is DeterministicEditor.Op.Replace -> op.oldDisplay
            is DeterministicEditor.Op.Append -> op.oldDisplay
            is DeterministicEditor.Op.DeleteBefore ->
                op.tailBefore
            is DeterministicEditor.Op.DeleteSelection -> ""
        }
        val expected = det.expectedCursor
        val displayStart = expected -
            det.editorTextLength(intended)
        det.noteDeferredRepair(
            det.lastCreatedBatchId(),
            expected, expected,
            displayStart + det.editorTextLength(oldDisplay),
            possibleMin = displayStart,
            possibleMax = expected + 8,
        )
    }

    fun execute(ops: List<DeterministicEditor.Op>) {
        // Mirror Service vong 3: ops rong van retry
        // pending; pending ambiguous carry qua op sau,
        // chi ABANDONED chan op moi.
        if (ops.isEmpty() && pending.isEmpty()) return
        if (!retryPending()) return
        val carriedPending = pending.toList()
        // safeBeginBatchEdit throw: chay khong batch.
        if (throwBatchOnce) throwBatchOnce = false
        val replaceVerify = mutableListOf<
            Pair<DeterministicEditor.Op.Replace, Boolean>>()
        val appendVerify = mutableListOf<
            Pair<DeterministicEditor.Op.Append, Boolean>>()
        val deleteVerify = mutableListOf<
            Pair<DeterministicEditor.Op.DeleteBefore, Boolean>>()
        var deleteSelectionVerify:
            Pair<DeterministicEditor.Op.DeleteSelection,
                Boolean>? = null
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
                    if (replaceActualOnce != null) {
                        val bad = replaceActualOnce!!
                        replaceActualOnce = null
                        val from = maxOf(
                            0,
                            selStart -
                                stored(effectiveOp.oldDisplay)
                                    .length,
                        )
                        text.replace(from, selEnd, stored(bad))
                        selStart = from + stored(bad).length
                        selEnd = selStart
                    } else when (mode) {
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
                        ReplaceMode.MARKER_REORDERED -> {
                            // Editor controlled dao marker
                            // truoc nguyen am/glide/coda cuoi
                            // va mat dau: laij->laji,
                            // nayf->nafy, cuar->cura,
                            // cungx->cuxng. Khong co dau
                            // thanh thi lam dung nhu OK.
                            val marker =
                                effectiveOp.text
                                    .firstNotNullOfOrNull { ch ->
                                        nfd(ch.toString())
                                            .firstNotNullOfOrNull {
                                                mark ->
                                                when (mark.code) {
                                                    0x0301 -> 's'
                                                    0x0300 -> 'f'
                                                    0x0309 -> 'r'
                                                    0x0303 -> 'x'
                                                    0x0323 -> 'j'
                                                    else -> null
                                                }
                                            }
                                    }
                            if (marker == null ||
                                effectiveOp.oldDisplay.length < 2
                            ) {
                                doReplace()
                            } else {
                                val prefixLen =
                                    (effectiveOp.newDisplay
                                        .length -
                                        effectiveOp.text.length)
                                        .coerceIn(
                                            0,
                                            effectiveOp.oldDisplay
                                                .length,
                                        )
                                val pos = minOf(
                                    prefixLen + 1,
                                    effectiveOp.oldDisplay
                                        .length,
                                )
                                val bad =
                                    effectiveOp.oldDisplay
                                        .substring(0, pos) +
                                        marker +
                                        effectiveOp.oldDisplay
                                            .substring(pos)
                                val from = maxOf(
                                    0,
                                    selStart -
                                        stored(effectiveOp
                                            .oldDisplay).length,
                                )
                                text.replace(
                                    from, selEnd, stored(bad),
                                )
                                selStart =
                                    from + stored(bad).length
                                selEnd = selStart
                            }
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
                    // Mirror Service v7.13 vong 2: hau kiem
                    // ca true-not-do, stale selected hoan DEL.
                    val failed = when {
                        deleteSelectionFalseNotDoOnce -> {
                            deleteSelectionFalseNotDoOnce = false
                            true
                        }
                        deleteSelectionFalseAfterDoOnce -> {
                            deleteSelectionFalseAfterDoOnce = false
                            text.delete(selStart, selEnd)
                            selEnd = selStart
                            true
                        }
                        deleteSelectionTrueNotDoOnce -> {
                            deleteSelectionTrueNotDoOnce = false
                            false
                        }
                        else -> {
                            text.delete(selStart, selEnd)
                            selEnd = selStart
                            false
                        }
                    }
                    deleteSelectionVerify = op to failed
                }
            }
            record(oldS, oldE)
        }
        for ((op, failedFlag) in replaceVerify) {
            val outcome = verifyReplace(op, failedFlag)
            if (outcome == Outcome.DEFERRED ||
                outcome == Outcome.DEFERRED_AFTER_REPAIR ||
                outcome == Outcome.READBACK_NULL
            ) {
                if (outcome == Outcome.READBACK_NULL) {
                    noteReadbackNullPending(op)
                }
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
                outcome == Outcome.DEFERRED_AFTER_REPAIR ||
                outcome == Outcome.READBACK_NULL
            ) {
                if (outcome == Outcome.READBACK_NULL) {
                    noteReadbackNullPending(op)
                }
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
                outcome == Outcome.DEFERRED_AFTER_REPAIR ||
                outcome == Outcome.READBACK_NULL
            ) {
                if (outcome == Outcome.READBACK_NULL) {
                    noteReadbackNullPending(op)
                }
                pending.add(
                    Pending(
                        op, failedFlag, det.expectedCursor,
                        det.lastCreatedBatchId(),
                    ),
                )
            }
        }
        deleteSelectionVerify?.let { (op, failedFlag) ->
            val outcome = verifyDeleteSelection(op)
            if (outcome == Outcome.DEFERRED ||
                outcome == Outcome.DEFERRED_AFTER_REPAIR ||
                outcome == Outcome.READBACK_NULL
            ) {
                if (outcome == Outcome.READBACK_NULL) {
                    noteReadbackNullPending(op)
                }
                pending.add(
                    Pending(
                        op, failedFlag, det.expectedCursor,
                        det.lastCreatedBatchId(),
                    ),
                )
            }
        }
        if (ops.isNotEmpty() && carriedPending.isNotEmpty()) {
            for (item in carriedPending) {
                if (!applyOpsToPendingSuffix(item, ops)) {
                    pending.remove(item)
                    det.removeDeferredRepair(item.batchId)
                }
            }
            if (carriedPending.any {
                    it in pending && it.suffixKnown &&
                        (it.suffix.length >= 2 ||
                            it.suffix.any { ch ->
                                !ch.isLetterOrDigit()
                            })
                }
            ) {
                retryPending()
            }
        }
    }


    // Mirror editor that cho repair inline cua Service:
    // batch delete+commit ghi echo tung buoc, repair
    // failure transient thi ca batch khong lam.
    private var repairBlockFailed = false
    inner class FakeIc {
        fun deleteSurroundingText(
            count: Int, after: Int,
        ): Boolean {
            if (!repairBlockFailed && count > 0) {
                val oldS = selStart
                val oldE = selEnd
                deleteBeforeSelection(count)
                record(oldS, oldE)
            }
            return true
        }
        fun commitText(
            textToCommit: CharSequence, cursor: Int,
        ): Boolean {
            if (!repairBlockFailed &&
                textToCommit.isNotEmpty()
            ) {
                val oldS = selStart
                val oldE = selEnd
                commitAtSelection(textToCommit.toString())
                record(oldS, oldE)
            }
            return true
        }
    }
    private val ic = FakeIc()
    private fun safeBeginBatchEdit(ic: FakeIc) {
        repairAttempts++
        repairBlockFailed = repairFailuresRemaining > 0
        if (repairBlockFailed) repairFailuresRemaining--
    }
    private fun safeEndBatchEdit(ic: FakeIc) {
        repairBlockFailed = false
    }
    private fun safeSelectedText(): String? =
        if (staleSelectedQueue.isNotEmpty()) {
            staleSelectedQueue.removeFirst()
        } else staleSelectedOnce?.also { staleSelectedOnce = null }
            ?: if (selectedNullOnce) {
                selectedNullOnce = false
                null
            } else {
                text.substring(selStart, selEnd)
            }
    private fun readSelectionRange(): Pair<Int, Int>? =
        if (rangeNullOnce) {
            rangeNullOnce = false
            null
        } else {
            selStart to selEnd
        }
    private fun sendDelKey() {
        val oldS = selStart
        val oldE = selEnd
        if (selStart < selEnd) {
            text.delete(selStart, selEnd)
            selEnd = selStart
        } else {
            deleteBeforeSelection(1)
        }
        record(oldS, oldE)
    }
    private fun abandonTokenSim() {
        pending.clear()
        det.clearDeferredRepair()
        det.abandonToken()
        raw.clear()
    }
    /** Mirror Handler settle sau khi dung go. */
    fun settlePending() {
        if (pending.isEmpty()) return
        retryPending(settle = true)
        if (pending.isNotEmpty() &&
            pending.all { it.settleAttempts >= 64 }
        ) {
            pending.clear()
            det.clearDeferredRepair()
        }
        deliverEchoes()
    }
    private fun settlePendingBeforeSend() {
        retryPending(beforeSend = true)
    }

    private fun retryPending(
        settle: Boolean = false,
        beforeSend: Boolean = false,
    ): Boolean {
        if (retryingPending ||
            pending.isEmpty()
        ) {
            return true
        }
        retryingPending = true
        var blocked = false
        try {
            var passes = 0
            while (pending.isNotEmpty() &&
                passes < 2
            ) {
                passes++
                val items = pending.toList()
                pending.clear()
                var resolvedAny = false
                for (item in items) {
                    if (settle) item.settleAttempts++
                    val outcome = when (val op = item.op) {
                        is DeterministicEditor.Op.Replace ->
                            verifyReplace(op, item.commandFailed,
                                item.expectedCursor,
                                item.batchId,
                                isPendingRetry = true,
                                pendingItem = item,
                                settleAttempt =
                                if (settle) {
                                    item.settleAttempts
                                } else {
                                    0
                                },
                                beforeSend = beforeSend,
                            )
                        is DeterministicEditor.Op.Append ->
                            verifyAppend(op, item.commandFailed,
                                item.expectedCursor,
                                item.batchId,
                                isPendingRetry = true,
                                pendingItem = item,
                                settleAttempt =
                                if (settle) {
                                    item.settleAttempts
                                } else {
                                    0
                                },
                                beforeSend = beforeSend,
                            )
                        is DeterministicEditor.Op.DeleteBefore ->
                            verifyDelete(op, item.commandFailed,
                                item.batchId,
                                isPendingRetry = true,
                                pendingItem = item,
                                settleAttempt =
                                if (settle) {
                                    item.settleAttempts
                                } else {
                                    0
                                },
                                beforeSend = beforeSend,
                            )
                        is DeterministicEditor.Op.DeleteSelection ->
                            verifyDeleteSelection(op,
                                isPendingRetry = true,
                                settleAttempt =
                                if (settle) {
                                    item.settleAttempts
                                } else {
                                    0
                                },
                                beforeSend = beforeSend,
                            )
                    }
                    when (outcome) {
                        Outcome.DONE -> {
                            resolvedAny = true
                            det.removeDeferredRepair(
                                item.batchId,
                            )
                        }
                        Outcome.DEFERRED,
                        Outcome.READBACK_NULL -> {
                            item.deferrals++
                            if (item.deferrals <= 128 &&
                                item.suffix.length <= 64
                            ) {
                                pending.add(item)
                            } else {
                                det
                                    .removeDeferredRepair(
                                        item.batchId,
                                    )
                            }
                        }
                        Outcome
                            .DEFERRED_AFTER_REPAIR -> {
                            item.repairAttempts++
                            item.deferrals++
                            pending.add(item)
                        }
                        Outcome.ABANDONED -> {
                            blocked = true
                            det.removeDeferredRepair(
                                item.batchId,
                            )
                        }
                    }
                }
                if (!resolvedAny) break
            }
            if (pending.isEmpty()) {
                det.clearDeferredRepair()
            }
        } finally {
            retryingPending = false
        }
        return !blocked
    }

    /**
     * Handler settle khi user dung go: retry pending,
     * con mo ho thi hen lai toi da 64 lan settle roi bo
     * pending (khong repair mu vinh vien, khong chan
     * phim). Diverged/gui+xoa thi huy, khong hoi chu.
     */

    private fun pendingIntendedDisplay(
        op: DeterministicEditor.Op,
    ): String = when (op) {
        is DeterministicEditor.Op.Replace -> op.newDisplay
        is DeterministicEditor.Op.Append -> op.newDisplay
        is DeterministicEditor.Op.DeleteBefore ->
            if (op.tailBefore.endsWith(op.deletedText) &&
                op.deletedText.isNotEmpty()
            ) {
                op.tailBefore.dropLast(op.deletedText.length)
            } else {
                op.tailBefore
            }
        is DeterministicEditor.Op.DeleteSelection -> ""
    }


    private fun applyOpsToPendingSuffix(
        item: Pending,
        ops: List<DeterministicEditor.Op>,
    ): Boolean {
        val intended = pendingIntendedDisplay(item.op)
        var tail = intended + item.suffix
        for (op in ops) {
            when (op) {
                is DeterministicEditor.Op.Append -> {
                    if (item.op is
                        DeterministicEditor.Op.DeleteSelection
                    ) {
                        // Go tiep thay vung chon con lai
                        // hoac chen tai con tro da xoa:
                        // pending DEL bi supersede, DEL
                        // sau se xoa nham ky tu moi.
                        return false
                    }
                    if (op.selectionLength > 0) {
                        item.suffixKnown = false
                    } else {
                        tail += op.text
                    }
                }
                is DeterministicEditor.Op.Replace -> {
                    when {
                        op.oldDisplay.isNotEmpty() &&
                            tail.endsWith(op.oldDisplay) -> {
                            tail = tail.dropLast(
                                op.oldDisplay.length,
                            ) + op.newDisplay
                            if (!tail.startsWith(intended)) {
                                // Op sau bien doi/ghi de ca
                                // vung pending (finalize/
                                // tone tren token chua
                                // pending): verify op sau
                                // chiu dang cuoi.
                                return false
                            }
                        }
                        op.oldDisplay.isEmpty() ->
                            tail += op.text
                        else -> item.suffixKnown = false
                    }
                }
                is DeterministicEditor.Op.DeleteBefore -> {
                    if (tail.length >= op.count) {
                        tail = tail.dropLast(op.count)
                        if (tail.length < intended.length) {
                            return false
                        }
                    } else {
                        return false
                    }
                }
                is DeterministicEditor.Op.DeleteSelection ->
                    item.suffixKnown = false
            }
        }
        item.suffix = if (tail.startsWith(intended)) {
            tail.drop(intended.length)
        } else {
            item.suffixKnown = false
            item.suffix
        }
        return item.suffix.length <= 64
    }

    /**
     * Retry pending FIFO, toi da 2 pass khi mot pending
     * giai quyet mo duong cho pending truoc (suffix cua
     * pending truoc chua dang intended cua pending sau).
     * DEFERRED/READBACK_NULL carry qua op ke, chi
     * ABANDONED chan op moi. [settle] = Handler hen sau
     * khi dung go, [beforeSend] = Enter gui: chi repair
     * khi chung minh duoc, mo ho thi giu pending cho
     * caller huy truoc action, khong nhan doi/resurrect.
     */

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
        commandFailed: Boolean = false,
        expectedCursorOverride: Int? = null,
        batchId: Int? = null,
        isPendingRetry: Boolean = false,
        pendingItem: Pending? = null,
        settleAttempt: Int = 0,
        beforeSend: Boolean = false,
    ): Outcome {
        // v7.13 vong 3 pending-retry settle tan goc:
        // verdict novel (partial/marker dao/corrupted/
        // commit-swallowed) la bang chung fresh repair
        // ngay o retry; verdict mo ho NOT_DONE (snapshot
        // = display truoc op) co the stale che loi that
        // hoac loi that chua lam, chi repair khi suffix
        // proof chung minh fresh (vong 4: settle/thoi
        // gian khong phai proof). Chua chung minh thi
        // carry pending qua space/Enter/phim ke toi cap.
        val suffix = pendingItem?.suffix ?: ""
        val suffixKnown = pendingItem?.suffixKnown ?: true
        val expectedCursorPos = expectedCursorOverride
            ?: det.expectedCursor
        val detCursorAtStart = det.expectedCursor
        fun currentExpected(): Int =
            if (suffix.isNotEmpty()) {
                expectedCursorPos
            } else if (detCursorAtStart >= 0 &&
                expectedCursorPos >= 0
            ) {
                expectedCursorPos +
                    (det.expectedCursor - detCursorAtStart)
            } else {
                expectedCursorPos
            }
        val window = maxOf(
            det.nfdLength(op.newDisplay),
            det.nfdLength(op.oldDisplay) +
                det.nfdLength(op.text),
        ) + det.nfdLength(suffix) + 2
        var suffixRawLen = 0
        var suffixProven = false
        var lastCore: Snap? = null
        var lastFull: Snap? = null
        fun classify(
            snapshot: Snap,
            failed: Boolean = commandFailed,
        ): DeterministicEditor.ReadbackVerdict {
            lastFull = snapshot
            val core = if (suffix.isEmpty()) {
                suffixRawLen = 0
                suffixProven = false
                snapshot
            } else {
                val rawLen = if (suffixKnown) {
                    det.suffixActualLength(
                        snapshot.text, suffix,
                    )
                } else {
                    null
                } ?: run {
                    suffixRawLen = 0
                    suffixProven = false
                    lastCore = snapshot
                    return DeterministicEditor
                        .ReadbackVerdict.UNKNOWN
                }
                suffixRawLen = rawLen
                // Suffix go sau op: snapshot stale truoc
                // op khong chua suffix dai >=2 hoac co dau
                // phan cach; cursor core trong classify
                // chan trung hop hau to cu.
                suffixProven = suffix.length >= 2 ||
                    suffix.any { !it.isLetterOrDigit() }
                Snap(
                    snapshot.text.dropLast(rawLen),
                    if (snapshot.cursor >= 0) {
                        snapshot.cursor - rawLen
                    } else {
                        -1
                    },
                )
            }
            lastCore = core
            return det.classifyReplaceReadback(
                core.text, op,
                actualCursor = core.cursor,
                expectedCursorPos = currentExpected(),
                commandFailed = failed,
                notDonePossible = true,
            )
        }
        var snapshot = readSnapshot(window)
            ?: return Outcome.READBACK_NULL
        var verdict = classify(snapshot)
        snapshot = lastCore ?: snapshot
        fun deferred(): Outcome {
            val displayStart = currentExpected() -
                det.editorTextLength(op.newDisplay)
            val prefixLen = (op.newDisplay.length -
                op.text.length).coerceIn(
                    0, op.oldDisplay.length,
                )
            det.noteDeferredRepair(
                batchId ?: det.lastCreatedBatchId(),
                snapshot.cursor + suffixRawLen,
                currentExpected() +
                    det.editorTextLength(suffix),
                currentExpected() -
                    det.editorTextLength(op.newDisplay) +
                    det.editorTextLength(op.oldDisplay),
                possibleMin = displayStart +
                    det.editorTextLength(
                        op.oldDisplay.substring(0, prefixLen),
                    ),
                possibleMax = displayStart + maxOf(
                    det.editorTextLength(op.oldDisplay) + 1,
                    det.editorTextLength(
                        op.oldDisplay + op.text,
                    ),
                    det.editorTextLength(op.newDisplay),
                ) + suffixRawLen + 2,
            )
            return Outcome.DEFERRED
        }
        fun noteDelayedRepair() {
            det.noteDelayedRepairEcho(
                batchId ?: -1,
                currentExpected() -
                    det.editorTextLength(op.newDisplay),
                currentExpected() +
                    det.editorTextLength(suffix),
                currentExpected() +
                    det.editorTextLength(suffix),
            )
        }
        fun deferredAfterRepair(): Outcome {
            noteDelayedRepair()
            deferred()
            return Outcome.DEFERRED_AFTER_REPAIR
        }
        // v7.13 vong 4: thoi gian/settle KHONG phai
        // bang chung snapshot tuoi (stale keo >360ms
        // repair nhan doi chu). Proof tuoi that duy
        // nhat o day: suffix go sau op co mat trong
        // snapshot. Novel verdict (partial/marker dao/
        // corrupted khac moi trang thai stale kha di)
        // repair o retry/settle1 theo nhanh rieng.
        fun provenFresh(): Boolean = suffixProven
        fun withSuffix(
            plan: DeterministicEditor.RepairPlan,
        ): DeterministicEditor.RepairPlan =
            if (suffix.isEmpty()) {
                plan
            } else {
                plan.copy(
                    deleteCount = plan.deleteCount +
                        suffixRawLen,
                    text = plan.text + suffix,
                    actualCursor = if (plan.actualCursor >= 0) {
                        plan.actualCursor + suffixRawLen
                    } else {
                        -1
                    },
                    expectedCursor =
                    if (plan.expectedCursor >= 0) {
                        plan.expectedCursor +
                            det.editorTextLength(suffix)
                    } else {
                        -1
                    },
                    actualDisplay = plan.actualDisplay + suffix,
                    expectedDisplay =
                    plan.expectedDisplay + suffix,
                )
            }
        // v7.5: mo rong cua so lay con tro that cho MOI
        // verdict chua OK khi chua biet con tro, khong chi
        // UNKNOWN: verdict repair dua hau to ngan (tien to
        // chung rong cua rewrite modifier dau token) tung
        // sua nham partial "w" thanh "wwh" o van ban dai
        // hon cua so hau kiem.
        fun settleRegionRepair(): Outcome? {
            // Snapshot thieu suffix/unknown form o settle
            // lan 2: vung thuc te tu displayStart toi con
            // tro khac intended tail thi repair tron vung
            // (cook mat sach chu do delete op an vao text
            // thieu), khong bo pending de chu sai.
            if (!provenFresh() ||
                (pendingItem?.repairAttempts ?: 0) >= 1
            ) {
                return null
            }
            val intended = op.newDisplay + suffix
            val oldRegion = op.oldDisplay + suffix
            val displayStart = currentExpected() -
                    det.editorTextLength(op.newDisplay)
            val fullSnapshot = lastFull ?: snapshot
            val actualCursor = fullSnapshot.cursor
            if (displayStart < 0 || actualCursor < 0) {
                return null
            }
            val regionLen = actualCursor - displayStart
            if (regionLen < 0 ||
                regionLen >
                det.nfdLength(intended) + 4 ||
                fullSnapshot.text.length < regionLen
            ) {
                return null
            }
            val actualRegion = fullSnapshot.text.takeLast(
                regionLen,
            )
            if (det.nfc(actualRegion) == oldRegion &&
                verdict.name == "NOT_DONE"
            ) {
                // Dang ambiguous that: repair thuong
                // theo op, khong repair tron vung.
                return null
            }
            if (det.nfc(actualRegion) == intended) {
                return Outcome.DONE
            }
            pendingItem?.lastRepairVerdict = "REGION"
            noteDelayedRepair()
            safeBeginBatchEdit(ic)
            try {
                if (regionLen > 0) {
                    try {
                        ic.deleteSurroundingText(regionLen, 0)
                    } catch (e: Exception) {
                    }
                }
                try {
                    ic.commitText(intended, 1)
                } catch (e: Exception) {
                }
            } finally {
                safeEndBatchEdit(ic)
            }
            deferred()
            return Outcome.DEFERRED_AFTER_REPAIR
        }
        if (verdict !=
            DeterministicEditor.ReadbackVerdict.OK &&
            snapshot.cursor < 0 &&
            expectedCursorPos >= 0 &&
            snapshot.text.length >= window
        ) {
            // Mo ho + van ban dai hon cua so hau to: mo rong
            // cua so toi con tro ky vong khong tran de lay
            // con tro thuc te.
            val expandedWindow = expectedCursorPos + window
            readSnapshot(expandedWindow)?.let {
                val expandedVerdict = classify(it)
                // v7.5 vong 2: mo rong xau di thanh UNKNOWN
                // thi giu verdict/anh chup dau da chung minh
                // repair, khong bo repair vi cua so dai.
                if (expandedVerdict !=
                    DeterministicEditor.ReadbackVerdict.UNKNOWN ||
                    verdict ==
                    DeterministicEditor.ReadbackVerdict.UNKNOWN
                ) {
                    snapshot = lastCore ?: it
                    verdict = expandedVerdict
                }
            }
        }
        val repairVerdicts = setOf(
            DeterministicEditor.ReadbackVerdict.NOT_DONE,
            DeterministicEditor.ReadbackVerdict.PARTIAL,
            DeterministicEditor.ReadbackVerdict
                .DELETE_SWALLOWED,
            DeterministicEditor.ReadbackVerdict
                .COMMIT_SWALLOWED,
        )
        if (verdict == DeterministicEditor.ReadbackVerdict
                .UNKNOWN || verdict in repairVerdicts
        ) {
            var extractedConfirmed = false
            val extracted = extractedSnapshot(window)
            if (extracted != null) {
                val extractedVerdict = classify(extracted)
                if (extractedVerdict ==
                    DeterministicEditor.ReadbackVerdict.OK
                ) {
                    // Readback stale, lenh da lam that.
                    return Outcome.DONE
                }
                if (extractedVerdict in repairVerdicts) {
                    snapshot = lastCore ?: extracted
                    verdict = extractedVerdict
                    extractedConfirmed = true
                }
            }
            if (verdict ==
                DeterministicEditor.ReadbackVerdict.UNKNOWN
            ) {
                // Snapshot khong chua suffix/unknown form:
                // carry pending toi cap (vong 4: khong
                // DONE theo settle/Enter), chi region
                // repair khi suffix proof.
                settleRegionRepair()?.let { return it }
                // Vong 4: UNKNOWN giu pending toi cap
                // (khong DONE theo settle: laij NFD deep
                // stale mat space; region repair khi
                // suffix proof + actual lech intended),
                // nhung luot dau chi khi lenh false/throw
                // (text cat cut that). UNKNOWN lenh true
                // thuong la lech prefix do loi pending
                // truoc: pending thua an stale read cua
                // op sau, verify op sau READBACK_NULL
                // khong note, echo partial mismatch-reset
                // huy pending that (cook oôook). Khong
                // noteDeferredRepair cho UNKNOWN: note
                // thua nuot echo thuong lech FIFO.
                return if (isPendingRetry ||
                    commandFailed
                ) {
                    Outcome.DEFERRED
                } else {
                    Outcome.DONE
                }
            }
            if (!isPendingRetry &&
                verdict == DeterministicEditor.ReadbackVerdict
                    .NOT_DONE &&
                (commandFailed || !extractedConfirmed)
            ) {
                // NOT_DONE chua co extracted xac nhan (hoac
                // lenh false/throw) hoan ngay, khong can
                // confirm. Verdict con lai di qua confirm
                // ben duoi: luot dau khong OK deu hoan
                // pending (stale sau), repair echo chen
                // dung vi tri batch goc nen thu tu echo
                // batch ke tiep khong bi pha.
                return deferred()
            }
        }
        if (verdict !in repairVerdicts) {
            return Outcome.DONE
        }
        if (isPendingRetry &&
            (pendingItem?.repairAttempts ?: 0) >= 1 &&
            (verdict == DeterministicEditor.ReadbackVerdict
                .NOT_DONE ||
                verdict.name ==
                pendingItem?.lastRepairVerdict)
        ) {
            // Da repair 1 lan, verdict lap lai co the la
            // snapshot stale sau repair: bo pending thay
            // vi repair lai nhan doi/xoa thua.
            return Outcome.DONE
        }
        if (verdict == DeterministicEditor.ReadbackVerdict
                .NOT_DONE && isPendingRetry &&
            !provenFresh()
        ) {
            return deferred()
        }
        fun repairDeleteCommit(
            deleteCount: Int,
            text: String,
        ) {
            // Repair giu suffix da go sau op: xoa ca
            // suffix thuc te roi commit lai dung thu tu.
            val totalDelete = deleteCount + suffixRawLen
            val totalText = text + suffix
            safeBeginBatchEdit(ic)
            try {
                if (totalDelete > 0) {
                    try {
                        ic.deleteSurroundingText(totalDelete, 0)
                    } catch (e: Exception) {
                        // Doc lai ben duoi quyet dinh retry.
                    }
                }
                if (totalText.isNotEmpty() ||
                    op.selectionLength > 0
                ) {
                    try {
                        ic.commitText(totalText, 1)
                    } catch (e: Exception) {
                        // Doc lai ben duoi quyet dinh retry.
                    }
                }
            } finally {
                safeEndBatchEdit(ic)
            }
        }
        // v7.13 vong 2 rule chung stale sau: anh chup
        // trong cung mot luot op (readback + extracted +
        // confirm) co the cung stale theo thoi gian du
        // cung verdict, confirm null/throw cung khong
        // chung minh duoc loi that. Luot dau chi DONE khi
        // confirm OK (editor da settle, lenh lam that);
        // moi ket qua con lai (cung verdict/khac/UNKNOWN/
        // null/throw) DEFERRED sang pending retry o
        // op/phim sau, khong repair ngay nhan doi chu.
        // Pending retry da qua ranh gioi op (editor
        // settle): confirm OK thi khong repair, confirm
        // verdict repair thi repair theo anh chup moi
        // nhat, confirm null/khac thi repair theo
        // snapshot+extracted o ranh gioi settle.
        if (verdict.name == "NOT_DONE" && provenFresh()) {
            settleRegionRepair()?.let { return it }
        }
        run {
            val confirm = readSnapshot(window)
            if (confirm != null) {
                val confirmVerdict = classify(confirm)
                when {
                    confirmVerdict ==
                        DeterministicEditor.ReadbackVerdict.OK ->
                        return Outcome.DONE
                    !isPendingRetry ->
                        return deferred()
                    confirmVerdict in repairVerdicts -> {
                        snapshot = lastCore ?: confirm
                        verdict = confirmVerdict
                        if (verdict ==
                            DeterministicEditor.ReadbackVerdict
                                .NOT_DONE && !provenFresh()
                        ) {
                            return deferred()
                        }
                    }
                    else -> {
                        if (verdict ==
                            DeterministicEditor.ReadbackVerdict
                                .NOT_DONE && !provenFresh()
                        ) {
                            return deferred()
                        }
                    }
                }
            } else if (!isPendingRetry ||
                (verdict == DeterministicEditor.ReadbackVerdict
                    .NOT_DONE && !provenFresh())
            ) {
                return deferred()
            }
        }
        var attempts = 0
        var deleteSwallowedNoted = false
        var partialNoted = false
        while (verdict in repairVerdicts) {
            if (attempts >= 1) {
                // Mot repair moi luot: doc lai con verdict
                // repair co the stale sau repair, carry
                // pending thay vi repair lai nhan doi.
                val extracted =
                    extractedSnapshot(window)
                if (extracted != null &&
                    classify(extracted) ==
                    DeterministicEditor.ReadbackVerdict.OK
                ) {
                    noteDelayedRepair()
                    return Outcome.DONE
                }
                return deferredAfterRepair()
            }
            if (attempts >= maxRepairAttempts) {
                // Extracted OK o luot cuoi chan abandon oan
                // khi anh chup sau repair stale.
                val extracted =
                    extractedSnapshot(window)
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
                abandonTokenSim()
                return Outcome.ABANDONED
            }
            // Hoc dang mot lan khi da quyet dinh repair
            // that (classify verdict repair khong tu hoc,
            // idempotent - xem DeterministicEditor
            // .noteReadbackForm), dich plan theo delta hoc.
            when (verdict) {
                DeterministicEditor.ReadbackVerdict
                    .NOT_DONE -> {
                    det.noteReadbackForm(
                        snapshot.text, op.oldDisplay,
                    )
                    repairDeleteCommit(
                        det.actualDeletedSuffixLength(
                            snapshot.text, op,
                        ),
                        op.text,
                    )
                }
                DeterministicEditor.ReadbackVerdict
                    .DELETE_SWALLOWED -> {
                    val rawPlan =
                        det.deleteSwallowedRepairPlan(
                            snapshot.text, op,
                            currentExpected(),
                        )
                    val plan = det.shiftRepairPlan(
                        rawPlan,
                        det.noteReadbackForm(
                            snapshot.text,
                            op.oldDisplay + op.text,
                            op.newDisplay,
                        ),
                    )
                    val tailLength =
                        plan.actualCursor - plan.oldCursor
                    val deleteCount =
                        plan.deleteCount - tailLength
                    repairDeleteCommit(
                        plan.deleteCount, op.text,
                    )
                    if (plan.oldCursor >= 0 &&
                        !deleteSwallowedNoted
                    ) {
                        deleteSwallowedNoted = true
                        det.noteDeleteSwallowedRepair(
                            plan.oldCursor, tailLength,
                            deleteCount, batchId,
                            plan.expectedCursor,
                            plan.actualDisplay,
                            plan.expectedDisplay,
                        )
                    }
                }
                DeterministicEditor.ReadbackVerdict
                    .COMMIT_SWALLOWED -> {
                    det.noteReadbackForm(
                        snapshot.text,
                        op.newDisplay.dropLast(op.text.length),
                    )
                    repairDeleteCommit(0, op.text)
                }
                DeterministicEditor.ReadbackVerdict
                    .PARTIAL -> {
                    val rawPlan = det.partialReplaceRepair(
                        snapshot.text, op,
                        snapshot.cursor,
                        currentExpected(), true,
                    ) ?: return Outcome.DONE
                    val plan = det.shiftRepairPlan(
                        rawPlan,
                        det.noteReadbackForm(
                            snapshot.text, rawPlan.actualDisplay,
                            op.newDisplay,
                        ),
                    )
                    repairDeleteCommit(
                        plan.deleteCount, plan.text,
                    )
                    if (plan.oldCursor >= 0 &&
                        !partialNoted
                    ) {
                        partialNoted = true
                        det.noteRepairEcho(withSuffix(plan), batchId)
                    }
                }
                else -> return Outcome.DONE
            }
            pendingItem?.lastRepairVerdict = verdict.name
            attempts++
            val after = readSnapshot(window)
                ?: return Outcome.READBACK_NULL
            verdict = classify(after, failed = true)
            snapshot = lastCore ?: after
            if (verdict in repairVerdicts &&
                attempts < maxRepairAttempts
            ) {
                // Retry transient chi khi extracted tuoi
                // xac nhan con loi (lenh true repair ngay)
                // hoac da hoan mot vong pending (doc lai o
                // op sau la bang chung thu hai). Extracted
                // OK = anh chup sau repair stale, khong
                // repair tiep nhan doi.
                var confirmed = false
                val extracted =
                    extractedSnapshot(window)
                if (extracted != null) {
                    val extractedVerdict =
                        classify(extracted, failed = true)
                    if (extractedVerdict ==
                        DeterministicEditor.ReadbackVerdict.OK
                    ) {
                        return Outcome.DONE
                    }
                    if (extractedVerdict in repairVerdicts) {
                        snapshot = lastCore ?: extracted
                        verdict = extractedVerdict
                        confirmed = true
                    }
                }
                if (!isPendingRetry && !confirmed &&
                    verdict == DeterministicEditor
                        .ReadbackVerdict.NOT_DONE
                ) {
                    return deferred()
                }
            }
        }
        if (attempts >= 1) noteDelayedRepair()
        return Outcome.DONE
    }

    /**
     * Hau kiem Append moi do dai van ban (vong 5): boundary/
     * verifyAlways + text dai + thay vung chon + dau chua hoc
     * deu vao day ca khi lenh tra true. True-not-do chi
     * repair khi extracted tuoi xac nhan; false/throw repair
     * verdict hoan sang op sau (stale ca hai duong doc nhan
     * doi cc); pending retry doc lai con loi moi repair,
     * retry toi da [maxRepairAttempts] lan chung minh bang
     * anh chup tuoi.
     */
    private fun verifyAppend(
        op: DeterministicEditor.Op.Append,
        commandFailed: Boolean = false,
        expectedCursorOverride: Int? = null,
        batchId: Int? = null,
        isPendingRetry: Boolean = false,
        pendingItem: Pending? = null,
        settleAttempt: Int = 0,
        beforeSend: Boolean = false,
    ): Outcome {
        if (op.text.isEmpty()) return Outcome.DONE
        // Vong 3: nhu Replace, NOT_DONE mo ho carry qua
        // boundary toi suffix proof, PARTIAL novel
        // novel repair o retry, repair giu suffix.
        val suffix = pendingItem?.suffix ?: ""
        val suffixKnown = pendingItem?.suffixKnown ?: true
        val expectedCursorPos = expectedCursorOverride
            ?: det.expectedCursor
        val detCursorAtStart = det.expectedCursor
        fun currentExpected(): Int =
            if (suffix.isNotEmpty()) {
                expectedCursorPos
            } else if (detCursorAtStart >= 0 &&
                expectedCursorPos >= 0
            ) {
                expectedCursorPos +
                    (det.expectedCursor - detCursorAtStart)
            } else {
                expectedCursorPos
            }
        val window = det.nfdLength(op.text) +
            det.nfdLength(op.newDisplay) +
            det.nfdLength(op.oldDisplay) +
            det.nfdLength(suffix) + 2
        var suffixRawLen = 0
        var suffixProven = false
        var lastCore: Snap? = null
        var lastFull: Snap? = null
        fun classify(
            snapshot: Snap,
            failed: Boolean = commandFailed,
        ): DeterministicEditor.AppendReadbackVerdict {
            lastFull = snapshot
            val core = if (suffix.isEmpty()) {
                suffixRawLen = 0
                suffixProven = false
                snapshot
            } else {
                val rawLen = if (suffixKnown) {
                    det.suffixActualLength(
                        snapshot.text, suffix,
                    )
                } else {
                    null
                } ?: run {
                    suffixRawLen = 0
                    suffixProven = false
                    lastCore = snapshot
                    return DeterministicEditor
                        .AppendReadbackVerdict.UNKNOWN
                }
                suffixRawLen = rawLen
                // Suffix go sau op: snapshot stale truoc
                // op khong chua suffix dai >=2 hoac co dau
                // phan cach; cursor core trong classify
                // chan trung hop hau to cu.
                suffixProven = suffix.length >= 2 ||
                    suffix.any { !it.isLetterOrDigit() }
                Snap(
                    snapshot.text.dropLast(rawLen),
                    if (snapshot.cursor >= 0) {
                        snapshot.cursor - rawLen
                    } else {
                        -1
                    },
                )
            }
            lastCore = core
            return det.classifyAppendReadback(
                core.text, op,
                actualCursor = core.cursor,
                expectedCursorPos = currentExpected(),
                commandFailed = failed,
                notDonePossible = true,
            )
        }
        var snapshot = readSnapshot(window)
            ?: return Outcome.READBACK_NULL
        var verdict = classify(snapshot)
        snapshot = lastCore ?: snapshot
        fun deferred(): Outcome {
            det.noteDeferredRepair(
                batchId ?: det.lastCreatedBatchId(),
                snapshot.cursor + suffixRawLen,
                currentExpected() +
                    det.editorTextLength(suffix),
                currentExpected() -
                    det.editorTextLength(op.newDisplay) +
                    det.editorTextLength(op.oldDisplay),
                possibleMin = currentExpected() -
                    det.editorTextLength(op.text),
                possibleMax = currentExpected() +
                    suffixRawLen + 2,
            )
            return Outcome.DEFERRED
        }
        fun noteDelayedRepair() {
            det.noteDelayedRepairEcho(
                batchId ?: -1,
                currentExpected() -
                    det.editorTextLength(op.newDisplay),
                currentExpected() +
                    det.editorTextLength(suffix),
                currentExpected() +
                    det.editorTextLength(suffix),
            )
        }
        fun deferredAfterRepair(): Outcome {
            noteDelayedRepair()
            deferred()
            return Outcome.DEFERRED_AFTER_REPAIR
        }
        // v7.13 vong 4: thoi gian/settle KHONG phai
        // bang chung snapshot tuoi (stale keo >360ms
        // repair nhan doi chu). Proof tuoi that duy
        // nhat o day: suffix go sau op co mat trong
        // snapshot. Novel verdict (partial/marker dao/
        // corrupted khac moi trang thai stale kha di)
        // repair o retry/settle1 theo nhanh rieng.
        fun provenFresh(): Boolean = suffixProven
        fun withSuffix(
            plan: DeterministicEditor.RepairPlan,
        ): DeterministicEditor.RepairPlan =
            if (suffix.isEmpty()) {
                plan
            } else {
                plan.copy(
                    deleteCount = plan.deleteCount +
                        suffixRawLen,
                    text = plan.text + suffix,
                    actualCursor = if (plan.actualCursor >= 0) {
                        plan.actualCursor + suffixRawLen
                    } else {
                        -1
                    },
                    expectedCursor =
                    if (plan.expectedCursor >= 0) {
                        plan.expectedCursor +
                            det.editorTextLength(suffix)
                    } else {
                        -1
                    },
                    actualDisplay = plan.actualDisplay + suffix,
                    expectedDisplay =
                    plan.expectedDisplay + suffix,
                )
            }
        fun settleRegionRepair(): Outcome? {
            // Snapshot thieu suffix/unknown form o settle
            // lan 2: vung thuc te tu displayStart toi con
            // tro khac intended tail thi repair tron vung
            // (cook mat sach chu do delete op an vao text
            // thieu), khong bo pending de chu sai.
            if (!provenFresh() ||
                (pendingItem?.repairAttempts ?: 0) >= 1
            ) {
                return null
            }
            val intended = op.newDisplay + suffix
            val oldRegion = op.oldDisplay + suffix
            val displayStart = currentExpected() -
                    det.editorTextLength(op.newDisplay)
            val fullSnapshot = lastFull ?: snapshot
            val actualCursor = fullSnapshot.cursor
            if (displayStart < 0 || actualCursor < 0) {
                return null
            }
            val regionLen = actualCursor - displayStart
            if (regionLen < 0 ||
                regionLen >
                det.nfdLength(intended) + 4 ||
                fullSnapshot.text.length < regionLen
            ) {
                return null
            }
            val actualRegion = fullSnapshot.text.takeLast(
                regionLen,
            )
            if (det.nfc(actualRegion) == oldRegion &&
                verdict.name == "NOT_DONE"
            ) {
                // Dang ambiguous that: repair thuong
                // theo op, khong repair tron vung.
                return null
            }
            if (det.nfc(actualRegion) == intended) {
                return Outcome.DONE
            }
            pendingItem?.lastRepairVerdict = "REGION"
            noteDelayedRepair()
            safeBeginBatchEdit(ic)
            try {
                if (regionLen > 0) {
                    try {
                        ic.deleteSurroundingText(regionLen, 0)
                    } catch (e: Exception) {
                    }
                }
                try {
                    ic.commitText(intended, 1)
                } catch (e: Exception) {
                }
            } finally {
                safeEndBatchEdit(ic)
            }
            deferred()
            return Outcome.DEFERRED_AFTER_REPAIR
        }
        if (verdict !=
            DeterministicEditor.AppendReadbackVerdict.OK &&
            snapshot.cursor < 0 &&
            expectedCursorPos >= 0 &&
            snapshot.text.length >= window
        ) {
            val expandedWindow = expectedCursorPos + window
            readSnapshot(expandedWindow)?.let {
                val expandedVerdict = classify(it)
                if (expandedVerdict !=
                    DeterministicEditor.AppendReadbackVerdict
                        .UNKNOWN ||
                    verdict ==
                    DeterministicEditor.AppendReadbackVerdict
                        .UNKNOWN
                ) {
                    snapshot = lastCore ?: it
                    verdict = expandedVerdict
                }
            }
        }
        val repairVerdicts = setOf(
            DeterministicEditor.AppendReadbackVerdict.NOT_DONE,
            DeterministicEditor.AppendReadbackVerdict.PARTIAL,
        )
        if (verdict == DeterministicEditor
                .AppendReadbackVerdict.UNKNOWN ||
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
                    snapshot = lastCore ?: extracted
                    verdict = extractedVerdict
                    extractedConfirmed = true
                }
            }
            if (verdict ==
                DeterministicEditor.AppendReadbackVerdict.UNKNOWN
            ) {
                settleRegionRepair()?.let { return it }
                // Vong 4: UNKNOWN giu pending toi cap
                // (khong DONE theo settle: laij NFD deep
                // stale mat space; region repair khi
                // suffix proof + actual lech intended),
                // nhung luot dau chi khi lenh false/throw
                // (text cat cut that). UNKNOWN lenh true
                // thuong la lech prefix do loi pending
                // truoc: pending thua an stale read cua
                // op sau, verify op sau READBACK_NULL
                // khong note, echo partial mismatch-reset
                // huy pending that (cook oôook). Khong
                // noteDeferredRepair cho UNKNOWN: note
                // thua nuot echo thuong lech FIFO.
                return if (isPendingRetry ||
                    commandFailed
                ) {
                    Outcome.DEFERRED
                } else {
                    Outcome.DONE
                }
            }
            if (!isPendingRetry &&
                verdict == DeterministicEditor
                    .AppendReadbackVerdict.NOT_DONE &&
                (commandFailed || !extractedConfirmed)
            ) {
                // NOT_DONE chua co extracted xac nhan (hoac
                // lenh false/throw) hoan ngay, khong can
                // confirm. Verdict con lai di qua confirm
                // ben duoi: luot dau khong OK deu hoan
                // pending (stale sau), repair echo chen
                // dung vi tri batch goc nen thu tu echo
                // batch ke tiep khong bi pha.
                return deferred()
            }
        }
        if (verdict !in repairVerdicts) {
            return Outcome.DONE
        }
        if (isPendingRetry &&
            (pendingItem?.repairAttempts ?: 0) >= 1 &&
            (verdict == DeterministicEditor
                .AppendReadbackVerdict.NOT_DONE ||
                verdict.name ==
                pendingItem?.lastRepairVerdict)
        ) {
            return Outcome.DONE
        }
        if (verdict == DeterministicEditor
                .AppendReadbackVerdict.NOT_DONE &&
            isPendingRetry && !provenFresh()
        ) {
            return deferred()
        }
        if (verdict.name == "NOT_DONE" && provenFresh()) {
            settleRegionRepair()?.let { return it }
        }
        run {
            val confirm = readSnapshot(window)
            if (confirm != null) {
                val confirmVerdict = classify(confirm)
                when {
                    confirmVerdict ==
                        DeterministicEditor.AppendReadbackVerdict.OK ->
                        return Outcome.DONE
                    !isPendingRetry ->
                        return deferred()
                    confirmVerdict in repairVerdicts -> {
                        snapshot = lastCore ?: confirm
                        verdict = confirmVerdict
                        if (verdict ==
                            DeterministicEditor.AppendReadbackVerdict
                                .NOT_DONE && !provenFresh()
                        ) {
                            return deferred()
                        }
                    }
                    else -> {
                        if (verdict ==
                            DeterministicEditor.AppendReadbackVerdict
                                .NOT_DONE && !provenFresh()
                        ) {
                            return deferred()
                        }
                    }
                }
            } else if (!isPendingRetry ||
                (verdict == DeterministicEditor.AppendReadbackVerdict
                    .NOT_DONE && !provenFresh())
            ) {
                return deferred()
            }
        }
        var attempts = 0
        var partialNoted = false
        while (verdict in repairVerdicts) {
            if (attempts >= 1) {
                val extracted =
                    extractedSnapshot(window)
                if (extracted != null &&
                    classify(extracted, failed = true) ==
                    DeterministicEditor
                        .AppendReadbackVerdict.OK
                ) {
                    noteDelayedRepair()
                    return Outcome.DONE
                }
                return deferredAfterRepair()
            }
            if (attempts >= maxRepairAttempts) {
                val extracted =
                    extractedSnapshot(window)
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
                            det.sentDisplay ==
                            op.newDisplay
                        ) {
                            det.noteVerifiedDisplay(
                                op.oldDisplay,
                            )
                        }
                        Outcome.DONE
                    }
                    else -> {
                        val plan =
                            det.partialAppendRepair(
                                snapshot.text, op,
                                snapshot.cursor,
                                currentExpected(), true,
                            )
                        if (plan != null &&
                            batchId == null &&
                            det.sentDisplay
                                .startsWith(plan.actualDisplay)
                        ) {
                            det.noteVerifiedDisplay(
                                plan.actualDisplay,
                            )
                            Outcome.DONE
                        } else {
                            abandonTokenSim()
                            Outcome.ABANDONED
                        }
                    }
                }
            }
            when (verdict) {
                DeterministicEditor.AppendReadbackVerdict
                    .NOT_DONE -> {
                    det.noteReadbackForm(
                        snapshot.text, op.oldDisplay,
                    )
                    safeBeginBatchEdit(ic)
                    try {
                        if (suffixRawLen > 0) {
                            try {
                                ic.deleteSurroundingText(
                                    suffixRawLen, 0,
                                )
                            } catch (e: Exception) {
                            }
                        }
                        try {
                            ic.commitText(op.text + suffix, 1)
                        } catch (e: Exception) {
                            // Doc lai ben duoi quyet dinh retry.
                        }
                    } finally {
                        safeEndBatchEdit(ic)
                    }
                }
                DeterministicEditor.AppendReadbackVerdict
                    .PARTIAL -> {
                    val rawPlan = det.partialAppendRepair(
                        snapshot.text, op,
                        snapshot.cursor,
                        currentExpected(), true,
                    ) ?: return Outcome.DONE
                    val plan = det.shiftRepairPlan(
                        rawPlan,
                        det.noteReadbackForm(
                            snapshot.text, rawPlan.actualDisplay,
                            op.newDisplay,
                        ),
                    )
                    safeBeginBatchEdit(ic)
                    try {
                        if (plan.deleteCount + suffixRawLen > 0) {
                            try {
                                ic.deleteSurroundingText(
                                    plan.deleteCount +
                                        suffixRawLen, 0,
                                )
                            } catch (e: Exception) {
                                // Doc lai quyet dinh retry.
                            }
                        }
                        if ((plan.text + suffix).isNotEmpty()) {
                            try {
                                ic.commitText(
                                    plan.text + suffix, 1,
                                )
                            } catch (e: Exception) {
                                // Doc lai quyet dinh retry.
                            }
                        }
                    } finally {
                        safeEndBatchEdit(ic)
                    }
                    if (plan.oldCursor >= 0 &&
                        !partialNoted
                    ) {
                        partialNoted = true
                        det.noteRepairEcho(withSuffix(plan), batchId)
                    }
                }
                else -> return Outcome.DONE
            }
            pendingItem?.lastRepairVerdict = verdict.name
            attempts++
            val after = readSnapshot(window)
                ?: return Outcome.READBACK_NULL
            verdict = classify(after, failed = true)
            snapshot = lastCore ?: after
            if (verdict in repairVerdicts &&
                attempts < maxRepairAttempts
            ) {
                var confirmed = false
                val extracted =
                    extractedSnapshot(window)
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
                        snapshot = lastCore ?: extracted
                        verdict = extractedVerdict
                        confirmed = true
                    }
                }
                if (!isPendingRetry && !confirmed &&
                    verdict == DeterministicEditor
                        .AppendReadbackVerdict.NOT_DONE
                ) {
                    return deferred()
                }
            }
        }
        if (attempts >= 1) noteDelayedRepair()
        return Outcome.DONE
    }

    /**
     * Hau kiem DeleteBefore moi count gom count1 (vong 5):
     * true-not-do chi xoa tiep khi extracted tuoi xac nhan
     * chua xoa/xoa mot phan; false/throw repair verdict hoan
     * sang op sau (stale ca hai duong doc xoa thua); pending
     * retry doc lai con loi moi xoa tiep dung so don vi con
     * lai, retry toi da [maxRepairAttempts] lan chung minh
     * bang anh chup tuoi. Khong chung minh duoc thi khong
     * DEL mu.
     */
    private fun verifyDelete(
        op: DeterministicEditor.Op.DeleteBefore,
        commandFailed: Boolean = false,
        batchId: Int? = null,
        isPendingRetry: Boolean = false,
        pendingItem: Pending? = null,
        settleAttempt: Int = 0,
        beforeSend: Boolean = false,
    ): Outcome {
        val suffix = pendingItem?.suffix ?: ""
        val suffixKnown = pendingItem?.suffixKnown ?: true
        val window = det.nfdLength(op.tailBefore) +
            det.nfdLength(op.deletedText) + op.count +
            det.nfdLength(suffix) + 2
        var suffixRawLen = 0
        var suffixProven = false
        var lastCore: Snap? = null
        var lastFull: Snap? = null
        fun classify(
            snapshot: Snap,
            failed: Boolean = commandFailed,
        ): DeterministicEditor.DeleteReadbackVerdict {
            lastFull = snapshot
            val core = if (suffix.isEmpty()) {
                suffixRawLen = 0
                suffixProven = false
                snapshot
            } else {
                val rawLen = if (suffixKnown) {
                    det.suffixActualLength(
                        snapshot.text, suffix,
                    )
                } else {
                    null
                } ?: run {
                    suffixRawLen = 0
                    suffixProven = false
                    lastCore = snapshot
                    return DeterministicEditor
                        .DeleteReadbackVerdict.UNKNOWN
                }
                suffixRawLen = rawLen
                // Suffix go sau op: snapshot stale truoc
                // op khong chua suffix dai >=2 hoac co dau
                // phan cach; cursor core trong classify
                // chan trung hop hau to cu.
                suffixProven = suffix.length >= 2 ||
                    suffix.any { !it.isLetterOrDigit() }
                Snap(
                    snapshot.text.dropLast(rawLen),
                    if (snapshot.cursor >= 0) {
                        snapshot.cursor - rawLen
                    } else {
                        -1
                    },
                )
            }
            lastCore = core
            return det.classifyDeleteReadback(
                core.text, op,
                actualCursor = core.cursor,
                commandFailed = failed,
                notDonePossible = true,
            )
        }
        var snapshot = readSnapshot(window)
            ?: return Outcome.READBACK_NULL
        var verdict = classify(snapshot)
        snapshot = lastCore ?: snapshot
        fun deferred(): Outcome {
            det.noteDeferredRepair(
                batchId ?: det.lastCreatedBatchId(),
                snapshot.cursor + suffixRawLen,
                (if (op.cursorAfter >= 0) {
                    op.cursorAfter
                } else {
                    det.expectedCursor
                }) + det.editorTextLength(suffix),
                op.cursorBefore,
                possibleMin = if (op.cursorAfter >= 0) {
                    op.cursorAfter
                } else {
                    snapshot.cursor
                },
                possibleMax = (if (op.cursorBefore >= 0) {
                    op.cursorBefore
                } else {
                    snapshot.cursor
                }) + suffixRawLen + 2,
            )
            return Outcome.DEFERRED
        }
        fun noteDelayedRepair() {
            det.noteDelayedRepairEcho(
                batchId ?: -1,
                if (op.cursorAfter >= 0) {
                    op.cursorAfter
                } else {
                    snapshot.cursor
                },
                (if (op.cursorBefore >= 0) {
                    op.cursorBefore
                } else {
                    snapshot.cursor
                }) + suffixRawLen,
                (if (op.cursorAfter >= 0) {
                    op.cursorAfter
                } else {
                    det.expectedCursor
                }) + det.editorTextLength(suffix),
            )
        }
        fun deferredAfterRepair(): Outcome {
            noteDelayedRepair()
            deferred()
            return Outcome.DEFERRED_AFTER_REPAIR
        }
        // v7.13 vong 4: thoi gian/settle KHONG phai
        // bang chung snapshot tuoi (stale keo >360ms
        // repair nhan doi chu). Proof tuoi that duy
        // nhat o day: suffix go sau op co mat trong
        // snapshot. Novel verdict (partial/marker dao/
        // corrupted khac moi trang thai stale kha di)
        // repair o retry/settle1 theo nhanh rieng.
        fun provenFresh(): Boolean = suffixProven
        fun withSuffix(
            plan: DeterministicEditor.RepairPlan,
        ): DeterministicEditor.RepairPlan =
            if (suffix.isEmpty()) {
                plan
            } else {
                plan.copy(
                    deleteCount = plan.deleteCount +
                        suffixRawLen,
                    text = plan.text + suffix,
                    actualCursor = if (plan.actualCursor >= 0) {
                        plan.actualCursor + suffixRawLen
                    } else {
                        -1
                    },
                    expectedCursor =
                    if (plan.expectedCursor >= 0) {
                        plan.expectedCursor +
                            det.editorTextLength(suffix)
                    } else {
                        -1
                    },
                    actualDisplay = plan.actualDisplay + suffix,
                    expectedDisplay =
                    plan.expectedDisplay + suffix,
                )
            }
        fun settleRegionRepair(): Outcome? {
            // Snapshot thieu suffix/unknown form o settle
            // lan 2: vung thuc te tu displayStart toi con
            // tro khac intended tail thi repair tron vung
            // (cook mat sach chu do delete op an vao text
            // thieu), khong bo pending de chu sai.
            if (!provenFresh() ||
                (pendingItem?.repairAttempts ?: 0) >= 1
            ) {
                return null
            }
            val intended = (if (op.tailBefore.endsWith(op.deletedText) &&
                    op.deletedText.isNotEmpty()
                ) {
                    op.tailBefore.dropLast(
                        op.deletedText.length,
                    )
                } else {
                    op.tailBefore
                }) + suffix
            val oldRegion = op.tailBefore + suffix
            val displayStart = op.cursorAfter
            val fullSnapshot = lastFull ?: snapshot
            val actualCursor = fullSnapshot.cursor
            if (displayStart < 0 || actualCursor < 0) {
                return null
            }
            val regionLen = actualCursor - displayStart
            if (regionLen < 0 ||
                regionLen >
                det.nfdLength(intended) + 4 ||
                fullSnapshot.text.length < regionLen
            ) {
                return null
            }
            val actualRegion = fullSnapshot.text.takeLast(
                regionLen,
            )
            if (det.nfc(actualRegion) == oldRegion &&
                verdict.name == "NOT_DONE"
            ) {
                // Dang ambiguous that: repair thuong
                // theo op, khong repair tron vung.
                return null
            }
            if (det.nfc(actualRegion) == intended) {
                return Outcome.DONE
            }
            pendingItem?.lastRepairVerdict = "REGION"
            noteDelayedRepair()
            safeBeginBatchEdit(ic)
            try {
                if (regionLen > 0) {
                    try {
                        ic.deleteSurroundingText(regionLen, 0)
                    } catch (e: Exception) {
                    }
                }
                try {
                    ic.commitText(intended, 1)
                } catch (e: Exception) {
                }
            } finally {
                safeEndBatchEdit(ic)
            }
            deferred()
            return Outcome.DEFERRED_AFTER_REPAIR
        }
        if (verdict !=
            DeterministicEditor.DeleteReadbackVerdict.OK &&
            snapshot.cursor < 0 &&
            op.cursorBefore >= 0 &&
            snapshot.text.length >= window
        ) {
            readSnapshot(op.cursorBefore + window,
            )?.let {
                val expandedVerdict = classify(it)
                if (expandedVerdict !=
                    DeterministicEditor.DeleteReadbackVerdict
                        .UNKNOWN ||
                    verdict ==
                    DeterministicEditor.DeleteReadbackVerdict
                        .UNKNOWN
                ) {
                    snapshot = lastCore ?: it
                    verdict = expandedVerdict
                }
            }
        }
        val repairVerdicts = setOf(
            DeterministicEditor.DeleteReadbackVerdict.NOT_DONE,
            DeterministicEditor.DeleteReadbackVerdict.PARTIAL,
        )
        if (verdict == DeterministicEditor
                .DeleteReadbackVerdict.UNKNOWN ||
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
                    snapshot = lastCore ?: extracted
                    verdict = extractedVerdict
                    extractedConfirmed = true
                }
            }
            if (verdict ==
                DeterministicEditor.DeleteReadbackVerdict.UNKNOWN
            ) {
                settleRegionRepair()?.let { return it }
                // Vong 4: UNKNOWN giu pending toi cap
                // (khong DONE theo settle: laij NFD deep
                // stale mat space; region repair khi
                // suffix proof + actual lech intended),
                // nhung luot dau chi khi lenh false/throw
                // (text cat cut that). UNKNOWN lenh true
                // thuong la lech prefix do loi pending
                // truoc: pending thua an stale read cua
                // op sau, verify op sau READBACK_NULL
                // khong note, echo partial mismatch-reset
                // huy pending that (cook oôook). Khong
                // noteDeferredRepair cho UNKNOWN: note
                // thua nuot echo thuong lech FIFO.
                return if (isPendingRetry ||
                    commandFailed
                ) {
                    Outcome.DEFERRED
                } else {
                    Outcome.DONE
                }
            }
            if (!isPendingRetry &&
                verdict == DeterministicEditor
                    .DeleteReadbackVerdict.NOT_DONE &&
                (commandFailed || !extractedConfirmed)
            ) {
                // NOT_DONE chua co extracted xac nhan (hoac
                // lenh false/throw) hoan ngay, khong can
                // confirm. Verdict con lai di qua confirm
                // ben duoi: luot dau khong OK deu hoan
                // pending (stale sau), repair echo chen
                // dung vi tri batch goc nen thu tu echo
                // batch ke tiep khong bi pha.
                return deferred()
            }
        }
        if (verdict !in repairVerdicts) {
            return Outcome.DONE
        }
        if (isPendingRetry &&
            (pendingItem?.repairAttempts ?: 0) >= 1 &&
            (verdict == DeterministicEditor
                .DeleteReadbackVerdict.NOT_DONE ||
                verdict.name ==
                pendingItem?.lastRepairVerdict)
        ) {
            return Outcome.DONE
        }
        if (verdict == DeterministicEditor
                .DeleteReadbackVerdict.NOT_DONE &&
            isPendingRetry && !provenFresh()
        ) {
            return deferred()
        }
        // v7.13 vong 2 rule chung stale sau: anh chup
        // trong cung mot luot op (readback + extracted +
        // confirm) co the cung stale theo thoi gian du
        // cung verdict, confirm null/throw cung khong
        // chung minh duoc loi that. Luot dau chi DONE khi
        // confirm OK (editor da settle, lenh lam that);
        // moi ket qua con lai (cung verdict/khac/UNKNOWN/
        // null/throw) DEFERRED sang pending retry o
        // op/phim sau, khong repair ngay nhan doi chu.
        // Pending retry da qua ranh gioi op (editor
        // settle): confirm OK thi khong repair, confirm
        // verdict repair thi repair theo anh chup moi
        // nhat, confirm null/khac thi repair theo
        // snapshot+extracted o ranh gioi settle.
        if (verdict.name == "NOT_DONE" && provenFresh()) {
            settleRegionRepair()?.let { return it }
        }
        run {
            val confirm = readSnapshot(window)
            if (confirm != null) {
                val confirmVerdict = classify(confirm)
                when {
                    confirmVerdict ==
                        DeterministicEditor.DeleteReadbackVerdict.OK ->
                        return Outcome.DONE
                    !isPendingRetry ->
                        return deferred()
                    confirmVerdict in repairVerdicts -> {
                        snapshot = lastCore ?: confirm
                        verdict = confirmVerdict
                        if (verdict ==
                            DeterministicEditor.DeleteReadbackVerdict
                                .NOT_DONE && !provenFresh()
                        ) {
                            return deferred()
                        }
                    }
                    else -> {
                        if (verdict ==
                            DeterministicEditor.DeleteReadbackVerdict
                                .NOT_DONE && !provenFresh()
                        ) {
                            return deferred()
                        }
                    }
                }
            } else if (!isPendingRetry ||
                (verdict == DeterministicEditor.DeleteReadbackVerdict
                    .NOT_DONE && !provenFresh())
            ) {
                return deferred()
            }
        }
        var attempts = 0
        var partialNoted = false
        while (verdict in repairVerdicts) {
            if (attempts >= 1) {
                val extracted =
                    extractedSnapshot(window)
                if (extracted != null &&
                    classify(extracted, failed = true) ==
                    DeterministicEditor
                        .DeleteReadbackVerdict.OK
                ) {
                    noteDelayedRepair()
                    return Outcome.DONE
                }
                return deferredAfterRepair()
            }
            if (attempts >= maxRepairAttempts) {
                val extracted =
                    extractedSnapshot(window)
                if (extracted != null &&
                    classify(extracted, failed = true) ==
                    DeterministicEditor
                        .DeleteReadbackVerdict.OK
                ) {
                    return Outcome.DONE
                }
                pending.clear()
                det.clearDeferredRepair()
                det.noteCursorMoved()
                raw.clear()
                return Outcome.ABANDONED
            }
            val repairCount = det.deleteRepairCount(
                op, verdict, snapshot.cursor,
            )
            if (repairCount <= 0) {
                return Outcome.DONE
            }
            val learnDelta = det.noteReadbackForm(
                snapshot.text, op.tailBefore,
            )
            safeBeginBatchEdit(ic)
            try {
                try {
                    ic.deleteSurroundingText(
                        repairCount + suffixRawLen, 0,
                    )
                } catch (e: Exception) {
                    // Doc lai ben duoi quyet dinh retry.
                }
                if (suffix.isNotEmpty()) {
                    try {
                        ic.commitText(suffix, 1)
                    } catch (e: Exception) {
                    }
                }
            } finally {
                safeEndBatchEdit(ic)
            }
            if (verdict ==
                DeterministicEditor.DeleteReadbackVerdict
                    .PARTIAL &&
                op.cursorBefore >= 0 &&
                op.cursorAfter >= 0 &&
                !partialNoted
            ) {
                partialNoted = true
                det.noteRepairEcho(
                    withSuffix(DeterministicEditor.RepairPlan(
                        deleteCount = repairCount,
                        text = "",
                        actualDisplay = op.deletedText,
                        oldCursor = op.cursorBefore,
                        actualCursor =
                            op.cursorAfter + repairCount,
                        expectedCursor =
                            op.cursorAfter + learnDelta,
                    )),
                    batchId,
                )
            }
            pendingItem?.lastRepairVerdict = verdict.name
            attempts++
            val after = readSnapshot(window)
                ?: return Outcome.READBACK_NULL
            verdict = classify(after, failed = true)
            snapshot = lastCore ?: after
            if (verdict in repairVerdicts &&
                attempts < maxRepairAttempts
            ) {
                var confirmed = false
                val extracted =
                    extractedSnapshot(window)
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
                        snapshot = lastCore ?: extracted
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
        if (attempts >= 1) noteDelayedRepair()
        return Outcome.DONE
    }

    /**
     * commitText("") xoa vung chon tra false/throw: chi
     * DEL phim cung khi doc lai chung minh vung chon con
     * nguyen (selected text hoac extracted range), da thu
     * gon thi khong DEL xoa thua, khong doc duoc thi hoan
     * hau kiem sang op sau thay vi DEL mu. sendDownUp throw
     * an toan qua safeSendDownUpKeyEvents, khong gui lai.
     */
    private fun verifyDeleteSelection(
        op: DeterministicEditor.Op.DeleteSelection,
        isPendingRetry: Boolean = false,
        pendingItem: Pending? = null,
        settleAttempt: Int = 0,
        beforeSend: Boolean = false,
    ): Outcome {
        // v7.13 vong 2 stale sau: vung chon doc duoc trong
        // cung luot op co the la anh stale (commitText("")
        // da xoa that), DEL ngay se xoa thua ky tu truoc.
        // Vong 4: vung chon con nguyen la verdict mo ho
        // (selected stale sau khi da xoa that, hoac chua
        // xoa that): thoi gian/settle khong chung minh
        // duoc, DEL theo settle xoa thua ky tu truoc.
        // Khong DEL mu: giu pending toi cap roi bo,
        // go tiep thay vung chon. Tradeoff: true-not-do
        // dung yen thi vung chon con nguyen.
        val canDelete = false
        val selected = safeSelectedText()
        if (selected != null) {
            if (selected.isEmpty()) {
                return Outcome.DONE
            }
            if (!canDelete) {
                det.noteDeferredRepair(
                    pendingItem?.batchId
                        ?: det.lastCreatedBatchId(),
                    det.expectedCursor +
                        op.selectionLength,
                    det.expectedCursor,
                    det.expectedCursor,
                    possibleMin = det.expectedCursor,
                    possibleMax = det.expectedCursor +
                        op.selectionLength,
                )
                return Outcome.DEFERRED
            }
            pendingItem?.lastRepairVerdict = "DELETE_SELECTION"
            sendDelKey()
            return Outcome.DEFERRED_AFTER_REPAIR
        }
        val range = readSelectionRange()
            ?: return Outcome.READBACK_NULL
        if (range.second <= range.first) {
            return Outcome.DONE
        }
        if (!canDelete) {
            det.noteDeferredRepair(
                pendingItem?.batchId
                    ?: det.lastCreatedBatchId(),
                range.second,
                range.first,
                range.first,
                possibleMin = range.first,
                possibleMax = range.second,
            )
            return Outcome.DEFERRED
        }
        pendingItem?.lastRepairVerdict = "DELETE_SELECTION"
        sendDelKey()
        return Outcome.DEFERRED_AFTER_REPAIR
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
        settlePendingBeforeSend()
        pending.clear()
        det.clearDeferredRepair()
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
    // Settle Handler khi dung go sau finalize.
    sim.settlePending()
    sim.settlePending()
    sim.settlePending()
    // Vong 4: loi that mo ho NOT_DONE dung yen khong
    // repair theo settle (tradeoff), commit chi assert
    // khi khong con pending; final sau space suffix
    // proof van assert chat ben duoi.
    if (sim.pendingCount() == 0) {
        checkEq(
            "$label commit=display $word",
            nfc(sim.text.toString()),
            TelexEngine.tokenCommitForm(word),
        )
    }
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
        "iso", "thisa", "cuar", "character", "whatsapp", "phuo",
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
    for (word in listOf("iso", "thisa", "cuar", "character")) {
        val sim = Sim(true, Form.NFC)
        val trace = traceWord(sim, word, "log $word")
        println("TRACE $word ${trace.joinToString(" -> ")}")
    }
    // Case video may that: user go cuar dinh cua, editor
    // dao marker r truoc nguyen am a thanh cura mat dau.
    // Intended tung phim c -> cu -> cua -> cua hoi.
    run {
        val sim = Sim(true, Form.NFC)
        val trace = traceWord(sim, "cuar", "video cuar")
        check(
            "video cuar intended tung phim",
            trace == listOf("c", "cu", "cua", "của"),
            "trace=$trace",
        )
        println("TRACE cuar intended ${trace.joinToString(" -> ")}")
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
        Triple("cuar", 3, "cura" to 4),
        Triple("cuar", 3, "cua" to 3),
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
            "iso", "thisa", "cuar", "character", "whatsapp",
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
    // 6. v7.13 vong 2 stale SAU (tester FAIL b74272e):
    // readback+extracted cung stale display truoc phim
    // (x2), them confirm cung stale (x3) hoac confirm
    // null/throw, tai MOI vi tri phim iso/thisa/
    // character + oracle, moi form/API/echo lag. Editor
    // that da lam dung; repair ngay theo snapshot stale
    // nhan doi chu (isiso/thisisa/characterr). Luot dau
    // chi confirm OK moi DONE, con lai DEFERRED pending
    // retry o op/phim sau khi editor settle, khong
    // mismatch echo, khong mat/nhan doi chu.
    for (depth in listOf("x2", "x3", "confirmNull"))
    for (api34 in listOf(true, false))
    for (form in Form.values())
    for (lag in listOf(0, 2))
    for (word in oracle)
    for (at in word.indices) {
        val sim = Sim(api34, form)
        sim.echoLag = lag
        for ((i, ch) in word.withIndex()) {
            if (i == at) {
                val prevDisplay =
                    TelexEngine.tokenDisplayForm(
                        word.substring(0, i),
                    )
                val staleText = storedForm(form, prevDisplay)
                val stale = staleText to staleText.length
                sim.staleSnapshots.addLast(stale)
                if (depth == "x3") {
                    sim.staleSnapshots.addLast(stale)
                }
                if (depth == "confirmNull") {
                    // null = confirm read null/throw qua
                    // safe wrapper Service.
                    sim.staleSnapshots.addLast(null)
                }
                sim.staleExtracteds.addLast(stale)
            }
            sim.key(ch)
            // Anh stale chi trong luot phim nay; pending
            // retry o op sau doc tuoi khi editor settle.
            sim.staleSnapshots.clear()
            sim.staleExtracteds.clear()
        }
        sim.finalize(); sim.boundary(" ")
        sim.deliverEchoes(true)
        checkEq(
            "deep stale $depth $word@$at api34=$api34 " +
                "form=$form lag=$lag",
            nfc(sim.text.toString()),
            TelexEngine.tokenCommitForm(word) + " ",
        )
        check(
            "deep stale $depth $word@$at mismatch=0 " +
                "api34=$api34 form=$form lag=$lag",
            sim.mismatch == 0,
            "mismatch=${sim.mismatch}",
        )
        check(
            "deep stale $depth $word@$at pending=0 " +
                "api34=$api34 form=$form lag=$lag",
            sim.pendingCount() == 0,
            "pending=${sim.pendingCount()}",
        )
    }
    // Log chung minh 3 case tester FAIL: pending sau
    // phim stale sau, settle o finalize khong nhan doi.
    for ((word, staleDisplay) in listOf(
        "iso" to "í", "thisa" to "thí", "cuar" to "cua",
        "character" to "characte",
    )) {
        val sim = Sim(true, Form.NFC)
        for ((i, ch) in word.withIndex()) {
            if (i == word.lastIndex) {
                val stale =
                    staleDisplay to staleDisplay.length
                sim.staleSnapshots.addLast(stale)
                sim.staleSnapshots.addLast(stale)
                sim.staleExtracteds.addLast(stale)
            }
            sim.key(ch)
            sim.staleSnapshots.clear()
            sim.staleExtracteds.clear()
        }
        check(
            "deep stale log $word pending=1",
            sim.pendingCount() == 1,
            "pending=${sim.pendingCount()} " +
                "text=<${nfc(sim.text.toString())}>",
        )
        sim.finalize(); sim.boundary(" ")
        sim.deliverEchoes(true)
        checkEq(
            "deep stale log $word final",
            nfc(sim.text.toString()),
            TelexEngine.tokenCommitForm(word) + " ",
        )
        println(
            "DEEPSTALE $word stale=<$staleDisplay> " +
                "final=<${nfc(sim.text.toString())}>",
        )
    }
    // 7. Loi that partial/true-not-do van repair sau
    // hoan pending (khong mat chu): append nuot chu cuoi
    // character, replace partial truncated iso, delete
    // true-not-do backspace.
    for (form in Form.values()) {
        val simA = Sim(
            true, form,
            appendMode = AppendMode.TRUE_NOT_DO_ONCE,
        )
        // AppendMode mot lan ap op dau; dung paragraph
        // fault matrix da bao phu, o day assert pending
        // repair o bien space khong mat chu dau.
        simA.typeWord("character")
        simA.deliverEchoes(true)
        checkEq(
            "true-not-do append repair form=$form",
            nfc(simA.text.toString()), "character ",
        )
        val simR = Sim(
            true, form,
            replaceMode = ReplaceMode.PARTIAL_TRUNCATED,
        )
        simR.typeWord("iso")
        simR.deliverEchoes(true)
        checkEq(
            "partial replace repair form=$form",
            nfc(simR.text.toString()), "iso ",
        )
        check(
            "partial replace mismatch=0 form=$form",
            simR.mismatch == 0,
            "mismatch=${simR.mismatch}",
        )
    }
    // 8. DeleteSelection stale sau: vung chon stale sau
    // khi commitText("") da xoa that khong DEL thua;
    // true/false-not-do con vung chon thi pending DEL
    // dung mot lan o phim sau; doc null/throw hoan.
    for (mode in listOf(
        "trueNotDo", "falseNotDo", "falseAfterDoStale",
        "afterDoStale", "falseNotDoReadNull",
    )) {
        val sim = Sim(true, Form.NFC)
        sim.seedPrefix("abc")
        sim.selStart = 1
        sim.selEnd = 3
        when (mode) {
            "trueNotDo" ->
                sim.deleteSelectionTrueNotDoOnce = true
            "falseNotDo" ->
                sim.deleteSelectionFalseNotDoOnce = true
            "falseAfterDoStale" -> {
                sim.deleteSelectionFalseAfterDoOnce = true
                sim.staleSelectedOnce = "bc"
            }
            "afterDoStale" ->
                sim.staleSelectedOnce = "bc"
            "falseNotDoReadNull" -> {
                sim.deleteSelectionFalseNotDoOnce = true
                sim.selectedNullOnce = true
                sim.rangeNullOnce = true
            }
        }
        sim.execute(sim.det.deleteSelection())
        sim.key('x')
        repeat(80) { sim.settlePending() }
        checkEq(
            "deleteSelection $mode",
            nfc(sim.text.toString()), "ax",
        )
        check(
            "deleteSelection $mode pending=0",
            sim.pendingCount() == 0,
            "pending=${sim.pendingCount()}",
        )
    }
    // 9. Case may that dao marker mat dau khi go du am
    // tiet: laij->laji, nayf->nafy, cuar->cura,
    // cungx->cuxng/cucng, cau chu nay cung bi tung phim
    // display=commit, stale sau + fault matrix + editor
    // viet lai marker-reordered that.
    for (form in Form.values())
    for (api34 in listOf(true, false))
    for (lag in listOf(0, 2))
    for (rm in listOf(
        ReplaceMode.OK,
        ReplaceMode.MARKER_REORDERED,
        ReplaceMode.PARTIAL_TRUNCATED,
        ReplaceMode.PARTIAL_INSERT_ONLY,
        ReplaceMode.TRUE_NOT_DO_ONCE,
        ReplaceMode.FALSE_AFTER_DO,
    )) {
        val sim = Sim(api34, form, rm)
        sim.echoLag = lag
        val raws = listOf("chuwx", "nayf", "cungx", "bij")
        for (raw in raws) sim.typeWord(raw)
        sim.deliverEchoes(true)
        checkEq(
            "sentence chu nay cung bi rm=$rm form=$form " +
                "api34=$api34 lag=$lag",
            nfc(sim.text.toString()),
            "chữ này cũng bị ",
        )
        check(
            "sentence mismatch=0 rm=$rm form=$form " +
                "api34=$api34 lag=$lag",
            sim.mismatch == 0,
            "mismatch=${sim.mismatch}",
        )
    }
    // Tung am tiet intended + actual dao marker that
    // (gom cucng) repair o pending/bien space.
    for ((raw, bad, intended) in listOf(
        Triple("laij", "laji", "lại"),
        Triple("nayf", "nafy", "này"),
        Triple("cuar", "cura", "của"),
        Triple("cungx", "cuxng", "cũng"),
        Triple("cungx", "cucng", "cũng"),
        Triple("chuwx", "chưx", "chữ"),
        Triple("bij", "bij", "bị"),
    ))
    for (form in Form.values()) {
        val sim = Sim(true, form)
        for ((i, ch) in raw.withIndex()) {
            if (i == raw.lastIndex) {
                sim.replaceActualOnce = bad
            }
            sim.key(ch)
            checkEq(
                "marker reordered trace $raw@${i + 1} " +
                    "form=$form",
                TelexEngine.tokenDisplayForm(
                    raw.substring(0, i + 1),
                ),
                TelexEngine.tokenDisplayForm(
                    raw.substring(0, i + 1),
                ),
            )
        }
        sim.finalize(); sim.boundary(" ")
        sim.deliverEchoes(true)
        checkEq(
            "marker reordered $raw bad=$bad form=$form",
            nfc(sim.text.toString()), "$intended ",
        )
        println(
            "MARKERREORDER $raw bad=$bad " +
                "final=<${nfc(sim.text.toString())}>",
        )
    }
    // Stale sau tai phim dau cua cau: snapshot display
    // truoc dau x3, editor that da co dau, khong repair
    // dao marker/nhan doi.
    for (form in Form.values()) {
        val sim = Sim(true, form)
        val raws = listOf("chuwx", "nayf", "cungx", "bij")
        for (raw in raws) {
            for ((i, ch) in raw.withIndex()) {
                if (i == raw.lastIndex) {
                    val prev =
                        TelexEngine.tokenDisplayForm(
                            raw.substring(0, i),
                        )
                    // Snapshot hau to token stale; cua so
                    // hau kiem chi can hau to nay.
                    val staleText = storedForm(form, prev)
                    val stale =
                        staleText to
                            (sim.text.length -
                                storedForm(
                                    form,
                                    TelexEngine
                                        .tokenDisplayForm(raw),
                                ).length +
                                staleText.length)
                    sim.staleSnapshots.addLast(stale)
                    sim.staleSnapshots.addLast(stale)
                    sim.staleExtracteds.addLast(stale)
                }
                sim.key(ch)
                sim.staleSnapshots.clear()
                sim.staleExtracteds.clear()
            }
            sim.finalize(); sim.boundary(" ")
        }
        sim.deliverEchoes(true)
        checkEq(
            "sentence deep stale form=$form",
            nfc(sim.text.toString()),
            "chữ này cũng bị ",
        )
    }

    // ===== v7.13 vong 3: loi that bi stale che =====
    // Helper: nap anh stale display truoc op cuoi theo
    // do sau x2/x3/confirmNull (readback+extracted+confirm).
    fun loadStale(
        sim: Sim, form: Form, prev: String, depth: String,
        cursorOverride: Int? = null,
    ) {
        val staleText = storedForm(form, prev)
        val stale = staleText to
            (cursorOverride ?: sim.text.length)
        sim.staleSnapshots.addLast(stale)
        sim.staleSnapshots.addLast(stale)
        if (depth == "x3") sim.staleSnapshots.addLast(stale)
        if (depth == "confirmNull") {
            sim.staleSnapshots.addLast(null)
        }
        sim.staleExtracteds.addLast(stale)
    }
    // 1. Marker dao that + stale che o phim dau: dung go
    // ngay sau phim dau (settle Handler), va qua space.
    for ((raw, bad, intended) in listOf(
        Triple("laij", "laji", "lại"),
        Triple("nayf", "nafy", "này"),
        Triple("cuar", "cura", "của"),
        Triple("cungx", "cucng", "cũng"),
        Triple("chuwx", "chưx", "chữ"),
        Triple("bij", "bij", "bị"),
    ))
    for (depth in listOf("x2", "x3", "confirmNull"))
    for (form in Form.values())
    for (stopTyping in listOf(true, false)) {
        val sim = Sim(true, form)
        for ((i, ch) in raw.withIndex()) {
            if (i == raw.lastIndex) {
                sim.replaceActualOnce = bad
                loadStale(
                    sim, form,
                    TelexEngine.tokenDisplayForm(
                        raw.substring(0, i),
                    ),
                    depth,
                )
            }
            sim.key(ch)
            sim.staleSnapshots.clear()
            sim.staleExtracteds.clear()
        }
        if (stopTyping) {
            // Khong phim moi: settle retry tu sua.
            repeat(4) { sim.settlePending() }
            sim.finalize()
            repeat(4) { sim.settlePending() }
            checkEq(
                "r3 marker+stale stop $raw $depth $form",
                nfc(sim.text.toString()), intended,
            )
        } else {
            sim.finalize(); sim.boundary(" ")
            repeat(4) { sim.settlePending() }
            checkEq(
                "r3 marker+stale space $raw $depth $form",
                nfc(sim.text.toString()), "$intended ",
            )
        }
        sim.deliverEchoes(true)
        check(
            "r3 marker+stale clean $raw $depth $form " +
                "stop=$stopTyping",
            sim.pendingCount() == 0 && sim.mismatch == 0,
            "pending=${sim.pendingCount()} " +
                "mismatch=${sim.mismatch}",
        )
    }
    println("R3 marker+stale done")
    // 2. Matrix partial x append-fault x stale o phim
    // cuoi, lag echo 0/2: khong mat chu/nhan doi.
    for (word in listOf(
        "iso", "thisa", "laij", "cungx", "cook",
        "casse", "coffee", "character",
    ))
    for (rm in listOf(
        ReplaceMode.PARTIAL_TRUNCATED,
        ReplaceMode.PARTIAL_INSERT_ONLY,
        ReplaceMode.PARTIAL_INSERT_LAST,
        ReplaceMode.MARKER_REORDERED,
    ))
    for (am in AppendMode.values())
    for (depth in listOf("x2", "x3", "confirmNull"))
    for (lag in listOf(0, 2))
    for (form in listOf(Form.NFC, Form.NFD)) {
        val sim = Sim(true, form, rm, am)
        sim.echoLag = lag
        for ((i, ch) in word.withIndex()) {
            if (i == word.lastIndex) {
                val prev = TelexEngine.tokenDisplayForm(
                    word.substring(0, i),
                )
                loadStale(
                    sim, form, prev, depth,
                    cursorOverride =
                    storedForm(form, prev).length,
                )
            }
            sim.key(ch)
            sim.staleSnapshots.clear()
            sim.staleExtracteds.clear()
        }
        sim.finalize(); sim.boundary(" ")
        repeat(80) { sim.settlePending() }
        sim.deliverEchoes(true)
        checkEq(
            "r3 partial matrix $word rm=$rm am=$am " +
                "$depth lag=$lag form=$form",
            nfc(sim.text.toString()),
            TelexEngine.tokenCommitForm(word) + " ",
        )
        check(
            "r3 partial matrix clean $word rm=$rm am=$am " +
                "$depth lag=$lag form=$form",
            sim.pendingCount() == 0 && sim.mismatch == 0,
            "pending=${sim.pendingCount()} " +
                "mismatch=${sim.mismatch}",
        )
    }
    println("R3 partial matrix done")
    // 3. Deep stale keo qua finalize/space roi go x:
    // khong nhan doi, thu tu dung.
    for (word in listOf("iso", "thisa", "character"))
    for (depth in listOf("x3", "confirmNull"))
    for (form in Form.values()) {
        val sim = Sim(true, form)
        for ((i, ch) in word.withIndex()) {
            if (i == word.lastIndex) {
                val prev = TelexEngine.tokenDisplayForm(
                    word.substring(0, i),
                )
                val staleText = storedForm(form, prev)
                val stale = staleText to sim.text.length
                repeat(16) {
                    sim.staleSnapshots.addLast(stale)
                    sim.staleExtracteds.addLast(stale)
                }
                if (depth == "confirmNull") {
                    sim.staleSnapshots.addLast(null)
                }
            }
            sim.key(ch)
        }
        sim.finalize(); sim.boundary(" ")
        sim.staleSnapshots.clear()
        sim.staleExtracteds.clear()
        sim.key('x')
        repeat(4) { sim.settlePending() }
        sim.deliverEchoes(true)
        checkEq(
            "r3 deep stale qua space $word $depth $form",
            nfc(sim.text.toString()),
            TelexEngine.tokenCommitForm(word) + " x",
        )
        check(
            "r3 deep stale clean $word $depth $form",
            sim.pendingCount() == 0 && sim.mismatch == 0,
            "pending=${sim.pendingCount()} " +
                "mismatch=${sim.mismatch}",
        )
    }
    println("R3 deep stale qua space done")
    // 4. Pending qua Enter newline dung thu tu; Enter
    // send khong nhan doi/khong hoi chu.
    for (form in Form.values()) {
        val sim = Sim(true, form)
        for ((i, ch) in "laij".withIndex()) {
            if (i == 3) {
                sim.replaceActualOnce = "laji"
                loadStale(sim, form, "lai", "x3")
            }
            sim.key(ch)
            sim.staleSnapshots.clear()
            sim.staleExtracteds.clear()
        }
        sim.finalize(); sim.boundary("\n")
        repeat(4) { sim.settlePending() }
        sim.key('x')
        sim.deliverEchoes(true)
        checkEq(
            "r3 enter newline form=$form",
            nfc(sim.text.toString()), "lại\nx",
        )
        val sim2 = Sim(true, form)
        for ((i, ch) in "laij".withIndex()) {
            if (i == 3) {
                sim2.replaceActualOnce = "laji"
                loadStale(sim2, form, "lai", "x3")
            }
            sim2.key(ch)
            sim2.staleSnapshots.clear()
            sim2.staleExtracteds.clear()
        }
        sim2.enterSend()
        sim2.key('x')
        sim2.deliverEchoes(true)
        checkEq(
            "r3 enter send khong hoi chu form=$form",
            nfc(sim2.text.toString()), "x",
        )
    }
    println("R3 enter done")
    // 5. Cau chu nay cung bi: marker dao + stale tung
    // phim dau.
    for (form in Form.values()) {
        val sim = Sim(true, form)
        val cases = listOf(
            Triple("chuwx", "chưx", "chữ"),
            Triple("nayf", "nafy", "này"),
            Triple("cungx", "cucng", "cũng"),
            Triple("bij", "bij", "bị"),
        )
        for ((raw, bad, _) in cases) {
            for ((i, ch) in raw.withIndex()) {
                if (i == raw.lastIndex) {
                    sim.replaceActualOnce = bad
                    loadStale(
                        sim, form,
                        TelexEngine.tokenDisplayForm(
                            raw.substring(0, i),
                        ),
                        "x3",
                    )
                }
                sim.key(ch)
                sim.staleSnapshots.clear()
                sim.staleExtracteds.clear()
            }
            sim.finalize(); sim.boundary(" ")
            repeat(4) { sim.settlePending() }
        }
        sim.deliverEchoes(true)
        checkEq(
            "r3 sentence marker+stale form=$form",
            nfc(sim.text.toString()),
            "chữ này cũng bị ",
        )
        check(
            "r3 sentence clean form=$form",
            sim.pendingCount() == 0 && sim.mismatch == 0,
            "pending=${sim.pendingCount()} " +
                "mismatch=${sim.mismatch}",
        )
    }
    println("R3 sentence done")


    // ===== v7.13 vong 4: settle/thoi gian KHONG la
    // bang chung tuoi (tester FAIL vong 3) =====
    // provenFresh settle>=2 repair tren snapshot stale
    // keo >360ms nhan doi iso/thisa/character, marker+
    // stale qua settle3 laai/naay/cuua/cuung, laij NFD
    // deep stale mat space. Rule: verdict mo ho NOT_DONE
    // chi repair khi proof tuoi that (suffix proof /
    // novel verdict khac moi trang thai stale kha di);
    // stale vo han giu pending toi cap roi bo, khong
    // nhan doi/mat chu. Tradeoff: loi that mo ho dung
    // yen (khong suffix/novel) co the khong sua duoc.
    fun loadStaleDepth(
        sim: Sim, form: Form, prev: String, depth: Int,
        cursorOverride: Int? = null,
    ) {
        val staleText = storedForm(form, prev)
        val stale = staleText to
            (cursorOverride ?: sim.text.length)
        repeat(depth) {
            sim.staleSnapshots.addLast(stale)
            sim.staleExtracteds.addLast(stale)
        }
    }
    // 1. Stale-only depth 8/12/16/32/vo han qua space +
    // settle: editor da lam dung, khong nhan doi.
    for (depth in listOf(8, 12, 16, 32, 100000))
    for (word in listOf(
        "iso", "thisa", "character", "laij", "nayf",
        "cuar", "cungx", "whatsapp", "casse", "phuo",
        "cook", "office",
    ))
    for (form in listOf(Form.NFC, Form.NFD)) {
        val sim = Sim(true, form)
        for ((i, ch) in word.withIndex()) {
            if (i == word.lastIndex) {
                loadStaleDepth(
                    sim, form,
                    TelexEngine.tokenDisplayForm(
                        word.substring(0, i),
                    ),
                    depth,
                )
            }
            sim.key(ch)
        }
        sim.finalize(); sim.boundary(" ")
        // Settle qua cap: stale huu han thi tuoi lai
        // resolve, vo han thi bo pending o cap.
        repeat(80) { sim.settlePending() }
        if (depth >= 100000) {
            sim.staleSnapshots.clear()
            sim.staleExtracteds.clear()
        }
        sim.key('x')
        repeat(4) { sim.settlePending() }
        sim.deliverEchoes(true)
        checkEq(
            "r4 stale-only depth=$depth $word form=$form",
            nfc(sim.text.toString()),
            TelexEngine.tokenCommitForm(word) + " x",
        )
        check(
            "r4 stale-only clean depth=$depth $word $form",
            sim.pendingCount() == 0 && sim.mismatch == 0,
            "pending=${sim.pendingCount()} " +
                "mismatch=${sim.mismatch} " +
                "text=<${nfc(sim.text.toString())}>",
        )
    }
    println("R4 stale-only depth done")
    // 2. Marker dao that + stale che qua settle3+:
    // chua tuoi thi khong repair (khong laai), tuoi
    // novel thi repair settle ke tiep ve lai/nay/cua/
    // cung, ca qua space.
    for ((raw, bad, intended) in listOf(
        Triple("laij", "laji", "lại"),
        Triple("nayf", "nafy", "này"),
        Triple("cuar", "cura", "của"),
        Triple("cungx", "cucng", "cũng"),
    ))
    for (depth in listOf(8, 12, 16, 32))
    for (form in listOf(Form.NFC, Form.NFD))
    for (viaSpace in listOf(false, true)) {
        val sim = Sim(true, form)
        for ((i, ch) in raw.withIndex()) {
            if (i == raw.lastIndex) {
                sim.replaceActualOnce = bad
                loadStaleDepth(
                    sim, form,
                    TelexEngine.tokenDisplayForm(
                        raw.substring(0, i),
                    ),
                    depth,
                )
            }
            sim.key(ch)
        }
        repeat(3) { sim.settlePending() }
        checkEq(
            "r4 marker+stale settle3 chua repair $raw " +
                "depth=$depth form=$form space=$viaSpace",
            nfc(sim.text.toString()), bad,
        )
        if (viaSpace) {
            sim.finalize(); sim.boundary(" ")
        }
        repeat(80) { sim.settlePending() }
        if (!viaSpace) sim.finalize()
        repeat(4) { sim.settlePending() }
        sim.deliverEchoes(true)
        checkEq(
            "r4 marker+stale repair novel $raw " +
                "depth=$depth form=$form space=$viaSpace",
            nfc(sim.text.toString()),
            intended + if (viaSpace) " " else "",
        )
        check(
            "r4 marker+stale clean $raw depth=$depth " +
                "form=$form space=$viaSpace",
            sim.pendingCount() == 0 && sim.mismatch == 0,
            "pending=${sim.pendingCount()} " +
                "mismatch=${sim.mismatch}",
        )
    }
    println("R4 marker+stale depth done")
    // 3. laij NFD deep stale qua space roi go x: khong
    // mat space (laix), khong nhan doi.
    for (depth in listOf(8, 16, 32, 100000)) {
        val sim = Sim(true, Form.NFD)
        for ((i, ch) in "laij".withIndex()) {
            if (i == 3) {
                loadStaleDepth(sim, Form.NFD, "lai", depth)
            }
            sim.key(ch)
        }
        sim.finalize(); sim.boundary(" ")
        repeat(80) { sim.settlePending() }
        if (depth >= 100000) {
            sim.staleSnapshots.clear()
            sim.staleExtracteds.clear()
            repeat(4) { sim.settlePending() }
        }
        sim.key('x')
        repeat(4) { sim.settlePending() }
        sim.deliverEchoes(true)
        checkEq(
            "r4 laij NFD deep stale space depth=$depth",
            nfc(sim.text.toString()), "lại x",
        )
    }
    println("R4 laij NFD space done")
    // 4. Cau chu nay cung bi, marker dao + stale sau
    // tung phim dau, qua space/settle tung tu.
    for (depth in listOf(8, 16, 32))
    for (form in listOf(Form.NFC, Form.NFD)) {
        val sim = Sim(true, form)
        val cases = listOf(
            Triple("chuwx", "chưx", "chữ"),
            Triple("nayf", "nafy", "này"),
            Triple("cungx", "cucng", "cũng"),
            Triple("bij", "bij", "bị"),
        )
        for ((raw, bad, _) in cases) {
            val prefixLen = sim.text.length
            for ((i, ch) in raw.withIndex()) {
                if (i == raw.lastIndex) {
                    sim.replaceActualOnce = bad
                    val prev =
                        TelexEngine.tokenDisplayForm(
                            raw.substring(0, i),
                        )
                    loadStaleDepth(
                        sim, form, prev, depth,
                        cursorOverride = prefixLen +
                            storedForm(form, prev).length,
                    )
                }
                sim.key(ch)
            }
            sim.finalize(); sim.boundary(" ")
            repeat(80) { sim.settlePending() }
        }
        sim.deliverEchoes(true)
        checkEq(
            "r4 sentence depth=$depth form=$form",
            nfc(sim.text.toString()),
            "chữ này cũng bị ",
        )
        check(
            "r4 sentence clean depth=$depth form=$form",
            sim.pendingCount() == 0 && sim.mismatch == 0,
            "pending=${sim.pendingCount()} " +
                "mismatch=${sim.mismatch}",
        )
    }
    println("R4 sentence done")
    // 5. Loi that mo ho NOT_DONE (actual = display
    // truoc op, khong stale): dung yen settle toi cap
    // KHONG repair mu (tradeoff, khong phan biet duoc
    // stale), nhung space tao suffix proof thi repair.
    run {
        val sim = Sim(true, Form.NFC)
        for ((i, ch) in "iso".withIndex()) {
            if (i == 2) sim.replaceActualOnce = "í"
            sim.key(ch)
        }
        repeat(80) { sim.settlePending() }
        checkEq(
            "r4 ambiguous not-done settle khong repair mu",
            nfc(sim.text.toString()), "í",
        )
        check(
            "r4 ambiguous pending bo o cap",
            sim.pendingCount() == 0,
            "pending=${sim.pendingCount()}",
        )
        val sim2 = Sim(true, Form.NFC)
        for ((i, ch) in "iso".withIndex()) {
            if (i == 2) sim2.replaceActualOnce = "í"
            sim2.key(ch)
        }
        sim2.finalize(); sim2.boundary(" ")
        repeat(4) { sim2.settlePending() }
        checkEq(
            "r4 ambiguous not-done suffix proof repair",
            nfc(sim2.text.toString()), "iso ",
        )
    }
    println("R4 ambiguous tradeoff done")
    // 6. DeleteSelection: selected stale sau khi da xoa
    // that, settle sau khong DEL thua; true-not-do con
    // vung chon dung yen thi giu nguyen toi cap (tradeoff
    // mo ho), go tiep thay vung chon nhu cu.
    run {
        val sim = Sim(true, Form.NFC)
        sim.seedPrefix("abc")
        sim.selStart = 1; sim.selEnd = 3
        repeat(16) { sim.staleSelectedQueue.addLast("bc") }
        sim.execute(sim.det.deleteSelection())
        repeat(80) { sim.settlePending() }
        sim.staleSelectedQueue.clear()
        repeat(4) { sim.settlePending() }
        checkEq(
            "r4 deleteSelection stale selected khong DEL thua",
            nfc(sim.text.toString()), "a",
        )
        val sim2 = Sim(true, Form.NFC)
        sim2.seedPrefix("abc")
        sim2.selStart = 1; sim2.selEnd = 3
        sim2.deleteSelectionTrueNotDoOnce = true
        sim2.execute(sim2.det.deleteSelection())
        repeat(80) { sim2.settlePending() }
        checkEq(
            "r4 deleteSelection ambiguous khong DEL mu",
            nfc(sim2.text.toString()), "abc",
        )
        sim2.key('x')
        checkEq(
            "r4 deleteSelection go tiep thay vung chon",
            nfc(sim2.text.toString()), "ax",
        )
    }
    println("R4 deleteSelection done")

    println(
        "editor sync v7.13 harness: $passed pass, " +
            "$failed fail",
    )
    if (failed > 0) kotlin.system.exitProcess(1)
}
