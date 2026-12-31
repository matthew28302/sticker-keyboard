import android.content.Context
import com.meowlish.stickerkeyboard.stickers.StickerImporter
import com.meowlish.stickerkeyboard.stickers.StickerStore
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import kotlin.system.exitProcess

/**
 * Harness JVM v4.0 (tester độc lập): import NHIỀU zip cùng lúc.
 *
 * Gọi thẳng API thật StickerImporter.importMultipleZips mà UI
 * v4.0 dùng: mỗi file zip một nhóm riêng tên suy từ tên file của
 * CHÍNH file đó, lỗi một file không chặn file sau, callback tiến
 * độ + kết quả từng file giữ nguyên thứ tự để UI tổng kết.
 * Phần picker/tiến độ/tổng kết trên UI thật được kiểm bằng
 * assert source trong tests/multi_zip_v40_test.py (harness JVM
 * không có Android UI).
 *
 * Đầu vào (python chuẩn bị zip THẬT từ sticker thật):
 *   args[0] = thư mục chứa các batch con + manifest.tsv +
 *             expected_groups.tsv + expected_gif_hashes.txt
 * manifest.tsv: batch \t tênFile \t importedKỳVọng \t nhómKỳVọng
 *               \t expectError(0/1)
 *   importedKỳVọng = -1 nghĩa là file phải lỗi/không nhập được
 *   và không được tạo nhóm.
 * expected_groups.tsv: tênNhóm \t sốSticker \t sốGif (cuối cùng)
 */

private var passed = 0
private var failed = 0

private fun check(name: String, cond: Boolean, detail: String = "") {
    if (cond) {
        passed++
        println("PASS $name")
    } else {
        failed++
        println("FAIL $name $detail")
    }
}

private class TestContext(root: File) : Context() {
    override val filesDir: File = root
}

private data class FileResult(
    val fileName: String,
    val groupName: String?,
    val imported: Int,
    val skipped: Int,
    val error: String?,
)

/** Gọi API thật importMultipleZips, ghi lại tiến độ từng file. */
private fun importManyZips(
    context: Context,
    files: List<File>,
    progress: MutableList<String>,
): List<FileResult> {
    val sources = files.map { file ->
        StickerImporter.ZipSource(file.name) {
            FileInputStream(file)
        }
    }
    val result = StickerImporter.importMultipleZips(
        context, sources, "Sticker của tôi",
        onProgress = { index, total, fileName, group ->
            progress += "$index/$total:$fileName->$group"
        },
    )
    check(
        "tong ket success+failure = so file (${files.size})",
        result.successCount + result.failureCount == files.size &&
            result.totalImported ==
            result.outcomes.sumOf { it.imported },
        "result=$result",
    )
    return result.outcomes.map { o ->
        FileResult(
            o.fileName, o.groupName, o.imported, o.skipped,
            if (o.status == StickerImporter.ZipStatus.FAILED) {
                "FAILED:" + o.failure
            } else {
                null
            },
        )
    }
}

private fun sha256(file: File): String =
    MessageDigest.getInstance("SHA-256")
        .digest(file.readBytes())
        .joinToString("") { "%02x".format(it) }

fun main(args: Array<String>) {
    val fixture = File(args[0])
    val root = File(
        System.getProperty("java.io.tmpdir"),
        "multi-zip-v40-" + System.nanoTime(),
    ).apply { mkdirs() }
    val context = TestContext(root)
    try {
        // Tên nhóm từ tên file: các dạng bắt buộc của v4.0.
        val nameCases = listOf(
            "meowlish-sticker-import-mofusand.zip" to "Mofusand",
            "meowlish-sticker-import-mofusand (1).zip" to "Mofusand",
            "Sanrio (1).zip" to "Sanrio",
            "Peach Goma - them (2).zip" to "Peach Goma Them",
            "bubu_dudu.zip" to "Bubu Dudu",
            "vit-trang-heo-hong.zip" to "Vit Trang Heo Hong",
            "meowlish-sticker-import-loopy-hong.zip" to "Loopy Hong",
            "sticker.zip" to null,
        )
        for ((fileName, expected) in nameCases) {
            val actual =
                StickerImporter.groupNameFromFileName(fileName)
            check(
                "ten nhom '$fileName' -> $expected",
                actual == expected, "thuc te=$actual",
            )
        }

        val sigBefore = StickerStore.myStickersSignature(context)

        // Chạy từng batch theo manifest, giữ nguyên thứ tự file.
        val lines = File(fixture, "manifest.tsv")
            .readLines().filter { it.isNotBlank() }
        val batches = linkedMapOf<String, MutableList<List<String>>>()
        for (line in lines) {
            val parts = line.split("\t")
            batches.getOrPut(parts[0]) { mutableListOf() } += parts
        }
        for ((batch, rows) in batches) {
            val files = rows.map { File(File(fixture, batch), it[1]) }
            val progress = mutableListOf<String>()
            val results = importManyZips(context, files, progress)
            check(
                "batch $batch: tien do du tung file dung thu tu",
                progress.size == rows.size &&
                    progress.withIndex().all { (i, line) ->
                        line.startsWith(
                            "${i + 1}/${rows.size}:" +
                                rows[i][1] + "->",
                        )
                    },
                "progress=$progress",
            )
            check(
                "batch $batch: du ket qua tung file (${rows.size})",
                results.size == rows.size,
                "results=${results.size}",
            )
            for ((row, result) in rows.zip(results)) {
                val expectedImported = row[2].toInt()
                val expectedGroup = row[3]
                val expectError = row[4] == "1"
                if (expectError) {
                    check(
                        "batch $batch '${row[1]}' loi rieng, " +
                            "khong nhap, khong chan file khac",
                        result.imported == 0 &&
                            result.error != null,
                        "result=$result",
                    )
                } else {
                    check(
                        "batch $batch '${row[1]}' -> nhom " +
                            "'$expectedGroup' +$expectedImported",
                        result.error == null &&
                            result.imported == expectedImported &&
                            result.groupName == expectedGroup,
                        "result=$result",
                    )
                }
            }
            // Sau mỗi batch: không nhóm rỗng trên đĩa (kể cả thư
            // mục thô, getImportedGroups tự lọc rỗng nên phải soi
            // thẳng thư mục gốc nhập).
            val importedRoot = File(
                File(root, "stickers"), "imported",
            )
            val emptyDirs = importedRoot.listFiles()
                ?.filter { it.isDirectory }
                ?.filter { dir ->
                    dir.listFiles()?.none {
                        it.isFile && it.extension.lowercase() in
                            setOf("png", "webp", "gif", "jpg", "jpeg")
                    } ?: true
                }?.map { it.name } ?: emptyList()
            check(
                "batch $batch: khong nhom rong tren dia",
                emptyDirs.isEmpty(), "empty=$emptyDirs",
            )
        }

        // Trạng thái cuối: đúng tập nhóm/số sticker/số GIF.
        val groups = StickerStore.getImportedGroups(context)
        val actualGroups = groups.associate {
            it.name to (it.stickers.size to it.stickers.count { s ->
                s.file.extension.lowercase() == "gif"
            })
        }
        val expectedGroups = File(fixture, "expected_groups.tsv")
            .readLines().filter { it.isNotBlank() }
            .associate {
                val p = it.split("\t")
                p[0] to (p[1].toInt() to p[2].toInt())
            }
        check(
            "cuoi cung dung ${expectedGroups.size} nhom, " +
                "dung ten/so sticker/so gif",
            actualGroups == expectedGroups,
            "actual=$actualGroups expected=$expectedGroups",
        )
        for ((name, counts) in expectedGroups) {
            check(
                "nhom '$name' = ${counts.first} sticker " +
                    "(${counts.second} gif)",
                actualGroups[name] == counts,
                "actual=${actualGroups[name]}",
            )
        }

        // GIF giữ nguyên byte gốc (hash trùng sticker thật trong zip).
        val expectedGifHashes = File(
            fixture, "expected_gif_hashes.txt",
        ).readLines().filter { it.isNotBlank() }.toSet()
        val actualGifHashes = groups.flatMap { it.stickers }
            .filter { it.file.extension.lowercase() == "gif" }
            .map { sha256(it.file) }.toSet()
        check(
            "GIF giu nguyen byte goc (${expectedGifHashes.size} file)",
            actualGifHashes == expectedGifHashes,
            "actual=$actualGifHashes expected=$expectedGifHashes",
        )

        // ---------- Nhóm theo TÊN BỘ đóng gói (v4.0) ----------
        // Python đưa danh sách 807 tên file asset thật; kiểm
        // bundledPackOf thật: mọi sticker thuộc đúng một bộ có
        // tên, không bộ cảm xúc, không rơi "Khác", bộ AI gen
        // Meowlish có tên tự đặt, file tải thêm/import không
        // lọt vào chip bộ đóng gói.
        val bundledNames = File(fixture, "bundled_names.txt")
            .readLines().filter { it.isNotBlank() }
        val emotionLabels = setOf(
            "Cười / hài", "Dễ thương", "Yêu thương",
            "Buồn / khóc", "Giận", "Sốc / ngạc nhiên",
            "Ngủ / mệt", "Suy nghĩ", "Ngầu", "Chào / OK",
            "Ăn uống", "Đi làm / học", "Chúc mừng", "Kèm chữ",
        )
        val packCounts = bundledNames
            .groupingBy { StickerStore.bundledPackOf(it) }
            .eachCount()
        for ((packId, count) in packCounts.toSortedMap()) {
            println(
                "PACKCOUNT $packId\t" +
                    StickerStore.bundledPackLabel(packId) +
                    "\t$count",
            )
        }
        check(
            "sticker dong goi deu thuoc mot bo co ten",
            bundledNames.isNotEmpty() &&
                packCounts.values.sum() == bundledNames.size &&
                "" !in packCounts &&
                packCounts.keys.all {
                    it in StickerStore.BUNDLED_PACK_LABELS
                },
            "packs=$packCounts",
        )
        check(
            "khong sticker nao roi vao bo Khac (chua dat ten bo)",
            (packCounts["khac"] ?: 0) == 0,
            "khac=${packCounts["khac"]}",
        )
        val labels = StickerStore.BUNDLED_PACK_LABELS.values
        check(
            "ten bo dong goi: khong trung, khong trong, " +
                "khong phai ten cam xuc",
            labels.size == labels.toSet().size &&
                labels.all { it.isNotBlank() } &&
                labels.none { it in emotionLabels },
            "labels=$labels",
        )
        check(
            "bo AI gen co ten tu dat Meowlish AI, co sticker",
            StickerStore.BUNDLED_PACK_LABELS["meowlish-ai"] ==
                "Meowlish AI" &&
                (packCounts["meowlish-ai"] ?: 0) > 0,
            "count=${packCounts["meowlish-ai"]}",
        )
        check(
            "file tai them/import khong lot chip bo dong goi",
            StickerStore.bundledPackOf(
                "packdl_cuoi_cinnamoroll-01.webp",
            ) == "" &&
                StickerStore.bundledPackOf(
                    "imp_123_0_abcd1234.png",
                ) == "",
        )

        // Cache bàn phím: dấu hiệu Của tôi phải đổi sau import để
        // panel bỏ cache, hiện nhóm mới không cần khởi động lại.
        val sigAfter = StickerStore.myStickersSignature(context)
        check(
            "myStickersSignature doi sau import nhieu zip",
            sigAfter != sigBefore && sigAfter.isNotBlank(),
            "before=$sigBefore after=$sigAfter",
        )
    } finally {
        root.deleteRecursively()
    }
    println("RESULT passed=$passed failed=$failed")
    if (failed > 0) exitProcess(1)
}
