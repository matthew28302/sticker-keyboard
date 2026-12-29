import com.meowlish.stickerkeyboard.EditorCompat
import com.meowlish.stickerkeyboard.telex.TelexEngine

var failures = 0
var checks = 0
fun check(name: String, cond: Boolean, extra: String = "") {
    checks++
    if (!cond) {
        failures++
        if (failures <= 40) println("FAIL $name $extra")
    }
}

fun rewriteResult(
    context: String,
    after: String,
    stale: String,
    current: String,
): String {
    val base = if (stale.isEmpty()) after
    else after.removeSuffix(stale)
    return base + current
}

fun main() {
    val honored = EditorCompat.SnapshotVerdict.HONORED
    val discarded = EditorCompat.SnapshotVerdict.DISCARDED
    val unknown = EditorCompat.SnapshotVerdict.UNKNOWN

    // ---- F1/F2 + sweep judge moi do dai ngu canh 0..500 ----
    // Window mirror Service v6.8: transform doc adaptive theo
    // vi tri con tro (snapshotWindow), append/pending cua so
    // hep max+64. Invariant: HONORED chi khi editor dung
    // context+current; DISCARDED thi bo stale + commit current
    // ra dung context+current; UNKNOWN khong duoc xay ra o
    // cac dang da chung minh nay.
    for (len in 0..500) {
        val context = "x".repeat(len)
        // Transform co -> cô, cua so adaptive.
        val window = EditorCompat.snapshotWindow(67, len + 2)
        val before = (context + "co").takeLast(window)
        val syncCases = listOf(
            "honored" to (context + "cô"),
            "revert" to (context + "co"),
            "wipe" to context,
            "duplicate" to (context + "cocô"),
            "duplicate-twice" to (context + "cocôcô"),
        )
        for ((kind, afterFull) in syncCases) {
            val after = afterFull.takeLast(window)
            val judged = EditorCompat.judgeTransformSnapshot(
                before, "co", "cô", after, window,
                synchronous = true,
            )
            if (kind == "honored") {
                check(
                    "sync-honored-$len",
                    judged.verdict == honored,
                    "$judged",
                )
            } else {
                check(
                    "sync-$kind-$len",
                    judged.verdict == discarded &&
                        rewriteResult(
                            context, afterFull,
                            judged.staleInEditor, "cô",
                        ) == context + "cô",
                    "$judged after=$afterFull",
                )
            }
        }
        // Burst: pending co->cô, go tiep toi cook truoc timer.
        val burstCases = listOf(
            "burst-honored" to (context + "cook"),
            "burst-revert" to (context + "cook".replace(
                "cook", "cok",
            )),
            "burst-wipe" to (context + "k"),
            "burst-duplicate" to (context + "côcook"),
            "burst-duplicate2" to (context + "cocook"),
            "stale-read" to (context + "cocookcook"),
        )
        for ((kind, afterFull) in burstCases) {
            val after = afterFull.takeLast(window)
            val judged = EditorCompat.judgeEcho(
                before, "co", "cô", "cook", after, window,
            )
            if (kind == "burst-honored") {
                check(
                    "$kind-$len", judged.verdict == honored,
                    "$judged",
                )
            } else {
                check(
                    "$kind-$len",
                    judged.verdict == discarded &&
                        rewriteResult(
                            context, afterFull,
                            judged.staleInEditor, "cook",
                        ) == context + "cook",
                    "$judged after=$afterFull",
                )
            }
        }
        // F2 append-sync: pending c -> co, editor chen nhan doi
        // c thanh cco roi go tiep cook thanh ccook.
        val appendWindow = 4 + 64
        val appendBefore = (context + "c").takeLast(appendWindow)
        val appendAfter = (context + "ccook").takeLast(appendWindow)
        val appendJudged = EditorCompat.judgeEcho(
            appendBefore, "c", "co", "cook", appendAfter, appendWindow,
        )
        check(
            "append-sync-$len",
            appendJudged.verdict == discarded &&
                rewriteResult(
                    context, context + "ccook",
                    appendJudged.staleInEditor, "cook",
                ) == context + "cook",
            "$appendJudged",
        )
        // Ngu canh ket thuc trung previous (wipe bao hoa cua so
        // hep): context ...co + previous co, editor wipe ve
        // context; stale phai la "" khong an ky tu ngu canh.
        val ctxCo = "x".repeat(len) + "co"
        val narrow = 67
        val beforeCo = (ctxCo + "co").takeLast(narrow)
        val afterCo = ctxCo.takeLast(narrow)
        val wipeJudged = EditorCompat.judgeTransformSnapshot(
            beforeCo, "co", "cô", afterCo, narrow,
            synchronous = true,
        )
        check(
            "wipe-ctx-co-$len",
            wipeJudged.verdict == discarded &&
                wipeJudged.staleInEditor.isEmpty(),
            "$wipeJudged",
        )
    }

    // ---- F4 wipe dong bo am tiet mot minh vs gui bat dong bo --
    val f4sync = EditorCompat.judgeTransformSnapshot(
        "", "", "a", "", 65, synchronous = true,
    )
    check(
        "f4-sync-lone", f4sync.verdict == discarded &&
            f4sync.staleInEditor.isEmpty(), "$f4sync",
    )
    val f4async = EditorCompat.judgeTransformSnapshot(
        "", "", "a", "", 65, synchronous = false,
    )
    check("f4-async-lone-unknown", f4async.verdict == unknown,
        "$f4async")
    val f4sync2 = EditorCompat.judgeTransformSnapshot(
        "a", "a", "á", "", 65, synchronous = true,
    )
    check(
        "f4-sync-transform", f4sync2.verdict == discarded &&
            f4sync2.staleInEditor.isEmpty(), "$f4sync2",
    )

    // ---- Probe session: append-only chua proven do moi phim --
    val probe = EditorCompat.ComposingProbe()
    check("probe-first", probe.shouldProbe("", "s"))
    probe.judgeSnapshot("", "s", "ctx", "ctxs", 68)
    check("probe-append-unproven", probe.shouldProbe("s", "sh"))
    check("probe-not-proven", !probe.sessionProven)
    probe.judgeSnapshot("s", "sh", "ctxs", "ctxsh", 68)
    check("probe-append2-unproven", probe.shouldProbe("sh", "sho"))
    // Transform duoc ton trong -> proven, append sau giam do.
    val probe2 = EditorCompat.ComposingProbe()
    probe2.shouldProbe("", "a")
    probe2.judgeSnapshot("", "a", "ctx", "ctxa", 68)
    check("probe2-transform", probe2.shouldProbe("a", "á"))
    probe2.judgeSnapshot("a", "á", "ctxa", "ctxá", 68)
    check("probe2-proven", probe2.sessionProven)
    check(
        "probe2-append-reduced",
        !probe2.shouldProbe("á", "án"),
    )
    probe2.reset()
    check("probe2-reset", !probe2.sessionProven)

    // ---- Snapshot window adaptive khong bao hoa 64 ----
    check(
        "window-long",
        EditorCompat.snapshotWindow(67, 500) >= 564,
    )
    check(
        "window-expand",
        EditorCompat.expandedSnapshotWindow(128, 128) == 256,
    )
    check(
        "window-no-expand",
        EditorCompat.expandedSnapshotWindow(128, 100) == null,
    )
    check(
        "window-cap",
        EditorCompat.snapshotWindow(67, 100000) ==
            EditorCompat.MAX_SNAPSHOT_WINDOW,
    )

    // ---- Engine: ho da chot + F8 ----
    val engineCases = mapOf(
        "cook" to "cook", "book" to "book", "good" to "good",
        "seed" to "seed", "feel" to "feel",
        "drama" to "drama", "drive" to "drive",
        "trend" to "trend", "shop" to "shop",
        "pheej" to "phệ", "keue" to "kêu",
        "dessign" to "design", "musse" to "muse",
        "dajaaaaa" to "dạaaaaa", "doajaaa" to "doạaaa",
        "welcome" to "welcome", "happy" to "happy",
        "database" to "database", "afuck" to "afuck",
        "chaack" to "chaack", "phaack" to "phaack",
        "gieeck" to "gieeck", "daad" to "daad",
        "deed" to "deed", "dood" to "dood",
        "dad" to "đa", "ddaa" to "đâ", "daads" to "daads",
        "indeed" to "indeed", "week" to "week", "we" to "we",
        "way" to "way", "wey" to "wey",
        "office" to "ofice", "coffee" to "cofee",
    )
    for ((raw, expected) in engineCases) {
        check(
            "engine-$raw",
            TelexEngine.compose(raw) == expected,
            TelexEngine.compose(raw),
        )
    }
    check(
        "commit-office",
        TelexEngine.composeForCommit("office") == "office",
    )
    check(
        "commit-coffee",
        TelexEngine.composeForCommit("coffee") == "coffee",
    )
    check(
        "commit-cook",
        TelexEngine.composeForCommit("cook") == "cook",
    )
    // Tung phim cook/week khong thua ky tu, khong ue flicker.
    check(
        "cook-keys",
        (1..4).map { TelexEngine.compose("cook".take(it)) } ==
            listOf("c", "co", "cô", "cook"),
    )
    check(
        "week-keys",
        (1..4).map { TelexEngine.compose("week".take(it)) } ==
            listOf("ư", "we", "wee", "week"),
    )
    // F6 token >48: tong chu display/commit tang dung 1/phim.
    val longRaw = "tieengs" + "a".repeat(53)
    var prevLen = -1
    var monotonic = true
    for (i in 48..60) {
        val len = TelexEngine.compose(longRaw.take(i)).length
        if (prevLen >= 0 && len != prevLen + 1) monotonic = false
        prevLen = len
    }
    check("overflow-total-length", monotonic)

    println("V68Harness checks=$checks failures=$failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
