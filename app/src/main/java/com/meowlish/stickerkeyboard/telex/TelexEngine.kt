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
     * Từ tiếng Anh thường gặp mà cấu trúc vừa khớp âm tiết Việt
     * (vd "test"→"tét", "coffee" chứa ff): gặp thì giữ nguyên.
     * Danh sách chữa cháy — muốn chuẩn hẳn thì cần từ điển như Laban.
     */
    private val ENGLISH_WORDS = setOf(
        "test", "best", "rest", "list", "cost", "most", "just", "must",
        "first", "last", "past", "fast", "west", "east", "post", "host",
        "ghost", "trust", "class", "book", "web", "wow", "hello", "good",
        "face", "chat", "tenor", "check", "click", "send", "file", "task",
        "text", "next", "back", "link", "port", "font", "soft", "lost",
        "guest", "print", "short", "start", "smart", "heart", "part",
        "coffee", "office", "offer", "effect",
    )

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
                    when {
                        // ternor: phím dấu trùng dấu hiện tại hủy dấu,
                        // hiện chữ gốc ở đuôi.
                        st.tone != 0 && ch == st.toneKey -> {
                            st.tone = 0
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
                    if (eff in CANCEL_PAIRS ||
                        (eff !in VOWEL_CLUSTERS && eff !in CLUSTER_PREFIXES)
                    ) {
                        st.literal = text.substring(0, idx + 1)
                        continue
                    }
                }
                if (st.tone != 0 && ch == st.toneKey) {
                    // Bấm đúp cùng phím dấu: hủy dấu, hiện chữ gốc.
                    st.tone = 0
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
                if (eff in VOWEL_CLUSTERS || eff in CLUSTER_PREFIXES) {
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
        return replay(raw).toneIndices.lastOrNull() ?: -1
    }

    /**
     * Buffer thô sau khi gỡ toàn bộ dấu thanh bằng phím z: xóa mọi phím
     * đã đặt/thay dấu, giữ nguyên phần còn lại (casf→ca, chusi→chui,
     * vuowfn→vuown). Trả về null khi âm tiết không có dấu (z là chữ z).
     */
    fun removeTone(raw: String): String? {
        val st = replay(raw)
        if (st.tone == 0 || st.toneIndices.isEmpty()) return null
        val drop = st.toneIndices.toSet()
        return raw.filterIndexed { i, _ -> i !in drop }
    }

    fun compose(raw: String): String {
        if (raw.isEmpty()) return raw
        val capitalized = raw[0].isUpperCase()
        val allCaps = raw.all { !it.isLetter() || it.isUpperCase() }
        val text = raw.lowercase()
        // Từ tiếng Anh thường gặp: giữ nguyên, không bỏ dấu.
        // Cả dạng số nhiều (vd "chats", "tests").
        if (text in ENGLISH_WORDS ||
            (text.length > 1 && text.last() == 's' &&
                text.dropLast(1) in ENGLISH_WORDS)
        ) {
            return raw
        }
        val st = replay(raw)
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
     * hiển thị cuối. Tìm cách bỏ ít phím thô nhất (1→3 phím, ưu tiên
     * phím ở cuối) sao cho compose() ra đúng chuỗi mục tiêu:
     * tieengs (tiếng) → tieens (tiến), cans (cán) → cas (cá),
     * hoaf (hoà) → ho, xoaif (xoài) → xoaf (xoà),
     * ngooif (ngồi) → ngoof (ngồ), chusi (chúi) → chus (chú),
     * vuowfn (vườn) → vuowf (vườ), cas (cá) → c, aa (â) → "".
     */
    fun backspace(raw: String): String {
        if (raw.isEmpty()) return raw
        val target = compose(raw).dropLast(1)
        for (removeCount in 1..minOf(3, raw.length)) {
            val found = findRemoval(raw, target, removeCount)
            if (found != null) return found
        }
        return raw.dropLast(1)
    }

    /** Thử bỏ [removeCount] phím thô (ưu tiên vị trí cuối) để compose ra [target]. */
    private fun findRemoval(raw: String, target: String, removeCount: Int): String? {
        val indices = raw.indices.toList()
        fun combos(start: Int, left: Int, acc: List<Int>): List<List<Int>> {
            if (left == 0) return listOf(acc)
            val out = mutableListOf<List<Int>>()
            for (i in indices.size - left downTo start) {
                out += combos(i + 1, left - 1, acc + i)
            }
            return out
        }
        for (combo in combos(0, removeCount, emptyList())) {
            val candidate = raw.filterIndexed { i, _ -> i !in combo }
            if (compose(candidate) == target) return candidate
        }
        return null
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
