package com.meowlish.stickerkeyboard.stickers

/**
 * Sticker dùng gần đây (v4.5, user 19/12/2026: "cho thêm 1
 * tab là sticker dùng gần đây"): nhóm Gần đây ở đầu hàng
 * chip tab Sticker, trước Ghim — sticker vừa gửi mọi nguồn
 * (đóng gói/tải thêm/import/tự tạo/KLIPY/gợi ý emoji), mới
 * nhất trước, không trùng, tối đa [MAX_RECENT], nhớ qua
 * khởi động lại bằng SharedPreferences.
 *
 * Lõi thuần Kotlin, không Android: thứ tự/khử trùng/mã hóa
 * kiểm được bằng harness JVM thật. Chỉ lưu đường dẫn file
 * trên máy (không sao chép sticker); file bị xóa/cache bị
 * dọn thì mục đó tự biến mất khi hiện, không hiện ô vỡ.
 */
object RecentStickers {

    const val MAX_RECENT = 60

    /**
     * Khóa canonical của một mục Gần đây (vòng tester v4.5):
     * cùng một sticker KLIPY gửi WhatsApp ra file WebP
     * (<id>_webp.webp) và gửi Telegram ra file GIF
     * (<id>_gif.gif) trong cache klipy — hai đường dẫn khác
     * nhau nhưng một sticker, khóa chung "klipy:<id>" để
     * Gần đây chỉ một ô. File ngoài cache klipy khóa là
     * chính đường dẫn.
     */
    fun canonicalKey(path: String): String {
        val name = path.substringAfterLast('/')
        val parent = path.substringBeforeLast('/', "")
            .substringAfterLast('/')
        if (parent != "klipy") return path
        val match = Regex(
            "^(.+)_(?:webp|tinywebp|gif|tinygif)" +
                "\\.(?:webp|gif)$",
        ).find(name) ?: return path
        return "klipy:" + match.groupValues[1]
    }

    /**
     * Ghi một lần gửi thành công: sticker vừa gửi lên đầu,
     * bản cũ cùng sticker (cùng đường dẫn hoặc cùng khóa
     * canonical KLIPY khác format) bị loại — gửi lại từ Gần
     * đây chỉ đổi thứ tự, không nhân đôi; vượt trần thì mục
     * cũ nhất rơi ra. Đường dẫn rỗng giữ nguyên danh sách.
     */
    fun add(recent: List<String>, path: String): List<String> {
        if (path.isBlank()) return recent
        val key = canonicalKey(path)
        return (listOf(path) + recent.filter {
            canonicalKey(it) != key
        }).take(MAX_RECENT)
    }

    /** Lọc mục còn file thật, khử trùng theo khóa canonical,
     *  giữ thứ tự mới nhất trước. */
    fun prune(
        recent: List<String>,
        exists: (String) -> Boolean,
    ): List<String> =
        recent.filter { it.isNotBlank() && exists(it) }
            .distinctBy { canonicalKey(it) }
            .take(MAX_RECENT)

    /**
     * Chuẩn hóa danh sách khi hiện: [resolve] map đường dẫn
     * bản trùng đã bị dedupe loại sang bản giữ lại (import
     * trùng hình với đóng gói), rồi khử trùng theo khóa
     * canonical — bản loại + bản giữ lại, hay WebP + GIF
     * cùng KLIPY, chỉ hiện một ô mới nhất.
     */
    fun canonicalize(
        recent: List<String>,
        resolve: (String) -> String,
    ): List<String> =
        recent.map { resolve(it) }
            .filter { it.isNotBlank() }
            .distinctBy { canonicalKey(it) }
            .take(MAX_RECENT)

    /**
     * Mã hóa lưu prefs: mỗi đường dẫn một dòng, thoát `\\`,
     * xuống dòng và về đầu dòng như danh sách ghim để đường
     * dẫn lạ không phá vỡ định dạng.
     */
    fun encode(recent: List<String>): String =
        recent.filter { it.isNotBlank() }.distinct()
            .take(MAX_RECENT)
            .joinToString("\n") { path ->
                path.replace("\\", "\\\\")
                    .replace("\n", "\\n")
                    .replace("\r", "\\r")
            }

    /**
     * Đọc lại từ prefs (khởi động lại): chuỗi rỗng/null,
     * dòng trống, đường dẫn trùng và dữ liệu hỏng đều bị lọc,
     * không bao giờ ném lỗi làm bàn phím chết vì prefs lạ.
     */
    fun decode(raw: String?): List<String> {
        if (raw.isNullOrEmpty()) return emptyList()
        val result = mutableListOf<String>()
        for (line in raw.split("\n")) {
            if (line.isEmpty()) continue
            val path = StringBuilder()
            var i = 0
            while (i < line.length) {
                val c = line[i]
                if (c == '\\' && i + 1 < line.length) {
                    when (line[i + 1]) {
                        'n' -> path.append('\n')
                        'r' -> path.append('\r')
                        '\\' -> path.append('\\')
                        else -> path.append(line[i + 1])
                    }
                    i += 2
                } else {
                    path.append(c)
                    i++
                }
            }
            val value = path.toString()
            if (value.isNotBlank() && value !in result) {
                result.add(value)
                if (result.size >= MAX_RECENT) break
            }
        }
        return result
    }
}
