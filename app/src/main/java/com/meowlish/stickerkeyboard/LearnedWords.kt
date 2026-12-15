package com.meowlish.stickerkeyboard

/**
 * Trạng thái từ đã học — logic thuần, tách khỏi Service để test hồi
 * quy audit v2.5 B1 (học từ hỏng hoàn toàn).
 *
 * Lỗi cũ: learnWord() cập nhật cache bộ nhớ rồi hẹn ghi prefs sau
 * 800ms, nhưng refreshSuggestions() ngay sau đó đọc prefs (vẫn chuỗi
 * cũ vì debounce chưa ghi), thấy khác cache nên parse lại chuỗi cũ
 * và GHI ĐÈ cache — từ vừa học mất, runnable debounce ghi chuỗi rỗng
 * xuống prefs. Mọi từ học ở v2.5 đều không lưu được.
 *
 * Nguồn sự thật nay là cache trong bộ nhớ ([words]); prefs chỉ là bản
 * lưu bền:
 * - [learn] cập nhật cache ngay, đánh dấu [dirty]; Service hẹn ghi
 *   prefs gộp (debounce) và gọi [pendingPersistRaw] + [markPersisted]
 *   khi ghi thật. Refresh gợi ý chỉ đọc cache, không đọc prefs/phím.
 * - [syncFromPrefs] chỉ gọi khi bàn phím hiện / settings đổi (không
 *   phải mỗi phím): chuỗi prefs bằng [persistedRaw] (chuỗi gần nhất
 *   IME biết prefs đang giữ) thì không có đổi từ bên ngoài, cache
 *   đang dirty được giữ nguyên — không revert.
 * - Bên ngoài xóa từ đã học trong Settings (prefs rỗng khác
 *   [persistedRaw]): xóa thắng cả persist đang chờ, cache về rỗng,
 *   [dirty] tắt để runnable debounce không ghi ngược lại.
 * - Bên ngoài ghi chuỗi khác không rỗng trong lúc đang dirty: gộp
 *   hai bên (lấy tần suất lớn hơn từng từ), vẫn dirty để ghi bản gộp.
 */
class LearnedWordsState {

    /** Cache từ đã học: từ -> tần suất. Nguồn sự thật khi đang gõ. */
    var words: Map<String, Int> = emptyMap()
        private set

    /** Chuỗi gần nhất biết prefs đang giữ; null = chưa nạp lần nào. */
    var persistedRaw: String? = null
        private set

    /** Cache có thay đổi chưa ghi xuống prefs không. */
    var dirty: Boolean = false
        private set

    private var loaded: Boolean = false

    /**
     * Đối chiếu với chuỗi hiện tại trong prefs. Gọi khi bàn phím
     * hiện/settings đổi, KHÔNG gọi mỗi phím. Trả về true nếu cache
     * thay đổi do bên ngoài (caller hủy persist đang chờ nếu xóa).
     */
    @Synchronized
    fun syncFromPrefs(raw: String?): Boolean {
        val current = raw ?: ""
        if (!loaded) {
            words = parse(current)
            persistedRaw = current
            loaded = true
            dirty = false
            return true
        }
        if (current == persistedRaw) {
            // Không đổi từ bên ngoài: cache (kể cả đang dirty chờ ghi)
            // là nguồn sự thật, tuyệt đối không revert về prefs cũ.
            return false
        }
        if (current.isEmpty()) {
            // Xóa từ đã học trong Settings thắng persist đang chờ.
            words = emptyMap()
            persistedRaw = current
            dirty = false
            return true
        }
        val external = parse(current)
        words = if (dirty) {
            // Gộp: giữ cả từ vừa học chưa ghi lẫn bản bên ngoài.
            val merged = external.toMutableMap()
            for ((word, count) in words) {
                val old = merged[word] ?: 0
                if (count > old) merged[word] = count
            }
            trim(merged)
        } else {
            external
        }
        persistedRaw = current
        return true
    }

    /** Học 1 từ (đã chuẩn hóa thường ở caller). True nếu cache đổi. */
    @Synchronized
    fun learn(word: String): Boolean {
        if (!loaded) {
            // Chưa sync lần nào: coi cache rỗng là điểm bắt đầu;
            // Service luôn sync khi hiện bàn phím trước khi gõ.
            loaded = true
            persistedRaw = ""
        }
        val map = words.toMutableMap()
        map[word] = (map[word] ?: 0) + 1
        words = trim(map)
        dirty = true
        return true
    }

    /**
     * Chuỗi cần ghi xuống prefs nếu đang dirty, null nếu không.
     * Serialize + cắt trần ở đây (lúc ghi gộp), không phải mỗi lần
     * bấm space như bản cũ sort/serialize 200 từ trên main thread.
     */
    @Synchronized
    fun pendingPersistRaw(): String? {
        if (!dirty) return null
        return serialize(words)
    }

    /** Ghi nhận đã ghi [raw] xuống prefs thành công. */
    @Synchronized
    fun markPersisted(raw: String) {
        persistedRaw = raw
        dirty = false
    }

    private fun trim(map: Map<String, Int>): Map<String, Int> {
        if (map.size <= MAX_LEARNED) return map
        return map.entries.sortedByDescending { it.value }
            .take(MAX_LEARNED)
            .associate { it.key to it.value }
    }

    companion object {
        const val MAX_LEARNED = 200

        fun parse(raw: String): Map<String, Int> {
            if (raw.isEmpty()) return emptyMap()
            return raw.split("\n").mapNotNull { line ->
                val parts = line.split("\t")
                if (parts.size == 2) {
                    parts[0] to (parts[1].toIntOrNull() ?: 0)
                } else {
                    null
                }
            }.toMap()
        }

        fun serialize(words: Map<String, Int>): String =
            words.entries.sortedByDescending { it.value }
                .take(MAX_LEARNED)
                .joinToString("\n") { "${it.key}\t${it.value}" }
    }
}
