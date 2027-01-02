import com.meowlish.stickerkeyboard.DeterministicEditor
import com.meowlish.stickerkeyboard.telex.TelexEngine
import java.text.Normalizer

/**
 * Harness v7.11: ra loi ngam sau v7.10 on dinh.
 * Loi tim duoc: escapeParse con hai nhanh echo cu —
 * nguyen am doi cuoi token + cung nguyen am o xa truoc do
 * (dataa=data, degree=degre, voodoo=voodo, estee=este)
 * va d...dd (dadd=dad, daddy=dady). Cap doi khong he
 * render mu/đ tren man hinh (data/degree/dad identity
 * tung phim, echo-modifier va d...d tha tu do da bo o
 * v7.10) nen phim cuoi khong thoat cai gi: tha no la
 * mat chu tu sua, trai nguyen tac user. v7.11 bo hai
 * nhanh, escape chi con ba phim lap (aaa=aa, seee=see,
 * ddd=dd) va ww sau nguyen am da moc (aww=aw,
 * canww=canw, caaac=caac, cawwn=cawn).
 * Kem audit ho: case user tung phim, marker/modifier
 * moi vi tri, nguyen am-marker-nguyen am, chu doi that/
 * escape, bien space/Enter/dau cau editor NFC/NFD,
 * xoa-go lai, viet hoa/Caps, doan Anh-Viet dai.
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

private fun boundary(raw: String, display: String) {
    for (sep in listOf(" ", "\n", ".", ",", "!", "?", "1")) {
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
    // Ho loi v7.11: echo-pair identity tung phim.
    for (raw in listOf(
        "degree", "dataa", "canaa", "daddy", "dadd",
        "employee", "committee", "tattoo",
        "shampoo", "bamboo", "cuckoo", "dataabase",
        "daddbase", "daddn", "mamaa", "papaa", "nenee",
        "dodoo",
    )) identityKeys(raw)
    // Tien to am tiet Telex (voo/es) trung gian co dau,
    // final identity du chu.
    for (raw in listOf(
        "voodoo", "estee", "perigee", "escapee", "devotee",
        "absentee", "referee", "boohoo", "guarantee",
    )) finalForm(raw, raw)

    // Systematic echo-pair: onset + v + mid + vv identity
    // (mid phu am don, khong marker/modifier khac).
    for (onset in listOf("", "b", "ch", "d", "g", "h", "k",
        "m", "n", "ng", "ph", "t", "th", "tr", "v")) {
        for (v in "aeo") {
            for (mid in listOf("b", "c", "g", "h", "k", "l",
                "m", "n", "p", "t", "v", "ng", "nh", "st")) {
                val raw = onset + v + mid + v + v
                checkEq(
                    "echo-pair $raw",
                    TelexEngine.tokenDisplayForm(raw), raw,
                )
                checkEq(
                    "echo-pair commit $raw",
                    TelexEngine.tokenCommitForm(raw), raw,
                )
            }
        }
    }
    // d...dd moi duoi identity.
    for (pre in listOf("da", "ba", "ca", "do", "du", "de",
        "data", "sud", "mid", "ad", "od")) {
        for (tail in listOf("", "y", "a", "e", "n", "ng",
            "ly", "base")) {
            val raw = pre + "dd" + tail
            // suddd/middd/addd/oddd la ba phim d escape that.
            if (raw.contains("ddd")) continue
            checkEq(
                "d-dd $raw",
                TelexEngine.tokenDisplayForm(raw), raw,
            )
        }
    }

    // Escape that con giu: ba phim lap + ww sau moc.
    finalForm("caaa", "caa")
    finalForm("seee", "see")
    finalForm("tooo", "too")
    finalForm("ddd", "dd")
    finalForm("aww", "aw")
    finalForm("canww", "canw")
    finalForm("coww", "cow")
    finalForm("caaac", "caac")
    finalForm("cawwn", "cawn")
    finalForm("hoawwc", "hoawc")
    finalForm("caaacs", "caacs")
    finalForm("meeen", "meen")
    finalForm("cuwwn", "cuwn")

    // Case user bat buoc tung phim.
    keys("chrac", listOf("c", "ch", "chr", "chra", "chrac"))
    identityKeys("chr")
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

    // Nguyen am-marker-nguyen am v7.12: marker literal
    // identity vo dieu kien, khong mat/dao chu khac.
    for (raw in listOf(
        "asa", "ese", "oso", "isi", "usu", "ysy",
        "ase", "esa", "ise", "use", "osa", "uyse",
    )) finalForm(raw, raw)
    finalForm("asi", "asi")  // v7.12 VMV literal, ais=ái
    finalForm("asu", "asu")  // v7.12 VMV literal, aus=áu
    finalForm("osi", "osi")  // v7.12 VMV literal, ois=ói
    finalForm("oas", "oá")
    finalForm("ies", "ié")
    finalForm("ues", "ué")

    // Marker truoc nguyen am literal; w/o don literal.
    for (raw in listOf(
        "hso", "phjee", "sfa", "hra", "wo", "woi", "wa",
        "we", "w", "o", "keue", "dad", "dodori", "hoacw",
    )) identityKeys(raw)

    // Telex chuan giu nguyen.
    for ((raw, want) in listOf(
        "vieets" to "viết", "hoawjc" to "hoặc",
        "tieengs" to "tiếng", "nguyeenx" to "nguyễn",
        "chaof" to "chào", "dduowcj" to "được",
        "truowngf" to "trường", "quas" to "quá",
        "gias" to "giá", "has" to "há", "pheej" to "phệ",
        "aas" to "ấ", "ees" to "ế", "oos" to "ố",
        "aws" to "ắ", "ows" to "ớ", "uws" to "ứ",
        "dda" to "đa", "dduowngf" to "đường",
    )) finalForm(raw, want)

    // Viet hoa / Caps.
    finalForm("Vieets", "Viết")
    finalForm("VIEETS", "VIẾT")
    finalForm("Office", "Office")
    finalForm("OFFICE", "OFFICE")
    finalForm("Degree", "Degree")
    finalForm("DEGREE", "DEGREE")
    finalForm("Daddy", "Daddy")
    finalForm("WhatsApp", "WhatsApp")
    finalForm("Casse", "Case")

    // Bien commit = display, editor NFC/NFD, ke ca so.
    boundary("degree", "degree")
    boundary("daddy", "daddy")
    boundary("character", "character")
    boundary("casse", "case")
    boundary("office", "office")
    boundary("vieets", "viết")
    boundary("whatsapp", "whatsapp")

    // Xoa-go lai o tang engine.
    checkEq(
        "backspace degree",
        TelexEngine.backspace("degree"), "degre",
    )
    finalForm("degre", "degre")
    finalForm("degree", "degree")
    checkEq(
        "backspace daddy",
        TelexEngine.backspace("daddy"), "dadd",
    )
    finalForm("dadd", "dadd")

    // Doan Anh-Viet dai: commit tung token + space.
    val para = listOf(
        "character" to "character", "office" to "office",
        "degree" to "degree", "daddy" to "daddy",
        "vieets" to "viết", "tieengs" to "tiếng",
        "whatsapp" to "whatsapp", "casse" to "case",
        "dduowngf" to "đường", "voodoo" to "voodoo",
    )
    checkEq(
        "paragraph",
        para.joinToString(" ") {
            TelexEngine.tokenCommitForm(it.first)
        },
        para.joinToString(" ") { it.second },
    )

    // Ho tester doc lap: bosses/kissed/puffed/xoxo/jaja
    // da identity o v7.10; buzzed/staffs/cliffs/
    // quarrelled/cofffee sua v7.11. USA/SOS/a-lap la
    // tradeoff oracle khoa (HAS, aaaa=aaa).
    for ((raw, want) in listOf(
        "bosses" to "bosses", "kissed" to "kissed",
        "buzzed" to "buzzed", "staffs" to "staffs",
        "cliffs" to "cliffs", "puffed" to "puffed",
        "stuffs" to "stuffs", "jazzed" to "jazzed",
        "xoxo" to "xoxo", "jaja" to "jaja",
        "quarrelled" to "quarrelled",
        "squirrel" to "squirrel", "cofffee" to "coffee",
        "asssee" to "assee", "USA" to "USA", "SOS" to "SÓ",
        "aaaaaaaaaa" to "aaaaaaaaa", "class" to "clas",
        "room" to "rôm",
    )) finalForm(raw, want)

    println("echo escape v7.11 harness: $passed pass, $failed fail")
    if (failed > 0) kotlin.system.exitProcess(1)
}
