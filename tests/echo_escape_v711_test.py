#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""v7.11: ra loi ngam sau v7.10 on dinh (user dan test ki
moi case da bao, sua tan goc khong va rieng tu).

Loi tim duoc: escapeParse con hai nhanh echo cu —
nguyen am doi cuoi token + cung nguyen am o xa truoc do
(dataa=data, degree=degre, voodoo=voodo, estee=este,
perigee/escapee/devotee/absentee mat chu cuoi) va
d...dd (dadd=dad, daddy=dady, daddn=dadn). Cap doi
khong he render mu/đ tren man hinh (data/degree/dad
identity tung phim; echo-modifier va d...d tha tu do
da bo o v7.10) nen phim cuoi khong thoat cai gi: tha
no la mat chu tu sua, trai nguyen tac "go sai giu
nguyen sai de user xoa, chi Telex tai cho". v7.11 bo
hai nhanh o ca Kotlin va mirror Python; escape chi
con ba phim lap (aaa=aa, seee=see, ddd=dd) va ww sau
nguyen am da moc (aww=aw, canww=canw, caaac=caac).
Mirror Python cung thieu modifierCancelCodaParse
(caaac/cawwn/hoawwc lech Kotlin) — bo sung 1:1.

Audit ho kem: corpus am tiet Viet/Anh identity,
marker/modifier moi vi tri, nguyen am-marker-nguyen
am, chu doi that/escape, bien space/Enter/dau cau/so
editor NFC/NFD, xoa-go lai, viet hoa/Caps, doan
Anh-Viet dai, case user tung phim (character, chr/
chrac, whatsapp, casse, phuo, cook, drama/shop/trend,
office/coffee/messenger). Version 67/7.11,
update.json giu v7.10/66 (OTA rieng, khong dung).
Chay: python3 tests/echo_escape_v711_test.py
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
det = (BASE / "DeterministicEditor.kt").read_text()
check("versionCode 69", "versionCode = 69" in gradle)
check("versionName 7.13", 'versionName = "7.13"' in gradle)
check("update.json van v7.12/68 (OTA rieng)",
      '"versionCode": 68' in update
      and '"versionName": "7.12"' in update)
check("khong setComposingText trong DeterministicEditor",
      "setComposingText" not in det)
check("kotlin bo nhanh echo escape",
      "c in s.dropLast(3)" not in telex
      and "'d' in s.dropLast(2)" not in telex)


def identity_keys(raw):
    kb = KeyboardSim()
    seq = [kb.press(ch) for ch in raw]
    want = [raw[:i + 1] for i in range(len(raw))]
    check(f"identity tung phim {raw}", seq == want,
          f"{seq!r} != {want!r}")
    check(f"commit=display {raw}",
          compose(raw) == compose_for_commit(raw) == raw)
    check(f"space {raw}", kb.space() == raw + " ")


# Ho loi v7.11 identity tung phim.
for raw in ("degree", "dataa", "canaa", "daddy", "dadd",
            "employee", "committee", "tattoo",
            "shampoo", "bamboo", "cuckoo", "dataabase",
            "daddbase", "daddn", "mamaa", "papaa", "nenee",
            "dodoo"):
    identity_keys(raw)
# Tien to la am tiet Telex hop le (voo=vo mu, es=e sac)
# thi trung gian co dau, final identity + space giu du chu.
for raw in ("voodoo", "estee", "perigee", "escapee",
            "devotee", "absentee", "referee", "boohoo", "guarantee"):
    kb = KeyboardSim()
    kb.type(raw)
    check(f"final identity {raw}",
          compose(raw) == compose_for_commit(raw) == raw
          and kb.space() == raw + " ")

# Systematic echo-pair + d...dd (mirror).
bad = []
for onset, v, mid in itertools.product(
        ("", "b", "ch", "d", "g", "h", "k", "m", "n", "ng",
         "ph", "t", "th", "tr", "v"),
        "aeo",
        ("b", "c", "g", "h", "k", "l", "m", "n", "p", "t",
         "v", "ng", "nh", "st")):
    raw = onset + v + mid + v * 2
    if compose(raw) != raw or compose_for_commit(raw) != raw:
        bad.append(raw)
check("systematic echo-pair identity", not bad, f"bad={bad[:10]}")
bad = []
for pre, tail in itertools.product(
        ("da", "ba", "ca", "do", "du", "de", "data", "sud",
         "mid", "ad", "od"),
        ("", "y", "a", "e", "n", "ng", "ly", "base")):
    raw = pre + "dd" + tail
    if "ddd" in raw:
        continue
    if compose(raw) != raw:
        bad.append(raw)
check("systematic d-dd identity", not bad, f"bad={bad[:10]}")

# Escape that + case user + Telex chuan + Caps.
for raw, want in (("caaa", "caa"), ("seee", "see"),
                  ("tooo", "too"), ("ddd", "dd"),
                  ("aww", "aw"), ("canww", "canw"),
                  ("caaac", "caac"), ("cawwn", "cawn"),
                  ("hoawwc", "hoawc"), ("character", "character"),
                  ("office", "office"), ("coffee", "coffee"),
                  ("messenger", "messenger"), ("casse", "case"),
                  ("cook", "cook"), ("vieets", "viết"),
                  ("tieengs", "tiếng"), ("dduowngf", "đường"),
                  ("Vieets", "Viết"), ("VIEETS", "VIẾT"),
                  ("Degree", "Degree"), ("DEGREE", "DEGREE"),
                  ("Daddy", "Daddy"), ("WhatsApp", "WhatsApp")):
    kb = KeyboardSim()
    got = kb.type(raw)
    check(f"final {raw}", got == want
          and compose(raw) == compose_for_commit(raw) == want,
          f"sim={got!r} compose={compose(raw)!r}")
    check(f"space final {raw}", kb.space() == want + " ")

for raw in ("chr", "chrac", "drama", "shop", "trend",
            "whatsapp", "phuo", "wo", "woi", "keue", "dad",
            "hoacw"):
    identity_keys(raw)
for raw in ("asa", "ese", "oso", "use", "osa"):
    check(f"vmv final identity {raw}", compose(raw) == raw)
# Ho tester doc lap (doi chieu v7.10): bosses/kissed/
# puffed/xoxo/jaja da identity o v7.10; buzzed/staffs/
# cliffs/quarrelled/cofffee con tai hien, sua v7.11.
# USA/SOS (HAS=HA sac oracle khoa) va aaaaaaaaaa
# (aaaa=aaa escape khoa) la tradeoff giu nguyen.
for raw, want in (("bosses", "bosses"), ("kissed", "kissed"),
                  ("buzzed", "buzzed"), ("staffs", "staffs"),
                  ("cliffs", "cliffs"), ("puffed", "puffed"),
                  ("stuffs", "stuffs"), ("jazzed", "jazzed"),
                  ("xoxo", "xoxo"), ("jaja", "jaja"),
                  ("quarrelled", "quarrelled"),
                  ("squirrel", "squirrel"),
                  ("cofffee", "coffee"), ("asssee", "assee"),
                  ("USA", "USA"), ("SOS", "SÓ"),  # v7.12 VMV caps literal
                  ("aaaaaaaaaa", "aaaaaaaaa"),
                  ("class", "clas"), ("room", "rôm")):
    check(f"tester {raw}", compose(raw) == want,
          f"compose={compose(raw)!r}")

# Harness Kotlin that.
java = os.environ.get("MAKER_JAVA") or shutil.which("java") or (
    str(ANDROID_BUILD / "jdk17/bin/java")
    if (ANDROID_BUILD / "jdk17/bin/java").exists() else None)
embeddable = GRADLE_LIB / "kotlin-compiler-embeddable-1.9.22.jar"
stdlib = GRADLE_LIB / "kotlin-stdlib-1.9.22.jar"
trove = GRADLE_LIB / "trove4j-1.0.20200330.jar"
annotations = GRADLE_LIB / "annotations-24.0.1.jar"
harness = ROOT / "tests/kotlin/EchoEscapeV711Harness.kt"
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
        check("bien dich harness v7.11", proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "EchoEscapeV711HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness v7.11 chay sach",
                  run.returncode == 0
                  and "0 fail" in run.stdout,
                  (run.stdout + run.stderr)[-2000:])
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"echo escape v7.11: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
