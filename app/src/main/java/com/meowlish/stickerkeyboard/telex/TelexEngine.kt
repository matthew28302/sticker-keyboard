package com.meowlish.stickerkeyboard.telex

/**
 * Bộ gõ Telex: ghép 1 âm tiết thô (vd "tieengs", "vui", "ddang")
 * thành tiếng Việt có dấu.
 *
 * Quy tắc hỗ trợ: aa→â, aw→ă, ee→ê, oo→ô, ow→ơ, uw→ư, dd→đ,
 * dấu s (sắc) f (huyền) r (hỏi) x (ngã) j (nặng).
 * Phím z (xóa dấu), thay dấu và bấm trùng phím dấu để gỡ dấu được
 * xử lý ở Service bằng cách sửa buffer thô, không qua đây.
 * Phím dấu gõ giữa âm tiết (trước phụ âm cuối, vd "tern") vẫn giữ
 * được dấu khi gõ tiếp.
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

    private const val TONE_SAC = 1
    private const val TONE_HUYEN = 2
    private const val TONE_HOI = 3
    private const val TONE_NGA = 4
    private const val TONE_NANG = 5

    private fun toneIndex(key: Char): Int = when (key) {
        's' -> TONE_SAC
        'f' -> TONE_HUYEN
        'r' -> TONE_HOI
        'x' -> TONE_NGA
        'j' -> TONE_NANG
        else -> 0
    }

    /**
     * Vị trí phím dấu trong buffer thô (để Service gỡ/thay dấu):
     * phím dấu ở cuối (nếu có), còn không thì phím dấu ở giữa
     * (ngay sau nguyên âm/'w', trước một phụ âm). -1 nếu không có dấu.
     * Quy tắc giống hệt compose() để Service và Engine hiểu giống nhau.
     */
    fun findToneKeyIndex(raw: String): Int {
        val text = raw.lowercase()
        if (text.length > 1 && text.last() in TONE_KEYS) {
            val before = text.dropLast(1)
            if (before.any { isVowel(it) }) return text.length - 1
        }
        var idx = -1
        for (i in 1 until text.length) {
            val nextIsVowel = i + 1 < text.length && isVowel(text[i + 1])
            if (text[i] in TONE_KEYS && (isVowel(text[i - 1]) || text[i - 1] == 'w') && !nextIsVowel) {
                idx = i
            }
        }
        return idx
    }

    private fun isVowel(c: Char): Boolean =
        c in "aeiouyAEIOUY" || c in "ăâêôơưĂÂÊÔƠƯ"

    fun compose(raw: String): String {
        if (raw.isEmpty()) return raw
        val capitalized = raw[0].isUpperCase()
        var text = raw.lowercase()

        // Tách phím dấu ở cuối (nếu có).
        var tone = 0
        if (text.length > 1 && text.last() in TONE_KEYS) {
            val before = text.dropLast(1)
            if (before.any { isVowel(it) }) {
                tone = toneIndex(text.last())
                text = before
            }
        }
        // Phím dấu ở giữa (gõ dấu rồi gõ tiếp phụ âm cuối, vd "tern" → "tẻn"):
        // s/f/r/x/j đứng ngay sau nguyên âm (hoặc 'w' của cụm aw/ow/uw) và
        // đứng trước một phụ âm thì là phím dấu, không phải phụ âm
        // (phụ âm cuối tiếng Việt không có s/f/r/x/j). Nếu đã có dấu ở
        // cuối thì dấu giữa là dấu cũ, bỏ đi. Đứng trước nguyên âm thì
        // giữ nguyên chữ (vd "sara" giữ "sara", không thành "sẩ").

        var midIdx = -1
        for (i in 1 until text.length) {
            val nextIsVowel = i + 1 < text.length && isVowel(text[i + 1])
            if (text[i] in TONE_KEYS && (isVowel(text[i - 1]) || text[i - 1] == 'w') && !nextIsVowel) {
                midIdx = i
            }
        }
        if (midIdx >= 0) {
            if (tone == 0) tone = toneIndex(text[midIdx])
            text = text.removeRange(midIdx, midIdx + 1)
        }

        // dd đầu âm tiết → đ.
        var prefix = ""
        if (text.startsWith("dd")) {
            prefix = "đ"
            text = text.drop(2)
            if (text.isEmpty()) return if (capitalized) "Đ" else "đ"
        }

        // Tìm cụm nguyên âm. "qu" và "gi" có phụ âm đầu chứa u/i.
        var clusterStart = text.indexOfFirst { isVowel(it) }
        if (clusterStart < 0) return raw // không có nguyên âm: giữ nguyên
        var onsetEnd = clusterStart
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

        val cluster = applyVowelMarks(clusterRaw)
        val toned = applyTone(cluster, tone)
        val body = onset + toned + coda
        val result = prefix + body
        return if (capitalized) {
            result.replaceFirstChar { it.uppercaseChar() }
        } else {
            result
        }
    }

    /** Ghép aa→â, aw→ă, ee→ê, oo→ô, ow→ơ, uw→ư. */
    private fun applyVowelMarks(clusterRaw: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < clusterRaw.length) {
            val c = clusterRaw[i]
            val n = if (i + 1 < clusterRaw.length) clusterRaw[i + 1] else '\u0000'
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
        return cluster.length - 1
    }
}
