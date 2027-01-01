import com.meowlish.stickerkeyboard.ComposingEchoGuard
import com.meowlish.stickerkeyboard.telex.TelexEngine

// Harness v4.2: xoa ky tu go lai vuong tieng Viet (video user
// 19/12/2026: nhac xoa c, go nham e thanh nhawse, xoa e con
// nhaws nhung khoa literal van giu nen go lai c ra nhawsc).
// Kiem TelexEngine.shouldResumeTelexAfterBackspace that +
// ComposingEchoGuard voi echo tre sau backspace/go lai.
private var checks = 0
private var failures = 0

private fun check(name: String, cond: Boolean) {
    checks++
    if (!cond) {
        failures++
        println("FAIL $name")
    }
}

fun main() {
    // Buffer da ve am tiet Viet: mo lai Telex moi phim go lai.
    for (key in "abcdefghijklmnopqrstuvwxyz") {
        check(
            "nhaws resume $key",
            TelexEngine.shouldResumeTelexAfterBackspace("nhaws", key),
        )
        check(
            "tieens resume $key",
            TelexEngine.shouldResumeTelexAfterBackspace("tieens", key),
        )
        check(
            "nha resume $key",
            TelexEngine.shouldResumeTelexAfterBackspace("nha", key),
        )
    }
    // Buffer literal nhung phim moi khep thanh am tiet Viet.
    check("casa+n resume v7.10 keep",
        !TelexEngine.shouldResumeTelexAfterBackspace("casa", 'n'))
    check("casa+c resume v7.10 keep",
        !TelexEngine.shouldResumeTelexAfterBackspace("casa", 'c'))
    check("casa+a resume",
        TelexEngine.shouldResumeTelexAfterBackspace("casa", 'a'))
    check("sara+t resume v7.10 keep",
        !TelexEngine.shouldResumeTelexAfterBackspace("sara", 't'))
    // Token cau truc la go tiep nguyen van: giu khoa literal.
    check("server+e keep",
        !TelexEngine.shouldResumeTelexAfterBackspace("server", 'e'))
    check("coffee+e resume v6.2",
        TelexEngine.shouldResumeTelexAfterBackspace("coffee", 'e'))
    check("access+i resume v6.2 v7.10 keep",
        !TelexEngine.shouldResumeTelexAfterBackspace("access", 'i'))
    check("casa+e resume v4.3 v7.10 keep",
        !TelexEngine.shouldResumeTelexAfterBackspace("casa", 'e'))
    check("username+s keep",
        !TelexEngine.shouldResumeTelexAfterBackspace("username", 's'))
    check("different resume v6.2 v7.10 keep",
        !TelexEngine.shouldResumeTelexAfterBackspace("differen", 't'))
    check("empty resume",
        TelexEngine.shouldResumeTelexAfterBackspace("", 'c'))
    check("nhaws+z resume",
        TelexEngine.shouldResumeTelexAfterBackspace("nhaws", 'z'))
    check("casa+z resume v4.3 v7.10 keep",
        !TelexEngine.shouldResumeTelexAfterBackspace("casa", 'z'))
    check("Nhaws+C resume",
        TelexEngine.shouldResumeTelexAfterBackspace("Nhaws", 'C'))

    // Compose/backspace nen cua chuoi video.
    check("compose nhawsc",
        TelexEngine.compose("nhawsc") == "nhắc")
    check("compose nhawse literal",
        TelexEngine.compose("nhawse") == "nhawse")
    check("nhawse literal token",
        TelexEngine.isLiteralToken("nhawse"))
    check("nhaws not literal token",
        !TelexEngine.isLiteralToken("nhaws"))
    check("backspace nhawsc",
        TelexEngine.compose(TelexEngine.backspace("nhawsc")) == "nhắ")
    check("compose tieensg",
        TelexEngine.compose("tieensg") == "tiếng")
    check("compose casan",
        TelexEngine.compose("casan") == "casan")

    // Echo tre sau backspace/go lai (vung composing bat dau 4
    // sau "nha "): khong chot giua am tiet.
    fun finish(
        rawLen: Int, composedLen: Int, sel: Int,
        candStart: Int, candEnd: Int,
    ): Boolean = ComposingEchoGuard.shouldFinishComposing(
        composingRawLength = rawLen,
        composedLength = composedLen,
        knownRegionStart = 4,
        newSelStart = sel,
        newSelEnd = sel,
        candidatesStart = candStart,
        candidatesEnd = candEnd,
    )
    // Nhac (4) xoa c con nha sac (3), echo cu sel 8 cand 4..8.
    check("echo after backspace shrink", !finish(5, 3, 8, 4, 8))
    // Go lai c thanh nhac (4), echo cu sel 7 cand 4..7.
    check("echo after retype grow", !finish(6, 4, 7, 4, 7))
    // Go nham e nhawse (6), xoa e con nhaws literal (5),
    // echo cu sel 10 cand 4..10.
    check("echo after typo delete", !finish(5, 5, 10, 4, 10))
    // Go lai c mo khoa thanh nhac (4), echo cu sel 9 cand 4..9.
    check("echo after unlatch retype", !finish(6, 4, 9, 4, 9))
    // Nhay con tro that ra ngoai vung: van chot.
    check("real jump finishes", finish(6, 4, 0, -1, -1))
    check("real jump after finishes", finish(6, 4, 20, -1, -1))

    println("checks=$checks failures=$failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
