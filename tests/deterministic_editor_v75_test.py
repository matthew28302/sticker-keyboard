#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""v7.1 vong 5: sua FAIL tester pending/stale/true-not-do.
1. Pending verify x Enter/app-button clear khong hoi chu.
2. True-not-do append boundary + DeleteBefore count1.
3. Readback+extracted cung stale hoan repair op sau.
4. Repair transient retry toi da 3 lan chung minh.
5. Throw getTextBeforeCursor/batch/perform/sendDownUp.
Giu cook moi nhip/dang, corpus, Anh-Viet, B1/B2/B3.
Chay: python3 tests/deterministic_editor_v75_test.py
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
harness = ROOT / "tests/kotlin/DeterministicEditorV75Harness.kt"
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

exec_block = service[service.index("    private fun executeDetOps"):
                     service.index("    /** Anh chup hau kiem")]
verify_block = service[service.index("    private fun verifyAndRepairReplace"):
                       service.index("    /** Xoa mo hinh raw token")]

# 1. Khong tran 512 o hau kiem append/replace/delete
check("khong tran 512 hau kiem",
      "0..512" not in exec_block
      and "0..512" not in verify_block)
check("actualCursor extracted khong gioi han",
      "readSelectionRange" in service
      and "extracted.startOffset" in service
      and "readVerifySnapshot" in service)
check("mo rong cua so khong tran khi mo ho",
      "expectedCursorPos + window" in verify_block)
check("append suffix NOT_DONE khong can con tro",
      "snapshot.endsWith(op.oldDisplay)" in det
      and "AppendReadbackVerdict.NOT_DONE" in det)

# 2. Throw hau kiem nhu false
check("replaceText throw commandFailed hau kiem",
      "Throw sau khi da lam/mot" in exec_block
      and exec_block.count("commandFailed = true") >= 3
      and "useReplaceText = false" not in exec_block)

# 3. Partial repair plan
check("PARTIAL verdict + plan",
      "PARTIAL" in det
      and "fun partialReplaceRepair" in det
      and "fun partialAppendRepair" in det
      and "data class RepairPlan" in det
      and "fun noteRepairEcho" in det)
check("partial candidate insert-only/truncated/NFD",
      "replacePartialCandidates" in det
      and "insertedVariants" in det
      and "takeLast" in det)
check("delete swallowed do dai raw thuc te",
      "fun deleteSwallowedRepairPlan" in det
      and "fun actualDeletedSuffixLength" in det
      and "deleteSwallowedRepairPlan(" in service)

# 4. Hoc dang tung ky tu/thanh phan
check("ExtraParts modifier/tone rieng",
      "data class ExtraParts" in det
      and "modifierDecomposes" in det
      and "toneDecomposes" in det
      and "learnedCharForm" in det)
check("hoc dang raw tung ky tu",
      "fun learnFormFromRawSuffix" in det
      and "fun formKnownFor" in det
      and "alignRawSegments" in det)
check("echo extra thuc te suy thanh phan",
      "fun inferComponents" in det
      and "matchesDecomposedEcho" in det)
check("range replaceText chung minh extracted/extra",
      "hasUnaccountedExtra" in det
      and "selectionRange == null" in service)

# Residual
check("readback null pending hau kiem",
      "PendingVerify" in service
      and "pendingVerifies" in service
      and "VerifyOutcome.READBACK_NULL" in service)
check("stale readback xac nhan extracted",
      "readExtractedSnapshot" in service
      and "Readback stale, lenh da lam that" in service)
check("DeleteBefore hau kiem",
      "fun classifyDeleteReadback" in det
      and "verifyAndRepairDelete" in service
      and "deleteRepairCount" in det)
check("clear tre segment candidates + replay",
      "segmentStartCandidates" in det
      and "lastStaleClearOldStart" in det)
# Vong 5.1 pending huy khi diverged/Enter/clear
enter_block = service[service.index("    private fun onEnter()"):
                      service.index("    /** Đổi nhãn phím Enter")]
check("pending huy Enter ACTION/KEY truoc action",
      enter_block.count("cancelPendingVerifies()") >= 2
      and enter_block.index("cancelPendingVerifies()")
      < enter_block.index("ic.performEditorAction")
      and "detEditor.noteEnterKey()" in enter_block)
check("pending huy mismatch/range/clear that",
      "selectionClearDiverged" in det
      and "SelectionVerdict.RANGE_KNOWN" in service
      and service.count("cancelPendingVerifies()") >= 5)
check("repair hop le pending retry op sau",
      "isPendingRetry = true" in exec_block
      and "VerifyOutcome.DEFERRED" in service)

# Vong 5.2 true-not-do boundary/delete count1
check("append hau kiem moi append v7.13",
      "verifyAlways" in det
      and "v7.13: hau kiem MOI append" in exec_block
      and "committedTailBeforeBoundary" in det)
check("delete count1 hau kiem lenh true",
      "hau kiem moi count" in exec_block
      and "verifyTrueOps" in exec_block)
check("classify notDonePossible extracted gate",
      det.count("notDonePossible") >= 6
      and verify_block.count("notDonePossible = true") == 3
      and "extractedConfirmed" in verify_block)

# Vong 5.3 stale ca hai hoan NOT_DONE sang op sau
check("defer NOT_DONE false/throw sang pending",
      verify_block.count("return deferred()") >= 6
      and "NOT_DONE chua co extracted xac nhan" in verify_block
      and "outcome == VerifyOutcome.DEFERRED" in exec_block)

# Vong 5.4 repair retry bounded chung minh
check("repair retry toi da 3 lan",
      "maxRepairAttempts = 3" in service
      and verify_block.count("maxRepairAttempts") >= 6
      and "attempts++" in verify_block)

# Vong 5.5 throw an toan
check("safe wrappers throw",
      "fun safeTextBeforeCursor" in service
      and "fun safeBeginBatchEdit" in service
      and "fun safeEndBatchEdit" in service
      and "fun safeSendDownUpKeyEvents" in service
      and "fun safeSendKeyEvent" in service
      and "performEditorAction threw, no fallback" in service)
# Chi helper duoc goi truc tiep API co the throw
check("khong goi truc tiep getTextBeforeCursor ngoai helper",
      service.count("ic.getTextBeforeCursor") == 1)
check("khong begin/endBatchEdit truc tiep ngoai helper",
      service.count("ic.beginBatchEdit()") == 1
      and service.count("ic.endBatchEdit()") == 1)
check("khong sendDownUp truc tiep ngoai helper",
      service.count("sendDownUpKeyEvents(") == 1
      and service.count("safeSendDownUpKeyEvents(") >= 10)

check("version 69/7.13 chua phat hanh",
      "versionCode = 69" in gradle
      and 'versionName = "7.13"' in gradle)
check("update.json van v7.12/68 (OTA rieng)",
      '"versionCode": 68' in update
      and '"versionName": "7.12"' in update)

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
        check("bien dich harness Kotlin v7.5",
              proc.returncode == 0,
              (proc.stdout + proc.stderr)[-3000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "DeterministicEditorV75HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness Kotlin v7.5 chay sach",
                  run.returncode == 0,
                  (run.stdout + run.stderr)[-3000:])
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"deterministic editor v7.5: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
