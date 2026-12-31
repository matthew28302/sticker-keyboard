import com.meowlish.stickerkeyboard.DeterministicEditor
import com.meowlish.stickerkeyboard.telex.TelexEngine
import java.text.Normalizer

/**
 * Harness v7.5: loi may that whatsapp -> wwh (video
 * 31/12/2026). Rewrite modifier o dau token co tien to
 * chung rong (u+horn -> wh): commit partial bi cat con
 * "w", khong doc duoc con tro tuyet doi o van ban dai,
 * classify cu cham COMMIT_SWALLOWED (endsWith tien to
 * rong luon dung) roi repair chen lai tron "wh" thanh
 * "wwh". Kiem ca ho modifier/dau, NFC/NFD, append/
 * delete/replace partial, false/throw, trung gian tung
 * phim whatsapp/cook/drama/shop + doan Anh-Viet, corpus
 * basic 0 fail.
 */

private var passed = 0
private var failed = 0

private fun check(name: String, cond: Boolean, detail: String = "") {
    if (cond) passed++ else {
        failed++
        println("FAIL $name $detail")
    }
}

private fun nfc(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFC)

private fun nfd(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD)

private fun checkEq(name: String, actual: String, expected: String) =
    check(
        name, nfc(actual) == nfc(expected),
        "actual=<$actual> expected=<$expected>",
    )

private val PREFIX =
    "có 1 việc nữa, khi gõ whatsapp. nó bị như video này. "

/**
 * Mo phong dung chuoi Service verifyAndRepairReplace
 * (v7.5 vong 2, tester FAIL classify khong idempotent):
 * classify cua so ngan khong con tro -> mo rong cua so
 * classify lai cung DeterministicEditor (giu verdict dau
 * neu mo rong xau di UNKNOWN) -> classify extracted ->
 * plan -> hoc dang mot lan khi repair that + dich plan
 * -> AP DUNG repair that len text actual raw (delete don
 * vi raw + commit), khong tu dung display dich o nhanh
 * NOT_DONE/DELETE_SWALLOWED nhu harness cu che loi.
 * Tra display cuoi (NFC) sau repair.
 */
private fun simulateReplace(
    old: String,
    new: String,
    actual: String,
    withCursor: Boolean,
    commandFailed: Boolean,
    nfdSnapshot: Boolean = false,
    analyzeBefore: Boolean = false,
): String {
    val det = DeterministicEditor()
    det.seedInitialSelection(PREFIX.length, PREFIX.length)
    det.syncTo(old)
    var op = det.syncTo(new).single()
        as DeterministicEditor.Op.Replace
    if (analyzeBefore) {
        // Service analyzeReplaceBefore hoc dang display cu
        // tu anh chup NFD truoc khi thuc thi Replace.
        op = det.analyzeReplaceBefore(PREFIX + nfd(old), op)
    }
    // Text that trong editor (raw, co the NFD phan display).
    var editorText = if (nfdSnapshot) {
        PREFIX + nfd(actual)
    } else {
        PREFIX + actual
    }
    val expectedPos = det.expectedCursor
    val window = maxOf(
        det.nfdLength(op.newDisplay),
        det.nfdLength(op.oldDisplay) + det.nfdLength(op.text),
    ) + 2
    fun classify(
        snapshot: String,
        cursor: Int,
    ) = det.classifyReplaceReadback(
        snapshot, op,
        actualCursor = cursor,
        expectedCursorPos = expectedPos,
        commandFailed = commandFailed,
        notDonePossible = true,
    )
    // 1. Cua so ngan: co con tro ngay hoac khong.
    var snapshot = editorText.takeLast(window)
    var cursor = if (withCursor) editorText.length else -1
    var verdict = classify(snapshot, cursor)
    // Idempotent: classify lai cung anh chup 2 lan nua
    // phai cung verdict (classify verdict repair khong
    // hoc dang lam dich trang thai).
    check(
        "classify idempotent $old->$new actual=<$actual>",
        classify(snapshot, cursor) == verdict &&
            classify(snapshot, cursor) == verdict,
    )
    // 2. Mo rong cua so khi chua biet con tro (Service
    // v7.5), giu verdict dau neu mo rong xau di UNKNOWN.
    if (!withCursor && verdict !=
        DeterministicEditor.ReadbackVerdict.OK
    ) {
        val expanded = editorText
        val expandedVerdict = classify(expanded, expanded.length)
        if (expandedVerdict !=
            DeterministicEditor.ReadbackVerdict.UNKNOWN ||
            verdict ==
            DeterministicEditor.ReadbackVerdict.UNKNOWN
        ) {
            snapshot = expanded
            cursor = expanded.length
            verdict = expandedVerdict
        }
    }
    // 3. Extracted classify lai (cua so ngan + con tro that).
    val extracted = editorText.takeLast(window)
    val extractedVerdict = classify(extracted, editorText.length)
    if (extractedVerdict ==
        DeterministicEditor.ReadbackVerdict.OK
    ) {
        return nfc(editorText.removePrefix(PREFIX))
    }
    if (extractedVerdict !=
        DeterministicEditor.ReadbackVerdict.UNKNOWN &&
        verdict == DeterministicEditor.ReadbackVerdict.UNKNOWN
    ) {
        snapshot = extracted
        cursor = editorText.length
        verdict = extractedVerdict
    }
    // 4. Plan + hoc dang khi repair that + ap dung that.
    fun applyRepair(deleteCount: Int, text: String): String {
        val kept = editorText.dropLast(
            minOf(deleteCount, editorText.length),
        )
        editorText = kept + text
        return nfc(editorText.removePrefix(PREFIX))
    }
    return when (verdict) {
        DeterministicEditor.ReadbackVerdict.OK ->
            nfc(editorText.removePrefix(PREFIX))
        DeterministicEditor.ReadbackVerdict.PARTIAL -> {
            val rawPlan = det.partialReplaceRepair(
                snapshot, op, cursor, expectedPos, true,
            ) ?: return "PLAN_NULL:$actual"
            // Plan sau classify phai con nguyen (idempotent).
            val planAgain = det.partialReplaceRepair(
                snapshot, op, cursor, expectedPos, true,
            )
            check(
                "plan idempotent $old->$new actual=<$actual>",
                planAgain == rawPlan,
                "plan=$rawPlan again=$planAgain",
            )
            val plan = det.shiftRepairPlan(
                rawPlan,
                det.noteReadbackForm(
                    snapshot, rawPlan.actualDisplay,
                ),
            )
            applyRepair(plan.deleteCount, plan.text)
        }
        DeterministicEditor.ReadbackVerdict
            .COMMIT_SWALLOWED -> {
            det.noteReadbackForm(
                snapshot,
                op.newDisplay.dropLast(op.text.length),
            )
            applyRepair(0, op.text)
        }
        DeterministicEditor.ReadbackVerdict
            .DELETE_SWALLOWED -> {
            val rawPlan = det.deleteSwallowedRepairPlan(
                snapshot, op, expectedPos,
            )
            val plan = det.shiftRepairPlan(
                rawPlan,
                det.noteReadbackForm(
                    snapshot, op.oldDisplay + op.text,
                ),
            )
            applyRepair(plan.deleteCount, op.text)
        }
        DeterministicEditor.ReadbackVerdict.NOT_DONE -> {
            det.noteReadbackForm(snapshot, op.oldDisplay)
            applyRepair(
                det.actualDeletedSuffixLength(snapshot, op),
                op.text,
            )
        }
        else -> "UNKNOWN:$actual"
    }
}

private fun simulateAppendPartial(
    old: String,
    text: String,
    actual: String,
    withCursor: Boolean,
    commandFailed: Boolean = false,
): String {
    val det = DeterministicEditor()
    det.seedInitialSelection(PREFIX.length, PREFIX.length)
    if (old.isNotEmpty()) det.syncTo(old)
    val op = DeterministicEditor.Op.Append(
        text = text,
        oldDisplay = old,
        newDisplay = old + text,
        verifyAlways = true,
    )
    var editorText = PREFIX + actual
    val expected = PREFIX.length + old.length + text.length
    val window = det.nfdLength(text) +
        det.nfdLength(op.newDisplay) +
        det.nfdLength(old) + 2
    fun classify(snapshot: String, cursor: Int) =
        det.classifyAppendReadback(
            snapshot, op,
            actualCursor = cursor,
            expectedCursorPos = expected,
            commandFailed = commandFailed,
            notDonePossible = true,
        )
    var snapshot = editorText.takeLast(window)
    var cursor = if (withCursor) editorText.length else -1
    var verdict = classify(snapshot, cursor)
    check(
        "append classify idempotent $old+$text actual=<$actual>",
        classify(snapshot, cursor) == verdict,
    )
    if (!withCursor && verdict !=
        DeterministicEditor.AppendReadbackVerdict.OK
    ) {
        val expandedVerdict =
            classify(editorText, editorText.length)
        if (expandedVerdict !=
            DeterministicEditor.AppendReadbackVerdict.UNKNOWN ||
            verdict ==
            DeterministicEditor.AppendReadbackVerdict.UNKNOWN
        ) {
            snapshot = editorText
            cursor = editorText.length
            verdict = expandedVerdict
        }
    }
    fun applyRepair(deleteCount: Int, commit: String): String {
        editorText = editorText.dropLast(
            minOf(deleteCount, editorText.length),
        ) + commit
        return nfc(editorText.removePrefix(PREFIX))
    }
    return when (verdict) {
        DeterministicEditor.AppendReadbackVerdict.OK ->
            nfc(editorText.removePrefix(PREFIX))
        DeterministicEditor.AppendReadbackVerdict.PARTIAL -> {
            val rawPlan = det.partialAppendRepair(
                snapshot, op, cursor, expected, true,
            ) ?: return "PLAN_NULL:$actual"
            val plan = det.shiftRepairPlan(
                rawPlan,
                det.noteReadbackForm(
                    snapshot, rawPlan.actualDisplay,
                ),
            )
            applyRepair(plan.deleteCount, plan.text)
        }
        DeterministicEditor.AppendReadbackVerdict.NOT_DONE -> {
            det.noteReadbackForm(snapshot, op.oldDisplay)
            applyRepair(0, text)
        }
        else -> "UNKNOWN:$actual"
    }
}

/** DeleteBefore partial/not-done: chuoi classify + ap dung xoa that. */
private fun simulateDelete(
    tailBefore: String,
    deletedText: String,
    actualTail: String,
    withCursor: Boolean,
    commandFailed: Boolean,
): String {
    val det = DeterministicEditor()
    val cursorBefore = PREFIX.length + tailBefore.length
    det.seedInitialSelection(cursorBefore, cursorBefore)
    val op = DeterministicEditor.Op.DeleteBefore(
        count = deletedText.length,
        deletedText = deletedText,
        tailBefore = tailBefore,
        cursorBefore = cursorBefore,
        cursorAfter = cursorBefore - deletedText.length,
    )
    var editorText = PREFIX + actualTail
    val window = det.nfdLength(tailBefore) +
        det.nfdLength(deletedText) + op.count + 2
    fun classify(snapshot: String, cursor: Int) =
        det.classifyDeleteReadback(
            snapshot, op,
            actualCursor = cursor,
            commandFailed = commandFailed,
            notDonePossible = true,
        )
    var snapshot = editorText.takeLast(window)
    var cursor = if (withCursor) editorText.length else -1
    var verdict = classify(snapshot, cursor)
    check(
        "delete classify idempotent $tailBefore actual=<$actualTail>",
        classify(snapshot, cursor) == verdict,
    )
    if (!withCursor && verdict !=
        DeterministicEditor.DeleteReadbackVerdict.OK
    ) {
        val expandedVerdict =
            classify(editorText, editorText.length)
        if (expandedVerdict !=
            DeterministicEditor.DeleteReadbackVerdict.UNKNOWN ||
            verdict ==
            DeterministicEditor.DeleteReadbackVerdict.UNKNOWN
        ) {
            snapshot = editorText
            cursor = editorText.length
            verdict = expandedVerdict
        }
    }
    return when (verdict) {
        DeterministicEditor.DeleteReadbackVerdict.OK ->
            nfc(editorText.removePrefix(PREFIX))
        DeterministicEditor.DeleteReadbackVerdict.NOT_DONE,
        DeterministicEditor.DeleteReadbackVerdict.PARTIAL -> {
            val repairCount = det.deleteRepairCount(
                op, verdict, cursor,
            )
            det.noteReadbackForm(snapshot, op.tailBefore)
            editorText = editorText.dropLast(
                minOf(repairCount, editorText.length),
            )
            nfc(editorText.removePrefix(PREFIX))
        }
        else -> "UNKNOWN:$actualTail"
    }
}

fun main() {
    // Ho rewrite modifier/dau o dau token (tien to chung
    // rong) + cook (tien to chung c): partial truncated,
    // insert-last, commit swallowed, delete swallowed, OK.
    val families = listOf(
        Triple("ư", "wh", listOf("w", "h", "", "ưwh", "wh")),
        Triple("ă", "awh", listOf("aw", "a", "h", "", "ăawh", "awh")),
        Triple("â", "aah", listOf("aa", "a", "h", "", "âaah", "aah")),
        Triple("ê", "eek", listOf("ee", "e", "k", "", "êeek", "eek")),
        Triple("ô", "ook", listOf("oo", "o", "k", "", "ôook", "ook")),
        Triple("ơ", "owh", listOf("ow", "o", "h", "", "ơowh", "owh")),
        Triple("đ", "ddh", listOf("dd", "d", "h", "", "đddh", "ddh")),
        Triple("ố", "oosh", listOf("oos", "oo", "o", "h", "", "ốoosh", "oosh")),
        Triple("ế", "eesh", listOf("ees", "ee", "e", "h", "", "ếeesh", "eesh")),
        Triple("cô", "cook", listOf("coo", "co", "c", "k", "côook", "cook")),
        Triple("chào", "chaof", listOf("chà", "cha", "ch", "f", "chàof", "chaof")),
    )
    for ((old, new, actuals) in families) {
        for (actual in actuals) {
            for (withCursor in listOf(true, false)) {
                for (failedFlag in listOf(true, false)) {
                    // Delete-swallowed actual = old + tail;
                    // tail suy tu new bo tien to chung.
                    val result = simulateReplace(
                        old, new, actual, withCursor, failedFlag,
                    )
                    checkEq(
                        "replace $old->$new actual=<$actual> " +
                            "cursor=$withCursor fail=$failedFlag",
                        result, new,
                    )
                }
            }
            // Snapshot NFD (editor phan ra) co con tro.
            val resultNfd = simulateReplace(
                old, new, actual,
                withCursor = true, commandFailed = false,
                nfdSnapshot = true,
            )
            checkEq(
                "replace NFD $old->$new actual=<$actual>",
                resultNfd, new,
            )
        }
    }

    // Partial xoa 1 don vi NFD con thua ky tu truoc display
    // moi (u + wh = uwh) co con tro chung minh phan thua.
    checkEq(
        "replace uwh thua u",
        simulateReplace(
            "ư", "wh", "uwh",
            withCursor = true, commandFailed = false,
        ),
        "wh",
    )

    // Append partial cung ho: chen "w" cua "wh" display cu
    // rong, khong con tro -> sua phan thieu, khong wwh.
    for (withCursor in listOf(true, false)) {
        checkEq(
            "append partial w cursor=$withCursor",
            simulateAppendPartial("", "wh", "w", withCursor),
            "wh",
        )
        checkEq(
            "append partial h cursor=$withCursor",
            simulateAppendPartial("", "wh", "h", withCursor),
            "wh",
        )
        checkEq(
            "append swallowed cursor=$withCursor",
            simulateAppendPartial("", "wh", "", withCursor),
            "wh",
        )
        checkEq(
            "append partial co cursor=$withCursor",
            simulateAppendPartial("c", "ook", "co", withCursor),
            "cook",
        )
    }

    // Phan vi du tester v7.5 vong 2: NFD commit dau thanh
    // bi cat, van ban dai khong con tro ngay, chuoi service
    // classify ngan -> mo rong -> classify lai -> plan ->
    // ap dung repair that. Ca analyzeBefore hoc dang cu.
    val toneTruncated = listOf(
        Triple("chao", "chào", "cha\u0300"),
        Triple("mua", "mùa", "mu\u0300"),
        Triple("tiêng", "tiếng", "tiê\u0301"),
        Triple("nguoi", "người", "ngươ\u0300"),
        Triple("duoc", "được", "đươ\u0323"),
    )
    for ((old, new, actualRaw) in toneTruncated) {
        for (withCursor in listOf(true, false)) {
            for (failedFlag in listOf(true, false)) {
                for (analyze in listOf(true, false)) {
                    checkEq(
                        "NFD dau thanh cat $old->$new " +
                            "cursor=$withCursor " +
                            "fail=$failedFlag analyze=$analyze",
                        simulateReplace(
                            old, new, actualRaw,
                            withCursor, failedFlag,
                            analyzeBefore = analyze,
                        ),
                        new,
                    )
                }
            }
        }
    }

    // Append/delete partial + false/throw, ap dung that.
    for (withCursor in listOf(true, false)) {
        for (failedFlag in listOf(true, false)) {
            checkEq(
                "append NFD cat cursor=$withCursor fail=$failedFlag",
                simulateAppendPartial(
                    "chà", "o", "chà",
                    withCursor, failedFlag,
                ),
                "chào",
            )
            checkEq(
                "append not-done cursor=$withCursor fail=$failedFlag",
                simulateAppendPartial(
                    "chà", "o", "chà",
                    withCursor, failedFlag,
                ),
                "chào",
            )
            checkEq(
                "delete partial cursor=$withCursor fail=$failedFlag",
                simulateDelete(
                    "chào", "ào", "chà",
                    withCursor, failedFlag,
                ),
                "ch",
            )
            checkEq(
                "delete not-done cursor=$withCursor fail=$failedFlag",
                simulateDelete(
                    "chào", "ào", "chào",
                    withCursor, failedFlag,
                ),
                "ch",
            )
            checkEq(
                "delete ok cursor=$withCursor fail=$failedFlag",
                simulateDelete(
                    "chào", "ào", "ch",
                    withCursor, failedFlag,
                ),
                "ch",
            )
        }
    }

    // Trung gian tung phim: display compose dung tung buoc.
    val intermediate = mapOf(
        "whatsapp" to listOf(
            "w", "wh", "wha", "what", "whats", "whatsa",
            "whatsap", "whatsapp",
        ),
        "casse" to listOf("c", "ca", "cá", "cas", "case"),
        "caffe" to listOf("c", "ca", "cà", "caf", "cafe"),
        "phuoo" to listOf("p", "ph", "phu", "phuo", "phuô"),
        "phuooo" to listOf(
            "p", "ph", "phu", "phuo", "phuô", "phuoo",
        ),
        "cook" to listOf("c", "co", "cô", "cook"),
        "drama" to listOf("d", "dr", "dra", "dram", "drama"),
        "shop" to listOf("s", "sh", "sho", "shop"),
    )
    for ((word, expectedSteps) in intermediate) {
        var raw = ""
        val steps = word.map { c ->
            raw += c
            TelexEngine.compose(raw)
        }
        check(
            "trung gian $word",
            steps.map { nfc(it) } ==
                expectedSteps.map { nfc(it) },
            "steps=$steps expected=$expectedSteps",
        )
    }

    // Doan Anh-Viet tron: tung tu composeForCommit dung.
    val mixed = listOf(
        "xin" to "xin", "chaof" to "chào",
        "whatsapp" to "whatsapp", "cook" to "cook",
        "drama" to "drama", "shop" to "shop",
        "tieengs" to "tiếng", "Vieetj" to "Việt",
        "office" to "office", "offfice" to "office",
        "casse" to "case", "caffe" to "cafe",
        "phuo" to "phuo", "phuoo" to "phuô",
        "w" to "w", "uw" to "ư", "ow" to "ơ", "aw" to "ă",
        "tieng" to "tieng", "duoc" to "duoc",
        "database" to "database",
        "weekend" to "weekend", "telegram" to "telegram",
        "messenger" to "messenger",
        "messsenger" to "messenger", "shopee" to "shopee",
        "ddang" to "đang", "uwowng" to "ương",
        "muaf" to "mùa", "xuaan" to "xuân",
    )
    for ((raw, expected) in mixed) {
        checkEq(
            "Anh-Viet $raw",
            TelexEngine.composeForCommit(raw), expected,
        )
    }

    // Corpus basic: tu Anh thuong khong bi bien dang,
    // tu Viet co dau dung.
    val corpus = listOf(
        "hello", "world", "keyboard", "sticker", "android",
        "whatsapp", "telegram", "facebook", "youtube",
        "google", "windows", "office", "design", "developer",
        "weekend", "welcome", "weather", "window", "winter",
        "summer", "coffee", "banana", "orange", "purple",
        "school", "family", "friend", "people", "little",
        "cook", "book", "look", "good", "food",
        "drama", "shop", "ship", "fish", "wish", "wash",
        "chaof", "tieengs", "Vieetj", "ddang", "muaf",
        "xuaan", "hoaf", "binhf", "aam", "eems", "oong",
    )
    val expectedCorpus = mapOf(
        "office" to "office", "coffee" to "coffee",
        "chaof" to "chào", "tieengs" to "tiếng",
        "Vieetj" to "Việt", "ddang" to "đang",
        "muaf" to "mùa", "xuaan" to "xuân",
        "hoaf" to "hoà", "binhf" to "bình",
        "aam" to "âm", "eems" to "ếm", "oong" to "ông",
    )
    var corpusFail = 0
    for (word in corpus) {
        val expected = expectedCorpus[word] ?: word
        val actual = TelexEngine.composeForCommit(word)
        if (nfc(actual) != nfc(expected)) {
            corpusFail++
            println("CORPUS FAIL $word -> $actual != $expected")
        }
    }
    check("corpus basic 0 fail", corpusFail == 0, "fail=$corpusFail")

    println(
        "editor partial v7.5 harness: $passed pass, " +
            "$failed fail",
    )
    if (failed > 0) kotlin.system.exitProcess(1)
}
