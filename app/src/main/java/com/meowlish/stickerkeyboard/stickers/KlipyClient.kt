package com.meowlish.stickerkeyboard.stickers

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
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
 * Key miễn phí: Partner Panel https://partner.klipy.com → API Keys →
 * Add Platform → Create Key. Test key 100 calls/giờ, Production key
 * không giới hạn (xin qua form trong Panel). Key lưu ở
 * SharedPreferences (nhập trong MainActivity). Không có key thì search
 * trả về danh sách rỗng (app vẫn dùng sticker có sẵn).
 */
object KlipyClient {

    data class KlipyResult(
        val id: String,
        /** URL ảnh để gửi (ưu tiên webp trong suốt, sau đó gif). */
        val sendUrl: String,
        /** URL thumbnail nhỏ để hiện lưới. */
        val thumbUrl: String,
        val mimeType: String,
    )

    private const val ENDPOINT = "https://api.klipy.com/v2/search"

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
            // Sticker trong suốt: webp_transparent (gửi) / tinywebp_transparent (xem trước).
            // GIF động: gif (gửi) / tinygif (xem trước) — giữ nguyên image/gif, không đổi sang WebP.
            val webpT = formats.optJSONObject("webp_transparent")
            val tinyWebpT = formats.optJSONObject("tinywebp_transparent")
            val gif = formats.optJSONObject("gif")
            val tinyGif = formats.optJSONObject("tinygif")
            val chosen = webpT ?: gif ?: continue
            val sendUrl = chosen.optString("url").takeIf { it.isNotBlank() } ?: continue
            val mime = if (webpT != null) "image/webp" else "image/gif"
            val thumb = (if (webpT != null) tinyWebpT else tinyGif)
                ?.optString("url").takeIf { !it.isNullOrBlank() } ?: sendUrl
            out += KlipyResult(
                id = item.optString("id", "klipy_$i"),
                sendUrl = sendUrl,
                thumbUrl = thumb,
                mimeType = mime,
            )
        }
        return out
    }

    /** Tải sticker về cache (cache/klipy/<id>.webp|.gif), trả về File. */
    fun downloadToCache(context: Context, result: KlipyResult): File? {
        return try {
            val ext = if (result.mimeType == "image/webp") "webp" else "gif"
            val dir = File(context.cacheDir, "klipy").apply { mkdirs() }
            val file = File(dir, "${result.id}.$ext")
            if (file.exists() && file.length() > 0) return file
            val conn = (URL(result.sendUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 15_000
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            conn.inputStream.use { input ->
                FileOutputStream(file).use { output -> input.copyTo(output) }
            }
            file
        } catch (e: Exception) {
            null
        }
    }
}
