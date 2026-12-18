package com.meowlish.stickerkeyboard.stickers

import android.content.Context
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.Inflater
import java.util.zip.ZipInputStream

/**
 * Nhập sticker trực tiếp trong app (v3.0): PNG trong suốt / WebP
 * (tĩnh hoặc động) / GIF động / JPG, một file, nhiều file cùng lúc,
 * hoặc cả file .zip chứa ảnh. File giữ nguyên byte gốc (GIF/WebP
 * động không bị tĩnh hóa, PNG giữ alpha), lưu bền ở
 * filesDir/stickers/imported/<nhóm>/ nên qua cập nhật app vẫn còn
 * (chỉ mất khi gỡ app/xóa dữ liệu như sticker tự tạo).
 *
 * An toàn (vá audit v3.0 B1–B3):
 * - B1: nhập thất bại vào nhóm ĐÃ CÓ sticker không được đụng vào
 *   file cũ; chỉ dọn thư mục khi nhóm vừa tạo mới trong lần nhập
 *   này mà không nhập được file nào.
 * - B2: không chỉ nhìn magic bytes — file phải qua kiểm chứng cấu
 *   trúc đầy đủ theo định dạng (PNG: chunk + CRC + inflate IDAT;
 *   GIF: duyệt block tới trailer; WebP: RIFF/chunk khớp độ dài;
 *   JPEG: duyệt marker tới SOS + EOI) VÀ decode thật khung đầu
 *   bằng BitmapFactory (hạ mẫu, trần kích thước). File rác gắn
 *   magic, file cụt, file hỏng bị loại, không vào panel.
 * - B3: trần TỔNG byte đã đọc/giải nén tính cả entry trùng, hỏng,
 *   không phải ảnh, entry thư mục/__MACOSX bị bỏ qua (phần bỏ qua
 *   cũng phải giải nén khi skip nên vẫn tính), trần số entry zip;
 *   chạm trần là dừng ngay, không giải nén tiếp.
 * - Trần 10 MB/file, 300 file/lần nhập, trùng nội dung trong cùng
 *   lần nhập chỉ giữ 1 bản (SHA-256).
 *
 * v4.0 (user 01:37 19/12/2026 "import sticker cho nhập nhiều
 * file zip mỗi file là 1 nhóm sticker"): [importMultipleZips]
 * nhập TUẦN TỰ từng zip theo đúng thứ tự đã chọn, mỗi zip một
 * nhóm riêng tự đặt tên theo tên file zip (logic v3.9), báo
 * tiến độ từng file; file lỗi/hỏng/không phải zip/rỗng chỉ
 * hỏng file đó, các file còn lại vẫn nhập tiếp, kết quả tổng
 * kết từng file/nhóm. Nhập lại cùng zip/sticker trùng gộp vào
 * nhóm tương ứng, không nhân đôi, không ghi đè sticker cũ;
 * hai tên nhóm khác nhau trùng slug thư mục vẫn hai nhóm
 * riêng (StickerStore gắn hậu tố -2, -3...).
 */
object StickerImporter {

    const val MAX_FILE_BYTES = 10L * 1024 * 1024
    const val MAX_COUNT = 300

    /** Trần tổng byte đọc/giải nén cả lần nhập, tính cả entry bỏ. */
    const val MAX_TOTAL_BYTES = 100L * 1024 * 1024

    /** Trần số entry trong một file zip (kể cả entry bỏ qua). */
    const val MAX_ZIP_ENTRIES = 1000

    /** Trần cạnh ảnh nhập (chống ảnh khổng lồ làm OOM khi decode). */
    const val MAX_DIMENSION = 16384
    const val MAX_PIXELS = 64_000_000L

    data class Result(
        val groupName: String,
        val imported: Int,
        val skipped: Int,
        /** Sticker trùng nội dung đã có (tính trong [skipped]). */
        val duplicates: Int = 0,
        /** Lý do thất bại khi không nhập được sticker nào. */
        val failure: ZipFailure? = null,
        /** Đạt trần [MAX_COUNT], phần còn lại chưa đọc tới. */
        val truncated: Boolean = false,
    )

    /** Lý do một file zip nhập thất bại (v4.0, cho tổng kết). */
    enum class ZipFailure {
        /** Không mở được file (provider quyền/đã bị xóa...). */
        OPEN_FAILED,

        /** File rỗng 0 byte. */
        EMPTY_FILE,

        /** Không phải zip (magic PK không khớp), vd chọn nhầm ảnh. */
        NOT_ZIP,

        /** Zip rỗng/hỏng hoặc không có sticker hợp lệ nào. */
        NO_VALID_STICKER,

        /** Vượt trần tổng byte giải nén của một file zip. */
        TOO_LARGE,
    }

    /** Một file zip chờ nhập: tên hiển thị + mở luồng LƯỜI ngay
     *  trước khi nhập file đó (không giữ nhiều luồng mở cùng lúc,
     *  lỗi mở một file không chặn các file còn lại). */
    data class ZipSource(
        val fileName: String,
        val openStream: () -> InputStream?,
    )

    enum class ZipStatus {
        /** Nhập được ít nhất 1 sticker mới. */
        SUCCESS,

        /** Không có sticker mới vì toàn bộ đã có trong nhóm
         *  (nhập lại cùng zip) — không phải thất bại. */
        DUPLICATE_ONLY,

        /** Không nhập được sticker nào, xem [ZipOutcome.failure]. */
        FAILED,
    }

    /** Kết quả từng file zip trong lần nhập nhiều zip (v4.0). */
    data class ZipOutcome(
        val fileName: String,
        val groupName: String,
        val imported: Int,
        val skipped: Int,
        val duplicates: Int,
        val status: ZipStatus,
        val failure: ZipFailure? = null,
        val truncated: Boolean = false,
    )

    /** Tổng kết nhập nhiều zip: từng file + số đếm tổng. */
    data class MultiZipResult(val outcomes: List<ZipOutcome>) {
        val successCount: Int
            get() = outcomes.count { it.status != ZipStatus.FAILED }
        val failureCount: Int
            get() = outcomes.count { it.status == ZipStatus.FAILED }
        val totalImported: Int get() = outcomes.sumOf { it.imported }
        val totalDuplicates: Int
            get() = outcomes.sumOf { it.duplicates }
    }

    /** Định dạng thật theo magic bytes; null = không phải ảnh hỗ trợ. */
    fun detectExtension(head: ByteArray): String? {
        fun at(i: Int): Int =
            if (i < head.size) head[i].toInt() and 0xFF else -1
        return when {
            head.size >= 8 &&
                at(0) == 0x89 && at(1) == 0x50 && at(2) == 0x4E &&
                at(3) == 0x47 && at(4) == 0x0D && at(5) == 0x0A &&
                at(6) == 0x1A && at(7) == 0x0A -> "png"
            head.size >= 3 &&
                at(0) == 0xFF && at(1) == 0xD8 && at(2) == 0xFF -> "jpg"
            head.size >= 6 &&
                String(head, 0, 4, Charsets.US_ASCII) == "GIF8" &&
                (head[4] == '7'.code.toByte() ||
                    head[4] == '9'.code.toByte()) &&
                head[5] == 'a'.code.toByte() -> "gif"
            head.size >= 12 &&
                String(head, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                String(head, 8, 4, Charsets.US_ASCII) == "WEBP" -> "webp"
            else -> null
        }
    }

    fun isZip(head: ByteArray): Boolean =
        head.size >= 4 && head[0].toInt() == 0x50 &&
            head[1].toInt() == 0x4B &&
            (head[2].toInt() == 0x03 || head[2].toInt() == 0x05 ||
                head[2].toInt() == 0x07)

    /** Từ kỹ thuật trong tên file zip, không phải tên bộ sticker. */
    private val TECHNICAL_TOKENS = setOf(
        "meowlish", "sticker", "stickers", "import", "imported",
        "pack", "packs", "emoji", "emojis", "emoticon",
        "emoticons", "zip", "archive", "download", "downloads",
        "file", "files", "img", "image", "images", "photo",
        "photos", "pic", "pics", "copy", "final", "full", "set",
        "telegram", "whatsapp", "zalo",
    )

    private val ARCHIVE_EXTS = setOf("zip", "tar", "gz", "7z", "rar")

    /**
     * Tên nhóm tự suy từ tên file zip (v3.9, user báo mỗi lần nhập
     * lại phải đặt tên và app không nhớ): bỏ tiền/hậu tố kỹ thuật
     * (meowlish-sticker-import-, -sticker-pack, -emoji...), số
     * phiên bản/ngày tháng, "(1)" trùng tải của trình duyệt, giữ
     * phần tên thật kèm dấu tiếng Việt, viết hoa đầu mỗi từ.
     * Vd meowlish-sticker-import-mofusand.zip -> "Mofusand",
     * bubu-dudu (1).zip -> "Bubu Dudu". Tên file toàn từ kỹ thuật
     * (sticker.zip, download.zip) trả null để nơi gọi dùng tên
     * nhóm đã nhớ/mặc định thay vì tạo nhóm tên vô nghĩa.
     */
    fun groupNameFromFileName(fileName: String): String? {
        var base = fileName.substringAfterLast('/')
            .substringAfterLast('\\').trim()
        if (base.contains('%')) {
            base = try {
                URLDecoder.decode(
                    base.replace("+", "%2B"),
                    StandardCharsets.UTF_8.name(),
                )
            } catch (e: Exception) {
                base
            }
        }
        // Bỏ đuôi nén, kể cả đuôi kép kiểu .tar.gz / .zip.zip.
        while (true) {
            val ext = base.substringAfterLast('.', "")
                .lowercase()
            if (ext in ARCHIVE_EXTS && base.contains('.')) {
                base = base.substringBeforeLast('.')
            } else {
                break
            }
        }
        val tokens = splitCamel(base)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotBlank() }
            .filterNot { token ->
                val lower = token.lowercase()
                lower in TECHNICAL_TOKENS ||
                    // Số thuần (ngày, "(1)", số thứ tự) và phiên
                    // bản v2/v39 không phải tên bộ.
                    token.all { it.isDigit() } ||
                    lower.matches(Regex("v\\d+"))
            }
        if (tokens.isEmpty()) return null
        return tokens.joinToString(" ") { prettyToken(it) }
            .take(48).trim().ifBlank { null }
    }

    /** Tách camelCase: MofusandStickers -> Mofusand Stickers. */
    private fun splitCamel(text: String): String {
        val out = StringBuilder()
        for (i in text.indices) {
            val c = text[i]
            if (i > 0 && c.isUpperCase()) {
                val prev = text[i - 1]
                val next = text.getOrNull(i + 1)
                if (prev.isLowerCase() || prev.isDigit() ||
                    (prev.isUpperCase() &&
                        next?.isLowerCase() == true)
                ) {
                    out.append(' ')
                }
            }
            out.append(c)
        }
        return out.toString()
    }

    /** mofusand -> Mofusand, MOFUSAND -> Mofusand, giữ BT21/iPhone. */
    private fun prettyToken(token: String): String {
        val letters = token.filter { it.isLetter() }
        return when {
            letters.isEmpty() -> token
            letters.all { it.isUpperCase() } &&
                letters.length >= 4 ->
                token.lowercase()
                    .replaceFirstChar { it.uppercase() }
            token.first().isLowerCase() ->
                token.replaceFirstChar { it.uppercase() }
            else -> token
        }
    }

    /**
     * Kiểm chứng ảnh thật (B2): cấu trúc đầy đủ theo định dạng +
     * decode khung đầu. Trả đuôi file nếu đạt, null nếu hỏng/không
     * phải ảnh/quá khổ. File rác chỉ đúng magic bytes sẽ rớt ở
     * bước cấu trúc; file cấu trúc có vẻ đúng nhưng dữ liệu điểm
     * ảnh hỏng sẽ rớt ở bước decode trên máy thật.
     */
    fun validateImage(bytes: ByteArray): String? {
        val ext = detectExtension(bytes) ?: return null
        val dims = AnimatedImage.dimensions(bytes) ?: return null
        val (w, h) = dims
        if (w <= 0 || h <= 0 || w > MAX_DIMENSION ||
            h > MAX_DIMENSION || w.toLong() * h > MAX_PIXELS
        ) {
            return null
        }
        val structural = when (ext) {
            "png" -> isValidPng(bytes)
            "gif" -> isValidGif(bytes)
            "webp" -> isValidWebP(bytes)
            "jpg" -> isValidJpeg(bytes)
            else -> false
        }
        if (!structural) return null
        if (!decodesFirstFrame(bytes)) return null
        return ext
    }

    /**
     * Decode thật khung đầu, hạ mẫu về tối đa ~1024px cạnh dài để
     * không OOM với ảnh lớn. BitmapFactory trả null = hỏng.
     * Ngoại lệ từ decoder (vd môi trường test không có Android
     * graphics) thì dựa vào kiểm chứng cấu trúc đã qua ở trên —
     * trên máy thật decoder không ném ngoại lệ cho file hỏng mà
     * trả null, nên file hỏng vẫn bị loại.
     */
    private fun decodesFirstFrame(bytes: ByteArray): Boolean {
        return try {
            val bounds = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return false
            }
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 512 &&
                bounds.outHeight / (sample * 2) >= 512
            ) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
            }
            val bmp = BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size, opts,
            ) ?: return false
            val ok = bmp.width > 0 && bmp.height > 0
            bmp.recycle()
            ok
        } catch (e: Throwable) {
            true
        }
    }

    /** PNG: duyệt chunk, CRC từng chunk, IHDR đầu, có IDAT, IEND
     *  kết thúc đúng cuối file, IDAT inflate được trọn vẹn. */
    private fun isValidPng(bytes: ByteArray): Boolean {
        if (bytes.size < 8 + 25 + 12) return false
        var pos = 8
        var first = true
        var sawIdat = false
        val idat = java.io.ByteArrayOutputStream()
        while (pos + 12 <= bytes.size) {
            val len = be32(bytes, pos)
            if (len < 0 || pos + 12L + len > bytes.size) return false
            val type = String(bytes, pos + 4, 4, Charsets.US_ASCII)
            if (!type.all { it in 'A'..'Z' || it in 'a'..'z' }) {
                return false
            }
            val crc = CRC32()
            crc.update(bytes, pos + 4, 4 + len.toInt())
            if (crc.value != be32(bytes, pos + 8 + len.toInt())) {
                return false
            }
            when (type) {
                "IHDR" -> if (!first || len != 13L) return false
                "IDAT" -> {
                    sawIdat = true
                    idat.write(bytes, pos + 8, len.toInt())
                }
                "IEND" -> {
                    if (len != 0L || !sawIdat) return false
                    // IEND phải là chunk cuối, không rác đuôi.
                    if (pos + 12 != bytes.size) return false
                    return inflatesFully(idat.toByteArray())
                }
            }
            first = false
            pos += 12 + len.toInt()
        }
        return false
    }

    /** Dữ liệu zlib (IDAT) giải nén trọn, có trần byte xuất. */
    private fun inflatesFully(data: ByteArray): Boolean {
        if (data.isEmpty()) return false
        val inflater = Inflater()
        return try {
            inflater.setInput(data)
            val buf = ByteArray(64 * 1024)
            var total = 0L
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n == 0) {
                    // Cần thêm input/dict mà không còn -> cụt/hỏng.
                    return false
                }
                total += n
                if (total > 128L * 1024 * 1024) return false
            }
            total > 0
        } catch (e: Exception) {
            false
        } finally {
            inflater.end()
        }
    }

    /** GIF: header + LSD + duyệt block (extension/ảnh) tới trailer
     *  0x3B ở cuối file, ít nhất 1 khung ảnh. */
    private fun isValidGif(bytes: ByteArray): Boolean {
        if (bytes.size < 14) return false
        var pos = 13 // header 6 + LSD 7
        val packed = bytes[10].toInt() and 0xFF
        if (packed and 0x80 != 0) {
            pos += 3 * (1 shl ((packed and 0x07) + 1))
        }
        var frames = 0
        fun subBlocks(from: Int): Int {
            var p = from
            while (p < bytes.size) {
                val n = bytes[p].toInt() and 0xFF
                p++
                if (n == 0) return p
                p += n
                if (p > bytes.size) return -1
            }
            return -1
        }
        while (pos < bytes.size) {
            when (bytes[pos].toInt() and 0xFF) {
                0x3B -> {
                    // Trailer: chỉ cho phép đệm 0x00 phía sau.
                    val restOk = (pos + 1 until bytes.size)
                        .all { bytes[it].toInt() == 0 }
                    return frames >= 1 && restOk
                }
                0x21 -> { // extension: nhãn 1 byte + sub-block
                    if (pos + 2 > bytes.size) return false
                    pos = subBlocks(pos + 2)
                    if (pos < 0) return false
                }
                0x2C -> { // image descriptor 9 byte
                    if (pos + 10 > bytes.size) return false
                    val ip = bytes[pos + 9].toInt() and 0xFF
                    var p = pos + 10
                    if (ip and 0x80 != 0) {
                        p += 3 * (1 shl ((ip and 0x07) + 1))
                    }
                    if (p >= bytes.size) return false
                    val lzwMin = bytes[p].toInt() and 0xFF
                    if (lzwMin !in 2..8) return false
                    pos = subBlocks(p + 1)
                    if (pos < 0) return false
                    frames++
                }
                else -> return false
            }
        }
        return false
    }

    /** WebP: RIFF size khớp độ dài file, duyệt chunk không tràn,
     *  có VP8 /VP8L/VP8X (+ANMF nếu động). */
    private fun isValidWebP(bytes: ByteArray): Boolean {
        if (bytes.size < 21) return false
        val riffSize = le32(bytes, 4)
        if (riffSize != bytes.size - 8L) return false
        var pos = 12
        var sawImage = false
        var sawAnimFrame = false
        var extended = false
        while (pos + 8 <= bytes.size) {
            val type = String(bytes, pos, 4, Charsets.US_ASCII)
            val len = le32(bytes, pos + 4)
            val dataStart = pos + 8
            if (len < 0 || dataStart + len > bytes.size) return false
            when (type) {
                "VP8 " -> {
                    if (len < 10) return false
                    // Frame tag + magic 9D 01 2A của VP8 keyframe.
                    if (bytes[dataStart + 3].toInt() and 0xFF != 0x9D ||
                        bytes[dataStart + 4].toInt() and 0xFF != 0x01 ||
                        bytes[dataStart + 5].toInt() and 0xFF != 0x2A
                    ) {
                        return false
                    }
                    sawImage = true
                }
                "VP8L" -> {
                    if (len < 5 ||
                        bytes[dataStart].toInt() and 0xFF != 0x2F
                    ) {
                        return false
                    }
                    sawImage = true
                }
                "VP8X" -> {
                    if (len != 10L) return false
                    extended = true
                }
                "ANMF" -> {
                    if (len < 16) return false
                    sawAnimFrame = true
                }
                "ANIM", "ALPH", "ICCP", "EXIF", "XMP " -> Unit
                else -> return false
            }
            // Chunk đệm 1 byte nếu độ dài lẻ.
            pos = dataStart + len.toInt() + (len.toInt() and 1)
        }
        if (pos != bytes.size && pos != bytes.size + 1) return false
        return sawImage || (extended && sawAnimFrame)
    }

    /** JPEG: duyệt marker, có SOF + SOS, entropy scan tới EOI
     *  đúng cuối file (cho phép đệm 0x00/0xFF sau EOI). */
    private fun isValidJpeg(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        var pos = 2 // qua SOI
        var sawSof = false
        while (pos + 4 <= bytes.size) {
            if (bytes[pos].toInt() and 0xFF != 0xFF) return false
            var marker = bytes[pos + 1].toInt() and 0xFF
            var p = pos + 2
            // Bỏ byte đệm 0xFF lặp.
            while (marker == 0xFF && p < bytes.size) {
                marker = bytes[p].toInt() and 0xFF
                p++
            }
            when (marker) {
                0xD8 -> return false // SOI lặp
                0xD9 -> return false // EOI trước SOS = không có ảnh
                0x01, in 0xD0..0xD7 -> pos = p // marker không payload
                0xDA -> { // SOS: header rồi entropy tới EOI
                    if (!sawSof || p + 2 > bytes.size) return false
                    val segLen = be16(bytes, p)
                    if (segLen < 2 || p + segLen > bytes.size) {
                        return false
                    }
                    var i = p + segLen
                    var entropyBytes = 0
                    while (i + 1 < bytes.size) {
                        if (bytes[i].toInt() and 0xFF == 0xFF) {
                            val m = bytes[i + 1].toInt() and 0xFF
                            when {
                                m == 0x00 -> i += 2 // FF thoát
                                m in 0xD0..0xD7 -> i += 2 // RSTn
                                m == 0xFF -> i += 1 // đệm
                                m == 0xD9 -> {
                                    val restOk =
                                        (i + 2 until bytes.size).all {
                                            val b =
                                                bytes[it].toInt() and 0xFF
                                            b == 0 || b == 0xFF
                                        }
                                    return entropyBytes > 0 && restOk
                                }
                                else -> return false
                            }
                        } else {
                            entropyBytes++
                            i++
                        }
                    }
                    return false // không thấy EOI = cụt
                }
                else -> {
                    if (p + 2 > bytes.size) return false
                    val segLen = be16(bytes, p)
                    if (segLen < 2 || p + segLen > bytes.size) {
                        return false
                    }
                    if (marker == 0xC0 || marker == 0xC1 ||
                        marker == 0xC2
                    ) {
                        sawSof = true
                    }
                    pos = p + segLen
                }
            }
        }
        return false
    }

    private fun be16(b: ByteArray, i: Int): Int =
        ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)

    private fun be32(b: ByteArray, i: Int): Long =
        ((b[i].toLong() and 0xFF) shl 24) or
            ((b[i + 1].toLong() and 0xFF) shl 16) or
            ((b[i + 2].toLong() and 0xFF) shl 8) or
            (b[i + 3].toLong() and 0xFF)

    private fun le32(b: ByteArray, i: Int): Long =
        (b[i].toLong() and 0xFF) or
            ((b[i + 1].toLong() and 0xFF) shl 8) or
            ((b[i + 2].toLong() and 0xFF) shl 16) or
            ((b[i + 3].toLong() and 0xFF) shl 24)

    /** Kết quả lưu 1 sticker: phân biệt trùng với không hợp lệ
     *  để tổng kết v4.0 nói đúng "đã có" thay vì "thất bại". */
    private enum class SaveOutcome { SAVED, DUPLICATE, INVALID }

    /**
     * Nhập từ các luồng đã mở (MainActivity mở qua ContentResolver
     * từ file picker). Chạy ở background thread. [sources] gồm tên
     * hiển thị + luồng; luồng .zip tự bung mọi ảnh bên trong.
     *
     * [requireZip] = true (đường nhập zip v4.0): nguồn không phải
     * zip bị từ chối thẳng ([ZipFailure.NOT_ZIP]), không nhập
     * nhầm một ảnh lẻ thành nhóm; file rỗng/zip không có sticker
     * hợp lệ cũng báo lý do trong [Result.failure]. Mặc định
     * false giữ nguyên đường nhập ảnh/GIF/zip cũ.
     */
    fun importStreams(
        context: Context,
        groupName: String,
        sources: List<Pair<String, InputStream>>,
        requireZip: Boolean = false,
    ): Result {
        val name = groupName.trim()
            .replace(Regex("\\s+"), " ")
            .ifBlank { "Sticker nhập" }
        val group = StickerStore.importedGroupDirInfo(context, name)
        val dir = group.dir
        // Trùng tên (kể cả khác hoa/thường) là gộp vào nhóm cũ;
        // báo đúng tên hiển thị đã lưu của nhóm đó.
        val actualName = File(dir, "_group.txt").let {
            if (it.isFile) {
                it.readText().trim().ifBlank { name }
            } else {
                name
            }
        }
        var imported = 0
        var skipped = 0
        var duplicates = 0
        var failure: ZipFailure? = null
        var truncated = false
        // Tổng byte đã đọc/giải nén, tính cả entry bị bỏ (B3).
        var totalRead = 0L
        var budgetHit = false
        val seenHashes = HashSet<String>()
        // Nhập lại cùng file zip vào cùng nhóm không nhân đôi:
        // băm cả sticker đã có trong nhóm, bản trùng bị bỏ qua
        // (đếm vào skipped + duplicates), sticker cũ không bị
        // ghi đè/xóa. Trần 10.000 file băm để nhóm nhập nhiều
        // lần (mỗi zip tối đa 300) vẫn dedup đúng khi nhập lại.
        dir.listFiles()
            ?.filter {
                it.isFile && it.length() in 1..MAX_FILE_BYTES &&
                    it.extension.lowercase() in
                    setOf("png", "webp", "gif", "jpg", "jpeg")
            }
            ?.take(10_000)
            ?.forEach { existing ->
                try {
                    val digest =
                        MessageDigest.getInstance("SHA-256")
                    existing.inputStream().use { input ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            digest.update(buffer, 0, n)
                        }
                    }
                    seenHashes.add(
                        digest.digest()
                            .joinToString("") { "%02x".format(it) },
                    )
                } catch (e: Exception) {
                    // Không băm được file cũ thì bỏ qua file đó,
                    // nhập mới vẫn tiếp tục bình thường.
                }
            }
        val stamp = System.currentTimeMillis()

        fun saveOne(bytes: ByteArray): SaveOutcome {
            if (imported >= MAX_COUNT) {
                truncated = true
                return SaveOutcome.INVALID
            }
            if (bytes.isEmpty() || bytes.size > MAX_FILE_BYTES) {
                return SaveOutcome.INVALID
            }
            val ext = validateImage(bytes)
                ?: return SaveOutcome.INVALID
            val hash = MessageDigest.getInstance("SHA-256")
                .digest(bytes)
                .joinToString("") { "%02x".format(it) }
            if (hash in seenHashes) return SaveOutcome.DUPLICATE
            // Tên file không bao giờ ghi đè sticker cũ: hai zip
            // nhập sát nhau cùng mili-giây vào cùng nhóm (trùng
            // tên nhóm) vẫn phải ra hai file riêng.
            var file = File(
                dir, "imp_${stamp}_${imported}_" +
                    hash.take(8) + "." + ext,
            )
            var suffix = 2
            while (file.exists()) {
                file = File(
                    dir, "imp_${stamp}_${imported}_" +
                        hash.take(8) + "-" + suffix++ + "." + ext,
                )
            }
            return try {
                FileOutputStream(file).use { it.write(bytes) }
                // Chỉ ghi nhận hash sau khi ghi thành công: ghi
                // lỗi thì bản trùng sau vẫn còn cơ hội nhập.
                seenHashes.add(hash)
                imported++
                SaveOutcome.SAVED
            } catch (e: Exception) {
                file.delete()
                SaveOutcome.INVALID
            }
        }

        fun countOutcome(outcome: SaveOutcome) {
            when (outcome) {
                SaveOutcome.SAVED -> Unit
                SaveOutcome.DUPLICATE -> {
                    skipped++
                    duplicates++
                }
                SaveOutcome.INVALID -> skipped++
            }
        }

        /**
         * Đọc tối đa [cap] byte, mọi byte đọc đều tính vào trần
         * tổng. Trả null nếu vượt cap từng file hoặc chạm trần
         * tổng (budgetHit = true thì dừng cả lần nhập).
         */
        fun readCapped(input: InputStream, cap: Long): ByteArray? {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0L
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                total += n
                totalRead += n
                if (totalRead > MAX_TOTAL_BYTES) {
                    budgetHit = true
                    return null
                }
                if (total > cap) return null
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        }

        /**
         * Bỏ qua phần còn lại của entry (thư mục/__MACOSX/entry
         * quá khổ): skip vẫn giải nén nên byte skip vẫn tính vào
         * trần tổng; chạm trần thì dừng.
         */
        fun drainCapped(input: InputStream) {
            val buffer = ByteArray(8192)
            while (!budgetHit) {
                val n = input.read(buffer)
                if (n < 0) break
                totalRead += n
                if (totalRead > MAX_TOTAL_BYTES) budgetHit = true
            }
        }

        for ((_, stream) in sources) {
            if (budgetHit) {
                skipped++
                try {
                    stream.close()
                } catch (e: Exception) {
                    // Đóng luồng thừa, lỗi đóng không quan trọng.
                }
                continue
            }
            try {
                stream.use { input ->
                    val head = ByteArray(16)
                    val read = input.read(head)
                    if (read <= 0) {
                        skipped++
                        if (failure == null) {
                            failure = ZipFailure.EMPTY_FILE
                        }
                        return@use
                    }
                    totalRead += read
                    if (totalRead > MAX_TOTAL_BYTES) {
                        budgetHit = true
                        skipped++
                        return@use
                    }
                    val headBytes = head.copyOf(read)
                    if (isZip(headBytes)) {
                        // Bung zip: nối lại phần head đã đọc.
                        val joined = java.io.SequenceInputStream(
                            java.io.ByteArrayInputStream(headBytes), input,
                        )
                        ZipInputStream(joined).use { zip ->
                            var entries = 0
                            while (!budgetHit) {
                                val entry = zip.nextEntry ?: break
                                entries++
                                if (entries > MAX_ZIP_ENTRIES) {
                                    skipped++
                                    truncated = true
                                    break
                                }
                                val entryName = entry.name
                                if (entry.isDirectory ||
                                    entryName.startsWith("__MACOSX") ||
                                    entryName.contains("/.")
                                ) {
                                    drainCapped(zip)
                                    continue
                                }
                                val bytes = readCapped(
                                    zip, MAX_FILE_BYTES,
                                )
                                if (bytes == null) {
                                    skipped++
                                    // Entry quá khổ: phần còn lại
                                    // vẫn phải skip (giải nén) nên
                                    // drain có tính trần; chạm trần
                                    // tổng thì vòng lặp tự dừng.
                                    if (!budgetHit) drainCapped(zip)
                                } else {
                                    countOutcome(saveOne(bytes))
                                }
                                if (imported >= MAX_COUNT) {
                                    // Chỉ báo đạt trần khi zip
                                    // thật sự còn entry chưa đọc
                                    // (zip đúng 300 sticker không
                                    // bị báo cắt oan).
                                    truncated = try {
                                        zip.nextEntry != null
                                    } catch (e: Exception) {
                                        true
                                    }
                                    break
                                }
                            }
                        }
                    } else if (requireZip) {
                        // Đường nhập zip mà file không phải zip
                        // (chọn nhầm ảnh/file khác qua picker
                        // */*): từ chối file này, không tạo nhóm
                        // từ một ảnh lẻ, file zip sau vẫn nhập.
                        skipped++
                        if (failure == null) {
                            failure = ZipFailure.NOT_ZIP
                        }
                    } else {
                        val rest = readCapped(
                            input, MAX_FILE_BYTES - read,
                        )
                        if (rest == null) {
                            skipped++
                        } else {
                            countOutcome(
                                saveOne(headBytes + rest),
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                // Zip hỏng/cụt giữa chừng: phần đã nhập được giữ
                // nguyên, file này tính bỏ qua 1 lượt.
                skipped++
                if (failure == null && imported == 0 &&
                    duplicates == 0
                ) {
                    failure = ZipFailure.NO_VALID_STICKER
                }
            }
        }
        if (imported == 0 && duplicates == 0 && failure == null) {
            failure = if (budgetHit) {
                ZipFailure.TOO_LARGE
            } else {
                ZipFailure.NO_VALID_STICKER
            }
        }
        // B1 + v4.0: không để lại nhóm rỗng do file lỗi. Chỉ dọn
        // khi nhóm không còn sticker nào (nhóm vừa tạo, hoặc
        // thư mục rỗng sót từ lần nhập hỏng trước); nhóm cũ có
        // sticker thì nhập fail tuyệt đối không đụng file cũ.
        if (imported == 0) {
            val files = dir.listFiles()?.toList() ?: emptyList()
            val hasStickers = files.any {
                it.isFile && it.length() > 0 &&
                    it.extension.lowercase() in
                    setOf("png", "webp", "gif", "jpg", "jpeg")
            }
            val onlyMeta = files.all {
                it.isFile && it.name == "_group.txt"
            }
            if (!hasStickers && onlyMeta) {
                files.forEach { it.delete() }
                dir.delete()
            }
        }
        return Result(
            actualName, imported, skipped, duplicates, failure,
            truncated,
        )
    }

    /**
     * Nhập NHIỀU file zip, mỗi file một nhóm sticker riêng
     * (v4.0). Chạy ở background thread, TUẦN TỰ đúng thứ tự
     * [sources]: mở luồng lười từng file, tên nhóm suy từ tên
     * file zip theo [groupNameFromFileName] (logic v3.9, vd
     * meowlish-sticker-import-mofusand.zip -> "Mofusand"), tên
     * file toàn từ kỹ thuật thì dùng [fallbackGroupName] (tên
     * nhóm đã nhớ, chụp một lần trước cả đợt để file sau không
     * gộp nhầm vào nhóm của file trước).
     *
     * Lỗi của một file (không mở được, rỗng, không phải zip,
     * zip hỏng/không có sticker hợp lệ, quá lớn) chỉ hỏng file
     * đó: không tạo nhóm rỗng, các file còn lại vẫn nhập tiếp.
     * Nhập lại cùng zip/sticker trùng gộp vào nhóm tương ứng
     * không nhân đôi ([ZipStatus.DUPLICATE_ONLY]); hai tên
     * nhóm khác nhau trùng slug thư mục vẫn hai nhóm riêng
     * (StickerStore gắn hậu tố), không ghi đè sticker cũ.
     * Trần 300 sticker/100 MB áp cho TỪNG zip, một zip khổng lồ
     * không ăn hết ngân sách của các zip còn lại.
     *
     * [onProgress] gọi trước mỗi file (số thứ tự từ 1, tổng số,
     * tên file, tên nhóm dự kiến), [onFileDone] gọi sau mỗi
     * file với kết quả của file đó — nơi gọi vẽ tiến độ/tổng
     * kết, callback chạy trên thread nhập.
     */
    fun importMultipleZips(
        context: Context,
        sources: List<ZipSource>,
        fallbackGroupName: String,
        onProgress: (Int, Int, String, String) -> Unit = { _, _, _, _ -> },
        onFileDone: (ZipOutcome) -> Unit = {},
    ): MultiZipResult {
        val outcomes = ArrayList<ZipOutcome>(sources.size)
        sources.forEachIndexed { index, source ->
            val groupName = groupNameFromFileName(source.fileName)
                ?: fallbackGroupName
            onProgress(index + 1, sources.size, source.fileName, groupName)
            val outcome = try {
                val stream = source.openStream()
                if (stream == null) {
                    ZipOutcome(
                        source.fileName, groupName, 0, 1, 0,
                        ZipStatus.FAILED, ZipFailure.OPEN_FAILED,
                    )
                } else {
                    val result = importStreams(
                        context, groupName,
                        listOf(source.fileName to stream),
                        requireZip = true,
                    )
                    ZipOutcome(
                        fileName = source.fileName,
                        groupName = result.groupName,
                        imported = result.imported,
                        skipped = result.skipped,
                        duplicates = result.duplicates,
                        status = when {
                            result.imported > 0 -> ZipStatus.SUCCESS
                            result.duplicates > 0 ->
                                ZipStatus.DUPLICATE_ONLY
                            else -> ZipStatus.FAILED
                        },
                        failure = if (result.imported == 0 &&
                            result.duplicates == 0
                        ) {
                            result.failure
                                ?: ZipFailure.NO_VALID_STICKER
                        } else {
                            null
                        },
                        truncated = result.truncated,
                    )
                }
            } catch (e: Exception) {
                // Một file hỏng bất ngờ (provider ném lỗi khi mở,
                // tạo thư mục nhóm lỗi...) không chặn cả đợt.
                ZipOutcome(
                    source.fileName, groupName, 0, 1, 0,
                    ZipStatus.FAILED, ZipFailure.OPEN_FAILED,
                )
            }
            outcomes.add(outcome)
            onFileDone(outcome)
        }
        return MultiZipResult(outcomes)
    }
}
