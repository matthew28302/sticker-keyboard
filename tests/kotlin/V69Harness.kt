import com.meowlish.stickerkeyboard.ComposingEchoGuard
import com.meowlish.stickerkeyboard.EditorCompat
import com.meowlish.stickerkeyboard.telex.TelexEngine
import java.util.PriorityQueue

// v6.9 harness: doan van tron Anh-Viet qua mo hinh editor/timing.
// Transcribe duong go Service v6.9 (probe moi phim, anchor do duoi
// that, verify/rewrite/commit do that, hoan sua dong bo khi chua
// chung minh nhan doi) + EditorCompat/TelexEngine that.

class V69Ev(val time: Long, val seq: Long, val run: () -> Unit) :
    Comparable<V69Ev> {
    override fun compareTo(o: V69Ev) =
        if (time != o.time) time.compareTo(o.time)
        else seq.compareTo(o.seq)
}

class V69World {
    var now = 0L
    private var seq = 0L
    val queue = PriorityQueue<V69Ev>()
    fun at(delay: Long, run: () -> Unit) {
        queue.add(V69Ev(now + delay, seq++, run))
    }
    fun drain() {
        var events = 0
        while (queue.isNotEmpty()) {
            if (++events > 200000) {
                println("RUNAWAY events t=$now queue=${queue.size}")
                break
            }
            val e = queue.poll(); now = e.time; e.run()
        }
    }
}

enum class V69EditorKind {
    NORMAL, REVERT_PREV_ASYNC, REVERT_LITERAL_ASYNC,
    SNAPSHOT_OVERWRITE, SPAN_LOST_RENDER, SPAN_LOST_TRANSFORM,
    APPEND_ONLY, STALE_READ, APPLY_DELAY, DELETE_SWALLOW,
    REVERT_PREV_SYNC, REVERT_LITERAL_SYNC,
}

class V69Editor(
    val w: V69World, val kind: V69EditorKind, val delay: Long,
    context: String,
) {
    var text = context
    var cursor = context.length
    var compStart = -1; var compEnd = -1
    var selStart = cursor; var selEnd = cursor
    var staleSnapshot = context
    var staleCursor = cursor
    var echoDelay = 0L
    var candidatesMode = 0
    var ime: V69Ime? = null

    private fun regionText() =
        if (compStart >= 0) text.substring(compStart, compEnd) else ""
    private fun emitSelection() {
        val ns = selStart; val ne = selEnd
        val cs = if (candidatesMode == 1) -1 else compStart
        val ce = if (candidatesMode == 1) -1 else compEnd
        w.at(echoDelay) { ime?.onUpdateSelection(ns, ne, cs, ce) }
    }
    private fun changed() {
        selStart = cursor; selEnd = cursor; emitSelection()
    }
    private fun isTransform(prev: String, t: String) =
        prev.isNotEmpty() && !t.startsWith(prev)
    private fun literalOf(t: String): String {
        val sb = StringBuilder()
        for (ch in t) {
            when (ch) {
                'ô', 'ố', 'ồ', 'ổ', 'ỗ', 'ộ' -> sb.append("oo")
                'â', 'ấ', 'ầ', 'ẩ', 'ẫ', 'ậ' -> sb.append("aa")
                'ê', 'ế', 'ề', 'ể', 'ễ', 'ệ' -> sb.append("ee")
                'đ' -> sb.append("dd")
                'ơ', 'ớ', 'ờ', 'ở', 'ỡ', 'ợ' -> sb.append("ow")
                'ư', 'ứ', 'ừ', 'ử', 'ữ', 'ự' -> sb.append("uw")
                'ă', 'ắ', 'ằ', 'ẳ', 'ẵ', 'ặ' -> sb.append("aw")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
    private fun replaceRegion(t: String) {
        if (compStart >= 0) {
            text = text.substring(0, compStart) + t +
                text.substring(compEnd)
            cursor = compStart + t.length; compEnd = cursor
            if (t.isEmpty()) { compStart = -1; compEnd = -1 }
        } else {
            val s = minOf(selStart, selEnd)
            val e = maxOf(selStart, selEnd)
            text = text.substring(0, s) + t + text.substring(e)
            compStart = s; cursor = s + t.length; compEnd = cursor
            if (t.isEmpty()) { compStart = -1; compEnd = -1 }
        }
        selStart = cursor; selEnd = cursor
    }
    private fun applySetComposing(t: String): Boolean {
        val prevRegion = regionText()
        when (kind) {
            V69EditorKind.APPEND_ONLY -> {
                text = text.substring(0, cursor) + t +
                    text.substring(cursor)
                compStart = cursor; cursor += t.length
                compEnd = cursor
            }
            V69EditorKind.REVERT_PREV_SYNC,
            V69EditorKind.REVERT_LITERAL_SYNC -> {
                replaceRegion(t)
                if (isTransform(prevRegion, t)) {
                    val revert = if (
                        kind == V69EditorKind.REVERT_PREV_SYNC
                    ) prevRegion else literalOf(t)
                    val ctx = text.substring(0, compStart)
                    text = ctx + revert; cursor = text.length
                    compStart = -1; compEnd = -1
                }
            }
            else -> replaceRegion(t)
        }
        when (kind) {
            V69EditorKind.REVERT_PREV_ASYNC,
            V69EditorKind.REVERT_LITERAL_ASYNC -> {
                if (isTransform(prevRegion, t)) {
                    val revert = if (
                        kind == V69EditorKind.REVERT_PREV_ASYNC
                    ) prevRegion else literalOf(t)
                    val ctxLen = compStart
                    val snapText = text
                    w.at(delay) {
                        if (text.length >= ctxLen) {
                            val suffix = when {
                                text.startsWith(snapText) ->
                                    text.substring(snapText.length)
                                text.length > ctxLen + t.length ->
                                    text.substring(ctxLen + t.length)
                                else -> ""
                            }
                            text = text.substring(0, ctxLen) +
                                revert + suffix
                            cursor = text.length
                            compStart = -1; compEnd = -1
                            changed()
                        }
                    }
                }
            }
            V69EditorKind.SNAPSHOT_OVERWRITE -> {
                if (isTransform(prevRegion, t)) {
                    val snap = text
                    w.at(delay) {
                        val suffix = if (text.startsWith(snap)) {
                            text.substring(snap.length)
                        } else {
                            ""
                        }
                        text = snap + suffix
                        cursor = text.length
                        compStart = -1; compEnd = -1
                        changed()
                    }
                }
            }
            V69EditorKind.SPAN_LOST_RENDER -> w.at(delay) {
                if (compStart >= 0) {
                    compStart = -1; compEnd = -1; changed()
                }
            }
            V69EditorKind.SPAN_LOST_TRANSFORM -> {
                if (isTransform(prevRegion, t)) w.at(delay) {
                    if (compStart >= 0) {
                        compStart = -1; compEnd = -1; changed()
                    }
                }
            }
            else -> {}
        }
        changed()
        return true
    }
    fun setComposingText(t: String): Boolean {
        if (kind == V69EditorKind.APPLY_DELAY) {
            w.at(delay) { applySetComposing(t) }
            return true
        }
        return applySetComposing(t)
    }
    fun commitText(t: String): Boolean {
        if (kind == V69EditorKind.APPLY_DELAY) {
            w.at(delay) { applyCommit(t) }
            return true
        }
        applyCommit(t)
        return true
    }
    private fun applyCommit(t: String) {
        if (compStart >= 0) {
            text = text.substring(0, compStart) + t +
                text.substring(compEnd)
            cursor = compStart + t.length
            compStart = -1; compEnd = -1
        } else {
            val s = minOf(selStart, selEnd)
            val e = maxOf(selStart, selEnd)
            text = text.substring(0, s) + t + text.substring(e)
            cursor = s + t.length
        }
        selStart = cursor; selEnd = cursor
        changed()
    }
    fun finishComposingText(): Boolean {
        compStart = -1; compEnd = -1; changed(); return true
    }
    fun deleteSurroundingText(before: Int): Boolean {
        if (kind == V69EditorKind.DELETE_SWALLOW) return true
        if (kind == V69EditorKind.APPLY_DELAY) {
            w.at(delay) { applyDelete(before) }
            return true
        }
        applyDelete(before)
        return true
    }
    private fun applyDelete(before: Int) {
        val s = maxOf(0, cursor - before)
        text = text.substring(0, s) + text.substring(cursor)
        cursor = s
        if (compStart >= 0) {
            if (compEnd > cursor) compEnd = cursor
            if (compStart >= compEnd) {
                compStart = -1; compEnd = -1
            }
        }
        selStart = cursor; selEnd = cursor
        changed()
    }
    fun sendDelKey() = applyDelete(1)
    fun getTextBeforeCursor(n: Int): String? {
        if (n <= 0) return ""
        if (kind == V69EditorKind.STALE_READ) {
            val end = minOf(staleCursor, staleSnapshot.length)
            return staleSnapshot.substring(maxOf(0, end - n), end)
        }
        return text.substring(maxOf(0, cursor - n), cursor)
    }
    fun getTextAfterCursor(n: Int): String? =
        text.substring(cursor, minOf(text.length, cursor + n))
    fun refreshStale() {
        staleSnapshot = text; staleCursor = cursor
    }
}

class V69Ime(val w: V69World, val ed: V69Editor) {
    var raw = StringBuilder()
    var committedText = ""
    var rewriteMode = false
    var regionStart = -1
    var selStart = -1; var selEnd = -1
    val probe = EditorCompat.ComposingProbe()
    var pendPrev = ""; var pendComposed = ""
    var pendBefore: String? = null
    var pendWindow = 0; var pendSelChecked = false
    var checkedSelStart = Int.MIN_VALUE
    var checkedSelEnd = Int.MIN_VALUE
    val stages = mutableListOf<EditorCompat.EchoStage>()
    private var timerGen = 0
    var anchor: String? = null
    var consecutiveRepairs = 0
    var sightingExpected = ""
    var sightingTail = ""
    var sightingStage = 0
    var sightingAt = 0L
    var guardSightingExpected = ""
    var guardSightingTail = ""
    var guardSightingAt = 0L
    var guardRepairAt = -10000L
    var lastCommitAnchor: String? = null
    var lastCommitWord = ""
    var lastCommitAt = 0L
    var probeLag = 0
    val commitGuards = mutableListOf<Triple<String?, String, Long>>()
    var trace = false
    fun log(s: String) {
        if (trace) println("t=${w.now} $s")
    }

    fun composed(): String =
        if (raw.isEmpty()) "" else TelexEngine.compose(raw.toString())
    fun clearPending() {
        timerGen++; pendPrev = ""; pendComposed = ""
        pendBefore = null; pendWindow = 0; stages.clear()
        pendSelChecked = false
    }
    private fun recordStage(c: String) {
        if (c.isEmpty()) return
        val s = EditorCompat.EchoStage(raw.toString(), c)
        if (stages.lastOrNull() == s) return
        stages.add(s)
        while (stages.size > 128) stages.removeAt(0)
    }
    private fun readBefore(n: Int): String? =
        ed.getTextBeforeCursor(n)
    private fun readSnapshot(minWindow: Int): Pair<String?, Int> {
        var window = EditorCompat.snapshotWindow(
            minWindow, maxOf(selStart, selEnd),
        )
        var text = readBefore(window)
        while (text != null) {
            val next = EditorCompat.expandedSnapshotWindow(
                window, text.length,
            ) ?: break
            window = next; text = readBefore(window)
        }
        return text to window
    }
    private fun measuredMaxTail(expected: String): Int {
        var longest = maxOf(
            expected.length, committedText.length, raw.length,
        )
        for (st in stages) {
            longest = maxOf(
                longest, st.composed.length, st.raw.length,
            )
        }
        return longest * 3 + 16
    }
    fun measureTail(
        expected: String,
    ): EditorCompat.MeasuredRepair = measureTailWith(anchor, expected)
    fun measureTailWith(
        anchorIn: String?, expected: String,
    ): EditorCompat.MeasuredRepair {
        val a = anchorIn ?: return EditorCompat.MeasuredRepair(
            EditorCompat.MeasuredVerdict.UNKNOWN,
        )
        val maxTail = measuredMaxTail(expected)
        var window = a.length + maxTail +
            EditorCompat.FALLBACK_CONTEXT_CHARS
        while (true) {
            val after = readBefore(window)
                ?: return EditorCompat.MeasuredRepair(
                    EditorCompat.MeasuredVerdict.UNKNOWN,
                )
            val plan = EditorCompat.measuredRepair(
                a, expected, after, window, maxTail,
            )
            if (plan.verdict !=
                EditorCompat.MeasuredVerdict.UNKNOWN ||
                after.length < window ||
                window >= EditorCompat.MAX_SNAPSHOT_WINDOW
            ) {
                return plan
            }
            window = minOf(
                window * 2, EditorCompat.MAX_SNAPSHOT_WINDOW,
            )
        }
    }
    private fun schedulePending(
        previous: String, composed: String,
        before: String?, window: Int,
    ) {
        if (pendComposed.isEmpty()) {
            pendPrev = previous; pendComposed = composed
            pendBefore = before; pendWindow = window
            val has = stages.any {
                it.composed == composed || it.composed == previous
            }
            if (!has) {
                stages.clear()
                if (previous.isNotEmpty()) {
                    stages.add(
                        EditorCompat.EchoStage(
                            raw.toString().dropLast(1), previous,
                        ),
                    )
                }
            }
        }
        recordStage(composed)
        pendSelChecked = false
        val gen = ++timerGen
        w.at(70) {
            if (gen == timerGen) verifyPending(false)
        }
    }
    private fun judgeAdaptive(
        current: String, afterNarrow: String?,
    ): Triple<EditorCompat.TransformJudgement, String?, Int> {
        val window = pendWindow
        val judged = EditorCompat.judgeEcho(
            pendBefore, pendPrev, pendComposed, current,
            afterNarrow, window, beforeWindow = window,
            stageHistory = stages.toList(),
        )
        if (judged.verdict !=
            EditorCompat.SnapshotVerdict.UNKNOWN ||
            afterNarrow == null || window <= 0 ||
            window >= EditorCompat.MAX_SNAPSHOT_WINDOW
        ) {
            return Triple(judged, afterNarrow, window)
        }
        val (afterWide, verifyWindow) = readSnapshot(window * 2)
        if (afterWide == null || verifyWindow <= window) {
            return Triple(judged, afterNarrow, window)
        }
        val judgedWide = EditorCompat.judgeEcho(
            pendBefore, pendPrev, pendComposed, current,
            afterWide, verifyWindow, beforeWindow = window,
            stageHistory = stages.toList(),
        )
        return Triple(judgedWide, afterWide, verifyWindow)
    }
    fun discard() {
        raw.clear(); regionStart = -1; committedText = ""
        anchor = null; clearPending()
        ed.finishComposingText()
    }
    fun verifyGuard(immediate: Boolean = false): Boolean {
        if (probeLag >= 3) return false
        var repaired = false
        commitGuards.removeAll { w.now - it.third > 5000 }
        for (guard in commitGuards.toList()) {
            if (verifyOneGuard(guard, immediate)) repaired = true
        }
        return repaired
    }
    fun verifyOneGuard(
        guard: Triple<String?, String, Long>,
        immediate: Boolean = false,
    ): Boolean {
        val guardAnchor = guard.first ?: return false
        val guardWord = guard.second
        if (guardWord.isEmpty()) return false
        val currentComposed = composed()
        var window = guardAnchor.length + guardWord.length +
            currentComposed.length + 128
        var after: String? = null
        while (true) {
            after = readBefore(window) ?: return false
            val saturated = after.length >= window
            val anchorFound = guardAnchor.isEmpty() ||
                after.contains(guardAnchor, ignoreCase = true)
            if ((!saturated && anchorFound) ||
                window >= EditorCompat.MAX_SNAPSHOT_WINDOW
            ) break
            window = minOf(window * 2, EditorCompat.MAX_SNAPSHOT_WINDOW)
        }
        val text = after ?: return false
        val tail = if (guardAnchor.isEmpty()) {
            if (text.length >= window) return false
            text
        } else {
            val at = text.lastIndexOf(guardAnchor, ignoreCase = true)
            if (at < 0) {
                return false
            }
            text.substring(at + guardAnchor.length)
        }
        val sepAt = tail.indexOfFirst { it == ' ' || it in ".,!?;:" }
        val segment = if (sepAt >= 0) tail.substring(0, sepAt) else tail
        if (segment.equals(guardWord, ignoreCase = true)) return false
        if (segment.length > guardWord.length + 3 ||
            tail.length > guardWord.length + 512
        ) return false
        if (segment.any { it.isDigit() } &&
            guardWord.none { it.isDigit() }
        ) {
            return false
        }
        val corrected = guardWord + tail.substring(segment.length)
        if (consecutiveRepairs >= 3) return false
        if (!immediate &&
            (guardSightingExpected != guardWord ||
                w.now - guardSightingAt < 150)
        ) {
            if (guardSightingExpected != guardWord) {
                guardSightingAt = w.now
            }
            guardSightingExpected = guardWord
            guardSightingTail = segment
            w.at(200) { verifyGuard() }
            return false
        }
        guardSightingExpected = ""; guardSightingTail = ""
        consecutiveRepairs++
        if (tail.isNotEmpty()) {
            val (before, beforeWindow) = readSnapshot(
                tail.length + EditorCompat.FALLBACK_CONTEXT_CHARS)
            if (before?.endsWith(tail, ignoreCase = true) != true) return false
            ed.deleteSurroundingText(tail.length)
            if (EditorCompat.deleteAppliedVerdict(
                    before, tail, readBefore(beforeWindow), beforeWindow,
                ) == EditorCompat.AppliedVerdict.SWALLOWED
            ) {
                repeat(if (probeLag >= 3) 0 else tail.length) { ed.sendDelKey() }
            }
        }
        ed.commitText(corrected)
        guardRepairAt = w.now
        for (i in commitGuards.indices) {
            val g = commitGuards[i]
            val a = g.first
            if (a != null && a.contains(guardAnchor + segment)) {
                commitGuards[i] = Triple(
                    a.replace(
                        guardAnchor + segment,
                        guardAnchor + guardWord,
                    ), g.second, g.third,
                )
            }
        }
        w.at(250) { verifyGuard() }
        if (raw.isNotEmpty()) {
            rewriteMode = true
            committedText = currentComposed
        }
        return true
    }
    fun verifyPending(fromSelection: Boolean, immediate: Boolean = false): Boolean {
        if (raw.isEmpty()) return false
        verifyGuard()
        if (pendComposed.isEmpty() && !rewriteMode) return false
        if (fromSelection) {
            if (pendSelChecked &&
                checkedSelStart == selStart &&
                checkedSelEnd == selEnd
            ) {
                return false
            }
            pendSelChecked = true
            checkedSelStart = selStart; checkedSelEnd = selEnd
        }
        val current = composed()
        val measured = measureTail(current)
        if (measured.verdict ==
            EditorCompat.MeasuredVerdict.REPAIR &&
            measured.actualTail.isEmpty() &&
            anchor.isNullOrEmpty() && probeLag == 0 && ed.text.isEmpty()
        ) {
            discard(); return true
        }
        if (measured.verdict ==
            EditorCompat.MeasuredVerdict.REPAIR
        ) {
            if (consecutiveRepairs >= 3) return false
            if (probeLag >= 3) return false
            if (!immediate &&
                (sightingExpected != current ||
                    sightingTail != measured.actualTail ||
                    w.now - sightingAt < 150 ||
                    (probeLag >= 3 && sightingStage < 2))
            ) {
                if (sightingExpected == current &&
                    sightingTail == measured.actualTail
                ) {
                    sightingStage++
                } else {
                    sightingStage = 1
                }
                if (sightingExpected != current ||
                    sightingTail != measured.actualTail
                ) {
                    sightingAt = w.now
                }
                sightingExpected = current
                sightingTail = measured.actualTail
                w.at(200) { verifyPending(false) }
                return false
            }
            sightingExpected = ""; sightingTail = ""; sightingStage = 0
            consecutiveRepairs++
            rewriteMode = true
            committedText = measured.actualTail
            clearPending(); rewrite(current); return true
        }
        if (measured.verdict ==
            EditorCompat.MeasuredVerdict.HONORED
        ) {
            if (rewriteMode) {
                committedText = current; clearPending()
            }
            return false
        }
        if (rewriteMode) return false
        val window = pendWindow
        val afterNarrow = readBefore(window)
        if (afterNarrow != null && afterNarrow.isEmpty() &&
            probeLag == 0 && ed.text.isEmpty()
        ) {
            discard(); return true
        }
        if (anchor != null) return false
        val (judged, after, verifyWindow) =
            judgeAdaptive(current, afterNarrow)
        if (judged.verdict !=
            EditorCompat.SnapshotVerdict.DISCARDED
        ) {
            if (probeLag == 0 && EditorCompat.contextGone(
                    pendBefore, pendPrev, after, verifyWindow,
                )
            ) {
                discard(); return true
            }
            return false
        }
        if (probeLag >= 3) return false
        rewriteMode = true
        committedText = judged.staleInEditor
        clearPending(); rewrite(current)
        return true
    }
    fun rewrite(composed: String) {
        log("REWRITE composed='$composed' committed='$committedText' anchor='$anchor' editor='${ed.text}'")
        clearPending()
        val measured = measureTail(composed)
        if (measured.verdict ==
            EditorCompat.MeasuredVerdict.HONORED || probeLag >= 3
        ) {
            committedText = composed; return
        }
        if (measured.verdict ==
            EditorCompat.MeasuredVerdict.REPAIR
        ) {
            committedText = measured.actualTail
        }
        if (committedText.isNotEmpty()) {
            val stale = committedText
            val (before, window) = readSnapshot(
                stale.length +
                    EditorCompat.FALLBACK_CONTEXT_CHARS,
            )
            if (before == null ||
                before.endsWith(stale, ignoreCase = true)
            ) {
                ed.deleteSurroundingText(stale.length)
                if (before != null &&
                    EditorCompat.deleteAppliedVerdict(
                        before, stale, readBefore(window), window,
                    ) == EditorCompat.AppliedVerdict.SWALLOWED
                ) {
                    repeat(if (probeLag >= 3) 0 else stale.length) { ed.sendDelKey() }
                    if (EditorCompat.deleteAppliedVerdict(
                            before, stale, readBefore(window),
                            window,
                        ) == EditorCompat.AppliedVerdict.SWALLOWED
                    ) {
                        return
                    }
                }
            } else {
                return
            }
        }
        val (beforeCommit, commitWindow) = readSnapshot(
            composed.length +
                EditorCompat.FALLBACK_CONTEXT_CHARS,
        )
        ed.commitText(composed)
        if (beforeCommit != null &&
            EditorCompat.commitAppliedVerdict(
                beforeCommit, composed,
                readBefore(commitWindow), commitWindow,
            ) == EditorCompat.AppliedVerdict.SWALLOWED
        ) {
            for (ch in composed) ed.commitText(ch.toString())
            if (EditorCompat.commitAppliedVerdict(
                    beforeCommit, composed,
                    readBefore(commitWindow), commitWindow,
                ) == EditorCompat.AppliedVerdict.SWALLOWED
            ) {
                committedText = ""; return
            }
        }
        committedText = composed
    }
    fun updateComposing() {
        if (raw.isEmpty()) { deleteComposing(); return }
        val composed = composed()
        if (rewriteMode) {
            if (committedText.isEmpty()) {
                anchor = readBefore(48)?.takeLast(48)
            }
            val prevR = committedText
            rewrite(composed)
            schedulePending(
                prevR, composed, null,
                composed.length +
                    EditorCompat.FALLBACK_CONTEXT_CHARS,
            )
            return
        }
        val previous = committedText
        if (previous.isEmpty() && pendComposed.isEmpty()) {
            stages.clear()
        }
        recordStage(composed)
        val transform = previous.isNotEmpty() &&
            !composed.startsWith(previous)
        val doProbe = probe.shouldProbe(previous, composed)
        var scheduleVerify = transform || doProbe
        val minWindow = maxOf(composed.length, previous.length) +
            EditorCompat.FALLBACK_CONTEXT_CHARS
        val (beforeSnapshot, window) = when {
            transform -> readSnapshot(minWindow)
            doProbe -> readBefore(minWindow) to minWindow
            else -> null to minWindow
        }
        if (previous.isEmpty()) {
            anchor = beforeSnapshot?.takeLast(48)
        }
        if (ed.setComposingText(composed)) {
            if (doProbe) {
                var after = readBefore(window)
                if (after != null && !after.endsWith(composed) &&
                    ed.getTextAfterCursor(composed.length)
                        ?.startsWith(composed) == true
                ) {
                    val context = if (previous.isNotEmpty() &&
                        beforeSnapshot?.endsWith(previous) == true
                    ) {
                        beforeSnapshot.dropLast(previous.length)
                    } else {
                        beforeSnapshot ?: ""
                    }
                    after = context + composed
                }
                val fastContext = if (beforeSnapshot != null &&
                    (previous.isEmpty() ||
                        beforeSnapshot.endsWith(
                            previous, ignoreCase = true,
                        ))
                ) {
                    beforeSnapshot.dropLast(previous.length)
                } else {
                    null
                }
                val fastExpected = fastContext?.plus(composed)
                if (after != null && fastExpected != null &&
                    (after.equals(fastExpected, ignoreCase = true) ||
                        (after.length >= window &&
                            after.equals(
                                fastExpected.takeLast(window),
                                ignoreCase = true,
                            )))
                ) {
                    probe.judge(previous, composed, after)
                    committedText = composed
                    if (scheduleVerify) {
                        schedulePending(
                            previous, composed,
                            beforeSnapshot, window,
                        )
                    }
                    return
                }
                if (after != null && beforeSnapshot != null &&
                    after == beforeSnapshot
                ) probeLag++
                val measuredFirst = measureTail(composed)
                if (measuredFirst.verdict ==
                    EditorCompat.MeasuredVerdict.HONORED
                ) {
                    probe.judge(previous, composed, after)
                    committedText = composed
                    schedulePending(previous, composed, beforeSnapshot, window)
                    return
                }
                if (measuredFirst.verdict ==
                    EditorCompat.MeasuredVerdict.REPAIR
                ) {
                    val dupFirst = probeLag < 3 &&
                        measuredFirst.actualTail.length > composed.length &&
                        measuredFirst.actualTail.endsWith(composed, ignoreCase = true)
                    if (!dupFirst) {
                        committedText = composed
                        schedulePending(previous, composed, beforeSnapshot, window)
                        return
                    }
                    rewriteMode = true
                    committedText = measuredFirst.actualTail
                    clearPending(); rewrite(composed); return
                }
                if (after != null && composed.length >= 2 &&
                    probeLag < 3 &&
                    after.endsWith(
                        composed + composed, ignoreCase = true,
                    )
                ) {
                    rewriteMode = true
                    committedText = composed + composed
                    clearPending(); rewrite(composed); return
                }
                if (anchor != null) {
                    committedText = composed
                    schedulePending(previous, composed, beforeSnapshot, window)
                    return
                }
                val judged = probe.judgeSnapshot(
                    previous, composed, beforeSnapshot, after,
                    window, stageHistory = stages.toList(),
                )
                if (judged.verdict ==
                    EditorCompat.SnapshotVerdict.UNKNOWN
                ) {
                    scheduleVerify = true
                }
                if (judged.verdict ==
                    EditorCompat.SnapshotVerdict.DISCARDED
                ) {
                    val mp = measureTail(composed)
                    val dup = mp.verdict ==
                        EditorCompat.MeasuredVerdict.REPAIR &&
                        mp.actualTail.length > composed.length &&
                        mp.actualTail.endsWith(
                            composed, ignoreCase = true,
                        )
                    if (!dup) {
                        committedText = composed
                        schedulePending(
                            previous, composed,
                            beforeSnapshot, window,
                        )
                        return
                    }
                    rewriteMode = true
                    committedText = mp.actualTail
                    clearPending(); rewrite(composed); return
                }
                if (probeLag == 0 && EditorCompat.contextGone(
                        beforeSnapshot, previous, after, window,
                    )
                ) {
                    discard(); return
                }
            }
            committedText = composed
            if (scheduleVerify) {
                schedulePending(
                    previous, composed, beforeSnapshot, window,
                )
            }
            return
        }
    }
    fun deleteComposing() {
        if (!rewriteMode && pendComposed.isNotEmpty()) {
            val window = pendWindow
            val (judged, _, _) =
                judgeAdaptive(pendComposed, readBefore(window))
            if (judged.verdict ==
                EditorCompat.SnapshotVerdict.DISCARDED &&
                judged.staleInEditor.isNotEmpty()
            ) {
                rewriteMode = true
                committedText = judged.staleInEditor
            }
            clearPending()
        }
        raw.clear(); regionStart = -1; anchor = null
        if (rewriteMode) {
            if (committedText.isNotEmpty()) {
                val stale = committedText
                val (before, window) = readSnapshot(
                    stale.length +
                        EditorCompat.FALLBACK_CONTEXT_CHARS,
                )
                if (before?.endsWith(
                        stale, ignoreCase = true,
                    ) == true
                ) {
                    ed.deleteSurroundingText(stale.length)
                    if (before != null &&
                        EditorCompat.deleteAppliedVerdict(
                            before, stale, readBefore(window),
                            window,
                        ) == EditorCompat.AppliedVerdict.SWALLOWED
                    ) {
                        repeat(if (probeLag >= 3) 0 else stale.length) { ed.sendDelKey() }
                    }
                }
            }
            committedText = ""; clearPending(); return
        }
        ed.setComposingText(""); ed.finishComposingText()
        clearPending()
    }
    fun key(ch: Char) {
        consecutiveRepairs = 0
        log("KEY $ch raw='$raw' editor='${ed.text}'")
        if (ch in ".,!?;:0123456789/") {
            commitComposing(); ed.commitText(ch.toString())
            return
        }
        raw.append(ch)
        updateComposing()
    }
    fun backspace() {
        if (raw.isNotEmpty()) {
            if (!rewriteMode) {
                verifyPending(false)
                if (raw.isEmpty()) return
            }
            raw.deleteCharAt(raw.length - 1)
            if (raw.isEmpty()) {
                deleteComposing()
            } else {
                updateComposing()
            }
        } else {
            ed.deleteSurroundingText(1)
        }
    }
    fun space() {
        consecutiveRepairs = 0
        commitComposing()
        ed.commitText(" ")
    }
    fun commitComposing() {
        if (raw.isEmpty()) {
            regionStart = -1; committedText = ""; anchor = null
            return
        }
        val word = TelexEngine.composeForCommit(raw.toString())
        verifyGuard(immediate = true)
        if (!rewriteMode) verifyPending(false, immediate = true)
        if (raw.isEmpty()) {
            regionStart = -1; committedText = ""; anchor = null
            clearPending(); return
        }
        val measuredCommit = measureTail(word)
        when {
            rewriteMode -> rewrite(word)
            measuredCommit.verdict ==
                EditorCompat.MeasuredVerdict.HONORED ->
                ed.finishComposingText()
            measuredCommit.verdict ==
                EditorCompat.MeasuredVerdict.REPAIR && probeLag < 3 -> {
                rewriteMode = true
                committedText = measuredCommit.actualTail
                rewrite(word)
            }
            else -> ed.commitText(word)
        }
        raw.clear(); regionStart = -1; committedText = ""
        lastCommitAnchor = anchor
        lastCommitWord = word
        lastCommitAt = w.now
        commitGuards.add(Triple(anchor, word, w.now))
        while (commitGuards.size > 8) commitGuards.removeAt(0)
        anchor = null; clearPending()
        w.at(120) { verifyGuard() }
        w.at(320) { verifyGuard() }
    }
    fun onUpdateSelection(ns: Int, ne: Int, cs: Int, ce: Int) {
        selStart = ns; selEnd = ne
        log("sel=[$ns,$ne) cand=[$cs,$ce) region=$regionStart raw='$raw' composed='${composed()}' editor='${ed.text}'")
        if (raw.isEmpty()) return
        var finish = ComposingEchoGuard.shouldFinishComposing(
            composingRawLength = raw.length,
            composedLength = composed().length,
            knownRegionStart = regionStart,
            newSelStart = ns, newSelEnd = ne,
            candidatesStart = cs, candidatesEnd = ce,
        )
        if (!finish && cs < 0 && ns >= 0 && regionStart >= 0 &&
            ns != regionStart + composed().length
        ) {
            val before = readBefore(composed().length)
            finish = ComposingEchoGuard
                .shouldFinishWithoutCandidates(
                    composed().length, regionStart, ns, ne,
                    before?.endsWith(
                        composed(), ignoreCase = true,
                    ),
                )
        }
        if (finish) {
            val mf = measureTail(composed())
            if (mf.verdict == EditorCompat.MeasuredVerdict.HONORED ||
                (mf.verdict == EditorCompat.MeasuredVerdict.REPAIR &&
                    (regionStart < 0 ||
                        kotlin.math.abs(
                            ne - (regionStart + mf.actualTail.length),
                        ) <= 2))
            ) {
                finish = false
            }
            if (probeLag >= 3) finish = false
            if (w.now - guardRepairAt < 300) finish = false
            if (rewriteMode) finish = false
            if (mf.verdict == EditorCompat.MeasuredVerdict.UNKNOWN &&
                regionStart >= 0 &&
                kotlin.math.abs(
                    ne - (regionStart + composed().length),
                ) <= 4
            ) finish = false
        }
        if (!finish) {
            verifyPending(fromSelection = true)
            regionStart = ComposingEchoGuard.regionStartAfter(
                regionStart, cs, ce, composed().length, ns, ne,
            )
        } else {
            val word =
                TelexEngine.composeForCommit(raw.toString())
            if (!rewriteMode) verifyPending(false)
            if (raw.isNotEmpty()) {
                if (!rewriteMode && word != composed()) {
                    ed.setComposingText(word)
                }
                ed.finishComposingText()
            }
            raw.clear(); regionStart = -1; committedText = ""
            anchor = null; clearPending()
        }
    }
}

fun v69Run(
    kind: V69EditorKind, delay: Long, echoDelay: Long,
    interval: Long, context: String, keys: String,
    candidatesMode: Int = 0,
): String {
    val w = V69World()
    val ed = V69Editor(w, kind, delay, context)
    ed.echoDelay = echoDelay; ed.candidatesMode = candidatesMode
    val ime = V69Ime(w, ed); ed.ime = ime
    ime.selStart = context.length; ime.selEnd = context.length
    var t = 0L
    for (ch in keys) {
        val c = ch
        w.at(t) {
            when (c) {
                ' ' -> ime.space()
                '\b' -> ime.backspace()
                else -> ime.key(c)
            }
            if (kind == V69EditorKind.STALE_READ) {
                w.at(1) { ed.refreshStale() }
            }
        }
        t += interval
    }
    w.drain()
    return ed.text
}

val V69_PARA_RAW = "chaof anh, em ddax kieemr tra server mail " +
    "rooif. database cuar shop vaf drama ddeeuf oonr, cook vaf " +
    "welcome khoong looxi. tieengs vieetj gox dduowjc, ddawtj " +
    "maajt khaaur mowis cho office, gias hangf 150.000dd. anh " +
    "xem giups em ticket nafy nhes, caafn gaaps truowcs 9h30 " +
    "ngayf mai. dessign musse pheej keue dajaaaaa doajaaa " +
    "happy afuck "
val V69_PARA_EXPECTED = "chào anh, em đã kiểm tra server mail " +
    "rồi. database của shop và drama đều ổn, cook và welcome " +
    "không lỗi. tiếng việt gõ được, đặt mật khẩu mới cho " +
    "office, giá hàng 150.000đ. anh xem giúp em ticket này " +
    "nhé, cần gấp trước 9h30 ngày mai. design muse phệ kêu " +
    "dạaaaaa doạaaa happy afuck "

fun main() {
    var failures = 0
    var checks = 0
    fun check(name: String, cond: Boolean, extra: String = "") {
        checks++
        if (!cond) {
            failures++
            println("FAIL $name $extra")
        }
    }
    // Engine ho da chot, tung phim trung gian
    val families = mapOf(
        "cook" to "cook", "shop" to "shop", "drama" to "drama",
        "pheej" to "phệ", "keue" to "kêu",
        "dessign" to "design", "musse" to "muse",
        "dajaaaaa" to "dạaaaaa", "doajaaa" to "doạaaa",
        "welcome" to "welcome", "happy" to "happy",
        "database" to "database", "afuck" to "afuck",
        "server" to "server", "office" to "office",
    )
    for ((rawWord, expected) in families) {
        check(
            "engine $rawWord",
            TelexEngine.composeForCommit(rawWord) == expected,
            TelexEngine.composeForCommit(rawWord),
        )
    }
    // measuredRepair don vi
    fun mr(
        anchor: String?, expected: String, after: String?,
        window: Int = 200, maxTail: Int = 40,
    ) = EditorCompat.measuredRepair(
        anchor, expected, after, window, maxTail,
    )
    check(
        "mr coook tail ook",
        mr("tiếng việt co", "ok", "tiếng việt coook").let {
            it.verdict == EditorCompat.MeasuredVerdict.REPAIR &&
                it.actualTail == "ook"
        },
    )
    check(
        "mr honored",
        mr("x ", "cook", "x cook").verdict ==
            EditorCompat.MeasuredVerdict.HONORED,
    )
    check(
        "mr anchor rong",
        mr("", "cô", "coo").let {
            it.verdict == EditorCompat.MeasuredVerdict.REPAIR &&
                it.actualTail == "coo"
        },
    )
    check(
        "mr anchor mat unknown",
        mr("hello ", "cook", "cook").verdict ==
            EditorCompat.MeasuredVerdict.UNKNOWN,
    )
    check(
        "mr anchor ngan lap unknown",
        mr("o", "k", "coook").verdict ==
            EditorCompat.MeasuredVerdict.UNKNOWN,
    )

    // Doan van tron Anh-Viet: moi lop editor/timing
    var paraTotal = 0
    var paraBreaks = 0
    val byKind = mutableMapOf<String, Int>()
    for (kind in V69EditorKind.values()) {
        for (delay in listOf(0L, 30L, 80L, 150L)) {
            for (echoDelay in listOf(0L, 40L, 120L)) {
                for (interval in listOf(25L, 70L, 160L)) {
                    for (cand in listOf(0, 1)) {
                        paraTotal++
                        val text = v69Run(
                            kind, delay, echoDelay, interval,
                            "", V69_PARA_RAW, cand,
                        )
                        if (text != V69_PARA_EXPECTED) {
                            paraBreaks++
                            byKind[kind.name] =
                                (byKind[kind.name] ?: 0) + 1
                            if (paraBreaks <= 5) {
                                var i = 0
                                while (i < minOf(
                                        text.length,
                                        V69_PARA_EXPECTED.length,
                                    ) &&
                                    text[i] == V69_PARA_EXPECTED[i]
                                ) {
                                    i++
                                }
                                println(
                                    "PARA-BREAK $kind d=$delay " +
                                        "echo=$echoDelay " +
                                        "int=$interval cand=$cand " +
                                        "@$i got='" +
                                        text.substring(
                                            maxOf(0, i - 12),
                                            minOf(
                                                text.length, i + 24,
                                            ),
                                        ) + "'",
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    println(
        "paragraph total=$paraTotal breaks=$paraBreaks " +
            "byKind=$byKind",
    )

    // Xoa-go lai + cau dai khong gioi han
    for (kind in listOf(
        V69EditorKind.NORMAL, V69EditorKind.REVERT_LITERAL_ASYNC,
        V69EditorKind.SPAN_LOST_RENDER,
    )) {
        val text = v69Run(
            kind, 40, 30, 60, "",
            "tieengs vieetj cook\b\b\b\bshop server ", 0,
        )
        check(
            "delete-retype $kind",
            text == "tiếng việt shop server ", "'$text'",
        )
    }
    val longRaw = V69_PARA_RAW.repeat(4)
    val longExpected = V69_PARA_EXPECTED.repeat(4)
    for (kind in listOf(
        V69EditorKind.NORMAL, V69EditorKind.SPAN_LOST_RENDER,
        V69EditorKind.REVERT_LITERAL_ASYNC,
    )) {
        val text = v69Run(kind, 40, 30, 35, "", longRaw, 0)
        check(
            "long paragraph x4 $kind",
            text == longExpected,
            "len=${text.length} exp=${longExpected.length}",
        )
    }
    for ((kind, d, e, i) in listOf(
        listOf(V69EditorKind.NORMAL, 0L, 120L, 25L),
        listOf(V69EditorKind.STALE_READ, 0L, 0L, 70L),
        listOf(V69EditorKind.APPLY_DELAY, 150L, 0L, 70L),
        listOf(V69EditorKind.DELETE_SWALLOW, 0L, 120L, 25L),
        listOf(V69EditorKind.SPAN_LOST_TRANSFORM, 80L, 0L, 70L),
    )) {
        val text = v69Run(kind as V69EditorKind, d as Long, e as Long, i as Long, "", V69_PARA_RAW, 0)
        check(
            "scenario $kind d=$d echo=$e int=$i",
            text == V69_PARA_EXPECTED,
            "tail='${text.takeLast(60)}'",
        )
    }
    println("checks=$checks failures=$failures")
    if (failures > 0 || paraBreaks > 0) {
        kotlin.system.exitProcess(1)
    }
}
