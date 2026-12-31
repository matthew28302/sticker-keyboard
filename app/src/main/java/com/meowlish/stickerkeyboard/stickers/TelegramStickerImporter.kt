package com.meowlish.stickerkeyboard.stickers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Nhập cả bộ sticker Telegram từ link t.me/addstickers/<tên>
 * một chạm, không cần bot token (v7.5, chuẩn hoá lại v7.7).
 *
 * Đường công khai đã kiểm thật với MemePhuc + Webp_25CAT
 * (01/01/2027): trang t.me chỉ có tiêu đề bộ, Bot API chính
 * thức bắt buộc bot token. Dịch vụ công khai stickerapi.sbs
 * giữ token phía máy chủ của họ và mở API không cần khóa:
 * GET /api/telegram/stickers/<tên> trả JSON (title, count,
 * từng sticker: fileUniqueId, width/height, isAnimated/
 * isVideo, download = file GỐC, preview = thumbnail 320px
 * tĩnh/video hoặc 128px động). App không ghi/gửi token nào;
 * chỉ gửi tên bộ công khai user dán.
 *
 * Lỗi định dạng của bản cũ (user báo "nhập từ tele sai nhiều
 * quá"), đo trên hai bộ thật:
 * - Webp_25CAT 72/117 video .webm: bản cũ bỏ file gốc, nhập
 *   thumbnail tĩnh 320px — mất chuyển động, nhỏ, đôi khi đục
 *   nền. 44/117 động .tgs đổi GIF, lỗi thì thumbnail 128px.
 * - MemePhuc 120/120 tĩnh WebP 512 alpha gốc đúng, nhưng
 *   panel sắp mtime giảm dần nên thứ tự bộ bị đảo ngược, và
 *   file tải lỗi (thiếu 1/120) nhập lại không vào đúng vị trí.
 *
 * Chuẩn hoá v7.7 (mọi bộ, không vá riêng bộ nào):
 * - Luôn tải file GỐC, phân loại theo magic bytes
 *   ([TelegramStickerLogic.classify]), không tin cờ API một
 *   mình, không lấy thumbnail thay gốc.
 * - Tĩnh WebP/PNG/JPG: cạnh dài 384..512 giữ byte gốc +
 *   alpha + tỉ lệ; nhỏ hơn (emoji/thumbnail dự phòng) phóng
 *   lên 384, lớn hơn thu về 512, encode PNG giữ alpha,
 *   không cắt/méo. Động GIF/WebP trong trần panel (cạnh
 *   dài <=256, <=800k như đường convert) giữ gốc; vượt
 *   trần thì chuẩn hoá GIF qua [AnimatedGifResizer]
 *   (WebP động tách frame composite), không được mới
 *   fallback tĩnh đếm riêng, không lưu panel file động
 *   vượt trần âm thầm. .tgs -> GIF ([TgsToGif]); .webm
 *   -> GIF ([WebmToGif]). Đổi lỗi mới dùng thumbnail,
 *   chuẩn hoá 384 và đếm riêng là dự phòng tĩnh, không
 *   bịa là động.
 * - Tên file xác định theo bộ + vị trí + sticker + manifest
 *   `_telegram_<hash>.json` trong thư mục nhóm: panel sắp
 *   theo manifest nên bộ đổi thứ tự nhập lại vẫn đúng thứ
 *   tự mới (file đồng thời rename theo vị trí mới, hai pha
 *   tránh va chạm), nhập lại bổ sung phần thiếu vào đúng
 *   chỗ, bản tốt hơn thay bản kém cùng sticker (vd GIF thay
 *   thumbnail tĩnh của bản cũ), bản kém không ghi đè bản
 *   tốt, sticker bị gỡ khỏi bộ thì file manifest cũ bị dọn.
 *   Trùng nội dung SHA-256 trong cùng bộ: một file trên đĩa,
 *   manifest nhiều mục trỏ cùng file, panel hiện đủ vị trí.
 * - Chỉ quản lý/xóa file importer tạo (tg_ đúng bộ này,
 *   imp_* khớp hash thumbnail): file riêng của user trùng
 *   nội dung không vào manifest, không bị dọn ở lần nhập
 *   sau; importer ghi bản tg_ riêng của mình.
 * - Legacy imp_* (bản nhập cũ): mỗi lần nhập, hễ còn imp_*
 *   trùng hash thumbnail hoặc trùng nội dung bản mới và
 *   sticker nhập thành công ở mọi dạng (GIF convert,
 *   animated-original, tĩnh, fallback) thì dọn bản cũ —
 *   kể cả khi lần đầu manifest đã có mà đổi GIF thất
 *   bại/fallback tĩnh.
 * - Mọi xóa file cũ (bản kém cùng sticker, legacy imp_*,
 *   sticker bị gỡ khỏi bộ) hoãn tới cuối lượt và chỉ xóa
 *   khi manifest cuối không còn mục nào trỏ tới: trùng
 *   nội dung A/B dùng chung một file, A nâng cấp trước
 *   không được xóa file B còn cần khi B tải lỗi/fallback.
 *   Ghi đè file đang được mục khác dùng chung cũng giữ
 *   bản sao nội dung cũ để cuối lượt trả về tên riêng
 *   của mục còn trỏ nội dung đó.
 *
 * Máy chủ thứ ba chậm (~2,3 giây/file đo thật; bộ 120 tải
 * tuần tự mất ~5 phút) nên tải + đổi song song giới hạn
 * 3 luồng theo lô 12 (đo thật 01/01/2027: 3 luồng nhanh
 * gấp ~3, không 403/500; song song không giới hạn từng bị
 * chặn), lưu tuần tự đúng thứ tự bộ, thử lại tối đa 3
 * lần/file, trần dung lượng từng file/tổng, chỉ nhận URL
 * https cùng máy chủ API. Lỗi phân loại rõ để UI báo tiếng
 * Việt + đường thay thế nhập ZIP.
 */
object TelegramStickerImporter {

    private const val API_HOST = "stickerapi.sbs"
    private const val API_BASE = "https://stickerapi.sbs"
    private const val USER_AGENT =
        "MeowlishKeyboard/7.7 (Android)"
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
        /** Sticker động .tgs + video .webm đã đổi thành GIF. */
        val animatedConverted: Int,
        /** Riêng video .webm đã đổi thành GIF (trong số trên). */
        val videoConverted: Int = 0,
        /** Video/.tgs đổi lỗi, lấy ảnh xem trước tĩnh 384. */
        val staticFallback: Int,
        /** File tải/đổi thất bại hẳn (kể cả thiếu trong JSON). */
        val downloadFailed: Int,
        /** Bản cũ kém hơn đã bị thay/xóa khi nhập lại. */
        val replaced: Int = 0,
        /** Video dài hơn trần 20s, GIF chỉ lấy 20s đầu. */
        val videoTruncated: Int = 0,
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
        val index: Int,
        val uniqueId: String,
        val download: String,
        val preview: String,
        val isAnimated: Boolean,
        val isVideo: Boolean,
    )

    private data class Prepared(
        val bytes: ByteArray,
        val extension: String,
        /** Khóa chất lượng cho [TelegramStickerLogic]. */
        val kind: String,
        val videoConverted: Boolean = false,
        val videoTruncated: Boolean = false,
        /** Hash thumbnail đã tải kèm (nhận diện bản tĩnh cũ). */
        val previewHash: String? = null,
    )

    private data class ManifestEntry(
        val index: Int,
        val uniqueId: String,
        val fileName: String,
        val kind: String,
        val sha256: String,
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
                "", "", 0, 0, 0, 0, 0, 0, 0, 0,
                failure = Failure.INVALID_LINK,
            )
        val encoded = URLEncoder.encode(setName, "UTF-8")
        val jsonText = try {
            httpGetText(
                "$API_BASE/api/telegram/stickers/$encoded",
            )
        } catch (e: HttpStatusException) {
            return Result(
                setName, "", 0, 0, 0, 0, 0, 0, 0, 0,
                failure = if (e.code == 404) {
                    Failure.NOT_FOUND
                } else {
                    Failure.NETWORK
                },
            )
        } catch (e: Exception) {
            return Result(
                setName, "", 0, 0, 0, 0, 0, 0, 0, 0,
                failure = Failure.NETWORK,
            )
        }
        val root = try {
            JSONObject(jsonText)
        } catch (e: Exception) {
            return Result(
                setName, "", 0, 0, 0, 0, 0, 0, 0, 0,
                failure = Failure.NETWORK,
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
                        index = i + 1,
                        uniqueId = item.optString("fileUniqueId")
                            .ifBlank { download },
                        download = download,
                        preview = item.optString("preview"),
                        isAnimated =
                            item.optBoolean("isAnimated"),
                        isVideo = item.optBoolean("isVideo"),
                    ),
                )
            }
        }
        // count của API là tổng thật của bộ; JSON thiếu mục
        // nào thì đếm là tải thiếu, báo rõ + nhập lại bổ sung.
        val declaredTotal = root.optInt("count", stickers.size)
        val total = maxOf(declaredTotal, stickers.size)
        val missingInJson = total - stickers.size
        if (stickers.isEmpty()) {
            return Result(
                setName, title, total, 0, 0, 0, 0, 0, 0,
                downloadFailed = missingInJson,
                failure = Failure.EMPTY,
            )
        }

        val group = StickerStore.importedGroupDirInfo(context, title)
        val dir = group.dir
        val actualTitle = File(dir, "_group.txt").let {
            if (it.isFile) {
                it.readText().trim().ifBlank { title }
            } else {
                title
            }
        }
        val setHash = sha256Hex(setName.lowercase()).take(6)
        val manifestFile = File(dir, "_telegram_$setHash.json")
        val oldManifest = readManifest(manifestFile, setHash)
        val oldByUid = oldManifest.associateBy { it.uniqueId }
        // Hash mọi file ảnh đã có trong nhóm: khử trùng nội
        // dung + nhận diện bản tĩnh cũ của bản nhập trước.
        val existingByHash = HashMap<String, File>()
        // Riêng imp_* theo hash: dọn legacy không bị file
        // tg_ trùng nội dung che mất trong existingByHash.
        val legacyByHash = HashMap<String, File>()
        // Cùng nội dung nhiều file: ưu tiên file tg_ của bộ
        // này, rồi imp_* importer cũ, rồi tg_ bộ khác, cuối
        // cùng file tên lạ của user — để khử trùng không
        // nhận nhầm file user vào vòng quản lý.
        fun ownershipPriority(name: String): Int = when {
            TelegramStickerLogic.isManagedFileName(name, setHash) -> 3
            name.startsWith("imp_") -> 2
            TelegramStickerLogic.isManagedFileName(name) -> 1
            else -> 0
        }
        val dirFiles = dir.listFiles()?.toList() ?: emptyList()
        dirFiles.filter {
            it.isFile && it.length() in 1..StickerImporter.MAX_FILE_BYTES &&
                it.extension.lowercase() in
                setOf("png", "webp", "gif", "jpg", "jpeg")
        }.take(10_000).forEach { file ->
            try {
                val hash = sha256Hex(file.readBytes())
                if (file.name.startsWith("imp_")) {
                    legacyByHash[hash] = file
                }
                val current = existingByHash[hash]
                if (current == null ||
                    ownershipPriority(file.name) >
                    ownershipPriority(current.name)
                ) {
                    existingByHash[hash] = file
                }
            } catch (e: Exception) {
                // Không băm được file cũ thì bỏ qua file đó.
            }
        }
        // Còn imp_* trong nhóm là còn khả năng legacy cũ,
        // bất kể manifest đã có hay chưa (lần đầu fallback thì
        // manifest có mà imp_* vẫn còn): mỗi lần nhập đều tải
        // thumbnail kèm để dọn khi sticker thành công ở mọi
        // dạng (GIF convert/animated-original/tĩnh/fallback).
        val hasLegacyImp = dirFiles.any {
            it.isFile && it.name.startsWith("imp_")
        }

        onProgress(0, stickers.size, actualTitle)
        var imported = 0
        var duplicates = 0
        var skipped = 0
        var animatedConverted = 0
        var videoConverted = 0
        var staticFallback = 0
        var downloadFailed = missingInJson
        var replaced = 0
        var videoTruncated = 0
        var totalBytes = 0L
        // Hash -> (file, kind) đã ghi manifest trong lượt này:
        // trùng nội dung vị trí sau trỏ cùng file, đủ vị trí.
        val seenByHash = HashMap<String, Pair<String, String>>()
        val newManifest = ArrayList<ManifestEntry>()
        val presentUids = HashSet<String>()
        // Xóa file cũ hoãn tới cuối lượt (xem doc đầu file):
        // trong lượt chỉ xếp hàng đợi, cuối lượt đối chiếu
        // manifest cuối mới xóa thật + đếm replaced.
        val pendingDeletes = LinkedHashSet<String>()
        // Nội dung cũ của file dùng chung bị ghi đè trong
        // lượt, khóa theo hash: cuối lượt mục nào còn trỏ
        // nội dung đó được trả file dưới tên riêng của nó.
        val rescuedBySha = HashMap<String, ByteArray>()

        // Tải + đổi song song 3 luồng theo lô 12 (bộ nhớ có
        // trần), lưu tuần tự trong lô đúng thứ tự bộ để
        // khử trùng/manifest xác định.
        val executor = Executors.newFixedThreadPool(3)
        try {
        for (batchStart in stickers.indices step 12) {
            val batch = stickers.subList(
                batchStart,
                minOf(batchStart + 12, stickers.size),
            )
            val futures = batch.map { sticker ->
                executor.submit<Prepared?> {
                    prepareSticker(
                        context, sticker, hasLegacyImp,
                    )
                }
            }
            for ((offset, sticker) in batch.withIndex()) {
            val done = batchStart + offset
            presentUids.add(sticker.uniqueId)
            val prepared = try {
                futures[offset].get()
            } catch (e: Exception) {
                null
            }
            // Giữ mục manifest cũ (vị trí MỚI, file/kind cũ)
            // khi lượt này không ghi được bản mới: panel vẫn
            // đúng thứ tự bộ hiện tại, lần sau bổ sung tiếp.
            fun keepOldManifest() {
                oldByUid[sticker.uniqueId]?.let { old ->
                    if (File(dir, old.fileName).isFile) {
                        newManifest.add(
                            old.copy(index = sticker.index),
                        )
                        seenByHash[old.sha256] =
                            old.fileName to old.kind
                    }
                }
            }
            if (prepared == null) {
                downloadFailed++
                keepOldManifest()
                onProgress(done + 1, stickers.size, actualTitle)
                continue
            }
            totalBytes += prepared.bytes.size
            if (totalBytes > MAX_TOTAL_BYTES) {
                downloadFailed++
                keepOldManifest()
                onProgress(done + 1, stickers.size, actualTitle)
                continue
            }
            val hash = sha256Hex(prepared.bytes)
            val uidHash = sha256Hex(sticker.uniqueId).take(8)
            val fileName = TelegramStickerLogic.fileName(
                setHash, sticker.index, uidHash,
                prepared.extension,
            )
            val target = File(dir, fileName)
            val old = oldByUid[sticker.uniqueId]
            val oldFile = old?.let { File(dir, it.fileName) }
            val oldRank = old?.let {
                TelegramStickerLogic.qualityRank(it.kind)
            } ?: 0
            val newRank =
                TelegramStickerLogic.qualityRank(prepared.kind)

            var recorded = false
            fun recordManifest(
                name: String, kind: String, sha: String,
            ) {
                recorded = true
                newManifest.add(
                    ManifestEntry(
                        sticker.index, sticker.uniqueId,
                        name, kind, sha,
                    ),
                )
                seenByHash[sha] = name to kind
            }
            // Trước khi ghi đè target: nếu file đang chứa nội
            // dung khác mà mục manifest cũ/mới còn trỏ tới
            // (trùng nội dung dùng chung file, sticker kia
            // chưa xử lý hoặc đã ghi mục), giữ bản sao để cuối
            // lượt trả về tên riêng của mục đó; ghi đè thẳng
            // làm mục kia trỏ nhầm nội dung mới.
            fun captureRescue() {
                if (!target.isFile ||
                    target.length() !in
                    1..StickerImporter.MAX_FILE_BYTES
                ) {
                    return
                }
                val currentBytes = try {
                    target.readBytes()
                } catch (e: Exception) {
                    return
                }
                val currentSha = sha256Hex(currentBytes)
                if (currentSha == hash) return
                val referencing = (oldManifest + newManifest)
                    .filter { it.fileName == fileName }
                // Mục cũ của chính sticker này sẽ bị mục mới
                // thay, không cần cứu (tránh giữ bản sao mọi
                // file nâng cấp trong bộ nhớ). Chỉ cứu khi
                // mục khác còn trỏ file này: mục đã ghi trong
                // lượt này, hoặc mục cũ của sticker khác chưa
                // xử lý (tải lỗi/fallback sẽ giữ mục đó).
                val needed = referencing.any { entry ->
                    newManifest.any { it === entry } ||
                        entry.uniqueId != sticker.uniqueId
                }
                if (!needed) return
                rescuedBySha[currentSha] = currentBytes
                for (entry in referencing) {
                    if (entry.sha256 != hash) {
                        rescuedBySha[entry.sha256] =
                            currentBytes
                    }
                }
            }
            fun writeTarget(): Boolean {
                captureRescue()
                val wrote =
                    writeAtomically(target, prepared.bytes)
                if (wrote) {
                    // File vừa đổi nội dung: bỏ ánh xạ hash
                    // cũ trỏ tên này để sticker trùng nội
                    // dung cũ xử lý sau không khớp nhầm file
                    // mới, mà tự ghi bản riêng của nó.
                    existingByHash.entries.removeIf {
                        it.value.name == fileName &&
                            it.key != hash
                    }
                }
                return wrote
            }

            when {
                // Trùng nội dung trong chính bộ này: một file
                // trên đĩa, manifest mục này trỏ cùng file của
                // vị trí trước, panel hiện đủ vị trí không lỗ.
                hash in seenByHash -> {
                    duplicates++
                    val (firstName, firstKind) =
                        seenByHash.getValue(hash)
                    recordManifest(
                        firstName,
                        if (newRank >
                            TelegramStickerLogic
                                .qualityRank(firstKind)
                        ) {
                            prepared.kind
                        } else {
                            firstKind
                        },
                        hash,
                    )
                }
                // Đã có đúng file này (nhập lại cùng bộ):
                // không ghi lại, giữ nguyên thứ tự/mtime.
                target.isFile &&
                    existingByHash[hash]?.name == fileName -> {
                    duplicates++
                    recordManifest(fileName, prepared.kind, hash)
                }
                // Bản cũ cùng sticker tốt hơn bản mới tải
                // được (vd lần này đổi GIF lỗi ra thumbnail,
                // lần trước đã có GIF): giữ bản cũ.
                old != null && oldFile != null &&
                    oldFile.isFile && oldRank > newRank -> {
                    duplicates++
                    recordManifest(old.fileName, old.kind, old.sha256)
                }
                // Nội dung đã có dưới tên khác do importer
                // quản lý: tg_ cùng bộ (đổi vị trí/trùng nội
                // dung vị trí khác) thì manifest trỏ file đó,
                // rename theo vị trí mới ở cuối lượt; imp_* cũ
                // chuyển về tên tg_. File tên lạ của user hoặc
                // tg_ bộ khác KHÔNG vào manifest (tránh bị dọn
                // xóa lần sau / xóa nhầm của bộ khác): rơi
                // xuống nhánh ghi bản tg_ riêng ở dưới.
                existingByHash[hash] != null &&
                    existingByHash[hash]?.name != fileName &&
                    (TelegramStickerLogic.isManagedFileName(
                        existingByHash.getValue(hash).name,
                        setHash,
                    ) || existingByHash.getValue(hash).name
                        .startsWith("imp_")) -> {
                    val existing = existingByHash.getValue(hash)
                    if (existing.name.startsWith("imp_")) {
                        if (writeTarget()) {
                            // Hoãn xóa imp_* tới cuối lượt.
                            pendingDeletes.add(existing.name)
                            existingByHash[hash] = target
                            imported++
                            recordManifest(
                                fileName, prepared.kind, hash,
                            )
                            countKind(prepared) {
                                animatedConverted++
                                if (prepared.videoConverted) {
                                    videoConverted++
                                }
                            }
                            if (prepared.kind ==
                                "static-fallback"
                            ) {
                                staticFallback++
                            }
                        } else {
                            skipped++
                            downloadFailed++
                        }
                    } else {
                        duplicates++
                        recordManifest(
                            existing.name, prepared.kind, hash,
                        )
                    }
                }
                writeTarget() -> {
                    imported++
                    existingByHash[hash] = target
                    recordManifest(fileName, prepared.kind, hash)
                    if (prepared.kind == "animated-gif") {
                        animatedConverted++
                        if (prepared.videoConverted) {
                            videoConverted++
                        }
                    }
                    if (prepared.kind == "static-fallback") {
                        staticFallback++
                    }
                    // Bản cũ cùng sticker khác tên/định dạng
                    // (thumbnail tĩnh -> GIF): xếp hàng đợi dọn
                    // bản kém, chỉ file tg_ đúng bộ này. KHÔNG
                    // xóa ngay: sticker trùng nội dung dùng
                    // chung file này có thể chưa xử lý, tải lỗi
                    // thì manifest cuối vẫn trỏ file này.
                    if (old != null && oldFile != null &&
                        oldFile.name != fileName && oldFile.isFile &&
                        TelegramStickerLogic.isManagedFileName(
                            oldFile.name, setHash,
                        )
                    ) {
                        pendingDeletes.add(oldFile.name)
                    }
                }
                else -> {
                    skipped++
                    downloadFailed++
                }
            }
            if (recorded && prepared.videoTruncated) {
                videoTruncated++
            }
            // Legacy imp_* dọn MỖI lần nhập còn khớp, mọi
            // dạng thành công (GIF convert, animated-
            // original, tĩnh, fallback): file imp_* trùng
            // hash thumbnail hoặc trùng nội dung bản mới là
            // bản cũ của chính sticker này, bất kể manifest
            // đã có từ lần fallback trước hay chưa. Xếp hàng
            // đợi hoãn xóa cuối lượt như mọi file cũ; chỉ
            // imp_* mới vào hàng đợi.
            if (recorded &&
                TelegramStickerLogic.legacyCleanupOnSuccess(
                    prepared.kind,
                )
            ) {
                val legacyHashes = listOfNotNull(
                    prepared.previewHash, hash,
                ).distinct()
                for (legacyHash in legacyHashes) {
                    val legacy = legacyByHash[legacyHash]
                        ?: continue
                    if (!legacy.name.startsWith("imp_")) {
                        continue
                    }
                    pendingDeletes.add(legacy.name)
                    if (existingByHash[legacyHash]?.name ==
                        legacy.name
                    ) {
                        existingByHash.remove(legacyHash)
                    }
                }
            }
            onProgress(done + 1, stickers.size, actualTitle)
            }
        }
        } finally {
            executor.shutdown()
        }

        // Sticker đã bị gỡ khỏi bộ Telegram: xếp hàng đợi
        // dọn file tg_ đúng bộ này, không đụng file
        // user/bộ khác; còn mục manifest cuối trỏ tới
        // (trùng nội dung vị trí còn lại dùng chung file)
        // thì bước xóa hoãn dưới đây tự giữ lại.
        for (old in oldManifest) {
            if (old.uniqueId !in presentUids &&
                TelegramStickerLogic.isManagedFileName(
                    old.fileName, setHash,
                )
            ) {
                pendingDeletes.add(old.fileName)
            }
        }
        // Trả nội dung dùng chung bị ghi đè trong lượt về
        // tên riêng của mục còn trỏ nội dung đó (vd A/B
        // chung file F, A ghi đè bản mới, B tải lỗi giữ
        // mục cũ): ghi bản sao đã cứu dưới tên chuẩn của
        // B và sửa mục manifest của B, không để B hiện
        // nhầm nội dung của A.
        if (rescuedBySha.isNotEmpty()) {
            for (i in newManifest.indices) {
                val entry = newManifest[i]
                val rescued = rescuedBySha[entry.sha256]
                    ?: continue
                val current = File(dir, entry.fileName)
                val currentSha = if (current.isFile) {
                    try {
                        sha256Hex(current.readBytes())
                    } catch (e: Exception) {
                        null
                    }
                } else {
                    null
                }
                if (currentSha == entry.sha256) continue
                val canonical = TelegramStickerLogic.fileName(
                    setHash, entry.index,
                    sha256Hex(entry.uniqueId).take(8),
                    entry.fileName.substringAfterLast('.'),
                )
                if (canonical == entry.fileName) continue
                val conflict = newManifest.any {
                    it.fileName == canonical &&
                        it.sha256 != entry.sha256
                }
                if (!conflict && writeAtomically(
                        File(dir, canonical), rescued,
                    )
                ) {
                    newManifest[i] =
                        entry.copy(fileName = canonical)
                    pendingDeletes.remove(canonical)
                }
            }
        }
        // Xóa hoãn cuối lượt: chỉ xóa file cũ mà manifest
        // cuối không còn mục nào trỏ tới, và chỉ file
        // importer quản lý (tg_ đúng bộ này hoặc imp_*).
        // Chạy trước rename để tên đích mồ côi được giải
        // phóng; file còn được trỏ tới thì rename theo
        // vị trí mới ở bước sau như thường.
        val referencedFinal =
            newManifest.map { it.fileName }.toSet()
        for (name in TelegramStickerLogic.deferredDeletes(
            pendingDeletes, referencedFinal,
        )) {
            val managed =
                TelegramStickerLogic.isManagedFileName(
                    name, setHash,
                ) || name.startsWith("imp_")
            if (managed && File(dir, name).delete()) {
                replaced++
            }
        }
        // Đổi tên file theo vị trí mới (bộ đổi thứ tự): kế
        // hoạch thuần chống va chạm + rename hai pha qua tên
        // tạm (hoán đổi A<->B không ghi đè nhau). Rename lỗi
        // từng file thì giữ tên cũ, panel vẫn đúng nhờ
        // manifest; manifest ghi tên cuối thật sự đạt được.
        val renamePlan = TelegramStickerLogic.planRenames(
            setHash,
            newManifest.map {
                TelegramStickerLogic.ManifestRef(
                    setHash, it.index, it.fileName,
                )
            },
            dir.listFiles()?.map { it.name }?.toSet()
                ?: emptySet(),
        )
        for (name in renamePlan.deleteFirst) {
            // planRenames chỉ liệt kê tg_ cùng bộ mồ côi.
            if (File(dir, name).delete()) replaced++
        }
        val renamedTo = HashMap<String, String>()
        if (renamePlan.renames.isNotEmpty()) {
            val staged = ArrayList<Triple<String, File, String>>()
            for ((i, rename) in renamePlan.renames.withIndex()) {
                val (from, to) = rename
                var tmp = File(dir, ".tg-rename-$i.tmp")
                var suffix = 0
                while (tmp.exists()) {
                    tmp = File(dir, ".tg-rename-$i-${suffix++}.tmp")
                }
                if (File(dir, from).renameTo(tmp)) {
                    staged.add(Triple(from, tmp, to))
                }
            }
            for ((from, tmp, to) in staged) {
                if (tmp.renameTo(File(dir, to))) {
                    renamedTo[from] = to
                } else {
                    // Trả về tên cũ nếu còn trống, manifest
                    // giữ tên cũ, panel sắp theo manifest.
                    tmp.renameTo(File(dir, from))
                }
            }
        }
        val finalManifest = newManifest.map { entry ->
            val finalName = renamedTo[entry.fileName]
            if (finalName != null) {
                entry.copy(fileName = finalName)
            } else {
                entry
            }
        }
        if (finalManifest.isNotEmpty()) {
            writeManifest(
                manifestFile, setName, actualTitle, finalManifest,
            )
        }
        // Không để lại nhóm rỗng do nhập hỏng (nhóm vừa tạo
        // mà không có sticker nào); nhóm cũ không bị đụng.
        if (imported == 0 && duplicates == 0 && group.createdNew) {
            val files = dir.listFiles()?.toList() ?: emptyList()
            val hasStickers = files.any {
                it.isFile && it.length() > 0 &&
                    it.extension.lowercase() in
                    setOf("png", "webp", "gif", "jpg", "jpeg")
            }
            if (!hasStickers) {
                files.forEach { it.delete() }
                dir.delete()
            }
        }
        return Result(
            setName = setName,
            title = actualTitle,
            total = total,
            imported = imported,
            duplicates = duplicates,
            skipped = skipped,
            animatedConverted = animatedConverted,
            videoConverted = videoConverted,
            staticFallback = staticFallback,
            downloadFailed = downloadFailed,
            replaced = replaced,
            videoTruncated = videoTruncated,
            failure = if (imported == 0 && duplicates == 0) {
                Failure.EMPTY
            } else {
                null
            },
        )
    }

    private inline fun countKind(
        prepared: Prepared,
        animated: () -> Unit,
    ) {
        if (prepared.kind == "animated-gif") animated()
    }

    /**
     * Tải file GỐC của 1 sticker và chuẩn hoá theo loại thật.
     * null = tải/đổi thất bại hẳn (kể cả thumbnail dự phòng).
     */
    private fun prepareSticker(
        context: Context,
        sticker: RemoteSticker,
        hasLegacyImp: Boolean,
    ): Prepared? {
        // Thumbnail tải lười một lần: dùng để biết sticker
        // video đục hay trong suốt, dự phòng tĩnh khi đổi
        // lỗi, và nhận diện bản tĩnh cũ khi nhập lại.
        var previewBytes: ByteArray? = null
        var previewTried = false
        fun preview(): ByteArray? {
            if (!previewTried) {
                previewTried = true
                previewBytes = downloadWithRetry(sticker.preview)
            }
            return previewBytes
        }
        // Mọi dạng thành công đều mang hash thumbnail khi
        // nhóm còn legacy imp_* để dọn bản cũ khớp
        // thumbnail, không riêng GIF convert (trước đây
        // animated-original/tĩnh previewHash=null nên
        // imp_* sót mãi). Không còn imp_* thì không tải
        // thumbnail thừa.
        fun withPreview(prepared: Prepared?): Prepared? {
            if (prepared == null || !hasLegacyImp ||
                prepared.previewHash != null
            ) {
                return prepared
            }
            val thumb = preview() ?: return prepared
            return prepared.copy(
                previewHash = sha256Hex(thumb),
            )
        }
        fun fallback(): Prepared? {
            val bytes = preview() ?: return null
            return withPreview(
                normalizeStatic(bytes, fallback = true),
            )
        }
        val bytes = downloadWithRetry(sticker.download)
        if (bytes != null) {
            when (val kind = TelegramStickerLogic.classify(bytes)) {
                TelegramStickerLogic.SourceKind.TGS -> {
                    val gif = TgsToGif.convert(bytes)
                    if (gif != null && isAnimatedGif(gif)) {
                        // Chỉ khi nhóm còn imp_* mới tải
                        // thumbnail kèm để dọn bản tĩnh cũ mỗi
                        // lần nhập, tránh thêm request thừa.
                        val thumb = if (hasLegacyImp) {
                            preview()
                        } else {
                            null
                        }
                        return Prepared(
                            gif, "gif", "animated-gif",
                            previewHash = thumb?.let {
                                sha256Hex(it)
                            },
                        )
                    }
                    return fallback()
                }
                TelegramStickerLogic.SourceKind.WEBM -> {
                    val thumb = preview()
                    // Thumbnail đục toàn khung = video không
                    // alpha (meme full-bleed): cấm tách nền.
                    // Không tải được thumbnail thì mặc định
                    // tách nền đen như sticker alpha thường.
                    // Thumbnail không phải ảnh (bộ thiếu
                    // thumbnail, preview trả chính file .webm
                    // như Webp_25CAT #88) thì không kết luận
                    // đục: mặc định tách nền.
                    val removeBackground = thumb == null ||
                        hasTransparency(thumb) != false
                    val converted = WebmToGif.convert(
                        context, bytes, removeBackground,
                    )
                    if (converted != null &&
                        isAnimatedGif(converted.bytes)
                    ) {
                        return Prepared(
                            converted.bytes, "gif", "animated-gif",
                            videoConverted = true,
                            videoTruncated = converted.truncated,
                            previewHash = thumb?.let {
                                sha256Hex(it)
                            },
                        )
                    }
                    return fallback()
                }
                TelegramStickerLogic.SourceKind.ANIMATED_GIF,
                TelegramStickerLogic.SourceKind.ANIMATED_WEBP -> {
                    val ext = StickerImporter.validateImage(bytes)
                    val dims = AnimatedImage.dimensions(bytes)
                    if (ext != null && dims != null) {
                        if (TelegramStickerLogic
                                .animatedOriginalWithinCap(
                                    bytes.size,
                                    dims.first, dims.second,
                                )
                        ) {
                            return withPreview(
                                Prepared(
                                    bytes, ext,
                                    "animated-original",
                                ),
                            )
                        }
                        // Vượt trần panel 256px/800k: chuẩn
                        // hoá qua đường convert như .tgs/
                        // .webm, không giữ byte gốc âm thầm.
                        val gif = if (
                            kind == TelegramStickerLogic
                                .SourceKind.ANIMATED_GIF
                        ) {
                            AnimatedGifResizer.resize(
                                bytes,
                                TelegramStickerLogic
                                    .ANIMATED_MAX_PX,
                                TelegramStickerLogic
                                    .ANIMATED_MAX_BYTES,
                            )?.bytes
                        } else {
                            animatedWebPToGif(bytes)
                        }
                        if (gif != null &&
                            gif.size <= TelegramStickerLogic
                                .ANIMATED_MAX_BYTES &&
                            isAnimatedGif(gif)
                        ) {
                            return withPreview(
                                Prepared(
                                    gif, "gif",
                                    "animated-original",
                                ),
                            )
                        }
                    }
                    // Chuẩn hoá không được: fallback tĩnh
                    // đếm riêng, không lưu bản vượt trần.
                    return fallback()
                }
                TelegramStickerLogic.SourceKind.STATIC_WEBP,
                TelegramStickerLogic.SourceKind.STATIC_PNG,
                TelegramStickerLogic.SourceKind.STATIC_JPG -> {
                    normalizeStatic(bytes, fallback = false)
                        ?.let { return withPreview(it) }
                    return fallback()
                }
                TelegramStickerLogic.SourceKind.UNKNOWN ->
                    return fallback()
            }
        }
        // Tải gốc thất bại: thumbnail vẫn hơn thiếu hẳn,
        // đếm là dự phòng tĩnh và nhập lại sẽ thay bản tốt.
        return fallback()
    }

    /**
     * WebP động vượt trần panel -> GIF <=256px/800k: tách
     * frame bằng [AnimatedToGif], composite đúng offset/
     * disposal/blend lên canvas đã thu về trần (như đường
     * gửi WebP động -> GIF compact của Service, nhưng đích
     * 256 của panel thay vì 240), lấy mẫu đều tối đa 64
     * frame giữ tổng delay, encode bằng
     * [AnimatedGifResizer.encodeFrames] ép trần byte.
     * null khi parse/decode/encode lỗi hoặc vẫn vượt trần
     * để nơi gọi fallback tĩnh đếm riêng.
     */
    private fun animatedWebPToGif(bytes: ByteArray): ByteArray? {
        val animation = AnimatedToGif.extract(bytes, "image/webp")
            ?: return null
        val maxPx = TelegramStickerLogic.ANIMATED_MAX_PX
        val scale = minOf(
            1.0,
            maxPx.toDouble() /
                maxOf(animation.width, animation.height),
        )
        val outW = maxOf(
            1, Math.round(animation.width * scale).toInt(),
        )
        val outH = maxOf(
            1, Math.round(animation.height * scale).toInt(),
        )
        fun scaledRect(
            x: Int, y: Int, w: Int, h: Int,
        ): RectF = RectF(
            (x * scale).toFloat(), (y * scale).toFloat(),
            ((x + w) * scale).toFloat(),
            ((y + h) * scale).toFloat(),
        )
        val stride = maxOf(1, (animation.frames.size + 63) / 64)
        var canvas: Bitmap? = null
        var snapshot: Bitmap? = null
        return try {
            val canvasBitmap = Bitmap.createBitmap(
                outW, outH, Bitmap.Config.ARGB_8888,
            )
            canvas = canvasBitmap
            val canvas2d = Canvas(canvasBitmap)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            val clearPaint = Paint().apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
            }
            val frames =
                ArrayList<AnimatedGifResizer.FrameInput>()
            var previous: AnimatedToGif.Frame? = null
            for ((index, frame) in animation.frames.withIndex()) {
                val prev = previous
                if (prev != null) {
                    when (prev.disposeOp) {
                        1 -> canvas2d.drawRect(
                            scaledRect(
                                prev.x, prev.y,
                                prev.width, prev.height,
                            ),
                            clearPaint,
                        )
                        2 -> snapshot?.let { snap ->
                            canvas2d.drawBitmap(
                                snap, 0f, 0f,
                                Paint().apply {
                                    xfermode = PorterDuffXfermode(
                                        PorterDuff.Mode.SRC,
                                    )
                                },
                            )
                        }
                    }
                }
                if (frame.disposeOp == 2) {
                    snapshot?.recycle()
                    snapshot = canvasBitmap.copy(
                        Bitmap.Config.ARGB_8888, false,
                    )
                }
                val bitmap = BitmapFactory.decodeByteArray(
                    frame.imageBytes, 0, frame.imageBytes.size,
                ) ?: return null
                try {
                    if (frame.blendOp == 0) {
                        canvas2d.drawRect(
                            scaledRect(
                                frame.x, frame.y,
                                frame.width, frame.height,
                            ),
                            clearPaint,
                        )
                    }
                    canvas2d.drawBitmap(
                        bitmap, null,
                        scaledRect(
                            frame.x, frame.y,
                            frame.width, frame.height,
                        ),
                        paint,
                    )
                } finally {
                    bitmap.recycle()
                }
                if (index % stride == 0) {
                    val pixels = IntArray(outW * outH)
                    canvasBitmap.getPixels(
                        pixels, 0, outW, 0, 0, outW, outH,
                    )
                    var delay = 0
                    for (j in index until minOf(
                        animation.frames.size, index + stride,
                    )) {
                        delay += animation.frames[j].delayMs
                    }
                    frames.add(
                        AnimatedGifResizer.FrameInput(
                            pixels, delay,
                        ),
                    )
                }
                previous = frame
            }
            if (frames.size < 2) return null
            AnimatedGifResizer.encodeFrames(
                frames, outW, outH,
                targetMaxPx = maxPx,
                maxOutputBytes = TelegramStickerLogic
                    .ANIMATED_MAX_BYTES,
            )?.bytes
        } catch (e: Throwable) {
            null
        } finally {
            canvas?.recycle()
            snapshot?.recycle()
        }
    }

    /**
     * Ảnh có pixel trong suốt đáng kể không (lấy mẫu lưới).
     * null = không phải ảnh decode được, nơi gọi tự quyết.
     */
    private fun hasTransparency(bytes: ByteArray): Boolean? {
        val bitmap = try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (e: Throwable) {
            null
        } ?: return null
        return try {
            if (!bitmap.hasAlpha()) {
                false
            } else {
                var transparent = 0
                var sampled = 0
                val stepX = maxOf(1, bitmap.width / 64)
                val stepY = maxOf(1, bitmap.height / 64)
                var y = 0
                while (y < bitmap.height) {
                    var x = 0
                    while (x < bitmap.width) {
                        sampled++
                        if (bitmap.getPixel(x, y) ushr 24 < 128) {
                            transparent++
                        }
                        x += stepX
                    }
                    y += stepY
                }
                sampled > 0 &&
                    transparent.toDouble() / sampled > 0.01
            }
        } catch (e: Throwable) {
            null
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Chuẩn hoá sticker tĩnh: trong chuẩn 384..512 giữ byte
     * gốc; ngoài chuẩn decode + scale giữ tỉ lệ (lọc mịn)
     * + PNG giữ alpha. File hỏng/không decode được trả null.
     */
    private fun normalizeStatic(
        bytes: ByteArray,
        fallback: Boolean,
    ): Prepared? {
        val ext = StickerImporter.validateImage(bytes)
            ?: return null
        val dims = AnimatedImage.dimensions(bytes) ?: return null
        val target = TelegramStickerLogic.staticTargetSize(
            dims.first, dims.second,
        )
        val kind = if (fallback) {
            "static-fallback"
        } else if (target == null) {
            "static-original"
        } else {
            "static-normalized"
        }
        if (target == null) return Prepared(bytes, ext, kind)
        val bitmap = try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (e: Throwable) {
            null
        } ?: return null
        return try {
            val scaled = Bitmap.createBitmap(
                target.first, target.second,
                Bitmap.Config.ARGB_8888,
            )
            try {
                val canvas = Canvas(scaled)
                val paint = Paint(
                    Paint.ANTI_ALIAS_FLAG or
                        Paint.FILTER_BITMAP_FLAG,
                )
                canvas.drawBitmap(
                    bitmap, null,
                    Rect(0, 0, target.first, target.second),
                    paint,
                )
                val out = ByteArrayOutputStream()
                if (!scaled.compress(
                        Bitmap.CompressFormat.PNG, 100, out,
                    )
                ) {
                    return null
                }
                val png = out.toByteArray()
                if (StickerImporter.validateImage(png) != "png") {
                    null
                } else {
                    Prepared(png, "png", kind)
                }
            } finally {
                scaled.recycle()
            }
        } catch (e: Throwable) {
            null
        } finally {
            bitmap.recycle()
        }
    }

    /** GIF đầu ra phải động thật (>= 2 frame) mới nhận. */
    private fun isAnimatedGif(bytes: ByteArray): Boolean {
        if (StickerImporter.validateImage(bytes) != "gif") {
            return false
        }
        val info = AnimatedImage.gifInfo(bytes) ?: return false
        return info.animated &&
            maxOf(info.width, info.height) in
            1..TelegramStickerLogic.ANIMATED_MAX_PX
    }

    private fun readManifest(
        file: File,
        setHash: String,
    ): List<ManifestEntry> {
        if (!file.isFile) return emptyList()
        return try {
            val array = JSONObject(file.readText())
                .optJSONArray("stickers") ?: return emptyList()
            (0 until array.length()).mapNotNull { i ->
                val item = array.optJSONObject(i)
                    ?: return@mapNotNull null
                val name = item.optString("file")
                // Chỉ nhận file tg_ thuộc đúng bộ này: manifest
                // cũ từng nhiễm tên file riêng của user (trùng
                // nội dung) thì bỏ mục đó, file user không vào
                // vòng quản lý/xóa; tên có đường dẫn cũng loại.
                if (!TelegramStickerLogic.isManagedFileName(
                        name, setHash,
                    )
                ) {
                    return@mapNotNull null
                }
                ManifestEntry(
                    index = item.optInt("index"),
                    uniqueId = item.optString("uid"),
                    fileName = name,
                    kind = item.optString("kind"),
                    sha256 = item.optString("sha256"),
                )
            }.filter { it.uniqueId.isNotBlank() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun writeManifest(
        file: File,
        setName: String,
        title: String,
        entries: List<ManifestEntry>,
    ) {
        try {
            val array = JSONArray()
            for (entry in entries.sortedBy { it.index }) {
                array.put(
                    JSONObject()
                        .put("index", entry.index)
                        .put("uid", entry.uniqueId)
                        .put("file", entry.fileName)
                        .put("kind", entry.kind)
                        .put("sha256", entry.sha256),
                )
            }
            val root = JSONObject()
                .put("setName", setName)
                .put("title", title)
                .put("updatedAt", System.currentTimeMillis())
                .put("stickers", array)
            writeAtomically(
                file, root.toString().toByteArray(Charsets.UTF_8),
            )
        } catch (e: Exception) {
            // Manifest ghi lỗi không làm hỏng sticker đã nhập;
            // nhập lại sau sẽ khử trùng theo hash nội dung.
        }
    }

    /** Ghi file tạm rồi đổi tên: không để file dở trong panel. */
    private fun writeAtomically(file: File, bytes: ByteArray): Boolean {
        val temp = File(file.parentFile, file.name + ".tmp")
        return try {
            temp.writeBytes(bytes)
            if (file.exists()) file.delete()
            if (temp.renameTo(file)) {
                true
            } else {
                temp.copyTo(file, overwrite = true)
                temp.delete()
                file.length() == bytes.size.toLong()
            }
        } catch (e: Exception) {
            temp.delete()
            false
        }
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private fun sha256Hex(text: String): String =
        sha256Hex(text.toByteArray(Charsets.UTF_8))

    private fun downloadWithRetry(path: String): ByteArray? {
        if (path.isBlank()) return null
        val url = resolveApiUrl(path) ?: return null
        for (attempt in 0 until 3) {
            try {
                return httpGetBytes(url)
            } catch (e: Exception) {
                if (attempt < 2) {
                    // Bị giới hạn (403/429) chờ lâu hơn lỗi mạng
                    // thường; máy chủ thứ ba chậm nên không dồn.
                    val waitMs = if (
                        e is HttpStatusException &&
                        (e.code == 403 || e.code == 429)
                    ) {
                        2_500L * (attempt + 1)
                    } else {
                        800L * (attempt + 1)
                    }
                    try {
                        Thread.sleep(waitMs)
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
