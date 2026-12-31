package com.meowlish.stickerkeyboard.stickers

import java.io.ByteArrayOutputStream
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Thu nhỏ GIF động về dáng sticker nhỏ gọn khi gửi (v3.4).
 *
 * Nguyên nhân lỗi user báo (Telegram PC + điện thoại): GIF import
 * 512x512/384x384 nền trong suốt thật nhưng gửi nguyên file vì trần
 * cũ chỉ là cạnh dài <=512. Telegram/Zalo xếp GIF vào loại
 * animation/ảnh media chứ không phải sticker: bong bóng phóng theo
 * chiều ngang pixel (512px chiếm gần hết màn hình điện thoại), alpha
 * bị bệt thành nền trắng (điện thoại) / đen (PC). Sticker tĩnh WebP
 * 384 và sticker Telegram gốc 512 hiển thị nhỏ gọn vì được xếp loại
 * sticker, không phải vì số pixel nhỏ hơn. Vì vậy GIF gửi đi phải
 * thu cạnh dài về [DEFAULT_TARGET_MAX_PX] (240, mốc GIF compact;
 * KLIPY tiny ~220 đã được user chốt là nhỏ như sticker) thì bong
 * bóng animation mới tương đương sticker gốc trên cả PC lẫn điện
 * thoại. File đầu ra giữ alpha thật (chỉ số trong suốt) để app nào
 * tôn trọng alpha GIF đều hiện không nền; riêng Telegram vẫn có thể
 * bệt alpha của GIF thành trắng/đen phía Telegram (giới hạn nền
 * tảng: sticker động native Telegram là TGS/WebM, WebP động vào
 * Telegram/Messenger chỉ hiện một khung nên không đổi sang WebP).
 *
 * Xử lý thuần Kotlin, chạy ở luồng nền + cache ở Service:
 * - Decode LZW đầy đủ: palette toàn cục/cục bộ, trong suốt theo
 *   frame, interlace, disposal 0/1/2/3, delay từng frame, loop
 *   NETSCAPE2.0 (0 = vô hạn, n = hữu hạn, không extension = 1 lần).
 * - GIF nguồn nền đục (kiểu ảnh tải từ Pinterest): màu nền được
 *   chốt theo ĐA SỐ frame đục (biên đồng nhất >=85%, hoặc >=72%
 *   nhất quán khi nhân vật chạm biên phủ phần còn lại), nhớ màu
 *   đã chốt rồi flood-fill MỌI frame bằng màu đó qua vùng nối
 *   thông với biên, không đòi lại biên đồng nhất từng frame
 *   (R1: nhân vật chạm biên frame sau phủ ~15,7% biên từng làm
 *   nền trắng quay lại một frame, nháy nền). Nền đổi màu giữa
 *   chừng thì mỗi cụm màu được chốt riêng; frame đầu trong suốt
 *   frame sau đục quyết theo đa số frame đục. Đa số frame nền
 *   không đồng nhất (gradient/split) thì giữ nguyên đục nhất
 *   quán, không tách lẻ một frame, không đoán bừa.
 * - Sửa thân sáng bị ăn thành lỗ trong suốt kín (v3.5,
 *   StickerAlphaRepair): GIF nguồn/KLIPY thân trắng bị crawl
 *   tách nền ăn mất, hoặc flood tách nền đục ở đây lọt qua
 *   khe hở viền ăn thân, đều lấp lại màu sáng mọi frame —
 *   kể cả GIF đã <=240 (không còn giữ nguyên byte gốc khi
 *   phải sửa) và frame sau tách nền (closing bịt khe viền).
 *   Lỗ trong suốt chủ ý (donut/khe tay) không đủ bằng chứng
 *   sandwich viền tối + quầng trắng nên giữ nguyên.
 * - Scale area-average trên RGBA premultiplied: viền không dính
 *   quầng trắng/đen, alpha ngưỡng 128 thành trong suốt 1-bit của GIF.
 * - Quantize median-cut toàn cục mọi frame (255 màu + 1 trong suốt),
 *   vượt trần byte thì giảm màu rồi thu cạnh/fps tới dưới trần
 *   (không được thì null cho fallback rõ); encode LZW, frame đầy canvas,
 *   frame đầy canvas disposal 2 (delta/disposal 1 gây ghost
 *   pixel đục->trong suốt, tester B1). Giữ frame/delay/loop.
 * - Đã nhỏ (<= đích) và không tách được nền (trong suốt thật
 *   hoặc nền gradient không đồng nhất): trả nguyên byte gốc,
 *   không re-encode phình file/giảm nét. File hỏng/quá khổ bộ nhớ: trả null để
 *   Service fallback rõ ràng, không gửi bản to trong im lặng.
 */
object AnimatedGifResizer {

    /** Cạnh dài đích của GIF gửi đi (bong bóng animation nhỏ gọn). */
    const val DEFAULT_TARGET_MAX_PX = 240

    /** Trần mềm dung lượng GIF đầu ra; vượt thì giảm màu. */
    const val MAX_OUTPUT_BYTES = 800_000

    private const val MAX_INPUT_BYTES = 16 * 1024 * 1024
    private const val MAX_CANVAS_PIXELS = 4_194_304
    /** Trần frame GIỮ LẠI sau subsample (v4.2): GIF >200 frame
     *  trước đây trả null -> Service hạ tĩnh PNG đơ; nay lấy mẫu
     *  đều, gộp delay, vẫn động. */
    private const val MAX_FRAMES = 160
    private const val MAX_SOURCE_FRAMES = 4000
    private const val MAX_SCALED_PIXELS = 20_000_000L
    private const val MAX_DECODED_PIXELS = 32_000_000L
    private const val ALPHA_THRESHOLD = 128

    data class Result(
        val bytes: ByteArray,
        val width: Int,
        val height: Int,
        val frameCount: Int,
        /** null = không có NETSCAPE (chạy 1 lần); 0 = lặp vô hạn. */
        val loopCount: Int?,
        val delaysMs: List<Int>,
        /** Tỉ lệ pixel trong suốt frame đầu của bản đầu ra. */
        val transparentFraction: Double,
        val backgroundRemoved: Boolean,
        /** true khi đã lấp lỗ thân sáng bị ăn (v3.5). */
        val alphaRepaired: Boolean = false,
        val sourceWidth: Int,
        val sourceHeight: Int,
        /** true khi trả nguyên byte gốc (đã nhỏ, không tách nền). */
        val unchanged: Boolean,
    )

    private class Frame(
        val pixels: IntArray,
        var delayMs: Int,
    )

    /** Frame ARGB đã composite cho đường WebP/APNG -> GIF (v4.2). */
    data class FrameInput(
        val pixels: IntArray,
        val delayMs: Int,
    )

    private class Decoded(
        val width: Int,
        val height: Int,
        val frames: List<Frame>,
        val loopCount: Int?,
        val backgroundRemoved: Boolean,
        val alphaRepaired: Boolean,
        /** true khi đã xoay frame đầu trống (v4.2): byte gốc
         *  không còn dùng được, bắt buộc re-encode. */
        val rotatedBlankFirst: Boolean = false,
    )

    /**
     * Thu GIF về cạnh dài <= [targetMaxPx], giữ động/alpha/loop.
     * Trả null khi file không phải GIF động đọc được hoặc quá khổ.
     */
    fun resize(
        bytes: ByteArray,
        targetMaxPx: Int = DEFAULT_TARGET_MAX_PX,
        maxOutputBytes: Int = MAX_OUTPUT_BYTES,
    ): Result? {
        if (bytes.size < 14 || bytes.size > MAX_INPUT_BYTES) return null
        if (targetMaxPx !in 16..1024) return null
        return try {
            val decoded = decode(bytes) ?: return null
            if (decoded.frames.size < 2) return null
            val srcMax = max(decoded.width, decoded.height)
            val firstTransparent = transparentFraction(decoded.frames[0].pixels)
            // v4.2: chỉ giữ nguyên byte gốc khi file gốc đã đúng
            // dáng sticker động: <= đích, trong suốt/thân nguyên,
            // LẶP VÔ HẠN (loop null/hữu hạn phát hết là đơ ở frame
            // cuối), frame đầu không trống (app lấy frame đầu làm
            // poster/thumbnail -> trắng/đơ), delay không 0/10ms
            // (nhiều trình phát kẹp/bỏ frame). Thiếu một điều kiện
            // là re-encode sửa đúng điểm đó, giữ frame còn lại.
            if (srcMax <= targetMaxPx && !decoded.backgroundRemoved &&
                !decoded.alphaRepaired && decoded.loopCount == 0 &&
                !decoded.rotatedBlankFirst &&
                // Vượt trần byte thì không giữ nguyên byte gốc:
                // re-encode thu tiếp tới dưới trần (v7.7 fix).
                bytes.size <= maxOutputBytes &&
                firstTransparent < 0.95 &&
                decoded.frames.all { it.delayMs >= 20 }
            ) {
                // Đã nhỏ gọn, không tách được nền (đã trong suốt,
                // hoặc nền đục gradient không đồng nhất) và thân
                // không bị ăn lỗ: giữ nguyên byte gốc cho nét,
                // re-encode cùng cỡ chỉ phình file và giảm chất
                // lượng, không thêm được trong suốt. GIF <=240
                // thân bị ăn (v3.5) phải re-encode bản đã lấp,
                // không giữ byte gốc đen thân trên nền tối.
                return Result(
                    bytes = bytes,
                    width = decoded.width,
                    height = decoded.height,
                    frameCount = decoded.frames.size,
                    loopCount = decoded.loopCount,
                    delaysMs = decoded.frames.map { it.delayMs },
                    transparentFraction = firstTransparent,
                    backgroundRemoved = false,
                    sourceWidth = decoded.width,
                    sourceHeight = decoded.height,
                    unchanged = true,
                )
            }
            encodeDecoded(decoded, targetMaxPx, maxOutputBytes)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Encode frame ARGB đã composite (WebP động/APNG decode ở
     * Service, v4.2) thành GIF sticker <= [targetMaxPx]: cùng
     * pipeline tách nền đục + sửa thân + xoay frame đầu trống +
     * scale premultiplied + loop vô hạn như GIF nguồn, để
     * Telegram/Messenger/Zalo (WebP động chỉ hiện 1 khung) vẫn
     * thấy chuyển động thay vì ảnh tĩnh to nền trắng/đen.
     */
    fun encodeFrames(
        frames: List<FrameInput>,
        width: Int,
        height: Int,
        targetMaxPx: Int = DEFAULT_TARGET_MAX_PX,
        maxOutputBytes: Int = MAX_OUTPUT_BYTES,
        // v7.7 WebM Telegram: thumbnail gốc đục toàn khung
        // (video meme full-bleed, không alpha_mode) thì cấm
        // tách nền, tránh flood xóa nhầm nền đen thật của
        // sticker đục. Mặc định true giữ nguyên mọi đường cũ.
        removeBackground: Boolean = true,
    ): Result? {
        if (frames.size < 2 || width <= 0 || height <= 0 ||
            width.toLong() * height > MAX_CANVAS_PIXELS ||
            targetMaxPx !in 16..1024
        ) {
            return null
        }
        return try {
            // Subsample đều khi quá nhiều frame, gộp delay.
            val stride = max(
                1,
                (frames.size + MAX_FRAMES - 1) / MAX_FRAMES,
            )
            val kept = ArrayList<Frame>()
            var index = 0
            while (index < frames.size) {
                var delay = 0
                for (j in index until min(frames.size, index + stride)) {
                    delay += frames[j].delayMs
                }
                val src = frames[index]
                if (src.pixels.size != width * height) return null
                kept.add(Frame(src.pixels.copyOf(), delay))
                index += stride
            }
            if (kept.size < 2) return null
            val decoded = finishDecoded(
                width, height, kept, 0, removeBackground,
            ) ?: return null
            encodeDecoded(decoded, targetMaxPx, maxOutputBytes)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Scale + quantize + encode bản đã decode; loop luôn vô hạn.
     *
     * Trần byte là trần cứng (v7.7 fix, tester đo GIF WebM
     * 1,17MB vượt MAX_OUTPUT_BYTES 800k vẫn bị trả ra): giảm
     * màu 255->160->96 trước như cũ, còn vượt thì thu tiếp
     * cạnh + fps (subsample gộp delay, giữ tổng thời lượng)
     * + màu theo thang dưới, nhảy thẳng tới nấc dự đoán đủ
     * nhỏ theo tỉ lệ vượt để không encode thừa nhiều vòng.
     * Thu tới nấc cuối vẫn vượt thì trả null cho nơi gọi
     * fallback rõ (ảnh tĩnh dự phòng đếm riêng / gửi gốc),
     * không âm thầm trả bản vượt trần.
     */
    private fun encodeDecoded(
        decoded: Decoded,
        targetMaxPx: Int,
        maxOutputBytes: Int,
    ): Result? {
        val srcMax = max(decoded.width, decoded.height)
        val baseScale = min(1.0, targetMaxPx.toDouble() / srcMax)
        val baseW = max(
            1, Math.round(decoded.width * baseScale).toInt(),
        )
        val baseH = max(
            1, Math.round(decoded.height * baseScale).toInt(),
        )

        // Một nấc encode: hệ số cạnh so với đích, stride fps,
        // số màu tối đa.
        data class Attempt(
            val sizeFactor: Double,
            val stride: Int,
            val maxColors: Int,
        )

        fun attemptFrames(
            attempt: Attempt,
        ): Triple<List<Frame>, Int, Int>? {
            // Sàn cạnh 48px (trừ nguồn đã nhỏ hơn) để sticker
            // còn nhận ra được; stride kẹp giữ >=8 frame.
            val dstW = min(
                baseW,
                max(
                    min(48, baseW),
                    Math.round(baseW * attempt.sizeFactor).toInt(),
                ),
            )
            val dstH = min(
                baseH,
                max(
                    min(48, baseH),
                    Math.round(baseH * attempt.sizeFactor).toInt(),
                ),
            )
            val stride = min(
                attempt.stride,
                max(1, decoded.frames.size / 8),
            )
            val keptCount =
                (decoded.frames.size + stride - 1) / stride
            if (dstW.toLong() * dstH * keptCount >
                MAX_SCALED_PIXELS
            ) {
                return null
            }
            val frames = ArrayList<Frame>(keptCount)
            var index = 0
            while (index < decoded.frames.size) {
                var delay = 0
                for (j in index until
                    min(decoded.frames.size, index + stride)) {
                    delay += decoded.frames[j].delayMs
                }
                frames.add(
                    Frame(
                        scaleFrame(
                            decoded.frames[index].pixels,
                            decoded.width, decoded.height,
                            dstW, dstH,
                        ),
                        max(20, delay),
                    ),
                )
                index += stride
            }
            if (frames.size < 2) return null
            return Triple(frames, dstW, dstH)
        }

        fun runAttempt(
            attempt: Attempt,
        ): Pair<ByteArray, Triple<List<Frame>, Int, Int>>? {
            val built = attemptFrames(attempt) ?: return null
            val encoded = encode(
                built.first, built.second, built.third, 0,
                attempt.maxColors,
            )
            return encoded to built
        }

        fun resultOf(
            encoded: ByteArray,
            built: Triple<List<Frame>, Int, Int>,
        ): Result = Result(
            bytes = encoded,
            width = built.second,
            height = built.third,
            frameCount = built.first.size,
            loopCount = 0,
            delaysMs = built.first.map { it.delayMs },
            transparentFraction =
                transparentFraction(built.first[0].pixels),
            backgroundRemoved = decoded.backgroundRemoved,
            alphaRepaired = decoded.alphaRepaired,
            sourceWidth = decoded.width,
            sourceHeight = decoded.height,
            unchanged = false,
        )

        // Nấc 1: giữ nguyên cỡ/fps, chỉ giảm màu như bản cũ.
        var bestSize = Int.MAX_VALUE
        for (maxColors in intArrayOf(255, 160, 96)) {
            // Nấc đầy quá khổ bộ nhớ thì bỏ qua, thang thu
            // nhỏ ở dưới vẫn cứu được thay vì null hẳn.
            val (encoded, built) =
                runAttempt(Attempt(1.0, 1, maxColors))
                    ?: break
            bestSize = min(bestSize, encoded.size)
            if (encoded.size <= maxOutputBytes) {
                return resultOf(encoded, built)
            }
        }
        if (bestSize == Int.MAX_VALUE) {
            bestSize = maxOutputBytes * 4
        }
        // Nấc 2: thu cạnh/fps/màu. Dự đoán dung lượng tỉ lệ
        // diện tích/stride, màu ảnh hưởng yếu hơn (hệ số
        // 0,7+0,3*màu/96); nhảy tới nấc đầu dự đoán vừa trần.
        val ladder = listOf(
            Attempt(0.85, 1, 96),
            Attempt(0.75, 1, 64),
            Attempt(0.65, 2, 64),
            Attempt(0.55, 2, 48),
            Attempt(0.45, 3, 48),
            Attempt(0.35, 4, 32),
            Attempt(0.25, 6, 32),
        )
        val needed = maxOutputBytes.toDouble() / bestSize
        fun predicted(attempt: Attempt): Double {
            val stride = min(
                attempt.stride,
                max(1, decoded.frames.size / 8),
            )
            return attempt.sizeFactor * attempt.sizeFactor /
                stride * (0.7 + 0.3 * attempt.maxColors / 96.0)
        }
        var startIndex = ladder.indexOfFirst {
            predicted(it) <= needed
        }
        if (startIndex < 0) startIndex = ladder.lastIndex
        for (i in startIndex until ladder.size) {
            val (encoded, built) = runAttempt(ladder[i])
                ?: continue
            if (encoded.size <= maxOutputBytes) {
                return resultOf(encoded, built)
            }
        }
        // Thu hết thang vẫn vượt trần: null để fallback rõ.
        return null
    }

    private fun transparentFraction(pixels: IntArray): Double {
        if (pixels.isEmpty()) return 0.0
        var count = 0
        for (p in pixels) {
            if ((p ushr 24) < ALPHA_THRESHOLD) count++
        }
        return count.toDouble() / pixels.size
    }

    // ---------------- Decode ----------------

    private class Reader(val bytes: ByteArray) {
        var pos = 0
        fun u8(): Int {
            if (pos >= bytes.size) throw IllegalArgumentException("eof")
            return bytes[pos++].toInt() and 0xFF
        }
        fun u16(): Int = u8() or (u8() shl 8)
        fun skip(n: Int) {
            if (n < 0 || pos + n > bytes.size) {
                throw IllegalArgumentException("eof")
            }
            pos += n
        }
        fun subBlocks(): ByteArray {
            val out = ByteArrayOutputStream()
            while (true) {
                val size = u8()
                if (size == 0) break
                if (pos + size > bytes.size) {
                    throw IllegalArgumentException("eof")
                }
                out.write(bytes, pos, size)
                pos += size
            }
            return out.toByteArray()
        }
        fun skipSubBlocks() {
            while (true) {
                val size = u8()
                if (size == 0) break
                skip(size)
            }
        }
    }

    private fun readPalette(reader: Reader, colorCount: Int): IntArray {
        val palette = IntArray(colorCount)
        for (i in 0 until colorCount) {
            val r = reader.u8()
            val g = reader.u8()
            val b = reader.u8()
            palette[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return palette
    }

    private fun decode(bytes: ByteArray): Decoded? {
        val reader = Reader(bytes)
        val header = String(bytes, 0, 6, Charsets.US_ASCII)
        if (header != "GIF87a" && header != "GIF89a") return null
        reader.pos = 6
        val width = reader.u16()
        val height = reader.u16()
        if (width <= 0 || height <= 0 ||
            width.toLong() * height > MAX_CANVAS_PIXELS
        ) {
            return null
        }
        val packed = reader.u8()
        reader.u8() // background color index
        reader.u8() // aspect ratio
        var globalPalette: IntArray? = null
        if (packed and 0x80 != 0) {
            globalPalette = readPalette(reader, 1 shl ((packed and 0x07) + 1))
        }

        // v4.2 subsample: đếm frame trước (quét block nhẹ) để
        // GIF nhiều frame/canvas lớn vẫn giữ được bản động thay
        // vì null -> hạ tĩnh. Stride giữ <=MAX_FRAMES frame và
        // tổng pixel decode trong trần bộ nhớ.
        val sourceFrames = countSourceFrames(bytes)
        if (sourceFrames > MAX_SOURCE_FRAMES) return null
        var stride = max(
            1,
            (sourceFrames + MAX_FRAMES - 1) / MAX_FRAMES,
        )
        while (stride < sourceFrames &&
            (sourceFrames / stride).toLong() * width * height >
            MAX_DECODED_PIXELS
        ) {
            stride++
        }
        var sourceFrameIndex = 0

        val canvas = IntArray(width * height)
        val frames = ArrayList<Frame>()
        var loopCount: Int? = null
        var delayMs = 100
        var disposal = 0
        var transparentIndex = -1
        var previousCanvas: IntArray? = null

        while (reader.pos < bytes.size) {
            when (reader.u8()) {
                0x3B -> return finishDecoded(
                    width, height, frames, loopCount,
                )
                0x21 -> {
                    when (reader.u8()) {
                        0xF9 -> {
                            val size = reader.u8()
                            if (size != 4) return null
                            val gcePacked = reader.u8()
                            disposal = (gcePacked shr 2) and 0x07
                            val delayHundredths = reader.u16()
                            // Giữ nguyên timing gốc kể cả delay 0/10ms
                            // (trình phát tự kẹp nếu cần, không tự
                            // nâng 10ms -> 20ms hay 0 -> 100ms).
                            delayMs = delayHundredths * 10
                            val transIdx = reader.u8()
                            transparentIndex =
                                if (gcePacked and 0x01 != 0) transIdx else -1
                            if (reader.u8() != 0) return null
                        }
                        0xFF -> {
                            val appSize = reader.u8()
                            if (reader.pos + appSize > bytes.size) return null
                            val app = String(
                                bytes, reader.pos, appSize,
                                Charsets.US_ASCII,
                            )
                            reader.skip(appSize)
                            val data = reader.subBlocks()
                            if ((app.startsWith("NETSCAPE") ||
                                    app.startsWith("ANIMEXTS")) &&
                                data.size >= 3 && data[0].toInt() == 1
                            ) {
                                loopCount = (data[1].toInt() and 0xFF) or
                                    ((data[2].toInt() and 0xFF) shl 8)
                            }
                        }
                        else -> reader.skipSubBlocks()
                    }
                }
                0x2C -> {
                    if (sourceFrameIndex >= MAX_SOURCE_FRAMES) {
                        return null
                    }
                    val x = reader.u16()
                    val y = reader.u16()
                    val w = reader.u16()
                    val h = reader.u16()
                    if (w <= 0 || h <= 0 || x + w > width || y + h > height) {
                        return null
                    }
                    val imagePacked = reader.u8()
                    var palette = globalPalette
                    if (imagePacked and 0x80 != 0) {
                        palette = readPalette(
                            reader, 1 shl ((imagePacked and 0x07) + 1),
                        )
                    }
                    if (palette == null) return null
                    val interlaced = imagePacked and 0x40 != 0
                    val minCodeSize = reader.u8()
                    if (minCodeSize !in 2..8) return null
                    val data = reader.subBlocks()
                    val indices = lzwDecode(data, minCodeSize, w * h)
                        ?: return null

                    if (disposal == 3) {
                        previousCanvas = canvas.copyOf()
                    }
                    val rows = rowOrder(h, interlaced)
                    for (row in 0 until h) {
                        val dstY = y + rows[row]
                        for (col in 0 until w) {
                            val idx = indices[row * w + col]
                            if (idx == transparentIndex) continue
                            if (idx !in palette.indices) return null
                            canvas[dstY * width + x + col] = palette[idx]
                        }
                    }
                    // Giữ snapshot thô: quyết định tách nền cần
                    // nhìn mọi frame (đa số frame, nhân vật chạm
                    // biên, nền đổi màu) nên làm ở finishDecoded,
                    // không chốt ở frame đầu như bản cũ (R1).
                    // Subsample (v4.2): chỉ snapshot mỗi stride
                    // frame, delay các frame bị bỏ gộp vào frame
                    // giữ trước đó để tổng thời lượng không đổi.
                    if (sourceFrameIndex % stride == 0) {
                        frames.add(Frame(canvas.copyOf(), delayMs))
                    } else if (frames.isNotEmpty()) {
                        frames.last().delayMs += delayMs
                    }
                    sourceFrameIndex++
                    if (frames.size.toLong() * width * height >
                        MAX_DECODED_PIXELS
                    ) {
                        return null
                    }

                    when (disposal) {
                        2 -> {
                            for (row in 0 until h) {
                                val dstY = y + row
                                for (col in 0 until w) {
                                    canvas[dstY * width + x + col] = 0
                                }
                            }
                        }
                        3 -> {
                            val prev = previousCanvas
                            if (prev != null) {
                                prev.copyInto(canvas)
                            }
                        }
                    }
                    previousCanvas = null
                    disposal = 0
                    transparentIndex = -1
                    delayMs = 100
                }
                else -> return null
            }
        }
        return finishDecoded(width, height, frames, loopCount)
    }

    /** Đếm frame GIF bằng quét block (không decode pixel). */
    private fun countSourceFrames(bytes: ByteArray): Int {
        if (bytes.size < 13) return 0
        var pos = 13
        val packed = bytes[10].toInt() and 0xFF
        if (packed and 0x80 != 0) {
            pos += 3 * (1 shl ((packed and 0x07) + 1))
        }
        fun skipSub(from: Int): Int {
            var p = from
            while (p < bytes.size) {
                val len = bytes[p].toInt() and 0xFF
                p++
                if (len == 0) return p
                p += len
                if (p > bytes.size) return -1
            }
            return -1
        }
        var frames = 0
        while (pos < bytes.size) {
            when (bytes[pos].toInt() and 0xFF) {
                0x3B -> return frames
                0x21 -> {
                    pos = skipSub(pos + 2)
                    if (pos < 0) return frames
                }
                0x2C -> {
                    if (pos + 10 > bytes.size) return frames
                    frames++
                    val imgPacked = bytes[pos + 9].toInt() and 0xFF
                    pos += 10
                    if (imgPacked and 0x80 != 0) {
                        pos += 3 * (1 shl ((imgPacked and 0x07) + 1))
                    }
                    if (pos >= bytes.size) return frames
                    pos++
                    pos = skipSub(pos)
                    if (pos < 0) return frames
                }
                else -> return frames
            }
        }
        return frames
    }

    private fun finishDecoded(
        width: Int,
        height: Int,
        frames: List<Frame>,
        loopCount: Int?,
        removeBackground: Boolean = true,
    ): Decoded? {
        if (frames.isEmpty()) return null
        val (bgProcessed, backgroundRemoved, bgColor) =
            if (removeBackground) {
                removeBackgroundConsistent(frames, width, height)
            } else {
                Triple(frames, false, null)
            }
        // Lấp thân sáng bị ăn mọi frame (v3.5): nguồn đã trong
        // suốt sẵn thì lỗ kín sandwich; vừa tách nền đục thì
        // closing bịt khe hở viền mà flood có thể đã lọt qua
        // ăn thân trắng (lỗ nối biên qua khe hẹp). Sửa trên
        // bản sao pixel, frame không lỗ giữ nguyên mảng gốc.
        val closeRadius = if (backgroundRemoved) {
            max(2, Math.round(0.016 * min(width, height)).toInt())
        } else {
            0
        }
        var alphaRepaired = false
        // Sửa tại chỗ trên mảng frame (v3.9 tốc độ): repair chỉ
        // ghi pixel khi chốt lấp (filled > 0), filled == 0 thì
        // mảng nguyên vẹn nên không cần copyOf mọi frame như cũ.
        val processed = bgProcessed.map { frame ->
            val filled = StickerAlphaRepair.repair(
                frame.pixels, width, height, closeRadius,
                // Màu nền đã chốt: thân cùng màu nền bị flood
                // lọt khe viền ăn thì lấp đúng màu đó.
                if (backgroundRemoved) bgColor else null,
            )
            if (filled > 0) alphaRepaired = true
            frame
        }
        // v4.2 frame đầu trống (>=95% trong suốt, vd
        // nghi_donut-018 frame đầu 100% trống): app đích lấy
        // frame đầu làm poster/thumbnail nên hiện trắng/đơ dù
        // file động. Xoay vòng frame bắt đầu từ frame rõ nhất;
        // thứ tự vòng + delay từng frame giữ nguyên, chỉ điểm
        // bắt đầu vòng lặp đổi.
        val ordered = if (processed.size >= 2 &&
            transparentFraction(processed[0].pixels) >= 0.95
        ) {
            var bestIndex = 0
            var bestFraction = Double.MAX_VALUE
            for (i in processed.indices) {
                val fraction =
                    transparentFraction(processed[i].pixels)
                if (fraction < bestFraction) {
                    bestFraction = fraction
                    bestIndex = i
                }
            }
            if (bestIndex > 0 && bestFraction < 0.95) {
                processed.drop(bestIndex) +
                    processed.take(bestIndex)
            } else {
                processed
            }
        } else {
            processed
        }
        return Decoded(
            width, height, ordered, loopCount,
            backgroundRemoved, alphaRepaired,
            rotatedBlankFirst = ordered !== processed,
        )
    }

    private fun rowOrder(height: Int, interlaced: Boolean): IntArray {
        if (!interlaced) return IntArray(height) { it }
        val order = ArrayList<Int>(height)
        val starts = intArrayOf(0, 4, 2, 1)
        val steps = intArrayOf(8, 8, 4, 2)
        for (pass in 0 until 4) {
            var row = starts[pass]
            while (row < height) {
                order.add(row)
                row += steps[pass]
            }
        }
        return IntArray(height) { order[it] }
    }

    /**
     * Giải mã LZW GIF; trả null khi code hỏng/thiếu pixel.
     * Bảng từ điển dạng prefix/suffix/first trên IntArray cố định
     * (v3.9 tốc độ): bản cũ lưu mỗi mục là IntArray và copy
     * `previous + entry[0]` mỗi code, cấp phát hàng chục nghìn
     * mảng nhỏ mỗi frame. Ngữ nghĩa giữ nguyên từng bước: thứ tự
     * thêm mục, mốc tăng codeSize, ca KwKwK (code == nextCode).
     */
    private fun lzwDecode(
        data: ByteArray,
        minCodeSize: Int,
        expected: Int,
    ): IntArray? {
        val clear = 1 shl minCodeSize
        val eoi = clear + 1
        val out = IntArray(expected)
        var outPos = 0
        var bytePos = 0
        var bitBuffer = 0
        var bitCount = 0

        val prefix = IntArray(4096) { -1 }
        val suffix = IntArray(4096)
        val first = IntArray(4096)
        for (i in 0 until clear) {
            suffix[i] = i
            first[i] = i
        }
        val stack = IntArray(4104)
        var nextCode = clear + 2
        var codeSize = minCodeSize + 1
        var prevCode = -1
        while (outPos < expected) {
            while (bitCount < codeSize) {
                if (bytePos >= data.size) return null
                bitBuffer = bitBuffer or
                    ((data[bytePos++].toInt() and 0xFF) shl bitCount)
                bitCount += 8
            }
            val code = bitBuffer and ((1 shl codeSize) - 1)
            bitBuffer = bitBuffer ushr codeSize
            bitCount -= codeSize
            if (code == clear) {
                nextCode = clear + 2
                codeSize = minCodeSize + 1
                prevCode = -1
                continue
            }
            if (code == eoi) break
            if (prevCode < 0) {
                // Code đầu sau clear phải là pixel đơn (< clear);
                // bản cũ: code >= table.size hoặc mục rỗng -> null.
                if (code >= clear) return null
                out[outPos++] = code
                prevCode = code
                continue
            }
            val entryFirst: Int
            var addedCode = -1
            if (code < nextCode) {
                entryFirst = first[code]
                var n = 0
                var c = code
                while (c >= 0) {
                    stack[n++] = suffix[c]
                    c = prefix[c]
                }
                var i = n - 1
                while (i >= 0 && outPos < expected) {
                    out[outPos++] = stack[i]
                    i--
                }
            } else if (code == nextCode) {
                // KwKwK: entry = prev + first(prev).
                entryFirst = first[prevCode]
                var n = 0
                var c = prevCode
                while (c >= 0) {
                    stack[n++] = suffix[c]
                    c = prefix[c]
                }
                var i = n - 1
                while (i >= 0 && outPos < expected) {
                    out[outPos++] = stack[i]
                    i--
                }
                if (outPos < expected) out[outPos++] = entryFirst
            } else {
                return null
            }
            if (nextCode < 4096) {
                prefix[nextCode] = prevCode
                suffix[nextCode] = entryFirst
                first[nextCode] = first[prevCode]
                addedCode = nextCode
                nextCode++
                if (nextCode == (1 shl codeSize) && codeSize < 12) {
                    codeSize++
                }
            }
            // KwKwK: code bằng đúng mục vừa thêm (code thường luôn
            // < nextCode trước khi thêm nên không trùng addedCode),
            // entry vừa xuất là nội dung mục đó. Còn lại prev là
            // code vừa đọc (kể cả khi bảng đầy không thêm mục).
            prevCode = if (code == addedCode) addedCode else code
        }
        return if (outPos == expected) out else null
    }

    // ---------------- Tách nền đục ----------------

    /**
     * Khoảng cách màu bình phương (v3.9 tốc độ): mọi ngưỡng so
     * sánh đều là số nguyên (36/60/76/92/108/124/140) nên so
     * bình phương cho kết quả y hệt so sqrt, bỏ sqrt mỗi pixel.
     */
    private fun colorDistanceSq(a: Int, b: Int): Int {
        val dr = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
        val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
        val db = (a and 0xFF) - (b and 0xFF)
        return dr * dr + dg * dg + db * db
    }

    /**
     * Duyệt pixel biên theo đúng thứ tự/đếm trùng góc của bản cũ
     * (hàng trên + hàng dưới, rồi cột trái + cột phải gồm cả góc
     * lần nữa) nhưng không cấp phát mảng biên mỗi lần gọi.
     */
    private inline fun forEachBorder(
        pixels: IntArray,
        width: Int,
        height: Int,
        action: (Int) -> Unit,
    ) {
        for (x in 0 until width) {
            action(pixels[x])
            action(pixels[(height - 1) * width + x])
        }
        for (y in 0 until height) {
            action(pixels[y * width])
            action(pixels[y * width + width - 1])
        }
    }

    /** Tỉ lệ pixel biên đục (frame nền đục ~1, trong suốt ~0). */
    private fun borderOpaqueFraction(
        pixels: IntArray,
        width: Int,
        height: Int,
    ): Double {
        val borderSize = 2 * width + 2 * height
        if (borderSize == 0) return 0.0
        var opaque = 0
        forEachBorder(pixels, width, height) {
            if ((it ushr 24) >= ALPHA_THRESHOLD) opaque++
        }
        return opaque.toDouble() / borderSize
    }

    /**
     * Màu nền ứng viên = trung vị kênh của pixel biên đục, chỉ
     * khi biên đục >=90% và [minUniform] phần biên đục gần màu
     * trung vị (<=36). Ngưỡng chặt 0.85 chốt màu chắc chắn;
     * ngưỡng tạm 0.72 cho frame nhân vật chạm biên phủ tới
     * ~28% biên (ca R1 phủ 15,7% còn 84,3% đồng nhất) — màu
     * tạm chỉ được dùng khi đa số frame cùng ủng hộ, xem
     * [removeBackgroundConsistent]. Trung vị tính bằng histogram
     * 256 mức (v3.9): cùng giá trị sorted[size/2] của bản cũ.
     */
    private fun borderBackgroundColor(
        pixels: IntArray,
        width: Int,
        height: Int,
        minUniform: Double = 0.85,
    ): Int? {
        val borderSize = 2 * width + 2 * height
        val histR = IntArray(256)
        val histG = IntArray(256)
        val histB = IntArray(256)
        var opaqueCount = 0
        forEachBorder(pixels, width, height) {
            if ((it ushr 24) >= ALPHA_THRESHOLD) {
                opaqueCount++
                histR[(it shr 16) and 0xFF]++
                histG[(it shr 8) and 0xFF]++
                histB[it and 0xFF]++
            }
        }
        if (opaqueCount < borderSize * 0.9) return null
        fun median(hist: IntArray): Int {
            val target = opaqueCount / 2
            var cumulative = 0
            for (v in 0..255) {
                cumulative += hist[v]
                if (cumulative > target) return v
            }
            return 255
        }
        val bg = (0xFF shl 24) or (median(histR) shl 16) or
            (median(histG) shl 8) or median(histB)
        var uniform = 0
        forEachBorder(pixels, width, height) {
            if ((it ushr 24) >= ALPHA_THRESHOLD &&
                colorDistanceSq(it, bg) <= 36 * 36
            ) {
                uniform++
            }
        }
        return if (uniform >= opaqueCount * minUniform) bg else null
    }

    /** Tỉ lệ pixel biên đục gần [color] (<=36) trên toàn biên. */
    private fun borderSupport(
        pixels: IntArray,
        width: Int,
        height: Int,
        color: Int,
    ): Double {
        val borderSize = 2 * width + 2 * height
        if (borderSize == 0) return 0.0
        var support = 0
        forEachBorder(pixels, width, height) {
            if ((it ushr 24) >= ALPHA_THRESHOLD &&
                colorDistanceSq(it, color) <= 36 * 36
            ) {
                support++
            }
        }
        return support.toDouble() / borderSize
    }

    /**
     * Flood-fill từ biên qua pixel gần màu nền đã chốt [bg]
     * (<=36) thành trong suốt, chỉ xóa vùng nối thông với biên
     * nên không ăn nhân vật có viền. Khử quầng anti-alias dày
     * theo 3 lớp sát vùng đã xóa, ngưỡng nới dần 60/92/124
     * (quầng xám blend nền-viền càng vào trong càng xa màu
     * nền; bản cũ 1 lớp <=56 để lại viền xám mỏng). Lớp khử
     * quầng chỉ lan tối đa 3px từ vùng nền đã xóa nên không ăn
     * sâu vào nhân vật. Stack/fringe là IntArray (v3.9), không
     * boxing từng pixel như ArrayList<Int> cũ.
     */
    private fun removeBackgroundWithColor(
        pixels: IntArray,
        width: Int,
        height: Int,
        bg: Int,
    ): IntArray {
        val result = pixels.copyOf()
        val total = width * height
        val visited = BooleanArray(total)
        val stack = IntArray(total)
        var stackSize = 0
        fun tryPush(index: Int) {
            if (visited[index]) return
            val p = result[index]
            if ((p ushr 24) < ALPHA_THRESHOLD) return
            if (colorDistanceSq(p, bg) > 36 * 36) return
            visited[index] = true
            stack[stackSize++] = index
        }
        for (x in 0 until width) {
            tryPush(x)
            tryPush((height - 1) * width + x)
        }
        for (y in 0 until height) {
            tryPush(y * width)
            tryPush(y * width + width - 1)
        }
        while (stackSize > 0) {
            val index = stack[--stackSize]
            result[index] = 0
            val x = index % width
            val y = index / width
            if (x > 0) tryPush(index - 1)
            if (x < width - 1) tryPush(index + 1)
            if (y > 0) tryPush(index - width)
            if (y < height - 1) tryPush(index + width)
        }
        val fringe = IntArray(total)
        for (threshold in intArrayOf(60, 76, 92, 108, 124, 140)) {
            val thresholdSq = threshold * threshold
            var fringeSize = 0
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val index = y * width + x
                    if (visited[index]) continue
                    val p = result[index]
                    if ((p ushr 24) < ALPHA_THRESHOLD) continue
                    if (colorDistanceSq(p, bg) > thresholdSq) continue
                    val nearRemoved =
                        (x > 0 && visited[index - 1]) ||
                            (x < width - 1 && visited[index + 1]) ||
                            (y > 0 && visited[index - width]) ||
                            (y < height - 1 && visited[index + width])
                    if (nearRemoved) fringe[fringeSize++] = index
                }
            }
            if (fringeSize == 0) break
            for (i in 0 until fringeSize) {
                val index = fringe[i]
                visited[index] = true
                result[index] = 0
            }
        }
        return result
    }

    /** Cụm màu nền ứng viên gom từ các frame (R1). */
    private class BackgroundCluster(val color: Int) {
        var strictVotes = 0
        var provisionalVotes = 0
        var supportingVotes = 0
        val supportingIndexes = HashSet<Int>()
    }

    /**
     * Tách nền nhất quán mọi frame (R1). Bản cũ chốt
     * backgroundMode ở frame đầu nhưng mỗi frame lại tự tính
     * màu nền đòi biên đồng nhất >=85%: nhân vật chạm biên ở
     * frame sau phủ ~15,7% biên làm frame đó nền đục quay lại
     * (trong suốt [74,9%, 74,9%, 0%], nháy nền), frame đầu
     * chạm biên/trong suốt thì không frame nào được tách.
     *
     * Cách mới: gom cụm màu nền ứng viên từ mọi frame (chặt
     * >=85% biên đồng nhất, tạm >=72% khi nhân vật chạm biên),
     * chỉ chốt khi đa số frame ĐỤC ủng hộ (biên gần màu cụm
     * >=60% + flood thử xóa thêm >=3 điểm % trong trần 95%),
     * rồi flood-fill mọi frame bằng màu cụm đã chốt khớp biên
     * nhất, không đòi lại biên đồng nhất từng frame. Nền đổi
     * màu giữa chừng: mỗi cụm (trắng/đen) chốt riêng, frame
     * dùng cụm khớp biên của nó. Frame đầu trong suốt không
     * tính vào mẫu số đa số; đa số frame gradient/split không
     * đồng nhất thì không chốt cụm nào, giữ đục nhất quán
     * thay vì tách lẻ một frame gây nháy. Cụm tạm (không frame
     * chặt nào) cần >=2 frame ủng hộ mới chốt, tránh một frame
     * lạ quyết định cả animation.
     */
    private fun removeBackgroundConsistent(
        frames: List<Frame>,
        width: Int,
        height: Int,
    ): Triple<List<Frame>, Boolean, Int?> {
        val beforeFractions = frames.map {
            transparentFraction(it.pixels)
        }
        val borderOpaque = frames.map {
            borderOpaqueFraction(it.pixels, width, height)
        }
        // Mẫu số đa số: frame đục thật (chưa trong suốt phần
        // lớn, biên phần lớn đục). Frame đã trong suốt (crawl
        // 35-85%, frame đầu trong suốt) không bỏ phiếu.
        val opaqueFrameIndexes = frames.indices.filter {
            beforeFractions[it] < 0.85 && borderOpaque[it] >= 0.85
        }
        if (opaqueFrameIndexes.isEmpty()) return Triple(frames, false, null)

        // Memo flood theo (frame, màu) (v3.9 tốc độ): cùng một
        // flood từng bị chạy lại tới 3 lần (thử ứng viên, đếm ủng
        // hộ, áp dụng cuối). Chỉ memo khi tổng pixel đủ nhỏ để
        // không giữ hàng trăm MB mảng frame; kết quả y hệt vì
        // flood là hàm thuần của (pixels frame, màu).
        val floodMemo: MutableMap<Long, IntArray>? =
            if (frames.size.toLong() * width * height <= 8_000_000L) {
                HashMap()
            } else {
                null
            }
        fun flood(index: Int, color: Int): IntArray {
            val memo = floodMemo
                ?: return removeBackgroundWithColor(
                    frames[index].pixels, width, height, color,
                )
            val key = (index.toLong() shl 32) or
                (color.toLong() and 0xFFFFFFFFL)
            return memo.getOrPut(key) {
                removeBackgroundWithColor(
                    frames[index].pixels, width, height, color,
                )
            }
        }

        val clusters = ArrayList<BackgroundCluster>()
        for (index in opaqueFrameIndexes) {
            val pixels = frames[index].pixels
            val strict = borderBackgroundColor(pixels, width, height, 0.85)
            val candidate = strict ?: borderBackgroundColor(
                pixels, width, height, 0.72,
            ) ?: continue
            // GIF nền đục có sẵn một ít trong suốt (>=1%, vd lỗ
            // nhỏ) vẫn tách khi flood xóa thêm đáng kể; vùng xóa
            // bất thường (sau tách >95% hoặc thêm <3 điểm %) thì
            // frame này không bỏ phiếu cho màu đó.
            val trial = flood(index, candidate)
            val fraction = transparentFraction(trial)
            if (fraction !in 0.03..0.95 ||
                fraction - beforeFractions[index] < 0.03
            ) {
                continue
            }
            val cluster = clusters.firstOrNull {
                colorDistanceSq(it.color, candidate) <= 36 * 36
            } ?: BackgroundCluster(candidate).also { clusters.add(it) }
            cluster.provisionalVotes++
            if (strict != null) cluster.strictVotes++
        }
        if (clusters.isEmpty()) return Triple(frames, false, null)

        // Ủng hộ: frame đục có biên gần màu cụm >=60% (nhân vật
        // chạm biên phủ tới 40% biên vẫn ủng hộ) và flood bằng
        // màu cụm xóa thêm >=3 điểm % trong trần 95%.
        for (cluster in clusters
            .sortedByDescending { it.provisionalVotes }
            .take(8)
        ) {
            for (index in opaqueFrameIndexes) {
                val pixels = frames[index].pixels
                if (borderSupport(pixels, width, height, cluster.color) <
                    0.60
                ) {
                    continue
                }
                val trial = flood(index, cluster.color)
                val fraction = transparentFraction(trial)
                if (fraction in 0.03..0.95 &&
                    fraction - beforeFractions[index] >= 0.03
                ) {
                    cluster.supportingVotes++
                    cluster.supportingIndexes.add(index)
                }
            }
        }
        val accepted = clusters.filter {
            it.supportingVotes >= 1 &&
                (it.strictVotes >= 1 || it.supportingVotes >= 2)
        }
        // Đa số frame đục phải ủng hộ cụm được chốt; không đạt
        // thì giữ nguyên đục nhất quán, không tách lẻ gây nháy.
        val acceptedSupportingFrames = HashSet<Int>()
        for (cluster in accepted) {
            acceptedSupportingFrames.addAll(cluster.supportingIndexes)
        }
        if (accepted.isEmpty() ||
            acceptedSupportingFrames.size * 2 <=
            opaqueFrameIndexes.size
        ) {
            return Triple(frames, false, null)
        }

        var removedAny = false
        val processed = frames.mapIndexed { index, frame ->
            if (beforeFractions[index] >= 0.85) {
                return@mapIndexed frame
            }
            // Cụm khớp biên frame này nhất (nền đổi màu: frame
            // đen khớp cụm đen, không flood bằng màu trắng).
            val cluster = accepted.maxByOrNull {
                borderSupport(frame.pixels, width, height, it.color)
            } ?: return@mapIndexed frame
            val support = borderSupport(
                frame.pixels, width, height, cluster.color,
            )
            // Biên còn >=5% màu nền đã chốt là đủ căn cứ flood
            // vùng nối thông biên (nhân vật phủ tới 95% biên
            // vẫn xóa được góc nền, không nháy nền); màu đã
            // chốt theo đa số frame nên không đòi lại biên
            // đồng nhất ở frame này.
            if (support < 0.05) return@mapIndexed frame
            val removed = flood(index, cluster.color)
            val fraction = transparentFraction(removed)
            if (fraction > 0.99 ||
                fraction - beforeFractions[index] < 0.005
            ) {
                frame
            } else {
                removedAny = true
                Frame(removed, frame.delayMs)
            }
        }
        return if (removedAny) {
            Triple(
                processed, true,
                accepted.maxByOrNull { it.supportingVotes }?.color,
            )
        } else {
            Triple(frames, false, null)
        }
    }

    // ---------------- Scale ----------------

    /**
     * Area-average premultiplied: màu của pixel trong suốt không
     * nhuộm viền, alpha trung bình quyết định trong suốt/đục.
     */
    private fun scaleFrame(
        src: IntArray,
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int,
    ): IntArray {
        if (srcW == dstW && srcH == dstH) return src.copyOf()
        val dst = IntArray(dstW * dstH)
        val xRatio = srcW.toDouble() / dstW
        val yRatio = srcH.toDouble() / dstH
        // Span + trọng số từng trục tiền tính một lần (v3.9 tốc
        // độ): bản cũ tính lại floor/ceil/min/max cho từng pixel
        // đích. Thứ tự cộng dồn (sy ngoài, sx trong) và giá trị
        // weight = wx*wy giữ nguyên nên kết quả làm tròn y hệt.
        fun spans(srcSize: Int, dstSize: Int, ratio: Double):
            Triple<IntArray, IntArray, Array<DoubleArray>> {
            val starts = IntArray(dstSize)
            val ends = IntArray(dstSize)
            val weights = Array(dstSize) { d ->
                val p0 = d * ratio
                val p1 = (d + 1) * ratio
                val start = floor(p0).toInt()
                val end = min(srcSize, ceil(p1).toInt())
                starts[d] = start
                ends[d] = end
                DoubleArray(max(0, end - start)) { i ->
                    val sp = start + i
                    min(p1, sp + 1.0) - max(p0, sp.toDouble())
                }
            }
            return Triple(starts, ends, weights)
        }
        val (xStarts, xEnds, xWeights) = spans(srcW, dstW, xRatio)
        val (yStarts, yEnds, yWeights) = spans(srcH, dstH, yRatio)
        for (dy in 0 until dstH) {
            val syStart = yStarts[dy]
            val syEnd = yEnds[dy]
            val wyArr = yWeights[dy]
            for (dx in 0 until dstW) {
                val sxStart = xStarts[dx]
                val sxEnd = xEnds[dx]
                val wxArr = xWeights[dx]
                var sumA = 0.0
                var sumR = 0.0
                var sumG = 0.0
                var sumB = 0.0
                var sumW = 0.0
                for (sy in syStart until syEnd) {
                    val wy = wyArr[sy - syStart]
                    if (wy <= 0) continue
                    val rowBase = sy * srcW
                    for (sx in sxStart until sxEnd) {
                        val wx = wxArr[sx - sxStart]
                        if (wx <= 0) continue
                        val weight = wx * wy
                        val p = src[rowBase + sx]
                        val a = (p ushr 24).toDouble()
                        sumW += weight
                        // a == 0: các tổng màu cộng 0, bỏ qua cho
                        // nhanh mà không đổi kết quả.
                        if (a != 0.0) {
                            sumA += a * weight
                            sumR += ((p shr 16) and 0xFF) * a * weight
                            sumG += ((p shr 8) and 0xFF) * a * weight
                            sumB += (p and 0xFF) * a * weight
                        }
                    }
                }
                if (sumW <= 0) continue
                val alpha = sumA / sumW
                if (alpha < ALPHA_THRESHOLD || sumA <= 0) {
                    dst[dy * dstW + dx] = 0
                } else {
                    val r = Math.round(sumR / sumA).toInt().coerceIn(0, 255)
                    val g = Math.round(sumG / sumA).toInt().coerceIn(0, 255)
                    val b = Math.round(sumB / sumA).toInt().coerceIn(0, 255)
                    dst[dy * dstW + dx] =
                        (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }
        return dst
    }

    // ---------------- Quantize + encode ----------------

    /**
     * Box median-cut trên IntArray, range/kênh rộng nhất/score
     * tính một lần lúc tạo (v3.9 tốc độ — điểm nóng nhất của
     * encoder cũ: mỗi vòng chia quét lại range 4 lượt trên mọi
     * box, ~254 vòng x 120k mẫu). Giá trị và tie-break giữ
     * nguyên: kênh rộng nhất ưu tiên R > G > B khi bằng nhau,
     * box thắng là box đầu tiên có score lớn nhất (so > chặt).
     */
    private class ColorBox(val colors: IntArray) {
        val widestChannel: Int
        val score: Int

        init {
            var loR = 255; var hiR = 0
            var loG = 255; var hiG = 0
            var loB = 255; var hiB = 0
            for (c in colors) {
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                if (r < loR) loR = r
                if (r > hiR) hiR = r
                if (g < loG) loG = g
                if (g > hiG) hiG = g
                if (b < loB) loB = b
                if (b > hiB) hiB = b
            }
            val rangeR = hiR - loR
            val rangeG = hiG - loG
            val rangeB = hiB - loB
            widestChannel = when {
                rangeR >= rangeG && rangeR >= rangeB -> 16
                rangeG >= rangeB -> 8
                else -> 0
            }
            val widestRange = when (widestChannel) {
                16 -> rangeR
                8 -> rangeG
                else -> rangeB
            }
            score = widestRange * colors.size
        }

        fun average(): Int {
            var r = 0L
            var g = 0L
            var b = 0L
            for (c in colors) {
                r += (c shr 16) and 0xFF
                g += (c shr 8) and 0xFF
                b += c and 0xFF
            }
            val n = max(1, colors.size)
            return (0xFF shl 24) or
                ((r / n).toInt() shl 16) or
                ((g / n).toInt() shl 8) or
                (b / n).toInt()
        }
    }

    /**
     * Sắp xếp ổn định theo byte kênh bằng counting sort 256 mức
     * (v3.9): cùng thứ tự với sortBy ổn định của bản cũ (phần tử
     * bằng khóa giữ nguyên thứ tự gốc) nên điểm chia median và
     * palette đầu ra y hệt, không boxing/lambda so sánh.
     */
    private fun countingSortByChannel(colors: IntArray, channel: Int) {
        val counts = IntArray(256)
        for (c in colors) counts[(c shr channel) and 0xFF]++
        var offset = 0
        for (v in 0..255) {
            val count = counts[v]
            counts[v] = offset
            offset += count
        }
        val sorted = IntArray(colors.size)
        for (c in colors) {
            sorted[counts[(c shr channel) and 0xFF]++] = c
        }
        sorted.copyInto(colors)
    }

    /** Palette median-cut toàn cục (không gồm chỉ số trong suốt 0). */
    private fun buildPalette(frames: List<Frame>, maxColors: Int): IntArray {
        var totalOpaque = 0L
        for (frame in frames) {
            for (p in frame.pixels) {
                if ((p ushr 24) >= ALPHA_THRESHOLD) totalOpaque++
            }
        }
        if (totalOpaque == 0L) return intArrayOf(0xFF000000.toInt())
        val step = max(1L, totalOpaque / 120_000L)
        var samples = IntArray(min(totalOpaque, 130_000L).toInt())
        var sampleCount = 0
        var seen = 0L
        for (frame in frames) {
            for (p in frame.pixels) {
                if ((p ushr 24) < ALPHA_THRESHOLD) continue
                if (seen % step == 0L) {
                    if (sampleCount == samples.size) {
                        samples = samples.copyOf(samples.size * 2)
                    }
                    samples[sampleCount++] = p
                }
                seen++
            }
        }
        if (step == 1L) {
            // Ít màu phân biệt: palette là chính các màu đó sắp
            // tăng dần (bản cũ distinct.sorted()); sort bản sao đã
            // mask alpha rồi khử trùng, thứ tự mẫu gốc không đổi.
            val masked = IntArray(sampleCount) {
                samples[it] and 0xFFFFFF
            }
            masked.sort()
            var distinctCount = 0
            for (i in masked.indices) {
                if (i == 0 || masked[i] != masked[i - 1]) {
                    distinctCount++
                }
            }
            if (distinctCount <= maxColors) {
                val palette = IntArray(distinctCount)
                var at = 0
                for (i in masked.indices) {
                    if (i == 0 || masked[i] != masked[i - 1]) {
                        palette[at++] = (0xFF shl 24) or masked[i]
                    }
                }
                return palette
            }
        }
        val boxes = ArrayList<ColorBox>()
        boxes.add(ColorBox(samples.copyOf(sampleCount)))
        while (boxes.size < maxColors) {
            var bestIndex = -1
            var bestScore = -1
            for (i in boxes.indices) {
                val box = boxes[i]
                if (box.colors.size < 2) continue
                if (box.score > bestScore) {
                    bestScore = box.score
                    bestIndex = i
                }
            }
            if (bestIndex < 0 || bestScore <= 0) break
            val box = boxes.removeAt(bestIndex)
            countingSortByChannel(box.colors, box.widestChannel)
            val mid = box.colors.size / 2
            boxes.add(ColorBox(box.colors.copyOfRange(0, mid)))
            boxes.add(
                ColorBox(
                    box.colors.copyOfRange(mid, box.colors.size),
                ),
            )
        }
        return IntArray(boxes.size) { boxes[it].average() }
    }

    private fun encode(
        frames: List<Frame>,
        width: Int,
        height: Int,
        loopCount: Int?,
        maxColors: Int,
    ): ByteArray {
        val palette = buildPalette(frames, maxColors)
        // Kênh palette tách sẵn mảng (v3.9): vòng tìm màu gần nhất
        // không shift/mask lại từng màu; tie-break so < chặt giữ
        // nguyên nên chỉ số chọn ra y hệt bản cũ.
        val paletteR = IntArray(palette.size) {
            (palette[it] shr 16) and 0xFF
        }
        val paletteG = IntArray(palette.size) {
            (palette[it] shr 8) and 0xFF
        }
        val paletteB = IntArray(palette.size) { palette[it] and 0xFF }
        // Chỉ số 0 = trong suốt; palette thật bắt đầu từ 1, đệm đủ 256.
        val nearestCache = IntArray(32768) { -1 }
        fun indexOf(pixel: Int): Int {
            if ((pixel ushr 24) < ALPHA_THRESHOLD) return 0
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            val key = ((r shr 3) shl 10) or ((g shr 3) shl 5) or (b shr 3)
            val cached = nearestCache[key]
            if (cached >= 0) return cached
            var best = 1
            var bestDist = Int.MAX_VALUE
            for (i in palette.indices) {
                val dr = r - paletteR[i]
                val dg = g - paletteG[i]
                val db = b - paletteB[i]
                val dist = dr * dr + dg * dg + db * db
                if (dist < bestDist) {
                    bestDist = dist
                    best = i + 1
                }
            }
            nearestCache[key] = best
            return best
        }

        val out = ByteArrayOutputStream()
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        writeU16(out, width)
        writeU16(out, height)
        out.write(0xF7) // GCT 256 màu
        out.write(0) // background index = trong suốt
        out.write(0) // aspect
        out.write(0); out.write(0); out.write(0) // chỉ số 0 trong suốt
        for (i in 0 until 255) {
            val c = if (i < palette.size) palette[i] else 0
            out.write((c shr 16) and 0xFF)
            out.write((c shr 8) and 0xFF)
            out.write(c and 0xFF)
        }
        if (loopCount != null) {
            out.write(0x21); out.write(0xFF); out.write(11)
            out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
            out.write(3); out.write(1)
            writeU16(out, loopCount)
            out.write(0)
        }
        for (frame in frames) {
            // Frame ĐẦY canvas + disposal 2 (khôi phục trong suốt,
            // chỉ số nền 0): pixel đục -> trong suốt ở frame sau
            // được xóa thật. Delta-frame + disposal 1 (bản đầu
            // v3.4) gây ghost/trail tích lũy vì chỉ số trong suốt
            // không xóa pixel cũ trên canvas (tester B1: trong
            // suốt frame cuối tụt 58,8% -> 32,2% ở GIF crawl thật).
            out.write(0x21); out.write(0xF9); out.write(4)
            out.write((2 shl 2) or 0x01) // disposal 2 + có trong suốt
            // Delay 0/10ms bị nhiều trình phát kẹp 100ms/bỏ
            // frame (đơ/nhảy); sàn 20ms giữ chuyển động (v4.2).
            writeU16(out, max(2, frame.delayMs / 10))
            out.write(0) // transparent index
            out.write(0)
            out.write(0x2C)
            writeU16(out, 0); writeU16(out, 0)
            writeU16(out, width); writeU16(out, height)
            out.write(0) // không LCT, không interlace
            out.write(8) // LZW min code size
            val indices = IntArray(frame.pixels.size)
            for (i in frame.pixels.indices) {
                indices[i] = indexOf(frame.pixels[i])
            }
            val compressed = lzwEncode(indices, 8)
            var offset = 0
            while (offset < compressed.size) {
                val chunk = min(255, compressed.size - offset)
                out.write(chunk)
                out.write(compressed, offset, chunk)
                offset += chunk
            }
            out.write(0)
        }
        out.write(0x3B)
        return out.toByteArray()
    }

    private fun writeU16(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value shr 8) and 0xFF)
    }

    /**
     * Encode LZW GIF (code size tăng khi bảng chạm ngưỡng).
     * Bảng (prefix,pixel) -> code là băm mở trên IntArray 8192
     * ô (v3.9 tốc độ): bản cũ HashMap<Int,Int> boxing khóa/giá
     * trị cho từng pixel. Chuỗi code phát ra giữ nguyên từng
     * bước, kể cả mốc emit clear khi nextCode > 4094.
     */
    private fun lzwEncode(indices: IntArray, minCodeSize: Int): ByteArray {
        val clear = 1 shl minCodeSize
        val eoi = clear + 1
        val out = ByteArrayOutputStream()
        var bitBuffer = 0
        var bitCount = 0
        fun emit(code: Int, size: Int) {
            bitBuffer = bitBuffer or (code shl bitCount)
            bitCount += size
            while (bitCount >= 8) {
                out.write(bitBuffer and 0xFF)
                bitBuffer = bitBuffer ushr 8
                bitCount -= 8
            }
        }
        // Tối đa ~3838 mục giữa hai clear code nên 8192 ô giữ hệ
        // số tải < 0,5, dò tuyến tính ngắn.
        val tableKeys = IntArray(8192) { -1 }
        val tableVals = IntArray(8192)
        var nextCode = eoi + 1
        var codeSize = minCodeSize + 1
        emit(clear, codeSize)
        if (indices.isEmpty()) {
            emit(eoi, codeSize)
        } else {
            var prefix = indices[0]
            for (i in 1 until indices.size) {
                val pixel = indices[i]
                val key = (prefix shl 8) or pixel
                var slot = (key * -1640531527) ushr 19
                var existing = -1
                while (true) {
                    val k = tableKeys[slot]
                    if (k == key) {
                        existing = tableVals[slot]
                        break
                    }
                    if (k < 0) break
                    slot = (slot + 1) and 8191
                }
                if (existing >= 0) {
                    prefix = existing
                    continue
                }
                emit(prefix, codeSize)
                tableKeys[slot] = key
                tableVals[slot] = nextCode
                nextCode++
                if (nextCode - 1 >= (1 shl codeSize) && codeSize < 12) {
                    codeSize++
                }
                if (nextCode > 4094) {
                    emit(clear, codeSize)
                    tableKeys.fill(-1)
                    nextCode = eoi + 1
                    codeSize = minCodeSize + 1
                }
                prefix = pixel
            }
            emit(prefix, codeSize)
            emit(eoi, codeSize)
        }
        if (bitCount > 0) out.write(bitBuffer and 0xFF)
        return out.toByteArray()
    }

}
