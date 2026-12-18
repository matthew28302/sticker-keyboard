# -*- coding: utf-8 -*-
"""
Khóa tiếng Việt v3.3 (user chốt 18/12/2026: "ưu tiên tiếng
việt. gõ tiếng nào thì ưu tiên tiếng đó. k nhảy loạn" sau lỗi
gõ ddos ra ddos nguyên văn thay vì đó).

Cơ chế chung (TelexEngine.isVietnameseLock, mirror
telex_test._is_vietnamese_lock): âm tiết Việt sạch + marker
Telex rõ thì tiếng Việt thắng lớp Anh (từ điển + phái sinh):
phụ âm đầu dd; cặp aa/uw liền nhau; cặp ee/oo/aw/ow liền
nhau + dấu thanh. Dạng thường/hoa đầu khóa Việt, viết tắt
toàn hoa/hoa bất thường có trực tiếp trong từ điển giữ Anh
(DDoS/DDOS/AWS/BEEF/DOOR), phái sinh toàn hoa SOOS/MAYS giữ
Việt. Áp dụng nhất quán compose/is_literal_token/remove_tone/
backspace + gõ thật từng phím qua KeyboardSim.

Quét toàn bộ 5.822 từ EnglishWordlist (kết quả khóa ở test):
- 34 từ trực tiếp khóa Việt (danh sách LOCK_DICT dưới).
- 484 homograph sạch còn lại giữ Anh có chủ đích, phân loại:
  394 chỉ dấu thanh không mũ/móc/dd (has/is/as/us/if/of/its/
  test/chest/list/basic/best/cost/host/last/most/must/next/
  part/past/port/rest/sort/term/text/trust/turn/church/
  forest/gift/life/songs/chats/days/pays/says/chaos/hair/
  chair/vary...), 30 mũ/móc không dấu thanh (bee/see/fee/
  tree/foo/law/saw/raw/paw/thaw/row/keep/meet/soon/seen/
  seem/deep/beep/seep/feet/keen/boot/foot/root/noon/troop/
  down/town/dawn/chown), 53 w phụ âm đầu Anh (was/war/win/
  wrong/swim/swing/twin/twist/two/kw/pw/vw/tws...), 6 dấu
  chen trước gấp đôi (asap/exec/param/masan/saran/reset),
  1 hủy mũ (cheese). Cộng mays/trais/vias là danh sách
  homograph tần suất có chủ đích duy nhất ngoài cơ chế.
- Phái sinh gốc+-s khóa Việt thêm: beeps/chowns/deeps/downs/
  feets/foots/keens/poors/reefs/seens/seeps/seers/soons/
  veers (gốc mũ không dấu keep/down/soon/tree giữ Anh, thêm
  phím s dấu thì khóa Việt, không lật ngược lại Anh).
Chạy: python3 tests/vietnamese_lock_v33_test.py
"""
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import telex_test as tt  # noqa: E402
from telex_test import (  # noqa: E402
    ENGLISH_WORDS, KeyboardSim, backspace, compose,
    is_literal_token, remove_tone)

passed = failed = 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name)


LOCK_DICT = {
    "aws": "ắ", "beef": "bề", "beefs": "bế", "beerus": "bếu",
    "bees": "bế", "boost": "bốt", "boots": "bốt", "caa": "câ",
    "dawns": "dắn", "ddos": "đó", "deer": "dể", "deers": "dế",
    "door": "dổ", "doors": "dố", "fees": "fế", "keeps": "kếp",
    "laws": "lắ", "meets": "mết", "noons": "nốn", "peer": "pể",
    "peers": "pế", "poor": "pổ", "reef": "rề", "roof": "rồ",
    "roofs": "rố", "rooms": "rốm", "roots": "rốt", "rows": "rớ",
    "seems": "sếm", "seer": "sể", "towns": "tớn", "trees": "trế",
    "troops": "trốp", "veer": "vể",
}
check("34 từ khóa trực tiếp trong từ điển",
      set(LOCK_DICT) <= ENGLISH_WORDS and len(LOCK_DICT) == 34)
for raw, want in LOCK_DICT.items():
    check(f"khóa {raw}->{want}", compose(raw) == want)
    check(f"khóa {raw} không literal", not is_literal_token(raw))
    # Backspace xóa đúng 1 ký tự hiển thị cuối.
    got = compose(backspace(raw)) if backspace(raw) else ""
    check(f"khóa {raw} backspace", got == want[:-1])
    # Hoa đầu khóa Việt, toàn hoa có trong từ điển giữ Anh.
    check(f"khóa {raw.capitalize()} hoa đầu",
          compose(raw.capitalize()) == want.capitalize())
    check(f"khóa {raw.upper()} toàn hoa giữ Anh",
          compose(raw.upper()) == raw.upper()
          and is_literal_token(raw.upper())
          and remove_tone(raw.upper()) is None)

# Quét toàn từ điển: ngoài 34 từ khóa, mọi từ gõ thường giữ
# nguyên (compose + gõ thật từng phím + space).
bad = []
for word in sorted(ENGLISH_WORDS - set(LOCK_DICT)):
    kb = KeyboardSim()
    if kb.type(word) != word or compose(word) != word:
        bad.append(word)
check(f"toàn từ điển ngoài khóa giữ Anh (bad={bad[:10]})", not bad)

# Phân loại homograph sạch giữ Anh có chủ đích: đếm + mẫu.
def viet_reading(raw):
    st = tt._replay(raw)
    if st.literal is not None:
        return None, st
    cluster = st.vowel if st.cluster_cancelled else tt._apply_tone(
        tt._apply_vowel_marks(tt._eff_cluster(st),
                              bool(st.tone or st.coda)), st.tone)
    return tt._eff_onset(st) + cluster + st.coda + st.suffix, st


cats = {}
for word in sorted(ENGLISH_WORDS):
    reading, st = viet_reading(word)
    if (reading is None or reading == word or st.suffix
            or compose(word) != word):
        continue
    eff = tt._eff_cluster(st)
    pairs = [m for m in ("aa", "ee", "oo", "aw", "ow", "uw")
             if m in eff]
    if st.cluster_cancelled or st.onset_cancelled:
        kind = "cancelled"
    elif pairs and not any(m in word for m in pairs):
        kind = "tone-before-double"
    elif pairs and not st.tone:
        kind = "modified-no-tone"
    elif "w" in eff:
        kind = "w-onset"
    else:
        kind = "tone-only"
    cats.setdefault(kind, []).append(word)
check("homograph sạch giữ Anh: dấu thanh thường 394",
      len(cats.get("tone-only", [])) == 394)
check("homograph sạch giữ Anh: mũ/móc không dấu 30",
      len(cats.get("modified-no-tone", [])) == 30)
check("homograph sạch giữ Anh: w đầu Anh 53",
      len(cats.get("w-onset", [])) == 53)
check("homograph sạch giữ Anh: dấu chen gấp đôi 6",
      cats.get("tone-before-double")
      == ["asap", "exec", "masan", "param", "reset", "saran"])
check("homograph sạch giữ Anh: hủy mũ cheese",
      cats.get("cancelled") == ["cheese"])

# Mẫu giữ Anh từng họ + từ Anh mẫu/support/cấu trúc.
KEEP_ENGLISH = (
    # chỉ dấu thanh / từ chức năng / support
    "has is as us if of its we way test tests chest list basic "
    "best cost host last most must next part past port rest "
    "sort term text trust turn church forest gift life songs "
    "chats days pays says chaos hair chair vary six bus gas "
    "fox max hello google check send file face stress blog "
    "pizza coffee office class book web chat online choosing "
    # mũ/móc không dấu (been/teen/moon/room/how không trong
    # từ điển vẫn Việt, kiểm ở dưới)
    "bee see fee tree foo law saw raw paw thaw row keep meet "
    "soon seen seem deep beep seep feet keen boot foot root "
    "noon troop down town dawn chown "
    # w phụ âm đầu Anh
    "was war win wrong swim swing twin twist two kw pw vw tws "
    # dấu chen trước gấp đôi + hủy mũ/cấu trúc
    "asap exec param masan saran reset execs params sarans "
    "cheese casa sara java json just jira jason access "
    "excellent wordpress info banana"
).split()
for word in KEEP_ENGLISH:
    kb = KeyboardSim()
    check(f"giữ Anh {word}",
          compose(word) == word and kb.type(word) == word
          and is_literal_token(word) and remove_tone(word) is None)
for sentence in ("as soon as possible", "it is working",
                 "we are checking", "your account has expired",
                 "the server is down and we are checking",
                 "please reset your password and try again"):
    kb = KeyboardSim()
    for ch in sentence:
        kb.space() if ch == " " else kb.press(ch)
    kb.space()
    check(f"support giữ Anh {sentence!r}",
          kb.display() == sentence + " ")

# Ca đã chốt + khóa phái sinh + dạng hoa.
VN_CASES = {
    "casa": "casa", "sara": "sara", "been": "bên",
    "teen": "tên", "moon": "môn", "room": "rôm", "too": "tô",
    "how": "hơ", "now": "nơ", "cow": "cơ", "own": "ơn",
    "lafm": "làm", "gafan": "gần", "ddos": "đó", "Ddos": "Đó",
    "DDoS": "DDoS", "DDOS": "DDOS", "aws": "ắ", "Aws": "Ắ",
    "AWS": "AWS", "mays": "máy", "MAYS": "MÁY",
    "trais": "trái", "vias": "vía", "soos": "số", "SOOS": "SỐ",
    "aaps": "ấp", "reets": "rết", "paarm": "pẩm",
    "maans": "mấn", "saarn": "sẩn",
    # phái sinh gốc+-s khóa Việt
    "beeps": "bếp", "chowns": "chớn", "deeps": "dếp",
    "downs": "dớn", "feets": "fết", "foots": "fốt",
    "keens": "kến", "poors": "pố", "reefs": "rế",
    "seens": "sến", "seeps": "sếp", "seers": "sế",
    "soons": "sốn", "veers": "vế",
}
for raw, want in VN_CASES.items():
    check(f"VN {raw}->{want}", compose(raw) == want)

# Từng phím: khóa ổn định, phím cuối không lật ngược Anh.
STEP_CASES = {
    "ddos": ["d", "đ", "đo", "đó"],
    "door": ["d", "do", "dô", "dổ"],
    "aws": ["a", "ă", "ắ"],
    "rooms": ["r", "ro", "rô", "rôm", "rốm"],
    "beef": ["b", "be", "bee", "bề"],
    "laws": ["l", "la", "law", "lắ"],
    "keeps": ["k", "ke", "kê", "keep", "kếp"],
    "downs": ["d", "do", "dơ", "down", "dớn"],
    "test": ["t", "te", "té", "test"],
    "has": ["h", "ha", "has"],
    "DDoS": ["D", "Đ", "Đo", "DDoS"],
    "AWS": ["A", "Ă", "AWS"],
}
for seq, steps in STEP_CASES.items():
    kb = KeyboardSim()
    got = [kb.press(ch) for ch in seq]
    check(f"từng phím {seq} {got}", got == steps)
for seq, want in [("ddos ddos ddos ", "đó đó đó "),
                  ("ddos laf ", "đó là "),
                  ("beef door aws ", "bề dổ ắ "),
                  ("DDoS AWS ", "DDoS AWS "),
                  ("keep down soon ", "keep down soon "),
                  ("keeps downs soons ", "kếp dớn sốn ")]:
    kb = KeyboardSim()
    for ch in seq:
        kb.space() if ch == " " else kb.press(ch)
    check(f"gõ thật {seq!r}", kb.display() == want)

# z gỡ dấu khóa Việt, z token Anh/viết tắt là chữ z.
for raw, want in [("ddos", "ddo"), ("beef", "bee"),
                  ("door", "doo"), ("aws", "aw"),
                  ("rooms", "room"), ("keeps", "keep"),
                  ("mays", "may"), ("soos", "soo")]:
    check(f"z gỡ dấu {raw}", remove_tone(raw) == want)
for raw in ("DDoS", "DDOS", "AWS", "BEEF", "keep", "test",
            "has", "asap", "casa", "sara", "cheese"):
    check(f"z giữ Anh {raw}", remove_tone(raw) is None)

print(f"\nvietnamese_lock_v33: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
