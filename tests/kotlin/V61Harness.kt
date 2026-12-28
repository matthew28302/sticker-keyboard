// Harness v6.1: editor tu gui/xoa/restart/chuyen o thi buffer
// composing xoa theo, khong hoi chu cu; Shopee nuot dau (ngu
// canh con nguyen / echo vua bien doi) giu nguyen duong viet-lai.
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

fun main() {
    val keep = ComposingEchoGuard.SyncAction.KEEP
    val finish = ComposingEchoGuard.SyncAction.FINISH_KEEP
    val discard = ComposingEchoGuard.SyncAction.DISCARD
    val w = 66

    // "afuck ga" (region 6..8): gui xong editor trong, sel 0,
    // candidates mat -> DISCARD ke ca pending echo con tuoi
    // (ngu canh "afuck " da mat la bang chung gui/xoa).
    check(
        "send clear with context",
        ComposingEchoGuard.syncActionOnSelection(
            composedLength = 2, knownRegionStart = 6,
            newSelStart = 0, newSelEnd = 0,
            candidatesStart = -1, candidatesEnd = -1,
            editorEmpty = true,
            textBeforeEndsWithComposed = false,
            composedAtExpectedRegion = false,
            hasContext = true, pendingTransformAgeMs = 30,
            contextGone = true,
        ) == discard,
    )
    // Gui mot tu "ga" roi xoa sach, khong pending / pending
    // da cu (user cham nut gui sau khi go dau) -> DISCARD.
    check(
        "send clear single word no pending",
        ComposingEchoGuard.syncActionOnSelection(
            2, 0, 0, 0, -1, -1, true, false, false,
            hasContext = false, pendingTransformAgeMs = null,
        ) == discard,
    )
    check(
        "send clear single word stale pending",
        ComposingEchoGuard.syncActionOnSelection(
            2, 0, 0, 0, -1, -1, true, false, false,
            hasContext = false, pendingTransformAgeMs = 900,
        ) == discard,
    )
    // Shopee controlled nuot bien doi am tiet dung mot minh:
    // echo trong 180ms sau phim dau, o trong tam thoi ->
    // KEEP de verifyPendingEcho viet-lai dau.
    check(
        "controlled wipe fresh pending keeps",
        ComposingEchoGuard.syncActionOnSelection(
            1, 0, 0, 0, -1, -1, true, false, false,
            hasContext = false, pendingTransformAgeMs = 40,
        ) == keep,
    )
    // Shopee controlled co ngu canh "afuck ga": editor wipe
    // am tiet thanh "afuck " (sel 6, candidates mat, chu
    // khong con o vung cu) trong 40ms sau phim dau, ngu
    // canh con nguyen -> KEEP cho verifyPendingEcho viet-
    // lai "ga", khong DISCARD mat chu truoc khi kiem echo.
    check(
        "controlled wipe with context fresh keeps",
        ComposingEchoGuard.syncActionOnSelection(
            2, 6, 6, 6, -1, -1, false, false, false,
            hasContext = true, pendingTransformAgeMs = 40,
            contextGone = false,
        ) == keep,
    )
    // Nhan doi "afuck gaga" (sel 10): cung KEEP tuoi +
    // ngu canh con nguyen.
    check(
        "controlled duplicate with context fresh keeps",
        ComposingEchoGuard.syncActionOnSelection(
            2, 6, 10, 10, -1, -1, false, false, false,
            hasContext = true, pendingTransformAgeMs = 40,
            contextGone = false,
        ) == keep,
    )
    // Wipe/nhan doi ma pending da cu: editor tu xoa mot
    // phan that -> DISCARD nhu cu.
    check(
        "wipe with context stale pending discards",
        ComposingEchoGuard.syncActionOnSelection(
            2, 6, 6, 6, -1, -1, false, false, false,
            hasContext = true, pendingTransformAgeMs = 900,
            contextGone = false,
        ) == discard,
    )
    check(
        "duplicate with context stale pending discards",
        ComposingEchoGuard.syncActionOnSelection(
            2, 6, 10, 10, -1, -1, false, false, false,
            hasContext = true, pendingTransformAgeMs = 900,
            contextGone = false,
        ) == discard,
    )
    // Pending tuoi nhung ngu canh da mat mot phan ("af",
    // sel 2, o con chu): gui/xoa that -> DISCARD.
    check(
        "fresh pending context gone discards",
        ComposingEchoGuard.syncActionOnSelection(
            2, 6, 2, 2, -1, -1, false, false, false,
            hasContext = true, pendingTransformAgeMs = 40,
            contextGone = true,
        ) == discard,
    )
    // Editor xoa tien to, span composing sot lai o 0..2
    // (region cu 6): DISCARD + xoa span sot, khong finish-keep.
    check(
        "leftover composing span at zero",
        ComposingEchoGuard.syncActionOnSelection(
            2, 6, 2, 2, 0, 2, false, true, false,
            hasContext = true, pendingTransformAgeMs = null,
        ) == discard,
    )
    // Echo tre token truoc: candidates 0..2 truoc vung hien
    // tai 6..8 nhung chu that con dung vi tri cu -> KEEP,
    // khong discard am tiet dang go.
    check(
        "delayed echo old candidates keeps",
        ComposingEchoGuard.syncActionOnSelection(
            2, 6, 2, 2, 0, 2, false, true, true,
            hasContext = true, pendingTransformAgeMs = null,
        ) == keep,
    )
    // Editor xoa giua van ban con chu khac: candidates mat,
    // con tro roi vung, chu composing khong con o vi tri cu.
    check(
        "external delete leaving other text",
        ComposingEchoGuard.syncActionOnSelection(
            2, 6, 0, 0, -1, -1, false, false, false,
            hasContext = true, pendingTransformAgeMs = null,
        ) == discard,
    )
    // Nhay con tro that, candidates con bao vung cu: khong
    // discard (duong cu finish-keep), chu van trong editor.
    check(
        "cursor jump candidates alive",
        ComposingEchoGuard.syncActionOnSelection(
            2, 6, 0, 0, 6, 8, false, false, true,
            hasContext = true, pendingTransformAgeMs = null,
        ) == keep,
    )
    // Nhay con tro o editor khong candidates: chu con dung
    // vi tri cu -> khong discard.
    check(
        "cursor jump no candidates text present",
        ComposingEchoGuard.syncActionOnSelection(
            2, 6, 0, 0, -1, -1, false, false, true,
            hasContext = true, pendingTransformAgeMs = null,
        ) == keep,
    )
    // Echo tre luc go nhanh: sel cu trong vung, chu truoc
    // con tro that van la composing -> KEEP.
    check(
        "delayed echo keeps",
        ComposingEchoGuard.syncActionOnSelection(
            3, 0, 2, 2, 0, 2, false, true, true,
            hasContext = false, pendingTransformAgeMs = null,
        ) == keep,
    )
    // Duoi autocomplete boi den sau vung composing: KEEP.
    check(
        "autocomplete suffix keeps",
        ComposingEchoGuard.syncActionOnSelection(
            5, 0, 5, 9, 0, 5, false, true, true,
            hasContext = false, pendingTransformAgeMs = null,
        ) == keep,
    )
    // Khong doc duoc editor (null): khong discard mu.
    check(
        "unreadable editor no blind discard",
        ComposingEchoGuard.syncActionOnSelection(
            2, 6, 0, 0, -1, -1, null, null, null,
            hasContext = true, pendingTransformAgeMs = null,
        ) == keep,
    )

    // Restart/startInput: cung o ma o da trong + co ngu canh
    // -> DISCARD; Gecko restart giu buffer khi chu con do
    // hoac khong doc duoc; doi o -> FINISH_KEEP (buffer xoa,
    // Service cam ghi chu cu sang o moi); cung o chu con o
    // vi tri cu nhung con tro da doi -> FINISH_KEEP.
    val same = EditorFieldPolicy.IdentityRelation.SAME
    val amb = EditorFieldPolicy.IdentityRelation.AMBIGUOUS
    val diff = EditorFieldPolicy.IdentityRelation.DIFFERENT
    check(
        "restart same field cleared",
        ComposingEchoGuard.syncActionOnRestart(
            same, restarting = true, containsComposing = false,
            editorEmpty = true, composedStillPresent = false,
            hasContext = true, pendingTransformAgeMs = null,
        ) == discard,
    )
    check(
        "restart gecko keeps buffer",
        ComposingEchoGuard.syncActionOnRestart(
            amb, restarting = true, containsComposing = null,
            editorEmpty = null, composedStillPresent = null,
            hasContext = true, pendingTransformAgeMs = null,
        ) == keep,
    )
    check(
        "restart contains composing keeps",
        ComposingEchoGuard.syncActionOnRestart(
            same, restarting = true, containsComposing = true,
            editorEmpty = false, composedStillPresent = true,
            hasContext = true, pendingTransformAgeMs = null,
        ) == keep,
    )
    check(
        "switch field finish keep",
        ComposingEchoGuard.syncActionOnRestart(
            diff, restarting = false, containsComposing = false,
            editorEmpty = true, composedStillPresent = false,
            hasContext = true, pendingTransformAgeMs = null,
        ) == finish,
    )
    check(
        "restart cursor moved text present",
        ComposingEchoGuard.syncActionOnRestart(
            same, restarting = true, containsComposing = false,
            editorEmpty = false, composedStillPresent = true,
            hasContext = true, pendingTransformAgeMs = null,
        ) == finish,
    )
    check(
        "restart external delete other text",
        ComposingEchoGuard.syncActionOnRestart(
            same, restarting = true, containsComposing = false,
            editorEmpty = false, composedStillPresent = false,
            hasContext = true, pendingTransformAgeMs = null,
        ) == discard,
    )
    check(
        "restart controlled wipe fresh pending",
        ComposingEchoGuard.syncActionOnRestart(
            same, restarting = true, containsComposing = false,
            editorEmpty = true, composedStillPresent = false,
            hasContext = false, pendingTransformAgeMs = 40,
        ) == keep,
    )
    // Restart sau wipe co ngu canh "afuck " / nhan doi
    // "afuck gaga", pending tuoi 40ms, ngu canh con nguyen:
    // KEEP cho verifyPendingEcho, khong DISCARD mat "ga".
    check(
        "restart wipe with context fresh keeps",
        ComposingEchoGuard.syncActionOnRestart(
            same, restarting = true, containsComposing = false,
            editorEmpty = false, composedStillPresent = false,
            hasContext = true, pendingTransformAgeMs = 40,
            contextGone = false,
        ) == keep,
    )
    check(
        "restart duplicate with context fresh keeps",
        ComposingEchoGuard.syncActionOnRestart(
            same, restarting = true, containsComposing = false,
            editorEmpty = false, composedStillPresent = false,
            hasContext = true, pendingTransformAgeMs = 40,
            contextGone = false,
        ) == keep,
    )
    // Restart wipe/nhan doi pending cu, hoac tuoi ma ngu
    // canh mat, hoac gui sach o trong tuoi: DISCARD.
    check(
        "restart wipe stale pending discards",
        ComposingEchoGuard.syncActionOnRestart(
            same, restarting = true, containsComposing = false,
            editorEmpty = false, composedStillPresent = false,
            hasContext = true, pendingTransformAgeMs = 900,
            contextGone = false,
        ) == discard,
    )
    check(
        "restart fresh context gone discards",
        ComposingEchoGuard.syncActionOnRestart(
            same, restarting = true, containsComposing = false,
            editorEmpty = false, composedStillPresent = false,
            hasContext = true, pendingTransformAgeMs = 40,
            contextGone = true,
        ) == discard,
    )
    check(
        "restart send clear fresh discards",
        ComposingEchoGuard.syncActionOnRestart(
            same, restarting = true, containsComposing = false,
            editorEmpty = true, composedStillPresent = false,
            hasContext = true, pendingTransformAgeMs = 40,
            contextGone = true,
        ) == discard,
    )

    // judgeTransform/judgeEcho: ngu canh mat = editor tu
    // gui/xoa, UNKNOWN + contextGone, khong DISCARDED de
    // viet-lai hoi chu cu vao o trong.
    val cleared = EditorCompat.judgeEcho(
        "afuck ga", "ga", "gà", "gà", "", w,
    )
    check(
        "echo after send clear unknown",
        cleared.verdict == EditorCompat.SnapshotVerdict.UNKNOWN,
        "$cleared",
    )
    check(
        "context gone after send",
        EditorCompat.contextGone("afuck ga", "ga", "", w),
    )
    check(
        "context gone partial delete",
        EditorCompat.contextGone("afuck ga", "ga", "af", w),
    )
    // Shopee: ngu canh con, dau bi hoan/nuot/nhan doi van
    // DISCARDED de viet-lai nhu v6.0.
    check(
        "shopee reverted still discarded",
        EditorCompat.judgeEcho(
            "afuck ga", "ga", "gà", "gà", "afuck ga", w,
        ).verdict == EditorCompat.SnapshotVerdict.DISCARDED,
    )
    check(
        "shopee wiped syllable context kept",
        EditorCompat.judgeTransformSnapshot(
            "xa", "a", "á", "x", w,
        ).verdict == EditorCompat.SnapshotVerdict.DISCARDED,
    )
    check(
        "shopee duplicated still discarded",
        EditorCompat.judgeTransformSnapshot(
            "a", "a", "á", "aá", w,
        ).verdict == EditorCompat.SnapshotVerdict.DISCARDED,
    )
    // Wipe/nhan doi co ngu canh: contextGone=false va
    // judgeEcho DISCARDED voi stale dung phan thua, de
    // verifyPendingEcho viet-lai "ga" nhu v6.0.
    check(
        "context not gone when wiped",
        !EditorCompat.contextGone("afuck ga", "ga", "afuck ", w),
    )
    check(
        "context not gone when duplicated",
        !EditorCompat.contextGone(
            "afuck ga", "ga", "afuck gaga", w,
        ),
    )
    val wiped = EditorCompat.judgeEcho(
        "afuck ga", "ga", "gà", "gà", "afuck ", w,
    )
    check(
        "shopee wiped with context discarded",
        wiped.verdict == EditorCompat.SnapshotVerdict.DISCARDED &&
            wiped.staleInEditor == "",
        "$wiped",
    )
    val duplicated = EditorCompat.judgeEcho(
        "afuck ga", "ga", "gà", "gà", "afuck gaga", w,
    )
    check(
        "shopee duplicated with context discarded",
        duplicated.verdict ==
            EditorCompat.SnapshotVerdict.DISCARDED &&
            duplicated.staleInEditor == "gaga",
        "$duplicated",
    )
    check(
        "context not gone when reverted",
        !EditorCompat.contextGone("afuck ga", "ga", "afuck ga", w),
    )
    check(
        "context not gone when honored",
        !EditorCompat.contextGone("afuck ga", "ga", "afuck gà", w),
    )
    check(
        "context not gone unreadable",
        !EditorCompat.contextGone("afuck ga", "ga", null, w),
    )

    // Corpus spot: khong doi Telex.
    for ((raw, want) in listOf(
        "gaf" to "gà", "afuck" to "afuck", "shop" to "shop",
        "happy" to "happy", "pheej" to "phệ",
        "dessign" to "design", "keue" to "kêu",
        "tiengs" to "tiếng",
    )) {
        check(
            "commit $raw",
            TelexEngine.composeForCommit(raw) == want,
            "want $want got ${TelexEngine.composeForCommit(raw)}",
        )
    }

    println("V61Harness: $checks checks, failures=$failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
