import com.meowlish.stickerkeyboard.DeterministicEditor
import com.meowlish.stickerkeyboard.telex.TelexEngine

/**
 * Harness v7.0: tang editor xac dinh delete+commit.
 * Mo phong editor thuong, controlled-state (echo tre), TYPE_NULL
 * phim cung, gui tin xoa sach, cham giua doan, boi den, xoa lui
 * xuyen bien, cau dai sweep, duoi autocomplete, va so sanh
 * composing thuan / hybrid ha cap theo echo vs delete+commit
 * tren editor controlled go composing span (co che cook->coook).
 *
 * SimEditor.apply mirror dung executeDetOps cua Service, ke ca
 * cac duong fallback: commitText tra false -> go phim cung,
 * deleteSurroundingText tra false -> DEL (DEL dau an tron vung
 * chon nen phai DEL them 1 khi co vung chon), TYPE_NULL chi
 * phim cung, commit rong chi xoa khi con vung chon,
 * DeleteSelection = commitText("",1)/DEL. Echo la chuyen doi
 * oldSel -> newSel cho tung batch, giao tre theo phim; editor
 * phim cung con echo tung buoc trung gian khi bat co
 * echoKeySteps.
 * Chay bang kotlinc embeddable cung TelexEngine +
 * DeterministicEditor (xem tests/deterministic_editor_v70_test.py).
 */

private var passed = 0
private var failed = 0

private fun check(name: String, cond: Boolean, detail: String = "") {
    if (cond) {
        passed++
    } else {
        failed++
        println("FAIL $name $detail")
    }
}

private fun checkEq(name: String, actual: String, expected: String) {
    check(name, actual == expected, "actual=<$actual> expected=<$expected>")
}

/** Che do thuc thi cua editor mo phong, mirror executeDetOps. */
private data class EditorMode(
    val name: String,
    val deleteSurroundingFails: Boolean = false,
    val commitFails: Boolean = false,
    val keyEventsOnly: Boolean = false,
    val selectedTextReadable: Boolean = true,
    val echoKeySteps: Boolean = false,
    // Editor khong bao onUpdateSelection khi vung chon cuoi
    // batch trung vung chon dau batch (echo no-op 3 -> 3 bi
    // bo): ky vong batch bien doi cung do dai con ton trong
    // hang doi du editor da settled.
    val dropNoOpEchoes: Boolean = false,
)

private val NORMAL = EditorMode("normal")
private val DEL_FAIL = EditorMode(
    "deleteSurrounding-false", deleteSurroundingFails = true,
)
private val COMMIT_FAIL = EditorMode(
    "commit-false", commitFails = true,
)
private val BOTH_FAIL = EditorMode(
    "both-false",
    deleteSurroundingFails = true, commitFails = true,
)
private val KEY_ONLY = EditorMode(
    "key-events-only", keyEventsOnly = true,
    selectedTextReadable = false,
)
private val ALL_MODES = listOf(
    NORMAL, DEL_FAIL, COMMIT_FAIL, BOTH_FAIL, KEY_ONLY,
)

/**
 * Editor mo phong: van ban + vung chon, ap dung ops dung nhu
 * executeDetOps trong StickerKeyboardService. Ghi lai cac buoc
 * vung chon trung gian khi thuc thi bang phim cung de Driver
 * echo tung buoc nhu editor that.
 */
private class SimEditor(val mode: EditorMode = NORMAL) {
    val text = StringBuilder()
    var selStart = 0
    var selEnd = 0

    /** Vung chon sau tung phim cung trong batch vua ap dung. */
    val keySteps = mutableListOf<Pair<Int, Int>>()
    var usedKeyEvents = false
        private set
    var deletePresses = 0
        private set
    var surroundingDeleteCount = 0
        private set
    val typedLengths = mutableListOf<Int>()

    private fun selectionPresent(knownLength: Int): Boolean =
        if (mode.selectedTextReadable) {
            selEnd > selStart
        } else {
            knownLength > 0
        }

    private fun delKey() {
        usedKeyEvents = true
        deletePresses++
        if (selEnd > selStart) {
            text.delete(selStart, selEnd)
            selEnd = selStart
        } else if (selStart > 0) {
            text.delete(selStart - 1, selStart)
            selStart--
            selEnd = selStart
        }
        keySteps.add(selStart to selEnd)
    }

    private fun typeKeyEvents(s: String) {
        usedKeyEvents = true
        for (ch in s) typedLengths.add(1)
        // Phim dau thay vung chon, cac phim sau chen tiep.
        text.replace(selStart, selEnd, s)
        selStart += s.length
        selEnd = selStart
        // Echo tung ky tu: vi tri trung gian sau moi ky tu.
        var pos = selStart - s.length
        for (ch in s) {
            pos++
            keySteps.add(pos to pos)
        }
    }

    private fun commitPart(text: String, knownSelectionLength: Int) {
        if (text.isEmpty()) {
            if (selectionPresent(knownSelectionLength)) {
                if (mode.keyEventsOnly || mode.commitFails) {
                    delKey()
                } else {
                    this.text.delete(selStart, selEnd)
                    selEnd = selStart
                }
            }
            return
        }
        if (mode.keyEventsOnly || mode.commitFails) {
            typeKeyEvents(text)
        } else {
            if (deletePresses > 0 || surroundingDeleteCount > 0) {
                typedLengths.add(text.length)
            }
            this.text.replace(selStart, selEnd, text)
            selStart += text.length
            selEnd = selStart
        }
    }

    /** Tra true khi fallback DEL da an tron vung chon. */
    private fun deletePart(
        count: Int, knownSelectionLength: Int,
    ): Boolean {
        if (count <= 0) return false
        if (mode.keyEventsOnly || mode.deleteSurroundingFails) {
            val hasSelection = selectionPresent(knownSelectionLength)
            repeat(count + if (hasSelection) 1 else 0) { delKey() }
            return hasSelection
        }
        surroundingDeleteCount = count
        val from = maxOf(0, selStart - count)
        val shift = selStart - from
        text.delete(from, selStart)
        selStart -= shift
        selEnd -= shift
        return false
    }

    fun apply(ops: List<DeterministicEditor.Op>) {
        keySteps.clear()
        usedKeyEvents = false
        deletePresses = 0
        surroundingDeleteCount = 0
        typedLengths.clear()
        for (op in ops) {
            when (op) {
                is DeterministicEditor.Op.Append ->
                    commitPart(op.text, op.selectionLength)
                is DeterministicEditor.Op.Replace -> {
                    val consumed = deletePart(
                        op.deleteCount, op.selectionLength,
                    )
                    commitPart(
                        op.text,
                        if (consumed) 0 else op.selectionLength,
                    )
                }
                is DeterministicEditor.Op.DeleteBefore ->
                    deletePart(op.count, op.selectionLength)
                is DeterministicEditor.Op.DeleteSelection -> {
                    if (mode.keyEventsOnly || mode.commitFails) {
                        delKey()
                    } else {
                        text.delete(selStart, selEnd)
                        selEnd = selStart
                    }
                }
            }
        }
    }

    fun setSelection(start: Int, end: Int) {
        selStart = start
        selEnd = end
    }

    fun clear() {
        text.setLength(0)
        selStart = 0
        selEnd = 0
    }

    override fun toString(): String = text.toString()
}

/**
 * Driver go phim mirror duong service v7.0 (raw token +
 * DeterministicEditor), echo chuyen doi oldSel -> newSel giao
 * tre [echoDelay] phim. Moi batch ops la mot echo; thuc thi
 * bang phim cung thi danh dau chuoi echo trung gian va (khi
 * mode.echoKeySteps) giao echo tung buoc.
 */
private class Driver(
    val echoDelay: Int = 0,
    val mode: EditorMode = NORMAL,
    learnInitialSelection: Boolean = true,
    initialText: String = "",
) {
    val editor = SimEditor(mode)
    val det = DeterministicEditor()
    val raw = StringBuilder()
    var display = ""
    var icNull = false
    private var step = 0
    private var clockOffsetMs = 0L

    /** Dong ho luc batch ops gan nhat gui di, de dat tuoi echo. */
    var lastBatchClockMs = 0L
        private set

    /** So echo batch ops gan nhat xep hang doi. */
    var lastBatchEchoCount = 0
        private set

    // Buffer phim khi ambiguous residue, mirror Service:
    // phim den khi chuoi step chua hoan tat thi giu lai, chuoi
    // hoan tat thi flush nhu bien doi tiep, het timeout thi
    // reset tap/clear roi flush tai vi tri tap.
    private val bufferedActions = ArrayDeque<() -> Unit>()
    private var flushingBuffered = false
    val bufferedKeyCount: Int get() = bufferedActions.size

    // Tran buffer tuyet doi mirror Service: deadline dat khi
    // phim buffer dau tien den (200ms = 2 step mo phong),
    // phim burst tiep theo khong gia han.
    private var bufferedDeadlineStep: Int = -1

    private data class Echo(
        val dueStep: Int,
        val oldStart: Int, val oldEnd: Int,
        val newStart: Int, val newEnd: Int,
    )

    private val echoDue = mutableListOf<Echo>()

    init {
        if (initialText.isNotEmpty()) {
            editor.text.append(initialText)
            editor.setSelection(
                initialText.length, initialText.length,
            )
        }
        if (learnInitialSelection) {
            // Mirror Service seed EditorInfo.initialSelStart/End
            // luc mo o (con tro cuoi van ban san co).
            det.seedInitialSelection(
                initialText.length, initialText.length,
            )
        }
        // Mirror Service cap dong ho that: moi step mo phong
        // la 100ms. Batch gui o step cua phim, echo giao trong
        // afterKey cua phim do (delay0 tuoi 100ms, con tuoi),
        // tap/select/clear la buoc nguoi dung sau phim cuoi
        // nen tuoi batch moi nhat luc tap settled W=0 la
        // 200ms tro len. deliverAllEchoes nhay 1000 step nhu
        // cho settled lau; deliverAllEchoesSettledNoWait chi
        // giao het echo dang cho, khong cho them (W=0).
        det.nowMsProvider = { step * 100L + clockOffsetMs }
    }

    private fun handleVerdict(
        verdict: DeterministicEditor.SelectionVerdict,
    ) {
        if (verdict ==
            DeterministicEditor.SelectionVerdict.MISMATCH_RESET
        ) {
            raw.clear()
            display = ""
        }
    }

    private fun runOrBuffer(action: () -> Unit) {
        if (!flushingBuffered &&
            bufferedDeadlineStep >= 0 &&
            step >= bufferedDeadlineStep
        ) {
            flushBufferedAsTap()
        }
        if (!flushingBuffered &&
            (det.ambiguousResidueActive ||
                bufferedActions.isNotEmpty())
        ) {
            if (bufferedDeadlineStep < 0) {
                bufferedDeadlineStep = step + 2
            }
            bufferedActions.addLast(action)
        } else {
            action()
        }
    }

    /** Chot ambiguous nhu tap/clear roi flush, mirror Service. */
    fun flushBufferedAsTap() {
        bufferedDeadlineStep = -1
        if (det.expireAmbiguousResidue()) {
            handleVerdict(
                DeterministicEditor.SelectionVerdict
                    .MISMATCH_RESET,
            )
        }
        flushBuffered()
    }

    /** Emoji entry ngoai duong phim: flush buffer truoc. */
    fun emoji(text: String) {
        flushBufferedAsTap()
        applyOps(det.commitBoundary(text))
        afterKey()
    }

    /** Tien dong ho mo phong khong giao echo (burst go nhanh). */
    fun advanceSteps(count: Int) {
        step += count
    }

    private fun flushBuffered() {
        if (flushingBuffered) return
        flushingBuffered = true
        try {
            while (bufferedActions.isNotEmpty() &&
                !det.ambiguousResidueActive
            ) {
                bufferedActions.removeFirst()()
            }
        } finally {
            flushingBuffered = false
        }
        if (bufferedActions.isEmpty() &&
            !det.ambiguousResidueActive
        ) {
            bufferedDeadlineStep = -1
        }
    }

    /**
     * Cho het cua buffer ambiguous (timeout Service): chuoi
     * step khong hoan tat thi coi tap/clear, reset token roi
     * flush phim da buffer tai vi tri tap.
     */
    fun waitAmbiguousTimeout() {
        bufferedDeadlineStep = -1
        step += 3
        if (det.expireAmbiguousResidue()) {
            handleVerdict(
                DeterministicEditor.SelectionVerdict
                    .MISMATCH_RESET,
            )
        }
        flushBuffered()
    }

    /** Dat dong ho mo phong toi moc tuyet doi [ms]. */
    fun setClockMs(ms: Long) {
        clockOffsetMs = ms - step * 100L
    }

    fun deliverEchoes() {
        val due = echoDue.filter { it.dueStep <= step }
        echoDue.removeAll(due)
        for (echo in due) {
            handleVerdict(
                det.onSelection(
                    echo.oldStart, echo.oldEnd,
                    echo.newStart, echo.newEnd,
                ),
            )
            flushBuffered()
        }
    }

    /** Giao moi echo dang cho ngay tai dong ho hien tai,
     *  khong tien step toi han (echo den theo tuoi dat san). */
    fun deliverEchoesNow() {
        val due = echoDue.toList()
        echoDue.clear()
        for (echo in due) {
            handleVerdict(
                det.onSelection(
                    echo.oldStart, echo.oldEnd,
                    echo.newStart, echo.newEnd,
                ),
            )
            flushBuffered()
        }
    }

    /** Giao dung echo cu nhat ngay tai dong ho hien tai. */
    fun deliverNextEchoNow() {
        if (echoDue.isEmpty()) return
        val echo = echoDue.removeAt(0)
        handleVerdict(
            det.onSelection(
                echo.oldStart, echo.oldEnd,
                echo.newStart, echo.newEnd,
            ),
        )
        flushBuffered()
    }

    fun deliverAllEchoes() {
        quiesceEchoes()
        step += 1000
    }

    /**
     * Giao het echo dang cho dung FIFO tai han cua tung echo,
     * khong nhay thoi gian cho them: trang thai settled W=0.
     * Echo no-op bi bo thi khong co gi de giao, hang doi song
     * chi con residue. Ambiguous con song sau khi giao het
     * echo thi cho het timeout buffer (tap/clear) roi flush
     * phim buffer, giao tiep echo cua phim do toi khi yen.
     */
    fun deliverAllEchoesSettledNoWait() {
        quiesceEchoes()
    }

    private fun quiesceEchoes() {
        repeat(50) {
            val due = echoDue.toList()
            echoDue.clear()
            for (echo in due) {
                if (echo.dueStep > step) step = echo.dueStep
                handleVerdict(
                    det.onSelection(
                        echo.oldStart, echo.oldEnd,
                        echo.newStart, echo.newEnd,
                    ),
                )
                flushBuffered()
            }
            if (det.ambiguousResidueActive) {
                waitAmbiguousTimeout()
            }
            flushBuffered()
            if (echoDue.isEmpty() &&
                bufferedActions.isEmpty() &&
                !det.ambiguousResidueActive
            ) {
                return
            }
        }
    }

    /** Giao dung echo cu nhat dang cho, bat ke han. */
    fun deliverNextEcho() {
        if (echoDue.isEmpty()) return
        val echo = echoDue.removeAt(0)
        if (echo.dueStep > step) step = echo.dueStep
        handleVerdict(
            det.onSelection(
                echo.oldStart, echo.oldEnd,
                echo.newStart, echo.newEnd,
            ),
        )
        flushBuffered()
    }

    val pendingEchoCount: Int get() = echoDue.size

    /** Xep echo, bo echo no-op neu editor khong bao thay doi. */
    private fun queueEcho(
        oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int,
    ) {
        if (mode.dropNoOpEchoes &&
            oldStart == newStart && oldEnd == newEnd
        ) {
            return
        }
        echoDue.add(
            Echo(step + echoDelay, oldStart, oldEnd, newStart, newEnd),
        )
    }

    /**
     * Thuc thi ops nhu executeDetOps: ic null thi bo ops va
     * reset trang thai; con lai ap dung vao editor, xep echo
     * chuyen doi (hoac tung buoc phim cung) giao tre.
     */
    fun applyOps(ops: List<DeterministicEditor.Op>) {
        if (ops.isEmpty()) return
        lastBatchClockMs = step * 100L + clockOffsetMs
        val echoCountBefore = echoDue.size
        if (icNull) {
            det.noteCursorMoved()
            raw.clear()
            display = ""
            return
        }
        val oldStart = editor.selStart
        val oldEnd = editor.selEnd
        editor.apply(ops)
        if (editor.usedKeyEvents) {
            det.expandLastEchoKeyEventSequence(
                editor.deletePresses, editor.typedLengths,
                editor.surroundingDeleteCount,
            )
        }
        if (mode.echoKeySteps && editor.keySteps.isNotEmpty()) {
            var prevStart = oldStart
            var prevEnd = oldEnd
            for ((s, e) in editor.keySteps) {
                queueEcho(prevStart, prevEnd, s, e)
                prevStart = s
                prevEnd = e
            }
            // Buoc cuoi co the chua toi vi tri cuoi neu commit
            // thuong sau fallback DEL: echo chot chuyen doi.
            if (prevStart != editor.selStart ||
                prevEnd != editor.selEnd
            ) {
                queueEcho(
                    prevStart, prevEnd,
                    editor.selStart, editor.selEnd,
                )
            }
        } else {
            queueEcho(
                oldStart, oldEnd, editor.selStart, editor.selEnd,
            )
        }
        lastBatchEchoCount = echoDue.size - echoCountBefore
    }

    private fun afterKey() {
        step++
        deliverEchoes()
        flushBuffered()
    }

    private fun typeNow(ch: Char) {
        val ops: List<DeterministicEditor.Op>
        if (det.hasManualSelection) {
            raw.clear()
            det.abandonToken()
            raw.append(ch)
            display = TelexEngine.compose(raw.toString())
            ops = det.startTokenReplacingSelection(display)
        } else {
            raw.append(ch)
            display = TelexEngine.compose(raw.toString())
            ops = det.syncTo(display)
        }
        applyOps(ops)
        afterKey()
    }

    fun typeWord(word: String) {
        for (ch in word) type(ch)
    }

    private fun spaceNow() {
        if (det.hasManualSelection) {
            raw.clear()
            det.abandonToken()
        } else if (raw.isNotEmpty()) {
            applyOps(
                det.finalizeTo(
                    TelexEngine.composeForCommit(raw.toString()),
                ),
            )
            raw.clear()
            display = ""
        }
        applyOps(det.commitBoundary(" "))
        afterKey()
    }

    private fun punctNow(p: String) {
        if (raw.isNotEmpty()) {
            applyOps(
                det.finalizeTo(
                    TelexEngine.composeForCommit(raw.toString()),
                ),
            )
            raw.clear()
            display = ""
        }
        applyOps(det.commitBoundary(p))
        afterKey()
    }

    private fun backspaceNow() {
        if (det.hasManualSelection ||
            (det.autocompleteTail && raw.isEmpty())
        ) {
            raw.clear()
            display = ""
            applyOps(det.deleteSelection())
        } else if (raw.isNotEmpty()) {
            // Service backspaceTelexBuffer xoa dung 1 ky tu
            // hien thi, raw ve tien to hien thi khoa literal.
            val target = display.dropLast(1)
            raw.clear()
            raw.append(target)
            display = target
            applyOps(det.syncTo(target))
        } else if (editor.selStart > 0) {
            applyOps(det.deleteBefore(1))
        }
        afterKey()
    }

    /** Vuot/giữ Delete xoa tu, mirror deleteWord cua service. */
    private fun deleteWordNow() {
        when {
            det.hasManualSelection ||
                (det.autocompleteTail && raw.isEmpty()) -> {
                raw.clear()
                display = ""
                applyOps(det.deleteSelection())
            }
            raw.isNotEmpty() -> {
                raw.clear()
                display = ""
                applyOps(det.syncTo(""))
            }
            else -> {
                val before = editor.text.substring(
                    0, editor.selStart,
                )
                var end = before.length
                while (end > 0 && before[end - 1] == ' ') end--
                while (end > 0 && before[end - 1] != ' ') end--
                val count = before.length - end
                if (count > 0) applyOps(det.deleteBefore(count))
            }
        }
        afterKey()
    }


    // Phim vao buffer khi ambiguous residue dang cho chuoi
    // step, mirror buffer phim cua Service.
    fun type(ch: Char) = runOrBuffer { typeNow(ch) }
    fun space() = runOrBuffer { spaceNow() }
    fun punct(p: String) = runOrBuffer { punctNow(p) }
    fun backspace() = runOrBuffer { backspaceNow() }
    fun deleteWord() = runOrBuffer { deleteWordNow() }
    fun sendAndClear() = runOrBuffer { sendAndClearNow() }
    fun sendAndClearQueued() =
        runOrBuffer { sendAndClearQueuedNow() }

    /**
     * Cham con tro: buoc nguoi dung sau phim cuoi (step tien
     * truoc khi bao), echo tap giao ngay.
     */
    fun tap(pos: Int) {
        if (bufferedActions.isNotEmpty()) {
            waitAmbiguousTimeout()
        }
        step++
        val oldStart = editor.selStart
        val oldEnd = editor.selEnd
        editor.setSelection(pos, pos)
        handleVerdict(det.onSelection(oldStart, oldEnd, pos, pos))
    }

    fun select(start: Int, end: Int) {
        if (bufferedActions.isNotEmpty()) {
            waitAmbiguousTimeout()
        }
        step++
        val oldStart = editor.selStart
        val oldEnd = editor.selEnd
        editor.setSelection(start, end)
        handleVerdict(
            det.onSelection(oldStart, oldEnd, start, end),
        )
    }

    /** Editor chen duoi autocomplete va boi den duoi do. */
    fun addAutocompleteTail(tail: String):
        DeterministicEditor.SelectionVerdict {
        if (bufferedActions.isNotEmpty()) {
            waitAmbiguousTimeout()
        }
        val oldStart = editor.selStart
        val oldEnd = editor.selEnd
        val start = editor.selEnd
        editor.text.insert(editor.selEnd, tail)
        editor.setSelection(start, start + tail.length)
        val verdict = det.onSelection(
            oldStart, oldEnd, start, start + tail.length,
        )
        handleVerdict(verdict)
        step++
        return verdict
    }

    /** App gui tin + xoa sach o, echo xoa sach giao ngay. */
    private fun sendAndClearNow() {
        if (raw.isNotEmpty()) {
            applyOps(
                det.finalizeTo(
                    TelexEngine.composeForCommit(raw.toString()),
                ),
            )
            raw.clear()
            display = ""
        }
        val oldStart = editor.selStart
        val oldEnd = editor.selEnd
        editor.clear()
        det.noteEnterKey()
        handleVerdict(det.onSelection(oldStart, oldEnd, 0, 0))
        step++
    }

    /**
     * Gui tin xoa sach, echo clear xep FIFO sau echo go truoc
     * do va giao tre nhu echo thuong: go nhanh tin moi thi
     * echo clear den sau phim dau tin moi.
     */
    private fun sendAndClearQueuedNow() {
        if (raw.isNotEmpty()) {
            applyOps(
                det.finalizeTo(
                    TelexEngine.composeForCommit(raw.toString()),
                ),
            )
            raw.clear()
            display = ""
        }
        val oldStart = editor.selStart
        val oldEnd = editor.selEnd
        editor.clear()
        det.noteEnterKey()
        queueEcho(oldStart, oldEnd, 0, 0)
        step++
    }

    /**
     * App tu xoa sach o (khong qua Enter cua minh): echo
     * oldSel -> (0,0) giao ngay, echo cua minh con tre trong
     * hang doi se den sau.
     */
    fun externalClear() {
        if (bufferedActions.isNotEmpty()) {
            waitAmbiguousTimeout()
        }
        step++
        val oldStart = editor.selStart
        val oldEnd = editor.selEnd
        editor.clear()
        handleVerdict(det.onSelection(oldStart, oldEnd, 0, 0))
    }
}

private fun settledCases() {
    val cases = listOf(
        "cook" to "cook", "drama" to "drama", "shop" to "shop",
        "pheej" to "phệ", "keue" to "kêu",
        "dessign" to "design", "musse" to "muse",
        "dajaaaaa" to "dạaaaaa", "doajaaa" to "doạaaa",
        "welcome" to "welcome", "happy" to "happy",
        "database" to "database", "afuck" to "afuck",
        "office" to "office", "coffee" to "coffee",
        "tieengs" to "tiếng", "vieetj" to "việt",
        "dduowngf" to "đường", "server" to "server",
        "hello" to "hello", "Cook" to "Cook",
        "Tieengs" to "Tiếng",
    )
    for (delay in listOf(0, 1, 3)) {
        for ((keys, expected) in cases) {
            val d = Driver(echoDelay = delay)
            d.typeWord(keys)
            d.space()
            d.deliverAllEchoes()
            checkEq(
                "settled delay=$delay $keys+space",
                d.editor.toString(), "$expected ",
            )
        }
    }
    // Moi che do thuc thi fallback/TYPE_NULL ops: dung tung phim.
    for (mode in ALL_MODES) {
        for ((keys, expected) in cases) {
            val d = Driver(mode = mode)
            d.typeWord(keys)
            d.space()
            d.deliverAllEchoes()
            checkEq(
                "settled mode=${mode.name} $keys+space",
                d.editor.toString(), "$expected ",
            )
        }
    }
    // Echo tung buoc phim cung trung gian o moi che do fallback.
    for (base in ALL_MODES) {
        val mode = base.copy(
            name = base.name + "+key-step-echoes",
            echoKeySteps = true,
        )
        for ((keys, expected) in listOf(
            "cook" to "cook", "tieengs" to "tiếng",
            "pheej" to "phệ", "office" to "office",
            "gaf" to "gà",
        )) {
            val d = Driver(echoDelay = 1, mode = mode)
            d.typeWord(keys)
            d.space()
            d.deliverAllEchoes()
            checkEq(
                "key-step settled mode=${mode.name} $keys",
                d.editor.toString(), "$expected ",
            )
        }
    }
    // cook tung phim o moi lop echo va moi che do thuc thi.
    for (delay in listOf(0, 1, 2, 5)) {
        val d = Driver(echoDelay = delay)
        val seen = mutableListOf<String>()
        for (ch in "cook") {
            d.type(ch)
            seen.add(d.editor.toString())
        }
        check(
            "cook intermediate delay=$delay",
            seen == listOf("c", "co", "cô", "cook"),
            "seen=$seen",
        )
    }
    for (mode in ALL_MODES) {
        val d = Driver(mode = mode)
        val seen = mutableListOf<String>()
        for (ch in "cook") {
            d.type(ch)
            seen.add(d.editor.toString())
        }
        check(
            "cook intermediate mode=${mode.name}",
            seen == listOf("c", "co", "cô", "cook"),
            "seen=$seen",
        )
    }
}

private fun paragraphCases() {
    val keys = "server database cook shop tieengs vieetj " +
        "dduowngf hello welcome happy"
    val expected = "server database cook shop tiếng việt " +
        "đường hello welcome happy"
    for (delay in listOf(0, 1, 2, 3, 7)) {
        val d = Driver(echoDelay = delay)
        for (ch in keys) {
            if (ch == ' ') d.space() else d.type(ch)
        }
        d.punct(".")
        d.deliverAllEchoes()
        checkEq(
            "paragraph delay=$delay", d.editor.toString(),
            "$expected.",
        )
    }
    for (mode in ALL_MODES) {
        val d = Driver(echoDelay = 1, mode = mode)
        for (ch in keys) {
            if (ch == ' ') d.space() else d.type(ch)
        }
        d.punct(".")
        d.deliverAllEchoes()
        checkEq(
            "paragraph mode=${mode.name}", d.editor.toString(),
            "$expected.",
        )
    }
    // Cau dai sweep do dai: filler token identity + tieng Viet.
    for (k in 0..90) {
        val d = Driver(echoDelay = k % 4)
        val filler = "x".repeat(k)
        d.typeWord(filler)
        if (k > 0) d.space()
        d.typeWord("tieengs")
        d.space()
        d.typeWord("cook")
        d.deliverAllEchoes()
        val expectedText =
            (if (k > 0) "$filler " else "") + "tiếng cook"
        checkEq("long sweep k=$k", d.editor.toString(), expectedText)
    }
    // Token dai identity khong gioi han.
    val d = Driver()
    val longToken = "bcdfg".repeat(60)
    d.typeWord(longToken)
    d.space()
    d.typeWord("pheej")
    checkEq(
        "long token 300", d.editor.toString(), "$longToken phệ",
    )
}

private fun boundaryCases() {
    // Gui tin xoa sach: khong hoi chu.
    val d1 = Driver()
    d1.typeWord("gaf")
    checkEq("send before", d1.editor.toString(), "gà")
    d1.sendAndClear()
    d1.typeWord("cook")
    checkEq("send clear then cook", d1.editor.toString(), "cook")

    // App tu xoa sach (echo lech) roi go tiep.
    val d2 = Driver()
    d2.typeWord("gaf")
    d2.externalClear()
    checkEq("external clear text", d2.editor.toString(), "")
    d2.type('a')
    checkEq("external clear then a", d2.editor.toString(), "a")

    // Cham giua doan sau khi chot tu.
    val d3 = Driver()
    d3.typeWord("anh")
    d3.space()
    d3.typeWord("em")
    d3.tap(3)
    d3.type('x')
    checkEq("tap middle insert", d3.editor.toString(), "anhx em")

    // Cham vao giua token dang go: token cu bo, khong xoa chu.
    val d4 = Driver()
    d4.typeWord("cook")
    d4.tap(1)
    d4.type('b')
    checkEq("tap inside token", d4.editor.toString(), "cbook")

    // Boi den thay the + boi den xoa.
    val d5 = Driver()
    d5.typeWord("hello")
    d5.space()
    d5.typeWord("world")
    d5.select(6, 11)
    d5.typeWord("cook")
    checkEq("selection replace", d5.editor.toString(), "hello cook")
    d5.select(0, 5)
    d5.backspace()
    checkEq("selection delete", d5.editor.toString(), " cook")

    // Xoa lui trong token va xuyen bien.
    val d6 = Driver()
    d6.typeWord("ab")
    d6.space()
    d6.typeWord("cook")
    val seq = mutableListOf<String>()
    repeat(7) {
        d6.backspace()
        seq.add(d6.editor.toString())
    }
    check(
        "backspace sequence",
        seq == listOf(
            "ab coo", "ab co", "ab c", "ab ", "ab", "a", "",
        ),
        "seq=$seq",
    )
    // Xoa het roi go lai khong ket token cu.
    d6.typeWord("pheej")
    checkEq("retype after delete all", d6.editor.toString(), "phệ")

    // Duoi autocomplete: space thay duoi, backspace sua token.
    val d7 = Driver()
    d7.typeWord("tieengs")
    val v7 = d7.addAutocompleteTail(" việt")
    check(
        "autocomplete tail verdict",
        v7 == DeterministicEditor.SelectionVerdict.AUTOCOMPLETE_TAIL,
    )
    d7.space()
    checkEq("autocomplete space", d7.editor.toString(), "tiếng ")

    val d8 = Driver()
    d8.typeWord("tieengs")
    d8.addAutocompleteTail(" việt")
    d8.backspace()
    checkEq(
        "autocomplete backspace", d8.editor.toString(), "tiến",
    )

    // Nap lai chu da chot them dau (gi + f = gi huyen), ke ca
    // echo xoa chu cu den tre sau khi display moi da gui.
    val d9 = Driver(echoDelay = 3)
    d9.typeWord("gi")
    d9.space()
    d9.backspace()
    val rawAfter = TelexEngine.readoptBuffer("gi", 'f')
    check("readopt buffer", rawAfter != null)
    if (rawAfter != null) {
        // Mirror tryReadoptWordBeforeCursor: xoa chu cu ngoai
        // batch sync, ghi chuyen doi echo cua lan xoa.
        val oldStart = d9.editor.selStart
        val oldEnd = d9.editor.selEnd
        d9.editor.text.delete(oldStart - 2, oldStart)
        d9.editor.setSelection(oldStart - 2, oldStart - 2)
        d9.det.noteReadopted(2)
        d9.raw.clear()
        d9.raw.append(rawAfter)
        d9.display = TelexEngine.compose(rawAfter)
        d9.applyOps(d9.det.syncTo(d9.display))
        checkEq("readopt display", d9.editor.toString(), "gì")
        d9.deliverAllEchoes()
        // Token con song sau echo tre: go tiep bien doi tiep.
        d9.type('n')
        checkEq(
            "readopt token alive after late echoes",
            d9.editor.toString(), "gìn",
        )
    }
}

/**
 * Ho 1 (tester FAIL): boi den + Backspace/deleteWord phai xoa
 * that o moi che do thuc thi, ke ca TYPE_NULL. Ban cu tra
 * Append("") bi commitPart bo qua nen khong xoa gi.
 */
private fun selectionDeleteCases() {
    for (mode in ALL_MODES) {
        val d = Driver(mode = mode)
        d.typeWord("hello")
        d.space()
        d.typeWord("world")
        d.deliverAllEchoes()
        d.select(6, 11)
        d.backspace()
        checkEq(
            "selection backspace mode=${mode.name}",
            d.editor.toString(), "hello ",
        )
        d.deliverAllEchoes()
        d.select(0, 5)
        d.deleteWord()
        checkEq(
            "selection deleteWord mode=${mode.name}",
            d.editor.toString(), " ",
        )
        d.deliverAllEchoes()
        d.typeWord("cook")
        checkEq(
            "type after selection delete mode=${mode.name}",
            d.editor.toString(), "cook ",
        )
    }
    // Boi den mot phan trong token dang go roi Backspace.
    for (mode in ALL_MODES) {
        val d = Driver(mode = mode)
        d.typeWord("tieengs")
        d.deliverAllEchoes()
        d.select(2, 5)
        d.backspace()
        checkEq(
            "partial selection backspace mode=${mode.name}",
            d.editor.toString(), "ti",
        )
        d.type('x')
        checkEq(
            "type after partial delete mode=${mode.name}",
            d.editor.toString(), "tix",
        )
    }
    // Boi den toan bo roi go thay the / space thay the.
    for (mode in ALL_MODES) {
        val d = Driver(mode = mode)
        d.typeWord("gaf")
        d.space()
        d.deliverAllEchoes()
        d.select(0, 3)
        d.space()
        checkEq(
            "selection space mode=${mode.name}",
            d.editor.toString(), " ",
        )
    }
}

/**
 * Ho 2 (tester FAIL): echo trung gia tri cu. Chi newSel thi
 * xoa-ve-rong tre (1 -> 0) trung app xoa sach (2 -> 0), va
 * cham vao vi tri trung echo cu trung echo tre. Chuyen doi
 * oldSel -> newSel phai phan biet, lech thi reset token, echo
 * tre cua minh den sau reset bi bo qua (stale).
 */
private fun duplicateEchoCases() {
    // Ca A: xoa ve rong echo 0 tre, go gaf, app xoa sach echo
    // (2,2)->(0,0), go x khong duoc hoi chu ga -> ga.
    run {
        val d = Driver(echoDelay = 100)
        d.typeWord("ab")
        d.backspace()
        d.backspace()
        checkEq("dupA deleted to empty", d.editor.toString(), "")
        d.typeWord("gaf")
        checkEq("dupA gaf", d.editor.toString(), "gà")
        // Echo tre chua giao het; app gui/xoa sach giao ngay.
        d.externalClear()
        checkEq("dupA cleared", d.editor.toString(), "")
        d.type('x')
        checkEq("dupA x no resurrect", d.editor.toString(), "x")
        // Echo tre cua minh den sau reset: bo qua, khong de
        // trang thai/vi tri moi.
        d.deliverAllEchoes()
        d.typeWord("cook")
        checkEq(
            "dupA late echoes ignored", d.editor.toString(),
            "xcook",
        )
    }
    // Ca A bien the: echo xoa-ve-rong da giao, echo gaf tre,
    // app xoa sach van phai reset.
    run {
        val d = Driver(echoDelay = 2)
        d.typeWord("ab")
        d.backspace()
        d.backspace()
        d.deliverAllEchoes()
        d.typeWord("gaf")
        d.externalClear()
        d.type('x')
        checkEq("dupA2 x no resurrect", d.editor.toString(), "x")
        d.deliverAllEchoes()
        checkEq("dupA2 late echoes", d.editor.toString(), "x")
    }
    // Ca B: go tieeng echo tre, cham vi tri 2 trung echo cu
    // (ti), go s khong duoc thanh tiengeng.
    run {
        val d = Driver(echoDelay = 100)
        d.typeWord("tieeng")
        checkEq("dupB tieeng", d.editor.toString(), "tiêng")
        d.tap(2)
        d.type('s')
        check(
            "dupB tap then s not garbled",
            d.editor.toString() != "tiếngêng",
            "actual=<${d.editor}>",
        )
        checkEq("dupB tap then s", d.editor.toString(), "tisêng")
        d.deliverAllEchoes()
        checkEq(
            "dupB late echoes ignored", d.editor.toString(),
            "tisêng",
        )
    }
    // Cham ve dung cuoi token khi echo tre: token giu nguyen
    // hoac reset sach, go s ra tieng dung, khong nhan doi.
    run {
        val d = Driver(echoDelay = 100)
        d.typeWord("tieeng")
        d.tap(5)
        d.type('s')
        checkEq("dupB tap end then s", d.editor.toString(), "tiếng")
    }
    // Echo gop: editor chi giao echo cuoi old=dau hang doi.
    run {
        val d = Driver(echoDelay = 100)
        d.typeWord("tieeng")
        // Giao tay echo gop (0,0)->(5,5) thay 6 echo tung phim.
        val verdict = d.det.onSelection(0, 0, 5, 5)
        check(
            "coalesced echo accepted",
            verdict ==
                DeterministicEditor.SelectionVerdict.OWN_ECHO,
        )
        d.type('s')
        checkEq("coalesced then s", d.editor.toString(), "tiếng")
    }
    // Echo tung phim den dung thu tu sau khi go nhanh: token
    // song, bien doi tiep dung.
    run {
        val d = Driver(echoDelay = 3)
        d.typeWord("tieeng")
        d.deliverAllEchoes()
        d.type('s')
        checkEq("late echoes in order", d.editor.toString(), "tiếng")
        d.deliverAllEchoes()
        d.space()
        d.typeWord("vieetj")
        d.deliverAllEchoes()
        checkEq(
            "late echoes paragraph", d.editor.toString(),
            "tiếng việt",
        )
    }
    // Boi den tay khi echo go tre, echo tre den sau khong de
    // vung chon tay.
    run {
        val d = Driver(echoDelay = 100)
        d.typeWord("hello")
        d.space()
        d.typeWord("world")
        d.select(6, 11)
        d.deliverAllEchoes()
        check(
            "manual selection survives late echoes",
            d.det.hasManualSelection,
            "sel=${d.det.selectionStart}..${d.det.selectionEnd}",
        )
        d.backspace()
        checkEq(
            "manual selection delete after late echoes",
            d.editor.toString(), "hello ",
        )
    }
    // Chua hoc vi tri luc mo o (khong echo focus): go gaf,
    // echo tung phim den tre van hoc duoc diem bat dau.
    run {
        val d = Driver(
            echoDelay = 100, learnInitialSelection = false,
        )
        // Gia lap o co san 3 ky tu, con tro o cuoi.
        d.editor.text.append("abc")
        d.editor.setSelection(3, 3)
        d.typeWord("gaf")
        checkEq("unknown base gaf", d.editor.toString(), "abcgà")
        d.deliverAllEchoes()
        check(
            "unknown base learned",
            d.det.expectedCursor == 5,
            "expected=${d.det.expectedCursor}",
        )
        d.type('x')
        checkEq(
            "unknown base then x", d.editor.toString(), "abcgã",
        )
    }
    // Chua hoc vi tri ma cham con tro truoc echo: reset sach.
    run {
        val d = Driver(
            echoDelay = 100, learnInitialSelection = false,
        )
        d.editor.text.append("abc")
        d.editor.setSelection(3, 3)
        d.typeWord("gaf")
        d.tap(0)
        d.type('x')
        checkEq(
            "unknown base tap then x", d.editor.toString(),
            "xabcgà",
        )
    }
    // Chua hoc vi tri + TYPE_NULL echo tung buoc phim cung:
    // hoc duoc diem bat dau tu buoc dau, token song.
    run {
        val mode = KEY_ONLY.copy(echoKeySteps = true)
        val d = Driver(
            echoDelay = 1, mode = mode,
            learnInitialSelection = false,
        )
        d.editor.text.append("abc")
        d.editor.setSelection(3, 3)
        d.typeWord("gaf")
        checkEq(
            "unknown base key-only gaf", d.editor.toString(),
            "abcgà",
        )
        d.deliverAllEchoes()
        d.type('x')
        checkEq(
            "unknown base key-only then x", d.editor.toString(),
            "abcgã",
        )
    }
}

/**
 * Ho 3 (tester FAIL): duoi autocomplete + deleteSurroundingText
 * tra false. Fallback DEL phai xoa dung luong da tinh (duoi +
 * display cu) roi commit display moi: tieng + duoi " viet"
 * backspace ra tien, khong phai ttien. Moi che do thuc thi,
 * ke ca echo tung buoc phim cung va duoi chua kip echo.
 */
private fun autocompleteFallbackCases() {
    for (mode in ALL_MODES) {
        val d = Driver(mode = mode)
        d.typeWord("tieengs")
        d.deliverAllEchoes()
        d.addAutocompleteTail(" việt")
        d.backspace()
        checkEq(
            "tail backspace mode=${mode.name}",
            d.editor.toString(), "tiến",
        )
        d.deliverAllEchoes()
        d.backspace()
        checkEq(
            "tail backspace again mode=${mode.name}",
            d.editor.toString(), "tiế",
        )
    }
    // Echo tung buoc DEL/go phim trung gian khong reset token.
    for (base in listOf(DEL_FAIL, BOTH_FAIL, KEY_ONLY)) {
        val mode = base.copy(
            name = base.name + "+key-step-echoes",
            echoKeySteps = true,
        )
        val d = Driver(mode = mode)
        d.typeWord("tieengs")
        d.deliverAllEchoes()
        checkEq(
            "key-step tieengs mode=${mode.name}",
            d.editor.toString(), "tiếng",
        )
        d.addAutocompleteTail(" việt")
        d.backspace()
        checkEq(
            "key-step tail backspace mode=${mode.name}",
            d.editor.toString(), "tiến",
        )
        d.deliverAllEchoes()
        // Token con song sau echo trung gian: xoa tiep dung.
        d.backspace()
        checkEq(
            "key-step token alive mode=${mode.name}",
            d.editor.toString(), "tiế",
        )
        d.deliverAllEchoes()
    }
    // Duoi autocomplete chua kip echo (det chua biet duoi) ma
    // fallback DEL van xoa dung nho doc vung chon thuc te.
    run {
        val d = Driver(mode = DEL_FAIL)
        d.typeWord("tieengs")
        d.deliverAllEchoes()
        // Editor chen duoi nhung echo chua giao cho det.
        d.editor.text.append(" việt")
        d.editor.setSelection(5, 10)
        d.backspace()
        checkEq(
            "tail unknown fallback backspace",
            d.editor.toString(), "tiến",
        )
    }
    // Xoa token ve rong khi con duoi: duoi cung phai mat.
    for (mode in ALL_MODES) {
        val d = Driver(mode = mode)
        d.typeWord("gaf")
        d.deliverAllEchoes()
        d.addAutocompleteTail(" x")
        d.backspace()
        checkEq(
            "tail shrink mode=${mode.name}",
            d.editor.toString(), "g",
        )
        d.deliverAllEchoes()
        // Editor lai chen duoi sau display moi.
        d.addAutocompleteTail("a")
        d.backspace()
        checkEq(
            "tail delete to empty mode=${mode.name}",
            d.editor.toString(), "",
        )
        d.deliverAllEchoes()
        d.typeWord("cook")
        checkEq(
            "tail empty then cook mode=${mode.name}",
            d.editor.toString(), "cook",
        )
    }
    // Space/dau cau thay duoi o moi che do.
    for (mode in ALL_MODES) {
        val d = Driver(mode = mode)
        d.typeWord("tieengs")
        d.deliverAllEchoes()
        d.addAutocompleteTail(" việt")
        d.space()
        checkEq(
            "tail space mode=${mode.name}",
            d.editor.toString(), "tiếng ",
        )
        val d2 = Driver(mode = mode)
        d2.typeWord("tieengs")
        d2.deliverAllEchoes()
        d2.addAutocompleteTail(" việt")
        d2.punct(".")
        checkEq(
            "tail punct mode=${mode.name}",
            d2.editor.toString(), "tiếng.",
        )
    }
    // deleteWord khi token da chot con duoi: xoa dung duoi o
    // moi che do, khong lech normal/fallback.
    for (mode in ALL_MODES) {
        val d = Driver(mode = mode)
        d.typeWord("tieengs")
        d.space()
        d.deliverAllEchoes()
        d.addAutocompleteTail(" việt")
        d.deleteWord()
        checkEq(
            "tail deleteWord mode=${mode.name}",
            d.editor.toString(), "tiếng ",
        )
    }
    // Go tiep khi con duoi: ky tu moi thay duoi, token song.
    for (mode in ALL_MODES) {
        val d = Driver(mode = mode)
        d.typeWord("tieeng")
        d.deliverAllEchoes()
        d.addAutocompleteTail(" việt")
        d.type('s')
        checkEq(
            "tail type modifier mode=${mode.name}",
            d.editor.toString(), "tiếng",
        )
    }
}

/** Residual: noteExternalCommit boi den, ic null, tail cu. */
private fun residualCases() {
    // Dan/emoji thay vung chon tay: committedTail la text moi,
    // khong giu duoi cu truoc vung chon.
    run {
        val det = DeterministicEditor()
        det.onSelection(-1, -1, 0, 0)
        det.noteExternalCommit("anh ")
        det.onSelection(0, 0, 4, 4)
        det.onSelection(4, 4, 0, 3)
        check("residual manual selection", det.hasManualSelection)
        det.noteExternalCommit("em ")
        checkEq(
            "residual external commit tail",
            det.committedTail ?: "<null>", "em ",
        )
        check(
            "residual external commit cursor",
            det.expectedCursor == 3,
            "expected=${det.expectedCursor}",
        )
    }
    // ic null giua chung: ops bi bo, trang thai reset, phim sau
    // khong xoa/commit theo vi tri khong co that.
    run {
        val d = Driver()
        d.typeWord("gaf")
        d.deliverAllEchoes()
        d.icNull = true
        d.type('x')
        checkEq("ic null text kept", d.editor.toString(), "gà")
        d.icNull = false
        d.typeWord("cook")
        checkEq(
            "ic null then cook appends", d.editor.toString(),
            "gàcook",
        )
    }
    // Double-space sau khi dan text ket thuc bang chu + space
    // van dung duoi da theo doi.
    run {
        val d = Driver()
        d.typeWord("anh")
        d.space()
        d.deliverAllEchoes()
        checkEq(
            "tail after space", d.det.committedTail ?: "<null>",
            "anh ",
        )
    }
}

private fun typeNullCases() {
    // TYPE_NULL: phim cung thang, khong Telex, DEL xoa 1 ky tu,
    // boi den + DEL xoa tron vung chon. Mirror duong service:
    // noteExternalCommit + Append tung ky tu.
    val editor = SimEditor(KEY_ONLY)
    val det = DeterministicEditor()
    det.onSelection(-1, -1, 0, 0)
    fun keyText(s: String) {
        val selLen = det.knownSelectionLength
        det.noteExternalCommit(s)
        editor.apply(
            listOf(DeterministicEditor.Op.Append(s, selLen)),
        )
        if (editor.usedKeyEvents) {
            det.expandLastEchoKeyEventSequence(
                editor.deletePresses, editor.typedLengths,
                editor.surroundingDeleteCount,
            )
        }
    }
    for (ch in "tieengs") keyText(ch.toString())
    checkEq("type_null literal", editor.toString(), "tieengs")
    val selLen = det.knownSelectionLength
    det.noteExternalDelete(1)
    editor.apply(
        listOf(DeterministicEditor.Op.DeleteBefore(1, selLen)),
    )
    checkEq("type_null del", editor.toString(), "tieeng")
    for (ch in " cook") keyText(ch.toString())
    checkEq("type_null cook", editor.toString(), "tieeng cook")
    // Boi den "cook" roi DEL: xoa tron vung chon mot lan.
    val oldStart = editor.selStart
    editor.setSelection(7, 11)
    det.onSelection(oldStart, oldStart, 7, 11)
    check("type_null manual selection", det.hasManualSelection)
    editor.apply(det.deleteSelection())
    checkEq(
        "type_null selection delete", editor.toString(),
        "tieeng ",
    )
}

/**
 * Ho 1 vong 3 (tester FAIL 157): stale composite sau reset.
 * Go cook o che do fallback/TYPE_NULL, phim k la Replace
 * co->cook tach thanh buoc le phim cung trong stale khi
 * gui tin/xoa sach/cham/boi den truoc echo, go ngay aa.
 * Editor echo 1 chuyen doi gop cho batch (2,2 -> 4,4) den
 * giua 2 phim a (hoac sau aa truoc phim dau) phai khop
 * composite cac buoc stale lien tiep, khong reset token aa.
 * Echo tung buoc phim cung cung vay: commit-false co buoc
 * trung gian 2 -> 1 (xoa surrounding ve 0 roi go ky tu dau)
 * khong nam exact trong stale, chi khop composite 2->0->1.
 * Quet moi mode x echoKeySteps x delay x trigger reset;
 * sau aa giao het echo tre roi go s: token con song thi
 * aas -> a^' (U+1EA5), token bi reset oan thi aa + s.
 */
private fun staleCompositeCases() {
    val triggers: List<Pair<String, (Driver) -> String>> =
        listOf(
            "send" to { d: Driver ->
                d.sendAndClear(); "ấ"
            },
            "external-clear" to { d: Driver ->
                d.externalClear(); "ấ"
            },
            "tap0" to { d: Driver ->
                d.tap(0); "ấcook"
            },
            "tap2" to { d: Driver ->
                d.tap(2); "coấok"
            },
            "select-all" to { d: Driver ->
                d.select(0, 4); "ấ"
            },
            "select-part" to { d: Driver ->
                d.select(0, 2); "ấok"
            },
        )
    for (base in ALL_MODES) {
        for (keySteps in listOf(false, true)) {
            val mode = base.copy(
                name = base.name +
                    if (keySteps) "+key-step-echoes" else "",
                echoKeySteps = keySteps,
            )
            for (delay in 0..5) {
                for ((triggerName, trigger) in triggers) {
                    val d = Driver(echoDelay = delay, mode = mode)
                    d.typeWord("cook")
                    val expected = trigger(d)
                    d.type('a')
                    d.type('a')
                    d.deliverAllEchoes()
                    d.type('s')
                    checkEq(
                        "stale composite mode=${mode.name} " +
                            "delay=$delay trigger=$triggerName",
                        d.editor.toString(), expected,
                    )
                }
            }
        }
    }
}

/**
 * Ho 2 vong 3 (tester FAIL 27): unknown-base + gui tin.
 * Chua hoc vi tri tuyet doi luc mo o (Service khong seed
 * initialSelStart/End), go cook, gui tin/xoa sach, go aa,
 * echo tre 3-8 den sau reset. Ky vong unknown-base bi
 * moveQueueToStale bo han thi echo cu gay MISMATCH_RESET
 * -> aa thay vi a^. Stale dang offset phai nhan echo cu
 * (hoc duoc base tu echo stale dau tien), va duong seed
 * initial selection cua Service cung phai dung. Quet moi
 * mode x echoKeySteps x delay 3-8, o trong va o co san
 * chu, seed va khong seed; sau aa giao het echo roi go s.
 */
private fun unknownBaseSendCases() {
    for (initialText in listOf("", "abc")) {
        for (seeded in listOf(false, true)) {
            for (base in ALL_MODES) {
                for (keySteps in listOf(false, true)) {
                    val mode = base.copy(
                        name = base.name +
                            if (keySteps) {
                                "+key-step-echoes"
                            } else {
                                ""
                            },
                        echoKeySteps = keySteps,
                    )
                    for (delay in 3..8) {
                        for (send in listOf(true, false)) {
                            val d = Driver(
                                echoDelay = delay,
                                mode = mode,
                                learnInitialSelection = seeded,
                                initialText = initialText,
                            )
                            d.typeWord("cook")
                            if (send) {
                                d.sendAndClear()
                            } else {
                                d.externalClear()
                            }
                            d.type('a')
                            d.type('a')
                            d.deliverAllEchoes()
                            d.type('s')
                            checkEq(
                                "unknown-base send " +
                                    "initial=<$initialText> " +
                                    "seeded=$seeded " +
                                    "mode=${mode.name} " +
                                    "delay=$delay send=$send",
                                d.editor.toString(), "ấ",
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Ho vong 4-1 (tester FAIL): pheej/tieengs gui tin roi token
 * bien doi ngay, quet delay x moi mode fallback/TYPE_NULL x
 * echo tung buoc. Echo tre cua token cu (ke ca buoc trung
 * gian expand cua batch fallback) khong duoc reset token moi:
 * ee -> e^, aa + s -> a^' sac.
 */
private fun sendTransformCases() {
    for (base in ALL_MODES) {
        for (keySteps in listOf(false, true)) {
            val mode = base.copy(
                name = base.name +
                    if (keySteps) "+key-step-echoes" else "",
                echoKeySteps = keySteps,
            )
            for (delay in 0..5) {
                val d = Driver(echoDelay = delay, mode = mode)
                d.typeWord("pheej")
                d.sendAndClear()
                d.typeWord("ee")
                d.deliverAllEchoes()
                checkEq(
                    "send transform pheej->ee mode=${mode.name} " +
                        "delay=$delay",
                    d.editor.toString(), "ê",
                )
                val d2 = Driver(echoDelay = delay, mode = mode)
                d2.typeWord("tieengs")
                d2.sendAndClear()
                d2.typeWord("aa")
                d2.deliverAllEchoes()
                d2.type('s')
                checkEq(
                    "send transform tieengs->aas " +
                        "mode=${mode.name} delay=$delay",
                    d2.editor.toString(), "ấ",
                )
            }
        }
    }
}

/**
 * Ho vong 4-2 (tester FAIL 36/72): pheej da settled (echo
 * giao het, hang doi song rong) roi app xoa sach/cham 0/1/2.
 * Buoc trung gian expand cua batch da bi echo gop tieu thu
 * khong duoc con residue trong stale nuot echo clear/tap:
 * token cu phai reset, ee go sau bien doi thanh e^ tai dung
 * vi tri cham.
 */
private fun settledClearTapCases() {
    val triggers: List<Pair<String, (Driver) -> String>> =
        listOf(
            "external-clear" to { d: Driver ->
                d.externalClear(); "ê"
            },
            "tap0" to { d: Driver -> d.tap(0); "êphệ" },
            "tap1" to { d: Driver -> d.tap(1); "pêhệ" },
            "tap2" to { d: Driver -> d.tap(2); "phêệ" },
        )
    for (base in ALL_MODES) {
        for (keySteps in listOf(false, true)) {
            val mode = base.copy(
                name = base.name +
                    if (keySteps) "+key-step-echoes" else "",
                echoKeySteps = keySteps,
            )
            for (delay in 0..2) {
                for ((triggerName, trigger) in triggers) {
                    val d = Driver(echoDelay = delay, mode = mode)
                    d.typeWord("pheej")
                    d.deliverAllEchoes()
                    checkEq(
                        "settled pheej mode=${mode.name} " +
                            "delay=$delay trigger=$triggerName",
                        d.editor.toString(), "phệ",
                    )
                    val expected = trigger(d)
                    d.typeWord("ee")
                    d.deliverAllEchoes()
                    checkEq(
                        "settled clear/tap mode=${mode.name} " +
                            "delay=$delay trigger=$triggerName",
                        d.editor.toString(), expected,
                    )
                }
            }
        }
    }
}

/**
 * Ho vong 4-3 (tester FAIL 54): echo xoa sach sau gui tin
 * xep FIFO sau echo go, den sau phim dau tin moi khi go
 * nhanh. noteEnterKey phai ghi ky vong clear vao stale de
 * echo clear tre bi bo qua, khong reset token moi:
 * cook gui -> aa + s ra a^' sac, pheej gui -> ee ra e^,
 * moi mode delay 0-2 (quet rong hon 0-5).
 */
private fun queuedClearEchoCases() {
    for (base in ALL_MODES) {
        for (keySteps in listOf(false, true)) {
            val mode = base.copy(
                name = base.name +
                    if (keySteps) "+key-step-echoes" else "",
                echoKeySteps = keySteps,
            )
            for (delay in 0..5) {
                val d = Driver(echoDelay = delay, mode = mode)
                d.typeWord("cook")
                d.sendAndClearQueued()
                d.typeWord("aa")
                d.deliverAllEchoes()
                d.type('s')
                checkEq(
                    "queued clear cook->aas mode=${mode.name} " +
                        "delay=$delay",
                    d.editor.toString(), "ấ",
                )
                val d2 = Driver(echoDelay = delay, mode = mode)
                d2.typeWord("pheej")
                d2.sendAndClearQueued()
                d2.typeWord("ee")
                d2.deliverAllEchoes()
                checkEq(
                    "queued clear pheej->ee mode=${mode.name} " +
                        "delay=$delay",
                    d2.editor.toString(), "ê",
                )
            }
        }
    }
}

/**
 * Ho vong 5 (tester FAIL residue-tap): pheej fallback echo
 * delay3 gop, echo no-op 3 -> 3 cua batch phe/phệ khong
 * giao, settled roi cham vi tri 1: echo tap 3 -> 1 trung
 * composite mot phan batch expand con ton (DEL 3 -> 2 -> 1)
 * bi nuot, sentDisplay van phệ nen Replace delete3 an p,
 * ee ra êhệ thay vi pêhệ. Quet pheej/tieengs settled tap
 * moi vi tri + external-clear, moi mode fallback/TYPE_NULL,
 * delay 0-5, echo gop/per-op, co/khong bo echo no-op: tap/
 * clear sau settled phai reset token, ee bien doi tai dung
 * vi tri cham. Settled ma khong cham thi token van song:
 * doi dau tiep (pheej + r, tieengs + f) o echo gop bo
 * no-op va per-op delay0.
 */
private fun settledTapNoOpDropCases() {
    val words = listOf("pheej" to "phệ", "tieengs" to "tiếng")
    for (base in ALL_MODES) {
        for (keySteps in listOf(false, true)) {
            for (dropNoOp in listOf(false, true)) {
                val mode = base.copy(
                    name = base.name +
                        (if (keySteps) "+per-op" else "+gop") +
                        if (dropNoOp) "+drop-noop" else "",
                    echoKeySteps = keySteps,
                    dropNoOpEchoes = dropNoOp,
                )
                for (delay in 0..5) {
                    for ((keys, word) in words) {
                        for (pos in 0 until word.length) {
                            val d = Driver(
                                echoDelay = delay, mode = mode,
                            )
                            d.typeWord(keys)
                            d.deliverAllEchoes()
                            checkEq(
                                "settled word mode=${mode.name} " +
                                    "delay=$delay $keys tap=$pos",
                                d.editor.toString(), word,
                            )
                            d.tap(pos)
                            d.typeWord("ee")
                            d.deliverAllEchoes()
                            checkEq(
                                "settled tap mode=${mode.name} " +
                                    "delay=$delay $keys tap=$pos",
                                d.editor.toString(),
                                word.substring(0, pos) + "ê" +
                                    word.substring(pos),
                            )
                        }
                        val d = Driver(
                            echoDelay = delay, mode = mode,
                        )
                        d.typeWord(keys)
                        d.deliverAllEchoes()
                        d.externalClear()
                        d.typeWord("ee")
                        d.deliverAllEchoes()
                        checkEq(
                            "settled clear mode=${mode.name} " +
                                "delay=$delay $keys",
                            d.editor.toString(), "ê",
                        )
                    }
                }
            }
        }
    }
    // Settled khong cham: token con song de doi dau tiep.
    for (base in ALL_MODES) {
        val gopDrop = base.copy(
            name = base.name + "+gop+drop-noop",
            dropNoOpEchoes = true,
        )
        for (delay in 0..5) {
            val d = Driver(echoDelay = delay, mode = gopDrop)
            d.typeWord("pheej")
            d.deliverAllEchoes()
            d.type('r')
            d.deliverAllEchoes()
            checkEq(
                "settled transform pheej+r mode=${gopDrop.name} " +
                    "delay=$delay",
                d.editor.toString(), "phể",
            )
            val d2 = Driver(echoDelay = delay, mode = gopDrop)
            d2.typeWord("tieengs")
            d2.deliverAllEchoes()
            d2.type('f')
            d2.deliverAllEchoes()
            checkEq(
                "settled transform tieengs+f " +
                    "mode=${gopDrop.name} delay=$delay",
                d2.editor.toString(), "tiềng",
            )
        }
        val perOp = base.copy(
            name = base.name + "+per-op", echoKeySteps = true,
        )
        val d = Driver(echoDelay = 0, mode = perOp)
        d.typeWord("pheej")
        d.deliverAllEchoes()
        d.type('r')
        d.deliverAllEchoes()
        checkEq(
            "per-op delay0 transform pheej+r mode=${perOp.name}",
            d.editor.toString(), "phể",
        )
        val d2 = Driver(echoDelay = 0, mode = perOp)
        d2.typeWord("tieengs")
        d2.deliverAllEchoes()
        d2.type('f')
        d2.deliverAllEchoes()
        checkEq(
            "per-op delay0 transform tieengs+f " +
                "mode=${perOp.name}",
            d2.editor.toString(), "tiềng",
        )
    }
}

/**
 * Ho vong 6 (tester FAIL regression + residue tap W=0):
 *
 * 1. Echo batch moi nhat con tuoi khong het hieu luc:
 * dduowngf commit-false per-key-step delay0/1, phim w
 * Replace delete3 net 3 -> 3, echo buoc dau 3 -> 1 trung
 * composite residue bi bang chung echo gop cua batch dd coi
 * la tap -> reset, duongf thay duong. dajaaaaa delay2 echo
 * tre sau batch sau (echo con pending) mat a, paragraph
 * commit-false per-key-step vo. Guard do tuoi + trang thai
 * hang doi: batch vua sinh con tuoi hoac echo con pending
 * thi uu tien echo, bang chung pending/gop khong ap batch
 * vua sinh.
 * 2. Residue tap W=0 settled duoi 800ms: pheej/tieengs
 * drop-no-op fallback gop/per-op, giao het echo khong cho
 * them (W=0), hang doi chi con residue, tap moi vi tri +
 * external-clear phai reset token bat ke tuoi, ee bien doi
 * tai dung vi tri cham. Settled khong cham thi token van
 * song de doi dau tiep.
 * 3. Fuzz FIFO: go tu bien doi voi echo tre giao dung thu
 * tu hang doi, rut mot phan FIFO ngau nhien roi giao het
 * khong cho, tap settled W=0 + ee.
 */
private fun freshResidueAndSettledTapW0Cases() {
    // 1a. dduowngf/dajaaaaa commit-false per-key-step.
    val commitPerOp = COMMIT_FAIL.copy(
        name = "commit-false+per-op", echoKeySteps = true,
    )
    for (delay in listOf(0, 1)) {
        val d = Driver(echoDelay = delay, mode = commitPerOp)
        d.typeWord("dduowngf")
        d.deliverAllEchoesSettledNoWait()
        checkEq(
            "fresh echo dduowngf commit-false per-op delay=$delay",
            d.editor.toString(), "đường",
        )
        d.space()
        d.deliverAllEchoesSettledNoWait()
        checkEq(
            "fresh echo dduowngf+space delay=$delay",
            d.editor.toString(), "đường ",
        )
    }
    for (delay in listOf(0, 1, 2, 3)) {
        val d = Driver(echoDelay = delay, mode = commitPerOp)
        d.typeWord("dajaaaaa")
        d.deliverAllEchoesSettledNoWait()
        checkEq(
            "fresh/pending echo dajaaaaa commit-false " +
                "per-op delay=$delay",
            d.editor.toString(), "dạaaaaa",
        )
    }
    // Cung hai tu o cac fallback phim cung khac, per-op.
    for (base in listOf(BOTH_FAIL, KEY_ONLY, DEL_FAIL)) {
        val mode = base.copy(
            name = base.name + "+per-op", echoKeySteps = true,
        )
        for (delay in listOf(0, 1, 2)) {
            for ((keys, word) in listOf(
                "dduowngf" to "đường",
                "dajaaaaa" to "dạaaaaa",
            )) {
                val d = Driver(echoDelay = delay, mode = mode)
                d.typeWord(keys)
                d.deliverAllEchoesSettledNoWait()
                checkEq(
                    "fresh echo mode=${mode.name} delay=$delay $keys",
                    d.editor.toString(), word,
                )
            }
        }
    }
    // 1b. Paragraph commit-false per-key-step, echo tre dan.
    val paragraphKeys = "server database cook shop tieengs " +
        "vieetj dduowngf hello welcome happy"
    val paragraphExpected = "server database cook shop " +
        "tiếng việt đường hello welcome happy"
    for (delay in listOf(0, 1, 2, 3)) {
        val d = Driver(echoDelay = delay, mode = commitPerOp)
        for (ch in paragraphKeys) {
            if (ch == ' ') d.space() else d.type(ch)
        }
        d.punct(".")
        d.deliverAllEchoesSettledNoWait()
        checkEq(
            "paragraph commit-false per-op delay=$delay",
            d.editor.toString(), "$paragraphExpected.",
        )
    }
    // 2. Tap/clear W=0 settled drop-no-op, gop va per-op.
    val words = listOf("pheej" to "phệ", "tieengs" to "tiếng")
    for (base in ALL_MODES) {
        for (keySteps in listOf(false, true)) {
            val mode = base.copy(
                name = base.name +
                    (if (keySteps) "+per-op" else "+gop") +
                    "+drop-noop",
                echoKeySteps = keySteps,
                dropNoOpEchoes = true,
            )
            for (delay in 0..5) {
                for ((keys, word) in words) {
                    for (pos in 0 until word.length) {
                        val d = Driver(
                            echoDelay = delay, mode = mode,
                        )
                        d.typeWord(keys)
                        d.deliverAllEchoesSettledNoWait()
                        checkEq(
                            "W0 settled word mode=${mode.name} " +
                                "delay=$delay $keys tap=$pos",
                            d.editor.toString(), word,
                        )
                        check(
                            "W0 settled queue mode=${mode.name} " +
                                "delay=$delay $keys tap=$pos",
                            d.pendingEchoCount == 0,
                            "pending=${d.pendingEchoCount}",
                        )
                        d.tap(pos)
                        d.typeWord("ee")
                        d.deliverAllEchoesSettledNoWait()
                        checkEq(
                            "W0 settled tap mode=${mode.name} " +
                                "delay=$delay $keys tap=$pos",
                            d.editor.toString(),
                            word.substring(0, pos) + "ê" +
                                word.substring(pos),
                        )
                    }
                    val d = Driver(echoDelay = delay, mode = mode)
                    d.typeWord(keys)
                    d.deliverAllEchoesSettledNoWait()
                    d.externalClear()
                    d.typeWord("ee")
                    d.deliverAllEchoesSettledNoWait()
                    checkEq(
                        "W0 settled clear mode=${mode.name} " +
                            "delay=$delay $keys",
                        d.editor.toString(), "ê",
                    )
                }
            }
        }
    }
    // Settled W=0 khong cham: token con song, doi dau tiep.
    // Gop+drop-noop echo no-op khong den nen token song o moi
    // delay; per-op chuoi echo hoan tat toi diem cuoi batch
    // thi ambiguous xac nhan echo o moi delay/tuoi (vong 7),
    // khong con cua tuoi 100ms quyet dinh reset.
    for (base in ALL_MODES) {
        for (keySteps in listOf(false, true)) {
            val mode = base.copy(
                name = base.name +
                    (if (keySteps) "+per-op" else "+gop") +
                    "+drop-noop",
                echoKeySteps = keySteps,
                dropNoOpEchoes = true,
            )
            val delays = (0..5).toList()
            for (delay in delays) {
                val d = Driver(echoDelay = delay, mode = mode)
                d.typeWord("pheej")
                d.deliverAllEchoesSettledNoWait()
                d.type('r')
                d.deliverAllEchoesSettledNoWait()
                checkEq(
                    "W0 settled transform pheej+r " +
                        "mode=${mode.name} delay=$delay",
                    d.editor.toString(), "phể",
                )
                val d2 = Driver(echoDelay = delay, mode = mode)
                d2.typeWord("tieengs")
                d2.deliverAllEchoesSettledNoWait()
                d2.type('f')
                d2.deliverAllEchoesSettledNoWait()
                checkEq(
                    "W0 settled transform tieengs+f " +
                        "mode=${mode.name} delay=$delay",
                    d2.editor.toString(), "tiềng",
                )
            }
        }
    }
    // 3. Fuzz FIFO: echo tre giao dung thu tu hang doi khi
    // go, rut mot phan FIFO roi giao het W=0, tap + ee.
    val fuzzWords = listOf(
        "pheej" to "phệ", "tieengs" to "tiếng",
        "dduowngf" to "đường", "dajaaaaa" to "dạaaaaa",
        "vieetj" to "việt", "cook" to "cook",
    )
    val random = kotlin.random.Random(20261231)
    repeat(700) { caseIndex ->
        val (keys, word) = fuzzWords[random.nextInt(fuzzWords.size)]
        val base = ALL_MODES[random.nextInt(ALL_MODES.size)]
        val keySteps = random.nextBoolean()
        val dropNoOp = random.nextBoolean()
        val mode = base.copy(
            name = base.name +
                (if (keySteps) "+per-op" else "+gop") +
                if (dropNoOp) "+drop-noop" else "",
            echoKeySteps = keySteps,
            dropNoOpEchoes = dropNoOp,
        )
        val delay = random.nextInt(0, 6)
        val pos = random.nextInt(0, word.length)
        val d = Driver(echoDelay = delay, mode = mode)
        d.typeWord(keys)
        // Rut mot phan echo cu nhat dang cho, dung FIFO, roi
        // giao het con lai khong cho them.
        repeat(random.nextInt(0, 4)) {
            d.deliverNextEcho()
        }
        d.deliverAllEchoesSettledNoWait()
        checkEq(
            "fuzz FIFO#$caseIndex mode=${mode.name} " +
                "delay=$delay $keys settled",
            d.editor.toString(), word,
        )
        d.tap(pos)
        d.typeWord("ee")
        d.deliverAllEchoesSettledNoWait()
        checkEq(
            "fuzz FIFO#$caseIndex mode=${mode.name} " +
                "delay=$delay $keys tap=$pos",
            d.editor.toString(),
            word.substring(0, pos) + "ê" + word.substring(pos),
        )
    }
}


/**
 * Ho vong 7 (tester FAIL echo tre >100ms): pheej dung, echo
 * per-key-step 3 -> 2 -> 1 -> 0 -> 3 den tuoi 101ms bi expire
 * coi tap settled reset, go s ra phệs thay phế. Selection +
 * thoi gian khong phan biet duoc transition dau cua echo tre
 * voi tap settled, nen tri hoan quyet dinh: ambiguous cho
 * chuoi step, hoan tat toi diem cuoi batch truoc phim ke thi
 * echo giu token; phim ke den khi chuoi chua hoan tat thi
 * buffer phim toi timeout, chuoi hoan tat trong cua thi bien
 * doi tiep, het timeout thi tap/clear reset xu ly phim tai
 * vi tri tap. Quet pheej+s/tieengs+f/dduowngf+s/aas+f tuoi
 * echo 101/150/300/1000ms, fallback per-key-step delay 2-10;
 * giao mot phan chuoi roi go chen; tap settled go ngay (phim
 * buffer, timeout flush tai vi tri tap); tap roi cho het
 * timeout roi go; echo giao do dang dung qua timeout thi coi
 * tap (danh doi ghi ro).
 */
private fun ambiguousResidueCases() {
    val words = listOf(
        Triple("pheej", 's', "phế"),
        Triple("tieengs", 'f', "tiềng"),
        Triple("dduowngf", 's', "đướng"),
        Triple("aas", 'f', "ầ"),
    )
    val fallbackModes = listOf(
        DEL_FAIL, COMMIT_FAIL, BOTH_FAIL, KEY_ONLY,
    ).map {
        it.copy(name = it.name + "+per-op", echoKeySteps = true)
    }
    // Echo tre tuoi bat ky, dung lai cho chuoi giao het roi
    // moi go phim bien doi tiep: token phai song.
    for (mode in fallbackModes) {
        for (delay in 2..10) {
            for (ageMs in listOf(101L, 150L, 300L, 1000L)) {
                for ((keys, next, expected) in words) {
                    val d = Driver(echoDelay = delay, mode = mode)
                    d.typeWord(keys)
                    d.setClockMs(d.lastBatchClockMs + ageMs)
                    d.deliverEchoesNow()
                    check(
                        "ambiguous echo age=${ageMs}ms " +
                            "mode=${mode.name} delay=$delay $keys " +
                            "resolved",
                        !d.det.ambiguousResidueActive,
                    )
                    d.type(next)
                    d.deliverAllEchoesSettledNoWait()
                    checkEq(
                        "ambiguous echo age=${ageMs}ms " +
                            "mode=${mode.name} delay=$delay " +
                            "$keys+$next",
                        d.editor.toString(), expected,
                    )
                }
            }
        }
    }
    // Giao mot phan chuoi step cua batch cuoi roi go chen:
    // phim buffer, chuoi giao tiep hoan tat thi flush bien
    // doi, khong reset nhu tap.
    for (mode in fallbackModes) {
        for (partialSteps in listOf(1, 2)) {
            for ((keys, next, expected) in words) {
                val d = Driver(echoDelay = 5, mode = mode)
                d.typeWord(keys)
                d.setClockMs(d.lastBatchClockMs + 300L)
                // Giao het echo cac batch truoc, giu echo batch
                // cuoi de giao mot phan chuoi cua no.
                while (d.pendingEchoCount >
                    d.lastBatchEchoCount
                ) {
                    d.deliverNextEchoNow()
                }
                // Chuoi ngan (aas 1 -> 0 -> 1, commit-false
                // echo mot step no-op) thi giao mot phan toi
                // da con mot step chua giao; chuoi mot step
                // thi khong co trang thai giao do dang.
                val stepsToDeliver = minOf(
                    partialSteps,
                    maxOf(0, d.lastBatchEchoCount - 1),
                )
                repeat(stepsToDeliver) { d.deliverNextEchoNow() }
                if (stepsToDeliver > 0) {
                    check(
                        "ambiguous partial=$partialSteps " +
                            "mode=${mode.name} $keys active",
                        d.det.ambiguousResidueActive,
                    )
                }
                d.type(next)
                if (stepsToDeliver > 0) {
                    check(
                        "ambiguous partial=$partialSteps " +
                            "mode=${mode.name} $keys+$next " +
                            "buffered",
                        d.bufferedKeyCount == 1,
                        "buffered=${d.bufferedKeyCount}",
                    )
                }
                d.deliverEchoesNow()
                d.deliverAllEchoesSettledNoWait()
                checkEq(
                    "ambiguous partial=$partialSteps " +
                        "mode=${mode.name} $keys+$next",
                    d.editor.toString(), expected,
                )
            }
        }
    }
    // Tap settled dung vi tri trung residue (gop+drop-noop,
    // residue con trong hang doi): go ngay thi phim buffer
    // toi timeout roi flush tai vi tri tap; cho het timeout
    // roi go thi token da reset san. Ca hai ra ê tai vi tri
    // cham, chi khac do tre phim dau.
    val tapWords = listOf("pheej" to "phệ", "tieengs" to "tiếng")
    for (base in listOf(DEL_FAIL, COMMIT_FAIL, BOTH_FAIL, KEY_ONLY)) {
        val mode = base.copy(
            name = base.name + "+gop+drop-noop",
            echoKeySteps = false, dropNoOpEchoes = true,
        )
        for ((keys, word) in tapWords) {
            for (pos in 1 until word.length) {
                val expected = word.substring(0, pos) + "ê" +
                    word.substring(pos)
                val d = Driver(echoDelay = 2, mode = mode)
                d.typeWord(keys)
                d.deliverAllEchoesSettledNoWait()
                d.tap(pos)
                check(
                    "ambiguous tap mode=${mode.name} $keys " +
                        "tap=$pos active",
                    d.det.ambiguousResidueActive,
                )
                d.typeWord("ee")
                check(
                    "ambiguous tap mode=${mode.name} $keys " +
                        "tap=$pos buffered",
                    d.bufferedKeyCount == 2,
                    "buffered=${d.bufferedKeyCount}",
                )
                d.waitAmbiguousTimeout()
                d.deliverAllEchoesSettledNoWait()
                checkEq(
                    "ambiguous tap type-now mode=${mode.name} " +
                        "$keys tap=$pos",
                    d.editor.toString(), expected,
                )
                val d2 = Driver(echoDelay = 2, mode = mode)
                d2.typeWord(keys)
                d2.deliverAllEchoesSettledNoWait()
                d2.tap(pos)
                d2.waitAmbiguousTimeout()
                d2.typeWord("ee")
                d2.deliverAllEchoesSettledNoWait()
                checkEq(
                    "ambiguous tap wait-then-type " +
                        "mode=${mode.name} $keys tap=$pos",
                    d2.editor.toString(), expected,
                )
            }
        }
    }
    // Danh doi: echo giao do dang roi dung qua timeout buffer
    // thi khong phan biet duoc voi tap, token bi reset, phim
    // buffer flush tai con tro editor that (cuoi token) nhung
    // khong bien doi dau duoc nua (pheej + s thanh phệs thay
    // phế). Chuoi giao trong cua timeout o tren moi dung.
    val stallMode = DEL_FAIL.copy(
        name = "deleteSurrounding-false+per-op",
        echoKeySteps = true,
    )
    val stall = Driver(echoDelay = 5, mode = stallMode)
    stall.typeWord("pheej")
    stall.setClockMs(stall.lastBatchClockMs + 300L)
    while (stall.pendingEchoCount > stall.lastBatchEchoCount) {
        stall.deliverNextEchoNow()
    }
    stall.deliverNextEchoNow()
    check(
        "ambiguous stall active", stall.det.ambiguousResidueActive,
    )
    stall.type('s')
    stall.waitAmbiguousTimeout()
    stall.deliverAllEchoesSettledNoWait()
    checkEq(
        "ambiguous stall timeout tradeoff",
        stall.editor.toString(), "phệs",
    )
}

/**
 * Fuzz vong 5: tap/select/send ngau nhien (seed co dinh)
 * tren pheej/tieengs/cook/vieetj, moi mode fallback, echo
 * gop/per-op/drop-noop, delay 0-5. Tap fuzz o trang thai
 * settled (tap ngay sau phim tren mot batch residue don le
 * trung het voi echo trung gian per-op cua chinh batch do,
 * khong phan biet duoc bang oldSel/newSel; settled tap da
 * quet exhaustive o tren), select/send ca settled lan echo
 * con tre. Sau trigger go ee: chu moi phai bien doi thanh
 * ê tai dung vi tri/vung chon, echo tre con lai khong duoc
 * pha token moi hay an chu cu.
 */
private fun fuzzTapSelectSendCases() {
    val words = listOf(
        "pheej" to "phệ", "tieengs" to "tiếng",
        "cook" to "cook", "vieetj" to "việt",
    )
    val random = kotlin.random.Random(20261231)
    repeat(900) { caseIndex ->
        val (keys, word) = words[random.nextInt(words.size)]
        val base = ALL_MODES[random.nextInt(ALL_MODES.size)]
        val keySteps = random.nextBoolean()
        val dropNoOp = random.nextBoolean()
        val mode = base.copy(
            name = base.name +
                (if (keySteps) "+per-op" else "+gop") +
                if (dropNoOp) "+drop-noop" else "",
            echoKeySteps = keySteps,
            dropNoOpEchoes = dropNoOp,
        )
        val delay = random.nextInt(0, 6)
        val trigger = random.nextInt(0, 5)
        val settled = trigger == 0 || random.nextBoolean()
        val pos = random.nextInt(0, word.length)
        val d = Driver(echoDelay = delay, mode = mode)
        d.typeWord(keys)
        if (settled) d.deliverAllEchoes()
        val expected = when (trigger) {
            0 -> {
                d.tap(pos)
                word.substring(0, pos) + "ê" + word.substring(pos)
            }
            1 -> {
                d.select(pos, pos + 1)
                word.substring(0, pos) + "ê" +
                    word.substring(pos + 1)
            }
            2 -> {
                d.select(0, word.length)
                "ê"
            }
            3 -> {
                d.sendAndClear()
                "ê"
            }
            else -> {
                d.sendAndClearQueued()
                "ê"
            }
        }
        d.typeWord("ee")
        d.deliverAllEchoes()
        checkEq(
            "fuzz#$caseIndex mode=${mode.name} delay=$delay " +
                "settled=$settled trigger=$trigger pos=$pos $keys",
            d.editor.toString(), expected,
        )
    }
}

/**
 * Stale intermediate chained: ky vong phim cung khong tach
 * duoc thanh buoc le (expand khong toi dich) thi echo tung
 * buoc DEL/go phim lien mach oldSel sau reset van la echo
 * cua minh, buoc cuoi toi dich thi rut ky vong, token moi
 * dang go khong bi reset.
 */
private fun staleIntermediateCases() {
    val det = DeterministicEditor()
    det.onSelection(-1, -1, 0, 0)
    det.syncTo("cô")
    det.onSelection(0, 0, 2, 2)
    det.syncTo("cook")
    // Buoc thuc thi khong toi dich 4: giu ky vong goc 2 -> 4
    // danh dau chuoi phim cung.
    det.expandLastEchoKeyEventSequence(
        deletePresses = 1, typedLengths = listOf(1),
    )
    det.abandonToken()
    det.syncTo("a")
    val steps = listOf(
        2 to 1, 1 to 0, 0 to 1, 1 to 2, 2 to 3, 3 to 4,
    )
    for ((old, new) in steps) {
        val verdict = det.onSelection(old, old, new, new)
        check(
            "stale intermediate $old->$new",
            verdict ==
                DeterministicEditor.SelectionVerdict.OWN_ECHO,
            "verdict=$verdict",
        )
    }
    checkEq(
        "stale intermediate token alive",
        det.sentDisplay, "a",
    )
    // Echo cua token moi van khop hang doi song sau do.
    val verdict = det.onSelection(4, 4, 5, 5)
    check(
        "stale intermediate live echo after",
        verdict ==
            DeterministicEditor.SelectionVerdict.OWN_ECHO,
        "verdict=$verdict",
    )

    // Seed initial selection: con tro tuyet doi ngay tu dau,
    // vung chon ban dau la vung chon tay, seed am/khong seed
    // de len token dang go thi bo qua.
    val seeded = DeterministicEditor()
    seeded.seedInitialSelection(3, 3)
    check(
        "seed cursor",
        seeded.expectedCursor == 3 &&
            seeded.selectionStart == 3,
        "expected=${seeded.expectedCursor}",
    )
    seeded.syncTo("gà")
    check(
        "seed then sync cursor",
        seeded.expectedCursor == 5,
        "expected=${seeded.expectedCursor}",
    )
    seeded.seedInitialSelection(0, 0)
    check(
        "seed does not overwrite token",
        seeded.expectedCursor == 5 &&
            seeded.sentDisplay == "gà",
        "expected=${seeded.expectedCursor}",
    )
    val seededRange = DeterministicEditor()
    seededRange.seedInitialSelection(2, 5)
    check(
        "seed range manual selection",
        seededRange.hasManualSelection &&
            seededRange.knownSelectionLength == 3,
        "sel=${seededRange.selectionStart}.." +
            "${seededRange.selectionEnd}",
    )
    val unseeded = DeterministicEditor()
    unseeded.seedInitialSelection(-1, -1)
    check(
        "seed unknown ignored",
        unseeded.expectedCursor == -1 &&
            unseeded.selectionStart == -1,
    )
}

/**
 * Editor controlled go composing span moi render (RN/Shopee):
 * setComposingText chen sau chu cu thay vi thay span.
 */
private class ControlledComposingEditor {
    val text = StringBuilder()
    var cursor = 0
    private var spanStart = -1
    private var spanEnd = -1

    fun setComposingText(t: String) {
        if (spanStart >= 0) {
            text.replace(spanStart, spanEnd, t)
            cursor = spanStart + t.length
        } else {
            text.insert(cursor, t)
            cursor += t.length
        }
        spanStart = cursor - t.length
        spanEnd = cursor
        // Render lai tu state: span bi go, chu o lai.
        spanStart = -1
        spanEnd = -1
    }

    fun commitText(t: String) {
        text.insert(cursor, t)
        cursor += t.length
    }

    fun deleteBefore(n: Int) {
        val from = maxOf(0, cursor - n)
        text.delete(from, cursor)
        cursor = from
    }

    override fun toString(): String = text.toString()
}

private fun strategyComparison() {
    // Composing thuan tren controlled: cook hong.
    val pure = ControlledComposingEditor()
    var raw = ""
    for (ch in "cook") {
        raw += ch
        pure.setComposingText(TelexEngine.compose(raw))
    }
    check(
        "pure composing controlled fails cook",
        pure.toString() != "cook",
        "actual=<${pure}>",
    )
    println("pure composing controlled cook -> <$pure>")

    // Hybrid: composing, ha cap delete+commit khi echo
    // candidates=-1 den (tre delay phim), resync theo hinh hoc
    // (xoa cursor-tokenStart, commit display). Echo tre >= 1
    // thi chu thua da hien truoc khi ha cap; space truoc khi
    // echo den thi chu thua chot vinh vien.
    for (delay in listOf(1, 3)) {
        val ed = ControlledComposingEditor()
        var hybridRaw = ""
        var downgraded = false
        var sentDisplay = ""
        val echoDue = mutableListOf<Int>()
        var step = 0
        var garbled = false
        fun deliver() {
            val due = echoDue.filter { it < step }
            echoDue.removeAll(due)
            if (due.isNotEmpty() && !downgraded) {
                downgraded = true
                val display = TelexEngine.compose(hybridRaw)
                ed.deleteBefore(ed.cursor)
                ed.commitText(display)
                sentDisplay = display
            }
        }
        for (ch in "cook") {
            deliver()
            hybridRaw += ch
            val display = TelexEngine.compose(hybridRaw)
            if (downgraded) {
                if (display.startsWith(sentDisplay)) {
                    ed.commitText(
                        display.substring(sentDisplay.length),
                    )
                } else {
                    ed.deleteBefore(sentDisplay.length)
                    ed.commitText(display)
                }
                sentDisplay = display
            } else {
                ed.setComposingText(display)
            }
            if (ed.toString() != display) garbled = true
            echoDue.add(step + delay)
            step++
        }
        // Space ngay truoc khi echo ha cap duoc xu ly:
        // chu thua chot vinh vien khi delay lon.
        ed.commitText(" ")
        println(
            "hybrid delay=$delay cook+space -> <$ed> " +
                "garbledIntermediate=$garbled",
        )
        check(
            "hybrid delay=$delay garbles intermediate",
            garbled,
        )
        if (delay == 3) {
            check(
                "hybrid delay=3 space before echo keeps garble",
                ed.toString() != "cook ",
                "actual=<$ed>",
            )
        }
    }

    // Delete+commit toan cuc: dung tung phim o moi echo delay
    // (da chung minh o settledCases/paragraphCases), khong co
    // trang thai span de mat nen khong race ha cap.
    val d = Driver(echoDelay = 2)
    val seen = mutableListOf<String>()
    for (ch in "cook") {
        d.type(ch)
        seen.add(d.editor.toString())
    }
    d.space()
    check(
        "delete+commit exact every key",
        seen == listOf("c", "co", "cô", "cook") &&
            d.editor.toString() == "cook ",
        "seen=$seen final=<${d.editor}>",
    )
}


/**
 * Vong 8 (tester gate fail corruption co tu cha e7a8711):
 * - commit-false per-key-step delay5: cook -> deleteWord ->
 *   cook -> space -> gaf -> space ra "cook gaf" thay "cook gà"
 *   (mismatch-reset giua gaf).
 * - fuzz-settled fallback coalesce delay0-6 diverge
 *   (coffee->cofê, nguoi->ngườii, duong->đườngf).
 * - fuzz-continuous commit-false per-key-step delay5/10
 *   (server->sêvê, afuck, office->ôfice).
 * Quet moi fallback mode x echo gop/per-key-step x drop-noop
 * x delay 0-10: doan lien tuc (echo tre xuyen tu), settled
 * sau moi tu, settled sau moi phim, delete-retype; fuzz
 * paragraph ngau nhien seed co dinh co oracle raw/display,
 * gom backspace/deleteWord/go lai chen giua doan.
 */
private val ROUND8_WORDS = listOf(
    "cook" to "cook", "gaf" to "gà", "server" to "server",
    "office" to "office", "coffee" to "coffee",
    "afuck" to "afuck", "nguowif" to "người",
    "dduowngf" to "đường", "tieengs" to "tiếng",
    "pheej" to "phệ", "vieetj" to "việt", "hello" to "hello",
    "welcome" to "welcome", "database" to "database",
    "dessign" to "design", "musse" to "muse",
    "happy" to "happy", "shop" to "shop", "drama" to "drama",
    "keue" to "kêu", "dajaaaaa" to "dạaaaaa",
    "aas" to "ấ", "ee" to "ê", "oo" to "ô",
)

private fun round8Modes(): List<EditorMode> {
    val modes = mutableListOf<EditorMode>()
    for (base in listOf(DEL_FAIL, COMMIT_FAIL, BOTH_FAIL, KEY_ONLY)) {
        for (keySteps in listOf(false, true)) {
            for (dropNoOp in listOf(false, true)) {
                modes.add(
                    base.copy(
                        name = base.name +
                            (if (keySteps) "+per-op" else "+gop") +
                            if (dropNoOp) "+drop-noop" else "",
                        echoKeySteps = keySteps,
                        dropNoOpEchoes = dropNoOp,
                    ),
                )
            }
        }
    }
    return modes
}

private fun round8CorruptionCases() {
    val modes = round8Modes()
    // 1. Delete-retype dung kich ban tester + bien the.
    for (mode in modes) {
        for (delay in 0..10) {
            val d = Driver(echoDelay = delay, mode = mode)
            d.typeWord("cook")
            d.deleteWord()
            d.typeWord("cook")
            d.space()
            d.typeWord("gaf")
            d.space()
            d.deliverAllEchoesSettledNoWait()
            checkEq(
                "r8 delete-retype mode=${mode.name} delay=$delay",
                d.editor.toString(), "cook gà ",
            )
        }
    }
    // 2. Doan lien tuc: echo tre xuyen bien tu, chi settled
    // cuoi doan. Thu tu tu xoay de cap tu ke nhau khac nhau.
    for (mode in modes) {
        for (delay in 0..10) {
            for (shift in listOf(0, 5, 11)) {
                val words = (0 until 8).map {
                    ROUND8_WORDS[(shift + it * 3) %
                        ROUND8_WORDS.size]
                }
                val d = Driver(echoDelay = delay, mode = mode)
                for ((keys, _) in words) {
                    d.typeWord(keys)
                    d.space()
                }
                d.deliverAllEchoesSettledNoWait()
                checkEq(
                    "r8 continuous mode=${mode.name} " +
                        "delay=$delay shift=$shift",
                    d.editor.toString(),
                    words.joinToString("") { it.second + " " },
                )
            }
        }
    }
    // 3. Settled sau moi tu+space, va settled sau moi phim.
    for (mode in modes) {
        for (delay in 0..10) {
            val d = Driver(echoDelay = delay, mode = mode)
            val expected = StringBuilder()
            for ((keys, word) in ROUND8_WORDS) {
                d.typeWord(keys)
                d.space()
                d.deliverAllEchoesSettledNoWait()
                expected.append(word).append(' ')
                checkEq(
                    "r8 settled-word mode=${mode.name} " +
                        "delay=$delay $keys",
                    d.editor.toString(), expected.toString(),
                )
            }
            val d2 = Driver(echoDelay = delay, mode = mode)
            val expected2 = StringBuilder()
            for ((keys, word) in ROUND8_WORDS) {
                for (ch in keys) {
                    d2.type(ch)
                    d2.deliverAllEchoesSettledNoWait()
                }
                d2.space()
                d2.deliverAllEchoesSettledNoWait()
                expected2.append(word).append(' ')
                checkEq(
                    "r8 settled-key mode=${mode.name} " +
                        "delay=$delay $keys",
                    d2.editor.toString(), expected2.toString(),
                )
            }
        }
    }
    // 4. Burst buffer tran tuyet doi + emoji flush: tap dung
    // vi tri residue, go burst lien tuc khong gia han deadline
    // 200ms, het tran flush nhu tap roi phim sau chay ngay;
    // emoji chot ambiguous va flush phim buffer truoc emoji.
    run {
        val mode = COMMIT_FAIL.copy(
            name = "commit-false+gop+drop-noop",
            echoKeySteps = false, dropNoOpEchoes = true,
        )
        val d = Driver(echoDelay = 2, mode = mode)
        d.typeWord("pheej")
        d.deliverAllEchoesSettledNoWait()
        d.tap(1)
        check(
            "r8 burst ambiguous active",
            d.det.ambiguousResidueActive,
        )
        d.type('e')
        d.advanceSteps(1)
        d.type('e')
        check(
            "r8 burst buffered before cap",
            d.bufferedKeyCount == 2,
            "buffered=${d.bufferedKeyCount}",
        )
        d.advanceSteps(1)
        // Het tran tuyet doi du phim vua den 1 step truoc:
        // phim nay kich flush tap truoc, khong buffer tiep.
        d.type('a')
        check(
            "r8 burst cap flushes, no freeze",
            d.bufferedKeyCount == 0 &&
                !d.det.ambiguousResidueActive,
            "buffered=${d.bufferedKeyCount} " +
                "amb=${d.det.ambiguousResidueActive}",
        )
        d.deliverAllEchoesSettledNoWait()
        checkEq(
            "r8 burst cap editor", d.editor.toString(), "peeahệ",
        )
        val d2 = Driver(echoDelay = 2, mode = mode)
        d2.typeWord("pheej")
        d2.deliverAllEchoesSettledNoWait()
        d2.tap(1)
        d2.typeWord("ee")
        check(
            "r8 emoji buffered before",
            d2.bufferedKeyCount == 2,
            "buffered=${d2.bufferedKeyCount}",
        )
        d2.emoji("😀")
        check(
            "r8 emoji flushes buffer first",
            d2.bufferedKeyCount == 0 &&
                !d2.det.ambiguousResidueActive,
        )
        d2.deliverAllEchoesSettledNoWait()
        checkEq(
            "r8 emoji order editor",
            d2.editor.toString(), "pê😀hệ",
        )
    }
    // 5. Fuzz paragraph seed co dinh, oracle mirror raw token:
    // go tu, space, backspace, deleteWord, go lai. Settled
    // style ngau nhien: lien tuc / sau moi hanh dong.
    val random = kotlin.random.Random(20261231)
    repeat(600) { caseIndex ->
        val mode = modes[random.nextInt(modes.size)]
        val delay = random.nextInt(0, 11)
        val settleEach = random.nextBoolean()
        val d = Driver(echoDelay = delay, mode = mode)
        var committed = ""
        var raw = ""
        // Display sau backspace la tien to literal khoa, khong
        // phai compose(raw): track rieng nhu Driver.
        var oracleDisplay = ""
        fun expected(): String = committed + oracleDisplay
        val actions = random.nextInt(6, 18)
        repeat(actions) {
            val act = random.nextInt(0, 6)
            when (act) {
                0, 1, 2 -> {
                    val (keys, _) =
                        ROUND8_WORDS[random.nextInt(
                            ROUND8_WORDS.size,
                        )]
                    for (ch in keys) {
                        d.type(ch)
                        raw += ch
                        oracleDisplay = TelexEngine.compose(raw)
                        if (settleEach) {
                            d.deliverAllEchoesSettledNoWait()
                        }
                    }
                }
                3 -> {
                    d.space()
                    committed += if (raw.isEmpty()) {
                        " "
                    } else {
                        TelexEngine.composeForCommit(raw) + " "
                    }
                    raw = ""
                    oracleDisplay = ""
                }
                4 -> {
                    d.backspace()
                    if (raw.isNotEmpty()) {
                        raw = oracleDisplay.dropLast(1)
                        oracleDisplay = raw
                    } else {
                        committed = committed.dropLast(1)
                        oracleDisplay = ""
                    }
                }
                else -> {
                    d.deleteWord()
                    if (raw.isNotEmpty()) {
                        raw = ""
                        oracleDisplay = ""
                    } else {
                        var end = committed.length
                        while (end > 0 &&
                            committed[end - 1] == ' '
                        ) {
                            end--
                        }
                        while (end > 0 &&
                            committed[end - 1] != ' '
                        ) {
                            end--
                        }
                        committed = committed.substring(0, end)
                    }
                }
            }
            if (settleEach) d.deliverAllEchoesSettledNoWait()
        }
        d.deliverAllEchoesSettledNoWait()
        checkEq(
            "r8 fuzz#$caseIndex mode=${mode.name} delay=$delay " +
                "settleEach=$settleEach",
            d.editor.toString(), expected(),
        )
    }
}

fun main() {
    settledCases()
    paragraphCases()
    boundaryCases()
    selectionDeleteCases()
    duplicateEchoCases()
    autocompleteFallbackCases()
    residualCases()
    typeNullCases()
    staleCompositeCases()
    unknownBaseSendCases()
    sendTransformCases()
    settledClearTapCases()
    queuedClearEchoCases()
    settledTapNoOpDropCases()
    freshResidueAndSettledTapW0Cases()
    ambiguousResidueCases()
    fuzzTapSelectSendCases()
    staleIntermediateCases()
    round8CorruptionCases()
    strategyComparison()
    println(
        "DeterministicEditorV70Harness: $passed pass, $failed fail",
    )
    if (failed > 0) kotlin.system.exitProcess(1)
}
