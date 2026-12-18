package com.meowlish.stickerkeyboard.stickers

import java.io.ByteArrayOutputStream
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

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
 *   giảm màu tiếp nếu vượt trần byte; encode LZW, frame đầy canvas,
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
    private const val MAX_FRAMES = 200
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
        val delayMs: Int,
    )

    private class Decoded(
        val width: Int,
        val height: Int,
        val frames: List<Frame>,
        val loopCount: Int?,
        val backgroundRemoved: Boolean,
        val alphaRepaired: Boolean,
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
            if (srcMax <= targetMaxPx && !decoded.backgroundRemoved &&
                !decoded.alphaRepaired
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
            val scale = min(1.0, targetMaxPx.toDouble() / srcMax)
            val dstW = max(1, Math.round(decoded.width * scale).toInt())
            val dstH = max(1, Math.round(decoded.height * scale).toInt())
            if (dstW.toLong() * dstH * decoded.frames.size >
                MAX_SCALED_PIXELS
            ) {
                return null
            }
            val scaled = decoded.frames.map { frame ->
                Frame(
                    scaleFrame(
                        frame.pixels, decoded.width, decoded.height,
                        dstW, dstH,
                    ),
                    frame.delayMs,
                )
            }
            var best: ByteArray? = null
            for (maxColors in intArrayOf(255, 160, 96)) {
                val encoded = encode(scaled, dstW, dstH, decoded.loopCount, maxColors)
                if (best == null || encoded.size < best.size) best = encoded
                if (encoded.size <= maxOutputBytes) break
            }
            val out = best ?: return null
            Result(
                bytes = out,
                width = dstW,
                height = dstH,
                frameCount = scaled.size,
                loopCount = decoded.loopCount,
                delaysMs = scaled.map { it.delayMs },
                transparentFraction = transparentFraction(scaled[0].pixels),
                backgroundRemoved = decoded.backgroundRemoved,
                alphaRepaired = decoded.alphaRepaired,
                sourceWidth = decoded.width,
                sourceHeight = decoded.height,
                unchanged = false,
            )
        } catch (e: Exception) {
            null
        }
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
                    if (frames.size >= MAX_FRAMES) return null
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
                    frames.add(Frame(canvas.copyOf(), delayMs))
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

    private fun finishDecoded(
        width: Int,
        height: Int,
        frames: List<Frame>,
        loopCount: Int?,
    ): Decoded? {
        if (frames.isEmpty()) return null
        val (bgProcessed, backgroundRemoved, bgColor) =
            removeBackgroundConsistent(frames, width, height)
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
        val processed = bgProcessed.map { frame ->
            val copy = frame.pixels.copyOf()
            val filled = StickerAlphaRepair.repair(
                copy, width, height, closeRadius,
                // Màu nền đã chốt: thân cùng màu nền bị flood
                // lọt khe viền ăn thì lấp đúng màu đó.
                if (backgroundRemoved) bgColor else null,
            )
            if (filled > 0) {
                alphaRepaired = true
                Frame(copy, frame.delayMs)
            } else {
                frame
            }
        }
        return Decoded(
            width, height, processed, loopCount,
            backgroundRemoved, alphaRepaired,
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

    /** Giải mã LZW GIF; trả null khi code hỏng/thiếu pixel. */
    private fun lzwDecode(
        data: ByteArray,
        minCodeSize: Int,
        expected: Int,
    ): IntArray? {
        val clear = 1 shl minCodeSize
        val eoi = clear + 1
        val out = IntArray(expected)
        var outPos = 0
        var bitPos = 0
        val totalBits = data.size * 8

        fun readCode(size: Int): Int {
            if (bitPos + size > totalBits) return -1
            var value = 0
            for (i in 0 until size) {
                val byte = data[bitPos / 8].toInt() and 0xFF
                val bit = (byte shr (bitPos % 8)) and 1
                value = value or (bit shl i)
                bitPos++
            }
            return value
        }

        var table = ArrayList<IntArray>()
        fun resetTable() {
            table = ArrayList(4096)
            for (i in 0 until clear) table.add(intArrayOf(i))
            table.add(intArrayOf()) // clear
            table.add(intArrayOf()) // eoi
        }
        resetTable()
        var codeSize = minCodeSize + 1
        var prev: IntArray? = null
        while (outPos < expected) {
            val code = readCode(codeSize)
            if (code < 0) return null
            if (code == clear) {
                resetTable()
                codeSize = minCodeSize + 1
                prev = null
                continue
            }
            if (code == eoi) break
            val previous = prev
            if (previous == null) {
                if (code >= table.size) return null
                val entry = table[code]
                if (entry.isEmpty()) return null
                for (v in entry) {
                    if (outPos >= expected) break
                    out[outPos++] = v
                }
                prev = entry
                continue
            }
            val entry: IntArray = when {
                code < table.size && table[code].isNotEmpty() -> table[code]
                code == table.size -> previous + previous[0]
                else -> return null
            }
            for (v in entry) {
                if (outPos >= expected) break
                out[outPos++] = v
            }
            if (table.size < 4096) {
                table.add(previous + entry[0])
                if (table.size == (1 shl codeSize) && codeSize < 12) {
                    codeSize++
                }
            }
            prev = entry
        }
        return if (outPos == expected) out else null
    }

    // ---------------- Tách nền đục ----------------

    private fun colorDistance(a: Int, b: Int): Double {
        val dr = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
        val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
        val db = (a and 0xFF) - (b and 0xFF)
        return sqrt((dr * dr + dg * dg + db * db).toDouble())
    }

    private fun borderPixels(
        pixels: IntArray,
        width: Int,
        height: Int,
    ): IntArray {
        val border = IntArray(2 * width + 2 * height)
        var at = 0
        for (x in 0 until width) {
            border[at++] = pixels[x]
            border[at++] = pixels[(height - 1) * width + x]
        }
        for (y in 0 until height) {
            border[at++] = pixels[y * width]
            border[at++] = pixels[y * width + width - 1]
        }
        return border
    }

    /** Tỉ lệ pixel biên đục (frame nền đục ~1, trong suốt ~0). */
    private fun borderOpaqueFraction(
        pixels: IntArray,
        width: Int,
        height: Int,
    ): Double {
        val border = borderPixels(pixels, width, height)
        if (border.isEmpty()) return 0.0
        return border.count {
            (it ushr 24) >= ALPHA_THRESHOLD
        }.toDouble() / border.size
    }

    /**
     * Màu nền ứng viên = trung vị kênh của pixel biên đục, chỉ
     * khi biên đục >=90% và [minUniform] phần biên đục gần màu
     * trung vị (<=36). Ngưỡng chặt 0.85 chốt màu chắc chắn;
     * ngưỡng tạm 0.72 cho frame nhân vật chạm biên phủ tới
     * ~28% biên (ca R1 phủ 15,7% còn 84,3% đồng nhất) — màu
     * tạm chỉ được dùng khi đa số frame cùng ủng hộ, xem
     * [removeBackgroundConsistent].
     */
    private fun borderBackgroundColor(
        pixels: IntArray,
        width: Int,
        height: Int,
        minUniform: Double = 0.85,
    ): Int? {
        val border = borderPixels(pixels, width, height)
        val opaque = border.filter { (it ushr 24) >= ALPHA_THRESHOLD }
        if (opaque.size < border.size * 0.9) return null
        fun median(values: List<Int>): Int {
            val sorted = values.sorted()
            return sorted[sorted.size / 2]
        }
        val bg = (0xFF shl 24) or
            (median(opaque.map { (it shr 16) and 0xFF }) shl 16) or
            (median(opaque.map { (it shr 8) and 0xFF }) shl 8) or
            median(opaque.map { it and 0xFF })
        val uniform = opaque.count { colorDistance(it, bg) <= 36.0 }
        return if (uniform >= opaque.size * minUniform) bg else null
    }

    /** Tỉ lệ pixel biên đục gần [color] (<=36) trên toàn biên. */
    private fun borderSupport(
        pixels: IntArray,
        width: Int,
        height: Int,
        color: Int,
    ): Double {
        val border = borderPixels(pixels, width, height)
        if (border.isEmpty()) return 0.0
        return border.count {
            (it ushr 24) >= ALPHA_THRESHOLD &&
                colorDistance(it, color) <= 36.0
        }.toDouble() / border.size
    }

    /**
     * Flood-fill từ biên qua pixel gần màu nền đã chốt [bg]
     * (<=36) thành trong suốt, chỉ xóa vùng nối thông với biên
     * nên không ăn nhân vật có viền. Khử quầng anti-alias dày
     * theo 3 lớp sát vùng đã xóa, ngưỡng nới dần 60/92/124
     * (quầng xám blend nền-viền càng vào trong càng xa màu
     * nền; bản cũ 1 lớp <=56 để lại viền xám mỏng). Lớp khử
     * quầng chỉ lan tối đa 3px từ vùng nền đã xóa nên không ăn
     * sâu vào nhân vật.
     */
    private fun removeBackgroundWithColor(
        pixels: IntArray,
        width: Int,
        height: Int,
        bg: Int,
    ): IntArray {
        val result = pixels.copyOf()
        val visited = BooleanArray(width * height)
        val stack = ArrayList<Int>()
        fun tryPush(index: Int) {
            if (visited[index]) return
            val p = result[index]
            if ((p ushr 24) < ALPHA_THRESHOLD) return
            if (colorDistance(p, bg) > 36.0) return
            visited[index] = true
            stack.add(index)
        }
        for (x in 0 until width) {
            tryPush(x)
            tryPush((height - 1) * width + x)
        }
        for (y in 0 until height) {
            tryPush(y * width)
            tryPush(y * width + width - 1)
        }
        while (stack.isNotEmpty()) {
            val index = stack.removeAt(stack.size - 1)
            result[index] = 0
            val x = index % width
            val y = index / width
            if (x > 0) tryPush(index - 1)
            if (x < width - 1) tryPush(index + 1)
            if (y > 0) tryPush(index - width)
            if (y < height - 1) tryPush(index + width)
        }
        for (threshold in doubleArrayOf(60.0, 76.0, 92.0, 108.0, 124.0, 140.0)) {
            val fringe = ArrayList<Int>()
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val index = y * width + x
                    if (visited[index]) continue
                    val p = result[index]
                    if ((p ushr 24) < ALPHA_THRESHOLD) continue
                    if (colorDistance(p, bg) > threshold) continue
                    val nearRemoved =
                        (x > 0 && visited[index - 1]) ||
                            (x < width - 1 && visited[index + 1]) ||
                            (y > 0 && visited[index - width]) ||
                            (y < height - 1 && visited[index + width])
                    if (nearRemoved) fringe.add(index)
                }
            }
            if (fringe.isEmpty()) break
            for (index in fringe) {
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
            val trial = removeBackgroundWithColor(
                pixels, width, height, candidate,
            )
            val fraction = transparentFraction(trial)
            if (fraction !in 0.03..0.95 ||
                fraction - beforeFractions[index] < 0.03
            ) {
                continue
            }
            val cluster = clusters.firstOrNull {
                colorDistance(it.color, candidate) <= 36.0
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
                val trial = removeBackgroundWithColor(
                    pixels, width, height, cluster.color,
                )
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
            val removed = removeBackgroundWithColor(
                frame.pixels, width, height, cluster.color,
            )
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
        for (dy in 0 until dstH) {
            val y0 = dy * yRatio
            val y1 = (dy + 1) * yRatio
            val syStart = floor(y0).toInt()
            val syEnd = min(srcH, ceil(y1).toInt())
            for (dx in 0 until dstW) {
                val x0 = dx * xRatio
                val x1 = (dx + 1) * xRatio
                val sxStart = floor(x0).toInt()
                val sxEnd = min(srcW, ceil(x1).toInt())
                var sumA = 0.0
                var sumR = 0.0
                var sumG = 0.0
                var sumB = 0.0
                var sumW = 0.0
                for (sy in syStart until syEnd) {
                    val wy = min(y1, sy + 1.0) - max(y0, sy.toDouble())
                    if (wy <= 0) continue
                    for (sx in sxStart until sxEnd) {
                        val wx = min(x1, sx + 1.0) - max(x0, sx.toDouble())
                        if (wx <= 0) continue
                        val weight = wx * wy
                        val p = src[sy * srcW + sx]
                        val a = (p ushr 24).toDouble()
                        sumW += weight
                        sumA += a * weight
                        sumR += ((p shr 16) and 0xFF) * a * weight
                        sumG += ((p shr 8) and 0xFF) * a * weight
                        sumB += (p and 0xFF) * a * weight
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

    private class ColorBox(val colors: MutableList<Int>) {
        fun range(channel: Int): Int {
            var lo = 255
            var hi = 0
            for (c in colors) {
                val v = (c shr channel) and 0xFF
                if (v < lo) lo = v
                if (v > hi) hi = v
            }
            return hi - lo
        }
        fun widestChannel(): Int {
            val r = range(16)
            val g = range(8)
            val b = range(0)
            return when {
                r >= g && r >= b -> 16
                g >= b -> 8
                else -> 0
            }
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

    /** Palette median-cut toàn cục (không gồm chỉ số trong suốt 0). */
    private fun buildPalette(frames: List<Frame>, maxColors: Int): IntArray {
        val samples = ArrayList<Int>()
        var totalOpaque = 0L
        for (frame in frames) {
            for (p in frame.pixels) {
                if ((p ushr 24) >= ALPHA_THRESHOLD) totalOpaque++
            }
        }
        if (totalOpaque == 0L) return intArrayOf(0xFF000000.toInt())
        val step = max(1L, totalOpaque / 120_000L)
        var seen = 0L
        val distinct = HashSet<Int>()
        for (frame in frames) {
            for (p in frame.pixels) {
                if ((p ushr 24) < ALPHA_THRESHOLD) continue
                if (seen % step == 0L) {
                    samples.add(p)
                    distinct.add(p and 0xFFFFFF)
                }
                seen++
            }
        }
        if (distinct.size <= maxColors && step == 1L) {
            return distinct.sorted().map { (0xFF shl 24) or it }.toIntArray()
        }
        val boxes = ArrayList<ColorBox>()
        boxes.add(ColorBox(samples.toMutableList()))
        while (boxes.size < maxColors) {
            var bestIndex = -1
            var bestScore = -1
            for (i in boxes.indices) {
                val box = boxes[i]
                if (box.colors.size < 2) continue
                val score = box.range(box.widestChannel()) * box.colors.size
                if (score > bestScore) {
                    bestScore = score
                    bestIndex = i
                }
            }
            if (bestIndex < 0 || bestScore <= 0) break
            val box = boxes.removeAt(bestIndex)
            val channel = box.widestChannel()
            box.colors.sortBy { (it shr channel) and 0xFF }
            val mid = box.colors.size / 2
            boxes.add(ColorBox(box.colors.subList(0, mid).toMutableList()))
            boxes.add(
                ColorBox(
                    box.colors.subList(mid, box.colors.size).toMutableList(),
                ),
            )
        }
        return boxes.map { it.average() }.toIntArray()
    }

    private fun encode(
        frames: List<Frame>,
        width: Int,
        height: Int,
        loopCount: Int?,
        maxColors: Int,
    ): ByteArray {
        val palette = buildPalette(frames, maxColors)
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
                val c = palette[i]
                val dr = r - ((c shr 16) and 0xFF)
                val dg = g - ((c shr 8) and 0xFF)
                val db = b - (c and 0xFF)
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
            writeU16(out, frame.delayMs / 10)
            out.write(0) // transparent index
            out.write(0)
            out.write(0x2C)
            writeU16(out, 0); writeU16(out, 0)
            writeU16(out, width); writeU16(out, height)
            out.write(0) // không LCT, không interlace
            out.write(8) // LZW min code size
            val indices = IntArray(frame.pixels.size) {
                indexOf(frame.pixels[it])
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

    /** Encode LZW GIF (code size tăng khi bảng chạm ngưỡng). */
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
        var table = HashMap<Int, Int>()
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
                val existing = table[key]
                if (existing != null) {
                    prefix = existing
                    continue
                }
                emit(prefix, codeSize)
                table[key] = nextCode
                nextCode++
                if (nextCode - 1 >= (1 shl codeSize) && codeSize < 12) {
                    codeSize++
                }
                if (nextCode > 4094) {
                    emit(clear, codeSize)
                    table = HashMap()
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
