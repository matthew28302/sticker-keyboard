import com.meowlish.stickerkeyboard.stickers.LegacyImportedManifest

// v7.8: manifest bo da nhap tu truoc (v7.5-v7.7) van doc duoc
// dung thu tu sau khi go import Telegram; file user khong bi
// coi la file cua bo cu.
var passed = 0
var failed = 0

fun check(name: String, cond: Boolean) {
    if (cond) passed++ else {
        failed++
        println("FAIL $name")
    }
}

fun main() {
    val json = """
        {"set":"MemePhuc","items":[
          {"index":2,"file":"tg_abc123_002_deadbeef.webp"},
          {"index":0,"file":"tg_abc123_000_cafef00d.webp"},
          {"index":1,"file":"tg_abc123_000_cafef00d.webp"},
          {"index":3,"file":"anh-cua-user.webp"},
          {"index":4,"file":"tg_ffffff_004_1234abcd.webp"}
        ]}
    """.trimIndent()
    val refs = LegacyImportedManifest.parseManifestRefs(
        "abc123", json,
    )
    check("chi giu muc tg dung bo", refs.size == 3)
    check(
        "sap theo index manifest",
        refs.map { it.index } == listOf(0, 1, 2),
    )
    val files = listOf(
        "tg_abc123_002_deadbeef.webp",
        "tg_abc123_000_cafef00d.webp",
        "tg_abc123_009_9999aaaa.gif",
        "anh-cua-user.webp",
    )
    val seq = LegacyImportedManifest.panelSequence(files, refs)
    check(
        "panel du vi tri trung noi dung + file chua manifest",
        seq == listOf(
            "tg_abc123_000_cafef00d.webp" to 0,
            "tg_abc123_000_cafef00d.webp" to 1,
            "tg_abc123_002_deadbeef.webp" to 0,
            "tg_abc123_009_9999aaaa.gif" to 0,
        ),
    )
    check(
        "file user khong phai file bo cu",
        !LegacyImportedManifest.isManagedFileName(
            "anh-cua-user.webp",
        ),
    )
    println("legacy manifest v7.8: $passed pass, $failed fail")
    if (failed > 0) kotlin.system.exitProcess(1)
}
