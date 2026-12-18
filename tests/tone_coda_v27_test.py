# -*- coding: utf-8 -*-
"""
Corpus hồi quy v2.7: dấu thanh + phụ âm cuối, cả hai thứ tự gõ.

Lỗi user test máy thật v2.6: gõ "phis" ra "phí", gõ thêm "m"
thành "phism" thay vì "phím" — dấu mất, chữ s hiện lại. Nguyên
nhân: lớp nhận diện tiếng Anh coi "phism" là gốc "ph" + hậu tố
"-ism" (ph/th/ch/kh/tr/gh/ng nằm trong từ điển dạng viết tắt
đứng riêng). Họ lỗi: mọi phụ âm đầu đôi + i + s + m/t
(thism=thím, chism=chím, phist=phít...). Sửa gốc ở
TelexEngine.isEnglishBase: gốc phái sinh Anh phải có nguyên âm.

Corpus sinh toàn bộ tổ hợp: mọi phụ âm đầu (kể cả gi/qu/dd) x
cụm nguyên âm nhận phụ âm cuối (a ă â e ê i o ô ơ u ư y, ia/ie,
ua/ue/uô, yê, ươ/ưa, uê/uô đệm u, uyê) x 5 dấu s/f/r/x/j x phụ
âm cuối c/ch/m/n/nh/ng/p/t x 2 thứ tự (dấu trước/sau phụ âm
cuối), cộng cụm mở kết thúc âm lướt (ai/ao/au/ay/eo/oi/ui/iu/
oa/oe/uy, âu/ây/êu/iêu/yêu, uôi/oai/oay/uay/uây, ươi/uôi/ưa/
ia/ua/ưu/ơi/ưi/ươu) với dấu trước/sau chữ lướt cuối. Kỳ vọng
render thuần replay (bỏ qua lớp tiếng Anh) — corpus này khóa
đúng lớp ghi đè tiếng Anh từng gây lỗi, không tự chứng minh
luật đặt dấu (luật đó khóa bằng danh sách từ cứng bên dưới +
telex_test.py).

Ngoại lệ Anh thắng (khóa tường minh): dạng thô trùng từ tiếng
Anh thật trong từ điển/hậu tố phái sinh (chest/cost/list/chasm/
bats/chats/kings...) giữ nguyên văn theo thiết kế từ điển Anh
v2.5; thứ tự gõ còn lại của cùng âm tiết vẫn ra tiếng Việt
(chets=chét, cots=cót, bast=bát) — test khẳng định cả hai.
Thêm ngoại lệ mới vào danh sách dưới đây là quyết định có ý
thức, không phải sửa test cho xanh.

Chạy: python3 tests/tone_coda_v27_test.py
"""
import itertools
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import telex_test as tt  # noqa: E402
from telex_test import KeyboardSim, compose  # noqa: E402

passed = failed = 0
failures = []


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        if len(failures) < 40:
            failures.append(name)


def pure_render(raw):
    """Render replay thuần, bỏ qua lớp nhận diện tiếng Anh."""
    st = tt._replay(raw)
    if st.literal is not None:
        return st.literal
    cluster = st.vowel if st.cluster_cancelled else tt._apply_tone(
        tt._apply_vowel_marks(
            tt._eff_cluster(st), st.tone != 0 or bool(st.coda)),
        st.tone)
    return tt._eff_onset(st) + cluster + st.coda + st.suffix


ONSETS = ["", "b", "c", "ch", "d", "dd", "g", "gh", "gi", "h",
          "k", "kh", "l", "m", "n", "ng", "ngh", "nh", "p", "ph",
          "qu", "r", "s", "t", "th", "tr", "v", "x"]
CODA_CLUSTERS = ["a", "aw", "aa", "e", "ee", "i", "o", "oo",
                 "ow", "u", "uw", "y", "ia", "ie", "ua", "ue",
                 "uo", "ye", "uow", "uwa", "uee", "uoo", "uye",
                 "uyee"]
CODAS = ["c", "ch", "m", "n", "nh", "ng", "p", "t"]
OPEN_CLUSTERS = ["ai", "ao", "au", "ay", "eo", "oi", "ui", "iu",
                 "oa", "oe", "uy", "aau", "aay", "eeu", "ieu",
                 "yeu", "uoi", "oai", "oay", "uay", "uaay",
                 "uoiw", "uooi", "uwa", "ia", "ua", "uwu", "owi",
                 "uwi", "uowu"]

# Dạng thô trùng tiếng Anh thật: Anh thắng ở thứ tự này.
ENGLISH_WINS_CODA = set((
    "acf arc arch arm arp art asp barn bats best bets bings bingx bits "
    "born bosch burn buts buyest cart cert chart chasm chats "
    "chest chips church churn coms cons corn cost cups dart "
    "desc diets dirt dist docs docx dots dust erp esc exp "
    "ext gaps garp gasp gets ghost gift gits gots guest guns gust guyest "
    "hangs harm hasp hats hims horn host hurt ips isp its kings "
    "kits laps last left lens lets lift lips lisp list lost lots lungs lust "
    "maps march mens mexc moms most muchs must nats nest nets next "
    "nginx norm nots nuts nuxt ofc ops orm ost part past pest pets "
    "pings pins pops porch port post pots puts quart quiets quits raft rams "
    "rans reps rest richs rings runs rust saps sats "
    "sems sets sings sins socs soft songs sort suchs suns taps "
    "term test text thans thats theft thems thens things thins thorn tins "
    "tips torch torn tort traps trims trips trust tryest "
    "tuft turn urn utf vast vats yeps yets "
).split())
ENGLISH_WINS_OPEN = set((
    "air bays bias bose bury busy buys chair chaos choji chose core days dias "
    "doary does dose exo gary goary goes gore guys hair hero hose huary "
    "lisa loaf lois lori lose mary more muji noary nose ora ore "
    "pair pays pore pose quora roar roary rosa rose ruary says seos "
    "soar soary soas sofa sora sore taxi those toary toes tore trays "
    "vary vuary "
).split())

# --- Corpus sinh: dấu + phụ âm cuối, cả hai thứ tự ---
for onset, cluster, tone, coda in itertools.product(
        ONSETS, CODA_CLUSTERS, "sfrxj", CODAS):
    if onset == "gi" and cluster.startswith("i"):
        continue  # gi đã chứa âm đệm i; giê gõ giee (gi+ee)
    expected = pure_render(onset + cluster + tone + coda)
    for raw in (onset + cluster + tone + coda,
                onset + cluster + coda + tone):
        if raw in ENGLISH_WINS_CODA:
            check(f"Anh thắng {raw} giữ nguyên, thứ tự kia ra "
                  f"{expected}",
                  compose(raw) == raw)
        else:
            check(f"{raw} -> {expected}",
                  compose(raw) == expected)

# --- Corpus sinh: cụm mở, dấu trước/sau chữ lướt cuối ---
for onset, cluster, tone in itertools.product(
        ONSETS, OPEN_CLUSTERS, "sfrxj"):
    if onset == "gi" and cluster.startswith("i"):
        continue  # như trên: gi+i... không phải âm tiết
    if onset == "g" and cluster == "ieu":
        continue  # g+ieu bị đọc gi+eu, không phải âm tiết iêu
    expected = pure_render(onset + cluster + tone)
    for raw in (onset + cluster + tone,
                onset + cluster[:-1] + tone + cluster[-1]):
        if raw in ENGLISH_WINS_OPEN:
            check(f"Anh thắng {raw} giữ nguyên", compose(raw) == raw)
        else:
            check(f"{raw} -> {expected}",
                  compose(raw) == expected)

# --- Corpus âm tiết mở mũ/móc + dấu (audit cuối v2.9, khóa
# tiếng Việt v3.3) --- Lỗi soos ra soos: lớp Anh suy gốc ngắn
# so + -es thắng âm tiết mở oo + dấu. Corpus: mọi phụ âm đầu
# (kể cả f/j ngoại lai, gi/qu/dd) x aa/ee/oo/aw/ow/uw (+ đệm
# uee/uoo) x 5 dấu, không phụ âm cuối. v3.3 user chốt ưu tiên
# tiếng Việt: homograph Anh trực tiếp trong từ điển thuộc họ
# này (beef=bề/door=dổ/bees=bế/fees=fế/laws=lắ/rows=rớ/aws=ắ)
# cũng khóa Việt, không còn ngoại lệ Anh trực tiếp.
ENGLISH_WINS_OPEN_MODIFIED = set()
MODIFIED_ONSETS = ONSETS + ["f", "j"]
for onset, cluster, tone in itertools.product(
        MODIFIED_ONSETS,
        ["aa", "ee", "oo", "aw", "ow", "uw", "uee", "uoo"],
        "sfrxj"):
    raw = onset + cluster + tone
    expected = pure_render(raw)
    if raw in ENGLISH_WINS_OPEN_MODIFIED:
        check(f"Anh trực tiếp thắng {raw} giữ nguyên",
              compose(raw) == raw)
    else:
        check(f"âm tiết mở {raw} -> {expected}",
              compose(raw) == expected)
for raw, expected in [
        ("soos", "số"), ("saas", "sấ"), ("sees", "sế"),
        ("saws", "sắ"), ("foos", "fố"), ("roos", "rố"),
        ("jooj", "jộ"), ("caas", "cấ"), ("maas", "mấ"),
        ("coos", "cố"), ("choos", "chố"), ("soof", "sồ"),
        ("Soos", "Số"), ("SOOS", "SỐ")]:
    check(f"audit {raw} -> {expected}", compose(raw) == expected)
# Anh thật/cấu trúc/kéo dài không bị họ này ăn chữ; homograph
# mũ/móc+dấu khóa Việt v3.3, viết tắt hoa giữ Anh.
for word in ("java", "json", "just", "jira", "jason",
             "casa", "sara", "test", "chest", "songs", "online",
             "has", "is", "asap", "exec", "reset", "cheese",
             "was", "win", "keep", "down", "soon", "tree", "see",
             "law", "DDoS", "DDOS", "AWS", "BEEF", "DOOR"):
    check(f"Anh giữ nguyên {word}", compose(word) == word)
for raw, expected in [("beef", "bề"), ("door", "dổ"),
                      ("bees", "bế"), ("fees", "fế"),
                      ("laws", "lắ"), ("rows", "rớ"),
                      ("aws", "ắ"), ("Aws", "Ắ"),
                      ("rooms", "rốm"), ("keeps", "kếp"),
                      ("downs", "dớn"), ("ddos", "đó")]:
    check(f"khóa Việt {raw} -> {expected}",
          compose(raw) == expected)
check("kéo dài casaa -> cáaa", compose("casaa") == "cáaa")
check("kéo dài meooof -> mèooo", compose("meooof") == "mèooo")
# Re-audit cuối v2.9: mays=máy (may+s), trais=trái
# (trai->tray+s), vias=vía (via+s) — Việt cực thường thắng
# phái sinh Anh; corpus cụm mở ở trên đã khóa cả 3 (gỡ khỏi
# ENGLISH_WINS_OPEN). chaos=cháo/hair=hải/chair=chải/vary=vảy
# giữ Anh vì từ Anh cũng thường; days/pays/says/bays/jays
# cách đọc Việt vô nghĩa/hiếm nên giữ Anh.
for raw, expected in [
        ("mays", "máy"), ("Mays", "Máy"), ("MAYS", "MÁY"),
        ("masy", "máy"), ("trais", "trái"), ("Trais", "Trái"),
        ("vias", "vía"), ("Vias", "Vía"),
        ("may", "may"), ("mary", "mary"), ("marys", "marys"),
        ("via", "via"), ("trai", "trai"),
        ("days", "days"), ("pays", "pays"), ("says", "says"),
        ("bays", "bays"), ("jays", "jays"),
        ("chaos", "chaos"), ("hair", "hair"),
        ("chair", "chair"), ("vary", "vary")]:
    check(f"re-audit {raw} -> {expected}",
          compose(raw) == expected)
check("remove_tone mays -> may", tt.remove_tone("mays") == "may")
check("backspace mays -> mas (má)",
      tt.backspace("mays") == "mas"
      and compose(tt.backspace("mays")) == "má")
check("backspace soos xóa ký tự ố -> s",
      compose(tt.backspace("soos")) == "s")
check("remove_tone soos -> soo", tt.remove_tone("soos") == "soo")

# --- Từ cứng bắt buộc (kỳ vọng viết tay, cả hai thứ tự) ---
HARD_WORDS = [
    ("phism", "phím"), ("phims", "phím"),
    ("tasm", "tám"), ("tams", "tám"),
    ("casm", "cám"), ("cams", "cám"),
    ("nawsng", "nắng"), ("nawngs", "nắng"),
    ("hojc", "học"), ("hocj", "học"),
    ("ddejp", "đẹp"), ("ddepj", "đẹp"),
    ("muoosn", "muốn"), ("muoons", "muốn"),
    ("luoon", "luôn"),
    ("thuees", "thuế"), ("thuees", "thuế"),
    ("luwu", "lưu"), ("huwux", "hữu"),
    ("chusi", "chúi"), ("chuis", "chúi"),
    ("vuowfn", "vườn"), ("vuownf", "vườn"),
    # Họ -ism/-ist phụ âm đầu đôi (lỗi gốc v2.6)
    ("thism", "thím"), ("chism", "chím"), ("khism", "khím"),
    ("ghism", "ghím"), ("ngism", "ngím"), ("trism", "trím"),
    ("phist", "phít"), ("thist", "thít"), ("chist", "chít"),
    ("ngist", "ngít"), ("quist", "quít"), ("ddist", "đít"),
    ("Phism", "Phím"), ("PHISM", "PHÍM"),
]
for raw, expected in HARD_WORDS:
    check(f"cứng {raw} -> {expected}", compose(raw) == expected)

# Chuỗi phím thật của user: phis rồi thêm m, dấu không được mất
# ở bất kỳ phím nào; backspace/z/hoa đi cùng đường.
kb = KeyboardSim()
steps = [kb.press(ch) for ch in "phism"]
check(f"gõ thật phis+m từng phím {steps}",
      steps == ["p", "ph", "phi", "phí", "phím"])
check("backspace phism -> phí",
      compose(tt.backspace("phism")) == "phí")
check("remove_tone phism -> phim",
      tt.remove_tone("phism") == "phim")
kb = KeyboardSim()
for ch in "phismz":
    last = kb.press(ch)
check("gõ thật phism+z -> phim", last == "phim")

# Tiếng Anh thật không bị ăn chữ bởi sửa v2.7: hậu tố -ism/-ist
# gốc có nguyên âm, từ điển trực tiếp, viết tắt đứng riêng.
for word in ("tourism", "criticism", "mechanism", "realism",
             "idealism", "artist", "dentist", "tourist",
             "scientist", "schism", "chest", "cost", "list",
             "chasm", "bats", "chats", "kings", "ph", "th", "ch"):
    check(f"Anh giữ nguyên {word}", compose(word) == word)
# Thứ tự còn lại của ngoại lệ Anh thắng vẫn ra tiếng Việt.
for raw, expected in [("chets", "chét"), ("cots", "cót"),
                      ("lits", "lít"),
                      ("bast", "bát"), ("chast", "chát"),
                      ("kisng", "kíng")]:
    check(f"thứ tự kia {raw} -> {expected}",
          compose(raw) == expected)

print(f"tone_coda_v27: {passed}/{passed + failed} pass, "
      f"{failed} fail")
for name in failures:
    print("FAIL:", name)
raise SystemExit(1 if failed else 0)
