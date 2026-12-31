package com.meowlish.stickerkeyboard.stickers

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Logic thuần chuẩn hoá import Telegram (v7.7), tách khỏi
 * Android để harness test độc lập được.
 *
 * Bài học đo thật 01/01/2027 trên hai bộ user báo:
 * - MemePhuc: 120/120 tĩnh WebP 512x512 alpha gốc — file gốc
 *   đúng, lỗi nằm ở thứ tự panel (mtime giảm dần đảo ngược
 *   bộ) và thiếu file khi tải lỗi không bổ sung đúng vị trí.
 * - Webp_25CAT: 72/117 video .webm + 44/117 động .tgs +
 *   1 tĩnh. Đường cũ bỏ file gốc video, nhập ảnh thumbnail
 *   tĩnh 320px (động .tgs lỗi thì thumbnail 128px) nên phần
 *   lớn bộ sai định dạng: mất chuyển động, nhỏ, có khi đục
 *   nền. Chuẩn hoá mới: luôn tải file GỐC, phân loại theo
 *   magic bytes (không tin cờ isAnimated/isVideo một mình),
 *   video/động đổi GIF giữ chuyển động, tĩnh giữ alpha +
 *   tỉ lệ, không cắt/méo, cạnh dài chuẩn gửi 384..512.
 */
object TelegramStickerLogic {

    /** Cạnh dài tối thiểu của sticker tĩnh đã chuẩn hoá. */
    const val STATIC_MIN_PX = 384

    /** Cạnh dài tối đa của sticker tĩnh (chuẩn Telegram/app). */
    const val STATIC_MAX_PX = 512

    /** Cạnh dài GIF động nhập vào (đường gửi thu tiếp 240). */
    const val ANIMATED_MAX_PX = 256

    /** Loại file gốc nhận diện theo magic bytes. */
    enum class SourceKind {
        STATIC_WEBP, STATIC_PNG, STATIC_JPG, ANIMATED_GIF,
        ANIMATED_WEBP, TGS, WEBM, UNKNOWN,
    }

    /** Phân loại file tải về theo nội dung thật. */
    fun classify(bytes: ByteArray): SourceKind {
        if (bytes.size < 12) return SourceKind.UNKNOWN
        fun u8(i: Int): Int = bytes[i].toInt() and 0xFF
        fun ascii(from: Int, len: Int): String =
            String(bytes, from, len, Charsets.US_ASCII)
        return when {
            // .tgs = gzip chứa Lottie JSON.
            u8(0) == 0x1F && u8(1) == 0x8B -> SourceKind.TGS
            // .webm = EBML header 1A 45 DF A3.
            u8(0) == 0x1A && u8(1) == 0x45 &&
                u8(2) == 0xDF && u8(3) == 0xA3 -> SourceKind.WEBM
            ascii(0, 4) == "RIFF" && ascii(8, 4) == "WEBP" ->
                if (isAnimatedWebP(bytes)) {
                    SourceKind.ANIMATED_WEBP
                } else {
                    SourceKind.STATIC_WEBP
                }
            u8(0) == 0x89 && ascii(1, 3) == "PNG" ->
                SourceKind.STATIC_PNG
            u8(0) == 0xFF && u8(1) == 0xD8 && u8(2) == 0xFF ->
                SourceKind.STATIC_JPG
            ascii(0, 4) == "GIF8" -> SourceKind.ANIMATED_GIF
            else -> SourceKind.UNKNOWN
        }
    }

    /** WebP động: VP8X có cờ animation (bit 0x02) hoặc ANMF. */
    private fun isAnimatedWebP(bytes: ByteArray): Boolean {
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val type = String(bytes, pos, 4, Charsets.US_ASCII)
            val len = (bytes[pos + 4].toInt() and 0xFF) or
                ((bytes[pos + 5].toInt() and 0xFF) shl 8) or
                ((bytes[pos + 6].toInt() and 0xFF) shl 16) or
                ((bytes[pos + 7].toInt() and 0xFF) shl 24)
            if (len < 0 || pos + 8 + len > bytes.size) return false
            when (type) {
                "ANMF", "ANIM" -> return true
                "VP8X" -> {
                    if (len >= 1 &&
                        bytes[pos + 8].toInt() and 0x02 != 0
                    ) {
                        return true
                    }
                }
                "VP8 ", "VP8L" -> return false
            }
            pos += 8 + len + (len and 1)
        }
        return false
    }

    /**
     * Kích thước tĩnh đích: giữ nguyên tỉ lệ (không méo/cắt),
     * cạnh dài đưa về [STATIC_MIN_PX]..[STATIC_MAX_PX].
     * Trả null khi đã trong chuẩn (giữ byte gốc, không
     * re-encode làm mất alpha/chất lượng).
     */
    fun staticTargetSize(width: Int, height: Int): Pair<Int, Int>? {
        if (width <= 0 || height <= 0) return null
        val longSide = max(width, height)
        if (longSide in STATIC_MIN_PX..STATIC_MAX_PX) return null
        val target = if (longSide < STATIC_MIN_PX) {
            STATIC_MIN_PX
        } else {
            STATIC_MAX_PX
        }
        val scale = target.toDouble() / longSide
        return max(1, (width * scale).roundToInt()) to
            max(1, (height * scale).roundToInt())
    }

    /** Hạng chất lượng kết quả nhập 1 sticker (cao = tốt hơn),
     *  dùng khi nhập lại: bản tốt hơn thay bản cũ cùng sticker,
     *  bản kém hơn không ghi đè bản tốt đã có. */
    fun qualityRank(kind: String): Int = when (kind) {
        // Động giữ chuyển động / tĩnh gốc chuẩn.
        "animated-gif", "animated-original",
        "static-original" -> 3
        // Tĩnh đã chuẩn hoá kích thước (thumbnail phóng lên,
        // emoji nhỏ) — đúng dáng gửi nhưng nguồn nhỏ.
        "static-normalized" -> 2
        // Ảnh tĩnh dự phòng của sticker động/video.
        "static-fallback" -> 1
        else -> 0
    }

    /**
     * Tên file xác định theo bộ + vị trí + sticker: nhập lại
     * cùng bộ ra đúng tên cũ (bổ sung phần thiếu, thay bản
     * kém), panel sắp theo vị trí gốc của bộ Telegram thay
     * vì mtime đảo ngược. [setHash]/[uidHash] là hex ngắn do
     * nơi gọi băm (không chứa tên bộ/uid thô trong tên file).
     */
    fun fileName(
        setHash: String,
        index: Int,
        uidHash: String,
        extension: String,
    ): String = "tg_%s_%03d_%s.%s".format(
        setHash, index, uidHash, extension,
    )

    private val ORDERED_NAME = Regex(
        "^tg_([0-9a-f]{6})_(\\d{3,})_[0-9a-f]+\\.[a-z0-9]+$",
    )

    /**
     * Khóa sắp xếp panel cho file Telegram đã chuẩn hoá:
     * (hash bộ, vị trí trong bộ). null = file nhập thường
     * (ZIP/WhatsApp/ảnh lẻ) giữ nguyên cách sắp cũ.
     */
    fun orderKey(fileName: String): Pair<String, Int>? {
        val match = ORDERED_NAME.matchEntire(fileName.lowercase())
            ?: return null
        return match.groupValues[1] to
            (match.groupValues[2].toIntOrNull() ?: return null)
    }
}
