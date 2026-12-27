# -*- coding: utf-8 -*-
"""
v5.8: nhieu app khong go duoc (user bao, vi du Shopee) - tuong
thich moi app theo loai editor, khong va package.

Goc re theo phan loai EditorInfo/hanh vi editor (doi chieu OSS
FlorisBoard: raw editor <=> inputType TYPE_NULL, mot tieu chi;
NO_SUGGESTIONS khong cam composing; WEB_EDIT_TEXT selection tre):
1. TYPE_NULL (view tu ve/terminal/RN chua co editor): chi nhan
   KeyEvent, commitText/setComposing/deleteSurrounding bi bo qua
   lang le. Ban cu khong he gui key event cho chu/space/xoa.
2. Editor controlled-state (o tim kiem RN/Flutter/WebView
   framework): setComposingText tra true nhung chu bi nuot/render
   lai xoa span. Ban cu chi viet-lai khi tra false.
3. commitText/performEditorAction bi tu choi: mat ky tu/action
   lang le, khong fallback phim cung.
4. hintText trong danh tinh o: placeholder doi giua chung lam
   restart cung o bi coi doi o, chot buffer giua am tiet.

Vong 2 (tester): (1) commitComposing/rewrite commitText false +
doc null -> finish+key events nhan doi; (2) commit/delete
fallback false-nhung-da-ap-dung khong kiem chung -> nhan
doi/xoa thua; (3) probe chi do 2 moc dau, editor nuot composing
muon (debounce) khong phat hien lai; identity bo hint + null-read
coi cung o. Fix: anh chup truoc/sau moi fallback, chi gui phim
khi chung minh van ban khong doi, null thi khong gui; probe do
lai moi am tiet + dinh ky token dai; identity manh/yeu, yeu +
null + khong restarting thi khong giu buffer.

Test mo phong cac editor tren bang mirror Python cua duong
updateComposing/probe/rewrite/commit/space/delete da va, harness
Kotlin that cho EditorFieldPolicy+EditorCompat, va assert source
Service noi dung cac duong do. Chua may that/Shopee that.
Chay: python3 tests/editor_compat_v58_test.py
"""
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
SVC = (BASE / "StickerKeyboardService.kt").read_text()
COMPAT = (BASE / "EditorCompat.kt").read_text()
POLICY = (BASE / "EditorFieldPolicy.kt").read_text()

passed = failed = 0


def check(name, cond, extra=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name, extra)


# --- Mirror EditorCompat.ComposingProbe ---
class Probe:
    MAX_UNKNOWN = 4
    RECHECK = 12

    def __init__(self):
        self.reset()

    def reset(self):
        self.used = 0
        self.consecutive_unknown = 0
        self.append_ok = False
        self.transform_ok = False
        self.since_honored = 0
        self.discarded = False

    def should(self, prev, composed):
        if self.discarded or not composed:
            return False
        if self.consecutive_unknown >= self.MAX_UNKNOWN:
            return False
        self.since_honored += 1
        if not prev:
            self.append_ok = False
            self.transform_ok = False
            return True
        transform = not composed.startswith(prev)
        if transform and not self.transform_ok:
            return True
        if not transform and not self.append_ok:
            return True
        return self.since_honored >= self.RECHECK

    def judge(self, prev, composed, before):
        self.used += 1
        if before is None:
            self.consecutive_unknown += 1
            return "UNKNOWN"
        self.consecutive_unknown = 0
        if not (before.endswith(composed) or
                before.lower().endswith(composed.lower())):
            self.discarded = True
            return "DISCARDED"
        self.since_honored = 0
        if prev and not composed.startswith(prev):
            self.transform_ok = True
            self.append_ok = True
        else:
            self.append_ok = True
        return "HONORED"


# --- Mirror EditorCompat fallback verdicts ---
CONTEXT = 64


def commit_verdict(text, before, after, after_cursor=None):
    if not text:
        return "ALREADY_APPLIED"
    if after is None:
        return "UNKNOWN"
    if before is None:
        if after.lower().endswith(text.lower()) or (
                after_cursor and
                after_cursor.lower().startswith(text.lower())):
            return "ALREADY_APPLIED"
        return "UNKNOWN"
    if after != before:
        return "ALREADY_APPLIED"
    if after_cursor and after_cursor.lower().startswith(text.lower()):
        return "ALREADY_APPLIED"
    return "SEND_FALLBACK"


def delete_verdict(count, before, after):
    if count <= 0:
        return "ALREADY_APPLIED"
    if before is None or after is None or len(before) < count:
        return "UNKNOWN"
    return "SEND_FALLBACK" if after == before else "ALREADY_APPLIED"


# --- Mirror EditorFieldPolicy identity ---
def identity_relation(prev, cur):
    # prev/cur: dict package/input_type/field_id/field_name/hint
    if (prev["package"] != cur["package"] or
            prev["input_type"] != cur["input_type"]):
        return "DIFFERENT"
    if prev.get("field_id") and cur.get("field_id"):
        return "SAME" if prev["field_id"] == cur["field_id"] else "DIFFERENT"
    if prev.get("field_name") and cur.get("field_name"):
        return ("SAME" if prev["field_name"] == cur["field_name"]
                else "DIFFERENT")
    return "AMBIGUOUS"


def should_keep(relation, restarting, contains):
    if relation == "DIFFERENT":
        return False
    if relation == "SAME":
        return contains is not False
    return contains is True or (restarting and contains is not False)


# --- Fake editors ---
class NormalEditor:
    """EditText thuong: composing span that."""
    def __init__(self):
        self.text = ""
        self.span = None  # (start, end)

    def set_composing(self, t):
        if self.span:
            a, b = self.span
            self.text = self.text[:a] + t + self.text[b:]
            self.span = (a, a + len(t))
        else:
            self.span = (len(self.text), len(self.text) + len(t))
            self.text += t
        return True

    def finish_composing(self):
        self.span = None
        return True

    def commit(self, t):
        if self.span:
            a, b = self.span
            self.text = self.text[:a] + t + self.text[b:]
            self.span = None
        else:
            self.text += t
        return True

    def delete_before(self, n):
        if n <= 0:
            return True
        self.text = self.text[:-n] if n <= len(self.text) else ""
        return True

    def before_cursor(self, n):
        return self.text[-n:] if n else ""

    def after_cursor(self, n):
        return ""

    def key_event(self, ch):
        self.text += ch


class RawKeyOnlyEditor(NormalEditor):
    """TYPE_NULL: chi key event, moi lenh text bi bo qua."""
    def set_composing(self, t):
        return False

    def commit(self, t):
        return False

    def delete_before(self, n):
        return False

    def before_cursor(self, n):
        return None

    def key_event(self, ch):
        if ch == "\b":
            self.text = self.text[:-1]
        else:
            self.text += ch


class SilentDiscardEditor(NormalEditor):
    """Controlled-state: setComposing tra true, chu khong vao;
    commit/delete doc duoc binh thuong."""
    def set_composing(self, t):
        return True  # nuot lang le


class WipeOnTransformEditor(NormalEditor):
    """Append composing duoc, phim bien doi thi render lai giu
    chu cu, xoa span (setComposing tra true, text khong doi)."""
    def set_composing(self, t):
        if self.span:
            a, b = self.span
            old = self.text[a:b]
            if not t.startswith(old):
                self.span = None
                return True
        return super().set_composing(t)


class NullReadEditor(NormalEditor):
    """WebView contenteditable: composing duoc, khong doc duoc
    van ban truoc con tro."""
    def before_cursor(self, n):
        return None


class CommitRejectEditor(NormalEditor):
    """commitText tra false khong vao, key event vao."""
    def commit(self, t):
        return False


class FalseButAppliedCommitEditor(NormalEditor):
    """commitText ap dung xong moi tra false."""
    def commit(self, t):
        super().commit(t)
        return False


class FalseButAppliedDeleteEditor(NormalEditor):
    """deleteSurrounding ap dung xong moi tra false."""
    def delete_before(self, n):
        super().delete_before(n)
        return False


class RejectDeleteEditor(NormalEditor):
    """deleteSurrounding tra false, khong xoa; DEL xoa duoc."""
    def delete_before(self, n):
        return False

    def key_event(self, ch):
        if ch == "\b":
            self.text = self.text[:-1]
        else:
            self.text += ch


class NullReadFalseAppliedCommitEditor(NullReadEditor):
    def commit(self, t):
        NormalEditor.commit(self, t)
        return False


class NullReadRejectCommitEditor(NullReadEditor):
    def commit(self, t):
        return False


class LateDiscardEditor(NormalEditor):
    """Ton trong composing 2 am tiet dau, tu am tiet 3 nuot
    lang le (debounce/render lai muon)."""
    def __init__(self, honor_syllables=2):
        super().__init__()
        self.honor_syllables = honor_syllables
        self.syllables = 0

    def set_composing(self, t):
        if self.span is None:
            self.syllables += 1
        if self.syllables > self.honor_syllables:
            return True
        return super().set_composing(t)


class DiscardAfterUpdatesEditor(NormalEditor):
    """Ton trong composing N lan cap nhat dau roi nuot."""
    def __init__(self, honor_updates=12):
        super().__init__()
        self.honor_updates = honor_updates
        self.updates = 0

    def set_composing(self, t):
        self.updates += 1
        if self.updates > self.honor_updates:
            return True
        return super().set_composing(t)


class DiscardComposingFalseAppliedCommitEditor(SilentDiscardEditor):
    """Nuot composing (rewrite mode) + commit false-nhung-ap-dung."""
    def commit(self, t):
        NormalEditor.commit(self, t)
        return False


class DiscardComposingFalseAppliedDeleteEditor(SilentDiscardEditor):
    """Nuot composing (rewrite mode) + delete false-nhung-ap-dung."""
    def delete_before(self, n):
        NormalEditor.delete_before(self, n)
        return False


# --- Mirror duong Service da va ---
class Keyboard:
    def __init__(self, editor, key_events_only=False):
        self.ed = editor
        self.key_only = key_events_only
        self.composing = ""
        self.committed = ""  # composingCommittedText
        self.rewrite = False
        self.probe = Probe()

    def send_keys(self, text):
        for ch in text:
            self.ed.key_event(ch)

    def commit_or_keys(self, text):
        if self.key_only:
            self.send_keys(text)
            return
        window = len(text) + CONTEXT
        before = self.ed.before_cursor(window)
        if self.ed.commit(text):
            return
        verdict = commit_verdict(
            text, before, self.ed.before_cursor(window),
            self.ed.after_cursor(len(text)))
        if verdict == "SEND_FALLBACK":
            self.send_keys(text)

    def delete_or_keys(self, n, known_before=None, provided=False):
        if n <= 0:
            return
        if self.key_only:
            for _ in range(n):
                self.ed.key_event("\b")
            return
        window = n + CONTEXT
        before = (known_before[-window:] if known_before is not None
                  else None) if provided else self.ed.before_cursor(window)
        if self.ed.delete_before(n):
            return
        after_window = len(before) if before else window
        verdict = delete_verdict(
            n, before, self.ed.before_cursor(after_window))
        if verdict == "SEND_FALLBACK":
            for _ in range(n):
                self.ed.key_event("\b")

    def rewrite_in_editor(self, composed):
        if self.committed:
            window = len(self.committed) + CONTEXT
            before = self.ed.before_cursor(window)
            if before is None or before.endswith(self.committed):
                self.delete_or_keys(len(self.committed),
                                    known_before=before, provided=True)
        window = len(composed) + CONTEXT
        before_commit = self.ed.before_cursor(window)
        if not self.ed.commit(composed):
            verdict = commit_verdict(
                composed, before_commit,
                self.ed.before_cursor(window),
                self.ed.after_cursor(len(composed)))
            if verdict == "SEND_FALLBACK":
                self.send_keys(composed)
        self.committed = composed

    def update_composing(self, composed):
        self.composing = composed
        if self.rewrite:
            self.rewrite_in_editor(composed)
            return
        prev = self.committed
        if self.ed.set_composing(composed):
            if self.probe.should(prev, composed):
                before = self.ed.before_cursor(
                    max(len(composed), len(prev)))
                if (before is not None
                        and not before.endswith(composed)
                        and self.ed.after_cursor(len(composed))
                        .startswith(composed)):
                    before = composed
                if self.probe.judge(prev, composed, before) == "DISCARDED":
                    self.rewrite = True
                    self.committed = prev if (
                        prev and before is not None
                        and before.endswith(prev)) else ""
                    self.rewrite_in_editor(composed)
                    return
            self.committed = composed
            return
        before = self.ed.before_cursor(max(len(composed), len(prev)))
        if before is None:
            return
        if before.endswith(composed):
            self.committed = composed
            return
        self.rewrite = True
        self.committed = prev if (prev and before.endswith(prev)) else ""
        self.rewrite_in_editor(composed)

    def commit_composing(self, word=None):
        displayed = self.composing
        if word is None:
            word = displayed
        if not word:
            return
        if self.rewrite:
            if word != self.committed:
                self.rewrite_in_editor(word)
        elif not self.ed.commit(word):
            before = self.ed.before_cursor(
                max(len(word), len(displayed)))
            if before is None:
                self.ed.finish_composing()
            elif before.endswith(word):
                self.ed.finish_composing()
            elif displayed and before.endswith(displayed):
                self.ed.finish_composing()
                self.delete_or_keys(len(displayed))
                after_delete = self.ed.before_cursor(len(displayed))
                if (after_delete is not None
                        and not after_delete.endswith(displayed)):
                    self.send_keys(word)
            else:
                self.ed.finish_composing()
                self.send_keys(word)
        self.composing = ""
        self.committed = ""

    def type_syllable(self, forms):
        for f in forms:
            self.update_composing(f)

    def space(self):
        self.commit_composing()
        self.commit_or_keys(" ")

    def literal(self, text):
        for ch in text:
            self.commit_or_keys(ch)

    def backspace_plain(self):
        before = self.ed.before_cursor(64)
        count = 1 if before is None else (1 if before else 0)
        if count:
            self.delete_or_keys(count, known_before=before,
                                provided=True)


TIENG = ["t", "ti", "tie", "tiê", "tiên", "tiêng", "tiếng"]
VIET = ["v", "vi", "vie", "viê", "việt"]


def scenario(editor, key_only=False):
    kb = Keyboard(editor, key_only)
    kb.type_syllable(TIENG)
    kb.space()
    kb.type_syllable(VIET)
    kb.space()
    return kb


# 1. Editor thuong: khong doi hanh vi.
kb = scenario(NormalEditor())
check("normal editor", kb.ed.text == "tiếng việt ", repr(kb.ed.text))
check("normal no rewrite", not kb.rewrite)

# 2. Editor nuot composing: probe phat hien phim dau, viet-lai.
kb = scenario(SilentDiscardEditor())
check("silent discard text", kb.ed.text == "tiếng việt ",
      repr(kb.ed.text))
check("silent discard rewrite", kb.rewrite)

# 3. Editor xoa span o phim bien doi: probe transform phat hien.
kb = scenario(WipeOnTransformEditor())
check("wipe transform text", kb.ed.text == "tiếng việt ",
      repr(kb.ed.text))
check("wipe transform rewrite", kb.rewrite)

# 4. WebView khong doc duoc: giu composing, chu van vao.
kb = scenario(NullReadEditor())
check("null-read text", kb.ed.text == "tiếng việt ", repr(kb.ed.text))
check("null-read no rewrite", not kb.rewrite)
check("null-read probe capped",
      kb.probe.consecutive_unknown <= Probe.MAX_UNKNOWN)

# 5. TYPE_NULL chi key event: literal + space + xoa bang phim.
ed = RawKeyOnlyEditor()
kb = Keyboard(ed, key_events_only=True)
kb.literal("shopee")
kb.space()
kb.literal("abc")
kb.backspace_plain()
check("raw key-only text", ed.text == "shopee ab", repr(ed.text))

# 6. commitText bi tu choi o duong literal/space: fallback phim.
ed = CommitRejectEditor()
kb = Keyboard(ed)
kb.literal("maisa")
kb.space()
check("commit reject literal", ed.text == "maisa ", repr(ed.text))

# 7. Xoa thuong o editor doc duoc, tu choi deleteSurrounding
# (chung minh duoc chua xoa): KEYCODE_DEL fallback.
ed = RejectDeleteEditor()
ed.text = "abc"
kb = Keyboard(ed)
kb.backspace_plain()
check("delete reject fallback", ed.text == "ab", repr(ed.text))

# --- Vong 2: false-nhung-da-ap-dung / null / nuot muon ---

# 8. commitTextOrKeyEvents false-nhung-da-ap-dung: khong nhan doi,
# ke ca ky tu lap lai ("a" sau "a" -> "aa", khong "aaa").
ed = FalseButAppliedCommitEditor()
ed.text = "a"
kb = Keyboard(ed)
kb.literal("a")
check("commit false-applied repeat", ed.text == "aa", repr(ed.text))
ed = CommitRejectEditor()
ed.text = "a"
kb = Keyboard(ed)
kb.literal("a")
check("commit false-rejected repeat fallback", ed.text == "aa",
      repr(ed.text))

# 9. commit false + doc null: khong gui phim du da ap dung hay
# chua (hai lop khong phan biet duoc, chon khong nhan doi).
ed = NullReadFalseAppliedCommitEditor()
kb = Keyboard(ed)
kb.literal("ab")
check("commit false-applied null no dup", ed.text == "ab",
      repr(ed.text))
ed = NullReadRejectCommitEditor()
kb = Keyboard(ed)
kb.literal("ab")
check("commit false-rejected null no keys", ed.text == "",
      repr(ed.text))

# 10. deleteBeforeCursor false-nhung-da-xoa: khong DEL xoa thua,
# ke ca "aa" xoa 1 -> "a" (khong xoa het).
ed = FalseButAppliedDeleteEditor()
ed.text = "aa"
kb = Keyboard(ed)
kb.backspace_plain()
check("delete false-applied repeat", ed.text == "a", repr(ed.text))
ed = FalseButAppliedDeleteEditor()
ed.text = "abc"
kb = Keyboard(ed)
kb.backspace_plain()
check("delete false-applied no extra", ed.text == "ab", repr(ed.text))

# 11. delete false + doc null (khong TYPE_NULL): khong DEL mu.
ed = RawKeyOnlyEditor()
ed.text = "abc"
kb = Keyboard(ed)  # khong khai TYPE_NULL, doc null, delete false
kb.backspace_plain()
check("delete false null no del", ed.text == "abc", repr(ed.text))

# 12. commitComposing false + null: finish giu chu, khong key
# events nhan doi (da ap dung / composing con do / bi nuot).
ed = NullReadFalseAppliedCommitEditor()
kb = Keyboard(ed)
kb.type_syllable(TIENG)
kb.commit_composing()
check("commitComposing false-applied null", ed.text == "tiếng",
      repr(ed.text))
ed = NullReadRejectCommitEditor()
kb = Keyboard(ed)
kb.type_syllable(TIENG)
kb.commit_composing()
check("commitComposing false-rejected null keeps composing",
      ed.text == "tiếng", repr(ed.text))

# 13. commitComposing dang chot khac dang hien (trafic->traffic):
# commit tu choi thi xoa dang cu roi gui dang chot, khong chong;
# false-nhung-da-ap-dung thi chi mot dang chot; null thi giu
# dang cu mot minh, khong nhan doi.
ed = CommitRejectEditor()
kb = Keyboard(ed)
kb.type_syllable(["t", "tr", "tra", "traf", "trafi", "trafic"])
kb.commit_composing(word="traffic")
check("commitComposing replace displayed", ed.text == "traffic",
      repr(ed.text))
ed = FalseButAppliedCommitEditor()
kb = Keyboard(ed)
kb.type_syllable(["t", "tr", "tra", "traf", "trafi", "trafic"])
kb.commit_composing(word="traffic")
check("commitComposing false-applied word", ed.text == "traffic",
      repr(ed.text))
ed = NullReadRejectCommitEditor()
kb = Keyboard(ed)
kb.type_syllable(["t", "tr", "tra", "traf", "trafi", "trafic"])
kb.commit_composing(word="traffic")
check("commitComposing null keeps displayed single",
      ed.text == "trafic", repr(ed.text))

# 14. Rewrite mode: commit false-nhung-da-ap-dung khong chong
# dang am tiet; delete false-nhung-da-xoa khong an chu truoc.
kb = scenario(DiscardComposingFalseAppliedCommitEditor())
check("rewrite commit false-applied", kb.ed.text == "tiếng việt ",
      repr(kb.ed.text))
ed = DiscardComposingFalseAppliedDeleteEditor()
ed.text = "x "
kb = Keyboard(ed)
kb.type_syllable(TIENG)
kb.space()
check("rewrite delete false-applied", ed.text == "x tiếng ",
      repr(ed.text))

# 15. Editor nuot composing MUON sau 2 am tiet ton trong: probe
# do lai am tiet 3 phat hien, chuyen rewrite, chu khong mat.
ed = LateDiscardEditor(honor_syllables=2)
kb = Keyboard(ed)
for forms in (TIENG, VIET, TIENG, VIET):
    kb.type_syllable(forms)
    kb.space()
check("late discard detected", kb.rewrite)
check("late discard text", ed.text == "tiếng việt tiếng việt ",
      repr(ed.text))

# 16. Token dai khong bien am tiet, nuot sau 12 lan cap nhat:
# probe dinh ky phat hien, rewrite viet lai tron token.
ed = DiscardAfterUpdatesEditor(honor_updates=12)
kb = Keyboard(ed)
token = "abcdefghijklmnopqrst"
for i in range(1, len(token) + 1):
    kb.update_composing(token[:i])
kb.space()
check("periodic recheck detected", kb.rewrite)
check("periodic recheck text", ed.text == token + " ", repr(ed.text))

# 17. Identity manh/yeu + null-read: yeu + null + khong
# restarting khong giu buffer (doi o that); manh khop + null
# giu; yeu + restarting + null giu; yeu + doc duoc khop giu;
# manh khac khong bao gio giu.
weak_a = {"package": "app", "input_type": 1, "hint": "Tim kiem"}
weak_b = {"package": "app", "input_type": 1, "hint": "Tim san pham"}
check("identity weak ambiguous",
      identity_relation(weak_a, weak_b) == "AMBIGUOUS")
check("keep weak null no-restart", not should_keep(
      "AMBIGUOUS", restarting=False, contains=None))
check("keep weak null restart", should_keep(
      "AMBIGUOUS", restarting=True, contains=None))
check("keep weak readable match", should_keep(
      "AMBIGUOUS", restarting=False, contains=True))
check("keep weak readable mismatch", not should_keep(
      "AMBIGUOUS", restarting=True, contains=False))
strong_a = dict(weak_a, field_id=11)
strong_b = dict(weak_b, field_id=11)
strong_c = dict(weak_b, field_id=22)
check("identity strong same hint changed",
      identity_relation(strong_a, strong_b) == "SAME")
check("keep strong null", should_keep(
      "SAME", restarting=False, contains=None))
check("identity strong different",
      identity_relation(strong_a, strong_c) == "DIFFERENT")
check("keep different never", not should_keep(
      "DIFFERENT", restarting=True, contains=True))

# --- Assert source Service noi dung cac duong ---
check("svc keyEventsOnly cache", "cachedKeyEventsOnly" in SVC)
check("svc commit-or-keys", "commitTextOrKeyEvents" in SVC)
check("svc delete-or-keys", "deleteBeforeCursorOrKeyEvents" in SVC)
check("svc probe in updateComposing",
      "composingProbe.shouldProbe" in SVC
      and "Verdict.DISCARDED" in SVC)
check("svc no fullscreen extract",
      "onEvaluateFullscreenMode(): Boolean = false" in SVC)
check("svc enter fallback",
      "if (!ic.performEditorAction(decision.actionId))" in SVC)
check("svc identity strong weak",
      "EditorFieldPolicy.FieldIdentity" in SVC
      and "fieldId = info?.fieldId" in SVC
      and "shouldKeepComposingBuffer" in SVC)
check("svc fallback verdicts",
      "commitFallbackVerdict" in SVC
      and "deleteFallbackVerdict" in SVC
      and "SEND_FALLBACK" in SVC)
check("svc read extracted fallback",
      "getExtractedText" in SVC and "readTextBeforeCursor" in SVC)
check("compat probe recheck",
      "RECHECK_EVERY_UPDATES" in COMPAT
      and "MAX_CONSECUTIVE_UNKNOWN" in COMPAT)
check("policy identity relation",
      "identityRelation" in POLICY
      and "shouldKeepComposingBuffer" in POLICY)
check("policy keyEventsOnly type-null",
      "keyEventsOnly = cls == TYPE_NULL" in POLICY)
check("no package patch shopee",
      "shopee" not in SVC.lower() and "shopee" not in COMPAT.lower())

# --- Harness Kotlin that ---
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
sources = [BASE / "EditorFieldPolicy.kt", BASE / "EditorCompat.kt",
           ROOT / "tests/kotlin/EditorCompatV58Harness.kt"]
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
        check("bien dich harness Kotlin v5.8", proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "EditorCompatV58HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness Kotlin v5.8 failures=0",
                  run.returncode == 0 and "failures=0" in run.stdout,
                  run.stdout + run.stderr)
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"\neditor_compat_v58_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
