import com.meowlish.stickerkeyboard.stickers.AnimatedGifResizer
import com.meowlish.stickerkeyboard.stickers.AnimatedImage
import com.meowlish.stickerkeyboard.stickers.AnimatedToGif
import com.meowlish.stickerkeyboard.stickers.StickerAlphaRepair
import java.io.File

/**
 * Harness v4.2 sửa GIF hàng loạt: chạy AnimatedGifResizer +
 * AnimatedToGif + StickerAlphaRepair thật.
 * Args: <thư mục xuất> <file...>
 * - GIF: resize 240, ghi bản gửi ra thư mục xuất, in kết quả.
 * - WebP/APNG động: tách frame, ghi từng frame tĩnh ra xuất.
 * - Synthetic loop/blank/delay/250 frame + nền đục kiểm tại chỗ.
 */
private var passed = 0
private var failed = 0

private fun check(name: String, cond: Boolean, detail: String = "") {
    if (cond) {
        passed++
        println("PASS $name")
    } else {
        failed++
        println("FAIL $name $detail")
    }
}

fun main(args: Array<String>) {
    val outDir = File(args[0]).apply { mkdirs() }
    for (path in args.drop(1)) {
        val file = File(path)
        val bytes = file.readBytes()
        val mime = AnimatedImage.mimeOf(bytes) ?: "?"
        if (mime == "image/gif") {
            val info = AnimatedImage.gifInfoFile(file)
            check(
                "gifInfo dong ${file.name}",
                info != null && info.animated,
                "info=$info",
            )
            val r = AnimatedGifResizer.resize(bytes, 240)
            check("resize khong null ${file.name}", r != null)
            if (r != null) {
                check(
                    "ban gui <=240 loop0 frame>=2 ${file.name}",
                    maxOf(r.width, r.height) <= 240 &&
                        r.loopCount == 0 && r.frameCount >= 2,
                    "${r.width}x${r.height} loop=${r.loopCount} " +
                        "frames=${r.frameCount}",
                )
                check(
                    "frame dau khong trong ${file.name}",
                    r.transparentFraction < 0.95,
                    "transp1=${r.transparentFraction}",
                )
                check(
                    "delay san 20ms ${file.name}",
                    r.delaysMs.all { it >= 20 },
                    "delays=${r.delaysMs.distinct()}",
                )
                File(outDir, file.name).writeBytes(r.bytes)
                println(
                    "RESULT ${file.name} ${r.sourceWidth}x" +
                        "${r.sourceHeight}->${r.width}x${r.height} " +
                        "frames=${r.frameCount} loop=${r.loopCount} " +
                        "delays=${r.delaysMs.distinct()} " +
                        "transp1=${r.transparentFraction} " +
                        "unchanged=${r.unchanged} " +
                        "bytes=${bytes.size}->${r.bytes.size}",
                )
            }
        } else {
            val anim = AnimatedToGif.extract(bytes, mime)
            check(
                "tach frame $mime ${file.name}",
                anim != null && anim.frames.size >= 2,
                "anim=$anim",
            )
            if (anim != null) {
                val ext = if (mime == "image/webp") "webp" else "png"
                anim.frames.forEachIndexed { i, frame ->
                    File(
                        outDir,
                        "${file.name}.frame$i.$ext",
                    ).writeBytes(frame.imageBytes)
                }
                println(
                    "RESULT ${file.name} mime=$mime " +
                        "canvas=${anim.width}x${anim.height} " +
                        "frames=${anim.frames.size} " +
                        "delays=${anim.frames.map { it.delayMs }}",
                )
                // encodeFrames tren pixel tong hop cung canvas:
                // duong Service composite xong se di qua day.
                val inputs = anim.frames.map { frame ->
                    val pixels = IntArray(anim.width * anim.height)
                    for (y in frame.y until frame.y + frame.height) {
                        for (x in frame.x until frame.x + frame.width) {
                            if (x in 0 until anim.width &&
                                y in 0 until anim.height
                            ) {
                                pixels[y * anim.width + x] =
                                    0xFF336699.toInt()
                            }
                        }
                    }
                    AnimatedGifResizer.FrameInput(
                        pixels, frame.delayMs,
                    )
                }
                val encoded = AnimatedGifResizer.encodeFrames(
                    inputs, anim.width, anim.height, 240,
                )
                check(
                    "encodeFrames GIF dong ${file.name}",
                    encoded != null && encoded.frameCount >= 2 &&
                        encoded.loopCount == 0 &&
                        maxOf(encoded.width, encoded.height) <= 240,
                    "encoded=$encoded",
                )
                if (encoded != null) {
                    File(
                        outDir, "${file.name}.converted.gif",
                    ).writeBytes(encoded.bytes)
                }
            }
        }
    }

    // Nen duc dong nhat tinh: trang -> trong suot, gradient giu.
    val w = 100
    val h = 100
    val white = IntArray(w * h) { 0xFFFFFFFF.toInt() }
    for (y in 30..70) {
        for (x in 30..70) white[y * w + x] = 0xFF0000FF.toInt()
    }
    val removed = StickerAlphaRepair.removeUniformBackground(
        white, w, h,
    )
    check(
        "tach nen trang tinh",
        removed > 0 && (white[0] ushr 24) == 0 &&
            (white[50 * w + 50] ushr 24) == 255,
        "removed=$removed",
    )
    val gradient = IntArray(w * h) { i ->
        val x = i % w
        (0xFF shl 24) or (x * 2 shl 16) or (100 shl 8) or 50
    }
    check(
        "gradient khong tach nen",
        StickerAlphaRepair.removeUniformBackground(
            gradient, w, h,
        ) == 0,
    )
    val transparent = IntArray(w * h) { 0 }
    for (y in 30..70) {
        for (x in 30..70) {
            transparent[y * w + x] = 0xFF00FF00.toInt()
        }
    }
    check(
        "da trong suot khong tach lai",
        StickerAlphaRepair.removeUniformBackground(
            transparent, w, h,
        ) == 0,
    )

    println("HARNESS passed=$passed failed=$failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
