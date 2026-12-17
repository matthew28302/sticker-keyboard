package com.meowlish.stickerkeyboard.stickers

import java.io.File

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
 */
object AnimatedImage {

    enum class Format { GIF, WEBP, PNG, JPEG, UNKNOWN }

    /** Định dạng thật theo magic bytes đầu file. */
    fun detectFormat(bytes: ByteArray): Format {
        if (bytes.size >= 6 &&
            bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == '8'.code.toByte() &&
            (bytes[4] == '7'.code.toByte() || bytes[4] == '9'.code.toByte()) &&
            bytes[5] == 'a'.code.toByte()
        ) return Format.GIF
        if (bytes.size >= 12 &&
            bytes.copyOfRange(0, 4).contentEquals("RIFF".toByteArray(Charsets.US_ASCII)) &&
            bytes.copyOfRange(8, 12).contentEquals("WEBP".toByteArray(Charsets.US_ASCII))
        ) return Format.WEBP
        if (bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'N'.code.toByte() && bytes[3] == 'G'.code.toByte()
        ) return Format.PNG
        if (bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte()
        ) return Format.JPEG
        return Format.UNKNOWN
    }

    /** MIME đúng với nội dung thật, null nếu không nhận diện được. */
    fun mimeOf(bytes: ByteArray): String? = when (detectFormat(bytes)) {
        Format.GIF -> "image/gif"
        Format.WEBP -> "image/webp"
        Format.PNG -> "image/png"
        Format.JPEG -> "image/jpeg"
        Format.UNKNOWN -> null
    }

    /** MIME theo nội dung thật của file (đọc 16 byte đầu), null nếu lạ/lỗi. */
    fun mimeOfFile(file: File): String? {
        return try {
            if (!file.isFile || file.length() == 0L) {
                null
            } else {
                val head = ByteArray(16)
                val read = file.inputStream().use { it.read(head) }
                if (read <= 0) null else mimeOf(head.copyOf(read))
            }
        } catch (e: Exception) {
            null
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
            when (detectFormat(bytes)) {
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
                else -> null
            }
        } catch (e: Exception) {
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

    private fun be32(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)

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
    fun isAnimated(bytes: ByteArray): Boolean = when (detectFormat(bytes)) {
        Format.GIF -> countGifFrames(bytes) >= 2
        Format.WEBP -> isAnimatedWebP(bytes)
        Format.PNG -> isAnimatedPng(bytes)
        else -> false
    }

    /** Đọc file (sticker nhỏ; chặn trần 16MB) rồi nhận diện động/tĩnh. */
    fun isAnimatedFile(file: File): Boolean {
        return try {
            if (!file.isFile || file.length() == 0L || file.length() > 16L * 1024 * 1024) {
                false
            } else {
                isAnimated(file.readBytes())
            }
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Đếm frame GIF theo cấu trúc block. Trả về số Image Descriptor
     * đọc được; file cụt/lỗi cấu trúc thì dừng và trả số đã đếm.
     */
    fun countGifFrames(bytes: ByteArray): Int {
        if (detectFormat(bytes) != Format.GIF || bytes.size < 13) return 0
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

    /** WebP động: chunk ANIM, hoặc VP8X cờ animation, hoặc >= 2 ANMF. */
    fun isAnimatedWebP(bytes: ByteArray): Boolean {
        if (detectFormat(bytes) != Format.WEBP) return false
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
        if (detectFormat(bytes) != Format.PNG) return false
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
