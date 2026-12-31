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
 * bị ăn, loop vô hạn, cạnh dài [RENDER_MAX_PX]. Sticker video
 * đục toàn khung (meme full-bleed) biên không đồng nhất nên
 * giữ nguyên đục, đúng gốc. Alpha mềm ở mép chủ thể có thể
 * kém hơn file gốc Telegram; giới hạn này ghi rõ, không hứa
 * ngang native libvpx.
 *
 * Mọi lỗi (máy không giải mã VP9, file hỏng, frame ít hơn 2,
 * quá trần) trả null để nơi gọi dùng ảnh xem trước tĩnh đã
 * chuẩn hoá và đếm riêng, không làm hỏng cả bộ.
 */
object WebmToGif {

    private const val MAX_WEBM_BYTES = 8 * 1024 * 1024
    private const val TARGET_FPS = 15f
    private const val MAX_FRAMES = 60
    private const val RENDER_MAX_PX = 256

    /** true nếu byte đầu là EBML header của WebM. */
    fun isWebm(bytes: ByteArray): Boolean =
        TelegramStickerLogic.classify(bytes) ==
            TelegramStickerLogic.SourceKind.WEBM

    /**
     * .webm -> GIF bytes, null khi không đổi được.
     * [removeBackground] false khi thumbnail gốc đục toàn
     * khung (video không alpha): giữ nguyên đục, không flood
     * xóa nhầm nền thật.
     */
    fun convert(
        context: Context,
        webmBytes: ByteArray,
        removeBackground: Boolean = true,
    ): ByteArray? {
        if (!isWebm(webmBytes) || webmBytes.size > MAX_WEBM_BYTES) {
            return null
        }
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
            // Duration metadata của WebM Telegram không đáng
            // tin tuyệt đối: đo thật Webp_25CAT có file N/A
            // và file ghi 0,01 giây. Thiếu/sai thì dò frame
            // theo mốc cố định ở dưới thay vì bỏ cuộc.
            val durationMs = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_DURATION,
            )?.toLongOrNull() ?: 0L
            if (srcW <= 0 || srcH <= 0) return null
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
            val scale = RENDER_MAX_PX.toFloat() / max(effW, effH)
            val width = max(1, (effW * scale).roundToInt())
            val height = max(1, (effH * scale).roundToInt())
            val probeMode = durationMs < 200
            val wanted = if (probeMode) {
                // Dò mỗi 100ms tới trần sticker video 3 giây
                // của Telegram, dừng sớm khi frame đứng yên.
                30
            } else {
                min(
                    MAX_FRAMES,
                    max(
                        2,
                        (durationMs / 1000f * TARGET_FPS)
                            .roundToInt(),
                    ),
                )
            }
            val delayMs = if (probeMode) {
                100
            } else {
                max(
                    20,
                    (durationMs.toFloat() / wanted).roundToInt(),
                )
            }
            val frames = ArrayList<AnimatedGifResizer.FrameInput>(
                wanted,
            )
            var previousHash = 0
            var identicalRun = 0
            for (i in 0 until wanted) {
                // Lấy giữa khoảng frame để tránh frame đen đầu/
                // cuối và trùng frame biên khi seek.
                val timeUs = if (probeMode) {
                    i * 100_000L + 50_000L
                } else {
                    durationMs * 1000L * (2L * i + 1) /
                        (2L * wanted)
                }
                val bitmap = frameAt(
                    retriever, timeUs, width, height,
                ) ?: continue
                try {
                    val pixels = IntArray(width * height)
                    if (bitmap.width == width &&
                        bitmap.height == height
                    ) {
                        bitmap.getPixels(
                            pixels, 0, width, 0, 0, width, height,
                        )
                    } else {
                        val scaled = Bitmap.createScaledBitmap(
                            bitmap, width, height, true,
                        )
                        try {
                            scaled.getPixels(
                                pixels, 0, width, 0, 0,
                                width, height,
                            )
                        } finally {
                            if (scaled !== bitmap) scaled.recycle()
                        }
                    }
                    // Bỏ frame trùng hệt liên tiếp dài (seek
                    // không qua được frame mới): giữ tối đa 2
                    // bản để không thành GIF đơ nhiều frame.
                    val hash = pixels.contentHashCode()
                    if (hash == previousHash) {
                        identicalRun++
                        // Dò duration: frame đứng yên 4 mốc
                        // liên tiếp là hết video (seek quá cuối
                        // trả frame cuối), dừng để không kéo
                        // dài GIF bằng frame đơ.
                        if (probeMode && identicalRun >= 4 &&
                            frames.size >= 2
                        ) {
                            break
                        }
                        if (identicalRun > 2) continue
                    } else {
                        identicalRun = 0
                        previousHash = hash
                    }
                    frames.add(
                        AnimatedGifResizer.FrameInput(
                            pixels, delayMs,
                        ),
                    )
                } finally {
                    bitmap.recycle()
                }
            }
            if (frames.size < 2) return null
            AnimatedGifResizer.encodeFrames(
                frames, width, height,
                targetMaxPx = RENDER_MAX_PX,
                removeBackground = removeBackground,
            )?.bytes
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
