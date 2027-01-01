import com.meowlish.stickerkeyboard.DeterministicEditor
import com.meowlish.stickerkeyboard.telex.TelexEngine
import java.text.Normalizer

/**
 * Harness v7.9: ho nhan doi chu khi commit token Anh.
 * Video may that: go character dung tung phim (cha+r=
 * cha hoi, r nua huy dau thanh char, acter hien
 * character) nhung an space thanh charracter — doi
 * marker rr la phim thoat huy dau bi restoreDouble
 * khoi phuc thanh chu doi that o bien commit.
 * Sua tan goc mot dang chot duy nhat
 * TelexEngine.tokenCommitForm (restoreDouble):
 * 1. marker x/j khong khoi phuc (luxxury/oxygen/
 *    exxample/ajjax/boxxes), z giu (dazzle/puzzle);
 * 2. echo nguyen am + cum phu am dong + stem co onset
 *    (charracter/pressent), giu messenger/arrange (ng),
 *    embarrass/harassment/assassin (ss), narrative/
 *    barrage (cum don), essential/essence (khong onset);
 * 3. cum nguyen am truoc doi, khong e cam/ing/echo-ng
 *    (reasson/seasson/eassy/coussin/poisson/thoussand),
 *    giu earring/rearrange/mousse.
 * Chu doi Anh that van khoi phuc (office/coffee/
 * messenger/lesson/mission/different/possible/traffic/
 * classic/carry/mirror/correct/current/narrative),
 * escape e cam/gn giu don (casse/caffe/musse/dessign),
 * modifier aa/ee/oo/dd/uw/ow/aw + escape ba phim,
 * w/o don giu nguyen chi uw/ow/aw/oo bien doi, khong
 * gach chan. Moi bien space/Enter/dau cau/so/ky tu/
 * goi y/panel/finish qua tokenCommitForm +
 * DeterministicEditor finalize/commitBoundary, editor
 * NFC/NFD/partial/false/throw.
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

private val PREFIX = "có 1 việc nữa, khi gõ character. nó bị như video này. "

private fun applyOps(
    det: DeterministicEditor,
    editor: String,
    ops: List<DeterministicEditor.Op>,
    nfdEditor: Boolean,
): String {
    var text = editor
    for (op in ops) {
        when (op) {
            is DeterministicEditor.Op.Append -> {
                text = text.dropLast(
                    minOf(op.selectionLength, text.length),
                ) + if (nfdEditor) nfd(op.text) else op.text
            }
            is DeterministicEditor.Op.Replace -> {
                val effective = if (nfdEditor) {
                    det.analyzeReplaceBefore(text, op)
                } else {
                    op
                }
                text = text.dropLast(
                    minOf(effective.deleteCount, text.length),
                ) + if (nfdEditor) {
                    nfd(effective.text)
                } else {
                    effective.text
                }
            }
            is DeterministicEditor.Op.DeleteBefore -> {
                text = text.dropLast(
                    minOf(op.count, text.length),
                )
            }
            is DeterministicEditor.Op.DeleteSelection -> {
                text = text.dropLast(
                    minOf(op.selectionLength, text.length),
                )
            }
        }
    }
    return text
}

/** Editor partial/false/throw sau Replace: classify +
 *  repair production phai ve dung display ky vong,
 *  khong nhan doi chu (mo phong Service nhu v7.6). */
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
    fun classify(snapshot: String, cursor: Int) =
        det.classifyReplaceReadback(
            snapshot, op,
            actualCursor = cursor,
            expectedCursorPos = expectedPos,
            commandFailed = commandFailed,
            notDonePossible = true,
        )
    var snapshot = editorText.takeLast(window)
    var cursor = if (withCursor) editorText.length else -1
    var verdict = classify(snapshot, cursor)
    if (!withCursor && verdict !=
        DeterministicEditor.ReadbackVerdict.OK
    ) {
        val expandedVerdict =
            classify(editorText, editorText.length)
        if (expandedVerdict !=
            DeterministicEditor.ReadbackVerdict.UNKNOWN ||
            verdict ==
            DeterministicEditor.ReadbackVerdict.UNKNOWN
        ) {
            snapshot = editorText
            cursor = editorText.length
            verdict = expandedVerdict
        }
    }
    val extracted = editorText.takeLast(window)
    val extractedVerdict =
        classify(extracted, editorText.length)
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
    fun applyRepair(deleteCount: Int, text: String): String {
        editorText = editorText.dropLast(
            minOf(deleteCount, editorText.length),
        ) + text
        return nfc(editorText.removePrefix(PREFIX))
    }
    return when (verdict) {
        DeterministicEditor.ReadbackVerdict.OK ->
            nfc(editorText.removePrefix(PREFIX))
        DeterministicEditor.ReadbackVerdict.PARTIAL -> {
            val rawPlan = det.partialReplaceRepair(
                snapshot, op, cursor, expectedPos, true,
            ) ?: return "PLAN_NULL:$actual"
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

fun main() {
    // Tung phim trung gian + dang chot: raw -> steps, commit.
    val families = listOf(
        Triple(
            "charracter",
            listOf(
                "c", "ch", "cha", "chả", "char", "charra",
                "charrac", "charact", "characte", "character",
            ),
            "character",
        ),
        Triple(
            "character",
            listOf(
                "c", "ch", "cha", "chả", "chara", "charac",
                "charact", "characte", "character",
            ),
            "character",
        ),
        Triple(
            "pressent",
            listOf(
                "p", "pr", "pre", "pres", "pres", "presse",
                "pressen", "present",
            ),
            "present",
        ),
        Triple(
            "reasson",
            listOf(
                "r", "re", "rea", "reas", "reas", "reaso",
                "reason",
            ),
            "reason",
        ),
        Triple(
            "luxxury",
            listOf(
                "l", "lu", "lũ", "lux", "luxu", "luxur",
                "luxury",
            ),
            "luxury",
        ),
        Triple(
            "ajjax",
            listOf("a", "ạ", "aj", "aja", "ajax"), "ajax",
        ),
        Triple(
            "office",
            listOf("o", "ò", "of", "offi", "offic", "office"),
            "office",
        ),
        Triple(
            "coffee",
            listOf("c", "co", "cò", "cof", "coffe", "coffee"),
            "coffee",
        ),
        Triple(
            "casse",
            listOf("c", "ca", "cá", "cas", "case"), "case",
        ),
        Triple(
            "caffe",
            listOf("c", "ca", "cà", "caf", "cafe"), "cafe",
        ),
        Triple(
            "whatsapp",
            listOf(
                "w", "wh", "wha", "what", "whats", "whatsa",
                "whatsap", "whatsapp",
            ),
            "whatsapp",
        ),
        Triple(
            "phuo", listOf("p", "ph", "phu", "phuo"), "phuo",
        ),
        Triple(
            "cook", listOf("c", "co", "cô", "cook"), "cook",
        ),
    )
    val boundaries = listOf(
        " ", "\n", ".", ",", "!", "?", ";", ":", "1", "@",
        "#", "/", "-", "_", "(", ")", "'", "\"",
    )
    for ((raw, steps, commit) in families) {
        var buffer = ""
        val actualSteps = raw.map { c ->
            buffer += c
            TelexEngine.tokenDisplayForm(buffer)
        }
        check(
            "tung phim $raw",
            actualSteps.map { nfc(it) } == steps.map { nfc(it) },
            "steps=$actualSteps expected=$steps",
        )
        checkEq(
            "chot $raw", TelexEngine.tokenCommitForm(raw), commit,
        )
        for (nfdEditor in listOf(false, true)) {
            for (boundary in boundaries) {
                val det = DeterministicEditor()
                det.seedInitialSelection(
                    PREFIX.length, PREFIX.length,
                )
                var editor = if (nfdEditor) {
                    nfd(PREFIX)
                } else {
                    PREFIX
                }
                var buf = ""
                for (c in raw) {
                    buf += c
                    editor = applyOps(
                        det, editor,
                        det.syncTo(
                            TelexEngine.tokenDisplayForm(buf),
                        ),
                        nfdEditor,
                    )
                }
                editor = applyOps(
                    det, editor,
                    det.finalizeTo(
                        TelexEngine.tokenCommitForm(raw),
                    ),
                    nfdEditor,
                )
                editor = applyOps(
                    det, editor,
                    det.commitBoundary(boundary), nfdEditor,
                )
                checkEq(
                    "bien $raw+<$boundary> nfd=$nfdEditor",
                    nfc(editor).removePrefix(PREFIX),
                    commit + boundary,
                )
            }
            // Finish/an ban phim/panel: finalize khong boundary.
            run {
                val det = DeterministicEditor()
                det.seedInitialSelection(
                    PREFIX.length, PREFIX.length,
                )
                var editor = if (nfdEditor) {
                    nfd(PREFIX)
                } else {
                    PREFIX
                }
                var buf = ""
                for (c in raw) {
                    buf += c
                    editor = applyOps(
                        det, editor,
                        det.syncTo(
                            TelexEngine.tokenDisplayForm(buf),
                        ),
                        nfdEditor,
                    )
                }
                editor = applyOps(
                    det, editor,
                    det.finalizeTo(
                        TelexEngine.tokenCommitForm(raw),
                    ),
                    nfdEditor,
                )
                checkEq(
                    "finish $raw nfd=$nfdEditor",
                    nfc(editor).removePrefix(PREFIX), commit,
                )
            }
            // Goi y: xoa display roi commit dang chot + space.
            run {
                val det = DeterministicEditor()
                det.seedInitialSelection(
                    PREFIX.length, PREFIX.length,
                )
                var editor = if (nfdEditor) {
                    nfd(PREFIX)
                } else {
                    PREFIX
                }
                var buf = ""
                for (c in raw) {
                    buf += c
                    editor = applyOps(
                        det, editor,
                        det.syncTo(
                            TelexEngine.tokenDisplayForm(buf),
                        ),
                        nfdEditor,
                    )
                }
                editor = applyOps(
                    det, editor, det.syncTo(""), nfdEditor,
                )
                editor = applyOps(
                    det, editor,
                    det.commitBoundary(
                        TelexEngine.tokenCommitForm(raw) + " ",
                    ),
                    nfdEditor,
                )
                checkEq(
                    "goi y $raw nfd=$nfdEditor",
                    nfc(editor).removePrefix(PREFIX),
                    "$commit ",
                )
            }
        }
    }

    // Ho escape marker doi v7.9: chot chu don.
    val escapes = mapOf(
        "charracter" to "character",
        "charracters" to "characters",
        "charracteristic" to "characteristic",
        "pressent" to "present",
        "pressentation" to "presentation",
        "reasson" to "reason", "seasson" to "season",
        "eassy" to "easy", "coussin" to "cousin",
        "poisson" to "poison", "thoussand" to "thousand",
        "luxxury" to "luxury", "oxxygen" to "oxygen",
        "exxample" to "example", "exxact" to "exact",
        "ajjax" to "ajax", "boxxes" to "boxes",
        "choxxo" to "choxo", "nexxt" to "next",
        "casse" to "case", "caffe" to "cafe",
        "musse" to "musse", "liffe" to "liffe", // v7.10 muse/life identity, khong can escape
        "dessign" to "design", "ressign" to "resign",
        "pussh" to "push", "tassk" to "task",
        "worrk" to "work", "hass" to "has",
        "tesst" to "test", "luxx" to "lux",
        "Charracter" to "Character",
        "CHARRACTER" to "CHARACTER",
        "Pressent" to "Present", "Reasson" to "Reason",
        "Luxxury" to "Luxury", "Ajjax" to "Ajax",
    )
    for ((raw, expected) in escapes) {
        checkEq(
            "escape chot $raw",
            TelexEngine.tokenCommitForm(raw), expected,
        )
        checkEq(
            "escape hien thi $raw",
            TelexEngine.tokenDisplayForm(raw), expected,
        )
    }

    // Chu doi Anh that: display don, chot du doi.
    val genuine = listOf(
        "office", "coffee", "messenger", "mission",
        "lesson", "different", "possible", "assistant",
        "traffic", "classic", "passive", "massive",
        "hassle", "waffle", "baffle", "buffer", "suffer",
        "offer", "effect", "affair", "affix", "asset",
        "issue", "session", "discussion", "password",
        "possession", "assassin", "blossom", "fossil",
        "message", "passage", "carry", "ferry", "worry",
        "mirror", "error", "carrot", "arrow", "arrival",
        "correct", "current", "narrative", "barrage",
        "carriage", "harassment", "surreal", "giraffe",
        "masse", "finesse", "mousse", "classes", "lesser",
        "mussel", "russell", "coffees", "effort", "muffin",
        "saffron", "tissue", "offset", "difficult",
        "essential", "essence", "arrange", "earring",
        "dazzle", "puzzle", "rearrange", "offices",
        "messengers", "differently", "basse",
    )
    for (word in genuine) {
        checkEq(
            "doi that chot $word",
            TelexEngine.tokenCommitForm(word), word,
        )
    }
    // Danh doi da ghi: embarrass ss cuoi don, terrestrial
    // echo-cum chot don; ba phim marker ra doi that.
    checkEq(
        "embarrass danh doi",
        TelexEngine.tokenCommitForm("embarrass"), "embarras",
    )
    checkEq(
        "terrestrial danh doi",
        TelexEngine.tokenCommitForm("terrestrial"),
        "terestrial",
    )
    checkEq(
        "terrrestrial ba phim",
        TelexEngine.tokenCommitForm("terrrestrial"),
        "terrestrial",
    )
    checkEq(
        "charrracter ba phim",
        TelexEngine.tokenCommitForm("charrracter"),
        "charracter",
    )
    checkEq(
        "offfice ba phim",
        TelexEngine.tokenCommitForm("offfice"), "office",
    )
    // cofffee: ee cuoi la modifier mu, khong phai duong
    // ba phim marker; coffee go thang da khoa o tren.

    // Modifier aa/ee/oo/dd/uw/ow/aw + escape, w/o don,
    // chu doi khong-marker, Viet co dau.
    val modifiers = mapOf(
        "w" to "w", "o" to "o", "uw" to "ư", "ow" to "ơ",
        "aw" to "ă", "oo" to "ô", "ee" to "ê", "aa" to "â",
        "dd" to "đ", "phuo" to "phuo", "phuoo" to "phuô",
        "cook" to "cook", "whatsapp" to "whatsapp",
        "dataa" to "dataa", "beeef" to "beef",
        "gooogle" to "google", "boook" to "book",
        "dadd" to "dadd", "caww" to "caw", "coww" to "cow",
        "cuww" to "cuw", "dowwn" to "down",
        "powwer" to "power", "wwas" to "was",
        "happy" to "happy", "database" to "database",
        "push" to "push", "pheej" to "phệ",
        "tieengs" to "tiếng", "chaof" to "chào",
        "duowng" to "dương", "nguyeenx" to "nguyễn",
        "dodori" to "dodori", "hoawjc" to "hoặc",
        "Vieetj" to "Việt", "ddang" to "đang",
    )
    for ((raw, expected) in modifiers) {
        checkEq(
            "modifier chot $raw",
            TelexEngine.tokenCommitForm(raw), expected,
        )
    }

    // Trang thai token: duoi tran tran + literal sau xoa
    // + phien huy dau phai cho cung dang chot duy nhat.
    val overflow = TelexEngine.TokenState(literalTail = true)
    for (raw in escapes.keys + genuine) {
        checkEq(
            "tran tran chot $raw",
            TelexEngine.tokenCommitForm(raw, overflow),
            TelexEngine.tokenCommitForm(raw),
        )
        val state = TelexEngine.TokenState(
            literalTail = true,
            literalTailFromBackspace = true,
            sessionEntries =
                TelexEngine.toneCancelSessions(raw),
        )
        checkEq(
            "sau xoa phien chot $raw",
            TelexEngine.tokenCommitForm(raw, state),
            TelexEngine.tokenCommitForm(raw),
        )
    }

    // Editor partial/false/throw/NFC/NFD o rewrite bien:
    // display -> dang chot khong nhan doi chu.
    val replaceFamilies = listOf(
        Triple(
            "character", "character",
            listOf("character", "characte", "char"),
        ),
        Triple(
            "ofice", "office",
            listOf("office", "ofice", "of", "offic", "oficefice"),
        ),
        Triple(
            "cofee", "coffee",
            listOf("coffee", "cofee", "cof", "coffe", "cofeefee"),
        ),
        Triple(
            "mesenger", "messenger",
            listOf("messenger", "mesenger", "mes", "messenge"),
        ),
        Triple(
            "present", "present",
            listOf("present", "presen", "pres"),
        ),
        Triple(
            "reason", "reason",
            listOf("reason", "reaso", "reas"),
        ),
        Triple(
            "luxury", "luxury",
            listOf("luxury", "luxur", "lux"),
        ),
        Triple(
            "case", "case", listOf("case", "cas", "ca"),
        ),
        Triple(
            "chả", "char",
            listOf("char", "chả", "cha", "ch", "chảar"),
        ),
        Triple(
            "cô", "cook",
            listOf("coo", "co", "c", "k", "côook", "cook"),
        ),
    )
    for ((old, new, actuals) in replaceFamilies) {
        if (old == new) continue
        for (actual in actuals) {
            for (withCursor in listOf(true, false)) {
                for (failedFlag in listOf(true, false)) {
                    checkEq(
                        "replace $old->$new actual=<$actual> " +
                            "cursor=$withCursor " +
                            "fail=$failedFlag",
                        simulateReplace(
                            old, new, actual, withCursor,
                            failedFlag,
                        ),
                        new,
                    )
                }
            }
            checkEq(
                "replace NFD $old->$new actual=<$actual>",
                simulateReplace(
                    old, new, actual,
                    withCursor = true, commandFailed = false,
                    nfdSnapshot = true,
                ),
                new,
            )
        }
    }

    println(
        "double marker v7.9 harness: $passed pass, " +
            "$failed fail",
    )
    if (failed > 0) kotlin.system.exitProcess(1)
}
