package com.meowlish.stickerkeyboard.stickers

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

/**
 * Quản lý các pack sticker:
 * - BUNDLED: sticker đóng gói trong assets (WebP 384x384, copy ra
 *   files/ lần đầu để lấy File): file pack30_<đoạn>_<tên>, chip
 *   lọc theo TÊN BỘ sticker (v4.0, user 19/12/2026 bỏ hẳn chia
 *   theo cảm xúc vì chia sai: chip là tên bộ thật suy từ nguồn
 *   trong tên file, bộ AI gen tự đặt tên "Meowlish AI"). Đoạn
 *   giữa tên file chỉ còn là khóa nội bộ cho gợi ý sticker theo
 *   emoji (v3.9), không phải tên nhóm/chip. Nguồn từng sticker
 *   ở sticker-pack-v30/manifest.json.
 * - MINE: sticker tự tạo (files/stickers/mine/) + sticker nhập
 *   trực tiếp trong app theo nhóm đặt tên được
 *   (files/stickers/imported/<nhóm>/, PNG/WebP/GIF/JPG nguyên
 *   gốc, bền qua cập nhật app).
 * - KLIPY: file tải về cache, quản lý riêng ở KlipyClient (không phải pack cố định).
 *
 * Gửi sticker dùng FileProvider để lấy content:// URI cho commitContent.
 */
object StickerStore {

    enum class Source { BUNDLED, MINE }

    data class Sticker(
        val id: String,
        val file: File,
        val source: Source,
    ) {
        val mimeType: String
            get() = when (file.extension.lowercase()) {
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                "jpg", "jpeg" -> "image/jpeg"
                else -> "image/png"
            }
    }

    data class Pack(val id: String, val name: String, val stickers: List<Sticker>)

    // v2.2 đổi thư mục để máy đã cài bản cũ không giữ sticker mờ trong files/.
    // v2.6 đổi thư mục để bộ pack_* mới copy đủ, không lẫn bản cũ.
    // v2.7 đổi thư mục + tiền tố pack28_ để bộ meme/Mochi/Dudu thay
    // hẳn bộ v2.6 (file meo_*/pack_* cũ sót trên remote bị loại).
    private const val BUNDLED_DIR = "stickers/bundled-v30"
    private const val MINE_DIR = "stickers/mine"
    private const val IMPORTED_DIR = "stickers/imported"

    // Bộ sticker tải thêm theo nhu cầu (v3.0 bổ sung): mỗi bộ 1 thư
    // mục con packs/<id>/ chứa packdl_<biểu cảm>_*.webp + _pack.txt
    // (tên + version). Lưu filesDir nên bền qua cập nhật app; tải/
    // xóa qua StickerPackDownloader, hiện trong tab Sticker của
    // panel (chip tên từng bộ, v4.0 không còn chip cảm xúc).
    const val PACKS_DIR = "stickers/packs"
    const val PACK_META_FILE = "_pack.txt"
    private const val GROUP_NAME_FILE = "_group.txt"

    // Pack mèo có sẵn không đổi trong lúc chạy, nhớ lại để khỏi copy file nhiều lần.
    @Volatile
    private var bundledCache: List<Sticker>? = null

    // Khóa copy bundled: thread hâm nóng onCreate và thread showPack
    // cùng gọi lần đầu không copy chồng cùng file (audit v2.5).
    private val bundledLock = Any()

    fun getBundledStickers(context: Context): List<Sticker> =
        synchronized(bundledLock) { getBundledStickersLocked(context) }

    /** File bundled còn nguyên vẹn không: RIFF/WEBP + đủ dài. File
     *  cụt (exists nhưng hỏng) phải copy lại, không dùng mãi. */
    private fun isValidWebP(file: File): Boolean {
        return try {
            if (!file.isFile || file.length() < 12) return false
            val head = ByteArray(12)
            val read = file.inputStream().use { it.read(head) }
            read == 12 &&
                String(head, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                String(head, 8, 4, Charsets.US_ASCII) == "WEBP"
        } catch (e: Exception) {
            false
        }
    }

    private fun getBundledStickersLocked(context: Context): List<Sticker> {
        bundledCache?.let { return it }
        val dir = File(context.filesDir, BUNDLED_DIR).apply { mkdirs() }
        // Allowlist cứng khớp build.gradle.kts: CHỈ nhận
        // pack30_<biểu cảm>_*.webp (bộ v3.0). File pack28_*/meo_*/
        // pack_* cũ sót trên remote/APK cũ không khớp tiền tố
        // pack30_ nên không bao giờ quay lại pack.
        val names = try {
            context.assets.list("stickers")?.filter { isBundledName(it) }
                ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
        // Dọn file lạ sót trong thư mục bundled trên máy (gồm
        // file của bộ đã xóa ở v4.1 còn copy từ bản cũ: không
        // nằm trong nameSet nên bị xóa ở lần nạp đầu). Set để
        // kiểm tra O(1)/file thay vì quét list 807 tên mỗi file.
        val nameSet = names.toHashSet()
        dir.listFiles()?.forEach { f ->
            if (f.isFile && f.name !in nameSet) f.delete()
        }
        // Sắp theo thứ tự bộ sticker (chip tên bộ) rồi tên file:
        // lưới đi theo từng bộ, không trộn cảm xúc (v4.0).
        val packOrder = BUNDLED_PACK_LABELS.keys.toList()
        val result = names.sortedWith(
            compareBy<String> {
                packOrder.indexOf(bundledPackOf(it)).let { i ->
                    if (i < 0) packOrder.size else i
                }
            }.thenBy { it },
        ).mapNotNull { name ->
            try {
                val out = File(dir, name)
                // Kiểm tra hợp lệ một lần/file (bản cũ mở đọc đầu
                // file 2 lần cho mỗi sticker trong 807 sticker).
                var valid = isValidWebP(out)
                if (!valid) {
                    // Copy qua file tạm rồi rename: không để file cụt
                    // nếu tiến trình chết giữa lúc copy lần đầu.
                    val tmp = File(dir, "$name.tmp")
                    context.assets.open("stickers/$name").use { input ->
                        FileOutputStream(tmp).use { output ->
                            input.copyTo(output)
                        }
                    }
                    if (out.exists()) out.delete()
                    if (!tmp.renameTo(out)) {
                        tmp.copyTo(out, overwrite = true)
                        tmp.delete()
                    }
                    valid = isValidWebP(out)
                }
                if (valid) {
                    Sticker(id = "bundled:$name", file = out, source = Source.BUNDLED)
                } else {
                    null
                }
            } catch (e: Exception) {
                null
            }
        }
        bundledCache = result
        return result
    }

    // Bộ đóng gói đã xóa hẳn theo yêu cầu user (v4.1 19/12/2026:
    // Basic Dog Meme 30 sticker + BoysClub 15 sticker, "xấu
    // kinh"). Snapshot push không xóa được file .b64 trên remote
    // nên chặn ở cả hai lớp: build.gradle.kts không giải mã các
    // file này vào APK, và isBundledName/bundledPackOf ở đây
    // loại chúng khỏi danh sách/chip/gợi ý emoji kể cả khi asset
    // còn sót. File đã copy trên máy user bị dọn ở
    // getBundledStickersLocked (không nằm trong nameSet).
    private val REMOVED_BUNDLED_SOURCES =
        listOf("basicdogmeme-", "boysclub-")

    /** File thuộc bộ đóng gói đã xóa (v4.1) hay không. */
    fun isRemovedBundledName(name: String): Boolean {
        if (!name.startsWith("pack30_")) return false
        val rest = name.removePrefix("pack30_")
            .substringAfter('_', "")
        return REMOVED_BUNDLED_SOURCES.any { rest.startsWith(it) }
    }

    /** Tên file sticker đóng gói hợp lệ (khớp allowlist build,
     *  trừ bộ đã xóa v4.1). */
    fun isBundledName(name: String): Boolean =
        name.startsWith("pack30_") && name.endsWith(".webp") &&
            !isRemovedBundledName(name)

    /**
     * Tên bộ sticker đóng gói hiển thị trên chip (v4.0), đúng thứ
     * tự chip trong panel. Bộ có tên thật giữ tên thật (nguồn
     * trong tên file/manifest: LolAnimals, BrokenCats, Mochi
     * Peach, Bubu & Dudu...); bộ meme gom theo nhân vật (Pepe,
     * mèo, Apu, Wojak & Soyjak, Doge & Cheems); bộ AI gen
     * Meowlish tự đặt tên "Meowlish AI". Không tên cảm xúc nào
     * làm tên nhóm.
     */
    val BUNDLED_PACK_LABELS: Map<String, String> = linkedMapOf(
        "meowlish-ai" to "Meowlish AI",
        // Bộ AI đóng gói mặc định v4.4 (+203): trước đây gửi
        // dạng zip import, nay mở app là có trong nhóm AI.
        "ai-capybara-chill" to "Capybara Chill",
        "ai-shiba-corgi" to "Shiba Corgi Meme",
        "ai-meo-van-phong" to "Mèo Văn Phòng Lười",
        "ai-dong-vat" to "Động vật biểu cảm",
        "ai-dai-duong" to "Đại dương biểu cảm",
        "meme-pepe" to "Meme Pepe",
        "meme-meo" to "Meme mèo",
        "meme-apu" to "Meme Apu",
        "meme-wojak" to "Meme Wojak & Soyjak",
        "meme-doge" to "Meme Doge & Cheems",
        "meme-khac" to "Meme khác",
        "lolanimals" to "LolAnimals",
        "raccoonreactions" to "Raccoon Reactions",
        "brokencats" to "BrokenCats",
        "lovekittens" to "LoveKittens",
        "gatinhuus" to "Gatinhuus",
        "miaww" to "MiawwMiaww",
        "capybaraandco" to "Capybara & Co",
        "sillygoofyhamster" to "Silly Goofy Hamster",
        "eggyolk" to "EggYolk",
        "pepetopanim" to "Pepetopanim",
        "mochi" to "Mochi Peach",
        "bubu-dudu" to "Bubu & Dudu",
        "hamsterstg" to "HamstersTG",
        "memeswithcats" to "Memes With Cats",
        "dogethedog" to "Doge The Dog",
        "goose-honk" to "Goose Honk",
        "cats-memes-tiktok" to "Cats Memes TikTok",
        "qubylin" to "Qubylin",
        "khac" to "Khác",
    )

    fun bundledPackLabel(packId: String): String =
        BUNDLED_PACK_LABELS[packId]
            ?: packId.replaceFirstChar { it.uppercase() }

    /**
     * Bộ của một sticker đóng gói, suy từ phần nguồn/nhân vật
     * trong tên file pack30_<đoạn>_<nguồn>-... (đoạn giữa là
     * khóa gợi ý emoji nội bộ, bỏ qua khi chia bộ). File không
     * phải đóng gói (packdl_ bộ tải thêm, sticker nhập/tự tạo)
     * trả "" để không lọt vào chip bộ đóng gói: bộ tải thêm lọc
     * theo thư mục + tên bộ của nó, sticker nhập theo nhóm nhập.
     */
    fun bundledPackOf(fileName: String): String {
        if (!fileName.startsWith("pack30_")) return ""
        // Bộ đã xóa v4.1: không thuộc bộ nào, không chip/gợi ý.
        if (isRemovedBundledName(fileName)) return ""
        val rest = fileName.removePrefix("pack30_")
            .substringAfter('_', "")
        if (rest.isEmpty()) return "khac"
        return when {
            // AI gen Meowlish: ai-<nhân vật>-... (mèo, capybara,
            // hamster, vịt, ếch, gấu trúc, shiba, thỏ, cánh cụt)
            // + bộ AI đời sống v2.6 giữ lại (đi làm, người yêu,
            // chữ, genz, động vật, hoạt động, ăn uống, chúc
            // mừng) — một bộ tự đặt tên "Meowlish AI".
            rest.startsWith("aicapybara-") ->
                "ai-capybara-chill"
            rest.startsWith("aishibacorgi-") -> "ai-shiba-corgi"
            rest.startsWith("aimeovanphong-") ->
                "ai-meo-van-phong"
            rest.startsWith("aidongvat-") -> "ai-dong-vat"
            rest.startsWith("aidaiduong-") -> "ai-dai-duong"
            rest.startsWith("ai-") ||
                rest.startsWith("dilam-") ||
                rest.startsWith("nguoiyeu-") ||
                rest.startsWith("chu-") ||
                rest.startsWith("genz-") ||
                rest.startsWith("dongvat-") ||
                rest.startsWith("hoatdong-") ||
                rest.startsWith("anuong-") ||
                rest.startsWith("chucmung-") -> "meowlish-ai"
            rest.startsWith("meme-pepe-") -> "meme-pepe"
            rest.startsWith("meme-meo-") -> "meme-meo"
            rest.startsWith("meme-apu-") -> "meme-apu"
            rest.startsWith("meme-wojak") ||
                rest.startsWith("meme-soyjak") -> "meme-wojak"
            rest.startsWith("meme-doge-") ||
                rest.startsWith("meme-cheems-") ||
                rest.startsWith("meme-cho-") -> "meme-doge"
            rest.startsWith("meme-") -> "meme-khac"
            rest.startsWith("lolanimals-") -> "lolanimals"
            rest.startsWith("raccoonreactions-") ->
                "raccoonreactions"
            rest.startsWith("brokencats-") -> "brokencats"
            rest.startsWith("lovekittens-") -> "lovekittens"
            rest.startsWith("gatinhuus-") -> "gatinhuus"
            rest.startsWith("miawwmiawwalsvaiyain_by_fstikbot-") ->
                "miaww"
            rest.startsWith("capybaraandco-") -> "capybaraandco"
            rest.startsWith("sillygoofyhamster-") ->
                "sillygoofyhamster"
            rest.startsWith("eggyolk-") -> "eggyolk"
            rest.startsWith("pepetopanim-") -> "pepetopanim"
            rest.startsWith("mochi-mochi-") -> "mochi"
            rest.startsWith("dudu-dudu-") -> "bubu-dudu"
            rest.startsWith("hamsterstg-") -> "hamsterstg"
            rest.startsWith("memeswithcats-") -> "memeswithcats"
            rest.startsWith("dogethedog-") -> "dogethedog"
            rest.startsWith("goose_honk-") -> "goose-honk"
            rest.startsWith("cats_memes_tiktok-") ->
                "cats-memes-tiktok"
            rest.startsWith("qubylin-") -> "qubylin"
            else -> "khac"
        }
    }

    private val IMAGE_EXTS = setOf("png", "webp", "gif", "jpg", "jpeg")

    /** Nhóm sticker nhập trong app (v3.0): thư mục con của
     *  imported/, tên hiển thị trong _group.txt. */
    data class ImportedGroup(
        val id: String,
        val name: String,
        val stickers: List<Sticker>,
    )

    private fun importedRoot(context: Context): File =
        File(context.filesDir, IMPORTED_DIR).apply { mkdirs() }

    /** Thư mục nhóm nhập + cờ vừa tạo mới (vá audit v3.0 B1:
     *  importer chỉ được dọn thư mục rỗng khi createdNew, nhập
     *  fail vào nhóm cũ không được xóa sticker cũ). */
    data class GroupDir(val dir: File, val createdNew: Boolean)

    /** Thư mục nhóm nhập theo tên: trùng tên thì dùng lại nhóm cũ
     *  (nhập thêm vào cùng nhóm, không ghi đè/xóa sticker cũ),
     *  tên mới tạo nhóm mới. So tên không phân biệt hoa/thường
     *  và khoảng trắng thừa (v3.9: nhập zip tự đặt tên nên
     *  "Mofusand"/"mofusand" phải là một nhóm, không tách đôi). */
    fun importedGroupDirInfo(
        context: Context, groupName: String,
    ): GroupDir {
        val root = importedRoot(context)
        fun normalize(name: String): String = name.trim()
            .replace(Regex("\\s+"), " ").lowercase()
        val wanted = normalize(groupName)
        val existing = root.listFiles()?.firstOrNull { dir ->
            dir.isDirectory &&
                File(dir, GROUP_NAME_FILE).let {
                    it.isFile &&
                        normalize(it.readText()) == wanted
                }
        }
        if (existing != null) return GroupDir(existing, false)
        val slug = groupName.lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-').ifBlank { "nhom" }.take(32)
        var dir = File(root, slug)
        var suffix = 2
        while (dir.exists()) {
            dir = File(root, "$slug-${suffix++}")
        }
        dir.mkdirs()
        File(dir, GROUP_NAME_FILE).writeText(groupName)
        return GroupDir(dir, true)
    }

    fun importedGroupDir(context: Context, groupName: String): File =
        importedGroupDirInfo(context, groupName).dir

    fun getImportedGroups(context: Context): List<ImportedGroup> {
        val root = importedRoot(context)
        return root.listFiles()
            ?.filter { it.isDirectory }
            ?.mapNotNull { dir ->
                val name = File(dir, GROUP_NAME_FILE).let {
                    if (it.isFile) {
                        it.readText().trim().ifBlank { dir.name }
                    } else {
                        dir.name
                    }
                }
                // Bộ đã nhập từ trước (v7.5-v7.7) sắp theo
                // MANIFEST cũ (vị trí mới nhất của bộ), không
                // theo vị trí ghi trong tên file. Trùng nội
                // dung nhiều vị trí trỏ cùng file: panel hiện
                // đủ từng vị trí, id thêm hậu tố lần xuất hiện
                // để duy nhất, file trên đĩa vẫn một bản. File
                // nhập thường (ZIP/WhatsApp/ảnh lẻ) giữ mtime
                // giảm dần như cũ, xếp sau khối manifest cũ.
                // v7.8 bỏ import Telegram nhưng KHÔNG xóa
                // sticker/manifest đã nhập trên máy.
                val allFiles = dir.listFiles()?.toList()
                    ?: emptyList()
                val files = allFiles.filter {
                    it.isFile &&
                        it.extension.lowercase() in IMAGE_EXTS
                }
                val byName = files.associateBy { it.name }
                val refs = allFiles
                    .filter {
                        it.isFile &&
                            it.name.startsWith("_telegram_") &&
                            it.name.endsWith(".json")
                    }
                    .flatMap { manifest ->
                        val setHash = manifest.name
                            .removePrefix("_telegram_")
                            .removeSuffix(".json")
                        try {
                            LegacyImportedManifest.parseManifestRefs(
                                setHash, manifest.readText(),
                            )
                        } catch (e: Exception) {
                            emptyList()
                        }
                    }
                val sequence = LegacyImportedManifest.panelSequence(
                    byName.keys, refs,
                )
                val sequencedNames =
                    sequence.map { it.first }.toSet()
                val legacyStickers = sequence.mapNotNull {
                    (fileName, occurrence) ->
                    byName[fileName]?.let { file ->
                        Sticker(
                            id = "imported:${dir.name}/$fileName" +
                                if (occurrence > 0) {
                                    "#$occurrence"
                                } else {
                                    ""
                                },
                            file = file, source = Source.MINE,
                        )
                    }
                }
                // mtime tính một lần/file, không stat trong
                // mỗi phép so sánh (v3.7).
                val normalStickers = files
                    .filter { it.name !in sequencedNames }
                    .map { it to it.lastModified() }
                    .sortedByDescending { it.second }
                    .map { (file, _) ->
                        Sticker(
                            id = "imported:${dir.name}/${file.name}",
                            file = file, source = Source.MINE,
                        )
                    }
                val stickers = legacyStickers + normalStickers
                if (stickers.isEmpty()) {
                    null
                } else {
                    ImportedGroup(dir.name, name, stickers)
                }
            }
            ?.sortedBy { it.name.lowercase() }
            ?: emptyList()
    }

    fun renameImportedGroup(
        context: Context, groupId: String, newName: String,
    ): Boolean {
        val name = newName.trim()
        if (name.isBlank()) return false
        return try {
            val dir = File(importedRoot(context), groupId)
            if (!dir.isDirectory) return false
            File(dir, GROUP_NAME_FILE).writeText(name)
            true
        } catch (e: Exception) {
            false
        }
    }

    fun deleteImportedGroup(context: Context, groupId: String): Boolean {
        return try {
            val root = importedRoot(context).canonicalFile
            val dir = File(root, groupId).canonicalFile
            if (dir.parentFile != root) return false
            dir.deleteRecursively()
        } catch (e: Exception) {
            false
        }
    }

    /** Bộ sticker đã tải thêm trên máy (v3.0 bổ sung). */
    data class DownloadedPack(
        val id: String,
        val name: String,
        val version: Int,
        val stickers: List<Sticker>,
    )

    private fun packsRoot(context: Context): File =
        File(context.filesDir, PACKS_DIR).apply { mkdirs() }

    /**
     * Mọi bộ đã tải, sắp theo tên bộ. Thư mục tạm/cũ (tiền tố
     * .tmp- và .old-) và bộ rỗng bị bỏ qua; sticker trong bộ sắp
     * theo tên sticker (bỏ đoạn khóa nội bộ packdl_<đoạn>_),
     * không chia/sắp theo cảm xúc (v4.0).
     */
    fun getDownloadedPacks(context: Context): List<DownloadedPack> {
        return packsRoot(context).listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.mapNotNull { dir ->
                val meta = File(dir, PACK_META_FILE).let {
                    if (it.isFile) it.readLines() else emptyList()
                }
                val stickers = dir.listFiles()
                    ?.filter {
                        it.isFile && it.name.startsWith("packdl_") &&
                            it.extension.lowercase() == "webp"
                    }
                    ?.sortedBy { file ->
                        file.name.removePrefix("packdl_")
                            .substringAfter('_', file.name)
                    }
                    ?.map {
                        Sticker(
                            id = "pack:${dir.name}/${it.name}",
                            file = it, source = Source.BUNDLED,
                        )
                    }
                    ?: emptyList()
                if (stickers.isEmpty()) {
                    null
                } else {
                    DownloadedPack(
                        id = dir.name,
                        name = meta.getOrNull(0)?.trim()
                            ?.ifBlank { dir.name } ?: dir.name,
                        version = meta.getOrNull(1)?.trim()
                            ?.toIntOrNull() ?: 1,
                        stickers = stickers,
                    )
                }
            }
            ?.sortedBy { it.name.lowercase() }
            ?: emptyList()
    }

    /** Dấu hiệu nhận biết tập bộ đã tải thay đổi (tải/xóa/cập
     *  nhật bộ trong app) để panel bỏ cache và hiện ngay, không
     *  phải khởi động lại bàn phím. */
    fun downloadedPacksSignature(context: Context): String =
        // Chỉ stat thư mục + file meta từng bộ: bản cũ dir.list()
        // liệt kê tới 779 tên file trên luồng chính mỗi lần bàn
        // phím hiện. Tải/cập nhật/xóa bộ đều đổi mtime thư mục
        // (rename thư mục tạm vào) hoặc mtime _pack.txt.
        packsRoot(context).listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.sortedBy { it.name }
            ?.joinToString(",") { dir ->
                val meta = File(dir, PACK_META_FILE)
                "${dir.name}:${dir.lastModified()}:" +
                    "${meta.lastModified()}"
            }
            ?: ""

    /**
     * Dấu hiệu tập sticker Của tôi thay đổi (v3.7): mtime thư mục
     * tự tạo + thư mục gốc nhập + từng nhóm nhập và _group.txt
     * của nó. Nhập thêm/xóa sticker đổi mtime thư mục nhóm, đổi
     * tên nhóm đổi mtime _group.txt, tạo sticker đổi mtime thư
     * mục mine; tên file nhập/tự tạo luôn duy nhất theo dấu thời
     * gian nên không có ghi đè cùng tên lọt qua dấu hiệu này.
     * Chạy ở luồng nền, chỉ stat vài thư mục.
     */
    fun myStickersSignature(context: Context): String {
        val mineDir = File(context.filesDir, MINE_DIR)
        val root = File(context.filesDir, IMPORTED_DIR)
        val groups = root.listFiles()
            ?.filter { it.isDirectory }
            ?.sortedBy { it.name }
            ?.joinToString(",") { dir ->
                val meta = File(dir, GROUP_NAME_FILE)
                "${dir.name}:${dir.lastModified()}:" +
                    "${meta.lastModified()}"
            }
            ?: ""
        return "${mineDir.lastModified()}:" +
            "${root.lastModified()}:$groups"
    }

    /** Toàn bộ pack "Của tôi": tự tạo + mọi nhóm nhập (v3.0),
     *  hiện ngay trong panel để gửi, bền qua cập nhật app. */
    fun getMyStickers(context: Context): List<Sticker> {
        val dir = File(context.filesDir, MINE_DIR).apply { mkdirs() }
        val mine = dir.listFiles()
            ?.filter {
                it.isFile && it.extension.lowercase() in IMAGE_EXTS
            }
            ?.map { it to it.lastModified() }
            ?.sortedByDescending { it.second }
            ?.map { it.first }
            ?.map {
                Sticker(
                    id = "mine:${it.name}", file = it,
                    source = Source.MINE,
                )
            }
            ?: emptyList()
        return mine + getImportedGroups(context)
            .flatMap { it.stickers }
    }

    /** Lưu 1 sticker vào pack "Của tôi", trả về Sticker. */
    fun addMySticker(context: Context, bytes: ByteArray, extension: String = "png"): Sticker {
        val dir = File(context.filesDir, MINE_DIR).apply { mkdirs() }
        val file = File(dir, "sticker_${System.currentTimeMillis()}.$extension")
        FileOutputStream(file).use { it.write(bytes) }
        return Sticker(id = "mine:${file.name}", file = file, source = Source.MINE)
    }

    fun getPacks(context: Context): List<Pack> = listOf(
        Pack("bundled", "Mèo", getBundledStickers(context)),
        Pack("mine", "Của tôi", getMyStickers(context)),
    )

    /**
     * Xóa 1 sticker tự tạo/nhập. Chỉ xóa file nằm trong
     * stickers/mine/ hoặc stickers/imported/<nhóm>/ (canonical
     * path), không xóa file ngoài pack. Nhóm nhập hết sticker thì
     * dọn luôn thư mục nhóm.
     */
    fun deleteMySticker(context: Context, file: File): Boolean {
        return try {
            val mineDir = File(context.filesDir, MINE_DIR).canonicalFile
            val importedRoot = importedRoot(context).canonicalFile
            val target = file.canonicalFile
            val parent = target.parentFile ?: return false
            val allowed = parent == mineDir ||
                parent.parentFile == importedRoot
            if (!allowed) return false
            val deleted = target.delete()
            if (deleted && parent.parentFile == importedRoot) {
                val left = parent.listFiles()?.any {
                    it.isFile &&
                        it.extension.lowercase() in IMAGE_EXTS
                } ?: false
                if (!left) parent.deleteRecursively()
            }
            deleted
        } catch (e: Exception) {
            false
        }
    }

    fun getContentUri(context: Context, sticker: Sticker): Uri =
        FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            sticker.file,
        )
}
