package com.meowlish.stickerkeyboard.stickers

import java.text.Normalizer

/**
 * Gom nhóm sticker hai tầng cha/con (v4.4) + tách nguồn và
 * Gần đây (v4.5, user 19/12/2026: "peach goma với mochi
 * peach k gộp, 2 cái cùng 1 nhân vật mà. r số lượng tab
 * sticker 1 đống. tùm lum luôn. trứng bắc thảo xanh nhớ là
 * import thủ công mà ta, v mà có ở cả bên tab có sẵn. nói
 * chung là cảm giác nó nhiều dữ quá. với cho thêm 1 tab là
 * sticker dùng gần đây").
 *
 * Lõi thuần Kotlin, không Android: phân loại bộ con vào nhóm
 * cha theo rule tên tổng quát, gộp cùng nhân vật mọi nguồn
 * thành một bộ logic duy nhất, tìm bộ theo tên không dấu —
 * kiểm được bằng harness JVM thật
 * (tests/kotlin/StickerGroupsV45Harness.kt).
 *
 * Cấu trúc v4.5 — một bộ logic chỉ ở MỘT nơi, không hiện cả
 * hai tab như v4.4:
 * - Tab Sticker (có sẵn): hàng cha gọn Ghim / Gần đây / Mèo /
 *   Chó / Meme / Cute / Thú / AI (+ chip tìm icon ở đầu),
 *   thấy hết trong 390dp không lướt ngang. Chỉ bộ có nguồn
 *   đóng gói hoặc tải thêm đã tải mới ở đây; bộ gộp nhân vật
 *   có cả đóng gói/tải thêm + import (Bubu, Mochi Peach gồm
 *   Peach Goma, Mofusand...) là bộ có sẵn, hiện một bộ duy
 *   nhất ở Sticker gồm đủ sticker mọi nguồn.
 * - Tab Của tôi: chỉ bộ import thủ công + Tự tạo (Trứng Bắc
 *   Thảo Xanh import tay chỉ ở đây, không lọt nhóm chủ đề
 *   tab Sticker nữa). Ghim bộ import thì bộ đứng đầu danh
 *   sách Của tôi; ghim bộ có sẵn thì vào nhóm Ghim tab
 *   Sticker.
 * - Tìm bộ theo tab đang mở: ở Sticker chỉ tìm bộ có sẵn, ở
 *   Của tôi chỉ tìm bộ import/tự tạo — không badge nguồn gây
 *   rối, không kết quả trùng hai nơi.
 * - Chip bộ con chỉ tên ngắn (+ 📌 khi ghim ngoài nhóm Ghim),
 *   bỏ số lượng/badge ⬇📥 của v4.4 cho bớt rối; tên đầy đủ +
 *   số sticker vẫn ở mô tả TalkBack.
 */
object StickerGroups {

    enum class Source { BUNDLED, DOWNLOADED, IMPORTED, CREATED }

    data class Parent(
        val id: String,
        val chipLabel: String,
        val fullLabel: String,
    )

    // Hàng cha tab Sticker: Ghim ĐẦU TIÊN (v6.5, user:
    // "ghim k còn ở đầu, rồi lòi ra nút xoá hết? chi vậy
    // ní" — Ghim phải đứng đầu hàng chip, trước Gần đây,
    // và luôn hiện kể cả chưa ghim bộ nào), rồi Gần đây +
    // 6 nhóm chủ đề. Không còn chip cha "Của" trong tab
    // Sticker — Của tôi là tab riêng ở hàng tab trên. Chip
    // cha tên ngắn không emoji: chip to 48dp nên hàng cuộn
    // ngang ở màn hẹp, Ghim/Gần đây đầu hàng thấy ngay,
    // chip đang chọn cuộn vào tầm nhìn; tên đầy đủ ở
    // fullLabel cho TalkBack.
    val PARENTS: List<Parent> = listOf(
        Parent("pinned", "Ghim", "Ghim"),
        Parent("recent", "Gần đây", "Gần đây"),
        Parent("cat", "Mèo", "Mèo"),
        Parent("dog", "Chó", "Chó"),
        Parent("meme", "Meme", "Meme & chữ Việt"),
        Parent("cute", "Cute", "Cute & nhân vật"),
        Parent("animal", "Thú", "Động vật khác"),
        Parent("ai", "AI", "AI"),
    )

    const val PINNED_PARENT_ID = "pinned"
    const val RECENT_PARENT_ID = "recent"
    const val MINE_PARENT_ID = "mine"

    fun parentLabel(parentId: String): String =
        if (parentId == MINE_PARENT_ID) {
            "Của tôi"
        } else {
            PARENTS.firstOrNull { it.id == parentId }?.fullLabel
                ?: parentId
        }

    /** Tên ngắn trên chip cha/chip quay lại (vừa 390dp). */
    fun parentChipLabel(parentId: String): String =
        if (parentId == MINE_PARENT_ID) {
            "Của tôi"
        } else {
            PARENTS.firstOrNull { it.id == parentId }?.chipLabel
                ?: parentId
        }

    const val BUBU_PACK_ID = "merged:bubu-dudu"
    const val BUBU_LABEL = "Bubu & Dudu"
    const val MOCHI_PACK_ID = "merged:mochi-peach"
    const val MOCHI_LABEL = "Mochi Peach"

    /** Bộ AI đóng gói mặc định v4.4: id bộ con -> nhãn. Mọi
     *  nguồn cùng nhân vật AI (đóng gói/tải thêm/import tay
     *  cùng tên) gộp về đúng id này, không hiện hai bộ. */
    val AI_PACK_LABELS: Map<String, String> = linkedMapOf(
        "meowlish-ai" to "Meowlish AI",
        "ai-capybara-chill" to "Capybara Chill",
        "ai-shiba-corgi" to "Shiba Corgi Meme",
        "ai-meo-van-phong" to "Mèo Văn Phòng Lười",
        "ai-dong-vat" to "Động vật biểu cảm",
        "ai-dai-duong" to "Đại dương biểu cảm",
    )

    /**
     * Chuẩn hóa tên để so khớp: thường hóa, bỏ dấu tiếng Việt
     * (đ -> d), mọi ký tự không phải chữ/số thành khoảng
     * trắng. "Mèo Văn Phòng" -> "meo van phong", tìm không
     * dấu "meo" vẫn ra.
     */
    fun normalize(text: String): String {
        val noMarks = Normalizer.normalize(
            text.lowercase().replace('đ', 'd'),
            Normalizer.Form.NFD,
        ).replace(Regex("\\p{Mn}+"), "")
        return noMarks.replace(Regex("[^a-z0-9]+"), " ")
            .trim().replace(Regex("\\s+"), " ")
    }

    private fun tokens(text: String): List<String> =
        normalize(text).split(' ').filter { it.isNotEmpty() }

    private fun hasToken(norm: String, vararg words: String): Boolean {
        val set = norm.split(' ').toSet()
        return words.any { it in set }
    }

    private fun hasPhrase(norm: String, vararg phrases: String): Boolean =
        phrases.any { " $it " in " $norm " }

    /**
     * Tách camelCase trước khi chuẩn hóa để biến thể dính chữ
     * kiểu "BubuDudu"/"MochiPeach"/"MeowlishAI"/"AICapybara"
     * thành token rời. Chỉ dùng cho nhận diện bộ gộp/AI/nhóm
     * cha, không đổi [normalize] của tìm kiếm.
     */
    private fun camelSplit(text: String): String {
        val out = StringBuilder(text.length + 8)
        for (i in text.indices) {
            val c = text[i]
            if (i > 0 && c.isUpperCase()) {
                val prev = text[i - 1]
                val nextLower = i + 1 < text.length &&
                    text[i + 1].isLowerCase()
                if (prev.isLowerCase() || prev.isDigit() ||
                    (prev.isUpperCase() && nextLower)
                ) {
                    out.append(' ')
                }
            }
            out.append(c)
        }
        return out.toString()
    }

    private fun camelNorm(label: String, id: String): String =
        normalize(camelSplit("$label $id"))

    // Từ đệm được phép dính vào tên nhân vật khi import đặt
    // tên không khoảng trắng (bubududuthem, mochipeachcute...).
    private val COMPOUND_MODIFIERS = setOf(
        "them", "cute", "meme", "sticker", "stickers", "pack",
        "bo", "ai", "gif", "dong", "tinh", "moi", "new", "ver",
        "version", "part", "vol", "tap", "suu", "collection",
        "set", "group", "nhom", "chu", "viet", "dep", "xinh",
        "mini", "pro", "plus", "extra", "full", "hinh", "anh",
    )

    /**
     * Token dính chữ có chứa nhân vật [core] thật không: token
     * phải tách trọn thành các mảnh đã biết (core + bạn đồng
     * hành + từ đệm), số thứ tự bị bỏ (bubu2/mochi2). Nhờ vậy
     * bubududu/dudububu/mochipeach gộp đúng, còn chữ con vô
     * can kiểu mochila/bubur/dudung/milkmocha không
     * bị gộp nhầm vì phần còn lại không tách được thành mảnh
     * đã biết.
     */
    private fun hasCompoundCore(
        label: String,
        id: String,
        core: Set<String>,
        companions: Set<String>,
    ): Boolean {
        val known = core + companions + COMPOUND_MODIFIERS
        for (raw in camelNorm(label, id).split(' ')) {
            val token = raw.filter { it.isLetter() }
            if (token.isEmpty()) continue
            if (token in core) return true
            if (token.length < 5) continue
            // DP tách trọn token: reachable[i] = tiền tố dài i
            // tách được; withCore[i] = tách được và có core.
            val reachable = BooleanArray(token.length + 1)
            val withCore = BooleanArray(token.length + 1)
            reachable[0] = true
            for (i in token.indices) {
                if (!reachable[i]) continue
                for (word in known) {
                    val end = i + word.length
                    if (end <= token.length &&
                        token.startsWith(word, i)
                    ) {
                        reachable[end] = true
                        if (withCore[i] || word in core) {
                            withCore[end] = true
                        }
                    }
                }
            }
            if (withCore[token.length]) return true
        }
        return false
    }

    /** Bộ Bubu/Dudu ở bất kỳ nguồn/biến thể tên nào, kể cả
     *  dính chữ bubududu/BubuDudu/DuduBubu/Bubu2. */
    fun isBubu(label: String, id: String = ""): Boolean =
        hasCompoundCore(
            label, id,
            core = setOf("bubu", "dudu"),
            companions = setOf("mochi", "peach"),
        )

    /**
     * Peach & Goma là đúng cặp mèo trắng/xám của Mochi Peach
     * (user 19/12/2026: "peach goma với mochi peach k gộp, 2
     * cái cùng 1 nhân vật mà" — v4.4 giữ riêng là sai). Nhận
     * mọi biến thể: Peach Goma / Goma Peach / Peach&Goma /
     * PeachGoma / peachgoma / gomapeach / peach-goma-2...
     * Peach đứng một mình (trái đào) hoặc Goma một mình
     * (mè) thì không gộp — phải đủ cặp mới chắc cùng nhân
     * vật.
     */
    fun isPeachGoma(label: String, id: String = ""): Boolean {
        val norm = camelNorm(label, id)
        val flat = norm.replace(" ", "")
        if ("peachgoma" in flat || "gomapeach" in flat) {
            return true
        }
        val set = norm.split(' ').toSet()
        return "peach" in set && "goma" in set
    }

    /** Bộ Mochi Peach gồm cả Peach Goma (cùng nhân vật),
     *  kể cả dính chữ mochipeach/MochiPeach/Mochi2/
     *  peachgoma. Không gồm Milk & Mocha (cặp gấu khác hẳn,
     *  giữ riêng theo yêu cầu). */
    fun isMochi(label: String, id: String = ""): Boolean =
        isPeachGoma(label, id) || hasCompoundCore(
            label, id,
            core = setOf("mochi"),
            companions = setOf("peach", "goma", "bubu", "dudu"),
        )

    /** Nhãn bộ gộp lớn theo id canonical (idempotent cho
     *  ghim/lựa chọn cũ đã lưu id bộ gộp). */
    val MERGED_PACK_LABELS: Map<String, String> = linkedMapOf(
        BUBU_PACK_ID to BUBU_LABEL,
        MOCHI_PACK_ID to MOCHI_LABEL,
        "merged:milk-mocha" to "Milk & Mocha",
        "merged:mofusand" to "Mèo Mofusand",
        "merged:pusheen" to "Pusheen",
        "merged:capoo" to "Mèo xanh Capoo",
        "merged:cinnamoroll" to "Cinnamoroll",
        "merged:chiikawa" to "Chiikawa",
        "merged:cat-meme" to "Mèo meme",
        "merged:dog-meme" to "Chó meme",
        "merged:pepe" to "Pepe",
        "merged:meme-viet" to "Meme chữ Việt",
        "merged:hamster" to "Hamster",
        "merged:capybara" to "Capybara",
        "merged:animal-meme" to "Thú meme",
        "merged:panda" to "Gấu trúc",
        "merged:trung-bac-thao" to "Trứng Bắc Thảo Xanh",
        "merged:loopy" to "Loopy",
        "merged:sanrio" to "Sanrio",
        "merged:sumikko" to "Sumikko",
        "merged:usagyuuun" to "Usagyuuun",
        "merged:donut" to "Donut",
        "merged:tho-bay-mau" to "Thỏ bảy màu",
        "merged:vit-trang-heo-hong" to "Vịt trắng heo hồng",
        "merged:quby" to "Qubylin",
        "merged:egg-yolk" to "EggYolk",
    )

    /**
     * Gộp mọi bộ giống nhân vật/chủ đề thành ít bộ lớn (user
     * chốt 19/12/2026: "gom mấy cái giống nhau lại", "ngay cả
     * sticker chó mèo cho chung hết đi", audit toàn catalog
     * đóng gói/tải thêm/import):
     * - Mèo meme ảnh thật/meme mèo mọi bộ nhỏ (Meme mèo,
     *   BrokenCats, LoveKittens, Gatinhuus, Miaww, Memes With
     *   Cats, Cats Memes TikTok, Mèo meme ảnh thật/hóa trang/
     *   Luna, Banana/Crying Cat, mèo meme Việt/trắng...) một
     *   bộ "Mèo meme". Nhân vật mèo tên riêng Mofusand/Capoo/
     *   Pusheen giữ riêng.
     * - Chó meme mọi giống (Doge/Cheems/Shiba/Corgi/Pug/
     *   Chihuahua/chó meme ảnh thật) một bộ "Chó meme".
     * - Pepe + Apu + Pepetopanim một bộ "Pepe"; Wojak/Soyjak/
     *   Meme khác/Meme chữ Việt/bé gái biểu cảm/Chill Guy một
     *   bộ "Meme chữ Việt".
     * - Hamster mọi bộ một bộ, Capybara mọi bộ (ngoài AI) một
     *   bộ, LolAnimals/Raccoon/Goose/chó mèo meme động một bộ
     *   "Thú meme", gấu trúc mọi bộ một bộ.
     * - Nhân vật tên riêng giữ riêng: Bubu/Mochi/Milk & Mocha/
     *   Mofusand/Pusheen/Capoo/Cinnamoroll/Chiikawa/Qubylin/
     *   EggYolk/Loopy/Sanrio/Sumikko/Usagyuuun/Donut/Thỏ bảy
     *   màu/Vịt trắng heo hồng/Trứng Bắc Thảo — biến thể tên/
     *   số phần của chính nó gộp một.
     * Thứ tự rule có chủ ý: nhân vật tên riêng và gấu trúc/
     * trứng trước rule mèo/chó/meme chung, mèo/chó trước meme
     * chữ Việt (mèo meme Việt là Mèo meme, gấu trúc meme Việt
     * là Gấu trúc).
     */
    fun characterPack(
        label: String,
        id: String = "",
    ): Pair<String, String>? {
        MERGED_PACK_LABELS[id]?.let { return id to it }
        val norm = camelNorm(label, id)
        val flat = norm.replace(" ", "")
        val set = norm.split(' ').toSet()
        fun has(vararg words: String) = words.any { it in set }
        fun flatHas(vararg parts: String) =
            parts.any { it in flat }
        return when {
            ("milk" in set && "mocha" in set) ||
                flatHas("milkmocha", "mochamilk") ->
                "merged:milk-mocha" to "Milk & Mocha"
            flatHas("mofusand") ->
                "merged:mofusand" to "Mèo Mofusand"
            flatHas("pusheen") ->
                "merged:pusheen" to "Pusheen"
            flatHas("capoo") ->
                "merged:capoo" to "Mèo xanh Capoo"
            flatHas("cinnamoroll") ->
                "merged:cinnamoroll" to "Cinnamoroll"
            flatHas("chiikawa") ->
                "merged:chiikawa" to "Chiikawa"
            hasPhrase(norm, "gau truc") || has("panda") ->
                "merged:panda" to "Gấu trúc"
            hasPhrase(norm, "trung bac thao") ->
                "merged:trung-bac-thao" to "Trứng Bắc Thảo Xanh"
            has("loopy") -> "merged:loopy" to "Loopy"
            has("sanrio") -> "merged:sanrio" to "Sanrio"
            has("sumikko") -> "merged:sumikko" to "Sumikko"
            flatHas("usagyuuun") ->
                "merged:usagyuuun" to "Usagyuuun"
            has("donut") -> "merged:donut" to "Donut"
            hasPhrase(norm, "tho bay mau") ->
                "merged:tho-bay-mau" to "Thỏ bảy màu"
            hasPhrase(norm, "vit trang heo hong") ->
                "merged:vit-trang-heo-hong" to
                    "Vịt trắng heo hồng"
            flatHas("quby") -> "merged:quby" to "Qubylin"
            flatHas("eggyolk") || hasPhrase(norm, "egg yolk") ->
                "merged:egg-yolk" to "EggYolk"
            // Chó mèo meme chung là Thú meme, xét trước rule
            // mèo/chó riêng.
            hasPhrase(norm, "cho meo meme", "thu meme") ->
                "merged:animal-meme" to "Thú meme"
            // Mèo meme chung: mọi bộ mèo meme/ảnh thật.
            id in setOf(
                "meme-meo", "brokencats", "lovekittens",
                "gatinhuus", "miaww", "memeswithcats",
                "cats-memes-tiktok", "pack:meo-meme-anh",
                "pack:meo-hoa-trang", "pack:meo-luna",
            ) || flatHas(
                "brokencats", "lovekittens", "gatinhuus",
                "miaww", "memeswithcats", "catsmemes",
                "bananacat", "cryingcat",
            ) || hasPhrase(
                norm, "meo meme", "cat meme", "cats meme",
                "meo trang", "meo hoa trang", "meo luna",
            ) || (has("meo", "cat", "cats") &&
                has("meme", "memes")) ->
                "merged:cat-meme" to "Mèo meme"
            // Chó meme chung mọi giống.
            id in setOf(
                "meme-doge", "dogethedog", "pack:shiba",
            ) || has(
                "doge", "cheems", "chihuahua", "corgi", "pug",
                "shiba",
            ) || hasPhrase(norm, "cho meme", "dog meme") ||
                (has("cho", "dog", "dogs") &&
                    has("meme", "memes")) ->
                "merged:dog-meme" to "Chó meme"
            id in setOf("meme-pepe", "meme-apu", "pepetopanim") ||
                has("pepe", "apu") || flatHas("pepetopanim") ->
                "merged:pepe" to "Pepe"
            id in setOf(
                "meme-khac", "meme-wojak", "pack:meme-chu-viet",
            ) || has("wojak", "soyjak") || hasPhrase(
                norm, "meme chu viet", "meme viet", "be gai",
                "chill guy", "meme khac",
            ) -> "merged:meme-viet" to "Meme chữ Việt"
            flatHas("hamster") ->
                "merged:hamster" to "Hamster"
            has("capybara") || hasPhrase(norm, "kapi pipi") ->
                "merged:capybara" to "Capybara"
            id in setOf(
                "lolanimals", "raccoonreactions", "goose-honk",
            ) || has("raccoon", "goose", "lolanimals") ||
                hasPhrase(norm, "cho meo meme", "thu meme") ->
                "merged:animal-meme" to "Thú meme"
            else -> null
        }
    }

    /**
     * Id bộ AI đã biết theo tên, null nếu không phải. So trên
     * chuỗi bỏ khoảng trắng/dấu phân cách nên biến thể dính
     * chữ CapybaraChill/DongVatBieuCam/DaiDuongBieuCam/
     * MeoVanPhongLuoi/ShibaCorgiMeme/MeowlishAI đều gộp về
     * bộ AI đóng gói; cụm nhận diện đủ dài/đặc trưng nên
     * Capybara/DongVat/Shiba/Meowlish đứng một mình không
     * bị nhận nhầm thành AI.
     */
    fun aiPackId(label: String, id: String = ""): String? {
        val flat = camelNorm(label, id).replace(" ", "")
        return when {
            "capybarachill" in flat || "aicapybara" in flat ->
                "ai-capybara-chill"
            "shibacorgi" in flat -> "ai-shiba-corgi"
            "meovanphong" in flat -> "ai-meo-van-phong"
            "dongvatbieucam" in flat || "aidongvat" in flat ->
                "ai-dong-vat"
            "daiduongbieucam" in flat || "aidaiduong" in flat ->
                "ai-dai-duong"
            "meowlishai" in flat -> "meowlish-ai"
            else -> null
        }
    }

    /**
     * Id + nhãn bộ logic duy nhất của một bộ nguồn: Bubu mọi
     * nguồn -> một bộ "Bubu & Dudu", Mochi Peach + Peach
     * Goma mọi nguồn -> một bộ "Mochi Peach", nhân vật chắc
     * chắn cùng series (Mofusand/Milk & Mocha/Pusheen/
     * Capoo/Cinnamoroll/Chiikawa) -> một bộ, bộ AI đã biết
     * -> một bộ AI, còn lại giữ nguyên id/nhãn nguồn. Chỉ
     * gộp tầng hiển thị, file gốc trên máy không bị xóa.
     */
    fun canonicalPack(
        id: String,
        label: String,
    ): Pair<String, String> = when {
        isBubu(label, id) -> BUBU_PACK_ID to BUBU_LABEL
        isMochi(label, id) -> MOCHI_PACK_ID to MOCHI_LABEL
        // Mọi bộ AI cùng chủ đề gộp một bộ Meowlish AI duy
        // nhất (311 sticker đóng gói), không 6 chip AI nhỏ.
        aiPackId(label, id) != null || id in AI_PACK_LABELS ->
            "meowlish-ai" to "Meowlish AI"
        else -> characterPack(label, id) ?: (id to label)
    }

    /** Bộ có nguồn có sẵn (đóng gói/tải thêm đã tải): hiện ở
     *  tab Sticker. Bộ gộp có cả import lẫn có sẵn vẫn là bộ
     *  có sẵn, gồm đủ sticker mọi nguồn. */
    fun isAvailable(sources: Set<Source>): Boolean =
        Source.BUNDLED in sources || Source.DOWNLOADED in sources

    /** Bộ chỉ import thủ công/tự tạo: CHỈ hiện ở tab Của
     *  tôi, không lọt nhóm chủ đề/Ghim tab Sticker (v4.5). */
    fun isMineOnly(sources: Set<Source>): Boolean =
        !isAvailable(sources) &&
            (Source.IMPORTED in sources ||
                Source.CREATED in sources)

    /**
     * Ghim cũ (v4.1-v4.3, hai danh sách tab Sticker/Của tôi)
     * chuyển sang id bộ logic v4.4: ghim bất kỳ bộ Bubu/Mochi/
     * AI nào thành ghim bộ gộp, ghim còn lại giữ nguyên id.
     * Bộ ghim đang không hiện diện vẫn giữ trong danh sách để
     * tải/nhập lại là ghim tự trở lại như v4.1.
     */
    fun canonicalPinId(oldId: String, labelHint: String = ""): String {
        if (oldId.isEmpty()) return oldId
        val (id, _) = canonicalPack(oldId, labelHint.ifBlank { oldId })
        return id
    }

    /**
     * Nhóm cha chủ đề của một bộ con theo rule tên tổng quát
     * (áp cho đóng gói + tải thêm + import tay; tên import do
     * user đặt từ tên zip rất đa dạng). Thứ tự rule có chủ ý:
     * AI trước (Shiba Corgi Meme là AI, không phải Chó/Meme),
     * Bubu/Mochi vào Cute, mèo/chó trước meme (Meme mèo là
     * Mèo, Doge là Chó), meme người/bé gái/gấu trúc chữ Việt
     * vào Meme, nhân vật cute, động vật còn lại, cuối cùng
     * Của tôi cho bộ lạ — không bộ nào biến mất.
     */
    fun parentOf(label: String, id: String = ""): String {
        val norm = camelNorm(label, id)
        val flat = norm.replace(" ", "")
        if (aiPackId(label, id) != null ||
            hasToken(norm, "ai")
        ) {
            return "ai"
        }
        if (isBubu(label, id) || isMochi(label, id)) return "cute"
        // Bộ gộp lớn theo đúng nhóm của nó, không bị rule
        // chung kéo lệch (Thú meme là Thú, không phải Meme).
        when (canonicalPack(id, label).first) {
            "merged:cat-meme", "merged:mofusand",
            "merged:pusheen", "merged:capoo" -> return "cat"
            "merged:dog-meme" -> return "dog"
            "merged:pepe", "merged:meme-viet" -> return "meme"
            "merged:hamster", "merged:capybara",
            "merged:animal-meme", "merged:panda" ->
                return "animal"
            "merged:milk-mocha", "merged:cinnamoroll",
            "merged:chiikawa", "merged:trung-bac-thao",
            "merged:loopy", "merged:sanrio",
            "merged:sumikko", "merged:usagyuuun",
            "merged:donut", "merged:tho-bay-mau",
            "merged:vit-trang-heo-hong", "merged:quby",
            "merged:egg-yolk" -> return "cute"
        }
        val cat = hasToken(
            norm, "meo", "cat", "cats", "kitten", "kittens",
            "gatinhuus", "miaww", "miawwmiaww", "brokencats",
            "lovekittens", "mofusand", "capoo", "pusheen",
        ) || "brokencats" in flat || "lovekittens" in flat ||
            "memeswithcats" in flat || "catsmemes" in flat ||
            "mofusand" in flat || "pusheen" in flat ||
            "capoo" in flat
        val dog = hasToken(
            norm, "cho", "dog", "dogs", "shiba", "corgi", "pug",
            "doge", "cheems", "chihuahua",
        ) || "dogethedog" in flat
        if (cat && dog) {
            // Bộ trộn chó + mèo: meme thì Meme, còn lại Động vật.
            return if (hasToken(norm, "meme")) "meme" else "animal"
        }
        if (cat) return "cat"
        if (dog) return "dog"
        if (hasToken(
                norm, "meme", "pepe", "apu", "wojak", "soyjak",
                "pepetopanim",
            ) ||
            hasPhrase(
                norm, "chill guy", "be gai", "be chubby",
                "gau truc meme", "chu viet", "meme viet",
                "meme khac",
            )
        ) {
            return "meme"
        }
        if (hasToken(
                norm, "cute", "quby", "qubylin", "chiikawa",
                "hachiware", "sanrio", "loopy", "sumikko",
                "cinnamoroll", "shin", "kirby", "donut",
                "usagyuuun", "eggyolk", "goma",
            ) || "eggyolk" in flat || "milkmocha" in flat ||
            "cinnamoroll" in flat || "chiikawa" in flat ||
            hasPhrase(
                norm, "milk mocha", "peach goma", "an uong",
                "cap doi", "trung bac thao", "vit trang heo hong",
                "tho bay mau",
            )
        ) {
            return "cute"
        }
        if (hasToken(
                norm, "capybara", "hamster", "hamsters",
                "hamsterstg", "raccoon", "raccoonreactions",
                "goose", "vit", "ech", "tho", "heo", "gau",
                "animal", "animals", "lolanimals", "kapi",
                "pipi", "cao", "soc", "koala",
            ) ||
            hasPhrase(norm, "gau truc", "dong vat", "dai duong")
        ) {
            return "animal"
        }
        return "mine"
    }

    /**
     * Bộ có hiện trong nhóm cha [parentId] không (v4.5 tách
     * nguồn): Gần đây không phải bộ (lưới sticker vừa gửi,
     * xử lý riêng ở panel); Ghim tab Sticker chỉ bộ có sẵn
     * đang ghim; Của tôi chỉ bộ import/tự tạo; nhóm chủ đề
     * chỉ bộ có sẵn đúng chủ đề — bộ import khớp chủ đề
     * (Trứng Bắc Thảo Xanh) không còn hiện cả hai nơi.
     */
    fun inParent(
        parentId: String,
        packId: String,
        label: String,
        sources: Set<Source>,
        pinned: List<String>,
    ): Boolean = when (parentId) {
        RECENT_PARENT_ID -> false
        PINNED_PARENT_ID ->
            isAvailable(sources) && packId in pinned
        MINE_PARENT_ID -> isMineOnly(sources)
        else -> isAvailable(sources) &&
            topicParentOf(label, packId, sources) == parentId
    }

    /**
     * Nhóm chủ đề của một bộ theo nguồn (vòng tester v4.5):
     * bộ có sẵn không bao giờ mồ côi ở nhóm "mine" — bộ đóng
     * gói "Khác" hay bộ tải thêm tên lạ không khớp rule nào
     * vẫn phải hiện ở tab Sticker, fallback vào Cute (nhóm
     * nhân vật/dễ thương rộng nhất) thay vì biến mất khỏi
     * Sticker rồi chọn bộ lại đổ chip Của tôi. Hàng cha đã
     * vừa khít 390dp nên không thêm chip cha Khác riêng. Bộ
     * chỉ import/tự tạo giữ phân loại tên như cũ (không khớp
     * thì "mine", vốn chỉ hiện ở Của tôi).
     */
    fun topicParentOf(
        label: String,
        id: String = "",
        sources: Set<Source>,
    ): String {
        val parent = parentOf(label, id)
        return if (parent == MINE_PARENT_ID &&
            isAvailable(sources)
        ) {
            "cute"
        } else {
            parent
        }
    }

    /**
     * Bộ tải thêm CHƯA tải khớp truy vấn tìm ở tab Sticker
     * (vòng tester v4.5): tìm "mofusand"/"cinnamoroll" khi
     * chưa tải phải gợi ý "+ Tải thêm" đúng bộ đó, không báo
     * sai bộ nằm ở Của tôi. [catalog] là id -> tên bộ tải
     * thêm, [installedIds] id bộ đã tải; trả id/nhãn bộ logic
     * canonical (Mofusand 1+2 một gợi ý), bỏ bộ đã có bản tải
     * rồi vì tìm thường đã ra bộ đó.
     */
    fun downloadableSearchHints(
        query: String,
        catalog: List<Pair<String, String>>,
        installedIds: Set<String>,
    ): List<Pair<String, String>> {
        if (query.isBlank()) return emptyList()
        val installedCanonical = catalog
            .filter { it.first in installedIds }
            .map { canonicalPack("pack:${it.first}", it.second).first }
            .toSet()
        return catalog
            .filter { it.first !in installedIds }
            .map { canonicalPack("pack:${it.first}", it.second) }
            .filter { (id, label) ->
                id !in installedCanonical &&
                    matchesSearch(
                        query, id, label,
                        setOf(Source.DOWNLOADED),
                    )
            }
            .distinctBy { it.first }
    }

    /** Bản một nguồn của [inParent] (tương thích harness cũ). */
    fun inParent(
        parentId: String,
        packId: String,
        label: String,
        source: Source,
        pinned: List<String>,
    ): Boolean = inParent(
        parentId, packId, label, setOf(source), pinned,
    )

    /**
     * Tên ngắn trên chip bộ con (v4.5 bỏ số lượng/badge cho
     * bớt rối): bộ đã biết rút gọn (Mèo Mofusand -> Mofusand,
     * Động vật biểu cảm -> Động vật...), bộ import bỏ tiền
     * tố "Bộ/Sticker" thừa. Tên đầy đủ giữ ở nhãn bộ/mô tả
     * TalkBack/tìm kiếm.
     */
    fun shortLabel(packId: String, label: String): String {
        val known = when (packId) {
            "merged:mofusand" -> "Mofusand"
            "merged:capoo" -> "Capoo"
            "merged:chiikawa" -> "Chiikawa"
            "merged:cinnamoroll" -> "Cinnamoroll"
            "merged:milk-mocha" -> "Milk & Mocha"
            "merged:cat-meme" -> "Mèo meme"
            "merged:dog-meme" -> "Chó meme"
            "merged:pepe" -> "Pepe"
            "merged:meme-viet" -> "Meme chữ Việt"
            "merged:hamster" -> "Hamster"
            "merged:capybara" -> "Capybara"
            "merged:animal-meme" -> "Thú meme"
            "merged:panda" -> "Gấu trúc"
            "merged:quby" -> "Qubylin"
            "merged:egg-yolk" -> "EggYolk"
            "ai-dong-vat" -> "Động vật"
            "ai-dai-duong" -> "Đại dương"
            "ai-meo-van-phong" -> "Mèo VP"
            "ai-shiba-corgi" -> "Shiba Corgi"
            "ai-capybara-chill" -> "Capybara Chill"
            "meme-wojak" -> "Wojak"
            "meme-doge" -> "Doge & Cheems"
            "dogethedog" -> "Doge The Dog"
            "raccoonreactions" -> "Raccoon"
            "sillygoofyhamster" -> "Hamster"
            "hamsterstg" -> "Hamsters"
            "capybaraandco" -> "Capybara"
            "goose-honk" -> "Goose"
            "cats-memes-tiktok" -> "Cats TikTok"
            "memeswithcats" -> "Cats Memes"
            "pack:meo-meme-anh" -> "Mèo meme"
            "pack:meo-hoa-trang" -> "Mèo hóa trang"
            "pack:vit-ech" -> "Vịt & ếch"
            "pack:hamster-meme" -> "Hamster meme"
            "pack:shiba" -> "Shiba"
            "pack:an-uong" -> "Ăn uống"
            "pack:cap-doi" -> "Cặp đôi"
            "pack:shin-kirby" -> "Shin & Kirby"
            "pack:meo-luna" -> "Luna"
            else -> null
        }
        if (known != null) return known
        var text = label.trim().replace(Regex("\\s+"), " ")
        for (prefix in listOf(
            "Bộ sticker ", "Bộ ", "Sticker ", "sticker ",
        )) {
            if (text.startsWith(prefix)) {
                text = text.removePrefix(prefix).trim()
                break
            }
        }
        if (text.endsWith(" sticker", ignoreCase = true)) {
            text = text.dropLast(" sticker".length).trim()
        }
        return text.ifEmpty { label }
    }

    /** Chữ trên chip bộ con: tên ngắn, 📌 chỉ khi ghim và
     *  không ở trong nhóm Ghim (ở đó bộ nào cũng ghim, dấu
     *  là thừa). Không số lượng, không badge nguồn. */
    fun chipLabel(
        packId: String,
        label: String,
        pinned: Boolean,
        inPinnedParent: Boolean,
    ): String =
        (if (pinned && !inPinnedParent) "📌 " else "") +
            shortLabel(packId, label)

    /**
     * Chữ tìm kiếm của một bộ: tên + id + nhóm cha + nguồn,
     * đã chuẩn hóa không dấu ("tai them", "cua toi", "ai").
     * Nguồn tính theo nơi bộ hiện (v4.5): bộ có sẵn ghi
     * "co san" (+ "tai them" khi có nguồn tải thêm), bộ chỉ
     * import/tự tạo ghi "cua toi import" — bộ gộp Bubu/Mochi
     * có cả import vẫn là bộ có sẵn nên tìm "import" ở tab
     * Sticker không kéo nó ra như bộ import. Bộ gộp có thêm
     * alias dính chữ/đảo thứ tự (bubududu/dudububu,
     * mochipeach/peachmochi/peachgoma/gomapeach/peach goma,
     * milkmocha) để tìm tên cũ vẫn ra đúng bộ duy nhất;
     * alias chỉ gắn theo id bộ logic canonical nên không
     * dính bộ khác (Milk & Mocha không nhận alias Mochi).
     */
    fun searchText(
        packId: String,
        label: String,
        sources: Set<Source>,
    ): String {
        val sourceWords = when {
            isAvailable(sources) ->
                "dong goi co san" +
                    if (Source.DOWNLOADED in sources) {
                        " tai them da tai"
                    } else {
                        ""
                    }
            Source.CREATED in sources &&
                Source.IMPORTED !in sources ->
                "tu tao cua toi"
            else -> "import cua toi nhap"
        }
        val alias = when (canonicalPack(packId, label).first) {
            BUBU_PACK_ID -> "bubududu dudububu"
            MOCHI_PACK_ID ->
                "mochipeach peachmochi peachgoma gomapeach " +
                    "peach goma goma peach"
            "merged:milk-mocha" -> "milkmocha mochamilk"
            "merged:cat-meme" ->
                "brokencats lovekittens gatinhuus miaww " +
                    "banana cat crying cat meo hoa trang luna"
            "merged:dog-meme" ->
                "doge cheems shiba corgi pug chihuahua"
            "merged:pepe" -> "apu pepetopanim"
            "merged:meme-viet" -> "wojak soyjak be gai chill guy"
            "merged:animal-meme" -> "raccoon goose lolanimals"
            "meowlish-ai" ->
                "capybara chill shiba corgi meo van phong " +
                    "dong vat bieu cam dai duong bieu cam ai"
            else -> ""
        }
        return normalize(
            "$label $packId " +
                "${parentLabel(topicParentOf(label, packId, sources))} " +
                "$sourceWords $alias",
        )
    }

    fun searchText(
        packId: String,
        label: String,
        source: Source,
    ): String = searchText(packId, label, setOf(source))

    /**
     * Tìm bộ theo tên, gõ không dấu cũng ra: mọi từ trong
     * truy vấn phải khớp chữ tìm kiếm ("bubu", "peach goma",
     * "meo", "capy", "tai them"). Từ dài khớp chuỗi con, kể
     * cả trên chuỗi bỏ khoảng trắng nên tìm dính chữ
     * "bubududu"/"peachgoma"/"capybarachill" vẫn ra bộ gộp.
     * Từ ngắn <= 2 ký tự (vd "ai") chỉ khớp token rời: tìm
     * "ai" chỉ ra bộ AI thật, không dính bộ tải thêm chỉ vì
     * chữ nguồn "tai them" chứa "ai". Truy vấn rỗng không
     * khớp bộ nào. Phạm vi tab (Sticker chỉ bộ có sẵn, Của
     * tôi chỉ bộ import) do panel lọc trước khi gọi.
     */
    fun matchesSearch(
        query: String,
        packId: String,
        label: String,
        sources: Set<Source>,
    ): Boolean {
        val words = tokens(query)
        if (words.isEmpty()) return false
        val haystack = searchText(packId, label, sources)
        val hayTokens = haystack.split(' ').toSet()
        val hayFlat = haystack.replace(" ", "")
        return words.all { word ->
            if (word.length <= 2) {
                word in hayTokens
            } else {
                word in haystack || word in hayFlat
            }
        }
    }

    fun matchesSearch(
        query: String,
        packId: String,
        label: String,
        source: Source,
    ): Boolean = matchesSearch(query, packId, label, setOf(source))

}
