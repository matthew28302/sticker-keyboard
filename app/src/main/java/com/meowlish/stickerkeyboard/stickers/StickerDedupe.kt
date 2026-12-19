package com.meowlish.stickerkeyboard.stickers

import kotlin.math.abs

/**
 * Khử trùng sticker toàn bộ nguồn (v4.4, mạnh hơn v4.5):
 * đóng gói + tải thêm + import + AI. Trùng hệt theo SHA-256
 * chỉ hiện một lần; gần trùng cùng nhân vật/pose (khác kích
 * thước/nén/định dạng/nền/viền/cắt khung) gộp bằng
 * fingerprint 16x16 RGBA đã cắt theo hộp alpha + xóa nền
 * đồng nhất ở viền, điểm masked: MAE RGB chỉ trên pixel có
 * alpha cộng phạt lệch alpha. Ngưỡng v4.4 MAE toàn khung
 * < 2,0 quá chặt nên pose trùng khác nền/viền/cỡ vẫn lặp
 * (user báo sticker lặp nhiều 19/12/2026); audit thật toàn
 * catalog + zip import (sticker-pack-v45/audit_merge_v45.py)
 * chọn ngưỡng masked trong STATUS v4.5, kiểm cặp gần nhất
 * bằng contact sheet để không mất pose khác. Ưu tiên giữ
 * bản GIF động hơn bản tĩnh trùng, rồi bản nhiều pixel/file
 * lớn hơn (nét nhất). Chỉ gộp tầng hiển thị/danh mục, không
 * xóa file gốc trên máy.
 *
 * Lõi thuần Kotlin: fingerprint tính ở luồng nền và cache
 * theo đường dẫn + cỡ + mtime (StickerKeyboardService), mở
 * panel không quét đĩa lại. So sánh gần trùng chia bucket
 * theo màu trung bình nên không phải so mọi cặp.
 */
object StickerDedupe {

    const val FINGERPRINT_SIZE = 16
    const val FINGERPRINT_BYTES =
        FINGERPRINT_SIZE * FINGERPRINT_SIZE * 4

    /** Ngưỡng cũ v4.4 (tổng chênh toàn khung), giữ cho test
     *  so sánh; quyết định gần trùng dùng điểm masked. */
    const val NEAR_DUP_MAX_SUM = 2048

    /** Ngưỡng điểm masked v4.5, chốt theo audit thật. */
    const val NEAR_MASKED_THRESHOLD = 7.0

    data class Candidate(
        /** Khóa duy nhất của sticker (đường dẫn file). */
        val key: String,
        val packId: String,
        /** Tên nguồn để đếm trùng theo nguồn. */
        val source: String,
        /** Ưu tiên nguồn khi chất lượng ngang nhau (nhỏ thắng). */
        val sourceRank: Int,
        val animated: Boolean,
        /** Số frame nếu biết (>1 động, 1 tĩnh, 0 chưa biết). */
        val frameCount: Int,
        /** Chữ ký delay từng frame (ms) nếu biết, rỗng = chưa
         *  biết; hai bản động khác delay là khác chuyển động. */
        val delaySignature: String = "",
        val width: Int,
        val height: Int,
        val fileSize: Long,
        val sha256: String,
        /** 16x16 RGBA, null khi chưa tính được fingerprint. */
        val fingerprint: ByteArray?,
    )

    data class Result(
        val keptKeys: Set<String>,
        val exactMerged: Int,
        val nearMerged: Int,
        /** Số bản trùng đã gộp theo nguồn của bản bị gộp. */
        val mergedBySource: Map<String, Int>,
        /**
         * Bản bị gộp -> bản giữ lại (vòng tester v4.5): Gần
         * đây map đường dẫn bản import trùng đã bị loại sang
         * bản giữ lại nên không hiện hai ô cùng hình. Bản giữ
         * lại của trùng hệt có thể tiếp tục bị gộp gần trùng
         * vào bản khác — chuỗi này cần resolve tới cuối.
         */
        val mergedInto: Map<String, String> = emptyMap(),
    )

    /** Fingerprint từ pixel ARGB 16x16 (Bitmap.getPixels). */
    fun fingerprintFromArgb(pixels: IntArray): ByteArray {
        val out = ByteArray(FINGERPRINT_BYTES)
        val count = minOf(pixels.size, FINGERPRINT_SIZE *
            FINGERPRINT_SIZE)
        for (i in 0 until count) {
            val argb = pixels[i]
            out[i * 4] = (argb shr 16).toByte()
            out[i * 4 + 1] = (argb shr 8).toByte()
            out[i * 4 + 2] = argb.toByte()
            out[i * 4 + 3] = (argb ushr 24).toByte()
        }
        return out
    }

    /** Tổng chênh tuyệt đối hai fingerprint, thoát sớm khi
     *  vượt ngưỡng gần trùng. */
    fun fingerprintDiffSum(a: ByteArray, b: ByteArray): Int {
        if (a.size != FINGERPRINT_BYTES ||
            b.size != FINGERPRINT_BYTES
        ) {
            return Int.MAX_VALUE
        }
        var sum = 0
        for (i in a.indices) {
            sum += abs((a[i].toInt() and 0xFF) -
                (b[i].toInt() and 0xFF))
            if (sum >= NEAR_DUP_MAX_SUM) return sum
        }
        return sum
    }

    /**
     * Điểm masked hai fingerprint đã cắt hộp alpha: MAE RGB
     * trên pixel ít nhất một bên có alpha > 96, cộng 0,35 *
     * MAE alpha toàn khung. Pose trùng khác nền trong suốt/
     * trắng/viền/cỡ điểm thấp; pose khác cùng nhân vật điểm
     * cao hơn hẳn (audit thật, xem STATUS v4.5).
     */
    fun maskedScore(a: ByteArray, b: ByteArray): Double {
        if (a.size != FINGERPRINT_BYTES ||
            b.size != FINGERPRINT_BYTES
        ) {
            return Double.MAX_VALUE
        }
        var rgbSum = 0L
        var masked = 0
        var alphaSum = 0L
        var i = 0
        while (i < a.size) {
            val alphaA = a[i + 3].toInt() and 0xFF
            val alphaB = b[i + 3].toInt() and 0xFF
            alphaSum += abs(alphaA - alphaB)
            if (maxOf(alphaA, alphaB) > 96) {
                masked++
                for (c in 0..2) {
                    rgbSum += abs(
                        (a[i + c].toInt() and 0xFF) -
                            (b[i + c].toInt() and 0xFF),
                    )
                }
            }
            i += 4
        }
        if (masked < 8) return Double.MAX_VALUE
        val rgbMae = rgbSum.toDouble() / (masked * 3)
        val alphaMae = alphaSum.toDouble() /
            (FINGERPRINT_SIZE * FINGERPRINT_SIZE)
        return rgbMae + alphaMae * 0.35
    }

    /**
     * Hai sticker có chắc chắn cùng pose không: điểm masked
     * dưới ngưỡng, tỉ lệ khung không lệch quá xa (cắt khung
     * khác nhau vẫn gộp), và hai bản động
     * (GIF/WebP/APNG) chỉ gộp khi cùng số frame thật và
     * cùng chữ ký delay (khung đầu giống mà chuyển động
     * khác frame/delay, hoặc chưa biết frame/delay, thì giữ
     * cả hai — không mất sticker duy nhất). Bản động + bản
     * tĩnh cùng hình thì gộp, giữ bản động theo thứ hạng.
     */
    fun isNearDuplicate(a: Candidate, b: Candidate): Boolean {
        val fa = a.fingerprint ?: return false
        val fb = b.fingerprint ?: return false
        if (a.animated && b.animated &&
            !(a.frameCount > 1 &&
                a.frameCount == b.frameCount &&
                a.delaySignature.isNotEmpty() &&
                a.delaySignature == b.delaySignature)
        ) {
            // Chưa biết chắc cùng frame + delay thì giữ cả
            // hai bản động: khung đầu giống mà chuyển động
            // khác không được gộp.
            return false
        }
        if (a.width > 0 && a.height > 0 &&
            b.width > 0 && b.height > 0
        ) {
            val aspectA = a.width.toFloat() / a.height
            val aspectB = b.width.toFloat() / b.height
            if (abs(aspectA - aspectB) > 0.25f) return false
        }
        return maskedScore(fa, fb) < NEAR_MASKED_THRESHOLD
    }

    /** Thứ hạng giữ lại: động trước, nhiều pixel, file lớn,
     *  nguồn ưu tiên, khóa ổn định. */
    private val ranking = compareByDescending<Candidate> {
        it.animated
    }.thenByDescending {
        it.width.toLong() * it.height
    }.thenByDescending {
        it.fileSize
    }.thenBy {
        it.sourceRank
    }.thenBy {
        it.key
    }

    private fun bucketKey(fingerprint: ByteArray): List<Int> {
        // Màu trung bình chỉ trên pixel có alpha: pose trùng
        // khác nền (trong suốt/trắng) vẫn cùng bucket kề.
        val sums = LongArray(3)
        var masked = 0
        var alphaSum = 0L
        var i = 0
        while (i < fingerprint.size) {
            val alpha = fingerprint[i + 3].toInt() and 0xFF
            alphaSum += alpha
            if (alpha > 96) {
                masked++
                for (c in 0..2) {
                    sums[c] = sums[c] +
                        (fingerprint[i + c].toInt() and 0xFF)
                }
            }
            i += 4
        }
        val pixels = FINGERPRINT_SIZE * FINGERPRINT_SIZE
        if (masked < 8) return listOf(-1, -1, -1, -1)
        // Ô 16 đơn vị màu trung bình masked + ô alpha phủ:
        // điểm masked dưới ngưỡng thì trung bình lệch nhỏ,
        // chỉ cần xét bucket kề (+-1 mỗi chiều).
        return listOf(
            (sums[0] / masked / 16).toInt(),
            (sums[1] / masked / 16).toInt(),
            (sums[2] / masked / 16).toInt(),
            (alphaSum / pixels / 32).toInt(),
        )
    }

    /**
     * Khử trùng toàn bộ ứng viên: trùng hệt SHA-256 trước,
     * gần trùng fingerprint sau, mỗi nhóm trùng giữ đúng một
     * bản tốt nhất theo [ranking]. Ứng viên không có SHA/
     * fingerprint (chưa tính xong) luôn được giữ — thà hiện
     * trùng tạm thời còn hơn mất sticker.
     */
    fun dedupe(candidates: List<Candidate>): Result {
        if (candidates.isEmpty()) {
            return Result(emptySet(), 0, 0, emptyMap())
        }
        val mergedBySource = mutableMapOf<String, Int>()
        val mergedInto = mutableMapOf<String, String>()
        fun noteMerged(candidate: Candidate) {
            mergedBySource[candidate.source] =
                (mergedBySource[candidate.source] ?: 0) + 1
        }
        // Trùng hệt theo SHA-256 nội dung file.
        var exactMerged = 0
        val afterExact = mutableListOf<Candidate>()
        val bySha = candidates.groupBy { it.sha256 }
        for ((sha, group) in bySha) {
            if (sha.isEmpty() || group.size == 1) {
                afterExact.addAll(group)
            } else {
                val sorted = group.sortedWith(ranking)
                afterExact.add(sorted.first())
                for (dup in sorted.drop(1)) {
                    exactMerged++
                    noteMerged(dup)
                    mergedInto[dup.key] = sorted.first().key
                }
            }
        }
        // Gần trùng fingerprint, xét bản tốt nhất trước để
        // bản giữ lại là bản chất lượng cao/GIF động.
        var nearMerged = 0
        val kept = mutableListOf<Candidate>()
        val buckets = mutableMapOf<List<Int>, MutableList<Candidate>>()
        for (candidate in afterExact.sortedWith(ranking)) {
            val fingerprint = candidate.fingerprint
            if (fingerprint == null ||
                fingerprint.size != FINGERPRINT_BYTES
            ) {
                kept.add(candidate)
                continue
            }
            val base = bucketKey(fingerprint)
            var duplicate = false
            outer@ for (dr in -1..1) for (dg in -1..1)
                for (db in -1..1) for (da in -1..1) {
                    val key = listOf(
                        base[0] + dr, base[1] + dg,
                        base[2] + db, base[3] + da,
                    )
                    val neighbors = buckets[key] ?: continue
                    for (other in neighbors) {
                        if (isNearDuplicate(candidate, other)) {
                            duplicate = true
                            mergedInto[candidate.key] = other.key
                            break@outer
                        }
                    }
                }
            if (duplicate) {
                nearMerged++
                noteMerged(candidate)
            } else {
                kept.add(candidate)
                buckets.getOrPut(base) { mutableListOf() }
                    .add(candidate)
            }
        }
        return Result(
            keptKeys = kept.map { it.key }.toSet(),
            exactMerged = exactMerged,
            nearMerged = nearMerged,
            mergedBySource = mergedBySource,
            mergedInto = mergedInto,
        )
    }
}
