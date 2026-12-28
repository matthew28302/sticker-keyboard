# -*- coding: utf-8 -*-
"""
v4.7: khong go tieng Viet trong Firefox (user bao 20/12/2026).

Nguyen nhan audit:
1. Thanh dia chi/tim kiem trinh duyet khai TYPE_TEXT_VARIATION_URI
   (Firefox InlineAutocompleteEditText inputType=0x11, hint
   "Search or enter address"); co structured cu tat luon Telex.
   EditorFieldPolicy tach truc: URI bat Telex, van tat goi y/hoc
   tu/tu hoa/double-space. NO_SUGGESTIONS chi tat goi y.
2. Duoi autocomplete thanh dia chi bi boi den keo vung chon ra
   ngoai vung composing; guard cu chot buffer moi phim.
3. restartInput cung o (GeckoView) chot buffer giua am tiet;
   nay giu buffer khi danh tinh o khong doi + editor con chua
   dung chu dang compose.
4. Hint placeholder tim kiem nhac email/tai khoan tung tat Telex
   ca o tim vi quet chuoi con; nay chi nhan nhan ngan dang nhap.
5. Editor tu choi setComposingText (tra false, chu khong vao):
   kiem chung bang van ban truoc con tro roi commit-viet-lai.

Test nay mo phong editor Firefox/Gecko (thanh dia chi autocomplete,
form web, contenteditable khong candidates, TYPE_NULL -> restart
sang text, editor tu choi composing) bang mirror Python cua
policy/guard/service, harness Kotlin that cho
EditorFieldPolicy+ComposingEchoGuard+TelexEngine, va assert source
Service noi dung cac duong do. Chua may that/Firefox that.
Chay: python3 tests/firefox_v47_test.py
"""
import json
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from telex_test import (  # noqa: E402
    compose, backspace as telex_backspace, readopt_buffer,
)

ROOT = pathlib.Path(__file__).resolve().parent.parent
SVC = (ROOT / "app/src/main/java/com/meowlish/stickerkeyboard/"
       "StickerKeyboardService.kt").read_text()
POLICY = (ROOT / "app/src/main/java/com/meowlish/stickerkeyboard/"
          "EditorFieldPolicy.kt").read_text()
GUARD = (ROOT / "app/src/main/java/com/meowlish/stickerkeyboard/"
         "ComposingEchoGuard.kt").read_text()

passed = failed = 0


def check(name, cond, extra=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name, extra)


# --- Mirror EditorFieldPolicy ---
TEXT, NUMBER, PHONE, DATETIME = 1, 2, 3, 4
URI, EMAIL, PASSWORD, VISIBLE_PW = 0x10, 0x20, 0x80, 0x90
WEB_EDIT, WEB_EMAIL, WEB_PW = 0xA0, 0xD0, 0xE0
NO_SUGG = 0x80000
USERNAME_KW = ["username", "user name", "tên đăng nhập",
               "ten dang nhap", "tài khoản", "tai khoan",
               "email", "e-mail"]
SEARCH_WORDS = {"tìm", "tim", "search", "lọc", "loc", "filter"}


def username_like(hint):
    if not hint:
        return False
    norm = " ".join(hint.lower().replace(":", " ").split()).strip(".… ")
    for suffix in (" của bạn", " cua ban"):
        if norm.endswith(suffix):
            norm = norm[:-len(suffix)]
    words = norm.split(" ")
    if len(words) > 6 or any(w.strip(",;") in SEARCH_WORDS for w in words):
        return False
    return any(
        norm == kw or norm.startswith(kw + " ")
        or norm.endswith(" " + kw)
        or any(norm.startswith(p + kw)
               for p in ("nhập ", "nhap ", "enter ", "your "))
        for kw in USERNAME_KW)


def classify(input_type, hint=None):
    """(password, telex, suggestions, structured)"""
    if input_type is None:
        return (False, True, False, False)
    cls, var = input_type & 0xF, input_type & 0xFF0
    password = (cls == TEXT and var in (PASSWORD, VISIBLE_PW, WEB_PW)) or \
        (cls == NUMBER and var == 0x10)
    if password or cls != TEXT:
        return (password, False, False, True)
    if var in (EMAIL, WEB_EMAIL) or username_like(hint):
        return (False, False, False, True)
    if var == URI:
        return (False, True, False, True)
    return (False, True, not (input_type & NO_SUGG), False)


# --- Mirror ComposingEchoGuard ---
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


def is_autocomplete_suffix(composed_len, known, sel_start, sel_end):
    if composed_len <= 0 or known < 0 or sel_start < 0 \
            or sel_end <= sel_start:
        return False
    return sel_start >= known and sel_end > known + composed_len


def should_finish(raw_len, composed_len, known, sel_start, sel_end,
                  cand_start, cand_end):
    if raw_len <= 0:
        return False
    if sel_start < 0 or sel_end < 0:
        return False
    start = region_start_after(known, cand_start, cand_end,
                               composed_len, sel_start, sel_end)
    if start < 0:
        return False
    anchor, sel_end2 = min(sel_start, sel_end), max(sel_start, sel_end)
    if cand_start >= 0 and cand_end <= start and \
            cand_start <= anchor <= cand_end:
        return False
    expected_end = max(cand_end, start + composed_len) \
        if cand_start == start else start + composed_len
    if anchor < start or anchor > expected_end:
        return True
    if sel_end2 <= expected_end:
        return False
    if anchor == expected_end:
        return False
    if cand_start == start and start <= cand_end < expected_end \
            and anchor <= cand_end:
        return False
    return True


# --- Mo phong editor + Service ---
class FakeEditor:
    """Editor kieu trinh duyet: text + con tro + vung composing +
    duoi autocomplete bi boi den sau con tro (thanh dia chi)."""

    def __init__(self, autocomplete=None, reject_composing=False,
                 report_candidates=True):
        self.text = ""
        self.cursor = 0
        self.comp = None          # (start, end) vung composing
        self.suffix = ""          # duoi autocomplete dang chon
        self.manual_sel = None    # (start, end) boi den tay
        self.autocomplete = autocomplete or (lambda typed: "")
        self.reject_composing = reject_composing
        self.report_candidates = report_candidates

    def _drop_suffix(self):
        if self.suffix:
            self.text = self.text[:self.cursor] + \
                self.text[self.cursor + len(self.suffix):]
            self.suffix = ""

    def _refresh_suffix(self):
        self._drop_suffix()
        typed = self.text[:self.cursor]
        suffix = self.autocomplete(typed)
        if suffix:
            self.text = typed + suffix + self.text[self.cursor:]
            self.suffix = suffix

    def set_composing(self, composed):
        if self.reject_composing:
            return False
        self._drop_suffix()
        if self.comp:
            start, end = self.comp
            self.text = self.text[:start] + composed + self.text[end:]
            self.comp = (start, start + len(composed))
        else:
            start = self.cursor
            self.text = self.text[:start] + composed + self.text[start:]
            self.comp = (start, start + len(composed))
        self.cursor = self.comp[1]
        self._refresh_suffix()
        return True

    def commit(self, text):
        self._drop_suffix()
        if self.comp:
            start, end = self.comp
            self.text = self.text[:start] + text + self.text[end:]
            self.cursor = start + len(text)
            self.comp = None
        else:
            self.text = self.text[:self.cursor] + text + \
                self.text[self.cursor:]
            self.cursor += len(text)
        self._refresh_suffix()
        return True

    def finish_composing(self):
        self.comp = None
        return True

    def delete_surrounding(self, left):
        self._drop_suffix()
        left = min(left, self.cursor)
        if self.comp:
            start, end = self.comp
            self.comp = (start, max(start, end - left))
        self.text = self.text[:self.cursor - left] + \
            self.text[self.cursor:]
        self.cursor -= left
        return True

    def text_before(self, n):
        return self.text[max(0, self.cursor - n):self.cursor]

    def selection(self):
        if self.manual_sel is not None:
            return self.manual_sel
        return self.cursor, self.cursor + len(self.suffix)

    def delete_range(self, start, end):
        self.text = self.text[:start] + self.text[end:]
        self.cursor = start
        self.manual_sel = None
        self.suffix = ""
        self.comp = None
        self._refresh_suffix()
        return True

    def delete_composing_word(self):
        self._drop_suffix()
        if self.comp:
            start, end = self.comp
            self.text = self.text[:start] + self.text[end:]
            self.cursor = start
            self.comp = None
        self._refresh_suffix()
        return True

    def candidates(self):
        if not self.report_candidates or not self.comp:
            return -1, -1
        return self.comp


class SimKeyboard:
    """Mirror duong go Service v4.7: policy, buffer, echo guard,
    restart cung o, fallback viet-lai khi editor tu choi composing."""

    def __init__(self, editor, input_type, hint=None, package="org.mozilla.firefox"):
        self.editor = editor
        self.input_type = input_type
        self.hint = hint
        self.package = package
        self.buffer = ""
        self.region_start = -1
        self.rewrite = False
        self.committed_text = ""
        self.identity = self._identity()
        self.sel_override = None  # vung chon echo tre da theo doi
        # v6.2 mirror DEL xoa ky tu hien thi + khoa literal
        # tien to (Service backspaceTelexBuffer), thay
        # telex_backspace tho cu (tieengs DEL ra tieng).
        self.locked = None
        self.snap = None  # [buffer, display, deleted_tail, typed]
        self.typed = ""

    def _identity(self):
        return f"{self.package}|{self.input_type}|{self.hint or ''}"

    @property
    def policy(self):
        return classify(self.input_type, self.hint)

    def composed(self):
        if self.locked is not None:
            return self.locked + self.typed
        return compose(self.buffer) if self.buffer else ""

    def _echo(self):
        if not self.buffer:
            return
        sel_start, sel_end = self.editor.selection()
        cand_start, cand_end = self.editor.candidates()
        if should_finish(len(self.buffer), len(self.composed()),
                         self.region_start, sel_start, sel_end,
                         cand_start, cand_end):
            self._finish_keep()
        else:
            self.region_start = region_start_after(
                self.region_start, cand_start, cand_end,
                len(self.composed()), sel_start, sel_end)

    def _finish_keep(self):
        if self.buffer and not self.rewrite:
            self.editor.finish_composing()
        self.buffer = ""
        self.locked = None
        self.snap = None
        self.typed = ""
        self.region_start = -1
        self.committed_text = ""

    def _rewrite(self, composed):
        if self.committed_text:
            self.editor.delete_surrounding(len(self.committed_text))
        self.committed_text = composed if self.editor.commit(composed) else ""

    def _update_composing(self):
        if not self.buffer:
            if self.rewrite:
                if self.committed_text:
                    self.editor.delete_surrounding(
                        len(self.committed_text))
                self.committed_text = ""
            else:
                self.editor.set_composing("")
                self.editor.finish_composing()
                self.committed_text = ""
            self.region_start = -1
            return
        composed = self.composed()
        if self.rewrite:
            self._rewrite(composed)
            return
        previous = self.committed_text
        if self.editor.set_composing(composed):
            self.committed_text = composed
            return
        before = self.editor.text_before(
            max(len(composed), len(previous)))
        if before.endswith(composed):
            self.committed_text = composed
            return
        self.rewrite = True
        self.committed_text = previous if previous and \
            before.endswith(previous) else ""
        self._rewrite(composed)

    def type(self, seq):
        for ch in seq:
            if ch == " ":
                self.space()
            else:
                self.key(ch)

    def has_autocomplete_suffix(self):
        if not self.buffer:
            return False
        sel_start, sel_end = self.sel_override or \
            self.editor.selection()
        if sel_start >= 0 and sel_end <= sel_start:
            return False
        composed = self.composed()
        if is_autocomplete_suffix(len(composed), self.region_start,
                                  sel_start, sel_end):
            return True
        selected = self.editor.text[sel_start:sel_end] \
            if 0 <= sel_start < sel_end <= len(self.editor.text) \
            else ""
        if not selected:
            return False
        if self.editor.text_before(len(composed)) != composed:
            return False
        if self.region_start < 0 and sel_start >= len(composed):
            self.region_start = sel_start - len(composed)
        return True

    def selected_length(self):
        sel_start, sel_end = self.sel_override or \
            self.editor.selection()
        if sel_start >= 0 and sel_start == sel_end:
            return None
        if self.has_autocomplete_suffix():
            return None
        if sel_end > sel_start:
            return sel_end - sel_start
        return None

    def delete_selected(self):
        count = self.selected_length()
        if count is None:
            return None
        if self.buffer:
            if not self.rewrite:
                self.editor.finish_composing()
            self.buffer = ""
            self.region_start = -1
            self.committed_text = ""
        sel_start, sel_end = self.editor.selection()
        self.editor.delete_range(sel_start, sel_end)
        self.sel_override = None
        return count

    def manual_select(self, start, end):
        self.editor.suffix = ""
        self.editor.manual_sel = (start, end)
        self.editor.cursor = start
        self._echo()

    def try_readopt(self, ch):
        if ch.lower() not in "sfrxjwzaeod":
            return False
        before = self.editor.text_before(24)
        start = len(before)
        while start > 0 and before[start - 1].isalpha():
            start -= 1
        word = before[start:]
        if not word or len(word) > 10:
            return False
        if start > 0 and (before[start - 1].isalnum()
                          or before[start - 1] in "_.@"):
            return False
        raw_after = readopt_buffer(word, ch)
        if raw_after is None:
            return False
        sel_start, sel_end = self.editor.selection()
        selected = self.editor.text[sel_start:sel_end] \
            if sel_end > sel_start else ""
        if selected:
            coda = word[-1].lower() in "bcdfghjklmnpqrstvwxzđ"
            if not (selected[0].isspace()
                    or (selected[0].isalpha() and coda)):
                return False
        manual = self.editor.manual_sel is not None
        self.editor.delete_surrounding(len(word))
        if manual and selected:
            cursor = self.editor.cursor
            self.editor.text = self.editor.text[:cursor] + \
                self.editor.text[cursor + len(selected):]
            self.editor.manual_sel = None
        self.buffer = raw_after
        self.region_start = -1
        self.committed_text = ""
        return True

    def key(self, ch):
        _, telex, _, _ = self.policy
        if not telex:
            self.editor.commit(ch)
            return
        if not self.buffer and self.try_readopt(ch):
            self._update_composing()
            self._echo()
            return
        if not self.buffer and self.editor.manual_sel is not None:
            sel_start, sel_end = self.editor.manual_sel
            self.editor.delete_range(sel_start, sel_end)
        if self.snap is not None:
            tail = self.snap[2]
            if tail.startswith(self.typed + ch):
                self.typed += ch
                if self.typed == tail:
                    self.buffer = self.snap[0]
                    self.locked = None
                    self.snap = None
                    self.typed = ""
                self._update_composing()
                self._echo()
                return
            self.buffer = (self.locked or "") + self.typed + ch
            self.locked = None
            self.snap = None
            self.typed = ""
            self._update_composing()
            self._echo()
            return
        self.buffer += ch
        self._update_composing()
        self._echo()

    def space(self):
        if self.buffer:
            word = self.composed()
            if self.rewrite:
                if word != self.committed_text:
                    self._rewrite(word)
            else:
                self.editor.commit(word)
            self.buffer = ""
            self.locked = None
            self.snap = None
            self.typed = ""
            self.region_start = -1
            self.committed_text = ""
        self.editor.commit(" ")
        self._echo()

    def backspace(self):
        if self.delete_selected() is not None:
            return
        self.sel_override = None
        if self.snap is not None and self.typed:
            self.typed = self.typed[:-1]
            self._update_composing()
            self._echo()
        elif self.locked:
            self.snap[2] = self.locked[-1] + self.snap[2]
            self.locked = self.locked[:-1]
            self.buffer = self.locked
            if not self.locked:
                self.locked = None
                self.snap = None
                self.buffer = ""
            self._update_composing()
            self._echo()
        elif self.buffer:
            disp = self.composed()
            self.snap = [self.buffer, disp, disp[-1:], ""]
            self.locked = disp[:-1]
            self.buffer = self.locked
            if not self.locked:
                self.locked = None
                self.snap = None
                self.buffer = ""
            self._update_composing()
            self._echo()
        else:
            self.editor.delete_surrounding(1)

    def delete_word(self):
        if self.delete_selected() is not None:
            return
        self.sel_override = None
        if self.buffer:
            if self.rewrite:
                if self.committed_text:
                    self.editor.delete_surrounding(
                        len(self.committed_text))
            else:
                self.editor.delete_composing_word()
            self.buffer = ""
            self.region_start = -1
            self.committed_text = ""
            return
        before = self.editor.text_before(64)
        end = len(before)
        while end > 0 and before[end - 1] in " \t":
            end -= 1
        while end > 0 and before[end - 1] not in " \t\n\r":
            end -= 1
        self.editor.delete_surrounding(len(before) - end)

    def hold_delete(self, steps):
        for _ in range(steps):
            self.backspace()

    def delete_snapshot(self):
        selected = self.selected_length()
        if selected is not None:
            return selected, True
        if self.buffer:
            length = len(self.composed())
            return length, length == 1
        before = self.editor.text_before(64)
        end = len(before)
        while end > 0 and before[end - 1] in " \t":
            end -= 1
        while end > 0 and before[end - 1] not in " \t\n\r":
            end -= 1
        return len(before) - end, False

    def start_input(self, restarting=False, input_type=None,
                    hint=None, package=None):
        """onStartInput khong kem onStartInputView: cung danh
        tinh + editor con chua chu composing thi giu buffer
        VA trang thai viet-lai; khong giu buffer thi reset."""
        new_type = self.input_type if input_type is None else input_type
        new_hint = self.hint if hint is None else hint
        new_pkg = self.package if package is None else package
        identity = f"{new_pkg}|{new_type}|{new_hint or ''}"
        if not restarting:
            composed = self.composed()
            keep = bool(self.buffer) and identity == self.identity \
                and self.editor.text_before(len(composed)) == composed
            if self.buffer and not keep:
                self._finish_keep()
            if not keep:
                self.rewrite = False
                self.committed_text = ""
            self.identity = identity
        self.input_type, self.hint, self.package = \
            new_type, new_hint, new_pkg

    def restart(self, input_type=None, hint=None, package=None):
        """restartInput: cung danh tinh giu buffer neu editor con
        chua dung chu dang compose; doi danh tinh chot buffer."""
        new_type = self.input_type if input_type is None else input_type
        new_hint = self.hint if hint is None else hint
        new_pkg = self.package if package is None else package
        identity = f"{new_pkg}|{new_type}|{new_hint or ''}"
        if identity == self.identity:
            if self.buffer:
                composed = self.composed()
                if self.editor.text_before(len(composed)) != composed:
                    self._finish_keep()
                    self.rewrite = False
                    self.committed_text = ""
        else:
            self._finish_keep()
            self.rewrite = False
            self.committed_text = ""
        self.input_type, self.hint, self.package = new_type, new_hint, new_pkg
        self.identity = identity

    def display(self):
        return self.editor.text[:self.editor.cursor]


# 1. Thanh dia chi Firefox URI + autocomplete boi den duoi goi y.
def address_autocomplete(typed):
    for full in ("tiếng việt", "thời tiết hôm nay", "google.com"):
        if full.startswith(typed) and len(typed) >= 2 and typed != full:
            return full[len(typed):]
    return ""


ed = FakeEditor(autocomplete=address_autocomplete)
kb = SimKeyboard(ed, 0x11, "Search or enter address")
kb.type("tieengs vieetj")
check("address bar URI go tieng Viet", kb.display() == "tiếng việt",
      kb.display())
check("address bar autocomplete khong chot buffer",
      ed.text.startswith("tiếng việt"), ed.text)

ed = FakeEditor(autocomplete=address_autocomplete)
kb = SimKeyboard(ed, 0x11 | NO_SUGG, "Search or enter address")
kb.type("thowif tieets")
check("private address URI+NO_SUGGESTIONS", kb.display() == "thời tiết",
      kb.display())

# Domain cau truc la giu nguyen trong thanh dia chi.
ed = FakeEditor(autocomplete=address_autocomplete)
kb = SimKeyboard(ed, 0x11, "Search or enter address")
kb.type("google")
check("address google nguyen van", kb.display() == "google", kb.display())

# 1b. Tester v4.7 Ca1: duoi autocomplete boi den, DEL/vuot/
# giu xoa khong an duoi, khong giet buffer; boi den tay khac.
ed = FakeEditor(autocomplete=address_autocomplete)
kb = SimKeyboard(ed, 0x11, "Search or enter address")
kb.type("tieengs")
check("Ca1 suffix dang boi den", ed.suffix == " việt"
      and ed.selection() == (5, 10), f"{ed.text!r} {ed.selection()}")
check("Ca1 snapshot don vi la am tiet, khong phai duoi",
      kb.delete_snapshot() == (5, False), kb.delete_snapshot())
kb.backspace()
check("Ca1 DEL tieng -> tien", kb.display() == "tiến", kb.display())
check("Ca1 DEL buffer con song", bool(kb.buffer)
      and kb.composed() == "tiến", kb.buffer)
kb.type("g")
check("Ca1 go lai g ra tieng", kb.display() == "tiếng", kb.display())

# Giu xoa lien tuc qua duoi autocomplete moi lan.
ed = FakeEditor(autocomplete=address_autocomplete)
kb = SimKeyboard(ed, 0x11, "Search or enter address")
kb.type("tieengs")
kb.hold_delete(2)
check("Ca1 giu xoa 2 nhip tieng -> tie", kb.display() == "tiế",
      kb.display())
check("Ca1 giu xoa buffer con song", bool(kb.buffer), kb.buffer)
kb.hold_delete(3)
check("Ca1 giu xoa het am tiet", kb.display() == "", kb.display())

# Vuot xoa tu: xoa am tiet composing, khong an duoi, giu tu truoc.
ed = FakeEditor(autocomplete=lambda typed: " việt"
                if typed.endswith("tiếng") else "")
kb = SimKeyboard(ed, 0x11, "Search or enter address")
kb.type("xin tieengs")
check("Ca1 truoc vuot co duoi", ed.suffix == " việt", ed.text)
kb.delete_word()
check("Ca1 vuot xoa tieng giu xin", kb.display() == "xin ",
      kb.display())
check("Ca1 vuot buffer het", not kb.buffer, kb.buffer)

# Echo tre vung chon duoi (neo trong vung cu / sau vung da co)
# van la duoi autocomplete, DEL xoa chu composing.
check("guard suffix neo cuoi vung",
      is_autocomplete_suffix(5, 0, 5, 11))
check("guard suffix echo tre neo trong",
      is_autocomplete_suffix(5, 0, 3, 9))
check("guard suffix echo tre sau vung co",
      is_autocomplete_suffix(4, 0, 5, 11))
check("guard boi den trong vung khong phai duoi",
      not is_autocomplete_suffix(5, 0, 2, 5))
check("guard boi den tron vung khong phai duoi",
      not is_autocomplete_suffix(5, 0, 0, 5))
check("guard boi den truoc vung khong phai duoi",
      not is_autocomplete_suffix(5, 6, 0, 12))
check("guard chua biet vung khong ket luan hinh hoc",
      not is_autocomplete_suffix(5, -1, 5, 11))
ed = FakeEditor(autocomplete=address_autocomplete)
kb = SimKeyboard(ed, 0x11, "Search or enter address")
kb.type("tieengs")
kb.sel_override = (3, 9)
kb.backspace()
check("Ca1 DEL echo tre duoi van tien", kb.display() == "tiến",
      kb.display())
# Chua biet diem dau vung: kiem chung chu truoc neo chon.
ed = FakeEditor(autocomplete=address_autocomplete)
kb = SimKeyboard(ed, 0x11, "Search or enter address")
kb.type("tieengs")
kb.region_start = -1
check("Ca1 snapshot chua biet vung la am tiet",
      kb.delete_snapshot() == (5, False), kb.delete_snapshot())
kb.backspace()
check("Ca1 DEL chua biet vung van tien", kb.display() == "tiến",
      kb.display())
check("Ca1 hoc lai diem dau vung", kb.region_start == 0,
      kb.region_start)

# Editor tu choi composing + duoi autocomplete: DEL van xoa
# chu viet-lai phia truoc, buffer song.
ed = FakeEditor(autocomplete=address_autocomplete,
                reject_composing=True)
kb = SimKeyboard(ed, 0x11, "Search or enter address")
kb.type("tieengs")
check("Ca1 rewrite + duoi autocomplete", kb.rewrite
      and ed.suffix == " việt", f"{kb.rewrite} {ed.text!r}")
kb.backspace()
check("Ca1 rewrite DEL tieng -> tien", kb.display() == "tiến",
      kb.display())
kb.type("g")
check("Ca1 rewrite go lai tieng", kb.display() == "tiếng",
      kb.display())

# Boi den tay tu trong vung ra ngoai: chot buffer, DEL xoa
# dung vung chon tay.
ed = FakeEditor(autocomplete=address_autocomplete)
kb = SimKeyboard(ed, 0x11, "Search or enter address")
kb.type("tieengs")
kb.manual_select(2, 10)
check("Ca1 boi den tay ra ngoai chot buffer", not kb.buffer,
      kb.buffer)
kb.backspace()
# Xoa xong con "ti", thanh dia chi tu dien lai duoi goi y.
check("Ca1 DEL xoa vung boi den tay", kb.display() == "ti"
      and ed.suffix == "ếng việt", f"{ed.text!r} {ed.suffix!r}")

# Boi den tay trong/trọn vung composing: DEL xoa vung chon.
ed = FakeEditor(autocomplete=address_autocomplete)
kb = SimKeyboard(ed, 0x11, "Search or enter address")
kb.type("tieengs")
kb.manual_select(0, 5)
kb.backspace()
check("Ca1 DEL boi den tron tieng", ed.text == " việt", ed.text)
check("Ca1 boi den tron buffer het", not kb.buffer, kb.buffer)

# Boi den tay khong composing: DEL/vuot xoa vung chon nhu v3.8.
ed = FakeEditor()
ed.text = "xin chao ban"
ed.cursor = 4
kb = SimKeyboard(ed, TEXT)
kb.manual_select(4, 8)
check("Ca1 snapshot boi den tay", kb.delete_snapshot() == (4, True),
      kb.delete_snapshot())
kb.backspace()
check("Ca1 DEL boi den tay khong composing",
      ed.text == "xin  ban", ed.text)

# Readopt qua duoi autocomplete: chu da chot + duoi boi den,
# phim dau nap lai chu truoc neo chon.
ed = FakeEditor(autocomplete=lambda typed: "g việt"
                if typed == "tiến" else " việt"
                if typed in ("tiếng", "tiềng") else "")
ed.text = "tiếng việt"
ed.cursor = 4
ed.suffix = "g việt"
kb = SimKeyboard(ed, 0x11, "Search or enter address")
kb.type("f")
check("Ca1 readopt tien + f qua duoi g", kb.display() == "tiền",
      kb.display())
check("Ca1 readopt buffer song", bool(kb.buffer), kb.buffer)
kb.backspace()
check("Ca1 sau readopt DEL tien -> tie", kb.display() == "tiề",
      kb.display())
kb.type("n")
check("Ca1 go lai n ra tien", kb.display() == "tiền", kb.display())

ed = FakeEditor(autocomplete=lambda typed: " việt"
                if typed in ("tiếng", "tiềng") else "")
ed.text = "tiếng việt"
ed.cursor = 5
ed.suffix = " việt"
kb = SimKeyboard(ed, 0x11, "Search or enter address")
kb.type("f")
check("Ca1 readopt tieng + f qua duoi space",
      kb.display() == "tiềng", kb.display())

# Boi den tay trong chu: phim dau khong readopt, thay vung chon.
ed = FakeEditor()
ed.text = "tiếng việt"
ed.cursor = 3
kb = SimKeyboard(ed, TEXT)
kb.manual_select(3, 5)
kb.type("f")
check("Ca1 boi den tay trong chu khong readopt",
      kb.display() == "tiếf", kb.display())

# 2. Form web GeckoView + contenteditable khong candidates.
for name, itype, hint, report in [
    ("web form", TEXT | WEB_EDIT, None, True),
    ("web search NO_SUGGESTIONS", TEXT | NO_SUGG, "Tìm kiếm", True),
    ("contenteditable", TEXT, None, False),
    ("textarea multiline", TEXT | 0x20000, None, False),
    ("search hint email", TEXT, "Tìm kiếm theo tên, email hoặc tài khoản", True),
]:
    ed = FakeEditor(report_candidates=report)
    kb = SimKeyboard(ed, itype, hint)
    kb.type("tieengs vieetj")
    check(f"{name} go tieng Viet", kb.display() == "tiếng việt",
          kb.display())

# 3. restartInput cung o giua am tiet (GeckoView dong bo lai).
ed = FakeEditor()
kb = SimKeyboard(ed, TEXT | WEB_EDIT)
kb.type("tiee")
kb.restart()
kb.type("ngs vieetj")
check("restart cung o giu buffer", kb.display() == "tiếng việt",
      kb.display())

# restart doi loai o (text -> email): chot chu cu, phim sau literal.
ed = FakeEditor()
kb = SimKeyboard(ed, TEXT)
kb.type("tiee")
kb.restart(input_type=TEXT | EMAIL)
kb.type("ngs")
check("restart sang email chot + literal",
      kb.display() == "tiêngs", kb.display())

# TYPE_NULL (Gecko chua focus editor) -> restart sang text.
ed = FakeEditor()
kb = SimKeyboard(ed, 0)
kb.type("ab")
kb.restart(input_type=TEXT | WEB_EDIT)
kb.type(" tieengs")
check("TYPE_NULL literal roi restart text Telex",
      kb.display() == "ab tiếng", kb.display())

# 4. Editor tu choi composing: fallback viet-lai, xoa/go lai.
ed = FakeEditor(reject_composing=True)
kb = SimKeyboard(ed, TEXT | WEB_EDIT)
kb.type("tieengs vieetj")
check("editor tu choi composing van co dau",
      kb.display() == "tiếng việt", kb.display())
check("fallback rewrite bat", kb.rewrite)
kb.backspace()
check("rewrite backspace xoa ky tu co dau",
      kb.display() == "tiếng việ", kb.display())
kb.type("t")
check("rewrite go lai sau xoa", kb.display() == "tiếng việt",
      kb.display())

# Editor bat dau tu choi giua am tiet, giu chu cu trong editor.
class RejectAfter(FakeEditor):
    def set_composing(self, composed):
        if len(composed) > 2:
            return False
        return super().set_composing(composed)


ed = RejectAfter()
kb = SimKeyboard(ed, TEXT)
kb.type("tieengs")
check("tu choi giua am tiet khong nhan doi",
      kb.display() == "tiếng", kb.display())

# 4b. Tester v4.7 Ca2: editor tu choi composing, doi o cung
# danh tinh qua onStartInput khong kem onStartInputView.
# Giu buffer thi giu trang thai viet-lai, khong nhan doi.
ed = FakeEditor(reject_composing=True)
kb = SimKeyboard(ed, TEXT | WEB_EDIT)
kb.type("tiee")
check("Ca2 truoc doi o tie", kb.display() == "tiê", kb.display())
check("Ca2 rewrite bat + nho chu cu",
      kb.rewrite and kb.committed_text == "tiê",
      f"{kb.rewrite} {kb.committed_text!r}")
kb.start_input()
check("Ca2 onStartInput cung danh tinh giu buffer",
      bool(kb.buffer) and kb.composed() == "tiê", kb.buffer)
check("Ca2 giu trang thai viet-lai",
      kb.rewrite and kb.committed_text == "tiê",
      f"{kb.rewrite} {kb.committed_text!r}")
kb.type("ngs")
check("Ca2 go tiep tieng khong nhan doi",
      kb.display() == "tiếng", kb.display())

# restarting=true cung danh tinh: giu nguyen moi trang thai.
ed = FakeEditor(reject_composing=True)
kb = SimKeyboard(ed, TEXT | WEB_EDIT)
kb.type("tiee")
kb.start_input(restarting=True)
kb.type("ngs")
check("Ca2 restarting giu rewrite khong nhan doi",
      kb.display() == "tiếng", kb.display())

# Composing thuong (editor nhan composing) qua onStartInput
# cung danh tinh: giu buffer + chu da hien, go tiep binh thuong.
ed = FakeEditor()
kb = SimKeyboard(ed, TEXT | WEB_EDIT)
kb.type("tiee")
kb.start_input()
check("Ca2 composing thuong giu buffer",
      bool(kb.buffer) and kb.committed_text == "tiê",
      f"{kb.buffer!r} {kb.committed_text!r}")
kb.type("ngs")
check("Ca2 composing thuong go tiep tieng",
      kb.display() == "tiếng", kb.display())

# Cung danh tinh nhung editor khong con chua chu composing
# (o khac trung danh tinh): chot + reset, khong mang am tiet sang.
ed = FakeEditor(reject_composing=True)
kb = SimKeyboard(ed, TEXT | WEB_EDIT)
kb.type("tiee")
ed.text = "abc"
ed.cursor = 3
ed.comp = None
kb.start_input()
check("Ca2 noi dung khac chot buffer", not kb.buffer, kb.buffer)
check("Ca2 noi dung khac reset rewrite",
      not kb.rewrite and kb.committed_text == "",
      f"{kb.rewrite} {kb.committed_text!r}")
kb.type("ngs")
check("Ca2 o moi khong nhan doi tieng",
      kb.display() == "abcngs", kb.display())

# Doi danh tinh: chot chu cu + reset rewrite.
ed = FakeEditor(reject_composing=True)
kb = SimKeyboard(ed, TEXT | WEB_EDIT)
kb.type("tiee")
kb.start_input(hint="Other field")
check("Ca2 doi danh tinh chot + reset",
      not kb.buffer and not kb.rewrite and kb.display() == "tiê",
      f"{kb.buffer!r} {kb.rewrite} {kb.display()!r}")
kb.type("ngs")
check("Ca2 sau doi danh tinh khong nhan doi",
      kb.display() == "tiêngs", kb.display())

# Buffer trong cung danh tinh: reset rewrite phien cu, go lai
# van tu phat hien editor tu choi composing.
ed = FakeEditor(reject_composing=True)
kb = SimKeyboard(ed, TEXT | WEB_EDIT)
kb.type("tieengs ")
check("Ca2 chot space rewrite con bat", kb.rewrite)
kb.start_input()
check("Ca2 buffer trong reset rewrite", not kb.rewrite)
kb.type("tieengs")
check("Ca2 go lai sau reset van tieng",
      kb.display() == "tiếng tiếng", kb.display())

# 5. Mat khau/email/username literal, khong dau.
for name, itype, hint in [
    ("password", TEXT | PASSWORD, None),
    ("web password", TEXT | WEB_PW, None),
    ("email", TEXT | EMAIL, None),
    ("web email", TEXT | WEB_EMAIL, None),
    ("username hint", TEXT, "Tên đăng nhập"),
    ("number", NUMBER, None),
]:
    ed = FakeEditor()
    kb = SimKeyboard(ed, itype, hint)
    kb.type("maisa")
    check(f"{name} literal maisa", kb.display() == "maisa", kb.display())

# 6. Policy matrix mirror.
check("policy URI", classify(0x11, "Search or enter address")
      == (False, True, False, True))
check("policy NO_SUGGESTIONS", classify(TEXT | NO_SUGG)
      == (False, True, False, False))
check("policy null info", classify(None) == (False, True, False, False))
check("policy TYPE_NULL", classify(0) == (False, False, False, True))
check("hint search email khong username",
      not username_like("Tìm kiếm theo tên, email hoặc tài khoản"))
check("hint email dang nhap", username_like("Email hoặc số điện thoại"))
check("hint dia chi email cua ban",
      username_like("Địa chỉ email của bạn"))

# 7. Assert source Service/Policy/Guard noi dung duong tren.
check("source policy URI telex",
      "TYPE_TEXT_VARIATION_URI" in POLICY and "telexAllowed = true" in POLICY)
check("source onTextKey theo telexAllowed",
      "!isTelexAllowedField()" in SVC
      and "isPasswordField() || isStructuredField()" not in SVC)
check("source onStartInput phan loai lai",
      "override fun onStartInput(" in SVC and "fieldCacheKey = null" in SVC)
check("source restart cung o giu buffer",
      "sameEditorRestart" in SVC and "lastEditorIdentity" in SVC)
check("source setComposing return + rewrite fallback",
      "composingRewriteMode" in SVC
      and "rewriteComposingInEditor" in SVC
      and "if (ic.setComposingText(composed, 1))" in SVC)
check("source guard autocomplete suffix",
      "autocomplete" in GUARD and "anchor == expectedEnd" in GUARD)
check("source guard isAutocompleteSuffixSelection",
      "fun isAutocompleteSuffixSelection" in GUARD
      and "selEnd > composingEnd" in GUARD)
check("source selectedTextLength bo qua duoi autocomplete",
      "hasAutocompleteSuffixSelection(ic)) return null" in SVC)
check("source DEL/vuot/g snapshot qua selectedTextLength",
      SVC.count("deleteSelectedText(ic)") >= 2
      and "selectedTextLength(it)" in SVC)
check("source readopt qua duoi autocomplete",
      "autocompleteSuffix" in SVC and "wordEndsWithCoda" in SVC)
on_start_input = SVC.split("override fun onStartInput(")[1] \
    .split("override fun onStartInputView(")[0]
check("source onStartInput giu rewrite khi giu buffer",
      "keepBuffer" in on_start_input
      and "if (!keepBuffer)" in on_start_input
      and "editorStillContainsComposing()" in on_start_input)
check("source onStartInput khong reset rewrite vo dieu kien",
      "composingRewriteMode = false\n            composingCommittedText"
      not in on_start_input)
check("source khong va rieng package Firefox",
      "org.mozilla" not in SVC and "mozilla" not in SVC.lower()
      and "packageName ==" not in SVC)

# 8. Version/update/manifest.
gradle = (ROOT / "app/build.gradle.kts").read_text()
check("version 48/6.2", "versionCode = 48" in gradle
      and 'versionName = "6.2"' in gradle)
update = json.loads((ROOT / "update.json").read_text())
check("update.json OTA hop le (v6.2: giu ban da phat hanh)",
      0 < update.get("versionCode", 0) <= 48
      and update.get("versionName") in update.get("apkUrl", "")
      and len(update.get("sha256", "")) == 64
      and update.get("sizeBytes", 0) > 0)
manifest = (ROOT / "make_manifest_v47.py").read_text()
check("manifest v47 loai update.json",
      '"update.json"' not in manifest.split("FILES = [")[1]
      .split("]")[0])
status = (ROOT / "STATUS.md").read_text()
check("STATUS co muc v4.7 Firefox (lich su)",
      "v4.7" in status and "Firefox" in status)

# 9. Harness Kotlin that: policy + guard + engine.
ANDROID_BUILD = pathlib.Path.home() / "workspace/.android-build"
GRADLE_LIB = ANDROID_BUILD / "gradle-8.7/lib"
TOOLS = pathlib.Path("/tmp/maker-tools")


def _jar(env_name, *candidates):
    if os.environ.get(env_name):
        return os.environ[env_name]
    for c in candidates:
        if pathlib.Path(c).exists():
            return str(c)
    return None


java = os.environ.get("MAKER_JAVA") or shutil.which("java") or (
    str(ANDROID_BUILD / "jdk17/bin/java")
    if (ANDROID_BUILD / "jdk17/bin/java").exists() else None)
embeddable = _jar("MAKER_KOTLINC_JAR", TOOLS / "kotlin-embeddable.jar",
                  GRADLE_LIB / "kotlin-compiler-embeddable-1.9.22.jar")
stdlib = _jar("MAKER_STDLIB_JAR", TOOLS / "kotlin-stdlib.jar",
              GRADLE_LIB / "kotlin-stdlib-1.9.22.jar")
trove = _jar("MAKER_TROVE_JAR", TOOLS / "trove4j.jar",
             GRADLE_LIB / "trove4j-1.0.20200330.jar")
annotations = _jar("MAKER_ANNOTATIONS_JAR", TOOLS / "annotations.jar",
                   GRADLE_LIB / "annotations-24.0.1.jar")
base = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
sources = [base / "telex/TelexEngine.kt", base / "EditorFieldPolicy.kt",
           base / "ComposingEchoGuard.kt",
           ROOT / "tests/kotlin/FirefoxV47Harness.kt"]
if java and embeddable and stdlib and all(s.exists() for s in sources):
    with tempfile.TemporaryDirectory() as tmp:
        out = pathlib.Path(tmp) / "classes"
        out.mkdir()
        proc = subprocess.run(
            [java, "-cp",
             ":".join(x for x in (embeddable, stdlib, trove, annotations) if x),
             "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
             "-no-stdlib", "-cp", stdlib, "-d", str(out)]
            + [str(s) for s in sources],
            capture_output=True, text=True, timeout=600)
        check("bien dich harness Kotlin v4.7", proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}", "FirefoxV47HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness Kotlin v4.7 failures=0",
                  run.returncode == 0 and "failures=0" in run.stdout,
                  run.stdout + run.stderr)
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"\nfirefox_v47_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
