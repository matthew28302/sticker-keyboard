// Harness v6.2: engine (readopt doi dau, overflow, display=
// commit, cancel implicit, z dd+uoi, segment concat, studied)
// + editor (o trong DISCARD, context lap, bao hoa snapshot,
// identity inputType, AMBIGUOUS, nhip giu xoa).
import com.meowlish.stickerkeyboard.ComposingEchoGuard
import com.meowlish.stickerkeyboard.EditorCompat
import com.meowlish.stickerkeyboard.EditorFieldPolicy
import com.meowlish.stickerkeyboard.telex.TelexEngine

private var checks = 0
private var failures = 0

private fun check(name: String, cond: Boolean, detail: String = "") {
    checks++
    if (!cond) {
        failures++
        if (failures <= 40) println("FAIL $name $detail")
    }
}

private fun eq(name: String, raw: String, display: String,
               commit: String = display) {
    check(name, TelexEngine.compose(raw) == display &&
        TelexEngine.composeForCommit(raw) == commit,
        "$raw -> ${TelexEngine.compose(raw)}/" +
            TelexEngine.composeForCommit(raw))
}

fun main() {
    // (1) readopt doi dau chu da co dau
    for ((word, key, want) in listOf(
        Triple("ám", 'f', "àm"), Triple("tiếng", 'f', "tiềng"),
        Triple("nguyễn", 'f', "nguyền"),
        Triple("việt", 's', "viết"), Triple("hoặc", 's', "hoắc"),
        Triple("tiền", 's', "tiến"), Triple("đổi", 's', "đối"),
        Triple("đổi", 'r', "đôi"), Triple("ám", 's', "am"),
        Triple("á", 'f', "à"), Triple("mẹ", 's', "mé"),
        Triple("Tiếng", 'f', "Tiềng"),
    )) {
        val raw = TelexEngine.readoptBuffer(word, key)
        check("readopt $word+$key",
            raw != null && TelexEngine.compose(raw) == want,
            "$raw")
    }
    // (2) overflow: cat khong mat chu
    val longRaw = "nguyeenxhello".repeat(4)
    val cut = TelexEngine.overflowSplit(longRaw)
    check("overflow split exists", cut > 0, "$cut")
    if (cut > 0) {
        check("overflow concat commit",
            TelexEngine.composeForCommit(longRaw.substring(0, cut)) +
                TelexEngine.composeForCommit(
                    longRaw.substring(cut)) ==
                TelexEngine.composeForCommit(longRaw))
    }
    check("overflow english no split",
        TelexEngine.overflowSplit(
            "accessibilities".repeat(4)) == -1)
    // (3) display = commit ngoai khoi phuc doi
    eq("tuowtfd", "tuowtfd", "tườtd")
    eq("nuowsnh", "nuowsnh", "nướnh")
    eq("giwued", "giwued", "giêud")
    eq("kuewed", "kuewed", "kêud")
    eq("nhungwg", "nhungwg", "nhưngg")
    eq("office restore", "office", "ofice", "office")
    eq("access residual", "access", "acces")
    eq("stuff residual", "stuff", "stuf")
    eq("muse residual", "muse", "muế")
    eq("musse", "musse", "muse")
    eq("visa residual", "visa", "vía")
    // (4) cancel implicit co coda nhu explicit
    eq("tiecss", "tiecss", "tiêcs")
    eq("tiengss", "tiengss", "tiêngs")
    eq("tieengss", "tieengss", "tiêngs")
    eq("cawmss", "cawmss", "căms")
    eq("caass residual", "caass", "caas")
    eq("cass", "cass", "cas")
    // (5) z go dau dd+uoi/uou
    eq("dduowisz", "dduowisz", "đươi")
    eq("dduowusz", "dduowusz", "đươu")
    eq("duowisz", "duowisz", "dươi")
    // (6) segment concat doi xung + office
    eq("supportduowng", "supportduowng", "supportdương")
    eq("helloduowng", "helloduowng", "hellodương")
    eq("happyduowng", "happyduowng", "happydương")
    eq("windowduowng", "windowduowng", "windowdương")
    eq("nguyeenxoffice", "nguyeenxoffice",
        "nguyễnofice", "nguyễnoffice")
    eq("vieetjoffice", "vieetjoffice", "việtofice", "việtoffice")
    eq("duowngoffice", "duowngoffice", "dươngofice", "dươngoffice")
    eq("tieengsoffice", "tieengsoffice",
        "tiếngofice", "tiếngoffice")
    eq("cooperate", "cooperate", "cooperate")
    // (7) studied segment dd+ie; died toan token giu corpus
    eq("studied", "studied", "studied")
    eq("applied", "applied", "applied")
    eq("died corpus", "died", "điê")

    // (8) o trong DISCARD ke ca pending tuoi am tiet mot minh
    check("selection empty fresh discard",
        ComposingEchoGuard.syncActionOnSelection(
            2, 0, 0, 0, -1, -1, true, false, false,
            hasContext = false, pendingTransformAgeMs = 40,
        ) == ComposingEchoGuard.SyncAction.DISCARD)
    check("restart empty fresh discard",
        ComposingEchoGuard.syncActionOnRestart(
            EditorFieldPolicy.IdentityRelation.SAME,
            restarting = true, containsComposing = false,
            editorEmpty = true, composedStillPresent = false,
            hasContext = false, pendingTransformAgeMs = 40,
        ) == ComposingEchoGuard.SyncAction.DISCARD)
    check("judge lone empty unknown",
        EditorCompat.judgeEcho(
            "ga", "ga", "gà", "gà", "", 66,
        ).verdict == EditorCompat.SnapshotVerdict.UNKNOWN)
    // wipe co ngu canh van DISCARDED de viet-lai
    check("judge wipe context discarded",
        EditorCompat.judgeEcho(
            "afuck ga", "ga", "gà", "gà", "afuck ", 72,
        ).verdict == EditorCompat.SnapshotVerdict.DISCARDED)
    // (12) ngu canh lap ga ga
    check("contextGone repeat",
        EditorCompat.contextGone("ga ga", "ga", "ga", 66))
    check("contextGone wipe keeps",
        !EditorCompat.contextGone(
            "afuck ga", "ga", "afuck ", 72))
    check("judge repeat not rewrite",
        EditorCompat.judgeEcho(
            "ga ga", "ga", "gà", "gà", "ga", 66,
        ).verdict == EditorCompat.SnapshotVerdict.UNKNOWN)
    // (11) bao hoa snapshot > cua so -> UNKNOWN
    val sat = "a".repeat(65)
    check("delete saturated unknown",
        EditorCompat.deleteAppliedVerdict(sat, "a", sat, 65) ==
            EditorCompat.AppliedVerdict.UNKNOWN)
    check("commit saturated unknown",
        EditorCompat.commitAppliedVerdict(sat, "a", sat, 65) ==
            EditorCompat.AppliedVerdict.UNKNOWN)
    check("delete swallowed unsaturated",
        EditorCompat.deleteAppliedVerdict("ga", "a", "ga", 66) ==
            EditorCompat.AppliedVerdict.SWALLOWED)
    check("commit fallback saturated unknown",
        EditorCompat.commitFallbackVerdict(
            "a", sat, sat, null, 65) ==
            EditorCompat.FallbackVerdict.UNKNOWN)
    check("delete fallback saturated unknown",
        EditorCompat.deleteFallbackVerdict(1, sat, sat, 65) ==
            EditorCompat.FallbackVerdict.UNKNOWN)
    // (14) identity: cung fieldId doi inputType van SAME
    val id1 = EditorFieldPolicy.FieldIdentity(
        "app", 1, fieldId = 7)
    val id2 = EditorFieldPolicy.FieldIdentity(
        "app", 1 or 0x80000, fieldId = 7)
    check("identity inputType same field",
        EditorFieldPolicy.identityRelation(id1, id2) ==
            EditorFieldPolicy.IdentityRelation.SAME)
    val id3 = EditorFieldPolicy.FieldIdentity(
        "app", 1, fieldId = 8)
    check("identity different field",
        EditorFieldPolicy.identityRelation(id1, id3) ==
            EditorFieldPolicy.IdentityRelation.DIFFERENT)
    // AMBIGUOUS chua restarting + trung chu -> FINISH_KEEP
    check("ambiguous contains finish",
        ComposingEchoGuard.syncActionOnRestart(
            EditorFieldPolicy.IdentityRelation.AMBIGUOUS,
            restarting = false, containsComposing = true,
            editorEmpty = false, composedStillPresent = true,
            hasContext = false, pendingTransformAgeMs = null,
        ) == ComposingEchoGuard.SyncAction.FINISH_KEEP)
    check("ambiguous restarting keeps",
        ComposingEchoGuard.syncActionOnRestart(
            EditorFieldPolicy.IdentityRelation.AMBIGUOUS,
            restarting = true, containsComposing = true,
            editorEmpty = false, composedStillPresent = true,
            hasContext = false, pendingTransformAgeMs = null,
        ) == ComposingEchoGuard.SyncAction.KEEP)
    // (13) nhip giu xoa: pha tu san 160ms
    check("delete delay char",
        EditorCompat.deleteRepeatDelayMs(1, 10) == 86L)
    check("delete delay word floor",
        EditorCompat.deleteRepeatDelayMs(10, 10) == 160L &&
            EditorCompat.deleteRepeatDelayMs(40, 10) == 160L)
    // mo phong giu 3s: first 100ms + repeat tu 350ms
    var t = 350L
    var chars = 1
    var words = 0
    var n = 0
    while (t <= 3000L) {
        n++
        if (n >= 10) words++ else chars++
        t += EditorCompat.deleteRepeatDelayMs(n, 10)
    }
    check("hold 3s words bounded", words in 10..25,
        "chars=$chars words=$words")

    println("V62Harness: $checks checks, failures=$failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
