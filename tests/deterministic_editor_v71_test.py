#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""v7.1: FIFO khong giu phim, rewrite duoi khac nhau,
replaceText API34, khong fallback false, Enter/send khong
hoi chu. Chay harness Kotlin + kiem tra tinh Service/Canvas
de harness mirror dung code that.

Chay: python3 tests/deterministic_editor_v71_test.py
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
    "MAKER_ANNOTATIONS_JAR", GRADLE_LIB / "annotations-24.0.1.jar")
harness = ROOT / "tests/kotlin/DeterministicEditorV71Harness.kt"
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
canvas = (BASE / "KeyboardCanvasView.kt").read_text()
gradle = (ROOT / "app/build.gradle.kts").read_text()

# Kiem tra tinh: kien truc v7.1 trong code that
check("khong ambiguous buffer/timeout",
      "ambiguousKeyBuffer" not in service
      and "AMBIGUOUS_RESIDUE" not in det
      and "expireAmbiguous" not in det)
check("mot hang doi FIFO duy nhat",
      "keyActionQueue" in service
      and "runKeyAction" in service
      and "drainKeyQueue" in service)
check("app clear huy pending FIFO",
      "cancelPendingKeyActions" in service)
check("replaceText API34 khi biet range",
      "ic.replaceText(" in service
      and "SDK_INT >= 34" in service
      and "effectiveOp.replaceStart" in service)
# executeDetOps: false khong fallback phim cung o editor thuong
exec_block = service[service.index("    private fun executeDetOps"):
                     service.index("private fun verifyAndRepairReplace")]
check("executeDetOps khong fallback false",
      "usedKeyEvents" not in exec_block
      and exec_block.count("allOk = false") >= 4
      and "ic.deleteSurroundingText" in exec_block
      and exec_block.count("sendTextAsKeyEvents") == 1
      and "keyEventsOnly" in exec_block)
check("hau kiem repair delete/commit nuot",
      "verifyAndRepairReplace" in service
      and "classifyReplaceReadback" in det
      and "DELETE_SWALLOWED" in det
      and "COMMIT_SWALLOWED" in det)
# Enter: noteEnterKey truoc performEditorAction, khong fallback
enter_block = service[service.index("private fun onEnter()"):
                      service.index("/** Đổi nhãn phím Enter")]
check("enter quen token truoc action",
      enter_block.index("detEditor.noteEnterKey()")
      < enter_block.index("ic.performEditorAction"))
check("enter khong fallback mu",
      "if (!ic.performEditorAction" not in enter_block)
check("newline possible clear",
      "notePossibleExternalClear" in enter_block)
check("finish khong ghi lai khi clear chua echo",
      "awaitingSendClear" in service
      and "displayedStillInEditor" in service)
check("restart clear initialSel 0 bo token",
      "info.initialSelStart == 0" in service)
check("onUpdateSelection khong sua text",
      "verifyPendingEcho(fromSelection = true)" not in service
      and "rewriteComposingInEditor" not in service[
          service.index("override fun onUpdateSelection"):
          service.index("override fun onFinishInputView")])
check("touch mot pointer mot phim",
      "pointers.containsKey(id)" in canvas
      and "pointers[id] !== state" in canvas)
check("version 57/7.1",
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
        check("bien dich harness Kotlin v7.1",
              proc.returncode == 0,
              (proc.stdout + proc.stderr)[-3000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "DeterministicEditorV71HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness Kotlin v7.1 chay sach",
                  run.returncode == 0,
                  (run.stdout + run.stderr)[-3000:])
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"deterministic editor v7.1: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
