package com.meowlish.stickerkeyboard.stickers

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * Bộ sticker tải thêm theo nhu cầu (v3.0 bổ sung): danh sách bộ
 * (tên, xem trước đóng gói trong app, số lượng, dung lượng) hiện
 * trong app, user ấn tải bộ nào thì tải đúng bộ đó về dùng, xóa
 * được, hiện ngay trong panel gửi, lưu filesDir nên bền qua cập
 * nhật app.
 *
 * Nguồn tải thật: thư mục sticker-packs/ của chính repo public
 * matthew28302/sticker-keyboard trên GitHub (raw.githubusercontent,
 * HTTPS, không key). Mỗi bộ là 1 file <id>.zip.b64 (snapshot push
 * của repo chỉ nhận text nên zip đóng gói base64 như sticker
 * đóng gói; app tải về, kiểm SHA-256 khớp catalog, giải mã, giải
 * nén kiểm chứng từng sticker rồi mới cài). Catalog nhúng trong
 * app (StickerPackCatalog) là bản dự phòng; mở danh sách bộ app
 * thử tải catalog.json mới nhất từ cùng thư mục để thấy bộ mới
 * không cần cập nhật app, lỗi mạng thì dùng bản nhúng và báo rõ.
 *
 * Giới hạn thật: bộ chỉ tải được sau khi thư mục sticker-packs/
 * đã được push lên repo (trước đó máy chủ trả 404 và app báo lỗi
 * tải, không giả vờ thành công). Muốn thêm bộ ngoài catalog: dùng
 * Import sticker (PNG/WebP/GIF/JPG/zip) ở cùng màn hình.
 */
object StickerPackDownloader {

    const val BASE_URL =
        "https://raw.githubusercontent.com/matthew28302/" +
            "sticker-keyboard/main/sticker-packs/"
    const val CATALOG_FILE = "catalog.json"

    // Trần an toàn: 1 bộ tối đa 200 sticker, file tải tối đa 8 MB,
    // giải nén tối đa 12 MB, mỗi sticker tối đa 512 KB.
    const val MAX_PACK_STICKERS = 200
    const val MAX_DOWNLOAD_BYTES = 8L * 1024 * 1024
    const val MAX_UNZIPPED_BYTES = 12L * 1024 * 1024
    const val MAX_STICKER_BYTES = 512L * 1024

    // Trần file xem trước remote (.webp.b64, bản thật ~10-30 KB):
    // đọc có trần trong lúc tải, vượt là dừng ngay (audit F2).
    const val MAX_PREVIEW_BYTES = 300L * 1024

    private val ID_REGEX = Regex("[a-z0-9][a-z0-9-]{1,40}")
    private val SHA_REGEX = Regex("[0-9a-f]{64}")
    private val PREVIEW_REGEX =
        Regex("prev_[a-z0-9-]+_[0-9]+\\.webp")
    private val STICKER_NAME_REGEX =
        Regex("packdl_[a-z]+_[a-z0-9][a-z0-9-]*\\.webp")

    /** 1 bộ trong catalog (nhúng hoặc tải từ catalog.json). */
    data class PackInfo(
        val id: String,
        val name: String,
        val desc: String,
        val version: Int,
        val count: Int,
        /** Dung lượng file tải về thật (.zip.b64) tính bằng byte. */
        val downloadBytes: Long,
        /** SHA-256 của file .zip.b64 trong repo. */
        val sha256: String,
        val fileName: String,
        /** Tên file xem trước đóng gói: assets/pack-previews/<tên>. */
        val previews: List<String>,
        /** Số sticker theo biểu cảm (chip lọc trong panel). */
        val emotions: Map<String, Int>,
    )

    sealed class Outcome {
        data class Ok(val installed: Int) : Outcome()
        data class Fail(val reason: String) : Outcome()
    }

    fun packsRoot(context: Context): File =
        File(context.filesDir, StickerStore.PACKS_DIR)
            .apply { mkdirs() }

    // ---------- Catalog ----------

    /** Tải catalog.json mới nhất; null nếu mạng lỗi/404/sai định
     *  dạng (app dùng catalog nhúng). Chạy ở luồng nền. */
    fun fetchRemoteCatalog(): List<PackInfo>? {
        return try {
            val bytes = httpGet(BASE_URL + CATALOG_FILE, 512 * 1024)
                ?: return null
            parseCatalog(String(bytes, Charsets.UTF_8))
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Tải 1 ảnh xem trước remote (bộ mới từ catalog chưa đóng gói
     * trong APK): trả byte .webp.b64, null nếu tên sai mẫu/404/
     * lỗi mạng/vượt trần. Đọc qua [httpGet] có trần
     * [MAX_PREVIEW_BYTES] NGAY TRONG LÚC ĐỌC (kiểm Content-Length
     * trước + dừng khi tổng byte đọc vượt trần) — không đọc toàn
     * bộ vào RAM rồi mới kiểm như bản cũ (audit F2, máy chủ trả
     * file khổng lồ là OOM trước khi trần được kiểm). Chạy ở
     * luồng nền.
     */
    fun fetchRemotePreview(preview: String): ByteArray? {
        if (!PREVIEW_REGEX.matches(preview)) return null
        return httpGet(
            BASE_URL + "previews/$preview.b64", MAX_PREVIEW_BYTES,
        )
    }

    /** Parse + kiểm chứng catalog.json. Bộ nào sai định dạng bị
     *  loại, không để catalog độc dẫn tới tải file lạ: id/fileName
     *  phải khớp mẫu cứng, sha256 đủ 64 hex, số lượng/dung lượng
     *  trong trần. */
    fun parseCatalog(json: String): List<PackInfo>? {
        return try {
            val root = JSONObject(json)
            val arr = root.getJSONArray("packs")
            val result = mutableListOf<PackInfo>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id = o.getString("id")
                val fileName = o.getString("file")
                val sha = o.getString("sha256").lowercase()
                val count = o.getInt("count")
                val bytes = o.getLong("bytes")
                if (!ID_REGEX.matches(id)) continue
                if (fileName != "$id.zip.b64") continue
                if (!SHA_REGEX.matches(sha)) continue
                if (count !in 1..MAX_PACK_STICKERS) continue
                if (bytes !in 1..MAX_DOWNLOAD_BYTES) continue
                val previews = mutableListOf<String>()
                val prevArr = o.optJSONArray("previews")
                if (prevArr != null) {
                    for (j in 0 until prevArr.length()) {
                        val p = prevArr.getString(j)
                        if (PREVIEW_REGEX.matches(p)) {
                            previews.add(p)
                        }
                    }
                }
                val emotions = linkedMapOf<String, Int>()
                val emoObj = o.optJSONObject("emotions")
                if (emoObj != null) {
                    val keys = emoObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        if (k in StickerStore.GROUP_LABELS) {
                            emotions[k] = emoObj.getInt(k)
                        }
                    }
                }
                result.add(
                    PackInfo(
                        id = id,
                        name = o.getString("name").take(60),
                        desc = o.optString("desc").take(160),
                        version = o.optInt("version", 1),
                        count = count,
                        downloadBytes = bytes,
                        sha256 = sha,
                        fileName = fileName,
                        previews = previews,
                        emotions = emotions,
                    ),
                )
            }
            result.ifEmpty { null }
        } catch (e: Exception) {
            null
        }
    }

    // ---------- Tải + cài ----------

    /**
     * Tải 1 bộ về và cài vào filesDir/stickers/packs/<id>/.
     * onProgress(0..100) gọi trong lúc tải. Mọi lỗi (404, mạng,
     * sai SHA, zip hỏng, sticker không decode được) đều trả Fail
     * với lý do đọc được và không để lại bộ dở dang: cài qua thư
     * mục tạm rồi đổi tên nguyên tử, bộ cũ (nếu tải lại) chỉ bị
     * thay khi bộ mới đã kiểm chứng xong. Chạy ở luồng nền.
     */
    fun download(
        context: Context,
        pack: PackInfo,
        onProgress: (Int) -> Unit = {},
    ): Outcome {
        if (!ID_REGEX.matches(pack.id) ||
            pack.fileName != "${pack.id}.zip.b64"
        ) {
            return Outcome.Fail("Bộ sticker không hợp lệ")
        }
        val cap = minOf(
            MAX_DOWNLOAD_BYTES,
            pack.downloadBytes + 64 * 1024,
        )
        val downloaded = try {
            httpGet(BASE_URL + pack.fileName, cap, onProgress)
        } catch (e: Exception) {
            null
        } ?: return Outcome.Fail(
            "Không tải được bộ “${pack.name}”. Kiểm tra mạng rồi " +
                "thử lại (bộ chỉ có trên máy chủ sau khi đã phát hành).",
        )
        if (sha256Hex(downloaded) != pack.sha256.lowercase()) {
            return Outcome.Fail(
                "File tải về không khớp kiểm chứng SHA-256, đã hủy " +
                    "để tránh cài bộ hỏng.",
            )
        }
        val zipBytes = try {
            Base64.decode(downloaded, Base64.DEFAULT)
        } catch (e: Exception) {
            return Outcome.Fail("File bộ sticker hỏng (base64).")
        }
        return installFromZipBytes(packsRoot(context), pack, zipBytes)
    }

    /**
     * Cài bộ từ bytes zip đã kiểm SHA: giải nén vào thư mục tạm,
     * kiểm chứng từng entry (tên cứng packdl_<biểu cảm>_*.webp,
     * không đường dẫn lạ, trần số lượng/dung lượng, decode được
     * qua StickerImporter.validateImage), pack.json khớp id, đủ
     * đúng số sticker catalog tuyên bố; xong mới thay thư mục bộ.
     * Tách riêng khỏi mạng để harness kiểm chứng không cần máy chủ.
     */
    fun installFromZipBytes(
        packsRoot: File,
        pack: PackInfo,
        zipBytes: ByteArray,
    ): Outcome {
        packsRoot.mkdirs()
        val tmp = File(
            packsRoot,
            ".tmp-${pack.id}-${System.currentTimeMillis()}",
        )
        return try {
            tmp.mkdirs()
            var installed = 0
            var totalBytes = 0L
            var packJsonOk = false
            val seen = mutableSetOf<String>()
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val name = entry.name
                    if (entry.isDirectory || '/' in name ||
                        '\\' in name || name.startsWith(".")
                    ) {
                        return fail(tmp, "Bộ sticker chứa đường dẫn lạ.")
                    }
                    if (!seen.add(name)) {
                        return fail(tmp, "Bộ sticker chứa file trùng.")
                    }
                    val data = readCapped(zip, MAX_STICKER_BYTES + 1)
                        ?: return fail(
                            tmp, "Sticker trong bộ quá lớn.",
                        )
                    totalBytes += data.size
                    if (totalBytes > MAX_UNZIPPED_BYTES) {
                        return fail(tmp, "Bộ sticker giải nén quá lớn.")
                    }
                    when {
                        name == "pack.json" -> {
                            val text = String(data, Charsets.UTF_8)
                            packJsonOk =
                                extractJsonString(text, "id") == pack.id
                        }
                        STICKER_NAME_REGEX.matches(name) -> {
                            if (installed >= MAX_PACK_STICKERS) {
                                return fail(tmp, "Bộ quá nhiều sticker.")
                            }
                            if (StickerImporter.validateImage(data) !=
                                "webp"
                            ) {
                                return fail(
                                    tmp,
                                    "Sticker trong bộ không đọc được.",
                                )
                            }
                            File(tmp, name).writeBytes(data)
                            installed++
                        }
                        else -> return fail(
                            tmp, "Bộ sticker chứa file lạ: $name",
                        )
                    }
                    entry = zip.nextEntry
                }
            }
            if (!packJsonOk) {
                return fail(tmp, "Bộ sticker thiếu/không khớp pack.json.")
            }
            if (installed != pack.count) {
                return fail(
                    tmp,
                    "Bộ sticker thiếu file ($installed/${pack.count}).",
                )
            }
            // Ghi meta đơn giản cho StickerStore/panel đọc không
            // cần parse JSON: dòng 1 tên, dòng 2 version.
            File(tmp, StickerStore.PACK_META_FILE).writeText(
                "${pack.name}\n${pack.version}\n",
            )
            val target = File(packsRoot, pack.id)
            val trash = File(
                packsRoot,
                ".old-${pack.id}-${System.currentTimeMillis()}",
            )
            if (target.exists() && !target.renameTo(trash)) {
                return fail(tmp, "Không thay được bộ cũ.")
            }
            if (!tmp.renameTo(target)) {
                // Khôi phục bộ cũ nếu đổi tên bộ mới thất bại.
                if (trash.exists()) trash.renameTo(target)
                return fail(tmp, "Không cài được bộ sticker.")
            }
            trash.deleteRecursively()
            Outcome.Ok(installed)
        } catch (e: Exception) {
            tmp.deleteRecursively()
            Outcome.Fail("Không cài được bộ sticker: ${e.message}")
        }
    }

    private fun fail(tmp: File, reason: String): Outcome {
        tmp.deleteRecursively()
        return Outcome.Fail(reason)
    }

    /** Xóa 1 bộ đã tải (chỉ thư mục con trực tiếp của packs/). */
    fun deletePack(context: Context, packId: String): Boolean {
        if (!ID_REGEX.matches(packId)) return false
        return try {
            val root = packsRoot(context).canonicalFile
            val dir = File(root, packId).canonicalFile
            if (dir.parentFile != root) return false
            dir.deleteRecursively()
        } catch (e: Exception) {
            false
        }
    }

    // ---------- Tiện ích ----------

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private fun extractJsonString(json: String, key: String): String? {
        val m = Regex(
            "\"" + Regex.escape(key) + "\"\\s*:\\s*\"([^\"]*)\"",
        ).find(json)
        return m?.groupValues?.get(1)
    }

    private fun readCapped(
        input: ZipInputStream,
        cap: Long,
    ): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > cap) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /** GET HTTPS có trần dung lượng + tiến độ; null nếu lỗi/404/
     *  vượt trần. Chỉ nhận https (BASE_URL cố định https). */
    private fun httpGet(
        url: String,
        capBytes: Long,
        onProgress: (Int) -> Unit = {},
    ): ByteArray? {
        if (!url.startsWith("https://")) return null
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty(
                "User-Agent", "MeowlishKeyboard/3.0",
            )
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                return null
            }
            val length = conn.contentLengthLong
            if (length > capBytes) return null
            val bytes = conn.inputStream.use { input ->
                readCappedStream(input, capBytes, length, onProgress)
            } ?: return null
            onProgress(100)
            bytes
        } catch (e: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Đọc stream có trần [capBytes] ngay trong lúc đọc: tổng byte
     * đọc vượt trần là dừng và trả null ngay, không đọc/nuốt toàn
     * bộ stream vào RAM (chống OOM khi máy chủ trả file khổng lồ,
     * kể cả khi Content-Length khai sai/thiếu). Tách riêng để
     * harness đo được số byte thật đã đọc khi vượt trần.
     */
    fun readCappedStream(
        input: InputStream,
        capBytes: Long,
        length: Long = -1,
        onProgress: (Int) -> Unit = {},
    ): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16384)
        var total = 0L
        var lastPercent = -1
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > capBytes) return null
            out.write(buf, 0, n)
            if (length > 0) {
                val percent = (total * 100 / length).toInt()
                    .coerceIn(0, 100)
                if (percent != lastPercent) {
                    lastPercent = percent
                    onProgress(percent)
                }
            }
        }
        return out.toByteArray()
    }
}
