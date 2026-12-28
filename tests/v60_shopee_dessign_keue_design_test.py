# -*- coding: utf-8 -*-
"""
v6.0: (1) editor controlled-state kieu Shopee (chu thuong an,
dau Viet khong an), (2) dessign+space thua S, (3) keue=keu
tha dau tu do, (4) redesign giao dien giu luoi 10u v5.7.

Ba diem mu tester chi ra o ban cu:
- Probe cua so hep + endsWith: a->a text "aa" (chen nhan doi
  thay vi thay span) van HONORED. Nay anh chup rong truoc/sau.
- Rewrite tin deleteSurroundingText true khong hau kiem:
  xoa nuot lang le gay nhan doi. Nay hau kiem anh chup,
  nuot thi KEYCODE_DEL / gui lai phim cung.
- Probe dong bo truoc echo bat dong bo + tran null 4 bo do:
  nay probe moi bien doi, kiem lai khi echo toi/sau 70ms/
  truoc khi chot space-finish-xoa.

Mo phong 6 bien the editor x 6 ca (a/aa/dd/tieng/keue/xoa
sau dau) bang mirror Python cua duong Service da va, harness
Kotlin that cho EditorCompat+TelexEngine, assert source noi
dung. Chua may that/Shopee that.
Chay: python3 tests/v60_shopee_dessign_keue_design_test.py
"""
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from telex_test import compose, compose_for_commit  # noqa: E402

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
SVC = (BASE / "StickerKeyboardService.kt").read_text()
COMPAT = (BASE / "EditorCompat.kt").read_text()
CANVAS = (BASE / "KeyboardCanvasView.kt").read_text()
SETTINGS = (BASE / "KeyboardSettings.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

passed = failed = 0


def check(name, cond, extra=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name, extra)


# --- Mirror EditorCompat snapshot/echo/applied verdicts ---
CTX = 64


def _remove_suffix(text, suffix):
    if not suffix:
        return text
    if text.lower().endswith(suffix.lower()):
        return text[:-len(suffix)]
    return None


def _snapshot_matches(expected, after, window):
    if after.lower() == expected.lower():
        return True
    if window <= 0:
        return False
    if len(expected) > window:
        return after.lower() == expected[-window:].lower()
    return len(after) >= window and \
        after.lower().endswith(expected.lower())


def judge_snapshot(before, previous, composed, after, window):
    """Tra (verdict, stale)."""
    if before is None or after is None:
        return ("UNKNOWN", "")
    context = _remove_suffix(before, previous)
    if context is None:
        if after.lower().endswith(composed.lower()):
            return ("HONORED", "")
        return ("UNKNOWN", "")
    expected = context + composed
    if _snapshot_matches(expected, after, window):
        return ("HONORED", "")
    duplicated = bool(previous) and \
        after.lower().endswith((previous + composed).lower())
    if not duplicated and \
            after.lower().endswith(composed.lower()):
        return ("HONORED", "")
    if after.lower().startswith(context.lower()) and \
            len(context) <= len(after):
        stale = after[len(context):]
    elif duplicated:
        stale = previous + composed
    elif previous and after.lower().endswith(previous.lower()):
        stale = previous
    else:
        stale = ""
    return ("DISCARDED", stale)


def judge_echo(before, previous, pending, current, after, window):
    if after is None or not current:
        return ("UNKNOWN", "")
    if before is not None:
        judged = judge_snapshot(before, previous, current,
                                after, window)
        if judged[0] != "UNKNOWN":
            return judged
    suffix = current[len(pending):] \
        if current.startswith(pending) else ""
    candidates = []
    for c in (previous + current, previous + suffix, previous):
        if c and c not in candidates:
            candidates.append(c)
    if after.lower().endswith(current.lower()) and not any(
            len(c) > len(current) and
            after.lower().endswith(c.lower()) for c in candidates):
        return ("HONORED", "")
    for c in candidates:
        if after.lower().endswith(c.lower()):
            return ("DISCARDED", c)
    return ("UNKNOWN", "")


def delete_applied(before, deleted, after, window):
    if before is None or after is None or not deleted:
        return "UNKNOWN"
    context = _remove_suffix(before, deleted)
    if context is None:
        return "UNKNOWN"
    if after.lower() == before.lower():
        return "SWALLOWED"
    if _snapshot_matches(context, after, window):
        return "APPLIED"
    return "UNKNOWN"


def commit_applied(before, text, after, window):
    if before is None or after is None or not text:
        return "UNKNOWN"
    if after.lower() == before.lower():
        return "SWALLOWED"
    if _snapshot_matches(before + text, after, window):
        return "APPLIED"
    return "UNKNOWN"


# --- Fake editors ---
class NormalEditor:
    def __init__(self):
        self.text = ""
        self.span = None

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
        if n > 0:
            self.text = self.text[:-n] if n <= len(self.text) else ""
            self.span = None
        return True

    def before_cursor(self, n):
        return self.text[-n:] if n else ""

    def after_cursor(self, n):
        return ""

    def key_event(self, ch):
        if ch == "\b":
            self.text = self.text[:-1]
        else:
            self.text += ch
        self.span = None

    def echo(self):
        pass


class CommitOnlyEditor(NormalEditor):
    """Chi nhan commitText, bo setComposingText lang le."""
    def set_composing(self, t):
        return True


class TransformRevertEditor(NormalEditor):
    """Append duoc, bien doi hoan ve chu cu dong bo."""
    def set_composing(self, t):
        if self.span:
            a, b = self.span
            old = self.text[a:b]
            if not t.startswith(old):
                self.span = (a, b)  # giu chu cu
                return True
        return super().set_composing(t)


class AsyncEchoRevertEditor(NormalEditor):
    """Bien doi an dong bo, echo controlled hoan chu cu."""
    def __init__(self):
        super().__init__()
        self.pending_revert = None

    def set_composing(self, t):
        if self.span:
            a, b = self.span
            old = self.text[a:b]
            if not t.startswith(old):
                self.pending_revert = (self.text, self.span)
        return super().set_composing(t)

    def echo(self):
        if self.pending_revert is not None:
            self.text, self.span = self.pending_revert
            self.pending_revert = None


class TransformDuplicateEditor(NormalEditor):
    """Bien doi chen chu moi sau chu cu: a -> aa."""
    def set_composing(self, t):
        if self.span:
            a, b = self.span
            old = self.text[a:b]
            if not t.startswith(old):
                self.text = self.text[:b] + t + self.text[b:]
                self.span = (a, b + len(t))
                return True
        return super().set_composing(t)


class DeleteSwallowEditor(CommitOnlyEditor):
    """Nuot composing + deleteSurrounding true khong xoa,
    KEYCODE_DEL xoa duoc."""
    def delete_before(self, n):
        return True


class CommitSwallowEditor(CommitOnlyEditor):
    """Nuot composing + commitText true khong vao, phim
    cung vao duoc."""
    def commit(self, t):
        return True


class NullReadEditor(NormalEditor):
    def before_cursor(self, n):
        return None


# --- Mirror duong Service v6.0 ---
class Keyboard:
    def __init__(self, editor):
        self.ed = editor
        self.raw = ""
        self.committed = ""
        self.rewrite = False
        self.pending = None  # (previous, composed, before, window)
        self.unknown = 0
        self.discarded = False
        self.append_ok = False

    def composed(self):
        return compose(self.raw) if self.raw else ""

    def send_keys(self, text):
        for ch in text:
            self.ed.key_event(ch)

    def commit_or_keys(self, text):
        window = len(text) + CTX
        before = self.ed.before_cursor(window)
        if self.ed.commit(text):
            if before is not None and commit_applied(
                    before, text,
                    self.ed.before_cursor(window),
                    window) == "SWALLOWED":
                self.send_keys(text)
            return
        after = self.ed.before_cursor(window)
        if before is not None and after == before:
            self.send_keys(text)

    def delete_or_keys(self, n, known_before=None, provided=False):
        if n <= 0:
            return
        window = n + CTX
        before = known_before if provided else \
            self.ed.before_cursor(window)
        if self.ed.delete_before(n):
            if before is not None and len(before) >= n and \
                    delete_applied(
                        before, before[-n:],
                        self.ed.before_cursor(window),
                        window) == "SWALLOWED":
                for _ in range(n):
                    self.ed.key_event("\b")
            return
        after = self.ed.before_cursor(window)
        if before is not None and after == before:
            for _ in range(n):
                self.ed.key_event("\b")

    def rewrite_in_editor(self, composed):
        self.pending = None
        if self.committed:
            stale = self.committed
            window = len(stale) + CTX
            before = self.ed.before_cursor(window)
            if before is None or before.endswith(stale):
                self.delete_or_keys(len(stale),
                                    known_before=before,
                                    provided=True)
                if before is not None and delete_applied(
                        before, stale,
                        self.ed.before_cursor(window),
                        window) == "SWALLOWED":
                    for _ in range(len(stale)):
                        self.ed.key_event("\b")
                    if delete_applied(
                            before, stale,
                            self.ed.before_cursor(window),
                            window) == "SWALLOWED":
                        return
        window = len(composed) + CTX
        before_commit = self.ed.before_cursor(window)
        if not self.ed.commit(composed):
            after = self.ed.before_cursor(window)
            if before_commit is not None and after == before_commit:
                self.send_keys(composed)
        elif before_commit is not None and commit_applied(
                before_commit, composed,
                self.ed.before_cursor(window),
                window) == "SWALLOWED":
            self.send_keys(composed)
            if commit_applied(
                    before_commit, composed,
                    self.ed.before_cursor(window),
                    window) == "SWALLOWED":
                self.committed = ""
                return
        self.committed = composed

    def verify_echo(self):
        if not self.pending or self.rewrite or not self.raw:
            return False
        previous, pending, before, window = self.pending
        current = self.composed()
        w = max(window, len(current) + len(previous) + CTX)
        judged = judge_echo(before, previous, pending, current,
                            self.ed.before_cursor(w), w)
        if judged[0] != "DISCARDED":
            return False
        self.rewrite = True
        self.committed = judged[1]
        self.pending = None
        self.rewrite_in_editor(current)
        return True

    def update_composing(self):
        composed = self.composed()
        if not composed:
            self.delete_composing()
            return
        if self.rewrite:
            self.rewrite_in_editor(composed)
            return
        previous = self.committed
        transform = bool(previous) and \
            not composed.startswith(previous)
        probe = (not self.discarded) and (
            transform or not previous or not self.append_ok)
        window = max(len(composed), len(previous)) + CTX
        before = self.ed.before_cursor(window) \
            if (probe or transform) else None
        if self.ed.set_composing(composed):
            if probe:
                after = self.ed.before_cursor(window)
                judged = judge_snapshot(
                    before, previous, composed, after, window)
                if judged[0] == "UNKNOWN":
                    self.unknown += 1
                elif judged[0] == "DISCARDED":
                    self.discarded = True
                    self.rewrite = True
                    self.committed = judged[1]
                    self.pending = None
                    self.rewrite_in_editor(composed)
                    return
                else:
                    self.unknown = 0
                    self.append_ok = True
            self.committed = composed
            if transform:
                self.pending = (previous, composed, before, window)
            return
        before_after = self.ed.before_cursor(window)
        if before_after is None:
            return
        judged = judge_snapshot(before, previous, composed,
                                before_after, window)
        if judged[0] != "DISCARDED":
            self.committed = composed
            if transform:
                self.pending = (previous, composed, before, window)
            return
        self.rewrite = True
        self.committed = judged[1]
        self.pending = None
        self.rewrite_in_editor(composed)

    def delete_composing(self):
        if not self.rewrite:
            self.verify_echo()
        self.raw = ""
        if self.rewrite:
            if self.committed:
                stale = self.committed
                window = len(stale) + CTX
                before = self.ed.before_cursor(window)
                if before is not None and before.endswith(stale):
                    self.delete_or_keys(len(stale),
                                        known_before=before,
                                        provided=True)
            self.committed = ""
            self.pending = None
            return
        self.ed.set_composing("")
        self.ed.finish_composing()
        self.committed = ""
        self.pending = None

    def press(self, ch):
        self.raw += ch
        self.update_composing()
        # Echo controlled toi sau moi phim + kiem lai.
        self.ed.echo()
        self.verify_echo()

    def type(self, raw):
        for ch in raw:
            self.press(ch)

    def backspace(self):
        if self.raw:
            self.raw = self.raw[:-1]
            self.update_composing()
            self.ed.echo()
            self.verify_echo()
        else:
            before = self.ed.before_cursor(CTX)
            if before:
                self.delete_or_keys(1, known_before=before,
                                    provided=True)

    def space(self):
        if self.raw:
            word = compose_for_commit(self.raw)
            if not self.rewrite:
                self.verify_echo()
            if self.rewrite:
                if word != self.committed:
                    self.rewrite_in_editor(word)
            else:
                self.ed.commit(word)
            self.raw = ""
            self.committed = ""
            self.pending = None
        self.commit_or_keys(" ")


EDITORS = [
    ("normal", NormalEditor),
    ("commit-only", CommitOnlyEditor),
    ("transform-revert", TransformRevertEditor),
    ("async-echo-revert", AsyncEchoRevertEditor),
    ("transform-duplicate", TransformDuplicateEditor),
    ("delete-swallow", DeleteSwallowEditor),
]
CASES = [
    ("a-sac", "as", "á "),
    ("aa-mu", "aa", "â "),
    ("dd-d", "dd", "đ "),
    ("tieng", "tieengs", "tiếng "),
    ("keue", "keue", "kêu "),
    ("viet", "vieejt", "việt "),
]
for ed_name, ed_cls in EDITORS:
    for case_name, raw, want in CASES:
        ed = ed_cls()
        kb = Keyboard(ed)
        kb.type(raw)
        kb.space()
        check(f"{ed_name} {case_name}", ed.text == want,
              repr(ed.text))
    # Xoa sau dau: tieng -> xoa phim dau -> tieng mu, space.
    ed = ed_cls()
    kb = Keyboard(ed)
    kb.type("tieengs")
    kb.backspace()
    kb.space()
    check(f"{ed_name} backspace-after-tone",
          ed.text == "tiêng ", repr(ed.text))
    # Xoa het am tiet roi go lai.
    ed = ed_cls()
    kb = Keyboard(ed)
    kb.type("as")
    kb.backspace()
    kb.backspace()
    kb.type("as")
    kb.space()
    check(f"{ed_name} delete-retype", ed.text == "á ",
          repr(ed.text))
    # Hai am tiet lien tiep.
    ed = ed_cls()
    kb = Keyboard(ed)
    kb.type("tieengs")
    kb.space()
    kb.type("vieejt")
    kb.space()
    check(f"{ed_name} two-syllables",
          ed.text == "tiếng việt ", repr(ed.text))

# Commit-swallow + null-read (ngoai ma tran 6x6).
ed = CommitSwallowEditor()
kb = Keyboard(ed)
kb.type("tieengs")
kb.space()
check("commit-swallow tieng", ed.text == "tiếng ", repr(ed.text))

ed = NullReadEditor()
kb = Keyboard(ed)
kb.type("tieengs")
kb.space()
check("null-read no rewrite", ed.text == "tiếng " and not kb.rewrite,
      repr(ed.text))

ed = NormalEditor()
kb = Keyboard(ed)
kb.type("tieengs")
kb.space()
check("normal no rewrite", not kb.rewrite)

# Fast append sau echo hoan: a s n space = an sac, khong nhan doi.
ed = AsyncEchoRevertEditor()
kb = Keyboard(ed)
kb.type("asn")
kb.space()
check("async fast append", ed.text == "án ", repr(ed.text))

# Am tiet truoc la a that, am tiet nay a sac: khong bao nhan doi oan.
ed = NormalEditor()
kb = Keyboard(ed)
kb.type("a")
kb.space()
kb.type("as")
kb.space()
check("prev syllable a then a-sac", ed.text == "a á ",
      repr(ed.text))

# --- dessign / escape-commit ---
for raw, want in [
    ("dessign", "design"), ("dessigns", "designs"),
    ("dessigned", "designed"), ("dessigning", "designing"),
    ("dessigner", "designer"), ("dessignment", "designment"),
    ("dessignate", "designate"), ("ressign", "resign"),
    ("deffign", "defign"), ("derrign", "derign"),
    ("desssign", "dessign"),
    # Cung rule dang dung, khong duoc hong:
    ("assign", "assign"), ("helloassign", "helloassign"),
    ("mission", "mission"), ("office", "office"),
    ("coffee", "coffee"), ("possible", "possible"),
    ("assistant", "assistant"), ("musse", "muse"),
    ("happy", "happy"), ("database", "database"),
    ("afuck", "afuck"), ("shop", "shop"),
    ("welcome", "welcome"), ("window", "window"),
    ("download", "download"), ("android", "android"),
    ("pheej", "phệ"),
]:
    check(f"commit {raw}", compose_for_commit(raw) == want,
          compose_for_commit(raw))
check("dessign display", compose("dessign") == "design")

# --- keue / tha modifier tu do ---
for raw, want in [
    ("keeu", "kêu"), ("keue", "kêu"), ("kuee", "kêu"),
    ("keues", "kếu"), ("kuees", "kếu"), ("keuef", "kều"),
    ("keuej", "kệu"), ("kewu", "kêu"), ("keuw", "kêu"),
    ("kuew", "kêu"), ("kwue", "kêu"), ("kuwe", "kêu"),
    ("kweu", "kêu"), ("huee", "huê"), ("heue", "hêu"),
    ("caua", "câu"), ("caya", "cây"), ("coio", "côi"),
    ("teie", "tiê"), ("tieue", "tiêu"), ("eye", "eye"),
]:
    check(f"compose {raw}", compose(raw) == want, compose(raw))
    check(f"commit {raw}", compose_for_commit(raw) == want,
          compose_for_commit(raw))

# --- Source wiring ---
check("probe every transform",
      "if (transform) return true" in COMPAT)
check("snapshot judge", "judgeTransformSnapshot" in COMPAT
      and "judgeSnapshot" in SVC)
check("echo judge", "judgeEcho" in COMPAT
      and "verifyPendingEcho" in SVC)
check("echo timer 70ms", "postDelayed(pendingEchoRunnable, 70L)" in SVC)
check("echo on selection",
      "verifyPendingEcho(fromSelection = true)" in SVC)
check("delete post-check", "deleteAppliedVerdict" in SVC)
check("commit post-check", "commitAppliedVerdict" in SVC)
check("no package patch", "shopee" not in SVC.lower()
      and "shopee" not in COMPAT.lower())
check("version 50/6.4", "versionCode = 50" in GRADLE
      and 'versionName = "6.4"' in GRADLE)
# Design: palette kem am + bo goc 10 + paw + pill, luoi giu.
check("design cream palette", "#F3EADF" in SETTINGS
      and "#FFFCF7" in SETTINGS)
check("design corner 10", 'ROUNDED("rounded", 10f' in SETTINGS)
check("design paw", "Dau chan meo" in CANVAS)
check("design suggestion pill", "o giua la pill" in CANVAS)
check("design grid 10u kept", "weightFor" in CANVAS
      and "10f - others" in CANVAS)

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


java = os.environ.get("MAKER_JAVA") or shutil.which("java")
embeddable = _jar("MAKER_KOTLINC_JAR", TOOLS / "kotlin-embeddable.jar",
                  GRADLE_LIB / "kotlin-compiler-embeddable-1.9.22.jar")
stdlib = _jar("MAKER_STDLIB_JAR", TOOLS / "kotlin-stdlib.jar",
              GRADLE_LIB / "kotlin-stdlib-1.9.22.jar")
trove = _jar("MAKER_TROVE_JAR", TOOLS / "trove4j.jar",
             GRADLE_LIB / "trove4j-1.0.20200330.jar")
annotations = _jar("MAKER_ANNOTATIONS_JAR", TOOLS / "annotations.jar",
                   GRADLE_LIB / "annotations-24.0.1.jar")
sources = [BASE / "EditorFieldPolicy.kt", BASE / "EditorCompat.kt",
           BASE / "telex/TelexEngine.kt",
           ROOT / "tests/kotlin/V60Harness.kt"]
if java and embeddable and stdlib and all(s.exists() for s in sources):
    with tempfile.TemporaryDirectory() as tmp:
        out = pathlib.Path(tmp) / "classes"
        out.mkdir()
        proc = subprocess.run(
            [java, "-cp",
             ":".join(x for x in (embeddable, stdlib, trove, annotations)
                      if x),
             "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
             "-no-stdlib", "-cp", stdlib, "-d", str(out)]
            + [str(s) for s in sources],
            capture_output=True, text=True, timeout=600)
        check("bien dich harness Kotlin v6.0", proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}", "V60HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness Kotlin v6.0 failures=0",
                  run.returncode == 0 and "failures=0" in run.stdout,
                  run.stdout + run.stderr)
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"\nv60 test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
