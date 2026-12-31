#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""v7.7: chuan hoa import Telegram (MemePhuc + Webp_25CAT).

Do that 01/01/2027:
- MemePhuc: 120 tinh WebP 512 alpha, #27 may chu loi
  500/404 ca goc lan thumbnail (thieu 1/120); loi cu la
  panel sap mtime giam dan dao nguoc thu tu bo.
- Webp_25CAT: 72 video .webm + 44 dong .tgs + 1 tinh;
  duong cu bo file goc video, nhap thumbnail tinh 320
  (mat dong), #88 khong thumbnail nen loi han.

Test: contract tinh (tai goc moi loai, phan loai magic
bytes, webm->GIF, tinh 384..512 giu alpha/ti le, ten file
theo vi tri + manifest nhap lai thay ban kem/bo sung thieu,
khu trung SHA, sap panel dung thu tu, WhatsApp/ZIP/editor
khong dung, version 7.7/63, khong token tho) + harness
Kotlin that (logic thuan + encodeFrames tach nen/cam tach).
Chay: python3 tests/telegram_import_v77_test.py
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


tg = (BASE / "stickers/TelegramStickerImporter.kt").read_text()
logic = (BASE / "stickers/TelegramStickerLogic.kt").read_text()
webm = (BASE / "stickers/WebmToGif.kt").read_text()
tgs = (BASE / "stickers/TgsToGif.kt").read_text()
store = (BASE / "stickers/StickerStore.kt").read_text()
resizer = (BASE / "stickers/AnimatedGifResizer.kt").read_text()
main_kt = (BASE / "MainActivity.kt").read_text()
strings = (ROOT / "app/src/main/res/values/strings.xml").read_text()
gradle = (ROOT / "app/build.gradle.kts").read_text()

check("versionCode 63", "versionCode = 63" in gradle)
check("versionName 7.7", 'versionName = "7.7"' in gradle)

# Tai file GOC moi loai, phan loai magic bytes
check("tai download goc", "downloadWithRetry(sticker.download)" in tg)
check("phan loai magic bytes", "TelegramStickerLogic.classify" in tg
      and "SourceKind.WEBM" in tg and "SourceKind.TGS" in tg)
check("logic nhan webm ebml", "0x1A" in logic and "0xDF" in logic)
check("logic nhan tgs gzip", "0x1F" in logic and "0x8B" in logic)
check("logic webp dong VP8X", "VP8X" in logic and "ANMF" in logic)
check("khong lay thumbnail thay goc video",
      "isVideo" not in tg.split("prepareSticker")[1].split("normalizeStatic")[0]
      or "WebmToGif.convert" in tg)

# Video/animated -> GIF giu chuyen dong
check("webm doi gif", "WebmToGif.convert" in tg
      and "MediaMetadataRetriever" in webm
      and "encodeFrames" in webm)
check("webm duration sai thi do toi het video",
      "discoverDurationMs" in webm
      and "probeTimesMs" in logic
      and "MAX_VIDEO_DURATION_MS = 20_000" in logic
      and "probeMode" not in webm)
check("webm metadata chi tin khi duoi dung yen",
      "metadataTrustworthy" in webm and "metadataTrustworthy" in logic)
check("webm dai giam fps/canh theo plan",
      "videoPlan" in webm and "videoPlan" in logic)
check("webm tran xu ly + truncated bao ro",
      "MAX_CONVERT_MS" in webm and "truncated" in webm
      and "videoTruncated" in tg)
check("gif ep tran byte thu canh/fps/mau",
      "MAX_OUTPUT_BYTES" in resizer
      and "Attempt(0.85, 1, 96)" in resizer
      and "bytes.size <= maxOutputBytes" in resizer)
check("webm duc cam tach nen", "removeBackground" in webm
      and "removeBackground: Boolean = true" in resizer)
check("tgs doi gif giu nguyen", "TgsToGif.convert" in tg
      and "LottieCompositionFactory" in tgs)
check("gif dau ra kiem dong that", "isAnimatedGif" in tg
      and "info.animated" in tg)
check("fallback tinh chuan hoa + dem rieng",
      "static-fallback" in tg and "staticFallback" in tg)

# Tinh chuan 384..512, giu alpha/ti le, khong re-encode thua
check("static min 384 max 512",
      "STATIC_MIN_PX = 384" in logic
      and "STATIC_MAX_PX = 512" in logic)
check("trong chuan giu byte goc", "static-original" in tg
      and "target == null" in tg)
check("ngoai chuan PNG giu alpha",
      "Bitmap.CompressFormat.PNG" in tg
      and "FILTER_BITMAP_FLAG" in tg)
check("validate cau truc truoc luu",
      "StickerImporter.validateImage" in tg)

# Thu tu + manifest + nhap lai
check("ten file theo vi tri", "TelegramStickerLogic.fileName" in tg
      and "tg_%s_%03d_%s.%s" in logic)
check("manifest theo bo", "_telegram_$setHash.json" in tg
      and "readManifest" in tg and "writeManifest" in tg)
check("ban tot thay ban kem", "qualityRank" in tg
      and "oldRank > newRank" in tg)
check("legacy imp_ don moi lan con khop preview hash",
      "hasLegacyImp" in tg and "previewHash" in tg
      and "legacySuspected" not in tg
      and "oldManifest.isEmpty()" not in tg)
check("sticker go khoi bo thi don manifest cu",
      "presentUids" in tg)
check("khu trung SHA", "sha256Hex" in tg
      and "seenByHash" in tg and "existingByHash" in tg)
check("thieu trong JSON bao ro", "missingInJson" in tg
      and "declaredTotal" in tg)
check("ghi file nguyen tu", "writeAtomically" in tg)
check("panel sap theo manifest vi tri moi",
      "parseManifestRefs" in store
      and "panelSequence" in store
      and "panelSequence" in logic)
check("rename theo vi tri moi hai pha",
      "planRenames" in tg and "planRenames" in logic
      and ".tg-rename-" in tg)
check("chi quan ly/xoa file tg dung bo",
      "isManagedFileName" in tg
      and "isManagedFileName" in logic
      and "ownershipPriority" in tg)
check("trung noi dung manifest tro cung file du vi tri",
      "seenByHash" in tg and "occurrence" in store)
check("file thuong giu sap mtime cu",
      "sortedByDescending" in store)

# Tester vong 2 (a): xoa file cu hoan toi cuoi luot, doi
# chieu manifest cuoi; trung noi dung A/B chung file, A
# nang cap khong xoa file B con can khi B loi/fallback.
check("xoa hoan cuoi luot theo manifest cuoi",
      "pendingDeletes" in tg
      and "deferredDeletes" in tg
      and "deferredDeletes" in logic
      and "referencedFinal" in tg)
check("khong xoa file cu giua luot",
      "oldFile.delete()" not in tg
      and "legacy.delete()" not in tg
      and "existing.delete()" not in tg)
check("ghi de file dung chung co cuu noi dung cu",
      "rescuedBySha" in tg and "captureRescue" in tg)
# Tester vong 2 (b): animated-original ep tran 800k/256.
check("animated-original trong tran moi giu goc",
      "animatedOriginalWithinCap" in tg
      and "ANIMATED_MAX_BYTES = 800_000" in logic)
check("gif vuot tran resize, webp dong convert gif",
      "AnimatedGifResizer.resize" in tg
      and "animatedWebPToGif" in tg
      and "AnimatedToGif.extract" in tg)
# Tester vong 2 (c): legacy don moi dang thanh cong,
# previewHash gan ca animated-original/tinh/fallback.
check("legacy don moi dang thanh cong",
      "legacyCleanupOnSuccess" in tg
      and "legacyCleanupOnSuccess" in logic
      and "withPreview" in tg
      and "legacyHashes" in tg)

# Song song gioi han + thu lai + chi host API + khong token
check("song song 3 luong lo 12",
      "newFixedThreadPool(3)" in tg and "step 12" in tg)
check("thu lai 3 lan", "0 until 3" in tg)
check("chi host api", "resolveApiUrl" in tg and "API_HOST" in tg)
check("khong bot token",
      not re.search(r"bot\d+:[A-Za-z0-9_-]{20,}", tg + main_kt)
      and "api.telegram.org/bot" not in tg)

# UI bao ket qua day du
check("ui bao replaced",
      "import_telegram_extra_replaced" in main_kt
      and 'name="import_telegram_extra_replaced"' in strings)
check("ui bao failed bo sung",
      "import_telegram_extra_failed" in main_kt)
check("ui bao video cat tran 20s",
      "import_telegram_extra_truncated" in main_kt
      and 'name="import_telegram_extra_truncated"' in strings)
check("mo ta video doi gif",
      "video đổi thành GIF" in strings)

# Khong dung editor/oracle, WhatsApp/ZIP giu nguyen
check("zip import giu nguyen", "importMultipleZips" in main_kt)
check("whatsapp scan giu nguyen", "onScanWhatsAppClicked" in main_kt)
det = (BASE / "DeterministicEditor.kt").read_text()
check("khong gach chan composing", "setComposingText" not in det)

# Harness Kotlin that
java = os.environ.get("MAKER_JAVA") or shutil.which("java") or str(
    ANDROID_BUILD / "jdk17/bin/java")
embeddable = GRADLE_LIB / "kotlin-compiler-embeddable-1.9.22.jar"
stdlib = GRADLE_LIB / "kotlin-stdlib-1.9.22.jar"
trove = GRADLE_LIB / "trove4j-1.0.20200330.jar"
annotations = GRADLE_LIB / "annotations-24.0.1.jar"
harness = ROOT / "tests/kotlin/TelegramImportV77Harness.kt"
if pathlib.Path(java).exists() and embeddable.exists() \
        and stdlib.exists():
    with tempfile.TemporaryDirectory() as tmp:
        out = pathlib.Path(tmp) / "out"
        cp = ":".join(str(x) for x in
                      (embeddable, stdlib, trove, annotations)
                      if x.exists())
        proc = subprocess.run(
            [java, "-cp", cp,
             "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
             "-no-stdlib", "-cp", str(stdlib), "-d", str(out),
             str(BASE / "stickers/TelegramStickerLogic.kt"),
             str(BASE / "stickers/StickerAlphaRepair.kt"),
             str(BASE / "stickers/AnimatedGifResizer.kt"),
             str(harness)],
            capture_output=True, text=True, timeout=600)
        check("bien dich harness v7.7", proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "TelegramImportV77HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness v7.7 chay sach",
                  run.returncode == 0
                  and "0 fail" in run.stdout,
                  (run.stdout + run.stderr)[-2000:])
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"telegram import v7.7: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
