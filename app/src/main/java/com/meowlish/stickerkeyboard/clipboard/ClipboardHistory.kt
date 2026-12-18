package com.meowlish.stickerkeyboard.clipboard

/**
 * Logic lịch sử clipboard kiểu Gboard (v2.5) — code thuần, không phụ
 * thuộc Android để test/biên dịch độc lập được.
 *
 * Quy tắc (đối chiếu hành vi Gboard):
 * - Đoạn copy gần nhất lên đầu; copy lại đúng đoạn cũ thì đoạn đó
 *   nhảy lên đầu và làm mới hạn, không nhân đôi. Trạng thái ghim
 *   được giữ khi copy lại.
 * - Đoạn chưa ghim tự hết hạn sau [EXPIRY_MS] (~1 giờ như Gboard);
 *   đoạn đã ghim không hết hạn.
 * - Trần số đoạn chưa ghim [MAX_RECENT] và đoạn ghim [MAX_PINNED]
 *   để panel/prefs không phình vô hạn; vượt trần đoạn gần đây thì bỏ
 *   đoạn cũ nhất. Ghim khi đã đủ [MAX_PINNED] đoạn ghim thì KHÔNG
 *   ghim và trả [PinResult.PINNED_FULL] để tầng UI báo rõ — đoạn
 *   vừa ghim không biến mất im lặng (lỗi audit v2.5).
 * - Trần tổng dung lượng [MAX_TOTAL_CHARS] ký tự cho toàn lịch sử
 *   trong SharedPreferences: vượt thì bỏ đoạn chưa ghim cũ nhất
 *   trước, chỉ khi toàn đoạn ghim mới bỏ đoạn ghim cũ nhất theo
 *   thời gian ghim.
 * - Không lưu đoạn rỗng/toàn khoảng trắng, đoạn quá dài
 *   (> [MAX_TEXT_CHARS] ký tự: dán lại nguyên văn không còn đáng tin
 *   nếu cắt cụt nên bỏ hẳn thay vì lưu bản cắt), và đoạn bị đánh dấu
 *   nhạy cảm (mật khẩu/OTP — cổng nhạy cảm nằm ở tầng Android:
 *   ClipDescription.EXTRA_IS_SENSITIVE, field mật khẩu/riêng tư;
 *   logic thuần nhận cờ [add] sensitive để test được).
 *
 * Lưu trữ: [serialize]/[deserialize] dạng length-prefixed tự mô tả,
 * không cần JSON/thư viện; chuỗi hỏng thì trả lịch sử rỗng, không
 * crash IME.
 */
class ClipboardHistory private constructor(
    private val items: MutableList<Entry>,
) {
    data class Entry(
        val text: String,
        val pinned: Boolean,
        /** Mốc copy gần nhất (epoch ms); đoạn ghim không xét hạn. */
        val copiedAtMs: Long,
        /** Mốc ghim gần nhất (epoch ms), 0 nếu chưa ghim: đoạn ghim
         *  xếp/trần theo mốc này, không theo mốc copy cũ. */
        val pinnedAtMs: Long = 0L,
    )

    /** Kết quả ghim/bỏ ghim để UI báo rõ, không im lặng. */
    enum class PinResult { CHANGED, UNCHANGED, PINNED_FULL, EXPIRED_REMOVED }

    constructor() : this(mutableListOf())

    /** Danh sách hiển thị: ghim trước (ghim mới nhất trước), rồi gần đây. */
    fun entries(nowMs: Long): List<Entry> {
        prune(nowMs)
        return items.sortedWith(
            compareByDescending<Entry> { it.pinned }
                .thenByDescending {
                    if (it.pinned) it.pinnedAtMs else it.copiedAtMs
                },
        )
    }

    fun pinnedCount(): Int = items.count { it.pinned }

    fun size(nowMs: Long): Int {
        prune(nowMs)
        return items.size
    }

    fun isEmpty(nowMs: Long): Boolean = size(nowMs) == 0

    /**
     * Thêm 1 đoạn vừa copy. Trả về true nếu lịch sử thay đổi (cần lưu
     * lại). [sensitive] = nội dung từ field mật khẩu/riêng tư hoặc
     * clip gắn cờ nhạy cảm: không bao giờ lưu.
     */
    fun add(
        text: String,
        nowMs: Long,
        sensitive: Boolean = false,
        refreshExisting: Boolean = true,
    ): Boolean {
        if (sensitive) return false
        if (text.isBlank() || text.length > MAX_TEXT_CHARS) return false
        prune(nowMs)
        val existing = items.firstOrNull { it.text == text }
        if (existing != null) {
            // Đồng bộ thụ động khi bàn phím hiện/mở panel (v3.3):
            // clip hệ thống vẫn là đoạn cũ đã có thì không làm mới
            // hạn/không nhảy lên đầu mỗi lần mở bàn phím. Chỉ sự
            // kiện copy thật (listener) mới refreshExisting=true.
            if (!refreshExisting) return false
            items.remove(existing)
            items.add(0, existing.copy(copiedAtMs = nowMs))
            return true
        }
        items.add(0, Entry(text, pinned = false, copiedAtMs = nowMs))
        trimToCaps()
        return true
    }

    /**
     * Ghim/bỏ ghim 1 đoạn; bỏ ghim thì hạn 1 giờ tính từ lúc copy.
     * Đã đủ [MAX_PINNED] đoạn ghim mà ghim thêm: trả
     * [PinResult.PINNED_FULL], đoạn giữ nguyên chưa ghim (không bị
     * trim mất như bản cũ) để UI báo user bỏ ghim đoạn cũ trước.
     */
    fun setPinned(text: String, pinned: Boolean, nowMs: Long): PinResult {
        val index = items.indexOfFirst { it.text == text }
        if (index < 0) return PinResult.UNCHANGED
        val entry = items[index]
        if (entry.pinned == pinned) return PinResult.UNCHANGED
        // Bỏ ghim đoạn đã quá hạn: coi như hết hạn ngay, xóa luôn
        // thay vì hiện lại trong danh sách gần đây.
        if (!pinned && nowMs - entry.copiedAtMs >= EXPIRY_MS) {
            items.removeAt(index)
            return PinResult.EXPIRED_REMOVED
        }
        if (pinned && pinnedCount() >= MAX_PINNED) {
            return PinResult.PINNED_FULL
        }
        items[index] = entry.copy(
            pinned = pinned,
            pinnedAtMs = if (pinned) nowMs else 0L,
        )
        trimToCaps()
        return PinResult.CHANGED
    }

    fun remove(text: String): Boolean =
        items.removeAll { it.text == text }

    fun clear() {
        items.clear()
    }

    /** Bỏ đoạn chưa ghim đã quá hạn. Trả về true nếu có đoạn bị bỏ. */
    fun prune(nowMs: Long): Boolean =
        items.removeAll { !it.pinned && nowMs - it.copiedAtMs >= EXPIRY_MS }

    private fun trimToCaps() {
        // Trần số đoạn: bỏ đoạn cũ nhất trong nhóm vượt trần (ghim
        // theo pinnedAtMs, gần đây theo copiedAtMs). Ghim mới không
        // bao giờ bị trim ở đây vì setPinned đã chặn PINNED_FULL;
        // đoạn ghim chỉ bị bỏ khi nạp dữ liệu cũ vượt trần.
        while (items.count { !it.pinned } > MAX_RECENT) {
            val oldest = items.filter { !it.pinned }
                .minByOrNull { it.copiedAtMs } ?: break
            items.remove(oldest)
        }
        while (pinnedCount() > MAX_PINNED) {
            val oldest = items.filter { it.pinned }
                .minByOrNull { it.pinnedAtMs } ?: break
            items.remove(oldest)
        }
        // Trần tổng dung lượng prefs: bỏ chưa ghim cũ nhất trước,
        // toàn ghim mới bỏ ghim cũ nhất.
        while (items.sumOf { it.text.length } > MAX_TOTAL_CHARS &&
            items.size > 1
        ) {
            val victim = items.filter { !it.pinned }
                .minByOrNull { it.copiedAtMs }
                ?: items.minByOrNull { it.pinnedAtMs }
                ?: break
            items.remove(victim)
        }
    }

    /**
     * Định dạng lưu: mỗi đoạn 1 dòng
     * "pinnedFlag copiedAtMs pinnedAtMs length\n" rồi đúng length
     * ký tự nội dung + "\n". Length-prefix nên nội dung chứa xuống
     * dòng/tab/ký tự lạ vẫn round-trip nguyên văn. Bản cũ 3 trường
     * (chưa có pinnedAtMs) vẫn đọc được ở [deserialize].
     */
    fun serialize(): String {
        val sb = StringBuilder()
        for (entry in items) {
            sb.append(if (entry.pinned) '1' else '0')
                .append(' ').append(entry.copiedAtMs)
                .append(' ').append(entry.pinnedAtMs)
                .append(' ').append(entry.text.length)
                .append('\n').append(entry.text).append('\n')
        }
        return sb.toString()
    }

    companion object {
        /** Đoạn chưa ghim tự hết hạn sau ~1 giờ như Gboard. */
        const val EXPIRY_MS = 60L * 60L * 1000L
        const val MAX_RECENT = 20
        const val MAX_PINNED = 50

        /**
         * Trần độ dài 1 đoạn lưu; dài hơn thì không lưu (không cắt
         * cụt). 5.000 ký tự đủ cho đoạn copy thường; bản cũ 20.000 x
         * 70 đoạn = 1,4 triệu ký tự trong SharedPreferences là quá
         * nặng cho prefs (audit v2.5).
         */
        const val MAX_TEXT_CHARS = 5_000

        /** Trần tổng ký tự toàn lịch sử trong prefs. */
        const val MAX_TOTAL_CHARS = 200_000

        fun deserialize(raw: String?): ClipboardHistory {
            val history = ClipboardHistory()
            if (raw.isNullOrEmpty()) return history
            return try {
                var pos = 0
                while (pos < raw.length) {
                    val headerEnd = raw.indexOf('\n', pos)
                    if (headerEnd < 0) break
                    val parts = raw.substring(pos, headerEnd).split(' ')
                    // 4 trường bản mới, 3 trường bản cũ (chưa pinnedAt).
                    if (parts.size != 3 && parts.size != 4) break
                    val pinned = parts[0] == "1"
                    val copiedAt = parts[1].toLongOrNull() ?: break
                    val pinnedAt = if (parts.size == 4) {
                        parts[2].toLongOrNull() ?: break
                    } else {
                        if (pinned) copiedAt else 0L
                    }
                    val length = parts[parts.size - 1].toIntOrNull() ?: break
                    if (length < 0) break
                    val start = headerEnd + 1
                    val end = start + length
                    if (end > raw.length) break
                    // Đoạn bản cũ (v2.4 trần 20.000) dài hơn trần mới
                    // 5.000: bỏ qua đúng đoạn đó theo length-prefix,
                    // giữ mọi đoạn sau (bản cũ break làm mất toàn bộ
                    // đoạn sau khi nâng cấp — audit r2 L3). Chỉ skip
                    // khi khung còn nguyên vẹn (ký tự ngăn cách đúng
                    // chỗ); khung hỏng thì dừng như dữ liệu corrupt.
                    if (length > MAX_TEXT_CHARS) {
                        if (end < raw.length && raw[end] != '\n') break
                        pos = end + 1
                        continue
                    }
                    val text = raw.substring(start, end)
                    // Bỏ qua đoạn trùng/rỗng nếu dữ liệu lưu bị sửa tay.
                    if (text.isNotBlank() &&
                        history.items.none { it.text == text }
                    ) {
                        history.items.add(
                            Entry(text, pinned, copiedAt, pinnedAt),
                        )
                    }
                    pos = end + 1 // bỏ '\n' ngăn cách
                }
                history.trimToCaps()
                history
            } catch (e: Exception) {
                ClipboardHistory()
            }
        }
    }
}

/**
 * Đồng bộ lịch sử clipboard giữa IME (giữ instance trong bộ nhớ suốt
 * đời service) và Settings (chỉ xóa/ghi SharedPreferences) — logic
 * thuần để test hồi quy audit v2.5 B2: đoạn đã xóa/tắt trong
 * Settings không được hiện lại từ bộ nhớ IME rồi ghi ngược vào prefs.
 *
 * Nguồn sự thật là chuỗi đã serialize trong prefs: [persistedRaw] là
 * chuỗi gần nhất IME biết prefs đang giữ (sau nạp/lưu của chính IME).
 * [syncFromPrefs] thấy chuỗi prefs khác [persistedRaw] nghĩa là bên
 * ngoài (Settings tắt/xóa/reset) đã đổi: nạp lại lịch sử từ prefs,
 * bỏ hẳn bản bộ nhớ cũ. Chuỗi giống hệt thì giữ nguyên instance.
 */
class ClipboardSyncState {
    var history: ClipboardHistory = ClipboardHistory()
        private set

    /** Chuỗi prefs gần nhất đã biết; null = chưa nạp lần nào. */
    var persistedRaw: String? = null
        private set

    /**
     * Đối chiếu với chuỗi hiện tại trong prefs. Trả về true nếu lịch
     * sử trong bộ nhớ bị thay bằng bản từ prefs (đổi từ bên ngoài
     * hoặc nạp lần đầu) — caller cần vẽ lại panel nếu đang mở.
     */
    @Synchronized
    fun syncFromPrefs(raw: String?, nowMs: Long): Boolean {
        val current = raw ?: ""
        if (persistedRaw != null && current == persistedRaw) {
            return false
        }
        val loaded = ClipboardHistory.deserialize(current)
        loaded.prune(nowMs)
        history = loaded
        persistedRaw = current
        return true
    }

    /** Ghi nhận chuỗi vừa lưu xuống prefs bởi chính IME. */
    @Synchronized
    fun markSaved(raw: String) {
        persistedRaw = raw
    }
}
