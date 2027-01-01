package com.meowlish.stickerkeyboard.telex

/**
 * Meowlish Keyboard v6.7 (cum onset: phim dau la thanh vien
 * cum phu am dau hop le thi la chu noi dung, khong tai dien
 * giai thanh dau khi nguyen am toi — drama/drive/bring/three/
 * chrome identity tung phim; user chot tha dau tu do la go
 * them phim dau moi, khong lay chu cu thuoc onset lam dau,
 * tru escape doi marker da chot musse/dessign. Danh doi
 * oracle: cra/dra/gra/phra/thra la cum identity, dau hoi go
 * sau nguyen am car/dar/gar). v5.9 (audit segment yeu ho oo/ow/uw/w +
dd khong ke khong pha token dai: welcome/window/download/
afternoon/android identity; chi tiet weakSegmentBlocked).
v5.6 — parser Telex xac dinh (oracle dong nhat r58,
 * sua onset v5.6: phim dau dung truoc/trong onset la chu literal,
 * khong thanh dau thanh nguyen am phia sau — sho/shop/show/spa/
 * snow/fly identity tung phim, dau chi an khi dung sau toan bo
 * onset (hso, phjee; cra tu v6.7 la cum cr identity) hoac sau nguyen am/coda (has); onset
 * ngoai lai f/j khong nhan dau truoc nguyen am (fre/fresh/from
 * identity, fas van an); sa vs has phan biet.
 * Sua basic v5.2: ee+dau khong coda doc tieng Viet pheej=phe nang;
 * v5.4: z cuoi token go dau trong compose, z giua token la chu
 * literal nen horizon/freeze/crazy identity khi go that).
 * Mirror 1:1 cua tests/telex_test.py, mot ham duy nhat cua chuoi phim,
 * khong tu dien Anh, khong trong so:
 * - Doi khong-marker (pp/ll/mm/tt/...) identity tung phim, khoa literal.
 * - Token trung mot am tiet Viet doc tieng Viet (lux, test); tha
 *   dau/mu/moc/d tu do trong am tiet (dodori, hoawjc).
 * - Nhieu nhom nguyen am khong marker tuong minh identity
 *   (database/forest/safari, bac data thanh dat).
 * - Doi marker ss/ff/rr/xx/jj/zz: huy dau, display don khong hoi chu;
 *   commit khoi phuc doi chi khi ngay sau nguyen am + con nguyen am
 *   phia sau trong segment + khong ket thuc ck/tch/dge. Ba phim
 *   marker escape ra doi literal (stufff). Ngoai le v5.7
 *   (muse->musse): doi marker + e cam (cuoi chunk hoac + hau
 *   to bien to s/d/ly/ful/less/ness/ment/.../digit) ma ban don
 *   cua stem toi e cam bi doc dau Viet thi doi la escape,
 *   commit giu don (musse=muse/musses=muses/mussed=mused/
 *   mussely=musely/musse2=muse2); ban don da literal
 *   (giraffe/masse/finesse/mousse, ke ca +s/d) van khoi phuc
 *   doi. Danh doi: pierre/terre (va pierres/terres/pierre2,
 *   posse/posses) chot don piere/tere/pose; muon doi that go
 *   ba phim marker (pierrre/terrres/possses). Hau to khong
 *   bien to (mussel/russell/possess/possession/terrestrial/
 *   coffees/surreal) va er/est so sanh (lesser) khong vao
 *   ngoai le, van khoi phuc doi.
 * - Segment Viet chi mo khi marker tuong minh phuc trong token dai
 *   (nguyeenxlesson, duowngsupport); con lai literal. Concat la ham
 *   cua chuoi phim, khong ghep expected segment.
 * - Ba phim marker (run >= 3 sau nguyen am) escape thang moi parse
 *   Viet, ke ca cuoi am tiet Viet (asss=ass, tasss=tass, offf=off);
 *   bon phim ra ba (run-1). Segment explicit truoc run van doc Viet
 *   (duowngsss=duongss co dau).
 * - Onset qu/gi tach khoi cluster truoc khi kiem onset (quas, gias,
 *   giowf, giuwowngf doc dung dau).
 * - Rule dd/ee don le (r58 vong 2): segment marker tuong minh duy
 *   nhat la dd hoac ee khong mo trong token con nhom nguyen am
 *   ngoai segment, tru khi am tiet phuc: dau+coda, dau+luot, coda
 *   ng/nh/ch, nucleus phuc (ie/uye co mu), hoac kem loai marker
 *   khac (dodori dd+oo). address/middle/ladder/sudden/
 *   seenlesson/pheejlesson identity o segment (address con ss
 *   cuoi theo rule doi marker, addresss moi ra address);
 *   nguyeenx/tieeng/ddaang/bieen segment van mo. v5.3 chi toi
 *   uu toc do/bo code chet, hanh vi giu nguyen v5.2 (differential
 *   fuzz so snapshot v5.2 lech 0).
 *   Toan token mot am tiet Viet doc tieng Viet ke ca ee+dau
 *   khong coda (pheej=phe nang, deer=de hoi, bees=be sac).
 * - Flicker (user v5.6 "ket qua dung nhung qua trinh go chu
 *   loan"): display on dinh cho prefix con hoan thien duoc
 *   thanh am tiet Viet/segment (usu=uu co sac roi usuw=uu co
 *   moc sac, uwo=uo co moc roi uwow=uo moc, thuwo, dduwso,
 *   nguyeenxl=nguyenl co dau) thay vi un-render ve literal
 *   roi render lai. Chi display compose, commit/final oracle
 *   khong doi; token het duong Viet (push/wish/afuck/horizon)
 *   giu literal nhu cu. Doi marker display don/commit doi giu.
 */
object TelexEngine {

    data class ToneCancelSiteState(
        val key: Char,
        val index: Int,
        val proven: Boolean,
        val commitDouble: Boolean = false,
    )

    private const val VOWELS = "aeiouy"
    private const val TONE_KEYS = "sfrxj"
    private const val MARKER_KEYS = "sfrxjz"
    // Chu co doi khong-marker khoa literal: bb cc gg hh kk ll mm
    // nn pp qq tt vv yy (doi = hai chu giong nhau thuoc tap nay)
    private const val NONMARKER_DOUBLE_LETTERS = "bcghklmnpqtvy"
    private val TONE_TABLE = mapOf(
        'a' to "aáàảãạ", 'ă' to "ăắằẳẵặ", 'â' to "âấầẩẫậ",
        'e' to "eéèẻẽẹ", 'ê' to "êếềểễệ", 'i' to "iíìỉĩị",
        'o' to "oóòỏõọ", 'ô' to "ôốồổỗộ", 'ơ' to "ơớờởỡợ",
        'u' to "uúùủũụ", 'ư' to "ưứừửữự", 'y' to "yýỳỷỹỵ",
    )
    private fun toneIndex(key: Char): Int = when (key) {
        's' -> 1; 'f' -> 2; 'r' -> 3; 'x' -> 4; 'j' -> 5; else -> 0
    }

    private val ONSETS = setOf(
        "", "b", "c", "ch", "d", "f", "g", "gh", "gi", "h", "k",
        "kh", "l", "m", "n", "ng", "ngh", "nh", "p", "ph", "qu", "j",
        "r", "s", "t", "th", "tr", "v", "x",
    )
    private val CODAS = setOf("", "c", "ch", "m", "n", "ng", "nh", "p", "t")

    // cluster telex -> Triple(rendered, toneIdx, explicit)
    private val CLUSTERS: Map<String, Triple<String, Int, Boolean>> =
        buildMap {
            for ((c, t) in listOf(
                "a" to 0, "ai" to 0, "ao" to 0, "au" to 0, "ay" to 0,
                "e" to 0, "eo" to 0, "i" to 0, "ia" to 0, "io" to 0,
                "iu" to 0, "o" to 0, "oa" to 1, "oe" to 1, "oi" to 0,
                "u" to 0, "ua" to 0, "ui" to 0, "uy" to 1, "y" to 0,
                "oai" to 1, "oay" to 1, "oeo" to 1, "uai" to 1,
                "uay" to 1, "uya" to 1, "uyu" to 1, "iao" to 1,
                // v7.5 oracle user: khong tu them mu/dau.
                // ie/ye/uo/ue... giu nguyen chu thuong; chi
                // iee/yee/uoo/uee (phim nguyen am doi that)
                // moi thanh ie/yee/uo/ue co mu.
                "ie" to 1, "ye" to 1, "uo" to 1, "ue" to 1,
                "ieu" to 1, "yeu" to 1, "uoi" to 1, "uye" to 2,
            )) put(c, Triple(c, t, false))
            for ((c, r, t) in listOf(
                Triple("aa", "â", 0), Triple("aau", "âu", 0),
                Triple("aay", "ây", 0), Triple("aw", "ă", 0),
                Triple("ee", "ê", 0),
                Triple("eeu", "êu", 0), Triple("iee", "iê", 1),
                Triple("ieeu", "iêu", 1), Triple("oo", "ô", 0),
                Triple("ooi", "ôi", 0), Triple("ow", "ơ", 0),
                Triple("owi", "ơi", 0), Triple("oaw", "oă", 1),
                Triple("uw", "ư", 0), Triple("uwa", "ưa", 0),
                Triple("uaw", "ưa", 0), Triple("uwi", "ưi", 0),
                Triple("uow", "ươ", 1), Triple("uowi", "ươi", 1),
                Triple("uoiw", "ươi", 1), Triple("woi", "ươi", 1),
                Triple("uowu", "ươu", 1), Triple("wou", "ươu", 1),
                Triple("uoo", "uô", 1), Triple("uooi", "uôi", 1),
                Triple("uee", "uê", 1), Triple("uaa", "uâ", 1),
                Triple("uyee", "uyê", 2), Triple("yee", "yê", 1),
                Triple("yeeu", "yêu", 1), Triple("uayw", "uây", 1),
                Triple("owu", "ơu", 0), Triple("uwow", "ươ", 1),
                Triple("uwowi", "ươi", 1), Triple("uwowu", "ươu", 1),
                Triple("uwu", "ưu", 0), Triple("uuw", "ưu", 0),
                Triple("uaay", "uây", 1), Triple("uouw", "ươu", 1),
                Triple("oiw", "ơi", 0), Triple("uiw", "ưi", 0),
            )) put(c, Triple(r, t, true))
        }
    // v6.0 tha modifier tu do: doi nguyen am mu (aa/ee/oo) bi
    // tach boi mot chu luot (keue = keeu = keu), moi hoan vi
    // cua ewu. uee mo ho eu/ue xu ly theo onset o parseBody
    // (kuee=keu, huee=hue). Khong hoan vi tu do moi cluster.
    private val FREE_CLUSTER_ALIASES = mapOf(
        "eue" to ("êu" to 0),
        "aua" to ("âu" to 0), "aya" to ("ây" to 0),
        "oio" to ("ôi" to 0), "eie" to ("iê" to 1),
        "ieue" to ("iêu" to 1), "eieu" to ("iêu" to 1),
        "ueye" to ("uyê" to 2), "ouo" to ("uô" to 1),
        "ouoi" to ("uôi" to 1), "uoio" to ("uôi" to 1),
        "auay" to ("uây" to 1), "uaya" to ("uây" to 1),
    )
    private val IMPLICIT = mapOf(
        "ie" to ("iê" to 1), "ye" to ("yê" to 1), "uo" to ("uô" to 1),
        "ue" to ("uê" to 1), "ieu" to ("iêu" to 1), "yeu" to ("yêu" to 1),
        "uoi" to ("uôi" to 1), "uye" to ("uyê" to 2),
    )
    private val GLIDE_NUCLEI = setOf(
        "ai", "ao", "au", "ay", "eo", "io", "iu", "oi", "ui", "âu", "ây",
        "êu", "ôi", "ơi", "ươi", "ươu", "iêu", "yêu", "oai", "oay",
        "uai", "uay", "iao", "oeo", "ưi", "uôi", "uây", "ưu", "ơu",
    )

    private fun applyTone(rendered: String, toneIdx: Int, tone: Char): String {
        if (tone == '\u0000') return rendered
        val base = rendered[toneIdx]
        val toned = TONE_TABLE.getValue(base)[toneIndex(tone)]
        return rendered.substring(0, toneIdx) + toned +
            rendered.substring(toneIdx + 1)
    }

    private fun onsetOk(onset: String, rendered: String): Boolean =
        when (onset) {
            "gh", "ngh" -> rendered[0] in "eêi"
            "k" -> rendered[0] in "eêiy"
            "c", "g", "ng" -> rendered[0] in "aăâoôơuư"
            "qu" -> rendered[0] in "aăâeêioôơy"
            else -> true
        }

    private fun codaOk(rendered: String, coda: String): Boolean {
        if (coda.isEmpty()) return true
        if (rendered in GLIDE_NUCLEI) return false
        return when (coda) {
            "ch" -> rendered.last() in "aeiê" || rendered == "uy"
            "nh" -> rendered.last() in "aeiêy" ||
                rendered in setOf("uy", "oa")
            "c" -> rendered.last() in "aăâoôơuưêie" ||
                rendered in setOf("oa", "oe", "oă", "uâ", "iê")
            "ng" -> rendered.last() in "aăâeêioôơuư" ||
                rendered in setOf("ia", "ua", "oa", "ươ", "iê", "uô", "uyê")
            else -> true
        }
    }

    private class Parse(
        val output: String,
        val tone: Char = '\u0000',
        val tonePositions: List<Int> = emptyList(),
        val explicit: Boolean = false,
        val complex: Boolean = false,
        val kind: String = "viet",
        val onset: String = "",
        val coda: String = "",
        val dd: Boolean = false,
        val rendered: String = "",
        val cluster: String = "",
    )

    private val parseCache = HashMap<String, Parse?>()

    private fun parseSyllable(s: String): Parse? {
        if (parseCache.containsKey(s)) return parseCache[s]
        val result = parseSyllableUncached(s)
        if (parseCache.size > 32768) parseCache.clear()
        parseCache[s] = result
        return result
    }

    private fun parseSyllableUncached(s: String): Parse? {
        if (s.isEmpty() || s.length > 14 ||
            s.any { it !in 'a'..'z' }
        ) return null
        if (s == "dd") {
            return Parse("đ", explicit = true, complex = true,
                onset = "d", dd = true)
        }
        // Doi khong-marker (pp/ll/yy...) khong the la onset/coda/
        // cluster va phim dau/dd khong xoa duoc chung (ke ca echo:
        // echo can chu cuoi a/e/o, doi duy nhat tan cung nguyen am
        // la yy ma rendered khong co base map ra y).
        for (i in 0 until s.length - 1) {
            if (s[i] == s[i + 1] && s[i] in NONMARKER_DOUBLE_LETTERS) return null
        }
        val tonePos = s.indices.filter { s[it] in TONE_KEYS }
        // Chi dinh toi da 2 phim dau, phan con lai phai nam trong
        // onset ma onset chua toi da 1 chu sfrxj (s/f/r/x/j don).
        if (tonePos.size >= 4) return null
        val designations = mutableListOf<List<Int>>(emptyList())
        for (i in tonePos) designations.add(listOf(i))
        for (a in tonePos.indices) {
            for (b in a + 1 until tonePos.size) {
                designations.add(listOf(tonePos[a], tonePos[b]))
            }
        }
        var best: Parse? = null
        var bestScore: List<Int>? = null
        for (des in designations) {
            val p = parseWithTones(s, des) ?: continue
            // Hoa thi phim dau muon hon thang (rjac=rac nang:
            // r onset j dau, khong phai j onset r dau)
            val score = listOf(
                p.onset.length,
                if (p.tone != '\u0000') 1 else 0,
                if (p.explicit) 1 else 0,
                -des.size,
                des.sum(),
            )
            if (bestScore == null ||
                compareScores(score, bestScore!!) > 0
            ) {
                bestScore = score
                best = p
            }
        }
        if (best != null) return best
        // Nguyen am echo cuoi chi khi khong parse exact duoc:
        // tiengse=tiengs+e; riee parse exact rie thang echo ie hoi
        if (s.length >= 4 && s.last() in VOWELS) {
            val p = parseSyllable(s.dropLast(1))
            if (p != null && p.rendered.isNotEmpty()) {
                val base = mapOf('â' to 'a', 'ê' to 'e', 'ô' to 'o')
                if (p.rendered.any { base[it] == s.last() }) return p
            }
        }
        return null
    }

    private fun compareScores(a: List<Int>, b: List<Int>): Int {
        for (i in a.indices) {
            if (a[i] != b[i]) return a[i] - b[i]
        }
        return 0
    }

    // v6.7: cum phu am dau theo template am vi, khong danh
    // sach token: obstruent + liquid (br/cr/dr/fr/gr/kr/pr/tr/
    // vr/zr, bl/cl/dl/fl/gl/kl/pl/tl/vl/zl), s + obstruent +
    // liquid (str/scr/spr/skr/spl/skl...), digraph fricative/
    // affricate + liquid (chr/shr/thr/phr/khr/ghr, chl/shl/
    // thl/phl...). Phim dau (chi r la liquid trong sfrxj) dung
    // o vi tri liquid cua cum la chu noi dung cua onset, khong
    // phai dau hoi cua nguyen am sau (drama, bring, three,
    // chrome). Cum khong hop le (hr/sr/xr/mr/nr/lr, ng/nh/ngh
    // + r, gi/qu + r) khong vao template: phim dau sau onset
    // van tha tu do (hra, sra, gira).
    private fun isOnsetCluster(seq: String): Boolean {
        val obstruents = "bcdfgkptvz"
        val liquids = "lr"
        val digraphHeads = setOf("ch", "sh", "th", "ph", "kh", "gh")
        return when (seq.length) {
            2 -> seq[0] in obstruents && seq[1] in liquids
            3 -> (seq[0] == 's' && seq[1] in obstruents &&
                seq[2] in liquids) ||
                (seq.substring(0, 2) in digraphHeads &&
                    seq[2] in liquids)
            else -> false
        }
    }

    // v5.6: phim dau chi an khi dung sau toan bo onset trong thu
    // tu phim that. Dau truoc/trong onset (sho, spa, squa, csha,
    // qsua, gsia, tsra, dsda, sdda) la chu literal cua onset,
    // khong dao thu tu thanh dau cua nguyen am phia sau. Dau sau
    // onset (hso, phjee, sfa, qusa, gisa, ddsa) va sau
    // nguyen am/coda (has, pheej) giu nguyen tha dau tu do.
    // Onset ngoai lai f/j khong nhan dau truoc nguyen am
    // (fre/fresh/from/jra identity), dau sau nguyen am van an
    // (fas, jas). Dau truoc nguyen am khong onset dung truoc
    // (ke ca cap thay dau fre/fra) cung la chu literal.
    // v6.7: phim dau la thanh vien cum onset hop le (r trong
    // dr/cr/gr/phr/thr/str...) la chu noi dung da go, khong tai
    // dien giai thanh dau khi nguyen am toi (dra/drama/bring/
    // three/chrome identity tung phim, ke ca cap thay dau
    // drsa/phrsa ma phim dau dau tien la thanh vien cum). Dau
    // go moi sau toan bo cum + nguyen am trong segment plain
    // nay cung khong an (dras/fras/stras identity nhu blas);
    // muon dau hoi cho am tiet Viet go sau nguyen am (dar).
    private fun toneAfterOnset(
        s: String,
        des: List<Int>,
        p: Parse,
        bodyRaw: List<Int>,
        removedDRaw: Int,
    ): Boolean {
        val onsetRaw = bodyRaw.take(p.onset.length).toMutableList()
        // Chu d thua cua đ chi thuoc onset khi dung truoc nguyen
        // am (ddsa, dsda); d tha sau nguyen am la modifier tu do,
        // dau dung truoc no van an (dasd, dodori).
        if (removedDRaw >= 0 && bodyRaw.size > p.onset.length &&
            removedDRaw < bodyRaw[p.onset.length]
        ) onsetRaw.add(removedDRaw)
        if (onsetRaw.isNotEmpty() && des.min() < onsetRaw.max()) {
            return false
        }
        // v6.7: phim dau chi dinh (ke ca phim dau tien cua cap
        // thay dau) nam ngay sau cac chu phu am dau segment va
        // cung chung tao cum onset hop le thi la chu noi dung,
        // khong phai dau (dra, phra, drsa, three).
        for (pos in des) {
            val prefix = s.substring(0, pos)
            if (prefix.length in 1..2 &&
                prefix.all { it !in VOWELS && it != 'w' } &&
                isOnsetCluster(prefix + s[pos])
            ) return false
        }
        if (p.onset.isEmpty() && bodyRaw.isNotEmpty() &&
            des.min() < bodyRaw[0]
        ) return false
        if ((p.onset == "f" || p.onset == "j") &&
            bodyRaw.size > p.onset.length &&
            des.min() < bodyRaw[p.onset.length]
        ) return false
        return true
    }

    private fun parseWithTones(s: String, des: List<Int>): Parse? {
        var tone = '\u0000'
        var cancel = false
        if (des.size == 1) {
            tone = s[des[0]]
        } else if (des.size == 2) {
            if (s[des[0]] == s[des[1]]) {
                val between = s.substring(des[0] + 1, des[1])
                if (between.any { it in VOWELS }) return null
                cancel = true
            } else {
                if (des[1] != des[0] + 1) return null
                tone = s[des[1]]
            }
        }
        val rest = when (des.size) {
            0 -> s
            1 -> s.substring(0, des[0]) + s.substring(des[0] + 1)
            else -> s.substring(0, des[0]) +
                s.substring(des[0] + 1, des[1]) +
                s.substring(des[1] + 1)
        }
        val dPositions = rest.indices.filter { rest[it] == 'd' }
        // Vi tri raw cua tung chu trong rest/body de kiem thu tu
        // dau so voi onset (v5.6); chi tinh khi co dau that, huy
        // dau giu nguyen escape doi marker.
        val restRaw = if (tone != '\u0000') {
            s.indices.filter { it !in des }
        } else {
            emptyList()
        }
        data class Variant(
            val body: String,
            val dd: Boolean,
            val bodyRaw: List<Int>,
            val removedDRaw: Int,
        )
        val variants = mutableListOf(Variant(rest, false, restRaw, -1))
        if (dPositions.size == 2) {
            for (k in dPositions) {
                // v6.8 F8: d cuoi ngay sau doi nguyen am
                // aa/ee/oo khong hoi to thanh dd (daad/deed/
                // dood/indeed identity nhu cook); dd dau van
                // la duong go da/e/o mu. Dad/ded/dod mot
                // nguyen am giu oracle cu.
                if (k == rest.length - 1 && k >= 2 &&
                    rest.substring(k - 2, k) in
                    setOf("aa", "ee", "oo") &&
                    dPositions[0] < k - 2
                ) continue
                variants.add(
                    Variant(
                        rest.substring(0, k) + rest.substring(k + 1),
                        true,
                        restRaw.take(k) + restRaw.drop(k + 1),
                        if (tone != '\u0000') restRaw[k] else -1,
                    ),
                )
            }
        } else if (dPositions.size > 2) {
            return null
        }
        for ((body, dd, bodyRaw, removedDRaw) in variants) {
            val p = parseBody(body, tone, dd) ?: continue
            if (tone != '\u0000' &&
                !toneAfterOnset(s, des, p, bodyRaw, removedDRaw)
            ) continue
            if (cancel) {
                // Huy dau doi phim: nucleus tuong minh + coda thi
                // modifier giu nguyen, chi dau thanh bi huy
                // (aatss=âts, tieengss=tiêngs, duowngss=dươngs,
                // ddanss=đans); khong coda giu oracle cu
                // (caass=caas, cass=cas).
                // v6.2: co coda thi nucleus giu nguyen ke ca
                // implicit (tiecss=tiêcs, tiengss=tiêngs nhu
                // explicit tieengss); khong coda oracle cu
                // (caass=caas, cass=cas).
                val out = if (p.coda.isNotEmpty() &&
                    des[1] == s.length - 1
                ) {
                    p.output + s[des[1]]
                } else {
                    s.substring(0, des[0]) + s.substring(des[0] + 1)
                }
                return Parse(
                    out, tonePositions = des,
                    explicit = p.explicit ||
                        (p.coda.isNotEmpty() &&
                            des[1] == s.length - 1),
                    complex = p.complex, kind = "cancel",
                    onset = p.onset, coda = p.coda, dd = dd,
                    rendered = p.rendered, cluster = p.cluster,
                )
            }
            return Parse(
                p.output, tone = tone, tonePositions = des,
                explicit = p.explicit || dd, complex = p.complex,
                onset = p.onset, coda = p.coda, dd = dd,
                rendered = p.rendered, cluster = p.cluster,
            )
        }
        return null
    }

    private fun parseBody(body: String, tone: Char, dd: Boolean): Parse? {
        val n = body.length
        val i0 = body.indexOfFirst { it in VOWELS || it == 'w' }
        if (i0 < 0) return null
        var i1 = i0
        while (i1 < n && (body[i1] in VOWELS || body[i1] == 'w')) i1++
        var onset = body.substring(0, i0)
        var cluster = body.substring(i0, i1)
        var coda = body.substring(i1)
        if ('w' in coda) {
            cluster += "w".repeat(coda.count { it == 'w' })
            coda = coda.replace("w", "")
        }
        if (coda.any { it in VOWELS || it == 'w' }) return null
        // Onset qu/gi: chu u/i thuoc onset, cluster bat dau sau no.
        // Tach truoc khi kiem onset (qua=qu+a, gia=gi+a, giow=gi+ow).
        if (onset == "q" && cluster.startsWith("u") && cluster.length > 1) {
            onset = "qu"
            cluster = cluster.substring(1)
        } else if (onset == "g" && cluster.startsWith("i") &&
            cluster.length > 1 &&
            cluster !in setOf("ie", "iee", "ieu", "ieeu")
        ) {
            onset = "gi"
            cluster = cluster.substring(1)
        }
        if (onset !in ONSETS && !(dd && onset == "d")) return null
        val giI = onset == "g" && cluster in
            setOf("i", "ie", "iee", "ieu", "ieeu") // gi/gie/gieu
        if (coda !in CODAS) return null
        var info = CLUSTERS[cluster]
        // Implicit ca ngang: hue=huê, chieu=chiêu (uu tien Viet)
        if (info == null && cluster in IMPLICIT) {
            val (rendered, toneIdx) = IMPLICIT.getValue(cluster)
            info = Triple(rendered, toneIdx, false)
        }
        if (info == null && cluster in FREE_CLUSTER_ALIASES) {
            val (rendered, toneIdx) =
                FREE_CLUSTER_ALIASES.getValue(cluster)
            info = Triple(rendered, toneIdx, true)
        }
        if (info == null) return null
        if (cluster == "uee" && !onsetOk(onset, info.first) &&
            onsetOk(onset, "êu")
        ) {
            // kuee: hoan vi thu ba cua êu (keeu/keue/kuee).
            info = Triple("êu", 0, true)
        }
        val (rendered, toneIdx, explicit) = info
        if (!giI && !onsetOk(onset, rendered)) return null
        if (!codaOk(rendered, coda)) return null
        val onsetOut = if (dd) "đ" else onset
        val out = onsetOut + applyTone(rendered, toneIdx, tone) + coda
        val complex = coda.isNotEmpty() || rendered in GLIDE_NUCLEI ||
            dd || cluster == "w"
        return Parse(
            out, tone = tone, explicit = explicit || dd,
            complex = complex, onset = onset, coda = coda, dd = dd,
            rendered = rendered, cluster = cluster,
        )
    }

    private fun escapeParse(s: String): String? {
        if (s.length >= 2 && s.last() == s[s.length - 2] &&
            s.last() in "aeowd"
        ) {
            val c = s.last()
            if (s.length >= 3 && s[s.length - 3] == c) return s.dropLast(1)
            if (c == 'w' && s.length >= 3 && s[s.length - 3] in VOWELS) {
                return s.dropLast(1)
            }
            if (c in "aeo" && s.length >= 4 &&
                s[s.length - 3] !in VOWELS && c in s.dropLast(3)
            ) return s.dropLast(1)
            if (c == 'd' && 'd' in s.dropLast(2)) return s.dropLast(1)
        }
        if (s == "ww") return "w"
        return null
    }

    // rest sau doi marker co dang e cam + hau to bien to khong:
    // "" (musse), s/d/ly (musses/mussed/mussely), hau to phai
    // sinh ful/less/ness/ment/hood/wise/ship/dom/like (ke ca
    // noi chuoi: mussefulness), digit/_/- tail (musse2/
    // musse_2/musse-2), tail digit/_/- va s/ly o cho hop le
    // (mussedly/musselessly/musses2). Hau to bat dau nguyen am
    // (coffees e+es, surreal e+al, musseing e+ing), hau to
    // khong bien to (mussel e+l, russell e+ll, possess e+ss,
    // possession e+ssion, terrestrial e+strial) va er/est so
    // sanh (lesser/lessest) tra false de doi that van khoi
    // phuc; musser/fixxer go thang ban don identity.
    private fun silentESuffix(rest: String): Boolean {
        if (!rest.startsWith("e")) return false
        val suffix = rest.substring(1)
        if (suffix.isEmpty() || suffix[0].isDigit() ||
            suffix[0] in "_-"
        ) return true
        fun tailOk(tail: String, words: List<String>): Boolean {
            if (tail.isEmpty() || tail[0].isDigit() ||
                tail[0] in "_-"
            ) return true
            for (word in words) {
                if (tail == word) return true
                if (tail.startsWith(word) &&
                    tail.length > word.length &&
                    (tail[word.length].isDigit() ||
                        tail[word.length] in "_-")
                ) return true
            }
            return false
        }
        // Bien to don: s khong nhan tail s (possess/
        // possession), d nhan ly (mussedly). Khong r/st: lesser.
        for ((core, words) in listOf(
            "ly" to emptyList<String>(),
            "s" to emptyList<String>(),
            "d" to listOf("ly"),
        )) {
            if (suffix.startsWith(core) &&
                tailOk(suffix.substring(core.length), words)
            ) return true
        }
        // Phai sinh noi chuoi mot tro len, tail s/ly/digit.
        val deriv = listOf(
            "less", "ness", "ment", "hood", "wise", "ship",
            "like", "ful", "dom",
        )
        var rest2 = suffix
        var consumed = false
        while (true) {
            val core = deriv.firstOrNull { rest2.startsWith(it) }
                ?: break
            rest2 = rest2.substring(core.length)
            consumed = true
        }
        return consumed && tailOk(rest2, listOf("s", "ly"))
    }

    private fun restoreDouble(s: String, i: Int): Boolean {
        if (i == 0 || s[i - 1] !in VOWELS) return false
        val rest = s.substring(i + 2)
        var k = 0
        while (k < rest.length && rest[k] !in VOWELS) k++
        if (k >= rest.length) return false
        val chunk = rest.substring(k + 1)
        if (chunk.startsWith("ck") || chunk.startsWith("tch") ||
            chunk.startsWith("dge")
        ) return false
        // Escape e cam (v5.7 muse->musse, vong 2 hau to): doi
        // marker + e cam + hau to bien to (silentESuffix) ma
        // ban don-marker cua stem toi e cam bi doc thanh dau
        // Viet (compose don-stem != display doi-stem; xet stem
        // vi ban don + hau to tu no da literal, muses identity)
        // thi doi la phim thoat huy dau, commit giu chu don
        // (musse=muse, musses=muses, mussed=mused, mussely=
        // musely, musse2=muse2, liffe=life, liffed=lifed); ban
        // don-stem da literal (giraffe/masse/finesse/mousse/
        // amusse, ke ca giraffes/masses) thi doi la chu doi
        // that, van khoi phuc. Danh doi: pierre/terre va
        // pierres/terres/pierre2/posse/posses chot don piere/
        // tere/pieres/teres/piere2/pose/poses; muon doi that
        // go ba phim marker (pierrre/terrres/possses).
        // v6.0 escape gn (dessign -> design): doi marker sau
        // onset+nguyen am, rest la nguyen am + "gn" thi doi la
        // phim thoat huy dau o moi marker (dessign/ressign/
        // deffign + hau to). Nguyen am tran truoc doi (assign/
        // helloassign) van khoi phuc doi that; mission/office/
        // coffee/possible/assistant khong doi. Ba phim marker
        // ra doi that (desssign).
        if (rest.length >= 3 && rest[0] in VOWELS &&
            rest.substring(1, 3) == "gn" && i >= 2 &&
            s[i - 2] !in VOWELS
        ) return false
        // v7.9 escape marker doi (user may that go
        // character dung tung phim: cha+r=cha hoi, r nua
        // huy dau thanh char, go tiep acter hien character
        // nhung space chot charracter). Doi marker la phim
        // thoat huy dau, khong phai chu doi that, khi:
        // 1. Marker x/j: chinh ta Anh khong co xx/jj giua
        //    nguyen am (luxxury=luxury, oxxygen=oxygen,
        //    exxample=example, ajjax=ajax, boxxes=boxes);
        //    doi that go ba phim (exxxon). z giu khoi phuc
        //    vi zz that co dazzle/puzzle.
        // 2. Echo nguyen am + cum phu am dong am tiet sau
        //    + stem co onset: cha+rr+acter (character),
        //    pre+ss+ent (present). Giu doi that cung echo
        //    ma cum la ng/nh/ch hoac doi marker
        //    (messenger/arrange ng, embarrass/harassment/
        //    assassin ss), cum don (narrative/barrage),
        //    stem khong onset (essential/essence/arrange).
        //    Danh doi: terrestrial chot terestrial, muon
        //    doi that go ba phim marker.
        // 3. Cum nguyen am ngay truoc doi marker, khong
        //    phai e cam/ing/echo-ng: rea+ss+on (reason),
        //    sea+ss+on (season), ea+ss+y (easy),
        //    cou+ss+in (cousin), poi+ss+on (poison),
        //    thou+ss+and (thousand). Giu doi that
        //    earring (ing), rearrange (echo-ng), mousse
        //    (e cam, nhanh duoi); e cam cum nguyen am
        //    cause/house/noise/loose/please/cheese van
        //    khoi phuc nhu cu (go don cuoi token da dung,
        //    escape doi la danh doi da ghi o e cam).
        // Ngoai ba ho nay doi marker giua nguyen am van
        // la chu doi Anh that khoi phuc o commit
        // (office/coffee/messenger/lesson/mission/
        // different/possible/traffic/classic/carry/
        // mirror/correct/current/narrative...), ke ca
        // dang mo ho basic/music/direct/parent/server/
        // discover/software ma ban don go thang cuoi
        // token da ve dung (tru software) — khong tu dien
        // Anh thi khong tach duoc hai y dinh cung chuoi
        // phim, oracle giu doi that cho ho mo ho nay.
        if (s[i] in "xj") return false
        if (k == 0 && rest[0] == s[i - 1] &&
            chunk.length >= 2 &&
            chunk[0] !in VOWELS && chunk[1] !in VOWELS &&
            chunk.substring(0, 2) !in
            setOf("ng", "nh", "ch", "ss", "ff", "rr", "xx", "jj") &&
            s.substring(0, i).any { it !in VOWELS }
        ) return false
        if (i >= 2 && s[i - 2] in VOWELS &&
            !silentESuffix(rest) && rest != "ing" &&
            !(k == 0 && rest[0] == s[i - 1] &&
                chunk.startsWith("ng"))
        ) return false
        if (silentESuffix(rest)) {
            // x/j/z doi truoc e cam khong co chinh ta Anh that
            // (ajje/cajje/mazze/axxe, ke ca +s/d/ly/digit):
            // doi luon la escape huy dau.
            if (s[i] in "xjz") return false
            // v7.5 oracle casse/caffe: dang hep ca+ss/ff+e
            // cam cuoi token la escape huy dau user go that
            // (ca+s=cá, s nua huy thanh cas, +e=case; ca+f=
            // cà, f nua huy, +e=cafe), chot chu don case/
            // cafe, khong khoi phuc doi. Ngoai dang hep nay
            // chu doi literal van khoi phuc ke ca stem CV
            // cung dang masse/basse/carre va stem dai
            // giraffe/finesse/classes, hau to bien to
            // passes/passed/asses (ma tran v5.7 khoa).
            if (i == 2 && rest == "e" && s[0] == 'c' &&
                s[1] == 'a' && s[i] in "sf"
            ) return false
            val single = s.substring(0, i + 1) + "e"
            val stem = s.substring(0, i + 2) + "e"
            if (composeCached(single, false) !=
                literalChunk(stem, false)
            ) return false
        }
        return true
    }

    private fun literalChunk(s: String, commit: Boolean): String {
        val out = StringBuilder()
        var i = 0
        val n = s.length
        var seenVowel = false
        while (i < n) {
            val c = s[i]
            if (c in MARKER_KEYS) {
                var j = i
                while (j < n && s[j] == c) j++
                val run = j - i
                if (run >= 2 && seenVowel) {
                    if (run == 2 && commit && restoreDouble(s, i)) {
                        out.append(c).append(c)
                    } else {
                        repeat(run - 1) { out.append(c) }
                    }
                    i = j
                    continue
                }
                repeat(run) { out.append(c) }
                i = j
                continue
            }
            if (c in VOWELS) seenVowel = true
            out.append(c)
            i++
        }
        return out.toString()
    }

    private data class Site(val key: Char, val index: Int, val restore: Boolean)

    private fun markerSites(s: String): List<Site> {
        val sites = mutableListOf<Site>()
        var disp = 0
        var i = 0
        val n = s.length
        var seenVowel = false
        while (i < n) {
            val c = s[i]
            if (c in MARKER_KEYS) {
                var j = i
                while (j < n && s[j] == c) j++
                val run = j - i
                if (run >= 2 && seenVowel) {
                    sites.add(Site(c, disp, run == 2 && restoreDouble(s, i)))
                    disp += run - 1
                } else {
                    disp += run
                }
                i = j
            } else {
                if (c in VOWELS) seenVowel = true
                disp++
                i++
            }
        }
        return sites
    }

    private fun hasExplicitMarker(sub: String): Boolean {
        if ('w' in sub || sub.count { it == 'd' } >= 2) return true
        for (i in 0 until sub.length - 1) {
            if (sub[i] in "aeo" && sub[i + 1] == sub[i]) return true
            if (i + 2 < sub.length && sub[i] in "aeo" &&
                sub[i + 1] in TONE_KEYS && sub[i + 2] == sub[i]
            ) return true
        }
        return false
    }

    private data class Cand(val end: Int, val output: String, val tone: Char)

    private val candCache = HashMap<String, Map<Int, List<Cand>>>()

    private fun candidates(s: String): Map<Int, List<Cand>> {
        candCache[s]?.let { return it }
        val result = candidatesUncached(s)
        if (candCache.size > 8192) candCache.clear()
        candCache[s] = result
        return result
    }

    // Run ba phim marker tro len sau nguyen am: escape tuong minh
    // ra run-1 chu literal, thang moi parse Viet (asss=ass).
    private fun tripleMarkerRun(s: String): Triple<Int, Int, Char>? {
        var i = 0
        var seenVowel = false
        while (i < s.length) {
            val c = s[i]
            if (c in MARKER_KEYS) {
                var j = i
                while (j < s.length && s[j] == c) j++
                if (j - i >= 3 && seenVowel) return Triple(i, j, c)
                i = j
            } else {
                if (c in VOWELS) seenVowel = true
                i++
            }
        }
        return null
    }

    // v5.9 audit: segment yeu khong pha token dai nhieu nhom
    // nguyen am. Ho oo/ow/uw/w (rendered chi co modifier
    // o/ow/uw, dd khong ke neu co) chi mo segment khi bang
    // chung manh: dau+coda hoac coda ng/nh/ch. Truoc day
    // segment yeu an token Anh/IT thong dung: welcome/window/
    // winter/wonderful, download/shutdown, afternoon/reboot/
    // doodle, answer/write. Segment Viet manh giu: duowngsupport
    // (coda ng), hoocjlesson (dau+coda), coonglesson (coda ng);
    // danh doi segment ngang/dau luot khong coda ho nay trong
    // concat khong cach (tuowilesson) khong mo nua, toan token
    // khong doi. dd don le khong ke (android d...d) bi chan,
    // dd ke (ddoirlesson) van mo.
    private fun weakSegmentBlocked(p: Parse, raw: String): Boolean {
        val mods = p.rendered.filter { it in "ăâêôơư" }.toSet()
        if (mods.isNotEmpty() && mods.all { it in "ôơư" } &&
            (!p.dd || "dd" !in raw)
        ) {
            if (p.tone != '\u0000' && p.coda.isNotEmpty()) return false
            if (p.coda in setOf("ng", "nh", "ch")) return false
            return true
        }
        if (p.dd && mods.isEmpty()) {
            if ("dd" in raw) return false
            if (p.tone != '\u0000' && p.coda.isNotEmpty()) return false
            if (p.coda in setOf("ng", "nh", "ch")) return false
            return true
        }
        return false
    }

    // Modifier aa/ee/oo tao bang nguyen am + phim dau + cung
    // nguyen am (bara a+r+a, coson o+s+o, charac a+r+a): bang
    // chung yeu, phim dau thuong la phu am am tiet Anh ke tiep
    // (ba-ra, co-son, cha-rac). Segment dang nay trong token
    // dai khong mo (cosonba, characteristically, moronlesson
    // identity); toan token giu nguyen theo corpus basic
    // (bara=bẩ, casa=cấ, norson=nốn), segment modifier ke
    // nhau manh giu nguyen (duowngsupport, nguyeenxlesson).
    // Danh doi: concat segment echo co y phai go modifier ke
    // nhau (coonsba thay cosonba).
    private fun echoModifierSegment(raw: String): Boolean {
        for (i in raw.indices) {
            val c = raw[i]
            if (c !in "aeo") continue
            var j = i + 1
            while (j < raw.length && raw[j] in TONE_KEYS) j++
            if (j > i + 1 && j < raw.length && raw[j] == c) {
                return true
            }
        }
        return false
    }

    // Rule dd/ee don le: segment marker duy nhat dd/ee khong mo
    // trong token nhieu nhom nguyen am tru khi phuc (dau+coda,
    // dau+luot, coda ng/nh/ch, nucleus phuc). Kem marker khac
    // (dodori dd+oo) khong bi chan.
    private fun ddEeOnlySegmentBlocked(p: Parse): Boolean {
        val hasE = 'ê' in p.rendered
        val hasOther = p.rendered.any { it in "ăâôơư" }
        // types == {"dd"} hoac {"ê"}: marker duy nhat dd / e-mu
        if (hasOther || (p.dd && hasE) || (!p.dd && !hasE)) return false
        if (p.tone != '\u0000' && p.coda.isNotEmpty()) return false
        if (p.tone != '\u0000' && p.rendered in GLIDE_NUCLEI) {
            return false
        }
        if (p.coda in setOf("ng", "nh", "ch")) return false
        if (p.rendered.length >= 2 &&
            p.rendered.any { it in "ăâêôơư" }
        ) return false
        return true
    }

    // v5.3: prefix-count O(1) thay scan substring, cat candidate
    // chac chan bi chan boi rule segment truoc khi parse; thu tu
    // escape-truoc/chan-sau giu nguyen v5.2.
    private fun candidatesUncached(s: String): Map<Int, List<Cand>> {
        val n = s.length
        val cand = HashMap<Int, MutableList<Cand>>()
        val vow = IntArray(n + 1)
        val dcnt = IntArray(n + 1)
        val wcnt = IntArray(n + 1)
        val dbl2 = IntArray(n + 1)
        val dbl3 = IntArray(n + 1)
        val lockcnt = IntArray(n + 1)
        val lockStart = BooleanArray(n)
        for (i in 0 until n) {
            val c = s[i]
            vow[i + 1] = vow[i] + if (c in VOWELS) 1 else 0
            dcnt[i + 1] = dcnt[i] + if (c == 'd') 1 else 0
            wcnt[i + 1] = wcnt[i] + if (c == 'w') 1 else 0
            dbl2[i + 1] = dbl2[i] + if (c in "aeo" && i + 1 < n &&
                s[i + 1] == c
            ) 1 else 0
            dbl3[i + 1] = dbl3[i] + if (c in "aeo" && i + 2 < n &&
                s[i + 1] in TONE_KEYS && s[i + 2] == c
            ) 1 else 0
            lockStart[i] = i + 1 < n && s[i + 1] == c &&
                c in NONMARKER_DOUBLE_LETTERS
            lockcnt[i + 1] = lockcnt[i] + if (lockStart[i]) 1 else 0
        }
        for (i in 0 until n) {
            val iVowel = s[i] in VOWELS
            val inLock = i > 0 && lockStart[i - 1] // le=i+1: le-2<i<le
            val lockBefore = i >= 2 && lockcnt[i - 1] > 0
            for (j in i + 2..minOf(n, i + 12)) {
                // Escape chi tra khi hai phim cuoi bang nhau (aeowd/ww)
                if (s[j - 1] == s[j - 2] && s[j - 1] in "aeowd") {
                    val esc = escapeParse(s.substring(i, j))
                    if (esc != null) {
                        cand.getOrPut(i) { mutableListOf() }
                            .add(Cand(j, esc, '\u0000'))
                        continue
                    }
                }
                // Parse am tiet toi da 11 phim (onset 3 + cluster 4 +
                // coda 2 + dau 1 + echo 1; cluster 5 la luot)
                if (j - i > 11) continue
                if (i > 0 && iVowel) continue
                if (j < n - 1 && lockStart[j]) continue
                if (inLock) continue
                // Marker tuong minh trong s[i:j] (tuong duong
                // hasExplicitMarker, O(1) bang prefix count)
                if (!(wcnt[j] > wcnt[i] || dcnt[j] - dcnt[i] >= 2 ||
                        dbl2[j - 1] - dbl2[i] > 0 ||
                        (j - i >= 3 && dbl3[j - 2] - dbl3[i] > 0))
                ) continue
                if (vow[j] == vow[i] && wcnt[j] == wcnt[i] &&
                    !(j - i == 2 && s[i] == 'd' && s[i + 1] == 'd')
                ) continue
                val p = parseSyllable(s.substring(i, j)) ?: continue
                if (!p.explicit) continue
                // v6.8 F8: segment doi nguyen am + coda c
                // truoc k la digraph ck Anh (chaack/phaack/
                // gieeck identity nhu cook); segment onset d
                // + doi nguyen am khong coda truoc d cuoi
                // (ke ca d+dau/dau+d) khong mo (daad/deed/
                // dood identity).
                val segRaw = s.substring(i, j)
                val doubledVowel = listOf("aa", "ee", "oo")
                    .any { it in segRaw } ||
                    echoModifierSegment(segRaw)
                if (j < n && s[j] == 'k' && p.coda == "c" &&
                    doubledVowel
                ) continue
                if (j < n && p.onset == "d" && p.coda.isEmpty() &&
                    doubledVowel &&
                    (s.substring(j) == "d" ||
                        (s.length - j == 2 && s[j] == 'd' &&
                            s[j + 1] in TONE_KEYS) ||
                        (s.length - j == 2 &&
                            s[j] in TONE_KEYS &&
                            s[j + 1] == 'd'))
                ) continue
                // v6.2 segment truoc chunk bat dau nguyen am:
                // am tiet khep bang coda + bang chung manh
                // (dau, moc w, dd ke) thi chunk sau la tu moi
                // (nguyeenxoffice/duowngoffice); aa/ee/oo
                // ngang khong dau van chan (cooperate).
                if (j < n && s[j] in VOWELS &&
                    !(p.coda.isNotEmpty() &&
                        (p.tone != '\u0000' ||
                            'w' in s.substring(i, j) ||
                            "dd" in s.substring(i, j)))
                ) continue
                // v6.2 segment dd tach + nucleus implicit
                // trong token dai la duoi Anh -died (studied);
                // toan token died=điê giu corpus, dd ke van mo.
                // Segment ket bang phim dau truoc chunk
                // nguyen am chi mo khi chunk sau co doi
                // marker Anh (office): duowngsupport khong
                // bi duowngs cuop onset s cua support.
                if (j < n && s[j] in VOWELS &&
                    p.tone != '\u0000' && s[j - 1] == p.tone &&
                    (j until minOf(n - 1, j + 4)).none { k ->
                        s[k] == s[k + 1] && s[k] in MARKER_KEYS
                    }
                ) continue
                if (!(i == 0 && j == n) && p.dd &&
                    p.cluster in IMPLICIT &&
                    "dd" !in s.substring(i, j)
                ) continue
                if (!(i == 0 && j == n) &&
                    echoModifierSegment(s.substring(i, j))
                ) continue // segment echo yeu khong pha token dai
                if ((vow[i] > 0 || vow[n] > vow[j]) &&
                    (((p.dd || 'ê' in p.rendered) &&
                        ddEeOnlySegmentBlocked(p)) ||
                        weakSegmentBlocked(p, s.substring(i, j)))
                ) continue
                if (!p.complex && !(i == 0 && j == n)) continue
                if (p.onset == "f") continue
                if (i > 0 && p.onset.isEmpty()) continue
                if (lockBefore && p.tone == '\u0000' &&
                    p.coda !in setOf("ng", "nh", "ch")
                ) continue // v6.2 coda manh mo sau doi khoa
                cand.getOrPut(i) { mutableListOf() }
                    .add(Cand(j, p.output, p.tone))
            }
        }
        return cand
    }

    private sealed class Seg {
        data class Lit(val a: Int, val b: Int) : Seg()
        data class Viet(val a: Int, val b: Int, val output: String) : Seg()
    }

    // Keo dai nguyen am sau am tiet co dau thanh (v6.3 vong
    // 2, user dajaaaaa khong ra daaaaaa nang): run cung mot
    // nguyen am cuoi token >= 2 ma tien to parse dung mot am
    // tiet co dau (moi modifier/coda/luot/vi tri dau) thi
    // giu am tiet co dau + run tran, khong mat dau tu phim
    // lap thu hai (dasaaa/dusuuu/dysyyy/ddisiii/hoajaaa/
    // tansaaa/nguyeenxeee/daasaaa/taisiii). Danh doi trung
    // gian: phim lap dau giu oracle cu (daja=da mu nang,
    // casa=ca mu sac, dusu, ddasi luot, dysy/ddisi/hoaja/
    // tansa literal) de corpus basic 0 fail; tu lap thu hai
    // reinterpret keo dai, escape cu casaa=casa thanh
    // casaa=caaa sac. Ngang (ke ca mu/moc) khong vao rule:
    // daaa=daa/seee=see giu escape. Echo mo daja+aa trung
    // raw da nang+aaa doc keo dai tran; keo dai am tiet mu
    // go dau sau modifier (daajaa). Run aa/ee/oo khac
    // nguyen am cuoi tao nucleus kep sau dau (isee=ie sac,
    // usoo=uo sac, uysee=uye sac) la corpus, khong keo dai
    // o split do; run dai hon doc am tiet kep + keo dai.
    // Vong 3: co coda run phai >= 3 (ascii/estee cuu lai,
    // tansaaa giu); am tiet mo luot/kep dau som/giua
    // (djoa/doja+aa) khong bi cuop nguyen am cuoi nucleus
    // thanh keo dai am tiet don (dojaaa=doaaaa nang, nhu
    // khoreee/thusyyy/gisuuu), modifier don aa/ee/oo
    // khong nhuong (daaaaaa/casaa giu).
    // Mirror _elongation_parse ben Python.
    private fun elongationParse(s: String): String? {
        if (s.length < 4 || s.last() !in VOWELS) return null
        val v = s.last()
        var run = 0
        for (i in s.length - 1 downTo 0) {
            if (s[i] != v) break
            run++
        }
        if (run < 2) return null
        for (r in run downTo 2) {
            val prefix = s.dropLast(r)
            if (prefix.length < 2) break
            val p = parseSyllable(prefix) ?: continue
            if (p.tone == '\u0000' || p.kind != "viet") continue
            // Vong 3: co coda + run 2 khong reinterpret.
            if (r < 3 && p.coda.isNotEmpty()) continue
            // Chi nucleus kep implicit ie/ye/uo/ue/ua/uye;
            // alias luot tu do (aua, oio, uwe) compose
            // thuong tra escape literal thi keo dai thang.
            if (v in "aeo" && ((p.rendered to v) in setOf(
                    "i" to 'e', "y" to 'e', "u" to 'o',
                    "u" to 'e', "u" to 'a', "uy" to 'e',
                ) || (p.rendered == "i" && p.onset == "g" &&
                    v in "ao"))
            ) {
                val q = parseSyllable(prefix + v.toString()
                    .repeat(2))
                if (q != null && q.tone != '\u0000' &&
                    q.kind == "viet"
                ) continue
            }
            // Luot/kep mo: prefix+v nucleus tran them dung
            // v (o->oa, u->uy, i->ie) thi nhuong split r-1;
            // echo/modifier cung nucleus tran khong nhuong.
            // Onset gi: gis+u=giu sac.
            if (r > 2 && p.coda.isEmpty()) {
                val q = parseSyllable(prefix + v)
                if (q != null && q.tone != '\u0000' &&
                    q.kind == "viet" && q.coda.isEmpty()
                ) {
                    fun plain(t: String) = t.map { c ->
                        when (c) {
                            'ă', 'â' -> 'a'
                            'ê' -> 'e'
                            'ô', 'ơ' -> 'o'
                            'ư' -> 'u'
                            else -> c
                        }
                    }.joinToString("")
                    val pp = plain(p.rendered)
                    val qq = plain(q.rendered)
                    if (qq == pp + v || (p.onset == "g" &&
                            q.onset == "gi" && qq == v.toString() &&
                            v in "aouy")
                    ) continue
                }
            }
            return p.output + v.toString().repeat(r)
        }
        return null
    }

    // v7.1 vong 2 (B2): huy modifier roi go coda khong hoi
    // chu da huy. Dang huy ke nhau (caaa=caa, caww=caw,
    // coww=cow, cuww=cuw, dadd=dad, hoaww=hoaw) la khoa
    // literal cua segment: coda/phu am ngan sau do noi thang
    // vao dang da huy (caaac=caac, cawwn=cawn, daddn=dadn,
    // hoawwc=hoawc, caaacs=caacs), moi onset/aa/ee/oo/aw/
    // ow/uw/dd, ke ca onset khong hop le voi mu (ceee=cee
    // thi ceeec=ceec). Truoc day DP segment chi mo khi duoi
    // dai co nguyen am (caaacbase dung) nen coda ngan roi
    // ve identity, chu huy hoi lai o phim coda. Duoi nguyen
    // am/y/w khong vao rule: daddy=dady, powwow, keo dai va
    // echo aa/ee/oo sau coda (caaca=cac mu) giu oracle cu.
    // Repeat w/d sau coda cua am tiet da co modifier do
    // (cawn+w, hoawc+w, dadn+d) cung la phim huy chuc nang
    // nhu dang hap thu muon (canww=canw, dandd=dand):
    // tra nguyen van tien to, khong hoi modifier.
    private fun modifierCancelCodaParse(s: String): String? {
        if (s.length >= 4 && s.last() in "wd") {
            val prefix = s.dropLast(1)
            val p = parseSyllable(prefix)
            if (p != null && p.coda.isNotEmpty() &&
                ((s.last() == 'w' &&
                    p.rendered.any { it in "ăơư" }) ||
                    (s.last() == 'd' && p.dd))
            ) return prefix
        }
        for (i in 3 until s.length) {
            val suffix = s.substring(i)
            if (suffix.length > 3 ||
                suffix.any { it in VOWELS || it == 'w' }
            ) continue
            val prefix = s.substring(0, i)
            if (prefix.none { it in VOWELS }) continue
            val esc = escapeParse(prefix) ?: continue
            // Chi dang huy modifier that: aa/ee/oo lap ba,
            // aw/ow/uw (nguyen am + ww), dd sau nguyen am.
            val family = when {
                prefix.length >= 3 &&
                    prefix.last() in "aeo" &&
                    prefix[prefix.length - 2] == prefix.last() &&
                    prefix[prefix.length - 3] == prefix.last() ->
                    true
                prefix.endsWith("ww") &&
                    prefix.length >= 3 &&
                    prefix[prefix.length - 3] in VOWELS -> true
                prefix.endsWith("dd") &&
                    prefix.dropLast(2).any { it == 'd' } &&
                    prefix.dropLast(2).any { it in VOWELS } ->
                    true
                else -> false
            }
            if (!family) continue
            if (composeCached(prefix, false) != esc) continue
            return esc + suffix
        }
        return null
    }

    private fun composeLower(s: String, commit: Boolean): String {
        if (s.isEmpty()) return s
        if (s.any { it !in 'a'..'z' }) return literalChunk(s, commit)
        elongationParse(s)?.let { return it }
        modifierCancelCodaParse(s)?.let { return it }
        // dd + phim dau cho nguyen am (ddxa=da~): onset dd da
        // render đ o phim truoc, phim dau chua co nguyen am de
        // gan thi giu đ + phim dau literal (đx), khong
        // un-render thanh ddx roi render lai khi nguyen am toi.
        // Chi dau token: segment dd sau dau literal
        // (lessonddxa) van identity nhu cu.
        if (s.length > 2 && s.startsWith("dd") &&
            s.substring(2).all { it in TONE_KEYS }
        ) return "đ" + s.substring(2)
        // v6.2: z cuoi token go dau ca khi DP segment se an
        // tien to truoc (dduowisz=đươi, dduowusz=đươu).
        if (s.length >= 2 && s.last() == 'z') {
            val p = parseSyllable(s.dropLast(1))
            if (p != null && p.tone != '\u0000') {
                return (if (p.dd) "đ" else p.onset) +
                    p.rendered + p.coda
            }
        }
        val esc = tripleMarkerRun(s)
        if (esc != null) {
            val (i, j, c) = esc
            if (!hasExplicitMarker(s)) return literalChunk(s, commit)
            return composeLower(s.substring(0, i), commit) +
                c.toString().repeat(j - i - 1) +
                composeLower(s.substring(j), commit)
        }
        val cand = candidates(s)
        val n = s.length
        val vow = IntArray(n + 1)
        for (i in 0 until n) {
            vow[i + 1] = vow[i] + if (s[i] in VOWELS) 1 else 0
        }
        val maxCandStart = cand.keys.maxOrNull() ?: -1
        val positions = sortedSetOf(0, n)
        for ((i, lst) in cand) {
            positions.add(i)
            for (c in lst) positions.add(c.end)
        }
        // dp[pos] = Triple(score, prevPos, seg)
        val dp = HashMap<Int, Triple<List<Int>, Int, Seg?>>()
        dp[0] = Triple(listOf(0, 0, 0), -1, null)
        for (pos in positions) {
            val cur = dp[pos] ?: continue
            val (cov, negCand, negSeg) = cur.first
            val prevSeg = cur.third
            for (nxt in positions) {
                if (nxt <= pos) continue
                val key = listOf(cov, negCand, negSeg - 1)
                val old = dp[nxt]
                if (old == null || compareScores(key, old.first) > 0) {
                    dp[nxt] = Triple(key, pos, Seg.Lit(pos, nxt))
                }
            }
            for (c in cand[pos].orEmpty()) {
                if (prevSeg is Seg.Lit &&
                    vow[prevSeg.b] == vow[prevSeg.a]
                ) continue
                if (c.end < n && vow[n] == vow[c.end] &&
                    maxCandStart < c.end
                ) continue
                val key = listOf(cov + (c.end - pos), negCand - 1, negSeg - 1)
                val old = dp[c.end]
                if (old == null || compareScores(key, old.first) > 0) {
                    dp[c.end] = Triple(key, pos, Seg.Viet(pos, c.end, c.output))
                }
            }
        }
        val cov = dp.getValue(n).first[0]
        if (cov == 0) {
            val p = parseSyllable(s)
            if (p != null && p.kind == "cancel") {
                if (p.coda.isNotEmpty()) {
                    return p.output
                }
                return literalChunk(s, commit)
            }
            wholeToken(s)?.let { return it }
            return literalChunk(s, commit)
        }
        val segs = mutableListOf<Seg>()
        var pos = n
        while (pos > 0) {
            val entry = dp.getValue(pos)
            segs.add(entry.third!!)
            pos = entry.second
        }
        segs.reverse()
        val out = StringBuilder()
        var litStart = -1
        var litEnd = -1
        fun flushLit() {
            if (litStart >= 0) {
                // Gop lit ke nhau: DP cat lit tuy y, cat giua
                // doi marker (of|fice) mat khoi phuc doi.
                out.append(
                    literalChunk(s.substring(litStart, litEnd),
                        commit),
                )
                litStart = -1
                litEnd = -1
            }
        }
        for (seg in segs) {
            when (seg) {
                is Seg.Lit -> {
                    if (litStart < 0) litStart = seg.a
                    litEnd = seg.b
                }
                is Seg.Viet -> {
                    flushLit()
                    out.append(seg.output)
                }
            }
        }
        flushLit()
        return out.toString()
    }

    private fun wholeToken(s: String): String? {
        // z cuoi token go dau thanh: casz=ca, testz=tet, luxz=lu,
        // tieengsz=tieng. z giua token la chu literal (horizon,
        // freeze, caszebra identity) vi raw mang z, compose doc
        // ca token; muon z literal cuoi token thi zz (hertzz=hertz).
        if (s.length >= 2 && s.last() == 'z') {
            val p = parseSyllable(s.dropLast(1))
            if (p != null && p.tone != '\u0000') {
                return (if (p.dd) "đ" else p.onset) + p.rendered + p.coda
            }
        }
        parseSyllable(s)?.let { return it.output }
        if (s.length >= 2 && s.last() == s[s.length - 2] &&
            s.last() in "aeowd"
        ) escapeParse(s)?.let { return it }
        for (k in s.length - 1 downTo 2) {
            val suffix = s.substring(k)
            if (suffix.toSet().size == 1 && suffix[0] == s[k - 1]) {
                val p = parseSyllable(s.substring(0, k))
                if (p != null && (p.tone != '\u0000' || p.explicit)) {
                    return p.output + suffix
                }
            }
        }
        return null
    }

    private fun applyCase(raw: String, resultLower: String): String {
        if (resultLower == raw.lowercase()) return raw
        if (raw.isNotEmpty() && raw.all { !it.isLetter() || it.isUpperCase() } &&
            raw.any { it.isLetter() }
        ) return resultLower.uppercase()
        if (raw.firstOrNull()?.isUpperCase() == true) {
            return resultLower.replaceFirstChar { it.uppercaseChar() }
        }
        return resultLower
    }

    // Mirror _compose_cached ben Python: buffer go lai/prefix cu
    // khong tinh lai DP. Xoa khi qua lon nhu parse/cand cache.
    private val composeCache = HashMap<Pair<String, Boolean>, String>()

    private fun composeCached(s: String, commit: Boolean): String {
        val key = s to commit
        composeCache[key]?.let { return it }
        val result = composeLower(s, commit)
        if (composeCache.size > 8192) composeCache.clear()
        composeCache[key] = result
        return result
    }

    // ---- display on dinh chong flicker (chi compose) ----
    private val tonedChars: Set<Char> =
        TONE_TABLE.values.flatMap { it.drop(1).toList() }.toSet()
    private val modifierChars = setOf('ă', 'â', 'ê', 'ô', 'ơ', 'ư', 'đ')
    private val completableSuffixes: List<String> =
        listOf(
            "w", "h", "s", "f", "r", "x", "j", "g", "ng", "nh",
            "ch", "gw",
        ) + TONE_KEYS.map { "w$it" } + TONE_KEYS.map { "h$it" } +
            TONE_KEYS.map { "gw$it" }
    private val onsetTails = setOf(
        "ch", "gh", "kh", "ng", "ngh", "nh", "ph", "qu", "th",
        "tr", "gi",
    )
    private val stableCache = HashMap<String, String>()

    private fun tonedCount(s: String): Int = s.count { it in tonedChars }

    private fun accented(s: String): Boolean =
        s.any { it in tonedChars || it in modifierChars }

    private fun completablePartial(
        s: String,
        plen: Int,
        cp: String,
        tail: String,
    ): Boolean {
        for (sfx in completableSuffixes) {
            if (s.length + sfx.length > 14) continue
            val p = parseSyllable(s + sfx)
            if (p != null && p.kind != "cancel" &&
                accented(p.output)
            ) return true
        }
        if (plen >= 5 && s.length <= 16 && tail.length <= 2 &&
            tail.all { it.isLetter() } &&
            tail.none { it in VOWELS || it in MARKER_KEYS }
        ) {
            val pp = parseSyllable(s.substring(0, plen))
            val onsetTail = tail in onsetTails ||
                (tail.length == 1 &&
                    (tail[0] in "bdfgklqrvx" || plen >= 6))
            if (onsetTail && pp != null && pp.explicit &&
                composeCached(s + "e", false).startsWith(cp)
            ) return true
        }
        return false
    }

    private fun stableDisplayLower(s: String): String {
        stableCache[s]?.let { return it }
        val base = composeCached(s, false)
        var result = base
        // Doi phim marker cuoi la huy dau co chu y (canss=cans,
        // caanss=câns, caass=caas): khong cuu flicker hoi dau
        // cua tien to thanh cáns/cấns/cấs.
        val doubleMarkerEnd = s.length >= 2 &&
            s.last() == s[s.length - 2] && s.last() in MARKER_KEYS
        // v6.8 F8: d + doi nguyen am + d cuoi identity,
        // khong cuu flicker da/de/do + d.
        var core = s
        if (core.length >= 2 && core.last() in TONE_KEYS &&
            core[core.length - 2] == 'd'
        ) {
            core = core.dropLast(2)
        } else if (core.length >= 2 && core.last() == 'd' &&
            core[core.length - 2] in TONE_KEYS
        ) {
            core = core.dropLast(2)
        } else if (core.endsWith("d")) {
            core = core.dropLast(1)
        }
        val doubledFinalD = core.length >= 3 &&
            core[0] == 'd' &&
            core.takeLast(2) in setOf("aa", "ee", "oo") &&
            core.substring(1, core.length - 2)
                .all { it in VOWELS }
        if (!doubleMarkerEnd && !doubledFinalD &&
            s.length <= 48 && s.all { it in 'a'..'z' } &&
            !(base != s && (tonedCount(base) > 0 ||
                s.none { it in TONE_KEYS }))
        ) {
            for (plen in s.length - 1 downTo 1) {
                if (s.length - plen > 3) continue
                val cp = stableDisplayLower(s.substring(0, plen))
                if (!accented(cp)) continue
                val tail = s.substring(plen)
                if (completablePartial(s, plen, cp, tail)) {
                    val cand = cp + tail
                    if (base == s ||
                        tonedCount(cand) > tonedCount(base)
                    ) {
                        result = cand
                        break
                    }
                }
            }
        }
        if (stableCache.size > 8192) stableCache.clear()
        stableCache[s] = result
        return result
    }

    fun compose(raw: String): String {
        if (raw.isEmpty()) return raw
        return try {
            applyCase(raw, stableDisplayLower(raw.lowercase()))
        } catch (e: RuntimeException) {
            raw
        }
    }

    // commit -> display bang xoa chu thu hai cua cap marker
    // doi (office -> ofice), khong doi chu nao khac.
    private fun restoreOnlyDiff(
        commit: String,
        display: String,
    ): Boolean {
        val seen = HashSet<Pair<Int, Int>>()
        val frontier = mutableListOf(0 to 0)
        seen.add(0 to 0)
        while (frontier.isNotEmpty()) {
            val (i, j) = frontier.removeAt(frontier.size - 1)
            if (i == commit.length && j == display.length) {
                return true
            }
            val nxt = mutableListOf<Pair<Int, Int>>()
            if (i < commit.length && j < display.length &&
                commit[i] == display[j]
            ) nxt.add(i + 1 to j + 1)
            if (i > 0 && i < commit.length &&
                commit[i] == commit[i - 1] &&
                commit[i] in MARKER_KEYS
            ) nxt.add(i + 1 to j)
            for (state in nxt) {
                if (seen.add(state)) frontier.add(state)
            }
        }
        return false
    }

    fun composeForCommit(raw: String): String {
        if (raw.isEmpty()) return raw
        return try {
            val lower = raw.lowercase()
            var commit = composeCached(lower, true)
            val display = stableDisplayLower(lower)
            if (commit != display) {
                // v7.5: chot dung chu tren man hinh, khac
                // biet duy nhat duoc phep la khoi phuc doi
                // marker literal user go that (office hien
                // ofice chot office, coffee/messenger/
                // different tuong tu; ll/mm/pp khong phai
                // marker nen display da nguyen doi). Doi la
                // escape huy dau thi restoreDouble da tra
                // false nen commit = display (casse chot
                // case, caffe chot cafe, dessign chot
                // design, musse chot muse), khong tu them
                // dau/chu nao khac.
                val restores = markerSites(lower)
                    .count { it.restore }
                if (commit.length - display.length != restores ||
                    !restoreOnlyDiff(commit, display)
                ) {
                    commit = display
                }
            }
            applyCase(raw, commit)
        } catch (e: RuntimeException) {
            raw
        }
    }

    /**
     * Diem cat buffer tran 48 (v6.2): chi cat khi dang chot
     * va dang hien thi tien to + duoi ghep lai dung bang
     * toan chuoi — cat giua echo/segment lam mat chu
     * (nguyeenxhello lap cat cu nuot e) bi loai. Tien to
     * phai da compose khac raw de token Anh dai giu duong
     * duoi literal. Mirror overflow_split ben Python.
     */
    fun overflowSplit(raw: String): Int {
        val s = raw.lowercase()
        if (s.length <= 48) return -1
        val wholeCommit = composeCached(s, true)
        val wholeDisplay = stableDisplayLower(s)
        // Hai luot nhu mirror Python: uu tien duoi da compose
        // khac raw (segment moi on dinh khi go tiep).
        for (requireTailSegment in listOf(true, false)) {
            for (cut in s.length - 2 downTo 16) {
                val prefix = s.substring(0, cut)
                val tail = s.substring(cut)
                if (tail[0] in VOWELS) continue
                val prefixCommit = composeCached(prefix, true)
                if (prefixCommit == prefix) continue
                val tailCommit = composeCached(tail, true)
                if (requireTailSegment && tailCommit == tail) {
                    continue
                }
                if (prefixCommit + tailCommit != wholeCommit) {
                    continue
                }
                if (stableDisplayLower(prefix) +
                    stableDisplayLower(tail) != wholeDisplay
                ) continue
                return cut
            }
        }
        return -1
    }

    fun collapseLiteralTail(raw: String, forCommit: Boolean = false): String {
        if (raw.isEmpty()) return raw
        val s = raw.lowercase()
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            var hitEnd = -1
            var hitOut: String? = null
            for (j in minOf(s.length, i + 12) downTo i + 2) {
                if (s[j - 1] != s[j - 2] || s[j - 1] !in "aeowd") continue
                val esc = escapeParse(s.substring(i, j))
                if (esc != null) {
                    hitEnd = j
                    hitOut = esc
                    break
                }
            }
            if (hitOut != null) {
                out.append(hitOut)
                i = hitEnd
            } else {
                out.append(s[i])
                i++
            }
        }
        return applyCase(raw, literalChunk(out.toString(), forCommit))
    }

    /**
     * Trang thai token dang go o tang Service, truyen vao
     * dang ham thuan de MOI bien commit (space/Enter/dau
     * cau/so/ky tu/goi y/panel/an ban phim/tim/dich/tran
     * tran) dung chung mot dang chot duy nhat
     * [tokenCommitForm], va dang hien thi trung gian dung
     * [tokenDisplayForm]. Truoc v7.6 logic nay nam rieng
     * trong Service (commitWord/literalDisplay) nen
     * harness chi test duoc engine tran + mirror tu che,
     * mo phong PASS ma may that van lech o bien commit.
     * Nay harness bien dich va chay dung ham production
     * nay cho tung phim + tung bien + tung trang thai.
     */
    data class TokenState(
        val literalTail: Boolean = false,
        val literalTailFromBackspace: Boolean = false,
        val literalBoundary: Int = -1,
        val literalPrefixCommit: String = "",
        val sessionEntries: List<ToneCancelSiteState> =
            emptyList(),
    )

    private fun isDisplayVowelChar(c: Char): Boolean =
        c in "aeiouy" ||
            c in "ăâêôơưáàảãạắằẳẵặấầẩẫậéèẻẽẹếềểễệ" +
            "íìỉĩịóòỏõọốồổỗộớờởỡợúùủũụứừửữựýỳỷỹỵ"

    private fun escapeBoundaryIndex(
        raw: String,
        entries: List<ToneCancelSiteState>,
    ): Int? {
        if (entries.size != 1) return null
        val buf = raw.lowercase()
        for (entry in entries) {
            val index = entry.index
            if (index < 1 || index >= buf.length ||
                buf[index] != entry.key
            ) {
                continue
            }
            val before = buf[index - 1]
            val escape = entry.key in "aeowd" ||
                before !in "aeiouy" || before in "ăâêôơư" ||
                (index >= 2 && isDisplayVowelChar(buf[index - 2]))
            if (!escape) continue
            if (entries.any { it.index >= index + 1 }) {
                return null
            }
            return index + 1
        }
        return null
    }

    /**
     * Dang cua buffer literal sau xoa: segment thoat/
     * canonical trong buffer compose theo segment; duoi
     * go lai sau bien segment thoat compose doc lap khi
     * da co cap site; con lai literal nguyen van. Chot
     * ([forCommit]) giu dang chot cua tien to literal
     * (chu doi da chung minh) + duoi chot doc lap.
     */
    fun literalTokenForm(
        raw: String,
        state: TokenState,
        forCommit: Boolean,
    ): String {
        if (state.literalBoundary >= 0) {
            val boundary = minOf(
                state.literalBoundary, raw.length,
            )
            val prefix = raw.substring(0, boundary)
            val suffix = raw.substring(boundary)
            if (!forCommit) {
                return composeAfterEscapeBoundary(
                    raw, boundary, false,
                ) ?: raw
            }
            val prefixCommit =
                state.literalPrefixCommit.ifEmpty { prefix }
            if (suffix.isEmpty()) return prefixCommit
            return composeAfterEscapeBoundary(
                prefixCommit + suffix,
                prefixCommit.length, true,
            ) ?: (prefixCommit + suffix)
        }
        if (hasEscapeCanonicalSegment(raw)) {
            return if (forCommit) {
                composeForCommit(raw)
            } else {
                compose(raw)
            }
        }
        val boundary =
            escapeBoundaryIndex(raw, state.sessionEntries)
        if (boundary != null) {
            composeAfterEscapeBoundary(
                raw, boundary, forCommit,
            )?.let { return it }
        }
        return raw
    }

    /**
     * Dang hien thi trung gian tung phim cua token:
     * duoi tran tran collapse cap huy trong manh, duoi
     * sau xoa giu tien to literal, con lai compose.
     * w/o don khong tu thanh u moc/o mu (chi uw/ow/aw
     * va oo/ee/aa moi bien doi), escape ss/ff hien chu
     * don, chu doi Anh that hien don cho toi khi chot.
     */
    fun tokenDisplayForm(
        raw: String,
        state: TokenState = TokenState(),
    ): String = when {
        raw.isEmpty() -> raw
        state.literalTail &&
            !state.literalTailFromBackspace ->
            collapseLiteralTail(raw)
        state.literalTail ->
            literalTokenForm(raw, state, false)
        else -> compose(raw)
    }

    /**
     * Dang chot cua token o MOI bien commit: phien huy
     * dau con song thi khong mo khoa literal sau xoa,
     * chot giu chu don da thoat (casse->case, caffe->
     * cafe, musse->muse, dessign->design) khong lat dau
     * Viet; khong phien ma buffer da ve am tiet Viet thi
     * mo khoa chot co dau; duoi tran tran collapse cap
     * huy trong manh duoi; con lai composeForCommit
     * khoi phuc chu doi Anh that (office/coffee/
     * messenger/different) va giu nguyen w/o don
     * (whatsapp/phuo), chi uw/ow/aw/oo moi bien doi.
     */
    fun tokenCommitForm(
        raw: String,
        state: TokenState = TokenState(),
    ): String {
        if (raw.isEmpty()) return raw
        if (state.literalTail &&
            state.literalTailFromBackspace &&
            state.sessionEntries.isEmpty() &&
            !isLiteralToken(raw)
        ) {
            return composeForCommit(raw)
        }
        if (state.literalTail &&
            !state.literalTailFromBackspace
        ) {
            return collapseLiteralTail(raw, forCommit = true)
        }
        if (state.literalTail) {
            return literalTokenForm(raw, state, true)
        }
        return composeForCommit(raw)
    }

    fun backspace(raw: String): String = raw.dropLast(1)

    fun removeTone(raw: String): String? {
        val p = parseSyllable(raw.lowercase()) ?: return null
        if (p.tone == '\u0000' || p.tonePositions.isEmpty()) return null
        val drop = p.tonePositions.toSet()
        return raw.filterIndexed { i, _ -> i !in drop }
    }

    fun findToneKeyIndex(raw: String): Int {
        val p = parseSyllable(raw.lowercase()) ?: return -1
        return p.tonePositions.lastOrNull() ?: -1
    }

    fun isCleanSyllable(raw: String): Boolean {
        if (raw.isEmpty()) return false
        val p = parseSyllable(raw.lowercase()) ?: return false
        return p.kind == "viet"
    }

    fun isLiteralToken(raw: String): Boolean {
        if (raw.isEmpty()) return false
        if (parseSyllable(raw.lowercase()) != null) return false
        val cand = candidates(raw.lowercase())
        for ((i, lst) in cand) {
            for (c in lst) {
                if (c.end - i >= 3) return false
            }
        }
        return true
    }

    fun shouldResumeTelexAfterBackspace(raw: String, key: Char): Boolean {
        if (raw.isEmpty()) return true
        if (!isLiteralToken(raw)) return true
        val candidate = if (key == 'z' || key == 'Z') {
            removeTone(raw) ?: (raw + key)
        } else {
            raw + key
        }
        return compose(candidate) != candidate
    }

    fun toneCancelSessions(raw: String): List<ToneCancelSiteState> =
        markerSites(raw.lowercase()).map {
            ToneCancelSiteState(it.key, it.index, it.restore, it.restore)
        }

    fun toneCancelSegmentSessions(raw: String): List<ToneCancelSiteState> =
        toneCancelSessions(raw)

    fun isToneCancelProvenDouble(raw: String): Boolean {
        val sites = markerSites(raw.lowercase())
        return sites.isNotEmpty() && sites.last().restore
    }

    fun isToneCancelLiteralTail(raw: String): Boolean {
        val sites = markerSites(raw.lowercase())
        return sites.isNotEmpty() && !sites.last().restore
    }

    fun isToneCancelPendingSingle(raw: String): Boolean {
        val sites = markerSites(raw.lowercase())
        return sites.isNotEmpty() && !sites.last().restore
    }

    fun toneCancelDisplayIndex(raw: String, key: Char): Int {
        val k = key.lowercaseChar()
        if (k !in MARKER_KEYS && k !in "aeowd") return -1
        val cand = (raw + key).lowercase()
        if (k in MARKER_KEYS) {
            if (!cand.endsWith("$k$k")) return -1
            for (site in markerSites(cand)) {
                if (site.key == k) return site.index
            }
            return -1
        }
        val esc = escapeParse(cand)
        if (esc != null && cand.endsWith("$k$k")) {
            return compose(cand).length - 1
        }
        return -1
    }

    fun hasEscapeCanonicalSegment(raw: String): Boolean {
        val s = raw.lowercase()
        if (markerSites(s).isNotEmpty()) return true
        val cand = candidates(s)
        return cand.any { (i, lst) -> lst.any { it.end - i >= 3 } }
    }

    fun composeAfterEscapeBoundary(
        raw: String,
        boundary: Int,
        forCommit: Boolean,
    ): String? {
        if (boundary <= 0 || boundary >= raw.length) return null
        return if (forCommit) composeForCommit(raw) else compose(raw)
    }

    fun prefixCommitForDisplayPrefix(
        commitFull: String,
        target: String,
        displayFull: String,
    ): String {
        for (length in commitFull.length downTo 0) {
            val prefix = commitFull.substring(0, length)
            if (prefix != target && compose(prefix) == target) {
                return prefix
            }
        }
        if (displayFull.isNotEmpty() && commitFull.isNotEmpty() &&
            commitFull.last() == displayFull.last()
        ) return commitFull.dropLast(1)
        return target
    }

    fun shouldCarryZAsSegmentOnset(raw: String): Boolean = false

    fun isEscapeRepeatLiteral(word: String, key: Char): Boolean =
        key.lowercaseChar() == 'w' && word.isNotEmpty() &&
            word.last().lowercaseChar() == 'w' &&
            compose(word + key) == word

    fun readoptBuffer(word: String, key: Char): String? {
        if (word.isEmpty() || word.length > 10) return null
        val keyLower = key.lowercaseChar()
        if (keyLower !in "sfrxjzwaeod") return null
        if (word.any { !it.isLetter() }) return null
        val lower = word.lowercase()
        for (i in 1 until lower.length) {
            if (lower[i] == lower[i - 1] && lower[i] in TONE_KEYS) {
                return null
            }
        }
        val rawLower = StringBuilder()
        var existingTone = '\u0000'
        for (c in lower) {
            when {
                c == 'đ' -> rawLower.append("dd")
                c in 'a'..'z' -> rawLower.append(c)
                else -> {
                    var mapped: String? = null
                    for ((base, tones) in TONE_TABLE) {
                        val tone = tones.indexOf(c)
                        if (tone >= 0) {
                            mapped = when (base) {
                                'ă' -> "aw"; 'â' -> "aa"; 'ê' -> "ee"
                                'ô' -> "oo"; 'ơ' -> "ow"; 'ư' -> "uw"
                                else -> base.toString()
                            }
                            if (tone > 0) {
                                existingTone = "sfrxj"[tone - 1]
                                mapped += existingTone
                            }
                            break
                        }
                    }
                    rawLower.append(mapped ?: return null)
                }
            }
        }
        val rawStr = rawLower.toString()
        val allUpper = word.all { it.isUpperCase() }
        val cased = when {
            allUpper -> rawStr.uppercase()
            word.first().isUpperCase() &&
                word.drop(1).all { it.isLowerCase() } ->
                rawStr.replaceFirstChar { it.uppercaseChar() }
            word.all { it.isLowerCase() } -> rawStr
            else -> return null
        }
        val plainAscii = word.all { it.code < 128 }
        if (!plainAscii && compose(cased) != word) return null
        val keyCased = if (allUpper) key.uppercaseChar() else key
        val rawAfter = when {
            keyLower == 'z' -> removeTone(cased) ?: return null
            existingTone != '\u0000' && keyLower in TONE_KEYS -> {
                // v6.2: chu da co dau, phim dau moi THAY dau
                // cu (ám+f=àm, tiếng+f=tièng, nguyễn+f=
                // nguyền, việt+s=viết, cung dau thi huy).
                val baseRaw = removeTone(cased) ?: return null
                if (keyLower == existingTone) {
                    baseRaw
                } else {
                    baseRaw + keyCased
                }
            }
            else -> cased + keyCased
        }
        val result = compose(rawAfter)
        if (result == word || result == word + key ||
            (keyLower != 'z' && result == rawAfter &&
                !(existingTone != '\u0000' &&
                    keyLower == existingTone)) ||
            result.length < word.length
        ) return null
        return rawAfter
    }
}
