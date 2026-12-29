import com.meowlish.stickerkeyboard.stickers.RecentStickers
import com.meowlish.stickerkeyboard.stickers.StickerDedupe
import com.meowlish.stickerkeyboard.stickers.StickerGroups

private var failures = 0
private var checks = 0

private fun check(name: String, cond: Boolean, detail: String = "") {
    checks++
    if (cond) {
        println("PASS $name")
    } else {
        failures++
        println("FAIL $name $detail")
    }
}

fun main() {
    val bundled = StickerGroups.Source.BUNDLED
    val downloaded = StickerGroups.Source.DOWNLOADED
    val imported = StickerGroups.Source.IMPORTED
    val created = StickerGroups.Source.CREATED

    // Hàng cha tab Sticker v6.5: Ghim đầu tiên, trước Gần đây, không
    // còn chip cha Của (Của tôi là tab riêng).
    check(
        "hang cha Gan day dau truoc Ghim, khong chip Cua",
        StickerGroups.PARENTS.map { it.id } == listOf(
            "pinned", "recent", "cat", "dog", "meme", "cute",
            "animal", "ai",
        ) && StickerGroups.PARENTS.first().chipLabel == "Ghim",
        "got=${StickerGroups.PARENTS.map { it.id }}",
    )

    // Peach Goma + Mochi Peach cùng nhân vật: mọi biến thể
    // tên gộp một bộ Mochi Peach duy nhất.
    val peachVariants = listOf(
        "peach-goma" to "Peach Goma",
        "gomapeach" to "Goma Peach",
        "peachgoma" to "Peach&Goma",
        "PeachGoma" to "PeachGoma",
        "peach-goma-2" to "peachgoma them",
        "mochi" to "Mochi Peach",
        "mochipeach" to "MochiPeach",
        "mochi-peach-them" to "Mochi Peach thêm",
    )
    for ((id, label) in peachVariants) {
        check(
            "gop $label -> Mochi Peach",
            StickerGroups.canonicalPack(id, label) ==
                (StickerGroups.MOCHI_PACK_ID to "Mochi Peach"),
            "got=${StickerGroups.canonicalPack(id, label)}",
        )
    }
    check(
        "peach/goma dung mot minh khong gop nham",
        StickerGroups.canonicalPack("peach", "Peach").first !=
            StickerGroups.MOCHI_PACK_ID &&
            StickerGroups.canonicalPack("goma", "Goma").first !=
                StickerGroups.MOCHI_PACK_ID &&
            StickerGroups.canonicalPack("dao", "Trái đào peach")
                .first != StickerGroups.MOCHI_PACK_ID,
    )
    // Milk & Mocha khác nhân vật: giữ riêng khỏi Mochi/Bubu,
    // nhưng biến thể của chính nó gộp một bộ.
    check(
        "milk mocha rieng, bien the gop mot",
        StickerGroups.canonicalPack("milk-mocha", "Milk Mocha") ==
            ("merged:milk-mocha" to "Milk & Mocha") &&
            StickerGroups.canonicalPack("milkmocha", "Milk&Mocha")
                .first == "merged:milk-mocha" &&
            StickerGroups.canonicalPack("mochamilk", "Mocha Milk")
                .first == "merged:milk-mocha",
    )
    check(
        "bubu van gop mot",
        StickerGroups.canonicalPack("bubududu", "BubuDudu").first ==
            StickerGroups.BUBU_PACK_ID,
    )

    // Cùng series chắc chắn: Mofusand 1+2 và nhân vật đơn.
    check(
        "mofusand 1+2 gop mot bo",
        StickerGroups.canonicalPack(
            "pack:mofusand", "Mèo Mofusand",
        ) == ("merged:mofusand" to "Mèo Mofusand") &&
            StickerGroups.canonicalPack(
                "pack:mofusand-2", "Mèo Mofusand 2",
            ).first == "merged:mofusand" &&
            StickerGroups.canonicalPack("mofusand2", "Mofusand2")
                .first == "merged:mofusand",
    )
    for ((id, label, merged) in listOf(
        Triple("pusheen", "Pusheen", "merged:pusheen"),
        Triple("pusheen-2", "Pusheen thêm", "merged:pusheen"),
        Triple("pack:capoo", "Mèo xanh Capoo", "merged:capoo"),
        Triple("capoo", "Capoo", "merged:capoo"),
        Triple(
            "pack:cinnamoroll", "Cinnamoroll",
            "merged:cinnamoroll",
        ),
        Triple(
            "pack:chiikawa", "Chiikawa & Hachiware",
            "merged:chiikawa",
        ),
        Triple("chiikawa", "Chiikawa", "merged:chiikawa"),
    )) {
        check(
            "gop $label -> $merged",
            StickerGroups.canonicalPack(id, label).first == merged,
            "got=${StickerGroups.canonicalPack(id, label)}",
        )
    }
    // Gộp lớn giống nhau (user chốt "gom mấy cái giống nhau
    // lại" + chó mèo chung hết): hamster/capybara/shiba/pepe/
    // doge/mèo meme/AI mọi bộ nhỏ thành ít bộ lớn; nhân vật
    // tên riêng khác hẳn vẫn tách.
    for ((id, label, merged) in listOf(
        Triple("sillygoofyhamster", "Silly Goofy Hamster",
            "merged:hamster"),
        Triple("hamsterstg", "HamstersTG", "merged:hamster"),
        Triple("pack:hamster-meme", "Hamster meme",
            "merged:hamster"),
        Triple("hamster", "Hamster", "merged:hamster"),
        Triple("capybaraandco", "Capybara & Co",
            "merged:capybara"),
        Triple("capybara-kapi-pipi", "Capybara Kapi Pipi",
            "merged:capybara"),
        Triple("ai-capybara-chill", "Capybara Chill",
            "meowlish-ai"),
        Triple("ai-shiba-corgi", "Shiba Corgi Meme",
            "meowlish-ai"),
        Triple("ai-dong-vat", "Động vật biểu cảm",
            "meowlish-ai"),
        Triple("meowlish-ai", "Meowlish AI", "meowlish-ai"),
        Triple("pack:shiba", "Chó Shiba", "merged:dog-meme"),
        Triple("meme-doge", "Meme Doge & Cheems",
            "merged:dog-meme"),
        Triple("dogethedog", "Doge The Dog", "merged:dog-meme"),
        Triple("corgi", "Corgi", "merged:dog-meme"),
        Triple("pug-mao", "Pug Mão", "merged:dog-meme"),
        Triple("chihuahua-meme", "Chihuahua Meme",
            "merged:dog-meme"),
        Triple("cho-meme-anh-that", "Chó Meme Ảnh Thật",
            "merged:dog-meme"),
        Triple("meme-pepe", "Meme Pepe", "merged:pepe"),
        Triple("pepetopanim", "Pepetopanim", "merged:pepe"),
        Triple("meme-apu", "Meme Apu", "merged:pepe"),
        Triple("brokencats", "BrokenCats", "merged:cat-meme"),
        Triple("lovekittens", "LoveKittens", "merged:cat-meme"),
        Triple("pack:meo-luna", "Mèo Luna", "merged:cat-meme"),
        Triple("banana-cat", "Banana Cat", "merged:cat-meme"),
        Triple("crying-cat", "Crying Cat", "merged:cat-meme"),
        Triple("meo-meme-viet", "Mèo Meme Việt",
            "merged:cat-meme"),
        Triple("meme-wojak", "Meme Wojak & Soyjak",
            "merged:meme-viet"),
        Triple("be-gai", "Bé Gái Biểu Cảm", "merged:meme-viet"),
        Triple("chill-guy", "Chill Guy", "merged:meme-viet"),
        Triple("lolanimals", "LolAnimals",
            "merged:animal-meme"),
        Triple("raccoonreactions", "Raccoon Reactions",
            "merged:animal-meme"),
        Triple("goose-honk", "Goose Honk", "merged:animal-meme"),
        Triple("gau-truc-meme-viet", "Gấu Trúc Meme Việt",
            "merged:panda"),
        Triple("gau-truc", "Gấu Trúc", "merged:panda"),
        Triple("trung-bac-thao-xanh-v3",
            "Trứng Bắc Thảo Xanh v3", "merged:trung-bac-thao"),
        Triple("loopy-hong", "Loopy Hồng", "merged:loopy"),
        Triple("quby", "Quby", "merged:quby"),
        Triple("qubylin", "Qubylin", "merged:quby"),
        Triple("egg-yolk-2", "Egg Yolk 2", "merged:egg-yolk"),
    )) {
        check(
            "gop lon $label -> $merged",
            StickerGroups.canonicalPack(id, label).first == merged,
            "got=${StickerGroups.canonicalPack(id, label)}",
        )
    }
    // Nhân vật tên riêng khác hẳn giữ riêng, không nuốt vào
    // bộ chung chó/mèo/meme.
    val namedIds = listOf(
        "merged:bubu-dudu" to "Bubu & Dudu",
        StickerGroups.MOCHI_PACK_ID to "Mochi Peach",
        "merged:pusheen" to "Pusheen",
        "merged:capoo" to "Mèo xanh Capoo",
        "merged:mofusand" to "Mèo Mofusand",
        "merged:milk-mocha" to "Milk & Mocha",
        "merged:cat-meme" to "Mèo meme",
        "merged:dog-meme" to "Chó meme",
    ).map { (id, label) ->
        StickerGroups.canonicalPack(id, label).first
    }
    check(
        "nhan vat ten rieng giu rieng",
        namedIds.distinct().size == namedIds.size,
        "ids=$namedIds",
    )
    // Ghim/lựa chọn cũ của bộ nhỏ chuyển sang bộ gộp lớn.
    check(
        "ghim cu bo nho chuyen bo gop lon",
        StickerGroups.canonicalPinId("brokencats") ==
            "merged:cat-meme" &&
            StickerGroups.canonicalPinId("pack:shiba") ==
                "merged:dog-meme" &&
            StickerGroups.canonicalPinId("ai-dong-vat") ==
                "meowlish-ai" &&
            StickerGroups.canonicalPinId("hamsterstg") ==
                "merged:hamster",
    )
    // Tìm tên cũ ra bộ gộp lớn.
    check(
        "tim ten cu ra bo gop lon",
        StickerGroups.matchesSearch(
            "banana", "merged:cat-meme", "Mèo meme",
            setOf(bundled, imported),
        ) && StickerGroups.matchesSearch(
            "shiba", "merged:dog-meme", "Chó meme",
            setOf(bundled, downloaded),
        ) && StickerGroups.matchesSearch(
            "capybara chill", "meowlish-ai", "Meowlish AI",
            setOf(bundled),
        ),
    )

    // Tách nguồn: import thủ công chỉ ở Của tôi.
    val trungSources = setOf(imported)
    check(
        "trung bac thao import chi Cua toi",
        !StickerGroups.inParent(
            "cute", "trung-bac-thao-xanh",
            "Trứng Bắc Thảo Xanh", trungSources,
            listOf("trung-bac-thao-xanh"),
        ) && !StickerGroups.inParent(
            "pinned", "trung-bac-thao-xanh",
            "Trứng Bắc Thảo Xanh", trungSources,
            listOf("trung-bac-thao-xanh"),
        ) && StickerGroups.inParent(
            "mine", "trung-bac-thao-xanh",
            "Trứng Bắc Thảo Xanh", trungSources, emptyList(),
        ) && StickerGroups.isMineOnly(trungSources) &&
            !StickerGroups.isAvailable(trungSources),
    )
    // Bộ gộp có đóng gói + import: bộ có sẵn ở Sticker gồm
    // đủ, không hiện lại ở Của tôi.
    val mochiSources = setOf(bundled, imported)
    check(
        "mochi dong goi+import chi Sticker, ghim duoc",
        StickerGroups.inParent(
            "cute", StickerGroups.MOCHI_PACK_ID, "Mochi Peach",
            mochiSources, emptyList(),
        ) && !StickerGroups.inParent(
            "mine", StickerGroups.MOCHI_PACK_ID, "Mochi Peach",
            mochiSources, emptyList(),
        ) && StickerGroups.inParent(
            "pinned", StickerGroups.MOCHI_PACK_ID, "Mochi Peach",
            mochiSources, listOf(StickerGroups.MOCHI_PACK_ID),
        ) && StickerGroups.isAvailable(mochiSources) &&
            !StickerGroups.isMineOnly(mochiSources),
    )
    check(
        "tai them o Sticker, tu tao o Cua toi, recent khong bo",
        StickerGroups.inParent(
            "cat", "merged:mofusand", "Mèo Mofusand",
            setOf(downloaded), emptyList(),
        ) && !StickerGroups.inParent(
            "mine", "merged:mofusand", "Mèo Mofusand",
            setOf(downloaded), emptyList(),
        ) && StickerGroups.inParent(
            "mine", "mine", "Tự tạo", setOf(created),
            emptyList(),
        ) && !StickerGroups.inParent(
            "recent", StickerGroups.MOCHI_PACK_ID, "Mochi Peach",
            mochiSources, emptyList(),
        ),
    )
    // Import cùng nhân vật nhưng chưa có bản có sẵn: vẫn chỉ
    // Của tôi (Pusheen import), không lọt nhóm Mèo Sticker.
    check(
        "pusheen import-only chi Cua toi",
        !StickerGroups.inParent(
            "cat", "merged:pusheen", "Pusheen",
            setOf(imported), listOf("merged:pusheen"),
        ) && StickerGroups.inParent(
            "mine", "merged:pusheen", "Pusheen",
            setOf(imported), emptyList(),
        ),
    )

    // Ghim cũ chuyển sang bộ gộp.
    check(
        "ghim peach goma/mofusand-2 chuyen bo gop",
        StickerGroups.canonicalPinId("peach-goma") ==
            StickerGroups.MOCHI_PACK_ID &&
            StickerGroups.canonicalPinId(
                "peachgoma", "Peach Goma",
            ) == StickerGroups.MOCHI_PACK_ID &&
            StickerGroups.canonicalPinId("pack:mofusand-2") ==
                "merged:mofusand" &&
            StickerGroups.canonicalPinId("trung-bac-thao-xanh") ==
                "merged:trung-bac-thao",
    )

    // Tìm kiếm: tên cũ ra bộ gộp, nguồn theo nơi hiện.
    for (query in listOf(
        "peach goma", "peachgoma", "goma peach", "gomapeach",
        "mochi peach", "mochipeach",
    )) {
        check(
            "tim '$query' ra Mochi Peach",
            StickerGroups.matchesSearch(
                query, StickerGroups.MOCHI_PACK_ID,
                "Mochi Peach", mochiSources,
            ),
        )
    }
    check(
        "tim import khong keo bo co san, tai them/ai dung",
        !StickerGroups.matchesSearch(
            "import", StickerGroups.MOCHI_PACK_ID,
            "Mochi Peach", mochiSources,
        ) && StickerGroups.matchesSearch(
            "tai them", "merged:mofusand", "Mèo Mofusand",
            setOf(downloaded),
        ) && StickerGroups.matchesSearch(
            "ai", "meowlish-ai", "Meowlish AI",
            setOf(bundled),
        ) && !StickerGroups.matchesSearch(
            "ai", "merged:mofusand", "Mèo Mofusand",
            setOf(downloaded),
        ) && StickerGroups.matchesSearch(
            "trung bac thao", "trung-bac-thao-xanh",
            "Trứng Bắc Thảo Xanh", trungSources,
        ),
    )

    // Chip con tên ngắn, không số/badge; 📌 ẩn trong Ghim.
    check(
        "chip ngan khong so badge",
        StickerGroups.chipLabel(
            "merged:mofusand", "Mèo Mofusand",
            pinned = false, inPinnedParent = false,
        ) == "Mofusand" &&
            StickerGroups.chipLabel(
                StickerGroups.MOCHI_PACK_ID, "Mochi Peach",
                pinned = true, inPinnedParent = true,
            ) == "Mochi Peach" &&
            StickerGroups.chipLabel(
                StickerGroups.MOCHI_PACK_ID, "Mochi Peach",
                pinned = true, inPinnedParent = false,
            ) == "📌 Mochi Peach" &&
            StickerGroups.shortLabel(
                "trung-bac-thao-xanh", "Bộ Trứng Bắc Thảo Xanh",
            ) == "Trứng Bắc Thảo Xanh" &&
            StickerGroups.shortLabel(
                "ai-dong-vat", "Động vật biểu cảm",
            ) == "Động vật",
    )

    // Gần đây: thứ tự, dedupe, trần, restart, rỗng, prune.
    var recent = emptyList<String>()
    check("gan day rong", recent.isEmpty() &&
        RecentStickers.decode(null).isEmpty() &&
        RecentStickers.decode("").isEmpty())
    recent = RecentStickers.add(recent, "/a/1.webp")
    recent = RecentStickers.add(recent, "/a/2.gif")
    recent = RecentStickers.add(recent, "/a/3.png")
    check(
        "gan day moi nhat truoc",
        recent == listOf("/a/3.png", "/a/2.gif", "/a/1.webp"),
        "got=$recent",
    )
    recent = RecentStickers.add(recent, "/a/1.webp")
    check(
        "gui lai tu gan day chi doi thu tu khong trung",
        recent == listOf("/a/1.webp", "/a/3.png", "/a/2.gif"),
        "got=$recent",
    )
    val restarted = RecentStickers.decode(
        RecentStickers.encode(recent),
    )
    check("gan day nho qua restart", restarted == recent)
    var capped = emptyList<String>()
    for (i in 1..80) {
        capped = RecentStickers.add(capped, "/a/$i.webp")
    }
    check(
        "gan day tran 60, cu nhat roi ra",
        capped.size == RecentStickers.MAX_RECENT &&
            capped.first() == "/a/80.webp" &&
            capped.last() == "/a/21.webp",
        "size=${capped.size} last=${capped.lastOrNull()}",
    )
    check(
        "gan day prune file da xoa + duong dan la",
        RecentStickers.prune(recent) { it != "/a/3.png" } ==
            listOf("/a/1.webp", "/a/2.gif") &&
            RecentStickers.decode(
                RecentStickers.encode(
                    listOf("/a/x\\ny.webp", "/a/1.webp"),
                ),
            ) == listOf("/a/x\\ny.webp", "/a/1.webp") &&
            RecentStickers.add(recent, "  ") == recent,
    )

    // Dedupe giữ nguyên v4.4: hệt/gần gộp, động khác frame
    // giữ cả hai, ưu tiên bản động.
    fun candidate(
        key: String, sha: String, animated: Boolean = false,
        frameCount: Int = 1, delay: String = "",
        fill: Int = 100,
    ) = StickerDedupe.Candidate(
        key = key, packId = "p", source = "import",
        sourceRank = 2, animated = animated,
        frameCount = frameCount, delaySignature = delay,
        width = 384, height = 384, fileSize = 1000,
        sha256 = sha,
        fingerprint = ByteArray(
            StickerDedupe.FINGERPRINT_BYTES,
        ) { fill.toByte() },
    )
    val exact = StickerDedupe.dedupe(
        listOf(
            candidate("a", "sha1"),
            candidate("b", "sha1"),
            candidate("c", "sha2", fill = 220),
        ),
    )
    check(
        "dedupe trung het giu mot",
        exact.keptKeys.size == 2 && exact.exactMerged == 1,
        "kept=${exact.keptKeys}",
    )
    val animatedKept = StickerDedupe.dedupe(
        listOf(
            candidate(
                "gif1", "s1", animated = true, frameCount = 10,
                delay = "100,100",
            ),
            candidate(
                "gif2", "s2", animated = true, frameCount = 12,
                delay = "100,100",
            ),
            candidate("still", "s3"),
        ),
    )
    check(
        "dedupe dong khac frame giu ca hai, dong thang tinh",
        "gif1" in animatedKept.keptKeys &&
            "gif2" in animatedKept.keptKeys &&
            "still" !in animatedKept.keptKeys,
        "kept=${animatedKept.keptKeys}",
    )

    // ---- Vòng tester: 2a tải thêm chưa tải, 2b mồ côi,
    // 3 Gần đây canonical, 5 selection (source test) ----
    val downloadCatalog = listOf(
        "mofusand" to "Mèo Mofusand",
        "mofusand-2" to "Mèo Mofusand 2",
        "cinnamoroll" to "Cinnamoroll",
        "capoo" to "Mèo xanh Capoo",
    )
    check(
        "tim mofusand chua tai goi y tai them mot bo",
        StickerGroups.downloadableSearchHints(
            "mofusand", downloadCatalog, emptySet(),
        ) == listOf("merged:mofusand" to "Mèo Mofusand") &&
            StickerGroups.downloadableSearchHints(
                "cinnamoroll", downloadCatalog, emptySet(),
            ) == listOf(
                "merged:cinnamoroll" to "Cinnamoroll",
            ),
    )
    check(
        "da tai mot phan thi khong goi y nua",
        StickerGroups.downloadableSearchHints(
            "mofusand", downloadCatalog, setOf("mofusand"),
        ).isEmpty() &&
            StickerGroups.downloadableSearchHints(
                "xyz la", downloadCatalog, emptySet(),
            ).isEmpty(),
    )
    check(
        "bo co san Khac/ten la fallback Cute khong mo coi",
        StickerGroups.topicParentOf(
            "Khác", "khac", setOf(bundled),
        ) == "cute" &&
            StickerGroups.topicParentOf(
                "Bo La Xyz", "pack:bo-la-xyz", setOf(downloaded),
            ) == "cute" &&
            StickerGroups.inParent(
                "cute", "khac", "Khác", setOf(bundled),
                emptyList(),
            ) && !StickerGroups.inParent(
                "mine", "khac", "Khác", setOf(bundled),
                emptyList(),
            ) &&
            StickerGroups.topicParentOf(
                "Bo La Xyz", "bo-la-xyz", setOf(imported),
            ) == "mine",
    )
    val klipyWebp = "/cache/klipy/abc123_webp.webp"
    val klipyGif = "/cache/klipy/abc123_gif.gif"
    check(
        "gan day klipy webp+gif cung id mot o",
        RecentStickers.canonicalKey(klipyWebp) ==
            RecentStickers.canonicalKey(klipyGif) &&
            RecentStickers.add(
                RecentStickers.add(emptyList(), klipyWebp),
                klipyGif,
            ) == listOf(klipyGif) &&
            RecentStickers.canonicalize(
                listOf(klipyGif, klipyWebp),
            ) { it } == listOf(klipyGif) &&
            RecentStickers.canonicalKey(
                "/stickers/imported/x_webp.webp",
            ) == "/stickers/imported/x_webp.webp",
    )
    val dedupeMap = StickerDedupe.dedupe(
        listOf(
            candidate("kept", "sha-kept"),
            candidate("dup-exact", "sha-kept"),
            candidate("dup-near", "sha-near"),
        ),
    )
    // Ranking ngang nhau khóa nhỏ thắng: dup-exact là bản
    // giữ lại, kept/dup-near đều map về nó (chuỗi resolve).
    fun resolveKept(path: String): String {
        var current = path
        while (true) {
            current = dedupeMap.mergedInto[current] ?: return current
        }
    }
    check(
        "dedupe map ban loai sang ban giu, gan day mot o",
        dedupeMap.keptKeys == setOf("dup-exact") &&
            dedupeMap.mergedInto["kept"] == "dup-exact" &&
            dedupeMap.mergedInto["dup-near"] == "dup-exact" &&
            RecentStickers.canonicalize(
                listOf("dup-near", "kept", "dup-exact"),
            ) { resolveKept(it) } == listOf("dup-exact"),
        "mergedInto=${dedupeMap.mergedInto}",
    )
    // Khử trùng pose masked v4.5: cùng pose lệch màu/viền
    // nhẹ gộp một, pose khác hẳn giữ cả hai; bản động thắng.
    val poseDup = StickerDedupe.dedupe(
        listOf(
            candidate("pose-a", "sha-pa", fill = 100),
            candidate("pose-b", "sha-pb", fill = 104),
            candidate("pose-c", "sha-pc", fill = 160),
        ),
    )
    check(
        "pose gan trung masked gop, pose khac giu",
        poseDup.keptKeys.size == 2 &&
            StickerDedupe.maskedScore(
                candidate("x", "s", fill = 100).fingerprint!!,
                candidate("y", "s", fill = 104).fingerprint!!,
            ) < StickerDedupe.NEAR_MASKED_THRESHOLD &&
            StickerDedupe.maskedScore(
                candidate("x", "s", fill = 100).fingerprint!!,
                candidate("y", "s", fill = 160).fingerprint!!,
            ) >= StickerDedupe.NEAR_MASKED_THRESHOLD,
        "kept=${poseDup.keptKeys}",
    )
    check(
        "gan day prune rong khong con muc",
        RecentStickers.prune(listOf(klipyWebp)) { false }
            .isEmpty(),
    )

    println("checks=$checks failures=$failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
