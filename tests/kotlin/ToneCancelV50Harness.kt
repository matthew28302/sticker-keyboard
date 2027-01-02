// Harness Kotlin that v5.0: video may that user go
// a f f u c k thay a->a huyen->af->affu->affuc->afuck
// roi giu DEL xoa het, bac logic hien chu doi trung gian
// roi nha o phim cuoi. v5.0: dup phim dau ke nhau la phim
// chuc nang nho trong phien, mo ho hien chu don
// (afu/afuc, ofi/ofic, misi/misio), duoi chung minh chu
// doi that moi hien doi mot lan o phim khep duoi
// (office/mission/coffee), duoi cuoi tu Anh chua chung
// minh (traffic/giraffe/lessen/luffy/passes) chot bang
// composeForCommit. Echo hon hop khong hoc sai region.
// Vong 2 tester KHONG DAT: tien to tch/dge + rr+y truoc
// ck chung minh doi trung gian roi bi xoa o phim khep
// (affatch affatc, affedge affed/affedg, arryck arry;
// 221/540 ca ma tran). Sua: tien to duoi khoa literal
// (nguyen am+t/d, nguyen am+tc/dg, y sau rr) khong chung
// minh luc go, asset/carry/passed chot doi o commit.
// Ma tran 540 kiem tung phim moi tien to o harness nay.
import com.meowlish.stickerkeyboard.ComposingEchoGuard
import com.meowlish.stickerkeyboard.telex.TelexEngine

private var checks = 0
private var failures = 0

private fun expect(name: String, got: Any?, want: Any?) {
    checks++
    if (got != want) {
        failures++
        if (failures <= 40) {
            println("FAIL $name want $want got $got")
        }
    }
}

private fun expectKeys(seq: String, wants: List<String>) {
    var buf = ""
    for ((index, ch) in seq.withIndex()) {
        buf += ch
        expect("keys $seq[$index]", TelexEngine.compose(buf),
            wants[index])
    }
}

fun main() {
    // Duong video + moi dau s/f/r/x/j.
    expectKeys("affuck",
        listOf("a", "à", "af", "afu", "afuc", "afuck"))
    expectKeys("assuck",
        listOf("a", "á", "as", "asu", "asuc", "asuck"))
    expectKeys("arruck",
        listOf("a", "ả", "ar", "aru", "aruc", "aruck"))
    expectKeys("axxuck",
        listOf("a", "ã", "ax", "axu", "axuc", "axuck"))
    expectKeys("ajjuck",
        listOf("a", "ạ", "aj", "aju", "ajuc", "ajuck"))
    expectKeys("affeck",
        listOf("a", "à", "af", "afe", "afec", "afeck"))
    // Vong 2: tien to tch/dge + rr+y sach tung phim.
    expectKeys("affatch",
        listOf("a", "à", "af", "afa", "afat", "afatc",
            "afatch"))
    expectKeys("affedge",
        listOf("a", "à", "af", "afe", "afed", "afedg",
            "afedge"))
    expectKeys("assutch",
        listOf("a", "á", "as", "asu", "asut", "asutc",
            "asutch"))
    expectKeys("affudge",
        listOf("a", "à", "af", "afu", "afud", "afudg",
            "afudge"))
    expectKeys("arryck",
        listOf("a", "ả", "ar", "ary", "aryc", "aryck"))
    // w/dd huy moc/d.
    expect("awwake", TelexEngine.compose("awwake"), "awake")
    expect("dowwnload", TelexEngine.compose("dowwnload"),
        "download")
    expect("dddog", TelexEngine.compose("dddog"), "ddog")
    // Chu doi that: don luc mo ho, doi o phim khep duoi.
    expectKeys("office",
        listOf("o", "ò", "of", "ofi", "ofic", "office"))
    expectKeys("mission",
        listOf("m", "mi", "mí", "mis", "misi", "misio",
            "mission"))
    expectKeys("coffee",
        listOf("c", "co", "cò", "cof", "cofe", "coffee"))
    expectKeys("effect",
        listOf("e", "è", "ef", "efe", "efec", "effect"))
    // Vong sua 2: duoi er/or/ix composing don, commit doi.
    expectKeys("buffer",
        listOf("b", "bu", "bù", "buf", "bufe", "bufer"))
    expectKeys("mirror",
        listOf("m", "mi", "mỉ", "mir", "miro", "miror"))
    expectKeys("error",
        listOf("e", "ẻ", "er", "ero", "eror"))
    expectKeys("muffin",
        listOf("m", "mu", "mù", "muf", "mufi", "muffin"))
    // Vong 2: nguyen am+t/d/y tien to tch/dge/ck, composing
    // don, commit doi (asset/carry/passed/buffet).
    expectKeys("asset",
        listOf("a", "á", "as", "ase", "aset"))
    expectKeys("carry",
        listOf("c", "ca", "cả", "car", "cary"))
    expectKeys("passed",
        listOf("p", "pa", "pá", "pas", "pase", "pased"))
    expectKeys("buffet",
        listOf("b", "bu", "bù", "buf", "bufe", "bufet"))
    expectKeys("assets",
        listOf("a", "á", "as", "ase", "aset", "assets"))
    expectKeys("carrying",
        listOf("c", "ca", "cả", "car", "cary", "caryi",
            "carryin", "carrying"))
    expectKeys("affair",
        listOf("a", "à", "af", "afa", "afai", "affair"))
    expectKeys("affix",
        listOf("a", "à", "af", "afi", "afix"))
    expectKeys("suffuse",
        listOf("s", "su", "sù", "suf", "sufu", "sufus",
            "suffuse"))
    expectKeys("issue",
        listOf("i", "í", "is", "isu", "issue"))
    expectKeys("missing",
        listOf("m", "mi", "mí", "mis", "misi", "misin",
            "missing"))
    expectKeys("correct",
        listOf("c", "co", "cỏ", "cor", "core", "corec",
            "correct"))
    expectKeys("assign",
        listOf("a", "á", "as", "assi", "assig", "assign"))
    expectKeys("hassle",
        listOf("h", "ha", "há", "has", "hasl", "hassle"))
    // Chot commit chu doi duoi cuoi tu.
    for ((raw, want) in listOf(
        "traffic" to "traffic", "giraffe" to "giraffe",
        "lessen" to "lessen", "luffy" to "luffy",
        "passes" to "passes", "possess" to "possess",
        "affuck" to "afuck", "office" to "office",
        "asset" to "asset", "carry" to "carry",
        "buffer" to "buffer", "mirror" to "mirror",
        "error" to "error", "affix" to "affix",
        "assaffuck" to "asafuck", "assoff" to "asof",
        "affass" to "afas",
        "affuckassuck" to "afuckasuck",
        "officeassuck" to "officeasuck",
        "assuckoffice" to "asuckoffice",
        "assassin" to "assassin", "assess" to "assess",
        "mississippi" to "mississippi",
        "effectiveness" to "effectiveness",
        "assessment" to "assessment",
        "passed" to "passed", "buffet" to "buffet",
        "cassat" to "casat", "affatch" to "afatch",
        "affedge" to "afedge", "arryck" to "aryck",
    )) {
        expect("commit $raw",
            TelexEngine.composeForCommit(raw), want)
    }
    expect("composing traffic",
        TelexEngine.compose("traffic"), "trafic")
    // Giu nguyen cot loi.
    for ((raw, want) in listOf(
        "push" to "push", "pussh" to "push",
        "task" to "task", "tassk" to "task",
        "music" to "music", "casino" to "casino",
        "choxo" to "chỗ", "hoawjc" to "hoặc",
        "dodori" to "đổi", "lux" to "lũ",
        "forward" to "forward", "fortress" to "fortress",
        "offfice" to "office", "misssion" to "mission",
        "cofffee" to "coffee",
    )) {
        expect("compose $raw", TelexEngine.compose(raw), want)
    }
    // Phien huy dau: vi tri + proven/pending/literal tail.
    expect("cancel index af+f",
        TelexEngine.toneCancelDisplayIndex("af", 'f'), 1)
    expect("cancel index a+f",
        TelexEngine.toneCancelDisplayIndex("a", 'f'), -1)
    expect("proven office",
        TelexEngine.isToneCancelProvenDouble("office"), true)
    expect("pending offic",
        TelexEngine.isToneCancelPendingSingle("offic"), true)
    expect("literal tail affuck",
        TelexEngine.isToneCancelLiteralTail("affuck"), true)
    expect("literal tail pussh",
        TelexEngine.isToneCancelLiteralTail("pussh"), true)
    // Vong sua 2 loi 3: hai lan huy dau tung phim chu don.
    expectKeys("assaffuck",
        listOf("a", "á", "as", "assa", "assaf", "assaf",
            "assaffu", "assaffuc", "asafuck"))
    expectKeys("assoff",
        listOf("a", "á", "as", "asso", "assof", "assof"))
    expectKeys("affassuck",
        listOf("a", "à", "af", "affa", "affas", "affas",
            "affassu", "affassuc", "afasuck"))
    expect("composing assessment",
        TelexEngine.compose("assessment"), "asesment")
    expect("sessions assaffuck",
        TelexEngine.toneCancelSessions("assaffuck").map {
            Triple(it.key, it.index, it.proven)
        },
        listOf(Triple('s', 1, false), Triple('f', 3, false)))
    expect("cancel index assaf+f",
        TelexEngine.toneCancelDisplayIndex("assaf", 'f'), 3)
    // Vong sua 2 loi 5: collapse manh duoi tran buffer.
    expect("collapse affuckaffuck",
        TelexEngine.collapseLiteralTail("affuckaffuck"),
        "afuckafuck")
    expect("collapse traffic commit",
        TelexEngine.collapseLiteralTail(
            "traffic", forCommit = true), "traffic")
    expect("collapse affix",
        TelexEngine.collapseLiteralTail("affix"), "afix")
    expect("collapse affix commit",
        TelexEngine.collapseLiteralTail(
            "affix", forCommit = true), "affix")
    // Backspace engine.
    expect("bs affuck", TelexEngine.backspace("affuck"),
        "afuc")
    expect("bs pussh", TelexEngine.backspace("pussh"), "pus")
    expect("bs office", TelexEngine.backspace("office"),
        "offic")
    expect("bs mission", TelexEngine.backspace("mission"),
        "missio")
    // Ma tran 540 chuoi (6 nguyen am truoc x 5 dau x 6
    // nguyen am duoi x ck/tch/dge): kiem TUNG PHIM moi
    // tien to, khong phim nao hien chu doi trung gian.
    val toned = mapOf(
        'a' to "áàảãạ", 'e' to "éèẻẽẹ", 'i' to "íìỉĩị",
        'o' to "óòỏõọ", 'u' to "úùủũụ", 'y' to "ýỳỷỹỵ",
    )
    var matrix = 0
    var matrixPrefixes = 0
    for (pre in "aeiouy") {
        for ((toneIndex, tone) in "sfrxj".withIndex()) {
            for (tail in "aeiouy") {
                for (dig in listOf("ck", "tch", "dge")) {
                    val seq = "$pre$tone$tone$tail$dig"
                    val wants = listOf(
                        "$pre",
                        toned.getValue(pre)[toneIndex]
                            .toString(),
                        "$pre$tone",
                        "$pre$tone$tail",
                    ) + (1..dig.length).map { k ->
                        "$pre$tone$tail${dig.substring(0, k)}"
                    }
                    matrix++
                    matrixPrefixes += wants.size
                    expectKeys(seq, wants)
                    expect("matrix commit $seq",
                        TelexEngine.composeForCommit(seq),
                        "$pre$tone$tail$dig")
                }
            }
        }
    }
    println("matrix540: sequences=$matrix " +
        "prefixes=$matrixPrefixes")
    // Echo guard: hon hop candidates cu + selection moi
    // khong hoc sai region, khong chot oan; co/gian cung
    // diem bat dau khong chot; nhay that thi chot.
    expect("region mixed echo",
        ComposingEchoGuard.regionStartAfter(
            10, 0, 5, 5, 15, 15), 10)
    expect("region same echo",
        ComposingEchoGuard.regionStartAfter(
            -1, 10, 15, 5, 15, 15), 10)
    expect("finish shrink echo",
        ComposingEchoGuard.shouldFinishComposing(
            6, 5, 10, 16, 16, 10, 16), false)
    expect("finish grow echo",
        ComposingEchoGuard.shouldFinishComposing(
            5, 6, 10, 15, 15, 10, 15), false)
    expect("finish stale echo",
        ComposingEchoGuard.shouldFinishComposing(
            6, 5, 10, 3, 3, 0, 5), false)
    expect("finish real jump",
        ComposingEchoGuard.shouldFinishComposing(
            6, 5, 10, 30, 30, 10, 15), true)
    // Vong sua 2 loi 4: selection chua biet giu region cu,
    // khong chot buffer.
    expect("region unknown selection",
        ComposingEchoGuard.regionStartAfter(
            10, 0, 5, 5, -1, -1), 10)
    expect("finish unknown selection",
        ComposingEchoGuard.shouldFinishComposing(
            5, 5, 10, -1, -1, 10, 15), false)
    println("tone_cancel_v50_harness: checks=$checks " +
        "failures=$failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
