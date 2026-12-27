#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""v5.9 audit sau v5.8: segment yeu khong pha token dai.

Loi that (probe 300 token Anh/IT + doi chieu corpus cu):
segment explicit yeu ho oo/ow/uw/w mo trong token nhieu nhom
nguyen am an token Anh/IT thong dung — welcome/window/windows/
winter/wonderful (w+nguyen am), download/shutdown (ow+coda n),
afternoon/reboot/doodle (oo khong dau), answer/write (w+dau
khong coda), android (dd khong ke d...d + dau+luot).
Rule tong quat: segment ho o/ow/uw/w chi mo khi dau+coda hoac
coda ng/nh/ch; dd don le chi mo khi dd ke nhau/dau+coda/coda
ng/nh/ch. Segment Viet manh + toan token giu nguyen.
Danh doi ghi ro: segment ngang/dau luot khong coda ho nay
trong concat khong cach (tuowilesson/muowiflesson) khong mo;
bathroom/bedroom (dau+coda m) va wrong/worst (dau+coda) van
doc Viet nhu oracle segment manh; ss/ff cuoi token (stuff/
glass/business/address) van theo rule huy dau, escape bang
ba phim marker.
"""
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from telex_test import KeyboardSim, compose, compose_for_commit  # noqa: E402

passed = failed = 0


def check(name, cond, detail=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print(f"FAIL {name} {detail}")


def expect(raw, display, commit=None):
    commit = display if commit is None else commit
    check(f"compose {raw}", compose(raw) == display,
          f"want {display} got {compose(raw)}")
    check(f"commit {raw}", compose_for_commit(raw) == commit,
          f"want {commit} got {compose_for_commit(raw)}")
    kb = KeyboardSim()
    kb.type(raw)
    check(f"typed {raw}", kb.display() == display,
          f"want {display} got {kb.display()}")
    kb.space()
    check(f"space {raw}", kb.display() == commit + " ",
          f"want {commit} got {kb.display()!r}")


# 1. Token Anh/IT segment yeu: identity tung phim + commit.
for w in """welcome window windows winter wonderful download
shutdown afternoon reboot doodle answer write android woman
women work working world word words shop happy database
afuck push horizon keyboard clipboard upload facebook youtube
google microsoft outlook hotmail username settings hosting
directadmin viettel samsung realme xiaomi huawei
nokia oppo vivo gmail icloud linux ubuntu debian centos nginx
apache mysql server domain client network security backup
restore update upgrade online""".split():
    expect(w, w)
expect("office", "ofice", "office")      # doi marker: display don
expect("giraffe", "girafe", "giraffe")
expect("musse", "muse", "muse")          # escape e cam v5.7 giu
expect("password", "pasword", "password")

# 2. Segment Viet manh + toan token khong doi.
for raw, want in [
    ("duowngsupport", "dươngsupport"), ("hoocjlesson", "hộclesson"),
    ("coonglesson", "cônglesson"), ("nguyeenxlesson", "nguyễnlesson"),
    ("tieenglesson", "tiênglesson"), ("ddaanglesson", "đânglesson"),
    ("bieenlesson", "biênlesson"), ("ddoirlesson", "đỏilesson"),
    ("muownglesson", "mươnglesson"), ("dduowngsupport", "đươngsupport"),
    ("pheej", "phệ"), ("deer", "dể"), ("bees", "bế"),
    ("tuowi", "tươi"), ("muowif", "mười"), ("dduwowngf", "đường"),
    ("nguyeenx", "nguyễn"), ("hoawjc", "hoặc"), ("dodori", "đổi"),
    ("tieengs", "tiếng"), ("quas", "quá"), ("hso", "hó"),
    ("sho", "sho"), ("fas", "fá"), ("fre", "fre"),
]:
    expect(raw, want, want) if "lesson" not in raw and "support" not in raw \
        else check(f"commit {raw}", compose_for_commit(raw) == want,
                   f"want {want} got {compose_for_commit(raw)}")

# 3. Danh doi ghi ro, khong doi len.
expect("tuowilesson", "tuowileson", "tuowilesson")
expect("bathroom", "bathổm", "bathổm")
expect("wrong", "ưởng", "ưởng")
expect("stuff", "stuf", "stuf")
expect("stufff", "stuff", "stuff")
expect("wordpress", "wordpres", "wordpres")  # ss cuoi: escape wordpresss
expect("offline", "ofline", "offline")

# 4. Xoa-go lai + cau dai tron Viet/Anh.
kb = KeyboardSim()
kb.type("welcome")
kb.backspace_key(); kb.backspace_key()
check("DEL welcome", kb.display() == "welco", kb.display())
kb.type("me")
check("retype welcome", kb.display() == "welcome", kb.display())
kb = KeyboardSim()
for ch in "xin chaof, download window android tieengs vieetj":
    if ch == " ":
        kb.space()
    elif ch == ",":
        kb.punct(",")
    else:
        kb.press(ch)
check("cau tron", kb.display() ==
      "xin chào, download window android tiếng việt", kb.display())

# 5. Harness Kotlin that (mirror parity).
import os
import shutil
import subprocess
import tempfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
ANDROID_BUILD = pathlib.Path.home() / "workspace/.android-build"
GRADLE_LIB = ANDROID_BUILD / "gradle-8.7/lib"


def _jar(env_name, candidate):
    if os.environ.get(env_name):
        return os.environ[env_name]
    return str(candidate) if candidate.exists() else None


java = os.environ.get("MAKER_JAVA") or shutil.which("java") or (
    str(ANDROID_BUILD / "jdk17/bin/java")
    if (ANDROID_BUILD / "jdk17/bin/java").exists() else None)
embeddable = _jar("MAKER_KOTLINC_JAR",
                  GRADLE_LIB / "kotlin-compiler-embeddable-1.9.22.jar")
stdlib = _jar("MAKER_STDLIB_JAR",
              GRADLE_LIB / "kotlin-stdlib-1.9.22.jar")
trove = _jar("MAKER_TROVE_JAR", GRADLE_LIB / "trove4j-1.0.20200330.jar")
annotations = _jar("MAKER_ANNOTATIONS_JAR",
                   GRADLE_LIB / "annotations-24.0.1.jar")
harness = ROOT / "tests/kotlin/WeakSegmentV59Harness.kt"
engine_kt = (ROOT / "app/src/main/java/com/meowlish/"
             "stickerkeyboard/telex/TelexEngine.kt")
if harness.exists() and java and embeddable and stdlib:
    with tempfile.TemporaryDirectory() as tmp:
        out = pathlib.Path(tmp) / "classes"
        out.mkdir()
        proc = subprocess.run(
            [java, "-cp",
             ":".join(x for x in (embeddable, stdlib, trove,
                                  annotations) if x),
             "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
             "-no-stdlib", "-cp", stdlib, "-d", str(out),
             str(engine_kt), str(harness)],
            capture_output=True, text=True, timeout=600)
        check("bien dich harness Kotlin v5.9", proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "WeakSegmentV59HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness Kotlin v5.9 chay sach",
                  run.returncode == 0,
                  (run.stdout + run.stderr)[-2000:])
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"weak segment v5.9: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
