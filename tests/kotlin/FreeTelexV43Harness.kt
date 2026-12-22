// Harness Kotlin that v4.3: rule tong quat tha dau tu do.
// User bao cho + o thanh choxo; sua theo rule am tiet Viet:
// phim bien doi den muon/xen ke (dau thanh, gap doi mu,
// moc w, d thu hai) van ghep cung am tiet ke ca am tiet mo.
// Tu sinh hoan vi phim bien doi trong Kotlin cho
// representative canonical syllables (onset x cum don/doi/ba
// + duoi luot x phu am cuoi x dau), oracle compose(canonical).
import com.meowlish.stickerkeyboard.telex.TelexEngine

private var checks = 0
private var failures = 0

private fun check(name: String, cond: Boolean, extra: String = "") {
    checks++
    if (!cond) {
        failures++
        println("FAIL $name $extra")
    }
}

private fun expect(raw: String, want: String) {
    val got = TelexEngine.compose(raw)
    check("compose $raw", got == want, "want $want got $got")
}

private fun expectCommit(raw: String, want: String) {
    val got = TelexEngine.composeForCommit(raw)
    check("commit $raw", got == want, "want $want got $got")
}

private fun firstVowel(raw: String): Int =
    raw.indexOfFirst { it in "aeiouy" }

private fun modifierIndices(raw: String): List<Int> {
    val fv = firstVowel(raw)
    if (fv < 0) return emptyList()
    val idx = sortedSetOf<Int>()
    for (i in raw.indices) {
        val ch = raw[i]
        when {
            i > fv && ch in "sfrxj" -> idx.add(i)
            ch == 'w' && i > 0 -> idx.add(i)
            i > fv && ch in "aeo" && raw[i - 1] == ch -> idx.add(i)
        }
    }
    if (raw.startsWith("dd")) idx.add(1)
    return idx.toList()
}

private fun moved(raw: String, i: Int, j: Int): String {
    val ch = raw[i]
    val rest = raw.removeRange(i, i + 1)
    return rest.substring(0, j) + ch + rest.substring(j)
}

fun main() {
    // Ca cot loi + ho tuong tu
    expect("choxo", "chỗ")
    expect("choox", "chỗ")
    expect("choxos", "chố")
    expect("casa", "cấ")
    expect("sara", "sẩ")
    expect("tese", "tế")
    expect("coso", "cố")
    expect("gafa", "gầ")
    expect("casai", "cấi")
    expect("caais", "cấi")
    expect("teseo", "tếo")
    expect("ceeos", "cếo")
    expect("ceuse", "cếu")
    expect("tieue", "tiêu")
    expect("tieues", "tiếu")
    expect("yeue", "yêu")
    expect("cuaya", "cuây")
    expect("quoio", "quôi")
    expect("tiene", "tiên")
    expect("tieneg", "tiêng")
    expect("tiengse", "tiếng")
    expect("muono", "muôn")
    expect("muonos", "muốn")
    expect("nguyene", "nguyên")
    expect("ngueyens", "nguyến")
    expect("nguefy", "nguyề")
    expect("luuwj", "lựu")
    expect("luujw", "lựu")
    expect("bousw", "bớu")
    expect("danagsd", "đấng")
    expect("danadgs", "đấng")
    expect("deusde", "đếu")
    expect("chosuw", "chớu")
    expect("doudws", "đớu")
    expect("dodori", "đổi")
    expect("hoawjc", "hoặc")
    expect("caoa", "câo")
    // w dap som sau dem gi/qu gan vao nguyen am nhan sau
    expect("giwof", "giờ")
    expect("giwux", "giữ")
    expect("giwo", "giơ")
    expect("quwanj", "quặn")
    expect("quwots", "quớt")
    expect("quwa", "quă")
    expect("giwfo", "giờ")
    expect("giwon", "giơn")
    expect("giwua", "giưa")

    // Chi tieng Viet, escape dup phim, keo dai, literal cau truc
    expect("lux", "lũ")
    expect("test", "tét")
    expect("reset", "rết")
    expect("cassa", "casa")
    expect("choxxo", "choxo")
    expect("sarra", "sara")
    expect("hass", "has")
    expect("tesst", "test")
    expect("luxx", "lux")
    expect("casaa", "cáaa")
    expect("choxoo", "chõoo")
    expect("cheese", "chếe")
    expect("chusii", "chúii")
    expect("case", "case")
    expect("cafe", "cafe")
    expect("server", "server")
    expect("coffee", "coffee")
    expect("manage", "manage")
    expect("banana", "banana")
    expect("resume", "resume")
    // v5.0 vong 2: rr+y chua chung minh luc go (arryck),
    // composing cary, commit carry.
    expect("carry", "cary")
    expectCommit("carry", "carry")
    expect("royal", "royal")

    // isCleanSyllable / isLiteralToken / backspace / removeTone
    for (w in listOf("nhaws", "ceuse", "ngueyens", "luuwj",
                     "hoawjc", "choxo", "casa")) {
        check("clean $w", TelexEngine.isCleanSyllable(w))
        check("not literal $w", !TelexEngine.isLiteralToken(w))
    }
    for (w in listOf("coffe", "serve", "acces", "aaa")) {
        check("not clean $w", !TelexEngine.isCleanSyllable(w))
    }
    check("literal case", TelexEngine.isLiteralToken("case"))
    check("literal server", TelexEngine.isLiteralToken("server"))
    check(
        "backspace choxo",
        TelexEngine.compose(TelexEngine.backspace("choxo")) == "ch",
    )
    check(
        "backspace ceuse",
        TelexEngine.compose(TelexEngine.backspace("ceuse")) == "cế",
    )
    check("removeTone choxo", TelexEngine.removeTone("choxo") == "choo")
    check("removeTone casa", TelexEngine.removeTone("casa") == "caa")
    check("removeTone sara", TelexEngine.removeTone("sara") == "saa")
    check("removeTone case null", TelexEngine.removeTone("case") == null)
    for (key in "abcdefghijklmnopqrstuvwxyz") {
        check(
            "resume choxo $key",
            TelexEngine.shouldResumeTelexAfterBackspace("choxo", key),
        )
        check(
            "resume ceuse $key",
            TelexEngine.shouldResumeTelexAfterBackspace("ceuse", key),
        )
    }
    check(
        "keep server e",
        !TelexEngine.shouldResumeTelexAfterBackspace("server", 'e'),
    )

    // Representative canonical syllables: onset x cum x coda x dau.
    val canonical = listOf(
        "chaas", "chaaf", "chaar", "chaax", "chaaj", "chaan",
        "chaang", "chaans", "chaangs", "chawngs", "chawm",
        "chees", "cheen", "cheengs", "cheo", "cheos",
        "chieengs", "chieus", "choos", "choong", "choongs",
        "chows", "chown", "chuws", "chuowngs", "chuyeens",
        "chuyee", "chaais", "cheeos", "cheeus", "chaaus",
        "chaays", "choois", "chuwis", "chuwa", "chuowis",
        "choais", "choays", "chuays", "chuyas", "choeos",
        "ddaas", "ddaang", "ddawngs", "ddees", "ddeengs",
        "ddieengs", "ddoos", "ddoongs", "ddows", "dduws",
        "dduowngs", "dduyeens", "ddaais", "ddeeus", "ddoais",
        "nguyeens", "nguyee", "nguyeen", "nguowis", "nguowngs",
        "tieengs", "tieeus", "muoons", "muoon", "luuwj",
        "luuw", "bows", "cuowu", "hoawjc", "duowcj",
        "nhawsc", "truowngs", "xoongs", "khuays", "luoons",
        "giaas", "giaang", "giees", "gioos", "gius",
        "giaws", "giowf", "giuws", "giown", "giuwng",
        "quaws", "quowts", "quawnj", "quuws", "quowng",
        "quaas", "quaang", "quees", "quoos", "quyees", "quyee",
        "quyeeng", "gias", "quas", "yeus", "yeu", "yees",
        "aais", "eeos", "eeus", "oos", "uuwj", "ows",
        "baas", "caans", "daangs", "gaaf", "haas", "kaas",
        "laas", "maas", "naas", "paas", "raas", "saas",
        "taas", "vaas", "xaas", "ghees", "khees", "nghees",
        "nhees", "phees", "thees", "trees", "ngees",
        "chaach", "chaanh", "cheech", "cheenj", "chooc",
        "choop", "choot", "chawc", "chawp", "chawt",
        "chieec", "chieep", "chieet", "chuowc", "chuowp",
    )
    var perms = 0
    for (raw in canonical) {
        check("canonical clean $raw",
              TelexEngine.isCleanSyllable(raw),
              "compose=${TelexEngine.compose(raw)}")
        val want = TelexEngine.compose(raw)
        val fv = firstVowel(raw)
        for (i in modifierIndices(raw)) {
            for (j in fv + 1 until raw.length) {
                if (j == i) continue
                val variant = moved(raw, i, j)
                if (variant == raw) continue
                perms++
                val got = TelexEngine.compose(variant)
                check(
                    "perm $raw->$variant",
                    got == want,
                    "want $want got $got",
                )
                check(
                    "perm backspace $variant",
                    TelexEngine.compose(
                        TelexEngine.backspace(variant),
                    ) == want.dropLast(1),
                    "want ${want.dropLast(1)}",
                )
            }
        }
    }
    println("canonical=${canonical.size} perms=$perms")
    println("free_telex_v43_harness: checks=$checks failures=$failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
