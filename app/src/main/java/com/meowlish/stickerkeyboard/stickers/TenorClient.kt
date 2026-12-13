package com.meowlish.stickerkeyboard.stickers

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Tìm sticker/GIF trên Tenor API v2.
 *
 * Cần API key miễn phí: Google Cloud Console → bật Tenor API → tạo API key.
 * Key lưu ở SharedPreferences (nhập trong MainActivity).
 * Không có key thì search trả về danh sách rỗng (app vẫn dùng sticker có sẵn).
 */
object TenorClient {

    data class TenorResult(
        val id: String,
        /** URL ảnh để gửi (ưu tiên webp, sau đó gif). */
        val sendUrl: String,
        /** URL thumbnail nhỏ để hiện lưới. */
        val thumbUrl: String,
        val mimeType: String,
    )

    private const val ENDPOINT = "https://tenor.googleapis.com/v2/search"

    /** Chạy ở background thread. Trả về danh sách rỗng khi lỗi/không có key. */
    fun search(apiKey: String, query: String, limit: Int = 24): List<TenorResult> {
        if (apiKey.isBlank() || query.isBlank()) return emptyList()
        return try {
            val q = URLEncoder.encode(query, "UTF-8")
            val url = URL(
                "$ENDPOINT?q=$q&key=$apiKey&client_key=meowlish_keyboard" +
                    "&limit=$limit&media_filter=basic"
            )
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                requestMethod = "GET"
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return emptyList()
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            parseResults(JSONObject(body))
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun parseResults(json: JSONObject): List<TenorResult> {
        val out = mutableListOf<TenorResult>()
        val results = json.optJSONArray("results") ?: return out
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            val formats = item.optJSONObject("media_formats") ?: continue
            val webp = formats.optJSONObject("webp")
            val gif = formats.optJSONObject("gif")
            val tiny = formats.optJSONObject("tinygif")
            val chosen = webp ?: gif ?: continue
            val sendUrl = chosen.optString("url").takeIf { it.isNotBlank() } ?: continue
            val mime = if (webp != null) "image/webp" else "image/gif"
            val thumb = tiny?.optString("url").takeIf { !it.isNullOrBlank() } ?: sendUrl
            out += TenorResult(
                id = item.optString("id", "tenor_$i"),
                sendUrl = sendUrl,
                thumbUrl = thumb,
                mimeType = mime,
            )
        }
        return out
    }

    /** Tải sticker về cache (cache/tenor/<id>.webp|.gif), trả về File. */
    fun downloadToCache(context: Context, result: TenorResult): File? {
        return try {
            val ext = if (result.mimeType == "image/webp") "webp" else "gif"
            val dir = File(context.cacheDir, "tenor").apply { mkdirs() }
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
