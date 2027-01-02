package com.meowlish.stickerkeyboard

import java.text.Normalizer

/**
 * Tang editor xac dinh v7.1: delete+commit duoi khac nhau,
 * khong composing span tren duong go chinh.
 *
 * User v7.0: go cham c o o k dung cook, go nhanh co^ -> cook
 * ra coook; Enter gui thi chu cuoi luu lai o gui. Nguyen nhan
 * lop chung (audit): batch khong nguyen tu bi editor
 * controlled tach buoc, echo selection-only khong phan biet
 * co/co^, ambiguous buffer giu phim roi expire reset token
 * de phim buffer append vao display cu, fallback phim cung
 * khi lenh tra false co the nhan doi, finalize ngay truoc
 * performEditorAction + token song qua clear/restart hoi chu.
 *
 * v7.1:
 * - Mot hang doi phim FIFO duy nhat o Service, khong ambiguous
 *   buffer, khong phat lai theo timeout, khong giu phim user.
 * - Chi viet lai duoi khac nhau sau tien to chung (co -> co^:
 *   delete1+commit o^; co^ -> cook: delete1+commit ook).
 *   Biet chac con tro thi Op.Replace mang range tuyet doi cho
 *   replaceText API 34 (mot lenh thay vung); khong biet/API
 *   cu thi delete+commit trong batch + hau kiem doc lai chi
 *   o duong nay de sua delete/commit bi nuot dung 1 lan.
 * - Moi batch ghi san ky vong echo tung buoc thuc thi
 *   (delete roi commit) cung batch-id: echo tach buoc, echo
 *   gop composite, echo bo no-op, echo tre/gop tung ky tu deu
 *   la echo cua minh khi con op cho. onUpdateSelection chi
 *   phan loai, tuyet doi khong sua text; chi lech ro khong
 *   khop buoc/composite/stale nao moi reset token + huy
 *   pending sang stale. Danh doi con lai: tap dung vi tri
 *   trung buoc echo dang cho khong phan biet duoc voi echo
 *   tre bang selection-only, uu tien khong pha go nhanh.
 * - Fallback phim cung chi o TYPE_NULL/key-only phan loai tu
 *   dau. Editor thuong tra false khong kich hoat phim cung
 *   (false-sau-khi-da-lam se nhan doi chu).
 * - Enter/action: chot display chi khi dang cuoi khac display,
 *   quen token + ghi ky vong clear TRUOC action, khong fallback
 *   Enter mu khi performEditorAction tra false. Clear (0,0)
 *   sau gui la clear that; app-button send clear huy pending;
 *   Enter NEWLINE app-gui cung danh dau possible clear.
 *   Restart/finish khong ghi lai token khi clear chua echo
 *   (Service kiem tra display con trong editor/initialSel).
 *
 * v7.1 vong 3 (tester FAIL cook moi nhip): editor chuan hoa
 * NFD luu co^ = c+o+U+0302 (3 UTF-16) lam echo settle
 * 2 -> 3 mismatch-reset (co^k) va delete1 chi xoa dau ket
 * hop (co+ook). Hoc dang editor tu hau kiem doc lai sau moi
 * op co ky tu phan ra duoc (a^/e^/o^/o+/u+/a(/d- + dau thanh
 * phan ra) hoac tu echo lech dung delta phan ra du doan;
 * sau khi hoc, moi do dai/deleteCount/range/con tro tinh
 * theo do dai that trong editor (NFD), so sanh readback
 * chuan hoa NFC hai phia. replaceText/delete/commit tra
 * false: hau kiem doc lai phan biet false-sau-khi-da-lam
 * (khong gui lai, tranh nhan doi) voi false-not-doing
 * (anh chup con display cu + con tro cu: fallback
 * delete+commit dung 1 lan); lenh tra true ma anh chup cu
 * van UNKNOWN (editor bat dong bo, khong sua mu).
 *
 * v7.1 vong 5 (tester FAIL pending/stale/true-not-do):
 * pending hau kiem huy khi Enter ACTION/KEY_ENTER truoc
 * action, mismatch-reset/range/clear that (app gui+xoa)
 * de khong hoi chu sang tin moi; repair hop le o op sau
 * khi chua diverged van giu. Append boundary + DeleteBefore
 * count1 hau kiem ca khi lenh tra true (true-not-do mat
 * chu), extracted tuoi phan biet stale readback. Lenh
 * false/throw ma anh chup chung minh NOT_DONE thi hoan
 * repair sang op sau doc lai (readback+extracted cung
 * stale sau false-after-do repair ngay nhan doi cooook/
 * cc; partial/delete/commit-swallowed dac trung repair
 * ngay); lenh true + extracted xac nhan moi repair ngay.
 * Repair that bai transient retry toi da 3 lan, moi lan
 * doc lai chung minh con loi moi sua tiep.
 *
 * v7.1 vong 4 (tester FAIL ngoai cong chinh): hau kiem
 * append/replace khong gioi han do dai van ban (suffix +
 * con tro extracted, cua so mo rong khong tran khi mo ho),
 * throw di hau kiem nhu false (khong fallback mu), partial
 * insert/delete/truncated chung minh duoc bang ung vien
 * display thuc te + con tro thi repair dung 1 lan, editor
 * phan ra mot phan (co sac = co^ + dau sac) hoc dang tung
 * ky tu + thanh phan modifier/tone rieng thay vi nhi phan
 * NFC/full-NFD. DeleteBefore false/throw hau kiem, readback
 * null + false hoan hau kiem sang op sau (van null thi bo
 * token truoc khi op sau xoa nham), clear echo tre sau token
 * moi khop theo duoi da go/extra thuc te.
 *
 * Trang thai: [sentDisplay], [expectedCursor], hang doi echo
 * ky vong + stale (echo tre sau reset/gui khong de token moi),
 * vung chon biet, [committedTail]. Logic thuan, harness JVM
 * kiem duoc. Service thuc thi [Op] qua InputConnection.
 */
class DeterministicEditor {

    sealed class Op {
        /** Do dai vung chon biet luc tao op, 0 khi con tro thu gon. */
        abstract val selectionLength: Int

        /** commitText([text], 1): chen tai con tro, thay vung chon. */
        data class Append(
            val text: String,
            override val selectionLength: Int = 0,
            // Display truoc/sau de hau kiem khi commitText tra
            // false/throw: phan biet false-sau-khi-da-lam voi
            // false-not-doing bang vi tri con tro doc lai.
            val oldDisplay: String = "",
            val newDisplay: String = "",
            // Append bien (space/newline/dau cau/so) + commit
            // truc tiep ngoai token: hau kiem ca khi commitText
            // tra true, editor true-not-do nuot space/chu bien
            // lam dinh tu/mat chu ma khong co op sau sua duoc.
            // Append chu trong token khong bat de giu hot path
            // cook moi nhip (chi hau kiem false/throw/dau chua
            // hoc/text dai/thay vung chon nhu vong 4).
            val verifyAlways: Boolean = false,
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
            // Vung tuyet doi [replaceStart, replaceEnd) cho
            // InputConnection.replaceText API 34 khi biet chac
            // con tro/vung chon luc tao op; -1 = khong biet,
            // Service dung delete+commit duoi khac nhau.
            val replaceStart: Int = -1,
            val replaceEnd: Int = -1,
            // Display cu/moi de hau kiem doc lai sau delete+commit
            // (chi duong fallback, khong doc moi phim append):
            // phan biet delete bi nuot (cu+duoi moi) voi commit
            // bi nuot (chi con tien to chung) de sua dung 1 lan.
            val oldDisplay: String = "",
            val newDisplay: String = "",
            // So lan phim DEL tuong duong khi thuc thi bang
            // phim cung: DEL xoa 1 grapheme, khong xoa 1
            // UTF-16 (o^ phan ra 2 don vi van 1 grapheme).
            val keyDeletePresses: Int = deleteCount,
        ) : Op()

        /** Xoa [count] don vi truoc vung chon/con tro. */
        data class DeleteBefore(
            val count: Int,
            override val selectionLength: Int = 0,
            // So lan DEL grapheme tuong duong phim cung.
            val keyDeletePresses: Int = count,
            // Hau kiem khi delete tra false/throw hoac chu
            // xoa co dang chua hoc: chu sap xoa (NFC), duoi
            // theo doi truoc khi xoa va con tro du doan
            // truoc/sau de chung minh nuot/partial.
            val deletedText: String = "",
            val tailBefore: String = "",
            val cursorBefore: Int = -1,
            val cursorAfter: Int = -1,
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
     * Dang luu tru thuc te cua editor, hoc tung ky tu +
     * tung thanh phan: modifier (mu/breve/horn: a^/a(/o+)
     * va tone (dau thanh) phan ra doc lap. Editor phan ra
     * mot phan luu co sac = co^ + dau sac (modifier gop,
     * tone tach, extra 1) khong phai NFC (extra 0) cung
     * khong phai full-NFD (extra 2): nhi phan cu hoc sai
     * ca hai chieu gay mismatch-reset/delete nham. null =
     * chua co bang chung thanh phan do. [learnedCharForm]
     * la dang raw tung ky tu da chung minh bang readback
     * (ke ca ky tu lech quy luat thanh phan).
     */
    private var modifierDecomposes: Boolean? = null
    private var toneDecomposes: Boolean? = null
    private val learnedCharForm = mutableMapOf<String, String>()

    /** Co it nhat mot thanh phan/ky tu phan ra da chung minh. */
    val editorDecomposes: Boolean
        get() = modifierDecomposes == true ||
            toneDecomposes == true ||
            learnedCharForm.any { (ch, raw) ->
                raw.length > ch.length
            }

    /** Da biet ca hai thanh phan modifier + tone. */
    val editorFormKnown: Boolean
        get() = modifierDecomposes != null &&
            toneDecomposes != null

    /**
     * Extra phan ra chua tinh vao vi tri du doan, tach
     * modifier/tone: vi tri du doan tinh theo dang da hoc
     * (thanh phan da biet tinh thang vao do dai), chi thanh
     * phan chua biet moi con extra gia dinh o day. Hoc duoc
     * thanh phan nao thi dich moi vi tri/ky vong theo dung
     * phan extra cua thanh phan do roi xoa phan do.
     */
    data class ExtraParts(
        val modifier: Int = 0,
        val tone: Int = 0,
    ) {
        operator fun plus(other: ExtraParts) = ExtraParts(
            modifier + other.modifier, tone + other.tone,
        )
        operator fun minus(other: ExtraParts) = ExtraParts(
            modifier - other.modifier, tone - other.tone,
        )
        val isZero: Boolean get() = modifier == 0 && tone == 0
        val maxExtra: Int get() = modifier + tone
        fun coerceNonNegative() = ExtraParts(
            modifier.coerceAtLeast(0), tone.coerceAtLeast(0),
        )
    }

    private var unaccountedExtra: ExtraParts = ExtraParts()
    private var segmentStartExtra: ExtraParts = ExtraParts()
    private var possibleClearExtra: ExtraParts = ExtraParts()

    /** Clear tre vua xu ly: replay cung transition la echo
     *  trung lap, khong reset token moi. */
    private var lastStaleClearOldStart: Int = -1

    /** Chuan hoa NFC de so sanh readback/display hai dang. */
    fun nfc(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFC)

    /** Chuan hoa NFD (dang editor phan ra luu tru). */
    fun nfd(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)

    fun nfdLength(text: String): Int = nfd(text).length

    /** Extra toi da khi [text] bi phan ra full-NFD. */
    fun fullDecomposedExtra(text: String): Int =
        nfd(text).length - text.length

    fun hasDecomposable(text: String): Boolean =
        fullDecomposedExtra(text) > 0

    private fun codePoints(text: String): List<String> {
        val result = mutableListOf<String>()
        var i = 0
        while (i < text.length) {
            val cp = Character.codePointAt(text, i)
            val len = Character.charCount(cp)
            result.add(text.substring(i, i + len))
            i += len
        }
        return result
    }

    private fun hasModifierMark(cp: String): Boolean =
        nfd(cp).any { it.code in MODIFIER_MARKS }

    private fun hasToneMark(cp: String): Boolean =
        nfd(cp).any { it.code in TONE_MARKS }

    /** Extra modifier/tone toi da cua [text] (full-NFD). */
    fun extraPartsOf(text: String): ExtraParts {
        var modifier = 0
        var tone = 0
        for (cp in codePoints(nfc(text))) {
            if (hasModifierMark(cp)) modifier++
            if (hasToneMark(cp)) tone++
        }
        return ExtraParts(modifier, tone)
    }

    /**
     * Extra chua biet cua [text]: ky tu da hoc dang thi
     * extra da tinh thang vao [editorTextLength], thanh
     * phan da biet cung vay; chi ky tu chua hoc thuoc
     * thanh phan chua biet moi con extra gia dinh.
     */
    fun unaccountedPartsOf(text: String): ExtraParts {
        var modifier = 0
        var tone = 0
        for (cp in codePoints(nfc(text))) {
            if (learnedCharForm.containsKey(cp)) continue
            if (modifierDecomposes == null &&
                hasModifierMark(cp)
            ) {
                modifier++
            }
            if (toneDecomposes == null && hasToneMark(cp)) {
                tone++
            }
        }
        return ExtraParts(modifier, tone)
    }

    /** Moi ky tu phan ra duoc trong [text] da hoc dang that. */
    fun formKnownFor(text: String): Boolean =
        codePoints(nfc(text)).all { cp ->
            !hasDecomposable(cp) ||
                learnedCharForm.containsKey(cp)
        }

    /**
     * Do dai du doan that cua [text] trong editor: ky tu
     * da hoc dung dang raw da chung minh, ky tu chua hoc
     * dung quy luat thanh phan da biet (thanh phan chua
     * biet tam tinh gop, phan chenh lech nam o
     * [unaccountedPartsOf]).
     */
    fun editorTextLength(text: String): Int {
        var length = 0
        for (cp in codePoints(nfc(text))) {
            val learned = learnedCharForm[cp]
            length += when {
                learned != null -> learned.length
                else -> cp.length +
                    (if (modifierDecomposes == true &&
                        hasModifierMark(cp)
                    ) 1 else 0) +
                    (if (toneDecomposes == true &&
                        hasToneMark(cp)
                    ) 1 else 0)
            }
        }
        return length
    }

    /** Extra du doan that cua [text] theo dang da hoc. */
    fun decomposedExtra(text: String): Int =
        editorTextLength(text) - nfc(text).length

    /**
     * Do dai that cua hau to [snapshot] tuong duong NFC voi
     * [displaySuffix]: thu do dai tu NFC toi NFD, tra null
     * khi hau to khong khop. Snapshot cat giua cap surrogate/
     * dau ket hop o dau cua so khong anh huong hau to cuoi.
     */
    fun suffixActualLength(
        snapshot: String, displaySuffix: String,
    ): Int? {
        if (displaySuffix.isEmpty()) return 0
        val maxLen = minOf(snapshot.length, nfdLength(displaySuffix))
        for (len in displaySuffix.length..maxLen) {
            if (nfc(snapshot.takeLast(len)) == displaySuffix) {
                return len
            }
        }
        // Display da o dang phan ra san (van ban ngoai dan vao).
        if (snapshot.endsWith(displaySuffix)) {
            return displaySuffix.length
        }
        return null
    }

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
        // Chenh lech gia dinh NFD tai tung diem: vi tri that
        // = vi tri luu + extra tuong ung neu editor phan ra
        // ma chua hoc. Hoc duoc thi dich vi tri theo extra
        // roi xoa extra ve 0.
        var extraFromStart: ExtraParts = ExtraParts(),
        var extraFromEnd: ExtraParts = ExtraParts(),
        var extraToStart: ExtraParts = ExtraParts(),
        var extraToEnd: ExtraParts = ExtraParts(),
        var batchExtraFromStart: ExtraParts = extraFromStart,
        var batchExtraFromEnd: ExtraParts = extraFromEnd,
        var batchExtraToStart: ExtraParts = extraToStart,
        var batchExtraToEnd: ExtraParts = extraToEnd,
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
     * v7.13 vong 2: repair hoan pending (stale sau) chua
     * sua, echo cua op goc co the ha dung con tro partial/
     * stale thuc te ([pendingRepairActualCursor]) thay vi
     * dich ky vong. Echo do la cua minh: giu token +
     * pending toi pending retry o op sau, khong
     * mismatch-reset huy pending lam mat repair (partial
     * that) va khong cap nhat model selection theo con
     * tro partial. Chi ap dung khi batch goc con trong
     * hang doi song va echo nam trong pham vi batch.
     */
    private data class DeferredRepairNote(
        val batchId: Int,
        val actualCursor: Int,
        val expectedCursor: Int,
        val fromCursor: Int,
        val possibleMin: Int,
        val possibleMax: Int,
    )

    private val deferredRepairNotes =
        mutableListOf<DeferredRepairNote>()

    /**
     * Ghi nhan repair hoan pending de echo partial/stale
     * cua batch goc khong reset token truoc khi sua.
     * v7.13 vong 3: snapshot stale che loi that thi
     * [actualCursor] la con tro stale (lai/í), echo that
     * ha o con tro loi that (laji=4, is=2, íiso=4) ngoai
     * diem stale nen mismatch-reset huy pending, settle
     * space khong con gi de repair. Dung sai theo
     * KHOANG con tro kha thi cua op ([possibleMin]..
     * [possibleMax]: tien to chung..corrupted/marker
     * chen), nhieu pending cung song (partial x append
     * fault) moi batch mot note, khong ghi de nhau.
     */
    fun noteDeferredRepair(
        batchId: Int,
        actualCursor: Int,
        expectedCursorPos: Int,
        fromCursor: Int,
        possibleMin: Int = actualCursor,
        possibleMax: Int = actualCursor,
    ) {
        if (batchId < 0 || expectedCursorPos < 0) {
            return
        }
        // Slack dang phan ra NFD/tone-only: con tro thuc
        // te lech extra chua hoc so voi du doan.
        val lo = minOf(
            possibleMin, expectedCursorPos,
            if (fromCursor >= 0) fromCursor
            else expectedCursorPos,
            if (actualCursor >= 0) actualCursor
            else expectedCursorPos,
        )
        val hi = maxOf(
            possibleMax, expectedCursorPos,
            if (fromCursor >= 0) fromCursor
            else expectedCursorPos,
            if (actualCursor >= 0) actualCursor
            else expectedCursorPos,
        )
        deferredRepairNotes.removeAll {
            it.batchId == batchId
        }
        deferredRepairNotes.add(
            DeferredRepairNote(
                batchId, actualCursor, expectedCursorPos,
                fromCursor,
                (lo - 4).coerceAtLeast(0), hi + 8,
            ),
        )
    }

    private data class RepairEchoTolerance(
        var remaining: Int,
        val possibleMin: Int,
        var possibleMax: Int,
        var expectedCursor: Int,
    )

    private val repairEchoTolerances =
        mutableListOf<RepairEchoTolerance>()

    /**
     * v7.13 vong 3 repair tre sau khi da co batch ke
     * tiep: echo thuc te cua batch pending + batch sau
     * lech delta loi (thieu t: h 0->1, i 1->2 thay vi
     * 1->2, 2->3) roi echo repair (2->0, 0->3) khong
     * khop FIFO expectation nao, mismatch-reset giet
     * token (thisa thanh thia). Go expectation tu batch
     * pending tro di va dung sai echo trong khoang
     * repair toi khi echo ha dung con tro ky vong;
     * batch tao sau repair echo ngoai khoang van khop
     * FIFO binh thuong.
     */
    fun noteDelayedRepairEcho(
        batchId: Int,
        possibleMin: Int,
        possibleMax: Int,
        expectedCursorPos: Int,
    ) {
        if (batchId > 0) {
            // Giu batch moi nhat: op sap chay da recordEcho
            // truoc executeDetOps retry repair, go no thi
            // echo op hien tai mismatch oan.
            expectedEchoes.removeAll {
                it.batchId in batchId until batchIdCounter
            }
        }
        if (possibleMax >= 0 &&
            expectedCursorPos >= 0
        ) {
            repairEchoTolerances.add(
                RepairEchoTolerance(
                    remaining = 16,
                    possibleMin = (possibleMin - 4)
                        .coerceAtLeast(0),
                    possibleMax = possibleMax + 8,
                    expectedCursor = expectedCursorPos,
                ),
            )
        }
    }

    private fun consumeRepairEchoTolerance(
        oldStart: Int, oldEnd: Int,
        newStart: Int, newEnd: Int,
    ): Boolean {
        val tolerance = repairEchoTolerances.firstOrNull {
            oldStart in it.possibleMin..it.possibleMax &&
                oldEnd in it.possibleMin..it.possibleMax &&
                ((newStart in it.possibleMin..it.possibleMax &&
                    newEnd in it.possibleMin..it.possibleMax) ||
                    (newStart == newEnd &&
                        newStart == expectedCursor) ||
                    // Echo marker/partial ha vuot expected
                    // pending toi da 2 khi old con truoc
                    // expected (commit dai hon model).
                    (oldStart <= it.expectedCursor &&
                        newStart == newEnd &&
                        newStart in
                        it.expectedCursor..it.expectedCursor + 2))
        } ?: return false
        tolerance.remaining--
        if (newStart > tolerance.expectedCursor) {
            tolerance.expectedCursor = newStart
            tolerance.possibleMax = maxOf(
                tolerance.possibleMax, newStart,
            )
        }
        // Expectation batch ket thuc trong khoang repair
        // khong con echo rieng (da bi tolerance an hoac
        // net no-op): go de echo batch sau khop FIFO.
        expectedEchoes.removeAll {
            it.batchFromStart >= tolerance.possibleMin &&
                it.batchToEnd in
                tolerance.possibleMin..tolerance.expectedCursor
        }
        // Khong go khi echo cham expected: echo tre cua
        // batch truoc co the cham expected truoc echo
        // repair that trong hang doi lag.
        if (tolerance.remaining <= 0) {
            repairEchoTolerances.remove(tolerance)
        }
        return true
    }

    /** Mot pending da giai quyet: bo note cua batch do. */
    fun removeDeferredRepair(batchId: Int) {
        // Pending da settle nhung echo lag cua batch/op sau
        // co the den muon: giu tolerance tu note de echo
        // gop/trung gian khong mismatch-reset token sach.
        deferredRepairNotes.filter {
            it.batchId == batchId
        }.forEach { note ->
            repairEchoTolerances.add(
                RepairEchoTolerance(
                    possibleMin = note.possibleMin,
                    possibleMax = note.expectedCursor,
                    expectedCursor = note.expectedCursor,
                    remaining = 8,
                ),
            )
        }
        deferredRepairNotes.removeAll {
            it.batchId == batchId
        }
    }

    /** Pending repair da giai quyet/huy: bo dung sai echo. */
    fun clearDeferredRepair() {
        deferredRepairNotes.clear()
    }

    private fun isDeferredRepairEcho(
        oldStart: Int, oldEnd: Int,
        newStart: Int, newEnd: Int,
    ): Boolean {
        if (deferredRepairNotes.isEmpty() || oldStart < 0) {
            return false
        }
        return deferredRepairNotes.any { note ->
            val batch = expectedEchoes.firstOrNull {
                it.batchId == note.batchId
            }
            // Echo cua op goc bat dau o vung chon truoc op
            // (batchFrom) hoac trong khoang kha thi; echo
            // gop nhieu batch bat dau som hon van nhan khi
            // diem ha nam trong khoang loi kha thi.
            val oldKnown = oldStart in
                note.possibleMin..note.possibleMax ||
                oldStart == batch?.batchFromStart ||
                oldStart == note.fromCursor
            if (!oldKnown) return@any false
            // Echo thu gon ha trong khoang con tro loi
            // kha thi (partial/marker/corrupted/stale),
            // hoac echo vung chon con nguyen
            // (DeleteSelection hoan DEL).
            (newStart == newEnd &&
                (newStart in
                    note.possibleMin..note.possibleMax ||
                    newStart == expectedCursor)) ||
                (newStart == note.expectedCursor &&
                    newEnd > newStart &&
                    newEnd in
                    note.possibleMin..note.possibleMax)
        }
    }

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
     * v7.1: da gui bang Enter/action va dang cho echo clear
     * (0,0). Token da quen TRUOC action; clear den khi chua
     * go tin moi la clear that (con tro ve 0), clear den sau
     * khi da go tin moi la echo stale, khong reset token moi.
     * [possibleExternalClear]: Enter NEWLINE co the bi app
     * dung lam nut gui+xoa sach; token da chot truoc newline
     * nen khong con gi de hoi, co nay chi chan finish/restart
     * ghi lai va danh dau clear ke tiep la gui tin.
     */
    var awaitingSendClear: Boolean = false
        private set
    var possibleExternalClear: Boolean = false
        private set

    /**
     * Lan onSelection gan nhat la clear THAT/diverged (app
     * gui+xoa sach khi chua go tin moi, mismatch-reset):
     * Service huy pending hau kiem de repair khong hoi chu
     * sang tin moi. Clear tre sau khi da go tin moi
     * (handleStaleClearEcho giu token moi) + replay clear
     * KHONG bat co nay: pending cua token moi la repair
     * hop le phai giu.
     */
    var selectionClearDiverged: Boolean = false
        private set
    private var sendClearBeforeNewTyping: Boolean = false

    /**
     * v7.1 vong 2 (B3): ung vien clear stale cho MOI duong
     * gui. Enter ACTION/KEY_ENTER ghi ky vong clear stale
     * trong [noteEnterKey]; Enter NEWLINE ghi ung vien o
     * [notePossibleExternalClear] (khong quen token vi
     * newline co the la xuong dong thuong); nut gui cua app
     * khong bao truoc, nhan dien bang [segmentStartCursor]:
     * echo clear oldSel dung diem bat dau doan go moi trong
     * khi con tro ky vong da tien xa hon la clear cua tin
     * truoc den tre sau khi da go tin moi, khong phai tap/
     * xoa tin moi. Ung vien khong bi [recordEcho] tat nhu
     * co possibleExternalClear cu (go aa sau NEWLINE tat co
     * roi echo clear reset token aa thanh ans co dau mu).
     */
    private var possibleClearFrom: Int = -1
    private var possibleClearUnknownOffset: Int = -1
    private var possibleClearBaseId: Int = -1
    private var segmentStartCursor: Int = -1
    private var lastOpWasBoundary: Boolean = false

    /**
     * Moc bat dau doan go gan day (truoc/sau boundary,
     * dau token, commit ngoai) kem extra gia dinh tai moc:
     * clear tre cua nut gui app co oldSel dung mot moc nay
     * (gui truoc space thi moc truoc space, gui sau space
     * thi moc dau token) trong khi con tro da tien xa hon.
     * Chi moc segment moi vao danh sach, khong phai moi
     * vi tri con tro, de tap/clear tin hien tai (oldSel =
     * con tro hien tai) khong bi nuot.
     */
    private val segmentStartCandidates =
        mutableListOf<Pair<Int, ExtraParts>>()

    private fun addSegmentCandidate(
        position: Int,
        extra: ExtraParts,
    ) {
        if (position < 0) return
        segmentStartCandidates.removeAll { it.first == position }
        segmentStartCandidates.add(position to extra)
        while (segmentStartCandidates.size > 16) {
            segmentStartCandidates.removeAt(0)
        }
    }

    /** Chuyen doi echo vua tieu thu gan nhat: replay dung
     *  nguyen chuyen doi do khi con tro da o dich la echo
     *  trung lap cua editor, khong reset token. */
    private var lastConsumedOldStart: Int = -1
    private var lastConsumedOldEnd: Int = -1
    private var lastConsumedNewStart: Int = -1
    private var lastConsumedNewEnd: Int = -1

    /** Con op echo dang cho (chua settled). */
    val hasPendingEchoes: Boolean
        get() = expectedEchoes.isNotEmpty()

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
     * Hoc duoc thanh phan modifier/tone: dich moi vi tri
     * du doan theo dung phan extra cua thanh phan do
     * (phan ra thi cong, gop thi khong cong) roi xoa phan
     * do khoi extra gia dinh cua moi ky vong. Thanh phan
     * con lai chua biet van nam trong extra gia dinh de
     * echo/readback sau hoc tiep, khong ep nhi phan.
     */
    private fun applyLearnedComponents(
        modifierLearned: Boolean,
        toneLearned: Boolean,
    ) {
        if (!modifierLearned && !toneLearned) return
        fun contribution(parts: ExtraParts): Int =
            (if (modifierLearned &&
                modifierDecomposes == true
            ) parts.modifier else 0) +
                (if (toneLearned &&
                    toneDecomposes == true
                ) parts.tone else 0)
        fun cleared(parts: ExtraParts): ExtraParts =
            ExtraParts(
                if (modifierLearned) 0 else parts.modifier,
                if (toneLearned) 0 else parts.tone,
            )
        val cursorBefore = expectedCursor
        val cursorShift = contribution(unaccountedExtra)
        if (expectedCursor >= 0) {
            expectedCursor += cursorShift
        }
        if (selectionStart >= 0 &&
            selectionStart == cursorBefore
        ) {
            selectionStart += cursorShift
        }
        if (selectionEnd >= 0 &&
            selectionEnd == cursorBefore
        ) {
            selectionEnd += cursorShift
        }
        if (segmentStartCursor >= 0) {
            segmentStartCursor +=
                contribution(segmentStartExtra)
        }
        if (possibleClearFrom >= 0) {
            possibleClearFrom +=
                contribution(possibleClearExtra)
        }
        unknownCursorOffset += cursorShift
        for (queue in listOf(
            expectedEchoes, staleEchoes, consumedBatchStepChain,
        )) {
            for (e in queue) {
                e.fromStart += contribution(e.extraFromStart)
                if (e.fromEnd >= 0) {
                    e.fromEnd += contribution(e.extraFromEnd)
                }
                if (!e.clearToZero) {
                    e.toStart += contribution(e.extraToStart)
                    e.toEnd += contribution(e.extraToEnd)
                }
                e.batchFromStart +=
                    contribution(e.batchExtraFromStart)
                if (e.batchFromEnd >= 0) {
                    e.batchFromEnd +=
                        contribution(e.batchExtraFromEnd)
                }
                if (!e.clearToZero) {
                    e.batchToStart +=
                        contribution(e.batchExtraToStart)
                    if (e.batchToEnd >= 0) {
                        e.batchToEnd +=
                            contribution(e.batchExtraToEnd)
                    }
                }
                e.extraFromStart = cleared(e.extraFromStart)
                e.extraFromEnd = cleared(e.extraFromEnd)
                e.extraToStart = cleared(e.extraToStart)
                e.extraToEnd = cleared(e.extraToEnd)
                e.batchExtraFromStart =
                    cleared(e.batchExtraFromStart)
                e.batchExtraFromEnd =
                    cleared(e.batchExtraFromEnd)
                e.batchExtraToStart =
                    cleared(e.batchExtraToStart)
                e.batchExtraToEnd = cleared(e.batchExtraToEnd)
            }
        }
        unaccountedExtra = cleared(unaccountedExtra)
        segmentStartExtra = cleared(segmentStartExtra)
        possibleClearExtra = cleared(possibleClearExtra)
    }

    /**
     * Ghi bang chung thanh phan (null = khong co bang
     * chung ve thanh phan do trong lan hoc nay). Bang
     * chung mau thuan quy luat da hoc khong doi quy luat:
     * ky tu le duoc sua bang correction tung ky tu o
     * [learnFormFromRawSuffix], quy luat chung giu nguyen
     * de cac ky tu khac khong lech theo mot ky tu le.
     */
    private fun learnComponentEvidence(
        modifier: Boolean?,
        tone: Boolean?,
    ) {
        var modifierLearned = false
        var toneLearned = false
        if (modifier != null && modifierDecomposes == null) {
            modifierDecomposes = modifier
            modifierLearned = true
        }
        if (tone != null && toneDecomposes == null) {
            toneDecomposes = tone
            toneLearned = true
        }
        applyLearnedComponents(modifierLearned, toneLearned)
    }

    /**
     * Dich con tro/ky vong batch cuoi theo chenh lech
     * extra thuc te cua mot ky tu lech quy luat thanh phan
     * (da chung minh bang readback): vi tri truoc ky tu
     * do khong doi, dich batch cuoi doi dung correction.
     */
    private fun applyActualExtraCorrection(correction: Int) {
        if (correction == 0) return
        val cursorBefore = expectedCursor
        if (expectedCursor >= 0) {
            expectedCursor += correction
        }
        if (selectionStart >= 0 &&
            selectionStart == cursorBefore
        ) {
            selectionStart += correction
        }
        if (selectionEnd >= 0 &&
            selectionEnd == cursorBefore
        ) {
            selectionEnd += correction
        }
        unknownCursorOffset += correction
        val lastBatchId = expectedEchoes.lastOrNull()?.batchId
            ?: return
        for ((index, e) in expectedEchoes.withIndex()) {
            if (e.batchId != lastBatchId) continue
            // Chi buoc cuoi cung cua batch cuoi moi la dich
            // batch: buoc trung gian repair cham dung
            // batchTo du doan (actualCursor nafy = dich
            // nay du doan) khong phai buoc cuoi, dich no
            // theo correction lam echo actual mismatch.
            val finalStep = !e.clearToZero &&
                index == expectedEchoes.lastIndex &&
                e.toStart == e.batchToStart &&
                e.toEnd == e.batchToEnd
            // Repair partial da hoc dang tu actualDisplay
            // (na) truoc khi ghi echo: plan/echo dich da
            // dich theo learnDelta (10 -> 9), model
            // expectedCursor con 10. Classify OK sau repair
            // thay con tro thuc 9 nen correction -1 chi
            // duoc dua model ve 9, khong dich echo dich
            // 8 -> 9 lan nua thanh 8 -> 8. Chi dich batch
            // khi dich batch con trung con tro model truoc
            // correction (marker-reordered nafy: dich echo
            // 10 chua hoc dang, correction dua ve 9 dung).
            if (!e.clearToZero &&
                e.batchToStart == cursorBefore
            ) {
                e.batchToStart += correction
                if (e.batchToEnd >= 0 &&
                    e.batchToEnd == cursorBefore
                ) {
                    e.batchToEnd += correction
                }
            }
            if (finalStep && e.toStart == cursorBefore) {
                e.toStart += correction
                if (e.toEnd == cursorBefore) {
                    e.toEnd += correction
                }
            }
        }
    }

    /** Can raw suffix thanh tung ky tu NFC cua [display]. */
    private fun alignRawSegments(
        raw: String,
        display: String,
    ): List<Pair<String, String>>? {
        val cps = codePoints(display)
        fun align(
            index: Int,
            rawPos: Int,
        ): List<Pair<String, String>>? {
            if (index == cps.size) {
                return if (rawPos == raw.length) {
                    emptyList()
                } else {
                    null
                }
            }
            val cp = cps[index]
            val maxLen = nfd(cp).length
            for (len in cp.length..maxLen) {
                if (rawPos + len > raw.length) break
                val segment =
                    raw.substring(rawPos, rawPos + len)
                if (nfc(segment) != cp) continue
                val rest = align(index + 1, rawPos + len)
                if (rest != null) {
                    return listOf(cp to segment) + rest
                }
            }
            return null
        }
        return align(0, 0)
    }

    /**
     * Hoc dang raw tung ky tu cua [display] tu hau to anh
     * chup da chung minh la chu cua minh: can tung ky tu,
     * ghi [learnedCharForm], suy bang chung modifier/tone
     * (dau modifier/tone co mat dang ky tu rieng trong raw
     * segment la thanh phan do phan ra, vang mat la gop).
     * Ky tu lech quy luat thanh phan thi correction con
     * tro theo so lan xuat hien trong duoi theo doi.
     */
    fun learnFormFromRawSuffix(
        rawSnapshot: String,
        display: String,
    ): Boolean {
        val displayNfc = nfc(display)
        if (displayNfc.isEmpty() ||
            !hasDecomposable(displayNfc)
        ) {
            return false
        }
        val rawLength = suffixActualLength(
            rawSnapshot, displayNfc,
        ) ?: return false
        val rawSuffix = rawSnapshot.takeLast(rawLength)
        val segments = alignRawSegments(rawSuffix, displayNfc)
            ?: return false
        var modifierEvidence: Boolean? = null
        var toneEvidence: Boolean? = null
        for ((cp, segment) in segments) {
            if (hasModifierMark(cp)) {
                modifierEvidence = segment.any {
                    it.code in MODIFIER_MARKS
                }
            }
            if (hasToneMark(cp)) {
                toneEvidence = segment.any {
                    it.code in TONE_MARKS
                }
            }
        }
        // Correction chi cho phan lech khoi quy luat thanh
        // phan sau khi hoc: phan extra do thanh phan moi
        // hoc da duoc applyLearnedComponents dich theo
        // extra gia dinh, khong cong trung o day.
        var correction = 0
        val tail = committedTail
        val occurrenceText = if (tail != null &&
            tail.endsWith(displayNfc)
        ) {
            tail
        } else {
            displayNfc
        }
        for ((cp, segment) in segments) {
            if (learnedCharForm.containsKey(cp)) continue
            val expectedLength = cp.length +
                (if (hasModifierMark(cp) &&
                    (modifierEvidence ?: modifierDecomposes) ==
                    true
                ) 1 else 0) +
                (if (hasToneMark(cp) &&
                    (toneEvidence ?: toneDecomposes) == true
                ) 1 else 0)
            val delta = segment.length - expectedLength
            if (delta != 0) {
                val occurrences = codePoints(occurrenceText)
                    .count { it == cp }
                correction += delta * maxOf(1, occurrences)
            }
        }
        for ((cp, segment) in segments) {
            learnedCharForm[cp] = segment
        }
        learnComponentEvidence(
            modifierEvidence, toneEvidence,
        )
        applyActualExtraCorrection(correction)
        return true
    }

    /** Bang chung ca hai thanh phan deu phan ra (full-NFD). */
    fun noteEditorDecomposes() {
        learnComponentEvidence(true, true)
    }

    /** Bang chung ca hai thanh phan deu gop (NFC). */
    fun noteEditorKeepsNfc() {
        learnComponentEvidence(false, false)
    }

    /**
     * Extra gia dinh sau mot sua doi theo delta thanh
     * phan chua biet, khong am.
     */
    private fun extraAfter(
        delta: ExtraParts,
    ): ExtraParts =
        (unaccountedExtra + delta).coerceNonNegative()

    /** Gan extra da xoa vao thanh phan chua biet. */
    private fun partsFromDeletedExtra(extra: Int): ExtraParts {
        if (extra <= 0) return ExtraParts()
        var remaining = extra
        val modifier = if (modifierDecomposes == null) {
            minOf(remaining, 1).also { remaining -= it }
        } else {
            0
        }
        val tone = if (toneDecomposes == null) {
            remaining
        } else {
            0
        }
        return ExtraParts(modifier, tone)
    }

    /** Batch-id cua sua doi gan nhat da ghi ky vong echo. */
    fun lastCreatedBatchId(): Int = batchIdCounter

    /** Con extra thanh phan chua biet trong vi tri du doan. */
    fun hasUnaccountedExtra(): Boolean =
        !unaccountedExtra.isZero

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
        unaccountedExtra = ExtraParts()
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
        // v7.1: batch cuoi co the da tach san buoc delete/commit
        // trong recordEcho; expand ca batch (tu batchFrom toi
        // batchTo) thanh tung phim cung, khong chi ky vong cuoi.
        val last = expectedEchoes.lastOrNull() ?: return
        val batch = expectedEchoes.filter {
            it.batchId == last.batchId
        }
        val first = batch.first()
        batch.forEach { it.keyEventSequence = true }
        var selStart = first.batchFromStart
        var selEnd = first.batchFromEnd
        val steps = mutableListOf<Pair<Int, Int>>()
        if (surroundingDeleteCount > 0) {
            val shift = if (first.unknownBase) {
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
                if (!first.unknownBase) {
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
            steps.last() !=
            (first.batchToStart to first.batchToEnd)
        ) {
            return
        }
        expectedEchoes.removeAll { it.batchId == last.batchId }
        var fromStart = first.batchFromStart
        var fromEnd = first.batchFromEnd
        for ((toStart, toEnd) in steps) {
            expectedEchoes.addLast(
                EchoExpectation(
                    fromStart, fromEnd, toStart, toEnd,
                    unknownBase = first.unknownBase,
                    unknownBaseId = first.unknownBaseId,
                    keyEventSequence = true,
                    batchId = first.batchId,
                    batchFromStart = first.batchFromStart,
                    batchFromEnd = first.batchFromEnd,
                    batchToStart = first.batchToStart,
                    batchToEnd = first.batchToEnd,
                    batchSentMs = first.batchSentMs,
                    // Buoc phim cung trung gian: extra xap xi
                    // theo dau/cuoi batch (buoc cuoi dung
                    // extraTo cua batch).
                    extraFromStart = first.batchExtraFromStart,
                    extraFromEnd = first.batchExtraFromEnd,
                    extraToStart = if (toStart ==
                        first.batchToStart
                    ) {
                        first.batchExtraToStart
                    } else {
                        first.batchExtraFromStart
                    },
                    extraToEnd = if (toEnd ==
                        first.batchToEnd
                    ) {
                        first.batchExtraToEnd
                    } else {
                        first.batchExtraFromEnd
                    },
                    batchExtraFromStart =
                        first.batchExtraFromStart,
                    batchExtraFromEnd = first.batchExtraFromEnd,
                    batchExtraToStart = first.batchExtraToStart,
                    batchExtraToEnd = first.batchExtraToEnd,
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

    private fun pushEcho(
        expectation: EchoExpectation,
        insertBeforeBatchId: Int? = null,
    ) {
        if (insertBeforeBatchId == null) {
            expectedEchoes.addLast(expectation)
        } else {
            // v7.13 vong 2: repair hoan sang op sau thay
            // batch goc tai dung vi tri cua no trong hang
            // doi, truoc moi batch ghi sau (op ke tiep da
            // recordEcho truoc khi pending retry chay).
            // Echo that den theo thu tu sua doi thuc te:
            // batch goc/partial -> repair -> op sau, ky
            // vong phai cung thu tu do, khong append cuoi
            // hang doi pha FIFO echo batch.
            val index = expectedEchoes.indexOfFirst {
                it.batchId > insertBeforeBatchId
            }
            if (index < 0) {
                expectedEchoes.addLast(expectation)
            } else {
                expectedEchoes.add(index, expectation)
            }
        }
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
        clearDeferredRepair()
        staleEchoes.addAll(expectedEchoes)
        expectedEchoes.clear()
        trimStale()
    }

    private fun setTail(tail: String?) {
        // Duoi theo doi luu NFC ke ca khi van ban ngoai dan
        // vao o dang phan ra: moi so sanh/dropLast theo
        // display NFC nhat quan.
        committedTail = tail?.let { nfc(it).takeLast(TAIL_MAX) }
    }

    /**
     * Bo hau to duoi theo doi tuong ung [displayLength] ky
     * tu NFC da xoa (count that trong editor co the lon hon
     * khi phan ra, khong dropLast theo count that keo theo
     * ky tu truoc).
     */
    private fun dropTailDisplay(displayLength: Int) {
        committedTail?.let {
            setTail(it.dropLast(displayLength.coerceAtLeast(0)))
        }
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
        // Vi tri trung gian cua tung buoc thuc thi trong batch
        // (delete roi commit): editor controlled tach batch
        // echo tung buoc (2 -> 1 -> 2) thay vi net (2 -> 2),
        // ky vong phai co san tung buoc ngay tu dau, khong chi
        // expand khi phim cung. Echo gop van khop composite.
        intermediateSteps: List<Pair<Int, Int>> = emptyList(),
        unknownIntermediateSteps: List<Pair<Int, Int>> =
            emptyList(),
        // Extra gia dinh NFD tai diem dau/cuoi va tung diem
        // trung gian (cap extraStart/extraEnd cung thu tu
        // intermediateSteps).
        extraFromStart: ExtraParts = ExtraParts(),
        extraFromEnd: ExtraParts = extraFromStart,
        extraToStart: ExtraParts = ExtraParts(),
        extraToEnd: ExtraParts = extraToStart,
        intermediateExtras: List<Pair<ExtraParts, ExtraParts>> =
            emptyList(),
        // v7.13 vong 2: repair thay batch goc [replaceBatchId]
        // tai dung vi tri + tai dung batch-id goc, khong cap
        // id moi (lastCreatedBatchId van la batch op ke tiep
        // da ghi truoc pending retry, pending cua op do
        // khong bi gan nham batch repair).
        replaceBatchId: Int? = null,
    ) {
        // Op moi = da go tiep: clear echo cua lan gui truoc den
        // sau day la stale, khong phai clear cua tin hien tai.
        sendClearBeforeNewTyping = false
        possibleExternalClear = false
        if (replaceBatchId != null) {
            expectedEchoes.removeAll {
                it.batchId == replaceBatchId
            }
        }
        val batchId = replaceBatchId ?: ++batchIdCounter
        val sentMs = nowMsProvider()
        if (replaceBatchId == null) {
            lastBatchSentMs = sentMs
        }
        val pointExtras = listOf(
            extraFromStart to extraFromEnd,
        ) + intermediateExtras + listOf(
            extraToStart to extraToEnd,
        )
        fun extraAt(index: Int): Pair<ExtraParts, ExtraParts> =
            pointExtras.getOrElse(index) {
                extraToStart to extraToEnd
            }
        if (toStart >= 0) {
            val points = listOf(fromStart to fromEnd) +
                intermediateSteps + listOf(toStart to toEnd)
            for (i in 0 until points.lastIndex) {
                pushEcho(
                    EchoExpectation(
                        points[i].first, points[i].second,
                        points[i + 1].first, points[i + 1].second,
                        batchId = batchId,
                        batchFromStart = fromStart,
                        batchFromEnd = fromEnd,
                        batchToStart = toStart,
                        batchToEnd = toEnd,
                        batchSentMs = sentMs,
                        extraFromStart = extraAt(i).first,
                        extraFromEnd = extraAt(i).second,
                        extraToStart = extraAt(i + 1).first,
                        extraToEnd = extraAt(i + 1).second,
                        batchExtraFromStart = extraFromStart,
                        batchExtraFromEnd = extraFromEnd,
                        batchExtraToStart = extraToStart,
                        batchExtraToEnd = extraToEnd,
                    ),
                    insertBeforeBatchId = replaceBatchId,
                )
            }
        } else {
            val points = listOf(
                unknownFromStart to unknownFromEnd,
            ) + unknownIntermediateSteps +
                listOf(unknownToStart to unknownToEnd)
            for (i in 0 until points.lastIndex) {
                pushEcho(
                    EchoExpectation(
                        points[i].first, points[i].second,
                        points[i + 1].first, points[i + 1].second,
                        unknownBase = true,
                        unknownBaseId = currentUnknownBaseId,
                        batchId = batchId,
                        batchFromStart = unknownFromStart,
                        batchFromEnd = unknownFromEnd,
                        batchToStart = unknownToStart,
                        batchToEnd = unknownToEnd,
                        batchSentMs = sentMs,
                        extraFromStart = extraAt(i).first,
                        extraFromEnd = extraAt(i).second,
                        extraToStart = extraAt(i + 1).first,
                        extraToEnd = extraAt(i + 1).second,
                        batchExtraFromStart = extraFromStart,
                        batchExtraFromEnd = extraFromEnd,
                        batchExtraToStart = extraToStart,
                        batchExtraToEnd = extraToEnd,
                    ),
                    insertBeforeBatchId = replaceBatchId,
                )
            }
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
        // v7.1 chi viet lai duoi khac nhau sau tien to chung:
        // co -> co^ chi delete1 + commit o^, co^ -> cook chi
        // delete1 + commit ook. Xoa ca display cu (delete2 +
        // commit lai) tao trang thai trung gian rong va batch
        // net no-op de editor controlled echo tach buoc/reset
        // token giua chung khi go nhanh. Khong cat giua cap
        // surrogate.
        var prefix = 0
        val maxPrefix = minOf(old.length, newDisplay.length)
        while (prefix < maxPrefix &&
            old[prefix] == newDisplay[prefix]
        ) {
            prefix++
        }
        if (prefix > 0 && prefix < old.length &&
            Character.isHighSurrogate(old[prefix - 1])
        ) {
            prefix--
        }
        // Khong cat tien to chung ngay truoc dau ket hop
        // (display dang phan ra): delete phai an tron grapheme
        // chua dau, khong de lai dau ket hop mo coi.
        while (prefix > 0 && prefix < old.length &&
            (Character.getType(old[prefix]) ==
                Character.NON_SPACING_MARK.toInt() ||
                Character.getType(old[prefix]) ==
                Character.ENCLOSING_MARK.toInt())
        ) {
            prefix--
        }
        val deletedSuffix = old.substring(prefix)
        // deleteCount theo don vi that trong editor: da hoc
        // NFD thi o^ xoa 2 (o + dau mu), chua hoc thi hau
        // kiem/echo hoc dang roi sua deleteCount o op sau
        // (analyzeReplaceBefore sua ngay op nay neu doc lai
        // chung minh hau to phan ra truoc khi thuc thi).
        val deleteCount = editorTextLength(deletedSuffix)
        val tailText = newDisplay.substring(prefix)
        val extraBefore = unaccountedExtra
        val extraAfterSync = extraAfter(
            unaccountedPartsOf(newDisplay) -
                unaccountedPartsOf(old),
        )
        val extraPrefix = (extraBefore -
            unaccountedPartsOf(deletedSuffix))
            .coerceNonNegative()
        // Range tuyet doi cho replaceText API34 chi khi con tro
        // biet chac dang o cuoi display (thu gon tai
        // expectedCursor hoac duoi autocomplete bat dau tai do).
        // Range tuyet doi tam tinh theo con tro du doan:
        // Service chi dung replaceText khi anh chup hau
        // to + vung chon extracted chung minh range con
        // dung (extra thanh phan chua biet ma extracted
        // khong doc duoc thi delete+commit tuong doi).
        val rangeKnown = expectedCursor >= 0 &&
            selectionStart == expectedCursor &&
            expectedCursor - deleteCount >= 0
        if (old.isEmpty() && newDisplay.isNotEmpty()) {
            // Doan go moi bat dau tai day: moc nhan dien echo
            // clear tre cua nut gui app (B3).
            segmentStartCursor = fromStart
            segmentStartExtra = extraBefore
            addSegmentCandidate(fromStart, extraBefore)
        }
        lastOpWasBoundary = false
        val ops: List<Op> = if (deleteCount == 0) {
            listOf(
                Op.Append(
                    tailText, selLen,
                    oldDisplay = old, newDisplay = newDisplay,
                ),
            )
        } else {
            listOf(
                Op.Replace(
                    deleteCount, tailText, selLen,
                    replaceStart = if (rangeKnown) {
                        expectedCursor - deleteCount
                    } else {
                        -1
                    },
                    replaceEnd = if (rangeKnown) {
                        selectionEnd
                    } else {
                        -1
                    },
                    oldDisplay = old,
                    newDisplay = newDisplay,
                    keyDeletePresses =
                        graphemeCount(deletedSuffix),
                ),
            )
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
        val editorDelta = editorTextLength(newDisplay) -
            editorTextLength(old)
        expectedCursor = when {
            expectedCursor >= 0 ->
                expectedCursor + editorDelta
            hasSelectionRange ->
                selectionStart + editorDelta
            selectionStart >= 0 && old.isEmpty() ->
                selectionStart + editorTextLength(newDisplay)
            else -> -1
        }
        unaccountedExtra = extraAfterSync
        sentDisplay = newDisplay
        autocompleteTail = false
        selectionStart = expectedCursor
        selectionEnd = expectedCursor
        recordEcho(
            fromStart, fromEnd, expectedCursor, expectedCursor,
            unknownFromStart = unknownFrom,
            unknownFromEnd = unknownFrom + selLen,
            unknownToStart = unknownFrom + editorDelta,
            unknownToEnd = unknownFrom + editorDelta,
            // Hai dang trung gian kha thi: replaceText API34
            // (setSelection vung thay the roi commit) va
            // delete+commit (vung chon truot lui roi commit).
            intermediateSteps = if (deleteCount > 0 &&
                fromStart >= 0
            ) {
                listOf(
                    (fromStart - deleteCount) to fromEnd,
                    (fromStart - deleteCount) to
                        (fromEnd - deleteCount),
                )
            } else {
                emptyList()
            },
            unknownIntermediateSteps = if (deleteCount > 0) {
                listOf(
                    (unknownFrom - deleteCount) to
                        (unknownFrom + selLen),
                    (unknownFrom - deleteCount) to
                        (unknownFrom - deleteCount + selLen),
                )
            } else {
                emptyList()
            },
            extraFromStart = extraBefore,
            extraFromEnd = extraBefore,
            extraToStart = extraAfterSync,
            extraToEnd = extraAfterSync,
            intermediateExtras = if (deleteCount > 0) {
                listOf(
                    extraPrefix to extraBefore,
                    extraPrefix to extraPrefix,
                )
            } else {
                emptyList()
            },
        )
        return ops
    }

    /** So grapheme (code point khong phai dau ket hop). */
    private fun graphemeCount(text: String): Int {
        var count = 0
        var i = 0
        while (i < text.length) {
            val cp = Character.codePointAt(text, i)
            val type = Character.getType(cp)
            if (type != Character.NON_SPACING_MARK.toInt() &&
                type != Character.ENCLOSING_MARK.toInt()
            ) {
                count++
            }
            i += Character.charCount(cp)
        }
        return count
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
        val extraBefore = unaccountedExtra
        val replacingRange = hasSelectionRange
        val extraAfterBoundary = if (replacingRange) {
            unaccountedPartsOf(text)
        } else {
            extraBefore + unaccountedPartsOf(text)
        }
        val committedTailBeforeBoundary = committedTail ?: ""
        if (!lastOpWasBoundary && sentDisplay.isEmpty() &&
            text.any { it.isLetterOrDigit() }
        ) {
            // Boundary dau tien cua doan go (so/chu sau gui
            // tin): moc segment cho echo clear tre. Space/
            // newline/dau cau la separator tiep tuc tin cu,
            // khong ghi moc (tap ve moc do khong phai clear).
            segmentStartCursor = fromStart
            segmentStartExtra = if (replacingRange) {
                ExtraParts()
            } else {
                extraBefore
            }
        }
        lastOpWasBoundary = true
        addSegmentCandidate(fromStart, extraBefore)
        val unknownFrom = unknownCursorOffset
        expectedCursor = when {
            hasSelectionRange ->
                selectionStart + editorTextLength(text)
            expectedCursor >= 0 ->
                expectedCursor + editorTextLength(text)
            selectionStart >= 0 ->
                selectionEnd + editorTextLength(text)
            else -> -1
        }
        unaccountedExtra = extraAfterBoundary
        val tail = committedTail
        setTail(if (tail == null || hasManualSelection) {
            text
        } else {
            tail + text
        })
        selectionStart = expectedCursor
        selectionEnd = expectedCursor
        autocompleteTail = false
        addSegmentCandidate(expectedCursor, extraAfterBoundary)
        recordEcho(
            fromStart, fromEnd, expectedCursor, expectedCursor,
            unknownFromStart = unknownFrom,
            unknownFromEnd = unknownFrom,
            unknownToStart =
                unknownFrom + editorTextLength(text),
            unknownToEnd =
                unknownFrom + editorTextLength(text),
            extraFromStart = if (replacingRange) {
                ExtraParts()
            } else {
                extraBefore
            },
            extraFromEnd = if (replacingRange) {
                ExtraParts()
            } else {
                extraBefore
            },
            extraToStart = extraAfterBoundary,
            extraToEnd = extraAfterBoundary,
        )
        // Hau kiem boundary phan biet space da chen that
        // voi chua chen bang duoi truoc boundary: snapshot
        // ket thuc tail+text la OK ke ca expected lech extra
        // phan ra, ket thuc tail la NOT_DONE. Vung chon tay/
        // duoi khong theo doi thi old/new chi la text.
        val tailBefore = if (replacingRange) {
            ""
        } else {
            committedTailBeforeBoundary
        }
        return listOf(
            Op.Append(
                text, selLen,
                oldDisplay = tailBefore,
                newDisplay = tailBefore + text,
                verifyAlways = true,
            ),
        )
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
        segmentStartCursor = start
        segmentStartExtra = ExtraParts()
        addSegmentCandidate(start, ExtraParts())
        lastOpWasBoundary = false
        moveQueueToStale()
        sentDisplay = display
        expectedCursor = if (start >= 0) {
            start + editorTextLength(display)
        } else {
            -1
        }
        unaccountedExtra = unaccountedPartsOf(display)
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
                unknownToStart = editorTextLength(display),
                unknownToEnd = editorTextLength(display),
                extraFromStart = ExtraParts(),
                extraFromEnd = ExtraParts(),
                extraToStart = unaccountedExtra,
                extraToEnd = unaccountedExtra,
            )
        } else {
            recordEcho(
                fromStart, fromEnd,
                expectedCursor, expectedCursor,
                extraFromStart = ExtraParts(),
                extraFromEnd = ExtraParts(),
                extraToStart = unaccountedExtra,
                extraToEnd = unaccountedExtra,
            )
        }
        return when {
            display.isNotEmpty() ->
                listOf(
                    Op.Append(
                        display, selLen,
                        oldDisplay = "", newDisplay = display,
                    ),
                )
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
        unaccountedExtra = ExtraParts()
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
    fun deleteBefore(
        count: Int,
        // Do dai NFC cua phan da xoa khi [count] la don vi
        // that trong editor (grapheme o^ phan ra count=2,
        // displayLength=1): duoi theo doi bo dung phan NFC.
        deletedDisplayLength: Int = count,
    ): List<Op> {
        if (count <= 0) return emptyList()
        val selLen = knownSelectionLength
        val (fromStart, fromEnd) = predictedFrom()
        val unknownFrom = unknownCursorOffset
        val extraBefore = unaccountedExtra
        val tailBefore = committedTail ?: ""
        val tailSuffix = committedTail
            ?.takeLast(deletedDisplayLength)
        val deletedParts = if (tailSuffix != null &&
            tailSuffix.length == deletedDisplayLength
        ) {
            unaccountedPartsOf(tailSuffix)
        } else {
            partsFromDeletedExtra(
                count - deletedDisplayLength,
            )
        }
        val extraAfterDelete =
            (extraBefore - deletedParts).coerceNonNegative()
        val cursorBefore = expectedCursor
        shiftSelectionBefore(count)
        dropTailDisplay(deletedDisplayLength)
        unaccountedExtra = extraAfterDelete
        recordEcho(
            fromStart, fromEnd, selectionStart, selectionEnd,
            unknownFromStart = unknownFrom,
            unknownFromEnd = unknownFrom,
            unknownToStart = unknownFrom - count,
            unknownToEnd = unknownFrom - count,
            extraFromStart = extraBefore,
            extraFromEnd = extraBefore,
            extraToStart = extraAfterDelete,
            extraToEnd = extraAfterDelete,
        )
        return listOf(
            Op.DeleteBefore(
                count, selLen,
                keyDeletePresses = if (tailSuffix != null &&
                    tailSuffix.length == deletedDisplayLength
                ) {
                    graphemeCount(tailSuffix)
                } else {
                    deletedDisplayLength
                },
                deletedText = if (tailSuffix != null &&
                    tailSuffix.length == deletedDisplayLength
                ) {
                    tailSuffix
                } else {
                    ""
                },
                tailBefore = tailBefore,
                cursorBefore = cursorBefore,
                cursorAfter = selectionStart,
            ),
        )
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
    fun noteReadopted(
        wordLength: Int,
        // Do dai NFC cua chu da xoa khi chu trong editor o
        // dang phan ra (co^ that 3 don vi, display 2).
        wordDisplayLength: Int = wordLength,
        // Chu NFC da xoa de tru extra dung thanh phan.
        wordText: String = "",
    ) {
        val (fromStart, fromEnd) = predictedFrom()
        val unknownFrom = unknownCursorOffset
        val extraBefore = unaccountedExtra
        val extraAfterReadopt = (extraBefore -
            if (wordText.isNotEmpty()) {
                unaccountedPartsOf(wordText)
            } else {
                partsFromDeletedExtra(
                    wordLength - wordDisplayLength,
                )
            }).coerceNonNegative()
        shiftSelectionBefore(wordLength)
        dropTailDisplay(wordDisplayLength)
        sentDisplay = ""
        unaccountedExtra = extraAfterReadopt
        recordEcho(
            fromStart, fromEnd, selectionStart, selectionEnd,
            unknownFromStart = unknownFrom,
            unknownFromEnd = unknownFrom,
            unknownToStart = unknownFrom - wordLength,
            unknownToEnd = unknownFrom - wordLength,
            extraFromStart = extraBefore,
            extraFromEnd = extraBefore,
            extraToStart = extraAfterReadopt,
            extraToEnd = extraAfterReadopt,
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
        val replacingRange = hasSelectionRange
        val (fromStart, fromEnd) = predictedFrom()
        val unknownFrom = unknownCursorOffset
        val extraBefore = unaccountedExtra
        val extraAfterExternal = if (replacingRange) {
            unaccountedPartsOf(text)
        } else {
            extraBefore + unaccountedPartsOf(text)
        }
        addSegmentCandidate(fromStart, extraBefore)
        sentDisplay = ""
        autocompleteTail = false
        expectedCursor = when {
            hasSelectionRange ->
                selectionStart + editorTextLength(text)
            expectedCursor >= 0 ->
                expectedCursor + editorTextLength(text)
            selectionStart >= 0 ->
                selectionEnd + editorTextLength(text)
            else -> -1
        }
        unaccountedExtra = extraAfterExternal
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
            unknownToStart =
                unknownFrom + editorTextLength(text),
            unknownToEnd =
                unknownFrom + editorTextLength(text),
            extraFromStart =
                if (replacingRange) ExtraParts() else extraBefore,
            extraFromEnd =
                if (replacingRange) ExtraParts() else extraBefore,
            extraToStart = extraAfterExternal,
            extraToEnd = extraAfterExternal,
        )
    }

    /** Xoa ngoai duong go (hoan tac nhan giu, xoa emoji trigger). */
    fun noteExternalDelete(
        count: Int,
        deletedDisplayLength: Int = count,
    ) {
        if (count <= 0) return
        val (fromStart, fromEnd) = predictedFrom()
        val unknownFrom = unknownCursorOffset
        val extraBefore = unaccountedExtra
        val extraAfterDelete = (extraBefore -
            partsFromDeletedExtra(
                count - deletedDisplayLength,
            )).coerceNonNegative()
        shiftSelectionBefore(count)
        dropTailDisplay(deletedDisplayLength)
        unaccountedExtra = extraAfterDelete
        recordEcho(
            fromStart, fromEnd, selectionStart, selectionEnd,
            unknownFromStart = unknownFrom,
            unknownFromEnd = unknownFrom,
            unknownToStart = unknownFrom - count,
            unknownToEnd = unknownFrom - count,
            extraFromStart = extraBefore,
            extraFromEnd = extraBefore,
            extraToStart = extraAfterDelete,
            extraToEnd = extraAfterDelete,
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
        // v7.1 Service goi TRUOC performEditorAction/phim
        // Enter: quen token truoc khi app gui+xoa, echo/onChange
        // tre sau clear khong con token de hoi chu cuoi.
        awaitingSendClear = true
        sendClearBeforeNewTyping = true
        possibleExternalClear = false
        val (fromStart, fromEnd) = predictedFrom()
        val unknownFrom = unknownCursorOffset
        val unknownBaseId = currentUnknownBaseId
        possibleClearFrom = fromStart
        possibleClearUnknownOffset = unknownFrom
        possibleClearBaseId = unknownBaseId
        possibleClearExtra = unaccountedExtra
        segmentStartCursor = -1
        segmentStartExtra = ExtraParts()
        segmentStartCandidates.clear()
        lastStaleClearOldStart = -1
        lastOpWasBoundary = false
        sentDisplay = ""
        autocompleteTail = false
        expectedCursor = -1
        selectionStart = -1
        selectionEnd = -1
        unaccountedExtra = ExtraParts()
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
                    extraFromStart = possibleClearExtra,
                    extraFromEnd = possibleClearExtra,
                    batchExtraFromStart = possibleClearExtra,
                    batchExtraFromEnd = possibleClearExtra,
                )
            } else {
                EchoExpectation(
                    unknownFrom, unknownFrom, 0, 0,
                    unknownBase = true,
                    unknownBaseId = unknownBaseId,
                    batchId = ++batchIdCounter,
                    clearToZero = true,
                    batchSentMs = sentMs,
                    extraFromStart = possibleClearExtra,
                    extraFromEnd = possibleClearExtra,
                    batchExtraFromStart = possibleClearExtra,
                    batchExtraFromEnd = possibleClearExtra,
                )
            },
        )
        trimStale()
        newUnknownBase()
        setTail("")
    }

    /**
     * Enter NEWLINE: token da chot truoc khi commit newline,
     * nhung app co the dung newline lam gui+xoa sach. Danh dau
     * de finish/restart khong ghi lai va clear ke tiep duoc
     * coi la gui tin; go tiep binh thuong thi co tu tat trong
     * recordEcho.
     */
    fun notePossibleExternalClear() {
        possibleExternalClear = true
        // B3: ghi ung vien clear stale ngay tai con tro sau
        // newline + ky vong clear vao stale. Go tiep (aa)
        // tat co possibleExternalClear trong recordEcho
        // nhung ung vien/ky vong con: echo clear den sau aa
        // van nhan dien va shift trang thai ve goc 0, token
        // aa giu nguyen de ns ra an co dau sac thay vi ans
        // co dau mu. Newline thuong khong co echo clear thi
        // ung vien chi khop transition ve (0,0) dung oldSel
        // nay, tap that settled bi guard o onSelection chan.
        val (fromStart, fromEnd) = predictedFrom()
        possibleClearFrom = fromStart
        possibleClearUnknownOffset = unknownCursorOffset
        possibleClearBaseId = currentUnknownBaseId
        possibleClearExtra = unaccountedExtra
        val already = staleEchoes.any {
            it.clearToZero &&
                ((fromStart >= 0 && !it.unknownBase &&
                    it.fromStart == fromStart) ||
                    (fromStart < 0 && it.unknownBase &&
                        it.unknownBaseId ==
                        currentUnknownBaseId &&
                        it.fromStart == unknownCursorOffset))
        }
        if (!already) {
            staleEchoes.addLast(
                if (fromStart >= 0) {
                    EchoExpectation(
                        fromStart, fromEnd, 0, 0,
                        batchId = ++batchIdCounter,
                        clearToZero = true,
                        batchSentMs = nowMsProvider(),
                        extraFromStart = possibleClearExtra,
                        extraFromEnd = possibleClearExtra,
                        batchExtraFromStart = possibleClearExtra,
                        batchExtraFromEnd = possibleClearExtra,
                    )
                } else {
                    EchoExpectation(
                        unknownCursorOffset,
                        unknownCursorOffset, 0, 0,
                        unknownBase = true,
                        unknownBaseId = currentUnknownBaseId,
                        batchId = ++batchIdCounter,
                        clearToZero = true,
                        batchSentMs = nowMsProvider(),
                        extraFromStart = possibleClearExtra,
                        extraFromEnd = possibleClearExtra,
                        batchExtraFromStart = possibleClearExtra,
                        batchExtraFromEnd = possibleClearExtra,
                    )
                },
            )
            trimStale()
        }
    }

    private fun clearClearCandidate() {
        possibleClearFrom = -1
        possibleClearUnknownOffset = -1
        possibleClearBaseId = -1
        possibleClearExtra = ExtraParts()
    }

    enum class ReadbackVerdict {
        OK,
        DELETE_SWALLOWED,
        COMMIT_SWALLOWED,

        /**
         * Lenh tra false/throw va anh chup chung minh chua
         * lam gi: con display cu + con tro cu. Caller
         * fallback delete+commit dung 1 lan.
         * False/throw-sau-khi-da-lam la OK, khong gui lai
         * nhan doi.
         */
        NOT_DONE,

        /** Lam mot phan chung minh duoc, repair theo plan. */
        PARTIAL,
        UNKNOWN,
    }

    enum class AppendReadbackVerdict {
        OK,
        NOT_DONE,
        PARTIAL,
        UNKNOWN,
    }

    enum class DeleteReadbackVerdict {
        OK,
        NOT_DONE,
        PARTIAL,
        UNKNOWN,
    }

    /**
     * Ke hoach repair partial da chung minh bang anh chup:
     * xoa [deleteCount] don vi that truoc con tro roi
     * commit [text] de display thuc te [actualDisplay]
     * thanh display ky vong. [oldCursor]/[actualCursor]/
     * [expectedCursor] la vi tri du doan de ghi ky vong
     * echo repair, -1 khi chua biet vi tri tuyet doi.
     */
    data class RepairPlan(
        val deleteCount: Int,
        val text: String,
        val actualDisplay: String,
        val oldCursor: Int = -1,
        val actualCursor: Int = -1,
        val expectedCursor: Int = -1,
        val expectedDisplay: String = "",
    )

    /**
     * Hoc dang editor tu hau to anh chup tuong duong
     * [display] theo tung ky tu/thanh phan. Chi goi khi
     * hau to da chung minh la chu cua minh (verdict
     * OK/NOT_DONE/PARTIAL), khong hoc tu van ban la.
     */
    private fun learnFormFromSuffix(
        snapshot: String,
        display: String,
        cursorProvesNfc: Boolean = false,
    ) {
        learnFormFromRawSuffix(snapshot, display)
    }

    /**
     * Hoc dang editor tu anh chup da chung minh, tra do
     * dich con tro ky vong do hoc dang (de noi goi dich
     * RepairPlan da tinh truoc khi hoc theo cung delta).
     *
     * v7.5 vong 2 (tester FAIL): classify verdict repair
     * (PARTIAL/NOT_DONE/DELETE_SWALLOWED/COMMIT_SWALLOWED)
     * KHONG tu hoc dang nua. Hoc ngay trong classify lam
     * classify khong idempotent: anh chup NFD dau thanh bi
     * cat (chao->chao sac huyen, actual cha+U+0300 thieu o)
     * classify cua so ngan PARTIAL plan dung, hoc dang
     * a+huyen dich expectedCursor/editorTextLength, mo
     * rong cua so classify lai cung editor thanh UNKNOWN
     * plan null, bo repair; co con tro ngay thi
     * partialReplaceRepair sau classify cung null vi
     * expectedCursorPos cu lech dang da hoc. Nay classify
     * verdict repair la ham thuan (goi bao nhieu lan, cua
     * so ngan/dai, co/khong con tro deu cung verdict/plan),
     * Service chi goi ham nay mot lan khi da quyet dinh
     * repair that (khong hoan pending), truoc khi thuc thi
     * repair de echo/con tro repair dung do dai that.
     * Verdict OK van hoc ngay trong classify vi display
     * dich da xac nhan nam trong editor.
     */
    fun noteReadbackForm(
        snapshot: String,
        display: String,
        expectedDisplay: String = display,
    ): Int {
        // v7.13 vong 2: delta tinh theo display dich cua
        // op dang repair, khong theo expectedCursor hien
        // tai. Repair hoan pending chay o op sau khi model
        // da tien sang display ke tiep (extra khac display
        // pending): delta theo expectedCursor = 0 lam plan
        // repair/echo dich sai do dai dang phan ra (NFD
        // í dich 1 thay vi 2, echo repair mismatch).
        val beforeLength = editorTextLength(expectedDisplay)
        learnFormFromSuffix(snapshot, display)
        return editorTextLength(expectedDisplay) -
            beforeLength
    }

    /**
     * Dich RepairPlan theo delta hoc dang
     * [noteReadbackForm]: chi con tro dich ky vong dich
     * theo extra dang vua hoc cua display moi; con tro cu/
     * thuc te la vi tri raw da nam trong editor, khong doi
     * (vd partial nguoiwf: plan truoc hoc old=actual=
     * expected=5, hoc dau thanh delta=1 thi plan dung la
     * old=actual=5, expected=6 nhu plan tinh sau khi hoc
     * truoc day; dich ca ba lam echo repair lech mismatch).
     */
    fun shiftRepairPlan(
        plan: RepairPlan,
        delta: Int,
    ): RepairPlan {
        if (delta == 0 || plan.expectedCursor < 0) return plan
        return plan.copy(
            expectedCursor = plan.expectedCursor + delta,
        )
    }

    /**
     * Con tro thuc te gan vi tri du doan trong bien extra
     * chua biet + lech dang tung ky tu: vi tri du doan da
     * tinh dang da hoc, extra thanh phan chua biet chi
     * cong them, ky tu lech quy luat co the tru toi da
     * extra toi da cua display.
     */
    private fun cursorNear(
        actualCursor: Int,
        predicted: Int,
        display: String,
    ): Boolean {
        if (actualCursor < 0 || predicted < 0) return false
        val tolerance = unaccountedExtra.maxExtra +
            fullDecomposedExtra(display)
        return actualCursor in
            (predicted - tolerance)..(predicted + tolerance)
    }

    /**
     * Anh chup chung minh display dung o con tro thuc te
     * ma con tro du doan con lech nho (extra tung ky tu/
     * ky tu thua truoc display): dich con tro + dich
     * batch cuoi theo con tro thuc te, khong sua text.
     * Chi khi expectedCursorPos la con tro hien tai (khong
     * phai op pending cu da co op moi chong len).
     */
    private fun noteVerifiedCursorDelta(
        actualCursor: Int,
        wasCurrentExpected: Boolean,
        display: String,
    ) {
        if (!wasCurrentExpected || actualCursor < 0 ||
            expectedCursor < 0
        ) {
            return
        }
        val delta = actualCursor - expectedCursor
        val tolerance = unaccountedExtra.maxExtra +
            fullDecomposedExtra(display) + 1
        if (delta != 0 && kotlin.math.abs(delta) <= tolerance) {
            applyActualExtraCorrection(delta)
        }
    }

    /**
     * Phan tich anh chup truoc con tro TRUOC khi thuc thi
     * Replace: hoc dang tung ky tu cua display cu ngay,
     * deleteCount theo do dai that cua hau to sap xoa
     * (o^ phan ra xoa 2, co sac tone-only xoa 2 gom co^ +
     * dau sac, khong xoa rieng dau ket hop). Hoc dang lam
     * dich con tro thi bo range tuyet doi tinh truoc khi
     * hoc, dung delete+commit tuong doi. Anh chup khong
     * khop display cu giu nguyen op.
     */
    fun analyzeReplaceBefore(
        snapshot: String?,
        op: Op.Replace,
    ): Op.Replace {
        if (snapshot == null || op.oldDisplay.isEmpty()) {
            return op
        }
        if (!nfc(snapshot).endsWith(op.oldDisplay)) return op
        val cursorBeforeLearn = expectedCursor
        learnFormFromRawSuffix(snapshot, op.oldDisplay)
        val prefixLength =
            (op.newDisplay.length - op.text.length)
                .coerceIn(0, op.oldDisplay.length)
        val deletedSuffix =
            op.oldDisplay.substring(prefixLength)
        val actualDelete =
            suffixActualLength(snapshot, deletedSuffix)
                ?: return op
        return if (actualDelete != op.deleteCount ||
            expectedCursor != cursorBeforeLearn
        ) {
            op.copy(
                deleteCount = actualDelete,
                replaceStart = -1,
                replaceEnd = -1,
            )
        } else {
            op
        }
    }

    /** Cac dang chen mot phan cua [text] co the xay ra. */
    private fun insertedVariants(text: String): Set<String> {
        val variants = mutableSetOf<String>()
        for (i in 0..text.length) {
            variants.add(text.take(i))
        }
        val decomposed = nfd(text)
        for (j in 0..decomposed.length) {
            variants.add(nfc(decomposed.take(j)))
        }
        // Chen chi phan cuoi (insert-only co^ + k): replace
        // partial chi ap dung ky tu cuoi cua duoi moi.
        for (i in 1 until text.length) {
            variants.add(text.takeLast(i))
        }
        return variants
    }

    /**
     * Ung vien display thuc te sau Replace partial: xoa
     * mot phan hau to cu (theo NFC hoac tung don vi phan
     * ra, vd xoa 1 don vi cua o^ phan ra con o) roi chen
     * mot phan duoi moi (truncated/insert-only). Loai
     * display cu/moi/corrupted/tien to chung vi cac dang
     * do da co verdict rieng.
     */
    private fun replacePartialCandidates(
        op: Op.Replace,
    ): Set<String> {
        val prefixLength =
            (op.newDisplay.length - op.text.length)
                .coerceIn(0, op.oldDisplay.length)
        val prefix = op.oldDisplay.substring(0, prefixLength)
        val deletedSuffix =
            op.oldDisplay.substring(prefixLength)
        val remaining = mutableSetOf<String>()
        for (j in 0..deletedSuffix.length) {
            remaining.add(prefix + deletedSuffix.dropLast(j))
        }
        val decomposedDeleted = nfd(deletedSuffix)
        for (j in 1..decomposedDeleted.length) {
            remaining.add(
                prefix + nfc(decomposedDeleted.dropLast(j)),
            )
        }
        val decomposedOld = nfd(op.oldDisplay)
        for (j in 1..decomposedOld.length) {
            remaining.add(nfc(decomposedOld.dropLast(j)))
        }
        val candidates = mutableSetOf<String>()
        for (base in remaining) {
            for (inserted in insertedVariants(op.text)) {
                candidates.add(base + inserted)
            }
        }
        // v7.13 vong 2 case may that dao marker: editor
        // controlled viet lai display thanh marker chen
        // truoc nguyen am/glide/coda cuoi va mat dau
        // (laij -> laji, nayf -> nafy, cuar -> cura,
        // cungx -> cuxng/cucng). Anh chup dang nay truoc
        // day UNKNOWN nen khong repair, chu sai o lai.
        // Ung vien partial dac trung: display cu chen
        // marker thanh (s/f/r/x/j dung dau cua display
        // moi) hoac chu dau display cu (cucng) sau tien
        // to chung; hau kiem hoan pending settle moi
        // repair, snapshot stale dang nay ma editor that
        // da dung thi pending doc OK khong sua nhan doi.
        val toneMarker = op.text.firstNotNullOfOrNull { ch ->
            nfd(ch.toString()).firstNotNullOfOrNull { mark ->
                when (mark.code) {
                    0x0301 -> 's'
                    0x0300 -> 'f'
                    0x0309 -> 'r'
                    0x0303 -> 'x'
                    0x0323 -> 'j'
                    else -> null
                }
            }
        }
        if (toneMarker != null &&
            op.oldDisplay.length >= 2 &&
            op.newDisplay.length == op.oldDisplay.length
        ) {
            val insertedLetters = setOf(
                toneMarker,
                toneMarker.uppercaseChar(),
                op.oldDisplay.first(),
            )
            for (letter in insertedLetters) {
                for (pos in prefixLength + 1..
                    op.oldDisplay.length
                ) {
                    candidates.add(
                        op.oldDisplay.substring(0, pos) +
                            letter +
                            op.oldDisplay.substring(pos),
                    )
                }
            }
        }
        candidates.remove(op.oldDisplay)
        candidates.remove(op.newDisplay)
        candidates.remove(op.oldDisplay + op.text)
        candidates.remove(prefix)
        candidates.remove("")
        return candidates
    }

    /** Plan bien display thuc te thanh display ky vong. */
    private fun repairPlanFromCandidate(
        candidate: String,
        rawSnapshot: String,
        oldDisplay: String,
        newDisplay: String,
        expectedCursorPos: Int,
    ): RepairPlan {
        var prefix = 0
        val maxPrefix = minOf(candidate.length, newDisplay.length)
        while (prefix < maxPrefix &&
            candidate[prefix] == newDisplay[prefix]
        ) {
            prefix++
        }
        if (prefix > 0 && prefix < candidate.length &&
            Character.isHighSurrogate(candidate[prefix - 1])
        ) {
            prefix--
        }
        while (prefix > 0 && prefix < candidate.length &&
            (Character.getType(candidate[prefix]) ==
                Character.NON_SPACING_MARK.toInt() ||
                Character.getType(candidate[prefix]) ==
                Character.ENCLOSING_MARK.toInt())
        ) {
            prefix--
        }
        val deleteSuffix = candidate.substring(prefix)
        val deleteCount = if (deleteSuffix.isEmpty()) {
            0
        } else {
            suffixActualLength(rawSnapshot, deleteSuffix)
                ?: editorTextLength(deleteSuffix)
        }
        val candidateRawLength =
            suffixActualLength(rawSnapshot, candidate)
                ?: candidate.length
        return RepairPlan(
            deleteCount = deleteCount,
            text = newDisplay.substring(prefix),
            actualDisplay = candidate,
            oldCursor = if (expectedCursorPos >= 0) {
                expectedCursorPos -
                    editorTextLength(newDisplay) +
                    editorTextLength(oldDisplay)
            } else {
                -1
            },
            actualCursor = if (expectedCursorPos >= 0) {
                expectedCursorPos -
                    editorTextLength(newDisplay) +
                    candidateRawLength
            } else {
                -1
            },
            expectedCursor = expectedCursorPos,
            expectedDisplay = newDisplay,
        )
    }

    /**
     * Chung minh partial Replace tu anh chup: hau to anh
     * chup dung ung vien display thuc te va (con tro thuc
     * te khop ung vien, hoac khong co con tro nhung ung
     * vien du dac trung/lenh da false/throw). Con tro biet
     * ma khong khop ung vien thi khong sua mu.
     */
    fun partialReplaceRepair(
        beforeCursor: String?,
        op: Op.Replace,
        actualCursor: Int = -1,
        expectedCursorPos: Int = -1,
        commandFailed: Boolean = false,
    ): RepairPlan? {
        if (beforeCursor == null) return null
        val snapshot = nfc(beforeCursor)
        val candidates = replacePartialCandidates(op)
            .filter { snapshot.endsWith(it) }
            .sortedByDescending { it.length }
        for (candidate in candidates) {
            val rawLength =
                suffixActualLength(beforeCursor, candidate)
                    ?: continue
            if (actualCursor >= 0 && expectedCursorPos >= 0) {
                val displayStart = expectedCursorPos -
                    editorTextLength(op.newDisplay)
                // Chi extra chua biet cua chu TRUOC display
                // moi lam lech diem bat dau display; extra
                // cua chinh display da nam trong rawLength
                // ung vien, khong cong trung vao tolerance
                // keo ung vien ngan hon display that (c trong
                // anh chup co) cung khop con tro.
                val tolerance = (unaccountedExtra -
                    unaccountedPartsOf(op.newDisplay))
                    .coerceNonNegative().maxExtra
                val actualStart = actualCursor - rawLength
                if (actualStart !in
                    (displayStart - tolerance)..
                    (displayStart + tolerance)
                ) {
                    continue
                }
            } else {
                val distinctive = commandFailed ||
                    candidate.startsWith(op.oldDisplay) ||
                    candidate.length >= op.oldDisplay.length ||
                    candidate.length > op.newDisplay.length
                if (!distinctive) continue
            }
            return repairPlanFromCandidate(
                candidate, beforeCursor,
                op.oldDisplay, op.newDisplay,
                expectedCursorPos,
            )
        }
        return null
    }

    /**
     * Phan loai anh chup truoc con tro sau mot Replace
     * (replaceText API34 hoac delete+commit fallback,
     * false/throw deu vao day nhu nhau, khong fallback
     * mu truoc hau kiem):
     * - display moi o con tro dich: OK (gom false/throw
     *   sau khi da lam, khong gui lai nhan doi).
     * - display cu o con tro cu + lenh false/throw:
     *   NOT_DONE, fallback delete+commit dung 1 lan.
     *   Lenh true ma anh chup cu la UNKNOWN tru khi Service
     *   bat notDonePossible + extracted tuoi xac nhan
     *   true-not-do (vong 5), sua mu se nhan doi.
     * - display cu + duoi moi: DELETE_SWALLOWED.
     * - chi tien to chung: COMMIT_SWALLOWED.
     * - ung vien partial chung minh duoc: PARTIAL, repair
     *   theo [partialReplaceRepair] dung 1 lan.
     * Anh chup chung minh dang chu thi hoc dang tung ky
     * tu ngay trong ham nay.
     */
    fun classifyReplaceReadback(
        beforeCursor: String?,
        op: Op.Replace,
        actualCursor: Int = -1,
        expectedCursorPos: Int = -1,
        commandFailed: Boolean = false,
        // Ung vien NOT_DONE khi lenh tra true nhung co the
        // true-not-do: Service chi bat khi extracted tuoi
        // xac nhan duoc, mac dinh = commandFailed giu nguyen
        // ngu nghia cu (true + anh chup cu = UNKNOWN).
        notDonePossible: Boolean = commandFailed,
    ): ReadbackVerdict {
        if (beforeCursor == null) return ReadbackVerdict.UNKNOWN
        val wasCurrentExpected =
            expectedCursorPos >= 0 &&
                expectedCursorPos == expectedCursor
        val snapshot = nfc(beforeCursor)
        val prefixLength =
            (op.newDisplay.length - op.text.length)
                .coerceIn(0, op.oldDisplay.length)
        val prefix = op.oldDisplay.substring(0, prefixLength)
        val corrupted = op.oldDisplay + op.text
        val oldCursorPredicted = expectedCursorPos -
            editorTextLength(op.newDisplay) +
            editorTextLength(op.oldDisplay)
        val corruptedCursorPredicted = oldCursorPredicted +
            editorTextLength(op.text)
        val prefixCursorPredicted = expectedCursorPos -
            editorTextLength(op.text)
        val hasCursor = actualCursor >= 0 &&
            expectedCursorPos >= 0
        // v7.5 (video may that whatsapp -> wwh): ung vien
        // partial la hau to DAI HON va dac trung hon tien to
        // chung/display cu, phai xet truoc COMMIT_SWALLOWED/
        // NOT_DONE chi dua hau to ngan. Rewrite modifier o
        // dau token (u+horn -> wh, a+breve -> awh, d- -> ddh,
        // o^ sac -> oosh...) co tien to chung RONG: anh chup
        // partial "w" (commit bi cat) truoc day khop
        // endsWith("") cua COMMIT_SWALLOWED khi khong doc
        // duoc con tro tuyet doi (van ban dai hon cua so hau
        // kiem + extracted khong cho selection), repair chen
        // lai tron "wh" thanh "wwh". Cook khong dinh vi tien
        // to chung "c" khong khop hau to "coo". Nguyen tac
        // chung moi phim modifier/dau: hau to khop dai nhat
        // thang, khong va rieng whatsapp.
        val partialPlan = partialReplaceRepair(
            beforeCursor, op, actualCursor,
            expectedCursorPos, notDonePossible,
        )
        val verdict: ReadbackVerdict = when {
            // Con tro cu + lenh false/throw la chung minh
            // chua lam ke ca hau to trung display moi
            // (chu lap lai), xet truoc OK.
            notDonePossible && hasCursor &&
                cursorNear(
                    actualCursor, oldCursorPredicted,
                    op.oldDisplay,
                ) && !cursorNear(
                    actualCursor, expectedCursorPos,
                    op.newDisplay,
                ) && snapshot.endsWith(op.oldDisplay) ->
                ReadbackVerdict.NOT_DONE
            // Delete bi nuot xet truoc OK: dang hong co the
            // trung hau to dang dung khi chu lap lai.
            op.text.isNotEmpty() &&
                snapshot.endsWith(corrupted) &&
                (!hasCursor || cursorNear(
                    actualCursor, corruptedCursorPredicted,
                    corrupted,
                )) ->
                ReadbackVerdict.DELETE_SWALLOWED
            // Partial con thua ky tu truoc display moi
            // (xoa 1 don vi NFD cua u+horn con "u" roi chen
            // "wh" thanh "uwh"): hau to trung display moi
            // nhung con tro thuc te vuot dich dung phan thua,
            // xet PARTIAL truoc OK keo de lai chu thua. Chi
            // khi co con tro chung minh phan thua; khong con
            // tro thi khong phan biet duoc voi chu truoc token.
            partialPlan != null && hasCursor &&
                actualCursor > expectedCursorPos &&
                partialPlan.actualDisplay.length >
                op.newDisplay.length &&
                partialPlan.actualDisplay
                    .endsWith(op.newDisplay) &&
                snapshot.endsWith(partialPlan.actualDisplay) ->
                ReadbackVerdict.PARTIAL
            op.newDisplay.isNotEmpty() &&
                snapshot.endsWith(op.newDisplay) &&
                !(notDonePossible &&
                    snapshot.endsWith(op.oldDisplay) &&
                    !snapshot.endsWith(corrupted) &&
                    hasCursor && cursorNear(
                        actualCursor, oldCursorPredicted,
                        op.oldDisplay,
                    ) && !cursorNear(
                        actualCursor, expectedCursorPos,
                        op.newDisplay,
                    )) &&
                (!hasCursor || cursorNear(
                    actualCursor, expectedCursorPos,
                    op.newDisplay,
                )) ->
                ReadbackVerdict.OK
            // Partial truoc COMMIT_SWALLOWED/NOT_DONE hau to
            // ngan (v7.5, xem partialPlan o tren): commit bi
            // cat/chen phan cuoi phai sua dung phan thieu,
            // khong chen lai tron duoi moi nhan doi ky tu dau.
            // Commit bi nuot that (chi con tien to chung)
            // khong co ung vien partial (ung vien loai tien
            // to chung/rong) nen van roi xuong nhanh duoi.
            // Chi thang khi ung vien DAI HON hau to canh tranh:
            // anh chup con display cu "co" (NOT_DONE, hau to
            // dai 2) khong duoc thua ung vien partial ngan
            // "o" (phan ra cua "o+" trong duoi moi) keo repair
            // xoa o chen lai "co+" thanh "cco+".
            partialPlan != null &&
                !(notDonePossible &&
                    snapshot.endsWith(op.oldDisplay) &&
                    partialPlan.actualDisplay.length <=
                    op.oldDisplay.length) &&
                partialPlan.actualDisplay.length > prefix.length ->
                ReadbackVerdict.PARTIAL
            op.text.isNotEmpty() &&
                snapshot.endsWith(prefix) &&
                !snapshot.endsWith(op.oldDisplay) &&
                (!hasCursor || cursorNear(
                    actualCursor, prefixCursorPredicted,
                    prefix,
                )) ->
                ReadbackVerdict.COMMIT_SWALLOWED
            notDonePossible &&
                snapshot.endsWith(op.oldDisplay) &&
                !snapshot.endsWith(op.newDisplay) &&
                (!hasCursor || cursorNear(
                    actualCursor, oldCursorPredicted,
                    op.oldDisplay,
                )) ->
                ReadbackVerdict.NOT_DONE
            // Ung vien partial ngan hon hau to canh tranh
            // nhung khong nhanh nao khac khop: van PARTIAL
            // nhu truoc v7.5 thay vi UNKNOWN bo sua.
            partialPlan != null ->
                ReadbackVerdict.PARTIAL
            op.newDisplay.isEmpty() &&
                !snapshot.endsWith(op.oldDisplay) &&
                partialPlan == null &&
                (!hasCursor || cursorNear(
                    actualCursor, expectedCursorPos,
                    op.oldDisplay,
                )) ->
                ReadbackVerdict.OK
            else -> ReadbackVerdict.UNKNOWN
        }
        // Verdict repair khong hoc dang o day (idempotent,
        // xem noteReadbackForm); OK da xac nhan moi hoc.
        when (verdict) {
            ReadbackVerdict.OK -> {
                learnFormFromSuffix(
                    beforeCursor, op.newDisplay,
                )
                noteVerifiedCursorDelta(
                    actualCursor, wasCurrentExpected,
                    op.newDisplay,
                )
            }
            else -> Unit
        }
        return verdict
    }

    /**
     * Do dai that cua hau to sap xoa trong anh chup
     * NOT_DONE/DELETE_SWALLOWED: doc thang tu hau to raw
     * thay vi du doan dang chua hoc (o^ chen vao dang
     * phan ra dai 2 du du doan 1, repair xoa thieu se lap
     * lai dang hong roi abandon token).
     */
    fun actualDeletedSuffixLength(
        snapshot: String,
        op: Op.Replace,
    ): Int {
        val prefixLength =
            (op.newDisplay.length - op.text.length)
                .coerceIn(0, op.oldDisplay.length)
        val deletedSuffix =
            op.oldDisplay.substring(prefixLength)
        return suffixActualLength(snapshot, deletedSuffix)
            ?: editorTextLength(deletedSuffix)
    }

    /**
     * Plan repair DELETE_SWALLOWED: xoa tron hau to cu
     * + duoi moi da chen theo do dai raw thuc te trong
     * anh chup, roi commit lai duoi moi.
     */
    fun deleteSwallowedRepairPlan(
        snapshot: String,
        op: Op.Replace,
        expectedCursorPos: Int,
    ): RepairPlan {
        val prefixLength =
            (op.newDisplay.length - op.text.length)
                .coerceIn(0, op.oldDisplay.length)
        val deletedSuffix =
            op.oldDisplay.substring(prefixLength)
        val corruptedSuffix = deletedSuffix + op.text
        val totalDelete =
            suffixActualLength(snapshot, corruptedSuffix)
                ?: (editorTextLength(deletedSuffix) +
                    editorTextLength(op.text))
        val tailActual =
            suffixActualLength(snapshot, op.text)
                ?: editorTextLength(op.text)
        val oldCursor = if (expectedCursorPos >= 0) {
            expectedCursorPos -
                editorTextLength(op.newDisplay) +
                editorTextLength(op.oldDisplay)
        } else {
            -1
        }
        return RepairPlan(
            deleteCount = totalDelete,
            text = op.text,
            actualDisplay = op.oldDisplay + op.text,
            oldCursor = oldCursor,
            actualCursor = if (oldCursor >= 0) {
                oldCursor + tailActual
            } else {
                -1
            },
            expectedCursor = expectedCursorPos,
            expectedDisplay = op.newDisplay,
        )
    }

    /**
     * Chung minh partial Append: hau to anh chup la
     * display cu + mot phan text chen (truncated/chen
     * phan cuoi), con tro khop ung vien hoac hau to du
     * dac trung khi khong co con tro.
     */
    fun partialAppendRepair(
        beforeCursor: String?,
        op: Op.Append,
        actualCursor: Int = -1,
        expectedCursorPos: Int = -1,
        commandFailed: Boolean = false,
    ): RepairPlan? {
        if (beforeCursor == null || op.text.isEmpty()) {
            return null
        }
        val effectiveNew = if (op.newDisplay.isNotEmpty()) {
            op.newDisplay
        } else {
            nfc(op.text)
        }
        val snapshot = nfc(beforeCursor)
        val candidates = mutableSetOf<String>()
        for (inserted in insertedVariants(op.text)) {
            candidates.add(op.oldDisplay + inserted)
            if (op.oldDisplay.isEmpty()) {
                candidates.add(inserted)
            }
        }
        candidates.remove(op.oldDisplay)
        candidates.remove(effectiveNew)
        candidates.remove("")
        val matching = candidates
            .filter { snapshot.endsWith(it) }
            .sortedByDescending { it.length }
        for (candidate in matching) {
            val rawLength =
                suffixActualLength(beforeCursor, candidate)
                    ?: continue
            if (actualCursor >= 0 && expectedCursorPos >= 0) {
                val displayStart = expectedCursorPos -
                    editorTextLength(effectiveNew)
                val tolerance = (unaccountedExtra -
                    unaccountedPartsOf(effectiveNew))
                    .coerceNonNegative().maxExtra
                val actualStart = actualCursor - rawLength
                if (actualStart !in
                    (displayStart - tolerance)..
                    (displayStart + tolerance)
                ) {
                    continue
                }
            } else {
                val distinctive = commandFailed ||
                    op.oldDisplay.isNotEmpty() ||
                    op.text.length > 1
                if (!distinctive) continue
            }
            return repairPlanFromCandidate(
                candidate, beforeCursor,
                op.oldDisplay, effectiveNew,
                expectedCursorPos,
            )
        }
        return null
    }

    /**
     * Phan loai anh chup sau Append, moi do dai van ban:
     * OK khi display moi o con tro dich, NOT_DONE khi
     * lenh false/throw va con tro con o vi tri cu hoac
     * hau to con display cu chua co display moi (suffix
     * chung minh khong can con tro tuyet doi, van ban dai
     * hon cua so doc van repair duoc), PARTIAL khi chen
     * mot phan chung minh duoc, con lai UNKNOWN.
     */
    fun classifyAppendReadback(
        beforeCursor: String?,
        op: Op.Append,
        actualCursor: Int = -1,
        expectedCursorPos: Int = -1,
        commandFailed: Boolean = false,
        notDonePossible: Boolean = commandFailed,
    ): AppendReadbackVerdict {
        if (beforeCursor == null || op.text.isEmpty()) {
            return AppendReadbackVerdict.UNKNOWN
        }
        val wasCurrentExpected =
            expectedCursorPos >= 0 &&
                expectedCursorPos == expectedCursor
        val effectiveNew = if (op.newDisplay.isNotEmpty()) {
            op.newDisplay
        } else {
            nfc(op.text)
        }
        val snapshot = nfc(beforeCursor)
        val oldCursorPredicted = expectedCursorPos -
            editorTextLength(op.text)
        val hasCursor = actualCursor >= 0 &&
            expectedCursorPos >= 0
        val verdict: AppendReadbackVerdict = when {
            notDonePossible && hasCursor &&
                cursorNear(
                    actualCursor, oldCursorPredicted,
                    op.oldDisplay,
                ) && !cursorNear(
                    actualCursor, expectedCursorPos,
                    effectiveNew,
                ) &&
                (op.oldDisplay.isEmpty() ||
                    snapshot.endsWith(op.oldDisplay)) ->
                AppendReadbackVerdict.NOT_DONE
            snapshot.endsWith(effectiveNew) &&
                (!hasCursor || cursorNear(
                    actualCursor, expectedCursorPos,
                    effectiveNew,
                )) ->
                AppendReadbackVerdict.OK
            // v7.5 cung ho loi whatsapp/wwh: partial append
            // (chen "w" cua "wh", display cu rong) la hau to
            // dai/dac trung hon display cu rong, xet truoc
            // NOT_DONE hau to ngan keo repair chen lai tron
            // text nhan doi ky tu dau. Append bi nuot that
            // khong co ung vien partial nen van NOT_DONE.
            partialAppendRepair(
                beforeCursor, op, actualCursor,
                expectedCursorPos, notDonePossible,
            ) != null ->
                AppendReadbackVerdict.PARTIAL
            notDonePossible &&
                !snapshot.endsWith(effectiveNew) &&
                (op.oldDisplay.isEmpty() ||
                    snapshot.endsWith(op.oldDisplay)) &&
                (!hasCursor || cursorNear(
                    actualCursor, oldCursorPredicted,
                    op.oldDisplay,
                )) ->
                AppendReadbackVerdict.NOT_DONE
            else -> AppendReadbackVerdict.UNKNOWN
        }
        // Verdict repair khong hoc dang o day (idempotent,
        // xem noteReadbackForm); OK da xac nhan moi hoc.
        when (verdict) {
            AppendReadbackVerdict.OK -> {
                learnFormFromSuffix(
                    beforeCursor, effectiveNew,
                )
                noteVerifiedCursorDelta(
                    actualCursor, wasCurrentExpected,
                    effectiveNew,
                )
            }
            else -> Unit
        }
        return verdict
    }

    /**
     * Phan loai anh chup sau DeleteBefore false/throw
     * hoac chu xoa dang chua hoc: con tro + hau to duoi
     * theo doi chung minh chua xoa (NOT_DONE), xoa mot
     * phan (PARTIAL, con hau to cua chu sap xoa), da xoa
     * (OK). Khong chung minh duoc thi UNKNOWN, khong
     * DEL mu xoa thua.
     */
    fun classifyDeleteReadback(
        beforeCursor: String?,
        op: Op.DeleteBefore,
        actualCursor: Int = -1,
        commandFailed: Boolean = false,
        notDonePossible: Boolean = commandFailed,
    ): DeleteReadbackVerdict {
        if (beforeCursor == null) {
            return DeleteReadbackVerdict.UNKNOWN
        }
        val snapshot = nfc(beforeCursor)
        val tailBefore = nfc(op.tailBefore)
        val deleted = nfc(op.deletedText)
        val tailAfter = if (tailBefore.isNotEmpty() &&
            deleted.isNotEmpty() &&
            tailBefore.endsWith(deleted)
        ) {
            tailBefore.dropLast(deleted.length)
        } else {
            ""
        }
        val hasCursor = actualCursor >= 0 &&
            op.cursorBefore >= 0 && op.cursorAfter >= 0
        // Partial: con mot hau to cua chu sap xoa.
        var partialRemaining: String? = null
        if (deleted.isNotEmpty()) {
            // Con lai sau xoa mot phan: hau to NFC cua chu
            // sap xoa, hoac phan con lai sau khi xoa tung
            // don vi phan ra (o^ phan ra xoa dau ket hop
            // con o, co sac xoa dau sac con co^).
            val prefix = if (tailBefore.endsWith(deleted)) {
                tailBefore.dropLast(deleted.length)
            } else {
                ""
            }
            val remainingVariants = mutableSetOf<String>()
            for (remainingLen in 1 until deleted.length) {
                remainingVariants.add(
                    deleted.takeLast(remainingLen),
                )
            }
            val decomposedDeleted = nfd(deleted)
            for (j in 1 until decomposedDeleted.length) {
                remainingVariants.add(
                    nfc(decomposedDeleted.dropLast(j)),
                )
            }
            remainingVariants.remove(deleted)
            remainingVariants.remove("")
            for (remaining in remainingVariants
                .sortedByDescending { it.length }
            ) {
                val tailPartial = prefix + remaining
                if (snapshot.endsWith(tailPartial) &&
                    !snapshot.endsWith(tailBefore)
                ) {
                    partialRemaining = remaining
                    break
                }
            }
        }
        val verdict: DeleteReadbackVerdict = when {
            hasCursor && cursorNear(
                actualCursor, op.cursorAfter, tailAfter,
            ) && !cursorNear(
                actualCursor, op.cursorBefore, tailBefore,
            ) && (tailBefore.isEmpty() ||
                !snapshot.endsWith(tailBefore)) ->
                DeleteReadbackVerdict.OK
            hasCursor && cursorNear(
                actualCursor, op.cursorBefore, tailBefore,
            ) && !cursorNear(
                actualCursor, op.cursorAfter, tailAfter,
            ) && (deleted.isEmpty() ||
                snapshot.endsWith(deleted) ||
                snapshot.endsWith(tailBefore)) ->
                DeleteReadbackVerdict.NOT_DONE
            partialRemaining != null &&
                (!hasCursor || actualCursor in
                    (op.cursorAfter + 1) until op.cursorBefore ||
                    cursorNear(
                        actualCursor,
                        op.cursorAfter +
                            editorTextLength(partialRemaining),
                        partialRemaining,
                    )) &&
                (notDonePossible || hasCursor) ->
                DeleteReadbackVerdict.PARTIAL
            notDonePossible && tailBefore.isNotEmpty() &&
                snapshot.endsWith(tailBefore) ->
                DeleteReadbackVerdict.NOT_DONE
            notDonePossible && deleted.isNotEmpty() &&
                snapshot.endsWith(deleted) &&
                tailBefore.isEmpty() ->
                DeleteReadbackVerdict.NOT_DONE
            tailAfter.isNotEmpty() &&
                snapshot.endsWith(tailAfter) &&
                !snapshot.endsWith(tailBefore) &&
                (!hasCursor || cursorNear(
                    actualCursor, op.cursorAfter, tailAfter,
                )) ->
                DeleteReadbackVerdict.OK
            else -> DeleteReadbackVerdict.UNKNOWN
        }
        // Verdict repair khong hoc dang o day (idempotent,
        // xem noteReadbackForm); Service hoc khi repair that.
        return verdict
    }

    /** So don vi con phai xoa khi repair DeleteBefore. */
    fun deleteRepairCount(
        op: Op.DeleteBefore,
        verdict: DeleteReadbackVerdict,
        actualCursor: Int = -1,
    ): Int = when (verdict) {
        DeleteReadbackVerdict.NOT_DONE -> op.count
        DeleteReadbackVerdict.PARTIAL ->
            if (actualCursor >= 0 && op.cursorAfter >= 0) {
                (actualCursor - op.cursorAfter)
                    .coerceIn(1, op.count)
            } else {
                // Khong co con tro: xoa phan con lai theo
                // hau to chu sap xoa da chung minh o classify
                // la toi da count-1 don vi.
                (op.count - 1).coerceAtLeast(1)
            }
        else -> 0
    }

    /**
     * Dong bo lai sentDisplay theo display that da chung minh
     * bang doc lai sau repair that bai: chi nhan display la
     * tien to cua display ky vong (commit bi nuot) de phim sau
     * append phan thieu thay vi xoa nham ky tu khac.
     */
    fun noteVerifiedDisplay(actualDisplay: String) {
        val display = nfc(actualDisplay)
        if (sentDisplay.startsWith(display)) {
            sentDisplay = display
        }
    }

    /**
     * Repair delete-bi-nuot da chung minh bang doc lai: ky
     * vong batch goc (delete roi commit) khong con dung voi
     * echo that (commit vao thang tu [fromStart], repair xoa
     * duoi+phan thua roi commit lai duoi). Rut batch goc khoi
     * hang doi va ghi dung chuoi echo repair de echo tre khong
     * reset token sau khi text da sua dung.
     */
    fun noteDeleteSwallowedRepair(
        fromStart: Int,
        tailLength: Int,
        deleteCount: Int,
        batchId: Int? = null,
        expectedCursorPos: Int = expectedCursor,
        actualDisplay: String = "",
        expectedDisplay: String = "",
    ) {
        val targetBatchId = batchId
            ?: expectedEchoes.lastOrNull()?.batchId
        if (fromStart < 0 || expectedCursorPos < 0) {
            if (targetBatchId != null) {
                expectedEchoes.removeAll {
                    it.batchId == targetBatchId
                }
            }
            return
        }
        // Extra theo tung diem display, khong uniform
        // unaccountedExtra cua model hien tai (op sau):
        // hoc dang sau repair dich diem actual/delete
        // theo extra khong co o diem do lam echo repair
        // mismatch cascade sang tu sau.
        val extraActual = if (actualDisplay.isNotEmpty()) {
            unaccountedPartsOf(actualDisplay)
        } else {
            unaccountedExtra
        }
        val extraExpected =
            if (expectedDisplay.isNotEmpty()) {
                unaccountedPartsOf(expectedDisplay)
            } else {
                unaccountedExtra
            }
        val retainedDisplay =
            if (expectedDisplay.isNotEmpty() &&
                actualDisplay.length >
                expectedDisplay.length
            ) {
                expectedDisplay.dropLast(
                    actualDisplay.length -
                        expectedDisplay.length,
                )
            } else {
                expectedDisplay
            }
        val extraDelete =
            unaccountedPartsOf(retainedDisplay)
        recordEcho(
            fromStart, fromStart,
            expectedCursorPos, expectedCursorPos,
            intermediateSteps = listOf(
                (fromStart + tailLength) to
                    (fromStart + tailLength),
                (fromStart - deleteCount) to
                    (fromStart - deleteCount),
            ),
            extraFromStart = extraActual,
            extraFromEnd = extraActual,
            extraToStart = extraExpected,
            extraToEnd = extraExpected,
            intermediateExtras = listOf(
                extraActual to extraActual,
                extraDelete to extraDelete,
            ),
            replaceBatchId = targetBatchId,
        )
    }

    /**
     * Ghi ky vong echo repair partial: rut batch goc
     * ([batchId] cua op partial, mac dinh batch cuoi) va
     * ghi chuoi con tro cu -> con tro partial thuc te ->
     * sau delete repair -> dich ky vong, de echo tung
     * buoc/gop cua repair khong reset token sau khi text
     * da sua dung. Op pending cu co batchId rieng, khong
     * rut nham batch op moi chong len.
     */
    fun noteRepairEcho(
        plan: RepairPlan,
        batchId: Int? = null,
    ) {
        val targetBatchId = batchId
            ?: expectedEchoes.lastOrNull()?.batchId
        if (plan.oldCursor < 0 || plan.actualCursor < 0 ||
            plan.expectedCursor < 0
        ) {
            if (targetBatchId != null) {
                expectedEchoes.removeAll {
                    it.batchId == targetBatchId
                }
            }
            return
        }
        // Extra theo tung diem (xem noteDeleteSwallowed
        // Repair): actual/delete khong co dau thanh cua
        // display dich thi khong dich theo extra dau do
        // khi hoc dang sau repair.
        val extraActual =
            unaccountedPartsOf(plan.actualDisplay)
        val extraExpected =
            if (plan.expectedDisplay.isNotEmpty()) {
                unaccountedPartsOf(plan.expectedDisplay)
            } else {
                unaccountedExtra
            }
        val retainedDisplay =
            if (plan.expectedDisplay.isNotEmpty()) {
                plan.expectedDisplay.dropLast(
                    plan.text.length,
                )
            } else {
                ""
            }
        val extraDelete =
            unaccountedPartsOf(retainedDisplay)
        recordEcho(
            plan.oldCursor, plan.oldCursor,
            plan.expectedCursor, plan.expectedCursor,
            intermediateSteps = listOf(
                plan.actualCursor to plan.actualCursor,
                (plan.actualCursor - plan.deleteCount) to
                    (plan.actualCursor - plan.deleteCount),
            ),
            extraFromStart = extraActual,
            extraFromEnd = extraActual,
            extraToStart = extraExpected,
            extraToEnd = extraExpected,
            intermediateExtras = listOf(
                extraActual to extraActual,
                extraDelete to extraDelete,
            ),
            replaceBatchId = targetBatchId,
        )
    }

    /** Vuot spacebar doi con tro / mat InputConnection: vi tri
     *  moi chua biet, token bo, echo tre thanh stale. */
    fun noteCursorMoved() {
        sentDisplay = ""
        autocompleteTail = false
        expectedCursor = -1
        selectionStart = -1
        selectionEnd = -1
        unaccountedExtra = ExtraParts()
        clearClearCandidate()
        segmentStartCursor = -1
        segmentStartExtra = ExtraParts()
        segmentStartCandidates.clear()
        lastStaleClearOldStart = -1
        lastOpWasBoundary = false
        moveQueueToStale()
        newUnknownBase()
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
        clearDeferredRepair()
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
        awaitingSendClear = false
        possibleExternalClear = false
        sendClearBeforeNewTyping = false
        clearClearCandidate()
        segmentStartCursor = -1
        segmentStartExtra = ExtraParts()
        segmentStartCandidates.clear()
        unaccountedExtra = ExtraParts()
        modifierDecomposes = null
        toneDecomposes = null
        learnedCharForm.clear()
        lastStaleClearOldStart = -1
        lastOpWasBoundary = false
        lastConsumedOldStart = -1
        lastConsumedOldEnd = -1
        lastConsumedNewStart = -1
        lastConsumedNewEnd = -1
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
                    extraFromStart = e.extraFromStart,
                    extraFromEnd = e.extraFromEnd,
                    extraToStart = e.extraToStart,
                    extraToEnd = e.extraToEnd,
                    batchExtraFromStart = e.batchExtraFromStart,
                    batchExtraFromEnd = e.batchExtraFromEnd,
                    batchExtraToStart = e.batchExtraToStart,
                    batchExtraToEnd = e.batchExtraToEnd,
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
        oldStart: Int = -1, oldEnd: Int = -1,
    ) {
        if (oldStart >= 0) {
            lastConsumedOldStart = oldStart
            lastConsumedOldEnd = oldEnd
            lastConsumedNewStart = newStart
            lastConsumedNewEnd = newEnd
        }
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
     * Echo trung gian trong batch dang cho: editor tach commit
     * nhieu ky tu thanh tung ky tu (1 -> 2 -> 3 -> 4) hoac
     * delete nhieu ky tu thanh tung buoc, oldSel lien mach voi
     * echo truoc/dau vao batch va newSel di don dieu ve dich
     * cua buoc dau hang doi. Khong rut hang doi, khong reset
     * token; echo cuoi khop exact/composite moi rut. Lech ro
     * ngoai pham vi nay (tap xa, app xoa sach ve 0 khi batch
     * khong xoa toi 0) van mismatch reset.
     */
    private fun isPendingBatchIntermediate(
        oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int,
    ): Boolean {
        val head = expectedEchoes.firstOrNull() ?: return false
        if (head.unknownBase || oldStart < 0 ||
            newStart != newEnd
        ) {
            return false
        }
        val chained =
            (oldStart == lastReportedStart &&
                oldEnd == lastReportedEnd) ||
                (oldStart == head.fromStart &&
                    (head.fromEnd < 0 || oldEnd == head.fromEnd)) ||
                (oldStart == head.batchFromStart &&
                    (head.batchFromEnd < 0 ||
                        oldEnd == head.batchFromEnd))
        if (!chained) return false
        return when {
            head.toStart > head.fromStart ->
                oldStart in head.fromStart..head.toStart &&
                    newStart in oldStart..head.toStart
            head.toStart < head.fromStart ->
                oldStart in head.toStart..head.fromStart &&
                    newStart in head.toStart..oldStart
            else -> false
        }
    }

    private fun shiftExpectation(
        e: EchoExpectation, delta: Int,
        extraDelta: ExtraParts = ExtraParts(),
    ) {
        e.fromStart -= delta
        if (e.fromEnd >= 0) e.fromEnd -= delta
        if (!e.clearToZero) {
            e.toStart -= delta
            e.toEnd -= delta
        }
        e.batchFromStart -= delta
        if (e.batchFromEnd >= 0) e.batchFromEnd -= delta
        if (!e.clearToZero) {
            e.batchToStart -= delta
            if (e.batchToEnd >= 0) e.batchToEnd -= delta
        }
        // Vi tri luu tru bot delta that, extra gia dinh bot
        // extra tai moc shift de vi tri that dich dung.
        e.extraFromStart -= extraDelta
        e.extraFromEnd -= extraDelta
        e.extraToStart -= extraDelta
        e.extraToEnd -= extraDelta
        e.batchExtraFromStart -= extraDelta
        e.batchExtraFromEnd -= extraDelta
        e.batchExtraToStart -= extraDelta
        e.batchExtraToEnd -= extraDelta
    }

    /**
     * B3: echo clear (oldSel -> 0,0) den TRE sau khi da go
     * tin moi, moi duong gui:
     * - Enter ACTION/KEY_ENTER: ky vong clear stale da ghi.
     * - Enter NEWLINE app-gui: ung vien clear da ghi, co
     *   possibleExternalClear co the da bi go tiep tat.
     * - Nut gui cua app: khong bao truoc, oldSel dung diem
     *   bat dau doan go moi ([segmentStartCursor]) trong khi
     *   con tro ky vong da tien xa hon.
     * Clear nay la cua tin TRUOC: giu token tin moi, shift
     * con tro/vung chon/hang doi echo cua doan go moi ve goc
     * 0 (chao gui, go cook truoc echo clear: expected 8 -> 4,
     * token cook nguyen; NEWLINE aa: expected 3 -> 1, token
     * a mu nguyen de ns ra an sac). Tap/xoa tin moi that co
     * oldSel = con tro hien tai, khong khop moc segment/
     * ung vien nen khong vao day. Tra true khi da xu ly.
     */
    private fun handleStaleClearEcho(
        oldStart: Int, oldEnd: Int,
    ): Boolean {
        if (oldStart <= 0 || oldStart != oldEnd) return false
        fun inExtraRange(
            position: Int,
            extra: ExtraParts,
        ): Boolean = position >= 0 &&
            oldStart in position..(position + extra.maxExtra)
        val staleClear = staleEchoes.any {
            it.clearToZero &&
                ((!it.unknownBase &&
                    inExtraRange(it.fromStart, it.extraFromStart)) ||
                    (it.unknownBase &&
                        oldStart - it.fromStart >= 0 &&
                        it.unknownBaseId == possibleClearBaseId))
        }
        val candidateMatch = inExtraRange(
            possibleClearFrom, possibleClearExtra,
        ) || (possibleClearFrom < 0 &&
            possibleClearBaseId >= 0 && staleClear)
        val segmentMatch = inExtraRange(
            segmentStartCursor, segmentStartExtra,
        ) && expectedCursor > oldStart
        // Clear tre sau khi da go space + token moi: oldSel
        // dung moc segment truoc space/dau token trong
        // danh sach moc gan day, con tro da tien xa hon.
        val segmentCandidateMatch =
            expectedCursor > oldStart &&
                segmentStartCandidates.any { (position, extra) ->
                    inExtraRange(position, extra)
                }
        val head = expectedEchoes.firstOrNull()
        // Live head chi cho doan boundary (so/dau cau) sau
        // gui khi token rong: buoc delete cua Replace ve 0
        // trong token dang go (office of) cung co head
        // batchFrom = oldSel, khong phai clear.
        val liveHeadMatch = sentDisplay.isEmpty() &&
            head != null && !head.unknownBase &&
            head.batchFromStart == oldStart &&
            expectedCursor > oldStart
        if (!staleClear && !candidateMatch && !segmentMatch &&
            !segmentCandidateMatch && !liveHeadMatch
        ) return false
        // Chua go gi sau moc clear thi nhanh clear that o
        // onSelection xu ly; o day chi khi da go tin moi.
        val newTypingLen: Int
        if (expectedCursor >= 0) {
            newTypingLen = expectedCursor - oldStart
            if (newTypingLen <= 0) return false
            // Hang doi live: batch cua doan go moi shift ve
            // goc 0, batch truoc clear sang stale nguyen vi
            // tri cu de echo tre cua chung con nhan dien.
            val live = expectedEchoes.toList()
            expectedEchoes.clear()
            for (e in live) {
                if (!e.unknownBase &&
                    e.batchFromStart >= oldStart
                ) {
                    shiftExpectation(e, oldStart, segmentStartExtra)
                    expectedEchoes.addLast(e)
                } else {
                    staleEchoes.addLast(e)
                }
            }
            val stale = staleEchoes.toList()
            staleEchoes.clear()
            for (e in stale) {
                when {
                    e.clearToZero &&
                        ((!e.unknownBase &&
                            oldStart in e.fromStart..
                            (e.fromStart +
                                e.extraFromStart.maxExtra)) ||
                            (e.unknownBase &&
                                e.unknownBaseId ==
                                possibleClearBaseId)) ->
                        Unit // tieu thu ky vong clear
                    !e.unknownBase && !e.clearToZero &&
                        e.batchFromStart >= oldStart -> {
                        shiftExpectation(
                            e, oldStart, segmentStartExtra,
                        )
                        staleEchoes.addLast(e)
                    }
                    else -> staleEchoes.addLast(e)
                }
            }
            trimStale()
            expectedCursor -= oldStart
            if (selectionStart >= 0) {
                selectionStart =
                    maxOf(0, selectionStart - oldStart)
                selectionEnd =
                    maxOf(selectionStart, selectionEnd - oldStart)
            }
            segmentStartCursor = 0
        } else {
            // Con tro chua biet tuyet doi (Enter/NEWLINE khi
            // chua hoc vi tri): doan go moi tinh theo offset
            // tu moc clear, dich tuyet doi la do dai doan do.
            val candidateOffset =
                if (awaitingSendClear) {
                    // Enter mo goc offset moi tu 0 cho tin moi.
                    0
                } else if (possibleClearUnknownOffset >= 0) {
                    possibleClearUnknownOffset
                } else {
                    staleEchoes.firstOrNull {
                        it.clearToZero && it.unknownBase
                    }?.fromStart ?: return false
                }
            newTypingLen =
                unknownCursorOffset - candidateOffset
            if (newTypingLen < 0) return false
            if (newTypingLen == 0 && sentDisplay.isEmpty() &&
                !awaitingSendClear
            ) return false
            for (e in expectedEchoes) {
                if (e.unknownBase) {
                    val delta =
                        if (e.unknownBaseId ==
                            possibleClearBaseId
                        ) {
                            candidateOffset
                        } else {
                            0
                        }
                    shiftExpectation(e, delta, possibleClearExtra)
                    e.unknownBase = false
                    e.unknownBaseId = -1
                }
            }
            staleEchoes.removeAll {
                it.clearToZero &&
                    ((!it.unknownBase &&
                        it.fromStart == oldStart) ||
                        (it.unknownBase &&
                            it.unknownBaseId ==
                            possibleClearBaseId))
            }
            expectedCursor = newTypingLen
            selectionStart = newTypingLen
            selectionEnd = newTypingLen
            segmentStartCursor = 0
            newUnknownBase()
        }
        consumedBatchStepChain.clear()
        awaitingSendClear = false
        possibleExternalClear = false
        sendClearBeforeNewTyping = false
        // Extra gia dinh con lai chi cua doan go moi.
        unaccountedExtra = (unaccountedExtra -
            segmentStartExtra).coerceNonNegative()
        segmentStartExtra = ExtraParts()
        clearClearCandidate()
        lastStaleClearOldStart = oldStart
        segmentStartCandidates.clear()
        addSegmentCandidate(0, ExtraParts())
        committedTail?.let { tail ->
            // newTypingLen la do dai that trong editor, duoi
            // luu NFC: lay hau to NFC co do dai editor tuong
            // duong (don dieu theo do dai hau to).
            var displayLen = minOf(tail.length, newTypingLen)
            while (displayLen > 0 &&
                editorTextLength(tail.takeLast(displayLen)) >
                newTypingLen
            ) {
                displayLen--
            }
            setTail(tail.takeLast(displayLen))
        }
        lastReportedStart = 0
        lastReportedEnd = 0
        lastConsumedOldStart = oldStart
        lastConsumedOldEnd = oldEnd
        lastConsumedNewStart = 0
        lastConsumedNewEnd = 0
        return true
    }

    /**
     * Suy thanh phan modifier/tone tu extra thuc te tai
     * cac diem echo: moi diem co extra gia dinh [ExtraParts]
     * va extra thuc te quan sat duoc, thanh phan phan ra
     * dong gop dung phan cua no, thanh phan gop dong gop
     * 0. Liet ke to hop thanh phan khop moi diem + bang
     * chung da biet, chon to hop dau tien khop (mo ho
     * tong extra nhu co sac extra1 co the la modifier
     * hoac tone: chon mot gia thuyet de vi tri echo khop,
     * readback tung ky tu sau do sua correction neu gia
     * thuyet sai, formKnownFor van bat hau kiem ky tu moi).
     * Tra null khi khong to hop nao khop.
     */
    private fun inferComponents(
        points: List<Pair<ExtraParts, Int>>,
    ): Pair<Boolean?, Boolean?>? {
        val combos = listOf(
            false to false, false to true,
            true to false, true to true,
        ).filter { (modifier, tone) ->
            (modifierDecomposes == null ||
                modifierDecomposes == modifier) &&
                (toneDecomposes == null ||
                    toneDecomposes == tone) &&
                points.all { (parts, actual) ->
                    (if (modifier) parts.modifier else 0) +
                        (if (tone) parts.tone else 0) == actual
                }
        }
        if (combos.isEmpty()) return null
        val chosen = combos.first()
        return (if (modifierDecomposes == null &&
            points.any { it.first.modifier > 0 }
        ) {
            chosen.first
        } else {
            null
        }) to (if (toneDecomposes == null &&
            points.any { it.first.tone > 0 }
        ) {
            chosen.second
        } else {
            null
        })
    }

    /**
     * Echo lech khoi vi tri du doan dung extra thuc te
     * cua dang phan ra mot phan/full: hoc thanh phan
     * modifier/tone tu extra quan sat tai diem dau/cuoi
     * va dich moi vi tri/ky vong theo thanh phan do truoc
     * khi phan loai, echo nay thanh echo thuong khop hang
     * doi thay vi mismatch-reset (co sac tone-only echo
     * 2 -> 3, extra thuc te 1 nam giua NFC 0 va full 2).
     * Chuyen doi khop vi tri du doan thuong thi khong hoc
     * o day (noteNormalEchoFormEvidence xu ly bang chung
     * gop), tranh echo tung ky tu cuoi trung echo gop.
     */
    private fun matchesDecomposedEcho(
        oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int,
    ): Boolean {
        if (editorFormKnown || oldStart < 0) return false
        if (exactEchoIndex(oldStart, oldEnd, newStart, newEnd) >= 0 ||
            coalescedEchoMatch(
                oldStart, oldEnd, newStart, newEnd,
            ).first >= 0
        ) {
            return false
        }
        // Khop mot ky vong voi extra thuc te tai tung diem.
        fun shiftedMatch(e: EchoExpectation): Boolean {
            if (e.extraFromStart.isZero &&
                e.extraToStart.isZero
            ) {
                return false
            }
            val points = mutableListOf<Pair<ExtraParts, Int>>()
            if (e.unknownBase) {
                // Base chua biet: chi biet chenh extra
                // cuoi-dau, thu moi extra dau kha thi.
                val delta = (newStart - e.toStart) -
                    (oldStart - e.fromStart)
                if (e.clearToZero) return false
                for (fromExtra in 0..e.extraFromStart.maxExtra) {
                    val base = oldStart - e.fromStart - fromExtra
                    if (base < 0) continue
                    val toExtra = fromExtra + delta
                    if (toExtra !in 0..e.extraToStart.maxExtra) {
                        continue
                    }
                    if (e.fromEnd >= 0 &&
                        oldEnd != base + e.fromEnd +
                        fromExtra
                    ) {
                        continue
                    }
                    if (newEnd != base + e.toEnd + toExtra) {
                        continue
                    }
                    if (fromExtra + toExtra == 0) continue
                    val inferred = inferComponents(
                        listOf(
                            e.extraFromStart to fromExtra,
                            e.extraToStart to toExtra,
                        ),
                    ) ?: continue
                    learnComponentEvidence(
                        inferred.first, inferred.second,
                    )
                    return true
                }
                return false
            }
            val fromExtra = oldStart - e.fromStart
            if (fromExtra !in 0..e.extraFromStart.maxExtra) {
                return false
            }
            points.add(e.extraFromStart to fromExtra)
            if (e.fromEnd >= 0) {
                val fromEndExtra = oldEnd - e.fromEnd
                if (fromEndExtra !in
                    0..e.extraFromEnd.maxExtra
                ) {
                    return false
                }
                points.add(e.extraFromEnd to fromEndExtra)
            }
            if (e.clearToZero) {
                if (newStart != 0 || newEnd != 0 ||
                    fromExtra == 0
                ) {
                    return false
                }
            } else {
                val toExtra = newStart - e.toStart
                val toEndExtra = newEnd - e.toEnd
                if (toExtra !in 0..e.extraToStart.maxExtra ||
                    toEndExtra !in 0..e.extraToEnd.maxExtra
                ) {
                    return false
                }
                if (fromExtra + toExtra == 0) return false
                points.add(e.extraToStart to toExtra)
                points.add(e.extraToEnd to toEndExtra)
            }
            val inferred = inferComponents(points)
                ?: return false
            learnComponentEvidence(
                inferred.first, inferred.second,
            )
            return true
        }
        val live = expectedEchoes.toList()
        for ((index, e) in live.withIndex()) {
            if (canSkipBefore(live, index) && shiftedMatch(e)) {
                return true
            }
        }
        // Echo gop: oldSel la dau batch dau hang doi, newSel
        // la dich mot buoc sau, extra thuc te tai hai diem.
        val head = live.firstOrNull()
        if (head != null && !head.unknownBase &&
            (!head.batchExtraFromStart.isZero ||
                live.any { !it.extraToStart.isZero })
        ) {
            val fromExtra = oldStart - head.batchFromStart
            if (fromExtra in
                0..head.batchExtraFromStart.maxExtra &&
                (head.batchFromEnd < 0 ||
                    oldEnd - head.batchFromEnd in
                    0..head.batchExtraFromEnd.maxExtra)
            ) {
                for (e in live) {
                    if (e.clearToZero) continue
                    val toExtra = newStart - e.toStart
                    if (toExtra !in
                        0..e.extraToStart.maxExtra ||
                        newEnd - e.toEnd !in
                        0..e.extraToEnd.maxExtra ||
                        fromExtra + toExtra == 0
                    ) {
                        continue
                    }
                    val inferred = inferComponents(
                        listOf(
                            head.batchExtraFromStart to
                                fromExtra,
                            e.extraToStart to toExtra,
                        ),
                    ) ?: continue
                    learnComponentEvidence(
                        inferred.first, inferred.second,
                    )
                    return true
                }
            }
        }
        // Echo stale tung buoc/gop trong batch stale.
        val stale = staleEchoes.toList()
        for ((index, e) in stale.withIndex()) {
            if (shiftedMatch(e)) return true
            if (index > 0 &&
                stale[index - 1].batchId == e.batchId
            ) {
                continue
            }
            if (e.unknownBase || e.clearToZero) continue
            val fromExtra = oldStart - e.batchFromStart
            if (fromExtra !in
                0..e.batchExtraFromStart.maxExtra
            ) {
                continue
            }
            for (later in stale.drop(index)) {
                if (later.batchId != e.batchId) break
                val toExtra = newStart - later.toStart
                if (toExtra !in
                    0..later.extraToStart.maxExtra ||
                    fromExtra + toExtra == 0
                ) {
                    continue
                }
                val inferred = inferComponents(
                    listOf(
                        e.batchExtraFromStart to fromExtra,
                        later.extraToStart to toExtra,
                    ),
                ) ?: continue
                learnComponentEvidence(
                    inferred.first, inferred.second,
                )
                return true
            }
        }
        // Clear that/tre: oldSel thuc te lech moc du doan
        // dung extra cua chu truoc clear.
        if (newStart == 0 && newEnd == 0 && oldStart > 0) {
            val clearPoints = listOf(
                possibleClearFrom to possibleClearExtra,
                segmentStartCursor to segmentStartExtra,
                expectedCursor to unaccountedExtra,
            )
            for ((from, parts) in clearPoints) {
                if (from < 0 || parts.isZero) continue
                val actualExtra = oldStart - from
                if (actualExtra !in 1..parts.maxExtra) continue
                val inferred = inferComponents(
                    listOf(parts to actualExtra),
                ) ?: continue
                learnComponentEvidence(
                    inferred.first, inferred.second,
                )
                return true
            }
        }
        // Duoi autocomplete/echo settled tu con tro thuc te
        // khi hang doi rong: oldSel lech con tro du doan
        // dung extra thuc te cua chu da go.
        if (!unaccountedExtra.isZero && expectedCursor >= 0 &&
            (expectedEchoes.isEmpty() ||
                (newStart == oldStart && newEnd > newStart))
        ) {
            val actualExtra = oldStart - expectedCursor
            if (actualExtra in 1..unaccountedExtra.maxExtra) {
                val inferred = inferComponents(
                    listOf(unaccountedExtra to actualExtra),
                )
                if (inferred != null) {
                    learnComponentEvidence(
                        inferred.first, inferred.second,
                    )
                    return true
                }
            }
        }
        return false
    }

    /**
     * Echo khop dung vi tri du doan cua ky vong co extra
     * gia dinh: extra thuc te tai diem do bang 0, thanh
     * phan co mat trong extra gia dinh la thanh phan gop
     * (o^ echo 2 -> 2 chi chung minh modifier gop, tone
     * van chua biet de co sac sau do hoc tiep, khong ep
     * NFC ca hai thanh phan). Ghi truoc khi xet echo phan
     * ra de echo tung ky tu cuoi khong bi hieu nham.
     */
    private fun noteNormalEchoFormEvidence(
        oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int,
    ) {
        if (editorFormKnown) return
        for (queue in listOf(expectedEchoes, staleEchoes)) {
            for (e in queue) {
                if (e.unknownBase) continue
                val stepMatches = oldStart == e.fromStart &&
                    (e.fromEnd < 0 || oldEnd == e.fromEnd) &&
                    newStart == e.toStart &&
                    newEnd == e.toEnd
                val batchMatches =
                    oldStart == e.batchFromStart &&
                        (e.batchFromEnd < 0 ||
                            oldEnd == e.batchFromEnd) &&
                        newStart == e.batchToStart &&
                        newEnd == e.batchToEnd
                if (stepMatches || batchMatches) {
                    // FIFO: echo thuoc match dau tien. Match
                    // dau extra=0 (repair co^ commit 1->2) ma
                    // trung transition batch sau co extra tone
                    // (co sac 1->2 chua lam, pending hoan) thi
                    // khong hoc tone gop tu batch sau.
                    val parts = if (stepMatches) {
                        e.extraFromStart + e.extraToStart
                    } else {
                        e.batchExtraFromStart +
                            e.batchExtraToStart
                    }
                    if (!parts.isZero) {
                        learnComponentEvidence(
                            if (parts.modifier > 0) {
                                false
                            } else {
                                null
                            },
                            if (parts.tone > 0) {
                                false
                            } else {
                                null
                            },
                        )
                    }
                    return
                }
            }
        }
        val head = expectedEchoes.firstOrNull()
        if (head != null && !head.unknownBase &&
            oldStart == head.batchFromStart &&
            !head.batchExtraFromStart.isZero
        ) {
            // Echo dau tien bat dau dung con tro du doan
            // truoc sua doi: extra thuc te tai moc do bang 0.
            learnComponentEvidence(
                if (head.batchExtraFromStart.modifier > 0) {
                    false
                } else {
                    null
                },
                if (head.batchExtraFromStart.tone > 0) {
                    false
                } else {
                    null
                },
            )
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
        selectionClearDiverged = false
        if (newStart < 0 || newEnd < newStart) {
            // Editor bao vi tri am (chua co vung chon): khong
            // ket luan, giu nguyen trang thai.
            return SelectionVerdict.OWN_ECHO
        }
        // v7.13 vong 2: echo ha dung con tro partial/stale
        // cua op dang hoan repair khong phai bang chung
        // dang editor (i -> ií insert-only trung echo NFD
        // í dai 2): hoc dang o day dich expectedCursor/
        // hang doi lech khoi model, op sau + repair echo
        // mismatch cascade. Giu token + pending, khong hoc
        // dang, khong cap nhat model selection; pending
        // retry o op sau doc lai settle moi quyet dinh.
        if (consumeRepairEchoTolerance(
                oldStart, oldEnd, newStart, newEnd,
            )
        ) {
            lastReportedStart = newStart
            lastReportedEnd = newEnd
            return SelectionVerdict.OWN_ECHO
        }
        if (isDeferredRepairEcho(
                oldStart, oldEnd, newStart, newEnd,
            )
        ) {
            lastReportedStart = newStart
            lastReportedEnd = newEnd
            return SelectionVerdict.OWN_ECHO
        }
        // Echo lech dung delta phan ra NFD: hoc dang editor
        // va dich moi vi tri/ky vong sang vi tri that truoc
        // khi phan loai, echo nay thanh echo thuong khop
        // hang doi thay vi mismatch-reset token (co^k).
        noteNormalEchoFormEvidence(
            oldStart, oldEnd, newStart, newEnd,
        )
        // matchesDecomposedEcho tu hoc thanh phan
        // modifier/tone tu extra thuc te va dich vi tri.
        matchesDecomposedEcho(
            oldStart, oldEnd, newStart, newEnd,
        )
        // v7.1 khong con ambiguous buffer/timeout: transition
        // trung buoc cua op dang cho la echo cua minh (giu
        // token, phim user khong bi giu lai), chi lech ro khong
        // khop bat ky buoc/composite/stale nao moi reset o
        // nhanh mismatch ben duoi. Clear (0,0) sau gui tin khi
        // chua go tin moi la clear that: con tro ve 0, huy moi
        // ky vong pending sang stale, khong hoi token.
        // Vong 5: buoc delete cua pending repair ve 0 (dd
        // repair sau boundary op da tao) trung step batch
        // dang cho thi la echo cua minh, khong phai clear
        // that/stale-clear: nhan nham clear se shift hang doi
        // -1 va echo space ke tiep mismatch-reset.
        val pendingStepToZero = newStart == 0 &&
            newEnd == 0 && oldStart > 0 &&
            (exactEchoIndex(
                oldStart, oldEnd, newStart, newEnd,
            ) >= 0 ||
                coalescedEchoMatch(
                    oldStart, oldEnd, newStart, newEnd,
                ).first >= 0 ||
                isPendingBatchIntermediate(
                    oldStart, oldEnd, newStart, newEnd,
                ))
        if (newStart == 0 && newEnd == 0 &&
            !pendingStepToZero &&
            sentDisplay.isEmpty() &&
            (sendClearBeforeNewTyping || possibleExternalClear)
        ) {
            selectionClearDiverged = true
            awaitingSendClear = false
            possibleExternalClear = false
            sendClearBeforeNewTyping = false
            clearClearCandidate()
            segmentStartCursor = 0
            segmentStartExtra = ExtraParts()
            unaccountedExtra = ExtraParts()
            lastOpWasBoundary = false
            moveQueueToStale()
            // Rut ky vong clear stale neu con, de tap ve 0 sau
            // nay khong bi nuot nhu echo clear cu.
            staleEchoes.removeAll { it.clearToZero }
            expectedCursor = 0
            selectionStart = 0
            selectionEnd = 0
            autocompleteTail = false
            newUnknownBase()
            setTail("")
            lastReportedStart = 0
            lastReportedEnd = 0
            return SelectionVerdict.OWN_ECHO
        }
        // B3: clear tre sau khi da go tin moi (moi duong
        // gui) giu token moi + shift ve goc 0.
        if (newStart == 0 && newEnd == 0 &&
            !pendingStepToZero &&
            handleStaleClearEcho(oldStart, oldEnd)
        ) {
            return SelectionVerdict.OWN_ECHO
        }
        // Replay clear tre vua xu ly (editor bao trung lap
        // sau khi token moi da shift ve goc 0): echo trung
        // lap, khong reset token moi gay nhan doi chu.
        if (newStart == 0 && newEnd == 0 &&
            oldStart == lastStaleClearOldStart &&
            segmentStartCursor == 0 && expectedCursor > 0
        ) {
            return SelectionVerdict.OWN_ECHO
        }
        // Replay dung chuyen doi vua tieu thu khi con tro da
        // o dich: echo trung lap, khong reset token. Tap
        // that co oldSel = dich hien tai va newSel khac nen
        // khong trung replay nay.
        if (oldStart == lastConsumedOldStart &&
            oldEnd == lastConsumedOldEnd &&
            newStart == lastConsumedNewStart &&
            newEnd == lastConsumedNewEnd &&
            oldStart != expectedCursor &&
            (oldStart != newStart || oldEnd != newEnd)
        ) {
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
            // Tap that khi da settled: oldSel dung con tro ky
            // vong, newSel khac. Transition trung mot stale
            // cu cung khong duoc nuot tap nay (replaceText
            // phim sau o vi tri cu), de nhanh mismatch/range
            // ben duoi reset token + cap nhat con tro moi.
            // Echo tre that co oldSel la vi tri qua khu,
            // khac con tro ky vong settled.
            // Buoc con lai cua batch repair vua bi echo gop
            // tieu thu tron (3 -> 4) van den tung buoc sau
            // do (4 -> 1 -> 4): khong phai tap settled du
            // oldSel dung con tro ky vong va hang doi rong.
            val chainHead = consumedBatchStepChain.firstOrNull()
            val chainStep = chainHead != null &&
                oldStart == chainHead.fromStart &&
                (chainHead.fromEnd < 0 ||
                    oldEnd == chainHead.fromEnd) &&
                newStart == chainHead.toStart &&
                newEnd == chainHead.toEnd
            val settledTap = expectedEchoes.isEmpty() &&
                expectedCursor >= 0 &&
                oldStart == expectedCursor &&
                oldEnd == expectedCursor &&
                (newStart != oldStart || newEnd != oldEnd) &&
                !chainStep
            if (!settledTap &&
                consumeStaleEcho(oldStart, oldEnd, newStart, newEnd)
            ) {
                lastConsumedOldStart = oldStart
                lastConsumedOldEnd = oldEnd
                lastConsumedNewStart = newStart
                lastConsumedNewEnd = newEnd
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
                    oldStart = oldStart, oldEnd = oldEnd,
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
                    oldStart = oldStart, oldEnd = oldEnd,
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
                consumeEcho(
                    0, null, -1, newStart, newEnd,
                    oldStart = oldStart, oldEnd = oldEnd,
                )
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
            if (isPendingBatchIntermediate(
                    oldStart, oldEnd, newStart, newEnd,
                )
            ) {
                lastReportedStart = newStart
                lastReportedEnd = newEnd
                return SelectionVerdict.OWN_ECHO
            }
            if (isDeferredRepairEcho(
                    oldStart, oldEnd, newStart, newEnd,
                )
            ) {
                // Echo partial/stale cua op dang hoan
                // repair: giu token + pending, model
                // selection/expectedCursor giu nguyen dich
                // ky vong, pending retry o op sau moi sua.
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
                // Echo trung gian cua batch dang cho, hoac echo
                // ha dung con tro ky vong trong khi con op cho
                // (editor gop/bo buoc trung gian): giu token,
                // khong reset, khong giu phim user.
                hasPendingEchoes &&
                    (newStart == expectedCursor ||
                        isPendingBatchIntermediate(
                            oldStart, oldEnd, newStart, newEnd,
                        )) -> {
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
                    unaccountedExtra = ExtraParts()
                    newUnknownBase()
                    SelectionVerdict.LEARNED
                }
                else -> {
                    // Lech ro va khong khop op cho nao: tap/app
                    // gui+xoa sach/doi o. Huy moi ky vong pending
                    // sang stale, quen token, khong sua text o day.
                    selectionClearDiverged = true
                    moveQueueToStale()
                    awaitingSendClear = false
                    possibleExternalClear = false
                    sendClearBeforeNewTyping = false
                    clearClearCandidate()
                    segmentStartCursor = -1
                    segmentStartExtra = ExtraParts()
                    segmentStartCandidates.clear()
                    unaccountedExtra = ExtraParts()
                    lastOpWasBoundary = false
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
                // Duoi autocomplete bat dau dung con tro du
                // doan: extra thuc te cua thanh phan chua
                // biet bang 0, thanh phan do gop.
                learnComponentEvidence(
                    if (unaccountedExtra.modifier > 0) {
                        false
                    } else {
                        null
                    },
                    if (unaccountedExtra.tone > 0) {
                        false
                    } else {
                        null
                    },
                )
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
                clearClearCandidate()
                segmentStartCursor = -1
                segmentStartExtra = ExtraParts()
                segmentStartCandidates.clear()
                unaccountedExtra = ExtraParts()
                lastOpWasBoundary = false
                expectedCursor = -1
                selectionStart = newStart
                selectionEnd = newEnd
                autocompleteTail = false
                newUnknownBase()
                setTail("")
                SelectionVerdict.RANGE_KNOWN
            }
            else -> {
                selectionClearDiverged = true
                moveQueueToStale()
                clearClearCandidate()
                segmentStartCursor = -1
                segmentStartExtra = ExtraParts()
                segmentStartCandidates.clear()
                unaccountedExtra = ExtraParts()
                lastOpWasBoundary = false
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
        // Dau modifier: mu 0302, breve 0306, horn 031B.
        private val MODIFIER_MARKS = setOf(0x0302, 0x0306, 0x031B)
        // Dau thanh: huyen 0300, sac 0301, nga 0303,
        // hoi 0309, nang 0323.
        private val TONE_MARKS = setOf(
            0x0300, 0x0301, 0x0303, 0x0309, 0x0323,
        )
        private const val TAIL_MAX = 64
        private const val MAX_ECHO_BATCHES = 64

    }
}
