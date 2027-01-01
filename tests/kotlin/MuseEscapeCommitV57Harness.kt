// v5.7 mirror Kotlin: escape doi marker + e cam (+hau to
// bien to s/d/ly/ful/less/ness/ment/.../digit: musses=muses,
// mussed=mused, mussely=musely, musse2=muse2, liffed=lifed)
// commit khong hoi sinh phim escape; doi that (office/
// mission/coffee/giraffe/masse, ke ca +s/d) van khoi phuc
// doi. Danh doi pierre/terre (+pierres/terres/pierre2) chot
// don; ba phim marker (pierrres/terrres) lay lai doi that.
// v7.5: dang hep ca+ss/ff+e (casse/caffe) la escape
// huy dau chot don case/cafe; stem CV khac giu restore.
// Hau to khong bien to (mussel/possess/possession/
// terrestrial/coffees/surreal) va er/est (lesser) giu doi.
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
            println("FAIL keys $buf want ${wants[index]} got $got")
        }
    }
}

fun main() {
    expectKeys("musse", listOf("m", "mu", "mú", "mus", "muse"))
    expect("musse", "muse")
    expect("Musse", "Muse")
    expect("MUSSE", "MUSE")
    for ((raw, want) in listOf(
        "nosse" to "nose", "usse" to "use", "rosse" to "rose",
        "risse" to "rise", "fusse" to "fuse", "liffe" to "life",
        "morre" to "more", "herre" to "here", "firre" to "fire",
        "surre" to "sure", "fixxe" to "fixe", "ajje" to "aje",
        "cajje" to "caje", "mazze" to "maze", "axxe" to "axe",
        "posse" to "pose",
    )) expect(raw, want)
    // Vong 2: hau to s/d/ly/digit + phai sinh (tester list).
    for ((raw, want) in listOf(
        "musses" to "muses", "mussed" to "mused",
        "mussely" to "musely", "musse2" to "muse2",
        "nosses" to "noses", "rosses" to "roses",
        "surres" to "sures", "fixxed" to "fixed",
        "fixxes" to "fixes", "liffed" to "lifed",
        "usses" to "uses", "ussed" to "used",
        "ussely" to "usely", "liffes" to "lifes",
        "liffely" to "lifely", "liffed2" to "lifed2",
        "herres" to "heres", "morres" to "mores",
        "surrely" to "surely", "axxes" to "axes",
        "axxed" to "axed", "ajjes" to "ajes",
        "mazzes" to "mazes", "posses" to "poses",
        "possed" to "posed", "musses2" to "muses2",
        "mussed2" to "mused2", "mussely2" to "musely2",
        "musse_2" to "muse_2", "musse-2" to "muse-2",
        "musse2s" to "muse2s", "musseful" to "museful",
        "mussement" to "musement", "mussehood" to "musehood",
        "mussewise" to "musewise", "musseship" to "museship",
        "mussedom" to "musedom", "musselike" to "muselike",
        "mussedly" to "musedly", "MUSSES" to "MUSES",
        "Mussely" to "Musely", "MUSSE2" to "MUSE2",
        "Liffed" to "Lifed",
    )) expect(raw, want)
    expect("musselessly", "muselesly", "muselessly")
    for ((raw, disp, commit) in listOf(
        Triple("office", "ofice", "office"),
        Triple("mission", "mision", "mission"),
        Triple("coffee", "cofee", "coffee"),
        Triple("hassle", "hasle", "hassle"),
        Triple("lesson", "leson", "lesson"),
        Triple("cassy", "casy", "cassy"),
        Triple("giraffe", "girafe", "giraffe"),
        Triple("traffic", "trafic", "traffic"),
        Triple("asset", "aset", "asset"),
        Triple("masse", "mase", "masse"),
        Triple("finesse", "finese", "finesse"),
        Triple("mousse", "mouse", "mousse"),
        Triple("amusse", "amuse", "amusse"),
        Triple("confusse", "confuse", "confusse"),
        Triple("possse", "posse", "posse"),
        Triple("mussse", "musse", "musse"),
        Triple("offices", "ofices", "offices"),
        Triple("missions", "misions", "missions"),
        Triple("coffees", "cofees", "coffees"),
        Triple("hassles", "hasles", "hassles"),
        Triple("lessons", "lesons", "lessons"),
        Triple("masses", "mases", "masses"),
        Triple("massed", "mased", "massed"),
        Triple("finesses", "fineses", "finesses"),
        Triple("mousses", "mouses", "mousses"),
        Triple("giraffes", "girafes", "giraffes"),
        Triple("giraffed", "girafed", "giraffed"),
        Triple("amusses", "amuses", "amusses"),
        Triple("confusses", "confuses", "confusses"),
        Triple("mussel", "musel", "mussel"),
        Triple("mussels", "musels", "mussels"),
        Triple("russell", "rusell", "russell"),
        Triple("brussels", "brusels", "brussels"),
        Triple("possession", "posesion", "possession"),
        Triple("possessions", "posesions", "possessions"),
        Triple("possessed", "posesed", "possessed"),
        Triple("possess", "poses", "posses"),
        Triple("terrestrial", "terestrial", "terrestrial"),
        Triple("terrence", "terence", "terrence"),
        Triple("surreal", "sureal", "surreal"),
        Triple("lesser", "leser", "lesser"),
        Triple("lessest", "lesest", "lessest"),
        Triple("musser", "muser", "musser"),
        Triple("fixxer", "fixer", "fixxer"),
        Triple("pierre", "piere", "piere"),
        Triple("terre", "tere", "tere"),
        Triple("pierres", "pieres", "pieres"),
        Triple("terres", "teres", "teres"),
        Triple("pierre2", "piere2", "piere2"),
        Triple("pierrre", "pierre", "pierre"),
        Triple("terrre", "terre", "terre"),
        Triple("pierrres", "pierres", "pierres"),
        Triple("terrres", "terres", "terres"),
        Triple("possses", "posses", "posses"),
    )) expect(raw, disp, commit)
    // Escape modifier aa/ee/oo/aw/ow/uw/dd commit = display.
    for ((raw, want) in listOf(
        "dataa" to "dataa", "aaa" to "aa", "seee" to "see",
        "gooo" to "goo", "aww" to "aw", "canww" to "canw",
        "oww" to "ow", "coww" to "cow", "uww" to "uw",
        "muww" to "muw", "ddd" to "dd", "dadd" to "dadd",
    )) expect(raw, want)
    expect("shop", "shop")
    expect("pheej", "phệ")
    expect("happy", "happy")
    expect("database", "database")
    expect("afuck", "afuck")
    // Ma tran sinh giong Python: onset x nguyen am x marker
    // x e cam (+hau to bien to), xet escape o stem.
    var nEscape = 0
    var nRestore = 0
    for (suffix in listOf("e", "es", "ed", "ely", "e2", "eful",
        "ement")) for (onset in listOf(
        "", "b", "c", "ch", "d", "g", "h", "k", "l", "m", "n",
        "ng", "nh", "p", "ph", "qu", "r", "s", "t", "th", "tr", "v",
    )) for (vowel in "aeiouy") for (marker in "sfrxj") {
        val stem = onset + vowel + marker + marker + "e"
        val single = onset + vowel + marker + "e"
        val raw = onset + vowel + marker + marker + suffix
        val disp = TelexEngine.compose(raw)
        val commit = TelexEngine.composeForCommit(raw)
        checks++
        // v7.5 oracle hep ca+ss/ff+e (casse/caffe) escape.
        if (TelexEngine.compose(single) !=
            TelexEngine.compose(stem) || marker in "xj" ||
            raw == "casse" || raw == "caffe"
        ) {
            nEscape++
            if (commit != disp) {
                failures++
                if (failures <= 40) {
                    println("FAIL matrix escape $raw $disp/$commit")
                }
            }
        } else if (TelexEngine.compose(stem) == single) {
            nRestore++
            if (commit != raw) {
                failures++
                if (failures <= 40) {
                    println("FAIL matrix restore $raw $disp/$commit")
                }
            }
        }
    }
    println("matrix: $nEscape escape, $nRestore restore")
    println("muse escape kotlin: $checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
