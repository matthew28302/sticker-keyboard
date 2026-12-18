import com.meowlish.stickerkeyboard.stickers.AnimatedGifResizer
import com.meowlish.stickerkeyboard.stickers.AnimatedImage
import java.io.File
import java.security.MessageDigest

/**
 * Harness v3.9 tốc độ gửi GIF: chạy AnimatedGifResizer +
 * AnimatedImage thật trên GIF thật (Capoo/Loopy/thỏ/nền đục).
 * Kiểm: đầu ra byte-identical với encoder cũ (hash mốc đo
 * trước khi tối ưu), gifInfoFile nhận diện đúng, và đo
 * lần đầu (resize) so với lần sau (trúng cache: chỉ quét
 * gifInfoFile kiểm chứng như usableCompactGif của Service).
 * Args: các file GIF thật; file cuối là GIF tĩnh tổng hợp.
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

private fun median(values: List<Long>): Long =
    values.sorted()[values.size / 2]

fun main(args: Array<String>) {
    // Hash đầu ra encoder TRƯỚC tối ưu v3.9 (đo trên cùng file):
    // tối ưu chỉ đổi cách tính, không đổi byte/frame/delay/alpha.
    val expectedSha = mapOf(
        "dethuong_capoo-053.gif" to
            "78442fa6c691ee3006b7191dea2048d952722479bb0e5808f0e8adfdd3a6ba92",
        "dethuong_capoo-059.gif" to
            "0c9eaf71f0a9a59641352422a0d1197568fa9f2d4516cc48616315f2b72ac293",
        "buon_khoc-loopy.gif" to
            "e167e60f2856bc7ff8eef149cd88f984b42947f6895e9f0ac22adb8ac78a6c62",
        "3og0IP3fFcOMIXrbuU.gif" to
            "00c07a01f592576bf5c0a12e058345bd13e6baccc5ce45f78657b5fcf717f33f",
        "buon_nham-nho-tho.gif" to
            "881e05bb7a8c9acebc82647d19d642e9eb47879ed79fc0c3dc74512c4d2827c3",
    )
    val realGifs = args.dropLast(1).map { File(it) }
    val staticGif = File(args.last())

    for (file in realGifs) {
        val bytes = file.readBytes()
        val info = AnimatedImage.gifInfoFile(file)
        check(
            "gifInfo ${file.name} dong + kich thuoc",
            info != null && info.animated &&
                info.width > 0 && info.height > 0,
            "info=$info",
        )
        check(
            "gifInfo khop isAnimatedFile ${file.name}",
            (info?.animated == true) ==
                AnimatedImage.isAnimatedFile(file),
        )

        // Lần đầu: resize thật (đường bấm gửi chưa hâm nóng).
        val firstTimes = mutableListOf<Long>()
        var result: AnimatedGifResizer.Result? = null
        repeat(7) {
            val t0 = System.nanoTime()
            result = AnimatedGifResizer.resize(bytes, 240)
            firstTimes.add((System.nanoTime() - t0) / 1_000_000)
        }
        val r = result
        check("resize ${file.name} khong null", r != null)
        if (r == null) continue
        val sha = MessageDigest.getInstance("SHA-256")
            .digest(r.bytes)
            .joinToString("") { "%02x".format(it) }
        check(
            "byte-identical encoder cu ${file.name}",
            sha == expectedSha[file.name],
            "sha=$sha",
        )
        check(
            "canh dai <=240 + giu frame ${file.name}",
            maxOf(r.width, r.height) <= 240 && r.frameCount >= 2,
            "${r.width}x${r.height} frames=${r.frameCount}",
        )

        // Lần sau: trúng cache — Service chỉ quét gifInfoFile
        // kiểm chứng bản compact đã ghi (usableCompactGif).
        val cacheFile = File.createTempFile("gif-compact-", ".gif")
        try {
            cacheFile.writeBytes(r.bytes)
            val cacheTimes = mutableListOf<Long>()
            var usable = false
            repeat(21) {
                val t0 = System.nanoTime()
                val cacheInfo = AnimatedImage.gifInfoFile(cacheFile)
                usable = cacheInfo != null && cacheInfo.animated &&
                    maxOf(cacheInfo.width, cacheInfo.height) in 1..240
                cacheTimes.add((System.nanoTime() - t0) / 1_000_000)
            }
            val firstMedian = median(firstTimes.drop(2))
            val cacheMedian = median(cacheTimes.drop(1))
            println(
                "TIMING ${file.name} firstResizeMedianMs=$firstMedian " +
                    "times=$firstTimes cacheHitMedianMs=$cacheMedian",
            )
            check("cache usable ${file.name}", usable)
            check(
                "trung cache nhanh hon resize ${file.name}",
                cacheMedian <= 20 && cacheMedian * 5 <= firstMedian,
                "cache=${cacheMedian}ms first=${firstMedian}ms",
            )
            if (file.name == "dethuong_capoo-059.gif") {
                check(
                    "resize Capoo sau toi uu < 500ms median",
                    firstMedian < 500,
                    "median=${firstMedian}ms",
                )
            }
        } finally {
            cacheFile.delete()
        }
    }

    // GIF tĩnh: gifInfo animated=false (prewarm bỏ qua, đường
    // gửi tĩnh không cần bản compact).
    val staticInfo = AnimatedImage.gifInfoFile(staticGif)
    check(
        "gifInfo GIF tinh animated=false",
        staticInfo != null && !staticInfo.animated,
        "info=$staticInfo",
    )
    // Không phải GIF: null để caller rơi về nhận diện cũ.
    check(
        "gifInfo bytes PNG tra null",
        AnimatedImage.gifInfo(
            byteArrayOf(
                0x89.toByte(), 0x50, 0x4E, 0x47,
                0x0D, 0x0A, 0x1A, 0x0A,
            ) + ByteArray(32),
        ) == null,
    )
    check(
        "gifInfo file khong ton tai tra null",
        AnimatedImage.gifInfoFile(File("/nonexistent/x.gif")) == null,
    )

    println("RESULT passed=$passed failed=$failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
