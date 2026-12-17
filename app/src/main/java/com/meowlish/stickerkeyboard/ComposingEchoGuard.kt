package com.meowlish.stickerkeyboard

/**
 * Quyết định onUpdateSelection có phải nhảy con trỏ thật (chốt
 * composing) hay echo chọn vùng app báo trễ lúc gõ nhanh/rollover
 * (v3.1, lỗi user trên Telegram: "lafm" giữ nguyên, "gafan" thay
 * vì gần).
 *
 * Bản cũ chỉ so con trỏ với candidatesStart/End app báo. Echo trễ
 * mang candidates của trạng thái cũ (vd vùng "la" 0..2) trong khi
 * con trỏ đã ở cuối vùng mới ("làm" tại 3): 3 > 2 nên Service
 * chốt buffer giữa âm tiết, phím còn lại thành token mới
 * (la|fm, ga|fan hiển thị nguyên văn, lúc bị lúc không theo tốc
 * độ app báo echo). Guard này tính đầu vùng kỳ vọng từ điểm bắt
 * đầu vùng composing đã biết + độ dài chữ đang compose hiện tại:
 * con trỏ nằm trong [start, max(candidatesEnd, start + độ dài)]
 * là echo của chính mình, không chốt. Nhảy con trỏ thật ra ngoài
 * khoảng đó (chạm chỗ khác, chọn vùng vượt ra ngoài) vẫn chốt
 * như cũ. Chưa biết điểm bắt đầu vùng và app không báo candidates
 * thì không chốt — thà giữ buffer còn hơn tách âm tiết oan.
 *
 * Logic thuần, không Android, để harness/test mirror kiểm được.
 */
object ComposingEchoGuard {

    /**
     * Điểm bắt đầu vùng composing cập nhật từ candidates app báo
     * (âm = chưa biết). Candidates hợp lệ là nguồn sự thật cho
     * điểm bắt đầu; echo trễ vẫn mang cùng điểm bắt đầu của token
     * đang gõ nên nhận luôn không hại.
     */
    fun regionStartAfter(
        knownRegionStart: Int,
        candidatesStart: Int,
    ): Int = if (candidatesStart >= 0) {
        candidatesStart
    } else {
        knownRegionStart
    }

    /**
     * true khi phải chốt composing vì con trỏ thật sự rời vùng
     * đang gõ. [composedLength] là độ dài chữ hiển thị đang
     * compose (không phải buffer thô), [knownRegionStart] là điểm
     * bắt đầu vùng đã học từ echo trước (-1 nếu chưa biết).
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
        val start = regionStartAfter(knownRegionStart, candidatesStart)
        if (start < 0) return false
        val expectedEnd = maxOf(candidatesEnd, start + composedLength)
        val inside = newSelStart in start..expectedEnd &&
            newSelEnd in start..expectedEnd
        return !inside
    }
}
