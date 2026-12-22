# -*- coding: utf-8 -*-
"""
v4.6: phim huy dau la phim chuc nang, chu go tiep noi thang.

Video user v4.5: go p-u-s ra pu sac, bam s nua huy dau ra pus,
bam h thanh pussh (2 chu s). Tester v4.5 chi compose("push")
nguyen van nen bao dat ma may that van loi: user go duong thoat
Telex chuan (dup phim dau huy dau) roi go tiep, guard cau truc
hoi phim huy thanh chu thua. Audit ho tuong tu s/f/r/x/j +
mu/moc/dd: huy mu/moc/dd + chu tiep da collapse san
(beeefs/gooogle/dowwnload/dddosh), chi huy dau thanh bi hoi
chu. Rule tong quat, khong va rieng push: chi collapse khi
phan sau phim huy khong the la cach viet Anh cua chu doi do
(go ba, duoi toan phu am, x/j doi, rr truoc phu am, cum la
sau ss/ff nhu sh/sk/ft); chu doi Anh that giu nguyen van
(hassle/mission/coffee/password/passport/offhand/baffle/
saffron/offset/misstep/forward/expressjs). Danh doi hep ghi
ro trong test: asshole=ashole, exxon=exon, proffile/datta
mo ho voi office/gamma nen giu nguyen van (duong viet dung
profile van dung, user/data van doc tieng Viet theo chot
chi tieng Viet). v5.0 superseded usser/disscussion: usser
composing user, space chot usser (duoi er la tien to huy
dau lan hai nen khong chung minh doi luc go, nhu buffer/
affix composing bufer/afix chot doi o commit); disscussion
hai site huy dau, duoi ion chung minh doi o phim khep nen
composing + space deu nguyen van disscussion (ky vong cu
discusion da bo). Danh doi ghi STATUS v5.0.
Chay: python3 tests/tone_cancel_v46_test.py
"""
import json
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from telex_test import KeyboardSim, compose  # noqa: E402

ROOT = pathlib.Path(__file__).resolve().parent.parent
passed = failed = 0


def check(name, cond, extra=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name, extra)


# Tung phim ca hai duong: viet dung chinh ta + thoat huy dau.
for seq, wants in [
    ("push", ["p", "pu", "pú", "push"]),
    ("pussh", ["p", "pu", "pú", "pus", "push"]),
    ("task", ["t", "ta", "tá", "task"]),
    ("tassk", ["t", "ta", "tá", "tas", "task"]),
    ("fish", ["f", "fi", "fí", "fish"]),
    ("fissh", ["f", "fi", "fí", "fis", "fish"]),
    ("work", ["ư", "ươ", "ưở", "work"]),
    ("worrk", ["ư", "ươ", "ưở", "ươr", "work"]),
]:
    sim = KeyboardSim()
    for ch, want in zip(seq, wants):
        sim.type(ch)
        check(f"tung phim {seq} -> {want}", sim.display() == want,
              f"got {sim.display()}")

EXPECTED = {
    # Thoat huy dau s/f/r/x/j + chu tiep theo.
    "pussh": "push", "pusshing": "pushing", "pusshed": "pushed",
    "fissh": "fish", "cassh": "cash", "wassh": "wash",
    "wissh": "wish", "tassk": "task", "tassks": "tasks",
    "tassking": "tasking", "dissk": "disk", "assk": "ask",
    "disscover": "discover", "sofftware": "software",
    "offfice": "office", "cofffee": "coffee",
    "hasssle": "hassle", "misssion": "mission",
    "passsword": "password", "passsport": "passport",
    "worrk": "work", "worrking": "working", "worrd": "word",
    "serrver": "server", "errror": "error", "urrl": "url",
    "orrg": "org", "porrt": "port", "ajjax": "ajax",
    "boxxes": "boxes", "nexxt": "next",
    "warrning": "warning", "warrm": "warm",
    # Anh viet dung chinh ta giu nguyen van.
    "push": "push", "task": "task", "work": "work",
    "server": "server", "hassle": "hassle",
    "mission": "mission", "coffee": "coffee",
    "password": "password", "passport": "passport",
    "offhand": "offhand", "difficult": "difficult",
    "issue": "issue", "tissue": "tissue", "tussle": "tussle",
    "offset": "offset", "saffron": "saffron",
    "baffle": "baffle", "misstep": "misstep",
    "forward": "forward", "expressjs": "expressjs",
    "crosscheck": "crosscheck", "discussion": "discussion",
    "discover": "discover", "software": "software",
    "profile": "profile",
    # Huy mu/moc/dd + chu tiep theo (da dung tu truoc).
    "beeef": "beef", "beeefs": "beefs", "gooogle": "google",
    "boook": "book", "dooors": "doors", "dowwn": "down",
    "dowwnload": "download", "powwer": "power",
    "wwas": "was", "dddos": "ddos", "dddosh": "ddosh",
    # Telex Viet tha dau tu do khong pha.
    "choxo": "chỗ", "choxxo": "choxo", "casa": "cấ",
    "cassa": "casa", "sara": "sẩ", "tese": "tế",
    "lux": "lũ", "test": "tét", "hoawjc": "hoặc",
    "dodori": "đổi", "nguyene": "nguyên", "luuwj": "lựu",
    "casaa": "cáaa", "cheese": "chếe", "chusii": "chúii",
    "vuowfnnn": "vườnnn", "awss": "ăs", "wass": "ưas",
    "wuss": "ưus", "woff": "ươf",
    # Hoa.
    "Pussh": "Push", "PUSSH": "PUSH", "Push": "Push",
    # Danh doi hep/mo ho, ghi ro chu khong giau.
    # usser/disscussion v5.0 o block rieng duoi (composing
    # khac ban chot space nen khong nam trong EXPECTED).
    "asshole": "ashole", "exxon": "exon",
    "proffile": "proffile",
    "datta": "datta",
    "user": "uẻ", "data": "dât",
}
for raw, want in EXPECTED.items():
    sim = KeyboardSim()
    sim.type(raw)
    check(f"go {raw}", sim.display() == want,
          f"want {want} got {sim.display()}")
    check(f"compose {raw}", compose(raw) == want,
          f"got {compose(raw)}")

# v5.0: huy dau thang luc go, chot doi o commit. usser/
# buffer/affix duoi er/ix (nguyen am + phim dau la tien to
# huy dau lan hai: assaf/arrar) khong chung minh doi luc
# go -> composing chu don, space chot chu doi nguyen van
# nhu traffic/lessen. disscussion hai site huy dau (ss...ss)
# phan loai tung site, duoi ion chung minh doi o phim khep
# n nen composing da nguyen van, space giu nguyen; khong
# con discusion nhu v4.6. Day la he qua chu y cua co che
# v5.0, khong phai loi logic (STATUS v5.0 vong sua 2/3).
for raw, composing, committed in [
        ("usser", "user", "usser"),
        ("buffer", "bufer", "buffer"),
        ("affix", "afix", "affix"),
        ("disscussion", "disscussion", "disscussion")]:
    sim = KeyboardSim()
    sim.type(raw)
    check(f"v5.0 go {raw} composing {composing}",
          sim.display() == composing, f"got {sim.display()}")
    check(f"v5.0 compose {raw}", compose(raw) == composing,
          f"got {compose(raw)}")
    sim.space()
    check(f"v5.0 space {raw} chot {committed}",
          sim.display() == committed + " ",
          f"got {sim.display()!r}")

# Xoa go lai + chot space tren duong thoat huy dau.
for seq, want in [("pussh", "push"), ("tassk", "task"),
                  ("worrking", "working"), ("ajjax", "ajax"),
                  ("offfice", "office"), ("hasssle", "hassle")]:
    sim = KeyboardSim()
    sim.type(seq)
    sim.backspace_key()
    sim.type(seq[-1])
    check(f"xoa go lai {seq}", sim.display() == want,
          f"got {sim.display()}")
    sim = KeyboardSim()
    sim.type(seq)
    sim.space()
    check(f"space {seq}", sim.display() == want + " ",
          f"got {sim.display()!r}")

sim = KeyboardSim()
sim.type("pussh")
sim.backspace_key()
check("pussh xoa 1 -> pus", sim.display() == "pus",
      f"got {sim.display()}")
sim.backspace_key()
check("pus xoa tiep -> pu", sim.display() == "pu",
      f"got {sim.display()}")

# Version + OTA: v5.0 superseded (36/5.0, update.json giu
# nguyen v4.9 da phat hanh day du SHA, chua push v5.0).
gradle = (ROOT / "app/build.gradle.kts").read_text()
check("version 36/5.0 (v5.0 superseded)",
      "versionCode = 36" in gradle
      and 'versionName = "5.0"' in gradle)
update = json.loads((ROOT / "update.json").read_text())
check("update.json giu v4.9 da dien SHA (v5.0 superseded)",
      update["versionCode"] == 35
      and update["versionName"] == "4.9"
      and len(update["sha256"]) == 64)
manifest = (ROOT / "make_manifest_v46.py").read_text()
check("manifest v46 loai update.json",
      '"update.json"' not in manifest.split("FILES = [")[1]
      .split("]")[0])
status = (ROOT / "STATUS.md").read_text()
check("STATUS co muc v5.0 + chua push (v5.0 superseded)",
      "v5.0" in status[:4000] and "affuck" in status[:4000]
      and "CHƯA push" in status[:4000])

# Harness Kotlin that: compose bang token + tung phim.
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
harness = ROOT / "tests/kotlin/ToneCancelV46Harness.kt"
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
        check("bien dich harness Kotlin v4.6",
              proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "ToneCancelV46HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness Kotlin v4.6 failures=0",
                  run.returncode == 0
                  and "failures=0" in run.stdout,
                  run.stdout + run.stderr)
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"\ntone_cancel_v46_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
