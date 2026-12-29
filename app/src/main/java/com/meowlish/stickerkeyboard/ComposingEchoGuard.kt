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
     * Đồng bộ buffer composing với editor khi editor tự
     * gửi/xóa/restartInput/chuyển ô (v6.1, lỗi máy thật:
     * gõ "afuck gà", gửi xong ô nhập còn "gà" bôi đen được).
     * Buffer chỉ sống khi editor còn chứa chữ đang compose:
     *
     * - [DISCARD]: editor đã tự xóa/gửi (ô trống mà ngữ cảnh
     *   trước âm tiết đã mất, span composing sót lại sau khi
     *   tiền tố bị xóa, candidates mất và chữ không còn ở vị
     *   trí cũ): xóa buffer + span sót, tuyệt đối không
     *   finish-keep/viết-lại hồi chữ cũ vào ô trống.
     * - [FINISH_KEEP]: đổi ô/con trỏ dời mà chữ còn trong
     *   editor: chốt giữ chữ tại chỗ, xóa buffer (Service
     *   cấm ghi dạng chốt sang ô mới khi chữ hiển thị không
     *   còn ở editor hiện tại).
     * - [KEEP]: echo trễ, đuôi autocomplete, restart cùng ô
     *   chữ còn đó/không đọc được, và editor controlled nuốt
     *   biến đổi dấu trong [PENDING_TRANSFORM_FRESH_MS] sau
     *   phím dấu khi ngữ cảnh trước âm tiết còn nguyên
     *   (contextGone=false): âm tiết đứng một mình bị wipe
     *   thành ô trống tạm thời, hoặc có ngữ cảnh mà editor
     *   wipe âm tiết ("afuck gà" -> "afuck ") / nhân đôi
     *   ("afuck gaga") trong lúc ô vẫn còn chữ. Giữ buffer
     *   để verifyPendingEcho phán quyết viết-lại như v6.0,
     *   không DISCARD trước khi kiểm chứng echo. Chỉ DISCARD
     *   khi ngữ cảnh đã mất (gửi/xóa sạch, contextGone=true)
     *   hoặc pending đã cũ/không có pending.
     */
    enum class SyncAction { KEEP, FINISH_KEEP, DISCARD }

    /** Echo controlled hoàn/nuốt/wipe/nhân đôi dấu đến
     *  trong khoảng này sau phím biến đổi; chạm nút gửi của
     *  app bằng tay thường đến muộn hơn. Pending còn tươi
     *  mà ngữ cảnh trước âm tiết còn nguyên (contextGone=
     *  false) thì KEEP chờ verifyPendingEcho kể cả ô còn
     *  chữ/restart; ngữ cảnh mất là bằng chứng gửi/xóa bất
     *  kể tuổi pending. */
    const val PENDING_TRANSFORM_FRESH_MS = 180L

    private fun pendingFresh(pendingTransformAgeMs: Long?): Boolean =
        pendingTransformAgeMs != null &&
            pendingTransformAgeMs in 0 until PENDING_TRANSFORM_FRESH_MS

    /**
     * Phán quyết khi onUpdateSelection báo trạng thái mới.
     * [editorEmpty]/[textBeforeEndsWithComposed]/
     * [composedAtExpectedRegion] là kiểm chứng đọc thật của
     * Service (null = không đọc được, không discard mù);
     * [hasContext] = có văn bản trước vùng composing (điểm
     * đầu vùng > 0 hoặc ảnh chụp pending có ngữ cảnh).
     * [contextGone] = ngữ cảnh trước âm tiết đã mất khỏi
     * editor (EditorCompat.contextGone; mặc định true =
     * chưa chứng minh ngữ cảnh còn nguyên). Pending tươi +
     * contextGone=false + ô chưa chứng minh trống là echo
     * controlled wipe/nhân đôi âm tiết, KEEP chờ
     * verifyPendingEcho thay vì DISCARD mất chữ. Nhảy con
     * trỏ thật mà candidates còn báo vùng cũ, hoặc chữ còn
     * đúng vị trí cũ ở editor không candidates, trả KEEP để
     * đường [shouldFinishComposing] cũ finish-keep.
     */
    fun syncActionOnSelection(
        composedLength: Int,
        knownRegionStart: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
        editorEmpty: Boolean?,
        textBeforeEndsWithComposed: Boolean?,
        composedAtExpectedRegion: Boolean?,
        hasContext: Boolean,
        pendingTransformAgeMs: Long?,
        contextGone: Boolean = true,
    ): SyncAction {
        if (composedLength <= 0) return SyncAction.KEEP
        if (pendingFresh(pendingTransformAgeMs) && !contextGone &&
            editorEmpty != true
        ) {
            // "afuck gà" -> "afuck " (wipe) / "afuck gaga"
            // (nhân đôi): ngữ cảnh còn, echo vừa biến đổi,
            // chữ composing không còn đúng vị trí cũ nhưng
            // đây là editor controlled nuốt dấu, không phải
            // gửi/xóa. KEEP để verifyPendingEcho viết-lại.
            return SyncAction.KEEP
        }
        val spanAlive = candidatesStart >= 0 &&
            candidatesEnd - candidatesStart == composedLength
        if (spanAlive && knownRegionStart >= 0 &&
            candidatesStart < knownRegionStart &&
            newSelEnd == candidatesEnd &&
            composedAtExpectedRegion == false
        ) {
            // Tiền tố đã chốt bị editor xóa (gửi tin chỉ xóa
            // phần đã commit), span composing sót lại lùi về
            // đầu ô: chữ sót là của tin đã gửi, discard. Echo
            // trễ của token trước cũng mang candidates trước
            // vùng hiện tại, nhưng chữ thật còn đúng vị trí cũ
            // (composedAtExpectedRegion true) nên không vào
            // đây; không đọc được (null) cũng không discard mù.
            return SyncAction.DISCARD
        }
        if (editorEmpty == true) {
            // v6.2: o trong chung minh duoc la DISCARD ke ca
            // pending tuoi + am tiet dung mot minh. Ban cu
            // KEEP 180ms bao ve Shopee wipe nhung gui/xoa
            // am tiet mot minh trong cua so do hoi chu cu
            // (verifyPendingEcho viet-lai vao o trong, phim
            // sau append vao raw cu). Wipe co ngu canh
            // ("afuck ga" -> "afuck ") o chua trong, van
            // KEEP o nhanh contextGone=false tren.
            return SyncAction.DISCARD
        }
        if (candidatesStart < 0 && knownRegionStart >= 0 &&
            newSelStart >= 0 && newSelStart == newSelEnd &&
            newSelStart != knownRegionStart + composedLength &&
            textBeforeEndsWithComposed == false &&
            composedAtExpectedRegion == false
        ) {
            // Candidates mất, con trỏ rời vùng, chữ composing
            // không còn ở vị trí cũ mà ô vẫn còn chữ khác:
            // editor tự xóa một phần. Nhảy con trỏ thật thì
            // chữ còn ở vị trí cũ (composedAtExpectedRegion
            // true) hoặc candidates còn báo vùng.
            return SyncAction.DISCARD
        }
        return SyncAction.KEEP
    }

    /**
     * Phán quyết khi onStartInput/onStartInputView (kể cả
     * restarting=true: app gửi tin xong restartInput cùng ô
     * là đường chính của lỗi v6.1, bản cũ bỏ qua restarting
     * ở onStartInput nên buffer sống nguyên). [containsComposing]
     * = chữ composing còn ngay trước con trỏ,
     * [composedStillPresent] = chữ còn ở vị trí vùng cũ,
     * null = không đọc được. [contextGone] như
     * [syncActionOnSelection]: pending tươi + ngữ cảnh còn
     * nguyên + ô chưa chứng minh trống thì KEEP chờ
     * verifyPendingEcho, kể cả restart sau wipe/nhân đôi
     * âm tiết; chỉ DISCARD khi ngữ cảnh mất/pending cũ.
     */
    fun syncActionOnRestart(
        relation: EditorFieldPolicy.IdentityRelation,
        restarting: Boolean,
        containsComposing: Boolean?,
        editorEmpty: Boolean?,
        composedStillPresent: Boolean?,
        hasContext: Boolean,
        pendingTransformAgeMs: Long?,
        contextGone: Boolean = true,
    ): SyncAction {
        if (relation ==
            EditorFieldPolicy.IdentityRelation.DIFFERENT
        ) {
            return SyncAction.FINISH_KEEP
        }
        if (pendingFresh(pendingTransformAgeMs) && !contextGone &&
            editorEmpty != true
        ) {
            return SyncAction.KEEP
        }
        if (editorEmpty == true) {
            // v6.2 nhu syncActionOnSelection: o trong la
            // gui/xoa, DISCARD ke ca pending tuoi.
            return SyncAction.DISCARD
        }
        if (containsComposing == true) {
            // v6.2: AMBIGUOUS + khong restarting ma o hien
            // tai tinh co chua dung am tiet truoc con tro
            // (chi onStartInput, khong onStartInputView) co
            // the la o khac trung chu: finish-keep thay vi
            // mang buffer sang. Restarting do framework bao
            // cung o thi giu nhu cu.
            return if (relation ==
                EditorFieldPolicy.IdentityRelation.AMBIGUOUS &&
                !restarting
            ) {
                SyncAction.FINISH_KEEP
            } else {
                SyncAction.KEEP
            }
        }
        if (containsComposing == false) {
            return when (composedStillPresent) {
                true -> SyncAction.FINISH_KEEP
                false -> SyncAction.DISCARD
                null -> SyncAction.FINISH_KEEP
            }
        }
        // Không đọc được: giữ policy cũ, restart cùng ô /
        // định danh mạnh khớp thì giữ buffer (GeckoView),
        // còn lại chốt giữ chữ + xóa buffer.
        return if (restarting ||
            relation == EditorFieldPolicy.IdentityRelation.SAME
        ) {
            SyncAction.KEEP
        } else {
            SyncAction.FINISH_KEEP
        }
    }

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
    /**
     * Vùng chọn có đúng trọn vùng composing không (v6.3,
     * video user câu dài: gõ "fi" rồi phím x thay mất "fi"
     * thành "x", "chư" + x mất "ữ"): một số editor
     * controlled báo chính span composing là vùng chọn
     * trong echo chọn vùng, nhất là khi văn bản dài qua
     * cửa sổ ngữ cảnh kiểm chứng. Đó không phải bôi đen
     * tay: phím tiếp theo phải đi vào buffer Telex như
     * thường, không thay trọn âm tiết bằng phím đó. Bôi
     * đen tay một phần trong vùng (ngắn hơn trọn vùng)
     * vẫn là vùng chọn thật để thay/xóa như v6.2; đánh
     * đổi: bôi đen tay đúng trọn âm tiết đang compose rồi
     * gõ sẽ append Telex thay vì thay, xóa bằng DEL vẫn
     * xóa từng ký tự composing như thường.
     */
    fun isComposingSpanSelection(
        composedLength: Int,
        knownRegionStart: Int,
        selStart: Int,
        selEnd: Int,
    ): Boolean {
        if (composedLength <= 0 || selStart < 0 ||
            selEnd - selStart != composedLength
        ) {
            return false
        }
        // v6.6: khong doi selStart == knownRegionStart nua.
        // Echo span bao tre mang offset cua trang thai cu /
        // neo vung hoc lech sau restartInput ma do dai van
        // dung tron am tiet: ban cu tra false, DEL xoa tron
        // am tiet + giet buffer, phim dau thay mat am tiet
        // thanh moi phim do (video 29/12 meod + s -> s).
        // Boi den tay mot tu khac cung do dai o noi khac da
        // chot buffer o onUpdateSelection nhay con tro truoc
        // khi phim toi, nen buffer con song + vung chon dai
        // dung tron am tiet chi con la echo span. Danh doi
        // nhu v6.3: boi den tay dung tron am tiet roi go thi
        // append Telex thay vi thay, DEL van xoa tung ky tu.
        return true
    }

    /**
     * Chu trong vung chon khi buffer rong + phim bien doi
     * Telex (v6.6, goc 2 video 29/12): editor bao tron span
     * vua finish-keep la vung chon (restartInput giua hai
     * phim, candidates=-1 + span-selection), readopt bi chan
     * boi vung chon nen phim dau roi vao buffer rong va
     * setComposingText de len vung chon, mat tron chu
     * ("meod" + s -> "s", "meo" + s -> "s"). Vung chon la
     * mot tu chu cai duy nhat (kem toi da mot khoang trang
     * dau/cuoi do echo span dai hon span) thi tra tu do de
     * Service sup vung chon ve cuoi tu roi readopt/append
     * phim dau sau tu, khong thay mat chu. Vung chon co
     * khoang trang giua/cau dai la boi den tay that, tra
     * null giu duong thay vung chon nhu Gboard. Danh doi:
     * boi den tay dung mot tu roi bam phim dau thi dau an
     * vao tu do thay vi thay bang phim dau.
     */
    fun modifierSelectionWord(selected: String?): String? {
        if (selected.isNullOrEmpty()) return null
        val core = selected.trim(' ')
        if (core.isEmpty() || core.length > 32) return null
        if (selected.length - core.length > 2) return null
        if (!core.all { it.isLetter() }) return null
        return core
    }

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
     * Neo điểm bắt đầu vùng composing cho editor không báo
     * candidates (-1): chỉ học khi neo chọn nằm đúng cuối
     * chữ đang compose theo văn bản thật trước con trỏ
     * ([textBeforeEndsWithComposed] do Service đọc kiểm
     * chứng, không suy từ hình học suông — nhảy con trỏ tới
     * chỗ khác mà chữ trước đó tình cờ giống hệt vẫn học
     * neo tại đó, nhưng đó là vị trí con trỏ thật nên neo
     * đúng cho các lần nhảy sau). Trả -1 khi chưa học được.
     */
    fun regionStartInferred(
        composedLength: Int,
        selStart: Int,
        selEnd: Int,
        textBeforeEndsWithComposed: Boolean,
    ): Int {
        if (composedLength <= 0 || selStart < composedLength ||
            selEnd < selStart || !textBeforeEndsWithComposed
        ) {
            return -1
        }
        return selStart - composedLength
    }

    /**
     * Chốt composing khi editor không báo candidates (-1) mà
     * đã học được neo vùng ([knownRegionStart] từ
     * [regionStartInferred] hoặc candidates trước đó): con
     * trỏ rời cuối vùng composing kỳ vọng — nhảy giữa âm
     * tiết, ra trước vùng, hay qua sau vùng — là nhảy thật,
     * trừ hai dạng echo: đuôi autocomplete bôi đen (neo đúng
     * cuối vùng, chọn kéo ra ngoài) và echo trễ neo trong
     * vùng mà văn bản thật trước con trỏ vẫn kết thúc bằng
     * trọn chữ đang compose ([textBeforeEndsWithComposed]
     * true: con trỏ thật vẫn ở cuối vùng, chỉ báo cáo chọn
     * là cũ). Nhảy thật giữa âm tiết thì văn bản trước neo
     * chỉ là tiền tố, không kết thúc bằng trọn chữ, nên
     * chốt. Không đọc được văn bản (null) thì tin hình học
     * neo đã học: editor không báo candidates mà cũng không
     * cho đọc thì echo trễ và nhảy thật không phân biệt
     * được, chốt theo hình học còn hơn buffer dính vào vị
     * trí mới xóa/ghi đè chữ user.
     */
    fun shouldFinishWithoutCandidates(
        composedLength: Int,
        knownRegionStart: Int,
        newSelStart: Int,
        newSelEnd: Int,
        textBeforeEndsWithComposed: Boolean?,
    ): Boolean {
        if (composedLength <= 0 || knownRegionStart < 0 ||
            newSelStart < 0 || newSelEnd < newSelStart
        ) {
            return false
        }
        val expectedEnd = knownRegionStart + composedLength
        if (newSelStart == expectedEnd) return false
        if (textBeforeEndsWithComposed == true &&
            newSelStart in knownRegionStart..expectedEnd &&
            newSelEnd <= expectedEnd
        ) {
            return false
        }
        return true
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
