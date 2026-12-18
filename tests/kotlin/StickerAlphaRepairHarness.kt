import com.meowlish.stickerkeyboard.stickers.AnimatedGifResizer
import com.meowlish.stickerkeyboard.stickers.StickerAlphaRepair
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.sqrt
import kotlin.system.exitProcess

/**
 * Harness Kotlin thật v3.5: sửa thân sáng bị ăn thành lỗ
 * trong suốt kín (thỏ 7 màu đen thân trên Telegram nền tối).
 * Ca tổng hợp trên mảng ARGB: lỗ viền mờ còn sót (PNG crawl),
 * lỗ alpha nhị phân (GIF), khe tay/lỗ donut/lỗ viền tối
 * chủ ý không được lấp. Args tùy chọn: file PNG thật (sửa +
 * in số pixel lấp + pixel tâm) và file GIF thật/tổng hợp
 * (AnimatedGifResizer.resize, in alphaRepaired/unchanged/cỡ,
 * ghi bản ra cạnh file nguồn với hậu tố .out.gif để kiểm
 * composite độc lập bằng PIL).
 *
 * Chạy: biên dịch cùng StickerAlphaRepair.kt +
 * AnimatedGifResizer.kt bằng kotlin-compiler-embeddable
 * 1.9.22 + JDK 17, rồi java -cp <out>:kotlin-stdlib.jar
 * StickerAlphaRepairHarness [file.png|file.gif ...]
 */
object StickerAlphaRepairHarness {
    private var failures = 0
    private var checks = 0

    private fun check(name: String, cond: Boolean) {
        checks++
        println((if (cond) "PASS " else "FAIL ") + name)
        if (!cond) failures++
    }

    private fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        (a shl 24) or (r shl 16) or (g shl 8) or b

    /** Canvas trong suốt, các vòng tròn đồng tâm theo bán kính. */
    private fun rings(
        size: Int,
        bands: List<Pair<Int, Int>>,
    ): IntArray {
        val pixels = IntArray(size * size)
        val c = size / 2.0
        for (y in 0 until size) {
            for (x in 0 until size) {
                val dx = x - c
                val dy = y - c
                val r = sqrt(dx * dx + dy * dy).toInt()
                for ((maxR, color) in bands) {
                    if (r < maxR) {
                        pixels[y * size + x] = color
                        break
                    }
                }
            }
        }
        return pixels
    }

    private fun synthetic() {
        val white = argb(255, 255, 255, 255)
        val dark = argb(255, 60, 66, 82)
        val pink = argb(255, 245, 170, 180)
        val brown = argb(255, 190, 130, 80)
        val size = 512
        val center = (size / 2) * size + size / 2

        // Lỗ thân PNG crawl: lỗ trong suốt + viền mờ trắng +
        // vòng trắng đục + viền tối + quầng trắng.
        val fringe = rings(
            size,
            listOf(
                90 to 0,
                96 to argb(60, 255, 255, 255),
                104 to white,
                112 to dark,
                124 to white,
            ),
        )
        val fringeFilled =
            StickerAlphaRepair.repair(fringe, size, size)
        check("fringe hole filled", fringeFilled > 20_000)
        check(
            "fringe center white opaque",
            fringe[center] == white,
        )
        check("fringe corner transparent", fringe[0] == 0)

        // Lỗ alpha nhị phân GIF: lỗ + viền tối + quầng trắng.
        val binary = rings(
            size,
            listOf(90 to 0, 98 to dark, 110 to white),
        )
        val binaryFilled =
            StickerAlphaRepair.repair(binary, size, size)
        check("binary hole filled", binaryFilled > 20_000)
        check("binary center white", binary[center] == white)

        // Khe tay chủ ý: lỗ + quầng trắng + thân hồng, vòng
        // xa không có viền tối sandwich -> giữ trong suốt.
        val armGap = rings(
            size,
            listOf(40 to 0, 52 to white, 150 to pink),
        )
        check(
            "arm gap not filled",
            StickerAlphaRepair.repair(armGap, size, size) == 0 &&
                armGap[center] == 0,
        )

        // Lỗ donut chủ ý: lỗ + bột nâu + viền tối + quầng.
        val donut = rings(
            size,
            listOf(
                40 to 0, 110 to brown, 116 to dark, 126 to white,
            ),
        )
        check(
            "donut hole not filled",
            StickerAlphaRepair.repair(donut, size, size) == 0 &&
                donut[center] == 0,
        )

        // Lỗ viền tối dày (kiểu sách/tay Mochi): vòng kề tối
        // nhưng vòng xa gần như không trắng -> không lấp.
        val darkHole = rings(
            size,
            listOf(60 to 0, 170 to dark),
        )
        check(
            "dark enclosed hole not filled",
            StickerAlphaRepair.repair(darkHole, size, size) == 0,
        )

        // Thân trắng nguyên: không sửa gì.
        val intact = rings(
            size,
            listOf(104 to white, 112 to dark, 124 to white),
        )
        check(
            "intact body untouched",
            StickerAlphaRepair.repair(intact, size, size) == 0 &&
                intact[center] == white,
        )

        // Lỗ quá nhỏ (<0,35% canvas): không lấp.
        val tiny = rings(
            size,
            listOf(
                12 to 0, 20 to white, 28 to dark, 40 to white,
            ),
        )
        check(
            "tiny hole not filled",
            StickerAlphaRepair.repair(tiny, size, size) == 0,
        )
    }

    @JvmStatic
    fun main(args: Array<String>) {
        synthetic()
        for (path in args) {
            val file = File(path)
            when {
                path.endsWith(".png", ignoreCase = true) -> {
                    val image = ImageIO.read(file)
                    val w = image.width
                    val h = image.height
                    val pixels = IntArray(w * h)
                    image.getRGB(0, 0, w, h, pixels, 0, w)
                    val filled =
                        StickerAlphaRepair.repair(pixels, w, h)
                    val center = pixels[(h / 2) * w + w / 2]
                    println(
                        "PNG ${file.name} ${w}x$h filled=$filled " +
                            "center=%08x corner=%08x".format(
                                center, pixels[0],
                            ),
                    )
                    check(
                        "png ${file.name} filled>0",
                        filled > 0,
                    )
                }
                path.endsWith(".gif", ignoreCase = true) -> {
                    val result =
                        AnimatedGifResizer.resize(file.readBytes())
                    if (result == null) {
                        println("GIF ${file.name} resize=null")
                        check("gif ${file.name} resize", false)
                    } else {
                        println(
                            "GIF ${file.name} " +
                                "${result.sourceWidth}x" +
                                "${result.sourceHeight} -> " +
                                "${result.width}x${result.height} " +
                                "frames=${result.frameCount} " +
                                "repaired=${result.alphaRepaired} " +
                                "bgRemoved=" +
                                "${result.backgroundRemoved} " +
                                "unchanged=${result.unchanged} " +
                                "bytes=${result.bytes.size} " +
                                "transFirst=" +
                                "%.3f".format(
                                    result.transparentFraction,
                                ),
                        )
                        File(path + ".out.gif")
                            .writeBytes(result.bytes)
                        check(
                            "gif ${file.name} <=240 animated",
                            maxOf(result.width, result.height) <=
                                240 && result.frameCount >= 2,
                        )
                    }
                }
            }
        }
        println("checks=$checks failures=$failures")
        if (failures > 0) exitProcess(1)
    }
}
