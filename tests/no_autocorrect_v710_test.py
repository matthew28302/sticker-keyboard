#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""v7.10: khong tu sua/dao/nhan doi/xoa chu (video chr).

User chot: "sao chu lai tu sua vay, k duoc. chi thay doi
khi no la telex, tuc la them dau hay chu e e thanh e, chu
k chu dong sua chu. go sai thi xoa, chu k de tu sua vay.
de loan lam". Ban phim chi bien doi tai cho dung Telex:
nguyen am da co truoc + phim dau s/f/r/x/j moi bam (ke ca
sau coda vieets=viet co dau), cap modifier ke nhau
aa/ee/oo/dd/aw/ow/uw. Marker/modifier truoc nguyen am la
chu thuong giu nguyen vi tri moi phim trung gian
(c/ch/chr/chra/chrac, chrrac giu ca hai r, drama/shop/
trend identity), khong pending marker, khong reorder,
khong echo nguyen am, khong hoan vi cluster, khong d...d
tha tu do, khong w sau coda ap nguoc. Display = commit o
moi bien (office/coffee hien du doi, casse hien case,
character/whatsapp/phuo/cook giu oracle), khong gach
chan, import WhatsApp/ZIP giu, Telegram da bo khong khoi
phuc. Version 66/7.10, update.json giu v7.9/65 (OTA rieng).
Danh doi: tha dau tu do thu hep — phim dau bam truoc
nguyen am khong con ap nguoc khi nguyen am toi sau; muon
dau phai bam sau nguyen am dich/coda Telex chuan.
Chay: python3 tests/no_autocorrect_v710_test.py
"""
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


service = (BASE / "StickerKeyboardService.kt").read_text()
telex = (BASE / "telex/TelexEngine.kt").read_text()
det = (BASE / "DeterministicEditor.kt").read_text()
main_kt = (BASE / "MainActivity.kt").read_text()
gradle = (ROOT / "app/build.gradle.kts").read_text()
update = (ROOT / "update.json").read_text()
layout = (ROOT / "app/src/main/res/layout/activity_main.xml").read_text()

check("versionCode 69", "versionCode = 69" in gradle)
check("versionName 7.13", 'versionName = "7.13"' in gradle)
check("update.json van v7.12/68 (OTA rieng)",
      '"versionCode": 68' in update
      and '"versionName": "7.12"' in update)
check("khong setComposingText trong DeterministicEditor",
      "setComposingText" not in det)
for view_id in ("btn_scan_whatsapp", "btn_import_zip",
                "btn_import_files"):
    check(f"layout {view_id}", f"@+id/{view_id}" in layout)
check("khong con UI telegram",
      "telegram_link_input" not in layout
      and "btn_import_telegram" not in layout)
check("import whatsapp/zip con duong day",
      "runTelegramImport" not in main_kt
      and "onScanWhatsAppClicked" in main_kt
      and "runImportZips" in main_kt)
check("display=commit trong engine",
      "fun tokenDisplayForm" in telex
      and "tokenCommitForm(raw, state)" in telex
      and "fun compose(raw: String): String = composeForCommit(raw)"
      in telex)


def identity_keys(raw):
    kb = KeyboardSim()
    seq = [kb.press(ch) for ch in raw]
    want = [raw[:i + 1] for i in range(len(raw))]
    check(f"identity tung phim {raw}", seq == want,
          f"{seq!r} != {want!r}")
    check(f"commit=display {raw}",
          compose(raw) == compose_for_commit(raw) == raw)
    check(f"space {raw}", kb.space() == raw + " ")


for raw in ("chrac", "chrrac", "drama", "shop", "trend",
            "whatsapp", "phuo", "hso", "phjee", "wo", "woi",
            "keue", "dad", "dodori", "hoacw"):
    identity_keys(raw)

for raw, want in (("cook", "cook"), ("casse", "case"),
                  ("character", "character"),
                  ("office", "office"), ("coffee", "coffee"),
                  ("vieets", "viết"), ("hoawjc", "hoặc"),
                  ("tieengs", "tiếng"), ("dduowngf", "đường")):
    kb = KeyboardSim()
    got = kb.type(raw)
    check(f"final {raw}", got == want
          and compose(raw) == compose_for_commit(raw) == want,
          f"sim={got!r} compose={compose(raw)!r}")
    check(f"space final {raw}", kb.space() == want + " ")

# Systematic onset + marker + nguyen am identity (mirror).
bad = []
for onset in ("", "h", "ph", "s", "sh", "f", "fr", "j", "chr",
              "dr", "tr", "str", "qu", "gi", "ng", "ngh", "kh",
              "th", "c", "ch", "g", "k", "b", "d", "t", "x", "r"):
    for tone in "sfrxj":
        for vowel in "aeiou":
            raw = onset + tone + vowel
            if compose(raw) != raw or compose_for_commit(raw) != raw:
                bad.append(raw)
check("systematic onset-marker-vowel 650 dang", not bad,
      f"bad={bad[:10]}")

# Harness Kotlin that.
java = os.environ.get("MAKER_JAVA") or shutil.which("java") or (
    str(ANDROID_BUILD / "jdk17/bin/java")
    if (ANDROID_BUILD / "jdk17/bin/java").exists() else None)
embeddable = GRADLE_LIB / "kotlin-compiler-embeddable-1.9.22.jar"
stdlib = GRADLE_LIB / "kotlin-stdlib-1.9.22.jar"
trove = GRADLE_LIB / "trove4j-1.0.20200330.jar"
annotations = GRADLE_LIB / "annotations-24.0.1.jar"
harness = ROOT / "tests/kotlin/NoAutocorrectV710Harness.kt"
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
        check("bien dich harness v7.10", proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "NoAutocorrectV710HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness v7.10 chay sach",
                  run.returncode == 0
                  and "0 fail" in run.stdout,
                  (run.stdout + run.stderr)[-2000:])
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"no autocorrect v7.10: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
