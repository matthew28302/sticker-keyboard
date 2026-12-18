import com.meowlish.stickerkeyboard.telex.TelexEngine

/**
 * Harness Kotlin thật v3.9 mảng gõ: nạp lại chữ đã chốt trước
 * con trỏ để thêm dấu thoải mái (gi + xóa cách + f = gì, mọi
 * phím biến đổi Telex, không autocorrect) + họ oa/oe/uy móc
 * nặng thả dấu tự do (hoawjc = hoặc). Biên dịch cùng
 * TelexEngine.kt bằng kotlin-compiler-embeddable.
 */
private var checks = 0
private var failures = 0

private fun expectCompose(raw: String, want: String) {
    checks++
    val got = TelexEngine.compose(raw)
    if (got != want) {
        failures++
        println("FAIL compose($raw) = $got, muốn $want")
    }
}

private fun expectReadopt(word: String, key: Char, want: String?) {
    checks++
    val raw = TelexEngine.readoptBuffer(word, key)
    val got = raw?.let { TelexEngine.compose(it) }
    if (got != want) {
        failures++
        println("FAIL readopt($word + $key) = $raw/$got, muốn $want")
    }
}

fun main() {
    // hoawjc và họ oa móc nặng thả tự do
    for (raw in listOf(
        "hoawjc", "hoajwc", "hoacwj", "hoacjw", "howajc", "howjac",
        "hoawcj", "hojacw", "hojawc", "hojwac", "howacj", "hoajcw",
    )) {
        expectCompose(raw, "hoặc")
    }
    expectCompose("ngoawcj", "ngoặc")
    expectCompose("choawtj", "choặt")
    expectCompose("xoawns", "xoắn")
    expectCompose("hoawcs", "hoắc")
    // oa/oe/uy đủ 5 dấu, dấu trước/sau nguyên âm cuối
    expectCompose("hoas", "hoá")
    expectCompose("hosa", "hoá")
    expectCompose("hoaf", "hoà")
    expectCompose("hofa", "hoà")
    expectCompose("hoaj", "hoạ")
    expectCompose("hoja", "hoạ")
    expectCompose("khoer", "khoẻ")
    expectCompose("khore", "khoẻ")
    expectCompose("hoej", "hoẹ")
    expectCompose("hoje", "hoẹ")
    expectCompose("thuys", "thuý")
    expectCompose("thusy", "thuý")
    expectCompose("quyj", "quỵ")
    expectCompose("qujy", "quỵ")
    expectCompose("huychj", "huỵch")
    // nạp lại chữ đã chốt: mọi phím biến đổi
    expectReadopt("gi", 'f', "gì")
    expectReadopt("gi", 's', "gí")
    expectReadopt("gi", 'r', "gỉ")
    expectReadopt("gi", 'x', "gĩ")
    expectReadopt("gi", 'j', "gị")
    expectReadopt("hoa", 'w', "hoă")
    expectReadopt("hoac", 'w', "hoăc")
    expectReadopt("khoe", 'r', "khoẻ")
    expectReadopt("thuy", 's', "thuý")
    expectReadopt("quy", 'j', "quỵ")
    expectReadopt("can", 'a', "cân")
    expectReadopt("can", 'w', "căn")
    expectReadopt("dan", 'd', "đan")
    expectReadopt("gì", 's', "gí")
    expectReadopt("gì", 'z', "gi")
    expectReadopt("cân", 's', "cấn")
    expectReadopt("vươn", 'f', "vườn")
    expectReadopt("hoặc", 's', "hoắc")
    expectReadopt("Gi", 'f', "Gì")
    expectReadopt("GI", 'f', "GÌ")
    // chữ ASCII thuần engine tự ghép iê/uô/yêu khi gõ liền
    expectReadopt("tieng", 's', "tiếng")
    expectReadopt("muon", 's', "muốn")
    expectReadopt("tuoi", 'r', "tuổi")
    expectReadopt("yeu", 's', "yếu")
    expectReadopt("TIENG", 's', "TIẾNG")
    // không autocorrect chữ Anh/lạ
    expectReadopt("hello", 'f', null)
    expectReadopt("fish", 's', null)
    expectReadopt("banana", 's', null)
    expectReadopt("server", 's', null)
    expectReadopt("casa", 's', null)
    expectReadopt("cân", 'z', null)
    println("checks=$checks failures=$failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
