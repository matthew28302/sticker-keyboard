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
 *   đổi ở đâu cũng được) đều ra đúng.
 * - Bấm dấu khác thì thay dấu (asf→à, chusif→chùi); bấm đúp cùng phím
 *   dấu thì hủy dấu và hiện chữ gốc (ass→as, chusis→chuis, ternor→tenor);
 *   z gỡ toàn bộ dấu (xem [removeTone], casf+z→ca chứ không hồi dấu cũ).
 * - Bấm đúp phím mũ/móc thì hủy: aaa→aa, eee→ee, ooo→oo, aww→aw,
 *   oww→ow, uww→uw, ww→w, ddd→dd.
 * - Chữ thừa không thuộc âm tiết (nguyên âm/phụ âm lặp sau khi âm tiết
 *   đã đủ) hiện nguyên văn ở đuôi, KHÔNG làm vỡ âm tiết đã gõ:
 *   chusii→chúii, vuowfnnn→vườnnn (v2.3 ra "chusii"/"vuowfnnn" thô).
 * - Tự ngừng bỏ dấu khi không phải tiếng Việt: phụ âm đầu không đúng
 *   cấu trúc (class, blog, stress) giữ nguyên; cụm có mũ/móc gặp phụ âm
 *   cuối không thể có trong tiếng Việt thì khôi phục chữ gốc
 *   (book, google); blocklist từ tiếng Anh thường gặp (test, chat...);
 *   phím dấu đứng trước nguyên âm không ghép được thành nguyên âm đôi
 *   thì là chữ thường của âm tiết sau (sara, casa giữ nguyên).
 * - Backspace xóa đúng 1 ký tự hiển thị cuối: tiếng→tiến, cán→cá,
 *   hoà→ho, xoài→xoà, ngồi→ngồ, chúi→chú, vườn→vườ. Xem [backspace].
 *
 * Hạn chế biết trước: cụm "iu" đặt dấu lên "i" (chịu, dịu, líu đúng);
 * gấp đôi nguyên âm sau phụ âm cuối không ghép mũ (cana giữ nguyên để
 * không phá "banana"; cân gõ caan) — w sau phụ âm cuối thì ghép
 * (canw→căn, vuonwf→vườn). Từ vừa đúng cấu trúc Việt vừa là tiếng Anh
 * ngoài blocklist (vd "chat" đã có trong blocklist) vẫn có thể bị bỏ dấu.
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
        "ai", "ao", "au", "ay", "eo", "ia", "ie", "iu", "oa", "oe", "oi",
        "ua", "ue", "ui", "uo", "uy", "ye",
        "aau", "aay", "eeu", "iee", "yee", "ieu", "yeu", "uye", "uyee",
        "uoi", "oai", "oay", "uay", "uya", "oeo", "ooi", "ieeu", "yeeu",
        // Nguyên âm đệm u + gấp đôi, vòng sửa 2: uee thành uê như
        // thuế/Huế, uoo thành uô như luôn/muốn, uooi thành uôi như
        // tuổi, uaay thành uây như khuấy.
        "uee", "uoo", "uooi", "uaay",
        "uau", "oau",
        "uow", "uwo", "wuo", "uwa", "uaw", "wua", "owi", "uwi", "uwu",
        "oiw", "uiw", "uoiw", "uwoi", "uowi", "uowu", "uwou", "owu",
    )

    private val CLUSTER_PREFIXES: Set<String> = buildSet {
        for (cluster in VOWEL_CLUSTERS) {
            for (len in 1 until cluster.length) add(cluster.substring(0, len))
        }
    }

    /** Cặp gấp đôi/biến đổi mà bấm thêm lần nữa thì hủy (aaa→aa...). */
    private val CANCEL_PAIRS = setOf(
        "aa", "ee", "oo", "aw", "ow", "uw",
    )

    /**
     * Nhận diện từ Anh: khớp từ điển đóng gói [EnglishWordlist]
     * (5.822 từ chức năng/thường gặp + IT/support/hosting, tra
     * HashSet O(1)), hoặc gốc trong từ điển + hậu tố Anh thông
     * dụng (songs, working, teachers, quickly, darkness,
     * wireless...). Hậu tố Anh không xuất hiện trong âm tiết
     * Việt thô nên không phá tiếng Việt; homograph Việt thông
     * dụng cố ý không có trong từ điển để been=bên, teen=tên,
     * moon=môn, too=tô, queen=quên, cats=cát, longs=lóng,
     * room=rôm, beer=bể vẫn đúng, trong khi từ chức năng Anh
     * has/is/as/us/if/of/its/we giữ nguyên (nguyên tắc đầy đủ
     * ở EnglishWordlist + STATUS vòng sửa 4).
     *
     * Hot path: không cấp phát list nào mỗi compose (bản cũ dựng
     * 2 list bases/variants ở mọi lần gọi kể cả tiếng Việt — lỗi
     * vặt audit r2). Chỉ khi hậu tố Anh thật sự khớp mới substring
     * gốc để tra; tiếng Việt thường chỉ tốn vài endsWith rẻ.
     */
    private fun isEnglishWord(text: String): Boolean {
        if (EnglishWordlist.contains(text)) return true
        val len = text.length
        if (len < 4) return false
        // Dispatch theo ký tự cuối: tiếng Việt thường kết thúc bằng
        // phím dấu/phụ âm cuối/nguyên âm không thuộc hậu tố Anh nào
        // thì thoát ngay, không quét 41 endsWith mỗi compose.
        return when (text[len - 1]) {
            's' ->
                (len > 7 && text.endsWith("ness") &&
                    isEnglishBase(text.substring(0, len - 4))) ||
                (len > 7 && text.endsWith("less") &&
                    isEnglishBase(text.substring(0, len - 4))) ||
                (len > 7 && text.endsWith("ments") &&
                    isEnglishBase(text.substring(0, len - 5))) ||
                (len > 6 && text.endsWith("nesses") &&
                    isEnglishBase(text.substring(0, len - 6))) ||
                (len > 5 && text.endsWith("eous") &&
                    isEnglishBase(text.substring(0, len - 4))) ||
                (len > 5 && text.endsWith("ious") &&
                    isEnglishBase(text.substring(0, len - 4))) ||
                (len > 4 && text.endsWith("ous") &&
                    isEnglishBase(text.substring(0, len - 3))) ||
                (len > 4 && text.endsWith("ists") &&
                    isEnglishBase(text.substring(0, len - 4))) ||
                (len > 4 && text.endsWith("ies") &&
                    isEnglishBase(text.substring(0, len - 3) + "y")) ||
                (len > 5 && text.endsWith("ers") &&
                    isEnglishBase(text.substring(0, len - 3))) ||
                (len > 4 && text.endsWith("es") &&
                    (isEnglishBase(text.substring(0, len - 2)) ||
                        isEnglishBase(text.substring(0, len - 1)))) ||
                isEnglishBase(text.substring(0, len - 1))
            'g' -> len > 5 && text.endsWith("ing") &&
                (isEnglishBase(text.substring(0, len - 3)) ||
                    isEnglishBase(text.substring(0, len - 3) + "e"))
            'd' ->
                (len > 5 && text.endsWith("hood") &&
                    isEnglishBase(text.substring(0, len - 4))) ||
                (len > 4 && text.endsWith("ed") &&
                    (isEnglishBase(text.substring(0, len - 2)) ||
                        isEnglishBase(text.substring(0, len - 1))))
            'r' -> len > 4 && text.endsWith("er") &&
                (isEnglishBase(text.substring(0, len - 2)) ||
                    isEnglishBase(text.substring(0, len - 1)))
            'y' ->
                (len > 6 && text.endsWith("fully") &&
                    isEnglishBase(text.substring(0, len - 5))) ||
                (len > 5 && text.endsWith("ally") &&
                    (isEnglishBase(text.substring(0, len - 4)) ||
                        isEnglishBase(text.substring(0, len - 2)))) ||
                (len > 4 && text.endsWith("ity") &&
                    (isEnglishBase(text.substring(0, len - 3)) ||
                        isEnglishBase(text.substring(0, len - 3) + "e"))) ||
                (len > 4 && (text.endsWith("ory") ||
                    text.endsWith("ary") || text.endsWith("ery")) &&
                    isEnglishBase(text.substring(0, len - 3))) ||
                (len > 4 && text.endsWith("ly") &&
                    isEnglishBase(text.substring(0, len - 2)))
            't' ->
                (len > 6 && text.endsWith("ment") &&
                    isEnglishBase(text.substring(0, len - 4))) ||
                (len > 5 && text.endsWith("est") &&
                    isEnglishBase(text.substring(0, len - 3))) ||
                (len > 4 && text.endsWith("ist") &&
                    isEnglishBase(text.substring(0, len - 3)))
            'l' -> len > 4 && text.endsWith("ful") &&
                isEnglishBase(text.substring(0, len - 3))
            'e' ->
                (len > 5 && (text.endsWith("able") ||
                    text.endsWith("ible") || text.endsWith("ence") ||
                    text.endsWith("ance")) &&
                    isEnglishBase(text.substring(0, len - 4))) ||
                (len > 4 && (text.endsWith("ive") ||
                    text.endsWith("ize") || text.endsWith("ise") ||
                    text.endsWith("age") || text.endsWith("ure")) &&
                    isEnglishBase(text.substring(0, len - 3)))
            'n' -> len > 5 && (text.endsWith("tion") ||
                text.endsWith("sion")) &&
                isEnglishBase(text.substring(0, len - 4))
            'p' -> len > 5 && text.endsWith("ship") &&
                isEnglishBase(text.substring(0, len - 4))
            'm' -> len > 4 && text.endsWith("ism") &&
                isEnglishBase(text.substring(0, len - 3))
            else -> false
        }
    }

    /**
     * Gốc ứng viên có trong từ điển không, kể cả biến thể gấp đôi
     * phụ âm (running->run, bigger->big, happiness->happy qua
     * happi->happy) và i->y. Chỉ gọi khi hậu tố Anh đã khớp.
     */
    private fun isEnglishBase(base: String): Boolean {
        // Gốc phái sinh Anh luôn có nguyên âm. Phụ âm đầu Việt
        // ch/gh/kh/ng/ph/th/tr nằm trong từ điển dạng viết tắt
        // đứng riêng, nhưng không phải gốc của -ism/-ist: phím
        // dấu s + phụ âm cuối m/t sau nguyên âm i tạo đúng đuôi
        // "ism"/"ist" (phis+m = phím, thism = thím, phist =
        // phít) nên gốc không nguyên âm phải bị loại, nếu không
        // dấu mất và chữ s hiện lại khi thêm phụ âm cuối (lỗi
        // user test v2.6). tourism/criticism/artist gốc
        // tour/critic/art đều có nguyên âm nên giữ nguyên.
        // Chỉ chạy khi hậu tố Anh đã khớp, quét gốc ngắn, không
        // cấp phát — hot path phím thường không đổi.
        if (base.none { it in "aeiouy" }) return false
        if (EnglishWordlist.contains(base)) return true
        val len = base.length
        if (len > 2 && base[len - 1] == base[len - 2] &&
            EnglishWordlist.contains(base.substring(0, len - 1))
        ) {
            return true
        }
        // i->y chỉ cho gốc >= 4 ký tự (happi->happy, easi->easy):
        // gốc 3 ký tự mai/tai/sai là âm tiết Việt, mais=mái,
        // tais=tái, sais=sái không được thành tiếng Anh qua
        // may/tay/say trong từ điển (vòng sửa 4).
        if (len > 3 && base[len - 1] == 'i' &&
            EnglishWordlist.contains(base.substring(0, len - 1) + "y")
        ) {
            return true
        }
        return false
    }

    /**
     * Token không thể là âm tiết tiếng Việt thô thì giữ nguyên văn,
     * không bỏ dấu/không ăn phím đôi (lỗi chặn audit r2: access->
     * acces, excellent->ẽcellent, wordpress->ươdpres, info->ìno).
     * Nhận diện cấu trúc, bổ sung cho từ điển để từ Anh ngoài
     * từ điển vẫn không mất chữ:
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
            // Đúp phím dấu hủy dấu ở cuối, âm tiết trước đó sạch:
            // ass->as, terr->ter, tieengss->tiengs (tess la ten
            // trong tu dien tu vong sua 5, giu nguyen).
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
            val cancelSuffix = suffix.length >= 2 &&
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
            // fish/cash: s là dấu sắc, h thừa không phải coda Việt.
            if (suffix == "h" && text.endsWith("sh") && st.tone == TONE_SAC) {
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

    /** Cụm lướt cuối: không đi với phụ âm cuối trong tiếng Việt. */
    private val GLIDE_FINAL_CLUSTERS = setOf(
        "ai", "ao", "au", "ay", "eo", "iu", "oa", "oe", "oi",
        "ui", "uy", "aau", "aay", "eeu", "ieu", "yeu", "uoi",
        "oai", "oay", "uay", "uya", "oeo", "ooi", "ieeu", "yeeu",
        "uooi", "uaay", "uau", "oau", "owi", "oiw", "uwi", "uiw",
        "uoiw", "uwoi", "uowi", "uowu", "uwou",
    )

    private val STOP_CODAS = setOf("c", "ch", "p", "t")

    /**
     * Re-audit cuối v2.9: từ Việt cực thường bị lớp Anh thắng oan
     * qua phái sinh gốc + -s (không nằm trực tiếp trong từ điển):
     * mays = máy (may + s), trais = trái (trai -> tray + s qua
     * biến thể i->y), vias = vía (via + s). Đây là danh sách
     * homograph có chủ đích duy nhất còn lại ngoài cơ chế khóa
     * dưới: chaos=cháo/hair=hải/chair=chải/vary=vảy/days/pays/
     * says giữ Anh vì từ Anh cũng thường hoặc cách đọc Việt
     * hiếm/vô nghĩa. may/mary/marys/via/trai không đổi.
     */
    private val VIETNAMESE_WINS_DERIVED = setOf("mays", "trais", "vias")

    /**
     * Khóa tiếng Việt (v3.3, user chốt "ưu tiên tiếng Việt, gõ
     * tiếng nào thì ưu tiên tiếng đó, không nhảy loạn" sau lỗi
     * ddos: d -> đ -> đo rồi phím s cuối lật ngược thành ddos
     * nguyên văn vì "ddos" nằm trong từ điển Anh/IT cho DDoS).
     * Cơ chế chung thay vá từng từ (ddos/mays/soos trước đây):
     * token là âm tiết Việt sạch (không literal/đuôi thừa/hủy
     * mũ/hủy đ) và mang marker Telex rõ thì tiếng Việt thắng
     * lớp Anh (từ điển trực tiếp + phái sinh hậu tố) ở mọi
     * đường compose/isLiteralToken/removeTone/backspace, phím
     * cuối không lật ngược thành Anh:
     * - phụ âm đầu dd (ddos=đó, Ddos=Đó; dd* duy nhất trong
     *   từ điển là ddos);
     * - cặp aa/uw liền nhau trong cụm nguyên âm (caa=câ,
     *   aas=ấ, tuw=tư): aa/uw gần như không phải chính tả Anh
     *   thường nên không cần dấu thanh;
     * - cặp ee/oo/aw/ow liền nhau + dấu thanh (beef=bề,
     *   door=dổ, aws=ắ, laws=lắ, rows=rớ, bees=bế, fees=fế,
     *   trees=trế, rooms=rốm, keeps=kếp, towns=tớn,
     *   downs=dớn, soos=số, sees=sế). Quét toàn bộ 5.822 từ
     *   từ điển: 34 từ trực tiếp thuộc họ này (danh sách +
     *   phân loại ở tests/vietnamese_lock_v33_test.py).
     * Kiểu hoa là tín hiệu tiếng Anh: token viết tắt/toàn hoa
     * hoặc hoa bất thường mà có trực tiếp trong từ điển thì
     * giữ Anh (DDoS/DDOS/AWS/BEEF/DOOR/KEEP); gõ thường hoặc
     * hoa chữ đầu thì khóa Việt (ddos/Ddos, aws/Aws, beef/Beef).
     * Phái sinh toàn hoa không có trực tiếp trong từ điển giữ
     * Việt như đã chốt (SOOS=SỐ, MAYS=MÁY, BEEN=BÊN).
     * Homograph Anh có chủ đích KHÔNG khóa, giữ Anh ổn định:
     * - chỉ dấu thanh s/f/r/x/j, không mũ/móc/dd (has/is/as/
     *   us/if/of/its/test/chest/list/basic/best/cost/host/
     *   last/most/must/next/part/past/port/rest/sort/term/
     *   text/trust/turn/church/forest/gift/life/songs/chats/
     *   days/pays/says/chaos/hair/chair/vary): s/f/r/x/j là
     *   chữ Anh thường, khóa họ này phá từ chức năng/support
     *   Anh; đánh đổi là tes=té rồi test giữ Anh (lật một lần
     *   ở phím cuối, không lật qua lại sau đó), trừ mays/trais/
     *   vias ở trên;
     * - ee/oo/aw/ow không dấu thanh mà có trong từ điển
     *   (bee/see/fee/tree/foo/law/saw/raw/paw/thaw/row/keep/
     *   meet/soon/seen/seem/deep/beep/seep/feet/keen/boot/
     *   foot/root/noon/troop/down/town/dawn/chown): từ Anh
     *   thường/support ("as soon as possible", "server is
     *   down") giữ nguyên; been/teen/moon/room/too/how/now/
     *   low/cow/own không có trong từ điển nên vẫn Việt như cũ.
     *   Thêm phím dấu sau đó thì khóa Việt thắng (keep -> keeps
     *   =kếp, down -> downs=dớn): phím cuối lật về Việt theo
     *   ưu tiên user, không lật ngược lại Anh;
     * - w là phụ âm đầu Anh, không phải móc sau nguyên âm
     *   (was/war/win/wrong/swim/swing/twin/twist/two/kw/pw/
     *   vw/tws): cụm wa/wi/wo/wu sau phụ âm đầu không phải
     *   cách gõ Việt (ưa/ưi/ươ gõ uwa/uwi/uow), w đơn/tw/nguw
     *   vẫn là ư/tư/ngư như cũ;
     * - dấu chen trước chữ gấp đôi, cặp mũ không liền nhau
     *   (asap/exec/param/masan/saran/reset + execs/params/
     *   sarans): mẫu casa/sara + brand/IT v3.1, trạng thái
     *   giữa chừng đã literal; gõ Việt chuẩn dấu sau cặp mũ
     *   (aaps=ấp, reets=rết, paarm=pẩm, maans=mấn) vẫn khóa;
     * - âm vị không thể là âm tiết Việt (choosing: cụm ôi +
     *   phụ âm cuối ng; coda c/ch/p/t với dấu huyền/hỏi/ngã)
     *   hoặc cấu trúc không phải âm tiết Việt sạch (casa/sara/
     *   java/json/just/cheese/google/book/coffee/sleep/feel/
     *   need/week/three/degree/free/yellow/follow/tool/
     *   school/access/excellent/wordpress/info): literal/đuôi
     *   thừa/hủy mũ nên không khóa, giữ Anh nguyên văn.
     * Onset j chỉ nhận trước cụm mũ/móc (jooj=jộ, jaas=jấ):
     * java/json/just/jira/jason giữ nguyên như cũ.
     */
    private fun isVietnameseLock(raw: String, text: String, st: State): Boolean {
        if (text in VIETNAMESE_WINS_DERIVED) return true
        if (st.literal != null || st.suffix.isNotEmpty() ||
            st.clusterCancelled || st.onsetCancelled ||
            st.vowel.isEmpty()
        ) {
            return false
        }
        // Viết tắt/toàn hoa/hoa bất thường có trực tiếp trong
        // từ điển là tín hiệu Anh: DDoS/DDOS/AWS/BEEF/DOOR.
        val plainOrTitle = raw == text ||
            (raw[0].isUpperCase() && raw.substring(1) == text.substring(1))
        if (!plainOrTitle && EnglishWordlist.contains(text)) return false
        // Âm vị Việt: cụm lướt cuối (ôi/iêu/uôi/âu/ây/êu...)
        // không đi với phụ âm cuối (choosing giữ Anh), coda
        // c/ch/p/t chỉ nhận dấu sắc/nặng.
        if (st.coda.isNotEmpty() &&
            effectiveCluster(st) in GLIDE_FINAL_CLUSTERS
        ) {
            return false
        }
        if (st.coda in STOP_CODAS && st.tone != 0 &&
            st.tone != TONE_SAC && st.tone != TONE_NANG
        ) {
            return false
        }
        if (st.onset == "dd") return true
        val cluster = effectiveCluster(st)
        // Cặp mũ/móc phải liền nhau trong buffer thô: dấu chen
        // giữa cặp (asap/exec/reset) là họ Anh có chủ đích trên.
        if (("aa" in cluster && "aa" in text) ||
            ("uw" in cluster && "uw" in text)
        ) {
            return true
        }
        if (st.tone == 0) return false
        return ("ee" in cluster && "ee" in text) ||
            ("oo" in cluster && "oo" in text) ||
            ("aw" in cluster && "aw" in text) ||
            ("ow" in cluster && "ow" in text)
    }

    /** Token giữ nguyên văn (Anh/cấu trúc lạ): compose trả raw. */
    private fun isLiteralToken(raw: String, text: String, st: State): Boolean =
        !isVietnameseLock(raw, text, st) && (
        // st.literal: replay đã vào chế độ chữ thường (class/
        // blog/sara/casa/banana/characteristics) — compose
        // nguyên văn dù không khớp từ điển/cấu trúc, z/backspace
        // vẫn literal.
        st.literal != null || isEnglishWord(text) ||
            isImpossibleVietnamese(text, st))

    /**
     * Buffer thô có phải token Anh/cấu trúc lạ giữ nguyên văn
     * không (Service dùng khi backspace: xóa lùi từ token Anh
     * như congratulations/way/different thì tiền tố còn lại giữ
     * literal, không nhấp nháy dấu congr->cỏng, wa->ưa, dif->dì).
     * Âm tiết Việt không dấu (can/tam/xinh) trả false nên
     * backspace + gõ tiếp dấu vẫn bình thường.
     */
    fun isLiteralToken(raw: String): Boolean {
        if (raw.isEmpty()) return false
        return isLiteralToken(raw, raw.lowercase(), replay(raw))
    }

    /**
     * Hâm nóng từ điển Anh ngoài main thread (Service onCreate,
     * luồng riêng): dựng HashSet 5.822 từ 1 lần trên luồng gọi.
     * Phím gõ trước khi dựng xong không chờ: contains() trả
     * false ngay khi chưa sẵn (xem EnglishWordlist), token đang
     * gõ tự đúng lại ở phím sau vì compose chạy trên buffer thô.
     */
    fun warmUp() {
        EnglishWordlist.warmUp()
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
                // Phím dấu đứng trước nguyên âm không ghép được thành
                // nguyên âm đôi (aa/ee/oo là gấp đôi mũ, không phải đôi)
                // thì nó là chữ thường của âm tiết sau: sara/casa giữ
                // nguyên. Ghép được thì dấu giữ nguyên, đặt lại vị trí:
                // chus+i = chúi, cas+i = cái.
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
                    // uoi/oai...) thì nguyên âm thêm sau phím dấu là
                    // chữ kéo dài ở đuôi, phím dấu vẫn là dấu — không
                    // được literal hóa cả token như casa/sara (cụm
                    // đơn, phím dấu là phụ âm đầu âm tiết sau). Cụm
                    // đơn mà nguyên âm lặp >=2 lần sau phím dấu
                    // (casaa=cáaa, chusuu=chúuu) cũng là kéo dài;
                    // lặp đúng 1 lần giữ literal casa/sara/jojo.
                    val effClusterNow = effectiveCluster(st)
                    val elongation = (effClusterNow.length >= 2 && next in effClusterNow) ||
                        (idx + 2 < text.length && text[idx + 2] == next &&
                            next in effClusterNow)
                    // Phím dấu chen giữa nguyên âm và chữ gấp đôi
                    // của nó (lỗi user v3.0 gõ nhanh trên Telegram:
                    // gafan giữ nguyên thay vì gần; lafm đúng ở
                    // engine nhưng cùng họ đua phím): gõ gaafn mà
                    // ngón f xuống trước ngón a thứ hai thì buffer
                    // thành gafan. Guard casa/sara cũ literal hóa
                    // mọi ca eff là cặp gấp đôi, kể cả khi phần sau
                    // đóng âm tiết bằng phụ âm cuối (gafan/casan/
                    // tefen/tofon/gafach/gafanh/gafang...) hoặc đuôi
                    // lướt của cụm âu/ây/êu/ôi (cafau/cafay/tefeu/
                    // tofoi) — các dạng đó chỉ đọc được thành âm
                    // tiết Việt hoàn chỉnh nên phím dấu vẫn là dấu,
                    // chữ gấp đôi vẫn ghép mũ. Âm tiết mở không
                    // đóng (casa/sara/gafa/jojo) giữ literal như cũ;
                    // từ Anh/brand trùng mẫu đóng (asap/exec/param/
                    // masan/saran/reset) nằm trong từ điển nên lớp
                    // tiếng Anh vẫn thắng ở compose/isLiteralToken.
                    val afterDouble = if (idx + 2 < text.length) {
                        text[idx + 2]
                    } else {
                        '\u0000'
                    }
                    // Đệm gi/qu (giese=giế, giafa=giầ, quoso=quố):
                    // cand dài hơn eff nghĩa là đã có đệm i/u của
                    // phụ âm đầu, dấu chen trước gấp đôi không mơ
                    // hồ với âm tiết sau nên mở cũng qua.
                    val closedSyllable = eff in CANCEL_PAIRS &&
                        (cand.length > eff.length ||
                            (afterDouble != '\u0000' &&
                                (afterDouble in "cmnpt" ||
                                    (eff + afterDouble) in
                                    setOf("aau", "aay", "eeu", "ooi"))))
                    if (!elongation && !closedSyllable &&
                        (eff in CANCEL_PAIRS ||
                            (eff !in VOWEL_CLUSTERS &&
                                eff !in CLUSTER_PREFIXES))
                    ) {
                        st.literal = text.substring(0, idx + 1)
                        continue
                    }
                }
                if (st.tone != 0 && ch == st.toneKey) {
                    // Bấm đúp cùng phím dấu: hủy dấu, hiện chữ gốc.
                    st.tone = 0
                    st.toneCancelledBy = ch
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
                    setOf("aau", "aay", "eeu", "ooi")
                ) {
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
                val cand = st.vowel + ch
                val eff = when {
                    st.onset == "g" && cand.startsWith("i") && cand.length >= 2 -> cand.drop(1)
                    st.onset == "q" && cand.startsWith("u") && cand.length >= 2 -> cand.drop(1)
                    else -> cand
                }
                if (st.tone != 0 && eff in setOf("aa", "ee", "oo") &&
                    cand.length == eff.length &&
                    !(idx + 1 < text.length &&
                        (text[idx + 1] in "cmnpt" ||
                            (eff + text[idx + 1]) in
                            setOf("aau", "aay", "eeu", "ooi")))
                ) {
                    // Đã có dấu mà gấp đôi nguyên âm (casaa=cáaa,
                    // tosoo=tóoo): chữ lặp là kéo dài ở đuôi, không
                    // đổi chất nguyên âm thành â/ê/ô rồi hủy mất dấu.
                    // Trừ khi phần sau đóng âm tiết (gafan=gần,
                    // cafau=cầu, v3.1): chữ gấp đôi đến sau phím dấu
                    // do đua phím vẫn ghép mũ như gaafn/caauf.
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
        return st
    }

    /**
     * Vị trí phím dấu đang có hiệu lực (phím đặt dấu gần nhất), -1 nếu
     * không có dấu. Giữ cho tương thích; Service dùng [removeTone] để
     * gỡ sạch dấu kể cả khi đã thay dấu (casf+z→ca).
     */
    fun findToneKeyIndex(raw: String): Int {
        val st = replay(raw)
        // Token Anh/cấu trúc lạ hiển thị nguyên văn: không có dấu
        // hiển thị để gỡ (excellent + z phải ra excellentz, không
        // được xóa chữ x).
        if (isLiteralToken(raw, raw.lowercase(), st)) return -1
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
        // Token Anh/cấu trúc lạ: z là chữ z, không gỡ chữ nào
        // (excellent->excellentz, wordpress->wordpressz).
        if (isLiteralToken(raw, raw.lowercase(), st)) return null
        // Buffer dở + z là tiền tố của từ Anh trong từ điển thì
        // z là chữ của từ Anh, không gỡ phím dấu của âm tiết
        // dở (vòng sửa 7 audit r6: hori+z của horizon từng gỡ
        // mất r thành hoion, maximi+z của maximize gỡ mất x
        // thành maimie; tương tự coraz/ariz/marz/hertz/berz).
        // Chỉ tra tập tiền tố khi bấm z, hot path phím thường
        // không đổi. casz/cansz/chusiz/casfz không phải tiền tố
        // từ Anh nào nên vẫn gỡ dấu Việt như cũ.
        if (EnglishWordlist.hasWordWithPrefix(raw.lowercase() + "z")) {
            return null
        }
        val drop = st.toneIndices.toSet()
        return raw.filterIndexed { i, _ -> i !in drop }
    }

    fun compose(raw: String): String {
        if (raw.isEmpty()) return raw
        val capitalized = raw[0].isUpperCase()
        val allCaps = raw.all { !it.isLetter() || it.isUpperCase() }
        val text = raw.lowercase()
        val st = replay(raw)
        // Từ tiếng Anh (từ điển + hậu tố): giữ nguyên, trừ token
        // khóa tiếng Việt (ddos=đó, beef=bề, aws=ắ, soos=số,
        // xem isVietnameseLock) — họ đó Việt thắng ổn định.
        if (!isVietnameseLock(raw, text, st) && isEnglishWord(text)) {
            return raw
        }
        // Cụm không thể là âm tiết Việt: giữ nguyên, không mất chữ.
        if (isImpossibleVietnamese(text, st)) {
            return raw
        }
        val literal = st.literal
        val result = if (literal != null) {
            literal
        } else {
            val cluster = if (st.clusterCancelled) {
                // Cụm đã hủy mũ/móc hiện nguyên văn cặp gốc (aa/aw/w).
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
     * beefs (bế, khóa Việt v3.3) → b (bỏ 4 phím eefs).
     */
    fun backspace(raw: String): String {
        if (raw.isEmpty()) return raw
        // Token dài không dấu (hashtag/username/link, buffer bị trần
        // ở Service nhưng hàm này vẫn phải rẻ): compose nguyên văn
        // thì xóa thẳng ký tự cuối, không thử tổ hợp O(n^3) như bản
        // cũ (buffer 34 ký tự ~168µs JVM, giữ Delete lặp là khựng).
        val composed = compose(raw)
        // Token Anh/cấu trúc lạ (accessibilit, hashtagusern,
        // password1234) compose nguyên văn nhờ isLiteralToken:
        // xóa thẳng, không thử tổ hợp (vòng sửa 3: token lạ 12 ký
        // tự từng 156-252µs JVM vì findRemoval thử hết tổ hợp).
        if (composed == raw) return raw.dropLast(1)
        val target = composed.dropLast(1)
        for (removeCount in 1..minOf(4, raw.length)) {
            val found = findRemoval(raw, target, removeCount)
            if (found != null) return found
        }
        // Âm tiết đóng gõ đua phím (gafan=gần, cafau=cầu, v3.1):
        // bỏ phụ âm cuối/đuôi lướt để lại dạng mở mơ hồ với
        // literal (gafa/cafa) nên không tổ hợp bỏ phím nào ra
        // gầ/cầ. Dời phím dấu xuống cuối buffer sau khi bỏ ký tự
        // cuối cho dạng chuẩn (gaaf/caaf) compose đúng mục tiêu.
        val trimmed = raw.dropLast(1)
        val toneAt = trimmed.indexOfFirst {
            it.lowercaseChar() in TONE_KEYS
        }
        if (toneAt >= 0) {
            val moved = trimmed.removeRange(toneAt, toneAt + 1) +
                trimmed[toneAt]
            if (compose(moved) == target) return moved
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
     * Ghép cụm nguyên âm thô thành cụm hiển thị: aa→â, aw→ă, ee→ê,
     * oo→ô, ow→ơ, uw→ư, mọi thứ tự của ươ/ưa/ươi/ươu (uow/uwo/wuo,
     * uwa/uaw/wua, uoiw/uwoi/uowi, uowu/uwou), uo→uô, ie→iê, ye→yê
     * (khi [allowIe] hoặc còn nguyên âm theo sau), w→ư.
     */
    private fun applyVowelMarks(clusterRaw: String, allowIe: Boolean = true): String {
        val special = when (clusterRaw) {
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
