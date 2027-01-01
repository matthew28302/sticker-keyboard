#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""v7.6: ho loi may that v7.5 whatsapp/casse/phuo.

Video may that: whatsapp trung gian u moc -> wwh ->
what -> whatsap -> whatsapp; casse + space ra casse;
p h u o mot o hien phu o mu. Ba trieu chung khop
oracle/editor truoc ban sua v7.5 (w don -> u moc,
uo -> uo mu ngam, escape ss chot doi, rewrite dau
token partial wwh) nhung versionCode giu 61 qua ba
ban build v7.5 nen may giu ban cu. v7.6:
1. versionCode 62/7.6 de may cap nhat that, update.json
   giu nguyen v7.5/61 (OTA rieng).
2. Dang hien thi/chot token la ham thuan production
   TelexEngine.tokenDisplayForm/tokenCommitForm dung
   chung moi bien commit (space/Enter/dau cau/so/ky
   tu/goi y/panel/finish/tim/dich/tran tran), Service
   khong con composeForCommit rieng o bien nao.
3. Goi y seed bang dang chot (office), cham goi y
   trung display trung gian chot dang cuoi.
4. Giu import Telegram/WhatsApp/ZIP, w/o don giu
   nguyen chi uw/ow/aw/oo bien doi, khong composing
   trong DeterministicEditor.
5. Harness Kotlin that TokenBoundaryV76Harness: tung
   phim, moi bien, moi trang thai token, editor da
   dang NFC/NFD/partial/false/throw/append/delete/
   replace.
Chay: python3 tests/token_boundary_v76_test.py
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

# Version: pha bay cung versionCode 61, update.json giu.
check("versionCode 64", "versionCode = 64" in gradle)
check("versionName 7.8", 'versionName = "7.8"' in gradle)
check("update.json van v7.7/63 (OTA rieng, v7.8 chua phat hanh)",
      '"versionCode": 63' in update
      and '"versionName": "7.7"' in update)

# Ham thuan production dung chung moi bien.
check("TokenState trong engine",
      "data class TokenState" in telex)
check("tokenDisplayForm/tokenCommitForm trong engine",
      "fun tokenDisplayForm" in telex
      and "fun tokenCommitForm" in telex
      and "fun literalTokenForm" in telex)
check("service dung tokenCommitForm",
      service.count("TelexEngine.tokenCommitForm") >= 4)
check("service dung tokenDisplayForm",
      service.count("TelexEngine.tokenDisplayForm") >= 3)
check("service khong con composeForCommit rieng",
      "composeForCommit" not in service)
check("commitWord delegate tokenCommitForm",
      "private fun commitWord" in service
      and "TelexEngine.tokenCommitForm(\n        buffer.toString(),"
      in service)

# Goi y: seed dang chot + cham trung display chot cuoi.
check("goi y seed dang chot",
      "Seed goi y bang dang CHOT" in service
      and "SuggestionEngine.suggest(" in service)
check("cham goi y trung display chot cuoi",
      "effectiveWord" in service
      and "word == composedText()" in service
      and "learnWord(effectiveWord)" in service)

# Oracle w/o don: khong w don -> u moc, chi uw/ow/aw.
check("w don khong thanh u moc",
      'Triple("w", "ư"' not in telex
      and 'Triple("uw", "ư"' in telex
      and 'Triple("ow", "ơ"' in telex
      and 'Triple("aw", "ă"' in telex
      and 'Triple("oo", "ô"' in telex)

# Import WhatsApp/ZIP giu nguyen; Telegram da go o v7.8.
for view_id in ("btn_scan_whatsapp", "btn_import_zip",
                "btn_import_files"):
    check(f"layout {view_id}", f"@+id/{view_id}" in layout)
check("khong con UI telegram",
      "telegram_link_input" not in layout
      and "btn_import_telegram" not in layout)
check("import whatsapp/zip con duong day",
      "runTelegramImport" not in main_kt
      and "onScanWhatsAppClicked" in main_kt
      and "runImportZips" in main_kt
      and "importMultipleZips" in main_kt)

# Khong gach chan/composing o tang editor xac dinh.
check("khong setComposingText trong DeterministicEditor",
      "setComposingText" not in det)

# Harness Kotlin that.
java = os.environ.get("MAKER_JAVA") or shutil.which("java") or (
    str(ANDROID_BUILD / "jdk17/bin/java")
    if (ANDROID_BUILD / "jdk17/bin/java").exists() else None)
embeddable = GRADLE_LIB / "kotlin-compiler-embeddable-1.9.22.jar"
stdlib = GRADLE_LIB / "kotlin-stdlib-1.9.22.jar"
trove = GRADLE_LIB / "trove4j-1.0.20200330.jar"
annotations = GRADLE_LIB / "annotations-24.0.1.jar"
harness = ROOT / "tests/kotlin/TokenBoundaryV76Harness.kt"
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
        check("bien dich harness v7.6", proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "TokenBoundaryV76HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness v7.6 chay sach",
                  run.returncode == 0
                  and "0 fail" in run.stdout,
                  (run.stdout + run.stderr)[-2000:])
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"token boundary v7.6: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
