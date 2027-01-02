#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""v7.9: ho nhan doi chu khi commit token Anh.

Video may that: go character dung tung phim (cha+r=cha
hoi, r nua huy dau thanh char, acter hien character)
nhung an space thanh charracter. Doi marker rr la phim
thoat huy dau bi restoreDouble khoi phuc thanh chu doi
that o bien commit. Sua tan goc mot dang chot duy nhat
TelexEngine.tokenCommitForm (restoreDouble), moi bien
space/Enter/dau cau/so/goi y/panel/finish dung chung:
1. marker x/j khong khoi phuc (luxxury/oxygen/
   exxample/ajjax/boxxes), z giu (dazzle/puzzle);
2. echo nguyen am + cum phu am dong + stem co onset
   (charracter/pressent), giu messenger/arrange (ng),
   embarrass/harassment/assassin (ss), narrative/
   barrage (cum don), essential/essence (khong onset);
3. cum nguyen am truoc doi, khong e cam/ing/echo-ng
   (reasson/seasson/eassy/coussin/poisson/thoussand),
   giu earring/rearrange/mousse.
Chu doi Anh that van khoi phuc (office/coffee/
messenger/lesson/mission/different/possible/traffic/
classic/carry/mirror/correct/current/narrative),
escape e cam/gn giu don (casse/caffe/musse/dessign),
modifier aa/ee/oo/dd/uw/ow/aw + escape ba phim, w/o
don giu nguyen chi uw/ow/aw/oo bien doi, khong gach
chan, import WhatsApp/ZIP giu, Telegram da bo.
Version 66/7.10, update.json giu v7.9/65 (OTA rieng).
Bang ca nhan doi sai tiem an + danh doi ghi trong
harness DoubleMarkerV79Harness.
Chay: python3 tests/double_marker_v79_test.py
"""
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile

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

check("versionCode 68", "versionCode = 68" in gradle)
check("versionName 7.12", 'versionName = "7.12"' in gradle)
check("update.json van v7.11/67 (OTA rieng)",
      '"versionCode": 67' in update
      and '"versionName": "7.11"' in update)

# Mot dang chot duy nhat moi bien.
check("tokenCommitForm trong engine",
      "fun tokenCommitForm" in telex
      and "fun tokenDisplayForm" in telex)
check("service dung tokenCommitForm",
      service.count("TelexEngine.tokenCommitForm") >= 4)
check("service khong con composeForCommit rieng",
      "composeForCommit" not in service)
check("restoreDouble escape x/j + echo + cum nguyen am",
      'if (s[i] in "xj") return false' in telex
      and "charracter" in telex
      and "pre+ss+ent" in telex
      and "rea+ss+on" in telex)

# Khong gach chan/composing o tang editor xac dinh.
check("khong setComposingText trong DeterministicEditor",
      "setComposingText" not in det)

# Import WhatsApp/ZIP giu nguyen; Telegram da bo.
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

# Harness Kotlin that.
java = os.environ.get("MAKER_JAVA") or shutil.which("java") or (
    str(ANDROID_BUILD / "jdk17/bin/java")
    if (ANDROID_BUILD / "jdk17/bin/java").exists() else None)
embeddable = GRADLE_LIB / "kotlin-compiler-embeddable-1.9.22.jar"
stdlib = GRADLE_LIB / "kotlin-stdlib-1.9.22.jar"
trove = GRADLE_LIB / "trove4j-1.0.20200330.jar"
annotations = GRADLE_LIB / "annotations-24.0.1.jar"
harness = ROOT / "tests/kotlin/DoubleMarkerV79Harness.kt"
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
        check("bien dich harness v7.9", proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "DoubleMarkerV79HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness v7.9 chay sach",
                  run.returncode == 0
                  and "0 fail" in run.stdout,
                  (run.stdout + run.stderr)[-2000:])
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"double marker v7.9: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
