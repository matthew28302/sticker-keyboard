package com.meowlish.stickerkeyboard

/**
 * Quyết định onUpdateSelection có phải nhảy con trỏ thật (chốt
 * composing) hay echo chọn vùng app báo trễ lúc gõ nhanh/rollover
 * (v3.1, lỗi user trên Telegram: "lafm" giữ nguyên, "gafan" thay
 * vì gần), cộng các dạng echo của trình duyệt (v4.7, Firefox
 * không gõ được tiếng Việt):
 *
 * - Thanh địa chỉ trình duyệt tự điền đuôi gợi ý và BÔI ĐEN đuôi
 *   đó: vùng chọn bắt đầu đúng cuối chữ đang compose và kéo dài
 *   ra ngoài vùng composing (autocomplete suffix), echo trễ của
 *   trạng thái cũ cũng vậy ở vị trí cũ. Bản cũ đòi cả hai đầu
 *   vùng chọn nằm trong vùng composing nên chốt buffer mỗi phím
 *   có gợi ý, phím dấu tiếp theo thành token mới giữ nguyên
 *   văn. Rule v4.7 tha đúng hai dạng đó; bôi đen tay từ trong
 *   vùng kéo ra ngoài (candidates hiện tại, neo chưa tới cuối
 *   vùng) vẫn chốt như cũ.
 * - Echo trễ mang candidates của token trước: chỉ học điểm bắt
 *   đầu vùng từ candidates có độ dài đúng bằng chữ đang compose
 *   hiện tại, candidates cũ dài/ngắn khác không kéo đầu vùng
 *   lùi/tiến làm con trỏ thật trông như đã nhảy ra ngoài.
 * - App không báo candidates (-1, contenteditable GeckoView/
 *   WebView thường vậy) và chưa biết điểm bắt đầu: không chốt —
 *   thà giữ buffer còn hơn tách âm tiết oan.
 * - Đuôi autocomplete đang bôi đen không phải vùng chọn tay để
 *   DEL/vuốt/giữ xóa ăn mất đuôi rồi giết buffer composing
 *   (tester v4.7: tiếng + đuôi gợi ý, DEL phải ra tiến và
 *   buffer còn sống). [isAutocompleteSuffixSelection] nhận
 *   diện vùng chọn kéo ra ngoài cuối vùng composing khi buffer
 *   còn sống — gồm echo trễ neo trong vùng cũ hoặc sau cuối
 *   vùng đã co lại sau xóa — vì bôi đen tay từ trong vùng ra
 *   ngoài, bôi đen trước vùng, hay nhảy ra sau vùng đều đã bị
 *   [shouldFinishComposing] chốt buffer ngay ở
 *   onUpdateSelection đó; buffer còn sống thì vùng chọn vượt
 *   cuối vùng chỉ còn là đuôi autocomplete/echo của nó. Bôi
 *   đen tay nằm trong vùng (kể cả trọn vùng) không khớp, vẫn
 *   xóa đúng vùng chọn như v3.8.
 *
 * Logic thuần, không Android, để harness/test mirror kiểm được.
 */
object ComposingEchoGuard {

    /**
     * Điểm bắt đầu vùng composing cập nhật từ candidates app
     * báo (âm = chưa biết). Chỉ nhận candidates khi độ dài vùng
     * candidates đúng bằng [composedLength] hiện tại — echo của
     * trạng thái cũ/token trước có độ dài khác bị bỏ qua, giữ
     * điểm bắt đầu đã biết (hoặc chưa biết) thay vì học nhầm.
     */
    fun regionStartAfter(
        knownRegionStart: Int,
        candidatesStart: Int,
        candidatesEnd: Int = -1,
        composedLength: Int = 0,
        selStart: Int = -1,
        selEnd: Int = -1,
    ): Int {
        if (candidatesStart < 0 || candidatesEnd < candidatesStart) {
            return knownRegionStart
        }
        // v5.0: echo hỗn hợp candidates token cũ + selection
        // token mới (độ dài trùng ngẫu nhiên) không học sai
        // điểm bắt đầu: chỉ học khi neo chọn nằm trong vùng
        // candidates báo. Selection chưa biết (-1) giữ cũ,
        // không học region của token cũ (vòng sửa 2).
        if (selStart < 0 || selEnd < 0) {
            return knownRegionStart
        }
        val anchor = minOf(selStart, selEnd)
        if (anchor < candidatesStart || anchor > candidatesEnd) {
            return knownRegionStart
        }
        if (composedLength > 0 &&
            candidatesEnd - candidatesStart == composedLength
        ) {
            return candidatesStart
        }
        return knownRegionStart
    }

    /**
     * Vùng chọn hiện tại có phải đuôi autocomplete trình duyệt
     * bôi đen sau chữ đang compose không, xét theo hình học
     * vùng composing đã biết. Chỉ gọi khi buffer composing còn
     * sống: lúc đó vùng chọn bắt đầu từ điểm đầu vùng trở đi
     * và kéo dài ra ngoài cuối vùng composing là đuôi gợi ý
     * (neo đúng cuối vùng), echo trễ của nó (neo trong vùng cũ
     * ngắn hơn, hoặc neo ở cuối vùng dài hơn trước khi xóa co
     * vùng lại) — bôi đen tay các dạng đó đã chốt buffer ở
     * onUpdateSelection nên không còn tới được đường xóa với
     * buffer sống. Bôi đen tay nằm trong/trọn vùng composing
     * (đầu cuối vùng chọn không vượt cuối vùng) và bôi đen
     * trước vùng trả false để xóa đúng vùng chọn. Chưa biết
     * điểm đầu vùng thì trả false, Service kiểm chứng bằng văn
     * bản trước con trỏ thay thế.
     */
    fun isAutocompleteSuffixSelection(
        composedLength: Int,
        knownRegionStart: Int,
        selStart: Int,
        selEnd: Int,
    ): Boolean {
        if (composedLength <= 0 || knownRegionStart < 0 ||
            selStart < 0 || selEnd <= selStart
        ) {
            return false
        }
        val composingEnd = knownRegionStart + composedLength
        return selStart >= knownRegionStart && selEnd > composingEnd
    }

    /**
     * true khi phải chốt composing vì con trỏ thật sự rời vùng
     * đang gõ. [composedLength] là độ dài chữ hiển thị đang
     * compose (không phải buffer thô), [knownRegionStart] là
     * điểm bắt đầu vùng đã học từ echo trước (-1 nếu chưa biết).
     */
    fun shouldFinishComposing(
        composingRawLength: Int,
        composedLength: Int,
        knownRegionStart: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ): Boolean {
        if (composingRawLength <= 0) return false
        // Selection chưa biết (-1): không chốt buffer, giữ
        // nguyên trạng thái như comment regionStartAfter.
        if (newSelStart < 0 || newSelEnd < 0) return false
        val start = regionStartAfter(
            knownRegionStart, candidatesStart, candidatesEnd,
            composedLength, newSelStart, newSelEnd,
        )
        if (start < 0) return false
        val anchor = minOf(newSelStart, newSelEnd)
        val selectionEnd = maxOf(newSelStart, newSelEnd)
        // Echo trễ của token trước đến sau khi đã gõ token mới:
        // candidates nằm hoàn toàn trước vùng hiện tại và con
        // trỏ trong echo còn nằm trong vùng cũ đó.
        if (candidatesStart >= 0 && candidatesEnd <= start &&
            anchor in candidatesStart..candidatesEnd
        ) {
            return false
        }
        // Candidates cùng điểm bắt đầu nhưng dài hơn chữ hiện
        // tại là echo trước khi xóa/gõ lại co vùng: con trỏ cũ
        // ở cuối vùng dài đó vẫn là echo của chính mình.
        val expectedEnd = if (candidatesStart == start) {
            maxOf(candidatesEnd, start + composedLength)
        } else {
            start + composedLength
        }
        if (anchor < start || anchor > expectedEnd) return true
        if (selectionEnd <= expectedEnd) return false
        // Vùng chọn kéo ra ngoài vùng composing: đuôi
        // autocomplete trình duyệt bôi đen (neo đúng cuối chữ
        // đang compose, hoặc echo trễ neo cuối vùng candidates
        // cũ) thì giữ buffer; bôi đen tay từ trong vùng ra
        // ngoài với candidates hiện tại thì chốt như cũ.
        if (anchor == expectedEnd) return false
        if (candidatesStart == start &&
            candidatesEnd in start until expectedEnd &&
            anchor <= candidatesEnd
        ) {
            return false
        }
        return true
    }
}
