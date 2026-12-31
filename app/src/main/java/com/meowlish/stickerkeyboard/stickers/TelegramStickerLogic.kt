package com.meowlish.stickerkeyboard.stickers

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Logic thuần chuẩn hoá import Telegram (v7.7), tách khỏi
 * Android để harness test độc lập được.
 *
 * Bài học đo thật 01/01/2027 trên hai bộ user báo:
 * - MemePhuc: 120/120 tĩnh WebP 512x512 alpha gốc — file gốc
 *   đúng, lỗi nằm ở thứ tự panel (mtime giảm dần đảo ngược
 *   bộ) và thiếu file khi tải lỗi không bổ sung đúng vị trí.
 * - Webp_25CAT: 72/117 video .webm + 44/117 động .tgs +
 *   1 tĩnh. Đường cũ bỏ file gốc video, nhập ảnh thumbnail
 *   tĩnh 320px (động .tgs lỗi thì thumbnail 128px) nên phần
 *   lớn bộ sai định dạng: mất chuyển động, nhỏ, có khi đục
 *   nền. Chuẩn hoá mới: luôn tải file GỐC, phân loại theo
 *   magic bytes (không tin cờ isAnimated/isVideo một mình),
 *   video/động đổi GIF giữ chuyển động, tĩnh giữ alpha +
 *   tỉ lệ, không cắt/méo, cạnh dài chuẩn gửi 384..512.
 */
object TelegramStickerLogic {

    /** Cạnh dài tối thiểu của sticker tĩnh đã chuẩn hoá. */
    const val STATIC_MIN_PX = 384

    /** Cạnh dài tối đa của sticker tĩnh (chuẩn Telegram/app). */
    const val STATIC_MAX_PX = 512

    /** Cạnh dài GIF động nhập vào (đường gửi thu tiếp 240). */
    const val ANIMATED_MAX_PX = 256

    /**
     * Trần byte sticker động lưu vào panel, khớp
     * AnimatedGifResizer.MAX_OUTPUT_BYTES của đường convert
     * .tgs/.webm. GIF/WebP động gốc vượt trần này (hoặc cạnh
     * dài vượt [ANIMATED_MAX_PX]) không được giữ byte gốc
     * âm thầm: phải chuẩn hoá qua đường convert, không được
     * thì fallback tĩnh đếm riêng (tester v7.7 vòng 2).
     */
    const val ANIMATED_MAX_BYTES = 800_000

    /** GIF/WebP động gốc có trong trần panel không. */
    fun animatedOriginalWithinCap(
        byteSize: Int,
        width: Int,
        height: Int,
    ): Boolean =
        byteSize in 1..ANIMATED_MAX_BYTES &&
            width > 0 && height > 0 &&
            max(width, height) <= ANIMATED_MAX_PX

    /**
     * Mọi dạng kết quả nhập thành công đều dọn legacy imp_*
     * khớp thumbnail/nội dung, không riêng GIF convert:
     * animated-original và tĩnh trước đây previewHash=null
     * nên imp_* cũ còn sót mãi (tester v7.7 vòng 2).
     */
    fun legacyCleanupOnSuccess(kind: String): Boolean =
        kind in setOf(
            "animated-gif", "animated-original",
            "static-original", "static-normalized",
            "static-fallback",
        )

    /**
     * Xóa file cũ hoãn tới cuối lượt nhập: chỉ xóa tên còn
     * trong hàng đợi mà manifest cuối không còn mục nào trỏ
     * tới. Trùng nội dung A/B dùng chung file F, A nâng cấp
     * GIF xếp F vào hàng đợi, B tải lỗi/fallback giữ mục cũ
     * trỏ F thì F phải sống; xóa ngay giữa lượt làm manifest
     * trỏ file đã xóa (tester v7.7 vòng 2).
     */
    fun deferredDeletes(
        pending: Collection<String>,
        referenced: Collection<String>,
    ): List<String> {
        val keep = referenced.toSet()
        return pending.distinct().filter { it !in keep }
    }

    /** Loại file gốc nhận diện theo magic bytes. */
    enum class SourceKind {
        STATIC_WEBP, STATIC_PNG, STATIC_JPG, ANIMATED_GIF,
        ANIMATED_WEBP, TGS, WEBM, UNKNOWN,
    }

    /** Phân loại file tải về theo nội dung thật. */
    fun classify(bytes: ByteArray): SourceKind {
        if (bytes.size < 12) return SourceKind.UNKNOWN
        fun u8(i: Int): Int = bytes[i].toInt() and 0xFF
        fun ascii(from: Int, len: Int): String =
            String(bytes, from, len, Charsets.US_ASCII)
        return when {
            // .tgs = gzip chứa Lottie JSON.
            u8(0) == 0x1F && u8(1) == 0x8B -> SourceKind.TGS
            // .webm = EBML header 1A 45 DF A3.
            u8(0) == 0x1A && u8(1) == 0x45 &&
                u8(2) == 0xDF && u8(3) == 0xA3 -> SourceKind.WEBM
            ascii(0, 4) == "RIFF" && ascii(8, 4) == "WEBP" ->
                if (isAnimatedWebP(bytes)) {
                    SourceKind.ANIMATED_WEBP
                } else {
                    SourceKind.STATIC_WEBP
                }
            u8(0) == 0x89 && ascii(1, 3) == "PNG" ->
                SourceKind.STATIC_PNG
            u8(0) == 0xFF && u8(1) == 0xD8 && u8(2) == 0xFF ->
                SourceKind.STATIC_JPG
            ascii(0, 4) == "GIF8" -> SourceKind.ANIMATED_GIF
            else -> SourceKind.UNKNOWN
        }
    }

    /** WebP động: VP8X có cờ animation (bit 0x02) hoặc ANMF. */
    private fun isAnimatedWebP(bytes: ByteArray): Boolean {
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val type = String(bytes, pos, 4, Charsets.US_ASCII)
            val len = (bytes[pos + 4].toInt() and 0xFF) or
                ((bytes[pos + 5].toInt() and 0xFF) shl 8) or
                ((bytes[pos + 6].toInt() and 0xFF) shl 16) or
                ((bytes[pos + 7].toInt() and 0xFF) shl 24)
            if (len < 0 || pos + 8 + len > bytes.size) return false
            when (type) {
                "ANMF", "ANIM" -> return true
                "VP8X" -> {
                    if (len >= 1 &&
                        bytes[pos + 8].toInt() and 0x02 != 0
                    ) {
                        return true
                    }
                }
                "VP8 ", "VP8L" -> return false
            }
            pos += 8 + len + (len and 1)
        }
        return false
    }

    /**
     * Kích thước tĩnh đích: giữ nguyên tỉ lệ (không méo/cắt),
     * cạnh dài đưa về [STATIC_MIN_PX]..[STATIC_MAX_PX].
     * Trả null khi đã trong chuẩn (giữ byte gốc, không
     * re-encode làm mất alpha/chất lượng).
     */
    fun staticTargetSize(width: Int, height: Int): Pair<Int, Int>? {
        if (width <= 0 || height <= 0) return null
        val longSide = max(width, height)
        if (longSide in STATIC_MIN_PX..STATIC_MAX_PX) return null
        val target = if (longSide < STATIC_MIN_PX) {
            STATIC_MIN_PX
        } else {
            STATIC_MAX_PX
        }
        val scale = target.toDouble() / longSide
        return max(1, (width * scale).roundToInt()) to
            max(1, (height * scale).roundToInt())
    }

    /** Hạng chất lượng kết quả nhập 1 sticker (cao = tốt hơn),
     *  dùng khi nhập lại: bản tốt hơn thay bản cũ cùng sticker,
     *  bản kém hơn không ghi đè bản tốt đã có. */
    fun qualityRank(kind: String): Int = when (kind) {
        // Động giữ chuyển động / tĩnh gốc chuẩn.
        "animated-gif", "animated-original",
        "static-original" -> 3
        // Tĩnh đã chuẩn hoá kích thước (thumbnail phóng lên,
        // emoji nhỏ) — đúng dáng gửi nhưng nguồn nhỏ.
        "static-normalized" -> 2
        // Ảnh tĩnh dự phòng của sticker động/video.
        "static-fallback" -> 1
        else -> 0
    }

    /**
     * Tên file xác định theo bộ + vị trí + sticker: nhập lại
     * cùng bộ ra đúng tên cũ (bổ sung phần thiếu, thay bản
     * kém), panel sắp theo vị trí gốc của bộ Telegram thay
     * vì mtime đảo ngược. [setHash]/[uidHash] là hex ngắn do
     * nơi gọi băm (không chứa tên bộ/uid thô trong tên file).
     */
    fun fileName(
        setHash: String,
        index: Int,
        uidHash: String,
        extension: String,
    ): String = "tg_%s_%03d_%s.%s".format(
        setHash, index, uidHash, extension,
    )

    private val ORDERED_NAME = Regex(
        "^tg_([0-9a-f]{6})_(\\d{3,})_([0-9a-f]+)\\.([a-z0-9]+)$",
    )

    /**
     * Khóa sắp xếp panel cho file Telegram đã chuẩn hoá:
     * (hash bộ, vị trí trong bộ). null = file nhập thường
     * (ZIP/WhatsApp/ảnh lẻ) giữ nguyên cách sắp cũ.
     */
    fun orderKey(fileName: String): Pair<String, Int>? {
        val match = ORDERED_NAME.matchEntire(fileName.lowercase())
            ?: return null
        return match.groupValues[1] to
            (match.groupValues[2].toIntOrNull() ?: return null)
    }

    /**
     * File do importer Telegram tạo và được phép quản lý/xóa:
     * đúng mẫu tg_<hash bộ>_<vị trí>_<uid>.<đuôi>, và khi
     * [setHash] được cho thì phải thuộc đúng bộ đó. File tên
     * lạ của user (kể cả trùng nội dung sticker) không bao
     * giờ vào vòng quản lý/xóa của importer (tester v7.7:
     * file riêng trùng nội dung bị ghi manifest rồi lần nhập
     * sau bị dọn xóa).
     */
    fun isManagedFileName(
        fileName: String,
        setHash: String? = null,
    ): Boolean {
        val key = orderKey(fileName) ?: return false
        return setHash == null || key.first == setHash
    }

    /** Một mục manifest rút gọn cho panel/rename. */
    data class ManifestRef(
        val setHash: String,
        val index: Int,
        val fileName: String,
    )

    /**
     * Đọc các mục (index, file) từ JSON manifest do importer
     * ghi, không cần org.json (panel + harness thuần dùng
     * chung). Chỉ giữ mục trỏ file tg_ thuộc đúng [setHash]:
     * manifest cũ hỏng/nhiễm tên file user bị bỏ qua, file đó
     * hiện như file thường và không bị quản lý/xóa.
     */
    fun parseManifestRefs(
        setHash: String,
        json: String,
    ): List<ManifestRef> {
        val refs = ArrayList<ManifestRef>()
        val seen = HashSet<Pair<Int, String>>()
        for (obj in Regex("\\{[^{}]*\\}").findAll(json)) {
            val text = obj.value
            val index = Regex("\"index\"\\s*:\\s*(\\d+)")
                .find(text)?.groupValues?.get(1)?.toIntOrNull()
                ?: continue
            val name = Regex("\"file\"\\s*:\\s*\"([^\"]+)\"")
                .find(text)?.groupValues?.get(1) ?: continue
            if (!isManagedFileName(name, setHash)) continue
            if (seen.add(index to name)) {
                refs.add(ManifestRef(setHash, index, name))
            }
        }
        return refs.sortedBy { it.index }
    }

    /**
     * Thứ tự panel cho khối Telegram: sắp theo manifest
     * (bộ, vị trí) chứ không theo vị trí ghi trong tên file
     * — bộ đổi thứ tự rồi nhập lại, manifest mang vị trí mới
     * trong khi tên file cũ còn vị trí cũ (tester v7.7).
     * Trùng nội dung trong cùng bộ: manifest nhiều mục trỏ
     * cùng một file, panel hiện đủ từng vị trí (occurrence
     * tăng dần để nơi gọi làm id duy nhất), không để lỗ vị
     * trí và không nhân đôi file trên đĩa. File tg_ chưa có
     * manifest (nhập dở) xếp sau theo tên; file thường nơi
     * gọi tự xếp mtime như cũ.
     */
    fun panelSequence(
        fileNames: Collection<String>,
        refs: List<ManifestRef>,
    ): List<Pair<String, Int>> {
        val present = fileNames.toSet()
        val occurrence = HashMap<String, Int>()
        val out = ArrayList<Pair<String, Int>>()
        fun emit(name: String) {
            val n = occurrence.getOrDefault(name, 0)
            occurrence[name] = n + 1
            out.add(name to n)
        }
        val referenced = HashSet<String>()
        val usable = refs.filter {
            it.fileName in present &&
                isManagedFileName(it.fileName, it.setHash)
        }.distinctBy { Triple(it.setHash, it.index, it.fileName) }
            .sortedWith(
                compareBy<ManifestRef> { it.setHash }
                    .thenBy { it.index }
                    .thenBy { it.fileName },
            )
        for (ref in usable) {
            referenced.add(ref.fileName)
            emit(ref.fileName)
        }
        val unreferenced = present.filter {
            isManagedFileName(it) && it !in referenced
        }.sortedWith(
            compareBy<String> { orderKey(it)?.first ?: "" }
                .thenBy { orderKey(it)?.second ?: 0 }
                .thenBy { it },
        )
        for (name in unreferenced) emit(name)
        return out
    }

    /** Kế hoạch đổi tên file theo vị trí mới sau nhập lại. */
    data class RenamePlan(
        /** (tên cũ, tên mới) đổi hai pha qua tên tạm. */
        val renames: List<Pair<String, String>>,
        /** File tg_ cùng bộ đã mồ côi chặn tên đích, xóa trước. */
        val deleteFirst: List<String>,
        /** Tên cuối của từng file được manifest trỏ tới. */
        val finalNames: Map<String, String>,
    )

    /**
     * Lập kế hoạch rename an toàn va chạm: file tg_ cùng bộ
     * được manifest trỏ tới đổi về tên mang vị trí mới nhỏ
     * nhất của nó (trùng nội dung nhiều vị trí dùng chung một
     * file, tên theo vị trí đầu). Đích bị file mồ côi tg_
     * cùng bộ chiếm thì xóa file mồ côi trước; đích bị file
     * user/bộ khác chiếm, hoặc bị file còn ở lại chiếm, thì
     * bỏ rename file đó — panel vẫn đúng thứ tự nhờ manifest,
     * không ghi đè file ngoài quản lý. Hoán đổi vị trí hai
     * sticker (A<->B) đổi được nhờ nơi gọi rename hai pha.
     */
    fun planRenames(
        setHash: String,
        entries: List<ManifestRef>,
        existingNames: Set<String>,
    ): RenamePlan {
        val referenced = entries.map { it.fileName }.toSet()
        val minIndex = HashMap<String, Int>()
        for (entry in entries) {
            val cur = minIndex[entry.fileName]
            if (cur == null || entry.index < cur) {
                minIndex[entry.fileName] = entry.index
            }
        }
        fun candidate(name: String): String? {
            if (!isManagedFileName(name, setHash)) return null
            val match = ORDERED_NAME.matchEntire(name.lowercase())
                ?: return null
            val index = minIndex[name] ?: return null
            return fileName(
                setHash, index, match.groupValues[3],
                match.groupValues[4],
            )
        }
        val candidates = referenced.associateWith { candidate(it) }
        val renames = ArrayList<Pair<String, String>>()
        val deleteFirst = ArrayList<String>()
        val claimedTargets = HashSet<String>()
        val finalNames = HashMap<String, String>()
        for (name in referenced.sorted()) {
            val target = candidates[name]
            if (target == null || target == name) {
                finalNames[name] = name
                continue
            }
            val blocker = target in existingNames &&
                target !in referenced
            val blockerDeletable = blocker &&
                isManagedFileName(target, setHash)
            val targetStays = target in referenced &&
                candidates[target] == target
            if ((blocker && !blockerDeletable) || targetStays ||
                target in claimedTargets
            ) {
                finalNames[name] = name
                continue
            }
            if (blockerDeletable) deleteFirst.add(target)
            claimedTargets.add(target)
            renames.add(name to target)
            finalNames[name] = target
        }
        return RenamePlan(renames, deleteFirst, finalNames)
    }

    // ---- Video .webm dài / duration metadata sai (v7.7 fix) ----

    /**
     * Trần thời lượng lấy mẫu video: bộ Webp_25CAT đo thật có
     * video 13,03s/392 frame và 12,00s/290 frame (metadata
     * thiếu/sai nên bản cũ dò 30x100ms chỉ lấy ~3s đầu). Lấy
     * hết tới 20s; dài hơn thì cắt ở 20s đầu và báo rõ cho
     * user (đánh đổi trần dung lượng/thời gian encode GIF).
     */
    const val MAX_VIDEO_DURATION_MS = 20_000L

    /** Kế hoạch lấy mẫu frame theo thời lượng thật đã dò. */
    data class VideoPlan(
        val durationMs: Long,
        val frameCount: Int,
        val delayMs: Int,
        val maxPx: Int,
        val truncated: Boolean,
    )

    /**
     * Video càng dài càng giảm fps + cạnh GIF ngay từ đầu để
     * GIF không phình qua trần byte: <=3,5s giữ 15fps/256px
     * như cũ; 5s -> 12fps/224; 13s -> 8fps/192 (104 frame,
     * delay 125ms). Trần 120 frame lấy mẫu.
     */
    fun videoPlan(discoveredMs: Long): VideoPlan? {
        if (discoveredMs < 40) return null
        val truncated = discoveredMs > MAX_VIDEO_DURATION_MS
        val duration = minOf(discoveredMs, MAX_VIDEO_DURATION_MS)
        val (fps, maxPx) = when {
            duration <= 4_500 -> 15f to 256
            duration <= 7_000 -> 12f to 224
            duration <= 10_500 -> 10f to 208
            else -> 8f to 192
        }
        val frames = minOf(
            120,
            maxOf(2, (duration / 1000f * fps).roundToInt()),
        )
        val delay = maxOf(
            20, (duration.toFloat() / frames).roundToInt(),
        )
        return VideoPlan(duration, frames, delay, maxPx, truncated)
    }

    /**
     * Mốc dò duration khi metadata thiếu/sai: dày ở đầu (bộ
     * thường <=3s), thưa dần tới trần 20s. Dò hết các mốc
     * thay vì dừng ở 3s như bản cũ; frame đứng yên giữa chừng
     * (pause) không bị coi là hết video vì mốc sau còn đổi.
     */
    fun probeTimesMs(): List<Long> = listOf(
        100, 350, 600, 850, 1_100, 1_400, 1_700, 2_000,
        2_400, 2_800, 3_200, 3_600, 4_100, 4_600, 5_200,
        5_800, 6_500, 7_200, 8_000, 8_800, 9_700, 10_600,
        11_500, 12_500, 13_500, 14_600, 15_700, 16_900,
        18_200, 19_400, 20_000,
    )

    /** Khoảng chứa điểm hết video suy từ hash frame dò. */
    data class ProbeAnalysis(
        /** Mốc trước lần đổi cuối: video chắc chắn chưa hết. */
        val searchLoMs: Long,
        /** Mốc frame đã đứng yên/không còn: video đã hết. */
        val settledMs: Long,
        /** Hash frame cuối (null khi seek quá cuối trả null). */
        val finalHash: Int?,
        /** Tới trần 20s vẫn còn đổi: video dài hơn trần. */
        val stillChangingAtCap: Boolean,
    )

    /**
     * Phân tích dãy (mốc ms, hash frame hoặc null khi seek
     * quá cuối): lần đổi hash cuối có thể là chuyển sang
     * frame cuối, nên điểm hết thật nằm trong
     * (mốc trước lần đổi cuối, mốc đứng yên đầu tiên sau đó]
     * để nơi gọi dò nhị phân thu hẹp bằng finalHash. null
     * khi không mốc nào đổi (video tĩnh hẳn/không giải mã).
     */
    fun analyzeProbes(
        probes: List<Pair<Long, Int?>>,
    ): ProbeAnalysis? {
        var prevHash: Int? = null
        var lastChangeIndex = -1
        for ((index, probe) in probes.withIndex()) {
            val hash = probe.second
            if (hash != null && prevHash != null &&
                hash != prevHash
            ) {
                lastChangeIndex = index
            }
            if (hash != null) prevHash = hash
        }
        if (lastChangeIndex < 0) return null
        val change = probes[lastChangeIndex]
        val after = probes.getOrNull(lastChangeIndex + 1)
        return ProbeAnalysis(
            searchLoMs = probes.getOrNull(lastChangeIndex - 1)
                ?.first ?: change.first,
            settledMs = after?.first ?: change.first,
            finalHash = after?.second ?: change.second,
            stillChangingAtCap = after == null &&
                change.first >= MAX_VIDEO_DURATION_MS,
        )
    }

    /**
     * Metadata duration chỉ tin khi frame sau mốc metadata
     * đã đứng yên/không còn (metadata sai nhỏ hơn thật thì
     * frame sau mốc còn đổi -> dò toàn bộ). Hash null = seek
     * quá cuối không còn frame.
     */
    fun metadataTrustworthy(
        metadataMs: Long,
        hashBeforeEnd: Int?,
        hashAfterEnd: Int?,
        hashWellAfterEnd: Int?,
    ): Boolean {
        if (metadataMs < 200 ||
            metadataMs > MAX_VIDEO_DURATION_MS
        ) {
            return false
        }
        if (hashBeforeEnd == null) return false
        val afterSettled = hashAfterEnd == null ||
            hashAfterEnd == hashBeforeEnd
        val wellAfterSettled = hashWellAfterEnd == null ||
            hashWellAfterEnd == hashBeforeEnd
        return afterSettled && wellAfterSettled
    }
}
