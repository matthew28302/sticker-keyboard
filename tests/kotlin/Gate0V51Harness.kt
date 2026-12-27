// Gate 0 v5.1 mirror Kotlin: oracle dong nhat r58 (pp identity,
// ss/ff/rr display don, commit khoi phuc co dieu kien, ba phim
// escape, nhieu nhom nguyen am khong marker identity).
import com.meowlish.stickerkeyboard.telex.TelexEngine

private var checks = 0
private var failures = 0

private fun expect(raw: String, display: String, commit: String = display) {
    checks++
    val gotD = TelexEngine.compose(raw)
    val gotC = TelexEngine.composeForCommit(raw)
    if (gotD != display || gotC != commit) {
        failures++
        if (failures <= 40) {
            println("FAIL $raw want $display/$commit got $gotD/$gotC")
        }
    }
}

private fun expectKeys(seq: String, wants: List<String>) {
    var buf = ""
    for ((index, ch) in seq.withIndex()) {
        buf += ch
        checks++
        val got = TelexEngine.compose(buf)
        if (got != wants[index]) {
            failures++
            if (failures <= 40) {
                println("FAIL keys $buf want ${wants[index]} got $got")
            }
        }
    }
}

fun main() {
    expectKeys("happy", listOf("h", "ha", "hap", "happ", "happy"))
    expectKeys(
        "database",
        listOf("d", "da", "dat", "data", "datab", "databa", "databas", "database"),
    )
    expectKeys("affuck", listOf("a", "à", "af", "afu", "afuc", "afuck"))
    expectKeys("office", listOf("o", "ò", "of", "ofi", "ofic", "ofice"))
    expectKeys(
        "mission",
        listOf("m", "mi", "mí", "mis", "misi", "misio", "mision"),
    )
    expectKeys("coffee", listOf("c", "co", "cò", "cof", "cofe", "cofee"))
    expectKeys("push", listOf("p", "pu", "pú", "push"))
    expectKeys("lux", listOf("l", "lu", "lũ"))
    expectKeys("test", listOf("t", "te", "té", "tét"))
    expectKeys("dodori", listOf("d", "do", "đo", "đô", "đổ", "đổi"))
    expectKeys("hoawjc", listOf("h", "ho", "hoa", "hoă", "hoặ", "hoặc"))
    expectKeys("tasss", listOf("t", "ta", "tá", "tas", "tass"))
    expectKeys("quas", listOf("q", "qu", "qua", "quá"))
    expectKeys("giowf", listOf("g", "gi", "gio", "giơ", "giờ"))
    for ((raw, disp, com) in listOf(
        Triple("office", "ofice", "office"),
        Triple("mission", "mision", "mission"),
        Triple("coffee", "cofee", "coffee"),
        Triple("hassle", "hasle", "hassle"),
        Triple("password", "pasword", "password"),
        Triple("lesson", "leson", "lesson"),
        Triple("giraffe", "girafe", "giraffe"),
        Triple("effect", "efect", "effect"),
        Triple("successful", "succesful", "successful"),
        Triple("hassoffice", "hasofice", "hassoffice"),
        Triple("assaffuck", "asafuck", "assafuck"),
        Triple("nguyeenxlesson", "nguyễnleson", "nguyễnlesson"),
        Triple("duowngsupport", "dươngsupport", "dươngsupport"),
        Triple("stuff", "stuf", "stuf"),
        Triple("glass", "glas", "glas"),
        Triple("tesst", "test", "test"),
        Triple("canssbase", "cansbase", "cansbase"),
        Triple("stufff", "stuff", "stuff"),
        Triple("hasssle", "hassle", "hassle"),
        Triple("data", "data", "data"),
        Triple("forest", "forest", "forest"),
        Triple("safari", "safari", "safari"),
        Triple("summer", "summer", "summer"),
        Triple("yellow", "yellow", "yellow"),
        Triple("support", "support", "support"),
        Triple("balloon", "balloon", "balloon"),
        Triple("moon", "môn", "môn"),
        Triple("seen", "sên", "sên"),
        Triple("tieengs", "tiếng", "tiếng"),
        Triple("truowngf", "trường", "trường"),
        Triple("nguowif", "người", "người"),
        Triple("vieetj", "việt", "việt"),
        Triple("gafan", "gần", "gần"),
        Triple("cafau", "cầu", "cầu"),
        Triple("duowcdj", "được", "được"),
        Triple("chusis", "chusis", "chusis"),
        Triple("dataa", "data", "data"),
        Triple("canww", "canw", "canw"),
        Triple("dadd", "dad", "dad"),
        // vong 2 r58: ba phim escape cuoi am tiet Viet
        Triple("asss", "ass", "ass"),
        Triple("tasss", "tass", "tass"),
        Triple("casss", "cass", "cass"),
        Triple("offf", "off", "off"),
        Triple("thasss", "thass", "thass"),
        Triple("glasss", "glass", "glass"),
        Triple("offfice", "office", "office"),
        Triple("tassssle", "tasssle", "tasssle"),
        // onset qu/gi
        Triple("quas", "quá", "quá"),
        Triple("quangs", "quáng", "quáng"),
        Triple("quyeenr", "quyển", "quyển"),
        Triple("quyenr", "quyển", "quyển"),
        Triple("quxe", "quẽ", "quẽ"),
        Triple("gias", "giá", "giá"),
        Triple("giangs", "giáng", "giáng"),
        Triple("giauf", "giàu", "giàu"),
        Triple("giuwowngf", "giường", "giường"),
        Triple("giowf", "giờ", "giờ"),
        Triple("giuwx", "giữ", "giữ"),
        // rule dd/ee don le
        Triple("address", "addres", "addres"),
        Triple("addresss", "address", "address"),
        Triple("middle", "middle", "middle"),
        Triple("ladder", "ladder", "ladder"),
        Triple("sudden", "sudden", "sudden"),
        Triple("deer", "deer", "deer"),
        Triple("peer", "peer", "peer"),
        Triple("cheer", "cheer", "cheer"),
        Triple("dee", "dê", "dê"),
        Triple("ddas", "đá", "đá"),
        Triple("dewr", "dể", "dể"),
        Triple("ddeer", "để", "để"),
        Triple("duowngsss", "dươngss", "dươngss"),
        Triple("nguyeenlesson", "nguyênleson", "nguyênlesson"),
        Triple("ddangslesson", "đángleson", "đánglesson"),
        Triple("bieenlesson", "biênleson", "biênlesson"),
        Triple("seenlesson", "seenleson", "seenlesson"),
    )) expect(raw, disp, com)
    for (d in listOf(
        "bb", "cc", "gg", "hh", "kk", "ll", "mm", "nn", "pp",
        "qq", "tt", "vv", "yy",
    )) {
        expect("su${d}er", "su${d}er")
        expect("su${d}ort", "su${d}ort")
        expect("a${d}ly", "a${d}ly")
    }
    println("Gate0V51 Kotlin: $checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
