package com.meowlish.stickerkeyboard.stickers

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

/**
 * Quản lý các pack sticker:
 * - BUNDLED: 24 sticker mèo gốc vẽ vector (v2.2, thay bộ mờ cũ) trong assets (v2.0: WebP 512x512, copy ra files/
 *   lần đầu để lấy File).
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
    private const val BUNDLED_DIR = "stickers/bundled-v22"
    private const val MINE_DIR = "stickers/mine"

    // Pack mèo có sẵn không đổi trong lúc chạy, nhớ lại để khỏi copy file nhiều lần.
    private var bundledCache: List<Sticker>? = null

    fun getBundledStickers(context: Context): List<Sticker> {
        bundledCache?.let { return it }
        val dir = File(context.filesDir, BUNDLED_DIR).apply { mkdirs() }
        // Allowlist cứng khớp build.gradle.kts: chỉ nhận meo_*.webp
        // (bộ mèo gốc v2.2). File sticker mờ cũ nếu còn sót trong assets
        // vì bất cứ lý do gì cũng không được hiện trong pack.
        val names = try {
            context.assets.list("stickers")?.filter {
                it.startsWith("meo_") && it.endsWith(".webp")
            } ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
        // Dọn file lạ sót trong thư mục bundled trên máy (không phải meo_*).
        dir.listFiles()?.forEach { f ->
            if (f.isFile && f.name !in names) f.delete()
        }
        val result = names.sorted().mapNotNull { name ->
            try {
                val out = File(dir, name)
                if (!out.exists()) {
                    context.assets.open("stickers/$name").use { input ->
                        FileOutputStream(out).use { output -> input.copyTo(output) }
                    }
                }
                Sticker(id = "bundled:$name", file = out, source = Source.BUNDLED)
            } catch (e: Exception) {
                null
            }
        }
        bundledCache = result
        return result
    }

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

    fun getContentUri(context: Context, sticker: Sticker): Uri =
        FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            sticker.file,
        )
}
