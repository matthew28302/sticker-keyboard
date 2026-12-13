package com.meowlish.stickerkeyboard.telex

/**
 * Bộ gõ Telex chuẩn (theo UniKey / Laban Key / VietTelex):
 * - aa→â, aw→ă, ee→ê, oo→ô, ow→ơ, uw→ư, uow→ươ, w→ư (Telex đầy đủ),
 *   dd→đ, uo→uô, ie→iê, ye→yê (ie chỉ ghép khi có phụ âm cuối /
 *   có dấu / còn nguyên âm theo sau — "tie" đứng một mình giữ nguyên).
 * - Dấu s (sắc) f (huyền) r (hỏi) x (ngã) j (nặng): gõ ở cuối âm
 *   tiết, ở giữa âm tiết (trước phụ âm cuối), hoặc sau phụ âm cuối
 *   đều được (vd "tieengs" → "tiếng").
 * - Bấm đúp phím dấu thì HỦY và giữ lại chữ gốc: ass→as, tess→tes,
 *   tieengss→tiêngs, ternor→tenor (giống UniKey: bấm lần 2 là
 *   "muốn chữ gốc"). Bấm đúp phím mũ thì hủy: aaa→aa, eee→ee,
 *   ooo→oo, aww→aw, ww→w, ddd→dd.
 * - Bấm dấu khác thì thay dấu (asf→à).
 * - Phím z xóa dấu (Service xử lý bằng cách sửa buffer thô).
 * - Backspace xóa cả ký tự có dấu một lần: ì → (rỗng), cá → c,
 *   ầ → (rỗng). Xem [backspace].
 * - Tự ngừng bỏ dấu khi không phải tiếng Việt: phụ âm đầu / phụ âm
 *   cuối không đúng cấu trúc âm tiết Việt thì giữ nguyên chữ đã gõ
 *   (vd "class", "book", "web", "tenor", "test" không thành "cláss",
 *   "bôk", "wéb", "tẻnor", "tét"). Giới hạn: từ vừa đúng cấu trúc
 *   Việt vừa là tiếng Anh (vd "chat" + s → "chát") vẫn bị bỏ dấu —
 *   cần từ điển mới phân biệt được.
 *
 * Hạn chế biết trước: cụm "iu" đặt dấu lên "u" (chịu, dịu đúng;
 * líu, ríu sẽ ra lìu, rìu — cần từ điển mới phân biệt được).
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

    /** Mọi ký tự có dấu (để backspace nhận biết "ký tự có dấu"). */
    private val ACCENTED: Set<Char> = buildSet {
        for ((base, row) in TONE_TABLE) {
            add(base)
            for (c in row) add(c)
        }
        add('đ')
        add('Đ')
    }

    private const val TONE_SAC = 1
    private const val TONE_HUYEN = 2
    private const val TONE_HOI = 3
    private const val TONE_NGA = 4
    private const val TONE_NANG = 5

    /** Phụ âm đầu hợp lệ của âm tiết tiếng Việt ("q" chỉ đi với "qu" mà 'u' là nguyên âm). */
    private val VALID_ONSETS = setOf(
        "", "b", "c", "ch", "d", "đ", "f", "g", "gh", "gi", "h", "k", "kh",
        "l", "m", "n", "ng", "ngh", "nh", "p", "ph", "q", "qu", "r", "s",
        "t", "th", "tr", "v", "x",
    )

    /** Phụ âm cuối hợp lệ của âm tiết tiếng Việt. */
    private val VALID_CODAS = setOf("", "c", "ch", "m", "n", "ng", "nh", "p", "t")

    /**
     * Từ tiếng Anh thường gặp mà cấu trúc vừa khớp âm tiết Việt
     * (vd "test"→"tét", "best"→"bést"): gặp thì giữ nguyên, không
     * bỏ dấu. Đây là danh sách chữa cháy — muốn chuẩn hẳn thì cần
     * từ điển như Laban.
     */
    private val ENGLISH_WORDS = setOf(
        "test", "best", "rest", "list", "cost", "most", "just", "must",
        "first", "last", "past", "fast", "west", "east", "post", "host",
        "ghost", "trust", "class", "book", "web", "wow", "hello", "good",
        "face", "chat", "tenor", "check", "click", "send", "file", "task",
        "text", "next", "back", "link", "port", "font", "soft", "lost",
        "guest", "print", "short", "start", "smart", "heart", "part",
    )

    private fun toneIndex(key: Char): Int = when (key) {
        's' -> TONE_SAC
        'f' -> TONE_HUYEN
        'r' -> TONE_HOI
        'x' -> TONE_NGA
        'j' -> TONE_NANG
        else -> 0
    }

    private fun isVowel(c: Char): Boolean =
        c in "aeiouyAEIOUY" || c in "ăâêôơưĂÂÊÔƠƯ"

    private fun isAccented(c: Char): Boolean = c in ACCENTED

    /**
     * Các vị trí phím dấu hợp lệ trong buffer thô: phím dấu đứng sau
     * một nguyên âm (hoặc 'w') và là ký tự cuối hoặc đứng trước một
     * phụ âm (dấu có thể ở cuối, ở giữa trước phụ âm cuối, hoặc sau
     * phụ âm cuối). 'w' được tính như nguyên âm (Telex đầy đủ: w → ư).
     */
    private fun toneKeyPositions(text: String): List<Int> {
        val out = mutableListOf<Int>()
        for (i in text.indices) {
            if (text[i] !in TONE_KEYS) continue
            val before = text.substring(0, i)
            val nextIsVowel = i + 1 < text.length && isVowel(text[i + 1])
            if (before.any { isVowel(it) || it == 'w' } && !nextIsVowel) {
                out.add(i)
            }
        }
        return out
    }

    /**
     * Vị trí phím dấu đang có hiệu lực (để Service gỡ dấu bằng phím z):
     * phím dấu hợp lệ cuối cùng trong buffer. -1 nếu không có dấu.
     */
    fun findToneKeyIndex(raw: String): Int {
        return toneKeyPositions(raw.lowercase()).lastOrNull() ?: -1
    }

    fun compose(raw: String): String {
        if (raw.isEmpty()) return raw
        val capitalized = raw[0].isUpperCase()
        val allCaps = raw.all { !it.isLetter() || it.isUpperCase() }
        val original = raw
        var text = raw.lowercase()

        // Từ tiếng Anh thường gặp: giữ nguyên, không bỏ dấu.
        // Cả dạng số nhiều (vd "chats", "tests").
        if (text in ENGLISH_WORDS ||
            (text.length > 1 && text.last() == 's' &&
                text.dropLast(1) in ENGLISH_WORDS)
        ) {
            return original
        }

        // --- Xử lý phím dấu ---
        // Lấy các phím dấu ở vị trí hợp lệ. Phím cuối cùng là dấu đang
        // có hiệu lực; nếu 2 phím cuối cùng trùng nhau thì HỦY dấu và
        // giữ phím cuối làm chữ gốc (vd "ass"→"as", "ternor"→"tenor").
        // Phím dấu cũ khác loại thì bỏ đi (vd "asf"→"à").
        var tone = 0
        var cancelled = false
        val positions = toneKeyPositions(text)
        if (positions.isNotEmpty()) {
            val lastPos = positions.last()
            val lastKey = text[lastPos]
            if (positions.size >= 2) {
                val prevPos = positions[positions.size - 2]
                val prevKey = text[prevPos]
                if (prevKey == lastKey) {
                    // Bấm đúp cùng phím dấu: hủy dấu, giữ phím cuối làm chữ gốc.
                    cancelled = true
                    // Xóa mọi phím dấu trừ phím cuối (phím cuối ở lại làm chữ gốc).
                    val sb = StringBuilder()
                    for (i in text.indices) {
                        if (i in positions && i != lastPos) continue
                        sb.append(text[i])
                    }
                    text = sb.toString()
                } else {
                    // Dấu khác loại: dấu mới thắng, xóa hết phím dấu
                    // (kể cả phím cuối, vì nó là dấu chứ không phải chữ).
                    tone = toneIndex(lastKey)
                    val sb = StringBuilder()
                    for (i in text.indices) {
                        if (i in positions) continue
                        sb.append(text[i])
                    }
                    text = sb.toString()
                }
            } else {
                // Chỉ 1 phím dấu: nó là dấu của âm tiết.
                tone = toneIndex(lastKey)
                text = text.removeRange(lastPos, lastPos + 1)
            }
        }

        // dd đầu âm tiết → đ. Bấm d lần 3 thì hủy: ddd → "dd" literal.
        var prefix = ""
        var ddCancelled = false
        if (text.startsWith("ddd")) {
            ddCancelled = true
            text = "dd" + text.drop(3)
        } else if (text.startsWith("dd")) {
            prefix = "đ"
            text = text.drop(2)
            if (text.isEmpty()) return if (capitalized) "Đ" else "đ"
        }

        // Tìm cụm nguyên âm. "qu" và "gi" có phụ âm đầu chứa u/i.
        var clusterStart = text.indexOfFirst { isVowel(it) }
        var onsetEnd = clusterStart
        if (clusterStart >= 0) {
            if (text.startsWith("qu") && clusterStart == 1) {
                // u trong "qu" là phụ âm đầu, cụm nguyên âm bắt đầu sau nó.
                val afterQu = text.drop(2).indexOfFirst { isVowel(it) }
                if (afterQu >= 0) {
                    clusterStart = 2 + afterQu
                    onsetEnd = clusterStart
                } else {
                    // "qu" + dấu: u là nguyên âm duy nhất.
                    clusterStart = 1
                    onsetEnd = 1
                }
            } else if (text.startsWith("gi") && clusterStart == 1 && text.length > 2) {
                // "gi" + nguyên âm khác: i là phụ âm đầu.
                val afterGi = text.drop(2).indexOfFirst { isVowel(it) }
                if (afterGi >= 0) {
                    clusterStart = 2 + afterGi
                    onsetEnd = clusterStart
                }
            }
        }
        // Không có nguyên âm: 'w' có thể là nguyên âm (Telex đầy đủ:
        // w → ư, vd "tw" → "tư", "w" → "ư").
        if (clusterStart < 0) {
            val wIdx = text.indexOf('w')
            if (wIdx < 0) {
                // Vừa hủy "ddd" thì trả lại chữ gốc "dd", không trả raw.
                if (ddCancelled) {
                    return applyCase(text, capitalized, allCaps)
                }
                return original
            }
            clusterStart = wIdx
            onsetEnd = wIdx
        }

        val onset = text.substring(0, onsetEnd)
        // Cụm nguyên âm: các nguyên âm liên tiếp + 'w' bổ trợ.
        var clusterEnd = clusterStart
        while (clusterEnd < text.length &&
            (isVowel(text[clusterEnd]) || text[clusterEnd] == 'w')
        ) {
            clusterEnd++
        }
        val clusterRaw = text.substring(clusterStart, clusterEnd)
        val coda = text.substring(clusterEnd)

        // Tự ngừng bỏ dấu khi không phải tiếng Việt: phụ âm đầu / cuối
        // không đúng cấu trúc âm tiết Việt thì giữ nguyên chữ đã gõ.
        // ("dd" literal sau khi hủy thì được miễn kiểm tra phụ âm đầu.
        // Khi vừa hủy dấu thì người dùng muốn chữ gốc nên chỉ kiểm tra
        // phụ âm đầu, bỏ qua phụ âm cuối.)
        if (cancelled) {
            val onsetOk = onset.isEmpty() || onset in VALID_ONSETS ||
                (ddCancelled && onset == "dd")
            if (!onsetOk) return original
        } else {
            val onsetOk = onset.isEmpty() || onset in VALID_ONSETS ||
                (ddCancelled && onset == "dd")
            val codaOk = coda.isEmpty() || coda in VALID_CODAS
            if (!onsetOk || !codaOk) return original
        }

        // "ie" chỉ thành "iê" khi có phụ âm cuối, có dấu, hoặc còn
        // nguyên âm theo sau (vd "tien"→"tiên", "hieu"→"hiêu");
        // "tie" đứng một mình thì giữ nguyên (từ tiếng Anh "tie").
        val allowIe = tone != 0 || coda.isNotEmpty()
        val cluster = applyVowelMarks(clusterRaw, allowIe)
        val toned = applyTone(cluster, tone)
        val body = onset + toned + coda
        val result = prefix + body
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
     * Một lần bấm Backspace trên buffer thô đang gõ: nếu ký tự hiển thị
     * cuối cùng là ký tự có dấu thì xóa CẢ ký tự đó (cả dấu lẫn nguyên
     * âm tạo ra nó), còn không thì xóa 1 ký tự thô như thường.
     * vd "if" (ì) → "", "cas" (cá) → "c", "aaf" (ầ) → "",
     * "aa" (â) → "", "dd" (đ) → "", "tieengs" (tiếng) → "tieeng".
     */
    fun backspace(raw: String): String {
        if (raw.isEmpty()) return raw
        val text = raw.lowercase()

        // 1. Phím dấu ở cuối: xóa từ đầu cụm nguyên âm mà dấu đó bỏ lên
        // tới hết (cả dấu lẫn nguyên âm có dấu, kể cả phím dấu cũ bị
        // thay). Bỏ qua các phím dấu cũ rồi mới tới cụm nguyên âm
        // (vd "casf" → "c", "tieengs" → "tieeng").
        val toneIdx = findToneKeyIndex(raw)
        if (toneIdx == text.length - 1 && toneIdx > 0) {
            var start = toneIdx - 1
            while (start >= 0 && text[start] in TONE_KEYS) start--
            while (start >= 0 &&
                (isVowel(text[start]) || text[start] == 'w')
            ) {
                start--
            }
            return raw.substring(0, start + 1)
        }

        // 2. Dấu ở giữa (gõ dấu rồi gõ tiếp phụ âm cuối): ký tự hiển thị
        // cuối là phụ âm cuối thường → xóa 1 ký tự thô như thường.
        // (Không làm gì thêm, rơi xuống bước 4.)

        // 3. Không có phím dấu: ký tự hiển thị cuối có dấu thì do mũ
        // (aa/ee/oo/aw/ow/uw) hoặc dd, hoặc w đơn (tw → tư).
        val composed = compose(raw)
        if (composed.isNotEmpty() && isAccented(composed.last())) {
            val last2 = text.takeLast(2)
            if (last2 in setOf("aa", "ee", "oo", "aw", "ow", "uw") ||
                last2 == "dd"
            ) {
                return raw.dropLast(2)
            }
            if (text.last() == 'w') {
                // w đơn làm nguyên âm (tw → tư) hoặc mũ lẻ: xóa nó.
                return raw.dropLast(1)
            }
        }

        // 4. Mặc định: xóa 1 ký tự thô cuối cùng.
        return raw.dropLast(1)
    }

    /**
     * Ghép aa→â, aw→ă, ee→ê, oo→ô, ow→ơ, uw→ư, uow→ươ, w→ư,
     * ie→iê, ye→yê (nguyên âm đôi "iê"/"yê" luôn có mũ).
     * Bấm đúp phím mũ thì hủy: aaa→aa, eee→ee, ooo→oo, aww→aw,
     * oww→ow, uww→uw, ww→w (giống UniKey: bấm lần 2 trả lại chữ gốc).
     */
    private fun applyVowelMarks(clusterRaw: String, allowIe: Boolean = true): String {
        if (clusterRaw == "w") return "ư"
        val out = StringBuilder()
        var i = 0
        while (i < clusterRaw.length) {
            val c = clusterRaw[i]
            val n = if (i + 1 < clusterRaw.length) clusterRaw[i + 1] else '\u0000'
            val after = if (i + 2 < clusterRaw.length) clusterRaw[i + 2] else '\u0000'
            // "ww" → "w": bấm w lần 2 hủy dấu ư, trả lại chữ w gốc.
            if (c == 'w' && n == 'w') {
                out.append('w')
                i += 2
                continue
            }
            // "u" + "ow" → "ươ" (vd "duowng" → "dương").
            if (c == 'u' && n == 'o' && after == 'w') {
                out.append("ươ")
                i += 3
                continue
            }
            // "uo" → "uô" (vd "muon" → "muôn", "tuoi" → "tuôi",
            // "muons" → "muốn") — như UniKey tự ghép "uo" thành "uô".
            if (c == 'u' && n == 'o') {
                out.append("uô")
                i += 2
                continue
            }
            // "ie" → "iê", "ye" → "yê" (trừ khi sau đó còn 'e' nữa
            // thì để cặp "ee"→"ê" xử lý, vd "iee" → "iê").
            // Chỉ ghép khi còn nguyên âm theo sau, có phụ âm cuối
            // hoặc có dấu (allowIe); "tie" đứng một mình giữ nguyên.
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
                // Bấm đúp phím mũ thì hủy: cặp vừa ghép + cùng phím lần nữa
                // → trả lại 2 chữ gốc (vd "aaa" → "aa").
                if (after == c || (n == 'w' && after == 'w')) {
                    out.append(c).append(n)
                    i += 3
                } else {
                    out.append(combined)
                    i += 2
                }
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
        // Ưu tiên: a/ă/â → e/ê → o/ô/ơ → (ui, ưi: âm đầu) → còn lại: âm cuối.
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
        if (cluster.startsWith("ui") || cluster.startsWith("ưi")) return 0
        // "iu"/"iư" (chịu, dịu, líu): dấu lên nguyên âm đầu 'i'.
        if (cluster.startsWith("iu") || cluster.startsWith("iư")) return 0
        return cluster.length - 1
    }
}
