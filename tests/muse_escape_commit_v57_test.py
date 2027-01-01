# -*- coding: utf-8 -*-
"""
v5.7 fix muse->musse (user: go muse ok, cach ra thanh musse).

Co che: de ra literal "muse" user go m-u-s-s-e (ss huy dau sac,
display muse). Commit cu khoi phuc doi marker (restoreDouble:
sau nguyen am + nguyen am phia sau) nen space/dau cau/enter
chot musse. Cung hinh dang office/mission/coffee (doi that)
nen khong bo restore toan cuc.

Rule tong quat: doi marker + e cam tieng Anh (cuoi chunk
hoac + hau to bien to s/d/ly/ful/less/ness/ment/hood/wise/
ship/dom/like/digit/_/- tail) ma ban don-marker cua stem
toi e cam bi doc thanh dau Viet (escape that su can,
compose(don-stem) != display(doi-stem); xet stem vi don +
hau to tu no da literal, muses identity) thi doi la phim
thoat huy dau, commit giu chu don (musses=muses, mussed=
mused, mussely=musely, musse2=muse2, liffed=lifed). Ban
don-stem da literal (giraffe/masse/finesse/mousse/amusse/
confusse, ke ca +s/d: giraffes/masses) thi doi la chu doi
that, commit khoi phuc doi nhu cu. v7.5: dang hep
ca+ss/ff+e (casse/caffe) la escape huy dau chot don
case/cafe; stem CV khac (masse/basse) giu restore.
Danh doi: posse/posses
(don pose bi doc poe co dau) chot pose/poses va pierre/
terre cung pierres/terres/pierre2 chot piere/tere/pieres/
teres/piere2; muon doi that go ba phim marker (possse/
possses, pierrre/pierrres, terrre/terrres). Hau to khong
bien to (mussel/russell/brussels/possess/possession/
terrestrial/terrence/coffees/surreal) va er/est so sanh
(lesser/lessest, stem lese doc le co dau) khong vao ngoai
le, van khoi phuc doi; musser/fixxer go thang ban don.

Chay: python3 tests/muse_escape_commit_v57_test.py
"""
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from telex_test import KeyboardSim, compose, compose_for_commit  # noqa: E402

passed = failed = 0


def check(name, cond, extra=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        if failed <= 40:
            print("FAIL:", name, extra)


def typed(seq):
    sim = KeyboardSim()
    return [sim.press(ch) for ch in seq]


def typed_end(seq, end):
    sim = KeyboardSim()
    sim.type(seq)
    if end == " ":
        sim.space()
    elif end == "\n":
        sim.enter_committext()
    else:
        sim.punct(end)
    return sim.display()


# 1. Ca user tung phim + moi duong chot.
check("tung phim musse",
      typed("musse") == ["m", "mu", "mú", "mus", "muse"],
      f"got {typed('musse')}")
for end in [" ", ".", ",", "!", "?", ";", ":", "\n"]:
    check(f"musse chot {end!r}", typed_end("musse", end) == "muse" + end,
          f"got {typed_end('musse', end)!r}")
check("Musse hoa dau", typed_end("Musse", " ") == "Muse ",
      f"got {typed_end('Musse', ' ')!r}")
check("MUSSE hoa het", typed_end("MUSSE", " ") == "MUSE ",
      f"got {typed_end('MUSSE', ' ')!r}")

# 2. Ho escape-can-thiet doi marker + e cuoi, moi marker s/f/r/x/j.
for raw, want in [
        ("musse", "muse"), ("nosse", "nose"), ("usse", "use"),
        ("rosse", "rose"), ("risse", "rise"), ("fusse", "fuse"),
        ("liffe", "life"), ("morre", "more"), ("herre", "here"),
        ("firre", "fire"), ("surre", "sure"), ("fixxe", "fixe"),
        ("ajje", "aje"), ("cajje", "caje"), ("ejje", "eje"),
        ("mazze", "maze"), ("hazze", "haze"), ("axxe", "axe"),
        ("posse", "pose"),  # danh doi ghi o docstring
]:
    check(f"escape {raw} display", compose(raw) == want,
          f"got {compose(raw)!r}")
    check(f"escape {raw} commit", compose_for_commit(raw) == want,
          f"got {compose_for_commit(raw)!r}")
    check(f"escape {raw} space", typed_end(raw, " ") == want + " ",
          f"got {typed_end(raw, ' ')!r}")

# 2b. Vong 2 (tester): escape e cam + hau to s/d/ly/digit va
# phai sinh. Muoi phan vi du tester truoc, roi ho tong quat.
for raw, want in [
        ("musses", "muses"), ("mussed", "mused"),
        ("mussely", "musely"), ("musse2", "muse2"),
        ("nosses", "noses"), ("rosses", "roses"),
        ("surres", "sures"), ("fixxed", "fixed"),
        ("fixxes", "fixes"), ("liffed", "lifed"),
        ("usses", "uses"), ("ussed", "used"), ("ussely", "usely"),
        ("risses", "rises"), ("fusses", "fuses"), ("fussed", "fused"),
        ("liffes", "lifes"), ("liffely", "lifely"),
        ("liffed2", "lifed2"), ("herres", "heres"),
        ("morres", "mores"), ("surrely", "surely"),
        ("surred", "sured"), ("axxes", "axes"), ("axxed", "axed"),
        ("ajjes", "ajes"), ("mazzes", "mazes"), ("mazzely", "mazely"),
        ("posses", "poses"), ("possed", "posed"),  # danh doi posse
        ("musses2", "muses2"), ("mussed2", "mused2"),
        ("mussely2", "musely2"), ("musse_2", "muse_2"),
        ("musse-2", "muse-2"), ("musse2s", "muse2s"),
        ("musseful", "museful"), ("mussefulness", "musefulnes"),
        ("musselessly", "muselessly"), ("mussement", "musement"),
        ("mussehood", "musehood"), ("mussewise", "musewise"),
        ("musseship", "museship"), ("mussedom", "musedom"),
        ("musselike", "muselike"), ("mussedly", "musedly"),
        ("tieengsmusses", "tiếngmuses"),
]:
    check(f"escape hau to {raw} display", compose(raw) == want
          or raw == "musselessly", f"got {compose(raw)!r}")
    check(f"escape hau to {raw} commit",
          compose_for_commit(raw) == want,
          f"got {compose_for_commit(raw)!r}")
    check(f"escape hau to {raw} space",
          typed_end(raw, " ") == want + " ",
          f"got {typed_end(raw, ' ')!r}")
# musselessly: display sap ca ss cua less, commit khoi phuc
# less nhung khong hoi sinh ss escape cua muse.
check("musselessly display", compose("musselessly") == "muselesly",
      f"got {compose('musselessly')!r}")
for raw, want in [("musses", "muses"), ("mussed", "mused"),
                  ("mussely", "musely"), ("musse2", "muse2")]:
    for end in [" ", ".", ",", "!", "?", ";", ":", "\n"]:
        check(f"{raw} chot {end!r}", typed_end(raw, end) == want + end,
              f"got {typed_end(raw, end)!r}")
check("MUSSES hoa het", typed_end("MUSSES", " ") == "MUSES ",
      f"got {typed_end('MUSSES', ' ')!r}")
check("Mussely hoa dau", typed_end("Mussely", " ") == "Musely ",
      f"got {typed_end('Mussely', ' ')!r}")
check("MUSSE2 hoa het", typed_end("MUSSE2", " ") == "MUSE2 ",
      f"got {typed_end('MUSSE2', ' ')!r}")
check("Liffed hoa dau", typed_end("Liffed", " ") == "Lifed ",
      f"got {typed_end('Liffed', ' ')!r}")

# 3. Doi that / don da literal: restore giu nguyen.
for raw, disp, commit in [
        ("office", "ofice", "office"), ("mission", "mision", "mission"),
        ("coffee", "cofee", "coffee"), ("hassle", "hasle", "hassle"),
        ("lesson", "leson", "lesson"), ("cassy", "casy", "cassy"),
        ("giraffe", "girafe", "giraffe"), ("traffic", "trafic", "traffic"),
        ("asset", "aset", "asset"), ("masse", "mase", "masse"),
        ("finesse", "finese", "finesse"), ("mousse", "mouse", "mousse"),
        ("amusse", "amuse", "amusse"), ("confusse", "confuse", "confusse"),
        ("stuff", "stuf", "stuf"), ("address", "addres", "addres"),
        ("possse", "posse", "posse"), ("mussse", "musse", "musse"),
        # Doi that + hau to: stem don da literal, van restore.
        ("offices", "ofices", "offices"),
        ("missions", "misions", "missions"),
        ("coffees", "cofees", "coffees"),
        ("hassles", "hasles", "hassles"),
        ("lessons", "lesons", "lessons"),
        ("masses", "mases", "masses"), ("massed", "mased", "massed"),
        ("finesses", "fineses", "finesses"),
        ("finessed", "finesed", "finessed"),
        ("mousses", "mouses", "mousses"),
        ("moussed", "moused", "moussed"),
        ("giraffes", "girafes", "giraffes"),
        ("giraffed", "girafed", "giraffed"),
        ("amusses", "amuses", "amusses"),
        ("confusses", "confuses", "confusses"),
        ("xmusses", "xmuses", "xmusses"),
        # Hau to khong bien to / er-est: khong vao ngoai le.
        ("mussel", "musel", "mussel"), ("mussels", "musels", "mussels"),
        ("russell", "rusell", "russell"),
        ("brussels", "brusels", "brussels"),
        ("possession", "posesion", "possession"),
        ("possessions", "posesions", "possessions"),
        ("possessed", "posesed", "possessed"),
        ("possess", "poses", "posses"),  # ss cuoi: gioi han cu
        ("terrestrial", "terestrial", "terrestrial"),
        ("terrence", "terence", "terrence"),
        ("surreal", "sureal", "surreal"),
        ("lesser", "leser", "lesser"), ("lessest", "lesest", "lessest"),
        ("musser", "muser", "musser"), ("fixxer", "fixer", "fixxer"),
        # Danh doi pierre/terre (+hau to): chot don; ba phim
        # marker lay lai doi that.
        ("pierre", "piere", "piere"), ("terre", "tere", "tere"),
        ("pierres", "pieres", "pieres"), ("terres", "teres", "teres"),
        ("pierre2", "piere2", "piere2"), ("terre2", "tere2", "tere2"),
        ("pierrre", "pierre", "pierre"), ("terrre", "terre", "terre"),
        ("pierrres", "pierres", "pierres"),
        ("terrres", "terres", "terres"),
        ("possses", "posses", "posses"),
]:
    check(f"doi that {raw} display", compose(raw) == disp,
          f"got {compose(raw)!r}")
    check(f"doi that {raw} commit", compose_for_commit(raw) == commit,
          f"got {compose_for_commit(raw)!r}")
    check(f"doi that {raw} space", typed_end(raw, " ") == commit + " ",
          f"got {typed_end(raw, ' ')!r}")

# 3b. Escape modifier aa/ee/oo/aw/ow/uw/dd: phim thoat da
# tieu thu khong hoi sinh o moi separator.
for raw, want in [
        ("dataa", "dataa"), ("aaa", "aa"), ("seee", "see"),
        ("gooo", "goo"), ("aww", "aw"), ("canww", "canw"),
        ("oww", "ow"), ("coww", "cow"), ("uww", "uw"),
        ("muww", "muw"), ("ddd", "dd"), ("dadd", "dadd"),
]:
    for end in [" ", ".", "\n"]:
        check(f"modifier escape {raw} chot {end!r}",
              typed_end(raw, end) == want + end,
              f"got {typed_end(raw, end)!r}")

# 4. Neo khong doi: shop/pheej/happy/database/afuck + Viet co ban.
for raw, want in [("shop", "shop"), ("pheej", "phệ"), ("happy", "happy"),
                  ("database", "database"), ("afuck", "afuck"),
                  ("tieengs", "tiếng"), ("vieetj", "việt"),
                  ("dduowngf", "đường"), ("nguyeenx", "nguyễn")]:
    check(f"neo {raw}", typed_end(raw, " ") == want + " ",
          f"got {typed_end(raw, ' ')!r}")

# 5. Xoa-go lai quanh site escape.
sim = KeyboardSim()
sim.type("musse")
check("musse DEL", sim.backspace_key() == "mus", f"got {sim.display()!r}")
check("musse DEL go lai e", sim.press("e") == "muse",
      f"got {sim.display()!r}")
check("musse DEL go lai e space", sim.space() == "muse ",
      f"got {sim.display()!r}")
sim = KeyboardSim()
sim.type("musse")
sim.backspace_key(); sim.backspace_key()
check("musse DEL DEL", sim.display() == "mu", f"got {sim.display()!r}")
sim.type("sse")
check("musse DEL DEL go lai sse space", sim.space() == "muse ",
      f"got {sim.display()!r}")

sim = KeyboardSim()
sim.type("musses")
check("musses DEL", sim.backspace_key() == "muse",
      f"got {sim.display()!r}")
check("musses DEL space", sim.space() == "muse ",
      f"got {sim.display()!r}")
sim = KeyboardSim()
sim.type("mussely")
sim.backspace_key(); sim.backspace_key()
check("mussely DEL DEL", sim.display() == "muse",
      f"got {sim.display()!r}")
sim.type("s")
check("mussely DEL DEL go lai s space", sim.space() == "muses ",
      f"got {sim.display()!r}")

# 6. Bai dai tron Viet/Anh, dau cau + enter giua bai.
sim = KeyboardSim()
for tok in ["tieengs", "vieetj", "musse", "office", "pheej",
            "shop", "happy", "database", "afuck", "nosse"]:
    sim.type(tok)
    sim.space()
sim.type("liffe")
sim.punct(".")
sim.type("dduowngf")
sim.enter_committext()
want = "tiếng việt muse office phệ shop happy database afuck nose life.đường\n"
check("bai dai", sim.display() == want, f"got {sim.display()!r}")
sim = KeyboardSim()
for tok in ["musses", "mussed", "mussely", "musse2", "office",
            "coffees", "giraffes", "masses", "mussel", "lesser",
            "possession", "pierres", "terrres", "tieengs"]:
    sim.type(tok)
    sim.space()
want = ("muses mused musely muse2 office coffees giraffes "
        "masses mussel lesser possession pieres terres tiếng ")
check("bai dai hau to", sim.display() == want,
      f"got {sim.display()!r}")

# 7. Ma tran sinh: onset x nguyen am x marker x doi+e cam
# (+hau to bien to). Escape-can-thiet o stem (don-stem bi doc
# dau) -> commit = display don; don-stem da literal -> commit
# khoi phuc doi (= raw). Dem ca hai nhanh.
n_escape = n_restore = 0
for suffix in ["e", "es", "ed", "ely", "e2", "eful", "ement"]:
    for onset in ["", "b", "c", "ch", "d", "g", "h", "k", "l", "m",
                  "n", "ng", "nh", "p", "ph", "qu", "r", "s", "t",
                  "th", "tr", "v"]:
        for vowel in "aeiouy":
            for marker in "sfrxj":
                stem = onset + vowel + marker * 2 + "e"
                single = onset + vowel + marker + "e"
                raw = onset + vowel + marker * 2 + suffix
                disp = compose(raw)
                commit = compose_for_commit(raw)
                # v7.5 oracle hep ca+ss/ff+e (casse/caffe)
                # la escape du don-stem literal.
                if compose(single) != compose(stem) \
                        or marker in "xj" \
                        or raw in ("casse", "caffe"):
                    n_escape += 1
                    check(f"ma tran escape {raw}", commit == disp,
                          f"disp {disp!r} commit {commit!r}")
                elif compose(stem) == single:
                    n_restore += 1
                    check(f"ma tran restore {raw}", commit == raw,
                          f"disp {disp!r} commit {commit!r}")
print(f"ma tran: {n_escape} escape-can-thiet, {n_restore} restore-doi-that")
check("ma tran co ca hai nhanh", n_escape > 1000 and n_restore > 300)

# 8. Harness Kotlin that (engine mirror).
import os
import shutil
import subprocess
import tempfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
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
harness = ROOT / "tests/kotlin/MuseEscapeCommitV57Harness.kt"
engine_kt = (ROOT / "app/src/main/java/com/meowlish/"
             "stickerkeyboard/telex/TelexEngine.kt")
if harness.exists() and java and embeddable and stdlib:
    with tempfile.TemporaryDirectory() as tmp:
        out = pathlib.Path(tmp) / "classes"
        out.mkdir()
        proc = subprocess.run(
            [java, "-cp",
             ":".join(x for x in (embeddable, stdlib, trove,
                                  annotations) if x),
             "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
             "-no-stdlib", "-cp", stdlib, "-d", str(out),
             str(engine_kt), str(harness)],
            capture_output=True, text=True, timeout=600)
        check("bien dich harness Kotlin v5.7 muse",
              proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "MuseEscapeCommitV57HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness Kotlin v5.7 muse chay sach",
                  run.returncode == 0,
                  (run.stdout + run.stderr)[-2000:])
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"muse escape commit: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
