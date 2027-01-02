#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""v6.7: phim dau la thanh vien cum onset la chu noi dung.

User bao may that "go bi sai. drama": go d-r-a hien "da hoi"
(r bi tai dien giai thanh dau hoi khi nguyen am toi), xoa go
lai moi ra drama. User chot rule nguyen van: "dau tha tu do,
nhung la go chu moi r tha dau. chu k phai lay chu cu de dung
lam dau" — tha dau tu do la go them phim dau moi o vi tri tu
do trong am tiet, khong lay chu da go thuoc onset/noi dung
dem dung lam dau, tru escape doi marker da chot
(musse/dessign).

Oracle v6.7 (template am vi, khong danh sach token):
- Cum onset hop le Viet/Anh/IT: obstruent + liquid
  (br/cr/dr/fr/gr/kr/pr/tr/vr/zr, bl/cl/dl/fl/gl/kl/pl/tl/
  vl/zl), s + obstruent + liquid (str/scr/spr/skr/spl...),
  digraph fricative/affricate + liquid (chr/shr/thr/phr/khr/
  ghr...), s + phu am (spa/sta/sha/sma...), squ, onset Viet
  ch/gh/gi/kh/ng/ngh/nh/ph/qu/th/tr. Phim dau nam trong cum
  (r o vi tri liquid, s dau cum) la chu literal: identity
  tung phim trung gian, commit va sau space.
- Segment cum ngoai lai la plain: dau/modifier go moi sau
  cum + nguyen am cung khong an (dras/draa/dree/draw/fras/
  blas identity), nhu stras/shas truoc day.
- Onset Viet that van doc Viet: tra/tras/traa=tra/tra sac/
  tra mu, cha/chas, pha/phas, gia/gias, qua/quas, nghe/nghes.
- Cum khong hop le (hr/sr/xr/mr/nr/lr, ng/nh/ngh + r,
  gi/qu + r, ds/phs/trs): phim dau sau onset van tha tu do
  (hra/sra/dsa/phsa/trsa/gira), dau sau nguyen am van an
  (dar/car/gar/trar). Danh doi oracle: duong phim dau ngay
  sau onset tao cum (cra/dra/gra/phra/thra) khong con doc
  dau hoi; corpus basic loai ho duong phim nay (106.644
  duong, 0 fail), muon dau hoi go sau nguyen am.
- Giu nguyen ho da chot: shop/pheej/keue/dessign+space=
  design/musse+space=muse/dajaaaaa/doajaaa/welcome/window/
  download/android/happy/database/afuck identity, cau dai
  65 ky tu v6.6 khong hoi quy o tang engine (token cum sau
  ngu canh dai + am tiet Viet cuoi cau dung tung phim).
Mirror Kotlin: tests/kotlin/OnsetClusterV67Harness.kt.
Chay: python3 tests/onset_cluster_v67_test.py
"""
import json
import os
import pathlib
import shutil
import statistics
import subprocess
import sys
import tempfile
import time

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from telex_test import KeyboardSim, compose, compose_for_commit  # noqa: E402

ROOT = pathlib.Path(__file__).resolve().parent.parent
passed = failed = 0
POOL = {}


def check(pool, name, cond, detail=""):
    global passed, failed
    ok, bad = POOL.get(pool, (0, 0))
    if cond:
        passed += 1
        POOL[pool] = (ok + 1, bad)
    else:
        failed += 1
        POOL[pool] = (ok, bad + 1)
        if bad < 12:
            print("FAIL:", pool, name, detail)


def identity_keys(pool, raw, space=True):
    kb = KeyboardSim()
    detail = ""
    for i, ch in enumerate(raw):
        got = kb.press(ch)
        if got != raw[:i + 1]:
            detail = f"phim {i + 1} {raw[:i + 1]!r}: {got!r}"
            break
    if not detail and compose(raw) != raw:
        detail = f"compose {compose(raw)!r} != {raw!r}"
    if not detail and compose_for_commit(raw) != raw:
        detail = f"commit {compose_for_commit(raw)!r} != {raw!r}"
    if not detail and space and kb.space() != raw + " ":
        detail = f"space {kb.display()!r} != {raw + ' '!r}"
    check(pool, raw, not detail, detail)


def expect(pool, raw, want, commit=None):
    commit = want if commit is None else commit
    kb = KeyboardSim()
    got = (kb.type(raw), compose(raw), compose_for_commit(raw))
    check(pool, raw, got == (want, want, commit),
          f"sim/compose/commit {got!r} != {(want, want, commit)!r}")
    check(pool, raw + " space", kb.space() == commit + " ",
          f"{kb.display()!r} != {commit + ' '!r}")


def expect_keys(pool, seq, wants):
    kb = KeyboardSim()
    for i, ch in enumerate(seq):
        got = kb.press(ch)
        check(pool, f"keys {seq[:i + 1]}", got == wants[i],
              f"want {wants[i]!r} got {got!r}")


# Template cum doc lap voi engine (khong import predicate).
OBSTRUENTS = "bcdfgkptvz"
LIQUIDS = "lr"
DIGRAPH_HEADS = ("ch", "sh", "th", "ph", "kh", "gh")
CLUSTERS = (
    [a + b for a in OBSTRUENTS for b in LIQUIDS]
    + ["s" + a + b for a in OBSTRUENTS for b in LIQUIDS]
    + [d + b for d in DIGRAPH_HEADS for b in LIQUIDS])
# tr la onset Viet that: modifier/implicit sau tr doc Viet,
# tach rieng o pool C; cum con lai plain identity moi dang.
FOREIGN_CLUSTERS = [c for c in CLUSTERS if c != "tr"]
NUCLEUS_FORMS = ["a", "e", "i", "o", "u", "y", "ai", "ao", "au",
                 "ay", "eo", "ia", "io", "iu", "oi", "ua", "ui",
                 "aa", "ee", "oo", "aw", "ow", "uw", "ie", "uo",
                 "ue", "ieu", "uoi"]

# A. Cum ngoai lai x moi dang nguyen am: identity tung phim.
for cluster in FOREIGN_CLUSTERS:
    for form in NUCLEUS_FORMS:
        identity_keys("A_cluster_x_nucleus", cluster + form)

# B. Phim dau moi moi vi tri quanh cum ngoai lai: plain.
for cluster in FOREIGN_CLUSTERS:
    for tone in "sfrxj":
        for vowel in "aeiou":
            # dau sau cum truoc nguyen am (drsa/phrsa)
            identity_keys("B_cluster_tone_vowel",
                          cluster + tone + vowel, space=False)
            # dau sau nguyen am (dras)
            identity_keys("B_cluster_vowel_tone",
                          cluster + vowel + tone, space=False)
            # dau truoc cum (sdra); tru cap thay dau r/x + fr
            # (rfra/xfra doc dau huyen/nga theo oracle cap thay
            # dau cu, token vo nghia, khong thuoc ho cum)
            if not (cluster == "fr" and tone in "rx"):
                identity_keys("B_tone_before_cluster",
                              tone + cluster + vowel, space=False)
    for vowel in "aeiou":
        for coda in ("m", "n", "ng", "p", "t", "c", "ch", "nh"):
            for tone in "sfrxj":
                identity_keys("B_cluster_coda_tone",
                              cluster + vowel + coda + tone,
                              space=False)
                identity_keys("B_cluster_tone_coda",
                              cluster + vowel + tone + coda[:1],
                              space=False)

# s + phu am (khong phai phim dau/w: sf/sx la dau sau onset s,
# sw la moc u, o pool D) va squ: identity.
for cons in "bcdfgklmnpqtvwxz":
    if cons in "fwx":
        continue
    for form in NUCLEUS_FORMS:
        identity_keys("B_s_consonant", "s" + cons + form)
for vowel in "aeiouy":
    identity_keys("B_squ", "squ" + vowel)

# C. Onset Viet that: ngang identity, dau sau nguyen am an,
# modifier an (tr/cha/pha/gia/qua/nghe...).
for onset, vowel in [("tr", "a"), ("ch", "a"), ("ph", "a"),
                     ("th", "a"), ("kh", "a"), ("nh", "a"),
                     ("ng", "a"), ("gh", "e"), ("ngh", "e"),
                     ("gi", "a"), ("qu", "a"), ("k", "e")]:
    identity_keys("C_viet_onset_plain", onset + vowel)
    expect("C_viet_onset_tone", onset + vowel + "s",
           compose(onset + vowel + "s"))
    check("C_viet_onset_tone", onset + vowel + "s toned",
          compose(onset + vowel + "s") != onset + vowel + "s",
          compose(onset + vowel + "s"))
for raw, want in [("tra", "tra"), ("tras", "trá"),
                  ("trar", "trả"), ("traa", "trâ"),
                  ("tree", "trê"), ("trie", "trie"),
                  ("cha", "cha"), ("chas", "chá"),
                  ("pha", "pha"), ("phas", "phá"),
                  ("tha", "tha"), ("thas", "thá"),
                  ("kha", "kha"), ("khas", "khá"),
                  ("nha", "nha"), ("nhas", "nhá"),
                  ("nga", "nga"), ("ngas", "ngá"),
                  ("ghe", "ghe"), ("ghes", "ghé"),
                  ("nghe", "nghe"), ("nghes", "nghé"),
                  ("gia", "gia"), ("gias", "giá"),
                  ("gie", "gie"), ("qua", "qua"),
                  ("quas", "quá"), ("que", "que")]:
    expect("C_viet_named", raw, want)

# D. Cum khong hop le: dau sau onset van tha tu do, dau sau
# nguyen am van an (danh doi chi o cum hop le).
for raw, want in [("hra", "hra"), ("sra", "sra"), ("xra", "xra"),
                  ("mra", "mra"), ("nra", "nra"), ("lra", "lra"),
                  ("ngra", "ngra"), ("nhra", "nhra"),
                  ("gira", "gira"), ("qura", "qura"),
                  ("hsa", "hsa"), ("hfa", "hfa"), ("hxa", "hxa"),
                  ("hja", "hja"), ("dsa", "dsa"), ("dfa", "dfa"),
                  ("dxa", "dxa"), ("dja", "dja"),
                  ("phsa", "phsa"), ("phja", "phja"),
                  ("trsa", "trsa"), ("chsa", "chsa"),
                  ("nhsa", "nhsa"), ("thsa", "thsa"),
                  ("khsa", "khsa"), ("ngsa", "ngsa"),
                  ("gisa", "gisa"), ("qusa", "qusa"),
                  ("ddsa", "ddsa"), ("ddra", "ddra"),
                  ("dar", "dả"), ("car", "cả"), ("gar", "gả"),
                  ("bar", "bả"), ("par", "pả"), ("phar", "phả"),
                  ("sfa", "sfa"), ("sxa", "sxa"), ("swa", "swa")]:
    expect("D_noncluster_free_tone", raw, want)

# E. Token Anh/IT named: identity tung phim.
for raw in ["drama", "drive", "dragon", "drop", "drug", "dry",
            "trend", "travel", "problem", "project", "group",
            "great", "price", "print", "frame", "front",
            "bring", "broken", "browser", "chrome", "three",
            "phrase", "crash", "prank", "street", "screen",
            "spring", "strong", "splash", "split", "squad",
            "square", "proton", "android", "happy", "database", "shop",
            "shoes", "fresh", "from", "frog", "fly", "java",
            "japan", "json", "nginx", "github", "docker",
            "kubernetes", "framework", "frontend", "backend",
            "Drama", "DRAMA", "Three", "Chrome", "Bring",
            "Drop", "Trend"]:
    identity_keys("E_named_identity", raw)
# Final/commit identity, flicker trung gian da chot o gate cu
# (phim dau go moi sau nguyen am an tam thoi roi escape).
for raw in ["traffic", "giraffe", "server", "safari",
            "firefox", "horizon", "push", "office",
            "welcome", "window", "download", "afuck"]:
    kb = KeyboardSim()
    kb.type(raw)
    check("E_final_identity", raw + " space",
          kb.space() == raw + " ", kb.display())

# F. Ho da chot giu nguyen.
expect_keys("F_kept", "pheej", ["p", "ph", "phe", "phê", "phệ"])
expect("F_kept", "pheej", "phệ")
expect("F_kept", "phjee", "phjee")
expect("F_kept", "keue", "keue")
expect("F_kept", "dodori", "dodori")
expect("F_kept", "hoawjc", "hoặc")
expect("F_kept", "tieengs", "tiếng")
expect("F_kept", "vieetj", "việt")
expect("F_kept", "nguyeenx", "nguyễn")
kb = KeyboardSim()
kb.type("dessign")
check("F_kept", "dessign+space=design",
      kb.space() == "design ", kb.display())
kb = KeyboardSim()
kb.type("musse")
check("F_kept", "musse+space=musse (v7.10 muse identity, khong can escape)",
      kb.space() == "musse ", kb.display())
expect_keys("F_kept", "dajaaaaa",
            ["d", "da", "dạ", "daja", "dạaa", "dạaaa", "dạaaaa",
             "dạaaaaa"])
expect_keys("F_kept", "doajaaa",
            ["d", "do", "doa", "doạ", "doaja", "doạaa", "doạaaa"])

# G. Xoa/go lai, space, cau dai, ngu canh >65 ky tu.
for raw in ["drama", "drive", "chrome", "three", "bring",
            "shop", "trend"]:
    kb = KeyboardSim()
    kb.type(raw)
    detail = ""
    for i in range(len(raw), 0, -1):
        if kb.backspace_key() != raw[:i - 1]:
            detail = f"DEL ve {raw[:i - 1]!r}: {kb.display()!r}"
            break
    if not detail and kb.type(raw) != raw:
        detail = f"go lai {kb.display()!r}"
    if not detail and kb.space() != raw + " ":
        detail = f"space {kb.display()!r}"
    check("G_delete_retype", raw, not detail, detail)
kb = KeyboardSim()
kb.type("drama")
kb.backspace_key()
kb.backspace_key()
check("G_delete_retype", "drama DEL DEL ma",
      kb.type("ma") == "drama", kb.display())
kb = KeyboardSim()
kb.type("dra")
kb.backspace_key()
check("G_delete_retype", "dra DEL ive=drive",
      kb.type("ive") == "drive", kb.display())

RAW_SENT = ("drama drive trend chrome three bring shop pheej "
            "keue dessign musse welcome window download "
            "android happy database afuck ")
WANT_SENT = ("drama drive trend chrome three bring shop phệ "
             "keue design musse welcome window download "
             "android happy database afuck ")
for reps in (1, 4, 20):
    kb = KeyboardSim()
    lat = []
    for ch in RAW_SENT * reps:
        t0 = time.perf_counter()
        kb.space() if ch == " " else kb.press(ch)
        lat.append((time.perf_counter() - t0) * 1000)
    lat.sort()
    check("G_long_sentence", f"x{reps} {len(RAW_SENT) * reps} phim",
          kb.display() == WANT_SENT * reps,
          kb.display()[:100])
    print(f"perf sim sentence x{reps}: {len(RAW_SENT) * reps} phim "
          f"p50 {lat[len(lat) // 2]:.3f}ms "
          f"p95 {lat[int(len(lat) * 0.95)]:.3f}ms "
          f"max {lat[-1]:.3f}ms")
# Ngu canh dai >65 ky tu roi token cum + am tiet Viet o cuoi:
# tung phim sau moc 65 dung, khong mat chu (tang engine).
prefix = ("shop drama trend chrome bring three welcome "
          "window download android happy database ")
kb = KeyboardSim()
for ch in prefix:
    kb.space() if ch == " " else kb.press(ch)
check("G_long_context", "prefix >65",
      len(prefix) > 65 and kb.display() == prefix,
      f"{len(prefix)} {kb.display()!r}")
for ch in "drama":
    kb.press(ch)
check("G_long_context", "drama sau 65",
      kb.display() == prefix + "drama", kb.display())
kb.space()
for ch in "pheej":
    kb.press(ch)
check("G_long_context", "pheej cuoi cau dai",
      kb.display() == prefix + "drama phệ", kb.display())
identity_keys("G_long_token", "drama" * 30, space=False)
identity_keys("G_long_token", "chrome" * 20, space=False)

# H. Version + update.json khong dung + mirror Kotlin source.
gradle = (ROOT / "app/build.gradle.kts").read_text()
check("H_version", "versionCode 69", "versionCode = 69" in gradle)
check("H_version", "versionName 7.12",
      'versionName = "7.13"' in gradle)
update = json.loads((ROOT / "update.json").read_text())
check("H_version", "update.json van 7.11/67 (OTA parent lam)",
      update.get("versionName") == "7.11"
      and update.get("versionCode") == 67, str(update)[:120])
engine = (ROOT / "app/src/main/java/com/meowlish/stickerkeyboard/"
          "telex/TelexEngine.kt").read_text()
check("H_version", "kotlin v7.10 toneAfterOnset",
      "toneAfterOnset" in engine and "v7.10" in engine)

# I. Harness Kotlin that (bien dich engine + harness vao tmp).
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


java = os.environ.get("MAKER_JAVA") or shutil.which("java") or (
    str(ANDROID_BUILD / "jdk17/bin/java")
    if (ANDROID_BUILD / "jdk17/bin/java").exists() else None)
embeddable = _jar("MAKER_KOTLINC_JAR",
                  TOOLS / "kotlin-embeddable.jar",
                  GRADLE_LIB / "kotlin-compiler-embeddable-1.9.22.jar")
stdlib = _jar("MAKER_STDLIB_JAR", TOOLS / "kotlin-stdlib.jar",
              GRADLE_LIB / "kotlin-stdlib-1.9.22.jar")
trove = _jar("MAKER_TROVE_JAR", TOOLS / "trove4j.jar",
             GRADLE_LIB / "trove4j-1.0.20200330.jar")
annotations = _jar("MAKER_ANNOTATIONS_JAR",
                   TOOLS / "annotations.jar",
                   GRADLE_LIB / "annotations-24.0.1.jar")
harness = ROOT / "tests/kotlin/OnsetClusterV67Harness.kt"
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
        check("I_kotlin", "bien dich harness Kotlin v6.7",
              proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "OnsetClusterV67HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("I_kotlin", "harness Kotlin v6.7 failures=0",
                  run.returncode == 0
                  and "failures=0" in run.stdout,
                  run.stdout + run.stderr)
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

for pool in sorted(POOL):
    ok, bad = POOL[pool]
    print(f"{pool}: pass {ok} fail {bad}")
print(f"\nonset_cluster_v67_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
