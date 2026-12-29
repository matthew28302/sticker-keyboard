#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""v6.6: mat chu o ngu canh ~65 ky tu (video user 29/12).

Draft san "map lau dai may nhin chan qua, trong trong trai.
map parris nhin" (64) + space = prefix 65. Go meod, s ->
con moi s; go lai meos -> meo sac thoang qua roi mat han.

Goc 1: snapshot truoc bien doi cua so 67 cat dau ngu canh,
verify doc cua so phinh 70, contextGone bao mat ngu canh
oan (guard bao hoa v6.3 bi gate before>=window vo hieu)
-> verifyPendingEcho discard am tiet. Bien: 64 < prefix
< 64+len(am tiet), bien doi cung do dai; DEL co am tiet
cung discard. Sua: contextGone khong gate cua so + verify
doc dung cua so anh chup truoc.

Goc 2: span vua finish-keep bi bao la vung chon, readopt
bi chan, phim dau de len vung chon mat chu. Sua:
tryReadoptSelectedWord + span echo khong doi offset khop.

Harness Kotlin V66Harness mo phong editor Telegram-like
(draft san, echo/timer verify, controlled wipe/revert/
duplicate, quet prefix 0..300 x tone, 1800+).
"""
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile

sys.path.insert(0, str(pathlib.Path(__file__).parent))
from telex_test import KeyboardSim, run_seq  # noqa: E402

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


check("version 54/6.8", "versionCode = 54" in GRADLE
      and 'versionName = "6.8"' in GRADLE)
_cg = COMPAT[COMPAT.index("fun contextGone("):
             COMPAT.index("fun judgeTransformSnapshot(")]
check("contextGone khong gate cua so",
      "beforeSnapshot.length >= window" not in _cg
      and "if (context.length >= 8) {" in _cg)
check("verify cua so nhat quan",
      SVC.count("val window = pendingEchoWindow") >= 3
      and "current.length + pendingEchoPrevious.length" not in SVC)
check("readopt vung chon mot tu",
      "tryReadoptSelectedWord" in SVC
      and "modifierSelectionWord" in GUARD)
check("span echo khong doi offset",
      "return knownRegionStart < 0" not in GUARD)
check("panel v6.5 giu nguyen (ghim dau, bo xoa het)",
      '"pinned"' in (BASE / "stickers/StickerGroups.kt").read_text())

# --- Cau video tung phim (engine/sim) ---
DRAFT_KEYS = ("map laau ddaif maay nhinf chasn quas, "
              "trong trongs trair. map parris nhinf ")
kb = KeyboardSim()
for ch in DRAFT_KEYS:
    if ch == " ":
        kb.space()
    elif ch == ",":
        kb.punct(",")
    elif ch == ".":
        kb.punct(".")
    else:
        kb.press(ch)
check("draft video", kb.display().endswith("map parris nhìn "),
      repr(kb.display()))
for ch, want in [("m", "m"), ("e", "me"), ("o", "meo"),
                 ("d", "meod")]:
    kb.press(ch)
    check(f"video phim {ch}",
          kb.display().endswith("nhìn " + want),
          repr(kb.display()[-16:]))
kb.backspace_key()
check("video DEL ve meo", kb.display().endswith("nhìn meo"),
      repr(kb.display()[-16:]))
kb.press("s")
check("video s ra meo sac", kb.display().endswith("nhìn méo"),
      repr(kb.display()[-16:]))
kb.punct(".")
check("video cham cuoi", kb.display().endswith("nhìn méo."),
      repr(kb.display()[-16:]))

# --- Moi tone cuoi ngu canh dai + ho ke tester ---
for keys, want in [("meos", "méo"), ("meof", "mèo"),
                   ("meor", "mẻo"), ("meox", "mẽo"),
                   ("meoj", "mẹo"), ("hoawjc", "hoặc"),
                   ("ddowif", "đời"), ("muwa", "mưa"),
                   ("tieengs", "tiếng")]:
    check(f"tone {keys}", run_seq(keys) == want, run_seq(keys))

# --- Doan 1800+ ky tu: go/xoa/go lai cuoi doan ---
kb = KeyboardSim()
sent = "tieengs vieetj gox dduowcj chuwx naof cungx dduowcj. "
want_sent = "tiếng việt gõ được chữ nào cũng được. "
for _ in range(50):
    for ch in sent:
        if ch == " ":
            kb.space()
        elif ch == ".":
            kb.punct(".")
        else:
            kb.press(ch)
check("doan 1800+", len(kb.display()) >= 1800
      and kb.display() == want_sent * 50,
      f"len={len(kb.display())}")
for ch in "meos":
    kb.press(ch)
check("tone cuoi doan 1800", kb.display().endswith("được. méo"),
      repr(kb.display()[-20:]))
for _ in range(3):
    kb.backspace_key()
check("xoa cuoi doan 1800", kb.display().endswith("được. "),
      repr(kb.display()[-20:]))
for ch in "chuwx":
    kb.press(ch)
check("go lai cuoi doan 1800",
      kb.display().endswith("được. chữ"),
      repr(kb.display()[-20:]))

# --- Oracle da chot khong doi ---
for keys, want in [("shop", "shop"), ("pheej", "phệ"),
                   ("keue", "kêu"), ("welcome", "welcome")]:
    check(f"oracle {keys}", run_seq(keys) == want, run_seq(keys))
kb = KeyboardSim()
for ch in "dessign":
    kb.press(ch)
kb.space()
check("oracle dessign+space", kb.display() == "design ",
      repr(kb.display()))
kb = KeyboardSim()
for ch in "muse":
    kb.press(ch)
kb.space()
check("oracle muse+space", kb.display() in ("muế ", "muse "),
      repr(kb.display()))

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
           ROOT / "tests/kotlin/V66Harness.kt"]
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
        check("bien dich harness Kotlin v6.6", proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}", "V66HarnessKt"],
                capture_output=True, text=True, timeout=300,
                env={**os.environ, "JAVA_TOOL_OPTIONS":
                     "-Dfile.encoding=UTF-8"})
            print(run.stdout.strip())
            check("harness Kotlin v6.6 failures=0",
                  run.returncode == 0 and "failures=0" in run.stdout,
                  run.stdout + run.stderr)
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")
    check("harness Kotlin co mat", False, "skip khong tinh pass")

print(f"\nv66 test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
