package com.meowlish.stickerkeyboard.stickers

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

/**
 * Quản lý các pack sticker:
 * - BUNDLED: sticker đóng gói trong assets (WebP 512x512, copy ra
 *   files/ lần đầu để lấy File): bộ v2.7 161 sticker pack27_<nhóm>_<tên>
 *   — Meme mạng 69 (Pepe/Wojak/Doge/meme mèo lấy nguồn nét trên mạng,
 *   chữ Việt vẽ code), Mochi Peach Cat 24, Dudu Bubu 24, và 44 sticker
 *   AI v2.6 còn vui (đi làm/người yêu/kèm chữ/Gen Z...). Nguồn từng
 *   sticker ở sticker-pack-v27/manifest.json.
 * - MINE: sticker người dùng tự tạo, lưu ở files/stickers/mine/ dạng WebP.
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
                else -> "image/png"
            }
    }

    data class Pack(val id: String, val name: String, val stickers: List<Sticker>)

    // v2.2 đổi thư mục để máy đã cài bản cũ không giữ sticker mờ trong files/.
    // v2.6 đổi thư mục để bộ pack_* mới copy đủ, không lẫn bản cũ.
    // v2.7 đổi thư mục + tiền tố pack27_ để bộ meme/Mochi/Dudu thay
    // hẳn bộ v2.6 (file meo_*/pack_* cũ sót trên remote bị loại).
    private const val BUNDLED_DIR = "stickers/bundled-v27"
    private const val MINE_DIR = "stickers/mine"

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
        // pack27_<nhóm>_*.webp (bộ 161 sticker v2.7). File meo_*.webp
        // (mèo v2.2/v2.6), pack_*.webp (bộ v2.6) và sticker mờ cũ
        // (maotuan/egg/ai_*...) sót trên remote/APK cũ không khớp tiền
        // tố pack27_ nên không bao giờ quay lại pack.
        val names = try {
            context.assets.list("stickers")?.filter { isBundledName(it) }
                ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
        // Dọn file lạ sót trong thư mục bundled trên máy.
        dir.listFiles()?.forEach { f ->
            if (f.isFile && f.name !in names) f.delete()
        }
        val result = names.sorted().mapNotNull { name ->
            try {
                val out = File(dir, name)
                if (!isValidWebP(out)) {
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
                }
                if (isValidWebP(out)) {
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

    /** Tên file sticker đóng gói hợp lệ (khớp allowlist build). */
    fun isBundledName(name: String): Boolean =
        name.startsWith("pack27_") && name.endsWith(".webp")

    /** Nhóm của sticker đóng gói: pack27_<nhóm>_* -> nhóm. Tên cũ
     *  meo_*/pack_* không qua allowlist nên rơi vào "khac". */
    fun groupOf(fileName: String): String = when {
        fileName.startsWith("pack27_") ->
            fileName.removePrefix("pack27_").substringBefore('_')
                .ifEmpty { "khac" }
        else -> "khac"
    }

    /** Nhãn chip nhóm trong panel, đúng thứ tự hiển thị. Nhóm lạ
     *  (agent sticker đặt tên khác dự kiến) vẫn hiện chip với nhãn
     *  viết hoa tên nhóm, không bị giấu sticker. */
    val GROUP_LABELS: Map<String, String> = linkedMapOf(
        "meme" to "Meme mạng",
        "mochi" to "Mochi Peach Cat",
        "dudu" to "Dudu Bubu",
        "dilam" to "Đi làm",
        "nguoiyeu" to "Người yêu",
        "chu" to "Kèm chữ",
        "genz" to "Meme Gen Z",
        "camxuc" to "Cảm xúc",
        "dongvat" to "Động vật",
        "anuong" to "Ăn uống",
        "hoatdong" to "Hoạt động",
        "chucmung" to "Chúc mừng",
        "meo" to "Mèo",
        "bieucam" to "Biểu cảm",
        "dethuong" to "Dễ thương",
        "kemchu" to "Kèm chữ",
        "ngunghi" to "Ngủ nghỉ",
        "ngu" to "Ngủ nghỉ",
        "lamviec" to "Làm việc",
        "hoc" to "Học tập",
        "yeuthuong" to "Yêu thương",
        "sinhnhat" to "Sinh nhật",
        "thethao" to "Thể thao",
        "thoitiet" to "Thời tiết",
        "tienbac" to "Tiền bạc",
        "congnghe" to "Công nghệ",
        "khac" to "Khác",
    )
    fun groupLabel(group: String): String =
        GROUP_LABELS[group] ?: group.replaceFirstChar { it.uppercase() }

    fun getMyStickers(context: Context): List<Sticker> {
        val dir = File(context.filesDir, MINE_DIR).apply { mkdirs() }
        return dir.listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in setOf("png", "webp") }
            ?.sortedByDescending { it.lastModified() }
            ?.map { Sticker(id = "mine:${it.name}", file = it, source = Source.MINE) }
            ?: emptyList()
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
     * Xóa 1 sticker tự tạo. Chỉ xóa file nằm trong thư mục mine
     * (canonical path), không xóa file ngoài pack.
     */
    fun deleteMySticker(context: Context, file: File): Boolean {
        return try {
            val mineDir = File(context.filesDir, MINE_DIR).canonicalFile
            val target = file.canonicalFile
            if (target.parentFile != mineDir) return false
            target.delete()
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
