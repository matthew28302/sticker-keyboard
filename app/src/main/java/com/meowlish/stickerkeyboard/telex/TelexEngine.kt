package com.meowlish.stickerkeyboard.telex

/**
 * Bộ gõ Telex chuẩn (UniKey / Laban Key / Gboard), v2.4 viết lại thành
 * máy trạng thái replay từng phím thô thay vì parse lại toàn bộ buffer:
 *
 * - Dấu thanh (s/f/r/x/j) là TRẠNG THÁI RIÊNG của âm tiết, bấm ở bất kỳ
 *   vị trí nào cũng ăn: trước/sau nguyên âm cuối, trước/sau phụ âm cuối
 *   (chus+i = chúi, cas+n = cán, can+s = cán, vuowf+n = vườn).
 *   Thêm chữ sau khi đã có dấu thì dấu giữ nguyên và tự đặt lại đúng vị
 *   trí theo luật chính tả (chú+i = chúi, cá+i = cái, tuố+i = tuối).
 *   Đây là lỗi v2.3: parser cũ coi phím dấu đứng trước nguyên âm là chữ
 *   thường nên "chusi" vỡ thành "chusi"/"chusii" mất dấu, chữ s hiện lại.
 * - Phím biến đổi nguyên âm (w, gấp đôi aa/ee/oo, dd) cũng thả tự do:
 *   mọi thứ tự hợp lệ của vườn đều đúng (vuownf, vuwownf, vuonwf,
 *   vuwonwf, vuowfn, vufown, vufonw); w thừa trong cụm ươ/ưa được bỏ qua
 *   thay vì sinh chữ rác. Cụm ưa/ia/ua, iê/yê, uô/ươ, ơ/ư/ă/â/ê/ô/đ
 *   gõ mọi thứ tự hợp lệ (nguyên âm theo thứ tự âm tiết, phím dấu/biến
 *   đổi ở đâu cũng được) đều ra đúng. v3.8 (user 22:21 18/12, video
 *   dodori nguyên văn thay vì đổi): phím d thứ hai của đ đặt xen/sau
 *   nguyên âm, dấu thanh, đuôi lướt hay phụ âm cuối đều là đ
 *   (dodori/duowcdj = đổi/được, doidr/dorid = đỏi, dad = đa,
 *   did = đi); phím d thứ ba ở mọi vị trí đó hủy đ như ddd
 *   (dodod = ddô). Phím gấp đôi mũ a/e/o đặt sau phụ âm cuối hoặc
 *   sau đuôi lướt cũng ghép mũ (cana = cân, tene = tên, cono = côn,
 *   casna/cansa = cấn, caia = câi, coio = côi, ceue = cêu) thay vì
 *   vướng thành chữ thừa/literal như bản cũ. v4.3 (user báo
 *   chõ + o thành choxo thay vì chỗ, nhấn mạnh nhiều trường
 *   hợp tương tự, sửa theo rule tổng quát âm tiết Việt):
 *   phím biến đổi đến muộn/xen kẽ ở mọi vị trí thứ tự phím —
 *   dấu thanh trước/sau gấp đôi mũ, móc w, đ, đuôi lướt, phụ
 *   âm cuối; gấp đôi mũ sau dấu/đuôi lướt/phụ âm cuối
 *   (choxo = chỗ, casa = cấ, tese = tế, coso = cố,
 *   casai = cấi, ceuse = cếu, tieue = tiêu, tiene/tieneg/
 *   tiengse = tiên/tiếng, muono/muonos = muôn/muốn,
 *   nguyene/ngueye = nguyên, luuw/luujw = lựu) — đều ghép
 *   vào cùng âm tiết khi cụm kết quả là cụm Việt hợp lệ,
 *   kể cả âm tiết mở. Đây là thả
 *   dấu tự do thuần Telex, KHÔNG autocorrect/tự sửa từ: chỉ phím
 *   biến đổi user thật sự gõ mới đổi chất chữ, chữ khác giữ nguyên
 *   thứ tự/nội dung (user chốt thêm 18/12).
 * - Bấm dấu khác thì thay dấu (asf→à, chusif→chùi); bấm đúp cùng phím
 *   dấu thì hủy dấu và hiện chữ gốc (ass→as, chusis→chuis, ternor→tenor);
 *   z gỡ toàn bộ dấu (xem [removeTone], casf+z→ca chứ không hồi dấu cũ).
 * - Bấm đúp phím mũ/móc thì hủy: aaa→aa, eee→ee, ooo→oo, aww→aw,
 *   oww→ow, uww→uw, ww→w, ddd→dd.
 * - Chữ thừa không thuộc âm tiết (nguyên âm/phụ âm lặp sau khi âm tiết
 *   đã đủ) hiện nguyên văn ở đuôi, KHÔNG làm vỡ âm tiết đã gõ:
 *   chusii→chúii, vuowfnnn→vườnnn (v2.3 ra "chusii"/"vuowfnnn" thô).
 * - CHỈ tiếng Việt (user chốt 16:12 18/12/2026: "gõ tiếng việt thì
 *   chỉ là tiếng việt thôi"): KHÔNG từ điển tiếng Anh, không khóa
 *   từng từ, không kiểu hoa nào là tín hiệu Anh. Chuỗi Telex hợp lệ
 *   luôn ra tiếng Việt ổn định từ đầu tới cuối, phím cuối không lật
 *   ngược thành Anh: ddos=đó, lux=lũ, beef=bề, door=dổ, test=tét,
 *   has=há, down=dơn, keep=kêp, DDOS=ĐÓ, AWS=Ắ. Đánh đổi có chủ
 *   đích: từ Anh trùng chuỗi Telex hợp lệ ra tiếng Việt.
 * - Chỉ cấu trúc không thể là một âm tiết Việt mới giữ nguyên văn
 *   (không phải từ điển): phụ âm đầu lạ (class, blog, stress, java),
 *   cụm mũ/móc gặp phụ âm cuối lạ (book, google, need), đuôi thừa
 *   trộn nguyên âm + phụ âm (access, excellent, wordpress, server,
 *   coffee), phụ âm đôi không phải hủy dấu (success, different),
 *   đã đóng âm tiết mà thừa phụ âm khác (bank, send), sh cuối
 *   (fish, cash), dấu chen trước nguyên âm không ghép cụm được là
 *   phụ âm đầu âm tiết sau (case, cafe, info), cụm đuôi lướt/mở
 *   đóng phụ âm cuối (v4.8 user báo afuck: àu là âm tiết thật
 *   nhưng àuc không tồn tại, dấu nhả ngay ở c thành afuc rồi
 *   afuck nguyên văn; cùng họ caisc/cianf/xuans; uy chỉ đóng
 *   nh/ch/t/p như huỳnh/quýt). Token trùng chuỗi âm tiết Việt
 *   hợp lệ vẫn đọc tiếng Việt theo chốt chỉ tiếng Việt kể cả
 *   thay dấu thả tự do (ajax = ẫ như choxof = chỗ, boxes = boé,
 *   fixes = fiế, vertex = vễt): muốn literal thì đúp phím dấu
 *   hủy dấu (ajjax/boxxes) như hass/tesst, không từ điển Anh.
 *   Móc w thừa kề nhau trong cụm ươ/oă đã móc được bỏ qua như
 *   w thừa không kề (thuowwng = thương, cuowwif = cười,
 *   hoawwjc = hoặc), hủy móc aww/oww/uww/dowwn giữ nguyên.
 * - Đường thoát gõ Anh/literal khi chủ ý: bấm đúp phím dấu hủy dấu
 *   hiện chữ gốc rồi gõ tiếp nối thẳng, phím hủy không hồi
 *   thành chữ thừa (hass=has, tesst=test, luxx=lux, misss=miss,
 *   cassa=casa, choxxo=choxo, v4.6 pussh=push, tassk=task,
 *   worrking=working, serrver=server, ajjax=ajax, offfice=
 *   office, affuck=afuck theo video máy thật v4.8/v4.9
 *   a→à→af→afu→afuc→afuck không nhấp nháy chữ đôi; xem
 *   [isToneCancelLiteralTail] + [toneCancelProofDouble]), bấm
 *   đúp phím mũ/móc hủy mũ (beeef=beef, dooor=door, dowwn=down,
 *   wwas=was), ddd hủy đ (dddos=ddos), z gỡ toàn bộ dấu thanh
 *   (casz=ca, test+z=tet). Không có công tắc cài đặt Anh/Việt.
 * - Backspace xóa đúng 1 ký tự hiển thị cuối: tiếng→tiến, cán→cá,
 *   hoà→ho, xoài→xoà, ngồi→ngồ, chúi→chú, vườn→vườ. Xem [backspace].
 *
 * Thêm dấu vào chữ đã chốt (v3.9, user 23:23 18/12): xóa dấu
 * cách/di chuyển con trỏ về cuối chữ rồi bấm phím biến đổi thì
 * chữ được nạp lại vào composing ([readoptBuffer]) và dấu ăn
 * như đang gõ dở, mọi dấu Telex, không autocorrect.
 *
 * Hạn chế biết trước: cụm "iu" đặt dấu lên "i" (chịu, dịu, líu đúng);
 * dấu thanh phải đặt từ sau nguyên âm đầu tiên trở đi (trước nguyên
 * âm phím s/f/r/x/j là phụ âm đầu, không phải dấu chờ). Từ Anh có
 * z sau âm tiết có dấu (horizon, maximize) không gõ nguyên văn
 * được vì z luôn gỡ dấu. Chuỗi trùng âm tiết Việt thả dấu tự do
 * (casa = cấ, sara = sẩ, choxo = chỗ) ra tiếng Việt theo rule
 * chỉ tiếng Việt; muốn literal thì đúp phím dấu (cassa, sarra,
 * choxxo).
 */
object TelexEngine {

    private val TONE_KEYS = setOf('s', 'f', 'r', 'x', 'j')

    /** Bảng dấu: mỗi nguyên âm → chuỗi 6 ký tự (không dấu + 5 dấu). */
    private val TONE_TABLE = mapOf(
        'a' to "aáàảãạ",
        'ă' to "ăắằẳẵặ",
        'â' to "âấầẩẫậ",
        'e' to "eéèẻẽẹ",
        'ê' to "êếềểễệ",
        'i' to "iíìỉĩị",
        'o' to "oóòỏõọ",
        'ô' to "ôốồổỗộ",
        'ơ' to "ơớờởỡợ",
        'u' to "uúùủũụ",
        'ư' to "ưứừửữự",
        'y' to "yýỳỷỹỵ",
    )

    private const val TONE_SAC = 1
    private const val TONE_HUYEN = 2
    private const val TONE_HOI = 3
    private const val TONE_NGA = 4
    private const val TONE_NANG = 5

    /** Phụ âm đầu hợp lệ (dạng thô, "dd" là đ; "gi"/"qu" xử lý riêng). */
    private val ONSET_PREFIXES = setOf(
        "b", "c", "ch", "d", "dd", "f", "g", "gh", "h", "k", "kh",
        "l", "m", "n", "ng", "ngh", "nh", "p", "ph", "q", "r", "s",
        "t", "th", "tr", "v", "x",
    )

    /** Phụ âm cuối hợp lệ của âm tiết tiếng Việt. */
    private val VALID_CODAS = setOf("c", "ch", "m", "n", "ng", "nh", "p", "t")

    /**
     * Cụm nguyên âm thô hợp lệ (nguyên âm + phím w biến đổi ở mọi vị trí
     * hợp lệ). Cụm ứng viên chỉ được ghép vào âm tiết khi nó là cụm hợp
     * lệ hoặc tiền tố của cụm hợp lệ; ngoài ra chữ mới là chữ thừa ở đuôi.
     */
    private val VOWEL_CLUSTERS = setOf(
        "a", "e", "i", "o", "u", "y", "w",
        "aa", "ee", "oo", "aw", "ow", "uw", "wa", "wo", "wi", "wu",
        "ai", "ao", "au", "ay", "eo", "eu", "ia", "ie", "iu", "oa", "oe", "oi",
        "ua", "ue", "ui", "uo", "uy", "ye",
        "aai", "aao", "aau", "aay", "eeo", "eeu", "iee", "yee", "ieu", "yeu",
        "uye", "uyee",
        "uoi", "oai", "oay", "uay", "uya", "oeo", "ooi", "ieeu", "yeeu",
        // Nguyên âm đệm u + gấp đôi, vòng sửa 2: uee thành uê như
        // thuế/Huế, uoo thành uô như luôn/muốn, uooi thành uôi như
        // tuổi, uaay thành uây như khuấy.
        "uee", "uoo", "uooi", "uaay",
        "uau", "oau",
        "uow", "uwo", "wuo", "uwa", "uaw", "wua", "owi", "uwi", "uwu",
        // oa + w móc thành oă (hoặc/xoắn/ngoặc/loắt, user
        // 23:26 18/12 "k gõ chữ hoawjc được"): w sau a hoặc xen
        // giữa o/a đều ghép, dấu thanh/phụ âm cuối thả tự do.
        "oaw", "owa",
        "oiw", "uiw", "uoiw", "uwoi", "uowi", "uowu", "uwou", "owu",
    )

    private val CLUSTER_PREFIXES: Set<String> = buildSet {
        for (cluster in VOWEL_CLUSTERS) {
            for (len in 1 until cluster.length) add(cluster.substring(0, len))
        }
    }

    /**
     * Cụm nguyên âm chỉ đứng âm tiết mở (đuôi lướt ai/ao/au/ay/
     * eo/iu/oi/ui, ia/ua/ưa, ưi/ưu/ơi/ươi/ươu/ơu, âi/âu/ây/êu/
     * iêu/yêu/uôi/oai/oay/uay/uây/uya/oeo/ôi): tiếng Việt không
     * đóng phụ âm cuối sau các cụm này, dạng đóng tương ứng là
     * cụm khác (ia->iê, ua->uô, ưa->ươ). Cụm này + phụ âm cuối
     * thì token không thể là một âm tiết Việt, giữ nguyên văn
     * ngay tại phím phụ âm cuối (v4.8, user báo gõ afuck không
     * được: a-f ăn huyền thành à, u ghép au thành àu là âm tiết
     * Việt thật, c đóng sau au thành àuc là cấu trúc không tồn
     * tại mà bản cũ vẫn giữ dấu tới phím k mới nhả nguyên văn;
     * cùng họ caisc/cianf/xuans/uoic/ieuc). Cụm oa/oe/oă/iê/yê/
     * uê/uô/ươ/uyê đóng được (oan/khoét/hoặc/tiên/yên/huệch/
     * muôn/vườn/nguyên) nên không ở đây; uy đóng được với
     * nh/ch/t/p (huỳnh/huých/quýt) nên xét riêng ở
     * [isImpossibleVietnamese].
     */
    private val OPEN_ONLY_CLUSTERS = setOf(
        "ai", "ao", "au", "ay", "eo", "ia", "iu", "oi", "ui", "ua",
        "wa", "wi", "wu",
        "aai", "aao", "aau", "aay", "eeo", "eeu", "ieu", "yeu",
        "uoi", "oai", "oay", "uay", "uya", "oeo", "ooi",
        "ieeu", "yeeu", "uooi", "uaay", "uau", "oau",
        "uwa", "uaw", "wua", "owi", "uwi", "uwu",
        "oiw", "uiw", "uoiw", "uwoi", "uowi", "uowu", "uwou", "owu",
    )

    /** Cặp gấp đôi/biến đổi mà bấm thêm lần nữa thì hủy (aaa→aa...). */
    private val CANCEL_PAIRS = setOf(
        "aa", "ee", "oo", "aw", "ow", "uw",
    )

    /**
     * Đuôi sau khi bấm đúp phím dấu hủy dấu có phải đường thoát
     * literal chủ ý không: phím hủy là phím chức năng, không
     * phải một chữ, nên chữ gõ tiếp sau nó nối thẳng vào chữ
     * đã hủy dấu (pussh=push, tassk=task, worrking=working,
     * serrver=server, ajjax=ajax, boxxes=boxes, offfice=
     * office, hasssle=hassle) — như hủy mũ/móc/đ đã collapse
     * sẵn (beeefs, dowwnload, dddosh). Lỗi user video v4.5:
     * gõ p-u-s ra pú, bấm s nữa hủy dấu ra pus, bấm h thành
     * pussh vì guard cấu trúc hồi phím hủy thành chữ thừa;
     * tester cũ chỉ compose("push") nguyên văn nên không thấy.
     * Chỉ collapse khi phần sau phím hủy không thể là cách
     * viết Anh của chính chữ đôi đó, để token Anh viết đúng
     * chính tả vẫn giữ nguyên văn theo cấu trúc: chữ đôi +
     * nguyên âm (mission/coffee/issue), ss+l/w/p/t
     * (hassle/password/passport/misstep),
     * ff+l/r/h/s (baffle/saffron/offhand/offset) không qua
     * cổng này. Ngược lại gõ ba phím dấu (hasssle/offfice/
     * errror), đuôi toàn phụ âm (pussh/tassk/worrk/urrl),
     * x/j đôi (Anh không viết xx/jj, trừ brand kiểu exxon),
     * rr trước phụ âm (Anh chỉ viết rr trước nguyên âm/y:
     * error/mirror/hurry) và cụm phụ âm lạ sau ss/ff
     * (sh/sk/sm/sn/sr/sg..., ft/fk/fm...) đều là phím hủy
     * chủ ý. Đánh đổi hẹp: asshole thành ashole (sh là
     * digraph s đơn như push/fish), exxon thành exon.
     *
     * v4.9 (video máy thật v4.8: a→à→af→affu→affuck, user
     * muốn afuck; tester v4.8 chỉ đi đường gõ thẳng afuck
     * a→à→àu→afuc→afuck nên không thấy): phím f thứ hai đã
     * hủy huyền hiện af, nhưng gõ tiếp nguyên âm u thì guard
     * chữ đôi hồi phím hủy thành ff như office/mission/
     * coffee. Hai đường này mơ hồ thật ở affu/offi (suffuse/
     * issue cũng là chữ đôi + nguyên âm), chỉ đuôi sau đó
     * mới phân biệt được bằng chính tả Anh: ck/tch/dge là
     * cách viết /k/, /tʃ/, /dʒ/ ngay sau nguyên âm ngắn,
     * không bao giờ đứng sau chữ đôi + nguyên âm (không có
     * chính tả Anh ss/ff/rr + nguyên âm + ck/tch/dge), nên
     * đuôi nguyên âm + ck/tch/dge chắc chắn là phím hủy
     * chủ ý rồi gõ tiếp (affuck=afuck, assuck=asuck,
     * arruck=aruck, affatch=afatch, affedge=afedge,
     * affucking=afucking; x/j đã collapse mọi đuôi từ
     * v4.6, hủy móc w/đ dd đã collapse sẵn awwake=awake,
     * dowwnload=download, dddog=ddog). Đuôi mơ hồ còn lại
     * giữ nguyên văn chữ đôi thật (office/mission/coffee/
     * effect/missing/correct/assign/suffuse/issue/buffer),
     * muốn thoát literal ở các đuôi đó thì gõ ba phím dấu
     * (offfice/misssion/cofffee). v4.9 còn hiện affu/affuc
     * chữ đôi tới phím k mới nhả afuck; user bác logic đó
     * bằng video máy thật 07:01 22/12/2026 ("vẫn ra 2 chữ
     * f, xong gõ xong thì bị xoá đi"). v5.0: đúp phím dấu
     * kề nhau là phím chức năng có trạng thái nhớ trong
     * phiên gõ từ (State.toneCancelFunction + session ở
     * Service), trạng thái mơ hồ hiện chữ đơn
     * (affu=afu, affuc=afuc, offi=ofi, offic=ofic), chỉ khi
     * đuôi chứng minh chữ đôi thật bằng chính tả tổng quát
     * mới hiện chữ đôi một lần (office/mission/coffee).
     * Vòng 2 tester độc lập bắt khẳng định cũ sai ở tiền tố
     * tch/dge + rr+y trước ck (affatc/affed/arry hiện đôi
     * rồi phím khép đuôi xoá một chữ, 221/540 ca ma trận):
     * tiền tố của đuôi khóa literal không được chứng minh
     * chữ đôi, xem toneCancelProofDouble. Đuôi khóa literal
     * ở hàm này không chứng minh chữ đôi.
     */
    private fun isToneCancelLiteralTail(st: State): Boolean {
        val cancel = st.toneCancelledBy
        if (cancel == '\u0000' || st.suffix.isEmpty() ||
            st.suffix[0] != cancel
        ) {
            return false
        }
        var i = 0
        while (i < st.suffix.length && st.suffix[i] == cancel) i++
        if (i == st.suffix.length) return true
        // Rule collapse mới chỉ cho âm tiết sạch chưa đóng coda
        // và cụm chưa mũ/móc (trừ w đầu token là phụ âm Anh):
        // forward (cụm owa, r thứ hai là chữ -ward) và
        // expressjs (đã có coda p + đuôi e) giữ nguyên văn,
        // không coi phím dấu lặp xa là phím hủy.
        val effGate = effectiveCluster(st)
        val cleanSyllable = st.coda.isEmpty() &&
            (applyVowelMarks(effGate) == effGate ||
                (st.onset.isEmpty() && st.vowel.startsWith("w")))
        val rest = st.suffix.substring(1)
        if (cleanSyllable) {
            // Gõ ba phím dấu trở lên rồi gõ tiếp (hasssle,
            // offfice, errror, misssion): chính tả Anh không
            // có chữ ba, phím thứ hai chắc chắn là phím hủy.
            if (i >= 2) return true
            // Đuôi toàn phụ âm sau phím hủy (pussh, tassk,
            // worrk, urrl, porrt): chữ đôi Anh không đứng
            // trước cụm phụ âm cuối token.
            if (rest.all { !isVowel(it) }) return true
            // x/j không bao giờ đôi trong chính tả Anh:
            // ajjax, boxxes, nexxt là phím hủy rồi gõ tiếp.
            if (cancel == 'x' || cancel == 'j') return true
            // v4.9: đuôi nguyên âm + ck/tch/dge không thể là
            // chính tả Anh của chữ đôi thật (ck/tch/dge chỉ
            // đứng ngay sau nguyên âm ngắn, không sau chữ
            // đôi + nguyên âm): affuck/assuck/arruck/
            // affatch/affedge/affucking là phím hủy dấu chủ
            // ý rồi gõ tiếp, phím hủy không hồi thành chữ.
            // Đuôi nguyên âm mơ hồ khác (office/mission/
            // coffee/effect/missing) giữ nguyên văn ở dưới.
            if (isVowel(rest[0]) && rest.length >= 3) {
                val tail = rest.substring(1)
                if (tail.startsWith("ck") ||
                    tail.startsWith("tch") ||
                    tail.startsWith("dge")
                ) {
                    return true
                }
            }
            if (!isVowel(rest[0])) {
                // Cụm phụ âm sau chữ đôi: chỉ giữ nguyên văn
                // khi là ngữ cảnh chữ đôi Anh thật (hassle,
                // password, passport, misstep, baffle,
                // saffron, offhand, offset); còn lại là phím
                // hủy + cụm Anh của chữ đơn (sh/sk, ft, rk...).
                return when (cancel) {
                    's' -> rest[0] !in "lwpt"
                    'f' -> rest[0] !in "lrhs"
                    'r' -> rest[0] != 'h'
                    else -> true
                }
            }
        }
        // Chỉ một phụ âm cuối Việt sau đúng một chữ dấu hủy:
        // tesst (s+t) qua, tessst (ss+t) không phải dạng thoát.
        if (rest in VALID_CODAS) return true
        // v4.3: đúp phím dấu là đường thoát literal cho chính
        // âm tiết thả dấu tự do (cassa = casa, choxxo = choxo,
        // cassai = casai, cassan = casan): sau chữ dấu hủy là
        // nguyên âm/đuôi lướt (+ phụ âm cuối) hiện nguyên văn.
        // Đuôi trộn phụ âm lạ (hassle, coffee) không qua cổng.
        val eff = effectiveCluster(st)
        if (rest.all { isVowel(it) }) {
            // array: không onset + đúp r hủy hỏi + đuôi ay là
            // token Anh, không phải thoát literal âm tiết Việt
            // (cassay có onset vẫn thoát như cũ).
            if (st.onset.isEmpty() && cancel == 'r' &&
                rest == "ay"
            ) {
                return false
            }
            return (rest.length == 1 && rest[0] in "aeo") ||
                (eff.isNotEmpty() && rest[0] == eff[eff.length - 1])
        }
        return rest.length >= 2 && eff.isNotEmpty() &&
            rest[0] == eff[eff.length - 1] &&
            rest.substring(1) in VALID_CODAS
    }

    /** Phần đuôi sau phím hủy dấu trong suffix, null nếu suffix
     *  không bắt đầu bằng phím hủy hoặc ba phím dấu (chữ đôi
     *  literal đã rõ). Hủy sau coda/đuôi khác như
     *  discussion/business không qua đường này. */
    private fun toneCancelRest(st: State): String? {
        val cancel = st.toneCancelledBy
        if (cancel == '\u0000' || st.suffix.isEmpty() ||
            st.suffix[0] != cancel
        ) {
            return null
        }
        if (st.suffix.length >= 2 && st.suffix[1] == cancel) {
            return null
        }
        return st.suffix.substring(1)
    }

    /**
     * v5.0: đuôi sau phím hủy dấu kề nhau đã CHỨNG MINH chữ
     * đôi thật chưa (office/mission/coffee). Chưa chứng minh
     * thì hiện chữ ĐƠN như user đã hủy dấu (affu=afu,
     * affuc=afuc, offi=ofi, offic=ofic, missi=misi,
     * missio=misio) thay vì hồi phím hủy thành chữ đôi rồi
     * nhả ở ck như v4.9 (video máy thật
     * a→à→af→affu→affuc→afuck, user bác). Chứng minh bằng
     * chính tả tổng quát, không từ điển, không vá từng chữ:
     * đuôi nguyên âm+phụ âm khép (ice/ion/ect/air/use/ign/
     * ume), ee/ue/ie/oe (coffee/issue), ay (essay/array),
     * đuôi hai ký tự khép (er/in/ix/le/ib), -ing sau ss/ff
     * cụm i (missing/kissing). Mơ hồ giữ chữ đơn: một
     * nguyên âm, nguyên âm+c/g/s chưa khép (affuc/offic/
     * effec/assig/suffus), cặp nguyên âm không cuối e/y
     * (affua=afua), và mọi TIỀN TỐ của đuôi khóa literal
     * nguyên âm+ck/tch/dge (vòng 2 tester: affatch hiện
     * afat→affatc→afatch, affedge afe→affed→affedg→
     * afedge, arryck arry→aryc→aryck; 221/540 ca ma trận
     * nguyên âm×dấu×nguyên âm đuôi×ck/tch/dge hiện đôi
     * trung gian rồi bị xoá ở phím khép): nguyên âm+t/d
     * (tiền tố tch/dge, trùng hình dạng asset/passed/
     * buffet), nguyên âm+tc/dg, và y sau rr (carry trùng
     * hình dạng aryck) đều chưa chứng minh lúc gõ; chốt
     * chữ đôi ở composeForCommit như traffic/luffy
     * (asset/carry/passed hiện aset/cary/pased lúc
     * composing, space chốt asset/carry/passed; gõ tiếp
     * đuôi khác tch/dge/ck thì chứng minh ở phím đó:
     * assets/carrying). Đuôi khóa literal (ck/tch/dge,
     * cụm phụ âm, x/j, ba phím, thoát thả dấu cassa/choxxo/
     * cassan) không chứng minh. Hủy không kề
     * (forward/server/discussion/ternor) không khóa
     * toneCancelFunction nên giữ guard cấu trúc cũ. Đánh
     * đổi ghi rõ: chữ đôi thật hiện đơn lúc mơ hồ rồi chữ
     * thứ hai chen vào một lần ở phím khép đuôi/chốt token
     * (ofi/ofic→office, misi/misio→mission, cofe→coffee
     * như sẵn có, aset/cary→asset/carry ở space); literal
     * chữ
     * đơn cùng hình dạng đuôi chứng minh được (ofice/
     * mision) không gõ bằng đúp phím, thoát bằng xóa-lui-
     * rồi-gõ-lại đuôi trong phiên hủy dấu (office xóa về of
     * gõ ice = ofice) hoặc ba phím cho chữ đôi
     * (offfice=office).
     */
    private fun toneCancelProofDouble(st: State): Boolean {
        if (!st.toneCancelFunction) return false
        val cancel = st.toneCancelledBy
        val rest = toneCancelRest(st) ?: return false
        if (cancel == 'x' || cancel == 'j') return false
        // -ing sau ss/ff + cụm i là hậu tố Anh (missing/
        // kissing/miffing), không phải thoát thả dấu cassan.
        if (rest == "ing" && (cancel == 's' || cancel == 'f') &&
            effectiveCluster(st) == "i"
        ) {
            return true
        }
        if (isToneCancelLiteralTail(st)) return false
        // y sau phím hủy (kể cả rr+y carry/sorry) là tiền tố
        // của y+ck (arryck=aryck): chưa chứng minh lúc gõ,
        // chốt đôi ở commit như ss/ff+y (luffy). Gõ tiếp
        // đuôi không phải ck (carrying) chứng minh ở dưới.
        if (rest == "y") return false
        if (rest.length < 2) return false
        if (rest in setOf("ee", "ue", "ie", "oe")) return true
        if (rest.length == 2) {
            // Đuôi phụ âm+nguyên âm không phải -le
            // (vuowffna=vươfna thoát + na, không phải chữ đôi
            // Anh -ffna) thì chưa chứng minh.
            if (!isVowel(rest[0]) && rest[1] != 'e') return false
            if (isVowel(rest[0]) && rest[1] in "cgs") return false
            // Nguyên âm+t/d là tiền tố tch/dge (affet/affed
            // trước affetch/affedge) trùng hình dạng cuối từ
            // asset/passed/buffet: chưa chứng minh lúc gõ,
            // chốt đôi ở commit, gõ tiếp c/g khép tch/dge
            // thì giữ chữ đơn, gõ tiếp khác (assets) chứng
            // minh ở phím đó.
            if (isVowel(rest[0]) && rest[1] in "td") return false
            // Vòng sửa 2: nguyên âm+phím dấu (assaf/arrar/
            // assaj) là tiền tố hủy dấu lần hai trong token
            // (phím sau trùng phím đó sẽ hủy dấu âm tiết
            // sau), không chứng minh chữ đôi lúc gõ kẻo lần
            // đầu hồi đôi rồi bị xóa ở phím hủy thứ hai.
            // Đuôi Anh thật er/or/ix (buffer/mirror/affix)
            // hiện đơn lúc gõ, chốt đôi ở commit như
            // traffic/lessen.
            if (isVowel(rest[0]) && rest[1] in TONE_KEYS) {
                return false
            }
            if (isVowel(rest[0]) && isVowel(rest[1])) {
                return rest[1] == 'e' || rest[1] == 'y'
            }
            return true
        }
        if (isVowel(rest[0]) &&
            (rest.substring(1).startsWith("ck") ||
                rest.substring(1).startsWith("tch") ||
                rest.substring(1).startsWith("dge"))
        ) {
            return false
        }
        // Nguyên âm+tc/dg là tiền tố chưa khép của tch/dge
        // (affatc/affedg): phím h/e tiếp theo khóa literal
        // chữ đơn, chứng minh ở đây sẽ hiện đôi rồi bị xoá
        // đúng mẫu user bác. Không chính tả Anh chữ đôi +
        // nguyên âm + tc/dg ngoài đường tch/dge đó.
        if (rest.length == 3 && isVowel(rest[0]) &&
            rest.substring(1) in setOf("tc", "dg")
        ) {
            return false
        }
        // Kéo dài nguyên âm sau chữ đôi đã rõ (coffeee/
        // issuee) vẫn chữ đôi, không nhả thành chữ đơn ở
        // phím kéo dài.
        if (rest.all { isVowel(it) }) {
            return rest.substring(0, 2) in
                setOf("ee", "ue", "ie", "oe")
        }
        return rest.any { isVowel(it) } &&
            rest.any { !isVowel(it) }
    }

    /** Đang hủy dấu kề nhau chưa chứng minh chữ đôi: hiện chữ
     *  đơn construction, guard chữ đôi không hồi phím hủy.
     *  Gồm cả hủy sau đuôi kéo dài (meoooffa=meooofa) miễn
     *  toneCancelFunction đã khóa và chưa literal hóa. Hủy
     *  xa không kề (forward r...r, fortress) giữ guard cũ. */
    private fun toneCancelPendingSingle(st: State): Boolean {
        if (!st.toneCancelFunction || st.literal != null ||
            toneCancelProofDouble(st)
        ) {
            return false
        }
        // Hủy sau khi âm tiết đã đóng coda + đuôi phụ âm lạ
        // (expressjs: cụm ee + coda p + ssjs) là token cấu
        // trúc Anh, giữ nguyên văn như trước; hủy sau coda +
        // đuôi nguyên âm (canssa=cansa) vẫn chữ đơn.
        val rest = toneCancelRest(st)
        return !(st.coda.isNotEmpty() && !rest.isNullOrEmpty() &&
            !isVowel(rest[0]))
    }

    /**
     * v5.0 vòng sửa 2 (tester độc lập): hai lần hủy dấu
     * trong một token. Phiên chỉ nhớ một phím hủy nên lần
     * đầu hồi chữ đôi (assaffuck ra assaffuck thay vì
     * asafuck từng phím đơn cả hai, assoff ra assoff thay
     * vì asof; affass=afas và affuckassuck=afuckasuck đúng
     * phải giữ). Mỗi cặp đúp phím dấu đứng sau nguyên âm
     * là một "site" hủy dấu, đoạn sau site tới site kế
     * tiếp (bỏ nguyên âm của site sau khi đoạn kết thúc
     * bằng hai nguyên âm: giraffe+assuck đoạn ea -> e,
     * office+assuck icea -> ice) phân loại bằng chính rule
     * một site: khóa literal mạnh (x/j, nguyên âm+ck/tch/
     * dge, đuôi toàn phụ âm pussh/tassk) đơn mãi; chứng
     * minh (ice/ion/ee/le/ing) đôi ngay; đuôi chốt
     * (e/en/in/es/y/ic/er/or/ix, nguyên âm+t/d asset, site
     * cuối sau e kiểu -ness) đơn lúc gõ đôi lúc chốt, trừ
     * khi token có site chứng minh/khóa mạnh khác thì đôi
     * ngay (possession, giraffeassuck); yếu (cassa, đoạn
     * một nguyên âm, assessment đoạn ment) thừa hưởng site
     * mạnh nhất còn lại; mơ hồ (đoạn rỗng/nguyên âm đơn/
     * nguyên âm+c/g/s/t/d) đơn lúc gõ, chốt mới thừa
     * hưởng chứng minh/đuôi chốt. Nhờ vậy assassin/assess/
     * possess/mississippi/effectiveness giữ chữ đôi thật,
     * officeassuck/assuckoffice trộn đôi+đơn đúng từng
     * site, assaffuck/affassuck đơn cả hai. Cặp ba phím
     * dấu (offfice) và cặp đôi trong token cấu trúc
     * literal mà phím dấu chưa từng ăn dấu
     * (classless/stressless/embarrass) giữ đường cũ.
     */
    private data class ToneCancelSite(
        val start: Int,
        val key: Char,
        val prev: Char,
    )

    /** Phiên hủy dấu một site cho Service nhớ danh sách. */
    data class ToneCancelSiteState(
        val key: Char,
        val index: Int,
        val proven: Boolean,
    )

    private fun toneCancelSites(
        text: String,
    ): List<ToneCancelSite>? {
        if (text.isEmpty() || text.any { it !in 'a'..'z' }) {
            return null
        }
        val sites = mutableListOf<ToneCancelSite>()
        var i = 0
        while (i < text.length) {
            if (text[i] in TONE_KEYS) {
                var j = i
                while (j < text.length && text[j] == text[i]) j++
                if (j - i >= 3 && i > 0 && isVowel(text[i - 1])) {
                    return null
                }
                if (j - i == 2 && i > 0 && isVowel(text[i - 1])) {
                    sites.add(
                        ToneCancelSite(i, text[i], text[i - 1]),
                    )
                }
                i = j
            } else {
                i++
            }
        }
        return sites
    }

    private fun toneCancelSiteClasses(
        text: String,
        sites: List<ToneCancelSite>,
    ): List<String> = sites.mapIndexed { pos, site ->
        val end = if (pos + 1 < sites.size) {
            sites[pos + 1].start
        } else {
            text.length
        }
        var core = text.substring(site.start + 2, end)
        if (core.length >= 2 && isVowel(core[core.length - 1]) &&
            isVowel(core[core.length - 2])
        ) {
            core = core.dropLast(1)
        }
        val st = State()
        st.onset = if (site.start == 1) "" else "c"
        st.vowel = site.prev.toString()
        st.toneCancelledBy = site.key
        st.toneCancelFunction = true
        st.suffix = site.key + core
        when {
            site.key in "xj" ||
                (core.isNotEmpty() &&
                    core.all { !isVowel(it) } &&
                    (core.length >= 2 || core in setOf("h", "k"))) ||
                (core.length >= 3 && isVowel(core[0]) &&
                    (core.substring(1).startsWith("ck") ||
                        core.substring(1).startsWith("tch") ||
                        core.substring(1).startsWith("dge"))) ->
                "strong"
            (core == "e" && site.key in "sfr") ||
                (core.isEmpty() && site.prev == 'e' &&
                    site.key in "sfr") ||
                ((core == "en" || core == "in") &&
                    site.key in "sf" && site.prev in "ei") ||
                (core in setOf(
                    "es", "y", "ic", "er", "or", "ix",
                ) && site.key in "sfr") ||
                (core.length == 2 && isVowel(core[0]) &&
                    core[1] in "td" && site.key in "sfr" &&
                    !isToneCancelLiteralTail(st)) -> "commit"
            toneCancelProofDouble(st) -> "proof"
            core.isNotEmpty() && isToneCancelLiteralTail(st) ->
                "weak"
            else -> "ambiguous"
        }
    }

    /** (đôi lúc gõ, đôi lúc chốt) cho từng site. */
    private fun toneCancelSiteDoubles(
        classes: List<String>,
    ): List<Pair<Boolean, Boolean>> {
        val hasStrong = "strong" in classes
        val hasProof = "proof" in classes
        val hasCommit = "commit" in classes
        return classes.map { cls ->
            when (cls) {
                "strong" -> false to false
                "proof" -> true to true
                "commit" -> (hasProof || hasStrong) to true
                // Site mơ hồ đơn lúc gõ kể cả site trước đã
                // chứng minh (officeass/officeassu không chen
                // đôi rồi bị xóa ở uck), chốt mới thừa hưởng.
                "ambiguous" -> false to
                    (!hasStrong && (hasProof || hasCommit))
                else -> when {
                    hasStrong -> false to false
                    hasProof -> true to true
                    hasCommit -> false to true
                    else -> false to false
                }
            }
        }
    }

    private fun collapseToneCancelSites(
        raw: String,
        forCommit: Boolean,
        minSites: Int,
    ): String? {
        val text = raw.lowercase()
        val sites = toneCancelSites(text) ?: return null
        if (sites.size < minSites) return null
        if (!replay(raw).toneCancelFunction) return null
        val doubles = toneCancelSiteDoubles(
            toneCancelSiteClasses(text, sites),
        )
        val drop = sites.zip(doubles)
            .filter { !if (forCommit) it.second.second
                else it.second.first }
            .map { it.first.start + 1 }
            .toSet()
        val result = text.filterIndexed { i, _ -> i !in drop }
        val capitalized = raw[0].isUpperCase()
        val allCaps = raw.all {
            !it.isLetter() || it.isUpperCase()
        }
        return applyCase(result, capitalized, allCaps)
    }

    /**
     * Đuôi token dài tràn trần buffer (vòng sửa 2, lỗi 5):
     * mảnh đuôi giữ nguyên văn không ăn dấu Telex, nhưng
     * cặp hủy dấu trong mảnh vẫn collapse đúng từng site
     * (affuckaffuck -> afuckafuck, office/traffic giữ đôi
     * theo chứng minh/chốt) thay vì hồi chữ đôi sau trần.
     */
    fun collapseLiteralTail(
        raw: String,
        forCommit: Boolean = false,
    ): String {
        if (raw.isEmpty()) return raw
        return collapseToneCancelSites(raw, forCommit, 1)
            ?: raw
    }

    /** Phiên hủy dấu mọi site trong buffer thô, rỗng khi
     *  dưới hai site (Service giữ phiên một site như cũ). */
    fun toneCancelSessions(
        raw: String,
    ): List<ToneCancelSiteState> {
        val text = raw.lowercase()
        val sites = toneCancelSites(text) ?: return emptyList()
        if (sites.size < 2 ||
            !replay(raw).toneCancelFunction
        ) {
            return emptyList()
        }
        val doubles = toneCancelSiteDoubles(
            toneCancelSiteClasses(text, sites),
        )
        val out = mutableListOf<ToneCancelSiteState>()
        var drops = 0
        for ((site, dbl) in sites.zip(doubles)) {
            out.add(
                ToneCancelSiteState(
                    site.key, site.start - drops, dbl.first,
                ),
            )
            if (!dbl.first) drops++
        }
        return out
    }

    /** Buffer thô đã chứng minh chữ đôi thật chưa (Service
     *  nhớ trạng thái phiên hủy dấu). Nhiều site: site
     *  CUỐI đôi lúc gõ chưa (xóa lui theo site cuối). */
    fun isToneCancelProvenDouble(raw: String): Boolean {
        val sites = toneCancelSites(raw.lowercase())
        if (sites != null && sites.size >= 2 &&
            replay(raw).toneCancelFunction
        ) {
            return toneCancelSiteDoubles(
                toneCancelSiteClasses(raw.lowercase(), sites),
            ).last().first
        }
        return toneCancelProofDouble(replay(raw))
    }

    /** Buffer thô có phải đuôi hủy dấu đã khóa literal không
     *  (affuck/pussh: xóa-lui giữ phiên hủy dấu). */
    fun isToneCancelLiteralTail(raw: String): Boolean {
        val sites = toneCancelSites(raw.lowercase())
        if (sites != null && sites.size >= 2 &&
            replay(raw).toneCancelFunction
        ) {
            return toneCancelSiteClasses(
                raw.lowercase(), sites,
            ).last() == "strong"
        }
        return isToneCancelLiteralTail(replay(raw))
    }

    /** Buffer thô đang hủy dấu kề nhau chưa chứng minh chữ
     *  đôi không (traffic/offic: xóa-lui giữ chữ đơn). */
    fun isToneCancelPendingSingle(raw: String): Boolean {
        val sites = toneCancelSites(raw.lowercase())
        if (sites != null && sites.size >= 2 &&
            replay(raw).toneCancelFunction
        ) {
            return !toneCancelSiteDoubles(
                toneCancelSiteClasses(raw.lowercase(), sites),
            ).last().first
        }
        return toneCancelPendingSingle(replay(raw))
    }

    /**
     * Vị trí hiển thị (độ dài hiển thị trước chữ hủy,
     * af/of=1, pus=2) nếu bấm
     * [key] trên buffer [raw] là hủy dấu đang có hiệu lực, -1
     * nếu không. Service nhớ trạng thái phiên này (phím hủy +
     * vị trí) để xóa-lui-rồi-gõ-lại đuôi không hồi dấu/chữ
     * đôi (af + u = afu, of + ice = ofice); xóa qua vị trí
     * hủy (còn a/o) thì xóa phiên. Buffer thô cũng mang cặp
     * đúp nên restart/readopt/undo không mất trạng thái hiển
     * thị.
     */
    fun toneCancelDisplayIndex(raw: String, key: Char): Int {
        val keyLower = key.lowercaseChar()
        if (keyLower !in TONE_KEYS) return -1
        // Hủy dấu lần hai trong token (assaf + f): dấu của
        // âm tiết sau không còn trong replay một âm tiết,
        // nhưng cặp đúp mới là site hủy dấu thứ hai, vị trí
        // hiển thị là chỗ chữ đơn của site đó.
        val text = raw.lowercase()
        if (text.length >= 2 && text[text.length - 1] == keyLower &&
            isVowel(text[text.length - 2]) &&
            replay(text).toneCancelFunction
        ) {
            val sites = toneCancelSites(text + keyLower)
            if (sites != null && sites.size >= 2) {
                val doubles = toneCancelSiteDoubles(
                    toneCancelSiteClasses(text + keyLower, sites),
                )
                val dropBefore = sites.dropLast(1)
                    .zip(doubles.dropLast(1))
                    .count { !it.second.first }
                return sites.last().start - dropBefore
            }
        }
        val st = replay(raw)
        if (st.tone == 0 || st.toneKey != keyLower) return -1
        if (st.literal != null ||
            isImpossibleVietnamese(raw.lowercase(), st)
        ) {
            return -1
        }
        return compose(raw).length
    }

    /**
     * Dạng chốt token (space/dấu câu/Enter/số): như [compose],
     * trừ đuôi cuối từ Anh chưa chứng minh trong lúc gõ
     * (-ffe/-sse/-rre một nguyên âm e, -en/-in trùng cụm,
     * -es/-y/-ic, nguyên âm+t/d tiền tố tch/dge trùng
     * asset/passed/buffet: giraffe/lessen/tiffin/passes/
     * luffy/traffic/carry/asset/passed hiện giafe/lesen/
     * tifin/pases/lufy/trafic/cary/aset/pased để đường
     * affeck/affuck/affetch/affedge/arryck sạch từng phím,
     * chốt thì chữ đôi thật như trước v5.0; riêng đuôi
     * thoát thả dấu nguyên âm+t trùng cụm (cassat=casat)
     * giữ chữ đơn cả ở chốt). Đánh đổi ghi rõ: chữ thứ hai
     * chen vào ở phím chốt cho các đuôi đó; literal chữ đơn
     * cùng hình dạng thoát bằng xóa-lui-rồi-gõ-lại đuôi
     * trong phiên hủy dấu.
     */
    fun composeForCommit(raw: String): String {
        if (raw.isEmpty()) return raw
        collapseToneCancelSites(raw, true, 2)?.let { return it }
        val st = replay(raw)
        if (!st.toneCancelFunction) return compose(raw)
        val rest = toneCancelRest(st) ?: return compose(raw)
        val cancel = st.toneCancelledBy
        if (rest == "e" && cancel in "sfr") return raw
        if ((rest == "en" || rest == "in") &&
            (cancel == 's' || cancel == 'f') &&
            effectiveCluster(st) in setOf("e", "i")
        ) {
            return raw
        }
        if (rest in setOf("es", "y", "ic", "er", "or", "ix") &&
            cancel in "sfr"
        ) {
            return raw
        }
        // Nguyên âm+t/d cuối token (asset/passed/buffet)
        // chốt chữ đôi; thoát thả dấu cassat (đuôi khóa
        // literal) giữ chữ đơn casat cả ở chốt.
        if (rest.length == 2 && isVowel(rest[0]) &&
            rest[1] in "td" && cancel in "sfr" &&
            !isToneCancelLiteralTail(st)
        ) {
            return raw
        }
        return compose(raw)
    }

    /**
     * Token không thể là âm tiết tiếng Việt thô thì giữ nguyên văn,
     * không bỏ dấu/không ăn phím đôi (lỗi chặn audit r2: access->
     * acces, excellent->ẽcellent, wordpress->ươdpres, info->ìno).
     * Nhận diện cấu trúc thuần túy (không từ điển Anh): token
     * không phải một âm tiết Việt thì không mất chữ:
     * - chứa ký tự không phải chữ cái (số trong username/token).
     * - bắt đầu "www" (ww đơn độc vẫn là hủy móc = w).
     * - phụ âm đôi ss/ff/rr/ll/tt/pp/cc...: tiếng Việt thô chỉ có
     *   dd=đ đầu âm tiết, đúp phím dấu hủy dấu ở cuối (ass->as,
     *   tieengss->tiengs), lặp phụ âm cuối (vuowfnnn->vườnnn),
     *   hủy móc ww ở cuối cặp (aww->aw). Ngoài các ca đó là Anh.
     * - đuôi thừa (suffix) trộn nguyên âm + phụ âm: âm tiết Việt
     *   đã đủ mà còn cả nguyên âm lẫn phụ âm thì là âm tiết/từ
     *   khác (access, excellent, wordpress, different, error,
     *   kietvu, fishball). Đuôi thừa hợp lệ chỉ gồm 1 loại:
     *   nguyên âm lặp (chusii), phụ âm cuối lặp (vuowfnnn),
     *   1 phụ âm đơn (casb->cáb), phím hủy dấu (chusis->chuis).
     * - đuôi thừa >=2 phụ âm khác nhau (month, mysql, darkn...).
     * - đã có phụ âm cuối mà còn thừa 1 phụ âm khác (bank, send,
     *   want, camp): âm tiết Việt đã đóng, thừa là Anh. Trừ lặp
     *   phụ âm cuối và phím hủy dấu ở trên.
     * - phụ âm cuối + phím dấu + nguyên âm (info, cansa): phím
     *   dấu ở đó là phụ âm đầu của âm tiết sau, không phải dấu.
     * - kết thúc "sh" với s là phím dấu (fish, cash): h không
     *   phải phụ âm cuối Việt, cụm sh là Anh.
     */
    private fun isImpossibleVietnamese(text: String, st: State): Boolean {
        for (c in text) {
            if (c !in 'a'..'z') return true
        }
        if (text.startsWith("www")) return true
        // Hủy chủ ý là đường thoát literal: ddd hủy đ (dddos=ddos),
        // đúp phím mũ/móc hủy mũ (beeef=beef, dowwn=down, wwas=was)
        // thì đuôi sau đó hiện nguyên văn, không bị guard cấu trúc
        // lật lại thành buffer thô. Đánh đổi hẹp: powwow (ww thật
        // trong từ Anh) thành powow theo đúng nghĩa hủy móc.
        if (st.onsetCancelled || st.clusterCancelled) return false
        // Đúp phím dấu hủy dấu + đuôi sạch (chữ dấu lặp lại và/hoặc
        // một phụ âm cuối Việt): hass=has, tesst=test, misss=miss,
        // offf=off. Đuôi trộn nguyên âm vẫn literal cấu trúc như cũ
        // (coffee/different/hassle không thành cofee/diferent/hasle).
        if (isToneCancelLiteralTail(st)) return false
        // Phụ âm đôi.
        for (i in 1 until text.length) {
            val c = text[i]
            if (c != text[i - 1] || isVowel(c)) continue
            // dd/ddd đầu âm tiết là đ / hủy đ.
            if (c == 'd' && i <= 2 && text[0] == 'd') continue
            // Hủy móc: aww/oww/uww/ww (cụm đã hủy, ww ở cuối).
            if (c == 'w' && st.clusterCancelled && i == text.length - 1) {
                continue
            }
            // Móc w thừa trong cụm đã móc dài >=3 (ươ/oă/ưa/ươi:
            // thuowwng = thương, cuowwif = cười, hoawwjc = hoặc,
            // vuonwwf = vườn): replay bỏ qua phím w thừa như w
            // không kề nhau (thuowngw), guard phụ âm đôi không
            // được literal hóa cả token chỉ vì hai phím móc kề
            // nhau khi gõ nhanh cả hai móc sau cụm uo/oa (v4.8).
            // Hủy móc thật (aww/oww/uww/dowwn) là clusterCancelled
            // đã thoát ở trên, không qua đây.
            if (c == 'w' && !st.clusterCancelled &&
                'w' in st.vowel && effectiveCluster(st).length >= 3
            ) {
                continue
            }
            // Đúp phím dấu hủy dấu ở cuối, âm tiết trước đó sạch:
            // ass->as, terr->ter, tieengss->tiengs, tess->tes.
            if (i == text.length - 1 && c in TONE_KEYS && st.tone == 0 &&
                st.suffix.isNotEmpty() &&
                st.suffix[st.suffix.length - 1] == c &&
                (st.suffix.length == 1 ||
                    st.suffix.dropLast(1).all { isVowel(it) })
            ) {
                continue
            }
            // Lặp phụ âm cuối: vuowfnnn, cann, camm, catt.
            if (st.coda.isNotEmpty() && st.coda[st.coda.length - 1] == c &&
                st.suffix.isNotEmpty() && st.suffix.all { it == c }
            ) {
                continue
            }
            return true
        }
        // Cụm đuôi lướt/mở + phụ âm cuối không phải âm tiết
        // Việt (xem OPEN_ONLY_CLUSTERS): dấu nhả ngay tại phím
        // phụ âm cuối, chữ giữ nguyên văn, phím sau nối thẳng
        // (afuc/afuck, caisc, cianf, xuans, uoic, ieuc). uy chỉ
        // đóng với nh/ch/t/p (huỳnh/huých/quýt), uy + c/m/n/ng
        // cũng nguyên văn. Đệm gi/qu xét cụm hiệu dụng nên
        // giac/quan (eff a) vẫn đóng bình thường.
        if (st.coda.isNotEmpty()) {
            val eff = effectiveCluster(st)
            if (eff in OPEN_ONLY_CLUSTERS) return true
            if (eff == "uy" && st.coda !in setOf("nh", "ch", "t", "p")) {
                return true
            }
        }
        val suffix = st.suffix
        if (suffix.isEmpty()) return false
        var suffixHasVowel = false
        var suffixHasConsonant = false
        for (c in suffix) {
            if (isVowel(c)) suffixHasVowel = true else suffixHasConsonant = true
        }
        if (suffixHasVowel && suffixHasConsonant) {
            // ternor/tenorr -> tenor: đuôi nguyên âm + phím hủy dấu
            // là hủy dấu thả tự do, không phải từ Anh (error/horror
            // đuôi dài hơn nên vẫn literal, bonus/virus không có
            // phím hủy dấu nên vẫn literal).
            // Đuôi hủy dấu: nguyên âm (kể cả kéo dài meoooff ->
            // meooof) + phím hủy dấu ở cuối.
            // business: cụm đôi ui đã đóng coda n rồi còn đuôi
            // es là âm tiết/từ Anh khác, không phải hủy dấu
            // (ternor cụm đơn e + coda n vẫn hủy như cũ).
            val cancelSuffix = suffix.length >= 2 &&
                !(st.coda.isNotEmpty() && st.vowel.length > 1) &&
                suffix.dropLast(1).all { isVowel(it) } &&
                suffix[suffix.length - 1] in TONE_KEYS && st.tone == 0 &&
                (st.toneCancelledBy == suffix[suffix.length - 1] ||
                    (suffix.length == 2 && text.length >= 2 &&
                        text[text.length - 1] == suffix[1] &&
                        text[text.length - 2] == suffix[1]))
            if (!cancelSuffix) return true
            return false
        }
        if (suffixHasConsonant) {
            // >=2 phụ âm thừa khác nhau: month/mysql/wordp.
            if (suffix.length >= 2 && !suffix.all { it == suffix[0] }) {
                return true
            }
            // Đã đóng âm tiết bằng phụ âm cuối mà thừa phụ âm khác.
            if (st.coda.isNotEmpty() &&
                !(suffix.length == 1 && st.tone == 0 && suffix[0] in TONE_KEYS) &&
                !suffix.all { it == st.coda[st.coda.length - 1] }
            ) {
                return true
            }
            // fish/cash/push: s là dấu sắc, h thừa không phải
            // coda Việt. Tổng quát (v4.5, user báo push/task/
            // disk/url/org/work/word): một phụ âm thừa duy nhất
            // không thể là phụ âm cuối Việt (k/l/g/b/d/v/f/h...)
            // sau cụm nguyên âm thì token không phải âm tiết
            // Việt — phím dấu trước nó là phụ âm của cụm Anh
            // (sk/rl/rg/sh/rk/rd), giữ nguyên văn, không ăn dấu
            // thành ták/dík/ủl/ỏg. Coda Việt thật c/m/n/p/t và
            // lặp coda vẫn như cũ; âm tiết Việt sạch (lux/test)
            // không suffix lạ nên không đổi.
            if (suffix.length == 1 && suffix !in VALID_CODAS) {
                return true
            }
        }
        if (suffixHasVowel && st.coda.isNotEmpty() && st.tone != 0) {
            // info/cansa: phím dấu đứng ngay trước nguyên âm thừa
            // sau phụ âm cuối là phụ âm của âm tiết sau.
            val beforeSuffix = text.length - suffix.length - 1
            if (beforeSuffix >= 0 && text[beforeSuffix] in TONE_KEYS) {
                return true
            }
        }
        return false
    }

    private val MODIFIED_OPEN_CLUSTERS = setOf(
        "aa", "ee", "oo", "aw", "ow", "uw", "uee", "uoo",
    )

    /**
     * Token giữ nguyên văn theo CẤU TRÚC (không từ điển Anh):
     * replay đã vào chế độ chữ thường (class/blog/case/cafe/
     * banana) hoặc token không thể là một âm tiết Việt
     * (access/server/coffee). Chuỗi Telex hợp lệ không bao giờ
     * literal: test/has/down/beef đều ra tiếng Việt.
     */
    private fun isLiteralToken(text: String, st: State): Boolean =
        st.literal != null || isImpossibleVietnamese(text, st)

    /**
     * Buffer thô có phải token cấu trúc lạ giữ nguyên văn không
     * (Service dùng khi backspace: xóa lùi từ token như
     * congratulations/different/server thì tiền tố còn lại giữ
     * literal, không nhấp nháy dấu congr->cỏng, dif->dì).
     * Âm tiết Việt (can/tam/xinh/test/has/down) trả false nên
     * backspace + gõ tiếp dấu vẫn bình thường.
     */
    fun isLiteralToken(raw: String): Boolean {
        if (raw.isEmpty()) return false
        return isLiteralToken(raw.lowercase(), replay(raw))
    }

    /**
     * Buffer thô có phải đúng một âm tiết Việt sạch không
     * (không đuôi thừa, không hủy dấu/mũ/đ, không literal):
     * nhaws/ceuse/ngueyens/luuwj/hoawjc sạch; coffe (đuôi
     * fe), serve, acces, aaa (hủy mũ) không sạch. Dùng để
     * phân biệt buffer đã về đúng một âm tiết Việt (xóa ký tự
     * gõ nhầm ceuseq -> ceuse, nhawse -> nhaws) với token cấu
     * trúc lạ/đuôi thừa; khóa literal backspace vẫn giữ để
     * xóa tiếp/gõ lại phần còn lại và xóa lui token lạ nguyên
     * văn, chỉ mở khi gõ lại hoặc chốt (v4.2).
     */
    fun isCleanSyllable(raw: String): Boolean {
        if (raw.isEmpty()) return false
        val st = replay(raw)
        return st.literal == null && st.suffix.isEmpty() &&
            st.vowel.isNotEmpty() && !st.clusterCancelled &&
            !st.onsetCancelled &&
            !isImpossibleVietnamese(raw.lowercase(), st)
    }

    /**
     * Gõ lại một phím chữ sau khi backspace đã khóa buffer ở chế
     * độ literal (Service literalTail đặt lúc xóa lùi từ token
     * cấu trúc lạ) thì có mở lại Telex không. Lỗi user 08:45
     * 19/12/2026 (video Telegram): nhắc xóa c, gõ nhầm e thành
     * nhawse nguyên văn, xóa e thì buffer còn nhaws nhưng cờ
     * literal vẫn khóa nên gõ lại c ra nhawsc nguyên văn, xóa
     * vài ký tự gõ lại vẫn vướng, phải xóa hết từ mới gõ được.
     * Mở lại Telex khi buffer còn lại đã là âm tiết/prefix Việt
     * (nhaws, nha, dif, congr) hoặc phím gõ lại làm buffer
     * thành âm tiết Việt — đúng như gõ chuỗi đó từ đầu,
     * không autocorrect. Chỉ giữ
     * khóa literal khi buffer vẫn là token cấu trúc lạ và phím
     * mới vẫn nguyên văn (server + e, coffee + e, case + e,
     * access + i) để xóa/gõ tiếp token Anh/lạ không nhấp nháy
     * dấu. 'z' xét theo buffer sau gỡ dấu như appendTelexKey.
     * Chỉ áp cho khóa literal đặt bởi backspace trên toàn bộ
     * buffer; đuôi literal của token dài tràn trần/số (buffer
     * chỉ là mảnh đuôi, phần đầu đã chốt) không qua đây.
     */
    fun shouldResumeTelexAfterBackspace(raw: String, key: Char): Boolean {
        if (raw.isEmpty()) return true
        if (!isLiteralToken(raw)) return true
        val candidate = if (key == 'z' || key == 'Z') {
            removeTone(raw) ?: (raw + key)
        } else {
            raw + key
        }
        return compose(candidate) != candidate
    }

    private fun toneIndex(key: Char): Int = when (key) {
        's' -> TONE_SAC
        'f' -> TONE_HUYEN
        'r' -> TONE_HOI
        'x' -> TONE_NGA
        'j' -> TONE_NANG
        else -> 0
    }

    private fun isVowel(c: Char): Boolean = c in "aeiouy"

    /** Trạng thái âm tiết khi replay buffer thô từng phím. */
    private class State {
        var onset: String = ""          // phụ âm đầu thô ("dd" = đ)
        var onsetCancelled: Boolean = false
        var vowel: String = ""          // cụm nguyên âm thô (gồm w)
        var clusterCancelled: Boolean = false
        var coda: String = ""           // phụ âm cuối
        var tone: Int = 0               // dấu thanh đang có hiệu lực
        var toneKey: Char = '\u0000'    // phím dấu đã đặt dấu hiện tại
        var toneCancelledBy: Char = '\u0000' // phím vừa hủy dấu (ternor)
        // v5.0: đúp phím dấu KỀ NHAU là phím chức năng hủy dấu
        // được nhớ trong phiên gõ từ (State replay của buffer
        // hiện tại + session ở Service), không phải chữ chờ
        // hồi sinh theo hình dạng đuôi mơ hồ: affu=afu,
        // affuc=afuc, offi=ofi, offic=ofic; chỉ khi đuôi
        // chứng minh chữ đôi thật mới hiện đôi một lần.
        var toneCancelFunction: Boolean = false
        val toneIndices = mutableListOf<Int>() // vị trí phím đặt/thay dấu
        var suffix: String = ""         // chữ thừa hiện nguyên văn ở đuôi
        var literal: String? = null     // chế độ chữ thường (không bỏ dấu)
    }

    /** Cụm nguyên âm hiệu dụng: "gi"/"qu" lấy i/u làm phụ âm đầu. */
    private fun effectiveCluster(st: State): String {
        val v = st.vowel
        if (st.onset == "g" && v.startsWith("i") && v.length >= 2) return v.drop(1)
        if (st.onset == "q" && v.startsWith("u") && v.length >= 2) return v.drop(1)
        return v
    }

    private fun effectiveOnset(st: State): String {
        if (st.onset == "dd") return if (st.onsetCancelled) "dd" else "đ"
        if (st.onset == "g" && st.vowel.startsWith("i") && st.vowel.length >= 2) return "gi"
        if (st.onset == "q" && st.vowel.startsWith("u") && st.vowel.length >= 2) return "qu"
        return st.onset
    }

    /**
     * Rule tổng quát v4.3 (user: chõ + o phải thành chỗ, không
     * thành choxo; nhiều trường hợp tương tự): phím biến đổi
     * đến muộn/xen kẽ — gấp đôi mũ a/e/o sau dấu thanh, sau
     * đuôi lướt, sau phụ âm cuối, trước/sau dấu — vẫn ghép
     * vào cụm nguyên âm nếu cụm kết quả là cụm Việt hợp lệ.
     * Chèn phím gấp đôi cạnh nguyên âm gốc trong cụm hiệu
     * dụng: a->aa, ai->aai, au->aau, ay->aay, eo->eeo,
     * eu->eeu, ie->iee, ieu->ieeu, ye->yee, yeu->yeeu,
     * uye->uyee, ue->uee, o->oo, oi->ooi, uo->uoo,
     * uoi->uooi, uay->uaay. Cụm không thành cụm Việt
     * (ao+a, oa+a, ia+a, ua+a) trả null, chữ giữ ở đuôi/
     * literal cấu trúc như cũ, không autocorrect.
     */
    private fun lateDoublingCluster(eff: String, ch: Char): String? {
        if (ch !in "aeo" || ch !in eff) return null
        for (i in eff.indices) {
            if (eff[i] != ch) continue
            for (pos in listOf(i, i + 1)) {
                val cand = eff.substring(0, pos) + ch +
                    eff.substring(pos)
                if (cand in VOWEL_CLUSTERS) return cand
            }
        }
        return null
    }

    /**
     * Cụm đệm "eu" của êu khi phím gấp đôi e đến muộn sau
     * dấu/phụ âm cuối (ceuse/ceufe/ceune/ceusne = cếu/cều/
     * cêun/cếu n): chỉ nhận eu làm cụm khi chưa có dấu trước
     * u và phím e gấp đôi thật sự đến sau dấu/phụ âm cuối
     * xen kẽ. Resume/refuse/versus đã có dấu trước u nên
     * eu vẫn là chữ thừa, token giữ literal cấu trúc như cũ.
     */
    private fun euDoublingAhead(text: String, idx: Int, tone: Int): Boolean {
        if (tone != 0) return false
        var i = idx + 1
        var pendingCoda = ""
        while (i < text.length) {
            val ch = text[i]
            when {
                ch == 'e' -> return true
                ch in TONE_KEYS || ch == 'd' -> i++
                pendingCoda.isEmpty() &&
                    ch.toString() in VALID_CODAS -> {
                    pendingCoda = ch.toString()
                    i++
                }
                (pendingCoda == "n" && ch in "gh") ||
                    (pendingCoda == "c" && ch == 'h') -> {
                    pendingCoda += ch
                    i++
                }
                else -> return false
            }
        }
        return false
    }

    /**
     * Cụm Việt hợp lệ hoán vị từ đúng các chữ đã gõ, cùng chữ
     * đầu, khác thứ tự hiện tại (uey -> uye của uyê khi dấu/
     * đuôi lướt đua phím: chuesyen/nguefy = chuyến/nguyề).
     * Đuôi kéo dài thuần không hoán vị thành cụm khác nên
     * không bị hấp thụ nhầm.
     */
    private fun permutedCluster(letters: String): String? {
        if (letters.length > 5) return null
        val sorted = letters.toList().sorted()
        return VOWEL_CLUSTERS.firstOrNull {
            it.length == letters.length && it[0] == letters[0] &&
                it != letters && it.toList().sorted() == sorted
        }
    }

    /**
     * Hấp thụ đuôi nguyên âm đang chờ phím biến đổi vào cụm:
     * nguyên âm thứ hai của ưu/ơu/ươu đến trước móc w
     * (luuw/luujw = lựu, louw = lơu, cuouw = cươu) và đuôi
     * lướt y của uyê đến trước gấp đôi e/dấu/phụ âm cuối
     * (ngueye/ngueys/ngueyn = nguyê/nguyế/nguyên) đều là
     * cùng một âm tiết, chỉ thứ tự phím đua nhau khi gõ
     * nhanh. Chỉ hấp thụ khi toàn bộ chữ (cụm + đuôi + phím
     * biến đổi mới) hoán vị thành đúng một cụm Việt hợp lệ
     * cùng chữ đầu; đuôi kéo dài thuần (casaa/cheese/chusii)
     * không thành cụm nên không bị hấp thụ, dấu thay/hủy sau
     * đuôi kéo dài giữ nguyên đường cũ.
     */
    private fun absorbSuffixCluster(
        st: State,
        ch: Char,
        wAhead: Boolean = false,
    ): Boolean {
        if (st.suffix.isEmpty() || st.clusterCancelled ||
            st.onsetCancelled || st.coda.isNotEmpty()
        ) {
            return false
        }
        if (!st.suffix.all { isVowel(it) }) return false
        val eff = effectiveCluster(st)
        if (eff.isEmpty()) return false
        if (isVowel(ch) && ch !in eff) return false
        val letters = when {
            isVowel(ch) || ch == 'w' -> eff + st.suffix + ch
            ch in TONE_KEYS || ch.toString() in VALID_CODAS ||
                (ch == 'd' && st.onset in setOf("d", "dd")) ->
                eff + st.suffix
            else -> return false
        }
        if (letters.length > 5) return false
        if (ch in TONE_KEYS &&
            (st.tone != 0 || st.suffix.all { it in eff })
        ) {
            return false
        }
        val sorted = letters.toList().sorted()
        // Đệm qu/gi: cụm hiệu dụng mất chữ đệm nên letters có
        // thể khác chữ đầu ứng viên (queye: eff e + đuôi ye,
        // ứng viên yee -> vowel uyee = quyê; gieye -> giyê).
        val dem = st.vowel.dropLast(eff.length)
        val cand = VOWEL_CLUSTERS.firstOrNull {
            it.length == letters.length &&
                (it[0] == letters[0] || dem.isNotEmpty()) &&
                it != letters && it.toList().sorted() == sorted
        }
        if (cand == null) {
            // Dấu đến trước móc w của ơu/ưu/ươu (bousw = bớu):
            // giữ đuôi nguyên âm chờ w, chỉ đặt dấu, w đến sau
            // sẽ hấp thụ vào cụm. Không có w phía sau (bous)
            // thì giữ nguyên đường cũ.
            if ((ch in TONE_KEYS || ch == 'd') && wAhead) {
                val withW = letters + 'w'
                val sortedW = withW.toList().sorted()
                return VOWEL_CLUSTERS.any {
                    it.length == withW.length && it[0] == withW[0] &&
                        it != withW && it.toList().sorted() == sortedW
                }
            }
            return false
        }
        st.vowel = dem + cand
        st.suffix = ""
        return true
    }


    /**
     * Phần phím còn lại sau một phím gấp đôi mũ đặt muộn (sau
     * phụ âm cuối/đuôi lướt) có khép đúng âm tiết này không:
     * hết token, kéo dài nguyên âm, hoặc chỉ gồm phím dấu
     * (đặt/thay/đúp hủy), phím d của đ muộn, phụ âm cuối
     * (khi chưa có) và mở rộng phụ âm cuối n->ng, c/n->ch/nh
     * theo mọi thứ tự xen kẽ (danagsd/danadgs = đấng). Còn
     * chữ của âm tiết/từ khác (manage: mũ a sau n rồi còn
     * "ge") thì phím gấp đôi không phải mũ của âm tiết này
     * — giữ literal cấu trúc, không autocorrect nuốt chữ lạ.
     */
    private fun modifierRestCompletesSyllable(
        text: String,
        idx: Int,
        coda: String,
        allowCoda: Boolean,
    ): Boolean {
        val rest = text.substring(idx + 1)
        if (rest.isEmpty()) return true
        if (rest.all { it == text[idx] }) return true
        var pendingCoda = coda
        for (ch in rest) {
            when {
                ch in TONE_KEYS || ch == 'd' -> Unit
                allowCoda && pendingCoda.isEmpty() &&
                    ch.toString() in VALID_CODAS ->
                    pendingCoda = ch.toString()
                (pendingCoda == "n" && ch in "gh") ||
                    (pendingCoda == "c" && ch == 'h') ->
                    pendingCoda += ch
                else -> return false
            }
        }
        return true
    }

    /** Chỉ đúp KỀ NHAU (phím trước cũng là phím dấu đang đặt
     *  dấu) mới khóa trạng thái hủy dấu: hủy không kề
     *  (ternor/forward/server/discussion) giữ guard cấu trúc
     *  cũ, không lật token Anh cấu trúc lạ thành chữ đơn. */
    private fun markToneCancel(st: State, text: String, idx: Int, ch: Char) {
        if (idx > 0 && text[idx - 1] == ch) {
            st.toneCancelFunction = true
        }
    }

    private fun replay(raw: String): State {
        val text = raw.lowercase()
        val st = State()
        for (idx in text.indices) {
            val ch = text[idx]
            val literal = st.literal
            if (literal != null) {
                st.literal = literal + ch
                continue
            }
            // z trong buffer thô (Service thường chặn z trước): đang có
            // dấu và chưa có chữ thừa thì khôi phục nguyên văn (casz).
            if (ch == 'z' && st.tone != 0 && st.suffix.isEmpty()) {
                st.literal = text.substring(0, idx + 1)
                continue
            }
            // Token đã nhả nguyên văn (không thể là âm tiết
            // Việt: cụm mở + phụ âm cuối music/choosing/warm,
            // đuôi trộn extra/aaron) mà gõ tiếp phím dấu trùng
            // phím đã ăn dấu thì phím đó là chữ literal nối
            // thẳng, không hủy dấu làm mất chữ (tester v4.8:
            // musics thành muics, choosings thành chôings,
            // warmr thành ưamr, extrar thành etar vì đường
            // hủy dấu thắng guard cấu trúc). Âm tiết Việt hợp
            // lệ chưa impossible vẫn hủy dấu như cũ
            // (hass = has, pass = pas, pussh = push,
            // ajjax = ajax, ternor = tenor).
            if (ch in TONE_KEYS && st.tone != 0 &&
                ch == st.toneKey && st.vowel.isNotEmpty() &&
                !st.clusterCancelled && !st.onsetCancelled &&
                isImpossibleVietnamese(text.substring(0, idx), st)
            ) {
                st.literal = text.substring(0, idx + 1)
                continue
            }
            // v4.3: đuôi nguyên âm chờ phím biến đổi (luuw,
            // ngueye/ngueys/ngueyn) hấp thụ vào cụm trước khi
            // xử lý phím mới, để thay/hủy dấu, z, backspace
            // sau đó vẫn đi đường thường của âm tiết đã ghép.
            if (st.suffix.isNotEmpty() &&
                absorbSuffixCluster(
                    st, ch, text.substring(idx + 1).contains('w'),
                )
            ) {
                when {
                    ch in TONE_KEYS -> {
                        st.tone = toneIndex(ch)
                        st.toneKey = ch
                        st.toneIndices.add(idx)
                    }
                    isVowel(ch) || ch == 'w' -> Unit
                    ch == 'd' -> {
                        if (st.onset == "d") {
                            st.onset = "dd"
                        } else {
                            st.onsetCancelled = true
                        }
                    }
                    else -> st.coda = ch.toString()
                }
                continue
            }
            // Phím dấu thanh: chỉ là dấu khi âm tiết đã có nguyên âm.
            if (ch in TONE_KEYS && st.vowel.isNotEmpty() &&
                !st.clusterCancelled && !st.onsetCancelled
            ) {
                if (st.suffix.isNotEmpty()) {
                    // Đuôi kéo dài thuần (mèooo gõ meooof, cườiii gõ
                    // cuowiiif, đẹppp gõ depppj): phím dấu đến SAU các
                    // chữ lặp vẫn là dấu của âm tiết, không phải chữ
                    // thường ở đuôi. Gõ nhanh/rollover khiến thứ tự
                    // phím dấu và chữ kéo dài đua nhau (f trước/sau oo
                    // đều phải ra mèooo) — bản cũ chỉ đúng một thứ tự
                    // nên user thấy "lúc được lúc không" (v2.7).
                    val effCluster = effectiveCluster(st)
                    val elongationSuffix =
                        (st.coda.isEmpty() &&
                            st.suffix.all { isVowel(it) && it in effCluster }) ||
                            (st.coda.isNotEmpty() &&
                                st.suffix.all { it == st.coda[st.coda.length - 1] })
                    when {
                        elongationSuffix && st.tone != 0 && ch == st.toneKey -> {
                            // Bấm đúp phím dấu sau đuôi kéo dài: hủy dấu,
                            // hiện chữ gốc ở đuôi như thường.
                            st.tone = 0
                            st.toneCancelledBy = ch
                            markToneCancel(st, text, idx, ch)
                            st.toneKey = '\u0000'
                            st.toneIndices.clear()
                            st.suffix += ch
                        }
                        elongationSuffix -> {
                            st.tone = toneIndex(ch)
                            st.toneKey = ch
                            st.toneIndices.add(idx)
                        }
                        // ternor: phím dấu trùng dấu hiện tại hủy dấu,
                        // hiện chữ gốc ở đuôi.
                        st.tone != 0 && ch == st.toneKey -> {
                            st.tone = 0
                            st.toneCancelledBy = ch
                            markToneCancel(st, text, idx, ch)
                            st.toneKey = '\u0000'
                            st.toneIndices.clear()
                            st.suffix += ch
                        }
                        // tenorr: phím dấu lặp sau đuôi có nguyên âm thì
                        // nuốt, không nhân đôi chữ.
                        st.suffix.last() == ch && st.suffix.any { isVowel(it) } -> Unit
                        else -> st.suffix += ch
                    }
                    continue
                }
                // Phím dấu đứng trước nguyên âm không ghép được
                // thành cụm Việt thì nó là chữ thường của âm
                // tiết sau (case/cafe/cesi giữ nguyên). Ghép
                // được — nguyên âm đôi/ba, đuôi lướt, hoặc phím
                // gấp đôi mũ đến sau dấu (v4.3: choxo = chỗ,
                // casa = cấ, ceuse = cếu, casai = cấi) — thì
                // dấu giữ nguyên, đặt lại đúng vị trí.
                val next = if (idx + 1 < text.length) text[idx + 1] else '\u0000'
                if (next != '\u0000' && isVowel(next) && st.coda.isEmpty()) {
                    val cand = st.vowel + next
                    val eff = when {
                        st.onset == "g" && cand.startsWith("i") && cand.length >= 2 -> cand.drop(1)
                        st.onset == "q" && cand.startsWith("u") && cand.length >= 2 -> cand.drop(1)
                        else -> cand
                    }
                    // Kéo dài sau dấu (lỗi user v2.7: mèo + oo ra
                    // meofooo): cụm nguyên âm đã đủ đôi/ba (eo/oa/
                    // uoi/oai...) thì nguyên âm thêm sau phím dấu
                    // là chữ kéo dài ở đuôi, phím dấu vẫn là dấu.
                    // Cụm đơn mà nguyên âm lặp >=2 lần sau phím
                    // dấu (casaa=cáaa, chusuu=chúuu) cũng là kéo
                    // dài; lặp đúng 1 lần là phím gấp đôi mũ
                    // (v4.3, user báo chõ + o thành choxo thay
                    // vì chỗ): rule tổng quát âm tiết Việt —
                    // dấu đặt sớm rồi gõ thêm nguyên âm gấp đôi
                    // mũ/đuôi lướt vẫn ghép vào cùng âm tiết ở
                    // mọi vị trí, kể cả âm tiết mở không phụ âm
                    // cuối (choxo/casa/tese/coso, gafan/casan
                    // đóng âm tiết, cafau/casai/ceuse đuôi lướt,
                    // đệm gi/qu giafa/quoso). Chỉ nguyên âm sau
                    // dấu không ghép được cụm Việt (case/cafe/
                    // cesi/cosu) mới là chữ của âm tiết sau.
                    val effClusterNow = effectiveCluster(st)
                    val elongation = (effClusterNow.length >= 2 && next in effClusterNow) ||
                        (idx + 2 < text.length && text[idx + 2] == next &&
                            next in effClusterNow)
                    val lateDoubling =
                        lateDoublingCluster(effClusterNow, next) != null ||
                            permutedCluster(effClusterNow + next) != null ||
                            (text.substring(idx + 2).contains('w') &&
                                permutedCluster(
                                    effClusterNow + next + 'w',
                                ) != null)
                    // v4.9: phím hủy dấu (đúp phím dấu) + đuôi
                    // nguyên âm + ck/tch/dge phía trước là
                    // đường thoát chủ ý (affeck=afeck,
                    // essack=esack, uffuck=ufuck) kể cả khi
                    // nguyên âm đuôi không ghép cụm Việt với
                    // cụm hiện tại (ae/ea/uu...), không phải
                    // chữ của âm tiết sau như case/cafe: đuôi
                    // đó không thể là chính tả Anh của chữ đôi
                    // thật, xem isToneCancelLiteralTail.
                    val cancelDigraphTail = st.tone != 0 &&
                        ch == st.toneKey &&
                        idx + 3 < text.length &&
                        (text.substring(idx + 2).startsWith("ck") ||
                            text.substring(idx + 2).startsWith("tch") ||
                            text.substring(idx + 2).startsWith("dge"))
                    // v5.0: phím lặp đúng phím dấu đang có hiệu
                    // lực là phím HỦY dấu (phím chức năng), không
                    // bao giờ literal hóa cả token chỉ vì nguyên
                    // âm sau nó không ghép cụm Việt (missi/
                    // asset/suffu/efface/essay trước đây literal
                    // missi/asse/suffu...). Hủy dấu là trạng
                    // thái nhớ trong phiên (toneCancelFunction):
                    // mơ hồ hiện chữ đơn (affu=afu, offi=ofi),
                    // đuôi chứng minh chữ đôi mới hiện đôi
                    // (office); case/cafe/cesi phím dấu không
                    // lặp nên vẫn literal như cũ.
                    val cancelRepeat = st.tone != 0 &&
                        ch == st.toneKey
                    if (!elongation && !lateDoubling &&
                        !cancelDigraphTail && !cancelRepeat &&
                        eff !in VOWEL_CLUSTERS &&
                        eff !in CLUSTER_PREFIXES
                    ) {
                        st.literal = text.substring(0, idx + 1)
                        continue
                    }
                }
                if (st.tone != 0 && ch == st.toneKey) {
                    // Bấm đúp cùng phím dấu: hủy dấu, hiện chữ gốc.
                    st.tone = 0
                    st.toneCancelledBy = ch
                    markToneCancel(st, text, idx, ch)
                    st.toneKey = '\u0000'
                    st.toneIndices.clear()
                    st.suffix += ch
                } else {
                    // Đặt dấu mới hoặc thay dấu cũ.
                    st.tone = toneIndex(ch)
                    st.toneKey = ch
                    st.toneIndices.add(idx)
                }
                continue
            }
            // v3.8: phím d thứ hai của đ thả tự do xen/sau nguyên âm,
            // dấu thanh, đuôi lướt, phụ âm cuối (dodori = đổi: d-o-d
            // là đ, o thứ hai là ô, r hỏi trước i; duowcdj = được:
            // d sau phụ âm cuối c; dorid = đổi: d sau đuôi lướt).
            // Bản cũ d ở đây không phải phụ âm cuối hợp lệ nên rơi
            // vào suffix, kéo cả đuôi thành literal nguyên văn.
            // Phím d thứ ba ở cùng các vị trí đó hủy đ như ddd
            // (dodod = ddô) — đường thoát literal vẫn còn. Chỉ khi
            // chưa có chữ thừa thật (đuôi kéo dài nguyên âm/phụ âm
            // cuối lặp vẫn được: doiid = đoii); cụm đã hủy mũ/móc
            // hoặc đ đã hủy thì d là chữ thường ở đuôi như cũ.
            if (ch == 'd' && st.vowel.isNotEmpty() &&
                !st.clusterCancelled && !st.onsetCancelled &&
                (st.onset == "d" || st.onset == "dd")
            ) {
                val effCluster = effectiveCluster(st)
                val elongationSuffix = st.suffix.isEmpty() ||
                    (st.coda.isEmpty() &&
                        st.suffix.all { isVowel(it) && it in effCluster }) ||
                    (st.coda.isNotEmpty() &&
                        st.suffix.all { it == st.coda[st.coda.length - 1] })
                if (elongationSuffix) {
                    if (st.onset == "d") {
                        st.onset = "dd"
                    } else {
                        st.onsetCancelled = true
                    }
                    continue
                }
            }
            if (st.suffix.isNotEmpty() || st.clusterCancelled || st.onsetCancelled) {
                st.suffix += ch
                continue
            }
            if (isVowel(ch) || ch == 'w') {
                if (st.vowel.isEmpty() && st.coda.isEmpty()) {
                    st.vowel = ch.toString()
                    continue
                }
                if (st.coda.isNotEmpty()) {
                    // Phím gấp đôi mũ a/e/o sau phụ âm cuối vẫn
                    // ghép mũ theo rule tổng quát v4.3: cụm đơn
                    // (cana = cân, casna/cansa = cấn, đệm gi/qu
                    // gian + a = giân) lẫn cụm đôi/ba (tiene/
                    // tieneg/tiengse = tiên/tiếng, muono/muonos
                    // = muôn/muốn, nguyene/nguyenes = nguyên/
                    // nguyến). Phần phím còn lại phải khép đúng
                    // âm tiết (manage/casual giữ literal), cụm
                    // đã có mũ thì chữ lặp là kéo dài (caana).
                    val effCoda = effectiveCluster(st)
                    val lateCluster = lateDoublingCluster(effCoda, ch)
                    if (lateCluster != null &&
                        modifierRestCompletesSyllable(
                            text, idx, st.coda, allowCoda = false,
                        )
                    ) {
                        val dem = st.vowel.dropLast(effCoda.length)
                        st.vowel = dem + lateCluster
                        continue
                    }
                    // w biến đổi sau phụ âm cuối vẫn ghép: vuonw→vươn,
                    // canw→căn. w thừa trong cụm ươ/ưa thì bỏ qua.
                    if (ch == 'w' && 'w' in st.vowel && effectiveCluster(st).length >= 3) {
                        continue
                    }
                    if (ch == 'w') {
                        val cand = st.vowel + 'w'
                        val eff = when {
                            st.onset == "g" && cand.startsWith("i") && cand.length >= 2 -> cand.drop(1)
                            st.onset == "q" && cand.startsWith("u") && cand.length >= 2 -> cand.drop(1)
                            else -> cand
                        }
                        if (eff in VOWEL_CLUSTERS) {
                            st.vowel = cand
                            continue
                        }
                    }
                    st.suffix += ch
                    continue
                }
                // w thừa trong cụm ươ/ưa/ươi (vuwownf) bỏ qua, không rác.
                if (ch == 'w' && 'w' in st.vowel && effectiveCluster(st).length >= 3) {
                    continue
                }
                // Bấm đúp phím mũ/móc thì hủy: aaa→aa, aww→aw, ww→w.
                // Chỉ hủy khi lặp đúng phím biến đổi (ký tự thứ hai của
                // cặp: aa+a, ee+e, oo+o, aw/ow/uw+w). Phím nguyên âm
                // thật theo sau không phải hủy: uw+u là cụm ưu
                // (lưu/hữu/cứu), không được nuốt thành uw (vòng sửa 2).
                // Chữ gấp đôi đến muộn sau phím dấu + đuôi lướt
                // (caafau/teefeu/toofoi, đua phím của caauf/ceeuf/
                // cooif): chữ lặp thứ ba là phím gấp đôi đua với
                // dấu/đuôi lướt, không phải bấm hủy mũ — nuốt nó
                // để đuôi lướt ghép cụm âu/ây/êu/ôi, dấu giữ nguyên.
                // Không có dấu hoặc không có đuôi lướt thì aaa vẫn
                // hủy mũ như cũ.
                val effNow = effectiveCluster(st)
                if (st.tone != 0 && effNow in setOf("aa", "ee", "oo") &&
                    ch == effNow[1] && idx + 1 < text.length &&
                    (effNow + text[idx + 1]) in
                    setOf("aai", "aau", "aay", "eeo", "eeu", "ooi")
                ) {
                    continue
                }
                if (st.tone != 0 &&
                    ((st.vowel == "w" && ch == 'w') ||
                        (st.vowel.length == 2 &&
                            st.vowel in CANCEL_PAIRS &&
                            ch == st.vowel[1]))
                ) {
                    // Đã có dấu mà lặp phím biến đổi (cheese=chếe,
                    // caasa=cấa, cawsw=cắw): chữ lặp là kéo dài ở
                    // đuôi như casaa=cáaa, không hủy mũ làm mất
                    // dấu + chữ (bản cũ cheese thành chee nhờ từ
                    // điển Anh cứu; bỏ từ điển thì không được mất
                    // chữ). Chưa có dấu thì hủy mũ như cũ là đường
                    // thoát literal (beeef=beef, dowwn=down).
                    st.suffix += ch
                    continue
                }
                if (st.vowel == "w" && ch == 'w') {
                    st.clusterCancelled = true
                    continue
                }
                if (st.vowel.length == 2 && st.vowel in CANCEL_PAIRS &&
                    ch == st.vowel[1]
                ) {
                    st.clusterCancelled = true
                    continue
                }
                // Phím gấp đôi mũ đặt sau đuôi lướt vẫn ghép mũ
                // theo rule tổng quát v4.3 (caia = câi, caua =
                // câu, caya = cây, coio = côi, ceue = cêu,
                // ceoe = cêo, casia = cấi, tieue = tiêu,
                // yeue = yêu, cuaya = cuây, quoio = quôi):
                // dời phím gấp đôi về cạnh nguyên âm gốc nếu
                // cụm kết quả là cụm Việt hợp lệ. Cụm gấp đôi
                // không thành cụm Việt (oa/oe/ia/ua/uy/iu/ui)
                // thì chữ lặp vẫn là chữ thừa như cũ.
                val effGlide = effectiveCluster(st)
                val lateGlide = if (effGlide.length >= 2) {
                    lateDoublingCluster(effGlide, ch)
                } else {
                    null
                }
                if (lateGlide != null &&
                    modifierRestCompletesSyllable(
                        text, idx, st.coda, allowCoda = true,
                    )
                ) {
                    val dem = st.vowel.dropLast(effGlide.length)
                    st.vowel = dem + lateGlide
                    continue
                }
                // w đáp sớm ngay sau đệm gi/qu, trước nguyên âm
                // nhân (giwof = giờ, giwux = giữ, quwanj = quặn,
                // quwots = quớt): w gắn vào nguyên âm nhân sau
                // (o->ơ, u->ư, a->ă), không gắn vào i/u đệm
                // thành giư/quư rồi nhân thành đuôi ươ/ưa.
                // Dời w về sau nhân: iw+o -> iow, uw+a -> uaw;
                // đuôi lướt/phụ âm cuối/dấu sau đó đi đường
                // thường (giwon = giơn, giwfo = giờ).
                if (((st.onset == "g" && st.vowel == "iw") ||
                        (st.onset == "q" && st.vowel == "uw")) &&
                    ch in "aou"
                ) {
                    st.vowel = st.vowel[0].toString() + ch + 'w'
                    continue
                }
                val cand = st.vowel + ch
                val eff = when {
                    st.onset == "g" && cand.startsWith("i") && cand.length >= 2 -> cand.drop(1)
                    st.onset == "q" && cand.startsWith("u") && cand.length >= 2 -> cand.drop(1)
                    else -> cand
                }
                if (st.tone != 0 && eff in setOf("aa", "ee", "oo") &&
                    cand.length == eff.length &&
                    idx + 1 < text.length && text[idx + 1] == ch
                ) {
                    // Đã có dấu mà nguyên âm lặp >=2 lần
                    // (casaa=cáaa, tosoo=tóoo, choxoo=chõoo):
                    // kéo dài ở đuôi, không đổi chất nguyên âm.
                    // Lặp đúng 1 lần là phím gấp đôi mũ đến sau
                    // dấu (v4.3: choxo=chỗ, casa=cấ, gafan=gần,
                    // cafau=cầu, casai=cấi) nên ghép mũ ở nhánh
                    // cụm hợp lệ ngay dưới, dấu giữ nguyên.
                    st.suffix += ch
                } else if (eff == "eu" &&
                    !(idx + 1 < text.length && text[idx + 1] == 'e') &&
                    !euDoublingAhead(text, idx, st.tone)
                ) {
                    // "eu" chỉ là bước đệm của êu khi phím gấp đôi
                    // e đến sau đuôi lướt/dấu/phụ âm cuối (ceue,
                    // ceuse, ceune); eu đứng một mình là chữ thừa
                    // như cũ (resume, refuse, versus literal).
                    st.suffix += ch
                } else if (eff in VOWEL_CLUSTERS || eff in CLUSTER_PREFIXES) {
                    st.vowel = cand
                } else {
                    // Nguyên âm thừa: hiện nguyên văn, dấu giữ nguyên.
                    st.suffix += ch
                }
                continue
            }
            // Phụ âm.
            if (st.vowel.isEmpty()) {
                when {
                    // j chỉ là phụ âm đầu trước cụm mũ/móc
                    // (jooj=jộ); java/jira/jason literal như cũ.
                    ch == 'j' && st.onset.isEmpty() &&
                        idx + 2 < text.length &&
                        (text.substring(idx + 1, idx + 3) in
                            MODIFIED_OPEN_CLUSTERS ||
                            (idx + 3 < text.length &&
                                text.substring(idx + 1, idx + 4) in
                                MODIFIED_OPEN_CLUSTERS)) ->
                        st.onset += ch
                    st.onset == "dd" && ch == 'd' -> st.onsetCancelled = true
                    (st.onset + ch) in ONSET_PREFIXES -> st.onset += ch
                    // Phụ âm đầu không phải cấu trúc Việt: chữ thường.
                    else -> st.literal = text.substring(0, idx + 1)
                }
                continue
            }
            val candCoda = st.coda + ch
            if (candCoda in VALID_CODAS) {
                st.coda = candCoda
                continue
            }
            // Cụm có mũ/móc gặp phụ âm cuối không thể có trong tiếng
            // Việt và chưa có dấu thanh: khôi phục chữ gốc (book,
            // google). Đã có dấu thanh thì giữ dấu, chữ thừa ở đuôi.
            if (st.coda.isEmpty() && st.tone == 0) {
                val cluster = applyVowelMarks(effectiveCluster(st), allowIe = false)
                if (cluster.any { it in "ăâêôơư" }) {
                    st.literal = text.substring(0, idx + 1)
                    continue
                }
            }
            st.suffix += ch
        }
        // Đuôi lướt đến lệch thứ tự ở cuối buffer (nguey/
        // nguefy/chuesy = nguyê/nguyề/chuyế): hấp thụ vào cụm
        // nếu hoán vị thành cụm Việt hợp lệ. Đuôi kéo dài
        // thuần (casaa/cheese/chusii) không thành cụm khác.
        if (st.literal == null && st.suffix == "y" &&
            st.coda.isEmpty() && !st.clusterCancelled &&
            !st.onsetCancelled
        ) {
            val eff = effectiveCluster(st)
            val cand = if (eff.isNotEmpty()) {
                permutedCluster(eff + st.suffix)
            } else {
                null
            }
            if (cand != null) {
                val dem = st.vowel.dropLast(eff.length)
                st.vowel = dem + cand
                st.suffix = ""
            }
        }
        return st
    }

    /**
     * Vị trí phím dấu đang có hiệu lực (phím đặt dấu gần nhất), -1 nếu
     * không có dấu. Giữ cho tương thích; Service dùng [removeTone] để
     * gỡ sạch dấu kể cả khi đã thay dấu (casf+z→ca).
     */
    fun findToneKeyIndex(raw: String): Int {
        val st = replay(raw)
        // Token cấu trúc lạ hiển thị nguyên văn: không có dấu
        // hiển thị để gỡ (excellent + z phải ra excellentz, không
        // được xóa chữ x).
        if (isLiteralToken(raw.lowercase(), st)) return -1
        return st.toneIndices.lastOrNull() ?: -1
    }

    /**
     * Buffer thô sau khi gỡ toàn bộ dấu thanh bằng phím z: xóa mọi phím
     * đã đặt/thay dấu, giữ nguyên phần còn lại (casf→ca, chusi→chui,
     * vuowfn→vuown). Trả về null khi âm tiết không có dấu (z là chữ z).
     */
    fun removeTone(raw: String): String? {
        val st = replay(raw)
        if (st.tone == 0 || st.toneIndices.isEmpty()) return null
        // Token cấu trúc lạ: z là chữ z, không gỡ chữ nào
        // (excellent->excellentz, wordpress->wordpressz,
        // server->serverz). Âm tiết Việt có dấu thì z luôn gỡ
        // dấu, không tra từ điển Anh nữa (hori+z của horizon gỡ
        // r thành hoi theo quy tắc chỉ tiếng Việt).
        if (isLiteralToken(raw.lowercase(), st)) return null
        val drop = st.toneIndices.toSet()
        return raw.filterIndexed { i, _ -> i !in drop }
    }

    /**
     * Nạp lại chữ đã chốt ngay trước con trỏ vào buffer composing
     * để thêm dấu thoải mái (lỗi user 23:23 18/12/2026: gõ "gi",
     * cách, xóa dấu cách quay lại cuối chữ, gõ f không ăn vì
     * buffer đã chốt ở space nên f thành token mới "gif" nguyên
     * văn). Dựng buffer thô tương đương chữ hiển thị (đ->dd,
     * ă/â/ê/ô/ơ/ư->aw/aa/ee/oo/ow/uw, dấu thanh thành phím
     * s/f/r/x/j ngay sau nguyên âm mang dấu), kiểm compose ra
     * đúng chữ cũ (round-trip) rồi áp phím mới như đang gõ dở.
     * Chữ ASCII thuần là chính buffer thô của nó nên không cần
     * round-trip: tieng/muon/tuoi/yeu engine tự ghép iê/uô/yêu
     * khi gõ liền (compose khác chữ cũ) mà vẫn phải thêm dấu
     * được sau khi chốt (tieng + s = tiếng như gõ liền một
     * buffer); chữ lạ/Anh vẫn bị cổng kết quả ở dưới chặn:
     * mọi phím biến đổi Telex đều được — dấu thanh s/f/r/x/j
     * (kể cả thay dấu/đúp hủy dấu), w móc, gấp đôi a/e/o, d
     * thành đ, z gỡ dấu. Trả buffer thô sau khi áp phím, hoặc
     * null khi phím không thật sự biến đổi chữ (chữ lạ/Anh
     * hello/fish/banana + phím dấu vẫn nguyên văn nối chữ như
     * cũ, không autocorrect, không nuốt chữ): kết quả bằng nối
     * chữ thường, bằng buffer thô literal (cân + w), ngắn hơn
     * chữ cũ, hoặc chữ cũ không dựng lại được đều null.
     */
    fun readoptBuffer(word: String, key: Char): String? {
        if (word.isEmpty() || word.length > 10) return null
        val keyLower = key.lowercaseChar()
        if (keyLower !in "sfrxj wz aeod".replace(" ", "")) return null
        if (word.any { !it.isLetter() }) return null
        // v5.0: chữ đã chốt chứa chữ đôi phím dấu thật
        // (office/mission/coffee gõ thoát ba phím, hassle)
        // thì không nạp lại: replay cặp đúp sẽ đọc là hủy dấu
        // và xoá một chữ (office + s thành ofices). Trả null
        // để phím nối thẳng literal (offices), không mất chữ.
        val lower = word.lowercase()
        for (i in 1 until lower.length) {
            if (lower[i] == lower[i - 1] && lower[i] in TONE_KEYS) {
                return null
            }
        }
        val rawLower = StringBuilder()
        for (c in lower) {
            when {
                c == 'đ' -> rawLower.append("dd")
                c in 'a'..'z' -> rawLower.append(c)
                else -> {
                    var mapped: String? = null
                    for ((base, tones) in TONE_TABLE) {
                        val tone = tones.indexOf(c)
                        if (tone >= 0) {
                            mapped = when (base) {
                                'ă' -> "aw"
                                'â' -> "aa"
                                'ê' -> "ee"
                                'ô' -> "oo"
                                'ơ' -> "ow"
                                'ư' -> "uw"
                                else -> base.toString()
                            }
                            if (tone > 0) {
                                mapped += "sfrxj"[tone - 1]
                            }
                            break
                        }
                    }
                    rawLower.append(mapped ?: return null)
                }
            }
        }
        val allUpper = word.all { it.isUpperCase() }
        val casedRaw = when {
            allUpper -> rawLower.toString().uppercase()
            word[0].isUpperCase() &&
                word.drop(1).all { it.isLowerCase() } ->
                rawLower.toString()
                    .replaceFirstChar { it.uppercaseChar() }
            word.all { it.isLowerCase() } -> rawLower.toString()
            else -> return null
        }
        val plainAscii = word.all { it in 'a'..'z' || it in 'A'..'Z' }
        if (!plainAscii && compose(casedRaw) != word) return null
        val keyCased = if (allUpper) key.uppercaseChar() else key
        val rawAfter = if (keyLower == 'z') {
            removeTone(casedRaw) ?: return null
        } else {
            casedRaw + keyCased
        }
        val result = compose(rawAfter)
        if (result == word + key ||
            (keyLower != 'z' && result == rawAfter) ||
            result.length < word.length
        ) {
            return null
        }
        return rawAfter
    }

    fun compose(raw: String): String {
        if (raw.isEmpty()) return raw
        collapseToneCancelSites(raw, false, 2)?.let { return it }
        val capitalized = raw[0].isUpperCase()
        val allCaps = raw.all { !it.isLetter() || it.isUpperCase() }
        val text = raw.lowercase()
        val st = replay(raw)
        // Chỉ tiếng Việt: không lớp từ điển Anh nào thắng/lật
        // token. Cụm không thể là một âm tiết Việt (cấu trúc)
        // mới giữ nguyên văn, không mất chữ.
        // v5.0: đang hủy dấu kề nhau chưa chứng minh chữ đôi
        // (affu/affuc/offi/offic/missi) hiện chữ đơn
        // construction thay vì raw chữ đôi; đuôi chứng minh
        // được (office/mission/coffee) hiện raw chữ đôi ở
        // phím khép đuôi, chen một lần; tiền tố tch/dge/ck
        // không chứng minh (vòng 2 tester affatc/affed/
        // arry) nên không hiện đôi rồi bị xoá ở phím khép.
        if (toneCancelProofDouble(st)) {
            return raw
        }
        if (isImpossibleVietnamese(text, st) &&
            !toneCancelPendingSingle(st)
        ) {
            return raw
        }
        val literal = st.literal
        val result = if (literal != null) {
            literal
        } else {
            val cluster = if (st.clusterCancelled) {
                // Cụm đã hủy mũ/móc hiện nguyên văn cặp gốc (aa/aw/w).
                st.vowel
            } else if (st.onset.isEmpty() && st.vowel.startsWith("w") &&
                st.suffix.length >= 2 && isToneCancelLiteralTail(st)
            ) {
                // Cụm móc w đầu token + hủy dấu + chữ tiếp là
                // token Anh w là phụ âm (worrk=work, wassh=wash,
                // wissh=wish), hiện cụm nguyên văn thay vì
                // ươ/ưa/ưi. Đuôi chỉ phím hủy (wass/wuss/woff/
                // awss) vẫn là âm tiết Việt hủy dấu (ưas/ưus/
                // ươf/ăs), thoát was/aws bằng wwas/awws.
                st.vowel
            } else {
                // "ie"/"ye" chỉ thành "iê"/"yê" khi có dấu, có phụ âm
                // cuối hoặc còn nguyên âm theo sau (tie giữ nguyên,
                // tien→tiên, hieu→hiêu).
                val allowIe = st.tone != 0 || st.coda.isNotEmpty()
                applyTone(applyVowelMarks(effectiveCluster(st), allowIe), st.tone)
            }
            effectiveOnset(st) + cluster + st.coda + st.suffix
        }
        // v4.5 chốt gõ: kết quả literal đúng từng chữ của buffer
        // thô (chỉ khác kiểu hoa) thì trả nguyên văn buffer, giữ
        // hoa nội bộ camelCase (JavaScript/StackOverflow/
        // McDonald/SQLite/GraphQL) như nhánh impossible ở trên.
        // Không phải tín hiệu Anh: chuỗi Telex sạch vẫn ra tiếng
        // Việt (Test=Tét, Lux=Lũ) vì kết quả khác buffer thô;
        // thoát hủy dấu (tesst=test) cũng khác nên không lật.
        if (result == text) return raw
        return applyCase(result, capitalized, allCaps)
    }

    /** Áp dụng kiểu hoa: toàn bộ hoa thì hoa hết, không thì chỉ hoa chữ đầu. */
    private fun applyCase(s: String, capitalized: Boolean, allCaps: Boolean): String {
        return when {
            allCaps -> s.uppercase()
            capitalized -> s.replaceFirstChar { it.uppercaseChar() }
            else -> s
        }
    }

    /**
     * Một lần bấm Backspace trên buffer thô đang gõ: xóa đúng 1 ký tự
     * hiển thị cuối. Tìm cách bỏ ít phím thô nhất (1→4 phím, ưu tiên
     * phím ở cuối) sao cho compose() ra đúng chuỗi mục tiêu:
     * tieengs (tiếng) → tieens (tiến), cans (cán) → cas (cá),
     * hoaf (hoà) → ho, xoaif (xoài) → xoaf (xoà),
     * ngooif (ngồi) → ngoof (ngồ), chusi (chúi) → chus (chú),
     * vuowfn (vườn) → vuowf (vườ), cas (cá) → c, aa (â) → "",
     * beefs (bế) → b (bỏ 4 phím eefs), test (tét) → tes (té).
     */
    fun backspace(raw: String): String {
        if (raw.isEmpty()) return raw
        // v5.0: chữ đôi đã chứng minh (office/mission/coffee)
        // xoá như token literal, tiền tố giữ chữ đôi
        // (office → offic → offi → off → of).
        val cancelState = replay(raw)
        if (toneCancelProofDouble(cancelState)) {
            return raw.dropLast(1)
        }
        // Đuôi hủy dấu đã khóa literal (affuck/afatch/affeck):
        // chuẩn hóa bỏ phím hủy khỏi buffer trước khi xoá
        // (affuck → afuck → afuc) để xoá tiếp không hồi chữ
        // đôi affu/aff. Chỉ khi dạng chuẩn hóa hiển thị giống
        // hệt dạng gốc.
        if (isToneCancelLiteralTail(cancelState) &&
            toneCancelRest(cancelState) != null
        ) {
            val cancelAt = raw.length - cancelState.suffix.length
            val canonical = raw.substring(0, cancelAt) +
                raw.substring(cancelAt + 1)
            if (compose(canonical) == compose(raw)) {
                return backspace(canonical)
            }
        }
        // Token dài không dấu (hashtag/username/link, buffer bị trần
        // ở Service nhưng hàm này vẫn phải rẻ): compose nguyên văn
        // thì xóa thẳng ký tự cuối, không thử tổ hợp O(n^3) như bản
        // cũ (buffer 34 ký tự ~168µs JVM, giữ Delete lặp là khựng).
        val composed = compose(raw)
        // Token cấu trúc lạ (accessibilit, hashtagusern,
        // password1234) compose nguyên văn nhờ isLiteralToken:
        // xóa thẳng, không thử tổ hợp (vòng sửa 3: token lạ 12 ký
        // tự từng 156-252µs JVM vì findRemoval thử hết tổ hợp).
        if (composed == raw) return raw.dropLast(1)
        val target = composed.dropLast(1)
        for (removeCount in 1..minOf(4, raw.length)) {
            val found = findRemoval(raw, target, removeCount)
            if (found != null) return found
        }
        // Âm tiết đóng gõ đua phím (gafan=gần, cafau=cầu, v3.1;
        // saran=sẩn, reset=rết theo quy tắc chỉ tiếng Việt): bỏ
        // phụ âm cuối/đuôi lướt: từ v4.3 dạng mở gafa/cafa/
        // sara/rese đã tự compose gầ/cầ/sẩ/rế nên bỏ phím thẳng
        // thường đã khớp; đoạn dời phím dấu này giữ cho các
        // dạng đua phím còn lại. Dời phím dấu xuống cuối buffer
        // sau khi bỏ ký tự cuối cho dạng chuẩn compose
        // đúng mục tiêu. Thử MỌI vị trí phím dấu: phụ âm đầu
        // s/r/f/x/j cũng là phím dấu nên vị trí đầu tiên chưa
        // chắc là phím đặt dấu (saran/reset).
        val trimmed = raw.dropLast(1)
        for (toneAt in trimmed.indices) {
            if (trimmed[toneAt].lowercaseChar() !in TONE_KEYS) continue
            val moved = trimmed.removeRange(toneAt, toneAt + 1) +
                trimmed[toneAt]
            if (compose(moved) == target) return moved
        }
        // Thả dấu tự do: bỏ ký tự hiển thị cuối có thể để lại
        // dạng mở mơ hồ mà không tổ hợp bỏ phím thẳng nào ra
        // đúng mục tiêu. Thử bỏ 1-2 phím rồi dời một phím bất
        // kỳ sang vị trí khác: buffer âm tiết ngắn nên trần
        // 16 phím thô, chỉ chạy khi mọi cách bỏ phím thẳng đều
        // trượt (hiếm), giữ Delete lặp không khựng ở ca thường.
        if (raw.length <= 16) {
            for (removeCount in 1..2) {
                val found = findRemovalPermuted(raw, target, removeCount)
                if (found != null) return found
            }
        }
        // Gấp đôi mũ đến sau phụ âm cuối (uyep = uyêp,
        // biec = biêc): bỏ coda để lại dạng mở ie/ye/uye
        // hiển thị e thay ê. Chèn lại phím gấp đôi vào buffer
        // sau khi bỏ 1-2 phím để hiển thị đúng mục tiêu
        // (uyee = uyê, biee = biê); chỉ chạy khi mọi cách
        // bỏ/dời phím đều trượt.
        if (raw.length <= 16) {
            val drops = mutableListOf<Set<Int>>()
            for (i in raw.indices) drops.add(setOf(i))
            for (i in raw.indices) {
                for (j in i + 1 until raw.length) {
                    drops.add(setOf(i, j))
                }
            }
            for (drop in drops) {
                val base = raw.filterIndexed { i, _ -> i !in drop }
                for (ins in "aeo") {
                    for (at in 0..base.length) {
                        val cand = base.substring(0, at) + ins +
                            base.substring(at)
                        if (compose(cand) == target) return cand
                    }
                }
            }
        }
        return raw.dropLast(1)
    }

    /**
     * Thử bỏ [removeCount] phím thô (ưu tiên vị trí cuối) để compose
     * ra [target]. Ký tự hiển thị cuối chỉ phụ thuộc tối đa ~7 phím
     * cuối (cụm nguyên âm + phụ âm cuối + phím dấu/hủy), nên chỉ xét
     * 7 phím cuối thay vì 10: tổ hợp tối đa 7+21+35+35 thay vì
     * 10+45+120+210, token lạ không còn khựng khi giữ Delete (audit r2:
     * 156-252µs JVM). Không dựng list tổ hợp: đệ quy thử trực tiếp,
     * dừng ngay khi khớp, ứng viên dựng bằng StringBuilder 1 lần.
     */
    private fun findRemoval(raw: String, target: String, removeCount: Int): String? {
        val from = maxOf(0, raw.length - 7)
        val drop = BooleanArray(raw.length)
        fun candidate(): String {
            val sb = StringBuilder(raw.length - removeCount)
            for (i in raw.indices) {
                if (!drop[i]) sb.append(raw[i])
            }
            return sb.toString()
        }
        fun search(start: Int, left: Int): String? {
            if (left == 0) {
                val cand = candidate()
                return if (compose(cand) == target) cand else null
            }
            // Ưu tiên bỏ phím ở cuối trước (đúng ca thường gặp nhất:
            // bỏ phím cuối/áp cuối là xong ngay tổ hợp đầu).
            for (i in raw.length - left downTo start) {
                drop[i] = true
                val found = search(i + 1, left - 1)
                if (found != null) return found
                drop[i] = false
            }
            return null
        }
        return search(from, removeCount)
    }

    /**
     * Bỏ [removeCount] phím thô rồi dời một phím còn lại sang vị
     * trí khác, tìm buffer compose ra [target] (casna -> casa ->
     * caas). Chỉ dùng làm fallback backspace của dạng thả dấu tự
     * do; ưu tiên bỏ phím cuối và dời phím dấu/biến đổi trước.
     */
    private fun findRemovalPermuted(
        raw: String,
        target: String,
        removeCount: Int,
    ): String? {
        val n = raw.length
        val drop = BooleanArray(n)
        fun tryPermuted(base: String): String? {
            // Dời từng phím tới từng vị trí; phím dấu/biến đổi
            // (s/f/r/x/j/w/d/a/e/o) thử trước theo thứ tự xuất hiện.
            for (from in base.indices) {
                val ch = base[from]
                val rest = base.removeRange(from, from + 1)
                for (to in 0..rest.length) {
                    if (to == from) continue
                    val cand = rest.substring(0, to) + ch +
                        rest.substring(to)
                    if (compose(cand) == target) return cand
                }
            }
            return null
        }
        fun search(start: Int, left: Int): String? {
            if (left == 0) {
                val sb = StringBuilder(n - removeCount)
                for (i in 0 until n) {
                    if (!drop[i]) sb.append(raw[i])
                }
                return tryPermuted(sb.toString())
            }
            for (i in n - left downTo start) {
                drop[i] = true
                val found = search(i + 1, left - 1)
                if (found != null) return found
                drop[i] = false
            }
            return null
        }
        return search(0, removeCount)
    }

    /**
     * Ghép cụm nguyên âm thô thành cụm hiển thị: aa→â, aw→ă, ee→ê,
     * oo→ô, ow→ơ, uw→ư, mọi thứ tự của ươ/ưa/ươi/ươu (uow/uwo/wuo,
     * uwa/uaw/wua, uoiw/uwoi/uowi, uowu/uwou), uo→uô, ie→iê, ye→yê
     * (khi [allowIe] hoặc còn nguyên âm theo sau), w→ư.
     */
    private fun applyVowelMarks(clusterRaw: String, allowIe: Boolean = true): String {
        val special = when (clusterRaw) {
            "oaw", "owa" -> "oă"
            "uow", "uwo", "wuo", "wo" -> "ươ"
            "uwa", "uaw", "wua", "wa" -> "ưa"
            "wi", "uwi", "uiw" -> "ưi"
            "wu", "uwu" -> "ưu"
            "owi", "oiw" -> "ơi"
            "uoiw", "uwoi", "uowi" -> "ươi"
            "uowu", "uwou" -> "ươu"
            "owu" -> "ơu"
            // Đệm u + gấp đôi: vòng lặp dưới sẽ ra uôo/uôoi nếu không
            // chốt thẳng ở đây (uee/uaay qua vòng lặp cũng đúng nhưng
            // chốt cùng chỗ cho rõ).
            "uee" -> "uê"
            "uoo" -> "uô"
            "uooi" -> "uôi"
            "uaay" -> "uây"
            else -> null
        }
        if (special != null) return special
        if (clusterRaw == "w") return "ư"
        val out = StringBuilder()
        var i = 0
        while (i < clusterRaw.length) {
            val c = clusterRaw[i]
            val n = if (i + 1 < clusterRaw.length) clusterRaw[i + 1] else '\u0000'
            val after = if (i + 2 < clusterRaw.length) clusterRaw[i + 2] else '\u0000'
            // "uo" → "uô" (muon→muôn, tuoi→tuôi) như UniKey tự ghép.
            if (c == 'u' && n == 'o') {
                out.append("uô")
                i += 2
                continue
            }
            // "ie" → "iê", "ye" → "yê" (trừ khi sau đó còn 'e' nữa thì
            // để cặp "ee"→"ê" xử lý, vd "iee" → "iê").
            if ((c == 'i' || c == 'y') && n == 'e' && after != 'e' &&
                (after != '\u0000' || allowIe)
            ) {
                out.append(if (c == 'i') "iê" else "yê")
                i += 2
                continue
            }
            val combined: Char? = when {
                c == 'a' && n == 'a' -> 'â'
                c == 'a' && n == 'w' -> 'ă'
                c == 'e' && n == 'e' -> 'ê'
                c == 'o' && n == 'o' -> 'ô'
                c == 'o' && n == 'w' -> 'ơ'
                c == 'u' && n == 'w' -> 'ư'
                else -> null
            }
            if (combined != null) {
                out.append(combined)
                i += 2
            } else if (c == 'w') {
                out.append('ư')
                i += 1
            } else {
                out.append(c)
                i += 1
            }
        }
        return out.toString()
    }

    /** Đặt dấu lên đúng nguyên âm trong cụm (theo thứ tự ưu tiên). */
    private fun applyTone(cluster: String, tone: Int): String {
        if (tone == 0 || cluster.isEmpty()) return cluster
        val idx = toneTargetIndex(cluster)
        if (idx < 0) return cluster
        val base = cluster[idx]
        val row = TONE_TABLE[base] ?: return cluster
        return cluster.substring(0, idx) + row[tone] + cluster.substring(idx + 1)
    }

    private fun toneTargetIndex(cluster: String): Int {
        // Cụm ưa/ua/ia: dấu lên nguyên âm đầu (cửa, của, bìa).
        if (cluster.startsWith("ưa") || cluster.startsWith("ua") ||
            cluster.startsWith("ia")
        ) return 0
        // Ưu tiên: a/ă/â → e/ê → o/ô/ơ → (ui, ưi, iu, iư: âm đầu)
        // → còn lại: âm cuối (uy→y, oe→e qua ưu tiên e).
        for (c in listOf('a', 'ă', 'â')) {
            val i = cluster.indexOf(c)
            if (i >= 0) return i
        }
        for (c in listOf('e', 'ê')) {
            val i = cluster.indexOf(c)
            if (i >= 0) return i
        }
        for (c in listOf('o', 'ô', 'ơ')) {
            val i = cluster.indexOf(c)
            if (i >= 0) return i
        }
        // ui/ưi/iu/iư/ưu: dấu lên âm đầu (túi, gửi, chịu, hữu/cứu —
        // ưu thiếu trong danh sách này thì hữu thành hưũ, vòng sửa 2).
        if (cluster.startsWith("ui") || cluster.startsWith("ưi") ||
            cluster.startsWith("iu") || cluster.startsWith("iư") ||
            cluster.startsWith("ưu")
        ) return 0
        return cluster.length - 1
    }
}
