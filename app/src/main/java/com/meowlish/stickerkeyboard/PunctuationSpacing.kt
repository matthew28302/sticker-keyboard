package com.meowlish.stickerkeyboard

/**
 * Logic thuần cho setting "Khoảng trắng sau dấu câu" — tách riêng để
 * test mô phỏng đúng logic Service dùng (tests/punctuation_spacing_test.py
 * trích hằng số từ file này), không viết oracle rời.
 *
 * Nguyên tắc không phá token trong ô chat thường (nơi gõ link/email):
 * - Dấu "." và ":" chỉ tự thêm khoảng trắng khi từ ngay trước có chữ
 *   tiếng Việt có dấu (vd "chào.", "ý:"). Từ thuần ASCII trước "."/":"
 *   có thể là domain/email/scheme/host ("google.", "mai@gmail.",
 *   "https:", "localhost:") nên KHÔNG tự thêm — gõ tiếp token không bị
 *   phá, kết thúc câu thì bấm khoảng trắng như thường.
 * - Token chứa "@", "://", "/" hoặc bắt đầu "www." là email/url: dấu
 *   "."/":"/";"/"?" bên trong token không tự thêm khoảng trắng.
 * - Ký tự trước là số thì không thêm ("3.14", "12:30").
 * - Field có cấu trúc (email/url/số/mật khẩu khai inputType) không thêm.
 * - Dấu "," "!" "…" và "?" kết thúc câu thường vẫn tự thêm, kể cả sau
 *   từ ASCII ("Hello, ", "Hello! ") và sau email/url ("a@b.com, ").
 */
object PunctuationSpacing {

    val PUNCTUATION: Set<String> = setOf(".", ",", "!", "?", ";", ":", "…")

    /** Scheme mà dấu ":" sau nó là một phần của url, không phải câu. */
    val URL_SCHEMES: Set<String> = setOf(
        "http", "https", "ftp", "ftps", "ws", "wss", "file", "mailto",
        "tel", "sms",
    )

    /** Token đang gõ: đoạn không khoảng trắng ngay trước con trỏ. */
    fun currentToken(textBeforeCursor: String): String =
        textBeforeCursor.takeLastWhile { !it.isWhitespace() }

    private fun hasVietnameseLetter(token: String): Boolean =
        token.any { it.code > 127 && it.isLetter() }

    private fun looksLikeEmailOrUrl(token: String): Boolean {
        val lower = token.lowercase()
        return token.contains('@') || token.contains("://") ||
            token.contains('/') || lower.startsWith("www.") ||
            lower in URL_SCHEMES
    }

    /**
     * Có tự thêm khoảng trắng sau dấu câu [punct] không, khi văn bản
     * ngay trước dấu câu (đã chốt composing, đã ăn khoảng trắng thừa)
     * là [textBeforePunct].
     */
    fun shouldAutoSpace(
        enabled: Boolean,
        structuredField: Boolean,
        punct: String,
        textBeforePunct: String,
    ): Boolean {
        if (!enabled || structuredField) return false
        if (punct !in PUNCTUATION) return false
        val prev = textBeforePunct.lastOrNull() ?: return false
        // Số thập phân / giờ / tỉ số: "3.14", "12:30" không bị phá.
        if (!prev.isLetter()) return false
        val token = currentToken(textBeforePunct)
        if (token.isEmpty()) return false
        return when (punct) {
            // Domain/email/tên file/kết câu ASCII: chỉ tự thêm khi từ
            // trước có dấu tiếng Việt (chắc chắn là câu, không phải
            // token kỹ thuật thuần ASCII).
            "." -> hasVietnameseLetter(token) && !looksLikeEmailOrUrl(token)
            // Scheme/host:port/list ASCII: tương tự dấu chấm.
            ":" -> hasVietnameseLetter(token) && !looksLikeEmailOrUrl(token)
            // Dấu chấm phẩy trong url (tham số) thì không; câu thường có.
            ";" -> !looksLikeEmailOrUrl(token)
            // "?" trong query url (token domain/email) thì không; câu
            // hỏi thường ("sao?", "Hello?") thì có.
            "?" -> !looksLikeEmailOrUrl(token) &&
                !(token.contains('.') && !hasVietnameseLetter(token))
            // "," "!" "…" kết thúc cụm/câu, kể cả sau email/url.
            else -> true
        }
    }

    /**
     * Văn bản trước con trỏ có kết thúc bằng dấu câu + khoảng trắng tự
     * động không — điều kiện kèm cờ trạng thái để bấm space ngay sau đó
     * không tạo khoảng trắng thứ hai.
     */
    fun endsWithPunctuationSpace(textBeforeCursor: String): Boolean {
        if (textBeforeCursor.length < 2) return false
        if (!textBeforeCursor.endsWith(" ")) return false
        val punct = textBeforeCursor[textBeforeCursor.length - 2].toString()
        return punct in PUNCTUATION
    }
}
