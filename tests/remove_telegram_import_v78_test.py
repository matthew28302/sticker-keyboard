#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""v7.8: go import Telegram, giu WhatsApp/ZIP + du lieu cu.

Contract tinh: khong con UI dan link Telegram, importer,
WebM/TGS conversion, Lottie; quet WhatsApp SAF + import ZIP
con nguyen; sticker/manifest da nhap tu truoc van doc duoc
(LegacyImportedManifest + tien to _telegram_ cua file
manifest cu, harness Kotlin that); version 66/7.10.
Chay: python3 tests/remove_telegram_import_v78_test.py
"""
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
STICKERS = BASE / "stickers"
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


main_kt = (BASE / "MainActivity.kt").read_text()
store_kt = (STICKERS / "StickerStore.kt").read_text()
layout = (ROOT / "app/src/main/res/layout/activity_main.xml").read_text()
strings = (ROOT / "app/src/main/res/values/strings.xml").read_text()
gradle = (ROOT / "app/build.gradle.kts").read_text()

check("versionCode 67", "versionCode = 67" in gradle)
check("versionName 7.11", 'versionName = "7.11"' in gradle)

# Khong con duong import Telegram
for gone in ("TelegramStickerImporter.kt", "TelegramStickerLogic.kt",
             "WebmToGif.kt", "TgsToGif.kt"):
    check(f"da xoa {gone}", not (STICKERS / gone).exists())
check("khong UI dan link telegram",
      "telegram_link_input" not in layout
      and "btn_import_telegram" not in layout
      and "import_telegram_" not in layout
      and "import_telegram_" not in strings)
check("khong handler/importer telegram trong MainActivity",
      "runTelegramImport" not in main_kt
      and "TelegramStickerImporter" not in main_kt
      and "addstickers" not in main_kt
      and "stickerapi" not in main_kt)
check("khong lottie dependency",
      "com.airbnb.android:lottie:" not in gradle)
app_src = "\n".join(
    p.read_text(errors="ignore")
    for p in (ROOT / "app/src").rglob("*.kt"))
check("khong con WebmToGif/TgsToGif/addstickers trong app",
      "WebmToGif" not in app_src and "TgsToGif" not in app_src
      and "addstickers" not in app_src)

# WhatsApp SAF + ZIP con nguyen
check("whatsapp scanner con", (STICKERS / "WhatsAppStickerScanner.kt").exists())
check("whatsapp UI + handler con",
      "btn_scan_whatsapp" in layout
      and "onScanWhatsAppClicked" in main_kt
      and "OpenDocumentTree" in main_kt)
check("zip import con",
      "btn_import_zip" in layout
      and "runImportZips" in main_kt
      and "importMultipleZips" in main_kt
      and "importZipLauncher" in main_kt)

# Du lieu da nhap tu truoc: manifest cu van doc, khong xoa
check("legacy manifest reader con",
      (STICKERS / "LegacyImportedManifest.kt").exists()
      and "LegacyImportedManifest.parseManifestRefs" in store_kt
      and "LegacyImportedManifest.panelSequence" in store_kt)
check("tien to manifest cu giu nguyen",
      '"_telegram_"' in store_kt)

# Harness Kotlin that cho legacy manifest
java = os.environ.get("MAKER_JAVA") or shutil.which("java")
embeddable = GRADLE_LIB / "kotlin-compiler-embeddable-1.9.22.jar"
stdlib = GRADLE_LIB / "kotlin-stdlib-1.9.22.jar"
trove = GRADLE_LIB / "trove4j-1.0.20200330.jar"
annotations = GRADLE_LIB / "annotations-24.0.1.jar"
harness = ROOT / "tests/kotlin/LegacyImportedManifestV78Harness.kt"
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
             str(STICKERS / "LegacyImportedManifest.kt"),
             str(harness)],
            capture_output=True, text=True, timeout=600)
        check("bien dich harness v7.8", proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "LegacyImportedManifestV78HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness v7.8 chay sach",
                  run.returncode == 0
                  and "0 fail" in run.stdout,
                  (run.stdout + run.stderr)[-2000:])
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"remove telegram import v7.8: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
