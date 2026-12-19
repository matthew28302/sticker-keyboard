package com.meowlish.stickerkeyboard.stickers

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Sửa sticker trắng bị "ăn" mất thân thành trong suốt (v3.5,
 * lỗi user báo 18:04 18/12/2026: thỏ 7 màu khóc cầu vồng gửi
 * Telegram thành nhân vật đen đặc viền trắng to).
 *
 * Nguyên nhân gốc đo được trên file thật, KHÔNG phải encoder
 * GIF/palette/premultiply: sticker user bấm là PNG tĩnh
 * `buon_khoc-cau-vong.png` 512x512 trong bộ thỏ 7 màu đã
 * import — thân trắng của thỏ trong file nguồn đã là một lỗ
 * trong suốt KÍN (17,7% canvas, alpha 0, còn sót viền trắng
 * mờ alpha 1..127 quanh lỗ, viền tối + quầng trắng còn
 * nguyên). Panel nền sáng nên thân trong suốt trông như
 * trắng; Telegram nền tối lộ nền chat xuyên qua thân thành
 * đen, quầng trắng của sticker lộ rõ. 14/72 PNG bộ thỏ bị
 * cùng kiểu (thân/tai trắng bị ăn khi crawl tách nền), trong
 * khi 10 GIF thỏ thân trắng đục nguyên (11-48% pixel trắng
 * đục) và 74/74 GIF Loopy/thỏ/Bubu/Mochi không có lỗ thân.
 * Đường gửi cũ giữ nguyên alpha nguồn nên lỗi đi thẳng tới
 * app đích ở mọi app nền tối (Telegram/Zalo/Messenger/
 * WhatsApp), tĩnh lẫn GIF nếu nguồn bị ăn.
 *
 * Cách sửa: nhận diện lỗ trong suốt kín là thân sáng bị ăn
 * rồi lấp lại màu sáng của viền kề, giữ nguyên mọi pixel
 * còn lại (màu gốc, viền tối, quầng sticker, nền trong suốt
 * nối biên). Tiêu chí đo trên 4 bộ thật + 852 sticker đóng
 * gói (0 dương tính giả ở bộ đóng gói, khe tay Loopy
 * `chu_okay` và lỗ chủ ý Mochi sách/phao bơi đều bị loại):
 * - Lỗ kín (không nối biên canvas), diện tích 0,35-60%.
 * - Nhánh viền mờ còn sót (PNG crawl): vòng pixel đục kề lỗ
 *   >=70% gần trắng, pixel mờ trong lỗ (nếu có) >=70% RGB
 *   gần trắng, và vòng ở khoảng cách 1,6-3,4% cạnh ngắn có
 *   >=30% pixel tối (viền nhân vật) + >=5% gần trắng (quầng
 *   sticker) — "sandwich" trắng-viền tối-quầng. Khe tay
 *   Loopy vòng đó 0% tối nên không lấp; lỗ sách/phao Mochi
 *   vòng kề 0% trắng nên không lấp.
 * - Nhánh alpha nhị phân (GIF thân bị ăn, không pixel mờ):
 *   vòng kề >=60% tối (viền nhân vật sát lỗ, không còn
 *   viền mờ trắng đẩy viền tối ra xa như PNG), vòng xa
 *   sandwich viền tối + quầng trắng chiếm >=60% và trắng
 *   >=10% (viền dày thì vòng xa còn tối, viền mỏng thì
 *   quầng trắng trội). Lỗ donut/mug chủ ý vòng kề là màu
 *   vật; lỗ khe sách/tay vòng xa tối+trắng chỉ ~47% nên
 *   giữ trong suốt.
 * [closeRadius] > 0 (chỉ dùng sau khi tách nền đục của GIF):
 * nở mặt nạ đục để bịt khe hở nhỏ trên viền — flood tách
 * nền lọt qua khe viền ăn thân cùng màu nền thì lỗ thân nối
 * biên qua khe hẹp, mặt nạ nở làm nó kín lại để nhận diện,
 * lấp màu nền đã chốt + lan ra vành sát viền; chỉ lấp pixel
 * vốn trong suốt, không đụng pixel đục. Ảnh đã trong suốt
 * sẵn không nở mặt nạ (tránh lấp vịnh hẹp chủ ý tay/thân).
 *
 * Thuần Kotlin trên mảng ARGB để dùng chung: Service sửa
 * sticker tĩnh/WebP khung đầu trước khi transcode, và
 * AnimatedGifResizer sửa mọi frame GIF (kể cả GIF <=240 vốn
 * giữ nguyên byte gốc và GIF nền đục tách nền bị lọt khe).
 */
object StickerAlphaRepair {

    private const val ALPHA_THRESHOLD = 128
    private const val MIN_HOLE_FRACTION = 0.0035
    private const val MAX_HOLE_FRACTION = 0.60

    /**
     * Lấp các lỗ thân sáng bị ăn trong [pixels] (ARGB, sửa tại
     * chỗ trên bản sao của caller). Trả số pixel đã lấp
     * (0 = không sửa, caller giữ nguyên file/byte gốc).
     */
    fun repair(
        pixels: IntArray,
        width: Int,
        height: Int,
        closeRadius: Int = 0,
        leakedFillColor: Int? = null,
    ): Int {
        if (width <= 0 || height <= 0 ||
            pixels.size != width * height
        ) {
            return 0
        }
        val total = width * height
        // Mặt nạ trong suốt dùng để gắn nhãn thành phần. Sau
        // tách nền đục, nở mặt nạ đục closeRadius để bịt khe
        // hở trên viền (closing nở+co không bịt được khe trên
        // viền mỏng): lỗ thân bị flood lọt qua khe thành
        // thành phần kín trong mặt nạ đã nở, vành trong suốt
        // sát viền được lan lấp thêm khi chốt lấp bên dưới.
        val labelTransparent = BooleanArray(total) {
            (pixels[it] ushr 24) < ALPHA_THRESHOLD
        }
        if (closeRadius > 0) {
            val opaque = BooleanArray(total) { !labelTransparent[it] }
            val dilated = dilate(opaque, width, height, closeRadius)
            for (i in 0 until total) {
                labelTransparent[i] = !dilated[i]
            }
        }
        val label = IntArray(total) { -1 }
        val stack = IntArray(total)
        // Buffer thành phần/lỗ dùng lại mọi thành phần (v3.9 tốc
        // độ): bản cũ ArrayList<Int> boxing từng pixel trong suốt
        // của nền (thành phần chạm biên chiếm phần lớn canvas,
        // lặp lại mọi frame GIF).
        val compBuf = IntArray(total)
        val holeBuf = IntArray(total)
        var filled = 0
        val minSide = min(width, height)
        val ringInner = max(2, (0.016 * minSide).roundToInt())
        val ringOuter = max(
            ringInner + 2, (0.034 * minSide).roundToInt(),
        )
        for (start in 0 until total) {
            if (!labelTransparent[start] || label[start] >= 0) continue
            // BFS một thành phần trong suốt (4-connect).
            var stackSize = 0
            var compSize = 0
            var touchesBorder = false
            stack[stackSize++] = start
            label[start] = start
            while (stackSize > 0) {
                val index = stack[--stackSize]
                compBuf[compSize++] = index
                val x = index % width
                val y = index / width
                if (x == 0 || y == 0 ||
                    x == width - 1 || y == height - 1
                ) {
                    touchesBorder = true
                }
                if (x > 0) {
                    val n = index - 1
                    if (labelTransparent[n] && label[n] < 0) {
                        label[n] = start
                        stack[stackSize++] = n
                    }
                }
                if (x < width - 1) {
                    val n = index + 1
                    if (labelTransparent[n] && label[n] < 0) {
                        label[n] = start
                        stack[stackSize++] = n
                    }
                }
                if (y > 0) {
                    val n = index - width
                    if (labelTransparent[n] && label[n] < 0) {
                        label[n] = start
                        stack[stackSize++] = n
                    }
                }
                if (y < height - 1) {
                    val n = index + width
                    if (labelTransparent[n] && label[n] < 0) {
                        label[n] = start
                        stack[stackSize++] = n
                    }
                }
            }
            if (touchesBorder) continue
            // Chỉ xét pixel VỐN trong suốt trong thành phần
            // (mặt nạ nở có thể gồm cả pixel đục ở khe viền).
            var holeSize = 0
            for (i in 0 until compSize) {
                val index = compBuf[i]
                if ((pixels[index] ushr 24) < ALPHA_THRESHOLD) {
                    holeBuf[holeSize++] = index
                }
            }
            // Lan lỗ ra vành trong suốt sát viền bị mặt nạ nở
            // che (closeRadius > 0) TRƯỚC khi đo vòng kề/vòng
            // xa: BFS qua pixel vốn trong suốt tối đa
            // closeRadius+2 bước từ lõi lỗ, không lan ra nền
            // ngoài qua khe viền xa. Không nở mặt nạ thì lỗ
            // là nguyên thành phần.
            if (closeRadius > 0) {
                val seen = BooleanArray(total)
                val queue = IntArray(total)
                val dist = IntArray(total)
                var qHead = 0
                var qTail = 0
                val coreSize = holeSize
                for (i in 0 until coreSize) {
                    val index = holeBuf[i]
                    seen[index] = true
                    queue[qTail++] = index
                }
                while (qHead < qTail) {
                    val index = queue[qHead++]
                    if (dist[index] >= closeRadius + 2) continue
                    val x = index % width
                    val y = index / width
                    val neighbors = intArrayOf(
                        if (x > 0) index - 1 else -1,
                        if (x < width - 1) index + 1 else -1,
                        if (y > 0) index - width else -1,
                        if (y < height - 1) index + width else -1,
                    )
                    for (n in neighbors) {
                        if (n < 0 || seen[n]) continue
                        if ((pixels[n] ushr 24) >= ALPHA_THRESHOLD) {
                            continue
                        }
                        seen[n] = true
                        dist[n] = dist[index] + 1
                        queue[qTail++] = n
                        holeBuf[holeSize++] = n
                    }
                }
            }
            val areaFraction = holeSize.toDouble() / total
            if (areaFraction < MIN_HOLE_FRACTION ||
                areaFraction > MAX_HOLE_FRACTION
            ) {
                continue
            }
            val fillColor = eatenFillColor(
                pixels, width, height, holeBuf, holeSize,
                ringInner, ringOuter,
                if (closeRadius > 0) leakedFillColor else null,
                areaFraction,
            ) ?: continue
            for (i in 0 until holeSize) {
                val index = holeBuf[i]
                val p = pixels[index]
                val alpha = p ushr 24
                pixels[index] = if (alpha in 1 until ALPHA_THRESHOLD &&
                    isNearWhite(p)
                ) {
                    // Pixel mờ trắng còn sót: giữ RGB gốc, chỉ
                    // nâng alpha thành đục để viền mượt như cũ.
                    (0xFF shl 24) or (p and 0xFFFFFF)
                } else {
                    fillColor
                }
                filled++
            }
        }
        return filled
    }

    /**
     * Tách nền đục đồng nhất của sticker TĨNH (v4.2): PNG/WebP/
     * JPG nhập nền trắng/đen nguyên khối gửi đi thành ảnh vuông
     * nền trắng/đen to chiếm tin nhắn, trong khi GIF động đã
     * được tách nền ở AnimatedGifResizer từ v3.4. Cùng tiêu chí
     * chặt như GIF: biên đục >=90%, >=85% biên gần màu trung vị
     * biên (<=36), flood từ biên qua vùng nối thông + khử quầng
     * 3 lớp, vùng xóa 3-95% canvas. Nền gradient/ảnh chụp biên
     * không đồng nhất thì không đụng (trả 0, giữ nguyên gốc).
     * Sửa tại chỗ, trả số pixel đã thành trong suốt.
     */
    fun removeUniformBackground(
        pixels: IntArray,
        width: Int,
        height: Int,
    ): Int {
        if (width <= 0 || height <= 0 ||
            pixels.size != width * height
        ) {
            return 0
        }
        val total = width * height
        val borderSize = 2 * width + 2 * height
        val histR = IntArray(256)
        val histG = IntArray(256)
        val histB = IntArray(256)
        var opaqueBorder = 0
        fun borderPixel(index: Int) {
            val p = pixels[index]
            if ((p ushr 24) >= ALPHA_THRESHOLD) {
                opaqueBorder++
                histR[(p shr 16) and 0xFF]++
                histG[(p shr 8) and 0xFF]++
                histB[p and 0xFF]++
            }
        }
        for (x in 0 until width) {
            borderPixel(x)
            borderPixel((height - 1) * width + x)
        }
        for (y in 0 until height) {
            borderPixel(y * width)
            borderPixel(y * width + width - 1)
        }
        if (opaqueBorder < borderSize * 0.9) return 0
        fun median(hist: IntArray): Int {
            val target = opaqueBorder / 2
            var cumulative = 0
            for (v in 0..255) {
                cumulative += hist[v]
                if (cumulative > target) return v
            }
            return 255
        }
        val bgR = median(histR)
        val bgG = median(histG)
        val bgB = median(histB)
        fun distSq(p: Int): Int {
            val dr = ((p shr 16) and 0xFF) - bgR
            val dg = ((p shr 8) and 0xFF) - bgG
            val db = (p and 0xFF) - bgB
            return dr * dr + dg * dg + db * db
        }
        var uniform = 0
        fun borderUniform(index: Int) {
            val p = pixels[index]
            if ((p ushr 24) >= ALPHA_THRESHOLD &&
                distSq(p) <= 36 * 36
            ) {
                uniform++
            }
        }
        for (x in 0 until width) {
            borderUniform(x)
            borderUniform((height - 1) * width + x)
        }
        for (y in 0 until height) {
            borderUniform(y * width)
            borderUniform(y * width + width - 1)
        }
        if (uniform < opaqueBorder * 0.85) return 0

        val visited = BooleanArray(total)
        val stack = IntArray(total)
        var stackSize = 0
        var removed = 0
        fun tryPush(index: Int) {
            if (visited[index]) return
            val p = pixels[index]
            if ((p ushr 24) < ALPHA_THRESHOLD) return
            if (distSq(p) > 36 * 36) return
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
            removed++
            val x = index % width
            val y = index / width
            if (x > 0) tryPush(index - 1)
            if (x < width - 1) tryPush(index + 1)
            if (y > 0) tryPush(index - width)
            if (y < height - 1) tryPush(index + width)
        }
        // Khử quầng anti-alias sát vùng đã xóa, ngưỡng nới dần.
        val fringe = IntArray(total)
        for (threshold in intArrayOf(60, 92, 124)) {
            var fringeSize = 0
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val index = y * width + x
                    if (visited[index]) continue
                    val p = pixels[index]
                    if ((p ushr 24) < ALPHA_THRESHOLD) continue
                    if (distSq(p) > threshold * threshold) continue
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
                visited[fringe[i]] = true
                removed++
            }
        }
        val fraction = removed.toDouble() / total
        if (fraction !in 0.03..0.95) return 0
        for (i in 0 until total) {
            if (visited[i]) pixels[i] = 0
        }
        return removed
    }

    private fun isNearWhite(pixel: Int): Boolean =
        ((pixel shr 16) and 0xFF) >= 235 &&
            ((pixel shr 8) and 0xFF) >= 235 &&
            (pixel and 0xFF) >= 235

    private fun isDark(pixel: Int): Boolean =
        ((pixel shr 16) and 0xFF) <= 120 &&
            ((pixel shr 8) and 0xFF) <= 120 &&
            (pixel and 0xFF) <= 120

    /**
     * Màu lấp nếu [hole] đúng là thân sáng bị ăn, null nếu
     * lỗ trong suốt chủ ý/không đủ bằng chứng sandwich.
     */
    private fun eatenFillColor(
        pixels: IntArray,
        width: Int,
        height: Int,
        hole: IntArray,
        holeSize: Int,
        ringInner: Int,
        ringOuter: Int,
        leakedFillColor: Int?,
        areaFraction: Double,
    ): Int? {
        val total = width * height
        val inHole = BooleanArray(total)
        for (i in 0 until holeSize) inHole[hole[i]] = true
        // Vòng kề: pixel đục sát lỗ.
        var adjOpaque = 0
        var adjWhite = 0
        var adjDark = 0
        var adjWhiteColors = IntArray(256)
        var adjWhiteColorCount = 0
        val seenAdj = BooleanArray(total)
        for (hi in 0 until holeSize) {
            val index = hole[hi]
            val x = index % width
            val y = index / width
            val neighbors = intArrayOf(
                if (x > 0) index - 1 else -1,
                if (x < width - 1) index + 1 else -1,
                if (y > 0) index - width else -1,
                if (y < height - 1) index + width else -1,
            )
            for (n in neighbors) {
                if (n < 0 || inHole[n] || seenAdj[n]) continue
                seenAdj[n] = true
                val p = pixels[n]
                if ((p ushr 24) < ALPHA_THRESHOLD) continue
                adjOpaque++
                if (isNearWhite(p)) {
                    adjWhite++
                    if (adjWhiteColorCount == adjWhiteColors.size) {
                        adjWhiteColors = adjWhiteColors.copyOf(
                            adjWhiteColors.size * 2,
                        )
                    }
                    adjWhiteColors[adjWhiteColorCount++] = p
                }
                if (isDark(p)) adjDark++
            }
        }
        if (adjOpaque == 0) return null
        val adjWhiteFrac = adjWhite.toDouble() / adjOpaque
        val adjDarkFrac = adjDark.toDouble() / adjOpaque
        // Pixel mờ trong lỗ: dấu vết viền trắng bị ăn dở.
        var semiCount = 0
        var semiWhite = 0
        for (hi in 0 until holeSize) {
            val p = pixels[hole[hi]]
            val alpha = p ushr 24
            if (alpha in 1 until ALPHA_THRESHOLD) {
                semiCount++
                if (isNearWhite(p)) semiWhite++
            }
        }
        val semiWhiteFrac = if (semiCount == 0) {
            null
        } else {
            semiWhite.toDouble() / semiCount
        }
        // Vòng xa sandwich: BFS khoảng cách từ lỗ, xét pixel
        // đục ở [ringInner, ringOuter] — viền tối nhân vật +
        // quầng trắng sticker nằm ở đó với thân bị ăn.
        val distance = IntArray(total) { -1 }
        val queue = IntArray(total)
        var qHead = 0
        var qTail = 0
        for (hi in 0 until holeSize) {
            val index = hole[hi]
            distance[index] = 0
            queue[qTail++] = index
        }
        var ringOpaque = 0
        var ringDark = 0
        var ringWhite = 0
        while (qHead < qTail) {
            val index = queue[qHead++]
            val d = distance[index]
            if (d >= ringInner) {
                val p = pixels[index]
                if ((p ushr 24) >= ALPHA_THRESHOLD) {
                    ringOpaque++
                    if (isDark(p)) ringDark++
                    if (isNearWhite(p)) ringWhite++
                }
            }
            if (d >= ringOuter) continue
            val x = index % width
            val y = index / width
            if (x > 0 && distance[index - 1] < 0) {
                distance[index - 1] = d + 1
                queue[qTail++] = index - 1
            }
            if (x < width - 1 && distance[index + 1] < 0) {
                distance[index + 1] = d + 1
                queue[qTail++] = index + 1
            }
            if (y > 0 && distance[index - width] < 0) {
                distance[index - width] = d + 1
                queue[qTail++] = index - width
            }
            if (y < height - 1 && distance[index + width] < 0) {
                distance[index + width] = d + 1
                queue[qTail++] = index + width
            }
        }
        if (ringOpaque == 0) return null
        val ringDarkFrac = ringDark.toDouble() / ringOpaque
        val ringWhiteFrac = ringWhite.toDouble() / ringOpaque
        val fringeBranch = adjWhiteFrac >= 0.70 &&
            (semiWhiteFrac == null || semiWhiteFrac >= 0.70) &&
            ringDarkFrac >= 0.30 && ringWhiteFrac >= 0.05
        val binaryBranch = semiCount < 20 &&
            adjDarkFrac >= 0.60 &&
            ringWhiteFrac >= 0.10 &&
            ringDarkFrac + ringWhiteFrac >= 0.60
        // Nhánh flood lọt khe viền sau tách nền đục: thân
        // cùng màu nền bị flood ăn qua khe hở nhỏ trên viền,
        // closing bịt khe làm lỗ kín lại; nguồn nền đục không
        // có quầng trắng nên sandwich trắng không áp dụng —
        // lỗ lớn, vòng kề + vòng xa chủ yếu viền tối, lấp
        // đúng màu nền đã chốt (thân vốn cùng màu đó). Lỗ
        // donut/mug nền đục vẫn đục màu nền trong lỗ (flood
        // không tới) nên không bị nhánh này đụng.
        val leakedBranch = leakedFillColor != null &&
            areaFraction >= 0.02 &&
            adjDarkFrac >= 0.50 && ringDarkFrac >= 0.50
        if (leakedBranch) return leakedFillColor
        if (!fringeBranch && !binaryBranch) return null
        // Màu lấp = trung vị màu vòng kề gần trắng (thân kem/
        // trắng ngà giữ đúng tông), không có thì trắng thuần.
        if (adjWhiteColorCount == 0) return 0xFFFFFFFF.toInt()
        fun medianChannel(shift: Int): Int {
            // Histogram 256 mức: cùng giá trị sorted[size/2].
            val hist = IntArray(256)
            for (i in 0 until adjWhiteColorCount) {
                hist[(adjWhiteColors[i] shr shift) and 0xFF]++
            }
            val target = adjWhiteColorCount / 2
            var cumulative = 0
            for (v in 0..255) {
                cumulative += hist[v]
                if (cumulative > target) return v
            }
            return 255
        }
        return (0xFF shl 24) or (medianChannel(16) shl 16) or
            (medianChannel(8) shl 8) or medianChannel(0)
    }

    /** Nở mặt nạ [radius] bước 4-connect. */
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

}
