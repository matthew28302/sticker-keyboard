package com.meowlish.stickerkeyboard.clipboard

/**
 * Lịch sử clipboard ẢNH kiểu Gboard (v2.9 hoàn thiện) — logic
 * thuần, không phụ thuộc Android để test/biên dịch độc lập.
 * File ảnh thật nằm ở filesDir/clipboard-images (Service lo đọc/
 * ghi/xóa file); ở đây chỉ giữ siêu dữ liệu + quy tắc:
 *
 * - Ảnh copy gần nhất lên đầu; copy lại đúng ảnh cũ (trùng hash
 *   nội dung) thì nhảy lên đầu + làm mới hạn, giữ trạng thái ghim,
 *   không nhân đôi file.
 * - Chưa ghim hết hạn sau [EXPIRY_MS] (~1 giờ như chữ/Gboard);
 *   đã ghim giữ tới khi user xóa/bỏ ghim quá hạn.
 * - Trần: [MAX_RECENT] ảnh gần đây, [MAX_PINNED] ảnh ghim, mỗi
 *   ảnh tối đa [MAX_IMAGE_BYTES], tổng tối đa [MAX_TOTAL_BYTES]
 *   (vượt thì bỏ chưa-ghim cũ nhất trước). Ghim khi đã đủ trần
 *   ghim trả [PinResult.PINNED_FULL] để UI báo rõ, không mất im
 *   lặng. Mọi thao tác loại bỏ đều TRẢ VỀ danh sách entry bị loại
 *   để tầng Android xóa đúng file, không để file mồ côi phình máy.
 * - Không lưu nội dung nhạy cảm (cờ [add] sensitive từ tầng
 *   Android: EXTRA_IS_SENSITIVE / field mật khẩu / riêng tư).
 *
 * Serialize: mỗi entry 1 dòng tab-separated, fileName/hash/mime do
 * chính app sinh (không chứa tab/xuống dòng) nên không cần escape;
 * dữ liệu hỏng thì bỏ dòng đó, không crash IME.
 */
class ClipboardImageHistory private constructor(
    private val items: MutableList<Entry>,
) {
    data class Entry(
        /** Tên file trong filesDir/clipboard-images (app tự sinh). */
        val fileName: String,
        val mimeType: String,
        val sizeBytes: Long,
        val width: Int,
        val height: Int,
        /** Hash nội dung (SHA-256 hex) để dedupe copy lại. */
        val hash: String,
        val pinned: Boolean,
        val copiedAtMs: Long,
        val pinnedAtMs: Long = 0L,
    )

    enum class PinResult { CHANGED, UNCHANGED, PINNED_FULL, EXPIRED_REMOVED }

    constructor() : this(mutableListOf())

    /** Hiển thị: ghim trước (ghim mới nhất trước), rồi gần đây. */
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

    fun totalBytes(): Long = items.sumOf { it.sizeBytes }

    fun isEmpty(nowMs: Long): Boolean {
        prune(nowMs)
        return items.isEmpty()
    }

    /**
     * Thêm ảnh vừa copy. Trả danh sách entry bị loại do trần/hết
     * hạn (caller xóa file); null nếu không lưu (nhạy cảm/quá to/
     * mime không phải ảnh) — phân biệt "không lưu" với "lưu, không
     * loại ai" (danh sách rỗng). Copy lại ảnh cũ: làm mới hạn,
     * danh sách loại rỗng, file cũ giữ nguyên (caller không ghi
     * file mới khi hash đã có — kiểm bằng [findByHash] trước).
     */
    fun add(
        entry: Entry,
        nowMs: Long,
        sensitive: Boolean = false,
        refreshExisting: Boolean = true,
    ): List<Entry>? {
        if (sensitive) return null
        if (!entry.mimeType.startsWith("image/")) return null
        if (entry.sizeBytes <= 0 || entry.sizeBytes > MAX_IMAGE_BYTES) {
            return null
        }
        if (entry.fileName.isBlank() || entry.hash.isBlank()) return null
        val removed = prune(nowMs).toMutableList()
        val existing = items.firstOrNull { it.hash == entry.hash }
        if (existing != null) {
            // Đồng bộ thụ động v3.3 không làm mới hạn ảnh cũ mỗi
            // lần bàn phím hiện; copy thật qua listener mới refresh.
            if (!refreshExisting) return removed
            items.remove(existing)
            items.add(0, existing.copy(copiedAtMs = nowMs))
            return removed
        }
        items.add(0, entry.copy(pinned = false, copiedAtMs = nowMs, pinnedAtMs = 0L))
        removed += trimToCaps(keepHash = entry.hash)
        return removed
    }

    fun findByHash(hash: String): Entry? =
        items.firstOrNull { it.hash == hash }

    /** Ghim/bỏ ghim theo hash; bỏ ghim quá hạn thì xóa luôn. */
    fun setPinned(
        hash: String,
        pinned: Boolean,
        nowMs: Long,
    ): Pair<PinResult, List<Entry>> {
        val index = items.indexOfFirst { it.hash == hash }
        if (index < 0) return PinResult.UNCHANGED to emptyList()
        val entry = items[index]
        if (entry.pinned == pinned) {
            return PinResult.UNCHANGED to emptyList()
        }
        if (!pinned && nowMs - entry.copiedAtMs >= EXPIRY_MS) {
            items.removeAt(index)
            return PinResult.EXPIRED_REMOVED to listOf(entry)
        }
        if (pinned && pinnedCount() >= MAX_PINNED) {
            return PinResult.PINNED_FULL to emptyList()
        }
        items[index] = entry.copy(
            pinned = pinned,
            pinnedAtMs = if (pinned) nowMs else 0L,
        )
        return PinResult.CHANGED to trimToCaps(keepHash = hash)
    }

    /** Xóa 1 ảnh; trả entry đã xóa để caller xóa file. */
    fun remove(hash: String): Entry? {
        val entry = items.firstOrNull { it.hash == hash } ?: return null
        items.remove(entry)
        return entry
    }

    /** Xóa tất cả; trả mọi entry để caller xóa file. */
    fun clear(): List<Entry> {
        val all = items.toList()
        items.clear()
        return all
    }

    /** Bỏ ảnh chưa ghim quá hạn; trả entry bị bỏ để xóa file. */
    fun prune(nowMs: Long): List<Entry> {
        val expired = items.filter {
            !it.pinned && nowMs - it.copiedAtMs >= EXPIRY_MS
        }
        items.removeAll(expired.toSet())
        return expired
    }

    private fun trimToCaps(keepHash: String): List<Entry> {
        val removed = mutableListOf<Entry>()
        fun drop(victim: Entry?) {
            if (victim == null || victim.hash == keepHash) return
            items.remove(victim)
            removed += victim
        }
        while (items.count { !it.pinned } > MAX_RECENT) {
            drop(
                items.filter { !it.pinned && it.hash != keepHash }
                    .minByOrNull { it.copiedAtMs },
            )
            if (removed.isEmpty()) break
        }
        while (pinnedCount() > MAX_PINNED) {
            val before = removed.size
            drop(
                items.filter { it.pinned && it.hash != keepHash }
                    .minByOrNull { it.pinnedAtMs },
            )
            if (removed.size == before) break
        }
        while (totalBytes() > MAX_TOTAL_BYTES && items.size > 1) {
            val before = removed.size
            drop(
                items.filter { !it.pinned && it.hash != keepHash }
                    .minByOrNull { it.copiedAtMs }
                    ?: items.filter { it.hash != keepHash }
                        .minByOrNull { it.pinnedAtMs },
            )
            if (removed.size == before) break
        }
        return removed
    }

    fun serialize(): String = items.joinToString("\n") { e ->
        listOf(
            if (e.pinned) "1" else "0",
            e.copiedAtMs.toString(),
            e.pinnedAtMs.toString(),
            e.sizeBytes.toString(),
            e.width.toString(),
            e.height.toString(),
            e.mimeType,
            e.hash,
            e.fileName,
        ).joinToString("\t")
    }

    companion object {
        const val EXPIRY_MS = 60L * 60L * 1000L
        const val MAX_RECENT = 10
        const val MAX_PINNED = 20
        const val MAX_IMAGE_BYTES = 10L * 1024 * 1024
        const val MAX_TOTAL_BYTES = 40L * 1024 * 1024

        fun deserialize(raw: String?): ClipboardImageHistory {
            val history = ClipboardImageHistory()
            if (raw.isNullOrEmpty()) return history
            for (line in raw.split('\n')) {
                if (line.isBlank()) continue
                val p = line.split('\t')
                if (p.size != 9) continue
                val entry = try {
                    Entry(
                        fileName = p[8],
                        mimeType = p[6],
                        sizeBytes = p[3].toLong(),
                        width = p[4].toInt(),
                        height = p[5].toInt(),
                        hash = p[7],
                        pinned = p[0] == "1",
                        copiedAtMs = p[1].toLong(),
                        pinnedAtMs = p[2].toLong(),
                    )
                } catch (e: Exception) {
                    continue
                }
                // Dữ liệu sửa tay/hỏng: mime lạ, quá trần, trùng
                // hash/tên file (path traversal) thì bỏ dòng đó.
                if (!entry.mimeType.startsWith("image/") ||
                    entry.sizeBytes <= 0 ||
                    entry.sizeBytes > MAX_IMAGE_BYTES ||
                    entry.fileName.contains('/') ||
                    entry.fileName.contains('\\') ||
                    entry.fileName.contains("..") ||
                    history.items.any {
                        it.hash == entry.hash ||
                            it.fileName == entry.fileName
                    }
                ) {
                    continue
                }
                history.items.add(entry)
            }
            history.trimToCaps(keepHash = "")
            return history
        }
    }
}
