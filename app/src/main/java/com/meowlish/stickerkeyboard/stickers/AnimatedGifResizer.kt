package com.meowlish.stickerkeyboard.stickers

import java.io.ByteArrayOutputStream

/**
 * Re-encode GIF động quá khổ về dáng sticker (audit cuối v2.9):
 * Android không có API resize ảnh động (Bitmap chỉ encode tĩnh),
 * nên bản GIF động >512 một mình từng gửi nguyên 1024px vào Zalo
 * to đùng. Object này thuần Kotlin/JVM (test độc lập được):
 * decode GIF (LZW, interlace, disposal, trong suốt, bảng màu
 * local/global) -> composite từng frame RGBA -> thu nhỏ bilinear
 * đệm vuông trong suốt cạnh [targetSidePx] (Zalo 384, app khác
 * 512, không phóng to) -> lượng tử hóa median-cut tối đa 255 màu
 * + 1 chỉ số trong suốt -> encode GIF89a giữ nguyên loop
 * NETSCAPE2.0 của gốc (0 = vô hạn, hữu hạn giữ hữu hạn, không
 * có extension = chạy 1 lần), giữ delay từng frame. Trần mềm ~1 MB: vượt thì thử lại ít màu/cạnh 384.
 *
 * Giới hạn trung thực: trong suốt GIF là 1-bit (alpha < 128 thành
 * trong suốt, còn lại đặc) nên viền mềm có thể răng cưa nhẹ;
 * WebP động/APNG không đi qua đây (Service hạ tĩnh PNG + toast).
 * File hỏng/quá lớn (cạnh >4096, >120 frame, canvas >4M pixel)
 * trả null để Service hạ tĩnh, không crash/treo luồng gửi.
 */
object AnimatedGifResizer {

    data class Result(
        val bytes: ByteArray,
        val width: Int,
        val height: Int,
        val frameCount: Int,
        /** Loop NETSCAPE2.0 gốc: null = không extension (1 lần). */
        val loopCount: Int? = null,
    )

    private const val MAX_DIM = 4096
    private const val MAX_FRAMES = 120
    private const val MAX_CANVAS_PIXELS = 4_000_000

    /** Cạnh canvas vuông đích: không phóng to bản nhỏ. */
    fun canvasSide(maxDim: Int, targetSidePx: Int): Int =
        minOf(targetSidePx, maxDim).coerceAtLeast(1)

    /** Kích thước nội dung sau thu nhỏ vừa canvas vuông [side]. */
    fun contentSize(width: Int, height: Int, side: Int): Pair<Int, Int> {
        val scale = side.toFloat() / maxOf(width, height)
        if (scale >= 1f) return width to height
        return maxOf(1, (width * scale).toInt()) to
            maxOf(1, (height * scale).toInt())
    }

    /**
     * Thu GIF động [bytes] về canvas vuông cạnh tối đa
     * [targetSidePx]. Trả null khi không phải GIF động decode
     * được trong trần an toàn.
     */
    fun resize(
        bytes: ByteArray,
        targetSidePx: Int,
        maxBytes: Long = StickerSendPlanner.SOFT_MAX_BYTES,
    ): Result? {
        val decoded = try {
            decode(bytes)
        } catch (e: Exception) {
            null
        } ?: return null
        if (decoded.frames.size < 2) return null
        val side = canvasSide(
            maxOf(decoded.width, decoded.height), targetSidePx,
        )
        // Thử lần lượt: cạnh đích đủ màu -> 384 -> ít màu dần,
        // dừng khi trong trần mềm; không đạt thì lấy bản nhỏ nhất.
        val attempts = mutableListOf<Pair<Int, Int>>()
        attempts += side to 255
        if (side > StickerSendPlanner.ZALO_PREFERRED_PX) {
            attempts += StickerSendPlanner.ZALO_PREFERRED_PX to 255
        }
        attempts += minOf(side, StickerSendPlanner.ZALO_PREFERRED_PX) to 128
        attempts += minOf(side, StickerSendPlanner.ZALO_PREFERRED_PX) to 64
        var best: Result? = null
        for ((attemptSide, colors) in attempts.distinct()) {
            val scaled = decoded.frames.map { frame ->
                scaleFrame(
                    frame.pixels, decoded.width, decoded.height,
                    attemptSide,
                ) to frame.delayCs
            }
            val encoded = encodeGif(
                scaled, attemptSide, colors, decoded.loopCount,
            )
            val result = Result(
                encoded, attemptSide, attemptSide, scaled.size,
                decoded.loopCount,
            )
            if (best == null || encoded.size < best.bytes.size) {
                best = result
            }
            if (encoded.size <= maxBytes) return result
        }
        return best
    }

    // ================= Decode =================

    private class Frame(val pixels: IntArray, val delayCs: Int)

    private class Decoded(
        val width: Int,
        val height: Int,
        val frames: List<Frame>,
        val loopCount: Int?,
    )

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

        fun take(n: Int): ByteArray {
            if (n < 0 || pos + n > bytes.size) {
                throw IllegalArgumentException("eof")
            }
            val out = bytes.copyOfRange(pos, pos + n)
            pos += n
            return out
        }

        /** Đọc chuỗi sub-block, trả dữ liệu nối (bỏ byte độ dài). */
        fun subBlocks(): ByteArray {
            val out = ByteArrayOutputStream()
            while (true) {
                val len = u8()
                if (len == 0) break
                out.write(take(len))
            }
            return out.toByteArray()
        }
    }

    private fun readPalette(r: Reader, sizePower: Int): IntArray {
        val count = 1 shl (sizePower + 1)
        val palette = IntArray(count)
        for (i in 0 until count) {
            val red = r.u8()
            val green = r.u8()
            val blue = r.u8()
            palette[i] = (0xFF shl 24) or (red shl 16) or
                (green shl 8) or blue
        }
        return palette
    }

    private fun decode(bytes: ByteArray): Decoded? {
        if (AnimatedImage.detectFormat(bytes) !=
            AnimatedImage.Format.GIF
        ) {
            return null
        }
        val r = Reader(bytes)
        r.skip(6) // GIF87a/GIF89a
        val width = r.u16()
        val height = r.u16()
        if (width !in 1..MAX_DIM || height !in 1..MAX_DIM ||
            width.toLong() * height > MAX_CANVAS_PIXELS
        ) {
            return null
        }
        val packed = r.u8()
        r.skip(2) // màu nền + tỉ lệ pixel
        var globalPalette: IntArray? = null
        if (packed and 0x80 != 0) {
            globalPalette = readPalette(r, packed and 0x07)
        }
        val canvas = IntArray(width * height) // ARGB, 0 = trong suốt
        var snapshot: IntArray? = null
        var prevRect: IntArray? = null // x,y,w,h của frame trước
        var prevDisposal = 0
        var delayCs = 10
        var disposal = 0
        var transparentIndex = -1
        var loopCount: Int? = null
        val frames = mutableListOf<Frame>()
        while (r.pos < bytes.size) {
            when (r.u8()) {
                0x3B -> return Decoded(width, height, frames, loopCount)
                0x21 -> {
                    when (r.u8()) {
                        0xF9 -> {
                            val block = r.subBlocks()
                            if (block.size >= 4) {
                                val flags = block[0].toInt() and 0xFF
                                disposal = (flags shr 2) and 0x07
                                delayCs = (block[1].toInt() and 0xFF) or
                                    ((block[2].toInt() and 0xFF) shl 8)
                                transparentIndex =
                                    if (flags and 0x01 != 0) {
                                        block[3].toInt() and 0xFF
                                    } else {
                                        -1
                                    }
                            }
                        }
                        0xFF -> {
                            // Application extension: NETSCAPE2.0 +
                            // sub-block [1, loopLo, loopHi] giữ loop
                            // gốc (0 vô hạn, n hữu hạn).
                            val block = r.subBlocks()
                            val app = "NETSCAPE2.0"
                            if (block.size >= app.length + 3 &&
                                String(
                                    block, 0, app.length,
                                    Charsets.US_ASCII,
                                ) == app &&
                                block[app.length].toInt() == 1
                            ) {
                                loopCount =
                                    (block[app.length + 1].toInt()
                                        and 0xFF) or
                                        ((block[app.length + 2].toInt()
                                            and 0xFF) shl 8)
                            }
                        }
                        else -> r.subBlocks()
                    }
                }
                0x2C -> {
                    val x = r.u16()
                    val y = r.u16()
                    val w = r.u16()
                    val h = r.u16()
                    if (w <= 0 || h <= 0 || x + w > width ||
                        y + h > height
                    ) {
                        return null
                    }
                    val imgPacked = r.u8()
                    var palette = globalPalette
                    if (imgPacked and 0x80 != 0) {
                        palette = readPalette(r, imgPacked and 0x07)
                    }
                    if (palette == null) return null
                    val interlaced = imgPacked and 0x40 != 0
                    val minCodeSize = r.u8()
                    val compressed = r.subBlocks()
                    val indices = lzwDecode(
                        compressed, minCodeSize, w * h,
                    ) ?: return null
                    // Áp disposal của frame trước trước khi vẽ.
                    when (prevDisposal) {
                        2 -> prevRect?.let { rect ->
                            for (row in rect[1] until rect[1] + rect[3]) {
                                for (col in rect[0] until
                                    rect[0] + rect[2]) {
                                    canvas[row * width + col] = 0
                                }
                            }
                        }
                        3 -> snapshot?.copyInto(canvas)
                    }
                    if (disposal == 3) snapshot = canvas.copyOf()
                    val rowOrder = if (interlaced) {
                        interlaceRows(h)
                    } else {
                        IntArray(h) { it }
                    }
                    for (srcRow in 0 until h) {
                        val dstRow = y + rowOrder[srcRow]
                        for (col in 0 until w) {
                            val index =
                                indices[srcRow * w + col].toInt() and 0xFF
                            if (index == transparentIndex) continue
                            if (index >= palette.size) continue
                            canvas[dstRow * width + x + col] =
                                palette[index]
                        }
                    }
                    frames += Frame(
                        canvas.copyOf(),
                        if (delayCs <= 1) 10 else delayCs,
                    )
                    if (frames.size > MAX_FRAMES) return null
                    prevRect = intArrayOf(x, y, w, h)
                    prevDisposal = disposal
                    delayCs = 10
                    disposal = 0
                    transparentIndex = -1
                }
                else -> return null
            }
        }
        return if (frames.isNotEmpty()) {
            Decoded(width, height, frames, loopCount)
        } else {
            null
        }
    }

    private fun interlaceRows(height: Int): IntArray {
        val rows = IntArray(height)
        var index = 0
        for ((start, step) in listOf(0 to 8, 4 to 8, 2 to 4, 1 to 2)) {
            var row = start
            while (row < height) {
                rows[index++] = row
                row += step
            }
        }
        return rows
    }

    /** Giải nén LZW GIF, trả đúng [expected] chỉ số màu. */
    private fun lzwDecode(
        data: ByteArray,
        minCodeSize: Int,
        expected: Int,
    ): ByteArray? {
        if (minCodeSize !in 2..8) return null
        val clearCode = 1 shl minCodeSize
        val endCode = clearCode + 1
        var codeSize = minCodeSize + 1
        var nextCode = endCode + 1
        var table = ArrayList<ByteArray>(4096)
        fun resetTable() {
            table = ArrayList(4096)
            for (i in 0 until clearCode) {
                table += byteArrayOf(i.toByte())
            }
            table += ByteArray(0) // clear
            table += ByteArray(0) // end
            codeSize = minCodeSize + 1
            nextCode = endCode + 1
        }
        resetTable()
        val out = ByteArrayOutputStream(expected)
        var bitBuffer = 0
        var bitCount = 0
        var pos = 0
        var prev: ByteArray? = null
        while (out.size() < expected) {
            while (bitCount < codeSize) {
                if (pos >= data.size) return null
                bitBuffer = bitBuffer or
                    ((data[pos++].toInt() and 0xFF) shl bitCount)
                bitCount += 8
            }
            val code = bitBuffer and ((1 shl codeSize) - 1)
            bitBuffer = bitBuffer ushr codeSize
            bitCount -= codeSize
            when {
                code == clearCode -> {
                    resetTable()
                    prev = null
                }
                code == endCode -> return if (out.size() >= expected) {
                    out.toByteArray().copyOf(expected)
                } else {
                    null
                }
                else -> {
                    val entry = when {
                        code < table.size && table[code].isNotEmpty() ->
                            table[code]
                        code == nextCode && prev != null ->
                            prev + prev[0]
                        else -> return null
                    }
                    out.write(entry)
                    if (prev != null && nextCode < 4096) {
                        table += prev + entry[0]
                        nextCode++
                        // Decoder chậm hơn encoder 1 entry: tăng
                        // code size ngay khi nextCode chạm trần
                        // 2^codeSize, kẻo đọc lệch bit từ code kế.
                        if (nextCode >= (1 shl codeSize) &&
                            codeSize < 12
                        ) {
                            codeSize++
                        }
                    }
                    prev = entry
                }
            }
        }
        return out.toByteArray().copyOf(expected)
    }

    // ================= Scale =================

    /**
     * Thu frame về canvas vuông [side], đệm trong suốt, bilinear
     * tiền nhân alpha (màu pixel trong suốt không loang vào viền).
     */
    private fun scaleFrame(
        pixels: IntArray,
        width: Int,
        height: Int,
        side: Int,
    ): IntArray {
        val (contentW, contentH) = contentSize(width, height, side)
        val offsetX = (side - contentW) / 2
        val offsetY = (side - contentH) / 2
        val out = IntArray(side * side)
        for (dy in 0 until contentH) {
            val srcY = (dy + 0.5f) * height / contentH - 0.5f
            val y0 = srcY.toInt().coerceIn(0, height - 1)
            val y1 = minOf(y0 + 1, height - 1)
            val fy = (srcY - y0).coerceIn(0f, 1f)
            for (dx in 0 until contentW) {
                val srcX = (dx + 0.5f) * width / contentW - 0.5f
                val x0 = srcX.toInt().coerceIn(0, width - 1)
                val x1 = minOf(x0 + 1, width - 1)
                val fx = (srcX - x0).coerceIn(0f, 1f)
                var a = 0f
                var rSum = 0f
                var gSum = 0f
                var bSum = 0f
                val corners = intArrayOf(
                    pixels[y0 * width + x0], pixels[y0 * width + x1],
                    pixels[y1 * width + x0], pixels[y1 * width + x1],
                )
                val weights = floatArrayOf(
                    (1 - fx) * (1 - fy), fx * (1 - fy),
                    (1 - fx) * fy, fx * fy,
                )
                for (i in 0 until 4) {
                    val argb = corners[i]
                    val alpha = (argb ushr 24) and 0xFF
                    val wgt = weights[i] * alpha / 255f
                    a += weights[i] * alpha
                    rSum += wgt * ((argb shr 16) and 0xFF)
                    gSum += wgt * ((argb shr 8) and 0xFF)
                    bSum += wgt * (argb and 0xFF)
                }
                if (a < 1f) continue
                val alphaOut = a.toInt().coerceIn(0, 255)
                val norm = 255f / a
                val red = (rSum * norm).toInt().coerceIn(0, 255)
                val green = (gSum * norm).toInt().coerceIn(0, 255)
                val blue = (bSum * norm).toInt().coerceIn(0, 255)
                out[(offsetY + dy) * side + offsetX + dx] =
                    (alphaOut shl 24) or (red shl 16) or
                    (green shl 8) or blue
            }
        }
        return out
    }

    // ================= Quantize + encode =================

    /** Bảng màu median-cut từ mẫu pixel đặc của mọi frame. */
    private fun buildPalette(
        frames: List<Pair<IntArray, Int>>,
        maxColors: Int,
    ): IntArray {
        val samples = mutableListOf<Int>()
        var total = 0L
        for ((pixels, _) in frames) total += pixels.size
        val stride = maxOf(1L, total / 65_536L).toInt()
        var counter = 0
        for ((pixels, _) in frames) {
            for (argb in pixels) {
                if (counter++ % stride != 0) continue
                if (((argb ushr 24) and 0xFF) >= 128) {
                    samples += argb and 0xFFFFFF
                }
            }
        }
        if (samples.isEmpty()) return intArrayOf(0)
        var boxes: List<MutableList<Int>> = listOf(samples)
        while (boxes.size < maxColors) {
            // Hộp có biên độ màu lớn nhất thì tách đôi theo kênh đó.
            var bestIndex = -1
            var bestRange = 0
            var bestChannel = 0
            for ((index, box) in boxes.withIndex()) {
                if (box.size < 2) continue
                for (channel in 0..2) {
                    val shift = 16 - channel * 8
                    var min = 255
                    var max = 0
                    for (rgb in box) {
                        val v = (rgb shr shift) and 0xFF
                        if (v < min) min = v
                        if (v > max) max = v
                    }
                    if (max - min > bestRange) {
                        bestRange = max - min
                        bestIndex = index
                        bestChannel = channel
                    }
                }
            }
            if (bestIndex < 0 || bestRange == 0) break
            val shift = 16 - bestChannel * 8
            val sorted = boxes[bestIndex].sortedBy {
                (it shr shift) and 0xFF
            }
            val mid = sorted.size / 2
            boxes = boxes.toMutableList().apply {
                removeAt(bestIndex)
                add(sorted.subList(0, mid).toMutableList())
                add(sorted.subList(mid, sorted.size).toMutableList())
            }
        }
        val palette = IntArray(boxes.size + 1) // [0] = trong suốt
        for ((index, box) in boxes.withIndex()) {
            var rSum = 0L
            var gSum = 0L
            var bSum = 0L
            for (rgb in box) {
                rSum += (rgb shr 16) and 0xFF
                gSum += (rgb shr 8) and 0xFF
                bSum += rgb and 0xFF
            }
            val n = maxOf(1, box.size)
            palette[index + 1] =
                ((rSum / n).toInt() shl 16) or
                ((gSum / n).toInt() shl 8) or
                (bSum / n).toInt()
        }
        return palette
    }

    private fun encodeGif(
        frames: List<Pair<IntArray, Int>>,
        side: Int,
        maxColors: Int,
        loopCount: Int?,
    ): ByteArray {
        val palette = buildPalette(frames, maxColors)
        // Cache ánh xạ màu 15-bit -> chỉ số bảng màu gần nhất.
        val colorCache = IntArray(32_768) { -1 }
        fun indexOf(argb: Int): Int {
            if (((argb ushr 24) and 0xFF) < 128) return 0
            val r = (argb shr 16) and 0xFF
            val g = (argb shr 8) and 0xFF
            val b = argb and 0xFF
            val key = ((r shr 3) shl 10) or ((g shr 3) shl 5) or
                (b shr 3)
            val cached = colorCache[key]
            if (cached >= 0) return cached
            var best = 1
            var bestDist = Int.MAX_VALUE
            for (i in 1 until palette.size) {
                val pr = (palette[i] shr 16) and 0xFF
                val pg = (palette[i] shr 8) and 0xFF
                val pb = palette[i] and 0xFF
                val dr = r - pr
                val dg = g - pg
                val db = b - pb
                val dist = dr * dr + dg * dg + db * db
                if (dist < bestDist) {
                    bestDist = dist
                    best = i
                }
            }
            colorCache[key] = best
            return best
        }
        val out = ByteArrayOutputStream()
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        writeU16(out, side)
        writeU16(out, side)
        out.write(0xF7) // GCT 256 màu, độ phân giải màu 8-bit
        out.write(0) // chỉ số màu nền = trong suốt
        out.write(0)
        for (i in 0 until 256) {
            val rgb = if (i < palette.size) palette[i] else 0
            out.write((rgb shr 16) and 0xFF)
            out.write((rgb shr 8) and 0xFF)
            out.write(rgb and 0xFF)
        }
        // NETSCAPE2.0 giữ loop gốc: null = không extension
        // (chạy 1 lần), 0 = vô hạn, n = hữu hạn n vòng lặp lại.
        if (loopCount != null) {
            out.write(byteArrayOf(0x21, 0xFF.toByte(), 11))
            out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
            out.write(
                byteArrayOf(
                    3, 1,
                    (loopCount and 0xFF).toByte(),
                    ((loopCount shr 8) and 0xFF).toByte(),
                    0,
                ),
            )
        }
        for ((pixels, delayCs) in frames) {
            // GCE: disposal 2 (xóa về trong suốt), delay, trans 0.
            out.write(byteArrayOf(0x21, 0xF9.toByte(), 4, 0x09))
            writeU16(out, delayCs.coerceIn(2, 65_535))
            out.write(0)
            out.write(0)
            out.write(0x2C)
            writeU16(out, 0)
            writeU16(out, 0)
            writeU16(out, side)
            writeU16(out, side)
            out.write(0)
            out.write(8) // LZW minimum code size
            val indices = ByteArray(pixels.size) {
                indexOf(pixels[it]).toByte()
            }
            writeSubBlocks(out, lzwEncode(indices, 8))
        }
        out.write(0x3B)
        return out.toByteArray()
    }

    private fun writeU16(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value shr 8) and 0xFF)
    }

    private fun writeSubBlocks(
        out: ByteArrayOutputStream,
        data: ByteArray,
    ) {
        var pos = 0
        while (pos < data.size) {
            val len = minOf(255, data.size - pos)
            out.write(len)
            out.write(data, pos, len)
            pos += len
        }
        out.write(0)
    }

    /** Nén LZW GIF (từ điển tối đa 4096, clear khi đầy). */
    private fun lzwEncode(indices: ByteArray, minCodeSize: Int): ByteArray {
        val clearCode = 1 shl minCodeSize
        val endCode = clearCode + 1
        val out = ByteArrayOutputStream()
        var bitBuffer = 0
        var bitCount = 0
        var codeSize = minCodeSize + 1
        var nextCode = endCode + 1
        var dictionary = HashMap<Int, Int>()
        fun emit(code: Int) {
            bitBuffer = bitBuffer or (code shl bitCount)
            bitCount += codeSize
            while (bitCount >= 8) {
                out.write(bitBuffer and 0xFF)
                bitBuffer = bitBuffer ushr 8
                bitCount -= 8
            }
        }
        emit(clearCode)
        if (indices.isEmpty()) {
            emit(endCode)
        } else {
            var prefix = indices[0].toInt() and 0xFF
            for (i in 1 until indices.size) {
                val pixel = indices[i].toInt() and 0xFF
                val key = (prefix shl 8) or pixel
                val existing = dictionary[key]
                if (existing != null) {
                    prefix = existing
                } else {
                    emit(prefix)
                    if (nextCode < 4096) {
                        dictionary[key] = nextCode++
                        if (nextCode > (1 shl codeSize) &&
                            codeSize < 12
                        ) {
                            codeSize++
                        }
                    } else {
                        emit(clearCode)
                        dictionary = HashMap()
                        codeSize = minCodeSize + 1
                        nextCode = endCode + 1
                    }
                    prefix = pixel
                }
            }
            emit(prefix)
            emit(endCode)
        }
        if (bitCount > 0) out.write(bitBuffer and 0xFF)
        return out.toByteArray()
    }
}
