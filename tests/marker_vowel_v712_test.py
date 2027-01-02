#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""v7.12: rule chung duy nhat khoi phuc marker.

User may that v7.11: i-s-s-o ra isso; tester doc lap
quet VMV 9.360 to hop thay 1.425 tone-kept (i-s-o=io
sac) va 60/180 combo doi theo onset — khoi phuc marker
phu thuoc phu am/nucleus. User nhan: "rule chung chu k
phai rule phu am nay kia".

Oracle rule chung: marker s/f/r/x/j dung ngay truoc
nguyen am la chu literal vo dieu kien — khong bao gio
la phim dau/huy/thay dau, bat ke co/khong onset, V1/V2
nao, caps; display = commit moi bien. i-s-o = iso
(i, i sac, iso), a-s-i = asi. Danh doi: ai sac dinh
go a-s-i thanh asi, dau phai go sau cum nguyen am
(ais, hoaf, aaus). Mot diem duy nhat o designation
parseSyllable (Kotlin + mirror Python), khong nhanh
onset, khong va rieng iso/character (r truoc a trong
character literal cung rule nay). Doi marker truoc
nguyen am (isso/casse/office/pizza) designation cap
bi loai cung rule, don/doi do literalChunk/
restoreDouble cu quyet nhu v7.11 (casse=case,
office/coffee/staffs/buzzed giu doi, isso/pizza giu
doi user go that; muon iso go thang i-s-o).

Version 68/7.12, update.json giu v7.11/67 (OTA rieng,
khong dung).
Chay: python3 tests/marker_vowel_v712_test.py
"""
import itertools
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from telex_test import KeyboardSim, compose, compose_for_commit  # noqa: E402

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
ANDROID_BUILD = pathlib.Path.home() / "workspace/.android-build"
GRADLE_LIB = ANDROID_BUILD / "gradle-8.7/lib"

passed = failed = 0


def check(name, cond, detail=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print(f"FAIL {name} {detail}")


gradle = (ROOT / "app/build.gradle.kts").read_text()
update = (ROOT / "update.json").read_text()
telex = (BASE / "telex/TelexEngine.kt").read_text()
check("versionCode 69", "versionCode = 69" in gradle)
check("versionName 7.13", 'versionName = "7.13"' in gradle)
check("update.json van v7.12/68 (OTA rieng)",
      '"versionCode": 68' in update
      and '"versionName": "7.12"' in update)
check("rule chung o designation Kotlin",
      "s[it + 1] in VOWELS" in telex)

# Ma tran VMV day du mirror: onset (ke ca khong onset,
# onset ket marker) x V1 x marker x V2 x caps.
ONSETS = ("", "b", "c", "ch", "d", "f", "g", "gh", "gi",
          "h", "j", "k", "kh", "l", "m", "n", "ng", "ngh",
          "nh", "p", "ph", "qu", "r", "s", "t", "th", "tr",
          "v", "x")
bad = []
matrix = 0
for onset, v1, m, v2 in itertools.product(
        ONSETS, "aeiouy", "sfrxj", "aeiouy"):
    base = onset + v1 + m + v2
    for raw in (base, base.upper(), base.capitalize()):
        matrix += 1
        if compose(raw) != raw or compose_for_commit(raw) != raw:
            bad.append((raw, compose(raw)))
check(f"VMV matrix {matrix} identity display=commit",
      not bad, f"bad={bad[:10]}")
print(f"VMV matrix mirror: {matrix} combos, {len(bad)} bad")

# Modifier pair + marker + nguyen am identity nguyen van.
bad = []
for mod, m, v2 in itertools.product(
        ("aa", "ee", "oo", "aw", "ow", "uw"), "sfrxj", "aeiouy"):
    raw = mod + m + v2
    if compose(raw) != raw or compose_for_commit(raw) != raw:
        bad.append((raw, compose(raw)))
check("modifier VMV identity", not bad, f"bad={bad[:10]}")


def keys(raw, wants):
    kb = KeyboardSim()
    seq = [kb.press(ch) for ch in raw]
    check(f"keys {raw}", seq == wants, f"{seq!r} != {wants!r}")
    check(f"commit=display {raw}",
          compose(raw) == compose_for_commit(raw) == wants[-1])
    check(f"space {raw}", kb.space() == wants[-1] + " ")


keys("iso", ["i", "í", "iso"])
keys("asi", ["a", "á", "asi"])
keys("ais", ["a", "ai", "ái"])
keys("hoaf", ["h", "ho", "hoa", "hoà"])
keys("character", ["c", "ch", "cha", "chả", "chara",
                   "charac", "charact", "characte",
                   "character"])
keys("whatsapp", ["w", "wh", "wha", "what", "whats",
                  "whatsa", "whatsap", "whatsapp"])
keys("phuo", ["p", "ph", "phu", "phuo"])
keys("cook", ["c", "co", "cô", "cook"])
keys("casse", ["c", "ca", "cá", "cas", "case"])
keys("office", ["o", "ò", "of", "offi", "offic", "office"])
keys("coffee", ["c", "co", "cò", "cof", "coffe", "coffee"])
keys("staffs", ["s", "st", "sta", "staf", "staf", "staffs"])
keys("buzzed", ["b", "bu", "buz", "buz", "buze", "buzzed"])

for raw, want in (("dataa", "dataa"), ("degree", "degree"),
                  ("daddy", "daddy"), ("vieets", "viết"),
                  ("tieengs", "tiếng"), ("dduowngf", "đường"),
                  ("present", "present"), ("reason", "reason"),
                  ("lesson", "lesson"),
                  ("messenger", "messenger"),
                  ("giraffe", "giraffe"), ("pizza", "pizza"),
                  ("music", "music"), ("basic", "basic"),
                  ("casino", "casino"), ("asia", "asia"),
                  ("taxi", "taxi"), ("lisa", "lisa"),
                  ("aasu", "aasu"), ("aaus", "ấu"),
                  ("hoasi", "hoasi"), ("hoas", "hoá"),
                  ("ASI", "ASI"), ("Asi", "Asi"),
                  ("ISO", "ISO"), ("dasaa", "dáaa"),
                  ("dasa", "dasa")):
    check(f"final {raw}",
          compose(raw) == compose_for_commit(raw) == want,
          f"compose={compose(raw)!r}")

# Bien space/Enter/dau cau/so qua KeyboardSim.
for raw, want in (("iso", "iso"), ("asi", "asi"),
                  ("character", "character"),
                  ("office", "office"), ("casse", "case")):
    for sep_name, fn, sep in (
            ("space", lambda kb: kb.space(), " "),
            ("enter", lambda kb: kb.enter_committext(), "\n"),
            ("punct", lambda kb: kb.punct("."), "."),
            ("comma", lambda kb: kb.punct(","), ",")):
        kb = KeyboardSim()
        kb.type(raw)
        check(f"bien {sep_name} {raw}",
              fn(kb) == want + sep)

# Xoa-go lai: xoa 1 ky tu hien thi roi go lai dung ky
# tu do; xoa het go lai; xoa qua marker roi go nguyen am.
for raw in ("iso", "asi", "eso", "aasi", "character",
            "office", "casse"):
    kb = KeyboardSim()
    kb.type(raw)
    want = kb.display()
    kb.backspace_key()
    check(f"xoa-go lai {raw}",
          kb.press(want[-1]) == want,
          f"got={kb.display()!r} want={want!r}")
    kb2 = KeyboardSim()
    kb2.type(raw)
    for _ in want:
        kb2.backspace_key()
    check(f"xoa het go lai {raw}",
          kb2.display() == "" and kb2.type(raw) == want)
# Xoa nguyen am cuoi: tien to hien thi con lai literal
# is/as (xoa dung 1 ky tu hien thi, khong hoi dau sac),
# go lai nguyen am ra dung iso/asi.
for raw, mid, retype, want in (
        ("iso", "is", "o", "iso"), ("asi", "as", "i", "asi")):
    kb = KeyboardSim()
    kb.type(raw)
    kb.backspace_key()  # xoa nguyen am cuoi, con dau sac
    check(f"xoa ve dau {raw}", kb.display() == mid,
          f"got={kb.display()!r}")
    check(f"go lai nguyen am {raw}",
          kb.press(retype) == want,
          f"got={kb.display()!r}")

# Harness Kotlin that (engine + DeterministicEditor).
java = os.environ.get("MAKER_JAVA") or shutil.which("java") or (
    str(ANDROID_BUILD / "jdk17/bin/java")
    if (ANDROID_BUILD / "jdk17/bin/java").exists() else None)
embeddable = GRADLE_LIB / "kotlin-compiler-embeddable-1.9.22.jar"
stdlib = GRADLE_LIB / "kotlin-stdlib-1.9.22.jar"
trove = GRADLE_LIB / "trove4j-1.0.20200330.jar"
annotations = GRADLE_LIB / "annotations-24.0.1.jar"
harness = ROOT / "tests/kotlin/MarkerVowelV712Harness.kt"
if java and embeddable.exists() and stdlib.exists():
    with tempfile.TemporaryDirectory() as tmp:
        out = pathlib.Path(tmp) / "out"
        cp = ":".join(str(x) for x in
                      (embeddable, stdlib, trove, annotations)
                      if x.exists())
        proc = subprocess.run(
            [java, "-cp", cp,
             "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
             "-no-stdlib", "-cp", str(stdlib), "-d", str(out),
             str(BASE / "telex/TelexEngine.kt"),
             str(BASE / "DeterministicEditor.kt"),
             str(harness)],
            capture_output=True, text=True, timeout=600)
        check("bien dich harness v7.12", proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-Dfile.encoding=UTF-8", "-cp",
                 f"{out}:{stdlib}",
                 "MarkerVowelV712HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness v7.12 chay sach",
                  run.returncode == 0
                  and "0 fail" in run.stdout,
                  (run.stdout + run.stderr)[-2000:])
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"marker vowel v7.12: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
