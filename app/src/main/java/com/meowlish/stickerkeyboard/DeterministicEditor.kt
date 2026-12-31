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
 * Stale giu ca dang offset khi chua hoc vi tri tuyet doi (echo
 * stale dau tien hoc duoc diem bat dau, cac stale cung goc con
 * lai thanh tuyet doi) va khop ca composite cac buoc stale lien
 * tiep: sua doi phim cung bi tach thanh buoc le (DEL x2 + go
 * lai) nhung editor chi echo mot chuyen doi gop cho ca batch
 * (2,2 -> 4,4), hoac echo tung buoc ma buoc dau la trung gian
 * gop (commit tra false: xoa surrounding ve 0 roi go ky tu dau
 * echo 2 -> 1 = composite 2->0->1). Moi sua doi mang batch-id,
 * buoc expand cung batch: echo gop tieu thu tron batch thi buoc
 * trung gian khong day sang stale thanh residue nuot echo
 * clear/tap sau khi settled, composite stale ton trong bien
 * batch khong an mot phan de orphan. Batch bien doi cung do
 * dai co net no-op (phệ 3 -> 3): editor gop echo co the bo
 * han echo no-op, buoc expand con ton thanh residue sau khi
 * settled va composite mot phan cua no trung dung tap/clear
 * (3 -> 1 trung DEL 3 -> 2 -> 1). Transition dau tien trung
 * residue khong phan biet duoc echo per-key-step den tre
 * (tuoi bat ky) voi tap/clear settled bang selection+thoi
 * gian, nen quyet dinh reset bi tri hoan: vao trang thai
 * ambiguous cho chuoi step, chuoi hoan tat toi diem cuoi
 * batch thi la echo cua minh, giu token; phim ke den khi
 * chuoi chua hoan tat thi Service buffer phim ngan
 * ([AMBIGUOUS_RESIDUE_TIMEOUT_MS] tu step cuoi), chuoi hoan
 * tat trong cua buffer thi xu ly phim nhu bien doi tiep,
 * het timeout/chuoi dut thi coi tap/clear, reset token roi
 * xu ly phim da buffer tai vi tri tap. Danh doi: tap dung
 * vi tri trung residue roi go ngay thi phim dau tre toi da
 * timeout; echo giao do dang roi dung qua timeout thi bi
 * coi tap (khong phan biet duoc nua). Echo con pending
 * trong hang doi (ky vong khac residue, batch sau dang cho
 * echo) thi uu tien echo cua minh, chi residue cu kem bang
 * chung cau truc moi vao ambiguous thay vi reset ngay.
 * Vong 8 (corruption con lai o fallback echo tre): khop echo
 * phai ton trong FIFO va chuoi lien mach. Exact chi nhay qua
 * batch net no-op/cung batch/duoi residue/batch dau da toi
 * diem cuoi, composite chi an chuoi lien mach tu dau hang
 * doi va buoc trung gian batch dau thang dich batch sau,
 * echo gop tron batch dau thang exact step trung gian (an
 * exact de lai suffix orphan), tran hang doi tinh theo
 * batch nguyen ven thay vi step (trim cat giua batch lam
 * echo khop nham hai hang), chain thay the per-key-step chi
 * thua echo gop tron batch dau khi da co bang chung manh
 * editor echo gop ma chua co bang chung echo tung buoc.
 * Gui tin ghi ky vong echo
 * clear oldSel -> (0,0) vao stale dung FIFO sau echo go, echo
 * clear tre den sau phim dau tin moi bi bo qua khong reset
 * token moi. Ky vong phim cung khong
 * tach duoc thanh buoc le thi echo trung gian lien mach oldSel
 * nhu hang doi song. Service seed vi tri ban dau tu
 * EditorInfo.initialSelStart/End luc mo o khi co, stale offset
 * la duong du phong khi editor khong bao vi tri ban dau.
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

    /**
     * Dong ho mili-giay do Service cap (System.currentTimeMillis),
     * harness cap theo buoc mo phong. Chi dung de xet residue
     * cu khi echo con pending (vao ambiguous thay vi reset
     * ngay); tuoi khong con quyet dinh echo hay tap khi hang
     * doi da settled, chuoi step moi quyet dinh.
     */
    var nowMsProvider: () -> Long = { 0L }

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
     * [unknownBaseId] phan biet cac goc chua biet khac nhau
     * (mo o, gui tin, doi con tro): hoc duoc base cua goc nao
     * chi doi cac ky vong cung goc do thanh tuyet doi, khong
     * doi nham offset cua phien chua biet sau.
     * [batchId] gan moi sua doi gui di mot batch: buoc trung
     * gian expand cua cung batch mang cung id, echo gop tieu
     * thu tron batch thi cac buoc trung gian da nam trong
     * echo do, khong day sang stale thanh residue nuot echo
     * clear/tap sau khi settled. [clearToZero] la ky vong
     * echo xoa sach sau gui tin: dich tuyet doi (0,0) ke ca
     * khi dau vao con dang offset chua biet base.
     * [batchFromStart]/[batchFromEnd] -> [batchToStart]/
     * [batchToEnd] la chuyen doi net cua ca batch (buoc
     * expand nao cung mang cung net): batch bien doi cung
     * do dai co net no-op (3 -> 3), editor gop echo trong
     * batch edit co the khong bao onUpdateSelection cho
     * chuyen doi no-op do, buoc expand con ton thanh
     * residue du editor da settled. Composite mot phan cua
     * residue nhu vay chi hop le khi batch chua settled:
     * batch da bi batch sau thay the, da bi echo sau nhay
     * qua, hoac editor da lo bang chung echo gop/bo no-op
     * thi buoc con lai het hieu luc, tap/clear trung
     * chuyen doi phai reset token thay vi bi nuot.
     */
    private data class EchoExpectation(
        var fromStart: Int,
        var fromEnd: Int,
        var toStart: Int,
        var toEnd: Int,
        var unknownBase: Boolean = false,
        var unknownBaseId: Int = -1,
        // Thuc thi bang phim cung (TYPE_NULL/fallback DEL/go
        // phim): editor co the echo tung buoc trung gian thay
        // vi mot chuyen doi duy nhat.
        var keyEventSequence: Boolean = false,
        var batchId: Int = 0,
        var clearToZero: Boolean = false,
        var batchFromStart: Int = fromStart,
        var batchFromEnd: Int = fromEnd,
        var batchToStart: Int = toStart,
        var batchToEnd: Int = toEnd,
        var batchSentMs: Long = 0L,
    )

    private val expectedEchoes = ArrayDeque<EchoExpectation>()

    /** Chuyen doi cua minh da bi bo qua/reset, echo tre den sau
     *  thi bo qua, khong de len trang thai moi. */
    private val staleEchoes = ArrayDeque<EchoExpectation>()

    /** Offset con tro so voi diem bat dau chua biet khi
     *  [expectedCursor] < 0 va da co sua doi gui di. */
    private var unknownCursorOffset: Int = 0

    /** Goc chua biet hien tai va bo dem cap goc moi. */
    private var unknownBaseIdCounter: Int = 0
    private var currentUnknownBaseId: Int = 0

    /** Bo dem cap batch-id cho moi sua doi gui di. */
    private var batchIdCounter: Int = 0

    /**
     * Moc gui batch moi nhat theo [nowMsProvider], -1 khi chua
     * gui batch nao trong o hien tai. Cua tuoi tinh tu moc nay:
     * chuyen doi trung composite residue den trong cua tuoi la
     * echo tung buoc cua batch vua sinh, khong phai tap settled.
     */
    private var lastBatchSentMs: Long = -1L

    /**
     * Editor da lo bang chung echo gop trong batch edit /
     * bo echo no-op: mot batch no-op bi echo cua batch sau
     * nhay qua (echo cua no khong bao gio den rieng), hoac
     * mot echo gop tieu thu tron nhieu buoc/batch. Khi do
     * buoc expand con ton cua batch no-op da settled khong
     * con la echo trung gian dang cho nua: chuyen doi roi
     * khoi diem cuoi batch la tap/clear/boi den that.
     * Khong co bang chung nay thi composite mot phan cua
     * batch no-op moi nhat van duoc chap nhan la echo tung
     * buoc phim cung (editor echo per-op ngay sau phim).
     */
    private var coalescedOrDroppedNoOpEvidence: Boolean = false

    /**
     * Bang chung do hat echo cua editor trong o hien tai:
     * per-step khi echo an buoc trung gian cua batch dau,
     * coalesce manh khi echo tron batch ma chuyen doi khong
     * phai mot step exact nao (per-key-step khong sinh duoc
     * chuyen doi do). Dung phan biet chain thay the cua batch
     * truoc voi echo gop tron batch dau live trung chuyen
     * doi: editor echo gop thi chain thua, echo tung buoc thi
     * chain thang theo FIFO.
     */
    private var perStepEchoEvidence: Boolean = false
    private var strongCoalescedEchoEvidence: Boolean = false

    /**
     * Buoc con lai cua batch vua bi tieu thu tron theo bien
     * batch trong khi mot composite ngan hon cung khop cung
     * chuyen doi (echo buoc dau trung gian co newSel trung
     * dich cuoi batch): neu editor that ra echo tung buoc,
     * cac buoc tiep theo den dung thu tu nay va bi bo qua;
     * chuyen doi khac mach thi huy chuoi ngay.
     */
    private val consumedBatchStepChain =
        ArrayDeque<EchoExpectation>()

    /**
     * Ung vien chuoi step cua mot batch residue no-op:
     * [sequence] vi tri con tro tu diem cuoi batch xuong diem
     * sau nhat cua buoc xoa roi len lai diem cuoi (moi mode
     * fallback echo mot cach: DEL tung buoc, deleteSurrounding
     * nhay thang xuong day, go phim tung ky tu hoac commit
     * nhay thang len diem cuoi, composite gop nhieu buoc),
     * [progress] chi so vi tri hien tai trong chuoi.
     */
    private class AmbiguousCandidate(
        val batchId: Int,
        val sequence: List<Int>,
        var progress: Int,
    )

    /**
     * Trang thai ambiguous: transition trung residue composite
     * chua reset ngay, chua consume nhu echo. Cho chuoi step
     * tiep theo: hoan tat toi [endpoint] truoc khi het cua
     * buffer phim thi la echo, giu token; timeout/chuoi dut
     * thi la tap/clear tai [currentPos], reset token. Service
     * buffer phim khi trang thai nay con song, toi da
     * [AMBIGUOUS_RESIDUE_TIMEOUT_MS] tu step cuoi.
     */
    private class AmbiguousResidue(
        val endpoint: Int,
        var currentPos: Int,
        val candidates: MutableList<AmbiguousCandidate>,
        var lastStepMs: Long,
    )

    private var ambiguousResidue: AmbiguousResidue? = null

    /** Dang cho phan biet echo residue tre hay tap/clear. */
    val ambiguousResidueActive: Boolean
        get() = ambiguousResidue != null

    /**
     * Chuoi echo trung gian phim cung dang do dang trong
     * stale: ky vong dich, vi tri echo trung gian gan nhat
     * (oldSel cua buoc tiep theo phai lien mach dung vi tri
     * nay) va gioi han tren cua sua doi. Null/-1 khi khong co.
     */
    private var staleChainExpectation: EchoExpectation? = null
    private var staleChainStart: Int = -1
    private var staleChainEnd: Int = -1
    private var staleChainUpper: Int = -1

    /** Bat dau mot goc vi tri chua biet moi, offset ve 0. */
    private fun newUnknownBase() {
        currentUnknownBaseId = ++unknownBaseIdCounter
        unknownCursorOffset = 0
    }

    /**
     * Hoc diem bat dau tuyet doi [base] cua goc [baseId] tu
     * mot echo khop dang offset: moi ky vong song/stale cung
     * goc thanh tuyet doi. Goc hien tai thi con tro ky vong
     * cung thanh tuyet doi neu dang chua biet; goc cu (stale
     * sau reset) thi khong de len con tro/token hien tai.
     */
    private fun learnUnknownBase(base: Int, baseId: Int) {
        for (queue in listOf(expectedEchoes, staleEchoes)) {
            for (e in queue) {
                if (e.unknownBase && e.unknownBaseId == baseId) {
                    e.fromStart += base
                    if (e.fromEnd >= 0) e.fromEnd += base
                    e.batchFromStart += base
                    if (e.batchFromEnd >= 0) {
                        e.batchFromEnd += base
                    }
                    if (!e.clearToZero) {
                        e.toStart += base
                        e.toEnd += base
                        e.batchToStart += base
                        if (e.batchToEnd >= 0) {
                            e.batchToEnd += base
                        }
                    }
                    e.unknownBase = false
                    e.unknownBaseId = -1
                }
            }
        }
        if (baseId == currentUnknownBaseId &&
            expectedCursor < 0
        ) {
            expectedCursor = base + unknownCursorOffset
            if (selectionStart < 0) {
                selectionStart = expectedCursor
                selectionEnd = expectedCursor
            }
            // Con tro da biet: goc chua biet tiep theo (neu co)
            // la mot diem bat dau khac.
            newUnknownBase()
        }
    }

    /**
     * Seed vung chon ban dau luc mo o tu
     * EditorInfo.initialSelStart/End: biet vi tri tuyet doi
     * ngay tu dau thay vi cho echo dau tien hoc. Chi seed khi
     * chua co token/con tro/hang doi song (ngay sau reset doi
     * o), khong de len trang thai dang go khi restart cung o.
     */
    fun seedInitialSelection(start: Int, end: Int) {
        if (start < 0 || end < start) return
        if (sentDisplay.isNotEmpty() || expectedCursor >= 0 ||
            selectionStart >= 0 || expectedEchoes.isNotEmpty()
        ) {
            return
        }
        selectionStart = start
        selectionEnd = end
        expectedCursor = if (start == end) start else -1
        autocompleteTail = false
        newUnknownBase()
    }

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
                    unknownBaseId = last.unknownBaseId,
                    keyEventSequence = true,
                    batchId = last.batchId,
                    batchFromStart = last.batchFromStart,
                    batchFromEnd = last.batchFromEnd,
                    batchToStart = last.batchToStart,
                    batchToEnd = last.batchToEnd,
                    batchSentMs = last.batchSentMs,
                ),
            )
            fromStart = toStart
            fromEnd = toEnd
        }
        trimLiveQueueToStale()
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

    /**
     * Tran hang doi tinh theo batch, khong theo step: mot
     * batch fallback expand thanh O(do dai token) step, token
     * dai + echo tre vai phim da vuot tran step cu (64) va
     * trim cat giua batch, nua batch sang stale nua o live
     * khien echo khop nham hai hang va cascade mismatch.
     * Trim luon nguyen batch cu nhat.
     */
    private fun batchCount(
        queue: ArrayDeque<EchoExpectation>,
    ): Int {
        var count = 0
        var lastBatchId = Int.MIN_VALUE
        for (e in queue) {
            if (e.batchId != lastBatchId) {
                count++
                lastBatchId = e.batchId
            }
        }
        return count
    }

    private fun trimLiveQueueToStale() {
        while (batchCount(expectedEchoes) > MAX_ECHO_BATCHES) {
            val headBatchId = expectedEchoes.first().batchId
            while (expectedEchoes.isNotEmpty() &&
                expectedEchoes.first().batchId == headBatchId
            ) {
                staleEchoes.addLast(expectedEchoes.removeFirst())
            }
        }
        trimStale()
    }

    private fun trimStale() {
        while (batchCount(staleEchoes) > MAX_ECHO_BATCHES) {
            val headBatchId = staleEchoes.first().batchId
            while (staleEchoes.isNotEmpty() &&
                staleEchoes.first().batchId == headBatchId
            ) {
                staleEchoes.removeFirst()
            }
        }
        val chain = staleChainExpectation
        if (chain != null &&
            staleEchoes.none { it === chain }
        ) {
            staleChainExpectation = null
            staleChainStart = -1
            staleChainEnd = -1
            staleChainUpper = -1
        }
    }

    private fun pushEcho(expectation: EchoExpectation) {
        expectedEchoes.addLast(expectation)
        // Hang doi chi can chua echo chua khop; go dai khong echo
        // thi chuyen batch cu nhat sang stale nguyen batch: echo
        // tre hon the den sau se bi bo qua thay vi reset token.
        trimLiveQueueToStale()
    }

    /**
     * Bo hang doi ky vong, giu moi chuyen doi lam stale ke ca
     * dang offset chua biet base: echo tre cua minh sau reset
     * (gui tin/xoa sach/cham/boi den) van nhan dien duoc thay
     * vi gay MISMATCH_RESET len token moi.
     */
    private fun moveQueueToStale() {
        staleEchoes.addAll(expectedEchoes)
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
        // Batch moi gui di thay the quyet dinh ambiguous dang
        // cho (phim khong qua buffer): chuoi step cu den sau
        // khop hang doi/stale nhu echo thuong.
        ambiguousResidue = null
        val batchId = ++batchIdCounter
        val sentMs = nowMsProvider()
        lastBatchSentMs = sentMs
        if (toStart >= 0) {
            pushEcho(
                EchoExpectation(
                    fromStart, fromEnd, toStart, toEnd,
                    batchId = batchId,
                    batchSentMs = sentMs,
                ),
            )
        } else {
            pushEcho(
                EchoExpectation(
                    unknownFromStart, unknownFromEnd,
                    unknownToStart, unknownToEnd,
                    unknownBase = true,
                    unknownBaseId = currentUnknownBaseId,
                    batchId = batchId,
                    batchSentMs = sentMs,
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
        ambiguousResidue = null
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
            newUnknownBase()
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
            newUnknownBase()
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

    /**
     * Enter gui/tim bang phim/action: app thuong xoa sach o
     * sau do. Ghi ky vong echo clear oldSel -> (0,0) vao
     * stale, xep sau echo go truoc do dung FIFO: go nhanh
     * tin moi thi echo clear den sau phim dau tin moi van
     * nhan dien la echo cua minh va bi bo qua, khong reset
     * token moi (cook gui -> aa thanh aa thay vi a^). Chua
     * biet vi tri tuyet doi thi dau vao dang offset, dich
     * van tuyet doi (0,0). Vi tri sau do chua biet.
     */
    fun noteEnterKey() {
        val (fromStart, fromEnd) = predictedFrom()
        val unknownFrom = unknownCursorOffset
        val unknownBaseId = currentUnknownBaseId
        ambiguousResidue = null
        sentDisplay = ""
        autocompleteTail = false
        expectedCursor = -1
        selectionStart = -1
        selectionEnd = -1
        moveQueueToStale()
        val sentMs = nowMsProvider()
        lastBatchSentMs = sentMs
        staleEchoes.addLast(
            if (fromStart >= 0) {
                EchoExpectation(
                    fromStart, fromEnd, 0, 0,
                    batchId = ++batchIdCounter,
                    clearToZero = true,
                    batchSentMs = sentMs,
                )
            } else {
                EchoExpectation(
                    unknownFrom, unknownFrom, 0, 0,
                    unknownBase = true,
                    unknownBaseId = unknownBaseId,
                    batchId = ++batchIdCounter,
                    clearToZero = true,
                    batchSentMs = sentMs,
                )
            },
        )
        trimStale()
        newUnknownBase()
        setTail("")
    }

    /** Vuot spacebar doi con tro / mat InputConnection: vi tri
     *  moi chua biet, token bo, echo tre thanh stale. */
    fun noteCursorMoved() {
        ambiguousResidue = null
        sentDisplay = ""
        autocompleteTail = false
        expectedCursor = -1
        selectionStart = -1
        selectionEnd = -1
        moveQueueToStale()
        newUnknownBase()
        setTail("")
    }

    /** Doi o nhap: quen moi trang thai, khong sua editor cu/moi. */
    fun resetForFieldChange() {
        ambiguousResidue = null
        sentDisplay = ""
        autocompleteTail = false
        expectedCursor = -1
        selectionStart = -1
        selectionEnd = -1
        expectedEchoes.clear()
        staleEchoes.clear()
        consumedBatchStepChain.clear()
        staleChainExpectation = null
        staleChainStart = -1
        staleChainEnd = -1
        staleChainUpper = -1
        newUnknownBase()
        lastReportedStart = -1
        lastReportedEnd = -1
        lastBatchSentMs = -1L
        perStepEchoEvidence = false
        strongCoalescedEchoEvidence = false
        coalescedOrDroppedNoOpEvidence = false
        setTail("")
    }

    /**
     * Batch net no-op (ke ca clear 0 -> 0): echo cua no co
     * the bi editor bo han, nen ky vong con lai cua batch
     * nhu vay duoc phep nhay qua khi echo batch sau den.
     */
    private fun isDroppableBatch(e: EchoExpectation): Boolean =
        e.batchFromStart == e.batchToStart &&
            (e.batchFromEnd < 0 || e.batchToEnd < 0 ||
                e.batchFromEnd == e.batchToEnd)

    /**
     * Ky vong truoc [index] co duoc phep bo qua de khop echo
     * tai [index] khong: echo giao dung FIFO theo thu tu sua
     * doi, nen chi bo qua buoc cung batch voi ky vong khop
     * (composite trong batch), batch net no-op bi bo echo,
     * hoac duoi residue cua batch dau hang doi da tieu thu
     * mot phan (buoc con lai bat dau dung diem cuoi batch).
     * Khop exact mot buoc cua batch sau trong khi batch truoc
     * con cho echo la an expectation cua tu sau: echo that
     * cua batch truoc den sau se khop nham buoc batch ke tiep
     * va cascade mismatch-reset giua token (cook delete-retype
     * roi gaf thanh gaf, server/office/coffee hong tuong tu).
     */
    private fun canSkipBefore(
        queue: List<EchoExpectation>, index: Int,
    ): Boolean {
        if (index <= 0) return true
        val matched = queue[index]
        val head = queue[0]
        val headResidueSuffix =
            head.fromStart == head.batchToStart &&
                (head.batchToEnd < 0 ||
                    head.fromEnd == head.batchToEnd)
        // Echo bat dau dung diem cuoi batch dau va dung dau
        // batch khop: batch dau da xong (echo cua no da den
        // dang gop/chain trung chuyen doi, phan step con lai
        // la orphan), duoc bo qua nguyen batch dau. Khop buoc
        // trung gian cua batch sau (from khac batchFrom) thi
        // khong duoc bo qua nhu vay.
        val headEndpointReached =
            head.batchToStart == matched.batchFromStart &&
                (head.batchToEnd < 0 ||
                    matched.batchFromEnd < 0 ||
                    head.batchToEnd == matched.batchFromEnd) &&
                matched.fromStart == matched.batchFromStart &&
                (matched.batchFromEnd < 0 ||
                    matched.fromEnd == matched.batchFromEnd)
        for (i in 0 until index) {
            val e = queue[i]
            val skippable = e.batchId == matched.batchId ||
                isDroppableBatch(e) ||
                (headResidueSuffix && e.batchId == head.batchId) ||
                (headEndpointReached &&
                    e.batchId == head.batchId)
            if (!skippable) return false
        }
        return true
    }

    /** Chuyen doi khop dung mot ky vong trong hang doi. */
    private fun exactEchoIndex(
        oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int,
    ): Int {
        val queue = expectedEchoes.toList()
        for ((index, e) in queue.withIndex()) {
            val matches = if (e.unknownBase) {
                if (oldStart < 0) {
                    false
                } else {
                    val base = oldStart - e.fromStart
                    base >= 0 &&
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
            if (matches && canSkipBefore(queue, index)) {
                return index
            }
        }
        return -1
    }

    /**
     * Echo gop/composite: editor gop cac buoc lien tiep thanh
     * mot thong bao old = dau vao buoc dau hang doi, new = dau
     * ra mot buoc sau trong chuoi lien mach (buoc sau co
     * from dung to buoc truoc, cung goc offset). Chi xet chuoi
     * lien mach tu dau hang doi: new trung dich cua mot batch
     * sau khong lien mach, hoac trung dich batch sau trong khi
     * batch dau da co buoc trung gian trung dich do, thi echo
     * la buoc trung gian cua batch dau theo FIFO, khong duoc
     * an expectation cua batch sau (an nham thi echo that cua
     * batch dau/sau khop nham nhau va cascade mismatch-reset
     * giua token). Trong mot batch uu tien diem cuoi batch hon
     * buoc trung gian trung dich (echo gop tron batch), ghi
     * buoc trung gian lam ung vien thay the de caller ghi
     * chuoi buoc con lai phong editor echo tung buoc. Batch
     * dau net no-op (residue echo co the bi bo) thi uu tien
     * khop o batch sau hon buoc trung gian cua residue. Khong
     * khop trong batch dau thi khop dau tien o batch sau lien
     * mach la composite bat buoc (echo gop nhieu batch).
     * Tra cap (chi so tieu thu, chi so buoc trung gian cung
     * khop truoc do hoac -1).
     */
    private fun coalescedEchoMatch(
        oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int,
    ): Pair<Int, Int> {
        if (oldStart < 0 || expectedEchoes.isEmpty()) {
            return -1 to -1
        }
        val head = expectedEchoes.first()
        val base: Int
        if (head.unknownBase) {
            base = oldStart - head.fromStart
            if (base < 0) return -1 to -1
            if (head.fromEnd >= 0 &&
                oldEnd != base + head.fromEnd
            ) {
                return -1 to -1
            }
        } else {
            base = 0
            if (oldStart != head.fromStart ||
                (head.fromEnd >= 0 && oldEnd != head.fromEnd)
            ) {
                return -1 to -1
            }
        }
        val queue = expectedEchoes.toList()
        var partialIndex = -1
        var index = 0
        while (index < queue.size) {
            val batchId = queue[index].batchId
            var batchPartial = -1
            var batchEndMatch = -1
            while (index < queue.size &&
                queue[index].batchId == batchId
            ) {
                val e = queue[index]
                if (e.unknownBase != head.unknownBase ||
                    (e.unknownBase &&
                        e.unknownBaseId != head.unknownBaseId)
                ) {
                    return partialIndex to -1
                }
                if (index > 0) {
                    val prev = queue[index - 1]
                    val chained =
                        prev.toStart == e.fromStart &&
                            (e.fromEnd < 0 ||
                                prev.toEnd == e.fromEnd ||
                                // Duoi autocomplete: vung chon
                                // bat dau dung con tro truoc do.
                                (prev.toStart == prev.toEnd &&
                                    e.fromEnd > e.fromStart))
                    if (!chained) return partialIndex to -1
                }
                val toStart = when {
                    e.clearToZero -> 0
                    e.unknownBase -> base + e.toStart
                    else -> e.toStart
                }
                val toEnd = when {
                    e.clearToZero -> 0
                    e.unknownBase -> base + e.toEnd
                    else -> e.toEnd
                }
                if (newStart == toStart && newEnd == toEnd) {
                    val batchEnd =
                        index == queue.lastIndex ||
                            queue[index + 1].batchId != batchId
                    if (batchEnd) {
                        batchEndMatch = index
                    } else if (batchPartial < 0) {
                        batchPartial = index
                    }
                }
                index++
            }
            if (batchEndMatch >= 0) {
                return batchEndMatch to
                    if (partialIndex >= 0) {
                        partialIndex
                    } else {
                        batchPartial
                    }
            }
            if (batchPartial >= 0) {
                // Buoc trung gian cua batch dau luon thang khop
                // o batch sau ke ca khi batch dau la residue
                // no-op: cac batch giong het nhau lap lai
                // (dajaaaaa: residue 2->0->1->2 roi batch sau
                // cung vay) thi echo FIFO la cua batch dau,
                // an batch sau se cascade mismatch. Residue
                // that su bi bo echo thi echo batch sau khop
                // buoc residue nay, phan con lai thanh orphan
                // duoc composite bat buoc cua echo ke tiep don
                // sach, tap settled co ambiguous chan truoc.
                return batchPartial to partialIndex
            }
        }
        return partialIndex to -1
    }

    /** Mot buoc phim cung: DEL/go phim/truot vung chon. */
    private fun isHardKeyStep(
        oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int,
    ): Boolean = when {
        // Thu gon vung chon: DEL an tron vung chon, hoac phim
        // dau thay vung chon bang 1-2 ky tu (mot code point).
        newStart == newEnd && oldEnd > oldStart ->
            newStart == oldStart ||
                newStart == oldStart + 1 ||
                newStart == oldStart + 2
        // Con tro thu gon: lui 1 (DEL), tien 1-2 (go phim).
        newStart == newEnd ->
            newStart == oldStart - 1 ||
                newStart == oldStart + 1 ||
                newStart == oldStart + 2
        // Vung chon truot lui nguyen do dai khi
        // deleteSurroundingText thanh cong truoc khi go phim.
        else ->
            newEnd - newStart == oldEnd - oldStart &&
                newStart < oldStart
    }

    /**
     * Ghi cac buoc [steps] con lai cua batch vua tieu thu
     * tron theo bien batch (dang offset thi cong [base] de
     * thanh tuyet doi, dich clear giu (0,0)): echo tung buoc
     * den tiep dung thu tu se bi bo qua thay vi reset token.
     */
    private fun noteConsumedBatchSteps(
        steps: List<EchoExpectation>, base: Int,
    ) {
        consumedBatchStepChain.clear()
        for (e in steps) {
            val shift = if (e.unknownBase) base else 0
            consumedBatchStepChain.addLast(
                EchoExpectation(
                    e.fromStart + shift,
                    if (e.fromEnd >= 0) e.fromEnd + shift else -1,
                    if (e.clearToZero) 0 else e.toStart + shift,
                    if (e.clearToZero) 0 else e.toEnd + shift,
                    batchId = e.batchId,
                    clearToZero = e.clearToZero,
                    batchFromStart = e.batchFromStart + shift,
                    batchFromEnd = if (e.batchFromEnd >= 0) {
                        e.batchFromEnd + shift
                    } else {
                        -1
                    },
                    batchToStart = if (e.clearToZero) {
                        0
                    } else {
                        e.batchToStart + shift
                    },
                    batchToEnd = if (e.clearToZero) {
                        0
                    } else if (e.batchToEnd >= 0) {
                        e.batchToEnd + shift
                    } else {
                        -1
                    },
                    batchSentMs = e.batchSentMs,
                ),
            )
        }
    }

    private fun clearStaleChain() {
        staleChainExpectation = null
        staleChainStart = -1
        staleChainEnd = -1
        staleChainUpper = -1
    }

    /** Batch bien doi cung do dai: net vung chon khong doi. */
    private fun isNoOpBatch(e: EchoExpectation): Boolean =
        !e.clearToZero &&
            e.batchFromStart == e.batchToStart &&
            (e.batchFromEnd < 0 || e.batchToEnd < 0 ||
                e.batchFromEnd == e.batchToEnd)

    /** Diem cuoi net cua batch la con tro thu gon [pos]. */
    private fun batchEndsAt(
        e: EchoExpectation, pos: Int,
    ): Boolean =
        e.batchToStart == pos &&
            (e.batchToEnd == pos || e.batchToEnd < 0)

    /**
     * Cac batch con lai trong [queue] ma chuyen doi trung
     * composite prefix cua chung: oldSel la dau vao buoc dau
     * con lai cua batch, newSel la dau ra mot buoc sau do
     * trong cung batch. [predicate] loc batch xet (residue
     * no-op ket thuc tai con tro ky vong, hoac batch stale
     * khac). Tra buoc dau cua moi batch trung de caller xet
     * tuoi batch (batchSentMs) va trang thai hang doi.
     */
    private fun batchPrefixMatches(
        queue: ArrayDeque<EchoExpectation>,
        oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int,
        predicate: (EchoExpectation) -> Boolean,
    ): List<EchoExpectation> {
        val list = queue.toList()
        val matches = mutableListOf<EchoExpectation>()
        for (i in list.indices) {
            if (i > 0 && list[i - 1].batchId == list[i].batchId) {
                continue
            }
            val first = list[i]
            if (!predicate(first)) continue
            val base: Int
            if (first.unknownBase) {
                base = oldStart - first.fromStart
                if (base < 0) continue
                if (first.fromEnd >= 0 &&
                    oldEnd != base + first.fromEnd
                ) {
                    continue
                }
            } else {
                base = 0
                if (oldStart != first.fromStart ||
                    (first.fromEnd >= 0 && oldEnd != first.fromEnd)
                ) {
                    continue
                }
            }
            for (j in i until list.size) {
                val e = list[j]
                if (e.batchId != first.batchId) break
                if (j > i) {
                    val prev = list[j - 1]
                    if (prev.toStart != e.fromStart ||
                        (e.fromEnd >= 0 && prev.toEnd != e.fromEnd)
                    ) {
                        break
                    }
                }
                val toStart = when {
                    e.clearToZero -> 0
                    e.unknownBase -> base + e.toStart
                    else -> e.toStart
                }
                val toEnd = when {
                    e.clearToZero -> 0
                    e.unknownBase -> base + e.toEnd
                    else -> e.toEnd
                }
                if (newStart == toStart && newEnd == toEnd) {
                    matches.add(first)
                    break
                }
            }
        }
        return matches
    }

    /**
     * Nhan dien transition trung residue composite de tri
     * hoan quyet dinh reset (ambiguous), thay vi het hieu
     * luc residue/reset ngay theo tuoi nhu truoc: echo
     * per-key-step den tre hon cua tuoi cu (pheej dung, echo
     * 3 -> 2 -> 1 -> 0 -> 3 tuoi 101ms tro len) trung het
     * tap settled o transition dau, chi chuoi step tiep theo
     * moi phan biet duoc. Dieu kien vao ambiguous:
     *
     * - Con tro ky vong la diem cuoi mot batch residue no-op
     *   (song hoac stale), transition roi khoi diem cuoi toi
     *   mot vi tri trung gian trong chuoi step kha thi cua
     *   batch (xuong diem sau nhat cua buoc xoa roi len lai
     *   diem cuoi; moi mode fallback/composite gop deu nam
     *   trong chuoi nay duoi dang nhay qua buoc).
     * - Hang doi song settled that (rong hoac chi con
     *   residue): vao ambiguous bat ke tuoi batch/token da
     *   bien doi truoc hay chua. Echo chuoi hoan tat thi giu
     *   token de bien doi tiep (pheej + s = phế o tuoi
     *   101/150/300/1000ms nhu nhau); tap/clear thi khong co
     *   chuoi, phim ke bi buffer toi timeout roi reset xu ly
     *   tai vi tri tap (residue tap W=0 van dung, chi tre
     *   phim dau toi da timeout).
     * - Echo con pending trong hang doi song: uu tien echo
     *   cua minh nhu cu, chi residue qua tuoi settled lon
     *   kem bang chung cau truc (echo gop/bo no-op, residue
     *   nam sau echo pending, nhieu batch residue, residue
     *   stale) moi vao ambiguous thay vi reset ngay; chuoi
     *   hoan tat van cuu token khi go chen echo tre.
     * - Transition trung echo stale/exact cua batch khac
     *   (khong phai residue) thi la echo cua minh, khong vao
     *   ambiguous.
     *
     * Tra trang thai ambiguous de caller ghi nhan, null khi
     * transition khong trung residue hoac uu tien echo.
     */
    private fun detectAmbiguousResidue(
        oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int,
    ): AmbiguousResidue? {
        if (sentDisplay.isEmpty() || expectedCursor < 0 ||
            oldStart != expectedCursor || oldEnd != expectedCursor ||
            newStart != newEnd || newStart == oldStart
        ) {
            return null
        }
        val isResidue: (EchoExpectation) -> Boolean = {
            isNoOpBatch(it) && batchEndsAt(it, expectedCursor) &&
                !it.unknownBase
        }
        val liveResidue = expectedEchoes.filter(isResidue)
        val staleResidue = staleEchoes.filter(isResidue)
        if (liveResidue.isEmpty() && staleResidue.isEmpty()) {
            return null
        }
        // Echo that cua batch khac trung transition nay thi
        // van la echo cua minh, khong phai tap/clear.
        val staleOwnEcho = batchPrefixMatches(
            staleEchoes, oldStart, oldEnd, newStart, newEnd,
        ) { !isResidue(it) }.isNotEmpty()
        if (staleOwnEcho) return null
        val exact = exactEchoIndex(
            oldStart, oldEnd, newStart, newEnd,
        )
        if (exact >= 0 && !isResidue(expectedEchoes[exact])) {
            return null
        }
        // Ung vien chuoi step theo tung batch residue.
        val candidates = mutableListOf<AmbiguousCandidate>()
        val residueBatches = (liveResidue + staleResidue)
            .groupBy { it.batchId }
        for ((batchId, steps) in residueBatches) {
            val deepest = steps.minOf {
                minOf(it.fromStart, it.toStart)
            }
            if (deepest >= expectedCursor ||
                newStart < deepest
            ) {
                continue
            }
            val sequence = (expectedCursor downTo deepest) +
                ((deepest + 1)..expectedCursor)
            val progress = sequence.indexOf(newStart)
            if (progress <= 0 ||
                progress >= sequence.lastIndex
            ) {
                continue
            }
            candidates.add(
                AmbiguousCandidate(batchId, sequence, progress),
            )
        }
        if (candidates.isEmpty()) return null
        val settledQueue = expectedEchoes.isEmpty() ||
            liveResidue.size == expectedEchoes.size
        if (!settledQueue) {
            val nowMs = nowMsProvider()
            val matchingAgeMs = (liveResidue + staleResidue)
                .filter { e ->
                    candidates.any { it.batchId == e.batchId }
                }
                .minOf { nowMs - it.batchSentMs }
            val firstResidueIndex =
                expectedEchoes.indexOfFirst(isResidue)
            val strongEvidence =
                coalescedOrDroppedNoOpEvidence ||
                    staleResidue.isNotEmpty() ||
                    firstResidueIndex > 0 ||
                    residueBatches.size >= 2
            if (!strongEvidence ||
                matchingAgeMs <= SETTLED_RESIDUE_MS
            ) {
                return null
            }
        }
        return AmbiguousResidue(
            endpoint = expectedCursor,
            currentPos = newStart,
            candidates = candidates,
            lastStepMs = nowMsProvider(),
        )
    }

    /**
     * Chuoi step ambiguous hoan tat toi diem cuoi batch: la
     * echo cua minh, rut residue batch do khoi hang doi/stale,
     * giu token + con tro ky vong de bien doi tiep.
     */
    private fun confirmAmbiguousEcho(
        candidate: AmbiguousCandidate,
    ) {
        ambiguousResidue = null
        expectedEchoes.removeAll { it.batchId == candidate.batchId }
        staleEchoes.removeAll { it.batchId == candidate.batchId }
        consumedBatchStepChain.removeAll {
            it.batchId == candidate.batchId
        }
        selectionStart = expectedCursor
        selectionEnd = expectedCursor
        autocompleteTail = false
    }

    /**
     * Ambiguous ket thuc la tap/clear ngoai (timeout buffer
     * phim, hoac transition tiep theo dut chuoi): reset token
     * tai vi tri hien tai cua chuoi, residue/echo dang cho
     * sang stale de chuoi echo that den sau van bi nuot,
     * khong de len token moi. Tra true khi co ambiguous.
     * Service goi khi het [AMBIGUOUS_RESIDUE_TIMEOUT_MS] tu
     * step cuoi ma chuoi chua hoan tat, roi reset mo hinh raw
     * token va flush phim da buffer tai vi tri tap.
     */
    fun expireAmbiguousResidue(): Boolean {
        val ambiguous = ambiguousResidue ?: return false
        ambiguousResidue = null
        moveQueueToStale()
        sentDisplay = ""
        autocompleteTail = false
        expectedCursor = ambiguous.currentPos
        selectionStart = ambiguous.currentPos
        selectionEnd = ambiguous.currentPos
        newUnknownBase()
        setTail("")
        return true
    }

    /**
     * Echo tre cua chuyen doi da bo qua/reset: bo qua, giu
     * trang thai/token moi. Ba dang khop, theo thu tu:
     * 1. Composite cac buoc stale lien tiep (gom exact mot
     *    buoc): oldSel = dau vao buoc dau, newSel = dau ra
     *    buoc cuoi, cac buoc lien mach to = from buoc sau va
     *    cung dang tuyet doi/offset cung goc. Editor echo mot
     *    chuyen doi gop cho ca batch phim cung da tach buoc
     *    le (2,2 -> 4,4 qua DEL,DEL,go lai) va buoc trung
     *    gian gop cua commit tra false (2 -> 1 qua xoa
     *    surrounding 2->0 roi go ky tu dau 0->1) deu khop
     *    dang nay; chi exact tung buoc thi lech va reset oan
     *    token moi (aa thay vi a^). Dang offset thi base suy
     *    tu oldSel - from buoc dau, khop xong hoc base do
     *    cho cac stale cung goc con lai. Composite ton trong
     *    bien batch: chi bat dau o buoc dau con lai cua mot
     *    batch va uu tien ket thuc o cuoi batch (tieu thu
     *    tron batch, ke ca nhieu batch lien tiep va ky vong
     *    clear sau gui tin), khong an mot phan batch de
     *    orphan cac buoc con lai thanh residue nuot echo
     *    clear/tap sau nay; khong co diem cuoi batch nao
     *    khop thi moi an mot phan (echo tung buoc/gop mot
     *    phan, cac buoc sau echo tiep theo FIFO).
     * 2. Chuoi trung gian phim cung dang do dang: oldSel
     *    lien mach buoc trung gian truoc, newSel la buoc
     *    phim cung tiep theo trong pham vi sua doi, hoac
     *    dung dich ky vong thi rut ky vong do.
     * 3. Buoc trung gian dau tien cua mot ky vong phim cung
     *    chua tach buoc le (expand khong toi dich): oldSel
     *    dung dau vao ky vong, newSel mot buoc phim cung
     *    trong pham vi sua doi.
     * Cham con tro that trung dung mot chuyen doi stale
     * composite la khong phan biet duoc voi echo tre cua
     * chinh minh bang oldSel/newSel; uu tien echo cua minh
     * nhu hang doi song, neu khong moi echo gop tre sau
     * reset deu pha token dang go.
     */
    private fun consumeStaleEcho(
        oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int,
    ): Boolean {
        if (oldStart < 0) return false
        // Buoc con lai cua batch vua tieu thu tron theo bien
        // batch: echo tung buoc den dung thu tu thi bo qua,
        // dut mach thi huy chuoi va xet echo nay binh thuong.
        val stepChainHead = consumedBatchStepChain.firstOrNull()
        if (stepChainHead != null) {
            if (oldStart == stepChainHead.fromStart &&
                (stepChainHead.fromEnd < 0 ||
                    oldEnd == stepChainHead.fromEnd) &&
                newStart == stepChainHead.toStart &&
                newEnd == stepChainHead.toEnd
            ) {
                consumedBatchStepChain.removeFirst()
                return true
            }
            consumedBatchStepChain.clear()
        }
        if (staleEchoes.isEmpty()) return false
        val stale = staleEchoes.toList()
        // Ung vien composite theo hang: tron batch (ket thuc
        // o bien batch) truoc, exact mot buoc, roi composite
        // mot phan batch. Echo clear giao ngay sau gui tin
        // khop tron ky vong clear don le, khong duoc composite
        // an ngang tu batch go toi clear nuot ky vong go chua
        // giao echo; trong cung hang tron batch lay span ngan
        // nhat de ky vong clear thang span go+clear.
        data class Candidate(
            val start: Int,
            val end: Int,
            val base: Int,
            val partialEnd: Int,
        )
        var whole: Candidate? = null
        var exactStep: Candidate? = null
        var partial: Candidate? = null
        for (i in stale.indices) {
            // Chi bat dau composite o buoc dau con lai cua
            // mot batch: buoc giua batch chi den sau khi cac
            // buoc truoc cung batch da duoc tieu thu.
            if (i > 0 &&
                stale[i - 1].batchId == stale[i].batchId
            ) {
                continue
            }
            val first = stale[i]
            val base: Int
            if (first.unknownBase) {
                base = oldStart - first.fromStart
                if (base < 0) continue
                if (first.fromEnd >= 0 &&
                    oldEnd != base + first.fromEnd
                ) {
                    continue
                }
            } else {
                base = 0
                if (oldStart != first.fromStart ||
                    (first.fromEnd >= 0 &&
                        oldEnd != first.fromEnd)
                ) {
                    continue
                }
            }
            var partialMatch = -1
            for (j in i until stale.size) {
                val e = stale[j]
                if (e.unknownBase != first.unknownBase ||
                    (e.unknownBase &&
                        e.unknownBaseId != first.unknownBaseId)
                ) {
                    break
                }
                if (j > i) {
                    val prev = stale[j - 1]
                    if (prev.toStart != e.fromStart ||
                        (e.fromEnd >= 0 &&
                            prev.toEnd != e.fromEnd)
                    ) {
                        break
                    }
                }
                val toStart = when {
                    e.clearToZero -> 0
                    e.unknownBase -> base + e.toStart
                    else -> e.toStart
                }
                val toEnd = when {
                    e.clearToZero -> 0
                    e.unknownBase -> base + e.toEnd
                    else -> e.toEnd
                }
                if (newStart != toStart || newEnd != toEnd) {
                    continue
                }
                val batchEnd = j == stale.lastIndex ||
                    stale[j + 1].batchId != e.batchId
                when {
                    batchEnd -> {
                        val candidate = Candidate(
                            i, j, base, partialMatch,
                        )
                        val current = whole
                        if (current == null ||
                            candidate.end - candidate.start <
                            current.end - current.start
                        ) {
                            whole = candidate
                        }
                        break
                    }
                    j == i -> {
                        if (exactStep == null) {
                            exactStep = Candidate(i, j, base, -1)
                        }
                        if (partialMatch < 0) partialMatch = j
                    }
                    else -> {
                        if (partialMatch < 0) partialMatch = j
                    }
                }
            }
            if (partialMatch > i && partial == null) {
                partial = Candidate(i, partialMatch, base, -1)
            }
        }
        val chosen = whole ?: exactStep ?: partial
        if (chosen != null) {
            if (whole != null && chosen.end > chosen.start &&
                exactStep == null && partial == null
            ) {
                // Echo gop tron batch trong mot thong bao, va
                // khong co exact/partial ngan hon cung trung
                // chuyen doi (composite qua batch clear trung
                // buoc per-op 1 -> 0 khong phai bang chung).
                coalescedOrDroppedNoOpEvidence = true
                strongCoalescedEchoEvidence = true
            }
            if (whole == null) {
                perStepEchoEvidence = true
            }
            if (whole != null && chosen.partialEnd >= 0) {
                // Cung chuyen doi vua khop mot phan batch vua
                // khop tron batch: tieu thu tron, ghi buoc
                // con lai phong editor echo tung buoc.
                noteConsumedBatchSteps(
                    stale.subList(
                        chosen.partialEnd + 1, chosen.end + 1,
                    ),
                    chosen.base,
                )
            }
            val remaining = stale.filterIndexed {
                index, _ -> index !in chosen.start..chosen.end
            }
            staleEchoes.clear()
            staleEchoes.addAll(remaining)
            val chain = staleChainExpectation
            if (chain != null &&
                remaining.none { it === chain }
            ) {
                clearStaleChain()
            }
            val first = stale[chosen.start]
            if (first.unknownBase) {
                learnUnknownBase(
                    chosen.base, first.unknownBaseId,
                )
            }
            return true
        }
        val chain = staleChainExpectation
        if (chain != null &&
            oldStart == staleChainStart &&
            oldEnd == staleChainEnd
        ) {
            if (newStart == chain.toStart &&
                newEnd == chain.toEnd
            ) {
                val remaining =
                    staleEchoes.filterNot { it === chain }
                staleEchoes.clear()
                staleEchoes.addAll(remaining)
                clearStaleChain()
                return true
            }
            if (newEnd <= staleChainUpper &&
                isHardKeyStep(
                    oldStart, oldEnd, newStart, newEnd,
                )
            ) {
                staleChainStart = newStart
                staleChainEnd = newEnd
                return true
            }
        }
        for ((index, e) in stale.withIndex()) {
            if (!e.keyEventSequence) continue
            if (index > 0 &&
                stale[index - 1].batchId == e.batchId
            ) {
                continue
            }
            val base: Int
            if (e.unknownBase) {
                base = oldStart - e.fromStart
                if (base < 0) continue
                if (e.fromEnd >= 0 &&
                    oldEnd != base + e.fromEnd
                ) {
                    continue
                }
            } else {
                base = 0
                if (oldStart != e.fromStart ||
                    (e.fromEnd >= 0 && oldEnd != e.fromEnd)
                ) {
                    continue
                }
            }
            val upper = base + maxOf(e.fromEnd, e.toEnd)
            if (newEnd > upper ||
                !isHardKeyStep(
                    oldStart, oldEnd, newStart, newEnd,
                )
            ) {
                continue
            }
            if (e.unknownBase) {
                // Hoc base truoc de dich chuoi thanh tuyet doi.
                learnUnknownBase(base, e.unknownBaseId)
            }
            staleChainExpectation = e
            staleChainStart = newStart
            staleChainEnd = newEnd
            staleChainUpper = upper
            return true
        }
        return false
    }

    /**
     * Khop echo o [index] trong hang doi: ky vong truoc no
     * thuoc batch khac sang stale (echo cua chung den sau se
     * bi bo qua), tru batch no-op bi nhay qua: echo cua batch
     * sau den ma echo no-op rieng khong den truoc do la bang
     * chung editor gop/bo echo no-op, buoc con lai cua batch
     * do da settled va het hieu luc, day sang stale se thanh
     * residue nuot echo clear/tap sau nay. Buoc trung gian
     * cung batch voi ky vong khop thi bo han vi echo gop/
     * echo cuoi batch da tieu thu tron batch do. Hoc diem bat dau
     * tuyet doi neu ky vong dang o dang offset. Con ky vong
     * sau thi trang thai du doan sau sua doi moi nhat giu
     * nguyen, khong lui ve vi tri echo tre.
     */
    private fun consumeEcho(
        index: Int, learnedBase: Int?, learnedBaseId: Int,
        newStart: Int, newEnd: Int,
        dropSkipped: Boolean = false,
    ) {
        // learnedBase: diem bat dau tuyet doi hoc duoc tu echo
        // khop dang offset (exact: old - from cua ky vong khop;
        // echo gop: old - from cua dau hang doi), null khi ky
        // vong da tuyet doi. Ky vong bi bo qua truoc ky vong
        // khop sang stale ke ca dang offset, echo tre cua chung
        // den sau van nhan dien duoc, tru buoc trung gian cung
        // batch da nam trong echo khop nay.
        val matched = expectedEchoes[index]
        val matchedBatchId = matched.batchId
        repeat(index) {
            val skipped = expectedEchoes.removeFirst()
            if (skipped.batchId != matchedBatchId) {
                // Chi het hieu luc batch no-op bi nhay qua khi
                // diem cuoi cua no dung la diem dau batch sau
                // da echo (tiê 3 -> 3 bi tiên 3 -> 4 nhay qua):
                // echo no-op rieng khong den truoc echo sau la
                // bang chung editor gop/bo no-op. Batch no-op
                // khac bi nhay qua do trung chuyen doi/echo tre
                // lech thu tu van sang stale nhu cu.
                // Echo composite da ke ca cac buoc bi bo qua
                // trong span (dropSkipped): chung khong sang
                // stale thanh orphan nuot tap/echo sau, buoc
                // thay the per-key-step da ghi o
                // consumedBatchStepChain.
                val endpointConsumed =
                    dropSkipped ||
                    (isDroppableBatch(skipped) ||
                        skipped.fromStart ==
                        skipped.batchToStart) &&
                        skipped.unknownBase ==
                        matched.unknownBase &&
                        (!skipped.unknownBase ||
                            skipped.unknownBaseId ==
                            matched.unknownBaseId) &&
                        skipped.batchToStart ==
                        matched.batchFromStart &&
                        (skipped.batchToEnd < 0 ||
                            matched.batchFromEnd < 0 ||
                            skipped.batchToEnd ==
                            matched.batchFromEnd)
                if (endpointConsumed) {
                    if (isDroppableBatch(skipped) &&
                        skipped.batchToStart ==
                        matched.batchFromStart
                    ) {
                        coalescedOrDroppedNoOpEvidence = true
                    }
                } else {
                    staleEchoes.addLast(skipped)
                }
            }
        }
        expectedEchoes.removeFirst()
        trimStale()
        if (learnedBase != null) {
            learnUnknownBase(learnedBase, learnedBaseId)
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
        return isHardKeyStep(
            oldStart, oldEnd, newStart, newEnd,
        )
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
        // Dang ambiguous: transition tiep theo hoac noi chuoi
        // step toi diem cuoi batch (echo, giu token), hoac dut
        // chuoi (tap/clear, reset roi xu ly transition nay
        // trong trang thai da reset). Transition trung lap
        // dung vi tri hien tai thi giu ambiguous cho tiep.
        val ambiguous = ambiguousResidue
        if (ambiguous != null) {
            if (oldStart == ambiguous.currentPos &&
                oldEnd == ambiguous.currentPos &&
                newStart == newEnd
            ) {
                if (newStart == ambiguous.currentPos) {
                    lastReportedStart = newStart
                    lastReportedEnd = newEnd
                    return SelectionVerdict.OWN_ECHO
                }
                var advanced = false
                var confirmed: AmbiguousCandidate? = null
                for (candidate in ambiguous.candidates) {
                    val index = candidate.sequence
                        .withIndex()
                        .firstOrNull {
                            it.index > candidate.progress &&
                                it.value == newStart
                        }?.index
                    if (index != null) {
                        candidate.progress = index
                        advanced = true
                        if (index ==
                            candidate.sequence.lastIndex &&
                            confirmed == null
                        ) {
                            // Nhieu batch residue giong het nhau
                            // cung hoan tat chuoi: echo FIFO la
                            // cua batch som nhat, rut batch do,
                            // batch sau con lai cho echo cua no.
                            confirmed = candidate
                        }
                    }
                }
                if (confirmed != null) {
                    confirmAmbiguousEcho(confirmed)
                    lastReportedStart = newStart
                    lastReportedEnd = newEnd
                    return SelectionVerdict.OWN_ECHO
                }
                if (advanced) {
                    ambiguous.currentPos = newStart
                    ambiguous.lastStepMs = nowMsProvider()
                    selectionStart = newStart
                    selectionEnd = newEnd
                    lastReportedStart = newStart
                    lastReportedEnd = newEnd
                    return SelectionVerdict.OWN_ECHO
                }
            }
            // Dut chuoi: transition ambiguous la tap/clear.
            // Reset token tai vi tri do, xu ly transition nay
            // tiep trong trang thai reset, bao MISMATCH de
            // Service xoa raw token + flush phim buffer.
            expireAmbiguousResidue()
            onSelection(oldStart, oldEnd, newStart, newEnd)
            return SelectionVerdict.MISMATCH_RESET
        }
        // Transition trung residue composite: tri hoan quyet
        // dinh, vao ambiguous cho chuoi step thay vi reset
        // ngay theo tuoi (echo tre va tap settled trung het
        // o transition dau). Token giu nguyen, Service buffer
        // phim ke toi khi chuoi hoan tat/timeout.
        val detectedAmbiguous = detectAmbiguousResidue(
            oldStart, oldEnd, newStart, newEnd,
        )
        if (detectedAmbiguous != null) {
            ambiguousResidue = detectedAmbiguous
            selectionStart = newStart
            selectionEnd = newEnd
            lastReportedStart = newStart
            lastReportedEnd = newEnd
            return SelectionVerdict.OWN_ECHO
        }
        run {
            // Echo giao theo thu tu thay doi vung chon: chuyen doi
            // stale (truoc reset) xay ra truoc sua doi song (sau
            // reset) nen echo cua chung den truoc. Khop stale
            // truoc hang doi song, neu khong echo stale trung dung
            // chuyen doi voi echo song (go cook, gui tin, go a:
            // echo c cu 0 -> 1 trung echo a moi 0 -> 1) se bi hang
            // doi song an mat, stale offset con lai hoc base lech
            // tu echo tiep theo va echo stale sau do gay reset oan
            // token aa. Chuyen doi trung ca stale lan song thi
            // ban den truoc la stale, ban den sau khop song.
            val (coalesced, coalescedPartial) =
                coalescedEchoMatch(oldStart, oldEnd, newStart, newEnd)
            // Echo gop tron batch dau live thang chain thay the
            // cua batch truoc: chain chi la gia thuyet phong
            // per-key-step, an echo nay se de batch dau orphan
            // va echo batch sau mismatch. Stale queue that van
            // xet truoc live theo FIFO.
            val coalescedWholeHeadBatchEarly = coalesced > 0 &&
                expectedEchoes[coalesced].batchId ==
                expectedEchoes.first().batchId &&
                (coalesced == expectedEchoes.lastIndex ||
                    expectedEchoes[coalesced + 1].batchId !=
                    expectedEchoes[coalesced].batchId)
            val exactEarly =
                exactEchoIndex(oldStart, oldEnd, newStart, newEnd)
            if (coalescedWholeHeadBatchEarly && exactEarly < 0) {
                strongCoalescedEchoEvidence = true
                coalescedOrDroppedNoOpEvidence = true
            }
            if (coalescedWholeHeadBatchEarly &&
                strongCoalescedEchoEvidence &&
                !perStepEchoEvidence
            ) {
                consumedBatchStepChain.clear()
            }
            if (consumeStaleEcho(oldStart, oldEnd, newStart, newEnd)) {
                return SelectionVerdict.OWN_ECHO
            }
            // Echo gop tron batch dau (old = batchFrom,
            // new = batchTo) trung ca buoc trung gian exact
            // trong batch: an exact mot buoc de lai suffix
            // orphan sang stale, echo sau khop nham suffix do
            // va cascade mismatch. Uu tien tieu thu tron batch
            // dau, buoc thay the per-key-step ghi vao chain.
            val coalescedWholeHeadBatch = coalesced > 0 &&
                expectedEchoes[coalesced].batchId ==
                expectedEchoes.first().batchId &&
                (coalesced == expectedEchoes.lastIndex ||
                    expectedEchoes[coalesced + 1].batchId !=
                    expectedEchoes[coalesced].batchId)
            fun consumeCoalesced(): Boolean {
                if (coalesced < 0) return false
                val head = expectedEchoes.first()
                val coalescedBatchEnd =
                    coalesced == expectedEchoes.lastIndex ||
                        expectedEchoes[coalesced + 1].batchId !=
                        expectedEchoes[coalesced].batchId
                if (coalescedBatchEnd && coalesced > 0 &&
                    exactEarly < 0
                ) {
                    // Echo gop tron batch/nhieu batch ma chuyen
                    // doi khong phai step exact: bang chung manh
                    // editor echo gop.
                    coalescedOrDroppedNoOpEvidence = true
                    strongCoalescedEchoEvidence = true
                }
                if (!coalescedBatchEnd &&
                    !isDroppableBatch(head)
                ) {
                    perStepEchoEvidence = true
                }
                if (coalescedPartial >= 0) {
                    noteConsumedBatchSteps(
                        expectedEchoes.toList().subList(
                            coalescedPartial + 1, coalesced + 1,
                        ),
                        if (head.unknownBase) {
                            oldStart - head.fromStart
                        } else {
                            0
                        },
                    )
                }
                consumeEcho(
                    coalesced,
                    if (head.unknownBase && oldStart >= 0) {
                        oldStart - head.fromStart
                    } else {
                        null
                    },
                    head.unknownBaseId,
                    newStart, newEnd,
                    dropSkipped = true,
                )
                lastReportedStart = newStart
                lastReportedEnd = newEnd
                return true
            }
            if (coalescedWholeHeadBatch && consumeCoalesced()) {
                return SelectionVerdict.OWN_ECHO
            }
            val exact = exactEarly
            if (exact >= 0) {
                val matched = expectedEchoes[exact]
                val netTransition =
                    matched.fromStart == matched.batchFromStart &&
                        matched.toStart == matched.batchToStart
                if (matched.batchId ==
                    expectedEchoes.first().batchId &&
                    exact < expectedEchoes.lastIndex &&
                    expectedEchoes[exact + 1].batchId ==
                    matched.batchId &&
                    !netTransition
                ) {
                    perStepEchoEvidence = true
                }
                consumeEcho(
                    exact,
                    if (matched.unknownBase && oldStart >= 0) {
                        oldStart - matched.fromStart
                    } else {
                        null
                    },
                    matched.unknownBaseId,
                    newStart, newEnd,
                )
                lastReportedStart = newStart
                lastReportedEnd = newEnd
                return SelectionVerdict.OWN_ECHO
            }
            if (consumeCoalesced()) {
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
                consumeEcho(0, null, -1, newStart, newEnd)
                lastReportedStart = newStart
                lastReportedEnd = newEnd
                return SelectionVerdict.OWN_ECHO
            }
            if (isKeyEventIntermediate(
                    oldStart, oldEnd, newStart, newEnd,
                )
            ) {
                perStepEchoEvidence = true
                lastReportedStart = newStart
                lastReportedEnd = newEnd
                return SelectionVerdict.OWN_ECHO
            }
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
                    newUnknownBase()
                    SelectionVerdict.LEARNED
                }
                else -> {
                    moveQueueToStale()
                    sentDisplay = ""
                    autocompleteTail = false
                    expectedCursor = newStart
                    selectionStart = newStart
                    selectionEnd = newEnd
                    newUnknownBase()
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
                oldStart == newStart && oldEnd == oldStart &&
                newStart >= unknownCursorOffset -> {
                // Duoi autocomplete khi chua hoc vi tri tuyet doi:
                // dau duoi la con tro truoc khi editor chen duoi.
                val base = newStart - unknownCursorOffset
                learnUnknownBase(base, currentUnknownBaseId)
                expectedCursor = newStart
                selectionStart = newStart
                selectionEnd = newEnd
                autocompleteTail = true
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
                newUnknownBase()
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
                newUnknownBase()
                setTail("")
                SelectionVerdict.MISMATCH_RESET
            }
        }
    }

    companion object {
        private const val TAIL_MAX = 64
        private const val MAX_ECHO_BATCHES = 64

        /**
         * Cua buffer phim khi ambiguous: Service giu phim ke
         * toi da khoang nay tu step chuoi cuoi, chuoi hoan tat
         * trong cua thi phim xu ly nhu bien doi tiep, het cua
         * thi coi tap/clear reset roi flush phim tai vi tri
         * tap. Danh doi do tre: chi phim dau sau tap dung vi
         * tri trung residue (hoac go chen luc echo giao do
         * dang) moi tre, toi da khoang nay; go thuong khong
         * qua buffer. Echo step giao cach nhau qua khoang nay
         * thi bi coi tap, khong phan biet duoc nua.
         */
        const val AMBIGUOUS_RESIDUE_TIMEOUT_MS = 200L

        /**
         * Tuoi residue batch no-op de vao ambiguous khi echo
         * con pending trong hang doi: qua khoang nay kem bang
         * chung cau truc thi transition trung residue khong
         * con uu tien echo thang, ma tri hoan cho chuoi step.
         * Hang doi settled thi vao ambiguous bat ke tuoi.
         */
        private const val SETTLED_RESIDUE_MS = 800L
    }
}
