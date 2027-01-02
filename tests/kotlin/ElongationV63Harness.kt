import com.meowlish.stickerkeyboard.telex.TelexEngine

// Harness Kotlin that cho keo dai nguyen am sau am tiet co
// dau (v6.3 vong 2-3): mirror oracle Python
// tests/elongation_toned_v63_test.py o muc named cases +
// moi tone/modifier/onset mau, display = commit.
fun main() {
    var checks = 0
    var failures = 0
    fun expect(raw: String, want: String) {
        checks++
        val got = TelexEngine.compose(raw)
        val commit = TelexEngine.composeForCommit(raw)
        if (got != want || commit != want) {
            failures++
            println("FAIL $raw want=$want got=$got commit=$commit")
        }
    }
    val named = mapOf(
        "dajaaaaa" to "dạaaaaa", "dasaaa" to "dáaaa",
        "deseee" to "déeee", "dosooo" to "dóooo",
        "dusuuu" to "dúuuu", "dysyyy" to "dýyyy",
        "ddisiii" to "đíiii", "hoajaaa" to "hoạaaa",
        "ddasiii" to "đáiii", "ddasee" to "đáee",
        "casaa" to "cáaa", "casaaa" to "cáaaa",
        "dajaa" to "dạaa", "chusuu" to "chúuu",
        "choxoo" to "chõoo", "tansaaa" to "tánaaa",
        "nguyeenxeee" to "nguyễneee",
        "daasaaa" to "dấaaa", "daajaa" to "dậaa",
        "taisiii" to "táiiii", "ausaa" to "áuaa",
        "oisoo" to "óioo", "uwseee" to "ứeee",
        "daja" to "daja", "casa" to "casa", "dasa" to "dasa",
        "dusu" to "dusu", "ddasi" to "ddasi",
        "dysy" to "dysy", "ddisi" to "ddisi",
        "hoaja" to "hoaja", "tansa" to "tansa",
        "daaa" to "daa", "seee" to "see",
        "isee" to "íee", "usoo" to "úoo", "usee" to "úee",
        "usaa" to "úaa", "uysee" to "uýee",
        "gisaa" to "gíaa", "gisoo" to "gíoo",
        "doajaaa" to "doạaaa", "dojaaa" to "dọaaa",
        "djoaaa" to "djoaa", "doajaa" to "doạaa",
        "dojaa" to "dọaa", "khoreee" to "khỏeee",
        "thusyyy" to "thúyyy", "gisuuu" to "gíuuu",
        "gisyyy" to "gíyyy", "uasaaa" to "úaaaa",
        "ieseee" to "iéeee",
        "ascii" to "ascii", "estee" to "estee",
        "tansaa" to "tansaa", "nguyeenxee" to "nguyênxee",
        "tieengsaa" to "tiêngsaa",
        "duowngsoo" to "dươngsoo",
        "ddiscii" to "đícii", "uscwuu" to "uscwuu",
        "shop" to "shop", "pheej" to "phệ",
        "keue" to "keue", "dessign" to "design",
        "musse" to "musse", "welcome" to "welcome",
        "window" to "window", "download" to "download",
    )
    for ((raw, want) in named) expect(raw, want)
    // Moi tone x nguyen am don x lap 2-8 (onset d/dd/ngh/qu/gi)
    val toneOut = mapOf(
        'a' to "aáàảãạ", 'e' to "eéèẻẽẹ", 'i' to "iíìỉĩị",
        'o' to "oóòỏõọ", 'u' to "uúùủũụ", 'y' to "yýỳỷỹỵ",
    )
    for (onset in listOf("d", "dd", "ngh", "qu", "gi", "ch")) {
        for ((v, tones) in toneOut) {
            if (onset == "ngh" && v !in "ei") continue
            if (onset == "gi" && v in "ie") continue
            if (onset == "qu" && v == 'u') continue
            for ((i, tk) in "sfrxj".withIndex()) {
                val base = onset + v + tk
                val wantBase = (if (onset == "dd") "đ" else onset) +
                    tones[i + 1]
                for (r in 2..8) {
                    expect(base + v.toString().repeat(r),
                        wantBase + v.toString().repeat(r))
                }
            }
        }
    }
    // Modifier co dau: aa/ee/oo/aw/ow/uw lap nguyen am tran
    val mods = listOf(
        Triple("daas", "dấ", 'a'), Triple("dees", "dế", 'e'),
        Triple("doos", "dố", 'o'), Triple("daws", "dắ", 'a'),
        Triple("dows", "dớ", 'o'), Triple("duws", "dứ", 'u'),
        Triple("dduowngs", "đướng", 'o'),
        Triple("nguyeenx", "nguyễn", 'e'),
    )
    // Co coda (dduowngs/nguyeenx) run 2 khong reinterpret:
    // fallback exact, run >= 3 keo dai.
    val coda2 = mapOf(
        "dduowngs" to "dduowngso",
        "nguyeenx" to "nguyeenxe",
    )
    for ((base, wantBase, v) in mods) {
        for (r in 2..8) {
            if (r == 2 && base in coda2) {
                expect(base + v.toString().repeat(r),
                    coda2.getValue(base))
            } else {
                expect(base + v.toString().repeat(r),
                    wantBase + v.toString().repeat(r))
            }
        }
    }
    // Luot mo moi vi tri dau: oa/oe/uy lap 2-8 exact
    for ((paths, wantBase, v) in listOf(
        Triple(listOf("doaj", "doja", "djoa"), "doạ", 'a'),
        Triple(listOf("khoer", "khore", "khroe"), "khoẻ", 'e'),
        Triple(listOf("thuys", "thusy", "thsuy"), "thuý", 'y'),
        Triple(listOf("hoaj", "hoja", "hjoa"), "hoạ", 'a'),
    )) {
        for (path in paths) {
            for (r in 2..8) {
                expect(path + v.toString().repeat(r),
                    wantBase + v.toString().repeat(r))
            }
        }
    }
    println("ElongationV63Harness checks=$checks failures=$failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
