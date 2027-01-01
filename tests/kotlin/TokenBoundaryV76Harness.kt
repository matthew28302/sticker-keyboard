import com.meowlish.stickerkeyboard.DeterministicEditor
import com.meowlish.stickerkeyboard.telex.TelexEngine
import java.text.Normalizer

/**
 * Harness v7.6: ho loi may that v7.5 (video whatsapp
 * u moc -> wwh -> what -> whatsap -> whatsapp, casse
 * + space ra casse, p h u o mot o hien phu o mu).
 * Ba trieu chung deu khop oracle/editor truoc ban sua
 * v7.5 nhung versionCode giu 61 qua ba ban build nen
 * may giu ban cu; v7.6 tang 62 de may cap nhat that.
 * Dong thoi dang hien thi/chot token duoc tach thanh
 * ham thuan production TelexEngine.tokenDisplayForm/
 * tokenCommitForm dung chung MOI bien commit, harness
 * nay chay dung ham do (khong mirror Service tu che):
 * tung phim trung gian, moi bien space/Enter/dau cau/
 * so/ky tu/goi y/finish, moi trang thai token (tuoi,
 * duoi tran tran, literal sau xoa + phien huy dau +
 * bien tien to), va editor da dang NFC/NFD/partial/
 * false/throw/append/delete/replace qua classify/
 * repair production cua DeterministicEditor.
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

/** Ap dung ops DeterministicEditor len text editor mo
 *  phong; editor NFD thi moi text commit phan ra va
 *  Replace qua analyzeReplaceBefore nhu Service. */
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

/**
 * Mo phong chuoi Service verifyAndRepairReplace:
 * classify cua so ngan -> mo rong cua so (giu verdict
 * dau neu mo rong UNKNOWN) -> extracted -> plan ->
 * hoc dang mot lan khi repair that + dich plan -> ap
 * dung repair that len text actual raw.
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
        op = det.analyzeReplaceBefore(PREFIX + nfd(old), op)
    }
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
    var snapshot = editorText.takeLast(window)
    var cursor = if (withCursor) editorText.length else -1
    var verdict = classify(snapshot, cursor)
    check(
        "classify idempotent $old->$new actual=<$actual>",
        classify(snapshot, cursor) == verdict &&
            classify(snapshot, cursor) == verdict,
    )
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
    // Tung phim trung gian + dang chot, trang thai tuoi.
    // raw -> (steps display tung phim, commit)
    val families = listOf(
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
            "casse",
            listOf("c", "ca", "cá", "cas", "case"), "case",
        ),
        Triple(
            "caffe",
            listOf("c", "ca", "cà", "caf", "cafe"), "cafe",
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
            "messenger",
            listOf(
                "m", "me", "mé", "mes", "messe", "messen",
                "messeng", "messenge", "messenger",
            ),
            "messenger",
        ),
        Triple(
            "different",
            listOf(
                "d", "di", "dì", "dif", "diffe", "differ",
                "differe", "differen", "different",
            ),
            "different",
        ),
        Triple(
            "musse",
            listOf("m", "mu", "mú", "mus", "musse"), "musse",
        ),
        Triple(
            "liffe",
            listOf("l", "li", "lì", "lif", "liffe"), "liffe",
        ),
        Triple(
            "dessign",
            listOf(
                "d", "de", "dé", "des", "dessi", "dessig",
                "design",
            ),
            "design",
        ),
        Triple("w", listOf("w"), "w"),
        Triple("uw", listOf("u", "ư"), "ư"),
        Triple("ow", listOf("o", "ơ"), "ơ"),
        Triple("aw", listOf("a", "ă"), "ă"),
        Triple("oo", listOf("o", "ô"), "ô"),
        Triple("ee", listOf("e", "ê"), "ê"),
        Triple("aa", listOf("a", "â"), "â"),
        Triple(
            "cook", listOf("c", "co", "cô", "cook"), "cook",
        ),
        Triple(
            "phuoo",
            listOf("p", "ph", "phu", "phuo", "phuô"), "phuô",
        ),
        Triple(
            "tieengs",
            listOf(
                "t", "ti", "tie", "tiê", "tiên", "tiêng",
                "tiếng",
            ),
            "tiếng",
        ),
        Triple(
            "chaof",
            listOf("c", "ch", "cha", "chao", "chào"), "chào",
        ),
        Triple(
            "duowng",
            listOf("d", "du", "duo", "dươ", "dươn", "dương"),
            "dương",
        ),
        Triple(
            "uwowng",
            listOf("u", "ư", "ưo", "ươ", "ươn", "ương"),
            "ương",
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
        // Moi bien commit qua DeterministicEditor that:
        // go tung phim sync display, finalize dang chot,
        // roi boundary. Editor NFC va NFD.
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
            // Bien finish/an ban phim: finalize khong boundary.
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
            // Bien goi y: xoa display roi commit dang chot
            // + space (acceptSuggestionNow).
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

    // Ho w don dau token/sau phu am khong tu thanh u moc,
    // nguyen am don sau nguyen am khac khong tu them mu,
    // chi uw/ow/aw/oo/ee/aa moi bien doi. Commit identity
    // tru cac tu Viet co dau that o duoi.
    val identity = listOf(
        "w", "wa", "we", "wi", "wo", "wu", "wy", "bw", "cw",
        "dw", "fw", "gw", "hw", "kw", "lw", "mw", "nw", "pw",
        "rw", "sw", "tw", "vw", "xw", "zw", "ngw", "chw",
        "phw", "thw", "giw", "quw", "water", "window",
        "weather", "welcome", "weekend", "winter", "wish",
        "wash", "swap", "twin", "dwell", "swim", "power",
        "lower", "flower", "shower", "however", "whatever",
        "somewhat", "awkward", "backward", "forward",
        "network", "password", "hardware", "somewhere",
        "everywhere", "whatsapp", "telegram", "facebook",
        "youtube", "google", "windows", "design", "developer",
        "summer", "banana", "orange", "purple", "school",
        "family", "friend", "people", "little", "book",
        "look", "good", "food", "drama", "shop", "ship",
        "fish", "hello", "world", "keyboard", "sticker",
        "android", "database", "cassette",
        "uo", "ie", "ye", "ue", "io", "ia", "ua", "oa", "oe",
        "eo", "ai", "ao", "au", "ay", "oi", "ui", "uy", "ieu",
        "yeu", "uoi", "uye", "oai", "uai", "tie", "chie",
        "chieu", "hieu", "lieu", "kieu", "duoc", "muon",
        "luon", "cuon", "buon", "huong", "duong", "truong",
        "phuong", "luong", "cuong", "tieng", "hien", "uyen",
        "phuo",
    )
    for (word in identity) {
        checkEq(
            "identity chot $word",
            TelexEngine.tokenCommitForm(word), word,
        )
        checkEq(
            "identity hien thi cuoi $word",
            TelexEngine.tokenDisplayForm(word),
            // Display trung gian cua chu doi marker la don,
            // con lai identity; whatsapp/cook da khoa o tren.
            TelexEngine.compose(word),
        )
    }
    // Chu doi Anh that + escape + Viet co dau: commit dung.
    val commits = mapOf(
        "office" to "office", "coffee" to "coffee",
        "messenger" to "messenger",
        "different" to "different",
        "offices" to "offices", "coffees" to "coffees",
        "messengers" to "messengers",
        "differently" to "differently",
        "basse" to "basse", "masse" to "masse",
        "giraffe" to "giraffe", "finesse" to "finesse",
        "passes" to "passes", "classes" to "classes",
        "casse" to "case", "caffe" to "cafe",
        "musse" to "musse", "liffe" to "liffe",
        "dessign" to "design",
        "Casse" to "Case", "Caffe" to "Cafe",
        "Office" to "Office", "Coffee" to "Coffee",
        "Messenger" to "Messenger",
        "Different" to "Different",
        "Whatsapp" to "Whatsapp", "Phuo" to "Phuo",
        "CASSE" to "CASE", "OFFICE" to "OFFICE",
        "uw" to "ư", "ow" to "ơ", "aw" to "ă", "oo" to "ô",
        "chaof" to "chào", "tieengs" to "tiếng",
        "Vieetj" to "Việt", "ddang" to "đang",
        "muaf" to "mùa", "xuaan" to "xuân",
        "hoaf" to "hoà", "binhf" to "bình",
        "aam" to "âm", "eems" to "ếm", "oong" to "ông",
        "duowng" to "dương", "uwowng" to "ương",
        "phuoo" to "phuô", "nguyeenx" to "nguyễn",
    )
    for ((raw, expected) in commits) {
        checkEq(
            "commit $raw", TelexEngine.tokenCommitForm(raw),
            expected,
        )
    }

    // Trang thai token khac tuoi: duoi tran tran
    // (literalTail khong backspace) va literal sau xoa
    // (phien huy dau / bien tien to literal).
    val overflow = TelexEngine.TokenState(literalTail = true)
    for ((raw, display, commit) in listOf(
        Triple("casse", "case", "case"),
        Triple("caffe", "cafe", "cafe"),
        Triple("office", "office", "office"),
        Triple("coffee", "coffee", "coffee"),
        Triple("messenger", "messenger", "messenger"),
        Triple("different", "different", "different"),
        Triple("whatsapp", "whatsapp", "whatsapp"),
        Triple("phuo", "phuo", "phuo"),
    )) {
        checkEq(
            "tran tran hien thi $raw",
            TelexEngine.tokenDisplayForm(raw, overflow), display,
        )
        checkEq(
            "tran tran chot $raw",
            TelexEngine.tokenCommitForm(raw, overflow), commit,
        )
    }
    for (raw in listOf(
        "casse", "caffe", "office", "coffee", "messenger",
        "different", "whatsapp", "phuo", "musse", "dessign",
    )) {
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
    // Bien tien to literal sau xoa: display giu don,
    // chot giu dang chot tien to (office) / don (case).
    val boundaryStates = listOf(
        Triple(
            "case",
            TelexEngine.TokenState(
                literalTail = true,
                literalTailFromBackspace = true,
                literalBoundary = 4,
                literalPrefixCommit = "case",
                sessionEntries = listOf(
                    TelexEngine.ToneCancelSiteState(
                        's', 2, false, false,
                    ),
                ),
            ),
            "case",
        ),
        Triple(
            "cafe",
            TelexEngine.TokenState(
                literalTail = true,
                literalTailFromBackspace = true,
                literalBoundary = 4,
                literalPrefixCommit = "cafe",
                sessionEntries = listOf(
                    TelexEngine.ToneCancelSiteState(
                        'f', 2, false, false,
                    ),
                ),
            ),
            "cafe",
        ),
        Triple(
            "office",
            TelexEngine.TokenState(
                literalTail = true,
                literalTailFromBackspace = true,
                literalBoundary = 6,
                literalPrefixCommit = "office",
                sessionEntries = listOf(
                    TelexEngine.ToneCancelSiteState(
                        'f', 1, true, true,
                    ),
                ),
            ),
            "office",
        ),
        Triple(
            "whatsapp",
            TelexEngine.TokenState(
                literalTail = true,
                literalTailFromBackspace = true,
                literalBoundary = 8,
                literalPrefixCommit = "whatsapp",
            ),
            "whatsapp",
        ),
        Triple(
            "phuo",
            TelexEngine.TokenState(
                literalTail = true,
                literalTailFromBackspace = true,
                literalBoundary = 4,
                literalPrefixCommit = "phuo",
            ),
            "phuo",
        ),
    )
    for ((raw, state, commit) in boundaryStates) {
        checkEq(
            "bien tien to hien thi $raw",
            TelexEngine.tokenDisplayForm(raw, state), raw,
        )
        checkEq(
            "bien tien to chot $raw",
            TelexEngine.tokenCommitForm(raw, state), commit,
        )
        for (boundary in listOf(" ", "\n", ".", ",", "1")) {
            checkEq(
                "bien tien to $raw+<$boundary>",
                TelexEngine.tokenCommitForm(raw, state) +
                    boundary,
                commit + boundary,
            )
        }
    }

    // Editor da dang: rewrite dau token (ho w/modifier),
    // finalize chu doi, escape, bo mu gia; partial/
    // false/throw/NFC/NFD/co-khong con tro.
    val replaceFamilies = listOf(
        Triple("ư", "wh", listOf("w", "h", "", "ưwh", "wh")),
        Triple("ư", "w", listOf("w", "", "ưw")),
        Triple("ưh", "wh", listOf("w", "wh", "", "ưhw")),
        Triple(
            "ă", "awh",
            listOf("aw", "a", "h", "", "ăawh", "awh"),
        ),
        Triple(
            "â", "aah",
            listOf("aa", "a", "h", "", "âaah", "aah"),
        ),
        Triple(
            "ê", "eek",
            listOf("ee", "e", "k", "", "êeek", "eek"),
        ),
        Triple(
            "ô", "ook",
            listOf("oo", "o", "k", "", "ôook", "ook"),
        ),
        Triple(
            "ơ", "owh",
            listOf("ow", "o", "h", "", "ơowh", "owh"),
        ),
        Triple(
            "đ", "ddh",
            listOf("dd", "d", "h", "", "đddh", "ddh"),
        ),
        Triple(
            "cô", "cook",
            listOf("coo", "co", "c", "k", "côook", "cook"),
        ),
        Triple(
            "chào", "chaof",
            listOf("chà", "cha", "ch", "f", "chàof", "chaof"),
        ),
        Triple(
            "office", "office",
            listOf("office", "ofice", "of", "offic", "oficefice"),
        ),
        Triple(
            "coffee", "coffee",
            listOf("coffee", "cofee", "cof", "coffe", "cofeefee"),
        ),
        Triple(
            "messenger", "messenger",
            listOf(
                "messenger", "mesenger", "mes", "messenge",
            ),
        ),
        Triple(
            "different", "different",
            listOf(
                "different", "diferent", "dif", "differen",
            ),
        ),
        Triple(
            "cá", "cas", listOf("cas", "cá", "ca", "c", "cáas"),
        ),
        Triple(
            "cà", "caf", listOf("caf", "cà", "ca", "c", "càaf"),
        ),
        Triple(
            "phuô", "phuo",
            listOf("phuo", "phuô", "phu", "ph", "phuôo"),
        ),
    )
    for ((old, new, actuals) in replaceFamilies) {
        if (old == new) {
            // v7.10 display=commit: finalize khong phat
            // replace nao, editor giu nguyen dang hien thi.
            val det = DeterministicEditor()
            det.seedInitialSelection(PREFIX.length, PREFIX.length)
            det.syncTo(old)
            check(
                "replace no-op $old->$new",
                det.syncTo(new).isEmpty(),
            )
            continue
        }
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
            checkEq(
                "replace analyze $old->$new actual=<$actual>",
                simulateReplace(
                    old, new, actual,
                    withCursor = true, commandFailed = true,
                    analyzeBefore = true,
                ),
                new,
            )
        }
    }

    // Append partial/false/throw o bien commit.
    for (withCursor in listOf(true, false)) {
        for (failedFlag in listOf(true, false)) {
            checkEq(
                "append wh partial w cursor=$withCursor " +
                    "fail=$failedFlag",
                simulateAppendPartial(
                    "", "wh", "w", withCursor, failedFlag,
                ),
                "wh",
            )
            checkEq(
                "append wh partial h cursor=$withCursor " +
                    "fail=$failedFlag",
                simulateAppendPartial(
                    "", "wh", "h", withCursor, failedFlag,
                ),
                "wh",
            )
            checkEq(
                "append case space swallowed cursor=" +
                    "$withCursor fail=$failedFlag",
                simulateAppendPartial(
                    "case", " ", "case", withCursor,
                    failedFlag,
                ),
                "case ",
            )
            checkEq(
                "append office space swallowed cursor=" +
                    "$withCursor fail=$failedFlag",
                simulateAppendPartial(
                    "office", " ", "office", withCursor,
                    failedFlag,
                ),
                "office ",
            )
            checkEq(
                "append whatsapp space swallowed cursor=" +
                    "$withCursor fail=$failedFlag",
                simulateAppendPartial(
                    "whatsapp", " ", "whatsapp", withCursor,
                    failedFlag,
                ),
                "whatsapp ",
            )
            checkEq(
                "append phuo dot swallowed cursor=" +
                    "$withCursor fail=$failedFlag",
                simulateAppendPartial(
                    "phuo", ".", "phuo", withCursor,
                    failedFlag,
                ),
                "phuo.",
            )
            checkEq(
                "append chao partial cursor=$withCursor " +
                    "fail=$failedFlag",
                simulateAppendPartial(
                    "chà", "o", "chà", withCursor, failedFlag,
                ),
                "chào",
            )
        }
    }

    // Delete partial/false/throw.
    for (withCursor in listOf(true, false)) {
        for (failedFlag in listOf(true, false)) {
            checkEq(
                "delete case space not-done cursor=" +
                    "$withCursor fail=$failedFlag",
                simulateDelete(
                    "case ", " ", "case ", withCursor,
                    failedFlag,
                ),
                "case",
            )
            checkEq(
                "delete office space ok cursor=$withCursor " +
                    "fail=$failedFlag",
                simulateDelete(
                    "office ", " ", "office", withCursor,
                    failedFlag,
                ),
                "office",
            )
            checkEq(
                "delete chao partial cursor=$withCursor " +
                    "fail=$failedFlag",
                simulateDelete(
                    "chào", "ào", "chà", withCursor,
                    failedFlag,
                ),
                "ch",
            )
            checkEq(
                "delete whatsapp p not-done cursor=" +
                    "$withCursor fail=$failedFlag",
                simulateDelete(
                    "whatsapp", "p", "whatsapp", withCursor,
                    failedFlag,
                ),
                "whatsap",
            )
        }
    }

    println(
        "token boundary v7.6 harness: $passed pass, " +
            "$failed fail",
    )
    if (failed > 0) kotlin.system.exitProcess(1)
}
