import com.meowlish.stickerkeyboard.ComposingEchoGuard
import com.meowlish.stickerkeyboard.EditorFieldPolicy
import com.meowlish.stickerkeyboard.telex.TelexEngine

/**
 * v4.7 Firefox/trình duyệt: EditorFieldPolicy + ComposingEchoGuard
 * + TelexEngine thật. Biên dịch cùng 3 file nguồn, không Android.
 */
private var checks = 0
private var failures = 0

private fun check(name: String, cond: Boolean, extra: String = "") {
    checks++
    if (!cond) {
        failures++
        println("FAIL: $name $extra")
    }
}

private fun policy(inputType: Int?, hint: String? = null) =
    EditorFieldPolicy.classify(inputType, hint)

fun main() {
    val text = EditorFieldPolicy.TYPE_CLASS_TEXT
    val noSugg = EditorFieldPolicy.TYPE_TEXT_FLAG_NO_SUGGESTIONS

    // Thanh địa chỉ Firefox: inputType=0x11, hint tiếng Anh.
    val address = policy(0x11, "Search or enter address")
    check("address URI telex", address.telexAllowed)
    check("address URI no suggestions", !address.suggestionsAllowed)
    check("address URI structured", address.structured)
    check("address URI not password", !address.password)
    // Riêng tư: URI + NO_SUGGESTIONS vẫn Telex.
    val privateAddress = policy(0x11 or noSugg, "Search or enter address")
    check("private address telex", privateAddress.telexAllowed)
    check("private address no sugg", !privateAddress.suggestionsAllowed)
    // Form web GeckoView/Chromium + contenteditable + multiline.
    check("web edit text telex+sugg",
        policy(text or EditorFieldPolicy.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT)
            .let { it.telexAllowed && it.suggestionsAllowed && !it.structured })
    check("plain text telex+sugg",
        policy(text).let { it.telexAllowed && it.suggestionsAllowed })
    check("multiline telex",
        policy(text or 0x00020000).telexAllowed)
    check("filter/search variation telex",
        policy(text or 0x000000b0).telexAllowed)
    // NO_SUGGESTIONS chỉ tắt gợi ý, không tắt Telex.
    val noSuggField = policy(text or noSugg, "Tìm kiếm")
    check("NO_SUGGESTIONS telex on", noSuggField.telexAllowed)
    check("NO_SUGGESTIONS sugg off", !noSuggField.suggestionsAllowed)
    check("NO_SUGGESTIONS not structured", !noSuggField.structured)
    // Email/mật khẩu/username/TYPE_NULL/số: commit thẳng.
    for ((name, type, hint) in listOf(
        Triple("email", text or EditorFieldPolicy.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, null),
        Triple("web email", text or EditorFieldPolicy.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS, null),
        Triple("password", text or EditorFieldPolicy.TYPE_TEXT_VARIATION_PASSWORD, null),
        Triple("web password", text or EditorFieldPolicy.TYPE_TEXT_VARIATION_WEB_PASSWORD, null),
        Triple("visible password", text or EditorFieldPolicy.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, null),
        Triple("number password", EditorFieldPolicy.TYPE_CLASS_NUMBER or EditorFieldPolicy.TYPE_NUMBER_VARIATION_PASSWORD, null),
        Triple("number", EditorFieldPolicy.TYPE_CLASS_NUMBER, null),
        Triple("phone", EditorFieldPolicy.TYPE_CLASS_PHONE, null),
        Triple("datetime", EditorFieldPolicy.TYPE_CLASS_DATETIME, null),
        Triple("TYPE_NULL", EditorFieldPolicy.TYPE_NULL, null),
        Triple("username hint", text, "Tên đăng nhập"),
        Triple("email hint", text, "Email hoặc số điện thoại"),
        Triple("enter username", text, "Enter your username"),
        Triple("email cua ban", text, "Địa chỉ email của bạn"),
    )) {
        val p = policy(type, hint)
        check("$name telex off", !p.telexAllowed)
        check("$name sugg off", !p.suggestionsAllowed)
        check("$name structured", p.structured)
    }
    check("password flag",
        policy(text or EditorFieldPolicy.TYPE_TEXT_VARIATION_WEB_PASSWORD).password)
    check("number password flag",
        policy(EditorFieldPolicy.TYPE_CLASS_NUMBER or
            EditorFieldPolicy.TYPE_NUMBER_VARIATION_PASSWORD).password)
    // Hint placeholder tìm kiếm nhắc email/tài khoản: vẫn Telex.
    for (hint in listOf(
        "Tìm kiếm theo tên, email hoặc tài khoản",
        "Tìm theo email",
        "Search by email or username",
        "Lọc theo tài khoản",
    )) {
        check("search hint telex: $hint", policy(text, hint).telexAllowed)
    }
    // Không EditorInfo: Telex bật, gợi ý tắt (hành vi cũ).
    val noInfo = policy(null)
    check("null info telex", noInfo.telexAllowed)
    check("null info no sugg", !noInfo.suggestionsAllowed)

    // Echo guard: đuôi autocomplete thanh địa chỉ bôi đen.
    fun finish(
        raw: Int, composed: Int, known: Int,
        selStart: Int, selEnd: Int, candStart: Int, candEnd: Int,
    ) = ComposingEchoGuard.shouldFinishComposing(
        raw, composed, known, selStart, selEnd, candStart, candEnd,
    )
    // Đang compose "tiếng" 0..5, autocomplete chọn đuôi 5..12.
    check("autocomplete suffix keep", !finish(7, 5, 0, 5, 12, 0, 5))
    // Echo trễ autocomplete: compose đã 5, echo cũ neo 3 chọn 3..9,
    // candidates cũ 0..3.
    check("stale autocomplete keep", !finish(7, 5, 0, 3, 9, 0, 3))
    // Bôi đen tay từ trong vùng ra ngoài, candidates hiện tại.
    check("manual select beyond finish", finish(7, 5, 0, 2, 12, 0, 5))
    // Nhảy con trỏ thật sau vùng + đuôi autocomplete.
    check("jump after suffix finish", finish(7, 5, 0, 13, 13, 0, 5))
    check("jump before finish", finish(7, 5, 5, 2, 2, 5, 10))
    // Echo trễ Telegram cũ + xóa/gõ lại co vùng.
    check("stale lafm keep", !finish(4, 3, 0, 3, 3, 0, 2))
    check("backspace shrink keep", !finish(5, 3, 4, 8, 8, 4, 8))
    check("retype grow keep", !finish(6, 4, 4, 7, 7, 4, 7))
    // Echo token trước đến sau token mới: candidates 0..5, vùng
    // mới bắt đầu 6, con trỏ echo cũ tại 5.
    check("stale previous token keep", !finish(1, 1, 6, 5, 5, 0, 5))
    // Contenteditable không báo candidates, chưa biết vùng.
    check("contenteditable unknown keep", !finish(7, 5, -1, 5, 5, -1, -1))
    // Học điểm đầu vùng chỉ từ candidates đúng độ dài compose.
    check("learn region exact",
        ComposingEchoGuard.regionStartAfter(-1, 6, 11, 5, 11, 11) == 6)
    check("stale candidates do not teach",
        ComposingEchoGuard.regionStartAfter(-1, 0, 5, 1, 5, 5) == -1)
    check("known region not dragged by stale",
        ComposingEchoGuard.regionStartAfter(6, 0, 5, 1, 5, 5) == 6)
    check("no candidates keep known",
        ComposingEchoGuard.regionStartAfter(6, -1, -1, 5) == 6)

    // Đuôi autocomplete bôi đen không phải vùng chọn tay để
    // DEL/vuốt/giữ xóa (tester v4.7 Ca1): neo cuối vùng, echo
    // trễ neo trong vùng cũ/sau vùng đã co đều là đuôi; bôi
    // đen tay trong/trọn vùng, trước vùng, chưa biết vùng thì
    // không phải đuôi theo hình học.
    fun suffix(composed: Int, known: Int, selStart: Int, selEnd: Int) =
        ComposingEchoGuard.isAutocompleteSuffixSelection(
            composed, known, selStart, selEnd,
        )
    check("suffix anchor at composing end", suffix(5, 0, 5, 11))
    check("suffix stale anchor inside", suffix(5, 0, 3, 9))
    check("suffix stale anchor after shrink", suffix(4, 0, 5, 11))
    check("suffix offset region", suffix(5, 6, 11, 17))
    check("manual inside not suffix", !suffix(5, 0, 2, 5))
    check("manual whole word not suffix", !suffix(5, 0, 0, 5))
    check("manual before region not suffix", !suffix(5, 6, 0, 12))
    check("unknown region not suffix geometry", !suffix(5, -1, 5, 11))
    check("empty selection not suffix", !suffix(5, 0, 5, 5))
    check("no composing not suffix", !suffix(0, 0, 0, 6))

    // Telex từng phím trong ô URI (policy bật) ra tiếng Việt;
    // token domain cấu trúc lạ giữ nguyên như ô thường.
    for ((raw, want) in listOf(
        "tieengs" to "tiếng", "vieetj" to "việt",
        "thowif" to "thời", "tieets" to "tiết",
        "google" to "google", "facebook" to "facebook",
        "firefox" to "firefox", "push" to "push",
    )) {
        check("compose $raw", TelexEngine.compose(raw) == want,
            "got ${TelexEngine.compose(raw)}")
    }

    println("checks=$checks failures=$failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
