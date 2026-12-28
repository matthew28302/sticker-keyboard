#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Audit vong 2 v5.9 (tester doc lap tim loi con sot):

1. Segment echo yeu (modifier aa/ee/oo tao bang nguyen am +
   phim dau + cung nguyen am: coson o+s+o, charac a+r+a) mo
   trong token dai an token Anh (cosonba, characteristically,
   moronlesson). Chan segment echo trong token dai; toan
   token giu nguyen theo corpus basic (bara=bẩ, casa=cấ,
   norson=nốn la duong phim tone trong nucleus cua corpus
   20.919 am tiet — sua ca toan token la doi oracle corpus,
   danh doi ghi ro), segment manh modifier ke nhau giu
   nguyen (duowngsupport, nguyeenxlesson, baatslesson,
   coonsba). Concat segment echo co y phai go modifier ke
   nhau.
2. Huy dau doi mat mu/moc: nucleus tuong minh + coda + doi
   tone giu modifier (aatss=âts, tieengss=tiêngs,
   duowngss=dươngs), khong coda giu oracle cu (caass=caas).
   Stable display khong hoi dau sau huy dau doi
   (canss=cans, caanss=câns).
3. Editor duong false chua kiem chung: readopt
   deleteSurroundingText, deleteSelectedText commitText(""),
   performEditorAction — anh chup truoc/sau, chi fallback
   khi chung minh chua ap dung, null khong gui mu.
4. Echo-guard candidates -1: hoc neo vung bang van ban that,
   nhay giua am tiet chot buffer, echo tre duoc tha bang
   kiem chung van ban.
5. TYPE_NULL trang ky tu/chu Viet: keySendPlan + ACTION_
   MULTIPLE characters, khong rot ky tu lang le.
6. Buffer 48 cat tai bien segment Viet hoan chinh
   (nguyeenx lap compose du segment), xoa-het-go-lai
   access/stuff nhat quan go thang (acces/stuf).

Chay: python3 tests/audit_round2_v59_test.py
"""
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from telex_test import (  # noqa: E402
    KeyboardSim, compose, compose_for_commit, overflow_split)

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
SVC = (BASE / "StickerKeyboardService.kt").read_text()
COMPAT = (BASE / "EditorCompat.kt").read_text()
GUARD = (BASE / "ComposingEchoGuard.kt").read_text()
ENGINE = (BASE / "telex/TelexEngine.kt").read_text()

passed = failed = 0


def check(name, cond, detail=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL", name, detail)


def expect(raw, display, commit=None):
    commit = display if commit is None else commit
    check(f"compose {raw}", compose(raw) == display,
          f"want {display} got {compose(raw)}")
    check(f"commit {raw}", compose_for_commit(raw) == commit,
          f"want {commit} got {compose_for_commit(raw)}")
    kb = KeyboardSim()
    kb.type(raw)
    check(f"typed {raw}", kb.display() == display,
          f"want {display} got {kb.display()}")
    kb.space()
    check(f"space {raw}", kb.display() == commit + " ",
          f"want {commit} got {kb.display()!r}")


# 1. Segment echo yeu trong token dai.
for w in ("cosonba characteristically characteristics "
          "moronlesson characlesson").split():
    expect(w, w) if "lesson" not in w else check(
        f"commit {w}", compose_for_commit(w) == w,
        f"got {compose_for_commit(w)}")
check("lessoncoson commit",
      compose_for_commit("lessoncoson") == "lessoncoson")
expect("bara", "bẩ")          # toan token: corpus basic
expect("norson", "nốn")       # toan token: corpus basic
expect("casa", "cấ")
expect("coonsba", "cốnba")    # modifier ke nhau van mo
for raw, want in [("duowngsupport", "dươngsupport"),
                  ("nguyeenxlesson", "nguyễnlesson"),
                  ("baatslesson", "bấtlesson")]:
    check(f"segment manh {raw}",
          compose_for_commit(raw) == want,
          f"got {compose_for_commit(raw)}")

# 2. Huy dau doi giu modifier + ho sinh.
for raw, want in [("aatss", "âts"), ("tieengss", "tiêngs"),
                  ("duowngss", "dươngs"), ("hoocss", "hôcs"),
                  ("caanss", "câns"), ("ddanss", "đans"),
                  ("canss", "cans"), ("caass", "caas"),
                  ("cass", "cas")]:
    expect(raw, want)
check("tieengsslesson commit",
      compose_for_commit("tieengsslesson") == "tiêngslesson")
NUCLEI = [("aa", "â"), ("ee", "ê"), ("oo", "ô"), ("aw", "ă"),
          ("ow", "ơ"), ("uw", "ư"), ("iee", "iê"),
          ("uow", "ươ"), ("aau", "âu"), ("eeu", "êu"),
          ("ooi", "ôi")]
generated = 0
for onset in ["", "b", "c", "ch", "m", "t", "th", "ng"]:
    for form, rendered in NUCLEI:
        if rendered in ("âu", "êu", "ôi"):
            continue
        if onset in ("c", "ng") and rendered[0] in "eêi":
            continue
        for coda in ["c", "m", "n", "ng", "p", "t"]:
            for key in "sfrxj":
                raw = onset + form + coda + key + key
                want = onset + rendered + coda + key
                generated += 1
                check(f"cancel {raw}",
                      compose(raw) == want
                      and compose_for_commit(raw) == want,
                      f"want {want} got {compose(raw)}")
print(f"cancel generated: {generated} ca")

# Oracle chot khong doi.
for raw, want in [("access", "acces"), ("posse", "pose"),
                  ("visa", "vía"), ("musse", "muse"),
                  ("happy", "happy"), ("pheej", "phệ"),
                  ("sho", "sho"), ("stuff", "stuf")]:
    expect(raw, want)

# 6. Buffer 48 + xoa-het-go-lai.
check("overflow split nguyeenx",
      overflow_split("nguyeenx" * 6 + "n") == 32,
      f"got {overflow_split('nguyeenx' * 6 + 'n')}")
check("overflow english -1",
      overflow_split("accessibilities" * 4) == -1)
for raw, want in [("nguyeenx" * 9, "nguyễn" * 9),
                  ("nguyeenx" * 20, "nguyễn" * 20),
                  ("tieengsvieetj" * 8, "tiếngviệt" * 8)]:
    kb = KeyboardSim()
    kb.type(raw)
    check(f"overflow typed {raw[:16]}x{len(raw)}",
          kb.display() == want, f"got {kb.display()}")
    kb.space()
    check(f"overflow space {raw[:16]}",
          kb.display() == want + " ", f"got {kb.display()!r}")
for raw, display, commit in [("access", "acces", "acces"),
                             ("stuff", "stuf", "stuf"),
                             ("office", "ofice", "office")]:
    kb = KeyboardSim()
    kb.type(raw)
    for _ in range(len(kb.display())):
        kb.backspace_key()
    check(f"del-all {raw}", kb.display() == "",
          f"got {kb.display()!r}")
    kb.type(raw)
    check(f"retype {raw}", kb.display() == display,
          f"got {kb.display()}")
    kb.space()
    check(f"retype-space {raw}", kb.display() == commit + " ",
          f"got {kb.display()!r}")

# 3-5. Mirror verdict/plan/echo-guard (harness Kotlin that
# kiem cung logic tren code that o duoi).
def sel_del_verdict(before_sel, after_sel, before_around,
                    after_around):
    if not before_sel:
        return "ALREADY_APPLIED"
    if after_sel is None or before_around is None \
            or after_around is None:
        return "UNKNOWN"
    if after_sel != before_sel or after_around != before_around:
        return "ALREADY_APPLIED"
    return "SEND_FALLBACK"


def action_verdict(before, after):
    if before is None or after is None:
        return "UNKNOWN"
    return "SEND_FALLBACK" if after == before \
        else "ALREADY_APPLIED"


check("sel-del applied",
      sel_del_verdict("abc", "", "x", "y") == "ALREADY_APPLIED")
check("sel-del rejected",
      sel_del_verdict("abc", "abc", "x", "x") == "SEND_FALLBACK")
check("sel-del null",
      sel_del_verdict("abc", None, "x", "x") == "UNKNOWN")
check("action applied",
      action_verdict("hello", "") == "ALREADY_APPLIED")
check("action rejected",
      action_verdict("hello", "hello") == "SEND_FALLBACK")
check("action null", action_verdict(None, "x") == "UNKNOWN")


def finish_without_candidates(composed_len, region, sel_start,
                              sel_end, ends_with):
    if composed_len <= 0 or region < 0 or sel_start < 0 \
            or sel_end < sel_start:
        return False
    expected_end = region + composed_len
    if sel_start == expected_end:
        return False
    if ends_with and region <= sel_start <= expected_end \
            and sel_end <= expected_end:
        return False
    return True


check("jump middle finish",
      finish_without_candidates(5, 3, 5, 5, False))
check("echo stale keep",
      not finish_without_candidates(5, 3, 5, 5, True))
check("autocomplete keep",
      not finish_without_candidates(5, 3, 8, 12, False))
check("jump before null-read finish",
      finish_without_candidates(5, 3, 0, 0, None))

# Assert source Service/Compat/Guard noi dung duong da va.
for name, needle, hay in [
    ("svc readopt verified",
     "EditorCompat.deleteFallbackVerdict(\n                word.length, before, after,", SVC),
    ("svc readopt escape commit verified",
     "commitTextOrKeyEvents(ic, ch)", SVC),
    ("svc sel-del verdict",
     "selectionDeleteFallbackVerdict", SVC),
    ("svc sel-del type-null",
     "isKeyEventsOnlyField()) {\n            sendDownUpKeyEvents(android.view.KeyEvent.KEYCODE_DEL)", SVC),
    ("svc action verdict", "editorActionFallbackVerdict", SVC),
    ("svc enter fallback kept",
     "if (!ic.performEditorAction(decision.actionId))", SVC),
    ("svc no-candidates fallback",
     "shouldFinishWithoutCandidates", SVC),
    ("svc anchor inferred", "regionStartInferred", SVC),
    ("svc key plan", "EditorCompat.keySendPlan(text)", SVC),
    ("svc action multiple", "ACTION_MULTIPLE", SVC),
    ("svc overflow split", "TelexEngine.overflowSplit(raw)", SVC),
    ("compat sel-del verdict",
     "fun selectionDeleteFallbackVerdict", COMPAT),
    ("compat action verdict",
     "fun editorActionFallbackVerdict", COMPAT),
    ("compat key plan", "fun keySendPlan", COMPAT),
    ("guard no-candidates",
     "fun shouldFinishWithoutCandidates", GUARD),
    ("engine echo segment", "echoModifierSegment", ENGINE),
    ("engine overflow split", "fun overflowSplit", ENGINE),
]:
    check(name, needle in hay)

# Harness Kotlin that.
ANDROID_BUILD = pathlib.Path.home() / "workspace/.android-build"
GRADLE_LIB = ANDROID_BUILD / "gradle-8.7/lib"


def _jar(env_name, candidate):
    if os.environ.get(env_name):
        return os.environ[env_name]
    return str(candidate) if candidate.exists() else None


java = os.environ.get("MAKER_JAVA") or shutil.which("java") or (
    str(ANDROID_BUILD / "jdk17/bin/java")
    if (ANDROID_BUILD / "jdk17/bin/java").exists() else None)
embeddable = _jar("MAKER_KOTLINC_JAR",
                  GRADLE_LIB / "kotlin-compiler-embeddable-1.9.22.jar")
stdlib = _jar("MAKER_STDLIB_JAR",
              GRADLE_LIB / "kotlin-stdlib-1.9.22.jar")
trove = _jar("MAKER_TROVE_JAR", GRADLE_LIB / "trove4j-1.0.20200330.jar")
annotations = _jar("MAKER_ANNOTATIONS_JAR",
                   GRADLE_LIB / "annotations-24.0.1.jar")
harness = ROOT / "tests/kotlin/AuditRound2V59Harness.kt"
sources = [
    BASE / "telex/TelexEngine.kt",
    BASE / "EditorCompat.kt",
    BASE / "EditorFieldPolicy.kt",
    BASE / "ComposingEchoGuard.kt",
    harness,
]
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
        check("bien dich harness Kotlin audit vong 2",
              proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "AuditRound2V59HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness Kotlin audit vong 2 chay sach",
                  run.returncode == 0,
                  (run.stdout + run.stderr)[-2000:])
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"audit round2 v5.9: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
