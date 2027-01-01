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


    // ---- Vong 2 FAIL1: burst duplicate ctx=0, moi ho ----
    // Anh chup chua bao hoa: stale suffix/rong khong duoc khop
    // gia qua endsWith (tien tien stale n, shopshop stale p).
    // Duplicate dung la current+current / previous+current+
    // current / pending+current, viet-lai ra dung current.
    val burstFamilies = listOf(
        Triple("ti", "tiê", "tiên"),
        Triple("sh", "sho", "shop"),
        Triple("hap", "happ", "happy"),
        Triple("we", "wee", "week"),
        Triple("data", "datab", "database"),
        Triple("co", "cô", "cook"),
        Triple("wel", "welc", "welcome"),
        Triple("dra", "dram", "drama"),
        Triple("tie", "tiê", "tiếng"),
    )
    for ((previous, pending, current) in burstFamilies) {
        val suffix = if (current.startsWith(pending)) {
            current.drop(pending.length)
        } else {
            ""
        }
        val burstCases = mutableListOf(
            "dup-current" to (current + current),
            "dup-append" to (previous + current + current),
            "append" to (previous + current),
            "dup-pending" to (pending + current),
        )
        if (suffix.isNotEmpty()) {
            burstCases += "revert-burst" to (previous + suffix)
            burstCases += "wipe-burst" to suffix
        }
        for ((kind, afterFull) in burstCases) {
            val judged = EditorCompat.judgeEcho(
                previous, previous, pending, current,
                afterFull, 68,
            )
            check(
                "burst-ctx0-$kind-$current",
                judged.verdict == discarded &&
                    judged.staleInEditor == afterFull &&
                    rewriteResult(
                        "", afterFull, judged.staleInEditor,
                        current,
                    ) == current,
                "$judged after=$afterFull",
            )
        }
        val burstHonored = EditorCompat.judgeEcho(
            previous, previous, pending, current, current, 68,
        )
        check(
            "burst-ctx0-honored-$current",
            burstHonored.verdict == honored, "$burstHonored",
        )
        // Cung ho o ngu canh dai cua so hep bao hoa.
        for (ctxLen in listOf(0, 10, 64, 65, 100, 500)) {
            val context = "x".repeat(ctxLen)
            val narrow = 67
            val before = (context + previous).takeLast(narrow)
            val afterFull = context + current + current
            val judged = EditorCompat.judgeEcho(
                before, previous, pending, current,
                afterFull.takeLast(narrow), narrow,
            )
            check(
                "burst-dup-sat-$current-$ctxLen",
                judged.verdict == discarded &&
                    judged.staleInEditor == current + current &&
                    rewriteResult(
                        context, afterFull,
                        judged.staleInEditor, current,
                    ) == context + current,
                "$judged",
            )
        }
    }
    // Vi du tester vong 2 nguyen van.
    val fail1a = EditorCompat.judgeEcho(
        "ti", "ti", "tiê", "tiên", "tiêntiên", 68,
    )
    check(
        "fail1-tien-tien",
        fail1a.verdict == discarded &&
            fail1a.staleInEditor == "tiêntiên", "$fail1a",
    )
    val fail1b = EditorCompat.judgeEcho(
        "ti", "ti", "tiê", "tiên", "titiêntiên", 68,
    )
    check(
        "fail1-ti-tien-tien",
        fail1b.verdict == discarded &&
            fail1b.staleInEditor == "titiêntiên", "$fail1b",
    )

    // ---- Vong 2 FAIL2: ngu canh ket thuc trung chu composing --
    val fail2a = EditorCompat.judgeTransformSnapshot(
        "c", "", "c", "c", 65, synchronous = true,
    )
    check(
        "fail2-c-wipe",
        fail2a.verdict == discarded &&
            fail2a.staleInEditor.isEmpty(), "$fail2a",
    )
    val fail2b = EditorCompat.judgeTransformSnapshot(
        "cook c", "", "c", "cook c", 65, synchronous = true,
    )
    check(
        "fail2-cook-c-wipe",
        fail2b.verdict == discarded &&
            fail2b.staleInEditor.isEmpty(), "$fail2b",
    )
    val fail2c = EditorCompat.judgeTransformSnapshot(
        "cc", "c", "co", "cc", 67, synchronous = true,
    )
    check(
        "fail2-cc-revert",
        fail2c.verdict == discarded &&
            fail2c.staleInEditor == "c", "$fail2c",
    )
    val fail2d = EditorCompat.judgeTransformSnapshot(
        "cđươ", "đươ", "đươc", "cđươcđươc", 68,
        synchronous = true,
    )
    check(
        "fail2-duoc-duplicate",
        fail2d.verdict == discarded &&
            fail2d.staleInEditor == "đươcđươc", "$fail2d",
    )

    // Sweep ngu canh ket thuc chu cai 0..500: ctx=c*len cua so
    // adaptive (chua bao hoa), ctx=x*len+c / x*len+space cua
    // so hep 65 (bao hoa truot), transform c->co va duo->duoc
    // sau ngu canh ket thuc c cua so hep 67. Wipe/revert/
    // duplicate khong duoc HONORED, stale viet-lai dung.
    for (len in 0..500) {
        val contextC = "c".repeat(len)
        val adaptive = EditorCompat.snapshotWindow(65, len + 1)
        val honoredC = EditorCompat.judgeTransformSnapshot(
            contextC, "", "c", contextC + "c", adaptive,
            synchronous = true,
        )
        check(
            "ctx-c-honored-$len",
            honoredC.verdict == honored, "$honoredC",
        )
        val wipeC = EditorCompat.judgeTransformSnapshot(
            contextC, "", "c", contextC, adaptive,
            synchronous = true,
        )
        check(
            "ctx-c-wipe-$len",
            wipeC.verdict == discarded &&
                wipeC.staleInEditor.isEmpty(), "$wipeC",
        )
        for ((label, context) in listOf(
            "ctx-end-c" to ("x".repeat(len) + "c"),
            "ctx-end-space" to ("x".repeat(len) + " "),
        )) {
            val narrow = 65
            val before = context.takeLast(narrow)
            val honoredFull = context + "c"
            val judgedHonored =
                EditorCompat.judgeTransformSnapshot(
                    before, "", "c",
                    honoredFull.takeLast(narrow), narrow,
                    synchronous = true,
                )
            check(
                "$label-honored-$len",
                judgedHonored.verdict == honored,
                "$judgedHonored",
            )
            val judgedWipe =
                EditorCompat.judgeTransformSnapshot(
                    before, "", "c",
                    context.takeLast(narrow), narrow,
                    synchronous = true,
                )
            check(
                "$label-wipe-$len",
                judgedWipe.verdict == discarded &&
                    judgedWipe.staleInEditor.isEmpty() &&
                    rewriteResult(
                        context, context,
                        judgedWipe.staleInEditor, "c",
                    ) == context + "c",
                "$judgedWipe",
            )
        }
        val trueContext = "x".repeat(len) + "c"
        val transformFamilies = listOf(
            "c" to "co",
            "đươ" to "đươc",
        )
        for ((previous, composed) in transformFamilies) {
            val narrow = 67
            val before = (trueContext + previous)
                .takeLast(narrow)
            val cases = listOf(
                Triple(
                    "honored", trueContext + composed, "",
                ),
                Triple(
                    "revert", trueContext + previous, previous,
                ),
                Triple("wipe", trueContext, ""),
                Triple(
                    "dup-composed",
                    trueContext + composed + composed,
                    composed + composed,
                ),
                Triple(
                    "append",
                    trueContext + previous + composed,
                    previous + composed,
                ),
                Triple(
                    "append-twice",
                    trueContext + previous + composed +
                        composed,
                    previous + composed + composed,
                ),
            )
            for ((kind, afterFull, wantStale) in cases) {
                val judged =
                    EditorCompat.judgeTransformSnapshot(
                        before, previous, composed,
                        afterFull.takeLast(narrow), narrow,
                        synchronous = true,
                    )
                if (kind == "honored") {
                    check(
                        "ctx-end-c-$composed-$kind-$len",
                        judged.verdict == honored, "$judged",
                    )
                } else {
                    check(
                        "ctx-end-c-$composed-$kind-$len",
                        judged.verdict == discarded &&
                            judged.staleInEditor == wantStale &&
                            rewriteResult(
                                trueContext, afterFull,
                                judged.staleInEditor, composed,
                            ) == trueContext + composed,
                        "$judged after=$afterFull",
                    )
                }
            }
        }
    }

    // ---- Vong 3 FAIL1: expanded khop gia duoi lap ----
    // Ca toi thieu nguyen van tester vong 3: anh chup chinh
    // xac chua bao hoa, stale dung khop exact phai thang
    // stale ngan/rong chi khop expanded qua duoi lap.
    val r3a = EditorCompat.judgeTransformSnapshot(
        "cccccccc", "", "c", "cccccccccc", 65,
        synchronous = true,
    )
    check(
        "r3-cccccccc-dup",
        r3a.verdict == discarded &&
            r3a.staleInEditor == "cc", "$r3a",
    )
    val r3b = EditorCompat.judgeTransformSnapshot(
        "meomeomeomeo", "meo", "méo", "meomeomeomeo", 76,
        synchronous = true,
    )
    check(
        "r3-meo-revert",
        r3b.verdict == discarded &&
            r3b.staleInEditor == "meo", "$r3b",
    )
    val r3c = EditorCompat.judgeTransformSnapshot(
        "méo".repeat(21) + "meo", "meo", "méo",
        "méo".repeat(21) + "méoméo", 130,
        synchronous = true,
    )
    check(
        "r3-meo21-dup",
        r3c.verdict == discarded &&
            r3c.staleInEditor == "méoméo", "$r3c",
    )
    val r3d = EditorCompat.judgeEcho(
        "cccccccc", "", "c", "cook", "ccccccccc", 65,
    )
    check(
        "r3-cook-stale-c",
        r3d.verdict == discarded &&
            r3d.staleInEditor == "c", "$r3d",
    )
    // ---- Vong 3 FAIL2: pending mot minh (stuck-pending) --
    val r3e = EditorCompat.judgeEcho(
        null, "", "c", "co", "c", 74,
    )
    check(
        "r3-pending-null",
        r3e.verdict == discarded &&
            r3e.staleInEditor == "c", "$r3e",
    )
    val r3f = EditorCompat.judgeEcho(
        "x".repeat(65), "", "c", "co",
        ("x".repeat(65) + "c").takeLast(65), 65,
    )
    check(
        "r3-pending-saturated",
        r3f.verdict == discarded &&
            r3f.staleInEditor == "c", "$r3f",
    )
    // Expanded van dung khi anh chup truoc THAT bao hoa cua
    // so chup (v6.6 chup 67 verify phinh 70): honored/wipe
    // can dau ngu canh lo them. Cung anh chup ma khai cua
    // so chup 70 (chua bao hoa, ngu canh biet chinh xac)
    // thi expanded bi tat -> UNKNOWN, khong khop gia.
    val r3Before = ("y" + "x".repeat(64) + "meo")
        .takeLast(67)
    val r3HonoredExpanded = EditorCompat.judgeEcho(
        r3Before, "meo", "méo", "méo",
        "y" + "x".repeat(64) + "méo", 70, beforeWindow = 67,
    )
    check(
        "r3-expanded-honored-capture-sat",
        r3HonoredExpanded.verdict == honored,
        "$r3HonoredExpanded",
    )
    val r3WipeExpanded = EditorCompat.judgeTransformSnapshot(
        r3Before, "meo", "méo",
        "y" + "x".repeat(64), 70, beforeWindow = 67,
        synchronous = true,
    )
    check(
        "r3-expanded-wipe-capture-sat",
        r3WipeExpanded.verdict == discarded &&
            r3WipeExpanded.staleInEditor.isEmpty(),
        "$r3WipeExpanded",
    )
    // Vong 5 F2: caller khai beforeWindow rong hon cua so
    // chup that (70 thay 67), anh sau wide lo dau ngu canh
    // y: ung vien wipe expanded duy nhat cuu stale rong
    // thay generic an ky tu ngu canh. Ban vong 3 UNKNOWN.
    val r3WipeUnsat = EditorCompat.judgeTransformSnapshot(
        r3Before, "meo", "méo",
        "y" + "x".repeat(64), 70, beforeWindow = 70,
        synchronous = true,
    )
    check(
        "r3-expanded-rescue-unsaturated",
        r3WipeUnsat.verdict == discarded &&
            r3WipeUnsat.staleInEditor.isEmpty(),
        "$r3WipeUnsat",
    )

    // Sweep ngu canh ket thuc lap/trung composing 0..500:
    // cua so adaptive chua bao hoa (ngu canh biet chinh xac)
    // duplicate/revert/wipe/honored/burst phai ra stale dung,
    // khong UNKNOWN/stale rong vi duoi lap khop expanded gia.
    // Kem ban dau phan biet + duoi lap c*8 cua so hep 65
    // (bao hoa truot that khi ngu canh dai).
    for (len in 0..500) {
        val ctxC = "c".repeat(len)
        val winC = len + 65
        val dupC = EditorCompat.judgeTransformSnapshot(
            ctxC, "", "c", ctxC + "cc", winC,
            synchronous = true,
        )
        check(
            "r3-ctxC-dup-$len",
            dupC.verdict == discarded &&
                dupC.staleInEditor == "cc", "$dupC",
        )
        val wipeC2 = EditorCompat.judgeTransformSnapshot(
            ctxC, "", "c", ctxC, winC, synchronous = true,
        )
        check(
            "r3-ctxC-wipe-$len",
            wipeC2.verdict == discarded &&
                wipeC2.staleInEditor.isEmpty(), "$wipeC2",
        )
        val burstC = EditorCompat.judgeEcho(
            ctxC, "", "c", "cook", ctxC + "c", winC,
        )
        check(
            "r3-ctxC-burst-$len",
            burstC.verdict == discarded &&
                burstC.staleInEditor == "c", "$burstC",
        )
        val ctxMeo = "meo".repeat(167).take(len)
        val revertMeo = EditorCompat.judgeTransformSnapshot(
            ctxMeo + "meo", "meo", "méo", ctxMeo + "meo",
            len + 76, synchronous = true,
        )
        check(
            "r3-ctxMeo-revert-$len",
            revertMeo.verdict == discarded &&
                revertMeo.staleInEditor == "meo",
            "$revertMeo",
        )
        val ctxAccent = "méo".repeat(167).take(len)
        val dupAccent = EditorCompat.judgeTransformSnapshot(
            ctxAccent + "meo", "meo", "méo",
            ctxAccent + "méoméo", len + 76,
            synchronous = true,
        )
        check(
            "r3-ctxAccent-dup-$len",
            dupAccent.verdict == discarded &&
                dupAccent.staleInEditor == "méoméo",
            "$dupAccent",
        )
        val ctxEnd = "x".repeat(len) + "cccccccc"
        val narrowEnd = 65
        val dupEnd = EditorCompat.judgeTransformSnapshot(
            ctxEnd.takeLast(narrowEnd), "", "c",
            (ctxEnd + "cc").takeLast(narrowEnd), narrowEnd,
            synchronous = true,
        )
        check(
            "r3-ctxEnd-dup-$len",
            dupEnd.verdict == discarded &&
                dupEnd.staleInEditor == "cc", "$dupEnd",
        )
        val wipeEnd = EditorCompat.judgeTransformSnapshot(
            ctxEnd.takeLast(narrowEnd), "", "c",
            ctxEnd.takeLast(narrowEnd), narrowEnd,
            synchronous = true,
        )
        check(
            "r3-ctxEnd-wipe-$len",
            wipeEnd.verdict == discarded &&
                wipeEnd.staleInEditor.isEmpty(), "$wipeEnd",
        )
        val revertEnd = EditorCompat.judgeTransformSnapshot(
            (ctxEnd + "c").takeLast(narrowEnd), "c", "co",
            (ctxEnd + "c").takeLast(narrowEnd), narrowEnd,
            synchronous = true,
        )
        check(
            "r3-ctxEnd-revert-$len",
            revertEnd.verdict == discarded &&
                revertEnd.staleInEditor == "c", "$revertEnd",
        )
    }

    // Stuck-pending moi timing: editor ket o pendingComposed
    // trong khi user da go tiep tung phim (moi stage current),
    // ngu canh 0..500, cua so adaptive chua bao hoa + hep 65
    // bao hoa + anh chup truoc null (fallback). Stale phai la
    // pending mot minh, viet-lai ra dung context + current.
    val stuckFamilies = listOf(
        Triple("", "c", listOf("co", "coo", "cook")),
        Triple("co", "cô", listOf("coo", "cook")),
        Triple(
            "meo", "méo",
            listOf("méom", "méome", "méomeo"),
        ),
    )
    for (len in 0..500) {
        val context = "x".repeat(len)
        for ((previous, pending, stages) in stuckFamilies) {
            for (current in stages) {
                val adaptive = len + 74
                val judgedAdaptive = EditorCompat.judgeEcho(
                    context + previous, previous, pending,
                    current, context + pending, adaptive,
                )
                check(
                    "r3-stuck-adaptive-$pending-$current-$len",
                    judgedAdaptive.verdict == discarded &&
                        judgedAdaptive.staleInEditor ==
                        pending &&
                        rewriteResult(
                            context, context + pending,
                            judgedAdaptive.staleInEditor,
                            current,
                        ) == context + current,
                    "$judgedAdaptive",
                )
                val narrow = 65
                val judgedNarrow = EditorCompat.judgeEcho(
                    (context + previous).takeLast(narrow),
                    previous, pending, current,
                    (context + pending).takeLast(narrow),
                    narrow,
                )
                check(
                    "r3-stuck-narrow-$pending-$current-$len",
                    judgedNarrow.verdict == discarded &&
                        judgedNarrow.staleInEditor ==
                        pending,
                    "$judgedNarrow",
                )
                val judgedNull = EditorCompat.judgeEcho(
                    null, previous, pending, current,
                    pending, 74,
                )
                check(
                    "r3-stuck-null-$pending-$current-$len",
                    judgedNull.verdict == discarded &&
                        judgedNull.staleInEditor == pending,
                    "$judgedNull",
                )
            }
        }
    }

    // ---- Vong 4 FAIL: ket trung gian/duplicate lech ----
    // Ca toi thieu nguyen van tester vong 4.
    val r4ctxC = "c ".repeat(32)
    val r4a = EditorCompat.judgeEcho(
        r4ctxC.takeLast(65), "", "c", "cô",
        (r4ctxC + "co").takeLast(65), 65,
    )
    check(
        "r4-c-repeat-co",
        r4a.verdict == discarded &&
            r4a.staleInEditor == "co" &&
            rewriteResult(
                r4ctxC, r4ctxC + "co", r4a.staleInEditor, "cô",
            ) == r4ctxC + "cô",
        "$r4a",
    )
    for (len in listOf(64, 65, 100, 500)) {
        val ctx = "meo ".repeat(126).take(len)
        for (tail in listOf("co", "cok", "côk")) {
            val judged = EditorCompat.judgeEcho(
                ctx.takeLast(65), "", "c", "cook",
                (ctx + tail).takeLast(65), 65,
            )
            check(
                "r4-meo-$len-$tail",
                judged.verdict == discarded &&
                    judged.staleInEditor == tail,
                "$judged",
            )
        }
    }
    val r4coc = EditorCompat.judgeEcho(
        "x".repeat(64), "", "c", "co",
        ("x".repeat(64) + "coc").takeLast(65), 65,
    )
    check(
        "r4-current-plus-pending-coc",
        r4coc.verdict == discarded &&
            r4coc.staleInEditor == "coc", "$r4coc",
    )
    val r4wwe = EditorCompat.judgeEcho(
        "x".repeat(63), "", "ư", "we",
        ("x".repeat(63) + "wwe").takeLast(65), 65,
    )
    check(
        "r4-insert-head-wwe",
        r4wwe.verdict == discarded &&
            r4wwe.staleInEditor == "wwe", "$r4wwe",
    )
    val r4nullCo = EditorCompat.judgeEcho(
        null, "", "c", "cook", "co", 74,
    )
    check(
        "r4-null-intermediate-co",
        r4nullCo.verdict == discarded &&
            r4nullCo.staleInEditor == "co", "$r4nullCo",
    )
    val r4nullCcook = EditorCompat.judgeEcho(
        null, "co", "cô", "cook", "ccook", 74,
    )
    check(
        "r4-null-insert-head-ccook",
        r4nullCcook.verdict == discarded &&
            r4nullCcook.staleInEditor == "ccook",
        "$r4nullCcook",
    )
    // Autocap: stale giu case editor Cc, khong phai cc.
    val r4cap = EditorCompat.judgeTransformSnapshot(
        "", "", "c", "Cc", 65, synchronous = true,
    )
    check(
        "r4-autocap-stale-case",
        r4cap.verdict == discarded &&
            r4cap.staleInEditor == "Cc", "$r4cap",
    )
    val r4capEcho = EditorCompat.judgeEcho(
        null, "", "c", "co", "Cc", 74,
    )
    check(
        "r4-autocap-echo-case",
        r4capEcho.verdict == discarded &&
            r4capEcho.staleInEditor == "Cc", "$r4capEcho",
    )
    // Fallback bao hoa khong biet ngu canh: khong doan.
    val r4satNull = EditorCompat.judgeEcho(
        null, "", "c", "cook", "x".repeat(61) + "cook", 65,
    )
    check(
        "r4-fallback-saturated-unknown",
        r4satNull.verdict == unknown, "$r4satNull",
    )
    // Lap thuan c bao hoa: honored/duplicate anh chup
    // giong het ca cua so hep lan rong (chi biet duoi
    // ngu canh c*65) -> UNKNOWN trung thuc, khong doan.
    val r4pureC = EditorCompat.judgeEcho(
        "c".repeat(65), "", "c", "c", "c".repeat(65), 65,
    )
    check(
        "r4-pure-repeat-ambiguous",
        r4pureC.verdict == unknown, "$r4pureC",
    )

    // Sweep pending som nhat cua so hep 65, ctx c/meo lap
    // 60..500, duoi ket moi stage/literal/duplicate lech
    // cook. Cua so hep: khong bao gio phan quyet sai
    // (dung stale hoac UNKNOWN mo ho bao hoa that); cua
    // so verify adaptive rong (beforeWindow hep 65) phai
    // ra dung stale/honored moi ca.
    var r4NarrowUnknown = 0
    var r4NarrowTotal = 0
    val cookTails = listOf(
        "cook", "c", "co", "cô", "coo", "cok", "côk",
        "cookcook", "côcook", "cocook", "ccook", "cookc",
        "cookco", "", "ook", "k",
    )
    for (len in 60..500) {
        for (ctx in listOf(
            "c ".repeat(251).take(len),
            "meo ".repeat(126).take(len),
        )) {
            for (tail in cookTails) {
                r4NarrowTotal++
                val narrow = EditorCompat.judgeEcho(
                    ctx.takeLast(65), "", "c", "cook",
                    (ctx + tail).takeLast(65), 65,
                )
                val narrowOk = if (tail == "cook") {
                    narrow.verdict == honored ||
                        narrow.verdict == unknown
                } else {
                    narrow.verdict == unknown ||
                        (narrow.verdict == discarded &&
                            narrow.staleInEditor == tail &&
                            rewriteResult(
                                ctx, ctx + tail,
                                narrow.staleInEditor, "cook",
                            ) == ctx + "cook")
                }
                if (narrow.verdict == unknown) {
                    r4NarrowUnknown++
                }
                check(
                    "r4-cook-narrow-$len-$tail", narrowOk,
                    "$narrow ctxTail=${ctx.takeLast(12)}",
                )
                val wideWindow = ctx.length + tail.length + 16
                val wide = EditorCompat.judgeEcho(
                    ctx.takeLast(65), "", "c", "cook",
                    ctx + tail, wideWindow, beforeWindow = 65,
                )
                val wideOk = if (tail == "cook") {
                    wide.verdict == honored
                } else {
                    wide.verdict == discarded &&
                        wide.staleInEditor == tail &&
                        rewriteResult(
                            ctx, ctx + tail,
                            wide.staleInEditor, "cook",
                        ) == ctx + "cook"
                }
                check(
                    "r4-cook-wide-$len-$tail", wideOk,
                    "$wide ctxTail=${ctx.takeLast(12)}",
                )
            }
        }
    }
    println(
        "R4 cook repetitive narrow unknown=" +
            "$r4NarrowUnknown/$r4NarrowTotal wide exact all",
    )

    // Moi ho: stage that tu TelexEngine tung phim, duoi
    // ket stage/literal tho/stage+phim tho con lai/
    // duplicate lech/chen dau/wipe. Co lich su stage
    // (Service) va khong lich su (suy prefix/literal).
    val r4Families = listOf(
        "cook", "drama", "shop", "pheej", "keue",
        "dessign", "musse", "dajaaa",
        "cook" + "x".repeat(61),
    )
    var r4FamilyNarrowUnknown = 0
    var r4FamilyNarrowTotal = 0
    for (raw in r4Families) {
        val stages = (1..raw.length).map {
            TelexEngine.compose(raw.take(it))
        }
        val pending = stages.first()
        val current = stages.last()
        val history = (1..raw.length).map {
            EditorCompat.EchoStage(
                raw.take(it), stages[it - 1],
            )
        }
        val tails = mutableSetOf<String>()
        tails += stages
        tails += (1..raw.length).map { raw.take(it) }
        for (i in 0 until raw.length - 1) {
            tails += stages[i] + raw.drop(i + 1)
            tails += raw.take(i + 1) + raw.drop(i + 1)
        }
        tails += current + pending
        tails += pending + current
        tails += current.first().toString() + current
        tails += current + current
        tails += ""
        val contexts = listOf(
            "", "x".repeat(63), "x".repeat(64),
            "x".repeat(65), "c ".repeat(32),
            "meo ".repeat(125), "x".repeat(500),
        )
        for (ctx in contexts) {
            for (tail in tails) {
                r4FamilyNarrowTotal++
                val narrow = EditorCompat.judgeEcho(
                    ctx.takeLast(65), "", pending, current,
                    (ctx + tail).takeLast(65), 65,
                    stageHistory = history,
                )
                val narrowOk = if (tail == current) {
                    narrow.verdict == honored ||
                        narrow.verdict == unknown
                } else {
                    narrow.verdict == unknown ||
                        (narrow.verdict == discarded &&
                            narrow.staleInEditor == tail)
                }
                if (narrow.verdict == unknown) {
                    r4FamilyNarrowUnknown++
                }
                check(
                    "r4-family-narrow-$raw-${ctx.length}-$tail",
                    narrowOk, "$narrow current=$current",
                )
                // Adaptive rong + lich su: dung tuyet doi.
                val wideWindow =
                    ctx.length + tail.length + 16
                val wide = EditorCompat.judgeEcho(
                    ctx.takeLast(65), "", pending, current,
                    ctx + tail, wideWindow,
                    beforeWindow = 65, stageHistory = history,
                )
                // Wipe am tiet mot minh bat dong bo (ctx
                // rong) va wipe sau ngu canh x lap thuan
                // token65 la mo ho that: UNKNOWN dung,
                // khong doan stale.
                val ambiguousWipe = tail.isEmpty() &&
                    (ctx.isEmpty() ||
                        (raw.length > 16 &&
                            ctx.startsWith("xxx")))
                val wideOk = if (ambiguousWipe) {
                    wide.verdict == unknown ||
                        (wide.verdict == discarded &&
                            wide.staleInEditor == tail)
                } else if (tail == current) {
                    wide.verdict == honored
                } else {
                    wide.verdict == discarded &&
                        wide.staleInEditor == tail &&
                        rewriteResult(
                            ctx, ctx + tail,
                            wide.staleInEditor, current,
                        ) == ctx + current
                }
                check(
                    "r4-family-wide-$raw-${ctx.length}-$tail",
                    wideOk, "$wide current=$current",
                )
                // Khong lich su, adaptive rong, ngu canh
                // dai lap: suy prefix/literal van dung.
                if (ctx.length >= 500) {
                    val inferred = EditorCompat.judgeEcho(
                        ctx.takeLast(65), "", pending, current,
                        ctx + tail, wideWindow,
                        beforeWindow = 65,
                    )
                    val inferredOk = if (ambiguousWipe) {
                        inferred.verdict == unknown ||
                            (inferred.verdict == discarded &&
                                inferred.staleInEditor == tail)
                    } else if (tail == current) {
                        inferred.verdict == honored
                    } else {
                        inferred.verdict == discarded &&
                            inferred.staleInEditor == tail
                    }
                    check(
                        "r4-family-inferred-$raw-$tail",
                        inferredOk,
                        "$inferred current=$current",
                    )
                }
            }
        }
    }
    println(
        "R4 families narrow unknown=" +
            "$r4FamilyNarrowUnknown/$r4FamilyNarrowTotal " +
            "wide+inferred exact tru wipe mo ho that",
    )


    // ---- Vong 5 FAIL F1-F5 ----
    // F1 duplicate ket thuc previous: ca toi thieu nguyen
    // van + ho, ctx khong mo ho narrow/wide stale dung.
    val r5DupFamilies = listOf(
        listOf("dr", "dra", "drama", "drdr"),
        listOf("co", "cô", "cook", "coco"),
        listOf("co", "cô", "cook", "côco"),
        listOf("sh", "sho", "shop", "shsh"),
        listOf("ph", "phe", "phệ", "phph"),
        listOf("ke", "kê", "kêu", "keke"),
        listOf("de", "des", "design", "dede"),
        listOf("de", "des", "design", "desigdesig"),
        listOf("desig", "desig", "design", "desigdesig"),
        listOf("mu", "mus", "muse", "mumu"),
    )
    for ((prev, pend, cur, tail) in r5DupFamilies) {
        for (ctxLen in listOf(0, 10, 63, 64, 65, 66, 100, 500)) {
            val ctx = "x".repeat(ctxLen)
            val narrow = EditorCompat.judgeEcho(
                (ctx + prev).takeLast(65), prev, pend, cur,
                (ctx + tail).takeLast(65), 65,
            )
            check(
                "r5-f1-narrow-$tail-$ctxLen",
                narrow.verdict == discarded &&
                    narrow.staleInEditor == tail &&
                    rewriteResult(
                        ctx, ctx + tail,
                        narrow.staleInEditor, cur,
                    ) == ctx + cur,
                "$narrow",
            )
            val wideWin = ctxLen + tail.length + 16
            val wide = EditorCompat.judgeEcho(
                (ctx + prev).takeLast(65), prev, pend, cur,
                ctx + tail, wideWin, beforeWindow = 65,
            )
            check(
                "r5-f1-wide-$tail-$ctxLen",
                wide.verdict == discarded &&
                    wide.staleInEditor == tail,
                "$wide",
            )
        }
    }
    // F2 stale an ngu canh bien 65/66 wide + caller khai
    // sai beforeWindow: stale dung, khong xcoco/x/
    // xtiếngtiếng.
    val r5ctx65 = "x".repeat(65)
    for ((prev, pend, cur, tail) in listOf(
        listOf("co", "cô", "cook", "coco"),
        listOf("co", "cô", "cook", ""),
        listOf("ti", "tiê", "tiếng", "tiếngtiếng"),
    )) {
        val before66 = (r5ctx65 + prev).takeLast(66)
        val wide = EditorCompat.judgeEcho(
            before66, prev, pend, cur, r5ctx65 + tail,
            r5ctx65.length + tail.length + 16,
            beforeWindow = 66,
        )
        check(
            "r5-f2-wide-$cur-$tail",
            wide.verdict == discarded &&
                wide.staleInEditor == tail,
            "$wide",
        )
        // Vong 7 F1: khai beforeWindow lech bien 1
        // (capture 66 khai 67) rescue con dung; khai
        // thieu/rong han (mac dinh cua so wide) thi anh
        // truoc chua bao hoa xa bien, generic exact
        // thang tuyet doi stale x + tail.
        val wideKhai67 = EditorCompat.judgeEcho(
            before66, prev, pend, cur, r5ctx65 + tail,
            r5ctx65.length + tail.length + 16,
            beforeWindow = 67,
        )
        check(
            "r7-f1-rescue-khai67-$cur-$tail",
            wideKhai67.verdict == discarded &&
                wideKhai67.staleInEditor == tail,
            "$wideKhai67",
        )
        val wideNoBefore = EditorCompat.judgeEcho(
            before66, prev, pend, cur, r5ctx65 + tail,
            r5ctx65.length + tail.length + 16,
        )
        check(
            "r7-f1-generic-nobefore-$cur-$tail",
            wideNoBefore.verdict == discarded &&
                wideNoBefore.staleInEditor == "x" + tail,
            "$wideNoBefore",
        )
    }
    // Generic fallback capture bao hoa: chen chu la khong
    // co ung vien stage thi UNKNOWN, khong an ngu canh;
    // ngu canh biet tron thi generic van dung.
    val r5genericSat = EditorCompat.judgeEcho(
        ("x".repeat(100) + "co").takeLast(65),
        "co", "cô", "cook",
        "x".repeat(100) + "xyzcook",
        100 + 7 + 16, beforeWindow = 65,
    )
    check(
        "r5-generic-saturated-unknown",
        r5genericSat.verdict == unknown, "$r5genericSat",
    )
    val r5genericComplete = EditorCompat.judgeTransformSnapshot(
        "ctx co", "co", "cook", "ctx xyzcook", 65,
        synchronous = true,
    )
    check(
        "r5-generic-complete",
        r5genericComplete.verdict == discarded &&
            r5genericComplete.staleInEditor == "xyzcook",
        "$r5genericComplete",
    )
    // F3 lap thuan wide doan sai: mo ho that UNKNOWN ca
    // sau widen, moi duoi c/cc/rong, ctx c66/c500.
    for (ctxLen in listOf(66, 500)) {
        val ctx = "c".repeat(ctxLen)
        for (tail in listOf("c", "cc", "")) {
            for (prev in listOf("", "c")) {
                val narrow = EditorCompat.judgeEcho(
                    (ctx + prev).takeLast(65), prev, "c", "c",
                    (ctx + tail).takeLast(65), 65,
                )
                check(
                    "r5-f3-narrow-$ctxLen-$tail-$prev",
                    narrow.verdict == unknown, "$narrow",
                )
                val wide = EditorCompat.judgeEcho(
                    (ctx + prev).takeLast(65), prev, "c", "c",
                    ctx + tail, ctxLen + tail.length + 16,
                    beforeWindow = 65,
                )
                check(
                    "r5-f3-wide-$ctxLen-$tail-$prev",
                    wide.verdict == unknown, "$wide",
                )
            }
        }
    }
    // F4 probe append proven: week we->wee ctx meo lap
    // cat66 tail ư judge sync win67 stale ư, khong an
    // "o meo ư"; co va khong lich su stage.
    val r5ctxMeo = "meo ".repeat(40)
    val r5weekHistory = listOf(
        EditorCompat.EchoStage("w", "ư"),
        EditorCompat.EchoStage("we", "we"),
        EditorCompat.EchoStage("wee", "wee"),
    )
    for (history in listOf(
        emptyList(), r5weekHistory,
    )) {
        val judged = EditorCompat.judgeTransformSnapshot(
            (r5ctxMeo + "we").takeLast(68), "we", "wee",
            (r5ctxMeo + "ư").takeLast(67), 67,
            synchronous = true, stageHistory = history,
        )
        check(
            "r5-f4-week-sync-${history.size}",
            judged.verdict == discarded &&
                judged.staleInEditor == "ư",
            "$judged",
        )
        val echo = EditorCompat.judgeEcho(
            (r5ctxMeo + "we").takeLast(66), "we", "wee",
            "wee", r5ctxMeo + "ư",
            r5ctxMeo.length + 17, beforeWindow = 66,
            stageHistory = history,
        )
        check(
            "r5-f4-week-echo-wide-${history.size}",
            echo.verdict == discarded &&
                echo.staleInEditor == "ư" &&
                rewriteResult(
                    r5ctxMeo, r5ctxMeo + "ư",
                    echo.staleInEditor, "wee",
                ) == r5ctxMeo + "wee",
            "$echo",
        )
    }
    // Probe sessionProven judgeSnapshot lich su stage:
    // append wee ket ư ra DISCARDED stale ư ngay dong bo.
    val r5probe = EditorCompat.ComposingProbe()
    r5probe.shouldProbe("", "a")
    r5probe.judgeSnapshot("", "a", "ctx", "ctxa", 68)
    r5probe.shouldProbe("a", "á")
    r5probe.judgeSnapshot("a", "á", "ctxa", "ctxá", 68)
    check("r5-f4-probe-proven", r5probe.sessionProven)
    val r5probeJudged = r5probe.judgeSnapshot(
        "we", "wee", (r5ctxMeo + "we").takeLast(68),
        (r5ctxMeo + "ư").takeLast(67), 67,
        stageHistory = r5weekHistory,
    )
    check(
        "r5-f4-probe-week",
        r5probeJudged.verdict == discarded &&
            r5probeJudged.staleInEditor == "ư",
        "$r5probeJudged",
    )
    // F5 backspace/token48-65 stale khong an x: wipe/
    // stuck-pending/honored/duplicate previous+previous
    // ctx500 narrow/wide.
    for (tokLen in listOf(48, 55, 65)) {
        val raw = "tieengs" + "a".repeat(tokLen - 7)
        val cur = TelexEngine.compose(raw)
        val prev = TelexEngine.compose(raw.dropLast(1))
        val pend = TelexEngine.compose("tieengs")
        val history = (1..raw.length).map {
            EditorCompat.EchoStage(
                raw.take(it), TelexEngine.compose(raw.take(it)),
            )
        }
        val ctx = "x".repeat(500)
        for ((kind, tail) in listOf(
            "wipe" to "",
            "stuck" to pend,
            "honored" to cur,
            "prevprev" to (prev + prev),
        )) {
            val narrow = EditorCompat.judgeEcho(
                (ctx + prev).takeLast(65), prev, pend, cur,
                (ctx + tail).takeLast(65), 65,
                stageHistory = history,
            )
            // prevprev token dai narrow: a-run lam nhieu
            // do dai stale cung khop cat cua so hep, mo ho
            // that UNKNOWN chap nhan; wide phai dung tuyet
            // doi o duoi.
            val narrowOk = if (kind == "honored") {
                narrow.verdict == honored
            } else if (kind == "prevprev") {
                narrow.verdict == unknown ||
                    (narrow.verdict == discarded &&
                        narrow.staleInEditor == tail)
            } else {
                narrow.verdict == discarded &&
                    narrow.staleInEditor == tail
            }
            check(
                "r5-f5-token$tokLen-$kind-narrow",
                narrowOk, "$narrow",
            )
            val wide = EditorCompat.judgeEcho(
                (ctx + prev).takeLast(65), prev, pend, cur,
                ctx + tail, ctx.length + tail.length + 16,
                beforeWindow = 65, stageHistory = history,
            )
            val wideOk = if (kind == "honored") {
                wide.verdict == honored
            } else {
                wide.verdict == discarded &&
                    wide.staleInEditor == tail &&
                    rewriteResult(
                        ctx, ctx + tail,
                        wide.staleInEditor, cur,
                    ) == ctx + cur
            }
            check(
                "r5-f5-token$tokLen-$kind-wide",
                wideOk, "$wide",
            )
        }
        // Backspace: current ngan hon sau xoa, editor ket
        // o dang truoc xoa (prev) hoac wipe, ctx x100.
        val bsCur = TelexEngine.compose(raw.dropLast(2))
        val bsCtx = "x".repeat(100)
        for ((kind, tail) in listOf(
            "stuck-prev" to prev,
            "wipe" to "",
            "honored" to bsCur,
        )) {
            val judged = EditorCompat.judgeEcho(
                (bsCtx + prev).takeLast(65), prev, pend,
                bsCur, bsCtx + tail,
                bsCtx.length + tail.length + 16,
                beforeWindow = 65, stageHistory = history,
            )
            val ok = if (kind == "honored") {
                judged.verdict == honored
            } else {
                judged.verdict == discarded &&
                    judged.staleInEditor == tail
            }
            check(
                "r5-f5-backspace$tokLen-$kind", ok, "$judged",
            )
        }
    }
    // F5 perf judgeEcho tieengs+a41 raw48 lich su day du:
    // ban vong 4 ~283-370ms JVM, vong 5 muc tieu <50ms
    // trung binh sau warmup (in so lieu that).
    run {
        val raw = "tieengs" + "a".repeat(41)
        val history = (1..raw.length).map {
            EditorCompat.EchoStage(
                raw.take(it), TelexEngine.compose(raw.take(it)),
            )
        }
        val cur = TelexEngine.compose(raw)
        val prev = TelexEngine.compose(raw.dropLast(1))
        val pend = TelexEngine.compose("tieengs")
        val ctx = "x".repeat(100)
        val before = (ctx + prev).takeLast(65)
        val after = (ctx + cur).takeLast(65)
        repeat(3) {
            EditorCompat.judgeEcho(
                before, prev, pend, cur, after, 65,
                stageHistory = history,
            )
        }
        val t0 = System.nanoTime()
        var last: EditorCompat.TransformJudgement? = null
        repeat(20) {
            last = EditorCompat.judgeEcho(
                before, prev, pend, cur, after, 65,
                stageHistory = history,
            )
        }
        val avgMs = (System.nanoTime() - t0) / 1e6 / 20
        println("R5 perf judgeEcho raw48 avgMs=$avgMs")
        check(
            "r5-f5-perf-raw48",
            avgMs < 50.0 && last?.verdict == honored,
            "avgMs=$avgMs last=$last",
        )
    }

    // ---- Vong 6 FAIL: EXPANDED 1 ky tu thang generic ----
    // Ca nguyen van tester vong 6: ctx0 prev=co pend=cô
    // cur=cook duoi cococo stale o viet-lai cococcook,
    // zcook/xyzcook stale k; pheejpheej stale j;
    // dradram/drdrdr stale m/r. Generic exact (ngu canh
    // biet tron + anh sau chua bao hoa) phai thang
    // EXPANDED ngan, stale la toan bo duoi.
    val r6Verbatim = listOf(
        listOf("co", "cô", "cook", "cococo"),
        listOf("co", "cô", "cook", "zcook"),
        listOf("co", "cô", "cook", "xyzcook"),
        listOf("ph", "p", "phệ", "pheejpheej"),
        listOf("phê", "phe", "phệ", "pheejpheej"),
        listOf("dr", "d", "drama", "dradram"),
        listOf("dr", "d", "drama", "drdrdr"),
        listOf("dra", "dr", "drama", "dradram"),
        listOf("dra", "dr", "drama", "drdrdr"),
    )
    for ((prev, pend, cur, tail) in r6Verbatim) {
        for (ctx in listOf("", "ab ", "x".repeat(10))) {
            val judged = EditorCompat.judgeEcho(
                ctx + prev, prev, pend, cur, ctx + tail, 65,
            )
            check(
                "r6-verbatim-$tail-ctx${ctx.length}",
                judged.verdict == discarded &&
                    judged.staleInEditor == tail &&
                    rewriteResult(
                        ctx, ctx + tail,
                        judged.staleInEditor, cur,
                    ) == ctx + cur,
                "$judged",
            )
        }
    }
    // Probe proven ctx0 prev=co cur=cô duoi zcô/cococo
    // stale ô/o: probe dong bo cung generic exact.
    for (tail in listOf("zcô", "cococo")) {
        val sync = EditorCompat.judgeTransformSnapshot(
            "co", "co", "cô", tail, 65, synchronous = true,
        )
        check(
            "r6-probe-sync-$tail",
            sync.verdict == discarded &&
                sync.staleInEditor == tail,
            "$sync",
        )
        val probe6 = EditorCompat.ComposingProbe()
        probe6.shouldProbe("", "a")
        probe6.judgeSnapshot("", "a", "ctx", "ctxa", 68)
        probe6.shouldProbe("a", "á")
        probe6.judgeSnapshot("a", "á", "ctxa", "ctxá", 68)
        check("r6-probe-proven-$tail", probe6.sessionProven)
        probe6.shouldProbe("co", "cô")
        val judged = probe6.judgeSnapshot(
            "co", "cô", "co", tail, 65,
        )
        check(
            "r6-probe-proven-judge-$tail",
            judged.verdict == discarded &&
                judged.staleInEditor == tail,
            "$judged",
        )
    }
    // Generic bao hoa khong doan: ctx x63 pend=c cur=cook
    // duoi xyz narrow65 stale yz thua x -> UNKNOWN, widen
    // phan biet stale xyz. Cung ho ctx x60 duoi xyzcook
    // narrow65 (generic yzcook) va ctx0 duoi zcook cua so
    // hep 5 (EXPANDED k) -> UNKNOWN, widen exact.
    val r6xyzNarrow = EditorCompat.judgeEcho(
        "x".repeat(63), "", "c", "cook",
        ("x".repeat(63) + "xyz").takeLast(65), 65,
    )
    check(
        "r6-xyz-x63-narrow-unknown",
        r6xyzNarrow.verdict == unknown, "$r6xyzNarrow",
    )
    val r6xyzWide = EditorCompat.judgeEcho(
        "x".repeat(63), "", "c", "cook",
        "x".repeat(63) + "xyz", 130, beforeWindow = 65,
    )
    check(
        "r6-xyz-x63-wide",
        r6xyzWide.verdict == discarded &&
            r6xyzWide.staleInEditor == "xyz",
        "$r6xyzWide",
    )
    val r6xyzCookNarrow = EditorCompat.judgeEcho(
        "x".repeat(60), "", "c", "cook",
        ("x".repeat(60) + "xyzcook").takeLast(65), 65,
    )
    check(
        "r6-xyzcook-x60-narrow-unknown",
        r6xyzCookNarrow.verdict == unknown,
        "$r6xyzCookNarrow",
    )
    val r6xyzCookWide = EditorCompat.judgeEcho(
        "x".repeat(60), "", "c", "cook",
        "x".repeat(60) + "xyzcook", 130,
        beforeWindow = 65,
    )
    check(
        "r6-xyzcook-x60-wide",
        r6xyzCookWide.verdict == discarded &&
            r6xyzCookWide.staleInEditor == "xyzcook",
        "$r6xyzCookWide",
    )
    val r6zcookSat = EditorCompat.judgeEcho(
        "co", "co", "cô", "cook", "zcook", 5,
    )
    check(
        "r6-zcook-saturated-unknown",
        r6zcookSat.verdict == unknown, "$r6zcookSat",
    )
    // UNKNOWN phan biet duoc wide x63/100/500: triple
    // cococo/cookcookcook/drdrdr/shshsh, duplicate raw
    // pheejpheej, stage+stage dradram (pend dr), duoi
    // cocô (pend c) ctx100/500. Narrow exact hoac
    // UNKNOWN, khong bao gio stale sai; wide exact.
    val r6Families = listOf(
        listOf("co", "cô", "cook", "cococo"),
        listOf("co", "cô", "cook", "cookcookcook"),
        listOf("dram", "dra", "drama", "drdrdr"),
        listOf("sho", "sh", "shop", "shshsh"),
        listOf("phê", "phe", "phệ", "pheejpheej"),
        listOf("dra", "dr", "drama", "dradram"),
        listOf("dram", "dra", "drama", "dradram"),
        listOf("co", "c", "cook", "cocô"),
        listOf("co", "cô", "cook", "cocô"),
        // Triple dang raw collapse chu doi.
        listOf("desig", "d", "design", "dessigndessign"),
        listOf(
            "desig", "d", "design",
            "dessigndessigndessign",
        ),
        listOf("mus", "m", "muse", "mussemusse"),
        listOf("mus", "m", "muse", "mussemussemusse"),
    )
    for ((prev, pend, cur, tail) in r6Families) {
        for (ctxLen in listOf(
            0, 1, 2, 3, 7, 8, 10, 60, 61, 62, 63, 64, 65,
            66, 100, 500,
        )) {
            val ctx = "x".repeat(ctxLen)
            val narrow = EditorCompat.judgeEcho(
                (ctx + prev).takeLast(65), prev, pend, cur,
                (ctx + tail).takeLast(65), 65,
            )
            val unsaturated = ctxLen + prev.length < 65 &&
                ctxLen + tail.length < 65
            val narrowOk = if (unsaturated) {
                narrow.verdict == discarded &&
                    narrow.staleInEditor == tail
            } else {
                narrow.verdict == unknown ||
                    (narrow.verdict == discarded &&
                        narrow.staleInEditor == tail &&
                        rewriteResult(
                            ctx, ctx + tail,
                            narrow.staleInEditor, cur,
                        ) == ctx + cur)
            }
            check(
                "r6-family-narrow-$tail-$ctxLen",
                narrowOk, "$narrow",
            )
            val wide = EditorCompat.judgeEcho(
                (ctx + prev).takeLast(65), prev, pend, cur,
                ctx + tail, ctxLen + tail.length + 16,
                beforeWindow = 65,
            )
            check(
                "r6-family-wide-$tail-$ctxLen",
                wide.verdict == discarded &&
                    wide.staleInEditor == tail &&
                    rewriteResult(
                        ctx, ctx + tail,
                        wide.staleInEditor, cur,
                    ) == ctx + cur,
                "$wide",
            )
        }
    }
    // Lich su stage that (Service) cung wide exact
    // stage+pending/duplicate raw ctx100.
    val r6HistoryFamilies = listOf(
        Triple(
            listOf("co", "c", "cook", "cocô"),
            listOf("c", "co", "coo", "cook"),
            listOf("c", "co", "cô", "cook"),
        ),
        Triple(
            listOf("dra", "dr", "drama", "dradram"),
            listOf("d", "dr", "dra", "dram", "drama"),
            listOf("d", "dr", "dra", "dram", "drama"),
        ),
        Triple(
            listOf("phê", "phe", "phệ", "pheejpheej"),
            listOf("p", "ph", "phe", "phee", "pheej"),
            listOf("p", "ph", "phe", "phê", "phệ"),
        ),
    )
    for ((family, raws, composedStages) in
        r6HistoryFamilies) {
        val (prev, pend, cur, tail) = family
        val history = raws.zip(composedStages).map {
            EditorCompat.EchoStage(it.first, it.second)
        }
        val ctx = "x".repeat(100)
        val wide = EditorCompat.judgeEcho(
            (ctx + prev).takeLast(65), prev, pend, cur,
            ctx + tail, ctx.length + tail.length + 16,
            beforeWindow = 65, stageHistory = history,
        )
        check(
            "r6-history-wide-$tail",
            wide.verdict == discarded &&
                wide.staleInEditor == tail,
            "$wide",
        )
    }
    // Sweep ngu canh 0..500 ho cook: triple/duplicate/
    // stage+pending narrow khong sai + wide exact;
    // generic chen chu xyzcook chi exact khi ngu canh
    // biet tron (ctx < 63), capture bao hoa UNKNOWN
    // khong doan stale ngan.
    var r6SweepUnknown = 0
    var r6SweepTotal = 0
    for (len in 0..500) {
        val ctx = "x".repeat(len)
        for (tail in listOf(
            "cococo", "cookcookcook", "cocô", "xyzcook",
        )) {
            r6SweepTotal++
            val narrow = EditorCompat.judgeEcho(
                (ctx + "co").takeLast(65), "co", "cô",
                "cook", (ctx + tail).takeLast(65), 65,
            )
            val narrowOk = narrow.verdict == unknown ||
                (narrow.verdict == discarded &&
                    narrow.staleInEditor == tail &&
                    rewriteResult(
                        ctx, ctx + tail,
                        narrow.staleInEditor, "cook",
                    ) == ctx + "cook")
            if (narrow.verdict == unknown) r6SweepUnknown++
            check(
                "r6-sweep-narrow-$tail-$len", narrowOk,
                "$narrow",
            )
            val wide = EditorCompat.judgeEcho(
                (ctx + "co").takeLast(65), "co", "cô",
                "cook", ctx + tail,
                len + tail.length + 16, beforeWindow = 65,
            )
            val wideOk = if (tail == "xyzcook" &&
                len >= 63
            ) {
                wide.verdict == unknown ||
                    (wide.verdict == discarded &&
                        wide.staleInEditor == tail)
            } else {
                wide.verdict == discarded &&
                    wide.staleInEditor == tail &&
                    rewriteResult(
                        ctx, ctx + tail,
                        wide.staleInEditor, "cook",
                    ) == ctx + "cook"
            }
            check(
                "r6-sweep-wide-$tail-$len", wideOk, "$wide",
            )
        }
    }
    println(
        "R6 cook sweep narrow unknown=" +
            "$r6SweepUnknown/$r6SweepTotal wide exact " +
            "tru xyzcook capture bao hoa",
    )
    // Perf triple wide ctx500: candidate triple/stage
    // khong no to hop tren duong echo.
    run {
        val ctx = "x".repeat(500)
        val before = (ctx + "co").takeLast(65)
        val after = ctx + "cookcookcook"
        repeat(3) {
            EditorCompat.judgeEcho(
                before, "co", "cô", "cook", after,
                ctx.length + 28, beforeWindow = 65,
            )
        }
        val t0 = System.nanoTime()
        var last: EditorCompat.TransformJudgement? = null
        repeat(50) {
            last = EditorCompat.judgeEcho(
                before, "co", "cô", "cook", after,
                ctx.length + 28, beforeWindow = 65,
            )
        }
        val avgMs = (System.nanoTime() - t0) / 1e6 / 50
        println("R6 perf judgeEcho triple-wide avgMs=$avgMs")
        check(
            "r6-perf-triple-wide",
            avgMs < 50.0 && last?.verdict == discarded &&
                last?.staleInEditor == "cookcookcook",
            "avgMs=$avgMs last=$last",
        )
    }

    // ---- Vong 7 FAIL1: rescue EXPANDED thang generic ----
    // Ca nguyen van: ctx x8 prev=co pend=cô cur=cook
    // before=xxxxxxxxco after=xxxxxxxxxcoco stale coco
    // thua x, dung xcoco; ctx7 dung, ctx8/10/60 sai.
    // Rescue chi khi capture bao hoa that/bien khai sai
    // 1 (capture66 khai67), generic exact thang tuyet
    // doi khi before chua bao hoa xa bien.
    val r7F1Families = listOf(
        listOf("co", "cô", "cook", "xcoco"),
        listOf("dr", "dra", "drama", "xdrdr"),
        listOf("sh", "sho", "shop", "xshsh"),
        listOf("phê", "phe", "phệ", "xpheejpheej"),
        listOf("co", "cô", "cook", "acoco"),
    )
    for ((prev, pend, cur, tail) in r7F1Families) {
        for (ctxLen in listOf(0, 7, 8, 10, 60, 100, 500)) {
            val ctx = "x".repeat(ctxLen)
            val judged = EditorCompat.judgeEcho(
                ctx + prev, prev, pend, cur, ctx + tail,
                ctxLen + tail.length + 16,
            )
            check(
                "r7-f1-$tail-ctx$ctxLen",
                judged.verdict == discarded &&
                    judged.staleInEditor == tail &&
                    rewriteResult(
                        ctx, ctx + tail,
                        judged.staleInEditor, cur,
                    ) == ctx + cur,
                "$judged",
            )
        }
    }
    // Sweep ctx 0..500 ho xcoco ngu canh biet tron:
    // generic exact moi do dai, khong rescue an x.
    for (len in 0..500) {
        val ctx = "x".repeat(len)
        val judged = EditorCompat.judgeEcho(
            ctx + "co", "co", "cô", "cook", ctx + "xcoco",
            len + 21,
        )
        check(
            "r7-f1-sweep-xcoco-$len",
            judged.verdict == discarded &&
                judged.staleInEditor == "xcoco",
            "$judged",
        )
    }
    // Probe dong bo tuong tu: prev co cur cô duoi
    // xcoco/xcôcô ctx x8 stale nguyen duoi.
    for (tail in listOf("xcoco", "xcôcô")) {
        val ctx = "x".repeat(8)
        val sync = EditorCompat.judgeTransformSnapshot(
            ctx + "co", "co", "cô", ctx + tail, 500,
            synchronous = true,
        )
        check(
            "r7-f1-probe-sync-$tail",
            sync.verdict == discarded &&
                sync.staleInEditor == tail,
            "$sync",
        )
    }
    // Bien khai sai dung 1 moi rescue: capture66 khai67
    // stale coco, khai68 (lech 2) generic xcoco thang.
    run {
        val ctx65 = "x".repeat(65)
        val before66 = (ctx65 + "co").takeLast(66)
        val khai68 = EditorCompat.judgeEcho(
            before66, "co", "cô", "cook", ctx65 + "coco",
            ctx65.length + 20, beforeWindow = 68,
        )
        check(
            "r7-f1-khai68-generic",
            khai68.verdict == discarded &&
                khai68.staleInEditor == "xcoco",
            "$khai68",
        )
    }

    // ---- Vong 7 FAIL2: tran stale 3*dang chan generic
    // exact + quadruple. Generic exact chua bao hoa bo
    // tran; candidate lap tong quat moi so lan.
    val r7F2Verbatim = listOf(
        listOf("co", "cô", "cook", "cook".repeat(4)),
        listOf("sho", "sh", "shop", "shop".repeat(4)),
        listOf("phê", "phe", "phệ", "pheej".repeat(4)),
        listOf(
            "desig", "d", "design", "dessign".repeat(4),
        ),
        listOf("mus", "m", "muse", "musse".repeat(4)),
        listOf("co", "cô", "cook", "z".repeat(16) + "cook"),
        listOf("co", "cô", "cook", "xyz".repeat(6) + "cook"),
    )
    for ((prev, pend, cur, tail) in r7F2Verbatim) {
        val judged = EditorCompat.judgeEcho(
            prev, prev, pend, cur, tail, 500,
        )
        check(
            "r7-f2-ctx0-$tail",
            judged.verdict == discarded &&
                judged.staleInEditor == tail,
            "$judged",
        )
    }
    // Generic dai sweep: z*n + cook ctx0 moi n, bo tran.
    for (n in 0..40) {
        val tail = "z".repeat(n) + "cook"
        val judged = EditorCompat.judgeEcho(
            "co", "co", "cô", "cook", tail, 500,
        )
        val ok = if (tail == "cook") {
            judged.verdict == honored
        } else {
            judged.verdict == discarded &&
                judged.staleInEditor == tail
        }
        check("r7-f2-generic-z$n", ok, "$judged")
    }
    // Lap moi so lan wide capture bao hoa: co/dr/cook/
    // pheej x2..x8 ctx100/500 stale nguyen duoi lap.
    val r7RepeatFamilies = listOf(
        listOf("co", "cô", "cook", "co"),
        listOf("dr", "dra", "drama", "dr"),
        listOf("co", "cô", "cook", "cook"),
        listOf("phê", "phe", "phệ", "pheej"),
    )
    for ((prev, pend, cur, chunk) in r7RepeatFamilies) {
        for (k in 2..8) {
            val tail = chunk.repeat(k)
            for (ctxLen in listOf(100, 500)) {
                val ctx = "x".repeat(ctxLen)
                val wide = EditorCompat.judgeEcho(
                    (ctx + prev).takeLast(65), prev, pend,
                    cur, ctx + tail,
                    ctxLen + tail.length + 16,
                    beforeWindow = 65,
                )
                check(
                    "r7-f2-repeat-$chunk-x$k-ctx$ctxLen",
                    wide.verdict == discarded &&
                        wide.staleInEditor == tail &&
                        rewriteResult(
                            ctx, ctx + tail,
                            wide.staleInEditor, cur,
                        ) == ctx + cur,
                    "$wide",
                )
            }
        }
    }
    // Narrow quadruple: UNKNOWN hoac stale dung, khong
    // bao gio stale sai (sweep ctx).
    for (len in 0..500 step 7) {
        val ctx = "x".repeat(len)
        for (tail in listOf("cocococo", "cook".repeat(4))) {
            val narrow = EditorCompat.judgeEcho(
                (ctx + "co").takeLast(65), "co", "cô",
                "cook", (ctx + tail).takeLast(65), 65,
            )
            check(
                "r7-f2-narrow-$tail-$len",
                narrow.verdict == unknown ||
                    (narrow.verdict == discarded &&
                        narrow.staleInEditor == tail),
                "$narrow",
            )
        }
    }

    // ---- Vong 7 FAIL3: ghep 3 doan stage hon hop wide
    // UNKNOWN. Candidate ghep doan stage tong quat
    // (DP >=3 doan tren duoi anh sau, guard perf).
    val r7F3Families = listOf(
        listOf("co", "cô", "cook", "cookcocook"),
        listOf("co", "cô", "cook", "cocookco"),
        listOf("dr", "dra", "drama", "dramadrdrama"),
        listOf("ph", "phe", "phệ", "phệphphệ"),
        listOf("ke", "kê", "kêu", "kêukekêu"),
        listOf("de", "des", "design", "designdedesign"),
        listOf("mu", "mus", "muse", "musemumuse"),
        // Tong quat hon 3 doan: 4 doan hon hop wide.
        listOf("co", "cô", "cook", "cookcocookcook"),
    )
    for ((prev, pend, cur, tail) in r7F3Families) {
        val ctx0 = EditorCompat.judgeEcho(
            prev, prev, pend, cur, tail, 500,
        )
        check(
            "r7-f3-ctx0-$tail",
            ctx0.verdict == discarded &&
                ctx0.staleInEditor == tail,
            "$ctx0",
        )
        for (ctxLen in listOf(100, 500)) {
            val ctx = "x".repeat(ctxLen)
            val wide = EditorCompat.judgeEcho(
                (ctx + prev).takeLast(65), prev, pend, cur,
                ctx + tail, ctxLen + tail.length + 16,
                beforeWindow = 65,
            )
            check(
                "r7-f3-wide-$tail-ctx$ctxLen",
                wide.verdict == discarded &&
                    wide.staleInEditor == tail &&
                    rewriteResult(
                        ctx, ctx + tail,
                        wide.staleInEditor, cur,
                    ) == ctx + cur,
                "$wide",
            )
        }
    }
    // Sweep ctx 0..500 ghep doan cookcocook wide exact
    // moi do dai (generic khi biet tron, candidate doan
    // khi capture bao hoa).
    for (len in 0..500) {
        val ctx = "x".repeat(len)
        val wide = EditorCompat.judgeEcho(
            (ctx + "co").takeLast(65), "co", "cô", "cook",
            ctx + "cookcocook", len + 26, beforeWindow = 65,
        )
        check(
            "r7-f3-sweep-cookcocook-$len",
            wide.verdict == discarded &&
                wide.staleInEditor == "cookcocook",
            "$wide",
        )
    }
    // Perf token65 lich su day du + ghep doan wide
    // ctx500: trung binh sau warmup < 50ms.
    run {
        val raw = "tieengs" + "a".repeat(58)
        val history = (1..raw.length).map {
            EditorCompat.EchoStage(
                raw.take(it), TelexEngine.compose(raw.take(it)),
            )
        }
        val cur = TelexEngine.compose(raw)
        val prev = TelexEngine.compose(raw.dropLast(1))
        val pend = TelexEngine.compose("tieengs")
        val ctx = "x".repeat(100)
        val before = (ctx + prev).takeLast(65)
        val after = (ctx + cur).takeLast(65)
        repeat(3) {
            EditorCompat.judgeEcho(
                before, prev, pend, cur, after, 65,
                stageHistory = history,
            )
        }
        val t0 = System.nanoTime()
        var last: EditorCompat.TransformJudgement? = null
        repeat(20) {
            last = EditorCompat.judgeEcho(
                before, prev, pend, cur, after, 65,
                stageHistory = history,
            )
        }
        val avgMs = (System.nanoTime() - t0) / 1e6 / 20
        println(
            "R7 perf judgeEcho token65 avgMs=$avgMs " +
                "verdict=${last?.verdict}",
        )
        check("r7-perf-token65", avgMs < 50.0, "avgMs=$avgMs")
    }
    run {
        val ctx = "x".repeat(500)
        val before = (ctx + "co").takeLast(65)
        val after = ctx + "cookcocook"
        repeat(3) {
            EditorCompat.judgeEcho(
                before, "co", "cô", "cook", after,
                ctx.length + 26, beforeWindow = 65,
            )
        }
        val t0 = System.nanoTime()
        var last: EditorCompat.TransformJudgement? = null
        repeat(50) {
            last = EditorCompat.judgeEcho(
                before, "co", "cô", "cook", after,
                ctx.length + 26, beforeWindow = 65,
            )
        }
        val avgMs = (System.nanoTime() - t0) / 1e6 / 50
        println("R7 perf judgeEcho segment-wide avgMs=$avgMs")
        check(
            "r7-perf-segment-wide",
            avgMs < 50.0 && last?.verdict == discarded &&
                last?.staleInEditor == "cookcocook",
            "avgMs=$avgMs last=$last",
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
        "pheej" to "phệ", "keue" to "keue",
        "dessign" to "design", "musse" to "musse",
        "dajaaaaa" to "dạaaaaa", "doajaaa" to "doạaaa",
        "welcome" to "welcome", "happy" to "happy",
        "database" to "database", "afuck" to "afuck",
        "chaack" to "chaack", "phaack" to "phaack",
        "gieeck" to "gieeck", "daad" to "daad",
        "deed" to "deed", "dood" to "dood",
        "dad" to "dad", "ddaa" to "đâ", "daads" to "daads",
        "indeed" to "indeed", "week" to "week", "we" to "we",
        "way" to "way", "wey" to "wey",
        "office" to "office", "coffee" to "coffee",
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
            listOf("w", "we", "wee", "week"),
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
