#!/usr/bin/env python3
"""Mirror logic thuần cho vòng sửa audit v2.2 (14/12/2026).

KHÔNG chạy Kotlin/Android thật: đây là port Python trung thực của các
quyết định logic mới trong StickerKeyboardService/build.gradle.kts/
StickerStore để kiểm tra bằng số liệu. Hành vi trên máy thật (PopupWindow
tự dịch, timing chạm, IME flags của app thật) vẫn cần tester/máy thật.
Vòng sửa 2 (audit r2): editor mô hình vùng composing THẬT —
finishComposingText GIỮ chữ, xóa composing bằng setComposingText("",1);
thêm guard đếm ký tự trong cử chỉ, drift đứng yên 500ms resume repeat,
popup xoay ô mặc định dưới ngón + thu ô, deleteWord không qua xuống
dòng, backspace theo grapheme, strip/NO_PERSONALIZED gating.
Chạy: python3 tests/audit_v22_test.py
"""
import math

passed = failed = 0

def check(name, got, want):
    global passed, failed
    if got == want:
        passed += 1
    else:
        failed += 1
        print(f"FAIL {name}: got {got!r} want {want!r}")

# ---------- (a) Allowlist sticker ----------
# v2.7: allowlist CHỈ pack28_ — snapshot push không xóa file trên
# remote nên meo_* (24 file mèo v2.6) + pack_* (102 file v2.6) cũ sót
# phải bị loại, chỉ 161 pack28_* được giải mã/hiển thị.
def decode_allow(name):  # build.gradle.kts
    return name.startswith("pack28_") and name.endswith(".webp.b64")

def store_allow(name):  # StickerStore.getBundledStickers
    return name.startswith("pack28_") and name.endswith(".webp")

for name, want in [
    ("pack28_meme_cuoi.webp.b64", True), ("pack28_genz_1.webp.b64", True),
    ("pack28_mochi_vui.webp.b64", True), ("pack28_dudu_om.webp.b64", True),
    # File cũ sót trên remote: phải bị loại
    ("meo_happy.webp.b64", False), ("meo_wave.webp.b64", False),
    ("pack_meme_cuoi.webp.b64", False), ("pack_genz_1.webp.b64", False),
    ("pack_dilam_deadline.webp.b64", False),
    ("maotuan_01.webp.b64", False), ("egg_01.webp.b64", False),
    ("old_cat.png.b64", False), ("pack28_meme_cuoi.png.b64", False),
    ("xpack28_meme.webp.b64", False), ("PACK27_meme.webp.b64", False),
    ("pack27meme_cuoi.webp.b64", False),
]:
    check(f"decode {name}", decode_allow(name), want)
for name, want in [
    ("pack28_dilam_1.webp", True), ("pack28_meme_cuoi.webp", True),
    ("meo_happy.webp", False), ("pack_dilam_1.webp", False),
    ("maotuan_01.webp", False), ("egg_01.webp", False),
    ("egg.png", False), ("pack28_dilam_1.png", False),
]:
    check(f"store {name}", store_allow(name), want)

# ---------- (b) Learn gating ----------
def can_learn(suggestions_allowed, no_personalized):
    return suggestions_allowed and not no_personalized

check("learn normal", can_learn(True, False), True)
check("learn structured/NO_SUGGESTIONS", can_learn(False, False), False)
check("learn NO_PERSONALIZED", can_learn(True, True), False)
check("learn both blocked", can_learn(False, True), False)

# ---------- (c) Vuốt Delete: editor có vùng composing thật ----------
# Editor: text đã chốt + vùng composing ở cuối. finish GIỮ chữ,
# set_composing("")/commit thay vùng composing (ngữ nghĩa Android).
# Sự kiện: ("down",) ("wait",ms) ("move",dp_left) ("up",) ("cancel",)
import unicodedata

def word_delete_count(text):  # wordDeleteCount()
    if not text:
        return 0
    if text.endswith("\r\n"):
        return 2
    if text[-1] in "\n\r":
        return 1
    end = len(text)
    while end > 0 and text[end-1] in " \t":
        end -= 1
    while end > 0 and text[end-1] not in " \t\n\r":
        end -= 1
    return len(text) - end

def grapheme_len_before(text):  # graphemeLengthBefore() (đếm code point)
    if not text:
        return 0
    def is_ri(ch):
        return 0x1F1E6 <= ord(ch) <= 0x1F1FF
    def is_extend(ch):
        return (unicodedata.category(ch) in ("Mn", "Me")
                or 0xFE00 <= ord(ch) <= 0xFE0F
                or 0xE0100 <= ord(ch) <= 0xE01EF
                or 0x1F3FB <= ord(ch) <= 0x1F3FF
                or ch == "\u200d")
    idx = len(text) - 1
    if is_ri(text[idx]) and idx >= 1 and is_ri(text[idx-1]):
        idx -= 1
    else:
        while True:
            while idx > 0 and is_extend(text[idx]):
                idx -= 1
            if idx >= 2 and text[idx-1] == "\u200d":
                idx -= 2
                continue
            break
    return len(text) - idx

class Editor:
    def __init__(self, text="", comp=""):
        self.text, self.comp = text, comp
    def finish(self):
        self.text += self.comp
        self.comp = ""
    def set_composing(self, s):
        self.comp = s
    def commit(self, s):
        self.text += s
        self.comp = ""
    def delete_before(self, n):
        self.text = self.text[:max(0, len(self.text) - n)]
    def visible(self):
        return self.text + self.comp

class DelSim:
    def __init__(self, text="", composing=""):
        self.ed = Editor(text, composing)
        self.buf = composing
        self.t = 0
        self.first_at = self.repeat_at = self.resume_at = None
        self.first_fired = False
        self.swiped = False
        self.drift_paused = False
        self.resumed = False
        self.stationary_left = 0
        self.resume_anchor_left = 0
        self.repeat_count = 0
        self.unit = len(composing) if composing else word_delete_count(text)
        self.deleted = 0
        self.whole = self._whole()
    def _whole(self):
        if self.buf:
            return len(self.buf) == 1
        if not self.ed.text:
            return True
        return word_delete_count(self.ed.text) <= grapheme_len_before(self.ed.text)
    def _update_composing(self):
        if not self.buf:
            self.ed.set_composing("")   # XÓA vùng composing, không finish giữ
            self.ed.finish()
        else:
            self.ed.set_composing(self.buf)
    def backspace(self):
        if self.buf:
            self.buf = self.buf[:-1]
            self._update_composing()
            self.deleted += 1
        elif self.ed.text:
            n = grapheme_len_before(self.ed.text)
            self.ed.delete_before(n)
            self.deleted += n
    def delete_word(self):
        if self.buf:
            self.deleted += len(self.buf)
            self.buf = ""
            self.ed.set_composing("")
            self.ed.finish()
            return
        n = word_delete_count(self.ed.text)
        self.ed.delete_before(n)
        self.deleted += n
    def swipe(self):
        self.first_at = self.repeat_at = self.resume_at = None
        if self.first_fired and self.whole:
            return
        if self.unit > 0 and self.deleted >= self.unit:
            return
        self.delete_word()
    def down(self):
        self.first_at, self.repeat_at = self.t + 100, self.t + 350
    def wait(self, ms):
        target = self.t + ms
        while True:
            due = [(x, k) for x, k in
                   [(self.first_at, "first"), (self.repeat_at, "repeat"),
                    (self.resume_at, "resume")]
                   if x is not None and x <= target]
            if not due:
                break
            when, kind = min(due)
            self.t = when
            if kind == "first":
                self.first_at = None; self.first_fired = True; self.backspace()
            elif kind == "resume":
                self.resume_at = None
                if self.drift_paused and not self.swiped:
                    self.drift_paused = False
                    self.resumed = True
                    self.resume_anchor_left = self.stationary_left
                    self.first_at = when + 100
                    self.repeat_at = when + 350
            else:
                self.repeat_count += 1
                if self.repeat_count >= 10:
                    self.delete_word()
                else:
                    self.backspace()
                self.repeat_at = when + max(30, 90 - self.repeat_count * 4)
        self.t = target
    def move(self, left_dp):
        if not self.swiped and left_dp > 60:
            self.swiped = True
            self.resume_at = None
            self.swipe()
        elif left_dp > 12:
            if not self.drift_paused:
                if not self.resumed or left_dp - self.resume_anchor_left > 12:
                    self.drift_paused = True
                    self.resumed = False
                    self.stationary_left = left_dp
                    self.first_at = self.repeat_at = None
                    self.resume_at = self.t + 500
            elif abs(left_dp - self.stationary_left) > 3:
                self.stationary_left = left_dp
                self.resume_at = self.t + 500
    def up(self):
        self.first_at = self.repeat_at = self.resume_at = None
        if not self.swiped and not self.first_fired:
            self.backspace()
    def cancel(self):
        self.first_at = self.repeat_at = self.resume_at = None
    def result(self):
        return self.ed.visible()

def run(text, composing, events):
    s = DelSim(text, composing)
    for ev in events:
        getattr(s, ev[0])(*ev[1:])
    return s.result()

# Chạm nhanh: xóa đúng 1 ký tự (ở ACTION_UP)
check("tap", run("hello", "", [("down",), ("wait", 50), ("up",)]), "hell")
# Giữ yên: xóa đầu ở 100ms, repeat từ 350ms
check("hold 120ms", run("hello", "", [("down",), ("wait", 120), ("up",)]), "hell")
check("hold 500ms repeats", run("abcdefghij", "",
      [("down",), ("wait", 500), ("up",)]), "abcdefg")  # 1 + repeat 350,436
# Vuốt nhanh: đúng 1 từ, không mất ký tự thừa
check("fast swipe", run("hello world", "",
      [("down",), ("wait", 30), ("move", 20), ("move", 70), ("up",)]), "hello ")
check("slow swipe multi", run("hello world", "",
      [("down",), ("wait", 150), ("move", 20), ("move", 70), ("up",)]), "hello ")
check("slow swipe 1-char word", run("hello a", "",
      [("down",), ("wait", 150), ("move", 20), ("move", 70), ("up",)]), "hello ")
check("fast swipe 1-char word", run("hello a", "",
      [("down",), ("wait", 30), ("move", 70), ("up",)]), "hello ")
check("slow swipe after space", run("hello world ", "",
      [("down",), ("wait", 150), ("move", 70), ("up",)]), "hello ")
# Composing: vuốt/chạm/giữ xóa THẬT khỏi editor (lỗi chặn r2)
check("swipe composing", run("xin ", "chào",
      [("down",), ("wait", 30), ("move", 70), ("up",)]), "xin ")
check("slow swipe composing 1char", run("xin ", "a",
      [("down",), ("wait", 150), ("move", 70), ("up",)]), "xin ")
check("slow swipe composing multi", run("xin ", "chào",
      [("down",), ("wait", 150), ("move", 70), ("up",)]), "xin ")
check("tap composing last char", run("xin ", "á",
      [("down",), ("wait", 50), ("up",)]), "xin ")
check("hold repeat composing to empty", run("xin ", "chào",
      [("down",), ("wait", 550), ("up",)]), "xin ")
# Repeat ăn hết từ ngắn rồi vuốt: không lố sang từ trước
check("hold 400ms ab then swipe", run("hello ab", "",
      [("down",), ("wait", 400), ("move", 70), ("up",)]), "hello ")
# Trượt nhẹ rồi thả trước resume: xóa đúng 1
check("drift then up", run("hello", "",
      [("down",), ("wait", 30), ("move", 20), ("wait", 400), ("up",)]), "hell")
# Trượt rồi giữ yên: resume repeat sau 500ms đứng yên
check("drift then hold resumes", run("abcdefghij", "",
      [("down",), ("wait", 30), ("move", 20), ("wait", 1000),
       ("up",)]), "abcdefg")
# Vuốt sau drift+resume: tổng vẫn đúng 1 từ
check("swipe stops repeat", run("hello world", "",
      [("down",), ("wait", 30), ("move", 20), ("wait", 1000),
       ("move", 70), ("up",)]), "hello ")
check("cancel", run("hello", "", [("down",), ("wait", 50), ("cancel",)]), "hello")
# deleteWord không lố qua xuống dòng
check("swipe stops at newline", run("hello\nworld", "",
      [("down",), ("wait", 30), ("move", 70), ("up",)]), "hello\n")
check("swipe after newline deletes newline", run("hello\n", "",
      [("down",), ("wait", 30), ("move", 70), ("up",)]), "hello")
check("swipe tab boundary", run("hello\tworld", "",
      [("down",), ("wait", 30), ("move", 70), ("up",)]), "hello\t")
# Backspace theo grapheme: emoji/skin-tone/cờ/ZWJ/dấu tổ hợp
check("tap skin-tone emoji", run("hi \U0001F44D\U0001F3FD", "",
      [("down",), ("wait", 50), ("up",)]), "hi ")
check("tap flag emoji", run("hi \U0001F1FB\U0001F1F3", "",
      [("down",), ("wait", 50), ("up",)]), "hi ")
check("tap zwj family", run("hi \U0001F468\u200d\U0001F469\u200d\U0001F467", "",
      [("down",), ("wait", 50), ("up",)]), "hi ")
check("tap combining mark", run("cafe\u0301", "",
      [("down",), ("wait", 50), ("up",)]), "caf")

# ---------- (d) Popup: index hình học + ô mặc định dưới ngón ----------
def alt_index(raw_x, content_x, padding, cell, n):
    idx = math.floor((raw_x - (content_x + padding)) / cell)
    return max(0, min(idx, n - 1))

def alt_pick(anchor_center, alternates, screen=360):
    n = len(alternates)
    cell = min(56, (screen - 8) / n)
    row_w = cell * n + 8
    desired = anchor_center - 4 - cell / 2
    start = max(0, min(desired, max(0, screen - row_w)))
    default_idx = max(0, min(
        math.floor((anchor_center - (start + 4)) / cell), n - 1))
    placed = [alternates[(i - default_idx) % n] for i in range(n)]
    return placed[alt_index(anchor_center, start, 4, cell, n)]

# density=2: padding 8px, cell 112px, popup dịch trái ở mép phải.
check("alt edge shifted first", alt_index(272 + 8 + 10, 272, 8, 112, 7), 0)
check("alt edge shifted last", alt_index(272 + 8 + 6 * 112 + 50, 272, 8, 112, 7), 6)
check("alt edge shifted mid", alt_index(272 + 8 + 3 * 112 + 50, 272, 8, 112, 7), 3)
check("alt padding boundary", alt_index(100 + 8 + 111, 100, 8, 112, 3), 0)
check("alt next cell", alt_index(100 + 8 + 112, 100, 8, 112, 3), 1)
check("alt clamp left", alt_index(0, 100, 8, 112, 3), 0)
check("alt clamp right", alt_index(9999, 100, 8, 112, 3), 2)
# Đứng yên long-press: ô mặc định dưới ngón kể cả mép phải
check("alt pick dot default", alt_pick(285, [",", "!", "?", ":", ";", "@", "…"]), ",")
check("alt pick paren default", alt_pick(306, ["[", "{", "<"]), "[")
check("alt pick comma default", alt_pick(75, [";", ":"]), ";")
check("alt pick single", alt_pick(342, ["0"]), "0")

# ---------- Strip + gợi ý cá nhân ----------
def strip_visible(mode_text, suggestions_allowed):
    return mode_text and suggestions_allowed

check("strip normal", strip_visible(True, True), True)
check("strip email/url/password", strip_visible(True, False), False)
check("strip media/search", strip_visible(False, True), False)

def personalized_shown(no_personalized):
    return not no_personalized

check("personalized normal field", personalized_shown(False), True)
check("personalized hidden incognito", personalized_shown(True), False)

# ---------- Nên sửa: acceptSuggestion theo Shift ----------
def cased(word, shift):
    if shift == "LOCKED":
        return word.upper()
    if shift == "ONCE":
        return word[0].upper() + word[1:]
    return word

check("suggest OFF", cased("cảm", "OFF"), "cảm")
check("suggest ONCE", cased("cảm", "ONCE"), "Cảm")
check("suggest LOCKED", cased("cảm", "LOCKED"), "CẢM")

# ---------- Nên sửa: auto-cap cần CAP_SENTENCES ----------
def auto_cap(cap_sentences, cap_words, before):
    stripped = before.rstrip(" \t")
    sentence = cap_sentences and (
        before == "" or before.endswith("\n") or
        (stripped != before and stripped and stripped[-1] in ".!?"))
    word = cap_words and (before == "" or before.endswith(" "))
    return sentence or word

check("autocap sentence flag start", auto_cap(True, False, ""), True)
check("autocap no flag start", auto_cap(False, False, ""), False)
check("autocap no flag after period", auto_cap(False, False, "xong. "), False)
check("autocap flag after period", auto_cap(True, False, "xong. "), True)
check("autocap words flag", auto_cap(False, True, "nguyen "), True)
check("autocap mid word", auto_cap(True, False, "xin ch"), False)
check("autocap two spaces", auto_cap(True, False, "xong.  "), True)

print(f"audit_v22_test: {passed} passed, {failed} failed")
raise SystemExit(1 if failed else 0)
