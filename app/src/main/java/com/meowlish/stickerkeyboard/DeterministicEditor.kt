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
 * -1 = chua biet), hang doi echo ky vong, vung chon biet gan
 * nhat, va [committedTail] (duoi van ban ta da commit, cho
 * double-space/dau cau; mat hieu luc khi lech echo).
 * onUpdateSelection chi phan loai echo: khop ky vong thi giu,
 * duoi autocomplete (vung chon bat dau dung expectedCursor) thi
 * giu token, con lai la lech (cham con tro/gui tin/xoa sach/doi
 * o) thi reset token, tuyet doi khong sua text tai do.
 *
 * Logic thuan, khong import Android, harness JVM kiem duoc.
 * Service thuc thi [Op] qua InputConnection: Append =
 * commitText(text, 1) (thay vung chon neu co), Replace =
 * deleteSurroundingText(deleteCount, 0) + commitText(text, 1)
 * trong beginBatchEdit/endBatchEdit, DeleteBefore =
 * deleteSurroundingText(count, 0). Len h tra false thi gui phim
 * cung tuong ung (hop dong API: false = chua thuc hien), khong
 * doc lai van ban de doan.
 */
class DeterministicEditor {

    sealed class Op {
        /** commitText([text], 1): chen tai con tro, thay vung chon. */
        data class Append(val text: String) : Op()

        /** Xoa [deleteCount] ky tu truoc con tro roi commit [text]. */
        data class Replace(val deleteCount: Int, val text: String) : Op()

        /** Xoa [count] ky tu truoc con tro. */
        data class DeleteBefore(val count: Int) : Op()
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

    /** Vung chon biet gan nhat tu onUpdateSelection; -1 = chua biet. */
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

    private val expectedEchoes = ArrayDeque<Int>()

    val hasSelectionRange: Boolean
        get() = selectionStart >= 0 && selectionEnd > selectionStart

    /** Vung chon tay that (khong phai duoi autocomplete). */
    val hasManualSelection: Boolean
        get() = hasSelectionRange && !autocompleteTail

    private fun pushEcho() {
        if (expectedCursor >= 0) {
            expectedEchoes.addLast(expectedCursor)
            // Hang doi chi can chua echo chua khop; go dai khong
            // echo thi cat dau cu nhat, echo tre hon the coi nhu
            // lech va reset (an toan hon doan).
            while (expectedEchoes.size > MAX_ECHO_QUEUE) {
                expectedEchoes.removeFirst()
            }
        }
    }

    private fun setTail(tail: String?) {
        committedTail = tail?.takeLast(TAIL_MAX)
    }

    /**
     * Dong bo display token trong editor thanh [newDisplay].
     * Display moi noi tiep display cu thi chi append phan duoi
     * (da so phim identity), nguoc lai thay toan bo display cu.
     */
    fun syncTo(newDisplay: String): List<Op> {
        if (newDisplay == sentDisplay) return emptyList()
        val old = sentDisplay
        val ops: List<Op>
        if (newDisplay.startsWith(old)) {
            ops = listOf(Op.Append(newDisplay.substring(old.length)))
        } else {
            ops = listOf(Op.Replace(old.length, newDisplay))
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
        if (expectedCursor >= 0) {
            expectedCursor += newDisplay.length - old.length
        } else if (selectionStart >= 0 &&
            selectionStart == selectionEnd && old.isEmpty()
        ) {
            // Token bat dau tai con tro da biet (echo focus/space
            // truoc do), hoc expectedCursor ngay tu phim dau.
            expectedCursor = selectionEnd + newDisplay.length
        }
        sentDisplay = newDisplay
        autocompleteTail = false
        selectionStart = expectedCursor
        selectionEnd = expectedCursor
        pushEcho()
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

    /** Bo token khong sua editor (lech echo/doi o/gui tin). */
    fun abandonToken() {
        sentDisplay = ""
        autocompleteTail = false
        expectedEchoes.clear()
    }

    /**
     * Commit van ban bien (space/dau cau/so/ky tu) sau khi token
     * da chot. Vung chon tay thi commit thay vung chon do.
     */
    fun commitBoundary(text: String): List<Op> {
        if (text.isEmpty()) return emptyList()
        if (hasManualSelection) {
            expectedCursor = selectionStart + text.length
            setTail(text)
        } else {
            if (expectedCursor >= 0) {
                expectedCursor += text.length
            } else if (selectionStart >= 0 &&
                selectionStart == selectionEnd
            ) {
                expectedCursor = selectionEnd + text.length
            }
            committedTail?.let { setTail(it + text) }
        }
        selectionStart = expectedCursor
        selectionEnd = expectedCursor
        autocompleteTail = false
        pushEcho()
        return listOf(Op.Append(text))
    }

    /**
     * Bat dau token moi thay vung chon tay: display commit thay
     * dung vung chon, expectedCursor tinh tu dau vung chon.
     */
    fun startTokenReplacingSelection(display: String): List<Op> {
        val start = selectionStart
        sentDisplay = display
        expectedCursor = if (start >= 0) start + display.length else -1
        selectionStart = expectedCursor
        selectionEnd = expectedCursor
        autocompleteTail = false
        setTail(display)
        expectedEchoes.clear()
        pushEcho()
        return if (display.isEmpty()) {
            emptyList()
        } else {
            listOf(Op.Append(display))
        }
    }

    /** Xoa dung vung chon tay, token (neu co) bi bo. */
    fun deleteSelection(): List<Op> {
        val start = selectionStart
        abandonToken()
        expectedCursor = start
        selectionStart = start
        selectionEnd = start
        setTail("")
        pushEcho()
        return listOf(Op.Append(""))
    }

    /**
     * Xoa [count] ky tu truoc con tro khi token rong (backspace
     * xuyen bien, xoa tu, xoa khoang trang thua truoc dau cau).
     */
    fun deleteBefore(count: Int): List<Op> {
        if (count <= 0) return emptyList()
        if (expectedCursor >= 0) {
            expectedCursor = maxOf(0, expectedCursor - count)
        }
        committedTail?.let { setTail(it.dropLast(count)) }
        selectionStart = expectedCursor
        selectionEnd = expectedCursor
        autocompleteTail = false
        pushEcho()
        return listOf(Op.DeleteBefore(count))
    }

    /**
     * Nạp lai chu truoc con tro vao token (them dau vao chu da
     * chot): caller da xoa [wordLength] ky tu do khoi editor,
     * display moi se append qua [syncTo].
     */
    fun noteReadopted(wordLength: Int) {
        if (expectedCursor >= 0) {
            expectedCursor = maxOf(0, expectedCursor - wordLength)
        }
        committedTail?.let { setTail(it.dropLast(wordLength)) }
        sentDisplay = ""
        autocompleteTail = false
    }

    /**
     * Commit ngoai duong go (dan clipboard/emoji/sticker/ky tu
     * phu/mat khau): token phai da chot truoc. [trackTail] false
     * cho mat khau/khong theo doi noi dung.
     */
    fun noteExternalCommit(text: String, trackTail: Boolean = true) {
        sentDisplay = ""
        autocompleteTail = false
        expectedCursor = when {
            hasManualSelection -> selectionStart + text.length
            expectedCursor >= 0 -> expectedCursor + text.length
            selectionStart >= 0 && selectionStart == selectionEnd ->
                selectionEnd + text.length
            else -> -1
        }
        if (trackTail && committedTail != null &&
            !hasManualSelection
        ) {
            setTail(committedTail + text)
        } else if (!trackTail) {
            setTail(null)
        }
        selectionStart = expectedCursor
        selectionEnd = expectedCursor
        pushEcho()
    }

    /** Xoa ngoai duong go (hoan tac nhan giu, xoa emoji trigger). */
    fun noteExternalDelete(count: Int) {
        if (count <= 0) return
        if (expectedCursor >= 0) {
            expectedCursor = maxOf(0, expectedCursor - count)
        }
        committedTail?.let { setTail(it.dropLast(count)) }
        selectionStart = expectedCursor
        selectionEnd = expectedCursor
        pushEcho()
    }

    /** Enter gui/tim/xuong dong bang phim: vi tri sau do chua biet. */
    fun noteEnterKey() {
        sentDisplay = ""
        autocompleteTail = false
        expectedCursor = -1
        selectionStart = -1
        selectionEnd = -1
        expectedEchoes.clear()
        setTail("")
    }

    /** Vuot spacebar doi con tro: vi tri moi chua biet. */
    fun noteCursorMoved() {
        sentDisplay = ""
        autocompleteTail = false
        expectedCursor = -1
        selectionStart = -1
        selectionEnd = -1
        expectedEchoes.clear()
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
        setTail("")
    }

    /**
     * Phan loai echo onUpdateSelection. Khong bao gio sua text o
     * day. Lech ky vong thi reset token + duoi theo doi, con tro
     * moi tro thanh diem bat dau sach cho token tiep theo.
     */
    fun onSelection(newStart: Int, newEnd: Int): SelectionVerdict {
        if (newStart < 0 || newEnd < newStart) {
            // Editor bao vi tri am (chua co vung chon): khong
            // ket luan, giu nguyen trang thai.
            return SelectionVerdict.OWN_ECHO
        }
        if (newStart == newEnd) {
            val verdict = when {
                expectedCursor >= 0 &&
                    (newStart == expectedCursor ||
                        newStart in expectedEchoes) -> {
                    while (expectedEchoes.isNotEmpty() &&
                        expectedEchoes.first() != newStart
                    ) {
                        expectedEchoes.removeFirst()
                    }
                    if (expectedEchoes.isNotEmpty()) {
                        expectedEchoes.removeFirst()
                    }
                    SelectionVerdict.OWN_ECHO
                }
                expectedCursor < 0 -> {
                    expectedCursor = newStart
                    SelectionVerdict.LEARNED
                }
                else -> {
                    abandonToken()
                    expectedCursor = newStart
                    setTail("")
                    SelectionVerdict.MISMATCH_RESET
                }
            }
            selectionStart = newStart
            selectionEnd = newEnd
            autocompleteTail = false
            return verdict
        }
        // Vung chon co do dai.
        selectionStart = newStart
        selectionEnd = newEnd
        return when {
            expectedCursor >= 0 && newStart == expectedCursor -> {
                autocompleteTail = true
                SelectionVerdict.AUTOCOMPLETE_TAIL
            }
            sentDisplay.isEmpty() && expectedCursor < 0 -> {
                autocompleteTail = false
                SelectionVerdict.RANGE_KNOWN
            }
            sentDisplay.isEmpty() -> {
                // Boi den van ban da chot: khong token de mat,
                // chi mat duoi theo doi + expectedCursor.
                expectedCursor = -1
                autocompleteTail = false
                expectedEchoes.clear()
                setTail("")
                SelectionVerdict.RANGE_KNOWN
            }
            else -> {
                abandonToken()
                expectedCursor = -1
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
