// Harness Kotlin that v4.6: phim huy dau la phim chuc nang,
// chu go tiep noi thang (pussh=push video user v4.5), audit
// s/f/r/x/j + mu/moc/dd, token Anh viet dung chinh ta giu
// nguyen van (hassle/mission/coffee/password/forward).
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

private fun expectKeys(seq: String, wants: List<String>) {
    var buf = ""
    for ((index, ch) in seq.withIndex()) {
        buf += ch
        expect(buf, wants[index])
    }
}

fun main() {
    // Tung phim ca hai duong: viet dung + thoat huy dau.
    expectKeys("push", listOf("p", "pu", "pú", "push"))
    expectKeys("pussh", listOf("p", "pu", "pú", "pus", "push"))
    expectKeys("task", listOf("t", "ta", "tá", "task"))
    expectKeys("tassk", listOf("t", "ta", "tá", "tas", "task"))
    expectKeys("work", listOf("ư", "ươ", "ưở", "work"))
    expectKeys("worrk", listOf("ư", "ươ", "ưở", "ươr", "work"))

    for ((raw, want) in listOf(
        // Thoat huy dau s/f/r/x/j + chu tiep theo.
        "pussh" to "push", "pusshing" to "pushing",
        "pusshed" to "pushed", "fissh" to "fish",
        "cassh" to "cash", "wassh" to "wash",
        "wissh" to "wish", "tassk" to "task",
        "tassks" to "tasks", "tassking" to "tasking",
        "dissk" to "disk", "assk" to "ask",
        "disscover" to "discover", "sofftware" to "software",
        "offfice" to "office", "cofffee" to "coffee",
        "hasssle" to "hassle", "misssion" to "mission",
        "passsword" to "password", "passsport" to "passport",
        "worrk" to "work", "worrking" to "working",
        "worrd" to "word", "serrver" to "server",
        "errror" to "error", "urrl" to "url",
        "orrg" to "org", "porrt" to "port",
        "ajjax" to "ajax", "boxxes" to "boxes",
        "nexxt" to "next", "warrning" to "warning",
        "warrm" to "warm",
        // Anh viet dung chinh ta giu nguyen van.
        "push" to "push", "task" to "task", "work" to "work",
        "server" to "server", "hassle" to "hassle",
        "mission" to "mission", "coffee" to "coffee",
        "password" to "password", "passport" to "passport",
        "offhand" to "offhand", "difficult" to "difficult",
        "issue" to "issue", "tissue" to "tissue",
        "tussle" to "tussle", "offset" to "offset",
        "saffron" to "saffron", "baffle" to "baffle",
        "misstep" to "misstep", "forward" to "forward",
        "expressjs" to "expressjs", "crosscheck" to "crosscheck",
        "discussion" to "discussion", "discover" to "discover",
        "software" to "software", "profile" to "profile",
        // Huy mu/moc/dd + chu tiep theo (da dung tu truoc).
        "beeef" to "beef", "beeefs" to "beefs",
        "gooogle" to "google", "boook" to "book",
        "dooors" to "doors", "dowwn" to "down",
        "dowwnload" to "download", "powwer" to "power",
        "wwas" to "was", "dddos" to "ddos",
        "dddosh" to "ddosh",
        // Telex Viet tha dau tu do khong pha.
        "choxo" to "chỗ", "choxxo" to "choxo",
        "casa" to "cấ", "cassa" to "casa",
        "sara" to "sẩ", "tese" to "tế",
        "lux" to "lũ", "test" to "tét",
        "hoawjc" to "hoặc", "dodori" to "đổi",
        "nguyene" to "nguyên", "luuwj" to "lựu",
        "casaa" to "cáaa", "cheese" to "chếe",
        "chusii" to "chúii", "vuowfnnn" to "vườnnn",
        "awss" to "ăs", "wass" to "ưas",
        "wuss" to "ưus", "woff" to "ươf",
        // Hoa.
        "Pussh" to "Push", "PUSSH" to "PUSH",
        "Push" to "Push",
        // v5.0 superseded: composing chu don, chot doi o
        // commit (composeForCommit kiem o harness v50);
        // disscussion hai site, ion chung minh doi o phim
        // khep nen nguyen van. Ky vong cu usser/discusion bo.
        "usser" to "user", "buffer" to "bufer",
        "affix" to "afix", "disscussion" to "disscussion",
    )) {
        expect(raw, want)
    }
    println("tone_cancel_v46_harness: checks=$checks failures=$failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
