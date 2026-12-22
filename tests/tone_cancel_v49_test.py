# -*- coding: utf-8 -*-
"""
v4.9: video may that v4.8 user go affuck
(a -> a huyen -> af -> affu -> affuck) muon afuck.
Tester v4.8 chi di duong go thang afuck
(a -> a huyen -> au huyen -> afuc -> afuck) nen bao dat,
con duong thoat dup phim dau user that su go thi phim f
thu hai huy huyen hien af, go tiep nguyen am u guard chu
doi hoi phim huy thanh ff nhu office/mission/coffee.

Rule tong quat, khong va rieng afuck: duoi nguyen am +
ck/tch/dge khong the la chinh ta Anh cua chu doi that
(ck/tch/dge la cach viet /k/, /tsh/, /dzh/ ngay sau
nguyen am ngan, khong bao gio dung sau chu doi + nguyen
am) nen la phim huy dau chu y roi go tiep, phim huy
khong hoi thanh chu, moi dau s/f/r/x/j, ke ca khi nguyen
am duoi khong ghep cum Viet voi cum hien tai
(affeck=afeck, essack=esack, uffuck=ufuck; guard
case/cafe khong literal hoa duong thoat nay). Duoi
nguyen am mo ho con lai giu chu doi that nguyen van
(office/mission/coffee/effect/missing/correct/assign/
suffuse/issue/buffer), thoat literal o cac duoi do bang
ba phim dau (offfice/misssion/cofffee) nhu v4.6. Huy
moc w va dd da collapse san (awwake/dowwnload/dddog),
audit lai o day. Replay khong trang thai nen affu/affuc
con hien ff toi khi k khep ck moi nha afuck, cung kieu
nhap nhay san co cua coffee (cofe -> coffee) va afuck
go thang (au huyen -> afuc).

Chay: python3 tests/tone_cancel_v49_test.py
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
    KeyboardSim, compose, readopt_buffer)

ROOT = pathlib.Path(__file__).resolve().parent.parent
passed = failed = 0


def check(name, cond, extra=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        if failed <= 40:
            print("FAIL:", name, extra)


def typed(seq):
    sim = KeyboardSim()
    return [sim.press(ch) for ch in seq]


def typed_final(seq):
    sim = KeyboardSim()
    sim.type(seq)
    sim.space()
    return sim.display()


# ===== 1. Duong video tung phim + duong go thang =====
for seq, wants in [
    ("affuck", ["a", "à", "af", "afu", "afuc", "afuck"]),
    ("afuck", ["a", "à", "àu", "afuc", "afuck"]),
    ("affeck", ["a", "à", "af", "afe", "afec", "afeck"]),
    ("assuck", ["a", "á", "as", "asu", "asuc", "asuck"]),
    ("arruck", ["a", "ả", "ar", "aru", "aruc", "aruck"]),
    ("axxuck", ["a", "ã", "ax", "axu", "axuc", "axuck"]),
    ("ajjuck", ["a", "ạ", "aj", "aju", "ajuc", "ajuck"]),
    ("push", ["p", "pu", "pú", "push"]),
    ("pussh", ["p", "pu", "pú", "pus", "push"]),
    ("task", ["t", "ta", "tá", "task"]),
    ("tassk", ["t", "ta", "tá", "tas", "task"]),
    ("music", ["m", "mu", "mú", "múi", "music"]),
    ("casino",
     ["c", "ca", "cá", "cái", "casin", "casino"]),
    ("office",
     ["o", "ò", "of", "ofi", "ofic", "office"]),
    ("mission",
     ["m", "mi", "mí", "mis", "misi", "misio",
      "mission"]),
    ("coffee",
     ["c", "co", "cò", "cof", "cofe", "coffee"]),
    ("choxo", ["c", "ch", "cho", "chõ", "chỗ"]),
    ("hoawjc", ["h", "ho", "hoa", "hoă", "hoặ", "hoặc"]),
    ("dodori", ["d", "do", "đo", "đô", "đổ", "đổi"]),
]:
    check(f"tung phim {seq}", typed(seq) == wants,
          f"got {typed(seq)} want {wants}")
    check(f"go + space {seq}",
          typed_final(seq) == wants[-1] + " ",
          f"got {typed_final(seq)!r}")

# ===== 2. Ma tran tong quat moi dau / nguyen am / digraph =====
matrix = 0
for pre in "aeiouy":
    for tone in "sfrxj":
        for tail in "aeiouy":
            for dig in ("ck", "tch", "dge"):
                seq = f"{pre}{tone}{tone}{tail}{dig}"
                want = f"{pre}{tone}{tail}{dig}"
                matrix += 1
                check(f"ma tran {seq}", compose(seq) == want,
                      f"got {compose(seq)!r} want {want!r}")
                check(f"ma tran go that {seq}",
                      typed_final(seq) == want + " ",
                      f"got {typed_final(seq)!r}")
print(f"ma tran huy dau + ck/tch/dge: {matrix} ca")

onset_matrix = 0
for onset in ("", "b", "c", "ch", "m", "t", "th", "ng",
              "nh", "ph", "tr", "gi", "qu"):
    for tone in "sfrxj":
        for dig in ("ck", "tch", "dge"):
            for suf in ("", "ing", "ed", "er", "s"):
                seq = f"{onset}a{tone}{tone}u{dig}{suf}"
                want = f"{onset}a{tone}u{dig}{suf}"
                onset_matrix += 1
                check(f"onset {seq}", compose(seq) == want,
                      f"got {compose(seq)!r} want {want!r}")
print(f"ma tran onset/hau to: {onset_matrix} ca")

# ===== 3. Chu doi that + token Anh tuong tu giu nguyen =====
EXPECTED = {
    "push": "push", "task": "task", "music": "music",
    "casino": "casino", "pussh": "push", "tassk": "task",
    "worrk": "work", "ajjax": "ajax", "boxxes": "boxes",
    "hass": "has", "tesst": "test", "luxx": "lux",
    "cassa": "casa", "choxxo": "choxo",
    # Chu doi that duoi mo ho: nguyen van.
    "office": "office", "mission": "mission",
    "coffee": "coffee", "effect": "effect",
    "missing": "missing", "correct": "correct",
    "assign": "assign", "suffuse": "suffuse",
    "issue": "issue",
    # Vong sua 2: nguyen am+phim dau la tien to huy lan hai
    # (assaf) nen er/ix hien don luc composing, space chot
    # doi buffer/affix nhu traffic/asset.
    "buffer": "bufer",
    "muffin": "muffin",
    # v5.0 vong 2: asset (nguyen am+t tien to tch) hien
    # aset luc composing, space chot asset (xem vong lap
    # duoi: compose=want, space=want rieng asset ben duoi).
    "asset": "aset",
    "affair": "affair", "affix": "afix",
    "effuse": "effuse", "hassle": "hassle",
    "password": "password", "baffle": "baffle",
    "saffron": "saffron", "forward": "forward",
    "expressjs": "expressjs", "case": "case",
    "cafe": "cafe", "server": "server",
    # Ba phim dau thoat literal chu doi that.
    "offfice": "office", "misssion": "mission",
    "cofffee": "coffee", "hasssle": "hassle",
    # Huy moc w / dd khong hoi chu.
    "awwuck": "awuck", "awwake": "awake",
    "dowwnload": "download", "powwer": "power",
    "dddog": "ddog", "dddock": "ddock",
    "beeef": "beef", "gooogle": "google",
    "awwas": "awas", "dowwn": "down",
    # Tha dau tu do + chi tieng Viet giu nguyen.
    "choxo": "chỗ", "hoawjc": "hoặc", "dodori": "đổi",
    "casa": "cấ", "tieengs": "tiếng", "vuowfn": "vườn",
    "nguyeenx": "nguyễn", "lux": "lũ", "test": "tét",
    "ajax": "ẫ", "Affuck": "Afuck", "AFFUCK": "AFUCK",
}
for raw, want in EXPECTED.items():
    check(f"compose {raw}", compose(raw) == want,
          f"got {compose(raw)!r} want {want!r}")
    # asset/buffer/affix chot doi o space du composing don.
    space_want = {"asset": "asset", "buffer": "buffer",
                  "affix": "affix"}.get(raw, want)
    check(f"go tung phim + space {raw}",
          typed_final(raw) == space_want + " ",
          f"got {typed_final(raw)!r}")

# ===== 4. Xoa-go lai + readopt =====
for seq, deletes, retype, want in [
    ("affuck", 1, "k", "afuck"),
    ("affuck", 2, "ck", "afuck"),
    ("affuck", 3, "uck", "afuck"),
    ("affuck", 4, "fuck", "afuck"),
    ("affuck", 5, "affuck", "afuck"),
    ("office", 2, "ce", "office"),
    ("mission", 3, "ion", "mission"),
    ("coffee", 2, "ee", "coffee"),
    ("choxo", 1, "oox", "chỗ"),
    ("hoawjc", 1, "c", "hoặc"),
    ("dodori", 1, "i", "đổi"),
    ("push", 1, "h", "push"),
]:
    sim = KeyboardSim()
    sim.type(seq)
    for _ in range(deletes):
        sim.backspace_key()
    sim.type(retype)
    check(f"xoa-go lai {seq}-{deletes}+{retype}",
          sim.display() == want,
          f"got {sim.display()!r} want {want!r} "
          f"buffer {sim.composing!r}")

# Xoa het tung ky tu hien thi cua afuck (duong affuck):
# buffer reset sach, khong ket ff.
sim = KeyboardSim()
sim.type("affuck")
seen = []
for _ in range(5):
    sim.backspace_key()
    seen.append(sim.display())
check("xoa tung ky tu affuck",
      seen == ["afuc", "afu", "af", "a", ""],
      f"got {seen}")

for word, key, want in [
    ("affuck", "s", "afucks"), ("affuck", "f", "afuckf"),
    ("gi", "f", "gì"), ("tieng", "s", "tiếng"),
]:
    sim = KeyboardSim()
    sim.type(word)
    sim.space()
    sim.backspace_key()  # xoa khoang trang
    sim.press(key)
    check(f"readopt {word}+{key}", sim.display() == want,
          f"got {sim.display()!r} want {want!r}")
for key in "sf":
    check(f"readopt_buffer afuck+{key} null",
          readopt_buffer("afuck", key) is None,
          f"got {readopt_buffer('afuck', key)!r}")

# ===== 5. Version / update.json / source =====
gradle = (ROOT / "app/build.gradle.kts").read_text()
# v5.0 superseded: version 36/5.0, update.json giu v4.9.
check("version 36/5.0 (v5.0 superseded)",
      "versionCode = 36" in gradle
      and 'versionName = "5.0"' in gradle)
update = json.loads((ROOT / "update.json").read_text())
check("update.json giu v4.9 (v5.0 superseded)",
      update.get("versionCode") == 35
      and update.get("versionName") == "4.9",
      f"got {update.get('versionCode')}/"
      f"{update.get('versionName')}")
engine_kt = (ROOT / "app/src/main/java/com/meowlish/"
             "stickerkeyboard/telex/TelexEngine.kt").read_text()
check("engine co rule ck/tch/dge",
      'tail.startsWith("ck")' in engine_kt
      and 'tail.startsWith("tch")' in engine_kt
      and 'tail.startsWith("dge")' in engine_kt
      and "cancelDigraphTail" in engine_kt)

# ===== 6. Harness Kotlin that =====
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
embeddable = _jar("MAKER_KOTLINC_JAR",
                  TOOLS / "kotlin-embeddable.jar",
                  GRADLE_LIB / "kotlin-compiler-embeddable-1.9.22.jar")
stdlib = _jar("MAKER_STDLIB_JAR", TOOLS / "kotlin-stdlib.jar",
              GRADLE_LIB / "kotlin-stdlib-1.9.22.jar")
trove = _jar("MAKER_TROVE_JAR", TOOLS / "trove4j.jar",
             GRADLE_LIB / "trove4j-1.0.20200330.jar")
annotations = _jar("MAKER_ANNOTATIONS_JAR",
                   TOOLS / "annotations.jar",
                   GRADLE_LIB / "annotations-24.0.1.jar")
harness = ROOT / "tests/kotlin/ToneCancelV49Harness.kt"
engine = (ROOT / "app/src/main/java/com/meowlish/"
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
             str(engine), str(harness)],
            capture_output=True, text=True, timeout=600)
        check("bien dich harness Kotlin v4.9",
              proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "ToneCancelV49HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness Kotlin v4.9 failures=0",
                  run.returncode == 0
                  and "failures=0" in run.stdout,
                  run.stdout + run.stderr)
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"\ntone_cancel_v49_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
