# -*- coding: utf-8 -*-
"""
v6.1: editor tu gui/xoa/restartInput/chuyen o thi buffer
composing xoa theo, khong hoi chu cu ("afuck ga" gui xong
con "ga" boi den duoc tren may that).

Co che loi ban cu:
- onStartInput(restarting=true) la no-op: app gui tin roi
  restartInput cung o thi buffer "gaf" song nguyen, phim/timer
  sau viet lai "ga" vao o trong.
- onUpdateSelection khi o trong chi finish-keep (giu chu) hoac
  guard echo giu buffer khi chua hoc region; finish-keep con
  setComposingText(word) khi dang chot khac dang hien, chen
  chu cu vao o da xoa/o moi.
- verifyPendingEcho: ngu canh mat (gui/xoa sach) bi cham
  DISCARDED stale="" roi rewriteComposingInEditor commit lai
  am tiet cu.

Sua tong quat moi editor (khong theo package): buffer chi
song khi editor con chua chu composing; ngu canh mat /
selection rong + o trong / restart ma chu khong con la
DISCARD (xoa buffer + span sot), Shopee nuot dau (ngu canh
con nguyen, echo vua bien doi) giu duong viet-lai v6.0:
wipe co ngu canh "afuck ga" -> "afuck " / nhan doi
"afuck gaga" pending tuoi 40ms + contextGone=false phai
KEEP o ca selection lan restart cho verifyPendingEcho,
chi DISCARD khi ngu canh mat/pending cu.

Mo phong editor + harness Kotlin that + assert source wiring.
Chay: python3 tests/v61_editor_clear_sync_test.py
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
GUARD = (BASE / "ComposingEchoGuard.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

passed = failed = 0


def check(name, cond, extra=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name, extra)


# --- Mirror quyet dinh dong bo (ComposingEchoGuard) ---
PENDING_FRESH_MS = 180


def sync_on_selection(composed_len, region_start, sel, cand,
                      editor_empty, before_ends, at_expected,
                      has_context, pending_age,
                      context_gone=True):
    if composed_len <= 0:
        return "KEEP"
    if pending_age is not None and \
            0 <= pending_age < PENDING_FRESH_MS and \
            not context_gone and editor_empty is not True:
        return "KEEP"  # wipe/nhan doi, cho verifyPendingEcho
    cand_start, cand_end = cand
    span_alive = cand_start >= 0 and \
        cand_end - cand_start == composed_len
    if span_alive and region_start >= 0 and \
            cand_start < region_start and sel[1] == cand_end and \
            at_expected is False:
        return "DISCARD"  # tien to bi xoa, span sot lai
    if editor_empty:
        if has_context:
            return "DISCARD"
        if pending_age is not None and \
                pending_age < PENDING_FRESH_MS:
            return "KEEP"
        return "DISCARD"
    if cand_start < 0 and region_start >= 0 and \
            sel[0] == sel[1] and \
            sel[0] != region_start + composed_len and \
            before_ends is False and at_expected is False:
        return "DISCARD"
    return "KEEP"


def sync_on_restart(relation, restarting, contains, empty,
                    still_present, has_context, pending_age,
                    context_gone=True):
    if relation == "DIFFERENT":
        return "FINISH_KEEP"
    if pending_age is not None and \
            0 <= pending_age < PENDING_FRESH_MS and \
            not context_gone and empty is not True:
        return "KEEP"  # wipe/nhan doi, cho verifyPendingEcho
    if empty:
        if has_context:
            return "DISCARD"
        if pending_age is not None and \
                pending_age < PENDING_FRESH_MS:
            return "KEEP"
        return "DISCARD"
    if contains:
        return "KEEP"
    if contains is False:
        if still_present:
            return "FINISH_KEEP"
        if still_present is False:
            return "DISCARD"
        return "FINISH_KEEP"
    # contains None: policy cu (restart cung o / SAME giu).
    if restarting or relation == "SAME":
        return "KEEP"
    return "FINISH_KEEP"


class Editor:
    """Editor mo phong: text + span composing + sel."""

    def __init__(self, text="", span=None, sel=None):
        self.text = text
        self.span = span  # (start, end) hoac None
        self.sel = sel if sel is not None else (len(text), len(text))

    def set_composing(self, s):
        if self.span:
            a, b = self.span
            self.text = self.text[:a] + s + self.text[b:]
            self.span = (a, a + len(s))
        else:
            a = self.sel[0]
            self.text = self.text[:a] + s + self.text[a:]
            self.span = (a, a + len(s))
        self.sel = (self.span[1], self.span[1])

    def finish_composing(self):
        self.span = None

    def clear_all(self):
        self.text = ""
        self.span = None
        self.sel = (0, 0)

    def clear_keeping_span(self):
        # App xoa tien to da chot, span composing sot o 0.
        a, b = self.span
        self.text = self.text[a:b]
        self.span = (0, b - a)
        self.sel = (b - a, b - a)


class Keyboard:
    """Buffer composing + dong bo v6.1 (mirror Service)."""

    def __init__(self, editor):
        self.ed = editor
        self.buffer = ""
        self.displayed = ""
        self.region_start = -1
        self.pending_age = None
        self.rewrite = False
        self.context_text = ""

    def type_displayed(self, displayed, region_start):
        self.buffer = displayed
        self.displayed = displayed
        self.region_start = region_start
        self.context_text = self.ed.text[:region_start]
        self.ed.set_composing(displayed)

    def context_gone(self):
        if not self.context_text:
            return False
        return not self.ed.text.startswith(self.context_text)

    def discard(self):
        # Xoa buffer + span sot trong editor, khong hoi chu.
        if self.ed.span:
            self.ed.set_composing("")
        self.ed.finish_composing()
        self.buffer = ""
        self.displayed = ""
        self.region_start = -1
        self.pending_age = None
        self.rewrite = False

    def finish_keep(self):
        # Chi ghi dang chot khi chu hien con trong editor;
        # o da xoa/o moi khong chen chu cu.
        before = self.ed.text[:self.ed.sel[0]]
        if self.displayed and before.endswith(self.displayed):
            pass  # span thanh chu thuong tai cho
        self.ed.finish_composing()
        self.buffer = ""
        self.displayed = ""
        self.region_start = -1
        self.pending_age = None

    def on_selection(self):
        ed = self.ed
        cand = ed.span if ed.span else (-1, -1)
        action = sync_on_selection(
            len(self.displayed), self.region_start, ed.sel, cand,
            editor_empty=(ed.text == ""),
            before_ends=ed.text[:ed.sel[0]].endswith(
                self.displayed) if self.displayed else False,
            at_expected=(
                self.region_start >= 0 and
                ed.text[self.region_start:
                        self.region_start + len(self.displayed)]
                == self.displayed),
            has_context=self.region_start > 0,
            pending_age=self.pending_age,
            context_gone=self.context_gone(),
        )
        if action == "DISCARD":
            self.discard()
        return action

    def on_restart(self, relation="SAME", restarting=True):
        ed = self.ed
        before = ed.text[:ed.sel[0]]
        action = sync_on_restart(
            relation, restarting,
            contains=before.endswith(self.displayed)
            if self.displayed else False,
            empty=(ed.text == ""),
            still_present=self.displayed in ed.text
            if self.displayed else False,
            has_context=self.region_start > 0,
            pending_age=self.pending_age,
            context_gone=self.context_gone(),
        )
        if action == "DISCARD":
            self.discard()
        elif action == "FINISH_KEEP":
            self.finish_keep()
        return action


# 1) Gui "afuck ga": app xoa sach + selection rong.
ed = Editor("afuck ")
kb = Keyboard(ed)
kb.type_displayed("gà", 6)
kb.pending_age = 900
ed.clear_all()
check("send clear selection discard",
      kb.on_selection() == "DISCARD" and ed.text == ""
      and kb.buffer == "", repr((ed.text, kb.buffer)))
# Go tiep khong hoi "ga".
kb.type_displayed("x", 0)
check("type after send no resurrection", ed.text == "x",
      repr(ed.text))

# 2) Gui xong span sot lai o 0 (app chi xoa phan da chot).
ed = Editor("afuck ")
kb = Keyboard(ed)
kb.type_displayed("gà", 6)
ed.clear_keeping_span()
check("leftover span discarded",
      kb.on_selection() == "DISCARD" and ed.text == ""
      and kb.buffer == "", repr((ed.text, kb.buffer)))

# 3) RestartInput cung o sau khi gui (khong co selection).
ed = Editor("afuck ")
kb = Keyboard(ed)
kb.type_displayed("gà", 6)
ed.clear_all()
check("restart after send discard",
      kb.on_restart() == "DISCARD" and ed.text == ""
      and kb.buffer == "", repr((ed.text, kb.buffer)))

# 4) Xoa tin/doi o: buffer xoa, khong chen sang o moi.
ed = Editor("afuck ")
kb = Keyboard(ed)
kb.type_displayed("gà", 6)
ed2 = Editor("")
kb.ed = ed2
check("switch field finish no insert",
      kb.on_restart(relation="DIFFERENT", restarting=False)
      == "FINISH_KEEP" and ed2.text == "" and kb.buffer == "",
      repr((ed2.text, kb.buffer)))

# 5) Shopee nuot dau am tiet mot minh, echo tuoi: giu buffer
# de viet-lai, dau van an.
ed = Editor("")
kb = Keyboard(ed)
kb.type_displayed("á", 0)
kb.pending_age = 40
ed.clear_all()  # controlled render xoa tam thoi
check("controlled wipe fresh keeps buffer",
      kb.on_selection() == "KEEP" and kb.buffer == "á",
      repr(kb.buffer))
ed.set_composing("á")  # verifyPendingEcho viet-lai
check("controlled wipe tone lands", ed.text == "á", repr(ed.text))

# 5b) Shopee wipe co ngu canh: "afuck ga" -> "afuck ",
# pending tuoi 40ms, contextGone=false. Selection lan
# restart deu KEEP buffer, verifyPendingEcho viet-lai "ga".
for mode in ("selection", "restart"):
    ed = Editor("afuck ")
    kb = Keyboard(ed)
    kb.type_displayed("gà", 6)
    kb.pending_age = 40
    ed.text = "afuck "  # controlled wipe am tiet
    ed.span = None
    ed.sel = (6, 6)
    action = kb.on_selection() if mode == "selection" \
        else kb.on_restart()
    check(f"controlled wipe context {mode} keeps",
          action == "KEEP" and kb.buffer == "gà",
          repr((action, kb.buffer)))
    ed.set_composing("gà")  # verifyPendingEcho viet-lai
    check(f"controlled wipe context {mode} tone lands",
          ed.text == "afuck gà", repr(ed.text))

# 5c) Shopee nhan doi co ngu canh: "afuck gaga", pending
# tuoi, contextGone=false: KEEP, viet-lai xoa "gaga" thua.
for mode in ("selection", "restart"):
    ed = Editor("afuck ")
    kb = Keyboard(ed)
    kb.type_displayed("gà", 6)
    kb.pending_age = 40
    ed.text = "afuck gaga"
    ed.span = None
    ed.sel = (10, 10)
    action = kb.on_selection() if mode == "selection" \
        else kb.on_restart()
    check(f"controlled duplicate context {mode} keeps",
          action == "KEEP" and kb.buffer == "gà",
          repr((action, kb.buffer)))
    ed.text = "afuck "  # rewrite xoa stale "gaga"
    ed.sel = (6, 6)
    ed.set_composing("gà")
    check(f"controlled duplicate context {mode} tone lands",
          ed.text == "afuck gà", repr(ed.text))

# 5d) Wipe/nhan doi pending cu -> DISCARD; gui sach tuoi
# (ngu canh mat) -> DISCARD; tuoi ma ngu canh mat mot
# phan -> DISCARD.
ed = Editor("afuck ")
kb = Keyboard(ed)
kb.type_displayed("gà", 6)
kb.pending_age = 900
ed.text = "afuck "
ed.span = None
ed.sel = (6, 6)
check("wipe context stale pending discard",
      kb.on_selection() == "DISCARD" and kb.buffer == ""
      and ed.text == "afuck ", repr((ed.text, kb.buffer)))

ed = Editor("afuck ")
kb = Keyboard(ed)
kb.type_displayed("gà", 6)
kb.pending_age = 40
ed.clear_all()
check("send clear fresh context gone discard",
      kb.on_selection() == "DISCARD" and ed.text == ""
      and kb.buffer == "", repr((ed.text, kb.buffer)))

ed = Editor("afuck ")
kb = Keyboard(ed)
kb.type_displayed("gà", 6)
kb.pending_age = 40
ed.text = "af"
ed.span = None
ed.sel = (2, 2)
check("fresh pending context gone discard",
      kb.on_restart() == "DISCARD" and kb.buffer == "",
      repr((ed.text, kb.buffer)))

# 6) Nhay con tro that: chu con trong editor, khong discard.
ed = Editor("afuck ")
kb = Keyboard(ed)
kb.type_displayed("gà", 6)
ed.sel = (0, 0)  # candidates van bao span 6..8
check("cursor jump keeps text",
      kb.on_selection() == "KEEP" and ed.text == "afuck gà",
      repr(ed.text))

# 7) Gecko restart giua am tiet, chu con truoc con tro: giu.
ed = Editor("tiế")
kb = Keyboard(ed)
kb.buffer = "tiees"
kb.displayed = "tiế"
kb.region_start = 0
ed.span = (0, 3)
check("gecko restart keeps buffer",
      kb.on_restart(relation="AMBIGUOUS") == "KEEP"
      and kb.buffer == "tiees", repr(kb.buffer))

# --- Source wiring ---
on_start = SVC.split("override fun onStartInput(")[1] \
    .split("override fun onStartInputView(")[0]
check("onStartInput syncs restarting too",
      "syncComposingOnStartInput" in on_start
      and "if (!restarting)" not in on_start)
check("discard helper exists",
      "fun discardComposingFromEditor" in SVC)
check("selection sync wired",
      "syncActionOnSelection" in SVC
      and "syncActionOnSelection" in GUARD)
check("restart sync wired",
      "syncActionOnRestart" in SVC
      and "syncActionOnRestart" in GUARD)
check("context gone guard",
      "contextGone" in COMPAT and "contextGone" in SVC)
check("context gone wired selection+restart",
      SVC.count("contextGone = pendingContextGone(ic)") >= 2
      and "fun pendingContextGone" in SVC
      and GUARD.count("contextGone: Boolean") >= 2)
check("finish keep write guard",
      "displayedStillInEditor" in SVC)
check("pending age tracked", "pendingEchoAtMs" in SVC)
check("no app package patch",
      "org.telegram" not in SVC and "org.telegram" not in GUARD
      and "shopee" not in SVC.lower())
check("version 47/6.1", "versionCode = 47" in GRADLE
      and 'versionName = "6.1"' in GRADLE)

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
           BASE / "ComposingEchoGuard.kt",
           BASE / "telex/TelexEngine.kt",
           ROOT / "tests/kotlin/V61Harness.kt"]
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
        check("bien dich harness Kotlin v6.1", proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}", "V61HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness Kotlin v6.1 failures=0",
                  run.returncode == 0 and "failures=0" in run.stdout,
                  run.stdout + run.stderr)
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"\nv61 test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
