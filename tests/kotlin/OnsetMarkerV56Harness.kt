// v5.6 mirror Kotlin: phim dau lam onset khong thanh dau thanh
// nguyen am phia sau (shop/show/shoes identity tung phim), dau
// sau onset Viet / sau nguyen am van an (hso, has, pheej).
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
    expectKeys("shop", listOf("s", "sh", "sho", "shop"))
    expectKeys("shops", listOf("s", "sh", "sho", "shop", "shops"))
    expectKeys("show", listOf("s", "sh", "sho", "show"))
    expectKeys("shoes", listOf("s", "sh", "sho", "shoe", "shoes"))
    expectKeys("spa", listOf("s", "sp", "spa"))
    expectKeys("snow", listOf("s", "sn", "sno", "snow"))
    expectKeys("stop", listOf("s", "st", "sto", "stop"))
    expectKeys("smile", listOf("s", "sm", "smi", "smil", "smile"))
    expectKeys("school", listOf("s", "sc", "sch", "scho", "schoo", "school"))
    expectKeys("fly", listOf("f", "fl", "fly"))
    expectKeys("fresh", listOf("f", "fr", "fre", "fres", "fresh"))
    expectKeys("from", listOf("f", "fr", "fro", "from"))
    expectKeys("sa", listOf("s", "sa"))
    expectKeys("has", listOf("h", "ha", "há"))
    expectKeys("fas", listOf("f", "fa", "fá"))
    expectKeys("happy", listOf("h", "ha", "hap", "happ", "happy"))
    expectKeys(
        "database",
        listOf("d", "da", "dat", "data", "datab", "databa", "databas", "database"),
    )
    expectKeys("pheej", listOf("p", "ph", "phe", "phê", "phệ"))
    expectKeys("afuck", listOf("a", "à", "afu", "afuc", "afuck"))
    expectKeys("push", listOf("p", "pu", "pú", "push"))
    expectKeys("fish", listOf("f", "fi", "fí", "fish"))
    expectKeys("office", listOf("o", "ò", "of", "offi", "offic", "office"))
    expectKeys(
        "horizon",
        listOf("h", "ho", "hỏ", "hori", "horiz", "horizo", "horizon"),
    )
    for ((raw, want) in listOf(
        "hso" to "hso", "cra" to "cra", "phjee" to "phjee", // v6.7: cra la cum cr identity
        "sfa" to "sfa", "xja" to "xja", "rjac" to "rjac",
        "qusa" to "qusa", "gisa" to "gisa", "ddsa" to "ddsa",
        "dodori" to "dodori", "hoawjc" to "hoặc",
        "tieengs" to "tiếng", "vieetj" to "việt",
        "nguyeenx" to "nguyễn", "lux" to "lũ", "test" to "tét",
    )) expect(raw, want)
    expect("office", "office", "office")
    // Rule tong quat: marker truoc onset + nguyen am (+coda).
    for (marker in "sfrxj") {
        for (onset in "bcdghklmnptv") {
            for (vowel in "aeiouy") {
                for (coda in listOf("", "p", "t", "m", "n")) {
                    val raw = "$marker$onset$vowel$coda"
                    expect(raw, raw)
                }
            }
        }
    }
    for ((onset, vowel) in listOf(
        "ch" to "a", "gh" to "e", "kh" to "o", "ng" to "a",
        "ngh" to "e", "nh" to "a", "ph" to "o", "th" to "a",
        "tr" to "a", "qu" to "a", "gi" to "a",
    )) {
        for (marker in "sfrxj") {
            expect("$marker$onset$vowel", "$marker$onset$vowel")
            for (cut in 1 until onset.length) {
                // Onset tr mo ho: r doc la dau hoi sau onset t/tr
                // (tsra=ta hoi, trra=tra hoi), khoa rieng o duoi.
                if (onset == "tr") continue
                val raw = onset.substring(0, cut) + marker +
                    onset.substring(cut) + vowel
                expect(raw, raw)
            }
        }
    }
    for (onset in "fj") {
        for (marker in "sfrxj") {
            if (marker == onset) continue
            for (vowel in "aeiou") {
                for (coda in listOf("", "m", "p", "t")) {
                    val raw = "$onset$marker$vowel$coda"
                    expect(raw, raw)
                }
            }
        }
    }
    for (raw in listOf(
        "sho", "shop", "show", "spa", "snow", "stop", "fly",
        "squa", "qsua", "gsia", "csha", "dsda", "sdda",
        "sfho", "sni", "fli", "jra", "fra", "fsa", "shoz",
    )) expect(raw, raw)
    for ((raw, want) in listOf(
        "tsra" to "tsra", "tfra" to "tfra", "txra" to "txra",
        "tjra" to "tjra", "trra" to "trra", "hsra" to "hsra",
    )) expect(raw, want)

    // Perf: compose token neo lap lai (cache prefix nhu go that).
    val start = System.nanoTime()
    var sink = 0
    repeat(2000) {
        for (raw in listOf(
            "shop", "shoes", "database", "horizon", "office",
            "nguyeenxlesson", "duowngsupport",
        )) {
            sink += TelexEngine.compose(raw).length
            sink += TelexEngine.composeForCommit(raw).length
        }
    }
    val ms = (System.nanoTime() - start) / 1_000_000
    println("perf kotlin compose x28000 ${ms}ms sink=$sink")
    checks++
    if (ms > 5000) {
        failures++
        println("FAIL perf kotlin ${ms}ms")
    }
    println("OnsetMarkerV56Harness: checks=$checks failures=$failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
