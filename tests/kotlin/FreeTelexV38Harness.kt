import com.meowlish.stickerkeyboard.telex.TelexEngine

/**
 * Harness Kotlin thật v3.8: Telex thả dấu tự do (dodori = đổi,
 * đ/mũ xen/sau coda/đuôi lướt), không autocorrect, backspace
 * từng ký tự hiển thị, z gỡ dấu, đúp phím thoát literal.
 * Biên dịch cùng TelexEngine.kt bằng kotlin-compiler-embeddable.
 */
private var checks = 0
private var failures = 0

private fun expect(raw: String, want: String) {
    checks++
    val got = TelexEngine.compose(raw)
    if (got != want) {
        failures++
        println("FAIL compose($raw) = $got, muốn $want")
    }
}

private fun expectBackspace(raw: String, wantDisplay: String) {
    checks++
    val next = TelexEngine.backspace(raw)
    val got = if (next.isEmpty()) "" else TelexEngine.compose(next)
    if (got != wantDisplay) {
        failures++
        println("FAIL backspace($raw) -> $next/$got, muốn $wantDisplay")
    }
}

fun main() {
    // dodori và họ đ tự do
    expect("dodori", "đổi")
    expect("Dodori", "Đổi")
    expect("DODORI", "ĐỔI")
    expect("duowcdj", "được")
    expect("dorid", "đỏi")
    expect("dad", "đa")
    expect("did", "đi")
    expect("dodo", "đô")
    expect("dodod", "ddô")
    // mũ sau phụ âm cuối / đuôi lướt
    expect("cana", "cân")
    expect("tene", "tên")
    expect("cono", "côn")
    expect("casna", "cấn")
    expect("cansa", "cấn")
    expect("caia", "câi")
    expect("coio", "côi")
    expect("ceue", "cêu")
    expect("casia", "cấi")
    // không autocorrect / chỉ tiếng Việt / thoát literal
    expect("manage", "manage")
    expect("casual", "casual")
    expect("casa", "cấ")
    expect("choxo", "chỗ")
    expect("server", "server")
    expect("lux", "lũ")
    expect("ddos", "đó")
    expect("test", "tét")
    expect("hass", "has")
    expect("beeef", "beef")
    expect("dddos", "ddos")
    // backspace + z
    expectBackspace("dodori", "đổ")
    expectBackspace("dodor", "đ")
    expectBackspace("casna", "cấ")
    expectBackspace("casia", "cấ")
    expectBackspace("cana", "câ")
    checks++
    if (TelexEngine.removeTone("dodori") != "dodoi") {
        failures++
        println("FAIL removeTone(dodori)")
    }
    checks++
    if (TelexEngine.isLiteralToken("dodori")) {
        failures++
        println("FAIL isLiteralToken(dodori)")
    }
    println("FreeTelexV38Harness checks=$checks failures=$failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
