import com.meowlish.stickerkeyboard.DeterministicEditor
import com.meowlish.stickerkeyboard.telex.TelexEngine

/**
 * Harness v7.0: tang editor xac dinh delete+commit.
 * Mo phong editor thuong, controlled-state (echo tre), TYPE_NULL
 * phim cung, gui tin xoa sach, cham giua doan, boi den, xoa lui
 * xuyen bien, cau dai sweep, duoi autocomplete, va so sanh
 * composing thuan / hybrid ha cap theo echo vs delete+commit
 * tren editor controlled go composing span (co che cook->coook).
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

/** Editor mo phong: van ban + vung chon, ap dung ops nhu Android. */
private class SimEditor {
    val text = StringBuilder()
    var selStart = 0
    var selEnd = 0

    fun apply(ops: List<DeterministicEditor.Op>) {
        for (op in ops) {
            when (op) {
                is DeterministicEditor.Op.Append -> {
                    text.replace(selStart, selEnd, op.text)
                    selStart += op.text.length
                    selEnd = selStart
                }
                is DeterministicEditor.Op.Replace -> {
                    val from = maxOf(0, selStart - op.deleteCount)
                    text.delete(from, selStart)
                    selStart = from
                    selEnd = from + (selEnd - (from + op.deleteCount))
                        .coerceAtLeast(0)
                    // commitText thay vung chon con lai (duoi
                    // autocomplete) nhu BaseInputConnection.
                    val tailLen = selEnd - selStart
                    text.replace(selStart, selStart + tailLen, op.text)
                    selStart += op.text.length
                    selEnd = selStart
                }
                is DeterministicEditor.Op.DeleteBefore -> {
                    val from = maxOf(0, selStart - op.count)
                    text.delete(from, selStart)
                    selEnd -= selStart - from
                    selStart = from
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
 * DeterministicEditor), echo selection giao tre [echoDelay] phim.
 */
private class Driver(val echoDelay: Int = 0) {
    val editor = SimEditor()
    val det = DeterministicEditor()
    val raw = StringBuilder()
    var display = ""
    private val pendingEchoes = ArrayDeque<Pair<Int, Int>>()
    private var step = 0
    private val echoDue = mutableListOf<Triple<Int, Int, Int>>()

    init {
        det.onSelection(0, 0)
    }

    private fun queueEcho() {
        echoDue.add(Triple(step + echoDelay, editor.selStart, editor.selEnd))
    }

    fun deliverEchoes() {
        val due = echoDue.filter { it.first <= step }
        echoDue.removeAll(due)
        for ((_, s, e) in due) {
            val verdict = det.onSelection(s, e)
            if (verdict ==
                DeterministicEditor.SelectionVerdict.MISMATCH_RESET
            ) {
                raw.clear()
            }
        }
    }

    fun deliverAllEchoes() {
        step += 1000
        deliverEchoes()
    }

    private fun afterKey(sentOp: Boolean = true) {
        // Phim display khong doi khong gui op nao, editor
        // khong echo selection cho phim do.
        if (sentOp) queueEcho()
        step++
        deliverEchoes()
    }

    fun type(ch: Char) {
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
        editor.apply(ops)
        afterKey(ops.isNotEmpty())
    }

    fun typeWord(word: String) {
        for (ch in word) type(ch)
    }

    fun space() {
        if (det.hasManualSelection) {
            raw.clear()
            det.abandonToken()
        } else if (raw.isNotEmpty()) {
            editor.apply(
                det.finalizeTo(
                    TelexEngine.composeForCommit(raw.toString()),
                ),
            )
            raw.clear()
            display = ""
        }
        editor.apply(det.commitBoundary(" "))
        afterKey()
    }

    fun punct(p: String) {
        if (raw.isNotEmpty()) {
            editor.apply(
                det.finalizeTo(
                    TelexEngine.composeForCommit(raw.toString()),
                ),
            )
            raw.clear()
        }
        editor.apply(det.commitBoundary(p))
        afterKey()
    }

    fun backspace() {
        if (det.hasManualSelection ||
            (det.autocompleteTail && raw.isEmpty())
        ) {
            raw.clear()
            editor.apply(det.deleteSelection())
        } else if (raw.isNotEmpty()) {
            // Service backspaceTelexBuffer xoa dung 1 ky tu
            // hien thi, raw ve tien to hien thi khoa literal.
            val target = display.dropLast(1)
            raw.clear()
            raw.append(target)
            display = target
            editor.apply(det.syncTo(target))
        } else if (editor.selStart > 0) {
            editor.apply(det.deleteBefore(1))
        }
        afterKey()
    }

    /** Cham con tro: echo giao ngay (user da doi ngon tay). */
    fun tap(pos: Int) {
        editor.setSelection(pos, pos)
        val verdict = det.onSelection(pos, pos)
        if (verdict ==
            DeterministicEditor.SelectionVerdict.MISMATCH_RESET
        ) {
            raw.clear()
        }
        step++
    }

    fun select(start: Int, end: Int) {
        editor.setSelection(start, end)
        val verdict = det.onSelection(start, end)
        if (verdict ==
            DeterministicEditor.SelectionVerdict.MISMATCH_RESET
        ) {
            raw.clear()
        }
        step++
    }

    /** App gui tin + xoa sach o, echo (0,0) giao ngay. */
    fun sendAndClear() {
        if (raw.isNotEmpty()) {
            editor.apply(
                det.finalizeTo(
                    TelexEngine.composeForCommit(raw.toString()),
                ),
            )
            raw.clear()
        }
        editor.clear()
        det.noteEnterKey()
        val verdict = det.onSelection(0, 0)
        if (verdict ==
            DeterministicEditor.SelectionVerdict.MISMATCH_RESET
        ) {
            raw.clear()
        }
        step++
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
    // cook tung phim o moi lop echo.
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
    d2.editor.clear()
    val verdict = d2.det.onSelection(0, 0)
    check(
        "external clear mismatch",
        verdict ==
            DeterministicEditor.SelectionVerdict.MISMATCH_RESET,
    )
    d2.raw.clear()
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
    d7.editor.text.append(" việt")
    d7.editor.setSelection(5, 10)
    val v7 = d7.det.onSelection(5, 10)
    check(
        "autocomplete tail verdict",
        v7 == DeterministicEditor.SelectionVerdict.AUTOCOMPLETE_TAIL,
    )
    d7.space()
    checkEq("autocomplete space", d7.editor.toString(), "tiếng ")

    val d8 = Driver()
    d8.typeWord("tieengs")
    d8.editor.text.append(" việt")
    d8.editor.setSelection(5, 10)
    d8.det.onSelection(5, 10)
    d8.backspace()
    checkEq(
        "autocomplete backspace", d8.editor.toString(), "tiến",
    )

    // Nap lai chu da chot them dau (gi + f = gi huyen).
    val d9 = Driver()
    d9.typeWord("gi")
    d9.space()
    d9.backspace()
    val rawAfter = TelexEngine.readoptBuffer("gi", 'f')
    check("readopt buffer", rawAfter != null)
    if (rawAfter != null) {
        d9.editor.apply(
            listOf(DeterministicEditor.Op.DeleteBefore(2)),
        )
        d9.det.noteReadopted(2)
        d9.raw.clear()
        d9.raw.append(rawAfter)
        d9.editor.apply(
            d9.det.syncTo(TelexEngine.compose(rawAfter)),
        )
        checkEq("readopt display", d9.editor.toString(), "gì")
    }
}

private fun typeNullCases() {
    // TYPE_NULL: phim cung thang, khong Telex, DEL xoa 1 ky tu.
    val editor = SimEditor()
    fun keyText(s: String) {
        editor.apply(
            listOf(DeterministicEditor.Op.Append(s)),
        )
    }
    for (ch in "tieengs") keyText(ch.toString())
    checkEq("type_null literal", editor.toString(), "tieengs")
    editor.apply(listOf(DeterministicEditor.Op.DeleteBefore(1)))
    checkEq("type_null del", editor.toString(), "tieeng")
    for (ch in " cook") keyText(ch.toString())
    checkEq("type_null cook", editor.toString(), "tieeng cook")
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

fun main() {
    settledCases()
    paragraphCases()
    boundaryCases()
    typeNullCases()
    strategyComparison()
    println(
        "DeterministicEditorV70Harness: $passed pass, $failed fail",
    )
    if (failed > 0) kotlin.system.exitProcess(1)
}
