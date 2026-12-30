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

    /**
     * v6.9 sua theo duoi DO THAT (measured-tail repair), thay
     * viec doan stale tu snapshot: Service chup [anchor] la
     * ngu canh ngay truoc token luc token bat dau (toi da 48
     * ky tu cuoi truoc con tro). Moi lan kiem chung, duoi
     * that cua token trong editor la phan sau lan xuat hien
     * cuoi cua anchor trong anh chup sau. Duoi == [expected]
     * la HONORED; khac la REPAIR voi actualTail do duoc de
     * xoa dung phan do roi commit expected, khong doan, khong
     * commit chong len duoi chua do. Anchor ngan lap nhieu
     * lan cho cac duoi khac nhau, anchor khong con trong anh
     * chup, anh chup bao hoa khong chua du anchor+duoi, hoac
     * khong doc duoc deu UNKNOWN de caller widen/doc lai
     * hoac fallback judge cu, tuyet doi khong sua mu.
     * Anchor rong nghia la token o dau van ban: anh chup
     * chua bao hoa thi toan bo anh chup la duoi that.
     */
    enum class MeasuredVerdict { HONORED, REPAIR, UNKNOWN }

    data class MeasuredRepair(
        val verdict: MeasuredVerdict,
        val actualTail: String = "",
    )

    fun measuredRepair(
        anchor: String?,
        expected: String,
        after: String?,
        window: Int,
        maxTail: Int,
    ): MeasuredRepair {
        if (anchor == null || after == null) {
            return MeasuredRepair(MeasuredVerdict.UNKNOWN)
        }
        val saturated = window > 0 && after.length >= window
        if (anchor.isEmpty()) {
            if (saturated) {
                return MeasuredRepair(MeasuredVerdict.UNKNOWN)
            }
            return if (after.equals(expected, ignoreCase = true)) {
                MeasuredRepair(MeasuredVerdict.HONORED, after)
            } else if (after.length <= maxTail) {
                MeasuredRepair(MeasuredVerdict.REPAIR, after)
            } else {
                MeasuredRepair(MeasuredVerdict.UNKNOWN)
            }
        }
        // HONORED do truc tiep: anh chup ket thuc anchor +
        // expected (autocap hoa dau van tinh). Bao hoa ma
        // anchor+expected dai hon cua so thi phan anchor con
        // thay duoc phai khop hau to anchor.
        if (after.endsWith(expected, ignoreCase = true) &&
            (anchor.length >= 4 || anchor.contains(' '))
        ) {
            val beforeExpected = after.dropLast(expected.length)
            val anchorVisible = if (saturated &&
                anchor.length > beforeExpected.length
            ) {
                anchor.takeLast(beforeExpected.length)
            } else {
                anchor
            }
            if (beforeExpected.endsWith(
                    anchorVisible, ignoreCase = true,
                )
            ) {
                return MeasuredRepair(
                    MeasuredVerdict.HONORED, expected,
                )
            }
        }
        // Tim moi lan xuat hien anchor, duoi sau no trong
        // gioi han do dai token hop ly. Token khong chua
        // khoang trang: duoi chua khoang trang khi anchor
        // ket thuc bang khoang trang la lan xuat hien cu
        // trong ngu canh, loai bo.
        val tails = mutableListOf<String>()
        var from = 0
        while (true) {
            val at = after.indexOf(anchor, from, ignoreCase = true)
            if (at < 0) break
            val tail = after.substring(at + anchor.length)
            if (tail.length <= maxTail &&
                !(anchor.endsWith(' ') && tail.contains(' '))
            ) {
                tails.add(tail)
            }
            from = at + 1
        }
        if (tails.isEmpty()) {
            return MeasuredRepair(MeasuredVerdict.UNKNOWN)
        }
        // Lan xuat hien cuoi (duoi ngan nhat) la neo sat
        // token nhat khi anchor du dai hoac chua khoang
        // trang. Anchor ngan lap cho duoi khac nhau la mo
        // ho that: UNKNOWN, khong doan xoa vao ngu canh.
        val distinct = tails.distinct()
        val tail = when {
            distinct.size == 1 -> distinct[0]
            anchor.length >= 8 || anchor.contains(' ') ->
                tails.last()
            else -> return MeasuredRepair(
                MeasuredVerdict.UNKNOWN,
            )
        }
        return if (tail.equals(expected, ignoreCase = true)) {
            MeasuredRepair(MeasuredVerdict.HONORED, tail)
        } else {
            MeasuredRepair(MeasuredVerdict.REPAIR, tail)
        }
    }


    // ---- v6.9 vong 2: guard token vua chot dinh danh duy nhat ----
    // Loi vong 1: verifyCommitGuard dung lastIndexOf(anchor)
    // nen cau lap tu ("anh anh anh", "hoom nay hoom mai")
    // khop lan xuat hien SAU, doan token dang go do bi coi
    // la word da chot bi hoan, guard sua de len chu user
    // vua go va hen lai vo han (runaway timer). Dinh danh
    // dung phai gom ca hau to ky vong: anchor + segment +
    // journalRest (separator + moi token/ky tu da chot sau
    // word, theo nhat ky commit cua Service) + token dang
    // compose. Chi sua khi DUY NHAT mot lan xuat hien anchor
    // khop toan bo hau to do va segment la dang hoan da
    // biet (stage truoc/raw/literal/bo dau), khong bao gio
    // sua segment la chu user vua go khong thuoc tap hoan.
    enum class GuardVerdict { HONORED, REPAIR, UNKNOWN }

    data class GuardPlan(
        val verdict: GuardVerdict,
        val segment: String = "",
        val tail: String = "",
        // Editor snapshot cat hau to: tail chi con segment,
        // journalRest + token hien tai mat khoi editor.
        // Caller dung lai word + journalRest + composed.
        val truncated: Boolean = false,
        // So ky tu journal da chot mat khoi editor khi
        // truncated: >=2 sua ngay, 1 can hai lan do on
        // dinh (phan biet ap dung tre separator don).
        val truncatedMissing: Int = 0,
        // Hau to dung day du khi segment dinh word sau
        // (đddeeuổn): caller commit nguyen chuoi nay thay
        // tail, khong suy tu rest editor da mat separator.
        val correctedTail: String? = null,
    )

    /** Word da chot sau trong journalRest co the dang bi
     *  editor hoan: vi tri trong journalRest + dang dung +
     *  cac dang hoan chap nhan khi khop rest. */
    data class GuardSpan(
        val offset: Int,
        val word: String,
        val variants: Set<String>,
    ) {
        // Sap xep mot lan khi tao span, guardPlan khop rest
        // moi echo khong sap xep lai tap variant lon.
        val forms: List<String> = (listOf(word) +
            variants.sortedByDescending { it.length })
            .distinct()
    }

    /** Tap dang hoan cua mot word da chot: stage hien thi
     *  tung phim, raw Telex, literal Telex, bo dau thanh,
     *  bo moi dau, literal cua dang bo dau (ddax/ddã/đa/da
     *  cho đã; chao/chaof cho chào). Bo word dung khoi tap:
     *  segment == word la HONORED rieng. */
    fun revertVariants(
        word: String,
        raw: String,
        stages: List<String>,
        // Dang compose cua tung tien to raw (index i-1 =
        // raw.substring(0, i)), caller tinh bang TelexEngine
        // de EditorCompat khong phu thuoc engine (harness
        // cu bien dich EditorCompat doc lap).
        prefixForms: List<String> = emptyList(),
    ): Set<String> {
        val out = mutableSetOf<String>()
        out.addAll(stages)
        if (raw.isNotEmpty()) out.add(raw)
        out.add(literalTelex(word))
        out.add(stripTone(word))
        out.add(plainLetters(word))
        out.add(literalTelex(stripTone(word)))
        out.add(literalTelex(plainLetters(word)))
        // Editor literal hoa dang mu/moc ma giu dau thanh
        // tren chu goc (đã -> ddã, chào -> chaò): bung chu
        // co dau mu/moc/trang thanh cap Telex, giu nguyen
        // dau thanh con lai.
        out.add(buildString(word.length + 4) {
            for (ch in word) {
                val base = stripToneMap[ch]
                append(
                    when {
                        base != null &&
                            literalBaseMap.containsKey(base) ->
                            literalBaseMap[base] +
                                ch.toString()
                                    .let { stripTone(it) }
                                    .let { "" }
                        else -> literalBaseMap[ch]
                            ?: ch.toString()
                    },
                )
            }
        })
        // Stage suy tu tien to raw: stages ghi lai co the
        // mat khi guard token truoc sua giua chung (cook
        // mat stage cô), tien to raw compose lai cho dang
        // trung gian day du (c/co/cô/cook, s/se/sẻ/serv).
        if (raw.isNotEmpty()) {
            for (i in 1..raw.length) {
                val prefixForm = prefixForms.getOrNull(i - 1)
                    ?: continue
                out.add(prefixForm)
                // Editor hoan ve dang tien to roi giu hau
                // to raw sau diem bien doi (sẻ + rver =
                // sẻrver, cô + ok = côok): dang tien to
                // ghep hau to raw con lai, ke ca phim dau.
                if (i < raw.length) {
                    out.add(prefixForm + raw.substring(i))
                    out.add(
                        prefixForm + raw.substring(i - 1),
                    )
                    // Hoan ve dang tien to o stage sau hon
                    // (sẻ + er = sẻer khi serv bi hoan):
                    // hau to raw bat dau o moi vi tri sau.
                    for (j in i + 1 until raw.length) {
                        out.add(
                            prefixForm + raw.substring(j),
                        )
                    }
                }
            }
        }
        // Hoan tung ky tu mot: editor hoan rieng đ->d
        // trong được thanh dược, hoan dau thanh mot chu
        // trong word dai. Thay tung vi tri bang dang
        // plain/strip/literal cua ky tu do.
        for (i in word.indices) {
            val ch = word[i]
            val subs = setOf(
                plainLetters(ch.toString()),
                stripTone(ch.toString()),
                literalTelex(ch.toString()),
            )
            for (sub in subs) {
                if (sub != ch.toString()) {
                    out.add(
                        word.substring(0, i) + sub +
                            word.substring(i + 1),
                    )
                }
            }
        }
        // Span mat chen lai phim cuoi sau word (cookk).
        if (raw.isNotEmpty()) {
            out.add(word + raw.last())
        }
        // Span composing mat giua chung: editor chen dang
        // day du sau dang do dang (aanh/ananh, kikiêm) thay
        // vi thay the. Dang ghep stage+stage/word la dang
        // hoan/nhan doi da biet cua word, guard sua segment
        // do ve word khi hau to journal khop duy nhat.
        val recorded = (stages + word).distinct()
        val stageForms = (recorded + out.filter {
            it.length <= word.length + 2
        }).distinct()
        for (a in stageForms) {
            for (b in stageForms) {
                if (a != b && a.isNotEmpty() &&
                    b.isNotEmpty() &&
                    (a in recorded || b in recorded)
                ) {
                    out.add(a + b)
                }
            }
        }
        out.removeAll {
            it.isEmpty() || it.equals(word, ignoreCase = true)
        }
        return out
    }

    /** Khoang cach sua doi gioi han: segment editor pha
     *  nhieu lop hoan chong nhau (đddeeue) khong nam
     *  trong tap variant sinh san nhung gan word/raw.
     *  Chi chap nhan khi hau to journal khop duy nhat o
     *  guardPlan, khong sua chu user khac han. */
    private fun editDistanceAtMost(
        a: String,
        b: String,
        max: Int,
    ): Boolean {
        if (kotlin.math.abs(a.length - b.length) > max) {
            return false
        }
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            var rowMin = cur[0]
            for (j in 1..b.length) {
                val cost = if (a[i - 1].equals(
                        b[j - 1], ignoreCase = true,
                    )
                ) {
                    0
                } else {
                    1
                }
                cur[j] = minOf(
                    prev[j] + 1, cur[j - 1] + 1,
                    prev[j - 1] + cost,
                )
                rowMin = minOf(rowMin, cur[j])
            }
            if (rowMin > max) return false
            prev = cur
        }
        return prev[b.length] <= max
    }

    /** [needle] la day con cua [hay] (khong phan biet
     *  hoa thuong): khung chu goc word con trong segment
     *  bi hoan nhieu lop. */
    private fun plainSubsequence(
        needle: String,
        hay: String,
    ): Boolean {
        if (needle.isEmpty()) return false
        var i = 0
        for (ch in hay) {
            if (ch.equals(needle[i], ignoreCase = true)) {
                i++
                if (i >= needle.length) return true
            }
        }
        return false
    }

    /** [x] la dang hoi sinh cua chu user vua xoa
     *  [deleted]: tien to cua deleted hoac dang literal/
     *  bo dau cua no (k/ki/kiem/kiee/kiểm t), hoac deleted
     *  day du kem hau to ngan. Dung cho tombstone sau xoa
     *  xuyen bien: editor async chen lai chu da xoa truoc
     *  token moi. */
    private fun commonPrefixLength(
        a: String,
        b: String,
    ): Int {
        var i = 0
        while (i < minOf(a.length, b.length) &&
            a[i].equals(b[i], ignoreCase = true)
        ) {
            i++
        }
        return i
    }

    fun isDeletedResurrection(
        deleted: String,
        x: String,
    ): Boolean {
        if (deleted.isEmpty() || x.isEmpty()) return false
        if (x.length > deleted.length + 8) return false
        val forms = listOf(
            deleted,
            literalTelex(deleted),
            stripTone(deleted),
            plainLetters(deleted),
            literalTelex(stripTone(deleted)),
        )
        // Hoan nhieu lop nhan doi ky tu lien tiep trong
        // phan hoi sinh (tra -> trra) va phan hoi sinh
        // la doan giua cua chu da xoa, khong chi tien to:
        // gom ky tu trung lien tiep roi khop doan con
        // trong moi dang cua deleted.
        fun dedup(text: String): String {
            val sb = StringBuilder()
            for (ch in text) {
                if (sb.isEmpty() ||
                    !sb[sb.length - 1].equals(
                        ch, ignoreCase = true,
                    )
                ) {
                    sb.append(ch)
                }
            }
            return sb.toString()
        }
        val xDedup = dedup(x)
        // Dang hoi sinh mot phan cua token da xoa
        // (co tu cook, tombstone ghi tung ky tu xoa
        // thanh coook/coôk): dang tron chu cai cua x
        // la doan con cua dang tron chu cai da xoa.
        // v6.9 vong 7: x co separator cuoi (coo + space
        // tu stage coo cua cook, DELETE_SWALLOW xoa
        // khong het) thi core tron chu cai khong con
        // la doan con nguyen van cua deleted (cook
        // space): bo separator hai dau roi khop core
        // voi tung tu da xoa (core la tien to tu da
        // xoa hoac tu da xoa la tien to core).
        val xCore = x.trim(' ', '\n', '.', ',', '!', '?', ';', ':')
        val plainCore = plainLetters(xCore)
        if (plainCore.length >= 2) {
            val deletedWords = plainLetters(deleted)
                .split(' ', '\n', '.', ',', '!', '?', ';', ':')
                .filter { it.isNotEmpty() }
            if (deletedWords.any { word ->
                    word.startsWith(plainCore, ignoreCase = true) ||
                        plainCore.startsWith(word, ignoreCase = true) ||
                        dedup(word).startsWith(
                            dedup(plainCore), ignoreCase = true,
                        )
                }
            ) {
                return true
            }
        }
        val plainX = plainLetters(x)
        val plainDeleted = plainLetters(deleted)
        if (plainX.length >= 2 &&
            (plainDeleted.contains(
                plainX, ignoreCase = true,
            ) || plainX.startsWith(
                plainDeleted, ignoreCase = true,
            ) || dedup(plainX).startsWith(
                dedup(plainDeleted), ignoreCase = true,
            ) || commonPrefixLength(
                dedup(plainX), dedup(plainDeleted),
            ) >= 2)
        ) {
            // Soup stage editor hoan nhieu lop (coookop/
            // dduwowwowp): tien to tron chu cai gom trung
            // lap khop chu da xoa.
            return true
        }
        return forms.any { form ->
            form.startsWith(x, ignoreCase = true) ||
                x.startsWith(form, ignoreCase = true) ||
                (xDedup.length >= 2 &&
                    dedup(form).contains(
                        xDedup, ignoreCase = true,
                    ))
        }
    }

    private fun guardRestMatches(
        rest: String,
        journalRest: String,
        spansIn: List<GuardSpan>,
        currentComposed: String,
        currentMaxTail: Int,
    ): Boolean {
        val spans = spansIn.sortedBy { it.offset }
        // Khop journalRest theo tung ky tu, tai vi tri span
        // chap nhan word dung hoac dang hoan cua word sau
        // (nhieu word cung bi hoan mot luc van dinh danh
        // duoc). Quay lui don gian theo span ke tiep.
        fun matchFrom(
            ji: Int, ri: Int, si: Int, extraSkips: Int = 1,
        ): Boolean {
            if (ji >= journalRest.length) {
                val remainder = rest.substring(ri)
                if (currentComposed.isEmpty()) {
                    return remainder.isEmpty()
                }
                return remainder.length <= currentMaxTail &&
                    remainder.none {
                        it == ' ' || it == '\n'
                    }
            }
            val span = spans.getOrNull(si)
            if (span != null && span.offset == ji) {
                // Segment word sau pha nhieu lop hoan:
                // doan truoc separator gan word/variant
                // theo khoang cach sua doi cung la dang
                // hoan cua span do.
                var sepAt = -1
                for (k in ri until rest.length) {
                    if (rest[k] == ' ' || rest[k] == '\n' ||
                        rest[k] in ".,!?;:"
                    ) {
                        sepAt = k
                        break
                    }
                }
                if (sepAt > ri) {
                    val seg = rest.substring(ri, sepAt)
                    if (seg.length <= span.word.length + 8 &&
                        (editDistanceAtMost(
                            seg, span.word, 3,
                        ) || span.variants.any {
                            editDistanceAtMost(seg, it, 2)
                        } || plainSubsequence(
                            plainLetters(span.word),
                            plainLetters(seg),
                        )) &&
                        matchFrom(
                            ji + span.word.length, sepAt,
                            si + 1, extraSkips,
                        )
                    ) {
                        return true
                    }
                }
                for (form in span.forms) {
                    if (form.isNotEmpty() &&
                        rest.regionMatches(
                            ri, form, 0, form.length,
                            ignoreCase = true,
                        ) &&
                        matchFrom(
                            ji + span.word.length,
                            ri + form.length, si + 1,
                            extraSkips,
                        )
                    ) {
                        return true
                    }
                }
                // Revert/snapshot tre chen them mot ban
                // sao segment cua span (khong khoong khong
                // khong, cook cocook cook): bo qua mot
                // segment thua dang word/variant + separator
                // ke, phan con lai khop journal thi danh
                // tinh van duy nhat, caller sua toan suffix.
                if (extraSkips > 0 && sepAt > ri) {
                    val seg = rest.substring(ri, sepAt)
                    val segIsSpan =
                        seg.equals(
                            span.word, ignoreCase = true,
                        ) || seg in span.variants ||
                            (seg.length <=
                                span.word.length + 8 &&
                                plainSubsequence(
                                    plainLetters(span.word),
                                    plainLetters(seg),
                                ))
                    if (segIsSpan &&
                        matchFrom(
                            ji, sepAt + 1, si,
                            extraSkips - 1,
                        )
                    ) {
                        return true
                    }
                }
                return false
            }
            if (ri >= rest.length) return false
            if (!rest[ri].equals(
                    journalRest[ji], ignoreCase = true,
                )
            ) {
                return false
            }
            return matchFrom(ji + 1, ri + 1, si, extraSkips)
        }
        if (spans.any {
                it.offset !in 0 until journalRest.length
            }
        ) {
            return false
        }
        return matchFrom(0, 0, 0)
    }

    /**
     * Ke hoach guard cho mot word da chot. [anchor] ngu
     * canh truoc word luc token bat dau (rong = dau van
     * ban, chi tin khi anh chup chua bao hoa), [variants]
     * dang hoan da biet, [journalRest] hau to da chot sau
     * word (separator + token sau, tu nhat ky commit),
     * [laterSpans] word sau trong journalRest, [after] anh
     * chup truoc con tro cua so [window], [currentComposed]
     * token dang go (rong khi khong compose) va
     * [currentMaxTail] tran duoi editor cua token do.
     *
     * Ung vien: lan xuat hien anchor ma segment truoc
     * separator dau tien la word/dang hoan VA phan rest
     * khop journalRest + token hien tai. Khong separator
     * sau segment = token chua dong (dang go do hoac user
     * da xoa separator) thi khong bao gio sua. Dung mot
     * ung vien moi phan quyet; 0 hoac >=2 la UNKNOWN.
     */
    fun guardPlan(
        anchor: String,
        word: String,
        variants: Set<String>,
        journalRest: String,
        laterSpans: List<GuardSpan>,
        currentComposed: String,
        currentMaxTail: Int,
        after: String?,
        window: Int,
        currentVariants: Set<String> = emptySet(),
    ): GuardPlan {
        if (after == null || word.isEmpty()) {
            return GuardPlan(GuardVerdict.UNKNOWN)
        }
        val saturated = window > 0 && after.length >= window
        if (anchor.isEmpty() && saturated) {
            return GuardPlan(GuardVerdict.UNKNOWN)
        }
        val candidates = mutableListOf<GuardPlan>()
        var from = 0
        while (true) {
            val at = if (anchor.isEmpty()) {
                if (from > 0) -1 else 0
            } else {
                after.indexOf(anchor, from, ignoreCase = true)
            }
            if (at < 0) break
            from = at + 1
            val tail = after.substring(at + anchor.length)
            // Snapshot/revert tre cat mat phan journal da
            // chot: tail chi con tien to cua word/variant +
            // journalRest (duoc kho, khong khong, duoc
            // ddươ), ke ca khi token hien tai rong (cat
            // sau khi da space xong) va cat giua journalRest
            // chu khong chi cat sach rest. Xoa chu da chot/
            // nhay con tro da huy guard o caller nen tail
            // ngan hon journal da chot chi co the la editor
            // cat/hoan. Token dang go ap dung tre chi thieu
            // phan sau journalRest, khong vao nhanh nay.
            if (journalRest.isNotEmpty() && tail.isNotEmpty()) {
                val committed = word + journalRest
                if (tail.length < committed.length) {
                    val isPrefix =
                        committed.startsWith(
                            tail, ignoreCase = true,
                        ) || variants.any { form ->
                            (form + journalRest).startsWith(
                                tail, ignoreCase = true,
                            )
                        }
                    val missing =
                        committed.length - tail.length
                    if (isPrefix &&
                        (tail.length >= 2 || missing >= 4)
                    ) {
                        candidates.add(
                            GuardPlan(
                                GuardVerdict.REPAIR,
                                tail, tail,
                                truncated = true,
                                truncatedMissing = missing,
                            ),
                        )
                        continue
                    }
                }
            }
            val sepAt = tail.indexOfFirst {
                it == ' ' || it == '\n' || it in ".,!?;:"
            }
            if (sepAt < 0) {
                // Snapshot cat hau to: tail dung segment
                // (word/dang hoan) ma journalRest da co
                // separator + token sau, token hien tai
                // dang go. Khong separator ma journalRest
                // chi la separator don thi la token chua
                // dong binh thuong, khong phai cat.
                val seg = tail
                val isWord = seg.equals(
                    word, ignoreCase = true,
                )
                val isVariant = variants.any {
                    it.equals(seg, ignoreCase = true)
                }
                if ((isWord || isVariant) &&
                    journalRest.isNotEmpty() &&
                    journalRest[0] in " \n.,!?;:" &&
                    currentComposed.isNotEmpty()
                ) {
                    candidates.add(
                        GuardPlan(
                            GuardVerdict.REPAIR, seg, tail,
                            truncated = true,
                            truncatedMissing = 99,
                        ),
                    )
                } else if (journalRest.isNotEmpty() &&
                    journalRest[0] in " \n.,!?;:" &&
                    (journalRest.length >= 2 ||
                        currentComposed.length >= 2) &&
                    currentComposed.isNotEmpty()
                ) {
                    // Snapshot cat hau to roi phim ke chen
                    // thang token hien tai sau segment
                    // (sẻwelcome): tail = segment variant +
                    // token hien tai, journalRest mat.
                    val forms = (listOf(word) + variants)
                        .sortedByDescending { it.length }
                    for (form in forms) {
                        if (form.isNotEmpty() &&
                            tail.length > form.length &&
                            tail.regionMatches(
                                0, form, 0, form.length,
                                ignoreCase = true,
                            ) &&
                            tail.substring(form.length)
                                .let { rem ->
                                    rem.equals(
                                        currentComposed,
                                        ignoreCase = true,
                                    ) || rem in
                                        currentVariants ||
                                        (rem.length >= 2 &&
                                            currentComposed
                                                .endsWith(
                                                    rem,
                                                    ignoreCase =
                                                        true,
                                                ))
                                }
                        ) {
                            candidates.add(
                                GuardPlan(
                                    GuardVerdict.REPAIR,
                                    tail.substring(
                                        0, form.length,
                                    ),
                                    tail,
                                    truncated = true,
                                    truncatedMissing = 99,
                                ),
                            )
                            break
                        }
                    }
                    if (candidates.isEmpty() &&
                        tail.length <= word.length +
                            currentComposed.length + 6 &&
                        (listOf(word) + variants).any { form ->
                            editDistanceAtMost(
                                tail,
                                form + currentComposed, 2,
                            )
                        }
                    ) {
                        // Separator mat + segment pha nhieu
                        // lop hoan dinh token hien tai
                        // (đddeeuổn): tail gan dang hoan +
                        // token hien tai theo khoang cach
                        // sua doi, dung lai word + journal.
                        candidates.add(
                            GuardPlan(
                                GuardVerdict.REPAIR,
                                tail.dropLast(
                                    currentComposed.length,
                                ),
                                tail,
                                truncated = true,
                                truncatedMissing = 99,
                            ),
                        )
                    }
                }
                continue
            }
            val segment = tail.substring(0, sepAt)
            val honored = segment.equals(
                word, ignoreCase = true,
            )
            val reverted = !honored && (variants.any {
                it.equals(segment, ignoreCase = true)
            } || (segment.length <= word.length + 6 &&
                (editDistanceAtMost(segment, word, 3) ||
                    variants.any {
                        editDistanceAtMost(segment, it, 2)
                    })) ||
                // Hoan nhieu lop chong nhau (duoc ->
                // dduwowc -> dduwowwowc) khong nam trong
                // tap variant/khoang cach sua doi, nhung
                // khung chu goc cua word van la day con
                // cua segment va rest journal khop duy
                // nhat o duoi: segment chi co the la dang
                // pha cua word (go/xoa/nhay con tro deu
                // huy guard o caller), khong phai chu user
                // khac han (mai khong chua khung chao).
                (segment.length <= word.length + 8 &&
                    plainSubsequence(
                        plainLetters(word),
                        plainLetters(segment),
                    )))
            val rest = tail.substring(segment.length)
            if ((honored || reverted) &&
                guardRestMatches(
                    rest, journalRest, laterSpans,
                    currentComposed, currentMaxTail,
                )
            ) {
                // Chi HONORED khi rest khop dung journal +
                // token hien tai. Rest khop nho dang hoan
                // cua word sau (cook cocook) ma bao honored
                // thi word sau hong vinh vien khi guard cua
                // no het han/anchor lech: guard nay sua
                // toan suffix ve journal.
                val restExact = rest.equals(
                    journalRest + currentComposed,
                    ignoreCase = true,
                )
                candidates.add(
                    GuardPlan(
                        if (honored && restExact) {
                            GuardVerdict.HONORED
                        } else {
                            GuardVerdict.REPAIR
                        },
                        segment, tail,
                        correctedTail = if (restExact) {
                            null
                        } else {
                            word + journalRest +
                                currentComposed
                        },
                    ),
                )
                continue
            }
            // Snapshot cat giua journalRest (mus nay...,
            // book000đ): segment dung/dang hoan, rest la
            // hau to cua journalRest + token hien tai,
            // phan giua bi cat. Hoac segment thua chen
            // truoc journalRest (cook cook. server, kiêm
            // cô kiểm cook): rest ket thuc bang dung
            // journalRest + token, phan thua o dau rest.
            // Dinh danh anchor + segment + hau to duy
            // nhat o candidates duoi, dung lai toan suffix.
            if (honored || reverted) {
                val expectedRest = journalRest +
                    currentComposed
                val cutMiddle = rest.length >= 4 &&
                    rest.length < expectedRest.length &&
                    expectedRest.endsWith(
                        rest, ignoreCase = true,
                    )
                val extraPrefix = rest.length >
                    expectedRest.length &&
                    rest.endsWith(
                        expectedRest, ignoreCase = true,
                    ) && rest.length -
                    expectedRest.length <=
                    word.length + currentComposed.length + 8
                if (cutMiddle || extraPrefix) {
                    candidates.add(
                        GuardPlan(
                            GuardVerdict.REPAIR,
                            segment, tail,
                            correctedTail = word +
                                journalRest +
                                currentComposed,
                        ),
                    )
                    continue
                }
            }
            // Segment dinh word sau do mat separator
            // (đddeeuổn,): tien to gan dang hoan cua word,
            // hau to segment la word sau trong journal,
            // rest khop journal sau word do. Dung lai
            // word + journalRest + token hien tai.
            for (span in laterSpans) {
                if (span.offset <= 0 ||
                    journalRest[span.offset - 1] !in
                    " \n.,!?;:"
                ) {
                    continue
                }
                if (!segment.endsWith(
                        span.word, ignoreCase = true,
                    ) || segment.length <= span.word.length
                ) {
                    continue
                }
                val prefix = segment.dropLast(
                    span.word.length,
                )
                val prefixOk =
                    prefix.length <= word.length + 6 &&
                        (editDistanceAtMost(prefix, word, 4) ||
                            variants.any {
                                editDistanceAtMost(
                                    prefix, it, 3,
                                )
                            })
                if (!prefixOk) continue
                val spanEnd = span.offset + span.word.length
                val suffixRest = journalRest.substring(spanEnd)
                val suffixSpans = laterSpans.filter {
                    it.offset > span.offset
                }.map {
                    GuardSpan(
                        it.offset - spanEnd, it.word,
                        it.variants,
                    )
                }
                if (guardRestMatches(
                        rest, suffixRest, suffixSpans,
                        currentComposed, currentMaxTail,
                    )
                ) {
                    candidates.add(
                        GuardPlan(
                            GuardVerdict.REPAIR,
                            segment, tail,
                            correctedTail = word +
                                journalRest +
                                currentComposed,
                        ),
                    )
                    break
                }
            }
        }
        // Nhieu lan xuat hien anchor cung khop (lap tu +
        // ban sao thua): ung vien duoi dai nhat giai thich
        // toan bo hau to editor, ung vien ngan hon chi la
        // hau to cua no va bao honored se de lai ban sao
        // thua vinh vien. Hoa duoi dai nhat thi UNKNOWN.
        if (candidates.isEmpty()) {
            return GuardPlan(GuardVerdict.UNKNOWN)
        }
        val longest = candidates.maxOf { it.tail.length }
        val best = candidates.filter {
            it.tail.length == longest
        }
        return if (best.size == 1) {
            best[0]
        } else {
            GuardPlan(GuardVerdict.UNKNOWN)
        }
    }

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
            // Vong 4: verify doc cua so adaptive rong hon
            // cua so chup hep, ngu canh lap xuat hien nhieu
            // lan trong anh chup sau: phai xet lan xuat hien
            // CUOI (sat duoi am tiet), indexOf lan dau lam
            // duoi sau ngu canh dai oan -> bao mat ngu canh
            // du ngu canh con nguyen o cuoi anh chup.
            val at = afterSnapshot.lastIndexOf(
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
        // Vong 4: so khop theo vung (regionMatches), khong
        // dung chuoi context + stale cho tung ung vien:
        // ung vien trung gian/literal nhieu, context
        // adaptive dai toi 16k, dung chuoi moi ung vien la
        // cap phat nang tren duong probe/echo.
        val tailLength = context.length + stale.length
        val expectedLength = if (window > 0) {
            minOf(window, tailLength)
        } else {
            tailLength
        }
        if (afterSnapshot.length == expectedLength) {
            val exact = if (stale.length >= expectedLength) {
                stale.regionMatches(
                    stale.length - expectedLength,
                    afterSnapshot, 0, expectedLength,
                    ignoreCase = true,
                )
            } else {
                val contextPart =
                    expectedLength - stale.length
                context.regionMatches(
                    context.length - contextPart,
                    afterSnapshot, 0, contextPart,
                    ignoreCase = true,
                ) && stale.regionMatches(
                    0, afterSnapshot, contextPart,
                    stale.length, ignoreCase = true,
                )
            }
            if (exact) return StaleMatch.EXACT
        }
        // Vong 5: EXPANDED la gia thuyet "dau ngu canh bi
        // cat lo them truoc context da chup" — khong gate
        // theo captureSaturated o day nua. Selection trong
        // judgeTransformSnapshot quyet dinh: ngu canh biet
        // tron (anh truoc chua cham tran cua so chup) thi
        // EXACT thang EXPANDED; capture bao hoa thi moi gia
        // thuyet khop (exact/expanded/honored) ngang nhau,
        // nhieu ket qua khac nhau la mo ho that UNKNOWN.
        // Caller khai sai beforeWindow (rong hon cua so chup
        // that, anh sau wide lo them dau ngu canh) van cuu
        // duoc ung vien expanded duy nhat thay vi generic
        // fallback an mat ky tu ngu canh (xcoco).
        val endsWithTail =
            afterSnapshot.length >= tailLength &&
                context.regionMatches(
                    0, afterSnapshot,
                    afterSnapshot.length - tailLength,
                    context.length, ignoreCase = true,
                ) && stale.regionMatches(
                    0, afterSnapshot,
                    afterSnapshot.length - stale.length,
                    stale.length, ignoreCase = true,
                )
        // Bao hoa cua so chup + stale ngan hon previous
        // (wipe): tong sau ngan hon tong truoc, cua so truot
        // lo them ky tu dau ngu canh khong biet, chi doi ket
        // thuc bang context + stale day du.
        if (stale.length < previous.length && endsWithTail) {
            return StaleMatch.EXPANDED
        }
        // Cua so verify phinh hon cua so chup (v6.6: chup 67,
        // verify 70), dau ngu canh lo them o anh chup sau:
        // context dai (>=8, cung nguong contextGone) nam tron
        // o cuoi anh chup sau kem stale la bang chung can
        // lech. Context rong/ngan thi endsWith la khop gia
        // cua duplicate/wipe, khong dung nhanh nay.
        // Context da chup ngan (<8) van expanded duoc khi
        // capture bao hoa that: previous dai chiem cua so
        // hep (token65 previous62 context3), dau ngu canh
        // lo them o wide la ngu canh tiep noi. Mo ho gia
        // thuyet selection xu ly UNKNOWN, khong chan cung.
        if ((context.length >= 8 || captureSaturated) &&
            afterSnapshot.length > tailLength && endsWithTail
        ) {
            return StaleMatch.EXPANDED
        }
        return StaleMatch.NONE
    }

    /** Mot stage composing da gui editor ke tu pending som
     *  nhat (v6.8 vong 4): [raw] buffer tho, [composed] dang
     *  hien thi cua stage do. Service ghi lai moi phim trong
     *  khi pending chua kiem chung; judgeEcho dung lam ung
     *  vien ket trung gian chinh xac thay vi chi suy tu
     *  previous/pending/current. */
    data class EchoStage(val raw: String, val composed: String)

    // Bang dau tieng Viet: chu co dau mu/moc/trang + 5 dau
    // thanh (s f r x j). Dung suy dang trung gian/literal
    // cua am tiet: pheej -> phe/phee/phe/phệ, cook -> co/coo/cô.
    private val toneGroups: List<Pair<Char, String>> = listOf(
        'a' to "áàảãạ", 'ă' to "ắằẳẵặ", 'â' to "ấầẩẫậ",
        'e' to "éèẻẽẹ", 'ê' to "ếềểễệ", 'i' to "íìỉĩị",
        'o' to "óòỏõọ", 'ô' to "ốồổỗộ", 'ơ' to "ớờởỡợ",
        'u' to "úùủũụ", 'ư' to "ứừửữự", 'y' to "ýỳỷỹỵ",
    )
    private val toneKeys = "sfrxj"
    private val stripToneMap: Map<Char, Char> = buildMap {
        for ((base, toned) in toneGroups) {
            for (ch in toned) {
                put(ch, base)
                put(ch.uppercaseChar(), base.uppercaseChar())
            }
        }
    }
    private val plainMap: Map<Char, Char> = buildMap {
        putAll(stripToneMap)
        for ((from, to) in listOf(
            'ă' to 'a', 'â' to 'a', 'ê' to 'e', 'ô' to 'o',
            'ơ' to 'o', 'ư' to 'u', 'đ' to 'd',
        )) {
            put(from, to)
            put(from.uppercaseChar(), to.uppercaseChar())
        }
        // Chu vua co dau mu vua co dau thanh: plain thang
        // ve chu goc (ấ -> a, ệ -> e, ộ -> o, ứ -> u).
        for ((base, toned) in toneGroups) {
            val plainBase = when (base) {
                'ă', 'â' -> 'a'
                'ê' -> 'e'
                'ô', 'ơ' -> 'o'
                'ư' -> 'u'
                else -> base
            }
            for (ch in toned) {
                put(ch, plainBase)
                put(
                    ch.uppercaseChar(),
                    plainBase.uppercaseChar(),
                )
            }
        }
    }
    private val literalBaseMap: Map<Char, String> = mapOf(
        'â' to "aa", 'ă' to "aw", 'ê' to "ee", 'ô' to "oo",
        'ơ' to "ow", 'ư' to "uw", 'đ' to "dd",
        'Â' to "AA", 'Ă' to "AW", 'Ê' to "EE", 'Ô' to "OO",
        'Ơ' to "OW", 'Ư' to "UW", 'Đ' to "DD",
    )

    private fun mapChars(
        text: String,
        map: Map<Char, Char>,
    ): String = buildString(text.length) {
        for (ch in text) append(map[ch] ?: ch)
    }

    // Dang stage cua mot tien to tu: tien to nguyen van,
    // literal/strip/plain, va tien to voi nguyen am cuoi
    // mang dau thanh/mu/moc (se -> sẻ/sé/sê, co -> cô/cố,
    // dd -> đ). Editor revert ve stage giua chung cua tu
    // dang go luc gui (serv -> sẻ) sinh dang nay, khong
    // phai hau to cua model da gui.
    private fun stageFormsOfPrefix(prefix: String): Set<String> {
        if (prefix.isEmpty()) return emptySet()
        val out = mutableSetOf(
            prefix, literalTelex(prefix), stripTone(prefix),
            plainLetters(prefix),
        )
        val last = prefix.last()
        val base = stripToneMap[last] ?: last
        val head = prefix.dropLast(1)
        for ((groupBase, toned) in toneGroups) {
            if (groupBase == base.lowercaseChar() ||
                plainMap[groupBase] == base.lowercaseChar()
            ) {
                out.add(head + groupBase)
                for (ch in toned) out.add(head + ch)
            }
        }
        if (prefix.endsWith("dd", ignoreCase = true)) {
            out.add(prefix.dropLast(2) + "đ")
        }
        if (last.lowercaseChar() == 'd' &&
            prefix.length >= 2 &&
            prefix[prefix.length - 2].lowercaseChar() == 'd'
        ) {
            out.add(head.dropLast(1) + "đ")
        }
        return out.filter { it.isNotEmpty() }.toSet()
    }

    /** v6.9 vong 7: candidate co phai dang hoan/cat cua
     *  model khong (literal dd thay đ, snapshot cat tien
     *  to, stage giua chung, tron chu cai cung goc).
     *  Dung chup edit guard khi editor da hoan token
     *  dang mo truoc luc cham con tro: mo hinh intent
     *  van dung, anh chup editor chi la dang hoan. */
    fun isRevertFormOf(candidate: String, model: String): Boolean {
        if (candidate.isEmpty() || model.isEmpty()) return false
        if (candidate.equals(model, ignoreCase = true)) return true
        if (candidate.length >= 2 &&
            model.startsWith(candidate, ignoreCase = true)
        ) {
            return true
        }
        if (candidate.startsWith(model, ignoreCase = true)) {
            return true
        }
        if (plainLetters(candidate).equals(
                plainLetters(model), ignoreCase = true,
            ) ||
            literalTelex(model).equals(
                candidate, ignoreCase = true,
            ) ||
            stripTone(model).equals(
                candidate, ignoreCase = true,
            )
        ) {
            return true
        }
        // Cat giua model roi hoan tu cuoi (anh dd / anh đ
        // cat, chao anh d): tien to chung tron chu cai
        // dai it nhat 2 va phan con lai ngan.
        val plainCand = plainLetters(candidate)
        val plainModel = plainLetters(model)
        val common = commonPrefixLength(plainCand, plainModel)
        return common >= 2 &&
            common >= minOf(plainCand.length, plainModel.length) - 2
    }

    /** v6.9 vong 7: editor co phai dang garble cua model
     *  journal khong (revert/snapshot ghi de mot doan,
     *  cook shop -> cookcookop): tron chu cai bo
     *  separator, day con chung dai nhat chiem phan lon
     *  model va do dai khong lech qua xa. Chi xet hau to
     *  160 ky tu de khong ton tren duong phim. */
    fun isModelGarble(editor: String, model: String): Boolean {
        if (editor.isEmpty() || model.isEmpty()) return false
        fun core(text: String): String =
            plainLetters(text.takeLast(160)).lowercase()
                .filter { it.isLetterOrDigit() }
        val a = core(editor)
        val b = core(model)
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        if (kotlin.math.abs(a.length - b.length) >
            maxOf(16, b.length / 2)
        ) {
            return false
        }
        // LCS hai day ngan (<=160) bang DP mot hang.
        var prev = IntArray(b.length + 1)
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                cur[j] = if (a[i - 1] == b[j - 1]) {
                    prev[j - 1] + 1
                } else {
                    maxOf(prev[j], cur[j - 1])
                }
            }
            val tmp = prev; prev = cur; cur = tmp
            cur.fill(0)
        }
        val lcs = prev[b.length]
        return lcs >= 3 && lcs * 5 >= b.length * 3 &&
            lcs * 5 >= a.length * 3
    }

    /** v6.9 vong 5: dang hoi sinh cua van ban vua gui/xoa
     *  o khi lenh editor hen truoc luc gui (revert/snapshot/
     *  ap dung tre) ban sau o trong: moi hau to bat dau tai
     *  bien tu cua model da gui, moi tu thay bang dang hoan
     *  da biet (literal/strip/plain) hoac giu nguyen, kem
     *  dang cat separator cuoi. Chi dung de nhan dien phan
     *  thua truoc journal token moi, khong tu sua. */
    fun sentResurrectVariants(model: String): Set<String> {
        if (model.isBlank()) return emptySet()
        val out = mutableSetOf<String>()
        val starts = mutableListOf(0)
        for (i in model.indices) {
            if (model[i] in " \n.,!?;:") starts.add(i + 1)
        }
        for (start in starts) {
            if (start >= model.length) continue
            val suffix = model.substring(start)
            if (suffix.isBlank()) continue
            // Tach tu giu separator de thay dang hoan tung tu.
            val parts = mutableListOf<String>()
            var cur = StringBuilder()
            for (ch in suffix) {
                if (ch in " \n.,!?;:") {
                    if (cur.isNotEmpty()) {
                        parts.add(cur.toString())
                        cur = StringBuilder()
                    }
                    parts.add(ch.toString())
                } else {
                    cur.append(ch)
                }
            }
            if (cur.isNotEmpty()) parts.add(cur.toString())
            var combos = listOf("")
            for (part in parts) {
                val options = if (part.length == 1 &&
                    part[0] in " \n.,!?;:"
                ) {
                    listOf(part)
                } else {
                    (setOf(part) + revertVariants(
                        part, "", emptyList(),
                    )).filter { it.isNotEmpty() }
                }
                val next = mutableListOf<String>()
                for (base in combos) {
                    for (opt in options) {
                        next.add(base + opt)
                        if (next.size >= 512) break
                    }
                    if (next.size >= 512) break
                }
                combos = next
            }
            for (combo in combos) {
                out.add(combo)
                val trimmed = combo.trimEnd(' ', '\n')
                if (trimmed.isNotEmpty()) out.add(trimmed)
            }
            out.add(suffix)
            out.add(literalTelex(suffix))
            out.add(stripTone(suffix))
            out.add(plainLetters(suffix))
        }
        // v6.9 vong 7: snapshot hen truoc gui cat van ban
        // tai stage giua chung roi ban sau o trong: dang
        // hoi sinh la tien to cua model (ticket nay gap
        // cat thanh ticket nay ga), hoac tien to toi mot
        // tu roi tu do o dang stage (server -> sẻ, phan
        // sau bi cat sach). Them moi tien to nguyen van
        // va dang stage cua tu tai diem cat.
        for (end in 2..model.length) {
            val prefix = model.substring(0, end)
            out.add(prefix)
            out.add(prefix.trimEnd(' ', '\n'))
        }
        var wordStart = 0
        for (i in model.indices) {
            if (model[i] in " \n.,!?;:") {
                wordStart = i + 1
                continue
            }
            val head = model.substring(0, wordStart)
            val wordPrefix = model.substring(wordStart, i + 1)
            for (form in stageFormsOfPrefix(wordPrefix)) {
                out.add(head + form)
            }
        }
        return out.filter { it.length >= 2 }.toSet()
    }

    /**
     * Hai van ban chi khac dau/khoang trang thua:
     * "chào  anh" ~ "chào anh". Dung chung minh editor
     * da ghi de mat phan chen (con prefix+tail, dau
     * cach cua phan chen con lai thanh khoang trang
     * doi) ke ca khi probe lag khong ve 0 (editor hoan
     * tu truoc dong bo).
     */
    fun isPlainEquivalent(a: String, b: String): Boolean {
        fun norm(t: String): String =
            plainLetters(t).lowercase()
                .replace(Regex("\\s+"), " ").trim()
        val na = norm(a)
        return na.length >= 2 && na == norm(b)
    }

    /** Bo dau thanh, giu dau mu/moc/trang: phệ -> phê. */
    private fun stripTone(text: String): String =
        mapChars(text, stripToneMap)

    /** Bo moi dau ve chu goc: phệ -> phe, cô -> co, đ -> d. */
    private fun plainLetters(text: String): String =
        mapChars(text, plainMap)

    /** Dang literal Telex: phệ -> pheej, cô -> coo, đ -> dd. */
    private fun literalTelex(text: String): String =
        buildString(text.length + 4) {
            for (ch in text) {
                val base = stripToneMap[ch]
                if (base == null) {
                    append(literalBaseMap[ch] ?: ch.toString())
                } else {
                    append(literalBaseMap[base] ?: base.toString())
                    val group = toneGroups.firstOrNull {
                        it.first == base.lowercaseChar()
                    }?.second
                    val at = group?.indexOf(ch.lowercaseChar())
                        ?: -1
                    if (at >= 0) append(toneKeys[at])
                }
            }
        }

    /** Co dang literal ve dang compose: coo -> cô,
     *  phee -> phê, pheej -> phệ, dd -> đ, as -> á, w mot
     *  minh -> ư (stage dau week, vong 5 F4: editor ket o
     *  ư khi current wee, thieu ung vien nay generic
     *  fallback an mat ngu canh meo lap). Chi dung sinh
     *  ung vien stage trung gian, khong thay TelexEngine
     *  (khong xu ly huy dau/ngu canh am tiet).
     *
     *  Vong 5 perf: mot luot quet trai->phai thay ban cu
     *  repeat(2) x ~67 replace toan chuoi (judgeEcho token
     *  raw48 + lich su stage ~283-370ms JVM, tren duong
     *  probe/echo moi phim). Cap mu/moc/trang + phim dau
     *  thanh ngay sau, nguyen am + phim dau + nguyen am
     *  goc keo dai (daja -> dậ), chu co dau + nguyen am
     *  goc (ạ + a -> ậ) xu ly tai cho bang lookahead. */
    private fun contractTelex(text: String): String {
        if (text == "w") return "ư"
        if (text == "W") return "Ư"
        fun toneGroupOf(ch: Char) = toneGroups.firstOrNull {
            it.first == ch.lowercaseChar()
        }
        fun circumflexOf(base: Char): Char? = when (base) {
            'a' -> 'â'
            'e' -> 'ê'
            'o' -> 'ô'
            else -> null
        }
        fun withCase(ch: Char, upper: Boolean): Char =
            if (upper) ch.uppercaseChar() else ch
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            val next = text.getOrNull(i + 1)
            val next2 = text.getOrNull(i + 2)
            val lower = ch.lowercaseChar()
            // Cap Telex: aa/ee/oo/dd/aw/ow/uw.
            val pair: Char? = if (next == null) {
                null
            } else {
                when ("$lower${next.lowercaseChar()}") {
                    "aa" -> 'â'
                    "ee" -> 'ê'
                    "oo" -> 'ô'
                    "dd" -> 'đ'
                    "aw" -> 'ă'
                    "ow" -> 'ơ'
                    "uw" -> 'ư'
                    else -> null
                }
            }
            if (pair != null) {
                val group = toneGroupOf(pair)
                val toneAt = if (next2 == null ||
                    !next2.isLowerCase()
                ) {
                    -1
                } else {
                    toneKeys.indexOf(next2.lowercaseChar())
                }
                if (group != null && toneAt >= 0) {
                    out.append(
                        withCase(
                            group.second[toneAt],
                            ch.isUpperCase(),
                        ),
                    )
                    i += 3
                } else {
                    out.append(withCase(pair, ch.isUpperCase()))
                    i += 2
                }
                continue
            }
            // Nguyen am + phim dau thanh, keo dai nguyen am
            // goc ngay sau thanh dau mu co dau (daja -> dậ).
            val group = toneGroupOf(ch)
            val toneAt = if (next == null ||
                !next.isLowerCase()
            ) {
                -1
            } else {
                toneKeys.indexOf(next.lowercaseChar())
            }
            if (group != null && toneAt >= 0) {
                val circumflex = circumflexOf(lower)
                if (circumflex != null && next2 != null &&
                    next2.lowercaseChar() == lower
                ) {
                    val toned = toneGroupOf(circumflex)!!
                        .second[toneAt]
                    out.append(
                        withCase(toned, ch.isUpperCase()),
                    )
                    i += 3
                } else {
                    out.append(
                        withCase(
                            group.second[toneAt],
                            ch.isUpperCase(),
                        ),
                    )
                    i += 2
                }
                continue
            }
            // Chu co dau thanh + nguyen am goc: ạ + a -> ậ.
            val plainBase = plainMap[ch]
            val stripBase = stripToneMap[ch]
            if (plainBase != null && stripBase != null &&
                next != null &&
                next.lowercaseChar() ==
                plainBase.lowercaseChar()
            ) {
                val circumflex = circumflexOf(
                    plainBase.lowercaseChar(),
                )
                val tonedGroup = toneGroupOf(stripBase)
                val at = tonedGroup?.second?.indexOf(
                    ch.lowercaseChar(),
                ) ?: -1
                if (circumflex != null && at >= 0) {
                    val toned = toneGroupOf(circumflex)!!
                        .second[at]
                    out.append(
                        withCase(toned, ch.isUpperCase()),
                    )
                    i += 2
                    continue
                }
            }
            out.append(ch)
            i++
        }
        return out.toString()
    }

    private fun formVariants(text: String): Set<String> {
        val contracted = contractTelex(text)
        return setOf(
            text,
            stripTone(text),
            plainLetters(text),
            literalTelex(text),
            literalTelex(stripTone(text)),
            contracted,
            plainLetters(contracted),
        ).filter { it.isNotEmpty() }.toSet()
    }

    /** Tran do dai stale theo hanh vi editor (v6.8 vong 6):
     *  chen sau chu cu + nhan doi (previous + 2*composed),
     *  lap ba mot dang stage/raw (cococo, cookcookcook,
     *  drdrdr, shshsh), duplicate dang literal tho
     *  (pheejpheej dai hon previous + 2*composed), ghep
     *  stage + pending + current. Tran cu previous +
     *  2*composed loai duplicate raw/triple current truoc
     *  khi xet khop, generic/ung vien dung bi UNKNOWN hoac
     *  ung vien EXPANDED 1 ky tu thang oan. */
    private fun maxStaleLength(
        previous: String,
        pending: String,
        composed: String,
        history: List<EchoStage> = emptyList(),
    ): Int {
        // Dang raw co the dai hon literal compose vi
        // collapse chu doi (dessign -> design, musse ->
        // muse): lich su stage cho do dai raw that, khong
        // lich su thi composed + 1 cho mot collapse.
        val historyFormLength = history.maxOfOrNull {
            maxOf(it.raw.length, it.composed.length)
        } ?: 0
        val formLength = maxOf(
            previous.length, pending.length, composed.length,
            literalTelex(previous).length,
            literalTelex(pending).length,
            literalTelex(composed).length,
            historyFormLength,
            if (composed.isEmpty()) 0 else composed.length + 1,
            if (pending.isEmpty()) 0 else pending.length + 1,
        )
        return maxOf(
            previous.length + composed.length * 2,
            formLength * 3,
            previous.length + pending.length +
                composed.length,
        )
    }

    /**
     * Ung vien stale suy tu hanh vi editor ket/nhan doi
     * (v6.8 vong 4, goc FAIL vong 4): editor ket o stage
     * trung gian giua pending va current (pend c, cur cook,
     * duoi co/cô), ket roi phim sau append literal (cok/côk),
     * duplicate lech (current + pending coc, pending +
     * current, stage + current), chen dau (ccook, wwe).
     * Ban cu chi co previous/pending/current nguyen dang
     * nen cac duoi nay UNKNOWN hoac fallback doan stale
     * ngan/HONORED sai o ngu canh bao hoa lap.
     *
     * Sinh ung vien tu moi tien to cua previous/pending/
     * current + stage lich su (Service truyen), moi dang
     * bien the bo dau/literal/co Telex, ghep voi hau to cua
     * current/dang literal + phim tho sau stage. Ung vien
     * chi la gia thuyet: chi thang khi khop chinh xac/can
     * lech cua so voi anh chup sau, nhieu ung vien cung
     * khop cho ket qua khac nhau thi UNKNOWN nhu cu.
     * [feasibleLengths] loc do dai co the khop anh chup de
     * token dai (65) khong sinh to hop vo han.
     *
     * Vong 5 F1: duplicate ket thuc bang previous thieu
     * ung vien (drama duoi drdr, cook coco/côco, shop
     * shsh, pheej phph, keue keke, dessign dede/
     * desigdesig, musse mumu) UNKNOWN ca cua so wide
     * khong mo ho. Goc: hau to ghep chi co hau to cua
     * current/pending, khong co previous nguyen dang va
     * khong co base + base. Them previous/pending (ca
     * bien the) vao hau to va base + base.
     * Vong 5 perf: [afterSnapshot] loc ung vien theo duoi
     * anh chup sau (stale nam o cuoi anh chup, hoac anh
     * chup la hau to cua stale dai hon cua so) truoc khi
     * ghep to hop base x suffix token dai.
     */
    private fun inferredStaleCandidates(
        previous: String,
        pending: String,
        current: String,
        history: List<EchoStage>,
        maxStale: Int,
        feasibleLengths: Set<Int>?,
        afterSnapshot: String? = null,
        provenLong: MutableSet<String>? = null,
    ): List<String> {
        if (current.isEmpty() || maxStale <= 0) return emptyList()
        val bases = mutableSetOf<String>()
        val variantCache = mutableMapOf<String, Set<String>>()
        fun variantsCached(text: String): Set<String> =
            variantCache.getOrPut(text) { formVariants(text) }
        fun addBases(seed: String, prefixes: Boolean) {
            for (variant in variantsCached(seed)) {
                if (!prefixes) {
                    bases += variant
                    if (variant.isNotEmpty()) {
                        bases += variant + variant.last()
                    }
                    continue
                }
                for (end in 1..variant.length) {
                    val prefix = variant.take(end)
                    bases += variantsCached(prefix)
                    bases += prefix + prefix.last()
                }
            }
        }
        for (seed in listOf(previous, pending, current)) {
            if (seed.isNotEmpty()) addBases(seed, prefixes = true)
            // Dang literal nhan doi mot ky tu giua tu bi
            // compose collapse: design -> dessign/dessig,
            // muse -> musse. Chi tu ngan, token dai da co
            // lich su stage that.
            if (seed.length in 2..16) {
                for (i in seed.indices) {
                    addBases(
                        seed.take(i + 1) + seed[i] +
                            seed.drop(i + 1),
                        prefixes = true,
                    )
                }
            }
        }
        // Stage lich su: tien to cua stage la stage truoc do
        // nen lich su dai chi can dang nguyen stage; lich su
        // thua (chi vai stage) thi lay ca tien to.
        val historyPrefixes = history.size <= 20
        for (stage in history) {
            if (stage.composed.isNotEmpty()) {
                addBases(stage.composed, historyPrefixes)
            }
            if (stage.raw.isNotEmpty()) {
                addBases(stage.raw, historyPrefixes)
            }
        }
        val suffixes = mutableSetOf("")
        for (seed in listOf(
            current, plainLetters(current),
            literalTelex(current), stripTone(current),
            pending, literalTelex(pending),
            // Vong 5 F1: base + previous / pending +
            // previous / previous + previous (drdr, coco,
            // côco, shsh, phph, keke, dede, mumu).
            previous, literalTelex(previous),
            stripTone(previous), plainLetters(previous),
            stripTone(pending), plainLetters(pending),
        )) {
            for (start in 0..seed.length) {
                suffixes += seed.drop(start)
            }
        }
        // Bien the nguyen dang cua previous/pending lam
        // hau to duplicate (cô + co, phệ + ph...).
        if (previous.isNotEmpty()) {
            suffixes += variantsCached(previous)
        }
        if (pending.isNotEmpty()) {
            suffixes += variantsCached(pending)
        }
        // Phim tho go sau mot stage append literal vao duoi
        // ket: stage co (raw coo, revert) + k = cok,
        // stage cô (raw coo) + k = côk.
        if (history.size <= 20) {
            for (stage in history) {
                if (stage.raw.isEmpty()) continue
                for (later in history) {
                    if (later.raw.length > stage.raw.length &&
                        later.raw.startsWith(stage.raw)
                    ) {
                        suffixes += later.raw.drop(
                            stage.raw.length,
                        )
                    }
                }
            }
        } else {
            // Lich su dai token48+: diff stage->stage sau
            // la tien to cua diff stage->stage cuoi khi
            // raw append-only; chi lay diff toi stage cuoi
            // + moi tien to cua diff do, tranh O(n^2)
            // substring tren duong echo (vong 5 perf).
            val lastRaw = history.lastOrNull()?.raw ?: ""
            for (stage in history) {
                if (stage.raw.isNotEmpty() &&
                    lastRaw.length > stage.raw.length &&
                    lastRaw.startsWith(stage.raw)
                ) {
                    val diff = lastRaw.drop(stage.raw.length)
                    for (end in 1..diff.length) {
                        suffixes += diff.take(end)
                    }
                }
            }
        }
        for (ch in (current + literalTelex(current) +
            pending + previous).toSet()) {
            suffixes += ch.toString()
        }
        // Vong 6: moi dang stage (tien to/bien the/literal
        // cua previous/pending/current/lich su, chinh la
        // bases) cung la hau to ghep duoc: stage + stage /
        // stage + pending (co + cô khi pending c, dra +
        // dram khi pending dr, pheej + pheej duplicate
        // raw). Ban cu hau to chi co hau to cua seed +
        // previous/pending nguyen dang nen cocô/dradram
        // UNKNOWN ca cua so wide khong mo ho. Loc duoi anh
        // chup ngay duoi loai hau to lech truoc vong ghep.
        suffixes += bases
        // Loc hau to theo duoi anh chup sau: hau to cua
        // stale phai la hau to anh chup, hoac anh chup la
        // hau to cua hau to (stale dai hon cua so chup).
        // Token dai hau to a^k lap van qua loc nay, nhung
        // hau to lech duoi bi loai truoc vong base x suffix.
        val tailSuffixes = if (afterSnapshot == null) {
            suffixes
        } else {
            suffixes.filter { suffix ->
                suffix.isEmpty() ||
                    afterSnapshot.endsWith(
                        suffix, ignoreCase = true,
                    ) || suffix.endsWith(
                        afterSnapshot, ignoreCase = true,
                    )
            }.toSet()
        }
        val result = mutableSetOf<String>()
        fun add(candidate: String) {
            if (candidate.isNotEmpty() &&
                candidate.length <= maxStale &&
                !candidate.equals(current, ignoreCase = true) &&
                (feasibleLengths == null ||
                    candidate.length in feasibleLengths) &&
                (afterSnapshot == null ||
                    afterSnapshot.endsWith(
                        candidate, ignoreCase = true,
                    ) || candidate.endsWith(
                        afterSnapshot, ignoreCase = true,
                    ))
            ) {
                result += candidate
            }
        }
        fun lengthFeasible(length: Int): Boolean =
            length in 1..maxStale &&
                (feasibleLengths == null ||
                    length in feasibleLengths)
        // Hau to dung mot minh: editor wipe am tiet roi
        // phim sau append literal (cook -> k/ook), khong
        // con base stage nao truoc hau to.
        // Ghep hai phan co khop duoi anh chup sau khong,
        // so vung khong dung chuoi ghep (vong 5 perf:
        // base x suffix token dai concat + endsWith tung
        // to hop la phan lon chi phi con lai).
        fun partsMatchAfter(first: String, second: String):
            Boolean {
            if (afterSnapshot == null) return true
            val total = first.length + second.length
            return if (total <= afterSnapshot.length) {
                val start = afterSnapshot.length - total
                first.regionMatches(
                    0, afterSnapshot, start, first.length,
                    ignoreCase = true,
                ) && second.regionMatches(
                    0, afterSnapshot,
                    start + first.length, second.length,
                    ignoreCase = true,
                )
            } else {
                // Stale dai hon anh chup: anh chup phai la
                // hau to cua first + second.
                val secondPart = minOf(
                    second.length, afterSnapshot.length,
                )
                val firstPart =
                    afterSnapshot.length - secondPart
                (firstPart == 0 || first.regionMatches(
                    first.length - firstPart,
                    afterSnapshot, 0, firstPart,
                    ignoreCase = true,
                )) && second.regionMatches(
                    second.length - secondPart,
                    afterSnapshot, firstPart, secondPart,
                    ignoreCase = true,
                )
            }
        }
        // Vong 6: base lap ba khop duoi anh chup khong,
        // so vung tung doan khong dung chuoi base*3 cho
        // tung base (perf token dai nhu partsMatchAfter).
        fun tripleMatchesAfter(base: String): Boolean {
            if (afterSnapshot == null) return true
            val total = base.length * 3
            if (total <= afterSnapshot.length) {
                val start = afterSnapshot.length - total
                return base.regionMatches(
                    0, afterSnapshot, start, base.length,
                    ignoreCase = true,
                ) && base.regionMatches(
                    0, afterSnapshot,
                    start + base.length, base.length,
                    ignoreCase = true,
                ) && base.regionMatches(
                    0, afterSnapshot,
                    start + base.length * 2, base.length,
                    ignoreCase = true,
                )
            }
            // Stale dai hon anh chup: anh chup la hau to
            // cua base lap ba, doi chieu theo modulo do
            // dai base khong dung chuoi ghep.
            val offset = total - afterSnapshot.length
            for (i in afterSnapshot.indices) {
                if (!base[(offset + i) % base.length]
                        .equals(
                            afterSnapshot[i],
                            ignoreCase = true,
                        )
                ) {
                    return false
                }
            }
            return true
        }
        for (suffix in tailSuffixes) add(suffix)
        for (base in bases) {
            add(base)
            if (lengthFeasible(base.length + current.length)) {
                if (partsMatchAfter(base, current)) {
                    add(base + current)
                }
                if (partsMatchAfter(current, base)) {
                    add(current + base)
                }
            }
            // Vong 5 F1: duplicate mot stage trung gian
            // (desigdesig khi previous de, drdr/coco khi
            // base la stage som). Chi ghep khi do dai kha
            // thi va duoi anh chup khop base o cuoi.
            if (lengthFeasible(base.length * 2) &&
                partsMatchAfter(base, base)
            ) {
                add(base + base)
            }
            // Vong 6: lap ba mot stage (cococo, drdrdr,
            // shshsh, cookcookcook khi base la current).
            // Thieu ung vien nay wide phan biet duoc van
            // UNKNOWN, ctx rong ung vien EXPANDED 1 ky tu
            // (o/k/r) thang generic exact doan sai.
            if (lengthFeasible(base.length * 3) &&
                tripleMatchesAfter(base)
            ) {
                add(base + base + base)
            }
            for (suffix in tailSuffixes) {
                if (lengthFeasible(
                        base.length + suffix.length,
                    ) && partsMatchAfter(base, suffix)
                ) {
                    add(base + suffix)
                }
            }
        }
        // Vong 7 F2/F3: candidate lap mot dang stage moi
        // so lan (cook x4, co x4 cocococo, dr x4) va ghep
        // >=3 doan stage hon hop (cook+co+cook,
        // drama+dr+drama, phệ+ph+phệ) trich truc tiep tu
        // duoi anh chup sau thay vi to hop base x base x
        // base (no perf token dai). Tran stale 3*dang
        // (maxStale) chan quadruple/ghep dai truoc khi xet
        // khop nen candidate trich duoc ghi vao
        // [provenLong] de judge mien tran: cau truc lap/
        // ghep doan stage + can lech context o judge la
        // bang chung, khong phai generic doan duoi. Chi
        // trich hau to cua anh chup sau (candidate dai hon
        // anh chup hep la mo ho so lan lap, UNKNOWN nhu
        // cu); candidate lap toi da do dai anh chup, ghep
        // doan toi da 2*maxStale (guard perf + khong xoa
        // duoi cau dai chi vi phan doan duoc thanh stage).
        if (afterSnapshot != null &&
            afterSnapshot.isNotEmpty()
        ) {
            val after = afterSnapshot
            val n = after.length
            val basesLower = bases.mapTo(mutableSetOf()) {
                it.lowercase()
            }
            val baseLengths = basesLower.mapTo(
                sortedSetOf(),
            ) { it.length }
            fun addProven(candidate: String) {
                if (candidate.isEmpty() ||
                    candidate.equals(
                        current, ignoreCase = true,
                    )
                ) {
                    return
                }
                result += candidate
                if (candidate.length > maxStale) {
                    provenLong?.add(candidate)
                }
            }
            // Lap moi so lan: voi moi do dai doan la dang
            // stage, hau to tuan hoan dai nhat theo chu ky
            // do cho moi k ma k*doan nam tron hau to tuan
            // hoan, doan cuoi phai la dang stage that.
            // Quet nguoc toi diem lech dau tien: O(n) moi
            // do dai doan, khong so tung k tung doan.
            for (chunkLength in baseLengths) {
                if (chunkLength * 2 > n) continue
                val chunk = after.substring(
                    n - chunkLength,
                ).lowercase()
                if (chunk !in basesLower) continue
                var mismatch = chunkLength - 1
                var i = n - 1
                while (i >= chunkLength) {
                    if (!after[i].equals(
                            after[i - chunkLength],
                            ignoreCase = true,
                        )
                    ) {
                        mismatch = i
                        break
                    }
                    i--
                }
                val maxRepeat = if (i < chunkLength) {
                    n
                } else {
                    n - mismatch + chunkLength - 1
                }
                var length = chunkLength * 2
                while (length <= maxRepeat) {
                    if (feasibleLengths == null ||
                        length in feasibleLengths ||
                        length > maxStale
                    ) {
                        addProven(after.takeLast(length))
                    }
                    length += chunkLength
                }
            }
            // Ghep >=3 doan stage: DP tu cuoi anh chup,
            // dp[pos] = so doan stage toi da phan doan
            // duoc after[pos..n], doan phai la dang stage
            // (bases). Rolling hash O(1) moi doan thu,
            // substring verify chi khi hash trung dang
            // stage; pos gioi han trong 2*maxStale ky tu
            // cuoi (guard perf token65/anh rong 500+).
            val lowerAfter = after.lowercase()
            val hashBase = 131L
            val prefixHash = LongArray(n + 1)
            val powers = LongArray(n + 1)
            powers[0] = 1L
            for (idx in 0 until n) {
                prefixHash[idx + 1] = prefixHash[idx] *
                    hashBase + (lowerAfter[idx].code + 1)
                powers[idx + 1] = powers[idx] * hashBase
            }
            fun segmentHash(pos: Int, length: Int): Long =
                prefixHash[pos + length] -
                    prefixHash[pos] * powers[length]
            val baseHashes = basesLower.mapTo(
                mutableSetOf(),
            ) { base ->
                var hash = 0L
                for (ch in base) {
                    hash = hash * hashBase + (ch.code + 1)
                }
                hash
            }
            val segmentCap = maxOf(maxStale * 2, 1)
            val firstPos = maxOf(0, n - segmentCap)
            val dp = IntArray(n + 1) { -1 }
            dp[n] = 0
            for (pos in n - 1 downTo firstPos) {
                var best = -1
                for (length in baseLengths) {
                    val end = pos + length
                    if (end > n) break
                    if (dp[end] < 0) continue
                    if (segmentHash(pos, length) !in
                        baseHashes
                    ) {
                        continue
                    }
                    if (lowerAfter.substring(pos, end) !in
                        basesLower
                    ) {
                        continue
                    }
                    if (dp[end] + 1 > best) {
                        best = dp[end] + 1
                    }
                }
                dp[pos] = best
            }
            for (pos in firstPos until n) {
                if (dp[pos] < 3) continue
                val length = n - pos
                if (feasibleLengths != null &&
                    length !in feasibleLengths &&
                    length <= maxStale
                ) {
                    continue
                }
                addProven(after.substring(pos))
            }
        }
        return result.toList()
    }

    /** Stale giu nguyen case that trong editor (autocap
     *  Cc): ung vien khop khong phan biet hoa/thuong, tra
     *  stale chu thuong cc lam Service endsWith(stale)
     *  khong xoa duoc, commit chong thanh Ccc. Lay case tu
     *  duoi anh chup sau; stale dai hon anh chup (cua so
     *  cat dau stale) thi giu phan dau ung vien. */
    private fun staleWithEditorCase(
        stale: String,
        afterSnapshot: String,
    ): String = when {
        stale.isEmpty() -> stale
        stale.length <= afterSnapshot.length ->
            afterSnapshot.takeLast(stale.length)
        else -> stale.dropLast(afterSnapshot.length) +
            afterSnapshot
    }

    fun judgeTransformSnapshot(
        beforeSnapshot: String?,
        previous: String,
        composed: String,
        afterSnapshot: String?,
        window: Int,
        beforeWindow: Int = window,
        synchronous: Boolean = false,
        stageHistory: List<EchoStage> = emptyList(),
    ): TransformJudgement {
        // Vong 5 F4: probe dong bo cung can lich su stage
        // nhu echo (week ket o ư stage dau khi current
        // wee), khong chi previous/pending/current suy ra.
        val provenLong = mutableSetOf<String>()
        val extra = if (stageHistory.isEmpty()) {
            emptyList()
        } else {
            inferredStaleCandidates(
                previous, previous, composed, stageHistory,
                maxStaleLength(
                    previous, previous, composed, stageHistory,
                ),
                null, afterSnapshot, provenLong,
            )
        }
        return judgeTransformSnapshot(
            beforeSnapshot, previous, composed,
            afterSnapshot, window, extra,
            beforeWindow, synchronous,
            extraIncludesInferred = stageHistory.isNotEmpty(),
            staleLimit = maxStaleLength(
                previous, previous, composed, stageHistory,
            ),
            provenLongCandidates = provenLong,
        )
    }

    private fun judgeTransformSnapshot(
        beforeSnapshot: String?,
        previous: String,
        composed: String,
        afterSnapshot: String?,
        window: Int,
        extraStaleCandidates: List<String>,
        beforeWindow: Int = window,
        synchronous: Boolean = false,
        extraIncludesInferred: Boolean = false,
        staleLimit: Int = maxStaleLength(
            previous, previous, composed,
        ),
        provenLongCandidates: Set<String> = emptySet(),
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
            // Vong 4: duoi chen dau/duplicate lech
            // (ccook, wwe) cung ket thuc bang composed:
            // ung vien stale dai hon composed khop duoi thi
            // khong HONORED doan, UNKNOWN (ngu canh khong
            // biet nen chua chung minh duoc stale de xoa).
            val insertHead = inferredStaleCandidates(
                previous, previous, composed, emptyList(),
                staleLimit,
                (composed.length + 1..afterSnapshot.length)
                    .toSet(),
                afterSnapshot,
            ).any {
                afterSnapshot.endsWith(it, ignoreCase = true)
            }
            return if (!duplicated && !insertHead &&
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
        val maxStaleLength = staleLimit
        // Do dai stale co the khop anh chup sau: EXACT cat
        // cua so hoac EXPANDED khi chup truoc bao hoa. Loc
        // truoc khi sinh ung vien trung gian de token dai
        // khong no to hop.
        val feasibleLengths = (0..maxStaleLength)
            .filter { length ->
                val tailLength = context.length + length
                val exactPossible = if (window > 0) {
                    (tailLength <= window &&
                        tailLength == afterSnapshot.length) ||
                        (tailLength > window &&
                            afterSnapshot.length == window)
                } else {
                    tailLength == afterSnapshot.length
                }
                val expandedPossible =
                    (length < previous.length ||
                        context.length >= 8 ||
                        captureSaturated) &&
                    afterSnapshot.length >= tailLength
                exactPossible || expandedPossible
            }.toSet()
        // Vong 7: candidate lap/ghep doan stage dai hon
        // tran 3*dang duoc mien tran qua provenLong (xem
        // inferredStaleCandidates); candidate thuong van
        // bi tran chan nhu cu.
        val provenLong = provenLongCandidates
            .toMutableSet()
        val candidates = (
            listOf(
                "",
                previous,
            ) + extraStaleCandidates + listOf(
                composed + composed,
                previous + composed,
                previous + composed + composed,
                // Vong 4: duplicate lech + chen dau truc
                // tiep o judgeTransform (probe dong bo):
                // composed + previous (coc), chu dau +
                // composed (ccook/wwe).
                composed + previous,
                // Vong 5 F1/F5: duplicate previous +
                // previous (drdr/shsh/phph ctx 100..500).
                previous + previous,
                // Vong 6: lap ba + duplicate dang literal
                // tho truc tiep (cookcookcook, cococo khi
                // previous co, pheejpheej).
                composed + composed + composed,
                previous + previous + previous,
                literalTelex(composed) +
                    literalTelex(composed),
            ) + if (extraIncludesInferred) {
                // judgeEcho da sinh ung vien suy tu
                // previous/pending/current + lich su stage,
                // la tap cha cua ung vien noi bo o day:
                // khong sinh lai lan hai tren duong echo.
                emptyList()
            } else {
                inferredStaleCandidates(
                    previous, previous, composed, emptyList(),
                    maxStaleLength, feasibleLengths,
                    afterSnapshot, provenLong,
                )
            }
            ).distinct().filter {
                (it.length <= maxStaleLength ||
                    it in provenLong) &&
                    !it.equals(composed, ignoreCase = true)
            }
        // Vong 3: ngu canh biet tron thi ung vien khop
        // EXACT thang ung vien chi khop EXPANDED (duoi lap
        // lam stale ngan/rong khop expanded gia ben canh
        // stale dung khop exact: duplicate cc sau cccccccc,
        // revert meo sau meomeomeo).
        // Vong 5 F2/F3: capture bao hoa (anh truoc cham
        // tran cua so chup) thi context da chup chi la hau
        // to cua ngu canh that, dau ngu canh co the lo them
        // o anh sau wide. Moi gia thuyet khop anh sau —
        // stale exact, stale expanded, honored — deu kha
        // thi ngang nhau: lap thuan c66/c500 duoi c/cc/rong
        // wide tung doan stale cc/HONORED mat chu, du
        // honored/wipe/duplicate cho anh chup giong het.
        // Nhieu gia thuyet cho ket qua khac nhau la mo ho
        // that UNKNOWN ca sau widen, khong doan. Generic
        // fallback (duoi sau context / do dai tong quat)
        // chi dung khi ngu canh biet tron: capture bao hoa
        // ma generic lay duoi sau context da chup la an mat
        // ky tu ngu canh lo them (xcoco, x, xtiếngtiếng,
        // token48-65 an x, meo lap an "o meo ư").
        val matchedByKind = candidates.map { candidate ->
            candidate to staleMatchKind(
                context, previous, candidate, afterSnapshot,
                window, captureSaturated,
            )
        }
        val exactMatched = matchedByKind
            .filter { it.second == StaleMatch.EXACT }
            .map { it.first }
        val expandedMatched = matchedByKind
            .filter { it.second == StaleMatch.EXPANDED }
            .map { it.first }
        val contextComplete = beforeWindow <= 0 ||
            beforeSnapshot.length < beforeWindow
        val expectedCut = if (window > 0 &&
            expected.length > window
        ) {
            expected.takeLast(window)
        } else {
            expected
        }
        val honoredExact = afterSnapshot.equals(
            expectedCut, ignoreCase = true,
        )
        val honoredExpanded = context.length >= 8 &&
            afterSnapshot.length > expected.length &&
            afterSnapshot.endsWith(expected, ignoreCase = true)
        val afterSaturated = window > 0 &&
            afterSnapshot.length >= window
        // Editor ton trong composed nhung sua ngu canh phia
        // truoc (autocorrect tu truoc, cung do dai): chi khi
        // ngu canh biet tron va anh sau chua bao hoa.
        val honoredExactLength = contextComplete &&
            !afterSaturated &&
            afterSnapshot.length == expected.length &&
            afterSnapshot.endsWith(
                composed, ignoreCase = true,
            )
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
        // Vong 6 goc doan sai: ngu canh biet tron (capture
        // chua bao hoa) + anh sau chua bao hoa + anh sau
        // bat dau bang ngu canh thi duoi sau ngu canh la
        // stale CHINH XAC (generic exact), khong phai gia
        // thuyet. Ung vien EXPANDED ngan (stale ngan hon
        // previous, thuong 1 ky tu cuoi o/k/j/m/r/ô) gia
        // dinh dau ngu canh lo them mau thuan ngu canh
        // biet tron: ctx0 prev co pend cô cur cook duoi
        // cococo/zcook/xyzcook tung stale o/k viet-lai
        // cococcook thua chu, pheejpheej stale j,
        // dradram/drdrdr stale m/r, probe co->cô duoi
        // zcô/cococo stale ô/o. Generic exact thang
        // EXPANDED ngan o moi do dai ngu canh.
        // Rescue EXPANDED chi khi dau ngu canh lo them
        // dung 1 ky tu (lech cua so chup/verify bien
        // 65/66, caller khai sai/thieu beforeWindow:
        // vong 5 xcoco -> coco, wipe x65 generic x ->
        // stale rong). Dau lo them dai hon thi generic
        // exact thang: gia thuyet expanded ngan phai
        // an nhieu ky tu duoi that lam ngu canh gia.
        // Anh sau bao hoa thi generic khong con exact (tong do dai
        // khong biet, duoi sau ngu canh chi la mot cach
        // cat): khong doan, UNKNOWN de widen phan biet
        // (ctx x63 duoi xyz narrow65 tung stale yz thua
        // x, widen ra xyz).
        val genericExactTail = if (contextComplete &&
            !afterSaturated
        ) {
            tailAfterContext
        } else {
            null
        }
        // Rescue chi o ngu canh dai (>=8, du nhan dien
        // dau lo them) va ung vien la hanh vi cu the:
        // wipe rong khi duoi generic ngan hon previous
        // (x65) hoac duplicate/stage dai it nhat
        // previous (coco). Ung vien hau to ngan (revert
        // co generic co expanded o, burst c generic c
        // expanded rong o ngu canh lap c) khong rescue,
        // generic exact thang.
        // Vong 7 F1: rescue thang generic exact chi khi
        // anh truoc sat bien khai (before dai dung
        // beforeWindow - 1: capture that bao hoa o 66
        // nhung caller khai 67, dau ngu canh lo them 1
        // ky tu o anh sau wide). Anh truoc chua bao hoa
        // xa bien (ctx x8/x10/x60 biet tron ngu canh,
        // duoi xcoco/xdrdr/xshsh/xpheejpheej) thi generic
        // exact thang tuyet doi, rescue an ky tu duoi
        // that thua chu. Capture bao hoa that
        // (before >= beforeWindow) di nhanh gia thuyet
        // bao hoa o duoi, khong qua rescue nay.
        val boundaryMisdeclared = beforeWindow > 0 &&
            beforeSnapshot.length == beforeWindow - 1
        val expandedRescue = if (genericExactTail == null ||
            context.length < 8 || !boundaryMisdeclared
        ) {
            emptyList()
        } else {
            expandedMatched.filter {
                genericExactTail.length - it.length == 1 &&
                    ((it.isEmpty() &&
                        genericExactTail.length <
                        previous.length) ||
                        (it.length > 1 &&
                            it.length >= previous.length))
            }
        }
        // Ket qua viet-lai: stale dai hon anh chup sau thi
        // do dai stale quyet dinh phan chu ngoai cua so bi
        // xoa, khong chi van ban trong anh chup (duplicate
        // token65 narrow: stale 69 va 128 cung cho anh chup
        // sau viet-lai giong nhau nhung xoa that khac nhau).
        fun outcomeOf(candidate: String): String =
            if (candidate.length > afterSnapshot.length) {
                "len:${candidate.length}"
            } else {
                afterSnapshot.dropLast(candidate.length) +
                    composed
            }
        val matched: List<String>
        if (!contextComplete) {
            val hypotheses =
                (exactMatched + expandedMatched).distinct()
            val honoredHypothesis = honoredExact ||
                honoredExpanded || snapshotMatches(
                    expected, afterSnapshot, window,
                    beforeSaturated = true,
                )
            val outcomes = hypotheses.map {
                outcomeOf(it)
            }.distinct()
            when {
                hypotheses.isEmpty() && !honoredHypothesis -> {
                    // Khong gia thuyet nao khop: generic
                    // fallback o day an ngu canh (F2/F5),
                    // UNKNOWN an toan. ContextGone cung
                    // UNKNOWN nen khong can xet rieng.
                    return TransformJudgement(
                        SnapshotVerdict.UNKNOWN,
                    )
                }
                honoredHypothesis &&
                    outcomes.any { it != afterSnapshot } -> {
                    return TransformJudgement(
                        SnapshotVerdict.UNKNOWN,
                    )
                }
                outcomes.size > 1 -> {
                    return TransformJudgement(
                        SnapshotVerdict.UNKNOWN,
                    )
                }
                hypotheses.isEmpty() -> {
                    return TransformJudgement(
                        SnapshotVerdict.HONORED,
                    )
                }
                else -> matched = hypotheses
            }
        } else {
            when {
                genericExactTail != null &&
                    !genericExactTail.equals(
                        composed, ignoreCase = true,
                    ) -> {
                    if (expandedRescue.isNotEmpty() &&
                        expandedRescue.none {
                            it.equals(
                                genericExactTail,
                                ignoreCase = true,
                            )
                        }
                    ) {
                        if (honoredExpanded) {
                            return TransformJudgement(
                                SnapshotVerdict.UNKNOWN,
                            )
                        }
                        matched = expandedRescue
                    } else {
                        matched = listOf(genericExactTail)
                    }
                }
                honoredExact -> {
                    return if (exactMatched.isEmpty()) {
                        TransformJudgement(
                            SnapshotVerdict.HONORED,
                        )
                    } else {
                        TransformJudgement(
                            SnapshotVerdict.UNKNOWN,
                        )
                    }
                }
                exactMatched.isNotEmpty() ->
                    matched = exactMatched
                honoredExactLength &&
                    expandedMatched.isEmpty() &&
                    !insertedBeforeComposed -> {
                    return TransformJudgement(
                        SnapshotVerdict.HONORED,
                    )
                }
                afterSaturated &&
                    (expandedMatched.isNotEmpty() ||
                        honoredExpanded) -> {
                    // Vong 6: anh sau bao hoa, chi con gia
                    // thuyet EXPANDED/honored-expanded
                    // (dau ngu canh lo them) doi generic
                    // duoi dai hon ngoai cua so: hai cach
                    // cat cung khop anh chup hep, doan stale
                    // ngan la thua/thieu chu. UNKNOWN de
                    // Service widen; ung vien EXACT o tren
                    // van phan quyet duoc khi bao hoa.
                    return TransformJudgement(
                        SnapshotVerdict.UNKNOWN,
                    )
                }
                expandedMatched.isNotEmpty() &&
                    honoredExpanded -> {
                    // Ung vien expanded (dau ngu canh lo
                    // them) va honored expanded cung khop:
                    // caller khai sai cua so chup hoac chen
                    // chu lap, mo ho UNKNOWN khong doan.
                    return TransformJudgement(
                        SnapshotVerdict.UNKNOWN,
                    )
                }
                expandedMatched.isNotEmpty() ->
                    // Cuu ung vien expanded duy nhat/ket qua
                    // duy nhat thay generic an ngu canh khi
                    // anh sau wide lo them dau ngu canh
                    // (F2 xcoco -> coco, F4 meo ư -> ư).
                    matched = expandedMatched
                honoredExpanded -> {
                    // Khong ung vien stale nao khop ma anh
                    // sau ket thuc bang context + composed
                    // kem dau lo them: honored giu nguyen
                    // van ban (token dai wide lo ngu canh x,
                    // generic tung an x80 + current). Chen
                    // chu that truoc composed thuong co ung
                    // vien stage khop exact o tren.

                    return TransformJudgement(
                        SnapshotVerdict.HONORED,
                    )
                }
                else -> matched = emptyList()
            }
        }
        if (matched.isEmpty() && contextGone(
                beforeSnapshot, previous, afterSnapshot, window,
            )
        ) {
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
                    outcomeOf(candidate)
                }.distinct()
                if (outcomes.size == 1) {
                    matched[0]
                } else {
                    return TransformJudgement(
                        SnapshotVerdict.UNKNOWN,
                    )
                }
            }
            matched.isEmpty() && afterSaturated -> {
                // Vong 6: generic tailAfterContext/do dai
                // tong quat khi anh sau bao hoa la doan
                // cach cat (ctx x63 duoi xyz narrow65 stale
                // yz thua x; ctx x60 duoi xyzcook stale
                // yzcook). Tong van ban khong biet nen
                // stale co the dai hon phan trong cua so:
                // UNKNOWN, widen moi phan biet duoc.
                return TransformJudgement(
                    SnapshotVerdict.UNKNOWN,
                )
            }
            contextComplete && !afterSaturated &&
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
                val maxStale = maxStaleLength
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
        // v6.3/v6.8/vong 6: stale hop le toi da theo hanh
        // vi editor (chen sau chu cu + nhan doi, lap ba
        // stage/raw, duplicate literal tho — xem
        // maxStaleLength). Dai hon the thi khong chung
        // minh duoc editor nuot dau: UNKNOWN, tuyet doi
        // khong viet-lai xoa stale dai an mat duoi cau
        // cua user.
        // Vong 7 F2: hai mien tran co bang chung chinh
        // xac — generic exact (ngu canh biet tron + anh
        // sau chua bao hoa + anh sau bat dau bang ngu
        // canh: duoi sau ngu canh la stale nguyen van,
        // cook x4/z16+cook/xyz x6+cook ctx0) va candidate
        // lap/ghep doan stage provenLong trich tu duoi
        // anh sau. Generic khi capture bao hoa/anh sau
        // bao hoa van khong mien (doan cach cat).
        val isGenericExact = genericExactTail != null &&
            stale.equals(genericExactTail, ignoreCase = true)
        val isProvenLong = provenLong.any {
            it.equals(stale, ignoreCase = true)
        }
        if (stale.length > maxStaleLength &&
            !isGenericExact && !isProvenLong
        ) {
            return TransformJudgement(SnapshotVerdict.UNKNOWN)
        }
        return TransformJudgement(
            SnapshotVerdict.DISCARDED,
            staleWithEditorCase(stale, afterSnapshot),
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
        stageHistory: List<EchoStage> = emptyList(),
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
            // Vong 5 perf: do dai stale kha thi theo context
            // da chup + anh sau, loc truoc khi sinh ung vien
            // trung gian token dai (ban cu feasible=null,
            // base x suffix no to hop raw48 ~283ms).
            val echoContext = removeSuffixIgnoreCase(
                beforeSnapshot, previous,
            )
            val echoMaxStale = maxStaleLength(
                previous, pendingComposed, currentComposed,
                stageHistory,
            )
            val echoFeasible = if (echoContext == null) {
                null
            } else {
                (0..echoMaxStale).filter { length ->
                    val tailLength =
                        echoContext.length + length
                    val exactPossible = if (window > 0) {
                        (tailLength <= window &&
                            tailLength ==
                            afterSnapshot.length) ||
                            (tailLength > window &&
                                afterSnapshot.length == window)
                    } else {
                        tailLength == afterSnapshot.length
                    }
                    val expandedPossible =
                        (length < previous.length ||
                            echoContext.length >= 8 ||
                            (beforeWindow > 0 &&
                                beforeSnapshot.length >=
                                beforeWindow)) &&
                            afterSnapshot.length >= tailLength
                    exactPossible || expandedPossible
                }.toSet()
            }
            val echoProvenLong = mutableSetOf<String>()
            val echoInferred = inferredStaleCandidates(
                previous, pendingComposed,
                currentComposed, stageHistory,
                echoMaxStale, echoFeasible,
                afterSnapshot, echoProvenLong,
            )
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
                    // Vong 4: duplicate lech current +
                    // pending (coc) + ung vien trung gian/
                    // literal/chen dau suy tu pending ->
                    // current va lich su stage Service ghi
                    // (co/cok/côk, ccook, wwe, dess...).
                    currentComposed + pendingComposed,
                    // Vong 5 F1/F5: duplicate ket thuc bang
                    // previous (pending + previous,
                    // previous + previous: drdr, côco,
                    // shsh, phph, keke, dede, mumu).
                    pendingComposed + previous,
                    previous + previous,
                    // Vong 6: previous + pending / stage +
                    // pending (cocô khi pending cô, dradram
                    // khi pending dram), lap ba, duplicate
                    // literal tho (pheejpheej).
                    previous + pendingComposed,
                    pendingComposed + pendingComposed,
                    currentComposed + currentComposed +
                        currentComposed,
                    pendingComposed + pendingComposed +
                        pendingComposed,
                    previous + previous + previous,
                    literalTelex(currentComposed) +
                        literalTelex(currentComposed),
                    literalTelex(pendingComposed) +
                        literalTelex(pendingComposed),
                ) + echoInferred,
                beforeWindow,
                extraIncludesInferred = true,
                staleLimit = echoMaxStale,
                provenLongCandidates = echoProvenLong,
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
            // Vong 4: biet anh chup truoc/ngu canh ma judge
            // can lech cua so van UNKNOWN (bao hoa lap mo
            // ho that) thi UNKNOWN la ket luan cuoi. Ban cu
            // roi xuong fallback endsWith + do dai cat cua
            // so: bao hoa thi do dai nao cung khop tran nen
            // doan stale c thay coc, HONORED wwe chen dau.
            // Verify cua so adaptive rong hon moi phan biet
            // duoc, khong doan tu cua so hep.
            return TransformJudgement(SnapshotVerdict.UNKNOWN)
        }
        // Anh chup sau bao hoa cua so ma khong biet ngu
        // canh truoc: honored/ket/duplicate co the cho
        // anh chup giong het, UNKNOWN khong doan.
        if (window > 0 && afterSnapshot.length >= window) {
            return TransformJudgement(SnapshotVerdict.UNKNOWN)
        }
        // Fallback khi khong can lech duoc ngu canh (anh chup
        // truoc null/autocomplete viet lai ngu canh): ung
        // vien duplicate dai xet truoc suffix/previous ngan,
        // va do dai anh chup sau phai khop tong ky vong cat
        // cua so khi biet anh chup truoc. EndsWith suong
        // tung khop gia suffix "n"/"p" trong duplicate
        // "tiêntiên"/"shopshop" va HONORED wipe ngu canh ket
        // thuc trung current (v6.8 vong 2).
        val staleCandidateList = listOf(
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
            pendingComposed + previous,
            previous + previous,
            // Vong 6 fallback: previous + pending, lap
            // ba, duplicate literal tho xet truoc ung
            // vien ngan (cococo stale cococo khong phai o).
            previous + pendingComposed,
            currentComposed + currentComposed +
                currentComposed,
            pendingComposed + pendingComposed +
                pendingComposed,
            previous + previous + previous,
            literalTelex(currentComposed) +
                literalTelex(currentComposed),
            // Vong 4 fallback: trung gian/literal/chen dau
            // (judgeEcho null, c -> cook, duoi co stale co;
            // co/cô -> cook, duoi ccook stale ccook).
        ) + inferredStaleCandidates(
            previous, pendingComposed, currentComposed,
            stageHistory,
            maxStaleLength(
                previous, pendingComposed, currentComposed,
                stageHistory,
            ),
            (1..afterSnapshot.length).toSet(),
            afterSnapshot,
        )
        val staleCandidates = staleCandidateList
            .filter { it.isNotEmpty() }.distinct()
            .sortedByDescending { it.length }
        fun lengthMatches(tailLength: Int): Boolean =
            tailLength <= afterSnapshot.length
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
            TransformJudgement(
                SnapshotVerdict.DISCARDED,
                staleWithEditorCase(stale, afterSnapshot),
            )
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
            // Editor khong cho doc (null lien tiep): dung do
            // sau MAX_CONSECUTIVE_UNKNOWN lan, khong IPC moi
            // phim vinh vien vao o khong doc duoc.
            if (consecutiveUnknown >=
                MAX_CONSECUTIVE_UNKNOWN
            ) {
                return false
            }
            // v6.9: do MOI phim, ke ca append sau khi phien da
            // proven. Ban cu giam do append khi sessionProven
            // de tiet kiem IPC: editor controlled mat span/
            // hoan chu o token append-only (cook sau cau tieng
            // Viet da proven transform: o -> coo, k chen ok
            // thanh coook) khong ai phat hien toi space, commit
            // tin span nen thua ky tu vinh vien. Invariant
            // editor == compose(raw) tung phim quan trong hon
            // mot IPC doc cua so nho moi phim; Service co
            // duong nhanh HONORED do truc tiep, judge nang chi
            // chay khi anh chup lech ky vong.
            updatesSinceHonoredProbe++
            if (previous.isEmpty()) {
                appendHonored = false
                transformHonored = false
            }
            return true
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
            stageHistory: List<EchoStage> = emptyList(),
        ): TransformJudgement {
            // Probe dong bo ngay sau setComposingText trong
            // phim dang xu ly: wipe am tiet mot minh la editor
            // controlled, khong phai gui/xoa bat dong bo.
            // Vong 5 F4: truyen lich su stage (week ket o ư)
            // nhu echo, probe append sessionProven khong
            // con mu stage som.
            val judged = judgeTransformSnapshot(
                beforeSnapshot, previous, composed,
                afterSnapshot, window, synchronous = true,
                stageHistory = stageHistory,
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
