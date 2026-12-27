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
    ): FallbackVerdict {
        if (count <= 0) return FallbackVerdict.ALREADY_APPLIED
        if (beforeSnapshot == null || after == null) {
            return FallbackVerdict.UNKNOWN
        }
        if (beforeSnapshot.length < count) {
            return FallbackVerdict.UNKNOWN
        }
        return if (after == beforeSnapshot) {
            FallbackVerdict.SEND_FALLBACK
        } else {
            FallbackVerdict.ALREADY_APPLIED
        }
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
        private var updatesSinceHonoredProbe = 0
        var discarded = false
            private set

        fun reset() {
            consecutiveUnknown = 0
            appendHonored = false
            transformHonored = false
            updatesSinceHonoredProbe = 0
            discarded = false
        }

        /** Phím này có cần dò không, xét chữ trước/sau phím.
         *  Gọi ở mọi lần cập nhật composing (kể cả không dò)
         *  để bộ đếm dò định kỳ trong token dài chạy đúng. */
        fun shouldProbe(previous: String, composed: String): Boolean {
            if (discarded || composed.isEmpty()) return false
            if (consecutiveUnknown >= MAX_CONSECUTIVE_UNKNOWN) {
                return false
            }
            updatesSinceHonoredProbe++
            if (previous.isEmpty()) {
                // Âm tiết mới: phán quyết tôn trọng của âm
                // tiết trước không mang sang, editor có thể
                // bắt đầu nuốt từ âm tiết này.
                appendHonored = false
                transformHonored = false
                return true
            }
            val transform = !composed.startsWith(previous)
            if (transform && !transformHonored) return true
            if (!transform && !appendHonored) return true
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
            } else {
                appendHonored = true
            }
            return Verdict.HONORED
        }

        companion object {
            /** Null liên tiếp tối đa trước khi ngừng dò. */
            const val MAX_CONSECUTIVE_UNKNOWN = 4

            /** Dò lại sau chừng này lần cập nhật composing kể
             *  từ lần dò tôn trọng gần nhất, kể cả khi âm tiết/
             *  token hiện tại đã tôn trọng cả hai mốc. */
            const val RECHECK_EVERY_UPDATES = 12
        }
    }
}
