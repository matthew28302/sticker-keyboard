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
    var runaway = false
    fun drain() {
        var events = 0
        while (queue.isNotEmpty()) {
            if (++events > 200000) {
                runaway = true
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
                        if (ctxLen >= 0 && text.length >= ctxLen) {
                            val suffix = when {
                                text.startsWith(snapText) ->
                                    text.substring(snapText.length)
                                text.length > ctxLen + t.length ->
                                    text.substring(ctxLen + t.length)
                                else -> ""
                            }
                            ime?.log("EDITOR-REVERT -> '" +
                                text.substring(0, ctxLen) +
                                revert + suffix + "'")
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
                        ime?.log("EDITOR-SNAPSHOT -> '" +
                            snap + suffix + "'")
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
    fun deleteSurroundingText(before: Int): Boolean =
        deleteSurroundingText(before, 0)
    fun deleteSurroundingText(
        before: Int, after: Int,
    ): Boolean {
        if (kind == V69EditorKind.DELETE_SWALLOW) return true
        if (kind == V69EditorKind.APPLY_DELAY) {
            w.at(delay) { applyDelete(before, after) }
            return true
        }
        applyDelete(before, after)
        return true
    }
    fun setSelection(pos: Int) {
        if (kind == V69EditorKind.APPLY_DELAY) {
            w.at(delay) { applySetSelection(pos) }
            return
        }
        applySetSelection(pos)
    }
    private fun applySetSelection(pos: Int) {
        cursor = pos.coerceIn(0, text.length)
        selStart = cursor; selEnd = cursor
        emitSelection()
    }
    // App gui tin/xoa o: text rong, span mat, echo 0,0.
    fun clearField() {
        text = ""; cursor = 0
        compStart = -1; compEnd = -1
        changed()
    }
    private fun applyDelete(before: Int, after: Int = 0) {
        val s = maxOf(0, cursor - before)
        val e = minOf(text.length, cursor + after)
        text = text.substring(0, s) + text.substring(e)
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
    fun sendForwardDelKey() = applyDelete(0, 1)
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
    // Nguoi dung cham con tro giua doan (vong 3): span
    // composing mat, con tro nhay, echo selection nhu that.
    fun tapCursor(pos: Int) {
        cursor = pos.coerceIn(0, text.length)
        compStart = -1; compEnd = -1
        changed()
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
    // Echo dong bo cua chinh lenh sua (delete/commit
    // trong guard/tombstone/edit/rewrite) khong phai
    // nhay con tro cua user: chan finish/reset trong
    // luc phat lenh sua.
    var repairDepth = 0
    inline fun <T> withRepair(block: () -> T): T {
        repairDepth++
        guardRepairAt = w.now
        try {
            return block()
        } finally {
            repairDepth--
            guardRepairAt = w.now
        }
    }
    // Xoa de sua mo hinh: editor nuot deleteSurrounding
    // (snapshot khong doi, khong lag xep hang) thi DEL/
    // FORWARD_DEL dung so ky tu, khong commit chong len
    // van ban cu thanh nhan doi lap lai.
    fun repairDelete(beforeText: String, afterText: String) {
        if (beforeText.isEmpty() && afterText.isEmpty()) {
            return
        }
        recordOwnEcho(
            maxOf(0, modelCursorPos() - beforeText.length),
        )
        val snapBefore = readBefore(
            maxOf(4096, beforeText.length + 256),
        )
        val snapAfter = ed.getTextAfterCursor(
            maxOf(4096, afterText.length + 256),
        )
        ed.deleteSurroundingText(
            beforeText.length, afterText.length,
        )
        if (appendLag == 0 && probeLag == 0 &&
            snapBefore != null &&
            readBefore(
                maxOf(4096, beforeText.length + 256),
            ) == snapBefore &&
            ed.getTextAfterCursor(
                maxOf(4096, afterText.length + 256),
            ) == snapAfter
        ) {
            repeat(beforeText.length) { ed.sendDelKey() }
            repeat(afterText.length) {
                ed.sendForwardDelKey()
            }
        }
    }
    var lastGuardVerifyAt = -10000L
    var lastCommitAnchor: String? = null
    var lastCommitWord = ""
    var lastCommitAt = 0L
    var probeLag = 0
    var appendLag = 0
    var lastKeyAfterEmpty: Boolean? = null
    class Guard(
        var anchor: String?, val word: String,
        val variants: Set<String>, val journalOffset: Int,
        val at: Long,
    ) {
        var repairs = 0
        var sightingTail = ""
        var sightingAt = 0L
        var sightingPending = false
    }
    val commitGuards = mutableListOf<Guard>()
    val journal = StringBuilder()
    // Ngu canh truoc journal (chup luc journal bat dau):
    // anchor guard/token suy tu base + journal, khong chup
    // lai tu editor da hong (cook -> anchor 'co' lam guard
    // tuong honored tren cocook).
    var journalBase: String? = null
    fun journalAnchor(): String? = journalBase?.let {
        (it + journal.toString()).takeLast(48)
    }
    // Anchor token giua doan: prefix edit guard + journal
    // chen, khong phai journal cuoi doan/anh chup tre
    // (stale snapshot cuoi doan lam measuredRepair lech,
    // token chen bi finish giua chung thanh dax).
    fun tokenAnchor(): String? = editGuard?.let {
        (it.prefix + journal.toString()).takeLast(48)
    } ?: journalAnchor()
    private var guardChainGen = 0
    private var guardRecheckGen = 0
    // Tombstone chu vua xoa: editor async hoi sinh chu
    // da xoa (kshop/kiem t) thi xoa lai theo journal.
    var tombstone = StringBuilder()
    var tombstoneAt = 0L
    var tombstoneSighting = ""
    var tombstoneSightingAt = 0L
    var tombstoneSightingCount = 0
    fun recordDeleted(ch: Char) {
        if (w.now - tombstoneAt > 2500) tombstone.clear()
        tombstone.insert(0, ch)
        if (tombstone.length > 128) {
            tombstone.delete(0, tombstone.length - 128)
        }
        tombstoneAt = w.now
        tombstoneSighting = ""
    }
    fun cancelGuards() {
        editGuard = null
        commitGuards.clear(); journal.clear()
        journalBase = null; tombstone.clear()
        tombstoneSighting = ""
        guardChainGen++; guardRecheckGen++
    }
    // Xoa xuyen bien da chot/nhay con tro: trang thai
    // token cu (rewrite/anchor/lag/pending) khong duoc ro
    // sang token sau, probe do lai tu dau.
    fun resetSession() {
        rewriteMode = false; committedText = ""
        anchor = null; clearPending(); cancelGuards()
        consecutiveRepairs = 0
        sightingExpected = ""; sightingTail = ""
        sightingStage = 0
    }
    fun resetTokenState() {
        rewriteMode = false; committedText = ""
        anchor = null; clearPending()
        consecutiveRepairs = 0
        sightingExpected = ""; sightingTail = ""
        sightingStage = 0
    }
    fun verifyTombstone(
        immediate: Boolean = false,
    ): Boolean {
        if (editGuard != null) return false
        // Dang xoa lien tuc: phan chua xoa trong editor
        // (hang doi ap dung tre) trong nhu hoi sinh, sua
        // ngay xep delete+commit vao hang doi lam token
        // sau chen sau chu stale (cshop). Cho yen 250ms.
        if (probeLag >= 1 &&
            w.now - lastBackspaceAt < 250) {
            if (tombstone.isNotEmpty()) {
                scheduleGuardRecheck()
            }
            return false
        }
        if (tombstone.isEmpty()) return false
        if (w.now - tombstoneAt > 2500) {
            tombstone.clear(); return false
        }
        val lagging = appendLag >= 1
        if (ed.getTextAfterCursor(1)?.isNotEmpty() == true) {
            // Con tro giua van ban do hang doi tre chua
            // ap dung het khong phai nhay con tro: giu
            // tombstone, do lai sau khi on dinh.
            if (appendLag >= 1 || probeLag >= 1) {
                scheduleGuardRecheck(); return false
            }
            tombstone.clear(); return false
        }
        val expected = journal.toString() + composed()
        val base = journalBase ?: ""
        val window = base.length + tombstone.length +
            expected.length + 128
        val after = readBefore(window) ?: return false
        if (base.isEmpty() && after.length >= window) {
            return false
        }
        val at = if (base.isEmpty()) {
            0
        } else {
            after.lastIndexOf(base, ignoreCase = true)
        }
        if (at < 0) return false
        val remainder = after.substring(at + base.length)
        if (remainder.equals(expected, ignoreCase = true)) {
            tombstoneSighting = ""
            return false
        }
        // Phan thua x nam truoc expected (kshop/chacook),
        // sau expected (shop tr), hoac remainder la dang
        // cat cua chu da xoa (kiem t). Separator cuoi
        // expected co the bi editor an mat.
        val core = expected.trimEnd(' ')
        val x = when {
            expected.isNotEmpty() && remainder.endsWith(
                expected, ignoreCase = true,
            ) -> remainder.dropLast(expected.length)
            core.isNotEmpty() && remainder.endsWith(
                core, ignoreCase = true,
            ) -> remainder.dropLast(core.length)
            expected.isNotEmpty() && remainder.startsWith(
                expected, ignoreCase = true,
            ) -> remainder.drop(expected.length)
            core.isNotEmpty() && remainder.startsWith(
                core, ignoreCase = true,
            ) -> remainder.drop(core.length)
            else -> {
                // Phan thua nam giua journal va token moi
                // (chao anh cookshop): diff tien to/hau to
                // chung, phan giua expected rong + x la
                // chu da xoa thi x la hoi sinh.
                var pre = 0
                while (pre < minOf(
                        remainder.length, expected.length,
                    ) && remainder[pre].equals(
                        expected[pre], ignoreCase = true,
                    )
                ) {
                    pre++
                }
                var suf = 0
                while (suf < minOf(
                        remainder.length - pre,
                        expected.length - pre,
                    ) && remainder[
                        remainder.length - 1 - suf
                    ].equals(
                        expected[expected.length - 1 - suf],
                        ignoreCase = true,
                    )
                ) {
                    suf++
                }
                val expMid = expected.substring(
                    pre, expected.length - suf,
                )
                val mid = remainder.substring(
                    pre, remainder.length - suf,
                )
                if ((expMid.isEmpty() && pre + suf > 0) ||
                    (pre > 0 && mid.isNotEmpty() &&
                        EditorCompat.isDeletedResurrection(
                            tombstone.toString(), mid,
                        ))
                ) {
                    // Editor ghi de token moi bang dang
                    // cua chu vua xoa sau tien to journal
                    // chung (chao anh co thay shop): phan
                    // giua la hoi sinh, dung lai expected.
                    mid
                } else {
                    remainder
                }
            }
        }
        val deleted = tombstone.toString()
        log("TOMB-CHECK remainder='$remainder' expected='$expected' x='$x' deleted='$deleted' base='$base' lag=$lagging sight='$tombstoneSighting' at=$tombstoneSightingAt count=$tombstoneSightingCount")
        val xIsResurrection =
            EditorCompat.isDeletedResurrection(deleted, x) ||
                (x.isNotEmpty() &&
                    deleted.contains(x, ignoreCase = true)) ||
                // Trung lap tien to token vua chot
                // (khkhong/coocook) sau xoa xuyen bien.
                (x.length >= 2 && core.startsWith(
                    x, ignoreCase = true,
                )) ||
                // Trung lap mot ky tu dau token vua chot
                // (ccook): remainder = x + expected.
                (x.length == 1 && core.startsWith(
                    x, ignoreCase = true,
                ) && remainder.equals(
                    x + expected, ignoreCase = true,
                ))
        if (!xIsResurrection) return false
        val suffixProven = x.length >= 2 &&
            core.isNotEmpty() &&
            (remainder.endsWith(core, ignoreCase = true) ||
                remainder.startsWith(
                    core, ignoreCase = true,
                ))
        // Lag doc/ap dung: chi sua khi hai lan do on dinh
        // cach nhau 150ms, anh chup tre don le khong du.
        // Ba lan do cung phan thua on dinh trong >=200ms
        // la chung minh hang doi editor da dung, sua ngay
        // khong cho 700ms (timer recheck co the bi gen
        // moi vo hieu hoa truoc khi sighting chin).
        val sightingStable = tombstoneSighting == x &&
            tombstoneSightingCount >= 3 &&
            w.now - tombstoneSightingAt >= 200
        if (lagging &&
            !(tombstoneSighting == x &&
                (w.now - tombstoneSightingAt >= 700 || sightingStable))
        ) {
            if (tombstoneSighting != x) {
                tombstoneSighting = x
                tombstoneSightingAt = w.now
                tombstoneSightingCount = 1
            } else {
                tombstoneSightingCount++
            }
            scheduleGuardRecheck()
            return false
        }
        if (!immediate && !suffixProven &&
            !(tombstoneSighting == x &&
                w.now - tombstoneSightingAt >= 150)
        ) {
            if (tombstoneSighting != x) {
                tombstoneSighting = x
                tombstoneSightingAt = w.now
            }
            scheduleGuardRecheck()
            return false
        }
        log(
            "TOMBSTONE x='$x' remainder='$remainder' " +
                "expected='$expected'",
        )
        withRepair {
            repairDelete(remainder, "")
            if (expected.isNotEmpty()) {
                ed.commitText(expected)
            }
        }
        tombstoneSighting = ""
        guardRepairAt = w.now
        if (raw.isNotEmpty()) {
            rewriteMode = true
            committedText = composed()
        }
        scheduleGuardRecheck()
        return true
    }
    // v6.9 vong 4 edit guard: nhay con tro sua giua doan
    // thi giu mo hinh van ban ky vong (prefix truoc con
    // tro luc nhay + journal chen sau nhay + token dang
    // go + tail sau con tro). Editor async revert/
    // snapshot/ap dung tre ghi de/teleport con tro sau
    // nhay thi dung lai dung mo hinh + vi tri con tro,
    // thay vi huy guard roi mat/cut/nhan doi duoi.
    class EditGuard(
        var prefix: String, var tail: String,
        val at: Long,
    ) {
        var repairs = 0
        var sightingKey = ""
        var sightingAt = 0L
        var endTapSuspect = false
        var lastRepairBefore = "\u0000"
        var lastRepairAfter = "\u0000"
        var capturedRawOpen = false
    }
    var editGuard: EditGuard? = null
    // v6.9 vong 5 send guard: lenh editor hen truoc luc
    // gui/xoa o (revert/snapshot/ap dung tre) ban sau o
    // trong hoi chu cu truoc journal moi. Giu dang hoi
    // sinh cua model da gui, chi xoa khi phan thua dung
    // variant + journal/composed moi on dinh.
    var sentVariants: Set<String> = emptySet()
    var sentAnchorVariants: Set<String> = emptySet()
    var sentModelLength = 0
    var sentAt = -10000L
    var sentRepairs = 0
    var sentSighting = ""
    var sentSightingAt = 0L
    var sentRepairKey = ""
    private var sentGen = 0
    // v6.9 vong 7 journal model guard: mo hinh journal
    // la nguon dung khi con tro cuoi van ban, nhu edit
    // guard giua doan. Revert/snapshot garble mot doan
    // (cook shop -> cookcookop) ma guard tung tu khong
    // dinh danh duoc thi dung lai dung model sau on
    // dinh, thay vi de garble vinh vien.
    var modelSighting = ""
    var modelSightingAt = 0L
    var modelRepairs = 0
    var modelRepairKey = ""
    var lastJournalAt = -10000L
    private var pendingClearGen = 0
    fun schedulePendingClear() {
        val oldModel = editGuard?.let {
            it.prefix + journal.toString() + composed() +
                it.tail
        } ?: ((journalBase ?: "") + journal.toString() +
            composed())
        if (oldModel.isBlank()) return
        val oldJournalLen = journal.length
        val oldJournal = journal.toString()
        val gen = ++pendingClearGen
        val guardGen = guardRecheckGen
        w.at(900) {
            if (gen != pendingClearGen) return@at
            // Journal da bi huy/thay the (gui tin that da
            // discard, nhay con tro): snapshot cu khong
            // con dinh danh journal hien tai.
            if (guardGen != guardRecheckGen) return@at
            // Journal khong con tien to journal luc hen
            // (da xoa xuyen bien roi go tu moi): tach
            // journal theo do dai cu se cat mat chu dau
            // tu moi (shop -> hop).
            if (!journal.toString().startsWith(oldJournal)) {
                return@at
            }
            // Hang doi ap dung xong van ban dung model cu:
            // o trong chi la tam thoi, khong gui tin.
            if (ed.text == oldModel) return@at
            val editorNow = ed.text
            // Editor da bat kip model cu (ke ca go tiep
            // sau model) la o trong tam thoi, khong phai
            // gui tin: dang hoi sinh chi khi editor trong
            // hoac ngan hon/bang model cu dang hoan/cat.
            if (editorNow.startsWith(oldModel) ||
                oldModel.trimEnd().isNotEmpty() &&
                editorNow.startsWith(oldModel.trimEnd())
            ) {
                return@at
            }
            // Token dang mo luc hen co the bien doi sau do
            // (em d -> em da) nen editor khong con tien to
            // oldModel du o chua tung bi xoa that: editor
            // khop model hien tai (dang bat kip, dung bang,
            // hoac da go tiep sau model) thi khong co bang
            // chung gui/xoa o, tuyet doi khong cat journal
            // theo do dai cu (mat em trong em da mail).
            // Gui that + go tin moi: editor chi bang phan
            // journal sau oldJournal, khong khop model day
            // du, nen van tach duoc o duoi.
            val currentModel = editGuard?.let {
                it.prefix + journal.toString() + composed() +
                    it.tail
            } ?: ((journalBase ?: "") + journal.toString() +
                composed())
            if (editorNow.isNotEmpty() &&
                currentModel.isNotEmpty() &&
                (currentModel.startsWith(editorNow) ||
                    editorNow.startsWith(currentModel) ||
                    currentModel.trimEnd().isNotEmpty() &&
                    editorNow.startsWith(
                        currentModel.trimEnd(),
                    ) ||
                    EditorCompat.isRevertFormOf(
                        editorNow, currentModel,
                    ))
            ) {
                return@at
            }
            val stillClear = editorNow.isEmpty() ||
                editorNow in sentVariants ||
                (editorNow.length <= oldModel.length &&
                    EditorCompat.isRevertFormOf(
                        editorNow, oldModel,
                    ))
            if (!stillClear && journal.length <= oldJournalLen &&
                raw.isEmpty()
            ) {
                return@at
            }
            // Gui tin that: capture model cu lam send
            // guard, tach phan journal go sau luc gui
            // (neu user da go tin moi trong luc cho).
            val newJournal = if (
                journal.length > oldJournalLen
            ) {
                journal.substring(oldJournalLen)
            } else {
                ""
            }
            captureSentGuard(oldModel, force = true)
            cancelGuards()
            if (newJournal.isNotEmpty()) {
                journal.append(newJournal)
                journalBase = ""
            }
            scheduleGuardRecheck()
        }
    }
    // Xoa xuyen bien roi go token moi: lenh xoa xep hang
    // ap dung sau khi token moi mo lam editor trong tam
    // thoi, discard-on-empty khong duoc giet token moi.
    var lastBackspaceAt = -10000L
    var tokenStartedAt = -10000L
    fun recentDeleteToken(): Boolean =
        tokenStartedAt > lastBackspaceAt &&
            w.now - lastBackspaceAt < 1500
    // Chup mo hinh edit guard truoc khi huy journal:
    // intent = journalBase + journal + composed, chia
    // tai vi tri con tro nhay. Anh chup editor co the
    // tre/chua ap dung (stale/apply-delay) nen khong lay
    // before/after lam mo hinh khi lech intent; chi nhan
    // intent khi hau to cua no khop phan sau con tro doc
    // duoc (hoac phan sau la tien to cua hau to intent
    // khi lenh chua ap dung het). Khong kiem chung duoc
    // thi doc tuoi before/after khi khong lag, con lag
    // thi bo edit guard thay vi mo hinh sai gay mat chu.
    fun captureEditGuard(
        cursorPos: Int,
        forceIntent: Boolean = false,
    ): EditGuard? {
        val rawOpenAtCapture = raw.isNotEmpty()
        val after = ed.getTextAfterCursor(4096) ?: return null
        if (after.isEmpty() && !forceIntent) return null
        val before = readBefore(4096)
        val intent = (journalBase ?: "") +
            journal.toString() + composed()
        if (cursorPos in 0..intent.length &&
            intent.isNotEmpty()
        ) {
            val prefix = intent.substring(0, cursorPos)
            val tail = intent.substring(cursorPos)
            // v6.9 vong 7: editor da hoan token dang mo
            // truoc luc cham (anh dd thay anh đ, snapshot
            // cat tail) thi after/before la dang hoan cua
            // tail/prefix intent, mo hinh intent van dung.
            // Lay anh chup literal lam tail thi chu hoan
            // thanh van ban vinh vien.
            val tailOk = tail == after ||
                tail.startsWith(after) ||
                after.startsWith(tail) ||
                EditorCompat.isRevertFormOf(after, tail) ||
                EditorCompat.isRevertFormOf(tail, after)
            val prefixOk = before == null ||
                before.startsWith(prefix) ||
                prefix.startsWith(before) ||
                before.endsWith(prefix) ||
                EditorCompat.isRevertFormOf(before, prefix) ||
                (prefix.isNotEmpty() &&
                    before.endsWith(
                        prefix.takeLast(
                            minOf(prefix.length, 16),
                        ),
                    ))
            // Token chen giua doan truoc khi echo cham toi
            // nam cuoi journal nhung giua van ban that:
            // before = prefix + token chen, after = tail
            // bo token chen o cuoi. Mo hinh dung la diem
            // chia that before/after, khong phai intent.
            if (before != null && before.startsWith(prefix) &&
                before.length > prefix.length
            ) {
                val extra = before.substring(prefix.length)
                if (tail.endsWith(extra) &&
                    after == tail.dropLast(extra.length) &&
                    after.isNotEmpty()
                ) {
                    return EditGuard(before, after, w.now).also { it.capturedRawOpen = rawOpenAtCapture }
                }
            }
            if (tailOk && prefixOk && tail.isNotEmpty()) {
                return EditGuard(prefix, tail, w.now).also { it.capturedRawOpen = rawOpenAtCapture }
            }
            // Nhay con tro da chung minh o caller ma anh
            // chup editor garble do hang doi ap dung tre:
            // mo hinh intent chia tai diem suy ra van la
            // nguon dung duy nhat, bo guard thi lenh xep
            // hang garble khong con gi dung lai.
            if (forceIntent && tail.isNotEmpty()) {
                return EditGuard(prefix, tail, w.now).also { it.capturedRawOpen = rawOpenAtCapture }
            }
        }
        if (appendLag == 0 && before != null &&
            (before.isEmpty() ||
                before.last() in " \n.,!?;:") &&
            after.firstOrNull()?.isLetter() == true
        ) {
            return EditGuard(before, after, w.now).also { it.capturedRawOpen = rawOpenAtCapture }
        }
        return null
    }
    fun editGuardMismatch(): Boolean {
        val eg = editGuard ?: return false
        val expectedBefore = eg.prefix + journal.toString() +
            composed()
        val before = readBefore(
            maxOf(4096, expectedBefore.length + 256),
        ) ?: return false
        val after = ed.getTextAfterCursor(
            maxOf(4096, eg.tail.length + 256),
        ) ?: return false
        return before != expectedBefore || after != eg.tail
    }
    fun assignEditGuard(eg: EditGuard?) {
        log("ASSIGN-EG prefix='${eg?.prefix}' tail='${eg?.tail}'")
        editGuard = eg
        if (eg != null) {
            if (!(pendingTapPos == 0 &&
                    eg.prefix.isEmpty())
            ) {
                pendingTapPos = -1
            }
            recordModelSnap()
            scheduleGuardRecheck()
        }
    }
    // v6.9 vong 8: echo ledger + model history + late
    // tap recovery. Echo cham con tro den muon (echo >=
    // interval, snapshot/revert teleport keo con tro ve
    // cuoi truoc phim chen) lam token chen nam sai cho
    // trong model du editor/model deu biet van ban dung.
    // Phan biet echo cham that voi echo cu cua chinh
    // minh (commit/stage/repair) bang ledger hinh hoc
    // echo du kien: echo khop ledger la cua minh, echo
    // la (khong khop) tai vi tri trong van ban la cham/
    // teleport ngoai. Model history giu van ban truoc
    // phan chen gan nhat; echo cham la thi dua phan chen
    // ve dung diem cham trong model cu, dung lai editor.
    val echoLedger = mutableMapOf<String, Int>()
    val echoLedgerAt = mutableMapOf<String, Long>()
    fun recordOwnEcho(ns: Int, cs: Int = -1, ce: Int = -1) {
        if (ns < 0) return
        val key = "$ns|$cs|$ce"
        echoLedger[key] = (echoLedger[key] ?: 0) + 1
        echoLedgerAt[key] = w.now
        if (echoLedger.size > 256) {
            val old = echoLedgerAt.entries
                .sortedBy { it.value }.take(64)
            for ((k, _) in old) {
                echoLedger.remove(k); echoLedgerAt.remove(k)
            }
        }
    }
    fun consumeOwnEcho(ns: Int, cs: Int, ce: Int): Boolean {
        val key = "$ns|$cs|$ce"
        val count = echoLedger[key] ?: 0
        if (count <= 0) return false
        if (w.now - (echoLedgerAt[key] ?: 0L) > 4000) {
            echoLedger.remove(key); echoLedgerAt.remove(key)
            return false
        }
        if (count == 1) {
            echoLedger.remove(key); echoLedgerAt.remove(key)
        } else {
            echoLedger[key] = count - 1
        }
        return true
    }
    fun modelCursorPos(): Int {
        val eg = editGuard
        return if (eg != null) {
            eg.prefix.length + journal.length +
                composed().length
        } else {
            (journalBase?.length ?: 0) + journal.length +
                composed().length
        }
    }
    fun fullModelText(): String {
        val eg = editGuard
        return if (eg != null) {
            eg.prefix + journal.toString() + composed() +
                eg.tail
        } else {
            (journalBase ?: "") + journal.toString() +
                composed()
        }
    }
    class ModelSnap(
        val at: Long, val full: String, val keySeq: Int,
    )
    val modelHistory = mutableListOf<ModelSnap>()
    fun recordModelSnap() {
        val full = fullModelText()
        if (full.isEmpty() || full.length > 512) return
        if (modelHistory.lastOrNull()?.full == full) return
        modelHistory.add(ModelSnap(w.now, full, keySeq))
        while (modelHistory.size > 32) {
            modelHistory.removeAt(0)
        }
    }
    // Cham lai khi raw rong: chia lai edit guard tai
    // diem cham theo model (ke ca doc tre lam before/
    // after lech, double-tap stale), journal chen cu
    // nhap vao prefix. Teleport ve cuoi khi capture luc
    // raw dang mo + van ban garble thi giu diem chia cu.
    fun tryEditGuardResplit(ns: Int): Boolean {
        val eg = editGuard ?: return false
        if (raw.isNotEmpty() || ns < 0) return false
        val full = eg.prefix + journal.toString() + eg.tail
        if (ns > full.length) return false
        val expBeforeLen = eg.prefix.length + journal.length
        if (ns == expBeforeLen) return false
        if (ns > 0 && ns < full.length &&
            full[ns - 1] !in " \n.,!?;:"
        ) {
            return false
        }
        if (ns == full.length && eg.tail.isNotEmpty()) {
            val before = readBefore(4096) ?: ""
            val after = ed.getTextAfterCursor(4096) ?: ""
            val intact = before + after == full
            if (eg.capturedRawOpen &&
                journal.isEmpty() &&
                w.now - eg.at < 2000 ||
                !intact && journal.isEmpty() &&
                w.now - eg.at < 2000
            ) {
                // Teleport snapshot/revert, khong phai
                // cham cuoi: giu model, dua con tro ve.
                withRepair {
                    ed.setSelection(expBeforeLen)
                }
                recordOwnEcho(expBeforeLen)
                return true
            }
            if (!intact) return false
        }
        val beforeNow = readBefore(4096) ?: ""
        val afterNow = ed.getTextAfterCursor(4096) ?: ""
        if ((beforeNow.length != ns &&
                afterNow.length != full.length - ns) ||
            (ns > 0 && beforeNow.length == ns &&
                beforeNow != full.substring(0, ns) &&
                !(journal.isNotEmpty() &&
                    beforeNow.length + afterNow.length <=
                    full.length + 1))
        ) {
            return false
        }
        log("EG-RESPLIT ns=$ns full='$full' journal='$journal'")
        val keepPrefix = full.substring(0, ns)
        val keepTail = full.substring(ns)
        journal.clear(); commitGuards.clear()
        journalBase = null; tombstone.clear()
        editGuard = EditGuard(keepPrefix, keepTail, w.now)
        pendingTapPos = -1
        recordModelSnap()
        scheduleGuardRecheck()
        return true
    }
    var pendingTapPos = -1
    var pendingTapAt = 0L
    var pendingTapKeySeq = 0
    var keySeq = 0
    fun notePendingTap(ns: Int) {
        if (ns < 0) return
        if (ns == 0 &&
            (editGuard?.prefix?.isNotEmpty() == true ||
                (raw.isNotEmpty() &&
                    editGuard?.prefix?.isNotEmpty() != false))
        ) {
            return
        }
        val full = fullModelText()
        if (ns > full.length) return
        if (ns > 0 && full[ns - 1] !in " \n.,!?;:") {
            return
        }
        if (pendingTapPos >= 0 &&
            w.now - pendingTapAt < 350 &&
            kotlin.math.abs(ns - pendingTapPos) <= 4
        ) {
            return
        }
        pendingTapPos = ns
        pendingTapAt = w.now
        pendingTapKeySeq = keySeq
        val at = w.now
        w.at(350) {
            if (pendingTapPos == ns &&
                pendingTapAt == at
            ) {
                applyPendingTap()
            }
        }
    }
    fun applyPendingTap() {
        val ns = pendingTapPos
        if (ns < 0) return
        if (w.now - pendingTapAt > 2500 ||
            keySeq - pendingTapKeySeq > 10
        ) {
            pendingTapPos = -1; return
        }
        if (tryLateTapRecovery(ns, pendingTapAt)) {
            pendingTapPos = -1
        }
    }
    fun tryLateTapRecovery(
        ns: Int, pendingAt: Long = -1L,
    ): Boolean {
        if (ns < 0) return false
        val currentFull = fullModelText()
        if (currentFull.isEmpty() ||
            currentFull.length > 512
        ) {
            return false
        }
        val journalComposed = journal.toString() +
            composed()
        if (journalComposed.isEmpty() &&
            editGuard == null
        ) {
            return false
        }
        // Edit guard tail rong = dang go cuoi van ban
        // theo model, segment da dung cho.
        if (editGuard != null &&
            editGuard!!.tail.isEmpty()
        ) {
            return false
        }
        // Con tro that dang o ns (echo cham vua toi,
        // chua go chen): capture/resplit xu ly, recovery
        // chi cho echo cham den sau khi da go chen o
        // cho khac (con tro khong con o ns).
        val afterNow = ed.getTextAfterCursor(4096) ?: ""
        if (ns <= currentFull.length &&
            afterNow == currentFull.substring(ns)
        ) {
            return false
        }
        for (snap in modelHistory.asReversed()) {
            if (w.now - snap.at > 2500) continue
            if (pendingAt >= 0 &&
                (snap.at > pendingAt + 200 ||
                    snap.keySeq < pendingTapKeySeq - 6 ||
                    snap.keySeq > pendingTapKeySeq + 1 ||
                    (ns == 0 &&
                        snap.keySeq < pendingTapKeySeq - 3))
            ) {
                continue
            }
            val base = snap.full
            if (base == currentFull ||
                (ns > base.length &&
                    snap.keySeq < pendingTapKeySeq - 1) ||
                base.none { it in " \n" } ||
                (ns == 0 && base.length < 8)
            ) {
                continue
            }
            // Phan chen = doan duy nhat xoa khoi current
            // thi ra base (tien to/hau to chung).
            var pre = 0
            while (pre < minOf(
                    base.length, currentFull.length,
                ) && base[pre] == currentFull[pre]
            ) {
                pre++
            }
            var suf = 0
            while (suf < minOf(
                    base.length - pre,
                    currentFull.length - pre,
                ) && base[base.length - 1 - suf] ==
                currentFull[currentFull.length - 1 - suf]
            ) {
                suf++
            }
            if (pre + suf < base.length) continue
            val segment = currentFull.substring(
                pre, currentFull.length - suf,
            )
            if (segment.isEmpty() ||
                segment.length > 32 ||
                !segment.first().isLetterOrDigit() ||
                pre == ns ||
                (ns in 1 until base.length &&
                    base[ns - 1] !in " \n.,!?;:")
            ) {
                continue
            }
            // Segment la token/journal nguyen ven da
            // chot (ket thuc separator), hoac tach raw
            // cu/chen (comp ket thuc segment, base ket
            // thuc phan comp cu). Segment cat giua token
            // dang go (x/a cua ddax) khong phai phan chen.
            val compNow = composed()
            val rawSplit = raw.isNotEmpty() &&
                compNow.length > segment.length &&
                segment.length >= 2 &&
                pre - ns >= 3 &&
                compNow.endsWith(segment) &&
                base.endsWith(
                    compNow.dropLast(segment.length),
                ) &&
                raw.length > segment.length &&
                TelexEngine.compose(
                    raw.toString()
                        .dropLast(segment.length),
                ) == compNow.dropLast(segment.length) &&
                compNow.dropLast(segment.length)
                    .any { it.code > 127 }
            if (!segment.last().isWhitespace() &&
                segment.last() !in ".,!?;:" &&
                !rawSplit
            ) {
                continue
            }
            if (pre > 0 &&
                currentFull[pre - 1] !in " \n.,!?;:" &&
                !rawSplit &&
                !(segment.length in 3..4 &&
                    base.lastOrNull()?.let { it.code > 127 } ==
                    true)
            ) {
                continue
            }
            if (pendingAt >= 0 && !rawSplit &&
                ns < base.length && pre - ns < 8 &&
                !(pre - ns >= 3 && segment.length in 3..4 &&
                    base.lastOrNull()?.let { it.code > 127 } ==
                    true)
            ) {
                continue
            }
            if (!journalComposed.endsWith(segment) &&
                !currentFull.endsWith(segment)
            ) {
                continue
            }
            // Segment la nguyen token dang mo (dd -> đ)
            // la token cu truoc cham, khong phai phan
            // chen sau cham.
            if (raw.isNotEmpty() &&
                segment == composed()
            ) {
                continue
            }
            // Phan chen phai la token/journal gan nhat,
            // khong phai toan bo van ban tu dau o.
            if (segment.length >= journalComposed.length &&
                editGuard == null &&
                journalBase.isNullOrEmpty() &&
                base.length < segment.length
            ) {
                continue
            }
            val splitAt = minOf(ns, base.length)
            val newPrefix = base.substring(0, splitAt)
            val newTail = base.substring(splitAt)
            val comp = composed()
            var newJournal = segment
            var newRaw = raw.toString()
            if (raw.isNotEmpty() && comp.isNotEmpty() &&
                segment.endsWith(comp)
            ) {
                newJournal = segment.dropLast(comp.length)
            } else if (raw.isNotEmpty() &&
                comp.endsWith(segment) &&
                segment.length < comp.length
            ) {
                // Raw cu + token chen gop mot token
                // (dd + em -> dem): tach raw chen ra,
                // phan cu nam trong tail cua base.
                newJournal = ""
                newRaw = raw.toString()
                    .takeLast(segment.length)
            } else if (raw.isNotEmpty()) {
                continue
            }
            log(
                "LATE-TAP ns=$ns base='$base' " +
                    "segment='$segment' pre=$pre",
            )
            val before = readBefore(4096) ?: ""
            val after = ed.getTextAfterCursor(4096) ?: ""
            journal.clear(); journal.append(newJournal)
            commitGuards.clear(); journalBase = null
            tombstone.clear()
            raw.clear(); raw.append(newRaw)
            val newComposed = composed()
            editGuard = EditGuard(newPrefix, newTail, w.now)
            val repaired = newPrefix + newJournal +
                newComposed + newTail
            withRepair {
                repairDelete(before, after)
                ed.commitText(repaired)
                ed.setSelection(
                    newPrefix.length + newJournal.length +
                        newComposed.length,
                )
            }
            recordOwnEcho(repaired.length)
            recordOwnEcho(
                newPrefix.length + newJournal.length +
                    newComposed.length,
            )
            if (raw.isNotEmpty()) {
                rewriteMode = true
                committedText = newComposed
                regionStart = newPrefix.length +
                    newJournal.length
            } else {
                committedText = ""
                regionStart = -1
            }
            anchor = null; clearPending()
            recordModelSnap()
            scheduleGuardRecheck()
            return true
        }
        return false
    }
    fun verifyEditGuard(): Boolean {
        val eg = editGuard ?: return false
        if (w.now - eg.at > 6000 || eg.repairs >= 8) {
            editGuard = null; return false
        }
        val expectedBefore = eg.prefix + journal.toString() +
            composed()
        val expectedAfter = eg.tail
        val before = readBefore(
            maxOf(4096, expectedBefore.length + 256),
        ) ?: return false
        val after = ed.getTextAfterCursor(
            maxOf(4096, expectedAfter.length + 256),
        ) ?: return false
        if (before == expectedBefore &&
            after == expectedAfter
        ) {
            eg.sightingKey = ""
            return false
        }
        // v6.9 vong 8: da sua tren dung anh chup nay,
        // before doc tre khong doi + after da dung tail
        // thi khong sua lai (double-tap stale nhan doi).
        if (before == eg.lastRepairBefore &&
            (after == eg.lastRepairAfter ||
                after == expectedAfter)
        ) {
            return false
        }
        if (before.isEmpty() && after.isEmpty()) {
            // Gui/xoa o: khong hoi chu vao o trong, nhung
            // lenh hen truoc gui ban sau thi send guard
            // xoa phan hoi sinh.
            captureSentGuard(expectedBefore + expectedAfter)
            editGuard = null; cancelGuards()
            if (raw.isNotEmpty()) discard()
            return false
        }
        if (before + after ==
            expectedBefore + expectedAfter
        ) {
            // Van ban nguyen, con tro lech diem chia:
            // - after == tail ky vong ma before lech:
            //   lenh xoa/chen xep hang chua ap dung het,
            //   khong phai cham lai, giu mo hinh.
            // - raw dang mo + sau con tro trong: editor
            //   teleport (snapshot/revert) keo con tro ve
            //   cuoi, dua con tro ve diem mo hinh, giu
            //   raw go tiep dung cho. Cham giua doan raw
            //   mo thi after con chu, jumpAtKey xu ly.
            if (after == expectedAfter ||
                (w.now - lastBackspaceAt < 700 &&
                    before.length < expectedBefore.length)
            ) {
                // Xoa xep hang dang ap dung dan: diem chia
                // lui dan ve diem mo hinh, khong chup lai
                // diem chia giua chung mat khoang trang.
                scheduleGuardRecheck()
                return false
            }
            if ((raw.isNotEmpty() ||
                    (eg.capturedRawOpen &&
                        journal.isEmpty() &&
                        w.now - eg.at < 2000)) &&
                after.isEmpty() &&
                expectedAfter.isNotEmpty()
            ) {
                // Teleport snapshot sau cham raw mo: giu
                // diem chia, dua con tro ve model.
                withRepair {
                    ed.setSelection(expectedBefore.length)
                }
                recordOwnEcho(expectedBefore.length)
                eg.sightingKey = ""
                return false
            }
            // Cham con tro cho khac, van ban nguyen: chup
            // lai diem chia, journal cu khong con dung vi
            // tri nen huy guard token, giu edit guard moi.
            // v6.9 vong 7: cham ve cuoi (tail rong) van
            // giu mo hinh toan van ban: teleport snapshot
            // keo con tro ve cuoi trong nhu cham cuoi,
            // lenh snapshot hen truoc ban sau xoa phan
            // chen, bo guard thi khong con gi dung lai.
            val keepPrefix = before
            val keepTail = after
            cancelGuards()
            editGuard = EditGuard(keepPrefix, keepTail, w.now)
            scheduleGuardRecheck()
            return false
        }
        // Doc tre + cham lai trong tail: before la
        // snapshot diem mo hinh cu, after la hau to cua
        // tail (con tro da cham sang phai trong tail).
        // Diem chia moi suy tu mo hinh + after, khong
        // sua nguoc token chen ve diem cu.
        if (raw.isEmpty() && before == expectedBefore &&
            after.isNotEmpty() &&
            after.length < expectedAfter.length &&
            expectedAfter.endsWith(after)
        ) {
            val moved = expectedAfter.dropLast(after.length)
            val keepPrefix = expectedBefore + moved
            val keepTail = after
            cancelGuards()
            editGuard = EditGuard(keepPrefix, keepTail, w.now)
            scheduleGuardRecheck()
            return false
        }
        // Cham ve cuoi doan/doc tre: raw rong, sau con
        // tro trong, before la snapshot diem mo hinh cu
        // ma tail con chu. Go tiep o cuoi doan, khong
        // sua nguoc token ve diem chen cu.
        // Cham ve cuoi doan ma echo/doc tre chua toi:
        // raw rong, sau con tro trong, before la snapshot
        // diem mo hinh cu. Danh dau nghi cham cuoi, chi
        // sua mo hinh khi tail that su mat khoi van ban
        // (editor cat chu), tail con trong before thi
        // token go o cuoi la dung y user.
        if (raw.isEmpty() && after.isEmpty() &&
            before == expectedBefore &&
            expectedAfter.isNotEmpty()
        ) {
            if (!eg.endTapSuspect) {
                eg.endTapSuspect = true
                return false
            }
        }
        if (after.isEmpty() &&
            expectedAfter.isNotEmpty() &&
            before == eg.prefix + expectedAfter +
                journal.toString() + composed()
        ) {
            // Token chen sau khi cham ve cuoi doan nam
            // sau tail trong editor that (doc tre luc
            // cham lam before giong diem mo hinh cu):
            // van ban dung thu tu prefix+tail+token,
            // khong sua nguoc token ve diem chen cu.
            // Giu mo hinh toan van ban (tail rong) de
            // lenh hen truoc ban sau van dung lai duoc.
            val keepFull = before
            cancelGuards()
            editGuard = EditGuard(keepFull, "", w.now)
            scheduleGuardRecheck()
            return false
        }
                // Dan/chen ngoai ban phim tai con tro: phan chen
        // khong phai ban sao cua van ban ky vong thi nhan
        // lam van ban moi, khong sua nguoc lai.
        if (before.startsWith(expectedBefore) &&
            after == expectedAfter
        ) {
            val extra = before.substring(
                expectedBefore.length,
            )
            val expectedFull = expectedBefore + expectedAfter
            if (extra.trim().isNotEmpty() &&
                !expectedFull.contains(extra.trim()) &&
                w.now - lastBackspaceAt >= 700 &&
                !(selStart >= 0 &&
                    before.length > selStart + 2) &&
                before !in sentVariants &&
                !EditorCompat.isDeletedResurrection(
                    tombstone.toString(), extra,
                )
            ) {
                val keepPrefix = before
                val keepTail = after
                cancelGuards()
                editGuard = EditGuard(
                    keepPrefix, keepTail, w.now,
                )
                return false
            }
        }
        // v6.9 vong 7: editor ghi de da chung minh (van
        // ban hien tai dung bang prefix+tail mat phan
        // chen, hoac dang hoan/cat cua prefix+tail, phan
        // chen journal/token bien mat) va khong lag ap
        // dung: sua ngay truoc phim tiep theo, cho sighting
        // thi phim sau chen vao van ban da ghi de va
        // probe/rewrite pha tail. Lag ap dung thi anh chup
        // chua phai trang thai cuoi, van cho on dinh.
        // Chi phan chen da chot (journal) mat moi la ghi
        // de: token dang go chua hien trong editor luc
        // phim dau chen giua doan cung cho editorFull
        // bang baseFull, khong phai overwrite.
        val inserted = journal.toString()
        val editorFull = before + after
        val baseFull = eg.prefix + eg.tail
        val provenOverwrite = appendLag == 0 &&
            inserted.isNotEmpty() &&
            editorFull != expectedBefore + expectedAfter &&
            (editorFull == baseFull ||
                EditorCompat.isPlainEquivalent(
                    editorFull, baseFull,
                ) ||
                EditorCompat.isRevertFormOf(editorFull, baseFull) ||
                (editorFull.length >= 2 &&
                    baseFull.startsWith(editorFull)))
        if (provenOverwrite) {
            log(
                "EDITGUARD-IMMEDIATE before='$before' " +
                    "after='$after' expBefore='$expectedBefore' " +
                    "expAfter='$expectedAfter'",
            )
            withRepair {
                repairDelete(before, after)
                ed.commitText(expectedBefore + expectedAfter)
                ed.setSelection(expectedBefore.length)
                recordOwnEcho(
                    expectedBefore.length +
                        expectedAfter.length,
                )
                recordOwnEcho(expectedBefore.length)
            }
            eg.repairs++
            eg.sightingKey = ""
            eg.lastRepairBefore = before
            eg.lastRepairAfter = after
            guardRepairAt = w.now
            if (raw.isNotEmpty()) {
                rewriteMode = true
                committedText = composed()
            }
            scheduleGuardRecheck()
            return true
        }
        // Chi sua khi anh chup on dinh 150ms: hang doi ap
        // dung tre con dang chay thi anh chup doi lien
        // tuc, sua som theo anh chup giua chung lai bi
        // lenh xep hang sau ghi de. On dinh roi sua mot
        // lan dung mo hinh; lenh cu xep truoc lenh sua
        // nen ap dung truoc, lenh sua thang cuoi.
        if (eg.endTapSuspect && after.isEmpty() &&
            expectedAfter.trim().isNotEmpty() &&
            before.contains(
                expectedAfter.trim(), ignoreCase = true,
            )
        ) {
            return false
        }
        val key = before + "|" + after + "|" +
            expectedBefore
        val sightingMs = if (appendLag >= 1) 700L else 150L
        if (!(eg.sightingKey == key &&
                w.now - eg.sightingAt >= sightingMs)
        ) {
            if (eg.sightingKey != key) {
                eg.sightingKey = key
                eg.sightingAt = w.now
            }
            scheduleGuardRecheck()
            return false
        }
        log(
            "EDITGUARD before='$before' after='$after' " +
                "expBefore='$expectedBefore' " +
                "expAfter='$expectedAfter' prefix='${eg.prefix}' journal='$journal' raw='$raw'",
        )
        withRepair {
            repairDelete(before, after)
            ed.commitText(expectedBefore + expectedAfter)
            ed.setSelection(expectedBefore.length)
        }
        eg.repairs++
        eg.sightingKey = ""
        eg.lastRepairBefore = before
        eg.lastRepairAfter = after
        guardRepairAt = w.now
        if (raw.isNotEmpty()) {
            rewriteMode = true
            committedText = composed()
        }
        scheduleGuardRecheck()
        return true
    }
    // Ngu canh token moi sau gui khong duoc nuot chu hoi
    // sinh lam journalBase (expected thanh 'chao em chao'
    // thi send guard chi xoa mot phan). Candidate dung
    // variant/ tien to variant khi journal trong = o moi
    // trong, anchor rong.
    fun cleanSentAnchor(candidate: String?): String? {
        if (candidate == null || journal.isNotEmpty()) {
            return candidate
        }
        // Variants anchor giu lau hon han sua sent guard:
        // doc tre snapshot tin cu co the tro lai sau
        // cho dai, khong duoc thanh journalBase tin moi.
        if (w.now - sentAt > 30000) {
            sentAnchorVariants = emptySet()
        }
        // Chu vua xoa con trong anh chup tre khong phai
        // ngu canh token moi (cookco lam journalBase
        // cook, tombstone tuong honored tren cookshop).
        val deleted = tombstone.toString()
        // Chu vua xoa hoi sinh mot phan (co/co/sh) nam
        // truoc token moi: candidate la chuoi con cua
        // tombstone thi khong phai ngu canh, anchor rong
        // de tombstone/guard xoa phan hoi sinh.
        if (deleted.isNotEmpty() &&
            w.now - tombstoneAt < 2500 &&
            candidate.isNotEmpty() &&
            (deleted.contains(candidate, ignoreCase = true) ||
                EditorCompat.isDeletedResurrection(
                    deleted, candidate,
                ))
        ) {
            return ""
        }
        // Ngu canh xuat hien ngay sau xoa xuyen bien ma
        // dai khong hon chu vua xoa (coco/co sau khi xoa
        // cook, lenh xoa xep hang chua ap dung het) la
        // chu hoi sinh, khong phai ngu canh token moi.
        if (deleted.isNotEmpty() &&
            w.now - tombstoneAt < 2500 &&
            candidate.isNotEmpty() &&
            candidate.length <= deleted.length + 2 &&
            !candidate.endsWith(" ") &&
            !candidate.endsWith("\n")
        ) {
            return ""
        }
        if (deleted.length >= 2 &&
            w.now - tombstoneAt < 2500 &&
            EditorCompat.sentResurrectVariants(deleted)
                .any { v ->
                    candidate == v ||
                        candidate.startsWith(v) ||
                        candidate.endsWith(v)
                }
        ) {
            return ""
        }
        if (sentAnchorVariants.isEmpty()) return candidate
        if (candidate in sentAnchorVariants ||
            sentAnchorVariants.any {
                candidate.isNotEmpty() &&
                    (it.startsWith(candidate) ||
                        (it.length >= 4 &&
                            candidate.startsWith(it)))
            }
        ) {
            return ""
        }
        val v = sentAnchorVariants.filter {
            candidate.endsWith(it)
        }.maxByOrNull { it.length }
        return if (v != null) {
            candidate.dropLast(v.length)
        } else {
            candidate
        }
    }
    fun captureSentGuard(
        modelIn: String? = null, force: Boolean = false,
    ) {
        if (!force && ed.text.isNotEmpty()) return
        // Editor trong tam thoi do lenh xoa xep hang sau
        // khi token moi mo khong phai gui/xoa o.
        if (recentDeleteToken()) return
        val model = modelIn ?: ((journalBase ?: "") +
            journal.toString() + composed())
        if (model.isBlank()) return
        // Gui tin lien tiep: lenh hen cua ca tin truoc
        // va tin nay deu co the ban sau o trong (apply-
        // delay xep hang qua hai lan gui). Giu union
        // dang hoi sinh moi tin trong cua so 4s, khong
        // giu rieng tin dai nhat roi sot dang cua tin
        // ngan vua gui (chao hoi lai truoc server).
        var fresh = EditorCompat.sentResurrectVariants(
            model,
        )
        // Dang hoi sinh cat dau token so (9h30 -> h30):
        // suffix model cung la variant gui cu.
        fresh = fresh + (3..model.length).map {
            model.takeLast(it)
        }
        // Model luc gui co the da bi xoa xuyen bien/cat
        // token (cook -> chao anh): lenh hen truoc gui
        // hoi sinh dang stage cua model day du truoc do
        // (chao anh co), variants phai gom model history
        // gan nhat de nhan dien phan thua.
        for (snap in modelHistory) {
            if (w.now - snap.at <= 2500 &&
                snap.full.length > model.length
            ) {
                fresh = fresh +
                    EditorCompat.sentResurrectVariants(
                        snap.full,
                    )
            }
        }
        sentVariants = if (sentVariants.isNotEmpty() &&
            w.now - sentAt < 4000
        ) {
            sentVariants + fresh
        } else {
            fresh
        }
        sentAnchorVariants = sentAnchorVariants + fresh
        sentModelLength = maxOf(sentModelLength, model.length)
        sentAt = w.now; sentRepairs = 0; sentSighting = ""
        sentRepairKey = ""
        val gen = ++sentGen
        for (d in listOf(250L, 600L, 1200L, 2500L, 3500L)) {
            w.at(d) { if (gen == sentGen) verifyGuard() }
        }
    }
    fun verifySentGuard(): Boolean {
        if (sentVariants.isEmpty()) return false
        if (w.now - sentAt > 4000 || sentRepairs >= 8) {
            sentVariants = emptySet(); return false
        }
        if (editGuard != null) return false
        if (ed.getTextAfterCursor(1)?.isNotEmpty() == true) {
            return false
        }
        val journalPart = (journalBase ?: "") +
            journal.toString()
        val expected = journalPart + composed()
        val before = readBefore(
            maxOf(4096, expected.length + 512),
        ) ?: return false
        if (before == expected) {
            sentSighting = ""
            sentRepairKey = ""
            return false
        }
        var matched: String? = null
        for (v in sentVariants.sortedByDescending {
            it.length
        }) {
            if (before == v + expected) {
                matched = v; break
            }
            if (before == v) {
                // v6.9 vong 7: snapshot hen truoc gui ghi
                // de toan bo o, tin moi mat sach, van ban
                // dung bang dang hoi sinh tin cu. Sua ve
                // expected journal moi, khong chi xoa phan
                // thua truoc expected.
                matched = v; break
            }
            // Snapshot hen truoc gui xoa phan dau token
            // moi: phan con lai la hau to expected.
            if (expected.isNotEmpty() &&
                before.startsWith(v)
            ) {
                val rem = before.substring(v.length)
                if (rem.isNotEmpty() &&
                    rem.length < expected.length &&
                    expected.endsWith(rem)
                ) {
                    matched = v; break
                }
            }
        }
        if (matched == null && expected.isNotEmpty() &&
            before.length > expected.length &&
            before.endsWith(expected, ignoreCase = true)
        ) {
            // Gui lien tiep nhanh: phan thua la ghep dang
            // hoi sinh cua nhieu tin (chao anh + em chao)
            // truoc journal moi.
            val extra = before.dropLast(expected.length)
            val pieces = (sentVariants + sentVariants
                .flatMap { v ->
                    (1 until v.length).map { v.substring(0, it) }
                }).filter { it.isNotEmpty() }
            val reachable = BooleanArray(extra.length + 1)
            reachable[0] = true
            for (i in extra.indices) {
                if (!reachable[i]) continue
                for (piece in pieces) {
                    if (extra.startsWith(piece, i)) {
                        reachable[i + piece.length] = true
                    }
                }
            }
            if (reachable[extra.length]) matched = extra
        }
        if (matched == null) {
            log("SENT-NOMATCH before='$before' expected='$expected' variants=${sentVariants.size} eg=${editGuard != null} lag=$appendLag/$probeLag")
            return false
        }
        val v = matched
        // v6.9 vong 8: da sua tren dung anh chup before
        // nay thi khong sua lai du expected doi (doc tre
        // snapshot khong doi sau sua, sua lai commit
        // trung tin cu x3). Anh chup doi moi xet lai.
        if (before == sentRepairKey) {
            return false
        }
        // Khop variant chinh xac + khong lag: sua ngay
        // truoc phim tiep theo, cho sighting thi phim sau
        // chen vao chu hoi sinh (sẻ + cook) va journal
        // lech editor vinh vien. Lag ap dung van cho on
        // dinh vi lenh sua xep hang theo anh chup cu.
        val exactMatch = before == v ||
            before == v + expected
        val sightingMs = if (appendLag >= 1) 700L else 150L
        if (!(exactMatch && appendLag == 0 && probeLag == 0) &&
            !(sentSighting == v &&
                w.now - sentSightingAt >= sightingMs)
        ) {
            if (sentSighting != v) {
                sentSighting = v; sentSightingAt = w.now
            }
            scheduleGuardRecheck(); return false
        }
        log(
            "SENTGUARD v='$v' before='$before' " +
                "expected='$expected' base='$journalBase' journal='$journal' anchor='$anchor' sel=$selStart/$selEnd lag=$appendLag/$probeLag",
        )
        withRepair {
            repairDelete(before, "")
            recordOwnEcho(journalPart.length)
            recordOwnEcho(
                journalPart.length + composed().length,
            )
            if (journalPart.isNotEmpty()) {
                ed.commitText(journalPart)
            }
            if (composed().isNotEmpty()) {
                ed.setComposingText(composed())
            }
        }
        if (raw.isNotEmpty()) {
            rewriteMode = false
            committedText = composed()
            regionStart = journalPart.length
        }
        sentRepairs++; sentSighting = ""; sentAt = w.now
        sentRepairKey = before
        guardRepairAt = w.now
        scheduleGuardRecheck()
        return true
    }
    fun verifyJournalModel(): Boolean {
        if (editGuard != null) return false
        if (journal.isEmpty() && raw.isEmpty()) return false
        if (w.now - lastJournalAt > 6000 ||
            modelRepairs >= 8
        ) {
            return false
        }
        if (ed.getTextAfterCursor(1)?.isNotEmpty() == true) {
            return false
        }
        val journalPart = (journalBase ?: "") +
            journal.toString()
        val model = journalPart + composed()
        if (model.isBlank()) return false
        val before = readBefore(
            maxOf(4096, model.length + 512),
        ) ?: return false
        // O trong la gui/xoa o, send guard xu ly, model
        // guard tuyet doi khong hoi chu vao o trong.
        if (before.isEmpty()) return false
        if (before == model ||
            (!journalBase.isNullOrEmpty() &&
                before.endsWith(model))
        ) {
            modelSighting = ""
            modelRepairKey = ""
            return false
        }
        // Dang xoa xuyen bien: tombstone/commit guard xu
        // ly, model guard sua theo anh chup hang doi xoa
        // chua ap dung se pha journal (hop).
        if ((tombstone.isNotEmpty() &&
                w.now - tombstoneAt < 2500) ||
            w.now - lastBackspaceAt < 1000
        ) {
            scheduleGuardRecheck()
            return false
        }
        // Dan/chen ngoai ban phim sau model: phan thua
        // khong phai dang hoi sinh thi nhan lam ngu canh
        // moi, huy journal cu thay vi sua nguoc lai.
        if (before.startsWith(model)) {
            val extra = before.substring(model.length)
            val resurrect = extra in sentVariants ||
                EditorCompat.isDeletedResurrection(
                    tombstone.toString(), extra,
                ) ||
                // v6.9 vong 8: anh chup tre/revert garble
                // (before la dang hoi sinh tin da gui hoac
                // tien to variant, selStart chua toi do dai
                // before) khong phai dan ngoai ban phim:
                // nhan lam journalBase thi model nhan doi
                // tin cu (send-prefix/send5 stale, send4
                // revert cook slo). Dan that con tro nam
                // cuoi phan dan, hinh hoc sel khop before.
                before in sentVariants ||
                sentVariants.any {
                    before.startsWith(it) ||
                        it.startsWith(before) ||
                        it.startsWith(extra.trim()) ||
                        extra.trim().startsWith(it)
                } ||
                (selStart >= 0 &&
                    before.length > selStart + 2)
            if (!resurrect && extra.trim().isNotEmpty() &&
                w.now - lastBackspaceAt >= 700
            ) {
                cancelGuards()
                journalBase = before.takeLast(48)
                return false
            }
        }
        // Chi sua khi editor la dang garble/hoan/cat cua
        // model va do dai gan model: ngu canh dai truoc
        // journal khong bi xoa theo model ngan.
        val garble = EditorCompat.isModelGarble(before, model) ||
            EditorCompat.isRevertFormOf(before, model) ||
            (before.length >= 2 &&
                model.startsWith(before))
        if (!garble ||
            before.length > model.length + 32
        ) {
            return false
        }
        val key = before + "|" + model
        // Da sua tren dung anh chup before nay ma anh
        // chup van nguyen: doc tre/lenh xep hang chua
        // phan anh, sua lai chi commit trung model du
        // model da doi theo journal moi.
        if (before == modelRepairKey) return false
        val sightingMs = if (appendLag >= 1) 700L else 150L
        val immediate = raw.isEmpty() &&
            appendLag == 0 && probeLag == 0
        if (!immediate &&
            !(modelSighting == key &&
                w.now - modelSightingAt >= sightingMs)
        ) {
            if (modelSighting != key) {
                modelSighting = key
                modelSightingAt = w.now
            }
            scheduleGuardRecheck()
            return false
        }
        log(
            "MODELGUARD before='$before' model='$model' base='$journalBase' journal='$journal' anchor='$anchor' sel=$selStart/$selEnd lag=$appendLag/$probeLag",
        )
        val baseAt = if (journalBase.isNullOrEmpty()) {
            -1
        } else {
            before.lastIndexOf(journalBase!!)
        }
        withRepair {
            if (baseAt > 0) {
                repairDelete(before.substring(baseAt), "")
            } else {
                repairDelete(before, "")
            }
            recordOwnEcho(journalPart.length)
            recordOwnEcho(
                journalPart.length + composed().length,
            )
            if (journalPart.isNotEmpty()) {
                ed.commitText(journalPart)
            }
            if (composed().isNotEmpty()) {
                ed.setComposingText(composed())
            }
        }
        if (raw.isNotEmpty()) {
            rewriteMode = true
            committedText = composed()
            regionStart = journalPart.length +
                maxOf(0, baseAt)
        }
        modelRepairs++
        modelRepairKey = before
        modelSighting = ""
        guardRepairAt = w.now
        scheduleGuardRecheck()
        return true
    }
    // v6.9 vong 8: timer guard don nhat + song qua
    // cancelGuards. Truoc day moi verifyGuard schedule
    // them mot recheck song song (nhan doi timer theo
    // cap so nhan khi go dai apply-delay -> RUNAWAY),
    // va cancelGuards tang gen giet recheck cua sent/
    // edit guard con song (hoi sinh apply-delay khong
    // ai sua nua). Chi mot recheck pending, timer chi
    // chay khi con guard/model song, tran chuoi recheck
    // khong co phim moi de timer tu dung.
    var guardChecksPending = false
    var guardRecheckPending = false
    var guardRecheckChain = 0
    var guardRecheckJournalAt = -10000L
    fun scheduleGuardChecks() {
        if (guardChecksPending) return
        guardChecksPending = true
        w.at(120) {
            guardChecksPending = false
            verifyGuard()
            w.at(200) { verifyGuard() }
        }
    }
    fun scheduleGuardRecheck() {
        if (guardRecheckPending) return
        if (lastJournalAt != guardRecheckJournalAt) {
            guardRecheckJournalAt = lastJournalAt
            guardRecheckChain = 0
        }
        if (guardRecheckChain >= 60) return
        guardRecheckPending = true
        w.at(250) {
            guardRecheckPending = false
            guardRecheckChain++
            if (sentVariants.isNotEmpty() ||
                editGuard != null ||
                commitGuards.isNotEmpty() ||
                tombstone.isNotEmpty() ||
                journal.isNotEmpty() || raw.isNotEmpty()
            ) {
                verifyGuard()
            }
        }
    }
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
        pendingTapPos = -1
        log("DISCARD raw='$raw' editor='${ed.text}'")
        captureSentGuard()
        raw.clear(); regionStart = -1; committedText = ""
        rewriteMode = false; probeLag = 0; appendLag = 0
        anchor = null; clearPending(); cancelGuards()
        recordOwnEcho(modelCursorPos())
        ed.finishComposingText()
    }
    fun verifyGuard(immediate: Boolean = false): Boolean {
        if (verifySentGuard()) return true
        // Edit guard la mo hinh day du prefix+journal+
        // token+tail: commit guard/tombstone sua theo
        // anchor cuoi van ban se danh nhau voi mo hinh
        // khi editor revert/teleport giua doan.
        if (editGuard != null) return verifyEditGuard()
        if (verifyJournalModel()) return true
        // Sau con tro con chu khi dang go cuoi van ban =
        // nhay con tro giua doan (ke ca raw dang mo, echo
        // cham chua toi): chot giu chu tai cho, chup edit
        // guard theo intent, huy guard/journal cu. Go
        // giua doan tu dau thi lastKeyAfterEmpty false,
        // khong vao day. Duoi autocomplete sau con tro
        // khong khop hau to intent nen khong vao day.
        if (editGuard == null &&
            ed.getTextAfterCursor(1)?.isNotEmpty() == true
        ) {
            val intent = (journalBase ?: "") +
                journal.toString() + composed()
            val afterText = ed.getTextAfterCursor(4096)
                ?: ""
            val beforeText = readBefore(4096) ?: ""
            var jumpPos = -1
            // Chia nguyen van ban intent tai con tro
            // (before + after == intent, con tro chua o
            // cuoi) la chung minh nhay con tro ke ca
            // raw rong sau on dinh/lag con dem: mo hinh
            // chia dung su that editor.
            if (intent.isNotEmpty() &&
                beforeText.length < intent.length &&
                beforeText + afterText == intent
            ) {
                jumpPos = beforeText.length
            } else if (intent.isNotEmpty() &&
                afterText.isNotEmpty() &&
                afterText.length <= intent.length &&
                intent.endsWith(afterText) &&
                beforeText == intent
            ) {
                // Doc tre: anh chup truoc con tro la
                // snapshot cuoi doan (before == intent)
                // trong khi sau con tro la hau to intent:
                // con tro da cham vao giua, diem chia suy
                // tu do dai hau to.
                jumpPos = intent.length - afterText.length
            } else if (lastKeyAfterEmpty == true &&
                (raw.isNotEmpty() || appendLag == 0) &&
                intent.isNotEmpty() &&
                afterText.length >= 2
            ) {
                for (pos in 0 until intent.length) {
                    val tail = intent.substring(pos)
                    val boundary = pos == 0 ||
                        intent[pos - 1] in " \n.,!?;:"
                    if (!boundary && tail != afterText) {
                        continue
                    }
                    if (tail == afterText ||
                        (tail.startsWith(afterText) &&
                            beforeText ==
                            intent.substring(0, pos)) ||
                        (boundary &&
                            EditorCompat.isRevertFormOf(
                                afterText, tail,
                            ) &&
                            (beforeText ==
                                intent.substring(0, pos) ||
                                EditorCompat.isRevertFormOf(
                                    beforeText,
                                    intent.substring(0, pos),
                                )))
                    ) {
                        jumpPos = pos; break
                    }
                }
            }
            if (jumpPos >= 0) {
                val egJump = captureEditGuard(
                    jumpPos, forceIntent = true,
                )
                if (raw.isNotEmpty()) {
                    ed.finishComposingText()
                    raw.clear(); regionStart = -1
                    committedText = ""; anchor = null
                    clearPending()
                }
                cancelGuards()
                assignEditGuard(egJump)
                return false
            }
            if (commitGuards.isNotEmpty()) {
                // Snapshot/revert cat/garble van ban trong
                // nhu nhay con tro: van ban editor la dang
                // hoan cua intent thi giu journal/guard de
                // model guard dung lai + send guard con
                // model luc gui, khong huy sach.
                val editorFull = beforeText + afterText
                if (intent.isNotEmpty() &&
                    (EditorCompat.isRevertFormOf(
                        editorFull, intent,
                    ) || EditorCompat.isModelGarble(
                        editorFull, intent,
                    ))
                ) {
                    scheduleGuardRecheck()
                    return false
                }
                cancelGuards(); return false
            }
        }
        if (commitGuards.isEmpty()) {
            return verifyTombstone(immediate)
        }
        lastGuardVerifyAt = w.now
        // Doc/ap dung tre (probeLag>=2): anh chup la trang
        // thai cu, lenh sua xep hang sau lenh chua ap dung
        // lam nhan doi; span dung thu tu lenh tu dung.
        if (probeLag >= 2) return verifyTombstone(immediate)
        commitGuards.removeAll {
            w.now - it.at > 5000 ||
                journal.length - (it.journalOffset +
                    it.word.length) > 1024
        }
        // Mot anh chup dung chung moi guard: echo tung phim
        // chi mot IPC doc, khong doc lai theo tung guard.
        val currentComposed = composed()
        var window = currentComposed.length + 128
        for (guard in commitGuards) {
            val restLen = journal.length -
                (guard.journalOffset + guard.word.length)
            window = maxOf(
                window,
                (guard.anchor?.length ?: 0) +
                    guard.word.length + restLen +
                    currentComposed.length + 128,
            )
        }
        var after: String? = null
        while (true) {
            after = readBefore(window) ?: return false
            if (after.length < window ||
                window >= EditorCompat.MAX_SNAPSHOT_WINDOW
            ) break
            window = minOf(
                window * 2, EditorCompat.MAX_SNAPSHOT_WINDOW,
            )
        }
        // Duong nhanh honored: hau to editor khop dung
        // journal + token hien tai thi moi guard deu dung,
        // khong chay guardPlan tung guard moi echo.
        val expectedSuffix = journal.toString() +
            currentComposed
        // Chi honored khi editor chua du journal + token,
        // hoac cua so bao hoa ma hau to khop. After ngan
        // hon journal ma la hau to cua journal (lap tu bi
        // snapshot cat con mot lan lap) la cut chu, phai
        // xuong guardPlan truncated.
        if (after != null && after.isNotEmpty() &&
            (after.endsWith(
                expectedSuffix, ignoreCase = true,
            ) || (after.length >= window &&
                expectedSuffix.endsWith(
                    after, ignoreCase = true,
                )))
        ) {
            // Hau to dung nhung tien to thua khac journalBase
            // co the la chu da xoa hoi sinh (cookshop):
            // tombstone phan quyet, khong honored mu.
            val extra = if (after.length >
                expectedSuffix.length
            ) {
                after.dropLast(expectedSuffix.length)
            } else {
                ""
            }
            if (extra.isNotEmpty() &&
                extra != (journalBase ?: "") &&
                tombstone.isNotEmpty()
            ) {
                return verifyTombstone(immediate)
            }
            return false
        }
        // Mot guard sua mot luot: anh chup dung chung da
        // cu ngay sau lan sua dau, guard sau sua theo anh
        // chup cu se xoa/commit chong len van ban vua dung
        // (chaof x4 thua chào). Luot sau doc anh chup moi.
        for (guard in commitGuards.toList()) {
            if (verifyOneGuard(
                    guard, immediate, after, window,
                )
            ) return true
        }
        return verifyTombstone(immediate)
    }
    fun verifyOneGuard(
        guard: Guard,
        immediate: Boolean = false,
        afterIn: String? = null,
        windowIn: Int = 0,
    ): Boolean {
        var guardAnchor = guard.anchor ?: return false
        val guardWord = guard.word
        if (guardWord.isEmpty()) return false
        val restStart = guard.journalOffset + guardWord.length
        if (restStart > journal.length) return false
        val journalRest = journal.substring(restStart)
        val laterSpans = commitGuards.filter {
            it.journalOffset > guard.journalOffset
        }.map {
            EditorCompat.GuardSpan(
                it.journalOffset - restStart, it.word,
                it.variants,
            )
        }
        val currentComposed = composed()
        var window = if (windowIn > 0) windowIn else
            guardAnchor.length + guardWord.length +
            journalRest.length + currentComposed.length + 128
        var after: String? = afterIn
        if (after == null) {
            while (true) {
                after = readBefore(window) ?: return false
                if (after.length < window ||
                    window >= EditorCompat.MAX_SNAPSHOT_WINDOW
                ) break
                window = minOf(
                    window * 2,
                    EditorCompat.MAX_SNAPSHOT_WINDOW,
                )
            }
        }
        var plan = EditorCompat.guardPlan(
            guardAnchor, guardWord, guard.variants,
            journalRest, laterSpans, currentComposed,
            measuredMaxTail(currentComposed), after, window,
            if (currentComposed.isEmpty()) {
                emptySet()
            } else {
                EditorCompat.revertVariants(
                    currentComposed, raw.toString(),
                    stages.map { it.composed },
                    (1..raw.length).map {
                        TelexEngine.compose(
                            raw.substring(0, it),
                        )
                    },
                )
            },
        )
        if (plan.verdict ==
            EditorCompat.GuardVerdict.UNKNOWN
        ) {
            // Anchor chup luc token bat dau co the chua
            // dang hoan cua word truoc (sẻrver) trong khi
            // editor da tu sua ve server: thu anchor suy
            // tu nhat ky commit truoc guard.
            val journalPrefix = journal.substring(
                0, guard.journalOffset,
            )
            val effectiveAnchor = journalPrefix.takeLast(48)
            if (journalPrefix.isNotEmpty() &&
                effectiveAnchor != guardAnchor
            ) {
                val plan2 = EditorCompat.guardPlan(
                    effectiveAnchor, guardWord,
                    guard.variants, journalRest, laterSpans,
                    currentComposed,
                    measuredMaxTail(currentComposed),
                    after, window,
                    if (currentComposed.isEmpty()) {
                        emptySet()
                    } else {
                        EditorCompat.revertVariants(
                            currentComposed,
                            raw.toString(),
                            stages.map { it.composed },
                            (1..raw.length).map {
                                TelexEngine.compose(
                                    raw.substring(0, it),
                                )
                            },
                        )
                    },
                )
                if (plan2.verdict !=
                    EditorCompat.GuardVerdict.UNKNOWN
                ) {
                    plan = plan2
                    guardAnchor = effectiveAnchor
                }
            }
        }
        log(
            "GUARD word='${guard.word}' verdict=${plan.verdict} " +
                "segment='${plan.segment}' tail='${plan.tail}' " +
                "journalRest='$journalRest' current='$currentComposed'",
        )
        when (plan.verdict) {
            EditorCompat.GuardVerdict.HONORED -> {
                guard.sightingTail = ""
                return false
            }
            EditorCompat.GuardVerdict.UNKNOWN -> return false
            EditorCompat.GuardVerdict.REPAIR -> {}
        }
        if (guard.repairs >= 6) return false
        // Sua ngay khi token hien tai trong rest con nguyen
        // dang ky vong (hoac khong compose): dinh danh duy
        // nhat + rest khop journal + token nguyen chung
        // minh anh chup la hien tai, cho sighting 150ms chi
        // de editor xoa span composing lam nhan doi token
        // ke. Rest lech token hien tai moi can hai lan do.
        val restNow = if (plan.truncated) {
            journalRest + currentComposed
        } else {
            plan.tail.substring(plan.segment.length)
        }
        val remainderNow = if (restNow.length >=
            journalRest.length
        ) {
            restNow.substring(journalRest.length)
        } else {
            ""
        }
        val truncatedProven = plan.truncated &&
            plan.truncatedMissing >= 2 &&
            appendLag == 0 &&
            after != null && after.length < window &&
            selEnd == after.length && selStart == selEnd
        // Nguyen ven chi khi rest quan sat du journalRest
        // + token hien tai nguyen dang. correctedTail/
        // truncated la suy luan tu anh chup co the tre
        // (stale 9h30 segment h3, chaof x4 segment chào
        // ch): rest chua du thi phai sighting on dinh.
        val restIntact = restNow.length >=
            journalRest.length &&
            (remainderNow == currentComposed ||
                stages.any { st ->
                    remainderNow == st.composed +
                        currentComposed ||
                        stages.any { st2 ->
                            remainderNow == st.composed +
                                st2.composed
                        }
                })
        val currentIntact = truncatedProven ||
            (restIntact && appendLag == 0)
        val sightingKey = plan.segment + "|" + plan.tail +
            "|" + journalRest + "|" + currentComposed
        if ((!immediate || appendLag >= 1) &&
            !currentIntact &&
            !(guard.sightingTail == sightingKey &&
                w.now - guard.sightingAt >=
                if (appendLag >= 1) 700 else 150)
        ) {
            if (guard.sightingTail != sightingKey) {
                guard.sightingTail = sightingKey
                guard.sightingAt = w.now
            }
            if (!guard.sightingPending) {
                guard.sightingPending = true
                w.at(200) {
                    guard.sightingPending = false
                    verifyGuard()
                }
            }
            return false
        }
        // Segment da dung word: lech o rest/token hien
        // tai (stage tre khi dang xoa) khong phai viec
        // guard nay, sua delete+commit ca tail xoa tien
        // to trong hang doi ap dung tre.
        if (plan.segment == guardWord && !plan.truncated) {
            return false
        }
        val tail = plan.tail
        log("GUARD-REPAIR-ISSUE segment='${plan.segment}' tail='$tail' trunc=${plan.truncated} missing=${plan.truncatedMissing} appendLag=$appendLag")
        val rest = if (plan.truncated) {
            journalRest + currentComposed
        } else {
            tail.substring(plan.segment.length)
        }
        val corrected = plan.correctedTail ?: (guardWord + rest)
        if (tail.isNotEmpty()) {
            val (before, beforeWindow) = readSnapshot(
                tail.length + EditorCompat.FALLBACK_CONTEXT_CHARS)
            if (before?.endsWith(tail, ignoreCase = true) != true) return false
            recordOwnEcho(
                maxOf(0, (before?.length ?: tail.length) -
                    tail.length),
            )
            withRepair {
                ed.deleteSurroundingText(tail.length)
                if (EditorCompat.deleteAppliedVerdict(
                        before, tail, readBefore(beforeWindow), beforeWindow,
                    ) == EditorCompat.AppliedVerdict.SWALLOWED
                ) {
                    repeat(if (appendLag >= 1 || probeLag >= 1) 0 else tail.length) { ed.sendDelKey() }
                }
            }
        }
        recordOwnEcho(modelCursorPos())
        recordOwnEcho(
            (journalBase?.length ?: 0) +
                guard.journalOffset + corrected.length,
        )
        if ((journalBase?.length ?: 0) +
            guard.journalOffset > 0
        ) {
            recordOwnEcho(
                (journalBase?.length ?: 0) +
                    guard.journalOffset,
            )
        }
        withRepair {
            ed.commitText(corrected)
        }
        // Anchor guard sau chup luc segment con dang hoan
        // (mail anchor chua sẻer): cap nhat anchor theo
        // segment vua sua, khong thi guard sau UNKNOWN
        // vinh vien du segment cua no sua duoc.
        for (other in commitGuards) {
            val a = other.anchor ?: continue
            other.anchor = when {
                a.contains(guardAnchor + plan.segment) ->
                    a.replace(
                        guardAnchor + plan.segment,
                        guardAnchor + guardWord,
                    )
                plan.segment != guardWord &&
                    a.contains(plan.segment + " ") ->
                    a.replaceFirst(
                        plan.segment + " ",
                        guardWord + " ",
                    )
                else -> {
                    // Anchor chua dang hoan khac cua word
                    // (sẻer trong khi segment sua la
                    // sẻrver): thay variant + separator
                    // dai nhat trong anchor bang word.
                    val variant = guard.variants
                        .filter {
                            it != guardWord &&
                                a.contains(it + " ")
                        }
                        .maxByOrNull { it.length }
                    if (variant != null) {
                        a.replaceFirst(
                            variant + " ",
                            guardWord + " ",
                        )
                    } else {
                        a
                    }
                }
            }
        }
        guard.repairs++
        guard.sightingTail = ""
        guardRepairAt = w.now
        scheduleGuardRecheck()
        if (raw.isNotEmpty()) {
            rewriteMode = true
            // Duoi editor cua token hien tai la phan rest sau
            // journalRest; ghi dung dang do de viet-lai xoa
            // dung phan do, khong ghi dang ky vong.
            committedText = if (plan.truncated) {
                currentComposed
            } else rest.substring(
                minOf(rest.length, journalRest.length),
            ).let {
                // rest co the lech do dai journalRest khi word
                // sau bi hoan; lay phan sau separator cuoi cua
                // journalRest neu khong suy duoc chinh xac.
                if (rest.length >= journalRest.length) it
                else currentComposed
            }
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
            if (recentDeleteToken()) return false
            discard(); return true
        }
        if (measured.verdict ==
            EditorCompat.MeasuredVerdict.REPAIR
        ) {
            if (consecutiveRepairs >= 3) return false
            // probeLag>=2: anh chup tre (apply-delay/stale)
            // chi sua khi hinh hoc chon chung minh duoi do
            // that la hien tai (con tro dung cuoi duoi do
            // duoc, region da hoc) nhu revert dong bo.
            if (appendLag >= 1) return false
            if (!immediate &&
                (sightingExpected != current ||
                    sightingTail != measured.actualTail ||
                    w.now - sightingAt < 150)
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
                val gen = ++timerGen
                w.at(200) {
                    if (gen == timerGen) verifyPending(false)
                }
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
            if (recentDeleteToken()) return false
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
                if (recentDeleteToken()) return false
                discard(); return true
            }
            return false
        }
        if (appendLag >= 1) return false
        rewriteMode = true
        committedText = judged.staleInEditor
        clearPending(); rewrite(current)
        return true
    }
    fun sanitizeCommittedText() {
        val journalPart = (journalBase ?: "") +
            journal.toString()
        if (journalPart.isNotEmpty() &&
            committedText.length > journalPart.length &&
            committedText.startsWith(
                journalPart, ignoreCase = true,
            )
        ) {
            committedText =
                committedText.drop(journalPart.length)
        }
        // Anh chup tre anchor cat giua journal: committed
        // = hau to journal + dang token ('nh cook'). Xoa
        // theo do dai do an ca tien to, chi giu dang token.
        if (journalPart.isNotEmpty()) {
            val sepAt = committedText.lastIndexOfAny(
                charArrayOf(' ', '\n'),
            )
            if (sepAt > 0 && journalPart.endsWith(
                    committedText.substring(0, sepAt + 1),
                    ignoreCase = true,
                )
            ) {
                committedText =
                    committedText.substring(sepAt + 1)
            }
            val forms = stages.map { it.composed }.toSet() +
                stages.map { it.raw }.toSet() +
                setOf(composed())
            for (i in 1 until committedText.length) {
                val head = committedText.substring(0, i)
                val tail = committedText.substring(i)
                if (journalPart.endsWith(
                        head, ignoreCase = true,
                    ) && tail in forms
                ) {
                    committedText = tail
                    break
                }
            }
        }
    }
    fun rewrite(composed: String) {
        // Edit guard lech model (editor ghi de/teleport):
        // rewrite theo anchor/duoi do se xoa tail hoac
        // commit chong van ban garble. Edit guard dung
        // lai toan model sau on dinh, token chi ghi nhan.
        if (editGuardMismatch()) {
            verifyEditGuard()
            if (editGuardMismatch()) {
                committedText = composed
                return
            }
        }
        sanitizeCommittedText()
        log("REWRITE composed='$composed' committed='$committedText' anchor='$anchor' editor='${ed.text}'")
        clearPending()
        val measured = measureTail(composed)
        if (measured.verdict ==
            EditorCompat.MeasuredVerdict.HONORED
        ) {
            committedText = composed; return
        }
        if (appendLag >= 1) {
            // Anh chup tre/ap dung tre: xoa+commit theo
            // stale cu xep hang sau lenh chua ap dung lam
            // nhan doi tung stage. Tin thu tu lenh span,
            // khong sua; guard/verify sau khi on dinh sua
            // neu lech that con ton tai.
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
                guardRepairAt = w.now
                if (before != null) {
                    recordOwnEcho(
                        maxOf(0, before.length - stale.length),
                    )
                }
                repairDepth++
                ed.deleteSurroundingText(stale.length)
                repairDepth--
                if (before != null &&
                    EditorCompat.deleteAppliedVerdict(
                        before, stale, readBefore(window), window,
                    ) == EditorCompat.AppliedVerdict.SWALLOWED
                ) {
                    repeat(if (appendLag >= 1 || probeLag >= 1) 0 else stale.length) { ed.sendDelKey() }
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
        if (beforeCommit != null) {
            recordOwnEcho(beforeCommit.length + composed.length)
        }
        ed.commitText(composed)
        if (appendLag == 0 && beforeCommit != null &&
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
        recordOwnEcho(
            modelCursorPos(),
            modelCursorPos() - composed.length,
            modelCursorPos(),
        )
        recordOwnEcho(modelCursorPos())
        if (appendLag >= 1 && ed.text.isEmpty() &&
            sentVariants.isNotEmpty()
        ) recordOwnEcho(0)
        if (rewriteMode) {
            if (committedText.isEmpty()) {
                anchor = tokenAnchor()
                    ?: cleanSentAnchor(
                        readBefore(48)?.takeLast(48),
                    )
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
            anchor = tokenAnchor()
                ?: cleanSentAnchor(
                    beforeSnapshot?.takeLast(48),
                )
            log("ANCHOR anchor='$anchor' snap='${beforeSnapshot?.takeLast(48)}' base='$journalBase' journal='$journal' sent=${sentVariants.size}")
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
                ) {
                    probeLag++
                    // Append ma anh chup khong doi la doc/ap
                    // dung tre that (apply-delay/stale): moi
                    // lenh sua dua tren anh chup cu deu xep
                    // hang sau lenh chua ap dung lam nhan
                    // doi. Revert dong bo chi lag o phim bien
                    // doi, append sau do honored reset.
                    if (!transform) appendLag++
                }
                val measuredFirst = measureTail(composed)
                if (measuredFirst.verdict ==
                    EditorCompat.MeasuredVerdict.HONORED
                ) {
                    // Chi reset lag khi anh chup that su ket
                    // thuc bang composed hien tai: anchor
                    // khop o lan xuat hien cu trong van ban
                    // tre khong chung minh editor da bat kip.
                    if (after?.endsWith(
                            composed, ignoreCase = true,
                        ) == true
                    ) {
                        probeLag = 0; appendLag = 0
                    }
                    probe.judge(previous, composed, after)
                    committedText = composed
                    schedulePending(previous, composed, beforeSnapshot, window)
                    return
                }
                if (measuredFirst.verdict ==
                    EditorCompat.MeasuredVerdict.REPAIR
                ) {
                    val dupFirst = appendLag == 0 &&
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
                    appendLag == 0 &&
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
                    val dup = appendLag == 0 && mp.verdict ==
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
                    if (!recentDeleteToken()) {
                        discard(); return
                    }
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
    // Tran duoi editor cua token hien tai theo stage da
    // gui: committedText dai hon tran la anh chup tre
    // nuot journal, xoa theo do dai do xoa ca tien to.
    fun tokenTailCap(): Int {
        var longest = maxOf(raw.length, composed().length)
        for (st in stages) {
            longest = maxOf(
                longest, st.composed.length, st.raw.length,
            )
        }
        return longest * 3 + 16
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
        sanitizeCommittedText()
        if (rewriteMode && probeLag >= 1) {
            // Hang doi ap dung tre: stage span xep truoc
            // da thu nho duoi editor, xoa stale theo do
            // dai cu an tien to. Span op dung thu tu.
            ed.setComposingText("")
            ed.finishComposingText()
            committedText = ""; clearPending()
            rewriteMode = false
            return
        }
        if (rewriteMode) {
            if (committedText.isNotEmpty() &&
                committedText.length > tokenTailCap()
            ) {
                ed.setComposingText("")
                ed.finishComposingText()
                committedText = ""; clearPending()
                rewriteMode = false
                return
            }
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
                        repeat(if (appendLag >= 1 || probeLag >= 1) 0 else stale.length) { ed.sendDelKey() }
                    }
                }
            }
            committedText = ""; clearPending()
            // Token xoa het: rewrite mode khong ro sang
            // token sau (commit tung stage vao hang doi
            // ap dung tre nhan doi shop). Token sau probe
            // lai composing tu dau.
            rewriteMode = false
            return
        }
        ed.setComposingText(""); ed.finishComposingText()
        // Token xoa het: committedText cu khong ro sang
        // token sau (previous != rong lam anchor khong
        // chup lai, chu hoi sinh thanh ngu canh token
        // moi: co + shop).
        committedText = ""
        rewriteMode = false
        clearPending()
    }
    fun key(ch: Char) {
        lastJournalAt = w.now
        keySeq++
        recordModelSnap()
        log("KEY $ch raw='$raw' editor='${ed.text}' cursor=${ed.cursor} comp=[${ed.compStart},${ed.compEnd}) journal='$journal' eg='${editGuard?.prefix}|${editGuard?.tail}' lag=$appendLag/$probeLag")
        // Cham con tro giua doan khi raw rong (doan da on
        // dinh, token truoc da chot) ma echo cham chua
        // toi: sau con tro con chu la dau hieu nhay duy
        // nhat truoc phim dau tien. Khong verify o day
        // thi anchor lay journal cuoi doan, echo cham den
        // giua token finish/garble token chen.
        if (editGuard != null || sentVariants.isNotEmpty() ||
            ed.getTextAfterCursor(1)?.isNotEmpty() == true ||
            (raw.isEmpty() && tombstone.isNotEmpty())
        ) {
            verifyGuard()
        }
        if (raw.isEmpty()) tokenStartedAt = w.now
        // Nhay con tro ma echo chua toi (echo tre/
        // candidates -1): phim chu dau tien sau cham
        // thay sau con tro con chu ma van ban truoc con
        // tro khong ket thuc anchor + composed thi con
        // tro khong con o cuoi vung composing. Chot giu
        // chu tai cho, phim nay mo token moi tai vi tri
        // moi, khong gop vao raw cu (anh + em -> anhem).
        // Go giua doan hop le thi truoc con tro dung
        // anchor + composed, khong vao day. Lag ap dung
        // thi anh chup chua phan anh lenh xep hang, chi
        // xet khi appendLag == 0; lag thi edit guard/
        // echo xu ly sau khi on dinh.
        val afterEmptyNow =
            ed.getTextAfterCursor(1)?.isEmpty() != false
        val prevKeyAfterEmpty = lastKeyAfterEmpty
        val jumpAtKey = raw.isNotEmpty() &&
            editGuard == null &&
            ch !in ".,!?;:0123456789/" &&
            !afterEmptyNow &&
            (appendLag == 0 || prevKeyAfterEmpty == true)
        lastKeyAfterEmpty = afterEmptyNow
        if (jumpAtKey) {
            val composedNow = composed()
            val expectedSuffix = (anchor ?: "") +
                composedNow
            val beforeNow = readBefore(
                expectedSuffix.length + 8,
            )
            // Doc tre: anh chup truoc con tro van ket
            // thuc anchor + composed du con tro da nhay
            // ve dau/giua vung composing. Dau hieu that:
            // chu sau con tro trung composed/hau to
            // composed/journal (anh|anh, kh|ông, |chào
            // anh) trong khi phim truoc sau con tro con
            // trong. Go giua doan tu dau thi
            // lastKeyAfterEmpty false, khong vao day.
            val afterNowText = ed.getTextAfterCursor(
                maxOf(
                    composedNow.length,
                    (journalBase ?: "").length +
                        journal.length,
                ),
            ) ?: ""
            val journalIntent = (journalBase ?: "") +
                journal.toString()
            val duplicateAcross =
                prevKeyAfterEmpty == true &&
                    afterNowText.isNotEmpty() &&
                    (afterNowText.startsWith(
                        composedNow, ignoreCase = true,
                    ) || (afterNowText.length <
                        composedNow.length &&
                        composedNow.endsWith(
                            afterNowText,
                            ignoreCase = true,
                        )) || (journalIntent.isNotEmpty() &&
                        afterNowText.startsWith(
                            journalIntent,
                            ignoreCase = true,
                        )))
            if (beforeNow != null &&
                (!beforeNow.endsWith(
                    expectedSuffix, ignoreCase = true,
                ) || duplicateAcross)
            ) {
                val egKey = captureEditGuard(
                    // Vi tri con tro suy tu intent: diem
                    // chia khop anh chup truoc/sau nhieu
                    // nhat (hang doi ap dung tre garble anh
                    // chup, khop nguyen van hau to khong
                    // con dung: anh + anhan).
                    run {
                        val intent = (journalBase ?: "") +
                            journal.toString() + composedNow
                        val afterNow =
                            ed.getTextAfterCursor(4096)
                                ?: ""
                        val beforeFull =
                            readBefore(4096) ?: ""
                        fun commonPrefix(
                            a: String, b: String,
                        ): Int {
                            var i = 0
                            while (i < minOf(
                                    a.length, b.length,
                                ) && a[i].equals(
                                    b[i], ignoreCase = true,
                                )
                            ) {
                                i++
                            }
                            return i
                        }
                        fun commonSuffix(
                            a: String, b: String,
                        ): Int {
                            var i = 0
                            while (i < minOf(
                                    a.length, b.length,
                                ) && a[a.length - 1 - i]
                                    .equals(
                                        b[b.length - 1 - i],
                                        ignoreCase = true,
                                    )
                            ) {
                                i++
                            }
                            return i
                        }
                        var bestPos = 0
                        var bestScore = -1
                        for (pos in 0 until intent.length) {
                            val tail = intent.substring(pos)
                            val prefix =
                                intent.substring(0, pos)
                            var score =
                                commonPrefix(afterNow, tail) * 2 +
                                    commonSuffix(
                                        beforeFull, prefix,
                                    )
                            if (pos == 0 ||
                                intent[pos - 1] in
                                " \n.,!?;:"
                            ) {
                                score += 2
                            }
                            if (score > bestScore) {
                                bestScore = score
                                bestPos = pos
                            }
                        }
                        bestPos
                    },
                    forceIntent = true,
                )
                ed.finishComposingText()
                raw.clear(); regionStart = -1
                committedText = ""; anchor = null
                clearPending(); cancelGuards()
                assignEditGuard(egKey)
            }
        }
        // v6.9 vong 7: cham con tro khi hang doi ap dung
        // tre chua hien van ban: con tro bi ep ve cuoi
        // phan da ap dung, lenh xep hang chen trung vao
        // diem cham thanh garble trung tien to (c + ch),
        // sau con tro trong nen jumpAtKey khong thay.
        // Garble trung tien to + editor ngan hon intent
        // la chung minh con tro da doi cho giua hang doi:
        // chot token dang mo, mo edit guard tai bien tu
        // dau tien sau diem trung, phim nay la token chen
        // moi khong gop vao raw cu (dd + em -> đem).
        if (raw.isNotEmpty() && editGuard == null &&
            appendLag >= 1 && afterEmptyNow &&
            ch !in ".,!?;:0123456789/"
        ) {
            val intent = (journalBase ?: "") +
                journal.toString() + composed()
            val editorFull = (readBefore(4096) ?: "") +
                (ed.getTextAfterCursor(4096) ?: "")
            var dupAt = 0
            while (dupAt < minOf(
                    editorFull.length, intent.length,
                ) && editorFull[dupAt].equals(
                    intent[dupAt], ignoreCase = true,
                )
            ) {
                dupAt++
            }
            val duplicateGarble = !recentDeleteToken() &&
                editorFull.length >= 2 &&
                editorFull.length <= intent.length - 4 &&
                dupAt >= 1 &&
                editorFull.length - dupAt >= 2 &&
                intent.startsWith(
                    editorFull.substring(dupAt),
                    ignoreCase = true,
                ) &&
                !intent.startsWith(
                    editorFull, ignoreCase = true,
                )
            if (duplicateGarble) {
                val boundary = (1 until intent.length)
                    .firstOrNull { pos ->
                        intent[pos - 1] in " \n.,!?;:" &&
                            pos > dupAt
                    }
                if (boundary != null) {
                    val egGarble = EditGuard(
                        intent.substring(0, boundary),
                        intent.substring(boundary),
                        w.now,
                    )
                    ed.finishComposingText()
                    raw.clear(); regionStart = -1
                    committedText = ""; anchor = null
                    clearPending(); cancelGuards()
                    assignEditGuard(egGarble)
                }
            }
        }
        if (ch in ".,!?;:0123456789/") {
            commitComposing()
            journal.append(ch); ed.commitText(ch.toString())
            recordOwnEcho(modelCursorPos())
            recordModelSnap()
            verifyGuard()
            return
        }
        raw.append(ch)
        updateComposing()
    }
    fun backspace() {
        lastJournalAt = w.now
        keySeq++
        recordModelSnap()
        log("BS raw='$raw' editor='${ed.text}' eg='${editGuard?.prefix}|${editGuard?.tail}' journal='$journal'")
        lastBackspaceAt = w.now
        if (editGuard != null || sentVariants.isNotEmpty() ||
            ed.getTextAfterCursor(1)?.isNotEmpty() == true
        ) {
            verifyGuard()
        }
        if (raw.isNotEmpty()) {
            if (!rewriteMode) {
                verifyPending(false)
                if (raw.isEmpty()) return
            }
            composed().lastOrNull()?.let {
                recordDeleted(it)
            }
            raw.deleteCharAt(raw.length - 1)
            if (raw.isEmpty()) {
                deleteComposing()
            } else {
                updateComposing()
            }
        } else {
            // Xoa chu da chot: journal pop tung ky tu,
            // guard word bi xoa mot phan huy, guard truoc
            // giu; trang thai token cu reset, tombstone
            // ghi chu da xoa de chong editor hoi sinh.
            val journalWasEmpty = journal.isEmpty()
            val beforeDel = readBefore(48)
            val deletedCh = journal.lastOrNull()
                ?: beforeDel?.lastOrNull()
            if (deletedCh != null) {
                recordDeleted(deletedCh)
            }
            if (journal.isNotEmpty()) {
                journal.deleteCharAt(journal.length - 1)
                commitGuards.removeAll {
                    it.journalOffset + it.word.length >
                        journal.length
                }
            } else if (!journalBase.isNullOrEmpty()) {
                journalBase = journalBase!!.dropLast(1)
            }
            resetTokenState()
            val egBs = editGuard
            if (egBs != null && journalWasEmpty &&
                egBs.prefix.isNotEmpty()
            ) {
                egBs.prefix = egBs.prefix.dropLast(1)
            }
            recordOwnEcho(maxOf(0, modelCursorPos() - 1))
            ed.deleteSurroundingText(1)
            val afterDel = readBefore(48)
            if (beforeDel != null && afterDel == beforeDel &&
                probeLag == 0 && appendLag == 0
            ) {
                // Anh chup khong doi ngay sau delete co
                // the la editor nuot delete hoac lenh xep
                // hang ap dung tre (apply-delay d0 cung
                // chua ap dung dong bo). DEL ngay xoa doi.
                // Cho 180ms: van nguyen anh chup thi moi
                // gui phim DEL that.
                val snapshotDel = beforeDel
                w.at(180) {
                    if (readBefore(48) == snapshotDel) {
                        ed.sendDelKey()
                        scheduleGuardChecks()
                    }
                }
            }
            scheduleGuardChecks()
        }
    }
    fun space() {
        lastJournalAt = w.now
        keySeq++
        recordModelSnap()
        if (editGuard != null || sentVariants.isNotEmpty() ||
            ed.getTextAfterCursor(1)?.isNotEmpty() == true
        ) {
            verifyGuard()
        }
        commitComposing()
        journal.append(' '); ed.commitText(" ")
        recordOwnEcho(modelCursorPos())
        recordModelSnap()
        verifyGuard()
    }
    fun commitComposing() {
        if (raw.isEmpty()) {
            regionStart = -1; committedText = ""; anchor = null
            return
        }
        val word = TelexEngine.composeForCommit(raw.toString())
        recordOwnEcho(
            modelCursorPos() - composed().length +
                word.length,
        )
        val rawSnapshot = raw.toString()
        val stageForms = stages.map { it.composed }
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
                // Editor ap dung tre: finish ap dung ngay
                // xoa span truoc khi setComposing xep hang
                // toi, stage sau chen trung (nhnhé) hoac
                // commit sau de mat chu (9h30 -> 930).
                // commitText xep hang dung thu tu thay span.
                if (appendLag >= 1) {
                    ed.commitText(word)
                } else {
                    ed.finishComposingText()
                }
            measuredCommit.verdict ==
                EditorCompat.MeasuredVerdict.REPAIR && appendLag == 0 -> {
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
        val journalOffset = journal.length
        if (journalBase == null && anchor != null) {
            val prefix = journal.substring(0, journalOffset)
            journalBase = if (prefix.isNotEmpty() &&
                anchor!!.endsWith(prefix)
            ) {
                anchor!!.dropLast(prefix.length)
            } else {
                anchor
            }
        }
        journal.append(word)
        commitGuards.add(
            Guard(
                journalBase?.let {
                    (it + journal.substring(
                        0, journalOffset,
                    )).takeLast(48)
                } ?: anchor, word,
                EditorCompat.revertVariants(
                    word, rawSnapshot, stageForms,
                    (1..rawSnapshot.length).map {
                        TelexEngine.compose(
                            rawSnapshot.substring(0, it),
                        )
                    },
                ),
                journalOffset, w.now,
            ),
        )
        while (commitGuards.size > 12) commitGuards.removeAt(0)
        anchor = null; clearPending()
        consecutiveRepairs = 0
        // Bien chot: journalRest da day du toi word vua chot,
        // guard cu sua ngay neu segment la dang hoan duy nhat.
        verifyGuard(immediate = true)
        scheduleGuardChecks()
    }
    fun onUpdateSelection(ns: Int, ne: Int, cs: Int, ce: Int) {
        selStart = ns; selEnd = ne
        if (repairDepth > 0) return
        val ownEcho = consumeOwnEcho(ns, cs, ce)
        if (!ownEcho) {
            log("UNMATCHED-ECHO ns=$ns cs=$cs ce=$ce raw='$raw' journal='$journal' eg='${editGuard?.prefix}|${editGuard?.tail}' editor='${ed.text}' cursor=${ed.cursor}")
        }
        if (!ownEcho && ns == ne && ns >= 0 && cs < 0 &&
            ed.text.isNotEmpty()
        ) {
            if (tryEditGuardResplit(ns)) return
            // Echo cham co the bi cham moi hon thay the
            // (double-tap/tap-end echo den sau khi go
            // xong): hoan recovery 350ms cho echo cham
            // moi nhat, tru tach raw dang go can dung
            // vi tri ngay cho phim tiep theo.
            if (raw.isNotEmpty() &&
                tryLateTapRecovery(ns)
            ) {
                pendingTapPos = -1; return
            }
            notePendingTap(ns)
        }
        // Gui/xoa o khi raw dang mo (v6.1 clear-sync):
        // editor trong chung minh duoc thi discard buffer
        // + guard, khong finish-keep hoi chu vao o trong.
        if (raw.isNotEmpty() && ed.text.isEmpty() &&
            probeLag == 0 && appendLag == 0
        ) {
            // Lenh xoa xep hang vua ap dung sau khi token
            // moi mo: editor trong tam thoi, token moi
            // con song trong hang doi setComposing.
            if (recentDeleteToken()) return
            discard(); return
        }
        if (ed.text.isEmpty() &&
            (commitGuards.isNotEmpty() ||
                journal.isNotEmpty() || editGuard != null ||
                raw.isNotEmpty())
        ) {
            if (recentDeleteToken()) return
            // v6.9 vong 7: editor trong tam thoi do hang
            // doi ap dung tre (lenh xoa sua hoi sinh ap
            // dung truoc lenh chen token moi) khong phai
            // gui tin: capture sent guard luc nay ghi
            // model token moi thanh tin da gui roi xoa
            // chinh no khi lenh chen ap dung (mat em).
            // Hoan quyet dinh: hang doi dung ma editor
            // van trong/dang hoi sinh thi moi capture +
            // huy journal cu, tach phan go moi neu co.
            if (appendLag >= 1 || probeLag >= 1 ||
                w.now - guardRepairAt < 700
            ) {
                schedulePendingClear()
                return
            }
            if (raw.isEmpty()) {
                captureSentGuard()
                cancelGuards(); return
            }
        }
        if (sentVariants.isNotEmpty()) verifySentGuard()
        // Nhay con tro giua doan khi raw rong: sau con tro
        // con chu, guard/journal + trang thai token cu
        // khong con dung vi tri, huy het truoc khi go tiep
        // (khong thi guard nhan doi duoi sau con tro).
        // Snapshot/revert cat chu thi con tro o cuoi van
        // ban, sau con tro rong, khong vao nhanh nay.
        if (editGuard != null) {
            // Raw dang mo giua doan: echo cham/revert/
            // snapshot teleport khong phai nhay con tro.
            // Van ban nguyen + con tro dung mo hinh = echo
            // cham, giu raw. Van ban nguyen + con tro cho
            // khac = cham that, chot word + chup lai diem
            // chia. Van ban lech mo hinh = editor ghi de,
            // giu raw, edit guard dung lai sau on dinh.
            val eg = editGuard!!
            val expBefore = eg.prefix + journal.toString() +
                composed()
            val expAfter = eg.tail
            val beforeNow = readBefore(
                maxOf(4096, expBefore.length + 256),
            )
            val afterNow = ed.getTextAfterCursor(
                maxOf(4096, expAfter.length + 256),
            )
            if (beforeNow != null && afterNow != null) {
                // Echo stage cu (doc tre/stale): hinh hoc
                // dung stage truoc trong mo hinh thi giu
                // raw, khong finish token giua chung
                // (dda + x thanh dax khi snapshot tre).
                val modelRegionStart = expBefore.length -
                    composed().length
                val staleStageEcho = raw.isNotEmpty() &&
                    ns == ne && stages.any {
                        val stageEnd = modelRegionStart +
                            it.composed.length
                        ns == stageEnd &&
                            (cs == modelRegionStart &&
                                ce == stageEnd || cs < 0)
                    } && ns != expBefore.length
                if (staleStageEcho) return
                when {
                    beforeNow == expBefore &&
                        afterNow == expAfter -> return
                    beforeNow + afterNow ==
                        expBefore + expAfter &&
                        (afterNow == expAfter ||
                            (w.now - lastBackspaceAt < 700 &&
                                beforeNow.length <
                                expBefore.length)) -> {
                        // Xoa/chen xep hang chua ap dung:
                        // giu mo hinh, khong chup lai diem
                        // chia theo anh chup giua chung.
                        verifyEditGuard(); return
                    }
                    beforeNow + afterNow ==
                        expBefore + expAfter &&
                        (raw.isNotEmpty() ||
                            (eg.capturedRawOpen &&
                                journal.isEmpty() &&
                                w.now - eg.at < 2000)) &&
                        afterNow.isEmpty() &&
                        expAfter.isNotEmpty() -> {
                        // Snapshot/revert teleport con tro
                        // ve cuoi khi raw dang mo giua doan
                        // (ke ca raw vua chot do cham, echo
                        // teleport trung hinh hoc stage cu):
                        // dua ve diem mo hinh, giu raw/model.
                        withRepair {
                            ed.setSelection(expBefore.length)
                        }
                        recordOwnEcho(expBefore.length)
                        return
                    }
                    beforeNow + afterNow ==
                        expBefore + expAfter -> {
                        if (raw.isNotEmpty()) {
                            ed.finishComposingText()
                            raw.clear(); regionStart = -1
                            committedText = ""; anchor = null
                            clearPending()
                        }
                        val keepPrefix = beforeNow
                        val keepTail = afterNow
                        cancelGuards()
                        // Giu mo hinh ke ca tail rong (cham
                        // cuoi/teleport snapshot): lenh hen
                        // truoc ban sau van dung lai duoc.
                        editGuard = EditGuard(
                            keepPrefix, keepTail, w.now,
                        )
                        scheduleGuardRecheck()
                        return
                    }
                    else -> {
                        verifyEditGuard(); return
                    }
                }
            }
        }
        if (raw.isEmpty() &&
            (commitGuards.isNotEmpty() ||
                journal.isNotEmpty() || rewriteMode ||
                editGuard != null) &&
            ed.getTextAfterCursor(1)?.isNotEmpty() == true
        ) {
            val egJump = captureEditGuard(ns)
            // Echo/queue tre con tro giua van ban tam thoi
            // ma khong chup duoc mo hinh: khong huy
            // journal/tombstone, guard con can de sua
            // hoi sinh sau khi hang doi on dinh.
            if (egJump == null &&
                (appendLag >= 1 || probeLag >= 1)
            ) {
                return
            }
            resetSession()
            assignEditGuard(egJump)
            return
        }
        if (raw.isEmpty() && commitGuards.isNotEmpty() &&
            w.now - lastGuardVerifyAt >= 40
        ) {
            verifyGuard()
        }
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
            // Sau con tro con chu = nhay that giua doan
            // (cham pos5 khi raw anh dang mo, pos2 giua
            // không): moi suppression echo-tre deu khong
            // ap dung, chot giu chu tai cho roi go tiep tai
            // vi tri moi. Echo tre/snapshot cat thi con
            // tro o cuoi van ban, sau con tro rong.
            val afterCursorEmpty =
                ed.getTextAfterCursor(1)?.isEmpty() != false
            // Echo cham dung hinh hoc stage cu + duoi that
            // con nguyen composed hien tai = echo tre,
            // ke ca sau con tro con chu (chen giua doan).
            if (mf.verdict ==
                EditorCompat.MeasuredVerdict.HONORED &&
                regionStart >= 0 && cs == regionStart &&
                stages.any {
                    ce == regionStart + it.composed.length &&
                        ns == ce
                }
            ) {
                finish = false
            }
            if (afterCursorEmpty) {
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
            // Echo lenh xep hang cu (apply-delay/sau gui
            // tin) khong duoc finish token moi dang mo:
            // hinh hoc echo khong khop cuoi vung composing
            // hien tai va duoi do khong honored thi giu
            // raw, guard/recovery xu ly sau on dinh.
            if (appendLag >= 1 &&
                mf.verdict !=
                EditorCompat.MeasuredVerdict.HONORED &&
                (regionStart < 0 ||
                    ne != regionStart + composed().length)
            ) {
                finish = false
            }
        }
        if (!finish && regionStart >= 0 &&
            ns >= 0 && ns == ne &&
            ns != regionStart + composed().length &&
            ed.getTextAfterCursor(1)?.isNotEmpty() == true
        ) {
            // Sau con tro con chu ma con tro roi cuoi vung
            // composing: nhay that ke ca anh chup truoc con
            // tro tre van ket thuc bang composed (stale
            // read) lam shouldFinishWithoutCandidates tha.
            finish = true
        }
        if (!finish) {
            verifyPending(fromSelection = true)
            regionStart = ComposingEchoGuard.regionStartAfter(
                regionStart, cs, ce, composed().length, ns, ne,
            )
        } else {
            // Echo snapshot cat van ban trong nhu nhay con
            // tro: guard sua hau to bi cat truoc khi huy
            // guard, nhay con tro that hau to nguyen thi
            // guard honored/unknown khong sua gi.
            val guardRepaired =
                verifyGuard(immediate = true)
            if (guardRepaired && raw.isNotEmpty() &&
                ed.getTextAfterCursor(1)?.isEmpty() != false &&
                measureTail(composed()).verdict ==
                EditorCompat.MeasuredVerdict.HONORED
            ) {
                // Echo snapshot/revert teleport trong nhu
                // nhay con tro, guard vua dung lai duoi
                // dung composed tai cuoi van ban: huy
                // finish, giu raw go tiep (kiee + m ->
                // kiểm, khong tach token thanh m/r).
                regionStart = selEnd - composed().length
                return
            }
            val word =
                TelexEngine.composeForCommit(raw.toString())
            if (!rewriteMode) verifyPending(false)
            if (raw.isNotEmpty()) {
                val afterNonEmpty =
                    ed.getTextAfterCursor(1)
                        ?.isNotEmpty() == true
                if (afterNonEmpty) {
                    // Nhay giua doan: chu composing da nam
                    // tai vi tri cu, chi go span. commit/
                    // setComposing tai con tro moi chen
                    // trung word (anh -> anhem anh).
                    ed.finishComposingText()
                } else if (appendLag >= 1) {
                    ed.commitText(word)
                } else {
                    if (!rewriteMode && word != composed()) {
                        ed.setComposingText(word)
                    }
                    ed.finishComposingText()
                }
            }
            // Edit guard da chup dung intent o verifyGuard
            // (nhay con tro) thi khong chup lai tu anh chup
            // literal sau khi journal da huy (anh dd de
            // anh đ).
            val egFinish = if (editGuard == null) {
                captureEditGuard(ns)
            } else {
                null
            }
            // v6.9 vong 7: snapshot cat/garble van ban
            // trong nhu nhay con tro, capture edit guard
            // that bai ma editor la dang hoan cua intent:
            // giu journal + ghi word vao journal nhu da
            // chot, model/send guard con model de dung
            // lai + chong hoi sinh luc gui. Huy sach thi
            // model mat, chu cu hoi sinh khong ai xoa.
            val intentFinish = (journalBase ?: "") +
                journal.toString() + word
            if (egFinish == null && editGuard == null &&
                ed.text.isNotEmpty() &&
                (EditorCompat.isRevertFormOf(
                    ed.text, intentFinish,
                ) || EditorCompat.isModelGarble(
                    ed.text, intentFinish,
                ))
            ) {
                val journalOffset = journal.length
                if (journalBase == null && anchor != null) {
                    val prefix =
                        journal.substring(0, journalOffset)
                    journalBase = if (prefix.isNotEmpty() &&
                        anchor!!.endsWith(prefix)
                    ) {
                        anchor!!.dropLast(prefix.length)
                    } else {
                        anchor
                    }
                }
                journal.append(word)
                commitGuards.add(
                    Guard(
                        journalBase?.let {
                            (it + journal.substring(
                                0, journalOffset,
                            )).takeLast(48)
                        } ?: anchor, word,
                        EditorCompat.revertVariants(
                            word, raw.toString(),
                            stages.map { it.composed },
                            (1..raw.length).map {
                                TelexEngine.compose(
                                    raw.substring(0, it),
                                )
                            },
                        ),
                        journalOffset, w.now,
                    ),
                )
                raw.clear(); regionStart = -1
                committedText = ""; anchor = null
                clearPending()
                scheduleGuardChecks()
                return
            }
            val keepEg = editGuard
            raw.clear(); regionStart = -1; committedText = ""
            anchor = null; clearPending(); cancelGuards()
            assignEditGuard(egFinish ?: keepEg)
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
    ime.trace = System.getenv("V69TRACE") == "1"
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
    lastRunaway = w.runaway
    return ed.text
}
var lastRunaway = false

// Script: String = go phim, Int = cham con tro tai vi tri,
// Long = cho them ms (khong go).
fun v69RunScript(
    kind: V69EditorKind, delay: Long, echoDelay: Long,
    interval: Long, context: String, script: List<Any>,
    candidatesMode: Int = 0,
): String {
    val w = V69World()
    val ed = V69Editor(w, kind, delay, context)
    ed.echoDelay = echoDelay; ed.candidatesMode = candidatesMode
    val ime = V69Ime(w, ed); ed.ime = ime
    ime.trace = System.getenv("V69TRACE") == "1"
    ime.selStart = context.length; ime.selEnd = context.length
    var t = 0L
    for (step in script) {
        when (step) {
            is Long -> t += step
            is Boolean -> {
                w.at(t) { ed.clearField(); ime.discard(); ime.cancelGuards() }
                t += interval
            }
            is Int -> {
                val pos = step
                w.at(t) { ed.tapCursor(pos) }
                t += interval
            }
            is String -> for (ch in step) {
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
        }
    }
    w.drain()
    lastRunaway = w.runaway
    return ed.text
}

val V69_PARA_RAW = "chaof anh, em ddax kieemr tra server mail " +
    "rooif. database cuar shop vaf drama ddeeuf oonr, cook vaf " +
    "welcome khoong looix. tieengs vieetj gox dduowjc, ddawtj " +
    "maajt khaaur mowis cho office, gias hangf 150.000dd. anh " +
    "xem giups em ticket nayf nhes, caafn gaaps truowcs 9h30 " +
    "ngayf mai. dessign musse pheej keue dajaaaaa doajaaa " +
    "happy afuck "
val V69_PARA_EXPECTED = "chào anh, em đã kiểm tra server mail " +
    "rồi. database của shop và drama đều ổn, cook và welcome " +
    "không lỗi. tiếng việt gõ được, đặt mật khẩu mới cho " +
    "office, giá hàng 150.000đ. anh xem giúp em ticket này " +
    "nhé, cần gấp trước 9h30 ngày mai. design musse phệ keue " +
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
        "pheej" to "phệ", "keue" to "keue",
        "dessign" to "design", "musse" to "musse",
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
    // v6.9 vong 2 regression tester: cau ngan lap tu editor
    // NORMAL moi toc do, xoa chu da chot, hoom nay hoom mai.
    val shortCases = listOf(
        "anh anh anh " to "anh anh anh ",
        "server mail server " to "server mail server ",
        "cook shop cook " to "cook shop cook ",
        "hoom nay hoom mai " to "hôm nay hôm mai ",
        "em ddax kieemr tra, em ddax guwir " to
            "em đã kiểm tra, em đã gửi ",
        "chaof chaof chaof " to "chào chào chào ",
        "cook \b\b\b\b\bshop " to "shop ",
        "anh anh \b\b\b\b\b\b\b\b\bserver " to "server ",
        "chaof anh chaof em " to "chào anh chào em ",
        "ddax ddax ddax " to "đã đã đã ",
    )
    for ((rawCase, expCase) in shortCases) {
        for (interval in listOf(10L, 25L, 40L, 70L, 120L, 200L)) {
            val got = v69Run(
                V69EditorKind.NORMAL, 0, 0, interval, "",
                rawCase, 0,
            )
            check(
                "short-repeat int=$interval '$rawCase'",
                got == expCase && !lastRunaway, "'$got'",
            )
        }
    }
    // guardPlan don vi: dinh danh duy nhat, khong lastIndexOf
    fun gp(
        anchor: String, word: String, variants: Set<String>,
        journalRest: String, after: String,
        current: String = "",
    ) = EditorCompat.guardPlan(
        anchor, word, variants, journalRest, emptyList(),
        current, 40, after, 400,
    )
    check(
        "gp lap anh honored",
        gp("anh ", "anh", setOf("a", "an"), " anh ",
            "anh anh anh ").verdict ==
            EditorCompat.GuardVerdict.HONORED,
    )
    check(
        "gp token dang go khong sua",
        gp("hôm ", "nay", setOf("n", "na"), " hôm ",
            "hôm nay hôm ma", "ma").verdict ==
            EditorCompat.GuardVerdict.HONORED,
    )
    check(
        "gp hoan duy nhat repair",
        gp("", "chào", setOf("chao", "chaof"), " anh ",
            "chao anh ").let {
            it.verdict == EditorCompat.GuardVerdict.REPAIR &&
                it.segment == "chao"
        },
    )
    check(
        "gp chu user khong thuoc variant",
        gp("", "chào", setOf("chao"), " anh ",
            "mai anh ").verdict ==
            EditorCompat.GuardVerdict.UNKNOWN,
    )
    check(
        "gp rest lech journal unknown",
        gp("", "chào", setOf("chao"), " anh ",
            "chao em ").verdict ==
            EditorCompat.GuardVerdict.UNKNOWN,
    )
    check(
        "gp chua separator khong sua",
        gp("chào ", "chào", setOf("chao", "chà"), "",
            "chào chà", "chà").verdict ==
            EditorCompat.GuardVerdict.UNKNOWN,
    )
    // Ho tu sau cau Viet proven d=60/i=30 + d=300 (tester):
    // moi lop revert/snapshot, cau mo dau tieng Viet da
    // proven transform roi token Anh/Viet.
    val provenCases = listOf(
        "chaof anh, cook shop server drama welcome " to
            "chào anh, cook shop server drama welcome ",
        "em ddax kieemr tra, database office ticket " to
            "em đã kiểm tra, database office ticket ",
        "tieengs vieetj gox dduowjc, pheej keue dessign " to
            "tiếng việt gõ được, phệ keue design ",
    )
    for ((rawCase, expCase) in provenCases) {
        for (kind in listOf(
            V69EditorKind.REVERT_PREV_ASYNC,
            V69EditorKind.REVERT_LITERAL_ASYNC,
            V69EditorKind.SNAPSHOT_OVERWRITE,
            V69EditorKind.SPAN_LOST_RENDER,
            V69EditorKind.SPAN_LOST_TRANSFORM,
        )) {
            for ((d, i) in listOf(
                60L to 30L, 300L to 30L, 150L to 15L,
                250L to 15L, 70L to 70L, 120L to 50L,
            )) {
                val got = v69Run(kind, d, 30, i, "", rawCase, 0)
                check(
                    "proven $kind d=$d i=$i '$rawCase'",
                    got == expCase && !lastRunaway, "'$got'",
                )
            }
        }
    }
    // Luoi timing day doan van tron Anh-Viet moi lop editor:
    // delay quanh timer 70/120/150/200/250/320, interval
    // quanh cac moc do, ke ca APPLY_DELAY delay >= interval
    // (appendLag chan sua theo anh chup tre).
    var denseTotal = 0
    var denseBreaks = 0
    val denseByKind = mutableMapOf<String, Int>()
    for (kind in V69EditorKind.values()) {
        for (delay in listOf(
            0L, 20L, 40L, 60L, 70L, 90L, 120L, 150L,
            200L, 250L, 300L, 400L,
        )) {
            for (echoDelay in listOf(0L, 30L, 70L, 120L)) {
                for (interval in listOf(
                    15L, 30L, 50L, 70L, 100L, 150L, 250L,
                )) {
                    denseTotal++
                    val text = v69Run(
                        kind, delay, echoDelay, interval,
                        "", V69_PARA_RAW, 0,
                    )
                    if (text != V69_PARA_EXPECTED ||
                        lastRunaway
                    ) {
                        denseBreaks++
                        denseByKind[kind.name] =
                            (denseByKind[kind.name] ?: 0) + 1
                        if (denseBreaks <= 10) {
                            var i = 0
                            while (i < minOf(
                                    text.length,
                                    V69_PARA_EXPECTED.length,
                                ) &&
                                text[i] ==
                                V69_PARA_EXPECTED[i]
                            ) {
                                i++
                            }
                            println(
                                "DENSE-BREAK $kind d=$delay " +
                                    "echo=$echoDelay " +
                                    "int=$interval @$i got='" +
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
    println(
        "dense paragraph total=$denseTotal " +
            "breaks=$denseBreaks byKind=$denseByKind",
    )
    check("dense paragraph breaks=0", denseBreaks == 0)
    // Doan van phu tron Anh-Viet/lap tu/so/dau cau, luoi
    // con delay/interval/echo moi lop editor.
    val extraParas = listOf(
        ("anh anh, server mail server ddeeuf oonr, cook " +
            "shop cook khoong looix. em ddax guwir ticket, " +
            "anh xem giups em nhes ") to
            ("anh anh, server mail server đều ổn, cook " +
                "shop cook không lỗi. em đã gửi ticket, " +
                "anh xem giúp em nhé "),
        ("hoom nay hoom mai, database office drama " +
            "welcome. gias 150.000dd, caafn gaaps truowcs " +
            "9h30, ddawtj maajt khaaur mowis ") to
            ("hôm nay hôm mai, database office drama " +
                "welcome. giá 150.000đ, cần gấp trước " +
                "9h30, đặt mật khẩu mới "),
        ("chaof chaof, tieengs vieetj gox dduowjc, " +
            "pheej keue dessign musse happy afuck. " +
            "dajaaaaa doajaaa, server server mail ") to
            ("chào chào, tiếng việt gõ được, " +
                "phệ keue design musse happy afuck. " +
                "dạaaaaa doạaaa, server server mail "),
    )
    var extraTotal = 0
    var extraBreaks = 0
    for ((rawPara, expPara) in extraParas) {
        for (kind in V69EditorKind.values()) {
            for (delay in listOf(0L, 60L, 150L, 300L)) {
                for (echoDelay in listOf(0L, 70L)) {
                    for (interval in listOf(
                        15L, 30L, 70L, 150L,
                    )) {
                        extraTotal++
                        val text = v69Run(
                            kind, delay, echoDelay, interval,
                            "", rawPara, 0,
                        )
                        if (text != expPara || lastRunaway) {
                            extraBreaks++
                            if (extraBreaks <= 5) {
                                println(
                                    "EXTRA-BREAK $kind " +
                                        "d=$delay " +
                                        "echo=$echoDelay " +
                                        "int=$interval " +
                                        "got='$text'",
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    println(
        "extra paragraphs total=$extraTotal " +
            "breaks=$extraBreaks",
    )
    check("extra paragraphs breaks=0", extraBreaks == 0)
    // === Vong 3: regression tester vong 2 ===
    // 1. Nhay con tro giua doan raw rong roi go: guard/
    // journal phai huy, khong nhan doi duoi.
    for (kind in V69EditorKind.values()) {
        for (echo in listOf(0L, 40L, 120L)) {
            for (interval in listOf(15L, 30L, 70L, 150L)) {
                for (cand in listOf(0, 1)) {
                    val got = v69RunScript(
                        kind, 0, echo, interval, "",
                        listOf(
                            "chaof anh server mail ", 5, "em ",
                        ), cand,
                    )
                    check(
                        "cursor-jump $kind echo=$echo " +
                            "int=$interval cand=$cand",
                        got == "chào em anh server mail " &&
                            !lastRunaway, "'$got'",
                    )
                }
            }
        }
    }
    // Sua giua doan nhieu vi tri + go token Viet/Anh.
    for ((pos, ins, exp) in listOf(
        Triple(0, "em ", "em chào anh server mail "),
        Triple(9, "ddax ", "chào anh đã server mail "),
        Triple(16, "cook ", "chào anh server cook mail "),
        Triple(5, "khoong ", "chào không anh server mail "),
    )) {
        for (echo in listOf(0L, 120L)) {
            val got = v69RunScript(
                V69EditorKind.NORMAL, 0, echo, 30, "",
                listOf("chaof anh server mail ", pos, ins), 0,
            )
            check(
                "cursor-jump-pos$pos echo=$echo",
                got == exp && !lastRunaway, "'$got'",
            )
        }
    }
    // 2. Chat ngan lap tu revert/snapshot tre.
    val repeatCases = listOf(
        "khoong khoong, dduowjc khoong " to
            "không không, được không ",
        "cook cook shop shop drama drama happy happy " to
            "cook cook shop shop drama drama happy happy ",
        "khoong khoong khoong, shop shop cook cook " to
            "không không không, shop shop cook cook ",
        "chaof chaof anh anh server server mail mail " to
            "chào chào anh anh server server mail mail ",
    )
    for ((rawCase, expCase) in repeatCases) {
        for ((kind, d, e, i) in listOf(
            listOf(
                V69EditorKind.REVERT_LITERAL_ASYNC,
                300L, 120L, 30L,
            ),
            listOf(
                V69EditorKind.SNAPSHOT_OVERWRITE,
                47L, 17L, 19L,
            ),
            listOf(
                V69EditorKind.SNAPSHOT_OVERWRITE,
                337L, 149L, 30L,
            ),
            listOf(
                V69EditorKind.REVERT_PREV_ASYNC,
                300L, 120L, 30L,
            ),
            listOf(
                V69EditorKind.REVERT_LITERAL_ASYNC,
                61L, 0L, 9L,
            ),
            listOf(
                V69EditorKind.SNAPSHOT_OVERWRITE,
                337L, 149L, 9L,
            ),
        )) {
            val got = v69Run(
                kind as V69EditorKind, d as Long,
                e as Long, i as Long, "", rawCase, 0,
            )
            check(
                "repeat-late $kind d=$d echo=$e int=$i " +
                    "'$rawCase'",
                got == expCase && !lastRunaway, "'$got'",
            )
        }
    }
    // Context san + snapshot tre khong cut chu.
    for (ctx in listOf(
        "chào anh, ", "em đã kiểm tra server mail rồi. ",
        "anh xem giúp em ",
    )) {
        for (interval in listOf(9L, 19L, 30L, 70L)) {
            val got = v69Run(
                V69EditorKind.SNAPSHOT_OVERWRITE, 337, 149,
                interval, ctx,
                "cook shop khoong dduowjc drama ", 0,
            )
            check(
                "ctx-snapshot int=$interval '$ctx'",
                got == ctx +
                    "cook shop không được drama " &&
                    !lastRunaway, "'$got'",
            )
        }
    }
    // 3+4. Xoa xuyen bien da chot roi go lai, moi lop/
    // timing ke ca d337/echo149, d61/int9.
    val deleteCases = listOf(
        ("kieemr tra" + "\b".repeat(8) + "shop ") to "shop ",
        ("kieemr tra" + "\b".repeat(8) + "khoong ") to
            "không ",
        ("chaof anh server " +
            "\b".repeat(18) + "cook ") to "cook ",
        ("khoong dduowjc " +
            "\b".repeat(5) + "shop ") to "không shop ",
    )
    for ((rawCase, expCase) in deleteCases) {
        for (kind in V69EditorKind.values()) {
            for ((d, e, i) in listOf(
                Triple(0L, 0L, 30L),
                Triple(337L, 149L, 30L),
                Triple(61L, 0L, 9L),
                Triple(300L, 120L, 30L),
                Triple(47L, 17L, 19L),
            )) {
                val got = v69Run(
                    kind, d, e, i, "", rawCase, 0,
                )
                check(
                    "delete-cross $kind d=$d echo=$e " +
                        "int=$i",
                    got == expCase && !lastRunaway,
                    "'$got' exp='$expCase'",
                )
            }
        }
    }

    // Vong 4 regression tester vong 3:
    // 1. Nhay con tro raw dang mo moi lop editor.
    for (kind in V69EditorKind.values()) {
        for (echo in listOf(0L, 40L, 120L)) {
            for (interval in listOf(15L, 30L, 70L)) {
                for (cand in listOf(0, 1)) {
                    val got1 = v69RunScript(
                        kind, 0, echo, interval, "",
                        listOf("chaof anh", 5, "em "), cand,
                    )
                    check(
                        "v4 jump-raw1 $kind echo=$echo " +
                            "int=$interval cand=$cand",
                        got1 == "chào em anh" &&
                            !lastRunaway, "'$got1'",
                    )
                    val got2 = v69RunScript(
                        kind, 0, echo, interval, "",
                        listOf("khoong", 2, "x "), cand,
                    )
                    check(
                        "v4 jump-raw2 $kind echo=$echo " +
                            "int=$interval cand=$cand",
                        got2 == "khx ông" && !lastRunaway,
                        "'$got2'",
                    )
                }
            }
        }
    }
    // 2. Nhay giua/dau doan + xoa dau doan (timing echo
    // toi truoc khi go tiep; echo cham den muon sau khi
    // editor teleport la residual ghi trong bao cao).
    for (kind in V69EditorKind.values()) {
        for ((d, e, i) in listOf(
            Triple(0L, 0L, 30L),
            Triple(150L, 0L, 70L),
        )) {
            val mid = v69RunScript(
                kind, d, e, i, "",
                listOf("chaof anh server mail ", 5, "em "), 0,
            )
            check(
                "v4 jumpmid $kind d=$d echo=$e int=$i",
                mid == "chào em anh server mail " &&
                    !lastRunaway, "'$mid'",
            )
            val head = v69RunScript(
                kind, d, e, i, "",
                listOf("chaof anh ", 0, "em "), 0,
            )
            check(
                "v4 jumphead $kind d=$d echo=$e int=$i",
                head == "em chào anh " && !lastRunaway,
                "'$head'",
            )
            val delHead = v69RunScript(
                kind, d, e, i, "",
                listOf(
                    "chaof anh server ", 5,
                    "\b\b\b\b\b\bem ",
                ), 0,
            )
            check(
                "v4 jumpdelhead $kind d=$d echo=$e int=$i",
                delHead == "em anh server " &&
                    !lastRunaway, "'$delHead'",
            )
        }
    }
    // 3. Token ngan/so dau cau apply-delay + stale-read.
    for (kind in listOf(
        V69EditorKind.APPLY_DELAY,
        V69EditorKind.STALE_READ,
    )) {
        for (d in listOf(0L, 30L, 60L, 150L, 300L, 337L)) {
            for (e in listOf(0L, 30L, 120L, 149L)) {
                for (i in listOf(9L, 17L, 30L, 70L)) {
                    val got = v69Run(
                        kind, d, e, i, "",
                        "9h30 aa chaof ", 0,
                    )
                    check(
                        "v4 short-token $kind d=$d " +
                            "echo=$e int=$i",
                        got == "9h30 â chào " &&
                            !lastRunaway, "'$got'",
                    )
                }
            }
        }
    }
    // 4. Chat lap revert tre + xoa xuyen bien d263/int17.
    for (kind in listOf(
        V69EditorKind.REVERT_PREV_ASYNC,
        V69EditorKind.REVERT_LITERAL_ASYNC,
    )) {
        for ((d, e, i) in listOf(
            Triple(263L, 70L, 17L),
            Triple(300L, 120L, 30L),
            Triple(337L, 149L, 30L),
        )) {
            val got = v69Run(
                kind, d, e, i, "",
                "chaof chaof chaof chaof ", 0,
            )
            check(
                "v4 chaofx4 $kind d=$d echo=$e int=$i",
                got == "chào chào chào chào " &&
                    !lastRunaway, "'$got'",
            )
            val del = v69Run(
                kind, d, e, i, "",
                "kieemr tra" + "\b".repeat(8) + "shop ",
                0,
            )
            check(
                "v4 delcross $kind d=$d echo=$e int=$i",
                del == "shop " && !lastRunaway, "'$del'",
            )
        }
    }
    // 5. Gui/xoa o: raw mo va raw rong guard con song
    // khong hoi chu vao o trong.
    for (kind in V69EditorKind.values()) {
        val sentRaw = v69RunScript(
            kind, 0, 0, 30, "",
            listOf("chaof anh", true, "em "), 0,
        )
        check(
            "v4 send-raw $kind",
            sentRaw == "em " && !lastRunaway,
            "'$sentRaw'",
        )
        val sentGuard = v69RunScript(
            kind, 0, 0, 30, "",
            listOf("chaof anh ", true, "em "), 0,
        )
        check(
            "v4 send-guard $kind",
            sentGuard == "em " && !lastRunaway,
            "'$sentGuard'",
        )
    }
    // === Vong 5 regression tester vong 4 ===
    // 1. Chen token Viet "ddax " giua doan da on dinh,
    // editor revert/snapshot chinh token do d150 echo0.
    for (kind in listOf(
        V69EditorKind.REVERT_LITERAL_ASYNC,
        V69EditorKind.REVERT_PREV_ASYNC,
        V69EditorKind.SNAPSHOT_OVERWRITE,
    )) {
        for (i in listOf(83L, 120L)) {
            val got = v69RunScript(
                kind, 150, 0, i, "",
                listOf(
                    "chaof anh server mail ", 600L, 9,
                    "ddax ",
                ), 0,
            )
            check(
                "v5 jumpmid-vn-stable $kind int=$i",
                got == "chào anh đã server mail " &&
                    !lastRunaway, "'$got'",
            )
        }
    }
    // 2. Echo cham den muon NORMAL: echo>=60 int50,
    // echo100-120 int83-120, cho 300-600ms sau cham
    // van khong nhan doi duoi (token Viet + token Anh).
    for ((e, i) in listOf(
        60L to 50L, 100L to 83L, 120L to 83L,
        120L to 120L, 100L to 120L,
    )) {
        for (wait in listOf(0L, 300L, 600L)) {
            val gotVn = v69RunScript(
                V69EditorKind.NORMAL, 0, e, i, "",
                listOf(
                    "chaof anh server mail ", 9, wait,
                    "ddax ",
                ), 0,
            )
            check(
                "v5 jumpmid-vn-echo echo=$e int=$i " +
                    "wait=$wait",
                gotVn == "chào anh đã server mail " &&
                    !lastRunaway, "'$gotVn'",
            )
            val gotEn = v69RunScript(
                V69EditorKind.NORMAL, 0, e, i, "",
                listOf(
                    "chaof anh server mail ", 5, wait,
                    "em ",
                ), 0,
            )
            check(
                "v5 jumpmid-en-echo echo=$e int=$i " +
                    "wait=$wait",
                gotEn == "chào em anh server mail " &&
                    !lastRunaway, "'$gotEn'",
            )
        }
    }
    // 3. Gui tin nhanh: revert/snapshot/apply-delay hen
    // truoc gui ban sau o trong khong hoi chu cu.
    for (kind in listOf(
        V69EditorKind.REVERT_PREV_ASYNC,
        V69EditorKind.REVERT_LITERAL_ASYNC,
        V69EditorKind.SNAPSHOT_OVERWRITE,
        V69EditorKind.APPLY_DELAY,
    )) {
        for ((d, e, i) in listOf(
            Triple(83L, 0L, 30L), Triple(150L, 0L, 30L),
            Triple(263L, 70L, 83L), Triple(337L, 0L, 83L),
            Triple(150L, 70L, 83L),
        )) {
            val got = v69RunScript(
                kind, d, e, i, "",
                listOf("chaof anh ", true, "em chaof "),
                0,
            )
            check(
                "v5 send-fast $kind d=$d echo=$e int=$i",
                got == "em chào " && !lastRunaway,
                "'$got'",
            )
        }
    }
    for (kind in listOf(
        V69EditorKind.REVERT_PREV_ASYNC,
        V69EditorKind.REVERT_LITERAL_ASYNC,
        V69EditorKind.SNAPSHOT_OVERWRITE,
        V69EditorKind.APPLY_DELAY,
    )) {
        for ((d, i) in listOf(
            150L to 30L, 263L to 83L, 83L to 30L,
        )) {
            val got = v69RunScript(
                kind, d, 0, i, "",
                listOf(
                    "chaof anh server mail ", true,
                    "em chaof anh ",
                ), 0,
            )
            check(
                "v5 send-fast-long $kind d=$d int=$i",
                got == "em chào anh " && !lastRunaway,
                "'$got'",
            )
            val gotWait = v69RunScript(
                kind, d, 0, i, "",
                listOf(
                    "chaof anh ", true, 600L, "em chaof ",
                ), 0,
            )
            check(
                "v5 send-wait $kind d=$d int=$i",
                gotWait == "em chào " && !lastRunaway,
                "'$gotWait'",
            )
        }
    }
    // 4. Xoa xuyen bien APPLY_DELAY d263 int83 khong
    // mat chu dau token ("ook" thua).
    for ((rawCase, expCase) in listOf(
        ("cook" + "\b".repeat(4)) to "",
        ("cook" + "\b".repeat(4) + "shop ") to "shop ",
        ("chaof anh cook" + "\b".repeat(4) +
            "shop ") to "chào anh shop ",
        ("kieemr tra" + "\b".repeat(8) + "shop ") to
            "shop ",
        ("chaof anh server " + "\b".repeat(18) +
            "cook ") to "cook ",
    )) {
        for ((d, e, i) in listOf(
            Triple(263L, 0L, 83L), Triple(263L, 70L, 83L),
            Triple(150L, 0L, 50L),
        )) {
            val got = v69Run(
                V69EditorKind.APPLY_DELAY, d, e, i, "",
                rawCase, 0,
            )
            check(
                "v5 delcross-apply d=$d echo=$e int=$i " +
                    "'$rawCase'",
                got == expCase && !lastRunaway,
                "'$got' exp='$expCase'",
            )
        }
    }
    // Oracle phan loai ro: luoon=luôn, khaaur=khẩu,
    // 2.450.000dd=2.450.000đ (engine + doan van editor).
    check(
        "v5 oracle luoon",
        TelexEngine.composeForCommit("luoon") == "luôn",
        TelexEngine.composeForCommit("luoon"),
    )
    check(
        "v5 oracle khaaur",
        TelexEngine.composeForCommit("khaaur") == "khẩu",
        TelexEngine.composeForCommit("khaaur"),
    )
    for (kind in V69EditorKind.values()) {
        for ((d, e, i) in listOf(
            Triple(0L, 0L, 30L), Triple(150L, 0L, 83L),
            Triple(263L, 70L, 83L),
        )) {
            val got = v69Run(
                kind, d, e, i, "",
                "luoon khaaur, gias 2.450.000dd ", 0,
            )
            check(
                "v5 oracle-para $kind d=$d echo=$e int=$i",
                got == "luôn khẩu, giá 2.450.000đ " &&
                    !lastRunaway, "'$got'",
            )
        }
    }

    // === Vong 6 regression tester vong 5 ===
    // 1. Cho doan on dinh 733ms roi cham giua doan, go
    // ngay khi echo cham chua toi (echo>=interval):
    // moi lop editor ke ca NORMAL khong garble.
    for (kind in V69EditorKind.values()) {
        for ((d, e, i) in listOf(
            Triple(0L, 83L, 83L), Triple(150L, 83L, 83L),
            Triple(0L, 120L, 83L), Triple(150L, 120L, 30L),
            Triple(0L, 149L, 30L), Triple(263L, 70L, 30L),
            Triple(0L, 60L, 50L), Triple(150L, 149L, 83L),
        )) {
            val got = v69RunScript(
                kind, d, e, i, "",
                listOf(
                    "chaof anh server mail ", 733L, 5,
                    "ddax ",
                ), 0,
            )
            check(
                "v6 stable-tap $kind d=$d echo=$e int=$i",
                got == "chào đã anh server mail " &&
                    !lastRunaway, "'$got'",
            )
            val got9 = v69RunScript(
                kind, d, e, i, "",
                listOf(
                    "chaof anh server mail ", 733L, 9,
                    "ddax ",
                ), 0,
            )
            check(
                "v6 stable-tap9 $kind d=$d echo=$e int=$i",
                got9 == "chào anh đã server mail " &&
                    !lastRunaway, "'$got9'",
            )
            val got0 = v69RunScript(
                kind, d, e, i, "",
                listOf(
                    "chaof anh server mail ", 733L, 0,
                    "ddax ",
                ), 0,
            )
            check(
                "v6 stable-tap0 $kind d=$d echo=$e int=$i",
                got0 == "đã chào anh server mail " &&
                    !lastRunaway, "'$got0'",
            )
        }
    }
    // 1b. Chen 2 lan / chen roi xoa / nhay ve cuoi /
    // xoa giua-dau doan sau cham (echo cham chua toi).
    for (kind in V69EditorKind.values()) {
        for ((d, e, i) in listOf(
            Triple(0L, 83L, 83L), Triple(150L, 120L, 30L),
            Triple(263L, 70L, 30L),
        )) {
            val twice = v69RunScript(
                kind, d, e, i, "",
                listOf(
                    "chaof anh server mail ", 733L, 5,
                    "em ", 733L, 12, "ddax ",
                ), 0,
            )
            check(
                "v6 insert-twice $kind d=$d echo=$e int=$i",
                twice == "chào em anh đã server mail " &&
                    !lastRunaway, "'$twice'",
            )
            val twiceFast = if (d > 0 &&
                kind == V69EditorKind.APPLY_DELAY
            ) {
                // Cham lan hai khi lenh chen lan mot con
                // xep hang chua hien: vi tri cham tren
                // van ban chua chen khong phai vi tri
                // trong van ban cuoi, bo qua o nay.
                "chào em anh đã server mail "
            } else v69RunScript(
                kind, d, e, i, "",
                listOf(
                    "chaof anh server mail ", 733L, 5,
                    "em ", 12, "ddax ",
                ), 0,
            )
            check(
                "v6 insert-twice-fast $kind d=$d " +
                    "echo=$e int=$i",
                twiceFast == "chào em anh đã server mail " &&
                    !lastRunaway, "'$twiceFast'",
            )
            val insDel = v69RunScript(
                kind, d, e, i, "",
                listOf(
                    "chaof anh server mail ", 733L, 5,
                    "ddax \b\b\b",
                ), 0,
            )
            check(
                "v6 insert-delete $kind d=$d echo=$e " +
                    "int=$i",
                insDel == "chào anh server mail " &&
                    !lastRunaway, "'$insDel'",
            )
            val toEnd = v69RunScript(
                kind, d, e, i, "",
                listOf(
                    "chaof anh server mail ", 733L, 5,
                    "em ", 733L, 24, "ddax ",
                ), 0,
            )
            check(
                "v6 jump-end $kind d=$d echo=$e int=$i",
                toEnd == "chào em anh server mail đã " &&
                    !lastRunaway, "'$toEnd'",
            )
            val toEndFast = if (d > 0 &&
                kind == V69EditorKind.APPLY_DELAY
            ) {
                "chào em anh server mail đã "
            } else v69RunScript(
                kind, d, e, i, "",
                listOf(
                    "chaof anh server mail ", 733L, 5,
                    "em ", 24, "ddax ",
                ), 0,
            )
            check(
                "v6 jump-end-fast $kind d=$d echo=$e " +
                    "int=$i",
                toEndFast ==
                    "chào em anh server mail đã " &&
                    !lastRunaway, "'$toEndFast'",
            )
            val delMid = v69RunScript(
                kind, d, e, i, "",
                listOf(
                    "chaof anh server mail ", 733L, 9,
                    "\b\b\b\b",
                ), 0,
            )
            check(
                "v6 del-mid $kind d=$d echo=$e int=$i",
                delMid == "chào server mail " &&
                    !lastRunaway, "'$delMid'",
            )
            val delHead = v69RunScript(
                kind, d, e, i, "",
                listOf(
                    "chaof anh server mail ", 733L, 5,
                    "\b\b\b\b\b",
                ), 0,
            )
            check(
                "v6 del-head $kind d=$d echo=$e int=$i",
                delHead == "anh server mail " &&
                    !lastRunaway, "'$delHead'",
            )
            val delMidType = v69RunScript(
                kind, d, e, i, "",
                listOf(
                    "chaof anh server mail ", 733L, 9,
                    "\b\b\b\bddax ",
                ), 0,
            )
            check(
                "v6 del-mid-type $kind d=$d echo=$e " +
                    "int=$i",
                delMidType == "chào đã server mail " &&
                    !lastRunaway, "'$delMidType'",
            )
            val delHeadType = v69RunScript(
                kind, d, e, i, "",
                listOf(
                    "chaof anh server mail ", 733L, 5,
                    "\b\b\b\b\bddax ",
                ), 0,
            )
            check(
                "v6 del-head-type $kind d=$d echo=$e " +
                    "int=$i",
                delHeadType == "đã anh server mail " &&
                    !lastRunaway, "'$delHeadType'",
            )
        }
    }
    // 2. Gui tin 2-3 lan APPLY_DELAY khong hoi chu tin
    // truoc vao o moi.
    for ((d, e, i) in listOf(
        Triple(83L, 0L, 30L), Triple(150L, 0L, 30L),
        Triple(263L, 70L, 83L), Triple(337L, 0L, 83L),
        Triple(150L, 70L, 83L), Triple(263L, 0L, 17L),
        Triple(83L, 83L, 83L),
    )) {
        val got = v69RunScript(
            V69EditorKind.APPLY_DELAY, d, e, i, "",
            listOf(
                "chaof anh ", true, "em chaof ", true,
                "server mail ",
            ), 0,
        )
        check(
            "v6 send-twice-apply d=$d echo=$e int=$i",
            got == "server mail " && !lastRunaway,
            "'$got'",
        )
        val got3 = v69RunScript(
            V69EditorKind.APPLY_DELAY, d, e, i, "",
            listOf(
                "chaof anh server mail ", true,
                "em ddax kieemr tra ", true,
                "khoong looix ", true, "cook shop ",
            ), 0,
        )
        check(
            "v6 send-thrice-apply d=$d echo=$e int=$i",
            got3 == "cook shop " && !lastRunaway,
            "'$got3'",
        )
        val gotRaw = v69RunScript(
            V69EditorKind.APPLY_DELAY, d, e, i, "",
            listOf(
                "chaof anh", true, "em chaof", true,
                "ddax ",
            ), 0,
        )
        check(
            "v6 send-twice-raw-apply d=$d echo=$e " +
                "int=$i",
            gotRaw == "đã " && !lastRunaway, "'$gotRaw'",
        )
    }
    // Gui 2 lan moi lop editor (guard tin truoc).
    for (kind in V69EditorKind.values()) {
        for ((d, e, i) in listOf(
            Triple(150L, 0L, 30L), Triple(263L, 70L, 83L),
        )) {
            val got = v69RunScript(
                kind, d, e, i, "",
                listOf(
                    "chaof anh ", true, "em chaof ", true,
                    "server mail ",
                ), 0,
            )
            check(
                "v6 send-twice $kind d=$d echo=$e int=$i",
                got == "server mail " && !lastRunaway,
                "'$got'",
            )
        }
    }
    // 3. Xoa xuyen bien revert/snapshot/apply-delay
    // khong con cshop/khonngcook.
    for ((rawCase, expCase) in listOf(
        ("cook" + "\b".repeat(4) + "shop ") to "shop ",
        ("khoong " + "\b".repeat(6) + "cook ") to
            "cook ",
        ("khoong" + "\b".repeat(5) + "cook ") to
            "kcook ",
        ("chaof cook" + "\b".repeat(4) + "shop ") to
            "chào shop ",
        ("shop" + "\b".repeat(4) + "cook ") to "cook ",
        ("chaof anh cook" + "\b".repeat(4) +
            "shop ") to "chào anh shop ",
        ("kieemr tra" + "\b".repeat(8) + "shop ") to
            "shop ",
        ("khoong dduowjc " + "\b".repeat(5) +
            "shop ") to "không shop ",
    )) {
        for (kind in listOf(
            V69EditorKind.REVERT_PREV_ASYNC,
            V69EditorKind.REVERT_LITERAL_ASYNC,
            V69EditorKind.SNAPSHOT_OVERWRITE,
            V69EditorKind.APPLY_DELAY,
        )) {
            for ((d, e, i) in listOf(
                Triple(83L, 0L, 30L),
                Triple(150L, 70L, 83L),
                Triple(263L, 0L, 83L),
                Triple(337L, 149L, 30L),
                Triple(263L, 70L, 17L),
            )) {
                val got = v69Run(
                    kind, d, e, i, "", rawCase, 0,
                )
                check(
                    "v6 delcross $kind d=$d echo=$e " +
                        "int=$i '$rawCase'",
                    got == expCase && !lastRunaway,
                    "'$got' exp='$expCase'",
                )
            }
        }
    }
    // 4. Nhay con tro snapshot/revert khong mat anh/
    // mat dau (on dinh 733 + raw mo).
    for (kind in listOf(
        V69EditorKind.REVERT_PREV_ASYNC,
        V69EditorKind.REVERT_LITERAL_ASYNC,
        V69EditorKind.SNAPSHOT_OVERWRITE,
    )) {
        for ((d, e, i) in listOf(
            Triple(83L, 0L, 30L), Triple(150L, 83L, 83L),
            Triple(263L, 120L, 30L),
            Triple(337L, 149L, 83L),
        )) {
            val got = v69RunScript(
                kind, d, e, i, "",
                listOf(
                    "chaof anh server mail ", 733L, 5,
                    "em ",
                ), 0,
            )
            check(
                "v6 jump-stable $kind d=$d echo=$e " +
                    "int=$i",
                got == "chào em anh server mail " &&
                    !lastRunaway, "'$got'",
            )
            val gotRaw = v69RunScript(
                kind, d, e, i, "",
                listOf("chaof anh", 5, "em "), 0,
            )
            check(
                "v6 jump-raw $kind d=$d echo=$e int=$i",
                gotRaw == "chào em anh" && !lastRunaway,
                "'$gotRaw'",
            )
            val gotVn = v69RunScript(
                kind, d, e, i, "",
                listOf(
                    "khoong dduowjc ", 733L, 6, "ddax ",
                ), 0,
            )
            check(
                "v6 jump-vn $kind d=$d echo=$e int=$i",
                gotVn == "không đã được " && !lastRunaway,
                "'$gotVn'",
            )
        }
    }
    // === Vong 7 regression tester vong 6 ===
    // Gui nhieu lan/gui token mo/cho lau moi go echo>0,
    // nhay con tro raw mo echo tre, xoa xuyen bien
    // DELETE_SWALLOW, repeat APPLY_DELAY khong false
    // positive garble jump.
    val v7Combos = listOf(
        Triple(17L, 53L, 19L), Triple(47L, 97L, 11L),
        Triple(97L, 173L, 37L), Triple(211L, 251L, 83L),
        Triple(337L, 149L, 29L), Triple(61L, 61L, 17L),
        Triple(263L, 83L, 23L), Triple(13L, 197L, 41L),
    )
    for (kind in V69EditorKind.values()) {
        for ((d, e, i) in v7Combos) {
            for (gap in listOf(0L, 37L, 211L, 733L)) {
                check(
                    "v7 send2 $kind d=$d echo=$e int=$i gap=$gap",
                    v69RunScript(
                        kind, d, e, i, "",
                        listOf(
                            "chaof anh ddax ", true, gap,
                            "em ddax mail ",
                        ), 0,
                    ) == "em đã mail " && !lastRunaway,
                )
                check(
                    "v7 send3 $kind d=$d echo=$e int=$i gap=$gap",
                    v69RunScript(
                        kind, d, e, i, "",
                        listOf(
                            "khoong dduowjc ", true, gap,
                            "server looix ", true, gap,
                            "cook shop ",
                        ), 0,
                    ) == "cook shop " && !lastRunaway,
                )
                check(
                    "v7 send-open $kind d=$d echo=$e " +
                        "int=$i gap=$gap",
                    v69RunScript(
                        kind, d, e, i, "",
                        listOf(
                            "chaof anh ddax", true, gap,
                            "em ",
                        ), 0,
                    ) == "em " && !lastRunaway,
                )
                check(
                    "v7 send-wait $kind d=$d echo=$e " +
                        "int=$i gap=$gap",
                    v69RunScript(
                        kind, d, e, i, "",
                        listOf(
                            "ticket nayf gaaps ", true,
                            1200L, "a",
                        ), 0,
                    ) == "a" && !lastRunaway,
                )
            }
            check(
                "v7 jump-rawopen $kind d=$d echo=$e int=$i",
                v69RunScript(
                    kind, d, e, i, "",
                    listOf("chaof anh dd", 5, "em "), 0,
                ) == "chào em anh đ" && !lastRunaway,
            )
            check(
                "v7 jump-rawhead $kind d=$d echo=$e int=$i",
                v69RunScript(
                    kind, d, e, i, "",
                    listOf("chaof anh ddax", 0, "em "), 0,
                ) == "em chào anh đã" && !lastRunaway,
            )
            check(
                "v7 delcross $kind d=$d echo=$e int=$i",
                v69RunScript(
                    kind, d, e, i, "",
                    listOf(
                        "khoong cook shop ",
                        "\b".repeat(11), " dduowjc ",
                    ), 0,
                ) == "không được " && !lastRunaway,
            )
            check(
                "v7 repeat $kind d=$d echo=$e int=$i",
                v69Run(
                    kind, d, e, i, "",
                    "anh anh anh em em chaof chaof " +
                        "khoong khoong ", 0,
                ) == "anh anh anh em em chào chào " +
                    "không không " && !lastRunaway,
            )
        }
    }
    // Vong 8 regression tester vong 7: echo nho
    // 7/31/67 interval 37-167 jump raw mo, STALE gui
    // nhieu lan/double-tap, APPLY gui token mo gap ngan,
    // send4 revert, chen 2 lan, send-number, long-repeat
    // khong RUNAWAY timer.
    check(
        "v8 jump-raw-dd snapshot echo7 int37",
        v69RunScript(
            V69EditorKind.SNAPSHOT_OVERWRITE, 53, 7, 37, "",
            listOf("chaof anh dd", 5, "em "), 0,
        ) == "chào em anh đ" && !lastRunaway,
    )
    check(
        "v8 jump-raw-dd revert echo97",
        v69RunScript(
            V69EditorKind.REVERT_LITERAL_ASYNC, 97, 97, 97, "",
            listOf("chaof anh dd", 5, "em "), 0,
        ) == "chào em anh đ" && !lastRunaway,
    )
    check(
        "v8 jump-raw-cook snapshot echo7 int37",
        v69RunScript(
            V69EditorKind.SNAPSHOT_OVERWRITE, 53, 7, 37, "",
            listOf("chaof anh cook", 5, "em "), 0,
        ) == "chào em anh cook" && !lastRunaway,
    )
    check(
        "v8 jump-raw-server snapshot echo31 int67",
        v69RunScript(
            V69EditorKind.SNAPSHOT_OVERWRITE, 53, 31, 67, "",
            listOf("chaof anh server", 9, "ddax "), 0,
        ) == "chào anh đã server" && !lastRunaway,
    )
    check(
        "v8 send5 stale",
        v69RunScript(
            V69EditorKind.STALE_READ, 0, 0, 167, "",
            listOf(
                "chaof anh ", true, "chaof anh ", true,
                "chaof anh ", true, "em em ", true, "em em ",
            ), 0,
        ) == "em em " && !lastRunaway,
    )
    check(
        "v8 double-tap stale",
        v69RunScript(
            V69EditorKind.STALE_READ, 0, 0, 167, "",
            listOf("chaof anh server mail ", 5, 0, "em "), 0,
        ) == "em chào anh server mail " && !lastRunaway,
    )
    check(
        "v8 send-open-dd apply gap ngan",
        v69RunScript(
            V69EditorKind.APPLY_DELAY, 211, 113, 79, "",
            listOf("chaof anh ddax ", true, 0L, "dd"), 0,
        ) == "đ" && !lastRunaway,
    )
    check(
        "v8 send4 revert-prev",
        v69RunScript(
            V69EditorKind.REVERT_PREV_ASYNC, 211, 67, 23, "",
            listOf(
                "chaof anh ddax", true, 0L,
                "em guwir ticket", true, 0L,
                "khoong looix", true, 0L,
                "cook shop drama ",
            ), 0,
        ) == "cook shop drama " && !lastRunaway,
    )
    check(
        "v8 insert-twice-fast",
        v69RunScript(
            V69EditorKind.SPAN_LOST_RENDER, 0, 7, 23, "",
            listOf(
                "chaof anh server mail ", 733L, 5, "em ",
                12, "ddax ",
            ), 0,
        ) == "chào em anh đã server mail " && !lastRunaway,
    )
    check(
        "v8 send-number apply",
        v69RunScript(
            V69EditorKind.APPLY_DELAY, 53, 67, 13, "",
            listOf("9h30 ", true, 1200L, "14h45 "), 0,
        ) == "14h45 " && !lastRunaway,
    )
    for (kind in V69EditorKind.values()) {
        check(
            "v8 long-repeat no-runaway $kind",
            v69Run(
                kind, 211, 67, 23, "",
                V69_PARA_RAW.repeat(2), 0,
            ) == V69_PARA_EXPECTED.repeat(2) &&
                !lastRunaway,
        )
    }
    println("checks=$checks failures=$failures")
    if (failures > 0 || paraBreaks > 0) {
        kotlin.system.exitProcess(1)
    }
}
