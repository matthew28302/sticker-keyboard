package com.meowlish.stickerkeyboard.stickers

import android.graphics.Bitmap
import android.graphics.Canvas
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieDrawable
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Đổi sticker động Telegram .tgs (Lottie nén gzip) thành GIF
 * trong suốt lặp vô hạn ngay trong app (v7.5), để panel/gửi
 * sticker dùng chung đường GIF động sẵn có thay vì lưu file
 * .tgs mà không app nào ngoài Telegram mở được.
 *
 * Render bằng Lottie (thư viện chính thức Airbnb): giải nén
 * JSON (trần 4 MB chống zip-bomb), lấy mẫu ~20 fps, tối đa
 * 90 frame, cạnh dài 256px, vẽ từng frame lên bitmap ARGB
 * trong suốt rồi encode bằng [AnimatedGifResizer.encodeFrames]
 * (cùng pipeline GIF gửi đi: giữ alpha, loop vô hạn).
 * Mọi lỗi/trần đều trả null để nơi gọi fallback ảnh xem trước
 * tĩnh, không làm hỏng cả bộ.
 */
object TgsToGif {

    private const val MAX_TGS_BYTES = 2 * 1024 * 1024
    private const val MAX_JSON_BYTES = 4 * 1024 * 1024
    private const val TARGET_FPS = 20f
    private const val MAX_FRAMES = 90
    private const val RENDER_MAX_PX = 256

    /** true nếu byte đầu là gzip (định dạng .tgs). */
    fun isTgs(bytes: ByteArray): Boolean =
        bytes.size >= 3 &&
            bytes[0].toInt() and 0xFF == 0x1F &&
            bytes[1].toInt() and 0xFF == 0x8B

    /** .tgs -> GIF bytes, null khi không đổi được. */
    fun convert(tgsBytes: ByteArray): ByteArray? {
        if (!isTgs(tgsBytes) || tgsBytes.size > MAX_TGS_BYTES) {
            return null
        }
        return try {
            val json = gunzip(tgsBytes) ?: return null
            val composition = LottieCompositionFactory
                .fromJsonStringSync(json, null).value ?: return null
            val bounds = composition.bounds
            val srcW = max(1, bounds.width())
            val srcH = max(1, bounds.height())
            val scale = RENDER_MAX_PX.toFloat() / max(srcW, srcH)
            val width = max(1, (srcW * scale).roundToInt())
            val height = max(1, (srcH * scale).roundToInt())
            val frameRate = composition.frameRate
                .takeIf { it > 0f } ?: 60f
            val durationFrames = composition.durationFrames
            if (durationFrames < 2f) return null
            // Lấy mẫu đều về ~20 fps, trần MAX_FRAMES frame.
            val wanted = min(
                MAX_FRAMES,
                max(
                    2,
                    (durationFrames / frameRate * TARGET_FPS)
                        .roundToInt(),
                ),
            )
            val delayMs = max(
                20,
                (1000f * durationFrames / frameRate / wanted)
                    .roundToInt(),
            )
            val drawable = LottieDrawable().apply {
                setComposition(composition)
                setBounds(0, 0, width, height)
            }
            val frames = ArrayList<AnimatedGifResizer.FrameInput>(
                wanted,
            )
            val bitmap = Bitmap.createBitmap(
                width, height, Bitmap.Config.ARGB_8888,
            )
            try {
                val canvas = Canvas(bitmap)
                for (i in 0 until wanted) {
                    bitmap.eraseColor(0)
                    // Frame đầu của Lottie có thể trống hẳn ở
                    // một số bộ; encodeFrames tự xoay frame đầu
                    // trống xuống cuối như đường WebP động.
                    drawable.frame = (
                        composition.startFrame +
                            durationFrames * i / wanted
                        ).roundToInt()
                    drawable.draw(canvas)
                    val pixels = IntArray(width * height)
                    bitmap.getPixels(
                        pixels, 0, width, 0, 0, width, height,
                    )
                    frames.add(
                        AnimatedGifResizer.FrameInput(
                            pixels, delayMs,
                        ),
                    )
                }
            } finally {
                bitmap.recycle()
            }
            AnimatedGifResizer.encodeFrames(
                frames, width, height,
                targetMaxPx = RENDER_MAX_PX,
            )?.bytes
        } catch (e: Throwable) {
            // Lottie ném ngoại lệ với JSON lạ/asset ngoài: coi
            // như không đổi được, nơi gọi dùng ảnh tĩnh dự phòng.
            null
        }
    }

    /** Giải nén gzip có trần byte xuất. */
    private fun gunzip(bytes: ByteArray): String? {
        val out = ByteArrayOutputStream()
        GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                total += n
                if (total > MAX_JSON_BYTES) return null
                out.write(buffer, 0, n)
            }
        }
        if (out.size() == 0) return null
        return out.toString(Charsets.UTF_8.name())
    }
}
