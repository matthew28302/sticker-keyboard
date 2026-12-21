# -*- coding: utf-8 -*-
"""
Chỉ tiếng Việt (user chốt 16:12 18/12/2026: "sao từ điển tiếng
anh hoài vậy. gõ tiếng việt thì chỉ là tiếng việt thôi").

Thay cơ chế khóa Việt từng từ v3.3/v3.4 (isVietnameseLock +
VIETNAMESE_WINS_*) bằng quy tắc chung: KHÔNG từ điển tiếng Anh
(EnglishWordlist đã xóa), không danh sách homograph, không kiểu
hoa là tín hiệu Anh. Chuỗi Telex hợp lệ luôn ra tiếng Việt ổn
định từ đầu tới cuối, phím cuối không lật ngược thành Anh, nhất
quán compose/is_literal_token/remove_tone/backspace/gõ thật.

Chỉ cấu trúc không thể là một âm tiết Việt mới literal (không
phải từ điển): class/blog/java (phụ âm đầu lạ), book/google/need
(mũ/móc + phụ âm cuối lạ), access/excellent/wordpress/server/
coffee/different (đuôi thừa trộn/phụ âm đôi), bank/send/want (đã
đóng âm tiết thừa phụ âm), fish/cash (sh), casa/sara/info (dấu
chen trước nguyên âm không ghép cụm = âm tiết sau).

Đánh đổi có chủ đích: từ Anh trùng chuỗi Telex hợp lệ ra tiếng
Việt (test=tét, has=há, down=dơn, keep=kêp, was=ứa, DDOS=ĐÓ,
AWS=Ắ); từ Anh có z sau âm tiết có dấu gõ thật không nguyên văn
(horizon -> hôin vì z gỡ dấu). Đường thoát Anh chủ ý: đúp phím
dấu hủy dấu (hass=has, tesst=test, luxx=lux, misss=miss), đúp
phím mũ/móc hủy mũ (beeef=beef, dooor=door, dowwn=down,
wwas=was), ddd hủy đ (dddos=ddos), z gỡ dấu (casz=ca). Không có
công tắc cài đặt Anh/Việt trong KeyboardSettings.

Tên file giữ nguyên từ vòng khóa v3.3 để không đứt lịch sử/
manifest; nội dung là test quy tắc chung mới.
Chạy: python3 tests/vietnamese_lock_v33_test.py
"""
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from telex_test import (  # noqa: E402
    KeyboardSim, backspace, compose, is_literal_token, remove_tone)

passed = failed = 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name)


def typed(seq):
    kb = KeyboardSim()
    for ch in seq:
        kb.space() if ch == " " else kb.press(ch)
    return kb.display()


# Ca user yêu cầu kiểm chính xác + họ homograph cũ mọi loại:
# chỉ dấu thanh, mũ/móc không dấu, w đầu, dấu chen gấp đôi,
# viết tắt/toàn hoa — tất cả cùng một quy tắc, không danh sách.
VIET_READINGS = {
    "ddos": "đó", "lux": "lũ", "beef": "bề", "door": "dổ",
    "test": "tét", "has": "há", "down": "dơn",
    "rex": "rẽ", "tuf": "tù", "kef": "kè", "barn": "bản",
    "gust": "gút", "rust": "rút", "tins": "tín", "nas": "ná",
    "aws": "ắ", "laws": "lắ", "rows": "rớ", "bees": "bế",
    "rooms": "rốm", "keeps": "kếp", "downs": "dớn", "soos": "số",
    "mays": "máy", "trais": "trái", "vias": "vía",
    "is": "í", "as": "á", "us": "ú", "if": "ì", "of": "ò",
    "its": "ít", "this": "thí", "thus": "thú", "for": "fỏ",
    "songs": "sóng", "chats": "chát", "hair": "hải",
    "vary": "vảy", "days": "dáy", "chaos": "cháo",
    "chair": "chải", "last": "lát", "lost": "lót",
    "sets": "sét", "rest": "rét", "hats": "hát", "cups": "cúp",
    "nuts": "nút", "tax": "tã", "sir": "sỉ", "bus": "bú",
    "max": "mã", "six": "sĩ", "asp": "áp", "list": "lít",
    "host": "hót", "most": "mót", "must": "mút", "text": "tẽt",
    "term": "tẻm", "port": "pỏt", "docs": "dóc", "nest": "nét",
    "keep": "kêp", "soon": "sôn", "tree": "trê", "see": "sê",
    "bee": "bê", "fee": "fê", "law": "lă", "saw": "să",
    "row": "rơ", "meet": "mêt", "seen": "sên", "deep": "dêp",
    "feet": "fêt", "boot": "bôt", "noon": "nôn", "town": "tơn",
    "dawn": "dăn", "chown": "chơn", "been": "bên",
    "teen": "tên", "moon": "môn", "room": "rôm", "too": "tô",
    "how": "hơ", "now": "nơ", "cow": "cơ", "own": "ơn",
    "was": "ứa", "wrong": "ưởng",  # v4.8 win/swim/twin/choosing cum mo+coda la, literal
    "two": "tươ", "way": "ưay", "won": "ươn",
    "asap": "ấp", "exec": "ễc", "param": "pẩm", "masan": "mấn",
    "saran": "sẩn", "reset": "rết", "cheese": "chếe",
    "aaps": "ấp", "reets": "rết", "paarm": "pẩm",
    "lafm": "làm", "gafan": "gần",
}
for raw, want in VIET_READINGS.items():
    check(f"Việt {raw}->{want}", compose(raw) == want)
    check(f"Việt {raw} không literal", not is_literal_token(raw))
    check(f"Việt {raw} gõ thật", typed(raw + " ") == want + " ")
    # Backspace xóa đúng 1 ký tự hiển thị cuối, không lật Anh.
    kb = KeyboardSim()
    kb.type(raw)
    kb.backspace_key()
    check(f"Việt {raw} backspace", kb.display() == want[:-1])
    # Hoa đầu/toàn hoa cùng quy tắc Việt, không tín hiệu Anh.
    check(f"Việt {raw.capitalize()} hoa đầu",
          compose(raw.capitalize()) == want.capitalize())
    check(f"Việt {raw.upper()} toàn hoa",
          compose(raw.upper()) == want.upper()
          and not is_literal_token(raw.upper()))

# Viết tắt hoa cũ giữ Anh nay ra Việt; thoát bằng hủy chủ ý.
for raw, want in [("DDoS", "Đó"), ("DDOS", "ĐÓ"), ("AWS", "Ắ"),
                  ("BEEF", "BỀ"), ("DOOR", "DỔ"), ("LUX", "LŨ"),
                  ("NAS", "NÁ"), ("TEST", "TÉT"), ("Has", "Há")]:
    check(f"hoa {raw}->{want}", compose(raw) == want
          and typed(raw + " ") == want + " ")

# Cấu trúc không thể là một âm tiết Việt: literal nguyên văn,
# z là chữ z, backspace xóa dần nguyên văn (Service literalTail
# dựa is_literal_token). Đây không phải từ điển: server/coffee/
# access giữ nguyên vì đuôi thừa trộn, không vì có trong danh sách.
STRUCTURAL_LITERAL = (
    "server access excellent wordpress coffee different hassle "
    "success class blog stress java json just jira jason book "
    "google need feel tool school please free three week sleep "
    "follow yellow bank send want camp fish cash wish case cafe "
    "info banana congratulations username password windows "
    "win swim twin choosing casino basin mason wan "
    "microsoft support account checking possible working "
    "teachers quickly darkness wireless hello "
    "check file pizza office online"
).split()
for word in STRUCTURAL_LITERAL:
    check(f"cấu trúc literal {word}",
          compose(word) == word and typed(word + " ") == word + " "
          and is_literal_token(word) and remove_tone(word) is None)
    kb = KeyboardSim()
    kb.type(word)
    ok = True
    for i in range(len(word), 0, -1):
        if kb.display() != word[:i]:
            ok = False
            break
        kb.backspace_key()
    check(f"cấu trúc literal {word} backspace",
          ok and kb.display() == "")

# Từng phím ổn định, phím cuối không lật Anh.
STEP_CASES = {
    "ddos": ["d", "đ", "đo", "đó"],
    "lux": ["l", "lu", "lũ"],
    "beef": ["b", "be", "bê", "bề"],
    "door": ["d", "do", "dô", "dổ"],
    "test": ["t", "te", "té", "tét"],
    "has": ["h", "ha", "há"],
    "down": ["d", "do", "dơ", "dơn"],
    "barn": ["b", "ba", "bả", "bản"],
    "asp": ["a", "á", "áp"],
    "keeps": ["k", "ke", "kê", "kêp", "kếp"],
}
for seq, steps in STEP_CASES.items():
    kb = KeyboardSim()
    got = [kb.press(ch) for ch in seq]
    check(f"từng phím {seq} {got}", got == steps)

# Câu gõ thật: Việt ổn định; câu Anh cũ nay đọc Việt ở token
# Telex hợp lệ, token cấu trúc giữ nguyên (server).
for seq, want in [
        ("ddos ddos ddos ", "đó đó đó "),
        ("ddos laf ", "đó là "),
        ("beef door aws ", "bề dổ ắ "),
        ("lux rex tuf ", "lũ rẽ tù "),
        ("barn gust rust tins nas ", "bản gút rút tín ná "),
        ("the server is down ", "the server í dơn "),
        ("test has down ", "tét há dơn ")]:
    check(f"gõ thật {seq!r}", typed(seq) == want)

# z gỡ dấu mọi âm tiết Việt; token cấu trúc literal z là chữ z.
for raw, want in [("lux", "lu"), ("test", "tet"), ("has", "ha"),
                  ("ddos", "ddo"), ("beef", "bee"), ("door", "doo"),
                  ("aws", "aw"), ("barn", "ban"), ("nas", "na"),
                  ("asp", "ap"), ("max", "ma"), ("last", "lat")]:
    check(f"z gỡ dấu {raw}", remove_tone(raw) == want)
for raw in ("server", "case", "cafe", "excellent", "wordpress",
            "access", "coffee", "down", "keep"):
    check(f"z không gỡ {raw}", remove_tone(raw) is None)
for seq, want in [("casz", "ca"), ("testz", "tet"),
                  ("hasz", "ha"), ("luxz", "lu"),
                  ("serverz", "serverz"),
                  ("horizon", "hoion"), ("maximize", "maximize")]:
    check(f"z gõ thật {seq}->{want}", typed(seq) == want)

# Đường thoát Anh/literal chủ ý gõ thật từng phím + space.
ESCAPES = {
    "hass": "has", "tesst": "test", "lisst": "list",
    "hosst": "host", "texxt": "text", "sixx": "six",
    "maxx": "max", "iss": "is", "uss": "us", "iff": "if",
    "luxx": "lux", "misss": "miss", "offf": "off",
    "beeef": "beef", "dooor": "door", "dowwn": "down",
    "wwas": "was", "dddos": "ddos", "laww": "law",
    "seee": "see", "treee": "tree", "keeep": "keep",
}
for seq, want in ESCAPES.items():
    check(f"thoát Anh {seq}->{want}",
          compose(seq) == want and typed(seq + " ") == want + " ")
    kb = KeyboardSim()
    kb.type(seq)
    kb.backspace_key()
    check(f"thoát Anh {seq} backspace",
          kb.display() == want[:-1])

# Nguồn: không còn từ điển Anh/khóa từng từ trong code thật.
ROOT = pathlib.Path(__file__).resolve().parent.parent
TELEX_KT = (ROOT / "app/src/main/java/com/meowlish"
            "/stickerkeyboard/telex/TelexEngine.kt").read_text()
SERVICE_KT = (ROOT / "app/src/main/java/com/meowlish"
              "/stickerkeyboard/StickerKeyboardService.kt").read_text()
check("EnglishWordlist.kt đã xóa",
      not (ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
           "/telex/EnglishWordlist.kt").exists())
check("TelexEngine không từ điển/khóa từng từ",
      "EnglishWordlist" not in TELEX_KT
      and "isEnglishWord" not in TELEX_KT
      and "isVietnameseLock" not in TELEX_KT
      and "VIETNAMESE_WINS" not in TELEX_KT
      and "fun warmUp" not in TELEX_KT)
check("Service không hâm nóng từ điển",
      "TelexEngine.warmUp" not in SERVICE_KT)

print(f"\nvietnamese_lock_v33 (chỉ tiếng Việt): "
      f"{passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
