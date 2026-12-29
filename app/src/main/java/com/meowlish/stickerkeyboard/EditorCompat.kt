package com.meowlish.stickerkeyboard

/**
 * Tương thích editor (v5.8, user báo nhiều app không gõ được): phân loại theo HÀNH VI editor, không theo
 * package. Ba lớp editor làm chữ không hiện dù bàn phím vẫn mở:
 *
 * 1. Editor chỉ nhận phím cứng: khai inputType TYPE_NULL (class
 *    0 — view tự vẽ, terminal, game, một số WebView/RN chưa có
 *    editor thật). Hợp đồng Android: IME phải gửi KeyEvent;
 *    commitText/setComposingText/deleteSurroundingText trên
 *    InputConnection giả của các editor này bị bỏ qua lặng lẽ.
 *    [EditorFieldPolicy.Policy.keyEventsOnly] nhận diện lớp này,
 *    [keyStrokeFor] dịch ký tự thành phím cứng tương ứng.
 * 2. Editor nuốt composing lặng lẽ: setComposingText trả true
 *    nhưng chữ không vào/không ở lại (ô tìm kiếm controlled
 *    state kiểu React Native/Flutter/WebView framework: JS giữ
 *    value, mỗi lần render lại xóa vùng composing). Bản cũ chỉ
 *    chuyển commit-viết-lại khi setComposingText trả false nên
 *    lớp này gõ mãi không hiện chữ, tới space mới nhảy cả từ
 *    hoặc mất hẳn. [ComposingProbe] kiểm chứng chữ thật sự nằm
 *    trước con trỏ ở phím đầu + phím biến đổi đầu của MỖI âm
 *    tiết và định kỳ trong token dài: editor debounce/render
 *    lại (ô tìm kiếm controlled) có thể tôn trọng composing
 *    mấy âm tiết đầu rồi mới nuốt, dò hai mốc đầu phiên là
 *    không bao giờ phát hiện lại. Không đọc được văn bản
 *    (null, contenteditable WebView) thì coi như chưa biết,
 *    giữ composing như cũ và ngừng dò sau vài lần null liên
 *    tiếp để không thêm IPC vô hạn vào đường gõ nhanh.
 * 3. Editor trả false cho commitText/deleteSurroundingText:
 *    false không đồng nghĩa chưa áp dụng — editor lạ có thể
 *    đã áp dụng rồi mới trả false, gửi lại bằng KeyEvent ngay
 *    là nhân đôi chữ/xóa thừa ký tự trước. Service chụp văn
 *    bản trước con trỏ trước lệnh và đối chiếu sau khi bị
 *    trả false ([commitFallbackVerdict]/[deleteFallbackVerdict]):
 *    chỉ gửi phím cứng khi chứng minh được văn bản không đổi;
 *    đã đổi (đã áp dụng/biến đổi) hoặc không đọc được (null)
 *    thì không gửi lại, thà mất một fallback còn hơn nhân
 *    đôi/xóa chữ của user.
 *
 * Logic thuần, hằng số KeyEvent chép giá trị android.view.KeyEvent
 * để harness JVM kiểm được không cần android.jar.
 */
object EditorCompat {

    // Giá trị android.view.KeyEvent (không import Android).
    const val KEYCODE_UNKNOWN = 0
    const val KEYCODE_0 = 7
    const val KEYCODE_A = 29
    const val KEYCODE_SPACE = 62
    const val KEYCODE_ENTER = 66
    const val KEYCODE_DEL = 67
    const val KEYCODE_MINUS = 69
    const val KEYCODE_EQUALS = 70
    const val KEYCODE_LEFT_BRACKET = 71
    const val KEYCODE_RIGHT_BRACKET = 72
    const val KEYCODE_BACKSLASH = 73
    const val KEYCODE_SEMICOLON = 74
    const val KEYCODE_APOSTROPHE = 75
    const val KEYCODE_SLASH = 76
    const val KEYCODE_AT = 77
    const val KEYCODE_PLUS = 81
    const val KEYCODE_PERIOD = 56
    const val KEYCODE_COMMA = 55
    const val KEYCODE_GRAVE = 68
    const val META_SHIFT_ON = 0x00000041

    /** Một phím cứng: keyCode + meta (Shift cho hoa/ký tự phụ). */
    data class KeyStroke(val keyCode: Int, val metaState: Int = 0)

    /**
     * Phím cứng cho [ch], null khi không có phím vật lý tương ứng
     * (chữ có dấu, ký tự trang ký tự, emoji...): Service khi
     * đó theo [keySendPlan] thử KeyCharacterMap.getEvents của
     * hệ thống, vẫn không được thì gửi ACTION_MULTIPLE mang
     * nguyên chuỗi ký tự, không bỏ qua lặng lẽ và không nhân
     * đôi bằng commitText đã bị từ chối.
     */
    fun keyStrokeFor(ch: Char): KeyStroke? = when {
        ch in 'a'..'z' -> KeyStroke(KEYCODE_A + (ch - 'a'))
        ch in 'A'..'Z' -> KeyStroke(
            KEYCODE_A + (ch - 'A'), META_SHIFT_ON,
        )
        ch in '0'..'9' -> KeyStroke(KEYCODE_0 + (ch - '0'))
        ch == ' ' -> KeyStroke(KEYCODE_SPACE)
        ch == '\n' -> KeyStroke(KEYCODE_ENTER)
        ch == '.' -> KeyStroke(KEYCODE_PERIOD)
        ch == ',' -> KeyStroke(KEYCODE_COMMA)
        ch == '-' -> KeyStroke(KEYCODE_MINUS)
        ch == '=' -> KeyStroke(KEYCODE_EQUALS)
        ch == '[' -> KeyStroke(KEYCODE_LEFT_BRACKET)
        ch == ']' -> KeyStroke(KEYCODE_RIGHT_BRACKET)
        ch == '\\' -> KeyStroke(KEYCODE_BACKSLASH)
        ch == ';' -> KeyStroke(KEYCODE_SEMICOLON)
        ch == '\'' -> KeyStroke(KEYCODE_APOSTROPHE)
        ch == '/' -> KeyStroke(KEYCODE_SLASH)
        ch == '@' -> KeyStroke(KEYCODE_AT)
        ch == '+' -> KeyStroke(KEYCODE_PLUS)
        ch == '`' -> KeyStroke(KEYCODE_GRAVE)
        ch == '!' -> KeyStroke(KEYCODE_0 + 1, META_SHIFT_ON)
        ch == '?' -> KeyStroke(KEYCODE_SLASH, META_SHIFT_ON)
        ch == ':' -> KeyStroke(KEYCODE_SEMICOLON, META_SHIFT_ON)
        ch == '"' -> KeyStroke(KEYCODE_APOSTROPHE, META_SHIFT_ON)
        ch == '_' -> KeyStroke(KEYCODE_MINUS, META_SHIFT_ON)
        ch == '(' -> KeyStroke(KEYCODE_0 + 9, META_SHIFT_ON)
        ch == ')' -> KeyStroke(KEYCODE_0, META_SHIFT_ON)
        ch == '*' -> KeyStroke(KEYCODE_0 + 8, META_SHIFT_ON)
        ch == '&' -> KeyStroke(KEYCODE_0 + 7, META_SHIFT_ON)
        ch == '%' -> KeyStroke(KEYCODE_0 + 5, META_SHIFT_ON)
        ch == '$' -> KeyStroke(KEYCODE_0 + 4, META_SHIFT_ON)
        ch == '#' -> KeyStroke(KEYCODE_0 + 3, META_SHIFT_ON)
        ch == '<' -> KeyStroke(KEYCODE_COMMA, META_SHIFT_ON)
        ch == '>' -> KeyStroke(KEYCODE_PERIOD, META_SHIFT_ON)
        ch == '{' -> KeyStroke(KEYCODE_LEFT_BRACKET, META_SHIFT_ON)
        ch == '}' -> KeyStroke(KEYCODE_RIGHT_BRACKET, META_SHIFT_ON)
        ch == '|' -> KeyStroke(KEYCODE_BACKSLASH, META_SHIFT_ON)
        ch == '~' -> KeyStroke(KEYCODE_GRAVE, META_SHIFT_ON)
        ch == '^' -> KeyStroke(KEYCODE_0 + 6, META_SHIFT_ON)
        else -> null
    }

    /**
     * Phán quyết gửi lại bằng phím cứng sau khi editor trả
     * false cho commitText/deleteSurroundingText. false không
     * chứng minh lệnh chưa áp dụng: editor lạ có thể đã chèn/
     * xóa xong rồi mới trả false, gửi phím cứng ngay là nhân
     * đôi chữ hoặc xóa thừa ký tự trước con trỏ.
     */
    enum class FallbackVerdict {
        /** Chứng minh được văn bản không đổi: gửi phím cứng. */
        SEND_FALLBACK,

        /** Văn bản đã đổi như lệnh đã áp dụng: không gửi lại. */
        ALREADY_APPLIED,

        /**
         * Không chứng minh được (đọc null, hoặc ảnh chụp trước
         * lệnh không đọc được): không gửi lại. Mất fallback ở
         * editor thật sự từ chối mà không cho đọc là cái giá
         * để không nhân đôi/xóa chữ của user ở editor
         * false-nhưng-đã-áp-dụng mà cũng không cho đọc — hai
         * lớp này không phân biệt được từ ngoài.
         */
        UNKNOWN,
    }

    /** Số ký tự ngữ cảnh chụp kèm trước con trỏ khi kiểm chứng
     *  fallback, ngoài phần chữ sắp commit/xóa. Ngữ cảnh đủ
     *  dài để chuỗi lặp ngắn ("a" commit sau "a", xóa 1 trong
     *  "aa") vẫn phân biệt được đã/chưa áp dụng qua độ dài và
     *  nội dung ảnh chụp; dãy ký tự giống hệt dài hơn cửa sổ
     *  chụp thì hai trạng thái trùng nhau, giới hạn còn lại. */
    const val FALLBACK_CONTEXT_CHARS = 64

    /** Tran cua so anh chup kiem chung (v6.8): cua so co dinh
     *  64+len bao hoa o do dai van ban ~65 tro len, moi phan
     *  quyet dua tren anh chup bao hoa deu mo ho (chu lap dai
     *  hon cua so: da ap dung va bi nuot cho anh chup giong
     *  het) nen fallback bi tat thanh UNKNOWN — space/DEL/
     *  commit o editor controlled bi nuot ma khong gui lai
     *  duoc, go den do dai nhat dinh thi ket, phai an cach
     *  may lan moi go tiep duoc (user bao v6.7). Service doc
     *  anh chup voi cua so thich ung: bat dau du lon theo vi
     *  tri con tro da biet, anh chup cham tran thi nhan doi
     *  cua so doc lai truoc khi ra lenh, toi tran nay. Van ban
     *  dai hon tran van bao hoa nhung phan quyet stale can
     *  lech cua so (staleMatches) xu ly dung o moi do dai. */
    const val MAX_SNAPSHOT_WINDOW = 16384

    /** Cua so doc anh chup dau tien: du chua toan bo van ban
     *  truoc con tro khi biet vi tri con tro (selection da
     *  theo doi), cong ngu canh du phong de anh chup khong
     *  bao hoa; chua biet vi tri thi cua so toi thieu va
     *  [expandedSnapshotWindow] nhan doi khi cham tran. */
    fun snapshotWindow(minWindow: Int, cursorPosition: Int): Int {
        val byCursor = if (cursorPosition >= 0) {
            cursorPosition + FALLBACK_CONTEXT_CHARS
        } else {
            minWindow
        }
        return maxOf(minWindow, byCursor)
            .coerceAtMost(MAX_SNAPSHOT_WINDOW)
    }

    /** Cua so doc lai khi anh chup cham tran (bao hoa: van
     *  ban truoc con tro dai hon cua so, dau ngu canh bi cat).
     *  Null khi anh chup chua bao hoa hoac da toi tran. */
    fun expandedSnapshotWindow(
        window: Int,
        snapshotLength: Int,
    ): Int? = if (snapshotLength >= window &&
        window < MAX_SNAPSHOT_WINDOW
    ) {
        minOf(window * 2, MAX_SNAPSHOT_WINDOW)
    } else {
        null
    }

    /**
     * Chấm commitText trả false. [beforeSnapshot] là văn bản
     * trước con trỏ chụp ngay TRƯỚC commit, [after] chụp ngay
     * SAU, cùng một cửa sổ đọc; [textAfterCursor] là văn bản
     * sau con trỏ sau commit (editor giữ con trỏ trước chữ vừa
     * chèn). Chỉ SEND_FALLBACK khi ảnh chụp sau giống hệt
     * trước và chữ không nằm ngay sau con trỏ — bằng chứng
     * lệnh chưa áp dụng. Ảnh chụp đã đổi (chữ đã vào, editor
     * tự hoa/biến đổi, autocomplete viết lại đoạn trước) là
     * ALREADY_APPLIED; đọc null ở một trong hai ảnh chụp là
     * UNKNOWN trừ khi ảnh sau kết thúc bằng đúng [text] (đã
     * vào, không phân biệt hoa/thường vì editor tự hoa).
     */
    fun commitFallbackVerdict(
        text: String,
        beforeSnapshot: String?,
        after: String?,
        textAfterCursor: String? = null,
        window: Int = 0,
    ): FallbackVerdict {
        if (text.isEmpty()) return FallbackVerdict.ALREADY_APPLIED
        if (after == null) return FallbackVerdict.UNKNOWN
        if (beforeSnapshot == null) {
            return if (after.endsWith(text, ignoreCase = true) ||
                textAfterCursor?.startsWith(text, ignoreCase = true) == true
            ) {
                FallbackVerdict.ALREADY_APPLIED
            } else {
                FallbackVerdict.UNKNOWN
            }
        }
        if (after != beforeSnapshot) {
            return FallbackVerdict.ALREADY_APPLIED
        }
        if (textAfterCursor?.startsWith(text, ignoreCase = true) == true) {
            return FallbackVerdict.ALREADY_APPLIED
        }
        if (window > 0 && beforeSnapshot.length >= window) {
            // Anh chup bao hoa: commit that trong day ky tu
            // giong het cung khong doi anh chup, gui lai la
            // nhan doi.
            return FallbackVerdict.UNKNOWN
        }
        return FallbackVerdict.SEND_FALLBACK
    }

    /**
     * Chấm deleteSurroundingText([count], 0) trả false, cùng
     * nguyên tắc ảnh chụp trước/sau như [commitFallbackVerdict]:
     * không đổi mới gửi KEYCODE_DEL, đã đổi là đã xóa (gửi DEL
     * nữa là xóa thừa ký tự trước), null là UNKNOWN không gửi.
     * Ảnh chụp trước ngắn hơn [count] nghĩa là trước con trỏ
     * không đủ chữ để xóa như đã nhớ (chữ đã mất/con trỏ đã
     * dời): UNKNOWN, không DEL vào chữ khác.
     */
    fun deleteFallbackVerdict(
        count: Int,
        beforeSnapshot: String?,
        after: String?,
        window: Int = 0,
    ): FallbackVerdict {
        if (count <= 0) return FallbackVerdict.ALREADY_APPLIED
        if (beforeSnapshot == null || after == null) {
            return FallbackVerdict.UNKNOWN
        }
        if (beforeSnapshot.length < count) {
            return FallbackVerdict.UNKNOWN
        }
        if (after != beforeSnapshot) {
            return FallbackVerdict.ALREADY_APPLIED
        }
        if (window > 0 && beforeSnapshot.length >= window) {
            return FallbackVerdict.UNKNOWN
        }
        return FallbackVerdict.SEND_FALLBACK
    }

    /**
     * Nhip giu xoa (v6.2): pha ky tu tang toc 90ms -> 40ms,
     * pha xoa tu (tu lan lap [wordDeleteAfter]) co san
     * 160ms/tu nhu Gboard thay vi 30ms/tu cu (giu 3s xoa
     * 66 tu, lo tay). [repeatCount] la so lan lap sap chay.
     */
    fun deleteRepeatDelayMs(
        repeatCount: Int,
        wordDeleteAfter: Int,
    ): Long = if (repeatCount >= wordDeleteAfter) {
        maxOf(160L, 90L - repeatCount * 4L)
    } else {
        maxOf(40L, 90L - repeatCount * 4L)
    }

    /**
     * Chấm commitText("", 1) xóa vùng chọn trả false, cùng
     * nguyên tắc ảnh chụp trước/sau: [beforeSelected]/
     * [afterSelected] là chữ được chọn đọc ngay trước/sau
     * lệnh, [beforeAround]/[afterAround] là văn bản quanh
     * con trỏ (trước+sau) cùng cửa sổ. Vùng chọn đã mất
     * hoặc văn bản quanh đã đổi là đã xóa — gửi KEYCODE_DEL
     * nữa là xóa thừa ký tự trước con trỏ. Chỉ
     * SEND_FALLBACK khi vùng chọn còn nguyên và văn bản
     * quanh không đổi (chứng minh lệnh chưa áp dụng);
     * đọc null ở bất kỳ ảnh chụp nào là UNKNOWN, không DEL
     * mù. TYPE_NULL không qua đây: Service gửi DEL thẳng.
     */
    fun selectionDeleteFallbackVerdict(
        beforeSelected: String?,
        afterSelected: String?,
        beforeAround: String?,
        afterAround: String?,
    ): FallbackVerdict {
        if (beforeSelected.isNullOrEmpty()) {
            return FallbackVerdict.ALREADY_APPLIED
        }
        if (afterSelected == null || beforeAround == null ||
            afterAround == null
        ) {
            return FallbackVerdict.UNKNOWN
        }
        if (afterSelected != beforeSelected ||
            afterAround != beforeAround
        ) {
            return FallbackVerdict.ALREADY_APPLIED
        }
        return FallbackVerdict.SEND_FALLBACK
    }

    /**
     * Chấm performEditorAction trả false: [beforeSnapshot]/
     * [afterSnapshot] là văn bản quanh con trỏ + vị trí chọn
     * chụp ngay trước/sau action. Đã đổi (gửi tin nhắn xóa ô,
     * tìm kiếm viết lại query, con trỏ dời) là action đã làm
     * dù trả false — gửi KEYCODE_ENTER nữa là gửi hai lần.
     * Chỉ SEND_FALLBACK khi ảnh chụp giống hệt (chứng minh
     * chưa làm gì); null là UNKNOWN, không gửi mù. Giới hạn
     * còn lại: action đã làm mà không đổi văn bản/chọn (mở
     * màn hình kết quả giữ nguyên query) không phân biệt
     * được với chưa làm từ ngoài, vẫn gửi Enter như cũ.
     */
    fun editorActionFallbackVerdict(
        beforeSnapshot: String?,
        afterSnapshot: String?,
    ): FallbackVerdict {
        if (beforeSnapshot == null || afterSnapshot == null) {
            return FallbackVerdict.UNKNOWN
        }
        return if (afterSnapshot == beforeSnapshot) {
            FallbackVerdict.SEND_FALLBACK
        } else {
            FallbackVerdict.ALREADY_APPLIED
        }
    }

    /** Một bước gửi phím cứng: phím vật lý, hoặc chuỗi ký tự
     *  gửi bằng KeyEvent ACTION_MULTIPLE (characters). */
    sealed interface KeySend {
        data class Stroke(val stroke: KeyStroke) : KeySend
        data class Characters(val text: String) : KeySend
    }

    /**
     * Kế hoạch gửi [text] như phím cứng cho editor TYPE_NULL:
     * ký tự có phím vật lý gửi [KeySend.Stroke], dãy ký tự
     * không có phím (trang ký tự •√π÷×¶∆£¥€¢°…¡¿₫§©®™±²³½★,
     * chữ Việt có dấu, emoji) gộp thành [KeySend.Characters]
     * để Service thử KeyCharacterMap rồi chốt bằng
     * ACTION_MULTIPLE mang nguyên chuỗi — không ký tự nào
     * bị bỏ qua lặng lẽ như bản cũ khi KeyCharacterMap trả
     * null. Thứ tự ký tự giữ nguyên, cặp surrogate emoji
     * không bị tách.
     */
    fun keySendPlan(text: String): List<KeySend> {
        val plan = mutableListOf<KeySend>()
        val pending = StringBuilder()
        fun flush() {
            if (pending.isNotEmpty()) {
                plan.add(KeySend.Characters(pending.toString()))
                pending.clear()
            }
        }
        for (ch in text) {
            val stroke = keyStrokeFor(ch)
            if (stroke != null) {
                flush()
                plan.add(KeySend.Stroke(stroke))
            } else {
                pending.append(ch)
            }
        }
        flush()
        return plan
    }

    /**
     * Phán quyết kiểm chứng một lần cập nhật composing bằng
     * ảnh chụp văn bản trước/sau lệnh (v6.0, editor
     * controlled-state kiểu ô tìm kiếm RN/Flutter/WebView:
     * chữ thường append được nhưng biến đổi dấu cùng độ dài
     * a->á, aa->â, dd->đ bị nuốt/hoàn lại/nhân đôi).
     *
     * Điểm mù bản cũ: cửa sổ đọc max(composed, previous) +
     * endsWith(composed) nên editor chèn á SAU a thay vì thay
     * span (text "aá") vẫn HONORED. Ảnh chụp rộng kèm ngữ
     * cảnh trước âm tiết phân biệt được: kỳ vọng sau lệnh là
     * ngữ cảnh + composed, "aá" khác kỳ vọng "á" là
     * DISCARDED với staleInEditor="aá" để viết-lại xóa đúng
     * phần thừa rồi commit, không chồng thêm. Âm tiết trước
     * thật sự là "a" rồi âm tiết này "á" thì ảnh chụp trước
     * là "aa", kỳ vọng "aá" khớp nên vẫn HONORED.
     */
    enum class SnapshotVerdict { HONORED, DISCARDED, UNKNOWN }

    data class TransformJudgement(
        val verdict: SnapshotVerdict,
        /** Chữ âm tiết thật sự đang nằm trước con trỏ khi bị
         *  nuốt/hoàn/nhân đôi ("" nếu bị xóa sạch), để
         *  viết-lại xóa đúng phần đó. */
        val staleInEditor: String = "",
    )

    private fun removeSuffixIgnoreCase(
        text: String,
        suffix: String,
    ): String? = if (suffix.isEmpty()) {
        text
    } else if (text.endsWith(suffix, ignoreCase = true)) {
        text.dropLast(suffix.length)
    } else {
        null
    }

    /** Ảnh chụp sau có khớp kỳ vọng không, xét cửa sổ đọc
     *  [window] có thể cắt mất ngữ cảnh phía trước. */
    private fun snapshotMatches(
        expected: String,
        after: String,
        window: Int,
        beforeSaturated: Boolean = false,
    ): Boolean {
        if (after.equals(expected, ignoreCase = true)) return true
        if (window <= 0) return false
        if (expected.length > window) {
            return after.equals(
                expected.takeLast(window), ignoreCase = true,
            )
        }
        // v6.8 vong 2: expected ngan hon cua so ma anh chup
        // truoc chua bao hoa thi tong van ban ky vong biet
        // chinh xac, anh chup sau dai hon ket thuc bang
        // expected la chen/nhan doi chu truoc composed, khong
        // phai HONORED (ngu canh ket thuc trung composed bi
        // wipe cung ket thuc bang composed). Chi khi anh chup
        // truoc bao hoa dau ngu canh moi khong biet: cua so
        // truot lo them ky tu dau, anh chup sau ket thuc bang
        // expected day du (bao hoa hay chua) moi la khop.
        if (!beforeSaturated) return false
        return after.endsWith(expected, ignoreCase = true)
    }

    /**
     * Ngữ cảnh trước âm tiết đã mất khỏi editor chưa (v6.1):
     * ảnh chụp trước biến đổi là ngữ cảnh + [previous], ảnh
     * chụp sau không còn bắt đầu bằng ngữ cảnh đó và không
     * kết thúc bằng [previous] (hoàn dấu) thì editor đã tự
     * gửi/xóa cả phần đã chốt, không phải nuốt dấu — viết-lại
     * âm tiết vào đó là hồi chữ của tin đã gửi vào ô trống
     * ("afuck gà" gửi xong còn "gà"). Editor controlled nuốt
     * dấu giữ nguyên ngữ cảnh ("afuck ga"/"afuck "/"afuck
     * gaga") nên không khớp. Không đọc được, không có ngữ
     * cảnh (âm tiết đứng một mình), hoặc ảnh chụp sau chạm
     * trần cửa sổ đọc (không chứng minh được ngữ cảnh mất
     * hay chỉ trượt khỏi cửa sổ) đều trả false.
     */
    fun contextGone(
        beforeSnapshot: String?,
        previous: String,
        afterSnapshot: String?,
        window: Int,
    ): Boolean {
        if (beforeSnapshot == null || afterSnapshot == null) {
            return false
        }
        val context = removeSuffixIgnoreCase(
            beforeSnapshot, previous,
        ) ?: return false
        if (context.isEmpty()) return false
        if (window > 0 && afterSnapshot.length >= window) {
            return false
        }
        if (afterSnapshot.startsWith(context, ignoreCase = true)) {
            return false
        }
        // v6.2 ngu canh lap ("ga ga" xoa phan sau con "ga"):
        // anh chup sau la tien to ngan hon ngu canh nghia la
        // ngu canh cung bi an mot phan, khong phai wipe am
        // tiet (wipe giu nguyen ngu canh: "afuck ga" ->
        // "afuck " bang dung context). endsWith(previous)
        // ben duoi tung che ca nay vi "ga" trung previous.
        if (afterSnapshot.length < context.length &&
            context.startsWith(afterSnapshot, ignoreCase = true)
        ) {
            return true
        }
        if (previous.isNotEmpty() &&
            afterSnapshot.endsWith(previous, ignoreCase = true)
        ) {
            return false
        }
        // v6.3 cau dai bao hoa cua so (video user: cau 65 ky
        // tu, go tiep "fix" mat chu): anh chup truoc bi cat
        // mat dau ngu canh, anh chup sau cung cua so truot
        // di vai ky tu nen khong con bat dau bang ngu canh
        // da chup du ngu canh con nguyen trong editor.
        // Ngu canh da chup con nam trong anh chup sau, chi
        // con duoi ngan sau no (am tiet moi/wipe), la ngu
        // canh con nguyen o moi do dai doan, khong phai
        // gui/xoa. Gui giu am tiet ("... nao " -> "fi")
        // khong chua ngu canh dai, van DISCARD nhu cu.
        // v6.6: KHONG gate theo beforeSnapshot.length >=
        // window nua. Anh chup truoc chup voi cua so nho
        // (max(len)+64=67, cat 1 ky tu dau cua tong 68),
        // verify doc lai cua so phinh to (70) thay du 68 ky
        // tu: gate 67>=70 sai nen guard bao hoa bi vo hieu,
        // contextGone bao mat ngu canh oan va
        // verifyPendingEcho discard mat am tiet (video
        // 29/12: draft 65 + meos -> meo sac thoang qua roi
        // mat han; bien 64 < prefix < 64+len(am tiet)).
        // Ngu canh dai >=8 ky tu con nam nguyen trong anh
        // chup sau voi duoi ngan la bang chung ngu canh con
        // do, bat ke cua so doc truoc/sau lech nhau.
        if (context.length >= 8) {
            val at = afterSnapshot.indexOf(
                context, ignoreCase = true,
            )
            if (at >= 0 &&
                afterSnapshot.length - (at + context.length) <=
                previous.length + 16
            ) {
                return false
            }
        }
        return true
    }

    /** Chat luong khop stale (v6.8 vong 3): EXACT la anh
     *  chup sau dung bang (context + stale) cat cua so
     *  verify; EXPANDED la chi ket thuc bang context + stale
     *  kem dau ngu canh lo them/truot cua so. Ung vien EXACT
     *  thang ung vien chi EXPANDED: ngu canh duoi lap/trung
     *  composing (cccccccc, meomeomeomeo, meo lap 21 lan)
     *  lam stale ngan/rong khop gia qua endsWith du anh chup
     *  truoc chua bao hoa biet chinh xac ngu canh, keo ca ho
     *  thanh UNKNOWN hoac stale rong viet chong thua chu. */
    private enum class StaleMatch { NONE, EXACT, EXPANDED }

    /**
     * Stale ung vien co khop anh chup sau khong, can lech cua
     * so doc (v6.8). Anh chup sau la [window] ky tu cuoi cua
     * (ngu canh that + stale); [context] da chup la hau to cua
     * ngu canh that (bi cat dau khi cua so bao hoa). Stale dai
     * hon hoac bang [previous]: anh chup sau phai dung bang
     * (context + stale) cat cua so. Stale ngan hon previous
     * (wipe): anh chup sau truot them ky tu ngu canh o dau,
     * chi doi ket thuc bang context + stale. Ban cu suy stale
     * bang startsWith(context)/endsWith(previous): cua so bao
     * hoa lam anh chup sau truot khoi context da chup, stale
     * ra "" hoac previous oan — viet-lai chong chu moi len chu
     * cu thua ky tu (burst sau bien doi o ngu canh dai) hoac
     * xoa mat ky tu ngu canh trung previous (wipe bao hoa).
     *
     * Vong 3: nhanh EXPANDED (endsWith kem dau lo them/truot)
     * chi dung khi anh chup truoc THAT bao hoa so cua so chup
     * ([captureSaturated]: beforeSnapshot cham tran cua so
     * chup, dau ngu canh co the bi cat). Anh chup truoc chua
     * bao hoa thi ngu canh that biet chinh xac, anh chup sau
     * dai hon ket thuc bang context + stale ngan la chu chen/
     * nhan doi that, khong phai dau ngu canh lo them — khop
     * endsWith o do la khop gia cua duoi lap. Cua so verify
     * phinh hon cua so chup (v6.6 chup 67 verify 70) van dung
     * EXPANDED duoc khi caller truyen dung cua so chup qua
     * beforeWindow; mac dinh cua so chup = cua so verify nhu
     * Service production (pendingEchoWindow dung cho ca hai).
     */
    private fun staleMatchKind(
        context: String,
        previous: String,
        stale: String,
        afterSnapshot: String,
        window: Int,
        captureSaturated: Boolean,
    ): StaleMatch {
        // context + stale rong thi endsWith luon dung oan
        // (am tiet dung mot minh bi hoan ve previous):
        // chi khop khi anh chup sau cung rong (wipe).
        if (context.isEmpty() && stale.isEmpty()) {
            return if (afterSnapshot.isEmpty()) {
                StaleMatch.EXACT
            } else {
                StaleMatch.NONE
            }
        }
        val tail = context + stale
        val expectedAfter = if (window > 0 &&
            tail.length > window
        ) {
            tail.takeLast(window)
        } else {
            tail
        }
        if (afterSnapshot.equals(
                expectedAfter, ignoreCase = true,
            )
        ) {
            return StaleMatch.EXACT
        }
        if (!captureSaturated) return StaleMatch.NONE
        // Bao hoa cua so chup + stale ngan hon previous
        // (wipe): tong sau ngan hon tong truoc, cua so truot
        // lo them ky tu dau ngu canh khong biet, chi doi ket
        // thuc bang context + stale day du.
        if (stale.length < previous.length &&
            afterSnapshot.endsWith(tail, ignoreCase = true)
        ) {
            return StaleMatch.EXPANDED
        }
        // Cua so verify phinh hon cua so chup (v6.6: chup 67,
        // verify 70), dau ngu canh lo them o anh chup sau:
        // context dai (>=8, cung nguong contextGone) nam tron
        // o cuoi anh chup sau kem stale la bang chung can
        // lech. Context rong/ngan thi endsWith la khop gia
        // cua duplicate/wipe, khong dung nhanh nay.
        if (context.length >= 8 &&
            afterSnapshot.length > tail.length &&
            afterSnapshot.endsWith(tail, ignoreCase = true)
        ) {
            return StaleMatch.EXPANDED
        }
        return StaleMatch.NONE
    }

    fun judgeTransformSnapshot(
        beforeSnapshot: String?,
        previous: String,
        composed: String,
        afterSnapshot: String?,
        window: Int,
        beforeWindow: Int = window,
        synchronous: Boolean = false,
    ): TransformJudgement = judgeTransformSnapshot(
        beforeSnapshot, previous, composed, afterSnapshot,
        window, emptyList(), beforeWindow, synchronous,
    )

    private fun judgeTransformSnapshot(
        beforeSnapshot: String?,
        previous: String,
        composed: String,
        afterSnapshot: String?,
        window: Int,
        extraStaleCandidates: List<String>,
        beforeWindow: Int = window,
        synchronous: Boolean = false,
    ): TransformJudgement {
        if (beforeSnapshot == null || afterSnapshot == null) {
            return TransformJudgement(SnapshotVerdict.UNKNOWN)
        }
        val context = removeSuffixIgnoreCase(
            beforeSnapshot, previous,
        )
        if (context == null) {
            // Anh chup truoc khong chua chu am tiet truoc (con
            // tro da doi/autocomplete viet lai): chi ket luan
            // khi chu moi nam dung truoc con tro va khong nhan
            // doi chu moi hai lan lien tiep.
            val expectedLength = beforeSnapshot.length -
                previous.length + composed.length
            val duplicated = composed.isNotEmpty() &&
                (afterSnapshot.endsWith(
                    previous + composed + composed,
                    ignoreCase = true,
                ) || (afterSnapshot.length > expectedLength &&
                    afterSnapshot.endsWith(
                        composed + composed,
                        ignoreCase = true,
                    )))
            return if (!duplicated &&
                afterSnapshot.endsWith(
                    composed, ignoreCase = true,
                )
            ) {
                TransformJudgement(SnapshotVerdict.HONORED)
            } else {
                TransformJudgement(SnapshotVerdict.UNKNOWN)
            }
        }
        // Vong 3: bao hoa tinh so cua so CHUP anh truoc,
        // khong phai cua so verify. Chua bao hoa cua so chup
        // thi ngu canh biet chinh xac: anh chup sau dai hon
        // ket thuc bang expected la chen chu, khong HONORED
        // qua endsWith expanded.
        val captureSaturated = beforeWindow > 0 &&
            beforeSnapshot.length >= beforeWindow
        val expected = context + composed
        if (snapshotMatches(
                expected, afterSnapshot, window,
                beforeSaturated = captureSaturated,
            )
        ) {
            return TransformJudgement(SnapshotVerdict.HONORED)
        }
        if (context.isEmpty() && afterSnapshot.isEmpty()) {
            // v6.2/v6.8: am tiet dung mot minh + o trong.
            // Dong bo ngay trong phim dang xu ly (probe sau
            // setComposingText / setComposingText tra false):
            // editor controlled wipe/refuse, gui/xoa cua app
            // khong chen vao giua lenh nay duoc, viet-lai
            // commit am tiet ngay khong mat chu. Bat dong bo
            // (echo/timer/space sau do): khong phan biet duoc
            // wipe voi app gui/xoa that, UNKNOWN de Service
            // discard buffer theo o trong, khong hoi chu cu
            // vao o trong sau khi gui — danh doi ghi ro o
            // test v6.8 F4.
            return if (synchronous) {
                TransformJudgement(
                    SnapshotVerdict.DISCARDED, "",
                )
            } else {
                TransformJudgement(SnapshotVerdict.UNKNOWN)
            }
        }
        // Ung vien stale theo hanh vi editor (wipe/revert/
        // burst go tiep/nhan doi), can lech cua so bao hoa.
        // Nhan doi gom composed + composed (editor thay span
        // roi chen them mot ban, hoac append duplicate sau
        // pending ket: "tiêntiên"/"shopshop" ctx=0,
        // "cđươcđươc" sau ngu canh c) ben canh previous +
        // composed va previous + composed + composed (chen
        // sau chu cu). Ung vien khop chinh xac/can lech duoc
        // xet TRUOC shortcut HONORED duoi: wipe ngu canh ket
        // thuc trung composed ("cook c" -> "cook c") khop
        // stale rong, revert "cc" khop stale "c", duplicate
        // khop stale dai, khong bi endsWith(composed) che.
        val candidates = (
            listOf(
                "",
                previous,
            ) + extraStaleCandidates + listOf(
                composed + composed,
                previous + composed,
                previous + composed + composed,
            )
            ).distinct()
        // Vong 3: ung vien khop EXACT thang ung vien chi
        // khop EXPANDED. Duoi ngu canh lap/trung composing
        // lam stale ngan/rong khop expanded gia ben canh
        // stale dung khop exact (duplicate cc sau cccccccc,
        // revert meo sau meomeomeo, duplicate meomeo sau
        // meo lap): giu ca hai la UNKNOWN/stale sai du anh
        // chup chinh xac chua bao hoa.
        val matchedByKind = candidates.map { candidate ->
            candidate to staleMatchKind(
                context, previous, candidate, afterSnapshot,
                window, captureSaturated,
            )
        }
        val exactMatched = matchedByKind
            .filter { it.second == StaleMatch.EXACT }
            .map { it.first }
        val matched = exactMatched.ifEmpty {
            matchedByKind
                .filter { it.second == StaleMatch.EXPANDED }
                .map { it.first }
        }
        // Editor ton trong composed nhung sua ngu canh phia
        // truoc (autocorrect tu truoc): khong phai nuot dau,
        // tru khi ung vien stale khop chung minh nguoc lai
        // hoac duoi sau ngu canh nguyen ven dai hon composed
        // ma van ket thuc bang composed (append-sync chen
        // thua chu truoc composed: cook -> ccook, stale-read
        // cocookcook; ban cu endsWith(composed) cham HONORED
        // che mat chu thua, tester v6.8 F2). Shortcut chi khi
        // do dai anh chup sau dung bang ky vong context +
        // composed: wipe/revert/duplicate lech do dai khong
        // con HONORED oan khi ngu canh ket thuc trung chu
        // composing. Danh doi: autocorrect doi do dai ngu
        // canh hoac bao hoa ma khong khop snapshotMatches
        // thi UNKNOWN, khong viet-lai mu, thay vi HONORED
        // theo endsWith suong.
        val tailAfterContext = if (afterSnapshot.startsWith(
                context, ignoreCase = true,
            )
        ) {
            afterSnapshot.drop(context.length)
        } else {
            null
        }
        val insertedBeforeComposed = tailAfterContext != null &&
            tailAfterContext.length > composed.length &&
            tailAfterContext.endsWith(
                composed, ignoreCase = true,
            )
        val honoredExactLength =
            afterSnapshot.length == expected.length &&
                afterSnapshot.endsWith(
                    composed, ignoreCase = true,
                )
        // Cua so verify phinh hon cua so chup truoc (v6.6):
        // dau ngu canh lo them, anh chup sau dai hon ky vong
        // nhung ket thuc bang context dai + composed day du
        // va khong ung vien stale nao khop la HONORED.
        val honoredExpandedWindow = captureSaturated &&
            context.length >= 8 &&
            afterSnapshot.length > expected.length &&
            afterSnapshot.endsWith(expected, ignoreCase = true)
        if (matched.isEmpty() &&
            !insertedBeforeComposed &&
            (honoredExactLength || honoredExpandedWindow)
        ) {
            return TransformJudgement(SnapshotVerdict.HONORED)
        }
        if (contextGone(
                beforeSnapshot, previous, afterSnapshot, window,
            )
        ) {
            // Editor tự gửi/xóa cả ngữ cảnh đã chốt (v6.1):
            // không phải nuốt dấu, DISCARDED ở đây làm
            // Service viết-lại hồi âm tiết cũ vào ô trống.
            // UNKNOWN để Service đồng bộ discard buffer theo
            // selection/restart/ảnh chụp, không viết-lại.
            return TransformJudgement(SnapshotVerdict.UNKNOWN)
        }
        val stale = when {
            matched.size == 1 -> matched[0]
            matched.isNotEmpty() -> {
                // Nhieu ung vien cung khop (van ban lap tuan
                // hoan dai hon cua so): chi chon khi moi ung
                // vien cho cung ket qua viet-lai, con lai
                // UNKNOWN khong xoa/chong mu.
                val outcomes = matched.map { candidate ->
                    afterSnapshot.dropLast(candidate.length) +
                        composed
                }.distinct()
                if (outcomes.size == 1) {
                    matched[0]
                } else {
                    return TransformJudgement(
                        SnapshotVerdict.UNKNOWN,
                    )
                }
            }
            afterSnapshot.startsWith(
                context, ignoreCase = true,
            ) && context.length <= afterSnapshot.length ->
                // Duoi la sau ngu canh nguyen ven (editor chen
                // chu khac): stale la toan bo duoi do, gioi han
                // do dai o duoi.
                afterSnapshot.drop(context.length)
            else -> {
                // Can lech tong quat: tim do dai stale duy
                // nhat lam anh chup sau khop context + stale
                // sau khi truot cua so. Nhieu do dai cung khop
                // (lap tuan hoan) thi UNKNOWN.
                val maxStale = previous.length +
                    composed.length + composed.length
                val lengthsByKind = (0..minOf(
                    maxStale, afterSnapshot.length,
                )).map { length ->
                    length to staleMatchKind(
                        context, previous,
                        afterSnapshot.takeLast(length),
                        afterSnapshot, window,
                        captureSaturated,
                    )
                }
                val exactLengths = lengthsByKind
                    .filter { it.second == StaleMatch.EXACT }
                    .map { it.first }
                val lengths = exactLengths.ifEmpty {
                    lengthsByKind
                        .filter {
                            it.second == StaleMatch.EXPANDED
                        }
                        .map { it.first }
                }
                if (lengths.size == 1) {
                    afterSnapshot.takeLast(lengths[0])
                } else {
                    return TransformJudgement(
                        SnapshotVerdict.UNKNOWN,
                    )
                }
            }
        }
        // v6.3/v6.8: stale hop le toi da la chu cu + chu moi
        // (nhan doi), cong mot lan chu moi nua cho append
        // nhan doi. Dai hon the thi khong chung minh duoc
        // editor nuot dau: UNKNOWN, tuyet doi khong viet-lai
        // xoa stale dai an mat duoi cau cua user.
        if (stale.length > previous.length +
            composed.length + composed.length
        ) {
            return TransformJudgement(SnapshotVerdict.UNKNOWN)
        }
        return TransformJudgement(
            SnapshotVerdict.DISCARDED, stale,
        )
    }

    /**
     * Kiểm chứng echo bất đồng bộ sau biến đổi dấu (v6.0):
     * lần đọc đồng bộ ngay sau setComposingText có thể thấy
     * chữ mới (native buffer) rồi controlled-state render
     * lại hoàn về chữ cũ, nhất là biến đổi cùng độ dài con
     * trỏ không dời nên onUpdateSelection có thể không báo
     * hoặc báo giống hệt. Service giữ ảnh chụp trước biến
     * đổi + chữ trước/sau, kiểm lại khi echo tới, sau một
     * khoảng trễ ngắn, và trước khi chốt space/finish/xóa.
     * User đã gõ tiếp (currentComposed dài hơn
     * pendingComposed) thì stale kỳ vọng là previous + phần
     * gõ thêm, nhân đôi là previous + currentComposed.
     * Chỉ REVERTED khi chứng minh được chữ cũ/thừa nằm
     * trước con trỏ; còn lại UNKNOWN, không viết-lại mù.
     * v6.8: stale burst (previous + phan go them / phan go
     * them khi wipe) dua vao judgeTransformSnapshot lam ung
     * vien can lech cua so; ban cu judge tra DISCARDED
     * stale="" o ngu canh dai hon cua so nen nhanh ung vien
     * endsWith ben duoi khong bao gio chay, viet-lai chong
     * chu moi len chu cu thua ky tu.
     */
    fun judgeEcho(
        beforeSnapshot: String?,
        previous: String,
        pendingComposed: String,
        currentComposed: String,
        afterSnapshot: String?,
        window: Int,
        beforeWindow: Int = window,
    ): TransformJudgement {
        if (afterSnapshot == null || currentComposed.isEmpty()) {
            return TransformJudgement(SnapshotVerdict.UNKNOWN)
        }
        val suffix = if (currentComposed.startsWith(
                pendingComposed,
            )
        ) {
            currentComposed.drop(pendingComposed.length)
        } else {
            ""
        }
        if (beforeSnapshot != null) {
            val judged = judgeTransformSnapshot(
                beforeSnapshot, previous, currentComposed,
                afterSnapshot, window,
                listOf(
                    previous + suffix,
                    suffix,
                    // Vong 3: pending dung mot minh (editor
                    // ket o dang pending, user da go tiep):
                    // thieu ung vien nay thi chi con suy do
                    // dai tong quat, ngu canh bao hoa lap x
                    // cho nhieu do dai cung khop -> UNKNOWN,
                    // khong viet-lai duoc chu ket.
                    pendingComposed,
                    pendingComposed + currentComposed,
                    previous + currentComposed,
                ),
                beforeWindow,
            )
            if (judged.verdict != SnapshotVerdict.UNKNOWN) {
                return judged
            }
            // v6.2: ngu canh da mat (ke ca lap "ga ga" con
            // "ga") thi UNKNOWN la ket luan cuoi, khong de
            // stale-candidate ben duoi lat thanh DISCARDED
            // roi Service viet-lai hoi am tiet cu.
            if (contextGone(
                    beforeSnapshot, previous, afterSnapshot,
                    window,
                )
            ) {
                return TransformJudgement(
                    SnapshotVerdict.UNKNOWN,
                )
            }
        }
        // Fallback khi khong can lech duoc ngu canh (anh chup
        // truoc null/autocomplete viet lai ngu canh): ung
        // vien duplicate dai xet truoc suffix/previous ngan,
        // va do dai anh chup sau phai khop tong ky vong cat
        // cua so khi biet anh chup truoc. EndsWith suong
        // tung khop gia suffix "n"/"p" trong duplicate
        // "tiêntiên"/"shopshop" va HONORED wipe ngu canh ket
        // thuc trung current (v6.8 vong 2).
        val staleCandidates = listOf(
            previous + currentComposed + currentComposed,
            currentComposed + currentComposed,
            pendingComposed + currentComposed,
            // Vong 3: pending mot minh o fallback (anh chup
            // truoc null): judgeEcho(null, "", c, co, c)
            // stale dung la c, khong phai UNKNOWN.
            pendingComposed,
            previous + currentComposed,
            previous + suffix,
            suffix,
            previous,
        ).filter { it.isNotEmpty() }.distinct()
            .sortedByDescending { it.length }
        fun lengthMatches(tailLength: Int): Boolean {
            if (beforeSnapshot == null) return true
            val base = beforeSnapshot.length - previous.length
            if (base < 0) return false
            val expectedTotal = base + tailLength
            val expectedSnapshotLength = if (window > 0) {
                minOf(window, expectedTotal)
            } else {
                expectedTotal
            }
            return afterSnapshot.length ==
                expectedSnapshotLength
        }
        if (afterSnapshot.endsWith(
                currentComposed, ignoreCase = true,
            ) && lengthMatches(currentComposed.length) &&
            staleCandidates.none {
                it.length > currentComposed.length &&
                    lengthMatches(it.length) &&
                    afterSnapshot.endsWith(it, ignoreCase = true)
            } && !afterSnapshot.endsWith(
                currentComposed + currentComposed,
                ignoreCase = true,
            )
        ) {
            return TransformJudgement(SnapshotVerdict.HONORED)
        }
        val stale = staleCandidates.firstOrNull {
            lengthMatches(it.length) &&
                afterSnapshot.endsWith(it, ignoreCase = true)
        }
        return if (stale != null) {
            TransformJudgement(SnapshotVerdict.DISCARDED, stale)
        } else {
            TransformJudgement(SnapshotVerdict.UNKNOWN)
        }
    }

    /**
     * Hậu kiểm lệnh xóa/commit ở chế độ viết-lại (v6.0):
     * editor controlled có thể trả true nhưng nuốt lệnh lặng
     * lẽ — deleteSurroundingText bị bỏ qua mà commit ngay là
     * nhân đôi "aá", commitText bị bỏ qua là mất dấu. So ảnh
     * chụp trước/sau cùng cửa sổ: không đổi là SWALLOWED
     * (Service gửi lại bằng phím cứng DEL/ký tự), khớp kỳ
     * vọng là APPLIED, null/khác lạ là UNKNOWN không gửi mù.
     */
    enum class AppliedVerdict { APPLIED, SWALLOWED, UNKNOWN }

    fun deleteAppliedVerdict(
        beforeSnapshot: String?,
        deletedText: String,
        afterSnapshot: String?,
        window: Int,
    ): AppliedVerdict {
        if (beforeSnapshot == null || afterSnapshot == null ||
            deletedText.isEmpty()
        ) {
            return AppliedVerdict.UNKNOWN
        }
        val context = removeSuffixIgnoreCase(
            beforeSnapshot, deletedText,
        ) ?: return AppliedVerdict.UNKNOWN
        return when {
            afterSnapshot.equals(
                beforeSnapshot, ignoreCase = true,
            ) -> if (window > 0 &&
                beforeSnapshot.length >= window
            ) {
                // v6.2: anh chup bao hoa cua so doc, day ky
                // tu giong het dai hon cua so thi xoa that
                // cung cho anh chup khong doi: UNKNOWN,
                // khong DEL thua / nhan doi.
                AppliedVerdict.UNKNOWN
            } else {
                AppliedVerdict.SWALLOWED
            }
            snapshotMatches(
                context, afterSnapshot, window,
                beforeSaturated = window > 0 &&
                    beforeSnapshot.length >= window,
            ) -> AppliedVerdict.APPLIED
            else -> AppliedVerdict.UNKNOWN
        }
    }

    fun commitAppliedVerdict(
        beforeSnapshot: String?,
        committedText: String,
        afterSnapshot: String?,
        window: Int,
    ): AppliedVerdict {
        if (beforeSnapshot == null || afterSnapshot == null ||
            committedText.isEmpty()
        ) {
            return AppliedVerdict.UNKNOWN
        }
        val expected = beforeSnapshot + committedText
        return when {
            afterSnapshot.equals(
                beforeSnapshot, ignoreCase = true,
            ) -> if (window > 0 &&
                beforeSnapshot.length >= window
            ) {
                AppliedVerdict.UNKNOWN
            } else {
                AppliedVerdict.SWALLOWED
            }
            snapshotMatches(
                expected, afterSnapshot, window,
                beforeSaturated = window > 0 &&
                    beforeSnapshot.length >= window,
            ) -> AppliedVerdict.APPLIED
            else -> AppliedVerdict.UNKNOWN
        }
    }

    /**
     * Kiểm chứng composing có thật sự nằm trong editor không,
     * theo phiên ô nhập. Editor controlled-state có thể tôn
     * trọng composing mấy âm tiết đầu rồi mới nuốt khi
     * debounce/render lại chạy (ô tìm kiếm đồng bộ JS sau vài
     * trăm ms), nên phán quyết "tôn trọng" không được giữ cả
     * phiên: dò lại ở phím đầu và phím biến đổi đầu của MỖI
     * âm tiết (vùng composing được tạo lại mỗi âm tiết, hành
     * vi editor có thể đổi theo từng vùng/debounce), cộng dò
     * định kỳ mỗi [RECHECK_EVERY_UPDATES] lần cập nhật trong
     * token dài không có biên âm tiết. Chi phí tối đa hai lần
     * đọc mỗi âm tiết; editor không đọc được (null) thì ngừng
     * dò sau [MAX_CONSECUTIVE_UNKNOWN] lần null liên tiếp —
     * phán quyết tôn trọng/nuốt đọc được sẽ đặt lại bộ đếm
     * null, nên editor đọc được rồi mới null vẫn được dò lại
     * ở âm tiết sau thay vì bị khóa vĩnh viễn bởi vài lần
     * null đầu phiên.
     */
    class ComposingProbe {
        enum class Verdict { HONORED, DISCARDED, UNKNOWN }

        private var consecutiveUnknown = 0
        private var appendHonored = false
        private var transformHonored = false
        // v6.8: chung minh theo phien o nhap — editor da ton
        // trong ca append lan transform trong phien thi moi
        // giam do dinh ky; chua chung minh (token append-only
        // shop/drama chua co transform, hoac chua co append
        // sach) thi do moi phim, khong de editor controlled
        // nuot/hoan append giua token ma khong ai kiem chung
        // toi space (tester F3). Reset khi doi o/discard.
        private var appendHonoredSession = false
        private var transformHonoredSession = false
        private var updatesSinceHonoredProbe = 0
        var discarded = false
            private set

        /** Editor da chung minh ton trong ca append lan
         *  transform trong phien nay chua. */
        val sessionProven: Boolean
            get() = appendHonoredSession &&
                transformHonoredSession

        fun reset() {
            consecutiveUnknown = 0
            appendHonored = false
            transformHonored = false
            appendHonoredSession = false
            transformHonoredSession = false
            updatesSinceHonoredProbe = 0
            discarded = false
        }

        /** Phím này có cần dò không, xét chữ trước/sau phím.
         *  Gọi ở mọi lần cập nhật composing (kể cả không dò)
         *  để bộ đếm dò định kỳ trong token dài chạy đúng. */
        fun shouldProbe(previous: String, composed: String): Boolean {
            if (discarded || composed.isEmpty()) return false
            // v6.0: phim bien doi (a->á, aa->â, dd->đ, tiêng->
            // tiếng) luon do, ke ca khi da qua tran null: editor
            // controlled co the ton trong append (chu thuong an)
            // nhung nuot/hoan bien doi cung do dai, va lan doc
            // dong bo truoc echo co the null/chua cap nhat.
            // Tran null chi ap cho append de khong them IPC vo
            // han vao duong go nhanh o editor khong cho doc.
            val transform = previous.isNotEmpty() &&
                !composed.startsWith(previous)
            if (!transform &&
                consecutiveUnknown >= MAX_CONSECUTIVE_UNKNOWN
            ) {
                return false
            }
            updatesSinceHonoredProbe++
            if (previous.isEmpty()) {
                // Âm tiết mới: phán quyết tôn trọng của âm
                // tiết trước không mang sang, editor có thể
                // bắt đầu nuốt từ âm tiết này. Chung minh
                // theo phien giu nguyen de giam IPC khi editor
                // da ton trong ca hai dang trong phien.
                appendHonored = false
                transformHonored = false
                return true
            }
            if (transform) return true
            if (!sessionProven) return true
            if (!appendHonored) return true
            // Đã tôn trọng cả append lẫn transform trong âm
            // tiết/token này: chỉ dò lại định kỳ, phòng editor
            // nuốt muộn giữa token dài không biên âm tiết.
            return updatesSinceHonoredProbe >= RECHECK_EVERY_UPDATES
        }

        /**
         * Chấm một lần dò: [textBeforeCursor] là văn bản ngay
         * trước con trỏ đọc ngay sau setComposingText (null =
         * editor không cho đọc). Kết thúc bằng đúng chữ đang
         * compose (không phân biệt hoa/thường: editor tự hoa
         * đầu câu vẫn tính là tôn trọng) là HONORED; đọc được
         * mà không có chữ đó là DISCARDED — chữ bị nuốt.
         */
        fun judge(
            previous: String,
            composed: String,
            textBeforeCursor: String?,
        ): Verdict {
            if (textBeforeCursor == null) {
                consecutiveUnknown++
                return Verdict.UNKNOWN
            }
            consecutiveUnknown = 0
            val honored = textBeforeCursor.endsWith(composed) ||
                textBeforeCursor.lowercase()
                    .endsWith(composed.lowercase())
            if (!honored) {
                discarded = true
                return Verdict.DISCARDED
            }
            updatesSinceHonoredProbe = 0
            val transform = previous.isNotEmpty() &&
                !composed.startsWith(previous)
            if (transform) {
                transformHonored = true
                appendHonored = true
                transformHonoredSession = true
                appendHonoredSession = true
            } else {
                appendHonored = true
                appendHonoredSession = true
            }
            return Verdict.HONORED
        }

        /**
         * Chấm dò bằng ảnh chụp trước/sau lệnh (v6.0): phân
         * biệt thay span thật với chèn nhân đôi "aá", hoàn về
         * chữ cũ và xóa sạch — endsWith suông không phân
         * biệt được. Cập nhật trạng thái probe như [judge].
         */
        fun judgeSnapshot(
            previous: String,
            composed: String,
            beforeSnapshot: String?,
            afterSnapshot: String?,
            window: Int,
        ): TransformJudgement {
            // Probe dong bo ngay sau setComposingText trong
            // phim dang xu ly: wipe am tiet mot minh la editor
            // controlled, khong phai gui/xoa bat dong bo.
            val judged = judgeTransformSnapshot(
                beforeSnapshot, previous, composed,
                afterSnapshot, window, synchronous = true,
            )
            when (judged.verdict) {
                SnapshotVerdict.UNKNOWN -> consecutiveUnknown++
                SnapshotVerdict.DISCARDED -> {
                    consecutiveUnknown = 0
                    discarded = true
                }
                SnapshotVerdict.HONORED -> {
                    consecutiveUnknown = 0
                    updatesSinceHonoredProbe = 0
                    val transform = previous.isNotEmpty() &&
                        !composed.startsWith(previous)
                    if (transform) {
                        transformHonored = true
                        appendHonored = true
                        transformHonoredSession = true
                        appendHonoredSession = true
                    } else {
                        appendHonored = true
                        appendHonoredSession = true
                    }
                }
            }
            return judged
        }

        companion object {
            /** Null liên tiếp tối đa trước khi ngừng dò append. */
            const val MAX_CONSECUTIVE_UNKNOWN = 4

            /** Dò lại sau chừng này lần cập nhật composing kể
             *  từ lần dò tôn trọng gần nhất, kể cả khi âm tiết/
             *  token hiện tại đã tôn trọng cả hai mốc. */
            const val RECHECK_EVERY_UPDATES = 12
        }
    }
}
