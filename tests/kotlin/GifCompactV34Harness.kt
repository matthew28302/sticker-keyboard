import com.meowlish.stickerkeyboard.stickers.AnimatedGifResizer
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipFile
import kotlin.math.abs
import kotlin.system.exitProcess

/**
 * Harness Kotlin thật v3.4 (sửa lỗi chặn B1 ghost/trail):
 * AnimatedGifResizer.encode() bản đầu dùng delta-frame +
 * disposal 1 nên pixel đục -> trong suốt không bị xóa khỏi
 * canvas, bóng ma tích lũy (tester: 53/74 GIF crawl frame
 * cuối tụt >3 điểm % trong suốt, tệ nhất 58,8% -> 32,2%).
 * Bản sửa: mọi frame đầy canvas + disposal 2 (khôi phục
 * trong suốt, chỉ số nền 0).
 *
 * Ca R1 (tách nền nhất quán: nhân vật chạm biên frame sau/đầu/mọi frame, nền đổi màu, frame đầu trong suốt, đa số không đồng nhất, gradient <=240 giữ byte, quầng xám dày) ở synthetic().
 * Harness tự giải mã COMPOSITED từng frame (parser GIF độc
 * lập trong file này: GCE/disposal 0/1/2/3, rect, LZW,
 * ghép canvas như trình phát) rồi so tỉ lệ trong suốt từng
 * frame đầu ra với nguồn — không tin Result.transparentFraction
 * (chỉ frame đầu, trước encode). Ca tổng hợp: đĩa đục co
 * dần (ghost sẽ làm trong suốt không tăng), delay 0/10ms
 * giữ nguyên, nền đục có sẵn >=1% trong suốt vẫn tách nền
 * kể cả <=240, GIF nhỏ trong suốt giữ nguyên byte, nền
 * không đồng nhất không tách bừa.
 *
 * Chạy: biên dịch cùng AnimatedGifResizer.kt bằng
 * kotlin-compiler-embeddable 1.9.22 + JDK 17, rồi
 *   java -cp <out>:kotlin-stdlib-1.9.22.jar \
 *     GifCompactV34Harness [thư-mục-ghi-gif-ra] [zip|gif ...]
 * Zip crawl (Loopy/thỏ/Bubu/Mochi = 74 GIF) truyền qua args;
 * không args chỉ chạy ca tổng hợp.
 */
object GifCompactV34Harness {
    private var failures = 0
    private var checks = 0

    private fun check(name: String, cond: Boolean) {
        checks++
        println((if (cond) "PASS " else "FAIL ") + name)
        if (!cond) failures++
    }

    // ---------- Parser GIF composited độc lập ----------

    private class CompFrame(
        val transparentFraction: Double,
        val grayHaloFraction: Double,
        val delayMs: Int,
        val disposal: Int,
        val x: Int,
        val y: Int,
        val w: Int,
        val h: Int,
    )

    private class CompGif(
        val width: Int,
        val height: Int,
        val frames: List<CompFrame>,
        val loopCount: Int?,
    )

    private class Reader(val bytes: ByteArray) {
        var pos = 0
        fun u8(): Int = bytes[pos++].toInt() and 0xFF
        fun u16(): Int = u8() or (u8() shl 8)
        fun skip(n: Int) {
            pos += n
        }
        fun subBlocks(): ByteArray {
            val out = ByteArrayOutputStream()
            while (true) {
                val size = u8()
                if (size == 0) break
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

    private fun lzwDecode(
        data: ByteArray,
        minCodeSize: Int,
        expected: Int,
    ): IntArray {
        val clear = 1 shl minCodeSize
        val eoi = clear + 1
        val out = IntArray(expected)
        var outPos = 0
        var bitPos = 0
        fun readCode(size: Int): Int {
            if (bitPos + size > data.size * 8) return -1
            var value = 0
            for (i in 0 until size) {
                val bit = ((data[bitPos / 8].toInt() and 0xFF) shr
                    (bitPos % 8)) and 1
                value = value or (bit shl i)
                bitPos++
            }
            return value
        }
        var table = ArrayList<IntArray>()
        fun reset() {
            table = ArrayList(4096)
            for (i in 0 until clear) table.add(intArrayOf(i))
            table.add(intArrayOf())
            table.add(intArrayOf())
        }
        reset()
        var codeSize = minCodeSize + 1
        var prev: IntArray? = null
        while (outPos < expected) {
            val code = readCode(codeSize)
            check(code >= 0) { "LZW hết dữ liệu sớm" }
            if (code == clear) {
                reset()
                codeSize = minCodeSize + 1
                prev = null
                continue
            }
            if (code == eoi) break
            val previous = prev
            if (previous == null) {
                val entry = table[code]
                for (v in entry) {
                    if (outPos < expected) out[outPos++] = v
                }
                prev = entry
                continue
            }
            val entry = if (code < table.size &&
                table[code].isNotEmpty()
            ) {
                table[code]
            } else {
                previous + previous[0]
            }
            for (v in entry) {
                if (outPos < expected) out[outPos++] = v
            }
            if (table.size < 4096) {
                table.add(previous + entry[0])
                if (table.size == (1 shl codeSize) && codeSize < 12) {
                    codeSize++
                }
            }
            prev = entry
        }
        check(outPos == expected) { "LZW thiếu pixel $outPos/$expected" }
        return out
    }

    /** Ghép canvas như trình phát; chỉ theo dõi đục/trong suốt. */
    private fun composite(bytes: ByteArray): CompGif {
        val reader = Reader(bytes)
        val header = String(bytes, 0, 6, Charsets.US_ASCII)
        check(header == "GIF87a" || header == "GIF89a") { "header $header" }
        reader.pos = 6
        val width = reader.u16()
        val height = reader.u16()
        val packed = reader.u8()
        reader.u8()
        reader.u8()
        var globalPalette: IntArray? = null
        if (packed and 0x80 != 0) {
            val count = 1 shl ((packed and 0x07) + 1)
            globalPalette = IntArray(count) {
                (reader.u8() shl 16) or (reader.u8() shl 8) or reader.u8()
            }
        }
        val canvas = BooleanArray(width * height) // true = đục
        val canvasColor = IntArray(width * height)
        val frames = ArrayList<CompFrame>()
        var loopCount: Int? = null
        var delayMs = 100
        var disposal = 0
        var transparentIndex = -1
        while (reader.pos < bytes.size) {
            when (reader.u8()) {
                0x3B -> return CompGif(width, height, frames, loopCount)
                0x21 -> when (reader.u8()) {
                    0xF9 -> {
                        check(reader.u8() == 4) { "GCE size" }
                        val gcePacked = reader.u8()
                        disposal = (gcePacked shr 2) and 0x07
                        delayMs = reader.u16() * 10
                        val transIdx = reader.u8()
                        transparentIndex =
                            if (gcePacked and 0x01 != 0) transIdx else -1
                        check(reader.u8() == 0) { "GCE terminator" }
                    }
                    0xFF -> {
                        val appSize = reader.u8()
                        val app = String(
                            bytes, reader.pos, appSize, Charsets.US_ASCII,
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
                0x2C -> {
                    val x = reader.u16()
                    val y = reader.u16()
                    val w = reader.u16()
                    val h = reader.u16()
                    val imagePacked = reader.u8()
                    var palette = globalPalette
                    if (imagePacked and 0x80 != 0) {
                        val count = 1 shl ((imagePacked and 0x07) + 1)
                        palette = IntArray(count) {
                            (reader.u8() shl 16) or
                                (reader.u8() shl 8) or reader.u8()
                        }
                    }
                    val interlaced = imagePacked and 0x40 != 0
                    val minCodeSize = reader.u8()
                    val indices = lzwDecode(
                        reader.subBlocks(), minCodeSize, w * h,
                    )
                    val saved = if (disposal == 3) canvas.copyOf() else null
                    val rows = if (!interlaced) {
                        IntArray(h) { it }
                    } else {
                        val order = ArrayList<Int>(h)
                        val starts = intArrayOf(0, 4, 2, 1)
                        val steps = intArrayOf(8, 8, 4, 2)
                        for (pass in 0 until 4) {
                            var row = starts[pass]
                            while (row < h) {
                                order.add(row)
                                row += steps[pass]
                            }
                        }
                        IntArray(h) { order[it] }
                    }
                    for (row in 0 until h) {
                        for (col in 0 until w) {
                            if (indices[row * w + col] ==
                                transparentIndex
                            ) {
                                continue
                            }
                            val at = (y + rows[row]) * width + x + col
                            canvas[at] = true
                            canvasColor[at] = palette?.getOrElse(
                                indices[row * w + col],
                            ) { 0 } ?: 0
                        }
                    }
                    val transparent = canvas.count { !it }
                    val grayHalo = canvas.indices.count { at ->
                        if (!canvas[at]) {
                            false
                        } else {
                            val c = canvasColor[at]
                            val r = (c shr 16) and 0xFF
                            val g = (c shr 8) and 0xFF
                            val b = c and 0xFF
                            r == g && g == b && r in 150..240
                        }
                    }
                    frames.add(
                        CompFrame(
                            transparent.toDouble() / canvas.size,
                            grayHalo.toDouble() / canvas.size,
                            delayMs, disposal, x, y, w, h,
                        ),
                    )
                    when (disposal) {
                        2 -> for (row in 0 until h) {
                            for (col in 0 until w) {
                                canvas[(y + row) * width + x + col] =
                                    false
                            }
                        }
                        3 -> saved?.copyInto(canvas)
                    }
                    disposal = 0
                    transparentIndex = -1
                    delayMs = 100
                }
                else -> error("block lạ")
            }
        }
        return CompGif(width, height, frames, loopCount)
    }

    // ---------- Encoder GIF tổng hợp tối thiểu ----------

    // Palette: 0 trong suốt, 1 đỏ, 2 trắng, 3 tối, 4 đen,
    // 5/6/7 xám quầng anti-alias, 8 xanh dương, còn lại đệm.
    private val palette = arrayOf(
        intArrayOf(0, 0, 0),
        intArrayOf(214, 60, 50),
        intArrayOf(255, 255, 255),
        intArrayOf(30, 30, 40),
        intArrayOf(0, 0, 0),
        intArrayOf(232, 232, 232),
        intArrayOf(208, 208, 208),
        intArrayOf(184, 184, 184),
        intArrayOf(40, 80, 200),
        intArrayOf(20, 20, 20),
        intArrayOf(20, 20, 20),
        intArrayOf(20, 20, 20),
        intArrayOf(20, 20, 20),
        intArrayOf(20, 20, 20),
        intArrayOf(20, 20, 20),
        intArrayOf(20, 20, 20),
    )

    private fun makeGif(
        width: Int,
        height: Int,
        frames: List<IntArray>,
        delaysMs: List<Int>,
        loopCount: Int?,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        fun u16(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
        }
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        u16(width)
        u16(height)
        out.write(0xF3) // GCT 16 màu
        out.write(0)
        out.write(0)
        for (c in palette) {
            out.write(c[0])
            out.write(c[1])
            out.write(c[2])
        }
        if (loopCount != null) {
            out.write(0x21); out.write(0xFF); out.write(11)
            out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
            out.write(3); out.write(1)
            u16(loopCount)
            out.write(0)
        }
        for ((index, frame) in frames.withIndex()) {
            out.write(0x21); out.write(0xF9); out.write(4)
            out.write((2 shl 2) or 0x01) // disposal 2 + trong suốt
            u16(delaysMs[index] / 10)
            out.write(0)
            out.write(0)
            out.write(0x2C)
            u16(0); u16(0); u16(width); u16(height)
            out.write(0)
            out.write(4) // LZW min code size
            // Clear trước mỗi pixel: code size cố định 5 bit.
            val data = ByteArrayOutputStream()
            var bitBuffer = 0
            var bitCount = 0
            fun emit(code: Int) {
                bitBuffer = bitBuffer or (code shl bitCount)
                bitCount += 5
                while (bitCount >= 8) {
                    data.write(bitBuffer and 0xFF)
                    bitBuffer = bitBuffer ushr 8
                    bitCount -= 8
                }
            }
            for (pixel in frame) {
                emit(16) // clear
                emit(pixel)
            }
            emit(17) // eoi
            if (bitCount > 0) data.write(bitBuffer and 0xFF)
            val compressed = data.toByteArray()
            var offset = 0
            while (offset < compressed.size) {
                val chunk = minOf(255, compressed.size - offset)
                out.write(chunk)
                out.write(compressed, offset, chunk)
                offset += chunk
            }
            out.write(0)
        }
        out.write(0x3B)
        return out.toByteArray()
    }

    private fun discFrame(
        size: Int,
        background: Int,
        disc: Int,
        radius: Int,
        centerX: Int = size / 2,
    ): IntArray {
        val frame = IntArray(size * size) { background }
        for (y in 0 until size) {
            for (x in 0 until size) {
                val dx = x - centerX
                val dy = y - size / 2
                if (dx * dx + dy * dy <= radius * radius) {
                    frame[y * size + x] = disc
                }
            }
        }
        return frame
    }

    private fun transparentOf(indices: IntArray): Double =
        indices.count { it == 0 }.toDouble() / indices.size

    // ---------- Ca tổng hợp ----------

    private fun synthetic() {
        // Ghost: đĩa đục co dần 120 -> 40 trên nền trong suốt.
        val radii = listOf(120, 104, 88, 72, 56, 40)
        val delays = listOf(0, 10, 20, 80, 10, 0)
        val frames = radii.map { discFrame(320, 0, 1, it) }
        val source = makeGif(320, 320, frames, delays, loopCount = 3)
        val result = AnimatedGifResizer.resize(source)
        check("ghost: resize được", result != null)
        if (result != null) {
            val out = composite(result.bytes)
            check(
                "ghost: 240x240 đủ frame",
                out.width == 240 && out.height == 240 &&
                    out.frames.size == frames.size,
            )
            check(
                "ghost: mọi frame đầy canvas disposal 2",
                out.frames.all {
                    it.disposal == 2 && it.x == 0 && it.y == 0 &&
                        it.w == 240 && it.h == 240
                },
            )
            check(
                "ghost: delay giữ nguyên kể cả 0/10ms " +
                    out.frames.map { it.delayMs },
                out.frames.map { it.delayMs } == delays &&
                    result.delaysMs == delays,
            )
            check("ghost: loop 3 giữ nguyên", out.loopCount == 3)
            val diffs = frames.indices.map {
                abs(
                    out.frames[it].transparentFraction -
                        transparentOf(frames[it]),
                )
            }
            check(
                "ghost: composited trong suốt khớp nguồn từng frame " +
                    "maxDiff=${"%.4f".format(diffs.max())} " +
                    "cuối nguồn=${"%.3f".format(transparentOf(frames.last()))} " +
                    "ra=${"%.3f".format(out.frames.last().transparentFraction)}",
                diffs.all { it <= 0.03 },
            )
            check(
                "ghost: trong suốt tăng dần khi đĩa co (không trail)",
                out.frames.zipWithNext().all {
                    it.second.transparentFraction >
                        it.first.transparentFraction
                },
            )
        }

        // Nền đục trắng + sẵn ~2% trong suốt, 220px (<=240):
        // vẫn tách nền, không giữ byte đục im lặng.
        val bgFrames = (0 until 4).map { i ->
            val frame = discFrame(220, 2, 3, 55, centerX = 104 + i * 4)
            var holes = 0
            for (y in 6 until 220 step 8) {
                for (x in 6 until 220 step 8) {
                    if (frame[y * 220 + x] == 2) {
                        frame[y * 220 + x] = 0
                        holes++
                    }
                }
            }
            check("nền đục+holes: lỗ trong suốt sẵn >=1%", holes > 0)
            frame
        }
        val bgSource = makeGif(
            220, 220, bgFrames, listOf(80, 80, 80, 80), loopCount = 0,
        )
        val bgBefore = transparentOf(bgFrames[0])
        val bgResult = AnimatedGifResizer.resize(bgSource)
        check(
            "nền đục+holes 220: tách nền, không giữ byte gốc " +
                "(trước=${"%.3f".format(bgBefore)})",
            bgBefore >= 0.01 && bgResult != null &&
                bgResult.backgroundRemoved && !bgResult.unchanged,
        )
        if (bgResult != null) {
            val out = composite(bgResult.bytes)
            check(
                "nền đục+holes: composited trong suốt >30% mọi frame " +
                    out.frames.map {
                        "%.3f".format(it.transparentFraction)
                    },
                out.frames.all { it.transparentFraction > 0.30 },
            )
        }

        // Đã nhỏ + trong suốt thật: giữ nguyên byte.
        val smallFrames = (0 until 3).map {
            discFrame(220, 0, 1, 60, centerX = 100 + it * 8)
        }
        val smallSource = makeGif(
            220, 220, smallFrames, listOf(50, 50, 50), loopCount = 0,
        )
        val smallResult = AnimatedGifResizer.resize(smallSource)
        check(
            "nhỏ trong suốt 220: giữ nguyên byte",
            smallResult != null && smallResult.unchanged &&
                smallResult.bytes.contentEquals(smallSource),
        )

        // Nền không đồng nhất (nửa trắng nửa tối): không tách bừa.
        val splitFrames = (0 until 3).map { i ->
            val frame = discFrame(320, 2, 1, 60, centerX = 150 + i * 8)
            for (y in 0 until 320) {
                for (x in 160 until 320) {
                    if (frame[y * 320 + x] == 2) {
                        frame[y * 320 + x] = 3
                    }
                }
            }
            frame
        }
        val splitResult = AnimatedGifResizer.resize(
            makeGif(320, 320, splitFrames, listOf(80, 80, 80), 0),
        )
        check(
            "nền không đồng nhất: không tách nền, vẫn thu 240",
            splitResult != null && !splitResult.backgroundRemoved &&
                splitResult.width == 240,
        )

        // ---- R1: tách nền nhất quán mọi frame ----
        // Nhân vật chữ nhật 220x116 (~25% diện tích) trên nền
        // trắng 320: ở giữa biên trắng 100%; chạm đáy phủ
        // 220/1280 = 17,2% biên, biên đồng nhất chỉ 82,8% (<85%).
        fun rectFrame(
            background: Int,
            top: Int,
            size: Int = 320,
            rectW: Int = 220,
            rectH: Int = 116,
        ): IntArray {
            val frame = IntArray(size * size) { background }
            val left = (size - rectW) / 2
            for (y in top until minOf(size, top + rectH)) {
                for (x in left until left + rectW) {
                    frame[y * size + x] = 1
                }
            }
            return frame
        }
        fun expectConsistentTransparent(
            name: String,
            frames: List<IntArray>,
            size: Int = 320,
        ) {
            val result = AnimatedGifResizer.resize(
                makeGif(
                    size, size, frames,
                    List(frames.size) { 80 }, loopCount = 0,
                ),
            )
            check("$name: tách nền", result?.backgroundRemoved == true)
            if (result != null) {
                val out = composite(result.bytes)
                val fractions = out.frames.map {
                    it.transparentFraction
                }
                check(
                    "$name: mọi frame trong suốt ~75% không nháy nền " +
                        fractions.map { "%.3f".format(it) },
                    fractions.all { it in 0.65..0.85 } &&
                        fractions.max() - fractions.min() <= 0.05,
                )
            }
        }
        // Nhân vật chạm biên ở frame SAU (ca tester R1:
        // trong suốt [74,9%, 74,9%, 0%] ở bản cũ).
        expectConsistentTransparent(
            "R1 chạm biên frame sau",
            listOf(
                rectFrame(2, 102), rectFrame(2, 102),
                rectFrame(2, 204),
            ),
        )
        // Nhân vật chạm biên ngay frame ĐẦU, frame sau sạch:
        // quyết định theo đa số frame, không chốt ở frame đầu.
        expectConsistentTransparent(
            "R1 chạm biên frame đầu",
            listOf(
                rectFrame(2, 204), rectFrame(2, 102),
                rectFrame(2, 102),
            ),
        )
        // Chạm biên mọi frame: biên đồng nhất 82,8% nhất quán
        // đa số vẫn chốt được màu nền.
        expectConsistentTransparent(
            "R1 chạm biên mọi frame",
            listOf(
                rectFrame(2, 204), rectFrame(2, 204),
                rectFrame(2, 204),
            ),
        )
        // Màu nền đổi giữa chừng trắng -> đen: cả hai cụm màu
        // đều tách, không frame nào giữ nền đục.
        expectConsistentTransparent(
            "R1 nền đổi trắng sang đen",
            listOf(
                rectFrame(2, 102), rectFrame(2, 102),
                rectFrame(4, 102), rectFrame(4, 102),
            ),
        )
        // Frame đầu trong suốt, frame sau nền trắng đục:
        // đa số frame đục chốt tách nền.
        expectConsistentTransparent(
            "R1 frame đầu trong suốt frame sau đục",
            listOf(
                rectFrame(0, 102), rectFrame(2, 102),
                rectFrame(2, 102),
            ),
        )
        // Đa số frame nền không đồng nhất (nửa trắng nửa tối)
        // + 1 frame trắng: không tách bừa một frame gây nháy,
        // giữ đục nhất quán.
        val splitFrame = rectFrame(2, 102)
        for (y in 0 until 320) {
            for (x in 160 until 320) {
                if (splitFrame[y * 320 + x] == 2) {
                    splitFrame[y * 320 + x] = 3
                }
            }
        }
        val minorityResult = AnimatedGifResizer.resize(
            makeGif(
                320, 320,
                listOf(
                    rectFrame(2, 102), splitFrame,
                    splitFrame.copyOf(), splitFrame.copyOf(),
                ),
                listOf(80, 80, 80, 80), loopCount = 0,
            ),
        )
        check(
            "R1 đa số không đồng nhất: không tách nền lẻ",
            minorityResult != null &&
                !minorityResult.backgroundRemoved,
        )
        if (minorityResult != null) {
            val out = composite(minorityResult.bytes)
            check(
                "R1 đa số không đồng nhất: đục nhất quán mọi frame " +
                    out.frames.map {
                        "%.3f".format(it.transparentFraction)
                    },
                out.frames.all { it.transparentFraction < 0.01 },
            )
        }

        // Nhân vật phủ ~90% biên frame sau, chỉ còn góc nền
        // trắng: vẫn flood góc nền bằng màu đã chốt.
        val extremeFrame = IntArray(320 * 320) { 2 }
        for (y in 32 until 320) {
            for (x in 0 until 320) extremeFrame[y * 320 + x] = 1
        }
        for (y in 0 until 32) {
            for (x in 32 until 288) extremeFrame[y * 320 + x] = 1
        }
        val extremeResult = AnimatedGifResizer.resize(
            makeGif(
                320, 320,
                listOf(
                    rectFrame(2, 102), rectFrame(2, 102),
                    extremeFrame,
                ),
                listOf(80, 80, 80), loopCount = 0,
            ),
        )
        check(
            "R1 phủ 90% biên frame sau: góc nền vẫn trong suốt " +
                (extremeResult?.let {
                    composite(it.bytes).frames.map { f ->
                        "%.3f".format(f.transparentFraction)
                    }
                } ?: "null"),
            extremeResult?.backgroundRemoved == true &&
                composite(extremeResult.bytes).frames[2]
                    .transparentFraction > 0.01,
        )

        // GIF <=240 nền gradient không tách được: giữ byte gốc,
        // không re-encode phình.
        val gradientFrames = (0 until 3).map { i ->
            val frame = IntArray(220 * 220)
            for (y in 0 until 220) {
                for (x in 0 until 220) {
                    frame[y * 220 + x] = when {
                        x in 80 + i * 4 until 140 + i * 4 &&
                            y in 80 until 140 -> 1
                        x < 55 -> 4
                        x < 110 -> 3
                        x < 165 -> 8
                        else -> 2
                    }
                }
            }
            frame
        }
        val gradientSource = makeGif(
            220, 220, gradientFrames, listOf(80, 80, 80), 0,
        )
        val gradientResult = AnimatedGifResizer.resize(gradientSource)
        check(
            "gradient 220 không tách được: giữ nguyên byte gốc",
            gradientResult != null && gradientResult.unchanged &&
                !gradientResult.backgroundRemoved &&
                gradientResult.bytes.contentEquals(gradientSource),
        )

        // Quầng anti-alias dày 3 lớp xám (232/208/184, mỗi lớp
        // 2px) quanh đĩa tối trên nền trắng: khử hết viền xám,
        // không ăn đĩa.
        val haloFrames = (0 until 3).map { i ->
            val frame = IntArray(320 * 320) { 2 }
            val cx = 156 + i * 4
            for (y in 0 until 320) {
                for (x in 0 until 320) {
                    val dx = x - cx
                    val dy = y - 160
                    val d2 = dx * dx + dy * dy
                    frame[y * 320 + x] = when {
                        d2 <= 80 * 80 -> 3
                        d2 <= 82 * 82 -> 7
                        d2 <= 84 * 84 -> 6
                        d2 <= 86 * 86 -> 5
                        else -> 2
                    }
                }
            }
            frame
        }
        val haloResult = AnimatedGifResizer.resize(
            makeGif(320, 320, haloFrames, listOf(80, 80, 80), 0),
        )
        check(
            "quầng dày: tách nền",
            haloResult?.backgroundRemoved == true,
        )
        if (haloResult != null) {
            val out = composite(haloResult.bytes)
            check(
                "quầng dày: không còn viền xám, đĩa nguyên vẹn " +
                    "gray=" + out.frames.map {
                        "%.4f".format(it.grayHaloFraction)
                    } + " transp=" + out.frames.map {
                        "%.3f".format(it.transparentFraction)
                    },
                out.frames.all {
                    it.grayHaloFraction < 0.001 &&
                        it.transparentFraction in 0.70..0.85
                },
            )
        }
    }

    // ---------- 74 GIF crawl ----------

    private fun crawl(outDir: File?, inputs: List<File>) {
        var count = 0
        var sourceBytes = 0L
        var outputBytes = 0L
        val outputSizes = ArrayList<Int>()
        var worstLast = 0.0
        var worstLastName = ""
        var worstAny = 0.0
        var worstAnyName = ""
        var overLast = 0
        for (input in inputs) {
            val entries: List<Pair<String, ByteArray>> =
                if (input.name.endsWith(".zip")) {
                    ZipFile(input).use { zip ->
                        zip.entries().toList()
                            .filter { it.name.endsWith(".gif") }
                            .map {
                                it.name to
                                    zip.getInputStream(it).readBytes()
                            }
                    }
                } else {
                    listOf(input.name to input.readBytes())
                }
            for ((name, bytes) in entries) {
                count++
                sourceBytes += bytes.size
                val src = composite(bytes)
                val result = AnimatedGifResizer.resize(bytes)
                if (result == null) {
                    check("crawl $name: resize được", false)
                    continue
                }
                outputBytes += result.bytes.size
                outputSizes.add(result.bytes.size)
                val out = composite(result.bytes)
                val diffs = src.frames.indices.map {
                    abs(
                        out.frames[it].transparentFraction -
                            src.frames[it].transparentFraction,
                    )
                }
                val lastDiff = diffs.last()
                if (lastDiff > worstLast) {
                    worstLast = lastDiff
                    worstLastName = name
                }
                if (diffs.max() > worstAny) {
                    worstAny = diffs.max()
                    worstAnyName = name
                }
                if (lastDiff > 0.03) overLast++
                check(
                    "crawl $name: <=240 đủ frame/delay/loop " +
                        "disposal2 đầy canvas",
                    maxOf(out.width, out.height) <= 240 &&
                        out.frames.size == src.frames.size &&
                        out.frames.map { it.delayMs } ==
                        src.frames.map { it.delayMs } &&
                        out.loopCount == src.loopCount &&
                        out.frames.all {
                            it.disposal == 2 && it.x == 0 && it.y == 0 &&
                                it.w == out.width && it.h == out.height
                        },
                )
                check(
                    "crawl $name: composited trong suốt khớp nguồn " +
                        "cuối diff=${"%.4f".format(lastDiff)} " +
                        "max=${"%.4f".format(diffs.max())}",
                    lastDiff <= 0.03 && diffs.all { it <= 0.03 },
                )
                if (outDir != null) {
                    outDir.mkdirs()
                    File(
                        outDir,
                        input.nameWithoutExtension + "__" + name,
                    ).writeBytes(result.bytes)
                }
            }
        }
        outputSizes.sort()
        val median = if (outputSizes.isEmpty()) {
            0
        } else {
            outputSizes[outputSizes.size / 2]
        }
        println(
            "CRAWL count=$count sourceBytes=$sourceBytes " +
                "outputBytes=$outputBytes median=$median " +
                "max=${outputSizes.maxOrNull() ?: 0} " +
                "worstLastDiff=${"%.4f".format(worstLast)} " +
                "($worstLastName) worstAnyDiff=" +
                "${"%.4f".format(worstAny)} ($worstAnyName) " +
                "overLast3pp=$overLast",
        )
        check("crawl: có GIF để kiểm", count > 0)
        check(
            "crawl: frame cuối khớp nguồn mọi GIF (<=3 điểm %)",
            overLast == 0,
        )
    }

    @JvmStatic
    fun main(args: Array<String>) {
        synthetic()
        val inputs = args.map { File(it) }
        val outDir = inputs.firstOrNull {
            !it.name.endsWith(".zip") && !it.name.endsWith(".gif")
        }
        val gifInputs = inputs.filter { it != outDir }
        if (gifInputs.isNotEmpty()) crawl(outDir, gifInputs)
        println("GifCompactV34Harness checks=$checks failures=$failures")
        if (failures > 0) exitProcess(1)
    }
}
