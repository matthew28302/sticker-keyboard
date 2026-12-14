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

    /** Bỏ dấu tiếng Việt để khớp tiền tố (đ → d). */
    fun fold(text: String): String {
        val nfd = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        return nfd.replace(Regex("\\p{Mn}+"), "").replace('đ', 'd')
    }

    /**
     * Gợi ý tối đa [limit] từ cho tiền tố đang gõ [prefix] (đã compose,
     * có thể có dấu). Từ đã học xếp trước theo tần suất giảm dần.
     * Tiền tố rỗng/quá ngắn hoặc đã là từ hoàn chỉnh duy nhất thì rỗng.
     */
    fun suggest(
        prefix: String,
        learned: Map<String, Int> = emptyMap(),
        limit: Int = 3,
    ): List<String> {
        val p = prefix.trim().lowercase()
        if (p.length < 2) return emptyList()
        val folded = fold(p)
        // Đã gõ có dấu thì khớp đúng dấu ("cả" không gợi ý "cầm");
        // chưa dấu thì khớp không dấu ("ca" gợi ý "cảm").
        val hasTone = p.any { it.code > 127 }
        fun matches(w: String) = w != p &&
            if (hasTone) w.startsWith(p) else fold(w).startsWith(folded)
        val learnedHits = learned.entries
            .filter { (w, _) -> matches(w) }
            .sortedByDescending { it.value }
            .map { it.key }
        val commonHits = COMMON_WORDS.filter { matches(it) }
        return (learnedHits + commonHits).distinct().take(limit)
    }
}
