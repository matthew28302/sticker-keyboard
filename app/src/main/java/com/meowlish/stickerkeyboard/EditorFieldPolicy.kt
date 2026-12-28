package com.meowlish.stickerkeyboard

/**
 * Phân loại ô nhập (EditorInfo) thành các trục độc lập, thay cho
 * một cờ "structured" duy nhất trước v4.7.
 *
 * Lỗi user báo: không gõ tiếng Việt trong Firefox. Nguyên nhân
 * chính nằm ở thanh địa chỉ/tìm kiếm của mọi trình duyệt (Firefox
 * InlineAutocompleteEditText khai inputType=0x11 =
 * TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_URI, hint "Search or enter
 * address"; Chrome omnibox, ô type=url trên web cũng vậy): cờ
 * structured cũ tắt luôn Telex nên phím dấu commit thẳng từng ký
 * tự (tieengs giữ nguyên). Nhưng ô URI của trình duyệt là ô tìm
 * kiếm, người dùng gõ tiếng Việt có dấu ở đó như ô chữ thường
 * (Gboard/Laban đều compose được), nên URI phải bật Telex trong
 * khi vẫn tắt gợi ý/học từ/tự hoa/double-space/khoảng trắng sau
 * dấu câu như ô có cấu trúc.
 *
 * Các trục:
 * - [Policy.password]: mật khẩu (kể cả web/visible/số): không
 *   composing lộ chữ, không gợi ý/học từ/clipboard/dịch.
 * - [Policy.telexAllowed]: được compose Telex hay commit thẳng
 *   từng ký tự. Tắt ở mật khẩu, email/web-email, ô username theo
 *   hint, và mọi class không phải TEXT (TYPE_NULL của
 *   GeckoView/plugin/terminal, số, điện thoại, ngày giờ). Bật ở
 *   URI, WEB_EDIT_TEXT (form web), FILTER (ô lọc/tìm kiếm),
 *   multiline/contenteditable, và cả khi app gắn
 *   TYPE_TEXT_FLAG_NO_SUGGESTIONS — cờ đó chỉ tắt gợi ý từ điển,
 *   không phải lệnh tắt bộ gõ (form web autocomplete=off, ô tìm
 *   kiếm trình duyệt, chế độ riêng tư đều gắn cờ này).
 * - [Policy.suggestionsAllowed]: gợi ý + học từ. Tắt khi
 *   structured hoặc NO_SUGGESTIONS hoặc không có EditorInfo.
 * - [Policy.structured]: tắt tự hoa đầu câu, double-space ra
 *   dấu chấm, khoảng trắng tự động sau dấu câu. URI vẫn
 *   structured dù Telex bật.
 *
 * Logic thuần, hằng số chép giá trị android.text.InputType để
 * harness JVM kiểm được không cần android.jar; Service truyền
 * EditorInfo.inputType/hintText vào.
 */
object EditorFieldPolicy {

    // Giá trị android.text.InputType (không import Android).
    const val TYPE_NULL = 0
    const val TYPE_MASK_CLASS = 0x0000000f
    const val TYPE_CLASS_TEXT = 1
    const val TYPE_CLASS_NUMBER = 2
    const val TYPE_CLASS_PHONE = 3
    const val TYPE_CLASS_DATETIME = 4
    const val TYPE_MASK_VARIATION = 0x00000ff0
    const val TYPE_TEXT_VARIATION_URI = 0x00000010
    const val TYPE_TEXT_VARIATION_EMAIL_ADDRESS = 0x00000020
    const val TYPE_TEXT_VARIATION_PASSWORD = 0x00000080
    const val TYPE_TEXT_VARIATION_VISIBLE_PASSWORD = 0x00000090
    const val TYPE_TEXT_VARIATION_WEB_EDIT_TEXT = 0x000000a0
    const val TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS = 0x000000d0
    const val TYPE_TEXT_VARIATION_WEB_PASSWORD = 0x000000e0
    const val TYPE_NUMBER_VARIATION_PASSWORD = 0x00000010
    const val TYPE_TEXT_FLAG_NO_SUGGESTIONS = 0x00080000

    data class Policy(
        val password: Boolean,
        val telexAllowed: Boolean,
        val suggestionsAllowed: Boolean,
        val structured: Boolean,
        // Editor chỉ nhận phím cứng (TYPE_NULL, class 0): mọi
        // ký tự/xóa/space/Enter phải gửi KeyEvent, commitText
        // bị InputConnection giả bỏ qua lặng lẽ (v5.8).
        val keyEventsOnly: Boolean = false,
    )

    /**
     * [inputType] null = không có EditorInfo (app chưa khai ô):
     * giữ hành vi cũ, Telex bật, không gợi ý. [hint] là
     * EditorInfo.hintText (placeholder/label của ô).
     */
    fun classify(inputType: Int?, hint: String?): Policy {
        if (inputType == null) {
            return Policy(
                password = false,
                telexAllowed = true,
                suggestionsAllowed = false,
                structured = false,
            )
        }
        val cls = inputType and TYPE_MASK_CLASS
        val variation = inputType and TYPE_MASK_VARIATION
        val password = cls == TYPE_CLASS_TEXT && (
            variation == TYPE_TEXT_VARIATION_PASSWORD ||
                variation == TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == TYPE_TEXT_VARIATION_WEB_PASSWORD
            ) || (
            cls == TYPE_CLASS_NUMBER &&
                variation == TYPE_NUMBER_VARIATION_PASSWORD
            )
        if (password || cls != TYPE_CLASS_TEXT) {
            // Mật khẩu + TYPE_NULL/số/điện thoại/ngày giờ: commit
            // thẳng, không compose. TYPE_NULL là ô chỉ nhận phím
            // cứng (GeckoView chưa focus editor/plugin, terminal,
            // view tự vẽ): keyEventsOnly để Service gửi KeyEvent
            // thay commitText bị bỏ qua; khi editor thật sẵn sàng
            // app restartInput sang TYPE_CLASS_TEXT và phân loại
            // lại lúc đó.
            return Policy(
                password = password,
                telexAllowed = false,
                suggestionsAllowed = false,
                structured = true,
                keyEventsOnly = cls == TYPE_NULL,
            )
        }
        if (variation == TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
            isUsernameLikeHint(hint)
        ) {
            // Email/username: dấu tiếng Việt làm hỏng địa chỉ/tên
            // đăng nhập ("maisa" giữ nguyên), commit thẳng.
            return Policy(
                password = false,
                telexAllowed = false,
                suggestionsAllowed = false,
                structured = true,
            )
        }
        if (variation == TYPE_TEXT_VARIATION_URI) {
            // Thanh địa chỉ/tìm kiếm trình duyệt + ô type=url:
            // Telex bật để tìm kiếm tiếng Việt, nhưng không gợi
            // ý/học từ/tự hoa/double-space như ô có cấu trúc.
            return Policy(
                password = false,
                telexAllowed = true,
                suggestionsAllowed = false,
                structured = true,
            )
        }
        return Policy(
            password = false,
            telexAllowed = true,
            suggestionsAllowed =
                inputType and TYPE_TEXT_FLAG_NO_SUGGESTIONS == 0,
            structured = false,
        )
    }

    private val USERNAME_KEYWORDS = listOf(
        "username", "user name", "tên đăng nhập", "ten dang nhap",
        "tài khoản", "tai khoan", "email", "e-mail",
    )

    // Hint chứa động từ tìm kiếm là placeholder ô tìm, không phải
    // nhãn ô đăng nhập, dù có nhắc email/tài khoản trong câu
    // ("Tìm kiếm theo tên, email hoặc tài khoản" trên web từng
    // tắt Telex cả ô tìm vì quét chuỗi con).
    private val SEARCH_HINT_WORDS = setOf(
        "tìm", "tim", "search", "lọc", "loc", "filter",
    )

    /**
     * Hint có phải nhãn ô username/email không. Chỉ nhận nhãn
     * ngắn (tối đa 6 từ) bắt đầu/kết thúc bằng từ khóa, có thể
     * kèm tiền tố nhập/enter/your ("Nhập tên đăng nhập",
     * "Email hoặc số điện thoại", "Địa chỉ email"). Câu
     * placeholder dài hoặc câu tìm kiếm không tính.
     */
    fun isUsernameLikeHint(hint: String?): Boolean {
        if (hint.isNullOrBlank()) return false
        val normalized = hint.lowercase()
            .replace(Regex("[\\s:：*]+"), " ")
            .trim()
            .trim('.', '…')
            .trim()
        if (normalized.isEmpty()) return false
        val label = normalized
            .removeSuffix(" của bạn")
            .removeSuffix(" cua ban")
        val words = label.split(' ')
        if (words.size > 6) return false
        if (words.any { it.trim(',', ';') in SEARCH_HINT_WORDS }) {
            return false
        }
        val prefixes = listOf("nhập ", "nhap ", "enter ", "your ")
        return USERNAME_KEYWORDS.any { keyword ->
            label == keyword ||
                label.startsWith("$keyword ") ||
                label.endsWith(" $keyword") ||
                prefixes.any { label.startsWith(it + keyword) }
        }
    }

    /**
     * Danh tính một ô nhập để phân biệt restart cùng ô với
     * đổi ô thật, từ các trường EditorInfo Service truyền vào.
     * [fieldId]/[fieldName] là định danh mạnh của view khi app
     * khai (khác 0/không rỗng); [hint]/[label]/[imeOptions]
     * chỉ là dấu hiệu yếu: placeholder có thể đổi/mất giữa
     * chừng khi app controlled-state restartInput sau mỗi
     * phím, và hai ô tìm kiếm khác nhau vẫn trùng hint nhau.
     */
    data class FieldIdentity(
        val packageName: String,
        val inputType: Int,
        val fieldId: Int = 0,
        val fieldName: String? = null,
        val hint: String? = null,
        val label: String? = null,
        val imeOptions: Int = 0,
    )

    enum class IdentityRelation {
        /** Định danh mạnh khớp: cùng một ô, hint đổi cũng vậy. */
        SAME,

        /** Khác package/inputType hoặc định danh mạnh khác. */
        DIFFERENT,

        /**
         * Không có định danh mạnh để kết luận: trùng
         * package+inputType (kể cả trùng/khác hint) vẫn có thể
         * là hai ô khác nhau trong cùng app, hoặc cùng ô đổi
         * placeholder. Chỉ kiểm chứng chữ trong editor mới
         * phân biệt được.
         */
        AMBIGUOUS,
    }

    fun identityRelation(
        previous: FieldIdentity,
        current: FieldIdentity,
    ): IdentityRelation {
        if (previous.packageName != current.packageName) {
            return IdentityRelation.DIFFERENT
        }
        // v6.2: dinh danh manh thang inputType — cung fieldId/
        // fieldName ma app doi inputType giua am tiet (bat/tat
        // NO_SUGGESTIONS, show/hide password) van la cung o,
        // khong finish-keep bat buffer phai readopt.
        if (previous.fieldId != 0 && current.fieldId != 0) {
            return if (previous.fieldId == current.fieldId) {
                IdentityRelation.SAME
            } else {
                IdentityRelation.DIFFERENT
            }
        }
        val previousName = previous.fieldName?.takeIf { it.isNotEmpty() }
        val currentName = current.fieldName?.takeIf { it.isNotEmpty() }
        if (previousName != null && currentName != null) {
            return if (previousName == currentName) {
                IdentityRelation.SAME
            } else {
                IdentityRelation.DIFFERENT
            }
        }
        if (previous.inputType != current.inputType) {
            return IdentityRelation.DIFFERENT
        }
        return IdentityRelation.AMBIGUOUS
    }

    /**
     * Có giữ buffer composing/trạng thái viết-lại qua lần
     * startInput này không. [containsComposing] là kiểm chứng
     * editor hiện tại còn chứa đúng chữ đang compose ngay
     * trước con trỏ: true/false đọc được, null không đọc được.
     *
     * - DIFFERENT: không bao giờ giữ, chữ của ô cũ không được
     *   chảy sang ô mới.
     * - SAME (định danh mạnh): giữ trừ khi đọc được mà chữ
     *   không còn (con trỏ đã dời/nội dung đã khác); null vẫn
     *   giữ vì đã chắc cùng ô.
     * - AMBIGUOUS: chỉ giữ khi đọc được và chữ khớp đúng —
     *   bằng chứng ô hiện tại đang chứa âm tiết đó. Null mà
     *   giữ là coi hai ô trùng package+inputType là một ô:
     *   đổi ô thật giữa hai ô tìm kiếm không cho đọc văn bản
     *   sẽ mang buffer + trạng thái viết-lại sang ô mới và
     *   phím tiếp theo chèn/xóa nhầm ở đó. Ngoại lệ duy nhất:
     *   [restarting] do framework báo restartInput cùng ô,
     *   khi đó null vẫn giữ (restart giữa âm tiết ở editor
     *   không cho đọc, kiểu GeckoView) nhưng đọc được mà
     *   không khớp thì vẫn chốt.
     */
    fun shouldKeepComposingBuffer(
        relation: IdentityRelation,
        restarting: Boolean,
        containsComposing: Boolean?,
    ): Boolean = when (relation) {
        IdentityRelation.DIFFERENT -> false
        IdentityRelation.SAME -> containsComposing != false
        IdentityRelation.AMBIGUOUS ->
            containsComposing == true ||
                (restarting && containsComposing != false)
    }
}
