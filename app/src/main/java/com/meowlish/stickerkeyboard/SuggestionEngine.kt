package com.meowlish.stickerkeyboard

import java.text.Normalizer

/**
 * Gợi ý từ tối giản nhưng có ích (không giả vờ như ML của Gboard):
 * - Hoàn thiện tiền tố từ danh sách từ tiếng Việt thông dụng.
 * - Ưu tiên từ người dùng đã gõ (học theo tần suất, lưu ở Service).
 * - Khớp tiền tố không dấu: gõ "cam" gợi ý "cảm", "cầm"…
 * Không tự sửa chữ đã gõ (không autocorrect) — chỉ gợi ý, chạm mới chèn.
 * Logic tách riêng để test bằng port Python (tests/suggestion_test.py).
 */
object SuggestionEngine {

    /** Từ thông dụng hằng ngày (âm tiết/từ đơn + cụm ngắn hay gõ). */
    val COMMON_WORDS: List<String> = listOf(
        "anh", "em", "chị", "bạn", "mình", "tôi", "không", "có", "là", "và",
        "của", "cho", "với", "được", "rồi", "nhé", "nha", "ơi", "ạ", "ừ",
        "vâng", "dạ", "cảm", "ơn", "xin", "chào", "tạm", "biệt", "hẹn", "gặp",
        "mai", "hôm", "nay", "qua", "sáng", "chiều", "tối", "đêm", "ngày",
        "tuần", "tháng", "năm", "giờ", "phút", "đi", "đến", "về", "ở", "nhà",
        "làm", "việc", "học", "ăn", "uống", "ngủ", "chơi", "mua", "bán",
        "tiền", "giá", "rẻ", "đắt", "tốt", "đẹp", "ngon", "vui", "buồn",
        "mệt", "khỏe", "đau", "bệnh", "yêu", "thương", "nhớ", "thích",
        "muốn", "cần", "phải", "nên", "sẽ", "đang", "đã", "chưa", "rất",
        "quá", "lắm", "hơn", "nhất", "nhiều", "ít", "lớn", "nhỏ", "mới",
        "cũ", "nhanh", "chậm", "sớm", "muộn", "đúng", "sai", "thật", "giả",
        "biết", "hiểu", "nghĩ", "nói", "nghe", "nhìn", "thấy", "đọc", "viết",
        "gửi", "nhận", "gọi", "nhắn", "tin", "điện", "thoại", "máy", "tính",
        "xe", "đường", "phố", "quán", "chợ", "trường", "bệnh", "viện",
        "mẹ", "bố", "ba", "con", "chồng", "vợ", "gia", "đình", "người",
        "trời", "mưa", "nắng", "gió", "lạnh", "nóng", "ấm", "mát",
        "cơm", "phở", "bánh", "cà", "phê", "trà", "sữa", "nước", "bia",
        "mèo", "chó", "hoa", "sách", "nhạc", "phim", "game", "ảnh",
        "ok", "oke", "được", "rồi", "thôi", "luôn", "ngay", "bây", "giờ",
        "sau", "trước", "trên", "dưới", "trong", "ngoài", "giữa", "cạnh",
        "này", "đó", "kia", "đây", "đâu", "gì", "sao", "vậy", "thế", "nào",
        "ai", "khi", "nếu", "thì", "mà", "nhưng", "vì", "nên", "để", "cũng",
        "vẫn", "còn", "hết", "xong", "bắt", "đầu", "kết", "thúc", "tiếp",
        "thử", "lại", "nữa", "thêm", "bớt", "đổi", "mở", "đóng", "bật", "tắt",
    )

    // Regex bỏ dấu tổ hợp biên dịch 1 lần duy nhất. Trước v2.5 mỗi
    // fold() tạo Regex mới + Normalizer.normalize, mà suggest() gọi
    // fold() cho TỪNG từ ứng viên (~190 từ chung + tới 200 từ đã học)
    // ở MỖI phím bấm — đây là chi phí CPU lớn nhất trên đường gõ,
    // gõ nhanh/dấu là khựng thấy rõ.
    private val COMBINING_MARKS = Regex("\\p{Mn}+")

    // Bảng bỏ dấu cho ký tự tiếng Việt dựng sẵn: fold() trên đường
    // gõ mỗi phím không chạy Normalizer + Regex nữa (v2.6, phím dấu
    // là lúc tiền tố có dấu nên fold đắt nhất đúng lúc user thấy
    // delay). Ký tự lạ ngoài bảng mới rơi về Normalizer.
    private val FOLD_MAP: Map<Char, Char> = buildMap {
        val groups = mapOf(
            'a' to "àáảãạăằắẳẵặâầấẩẫậ",
            'e' to "èéẻẽẹêềếểễệ",
            'i' to "ìíỉĩị",
            'o' to "òóỏõọôồốổỗộơờớởỡợ",
            'u' to "ùúủũụưừứửữự",
            'y' to "ỳýỷỹỵ",
            'd' to "đ",
        )
        for ((base, chars) in groups) {
            for (c in chars) put(c, base)
        }
    }

    /** Bỏ dấu tiếng Việt để khớp tiền tố (đ → d). */
    fun fold(text: String): String {
        val lower = text.lowercase()
        // Tiền tố ASCII thuần (đa số phím trước khi có dấu): đã là
        // dạng fold, trả thẳng không cấp phát chuỗi mới.
        var ascii = true
        for (c in lower) if (c.code > 127) { ascii = false; break }
        if (ascii) return lower
        val sb = StringBuilder(lower.length)
        for (c in lower) {
            val mapped = FOLD_MAP[c]
            when {
                mapped != null -> sb.append(mapped)
                c.code <= 127 -> sb.append(c)
                else -> {
                    val nfd = Normalizer.normalize(
                        c.toString(), Normalizer.Form.NFD,
                    )
                    sb.append(nfd.replace(COMBINING_MARKS, ""))
                }
            }
        }
        return sb.toString()
    }

    // Từ chung đã fold sẵn + bucket theo chữ đầu đã fold, tính 1 lần
    // (lazy) rồi dùng mãi: suggest() mỗi phím chỉ fold tiền tố và
    // quét đúng bucket chữ đầu (vài chục từ), không quét 218 từ chung
    // + 200 từ đã học khi miss như bản cũ (audit v2.5).
    private val foldedCommon: List<Pair<String, String>> by lazy {
        COMMON_WORDS.map { it to fold(it) }
    }

    private val commonByFirst: Map<Char, List<Pair<String, String>>> by lazy {
        foldedCommon.groupBy { it.second.firstOrNull() ?: '\u0000' }
    }

    // Cache fold của từ đã học theo danh tính Map: Service giữ nguyên
    // 1 Map bất biến giữa các phím (chỉ thay Map khi học từ mới/xóa),
    // nên cache trúng ở mọi phím thường; Map đổi thì fold lại 1 lần.
    @Volatile
    private var foldedLearnedFor: Map<String, Int>? = null

    @Volatile
    private var foldedLearned: List<Triple<String, String, Int>> = emptyList()

    @Volatile
    private var learnedByFirst: Map<Char, List<Triple<String, String, Int>>> =
        emptyMap()

    private fun foldedLearnedWords(
        learned: Map<String, Int>,
    ): List<Triple<String, String, Int>> {
        if (learned === foldedLearnedFor) return foldedLearned
        val folded = learned.entries
            .map { Triple(it.key, fold(it.key), it.value) }
            .sortedByDescending { it.third }
        foldedLearned = folded
        learnedByFirst = folded.groupBy {
            it.second.firstOrNull() ?: '\u0000'
        }
        foldedLearnedFor = learned
        return folded
    }

    /** Hâm nóng cache fold ngoài main thread (IME onCreate). */
    fun warmUp() {
        foldedCommon.size
    }

    /**
     * Gợi ý tối đa [limit] từ cho tiền tố đang gõ [prefix] (đã compose,
     * có thể có dấu). Từ đã học xếp trước theo tần suất giảm dần.
     * Tiền tố rỗng/quá ngắn hoặc đã là từ hoàn chỉnh duy nhất thì rỗng.
     *
     * Hot path mỗi phím (v2.5): chỉ fold tiền tố (1 lần), còn lại so
     * sánh startsWith trên chuỗi đã fold sẵn — không Normalizer/Regex/
     * allocation danh sách trung gian cho từng ứng viên nữa. Dừng sớm
     * khi đủ [limit] gợi ý.
     */
    fun suggest(
        prefix: String,
        learned: Map<String, Int> = emptyMap(),
        limit: Int = 3,
    ): List<String> {
        val p = prefix.trim().lowercase()
        if (p.length < 2 || limit <= 0) return emptyList()
        // Đã gõ có dấu thì khớp đúng dấu ("cả" không gợi ý "cầm");
        // chưa dấu thì khớp không dấu ("ca" gợi ý "cảm").
        val hasTone = p.any { it.code > 127 }
        val foldedPrefix = fold(p)
        val bucketKey = foldedPrefix.firstOrNull() ?: return emptyList()
        val out = ArrayList<String>(limit)
        foldedLearnedWords(learned)
        for ((word, foldedWord, _) in
            learnedByFirst[bucketKey] ?: emptyList()) {
            if (word == p) continue
            val hit = if (hasTone) {
                word.startsWith(p)
            } else {
                foldedWord.startsWith(foldedPrefix)
            }
            if (hit && word !in out) {
                out.add(word)
                if (out.size >= limit) return out
            }
        }
        for ((word, foldedWord) in
            commonByFirst[bucketKey] ?: emptyList()) {
            if (word == p) continue
            val hit = if (hasTone) {
                word.startsWith(p)
            } else {
                foldedWord.startsWith(foldedPrefix)
            }
            if (hit && word !in out) {
                out.add(word)
                if (out.size >= limit) return out
            }
        }
        return out
    }
}
