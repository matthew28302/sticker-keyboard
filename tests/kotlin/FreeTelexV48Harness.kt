// Harness Kotlin that v4.8 (go): user bao "go afuck khong
// duoc, khong go tu do duoc". Goc: cum duoi luot/mo (au) dong
// phu am cuoi (c) khong phai am tiet Viet ma ban cu giu dau
// thanh auc toi phim k moi nha nguyen van. Rule tong quat:
// cum mo + coda = nguyen van ngay tai phim coda (afuc/afuck,
// caisc, cianf, xuans; uy chi dong nh/ch/t/p nhu huynh/quyt).
// Moc w thua ke nhau trong cum uo/oaw da moc bo qua nhu w
// thua khong ke (thuowwng=thuong, cuowwif=cuoi). Token trung
// am tiet Viet hop le van doc tieng Viet (ajax=ẫ, boxes=boé,
// lux=lu, test=tet), thoat literal bang dup phim dau
// (ajjax/boxxes/pussh). Tha dau tu do hoan vi phim bien doi.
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

private fun restoreOnly(commit: String, display: String): Boolean {
    // commit = display chen them chu doi marker khoi phuc.
    val dp = Array(commit.length + 1) {
        BooleanArray(display.length + 1)
    }
    dp[0][0] = true
    for (i in 0..commit.length) {
        for (j in 0..display.length) {
            if (!dp[i][j]) continue
            if (i < commit.length && j < display.length &&
                commit[i] == display[j]
            ) {
                dp[i + 1][j + 1] = true
            }
            if (i < commit.length && i > 0 &&
                commit[i] == commit[i - 1] &&
                commit[i] in "aeowd"
            ) {
                dp[i + 1][j] = true
            }
        }
    }
    return dp[commit.length][display.length]
}

private fun expectInvariant(raw: String) {
    checks++
    val d = TelexEngine.compose(raw)
    val c = TelexEngine.composeForCommit(raw)
    if (d != c && !restoreOnly(c, d)) {
        failures++
        if (failures <= 40) {
            println("FAIL invariant $raw display $d commit $c")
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
    // Tung phim ca user bao + hoi quy cot loi.
    expectKeys("afuck", listOf("a", "à", "àu", "afuc", "afuck"))
    expectKeys("push", listOf("p", "pu", "pú", "push"))
    expectKeys("pussh", listOf("p", "pu", "pú", "pus", "push"))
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
        "thuowwng",
        listOf("t", "th", "thu", "thuô", "thươ", "thuow",
            "thuowwn", "thuowwng"),
    )
    // Token da literal + phim dau trung: noi thang, khong
    // huy dau mat chu (tester v4.8).
    expectKeys(
        "musics",
        listOf("m", "mu", "mú", "múi", "music", "musics"),
    )
    expectKeys(
        "warmr",
        listOf("ư", "ưa", "ửa", "ửam", "ưamr"),
    )
    for ((raw, want) in listOf(
        "choosings" to "choosings", "wrists" to "wrists",
        "wisps" to "wisps", "extrar" to "extrar",
        "aaronr" to "aaronr", "afucks" to "afucks",
        "casinos" to "casinos", "warms" to "warms",
        // Huy dau am tiet Viet hop le giu nguyen.
        "hass" to "has", "pass" to "pas",
        "ajjax" to "ajax", "ternor" to "ternor",
    )) {
        expect(raw, want)
    }
    // Readopt chu literal: phim dau trung noi chu thuong
    // (null), chu Viet van nap lai an dau.
    checks++
    if (TelexEngine.readoptBuffer("music", 's') != null) {
        failures++
        println("FAIL readopt music+s phai null")
    }
    checks++
    if (TelexEngine.readoptBuffer("choosing", 's') != null) {
        failures++
        println("FAIL readopt choosing+s phai null")
    }
    checks++
    if (TelexEngine.readoptBuffer("gi", 'f') == null) {
        failures++
        println("FAIL readopt gi+f phai an dau")
    }

    for ((raw, want) in listOf(
        // Cum mo + coda: nguyen van, dau nha som.
        "afuck" to "afuck", "afuc" to "afuc",
        "caisc" to "caisc", "cianf" to "cianf",
        "xuans" to "xúan", "uoic" to "uoic",
        "ieuc" to "ieuc", "caimf" to "caimf",
        "coitf" to "coitf",
        "uycf" to "uycf", "uynf" to "uỳn",
        // uy dong nh/ch/t/p + dem gi/qu + oa/oe dong thuong.
        "huynhf" to "huỳnh", "quyts" to "quýt",
        "huychs" to "huých", "giacs" to "giác",
        "quans" to "quán", "oanf" to "oàn",
        "khoets" to "khoét", "tieengs" to "tiếng",
        "nguyeenx" to "nguyễn", "hoawjc" to "hoặc",
        // Moc w thua ke nhau trong cum da moc.
        "thuowwng" to "thuowwng", "cuowwif" to "cuowif",
        "hoawwjc" to "hoawwjc", "vuonwwf" to "vuonwwf",
        "nguowwif" to "nguowif", "xoawwngs" to "xoawwngs",
        // Huy moc/dau/d giu nguyen duong thoat.
        "aww" to "aw", "oww" to "ow", "uww" to "uw",
        "ww" to "w", "dowwn" to "dowwn", "wwas" to "was",
        "hass" to "has", "tesst" to "test", "luxx" to "lux",
        "ajjax" to "ajax", "boxxes" to "boxes",
        // Token Anh cau truc khong phai am tiet Viet.
        "push" to "push", "task" to "task", "work" to "work",
        "server" to "server", "office" to "ofice",
        "password" to "pasword", "mission" to "mision",
        "coffee" to "cofee", "stuff" to "stuf",
        "staff" to "staf", "baffle" to "bafle",
        "hassle" to "hasle", "forward" to "forward",
        // Trung am tiet Viet hop le: doc tieng Viet.
        "lux" to "lũ", "has" to "há", "test" to "tét",
        "ajax" to "ajax", "boxes" to "boxes", "fixes" to "fixes",
        "casa" to "cấ", "asap" to "ấp", "exec" to "ễc",
        "choxo" to "chỗ", "dodori" to "đổi",
    )) {
        expect(raw, want)
    }

    // Corpus sinh: cum mo x coda x dau o moi vi tri sau
    // nguyen am dau deu nguyen van (khong am tiet Viet).
    val openClusters = listOf(
        "ai", "ao", "au", "ay", "eo", "ia", "iu", "oi", "ui",
        "ua", "wa", "wi", "wu", "aai", "aau", "aay", "eeu",
        "ieu", "yeu", "uoi", "oai", "oay", "uay", "uya",
        "oeo", "ooi", "uooi", "uaay", "uwa", "owi", "uwi",
        "uwu", "uoiw",
    )
    val codas = listOf("c", "ch", "m", "n", "ng", "nh", "p", "t")
    for (onset in listOf("", "b", "c", "ch", "m", "t", "th")) {
        for (cluster in openClusters) {
            for (coda in codas) {
                for (tone in "sfrxj") {
                    val body = cluster + coda
                    for (pos in 1..body.length) {
                        val raw = onset + body.substring(0, pos) +
                            tone + body.substring(pos)
                        expectInvariant(raw)
                    }
                }
            }
        }
    }
    // Token literal cum mo+coda noi tiep phim dau trung/khac
    // deu nguyen van, khong huy dau mat chu.
    for (cluster in openClusters) {
        for (coda in codas) {
            for (tone in "sfrxj") {
                val raw = "c" + cluster + coda + tone
                expectInvariant(raw + tone)
                val other = if (tone != 's') 's' else 'f'
                expectInvariant(raw + other)
            }
        }
    }
    // uy + coda khong tuong thich nguyen van.
    for (coda in listOf("c", "m", "n", "ng")) {
        for (tone in "sfrxj") {
            expectInvariant("huy$coda$tone")
            expectInvariant("huy$tone$coda")
        }
    }

    // Tha dau tu do: doi phim bien doi (dau/w/gap doi/d thu
    // hai) toi moi vi tri sau nguyen am dau, ket qua khong doi.
    val canon = mapOf(
        "tieengs" to "tiếng", "vuowfn" to "vườn",
        "hoawjc" to "hoặc", "dduowcj" to "được",
        "nguyeenx" to "nguyễn", "chuyeenr" to "chuyển",
        "quowts" to "quớt", "giowf" to "giờ",
        "giuowngf" to "giường", "quyeenr" to "quyển",
        "gieengs" to "giếng", "luowngj" to "lượng",
        "thuwowng" to "thương", "cuowif" to "cười",
        "tuooir" to "tuổi", "muoons" to "muốn",
        "thuees" to "thuế", "xoawngs" to "xoắng",
        "choox" to "chỗ", "ddooir" to "đổi",
        "huynhf" to "huỳnh", "quyts" to "quýt",
        "giaos" to "giáo", "quas" to "quá",
        "baats" to "bất", "caanf" to "cần",
        "ddawng" to "đăng", "thuyr" to "thuỷ",
        "nguyx" to "nguỹ", "quayr" to "quảy",
        "luwuj" to "lựu", "chuwax" to "chữa",
        "khuays" to "khuáy", "thueej" to "thuệ",
        "quawng" to "quăng", "giawng" to "giăng",
    )
    for ((raw, want) in canon) {
        expect(raw, want)
        val firstVowel = raw.indexOfFirst { it in "aeiouy" }
        for (i in raw.indices) {
            val ch = raw[i]
            val isModifier = ch in "sfrxjw" ||
                (ch == 'd' && i > 0 && raw[i - 1] == 'd') ||
                (ch in "aeo" && i > 0 && raw[i - 1] == ch)
            if (!isModifier) continue
            // Phim dau la phu am dau (x trong xoawngs) khong
            // phai phim bien doi cua am tiet.
            if (i <= firstVowel) continue
            val rest = raw.removeRange(i, i + 1)
            for (pos in firstVowel + 1..rest.length) {
                if (pos == i) continue
                val variant = rest.substring(0, pos) + ch +
                    rest.substring(pos)
                // Doi phim tao cap huy (ww/aaa/ddd...) la ngu
                // nghia huy chu y, khong phai tha dau tu do.
                if (listOf("ww", "aaa", "eee", "ooo", "ddd")
                        .any { it in variant && it !in raw }
                ) {
                    continue
                }
                expectInvariant(variant)
            }
        }
    }

    println("free_telex_v48_harness: checks=$checks failures=$failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
