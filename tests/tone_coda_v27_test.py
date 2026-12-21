# -*- coding: utf-8 -*-
"""
Corpus hồi quy v2.7: dấu thanh + phụ âm cuối, cả hai thứ tự gõ.

Lỗi user test máy thật v2.6: gõ "phis" ra "phí", gõ thêm "m"
thành "phism" thay vì "phím" — dấu mất, chữ s hiện lại. Nguyên
nhân: lớp nhận diện tiếng Anh cũ coi "phism" là gốc "ph" + hậu
tố "-ism". Họ lỗi: mọi phụ âm đầu đôi + i + s + m/t
(thism=thím, chism=chím, phist=phít...). Từ 18/12/2026 bỏ hẳn
từ điển Anh (chỉ tiếng Việt) nên họ này đúng theo cấu trúc.

Corpus sinh toàn bộ tổ hợp: mọi phụ âm đầu (kể cả gi/qu/dd) x
cụm nguyên âm nhận phụ âm cuối (a ă â e ê i o ô ơ u ư y, ia/ie,
ua/ue/uô, yê, ươ/ưa, uê/uô đệm u, uyê) x 5 dấu s/f/r/x/j x phụ
âm cuối c/ch/m/n/nh/ng/p/t x 2 thứ tự (dấu trước/sau phụ âm
cuối), cộng cụm mở kết thúc âm lướt (ai/ao/au/ay/eo/oi/ui/iu/
oa/oe/uy, âu/ây/êu/iêu/yêu, uôi/oai/oay/uay/uây, ươi/uôi/ưa/
ia/ua/ưu/ơi/ưi/ươu) với dấu trước/sau chữ lướt cuối. Kỳ vọng
render thuần replay — corpus này khóa quy tắc chỉ tiếng Việt:
mọi tổ hợp, kể cả dạng thô trùng từ Anh thật (chest/cost/list/
chasm/bats/chats/kings, chaos/hair/days...), đều ra tiếng Việt
cả hai thứ tự gõ, không ngoại lệ Anh thắng nào còn lại.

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
    """Render replay thuần (kỳ vọng quy tắc chỉ tiếng Việt)."""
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
# v4.8: ia/ua/uwa la cum mo (khong dong coda, xem
# OPEN_CLUSTERS duoi), bo khoi cum nhan phu am cuoi.
CODA_CLUSTERS = ["a", "aw", "aa", "e", "ee", "i", "o", "oo",
                 "ow", "u", "uw", "y", "ie", "ue",
                 "uo", "ye", "uow", "uee", "uoo", "uye",
                 "uyee"]
CODAS = ["c", "ch", "m", "n", "nh", "ng", "p", "t"]
OPEN_CLUSTERS = ["ai", "ao", "au", "ay", "eo", "oi", "ui", "iu",
                 "oa", "oe", "uy", "aau", "aay", "eeu", "ieu",
                 "yeu", "uoi", "oai", "oay", "uay", "uaay",
                 "uoiw", "uooi", "uwa", "ia", "ua", "uwu", "owi",
                 "uwi", "uowu"]

# Không còn ngoại lệ Anh thắng: dạng thô trùng tiếng Anh thật
# (chest/cost/chaos/hair/days...) cũng ra tiếng Việt cả hai thứ
# tự. Hai tập rỗng giữ để cấu trúc corpus không đổi.
ENGLISH_WINS_CODA = set()
ENGLISH_WINS_OPEN = set()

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

# --- Corpus âm tiết mở mũ/móc + dấu --- Mọi phụ âm đầu (kể cả
# f/j ngoại lai, gi/qu/dd) x aa/ee/oo/aw/ow/uw (+ đệm uee/uoo)
# x 5 dấu, không phụ âm cuối: tất cả ra tiếng Việt (beef=bề,
# door=dổ, aws=ắ), không ngoại lệ Anh.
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
# Cấu trúc lạ literal; homograph Telex hợp lệ ra tiếng Việt
# mọi kiểu hoa.
for word in ("java", "json", "just", "jira", "jason",
             "case", "cafe", "online"):
    check(f"cấu trúc literal {word}", compose(word) == word)
for raw, expected in [("test", "tét"), ("chest", "chét"),
                      ("songs", "sóng"), ("has", "há"),
                      ("is", "í"), ("asap", "ấp"),
                      ("exec", "ễc"), ("reset", "rết"),
                      ("cheese", "chếe"), ("was", "ứa"),
                      ("win", "win"), ("keep", "kêp"),
                      ("down", "dơn"), ("soon", "sôn"),
                      ("tree", "trê"), ("see", "sê"),
                      ("law", "lă"), ("DDoS", "Đó"),
                      ("DDOS", "ĐÓ"), ("AWS", "Ắ"),
                      ("BEEF", "BỀ"), ("DOOR", "DỔ")]:
    check(f"Việt {raw} -> {expected}", compose(raw) == expected)
for raw, expected in [("beef", "bề"), ("door", "dổ"),
                      ("bees", "bế"), ("fees", "fế"),
                      ("laws", "lắ"), ("rows", "rớ"),
                      ("aws", "ắ"), ("Aws", "Ắ"),
                      ("rooms", "rốm"), ("keeps", "kếp"),
                      ("downs", "dớn"), ("ddos", "đó")]:
    check(f"Việt {raw} -> {expected}",
          compose(raw) == expected)
check("kéo dài casaa -> cáaa", compose("casaa") == "cáaa")
check("kéo dài meooof -> mèooo", compose("meooof") == "mèooo")
# mays=máy/trais=trái/vias=vía và chaos=cháo/hair=hải/
# chair=chải/vary=vảy/days=dáy/pays=páy/says=sáy/bays=báy
# cùng quy tắc chung; may/via/trai không dấu nguyên văn,
# jays literal cấu trúc j.
for raw, expected in [
        ("mays", "máy"), ("Mays", "Máy"), ("MAYS", "MÁY"),
        ("masy", "máy"), ("trais", "trái"), ("Trais", "Trái"),
        ("vias", "vía"), ("Vias", "Vía"),
        ("may", "may"), ("mary", "mảy"), ("marys", "máy"),
        ("via", "via"), ("trai", "trai"),
        ("days", "dáy"), ("pays", "páy"), ("says", "sáy"),
        ("bays", "báy"), ("jays", "jays"),
        ("chaos", "cháo"), ("hair", "hải"),
        ("chair", "chải"), ("vary", "vảy")]:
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

# Token cấu trúc lạ (-ism/-ist dài, viết tắt đứng riêng) literal
# nguyên văn; homograph ngắn ra tiếng Việt cả hai thứ tự.
for word in ("tourism", "criticism", "mechanism", "realism",
             "idealism", "artist", "dentist", "tourist",
             "scientist", "schism", "ph", "th", "ch"):
    check(f"cấu trúc literal {word}", compose(word) == word)
for raw, expected in [("chest", "chét"), ("cost", "cót"),
                      ("list", "lít"), ("chasm", "chám"),
                      ("bats", "bát"), ("chats", "chát"),
                      ("kings", "kíng")]:
    check(f"Việt {raw} -> {expected}", compose(raw) == expected)
# Thứ tự gõ còn lại của cùng âm tiết cũng ra tiếng Việt.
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
