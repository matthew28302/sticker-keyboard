import com.meowlish.stickerkeyboard.stickers.StickerMakerCore
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Harness JVM thật cho StickerMakerCore (v3.9): test Python
 * sinh ảnh thật (chủ thể thật ghép nền + mã hóa nhiều định
 * dạng), đưa pixel RGBA thô vào đây, nhận pixel RGBA sau cắt
 * + dòng thống kê để đo IoU/giữ thân/mảnh dư so ground truth.
 *
 * Cách dùng:
 *   sniff <file>                      -> in tên định dạng
 *   flood <in.rgba> <w> <h> <out.rgba>
 *   alpha <in.rgba> <w> <h> <out.rgba>
 *   mask  <in.rgba> <w> <h> <mask.f32> <out.rgba>
 * In "NULL" khi core từ chối, hoặc
 * "OK kept=<f> fragments=<n> restored=<n>".
 */
fun readRgba(file: File, width: Int, height: Int): IntArray {
    val bytes = file.readBytes()
    require(bytes.size == width * height * 4) {
        "raw size ${bytes.size} != ${width * height * 4}"
    }
    val pixels = IntArray(width * height)
    for (i in pixels.indices) {
        val r = bytes[i * 4].toInt() and 0xFF
        val g = bytes[i * 4 + 1].toInt() and 0xFF
        val b = bytes[i * 4 + 2].toInt() and 0xFF
        val a = bytes[i * 4 + 3].toInt() and 0xFF
        pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
    }
    return pixels
}

fun writeRgba(file: File, pixels: IntArray) {
    val bytes = ByteArray(pixels.size * 4)
    for (i in pixels.indices) {
        val p = pixels[i]
        bytes[i * 4] = ((p shr 16) and 0xFF).toByte()
        bytes[i * 4 + 1] = ((p shr 8) and 0xFF).toByte()
        bytes[i * 4 + 2] = (p and 0xFF).toByte()
        bytes[i * 4 + 3] = (p ushr 24).toByte()
    }
    file.writeBytes(bytes)
}

fun main(args: Array<String>) {
    when (args[0]) {
        "sniff" -> {
            val bytes = File(args[1]).readBytes()
            println(StickerMakerCore.sniff(bytes).name)
        }
        "flood", "alpha", "mask" -> {
            val width = args[2].toInt()
            val height = args[3].toInt()
            val pixels = readRgba(File(args[1]), width, height)
            val cutout = when (args[0]) {
                "flood" -> StickerMakerCore.fromBackgroundFlood(
                    pixels, width, height,
                )
                "alpha" -> StickerMakerCore.fromForegroundAlpha(
                    pixels, width, height,
                )
                else -> {
                    val maskBytes = File(args[4]).readBytes()
                    val buffer = ByteBuffer.wrap(maskBytes)
                        .order(ByteOrder.LITTLE_ENDIAN)
                    val confidence = FloatArray(width * height)
                    buffer.asFloatBuffer().get(confidence)
                    StickerMakerCore.fromConfidenceMask(
                        pixels, width, height, confidence,
                    )
                }
            }
            if (cutout == null) {
                println("NULL")
                return
            }
            val outFile = File(args[if (args[0] == "mask") 5 else 4])
            writeRgba(outFile, cutout.pixels)
            println(
                "OK kept=${cutout.keptFraction} " +
                    "fragments=${cutout.removedFragments} " +
                    "restored=${cutout.restoredHolePixels}",
            )
        }
        else -> error("unknown mode ${args[0]}")
    }
}
