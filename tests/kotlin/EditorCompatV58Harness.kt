// Harness v5.8: EditorFieldPolicy.keyEventsOnly + EditorCompat
// (keyStrokeFor, ComposingProbe) tren JVM, khong android.jar.
import com.meowlish.stickerkeyboard.EditorCompat
import com.meowlish.stickerkeyboard.EditorFieldPolicy

var failures = 0
fun check(name: String, cond: Boolean) {
    if (!cond) { failures++; println("FAIL $name") }
}

fun main() {
    // TYPE_NULL (class 0) la editor chi nhan phim cung.
    val raw = EditorFieldPolicy.classify(0, null)
    check("type-null keyEventsOnly", raw.keyEventsOnly)
    check("type-null no telex", !raw.telexAllowed)
    // So/dien thoai/email/mat khau van commitText, khong key-event.
    check("number not keyOnly",
        !EditorFieldPolicy.classify(2, null).keyEventsOnly)
    check("phone not keyOnly",
        !EditorFieldPolicy.classify(3, null).keyEventsOnly)
    check("email not keyOnly",
        !EditorFieldPolicy.classify(0x21, null).keyEventsOnly)
    check("password not keyOnly",
        !EditorFieldPolicy.classify(0x81, null).keyEventsOnly)
    // O tim kiem kieu Shopee: text + FILTER(0xb0)/NO_SUGGESTIONS
    // van compose Telex, khong key-event.
    val filter = EditorFieldPolicy.classify(
        1 or 0xb0 or 0x80000, "Tim kiem san pham")
    check("filter telex", filter.telexAllowed && !filter.keyEventsOnly)
    check("filter no sugg", !filter.suggestionsAllowed)
    // WebView WEB_EDIT_TEXT (0xa0) + NO_SUGGESTIONS: composing bat.
    val web = EditorFieldPolicy.classify(1 or 0xa0 or 0x80000, null)
    check("web-edit telex", web.telexAllowed && !web.keyEventsOnly)
    // URI thanh dia chi: telex bat, structured.
    val uri = EditorFieldPolicy.classify(0x11, "Search or enter address")
    check("uri telex structured", uri.telexAllowed && uri.structured)

    // keyStrokeFor: chu/so/space/enter/dau cau, hoa co Shift.
    check("a", EditorCompat.keyStrokeFor('a')?.keyCode == 29)
    check("z", EditorCompat.keyStrokeFor('z')?.keyCode == 54)
    val capA = EditorCompat.keyStrokeFor('A')
    check("A shift", capA?.keyCode == 29 && capA.metaState != 0)
    check("0", EditorCompat.keyStrokeFor('0')?.keyCode == 7)
    check("9", EditorCompat.keyStrokeFor('9')?.keyCode == 16)
    check("space", EditorCompat.keyStrokeFor(' ')?.keyCode == 62)
    check("enter", EditorCompat.keyStrokeFor('\n')?.keyCode == 66)
    check("dot", EditorCompat.keyStrokeFor('.')?.keyCode == 56)
    check("at", EditorCompat.keyStrokeFor('@')?.keyCode == 77)
    check("vn null", EditorCompat.keyStrokeFor('ế') == null)
    check("emoji null", EditorCompat.keyStrokeFor('\uD83D') == null)

    // Probe: editor thuong ton trong composing, chi do 2 moc.
    run {
        val probe = EditorCompat.ComposingProbe()
        check("probe first", probe.shouldProbe("", "t"))
        check("honored append", probe.judge("", "t", "t") ==
            EditorCompat.ComposingProbe.Verdict.HONORED)
        // v6.8 F3: chua chung minh transform trong phien
        // thi append van do moi phim (append-only shop/
        // drama khong co bien doi de kich hoat pending).
        check("probe append unproven",
            probe.shouldProbe("t", "ti"))
        check("probe transform", probe.shouldProbe("tieng", "tiếng"))
        check("honored transform",
            probe.judge("tieng", "tiếng", "tiếng") ==
                EditorCompat.ComposingProbe.Verdict.HONORED)
        check("no probe after both",
            !probe.shouldProbe("tiếng", "tiếngg"))
        check("not discarded", !probe.discarded)
    }
    // Probe: editor nuot composing ngay phim dau (controlled).
    run {
        val probe = EditorCompat.ComposingProbe()
        check("discarded first", probe.judge("", "t", " ") ==
            EditorCompat.ComposingProbe.Verdict.DISCARDED)
        check("discarded flag", probe.discarded)
        check("no probe after discard", !probe.shouldProbe("t", "ti"))
    }
    // Probe: nuot o phim bien doi (giu chu cu, xoa span).
    run {
        val probe = EditorCompat.ComposingProbe()
        probe.judge("", "t", "t")
        check("discarded transform",
            probe.judge("tiêng", "tiếng", "tiêng") ==
                EditorCompat.ComposingProbe.Verdict.DISCARDED)
    }
    // Probe: khong doc duoc (null, WebView) -> UNKNOWN, do lai
    // toi da MAX_CONSECUTIVE_UNKNOWN lan lien tiep roi thoi,
    // khong ket luan nuot.
    run {
        val probe = EditorCompat.ComposingProbe()
        var verdicts = 0
        while (probe.shouldProbe("", "t")) {
            check("unknown null", probe.judge("", "t", null) ==
                EditorCompat.ComposingProbe.Verdict.UNKNOWN)
            verdicts++
        }
        check("probe cap", verdicts ==
            EditorCompat.ComposingProbe.MAX_CONSECUTIVE_UNKNOWN)
        check("unknown not discarded", !probe.discarded)
    }
    // Probe vong 2: ton trong 2 am tiet dau, am tiet 3 nuot
    // muon (debounce) -> do lai dau am tiet phat hien.
    run {
        val probe = EditorCompat.ComposingProbe()
        // Am tiet 1: append + transform ton trong.
        check("s1 probe append", probe.shouldProbe("", "t"))
        probe.judge("", "t", "t")
        check("s1 probe transform", probe.shouldProbe("tieng", "tiếng"))
        probe.judge("tieng", "tiếng", "tiếng")
        // Am tiet 2: do lai tu dau du am tiet 1 da ton trong.
        check("s2 reprobe append", probe.shouldProbe("", "v"))
        probe.judge("", "v", "tiếng v")
        check("s2 reprobe transform", probe.shouldProbe("viet", "việt"))
        probe.judge("viet", "việt", "tiếng việt")
        // Am tiet 3: editor bat dau nuot, phat hien ngay phim dau.
        check("s3 reprobe append", probe.shouldProbe("", "t"))
        check("s3 late discarded", probe.judge("", "t", "tiếng việt ") ==
            EditorCompat.ComposingProbe.Verdict.DISCARDED)
        check("s3 discarded flag", probe.discarded)
    }
    // Probe vong 2: token dai khong bien am tiet, do dinh ky
    // sau RECHECK_EVERY_UPDATES lan cap nhat ke tu lan ton trong.
    run {
        val probe = EditorCompat.ComposingProbe()
        probe.shouldProbe("", "a")
        probe.judge("", "a", "a")
        // v6.8: chung minh ca transform thi moi giam do
        // dinh ky trong token dai.
        probe.shouldProbe("a", "á")
        probe.judge("a", "á", "á")
        var prev = "á"
        var probedAt = -1
        for (i in 2..30) {
            val composed = "á" + "a".repeat(i - 1)
            if (probe.shouldProbe(prev, composed)) {
                probedAt = i
                break
            }
            prev = composed
        }
        check("periodic recheck", probedAt ==
            EditorCompat.ComposingProbe.RECHECK_EVERY_UPDATES + 1)
    }
    // Probe vong 2: null xen ke doc duoc khong khoa vinh vien:
    // phan quyet ton trong dat lai bo dem null lien tiep.
    run {
        val probe = EditorCompat.ComposingProbe()
        repeat(EditorCompat.ComposingProbe.MAX_CONSECUTIVE_UNKNOWN - 1) {
            probe.shouldProbe("", "t")
            probe.judge("", "t", null)
        }
        probe.shouldProbe("", "t")
        check("honored after unknowns", probe.judge("", "t", "t") ==
            EditorCompat.ComposingProbe.Verdict.HONORED)
        check("probe again next syllable", probe.shouldProbe("", "v"))
    }
    // Probe: editor tu hoa dau cau van HONORED.
    run {
        val probe = EditorCompat.ComposingProbe()
        check("autocap honored", probe.judge("", "t", "T") ==
            EditorCompat.ComposingProbe.Verdict.HONORED)
    }
    // Reset theo phien o.
    run {
        val probe = EditorCompat.ComposingProbe()
        probe.judge("", "t", "")
        probe.reset()
        check("reset probes again", probe.shouldProbe("", "t"))
        check("reset not discarded", !probe.discarded)
    }
    // Fallback verdict vong 2: chi gui phim khi chung minh
    // van ban khong doi; da doi/null thi khong gui.
    run {
        val send = EditorCompat.FallbackVerdict.SEND_FALLBACK
        val applied = EditorCompat.FallbackVerdict.ALREADY_APPLIED
        val unknown = EditorCompat.FallbackVerdict.UNKNOWN
        // commit false-nhung-da-ap-dung, ke ca lap ky tu.
        check("commit applied", EditorCompat.commitFallbackVerdict(
            "a", "x", "xa") == applied)
        check("commit applied repeat", EditorCompat.commitFallbackVerdict(
            "a", "a", "aa") == applied)
        check("commit rejected", EditorCompat.commitFallbackVerdict(
            "a", "a", "a") == send)
        check("commit null after", EditorCompat.commitFallbackVerdict(
            "a", "x", null) == unknown)
        check("commit null before applied suffix",
            EditorCompat.commitFallbackVerdict("a", null, "xa") == applied)
        check("commit null before unknown",
            EditorCompat.commitFallbackVerdict("a", null, "x") == unknown)
        check("commit cursor before inserted",
            EditorCompat.commitFallbackVerdict("a", "x", "x", "abc") ==
                applied)
        // delete false-nhung-da-xoa, ke ca "aa" xoa 1.
        check("delete applied", EditorCompat.deleteFallbackVerdict(
            1, "abc", "ab") == applied)
        check("delete applied repeat", EditorCompat.deleteFallbackVerdict(
            1, "aa", "a") == applied)
        check("delete rejected", EditorCompat.deleteFallbackVerdict(
            1, "abc", "abc") == send)
        check("delete null after", EditorCompat.deleteFallbackVerdict(
            1, "abc", null) == unknown)
        check("delete null before", EditorCompat.deleteFallbackVerdict(
            1, null, "ab") == unknown)
        check("delete not enough text",
            EditorCompat.deleteFallbackVerdict(3, "ab", "ab") == unknown)
    }
    // Identity manh/yeu vong 2.
    run {
        fun id(fieldId: Int = 0, fieldName: String? = null,
               hint: String? = null, inputType: Int = 1,
               pkg: String = "app") = EditorFieldPolicy.FieldIdentity(
            packageName = pkg, inputType = inputType,
            fieldId = fieldId, fieldName = fieldName, hint = hint)
        val same = EditorFieldPolicy.IdentityRelation.SAME
        val diff = EditorFieldPolicy.IdentityRelation.DIFFERENT
        val amb = EditorFieldPolicy.IdentityRelation.AMBIGUOUS
        check("id strong same hint changed",
            EditorFieldPolicy.identityRelation(
                id(fieldId = 11, hint = "Tim kiem"),
                id(fieldId = 11, hint = null)) == same)
        check("id strong different",
            EditorFieldPolicy.identityRelation(
                id(fieldId = 11), id(fieldId = 22)) == diff)
        check("id fieldName same",
            EditorFieldPolicy.identityRelation(
                id(fieldName = "search"), id(fieldName = "search")) == same)
        check("id fieldName different",
            EditorFieldPolicy.identityRelation(
                id(fieldName = "search"), id(fieldName = "coupon")) == diff)
        check("id weak hint same still ambiguous",
            EditorFieldPolicy.identityRelation(
                id(hint = "Tim kiem"), id(hint = "Tim kiem")) == amb)
        check("id weak hint different ambiguous",
            EditorFieldPolicy.identityRelation(
                id(hint = "Tim kiem"), id(hint = "Tim san pham")) == amb)
        check("id inputType different",
            EditorFieldPolicy.identityRelation(
                id(), id(inputType = 0x11)) == diff)
        check("keep weak null no restart",
            !EditorFieldPolicy.shouldKeepComposingBuffer(
                amb, restarting = false, containsComposing = null))
        check("keep weak null restart",
            EditorFieldPolicy.shouldKeepComposingBuffer(
                amb, restarting = true, containsComposing = null))
        check("keep weak readable match",
            EditorFieldPolicy.shouldKeepComposingBuffer(
                amb, restarting = false, containsComposing = true))
        check("keep weak readable mismatch restart",
            !EditorFieldPolicy.shouldKeepComposingBuffer(
                amb, restarting = true, containsComposing = false))
        check("keep strong null",
            EditorFieldPolicy.shouldKeepComposingBuffer(
                same, restarting = false, containsComposing = null))
        check("keep strong mismatch",
            !EditorFieldPolicy.shouldKeepComposingBuffer(
                same, restarting = false, containsComposing = false))
        check("keep different never",
            !EditorFieldPolicy.shouldKeepComposingBuffer(
                diff, restarting = true, containsComposing = true))
    }
    println("EditorCompatV58Harness failures=$failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
