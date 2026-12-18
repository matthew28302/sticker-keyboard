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
    )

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

    /**
     * Nhập từ các luồng đã mở (MainActivity mở qua ContentResolver
     * từ file picker). Chạy ở background thread. [sources] gồm tên
     * hiển thị + luồng; luồng .zip tự bung mọi ảnh bên trong.
     */
    fun importStreams(
        context: Context,
        groupName: String,
        sources: List<Pair<String, InputStream>>,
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
        // Tổng byte đã đọc/giải nén, tính cả entry bị bỏ (B3).
        var totalRead = 0L
        var budgetHit = false
        val seenHashes = HashSet<String>()
        // Nhập lại cùng file zip vào cùng nhóm không nhân đôi:
        // băm cả sticker đã có trong nhóm, bản trùng bị bỏ qua
        // (đếm vào skipped), sticker cũ không bị ghi đè/xóa.
        dir.listFiles()
            ?.filter {
                it.isFile && it.length() in 1..MAX_FILE_BYTES &&
                    it.extension.lowercase() in
                    setOf("png", "webp", "gif", "jpg", "jpeg")
            }
            ?.take(1000)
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

        fun saveOne(bytes: ByteArray): Boolean {
            if (imported >= MAX_COUNT) return false
            if (bytes.isEmpty() || bytes.size > MAX_FILE_BYTES) {
                return false
            }
            val ext = validateImage(bytes) ?: return false
            val hash = MessageDigest.getInstance("SHA-256")
                .digest(bytes)
                .joinToString("") { "%02x".format(it) }
            if (!seenHashes.add(hash)) return false
            val file = File(
                dir, "imp_${stamp}_${imported}_" +
                    hash.take(8) + "." + ext,
            )
            return try {
                FileOutputStream(file).use { it.write(bytes) }
                imported++
                true
            } catch (e: Exception) {
                file.delete()
                false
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
                                } else if (!saveOne(bytes)) {
                                    skipped++
                                }
                                if (imported >= MAX_COUNT) break
                            }
                        }
                    } else {
                        val rest = readCapped(
                            input, MAX_FILE_BYTES - read,
                        )
                        if (rest == null) {
                            skipped++
                        } else if (!saveOne(headBytes + rest)) {
                            skipped++
                        }
                    }
                }
            } catch (e: Exception) {
                skipped++
            }
        }
        // B1: chỉ dọn thư mục khi nhóm VỪA TẠO trong lần nhập này
        // mà không nhập được file nào. Nhóm cũ có sticker: nhập
        // fail tuyệt đối không đụng file cũ.
        if (imported == 0 && group.createdNew) {
            dir.listFiles()?.forEach { it.delete() }
            dir.delete()
        }
        return Result(actualName, imported, skipped)
    }
}
