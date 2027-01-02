import com.meowlish.stickerkeyboard.DeterministicEditor
import com.meowlish.stickerkeyboard.telex.TelexEngine
import java.text.Normalizer

/**
 * Harness v7.10: nguyen tac user sau video chr/chrra/chrac
 * — ban phim khong chu dong sua/dao/nhan doi/xoa chu noi
 * dung, go sai giu nguyen sai de user xoa. Chi bien doi
 * tai cho dung Telex: nguyen am da co truoc + phim dau
 * s/f/r/x/j moi bam (ke ca sau coda, vieets=viet co dau)
 * va cap modifier ke nhau aa/ee/oo/dd/aw/ow/uw.
 * Marker/modifier dung truoc nguyen am la chu thuong giu
 * nguyen vi tri moi phim trung gian, khong pending marker,
 * khong reorder, khong echo nguyen am, khong hoan vi
 * cluster, khong d...d tha tu do. Display = commit o moi
 * bien (office hien du doi, casse hien case), khong gach
 * chan/composing underline (DeterministicEditor khong
 * setComposingText, kiem o test Python).
 * Danh doi: tha dau tu do thu hep — phim dau bam truoc
 * nguyen am khong con ap nguoc khi nguyen am toi sau;
 * muon dau phai bam sau nguyen am dich/coda Telex chuan.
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

private fun checkEq(name: String, actual: String, expected: String) =
    check(
        name, nfc(actual) == nfc(expected),
        "actual=<$actual> expected=<$expected>",
    )

/** Go tung phim: display tung tien to, commit = display. */
private fun keys(raw: String, wants: List<String>) {
    check("keys len $raw", wants.size == raw.length)
    for (i in raw.indices) {
        val prefix = raw.substring(0, i + 1)
        checkEq(
            "display $prefix",
            TelexEngine.tokenDisplayForm(prefix), wants[i],
        )
        checkEq(
            "commit=display $prefix",
            TelexEngine.tokenCommitForm(prefix), wants[i],
        )
    }
}

private fun identityKeys(raw: String) =
    keys(raw, raw.indices.map { raw.substring(0, it + 1) })

private fun finalForm(raw: String, want: String) {
    checkEq("display $raw", TelexEngine.tokenDisplayForm(raw), want)
    checkEq("commit $raw", TelexEngine.tokenCommitForm(raw), want)
    checkEq("compose $raw", TelexEngine.compose(raw), want)
    checkEq(
        "composeForCommit $raw",
        TelexEngine.composeForCommit(raw), want,
    )
}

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
                ) + if (nfdEditor) {
                    Normalizer.normalize(op.text, Normalizer.Form.NFD)
                } else {
                    op.text
                }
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
                    Normalizer.normalize(
                        effective.text, Normalizer.Form.NFD,
                    )
                } else {
                    effective.text
                }
            }
            is DeterministicEditor.Op.DeleteBefore -> {
                text = text.dropLast(minOf(op.count, text.length))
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

/** Bien space/Enter/dau cau tren editor NFC + NFD: text
 *  chot dung chu dang hien thi + bien, khong sua chu. */
private fun boundary(raw: String, display: String) {
    for (sep in listOf(" ", "\n", ".", ",", "!", "?")) {
        for (nfdEditor in listOf(false, true)) {
            val det = DeterministicEditor()
            det.seedInitialSelection(0, 0)
            var editor = ""
            for (i in raw.indices) {
                val prefix = raw.substring(0, i + 1)
                editor = applyOps(
                    det, editor,
                    det.syncTo(TelexEngine.tokenDisplayForm(prefix)),
                    nfdEditor,
                )
            }
            checkEq(
                "editor display $raw nfd=$nfdEditor",
                editor, display,
            )
            editor = applyOps(
                det, editor,
                det.finalizeTo(TelexEngine.tokenCommitForm(raw)),
                nfdEditor,
            )
            editor = applyOps(
                det, editor, det.commitBoundary(sep), nfdEditor,
            )
            checkEq(
                "boundary $raw sep=<$sep> nfd=$nfdEditor",
                editor, display + sep,
            )
        }
    }
}

fun main() {
    // Video user + spec bat buoc tung phim.
    keys("chrac", listOf("c", "ch", "chr", "chra", "chrac"))
    identityKeys("chrrac") // doi r truoc nguyen am giu ca hai
    identityKeys("drama")
    identityKeys("shop")
    identityKeys("trend")
    identityKeys("whatsapp")
    identityKeys("phuo")
    keys("cook", listOf("c", "co", "cô", "cook"))
    keys("casse", listOf("c", "ca", "cá", "cas", "case"))
    finalForm("character", "character")
    finalForm("office", "office")
    finalForm("coffee", "coffee")
    finalForm("messenger", "messenger")
    finalForm("lesson", "lesson")

    // Marker truoc nguyen am/trong onset: literal moi dang.
    for (raw in listOf(
        "hso", "phjee", "sfa", "hra", "sra", "qusa",
        "ssa", "ffac", "chrra", "stras",
        "dras", "fras",
        "fre", "fresh", "from", "jra", "spa", "snow", "fly",
        "chrome", "bring", "three", "drive",
    )) identityKeys(raw)
    // Tien to la am tiet Telex hop le (gir=gi hoi, dd=d,
    // vis=vi sac) thi hien dung Telex tai cho; them chu
    // lam token het duong Viet thi final identity, khong
    // ap nguoc dau len nguyen am toi sau.
    for (raw in listOf(
        "gira", "gisa", "ddxa", "vise", "osa", "uyse", "oisw",
    )) finalForm(raw, raw)

    // Systematic: onset x marker x nguyen am identity.
    val onsets = listOf(
        "", "h", "ph", "s", "sh", "f", "fr", "j", "chr",
        "dr", "tr", "str", "qu", "gi", "ng", "ngh", "kh",
        "th", "c", "ch", "g", "k", "b", "d", "t", "x", "r",
    )
    for (onset in onsets) {
        for (tone in "sfrxj") {
            for (v in "aeiou") {
                val raw = onset + tone + v
                checkEq(
                    "onset-marker-vowel $raw",
                    TelexEngine.tokenDisplayForm(raw), raw,
                )
                checkEq(
                    "onset-marker-vowel commit $raw",
                    TelexEngine.tokenCommitForm(raw), raw,
                )
            }
        }
    }

    // Modifier truoc nguyen am literal; w/o don giu nguyen.
    for (raw in listOf("wo", "woi", "wou", "wa", "we", "w", "o")) {
        identityKeys(raw)
    }
    // Cap modifier ke nhau tai cho.
    finalForm("aas", "ấ")
    finalForm("ees", "ế")
    finalForm("oos", "ố")
    finalForm("aws", "ắ")
    finalForm("ows", "ớ")
    finalForm("uws", "ứ")
    finalForm("dda", "đa")
    finalForm("dduowngf", "đường")
    // Khong echo/hoan vi/d...d/w sau coda.
    for (raw in listOf(
        "asa", "asw", "ese", "oso", "keue", "aua", "oio",
        "dad", "dadu", "dodori", "hoacw", "vuonw", "kuee",
        "uaw", "tieengse",
    )) {
        check(
            "no-autocorrect $raw display=commit",
            TelexEngine.tokenDisplayForm(raw) ==
                TelexEngine.tokenCommitForm(raw),
            "display=<${TelexEngine.tokenDisplayForm(raw)}> " +
                "commit=<${TelexEngine.tokenCommitForm(raw)}>",
        )
    }
    identityKeys("keue")
    identityKeys("dad")
    identityKeys("dodori")
    identityKeys("hoacw")
    finalForm("asa", "asa")
    finalForm("tieengse", "tiêngse")

    // Telex chuan nguyen am truoc marker.
    for ((raw, want) in listOf(
        "vieets" to "viết", "hoawjc" to "hoặc",
        "tieengs" to "tiếng", "nguyeenx" to "nguyễn",
        "chaof" to "chào", "muoons" to "muốn",
        "dduowcj" to "được", "truowngf" to "trường",
        "quas" to "quá", "gias" to "giá", "giowf" to "giờ",
        "has" to "há", "pheej" to "phệ", "dar" to "dả",
        "vies" to "vié", "oas" to "oá", "oiws" to "ới",
        "asi" to "asi", "aasu" to "aasu", "huee" to "huê",
        "duowng" to "dương", "muowif" to "mười",
    )) finalForm(raw, want)

    // Bien commit = display, editor NFC/NFD.
    boundary("chrac", "chrac")
    boundary("chrrac", "chrrac")
    boundary("casse", "case")
    boundary("office", "office")
    boundary("character", "character")
    boundary("vieets", "viết")
    boundary("whatsapp", "whatsapp")

    // Xoa-go lai o tang engine: tien to display on dinh.
    checkEq(
        "backspace raw chrrac",
        TelexEngine.backspace("chrrac"), "chrra",
    )
    finalForm("chrra", "chrra")
    finalForm("chrr", "chrr")

    println("no autocorrect v7.10 harness: $passed pass, $failed fail")
    if (failed > 0) kotlin.system.exitProcess(1)
}
