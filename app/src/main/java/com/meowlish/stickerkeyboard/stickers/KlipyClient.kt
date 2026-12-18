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
        /** true khi bản động vượt trần theo MIME (GIF >240,
         *  WebP >512/không rõ cỡ): Service thu nhỏ/hạ tĩnh. */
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
     * Tải + chọn file gửi cho app đích (v3.4, chạy ở background
     * thread): ưu tiên bản ĐỘNG nhỏ gọn — tinygif ~220px cho mọi
     * app trừ WhatsApp (tinywebp phát dạng sticker), vì WebP động
     * vào Telegram/Messenger chỉ hiện một khung tĩnh. R2: bản
     * WebP động non-WhatsApp KHÔNG được trả ngay khi còn GIF
     * động chưa thử (tinygif thiếu/lỗi, gif thường chưa tải)
     * hoặc GIF đang chờ thu 240 (tinygif >240, gif thường quá
     * khổ) — GIF theo animatedMimeRank hạng 0 thắng WebP, Service
     * thu GIF về 240 giữ chuyển động; WebP chỉ là dự phòng khi
     * GIF đã thử và lỗi/tĩnh/không được nhận MIME. WhatsApp giữ
     * nguyên tinywebp trước. Bản tiny tĩnh chỉ là dự phòng: còn
     * format tiny kia chưa thử thì thử tiếp xem có bản động
     * không, không tải bản thường to khi đã có tiny tĩnh. WebP
     * thường >512 hạ tĩnh kèm toast. Format app đích không nhận
     * MIME bị bỏ qua khi còn format được nhận; không format nào
     * được nhận thì trả bản động hạng MIME tốt nhất cho fallback
     * clipboard. Trả null khi tải thất bại mọi format.
     */
    fun prepareForSend(
        context: Context,
        result: KlipyResult,
        targetPackage: String,
        supportedMimes: Array<String>? = null,
    ): PreparedSticker? {
        val keys = MediaMime.klipyFormatKeysOrder(targetPackage)
        fun mimeSupported(mime: String): Boolean =
            supportedMimes == null || StickerSendPlanner.isSupported(
                supportedMimes,
                StickerSendPlanner.Candidate("klipy", mime, animated = true),
                targetPackage,
            )
        val anySupported = keys.any { key ->
            result.urlForFormatKey(key) != null &&
                mimeSupported(result.mimeForFormatKey(key))
        }
        var staticFallback: PreparedSticker? = null
        var staticIsFallback = false
        // Có format (có thể động) tải/đọc lỗi: nếu cuối cùng phải
        // gửi tiny tĩnh thì đó là dự phòng, phải toast, không im
        // lặng; mọi format thử hết đều tĩnh thật mới không báo.
        var animatedUnavailable = false
        var oversizeAnimated: PreparedSticker? = null
        var unsupportedAnimated: PreparedSticker? = null
        // WebP động non-WhatsApp bị hoãn (R2): còn GIF chưa thử
        // hoặc đang chờ thu 240 thì giữ WebP làm dự phòng, thử
        // GIF trước, không trả WebP mất chuyển động im lặng.
        var deferredAnimated: PreparedSticker? = null
        fun rank(mime: String): Int =
            MediaMime.animatedMimeRank(mime, targetPackage)
        fun maxDimOf(prepared: PreparedSticker): Int =
            maxOf(prepared.width, prepared.height)
        for ((index, key) in keys.withIndex()) {
            // Mọi lỗi tải/đọc của 1 format chỉ bỏ qua format đó.
            var urlPresent = false
            try {
                val url = result.urlForFormatKey(key) ?: continue
                urlPresent = true
                val mime = result.mimeForFormatKey(key)
                val supported = mimeSupported(mime)
                val existingUnsupported = unsupportedAnimated
                if (!supported && anySupported &&
                    existingUnsupported != null &&
                    rank(existingUnsupported.mimeType) <= rank(mime)
                ) {
                    // Đã có bản clipboard hạng MIME tốt hơn/bằng;
                    // hạng kém hơn (WebP non-WhatsApp) không được
                    // chặn GIF hạng 0 ở vòng sau (R2).
                    continue
                }
                val file = downloadFormatToCache(
                    context, result.id + "_" + key, url, mime,
                )
                if (file == null || file.length() > MAX_DOWNLOAD_BYTES) {
                    animatedUnavailable = true
                    continue
                }
                // Nhận diện MIME/động/cỡ: file tiny đọc cả file
                // (nhỏ, đếm frame GIF chắc chắn), file to chỉ đọc
                // 1MB đầu (chunk ANIM/frame 2 nằm sớm) cho nhẹ.
                val headBytes = if (file.length() <= 2L * 1024 * 1024) {
                    file.readBytes()
                } else {
                    val head = ByteArray(1024 * 1024)
                    val read = file.inputStream().use { it.read(head) }
                    if (read <= 0) continue
                    head.copyOf(read)
                }
                // File đọc trọn thì kiểm cấu trúc đầy đủ; file
                // to chỉ có 1 MB đầu thì nhận diện theo header
                // (mimeOf chặt sẽ loại file thật bị cắt head).
                val realMime = (if (headBytes.size.toLong() ==
                        file.length()
                    ) {
                        AnimatedImage.mimeOf(headBytes)
                    } else {
                        AnimatedImage.mimeOfHead(headBytes)
                    }) ?: mime
                val dims = AnimatedImage.dimensions(headBytes)
                val maxDim = maxOf(dims?.first ?: 0, dims?.second ?: 0)
                val animated = AnimatedImage.isAnimated(headBytes)
                val prepared = PreparedSticker(
                    file = file,
                    mimeType = realMime,
                    animated = animated,
                    width = dims?.first ?: 0,
                    height = dims?.second ?: 0,
                    sizeBytes = file.length(),
                    needsResize = animated && maxDim !in
                        1..StickerSendPlanner.animatedMaxPx(realMime),
                )
                if (!supported && anySupported) {
                    // Chỉ giữ cho fallback clipboard, không chặn
                    // format được nhận ở vòng sau; hạng MIME tốt
                    // hơn (GIF non-WhatsApp) thay bản WebP đã giữ.
                    val currentUnsupported = unsupportedAnimated
                    if (animated && (currentUnsupported == null ||
                            rank(realMime) <
                            rank(currentUnsupported.mimeType))
                    ) {
                        unsupportedAnimated = prepared
                    }
                    continue
                }
                if (animated && !prepared.needsResize) {
                    if (rank(realMime) == 0) {
                        // Bản động nhỏ gọn đúng hạng app đích:
                        // GIF <=240 non-WhatsApp / WebP <=512
                        // WhatsApp, gửi thẳng giữ chuyển động.
                        return prepared
                    }
                    // R2: WebP động non-WhatsApp (hạng 1) vào
                    // Telegram/Messenger chỉ hiện một khung.
                    // Còn format hạng tốt hơn chưa thử (GIF
                    // thường khi tinygif thiếu/lỗi) hoặc bản
                    // quá khổ hạng tốt hơn đang chờ thu 240
                    // (tinygif >240) thì hoãn WebP làm dự
                    // phòng, thử GIF trước. GIF không được
                    // nhận MIME (mà còn format khác được nhận)
                    // thì không hoãn.
                    val betterPending = keys.drop(index + 1).any {
                        laterKey ->
                        val laterMime = result.mimeForFormatKey(laterKey)
                        result.urlForFormatKey(laterKey) != null &&
                            rank(laterMime) < rank(realMime) &&
                            (mimeSupported(laterMime) || !anySupported)
                    }
                    // Chỉ bản quá khổ thu nhỏ giữ động được
                    // (GIF) mới đáng chờ; WebP >512 phải hạ tĩnh
                    // nên không chặn bản động dùng được (kể cả
                    // WhatsApp tinywebp quá khổ + tinygif).
                    val betterWaiting = oversizeAnimated?.let {
                        it.mimeType == "image/gif" &&
                            rank(it.mimeType) < rank(realMime)
                    } == true
                    if (!betterPending && !betterWaiting) {
                        val deferred = deferredAnimated
                        return if (deferred != null &&
                            maxDimOf(deferred) in 1..maxDim
                        ) {
                            deferred
                        } else {
                            prepared
                        }
                    }
                    val deferred = deferredAnimated
                    if (deferred == null ||
                        maxDim < maxDimOf(deferred)
                    ) {
                        deferredAnimated = prepared
                    }
                    continue
                }
                if (animated) {
                    val current = oversizeAnimated
                    val currentDim = current?.let {
                        maxDimOf(it).takeIf { dim -> dim > 0 }
                            ?: Int.MAX_VALUE
                    } ?: Int.MAX_VALUE
                    if (current == null ||
                        rank(realMime) < rank(current.mimeType) ||
                        (rank(realMime) == rank(current.mimeType) &&
                            maxDim in 1 until currentDim)
                    ) {
                        oversizeAnimated = prepared
                    }
                    // GIF động quá khổ non-WhatsApp là bản chốt:
                    // Service thu về 240 giữ chuyển động, thắng
                    // mọi WebP động (R2 ca gif thường quá khổ +
                    // webp, tinygif >240 + tinywebp). Không tải
                    // thêm format thường chỉ để tìm WebP dự
                    // phòng. Cỡ không rõ (maxDim 0) thì chưa chốt,
                    // còn thử format sau làm dự phòng.
                    if (realMime == "image/gif" &&
                        rank(realMime) == 0 && maxDim > 0
                    ) {
                        return oversizeAnimated
                    }
                    continue
                }
                if (maxDim in 1..StickerSendPlanner.STICKER_MAX_PX &&
                    staticFallback == null
                ) {
                    staticFallback = prepared
                }
                // Đã có tiny tĩnh mà format kế là bản thường:
                // dừng, không tải file to chỉ để tìm bản động
                // (bản động thường vẫn phải thu nhỏ/hạ tĩnh).
                val nextKey = keys.getOrNull(index + 1)
                if (staticFallback != null && key.startsWith("tiny") &&
                    nextKey != null && !nextKey.startsWith("tiny") &&
                    deferredAnimated == null && oversizeAnimated == null
                ) {
                    // Dừng trước bản thường: chưa biết bản động có
                    // sẵn không nên bản tĩnh này là dự phòng, phải
                    // báo user thay vì gửi tĩnh im lặng.
                    staticIsFallback = true
                    break
                }
            } catch (e: Exception) {
                if (urlPresent) animatedUnavailable = true
                continue
            }
        }
        // Chọn cuối theo animatedMimeRank (R2): bản quá khổ
        // hạng tốt hơn (GIF chờ thu 240) thắng WebP động bị
        // hoãn; WebP bị hoãn chỉ được trả khi GIF đã thử và
        // lỗi/tĩnh, và thắng bản quá khổ hạng kém hơn (WebP
        // >512 phải hạ tĩnh) cùng tĩnh tiny. Tĩnh dự phòng
        // (chưa thử hết bản động/bản động không được nhận/bản
        // động tải lỗi) gắn cờ để Service toast rõ; tĩnh thật
        // mọi format đã thử hết thì không báo oan.
        val oversize = oversizeAnimated
        val deferred = deferredAnimated
        if (oversize != null && (deferred == null ||
                (oversize.mimeType == "image/gif" &&
                    rank(oversize.mimeType) < rank(deferred.mimeType)))
        ) {
            return oversize
        }
        if (deferred != null) return deferred
        if (oversize != null) return oversize
        val static = staticFallback
        if (static != null) {
            return static.copy(
                staticFallback = staticIsFallback ||
                    animatedUnavailable ||
                    unsupportedAnimated != null,
            )
        }
        return unsupportedAnimated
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
            // Chỉ đọc 16 byte đầu: nhận diện theo header, phần
            // cụt kiểm riêng bằng RIFF size/trailer ở dưới.
            if (read <= 0 ||
                AnimatedImage.mimeOfHead(head.copyOf(read)) != mime) {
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
