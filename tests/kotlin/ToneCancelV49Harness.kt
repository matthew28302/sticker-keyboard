// Harness Kotlin that v4.9: video may that v4.8 user go
// affuck (a -> a huyen -> af -> affu -> affuck) muon afuck.
// Tester v4.8 chi di duong go thang afuck (a -> a huyen ->
// au huyen -> afuc -> afuck) nen khong thay: phim f thu hai
// huy huyen hien af, go tiep nguyen am u thi guard chu doi
// hoi phim huy thanh ff nhu office/mission/coffee. Rule
// tong quat: duoi nguyen am + ck/tch/dge khong the la chinh
// ta Anh cua chu doi that (ck/tch/dge chi dung ngay sau
// nguyen am ngan, khong sau chu doi + nguyen am) nen la
// phim huy chu y roi go tiep, moi dau s/f/r/x/j, ke ca khi
// nguyen am duoi khong ghep cum Viet (affeck=afeck,
// essack=esack, uffuck=ufuck). Duoi mo ho giu chu doi that
// (office/mission/coffee/effect/missing/correct), thoat
// bang ba phim dau (offfice/misssion/cofffee). Huy moc w
// va dd da collapse san (awwake/dowwnload/dddog).
import com.meowlish.stickerkeyboard.telex.TelexEngine

private var checks = 0
private var failures = 0

private fun expect(raw: String, want: String) {
    checks++
    val got = TelexEngine.compose(raw)
    if (got != want) {
        failures++
        if (failures <= 40) {
            println("FAIL compose $raw want $want got $got")
        }
    }
}

private fun expectKeys(seq: String, wants: List<String>) {
    var buf = ""
    for ((index, ch) in seq.withIndex()) {
        buf += ch
        expect(buf, wants[index])
    }
}

fun main() {
    // Duong video tung phim + duong go thang v4.8. affu/
    // affuc con hien ff toi khi k khep ck moi nha afuck
    // (replay khong trang thai, cung kieu coffee cofe ->
    // coffee); trang thai cuoi va sau space la afuck.
    expectKeys(
        "affuck",
        listOf("a", "à", "af", "affu", "affuc", "afuck"),
    )
    expectKeys(
        "afuck",
        listOf("a", "à", "àu", "afuc", "afuck"),
    )
    expectKeys(
        "affeck",
        listOf("a", "à", "af", "affe", "affec", "afeck"),
    )
    expectKeys("pussh", listOf("p", "pu", "pú", "pus", "push"))
    expectKeys("push", listOf("p", "pu", "pú", "push"))
    expectKeys("choxo", listOf("c", "ch", "cho", "chõ", "chỗ"))
    expectKeys(
        "hoawjc",
        listOf("h", "ho", "hoa", "hoă", "hoặ", "hoặc"),
    )
    expectKeys(
        "dodori",
        listOf("d", "do", "đo", "đô", "đổ", "đổi"),
    )
    expectKeys(
        "office",
        listOf("o", "ò", "of", "offi", "offic", "office"),
    )
    expectKeys(
        "mission",
        listOf("m", "mi", "mí", "mis", "missi", "missio",
            "mission"),
    )
    expectKeys(
        "coffee",
        listOf("c", "co", "cò", "cof", "cofe", "coffee"),
    )

    // Ma tran tong quat: nguyen am truoc x moi dau s/f/r/x/j
    // x nguyen am duoi x ck/tch/dge, phim huy khong hoi chu.
    for (pre in "aeiouy") {
        for (tone in "sfrxj") {
            for (tail in "aeiouy") {
                for (dig in listOf("ck", "tch", "dge")) {
                    expect(
                        "$pre$tone$tone$tail$dig",
                        "$pre$tone$tail$dig",
                    )
                }
            }
        }
    }
    // Onset ke ca gi/qu + hau to sau digraph.
    for (onset in listOf(
        "", "b", "c", "ch", "m", "t", "th", "ng", "nh",
        "ph", "tr", "gi", "qu",
    )) {
        for (tone in "sfrxj") {
            for (dig in listOf("ck", "tch", "dge")) {
                for (suf in listOf("", "ing", "ed", "er", "s")) {
                    expect(
                        "${onset}a$tone${tone}u$dig$suf",
                        "${onset}a${tone}u$dig$suf",
                    )
                }
            }
        }
    }

    for ((raw, want) in listOf(
        // Token Anh tuong tu + duong thoat cu.
        "push" to "push", "task" to "task",
        "music" to "music", "casino" to "casino",
        "pussh" to "push", "tassk" to "task",
        "worrk" to "work", "ajjax" to "ajax",
        "boxxes" to "boxes", "hass" to "has",
        "tesst" to "test", "luxx" to "lux",
        "cassa" to "casa", "choxxo" to "choxo",
        // Chu doi that duoi mo ho giu nguyen van.
        "office" to "office", "mission" to "mission",
        "coffee" to "coffee", "effect" to "effect",
        "missing" to "missing", "correct" to "correct",
        "assign" to "assign", "suffuse" to "suffuse",
        "issue" to "issue", "buffer" to "buffer",
        "muffin" to "muffin", "asset" to "asset",
        "affair" to "affair", "affix" to "affix",
        "effuse" to "effuse", "hassle" to "hassle",
        "password" to "password", "baffle" to "baffle",
        "saffron" to "saffron", "forward" to "forward",
        "expressjs" to "expressjs", "case" to "case",
        "cafe" to "cafe", "server" to "server",
        // Ba phim dau thoat literal chu doi that.
        "offfice" to "office", "misssion" to "mission",
        "cofffee" to "coffee", "hasssle" to "hassle",
        // Huy moc w / dd khong hoi chu.
        "awwuck" to "awuck", "awwake" to "awake",
        "dowwnload" to "download", "powwer" to "power",
        "dddog" to "ddog", "dddock" to "ddock",
        "beeef" to "beef", "gooogle" to "google",
        "awwas" to "awas", "dowwn" to "down",
        // Tha dau tu do giu nguyen.
        "choxo" to "chỗ", "hoawjc" to "hoặc",
        "dodori" to "đổi", "casa" to "cấ",
        "tieengs" to "tiếng", "vuowfn" to "vườn",
        "nguyeenx" to "nguyễn", "lux" to "lũ",
        "test" to "tét", "ajax" to "ẫ",
        "Affuck" to "Afuck", "AFFUCK" to "AFUCK",
    )) {
        expect(raw, want)
    }

    // Readopt chu literal afuck: phim dau noi chu thuong
    // (null); chu Viet van nap lai an dau.
    checks++
    if (TelexEngine.readoptBuffer("afuck", 's') != null) {
        failures++
        println("FAIL readopt afuck+s phai null")
    }
    checks++
    if (TelexEngine.readoptBuffer("afuck", 'f') != null) {
        failures++
        println("FAIL readopt afuck+f phai null")
    }
    checks++
    if (TelexEngine.readoptBuffer("gi", 'f') == null) {
        failures++
        println("FAIL readopt gi+f phai an dau")
    }

    println("tone_cancel_v49_harness: checks=$checks failures=$failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
