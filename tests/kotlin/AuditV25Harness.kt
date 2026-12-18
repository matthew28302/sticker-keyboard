// Harness Kotlin thuần vòng sửa audit v2.5: biên dịch + chạy file
// thật TelexEngine/SuggestionEngine/LearnedWordsState/
// ClipboardHistory+ClipboardSyncState/StickerSendPlanner bằng
// kotlinc embeddable 1.9.22 + JDK 17 (xem STATUS.md mục v2.5 vòng
// sửa 2 để lấy lệnh biên dịch đầy đủ). Không thuộc APK.
import com.meowlish.stickerkeyboard.*
import com.meowlish.stickerkeyboard.clipboard.*
import com.meowlish.stickerkeyboard.stickers.*
import com.meowlish.stickerkeyboard.telex.TelexEngine

var pass = 0; var fail = 0
fun check(name: String, cond: Boolean) {
    if (cond) pass++ else { fail++; println("FAIL: $name") }
}
fun eq(name: String, got: Any?, want: Any?) =
    check("$name got=$got want=$want", got == want)

fun main() {
    // Vong sua 4: tu dien nap khong chan phim dau (contains tra
    // false khi chua san), ham nong dong bo o harness de test
    // xac dinh. Truoc warmUp, compose van chay (khong cho/khong
    // crash) du tu dien chua san.
    val preWarm = TelexEngine.compose("tieengs")
    check("compose truoc warmUp khong chan/crash", preWarm == "tiếng")
    TelexEngine.warmUp()
    // Mo phong Service go that tung phim: tran buffer 48 + duoi
    // literal + z/Z go dau qua removeTone (mirror
    // appendTelexKey/composedText). Vong sua 7: corpus Anh
    // kiem go that tung phim thay vi compose nguyen token
    // (lop z horizon/maximize chi lo khi go tung phim).
    fun typeSim(token: String): String {
        var committed = ""
        var buffer = ""
        var tail = false
        fun composed() = if (tail) buffer else TelexEngine.compose(buffer)
        for (ch in token) {
            if (ch.isDigit()) {
                val inLong = tail || (buffer.length > 12 &&
                    TelexEngine.compose(buffer) == buffer)
                committed += composed(); buffer = ""; tail = false
                committed += ch; tail = inLong
                continue
            }
            if (buffer.isEmpty() && tail &&
                (committed.isEmpty() ||
                    !committed[committed.length - 1].isLetterOrDigit())
            ) tail = false
            if (buffer.length >= 48) {
                committed += composed(); buffer = ""; tail = true
            }
            if (tail) {
                buffer += ch
            } else if (ch == 'z' || ch == 'Z') {
                buffer = TelexEngine.removeTone(buffer) ?: (buffer + ch)
            } else {
                buffer += ch
            }
        }
        return committed + composed()
    }
    // Telex: tieng Anh audit giu nguyen
    for (w in listOf("work","songs","morning","samsung","password","username",
        "windows","viettel","beep","working","teachers","quickly","houses",
        "running","bigger","happier","families","children","facebook",
        "google","coffee","test","chats","song","window","user","email")) {
        eq("EN go that $w", typeSim(w), w)
    }
    // Telex VN khong pha
    val vn = mapOf(
        "chusi" to "chúi", "vuowfn" to "vườn", "tieengs" to "tiếng",
        "cans" to "cán", "hoaf" to "hoà", "xoaif" to "xoài",
        "ngooif" to "ngồi", "thuees" to "thuế", "luoon" to "luôn",
        "muoons" to "muốn", "huwux" to "hữu", "dduowcj" to "được",
        "nguyeenx" to "nguyễn", "chuyeenjr" to "chuyển", "chuyeenj" to "chuyện",
        "longf" to "lòng", "longs" to "lóng", "cats" to "cát",
        "cows" to "cớ", "tops" to "tóp", "hots" to "hót",
        "owns" to "ớn", "mans" to "mán", "bar" to "bả",
        "room" to "rôm", "beer" to "bể", "sits" to "sít",
        "cuts" to "cút", "hits" to "hít", "mais" to "mái",
        "cams" to "cám", "tams" to "tám", "ass" to "as",
        "aaa" to "aa", "casf" to "cà", "dd" to "đ",
    )
    for ((raw, want) in vn) eq("VN $raw", TelexEngine.compose(raw), want)
    eq("backspace tieng", TelexEngine.backspace("tieengs"), "tieens")
    eq("backspace token dai literal",
        TelexEngine.backspace("hashtagusername123"), "hashtagusername12")
    eq("backspace cans", TelexEngine.backspace("cans"), "cas")

    // Planner B6: size truoc mime
    fun cand(id: String, mime: String, anim: Boolean, w: Int, h: Int) =
        StickerSendPlanner.Candidate(id, mime, anim, w, h)
    val zalo = "com.zing.zalo"
    val sup = arrayOf("image/webp", "image/gif", "image/png")
    eq("planner gif tiny thang webp 800",
        StickerSendPlanner.choose(zalo, sup, listOf(
            cand("webp800", "image/webp", true, 800, 800),
            cand("gif220", "image/gif", true, 220, 220)))?.candidate?.id,
        "gif220")
    eq("planner gif 320 thang webp khong ro co",
        StickerSendPlanner.choose(zalo, sup, listOf(
            cand("webp0", "image/webp", true, 0, 0),
            cand("gif320", "image/gif", true, 320, 320)))?.candidate?.id,
        "gif320")
    eq("planner webp 320 thang gif 480 cung nhom",
        StickerSendPlanner.choose(zalo, sup, listOf(
            cand("gif480", "image/gif", true, 480, 480),
            cand("webp320", "image/webp", true, 320, 320)))?.candidate?.id,
        "webp320")
    eq("planner tinywebp thang webp800+gif480",
        StickerSendPlanner.choose(zalo, sup, listOf(
            cand("webp800", "image/webp", true, 800, 800),
            cand("tinywebp", "image/webp", true, 220, 220),
            cand("gif480", "image/gif", true, 480, 480)))?.candidate?.id,
        "tinywebp")
    eq("planner cung <=512 net hon",
        StickerSendPlanner.choose(zalo, sup, listOf(
            cand("tiny", "image/webp", true, 110, 110),
            cand("webp320", "image/webp", true, 320, 320)))?.candidate?.id,
        "webp320")
    eq("planner tinh png320 thang webp800",
        StickerSendPlanner.choose(zalo, sup, listOf(
            cand("webp800", "image/webp", false, 800, 800),
            cand("png320", "image/png", false, 320, 320)))?.candidate?.id,
        "png320")

    // Learned B1: learn -> refresh(sync prefs cu) -> persist
    val learned = LearnedWordsState()
    learned.syncFromPrefs("")
    learned.learn("meowlish")
    // refreshSuggestions khong doc prefs nua; sync voi prefs cu (debounce chua ghi)
    learned.syncFromPrefs("")
    check("learned khong revert khi sync prefs cu",
        learned.words["meowlish"] == 1)
    val raw = learned.pendingPersistRaw()
    check("learned persist chua tu", raw != null && "meowlish" in raw)
    learned.markPersisted(raw!!)
    check("learned het dirty", !learned.dirty)
    learned.learn("chusi")
    learned.syncFromPrefs(raw) // prefs van ban cu, dirty giu
    check("learned dirty giu ca hai",
        learned.words.containsKey("meowlish") &&
            learned.words.containsKey("chusi"))
    // Xoa trong Settings thang persist dang cho
    learned.syncFromPrefs("")
    check("learned xoa ngoai thang pending",
        learned.words.isEmpty() && !learned.dirty &&
            learned.pendingPersistRaw() == null)

    // Clipboard B2 sync + pin full + caps
    val sync = ClipboardSyncState()
    sync.syncFromPrefs("", 1000)
    sync.history.add("doan A", 1000)
    sync.markSaved(sync.history.serialize())
    // Settings tat/xoa: prefs rong
    val changed = sync.syncFromPrefs("", 2000)
    check("clipboard xoa ngoai khong song lai",
        changed && sync.history.entries(2000).isEmpty())
    sync.history.add("doan B", 3000)
    check("clipboard ghi lai khong chua A",
        "doan A" !in sync.history.serialize())
    val h = ClipboardHistory()
    for (i in 1..55) {
        h.add("pin $i", i * 1000L)
        val r = h.setPinned("pin $i", true, i * 1000L)
        if (i <= 50) check("pin $i ok", r == ClipboardHistory.PinResult.CHANGED)
        else check("pin $i full bao ro",
            r == ClipboardHistory.PinResult.PINNED_FULL)
    }
    check("pin full doan khong bien mat",
        h.entries(100_000).any { it.text == "pin 55" && !it.pinned })
    check("pinned count 50", h.pinnedCount() == 50)
    check("qua dai khong luu", !h.add("x".repeat(5001), 200_000))
    check("5000 luu duoc", h.add("y".repeat(5000), 200_000))
    // serialize roundtrip pinnedAt + ban cu 3 truong
    val h2 = ClipboardHistory.deserialize(h.serialize())
    check("roundtrip pinnedAt", h2.pinnedCount() == 50)
    val old = ClipboardHistory.deserialize("1 1000 3\nabc\n0 2000 3\nxyz\n")
    check("doc ban cu 3 truong", old.entries(3000).size == 2 &&
        old.entries(3000)[0].text == "abc")
    // tran tong dung luong
    val h3 = ClipboardHistory()
    for (i in 1..60) h3.add("z".repeat(4000) + i, i * 1000L)
    check("tran tong <=200k",
        h3.serialize().length <= ClipboardHistory.MAX_TOTAL_CHARS + 10000)

    // Suggest bucket van dung
    val sug = SuggestionEngine.suggest("ca", mapOf("cảm" to 5))
    check("suggest ca co cam", "cảm" in sug)
    check("suggest miss rong",
        SuggestionEngine.suggest("zzqq", emptyMap()).isEmpty())


    // ===== Vong sua 3: corpus Anh/Viet (audit r2 L1) =====
    // EN -ss/-less + Anh/IT tham do tester + mo rong: giu nguyen.
    val enCorpus = listOf(
        "access","success","across","unless","excess","princess","goddess","witness",
        "darkness","kindness","weakness","illness","madness","sadness","fitness","wellness",
        "awareness","effectiveness","happiness","business","address","process","progress","express",
        "impress","depress","suppress","possess","assess","recess","congress","distress",
        "fortress","mattress","actress","waitress","hostess","lioness","tigress","seamless",
        "wireless","hopeless","helpless","careless","fearless","endless","countless","priceless",
        "useless","tasteless","sleepless","restless","relentless","merciless","shameless","nameless",
        "homeless","jobless","speechless","breathless","effortless","thoughtless","meaningless","powerless",
        "defenseless","motionless","soundless","colorless","odorless","flavorless","sugarless","paperless",
        "cashless","contactless","touchless","keyless","passwordless","accessibility","successful","successfully",
        "accessories","accessory","staff","stuff","cliff","different","difficult","suffer",
        "buffer","offer","effect","coffee","arrive","correct","mirror","error",
        "horror","terror","warrior","carrot","parrot","borrow","narrow","arrow",
        "sorrow","soon","tool","yellow","follow","hello","small",
        "ball","call","tell","well","skill","still","see","three",
        "degree","employee","agree","free","beep","keep","sleep","deep",
        "feel","week","meet","excellent","exactly","example","exercise","exist",
        "expect","expensive","experience","explain","express","access","success","across",
        "unless","excess","witness","happiness","darkness","kindness","fitness","username",
        "password","email","gmail","outlook","hotmail","yahoo","icloud","microsoft",
        "windows","android","samsung","xiaomi","oppo","vivo","realme","nokia",
        "huawei","viettel","vinaphone","mobifone","maisa","kietvu","xuanmai","fishball",
        "meowlish","sticker","keyboard","clipboard","settings","hosting","domain","server",
        "client","network","security","backup","restore","update","upgrade","cpanel",
        "directadmin","plesk","linux","ubuntu","debian","centos","nginx","apache",
        "mysql","php","wordpress","ssl","https","http","www","com",
        "vn","net","org","info","site","online","offline","download",
        "upload","work","songs","morning","working","teachers","quickly","houses",
        "running","bigger","happier","families","children","facebook","google","thanks",
        "welcome","evening","service","device","message","comment","download","keyboard",
        "computer","internet","website","account","login","search","result","people",
        "family","school","student","company","market","money","happy","birthday",
        "sorry","please","class","blog","stress","book","test","chat",
        "check","click","send","file","price","free","premium","online",
        "offline","update","version","setting","settings","follow","friend","order",
        "delivery","shipping","payment","invoice","contract","project","meeting","budget",
        "salary","holiday","travel","hotel","flight","ticket","beach","garden",
        "flower","music","movie","video","photo","picture","story","news",
        "weather","water","food","rice","phone","number","screen","mouse",
        "laptop","iphone","youtube","tiktok","instagram","telegram","messenger","whatsapp",
        "shopee","grab","momo","design","developer","manager","marketing","content",
        "media","social","digital","product","support","customer","member","partner",
        "owner","guest","visitor","doctor","nurse","driver","worker","singer",
        "actor","artist","writer","player","winner","leader","afternoon","midnight",
        "weekend","monday","january","spring","summer","winter","season","moment",
        "second","minute","hour","clock","calendar","schedule","deadline","event",
        "party","wedding","vacation","trip","road","street","bridge","building",
        "shop","store","restaurant","museum","library","hospital","clinic","pharmacy",
        "bank","airport","station","island","village","town","district","province",
        "capital","north","south","center","corner","front","side","bottom",
        "inside","outside","between","behind","near","strong","young","wrong",
        "along","among","sing","ring","king","bring","thing","think",
        "drink","name","home","time","game","love","live","life",
        "make","take","come","some","more","very","over","under",
        "after","before","about","would","could","should","there","where",
        "when","what","with","this","that","have","will","your",
        "from","they","know","want","need","feel","look","seem",
        "help","talk","turn","show","hear","play","move","believe",
        "hold","write","stand","lose","meet","continue","learn","change",
        "lead","watch","stop","create","speak","read","allow","spend",
        "grow","open","walk","teach","remember","consider","appear","serve",
        "build","stay","fall","reach","kill","remain","suggest","raise",
        "pass","sell","require","report","decide","pull","return","explain",
        "hope","develop","carry","break","receive","agree","produce","eat",
        "cover","catch","draw","choose","cause","point","listen","realize",
        "place","close","involve","seek","throw","experience","identify","prepare",
        "laugh","manage","enter","care","avoid","join","apply","week",
        "month","year","today","tomorrow","yesterday","night","world","country",
        "city","house","table","chair","bread","milk","wine",
        "cold","warm","cool","small","right","left","great","little",
        "other","public","private","same","able","early","important","better",
        "worse","worst","sure","clear","ready","simple","possible","whole",
        "full","special","easy","certain","true","real","single","current",
        "natural","similar","dead","central","serious","physical","general",
        "financial","blue","dark","various","entire","legal","final","main",
        "green","nice","huge","popular","traditional","cultural","particular","color",
        "medical","available","likely","apple","amazon","netflix","spotify","discord",
        "twitch","twitter","reddit","linkedin","github","docker","linux","ubuntu",
        "python","java","kotlin","swift","react","angular","fish","cash",
        "wish","dish","push","rush","wash","bank","want","point",
        "camp","month","path","back","quick","girl","gift",
        "give","tree","pool","school","giraffe","waffle","battle","bottle",
        "little","hammer","dinner","letter","butter","fluffy","puppy","kitty",
        "bunny","sunny","zebra","pizza","jazz","buzz","fuzzy","sniffle",
        "nameserver","subdomain","registrar","whois","certificate","firewall","malware","phishing",
        "spam","webmail","mailbox","inbox","smtp","imap","dnssec","cloudflare",
        "vps","dedicated","reseller","container","kubernetes","laravel","woocommerce","plugin",
        "theme","checkout","stripe","paypal","invoice","refund","tracking","warehouse",
        "inventory","barcode","qrcode","zendesk","freshdesk","salesforce","hubspot","whmcs",
        "exim","postfix","dovecot","roundcube","iredmail","kerio","mdaemon","directadmin",
        "cyberpanel","aapanel","litespeed","mariadb","postgresql","mongodb","redis","elasticsearch",
        "phpmyadmin","elementor","gutenberg","shortcode","permalink","sitemap","htaccess","rewrite",
        "redirect",
    )
    var enBad = 0
    for (w in enCorpus) {
        val got = typeSim(w)
        if (got != w) { enBad++; println("EN-BAD: $w -> $got") }
    }
    check("corpus Anh go that giu nguyen (${enCorpus.size} tu, bad=$enBad)", enBad == 0)
    eq("EN hoa Access go that", typeSim("Access"), "Access")
    eq("EN hoa SUCCESS go that", typeSim("SUCCESS"), "SUCCESS")
    eq("EN hoa WordPress go that", typeSim("WordPress"), "WordPress")
    // VN chuan dat vong sua 3.
    val vn3 = mapOf(
        "chusi" to "chúi", "vuownf" to "vườn", "vuwownf" to "vườn",
        "vuonwf" to "vườn", "vuwonwf" to "vườn", "vuowfn" to "vườn",
        "vufown" to "vườn", "vufonw" to "vườn", "huees" to "huế",
        "thuees" to "thuế", "luoon" to "luôn", "muoons" to "muốn",
        "luwu" to "lưu", "huwux" to "hữu", "cuwus" to "cứu",
        "longs" to "lóng", "cats" to "cát", "cows" to "cớ",
        "tops" to "tóp", "hots" to "hót", "owns" to "ớn",
        "mans" to "mán", "bar" to "bả", "room" to "rôm",
        "beer" to "bể", "sits" to "sít", "cuts" to "cút",
        "hits" to "hít", "ass" to "as", "chusis" to "chuis",
        "ternor" to "tenor", "tenorr" to "tenor", "dd" to "đ",
        "w" to "ư", "ww" to "w", "tw" to "tư", "aaa" to "aa",
        "aww" to "aw", "tieengs" to "tiếng", "nguyeenx" to "nguyễn",
        "chuyeenj" to "chuyện", "dduowcj" to "được",
    )
    for ((raw, want) in vn3) eq("VN3 $raw", TelexEngine.compose(raw), want)
    // z token Anh la chu z, khong go chu.
    eq("z excellent null", TelexEngine.removeTone("excellent"), null)
    eq("z wordpress null", TelexEngine.removeTone("wordpress"), null)
    eq("z casf", TelexEngine.removeTone("casf"), "ca")
    // Backspace token Anh/la xoa thang.
    eq("bs access", TelexEngine.backspace("access"), "acces")
    eq("bs token la", TelexEngine.backspace("hashtagusern"), "hashtaguser")
    eq("bs token so", TelexEngine.backspace("password1234"), "password123")
    eq("bs accessibilit", TelexEngine.backspace("accessibilit"), "accessibili")
    // Clipboard ban cu >5000: skip dung doan, giu doan sau (L3).
    val oldRaw = "0 1000 0 6000\n" + "x".repeat(6000) + "\n" +
        "1 2000 2000 3\nabc\n0 3000 0 3\nxyz\n"
    val migrated = ClipboardHistory.deserialize(oldRaw)
    check("clipboard skip doan >5000 giu doan sau",
        migrated.entries(4000).map { it.text } == listOf("abc", "xyz"))
    val oldRaw2 = "0 1000 0 20000\n" + "y".repeat(20000) + "\n" +
        "0 2000 0 3\nxyz\n"
    check("clipboard skip doan 20000 v2.4",
        ClipboardHistory.deserialize(oldRaw2).entries(3000)
            .map { it.text } == listOf("xyz"))
    val corrupt = "0 1000 0 999999\nabc\n"
    check("clipboard length hong khong crash",
        ClipboardHistory.deserialize(corrupt).entries(2000).isEmpty())

    // ===== Vong sua 4 (audit r3 L1/L2) =====
    val enR4 = listOf(
        "has","is","as","us","if","of","its","we","way","won","worn",
        "worm","wax","wit","six","fox","bus","gas","thirsty","dart",
        "max","lux","rex","chess","moss","fuss","bass","puff","buff",
        "piss","diss","lass","cuss","truss","cuff","duff","guff",
        "huff","muff","ruff","tuff","tariff","tress","kuromi",
        "naruto","gojek","lorem","cinnamoroll","sanrio","pokemon",
        "pikachu","doraemon","es","ar","ws","asia","ex","ax","ox",
        "er","quux","thirty","forty","fifty","sixty","coral",
        "niece","swam","swan","swap","swarm","sway","swirl","sword",
        "sworn","swung","twang","twine","twinge","twirl","twist",
        "ark","awe","fax","fir","ford","fort","fur","hose","loaf",
        "lord","oral","orb","ore","perk","pore","pork","purr",
        "roar","seep","sire","soar","sofa","sore","surf",
        "tasty","theft","thorn","tier","torch","tore","torn","tort",
        "tuft","turk","tusk","tux","urn","verb","verso",
        "viral","vise","vista","muse","raft","norm","keen","pest",
        "thaw","she","may","itself","ours","am","be","say","goes","diff",
    )
    var enR4Bad = 0
    for (w in enR4) {
        if (typeSim(w) != w) {
            enR4Bad++; println("EN-R4-BAD: $w -> ${typeSim(w)}")
        }
    }
    check("corpus Anh r4 go that giu nguyen (${enR4.size} tu, bad=$enR4Bad)",
        enR4Bad == 0)
    eq("EN hoa Has go that", typeSim("Has"), "Has")
    eq("EN hoa We go that", typeSim("We"), "We")
    eq("EN hoa Chess go that", typeSim("Chess"), "Chess")
    eq("EN hoa Thirsty go that", typeSim("Thirsty"), "Thirsty")
    // Homograph Viet thang (nguyen tac STATUS vong sua 4).
    // bees/sees/pan: ky vong audit be/se/pan sai Telex (bes=be,
    // ses=se, paan=pan); khoa tieng Viet v3.3 bees=be sac.
    val homograph = mapOf(
        "been" to "bên", "teen" to "tên", "moon" to "môn",
        "too" to "tô", "how" to "hơ", "now" to "nơ", "low" to "lơ",
        "queen" to "quên", "her" to "hẻ", "beens" to "bến",
        "kees" to "kế", "teens" to "tến", "moons" to "mốn",
        "queens" to "quến", "hers" to "hé", "pans" to "pán",
        "bes" to "bé", "ses" to "sé", "paan" to "pân",
        "pan" to "pan", "bees" to "bế", "sees" to "sế",
        "ke" to "ke", "tw" to "tư", "cats" to "cát",
        "longs" to "lóng", "room" to "rôm", "beer" to "bể",
        "car" to "cả", "bar" to "bả", "quest" to "quét",
        "visa" to "vía", "sex" to "sẽ", "mais" to "mái",
        "tais" to "tái", "sais" to "sái", "ass" to "as",
    )
    for ((raw, want) in homograph) {
        eq("homograph $raw", TelexEngine.compose(raw), want)
    }
    // Token dai >12: compose toan token + backspace literal.
    val longWords = listOf(
        "accessibilities", "congratulations", "authentications",
        "recommendations", "characteristics", "representatives",
        "responsibilities", "responsibility", "international",
        "effectiveness", "vulnerabilities", "vietcapitalbank",
        "internationalization", "characteristically",
    )
    for (w in longWords) {
        eq("token dai $w", TelexEngine.compose(w), w)
        eq("token dai backspace $w",
            TelexEngine.backspace(w), w.dropLast(1))
        check("token dai literal $w", TelexEngine.isLiteralToken(w))
    }
    for (token in longWords + listOf(
        "accessibilities".repeat(6),
        "congratulations".repeat(5) + "tions",
        "hashtagusername".repeat(6),
        "accessibilities123tions",
        "as", "soon", "possible",
    )) {
        eq("go that token dai ${token.take(24)}", typeSim(token), token)
    }
    // Cau support mau go that tung tu (been la homograph Viet
    // thang ben nen khong nam trong cau ky vong nguyen van).
    for (sentence in listOf(
        "as soon as possible", "it is working", "we are checking",
        "your account has expired",
        "please check your account has expired as soon as possible",
        "if you need help contact us we will reply within one hour",
    )) {
        val got = sentence.split(" ").joinToString(" ") { typeSim(it) }
        eq("support $sentence", got, sentence)
    }
    check("isLiteralToken way", TelexEngine.isLiteralToken("way"))
    check("isLiteralToken can Viet false",
        !TelexEngine.isLiteralToken("can"))
    check("isLiteralToken xinh Viet false",
        !TelexEngine.isLiteralToken("xinh"))
    check("isLiteralToken tieengs false",
        !TelexEngine.isLiteralToken("tieengs"))


    // ===== Vong sua 5 (audit r4 L1 hep): bo sung tu dien 63 tu
    // hong that (usb/url/os/ux/pos/ops/sys/tar/asp/wasp/wisp/
    // swipe/swine/swat/airpay/gasp/lisp/fist/gust/lust/husk/
    // musk/ross/tess/bess/miff/tiff/sis/sax/wtf/rofl...) + quet
    // toan dien viet tat IT, -sp/-st/-sk, sw-/w-, -ss/-ff,
    // brand VN+quoc te, chat abbrev, tu thuong gap. Viet thang
    // giu nguyen: cast/mist/bust/cusp/rasp/oops/ups/conf/cow.
    val enR5 = listOf(
        "4share", "aaaa", "aapanel", "abbank", "acb", "accesspoint",
        "account", "active", "adapter", "adayroi", "address", "adjust",
        "admin", "adware", "aeon", "afk", "after", "afternoon", "agribank",
        "ahamove", "ai", "airpay", "airport", "airtable", "ajenti", "aka",
        "akamai", "alienware", "all", "am", "amazing", "amazon", "an",
        "and", "angry", "anniversary", "answer", "ant", "antivirus", "any",
        "apex", "api", "app", "appendix", "apple", "april", "are", "arm",
        "arp", "article", "as", "asana", "asap", "ask", "asp", "assist",
        "asterisk", "at", "august", "aunt", "auth", "autoresponder",
        "available", "avakids", "awesome", "awk", "ax", "baby", "bacabank",
        "bachhoaxanh", "backdoor", "backpack", "backup", "bad", "baemin",
        "baff", "bag", "baggage", "bambooairways", "bandwidth", "banhmi",
        "bank", "baokim", "baovietbank", "barbecue", "bash", "bass",
        "batdongsan", "battery", "battle", "be", "beach", "bear",
        "beautiful", "bee", "before", "beige", "bess",
        "bestexpress", "bgp", "bibomart", "bicycle", "bidv", "biff", "big",
        "bigc", "billing", "billion", "binance", "bios", "bird", "birthday",
        "bitbucket", "bitcoin", "black", "blacklist", "bless", "blog",
        "blue", "bluff", "boat", "book", "booking", "borrow", "boss",
        "bottle", "box", "boy", "brb", "bread", "bridge", "brisk", "bro",
        "broken", "brother", "brown", "btc", "btw", "buff", "buffer", "bug",
        "bunny", "bunnycdn", "burger", "bus", "busy", "but", "butter",
        "butterfly", "buy", "buzz", "by", "cable", "cache", "cafe", "call",
        "came", "camera", "cancel", "cancelled", "canva", "captcha",
        "cardano", "cat", "cat6", "cbbank", "cdn", "cellphones",
        "certificate", "charger", "check", "cheese", "chess", "chicken",
        "child", "children", "chmod", "chotot", "chown", "chromebook",
        "circlek", "clasp", "clasped", "class", "cli", "clickup", "cliff",
        "closed", "cloud", "cloudflare", "cloudfront", "cmos", "cname",
        "cockpit", "codmobile", "coffee", "coinbase", "cold", "come",
        "comment", "completed", "complex", "computer", "concung", "config",
        "confirm", "confluence", "consist", "contact", "cook", "cookie",
        "coopmart", "coral", "cortex", "cost", "cousin", "cpanel", "cpu",
        "crab", "create", "crisp", "cron", "cronjob", "cross", "csgo",
        "css", "cuff", "cup", "curl", "cuss", "customer", "cyan",
        "cyberpanel", "dad", "daff", "dance", "database", "daughter",
        "december", "dedicated", "deezer", "define", "delete",
        "delivery", "deno", "desist", "desk", "desktop", "dhcp", "did",
        "dienmayxanh", "diff", "different", "difficult", "dig", "digest",
        "dinner", "directadmin", "discord", "disk", "diss", "diy", "django",
        "dkim", "dkimselector", "dmarc", "dns", "do", "docker", "document",
        "dog", "doge", "dolphin", "domain", "dongabank", "dota", "down",
        "downgrade", "download", "downtime", "draft", "drafts", "draw",
        "dress", "drink", "drive", "dropbox", "duck", "dude", "duff",
        "dusk", "dust", "dvi", "eagle", "ear", "earnest", "easy", "eat",
        "edgecast", "edit", "effect", "efootball", "egg", "eight",
        "eighteen", "eighth", "eighty", "elephant", "eleven", "elitebook",
        "email", "enbac", "enjoy", "enlist", "envy", "epay", "er", "error",
        "etc", "eth", "ethereum", "ethernet", "evening", "ex", "exabyte",
        "eximbank", "exist", "expired", "exploit", "expressjs", "extender",
        "eye", "facebook", "faff", "failed", "family", "familymart", "faq",
        "far", "fast", "fastapi", "fastly", "fastmail", "father", "fax",
        "february", "fifa", "fifteen", "fifth", "fifty", "figma", "file",
        "firmware", "first", "fish", "fist", "five", "fix", "fixed",
        "flask", "flight", "fluffy", "fly", "folder", "folks", "for",
        "forest", "fortnite", "forty", "forwarder", "four", "fourteen",
        "fourth", "fox", "fptshop", "free", "freefire", "freeware",
        "friday", "frisk", "frog", "froxlor", "fshare", "ftp", "ftps",
        "fun", "funny", "fuss", "fuzzy", "fyi", "game", "garden", "gas",
        "gasp", "gateway", "gdrive", "genshin", "gg", "ghn", "ghtk",
        "gigabit", "gigabyte", "giraffe", "github", "gitlab", "glass",
        "glhf", "gmail", "go", "goat", "goes", "gofood", "gojek", "golang",
        "gold", "good", "goodbye", "google", "gpbank", "gpu", "grab",
        "grabfood", "grabpay", "grandfather", "grandma", "grandmother",
        "grandpa", "grasp", "grasped", "grass", "gray", "great", "green",
        "grep", "grey", "greylist", "gs25", "gtfo", "guess", "guff", "gui",
        "guide", "gust", "guys", "had", "hammer", "happy", "hard",
        "hardware", "harvest", "has", "hasp", "hat", "hdbank", "hdd",
        "hdmi", "he", "healthy", "hear", "hello", "help", "hestiacp", "hi",
        "him", "his", "hoanghamobile", "holiday", "honest", "honkai",
        "horse", "hospital", "host", "hostname", "hot", "hotel", "hotmail",
        "hotpot", "hotspot", "hour", "html", "http", "https", "huawei",
        "hub", "huff", "hundred", "hungry", "husband", "husk", "icloud",
        "icmp", "idb", "ide", "ideapad", "idk", "if", "ikr", "image",
        "imap", "imaps", "imho", "imo", "important", "in", "inactive",
        "inbox", "index", "indigo", "inject", "inode", "insist", "inspiron",
        "instagram", "install", "internet", "invest", "invoice", "ios",
        "iot", "ip", "iphone", "ipv4", "ipv6", "irl", "is", "island",
        "ispconfig", "issue", "it", "itelecom", "its", "itself", "ivory",
        "january", "java", "jazz", "jboss", "jdk", "jeff", "jess", "jetty",
        "jira", "jitter", "job", "join", "joke", "journal", "journey",
        "joy", "jre", "json", "jtexpress", "judge", "juice", "july", "jump",
        "june", "jungle", "junior", "junk", "jury", "just", "justice",
        "jvm", "jwt", "kafka", "kakao", "kerberos", "keyboard", "keycdn",
        "keylogger", "kidsplaza", "kienlongbank", "kilobyte", "kiosk",
        "kiss", "kitty", "kloxo", "kotlin", "kvm", "lacp", "lake", "lan",
        "laptop", "laravel", "lass", "last", "latency", "later", "latex",
        "latitude", "lavender", "lazada", "ldap", "learn", "ledger",
        "leflair", "leg", "legion", "lend", "less", "let", "letter",
        "library", "lienquan", "lienvietpostbank", "limelight", "line",
        "link", "linkedin", "linux", "lion", "lisp", "list", "listen",
        "litecoin", "little", "lmao", "login", "logout", "lol", "look",
        "loship", "loss", "lotte", "loud", "luff", "luggage", "lust", "lux",
        "mac", "macbook", "magenta", "magento", "mailbox", "mailserver",
        "major", "malware", "man", "manager", "map", "march", "market",
        "maroon", "masan", "mask", "matrix", "max", "may", "maybe",
        "mbbank", "me", "mediafire", "meet", "meeting", "mega", "megabit",
        "megabyte", "memcached", "mess", "message", "messenger", "metamask",
        "microsoft", "midnight", "miff", "milk", "million", "minecraft",
        "ministop", "minute", "miss", "mix", "ml", "mobifone", "moca",
        "modem", "modest", "mom", "momo", "monday", "monitor", "monkey",
        "month", "morning", "moss", "most", "mother", "motorbike",
        "mountain", "mouse", "movie", "mp3", "mpls", "msb", "muaban",
        "muff", "museum", "music", "musk", "must", "mx", "my", "namabank",
        "nameserver", "nas", "nat", "navy", "ncb", "nephew", "nestjs",
        "netbook", "netflix", "network", "new", "news", "newsletter",
        "next", "nextjs", "nganluong", "nhaccuatui", "niece", "night",
        "nine", "nineteen", "ninety", "ninjavan", "ninth", "nitro", "no",
        "nodejs", "nokia", "noodle", "noodles", "noon", "not", "notebook",
        "notification", "notion", "november", "nowfood", "np", "npm", "ns",
        "nslookup", "ntp", "nuxtjs", "nvm", "nvme", "oauth", "obelisk",
        "object", "ocb", "oceanbank", "october", "of", "ofc", "offer",
        "office", "official", "offline", "oh", "ok", "okay", "old", "olive",
        "omen", "omg", "on", "one", "onedrive", "online", "open",
        "opencart", "oppo", "ops", "options", "or", "orange", "order", "os",
        "ospf", "otp", "ours", "outbox", "outlook", "overwatch", "owl",
        "ox", "oyster", "pacificairlines", "packet", "packets", "page",
        "parents", "park", "pass", "passport", "password", "pasta", "pat",
        "patch", "pavilion", "pay", "payment", "payoo", "pc", "pdu", "pen",
        "pending", "penguin", "pepper", "perfect", "persist", "petabyte",
        "pgbank", "pharmacy", "phishing", "pho", "phone", "photo", "php",
        "picture", "pig", "ping", "pink", "pip", "piss", "pizza", "play",
        "please", "plesk", "pls", "plz", "pnpm", "poe", "polkadot", "pop3",
        "pork", "pos", "post", "predator", "preferences", "prefix", "press",
        "prestashop", "printer", "problem", "probook", "processing",
        "profile", "project", "protest", "protocol", "protocols",
        "protonmail", "proxy", "ptr", "pubg", "pubgmobile", "puff", "puppy",
        "purple", "puss", "put", "pvcombank", "qos", "qr", "quiet", "quota",
        "rabbit", "rabbitmq", "radius", "raid", "ram", "ransomware",
        "raovat", "rdns", "reactjs", "read", "realme", "recaptcha",
        "receipt", "receive", "red", "reddit", "refine", "reflex", "refund",
        "register", "registrar", "reject", "relax", "renewal", "renewed",
        "rent", "repeater", "report", "request", "reseller", "reservation",
        "resist", "resolved", "rest", "restart", "restaurant", "rex",
        "rice", "ride", "riff", "ripple", "risk", "river", "rj45",
        "roaming", "roblox", "rofl", "rog", "root", "rootkit", "ross",
        "router", "rsync", "ruff", "run", "rust", "sacombank", "sad",
        "said", "saigonbank", "salad", "salt", "same", "saml", "samsung",
        "san", "sandwich", "sata", "saturday", "save", "saw", "sax", "say",
        "scanner", "school", "scp", "screen", "scsi", "scuff", "sdk",
        "seabank", "seafood", "second", "security", "see", "sell", "send",
        "sendo", "sentora", "september", "serious", "server", "service",
        "session", "settings", "setup", "seven", "seventeen", "seventh",
        "seventy", "sftp", "share", "shareware", "shark", "shb", "she",
        "sheep", "sheriff", "shiba", "ship", "shipping", "shop", "shopee",
        "shopeefood", "shopeepay", "shopify", "shrimp", "shutdown", "sick",
        "signal", "signin", "signup", "silver", "simple", "sing", "sis",
        "sister", "six", "sixteen", "sixth", "sixty", "skype", "sla",
        "slack", "sleep", "slow", "smart", "smh", "sms", "smtp", "smtps",
        "snake", "snapshot", "sniff", "sniffle", "snmp", "so", "soa",
        "software", "solana", "son", "song", "sorry", "soundcloud", "soup",
        "spam", "spambox", "speak", "spectre", "spend", "spf", "spider",
        "spotify", "springroll", "spyware", "sql", "squid", "srv", "ssd",
        "ssh", "ssl", "sso", "stackpath", "staff", "station", "stfu",
        "story", "stress", "strong", "study", "stuff", "stupid",
        "subdomain", "subject", "success", "successful", "sudo", "suffer",
        "suffix", "sugar", "suggest", "suitcase", "sun", "sunday", "sunny",
        "support", "sure", "surface", "suspended", "suss", "swam", "swan",
        "swap", "swarm", "swat", "sway", "swear", "sweat", "sweden",
        "sweep", "sweet", "swell", "swept", "swift", "swig", "swill",
        "swim", "swindle", "swine", "swing", "swipe", "swirl", "swish",
        "swiss", "switch", "swollen", "swoop", "sword", "swore", "sworn",
        "swum", "swung", "symfony", "sys", "tablet", "tacacs", "talk",
        "tar", "tariff", "task", "tax", "taxi", "tbh", "tcp", "tea",
        "teach", "teal", "team", "teams", "techcombank", "telegram", "tell",
        "telnet", "ten", "tenth", "terabyte", "terminated", "terrible",
        "tess", "test", "tether", "tethering", "text", "thank", "thanks",
        "the", "thegioididong", "thinkpad", "third", "thirsty", "thirteen",
        "thirty", "thousand", "three", "thursday", "thx", "ticket", "tidal",
        "tiff", "tiger", "tiki", "tiktok", "tired", "tls", "to", "tocchien",
        "today", "token", "tomcat", "toml", "tomorrow", "tonight", "toss",
        "tour", "tourist", "tpbank", "traceroute", "tracking", "train",
        "trash", "travel", "trello", "tress", "trezor", "trojan", "trunk",
        "truss", "trustwallet", "ttl", "tuesday", "tuf", "tuff",
        "turquoise", "turtle", "tusk", "twang", "twelve", "twenty", "twine",
        "twinge", "twirl", "twist", "twitch", "twitter", "two", "txt", "ty",
        "udp", "uefi", "ugly", "ui", "unavailable", "uncle", "uninstall",
        "university", "unix", "up", "update", "upgrade", "upload", "uptime",
        "url", "us", "usb", "usdt", "use", "username", "ux", "valorant",
        "varnish", "vasco", "vatgia", "vds", "verification", "verify",
        "vertex", "vestacp", "vga", "vib", "viber", "victus", "video",
        "vietcombank", "vietinbank", "vietjet", "vietnamairlines",
        "vietnamobile", "viettel", "viettelmoney", "viettelpay",
        "viettelpost", "vinamilk", "vinaphone", "vinfast", "vingroup",
        "vinhomes", "vinmart", "vinmec", "vinpearl", "vinschool", "violet",
        "virtualmin", "visit", "vivo", "vivobook", "vlan", "vnpay",
        "vnpost", "vpbank", "vpn", "vps", "vrb", "vuejs", "vulnerability",
        "wade", "waf", "waffle", "wage", "waist", "wait", "wake", "walk",
        "wall", "wan", "want", "war", "ward", "warm", "warn", "warp",
        "warzone", "wash", "wasp", "waste", "watch", "water", "wave", "wax",
        "way", "we", "weak", "wealth", "weapon", "wear", "weather", "weave",
        "web", "webmail", "webmin", "website", "wechat", "wedding",
        "wednesday", "week", "weekday", "weekend", "weigh", "weird",
        "welcome", "well", "went", "west", "wet", "wget", "whale", "what",
        "whatsapp", "wheat", "wheel", "when", "where", "which", "while",
        "whip", "whisk", "whisper", "white", "whitelist", "who", "whois",
        "whole", "whom", "whose", "why", "wide", "wife", "wifi", "wiki",
        "wild", "wildfly", "wildrift", "will", "win", "wind", "window",
        "wine", "wing", "winmart", "wintel", "winter", "wipe", "wire",
        "wireless", "wisdom", "wise", "wish", "wisp", "wispy", "wit",
        "with", "withdraw", "witness", "wolf", "woman", "women", "wonder",
        "wonderful", "woocommerce", "wood", "wool", "word", "wordpress",
        "work", "working", "world", "worm", "worn", "worry", "worse",
        "worship", "worst", "worth", "would", "wound", "wp", "wrap",
        "wrist", "write", "wrong", "wtf", "wuss", "www", "xiaomi", "xml",
        "xps", "xrp", "yahoo", "yaml", "yarn", "year", "yellow", "yes",
        "yes24", "yesterday", "you", "young", "youtube", "yw", "zalo",
        "zalopay", "zalora", "zebra", "zenbook", "zenless", "zero",
        "zettabyte", "zing", "zoho", "zoom", "zpanel", "zsh",
    )
    var enR5Bad = 0
    for (w in enR5) {
        if (typeSim(w) != w) {
            enR5Bad++; println("EN-R5-BAD: $w -> ${typeSim(w)}")
        }
    }
    check("corpus Anh r5 go that giu nguyen (${enR5.size} tu, bad=$enR5Bad)",
        enR5Bad == 0)
    // v3.3: ddos thuong = do (Viet thang), viet tat DDoS/DDOS
    // giu Anh; "ddos" van trong tu dien cho dang hoa.
    eq("v3.3 ddos = do", TelexEngine.compose("ddos"), "đó")
    eq("v3.3 Ddos = Do", TelexEngine.compose("Ddos"), "Đó")
    eq("v3.3 DDoS go that", typeSim("DDoS"), "DDoS")
    eq("v3.3 DDOS go that", typeSim("DDOS"), "DDOS")
    // Khoa tieng Viet v3.3: mu/moc/dd + dau thang tu dien Anh
    // o dang thuong/hoa dau; viet tat hoa giu Anh; dau thanh
    // thuong/w dau Anh/asap-exec-reset giu Anh.
    for ((raw, want) in mapOf(
        "aws" to "ắ", "Aws" to "Ắ", "AWS" to "AWS",
        "beef" to "bề", "Beef" to "Bề", "BEEF" to "BEEF",
        "door" to "dổ", "laws" to "lắ", "rows" to "rớ",
        "fees" to "fế", "trees" to "trế", "rooms" to "rốm",
        "keeps" to "kếp", "downs" to "dớn", "caa" to "câ",
        "keep" to "keep", "down" to "down", "soon" to "soon",
        "tree" to "tree", "see" to "see", "law" to "law",
        "has" to "has", "is" to "is", "test" to "test",
        "chest" to "chest", "songs" to "songs", "chats" to "chats",
        "was" to "was", "win" to "win", "wrong" to "wrong",
        "asap" to "asap", "exec" to "exec", "reset" to "reset",
        "cheese" to "cheese", "choosing" to "choosing",
        "casa" to "casa", "sara" to "sara",
        "been" to "bên", "teen" to "tên", "moon" to "môn",
        "lafm" to "làm", "gafan" to "gần",
    )) eq("khoa Viet v3.3 $raw", TelexEngine.compose(raw), want)
    check("khoa Viet beef literal/z",
        !TelexEngine.isLiteralToken("beef") &&
            TelexEngine.removeTone("beef") == "bee" &&
            TelexEngine.isLiteralToken("BEEF") &&
            TelexEngine.removeTone("BEEF") == null)
    for (w in listOf("Usb","Url","Os","Ux","Swipe","Airpay","Ross",
        "Tess","Wasp","USB","URL","OS","UX","WTF","ROFL")) {
        eq("EN r5 hoa go that $w", typeSim(w), w)
    }
    val homographR5 = mapOf(
        "cast" to "cát", "mist" to "mít", "bust" to "bút",
        "cusp" to "cúp", "rasp" to "ráp", "oops" to "ốp",
        "ups" to "úp", "conf" to "còn", "cow" to "cơ",
        "ef" to "è", "ur" to "ủ",
    )
    for ((raw, want) in homographR5) {
        eq("homograph r5 $raw", TelexEngine.compose(raw), want)
    }

    // Vong sua 6 (audit r5): corpus quet top ~3000 + doi
    // song/brand IT/support, 5458 tu nguyen ven khoa hoi quy
    // (paste/cursor/basis/cisco/asus/wix/suse/bosch/corsair/
    // pes/census/oasis/haste/chaste...). Homograph Viet
    // thang axis/chef/lawn/caps/loops/uri/cos... o duoi.
    val enR6 = listOf(
        "a aapanel aaron ab abandon abigail ability able abort about above abroad absent absolute absorb abstract abstraction absurd abuse ac academic acb accent accents accept acceptable acceptance accepted access accessibility accessible accident accompany account accounts accuracy accurate accuse acer acf achieve acid acknowledge acquire across act action actionable actions activate activation active activity actor actress actual actually acute ad adam adapt adaptation adapter adaptive add added adding addition additional address adds adequate adidas adjust admin administration admire admission admit adopt adoption adult advance advanced advantage adventure advertise advice advise advisory aeon",
        "affair affect affected afford afk afraid after afternoon again against age agency agenda agent agents aggressive ago agree agribank ah ahamove ahead ai aid aidenybai aim air airconditioner aircraft airline airpay airplane airpods airport ajazz akamai akko alan alarm albert album alcohol alert alerts alexander alexis algorithm alias alienware align aligned alignment alive all allergy alley allow allowed allows ally almond almost alone along alongside aloud alpha alphabet already also alt alter alternative alternatives although always am amanda amaze amazing amazon amber ambiguous ambition ambulance among amount amuse amy an analysis analyst analytics analyze ancestor anchor anchors ancient",
        "and andrea andrew android angela anger angle angry animal animate animated animating animation animations anita ankle ann anna annie anniversary announce announcement annual another answer answers ant anthony anthropic anti anticipate anxiety anxious any anydesk anything apart apartment api apologize app apparent appeal appear appears append apple applemusic applicable application applications applied applies apply appointment appreciate approach appropriate approval approve approved apps april arc architect architectural architecture archive are area areas arg args argue argument arguments aria arial arise arm armchair armed army around arp arrange array arrest arrive arrow arrows art",
        "artery arthur article artifact artifacts artificial artist artistic arxiv as asana asap ascii ashley asic asics ask asked asking asks asleep asp aspect aspire assert assertion assertions assess assessment asset assets assign assigned assist assistant associate assume assumption assumptions assure asthma asus async at athlete atlassian atm atmosphere atom atomic attach attack attempt attempts attend attention attitude attract attribute attributes attribution audi audience audio audit auditor august aula austin auth authentication author authored authority authorization auto automated automatic automatically automation autoresponder autumn availability available avakids avatar average avocado",
        "avoid await awake award aware away awesome awful awkward azure b4 baby bacabank bachhoaxanh back backache backend background backgrounds backlog backpack backup bad badge badges baemin baff bag baggage baidu bakery balance balcony balenciaga ball ban banana band bands bandwidth bank banner baovietbank barbara barcode bard bare bargain barn barrier base based baseline bash basic basilisk basis basket baste batch bath bathroom battle bay bb bc be beach beam bean bear beat beats beautiful beauty became because become becomes bed bedroom bedsheet bee befood before beg began begin behave behavior behaviour behind beige being belief believe bell belong belongs below belt bench",
        "benchmark bend benefit benjamin beside bess best bestexpress bet beta better betty between beverly beyond bg bias bible bibomart bicycle bid bidv biff big bigc bike bill billing billion billy bin binary binding bing bingx biology bios bird birds birth birthday bit bitbucket bite bitter black blacklist blade blame blank blanket blast bleed bless blind blob block blocked blocking blocks blog blood bloodpressure blouse blow blue blueberry bluff blur bmw board boat bobby body boil bold bolt bomb bond bone bonnie bonus book booking bookshelf boolean boot bootstrap border borders boring borrow bosch bose boss bot both bother bottle bottom bounce bound boundaries boundary bounded bowl",
        "box boxes boy bracelet bradley brain branch branches brand brandon brands brave brb bread break breaking breakpoint breakpoints breaks breath breathe breathing breeze brenda brian brick bridge brief bright bring brisk broad broke broken brother brought brow brown browser bruce brush bryan btn btw bubble bucket budget buffer bug bugs build builder building builds built bullet bundle bundled bunnycdn burden burger burgundy burn burst bury bus bush business busy but butter butterfly button buttons buy buyer buypass by bye bypass byte bytes ca cabbage cabin cabinet cable cablecar cache cached caching cadence cafe cage cake calculate calculator calendar call callback called caller calling",
        "calls calm came camera camp campaign campus can cancel cancer candidate candidates candle candy cannot canonical canvas cap capabilities capability capacity capital capsule captain caption captions capture captured captures carbon card cards care career careful carmen carolyn carousel carpet carries carrot carry cart case cases cash cashew casio caste castle casual cat catalog catch categories category cattle caught cause causes cave cb cbbank cc cd cdn ce cease ceiling celebrate cell cellphones cells census cent center centered centred century ceremony cert certain certificate ch chain chair chalk challenge champagne champion chance chanel change changed changelog changes changing channel",
        "channels chaos chapter character characteristics characters charge charger charity charles chars chart charts chase chasm chaste chat cheap check checked checking checklist checkout checks cheese chemical chemistry cherry cheryl chest chicken chief child children chinese chip chips chocolate choice choices choji choose choosing chose chosen chown christian christina christine christmas chrome chunk church churn ci cigarette circle circlek circular cisco cite citizen city civil claim claims clamp clarity clasp class classes classic classification classify classroom claude clause claw clean cleaner cleanup clear clearly clerk clever cli click client clients cliff climate climb cline clinic",
        "clip clipboard clock clone close closed closes closet closing cloth clothe clothes cloud cloudflare cloudfront club cluster co coach coast coat coca cocktail coconut code codebase codes codex coding coffee cognitive coin col cold collapse colleague collect collection college color colors colour colours column columns com combat combine come comedy comes comfort command commands comment comments commerce commercial commit commitment commits committed common communicate communication communities community comodo comp compact companies company compare comparison compatibility compete competitive competitor compiler complain complete completed completion complex complexity compliance component",
        "components compose composition comprehensive compute computed computer concentrate concept concepts concern concerns concert conclude concrete concung concurrency concurrent condensed condition conditional conditions conduct conference confidence config configuration configure configured confirm confirmation confirmed conflict conflicts confluence confuse congrats congratulate congratulations connect connected connection connections connector connie cons conscious consensus consent conserve consider considerations consist consistency consistent console consonant const constant constraint constraints construction consult consumer contact contain container containers containing contains",
        "contemporary content contents contest context contexts continue continuous contract contracts contrast contribute contribution control controlled controller controls convenient convention conventions conversation converse conversion convert cook cookie cool cooper coopmart coordination cope copies copilot copy copyright coral core corn corner corners corporate corpus correct correction correctly correctness corsair cosmos cosrx cost costs cottage cotton couch cough could council counselor count counter country counts county couple course cousin cover coverage covered covers cpanel cpu crab crack craft crash crazy cream crease create created creates creating creation creative creator creature",
        "credentials credit crew cried crime crisis crisp criteria criterion critic critical critique crop cross crowd crucial cruel crush cry crystal css ctx cu cubic cucumber cues cultural culture cup cure curious curl currency current currently curse curses cursor cursors curtain curve cushion custom customer customers cut cyan cyberpanel cyborg cycle cynthia da daff daily damage dance danger daniel danielle dare dareu dark dashboard data database dataset datasets date dates daughter david dawn day days db dc de dead deadline deal dear death deathadder debate deborah debra debt debug debugging decade december decide decimal decision decisions deck declare declared declares decline decorate",
        "decorative decrease dedicated deep deezer default defaults defeat defect defend deferred define defined defines definitely definition definitions degree delay delete deleted deliberately deliver deliverability deliverable deliverables delivery dell delta demand demo democracy demonstrate denise dennis dense density dentist deny department depend dependencies dependency depends deploy deployment deposit deprecated depression depth deputy derivative derive derived desc describe describes description descriptions descriptive desert design designed designer designing designs desire desk desktop despite destination destroy destructive detail detailed details detect detected detection detector",
        "detergent determine deterministic dev develop developer developers development device devices df dhcp diabetes diagnosis diagnostic diagram diagrams dialog dialogue diamond diana diane diary dias dictionary did didn die dienmayxanh dier diesel diet diff differ difference different difficult difficulty dig digicert digital dijk dimension dimensions dingtea diningroom dinner dinosaur dior diploma dir direct directadmin direction directly directory dirt dirty disable disabled disappear disaster discipline disclosure discord discount discover discovery discuss disease dish dishwasher disk dismiss disney dispatch display dist distance distant distinct distribute distributed distribution district",
        "div dive divide divorce dkim dmarc dnssec do doc docker docs doctor document documentation documented documents does dog doing doll dolphin domain domains dominant don donald donate done dongabank doorbell doorway dorothy dose dot dots double doubt douglas dovecot down downgrade download downstream dozen draft drag dragonfruit drama draw drawer drawing drawn dream dress drift drink drive driven driver drop dropdown dropped drops drown drum dry dryer ds duck duckduckgo ducky due dull dump dunno duplicate durable duration durian during duron dusk dust duty dylan dynamic dyspo ea each eager eagle ear earlier early earn earring earth ease easing east easy eat eb ec echo ecology economy",
        "ecosia ed edge edgecast edges edit editing editor editorial edits edna edra education effect effective effects efficiency effort egg eight eighteen eighth eighty either el elastic elasticsearch elbow elder elect electric elegant element elementor elements elephant elevation elevator eleven eleventh elijah eliminate elite elitebook elizabeth else elsewhere em email emails emart embarrass embed embedded embrace emerge emergency emily emit emits emma emoji emotion emotional emphasis empire employ employee empty en enable enabled encoding encounter end ending endpoint endpoints ends enemy energy enforce enforcement engagement engine engineer engineering english enhance enjoy enormous enough",
        "ensure enter enterprise entire entirely entities entity entries entry env envelope environment environments epic episode epomaker equal equals equate equation equipment equivalent era eraser eric err error errors esc escalation escalator escape eslint especially essay essential establish established estate estee estimate estimated etc ethan ethernet ethics eugene eval evals evaluate evaluation evelyn even evening event events ever every everyone everything everywhere evidence evil exact exactly exam example examples exceed excellent except exception exceptions exchange excite excited excuse exec execute executed execution exemplary exercise exercises exhibit exim eximbank exist existing",
        "exists exit exits exo exotic exp expand expansion expect expectations expected expense expensive experience experiment expert expertise expire expired expiry explain explanation explicit explicitly explode explore expo export exports expose exposes express expression ext extend extended extends extension extensions external extra extract extracted extraction extractor extreme eye eyebrow fa fabric face facebook faces facility facing fact facto factor factors factory facts fade faff fail failed failing fails failure failures faint fair faith fake fall fallback falls false fame families family familymart famous fan fancy fanta fantastic far farm fashion fast faster fastly fat fate father fault",
        "favorite fb fc fd fe fear feather feature features february federal fee feed feedback feel feels feet fell fellow felt female fence ferrari ferry festival fetch fever few fewer ff fff ffffff fi fiber fiction fidelity field fields fierce fifa fifteen fifth fifty fight figma figure figures filco file filename filepos files fill filled fills film filter filters final finally finance financial find finding findings fine finger finish finished fira fire firefox fires firewall firm first fish fishing fist fit fitness fits five fix fixed fixes fixture fixtures flag flags flame flash flat flavor flee flesh flex flight flip float floating flood floor florence flour flow flower flows fluent fluid fly",
        "fn focus focused fog fold folder folk follow followed following follows font fonts food fool foot footer for forbid force ford foreground forest forget forgive fork form formal format formats formatting former forms formula fortune forty forum forward forwarder fossil foster found foundation foundations four fourteen fourth fps fptshop fraction frame frames framework frameworks frank free freeze freezer frequency frequent fresh freshdesk friction friday friend friendly friends frisk frog from front frontend frontmatter frost fruit fs ftp fuel fuhlen full fully fun function functional functionality functions fund funeral funny furniture further future fyi g502 gabriel gain galaxy gallery game",
        "gap gaps garage garbage garden garlic garment garp gary gas gasp gate gates gateway gather gave gay gear geforce gemini gender gene general generate generated generates generating generation generator generic generous genius genre gentile gentle genuine genuinely geography geometry george gerald gesture get gets getting gg gh ghn ghost ghtk giant gift gigabit girl girona git github githubusercontent gitlab give given gives glad gladys glance glass glasses glhf glob global globalsign gloria glory glove gloves glow go goal goals goat god godot goes going gojek gold golf gone gongcha gonna good goodbye goodluck goodmorning goodnight google gore got gotomeeting gotta govern governor gpbank gr8",
        "grab grace grade gradient gradients graduate grain grammar grand grant grape graph graphify graphifyy grasp grass grateful grave gray great green greet gregory grep grew grey greylist grid grief grin grip grocery grotesk ground group groups grow growth gs25 gtg guarantee guard guardrails guava gucci guess guest guidance guide guideline guidelines guides guilty guitar gun gust gutenberg guy habit habitat had hair hairline half hall halloween hallway hand handle handler handlers handles handling handoff hands hang hannah happen happened happens happy harbor hard hardware harm harness harold harvest has hash hasp haste hat hate have hazard hbo hdbank hdd he head headache header headers heading",
        "headings headless headline headlines health healthy hear heard heart heartattack heartbeat heat heater heather heaven heavy heekcaa heel heels height held helen helicopter hell hello helmet help helper helpers helvetica hence henry herb here hermes hero herself hesitate heuristics hex hey hi hidden hide hierarchy high higher highest highlands highlight highway hill him himself hint hip hire his history hit hm hmm hoanghamobile hobby hockey hold holder holding holds hole holiday hollow holly holy home homepage homestay homework honda honest honey honor hoodie hook hooks hope horizon horizontal horn horror horse hospital host hostel hosting hot hotel hour hours house hover however hp href",
        "htaccess html http https huawei hub hubspot hue hues huge hulu human humble humor hundred hungry hunt hurry hurt husband husk hut hyperedges hyperx hypothesis hyundai hz ice icecream icon icons id idea ideal ideapad ideas idempotency identical identified identify identity idk idle ids if ignore ignored ignoring ill illegal illustration imac image imagery images imagine imap img imho immediate immediately immigrant immune imo impact impeccable imperative implement implementation imply import important imports impose improve improvement improvements in inbox incentive inch incident include included includes including income incomplete inconsistent incorrect increase incremental indeed",
        "independent independently index indian indicate indicator indicators individual industrial industry infant infect inference inflation influence info inform information infrastructure ingredient init initial initialize inject injection injury ink inline inner innocent input inputs insect insert inset inside insight insights insist inspect inspection inspire inspiron instagram install installation installed instance instances instant instead instruction instructions instrument insurance int integer integration integrations integrity intellectual intelligence intend intended intense intent inter interaction interactions interactive interest interesting interface interfaces intermediate internal",
        "international internet interpolator interpret interrupt interval interview interviews into intro introduce introduction invalid invariants invent inventory invest investigate investment invite invocation invoice invoke involve io ios ipad iphone ipynb iqoo iredmail irl iron is island isolated isolation issue issues istio isuzu it italic itelecom item items iteration its itself ivory jack jacket jackfruit jacob jacqueline jaguar jail jam james janet janice january jason java javascript jazz jealous jeans jeff jeffrey jellyfish jennifer jerry jess jessica jest jet jewel jewelry jira joan job jobs joe john johnny join joint joke jonathan jordan jose joseph joshua journal journey joy joyce jpg",
        "js json jsx jtexpress juan judge judgment judith judy juice julia julie july jump june junior jury just justice justin kafka kakao kanit karen kasumi katana katherine kathleen kathryn keen keep keeping kef keith kelly kenneth kept kerio kernel kevin key keyboard keycdn keychron keys keyword keywords khaki kia kick kid kidney kidsplaza kienlongbank kill kimberly kimi kind kinda king kingdom kisame kiss kit kitchen kludge knee knew knife knock know knowledge known knows koi kyle l8r lab label labels labor labs lack ladder lady lake lamborghini lamp land landing landrover lands landscape lane lang language languages lap laptop large largely larger largest larry larynx laser last late",
        "latency later latest latitude laugh launch laundry laura lauren lavender law lawrence lawsuit layer layers layout layouts lazada lazy lead leader leading leads leaf league lean learn learning least leather leave leaves lecture lecturer led left leg legacy legal legion leisure lemo lemon lemonade len lend length lenovo lens leopold less lesson let letsencrypt letter lettuce level levels leverage levis lexus lg li lib liberal libraries library license licensed lie lienvietpostbank life lifecycle lift light like likely lillian lime limelight limit limitations limited limits linda line linear lines link linked linkedin links lint linux lion liquid lisa lisp list listed listen listener listing",
        "lists literal literature litespeed little live liver lives livingroom ll lmao load loaded loader loading loads loan local locale localhost locate location lock locked log logan logger logging logic logical login logitech logo logos logout logs lois lol lone lonely long longer look looking looks loona loose lori lose loship loss lost lot lotte loud louis louisvuitton lounge love lower ls lucide luck luff luggage lumber lunch lung lust luxury lychee mac macbook machine mad made madison magenta magic mail mailbox mailserver main maintain maintenance major make makes making male mall malware man manage managed management manager mandatory mango mangosteen manhwa manifest manner manual manually",
        "manufacturer many map mapping maps march margaret margin maria mariadb marilyn marine mark markdown marked marker markers market marketing marketplace marks markup maroon marriage married martha martin mary mask mass master mastery match matches matching material materials math matrix matter matters matthew mattress max maximum maxsun may maybe mazda mbbank mcp md mdaemon me meal mean meaning meaningful means meanwhile measure measured measurement measures meat mechanical mechanics mechanism media medical medicine medium meet meeting mega megan melody member members memo memory men mental mention menu mercedes mere merge merged merit mermaid mesh mess message messages messaging messenger met",
        "meta metadata metal meter method methodology methods metric metrics metro mexc michael michelle micro microsoft microwave mid middle middleware midnight miff might migrate migration migrations mild mile milk mill million millionco min mind mine mini minimal minimum ministop minor mint minute minutes miracle mirinda mirror mismatch miss missed missile missing mission mistake mistakes mitigation mitsubishi mix mixed mixue mjs mm mobifone mobile mock modal mode model models modem modern modes modest modified modify module modules mom moment moments momo monday money mongodb monitor monitoring monkey mono monorail monospace monster month monthly months mood moral more moreover morning mosque",
        "mosquito most mostly mother motion motivation motor motorbike mount mountain mounted mouse mouth move moved movement moves movie moving ms msb msi much muji multi multidomain multiple multiply murder muscle muse museum mushroom music musk must mutation muted mutual mxmaster my myself mystery myth nail naked namabank name named names nameserver naming nancy narrative narrow nars narzo nas nat natalie nathan nation native natural nav navigate navigation navy near neat necessary neck necklace need needed needs negative neglect neighbor neither neo nerve nervous nescafe nest nested nestjs net netflix network neue neutral never new newbalance newmen news newsletter newspaper newyear next ng nice",
        "nicholas nicole night nightmarket nike nine nineteen ninety ninjavan ninth nissan nitro no noah noble nobody nod node nodes noise nokia nomination non none noodle noon nope nor norma normal north nose not notable note notebook notebooks notes nothing notice notification notifications notion noto novel november np npm npx nuclear null nullable number numbered numbers numeral numeric nuphy nurse nut nuxt nvm nvme oasis object objective objectives objects obligation observability observe observed observer obtain obvious ocb occasion occupy occur ocean oceanbank october octopus odd of ofc off offense offer offers office officer official offline offset often oh oil ok okay oklch old older olive",
        "olivia olympic omen omg on onboarding once one onedrive oneplus ones onion online only onto op opacity open openclaw opencode opened opening opens opera operate operating operation operational operations opinion oppo opponent opportunities opportunity oppose ops opt optimal optimization optimize option optional options opus opuscar or ora oracle orange orbit orchestration orchestrator order orders ordinary org organ organic organization orientation origin original orm os osmo ospf ost other others otherwise ought our ours ourselves out outbox outcome outcomes outline outlined outlook output outputs outside oven over overall overcome overflow overlap overlay overlays override overrides",
        "overview owe owl owner ownership oxygen oyster pace pack package packages padding paddings page pages pagination pagoda paid pain paint painted pair pairs palace pale palette palm pamela pan panel panels panic pant pants papaya paper parade paragraph paragraphs parallel param parameter parameters params parent paris parity park parse parsing part partey partial participant particular partly partner parts party pass passage passed passenger passes passing passion passport password past pasta paste patch path pathlib paths patient patricia patrick pattern patterns paul paula pause pavilion paw pawmi paxos pay payload payment payoff paypal pdf pea peace peach peak peanut pear peasant peculiar",
        "peel peggy pen penalty pencil pending penguin pension people pepper pepsi per perceive percent perf perfect perform performance perhaps period permalink permanent permission permissions permit persistence persistent person persona personal perspective pes pet peugeot pgbank pharmacy pharynx phase phases phenomenon philip philosophy phishing phone photo photograph photographs photography photos phpmyadmin phrase phuc phyllis physical physics pi piano pick picture pie piece pig pill pillow pills pilot pin pineapple pinia pink pinned pins pinterest pioneer pip pipe pipeline pipelines pitch pitfalls pity pix pixel pixels pizza place placeholder placeholders placement places plain plan plane",
        "planet planner planning plans plant plastic plate platform platforms play player playwright please pleased pleasure plenty plesk plot pls plugin plugins plum plus plz png pnpm pocket poco poem poet poetry point pointer points pole police policy polish polite poll pollution poly ponytail pool pop pop3 popular population porco pork porsche port portfolio portion portrait pos pose position positioning positive possess possibility possible post poster postfix postgraduate postgre postgres postgresql postoffice posts pot potato potential pound pour poverty powder power pox pr practical practice practices prada praise pray pre precise precision predator predict prefer preferences prefix",
        "pregnancy premise premium preparation prepare presence present presentation preserve preset president press pressure pretend prev prevent prevention prevents preview previous price prices pricing pride priest primary prime principal principle principles print printed prints prior prioritize priority prisma prison privacy private prize pro probable probably probe problem problems probook procedural procedure procedures proceed process processes processing produce produced produces product production products profession professional professor profile profit program programming progress progressive project projects promise promo prompt prompts proof prop proper properties property proposal",
        "props prose prospect protect protection protocol prototype proud prove provide provided provider provides proxy ps psychology public publish published pull pulled pulp pulse puma pumpkin pupil purchase pure purple purpose purse push puss put puzzle pvcombank px py pytest python qa qos qrcode quad qualify quality quantity quarantine quarter queries query question questions queue quick quickly quiet quit quite quiz quota quote rabbit race rachel racial radii radio radius raid rail rain raise ralph ram rambutan ramp ran random randy range rank rapid rapidssl rare raster rat rate rates rather rating ratio rationale raw raymond razer re reach reached react reactive read readable reader reading",
        "readme readonly reads ready real realistic really realm realme rear reason reasoning rebecca rebel rebuild recall receipt receive recent recipe recognition recognize recommend recommendation recommendations recommended record recorded records recover recovery rect red redbull reddi reddit redesign redirect redis redmi reduce reduced reduction reebok refactor refactoring refer reference references refers reflect reform refresh refrigerator refund refuse regina region regions register registrar registry regression regular regulate regulatory reinforce reject rejected rel relate related relationship relationships relative relax relay release released releases relevant reliability relief rely",
        "rem remain remaining remains remark remember remind reminder remote remove removed renault render rendered renderer rendering renders renewal reno rent repair repeat repeated replace replaced replacement replaces reply repo report reported reporting reports repository represent reproduce reps republic req request requested requests require required requirement requirements requires requiring rerun rescue research reseller resemble reservation reserve reserved reset resident resist resize resolution resolve resolved resolves resort resource resources respect respond response responses responsible responsive rest restart restaurant restore restrict result results resume retain retention retire",
        "retries retry return returned returns reusable reuse reveal revenue reverse review reviewed reviewer reviews revision reward rewrite rgb rgba rhonda rhythm rice rich richard rid ride riff rifle right rights rigid ring riot rise risk risks rita rival river road roadmap roar roast robert robin robot roboto rock rocket rofl rog roger role roles roll rollback ronald root rope rosa rose ross rotation rough round roundcube rounded route router routes routine routing row roy royal rs rub rubric ruby rude rug rule ruler rules rumor run runner running runs runtime runway rural rush russell rust ryan sacombank sad safari safe safety said saigonbank sail saint salad salary sale sales",
        "salesforce salt samantha same sample samples samsung samuel sanction sand sandals sandbox sandra sandwich sanitizer sara sarah sarr sat satisfy saturated saturday sauce save saved saw sax say says scaffold scale scales scaling scan scared scarf scenario scenarios scene scenes schedule schema schemas scheme scholar scholarship school science scissors scooter scope scoped score scorecard scored scores scoring scott scratch screen screens screenshot screenshots script scripts scroll scuff sdk sea seabank seafood sean search season seat second secondary seconds secret secrets sectigo section sections sector secure security see seed seek seem seen seeyou segment segments segoe seize select",
        "selected selection selector self sell semantic semester send sendo sends senior sense sensitive sensor sent sentence sentences separate separated separately september sequence serial series serif serious serve served server servers serves service services session sessions set sets setting settings settle setup seven seventeen seventh seventy several severe severity sew sftp sh shadcn shade shader shadow shadows shake shall shallow shame shampoo shannon shape shaped shapes share shared sharing shark sharon sharp shb she sheep sheet shelf shell shelter sheriff shields shift shine ship shipped shipping ships shirley shirt shock shoe shoes shoot shop shopee shopeepay shore short shortcode",
        "shortcuts shorts shot should shoulder shout show shower showing shown shows shrimp shut shy sick side sidebar sidecar sigh sight sign signal signals signature significant signin signup silence silent silently silk silly silver similar simple sin since sing single sink sir sirui sis sister sit site sitemap situation six sixteen sixth sixty size sizes sizing skeleton ski skill skills skin skip skipped skipping skirt sky skyfi skype slack slate slave sleep slice slide slides slight slightly slim slip slippers slope slot slots slow slowly slug sm small smaller smallest smart smarthost smell smile smoke smooth smoothie smtp snail snake snap snapchat snapshot sneakers sniff snippet snow so soap",
        "soccer social society sock socket socks soda sofa soft software soil solar sold soldier solid solution solutions solve some someone something sometimes son song sonnet soon sophisticated sora sorry sort sorta sorted soul sound soundcloud soup source sources south space spaces spacing spam spambox span spare spatial spawn speak spec special specialist species specific specification specified specify specs speech speed spell spend spf sphere spider spill spin spinach spirit split spokesman spoofing sport spot spotify spread spring sprint sprite sql square squeeze squid src ssd ssh ssl sslcertificate stability stable stack stackpath staff stage staging stair staircase stairs stake stale stand",
        "standard standards star starbucks stare start started starting startpage starts startup stat state stated statement statements states static station statistics stats status stay stays std stead steady steak steal steel steelseries steep stem step stephanie stephen steps stick still sting stir stock stomach stomachache stone stop stops storage store stored stores stories storm story stove str straight strange strategic strategies strategy strawberry stream streaming street streetfood strength stress stretch strict strike string strings strip stripe stroke strong structural structure structured structures student studies studio study stuff stupid style styles stylesheet styling sub subagent",
        "subagents subdomain subheading subject submission submit subnet subscribe subscription substance substitute subtle subway succeed success successful such sudden suffer sugar suggest suicide suit suitcase suite sum summary summer summit sun sunday sunglasses supabase super supermarket supply support supported supporting supports suppose supreme sure surface surfaces surgeon surgery surprise surprised surround survey survive susan suse suspect suspense suss sustain suzuki svelte svg swap swat swear sweat sweater sweep sweet swim swine swing swipe swiss switch swum syllable symbol symptom sync syntax synthetic syrup sys system systematic systems tab table tables tablet tabs tackle tag tags tail",
        "tailwind take takecare taken takes tale talent talk tall tammy tank tap tape tar target targets tarte task tasks taste tax taxi tbh tea teach teacher teal team teams teamviewer tear tech techcombank technical technique techniques technology telegram telephone telescope tell tells temp temperature template templates temple temporary ten tenant tend tennis tension tent tenth teresa term terminal terms terrible territory terry tesla tess test tested testing tests tet text textbook texture th thai than thank thanks thankyou that the theater thecoffeehouse thegioididong their them theme themes themselves then theneoai theory therapy there therefore theresa these they thick thief thin thing things",
        "think thinking thinkpad third thirsty thirteen thirty this thomas thorax thorough those thought thousand thread threads threat three threejs threshold thresholds throat through throw throws thumb thumbnail thursday thus thx ticket tickets tidal tide tie tier tierney tiers tiff tiffany tiger tight tiki tiktok tile tiles till timber time timeline timeout timer times timestamp timing timothy tin tina tint tinted tiny tip tire tired tissue title titles tls tmp to toasts tobacco tocotoco today todo todomvc toe together toggle token tokens told tomato tomorrow ton tone tongue tonight took tool tooling toolkit tools tooltip tooth toothache toothbrush toothpaste top topic topics torino toss total",
        "touch touches tough tour toward towel tower town toy toyota tpbank tr trace track tracked tracker tracking tracy trade tradition traffic trail train training tram transaction transactions transfer transform transition transitions translate translation translucent transparent transport traps travel tray treat treatment treaty tree trello trend triage trial tribe tribunal trick trigger triggers trillion trip troop trouble troubleshooting truck true truly trunk trust truth try ts tshirt tsx ttyl tube tuesday tuition tune tunnel turkey turn turns turquoise turtle tutor twelfth twelve twenty twice twin twitch twitter two tws txt ty tyler type typed typeface typeof types typescript typical",
        "typically typography u2 uefi ugly uh ui ultimate ultraviewer umbrella unable unavailable unaware unchanged uncle uncover undefined undeliverable under undergo undergraduate underline understand understanding unexpected uniform union uniqlo unique unit united units unity universal universe university unknown unless unlike unlikely unnecessary unrelated until unused unusual up update updated updates upgrade upload upon upper uppercase upset urban urge url uryu us usage usb use used useful user username users uses using usopp usual usually utf utilities utility utils utm uv ux vacation vaccine vacuum vague valentine valid validate validated validation validator valley valuable value values van",
        "variable variables variant variants variety various varmilo vary vasco vast ve vector vegetable vehicle vein velocity vendor venture verb verbatim vercel verdict verification verified verify verona version versions versus vertical vertx very vespa vessel veteran via vib viber victim victoria victory video vietcapitalbank vietcombank vietinbank vietnamese vietnamobile viettel viettelpay viettelpost view viewport views village vinamilk vinaphone vincent vinfast vingroup vinhomes vinmart vinmec vinpearl vinschool violate violation violations violence violent violet viper virginia virtual virus visibility visible vision visit visitor visual visualization vital vite vitest vivaldi vivo vivobook",
        "vlan vnpay vnpost vocabulary vodka voice void volkswagen volume volvo vote vowel voyage vpbank vpn vps vrbank vs vue vuejs vw wage waist wait waiting wake walk wall wallet walnut wanda wander wanna want wants war ward wardrobe warehouse warm warn warning warnings was wash washingmachine wasp waste watch water waterfall watermelon wave waves way we weak wealth weapon wear weather weave web webex webhosting webmail webp website wechat wedding wednesday week weekday weekend weekly weeks weigh weight weighted weights weird welcome welfare well went were west wet wey whale what whatever whatsapp wheat wheel when where whereas whether which while whip whisk whiskey whisper white whitelist whmcs",
        "who whois whole whom whose why wide widget width widths wif wife wiki wild wildcard will william willie win wind window windows wine wing winmart winner wins wintel winter wipe wire wisdom wise wish wisp wispy with withdraw within without witness wix wjsn woff wolf woman won wonder woocommerce wood wooden wool word wordmark wordpress words work worked worker workers workflow workflows working works workspace world worried worry worse worship worth would wound wow wp wrap wrapper wrist write writer writes writing written wrong wrote wtf wuss www xanh xiaomi xl xps xs yahoo yamaha yaml yandex yard yay yeah year years yell yellow yep yes yesterday yet yeti yield yml yoga yogurt you young your",
        "yours yourself youth youtube ysl yw zachary zalo zalopay zara zealous zenbook zendesk zero zod zone zoo zoom",
    ).flatMap { it.split(' ') }
    var enR6Bad = 0
    for (w in enR6) {
        if (typeSim(w) != w) {
            enR6Bad++; println("EN-R6-BAD: $w -> ${typeSim(w)}")
        }
    }
    check("corpus Anh r6 go that giu nguyen (${enR6.size} tu, bad=$enR6Bad)",
        enR6Bad == 0)
    for (w in listOf("Paste","Cursor","Basis","Cisco","Asus","Wix",
        "Suse","Bosch","Corsair","Pes","Census","Oasis","Haste",
        "Chaste","PASTE","CURSOR","BASIS","CISCO","ASUS","WIX",
        "SUSE","BOSCH","CORSAIR","PES","CENSUS","OASIS","HASTE",
        "CHASTE","cursors","Cursors")) {
        eq("EN r6 hoa go that $w", typeSim(w), w)
    }
    val homographR6 = mapOf(
        "axis" to "ái", "chef" to "chè", "lawn" to "lăn",
        "caps" to "cáp", "bars" to "bá", "deps" to "dép",
        "loops" to "lốp", "vans" to "ván", "owns" to "ớn",
        "sans" to "sán", "def" to "dè", "var" to "vả",
        "vars" to "vá", "ref" to "rè", "refs" to "ré",
        "res" to "ré", "buf" to "bù", "uri" to "ủi",
        "cos" to "có", "lee" to "lê", "maxus" to "máu",
        "eso" to "éo", "mari" to "mải", "char" to "chả",
        "dd" to "đ", "ee" to "ê",
    )
    for ((raw, want) in homographR6) {
        eq("homograph r6 $raw", TelexEngine.compose(raw), want)
    }


    // Vong sua 7 (audit r6): thirst/mercy/casino/basil/murmur/
    // basin/mason/maximize + ho z corazon/arizona/marzipan/
    // hertz/berzerk/narzo/isuzu vao tu dien 5816; va lop z go that
    // (buffer do + z la tien to tu Anh thi z la chu thuong).
    // Corpus tren + duoi deu go that tung phim qua typeSim.
    val enR7 = listOf(
        "horizon horizons maximize maximized maximizes maximizing minimize minimized organize organized recognize",
        "recognized freeze freezes freezing breeze breezes size sizes prize prizes lazy crazy amazing azalea corazon",
        "arizona marzipan tarzan orzo ersatz berzerk scherzo intermezzo mezzo pizza jazz buzz quiz waltz blitz spritz",
        "chintz kibitz pizazz dozen citizen magazine frozen realize apologize azure seize seizure seized seizures",
        "optimize optimized customize customized authorize authorized unauthorized summarize summarized categorize",
        "categorized characterize characterized emphasize emphasized memorize memorized hospitalize normalize",
        "normalized prioritize prioritized specialize specialized stabilize stabilized utilize utilized analyze",
        "analyzed paralyze centralize decentralize formalize generalize harmonize immobilize immunize industrialize",
        "localize materialize modernize monopolize neutralize personalize popularize privatize publicize randomize",
        "rationalize reorganize revolutionize sanitize scandalize scrutinize serialize socialize standardize symbolize",
        "synchronize systematize terrorize theorize traumatize urbanize vandalize vaporize visualize vocalize",
        "westernize zebra zero zone zoo zoom zip zap zigzag zodiac zombie zealous zenith zephyr gauze bronze chosen",
        "blazer blazers daze dazed dazzle dazzling dizzy drizzle drizzling fizzle frazzle frizzle grizzle guzzle muzzle",
        "nuzzle puzzle puzzling sizzle sizzling swizzle bazooka bazaar bizarre blizzard buzzard buzzing chimpanzee",
        "gazelle gazette gizzard hazard hazardous jazzed jazzy lizard lizards lozenge mozzarella plaza plazas pretzel",
        "pretzels snooze snoozing wheeze wheezing hazy cozy dozy snoozy woozy boozy breezy cheesy easy greasy queasy",
        "sleazy wheezy amaze amazed amazement blaze blazed craze crazed faze fazed gaze gazed gazer glazier glaze",
        "glazed graze grazed haze hazed laze lazed maze mazed raze razed sized sizer prized squeeze squeezed squeezing",
        "hertz thirst thirsts mercy mercies casino casinos basil basils murmur murmurs basin basins mason masons",
        "corazons marzipans berzerks narzo isuzu",
    ).flatMap { it.split(' ') }
    var enR7Bad = 0
    for (w in enR7) {
        if (typeSim(w) != w) {
            enR7Bad++; println("EN-R7-BAD: $w -> ${typeSim(w)}")
        }
    }
    check("corpus Anh r7 go that giu nguyen (${enR7.size} tu, bad=$enR7Bad)",
        enR7Bad == 0)
    for (w in listOf("Thirst","Mercy","Casino","Basil","Murmur",
        "Basin","Mason","Maximize","Horizon","Corazon","Arizona",
        "Marzipan","Hertz","Berzerk","THIRST","MERCY","CASINO",
        "BASIL","MURMUR","BASIN","MASON","MAXIMIZE","HORIZON",
        "CORAZON","ARIZONA","MARZIPAN","HERTZ","BERZERK")) {
        eq("EN r7 hoa go that $w", typeSim(w), w)
    }
    for (sentence in listOf(
        "the horizon looks clear today", "have mercy on us",
        "the casino is near the hotel",
        "add basil and garlic to the soup",
        "maximize the window", "quench your thirst",
        "the mason and the basin", "a murmur of mercy",
    )) {
        val got = sentence.split(" ").joinToString(" ") { typeSim(it) }
        eq("cau r7 go that $sentence", got, sentence)
    }
    // z go dau Viet giu nguyen; z chu Anh giu nguyen.
    eq("z casz", typeSim("casz"), "ca")
    eq("z cansz", typeSim("cansz"), "can")
    eq("z chusiz", typeSim("chusiz"), "chui")
    eq("z casfz", typeSim("casfz"), "ca")
    eq("z hasz", typeSim("hasz"), "hasz")
    eq("z excellentz", typeSim("excellentz"), "excellentz")
    eq("z hori null (tien to horizon)",
        TelexEngine.removeTone("hori"), null)
    eq("z maximi null (tien to maximize)",
        TelexEngine.removeTone("maximi"), null)
    eq("z casf van go dau", TelexEngine.removeTone("casf"), "ca")


    println("Harness: $pass pass, $fail fail")
    if (fail > 0) kotlin.system.exitProcess(1)
}
