package com.meowlish.stickerkeyboard.stickers

/**
 * Đọc manifest của bộ sticker đã nhập từ trước (v7.5-v7.7)
 * để panel giữ đúng thứ tự bộ. v7.8 bỏ tính năng import
 * Telegram nhưng sticker + manifest đã có trên máy user
 * giữ nguyên, không tự xóa: file manifest cũ tên
 * _telegram_<hash>.json và file sticker tg_... vẫn được
 * nhận diện ở đây. Chỉ đọc, không tải/ghi/xóa gì.
 */
object LegacyImportedManifest {

    private val ORDERED_NAME = Regex(
        "^tg_([0-9a-f]{6})_(\\d{3,})_([0-9a-f]+)\\.([a-z0-9]+)$",
    )

    /**
     * Khóa sắp xếp panel cho file bộ đã nhập từ trước:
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
     * File thuộc bộ đã nhập từ trước: đúng mẫu
     * tg_<hash bộ>_<vị trí>_<uid>.<đuôi>, và khi [setHash]
     * được cho thì phải thuộc đúng bộ đó. File tên lạ của
     * user không bao giờ bị coi là file của bộ cũ.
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
     * Đọc các mục (index, file) từ JSON manifest cũ, không cần org.json (panel + harness thuần dùng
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
     * Thứ tự panel cho khối bộ cũ: sắp theo manifest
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

}
