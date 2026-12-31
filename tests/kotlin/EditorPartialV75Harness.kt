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
 * Mo phong 1 rewrite old->new ma editor chi lam mot phan
 * (actual), classify + ap dung repair plan/verdict nhu
 * Service, tra display cuoi cung.
 */
private fun simulateReplace(
    old: String,
    new: String,
    actual: String,
    withCursor: Boolean,
    commandFailed: Boolean,
    nfdSnapshot: Boolean = false,
): String {
    val det = DeterministicEditor()
    det.seedInitialSelection(PREFIX.length, PREFIX.length)
    det.syncTo(old)
    val op = det.syncTo(new).single()
        as DeterministicEditor.Op.Replace
    // Editor NFD phan ra phan display dang sua; tien to
    // truoc token giu nguyen moc con tro da theo doi.
    val snapshot = if (nfdSnapshot) {
        PREFIX + nfd(actual)
    } else {
        PREFIX + actual
    }
    val actualCursor = if (withCursor) snapshot.length else -1
    val verdict = det.classifyReplaceReadback(
        snapshot, op,
        actualCursor = actualCursor,
        expectedCursorPos = det.expectedCursor,
        commandFailed = commandFailed,
        notDonePossible = true,
    )
    return when (verdict) {
        DeterministicEditor.ReadbackVerdict.OK -> new
        DeterministicEditor.ReadbackVerdict.PARTIAL -> {
            val plan = det.partialReplaceRepair(
                snapshot, op, actualCursor,
                det.expectedCursor, true,
            ) ?: return "PLAN_NULL:$actual"
            // Ap dung delete+commit len actual (NFC).
            val kept = nfc(actual).dropLast(
                minOf(plan.deleteCount, nfc(actual).length),
            )
            // deleteCount tinh theo don vi raw editor; voi
            // snapshot NFD plan xoa theo raw, quy ve NFC
            // bang cach cat theo grapheme tuong duong khi
            // actualDisplay da biet.
            if (nfdSnapshot) {
                val base = plan.actualDisplay.dropLast(
                    graphemesToDrop(
                        plan.actualDisplay, plan.deleteCount,
                        snapshot,
                    ),
                )
                base + plan.text
            } else {
                kept + plan.text
            }
        }
        DeterministicEditor.ReadbackVerdict
            .COMMIT_SWALLOWED -> actual + op.text
        DeterministicEditor.ReadbackVerdict
            .DELETE_SWALLOWED -> {
            val plan = det.deleteSwallowedRepairPlan(
                snapshot, op, det.expectedCursor,
            )
            val prefixLen = new.length - op.text.length
            new.substring(0, prefixLen) + plan.text
        }
        DeterministicEditor.ReadbackVerdict.NOT_DONE -> {
            val prefixLen = new.length - op.text.length
            new.substring(0, prefixLen) + op.text
        }
        else -> "UNKNOWN:$actual"
    }
}

private fun graphemesToDrop(
    actualDisplay: String,
    deleteRawCount: Int,
    snapshotRaw: String,
): Int {
    // So grapheme NFC tuong duong deleteRawCount don vi raw
    // o hau to snapshot: dem nguoc tung grapheme.
    var remaining = deleteRawCount
    var drop = 0
    var i = actualDisplay.length
    while (i > 0 && remaining > 0) {
        i--
        drop++
        val ch = actualDisplay.substring(i, i + 1)
        remaining -= nfd(ch).length
    }
    return drop
}

private fun simulateAppendPartial(
    old: String,
    text: String,
    actual: String,
    withCursor: Boolean,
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
    val snapshot = PREFIX + actual
    val actualCursor = if (withCursor) snapshot.length else -1
    val expected = PREFIX.length + old.length + text.length
    val verdict = det.classifyAppendReadback(
        snapshot, op,
        actualCursor = actualCursor,
        expectedCursorPos = expected,
        commandFailed = false,
        notDonePossible = true,
    )
    return when (verdict) {
        DeterministicEditor.AppendReadbackVerdict.OK ->
            old + text
        DeterministicEditor.AppendReadbackVerdict.PARTIAL -> {
            val plan = det.partialAppendRepair(
                snapshot, op, actualCursor, expected, true,
            ) ?: return "PLAN_NULL:$actual"
            plan.actualDisplay.dropLast(plan.deleteCount) +
                plan.text
        }
        DeterministicEditor.AppendReadbackVerdict.NOT_DONE ->
            actual + text
        else -> "UNKNOWN:$actual"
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

    // Trung gian tung phim: display compose dung tung buoc.
    val intermediate = mapOf(
        "whatsapp" to listOf(
            "ư", "wh", "wha", "what", "whats", "whatsa",
            "whatsap", "whatsapp",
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
        "office" to "office", "database" to "database",
        "weekend" to "weekend", "telegram" to "telegram",
        "messenger" to "messenger", "shopee" to "shopee",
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
