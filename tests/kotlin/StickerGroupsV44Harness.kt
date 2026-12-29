import com.meowlish.stickerkeyboard.stickers.AnimatedImage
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
    // 8 nhóm cha tab Sticker, Ghim đầu tiên trước Gần đây (v6.5).
    check(
        "8 nhom cha, ghim dau truoc gan day",
        StickerGroups.PARENTS.size == 8 &&
            StickerGroups.PARENTS.first().id == "pinned" &&
            StickerGroups.PARENTS[1].id == "recent",
    )

    // Bảng phân loại 30 bộ đóng gói (25 cũ + 5 AI v4.4).
    val bundled = listOf(
        Triple("meowlish-ai", "Meowlish AI", "ai"),
        Triple("ai-capybara-chill", "Capybara Chill", "ai"),
        Triple("ai-shiba-corgi", "Shiba Corgi Meme", "ai"),
        Triple("ai-meo-van-phong", "Mèo Văn Phòng Lười", "ai"),
        Triple("ai-dong-vat", "Động vật biểu cảm", "ai"),
        Triple("ai-dai-duong", "Đại dương biểu cảm", "ai"),
        Triple("meme-pepe", "Meme Pepe", "meme"),
        Triple("meme-meo", "Meme mèo", "cat"),
        Triple("meme-apu", "Meme Apu", "meme"),
        Triple("meme-wojak", "Meme Wojak & Soyjak", "meme"),
        Triple("meme-doge", "Meme Doge & Cheems", "dog"),
        Triple("meme-khac", "Meme khác", "meme"),
        Triple("lolanimals", "LolAnimals", "animal"),
        Triple("raccoonreactions", "Raccoon Reactions", "animal"),
        Triple("brokencats", "BrokenCats", "cat"),
        Triple("lovekittens", "LoveKittens", "cat"),
        Triple("gatinhuus", "Gatinhuus", "cat"),
        Triple("miaww", "MiawwMiaww", "cat"),
        Triple("capybaraandco", "Capybara & Co", "animal"),
        Triple("sillygoofyhamster", "Silly Goofy Hamster", "animal"),
        Triple("eggyolk", "EggYolk", "cute"),
        Triple("pepetopanim", "Pepetopanim", "meme"),
        Triple("mochi", "Mochi Peach", "cute"),
        Triple("bubu-dudu", "Bubu & Dudu", "cute"),
        Triple("hamsterstg", "HamstersTG", "animal"),
        Triple("memeswithcats", "Memes With Cats", "cat"),
        Triple("dogethedog", "Doge The Dog", "dog"),
        Triple("goose-honk", "Goose Honk", "animal"),
        Triple("cats-memes-tiktok", "Cats Memes TikTok", "cat"),
        Triple("qubylin", "Qubylin", "cute"),
    )
    for ((id, label, parent) in bundled) {
        check(
            "dong goi $id -> $parent",
            StickerGroups.parentOf(label, id) == parent,
            "got=${StickerGroups.parentOf(label, id)}",
        )
    }

    // Bảng phân loại 15 bộ tải thêm.
    val downloaded = listOf(
        Triple("cinnamoroll", "Cinnamoroll", "cute"),
        Triple("meo-meme-anh", "Mèo meme ảnh thật", "cat"),
        Triple("meo-hoa-trang", "Mèo hóa trang", "cat"),
        Triple("mofusand", "Mèo Mofusand", "cat"),
        Triple("mofusand-2", "Mèo Mofusand 2", "cat"),
        Triple("capoo", "Mèo xanh Capoo", "cat"),
        Triple("chiikawa", "Chiikawa & Hachiware", "cute"),
        Triple("vit-ech", "Vịt & ếch meme", "meme"),
        Triple("hamster-meme", "Hamster meme", "animal"),
        Triple("shiba", "Chó Shiba", "dog"),
        Triple("an-uong", "Ăn uống ngon", "cute"),
        Triple("cap-doi", "Cặp đôi yêu thương", "cute"),
        Triple("meme-chu-viet", "Meme chữ Việt", "meme"),
        Triple("shin-kirby", "Shin-chan & Kirby", "cute"),
        Triple("meo-luna", "Mèo Luna", "cat"),
    )
    for ((id, label, parent) in downloaded) {
        check(
            "tai them $id -> $parent",
            StickerGroups.parentOf(label, "pack:$id") == parent,
            "got=${StickerGroups.parentOf(label, "pack:$id")}",
        )
    }

    // Tên nhóm import đa dạng (từ tên zip user đặt).
    val imports = listOf(
        "Capybara" to "animal", "Pusheen" to "cat",
        "Donut" to "cute", "Be Gai Bieu Cam" to "meme",
        "Gau Truc Meme Viet" to "animal",
        "Meo Meme Anh That" to "cat", "Cho Meme" to "dog",
        "Mofusand" to "cat", "Chiikawa" to "cute",
        "Quby" to "cute", "Milk Mocha" to "cute",
        "Hamster" to "animal", "Sumikko" to "cute",
        "Sanrio" to "cute", "Loopy Hong" to "cute",
        "Tho Bay Mau" to "cute", "Bubu Dudu Them" to "cute",
        "Mochi Peach Them" to "cute",
        "Trung Bac Thao Xanh" to "cute",
        "Dong Vat" to "animal", "Dai Duong" to "animal",
        "Vit Trang Heo Hong" to "cute", "Capoo" to "cat",
        "Peach Goma" to "cute", "Pug Mao" to "dog",
        "Corgi Mrlee" to "dog", "Chihuahua Meme" to "dog",
        "Doge Cheems" to "dog", "Crying Cat" to "cat",
        "Banana Cat" to "cat", "Chill Guy" to "meme",
        "Usagyuuun" to "cute", "Be Shiba" to "dog",
        "Cho Meo Meme Dong" to "animal",
        "Ai Capybara Chill" to "ai",
        "Dong Vat Bieu Cam" to "ai",
        "Bo La Xyz" to "mine",
    )
    for ((label, parent) in imports) {
        check(
            "import $label -> $parent",
            StickerGroups.parentOf(label) == parent,
            "got=${StickerGroups.parentOf(label)}",
        )
    }

    // Bubu/Mochi gộp một mọi nguồn + ghim cũ chuyển bộ gộp.
    check(
        "bubu dong goi/import/tai them mot bo",
        StickerGroups.canonicalPack("bubu-dudu", "Bubu & Dudu") ==
            (StickerGroups.BUBU_PACK_ID to "Bubu & Dudu") &&
            StickerGroups.canonicalPack(
                "bubu-dudu-them", "Bubu Dudu thêm",
            ).first == StickerGroups.BUBU_PACK_ID &&
            StickerGroups.canonicalPack(
                "pack:bubu-dudu", "Bubu Dudu",
            ).first == StickerGroups.BUBU_PACK_ID,
    )
    check(
        "mochi dong goi/import mot bo, milk mocha rieng",
        StickerGroups.canonicalPack("mochi", "Mochi Peach")
            .first == StickerGroups.MOCHI_PACK_ID &&
            StickerGroups.canonicalPack(
                "mochi-peach-them", "Mochi Peach thêm",
            ).first == StickerGroups.MOCHI_PACK_ID &&
            StickerGroups.canonicalPack("milk-mocha", "Milk Mocha")
                .first == "merged:milk-mocha",
    )
    check(
        "ghim cu bubu/mochi/ai chuyen bo gop",
        StickerGroups.canonicalPinId("bubu-dudu") ==
            StickerGroups.BUBU_PACK_ID &&
            StickerGroups.canonicalPinId("bubu-dudu-them") ==
            StickerGroups.BUBU_PACK_ID &&
            StickerGroups.canonicalPinId("mochi") ==
            StickerGroups.MOCHI_PACK_ID &&
            StickerGroups.canonicalPinId("ai-capybara-chill") ==
            "meowlish-ai" &&
            StickerGroups.canonicalPinId("meme-pepe") ==
            "merged:pepe",
    )
    check(
        "ai import trung ten gop bo ai dong goi",
        StickerGroups.canonicalPack(
            "ai-capybara-chill-2", "Ai Capybara Chill",
        ).first == "meowlish-ai" &&
            StickerGroups.canonicalPack(
                "dong-vat-bieu-cam", "Động vật biểu cảm",
            ).first == "meowlish-ai",
    )

    // Tìm bộ không dấu.
    check(
        "tim bubu/meo/capy/mochi/tai them/ai",
        StickerGroups.matchesSearch(
            "bubu", StickerGroups.BUBU_PACK_ID, "Bubu & Dudu",
            StickerGroups.Source.IMPORTED,
        ) &&
            StickerGroups.matchesSearch(
                "meo", "meme-meo", "Meme mèo",
                StickerGroups.Source.BUNDLED,
            ) &&
            StickerGroups.matchesSearch(
                "capy", "meowlish-ai", "Meowlish AI",
                StickerGroups.Source.BUNDLED,
            ) &&
            StickerGroups.matchesSearch(
                "mochi peach", StickerGroups.MOCHI_PACK_ID,
                "Mochi Peach", StickerGroups.Source.IMPORTED,
            ) &&
            StickerGroups.matchesSearch(
                "tai them", "pack:mofusand", "Mèo Mofusand",
                StickerGroups.Source.DOWNLOADED,
            ) &&
            StickerGroups.matchesSearch(
                "ai capybara", "meowlish-ai",
                "Meowlish AI", StickerGroups.Source.BUNDLED,
            ) &&
            !StickerGroups.matchesSearch(
                "", "meme-meo", "Meme mèo",
                StickerGroups.Source.BUNDLED,
            ),
    )

    // Dedupe: trùng hệt, gần trùng, GIF động thắng tĩnh,
    // khác hình gần giống giữ cả hai, hai GIF giữ cả hai.
    fun fingerprint(seed: Int, tweak: Int = 0): ByteArray {
        val out = ByteArray(StickerDedupe.FINGERPRINT_BYTES)
        for (i in out.indices) {
            out[i] = ((seed * 37 + i * 11) % 200 + 20).toByte()
        }
        if (tweak != 0) {
            // Chênh nhỏ kiểu PNG -> WebP: vài byte lệch ít.
            for (i in 0 until 64) {
                out[i * 16] = (out[i * 16] + tweak).toByte()
            }
        }
        return out
    }
    fun candidate(
        key: String,
        sha: String,
        fp: ByteArray?,
        animated: Boolean = false,
        frameCount: Int = 1,
        delaySignature: String = "",
        width: Int = 384,
        source: String = "dong-goi",
        rank: Int = 0,
    ) = StickerDedupe.Candidate(
        key = key, packId = "p", source = source,
        sourceRank = rank, animated = animated,
        frameCount = frameCount, delaySignature = delaySignature,
        width = width, height = width,
        fileSize = 1000L, sha256 = sha, fingerprint = fp,
    )
    val exact = StickerDedupe.dedupe(
        listOf(
            candidate("a", "same", fingerprint(1)),
            candidate(
                "b", "same", fingerprint(1),
                source = "import", rank = 2,
            ),
            candidate("c", "other", fingerprint(9)),
        ),
    )
    check(
        "dedupe trung het sha giu mot",
        exact.keptKeys == setOf("a", "c") &&
            exact.exactMerged == 1 && exact.nearMerged == 0 &&
            exact.mergedBySource["import"] == 1,
        "kept=${exact.keptKeys}",
    )
    val near = StickerDedupe.dedupe(
        listOf(
            candidate("png512", "sha-png", fingerprint(3, 1),
                width = 512, source = "import", rank = 2),
            candidate("webp384", "sha-webp", fingerprint(3)),
            candidate("distinct", "sha-distinct", fingerprint(4)),
        ),
    )
    check(
        "dedupe gan trung png-webp giu ban chat luong cao",
        near.keptKeys == setOf("png512", "distinct") &&
            near.nearMerged == 1,
        "kept=${near.keptKeys}",
    )
    val gifVsStatic = StickerDedupe.dedupe(
        listOf(
            candidate("static", "sha-static", fingerprint(5),
                width = 512),
            candidate(
                "gif", "sha-gif", fingerprint(5, 1),
                animated = true, frameCount = 12,
                delaySignature = "100,100,100", width = 288,
            ),
        ),
    )
    check(
        "dedupe gif dong thang ban tinh trung",
        gifVsStatic.keptKeys == setOf("gif") &&
            gifVsStatic.nearMerged == 1,
        "kept=${gifVsStatic.keptKeys}",
    )
    val twoGifs = StickerDedupe.dedupe(
        listOf(
            candidate(
                "gif1", "sha-g1", fingerprint(6),
                animated = true, frameCount = 0,
            ),
            candidate(
                "gif2", "sha-g2", fingerprint(6, 1),
                animated = true, frameCount = 0,
            ),
        ),
    )
    check(
        "hai gif khung dau giong giu ca hai",
        twoGifs.keptKeys == setOf("gif1", "gif2") &&
            twoGifs.nearMerged == 0,
    )
    val noFingerprint = StickerDedupe.dedupe(
        listOf(
            candidate("x", "", null),
            candidate("y", "", null),
        ),
    )
    check(
        "chua co fingerprint thi giu het, khong mat sticker",
        noFingerprint.keptKeys == setOf("x", "y"),
    )


    // ---- Vòng 2: biến thể dính chữ gộp đúng, ca âm không gộp ----
    val bubuVariants = listOf(
        "bubududu", "BubuDudu", "DuduBubu", "Bubu2",
        "bubududuthem", "BoBubuDudu",
    )
    for (name in bubuVariants) {
        check(
            "dinh chu $name -> Bubu & Dudu, nhom Cute",
            StickerGroups.canonicalPack(name.lowercase(), name)
                .first == StickerGroups.BUBU_PACK_ID &&
                StickerGroups.parentOf(name) == "cute",
            "got=${StickerGroups.canonicalPack(name, name)} " +
                "parent=${StickerGroups.parentOf(name)}",
        )
    }
    val mochiVariants = listOf(
        "mochipeach", "MochiPeach", "Mochi2", "mochipeachthem",
    )
    for (name in mochiVariants) {
        check(
            "dinh chu $name -> Mochi Peach, nhom Cute",
            StickerGroups.canonicalPack(name.lowercase(), name)
                .first == StickerGroups.MOCHI_PACK_ID &&
                StickerGroups.parentOf(name) == "cute",
            "got=${StickerGroups.canonicalPack(name, name)} " +
                "parent=${StickerGroups.parentOf(name)}",
        )
    }
    val aiVariants = listOf(
        "CapybaraChill" to "meowlish-ai",
        "DongVatBieuCam" to "meowlish-ai",
        "DaiDuongBieuCam" to "meowlish-ai",
        "MeoVanPhongLuoi" to "meowlish-ai",
        "ShibaCorgiMeme" to "meowlish-ai",
        "MeowlishAI" to "meowlish-ai",
        "capybarachill" to "meowlish-ai",
        "dongvatbieucam" to "meowlish-ai",
    )
    for ((name, aiId) in aiVariants) {
        check(
            "dinh chu $name -> $aiId, nhom AI",
            StickerGroups.canonicalPack(name.lowercase(), name)
                .first == aiId &&
                StickerGroups.parentOf(name) == "ai",
            "got=${StickerGroups.canonicalPack(name, name)} " +
                "parent=${StickerGroups.parentOf(name)}",
        )
    }
    // v4.5: Milk & Mocha giữ riêng khỏi Mochi nhưng biến thể
    // của nó gộp một; Peach Goma cùng nhân vật Mochi Peach
    // nên gộp vào Mochi (user sửa v4.4 giữ riêng là sai).
    check(
        "milk mocha rieng mot bo, peach goma gop mochi",
        StickerGroups.canonicalPack("milk-mocha", "Milk Mocha")
            .first == "merged:milk-mocha" &&
            StickerGroups.canonicalPack("milkmocha", "MilkMocha")
                .first == "merged:milk-mocha" &&
            StickerGroups.canonicalPack("peach-goma", "Peach Goma")
                .first == StickerGroups.MOCHI_PACK_ID &&
            StickerGroups.canonicalPack("peachgoma", "PeachGoma")
                .first == StickerGroups.MOCHI_PACK_ID &&
            !StickerGroups.isMochi("MilkMocha") &&
            StickerGroups.isMochi("PeachGoma"),
    )
    check(
        "ca am mochila/bubur/dudung khong gop",
        !StickerGroups.isMochi("Mochila") &&
            !StickerGroups.isBubu("Bubur Ayam") &&
            !StickerGroups.isBubu("Dudung") &&
            StickerGroups.canonicalPack("mochila", "Mochila")
                .first == "mochila" &&
            StickerGroups.parentOf("Mochila") == "mine",
    )
    check(
        "ca am capybara/dong vat/shiba/meowlish mot minh khong AI",
        StickerGroups.aiPackId("Capybara") == null &&
            StickerGroups.aiPackId("DongVat") == null &&
            StickerGroups.aiPackId("DaiDuong") == null &&
            StickerGroups.aiPackId("Shiba") == null &&
            StickerGroups.aiPackId("Meowlish") == null &&
            StickerGroups.parentOf("Capybara") == "animal" &&
            StickerGroups.parentOf("DongVat") == "animal",
    )
    check(
        "ghim slug mo dinh chu remap bo gop/ai",
        StickerGroups.canonicalPinId("bubududu") ==
            StickerGroups.BUBU_PACK_ID &&
            StickerGroups.canonicalPinId("mochipeach") ==
            StickerGroups.MOCHI_PACK_ID &&
            StickerGroups.canonicalPinId("capybarachill") ==
            "meowlish-ai" &&
            StickerGroups.canonicalPinId("dongvatbieucam") ==
            "meowlish-ai" &&
            StickerGroups.canonicalPinId("meowlishai") ==
            "meowlish-ai",
    )

    // ---- Vòng 2: tìm "ai" chỉ ra AI thật, không dính tải thêm ----
    val downloaded15 = listOf(
        "cinnamoroll" to "Cinnamoroll",
        "meo-meme-anh" to "Mèo meme ảnh thật",
        "meo-hoa-trang" to "Mèo hóa trang",
        "mofusand" to "Mèo Mofusand",
        "mofusand-2" to "Mèo Mofusand 2",
        "capoo" to "Mèo xanh Capoo",
        "chiikawa" to "Chiikawa & Hachiware",
        "vit-ech" to "Vịt & ếch meme",
        "hamster-meme" to "Hamster meme",
        "shiba" to "Chó Shiba",
        "an-uong" to "Ăn uống ngon",
        "cap-doi" to "Cặp đôi yêu thương",
        "meme-chu-viet" to "Meme chữ Việt",
        "shin-kirby" to "Shin-chan & Kirby",
        "meo-luna" to "Mèo Luna",
    )
    check(
        "tim ai khong dinh 15 bo tai them, tai them van ra du",
        downloaded15.none { (id, label) ->
            StickerGroups.matchesSearch(
                "ai", "pack:$id", label,
                StickerGroups.Source.DOWNLOADED,
            )
        } && downloaded15.all { (id, label) ->
            StickerGroups.matchesSearch(
                "tai them", "pack:$id", label,
                StickerGroups.Source.DOWNLOADED,
            )
        },
    )
    val aiPacks = listOf(
        "meowlish-ai" to "Meowlish AI",
        "ai-capybara-chill" to "Capybara Chill",
        "ai-shiba-corgi" to "Shiba Corgi Meme",
        "ai-meo-van-phong" to "Mèo Văn Phòng Lười",
        "ai-dong-vat" to "Động vật biểu cảm",
        "ai-dai-duong" to "Đại dương biểu cảm",
    )
    check(
        "tim ai ra bo AI gop (6 ten cu cung mot bo)",
        aiPacks.all { (id, label) ->
            StickerGroups.matchesSearch(
                "ai", id, label, StickerGroups.Source.BUNDLED,
            )
        },
    )
    check(
        "tim bubududu/mochipeach ra bo gop",
        StickerGroups.matchesSearch(
            "bubududu", StickerGroups.BUBU_PACK_ID, "Bubu & Dudu",
            StickerGroups.Source.IMPORTED,
        ) && StickerGroups.matchesSearch(
            "mochipeach", StickerGroups.MOCHI_PACK_ID,
            "Mochi Peach", StickerGroups.Source.IMPORTED,
        ) && StickerGroups.matchesSearch(
            "BubuDudu", StickerGroups.BUBU_PACK_ID, "Bubu & Dudu",
            StickerGroups.Source.BUNDLED,
        ),
    )
    // ---- Vòng 3: tìm đảo dính chữ dudububu/peachmochi ----
    check(
        "tim dao dudububu/peachmochi ra dung bo gop",
        StickerGroups.matchesSearch(
            "dudububu", StickerGroups.BUBU_PACK_ID, "Bubu & Dudu",
            StickerGroups.Source.IMPORTED,
        ) && StickerGroups.matchesSearch(
            "DuduBubu", StickerGroups.BUBU_PACK_ID, "Bubu & Dudu",
            StickerGroups.Source.BUNDLED,
        ) && StickerGroups.matchesSearch(
            "dudu bubu", StickerGroups.BUBU_PACK_ID, "Bubu & Dudu",
            StickerGroups.Source.BUNDLED,
        ) && StickerGroups.matchesSearch(
            "peachmochi", StickerGroups.MOCHI_PACK_ID,
            "Mochi Peach", StickerGroups.Source.IMPORTED,
        ) && StickerGroups.matchesSearch(
            "PeachMochi", StickerGroups.MOCHI_PACK_ID,
            "Mochi Peach", StickerGroups.Source.BUNDLED,
        ) && StickerGroups.matchesSearch(
            "peach mochi", StickerGroups.MOCHI_PACK_ID,
            "Mochi Peach", StickerGroups.Source.BUNDLED,
        ),
    )
    check(
        "tim dao khong dinh bo khac/cheo nhau",
        !StickerGroups.matchesSearch(
            "dudububu", StickerGroups.MOCHI_PACK_ID,
            "Mochi Peach", StickerGroups.Source.BUNDLED,
        ) && !StickerGroups.matchesSearch(
            "peachmochi", StickerGroups.BUBU_PACK_ID,
            "Bubu & Dudu", StickerGroups.Source.BUNDLED,
        ) && !StickerGroups.matchesSearch(
            "peachmochi", "milk-mocha", "Milk Mocha",
            StickerGroups.Source.IMPORTED,
        ) && StickerGroups.matchesSearch(
            // v4.5: Peach Goma là Mochi Peach nên tìm đảo ra
            // đúng bộ gộp, không còn bộ riêng để dính nhầm.
            "peachmochi", "peach-goma", "Peach Goma",
            StickerGroups.Source.IMPORTED,
        ) && bundled.filter { (id, label, _) ->
            StickerGroups.matchesSearch(
                "dudububu", id, label,
                StickerGroups.Source.BUNDLED,
            )
        }.map { it.first } == listOf("bubu-dudu") &&
            bundled.filter { (id, label, _) ->
                StickerGroups.matchesSearch(
                    "peachmochi", id, label,
                    StickerGroups.Source.BUNDLED,
                )
            }.map { it.first } == listOf("mochi") &&
            downloaded15.none { (id, label) ->
                StickerGroups.matchesSearch(
                    "dudububu", "pack:$id", label,
                    StickerGroups.Source.DOWNLOADED,
                ) || StickerGroups.matchesSearch(
                    "peachmochi", "pack:$id", label,
                    StickerGroups.Source.DOWNLOADED,
                )
            } && aiPacks.none { (id, label) ->
                StickerGroups.matchesSearch(
                    "dudububu", id, label,
                    StickerGroups.Source.BUNDLED,
                ) || StickerGroups.matchesSearch(
                    "peachmochi", id, label,
                    StickerGroups.Source.BUNDLED,
                )
            },
    )
    check(
        "tim bubu/mochi peach/meo/capy/ai capybara van dung",
        StickerGroups.matchesSearch(
            "bubu", StickerGroups.BUBU_PACK_ID, "Bubu & Dudu",
            StickerGroups.Source.BUNDLED,
        ) && StickerGroups.matchesSearch(
            "mochi peach", StickerGroups.MOCHI_PACK_ID,
            "Mochi Peach", StickerGroups.Source.BUNDLED,
        ) && StickerGroups.matchesSearch(
            "meo", "meme-meo", "Meme mèo",
            StickerGroups.Source.BUNDLED,
        ) && StickerGroups.matchesSearch(
            "capy", "meowlish-ai", "Meowlish AI",
            StickerGroups.Source.BUNDLED,
        ) && StickerGroups.matchesSearch(
            "ai capybara", "meowlish-ai", "Meowlish AI",
            StickerGroups.Source.BUNDLED,
        ) && !StickerGroups.matchesSearch(
            "ai capybara", "capybaraandco", "Capybara & Co",
            StickerGroups.Source.BUNDLED,
        ),
    )

    // ---- Vòng 2: dedupe động frameCount thật + delay ----
    val gifSameMotion = StickerDedupe.dedupe(
        listOf(
            candidate(
                "gif-a", "sha-ga", fingerprint(7),
                animated = true, frameCount = 12,
                delaySignature = "100,100,200",
            ),
            candidate(
                "gif-b", "sha-gb", fingerprint(7, 1),
                animated = true, frameCount = 12,
                delaySignature = "100,100,200",
                source = "import", rank = 2,
            ),
        ),
    )
    check(
        "hai gif gan trung cung frame+delay gop mot",
        gifSameMotion.keptKeys.size == 1 &&
            gifSameMotion.nearMerged == 1,
        "kept=${gifSameMotion.keptKeys}",
    )
    val gifDiffFrame = StickerDedupe.dedupe(
        listOf(
            candidate(
                "gif-a", "sha-ga", fingerprint(8),
                animated = true, frameCount = 12,
                delaySignature = "100,100",
            ),
            candidate(
                "gif-b", "sha-gb", fingerprint(8, 1),
                animated = true, frameCount = 20,
                delaySignature = "100,100",
            ),
        ),
    )
    val gifDiffDelay = StickerDedupe.dedupe(
        listOf(
            candidate(
                "gif-a", "sha-ga", fingerprint(8),
                animated = true, frameCount = 12,
                delaySignature = "100,100",
            ),
            candidate(
                "gif-b", "sha-gb", fingerprint(8, 1),
                animated = true, frameCount = 12,
                delaySignature = "50,50",
            ),
        ),
    )
    check(
        "hai gif khac frame hoac khac delay giu ca hai",
        gifDiffFrame.keptKeys == setOf("gif-a", "gif-b") &&
            gifDiffDelay.keptKeys == setOf("gif-a", "gif-b"),
    )
    val webpVsStatic = StickerDedupe.dedupe(
        listOf(
            candidate("static", "sha-st", fingerprint(10),
                width = 512),
            candidate(
                "webp-anim", "sha-wa", fingerprint(10, 1),
                animated = true, frameCount = 8,
                delaySignature = "80,80,80", width = 384,
            ),
        ),
    )
    val apngVsWebp = StickerDedupe.dedupe(
        listOf(
            candidate(
                "apng", "sha-ap", fingerprint(11),
                animated = true, frameCount = 8,
                delaySignature = "80,80,80",
            ),
            candidate(
                "webp", "sha-wp", fingerprint(11, 1),
                animated = true, frameCount = 8,
                delaySignature = "80,80,80",
                source = "import", rank = 2,
            ),
        ),
    )
    val animUnknown = StickerDedupe.dedupe(
        listOf(
            candidate(
                "anim-a", "sha-aa", fingerprint(12),
                animated = true, frameCount = 0,
            ),
            candidate(
                "anim-b", "sha-ab", fingerprint(12, 1),
                animated = true, frameCount = 0,
            ),
        ),
    )
    check(
        "webp dong thang tinh, apng-webp cung chuyen dong gop, " +
            "chua biet frame giu ca hai",
        webpVsStatic.keptKeys == setOf("webp-anim") &&
            apngVsWebp.keptKeys.size == 1 &&
            animUnknown.keptKeys == setOf("anim-a", "anim-b"),
        "webp=${webpVsStatic.keptKeys} " +
            "apng=${apngVsWebp.keptKeys} " +
            "unknown=${animUnknown.keptKeys}",
    )

    // AnimatedImage.animationInfo: GIF/WebP/APNG synthetic
    // đúng cấu trúc block/chunk, đếm frame thật + delay ms.
    fun gifBytes(delaysCs: List<Int>): ByteArray {
        val out = mutableListOf<Byte>()
        fun add(vararg values: Int) {
            for (v in values) out.add(v.toByte())
        }
        for (c in "GIF89a") out.add(c.code.toByte())
        add(1, 0, 1, 0, 0, 0, 0) // LSD 1x1, không GCT
        for (delay in delaysCs) {
            add(0x21, 0xF9, 4, 0, delay and 0xFF,
                (delay shr 8) and 0xFF, 0, 0)
            add(0x2C, 0, 0, 0, 0, 1, 0, 1, 0, 0)
            add(2, 2, 0x44, 0x01, 0) // LZW min + sub-block + hết
        }
        add(0x3B)
        return out.toByteArray()
    }
    val gifInfo = AnimatedImage.animationInfo(
        gifBytes(listOf(10, 20, 10)),
    )
    check(
        "animationInfo GIF 3 frame delay 100,200,100",
        gifInfo.animated && gifInfo.frameCount == 3 &&
            gifInfo.delaySignature == "100,200,100",
        "info=$gifInfo",
    )
    val gifStatic = AnimatedImage.animationInfo(gifBytes(listOf(10)))
    check(
        "animationInfo GIF 1 frame la tinh",
        !gifStatic.animated && gifStatic.frameCount == 1,
        "info=$gifStatic",
    )
    fun webpChunk(
        fourCc: String,
        payload: ByteArray,
    ): ByteArray {
        val out = mutableListOf<Byte>()
        for (c in fourCc) out.add(c.code.toByte())
        val size = payload.size
        for (shift in listOf(0, 8, 16, 24)) {
            out.add(((size shr shift) and 0xFF).toByte())
        }
        out.addAll(payload.toList())
        if (size % 2 == 1) out.add(0)
        return out.toByteArray()
    }
    fun anmf(durationMs: Int): ByteArray {
        val payload = ByteArray(16)
        payload[12] = (durationMs and 0xFF).toByte()
        payload[13] = ((durationMs shr 8) and 0xFF).toByte()
        payload[14] = ((durationMs shr 16) and 0xFF).toByte()
        return webpChunk("ANMF", payload)
    }
    val webpBody = webpChunk(
        "VP8X", byteArrayOf(0x02, 0, 0, 0, 0, 0, 0, 0, 0, 0),
    ) + webpChunk("ANIM", ByteArray(6)) +
        anmf(80) + anmf(120) + anmf(80)
    val webpBytes = "RIFF".toByteArray() +
        byteArrayOf(
            ((webpBody.size + 4) and 0xFF).toByte(), 0, 0, 0,
        ) + "WEBP".toByteArray() + webpBody
    val webpInfo = AnimatedImage.animationInfo(webpBytes)
    check(
        "animationInfo WebP dong 3 frame delay 80,120,80",
        webpInfo.animated && webpInfo.frameCount == 3 &&
            webpInfo.delaySignature == "80,120,80",
        "info=$webpInfo",
    )
    fun pngChunk(type: String, payload: ByteArray): ByteArray {
        val out = mutableListOf<Byte>()
        for (shift in listOf(24, 16, 8, 0)) {
            out.add(((payload.size shr shift) and 0xFF).toByte())
        }
        for (c in type) out.add(c.code.toByte())
        out.addAll(payload.toList())
        repeat(4) { out.add(0) } // CRC giả, parser không kiểm
        return out.toByteArray()
    }
    fun be32Bytes(value: Int): ByteArray = byteArrayOf(
        ((value shr 24) and 0xFF).toByte(),
        ((value shr 16) and 0xFF).toByte(),
        ((value shr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte(),
    )
    fun fctl(num: Int, den: Int): ByteArray {
        val payload = ByteArray(26)
        payload[20] = ((num shr 8) and 0xFF).toByte()
        payload[21] = (num and 0xFF).toByte()
        payload[22] = ((den shr 8) and 0xFF).toByte()
        payload[23] = (den and 0xFF).toByte()
        return pngChunk("fcTL", payload)
    }
    val apngBytes = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    ) + pngChunk("acTL", be32Bytes(3) + be32Bytes(0)) +
        fctl(1, 10) + pngChunk("IDAT", byteArrayOf(0)) +
        fctl(1, 5) + fctl(1, 10) +
        pngChunk("IEND", ByteArray(0))
    val apngInfo = AnimatedImage.animationInfo(apngBytes)
    check(
        "animationInfo APNG 3 frame delay 100,200,100",
        apngInfo.animated && apngInfo.frameCount == 3 &&
            apngInfo.delaySignature == "100,200,100",
        "info=$apngInfo",
    )
    val pngStatic = AnimatedImage.animationInfo(
        byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47,
            0x0D, 0x0A, 0x1A, 0x0A,
        ) + pngChunk("IDAT", byteArrayOf(0)) +
            pngChunk("IEND", ByteArray(0)),
    )
    check(
        "animationInfo PNG tinh khong dong",
        !pngStatic.animated && pngStatic.frameCount == 1,
        "info=$pngStatic",
    )

    // ---- Vòng 3: file động cụt không claim chắc frame/delay ----
    // WebP 3 frame cắt 10 byte cuối: ANMF thứ ba cụt payload,
    // trước đây claim 2 frame delay 80,120.
    val webpTruncated = AnimatedImage.animationInfo(
        webpBytes.dropLast(10).toByteArray(),
    )
    check(
        "animationInfo WebP cut 10 byte ANMF cuoi -> dong 0/rong",
        webpTruncated.animated && webpTruncated.frameCount == 0 &&
            webpTruncated.delaySignature == "",
        "info=$webpTruncated",
    )
    // Cắt đúng ranh giới chunk: mất trọn ANMF cuối, RIFF vẫn
    // khai dài hơn file.
    val webpBoundaryCut = AnimatedImage.animationInfo(
        webpBytes.dropLast(24).toByteArray(),
    )
    check(
        "animationInfo WebP mat tron ANMF cuoi -> dong 0/rong",
        webpBoundaryCut.animated &&
            webpBoundaryCut.frameCount == 0 &&
            webpBoundaryCut.delaySignature == "",
        "info=$webpBoundaryCut",
    )
    val gifTruncated = AnimatedImage.animationInfo(
        gifBytes(listOf(10, 20, 10)).dropLast(10).toByteArray(),
    )
    val gifNoTrailer = AnimatedImage.animationInfo(
        gifBytes(listOf(10, 20, 10)).dropLast(1).toByteArray(),
    )
    check(
        "animationInfo GIF cut/thieu trailer -> dong 0/rong",
        gifTruncated.animated && gifTruncated.frameCount == 0 &&
            gifTruncated.delaySignature == "" &&
            gifNoTrailer.animated && gifNoTrailer.frameCount == 0 &&
            gifNoTrailer.delaySignature == "",
        "cut=$gifTruncated noTrailer=$gifNoTrailer",
    )
    // APNG cắt 10 byte cuối: IEND cụt; cắt 22 byte: fcTL cuối
    // cụt payload. Cả hai không claim 3 frame/delay của acTL.
    val apngTruncated = AnimatedImage.animationInfo(
        apngBytes.dropLast(10).toByteArray(),
    )
    val apngFctlCut = AnimatedImage.animationInfo(
        apngBytes.dropLast(22).toByteArray(),
    )
    check(
        "animationInfo APNG cut IEND/fcTL -> dong 0/rong",
        apngTruncated.animated && apngTruncated.frameCount == 0 &&
            apngTruncated.delaySignature == "" &&
            apngFctlCut.animated && apngFctlCut.frameCount == 0 &&
            apngFctlCut.delaySignature == "",
        "iend=$apngTruncated fctl=$apngFctlCut",
    )
    // Dedupe: bản cụt (chưa biết frame/delay) vs bản trọn cùng
    // khung đầu giữ cả hai; hai bản cụt cũng giữ cả hai.
    val truncatedVsWhole = StickerDedupe.dedupe(
        listOf(
            candidate(
                "webp-whole", "sha-ww", fingerprint(13),
                animated = webpInfo.animated,
                frameCount = webpInfo.frameCount,
                delaySignature = webpInfo.delaySignature,
            ),
            candidate(
                "webp-cut", "sha-wc", fingerprint(13, 1),
                animated = webpTruncated.animated,
                frameCount = webpTruncated.frameCount,
                delaySignature = webpTruncated.delaySignature,
                source = "import", rank = 2,
            ),
            candidate(
                "apng-cut", "sha-ac", fingerprint(13, 1),
                animated = apngTruncated.animated,
                frameCount = apngTruncated.frameCount,
                delaySignature = apngTruncated.delaySignature,
                source = "import", rank = 2,
            ),
        ),
    )
    check(
        "dedupe ban dong cut vs tron/cut giu ca ba",
        truncatedVsWhole.keptKeys ==
            setOf("webp-whole", "webp-cut", "apng-cut") &&
            truncatedVsWhole.nearMerged == 0,
        "kept=${truncatedVsWhole.keptKeys}",
    )

    println("checks=$checks failures=$failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
