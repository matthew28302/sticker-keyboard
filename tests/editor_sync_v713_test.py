#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""v7.13: dong bo editor controlled.

May that v7.12: iso->isso, thisa->thissa,
character->chracter/chrrac, intermediate is/this/ch.
Engine harness pass nhung editor that sai. Ba lo hong
chung tang editor, sua rule chung khong va tu:
1. Append chu don trong token khong hau kiem: editor
   controlled nuot append tra true (true-not-do) thi
   mat chu vinh vien (character mat a), op sau theo
   display gia dinh sai lam mat/nhan doi chu.
2. Verdict repair PARTIAL/COMMIT_SWALLOWED tren
   snapshot stale (readback + extracted cung stale
   dang is/this/ch) repair ngay chen lai phan thieu
   thanh nhan doi chu (isoo/thisaa/isoiso trong sim).
3. executeDetOps ops rong (finalize trung display)
   bo qua pending verify: verdict hoan tu phim truoc
   chua sua da gui/commit chu sai.
Fix: hau kiem moi append + xac nhan doc lan hai doc
lap truoc moi repair + ops rong van retry pending.
Vong 2 (tester FAIL b74272e stale sau): readback +
extracted + confirm cung stale display truoc (iso
stale i-sac -> isiso, thisa stale thi-sac, character
stale characte) hoac confirm null/throw van repair
nhan doi. Rule chung: luot dau chi confirm OK moi
DONE, cung verdict/khac/UNKNOWN/null/throw deu
DEFERRED pending retry o op/phim sau khi editor
settle moi repair loi that partial/true-not-do;
echo partial/stale cua op hoan khong mismatch-reset
huy pending, repair echo chen dung vi tri batch goc
(thu tu echo batch), delta hoc dang theo display op
pending. DeleteSelection cung hoan DEL khi vung chon
stale, hau kiem ca true-not-do.
Giu oracle whatsapp/phuo/cook/casse/office/coffee/
dataa/staffs/buzzed, w/o don literal, chi uw/ow/aw/oo
bien doi, khong gach chan, import WhatsApp/ZIP giu,
Telegram da bo, Ghim dau luoi 5 (khong dung panel).
Version 69/7.13, khong dung update.json (OTA rieng).
Chay: python3 tests/editor_sync_v713_test.py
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
harness = ROOT / "tests/kotlin/EditorSyncV713Harness.kt"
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
gradle = (ROOT / "app/build.gradle.kts").read_text()

check("versionCode 69", "versionCode = 69" in gradle)
check("versionName 7.13", 'versionName = "7.13"' in gradle)
check("hau kiem moi append ke ca chu don",
      "v7.13: hau kiem MOI append" in service
      and "op.text.length > 1" not in service[
          service.index("private fun executeDetOps"):
          service.index("is DeterministicEditor.Op.Replace ->")])
check("stale sau luot dau chi confirm OK moi DONE x3",
      service.count("v7.13 vong 2 rule chung stale sau") == 3
      and service.count("val confirm = readVerifySnapshot") == 3
      and service.count("!isPendingRetry ->") == 3
      and "confirmVerdict == verdict" not in service)
det = (BASE / "DeterministicEditor.kt").read_text()
check("echo pending repair khong mismatch/hoc dang oan",
      "fun noteDeferredRepair" in det
      and "isDeferredRepairEcho" in det
      and "replaceBatchId" in det
      and "insertBeforeBatchId" in det)
check("DeleteSelection hoan DEL stale + hau kiem true",
      "hau kiem ca lenh" in service
      and service.count("noteDeferredRepair") >= 5)
check("ops rong van retry pending",
      "ops.isEmpty() && pendingVerifies.isEmpty()" in service)
check("khong va rieng tu iso/thisa/character trong Service",
      all(w not in service for w in
          ('"iso"', '"thisa"', '"character"')))
check("Telegram import khong khoi phuc",
      "TelegramImporter" not in service
      and "importTelegram" not in service)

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
        check("bien dich harness Kotlin v7.13",
              proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-Dfile.encoding=UTF-8", "-cp",
                 f"{out}:{stdlib}",
                 "EditorSyncV713HarnessKt"],
                capture_output=True, text=True, timeout=600)
            sys.stdout.write(run.stdout)
            if run.stderr:
                sys.stderr.write(run.stderr[-2000:])
            check("harness editor sync v7.13 0 fail",
                  run.returncode == 0
                  and "0 fail" in run.stdout)
            check("trace iso/thisa/character tung phim",
                  "TRACE iso" in run.stdout
                  and "TRACE thisa" in run.stdout
                  and "TRACE character" in run.stdout)
            check("deep stale iso/thisa/cura/character khong nhan doi",
                  "DEEPSTALE iso" in run.stdout
                  and "DEEPSTALE thisa" in run.stdout
                  and "DEEPSTALE cuar" in run.stdout
                  and "DEEPSTALE character" in run.stdout
                  and "TRACE cuar intended c -> cu -> cua -> của"
                  in run.stdout)
else:
    check("co java/kotlinc de chay harness that", False,
          f"java={java} embeddable={embeddable} stdlib={stdlib}")

print(f"editor sync v7.13: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
