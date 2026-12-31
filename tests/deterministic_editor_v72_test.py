#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""v7.1 vong 2: sua FAIL tester e71be09.
B1 FIFO long nhau DEL/SPACE pending + phim chu rollover,
B2 huy modifier + coda moi onset/aa/ee/oo/aw/ow/uw/dd,
B3 clear echo tre moi duong gui + go tin moi truoc echo,
residual replaceText/append hau kiem, stale replay,
tap settled, exception drain.
Chay: python3 tests/deterministic_editor_v72_test.py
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


def _jar(env_name, candidate):
    if os.environ.get(env_name):
        return os.environ[env_name]
    return str(candidate) if candidate.exists() else None


java = os.environ.get("MAKER_JAVA") or shutil.which("java") or (
    str(ANDROID_BUILD / "jdk17/bin/java")
    if (ANDROID_BUILD / "jdk17/bin/java").exists() else None)
embeddable = _jar(
    "MAKER_KOTLINC_JAR",
    GRADLE_LIB / "kotlin-compiler-embeddable-1.9.22.jar")
stdlib = _jar(
    "MAKER_STDLIB_JAR", GRADLE_LIB / "kotlin-stdlib-1.9.22.jar")
trove = _jar(
    "MAKER_TROVE_JAR", GRADLE_LIB / "trove4j-1.0.20200330.jar")
annotations = _jar(
    "MAKER_ANNOTATIONS_JAR",
    GRADLE_LIB / "annotations-24.0.1.jar")
harness = ROOT / "tests/kotlin/DeterministicEditorV72Harness.kt"
sources = [
    BASE / "telex/TelexEngine.kt",
    BASE / "DeterministicEditor.kt",
    harness,
]

passed = failed = 0


def check(name, cond, detail=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print(f"FAIL {name} {detail}")


service = (BASE / "StickerKeyboardService.kt").read_text()
det = (BASE / "DeterministicEditor.kt").read_text()
engine = (BASE / "telex/TelexEngine.kt").read_text()
gradle = (ROOT / "app/build.gradle.kts").read_text()

# B1: flush pending inline trong than action FIFO
check("B1 flush inline signature",
      "flushPendingSpace(inline: Boolean = false)" in service
      and "flushPendingDelete(\n        inline: Boolean = false" in service
      and "flushPendingInOrder(inline: Boolean = false)" in service)
check("B1 onKeyNow flush inline",
      service.count("flushPendingInOrder(inline = true)") >= 4
      and "flushPendingDelete(inline = true)" in service
      and "flushPendingSpace(inline = true)" in service)
check("B1 DEL/SPACE Now truc tiep trong onKeyNow",
      '"DEL" -> onBackspaceNow()' in service
      and '"SPACE" -> onSpaceNow()' in service)
check("B1 entry ngoai vao FIFO",
      "runKeyAction(Unit) { onToolbarNow(action) }" in service
      and "runKeyAction(Unit) { acceptSuggestionNow(word) }"
      in service
      and "runKeyAction(Unit) { moveCursorNow(direction) }"
      in service
      and "onEmojiClickedNow(emoji)" in service
      and "onStickerFileClickedNow(item, fromEmojiSuggestion)"
      in service
      and "pasteClipboardEntryNow(entry)" in service
      and "pickAlternateTextNow(alt, seq, generation)" in service)
check("B1 drain exception khong de phim cu",
      "key action failed, queue continues" in service)
check("B1 listener flush ngoai hang doi giu nguyen",
      service.count("flushPendingSpace()\n") >= 1
      and service.count("flushPendingDelete()\n") >= 1)

# B2 engine cancel + coda
check("B2 modifierCancelCodaParse",
      "modifierCancelCodaParse" in engine)

# B3 clear stale moi duong gui
check("B3 handleStaleClearEcho",
      "handleStaleClearEcho" in det
      and "segmentStartCursor" in det
      and "possibleClearFrom" in det)
check("B3 newline ghi ung vien clear",
      det.count("clearToZero = true") >= 3)
check("B3 settled tap guard + replay guard",
      "settledTap" in det and "lastConsumedOldStart" in det)

# Residual executeDetOps
exec_block = service[service.index("    private fun executeDetOps"):
                     service.index("    /** Anh chup hau kiem")]
check("replaceText range chung minh ngoai bien fallback",
      "rangeProvenStale" in exec_block
      and "readTextBeforeCursor" in exec_block)
check("replaceText throw hau kiem nhu false",
      "catch (e: Exception)" in exec_block
      and "commandFailed = true" in exec_block
      and "useReplaceText = false" not in exec_block)
check("replaceText hau kiem nhu fallback",
      exec_block.count("replaceOpsToVerify.add(") == 1
      and "verifyAndRepairReplace(ic, op, commandFailed)" in service)
check("append false hau kiem",
      "appendOpsToVerify" in exec_block
      and "verifyAndRepairAppend" in service)
check("version giu 57/7.1 chua phat hanh",
      "versionCode = 57" in gradle
      and 'versionName = "7.1"' in gradle)

if harness.exists() and java and embeddable and stdlib:
    with tempfile.TemporaryDirectory() as tmp:
        out = pathlib.Path(tmp) / "classes"
        out.mkdir()
        proc = subprocess.run(
            [java, "-cp",
             ":".join(x for x in (embeddable, stdlib, trove,
                                  annotations) if x),
             "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
             "-no-stdlib", "-cp", stdlib, "-d", str(out)]
            + [str(s) for s in sources],
            capture_output=True, text=True, timeout=600)
        check("bien dich harness Kotlin v7.2",
              proc.returncode == 0,
              (proc.stdout + proc.stderr)[-3000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "DeterministicEditorV72HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness Kotlin v7.2 chay sach",
                  run.returncode == 0,
                  (run.stdout + run.stderr)[-3000:])
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"deterministic editor v7.2: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
