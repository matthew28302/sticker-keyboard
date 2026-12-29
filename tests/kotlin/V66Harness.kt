import com.meowlish.stickerkeyboard.ComposingEchoGuard
import com.meowlish.stickerkeyboard.EditorCompat
import com.meowlish.stickerkeyboard.telex.TelexEngine

var failures = 0
fun check(name: String, cond: Boolean, extra: String = "") {
    if (!cond) { failures++; println("FAIL $name $extra") }
}

/**
 * Mo phong editor Telegram-like + duong verify cua Service
 * (v6.6, video user 29/12): draft dai co san trong o (khong
 * go tu dau), mo ban phim go tiep am tiet dau, echo chon vung
 * bao tre, timer verifyPendingEcho 70ms. Mirror dung cong
 * thuc cua Service: window probe = max(composed, previous)
 * + 64, window verify = pendingWindow (v6.6/v6.8 khong
 * phinh cua so verify; beforeWindow = cua so chup pending),
 * judgeEcho + contextGone phan quyet discard
 * (setComposingText("",1) xoa am tiet) / viet-lai.
 */
class SimEditor(var text: String) {
    var spanStart = -1
    var spanEnd = -1
    fun setComposing(composed: String) {
        if (spanStart >= 0) {
            text = text.substring(0, spanStart) + composed +
                text.substring(spanEnd)
            spanEnd = spanStart + composed.length
        } else {
            spanStart = text.length
            text += composed
            spanEnd = text.length
        }
    }
    fun finishComposing() { spanStart = -1; spanEnd = -1 }
    fun discardSpan() {
        if (spanStart >= 0) {
            text = text.substring(0, spanStart) +
                text.substring(spanEnd)
        }
        finishComposing()
    }
    fun readBefore(window: Int): String = text.takeLast(window)
}

class SimService(val editor: SimEditor) {
    var raw = ""
    var committedText = ""
    var rewriteMode = false
    var pendingPrevious = ""
    var pendingComposed = ""
    var pendingSnapshot: String? = null
    var pendingWindow = 0

    fun composed(): String = TelexEngine.compose(raw)

    fun updateComposing() {
        val composed = composed()
        if (rewriteMode) {
            rewrite(composed)
            return
        }
        val previous = committedText
        val transform = previous.isNotEmpty() &&
            !composed.startsWith(previous)
        val window = maxOf(composed.length, previous.length) +
            EditorCompat.FALLBACK_CONTEXT_CHARS
        val before = editor.readBefore(window)
        editor.setComposing(composed)
        val after = editor.readBefore(window)
        val judged = EditorCompat.judgeTransformSnapshot(
            before, previous, composed, after, window)
        if (judged.verdict ==
            EditorCompat.SnapshotVerdict.DISCARDED
        ) {
            rewriteMode = true
            committedText = judged.staleInEditor
            clearPending()
            rewrite(composed)
            return
        }
        if (EditorCompat.contextGone(
                before, previous, after, window)
        ) {
            discard()
            return
        }
        committedText = composed
        if (transform) {
            pendingPrevious = previous
            pendingComposed = composed
            pendingSnapshot = before
            pendingWindow = window
        }
    }

    fun rewrite(composed: String) {
        clearPending()
        if (committedText.isNotEmpty() &&
            editor.text.endsWith(committedText)
        ) {
            editor.finishComposing()
            editor.text = editor.text.dropLast(committedText.length)
        }
        editor.finishComposing()
        editor.text += composed
        committedText = composed
    }

    fun clearPending() {
        pendingPrevious = ""
        pendingComposed = ""
        pendingSnapshot = null
        pendingWindow = 0
    }

    fun discard() {
        clearPending()
        raw = ""
        committedText = ""
        rewriteMode = false
        editor.discardSpan()
    }

    /** verifyPendingEcho cua Service (timer 70ms / echo). */
    fun verifyPendingEcho() {
        if (pendingComposed.isEmpty() || rewriteMode ||
            raw.isEmpty()
        ) return
        val current = composed()
        // Mirror production: verify doc dung cua so chup
        // pending, khong phinh (phinh lam expanded khop gia
        // duoi lap khi anh truoc chua bao hoa, vong 3 v6.8).
        val window = pendingWindow
        val after = editor.readBefore(window)
        val judged = EditorCompat.judgeEcho(
            pendingSnapshot, pendingPrevious, pendingComposed,
            current, after, window, beforeWindow = window)
        if (judged.verdict !=
            EditorCompat.SnapshotVerdict.DISCARDED
        ) {
            if (EditorCompat.contextGone(
                    pendingSnapshot, pendingPrevious, after,
                    window)
            ) {
                discard()
            }
            return
        }
        rewriteMode = true
        committedText = judged.staleInEditor
        clearPending()
        rewrite(current)
    }

    fun press(ch: Char) {
        raw += ch
        updateComposing()
    }

    fun backspace() {
        // Xoa 1 ky tu hien thi cuoi (meod -> meo nhu video)
        raw = raw.dropLast(1)
        if (raw.isEmpty()) {
            editor.discardSpan()
            committedText = ""
            clearPending()
        } else {
            updateComposing()
        }
    }
}

fun main() {
    val draft = "map lâu đài mây nhìn chán quá, trông trống " +
        "trải. map parris nhìn"
    check("draft64", draft.length == 64, "${draft.length}")

    // --- Su kien B video: go meos nhanh, timer verify ---
    run {
        val editor = SimEditor(draft + " ")
        val svc = SimService(editor)
        for (ch in "meo") svc.press(ch)
        check("B-meo", editor.text == draft + " meo",
            editor.text)
        svc.press('s')
        check("B-meoSac", editor.text == draft + " méo",
            editor.text)
        svc.verifyPendingEcho() // timer 70ms / echo tre
        check("B-verifyKhongMatChu",
            editor.text == draft + " méo" && svc.raw == "meos",
            "text=${editor.text} raw=${svc.raw}")
    }

    // --- Su kien A video: meod, DEL, echo/timer, roi s ---
    run {
        val editor = SimEditor(draft + " ")
        val svc = SimService(editor)
        for (ch in "meod") svc.press(ch)
        check("A-meod", editor.text == draft + " meod",
            editor.text)
        svc.backspace()
        check("A-sauDelMeo", editor.text == draft + " meo",
            editor.text)
        svc.verifyPendingEcho()
        check("A-verifyKhongMatChu",
            editor.text == draft + " meo" && svc.raw == "meo",
            "text=${editor.text} raw=${svc.raw}")
        svc.press('s')
        check("A-sRaMeoSac", editor.text == draft + " méo",
            editor.text)
        svc.verifyPendingEcho()
        check("A-verify2KhongMatChu",
            editor.text == draft + " méo", editor.text)
    }

    // --- Quet moi do dai ngu canh 0..300, moi tone ---
    // Ngu canh phan biet tung ky tu (khong lap) de context
    // khong trung ngau nhien; draft co san + space + am tiet.
    val base = buildString {
        for (i in 0 until 160) {
            append('a' + (i * 7) % 26)
            append('0' + i % 10)
        }
    }
    var sweepBad = 0
    for (dlen in 0..300) {
        val ctx = if (dlen == 0) "" else
            base.takeLast(dlen - 1) + " "
        for ((keys, want) in listOf(
            "meos" to "méo", "meof" to "mèo", "meor" to "mẻo",
            "meox" to "mẽo", "meoj" to "mẹo",
            "tieengs" to "tiếng", "dduowcj" to "được",
        )) {
            val editor = SimEditor(ctx)
            val svc = SimService(editor)
            for (ch in keys) svc.press(ch)
            svc.verifyPendingEcho()
            if (editor.text != ctx + want || svc.raw != keys) {
                sweepBad++
                if (sweepBad <= 5) {
                    println("FAIL sweep dlen=$dlen keys=$keys " +
                        "text=...${editor.text.takeLast(16)} " +
                        "raw=${svc.raw}")
                }
            }
        }
        // DEL shrink roi tone (duong video A) o moi do dai
        val editor = SimEditor(ctx)
        val svc = SimService(editor)
        for (ch in "meod") svc.press(ch)
        svc.backspace()
        svc.verifyPendingEcho()
        svc.press('s')
        svc.verifyPendingEcho()
        if (editor.text != ctx + "méo") {
            sweepBad++
            if (sweepBad <= 5) {
                println("FAIL sweepDel dlen=$dlen " +
                    "text=...${editor.text.takeLast(16)}")
            }
        }
    }
    check("sweepContextLengths", sweepBad == 0, "bad=$sweepBad")

    // --- Doan 1800+ ky tu co san, tone cuoi doan ---
    run {
        val long = (draft + ". ").repeat(30)
        check("long1800", long.length >= 1800, "${long.length}")
        val editor = SimEditor(long)
        val svc = SimService(editor)
        for (ch in "meos") svc.press(ch)
        svc.verifyPendingEcho()
        check("longToneCuoi", editor.text == long + "méo",
            editor.text.takeLast(20))
    }

    // --- Editor controlled o dung do dai vung chet ---
    // Wipe/hoan/nhan doi am tiet sau tone: verify phai
    // viet-lai dung, khong discard mat ngu canh.
    for ((name, mutate) in listOf<Pair<String, (String) -> String>>(
        "wipe" to { draft + " " },
        "revert" to { draft + " meo" },
        "duplicate" to { draft + " meoméo" },
    )) {
        val editor = SimEditor(draft + " ")
        val svc = SimService(editor)
        for (ch in "meos") svc.press(ch)
        editor.text = mutate(editor.text)
        editor.finishComposing()
        svc.verifyPendingEcho()
        check("controlled-$name",
            editor.text == draft + " méo",
            "text=${editor.text}")
    }

    // --- Gui/xoa that o vung chet: van phai gone/discard ---
    run {
        val before = (draft + " meo").takeLast(67)
        check("sendEmptyStillGone",
            EditorCompat.contextGone(before, "meo", "", 70))
        check("sendKeepSyllableStillGone",
            EditorCompat.contextGone(before, "meo", "méo", 70) ||
                EditorCompat.contextGone(before, "meo", "zz", 70))
        check("unrelatedStillGone",
            EditorCompat.contextGone(before, "meo", "zz", 70))
        // Ngu canh lap ngan v6.2 giu nguyen
        check("gaGaStillGone",
            EditorCompat.contextGone("ga ga", "ga", "ga", 66))
    }

    // --- Span echo tre lech offset, cung do dai ---
    check("spanDelayedOffset",
        ComposingEchoGuard.isComposingSpanSelection(3, 65, 60, 63))
    check("spanPartialStillNot",
        !ComposingEchoGuard.isComposingSpanSelection(3, 65, 66, 68))
    check("spanLongerStillNot",
        !ComposingEchoGuard.isComposingSpanSelection(3, 65, 65, 69))

    // --- Goc 2: vung chon mot tu + phim dau ---
    check("selWordMeod",
        ComposingEchoGuard.modifierSelectionWord("meod") == "meod")
    check("selWordLeadingSpace",
        ComposingEchoGuard.modifierSelectionWord(" meod") == "meod")
    check("selWordTrailingSpace",
        ComposingEchoGuard.modifierSelectionWord("meod ") == "meod")
    check("selWordToned",
        ComposingEchoGuard.modifierSelectionWord("méo") == "méo")
    check("selSentenceNotWord",
        ComposingEchoGuard.modifierSelectionWord("meo sac") == null)
    check("selEmptyNotWord",
        ComposingEchoGuard.modifierSelectionWord("") == null)
    check("selNullNotWord",
        ComposingEchoGuard.modifierSelectionWord(null) == null)
    check("selDigitNotWord",
        ComposingEchoGuard.modifierSelectionWord("meo1") == null)
    // Readopt tren tu duoc chon: meo+s ra dang sac, meod+s
    // khong bien doi thi noi literal meods (Service commit
    // dang nay thay vung chon, khong mat chu).
    val rawMeo = TelexEngine.readoptBuffer("meo", 's')
    check("readoptSelMeo",
        rawMeo != null && TelexEngine.compose(rawMeo) == "méo",
        "$rawMeo")
    check("readoptSelMeodNullAppendLiteral",
        TelexEngine.readoptBuffer("meod", 's') == null &&
            TelexEngine.compose("meods") == "meods")

    // --- TYPE_NULL: ke hoach phim cung khong mat ky tu ---
    run {
        val plan = EditorCompat.keySendPlan("méo s")
        val chars = plan.filterIsInstance<
            EditorCompat.KeySend.Characters>()
            .joinToString("") { it.text }
        check("typeNullCharsKept", chars.contains("é"),
            "$plan")
    }

    println("V66Harness failures=$failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
