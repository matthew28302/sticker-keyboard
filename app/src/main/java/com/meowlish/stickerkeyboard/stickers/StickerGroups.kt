package com.meowlish.stickerkeyboard.stickers

import java.text.Normalizer

/**
 * Gom nhóm sticker hai tầng cha/con (v4.4, user 19/12/2026:
 * "gom nhóm các sticker cũ trong app và sticker import tay
 * lại. cho dễ tìm, chứ add nhiều quá. mỗi cái 1 mục, lướt quá
 * trời luôn" + "bubududu gom chung lại" + Mochi Peach gộp một
 * + sticker AI đóng gói mặc định).
 *
 * Lõi thuần Kotlin, không Android: phân loại bộ con vào nhóm
 * cha theo rule tên tổng quát, gộp Bubu/Mochi/AI thành một bộ
 * logic duy nhất, tìm bộ theo tên không dấu — kiểm được bằng
 * harness JVM thật (tests/kotlin/StickerGroupsV44Harness.kt).
 *
 * Cấu trúc 8 nhóm cha (hàng chip đầu tiên, gọn kiểu Gboard):
 * Ghim (chỉ khi có ghim) / Mèo / Chó / Meme & chữ Việt /
 * Cute & nhân vật / Thú (Động vật khác) / AI / Của (Của tôi
 * & khác: mọi bộ import + Tự tạo + bộ không khớp rule
 * nào). Bộ import khớp chủ đề hiện ở nhóm chủ đề của nó và
 * đồng thời ở Của tôi (hai lối vào cùng một bộ, không nhân
 * đôi sticker); bộ tải thêm hiện ở nhóm chủ đề, chip con ghi
 * dấu ⬇ và tìm "tai them" cũng ra. Không bộ nào biến mất:
 * không khớp rule nào thì vào Của tôi.
 */
object StickerGroups {

    enum class Source { BUNDLED, DOWNLOADED, IMPORTED, CREATED }

    data class Parent(
        val id: String,
        val chipLabel: String,
        val fullLabel: String,
    )

    // Chip cha tên ngắn không emoji (vòng 2 v4.4): hàng cha +
    // chip tìm phải thấy hết trong 390dp không lướt ngang;
    // tên đầy đủ vẫn ở fullLabel cho TalkBack/tìm kiếm/chip về.
    val PARENTS: List<Parent> = listOf(
        Parent("pinned", "Ghim", "Ghim"),
        Parent("cat", "Mèo", "Mèo"),
        Parent("dog", "Chó", "Chó"),
        Parent("meme", "Meme", "Meme & chữ Việt"),
        Parent("cute", "Cute", "Cute & nhân vật"),
        Parent("animal", "Thú", "Động vật khác"),
        Parent("ai", "AI", "AI"),
        Parent("mine", "Của", "Của tôi & khác"),
    )

    fun parentLabel(parentId: String): String =
        PARENTS.firstOrNull { it.id == parentId }?.fullLabel
            ?: parentId

    /** Tên ngắn trên chip cha/chip quay lại (vừa 390dp). */
    fun parentChipLabel(parentId: String): String =
        PARENTS.firstOrNull { it.id == parentId }?.chipLabel
            ?: parentId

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
     * can kiểu mochila/bubur/dudung/milkmocha/peachgoma không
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

    /** Bộ Mochi Peach (không gồm Milk Mocha/Peach Goma),
     *  kể cả dính chữ mochipeach/MochiPeach/Mochi2. */
    fun isMochi(label: String, id: String = ""): Boolean =
        hasCompoundCore(
            label, id,
            core = setOf("mochi"),
            companions = setOf("peach", "bubu", "dudu"),
        )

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
     * nguồn -> một bộ "Bubu & Dudu", Mochi mọi nguồn -> một
     * bộ "Mochi Peach", bộ AI đã biết -> một bộ AI, còn lại
     * giữ nguyên id/nhãn nguồn. Chỉ gộp tầng hiển thị, file
     * gốc trên máy không bị xóa.
     */
    fun canonicalPack(
        id: String,
        label: String,
    ): Pair<String, String> = when {
        isBubu(label, id) -> BUBU_PACK_ID to BUBU_LABEL
        isMochi(label, id) -> MOCHI_PACK_ID to MOCHI_LABEL
        else -> aiPackId(label, id)?.let { aiId ->
            aiId to (AI_PACK_LABELS[aiId] ?: label)
        } ?: (id to label)
    }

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
        val cat = hasToken(
            norm, "meo", "cat", "cats", "kitten", "kittens",
            "gatinhuus", "miaww", "miawwmiaww", "brokencats",
            "lovekittens", "mofusand", "capoo", "pusheen",
        ) || "brokencats" in flat || "lovekittens" in flat ||
            "memeswithcats" in flat || "catsmemes" in flat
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
            ) || "eggyolk" in flat ||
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

    /** Bộ có hiện trong nhóm cha [parentId] không: Ghim theo
     *  danh sách ghim, Của tôi gồm mọi import + Tự tạo + bộ
     *  không khớp chủ đề, nhóm chủ đề theo [parentOf]. */
    fun inParent(
        parentId: String,
        packId: String,
        label: String,
        source: Source,
        pinned: List<String>,
    ): Boolean = when (parentId) {
        "pinned" -> packId in pinned
        "mine" -> source == Source.IMPORTED ||
            source == Source.CREATED ||
            parentOf(label, packId) == "mine"
        else -> parentOf(label, packId) == parentId
    }

    /** Chữ tìm kiếm của một bộ: tên + id + nhóm cha + nguồn,
     *  đã chuẩn hóa không dấu ("tai them", "import", "ai").
     *  Hai bộ gộp có thêm alias dính chữ cả hai chiều
     *  (bubududu/dudububu, mochipeach/peachmochi) để tìm đảo
     *  thứ tự nhân vật vẫn ra đúng bộ; alias chỉ gắn theo id
     *  bộ logic canonical nên không dính bộ khác (Milk Mocha,
     *  Peach Goma không nhận alias Mochi Peach). Tìm đảo có
     *  khoảng trắng "dudu bubu"/"peach mochi" đã khớp token
     *  rời sẵn. */
    fun searchText(
        packId: String,
        label: String,
        source: Source,
    ): String {
        val sourceWords = when (source) {
            Source.BUNDLED -> "dong goi co san"
            Source.DOWNLOADED -> "tai them da tai"
            Source.IMPORTED -> "import cua toi nhap"
            Source.CREATED -> "tu tao cua toi"
        }
        val alias = when (canonicalPack(packId, label).first) {
            BUBU_PACK_ID -> "bubududu dudububu"
            MOCHI_PACK_ID -> "mochipeach peachmochi"
            else -> ""
        }
        return normalize(
            "$label $packId ${parentLabel(parentOf(label, packId))} " +
                "$sourceWords $alias",
        )
    }

    /**
     * Tìm bộ theo tên, gõ không dấu cũng ra: mọi từ trong
     * truy vấn phải khớp chữ tìm kiếm ("bubu", "meo", "capy",
     * "mochi peach", "tai them"). Từ dài khớp chuỗi con, kể
     * cả trên chuỗi bỏ khoảng trắng nên tìm dính chữ
     * "bubududu"/"mochipeach"/"capybarachill" vẫn ra bộ gộp.
     * Từ ngắn <= 2 ký tự (vd "ai") chỉ khớp token rời: tìm
     * "ai" chỉ ra bộ AI thật, không dính 15 bộ tải thêm chỉ
     * vì chữ nguồn "tai them" chứa "ai"; tìm "tai them" vẫn
     * ra bộ tải thêm. Truy vấn rỗng không khớp bộ nào.
     */
    fun matchesSearch(
        query: String,
        packId: String,
        label: String,
        source: Source,
    ): Boolean {
        val words = tokens(query)
        if (words.isEmpty()) return false
        val haystack = searchText(packId, label, source)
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

}
