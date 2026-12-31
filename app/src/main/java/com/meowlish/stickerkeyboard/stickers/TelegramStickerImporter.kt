package com.meowlish.stickerkeyboard.stickers

import android.content.Context
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Nhập cả bộ sticker Telegram từ link t.me/addstickers/<tên>
 * một chạm, không cần bot token (v7.5).
 *
 * Đường công khai đã kiểm thật 31/12/2026 với
 * t.me/addstickers/MemePhuc: trang t.me chỉ có tiêu đề bộ
 * ("Meme-PN"), không có URL sticker; Bot API chính thức bắt
 * buộc bot token. Dịch vụ công khai stickerapi.sbs giữ token
 * phía máy chủ của họ và mở API không cần khóa:
 * GET /api/telegram/stickers/<tên> trả JSON (title, count,
 * từng sticker: isAnimated/isVideo, download/preview tương
 * đối), GET đường download trả file gốc (tĩnh WebP trong
 * suốt, động .tgs, video .webm). App không ghi/gửi token
 * nào; chỉ gửi tên bộ công khai user dán.
 *
 * Tĩnh giữ nguyên WebP gốc; động .tgs đổi GIF trong suốt
 * bằng [TgsToGif]; video .webm và .tgs đổi lỗi dùng ảnh xem
 * trước tĩnh của bộ (đếm riêng trong kết quả, không bịa là
 * động). Mọi file qua [StickerImporter.importStreams] nên
 * kiểm chứng cấu trúc + khử trùng SHA-256 với nhóm đã có,
 * xếp một nhóm theo tiêu đề bộ.
 *
 * Máy chủ thứ ba có thể chậm/chặn (kiểm thật: tải song song
 * bị 403/500, tải tuần tự + thử lại thì qua) nên tải TUẦN TỰ,
 * thử lại tối đa 3 lần/file, trần dung lượng từng file/tổng,
 * chỉ nhận URL https cùng máy chủ API. Lỗi phân loại rõ để
 * UI báo tiếng Việt + đường thay thế nhập ZIP.
 */
object TelegramStickerImporter {

    private const val API_HOST = "stickerapi.sbs"
    private const val API_BASE = "https://stickerapi.sbs"
    private const val USER_AGENT =
        "MeowlishKeyboard/7.5 (Android)"
    private const val MAX_STICKERS = 200
    private const val MAX_TOTAL_BYTES = 60L * 1024 * 1024
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000

    enum class Failure {
        /** Link/tên bộ không đúng dạng. */
        INVALID_LINK,

        /** Telegram không có bộ tên này (API 404). */
        NOT_FOUND,

        /** Mạng/máy chủ lỗi, quá hạn, bị giới hạn. */
        NETWORK,

        /** Bộ rỗng hoặc không tải được sticker hợp lệ nào. */
        EMPTY,
    }

    data class Result(
        val setName: String,
        val title: String,
        val total: Int,
        val imported: Int,
        val duplicates: Int,
        val skipped: Int,
        /** Sticker động .tgs đã đổi thành GIF. */
        val animatedConverted: Int,
        /** Video/.tgs đổi lỗi, lấy ảnh xem trước tĩnh. */
        val staticFallback: Int,
        /** File tải/đổi thất bại hẳn. */
        val downloadFailed: Int,
        val failure: Failure? = null,
    )

    /**
     * Tách tên bộ từ link dán vào: t.me/addstickers/<tên>,
     * telegram.me/telegram.dog, tg://addstickers?set=<tên>,
     * addemoji, hoặc tên bộ trần. null khi không đúng dạng.
     */
    fun parseSetName(input: String): String? {
        val text = input.trim()
        if (text.isEmpty()) return null
        val link = Regex(
            "(?:t\\.me|telegram\\.me|telegram\\.dog)" +
                "/(?:addstickers|addemoji)/([A-Za-z0-9_]{1,64})",
            RegexOption.IGNORE_CASE,
        ).find(text)
        if (link != null) return link.groupValues[1]
        val tg = Regex(
            "tg://(?:addstickers|addemoji)\\?set=" +
                "([A-Za-z0-9_]{1,64})",
            RegexOption.IGNORE_CASE,
        ).find(text)
        if (tg != null) return tg.groupValues[1]
        if (text.matches(Regex("[A-Za-z0-9_]{2,64}"))) {
            return text
        }
        return null
    }

    private data class RemoteSticker(
        val download: String,
        val preview: String,
        val isAnimated: Boolean,
        val isVideo: Boolean,
    )

    /**
     * Tải + nhập cả bộ. Chạy ở thread nền.
     * [onProgress] (đã xong, tổng, tiêu đề bộ) gọi sau mỗi file.
     */
    fun importSet(
        context: Context,
        input: String,
        onProgress: (Int, Int, String) -> Unit = { _, _, _ -> },
    ): Result {
        val setName = parseSetName(input)
            ?: return Result(
                "", "", 0, 0, 0, 0, 0, 0, 0,
                Failure.INVALID_LINK,
            )
        val encoded = URLEncoder.encode(setName, "UTF-8")
        val jsonText = try {
            httpGetText(
                "$API_BASE/api/telegram/stickers/$encoded",
            )
        } catch (e: HttpStatusException) {
            return Result(
                setName, "", 0, 0, 0, 0, 0, 0, 0,
                if (e.code == 404) {
                    Failure.NOT_FOUND
                } else {
                    Failure.NETWORK
                },
            )
        } catch (e: Exception) {
            return Result(
                setName, "", 0, 0, 0, 0, 0, 0, 0,
                Failure.NETWORK,
            )
        }
        val root = try {
            JSONObject(jsonText)
        } catch (e: Exception) {
            return Result(
                setName, "", 0, 0, 0, 0, 0, 0, 0,
                Failure.NETWORK,
            )
        }
        val title = root.optString("title").trim()
            .ifBlank { setName }
        val array = root.optJSONArray("stickers")
        val stickers = ArrayList<RemoteSticker>()
        if (array != null) {
            for (i in 0 until minOf(array.length(), MAX_STICKERS)) {
                val item = array.optJSONObject(i) ?: continue
                val download = item.optString("download")
                if (download.isBlank()) continue
                stickers.add(
                    RemoteSticker(
                        download = download,
                        preview = item.optString("preview"),
                        isAnimated =
                            item.optBoolean("isAnimated"),
                        isVideo = item.optBoolean("isVideo"),
                    ),
                )
            }
        }
        if (stickers.isEmpty()) {
            return Result(
                setName, title, 0, 0, 0, 0, 0, 0, 0,
                Failure.EMPTY,
            )
        }
        onProgress(0, stickers.size, title)
        val sources =
            ArrayList<Pair<String, java.io.InputStream>>()
        var animatedConverted = 0
        var staticFallback = 0
        var downloadFailed = 0
        var totalBytes = 0L
        for ((index, sticker) in stickers.withIndex()) {
            val prepared = prepareSticker(sticker)
            if (prepared == null) {
                downloadFailed++
            } else {
                val (bytes, ext, kind) = prepared
                totalBytes += bytes.size
                if (totalBytes > MAX_TOTAL_BYTES) {
                    downloadFailed++
                } else {
                    when (kind) {
                        Kind.ANIMATED_GIF -> animatedConverted++
                        Kind.STATIC_FALLBACK -> staticFallback++
                        Kind.STATIC -> Unit
                    }
                    sources.add(
                        "%03d.%s".format(index + 1, ext) to
                            ByteArrayInputStream(bytes),
                    )
                }
            }
            onProgress(index + 1, stickers.size, title)
        }
        if (sources.isEmpty()) {
            return Result(
                setName, title, stickers.size, 0, 0, 0,
                animatedConverted, staticFallback,
                downloadFailed, Failure.EMPTY,
            )
        }
        val imported = StickerImporter.importStreams(
            context, title, sources,
        )
        return Result(
            setName = setName,
            title = imported.groupName,
            total = stickers.size,
            imported = imported.imported,
            duplicates = imported.duplicates,
            skipped = imported.skipped,
            animatedConverted = animatedConverted,
            staticFallback = staticFallback,
            downloadFailed = downloadFailed,
            failure = if (
                imported.imported == 0 &&
                imported.duplicates == 0
            ) {
                Failure.EMPTY
            } else {
                null
            },
        )
    }

    private enum class Kind { STATIC, ANIMATED_GIF, STATIC_FALLBACK }

    /** Tải 1 sticker, đổi định dạng nếu cần. */
    private fun prepareSticker(
        sticker: RemoteSticker,
    ): Triple<ByteArray, String, Kind>? {
        if (sticker.isVideo) {
            // .webm không phát được trong panel/gửi sticker:
            // lấy ảnh xem trước tĩnh của chính sticker đó.
            val preview = downloadWithRetry(sticker.preview)
                ?: return null
            val ext = StickerImporter.detectExtension(preview)
                ?: return null
            return Triple(preview, ext, Kind.STATIC_FALLBACK)
        }
        val bytes = downloadWithRetry(sticker.download)
            ?: return null
        if (sticker.isAnimated || TgsToGif.isTgs(bytes)) {
            val gif = TgsToGif.convert(bytes)
            if (gif != null) {
                return Triple(gif, "gif", Kind.ANIMATED_GIF)
            }
            val preview = downloadWithRetry(sticker.preview)
                ?: return null
            val ext = StickerImporter.detectExtension(preview)
                ?: return null
            return Triple(preview, ext, Kind.STATIC_FALLBACK)
        }
        val ext = StickerImporter.detectExtension(bytes)
            ?: return null
        return Triple(bytes, ext, Kind.STATIC)
    }

    private fun downloadWithRetry(path: String): ByteArray? {
        if (path.isBlank()) return null
        val url = resolveApiUrl(path) ?: return null
        for (attempt in 0 until 3) {
            try {
                return httpGetBytes(url)
            } catch (e: Exception) {
                if (attempt < 2) {
                    try {
                        Thread.sleep(800L * (attempt + 1))
                    } catch (ie: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return null
                    }
                }
            }
        }
        return null
    }

    /** Chỉ nhận đường tương đối hoặc https cùng máy chủ API. */
    private fun resolveApiUrl(path: String): String? {
        val trimmed = path.trim()
        return when {
            trimmed.startsWith("/") -> API_BASE + trimmed
            trimmed.startsWith("https://$API_HOST/") -> trimmed
            else -> null
        }
    }

    private class HttpStatusException(val code: Int) :
        Exception("HTTP $code")

    private fun httpGetText(url: String): String =
        String(httpGetBytes(url), Charsets.UTF_8)

    private fun httpGetBytes(url: String): ByteArray {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection()
                as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "*/*")
            }
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                throw HttpStatusException(code)
            }
            val maxBytes = StickerImporter.MAX_FILE_BYTES
                .coerceAtLeast(2L * 1024 * 1024)
            conn.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(32 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    // JSON danh sách bộ nhỏ; file sticker trần
                    // 10 MB như đường nhập thường.
                    if (total > maxBytes &&
                        !url.contains("/api/telegram/stickers/")
                    ) {
                        throw IllegalStateException("too large")
                    }
                    if (total > 4L * 1024 * 1024 &&
                        url.contains("/api/telegram/stickers/")
                    ) {
                        throw IllegalStateException("too large")
                    }
                    out.write(buffer, 0, n)
                }
                return out.toByteArray()
            }
        } finally {
            conn?.disconnect()
        }
    }
}
