// v6.7 mirror Kotlin: phim dau la thanh vien cum onset la chu
// noi dung (drama/drive/bring/three/chrome identity tung phim),
// dau tha tu do la phim dau go moi, khong lay chu cu thuoc
// onset lam dau. Cum khong hop le (hra/sra/dsa/phsa) van tha
// dau sau onset; onset Viet (tra/tras/cha/gia/qua) doc Viet.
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

private fun identityKeys(seq: String) {
    var buf = ""
    for ((index, ch) in seq.withIndex()) {
        buf += ch
        checks++
        val got = TelexEngine.compose(buf)
        if (got != seq.substring(0, index + 1)) {
            failures++
            if (failures <= 40) {
                println("FAIL keys $buf want ${seq.substring(0, index + 1)} got $got")
            }
        }
    }
    expect(seq, seq)
}

fun main() {
    // Template cum doc lap voi engine.
    val obstruents = "bcdfgkptvz"
    val liquids = "lr"
    val digraphHeads = listOf("ch", "sh", "th", "ph", "kh", "gh")
    val clusters = mutableListOf<String>()
    for (a in obstruents) for (b in liquids) clusters.add("$a$b")
    for (a in obstruents) for (b in liquids) clusters.add("s$a$b")
    for (d in digraphHeads) for (b in liquids) clusters.add("$d$b")
    val foreign = clusters.filter { it != "tr" }
    val forms = listOf(
        "a", "e", "i", "o", "u", "y", "ai", "ao", "au", "ay",
        "eo", "ia", "io", "iu", "oi", "ua", "ui", "aa", "ee",
        "oo", "aw", "ow", "uw", "ie", "uo", "ue", "ieu", "uoi",
    )
    for (cluster in foreign) {
        for (form in forms) identityKeys(cluster + form)
        for (tone in "sfrxj") {
            for (vowel in "aeiou") {
                identityKeys("$cluster$tone$vowel")
                identityKeys("$cluster$vowel$tone")
                if (!(cluster == "fr" && tone in "rx")) {
                    identityKeys("$tone$cluster$vowel")
                }
            }
        }
    }
    for (raw in listOf(
        "drama", "drive", "dragon", "drop", "drug", "dry",
        "trend", "travel", "problem", "project", "group",
        "great", "price", "print", "frame", "front", "bring",
        "broken", "browser", "chrome", "three", "phrase",
        "crash", "prank", "street", "screen", "spring",
        "strong", "splash", "split", "squad", "square",
        "proton", "android", "happy", "database", "shop", "shoes",
        "fresh", "from", "frog", "fly", "java", "japan",
        "json", "nginx", "github", "docker", "kubernetes",
        "framework", "frontend", "backend", "Drama", "DRAMA",
        "Three", "Chrome", "Bring", "Drop", "Trend",
    )) identityKeys(raw)

    // Onset Viet that doc Viet, cum khong hop le tha dau tu do.
    for ((raw, want) in listOf(
        "tra" to "tra", "tras" to "trá", "trar" to "trả",
        "traa" to "trâ", "tree" to "trê", "trie" to "triê",
        "cha" to "cha", "chas" to "chá", "pha" to "pha",
        "phas" to "phá", "tha" to "tha", "thas" to "thá",
        "kha" to "kha", "khas" to "khá", "nha" to "nha",
        "nhas" to "nhá", "nga" to "nga", "ngas" to "ngá",
        "ghe" to "ghe", "ghes" to "ghé", "nghe" to "nghe",
        "nghes" to "nghé", "gia" to "gia", "gias" to "giá",
        "gie" to "giê", "qua" to "qua", "quas" to "quá",
        "hra" to "hả", "sra" to "sả", "xra" to "xả",
        "mra" to "mả", "nra" to "nả", "lra" to "lả",
        "ngra" to "ngả", "nhra" to "nhả", "gira" to "giả",
        "qura" to "quả", "hsa" to "há", "dsa" to "dá",
        "phsa" to "phá", "trsa" to "trá", "chsa" to "chá",
        "gisa" to "giá", "qusa" to "quá", "ddsa" to "đá",
        "ddra" to "đả", "dar" to "dả", "car" to "cả",
        "gar" to "gả", "bar" to "bả", "par" to "pả",
        "pheej" to "phệ", "phjee" to "phệ", "keue" to "kêu",
        "dodori" to "đổi", "hoawjc" to "hoặc",
        "tieengs" to "tiếng", "vieetj" to "việt",
        "nguyeenx" to "nguyễn", "dessign" to "design",
        "musse" to "muse", "dajaaaaa" to "dạaaaaa",
        "doajaaa" to "doạaaa",
    )) expect(raw, want)
    for (raw in listOf("welcome", "window", "download", "afuck")) {
        expect(raw, raw)
    }
    expect("office", "ofice", "office")
    expect("traffic", "trafic", "traffic")
    expect("giraffe", "girafe", "giraffe")

    println("OnsetClusterV67Harness checks=$checks failures=$failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
