// v5.9 mirror Kotlin: segment yeu ho oo/ow/uw/w + dd khong ke
// khong pha token dai (welcome/window/download/afternoon/
// android identity), segment Viet manh + toan token giu nguyen.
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

fun main() {
    for (w in listOf(
        "welcome", "window", "windows", "winter", "wonderful",
        "download", "shutdown", "afternoon", "reboot", "doodle",
        "answer", "write", "android", "woman", "work", "world",
        "shop", "happy", "database", "afuck", "push", "horizon",
        "keyboard", "clipboard", "upload", "facebook", "youtube",
        "google", "microsoft", "username", "settings", "hosting",
        "samsung", "realme", "xiaomi", "server",
        "security", "backup", "online",
    )) expect(w, w)
    expect("office", "ofice", "office")
    expect("giraffe", "girafe", "giraffe")
    expect("musse", "muse", "muse")
    expect("password", "pasword", "password")
    expect("duowngsupport", "dươngsupport")
    expect("hoocjlesson", "hộcleson", "hộclesson")
    expect("coonglesson", "côngleson", "cônglesson")
    expect("nguyeenxlesson", "nguyễnleson", "nguyễnlesson")
    expect("bieenlesson", "biênleson", "biênlesson")
    expect("ddoirlesson", "đỏileson", "đỏilesson")
    expect("pheej", "phệ")
    expect("deer", "dể")
    expect("tuowi", "tươi")
    expect("muowif", "mười")
    expect("dduwowngf", "đường")
    expect("nguyeenx", "nguyễn")
    expect("hoawjc", "hoặc")
    expect("dodori", "đổi")
    expect("tieengs", "tiếng")
    expect("quas", "quá")
    expect("sho", "sho")
    expect("tuowilesson", "tuowileson", "tuowilesson")
    expect("bathroom", "bathổm")
    expect("wrong", "ưởng")
    expect("stuff", "stuf")
    expect("stufff", "stuff")
    expect("wordpress", "wordpres")
    expect("offline", "ofline", "offline")
    println("weak segment kotlin v5.9: $checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
