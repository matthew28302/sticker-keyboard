// Harness Kotlin that: flicker display on dinh + final oracle.
// Mirror tests/flicker_stable_display_test.py (neo chinh).
import com.meowlish.stickerkeyboard.telex.TelexEngine

private var checks = 0
private var failures = 0

private fun expect(raw: String, want: String) {
    checks++
    val got = TelexEngine.compose(raw)
    if (got != want) {
        failures++
        println("FAIL compose $raw want $want got $got")
    }
}

private fun expectCommit(raw: String, want: String) {
    checks++
    val got = TelexEngine.composeForCommit(raw)
    if (got != want) {
        failures++
        println("FAIL commit $raw want $want got $got")
    }
}

fun main() {
    // intermediate on dinh (truoc: un-render roi render lai)
    for ((raw, want) in listOf(
        "usu" to "úu", "usuw" to "ứu", "uwo" to "ưo",
        "uwow" to "ươ", "thuwo" to "thưo", "thuwowng" to "thương",
        "dduwso" to "đứo", "dduwsow" to "đướ",
        "nguyeenxl" to "nguyễnl", "nguyeenxle" to "nguyễnle",
        "tieengl" to "tiêngl", "ddaangl" to "đângl",
        "bieenl" to "biênl",
    )) expect(raw, want)
    // final oracle khong doi
    for ((raw, want) in listOf(
        "pheej" to "phệ", "shop" to "shop", "happy" to "happy",
        "database" to "database", "afuck" to "afuck",
        "push" to "push", "office" to "ofice",
        "horizon" to "horizon", "wish" to "wish",
        "cook" to "cook", "bandwidth" to "bandwidth",
        "reject" to "reject", "params" to "params",
        "bluetooth" to "bluetooth", "tailwind" to "tailwind",
        "config" to "config", "server" to "server",
        "support" to "support", "session" to "sesion",
        "mission" to "mision", "coffee" to "cofee",
        "hassle" to "hasle", "address" to "addres",
        "stuff" to "stuf", "nguyeenxlesson" to "nguyễnleson",
        "duowngsupport" to "dươngsupport", "dodori" to "đổi",
        "hoawjc" to "hoặc",
    )) expect(raw, want)
    for ((raw, want) in listOf(
        "pheej" to "phệ", "shop" to "shop", "happy" to "happy",
        "database" to "database", "afuck" to "afuck",
        "push" to "push", "office" to "office",
        "horizon" to "horizon", "usu" to "usu", "uwo" to "uwo",
        "nguyeenxl" to "nguyeenxl", "session" to "session",
        "mission" to "mission", "coffee" to "coffee",
        "hassle" to "hassle", "address" to "addres",
        "stuff" to "stuf", "nguyeenxlesson" to "nguyễnlesson",
    )) expectCommit(raw, want)
    println("kotlin flicker harness: $checks checks, " +
        "$failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
