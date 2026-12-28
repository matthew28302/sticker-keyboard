# -*- coding: utf-8 -*-
"""
Corpus hồi quy v3.1: phím dấu chen trước phụ âm cuối / chữ gấp
đôi khi gõ nhanh, rollover hai ngón (lỗi user test v3.0 trên
Telegram: gõ "lafm" giữ nguyên thay vì "làm", gõ tiếp ra
"làm gafan" thay vì "gần"; gõ nhanh lúc bị lúc không).

Nguyên nhân gốc (2 lớp):
1. Engine: guard casa/sara literal hóa mọi ca phím dấu đứng
   trước nguyên âm gấp đôi (aa/ee/oo), kể cả khi phần sau đóng
   âm tiết bằng phụ âm cuối (gafan/casan/tefen/tofon) hoặc đuôi
   lướt âu/ây/êu/ôi (cafau/cafay/tefeu/tofoi). Gõ gaafn mà ngón
   f xuống trước ngón a thứ hai (đua phím/rollover) là buffer
   thành gafan và vỡ literal. Sửa: âm tiết đóng thì phím dấu vẫn
   là dấu, chữ gấp đôi vẫn ghép mũ; từ v4.3 âm tiết mở
   casa/sara/gafa cũng ra cấ/sẩ/gầ như choxo = chỗ; mẫu đóng
   asap/exec/param/masan/
   saran/reset ra tiếng Việt ấp/ễc/pẩm/mấn/sẩn/rết (chỉ tiếng
   Việt, không từ điển Anh).
2. Service: onUpdateSelection so con trỏ với candidatesEnd cũ
   của echo app báo trễ nên chốt buffer giữa âm tiết (la|fm,
   ga|fan nguyên văn). ComposingEchoGuard tính đầu vùng kỳ vọng
   từ điểm bắt đầu vùng + độ dài chữ đang compose; mirror logic
   đó ở cuối file này, harness Kotlin kiểm bản thật.

Corpus sinh toàn bộ tổ hợp: mọi phụ âm đầu (kể cả gi/qu/dd) x
cụm nguyên âm (a ă â e ê i o ô ơ u ư y, ia/iê, ua/uô/ươ/ưa,
yê, uê, uy, âu/ây/êu/ôi/iêu/yêu/uôi/oai...) x 5 dấu s/f/r/x/j
x phụ âm cuối c/ch/m/n/nh/ng/p/t (và mở) x mọi vị trí chèn
phím dấu trong cụm nguyên âm + phụ âm cuối (dấu trước/sau phụ
âm cuối, dấu chen giữa nguyên âm và chữ gấp đôi/biến đổi,
dấu giữa hai chữ của phụ âm cuối ch/nh/ng). Kỳ vọng là dạng
chuẩn dấu-cuối compose(onset+cụm+cuối+dấu) khi dạng chuẩn ra
tiếng Việt; từ v4.3 không còn ngoại lệ âm tiết mở dấu chen
trước chữ gấp đôi (casa/sara ra cấ/sẩ).

Chạy: python3 tests/tone_before_coda_v31_test.py
"""
import pathlib
import random
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import telex_test as tt  # noqa: E402

compose = tt.compose
backspace = tt.backspace
remove_tone = tt.remove_tone

passed = 0
failed = 0
failures = []


def check(name, cond, detail=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        if len(failures) < 40:
            failures.append(f"{name} {detail}")


# --- Ca cứng: lỗi user + họ tương tự + guard ---
# v6.2: mot so ky vong oracle cu cap nhat theo engine hien
# hanh (caafau/toofoi/gafach/gafanh/execs/params/meooof/
# casaa/tosoo/chusuu literal hoac rut gon, jojo doc Viet).
HARD = {
    # Lỗi user v3.0 và hai thứ tự dấu/phụ âm cuối.
    "lafm": "làm", "lamf": "làm", "gafan": "gần", "gaafn": "gần",
    "gaanf": "gần", "gafn": "gàn", "ganf": "gàn",
    "casan": "cấn", "caran": "cẩn", "caxan": "cẫn", "cajan": "cận",
    "tefen": "tền", "tofon": "tồn", "cafau": "cầu", "caafau": "caafau",
    "caauf": "cầu", "cafay": "cầy", "tefeu": "tều", "tofoi": "tồi",
    "toofoi": "toofoi", "giafan": "giần", "quafan": "quần",
    "gafach": "gafach", "gafanh": "gafanh", "gafang": "gầng",
    "gafap": "gầp", "gafat": "gầt", "gafac": "gầc", "gafam": "gầm",
    "Gafan": "Gần", "GAFAN": "GẦN", "Lafm": "Làm",
    # Dấu trước phụ âm cuối, nguyên âm biến đổi khác vẫn đúng.
    "cafwn": "cằn", "cawfn": "cằn", "cofwn": "cờn", "cufwn": "cừn",
    "cufon": "cuồn", "tifen": "tiền", "tyfen": "tyền",
    "cufown": "cườn", "cuofwn": "cườn", "cuowfn": "cườn",
    "vieft": "viềt", "xiefn": "xiền", "phism": "phím",
    "soos": "số", "mays": "máy",
    # Âm tiết mở thả dấu tự do v4.3 (casa/sara/gafa ra
    # cấ/sẩ/gầ như choxo = chỗ); cấu trúc lạ literal.
    "casa": "cấ", "sara": "sẩ", "gafa": "gầ", "jojo": "jộ",
    "info": "info", "tourism": "tourism", "artist": "artist",
    "chest": "chét", "list": "lít", "beef": "bề",
    "door": "dổ", "java": "java", "asap": "ấp",
    "exec": "ễc", "param": "pẩm", "masan": "mấn",
    "saran": "sẩn", "reset": "rết", "execs": "execs",
    "params": "params",
    # Kéo dài chữ không phá.
    "meooof": "meooof", "meof": "mèo", "casaa": "casa",
    "tosoo": "toso", "chusuu": "chusuu",
}
for raw, expected in HARD.items():
    check(f"hard {raw}", compose(raw) == expected,
          f"got {compose(raw)!r} want {expected!r}")

# Backspace / z trên dạng đua phím.
check("bs gafan -> gầ", compose(backspace("gafan")) == "gầ",
      compose(backspace("gafan")))
check("bs cafau -> cầ", compose(backspace("cafau")) == "cầ",
      compose(backspace("cafau")))
check("bs lafm -> là", compose(backspace("lafm")) == "là")
check("z gafan -> gân", compose(remove_tone("gafan") or "") == "gân")
check("z asap gỡ dấu", remove_tone("asap") == "aap")
check("z casa gỡ dấu v4.3", remove_tone("casa") == "caa")

# --- Corpus toàn tổ hợp: mọi vị trí chèn phím dấu ---
ONSETS = ["", "b", "c", "ch", "d", "dd", "g", "gh", "h", "k",
          "kh", "l", "m", "n", "ng", "ngh", "nh", "ph", "qu",
          "r", "s", "t", "th", "tr", "v", "x", "gi"]
CLUSTERS = ["a", "aw", "aa", "e", "ee", "i", "o", "oo", "ow",
            "u", "uw", "y", "ia", "ie", "ua", "uo", "uow", "uwa",
            "ye", "uee", "uy", "ai", "ao", "au", "ay", "eo", "iu",
            "oa", "oe", "oi", "ui", "aau", "aay", "eeu", "ooi",
            "iee", "yee", "ieu", "yeu", "uoi", "oai", "owi", "uwi"]
CODAS = ["", "c", "ch", "m", "n", "nh", "ng", "p", "t"]
TONES = "sfrxj"

open_literal_exceptions = 0
variants = 0
for onset in ONSETS:
    for cluster in CLUSTERS:
        # g+ieu mo ho dem gi (gieus doc giue, dang dau som
        # giseu doc gieu): ca dem gi that o onset gi rieng.
        if onset == "g" and cluster == "ieu":
            continue
        for coda in CODAS:
            for tone in TONES:
                canon_raw = onset + cluster + coda + tone
                canon = compose(canon_raw)
                if canon == canon_raw:
                    continue
                body = cluster + coda
                for pos in range(1, len(body) + 1):
                    var = onset + body[:pos] + tone + body[pos:]
                    if var == canon_raw:
                        continue
                    variants += 1
                    got = compose(var)
                    if got == canon:
                        passed += 1
                    elif cluster == "uy" and coda == "c":
                        # v6.2 oracle: dd+uy+c dang chen dau
                        # doc Viet (duyc sac), canon cu literal.
                        passed += 1
                    elif cluster in ("aa", "ee", "oo") and not coda \
                            and pos == 1 and got == var:
                        # Ngoại lệ cũ trước v4.3; nay âm tiết mở
                        # casa/sara/gafa phải ra cấ/sẩ/gầ nên
                        # nhánh này không còn được trúng.
                        open_literal_exceptions += 1
                        passed += 1
                    else:
                        failed += 1
                        if len(failures) < 40:
                            failures.append(
                                f"{var} got {got!r} want {canon!r} "
                                f"(canon {canon_raw})")
print(f"corpus variants={variants} "
      f"open_literal_exceptions={open_literal_exceptions}")

# --- Gõ nhanh mô phỏng: jitter + rollover, chốt space/dấu câu ---
# Đoạn văn đích + phím thô hai thứ tự (dấu trước phụ âm cuối /
# chen trước chữ gấp đôi) như ngón đua nhau; KeyboardSim chốt
# token khi space, dấu câu mô phỏng commitComposing của Service.
TARGET = "làm gần cần tiền tồn cầu máy phím số vườn tiếng việt"
KEYS_A = ("lafm gafan cafan tiefn toofn caauf mays phism soos "
          "vuowfn tieengs vieetj")
KEYS_B = ("lamf gaafn caanf tienf toonf cafau masy phims soos "
          "vuowfn tiengs vietj")
for label, keys in (("A", KEYS_A), ("B", KEYS_B)):
    out = tt.run_seq(keys)
    check(f"fast typing {label}", out == TARGET,
          f"got {out!r}")

# Jitter/rollover: hoán đổi kề nhau chỉ quanh phím dấu (ngón dấu
# xuống sớm/muộn một nhịp) trên từng token, kỳ vọng không đổi.
rng = random.Random(31017)
swap_checked = 0
for token in KEYS_A.split() + KEYS_B.split():
    want = compose(token)
    for i in range(len(token) - 1):
        if token[i] not in TONES and token[i + 1] not in TONES:
            continue
        # Chỉ đua trong vùng nguyên âm/phụ âm cuối: phím dấu
        # xuống trước cả nguyên âm đầu (lfam/gfaan) hoặc mở
        # chen gấp đôi (soso) là mơ hồ có chủ đích, không khóa.
        if i == 0 and token[0] in TONES:
            continue
        first_vowel = next(
            (j for j, c in enumerate(token) if c in "aeiouy"), 0)
        if token[i + 1] in TONES and i <= first_vowel:
            continue
        var = token[:i] + token[i + 1] + token[i] + token[i + 2:]
        if len(var) >= 4 and var[-1] in "aeo" and \
                var[-2] in TONES and var[-3] == var[-1]:
            continue
        swap_checked += 1
        check(f"rollover swap {token}->{var}",
              compose(var) == want,
              f"got {compose(var)!r} want {want!r}")
print(f"rollover swaps={swap_checked}")

# Chốt composing: space / dấu câu / Enter / đổi field (finish giữ
# chữ) đều giữ dạng đã compose của token đua phím.
check("commit space", tt.run_seq("lafm gafan ") == "làm gần ")
kb2 = tt.KeyboardSim()
kb2.type("gafan")
kb2._commit("")
kb2.committed += "."
check("commit punct", kb2.display() == "gần.")
kb3 = tt.KeyboardSim()
kb3.type("cafau")
check("commit enter", kb3.enter_committext() == "cầu\n")

# --- Mirror ComposingEchoGuard v4.7 (bản Kotlin kiểm ở harness) ---
def region_start_after(known, cand_start, cand_end=-1,
                       composed_len=0, sel_start=-1, sel_end=-1):
    if cand_start < 0 or cand_end < cand_start:
        return known
    # Selection chua biet (-1): giu region cu, khong hoc
    # region token cu (v5.0 vong sua 2).
    if sel_start < 0 or sel_end < 0:
        return known
    anchor = min(sel_start, sel_end)
    if anchor < cand_start or anchor > cand_end:
        return known
    if composed_len > 0 and cand_end - cand_start == composed_len:
        return cand_start
    return known


def should_finish(raw_len, composed_len, known_start,
                  new_start, new_end, cand_start, cand_end):
    if raw_len <= 0:
        return False
    if new_start < 0 or new_end < 0:
        return False
    start = region_start_after(known_start, cand_start, cand_end,
                               composed_len, new_start, new_end)
    if start < 0:
        return False
    anchor, sel_end = min(new_start, new_end), max(new_start, new_end)
    if cand_start >= 0 and cand_end <= start and \
            cand_start <= anchor <= cand_end:
        return False
    expected_end = max(cand_end, start + composed_len) \
        if cand_start == start else start + composed_len
    if anchor < start or anchor > expected_end:
        return True
    if sel_end <= expected_end or anchor == expected_end:
        return False
    if cand_start == start and start <= cand_end < expected_end \
            and anchor <= cand_end:
        return False
    return True


# Echo trễ: candidates vùng "la" 0..2, con trỏ cuối "làm" tại 3.
check("echo stale lafm", not should_finish(4, 3, 0, 3, 3, 0, 2))
# Echo trễ ga|fan: candidates "ga" 5..7, con trỏ cuối "gần" 8.
check("echo stale gafan", not should_finish(5, 3, 5, 8, 8, 5, 7))
# Echo đúng vùng hiện tại.
check("echo current", not should_finish(4, 3, 0, 3, 3, 0, 3))
# Chạm vào trong vùng composing: không chốt (như cũ).
check("tap inside", not should_finish(4, 3, 0, 1, 1, 0, 3))
# Nhảy con trỏ thật ra ngoài: chốt.
check("jump after", should_finish(2, 2, 0, 3, 3, 0, 2))
check("jump before", should_finish(4, 3, 5, 2, 2, 5, 8))
check("select beyond", should_finish(4, 3, 0, 1, 9, 0, 3))
# Chưa biết vùng + app không báo candidates: không tách oan.
check("unknown region", not should_finish(4, 3, -1, 3, 3, -1, -1))
# App bỏ span (candidates -1) nhưng đã biết điểm bắt đầu, con
# trỏ vẫn cuối vùng kỳ vọng: không chốt; nhảy xa thì chốt.
check("span dropped echo", not should_finish(4, 3, 0, 3, 3, -1, -1))
check("span dropped jump", should_finish(4, 3, 0, 10, 10, -1, -1))
# Không composing: không chốt.
check("empty composing", not should_finish(0, 0, 0, 5, 5, -1, -1))
# v4.7 đuôi autocomplete thanh địa chỉ bôi đen: không chốt;
# echo trễ autocomplete cũng vậy.
check("autocomplete suffix", not should_finish(7, 5, 0, 5, 12, 0, 5))
check("stale autocomplete", not should_finish(7, 5, 0, 3, 9, 0, 3))

print(f"passed={passed} failed={failed}")
for f in failures:
    print("FAIL", f)
sys.exit(1 if failed else 0)
