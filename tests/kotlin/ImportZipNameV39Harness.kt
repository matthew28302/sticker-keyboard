import android.content.Context
import com.meowlish.stickerkeyboard.stickers.StickerImporter
import com.meowlish.stickerkeyboard.stickers.StickerStore
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO
import kotlin.system.exitProcess

/**
 * Harness JVM v3.9 mảng import: tên nhóm tự suy từ tên file zip
 * (nhiều dạng tên thật) + import zip thật vào thư mục tạm:
 * trùng tên khác hoa/thường gộp một nhóm, nhập lại cùng zip
 * không nhân đôi, nhập hỏng không đụng sticker cũ, nhóm mới
 * hỏng bị dọn, hai tên khác nhau trùng slug không ghi đè nhau.
 * Chạy qua tests/import_zip_name_v39_test.py.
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

private fun pngBytes(color: Color, size: Int = 64): ByteArray {
    val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    g.color = color
    g.fillRect(4, 4, size - 8, size - 8)
    g.dispose()
    val out = ByteArrayOutputStream()
    ImageIO.write(img, "png", out)
    return out.toByteArray()
}

private fun zipBytes(entries: List<Pair<String, ByteArray>>): ByteArray {
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { zip ->
        for ((name, bytes) in entries) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(bytes)
            zip.closeEntry()
        }
    }
    return out.toByteArray()
}

fun main() {
    // ---------- Tên nhóm từ tên file zip ----------
    val cases: List<Pair<String, String?>> = listOf(
        // Ca user nêu: bỏ tiền tố kỹ thuật meowlish-sticker-import-
        "meowlish-sticker-import-mofusand.zip" to "Mofusand",
        "mofusand.zip" to "Mofusand",
        "Mofusand.zip" to "Mofusand",
        "MOFUSAND.zip" to "Mofusand",
        "Mofusand_Stickers_Pack.zip" to "Mofusand",
        "sticker-pack-loopy-tho.zip" to "Loopy Tho",
        "meowlish-sticker-import-trung-bac-thao-xanh.zip" to
            "Trung Bac Thao Xanh",
        "Trứng-Bắc-Thảo-Xanh.zip" to "Trứng Bắc Thảo Xanh",
        "mèo trắng nơ hồng.zip" to "Mèo Trắng Nơ Hồng",
        "bubu-dudu (1).zip" to "Bubu Dudu",
        "bubu-dudu (2).zip" to "Bubu Dudu",
        "chiikawa_copy.zip" to "Chiikawa",
        "mofusand-v2.zip" to "Mofusand",
        "mofusand-20261218.zip" to "Mofusand",
        "BT21-stickers.zip" to "BT21",
        "cute-cat-emoji-pack.zip" to "Cute Cat",
        "MofusandStickers.zip" to "Mofusand",
        "mofusand.telegram.zip" to "Mofusand",
        "mofusand.tar.gz" to "Mofusand",
        "mofusand%20cat.zip" to "Mofusand Cat",
        "/storage/emulated/0/Download/mofusand.zip" to "Mofusand",
        "meowlish-sticker-import-mofusand (1).zip" to "Mofusand",
        // Toàn từ kỹ thuật: null để dùng tên đã nhớ/mặc định.
        "sticker.zip" to null,
        "stickers.zip" to null,
        "meowlish-sticker-import.zip" to null,
        "download.zip" to null,
        "IMG_20261218.zip" to null,
        ".zip" to null,
        "" to null,
    )
    for ((fileName, expected) in cases) {
        val actual = StickerImporter.groupNameFromFileName(fileName)
        check(
            "ten nhom '$fileName' -> $expected",
            actual == expected,
            "thuc te=$actual",
        )
    }

    // ---------- Import zip thật ----------
    val root = File(
        System.getProperty("java.io.tmpdir"),
        "import-v39-" + System.nanoTime(),
    ).apply { mkdirs() }
    val context = TestContext(root)
    try {
        val red = pngBytes(Color.RED)
        val green = pngBytes(Color.GREEN)
        val blue = pngBytes(Color.BLUE)
        val yellow = pngBytes(Color.YELLOW)
        val zip1 = zipBytes(
            listOf(
                "mofusand/01.png" to red,
                "mofusand/02.png" to green,
                "03.png" to blue,
                "readme.txt" to "khong phai anh".toByteArray(),
            ),
        )

        // 1) Nhập lần đầu: tên nhóm suy từ tên file zip.
        val group1 = StickerImporter.groupNameFromFileName(
            "meowlish-sticker-import-mofusand.zip",
        )!!
        val r1 = StickerImporter.importStreams(
            context, group1,
            listOf("mofusand.zip" to ByteArrayInputStream(zip1)),
        )
        check(
            "nhap zip lan dau vao nhom Mofusand, 3 sticker",
            r1.groupName == "Mofusand" && r1.imported == 3,
            "r1=$r1",
        )

        // 2) Nhập lại cùng zip, tên khác hoa/thường: gộp nhóm cũ,
        // không nhân đôi, không mất sticker, tên báo đúng bản lưu.
        val r2 = StickerImporter.importStreams(
            context, "mofusand",
            listOf("mofusand.zip" to ByteArrayInputStream(zip1)),
        )
        var groups = StickerStore.getImportedGroups(context)
        check(
            "nhap lai cung zip khong nhan doi, mot nhom duy nhat",
            r2.imported == 0 && r2.groupName == "Mofusand" &&
                groups.size == 1 &&
                groups[0].name == "Mofusand" &&
                groups[0].stickers.size == 3,
            "r2=$r2 groups=${groups.map { it.name to it.stickers.size }}",
        )

        // 3) Zip khác cùng bộ (tên viết hoa hết) thêm sticker mới
        // vào cùng nhóm.
        val zip2 = zipBytes(listOf("04.png" to yellow))
        val r3 = StickerImporter.importStreams(
            context, "MOFUSAND",
            listOf("MOFUSAND.zip" to ByteArrayInputStream(zip2)),
        )
        groups = StickerStore.getImportedGroups(context)
        check(
            "zip cung bo them vao nhom cu, tong 4 sticker",
            r3.imported == 1 && groups.size == 1 &&
                groups[0].stickers.size == 4,
            "r3=$r3 groups=${groups.map { it.name to it.stickers.size }}",
        )

        // 4) Nhập hỏng vào nhóm đã có: sticker cũ nguyên vẹn (B1).
        val junkZip = zipBytes(
            listOf("x.txt" to "rac".toByteArray()),
        )
        val r4 = StickerImporter.importStreams(
            context, "Mofusand",
            listOf("junk.zip" to ByteArrayInputStream(junkZip)),
        )
        groups = StickerStore.getImportedGroups(context)
        check(
            "nhap hong khong dung sticker cu",
            r4.imported == 0 && groups.size == 1 &&
                groups[0].stickers.size == 4,
            "r4=$r4 groups=${groups.map { it.name to it.stickers.size }}",
        )

        // 5) Nhóm mới mà nhập hỏng: không để lại nhóm rỗng.
        val r5 = StickerImporter.importStreams(
            context, "Nhóm Hỏng",
            listOf("junk.zip" to ByteArrayInputStream(junkZip)),
        )
        groups = StickerStore.getImportedGroups(context)
        check(
            "nhom moi nhap hong bi don, khong nhom rong",
            r5.imported == 0 && groups.size == 1,
            "r5=$r5 groups=${groups.map { it.name }}",
        )

        // 6) Hai tên khác nhau trùng slug thư mục: hai nhóm riêng,
        // không ghi đè mất sticker của nhau.
        val zipA = zipBytes(listOf("a.png" to red))
        val zipB = zipBytes(listOf("b.png" to green))
        StickerImporter.importStreams(
            context, "Mèo!",
            listOf("a.zip" to ByteArrayInputStream(zipA)),
        )
        StickerImporter.importStreams(
            context, "Mèo?",
            listOf("b.zip" to ByteArrayInputStream(zipB)),
        )
        groups = StickerStore.getImportedGroups(context)
        val meoGroups = groups.filter { it.name.startsWith("Mèo") }
        check(
            "trung slug van hai nhom rieng, du sticker",
            meoGroups.size == 2 &&
                meoGroups.all { it.stickers.size == 1 },
            "groups=${groups.map { it.name to it.stickers.size }}",
        )
    } finally {
        root.deleteRecursively()
    }

    println("RESULT passed=$passed failed=$failed")
    if (failed > 0) exitProcess(1)
}
