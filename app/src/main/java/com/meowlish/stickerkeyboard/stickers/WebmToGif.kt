package com.meowlish.stickerkeyboard.stickers

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Đổi sticker video Telegram .webm (VP9, có alpha_mode trong
 * file gốc) thành GIF động trong suốt ngay trong app (v7.7).
 *
 * Đường cũ bỏ hẳn file gốc video và nhập ảnh thumbnail tĩnh
 * 320px — đo thật Webp_25CAT: 72/117 sticker video thành ảnh
 * tĩnh nhỏ, mất chuyển động. Android không lộ kênh alpha của
 * WebM qua API công khai (MediaCodec/MediaMetadataRetriever
 * đều cho frame đục, vùng trong suốt thành đen), nên frame
 * lấy bằng [MediaMetadataRetriever] rồi qua
 * [AnimatedGifResizer.encodeFrames]: pipeline đó tách nền
 * đục đồng nhất nối biên (đen) thành trong suốt, sửa thân
 * bị ăn, loop vô hạn. Sticker video đục toàn khung (meme
 * full-bleed) biên không đồng nhất nên giữ nguyên đục, đúng
 * gốc. Alpha mềm ở mép chủ thể có thể kém hơn file gốc
 * Telegram; giới hạn này ghi rõ, không hứa ngang native
 * libvpx.
 *
 * Duration metadata của WebM Telegram không đáng tin: đo
 * thật Webp_25CAT có video thật 3,90s / 5,04s / 13,03s
 * (392 frame) / 12,00s (290 frame) mà metadata thiếu/sai,
 * bản dò cũ tối đa 30x100ms chỉ lấy ~3s đầu (tester v7.7).
 * Nay metadata chỉ được tin khi frame sau mốc metadata đã
 * đứng yên; còn lại dò hash frame theo mốc thưa dần tới
 * trần [TelegramStickerLogic.MAX_VIDEO_DURATION_MS] (20s)
 * rồi dò nhị phân điểm hết, lấy mẫu hết video với fps/cạnh
 * giảm theo độ dài ([TelegramStickerLogic.videoPlan]) và
 * encode ép dưới trần byte. Video dài hơn 20s cắt 20s đầu
 * và đánh dấu [Result.truncated] để UI báo rõ — đánh đổi
 * trần dung lượng/thời gian, không cắt âm thầm. Trần xử lý
 * [MAX_CONVERT_MS] mỗi sticker chống file bệnh treo import.
 *
 * Mọi lỗi (máy không giải mã VP9, file hỏng, frame ít hơn 2,
 * quá trần) trả null để nơi gọi dùng ảnh xem trước tĩnh đã
 * chuẩn hoá và đếm riêng, không làm hỏng cả bộ.
 */
object WebmToGif {

    private const val MAX_WEBM_BYTES = 8 * 1024 * 1024
    private const val MAX_CONVERT_MS = 120_000L
    private const val PROBE_MAX_PX = 64

    /** GIF đã đổi kèm số liệu thời lượng để báo cáo/UI. */
    data class Result(
        val bytes: ByteArray,
        /** Thời lượng thật đã dò được (ms). */
        val sourceDurationMs: Long,
        /** Tổng delay GIF đầu ra (ms). */
        val sampledDurationMs: Long,
        /** true khi video dài hơn trần 20s, chỉ lấy 20s đầu. */
        val truncated: Boolean,
        val frameCount: Int,
        val width: Int,
        val height: Int,
    )

    /** true nếu byte đầu là EBML header của WebM. */
    fun isWebm(bytes: ByteArray): Boolean =
        TelegramStickerLogic.classify(bytes) ==
            TelegramStickerLogic.SourceKind.WEBM

    /**
     * .webm -> GIF, null khi không đổi được.
     * [removeBackground] false khi thumbnail gốc đục toàn
     * khung (video không alpha): giữ nguyên đục, không flood
     * xóa nhầm nền thật.
     */
    fun convert(
        context: Context,
        webmBytes: ByteArray,
        removeBackground: Boolean = true,
    ): Result? {
        if (!isWebm(webmBytes) || webmBytes.size > MAX_WEBM_BYTES) {
            return null
        }
        val startedAt = System.nanoTime()
        fun overDeadline(): Boolean =
            (System.nanoTime() - startedAt) / 1_000_000 >
                MAX_CONVERT_MS
        var temp: File? = null
        val retriever = MediaMetadataRetriever()
        return try {
            temp = File.createTempFile(
                "tg-webm-", ".webm", context.cacheDir,
            )
            temp.writeBytes(webmBytes)
            retriever.setDataSource(temp.absolutePath)
            val srcW = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH,
            )?.toIntOrNull() ?: return null
            val srcH = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT,
            )?.toIntOrNull() ?: return null
            if (srcW <= 0 || srcH <= 0) return null
            val metadataMs = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_DURATION,
            )?.toLongOrNull() ?: 0L
            // Xoay 90/270 (video quay dọc) thì hoán đổi cạnh đích.
            val rotation = retriever.extractMetadata(
                MediaMetadataRetriever
                    .METADATA_KEY_VIDEO_ROTATION,
            )?.toIntOrNull() ?: 0
            val effW = if (rotation == 90 || rotation == 270) {
                srcH
            } else {
                srcW
            }
            val effH = if (rotation == 90 || rotation == 270) {
                srcW
            } else {
                srcH
            }

            // Dò frame nhỏ 64px lấy hash: rẻ hơn frame đầy và
            // đủ phân biệt frame đổi/đứng yên/hết video.
            val probeScale = min(
                1f, PROBE_MAX_PX.toFloat() / max(effW, effH),
            )
            val probeW = max(1, (effW * probeScale).roundToInt())
            val probeH = max(1, (effH * probeScale).roundToInt())
            val probeCache = HashMap<Long, Int?>()
            fun probeHash(timeMs: Long): Int? {
                if (probeCache.containsKey(timeMs)) {
                    return probeCache[timeMs]
                }
                val pixels = framePixels(
                    retriever, timeMs * 1000, probeW, probeH,
                )
                val hash = pixels?.contentHashCode()
                probeCache[timeMs] = hash
                return hash
            }

            val discovered = discoverDurationMs(
                metadataMs, ::probeHash, ::overDeadline,
            ) ?: return null
            val plan = TelegramStickerLogic.videoPlan(
                discovered.first,
            ) ?: return null
            val truncated = plan.truncated || discovered.second

            // Không phóng to quá nguồn: video nhỏ giữ cỡ thật,
            // GIF nhẹ và nét hơn upscale mờ.
            val scale = min(
                1f, plan.maxPx.toFloat() / max(effW, effH),
            )
            val width = max(1, (effW * scale).roundToInt())
            val height = max(1, (effH * scale).roundToInt())

            val frames = ArrayList<AnimatedGifResizer.FrameInput>(
                plan.frameCount,
            )
            var previousHash: Int? = null
            var identicalRun = 0
            var pendingDelay = 0
            for (i in 0 until plan.frameCount) {
                if (overDeadline()) return null
                // Lấy giữa khoảng frame để tránh frame đen đầu/
                // cuối và trùng frame biên khi seek.
                val timeUs = plan.durationMs * 1000L *
                    (2L * i + 1) / (2L * plan.frameCount)
                val pixels = framePixels(
                    retriever, timeUs, width, height,
                )
                if (pixels == null) {
                    // Seek không ra frame: dồn delay vào frame
                    // trước để tổng thời lượng không hụt.
                    pendingDelay += plan.delayMs
                    continue
                }
                val hash = pixels.contentHashCode()
                if (hash == previousHash) {
                    identicalRun++
                    // Giữ tối đa 2 bản trùng thêm của frame
                    // đứng yên thật, phần thừa gộp delay
                    // vào frame giữ cuối: GIF không đơ nhiều
                    // frame mà tổng thời lượng vẫn đúng.
                    if (identicalRun > 2 && frames.isNotEmpty()) {
                        val last = frames.last()
                        frames[frames.lastIndex] =
                            AnimatedGifResizer.FrameInput(
                                last.pixels,
                                last.delayMs + plan.delayMs +
                                    pendingDelay,
                            )
                        pendingDelay = 0
                        continue
                    }
                } else {
                    identicalRun = 0
                    previousHash = hash
                }
                frames.add(
                    AnimatedGifResizer.FrameInput(
                        pixels, plan.delayMs + pendingDelay,
                    ),
                )
                pendingDelay = 0
            }
            if (frames.size < 2) return null
            val encoded = AnimatedGifResizer.encodeFrames(
                frames, width, height,
                targetMaxPx = plan.maxPx,
                removeBackground = removeBackground,
            ) ?: return null
            // encodeFrames đã ép trần byte; kiểm lại để không
            // bao giờ trả bản vượt trần ra ngoài.
            if (encoded.bytes.size >
                AnimatedGifResizer.MAX_OUTPUT_BYTES
            ) {
                return null
            }
            Result(
                bytes = encoded.bytes,
                sourceDurationMs = discovered.first,
                sampledDurationMs =
                    encoded.delaysMs.sum().toLong(),
                truncated = truncated,
                frameCount = encoded.frameCount,
                width = encoded.width,
                height = encoded.height,
            )
        } catch (e: Throwable) {
            // Retriever ném RuntimeException với file lạ/máy
            // thiếu codec VP9: coi như không đổi được.
            null
        } finally {
            try {
                retriever.release()
            } catch (e: Throwable) {
                // Giải phóng lỗi không đổi kết quả.
            }
            temp?.delete()
        }
    }

    /**
     * Thời lượng thật (ms) + cờ còn đổi ở trần 20s.
     * Metadata tin được (đuôi đã đứng yên) thì dùng metadata;
     * còn lại dò mốc thưa tới trần + dò nhị phân điểm hết.
     * null khi không thấy frame nào đổi (tĩnh hẳn/hỏng).
     */
    private fun discoverDurationMs(
        metadataMs: Long,
        probeHash: (Long) -> Int?,
        overDeadline: () -> Boolean,
    ): Pair<Long, Boolean>? {
        if (metadataMs in 200..
            TelegramStickerLogic.MAX_VIDEO_DURATION_MS
        ) {
            val before = probeHash(max(0, metadataMs - 100))
            val after = probeHash(metadataMs + 400)
            val wellAfter = probeHash(
                min(
                    TelegramStickerLogic.MAX_VIDEO_DURATION_MS,
                    metadataMs + 4_000,
                ),
            )
            if (TelegramStickerLogic.metadataTrustworthy(
                    metadataMs, before, after, wellAfter,
                )
            ) {
                return metadataMs to false
            }
        }
        // Metadata dài hơn trần cũng dò: metadata sai lớn hơn
        // thật (nói 60s, thật 3s) không bị cắt/báo truncated
        // oan; còn đổi ở mốc trần mới là dài hơn trần thật.
        val probes = ArrayList<Pair<Long, Int?>>()
        for (time in TelegramStickerLogic.probeTimesMs()) {
            if (overDeadline()) return null
            probes.add(time to probeHash(time))
        }
        val analysis = TelegramStickerLogic.analyzeProbes(probes)
            ?: return null
        if (analysis.stillChangingAtCap) {
            return TelegramStickerLogic.MAX_VIDEO_DURATION_MS to
                true
        }
        // Dò nhị phân điểm hết trong (searchLo, settled]:
        // frame hash bằng frame cuối hoặc null là đã qua hết.
        var lo = analysis.searchLoMs
        var hi = analysis.settledMs
        repeat(6) {
            if (hi - lo <= 40 || overDeadline()) return@repeat
            val mid = (lo + hi) / 2
            val hash = probeHash(mid)
            if (hash == null || hash == analysis.finalHash) {
                hi = mid
            } else {
                lo = mid
            }
        }
        // hi xấp xỉ điểm hết; video rất ngắn vẫn lấy tối
        // thiểu mốc đầu tiên còn đổi được.
        return max(hi, 100) to false
    }

    /** Pixel ARGB của frame tại [timeUs], null khi không có. */
    private fun framePixels(
        retriever: MediaMetadataRetriever,
        timeUs: Long,
        width: Int,
        height: Int,
    ): IntArray? {
        val bitmap = frameAt(retriever, timeUs, width, height)
            ?: return null
        return try {
            val pixels = IntArray(width * height)
            if (bitmap.width == width && bitmap.height == height) {
                bitmap.getPixels(
                    pixels, 0, width, 0, 0, width, height,
                )
            } else {
                val scaled = Bitmap.createScaledBitmap(
                    bitmap, width, height, true,
                )
                try {
                    scaled.getPixels(
                        pixels, 0, width, 0, 0, width, height,
                    )
                } finally {
                    if (scaled !== bitmap) scaled.recycle()
                }
            }
            pixels
        } catch (e: Throwable) {
            null
        } finally {
            bitmap.recycle()
        }
    }

    private fun frameAt(
        retriever: MediaMetadataRetriever,
        timeUs: Long,
        width: Int,
        height: Int,
    ): Bitmap? {
        // OPTION_CLOSEST lấy đúng frame theo thời gian (chậm
        // hơn nhưng không nhảy về keyframe làm sai chuyển
        // động); bản scaled có từ API 27, máy cũ lấy frame
        // gốc rồi scale ở nơi gọi.
        return try {
            if (Build.VERSION.SDK_INT >= 27) {
                retriever.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST,
                    width, height,
                )
            } else {
                retriever.getFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST,
                )
            }
        } catch (e: Throwable) {
            null
        }
    }
}
