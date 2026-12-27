#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Flicker display (user v5.6: "go thay van loan loan, tuy ket
qua ra dung, nhung qua trinh go thay chu loan loan").

Dinh nghia flicker do duoc tren tung phim (display tung tien to):
  - tone_loss: dang co chu dau thanh, phim tiep theo mat dau
    (tru z co y go dau);
  - modifier_loss: mat dau mu/moc/d;
  - jump>=2: do dai nhay >=2 sau 1 phim (chu bien mat hien lai);
  - shrink_bad: ngan di ma khong them dau (khong tinh aa->a mu,
    dd->d gach la modifier co y).
Truoc sua (compose thuan v5.6): corpus basic 108.432 duong,
6.120 duong co flicker (5,64%), tone_loss 2.609, modifier_loss
5.828, jump 5.851; canonical tone-cuoi 1.573/33.788 duong
(uwo: u moc -> uwo -> uo moc). Sau sua: corpus 0 flicker,
final display/commit khong doi (diff 0).
Token Anh/IT het duong Viet (push: pus=pu sac la final corpus,
push identity) flicker bat kha khang o ham thuan compose(prefix)
— chi het bang hysteresis o Service; test nay khoa final
display/commit cua chung khong doi, in so flicker con lai.
Chay: python3 tests/flicker_stable_display_test.py
"""
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile
import time

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from telex_test import (  # noqa: E402
    KeyboardSim, TONE_TABLE, compose, compose_for_commit)
import basic_syllable_corpus_v52_test as corpus  # noqa: E402

ROOT = pathlib.Path(__file__).resolve().parent.parent
TONED = {ch for tones in TONE_TABLE.values() for ch in tones[1:]}
BASE = {ch: base for base, tones in TONE_TABLE.items()
        for ch in tones}
MOD = set("ăâêôơưđ")

passed = failed = 0


def check(name, cond, extra=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name, extra)


def n_toned(s):
    return sum(c in TONED for c in s)


def n_mod(s):
    return sum(c in MOD or (c in TONED and BASE[c] in MOD)
               for c in s)


def flicker_cats(key, a, b):
    cats = []
    if key != "z":
        if n_toned(b) < n_toned(a):
            cats.append("tone_loss")
        if n_mod(b) < n_mod(a):
            cats.append("modifier_loss")
    if len(b) - len(a) >= 2:
        cats.append("jump>=2")
    if len(b) < len(a) and n_toned(b) + n_mod(b) \
            <= n_toned(a) + n_mod(a):
        cats.append("shrink_bad")
    return cats


def measure(raws):
    from collections import Counter
    cnt, paths = Counter(), Counter()
    for raw in raws:
        seen, prev = set(), ""
        for i, k in enumerate(raw):
            cur = compose(raw[:i + 1])
            for c in flicker_cats(k, prev, cur):
                cnt[c] += 1
                seen.add(c)
            prev = cur
        for c in seen:
            paths[c] += 1
        if seen:
            paths["ANY"] += 1
    return cnt, paths


def steps(raw):
    return [compose(raw[:i + 1]) for i in range(len(raw))]


# --- neo intermediate on dinh (truoc: un-render roi render lai) ---
for raw, want in {
        "usu": ["u", "ú", "úu"],
        "usuw": ["u", "ú", "úu", "ứu"],
        "uwo": ["u", "ư", "ưo"],
        "uwow": ["u", "ư", "ưo", "ươ"],
        "thuwowng": ["t", "th", "thu", "thư", "thưo", "thươ",
                     "thươn", "thương"],
        "dduwsow": ["d", "đ", "đu", "đư", "đứ", "đứo", "đướ"],
}.items():
    check(f"steps {raw}", steps(raw) == want, str(steps(raw)))
check("nguyeenxl on dinh", compose("nguyeenxl") == "nguyễnl")
check("nguyeenxle", compose("nguyeenxle") == "nguyễnle")
check("tieengl on dinh", compose("tieengl") == "tiêngl")
check("ddaangl on dinh", compose("ddaangl") == "đângl")
check("bieenl on dinh", compose("bieenl") == "biênl")
# commit/final cua prefix on dinh khong doi
check("commit usu", compose_for_commit("usu") == "usu")
check("commit uwo", compose_for_commit("uwo") == "uwo")
check("commit nguyeenxl",
      compose_for_commit("nguyeenxl") == "nguyeenxl")

# --- neo final oracle khong doi ---
for raw, disp, commit in [
        ("pheej", "phệ", "phệ"), ("shop", "shop", "shop"),
        ("happy", "happy", "happy"),
        ("database", "database", "database"),
        ("afuck", "afuck", "afuck"), ("push", "push", "push"),
        ("office", "ofice", "office"),
        ("horizon", "horizon", "horizon"),
        ("wish", "wish", "wish"), ("cook", "cook", "cook"),
        ("bandwidth", "bandwidth", "bandwidth"),
        ("reject", "reject", "reject"),
        ("params", "params", "params"),
        ("bluetooth", "bluetooth", "bluetooth"),
        ("tailwind", "tailwind", "tailwind"),
        ("config", "config", "config"),
        ("server", "server", "server"),
        ("support", "support", "support"),
        ("session", "sesion", "session"),
        ("mission", "mision", "mission"),
        ("coffee", "cofee", "coffee"),
        ("hassle", "hasle", "hassle"),
        ("address", "addres", "addres"),
        ("stuff", "stuf", "stuf"),
        ("nguyeenxlesson", "nguyễnleson", "nguyễnlesson"),
        ("duowngsupport", "dươngsupport", "dươngsupport"),
        ("dodori", "đổi", "đổi"), ("hoawjc", "hoặc", "hoặc"),
]:
    check(f"final {raw}",
          compose(raw) == disp
          and compose_for_commit(raw) == commit,
          f"{compose(raw)}/{compose_for_commit(raw)}")
# shop/happy/database identity tung phim
for raw in ("shop", "happy", "database"):
    check(f"identity tung phim {raw}",
          steps(raw) == [raw[:i + 1] for i in range(len(raw))],
          str(steps(raw)))
# sim: xoa 1 ky tu hien thi o trang thai on dinh + go lai
kb = KeyboardSim()
check("sim usu del retype",
      kb.type("usu") == "úu" and kb.backspace_key() == "ú"
      and kb.press("u") == "úu")
kb = KeyboardSim()
check("sim nguyeenxl del",
      kb.type("nguyeenxl") == "nguyễnl"
      and kb.backspace_key() == "nguyễn")

# --- bai dai Viet: flicker 0, final dung ---
viet = ("hoom nay tooi ddi lamf sowms truowngf howpj ddoongf "
        "nghieepj ddangw kys tieengs vieejt hojc sinh dduowcj "
        "huowngs daanx chuaanr bij baif taajp nguoiwf ddanf oong "
        "ddang ngooif uoongs nuowcs chuyeenr muownj sachs ddowif "
        "soongs thuwowngf ngayf muaf xuaan hoa nowr ddoongf "
        "ruoongj xanh").split()
cnt, paths = measure(viet)
check("bai dai Viet flicker 0", paths["ANY"] == 0,
      f"{dict(cnt)} {dict(paths)}")
check("bai dai Viet final",
      [compose_for_commit(t) for t in viet] ==
      "hôm nay tôi đi làm sớm trường hợp đồng nghiệp đăng ký "
      "tiếng việt học sinh được hướng dẫn chuẩn bị bài tập "
      "người đàn ông đang ngồi uống nước chuyển mượn sách đời "
      "sống thường ngày mùa xuân hoa nở đồng ruộng xanh".split())

# --- bai dai Anh/IT: final khong doi, flicker con lai in ra ---
eng = ("the database server support team will update the office "
       "network check the horizon dashboard push the mission "
       "coffee session address the business process happy "
       "customer feedback horizon freeze crazy stuff afuck "
       "hassle").split()
cnt, paths = measure(eng)
print(f"bai dai Anh/IT con flicker (bat kha khang ham thuan): "
      f"{dict(cnt)} paths={dict(paths)}/{len(eng)}")
for raw in eng:
    # doi marker cuoi token khong khoi phuc (oracle cu:
    # address/stuff/business/process commit don)
    if raw not in ("office", "mission", "coffee", "session",
                   "hassle", "address", "stuff", "business",
                   "process"):
        check(f"eng final {raw}", compose_for_commit(raw) == raw)

# --- corpus basic toan bo: flicker 0 + final khong doi ---
start = time.time()
n_syll = n_paths = 0
all_paths = []
final_bad = []
for expected, raws in corpus.syllables():
    n_syll += 1
    for raw in raws:
        n_paths += 1
        all_paths.append(raw)
        if compose(raw) != expected \
                or compose_for_commit(raw) != expected:
            if len(final_bad) < 10:
                final_bad.append((raw, expected, compose(raw)))
cnt, paths = measure(all_paths)
print(f"corpus basic: {n_syll} am tiet, {n_paths} duong, "
      f"flicker {dict(cnt)} paths {dict(paths)}, "
      f"final_bad {len(final_bad)}, {time.time() - start:.1f}s")
check("corpus flicker 0", paths["ANY"] == 0, str(dict(paths)))
check("corpus final khong doi", not final_bad, str(final_bad))

# --- harness Kotlin that (parity) neu co toolchain ---
harness = ROOT / "tests/kotlin/FlickerStableDisplayHarness.kt"
TOOLS = pathlib.Path("/tmp/maker-tools")
ANDROID_BUILD = pathlib.Path.home() / "workspace/.android-build"
GRADLE_LIB = ANDROID_BUILD / "gradle-8.7/lib"


def _jar(env_name, *candidates):
    env = os.environ.get(env_name)
    if env and pathlib.Path(env).exists():
        return env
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
engine = (ROOT / "app/src/main/java/com/meowlish/"
          "stickerkeyboard/telex/TelexEngine.kt")
if harness.exists() and java and embeddable and stdlib:
    with tempfile.TemporaryDirectory() as td:
        out = str(pathlib.Path(td) / "classes")
        pathlib.Path(out).mkdir()
        cp = ":".join(x for x in (embeddable, stdlib, trove,
                                  annotations) if x)
        r = subprocess.run(
            [java, "-cp", cp,
             "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
             "-no-stdlib", "-cp", stdlib, "-d", out,
             str(engine), str(harness)],
            capture_output=True, text=True, timeout=600)
        if r.returncode != 0:
            check("kotlin compile", False,
                  (r.stdout + r.stderr)[-2000:])
        else:
            r = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "FlickerStableDisplayHarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(r.stdout.strip())
            check("kotlin harness", r.returncode == 0,
                  r.stdout + r.stderr)
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"flicker stable display: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
