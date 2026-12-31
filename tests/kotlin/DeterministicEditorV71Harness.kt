import com.meowlish.stickerkeyboard.DeterministicEditor
import com.meowlish.stickerkeyboard.telex.TelexEngine

/**
 * Harness v7.1: FIFO khong giu phim, rewrite duoi khac nhau,
 * replaceText API34, khong fallback false, hau kiem repair,
 * Enter/send/restart khong hoi chu.
 *
 * Sim mirror executeDetOps cua Service: TYPE_NULL/key-only
 * phim cung tu dau; editor thuong commit/delete/replaceText,
 * false KHONG gui lai phim cung; delete+commit fallback hau
 * kiem doc lai + repair 1 lan theo classifyReplaceReadback.
 * Echo giao theo nhieu kieu: ngay tung buoc, gop batch, bo
 * no-op, tre N phim, tung ky tu commit, stale sau gui.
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

private enum class EchoStyle {
    PER_STEP, COALESCED, DROP_NOOP, DELAYED, PER_CHAR, NONE,
}

private data class Mode(
    val name: String,
    val api34: Boolean = true,
    val keyOnly: Boolean = false,
    val swallowDelete: Boolean = false,
    val swallowReplaceCommit: Boolean = false,
    val falseAfterDelete: Boolean = false,
    val falseAfterCommit: Boolean = false,
    val falseNotDoCommit: Boolean = false,
    val echo: EchoStyle = EchoStyle.PER_STEP,
    val echoDelayKeys: Int = 0,
)

private class Sim(val mode: Mode) {
    val det = DeterministicEditor()
    val text = StringBuilder()
    var selStart = 0
    var selEnd = 0
    var raw = StringBuilder()
    val echoQueue = ArrayDeque<IntArray>() // oldS,oldE,newS,newE
    var mismatchDuringTyping = 0
    var hardKeyFallbacks = 0

    init {
        det.seedInitialSelection(0, 0)
    }

    private fun recordEcho(
        oldS: Int, oldE: Int, steps: List<Pair<Int, Int>>,
    ) {
        if (steps.isEmpty()) return
        when (mode.echo) {
            EchoStyle.NONE -> Unit
            EchoStyle.COALESCED, EchoStyle.DELAYED -> {
                val last = steps.last()
                if (mode.echo == EchoStyle.COALESCED &&
                    oldS == last.first && oldE == last.second
                ) {
                    // gop no-op van bao trung lap
                }
                echoQueue.addLast(
                    intArrayOf(oldS, oldE, last.first, last.second),
                )
            }
            EchoStyle.DROP_NOOP -> {
                val last = steps.last()
                if (oldS != last.first || oldE != last.second) {
                    echoQueue.addLast(
                        intArrayOf(oldS, oldE, last.first, last.second),
                    )
                }
            }
            EchoStyle.PER_STEP, EchoStyle.PER_CHAR -> {
                var ps = oldS
                var pe = oldE
                for ((ns, ne) in steps) {
                    echoQueue.addLast(intArrayOf(ps, pe, ns, ne))
                    ps = ns; pe = ne
                }
            }
        }
    }

    fun deliverEchoes(max: Int = Int.MAX_VALUE) {
        var n = 0
        while (echoQueue.isNotEmpty() && n < max) {
            val e = echoQueue.removeFirst()
            val v = det.onSelection(e[0], e[1], e[2], e[3])
            if (v == DeterministicEditor.SelectionVerdict
                    .MISMATCH_RESET
            ) {
                mismatchDuringTyping++
                raw.clear()
            }
            n++
        }
    }

    /** Thuc thi ops mirror Service, tra text sau op. */
    fun execute(ops: List<DeterministicEditor.Op>) {
        for (op in ops) {
            val oldS = selStart
            val oldE = selEnd
            val steps = mutableListOf<Pair<Int, Int>>()
            var deletePresses = 0
            val typed = mutableListOf<Int>()
            fun delKey() {
                deletePresses++
                if (selEnd > selStart) {
                    text.delete(selStart, selEnd); selEnd = selStart
                } else if (selStart > 0) {
                    text.delete(selStart - 1, selStart)
                    selStart--; selEnd = selStart
                }
                steps.add(selStart to selEnd)
            }
            fun typeKeys(t: String) {
                for (ch in t) {
                    typed.add(1)
                    text.replace(selStart, selEnd, ch.toString())
                    selStart++; selEnd = selStart
                    steps.add(selStart to selEnd)
                }
            }
            fun commitNormal(
                t: String,
                swallow: Boolean = false,
            ): Boolean {
                if (swallow && t.isNotEmpty()) {
                    return true // nuot, tra true
                }
                if (mode.falseNotDoCommit && t.isNotEmpty()) {
                    return false // khong lam, tra false
                }
                if (mode.echo == EchoStyle.PER_CHAR &&
                    t.length > 1
                ) {
                    for (ch in t) {
                        text.replace(
                            selStart, selEnd, ch.toString(),
                        )
                        selStart++; selEnd = selStart
                        steps.add(selStart to selEnd)
                    }
                } else {
                    text.replace(selStart, selEnd, t)
                    selStart += t.length; selEnd = selStart
                    steps.add(selStart to selEnd)
                }
                return !mode.falseAfterCommit
            }
            fun deleteNormal(count: Int): Boolean {
                if (mode.swallowDelete) return true
                val from = maxOf(0, selStart - count)
                text.delete(from, selStart)
                selEnd -= (selStart - from)
                selStart = from
                steps.add(selStart to selEnd)
                return !mode.falseAfterDelete
            }
            when (op) {
                is DeterministicEditor.Op.Append -> {
                    if (mode.keyOnly) {
                        if (op.text.isEmpty() &&
                            op.selectionLength > 0
                        ) delKey() else typeKeys(op.text)
                    } else if (op.text.isNotEmpty() ||
                        op.selectionLength > 0
                    ) {
                        commitNormal(op.text)
                    }
                }
                is DeterministicEditor.Op.Replace -> {
                    if (mode.keyOnly) {
                        repeat(
                            op.deleteCount +
                                if (op.selectionLength > 0) 1 else 0,
                        ) { delKey() }
                        typeKeys(op.text)
                    } else if (mode.api34 &&
                        op.replaceStart >= 0
                    ) {
                        // Default replaceText: setSelection vung
                        // thay the truoc, commit sau (echo tach
                        // buoc o che do PER_STEP).
                        if (mode.echo == EchoStyle.PER_STEP) {
                            steps.add(
                                op.replaceStart to op.replaceEnd,
                            )
                        }
                        text.replace(
                            op.replaceStart, op.replaceEnd, op.text,
                        )
                        selStart = op.replaceStart + op.text.length
                        selEnd = selStart
                        steps.add(selStart to selEnd)
                    } else {
                        deleteNormal(op.deleteCount)
                        if (op.text.isNotEmpty() ||
                            op.selectionLength > 0
                        ) {
                            commitNormal(
                                op.text,
                                mode.swallowReplaceCommit,
                            )
                        }
                        recordEcho(oldS, oldE, steps)
                        verifyRepair(op)
                        continue
                    }
                }
                is DeterministicEditor.Op.DeleteBefore -> {
                    if (mode.keyOnly) {
                        repeat(
                            op.count +
                                if (op.selectionLength > 0) 1 else 0,
                        ) { delKey() }
                    } else {
                        deleteNormal(op.count)
                    }
                }
                is DeterministicEditor.Op.DeleteSelection -> {
                    if (mode.keyOnly) delKey()
                    else commitNormal("")
                }
            }
            recordEcho(oldS, oldE, steps)
            if (mode.keyOnly) {
                det.expandLastEchoKeyEventSequence(
                    deletePresses, typed, 0,
                )
            }
        }
    }

    private fun verifyRepair(op: DeterministicEditor.Op.Replace) {
        val window = maxOf(
            op.newDisplay.length,
            op.oldDisplay.length + op.text.length,
        ) + 2
        fun before(): String =
            text.substring(maxOf(0, selStart - window), selStart)
        fun classify(): DeterministicEditor.ReadbackVerdict =
            det.classifyReplaceReadback(
                before(), op,
                actualCursor = selStart,
                expectedCursorPos = det.expectedCursor,
            )
        when (classify()) {
            DeterministicEditor.ReadbackVerdict.OK,
            DeterministicEditor.ReadbackVerdict.PARTIAL,
            DeterministicEditor.ReadbackVerdict.UNKNOWN -> Unit
            DeterministicEditor.ReadbackVerdict
                .DELETE_SWALLOWED -> {
                val oldS = selStart; val oldE = selEnd
                val steps = mutableListOf<Pair<Int, Int>>()
                // repair: xoa duoi+phan thua, commit lai duoi
                val del = op.text.length + op.deleteCount
                val from = maxOf(0, selStart - del)
                text.delete(from, selStart)
                selEnd -= (selStart - from); selStart = from
                steps.add(selStart to selEnd)
                if (op.text.isNotEmpty() ||
                    op.selectionLength > 0
                ) {
                    text.replace(selStart, selEnd, op.text)
                    selStart += op.text.length; selEnd = selStart
                    steps.add(selStart to selEnd)
                }
                recordEcho(oldS, oldE, steps)
                val expectedCursor = det.expectedCursor
                val fromStart = if (expectedCursor >= 0) {
                    expectedCursor + op.deleteCount -
                        op.text.length
                } else -1
                if (fromStart >= 0) {
                    det.noteDeleteSwallowedRepair(
                        fromStart, op.text.length, op.deleteCount,
                    )
                }
                val v = classify()
                if (v == DeterministicEditor.ReadbackVerdict
                        .DELETE_SWALLOWED ||
                    v == DeterministicEditor.ReadbackVerdict
                        .COMMIT_SWALLOWED
                ) {
                    det.abandonToken(); raw.clear()
                }
            }
            DeterministicEditor.ReadbackVerdict.NOT_DONE -> {
                // v7.1 vong 3: fallback delete+commit 1 lan.
                val oldS = selStart; val oldE = selEnd
                val from = maxOf(0, selStart - op.deleteCount)
                text.delete(from, selStart)
                selEnd -= (selStart - from); selStart = from
                if (op.text.isNotEmpty() ||
                    op.selectionLength > 0
                ) {
                    text.replace(selStart, selEnd, op.text)
                    selStart += op.text.length; selEnd = selStart
                }
                recordEcho(
                    oldS, oldE, listOf(selStart to selEnd),
                )
            }
            DeterministicEditor.ReadbackVerdict
                .COMMIT_SWALLOWED -> {
                val oldS = selStart; val oldE = selEnd
                text.replace(selStart, selEnd, op.text)
                selStart += op.text.length; selEnd = selStart
                recordEcho(
                    oldS, oldE, listOf(selStart to selEnd),
                )
                if (classify() ==
                    DeterministicEditor.ReadbackVerdict
                        .COMMIT_SWALLOWED
                ) {
                    det.noteVerifiedDisplay(
                        op.newDisplay.dropLast(op.text.length),
                    )
                }
            }
        }
    }

    /** Go 1 phim raw, assert display tung phim neu co expected. */
    fun key(ch: Char) {
        raw.append(ch)
        val display = TelexEngine.compose(raw.toString())
        execute(det.syncTo(display))
        if (mode.echoDelayKeys == 0) deliverEchoes()
    }

    fun typeKeys(s: String) {
        for (ch in s) {
            key(ch)
            if (mode.echoDelayKeys > 0) {
                // echo tre: chi giao khi hang doi du dai
                while (echoQueue.size > mode.echoDelayKeys) {
                    deliverEchoes(1)
                }
            }
        }
        deliverEchoes()
    }

    fun space() {
        val word = TelexEngine.composeForCommit(raw.toString())
        execute(det.finalizeTo(word))
        raw.clear()
        execute(det.commitBoundary(" "))
        deliverEchoes()
    }

    fun typeSentence(s: String) {
        for (token in s.split(" ")) {
            if (token.isNotEmpty()) typeKeys(token)
            space()
        }
        // bo space cuoi de so sanh cau
        if (text.isNotEmpty() && text.last() == ' ') {
            text.delete(text.length - 1, text.length)
            selStart--; selEnd = selStart
        }
    }
}

private fun cookCase(mode: Mode) {
    val sim = Sim(mode)
    val expected = listOf("c", "co", "cô", "cook")
    for ((i, ch) in "cook".withIndex()) {
        sim.key(ch)
        checkEq(
            "cook tung phim ${mode.name} phim$i",
            sim.text.toString(), expected[i],
        )
    }
    sim.deliverEchoes()
    checkEq("cook cuoi ${mode.name}", sim.text.toString(), "cook")
    check(
        "cook khong reset token ${mode.name}",
        sim.mismatchDuringTyping == 0,
        "mismatch=${sim.mismatchDuringTyping}",
    )
    checkEq(
        "cook sentDisplay ${mode.name}", sim.det.sentDisplay, "cook",
    )
}

fun main() {
    // 1. Op shape: chi duoi khac nhau
    run {
        val det = DeterministicEditor()
        det.seedInitialSelection(0, 0)
        det.syncTo("c"); det.syncTo("co")
        val ops = det.syncTo("cô")
        val op = ops.single() as DeterministicEditor.Op.Replace
        check("co->co^ delete1", op.deleteCount == 1, "$op")
        checkEq("co->co^ commit o^", op.text, "ô")
        check(
            "co->co^ range 1..2",
            op.replaceStart == 1 && op.replaceEnd == 2, "$op",
        )
        val ops2 = det.syncTo("cook")
        val op2 = ops2.single() as DeterministicEditor.Op.Replace
        check("co^->cook delete1", op2.deleteCount == 1, "$op2")
        checkEq("co^->cook commit ook", op2.text, "ook")
        check(
            "co^->cook range 1..2",
            op2.replaceStart == 1 && op2.replaceEnd == 2, "$op2",
        )
    }

    // 2. Cook moi kieu editor/echo
    val modes = listOf(
        Mode("api34-per-step"),
        Mode("api34-coalesced", echo = EchoStyle.COALESCED),
        Mode("api34-drop-noop", echo = EchoStyle.DROP_NOOP),
        Mode("api34-delayed2", echo = EchoStyle.DELAYED,
            echoDelayKeys = 2),
        Mode("api34-per-char", echo = EchoStyle.PER_CHAR),
        Mode("api34-no-echo", echo = EchoStyle.NONE),
        Mode("fallback-per-step", api34 = false),
        Mode("fallback-coalesced", api34 = false,
            echo = EchoStyle.COALESCED),
        Mode("fallback-drop-noop", api34 = false,
            echo = EchoStyle.DROP_NOOP),
        Mode("fallback-delayed3", api34 = false,
            echo = EchoStyle.DELAYED, echoDelayKeys = 3),
        Mode("fallback-per-char", api34 = false,
            echo = EchoStyle.PER_CHAR),
        Mode("fallback-swallow-delete", api34 = false,
            swallowDelete = true),
        Mode("fallback-swallow-commit", api34 = false,
            swallowReplaceCommit = true),
        Mode("fallback-false-after-delete", api34 = false,
            falseAfterDelete = true),
        Mode("fallback-false-after-commit", api34 = false,
            falseAfterCommit = true),
        Mode("key-only", keyOnly = true),
        Mode("key-only-coalesced", keyOnly = true,
            echo = EchoStyle.COALESCED),
    )
    for (mode in modes) cookCase(mode)

    // false-not-doing commit: khong nhan doi, chu mat la residual
    // nhung khong sinh coook/côook cong don.
    run {
        val sim = Sim(
            Mode("false-not-do", api34 = false,
                falseNotDoCommit = true),
        )
        sim.typeKeys("cook")
        check(
            "false-not-do khong nhan doi",
            !sim.text.toString().contains("coook") &&
                !sim.text.toString().contains("côook"),
            sim.text.toString(),
        )
    }

    // 3. Doan Anh-Viet tron, tung editor class
    val sentences = listOf(
        "xin chaof cacs banj" to "xin chào các bạn",
        "hom nay trowif depj quas" to "hom nay trời dẹp quá",
        "office coffee server" to "office coffee server",
        "tooi ddang hocj tieengs vieetj" to
            "tôi đang học tiếng việt",
        "cook book look" to "cook book look",
    )
    for (mode in modes) {
        for ((rawSentence, expected) in sentences) {
            val sim = Sim(mode)
            sim.typeSentence(rawSentence)
            checkEq(
                "cau ${mode.name} <$rawSentence>",
                sim.text.toString(), expected,
            )
            check(
                "cau khong reset ${mode.name} <$rawSentence>",
                sim.mismatchDuringTyping == 0,
                "mismatch=${sim.mismatchDuringTyping}",
            )
        }
    }

    // 4. Enter ACTION: quen token truoc action, clear echo tre,
    // go tin moi truoc clear echo, stale onChange khong hoi chu.
    run {
        val sim = Sim(Mode("enter-action", api34 = false))
        sim.typeKeys("cook")
        val word = TelexEngine.composeForCommit("cook")
        sim.execute(sim.det.finalizeTo(word))
        sim.raw.clear()
        sim.det.noteEnterKey() // truoc performEditorAction
        checkEq(
            "enter quen token truoc action",
            sim.det.sentDisplay, "",
        )
        check(
            "enter awaiting clear", sim.det.awaitingSendClear,
        )
        // app gui + xoa sach, echo clear tre
        val oldCursor = sim.selStart
        sim.text.clear(); sim.selStart = 0; sim.selEnd = 0
        // go tin moi ngay truoc khi echo clear toi
        sim.typeKeys("aa")
        checkEq(
            "tin moi sau gui", sim.text.toString(), "â",
        )
        // echo clear cu den tre: stale, khong reset token moi
        val v = sim.det.onSelection(oldCursor, oldCursor, 0, 0)
        check(
            "clear tre khong reset token moi",
            v != DeterministicEditor.SelectionVerdict
                .MISMATCH_RESET &&
                sim.det.sentDisplay == "â",
            "verdict=$v display=${sim.det.sentDisplay}",
        )
        sim.key('n')
        checkEq(
            "go tiep tin moi khong hoi chu cu",
            sim.text.toString(), "ân",
        )
    }

    // Enter clear echo den truoc khi go tiep: con tro ve 0 that
    run {
        val sim = Sim(Mode("enter-clear-first"))
        sim.typeKeys("cook")
        sim.execute(sim.det.finalizeTo("cook"))
        sim.raw.clear()
        sim.det.noteEnterKey()
        val oldCursor = sim.selStart
        sim.text.clear(); sim.selStart = 0; sim.selEnd = 0
        val v = sim.det.onSelection(oldCursor, oldCursor, 0, 0)
        check(
            "clear sau gui la clear that",
            v == DeterministicEditor.SelectionVerdict.OWN_ECHO &&
                sim.det.expectedCursor == 0 &&
                !sim.det.awaitingSendClear,
            "verdict=$v cursor=${sim.det.expectedCursor}",
        )
        sim.typeKeys("hi")
        checkEq("go sau clear", sim.text.toString(), "hi")
    }

    // 5. App-button send clear: huy pending, token quen
    run {
        val sim = Sim(Mode("app-send"))
        sim.typeKeys("chaof")
        checkEq("app-send truoc", sim.text.toString(), "chào")
        val oldCursor = sim.selStart
        sim.text.clear(); sim.selStart = 0; sim.selEnd = 0
        val v = sim.det.onSelection(oldCursor, oldCursor, 0, 0)
        check(
            "app-send clear reset token",
            v == DeterministicEditor.SelectionVerdict
                .MISMATCH_RESET &&
                sim.det.sentDisplay.isEmpty() &&
                !sim.det.hasPendingEchoes,
            "verdict=$v",
        )
        sim.raw.clear()
        sim.typeKeys("ok")
        checkEq("app-send go moi", sim.text.toString(), "ok")
    }

    // 6. NEWLINE app-send: possible clear, clear ke tiep la gui
    run {
        val sim = Sim(Mode("newline-send"))
        sim.typeKeys("cook")
        sim.execute(sim.det.finalizeTo("cook"))
        sim.raw.clear()
        sim.execute(sim.det.commitBoundary("\n"))
        sim.det.notePossibleExternalClear()
        check(
            "newline possible clear",
            sim.det.possibleExternalClear &&
                sim.det.sentDisplay.isEmpty(),
        )
        val oldCursor = sim.selStart
        sim.text.clear(); sim.selStart = 0; sim.selEnd = 0
        val v = sim.det.onSelection(oldCursor, oldCursor, 0, 0)
        check(
            "newline clear la gui tin",
            v == DeterministicEditor.SelectionVerdict.OWN_ECHO &&
                sim.det.expectedCursor == 0,
            "verdict=$v",
        )
    }

    // NEWLINE thuong nhieu dong: go tiep khong mat chu
    run {
        val sim = Sim(Mode("newline-normal"))
        sim.typeKeys("cook")
        sim.execute(sim.det.finalizeTo("cook"))
        sim.raw.clear()
        sim.execute(sim.det.commitBoundary("\n"))
        sim.det.notePossibleExternalClear()
        sim.deliverEchoes()
        sim.typeKeys("book")
        checkEq(
            "newline thuong go tiep",
            sim.text.toString(), "cook\nbook",
        )
    }

    // 7. Telegram clear + restart: initialSel 0, token bo
    // (mo phong dieu kien Service syncComposingOnStartInput)
    run {
        val sim = Sim(Mode("telegram-restart"))
        sim.typeKeys("chaof")
        val restartCleared = sim.det.expectedCursor > 0
        check("telegram restart dieu kien clear", restartCleared)
        if (restartCleared) {
            sim.det.abandonToken(); sim.raw.clear()
        }
        sim.text.clear(); sim.selStart = 0; sim.selEnd = 0
        sim.det.resetForFieldChange()
        sim.det.seedInitialSelection(0, 0)
        sim.typeKeys("hi")
        checkEq(
            "telegram restart khong hoi chu",
            sim.text.toString(), "hi",
        )
    }

    // 8. RN controlled lag: echo tre + onChange stale rewrite
    // ve state cu roi echo selection cu den sau phim moi.
    run {
        val sim = Sim(
            Mode("rn-lag", api34 = false,
                echo = EchoStyle.DELAYED, echoDelayKeys = 3),
        )
        // go nhanh khong giao echo giua chung
        for (ch in "cook") sim.key(ch)
        checkEq(
            "rn lag text truoc echo", sim.text.toString(), "cook",
        )
        sim.deliverEchoes()
        check(
            "rn lag echo tre khong reset",
            sim.mismatchDuringTyping == 0 &&
                sim.det.sentDisplay == "cook",
            "mismatch=${sim.mismatchDuringTyping}",
        )
    }

    // 9. Tap lech ro: reset token, khong sua text
    run {
        val sim = Sim(Mode("tap"))
        sim.typeSentence("xin chaof")
        val before = sim.text.toString()
        // Con tro thuc te truoc tap gom space cuoi cau
        // (typeSentence chi cat space o text mo phong).
        val v = sim.det.onSelection(
            sim.det.expectedCursor, sim.det.expectedCursor,
            0, 0,
        )
        check(
            "tap ve 0 lech ro reset",
            v == DeterministicEditor.SelectionVerdict
                .MISMATCH_RESET,
            "verdict=$v",
        )
        checkEq("tap khong sua text", sim.text.toString(), before)
    }

    // 10. Corpus basic rut gon: moi am tiet mau, tung phim
    val corpus = mapOf(
        "tieengs" to "tiếng", "vieetj" to "việt",
        "dduowcj" to "được", "nguwowif" to "người",
        "chuyeenr" to "chuyển", "hoawjc" to "hoặc",
        "pheej" to "phệ", "dajaaaaa" to "dạaaaaa",
        "office" to "office", "coffee" to "coffee",
        "dessign" to "design", "lux" to "lũ",
    )
    for (mode in modes) {
        for ((rawWord, expected) in corpus) {
            val sim = Sim(mode)
            sim.typeKeys(rawWord)
            // display truoc chot co the khac dang chot (office)
            val word = TelexEngine.composeForCommit(rawWord)
            sim.execute(sim.det.finalizeTo(word))
            sim.deliverEchoes()
            checkEq(
                "corpus ${mode.name} $rawWord",
                sim.text.toString(), expected,
            )
        }
    }

    // 11. Duoi autocomplete boi den sau display
    for (mode in modes) {
        val sim = Sim(mode)
        sim.typeKeys("cook")
        sim.text.append("ing")
        sim.selStart = 4; sim.selEnd = 7
        val v = sim.det.onSelection(4, 4, 4, 7)
        check(
            "autocomplete tail ${mode.name}",
            v == DeterministicEditor.SelectionVerdict
                .AUTOCOMPLETE_TAIL &&
                sim.det.sentDisplay == "cook",
            "verdict=$v",
        )
        sim.space()
        checkEq(
            "autocomplete space thay duoi ${mode.name}",
            sim.text.toString(), "cook ",
        )
    }

    println("v71 harness: $passed pass, $failed fail")
    if (failed > 0) kotlin.system.exitProcess(1)
}
