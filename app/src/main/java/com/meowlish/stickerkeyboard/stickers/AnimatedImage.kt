package com.meowlish.stickerkeyboard.stickers

import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.zip.CRC32

/**
 * Nhận diện ảnh động/tĩnh bằng cách đọc chính nội dung file (không đoán
 * theo đuôi file hay MIME khai báo) — v2.4 sửa lỗi sticker KLIPY động
 * gửi đi thành tĩnh:
 *
 * - GIF: đếm Image Descriptor (0x2C) ở cấp block theo đúng cấu trúc
 *   GIF89a (header, Logical Screen Descriptor, Global Color Table,
 *   extension/image/trailer, sub-block). >= 2 frame là động. Không đếm
 *   byte 0x2C thô vì byte đó xuất hiện cả trong dữ liệu nén.
 * - WebP: duyệt chunk RIFF; có chunk "ANIM" hoặc VP8X bật cờ animation
 *   (bit 0x02 của byte cờ) hoặc >= 2 chunk "ANMF" là động.
 * - PNG: chunk "acTL" (APNG) trước IDAT với num_frames >= 2 là động.
 *
 * Code thuần đọc byte, không thư viện mới. File lỗi/cụt thì coi là
 * tĩnh (đường gửi tĩnh cũ), không đoán động.
 *
 * Vòng 5 v3.3 (T5): [detectFormat]/[mimeOf] chỉ nhận file HOÀN CHỈNH
 * về cấu trúc (chunk/block/box duyệt tới cuối, có dữ liệu ảnh thật),
 * không nhận header-only/cụt: PNG đủ chữ ký 8 byte + IHDR/IDAT/IEND
 * + CRC, GIF đủ frame + trailer, JPEG đủ SOF/SOS + EOI, WebP RIFF
 * khớp kích thước + chunk ảnh, BMP đủ pixel, HEIC/HEIF/AVIF đủ
 * ftyp + meta/iprp + mdat, TIFF đủ IFD + strip/tile, ICO đủ entry +
 * dữ liệu ảnh nhúng, JXL container đủ hộp, SVG đủ thẻ đóng. Brand
 * video (mp42/isom...) không thành AVIF/HEIC dù compatible chứa
 * brand ảnh: compatible chỉ xét khi major là brand chung
 * mif1/mif2/msf1/heif. File nhận diện được nhưng cụt (cấu trúc đúng
 * tới chỗ hết byte) phân biệt bằng [isTruncatedImage] để đường
 * clipboard coi là lỗi thoáng qua, đọc lại khi provider ghi xong,
 * thay vì lưu entry hỏng rồi giữ dấu đã-thấy vĩnh viễn.
 * [detectFormatHead]/[mimeOfHead] là bản chỉ đọc header cho chỗ chỉ
 * có đầu file (cache KLIPY đọc 16 byte, kích thước/động từ head).
 *
 * Vòng 6 v3.3 (U1-U3): TIFF kiểm Strip/TileByteCounts mọi
 * trang, mẫu cấu trúc tối thiểu không dữ liệu ảnh thật bị
 * loại cố định (inflate PNG, giải mã LZW GIF, giải mã Huffman
 * JPEG baseline, payload khung WebP, BMP planes/bpp thật,
 * HEIC/AVIF ispe/codec/iloc/mdat, ICO ảnh nhúng hoàn chỉnh,
 * JXL size/metadata header, SVG well-formed có nội dung vẽ),
 * tiền tố magic dở dang mọi định dạng là transient.
 *
 * Vòng 7 v3.3 (V1/V3 + lỗi nhỏ): mọi tiền tố SVG thật là
 * transient (cắt trong opener CDATA/comment/PI, BOM UTF-8
 * dở, UTF-16 cắt lẻ byte/opener), HEIC/HEIF extent toàn
 * idat không cần mdat + hdlr pict + ipma có association
 * thật, PNG palette index trong PLTE, SVG defs-only không
 * tính vẽ, ALPH payload hằng bị loại, TIFF strip nén
 * LZW/PackBits/Deflate/JPEG giải ra đủ byte raw, JPEG
 * progressive phủ đủ DC + AC 1..63 ở al=0, BMP RLE giải
 * mã kiểm bounds/EOF.
 *
 * Vòng 8 v3.3 (W1/W2): SVG gốc/phần tử có tiền tố
 * namespace (<svg:svg><svg:rect/></svg:svg>) được nhận
 * theo tên local (stack vẫn khớp nguyên tên đầy đủ, QName
 * hỏng như a:b:rect không tính vẽ), tiền tố cắt giữa tên
 * gốc còn khả năng thành (prefix:)svg là transient; quét
 * DOCTYPE tôn trọng quote đơn/đôi + comment/PI trong
 * internal subset nên entity chứa ]/> trong quote không
 * đóng DOCTYPE sớm, mọi tiền tố của mẫu đó là transient.
 */
object AnimatedImage {

    enum class Format {
        GIF, WEBP, PNG, JPEG, BMP, HEIC, HEIF, AVIF, TIFF, ICO,
        JXL, SVG, UNKNOWN,
    }

    /** Kết quả kiểm cấu trúc đầy đủ của một ứng viên ảnh. */
    private enum class Structure { COMPLETE, TRUNCATED, INVALID }

    /**
     * Định dạng thật của file hoàn chỉnh theo cấu trúc nội dung.
     * Ngoài 4 định dạng sticker gốc, nhận thêm BMP/HEIC/HEIF/AVIF
     * (ảnh copy từ máy ảnh/trình duyệt) + TIFF/ICO/JPEG XL/SVG để
     * đường clipboard không phải tin MIME khai báo: bytes rác mà
     * getType khai image-star bị loại, ảnh thật các định dạng này
     * vẫn vào lịch sử không cần fallback getType. Header-only/cụt
     * trả UNKNOWN (xem [isTruncatedImage]).
     */
    fun detectFormat(bytes: ByteArray): Format {
        val (format, structure) = validateComplete(bytes)
        return if (structure == Structure.COMPLETE) {
            format
        } else {
            Format.UNKNOWN
        }
    }

    /**
     * true khi bytes nhận diện được là ảnh nhưng cấu trúc cụt
     * (đúng tới chỗ hết byte: thiếu IEND/trailer/EOI/pixel/mdat/
     * thẻ đóng...). Đường clipboard coi là lỗi thoáng qua để
     * passive đọc lại khi file hoàn chỉnh; bytes rác sai cấu trúc
     * trả false (lỗi cố định, không retry vô ích).
     */
    fun isTruncatedImage(bytes: ByteArray): Boolean =
        validateComplete(bytes).second == Structure.TRUNCATED

    /** MIME đúng nội dung file hoàn chỉnh, null nếu lạ/cụt/hỏng. */
    fun mimeOf(bytes: ByteArray): String? =
        mimeOfFormat(detectFormat(bytes))

    /**
     * Định dạng theo header đầu file (chưa kiểm phần còn lại).
     * Chỉ dùng khi caller chỉ có đầu file: cache KLIPY đọc 16 byte,
     * [dimensions]/[isAnimated] đọc header. Không dùng để quyết
     * định lưu clipboard (đó là [mimeOf] + [isTruncatedImage]).
     */
    fun detectFormatHead(bytes: ByteArray): Format {
        if (isGifHeader(bytes)) return Format.GIF
        if (bytes.size >= 12 &&
            ascii(bytes, 0, 4) == "RIFF" &&
            ascii(bytes, 8, 4) == "WEBP"
        ) return Format.WEBP
        if (isPngSignature(bytes)) return Format.PNG
        if (bytes.size >= 4 &&
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte() &&
            isKnownJpegMarker(bytes[3].toInt() and 0xFF)
        ) return Format.JPEG
        if (isBmpHeader(bytes)) return Format.BMP
        isoBmffHeadFormat(bytes)?.let { return it }
        if (isTiffHeader(bytes)) return Format.TIFF
        if (bytes.size >= 6 &&
            bytes[0] == 0.toByte() && bytes[1] == 0.toByte() &&
            bytes[2] == 1.toByte() && bytes[3] == 0.toByte() &&
            le16(bytes, 4) > 0
        ) return Format.ICO
        if (isJxlHeader(bytes)) return Format.JXL
        if (isSvgHead(bytes)) return Format.SVG
        return Format.UNKNOWN
    }

    /** MIME theo header đầu file, null nếu không nhận diện được. */
    fun mimeOfHead(bytes: ByteArray): String? =
        mimeOfFormat(detectFormatHead(bytes))

    private fun mimeOfFormat(format: Format): String? = when (format) {
        Format.GIF -> "image/gif"
        Format.WEBP -> "image/webp"
        Format.PNG -> "image/png"
        Format.JPEG -> "image/jpeg"
        Format.BMP -> "image/bmp"
        Format.HEIC -> "image/heic"
        Format.HEIF -> "image/heif"
        Format.AVIF -> "image/avif"
        Format.TIFF -> "image/tiff"
        Format.ICO -> "image/x-icon"
        Format.JXL -> "image/jxl"
        Format.SVG -> "image/svg+xml"
        Format.UNKNOWN -> null
    }

    /**
     * MIME theo nội dung thật của file trên đĩa. File <= 16 MB đọc
     * trọn để kiểm cấu trúc đầy đủ; file lớn hơn chỉ đọc 8 KB đầu
     * theo header (sticker/clipboard trong app đều dưới trần này).
     */
    fun mimeOfFile(file: File): String? {
        return try {
            if (!file.isFile || file.length() == 0L) {
                null
            } else if (file.length() <= 16L * 1024 * 1024) {
                mimeOf(file.readBytes())
            } else {
                val head = ByteArray(8192)
                val read = file.inputStream().use { it.read(head) }
                if (read <= 0) null else mimeOfHead(head.copyOf(read))
            }
        } catch (e: Exception) {
            null
        }
    }

    // ---------- Kiểm cấu trúc đầy đủ (T5 + vòng 6 U1-U3) ----------
    // Vòng 6: mẫu cấu trúc tối thiểu không dữ liệu ảnh thật bị
    // loại cố định (PNG inflate IDAT đúng kích thước raw, GIF
    // giải mã LZW đủ pixel, JPEG có DQT/DHT + giải mã Huffman
    // baseline, WebP payload khung thật, BMP planes/bpp thật +
    // đủ pixel, HEIC/AVIF đủ ispe/codec/iloc/mdat, TIFF kiểm
    // Strip/TileByteCounts mọi trang, ICO validate ảnh nhúng,
    // JXL parse size/metadata header, SVG well-formed + có nội
    // dung). Tiền tố khớp magic dở dang của mọi định dạng là
    // TRUNCATED (transient) để passive đọc lại khi file hoàn
    // chỉnh; cấu trúc đã đóng mà dữ liệu hỏng là INVALID (cố
    // định) để caption được cứu/thử URI kế.

    private fun validateComplete(
        bytes: ByteArray,
    ): Pair<Format, Structure> {
        if (bytes.isEmpty()) return Format.UNKNOWN to Structure.INVALID
        // Thứ tự theo chữ ký đặc trưng; mỗi validator tự phân biệt
        // cụt (đúng tới hết byte) với rác sai cấu trúc, trả null
        // khi chữ ký/tiền tố không phải của định dạng đó.
        gifStructure(bytes)?.let { return Format.GIF to it }
        webpStructure(bytes)?.let { return Format.WEBP to it }
        pngStructure(bytes)?.let { return Format.PNG to it }
        jpegStructure(bytes)?.let { return Format.JPEG to it }
        bmpStructure(bytes)?.let { return Format.BMP to it }
        tiffStructure(bytes)?.let { return Format.TIFF to it }
        icoStructure(bytes)?.let { return Format.ICO to it }
        jxlStructure(bytes)?.let { return Format.JXL to it }
        isoBmffStructure(bytes)?.let { return it }
        svgStructure(bytes)?.let { return Format.SVG to it }
        return Format.UNKNOWN to Structure.INVALID
    }

    private fun ascii(bytes: ByteArray, offset: Int, len: Int): String =
        if (offset + len <= bytes.size) {
            String(bytes, offset, len, Charsets.US_ASCII)
        } else {
            ""
        }

    /** true khi bytes là tiền tố đúng (dở dang) của chữ ký sig. */
    private fun isSignaturePrefix(
        bytes: ByteArray,
        sig: ByteArray,
    ): Boolean = bytes.size < sig.size &&
        sig.copyOf(bytes.size).contentEquals(bytes)

    private fun isGifHeader(bytes: ByteArray): Boolean =
        bytes.size >= 6 &&
            ascii(bytes, 0, 3) == "GIF" &&
            bytes[3] == '8'.code.toByte() &&
            (bytes[4] == '7'.code.toByte() ||
                bytes[4] == '9'.code.toByte()) &&
            bytes[5] == 'a'.code.toByte()

    /**
     * GIF: header + LSD + block walk, mỗi frame giải mã LZW đủ
     * đúng w*h pixel, trailer là byte cuối. Frame không data
     * sub-block / LZW thiếu pixel mà trailer đã đóng là INVALID.
     */
    private fun gifStructure(bytes: ByteArray): Structure? {
        if (!isGifHeader(bytes)) {
            val sig87 = "GIF87a".toByteArray(Charsets.US_ASCII)
            val sig89 = "GIF89a".toByteArray(Charsets.US_ASCII)
            return if (isSignaturePrefix(bytes, sig87) ||
                isSignaturePrefix(bytes, sig89)
            ) {
                Structure.TRUNCATED
            } else {
                null
            }
        }
        if (bytes.size < 13) return Structure.TRUNCATED
        val width = le16(bytes, 6)
        val height = le16(bytes, 8)
        if (width <= 0 || height <= 0 ||
            width.toLong() * height > 100_000_000L
        ) {
            return Structure.INVALID
        }
        var pos = 13
        val packed = bytes[10].toInt() and 0xFF
        if (packed and 0x80 != 0) {
            pos += 3 * (1 shl ((packed and 0x07) + 1))
            if (pos > bytes.size) return Structure.TRUNCATED
        }
        var frames = 0
        while (true) {
            if (pos >= bytes.size) return Structure.TRUNCATED
            when (bytes[pos].toInt() and 0xFF) {
                0x3B -> {
                    return if (frames >= 1 && pos == bytes.size - 1) {
                        Structure.COMPLETE
                    } else {
                        Structure.INVALID
                    }
                }
                0x21 -> {
                    if (pos + 2 > bytes.size) {
                        return Structure.TRUNCATED
                    }
                    pos = skipSubBlocks(bytes, pos + 2)
                        ?: return Structure.TRUNCATED
                }
                0x2C -> {
                    if (pos + 10 > bytes.size) {
                        return Structure.TRUNCATED
                    }
                    val w = le16(bytes, pos + 5)
                    val h = le16(bytes, pos + 7)
                    if (w <= 0 || h <= 0 ||
                        w.toLong() * h > 100_000_000L
                    ) {
                        return Structure.INVALID
                    }
                    val imgPacked = bytes[pos + 9].toInt() and 0xFF
                    pos += 10
                    if (imgPacked and 0x80 != 0) {
                        pos += 3 * (1 shl ((imgPacked and 0x07) + 1))
                        if (pos > bytes.size) {
                            return Structure.TRUNCATED
                        }
                    }
                    if (pos >= bytes.size) return Structure.TRUNCATED
                    val lzwMin = bytes[pos].toInt() and 0xFF
                    if (lzwMin !in 2..8) return Structure.INVALID
                    pos += 1
                    val dataStart = pos
                    pos = skipSubBlocks(bytes, pos)
                        ?: return Structure.TRUNCATED
                    if (!gifLzwValid(
                            bytes, dataStart, pos, w, h, lzwMin,
                        )
                    ) {
                        return Structure.INVALID
                    }
                    frames++
                }
                else -> return Structure.INVALID
            }
        }
    }

    /**
     * Giải mã LZW của một frame GIF (chỉ đếm pixel, không dựng
     * ảnh): mã đầu là clear code, mọi mã trong từ điển, tổng
     * pixel đúng w*h, kết thúc bằng EOI hoặc hết data đúng lúc
     * đủ pixel; byte thừa sau EOI là hỏng.
     */
    private fun gifLzwValid(
        bytes: ByteArray,
        start: Int,
        end: Int,
        width: Int,
        height: Int,
        minCodeSize: Int,
    ): Boolean {
        // Gom payload các sub-block (bỏ byte độ dài + terminator).
        val data = java.io.ByteArrayOutputStream()
        var p = start
        while (p < end) {
            val len = bytes[p].toInt() and 0xFF
            p += 1
            if (len == 0) break
            if (p + len > end) return false
            data.write(bytes, p, len)
            p += len
        }
        val payload = data.toByteArray()
        if (payload.isEmpty()) return false
        val expected = width.toLong() * height
        val clear = 1 shl minCodeSize
        val eoi = clear + 1
        var dictSize = eoi + 1
        var codeSize = minCodeSize + 1
        val lengths = IntArray(4096)
        for (i in 0 until clear) lengths[i] = 1
        var bitPos = 0L
        val totalBits = payload.size.toLong() * 8
        fun readCode(): Int? {
            if (bitPos + codeSize > totalBits) return null
            var value = 0
            for (i in 0 until codeSize) {
                val bitIndex = bitPos + i
                val byte = payload[(bitIndex / 8).toInt()]
                    .toInt() and 0xFF
                val bit = (byte shr (bitIndex % 8).toInt()) and 1
                value = value or (bit shl i)
            }
            bitPos += codeSize
            return value
        }
        var prev = -1
        var output = 0L
        var sawClear = false
        while (true) {
            val code = readCode() ?: break
            when {
                code == clear -> {
                    sawClear = true
                    dictSize = eoi + 1
                    codeSize = minCodeSize + 1
                    prev = -1
                }
                code == eoi -> {
                    // Sau EOI chỉ còn bit đệm trong byte cuối.
                    return sawClear && output == expected &&
                        totalBits - bitPos < 8
                }
                !sawClear -> return false
                prev < 0 -> {
                    if (code >= clear) return false
                    output += 1
                    prev = code
                }
                else -> {
                    val entryLength: Int = when {
                        code < dictSize -> lengths[code]
                        code == dictSize -> lengths[prev] + 1
                        else -> return false
                    }
                    output += entryLength
                    if (output > expected) return false
                    if (dictSize < 4096) {
                        lengths[dictSize] = lengths[prev] + 1
                        dictSize++
                        if (dictSize == (1 shl codeSize) &&
                            codeSize < 12
                        ) {
                            codeSize++
                        }
                    }
                    prev = code
                }
            }
            if (output > expected) return false
        }
        return sawClear && output == expected
    }

    private fun isPngSignature(bytes: ByteArray): Boolean {
        val sig = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        )
        return bytes.size >= 8 &&
            bytes.copyOfRange(0, 8).contentEquals(sig)
    }

    /**
     * PNG: chữ ký 8 byte + chunk walk + CRC + IHDR hợp lệ theo
     * tổ hợp bitDepth/colorType + PLTE khi palette + IDAT liên
     * tục inflate ra đúng dữ liệu raw (kể cả Adam7) với filter
     * byte hợp lệ + IEND cuối file. IDAT rỗng/rác mà IEND đã
     * đóng là INVALID.
     */
    private fun pngStructure(bytes: ByteArray): Structure? {
        val sig = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        )
        if (!isPngSignature(bytes)) {
            return if (isSignaturePrefix(bytes, sig)) {
                Structure.TRUNCATED
            } else {
                null
            }
        }
        var pos = 8
        var first = true
        var width = 0L
        var height = 0L
        var bitDepth = 0
        var colorType = -1
        var interlace = 0
        var sawPlte = false
        var plteCount = 0L
        var sawIdat = false
        var idatEnded = false
        val idatRanges = mutableListOf<Pair<Int, Int>>()
        while (true) {
            if (pos + 8 > bytes.size) return Structure.TRUNCATED
            val len = be32(bytes, pos)
            if (len > Int.MAX_VALUE) return Structure.INVALID
            val type = ascii(bytes, pos + 4, 4)
            if (!type.all { it in 'A'..'Z' || it in 'a'..'z' }) {
                return Structure.INVALID
            }
            val dataStart = pos + 8
            val dataEnd = dataStart + len
            if (dataEnd + 4 > bytes.size) return Structure.TRUNCATED
            val crc = CRC32()
            crc.update(bytes, pos + 4, 4 + len.toInt())
            if (crc.value != be32(bytes, dataEnd.toInt())) {
                return Structure.INVALID
            }
            if (first) {
                if (type != "IHDR" || len != 13L) {
                    return Structure.INVALID
                }
                width = be32(bytes, dataStart)
                height = be32(bytes, dataStart + 4)
                bitDepth = bytes[dataStart + 8].toInt() and 0xFF
                colorType = bytes[dataStart + 9].toInt() and 0xFF
                interlace = bytes[dataStart + 12].toInt() and 0xFF
                val depthOk = when (colorType) {
                    0 -> bitDepth in setOf(1, 2, 4, 8, 16)
                    2, 4, 6 -> bitDepth in setOf(8, 16)
                    3 -> bitDepth in setOf(1, 2, 4, 8)
                    else -> false
                }
                if (width !in 1..100_000 || height !in 1..100_000 ||
                    width * height > 100_000_000L || !depthOk ||
                    bytes[dataStart + 10] != 0.toByte() ||
                    bytes[dataStart + 11] != 0.toByte() ||
                    interlace !in 0..1
                ) {
                    return Structure.INVALID
                }
                first = false
            } else if (type == "IHDR") {
                return Structure.INVALID
            }
            // Chunk critical lạ: decoder đúng chuẩn phải từ chối.
            if (type[0] in 'A'..'Z' &&
                type !in setOf("IHDR", "PLTE", "IDAT", "IEND")
            ) {
                return Structure.INVALID
            }
            when (type) {
                "PLTE" -> {
                    if (sawIdat || sawPlte || len % 3L != 0L ||
                        len !in 3..768 ||
                        len / 3 > (1L shl bitDepth)
                    ) {
                        return Structure.INVALID
                    }
                    sawPlte = true
                    plteCount = len / 3
                }
                "IDAT" -> {
                    if (idatEnded) return Structure.INVALID
                    if (colorType == 3 && !sawPlte) {
                        return Structure.INVALID
                    }
                    sawIdat = true
                    if (len > 0) {
                        idatRanges += dataStart to len.toInt()
                    }
                }
                "IEND" -> {
                    if (len != 0L || !sawIdat ||
                        dataEnd + 4 != bytes.size.toLong()
                    ) {
                        return Structure.INVALID
                    }
                    return if (pngIdatValid(
                            bytes, idatRanges, width, height,
                            bitDepth, colorType, interlace,
                            plteCount,
                        )
                    ) {
                        Structure.COMPLETE
                    } else {
                        Structure.INVALID
                    }
                }
                else -> if (sawIdat) idatEnded = true
            }
            pos = (dataEnd + 4).toInt()
        }
    }

    /**
     * Inflate toàn bộ IDAT (zlib): stream phải kết thúc đúng
     * cuối IDAT, sản lượng đúng kích thước raw kỳ vọng theo
     * kích thước/bitDepth/colorType/interlace, filter byte mỗi
     * hàng trong 0..4, và ảnh palette mọi index pixel phải
     * nằm trong PLTE (index vượt bảng màu là hỏng cố định).
     * Chạy streaming, không cấp phát theo kích thước khai báo
     * (chống zip bomb).
     */
    private fun pngIdatValid(
        bytes: ByteArray,
        ranges: List<Pair<Int, Int>>,
        width: Long,
        height: Long,
        bitDepth: Int,
        colorType: Int,
        interlace: Int,
        plteCount: Long,
    ): Boolean {
        if (ranges.isEmpty()) return false
        if (colorType == 3 && plteCount <= 0) return false
        val channels = when (colorType) {
            0, 3 -> 1
            2 -> 3
            4 -> 2
            else -> 4
        }
        val bitsPerPixel = channels * bitDepth
        // Từng hàng raw: (độ dài gồm filter byte, số pixel).
        val rows = mutableListOf<Pair<Long, Long>>()
        if (interlace == 0) {
            val row = 1 + (width * bitsPerPixel + 7) / 8
            repeat(height.toInt()) { rows += row to width }
        } else {
            val passes = arrayOf(
                intArrayOf(0, 0, 8, 8), intArrayOf(4, 0, 8, 8),
                intArrayOf(0, 4, 4, 8), intArrayOf(2, 0, 4, 4),
                intArrayOf(0, 2, 2, 4), intArrayOf(1, 0, 2, 2),
                intArrayOf(0, 1, 1, 2),
            )
            for ((x0, y0, dx, dy) in passes) {
                if (width <= x0 || height <= y0) continue
                val passW = (width - x0 + dx - 1) / dx
                val passH = (height - y0 + dy - 1) / dy
                val row = 1 + (passW * bitsPerPixel + 7) / 8
                repeat(passH.toInt()) { rows += row to passW }
            }
        }
        val expected = rows.sumOf { it.first }
        if (expected <= 0 || expected > 512L * 1024 * 1024) {
            return false
        }
        val samplesPerByte = if (colorType == 3) {
            8 / bitDepth
        } else {
            1
        }
        val indexMask = (1 shl bitDepth) - 1
        val inflater = java.util.zip.Inflater()
        try {
            val buffer = ByteArray(64 * 1024)
            var produced = 0L
            var rangeIndex = 0
            var rowIndex = 0
            var rowPos = 0L
            while (!inflater.finished()) {
                if (inflater.needsInput()) {
                    if (rangeIndex >= ranges.size) return false
                    val (off, len) = ranges[rangeIndex++]
                    inflater.setInput(bytes, off, len)
                }
                if (inflater.needsDictionary()) return false
                val n = inflater.inflate(buffer)
                if (n == 0) {
                    if (inflater.finished()) break
                    if (!inflater.needsInput()) return false
                    continue
                }
                for (i in 0 until n) {
                    if (rowIndex >= rows.size) return false
                    val (rowLen, pixelCount) = rows[rowIndex]
                    val value = buffer[i].toInt() and 0xFF
                    if (rowPos == 0L) {
                        if (value > 4) return false
                    } else if (colorType == 3) {
                        for (s in 0 until samplesPerByte) {
                            val sample = (rowPos - 1) *
                                samplesPerByte + s
                            if (sample >= pixelCount) break
                            val shift = 8 -
                                bitDepth * (s + 1)
                            val index = (value shr shift) and
                                indexMask
                            if (index >= plteCount) {
                                return false
                            }
                        }
                    }
                    rowPos++
                    if (rowPos == rowLen) {
                        rowIndex++
                        rowPos = 0
                    }
                }
                produced += n
                if (produced > expected) return false
            }
            // Stream zlib kết thúc đúng cuối IDAT: không thừa
            // byte chưa đọc, không còn range chưa nạp.
            return produced == expected &&
                inflater.remaining == 0 &&
                rangeIndex == ranges.size
        } catch (e: Exception) {
            return false
        } finally {
            inflater.end()
        }
    }

    private fun isKnownJpegMarker(marker: Int): Boolean =
        marker == 0x01 || marker in 0xC0..0xFE

    private fun isSofMarker(marker: Int): Boolean =
        marker in setOf(
            0xC0, 0xC1, 0xC2, 0xC3, 0xC5, 0xC6, 0xC7,
            0xC9, 0xCA, 0xCB, 0xCD, 0xCE, 0xCF,
        )

    private class JpegComponent(
        val id: Int,
        val h: Int,
        val v: Int,
        val tq: Int,
    )

    private class HuffTable(
        val counts: IntArray,
        val symbols: IntArray,
    ) {
        val minCode = IntArray(17) { -1 }
        val maxCode = IntArray(17) { -1 }
        val valPtr = IntArray(17)

        init {
            var code = 0
            var index = 0
            for (len in 1..16) {
                if (counts[len - 1] > 0) {
                    valPtr[len] = index
                    minCode[len] = code
                    index += counts[len - 1]
                    code += counts[len - 1]
                    maxCode[len] = code - 1
                }
                code = code shl 1
            }
        }
    }

    /**
     * JPEG: marker walk đủ SOF + DQT + DHT (hoặc DAC cho
     * arithmetic) + SOS có entropy thật + EOI cuối file.
     * Baseline/extended sequential Huffman 8-bit giải mã
     * Huffman đủ MCU (kể cả restart marker) nên SOS không
     * entropy / entropy rác ngắn bị INVALID; progressive/
     * lossless/arithmetic kiểm bảng + tham số scan + entropy
     * không rỗng. Cụt giữa segment/entropy (chưa EOI) là
     * TRUNCATED.
     */
    private fun jpegStructure(bytes: ByteArray): Structure? {
        if (bytes.size < 2 ||
            bytes[0] != 0xFF.toByte() || bytes[1] != 0xD8.toByte()
        ) {
            return if (bytes.size == 1 &&
                bytes[0] == 0xFF.toByte()
            ) {
                Structure.TRUNCATED
            } else {
                null
            }
        }
        var pos = 2
        var sofMarker = -1
        var precision = 0
        var imgW = 0
        var imgH = 0
        var components: List<JpegComponent> = emptyList()
        val quantTables = mutableSetOf<Int>()
        val huffTables = mutableMapOf<Int, HuffTable>()
        var sawDac = false
        var restartInterval = 0
        var scans = 0
        // Scan progressive đã thấy: (ss, se, ah, al, component
        // ids) để kiểm phủ đủ DC + AC 1..63 lúc EOI.
        val progressiveScans =
            mutableListOf<List<Any>>()
        while (true) {
            if (pos + 2 > bytes.size) return Structure.TRUNCATED
            if (bytes[pos] != 0xFF.toByte()) return Structure.INVALID
            var markerPos = pos + 1
            while (markerPos < bytes.size &&
                bytes[markerPos] == 0xFF.toByte()
            ) {
                markerPos++
            }
            if (markerPos >= bytes.size) return Structure.TRUNCATED
            val marker = bytes[markerPos].toInt() and 0xFF
            pos = markerPos + 1
            when {
                marker == 0xD9 -> {
                    if (sofMarker < 0 || scans < 1 ||
                        pos != bytes.size
                    ) {
                        return Structure.INVALID
                    }
                    // Progressive (Huffman SOF2 / arithmetic
                    // SOF10) chỉ hoàn chỉnh khi mọi component
                    // có DC ở al=0 và AC phủ đủ hệ số 1..63 ở
                    // al=0: chỉ scan đầu (DC) + EOI là file
                    // thiếu dữ liệu, không phải ảnh hoàn chỉnh.
                    if (sofMarker == 0xC2 ||
                        sofMarker == 0xCA
                    ) {
                        for (comp in components) {
                            val dcDone = progressiveScans.any {
                                (it[0] as Int) == 0 &&
                                    (it[3] as Int) == 0 &&
                                    comp.id in
                                    (it[4] as List<*>)
                            }
                            if (!dcDone) {
                                return Structure.INVALID
                            }
                            val covered = BooleanArray(64)
                            for (scan in progressiveScans) {
                                val ss = scan[0] as Int
                                val se = scan[1] as Int
                                val al = scan[3] as Int
                                if (ss >= 1 && al == 0 &&
                                    comp.id in
                                    (scan[4] as List<*>)
                                ) {
                                    for (k in ss..se) {
                                        covered[k] = true
                                    }
                                }
                            }
                            if ((1..63).any { !covered[it] }) {
                                return Structure.INVALID
                            }
                        }
                    }
                    return Structure.COMPLETE
                }
                marker == 0xD8 || marker == 0x00 ||
                    marker in 0xD0..0xD7 ||
                    !isKnownJpegMarker(marker) ->
                    return Structure.INVALID
                marker == 0x01 -> Unit // TEM, không payload
                else -> {
                    if (pos + 2 > bytes.size) {
                        return Structure.TRUNCATED
                    }
                    val len = ((bytes[pos].toInt() and 0xFF) shl 8) or
                        (bytes[pos + 1].toInt() and 0xFF)
                    if (len < 2) return Structure.INVALID
                    if (pos + len > bytes.size) {
                        return Structure.TRUNCATED
                    }
                    val seg = pos + 2
                    val segEnd = pos + len
                    when {
                        isSofMarker(marker) -> {
                            if (sofMarker >= 0 || len < 8) {
                                return Structure.INVALID
                            }
                            precision =
                                bytes[seg].toInt() and 0xFF
                            imgH = ((bytes[seg + 1].toInt() and
                                0xFF) shl 8) or
                                (bytes[seg + 2].toInt() and 0xFF)
                            imgW = ((bytes[seg + 3].toInt() and
                                0xFF) shl 8) or
                                (bytes[seg + 4].toInt() and 0xFF)
                            val count =
                                bytes[seg + 5].toInt() and 0xFF
                            if (precision !in setOf(8, 12) ||
                                imgW <= 0 || imgH <= 0 ||
                                imgW.toLong() * imgH >
                                100_000_000L ||
                                count !in 1..4 ||
                                len != 8 + count * 3
                            ) {
                                return Structure.INVALID
                            }
                            val comps = mutableListOf<JpegComponent>()
                            for (i in 0 until count) {
                                val o = seg + 6 + i * 3
                                val sampling =
                                    bytes[o + 1].toInt() and 0xFF
                                val h = sampling shr 4
                                val v = sampling and 0x0F
                                if (h !in 1..4 || v !in 1..4) {
                                    return Structure.INVALID
                                }
                                comps += JpegComponent(
                                    bytes[o].toInt() and 0xFF,
                                    h, v,
                                    bytes[o + 2].toInt() and 0xFF,
                                )
                            }
                            if (comps.map { it.id }.toSet().size !=
                                comps.size
                            ) {
                                return Structure.INVALID
                            }
                            sofMarker = marker
                            components = comps
                        }
                        marker == 0xDB -> { // DQT
                            var p = seg
                            while (p < segEnd) {
                                val pqTq =
                                    bytes[p].toInt() and 0xFF
                                val pq = pqTq shr 4
                                val tq = pqTq and 0x0F
                                if (pq !in 0..1 || tq > 3) {
                                    return Structure.INVALID
                                }
                                val tableBytes =
                                    if (pq == 0) 64 else 128
                                if (p + 1 + tableBytes > segEnd) {
                                    return Structure.INVALID
                                }
                                quantTables += tq
                                p += 1 + tableBytes
                            }
                            if (p != segEnd) {
                                return Structure.INVALID
                            }
                        }
                        marker == 0xC4 -> { // DHT
                            var p = seg
                            while (p < segEnd) {
                                val tcTh =
                                    bytes[p].toInt() and 0xFF
                                val tc = tcTh shr 4
                                val th = tcTh and 0x0F
                                if (tc !in 0..1 || th > 3 ||
                                    p + 17 > segEnd
                                ) {
                                    return Structure.INVALID
                                }
                                val counts = IntArray(16) {
                                    bytes[p + 1 + it].toInt() and
                                        0xFF
                                }
                                val total = counts.sum()
                                if (total <= 0 || total > 256 ||
                                    p + 17 + total > segEnd
                                ) {
                                    return Structure.INVALID
                                }
                                // Mã Huffman phải là prefix
                                // code hợp lệ (Kraft).
                                var kraft = 0L
                                for (i in 0 until 16) {
                                    kraft += counts[i].toLong() shl
                                        (16 - (i + 1))
                                }
                                if (kraft > (1L shl 16)) {
                                    return Structure.INVALID
                                }
                                val symbols = IntArray(total) {
                                    bytes[p + 17 + it].toInt() and
                                        0xFF
                                }
                                huffTables[tc * 4 + th] =
                                    HuffTable(counts, symbols)
                                p += 17 + total
                            }
                            if (p != segEnd) {
                                return Structure.INVALID
                            }
                        }
                        marker == 0xCC -> sawDac = true // DAC
                        marker == 0xDD -> { // DRI
                            if (len != 4) return Structure.INVALID
                            restartInterval =
                                ((bytes[seg].toInt() and 0xFF)
                                    shl 8) or
                                    (bytes[seg + 1].toInt() and
                                        0xFF)
                        }
                        marker == 0xDA -> { // SOS
                            if (sofMarker < 0) {
                                return Structure.INVALID
                            }
                            if (components.any {
                                    it.tq !in quantTables
                                }
                            ) {
                                return Structure.INVALID
                            }
                            val ns = if (len >= 3) {
                                bytes[seg].toInt() and 0xFF
                            } else {
                                0
                            }
                            if (ns !in 1..4 ||
                                len != 6 + ns * 2
                            ) {
                                return Structure.INVALID
                            }
                            val scanComps =
                                mutableListOf<Pair<JpegComponent, Int>>()
                            for (i in 0 until ns) {
                                val o = seg + 1 + i * 2
                                val cs =
                                    bytes[o].toInt() and 0xFF
                                val tdTa =
                                    bytes[o + 1].toInt() and 0xFF
                                val comp = components.firstOrNull {
                                    it.id == cs
                                } ?: return Structure.INVALID
                                scanComps += comp to tdTa
                            }
                            val ss = bytes[seg + 1 + ns * 2]
                                .toInt() and 0xFF
                            val se = bytes[seg + 2 + ns * 2]
                                .toInt() and 0xFF
                            val ahAl = bytes[seg + 3 + ns * 2]
                                .toInt() and 0xFF
                            val arithmetic = sofMarker in
                                setOf(0xC9, 0xCA, 0xCB, 0xCD,
                                    0xCE, 0xCF)
                            if (arithmetic) {
                                if (!sawDac) {
                                    return Structure.INVALID
                                }
                            } else {
                                // Bảng Huffman tham chiếu phải
                                // đã khai: baseline cả DC+AC,
                                // progressive theo loại scan.
                                for ((_, tdTa) in scanComps) {
                                    val td = tdTa shr 4
                                    val ta = tdTa and 0x0F
                                    val needDc = sofMarker != 0xC2 ||
                                        ss == 0
                                    val needAc = sofMarker != 0xC2 ||
                                        ss != 0
                                    if (needDc &&
                                        (td > 3 ||
                                            td !in huffTables.keys)
                                    ) {
                                        return Structure.INVALID
                                    }
                                    if (needAc &&
                                        (ta > 3 ||
                                            (4 + ta) !in
                                            huffTables.keys)
                                    ) {
                                        return Structure.INVALID
                                    }
                                }
                            }
                            if (sofMarker == 0xC2 ||
                                sofMarker == 0xCA
                            ) {
                                if (ss > se || se > 63 ||
                                    (ahAl shr 4) > 13 ||
                                    (ahAl and 0x0F) > 13 ||
                                    (ss != 0 && ns != 1)
                                ) {
                                    return Structure.INVALID
                                }
                                progressiveScans += listOf(
                                    ss, se, ahAl shr 4,
                                    ahAl and 0x0F,
                                    scanComps.map {
                                        it.first.id
                                    },
                                )
                            }
                            pos = segEnd
                            // Entropy tới marker kế: FF00 là
                            // byte FF thật, FFD0-D7 restart,
                            // FFFF đệm.
                            var i = pos
                            var resumed = false
                            while (i < bytes.size) {
                                if (bytes[i] != 0xFF.toByte()) {
                                    i++
                                    continue
                                }
                                if (i + 1 >= bytes.size) {
                                    return Structure.TRUNCATED
                                }
                                val next =
                                    bytes[i + 1].toInt() and 0xFF
                                when {
                                    next == 0x00 -> i += 2
                                    next in 0xD0..0xD7 -> i += 2
                                    next == 0xFF -> i += 1
                                    else -> {
                                        resumed = true
                                        break
                                    }
                                }
                            }
                            if (!resumed) {
                                return Structure.TRUNCATED
                            }
                            val entropyStart = pos
                            val entropyEnd = i
                            if (!jpegEntropyValid(
                                    bytes, entropyStart,
                                    entropyEnd, sofMarker,
                                    precision, imgW, imgH,
                                    components, scanComps,
                                    huffTables, restartInterval,
                                )
                            ) {
                                return Structure.INVALID
                            }
                            scans++
                            pos = i
                            continue
                        }
                    }
                    pos = segEnd
                }
            }
        }
    }

    /**
     * Entropy của một scan: không rỗng; baseline/extended
     * sequential Huffman 8-bit (SOF0/SOF1) giải mã đủ MCU,
     * các họ còn lại chỉ kiểm có byte dữ liệu thật (không chỉ
     * restart/fill marker).
     */
    private fun jpegEntropyValid(
        bytes: ByteArray,
        start: Int,
        end: Int,
        sofMarker: Int,
        precision: Int,
        imgW: Int,
        imgH: Int,
        components: List<JpegComponent>,
        scanComps: List<Pair<JpegComponent, Int>>,
        huffTables: Map<Int, HuffTable>,
        restartInterval: Int,
    ): Boolean {
        // Làm sạch entropy: FF00 -> FF, restart marker ghi lại
        // vị trí theo byte đã làm sạch, fill FF bỏ qua.
        val clean = java.io.ByteArrayOutputStream()
        val restarts = mutableListOf<Pair<Int, Int>>()
        var i = start
        while (i < end) {
            val b = bytes[i].toInt() and 0xFF
            if (b != 0xFF) {
                clean.write(b)
                i++
                continue
            }
            val next = bytes[i + 1].toInt() and 0xFF
            when {
                next == 0x00 -> {
                    clean.write(0xFF)
                    i += 2
                }
                next in 0xD0..0xD7 -> {
                    restarts += clean.size() to (next - 0xD0)
                    i += 2
                }
                next == 0xFF -> i += 1
                else -> return false
            }
        }
        val data = clean.toByteArray()
        if (data.isEmpty()) return false
        val sequentialHuffman = sofMarker == 0xC0 ||
            sofMarker == 0xC1
        if (!sequentialHuffman || precision != 8) {
            return restarts.isEmpty() || data.isNotEmpty()
        }
        if (scanComps.size != components.size) return false
        // Thứ tự MCU theo thứ tự component trong SOS.
        val ordered = scanComps.map { it.first }
        val hMax = components.maxOf { it.h }
        val vMax = components.maxOf { it.v }
        val mcusX: Long
        val mcusY: Long
        val blocksPerMcu: List<Int>
        if (components.size == 1) {
            mcusX = (imgW + 7L) / 8
            mcusY = (imgH + 7L) / 8
            blocksPerMcu = listOf(1)
        } else {
            mcusX = (imgW + 8L * hMax - 1) / (8L * hMax)
            mcusY = (imgH + 8L * vMax - 1) / (8L * vMax)
            blocksPerMcu = ordered.map { it.h * it.v }
        }
        val totalMcus = mcusX * mcusY
        if (totalMcus <= 0 || totalMcus > 4_000_000L) {
            return false
        }
        var bitPos = 0L
        val totalBits = data.size.toLong() * 8
        fun readBit(): Int? {
            if (bitPos >= totalBits) return null
            val byte = data[(bitPos / 8).toInt()].toInt() and 0xFF
            val bit = (byte shr (7 - (bitPos % 8).toInt())) and 1
            bitPos++
            return bit
        }
        fun decode(table: HuffTable): Int? {
            var code = 0
            for (len in 1..16) {
                val bit = readBit() ?: return null
                code = (code shl 1) or bit
                if (table.maxCode[len] >= 0 &&
                    code <= table.maxCode[len]
                ) {
                    val index = table.valPtr[len] +
                        (code - table.minCode[len])
                    return if (index in table.symbols.indices) {
                        table.symbols[index]
                    } else {
                        null
                    }
                }
            }
            return null
        }
        fun receive(count: Int): Boolean {
            repeat(count) { readBit() ?: return false }
            return true
        }
        fun decodeBlock(td: Int, ta: Int): Boolean {
            val dcTable = huffTables[td] ?: return false
            val acTable = huffTables[4 + ta] ?: return false
            val category = decode(dcTable) ?: return false
            if (category > 15 || !receive(category)) return false
            var k = 1
            while (k < 64) {
                val rs = decode(acTable) ?: return false
                val run = rs shr 4
                val size = rs and 0x0F
                if (size == 0) {
                    if (run == 15) {
                        k += 16
                        if (k > 64) return false
                    } else if (run == 0) {
                        return true
                    } else {
                        return false
                    }
                } else {
                    k += run + 1
                    if (k > 64 || !receive(size)) return false
                }
            }
            return true
        }
        var restartIndex = 0
        var expectedRestart = 0
        var mcu = 0L
        while (mcu < totalMcus) {
            if (restartInterval > 0 && mcu > 0 &&
                mcu % restartInterval == 0L
            ) {
                // Restart marker ở biên byte đã làm sạch đúng
                // vị trí bit hiện tại (đệm tới byte).
                val bytePos = (bitPos + 7) / 8
                if (restartIndex >= restarts.size) return false
                val (at, which) = restarts[restartIndex++]
                if (at.toLong() != bytePos ||
                    which != expectedRestart
                ) {
                    return false
                }
                expectedRestart = (expectedRestart + 1) % 8
                bitPos = bytePos * 8
            }
            for ((index, pair) in scanComps.withIndex()) {
                val td = pair.second shr 4
                val ta = pair.second and 0x0F
                repeat(blocksPerMcu[index]) {
                    if (!decodeBlock(td, ta)) return false
                }
            }
            mcu++
        }
        if (restartIndex != restarts.size) return false
        // Sau MCU cuối chỉ còn bit đệm trong byte cuối, không
        // thừa byte entropy rác.
        val bytesUsed = (bitPos + 7) / 8
        return bytesUsed == data.size.toLong()
    }

    /**
     * WebP: RIFF khớp kích thước + chunk walk + payload khung
     * thật. VP8L đủ header 14-bit + version 0 + dữ liệu Huffman
     * sau header; VP8 keyframe có partition dữ liệu sau header
     * 10 byte; ANMF chứa subchunk ảnh thật khớp kích thước
     * frame; VP8X canvas khớp ảnh/frame, cờ animation đi kèm
     * ANIM+ANMF. Tiền tố RIFF/WEBP dở dang là TRUNCATED.
     */
    private fun webpStructure(bytes: ByteArray): Structure? {
        if (bytes.size < 12 ||
            ascii(bytes, 0, 4) != "RIFF" ||
            ascii(bytes, 8, 4) != "WEBP"
        ) {
            // Tiền tố đúng: "R".."RIFF" + 4 byte size bất kỳ +
            // tiền tố của "WEBP".
            val riff = "RIFF".toByteArray(Charsets.US_ASCII)
            val webp = "WEBP".toByteArray(Charsets.US_ASCII)
            val prefixOk = when {
                bytes.size <= 4 ->
                    isSignaturePrefix(bytes, riff) ||
                        bytes.contentEquals(riff)
                bytes.size <= 8 ->
                    ascii(bytes, 0, 4) == "RIFF"
                else -> ascii(bytes, 0, 4) == "RIFF" &&
                    webp.copyOf(bytes.size - 8).contentEquals(
                        bytes.copyOfRange(8, bytes.size),
                    )
            }
            return if (prefixOk && bytes.size < 12) {
                Structure.TRUNCATED
            } else {
                null
            }
        }
        val riffSize = le32(bytes, 4)
        val riffEnd = riffSize + 8
        val declaredEnd = when {
            riffEnd == bytes.size.toLong() -> riffEnd
            riffEnd == bytes.size - 1L &&
                bytes[bytes.size - 1] == 0.toByte() ->
                bytes.size.toLong()
            riffEnd > bytes.size -> riffEnd
            else -> return Structure.INVALID
        }
        var pos = 12L
        var first = true
        var canvasW = -1
        var canvasH = -1
        var animFlag = false
        var alphaFlag = false
        var sawVp8x = false
        var sawAnim = false
        var sawAnmf = false
        var sawStill = false
        var sawAlph = false
        while (pos + 8 <= declaredEnd) {
            if (pos + 8 > bytes.size) return Structure.TRUNCATED
            val fourCc = ascii(bytes, pos.toInt(), 4)
            val chunkSize = le32(bytes, pos.toInt() + 4)
            val payload = pos + 8
            val payloadEnd = payload + chunkSize
            if (first && fourCc !in setOf("VP8X", "VP8 ", "VP8L")) {
                return Structure.INVALID
            }
            first = false
            if (payloadEnd > declaredEnd) {
                return if (declaredEnd > bytes.size) {
                    Structure.TRUNCATED
                } else {
                    Structure.INVALID
                }
            }
            if (payloadEnd > bytes.size) return Structure.TRUNCATED
            val p = payload.toInt()
            val size = chunkSize.toInt()
            when (fourCc) {
                "VP8X" -> {
                    if (sawVp8x || pos != 12L || chunkSize != 10L) {
                        return Structure.INVALID
                    }
                    val flags = bytes[p].toInt() and 0xFF
                    // Bit dự trữ (7,6,0) phải 0.
                    if (flags and 0xC1 != 0) {
                        return Structure.INVALID
                    }
                    animFlag = flags and 0x02 != 0
                    alphaFlag = flags and 0x10 != 0
                    canvasW = 1 + (bytes[p + 4].toInt() and 0xFF) +
                        ((bytes[p + 5].toInt() and 0xFF) shl 8) +
                        ((bytes[p + 6].toInt() and 0xFF) shl 16)
                    canvasH = 1 + (bytes[p + 7].toInt() and 0xFF) +
                        ((bytes[p + 8].toInt() and 0xFF) shl 8) +
                        ((bytes[p + 9].toInt() and 0xFF) shl 16)
                    sawVp8x = true
                }
                "VP8L" -> {
                    val dims = vp8lDimensions(bytes, p, size)
                        ?: return Structure.INVALID
                    if (sawStill || sawAnmf || animFlag ||
                        sawAlph
                    ) {
                        return Structure.INVALID
                    }
                    if (sawVp8x &&
                        (dims.first != canvasW ||
                            dims.second != canvasH)
                    ) {
                        return Structure.INVALID
                    }
                    sawStill = true
                }
                "VP8 " -> {
                    val dims = vp8Dimensions(bytes, p, size)
                        ?: return Structure.INVALID
                    if (sawStill || sawAnmf || animFlag) {
                        return Structure.INVALID
                    }
                    if (sawVp8x &&
                        (dims.first != canvasW ||
                            dims.second != canvasH)
                    ) {
                        return Structure.INVALID
                    }
                    sawStill = true
                }
                "ALPH" -> {
                    if (!sawVp8x || sawStill || sawAnmf ||
                        sawAlph || !alphaFlag ||
                        !alphValid(bytes, p, size, canvasW, canvasH)
                    ) {
                        return Structure.INVALID
                    }
                    sawAlph = true
                }
                "ANIM" -> {
                    if (!animFlag || sawAnim || sawStill ||
                        chunkSize != 6L
                    ) {
                        return Structure.INVALID
                    }
                    sawAnim = true
                }
                "ANMF" -> {
                    if (!animFlag || !sawAnim || sawStill ||
                        !anmfValid(bytes, p, size, canvasW, canvasH)
                    ) {
                        return Structure.INVALID
                    }
                    sawAnmf = true
                }
            }
            pos = payloadEnd + (chunkSize and 1L)
        }
        if (declaredEnd > bytes.size) return Structure.TRUNCATED
        if (pos != declaredEnd && pos != declaredEnd - 1) {
            return Structure.INVALID
        }
        return if (animFlag) {
            if (sawAnim && sawAnmf) {
                Structure.COMPLETE
            } else {
                Structure.INVALID
            }
        } else if (sawStill) {
            Structure.COMPLETE
        } else {
            Structure.INVALID
        }
    }

    /**
     * VP8L payload: chữ ký 0x2F, rộng/cao 14-bit, alpha bit,
     * version 3 bit phải 0, và dữ liệu Huffman thật sau header
     * 5 byte (mẫu tối thiểu 5 byte không có pixel nào bị loại;
     * VP8L 1x1 thật nhỏ nhất khoảng 15 byte).
     */
    private fun vp8lDimensions(
        bytes: ByteArray,
        offset: Int,
        size: Int,
    ): Pair<Int, Int>? {
        if (size < 10) return null
        if ((bytes[offset].toInt() and 0xFF) != 0x2F) return null
        val bits = (bytes[offset + 1].toLong() and 0xFF) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            ((bytes[offset + 3].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 4].toLong() and 0xFF) shl 24)
        val version = (bits shr 29) and 0x07
        if (version != 0L) return null
        val w = 1 + (bits and 0x3FFF).toInt()
        val h = 1 + ((bits shr 14) and 0x3FFF).toInt()
        return w to h
    }

    /**
     * VP8 lossy payload: frame tag keyframe + show_frame +
     * kích thước partition 0, magic 9D 01 2A, kích thước
     * 14-bit khác 0, và dữ liệu partition thật sau header
     * 10 byte (partition 0 nằm trong chunk, còn partition 1).
     */
    private fun vp8Dimensions(
        bytes: ByteArray,
        offset: Int,
        size: Int,
    ): Pair<Int, Int>? {
        if (size < 20) return null
        val tag = (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16)
        val frameType = tag and 0x01
        val showFrame = (tag shr 4) and 0x01
        val part0Size = tag shr 5
        if (frameType != 0 || showFrame != 1 ||
            part0Size < 4 || 10 + part0Size >= size
        ) {
            return null
        }
        if ((bytes[offset + 3].toInt() and 0xFF) != 0x9D ||
            (bytes[offset + 4].toInt() and 0xFF) != 0x01 ||
            (bytes[offset + 5].toInt() and 0xFF) != 0x2A
        ) {
            return null
        }
        val w = le16(bytes, offset + 6) and 0x3FFF
        val h = le16(bytes, offset + 8) and 0x3FFF
        if (w <= 0 || h <= 0) return null
        return w to h
    }

    /**
     * ALPH: header 1 byte + alpha nén VP8L hoặc raw đủ pixel.
     * Alpha nén là luồng VP8L không chữ ký 0x2F/kích thước
     * (đã biết từ canvas) nên không bắt chữ ký như chunk
     * VP8L; luồng nén thật không bao giờ là một byte lặp lại
     * toàn bộ (bảng Huffman + dữ liệu), payload hằng là rác.
     */
    private fun alphValid(
        bytes: ByteArray,
        offset: Int,
        size: Int,
        canvasW: Int,
        canvasH: Int,
    ): Boolean {
        if (size < 2 || canvasW <= 0 || canvasH <= 0) return false
        val header = bytes[offset].toInt() and 0xFF
        val compression = header and 0x03
        val filter = (header shr 2) and 0x03
        if (filter > 3 || header and 0xF0 != 0) return false
        return when (compression) {
            0 -> size - 1 == canvasW * canvasH
            1 -> size >= 10 &&
                (offset + 2 until offset + size).any {
                    bytes[it] != bytes[offset + 1]
                }
            else -> false
        }
    }

    /**
     * ANMF: header frame 16 byte (x/y chia 2, rộng/cao trừ 1,
     * duration, flags) + subchunk ALPH/VP8/VP8L thật khớp
     * kích thước frame, nằm trong canvas.
     */
    private fun anmfValid(
        bytes: ByteArray,
        offset: Int,
        size: Int,
        canvasW: Int,
        canvasH: Int,
    ): Boolean {
        if (size < 16 + 8 || canvasW <= 0 || canvasH <= 0) {
            return false
        }
        fun u24(o: Int): Int = (bytes[o].toInt() and 0xFF) or
            ((bytes[o + 1].toInt() and 0xFF) shl 8) or
            ((bytes[o + 2].toInt() and 0xFF) shl 16)
        val frameX = u24(offset) * 2
        val frameY = u24(offset + 3) * 2
        val frameW = u24(offset + 6) + 1
        val frameH = u24(offset + 9) + 1
        if (frameX + frameW > canvasW ||
            frameY + frameH > canvasH
        ) {
            return false
        }
        var pos = offset + 16
        val end = offset + size
        var sawImage = false
        var sawAlph = false
        while (pos + 8 <= end) {
            val fourCc = ascii(bytes, pos, 4)
            val chunkSize = le32(bytes, pos + 4)
            val payload = pos + 8
            if (payload + chunkSize > end) return false
            when (fourCc) {
                "VP8L" -> {
                    val dims = vp8lDimensions(
                        bytes, payload, chunkSize.toInt(),
                    ) ?: return false
                    if (sawImage || sawAlph ||
                        dims.first != frameW ||
                        dims.second != frameH
                    ) {
                        return false
                    }
                    sawImage = true
                }
                "VP8 " -> {
                    val dims = vp8Dimensions(
                        bytes, payload, chunkSize.toInt(),
                    ) ?: return false
                    if (sawImage || dims.first != frameW ||
                        dims.second != frameH
                    ) {
                        return false
                    }
                    sawImage = true
                }
                "ALPH" -> {
                    if (sawImage || sawAlph ||
                        !alphValid(
                            bytes, payload, chunkSize.toInt(),
                            frameW, frameH,
                        )
                    ) {
                        return false
                    }
                    sawAlph = true
                }
                else -> return false
            }
            pos = (payload + chunkSize +
                (chunkSize and 1L)).toInt()
        }
        return sawImage && (pos == end || pos == end - 1)
    }

    /**
     * BMP header thật: "BM" + reserved 0 + DIB hợp lệ + kích
     * thước dương. Chỉ "BM" đầu file thì chữ thường cũng khớp.
     */
    private fun isBmpHeader(bytes: ByteArray): Boolean {
        if (bytes.size < 26) return false
        if (ascii(bytes, 0, 2) != "BM") return false
        if (bytes[6] != 0.toByte() || bytes[7] != 0.toByte() ||
            bytes[8] != 0.toByte() || bytes[9] != 0.toByte()
        ) return false
        val dibSize = le32(bytes, 14)
        if (dibSize !in setOf(12L, 40L, 52L, 56L, 108L, 124L) ||
            14L + dibSize > bytes.size
        ) {
            return false
        }
        val dims = bmpDimensions(bytes) ?: return false
        return dims.first in 1..100_000 &&
            dims.second in 1..100_000
    }

    /**
     * BMP hoàn chỉnh: planes đúng 1, bpp thật, nén khớp bpp,
     * palette đủ chỗ, đủ byte pixel và kết thúc đúng cuối file
     * (trừ profile ICC của BITMAPV5). Tiền tố header dở dang là
     * TRUNCATED; header đã đóng (fileSize khớp) mà thiếu pixel
     * là INVALID, fileSize khai lớn hơn file là TRUNCATED.
     */
    private fun bmpStructure(bytes: ByteArray): Structure? {
        if (bytes.size < 2 || ascii(bytes, 0, 2) != "BM") {
            return if (bytes.size == 1 &&
                bytes[0] == 'B'.code.toByte()
            ) {
                Structure.TRUNCATED
            } else {
                null
            }
        }
        if (!isBmpHeader(bytes)) {
            // Header chưa đủ byte mà mọi trường đã hiện diện
            // còn hợp lệ: tiền tố cụt. Trường đã hiện diện mà
            // sai (reserved khác 0, DIB lạ, kích thước 0) là
            // rác cố định.
            if (bytes.size >= 54) return Structure.INVALID
            for (i in 6..9) {
                if (i < bytes.size &&
                    bytes[i] != 0.toByte()
                ) {
                    return Structure.INVALID
                }
            }
            if (bytes.size >= 18) {
                val dib = le32(bytes, 14)
                if (dib !in setOf(12L, 40L, 52L, 56L, 108L, 124L)) {
                    return Structure.INVALID
                }
                if (bytes.size >= 14 + dib) {
                    // DIB đã đủ mà header vẫn sai: cố định.
                    return Structure.INVALID
                }
            }
            return Structure.TRUNCATED
        }
        val dibSize = le32(bytes, 14)
        val dims = bmpDimensions(bytes) ?: return Structure.INVALID
        val signedHeight: Int
        val planes: Int
        val bpp: Int
        val compression: Long
        val imageSize: Long
        val colorsUsed: Long
        if (dibSize == 12L) {
            signedHeight = dims.second
            planes = le16(bytes, 22)
            bpp = le16(bytes, 24)
            compression = 0
            imageSize = 0
            colorsUsed = 0
        } else {
            if (bytes.size < 54) return Structure.TRUNCATED
            signedHeight = le32Signed(bytes, 22)
            planes = le16(bytes, 26)
            bpp = le16(bytes, 28)
            compression = le32(bytes, 30)
            imageSize = le32(bytes, 34)
            colorsUsed = le32(bytes, 46)
        }
        if (planes != 1 ||
            bpp !in setOf(1, 4, 8, 16, 24, 32)
        ) {
            return Structure.INVALID
        }
        val compressionOk = when (compression) {
            0L -> true
            1L -> bpp == 8
            2L -> bpp == 4
            3L -> bpp == 16 || bpp == 32
            else -> false
        }
        if (!compressionOk) return Structure.INVALID
        if (signedHeight < 0 && compression !in setOf(0L, 3L)) {
            return Structure.INVALID
        }
        val fileSize = le32(bytes, 2)
        if (fileSize != 0L && fileSize < bytes.size) {
            return Structure.INVALID
        }
        val dataOffset = le32(bytes, 10)
        // Palette cho bpp <= 8 nằm giữa DIB và dữ liệu pixel.
        var paletteBytes = 0L
        if (bpp <= 8) {
            val maxColors = 1L shl bpp
            val colors = when {
                dibSize == 12L -> maxColors
                colorsUsed == 0L -> maxColors
                colorsUsed <= maxColors -> colorsUsed
                else -> return Structure.INVALID
            }
            paletteBytes = colors * if (dibSize == 12L) 3 else 4
        }
        var minDataOffset = 14 + dibSize + paletteBytes
        if (compression == 3L && dibSize == 40L) {
            minDataOffset += 12 // bitfield masks sau header 40
        }
        if (dataOffset < minDataOffset) {
            return Structure.INVALID
        }
        val expected: Long = when (compression) {
            0L, 3L -> {
                val stride =
                    ((dims.first.toLong() * bpp + 31) / 32) * 4
                stride * dims.second
            }
            else -> { // RLE4/RLE8
                if (imageSize < 2) return Structure.INVALID
                imageSize
            }
        }
        if (dataOffset + expected > bytes.size) {
            // fileSize đã khớp file hiện tại mà thiếu pixel:
            // file hỏng cố định. Chưa khớp/không khai: cụt.
            return if (fileSize == bytes.size.toLong()) {
                Structure.INVALID
            } else {
                Structure.TRUNCATED
            }
        }
        if (compression in setOf(1L, 2L) &&
            !bmpRleValid(
                bytes, dataOffset.toInt(),
                (dataOffset + expected).toInt(),
                dims.first, dims.second, bpp,
            )
        ) {
            return Structure.INVALID
        }
        if (fileSize > bytes.size) return Structure.TRUNCATED
        val pixelEnd = dataOffset + expected
        if (pixelEnd < bytes.size) {
            // Chỉ BITMAPV5 mới có profile ICC sau pixel.
            val profileOk = dibSize >= 124 &&
                bytes.size >= 134 &&
                le32(bytes, 126) > 0 &&
                14 + le32(bytes, 126) == pixelEnd &&
                pixelEnd + le32(bytes, 130) == bytes.size.toLong()
            if (!profileOk) return Structure.INVALID
        }
        return Structure.COMPLETE
    }

    /**
     * Giải mã luồng RLE4/RLE8: encoded run, absolute mode,
     * delta, end-of-line, end-of-bitmap đúng cuối dữ liệu.
     * Run/absolute/delta vượt bề rộng hoặc chiều cao, luồng
     * rác chỉ gắn end-mark ở cuối, đều INVALID.
     */
    private fun bmpRleValid(
        bytes: ByteArray,
        start: Int,
        end: Int,
        width: Int,
        height: Int,
        bpp: Int,
    ): Boolean {
        var pos = start
        var x = 0
        var y = 0
        var pixels = 0L
        while (pos + 2 <= end) {
            val first = bytes[pos].toInt() and 0xFF
            val second = bytes[pos + 1].toInt() and 0xFF
            pos += 2
            when {
                first > 0 -> {
                    // Encoded run: first pixel cùng màu.
                    if (y >= height || x + first > width) {
                        return false
                    }
                    x += first
                    pixels += first
                }
                second == 0 -> {
                    // End of line.
                    x = 0
                    y++
                    if (y > height) return false
                }
                second == 1 -> {
                    // End of bitmap phải là cuối dữ liệu.
                    return pos == end && pixels > 0
                }
                second == 2 -> {
                    // Delta: nhảy dx, dy.
                    if (pos + 2 > end) return false
                    x += bytes[pos].toInt() and 0xFF
                    y += bytes[pos + 1].toInt() and 0xFF
                    pos += 2
                    if (x > width || y > height) return false
                }
                else -> {
                    // Absolute mode: second pixel nguyên văn,
                    // đệm tới biên word.
                    if (y >= height || x + second > width) {
                        return false
                    }
                    var dataBytes = if (bpp == 8) {
                        second
                    } else {
                        (second + 1) / 2
                    }
                    if (dataBytes % 2 == 1) dataBytes++
                    if (pos + dataBytes > end) return false
                    pos += dataBytes
                    x += second
                    pixels += second
                }
            }
        }
        return false
    }

    private fun bmpDimensions(bytes: ByteArray): Pair<Int, Int>? {
        if (bytes.size < 26) return null
        val dibSize = le32(bytes, 14)
        return if (dibSize == 12L) {
            le16(bytes, 18) to le16(bytes, 20)
        } else if (dibSize >= 40) {
            val w = le32Signed(bytes, 18)
            val h = le32Signed(bytes, 22)
            if (w <= 0 || h == 0 || h == Int.MIN_VALUE) {
                null
            } else {
                w to kotlin.math.abs(h)
            }
        } else {
            null
        }
    }

    private val heicBrands = setOf(
        "heic", "heix", "heim", "heis", "hevc", "hevx",
        "hevm", "hevs",
    )
    private val heifBrands = setOf("mif1", "mif2", "msf1", "heif")
    private val avifBrands = setOf("avif", "avis")

    /**
     * Brand ftyp quyết định họ ảnh: major brand ảnh thắng; major
     * là brand chung (mif1/mif2/msf1/heif) thì compatible mới xét;
     * major video/khác (mp42/isom...) không bao giờ thành ảnh dù
     * compatible chứa avif/heic (T5).
     */
    private fun isoBrandFormat(
        major: String,
        compatible: List<String>,
    ): Format? = when {
        major in avifBrands -> Format.AVIF
        major in heicBrands -> Format.HEIC
        major in heifBrands -> when {
            compatible.any { it in avifBrands } -> Format.AVIF
            compatible.any { it in heicBrands } -> Format.HEIC
            else -> Format.HEIF
        }
        else -> null
    }

    private fun isoBmffHeadFormat(bytes: ByteArray): Format? {
        if (bytes.size < 16 || ascii(bytes, 4, 4) != "ftyp") {
            return null
        }
        val boxSize = be32(bytes, 0)
        if (boxSize < 16) return null
        val major = ascii(bytes, 8, 4)
        val compatible = mutableListOf<String>()
        var pos = 16L
        while (pos + 4 <= minOf(boxSize, bytes.size.toLong())) {
            compatible += ascii(bytes, pos.toInt(), 4)
            pos += 4
        }
        return isoBrandFormat(major, compatible)
    }

    /** Đọc một hộp ISO-BMFF tại pos: (type, headerSize, boxSize). */
    private fun isoBoxAt(
        bytes: ByteArray,
        pos: Long,
        limit: Long,
    ): Triple<String, Long, Long>? {
        if (pos + 8 > limit) return null
        val size32 = be32(bytes, pos.toInt())
        val type = ascii(bytes, pos.toInt() + 4, 4)
        if (!type.all { it.code in 0x20..0x7E }) return null
        var header = 8L
        val boxSize: Long = when (size32) {
            1L -> {
                if (pos + 16 > limit) return null
                header = 16
                be64(bytes, pos.toInt() + 8)
            }
            0L -> limit - pos
            else -> size32
        }
        if (boxSize < header) return null
        return Triple(type, header, boxSize)
    }

    /** Duyệt hộp con trong [start, end): list (type, pos, header, size). */
    private fun isoChildBoxes(
        bytes: ByteArray,
        start: Long,
        end: Long,
    ): List<List<Any>>? {
        val out = mutableListOf<List<Any>>()
        var pos = start
        while (pos < end) {
            val (type, header, boxSize) = isoBoxAt(bytes, pos, end)
                ?: return null
            if (pos + boxSize > end) return null
            out += listOf(type, pos, header, boxSize)
            pos += boxSize
        }
        return if (pos == end) out else null
    }

    /**
     * HEIC/HEIF/AVIF hoàn chỉnh: ftyp brand ảnh + duyệt hộp cấp
     * cao tới cuối file + meta chứa hdlr/iloc/iprp, iprp chứa
     * ipco (ispe kích thước thật + hộp cấu hình codec khớp họ:
     * hvcC cho HEIC, av1C cho AVIF) và ipma, iloc extent trỏ
     * vào dữ liệu thật trong mdat. iprp rỗng/mdat 1 byte là
     * INVALID; thiếu meta/mdat hoặc hộp cụt là TRUNCATED. Tiền
     * tố ftyp dở dang (1-15 byte) là TRUNCATED khi còn có thể
     * thành brand ảnh.
     */
    private fun isoBmffStructure(
        bytes: ByteArray,
    ): Pair<Format, Structure>? {
        if (bytes.size < 16 || ascii(bytes, 4, 4) != "ftyp") {
            return isoPrefixStructure(bytes)
        }
        val ftypSize = be32(bytes, 0)
        if (ftypSize < 16 || (ftypSize - 16) % 4L != 0L) {
            return Format.UNKNOWN to Structure.INVALID
        }
        val format = isoBmffHeadFormat(bytes)
            ?: return Format.UNKNOWN to Structure.INVALID
        var pos = 0L
        var first = true
        var metaRange: Pair<Long, Long>? = null
        val mdatRanges = mutableListOf<Pair<Long, Long>>()
        while (pos < bytes.size) {
            if (pos + 8 > bytes.size) {
                return format to Structure.TRUNCATED
            }
            val box = isoBoxAt(bytes, pos, bytes.size.toLong())
                ?: return format to Structure.INVALID
            val (type, header, boxSize) = box
            if (first && type != "ftyp") {
                return format to Structure.INVALID
            }
            first = false
            if (pos + boxSize > bytes.size) {
                return format to Structure.TRUNCATED
            }
            when (type) {
                "meta" -> {
                    if (metaRange != null) {
                        return format to Structure.INVALID
                    }
                    metaRange = (pos + header) to (pos + boxSize)
                }
                "mdat" -> mdatRanges +=
                    (pos + header) to (pos + boxSize)
            }
            pos += boxSize
        }
        val meta = metaRange
            ?: return format to Structure.TRUNCATED
        // Không đòi mdat trước khi xét iloc (V3 vòng 7): file
        // hoàn chỉnh extent toàn constructionMethod=1 nằm
        // trong idat không cần mdat. Chỉ extent
        // constructionMethod=0 mới cần mdat, xét ở dưới.
        // meta là FullBox: 4 byte version/flags rồi hộp con.
        if (meta.second - meta.first < 4) {
            return format to Structure.INVALID
        }
        val metaChildren = isoChildBoxes(
            bytes, meta.first + 4, meta.second,
        ) ?: return format to Structure.INVALID
        fun child(
            boxes: List<List<Any>>,
            type: String,
        ): List<Any>? = boxes.firstOrNull { it[0] == type }
        val hdlr = child(metaChildren, "hdlr")
        val iloc = child(metaChildren, "iloc")
        val iprp = child(metaChildren, "iprp")
        if (hdlr == null || iloc == null || iprp == null) {
            return format to Structure.INVALID
        }
        // hdlr handler_type phải là "pict" (ảnh tĩnh): "vide"
        // là track video đội lốt brand ảnh.
        val hdlrPayload =
            ((hdlr[1] as Long) + (hdlr[2] as Long)).toInt()
        if ((hdlr[3] as Long) - (hdlr[2] as Long) < 12 ||
            ascii(bytes, hdlrPayload + 8, 4) != "pict"
        ) {
            return format to Structure.INVALID
        }
        val iprpChildren = isoChildBoxes(
            bytes,
            (iprp[1] as Long) + (iprp[2] as Long),
            (iprp[1] as Long) + (iprp[3] as Long),
        ) ?: return format to Structure.INVALID
        val ipco = child(iprpChildren, "ipco")
        val ipma = child(iprpChildren, "ipma")
        if (ipco == null || ipma == null) {
            return format to Structure.INVALID
        }
        val ipcoChildren = isoChildBoxes(
            bytes,
            (ipco[1] as Long) + (ipco[2] as Long),
            (ipco[1] as Long) + (ipco[3] as Long),
        ) ?: return format to Structure.INVALID
        // ipma phải gắn ít nhất một property thật trong ipco
        // cho item: ipma rỗng/không entry là cấu trúc hỏng.
        if (!isoIpmaValid(bytes, ipma, ipcoChildren.size)) {
            return format to Structure.INVALID
        }
        val ispe = child(ipcoChildren, "ispe")
            ?: return format to Structure.INVALID
        val ispePayload = (ispe[1] as Long) + (ispe[2] as Long)
        if ((ispe[3] as Long) - (ispe[2] as Long) < 12 ||
            be32(bytes, ispePayload.toInt()) != 0L
        ) {
            return format to Structure.INVALID
        }
        val imgW = be32(bytes, ispePayload.toInt() + 4)
        val imgH = be32(bytes, ispePayload.toInt() + 8)
        if (imgW !in 1..100_000 || imgH !in 1..100_000) {
            return format to Structure.INVALID
        }
        val codecOk = when (format) {
            Format.AVIF -> child(ipcoChildren, "av1C")?.let {
                val p = ((it[1] as Long) + (it[2] as Long)).toInt()
                val payloadSize = (it[3] as Long) - (it[2] as Long)
                payloadSize >= 4 &&
                    (bytes[p].toInt() and 0x80) != 0
            } == true
            Format.HEIC -> child(ipcoChildren, "hvcC")?.let {
                val p = ((it[1] as Long) + (it[2] as Long)).toInt()
                val payloadSize = (it[3] as Long) - (it[2] as Long)
                // HEVCDecoderConfigurationRecord: version 1,
                // tối thiểu 23 byte cấu hình.
                payloadSize >= 23 && bytes[p] == 1.toByte()
            } == true
            else -> listOf("hvcC", "av1C", "avcC").any { type ->
                child(ipcoChildren, type)?.let {
                    (it[3] as Long) - (it[2] as Long) >= 4
                } == true
            }
        }
        if (!codecOk) return format to Structure.INVALID
        // iloc: extent phải trỏ vào dữ liệu thật trong mdat
        // (hoặc idat), tổng dữ liệu đủ một khung hình tối thiểu.
        val idat = child(metaChildren, "idat")
        val idatRange = idat?.let {
            ((it[1] as Long) + (it[2] as Long)) to
                ((it[1] as Long) + (it[3] as Long))
        }
        val ilocResult = isoIlocExtents(
            bytes,
            (iloc[1] as Long) + (iloc[2] as Long),
            (iloc[1] as Long) + (iloc[3] as Long),
        ) ?: return format to Structure.INVALID
        var totalExtent = 0L
        for ((construction, offset, length) in ilocResult) {
            if (length <= 0) return format to Structure.INVALID
            totalExtent += length
            val inside = when (construction) {
                0 -> mdatRanges.any { (s, e) ->
                    offset >= s && offset + length <= e
                }
                1 -> idatRange != null &&
                    offset >= 0 &&
                    offset + length <=
                    idatRange.second - idatRange.first
                else -> false
            }
            if (!inside) {
                // Extent construction=0 mà chưa có mdat nào
                // hoặc extent vượt cuối file: file cụt, mdat
                // còn đang ghi. Extent nằm trong file nhưng
                // ngoài mdat/idat: cấu trúc hỏng cố định.
                return if (construction == 0 &&
                    (mdatRanges.isEmpty() ||
                        offset + length > bytes.size)
                ) {
                    format to Structure.TRUNCATED
                } else {
                    format to Structure.INVALID
                }
            }
        }
        if (totalExtent < 8) return format to Structure.INVALID
        return format to Structure.COMPLETE
    }

    /**
     * ipma (ItemPropertyAssociationBox): FullBox + entry_count
     * 32-bit + từng entry item_ID (16-bit khi version < 1,
     * 32-bit khi version >= 1) + association_count + các
     * property_index (7-bit, hoặc 15-bit khi flags bit 0 bật;
     * bit cao nhất là essential). Mọi index phải trỏ vào hộp
     * con thật của ipco (1..ipcoCount), parse đúng tới cuối
     * hộp, ít nhất một entry có association.
     */
    private fun isoIpmaValid(
        bytes: ByteArray,
        ipma: List<Any>,
        ipcoCount: Int,
    ): Boolean {
        var pos = ((ipma[1] as Long) + (ipma[2] as Long)).toInt()
        val end = ((ipma[1] as Long) + (ipma[3] as Long)).toInt()
        if (end - pos < 8) return false
        val version = bytes[pos].toInt() and 0xFF
        val flags = ((bytes[pos + 1].toInt() and 0xFF) shl 16) or
            ((bytes[pos + 2].toInt() and 0xFF) shl 8) or
            (bytes[pos + 3].toInt() and 0xFF)
        pos += 4
        val entryCount = be32(bytes, pos)
        pos += 4
        if (entryCount <= 0 || entryCount > 10_000) return false
        var sawAssociation = false
        repeat(entryCount.toInt()) {
            val itemIdBytes = if (version < 1) 2 else 4
            if (pos + itemIdBytes + 1 > end) return false
            pos += itemIdBytes
            val associationCount =
                bytes[pos].toInt() and 0xFF
            pos += 1
            if (associationCount <= 0) return false
            repeat(associationCount) {
                val index: Int
                if (flags and 1 != 0) {
                    if (pos + 2 > end) return false
                    index = (((bytes[pos].toInt() and 0xFF)
                        shl 8) or
                        (bytes[pos + 1].toInt() and 0xFF)) and
                        0x7FFF
                    pos += 2
                } else {
                    if (pos + 1 > end) return false
                    index = (bytes[pos].toInt() and 0xFF) and
                        0x7F
                    pos += 1
                }
                if (index !in 1..ipcoCount) return false
                sawAssociation = true
            }
        }
        return sawAssociation && pos == end
    }

    /**
     * Tiền tố ftyp dở dang: size hộp hợp lý + "ftyp" dở dang +
     * major brand còn có thể thành brand ảnh/chung + minor
     * version dở dang đều là TRUNCATED. Major brand đã rõ là
     * video/khác thì INVALID ngay cả khi file chưa đủ 16 byte.
     */
    private fun isoPrefixStructure(
        bytes: ByteArray,
    ): Pair<Format, Structure>? {
        if (bytes.size >= 16) return null
        // 1-3 byte đầu là size hộp ftyp: hộp ftyp thật nhỏ
        // (16..4096) nên các byte đầu phải 0.
        if (bytes.size <= 3) {
            return if (bytes.all { it == 0.toByte() }) {
                Format.UNKNOWN to Structure.TRUNCATED
            } else {
                null
            }
        }
        val boxSize = be32(bytes, 0)
        if (boxSize !in 16..4096) return null
        val ftyp = "ftyp".toByteArray(Charsets.US_ASCII)
        val typePart = bytes.copyOfRange(
            4, minOf(bytes.size, 8),
        )
        if (!ftyp.copyOf(typePart.size).contentEquals(typePart)) {
            return null
        }
        if (bytes.size <= 8) {
            return Format.UNKNOWN to Structure.TRUNCATED
        }
        val brandPart = ascii(
            bytes, 8, minOf(bytes.size, 12) - 8,
        )
        val imageBrands = heicBrands + heifBrands + avifBrands
        val couldBeImage = imageBrands.any {
            it.startsWith(brandPart)
        }
        if (!couldBeImage) {
            return if (brandPart.length == 4) {
                Format.UNKNOWN to Structure.INVALID
            } else {
                null
            }
        }
        return Format.UNKNOWN to Structure.TRUNCATED
    }

    /**
     * Parse iloc (version 0/1/2): danh sách extent
     * (constructionMethod, offset tuyệt đối gồm baseOffset,
     * length). null khi cấu trúc hộp hỏng.
     */
    private fun isoIlocExtents(
        bytes: ByteArray,
        start: Long,
        end: Long,
    ): List<Triple<Int, Long, Long>>? {
        var pos = start
        fun need(n: Long): Boolean = pos + n <= end
        fun u8(): Int = bytes[pos++.toInt()].toInt() and 0xFF
        fun u16(): Int {
            val v = ((bytes[pos.toInt()].toInt() and 0xFF) shl 8) or
                (bytes[pos.toInt() + 1].toInt() and 0xFF)
            pos += 2
            return v
        }
        fun u32(): Long {
            val v = be32(bytes, pos.toInt())
            pos += 4
            return v
        }
        fun uint(size: Int): Long {
            var v = 0L
            repeat(size) { v = (v shl 8) or u8().toLong() }
            return v
        }
        if (!need(6)) return null
        val version = u8()
        pos += 3 // flags
        if (version !in 0..2) return null
        val sizes1 = u8()
        val sizes2 = u8()
        val offsetSize = sizes1 shr 4
        val lengthSize = sizes1 and 0x0F
        val baseOffsetSize = sizes2 shr 4
        val indexSize = if (version in 1..2) sizes2 and 0x0F else 0
        if (offsetSize !in setOf(0, 4, 8) ||
            lengthSize !in setOf(0, 4, 8) ||
            baseOffsetSize !in setOf(0, 4, 8) ||
            indexSize !in setOf(0, 4, 8)
        ) {
            return null
        }
        if (!need(if (version == 2) 4 else 2)) return null
        val itemCount = if (version == 2) u32() else u16().toLong()
        if (itemCount <= 0 || itemCount > 10_000) return null
        val extents = mutableListOf<Triple<Int, Long, Long>>()
        repeat(itemCount.toInt()) {
            if (!need(if (version == 2) 4 else 2)) return null
            if (version == 2) u32() else u16()
            var construction = 0
            if (version in 1..2) {
                if (!need(2)) return null
                construction = u16() and 0x0F
            }
            if (!need(2)) return null
            u16() // dataReferenceIndex
            if (!need(baseOffsetSize.toLong())) return null
            val baseOffset = uint(baseOffsetSize)
            if (!need(2)) return null
            val extentCount = u16()
            if (extentCount <= 0) return null
            repeat(extentCount) {
                if (version in 1..2 && indexSize > 0) {
                    if (!need(indexSize.toLong())) return null
                    uint(indexSize)
                }
                if (!need(offsetSize.toLong() + lengthSize)) {
                    return null
                }
                val offset = uint(offsetSize)
                val length = uint(lengthSize)
                extents += Triple(
                    construction, baseOffset + offset, length,
                )
            }
        }
        return if (pos == end && extents.isNotEmpty()) {
            extents
        } else {
            null
        }
    }

    private fun isTiffHeader(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            ((ascii(bytes, 0, 2) == "II" &&
                (bytes[2] == 0x2A.toByte() ||
                    bytes[2] == 0x2B.toByte()) &&
                bytes[3] == 0.toByte()) ||
                (ascii(bytes, 0, 2) == "MM" &&
                    bytes[2] == 0.toByte() &&
                    (bytes[3] == 0x2A.toByte() ||
                        bytes[3] == 0x2B.toByte())))

    /**
     * TIFF hoàn chỉnh (U1): mọi trang IFD có width/height và
     * cặp StripOffsets+StripByteCounts hoặc
     * TileOffsets+TileByteCounts đầy đủ (SHORT/LONG/LONG8,
     * count 1 lẫn mảng ngoài IFD, BigTIFF), mọi cặp
     * offset+bytecount nằm trong file, số strip/tile khớp
     * RowsPerStrip/lưới tile, dữ liệu không nén đủ byte pixel
     * kỳ vọng. Thiếu bytecounts là INVALID; offset+count vượt
     * cuối file là TRUNCATED (provider ghi dở). Tiền tố header
     * 1-3 byte là TRUNCATED.
     */
    private fun tiffStructure(bytes: ByteArray): Structure? {
        if (!isTiffHeader(bytes)) {
            val prefixes = listOf(
                "I", "II", "II*", "II+",
                "M", "MM", "MM\u0000",
            )
            val text = String(bytes, Charsets.ISO_8859_1)
            return if (bytes.size < 4 && text in prefixes) {
                Structure.TRUNCATED
            } else {
                null
            }
        }
        val little = ascii(bytes, 0, 2) == "II"
        fun u16(off: Long): Long? =
            if (off < 0 || off + 2 > bytes.size) {
                null
            } else if (little) {
                le16(bytes, off.toInt()).toLong()
            } else {
                ((bytes[off.toInt()].toInt() and 0xFF) shl 8 or
                    (bytes[off.toInt() + 1].toInt() and 0xFF)).toLong()
            }
        fun u32(off: Long): Long? =
            if (off < 0 || off + 4 > bytes.size) {
                null
            } else if (little) {
                le32(bytes, off.toInt())
            } else {
                be32(bytes, off.toInt())
            }
        fun u64(off: Long): Long? =
            if (off < 0 || off + 8 > bytes.size) {
                null
            } else if (little) {
                le64(bytes, off.toInt())
            } else {
                be64(bytes, off.toInt())
            }
        val magic = u16(2) ?: return Structure.TRUNCATED
        val big = magic == 43L
        var ifdOffset: Long
        if (big) {
            if (bytes.size < 16) return Structure.TRUNCATED
            if (u16(4) != 8L || u16(6) != 0L) {
                return Structure.INVALID
            }
            ifdOffset = u64(8) ?: return Structure.TRUNCATED
        } else {
            if (bytes.size < 8) return Structure.TRUNCATED
            ifdOffset = u32(4) ?: return Structure.TRUNCATED
        }
        if (ifdOffset <= 0) return Structure.INVALID
        val typeSizes = mapOf(
            1L to 1L, 2L to 1L, 3L to 2L, 4L to 4L, 5L to 8L,
            6L to 1L, 7L to 1L, 8L to 2L, 9L to 4L, 10L to 8L,
            11L to 4L, 12L to 8L, 13L to 4L, 16L to 8L,
            17L to 8L, 18L to 8L,
        )
        var pages = 0
        val visitedIfds = mutableSetOf<Long>()
        while (ifdOffset != 0L) {
            if (ifdOffset in visitedIfds) {
                return Structure.INVALID
            }
            visitedIfds += ifdOffset
            if (pages >= 64) return Structure.INVALID
            pages++
            val count: Long
            val entrySize: Long
            val entriesStart: Long
            if (big) {
                count = u64(ifdOffset)
                    ?: return Structure.TRUNCATED
                entrySize = 20
                entriesStart = ifdOffset + 8
            } else {
                count = u16(ifdOffset)
                    ?: return Structure.TRUNCATED
                entrySize = 12
                entriesStart = ifdOffset + 2
            }
            if (count <= 0 || count > 512) {
                return Structure.INVALID
            }
            val entriesEnd = entriesStart + count * entrySize
            val nextSize = if (big) 8L else 4L
            if (entriesEnd + nextSize > bytes.size) {
                return Structure.TRUNCATED
            }
            // Tag -> danh sách giá trị số (rỗng cho ASCII/rational).
            val tags = mutableMapOf<Long, List<Long>>()
            for (i in 0 until count) {
                val e = entriesStart + i * entrySize
                val tag = u16(e) ?: return Structure.TRUNCATED
                val type = u16(e + 2) ?: return Structure.TRUNCATED
                val valueCount = if (big) {
                    u64(e + 4) ?: return Structure.TRUNCATED
                } else {
                    u32(e + 4) ?: return Structure.TRUNCATED
                }
                val unitSize = typeSizes[type]
                    ?: return Structure.INVALID
                if (valueCount < 0 || valueCount > 4_000_000L) {
                    return Structure.INVALID
                }
                if (tag in tags) return Structure.INVALID
                val totalBytes = valueCount * unitSize
                val inlineSize = if (big) 8L else 4L
                val valueField = e + if (big) 12 else 8
                val dataOffset: Long = if (totalBytes <= inlineSize) {
                    valueField
                } else {
                    val off = if (big) {
                        u64(valueField)
                    } else {
                        u32(valueField)
                    } ?: return Structure.TRUNCATED
                    if (off < 0 || off + totalBytes > bytes.size) {
                        return Structure.TRUNCATED
                    }
                    off
                }
                val values: List<Long> = when (type) {
                    1L, 6L, 7L -> (0 until valueCount).map {
                        (bytes[(dataOffset + it).toInt()]
                            .toInt() and 0xFF).toLong()
                    }
                    3L, 8L -> (0 until valueCount).map {
                        u16(dataOffset + it * 2)
                            ?: return Structure.TRUNCATED
                    }
                    4L, 9L, 11L, 13L -> (0 until valueCount).map {
                        u32(dataOffset + it * 4)
                            ?: return Structure.TRUNCATED
                    }
                    16L, 17L, 18L -> (0 until valueCount).map {
                        u64(dataOffset + it * 8)
                            ?: return Structure.TRUNCATED
                    }
                    else -> emptyList()
                }
                tags[tag] = values
            }
            val pageResult = tiffPageValid(
                bytes, tags, pages == 1,
                entriesStart - if (big) 8 else 2,
                entriesEnd + nextSize,
            )
            if (pageResult != Structure.COMPLETE) {
                return pageResult
            }
            ifdOffset = if (big) {
                u64(entriesEnd) ?: return Structure.TRUNCATED
            } else {
                u32(entriesEnd) ?: return Structure.TRUNCATED
            }
            if (ifdOffset < 0) return Structure.INVALID
        }
        return if (pages >= 1) {
            Structure.COMPLETE
        } else {
            Structure.INVALID
        }
    }

    /** Kiểm một trang TIFF: kích thước + strip/tile + dữ liệu. */
    private fun tiffPageValid(
        bytes: ByteArray,
        tags: Map<Long, List<Long>>,
        isFirstPage: Boolean,
        ifdStart: Long,
        ifdEnd: Long,
    ): Structure {
        fun first(tag: Long): Long? = tags[tag]?.firstOrNull()
        val width = first(256) ?: return Structure.INVALID
        val height = first(257) ?: return Structure.INVALID
        if (width !in 1..100_000 || height !in 1..100_000 ||
            width * height > 100_000_000L
        ) {
            return Structure.INVALID
        }
        val spp = (first(277) ?: 1L).toInt()
        if (spp !in 1..8) return Structure.INVALID
        val bitsList = tags[258] ?: listOf(1L)
        val bits: List<Long> = when {
            bitsList.size == 1 -> List(spp) { bitsList[0] }
            bitsList.size == spp -> bitsList
            else -> return Structure.INVALID
        }
        if (bits.any { it !in 1..64 }) return Structure.INVALID
        val compression = first(259) ?: 1L
        val planar = first(284) ?: 1L
        if (planar !in 1..2) return Structure.INVALID
        val stripOffsets = tags[273]
        val stripCounts = tags[279]
        val tileOffsets = tags[324]
        val tileCounts = tags[325]
        val offsets: List<Long>
        val counts: List<Long>
        val isTile: Boolean
        when {
            stripOffsets != null -> {
                if (stripCounts == null) {
                    return Structure.INVALID
                }
                offsets = stripOffsets
                counts = stripCounts
                isTile = false
            }
            tileOffsets != null -> {
                if (tileCounts == null) {
                    return Structure.INVALID
                }
                offsets = tileOffsets
                counts = tileCounts
                isTile = true
            }
            else -> {
                // Trang phụ thumbnail JPEG nhúng (513/514)
                // không cần strip; trang đầu bắt buộc có dữ
                // liệu ảnh strip/tile.
                val jpegOffset = first(513)
                val jpegLength = first(514)
                if (!isFirstPage && jpegOffset != null &&
                    jpegLength != null && jpegLength > 0
                ) {
                    return if (jpegOffset + jpegLength >
                        bytes.size
                    ) {
                        Structure.TRUNCATED
                    } else {
                        Structure.COMPLETE
                    }
                }
                return Structure.INVALID
            }
        }
        if (offsets.isEmpty() || offsets.size != counts.size) {
            return Structure.INVALID
        }
        // Số strip/tile kỳ vọng theo RowsPerStrip/lưới tile.
        val expectedCount: Long? = if (isTile) {
            val tileW = first(322) ?: return Structure.INVALID
            val tileH = first(323) ?: return Structure.INVALID
            if (tileW !in 1..100_000 || tileH !in 1..100_000) {
                return Structure.INVALID
            }
            val across = (width + tileW - 1) / tileW
            val down = (height + tileH - 1) / tileH
            across * down * if (planar == 2L) spp else 1
        } else {
            val rowsPerStrip = first(278)
            if (rowsPerStrip == null) {
                null
            } else {
                if (rowsPerStrip <= 0) return Structure.INVALID
                val strips = if (rowsPerStrip >= height) {
                    1L
                } else {
                    (height + rowsPerStrip - 1) / rowsPerStrip
                }
                strips * if (planar == 2L) spp else 1
            }
        }
        if (expectedCount != null &&
            offsets.size.toLong() != expectedCount
        ) {
            return Structure.INVALID
        }
        // Byte pixel không nén kỳ vọng cho từng strip/tile.
        fun rowBytes(sampleBits: Long): Long =
            (width * sampleBits + 7) / 8
        val uncompressed = compression == 1L
        for (index in offsets.indices) {
            val offset = offsets[index]
            val count = counts[index]
            if (count <= 0 || offset < 8) {
                return Structure.INVALID
            }
            if (offset + count > bytes.size) {
                return Structure.TRUNCATED
            }
            // Dữ liệu không được đè lên IFD của chính trang.
            if (offset < ifdEnd && offset + count > ifdStart) {
                return Structure.INVALID
            }
            // Byte raw kỳ vọng của strip/tile này (null khi
            // không khai RowsPerStrip mà nhiều strip: không
            // biết mỗi strip bao nhiêu hàng).
            val expectedBytes: Long? = run {
                if (isTile) {
                    val tileW = first(322)!!
                    val tileH = first(323)!!
                    val tileRow = if (planar == 2L) {
                        val sample = index /
                            (offsets.size / spp).coerceAtLeast(1)
                        (tileW * bits[sample.coerceIn(
                            0, spp - 1,
                        )] + 7) / 8
                    } else {
                        (tileW * bits.sum() + 7) / 8
                    }
                    tileRow * tileH
                } else if (planar == 2L) {
                    val stripsPerSample =
                        offsets.size / spp
                    if (stripsPerSample <= 0) {
                        return Structure.INVALID
                    }
                    val sample = index / stripsPerSample
                    val stripInSample = index % stripsPerSample
                    val rowsPerStrip = first(278) ?: height
                    val rows = minOf(
                        rowsPerStrip,
                        height - stripInSample * rowsPerStrip,
                    )
                    if (rows <= 0) return Structure.INVALID
                    rowBytes(
                        bits[sample.coerceIn(0, spp - 1)],
                    ) * rows
                } else {
                    val rowsPerStrip = first(278)
                    val rows = if (rowsPerStrip == null) {
                        // Không khai RowsPerStrip mà nhiều
                        // strip: chỉ kiểm tổng ở dưới.
                        if (offsets.size == 1) height else -1L
                    } else {
                        minOf(
                            rowsPerStrip,
                            height - index * rowsPerStrip,
                        )
                    }
                    if (rows == -1L) {
                        null
                    } else {
                        if (rows <= 0) return Structure.INVALID
                        rowBytes(bits.sum()) * rows
                    }
                }
            }
            if (uncompressed) {
                if (expectedBytes != null &&
                    count < expectedBytes
                ) {
                    return Structure.INVALID
                }
            } else if (!tiffCompressedValid(
                    bytes, offset.toInt(), count.toInt(),
                    compression, expectedBytes,
                )
            ) {
                // Strip nén rác (LZW/PackBits/Deflate/JPEG
                // không giải ra đủ byte raw kỳ vọng) là hỏng
                // cố định, không phải ảnh hoàn chỉnh.
                return Structure.INVALID
            }
        }
        if (uncompressed && !isTile && planar == 1L &&
            first(278) == null && offsets.size > 1
        ) {
            val totalExpected = rowBytes(bits.sum()) * height
            if (counts.sum() < totalExpected) {
                return Structure.INVALID
            }
        }
        return Structure.COMPLETE
    }

    /**
     * Strip/tile TIFF nén phải giải ra đúng byte raw kỳ vọng
     * (khi biết): LZW (5) giải mã code MSB-first early-change,
     * PackBits (32773) đếm byte giải nén, Deflate (8/32946)
     * inflate, JPEG (6/7) strip là luồng JPEG có SOF/SOS/EOI
     * (bảng có thể nằm ở JPEGTables). Nén khác (CCITT...) chỉ
     * kiểm tối thiểu 2 byte như trước.
     */
    private fun tiffCompressedValid(
        bytes: ByteArray,
        offset: Int,
        count: Int,
        compression: Long,
        expectedBytes: Long?,
    ): Boolean {
        if (count < 2) return false
        return when (compression) {
            5L -> tiffLzwValid(
                bytes, offset, count, expectedBytes,
            )
            32773L -> {
                var pos = offset
                val end = offset + count
                var produced = 0L
                while (pos < end) {
                    val header = bytes[pos].toInt()
                    pos++
                    when {
                        header in 0..127 -> {
                            produced += header + 1
                            pos += header + 1
                        }
                        header in -127..-1 -> {
                            produced += 1 - header
                            pos += 1
                        }
                        else -> Unit // -128: no-op
                    }
                    if (pos > end) return false
                    if (expectedBytes != null &&
                        produced > expectedBytes
                    ) {
                        return false
                    }
                }
                pos == end && produced > 0 &&
                    (expectedBytes == null ||
                        produced == expectedBytes)
            }
            8L, 32946L -> {
                // 8 là zlib, 32946 bản cũ có thể raw deflate:
                // thử cả hai, một đường ra đúng kỳ vọng là đạt.
                listOf(false, true).any { nowrap ->
                    val inflater =
                        java.util.zip.Inflater(nowrap)
                    try {
                        inflater.setInput(bytes, offset, count)
                        val buffer = ByteArray(64 * 1024)
                        var produced = 0L
                        var ok = true
                        while (!inflater.finished()) {
                            val n = inflater.inflate(buffer)
                            if (n == 0) {
                                ok = inflater.finished()
                                break
                            }
                            produced += n
                            if (expectedBytes != null &&
                                produced > expectedBytes
                            ) {
                                ok = false
                                break
                            }
                        }
                        ok && inflater.finished() &&
                            produced > 0 &&
                            (expectedBytes == null ||
                                produced == expectedBytes)
                    } catch (e: Exception) {
                        false
                    } finally {
                        inflater.end()
                    }
                }
            }
            6L, 7L -> {
                // Strip JPEG: SOI ... SOF ... SOS ... EOI cuối
                // strip. Hai byte FF D8 rác không qua được.
                val end = offset + count
                if (count < 20 ||
                    bytes[offset] != 0xFF.toByte() ||
                    bytes[offset + 1] != 0xD8.toByte() ||
                    bytes[end - 2] != 0xFF.toByte() ||
                    bytes[end - 1] != 0xD9.toByte()
                ) {
                    return false
                }
                var pos = offset + 2
                var sawSof = false
                var sawSos = false
                while (pos + 4 <= end) {
                    if (bytes[pos] != 0xFF.toByte()) break
                    val marker =
                        bytes[pos + 1].toInt() and 0xFF
                    if (marker == 0xDA) {
                        sawSos = true
                        break
                    }
                    if (marker == 0xD9 || marker == 0x00 ||
                        marker in 0xD0..0xD7
                    ) {
                        break
                    }
                    if (isSofMarker(marker)) sawSof = true
                    val len = ((bytes[pos + 2].toInt() and
                        0xFF) shl 8) or
                        (bytes[pos + 3].toInt() and 0xFF)
                    if (len < 2 || pos + 2 + len > end) break
                    pos += 2 + len
                }
                sawSof && sawSos
            }
            else -> true
        }
    }

    /**
     * Giải mã đếm byte LZW TIFF (code MSB-first, ClearCode
     * 256, EOI 257, độ rộng code 9..12 tăng sớm khi bảng chạm
     * 2^width - 1). Chỉ đếm độ dài entry qua bảng prefix, không
     * dựng dữ liệu. Ra đúng kỳ vọng + gặp EOI mới đạt.
     */
    private fun tiffLzwValid(
        bytes: ByteArray,
        offset: Int,
        count: Int,
        expectedBytes: Long?,
    ): Boolean {
        val totalBits = count.toLong() * 8
        var bitPos = 0L
        fun readCode(width: Int): Int? {
            if (bitPos + width > totalBits) return null
            var value = 0
            repeat(width) {
                val byteIndex = offset +
                    (bitPos / 8).toInt()
                val bit = (bytes[byteIndex].toInt() shr
                    (7 - (bitPos % 8).toInt())) and 1
                value = (value shl 1) or bit
                bitPos++
            }
            return value
        }
        // Bảng: độ dài entry + byte đầu của entry.
        val lengths = IntArray(4096) { if (it < 256) 1 else 0 }
        val firstBytes = IntArray(4096) { if (it < 256) it else 0 }
        var tableSize = 258
        var width = 9
        var prevLength = -1
        var prevFirst = 0
        var produced = 0L
        while (true) {
            val code = readCode(width) ?: return false
            when {
                code == 257 -> {
                    return produced > 0 &&
                        (expectedBytes == null ||
                            produced == expectedBytes)
                }
                code == 256 -> {
                    tableSize = 258
                    width = 9
                    val first = readCode(width)
                        ?: return false
                    if (first >= 256) return false
                    produced += 1
                    prevLength = 1
                    prevFirst = first
                }
                else -> {
                    if (prevLength < 0) return false
                    val entryLength: Int
                    val entryFirst: Int
                    when {
                        code < tableSize -> {
                            entryLength = lengths[code]
                            entryFirst = firstBytes[code]
                        }
                        code == tableSize -> {
                            entryLength = prevLength + 1
                            entryFirst = prevFirst
                        }
                        else -> return false
                    }
                    produced += entryLength
                    if (expectedBytes != null &&
                        produced > expectedBytes
                    ) {
                        return false
                    }
                    if (tableSize < 4096) {
                        lengths[tableSize] = prevLength + 1
                        firstBytes[tableSize] = prevFirst
                        tableSize++
                        if (tableSize >= (1 shl width) - 1 &&
                            width < 12
                        ) {
                            width++
                        }
                    }
                    prevLength = entryLength
                    prevFirst = entryFirst
                }
            }
            if (expectedBytes != null &&
                produced > expectedBytes
            ) {
                return false
            }
        }
    }

    /**
     * ICO hoàn chỉnh: mọi entry trỏ tới ảnh nhúng hoàn chỉnh
     * (PNG validate đầy đủ hoặc DIB đủ palette + XOR + AND
     * mask) khớp kích thước/bpp của entry. Entry chỉ chứa chữ
     * ký PNG/header DIB là INVALID; entry vượt cuối file là
     * TRUNCATED; tiền tố header 1-5 byte là TRUNCATED.
     */
    private fun icoStructure(bytes: ByteArray): Structure? {
        val signature = byteArrayOf(0, 0, 1, 0)
        if (bytes.size < 6 ||
            !bytes.copyOfRange(0, minOf(bytes.size, 4))
                .contentEquals(
                    signature.copyOf(minOf(bytes.size, 4)),
                )
        ) {
            return if (bytes.size < 6 &&
                (isSignaturePrefix(bytes, signature) ||
                    (bytes.size >= 4 &&
                        bytes.copyOfRange(0, 4)
                            .contentEquals(signature)))
            ) {
                Structure.TRUNCATED
            } else {
                null
            }
        }
        if (bytes.size < 6) return Structure.TRUNCATED
        val count = le16(bytes, 4)
        if (count <= 0 || count > 256) return Structure.INVALID
        val entriesEnd = 6L + count * 16L
        if (entriesEnd > bytes.size) return Structure.TRUNCATED
        for (i in 0 until count) {
            val e = 6 + i * 16
            val entryW = bytes[e].toInt() and 0xFF
            val entryH = bytes[e + 1].toInt() and 0xFF
            if (bytes[e + 3] != 0.toByte()) {
                return Structure.INVALID
            }
            val entryBpp = le16(bytes, e + 6)
            val size = le32(bytes, e + 8)
            val offset = le32(bytes, e + 12)
            if (size <= 0 || offset < entriesEnd) {
                return Structure.INVALID
            }
            if (offset + size > bytes.size) {
                return Structure.TRUNCATED
            }
            val embedded = bytes.copyOfRange(
                offset.toInt(), (offset + size).toInt(),
            )
            val wantW = if (entryW == 0) 256 else entryW
            val wantH = if (entryH == 0) 256 else entryH
            val ok = if (isPngSignature(embedded)) {
                pngStructure(embedded) == Structure.COMPLETE &&
                    dimensions(embedded) == (wantW to wantH)
            } else {
                icoDibValid(
                    embedded, wantW, wantH, entryBpp,
                )
            }
            if (!ok) return Structure.INVALID
        }
        return Structure.COMPLETE
    }

    /** DIB trong ICO: header + palette + XOR bitmap + AND mask. */
    private fun icoDibValid(
        dib: ByteArray,
        wantW: Int,
        wantH: Int,
        entryBpp: Int,
    ): Boolean {
        if (dib.size < 40) return false
        val dibSize = le32(dib, 0)
        if (dibSize !in setOf(40L, 52L, 56L, 108L, 124L) ||
            dibSize > dib.size
        ) {
            return false
        }
        val width = le32Signed(dib, 4)
        val height2 = le32Signed(dib, 8)
        val planes = le16(dib, 12)
        val bpp = le16(dib, 14)
        val compression = le32(dib, 16)
        val colorsUsed = le32(dib, 32)
        if (width != wantW || height2 != wantH * 2 ||
            planes != 1 ||
            bpp !in setOf(1, 4, 8, 16, 24, 32) ||
            (entryBpp != 0 && entryBpp != bpp) ||
            compression !in setOf(0L, 3L)
        ) {
            return false
        }
        var paletteBytes = 0L
        if (bpp <= 8) {
            val maxColors = 1L shl bpp
            val colors = when {
                colorsUsed == 0L -> maxColors
                colorsUsed <= maxColors -> colorsUsed
                else -> return false
            }
            paletteBytes = colors * 4
        }
        var masksBytes = 0L
        if (compression == 3L && dibSize == 40L) masksBytes = 12
        val xorStride = ((width.toLong() * bpp + 31) / 32) * 4
        val andStride = ((width.toLong() + 31) / 32) * 4
        val total = dibSize + paletteBytes + masksBytes +
            xorStride * wantH + andStride * wantH
        return total == dib.size.toLong()
    }

    private fun isJxlHeader(bytes: ByteArray): Boolean =
        (bytes.size >= 2 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0x0A.toByte()) ||
            (bytes.size >= 12 &&
                bytes.copyOfRange(0, 12).contentEquals(
                    byteArrayOf(
                        0, 0, 0, 0x0C, 'J'.code.toByte(),
                        'X'.code.toByte(), 'L'.code.toByte(),
                        ' '.code.toByte(), 0x0D, 0x0A,
                        0x87.toByte(), 0x0A,
                    ),
                ))

    /**
     * JXL: container duyệt hộp đủ ftyp brand "jxl " + codestream
     * trong jxlc (hoặc ghép jxlp theo thứ tự) parse được size
     * header + metadata header và đủ dài cho một khung hình
     * thật. Codestream thô FF0A + rác ngắn bị loại; tiền tố chữ
     * ký container/codestream dở dang là TRUNCATED.
     */
    private fun jxlStructure(bytes: ByteArray): Structure? {
        val containerSig = byteArrayOf(
            0, 0, 0, 0x0C, 'J'.code.toByte(), 'X'.code.toByte(),
            'L'.code.toByte(), ' '.code.toByte(), 0x0D, 0x0A,
            0x87.toByte(), 0x0A,
        )
        if (bytes.size >= 2 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0x0A.toByte()
        ) {
            return jxlCodestreamStructure(bytes, inContainer = false)
        }
        if (bytes.size < 12) {
            return if (isSignaturePrefix(bytes, containerSig)) {
                Structure.TRUNCATED
            } else {
                null
            }
        }
        if (!bytes.copyOfRange(0, 12).contentEquals(containerSig)) {
            return null
        }
        var pos = 0L
        var sawFtyp = false
        var codestream: ByteArray? = null
        val fragments = mutableListOf<Pair<Int, ByteArray>>()
        var sawLastFragment = false
        while (pos < bytes.size) {
            if (pos + 8 > bytes.size) return Structure.TRUNCATED
            val box = isoBoxAt(bytes, pos, bytes.size.toLong())
                ?: return Structure.INVALID
            val (type, header, boxSize) = box
            if (pos + boxSize > bytes.size) {
                return Structure.TRUNCATED
            }
            val payloadStart = (pos + header).toInt()
            val payloadSize = (boxSize - header).toInt()
            when (type) {
                "ftyp" -> {
                    if (boxSize < 16 ||
                        ascii(bytes, payloadStart, 4) != "jxl "
                    ) {
                        return Structure.INVALID
                    }
                    sawFtyp = true
                }
                "jxlc" -> {
                    if (codestream != null ||
                        fragments.isNotEmpty()
                    ) {
                        return Structure.INVALID
                    }
                    codestream = bytes.copyOfRange(
                        payloadStart, payloadStart + payloadSize,
                    )
                }
                "jxlp" -> {
                    if (codestream != null || payloadSize < 4) {
                        return Structure.INVALID
                    }
                    val index = be32(bytes, payloadStart)
                    val isLast = index and 0x8000_0000L != 0L
                    val order = (index and 0x7FFF_FFFFL).toInt()
                    if (sawLastFragment) {
                        return Structure.INVALID
                    }
                    if (isLast) sawLastFragment = true
                    fragments += order to bytes.copyOfRange(
                        payloadStart + 4,
                        payloadStart + payloadSize,
                    )
                }
            }
            pos += boxSize
        }
        if (!sawFtyp) return Structure.TRUNCATED
        val stream: ByteArray = when {
            codestream != null -> codestream
            fragments.isNotEmpty() -> {
                if (!sawLastFragment) return Structure.TRUNCATED
                val sorted = fragments.sortedBy { it.first }
                if (sorted.map { it.first } !=
                    sorted.indices.toList()
                ) {
                    return Structure.INVALID
                }
                sorted.fold(ByteArray(0)) { acc, f -> acc + f.second }
            }
            else -> return Structure.TRUNCATED
        }
        return jxlCodestreamStructure(stream, inContainer = true)
    }

    /**
     * Codestream JXL: chữ ký FF0A + SizeHeader (kích thước
     * thật) + ImageMetadata header parse được (extra fields/
     * bit depth/extra channels/color encoding) + đủ byte cho
     * dữ liệu khung hình. Ngắn hơn khung thật tối thiểu mà
     * header còn hợp lệ là TRUNCATED (không phân biệt được với
     * tiền tố file thật); header sai là INVALID.
     */
    private fun jxlCodestreamStructure(
        bytes: ByteArray,
        inContainer: Boolean,
    ): Structure {
        if (bytes.size < 2 ||
            bytes[0] != 0xFF.toByte() ||
            bytes[1] != 0x0A.toByte()
        ) {
            return Structure.INVALID
        }
        val reader = JxlBitReader(bytes, 2)
        val dims = try {
            jxlSizeHeader(reader)
        } catch (e: JxlTruncated) {
            return if (inContainer) {
                Structure.INVALID
            } else {
                Structure.TRUNCATED
            }
        } ?: return Structure.INVALID
        if (dims.first !in 1..100_000 ||
            dims.second !in 1..100_000 ||
            dims.first.toLong() * dims.second > 100_000_000L
        ) {
            return Structure.INVALID
        }
        try {
            if (!jxlMetadataValid(reader)) {
                return Structure.INVALID
            }
        } catch (e: JxlTruncated) {
            return if (inContainer) {
                Structure.INVALID
            } else {
                Structure.TRUNCATED
            }
        }
        // Khung JXL thật nhỏ nhất (1x1) khoảng 60 byte; dưới
        // 40 byte chưa đủ dữ liệu khung hình.
        if (bytes.size < 40) {
            return if (inContainer) {
                Structure.INVALID
            } else {
                Structure.TRUNCATED
            }
        }
        return Structure.COMPLETE
    }

    private class JxlTruncated : Exception()

    /** Đọc bit LSB-first của codestream JXL. */
    private class JxlBitReader(
        private val bytes: ByteArray,
        startByte: Int,
    ) {
        private var bitPos = startByte.toLong() * 8

        fun read(count: Int): Long {
            var value = 0L
            for (i in 0 until count) {
                val byteIndex = (bitPos / 8).toInt()
                if (byteIndex >= bytes.size) throw JxlTruncated()
                val bit = ((bytes[byteIndex].toInt() and 0xFF) shr
                    (bitPos % 8).toInt()) and 1
                value = value or (bit.toLong() shl i)
                bitPos++
            }
            return value
        }

        /** U32 của JXL: selector 2 bit + phân phối. */
        fun u32(
            dist: List<Pair<Int, Long>>,
        ): Long {
            val (bits, offset) = dist[read(2).toInt()]
            return offset + if (bits > 0) read(bits) else 0L
        }
    }

    /** SizeHeader JXL: (rộng, cao) hoặc null khi ratio lạ. */
    private fun jxlSizeHeader(
        reader: JxlBitReader,
    ): Pair<Int, Int>? {
        val ratios = listOf(
            0.0, 1.0, 6.0 / 5, 4.0 / 3, 3.0 / 2, 16.0 / 9,
            5.0 / 4, 2.0,
        )
        val height: Long
        val width: Long
        if (reader.read(1) == 1L) {
            height = (reader.read(5) + 1) * 8
            val ratio = reader.read(3).toInt()
            width = if (ratio == 0) {
                (reader.read(5) + 1) * 8
            } else {
                kotlin.math.round(height * ratios[ratio]).toLong()
            }
        } else {
            val lengths = intArrayOf(9, 13, 18, 30)
            height = reader.read(
                lengths[reader.read(2).toInt()],
            ) + 1
            val ratio = reader.read(3).toInt()
            width = if (ratio == 0) {
                reader.read(lengths[reader.read(2).toInt()]) + 1
            } else {
                kotlin.math.round(height * ratios[ratio]).toLong()
            }
        }
        if (width <= 0 || height <= 0 ||
            width > Int.MAX_VALUE || height > Int.MAX_VALUE
        ) {
            return null
        }
        return width.toInt() to height.toInt()
    }

    /** PreviewHeader: như SizeHeader nhưng trường nhỏ hơn. */
    private fun jxlPreviewHeader(reader: JxlBitReader): Boolean {
        val dims = if (reader.read(1) == 1L) {
            val h = (reader.read(5) + 1) * 8
            val ratio = reader.read(3).toInt()
            val w = if (ratio == 0) {
                (reader.read(5) + 1) * 8
            } else {
                h
            }
            w to h
        } else {
            val lengths = intArrayOf(6, 8, 10, 12)
            val h = reader.read(lengths[reader.read(2).toInt()]) + 1
            val ratio = reader.read(3).toInt()
            val w = if (ratio == 0) {
                reader.read(lengths[reader.read(2).toInt()]) + 1
            } else {
                h
            }
            w to h
        }
        return dims.first in 1..4096 && dims.second in 1..4096
    }

    /** BitDepth JXL: float chỉ nhận cặp bits/exponent thật. */
    private fun jxlBitDepthValid(reader: JxlBitReader): Boolean {
        return if (reader.read(1) == 1L) {
            val bits = reader.read(4) + 1
            val exponent = reader.read(4) + 1
            (bits == 16L && exponent == 5L) ||
                (bits == 32L && exponent == 8L)
        } else {
            val bits = reader.u32(
                listOf(0 to 8L, 0 to 10L, 0 to 12L, 6 to 1L),
            )
            bits in 1..32
        }
    }

    /**
     * ImageMetadata header tới hết color encoding: extra
     * fields (orientation/intrinsic/preview/animation), bit
     * depth, extra channels, xyb, color encoding enum hợp lệ.
     */
    private fun jxlMetadataValid(reader: JxlBitReader): Boolean {
        if (reader.read(1) == 1L) return true // all_default
        if (reader.read(1) == 1L) { // extra_fields
            reader.read(3) // orientation - 1
            if (reader.read(1) == 1L) {
                val intrinsic = jxlSizeHeader(reader)
                    ?: return false
                if (intrinsic.first !in 1..100_000 ||
                    intrinsic.second !in 1..100_000
                ) {
                    return false
                }
            }
            if (reader.read(1) == 1L &&
                !jxlPreviewHeader(reader)
            ) {
                return false
            }
            if (reader.read(1) == 1L) { // animation header
                reader.u32(
                    listOf(
                        0 to 100L, 0 to 1000L,
                        10 to 1L, 30 to 1L,
                    ),
                )
                reader.u32(
                    listOf(
                        0 to 1L, 0 to 1001L, 8 to 1L, 10 to 1L,
                    ),
                )
                reader.u32(
                    listOf(
                        0 to 0L, 3 to 1L, 16 to 1L, 32 to 1L,
                    ),
                )
                reader.read(1) // have_timecodes
            }
        }
        if (!jxlBitDepthValid(reader)) return false
        reader.read(1) // modular_16bit_buffer_sufficient
        val extraChannels = reader.u32(
            listOf(0 to 0L, 0 to 1L, 0 to 2L, 4 to 3L),
        )
        if (extraChannels > 20) return false
        repeat(extraChannels.toInt()) {
            if (reader.read(1) == 0L) { // không all_default
                val type = reader.u32(
                    listOf(0 to 0L, 0 to 1L, 0 to 2L, 4 to 3L),
                )
                if (type > 20) return false
                if (!jxlBitDepthValid(reader)) return false
                reader.read(3) // dim_shift
                val nameLength = reader.u32(
                    listOf(
                        0 to 0L, 4 to 16L, 5 to 48L, 10 to 1008L,
                    ),
                )
                if (nameLength > 1024) return false
                repeat(nameLength.toInt()) { reader.read(8) }
                if (type == 0L) reader.read(1) // alpha_associated
                if (type == 2L) {
                    repeat(4) { reader.read(16) } // spot color
                }
            }
        }
        reader.read(1) // xyb_encoded
        if (reader.read(1) == 0L) { // color encoding không default
            val wantIcc = reader.read(1) == 1L
            if (!wantIcc) {
                val colorSpace = reader.u32(
                    listOf(0 to 0L, 0 to 1L, 0 to 2L, 0 to 3L),
                )
                if (colorSpace != 1L) { // không phải Gray
                    reader.u32(
                        listOf(
                            0 to 1L, 0 to 2L, 0 to 10L, 0 to 11L,
                        ),
                    )
                    reader.u32(
                        listOf(
                            0 to 1L, 0 to 2L, 0 to 9L, 0 to 11L,
                        ),
                    )
                    if (reader.read(1) == 1L) {
                        reader.read(24) // gamma
                    } else {
                        reader.u32(
                            listOf(
                                0 to 1L, 0 to 2L, 0 to 8L, 4 to 13L,
                            ),
                        )
                    }
                }
                reader.u32(
                    listOf(0 to 0L, 0 to 1L, 0 to 2L, 0 to 3L),
                )
            }
        }
        return true
    }

    private fun decodeSvgText(bytes: ByteArray): String? {
        return try {
            when {
                bytes.size >= 2 &&
                    bytes[0] == 0xFF.toByte() &&
                    bytes[1] == 0xFE.toByte() ->
                    String(bytes, Charsets.UTF_16LE)
                bytes.size >= 2 &&
                    bytes[0] == 0xFE.toByte() &&
                    bytes[1] == 0xFF.toByte() ->
                    String(bytes, Charsets.UTF_16BE)
                else -> Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString()
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Tên local của một QName SVG: "svg:rect" -> "rect",
     * "rect" -> "rect". QName hỏng (thừa dấu ':', thiếu
     * tiền tố/local, local/tiền tố bắt đầu bằng số) trả
     * nguyên tên để không khớp tập phần tử vẽ/non-rendering
     * hay gốc "svg" (W1 vòng 8).
     */
    private fun svgLocalName(name: String): String {
        val colon = name.indexOf(':')
        if (colon < 0) return name
        if (colon == 0 || colon == name.lastIndex) return name
        if (name.indexOf(':', colon + 1) >= 0) return name
        val prefixFirst = name[0]
        val localFirst = name[colon + 1]
        if (!(prefixFirst.isLetter() || prefixFirst == '_') ||
            !(localFirst.isLetter() || localFirst == '_')
        ) {
            return name
        }
        return name.substring(colon + 1)
    }

    /**
     * true khi [name] (tên thẻ gốc chưa có ký tự kết thúc,
     * cắt ở cuối text) còn có thể thành gốc SVG khi file
     * ghi tiếp: chưa có tiền tố thì tên hiện tại có thể là
     * "svg" hoặc tiền tố namespace chờ ":svg"; đã có tiền
     * tố thì phần local phải đang là tiền tố của "svg".
     * Tên không thể thành gốc SVG là rác cố định.
     */
    private fun svgRootNamePossible(name: String): Boolean {
        val colon = name.indexOf(':')
        if (colon < 0) return true
        if (name.indexOf(':', colon + 1) >= 0) return false
        val local = name.substring(colon + 1)
        return "svg".startsWith(local)
    }

    /**
     * Chỉ số ngay sau '>' đóng DOCTYPE bắt đầu tại [start]
     * ("<!DOCTYPE"), null nếu chưa đóng (cụt). Quét tôn
     * trọng quote đơn/đôi + comment/PI: entity chứa ]/>
     * trong quote (<!ENTITY x "a]b>c">) không làm bracket
     * về 0 hay đóng DOCTYPE sớm (W2 vòng 8); '>' trong
     * internal subset [...] chỉ đóng khai báo con, DOCTYPE
     * chỉ đóng ở '>' ngoài subset + ngoài quote.
     */
    private fun svgDoctypeEnd(text: String, start: Int): Int? {
        var j = start + 9
        var bracket = 0
        var quote: Char? = null
        while (j < text.length) {
            val c = text[j]
            when {
                quote != null -> if (c == quote) quote = null
                c == '"' || c == '\'' -> quote = c
                text.startsWith("<!--", j) -> {
                    val end = text.indexOf("-->", j + 4)
                    if (end < 0) return null
                    j = end + 2
                }
                text.startsWith("<?", j) -> {
                    val end = text.indexOf("?>", j + 2)
                    if (end < 0) return null
                    j = end + 1
                }
                c == '[' -> bracket++
                c == ']' -> if (bracket > 0) bracket--
                c == '>' && bracket == 0 -> return j + 1
            }
            j++
        }
        return null
    }

    /**
     * Vị trí bắt đầu thẻ gốc SVG sau BOM/khoảng trắng/prolog
     * XML/comment/DOCTYPE, null nếu không phải SVG, -1 nếu
     * cụt giữa prolog/tên gốc. Gốc nhận cả dạng tiền tố
     * namespace <prefix:svg> (W1 vòng 8); tên gốc cắt ở
     * cuối text mà còn khả năng thành (prefix:)svg là cụt.
     */
    private fun svgRootStart(text: String): Int? {
        var i = 0
        if (text.startsWith("\uFEFF")) i = 1
        while (true) {
            while (i < text.length && text[i].isWhitespace()) i++
            when {
                text.startsWith("<?", i) -> {
                    val end = text.indexOf("?>", i + 2)
                    if (end < 0) return -1
                    i = end + 2
                }
                text.startsWith("<!--", i) -> {
                    val end = text.indexOf("-->", i + 4)
                    if (end < 0) return -1
                    i = end + 3
                }
                text.regionMatches(
                    i, "<!DOCTYPE", 0, 9, ignoreCase = true,
                ) -> {
                    i = svgDoctypeEnd(text, i) ?: return -1
                }
                else -> break
            }
        }
        if (i >= text.length) return -1
        if (text[i] != '<') return null
        var j = i + 1
        if (j >= text.length) return -1
        if (!(text[j].isLetter() || text[j] == '_')) return null
        val nameStart = j
        while (j < text.length &&
            (text[j].isLetterOrDigit() || text[j] in "_:.-")
        ) {
            j++
        }
        val name = text.substring(nameStart, j)
        if (j >= text.length) {
            return if (svgRootNamePossible(name)) -1 else null
        }
        val c = text[j]
        if (!(c.isWhitespace() || c == '>' || c == '/')) {
            return null
        }
        return if (svgLocalName(name) == "svg") i else null
    }

    private fun isSvgHead(bytes: ByteArray): Boolean {
        val head = bytes.copyOf(minOf(bytes.size, 8192))
        val text = decodeSvgText(head) ?: return false
        val start = svgRootStart(text) ?: return false
        if (start < 0) return false
        // Thẻ mở gốc phải đóng được trong phần head đã đọc.
        return scanTagEnd(text, start) != null
    }

    /** Chỉ số ngay sau '>' của thẻ mở tại [start], tôn trọng quote. */
    private fun scanTagEnd(text: String, start: Int): Int? {
        var i = start + 1
        var quote: Char? = null
        while (i < text.length) {
            val c = text[i]
            when {
                quote != null -> if (c == quote) quote = null
                c == '"' || c == '\'' -> quote = c
                c == '>' -> return i + 1
                c == '<' -> return null
            }
            i++
        }
        return null
    }

    /**
     * true khi text còn có thể là tiền tố cụt của một file SVG:
     * prolog (PI/comment/DOCTYPE) đã đóng thì xét phần còn lại,
     * prolog chưa đóng hoặc đuôi là tiền tố dở của opener/thẻ
     * gốc đều còn khả năng thành SVG hoàn chỉnh.
     */
    private fun svgPrefixPossible(text: String): Boolean {
        var i = 0
        if (text.startsWith("\uFEFF")) i = 1
        while (true) {
            while (i < text.length && text[i].isWhitespace()) i++
            when {
                text.startsWith("<?", i) -> {
                    val end = text.indexOf("?>", i + 2)
                    if (end < 0) return true
                    i = end + 2
                }
                text.startsWith("<!--", i) -> {
                    val end = text.indexOf("-->", i + 4)
                    if (end < 0) return true
                    i = end + 3
                }
                text.regionMatches(
                    i, "<!DOCTYPE", 0, 9, ignoreCase = true,
                ) -> {
                    // Quét DOCTYPE tôn trọng quote như
                    // svgRootStart (W2 vòng 8): chưa đóng
                    // là tiền tố cụt còn khả năng thành SVG.
                    i = svgDoctypeEnd(text, i) ?: return true
                }
                else -> break
            }
        }
        val tail = text.substring(i)
        if (tail.isEmpty()) return true
        // Opener prolog cắt dở ("<", "<!", "<!-", "<?",
        // "<!DOCTY"...; DOCTYPE khớp không phân biệt hoa
        // thường như svgRootStart) còn thành SVG được.
        if ("<?".startsWith(tail) || "<!--".startsWith(tail) ||
            "<!DOCTYPE".startsWith(tail, ignoreCase = true)
        ) {
            return true
        }
        // Thẻ gốc cắt giữa tên: "<" + tên còn khả năng
        // thành (prefix:)svg (W1 vòng 8). Có ký tự kết
        // thúc/ký tự lạ thì svgRootStart đã quyết định
        // không phải SVG, ở đây trả false (rác cố định).
        if (tail[0] != '<') return false
        val name = tail.substring(1)
        if (!(name[0].isLetter() || name[0] == '_')) {
            return false
        }
        if (!name.all {
                it.isLetterOrDigit() || it in "_:.-"
            }
        ) {
            return false
        }
        return svgRootNamePossible(name)
    }

    /**
     * true khi đuôi text tại [i] là opener dở dang ở cuối file
     * ("<", "<!", "<!-", "<![", "<![CDATA" chưa đủ "["): tiền
     * tố cắt trong opener comment/CDATA/PI của SVG thật là cụt,
     * không phải rác cố định (V1 vòng 7).
     */
    private fun svgDanglingOpener(text: String, i: Int): Boolean {
        if (text.length - i >= 9) return false
        val tail = text.substring(i)
        return listOf("<?", "<!--", "<![CDATA[").any {
            it.startsWith(tail)
        }
    }

    /**
     * SVG hoàn chỉnh: XML well-formed (stack thẻ khớp, thuộc
     * tính đóng quote), gốc <svg> có phần tử vẽ thật, sau gốc
     * chỉ comment/PI/khoảng trắng. Cụt giữa prolog/thẻ/comment
     * là TRUNCATED; thẻ lệch/rác sau gốc/không có nội dung vẽ
     * là INVALID.
     */
    private fun svgStructure(bytes: ByteArray): Structure? {
        // BOM dở dang ở đầu file là tiền tố cụt: UTF-8
        // (EF / EF BB) và UTF-16 (một byte FF/FE).
        val utf8Bom = byteArrayOf(
            0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte(),
        )
        if (isSignaturePrefix(bytes, utf8Bom)) {
            return Structure.TRUNCATED
        }
        if (bytes.size == 1 &&
            (bytes[0] == 0xFF.toByte() ||
                bytes[0] == 0xFE.toByte())
        ) {
            return Structure.TRUNCATED
        }
        // UTF-16 cắt lẻ byte: phần chẵn còn dáng SVG (kể cả đã
        // đóng gốc, byte lẻ có thể là nửa đầu ký tự comment/PI
        // tiếp theo) thì là cụt; phần chẵn rác thì giữ rác.
        val utf16 = bytes.size >= 2 &&
            ((bytes[0] == 0xFF.toByte() &&
                bytes[1] == 0xFE.toByte()) ||
                (bytes[0] == 0xFE.toByte() &&
                    bytes[1] == 0xFF.toByte()))
        if (utf16 && bytes.size % 2 == 1) {
            val even = decodeSvgText(
                bytes.copyOf(bytes.size - 1),
            ) ?: return null
            return when (val evenResult = svgTextStructure(even)) {
                Structure.COMPLETE, Structure.TRUNCATED ->
                    Structure.TRUNCATED
                else -> evenResult
            }
        }
        val text = decodeSvgText(bytes)
        if (text == null) {
            // Cắt giữa ký tự UTF-8/UTF-16 của một SVG thật:
            // bỏ vài byte cuối giải mã được và còn dáng SVG
            // thì là cụt, không phải rác cố định.
            for (trim in 1..3) {
                if (bytes.size <= trim) break
                val partial = decodeSvgText(
                    bytes.copyOf(bytes.size - trim),
                ) ?: continue
                if (svgPrefixPossible(partial) ||
                    svgRootStart(partial) != null
                ) {
                    return Structure.TRUNCATED
                }
            }
            return null
        }
        return svgTextStructure(text)
    }

    /** Kiểm cấu trúc SVG trên text đã giải mã. */
    private fun svgTextStructure(text: String): Structure? {
        val start = svgRootStart(text)
        if (start == null) {
            return if (svgPrefixPossible(text)) {
                Structure.TRUNCATED
            } else {
                null
            }
        }
        if (start < 0) return Structure.TRUNCATED
        val rootStart: Int = start
        val drawing = setOf(
            "path", "rect", "circle", "ellipse", "line",
            "polyline", "polygon", "text", "image", "use",
            "foreignObject",
        )
        // Phần tử vẽ nằm trong defs/symbol/marker/pattern/
        // clipPath/mask không tự hiển thị: SVG chỉ có
        // <defs><rect/></defs> là ảnh trắng, không tính vẽ.
        val nonRendering = setOf(
            "defs", "symbol", "marker", "pattern",
            "clipPath", "mask",
        )
        var sawDrawing = false
        val stack = mutableListOf<String>()
        var i: Int = rootStart
        var rootClosed = false
        while (i < text.length) {
            if (rootClosed) {
                while (i < text.length &&
                    text[i].isWhitespace()
                ) {
                    i++
                }
                when {
                    i >= text.length ->
                        return if (sawDrawing) {
                            Structure.COMPLETE
                        } else {
                            Structure.INVALID
                        }
                    text.startsWith("<!--", i) -> {
                        val end = text.indexOf("-->", i + 4)
                        if (end < 0) return Structure.TRUNCATED
                        i = end + 3
                    }
                    text.startsWith("<?", i) -> {
                        val end = text.indexOf("?>", i + 2)
                        if (end < 0) return Structure.TRUNCATED
                        i = end + 2
                    }
                    svgDanglingOpener(text, i) ->
                        return Structure.TRUNCATED
                    else -> return Structure.INVALID
                }
                continue
            }
            if (text[i] != '<') {
                val next = text.indexOf('<', i)
                i = if (next < 0) text.length else next
                continue
            }
            if (svgDanglingOpener(text, i)) {
                return Structure.TRUNCATED
            }
            when {
                text.startsWith("<!--", i) -> {
                    val end = text.indexOf("-->", i + 4)
                    if (end < 0) return Structure.TRUNCATED
                    i = end + 3
                }
                text.startsWith("<![CDATA[", i) -> {
                    val end = text.indexOf("]]>", i + 9)
                    if (end < 0) return Structure.TRUNCATED
                    i = end + 3
                }
                text.startsWith("<?", i) -> {
                    val end = text.indexOf("?>", i + 2)
                    if (end < 0) return Structure.TRUNCATED
                    i = end + 2
                }
                text.startsWith("</", i) -> {
                    val end = text.indexOf('>', i + 2)
                    if (end < 0) return Structure.TRUNCATED
                    val name = text.substring(i + 2, end).trim()
                    if (stack.isEmpty() ||
                        stack.removeAt(stack.lastIndex) != name
                    ) {
                        return Structure.INVALID
                    }
                    if (stack.isEmpty()) rootClosed = true
                    i = end + 1
                }
                else -> {
                    // Thẻ mở/tự đóng: tên + thuộc tính + '>'.
                    var j = i + 1
                    if (j >= text.length) {
                        return Structure.TRUNCATED
                    }
                    val nameStart = j
                    while (j < text.length &&
                        (text[j].isLetterOrDigit() ||
                            text[j] in "_:.-")
                    ) {
                        j++
                    }
                    if (j == nameStart) {
                        return Structure.INVALID
                    }
                    val name = text.substring(nameStart, j)
                    // Gốc (prefix:)svg theo tên local (W1
                    // vòng 8); stack vẫn giữ tên đầy đủ để
                    // thẻ đóng phải khớp nguyên QName.
                    if (stack.isEmpty() &&
                        svgLocalName(name) != "svg"
                    ) {
                        return Structure.INVALID
                    }
                    var selfClosing = false
                    var tagClosed = false
                    while (j < text.length) {
                        val c = text[j]
                        when {
                            c == '"' || c == '\'' -> {
                                val quoteEnd =
                                    text.indexOf(c, j + 1)
                                if (quoteEnd < 0) {
                                    return Structure.TRUNCATED
                                }
                                j = quoteEnd + 1
                            }
                            c == '/' && j + 1 < text.length &&
                                text[j + 1] == '>' -> {
                                selfClosing = true
                                tagClosed = true
                                j += 2
                                break
                            }
                            c == '>' -> {
                                tagClosed = true
                                j += 1
                                break
                            }
                            c == '<' ->
                                return Structure.INVALID
                            else -> j++
                        }
                    }
                    if (!tagClosed) return Structure.TRUNCATED
                    // Phần tử vẽ/non-rendering có tiền tố
                    // namespace xét theo tên local (W1
                    // vòng 8): <svg:defs><svg:rect/></svg:defs>
                    // vẫn là defs-only, <svg:use/> ngoài
                    // defs vẫn tính vẽ.
                    if (svgLocalName(name) in drawing &&
                        stack.none {
                            svgLocalName(it) in nonRendering
                        }
                    ) {
                        sawDrawing = true
                    }
                    if (selfClosing) {
                        if (stack.isEmpty()) rootClosed = true
                    } else {
                        stack += name
                    }
                    i = j
                }
            }
        }
        // Hết text: gốc đã đóng thì xét nội dung vẽ, chưa
        // đóng là cụt.
        return if (rootClosed) {
            if (sawDrawing) {
                Structure.COMPLETE
            } else {
                Structure.INVALID
            }
        } else {
            Structure.TRUNCATED
        }
    }

    /**
     * Kích thước canvas (rộng, cao) đọc từ header file, null nếu
     * không nhận diện được/hỏng. Dùng để chọn sticker dáng nhỏ
     * (<=512px như sticker thật) thay vì ảnh to hết chiều ngang
     * chat (v2.5: GIF KLIPY gửi Zalo thành ảnh chữ nhật to, nền
     * đen). Chỉ đọc header, không decode ảnh.
     * - GIF: Logical Screen Descriptor, 2x uint16 little-endian.
     * - PNG: IHDR, 2x uint32 big-endian sau chữ ký + độ dài/type.
     * - WebP VP8X: canvas-1 dạng 24-bit LE trong payload.
     * - WebP VP8L: chữ ký 0x2F rồi (rộng-1)/(cao-1) mỗi 14 bit.
     * - WebP VP8 (lossy): frame tag 3 byte + magic 9D 01 2A rồi
     *   scale/dimension 14 bit little-endian.
     */
    fun dimensions(bytes: ByteArray): Pair<Int, Int>? {
        return try {
            when (detectFormatHead(bytes)) {
                Format.GIF -> {
                    if (bytes.size < 10) return null
                    val w = le16(bytes, 6)
                    val h = le16(bytes, 8)
                    if (w > 0 && h > 0) w to h else null
                }
                Format.PNG -> {
                    if (bytes.size < 24) return null
                    val w = be32(bytes, 16)
                    val h = be32(bytes, 20)
                    if (w in 1..100_000 && h in 1..100_000) {
                        w.toInt() to h.toInt()
                    } else {
                        null
                    }
                }
                Format.WEBP -> webpDimensions(bytes)
                Format.JPEG -> jpegDimensions(bytes)
                Format.BMP -> bmpDimensions(bytes)?.takeIf {
                    it.first in 1..100_000 &&
                        it.second in 1..100_000
                }
                Format.HEIC, Format.HEIF, Format.AVIF ->
                    isoBmffDimensions(bytes)
                Format.ICO -> {
                    if (bytes.size < 8) return null
                    val w = bytes[6].toInt() and 0xFF
                    val h = bytes[7].toInt() and 0xFF
                    (if (w == 0) 256 else w) to
                        (if (h == 0) 256 else h)
                }
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Kích thước HEIC/HEIF/AVIF từ hộp ispe trong
     * meta/iprp/ipco. Duyệt hộp theo kích thước khai báo,
     * mọi biên kiểm bằng Long; cấu trúc lạ/cụt trả null
     * (kích thước chỉ là siêu dữ liệu hiển thị, không chặn
     * lưu ảnh).
     */
    private fun isoBmffDimensions(
        bytes: ByteArray,
    ): Pair<Int, Int>? {
        fun boxEnd(start: Int, limit: Int): Int? {
            if (start + 8 > limit) return null
            val size = be32(bytes, start)
            if (size < 8 || start + size > limit) return null
            return (start + size).toInt()
        }
        fun findBox(
            start: Int,
            limit: Int,
            type: String,
        ): Pair<Int, Int>? {
            var pos = start
            while (pos + 8 <= limit) {
                val end = boxEnd(pos, limit) ?: return null
                if (String(bytes, pos + 4, 4, Charsets.US_ASCII) ==
                    type
                ) {
                    return pos to end
                }
                pos = end
            }
            return null
        }
        val meta = findBox(0, bytes.size, "meta") ?: return null
        // meta là FullBox: payload sau header hộp 8 + version/
        // flags 4.
        val iprp = findBox(meta.first + 12, meta.second, "iprp")
            ?: return null
        val ipco = findBox(iprp.first + 8, iprp.second, "ipco")
            ?: return null
        val ispe = findBox(ipco.first + 8, ipco.second, "ispe")
            ?: return null
        // ispe: header 8 + version/flags 4 + rộng/cao BE32.
        if (ispe.first + 20 > ispe.second) return null
        val w = be32(bytes, ispe.first + 12)
        val h = be32(bytes, ispe.first + 16)
        return if (w in 1..100_000 && h in 1..100_000) {
            w.toInt() to h.toInt()
        } else {
            null
        }
    }

    /** JPEG: duyệt marker tới SOF0/SOF2 đọc cao/rộng (v3.0, JPG nhập). */
    private fun jpegDimensions(bytes: ByteArray): Pair<Int, Int>? {
        var i = 2
        while (i + 9 < bytes.size) {
            if (bytes[i] != 0xFF.toByte()) return null
            val marker = bytes[i + 1].toInt() and 0xFF
            if (marker == 0xC0 || marker == 0xC2) {
                val h = ((bytes[i + 5].toInt() and 0xFF) shl 8) or
                    (bytes[i + 6].toInt() and 0xFF)
                val w = ((bytes[i + 7].toInt() and 0xFF) shl 8) or
                    (bytes[i + 8].toInt() and 0xFF)
                return if (w > 0 && h > 0) w to h else null
            }
            if (marker == 0xD8 || marker == 0x01 ||
                marker in 0xD0..0xD7
            ) {
                i += 2
                continue
            }
            val len = ((bytes[i + 2].toInt() and 0xFF) shl 8) or
                (bytes[i + 3].toInt() and 0xFF)
            if (len < 2) return null
            i += 2 + len
        }
        return null
    }

    /** Kích thước canvas của file (đọc tối đa 64KB đầu), null nếu lạ. */
    fun dimensionsOfFile(file: File): Pair<Int, Int>? {
        return try {
            if (!file.isFile || file.length() == 0L) {
                null
            } else {
                val head = ByteArray(64 * 1024)
                val read = file.inputStream().use { input ->
                    var total = 0
                    while (total < head.size) {
                        val n = input.read(head, total, head.size - total)
                        if (n < 0) break
                        total += n
                    }
                    total
                }
                if (read <= 0) null else dimensions(head.copyOf(read))
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun le16(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun le32(bytes: ByteArray, offset: Int): Long =
        (bytes[offset].toLong() and 0xFF) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFF) shl 24)

    private fun le32Signed(bytes: ByteArray, offset: Int): Int =
        le32(bytes, offset).toInt()

    private fun be32(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)

    private fun le64(bytes: ByteArray, offset: Int): Long {
        var v = 0L
        for (i in 7 downTo 0) {
            v = (v shl 8) or (bytes[offset + i].toLong() and 0xFF)
        }
        return v
    }

    private fun be64(bytes: ByteArray, offset: Int): Long {
        var v = 0L
        for (i in 0..7) {
            v = (v shl 8) or (bytes[offset + i].toLong() and 0xFF)
        }
        return v
    }

    private fun webpDimensions(bytes: ByteArray): Pair<Int, Int>? {
        if (bytes.size < 21) return null
        val fourCc = String(bytes, 12, 4, Charsets.US_ASCII)
        val payload = 20 // RIFF(12) + chunk header(8)
        return when (fourCc) {
            "VP8X" -> {
                // Payload: cờ(1) + dự trữ(3) + (rộng-1)24LE + (cao-1)24LE.
                if (bytes.size < payload + 10) return null
                val w = 1 + (bytes[payload + 4].toInt() and 0xFF) +
                    ((bytes[payload + 5].toInt() and 0xFF) shl 8) +
                    ((bytes[payload + 6].toInt() and 0xFF) shl 16)
                val h = 1 + (bytes[payload + 7].toInt() and 0xFF) +
                    ((bytes[payload + 8].toInt() and 0xFF) shl 8) +
                    ((bytes[payload + 9].toInt() and 0xFF) shl 16)
                w to h
            }
            "VP8L" -> {
                if (bytes.size < payload + 5) return null
                if ((bytes[payload].toInt() and 0xFF) != 0x2F) return null
                val bits = (bytes[payload + 1].toLong() and 0xFF) or
                    ((bytes[payload + 2].toLong() and 0xFF) shl 8) or
                    ((bytes[payload + 3].toLong() and 0xFF) shl 16) or
                    ((bytes[payload + 4].toLong() and 0xFF) shl 24)
                val w = 1 + (bits and 0x3FFF).toInt()
                val h = 1 + ((bits shr 14) and 0x3FFF).toInt()
                w to h
            }
            "VP8 " -> {
                // Frame tag(3) + magic 9D 01 2A(3) + scale/rộng(2) +
                // scale/cao(2), mỗi dimension 14 bit thấp.
                if (bytes.size < payload + 10) return null
                if ((bytes[payload + 3].toInt() and 0xFF) != 0x9D ||
                    (bytes[payload + 4].toInt() and 0xFF) != 0x01 ||
                    (bytes[payload + 5].toInt() and 0xFF) != 0x2A
                ) {
                    return null
                }
                val w = le16(bytes, payload + 6) and 0x3FFF
                val h = le16(bytes, payload + 8) and 0x3FFF
                if (w > 0 && h > 0) w to h else null
            }
            else -> null
        }
    }

    /** true khi file chứa nhiều frame thật (GIF >= 2 / WebP ANIM / APNG). */
    fun isAnimated(bytes: ByteArray): Boolean = when (detectFormatHead(bytes)) {
        Format.GIF -> countGifFrames(bytes) >= 2
        Format.WEBP -> isAnimatedWebP(bytes)
        Format.PNG -> isAnimatedPng(bytes)
        else -> false
    }

    /**
     * Nhận diện động/tĩnh của file. v4.2: file >16MB KHÔNG còn
     * bị coi là tĩnh (GIF import lớn từng rơi xuống PNG tĩnh
     * đơ): GIF quét block streaming tới frame thứ 2, WebP/APNG
     * đọc 1MB đầu (chunk ANIM/acTL nằm sớm).
     */
    fun isAnimatedFile(file: File): Boolean {
        return try {
            if (!file.isFile || file.length() == 0L) {
                false
            } else if (file.length() <= 16L * 1024 * 1024) {
                isAnimated(file.readBytes())
            } else {
                gifInfoFile(file)?.animated ?: run {
                    val head = ByteArray(1024 * 1024)
                    val read = file.inputStream().use { input ->
                        var total = 0
                        while (total < head.size) {
                            val n = input.read(
                                head, total, head.size - total,
                            )
                            if (n < 0) break
                            total += n
                        }
                        total
                    }
                    read > 0 && isAnimated(head.copyOf(read))
                }
            }
        } catch (e: Exception) {
            false
        }
    }

    /** Thông tin GIF cho đường gửi/hâm nóng cache (v3.9 tốc độ). */
    data class GifInfo(
        val width: Int,
        val height: Int,
        /** true khi có >= 2 frame (đếm dừng sớm ở frame thứ 2). */
        val animated: Boolean,
    )

    /**
     * Nhận diện GIF + kích thước canvas + động/tĩnh trong MỘT lần
     * đọc/quét block nhẹ (v3.9 tốc độ gửi GIF): đường gửi cũ gọi
     * riêng isAnimatedFile (đọc toàn file) + mimeOfFile (đọc toàn
     * file + giải mã LZW kiểm cấu trúc mọi frame) +
     * dimensionsOfFile cho cùng một GIF trước khi resize. Hàm này
     * chỉ đọc header + nhảy sub-block tới frame thứ 2, không giải
     * mã pixel. Trả null khi không phải GIF, file >16MB (cùng trần
     * isAnimatedFile để hành vi GIF quá khổ không đổi) hoặc lỗi
     * đọc — caller rơi về đường nhận diện cũ. KHÔNG dùng thay
     * mimeOf/detectFormat ở chỗ cần kiểm cấu trúc hoàn chỉnh
     * (clipboard): GIF cụt/hỏng LZW vẫn trả info theo header,
     * đường gửi sẽ lỗi ở resize và fallback báo rõ như cũ.
     */
    fun gifInfoFile(file: File): GifInfo? {
        return try {
            if (!file.isFile || file.length() == 0L) {
                null
            } else if (file.length() <= 16L * 1024 * 1024) {
                gifInfo(file.readBytes())
            } else {
                gifInfoLargeFile(file)
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * gifInfo cho GIF >16MB (v4.2): quét block bằng
     * RandomAccessFile, nhảy sub-block bằng seek, dừng ở frame
     * thứ 2 — không đọc cả file vào RAM, không coi là tĩnh.
     */
    private fun gifInfoLargeFile(file: File): GifInfo? {
        java.io.RandomAccessFile(file, "r").use { raf ->
            val header = ByteArray(13)
            if (raf.length() < 13) return null
            raf.readFully(header)
            if (detectFormatHead(header) != Format.GIF) return null
            val width = le16(header, 6)
            val height = le16(header, 8)
            if (width <= 0 || height <= 0) return null
            var pos = 13L
            val packed = header[10].toInt() and 0xFF
            if (packed and 0x80 != 0) {
                pos += 3L * (1 shl ((packed and 0x07) + 1))
            }
            fun skipSubBlocks(from: Long): Long {
                var p = from
                while (p < raf.length()) {
                    raf.seek(p)
                    val len = raf.read()
                    if (len < 0) return -1
                    p++
                    if (len == 0) return p
                    p += len
                    if (p > raf.length()) return -1
                }
                return -1
            }
            var frames = 0
            while (pos < raf.length()) {
                raf.seek(pos)
                when (raf.read()) {
                    0x3B -> return GifInfo(width, height, frames >= 2)
                    0x21 -> {
                        pos = skipSubBlocks(pos + 2)
                        if (pos < 0) {
                            return GifInfo(width, height, frames >= 2)
                        }
                    }
                    0x2C -> {
                        if (pos + 10 > raf.length()) {
                            return GifInfo(width, height, frames >= 2)
                        }
                        frames++
                        if (frames >= 2) {
                            return GifInfo(width, height, true)
                        }
                        raf.seek(pos + 9)
                        val imgPacked = raf.read()
                        pos += 10
                        if (imgPacked and 0x80 != 0) {
                            pos += 3L *
                                (1 shl ((imgPacked and 0x07) + 1))
                        }
                        if (pos >= raf.length()) {
                            return GifInfo(width, height, false)
                        }
                        pos++
                        pos = skipSubBlocks(pos)
                        if (pos < 0) {
                            return GifInfo(width, height, false)
                        }
                    }
                    else -> return GifInfo(width, height, frames >= 2)
                }
            }
            return GifInfo(width, height, frames >= 2)
        }
    }

    /** Như [gifInfoFile] nhưng trên bytes đã đọc sẵn. */
    fun gifInfo(bytes: ByteArray): GifInfo? {
        if (bytes.size < 13 ||
            detectFormatHead(bytes) != Format.GIF
        ) {
            return null
        }
        val width = le16(bytes, 6)
        val height = le16(bytes, 8)
        if (width <= 0 || height <= 0) return null
        return GifInfo(width, height, countGifFrames(bytes) >= 2)
    }

    /**
     * Đếm frame GIF theo cấu trúc block. Trả về số Image Descriptor
     * đọc được; file cụt/lỗi cấu trúc thì dừng và trả số đã đếm.
     */
    fun countGifFrames(bytes: ByteArray): Int {
        if (detectFormatHead(bytes) != Format.GIF || bytes.size < 13) return 0
        var pos = 13 // header 6 + Logical Screen Descriptor 7
        val packed = bytes[10].toInt() and 0xFF
        if (packed and 0x80 != 0) {
            val gctSize = 3 * (1 shl ((packed and 0x07) + 1))
            pos += gctSize
        }
        var frames = 0
        while (pos < bytes.size) {
            when (bytes[pos].toInt() and 0xFF) {
                0x3B -> return frames // trailer
                0x21 -> {
                    // Extension: nhãn 1 byte + chuỗi sub-block.
                    pos += 2
                    pos = skipSubBlocks(bytes, pos) ?: return frames
                }
                0x2C -> {
                    // Image Descriptor: 9 byte sau separator, có thể có
                    // Local Color Table, rồi LZW min code size + sub-block.
                    if (pos + 10 > bytes.size) return frames
                    frames++
                    if (frames >= 2) return frames
                    val imgPacked = bytes[pos + 9].toInt() and 0xFF
                    pos += 10
                    if (imgPacked and 0x80 != 0) {
                        pos += 3 * (1 shl ((imgPacked and 0x07) + 1))
                    }
                    if (pos >= bytes.size) return frames
                    pos += 1 // LZW minimum code size
                    pos = skipSubBlocks(bytes, pos) ?: return frames
                }
                else -> return frames
            }
        }
        return frames
    }

    /** Bỏ qua chuỗi sub-block (mỗi block: 1 byte độ dài + dữ liệu, 0 kết thúc). */
    private fun skipSubBlocks(bytes: ByteArray, start: Int): Int? {
        var pos = start
        while (pos < bytes.size) {
            val len = bytes[pos].toInt() and 0xFF
            pos += 1
            if (len == 0) return pos
            pos += len
            if (pos > bytes.size) return null
        }
        return null
    }

    /**
     * Thông tin chuyển động đầy đủ cho dedupe v4.4: động/tĩnh
     * theo nội dung file (GIF/WebP/APNG), số frame thật và
     * chữ ký delay từng frame (ms, nối bằng dấu phẩy) nếu
     * đọc được. frameCount = 0 nghĩa là động nhưng chưa biết
     * chắc số frame (file >16MB/cụt) — dedupe giữ cả hai bản
     * động thay vì gộp nhầm hai chuyển động khác nhau cùng
     * khung đầu. delaySignature rỗng = chưa biết delay.
     */
    data class AnimationInfo(
        val animated: Boolean,
        val frameCount: Int,
        val delaySignature: String,
    )

    /** Như [animationInfo] nhưng đọc từ file; file >16MB chỉ
     *  nhận diện động/tĩnh như [isAnimatedFile], không đếm
     *  frame để tránh đọc cả file lớn vào RAM. */
    fun animationInfoFile(file: File): AnimationInfo {
        return try {
            if (!file.isFile || file.length() == 0L) {
                AnimationInfo(false, 1, "")
            } else if (file.length() <= 16L * 1024 * 1024) {
                animationInfo(file.readBytes())
            } else {
                val animated = isAnimatedFile(file)
                AnimationInfo(animated, if (animated) 0 else 1, "")
            }
        } catch (e: Exception) {
            AnimationInfo(false, 1, "")
        }
    }

    /** Đếm frame + delay thật của GIF/WebP động/APNG theo
     *  cấu trúc block/chunk, không giải mã pixel. */
    fun animationInfo(bytes: ByteArray): AnimationInfo =
        when (detectFormatHead(bytes)) {
            Format.GIF -> gifAnimationInfo(bytes)
            Format.WEBP -> webpAnimationInfo(bytes)
            Format.PNG -> pngAnimationInfo(bytes)
            else -> AnimationInfo(false, 1, "")
        }

    private fun gifAnimationInfo(bytes: ByteArray): AnimationInfo {
        if (bytes.size < 13) return AnimationInfo(false, 1, "")
        var pos = 13
        val packed = bytes[10].toInt() and 0xFF
        if (packed and 0x80 != 0) {
            pos += 3 * (1 shl ((packed and 0x07) + 1))
        }
        var frames = 0
        val delaysMs = mutableListOf<Int>()
        var pendingDelayMs: Int? = null
        var sawTrailer = false
        while (pos < bytes.size) {
            when (bytes[pos].toInt() and 0xFF) {
                0x3B -> {
                    sawTrailer = true
                    break
                }
                0x21 -> {
                    // Graphic Control Extension: 21 F9 04 packed
                    // delayLo delayHi transIdx 00; delay tính
                    // bằng phần trăm giây.
                    if (pos + 6 < bytes.size &&
                        (bytes[pos + 1].toInt() and 0xFF) == 0xF9 &&
                        (bytes[pos + 2].toInt() and 0xFF) == 4
                    ) {
                        pendingDelayMs = le16(bytes, pos + 4) * 10
                    }
                    pos += 2
                    pos = skipSubBlocks(bytes, pos)
                        ?: return AnimationInfo(
                            frames >= 2,
                            if (frames >= 2) 0 else 1,
                            "",
                        )
                }
                0x2C -> {
                    if (pos + 10 > bytes.size) {
                        // Separator này là frame tiếp theo đang
                        // cụt: đã có >= 1 frame trọn thì chắc
                        // chắn động nhưng chưa biết tổng số.
                        return AnimationInfo(
                            frames >= 1,
                            if (frames >= 1) 0 else 1,
                            "",
                        )
                    }
                    frames++
                    delaysMs.add(pendingDelayMs ?: 0)
                    pendingDelayMs = null
                    val imgPacked = bytes[pos + 9].toInt() and 0xFF
                    pos += 10
                    if (imgPacked and 0x80 != 0) {
                        pos += 3 * (1 shl ((imgPacked and 0x07) + 1))
                    }
                    if (pos >= bytes.size) {
                        return AnimationInfo(
                            frames >= 2,
                            if (frames >= 2) 0 else 1,
                            "",
                        )
                    }
                    pos += 1
                    pos = skipSubBlocks(bytes, pos)
                        ?: return AnimationInfo(
                            frames >= 2,
                            if (frames >= 2) 0 else 1,
                            "",
                        )
                }
                else -> return AnimationInfo(
                    frames >= 2,
                    if (frames >= 2) 0 else 1,
                    "",
                )
            }
        }
        // Thiếu trailer 0x3B là file cụt (kể cả cắt đúng ranh
        // giới frame): không claim chắc số frame/delay đã đếm,
        // dedupe giữ cả hai bản động như GIF cụt giữa chừng.
        return when {
            frames >= 2 && sawTrailer -> AnimationInfo(
                true, frames, delaysMs.joinToString(","),
            )
            frames >= 2 -> AnimationInfo(true, 0, "")
            else -> AnimationInfo(false, 1, "")
        }
    }

    private fun webpAnimationInfo(bytes: ByteArray): AnimationInfo {
        // RIFF size khai tổng độ dài file - 8: khai dài hơn
        // phần còn lại là file cụt kể cả cắt đúng ranh giới
        // chunk (vd mất trọn ANMF cuối). Chỉ quét trong phạm
        // vi RIFF khai, rác đuôi ngoài RIFF không tính cụt.
        val riffEnd = le32(bytes, 4) + 8
        val limit = minOf(bytes.size.toLong(), riffEnd).toInt()
        var truncated = riffEnd > bytes.size.toLong()
        var pos = 12
        var frames = 0
        var sawAnim = false
        val delaysMs = mutableListOf<Int>()
        while (pos < limit) {
            if (pos + 8 > limit) {
                // Header chunk dở dang ở cuối file.
                truncated = true
                break
            }
            val fourCc = String(bytes, pos, 4, Charsets.US_ASCII)
            val chunkSize = le32(bytes, pos + 4)
            if (chunkSize > (limit - pos - 8).toLong()) {
                // Chunk khai dài hơn phần còn lại: ANMF/ANIM
                // cụt vẫn là bằng chứng động, nhưng tổng số
                // frame/delay chưa biết chắc.
                if (fourCc == "ANIM" || fourCc == "ANMF") {
                    sawAnim = true
                }
                truncated = true
                break
            }
            when (fourCc) {
                "ANIM" -> sawAnim = true
                "ANMF" -> {
                    frames++
                    // ANMF payload: x/y/w/h mỗi 3 byte, rồi
                    // duration 3 byte (ms), flags 1 byte.
                    // Payload < 16 là frame header hỏng/cụt,
                    // delay không đọc được chắc chắn.
                    if (chunkSize >= 16) {
                        delaysMs.add(
                            (bytes[pos + 8 + 12].toInt() and 0xFF) or
                                ((bytes[pos + 8 + 13].toInt()
                                    and 0xFF) shl 8) or
                                ((bytes[pos + 8 + 14].toInt()
                                    and 0xFF) shl 16),
                        )
                    } else {
                        truncated = true
                    }
                }
                "VP8X" -> {
                    if (chunkSize >= 1 &&
                        (bytes[pos + 8].toInt() and 0x02) != 0
                    ) {
                        sawAnim = true
                    }
                }
            }
            pos += 8 + chunkSize.toInt() + (chunkSize.toInt() and 1)
        }
        if (pos > limit) truncated = true
        return when {
            // File động cụt/hỏng: giữ animated=true nhưng
            // frameCount=0 + delay rỗng như GIF cụt, dedupe
            // giữ cả hai thay vì claim chắc phần đã đếm được
            // (WebP 3 frame cắt 10 byte cuối ANMF từng claim
            // 2 frame delay 80,120).
            truncated && (sawAnim || frames >= 2) ->
                AnimationInfo(true, 0, "")
            frames >= 2 && delaysMs.size == frames ->
                AnimationInfo(
                    true, frames, delaysMs.joinToString(","),
                )
            sawAnim || frames == 1 && delaysMs.isNotEmpty() &&
                isAnimatedWebP(bytes) ->
                AnimationInfo(true, 0, "")
            else -> AnimationInfo(false, 1, "")
        }
    }

    private fun pngAnimationInfo(bytes: ByteArray): AnimationInfo {
        var pos = 8
        var numFrames = 0L
        var sawActl = false
        var sawIdat = false
        var sawIend = false
        var truncated = false
        val delaysMs = mutableListOf<Int>()
        while (pos < bytes.size) {
            if (pos + 8 > bytes.size) {
                // Header chunk dở dang ở cuối file (vd IEND
                // bị cắt còn 2 byte).
                truncated = true
                break
            }
            val chunkLen = be32(bytes, pos)
            val type = String(bytes, pos + 4, 4, Charsets.US_ASCII)
            if (chunkLen > (bytes.size - pos - 12).toLong()) {
                // Chunk khai dài hơn phần còn lại: file cụt,
                // không claim chắc numFrames/delay của acTL.
                truncated = true
                break
            }
            val payload = pos + 8
            when (type) {
                "IDAT" -> sawIdat = true
                "acTL" -> {
                    // acTL sau IDAT không phải APNG hợp lệ,
                    // khớp isAnimatedPng.
                    if (!sawIdat && chunkLen >= 8) {
                        sawActl = true
                        numFrames = be32(bytes, payload)
                    } else if (!sawIdat) {
                        truncated = true
                    }
                }
                "fcTL" -> {
                    // fcTL: seq/w/h/x/y mỗi 4 byte, delay_num
                    // + delay_den mỗi 2 byte (phân số giây).
                    if (chunkLen >= 26) {
                        val num = ((bytes[payload + 20].toInt()
                            and 0xFF) shl 8) or
                            (bytes[payload + 21].toInt() and 0xFF)
                        val den = ((bytes[payload + 22].toInt()
                            and 0xFF) shl 8) or
                            (bytes[payload + 23].toInt() and 0xFF)
                        delaysMs.add(
                            num * 1000 / if (den == 0) 100 else den,
                        )
                    } else {
                        truncated = true
                    }
                }
                "IEND" -> sawIend = true
            }
            pos += 12 + chunkLen.toInt()
            if (sawIend) break
        }
        // Nhất quán GIF/WebP cụt: APNG đã biết động mà file
        // cụt/thiếu IEND/số fcTL không khớp acTL thì
        // frameCount=0 + delay rỗng, dedupe giữ cả hai; chỉ
        // claim chắc khi trọn vẹn tới IEND và đủ delay.
        return when {
            sawActl && numFrames >= 2 &&
                (truncated || !sawIend ||
                    delaysMs.size.toLong() != numFrames) ->
                AnimationInfo(true, 0, "")
            sawActl && numFrames >= 2 -> AnimationInfo(
                true, numFrames.toInt(),
                delaysMs.joinToString(","),
            )
            else -> AnimationInfo(false, 1, "")
        }
    }

    /** WebP động: chunk ANIM, hoặc VP8X cờ animation, hoặc >= 2 ANMF. */
    fun isAnimatedWebP(bytes: ByteArray): Boolean {
        if (detectFormatHead(bytes) != Format.WEBP) return false
        var pos = 12 // "RIFF" + size + "WEBP"
        var anmfCount = 0
        while (pos + 8 <= bytes.size) {
            val fourCc = String(bytes, pos, 4, Charsets.US_ASCII)
            // Chunk size là unsigned 32-bit: đọc bằng Long. Đọc signed
            // Int rồi cộng vào pos sẽ tràn âm với size gần
            // Int.MAX_VALUE (vd 0x7FFFFFF0) và String(bytes, pos, 4)
            // ném StringIndexOutOfBoundsException — crash vòng sửa 2.
            val chunkSize = ((bytes[pos + 4].toLong() and 0xFF) or
                ((bytes[pos + 5].toLong() and 0xFF) shl 8) or
                ((bytes[pos + 6].toLong() and 0xFF) shl 16) or
                ((bytes[pos + 7].toLong() and 0xFF) shl 24))
            when (fourCc) {
                "ANIM" -> return true
                "ANMF" -> {
                    anmfCount++
                    if (anmfCount >= 2) return true
                }
                "VP8X" -> {
                    // Byte cờ đầu payload: bit 0x02 = animation.
                    if (chunkSize >= 1 && pos + 8 < bytes.size &&
                        (bytes[pos + 8].toInt() and 0x02) != 0
                    ) return true
                }
            }
            // Payload khai dài hơn phần file còn lại: file cụt/hỏng,
            // không còn chunk nào đọc được nữa — dừng an toàn.
            if (chunkSize > (bytes.size - pos - 8).toLong()) break
            // Chunk đệm 1 byte khi kích thước lẻ. chunkSize đã chặn
            // <= phần còn lại nên ép Int không tràn.
            pos += 8 + chunkSize.toInt() + (chunkSize.toInt() and 1)
        }
        return anmfCount >= 2
    }

    /**
     * APNG: chunk "acTL" nằm trước IDAT đầu tiên, 4 byte đầu payload
     * là num_frames (big-endian). >= 2 frame là động. Mọi kiểm biên
     * bằng Long như WebP, file hỏng/cụt trả false, không crash.
     */
    fun isAnimatedPng(bytes: ByteArray): Boolean {
        if (detectFormatHead(bytes) != Format.PNG) return false
        var pos = 8 // chữ ký PNG
        while (pos + 8 <= bytes.size) {
            val chunkLen = ((bytes[pos].toLong() and 0xFF) shl 24) or
                ((bytes[pos + 1].toLong() and 0xFF) shl 16) or
                ((bytes[pos + 2].toLong() and 0xFF) shl 8) or
                (bytes[pos + 3].toLong() and 0xFF)
            val type = String(bytes, pos + 4, 4, Charsets.US_ASCII)
            if (type == "IDAT") return false
            if (type == "acTL") {
                if (chunkLen < 8 || pos + 16 > bytes.size) return false
                val numFrames = ((bytes[pos + 8].toLong() and 0xFF) shl 24) or
                    ((bytes[pos + 9].toLong() and 0xFF) shl 16) or
                    ((bytes[pos + 10].toLong() and 0xFF) shl 8) or
                    (bytes[pos + 11].toLong() and 0xFF)
                return numFrames >= 2
            }
            // Chunk = 4 len + 4 type + payload + 4 CRC.
            if (chunkLen > (bytes.size - pos - 12).toLong()) return false
            pos += 12 + chunkLen.toInt()
        }
        return false
    }
}
