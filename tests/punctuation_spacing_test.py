# -*- coding: utf-8 -*-
"""
Test lỗi chặn Settings v2.3: khoảng trắng sau dấu câu.

Mô phỏng luồng gõ thật của StickerKeyboardService (editor = chuỗi +
composing đơn giản, phím dấu câu/space/popup đi qua đúng quyết định
của PunctuationSpacing). Hằng số PUNCTUATION/URL_SCHEMES trích thẳng
từ PunctuationSpacing.kt và test khẳng định Service thật sự gọi
logic dùng chung ở cả phím trực tiếp lẫn popup, có cờ nuốt space sau
khoảng trắng tự động/double-space — không phải oracle rời khỏi code.

Chạy: python3 tests/punctuation_spacing_test.py
"""
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
PS = (ROOT / "app/src/main/java/com/meowlish/stickerkeyboard/"
      "PunctuationSpacing.kt").read_text()
SVC = (ROOT / "app/src/main/java/com/meowlish/stickerkeyboard/"
       "StickerKeyboardService.kt").read_text()

passed = failed = 0


def check(name, cond, extra=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name, extra)


# --- Trích hằng số từ code thật ---
punct_block = PS.split("val PUNCTUATION")[1].split(")")[0]
PUNCTUATION = set(re.findall(r'"([^"]+)"', punct_block))
scheme_block = PS.split("val URL_SCHEMES")[1].split(")")[0]
URL_SCHEMES = set(re.findall(r'"([^"]+)"', scheme_block))
check("trích PUNCTUATION từ Kotlin",
      PUNCTUATION == {".", ",", "!", "?", ";", ":", "…"}, str(PUNCTUATION))
check("trích URL_SCHEMES từ Kotlin",
      {"http", "https", "ftp", "mailto"} <= URL_SCHEMES, str(URL_SCHEMES))
check("Service phím trực tiếp gọi logic dùng chung",
      SVC.count("PunctuationSpacing.shouldAutoSpace(") >= 2)
check("Service nuốt space qua endsWithPunctuationSpace",
      "PunctuationSpacing.endsWithPunctuationSpace(" in SVC)
check("double-space đánh dấu auto-space",
      ". \" của double-space cũng là khoảng trắng tự động" in SVC
      and SVC.count("markAutoSpace()") >= 3)
check("cờ bị xóa khi đổi field/ẩn/xóa/Enter",
      SVC.count("clearAutoSpace()") >= 8)


# --- Port trung thực PunctuationSpacing.shouldAutoSpace ---
def current_token(text):
    token = ""
    for ch in reversed(text):
        if ch.isspace():
            break
        token = ch + token
    return token


def has_vietnamese(token):
    return any(ord(c) > 127 and c.isalpha() for c in token)


def looks_email_url(token):
    lower = token.lower()
    return ("@" in token or "://" in token or "/" in token
            or lower.startswith("www.") or lower in URL_SCHEMES)


def should_auto_space(enabled, structured, punct, text_before):
    if not enabled or structured:
        return False
    if punct not in PUNCTUATION:
        return False
    if not text_before or not text_before[-1].isalpha():
        return False
    token = current_token(text_before)
    if not token:
        return False
    if punct in (".", ":"):
        return has_vietnamese(token) and not looks_email_url(token)
    if punct == ";":
        return not looks_email_url(token)
    if punct == "?":
        return (not looks_email_url(token)
                and not ("." in token and not has_vietnamese(token)))
    return True


def ends_with_punct_space(text):
    return len(text) >= 2 and text.endswith(" ") and text[-2] in PUNCTUATION


# --- Mô phỏng editor + luồng phím của Service ---
class Editor:
    """text = chữ đã chốt; composing = âm tiết đang gõ (đã compose)."""

    def __init__(self, space_after_punct=True, double_space=True,
                 structured=False, password=False):
        self.text = ""
        self.composing = ""
        self.space_after_punct = space_after_punct
        self.double_space = double_space
        self.structured = structured
        self.password = password
        self.auto_space_pending = False
        self.last_space_tick = None
        self.tick = 0

    def commit_composing(self):
        self.text += self.composing
        self.composing = ""

    def type_text(self, s):
        """Gõ chữ/số/ký tự thường: chữ vào composing, còn lại chốt thẳng."""
        for ch in s:
            self.tick += 1
            self.auto_space_pending = False  # onKey khác SPACE xóa cờ
            if self.password:
                self.text += ch
            elif ch.isalpha() and ord(ch) > 127 or ch.isalpha():
                self.composing += ch
            else:
                self.commit_composing()
                self.text += ch

    def press_punct(self, punct, via_popup=False):
        """Phím dấu câu trực tiếp hoặc popup nhấn giữ: cùng một logic."""
        self.tick += 1
        self.auto_space_pending = False
        if self.password:
            self.text += punct
            return
        self.commit_composing()
        # Ăn khoảng trắng thừa trước dấu câu
        if (self.text.endswith(" ") and len(self.text) >= 2
                and self.text[-2].isalnum()):
            self.text = self.text[:-1]
        add = should_auto_space(self.space_after_punct, self.structured,
                                punct, self.text[-64:])
        self.text += punct + (" " if add else "")
        if add:
            self.auto_space_pending = True

    def press_space(self):
        self.tick += 1
        if self.auto_space_pending and not self.composing:
            self.auto_space_pending = False
            if ends_with_punct_space(self.text[-4:]):
                self.last_space_tick = None
                return  # nuốt: không khoảng trắng thứ hai
        word = self.composing
        self.commit_composing()
        before = self.text[-3:]
        if (not word and self.last_space_tick is not None
                and self.tick - self.last_space_tick <= 2
                and not self.structured and self.double_space
                and len(before) >= 2 and before.endswith(" ")
                and before[-2].isalnum()):
            self.text = self.text[:-1] + ". "
            self.last_space_tick = None
            self.auto_space_pending = True
        else:
            self.text += " "
            self.last_space_tick = self.tick

    def result(self):
        return self.text + self.composing


def scenario(name, actions, want, **kw):
    ed = Editor(**kw)
    for kind, arg in actions:
        if kind == "type":
            ed.type_text(arg)
        elif kind == "punct":
            ed.press_punct(arg)
        elif kind == "popup":
            ed.press_punct(arg, via_popup=True)
        elif kind == "space":
            ed.press_space()
    check(name, ed.result() == want, f"got {ed.result()!r} want {want!r}")


# Câu bình thường: tự thêm, bấm space tiếp không đúp
scenario("chào. tự thêm space",
         [("type", "chào"), ("punct", ".")], "chào. ")
scenario("chào. + space không đúp",
         [("type", "chào"), ("punct", "."), ("space", None)], "chào. ")
scenario("chào. + space + chữ",
         [("type", "chào"), ("punct", "."), ("space", None),
          ("type", "bạn")], "chào. bạn")
scenario("chào, tự thêm space",
         [("type", "chào"), ("punct", ",")], "chào, ")
scenario("Hello, tự thêm space",
         [("type", "Hello"), ("punct", ",")], "Hello, ")
scenario("Hello! + space không đúp",
         [("type", "Hello"), ("punct", "!"), ("space", None)], "Hello! ")
scenario("sao? tự thêm space",
         [("type", "sao"), ("punct", "?")], "sao? ")
scenario("ý: tự thêm space",
         [("type", "ý"), ("punct", ":")], "ý: ")
# Dấu chấm sau từ ASCII: không tự thêm (domain), bấm space như thường
scenario("Hello. không tự thêm, space thường",
         [("type", "Hello"), ("punct", "."), ("space", None)], "Hello. ")
scenario("Hello. gõ tiếp không phá",
         [("type", "Hello"), ("punct", "."), ("type", "World")],
         "Hello.World")

# Url/email trong ô chat thường không bị phá
scenario("google.com ô thường",
         [("type", "google"), ("punct", "."), ("type", "com")],
         "google.com")
scenario("mai@gmail.com ô thường",
         [("type", "mai"), ("type", "@"), ("type", "gmail"),
          ("punct", "."), ("type", "com")], "mai@gmail.com")
scenario("https://google.com ô thường",
         [("type", "https"), ("punct", ":"), ("type", "//"),
          ("type", "google"), ("punct", "."), ("type", "com")],
         "https://google.com")
scenario("www.google.com ô thường",
         [("type", "www"), ("punct", "."), ("type", "google"),
          ("punct", "."), ("type", "com")], "www.google.com")
scenario("google.com?q=meo query không phá",
         [("type", "google"), ("punct", "."), ("type", "com"),
          ("punct", "?"), ("type", "q")], "google.com?q")
scenario("email xong dấu phẩy vẫn tự thêm",
         [("type", "mai"), ("type", "@"), ("type", "gmail"),
          ("punct", "."), ("type", "com"), ("punct", ",")],
         "mai@gmail.com, ")
scenario("localhost:8080 không phá",
         [("type", "localhost"), ("punct", ":"), ("type", "8080")],
         "localhost:8080")

# Số thập phân / giờ
scenario("3.14 không phá",
         [("type", "3"), ("punct", "."), ("type", "14")], "3.14")
scenario("12:30 không phá",
         [("type", "12"), ("punct", ":"), ("type", "30")], "12:30")

# Double-space period + space tiếp không đúp (kể cả tắt space-after-punct)
scenario("double-space ra chấm, space tiếp không đúp",
         [("type", "chào"), ("space", None), ("space", None),
          ("space", None)], "chào. ")
scenario("double-space, tắt space-after-punct vẫn không đúp",
         [("type", "chào"), ("space", None), ("space", None),
          ("space", None)], "chào. ", space_after_punct=False)
scenario("space thường hai lần cách nhau vẫn là double-space chấm",
         [("type", "chào"), ("space", None), ("space", None)],
         "chào. ")

# Tắt setting: không tự thêm
scenario("tắt setting chào. không tự thêm",
         [("type", "chào"), ("punct", ".")], "chào.",
         space_after_punct=False)

# Field structured email/url/number + password: không tự thêm
for label, kw in [("email structured", {"structured": True}),
                  ("url structured", {"structured": True}),
                  ("number structured", {"structured": True}),
                  ("password", {"password": True, "structured": True})]:
    scenario(f"{label} chào. không tự thêm",
             [("type", "chào"), ("punct", ".")], "chào.", **kw)

# Popup dấu câu: cùng logic
scenario("popup ! tự thêm + space không đúp",
         [("type", "chào"), ("popup", "!"), ("space", None)], "chào! ")
scenario("popup . sau google không phá domain",
         [("type", "google"), ("popup", "."), ("type", "com")],
         "google.com")
scenario("popup … tự thêm space",
         [("type", "chào"), ("popup", "…")], "chào… ")
scenario("popup : sau https không phá",
         [("type", "https"), ("popup", ":"), ("type", "//")], "https://")

# Space hợp lệ không bị nuốt ở ngữ cảnh khác
scenario("space sau chữ thường vẫn chèn",
         [("type", "chào"), ("space", None)], "chào ")
scenario("gõ chữ sau auto-space rồi space vẫn chèn",
         [("type", "chào"), ("punct", "."), ("type", "bạn"),
          ("space", None)], "chào. bạn ")

print(f"\npunctuation_spacing_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
