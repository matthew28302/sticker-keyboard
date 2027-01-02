#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""v6.8: ra soat logic go toan dien (cook->coook, mat/ket chu
o do dai nhat dinh, logic co ban loi).

Goc co che (tester vong 1 + sweep): engine cook dung tung
phim; thua/mat/ket o tang editor:
- F1 duplicate-async: stale vuot tran previous+composed ->
  UNKNOWN -> contextGone discard mat am tiet o ngu canh
  0-61. Sua: can stale theo do truot cua so, candidate
  duplicate/burst, nhieu candidate mo ho that -> UNKNOWN.
- F2 append-sync/stale-read: repair gia dinh hinh dang duoi.
  Sua: stale la duoi that sau ngu canh (common-prefix).
- F3 go nhanh hon timer 70ms: pending bi ghi de, append-only
  khong schedule. Sua: giu pending som nhat, schedule ca
  append khi editor chua proven theo phien, verify doi chieu
  compose(raw) hien tai, verify truoc DEL.
- F4 wipe/false-return dong bo am tiet mot minh: rewrite,
  khong mat chu. Danh doi con lai: wipe bat dong bo dung luc
  space khong phan biet duoc voi gui/xoa that -> discard de
  khong hoi chu sau gui; ghi ro, khong tuyen bo het tuyet doi.
- Snapshot cua so co dinh 64 gay vung chet theo do dai:
  cua so adaptive theo vi tri con tro, cham tran thi nhan doi.
- F8: chaack/phaack/gieeck identity (digraph ck), daad/deed/
  dood identity (d cuoi sau doi nguyen am khong thanh dd;
  oracle corpus chi con dd dau cho da/e/o mu khong coda),
  week/we khong con ue flicker.
- F6 token >48: tong chu editor dung tung phim, chi vung
  composing co lai (flicker underline), khong thua/thieu.

Tester vong 2 FAIL (chua ship, giu 6.8/54, update.json 6.7):
- Burst duplicate ctx=0 append sau pending ket: staleMatches
  stale ngan hon previous chi doi endsWith khi anh chup chua
  bao hoa nen "tiêntiên" khop gia stale suffix "n",
  "shopshop" khop "p", "titiêntiên" UNKNOWN. Sua tan goc:
  chua bao hoa khop do dai/noi dung chinh xac (context +
  stale) cat cua so, endsWith chi khi cua so truot that
  (anh chup truoc bao hoa + stale ngan hon previous);
  candidate duplicate composed+composed va
  pending+current ben canh previous+composed(+composed).
- Ngu canh ket thuc trung chu composing: wipe "cook c"
  cham HONORED qua shortcut endsWith(composed), revert
  "cc" UNKNOWN, duplicate "cđươcđươc" stale rong viet-lai
  ba lan. Sua: ung vien stale khop xet truoc shortcut,
  shortcut chi khi do dai anh chup sau dung bang ky vong
  context+composed; snapshotMatches endsWith chi khi anh
  chup truoc bao hoa. Danh doi: autocorrect doi do dai ngu
  canh/bao hoa khong khop snapshot thi UNKNOWN khong
  viet-lai mu; van ban lap tuan hoan dai hon cua so ma
  nhieu ung vien cho ket qua khac nhau van UNKNOWN.

Tester vong 3 FAIL (chua ship, giu 6.8/54, update.json 6.7):
- Nhanh expanded staleMatches khop gia ung vien ngan/rong
  khi ngu canh >=8 duoi lap/trung composing (cccccccc dup
  cc, meomeomeomeo revert meo, meo lap 21 dup meomeo,
  judgeEcho cccccccc/cook stale c) du anh chup chinh xac
  chua bao hoa: UNKNOWN/stale rong viet chong. Sua tan goc:
  phan loai khop EXACT/EXPANDED, ung vien EXACT thang ung
  vien chi EXPANDED; EXPANDED chi khi anh chup truoc that
  bao hoa so cua so chup (beforeWindow, mac dinh = cua so
  verify nhu Service production; v6.6 chup 67 verify 70
  truyen beforeWindow=67 van dung expanded duoc).
- Thieu ung vien pendingComposed mot minh o judgeEcho +
  fallback: editor ket o pending (null/bao hoa x*65, c->co)
  UNKNOWN. Sua: them pendingComposed vao extra candidates
  va fallback staleCandidates.
Danh doi: van ban lap tuan hoan dai hon cua so bao hoa ma
snapshot honored/duplicate/wipe giong het nhau van khong
phan biet duoc tu ngoai (giu phan quyet cu); caller khai
sai cua so chup (beforeWindow lon hon cua so chup that)
thi expanded tat thanh UNKNOWN an toan thay vi viet-lai mu.

Tester vong 4 FAIL (chua ship, giu 6.8/54, update.json 6.7):
- Editor ket trung gian/duplicate lech: pending som nhat cua
  so hep 65, ngu canh c/meo lap 63-65..500, duoi co/cok/côk
  (pend c cur cook), coc (current+pending), wwe/ccook chen
  dau -> UNKNOWN/HONORED sai/stale c thua coco. Goc: ung
  vien judgeEcho thieu stage trung gian pending->current,
  ket+literal append, current+pending, chen dau; shortcut
  HONORED theo do dai va fallback endsWith doan khi anh
  chup bao hoa khong khop expected cat cua so. Sua tan
  goc: Service ghi lich su stage (raw+composed) tu pending
  som nhat truyen judgeEcho; EditorCompat suy ung vien
  tien to/literal/bo dau/co Telex/nhan doi ky tu + hau to
  literal + duplicate lech + chen dau; ung vien xet truoc
  HONORED, honored+stale cung khop EXACT bao hoa lap la
  mo ho that -> UNKNOWN; shortcut/fallback khong doan khi
  bao hoa (fallback chi anh chup truoc null chua bao hoa);
  verify hai pha: cua so hep truoc, UNKNOWN+bao hoa moi
  doc adaptive rong (beforeWindow hep giu dau bao hoa).
- Autocap duoi Cc stale tra cc, Service endsWith khong xoa
  duoc chong Ccc: stale giu case editor, Service xoa stale
  khong phan biet hoa/thuong.
Danh doi mo ho bao hoa that: lap thuan (c*500) hoac wipe
sau ngu canh lap thuan token dai, honored/ket/wipe cho anh
chup giong het ke ca cua so rong khi chi biet duoi ngu
canh hep -> UNKNOWN, khong doan; cua so hep ngu canh
c/meo lap con UNKNOWN mot phan (harness in so), verify
adaptive rong ra dung stale cac ca do.

Tester vong 5 FAIL (chua ship, giu 6.8/54, update.json 6.7):
- F1 duplicate ket thuc previous UNKNOWN ca wide khong mo
  ho (drama drdr, cook coco/côco, shop shsh, pheej phph,
  keue keke, dessign dede/desigdesig, musse mumu). Goc:
  hau to ghep thieu previous nguyen dang + base + base.
  Sua: hau to previous/pending bien the, base + base,
  pending + previous / previous + previous truc tiep.
- F2 stale an ngu canh bien 65/66 wide (xcoco, x,
  xtiếngtiếng): generic fallback tail-sau-context/do dai
  tong quat exact gia khi capture bao hoa, context da
  chup chi la hau to ngu canh that. Sua tan goc mo hinh
  gia thuyet: capture bao hoa moi gia thuyet khop
  (exact/expanded/honored) ngang nhau, nhieu ket qua
  UNKNOWN; generic chi khi ngu canh biet tron; ung vien
  expanded duy nhat cuu ca caller khai sai beforeWindow.
- F3 lap thuan c66/c500 wide doan stale cc/HONORED: mo
  ho that phai UNKNOWN ca sau widen (honored/wipe/
  duplicate anh chup giong het khi dau ngu canh bi cat).
- F4 probe append sessionProven: week we->wee ctx meo
  lap cat66 tail ư judge sync win67 stale "o meo ư" xoa
  ngu canh; probe UNKNOWN khong pending/widen/history.
  Sua: ung vien w mot minh -> ư + lich su stage vao
  probe judgeSnapshot, ghi stage moi phim ke ca chua
  pending, probe UNKNOWN len lich pending, verify widen
  khi UNKNOWN ke ca anh hep chua bao hoa.
- F5 backspace/token48-65 stale an x (generic bao hoa,
  F2), duplicate previous+previous ctx500 UNKNOWN (F1),
  commitComposingOverflowPrefix clear pending khong
  verify truoc commitText (verify nhu commitComposing,
  discard thi khong commit tien to), perf judgeEcho
  tieengs+a41 raw48 ~283ms JVM (contractTelex mot luot
  thay ~67 replace x2, feasible lengths + loc duoi anh
  chup + so vung khong concat base x suffix).
Danh doi: capture bao hoa + chen chu la khong ung vien
stage (autocorrect doi ngu canh dai) thanh UNKNOWN thay
generic stale; lap thuan bao hoa UNKNOWN vinh vien toi
khi ngu canh phan biet duoc (khong doan mat chu); caller
khai sai beforeWindow ma gia thuyet expanded/honored
cung khop thi UNKNOWN, chi cuu khi duy nhat.

Tester vong 6 FAIL (chua ship, giu 6.8/54, update.json 6.7):
- Doan sai khong mo ho: ctx0 prev=co pend=cô cur=cook duoi
  cococo stale o viet-lai cococcook, zcook/xyzcook stale k;
  pheejpheej stale j; drama dradram/drdrdr stale m/r; probe
  proven ctx0 prev=co cur=cô duoi zcô/cococo stale ô/o. Goc:
  ung vien EXPANDED 1 ky tu cuoi (stale ngan hon previous)
  thang generic exact khi ngu canh rong/ngan. Sua tan goc:
  ngu canh biet tron + anh sau chua bao hoa + anh sau bat
  dau bang ngu canh thi duoi sau ngu canh la stale chinh
  xac thang EXPANDED ngan; rescue EXPANDED chi khi dau ngu
  canh lo them dung 1 ky tu (lech bien 65/66 caller khai
  sai beforeWindow, vong 5 xcoco/wipe x65).
- Generic tailAfterContext doan khi anh sau bao hoa: ctx
  x63 pend=c cur=cook duoi xyz narrow65 stale yz thua x.
  Sua: generic/EXPANDED/honored-expanded khi anh sau bao
  hoa la UNKNOWN de widen (widen ra xyz), ung vien EXACT
  van phan quyet khi bao hoa.
- UNKNOWN phan biet duoc wide x63/100/500 triple cococo/
  cookcookcook/drdrdr/shshsh, duplicate raw pheejpheej,
  dradram, duoi cocô ctx100/500. Goc: thieu candidate
  triple/duplicate raw/stage+pending (hau to stage) va tran
  stale previous+2*composed loai pheejpheej/cookcookcook.
  Sua: base lap ba, moi dang stage lam hau to ghep
  (stage+stage/stage+pending/duplicate raw), candidate
  previous+pending/lap ba/literal truc tiep, tran stale
  theo hanh vi max(previous+2*composed, 3*dang dai nhat
  gom literal, previous+pending+composed).
Danh doi: generic chen chu la (xyzcook) khi capture bao
hoa van UNKNOWN ca wide (khong candidate hanh vi, khong
doan an ngu canh); rescue EXPANDED dau lo them >1 ky tu
khi caller khai sai beforeWindow nhuong generic exact;
anh sau bao hoa chi con EXPANDED/honored-expanded thanh
UNKNOWN toi khi widen (tran 16k khong widen duoc thi giu
UNKNOWN thay doan stale ngan).

Tester vong 7 FAIL (chua ship, giu 6.8/54, update.json 6.7):
- F1 rescue EXPANDED thang generic exact khi ctx biet tron:
  ctx x8 prev=co pend=cô cur=cook before=xxxxxxxxco
  after=xxxxxxxxxcoco stale coco thua x (dung xcoco),
  ctx8/10/60 sai, probe sync tuong tu, ho xdrdr/xshsh/
  xpheejpheej/acoco. Sua tan goc: rescue chi khi anh truoc
  sat bien khai (before = beforeWindow - 1, capture66
  khai67 stale coco giu nguyen), capture bao hoa that di
  nhanh gia thuyet bao hoa; before chua bao hoa xa bien
  generic exact thang tuyet doi (ke ca caller khai thieu/
  rong beforeWindow, lech bien >=2).
- F2 tran stale 3*dang chan generic exact + quadruple:
  ctx0 cook/shop/pheej/dessign/musse x4, z16+cook,
  xyz x6+cook UNKNOWN; cocococo/drdrdrdr UNKNOWN wide
  ctx100/500. Sua: generic exact (ngu canh biet tron +
  anh sau chua bao hoa) mien tran; candidate lap mot dang
  stage moi so lan trich tu hau to tuan hoan cua anh sau
  (provenLong mien tran, can lech context o judge van
  quyet dinh, nhieu gia thuyet khac ket qua UNKNOWN).
- F3 ghep 3 doan stage hon hop wide UNKNOWN:
  cookcocook/cocookco/dramadrdrama/phệphphệ/kêukekêu/
  designdedesign/musemumuse. Sua: candidate ghep >=3 doan
  stage tong quat bang DP phan doan duoi anh sau (rolling
  hash, doan phai la dang stage, toi da 2*tran ky tu cuoi
  guard perf), provenLong mien tran nhu lap.
Danh doi: rescue khi caller khai thieu beforeWindow
(cua so wide mac dinh) khong con cuu stale ngan, generic
exact lay nguyen duoi (xcoco) — chi bien khai sai dung 1
moi rescue; candidate lap/ghep chi trich hau to anh sau
nen stale dai hon anh chup hep (so lan lap mo ho) van
UNKNOWN toi khi widen; ghep doan gioi han 2*tran ky tu
cuoi, duoi cau dai phan doan thanh stage ngoai gioi han
khong thanh candidate xoa.

Harness Kotlin V68Harness: sweep judge ngu canh 0..500 moi
ky tu (honored/revert/wipe/duplicate/burst/stale-read/
append-sync), burst duplicate ctx=0 moi ho + bao hoa cua so
hep, sweep ngu canh ket thuc chu cai/space 0..500
(ctx=c*len adaptive, x*len+c/space hep 65, transform c->co
va đươ->đươc sau ngu canh ket thuc c hep 67), F4, probe
session, engine ho da chot + F8.
"""
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile

sys.path.insert(0, str(pathlib.Path(__file__).parent))
from telex_test import (  # noqa: E402
    KeyboardSim, compose, compose_for_commit, run_seq)

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
SVC = (BASE / "StickerKeyboardService.kt").read_text()
COMPAT = (BASE / "EditorCompat.kt").read_text()
ENGINE = (BASE / "telex/TelexEngine.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

passed = failed = 0


def check(name, cond, extra=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name, extra)


check("version 68/7.12", "versionCode = 68" in GRADLE
      and 'versionName = "7.12"' in GRADLE)
import json  # noqa: E402
update = json.loads((ROOT / "update.json").read_text())
check("update.json van 7.11/67 (OTA parent lam)",
      update.get("versionName") == "7.11"
      and update.get("versionCode") == 67)

# --- Source contract F1-F4/snapshot ---
check("stale alignment theo cua so",
      "fun staleMatchKind(" in COMPAT
      and "extraStaleCandidates" in COMPAT)
check("vong3 exact thang expanded + bao hoa cua so chup",
      "StaleMatch.EXACT" in COMPAT
      and "StaleMatch.EXPANDED" in COMPAT
      and "captureSaturated" in COMPAT
      and "beforeWindow: Int = window" in COMPAT
      and "contextComplete" in COMPAT)
check("vong5 F1 duplicate previous + base base",
      "pendingComposed + previous" in COMPAT
      and "previous + previous" in COMPAT
      and "partsMatchAfter(base, base)" in COMPAT)
check("vong5 F2/F3 gia thuyet bao hoa + generic guard",
      "val contextComplete" in COMPAT
      and "contextComplete && !afterSaturated" in COMPAT
      and "honoredHypothesis" in COMPAT)
check("vong6 generic exact thang EXPANDED ngan",
      "val genericExactTail" in COMPAT
      and "val expandedRescue" in COMPAT
      and "genericExactTail.length - it.length == 1" in COMPAT)
check("vong6 khong doan generic khi anh sau bao hoa",
      "matched.isEmpty() && afterSaturated" in COMPAT
      and "r6-xyz-x63-narrow-unknown" in
      (ROOT / "tests/kotlin/V68Harness.kt").read_text())
check("vong6 triple/duplicate raw/stage+pending",
      "fun tripleMatchesAfter(" in COMPAT
      and "suffixes += bases" in COMPAT
      and "previous + pendingComposed" in COMPAT
      and "private fun maxStaleLength(" in COMPAT
      and "formLength * 3" in COMPAT)
check("vong7 rescue chi bien khai sai 1",
      "val boundaryMisdeclared" in COMPAT
      and "beforeSnapshot.length == beforeWindow - 1"
      in COMPAT
      and "r7-f1-sweep-xcoco" in
      (ROOT / "tests/kotlin/V68Harness.kt").read_text())
check("vong7 generic exact bo tran + lap moi so lan",
      "val isGenericExact" in COMPAT
      and "provenLong" in COMPAT
      and "maxRepeat" in COMPAT
      and "r7-f2-repeat" in
      (ROOT / "tests/kotlin/V68Harness.kt").read_text())
check("vong7 ghep >=3 doan stage DP + perf token65",
      "dp[pos] < 3" in COMPAT
      and "segmentHash" in COMPAT
      and "r7-perf-token65" in
      (ROOT / "tests/kotlin/V68Harness.kt").read_text())
check("vong5 F4 probe history + UNKNOWN schedule + widen",
      "stageHistory = pendingEchoStages.toList()" in SVC
      and "scheduleVerify = true" in SVC
      and "UNKNOWN thi widen" in SVC
      and 'if (text == "w") return "ư"' in COMPAT)
check("vong5 F5 overflow verify truoc commitText",
      "kiem chung pending echo truoc" in SVC
      and SVC.count("verifyPendingEcho(false)") >= 4)
check("vong5 perf contract mot luot + feasible echo",
      "mot luot quet" in COMPAT
      and "echoFeasible" in COMPAT
      and "partsMatchAfter" in COMPAT)
check("vong3 pending mot minh judgeEcho + fallback",
      COMPAT.count("pendingComposed,") >= 2)
check("vong4 ung vien trung gian/literal/chen dau",
      "fun inferredStaleCandidates(" in COMPAT
      and "data class EchoStage(" in COMPAT
      and "currentComposed + pendingComposed" in COMPAT
      and "contractTelex" in COMPAT)
check("vong4 khong doan bao hoa + stale case editor",
      "afterSaturated" in COMPAT
      and "staleWithEditorCase" in COMPAT
      and "fallback-saturated" not in COMPAT)
check("vong4 lich su stage + verify adaptive hai pha",
      "pendingEchoStages" in SVC
      and "recordPendingEchoStage" in SVC
      and "judgePendingEchoAdaptive" in SVC
      and "stageHistory = pendingEchoStages.toList()" in SVC)
check("vong2 stale exact chua bao hoa + duplicate composed",
      "beforeSaturated" in COMPAT
      and "composed + composed" in COMPAT
      and "pendingComposed + currentComposed" in COMPAT
      and "afterSnapshot.length == expected.length" in COMPAT)
check("snapshot adaptive + expand",
      "fun snapshotWindow(" in COMPAT
      and "fun expandedSnapshotWindow(" in COMPAT
      and "MAX_SNAPSHOT_WINDOW = 16384" in COMPAT
      and "private fun readSnapshot(" in SVC)
check("pending giu som nhat",
      "giu pending SOM NHAT" in SVC
      and "if (pendingEchoComposed.isEmpty())" in SVC)
check("schedule append chua proven",
      "sessionProven" in COMPAT and "sessionProven" in SVC
      and "var scheduleVerify = transform ||" in SVC)
check("verify truoc DEL",
      "kiem chung truoc DEL" in SVC)
check("false-return synchronous F4",
      "synchronous = true" in SVC
      and "synchronous: Boolean = false" in COMPAT)
check("extracted partial khong gia danh snapshot",
      "partialStartOffset > 0" in SVC
      and "hintMaxLines = 0" in SVC)
check("F8 kotlin mirror",
      'Triple("we", "ưe", 0)' not in ENGINE
      and "digraph ck Anh" in ENGINE)

# --- Engine tung phim / ho da chot / F8 ---
check("cook tung phim",
      [compose("cook"[:i]) for i in range(1, 5)]
      == ["c", "co", "cô", "cook"])
check("week tung phim khong ue",
      [compose("week"[:i]) for i in range(1, 5)]
      == ["w", "we", "wee", "week"])
for raw, want in [
        ("cook", "cook"), ("book", "book"), ("good", "good"),
        ("seed", "seed"), ("feel", "feel"), ("drama", "drama"),
        ("drive", "drive"), ("trend", "trend"), ("shop", "shop"),
        ("pheej", "phệ"), ("keue", "keue"), ("welcome", "welcome"),
        ("happy", "happy"), ("database", "database"),
        ("afuck", "afuck"), ("chaack", "chaack"),
        ("phaack", "phaack"), ("gieeck", "gieeck"),
        ("daad", "daad"), ("deed", "deed"), ("dood", "dood"),
        ("dad", "dad"), ("ddaa", "đâ"), ("indeed", "indeed"),
        ("we", "we"), ("dajaaaaa", "dạaaaaa"),
        ("doajaaa", "doạaaa")]:
    check(f"engine {raw}", compose(raw) == want, compose(raw))
check("dessign+space", compose_for_commit("dessign") == "design")
check("musse+space", compose_for_commit("musse") == "musse")
check("office commit khoi phuc doi",
      compose_for_commit("office") == "office"
      and compose_for_commit("coffee") == "coffee")

# --- Sim: cau dai ~65 + meo, xoa-go lai, gui xoa buffer ---
kb = KeyboardSim()
sent = "tieengs vieetj gox dduowcj chuwx naof cungx dduowcj "
for _ in range(2):
    for ch in sent:
        if ch == " ":
            kb.space()
        else:
            kb.press(ch)
for ch in "meos":
    kb.press(ch)
check("cau dai + meo khong mat chu",
      kb.display().endswith("được méo"), repr(kb.display()[-30:]))
kb.backspace_key()
check("DEL xoa ky tu hien thi (oracle v5.1)",
      kb.display().endswith("được mé"), repr(kb.display()[-30:]))

# F6 token >48 tong chu tang dung 1/phim
raw = "tieengs" + "a" * 53
lens = [len(compose(raw[:i])) for i in range(48, 61)]
check("overflow >48 tong chu dung",
      all(b == a + 1 for a, b in zip(lens, lens[1:])), str(lens))

# --- Harness Kotlin that ---
ANDROID_BUILD = pathlib.Path.home() / "workspace/.android-build"
GRADLE_LIB = ANDROID_BUILD / "gradle-8.7/lib"
TOOLS = pathlib.Path("/tmp/maker-tools")


def _jar(env_name, *candidates):
    if os.environ.get(env_name):
        return os.environ[env_name]
    for c in candidates:
        if pathlib.Path(c).exists():
            return str(c)
    return None


java = os.environ.get("MAKER_JAVA") or shutil.which("java")
embeddable = _jar("MAKER_KOTLINC_JAR", TOOLS / "kotlin-embeddable.jar",
                  GRADLE_LIB / "kotlin-compiler-embeddable-1.9.22.jar")
stdlib = _jar("MAKER_STDLIB_JAR", TOOLS / "kotlin-stdlib.jar",
              GRADLE_LIB / "kotlin-stdlib-1.9.22.jar")
trove = _jar("MAKER_TROVE_JAR", TOOLS / "trove4j.jar",
             GRADLE_LIB / "trove4j-1.0.20200330.jar")
annotations = _jar("MAKER_ANNOTATIONS_JAR", TOOLS / "annotations.jar",
                   GRADLE_LIB / "annotations-24.0.1.jar")
sources = [BASE / "EditorFieldPolicy.kt", BASE / "EditorCompat.kt",
           BASE / "ComposingEchoGuard.kt",
           BASE / "telex/TelexEngine.kt",
           ROOT / "tests/kotlin/V68Harness.kt"]
if java and embeddable and stdlib and all(s.exists() for s in sources):
    with tempfile.TemporaryDirectory() as tmp:
        out = pathlib.Path(tmp) / "classes"
        out.mkdir()
        proc = subprocess.run(
            [java, "-cp",
             ":".join(x for x in (embeddable, stdlib, trove, annotations)
                      if x),
             "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
             "-no-stdlib", "-cp", stdlib, "-d", str(out)]
            + [str(s) for s in sources],
            capture_output=True, text=True, timeout=600)
        check("bien dich harness Kotlin v6.8", proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}", "V68HarnessKt"],
                capture_output=True, text=True, timeout=300,
                env={**os.environ, "JAVA_TOOL_OPTIONS":
                     "-Dfile.encoding=UTF-8"})
            print(run.stdout.strip())
            check("harness Kotlin v6.8 failures=0",
                  run.returncode == 0 and "failures=0" in run.stdout,
                  run.stdout + run.stderr)
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")
    check("harness Kotlin co mat", False, "skip khong tinh pass")

print(f"\nv68 test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
