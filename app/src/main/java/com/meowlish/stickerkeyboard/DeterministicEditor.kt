package com.meowlish.stickerkeyboard

/**
 * Tang editor xac dinh v7.0: thay toan bo co che composing span +
 * probe/rewrite/echo-ledger/guard cua v6.x tren duong go chinh.
 *
 * Ly do (bang chung code cu + nghien cuu OSS):
 * - Editor controlled-state (React Native/Shopee) go composing span
 *   moi lan render lai tu state (react-native PR 38649/issue 30503):
 *   setComposingText tiep theo chen chu moi sau chu cu thay vi thay
 *   span, sinh ky tu thua (cook -> coook, comment probe v6.9 trong
 *   StickerKeyboardService ghi dung co che nay). Moi co che do/sua
 *   dua tren doc lai van ban deu co race voi echo bat dong bo.
 * - HeliBoard/OpenBoard/FlorisBoard dung composing + hang doi echo
 *   ky vong, lech thi reset, khong sua text trong onUpdateSelection.
 *   Ha cap delete+commit theo session khi phat hien span bi pha van
 *   phu thuoc echo den kip truoc phim tiep theo/space; go nhanh
 *   echo tre >= 1 phim la chu thua da vao editor truoc khi ha cap.
 * - Duong nay dung delete+commit lam duong chinh duy nhat: khong
 *   co span de mat, moi phim la mot sua doi thuong (append phan
 *   duoi khi display noi tiep, nguoc lai xoa dung display cu da
 *   gui + commit display moi trong mot batch). Editor controlled
 *   xu ly sua doi thuong nhu backspace+go phim. Danh doi: khong
 *   con gach chan composing/goi y autocomplete dua tren span,
 *   undo grouping cua editor co the tach tung bien doi; bu lai
 *   khong race echo, khong probe, khong timer sua chu.
 *
 * Trang thai duy nhat: [sentDisplay] (chu token dang hien trong
 * editor do ta gui), [expectedCursor] (vi tri con tro ky vong,
 * -1 = chua biet), hang doi chuyen doi echo ky vong
 * (oldSel -> newSel cho tung sua doi ta gui), vung chon biet gan
 * nhat, va [committedTail] (duoi van ban ta da commit, cho
 * double-space/dau cau; mat hieu luc khi lech echo).
 * onUpdateSelection chi phan loai echo: chuyen doi khop hang doi
 * (dung thu tu, hoac echo gop nhieu sua doi thanh mot thong bao
 * old=dau hang doi -> new=cuoi mot sua doi sau) thi giu, duoi
 * autocomplete (vung chon bat dau dung expectedCursor) thi giu
 * token, con lai la lech (cham con tro/gui tin/xoa sach/doi o)
 * thi reset token, tuyet doi khong sua text tai do. Chi so vi tri
 * newSel la chua du: echo tre xoa-ve-rong (1 -> 0) va app gui tin
 * xoa sach (2 -> 0) cung newSel=0 nhung oldSel khac nhau; cham
 * vao vi tri trung mot echo cu cung vay. Chuyen doi da bi bo qua
 * khi reset duoc ghi vao danh sach echo cu (stale) de echo tre
 * cua chinh minh den sau reset khong de len vi tri/token moi.
 *
 * Logic thuan, khong import Android, harness JVM kiem duoc.
 * Service thuc thi [Op] qua InputConnection: Append =
 * commitText(text, 1) (thay vung chon neu co), Replace =
 * deleteSurroundingText(deleteCount, 0) + commitText(text, 1)
 * trong beginBatchEdit/endBatchEdit, DeleteBefore =
 * deleteSurroundingText(count, 0), DeleteSelection =
 * commitText("", 1). Moi op mang [Op.selectionLength] la do dai
 * vung chon biet luc tao op (duoi autocomplete/boi den tay):
 * deleteSurroundingText xoa truoc vung chon va commit thay vung
 * chon, nhung fallback phim DEL xoa ca vung chon ngay lan dau
 * nen phai DEL them 1 lan de xoa dung luong da tinh
 * (selectionLength + deleteCount ky tu), ke ca khi text commit
 * rong. TYPE_NULL cung DEL nhu vay. Lenh tra false thi gui phim
 * cung tuong ung (hop dong API: false = chua thuc hien), khong
 * doc lai van ban de doan.
 */
class DeterministicEditor {

    sealed class Op {
        /** Do dai vung chon biet luc tao op, 0 khi con tro thu gon. */
        abstract val selectionLength: Int

        /** commitText([text], 1): chen tai con tro, thay vung chon. */
        data class Append(
            val text: String,
            override val selectionLength: Int = 0,
        ) : Op()

        /**
         * Xoa [deleteCount] ky tu truoc vung chon/con tro roi
         * commit [text] thay vung chon [selectionLength] neu co.
         * [text] rong + co vung chon van phai xoa vung chon do.
         */
        data class Replace(
            val deleteCount: Int,
            val text: String,
            override val selectionLength: Int = 0,
        ) : Op()

        /** Xoa [count] ky tu truoc vung chon/con tro. */
        data class DeleteBefore(
            val count: Int,
            override val selectionLength: Int = 0,
        ) : Op()

        /**
         * Xoa dung vung chon [selectionLength] ky tu:
         * commitText("", 1), tra false/TYPE_NULL thi 1 phim DEL
         * (DEL xoa tron vung chon bat ke do dai). Khong duoc rut
         * thanh Append("") vi commit rong bi bo qua o tang thuc
         * thi se khong xoa gi.
         */
        data class DeleteSelection(
            override val selectionLength: Int,
        ) : Op()
    }

    enum class SelectionVerdict {
        /** Echo cua chinh minh (khop hang doi ky vong). */
        OWN_ECHO,

        /** Chua biet expectedCursor, hoc tu echo dau tien. */
        LEARNED,

        /** Duoi autocomplete boi den sau display, giu token. */
        AUTOCOMPLETE_TAIL,

        /** Vung chon tay khi khong co token, chi ghi nhan. */
        RANGE_KNOWN,

        /** Lech ky vong: cham con tro/gui/xoa/doi o, reset token. */
        MISMATCH_RESET,
    }

    /** Chu token hien dang nam trong editor do ta gui. */
    var sentDisplay: String = ""
        private set

    /** Vi tri con tro ky vong sau display; -1 = chua biet. */
    var expectedCursor: Int = -1
        private set

    /** Vung chon biet gan nhat; -1 = chua biet. */
    var selectionStart: Int = -1
        private set
    var selectionEnd: Int = -1
        private set

    /** Vung chon hien tai la duoi autocomplete sau display. */
    var autocompleteTail: Boolean = false
        private set

    /**
     * Duoi van ban ta da commit ngay truoc con tro (toi da
     * [TAIL_MAX] ky tu), null khi khong con chac (lech echo,
     * doi o, commit ngoai khong theo doi duoc).
     */
    var committedTail: String? = ""
        private set

    /**
     * Mot chuyen doi vung chon ta ky vong editor echo lai.
     * [unknownBase] = vi tri tuyet doi chua biet (chua hoc duoc
     * con tro luc mo o), cac truong la offset so voi diem bat
     * dau chua biet; echo khop se hoc duoc diem bat dau do.
     * fromEnd = -1 nghia dau cuoi vung chon cu chua biet.
     */
    private data class EchoExpectation(
        var fromStart: Int,
        var fromEnd: Int,
        var toStart: Int,
        var toEnd: Int,
        var unknownBase: Boolean = false,
        // Thuc thi bang phim cung (TYPE_NULL/fallback DEL/go
        // phim): editor co the echo tung buoc trung gian thay
        // vi mot chuyen doi duy nhat.
        var keyEventSequence: Boolean = false,
    )

    private val expectedEchoes = ArrayDeque<EchoExpectation>()

    /** Chuyen doi cua minh da bi bo qua/reset, echo tre den sau
     *  thi bo qua, khong de len trang thai moi. */
    private val staleEchoes = ArrayDeque<EchoExpectation>()

    /** Offset con tro so voi diem bat dau chua biet khi
     *  [expectedCursor] < 0 va da co sua doi gui di. */
    private var unknownCursorOffset: Int = 0

    /** Vung chon editor bao gan nhat (newSel cua echo truoc),
     *  de nhan dien chuoi echo trung gian lien mach cua phim
     *  cung: buoc sau co oldSel dung bang newSel buoc truoc,
     *  cham con tro that co oldSel la vi tri cuoi sau sua doi
     *  nen dut mach khi echo trung gian chua den het. */
    private var lastReportedStart: Int = -1
    private var lastReportedEnd: Int = -1

    /**
     * Danh dau sua doi vua gui duoc thuc thi bang phim cung
     * (TYPE_NULL hoac fallback khi commit/delete tra false):
     * echo tung buoc DEL/go phim trung gian se duoc chap nhan
     * khi lien mach oldSel, echo cuoi van khop chuyen doi day
     * du trong hang doi.
     */
    fun markLastEchoKeyEventSequence() {
        expectedEchoes.lastOrNull()?.keyEventSequence = true
    }

    /**
     * Mo rong ky vong echo cua sua doi vua gui thanh tung buoc
     * thuc thi bang phim cung: [surroundingDeleteCount] ky tu
     * xoa truoc vung chon bang deleteSurroundingText thanh cong
     * (vung chon truot lui), [deletePresses] lan phim DEL (lan
     * dau an tron vung chon neu co), roi go tung doan
     * [typedLengths] (phim dau thay vung chon neu con). Echo
     * tung buoc cua editor khop exact tung ky vong con; echo
     * gop old=dau hang doi -> new=cuoi van khop duong gop.
     * Buoc cuoi tinh ra khong dung dich ky vong thi giu nguyen
     * ky vong goc da danh dau chuoi phim cung.
     */
    fun expandLastEchoKeyEventSequence(
        deletePresses: Int,
        typedLengths: List<Int>,
        surroundingDeleteCount: Int = 0,
    ) {
        val last = expectedEchoes.lastOrNull() ?: return
        last.keyEventSequence = true
        var selStart = last.fromStart
        var selEnd = last.fromEnd
        val steps = mutableListOf<Pair<Int, Int>>()
        if (surroundingDeleteCount > 0) {
            val shift = if (last.unknownBase) {
                surroundingDeleteCount
            } else {
                minOf(surroundingDeleteCount, selStart)
            }
            selStart -= shift
            if (selEnd >= 0) selEnd -= shift
            steps.add(selStart to selEnd)
        }
        repeat(deletePresses) {
            if (selEnd > selStart) {
                selEnd = selStart
            } else {
                selStart -= 1
                if (!last.unknownBase) {
                    selStart = maxOf(0, selStart)
                }
                selEnd = selStart
            }
            steps.add(selStart to selEnd)
        }
        for (length in typedLengths) {
            selStart += length
            selEnd = selStart
            steps.add(selStart to selEnd)
        }
        if (steps.isEmpty() ||
            steps.last() != (last.toStart to last.toEnd)
        ) {
            return
        }
        expectedEchoes.removeLast()
        var fromStart = last.fromStart
        var fromEnd = last.fromEnd
        for ((toStart, toEnd) in steps) {
            expectedEchoes.addLast(
                EchoExpectation(
                    fromStart, fromEnd, toStart, toEnd,
                    unknownBase = last.unknownBase,
                    keyEventSequence = true,
                ),
            )
            fromStart = toStart
            fromEnd = toEnd
        }
        while (expectedEchoes.size > MAX_ECHO_QUEUE) {
            val dropped = expectedEchoes.removeFirst()
            if (!dropped.unknownBase) {
                staleEchoes.addLast(dropped)
            }
        }
        trimStale()
    }

    val hasSelectionRange: Boolean
        get() = selectionStart >= 0 && selectionEnd > selectionStart

    /** Vung chon tay that (khong phai duoi autocomplete). */
    val hasManualSelection: Boolean
        get() = hasSelectionRange && !autocompleteTail

    /** Do dai vung chon biet hien tai, 0 khi thu gon/chua biet. */
    val knownSelectionLength: Int
        get() = if (hasSelectionRange) {
            selectionEnd - selectionStart
        } else {
            0
        }

    private fun trimStale() {
        while (staleEchoes.size > MAX_ECHO_QUEUE) {
            staleEchoes.removeFirst()
        }
    }

    private fun pushEcho(expectation: EchoExpectation) {
        expectedEchoes.addLast(expectation)
        // Hang doi chi can chua echo chua khop; go dai khong echo
        // thi chuyen dau cu nhat sang stale: echo tre hon the den
        // sau se bi bo qua thay vi reset token dang go.
        while (expectedEchoes.size > MAX_ECHO_QUEUE) {
            val dropped = expectedEchoes.removeFirst()
            if (!dropped.unknownBase) staleEchoes.addLast(dropped)
        }
        trimStale()
    }

    /** Bo hang doi ky vong, giu chuyen doi tuyet doi lam stale. */
    private fun moveQueueToStale() {
        for (expectation in expectedEchoes) {
            if (!expectation.unknownBase) {
                staleEchoes.addLast(expectation)
            }
        }
        expectedEchoes.clear()
        trimStale()
    }

    private fun setTail(tail: String?) {
        committedTail = tail?.takeLast(TAIL_MAX)
    }

    /**
     * Ghi chuyen doi echo cho mot sua doi vua gui. [fromStart]/
     * [fromEnd] la vung chon du doan ngay truoc sua doi,
     * [toStart]/[toEnd] ngay sau. Vi tri tuyet doi chua biet
     * (toStart < 0) thi ghi offset so voi diem bat dau chua biet
     * qua [unknownFromStart]/[unknownFromEnd]/[unknownToStart]/
     * [unknownToEnd] va cap nhat [unknownCursorOffset].
     */
    private fun recordEcho(
        fromStart: Int,
        fromEnd: Int,
        toStart: Int,
        toEnd: Int,
        unknownFromStart: Int = unknownCursorOffset,
        unknownFromEnd: Int = unknownCursorOffset,
        unknownToStart: Int = unknownCursorOffset,
        unknownToEnd: Int = unknownCursorOffset,
    ) {
        if (toStart >= 0) {
            pushEcho(
                EchoExpectation(fromStart, fromEnd, toStart, toEnd),
            )
        } else {
            pushEcho(
                EchoExpectation(
                    unknownFromStart, unknownFromEnd,
                    unknownToStart, unknownToEnd,
                    unknownBase = true,
                ),
            )
            unknownCursorOffset = unknownToStart
        }
    }

    /** Vung chon du doan truoc sua doi: vung chon biet, khong
     *  thi con tro ky vong, khong nua thi -1. */
    private fun predictedFrom(): Pair<Int, Int> = when {
        selectionStart >= 0 -> selectionStart to selectionEnd
        expectedCursor >= 0 -> expectedCursor to expectedCursor
        else -> -1 to -1
    }

    /**
     * Dong bo display token trong editor thanh [newDisplay].
     * Display moi noi tiep display cu thi chi append phan duoi
     * (da so phim identity), nguoc lai thay toan bo display cu.
     * Commit thay duoi autocomplete dang boi den neu co.
     */
    fun syncTo(newDisplay: String): List<Op> {
        if (newDisplay == sentDisplay) return emptyList()
        val old = sentDisplay
        val selLen = knownSelectionLength
        val (fromStart, fromEnd) = predictedFrom()
        val ops: List<Op> = if (newDisplay.startsWith(old)) {
            listOf(
                Op.Append(
                    newDisplay.substring(old.length), selLen,
                ),
            )
        } else {
            listOf(Op.Replace(old.length, newDisplay, selLen))
        }
        val tail = committedTail
        if (tail != null) {
            setTail(
                if (old.isEmpty() || tail.endsWith(old)) {
                    tail.dropLast(old.length) + newDisplay
                } else {
                    null
                },
            )
        }
        val unknownFrom = unknownCursorOffset
        expectedCursor = when {
            expectedCursor >= 0 ->
                expectedCursor + newDisplay.length - old.length
            hasSelectionRange ->
                selectionStart - old.length + newDisplay.length
            selectionStart >= 0 && old.isEmpty() ->
                selectionStart + newDisplay.length
            else -> -1
        }
        sentDisplay = newDisplay
        autocompleteTail = false
        selectionStart = expectedCursor
        selectionEnd = expectedCursor
        recordEcho(
            fromStart, fromEnd, expectedCursor, expectedCursor,
            unknownFromStart = unknownFrom,
            unknownFromEnd = unknownFrom,
            unknownToStart =
                unknownFrom + newDisplay.length - old.length,
            unknownToEnd =
                unknownFrom + newDisplay.length - old.length,
        )
        return ops
    }

    /**
     * Chot token thanh dang cuoi [finalForm] (co the khac display,
     * vd office): dong bo editor thanh dang do roi quen token,
     * chu o lai trong editor nhu van ban thuong.
     */
    fun finalizeTo(finalForm: String): List<Op> {
        val ops = syncTo(finalForm)
        sentDisplay = ""
        return ops
    }

    /** Bo token khong sua editor (lech echo/doi o/gui tin).
     *  Echo tre cua token cu thanh stale, khong de trang thai. */
    fun abandonToken() {
        sentDisplay = ""
        autocompleteTail = false
        moveQueueToStale()
    }

    /**
     * Commit van ban bien (space/dau cau/so/ky tu) sau khi token
     * da chot. Vung chon tay/duoi autocomplete thi commit thay
     * vung chon do.
     */
    fun commitBoundary(text: String): List<Op> {
        if (text.isEmpty()) return emptyList()
        val selLen = knownSelectionLength
        val (fromStart, fromEnd) = predictedFrom()
        val unknownFrom = unknownCursorOffset
        expectedCursor = when {
            hasSelectionRange -> selectionStart + text.length
            expectedCursor >= 0 -> expectedCursor + text.length
            selectionStart >= 0 -> selectionEnd + text.length
            else -> -1
        }
        val tail = committedTail
        setTail(if (tail == null || hasManualSelection) {
            text
        } else {
            tail + text
        })
        selectionStart = expectedCursor
        selectionEnd = expectedCursor
        autocompleteTail = false
        recordEcho(
            fromStart, fromEnd, expectedCursor, expectedCursor,
            unknownFromStart = unknownFrom,
            unknownFromEnd = unknownFrom,
            unknownToStart = unknownFrom + text.length,
            unknownToEnd = unknownFrom + text.length,
        )
        return listOf(Op.Append(text, selLen))
    }

    /**
     * Bat dau token moi thay vung chon tay: display commit thay
     * dung vung chon, expectedCursor tinh tu dau vung chon.
     * Display rong thi xoa dung vung chon.
     */
    fun startTokenReplacingSelection(display: String): List<Op> {
        val start = selectionStart
        val selLen = knownSelectionLength
        val (fromStart, fromEnd) = predictedFrom()
        moveQueueToStale()
        sentDisplay = display
        expectedCursor = if (start >= 0) {
            start + display.length
        } else {
            -1
        }
        selectionStart = expectedCursor
        selectionEnd = expectedCursor
        autocompleteTail = false
        setTail(display)
        if (start < 0) {
            // Diem bat dau chua biet la dau vung chon bi thay.
            unknownCursorOffset = 0
            recordEcho(
                -1, -1, -1, -1,
                unknownFromStart = 0,
                unknownFromEnd = -1,
                unknownToStart = display.length,
                unknownToEnd = display.length,
            )
        } else {
            recordEcho(
                fromStart, fromEnd,
                expectedCursor, expectedCursor,
            )
        }
        return when {
            display.isNotEmpty() ->
                listOf(Op.Append(display, selLen))
            selLen > 0 -> listOf(Op.DeleteSelection(selLen))
            else -> emptyList()
        }
    }

    /** Xoa dung vung chon, token (neu co) bi bo. */
    fun deleteSelection(): List<Op> {
        val start = selectionStart
        val selLen = knownSelectionLength
        val (fromStart, fromEnd) = predictedFrom()
        abandonToken()
        expectedCursor = start
        selectionStart = start
        selectionEnd = start
        setTail("")
        if (start < 0) {
            unknownCursorOffset = 0
            recordEcho(
                -1, -1, -1, -1,
                unknownFromStart = 0,
                unknownFromEnd = -1,
                unknownToStart = 0,
                unknownToEnd = 0,
            )
        } else {
            recordEcho(fromStart, fromEnd, start, start)
        }
        return listOf(Op.DeleteSelection(selLen))
    }

    /**
     * Xoa [count] ky tu truoc con tro/vung chon khi token rong
     * (backspace xuyen bien, xoa tu, xoa khoang trang thua truoc
     * dau cau). Duoi autocomplete con boi den thi vung chon chi
     * truot lui [count], commit tiep theo thay duoi do; fallback
     * DEL xoa ca duoi + [count] ky tu (selectionLength trong op).
     */
    fun deleteBefore(count: Int): List<Op> {
        if (count <= 0) return emptyList()
        val selLen = knownSelectionLength
        val (fromStart, fromEnd) = predictedFrom()
        val unknownFrom = unknownCursorOffset
        shiftSelectionBefore(count)
        committedTail?.let { setTail(it.dropLast(count)) }
        recordEcho(
            fromStart, fromEnd, selectionStart, selectionEnd,
            unknownFromStart = unknownFrom,
            unknownFromEnd = unknownFrom,
            unknownToStart = unknownFrom - count,
            unknownToEnd = unknownFrom - count,
        )
        return listOf(Op.DeleteBefore(count, selLen))
    }

    /**
     * Truot vung chon/con tro lui [count] ky tu xoa truoc no,
     * giu nguyen do dai vung chon va co duoi autocomplete.
     * Chua biet vi tri thi chi offset chua biet truot lui.
     */
    private fun shiftSelectionBefore(count: Int) {
        when {
            hasSelectionRange -> {
                val shift = minOf(count, selectionStart)
                selectionStart -= shift
                selectionEnd -= shift
                expectedCursor = selectionStart
            }
            expectedCursor >= 0 -> {
                expectedCursor = maxOf(0, expectedCursor - count)
                selectionStart = expectedCursor
                selectionEnd = expectedCursor
            }
            selectionStart >= 0 -> {
                expectedCursor =
                    maxOf(0, selectionEnd - count)
                selectionStart = expectedCursor
                selectionEnd = expectedCursor
            }
            else -> {
                // unknownCursorOffset cap nhat o recordEcho.
            }
        }
    }

    /**
     * Nap lai chu truoc con tro vao token (them dau vao chu da
     * chot): caller da xoa [wordLength] ky tu do khoi editor,
     * display moi se append qua [syncTo]. Ghi chuyen doi echo
     * cua lan xoa do (ke ca duoi autocomplete truot lui) de echo
     * tre cua no khong reset token moi.
     */
    fun noteReadopted(wordLength: Int) {
        val (fromStart, fromEnd) = predictedFrom()
        val unknownFrom = unknownCursorOffset
        shiftSelectionBefore(wordLength)
        committedTail?.let { setTail(it.dropLast(wordLength)) }
        sentDisplay = ""
        recordEcho(
            fromStart, fromEnd, selectionStart, selectionEnd,
            unknownFromStart = unknownFrom,
            unknownFromEnd = unknownFrom,
            unknownToStart = unknownFrom - wordLength,
            unknownToEnd = unknownFrom - wordLength,
        )
    }

    /**
     * Commit ngoai duong go (dan clipboard/emoji/sticker/ky tu
     * phu/mat khau): token phai da chot truoc, caller thuc thi
     * Op.Append tuong ung ngay sau. [trackTail] false cho mat
     * khau/khong theo doi noi dung. Boi den tay thi duoi cu khong
     * con dung truoc con tro nua: duoi moi la chinh [text].
     */
    fun noteExternalCommit(text: String, trackTail: Boolean = true) {
        val manual = hasManualSelection
        val (fromStart, fromEnd) = predictedFrom()
        val unknownFrom = unknownCursorOffset
        sentDisplay = ""
        autocompleteTail = false
        expectedCursor = when {
            hasSelectionRange -> selectionStart + text.length
            expectedCursor >= 0 -> expectedCursor + text.length
            selectionStart >= 0 -> selectionEnd + text.length
            else -> -1
        }
        when {
            !trackTail -> setTail(null)
            manual || committedTail == null -> setTail(text)
            else -> setTail(committedTail + text)
        }
        selectionStart = expectedCursor
        selectionEnd = expectedCursor
        recordEcho(
            fromStart, fromEnd, expectedCursor, expectedCursor,
            unknownFromStart = unknownFrom,
            unknownFromEnd = unknownFrom,
            unknownToStart = unknownFrom + text.length,
            unknownToEnd = unknownFrom + text.length,
        )
    }

    /** Xoa ngoai duong go (hoan tac nhan giu, xoa emoji trigger). */
    fun noteExternalDelete(count: Int) {
        if (count <= 0) return
        val (fromStart, fromEnd) = predictedFrom()
        val unknownFrom = unknownCursorOffset
        shiftSelectionBefore(count)
        committedTail?.let { setTail(it.dropLast(count)) }
        recordEcho(
            fromStart, fromEnd, selectionStart, selectionEnd,
            unknownFromStart = unknownFrom,
            unknownFromEnd = unknownFrom,
            unknownToStart = unknownFrom - count,
            unknownToEnd = unknownFrom - count,
        )
    }

    /** Enter gui/tim/xuong dong bang phim: vi tri sau do chua biet. */
    fun noteEnterKey() {
        sentDisplay = ""
        autocompleteTail = false
        expectedCursor = -1
        selectionStart = -1
        selectionEnd = -1
        moveQueueToStale()
        unknownCursorOffset = 0
        setTail("")
    }

    /** Vuot spacebar doi con tro / mat InputConnection: vi tri
     *  moi chua biet, token bo, echo tre thanh stale. */
    fun noteCursorMoved() {
        sentDisplay = ""
        autocompleteTail = false
        expectedCursor = -1
        selectionStart = -1
        selectionEnd = -1
        moveQueueToStale()
        unknownCursorOffset = 0
        setTail("")
    }

    /** Doi o nhap: quen moi trang thai, khong sua editor cu/moi. */
    fun resetForFieldChange() {
        sentDisplay = ""
        autocompleteTail = false
        expectedCursor = -1
        selectionStart = -1
        selectionEnd = -1
        expectedEchoes.clear()
        staleEchoes.clear()
        unknownCursorOffset = 0
        lastReportedStart = -1
        lastReportedEnd = -1
        setTail("")
    }

    /** Chuyen doi khop dung mot ky vong trong hang doi. */
    private fun exactEchoIndex(
        oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int,
    ): Int {
        for ((index, e) in expectedEchoes.withIndex()) {
            val matches = if (e.unknownBase) {
                if (oldStart < 0) {
                    false
                } else {
                    val base = oldStart - e.fromStart
                    newStart == base + e.toStart &&
                        newEnd == base + e.toEnd &&
                        (e.fromEnd < 0 ||
                            oldEnd == base + e.fromEnd)
                }
            } else if (oldStart >= 0) {
                oldStart == e.fromStart &&
                    (e.fromEnd < 0 || oldEnd == e.fromEnd) &&
                    newStart == e.toStart && newEnd == e.toEnd
            } else {
                // Editor khong bao oldSel: chi con vi tri newSel
                // de khop, chuyen doi tuyet doi van khop duoc.
                newStart == e.toStart && newEnd == e.toEnd
            }
            if (matches) return index
        }
        return -1
    }

    /**
     * Echo gop: editor gop nhieu sua doi thanh mot thong bao
     * old = dau ky vong dau hang doi, new = cuoi mot ky vong
     * sau. Cham con tro/gui tin co old khac dau hang doi nen
     * khong khop du new trung mot echo cu.
     */
    private fun coalescedEchoIndex(
        oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int,
    ): Int {
        if (oldStart < 0 || expectedEchoes.size < 2) return -1
        val head = expectedEchoes.first()
        val base: Int
        if (head.unknownBase) {
            base = oldStart - head.fromStart
            if (head.fromEnd >= 0 &&
                oldEnd != base + head.fromEnd
            ) {
                return -1
            }
        } else {
            base = 0
            if (oldStart != head.fromStart ||
                (head.fromEnd >= 0 && oldEnd != head.fromEnd)
            ) {
                return -1
            }
        }
        for (index in 1 until expectedEchoes.size) {
            val e = expectedEchoes[index]
            val toStart = if (e.unknownBase) {
                base + e.toStart
            } else {
                e.toStart
            }
            val toEnd = if (e.unknownBase) {
                base + e.toEnd
            } else {
                e.toEnd
            }
            if (newStart == toStart && newEnd == toEnd) {
                return index
            }
        }
        return -1
    }

    /** Echo tre cua chuyen doi da bo qua: bo qua, giu trang thai. */
    private fun consumeStaleEcho(
        oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int,
    ): Boolean {
        if (oldStart < 0) return false
        val iterator = staleEchoes.iterator()
        while (iterator.hasNext()) {
            val e = iterator.next()
            if (oldStart == e.fromStart &&
                (e.fromEnd < 0 || oldEnd == e.fromEnd) &&
                newStart == e.toStart && newEnd == e.toEnd
            ) {
                iterator.remove()
                return true
            }
        }
        return false
    }

    /**
     * Khop echo o [index] trong hang doi: bo cac ky vong truoc
     * no sang stale (echo cua chung den sau se bi bo qua), hoc
     * diem bat dau tuyet doi neu ky vong dang o dang offset.
     * Con ky vong sau thi trang thai du doan sau sua doi moi
     * nhat giu nguyen, khong lui ve vi tri echo tre.
     */
    private fun consumeEcho(
        index: Int, learnedBase: Int?,
        newStart: Int, newEnd: Int,
    ) {
        // learnedBase: diem bat dau tuyet doi hoc duoc tu echo
        // khop dang offset (exact: old - from cua ky vong khop;
        // echo gop: old - from cua dau hang doi), null khi ky
        // vong da tuyet doi.
        repeat(index) {
            val skipped = expectedEchoes.removeFirst()
            if (!skipped.unknownBase) {
                staleEchoes.addLast(skipped)
            }
        }
        expectedEchoes.removeFirst()
        trimStale()
        if (learnedBase != null) {
            for (e in expectedEchoes) {
                if (e.unknownBase) {
                    e.fromStart += learnedBase
                    if (e.fromEnd >= 0) e.fromEnd += learnedBase
                    e.toStart += learnedBase
                    e.toEnd += learnedBase
                    e.unknownBase = false
                }
            }
            if (expectedCursor < 0) {
                expectedCursor = learnedBase + unknownCursorOffset
            }
            unknownCursorOffset = 0
            if (selectionStart < 0) {
                selectionStart = expectedCursor
                selectionEnd = expectedCursor
            }
        }
        if (expectedEchoes.isEmpty()) {
            selectionStart = newStart
            selectionEnd = newEnd
            if (newStart == newEnd) autocompleteTail = false
        }
    }

    /**
     * Echo trung gian cua sua doi thuc thi bang phim cung:
     * dau hang doi duoc danh dau keyEventSequence, oldSel lien
     * mach voi echo truoc (hoac dung dau vao cua ky vong cho
     * buoc dau), newSel nam trong pham vi sua doi. Khong rut
     * hang doi: echo cuoi khop chuyen doi day du moi rut.
     */
    private fun isKeyEventIntermediate(
        oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int,
    ): Boolean {
        val head = expectedEchoes.firstOrNull() ?: return false
        if (!head.keyEventSequence || oldStart < 0) return false
        val chained = oldStart == lastReportedStart &&
            oldEnd == lastReportedEnd
        val firstStep = !head.unknownBase &&
            oldStart == head.fromStart &&
            (head.fromEnd < 0 || oldEnd == head.fromEnd)
        if (!chained && !firstStep) return false
        if (!head.unknownBase) {
            val upper = maxOf(head.fromEnd, head.toEnd)
            if (newEnd > upper) return false
        }
        // Buoc DEL/go phim: thu gon vung chon, lui 1, tien
        // 1-2 (mot code point), hoac vung chon truot lui khi
        // deleteSurroundingText thanh cong truoc khi go phim.
        return when {
            newStart == newEnd && oldEnd > oldStart ->
                newStart == oldStart ||
                    newStart == oldStart + 1 ||
                    newStart == oldStart + 2
            newStart == newEnd ->
                newStart == oldStart - 1 ||
                    newStart == oldStart + 1 ||
                    newStart == oldStart + 2
            else ->
                newEnd - newStart == oldEnd - oldStart &&
                    newStart < oldStart
        }
    }

    /**
     * Phan loai echo onUpdateSelection theo chuyen doi
     * oldSel -> newSel. Khong bao gio sua text o day. Lech ky
     * vong thi reset token + duoi theo doi, con tro moi tro
     * thanh diem bat dau sach cho token tiep theo; echo tre cua
     * minh den sau reset khop stale va bi bo qua.
     */
    fun onSelection(
        oldStart: Int, oldEnd: Int,
        newStart: Int, newEnd: Int,
    ): SelectionVerdict {
        if (newStart < 0 || newEnd < newStart) {
            // Editor bao vi tri am (chua co vung chon): khong
            // ket luan, giu nguyen trang thai.
            return SelectionVerdict.OWN_ECHO
        }
        val exact = exactEchoIndex(oldStart, oldEnd, newStart, newEnd)
        if (exact >= 0) {
            val matched = expectedEchoes[exact]
            consumeEcho(
                exact,
                if (matched.unknownBase && oldStart >= 0) {
                    oldStart - matched.fromStart
                } else {
                    null
                },
                newStart, newEnd,
            )
            lastReportedStart = newStart
            lastReportedEnd = newEnd
            return SelectionVerdict.OWN_ECHO
        }
        val coalesced =
            coalescedEchoIndex(oldStart, oldEnd, newStart, newEnd)
        if (coalesced >= 0) {
            val head = expectedEchoes.first()
            consumeEcho(
                coalesced,
                if (head.unknownBase && oldStart >= 0) {
                    oldStart - head.fromStart
                } else {
                    null
                },
                newStart, newEnd,
            )
            lastReportedStart = newStart
            lastReportedEnd = newEnd
            return SelectionVerdict.OWN_ECHO
        }
        if (consumeStaleEcho(oldStart, oldEnd, newStart, newEnd)) {
            return SelectionVerdict.OWN_ECHO
        }
        // Echo buoc cuoi cua chuoi phim cung: oldSel lien mach
        // voi buoc trung gian truoc, newSel dung dich ky vong
        // dau hang doi thi rut ky vong do.
        val head = expectedEchoes.firstOrNull()
        if (head != null && head.keyEventSequence &&
            !head.unknownBase &&
            oldStart == lastReportedStart &&
            oldEnd == lastReportedEnd &&
            newStart == head.toStart && newEnd == head.toEnd
        ) {
            consumeEcho(0, null, newStart, newEnd)
            lastReportedStart = newStart
            lastReportedEnd = newEnd
            return SelectionVerdict.OWN_ECHO
        }
        if (isKeyEventIntermediate(
                oldStart, oldEnd, newStart, newEnd,
            )
        ) {
            lastReportedStart = newStart
            lastReportedEnd = newEnd
            return SelectionVerdict.OWN_ECHO
        }
        lastReportedStart = newStart
        lastReportedEnd = newEnd
        if (newStart == newEnd) {
            return when {
                // Echo trung lap khong doi vi tri o dung con tro
                // ky vong (bien doi cung do dai a -> a co dau).
                oldStart == newStart && oldEnd == newEnd &&
                    newStart == expectedCursor -> {
                    selectionStart = newStart
                    selectionEnd = newEnd
                    autocompleteTail = false
                    SelectionVerdict.OWN_ECHO
                }
                expectedEchoes.isEmpty() &&
                    newStart == expectedCursor -> {
                    selectionStart = newStart
                    selectionEnd = newEnd
                    autocompleteTail = false
                    SelectionVerdict.OWN_ECHO
                }
                expectedEchoes.isEmpty() && expectedCursor < 0 &&
                    sentDisplay.isEmpty() -> {
                    expectedCursor = newStart
                    selectionStart = newStart
                    selectionEnd = newEnd
                    autocompleteTail = false
                    unknownCursorOffset = 0
                    SelectionVerdict.LEARNED
                }
                else -> {
                    moveQueueToStale()
                    sentDisplay = ""
                    autocompleteTail = false
                    expectedCursor = newStart
                    selectionStart = newStart
                    selectionEnd = newEnd
                    unknownCursorOffset = 0
                    setTail("")
                    SelectionVerdict.MISMATCH_RESET
                }
            }
        }
        // Vung chon co do dai.
        if (newStart == selectionStart && newEnd == selectionEnd &&
            hasSelectionRange
        ) {
            // Echo trung lap dung vung chon dang biet.
            return SelectionVerdict.OWN_ECHO
        }
        // Trang thai trung gian truoc mot sua doi dang cho echo:
        // vung chon moi dung bang dau vao cua ky vong trong hang
        // doi ma oldSel khong phai trang thai du doan hien tai
        // thi la echo tre cua trang thai do, khong de len.
        val isQueuedFrom = expectedEchoes.any {
            !it.unknownBase && it.fromStart == newStart &&
                it.fromEnd == newEnd
        }
        if (isQueuedFrom &&
            !(oldStart == selectionStart && oldEnd == selectionEnd)
        ) {
            return SelectionVerdict.OWN_ECHO
        }
        return when {
            expectedCursor >= 0 && newStart == expectedCursor -> {
                selectionStart = newStart
                selectionEnd = newEnd
                autocompleteTail = true
                SelectionVerdict.AUTOCOMPLETE_TAIL
            }
            expectedCursor < 0 && sentDisplay.isNotEmpty() &&
                oldStart == newStart && oldEnd == oldStart -> {
                // Duoi autocomplete khi chua hoc vi tri tuyet doi:
                // dau duoi la con tro truoc khi editor chen duoi.
                val base = newStart - unknownCursorOffset
                for (e in expectedEchoes) {
                    if (e.unknownBase) {
                        e.fromStart += base
                        if (e.fromEnd >= 0) e.fromEnd += base
                        e.toStart += base
                        e.toEnd += base
                        e.unknownBase = false
                    }
                }
                expectedCursor = newStart
                selectionStart = newStart
                selectionEnd = newEnd
                autocompleteTail = true
                unknownCursorOffset = 0
                SelectionVerdict.AUTOCOMPLETE_TAIL
            }
            sentDisplay.isEmpty() -> {
                // Boi den van ban da chot: khong token de mat,
                // chi mat duoi theo doi + expectedCursor. Echo
                // tre cua sua doi truoc do thanh stale.
                moveQueueToStale()
                expectedCursor = -1
                selectionStart = newStart
                selectionEnd = newEnd
                autocompleteTail = false
                unknownCursorOffset = 0
                setTail("")
                SelectionVerdict.RANGE_KNOWN
            }
            else -> {
                moveQueueToStale()
                sentDisplay = ""
                expectedCursor = -1
                selectionStart = newStart
                selectionEnd = newEnd
                autocompleteTail = false
                unknownCursorOffset = 0
                setTail("")
                SelectionVerdict.MISMATCH_RESET
            }
        }
    }

    companion object {
        private const val TAIL_MAX = 64
        private const val MAX_ECHO_QUEUE = 64
    }
}
