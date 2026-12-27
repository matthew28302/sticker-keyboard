// Harness v6.0: EditorCompat snapshot/echo/applied verdicts +
// TelexEngine dessign/keue tren JVM, khong android.jar.
import com.meowlish.stickerkeyboard.EditorCompat
import com.meowlish.stickerkeyboard.telex.TelexEngine

private var checks = 0
private var failures = 0

private fun check(name: String, cond: Boolean, detail: String = "") {
    checks++
    if (!cond) {
        failures++
        if (failures <= 40) println("FAIL $name $detail")
    }
}

fun main() {
    val honored = EditorCompat.SnapshotVerdict.HONORED
    val discarded = EditorCompat.SnapshotVerdict.DISCARDED
    val unknown = EditorCompat.SnapshotVerdict.UNKNOWN
    val w = 66

    // a->á: thay span that / hoan cu / chen nhan doi / xoa sach.
    check(
        "a-acute honored",
        EditorCompat.judgeTransformSnapshot("a", "a", "á", "á", w)
            .verdict == honored,
    )
    val reverted = EditorCompat.judgeTransformSnapshot(
        "a", "a", "á", "a", w,
    )
    check(
        "a-acute reverted",
        reverted.verdict == discarded &&
            reverted.staleInEditor == "a",
        "$reverted",
    )
    val duplicated = EditorCompat.judgeTransformSnapshot(
        "a", "a", "á", "aá", w,
    )
    check(
        "a-acute duplicated",
        duplicated.verdict == discarded &&
            duplicated.staleInEditor == "aá",
        "$duplicated",
    )
    val wiped = EditorCompat.judgeTransformSnapshot(
        "xa", "a", "á", "x", w,
    )
    check(
        "a-acute wiped",
        wiped.verdict == discarded && wiped.staleInEditor == "",
        "$wiped",
    )
    // Am tiet truoc la a that: aa -> aá la dung, khong oan.
    check(
        "prev a then a-acute honored",
        EditorCompat.judgeTransformSnapshot(
            "aa", "a", "á", "aá", w,
        ).verdict == honored,
    )
    // aa->â, dd->đ cung do dai/ngan hon.
    check(
        "aa-circumflex reverted",
        EditorCompat.judgeTransformSnapshot(
            "a", "a", "â", "a", w,
        ).verdict == discarded,
    )
    check(
        "dd-stroke honored",
        EditorCompat.judgeTransformSnapshot(
            "d", "d", "đ", "đ", w,
        ).verdict == honored,
    )
    check(
        "null unknown",
        EditorCompat.judgeTransformSnapshot(
            null, "a", "á", null, w,
        ).verdict == unknown,
    )

    // Echo bat dong bo: dong bo honored, echo hoan cu; go tiep
    // nhanh (an) stale la an; nhan doi stale la aán.
    val echo = EditorCompat.judgeEcho(
        "a", "a", "á", "á", "a", w,
    )
    check(
        "echo reverted",
        echo.verdict == discarded && echo.staleInEditor == "a",
        "$echo",
    )
    val echoFast = EditorCompat.judgeEcho(
        "a", "a", "á", "án", "an", w,
    )
    check(
        "echo fast append stale",
        echoFast.verdict == discarded &&
            echoFast.staleInEditor == "an",
        "$echoFast",
    )
    check(
        "echo honored",
        EditorCompat.judgeEcho(
            "a", "a", "á", "án", "án", w,
        ).verdict == honored,
    )

    // Hau kiem delete/commit true-nuots.
    check(
        "delete swallowed",
        EditorCompat.deleteAppliedVerdict("a", "a", "a", w) ==
            EditorCompat.AppliedVerdict.SWALLOWED,
    )
    check(
        "delete applied repeat",
        EditorCompat.deleteAppliedVerdict("aa", "a", "a", w) ==
            EditorCompat.AppliedVerdict.APPLIED,
    )
    check(
        "commit swallowed",
        EditorCompat.commitAppliedVerdict("", "á", "", w) ==
            EditorCompat.AppliedVerdict.SWALLOWED,
    )
    check(
        "commit applied",
        EditorCompat.commitAppliedVerdict("x", "á", "xá", w) ==
            EditorCompat.AppliedVerdict.APPLIED,
    )

    // Probe: moi bien doi deu do, ke ca sau tran null.
    val probe = EditorCompat.ComposingProbe()
    repeat(EditorCompat.ComposingProbe.MAX_CONSECUTIVE_UNKNOWN) {
        probe.shouldProbe("", "t")
        probe.judge("", "t", null)
    }
    check(
        "transform probes after null cap",
        probe.shouldProbe("a", "á"),
    )
    val probe2 = EditorCompat.ComposingProbe()
    probe2.shouldProbe("", "t")
    probe2.judgeSnapshot("", "t", "", "t", w)
    probe2.shouldProbe("tie", "tiê")
    probe2.judgeSnapshot("tie", "tiê", "tie", "tiê", w)
    check(
        "second transform probes",
        probe2.shouldProbe("tiêng", "tiếng"),
    )

    // dessign escape-commit, assign/office/... giu nguyen.
    for ((raw, want) in listOf(
        "dessign" to "design", "dessigns" to "designs",
        "dessigned" to "designed", "ressign" to "resign",
        "deffign" to "defign", "desssign" to "dessign",
        "assign" to "assign", "helloassign" to "helloassign",
        "mission" to "mission", "office" to "office",
        "coffee" to "coffee", "possible" to "possible",
        "assistant" to "assistant", "musse" to "muse",
        "happy" to "happy", "database" to "database",
        "afuck" to "afuck", "shop" to "shop",
        "welcome" to "welcome", "window" to "window",
        "download" to "download", "android" to "android",
        "pheej" to "phệ",
    )) {
        check(
            "commit $raw",
            TelexEngine.composeForCommit(raw) == want,
            "want $want got ${TelexEngine.composeForCommit(raw)}",
        )
    }
    // keue tha modifier tu do, moi hoan vi + thanh + w.
    for ((raw, want) in listOf(
        "keeu" to "kêu", "keue" to "kêu", "kuee" to "kêu",
        "keues" to "kếu", "kuees" to "kếu", "keuef" to "kều",
        "keuej" to "kệu", "kewu" to "kêu", "keuw" to "kêu",
        "kuew" to "kêu", "kwue" to "kêu", "kuwe" to "kêu",
        "kweu" to "kêu", "huee" to "huê", "heue" to "hêu",
        "caua" to "câu", "caya" to "cây", "coio" to "côi",
        "eye" to "eye",
    )) {
        check(
            "compose $raw",
            TelexEngine.compose(raw) == want &&
                TelexEngine.composeForCommit(raw) == want,
            "want $want got ${TelexEngine.compose(raw)}",
        )
    }

    println("V60Harness: $checks checks, failures=$failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
