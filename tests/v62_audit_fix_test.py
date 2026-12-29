#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""v6.2: sua ho loi tester A (engine) + B (editor).

Engine: readopt doi dau chu da co dau, overflow mat chu,
display != commit, cancel implicit co coda, z dd+uoi/uou,
segment concat bat doi xung + office, studied segment dd+ie.
Editor: hoi chu cu gui/xoa am tiet mot minh trong 180ms,
commit tho bypass TYPE_NULL/kiem chung, boi den trong
composing, snapshot bao hoa, ngu canh lap, giu xoa pha tu
qua nhanh, identity inputType/AMBIGUOUS.
Residual oracle giu nguyen: access=acces, stuff=stuf,
class=clas, visa=via sac, muse=mue sac (musse=muse),
bathroom doc Viet, died toan token = die (corpus basic).
"""
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile

sys.path.insert(0, str(pathlib.Path(__file__).parent))
from telex_test import (  # noqa: E402
    KeyboardSim, compose, compose_for_commit, readopt_buffer,
)

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
SVC = (BASE / "StickerKeyboardService.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

passed = failed = 0


def check(name, cond, extra=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name, extra)


# (1) readopt doi dau
for word, key, want in [
        ("ám", "f", "àm"), ("tiếng", "f", "tiềng"),
        ("nguyễn", "f", "nguyền"), ("việt", "s", "viết"),
        ("hoặc", "s", "hoắc"), ("tiền", "s", "tiến"),
        ("đổi", "s", "đối"), ("đổi", "r", "đôi"),
        ("ám", "s", "am"), ("á", "f", "à"), ("mẹ", "s", "mé"),
        ("để", "s", "đế"), ("Tiếng", "f", "Tiềng"),
        ("TIẾNG", "F", "TIỀNG")]:
    raw = readopt_buffer(word, key)
    check(f"readopt {word}+{key}",
          raw is not None and compose(raw) == want, repr(raw))

# (2) overflow khong mat chu
kb = KeyboardSim()
kb.type("nguyeenxhello" * 4)
check("overflow display",
      kb.display() == "nguyễnhello" * 4, kb.display())
kb.space()
check("overflow commit",
      kb.display() == "nguyễnhello" * 4 + " ", repr(kb.display()))
kb = KeyboardSim()
kb.type("accessibilities" * 4)
kb.space()
check("overflow english commit",
      kb.display() == "accessibilities" * 4 + " ",
      repr(kb.display()))

# (3) display = commit ngoai khoi phuc doi
for raw, disp, commit in [
        ("tuowtfd", "tườtd", "tườtd"),
        ("nuowsnh", "nướnh", "nướnh"),
        ("giwued", "giêud", "giêud"),
        ("kuewed", "kêud", "kêud"),
        ("nhungwg", "nhưngg", "nhưngg"),
        ("office", "ofice", "office"),
        ("access", "acces", "acces"),
        ("stuff", "stuf", "stuf"),
        ("class", "clas", "clas"),
        ("muse", "muế", "muế"), ("musse", "muse", "muse"),
        ("visa", "vía", "vía"),
        ("bathroom", "bathổm", "bathổm")]:
    check(f"display/commit {raw}",
          compose(raw) == disp
          and compose_for_commit(raw) == commit,
          f"{compose(raw)}/{compose_for_commit(raw)}")

# (4) cancel implicit co coda
for raw, want in [("tiecss", "tiêcs"), ("tiengss", "tiêngs"),
                  ("tieengss", "tiêngs"), ("cawmss", "căms"),
                  ("caass", "caas"), ("cass", "cas")]:
    check(f"cancel {raw}", compose(raw) == want, compose(raw))

# (5) z dd+uoi/uou
for raw, want in [("dduowisz", "đươi"), ("dduowusz", "đươu"),
                  ("duowisz", "dươi")]:
    check(f"z {raw}", compose(raw) == want, compose(raw))

# (6) segment concat + office
for raw, disp, commit in [
        ("supportduowng", "supportdương", "supportdương"),
        ("helloduowng", "hellodương", "hellodương"),
        ("happyduowng", "happydương", "happydương"),
        ("windowduowng", "windowdương", "windowdương"),
        ("nguyeenxoffice", "nguyễnofice", "nguyễnoffice"),
        ("vieetjoffice", "việtofice", "việtoffice"),
        ("duowngoffice", "dươngofice", "dươngoffice"),
        ("tieengsoffice", "tiếngofice", "tiếngoffice"),
        ("cooperate", "cooperate", "cooperate")]:
    check(f"segment {raw}",
          compose(raw) == disp
          and compose_for_commit(raw) == commit,
          f"{compose(raw)}/{compose_for_commit(raw)}")

# (7) studied segment; died toan token giu corpus
check("studied", compose("studied") == "studied")
check("applied", compose("applied") == "applied")
check("died corpus", compose("died") == "điê")

# --- Wiring Service (editor) ---
check("version 51/6.5", "versionCode = 51" in GRADLE
      and 'versionName = "6.5"' in GRADLE)
# (8) o trong discard trong verify/commit, khong ngoai le tuoi
check("verify empty discard",
      "editorEmptyState(ic) == true" in SVC
      and "discardComposingFromEditor()" in SVC)
check("no fresh lone keep in service",
      "age < ComposingEchoGuard.PENDING_TRANSFORM_FRESH_MS"
      not in SVC)
# (9) commit tho qua duong chung: cac duong liet ke khong
# con ic.commitText truc tiep ngoai duong da kiem chung.
for fn in ("pasteClipboardEntry", "acceptSuggestion",
           "onAlternatePicked", "onEmojiClicked",
           "insertTranslation"):
    body = SVC.split(f"fun {fn}")[1].split("\n    private fun ")[0] \
        .split("\n    override fun ")[0]
    check(f"{fn} verified commit",
          "ic.commitText(" not in body
          and "commitTextOrKeyEvents" in body)
check("undo readopt verified",
      "ic.commitText(st.adoptedWordBefore" not in SVC)
check("grapheme delete verified",
      "ic.deleteSurroundingText(count, 0)" not in SVC
      or SVC.count("ic.deleteSurroundingText(count, 0)") == 1)
# (10) boi den trong composing
check("replace selection helper",
      "fun replaceSelectionInComposing" in SVC
      and SVC.count("replaceSelectionInComposing(") >= 3)
# (13) nhip giu xoa qua EditorCompat
check("delete repeat delay wired",
      "EditorCompat.deleteRepeatDelayMs" in SVC
      and "maxOf(30L" not in SVC)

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
           ROOT / "tests/kotlin/V62Harness.kt"]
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
        check("bien dich harness Kotlin v6.2", proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}", "V62HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness Kotlin v6.2 failures=0",
                  run.returncode == 0 and "failures=0" in run.stdout,
                  run.stdout + run.stderr)
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"\nv62 test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
