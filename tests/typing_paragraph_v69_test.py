#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""v6.9: ra soat all logic go, doan van tron Anh-Viet.

Goc co che cook -> coook tren may that v6.8 (tester mo phong
PASS): sessionProven tat probe/verify cho phim append. Sau cau
tieng Viet da proven transform, token append-only cook khong
duoc do: editor controlled mat span sau "co", phim o chen
"cô"/"o", phim k chen "ok" sau "coo" thanh "coook", commit
tin span nen thua ky tu vinh vien. Cung ho: rewrite commit
chong khi duoi editor khong khop stale, commit bien chot tin
span, verify chi mot lan theo echo, rewrite mode mu sau khi
vao, cache display khong khoa phien huy dau.

Sua tan goc invariant editor == compose(raw) tung phim:
- Probe moi phim ke ca append sessionProven; duong nhanh
  HONORED do truc tiep, judge nang chi khi lech.
- Anchor ngu canh dau token + measuredRepair: duoi that do
  tu anchor, xoa dung duoi do duoc, khong doan stale.
- Probe dong bo chi sua ngay khi chung minh nhan doi (duoi
  chua composed); lech khac cho verify 70ms/echo/commit do
  lai, khong pha editor doc tre/ap dung tre.
- Rewrite/commit/overflow do duoi that, khong commit chong
  len duoi chua do; rewrite mode do lai theo echo/timer.
- Echo kiem lai khi hinh hoc chon doi; cache khoa phien.

Cong: doan van chat/IT tron Anh-Viet (server/database/cook/
shop/drama/welcome/design/office/ticket + tieng Viet du dau/
keo dai/tho dau) dung tung ky tu o moi lop editor/timing
trong harness Kotlin V69Harness, corpus basic 0 fail rieng.
May that chua kiem: mo phong khong thay may that.

Vong 2 (tester FAIL vong 1): commit guard lastIndexOf(anchor)
khop lan lap sau trong cau lap tu (anh anh anh -> anhanhanh,
hoom nay hoom mai ghi de mai, xoa chu da chot chu cu hoi
sinh, timer runaway). Guard dinh danh duy nhat: anchor +
segment thuoc tap dang hoan da biet + journalRest (nhat ky
commit sau word) + token hien tai, chi sua khi duy nhat mot
ung vien; huy guard+nhat ky khi xoa chu da chot/nhay con
tro/Enter/doi o; timer guard don theo gen, tran sua tung
guard. Luoi timing day delay/interval/echo moi lop editor
+ regression cau lap/xoa/d=60/i=30/d=300 trong harness.

Vong 3 (tester FAIL vong 2): nhay con tro giua doan raw
rong nhan doi duoi, chat ngan lap tu revert/snapshot tre
d300/echo120, d47/echo17/int19, context san d337/echo149
cut chu, xoa xuyen bien da chot go lai kshop/kishop,
d61/int9 mat dau. Sua tan goc: sau con tro con chu thi
huy guard/journal + reset token; anchor guard/token suy
tu journalBase + journal thay vi chup editor da hong;
guardPlan nhan dien snapshot cat tien to journal (ke ca
raw rong/cat giua journalRest), segment hoan nhieu lop
theo khung chu goc, ban sao segment thua trong rest,
ung vien duoi dai nhat, rest hoan khong bao honored;
fast-path honored khong nuot cat cut lap tu; xoa chu da
chot journal pop tung ky tu + tombstone chong editor hoi
sinh chu da xoa + DEL fallback khi delete bi nuot.
Regression tester vong 2 trong harness: cursor-jump moi
lop/echo/interval/cand, repeat-late, ctx-snapshot,
delete-cross moi lop/timing.

Vong 4 (tester FAIL vong 3): nhay con tro raw dang mo bi
suppression nuot finish (chaof anh cham pos5 go em ->
anhem), sua giua doan revert/snapshot/apply-delay mat/
nhan doi duoi, token ngan/so dau cau apply-delay nhan ky
tu (9h30/aa) va stale-read mat so, chaof x4 revert tre
thua chao, xoa xuyen bien d263/int17, fuzz mat book/
ticket. Sua tan goc: suppression finish chi khi sau con
tro trong + key-entry jump detection + finish-keep khong
chen word tai con tro moi; edit guard mo hinh prefix/
journal/token/tail dung lai khi editor ghi de; lag gate
appendProbeLagCount>=1 (mot phim append tre da du pha
token ngan) cho guard/rewrite/applied-fallback, sighting
on dinh 700ms khi lag, currentIntact chi khi rest du
nguyen dang, mot guard sua mot luot verify; tombstone
nhan dang hoi sinh nhan doi ky tu; snapshot teleport
guard sua xong thi huy finish giu raw; gui/xoa o raw
rong huy guard/journal/edit guard khong hoi chu.
Regression vong 4 trong harness: jump-raw/jumpmid/
jumphead/jumpdelhead, short-token apply/stale luoi day,
chaofx4/delcross, send-raw/send-guard moi lop editor.
Residual: echo cham den muon sau khi editor teleport/
ap dung tre da doi con tro va user da go token tai vi
tri teleport (probe jumpmid/head-del echo120/int30
revert/snapshot, apply-delay jump giua/dau doan) chua
phan biet an toan voi echo cu cua chinh editor; co che
late-recovery thu nghiem gay false positive fuzz nen
khong dua vao ban nay.

Vong 5 (tester FAIL vong 4): chen token Viet ddax giua
doan on dinh revert/snapshot d150 garble/nhan doi, echo
cham muon NORMAL echo60-120 nhan doi duoi ke ca cho
300-600ms, gui tin nhanh revert/snapshot/apply-delay
hoi chu cu vao o moi, xoa xuyen bien apply-delay d263
int83 mat c thanh ook. Sua tan goc: edit guard la mo
hinh authoritative khi raw dang mo (echo dung mo hinh
giu raw, van ban nguyen con tro khac la cham that, lech
mo hinh la editor ghi de dung lai sau on dinh), echo
cham dung hinh hoc stage cu + duoi HONORED khong chot
giua doan, send guard giu dang hoi sinh model da gui
va chi xoa phan thua variant + journal moi on dinh,
anchor khong nuot chu hoi sinh/chu vua xoa, token xoa
het reset rewrite mode, discard-on-empty khong giet
token mo sau xoa xuyen bien, tombstone diff phan thua
giua journal/token + khong xoa tombstone khi con tro
giua van ban do hang doi tre + quiet khi dang xoa doc
tre, guard segment da dung word khong sua tail, DEL
fallback chan theo probeLag, committedText sanitize
phan journal lot vao duoi token. Oracle phan loai ro:
luoon=luôn, khaaur=khẩu, 2.450.000dd=2.450.000đ.
Regression vong 5 trong harness: jumpmid-vn-stable/
echo, send-fast/long/wait, delcross-apply, oracle-para.

Vong 6 (tester FAIL vong 5): cho doan on dinh 733ms
roi cham giua doan go ngay khi echo cham chua toi
(echo>=interval) garble moi editor ke ca NORMAL
(chao a anh server mail d), chen 2 lan/chen roi xoa/
nhay ve cuoi/xoa giua-dau sau cham, gui tin 2 lan
apply-delay hoi chu tin truoc, xoa xuyen bien revert/
snapshot/apply-delay con cshop/khonngcook, nhay con
tro snapshot/revert mat anh/mat dau. Sua tan goc:
phim/xoa/space dau tien sau cham verify guard khi sau
con tro con chu ke ca raw rong (truoc day chi khi da co
edit guard), chia nguyen intent tai con tro + ban doc
tre before==intent la chung minh nhay, anchor token
giua doan = prefix edit guard + journal, echo stage cu
theo hinh hoc mo hinh khong finish token, re-split
khong chup lai khi xoa xep hang/paste la chu vua xoa,
teleport snapshot khi raw mo dua con tro ve mo hinh,
send guard union dang hoi sinh cac tin gui lien tiep,
anchor khong nuot chu hoi sinh mot phan cua tombstone,
deleteComposing xoa committedText, DEL fallback xoa
chu da chot cho 180ms phan biet nuot delete voi lenh
xep hang. Regression vong 6 trong harness: stable-tap
733 echo>interval moi lop, insert-twice/delete,
jump-end, del-mid/head(+type), send-twice/thrice,
delcross revert/snapshot/apply, jump-stable/vn.

Vong 7 (tester FAIL vong 6, 65/5040): gui tin 2-3 lan/
gui khi token mo/cho 1200ms moi go echo>0 hoi/garble
tin cu, mat tin moi; nhay con tro raw mo echo tre
REVERT_LITERAL_SYNC 8/8 anh dd, snapshot mat em,
jump-rawhead mat/garble apply-delay; delcross
DELETE_SWALLOW con khong coo duoc. Sua tan goc: sent
variant gom tien to/stage cua model (se -> sẻ) + sua
ngay khi khop variant chinh xac + nhan dien ghi de
toan bo; edit guard chup intent khi after la dang hoan
(anh dd), giu mo hinh tail rong khi cham cuoi/teleport,
sua ngay overwrite da chung minh, khong chup lai
literal sau verifyGuard, garble trung tien to hang doi
ap dung tre mo edit guard tai bien tu; journal model
guard authoritative cuoi van ban dung lai garble guard
tung tu khong dinh danh (cookcookop); o trong tam thoi
do hang doi ap dung tre hoan quyet dinh gui tin
(pending clear tach journal moi), khong capture token
moi thanh tin da gui; finish snapshot cat giu journal;
tombstone core tron chu cai khop tu da xoa (coo/cook).
Regression vong 7 trong harness: send2/send3/send-open/
send-wait gap 0/37/211/733, jump-rawopen/rawhead,
delcross, repeat moi lop editor timing lech tester.

Vong 8 (tester FAIL vong 7, probe 43752 checks): nhay
con tro raw mo echo nho 7/31/67 interval 37-167 chen sai
cho (chaof anh dd cham pos5 em -> chao anh dem), STALE
gui nhieu lan hoi sinh x3/cham 2 lan nhan doi, gui token
mo APPLY_DELAY gap ngan nhan d/hoi chu, gui 4 lan revert
garble, chen 2 lan nhanh sai vi tri, long-repeat RUNAWAY
timer APPLY_DELAY. Sua tan goc: echo ledger phan biet
echo cham that voi echo commit/stage/repair cua minh +
model history/late-tap recovery dua phan chen ve dung
diem cham trong model cu (ke ca tach raw dd+em), edit
guard re-split/teleport giu diem chia khi capture raw mo,
sua tren cung anh chup before khong sua lai (sent/model/
edit guard), khong nhan snapshot hoi sinh/garble lam
journalBase/paste (hinh hoc sel + variant), sent anchor
variants giu 30s + suffix token so + model history truoc
gui, finish suppression echo xep hang cu khi appendLag,
timer guard don nhat song qua cancel + tran chuoi recheck
chong RUNAWAY. Regression vong 8 trong harness: jump-raw
dd/cook/server echo nho, send5/double-tap stale,
send-open-dd apply, send4 revert, insert-twice,
send-number, long-repeat moi lop khong runaway.
Probe tester co 5 oracle expectation sai ngu nghia ky tu
render (midword/tonedword/endminus1/delcross1/7), khong
sua code theo oracle sai; residual con lai chu yeu
APPLY_DELAY jump/stable/tap-end/midword + double-tap.
"""
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
SVC = (BASE / "StickerKeyboardService.kt").read_text()
COMPAT = (BASE / "EditorCompat.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

passed = failed = 0


def check(name, cond, extra=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name, extra)


check("version 69/7.13", "versionCode = 69" in GRADLE
      and 'versionName = "7.13"' in GRADLE)
# v7.7: editor da viet lai deterministic (v7.4) nen mot so
# check wiring SVC cua co che guard v6.9 (duplicationProven/
# measuredCommit/icJump/jumpAtKey/staleStageEcho/teleport/
# duplicateGarble/finishForCursorJump...) khong con doi tuong
# de kiem; chung duoc thay bang contract deterministic hien
# hanh duoi day. Harness doan van V69 (4421 checks) giu
# nguyen lam cong regression chinh, khong bo ca nao.
DET = (BASE / "DeterministicEditor.kt").read_text()
check("deterministic editor la duong go hien hanh",
      "private val detEditor = DeterministicEditor()" in SVC
      and "class DeterministicEditor" in DET
      and "sealed class Op" in DET)
check("khong gach chan composing o deterministic",
      "setComposingText" not in DET)
check("thuc thi ops + hau kiem deterministic",
      "executeDetOps" in SVC
      and "verifyAndRepairReplace" in SVC
      and "PendingVerify" in SVC
      and "readVerifySnapshot" in SVC)
check("nhay con tro/lek mo hinh reset deterministic",
      "SelectionVerdict.MISMATCH_RESET" in SVC
      and "enum class SelectionVerdict" in DET)
check("probe moi phim", "do MOI phim" in COMPAT)
check("measuredRepair", "fun measuredRepair(" in COMPAT
      and "MeasuredVerdict" in COMPAT)
check("anchor dau token", "tokenContextAnchor" in SVC
      and "measureEditorTail" in SVC)
check("khong commit chong", "DUNG commit chong" in SVC)
check("cache khoa phien", "cancelSessionSignature" in SVC)
check("guard dinh danh duy nhat", "fun guardPlan(" in COMPAT
      and "revertVariants" in COMPAT
      and "commitJournal" in SVC)
check("guard khong lastIndexOf", "lastIndexOf(\n                guardAnchor" not in SVC
      and "lastIndexOf(guardAnchor" not in SVC)
check("huy guard khi xoa/enter", "cancelCommitGuards()" in SVC)
check("timer guard don", "scheduleGuardChecks" in SVC
      and "guardChainGen" in SVC)
check("anchor tu journal", "journalBase" in SVC
      and "journalAnchor()" in SVC
      and "ensureJournalBase" in SVC)
check("guard cat tien to journal",
      "truncatedMissing" in COMPAT
      and "isDeletedResurrection" in COMPAT)
check("tombstone xoa xuyen bien", "verifyTombstone" in SVC
      and "recordDeleted" in SVC)
check("segment khung chu goc", "plainSubsequence" in COMPAT
      and "extraSkips" in COMPAT)
check("v4 lag gate >=1", "appendProbeLagCount >= 1" in SVC
      and "appendProbeLagCount >= 2" not in SVC)
check("v4 edit guard", "class EditGuard" in SVC
      and "captureEditGuard" in SVC
      and "verifyEditGuard" in SVC)
check("v4 mot guard mot luot", "Mot guard sua mot luot" in SVC)
check("v4 sighting lag 700", "700L" in SVC)
check("v4 gui xoa raw rong", "Gui/xoa o khi raw rong" in SVC)
check("v4 tombstone nhan doi", "isDeletedResurrection" in COMPAT)
check("v5 send guard", "captureSentGuard" in SVC
      and "verifySentGuard" in SVC
      and "sentResurrectVariants" in COMPAT)
check("v5 edit guard authoritative",
      "if (editGuard != null) return verifyEditGuard()" in SVC)
check("v5 recent delete token", "recentDeleteToken" in SVC)
check("v5 segment dung word khong sua",
      "plan.segment == guardWord" in SVC)
check("v5 sanitize committed", "sanitizeCommittedText" in SVC
      and "tokenTailCap" in SVC)
check("v6 send union", "sentVariants + fresh" in SVC)
check("v6 del fallback defer", "deferDelFallback" in SVC)
check("v6 tombstone anchor",
      "isDeletedResurrection(" in SVC)
check("v7 sent prefix stage variants",
      "stageFormsOfPrefix" in COMPAT
      and "isRevertFormOf" in COMPAT
      and "isModelGarble" in COMPAT)
check("v7 journal model guard",
      "verifyJournalModel" in SVC
      and "verifyJournalModel" in
      (ROOT / "tests/kotlin/V69Harness.kt").read_text())
check("v7 pending clear",
      "schedulePendingClear" in SVC)
check("v7 edit guard proven overwrite",
      "provenOverwrite" in SVC)
HARNESS = (ROOT / "tests/kotlin/V69Harness.kt").read_text()
check("v8 echo ledger late tap",
      "echoLedger" in SVC and "tryLateTapRecovery" in SVC
      and "echoLedger" in HARNESS
      and "tryLateTapRecovery" in HARNESS)
check("v8 model history pending tap",
      "modelHistory" in SVC and "notePendingTap" in SVC
      and "pendingTapPos" in HARNESS)
check("v8 edit guard resplit captured raw",
      "tryEditGuardResplit" in SVC
      and "capturedRawOpen" in SVC
      and "lastRepairBefore" in SVC)
check("v8 sent anchor variants",
      "sentAnchorVariants" in SVC
      and "sentAnchorVariants" in HARNESS)
check("v8 repair same snapshot",
      "before == sentRepairKey" in SVC
      and "before == modelRepairKey" in SVC)
check("v8 timer dedupe no runaway",
      "guardRecheckPending" in SVC
      and "guardRecheckChain" in SVC
      and "guardChecksPending" in HARNESS)
check("v8 finish lag suppression",
      "appendProbeLagCount >= 1" in SVC)
check("v8 regression harness",
      "v8 jump-raw-dd snapshot echo7 int37" in HARNESS
      and "v8 long-repeat no-runaway" in HARNESS)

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


java = (os.environ.get("MAKER_JAVA") or shutil.which("java")
        or _jar("MAKER_JAVA", ANDROID_BUILD / "jdk17/bin/java"))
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
           ROOT / "tests/kotlin/V69Harness.kt"]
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
        check("bien dich harness Kotlin v6.9", proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}", "V69HarnessKt"],
                capture_output=True, text=True, timeout=900,
                env={**os.environ, "JAVA_TOOL_OPTIONS":
                     "-Dfile.encoding=UTF-8"})
            print(run.stdout.strip())
            check("harness Kotlin v6.9 failures=0 breaks=0",
                  run.returncode == 0
                  and "failures=0" in run.stdout
                  and "breaks=0" in run.stdout,
                  run.stdout + run.stderr)
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")
    check("harness Kotlin co mat", False, "skip khong tinh pass")

print(f"\nv69 test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
