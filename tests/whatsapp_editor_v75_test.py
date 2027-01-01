#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""v7.5 (cap nhat v7.8): quet WhatsApp SAF + sua ho loi
editor partial whatsapp->wwh. Import Telegram da go o v7.8
(xem remove_telegram_import_v78_test.py).

1. Harness Kotlin that (EditorPartialV75Harness): classify
   replace/append partial moi ho modifier/dau, NFC/NFD,
   co/khong con tro, false/throw, trung gian tung phim
   whatsapp/cook/drama/shop, doan Anh-Viet, corpus basic.
2. Contract tinh: nut Quet WhatsApp trong muc Nhap sticker,
   SAF OpenDocumentTree + takePersistableUriPermission,
   khong quyen nguy hiem moi, ZIP import cu giu nguyen,
   versionCode 66/7.10, khong con UI/dependency Telegram.
Chay: python3 tests/whatsapp_editor_v75_test.py
"""
import os
import pathlib
import re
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


main_kt = (BASE / "MainActivity.kt").read_text()
det_kt = (BASE / "DeterministicEditor.kt").read_text()
service_kt = (BASE / "StickerKeyboardService.kt").read_text()
wa_kt = (BASE / "stickers/WhatsAppStickerScanner.kt").read_text()
layout = (ROOT / "app/src/main/res/layout/activity_main.xml").read_text()
strings = (ROOT / "app/src/main/res/values/strings.xml").read_text()
gradle = (ROOT / "app/build.gradle.kts").read_text()
manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text()

# Version; Lottie (chi phuc vu TGS Telegram) da go o v7.8
check("versionCode 66", "versionCode = 66" in gradle)
check("versionName 7.10", 'versionName = "7.10"' in gradle)
check("khong lottie dependency",
      "com.airbnb.android:lottie:" not in gradle)

# UI import WhatsApp/ZIP trong muc Nhap sticker; Telegram da go
for view_id in ("btn_scan_whatsapp", "btn_import_zip",
                "btn_import_files"):
    check(f"layout {view_id}", f"@+id/{view_id}" in layout)
check("khong con UI telegram",
      "telegram_link_input" not in layout
      and "btn_import_telegram" not in layout
      and "runTelegramImport" not in main_kt)
check("whatsapp button wired",
      "R.id.btn_scan_whatsapp" in main_kt
      and "onScanWhatsAppClicked" in main_kt)
check("zip import cu giu nguyen",
      "runImportZips" in main_kt
      and "importMultipleZips" in main_kt)

# WhatsApp SAF
check("OpenDocumentTree", "OpenDocumentTree" in main_kt)
check("takePersistableUriPermission",
      "takePersistableUriPermission" in wa_kt)
check("persisted permission check",
      "persistedUriPermissions" in wa_kt)
check("goi y thu muc whatsapp stickers",
      "WhatsApp Stickers" in wa_kt
      and "com.whatsapp" in wa_kt)
check("chi quet webp", ".webp" in wa_kt)
check("nhom WhatsApp", 'GROUP_NAME = "WhatsApp"' in wa_kt)
check("loi whatsapp phan loai",
      all(x in wa_kt for x in
          ("NO_PERMISSION", "WRONG_FOLDER", "UNREADABLE")))
check("mat quyen chon lai", "import_whatsapp_repick" in main_kt)
check("khong quyen nguy hiem moi",
      "READ_EXTERNAL_STORAGE" not in manifest
      and "MANAGE_EXTERNAL_STORAGE" not in manifest
      and "READ_MEDIA_IMAGES" not in manifest)

# Editor: partial truoc commit-swallowed/not-done hau to ngan,
# mo rong cua so hau kiem lay con tro cho verdict chua OK.
check("partial truoc commit swallowed",
      det_kt.index("partialPlan != null &&")
      < det_kt.index("ReadbackVerdict.COMMIT_SWALLOWED"))
check("append partial truoc not done",
      det_kt.index("AppendReadbackVerdict.PARTIAL")
      < det_kt.rindex("AppendReadbackVerdict.NOT_DONE"))
check("mo rong cua so verdict chua OK",
      service_kt.count("verdict !=") >= 3
      and "ReadbackVerdict.OK" in service_kt)
check("khong gach chan composing moi",
      "setComposingText" not in det_kt)
# Vong 2 tester FAIL: classify verdict repair khong hoc
# dang (idempotent), Service hoc mot lan khi repair that
# + dich plan, mo rong xau di UNKNOWN thi giu verdict dau.
check("classify repair khong hoc dang",
      det_kt.count("learnFormFromSuffix") == 4
      and "fun noteReadbackForm" in det_kt
      and "fun shiftRepairPlan" in det_kt)
check("service hoc dang khi repair that",
      service_kt.count("noteReadbackForm") >= 7
      and service_kt.count("shiftRepairPlan") >= 3)
check("mo rong giu verdict dau neu UNKNOWN",
      service_kt.count("expandedVerdict") >= 3)
# Oracle user: w/o don giu nguyen, khong implicit mu,
# commit = display khong khoi phuc doi marker.
telex_kt = (BASE / "telex/TelexEngine.kt").read_text()
check("w don khong thanh u moc",
      'Triple("w", "ư"' not in telex_kt
      and 'Triple("uw", "ư"' in telex_kt)
check("commit khoi phuc doi literal, escape chot don",
      "restoreOnlyDiff(commit, display)" in telex_kt
      and "applyCase(raw, commit)" in telex_kt)

# Strings tieng Viet ro rang
for name in ("import_whatsapp_button",
             "import_whatsapp_fail_folder"):
    check(f"string {name}", f'name="{name}"' in strings)

# Harness Kotlin that
java = os.environ.get("MAKER_JAVA") or shutil.which("java")
embeddable = GRADLE_LIB / "kotlin-compiler-embeddable-1.9.22.jar"
stdlib = GRADLE_LIB / "kotlin-stdlib-1.9.22.jar"
trove = GRADLE_LIB / "trove4j-1.0.20200330.jar"
annotations = GRADLE_LIB / "annotations-24.0.1.jar"
harness = ROOT / "tests/kotlin/EditorPartialV75Harness.kt"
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
        check("bien dich harness v7.5", proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "EditorPartialV75HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness v7.5 chay sach",
                  run.returncode == 0
                  and "0 fail" in run.stdout,
                  (run.stdout + run.stderr)[-2000:])
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"whatsapp/editor v7.5 (v7.8): {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
