package com.meowlish.stickerkeyboard.stickers

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Tìm sticker/GIF trên KLIPY API v2 (Tenor-compatible).
 *
 * Tenor API công khai đã bị Google đóng ngày 30/06/2026 (không cấp
 * key mới, không gia hạn) — tab tìm kiếm cũ gọi Tenor sẽ trả về lỗi
 * hoặc rỗng. KLIPY do team Tenor cũ làm, tương thích Tenor v2, Discord
 * đang dùng. Đã xác minh bằng docs chính thức + test endpoint ngày
 * 13/12/2026 (xem báo cáo xác minh KLIPY).
 *
 * Khác biệt quan trọng với Tenor v2:
 * - KLIPY KHÔNG có format "webp" thường. Sticker trong suốt là
 *   "webp_transparent" / "tinywebp_transparent", chỉ có khi tìm với
 *   searchfilter=sticker. Client cũ ưu tiên "webp" sẽ rớt xuống GIF
 *   (mất trong suốt, thành ảnh nền).
 * - "media_filter=basic" là preset riêng của Tenor, KLIPY không nhắc
 *   tới — phải liệt kê format rõ ràng.
 * - Key sai trả về HTTP 404 kèm JSON lỗi (không phải 401/403) — mọi
 *   non-200 đều coi là lỗi.
 *
 * Sticker động (v2.4, lỗi user báo "search ra động, gửi thành tĩnh"):
 * một kết quả KLIPY có thể có cả "webp_transparent" lẫn "gif", và
 * không format nào tự khai là động trong JSON. Bản cũ luôn chọn
 * webp_transparent trước rồi đường gửi còn transcode PNG-first (Zalo)
 * / vuông hóa WebP (Messenger) nên animation mất ở cả hai tầng.
 * Nay [KlipyResult] giữ URL cả hai format; [prepareForSend] tải theo
 * thứ tự ưu tiên của app đích (MediaMime.klipyFormatOrder), kiểm tra
 * động/tĩnh bằng chính nội dung file (AnimatedImage đọc frame GIF /
 * chunk ANIM của WebP), format động thật đầu tiên được gửi nguyên gốc.
 * v2.5 chọn format gửi theo StickerSendPlanner (WebP động trong suốt
 * dáng nhỏ trước GIF to nền đen ở Zalo). Thumbnail lưới ưu tiên tinygif khi có GIF để user thấy chuyển động
 * đúng như thứ sẽ gửi (Glide chạy GIF động), thay vì tinywebp tĩnh.
 *
 * Key miễn phí: Partner Panel https://partner.klipy.com → API Keys →
 * Add Platform → Create Key. Test key 100 calls/giờ, Production key
 * không giới hạn (xin qua form trong Panel). Key lưu ở
 * SharedPreferences (nhập trong MainActivity). Không có key thì search
 * trả về danh sách rỗng (app vẫn dùng sticker có sẵn).
 */
object KlipyClient {

    data class KlipyResult(
        val id: String,
        /** URL WebP trong suốt (webp_transparent), null nếu KLIPY không trả. */
        val webpUrl: String?,
        /** URL GIF (gif), null nếu KLIPY không trả. */
        val gifUrl: String?,
        /** URL thumbnail nhỏ để hiện lưới (tinygif nếu có, để thấy động). */
        val thumbUrl: String,
        /** URL WebP trong suốt bản tiny (tinywebp_transparent): phương
         *  án dáng sticker nhỏ <=512 khi bản thường động nhưng quá to. */
        val tinyWebpUrl: String? = null,
        /** URL GIF bản tiny (tinygif): phương án nhỏ khi chỉ có GIF động. */
        val tinyGifUrl: String? = null,
    ) {
        /** URL gửi mặc định khi chưa biết app đích (tương thích cũ). */
        val sendUrl: String get() = gifUrl ?: webpUrl ?: thumbUrl

        /** MIME của [sendUrl] (tương thích cũ; đường gửi thật dùng [prepareForSend]). */
        val mimeType: String get() = if (gifUrl != null) "image/gif" else "image/webp"

        fun urlForMime(mime: String): String? = when (mime) {
            "image/webp" -> webpUrl
            "image/gif" -> gifUrl
            else -> null
        }

        /** URL theo format key KLIPY (webp/tinywebp/gif/tinygif). */
        fun urlForFormatKey(key: String): String? = when (key) {
            "webp" -> webpUrl
            "tinywebp" -> tinyWebpUrl
            "gif" -> gifUrl
            "tinygif" -> tinyGifUrl
            else -> null
        }

        fun mimeForFormatKey(key: String): String =
            if (key.contains("gif")) "image/gif" else "image/webp"
    }

    /** File đã sẵn sàng gửi kèm MIME đúng nội dung và cờ động thật. */
    data class PreparedSticker(
        val file: File,
        val mimeType: String,
        val animated: Boolean,
        /** Kích thước canvas thật (0 = không đọc được header). */
        val width: Int = 0,
        val height: Int = 0,
        /** true khi có bản động nhưng app đích không nhận MIME động
         *  nào nên phải gửi tĩnh — Service báo user, không im lặng. */
        val staticFallback: Boolean = false,
        /** Dung lượng file thật đã chọn. */
        val sizeBytes: Long = 0,
        /** true khi bản động chọn được vượt trần 512/không rõ cỡ:
         *  Service re-encode/hạ tĩnh, không gửi nguyên. */
        val needsResize: Boolean = false,
    )

    private const val ENDPOINT = "https://api.klipy.com/v2/search"

    /** Trần dung lượng 1 file sticker tải về (khớp trần đọc của AnimatedImage). */
    private const val MAX_DOWNLOAD_BYTES = 16L * 1024 * 1024

    /**
     * Id từ API dùng làm tên file cache phải sanitize (vòng sửa 2):
     * chỉ giữ [A-Za-z0-9_-], ký tự lạ (gồm "/" và ".") thành "_",
     * chặn path traversal nếu API trả id lạ; cắt 64 ký tự.
     */
    private fun sanitizeId(id: String): String =
        id.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64).ifBlank { "klipy" }

    /** Kết quả tìm kiếm kèm mã lỗi (để app báo rõ, không im lặng):
     * null = ok, "no_key" = chưa nhập key, "invalid_key" = key sai/hết
     * hạn (KLIPY trả HTTP 404 kèm JSON lỗi), "network" = lỗi mạng,
     * "empty" = key đúng nhưng không có kết quả. */
    data class SearchOutcome(
        val results: List<KlipyResult>,
        val error: String?,
    )

    /** Chạy ở background thread. Trả về danh sách rỗng khi lỗi/không có key. */
    fun search(apiKey: String, query: String, limit: Int = 24): List<KlipyResult> =
        searchWithStatus(apiKey, query, limit).results

    fun searchWithStatus(apiKey: String, query: String, limit: Int = 24): SearchOutcome {
        if (apiKey.isBlank()) return SearchOutcome(emptyList(), "no_key")
        if (query.isBlank()) return SearchOutcome(emptyList(), "empty")
        return try {
            val q = URLEncoder.encode(query, "UTF-8")
            val url = URL(
                "$ENDPOINT?q=$q&key=$apiKey&searchfilter=sticker" +
                    "&media_filter=webp_transparent,tinywebp_transparent,gif,tinygif" +
                    "&country=VN&locale=vi_VN&contentfilter=medium&limit=$limit"
            )
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                requestMethod = "GET"
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                // Key sai KLIPY trả 404 (không phải 401/403) kèm JSON
                // {"errors":{"message":["The provided API key is invalid."]}}.
                // Đọc errorStream để phân biệt key sai với lỗi mạng.
                val errBody = try {
                    conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                } catch (e: Exception) {
                    ""
                }
                val invalid = "API key is invalid" in errBody
                return SearchOutcome(emptyList(), if (invalid) "invalid_key" else "network")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val results = parseResults(JSONObject(body))
            SearchOutcome(results, if (results.isEmpty()) "empty" else null)
        } catch (e: Exception) {
            SearchOutcome(emptyList(), "network")
        }
    }

    private fun parseResults(json: JSONObject): List<KlipyResult> {
        val out = mutableListOf<KlipyResult>()
        val results = json.optJSONArray("results") ?: return out
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            val formats = item.optJSONObject("media_formats") ?: continue
            // Giữ CẢ hai format gửi: webp_transparent (trong suốt, có
            // thể tĩnh hoặc động) và gif (có thể động). Động/tĩnh chỉ
            // biết chắc sau khi tải file và đọc header/frame, nên không
            // chốt format ở bước parse như bản cũ.
            val webpUrl = formats.optJSONObject("webp_transparent")
                ?.optString("url")?.takeIf { it.isNotBlank() }
            val gifUrl = formats.optJSONObject("gif")
                ?.optString("url")?.takeIf { it.isNotBlank() }
            if (webpUrl == null && gifUrl == null) continue
            // Thumbnail: tinygif chỉ được xét khi thật sự có gifUrl để
            // gửi — không có gifUrl mà lưới hiện GIF động thì hứa hơn
            // thứ gửi đi (vòng sửa 2 + 3); khi đó tinywebp, thiếu nữa
            // thì webpUrl tĩnh ở fallback cuối, không rơi tinygif.
            val tinygifRawUrl = formats
                .optJSONObject("tinygif")
                ?.optString("url")?.takeIf { it.isNotBlank() }
            val tinygifUrl = if (gifUrl == null) null else tinygifRawUrl
            val tinywebpUrl = formats.optJSONObject("tinywebp_transparent")
                ?.optString("url")?.takeIf { it.isNotBlank() }
            val thumb = if (gifUrl != null) {
                tinygifUrl ?: tinywebpUrl
            } else {
                tinywebpUrl ?: tinygifUrl
            } ?: gifUrl ?: webpUrl ?: continue
            out += KlipyResult(
                id = item.optString("id", "klipy_$i"),
                webpUrl = webpUrl,
                gifUrl = gifUrl,
                thumbUrl = thumb,
                tinyWebpUrl = tinywebpUrl,
                tinyGifUrl = tinygifRawUrl,
            )
        }
        return out
    }

    /**
     * Tải + chọn file gửi cho app đích (chạy ở background thread,
     * v2.5): tải format theo MediaMime.klipyFormatKeysOrder (WebP
     * trong suốt trước, gồm bản tiny dáng nhỏ), nhận diện động/tĩnh
     * + kích thước từ nội dung file thật, rồi StickerSendPlanner
     * chọn theo contentMimeTypes app đích khai báo: động WebP nhỏ
     * trong suốt thắng GIF to nền đen ở Zalo; app không nhận MIME
     * động nào thì bản tĩnh trong suốt kèm cờ staticFallback để
     * Service báo rõ, không hạ tĩnh trong im lặng. Dừng tải sớm khi
     * đã có ứng viên lý tưởng (động WebP <=512 app nhận được).
     * Trả về null khi tải thất bại mọi format.
     */
    fun prepareForSend(
        context: Context,
        result: KlipyResult,
        targetPackage: String,
        supportedMimes: Array<String>? = null,
    ): PreparedSticker? {
        val downloaded = mutableListOf<Pair<StickerSendPlanner.Candidate, File>>()
        for (key in MediaMime.klipyFormatKeysOrder(targetPackage)) {
            // Mọi lỗi tải/đọc/nhận diện của 1 format chỉ bỏ qua format
            // đó, không giết thread gửi trong im lặng (vòng sửa 2:
            // file WebP hỏng từng làm isAnimated ném exception ở đây).
            try {
                val url = result.urlForFormatKey(key) ?: continue
                val mime = result.mimeForFormatKey(key)
                val file = downloadFormatToCache(
                    context, result.id + "_" + key, url, mime,
                ) ?: continue
                if (file.length() > MAX_DOWNLOAD_BYTES) continue
                val bytes = file.readBytes()
                // MIME/động/kích thước theo nội dung thật, không theo
                // nhãn format KLIPY.
                val realMime = AnimatedImage.mimeOf(bytes) ?: mime
                val dims = AnimatedImage.dimensions(bytes)
                val candidate = StickerSendPlanner.Candidate(
                    id = key,
                    mimeType = realMime,
                    animated = AnimatedImage.isAnimated(bytes),
                    width = dims?.first ?: 0,
                    height = dims?.second ?: 0,
                    sizeBytes = file.length(),
                )
                downloaded.add(candidate to file)
                // Đủ tốt rồi thì không tải thêm format thừa: chỉ
                // dừng ở bản lý tưởng theo app đích (Zalo động
                // WebP <=384 trong trần byte; app khác <=512).
                // Bản 512 ở Zalo / 800 ở Messenger chưa lý tưởng
                // nên vẫn tải tiếp tiny để planner chọn bản nhỏ
                // (audit cuối v2.9: dừng sớm ở 512 bỏ tiny 220).
                if (StickerSendPlanner.isIdeal(candidate, targetPackage) &&
                    StickerSendPlanner.isSupported(
                        supportedMimes, candidate, targetPackage,
                    )
                ) {
                    break
                }
            } catch (e: Exception) {
                continue
            }
        }
        if (downloaded.isEmpty()) return null
        val candidates = downloaded.map { it.first }
        val decision = StickerSendPlanner.choose(
            targetPackage, supportedMimes, candidates,
        )
        // App không nhận format nào qua commitContent: vẫn trả bản
        // động tốt nhất (hoặc tĩnh tốt nhất) để Service fallback
        // clipboard bằng chính file đó + toast, không gửi tĩnh lặng lẽ.
        val chosen = decision?.candidate
            ?: StickerSendPlanner.bestAnimatedForClipboard(
                candidates, targetPackage,
            )
            ?: candidates.first()
        val file = downloaded.first { it.first == chosen }.second
        return PreparedSticker(
            file = file,
            mimeType = chosen.mimeType,
            animated = chosen.animated,
            width = chosen.width,
            height = chosen.height,
            staticFallback = decision?.staticFallback ?: false,
            sizeBytes = chosen.sizeBytes,
            needsResize = decision?.needsResize
                ?: (chosen.animated &&
                    chosen.maxDim !in
                    1..StickerSendPlanner.STICKER_MAX_PX),
        )
    }

    /**
     * Cache cũ còn dùng được không: đúng định dạng thật, trong trần
     * dung lượng, và không cụt (WebP: kích thước RIFF khai báo không
     * vượt file thật; GIF: byte cuối là trailer 0x3B). File cụt trong
     * cache phải tải lại thay vì dùng mãi (vòng sửa 2).
     */
    private fun isCacheUsable(file: File, mime: String): Boolean {
        return try {
            val length = file.length()
            if (!file.isFile || length <= 0 || length > MAX_DOWNLOAD_BYTES) {
                return false
            }
            val head = ByteArray(16)
            val read = file.inputStream().use { it.read(head) }
            if (read <= 0 || AnimatedImage.mimeOf(head.copyOf(read)) != mime) {
                return false
            }
            when (mime) {
                "image/webp" -> {
                    if (read < 8) return false
                    val riffSize = (head[4].toLong() and 0xFF) or
                        ((head[5].toLong() and 0xFF) shl 8) or
                        ((head[6].toLong() and 0xFF) shl 16) or
                        ((head[7].toLong() and 0xFF) shl 24)
                    riffSize + 8 <= length
                }
                "image/gif" -> RandomAccessFile(file, "r").use { raf ->
                    raf.seek(length - 1)
                    raf.read() == 0x3B
                }
                else -> true
            }
        } catch (e: Exception) {
            false
        }
    }

    /** Tải 1 format về cache (cache/klipy/<id đã sanitize>.webp|.gif). */
    private fun downloadFormatToCache(
        context: Context,
        id: String,
        url: String,
        mime: String,
    ): File? {
        var tmp: File? = null
        return try {
            val ext = if (mime == "image/webp") "webp" else "gif"
            val safeId = sanitizeId(id)
            val dir = File(context.cacheDir, "klipy").apply { mkdirs() }
            val file = File(dir, "$safeId.$ext")
            if (isCacheUsable(file, mime)) return file
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 15_000
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            if (conn.contentLengthLong > MAX_DOWNLOAD_BYTES) return null
            val tmpFile = File(dir, "$safeId.$ext.tmp")
            tmp = tmpFile
            // Copy có trần: vượt MAX_DOWNLOAD_BYTES thì hủy, xóa file
            // tạm, không để copyTo vô hạn làm đầy cache/treo máy.
            var total = 0L
            var tooBig = false
            conn.inputStream.use { input ->
                FileOutputStream(tmpFile).use { output ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > MAX_DOWNLOAD_BYTES) {
                            tooBig = true
                            break
                        }
                        output.write(buffer, 0, n)
                    }
                }
            }
            // File vừa tải phải qua isCacheUsable ngay lần dùng đầu:
            // tải cụt (mạng đứt giữa chừng) không được rename thành
            // cache rồi dùng mãi (residual audit v2.4/v2.5).
            if (tooBig || tmpFile.length() == 0L ||
                !isCacheUsable(tmpFile, mime)
            ) {
                tmpFile.delete()
                return null
            }
            if (file.exists()) file.delete()
            if (!tmpFile.renameTo(file)) {
                tmpFile.copyTo(file, overwrite = true)
                tmpFile.delete()
            }
            file
        } catch (e: Exception) {
            tmp?.delete()
            null
        }
    }

    /** Tương thích cũ: tải format mặc định về cache. Đường gửi thật
     * dùng [prepareForSend] để giữ animation theo app đích. */
    fun downloadToCache(context: Context, result: KlipyResult): File? {
        val mime = result.mimeType
        val url = result.urlForMime(mime) ?: return null
        return downloadFormatToCache(context, result.id, url, mime)
    }
}
