package com.meowlish.stickerkeyboard.stickers

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32

/**
 * Tách frame WebP động / APNG thành ảnh tĩnh độc lập từng frame
 * (v4.2, sửa hàng loạt sticker gửi đơ).
 *
 * Nguyên nhân: WebP động/APNG gửi nguyên vào Telegram/
 * Messenger/Zalo chỉ hiện một khung tĩnh to, alpha bệt nền
 * trắng/đen, dù file nguồn động thật. Đường gửi nay decode
 * từng frame (BitmapFactory ở Service), composite đúng
 * offset/disposal/blend, rồi encode GIF <=240 trong suốt lặp
 * vô hạn bằng AnimatedGifResizer.encodeFrames. WhatsApp là
 * ngoại lệ duy nhất giữ WebP động (phát dạng sticker thật).
 *
 * File này thuần Kotlin (không Android) để harness JVM kiểm
 * parser trên WebP/APNG thật: mỗi frame trả về bytes ảnh tĩnh
 * độc lập (WebP 1 frame / PNG 1 frame) mà BitmapFactory đọc
 * được, kèm vị trí/kích thước/delay/disposal/blend để Service
 * composite lên canvas.
 */
object AnimatedToGif {

    data class Frame(
        /** Bytes ảnh tĩnh độc lập của frame (WebP/PNG). */
        val imageBytes: ByteArray,
        val x: Int,
        val y: Int,
        val width: Int,
        val height: Int,
        val delayMs: Int,
        /** APNG: 0 giữ, 1 xóa về trong suốt, 2 khôi phục trước.
         *  WebP: 0 giữ, 1 xóa về màu nền (coi như trong suốt). */
        val disposeOp: Int,
        /** 0 ghi đè (source), 1 trộn alpha (over). */
        val blendOp: Int,
    )

    data class Animation(
        val width: Int,
        val height: Int,
        val frames: List<Frame>,
    )

    private const val MAX_FRAMES = 400
    private const val MAX_CANVAS_PIXELS = 4_194_304

    /** Tách frame theo MIME thật; null khi không phải WebP/APNG động đọc được. */
    fun extract(bytes: ByteArray, mimeType: String): Animation? =
        try {
            when (mimeType) {
                "image/webp" -> extractWebP(bytes)
                "image/png" -> extractApng(bytes)
                else -> null
            }
        } catch (e: Exception) {
            null
        }

    // ---------------- WebP động ----------------

    private fun extractWebP(bytes: ByteArray): Animation? {
        if (bytes.size < 21 ||
            ascii(bytes, 0, 4) != "RIFF" ||
            ascii(bytes, 8, 4) != "WEBP"
        ) {
            return null
        }
        var canvasW = 0
        var canvasH = 0
        val frames = ArrayList<Frame>()
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val fourCc = ascii(bytes, pos, 4)
            val chunkSize = le32(bytes, pos + 4)
            if (chunkSize < 0 || pos + 8L + chunkSize > bytes.size) {
                return null
            }
            val payload = pos + 8
            val size = chunkSize.toInt()
            when (fourCc) {
                "VP8X" -> {
                    if (size < 10) return null
                    canvasW = 1 + le24(bytes, payload + 4)
                    canvasH = 1 + le24(bytes, payload + 7)
                }
                "ANMF" -> {
                    if (size < 16) return null
                    if (frames.size >= MAX_FRAMES) return null
                    // Header ANMF: x/2, y/2, (w-1), (h-1) mỗi
                    // 24-bit LE; duration 24-bit; cờ 1 byte
                    // (bit0 disposal, bit1 blend).
                    val x = le24(bytes, payload) * 2
                    val y = le24(bytes, payload + 3) * 2
                    val w = le24(bytes, payload + 6) + 1
                    val h = le24(bytes, payload + 9) + 1
                    val duration = le24(bytes, payload + 12)
                    val flags = bytes[payload + 15].toInt() and 0xFF
                    val frameData = bytes.copyOfRange(
                        payload + 16, payload + size,
                    )
                    val standalone = standaloneWebP(frameData, w, h)
                        ?: return null
                    frames.add(
                        Frame(
                            imageBytes = standalone,
                            x = x,
                            y = y,
                            width = w,
                            height = h,
                            delayMs = duration,
                            disposeOp = flags and 0x01,
                            // WebP blend flag: 0 = alpha-blend,
                            // 1 = ghi đè không trộn.
                            blendOp = if (flags and 0x02 != 0) 0 else 1,
                        ),
                    )
                }
            }
            pos += 8 + size + (size and 1)
        }
        if (canvasW <= 0 || canvasH <= 0 ||
            canvasW.toLong() * canvasH > MAX_CANVAS_PIXELS ||
            frames.size < 2
        ) {
            return null
        }
        return Animation(canvasW, canvasH, frames)
    }

    /**
     * Dựng WebP tĩnh 1 frame từ dữ liệu frame ANMF (các sub-chunk
     * ALPH/VP8/VP8L): VP8L đứng một mình; VP8 (+ALPH) cần VP8X
     * khai alpha + kích thước canvas frame.
     */
    private fun standaloneWebP(
        frameData: ByteArray,
        width: Int,
        height: Int,
    ): ByteArray? {
        var alph: ByteArray? = null
        var imageChunk: ByteArray? = null
        var imageFourCc = ""
        var pos = 0
        while (pos + 8 <= frameData.size) {
            val fourCc = ascii(frameData, pos, 4)
            val chunkSize = le32(frameData, pos + 4)
            if (chunkSize < 0 ||
                pos + 8L + chunkSize > frameData.size
            ) {
                return null
            }
            val size = chunkSize.toInt()
            val chunk = frameData.copyOfRange(pos, pos + 8 + size)
            when (fourCc) {
                "ALPH" -> alph = chunk
                "VP8 ", "VP8L" -> {
                    imageChunk = chunk
                    imageFourCc = fourCc
                }
                else -> return null
            }
            pos += 8 + size + (size and 1)
        }
        val image = imageChunk ?: return null
        val body = ByteArrayOutputStream()
        body.write("WEBP".toByteArray(Charsets.US_ASCII))
        if (imageFourCc == "VP8L" && alph == null) {
            writeChunk(body, image)
        } else {
            // VP8X: cờ alpha (0x10) khi có ALPH, canvas = frame.
            val vp8x = ByteArrayOutputStream()
            vp8x.write(if (alph != null) 0x10 else 0x00)
            vp8x.write(byteArrayOf(0, 0, 0))
            writeLe24(vp8x, width - 1)
            writeLe24(vp8x, height - 1)
            writeChunk(
                body,
                chunkBytes("VP8X", vp8x.toByteArray()),
            )
            if (alph != null) writeChunk(body, alph)
            writeChunk(body, image)
        }
        val riffBody = body.toByteArray()
        val out = ByteArrayOutputStream()
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        writeLe32(out, riffBody.size)
        out.write(riffBody)
        return out.toByteArray()
    }

    private fun chunkBytes(fourCc: String, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(fourCc.toByteArray(Charsets.US_ASCII))
        writeLe32(out, payload.size)
        out.write(payload)
        return out.toByteArray()
    }

    /** Ghi chunk kèm byte đệm khi payload lẻ. */
    private fun writeChunk(out: ByteArrayOutputStream, chunk: ByteArray) {
        out.write(chunk)
        val payloadSize = chunk.size - 8
        if (payloadSize and 1 != 0) out.write(0)
    }

    // ---------------- APNG ----------------

    private class ApngFrameHeader(
        val width: Int,
        val height: Int,
        val x: Int,
        val y: Int,
        val delayMs: Int,
        val disposeOp: Int,
        val blendOp: Int,
    )

    private fun extractApng(bytes: ByteArray): Animation? {
        val signature = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        )
        if (bytes.size < 8 ||
            !bytes.copyOfRange(0, 8).contentEquals(signature)
        ) {
            return null
        }
        var canvasW = 0
        var canvasH = 0
        var ihdr: ByteArray? = null
        val ancillary = ArrayList<ByteArray>() // PLTE/tRNS/gAMA...
        var sawAcTl = false
        var firstFrameInIdat = false
        var pendingHeader: ApngFrameHeader? = null
        var pendingData = ByteArrayOutputStream()
        var pendingHasData = false
        val frames = ArrayList<Frame>()

        fun flushFrame(): Boolean {
            val header = pendingHeader ?: return true
            if (!pendingHasData) return false
            if (frames.size >= MAX_FRAMES) return false
            val png = standalonePng(
                ihdr ?: return false, ancillary,
                header.width, header.height,
                pendingData.toByteArray(),
            )
            frames.add(
                Frame(
                    imageBytes = png,
                    x = header.x,
                    y = header.y,
                    width = header.width,
                    height = header.height,
                    delayMs = header.delayMs,
                    disposeOp = header.disposeOp,
                    blendOp = header.blendOp,
                ),
            )
            pendingHeader = null
            pendingData = ByteArrayOutputStream()
            pendingHasData = false
            return true
        }

        var pos = 8
        var sawIdat = false
        while (pos + 8 <= bytes.size) {
            val len = be32(bytes, pos)
            if (len < 0 || pos + 12L + len > bytes.size) return null
            val type = ascii(bytes, pos + 4, 4)
            val dataStart = pos + 8
            val dataEnd = dataStart + len.toInt()
            val chunk = bytes.copyOfRange(pos, dataEnd + 4)
            when (type) {
                "IHDR" -> {
                    if (len != 13L) return null
                    canvasW = be32(bytes, dataStart).toInt()
                    canvasH = be32(bytes, dataStart + 4).toInt()
                    ihdr = bytes.copyOfRange(dataStart, dataEnd)
                }
                "acTL" -> sawAcTl = true
                "fcTL" -> {
                    if (len != 26L) return null
                    if (!flushFrame()) return null
                    // fcTL: seq, w, h, x, y, delayNum,
                    // delayDen, dispose, blend.
                    val w = be32(bytes, dataStart + 4).toInt()
                    val h = be32(bytes, dataStart + 8).toInt()
                    val x = be32(bytes, dataStart + 12).toInt()
                    val y = be32(bytes, dataStart + 16).toInt()
                    val delayNum = be16(bytes, dataStart + 20)
                    val delayDen = be16(bytes, dataStart + 22)
                    val den = if (delayDen == 0) 100 else delayDen
                    val delayMs = delayNum * 1000 / den
                    pendingHeader = ApngFrameHeader(
                        width = w,
                        height = h,
                        x = x,
                        y = y,
                        delayMs = delayMs,
                        disposeOp = bytes[dataStart + 24].toInt() and 0xFF,
                        blendOp = bytes[dataStart + 25].toInt() and 0xFF,
                    )
                    if (!sawIdat) firstFrameInIdat = true
                }
                "IDAT" -> {
                    sawIdat = true
                    if (pendingHeader != null && firstFrameInIdat) {
                        pendingData.write(chunk)
                        pendingHasData = true
                    }
                }
                "fdAT" -> {
                    if (len < 4 || pendingHeader == null) return null
                    // fdAT: seq 4 byte + dữ liệu IDAT; dựng lại
                    // chunk IDAT với CRC mới.
                    val payload = bytes.copyOfRange(
                        dataStart + 4, dataEnd,
                    )
                    pendingData.write(pngChunk("IDAT", payload))
                    pendingHasData = true
                }
                "IEND" -> {
                    if (!flushFrame()) return null
                    break
                }
                "PLTE", "tRNS", "gAMA", "cHRM", "sRGB", "iCCP" -> {
                    ancillary.add(chunk)
                }
            }
            pos = dataEnd + 4
        }
        if (!sawAcTl || canvasW <= 0 || canvasH <= 0 ||
            canvasW.toLong() * canvasH > MAX_CANVAS_PIXELS ||
            frames.size < 2
        ) {
            return null
        }
        return Animation(canvasW, canvasH, frames)
    }

    /** PNG tĩnh 1 frame: IHDR đổi kích thước frame + ancillary + IDAT. */
    private fun standalonePng(
        ihdrPayload: ByteArray,
        ancillary: List<ByteArray>,
        width: Int,
        height: Int,
        idatChunks: ByteArray,
    ): ByteArray {
        val ihdr = ihdrPayload.copyOf()
        writeBe32(ihdr, 0, width)
        writeBe32(ihdr, 4, height)
        val out = ByteArrayOutputStream()
        out.write(
            byteArrayOf(
                0x89.toByte(), 0x50, 0x4E, 0x47,
                0x0D, 0x0A, 0x1A, 0x0A,
            ),
        )
        out.write(pngChunk("IHDR", ihdr))
        for (chunk in ancillary) out.write(chunk)
        out.write(idatChunks)
        out.write(pngChunk("IEND", ByteArray(0)))
        return out.toByteArray()
    }

    private fun pngChunk(type: String, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        writeBe32(out, payload.size)
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        out.write(typeBytes)
        out.write(payload)
        val crc = CRC32()
        crc.update(typeBytes)
        crc.update(payload)
        writeBe32(out, crc.value.toInt())
        return out.toByteArray()
    }

    // ---------------- Đọc số ----------------

    private fun ascii(bytes: ByteArray, offset: Int, len: Int): String =
        if (offset + len <= bytes.size) {
            String(bytes, offset, len, Charsets.US_ASCII)
        } else {
            ""
        }

    private fun le24(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16)

    private fun le32(bytes: ByteArray, offset: Int): Long =
        (bytes[offset].toLong() and 0xFF) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFF) shl 24)

    private fun be16(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 8) or
            (bytes[offset + 1].toInt() and 0xFF)

    private fun be32(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)

    private fun writeLe24(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value shr 8) and 0xFF)
        out.write((value shr 16) and 0xFF)
    }

    private fun writeLe32(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value shr 8) and 0xFF)
        out.write((value shr 16) and 0xFF)
        out.write((value shr 24) and 0xFF)
    }

    private fun writeBe32(out: ByteArrayOutputStream, value: Int) {
        out.write((value shr 24) and 0xFF)
        out.write((value shr 16) and 0xFF)
        out.write((value shr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    private fun writeBe32(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value shr 24).toByte()
        bytes[offset + 1] = (value shr 16).toByte()
        bytes[offset + 2] = (value shr 8).toByte()
        bytes[offset + 3] = value.toByte()
    }
}
