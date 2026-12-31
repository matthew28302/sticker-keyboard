import com.meowlish.stickerkeyboard.stickers.AnimatedGifResizer
import com.meowlish.stickerkeyboard.stickers.TelegramStickerLogic

/**
 * v7.7: chuẩn hoá import Telegram — logic thuần + pipeline
 * GIF dùng cho .tgs/.webm. Chạy qua
 * tests/telegram_import_v77_test.py.
 */
private var passed = 0
private var failed = 0

private fun check(name: String, cond: Boolean, detail: String = "") {
    if (cond) {
        passed++
    } else {
        failed++
        println("FAIL $name $detail")
    }
}

private fun bytes(vararg values: Int): ByteArray =
    ByteArray(values.size) { values[it].toByte() }

private fun ascii(text: String): ByteArray =
    text.toByteArray(Charsets.US_ASCII)

fun main() {
    // Phân loại theo magic bytes, không tin cờ API.
    check(
        "tgs gzip",
        TelegramStickerLogic.classify(
            bytes(0x1F, 0x8B, 8, 0, 0, 0, 0, 0, 0, 0, 0, 0),
        ) == TelegramStickerLogic.SourceKind.TGS,
    )
    check(
        "webm ebml",
        TelegramStickerLogic.classify(
            bytes(0x1A, 0x45, 0xDF, 0xA3, 0, 0, 0, 0, 0, 0, 0, 0),
        ) == TelegramStickerLogic.SourceKind.WEBM,
    )
    val webpStatic = ascii("RIFF") + bytes(20, 0, 0, 0) +
        ascii("WEBP") + ascii("VP8L") + bytes(5, 0, 0, 0) +
        bytes(0x2F, 0, 0, 0, 0)
    check(
        "webp tinh",
        TelegramStickerLogic.classify(webpStatic) ==
            TelegramStickerLogic.SourceKind.STATIC_WEBP,
    )
    val webpAnim = ascii("RIFF") + bytes(30, 0, 0, 0) +
        ascii("WEBP") + ascii("VP8X") + bytes(10, 0, 0, 0) +
        bytes(0x02, 0, 0, 0, 0, 0, 0, 0, 0, 0)
    check(
        "webp dong",
        TelegramStickerLogic.classify(webpAnim) ==
            TelegramStickerLogic.SourceKind.ANIMATED_WEBP,
    )
    check(
        "png",
        TelegramStickerLogic.classify(
            bytes(0x89, 0x50, 0x4E, 0x47, 13, 10, 26, 10, 0, 0, 0, 0),
        ) == TelegramStickerLogic.SourceKind.STATIC_PNG,
    )
    check(
        "jpg",
        TelegramStickerLogic.classify(
            bytes(0xFF, 0xD8, 0xFF, 0xE0, 0, 0, 0, 0, 0, 0, 0, 0),
        ) == TelegramStickerLogic.SourceKind.STATIC_JPG,
    )
    check(
        "gif",
        TelegramStickerLogic.classify(
            ascii("GIF89a") + bytes(0, 2, 0, 2, 0, 0),
        ) == TelegramStickerLogic.SourceKind.ANIMATED_GIF,
    )
    check(
        "rac unknown",
        TelegramStickerLogic.classify(ByteArray(32) { 7 }) ==
            TelegramStickerLogic.SourceKind.UNKNOWN,
    )
    check(
        "ngan unknown",
        TelegramStickerLogic.classify(bytes(1, 2, 3)) ==
            TelegramStickerLogic.SourceKind.UNKNOWN,
    )

    // Kích thước tĩnh đích: giữ tỉ lệ, chuẩn 384..512.
    check(
        "512 giu nguyen",
        TelegramStickerLogic.staticTargetSize(512, 512) == null,
    )
    check(
        "384 giu nguyen",
        TelegramStickerLogic.staticTargetSize(384, 300) == null,
    )
    check(
        "512x480 giu nguyen",
        TelegramStickerLogic.staticTargetSize(512, 480) == null,
    )
    check(
        "thumbnail 320 phong 384",
        TelegramStickerLogic.staticTargetSize(320, 320) ==
            (384 to 384),
    )
    check(
        "thumbnail dong 128 phong 384",
        TelegramStickerLogic.staticTargetSize(128, 128) ==
            (384 to 384),
    )
    check(
        "emoji 100x80 phong giu ti le",
        TelegramStickerLogic.staticTargetSize(100, 80) ==
            (384 to 307),
    )
    check(
        "lon 1024x512 thu 512 giu ti le",
        TelegramStickerLogic.staticTargetSize(1024, 512) ==
            (512 to 256),
    )
    check(
        "0 khong hop le",
        TelegramStickerLogic.staticTargetSize(0, 512) == null,
    )

    // Hạng chất lượng nhập lại.
    check(
        "gif tot hon fallback",
        TelegramStickerLogic.qualityRank("animated-gif") >
            TelegramStickerLogic.qualityRank("static-fallback"),
    )
    check(
        "goc tot hon normalized",
        TelegramStickerLogic.qualityRank("static-original") >
            TelegramStickerLogic.qualityRank("static-normalized"),
    )
    check(
        "normalized tot hon fallback",
        TelegramStickerLogic.qualityRank("static-normalized") >
            TelegramStickerLogic.qualityRank("static-fallback"),
    )

    // Tên file + khóa thứ tự panel.
    val name = TelegramStickerLogic.fileName(
        "abc123", 27, "deadbeef", "webp",
    )
    check("ten file", name == "tg_abc123_027_deadbeef.webp", name)
    check(
        "orderKey",
        TelegramStickerLogic.orderKey(name) == ("abc123" to 27),
    )
    check(
        "orderKey file thuong null",
        TelegramStickerLogic.orderKey("imp_123_0_abcd.webp") == null,
    )
    check(
        "orderKey zip null",
        TelegramStickerLogic.orderKey("mofusand-01.png") == null,
    )
    // Thứ tự bộ: vị trí tăng dần, không đảo mtime.
    val names = listOf(120, 1, 27, 3).map {
        TelegramStickerLogic.fileName("abc123", it, "deadbeef", "gif")
    }
    val sorted = names.sortedBy {
        TelegramStickerLogic.orderKey(it)?.second ?: Int.MAX_VALUE
    }
    check(
        "sap dung thu tu bo",
        sorted.map {
            TelegramStickerLogic.orderKey(it)?.second
        } == listOf(1, 3, 27, 120),
    )

    // Pipeline GIF cho frame WebM mô phỏng: nền đen (vùng
    // trong suốt bị giải mã thành đen) + chủ thể màu di
    // chuyển -> GIF động, nền thành trong suốt.
    val w = 64
    val h = 64
    fun frame(cx: Int, bg: Int, subject: Int): IntArray {
        val pixels = IntArray(w * h) { bg }
        for (y in 16 until 48) {
            for (x in cx until cx + 24) {
                pixels[y * w + x] = subject
            }
        }
        return pixels
    }
    val black = (0xFF shl 24)
    val red = (0xFF shl 24) or (0xE0 shl 16) or 0x30
    val frames = (0 until 6).map {
        AnimatedGifResizer.FrameInput(
            frame(8 + it * 4, black, red), 66,
        )
    }
    val gif = AnimatedGifResizer.encodeFrames(
        frames, w, h, targetMaxPx = 256,
    )
    check("webm frame -> gif", gif != null)
    if (gif != null) {
        check("gif loop vo han", gif.loopCount == 0)
        check("gif nhieu frame", gif.frameCount >= 2)
        check(
            "nen den thanh trong suot",
            gif.transparentFraction > 0.3,
            "fraction=${gif.transparentFraction}",
        )
        check(
            "gif header",
            String(gif.bytes, 0, 6, Charsets.US_ASCII)
                .startsWith("GIF8"),
        )
    }
    // Video đục full-bleed: cấm tách nền thì nền đen thật
    // được giữ nguyên, không bị flood thành trong suốt.
    val opaqueGif = AnimatedGifResizer.encodeFrames(
        frames, w, h, targetMaxPx = 256,
        removeBackground = false,
    )
    check("opaque gif", opaqueGif != null)
    if (opaqueGif != null) {
        check(
            "cam tach nen giu duc",
            opaqueGif.transparentFraction < 0.01,
            "fraction=${opaqueGif.transparentFraction}",
        )
        check(
            "opaque khong backgroundRemoved",
            !opaqueGif.backgroundRemoved,
        )
    }
    // Frame alpha thật (TGS): giữ trong suốt.
    val alphaFrames = (0 until 6).map {
        AnimatedGifResizer.FrameInput(
            frame(8 + it * 4, 0, red), 50,
        )
    }
    val alphaGif = AnimatedGifResizer.encodeFrames(
        alphaFrames, w, h, targetMaxPx = 256,
    )
    check(
        "tgs alpha giu trong suot",
        alphaGif != null && alphaGif.transparentFraction > 0.3,
    )

    // ---- Tester v7.7 FAIL 1: video dai, metadata sai/thieu ----
    // Ke hoach lay mau het video, giam fps/canh khi dai.
    val plan390 = TelegramStickerLogic.videoPlan(3_900)
    check(
        "video 3.90s lay het ~15fps",
        plan390 != null && plan390.durationMs == 3_900L &&
            plan390.frameCount in 55..62 && plan390.maxPx == 256 && !plan390.truncated,
        "$plan390",
    )
    val plan504 = TelegramStickerLogic.videoPlan(5_040)
    check(
        "video 5.04s 12fps/224",
        plan504 != null && plan504.frameCount in 58..62 &&
            plan504.maxPx == 224 && !plan504.truncated,
        "$plan504",
    )
    val plan1303 = TelegramStickerLogic.videoPlan(13_030)
    check(
        "video 13.03s 8fps/192 104 frame",
        plan1303 != null && plan1303.frameCount == 104 &&
            plan1303.delayMs == 125 && plan1303.maxPx == 192 &&
            !plan1303.truncated,
        "$plan1303",
    )
    val plan1200 = TelegramStickerLogic.videoPlan(12_000)
    check(
        "video 12.00s 96 frame",
        plan1200 != null && plan1200.frameCount == 96 &&
            !plan1200.truncated,
        "$plan1200",
    )
    val planLong = TelegramStickerLogic.videoPlan(25_000)
    check(
        "video 25s cat tran 20s bao truncated",
        planLong != null && planLong.truncated &&
            planLong.durationMs == 20_000L &&
            planLong.frameCount <= 120,
        "$planLong",
    )
    check(
        "probe toi tran 20s khong dung o 3s",
        TelegramStickerLogic.probeTimesMs().last() == 20_000L &&
            TelegramStickerLogic.probeTimesMs().size >= 25,
    )
    // Mo phong hash frame: doi toi het video that, sau do
    // dung yen o frame cuoi (seek qua cuoi tra frame cuoi).
    fun syntheticProbes(realMs: Long): List<Pair<Long, Int?>> =
        TelegramStickerLogic.probeTimesMs().map { time ->
            time to if (time < realMs) {
                (time / 97).toInt() + 1
            } else {
                999_999
            }
        }
    for (realMs in listOf(3_900L, 5_040L, 13_030L, 12_000L)) {
        val analysis = TelegramStickerLogic.analyzeProbes(
            syntheticProbes(realMs),
        )
        check(
            "do duration ${realMs}ms khoang chua diem het",
            analysis != null &&
                analysis.searchLoMs < realMs &&
                analysis.settledMs >= realMs &&
                !analysis.stillChangingAtCap,
            "$analysis",
        )
    }
    // Pause giua chung roi doi tiep: khong coi la het video.
    val pauseProbes = TelegramStickerLogic.probeTimesMs().map {
        time ->
        time to when {
            time < 2_000 -> (time / 97).toInt() + 1
            time < 6_000 -> 555
            time < 9_000 -> (time / 89).toInt() + 7
            else -> 999_999
        }
    }
    val pauseAnalysis =
        TelegramStickerLogic.analyzeProbes(pauseProbes)
    check(
        "pause giua video khong cat som",
        pauseAnalysis != null &&
            pauseAnalysis.searchLoMs >= 6_000 &&
            pauseAnalysis.settledMs >= 9_000,
        "$pauseAnalysis",
    )
    val capAnalysis = TelegramStickerLogic.analyzeProbes(
        syntheticProbes(30_000),
    )
    check(
        "con doi o tran 20s thi truncated",
        capAnalysis != null && capAnalysis.stillChangingAtCap,
        "$capAnalysis",
    )
    check(
        "metadata dung duoi dung yen thi tin",
        TelegramStickerLogic.metadataTrustworthy(
            3_000, 42, 42, null,
        ),
    )
    check(
        "metadata sai nho hon that thi khong tin",
        !TelegramStickerLogic.metadataTrustworthy(
            10, 1, 2, 3,
        ) && !TelegramStickerLogic.metadataTrustworthy(
            3_000, 42, 43, 44,
        ),
    )

    // ---- FAIL 3/4/6: manifest, thu tu moi, so huu, trung ----
    val setHash = "abc123"
    val fileA = TelegramStickerLogic.fileName(
        setHash, 1, "aaaa0001", "webp",
    )
    val fileB = TelegramStickerLogic.fileName(
        setHash, 5, "bbbb0002", "webp",
    )
    check(
        "isManaged dung bo",
        TelegramStickerLogic.isManagedFileName(fileA, setHash) &&
            !TelegramStickerLogic.isManagedFileName(
                fileA, "ffffff",
            ) &&
            !TelegramStickerLogic.isManagedFileName(
                "anh-rieng-cua-user.webp", setHash,
            ) &&
            !TelegramStickerLogic.isManagedFileName(
                "imp_123_0_abcd.webp", setHash,
            ),
    )
    // Bo doi thu tu: A xuong vi tri 5, B len vi tri 1,
    // ten file con vi tri cu; panel theo manifest moi.
    val reorderRefs = listOf(
        TelegramStickerLogic.ManifestRef(setHash, 5, fileA),
        TelegramStickerLogic.ManifestRef(setHash, 1, fileB),
    )
    val reorderSeq = TelegramStickerLogic.panelSequence(
        listOf(fileA, fileB, "anh-rieng.webp"), reorderRefs,
    )
    check(
        "panel theo manifest moi khong theo ten cu",
        reorderSeq == listOf(fileB to 0, fileA to 0),
        "$reorderSeq",
    )
    // Trung noi dung 2 vi tri cung file: du vi tri.
    val dupRefs = listOf(
        TelegramStickerLogic.ManifestRef(setHash, 1, fileA),
        TelegramStickerLogic.ManifestRef(setHash, 2, fileB),
        TelegramStickerLogic.ManifestRef(setHash, 3, fileA),
    )
    val dupSeq = TelegramStickerLogic.panelSequence(
        listOf(fileA, fileB), dupRefs,
    )
    check(
        "trung noi dung du vi tri occurrence tang",
        dupSeq == listOf(fileA to 0, fileB to 0, fileA to 1),
        "$dupSeq",
    )
    // Manifest nhiem ten file user: bo qua, khong quan ly.
    val pollutedJson = """
        {"stickers":[
          {"index":1,"uid":"u1","file":"anh-rieng.webp",
           "kind":"static-original","sha256":"x"},
          {"index":2,"uid":"u2","file":"$fileA",
           "kind":"static-original","sha256":"y"}
        ]}
    """.trimIndent()
    val parsedRefs = TelegramStickerLogic.parseManifestRefs(
        setHash, pollutedJson,
    )
    check(
        "manifest loc file user giu file tg dung bo",
        parsedRefs.size == 1 &&
            parsedRefs[0].fileName == fileA &&
            parsedRefs[0].index == 2,
        "$parsedRefs",
    )
    // Rename hoan doi A<->B: ke hoach doi ca hai, hai pha.
    val swapPlan = TelegramStickerLogic.planRenames(
        setHash, reorderRefs, setOf(fileA, fileB),
    )
    check(
        "rename hoan doi vi tri khong va cham",
        swapPlan.renames.size == 2 &&
            swapPlan.deleteFirst.isEmpty() &&
            swapPlan.finalNames[fileA] ==
            TelegramStickerLogic.fileName(
                setHash, 5, "aaaa0001", "webp",
            ) &&
            swapPlan.finalNames[fileB] ==
            TelegramStickerLogic.fileName(
                setHash, 1, "bbbb0002", "webp",
            ),
        "$swapPlan",
    )
    // Dich bi file user chiem: bo rename, khong ghi de.
    val userBlocker = TelegramStickerLogic.fileName(
        setHash, 5, "aaaa0001", "webp",
    )
    val blockedPlan = TelegramStickerLogic.planRenames(
        setHash,
        listOf(
            TelegramStickerLogic.ManifestRef(setHash, 5, fileA),
        ),
        setOf(fileA, userBlocker),
    )
    // userBlocker mang mau tg cung bo nhung mo coi: duoc xoa
    // truoc theo ke hoach; file ten la that su thi khong bao
    // gio la dich rename vi dich luon mang mau tg.
    check(
        "dich bi tg mo coi cung bo chiem thi deleteFirst",
        blockedPlan.deleteFirst == listOf(userBlocker) &&
            blockedPlan.renames ==
            listOf(fileA to userBlocker),
        "$blockedPlan",
    )
    // File trung noi dung nhieu vi tri: ten theo vi tri dau.
    val dupPlan = TelegramStickerLogic.planRenames(
        setHash, dupRefs, setOf(fileA, fileB),
    )
    check(
        "rename trung noi dung theo vi tri dau",
        dupPlan.finalNames[fileA] == fileA,
        "$dupPlan",
    )

    // ---- FAIL 2: GIF vuot tran 800k phai thu tiep ----
    // Frame nhieu block mau doi moi frame: entropy cao,
    // ban cu tra >800k (tester do 1,17MB o sticker #4).
    fun noisyFrames(
        count: Int, size: Int, delay: Int,
    ): List<AnimatedGifResizer.FrameInput> {
        var seed = 0x12345678
        fun nextRand(): Int {
            seed = seed * 1103515245 + 12345
            return (seed ushr 16) and 0x7FFF
        }
        return (0 until count).map {
            val pixels = IntArray(size * size)
            for (by in 0 until size / 4) {
                for (bx in 0 until size / 4) {
                    val color = (0xFF shl 24) or
                        (nextRand() and 0xFF shl 16) or
                        (nextRand() and 0xFF shl 8) or
                        (nextRand() and 0xFF)
                    for (y in by * 4 until by * 4 + 4) {
                        for (x in bx * 4 until bx * 4 + 4) {
                            pixels[y * size + x] = color
                        }
                    }
                }
            }
            AnimatedGifResizer.FrameInput(pixels, delay)
        }
    }
    val overCap = AnimatedGifResizer.encodeFrames(
        noisyFrames(45, 256, 67), 256, 256,
        targetMaxPx = 256, removeBackground = false,
    )
    check(
        "gif nhieu vuot tran duoc thu duoi 800k",
        overCap != null &&
            overCap.bytes.size <=
            AnimatedGifResizer.MAX_OUTPUT_BYTES,
        "size=${overCap?.bytes?.size} " +
            "frames=${overCap?.frameCount} " +
            "wh=${overCap?.width}x${overCap?.height}",
    )
    if (overCap != null) {
        println(
            "INFO over-cap gif: ${overCap.bytes.size} bytes, " +
                "${overCap.frameCount} frame, " +
                "${overCap.width}x${overCap.height}, " +
                "delay tong ${overCap.delaysMs.sum()}ms",
        )
        check(
            "thu tran giu tong thoi luong",
            overCap.delaysMs.sum() in 2_700..3_300,
            "tong=${overCap.delaysMs.sum()}",
        )
    }
    // Video dai 13,03s: 104 frame 192px chu the di chuyen.
    val longFrames = (0 until 104).map { i ->
        val pixels = IntArray(192 * 192) { black }
        val cx = 10 + (i * 3) % 120
        val cy = 30 + (i * 2) % 100
        for (y in cy until cy + 60) {
            for (x in cx until cx + 60) {
                pixels[y * 192 + x] =
                    (0xFF shl 24) or
                    (((i * 37) and 0xFF) shl 16) or
                    (((i * 91) and 0xFF) shl 8) or 0x40
            }
        }
        AnimatedGifResizer.FrameInput(pixels, 125)
    }
    val longGif = AnimatedGifResizer.encodeFrames(
        longFrames, 192, 192, targetMaxPx = 192,
    )
    check(
        "gif 13s du frame duoi tran byte",
        longGif != null &&
            longGif.bytes.size <=
            AnimatedGifResizer.MAX_OUTPUT_BYTES &&
            longGif.delaysMs.sum() in 12_000..14_000,
        "size=${longGif?.bytes?.size} " +
            "frames=${longGif?.frameCount} " +
            "delay=${longGif?.delaysMs?.sum()}",
    )
    if (longGif != null) {
        println(
            "INFO long gif: ${longGif.bytes.size} bytes, " +
                "${longGif.frameCount} frame, " +
                "${longGif.width}x${longGif.height}, " +
                "delay tong ${longGif.delaysMs.sum()}ms",
        )
    }

    // ---- Tester vong 2 (a): cleanup trung noi dung ----
    // A/B dung chung file F (cung sha, 2 vi tri). A nang cap
    // GIF xep F vao hang doi xoa; B tai loi/fallback giu muc
    // cu tro F trong manifest cuoi -> F phai song. Xoa ngay
    // giua luot (ban cu) lam manifest tro file da xoa.
    val sharedF = TelegramStickerLogic.fileName(
        setHash, 1, "aaaa0001", "webp",
    )
    val upgradedA = TelegramStickerLogic.fileName(
        setHash, 1, "aaaa0001", "gif",
    )
    check(
        "hoan xoa: B con tro F thi giu F",
        TelegramStickerLogic.deferredDeletes(
            listOf(sharedF, sharedF),
            listOf(upgradedA, sharedF),
        ).isEmpty(),
    )
    check(
        "hoan xoa: khong ai tro F thi xoa dung mot lan",
        TelegramStickerLogic.deferredDeletes(
            listOf(sharedF, sharedF, "imp_1_0_x.webp"),
            listOf(upgradedA),
        ) == listOf(sharedF, "imp_1_0_x.webp"),
    )
    check(
        "hoan xoa: hang doi rong khong xoa gi",
        TelegramStickerLogic.deferredDeletes(
            emptyList(), listOf(sharedF),
        ).isEmpty(),
    )

    // ---- Tester vong 2 (b): animated-original tran panel ----
    check(
        "animated goc trong tran 800k/256 giu nguyen",
        TelegramStickerLogic.animatedOriginalWithinCap(
            800_000, 256, 256,
        ) && TelegramStickerLogic.animatedOriginalWithinCap(
            120_000, 200, 256,
        ),
    )
    check(
        "animated goc vuot byte phai chuan hoa",
        !TelegramStickerLogic.animatedOriginalWithinCap(
            800_001, 256, 256,
        ),
    )
    check(
        "animated goc vuot canh 256 phai chuan hoa",
        !TelegramStickerLogic.animatedOriginalWithinCap(
            120_000, 512, 512,
        ) && !TelegramStickerLogic.animatedOriginalWithinCap(
            120_000, 257, 100,
        ),
    )
    // GIF goc lon/nhieu: duong resize ep duoi tran nhu convert.
    val bigGif = AnimatedGifResizer.encodeFrames(
        noisyFrames(24, 512, 67), 512, 512,
        targetMaxPx = 512, maxOutputBytes = 16_000_000,
        removeBackground = false,
    )
    check(
        "gif goc mo phong vuot tran panel",
        bigGif != null && (bigGif.bytes.size > 800_000 ||
            bigGif.width > 256),
        "size=${bigGif?.bytes?.size} wh=${bigGif?.width}",
    )
    if (bigGif != null) {
        val shrunk = AnimatedGifResizer.resize(
            bigGif.bytes,
            TelegramStickerLogic.ANIMATED_MAX_PX,
            TelegramStickerLogic.ANIMATED_MAX_BYTES,
        )
        check(
            "gif vuot tran resize duoi 800k/256 con dong",
            shrunk != null &&
                shrunk.bytes.size <= 800_000 &&
                maxOf(shrunk.width, shrunk.height) <= 256 &&
                shrunk.frameCount >= 2,
            "size=${shrunk?.bytes?.size} " +
                "wh=${shrunk?.width}x${shrunk?.height} " +
                "frames=${shrunk?.frameCount}",
        )
        if (shrunk != null) {
            println(
                "INFO animated-original gif: " +
                    "${bigGif.bytes.size} -> " +
                    "${shrunk.bytes.size} bytes, " +
                    "${shrunk.width}x${shrunk.height}, " +
                    "${shrunk.frameCount} frame",
            )
        }
    }

    // ---- Tester vong 2 (c): legacy moi dang thanh cong ----
    check(
        "legacy don moi dang thanh cong",
        listOf(
            "animated-gif", "animated-original",
            "static-original", "static-normalized",
            "static-fallback",
        ).all {
            TelegramStickerLogic.legacyCleanupOnSuccess(it)
        },
    )
    check(
        "legacy khong don khi kind la/that bai",
        !TelegramStickerLogic.legacyCleanupOnSuccess("") &&
            !TelegramStickerLogic.legacyCleanupOnSuccess(
                "unknown",
            ),
    )

    println("telegram import v7.7 harness: $passed pass, $failed fail")
    if (failed > 0) kotlin.system.exitProcess(1)
}
