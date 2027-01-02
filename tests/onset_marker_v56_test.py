#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""v5.6: phim dau lam onset khong thanh dau thanh nguyen am sau.

User bao v5.5: go s->h->o thanh "ho" co dau sac, them p thanh
"hop" co dau, them s moi ra shops. Tha dau tu do nhung khong tu
sua chu, khong dao thu tu: phim dau s/f/r/x/j dung truoc/trong
onset (sho, spa, snow, squa, csha, qsua, gsia, dsda) la chu
literal cua onset, khong phai dau thanh cua nguyen am phia sau.
v7.10: dau chi an khi bam sau nguyen am dich/coda (has, pheej,
hoawjc); marker truoc nguyen am (hso/phjee/sfa/qusa/gisa/ddsa)
la chu literal identity, khong pending/reorder.
Onset ngoai lai f/j khong nhan dau truoc nguyen am (fre/fresh/
from/jra identity tung phim), dau sau nguyen am van an
(fas=fa sac, jas=ja sac). Phan biet sa (s onset) vs has (s dau).
Mirror Kotlin: tests/kotlin/OnsetMarkerV56Harness.kt.
Chay: python3 tests/onset_marker_v56_test.py
"""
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


def check(name, cond, detail=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name, detail)


def expect_keys(seq, wants):
    kb = KeyboardSim()
    for i, ch in enumerate(seq):
        got = kb.press(ch)
        check(f"keys {seq[:i + 1]}", got == wants[i],
              f"want {wants[i]!r} got {got!r}")
    check(f"commit {seq}", compose_for_commit(seq) == wants[-1]
          or seq in ("office", "jazz"),
          f"got {compose_for_commit(seq)!r}")


def expect(raw, disp, commit=None):
    commit = disp if commit is None else commit
    check(f"compose {raw}", compose(raw) == disp,
          f"want {disp!r} got {compose(raw)!r}")
    check(f"commit {raw}", compose_for_commit(raw) == commit,
          f"want {commit!r} got {compose_for_commit(raw)!r}")
    kb = KeyboardSim()
    check(f"typed {raw}", kb.type(raw) == disp,
          f"want {disp!r} got {kb.display()!r}")
    check(f"typed+space {raw}", kb.space() == commit + " ",
          f"got {kb.display()!r}")


# 1. Ca user bao + token cung lop, kiem tung phim.
expect_keys("shop", ["s", "sh", "sho", "shop"])
expect_keys("shops", ["s", "sh", "sho", "shop", "shops"])
expect_keys("show", ["s", "sh", "sho", "show"])
expect_keys("shoes", ["s", "sh", "sho", "shoe", "shoes"])
expect_keys("ship", ["s", "sh", "shi", "ship"])
expect_keys("share", ["s", "sh", "sha", "shar", "share"])
expect_keys("spa", ["s", "sp", "spa"])
expect_keys("snow", ["s", "sn", "sno", "snow"])
expect_keys("stop", ["s", "st", "sto", "stop"])
expect_keys("smile", ["s", "sm", "smi", "smil", "smile"])
expect_keys("school", ["s", "sc", "sch", "scho", "schoo", "school"])
expect_keys("fly", ["f", "fl", "fly"])
expect_keys("fresh", ["f", "fr", "fre", "fres", "fresh"])
expect_keys("from", ["f", "fr", "fro", "from"])
expect_keys("frog", ["f", "fr", "fro", "frog"])
expect_keys("java", ["j", "ja", "jav", "java"])

# 2. Phan biet onset marker vs dau sau nguyen am.
expect_keys("sa", ["s", "sa"])
expect_keys("has", ["h", "ha", "há"])
expect_keys("saf", ["s", "sa", "sà"])
expect_keys("fas", ["f", "fa", "fá"])
expect_keys("jas", ["j", "ja", "já"])
expect_keys("xas", ["x", "xa", "xá"])
expect_keys("ras", ["r", "ra", "rá"])

# 3. Token neo cu: khong hoi quy.
expect_keys("happy", ["h", "ha", "hap", "happ", "happy"])
expect_keys("database",
            ["d", "da", "dat", "data", "datab", "databa",
             "databas", "database"])
expect_keys("pheej", ["p", "ph", "phe", "phê", "phệ"])
expect_keys("afuck", ["a", "à", "afu", "afuc", "afuck"])
expect_keys("push", ["p", "pu", "pú", "push"])
expect_keys("fish", ["f", "fi", "fí", "fish"])
expect_keys("office", ["o", "ò", "of", "offi", "offic", "office"])
expect("office", "office", "office")
expect_keys("horizon",
            ["h", "ho", "hỏ", "hori", "horiz", "horizo", "horizon"])

# 4. Am tiet Viet that: dau sau onset / trong nucleus / sau coda.
for raw, want in [
        ("hso", "hso"), ("cra", "cra"), ("phjee", "phjee"),  # v6.7 cum cr
        ("sfa", "sfa"), ("xja", "xja"), ("rjac", "rjac"),
        ("qusa", "qusa"), ("gisa", "gisa"), ("ddsa", "ddsa"),
        ("dasd", "dasd"), ("dads", "dads"),
        ("trsa", "trsa"), ("chsa", "chsa"), ("ngsa", "ngsa"),
        ("dodori", "dodori"), ("hoawjc", "hoặc"),
        ("tieengs", "tiếng"), ("vieetj", "việt"),
        ("nguyeenx", "nguyễn"), ("lux", "lũ"), ("test", "tét"),
        ("chaof", "chào"), ("camr", "cảm"), ("own", "ơn")]:
    expect(raw, want)

# 5. Rule tong quat: marker truoc onset + nguyen am (+coda)
#    identity tung phim, moi marker x onset x nguyen am x coda.
for marker in "sfrxj":
    for onset in "bcdghklmnp tv".replace(" ", ""):
        for vowel in "aeiouy":
            for coda in ("", "p", "t", "m", "n"):
                raw = marker + onset + vowel + coda
                check(f"onset-marker {raw}",
                      compose(raw) == raw
                      and compose_for_commit(raw) == raw,
                      f"got {compose(raw)!r}/"
                      f"{compose_for_commit(raw)!r}")
# Marker chen trong onset kep / truoc onset kep: identity.
for onset, vowel in [("ch", "a"), ("gh", "e"), ("kh", "o"),
                     ("ng", "a"), ("ngh", "e"), ("nh", "a"),
                     ("ph", "o"), ("th", "a"), ("tr", "a"),
                     ("qu", "a"), ("gi", "a")]:
    for marker in "sfrxj":
        raw = marker + onset + vowel
        check(f"marker-before-{raw}", compose(raw) == raw,
              f"got {compose(raw)!r}")
        for cut in range(1, len(onset)):
            if onset == "tr":
                # r vua la chu onset vua la phim dau hoi: tsra doc
                # ta hoi (cap thay dau sau onset t, nhu hsra),
                # trra doc tra hoi (dau sau onset tr); khong dao
                # thu tu, khoa rieng o duoi.
                continue
            raw = onset[:cut] + marker + onset[cut:] + vowel
            check(f"marker-in-onset {raw}", compose(raw) == raw,
                  f"got {compose(raw)!r}")
# Onset ngoai lai f/j + dau truoc nguyen am: identity.
for onset in "fj":
    for marker in "sfrxj":
        if marker == onset:
            continue
        for vowel in "aeiou":
            for coda in ("", "m", "p", "t"):
                raw = onset + marker + vowel + coda
                check(f"foreign-onset {raw}", compose(raw) == raw,
                      f"got {compose(raw)!r}")
# Ca dao thu tu cu the da thay o v5.5.
for raw in ("sho", "shop", "show", "spa", "snow", "stop", "fly",
            "squa", "qsua", "gsia", "csha", "dsda",
            "sdda", "sfho", "sni", "fli", "jra", "fra", "fsa",
            "shoz"):
    expect(raw, raw)
# Onset tr mo ho: r doc la dau hoi sau onset t/tr (tha dau tu do).
for raw, want in [("tsra", "tsra"), ("tfra", "tfra"), ("txra", "txra"),
                  ("tjra", "tjra"), ("trra", "trra"), ("hsra", "hsra")]:
    expect(raw, want)

# 6. Bai dai go nhanh: tron Anh literal + Viet that, chot bang
#    space tung token, lap lai do perf duong phim.
RAW_PARA = ("shop show shoes fish happy database push office "
            "horizon afuck pheej tieengs vieetj dodori hoawjc "
            "has sa fresh from fly spa snow stop ")
WANT_PARA = ("shop show shoes fish happy database push office "
             "horizon afuck phệ tiếng việt dodori hoặc "
             "há sa fresh from fly spa snow stop ")
kb = KeyboardSim()
for ch in RAW_PARA:
    if ch == " ":
        kb.space()
    else:
        kb.press(ch)
check("paragraph typed+space", kb.display() == WANT_PARA,
      f"got {kb.display()!r}")

start = time.perf_counter()
for _ in range(100):
    kb = KeyboardSim()
    for ch in RAW_PARA:
        if ch == " ":
            kb.space()
        else:
            kb.press(ch)
elapsed = time.perf_counter() - start
check("paragraph x100 final", kb.display() == WANT_PARA)
check("paragraph perf", elapsed < 5.0, f"{elapsed:.2f}s/100 para")
print(f"perf paragraph: {elapsed:.3f}s / 100 para "
      f"({len(RAW_PARA) * 100} phim)")

# Perf compose token dai (cache nguoi dung go lai prefix).
samples = []
for _ in range(21):
    t0 = time.perf_counter()
    for raw in ("shop", "shoes", "database", "horizon", "office",
                "nguyeenxlesson", "duowngsupport"):
        compose(raw)
        compose_for_commit(raw)
    samples.append((time.perf_counter() - t0) * 1000)
median_ms = statistics.median(samples)
check("compose perf median", median_ms < 50.0, f"{median_ms:.2f}ms")
print(f"perf compose 14 lenh median {median_ms:.3f}ms")

# 7. Version + mirror Kotlin source.
gradle = (ROOT / "app/build.gradle.kts").read_text()
check("versionCode 69", "versionCode = 69" in gradle)
check("versionName 7.13", 'versionName = "7.13"' in gradle)
engine = (ROOT / "app/src/main/java/com/meowlish/stickerkeyboard/"
          "telex/TelexEngine.kt").read_text()
check("kotlin onset-order rule", "toneAfterOnset" in engine)
check("kotlin v7.10 header", "v7.10" in engine)

# 8. Harness Kotlin that (chi bien dich engine + harness vao tmp,
#    khong build APK/release).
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
harness = ROOT / "tests/kotlin/OnsetMarkerV56Harness.kt"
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
        check("bien dich harness Kotlin v5.6",
              proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "OnsetMarkerV56HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness Kotlin v5.6 failures=0",
                  run.returncode == 0
                  and "failures=0" in run.stdout,
                  run.stdout + run.stderr)
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"\nonset_marker_v56_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
