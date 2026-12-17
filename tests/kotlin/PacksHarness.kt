import android.content.Context
import com.meowlish.stickerkeyboard.stickers.StickerPackCatalog
import com.meowlish.stickerkeyboard.stickers.StickerPackDownloader
import com.meowlish.stickerkeyboard.stickers.StickerStore
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Harness bộ sticker tải thêm v3.0: cài thật mọi bộ trong
 * sticker-packs/ (zip.b64 -> SHA -> giải nén kiểm chứng -> cài
 * nguyên tử), zip hỏng/traversal/file lạ/sai số lượng bị loại và
 * không đụng bộ cũ, parse catalog.json khớp catalog nhúng, xóa
 * bộ, StickerStore đọc bộ đã tải cho panel.
 * Chạy: java PacksHarness <thư mục project>
 */
object PacksHarness {
    private var failures = 0

    private fun check(name: String, cond: Boolean) {
        println((if (cond) "PASS " else "FAIL ") + name)
        if (!cond) failures++
    }

    private fun makeZip(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, data) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val root = File(args[0])
        val packs = StickerPackCatalog.PACKS
        check("catalog >= 12 bộ", packs.size >= 12)
        check(
            "tổng sticker tải thêm >= 600",
            packs.sumOf { it.count } >= 600,
        )

        // catalog.json trên repo parse ra khớp catalog nhúng.
        val catalogJson = File(root, "sticker-packs/catalog.json")
            .readText()
        val remote = StickerPackDownloader.parseCatalog(catalogJson)
        check("parse catalog.json", remote != null)
        check(
            "catalog remote khớp nhúng",
            remote != null && remote.size == packs.size &&
                remote.zip(packs).all { (a, b) ->
                    a.id == b.id && a.count == b.count &&
                        a.sha256 == b.sha256 &&
                        a.downloadBytes == b.downloadBytes
                },
        )
        check(
            "catalog độc bị loại",
            StickerPackDownloader.parseCatalog(
                """{"packs":[{"id":"../evil","name":"x",""" +
                    """"version":1,"count":1,"bytes":10,""" +
                    """"sha256":"${"0".repeat(64)}",""" +
                    """"file":"evil.zip.b64"}]}""",
            ) == null,
        )

        val tmp = File(
            System.getProperty("java.io.tmpdir"),
            "packs-harness-${System.currentTimeMillis()}",
        )
        val filesDir = File(tmp, "files").apply { mkdirs() }
        val context = object : Context() {
            override val filesDir: File = filesDir
            override val packageName: String = "test"
        }
        val packsRoot = StickerPackDownloader.packsRoot(context)

        var firstPack: StickerPackDownloader.PackInfo? = null
        var firstZip: ByteArray? = null
        for (pack in packs) {
            val b64 = File(root, "sticker-packs/${pack.fileName}")
                .readBytes()
            check(
                "${pack.id} sha256 khớp",
                StickerPackDownloader.sha256Hex(b64) == pack.sha256 &&
                    b64.size.toLong() == pack.downloadBytes,
            )
            val zip = Base64.getMimeDecoder().decode(b64)
            val outcome = StickerPackDownloader.installFromZipBytes(
                packsRoot, pack, zip,
            )
            check(
                "${pack.id} cài ${pack.count} sticker",
                outcome is StickerPackDownloader.Outcome.Ok &&
                    outcome.installed == pack.count,
            )
            val dir = File(packsRoot, pack.id)
            val files = dir.listFiles()?.filter {
                it.name.startsWith("packdl_")
            } ?: emptyList()
            check(
                "${pack.id} file trên đĩa + meta",
                files.size == pack.count &&
                    File(dir, StickerStore.PACK_META_FILE).isFile,
            )
            if (firstPack == null) {
                firstPack = pack
                firstZip = zip
            }
        }

        // StickerStore đọc bộ đã tải cho panel.
        val downloaded = StickerStore.getDownloadedPacks(context)
        check(
            "store liệt kê đủ bộ",
            downloaded.size == packs.size &&
                downloaded.sumOf { it.stickers.size } ==
                packs.sumOf { it.count },
        )
        check(
            "groupOf packdl theo biểu cảm",
            StickerStore.groupOf("packdl_cuoi_x-01.webp") == "cuoi" &&
                StickerStore.groupOf("packdl_dilam_x-01.webp") ==
                "dilam",
        )
        check(
            "signature bộ đã tải không rỗng",
            StickerStore.downloadedPacksSignature(context)
                .isNotBlank(),
        )

        // Cài lại cùng bộ (cập nhật) thay nguyên tử.
        val pack = firstPack!!
        val zip = firstZip!!
        val reinstall = StickerPackDownloader.installFromZipBytes(
            packsRoot, pack, zip,
        )
        check(
            "cài lại bộ cũ ok",
            reinstall is StickerPackDownloader.Outcome.Ok,
        )

        // Zip hỏng: Fail và bộ cũ nguyên vẹn.
        val corrupt = zip.copyOf()
        for (i in corrupt.size / 2 until corrupt.size / 2 + 64) {
            corrupt[i] = (corrupt[i] + 1).toByte()
        }
        val corruptOutcome =
            StickerPackDownloader.installFromZipBytes(
                packsRoot, pack, corrupt,
            )
        val afterCorrupt = File(packsRoot, pack.id).listFiles()
            ?.count { it.name.startsWith("packdl_") } ?: 0
        check(
            "zip hỏng bị loại, bộ cũ nguyên",
            corruptOutcome is StickerPackDownloader.Outcome.Fail &&
                afterCorrupt == pack.count,
        )

        // Zip traversal + file lạ + sai số lượng.
        val oneSticker = File(packsRoot, pack.id).listFiles()!!
            .first { it.name.startsWith("packdl_") }.readBytes()
        val traversal = makeZip(mapOf(
            "pack.json" to """{"id":"${pack.id}"}""".toByteArray(),
            "../evil.webp" to oneSticker,
        ))
        check(
            "zip traversal bị loại",
            StickerPackDownloader.installFromZipBytes(
                packsRoot, pack, traversal,
            ) is StickerPackDownloader.Outcome.Fail &&
                !File(tmp, "evil.webp").exists() &&
                !File(packsRoot.parentFile, "evil.webp").exists(),
        )
        val foreign = makeZip(mapOf(
            "pack.json" to """{"id":"${pack.id}"}""".toByteArray(),
            "note.txt" to "hello".toByteArray(),
        ))
        check(
            "zip file lạ bị loại",
            StickerPackDownloader.installFromZipBytes(
                packsRoot, pack, foreign,
            ) is StickerPackDownloader.Outcome.Fail,
        )
        val short = makeZip(mapOf(
            "pack.json" to """{"id":"${pack.id}"}""".toByteArray(),
            "packdl_cuoi_x-01.webp" to oneSticker,
        ))
        check(
            "zip thiếu sticker bị loại",
            StickerPackDownloader.installFromZipBytes(
                packsRoot, pack, short,
            ) is StickerPackDownloader.Outcome.Fail,
        )
        val garbage = makeZip(mapOf(
            "pack.json" to """{"id":"${pack.id}"}""".toByteArray(),
            "packdl_cuoi_x-01.webp" to ByteArray(200) { 7 },
        ))
        val garbagePack = pack.copy(count = 1)
        check(
            "sticker rác trong zip bị loại",
            StickerPackDownloader.installFromZipBytes(
                packsRoot, garbagePack, garbage,
            ) is StickerPackDownloader.Outcome.Fail,
        )
        check(
            "không thư mục tạm sót",
            packsRoot.listFiles()?.none {
                it.name.startsWith(".tmp-") ||
                    it.name.startsWith(".old-")
            } ?: true,
        )

        // Xóa bộ.
        check(
            "xóa bộ",
            StickerPackDownloader.deletePack(context, pack.id) &&
                !File(packsRoot, pack.id).exists(),
        )
        check(
            "xóa bộ id độc bị chặn",
            !StickerPackDownloader.deletePack(context, "../files"),
        )
        check(
            "store sau xóa giảm 1 bộ",
            StickerStore.getDownloadedPacks(context).size ==
                packs.size - 1,
        )

        // F2: xem trước remote đọc có trần trong lúc đọc.
        val cap = StickerPackDownloader.MAX_PREVIEW_BYTES
        check("trần xem trước 300 KB", cap == 300L * 1024)
        check(
            "đọc đúng trần qua",
            StickerPackDownloader.readCappedStream(
                ByteArrayInputStream(ByteArray(cap.toInt()) { 1 }),
                cap,
            )?.size == cap.toInt(),
        )
        check(
            "vượt trần 1 byte bị loại",
            StickerPackDownloader.readCappedStream(
                ByteArrayInputStream(
                    ByteArray(cap.toInt() + 1) { 1 },
                ),
                cap,
            ) == null,
        )
        var counted = 0L
        val huge = object : ByteArrayInputStream(
            ByteArray(10 * 1024 * 1024) { 1 },
        ) {
            override fun read(b: ByteArray): Int {
                val n = super.read(b)
                if (n > 0) counted += n
                return n
            }
        }
        check(
            "file 10 MB dừng ngay sau trần, không đọc hết",
            StickerPackDownloader.readCappedStream(huge, cap) ==
                null && counted <= cap + 16384,
        )
        println("INFO F2 byte đã đọc khi vượt trần=$counted")
        check(
            "tên xem trước độc bị loại trước khi tải",
            StickerPackDownloader.fetchRemotePreview(
                "../evil.webp",
            ) == null &&
                StickerPackDownloader.fetchRemotePreview(
                    "evil.webp",
                ) == null,
        )

        tmp.deleteRecursively()
        println("PacksHarness failures=$failures")
        if (failures > 0) kotlin.system.exitProcess(1)
    }
}
