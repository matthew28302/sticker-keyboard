package com.meowlish.stickerkeyboard.stickers

/**
 * Ghim bộ/nhóm sticker lên đầu hàng chip (v4.1, user 02:18
 * 19/12/2026: "thêm ghim bộ sticker, cho ghim sticker ở đầu
 * để dễ tìm").
 *
 * Lõi thuần Kotlin, không Android: thứ tự ghim, bật/tắt ghim
 * và mã hóa lưu SharedPreferences đều kiểm được bằng harness
 * JVM thật (tests/kotlin/PinnedGroupsV41Harness.kt).
 *
 * Quy tắc:
 * - Ghim mới nhất đứng đầu hàng chip; các bộ ghim trước đó
 *   giữ nguyên thứ tự tương đối phía sau (ổn định, không xáo
 *   trộn khi ghim thêm/bỏ ghim bộ khác).
 * - Bỏ ghim: bộ quay về đúng vị trí tự nhiên của nó trong
 *   danh sách gốc (thứ tự tên bộ v4.0), không nhảy lung tung.
 * - Ghim lại một bộ vừa bỏ ghim: bộ đó thành ghim mới nhất,
 *   lên đầu như ghim lần đầu.
 * - Bộ ghim không còn hiện diện (bộ tải thêm bị xóa, nhóm
 *   nhập bị xóa) bị bỏ qua khi sắp xếp nhưng vẫn giữ trong
 *   danh sách ghim: tải lại bộ/nhập lại nhóm cùng id thì
 *   ghim tự trở lại, user không phải ghim lại từ đầu.
 * - Trần [MAX_PINNED] bộ ghim mỗi tab để chuỗi lưu trong
 *   prefs không phình vô hạn; vượt trần thì ghim cũ nhất bị
 *   đẩy ra (ghim mới nhất luôn được giữ).
 */
object PinnedStickerGroups {

    const val MAX_PINNED = 128

    /** Bộ [group] có đang ghim không. */
    fun isPinned(pinned: List<String>, group: String): Boolean =
        group.isNotEmpty() && group in pinned

    /**
     * Bật/tắt ghim [group]: đang ghim thì bỏ, chưa ghim thì
     * đưa lên đầu danh sách ghim (mới nhất trước). Nhóm rỗng
     * (chip hành động "+ Bộ tải thêm"/"+ Nhập sticker" không
     * phải bộ) giữ nguyên danh sách.
     */
    fun toggle(pinned: List<String>, group: String): List<String> {
        if (group.isEmpty()) return pinned
        val clean = pinned.filter { it.isNotEmpty() }.distinct()
        return if (group in clean) {
            clean - group
        } else {
            (listOf(group) + clean).take(MAX_PINNED)
        }
    }

    /**
     * Thứ tự chip cuối cùng: bộ ghim còn hiện diện lên đầu
     * theo thứ tự ghim (mới nhất trước), phần còn lại giữ
     * nguyên thứ tự gốc [groups] (tên bộ đóng gói theo
     * BUNDLED_PACK_LABELS, bộ tải thêm theo tên, nhóm nhập
     * theo tên nhóm như v4.0). Nhóm trùng trong [groups] chỉ
     * hiện một lần.
     */
    fun ordered(
        groups: List<String>,
        pinned: List<String>,
    ): List<String> {
        val present = groups.filter { it.isNotEmpty() }.distinct()
        if (pinned.isEmpty() || present.isEmpty()) return present
        val presentSet = present.toSet()
        val pinnedFirst = pinned
            .filter { it.isNotEmpty() && it in presentSet }
            .distinct()
        if (pinnedFirst.isEmpty()) return present
        val pinnedSet = pinnedFirst.toSet()
        return pinnedFirst + present.filter { it !in pinnedSet }
    }

    /**
     * Mã hóa danh sách ghim thành một chuỗi lưu prefs: mỗi id
     * một dòng, thoát `\`, xuống dòng và về đầu dòng để id lạ
     * (tên thư mục nhóm nhập) không phá vỡ định dạng.
     */
    fun encode(pinned: List<String>): String =
        pinned.filter { it.isNotEmpty() }.distinct()
            .take(MAX_PINNED)
            .joinToString("\n") { id ->
                id.replace("\\", "\\\\")
                    .replace("\n", "\\n")
                    .replace("\r", "\\r")
            }

    /**
     * Đọc lại danh sách ghim từ prefs: chuỗi rỗng/null, dòng
     * trống, id trùng và dữ liệu hỏng đều bị lọc, không bao
     * giờ ném lỗi làm bàn phím chết vì prefs lạ.
     */
    fun decode(raw: String?): List<String> {
        if (raw.isNullOrEmpty()) return emptyList()
        val result = mutableListOf<String>()
        for (line in raw.split("\n")) {
            if (line.isEmpty()) continue
            val id = StringBuilder()
            var i = 0
            while (i < line.length) {
                val c = line[i]
                if (c == '\\' && i + 1 < line.length) {
                    when (line[i + 1]) {
                        'n' -> id.append('\n')
                        'r' -> id.append('\r')
                        '\\' -> id.append('\\')
                        else -> id.append(line[i + 1])
                    }
                    i += 2
                } else {
                    id.append(c)
                    i++
                }
            }
            val value = id.toString()
            if (value.isNotEmpty() && value !in result) {
                result.add(value)
                if (result.size >= MAX_PINNED) break
            }
        }
        return result
    }
}
