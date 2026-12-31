#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""v7.1 vong 3: sua FAIL tester f9b2693.
1. Editor NFD (co^ = c+o+U+0302): echo settle 2->3 khong
   mismatch-reset, deleteCount theo do dai that, readback
   chuan hoa NFC, moi nguyen am co dau + dau thanh phan ra.
2. replaceText API34 false-not-doing: hau kiem chung minh
   chua lam thi fallback delete+commit 1 lan, false-sau-
   khi-da-lam khong nhan doi.
Chay: python3 tests/deterministic_editor_v73_test.py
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
harness = ROOT / "tests/kotlin/DeterministicEditorV73Harness.kt"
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
gradle = (ROOT / "app/build.gradle.kts").read_text()
update = (ROOT / "update.json").read_text()

# NFD: hoc dang editor + do dai that + chuan hoa readback
check("Normalizer NFC/NFD trong det",
      "import java.text.Normalizer" in det
      and "Normalizer.Form.NFC" in det
      and "Normalizer.Form.NFD" in det)
check("editorDecomposes + editorTextLength",
      "editorDecomposes" in det
      and "fun editorTextLength" in det
      and "fun noteEditorDecomposes" in det
      and "unaccountedExtra" in det)
check("deleteCount theo editorTextLength",
      "val deleteCount = editorTextLength(deletedSuffix)" in det)
check("echo hoc NFD matchesDecomposedEcho",
      "matchesDecomposedEcho" in det
      and "noteEditorDecomposes()" in det)
check("analyzeReplaceBefore sua deleteCount/range",
      "fun analyzeReplaceBefore" in det
      and "analyzeReplaceBefore(" in service)
check("classify NOT_DONE + commandFailed",
      "NOT_DONE" in det
      and "commandFailed" in det
      and "classifyAppendReadback" in det)
check("readback chuan hoa NFC",
      "val snapshot = nfc(beforeCursor)" in det)

exec_block = service[service.index("    private fun executeDetOps"):
                     service.index("private fun verifyAndRepairReplace")]
check("replaceText false hau kiem fallback NOT_DONE",
      "commandFailed = true" in exec_block
      and "verifyAndRepairReplace(ic, op, commandFailed)" in service
      and "ReadbackVerdict.NOT_DONE" in service)
check("append co dau hau kiem hoc dang",
      "hasDecomposable(op.text)" in exec_block
      and "editorFormKnown" in exec_block)
check("keyDelete grapheme khong UTF-16",
      "op.keyDeletePresses" in exec_block
      and "keyDeletePresses" in det)
check("readopt chu phan ra do dai that",
      "suffixActualLength(beforeRaw, word)" in service
      and "noteReadopted(actualWordLength, word.length)" in service)
check("displayedStillInEditor chuan hoa",
      "detEditor.nfdLength(displayed)" in service
      and "detEditor.nfc(before)" in service)
check("version giu 57/7.1 chua phat hanh",
      "versionCode = 57" in gradle
      and 'versionName = "7.1"' in gradle)
check("update.json van v7.0/56",
      '"versionCode": 56' in update
      and '"versionName": "7.0"' in update)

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
        check("bien dich harness Kotlin v7.3",
              proc.returncode == 0,
              (proc.stdout + proc.stderr)[-3000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "DeterministicEditorV73HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness Kotlin v7.3 chay sach",
                  run.returncode == 0,
                  (run.stdout + run.stderr)[-3000:])
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"deterministic editor v7.3: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
