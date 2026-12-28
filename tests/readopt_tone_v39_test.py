#!/usr/bin/env python3
"""Test rieng mang go v3.9: them dau thoai mai vao chu da chot
truoc con tro (gi + cach + xoa cach + f = gi huyen; di chuyen
con tro ve cuoi chu roi bam phim bien doi Telex nao cung an,
khong autocorrect) + ho oa/oe/uy moc nang tha dau tu do
(hoawjc = hoac nang). Mirror engine lay tu telex_test.py,
mo phong editor co con tro theo StickerKeyboardService
(tryReadoptWordBeforeCursor), assert source Service/Engine.
"""
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from telex_test import (  # noqa: E402
    backspace, compose, is_literal_token, readopt_buffer, remove_tone,
)

ROOT = pathlib.Path(__file__).resolve().parent.parent
FAILURES = []
TOTAL = 0


def check(name, got, want):
    global TOTAL
    TOTAL += 1
    if got != want:
        FAILURES.append(f"{name}: duoc {got!r}, muon {want!r}")
        print(f"  FAIL {name}: {got!r} != {want!r}")


class EditorSim:
    """Editor + con tro + composing, mirror Service: space chot
    buffer, nhay con tro chot giu chu, buffer trong + phim bien
    doi thi nap lai chu truoc con tro (tru token cau truc
    chu/so/_/./@ dung truoc), z go dau, backspace xoa 1 ky tu
    hien thi / ky tu truoc con tro."""

    def __init__(self, text="", cursor=None):
        self.text = text
        self.cursor = len(text) if cursor is None else cursor
        self.composing = ""

    def display(self):
        shown = compose(self.composing) if self.composing else ""
        return self.text[:self.cursor] + shown + self.text[self.cursor:]

    def _commit(self):
        if self.composing:
            shown = compose(self.composing)
            self.text = (self.text[:self.cursor] + shown
                         + self.text[self.cursor:])
            self.cursor += len(shown)
            self.composing = ""

    def move_cursor(self, pos):
        self._commit()
        self.cursor = pos
        return self.display()

    def press(self, ch):
        if ch == " ":
            self._commit()
            self.text = (self.text[:self.cursor] + " "
                         + self.text[self.cursor:])
            self.cursor += 1
            return self.display()
        if ch in ".,!?;:":
            self._commit()
            self.text = (self.text[:self.cursor] + ch
                         + self.text[self.cursor:])
            self.cursor += 1
            return self.display()
        if not self.composing:
            i = self.cursor
            while i > 0 and self.text[i - 1].isalpha():
                i -= 1
            word = self.text[i:self.cursor]
            prev_ok = i == 0 or not (
                self.text[i - 1].isalnum() or self.text[i - 1] in "_.@")
            if word and len(word) <= 10 and prev_ok:
                raw_after = readopt_buffer(word, ch)
                if raw_after is not None:
                    self.text = self.text[:i] + self.text[self.cursor:]
                    self.cursor = i
                    self.composing = raw_after
                    return self.display()
        if ch in ("z", "Z"):
            without = remove_tone(self.composing)
            self.composing = without if without is not None \
                else self.composing + ch
        else:
            self.composing += ch
        return self.display()

    def type(self, s):
        for ch in s:
            self.press(ch)
        return self.display()

    def backspace_key(self):
        if self.composing:
            if is_literal_token(self.composing):
                self.composing = self.composing[:-1]
            else:
                self.composing = backspace(self.composing)
        elif self.cursor > 0:
            self.text = (self.text[:self.cursor - 1]
                         + self.text[self.cursor:])
            self.cursor -= 1
        return self.display()


def main():
    # --- hoawjc tung phim + ho oa/oe/uy moc nang tha tu do ---
    ed = EditorSim()
    steps = [ed.press(ch) for ch in "hoawjc"]
    check("hoawjc tung phim", steps,
          ["h", "ho", "hoa", "hoă", "hoặ", "hoặc"])
    for raw, want in [
            # oa + w + nang moi vi tri phim bien doi/phu am cuoi
            ("hoawjc", "hoặc"), ("hoajwc", "hoặc"), ("hoacwj", "hoặc"),
            ("hoacjw", "hoặc"), ("howajc", "howajc"), ("howjac", "howjac"),
            ("hoawcj", "hoặc"), ("hojacw", "hoặc"), ("hojawc", "hoặc"),
            ("hojwac", "hojwac"), ("howacj", "howacj"), ("hoajcw", "hoặc"),
            ("ngoawcj", "ngoặc"), ("choawtj", "choặt"),
            ("loawtj", "loặt"), ("xoawjn", "xoặn"),
            ("hoawcs", "hoắc"), ("xoawns", "xoắn"), ("xoaswn", "xoắn"),
            ("xoawn", "xoăn"), ("hoaw", "hoă"), ("how a".replace(" ", ""), "howa"),
            # oa/oe/uy du 5 dau, dau truoc/sau nguyen am cuoi deu an
            ("hoas", "hoá"), ("hosa", "hoá"), ("hoaf", "hoà"),
            ("hofa", "hoà"), ("hoar", "hoả"), ("hora", "hoả"),
            ("hoax", "hoã"), ("hoxa", "hoã"), ("hoaj", "hoạ"),
            ("hoja", "hoạ"),
            ("hoes", "hoé"), ("hose", "hoé"), ("hoef", "hoè"),
            ("hofe", "hoè"), ("hoer", "hoẻ"), ("hore", "hoẻ"),
            ("hoex", "hoẽ"), ("hoxe", "hoẽ"), ("hoej", "hoẹ"),
            ("hoje", "hoẹ"), ("khoer", "khoẻ"), ("khore", "khoẻ"),
            ("xoef", "xoè"), ("ngoeoj", "ngoẹo"),
            ("thuys", "thuý"), ("thusy", "thuý"), ("thuyf", "thuỳ"),
            ("thufy", "thuỳ"), ("thuyr", "thuỷ"), ("thury", "thuỷ"),
            ("thuyx", "thuỹ"), ("thuxy", "thuỹ"), ("thuyj", "thuỵ"),
            ("thujy", "thuỵ"), ("quyj", "quỵ"), ("qujy", "quỵ"),
            ("huychj", "huỵch"), ("huyjch", "huỵch"),
            ("tuyf", "tuỳ"), ("xoaij", "xoại"), ("xoaif", "xoài")]:
        check(f"compose {raw}", compose(raw), want)

    # --- nap lai chu da chot: moi phim bien doi Telex ---
    for word, key, want in [
            ("gi", "f", "gì"), ("gi", "s", "gí"), ("gi", "r", "gỉ"),
            ("gi", "x", "gĩ"), ("gi", "j", "gị"),
            ("hoa", "j", "hoạ"), ("hoa", "w", "hoă"),
            ("hoac", "w", "hoăc"), ("hoe", "r", "hoẻ"),
            ("khoe", "r", "khoẻ"), ("thuy", "s", "thuý"),
            ("quy", "j", "quỵ"),
            ("can", "w", "căn"),
            ("dan", "d", "đan"),
            ("da", "d", "đa"), ("do", "d", "đo"),
            ("gia", "a", "giâ"), ("que", "e", "quê"),
            ("gì", "s", "gí"), ("gì", "z", "gi"),
            ("cân", "s", "cấn"), ("căn", "s", "cắn"),
            ("vươn", "f", "vườn"), ("hoặc", "s", "hoắc"),
            ("hoặc", "z", "hoăc"), ("được", "s", "đước"),
            ("xoài", "s", "xoái"), ("nghiêng", "f", "nghiềng"),
            ("Gi", "f", "Gì"), ("GI", "f", "GÌ"),
            # chu ASCII thuan engine tu ghep ie/uo/yeu khi go lien:
            # chot roi them dau van an nhu go lien mot buffer
            ("tieng", "s", "tiếng"), ("tien", "s", "tiến"),
            ("muon", "s", "muốn"), ("tuoi", "r", "tuổi"),
            ("yeu", "s", "yếu"), ("nghieng", "s", "nghiếng"),
            ("TIENG", "s", "TIẾNG")]:
        raw = readopt_buffer(word, key)
        check(f"readopt {word}+{key}",
              compose(raw) if raw else None, want)

    # khong autocorrect: chu Anh/la + phim dau noi chu nguyen van
    for word, key in [("hello", "f"), ("fish", "s"), ("banana", "s"),
                      ("server", "s"), ("casa", "s"), ("class", "s"),
                      ("info", "s"), ("cân", "z"), ("gi", "b"),
                      ("can", "a"), ("ten", "e"), ("con", "o")]:
        check(f"khong nap {word}+{key}", readopt_buffer(word, key), None)

    # --- editor: gi + cach + xoa cach + f (loi user 23:23) ---
    ed = EditorSim()
    check("go gi cach", ed.type("gi "), "gi ")
    check("xoa cach", ed.backspace_key(), "gi")
    check("f ra gi huyen", ed.press("f"), "gì")
    check("cach chot gi", ed.press(" "), "gì ")
    check("xoa cach lai", ed.backspace_key(), "gì")
    check("s thay dau", ed.press("s"), "gí")
    ed.press(" ")
    ed.backspace_key()
    check("z go dau chu da chot", ed.press("z"), "gi")

    # hoa chot roi w/c/j noi tiep thanh hoac nang
    ed = EditorSim()
    ed.type("hoa ")
    ed.backspace_key()
    check("hoa+w", ed.press("w"), "hoă")
    check("hoaw+c", ed.press("c"), "hoăc")
    check("hoawc+j", ed.press("j"), "hoặc")

    # di chuyen con tro ve cuoi chu giua cau, chu sau giu nguyen
    ed = EditorSim("xin chao ban")
    ed.move_cursor(8)
    check("con tro giua cau +f", ed.press("f"), "xin chào ban")
    ed.move_cursor(len(ed.display()))
    check("chot sau sua giua cau", ed.display(), "xin chào ban")
    ed = EditorSim("tieng viet")
    ed.move_cursor(5)
    check("tieng+s giua cau", ed.press("s"), "tiếng viet")

    # token cau truc truoc chu: khong nap, phim noi nguyen van
    for text in ["abc123gi", "a@gi", "x.gi", "_gi"]:
        ed = EditorSim(text)
        check(f"token {text}+f", ed.press("f"), text + "f")
    ed = EditorSim("hello")
    check("hello+f nguyen van", ed.press("f"), "hellof")

    # --- go dai hoi quy: doan dai tung phim + sua dau sau chot ---
    para_raw = ("hoom nay troiwf ddepj, tooi ddi chowi vowis banj "
                "beof. hoawjc laf khoer, thuys vaf qujy ddeefu "
                "dduowcj. dodori laf ddooir, vuowfn hoa xoef nowr, "
                "tieengs vieetj raats hay")
    para_want = ("hôm nay trời đẹp, tôi đi chơi với bạn bèo. "
                 "hoặc là khoẻ, thuý và quỵ đều được. đổi là đổi, "
                 "vườn hoa xoè nở, tiếng việt rất hay")
    ed = EditorSim()
    check("go dai doan van", ed.type(para_raw), para_want)
    # quay lai sua dau tung chu da chot trong doan dai
    ed.move_cursor(ed.display().index("bèo") + 3)
    check("sua beo->beo sac", ed.press("s"), para_want.replace(
        "bèo", "béo"))
    ed.move_cursor(len(ed.display()))
    check("doan dai sau sua", ed.display(),
          para_want.replace("bèo", "béo"))
    # go tiep sau sua: buffer sach, tu moi binh thuong
    check("go tiep cuoi doan", ed.type(" nhes"), para_want.replace(
        "bèo", "béo") + " nhé")
    # xoa lui tung ky tu hien thi qua chu co dau vua go
    for want in ["nhe", "nh", "n", "ay "]:  # v6.2 backspace mirror
        got = ed.backspace_key()
        check(f"xoa lui -> {want!r}", got[-len(want):] if want else got,
              want)

    # go nhanh lap lai ho oa/oe/uy + readopt xen ke, khong mat chu
    ed = EditorSim()
    for i in range(30):
        ed.type("hoawjc khoer thuys ")
    check("lap 30 lan ho oa/oe/uy", ed.display(),
          "hoặc khoẻ thuý " * 30)
    ed = EditorSim()
    for i in range(30):
        ed.type("gi ")
        ed.backspace_key()
        ed.press("f")
        ed.press(" ")
    check("lap 30 lan gi cach xoa f", ed.display(), "gì " * 30)

    # --- assert source Service/Engine (tich hop that) ---
    svc = (ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
           / "StickerKeyboardService.kt").read_text(encoding="utf-8")
    eng = (ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
           / "telex/TelexEngine.kt").read_text(encoding="utf-8")
    for name, cond in [
            ("Service nap lai chu truoc con tro",
             "tryReadoptWordBeforeCursor(ic, ch)" in svc),
            ("Service chan khi co vung chon",
             "editorSelEnd > editorSelStart" in svc),
            ("Service chan token cau truc",
             "prev == '.' || prev == '@'" in svc),
            ("Service xoa chu cu roi compose lai",
             "ic.deleteSurroundingText(word.length, 0)" in svc),
            ("hoan tac nhan giu khoi phuc chu goc (v6.2 verified)",
             "adoptedWordBefore" in svc
             and "ic.commitText(st.adoptedWordBefore, 1)" not in svc),
            ("o tim/dich cung nap lai",
             svc.count("tryReadoptIntoBuffer(") >= 2),
            ("mat khau/khong Telex chan truoc nap lai",
             svc.index("isPasswordField() || !isTelexAllowedField()")
             < svc.index("tryReadoptWordBeforeCursor(ic, ch)")),
            ("Engine oaw moc oa",
             'Triple("oaw", "oă", 1)' in eng),
            ("Engine ASCII thuan khong can round-trip",
             "plainAscii" in eng),
            ("Engine moi phim bien doi",
             '"sfrxjzwaeod"' in eng)]:
        check(f"source {name}", cond, True)

    print(f"\nTong: {TOTAL - len(FAILURES)}/{TOTAL} pass, "
          f"{len(FAILURES)} fail")
    for failure in FAILURES:
        print("  - " + failure)
    return 1 if FAILURES else 0


if __name__ == "__main__":
    raise SystemExit(main())
