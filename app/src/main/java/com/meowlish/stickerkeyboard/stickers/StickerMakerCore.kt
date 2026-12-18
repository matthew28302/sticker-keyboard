package com.meowlish.stickerkeyboard.stickers

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Lõi thuần Kotlin của màn Tạo sticker (v3.9): nhận diện định
 * dạng theo magic bytes + thuật toán cắt chủ thể chuẩn mép.
 * Không phụ thuộc Android để harness JVM chạy thật trên ảnh
 * thật (tests/sticker_maker_v39_test.py); Activity chỉ lo đọc
 * file/decode/ML Kit rồi đưa mảng ARGB vào đây.
 *
 * Vì sao không dùng nguyên foregroundBitmap của ML Kit như bản
 * cũ: bitmap đó giữ nguyên mảnh nền sót, quầng màu nền ở mép
 * (lộ rõ trên nền chat tối), lỗ thân trắng bị ăn và chủ thể
 * nhỏ/off-center trong khung vuông. Pipeline ở đây:
 * 1. Alpha khởi tạo từ confidence mask (dốc 0,30 -> 0,75).
 * 2. Vùng chưa chắc (confidence giữa) được matting theo màu:
 *    so khoảng cách màu tới pixel chắc-chủ-thể gần nhất và
 *    chắc-nền gần nhất (lan truyền BFS), trộn 50/50 với mask
 *    để mép bám biên màu thật thay vì biên mask mờ; màu hai
 *    phía quá giống nhau (trắng trên trắng) thì tin mask.
 * 3. Thành phần liên thông alpha >= 0,5: giữ thành phần lớn
 *    nhất + phần tách rời đủ lớn/gần chủ thể (tai, chữ, tia
 *    sáng), bỏ bụi và mảnh nền sót nhỏ/xa/mask không chắc.
 *    Pixel mép mờ chỉ sống trong 2px quanh phần được giữ.
 * 4. Lỗ trong suốt kín trong thân (thân trắng bị mask ăn):
 *    lấp lại màu gốc khi màu lỗ khác màu nền biên, hoặc lỗ
 *    được bao bởi viền tối (thỏ trắng viền đen trên nền
 *    trắng); lỗ chủ ý kiểu donut/quai cốc (màu lỗ = màu nền,
 *    vòng quanh không phải viền tối) giữ trong suốt.
 * 5. Khử quầng: pixel bán trong suốt ở mép được gỡ màu nền
 *    cục bộ theo công thức unblend, hết viền trắng/màu nền
 *    khi gửi vào nền chat tối.
 *
 * ML Kit lỗi/không có Play Services/model chưa tải thì
 * [fromBackgroundFlood] tách nền bằng flood từ biên: cụm màu
 * nền ở biên (nền gradient/2 tông vẫn có cụm phủ), lan theo
 * chi phí minimax (bước màu lớn nhất trên đường đi) nên qua
 * được gradient mượt + nhiễu JPEG nhưng dừng ở viền chủ thể,
 * đồng thời đòi màu gần cụm nền biên để không ăn chủ thể
 * mượt cùng tông. Nền ảnh chụp bận rộn không đủ cụm biên
 * hoặc flood xóa quá ít/quá nhiều thì trả null báo thật,
 * không lưu ảnh vuông gốc làm sticker.
 */
object StickerMakerCore {

    enum class ImageFormat {
        JPEG, PNG, GIF, WEBP, BMP, HEIF, AVIF, TIFF, ICO, UNKNOWN,
    }

    data class Cutout(
        val pixels: IntArray,
        val width: Int,
        val height: Int,
        /** Tỉ lệ pixel alpha >= 128 sau cắt. */
        val keptFraction: Double,
        /** Số thành phần mảnh dư/bụi đã bỏ. */
        val removedFragments: Int,
        /** Số pixel lỗ thân kín đã lấp lại màu gốc. */
        val restoredHolePixels: Int,
        /** Màu nền biên đại diện (null nếu không xác định). */
        val backgroundColor: Int?,
    )

    data class Trimmed(
        val pixels: IntArray,
        val width: Int,
        val height: Int,
    )

    /**
     * Nhận diện định dạng thật theo magic bytes, không tin đuôi
     * file/MIME (ảnh tải từ Zalo/Drive hay bị đổi đuôi .jpg cho
     * WebP/HEIC). HEIF/AVIF nhận qua hộp ftyp + brand.
     */
    fun sniff(bytes: ByteArray): ImageFormat {
        fun at(i: Int): Int =
            if (i < bytes.size) bytes[i].toInt() and 0xFF else -1
        fun ascii(from: Int, len: Int): String =
            if (bytes.size >= from + len) {
                String(bytes, from, len, Charsets.US_ASCII)
            } else {
                ""
            }
        return when {
            at(0) == 0xFF && at(1) == 0xD8 && at(2) == 0xFF ->
                ImageFormat.JPEG
            bytes.size >= 8 && at(0) == 0x89 && ascii(1, 3) == "PNG" ->
                ImageFormat.PNG
            ascii(0, 4) == "GIF8" -> ImageFormat.GIF
            ascii(0, 4) == "RIFF" && ascii(8, 4) == "WEBP" ->
                ImageFormat.WEBP
            ascii(0, 2) == "BM" -> ImageFormat.BMP
            (at(0) == 0x49 && at(1) == 0x49 && at(2) == 0x2A) ||
                (at(0) == 0x4D && at(1) == 0x4D && at(2) == 0x00 &&
                    at(3) == 0x2A) -> ImageFormat.TIFF
            at(0) == 0 && at(1) == 0 && at(2) == 1 && at(3) == 0 ->
                ImageFormat.ICO
            ascii(4, 4) == "ftyp" -> {
                val brands = HashSet<String>()
                brands.add(ascii(8, 4))
                var pos = 16
                while (pos + 4 <= min(bytes.size, 64)) {
                    brands.add(ascii(pos, 4))
                    pos += 4
                }
                when {
                    brands.any { it.startsWith("avif") ||
                        it.startsWith("avis") } -> ImageFormat.AVIF
                    brands.any {
                        it in HEIF_BRANDS
                    } -> ImageFormat.HEIF
                    else -> ImageFormat.UNKNOWN
                }
            }
            else -> ImageFormat.UNKNOWN
        }
    }

    private val HEIF_BRANDS = setOf(
        "heic", "heix", "hevc", "hevx", "heim", "heis",
        "hevm", "hevs", "mif1", "mif2", "msf1", "miaf",
    )

    /**
     * Cắt chủ thể từ confidence mask ML Kit (0..1 từng pixel,
     * cùng kích thước [original] ARGB). Null khi mask không có
     * chủ thể đáng kể.
     */
    fun fromConfidenceMask(
        original: IntArray,
        width: Int,
        height: Int,
        confidence: FloatArray,
    ): Cutout? {
        if (!valid(original, width, height) ||
            confidence.size != width * height
        ) {
            return null
        }
        val conf = FloatArray(confidence.size) {
            confidence[it].coerceIn(0f, 1f)
        }
        return pipeline(
            original, width, height, conf,
            decontaminate = true, floodMode = false,
        )
    }

    /**
     * Ảnh nguồn đã có nền trong suốt (PNG/WebP sticker sẵn):
     * dùng alpha gốc làm confidence, không khử quầng (màu pixel
     * bán trong suốt đã là màu chủ thể), vẫn dọn mảnh dư/lỗ thân.
     */
    fun fromForegroundAlpha(
        original: IntArray,
        width: Int,
        height: Int,
    ): Cutout? {
        if (!valid(original, width, height)) return null
        val conf = FloatArray(original.size) {
            (original[it] ushr 24) / 255f
        }
        return pipeline(
            original, width, height, conf,
            decontaminate = false, floodMode = false,
        )
    }

    /**
     * Tách nền không cần ML Kit cho ảnh nền đặc/gradient/2 tông.
     * Null khi nền quá bận rộn hoặc flood không đáng tin.
     */
    fun fromBackgroundFlood(
        original: IntArray,
        width: Int,
        height: Int,
    ): Cutout? {
        if (!valid(original, width, height) ||
            width < 8 || height < 8
        ) {
            return null
        }
        val total = width * height
        val border = borderIndexes(width, height)
        val transparentBorder = border.count {
            (original[it] ushr 24) < 128
        }
        // Biên trong suốt phần lớn: ảnh đã tách nền sẵn, đường
        // alpha gốc mới đúng; flood ở đây chỉ gây hại.
        if (transparentBorder > border.size / 2) return null

        val clusters = borderClusters(original, border)
        if (clusters.isEmpty()) return null
        val supported = clusters.sumOf { it.support }
        // Cụm màu biên phải phủ ít nhất nửa biên; nền chụp bận
        // rộn (cỏ, phòng, phố) không đạt và bị từ chối thật.
        if (supported < border.size * 0.50) return null
        val clusterColors = clusters.map { it.color }

        fun distToCluster(pixel: Int): Double =
            clusterColors.minOf { colorDistance(pixel, it) }

        // Flood minimax (Dial buckets theo chi phí nguyên
        // 0..441): chi phí một pixel = bước màu lớn nhất trên
        // đường rẻ nhất từ biên. Gradient mượt bước nhỏ nên
        // lan hết nền dù màu trôi xa màu biên; viền chủ thể
        // bước lớn chặn flood; thêm trần khoảng cách tới cụm
        // nền để chủ thể mượt cùng tông không bị ăn dần.
        val inf = Int.MAX_VALUE
        val cost = IntArray(total) { inf }
        val buckets = Array(442) { ArrayDeque<Int>() }
        fun offer(index: Int, newCost: Int) {
            if (newCost >= cost[index] || newCost > MAX_FLOOD_STEP) {
                return
            }
            cost[index] = newCost
            buckets[newCost].addLast(index)
        }
        for (index in border) {
            val p = original[index]
            if ((p ushr 24) < 128 || distToCluster(p) <= 72.0) {
                offer(index, 0)
            }
        }
        var currentCost = 0
        while (currentCost <= MAX_FLOOD_STEP) {
            val bucket = buckets[currentCost]
            while (bucket.isNotEmpty()) {
                val index = bucket.removeFirst()
                if (cost[index] != currentCost) continue
                val x = index % width
                val y = index / width
                val neighbors = intArrayOf(
                    if (x > 0) index - 1 else -1,
                    if (x < width - 1) index + 1 else -1,
                    if (y > 0) index - width else -1,
                    if (y < height - 1) index + width else -1,
                )
                for (n in neighbors) {
                    if (n < 0) continue
                    val p = original[n]
                    if ((p ushr 24) < 128) {
                        offer(n, currentCost)
                        continue
                    }
                    if (distToCluster(p) > 88.0) continue
                    val step = colorDistance(p, original[index])
                        .roundToInt()
                    offer(n, max(currentCost, step))
                }
            }
            currentCost++
        }
        val isBackground = BooleanArray(total) { cost[it] != inf }
        val removed = isBackground.count { it }
        val removedFraction = removed.toDouble() / total
        if (removedFraction < 0.04 || removedFraction > 0.94) {
            return null
        }

        // Dải mép 2px quanh biên flood để pipeline matting theo
        // màu quyết định alpha thay vì cắt cứng 1px răng cưa.
        val confidence = FloatArray(total) {
            if (isBackground[it]) 0f else 1f
        }
        val nearOpposite = boundaryBand(isBackground, width, height, 2)
        for (i in 0 until total) {
            // Lệch về phía chủ thể để nét mỏng (viền chữ, râu,
            // sợi tóc) không bị matting co mất; matting theo
            // màu vẫn quyết định alpha cuối trong dải này.
            if (nearOpposite[i]) {
                confidence[i] = if (isBackground[i]) 0.30f else 0.70f
            }
        }
        val cutout = pipeline(
            original, width, height, confidence,
            decontaminate = true, floodMode = true,
            backgroundColors = clusterColors,
        ) ?: return null
        if (cutout.keptFraction < 0.015 ||
            cutout.keptFraction > 0.96
        ) {
            return null
        }
        return cutout
    }

    /** Cắt sát hộp bao alpha >= 16, chừa đệm tỉ lệ cạnh chủ thể. */
    fun trim(
        pixels: IntArray,
        width: Int,
        height: Int,
        padFraction: Double = 0.04,
    ): Trimmed? {
        if (!valid(pixels, width, height)) return null
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        for (y in 0 until height) {
            for (x in 0 until width) {
                if ((pixels[y * width + x] ushr 24) >= 16) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < 0) return null
        val pad = max(
            4,
            (padFraction * max(maxX - minX + 1, maxY - minY + 1))
                .roundToInt(),
        )
        val x0 = max(0, minX - pad)
        val y0 = max(0, minY - pad)
        val x1 = min(width - 1, maxX + pad)
        val y1 = min(height - 1, maxY + pad)
        val outW = x1 - x0 + 1
        val outH = y1 - y0 + 1
        val out = IntArray(outW * outH)
        for (y in 0 until outH) {
            System.arraycopy(
                pixels, (y0 + y) * width + x0,
                out, y * outW, outW,
            )
        }
        return Trimmed(out, outW, outH)
    }

    // ---------------- Pipeline chung ----------------

    private const val MAX_FLOOD_STEP = 20

    private fun valid(pixels: IntArray, width: Int, height: Int) =
        width > 0 && height > 0 && pixels.size == width * height

    private fun pipeline(
        original: IntArray,
        width: Int,
        height: Int,
        confidence: FloatArray,
        decontaminate: Boolean,
        floodMode: Boolean,
        backgroundColors: List<Int> = emptyList(),
    ): Cutout? {
        val total = width * height
        val sureFg = BooleanArray(total) { confidence[it] >= 0.80f }
        val sureBg = BooleanArray(total) { confidence[it] <= 0.08f }
        if (sureFg.none { it }) {
            // Mask yếu toàn cục: hạ ngưỡng chắc-chủ-thể xuống
            // 0,5, vẫn không có thì không có chủ thể.
            for (i in 0 until total) {
                sureFg[i] = confidence[i] >= 0.5f
            }
            if (sureFg.none { it }) return null
        }
        val alpha = FloatArray(total) {
            ((confidence[it] - 0.30f) / 0.45f).coerceIn(0f, 1f)
        }

        // Matting vùng chưa chắc theo màu lân cận chắc chắn.
        val hasUnknown = (0 until total).any {
            !sureFg[it] && !sureBg[it]
        }
        var nearestBgColor: IntArray? = null
        if (hasUnknown && sureBg.any { it }) {
            val nearestFg = nearestSeedColors(
                sureFg, original, width, height,
            )
            val nearestBg = nearestSeedColors(
                sureBg, original, width, height,
            )
            nearestBgColor = nearestBg
            for (i in 0 until total) {
                if (sureFg[i]) {
                    alpha[i] = 1f
                    continue
                }
                if (sureBg[i]) {
                    alpha[i] = 0f
                    continue
                }
                val dFg = colorDistance(original[i], nearestFg[i])
                val dBg = colorDistance(original[i], nearestBg[i])
                alpha[i] = if (dFg + dBg < 24.0) {
                    // Hai phía gần như cùng màu: màu không phân
                    // xử được, tin confidence mask.
                    alpha[i]
                } else {
                    val colorAlpha = (dBg / (dBg + dFg)).toFloat()
                    (0.5f * alpha[i] + 0.5f * colorAlpha)
                        .coerceIn(0f, 1f)
                }
            }
        } else {
            for (i in 0 until total) {
                if (sureFg[i]) alpha[i] = 1f
                if (sureBg[i]) alpha[i] = 0f
            }
        }

        // Thành phần liên thông phần đục; giữ chủ thể + phần
        // tách rời hợp lệ, bỏ mảnh dư/bụi.
        val opaque = BooleanArray(total) { alpha[it] >= 0.5f }
        val comps = components(opaque, width, height, eightWay = true)
        if (comps.isEmpty()) return null
        val largest = comps.maxByOrNull { it.size } ?: return null
        if (largest.size < max(24, total / 500)) return null
        val dustMax = max(16, (total * 0.0002).roundToInt())
        // Giữ thành phần tách rời theo chuỗi khoảng cách thật:
        // nét chữ/tai/tia sáng sát chủ thể hoặc sát một phần
        // đã giữ (chữ nhiều nét xa dần) được giữ; bụi/mảnh nền
        // ở góc xa bị bỏ dù hộp bao gần hộp bao chủ thể.
        val nearGap = max(12, (max(width, height) * 0.12).roundToInt())
        val kept = BooleanArray(total)
        val keptComps = HashSet<Component>()
        keptComps.add(largest)
        for (i in largest.pixels) kept[i] = true
        val eligible = comps.filter { comp ->
            if (comp === largest) {
                false
            } else {
                val meanConf = comp.pixels.sumOf {
                    confidence[it].toDouble()
                } / comp.size
                comp.size >= dustMax &&
                    (floodMode || meanConf >= 0.55)
            }
        }
        var progressed = true
        while (progressed) {
            progressed = false
            // BFS khoảng cách tới mọi pixel đã giữ hiện tại.
            val distToKept = IntArray(total) { -1 }
            val bfsQueue = IntArray(total)
            var bfsHead = 0
            var bfsTail = 0
            for (i in 0 until total) {
                if (kept[i]) {
                    distToKept[i] = 0
                    bfsQueue[bfsTail++] = i
                }
            }
            while (bfsHead < bfsTail) {
                val index = bfsQueue[bfsHead++]
                if (distToKept[index] >= nearGap) continue
                for (n in neighbors4(index, width, height)) {
                    if (n >= 0 && distToKept[n] < 0) {
                        distToKept[n] = distToKept[index] + 1
                        bfsQueue[bfsTail++] = n
                    }
                }
            }
            for (comp in eligible) {
                if (comp in keptComps) continue
                val nearKept = comp.pixels.any {
                    distToKept[it] in 0..nearGap
                }
                if (comp.size >= total * 0.008 || nearKept) {
                    keptComps.add(comp)
                    for (i in comp.pixels) kept[i] = true
                    progressed = true
                }
            }
        }
        val removedFragments = comps.size - keptComps.size
        // Pixel mép mờ chỉ sống sát phần được giữ (2px); phần
        // đục của thành phần bị bỏ và quầng mờ xa chủ thể xóa.
        val keptDilated = dilate(kept, width, height, 2)
        for (i in 0 until total) {
            if (!keptDilated[i]) alpha[i] = 0f
            if (opaque[i] && !kept[i]) alpha[i] = 0f
        }

        // Màu nền tham chiếu cho quyết định lỗ thân: cụm biên
        // flood, hoặc trung bình màu chắc-nền của mask.
        val bgRefs = if (backgroundColors.isNotEmpty()) {
            backgroundColors
        } else {
            meanColor(original, sureBg)?.let { listOf(it) }
                ?: emptyList()
        }

        // Lấp lỗ kín trong thân bị ăn, giữ lỗ chủ ý.
        var restored = 0
        // Màu lấp cho lỗ RGB=0 (chỉ sống trong lần pipeline này).
        val holeFillColors = HashMap<Int, Int>()
        val transparent = BooleanArray(total) { alpha[it] < 0.5f }
        val holes = components(
            transparent, width, height, eightWay = false,
        )
        val keptArea = kept.count { it }
        for (hole in holes) {
            if (hole.touchesBorder) continue
            if (hole.size > keptArea * 0.45) continue
            var perimeter = 0
            var darkPerimeter = 0
            var holeR = 0L
            var holeG = 0L
            var holeB = 0L
            var holeAlphaSum = 0L
            val adjacentKept = ArrayList<Int>()
            val seenAdj = HashSet<Int>()
            for (i in hole.pixels) {
                val p = original[i]
                holeR += (p shr 16) and 0xFF
                holeG += (p shr 8) and 0xFF
                holeB += p and 0xFF
                holeAlphaSum += p ushr 24
                for (n in neighbors4(i, width, height)) {
                    if (n < 0 || !kept[n] || !seenAdj.add(n)) {
                        continue
                    }
                    perimeter++
                    adjacentKept.add(original[n])
                    if (isDark(original[n])) darkPerimeter++
                }
            }
            if (perimeter == 0) continue
            val holeMean = (0xFF shl 24) or
                ((holeR / hole.size).toInt() shl 16) or
                ((holeG / hole.size).toInt() shl 8) or
                (holeB / hole.size).toInt()
            val distToBg = if (bgRefs.isEmpty()) {
                Double.MAX_VALUE
            } else {
                bgRefs.minOf { colorDistance(holeMean, it) }
            }
            val darkFrac = darkPerimeter.toDouble() / perimeter
            val pinhole = hole.size <= max(16, total / 1000)
            // Màu vòng kề lỗ: lỗ giữa thân có vòng kề cùng
            // màu với lỗ (thân trắng bị mask đục lỗ, vòng
            // quanh vẫn trắng) thì đó là thân bị ăn; lỗ chủ ý
            // donut/quai cốc vòng kề là màu vật, khác hẳn màu
            // nền trong lỗ nên không lấp.
            val adjacentMean = meanColor(
                adjacentKept.toIntArray(),
                BooleanArray(adjacentKept.size) { true },
            )
            val adjacentDist = if (adjacentMean == null) {
                Double.MAX_VALUE
            } else {
                colorDistance(holeMean, adjacentMean)
            }
            // Màu lấp: pixel gốc còn alpha/màu thì giữ gốc;
            // lỗ trong suốt RGB=0 (PNG bị ăn thân) thì lấp màu
            // sáng kề lỗ, không lấp đen.
            val holeHasColor = holeAlphaSum > 16L * hole.size ||
                holeMean and 0xFFFFFF != 0
            val restore = pinhole || distToBg > 42.0 ||
                darkFrac >= 0.45 || adjacentDist <= 36.0 ||
                (!holeHasColor &&
                    medianNearWhite(adjacentKept) != null)
            if (!restore) continue
            val fillColor = if (holeHasColor) {
                null
            } else {
                medianNearWhite(adjacentKept)
                    ?: medianColor(adjacentKept)
            }
            for (i in hole.pixels) {
                alpha[i] = 1f
                kept[i] = true
                if (fillColor != null) {
                    holeFillColors[i] = fillColor
                }
                restored++
            }
        }

        // Lỗ lọt khe viền: flood/mask lọt qua khe hở nhỏ trên
        // viền mỏng (chữ viền đen ruột trắng, thân trắng viền
        // đen trên nền trắng) làm lỗ nối thông với nền nên
        // vòng trên không thấy lỗ kín. Nở mặt nạ giữ 2px bịt
        // khe, thành phần trong suốt thành kín lại; chỉ lấp
        // khi vòng quanh chủ yếu viền tối hoặc cùng màu lỗ —
        // donut/quai cốc/khe tay vòng quanh là màu vật/da,
        // không tối, khác màu lỗ nên giữ trong suốt.
        val sealedKept = dilate(kept, width, height, 2)
        val sealedTransparent = BooleanArray(total) {
            alpha[it] < 0.5f && !sealedKept[it]
        }
        val sealedHoles = components(
            sealedTransparent, width, height, eightWay = false,
        )
        for (hole in sealedHoles) {
            if (hole.touchesBorder) continue
            if (hole.size > keptArea * 0.45) continue
            // Lan lỗ ra vành trong suốt sát viền bị mặt nạ nở
            // che, tối đa 3 bước, không lan ra nền ngoài xa.
            val dist = HashMap<Int, Int>()
            val queue = ArrayDeque<Int>()
            val expanded = ArrayList<Int>()
            for (i in hole.pixels) {
                dist[i] = 0
                queue.addLast(i)
                expanded.add(i)
            }
            while (queue.isNotEmpty()) {
                val index = queue.removeFirst()
                val d = dist[index] ?: 0
                if (d >= 3) continue
                for (n in neighbors4(index, width, height)) {
                    if (n < 0 || dist.containsKey(n)) continue
                    if (alpha[n] >= 0.5f) continue
                    dist[n] = d + 1
                    queue.addLast(n)
                    expanded.add(n)
                }
            }
            var perimeter = 0
            var darkPerimeter = 0
            var holeR = 0L
            var holeG = 0L
            var holeB = 0L
            val adjacentKept = ArrayList<Int>()
            val seenAdj = HashSet<Int>()
            for (i in expanded) {
                val p = original[i]
                holeR += (p shr 16) and 0xFF
                holeG += (p shr 8) and 0xFF
                holeB += p and 0xFF
                for (n in neighbors4(i, width, height)) {
                    if (n < 0 || !kept[n] || !seenAdj.add(n)) {
                        continue
                    }
                    perimeter++
                    adjacentKept.add(original[n])
                    if (isDark(original[n])) darkPerimeter++
                }
            }
            if (perimeter == 0 || expanded.isEmpty()) continue
            val holeMean = (0xFF shl 24) or
                ((holeR / expanded.size).toInt() shl 16) or
                ((holeG / expanded.size).toInt() shl 8) or
                (holeB / expanded.size).toInt()
            val darkFrac = darkPerimeter.toDouble() / perimeter
            val adjacentMean = meanColor(
                adjacentKept.toIntArray(),
                BooleanArray(adjacentKept.size) { true },
            )
            val adjacentDist = if (adjacentMean == null) {
                Double.MAX_VALUE
            } else {
                colorDistance(holeMean, adjacentMean)
            }
            if (darkFrac < 0.45 && adjacentDist > 36.0) continue
            for (i in expanded) {
                if (alpha[i] < 0.5f) {
                    alpha[i] = 1f
                    kept[i] = true
                    restored++
                }
            }
        }

        // Compose + khử quầng màu nền ở pixel bán trong suốt.
        val out = IntArray(total)
        var keptCount = 0
        for (i in 0 until total) {
            var a = alpha[i]
            if (a < 0.03f) a = 0f
            if (a > 0.97f) a = 1f
            if (a == 0f) continue
            val alphaByte = (a * 255f).roundToInt().coerceIn(1, 255)
            if (alphaByte >= 128) keptCount++
            val fill = holeFillColors.remove(i)
            val rgb = when {
                fill != null -> fill and 0xFFFFFF
                decontaminate && a < 0.97f &&
                    nearestBgColor != null ->
                    unblend(original[i], nearestBgColor[i], a)
                else -> original[i] and 0xFFFFFF
            }
            out[i] = (alphaByte shl 24) or rgb
        }
        val keptFraction = keptCount.toDouble() / total
        if (keptFraction < 0.003) return null
        return Cutout(
            pixels = out,
            width = width,
            height = height,
            keptFraction = keptFraction,
            removedFragments = removedFragments,
            restoredHolePixels = restored,
            backgroundColor = bgRefs.firstOrNull(),
        )
    }

    private fun unblend(pixel: Int, background: Int, alpha: Float): Int {
        fun channel(shift: Int): Int {
            val src = (pixel shr shift) and 0xFF
            val bg = (background shr shift) and 0xFF
            val fg = (src - (1f - alpha) * bg) / alpha
            // Kẹp mềm: unblend vọt quá xa là dấu hiệu màu nền
            // cục bộ sai; kéo về gần màu gốc thay vì cháy màu.
            val clamped = fg.coerceIn(0f, 255f)
            val sane = if (kotlin.math.abs(clamped - src) > 96f) {
                (clamped + src) / 2f
            } else {
                clamped
            }
            return sane.roundToInt().coerceIn(0, 255)
        }
        return (channel(16) shl 16) or (channel(8) shl 8) or
            channel(0)
    }

    // ---------------- Thành phần / hình thái ----------------

    private class Component(
        val pixels: IntArray,
        val minX: Int,
        val minY: Int,
        val maxX: Int,
        val maxY: Int,
        val touchesBorder: Boolean,
    ) {
        val size: Int get() = pixels.size
    }

    private fun components(
        mask: BooleanArray,
        width: Int,
        height: Int,
        eightWay: Boolean,
    ): List<Component> {
        val total = width * height
        val label = IntArray(total) { -1 }
        val stack = IntArray(total)
        val result = ArrayList<Component>()
        for (start in 0 until total) {
            if (!mask[start] || label[start] >= 0) continue
            var stackSize = 0
            val pixels = ArrayList<Int>()
            var minX = width
            var minY = height
            var maxX = -1
            var maxY = -1
            var touches = false
            stack[stackSize++] = start
            label[start] = start
            while (stackSize > 0) {
                val index = stack[--stackSize]
                pixels.add(index)
                val x = index % width
                val y = index / width
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                if (x == 0 || y == 0 ||
                    x == width - 1 || y == height - 1
                ) {
                    touches = true
                }
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        if (!eightWay && dx != 0 && dy != 0) continue
                        val nx = x + dx
                        val ny = y + dy
                        if (nx !in 0 until width ||
                            ny !in 0 until height
                        ) {
                            continue
                        }
                        val n = ny * width + nx
                        if (mask[n] && label[n] < 0) {
                            label[n] = start
                            stack[stackSize++] = n
                        }
                    }
                }
            }
            result.add(
                Component(
                    pixels.toIntArray(), minX, minY, maxX, maxY,
                    touches,
                ),
            )
        }
        return result
    }

    private fun List<Int>.toIntArray(): IntArray {
        val out = IntArray(size)
        for (i in indices) out[i] = this[i]
        return out
    }

    private fun dilate(
        mask: BooleanArray,
        width: Int,
        height: Int,
        radius: Int,
    ): BooleanArray {
        var current = mask
        repeat(radius) {
            val next = current.copyOf()
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val index = y * width + x
                    if (current[index]) continue
                    if ((x > 0 && current[index - 1]) ||
                        (x < width - 1 && current[index + 1]) ||
                        (y > 0 && current[index - width]) ||
                        (y < height - 1 && current[index + width])
                    ) {
                        next[index] = true
                    }
                }
            }
            current = next
        }
        return current
    }

    /** Pixel cách biên giữa hai lớp tối đa [radius] bước. */
    private fun boundaryBand(
        isBackground: BooleanArray,
        width: Int,
        height: Int,
        radius: Int,
    ): BooleanArray {
        val total = width * height
        val dist = IntArray(total) { -1 }
        val queue = IntArray(total)
        var head = 0
        var tail = 0
        for (i in 0 until total) {
            val x = i % width
            val y = i / width
            val boundary =
                (x > 0 && isBackground[i - 1] != isBackground[i]) ||
                    (x < width - 1 &&
                        isBackground[i + 1] != isBackground[i]) ||
                    (y > 0 && isBackground[i - width] !=
                        isBackground[i]) ||
                    (y < height - 1 &&
                        isBackground[i + width] != isBackground[i])
            if (boundary) {
                dist[i] = 0
                queue[tail++] = i
            }
        }
        while (head < tail) {
            val index = queue[head++]
            if (dist[index] >= radius) continue
            for (n in neighbors4(index, width, height)) {
                if (n >= 0 && dist[n] < 0) {
                    dist[n] = dist[index] + 1
                    queue[tail++] = n
                }
            }
        }
        return BooleanArray(total) { dist[it] in 0..radius }
    }

    /** Màu của hạt giống chắc chắn gần nhất cho mọi pixel (BFS). */
    private fun nearestSeedColors(
        seeds: BooleanArray,
        pixels: IntArray,
        width: Int,
        height: Int,
    ): IntArray {
        val total = width * height
        val nearest = IntArray(total)
        val seen = BooleanArray(total)
        val queue = IntArray(total)
        var head = 0
        var tail = 0
        for (i in 0 until total) {
            if (seeds[i]) {
                seen[i] = true
                nearest[i] = pixels[i]
                queue[tail++] = i
            }
        }
        while (head < tail) {
            val index = queue[head++]
            for (n in neighbors4(index, width, height)) {
                if (n >= 0 && !seen[n]) {
                    seen[n] = true
                    nearest[n] = nearest[index]
                    queue[tail++] = n
                }
            }
        }
        return nearest
    }

    private fun neighbors4(
        index: Int,
        width: Int,
        height: Int,
    ): IntArray {
        val x = index % width
        val y = index / width
        return intArrayOf(
            if (x > 0) index - 1 else -1,
            if (x < width - 1) index + 1 else -1,
            if (y > 0) index - width else -1,
            if (y < height - 1) index + width else -1,
        )
    }

    // ---------------- Màu ----------------

    private fun colorDistance(a: Int, b: Int): Double {
        val dr = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
        val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
        val db = (a and 0xFF) - (b and 0xFF)
        return sqrt((dr * dr + dg * dg + db * db).toDouble())
    }

    private fun isDark(pixel: Int): Boolean =
        ((pixel shr 16) and 0xFF) <= 110 &&
            ((pixel shr 8) and 0xFF) <= 110 &&
            (pixel and 0xFF) <= 110

    private fun meanColor(
        pixels: IntArray,
        mask: BooleanArray,
    ): Int? {
        var r = 0L
        var g = 0L
        var b = 0L
        var count = 0L
        for (i in pixels.indices) {
            if (!mask[i]) continue
            r += (pixels[i] shr 16) and 0xFF
            g += (pixels[i] shr 8) and 0xFF
            b += pixels[i] and 0xFF
            count++
        }
        if (count == 0L) return null
        return (0xFF shl 24) or ((r / count).toInt() shl 16) or
            ((g / count).toInt() shl 8) or (b / count).toInt()
    }

    private fun medianColor(colors: List<Int>): Int? {
        if (colors.isEmpty()) return null
        fun median(shift: Int): Int {
            val values = colors.map { (it shr shift) and 0xFF }
                .sorted()
            return values[values.size / 2]
        }
        return (0xFF shl 24) or (median(16) shl 16) or
            (median(8) shl 8) or median(0)
    }

    private fun medianNearWhite(colors: List<Int>): Int? =
        medianColor(
            colors.filter {
                ((it shr 16) and 0xFF) >= 225 &&
                    ((it shr 8) and 0xFF) >= 225 &&
                    (it and 0xFF) >= 225
            },
        )

    private class Cluster(var color: Int, var support: Int)

    private fun borderIndexes(width: Int, height: Int): IntArray {
        val indexes = ArrayList<Int>(2 * width + 2 * height)
        for (x in 0 until width) {
            indexes.add(x)
            indexes.add((height - 1) * width + x)
        }
        for (y in 1 until height - 1) {
            indexes.add(y * width)
            indexes.add(y * width + width - 1)
        }
        return indexes.toIntArray()
    }

    /**
     * Cụm màu biên: gom tham lam theo khoảng cách <= 40 tới tâm
     * cụm (tâm cập nhật trung bình chạy), giữ cụm phủ >= 3%
     * biên, tối đa 8 cụm lớn nhất. Gradient dọc có màu trung
     * gian ở biên trái/phải nên nhiều cụm phủ kín dải màu.
     */
    private fun borderClusters(
        pixels: IntArray,
        border: IntArray,
    ): List<Cluster> {
        val opaque = border.filter { (pixels[it] ushr 24) >= 128 }
        if (opaque.isEmpty()) return emptyList()
        val clusters = ArrayList<Cluster>()
        val sums = ArrayList<LongArray>()
        for (index in opaque) {
            val p = pixels[index]
            var best = -1
            var bestDist = Double.MAX_VALUE
            for (i in clusters.indices) {
                val d = colorDistance(p, clusters[i].color)
                if (d < bestDist) {
                    bestDist = d
                    best = i
                }
            }
            if (best >= 0 && bestDist <= 40.0) {
                val cluster = clusters[best]
                cluster.support++
                val sum = sums[best]
                sum[0] = sum[0] + ((p shr 16) and 0xFF)
                sum[1] = sum[1] + ((p shr 8) and 0xFF)
                sum[2] = sum[2] + (p and 0xFF)
                cluster.color = (0xFF shl 24) or
                    ((sum[0] / cluster.support).toInt() shl 16) or
                    ((sum[1] / cluster.support).toInt() shl 8) or
                    (sum[2] / cluster.support).toInt()
            } else if (clusters.size < 24) {
                clusters.add(Cluster(p or (0xFF shl 24), 1))
                sums.add(
                    longArrayOf(
                        ((p shr 16) and 0xFF).toLong(),
                        ((p shr 8) and 0xFF).toLong(),
                        (p and 0xFF).toLong(),
                    ),
                )
            }
        }
        return clusters
            .filter { it.support >= border.size * 0.03 }
            .sortedByDescending { it.support }
            .take(8)
    }
}
