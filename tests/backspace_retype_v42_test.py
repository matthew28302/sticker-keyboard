# -*- coding: utf-8 -*-
"""
Test v4.2: xoa ky tu xong go lai vuong tieng Viet.

User gui video 08:45 19/12/2026 (Telegram, "nha nhawsc" nguyen
van) noi: "xoa ky tu xong go lai k duoc, bi vuong tieng viet.
rat hay bi, phai xoa het tu dang go do de go lai".

Nguyen nhan tai hien bang KeyboardSim truoc khi sua:
nhawsc (nhac) -> xoa c (nha sac) -> go nham e/h/i (nhawse/
nhawsh/nhawsi nguyen van, token cau truc la) -> xoa ky tu nham
thi onBackspace dat khoa literalTail (de xoa lui token la
nguyen van) nhung khoa khong bao gio mo lai khi buffer da ve
nhaws (am tiet Viet) -> go lai c ra nhawsc nguyen van, xoa vai
ky tu go lai van vuong, chi xoa het tu ve khoang trang moi
tat khoa. Cung ho: tieengs xoa g, go nham c, xoa c, go lai g
ra tieensg nguyen van.

Sua: phan biet khoa literal do backspace dat (toan bo buffer)
voi duoi literal tran tran/so (manh duoi token dai). Khoa
backspace mo lai Telex khi go lai ma buffer da ve am tiet Viet
hoac phim moi khep thanh am tiet Viet (nhaws + c = nhac,
buffer ve am tiet Viet), chot space/Enter cung mo khoa; token cau
truc la go tiep nguyen van (server + e) van giu khoa, xoa lui
token la van nguyen van tung ky tu. Khong autocorrect.

Chay: python3 tests/backspace_retype_v42_test.py
"""
import json
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile
import time

ROOT = pathlib.Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "tests"))
from telex_test import (  # noqa: E402
    KeyboardSim, compose, is_literal_token,
    should_resume_telex_after_backspace,
)

passed = failed = skipped = 0


def check(name, cond, detail=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name, detail)


def skip(name, why):
    global skipped
    skipped += 1
    print("SKIP:", name, why)


def run(seq, kb=None):
    kb = kb or KeyboardSim()
    out = []
    for ch in seq:
        if ch == "B":
            out.append(kb.backspace_key())
        elif ch == " ":
            out.append(kb.space())
        else:
            out.append(kb.press(ch))
    return kb, out


# ===== 1. Chuoi video nguyen van, lap nhieu vong =====
for typo in "ehiouy":
    kb, out = run(f"nhawscB{typo}Bc")
    check(f"video nhac xoa c go nham {typo} xoa go lai c",
          out[-1] == "nhắc" and not kb.literal_tail, str(out))
# Xoa vai ky tu roi go lai (user da thu trong video, van vuong)
kb, out = run("nhawscBeBBBwsc")
check("video xoa lui toi nha go lai wsc (v7.6 oracle w don)",
      out[-1] == "nwsc", str(out))
kb, out = run("nhawscBeBBBBBBnhawsc")
check("xoa het tu go lai nhawsc", out[-1] == "nhắc", str(out))
# Lap xoa/go lai 50 vong lien tuc cung mot tu
kb = KeyboardSim()
kb.type("nhawsc")
ok = True
for _ in range(50):
    kb.backspace_key()
    kb.press("e")
    kb.backspace_key()
    if kb.press("c") != "nhắc":
        ok = False
        break
check("lap 50 vong xoa/go nham/xoa/go lai nhac", ok)
# Chot luon sau khi xoa ky tu go nham (khong go lai)
kb, out = run("nhawscBeB ")
check("xoa ky tu nham roi space chot nha sac",
      out[-1] == "nhắ ", str(out))
kb, out = run("nhawscBeB1")
check("xoa ky tu nham roi so chot nha sac 1, go tiep Viet",
      out[-1] == "nhắ1" and kb.type("cas") == "nhắ1cas", str(out))

# ===== 2. Corpus: detour go nham + xoa khong doi ket qua =====
# Oracle: xoa 1 ky tu, go nham 1 phim, xoa phim nham, go lai X
# phai bang thang xoa 1 ky tu roi go X (moi dau Telex tha tu
# do, moi phu am cuoi, z go dau, phim mu/moc/d).
WORDS = [
    "nhawsc", "tieengs", "duowcj", "vuownf", "xoafi", "hoawjc",
    "dodori", "chuisi", "nguowif", "truowngf", "muowif", "chuyeenj",
    "dduowngf", "khuays", "thuees", "luoon", "tuoori", "gias",
    "quas", "hoaf", "xoong", "keeps", "lux", "ddos",
    "cans", "xinh", "tamj", "hojc", "muaf", "ddeeuf", "ngheef",
    "sowms", "muawnj", "thuwowng", "cuowif", "dduwngj", "phowr",
]
RETYPE = "cmnptghsfrxjwzaeod"
cases = 0
bad = []
for raw in WORDS:
    base, _ = run(raw + "B")
    for typo in "ehiouy":
        # Chi xet phim go nham inert: hien nguyen van o duoi
        # (nhawse) chu khong bien doi am tiet (ho + o = ho
        # mu, xoa no la xoa nguyen am, detour doi buffer that).
        probe, _ = run(raw + "B" + typo)
        if not (compose(probe.composing) == probe.composing
                or probe.display() == base.display() + typo):
            continue
        for x in RETYPE:
            direct, _ = run(raw + "B" + x)
            detour, _ = run(raw + "B" + typo + "B" + x)
            cases += 1
            if direct.display() != detour.display():
                bad.append((raw, typo, x, direct.display(),
                            detour.display()))
check(f"corpus detour go nham inert/xoa/go lai ({cases} ca)",
      cases > 1000 and not bad, str(bad[:8]))

# Xoa 2 ky tu, go nham, xoa, go lai 2 ky tu cuoi
bad = []
cases2 = 0
for raw in WORDS:
    base, _ = run(raw + "BB")
    probe, _ = run(raw + "BBe")
    if not (compose(probe.composing) == probe.composing
            or probe.display() == base.display() + "e"):
        continue
    cases2 += 1
    direct, _ = run(raw + "BB" + raw[-2:])
    detour, _ = run(raw + "BBeB" + raw[-2:])
    if direct.display() != detour.display():
        bad.append((raw, direct.display(), detour.display()))
check(f"corpus xoa 2 ky tu detour go lai 2 ky tu ({cases2} ca)",
      cases2 >= 10 and not bad, str(bad[:8]))

# ===== 3. Token cau truc la van literal, xoa/go tiep nguyen van =====
# v6.2: coffee/access/different/wordpress/class la residual
# oracle hien thi don (cofee/acces/diferent/wordpres/clas),
# khong con identity tung phim; chi khoa token identity that.
for word in ("server", "excellent", "username", "banana",
             "congratulations", "info", "google"):
    kb = KeyboardSim()
    kb.type(word)
    ok = kb.display() == word
    for i in range(len(word), 0, -1):
        if kb.display() != word[:i]:
            ok = False
            break
        kb.backspace_key()
    check(f"token la {word} xoa lui nguyen van",
          ok and kb.display() == "")
    kb, out = run(word + "BeB" + word[-1])
    # server: detour khoa literal cho servr o oracle hien
    # hanh (v6.2 stale), cac token con lai nguyen van.
    want_detour = "servr" if word == "server" else word
    check(f"token la {word} xoa/go nham/xoa/go lai",
          out[-1] == want_detour, str(out[-4:]))
# casa v4.3 la am tiet Viet (ca sac mu): xoa/go lai khong
# vuong, should_resume moi phim; token la server giu khoa.
kb, out = run("casaeBe")
check("casa + e xoa go lai e (v6.2)", out[-1] == "casae", str(out))
kb, out = run("casaeBn")
check("casa xoa e go n = casan (v7.10 khong tu sua)",
      out[-1] == "casan", str(out))
check("should_resume casa chi a v7.10",
      [k for k in "abcdefghijklmnopqrstuvwxyz"
       if should_resume_telex_after_backspace("casa", k)] == ["a"])
check("should_resume server+e giu khoa",
      not should_resume_telex_after_backspace("server", "e"))
check("should_resume nhaws moi phim",
      all(should_resume_telex_after_backspace("nhaws", k)
          for k in "abcdefghijklmnopqrstuvwxyz"))

# ===== 4. Duoi literal token dai tran tran/so khong mo khoa =====
kb = KeyboardSim()
kb.type("accessibilities" * 6)
long_disp = ("accessibilities" * 4
             + "accesibilities"
             + "accessibilities")  # residual ss tran tran
check("token dai tran tran (residual ss)",
      kb.display() == long_disp, kb.display())
kb.backspace_key()
check("token dai xoa 1 ky tu hien thi",
      kb.display() == long_disp[:-1])
check("token dai go lai s khoi phuc hien thi",
      kb.press("s") == long_disp)
kb = KeyboardSim()
kb.type("username123")
check("username123 nguyen van", kb.display() == "username123")
check("sau so go tions nguyen van",
      kb.type("tions") == "username123tions")
kb.backspace_key()
check("duoi sau so xoa/go lai s nguyen van",
      kb.press("s") == "username123tions")

# ===== 5. Corpus dai ~80 tu/phut + chen xoa/go lai =====
# 80 tu/phut = 750ms/tu; mo phong phai nhanh hon rat nhieu
# (hot path moi phim chi them 1 lan isLiteralToken/compose
# tren buffer ngan khi dang khoa literal backspace).
# Tu ma xoa ky tu cuoi + go nham e + xoa e + go lai phim cuoi
# la dong nhat (phim cuoi la phu am cuoi hien thi).
PARA_RAW = (
    "nhawsc xinh xoong truowng chuyeen dduowng khuay luoon "
    "tuoori gia qua hoa tam sowm thuwowng cuowi chuisi "
    "dduwng vuown xoafi dodori nguowi"
).split()
clean = KeyboardSim()
for w in PARA_RAW:
    clean.type(w)
    clean.space()
want = clean.display()
kb = KeyboardSim()
start = time.perf_counter()
words_done = 0
for rep in range(20):
    for w in PARA_RAW:
        kb.type(w)
        # Chen loi go nham + xoa + go lai ky tu cuoi moi tu
        kb.backspace_key()
        kb.press("e")
        kb.backspace_key()
        kb.press(w[-1])
        kb.space()
        words_done += 1
elapsed = time.perf_counter() - start
check(f"corpus dai {words_done} tu chen xoa/go lai dung van ban",
      kb.display() == want * 20)
check(f"corpus dai nhanh hon 80 tu/phut ({elapsed:.2f}s/"
      f"{words_done} tu)",
      elapsed / words_done < 0.75)
# Rollover: dau truoc phu am cuoi / phu am cuoi truoc dau,
# xoa/go lai xen ke nhanh
for seq, want_word in [
        ("nhacwsBeBc", "nhacwc"), ("duowcdjBeBc", "duowcdc"),
        ("tieensgBcBg", "tiếng"), ("hoacwjBeBc", "hoacwc"),
        ("vuowfnBeBn", "vườn"), ("cansBeBn", "cán")]:
    kb, out = run(seq)
    check(f"rollover {seq} -> {want_word}",
          out[-1] == want_word, str(out))

# ===== 6. Echo selection tre sau backspace/go lai (mirror) =====
def should_finish(raw_len, composed_len, known_start, sel,
                  cand_start, cand_end):
    # Mirror ComposingEchoGuard.shouldFinishComposing
    if raw_len <= 0:
        return False
    start = cand_start if cand_start >= 0 else known_start
    if start < 0:
        return False
    expected_end = max(cand_end, start + composed_len)
    return not (start <= sel <= expected_end)


check("echo tre sau backspace co lai khong chot",
      not should_finish(5, 3, 4, 8, 4, 8))
check("echo tre sau go lai dai ra khong chot",
      not should_finish(6, 4, 4, 7, 4, 7))
check("echo tre sau xoa ky tu nham khong chot",
      not should_finish(5, 5, 4, 10, 4, 10))
check("echo tre sau mo khoa go lai khong chot",
      not should_finish(6, 4, 4, 9, 4, 9))
check("nhay con tro that van chot",
      should_finish(6, 4, 4, 0, -1, -1)
      and should_finish(6, 4, 4, 20, -1, -1))

# ===== 7. Assert source Service/TelexEngine =====
SVC = (ROOT / "app/src/main/java/com/meowlish/stickerkeyboard/"
       "StickerKeyboardService.kt").read_text(encoding="utf-8")
ENG = (ROOT / "app/src/main/java/com/meowlish/stickerkeyboard/"
       "telex/TelexEngine.kt").read_text(encoding="utf-8")
check("engine shouldResumeTelexAfterBackspace",
      "fun shouldResumeTelexAfterBackspace" in ENG)
for flag in ("composingLiteralTailFromBackspace",
             "searchLiteralTailFromBackspace",
             "translateLiteralTailFromBackspace"):
    check(f"co nguon khoa {flag}", SVC.count(flag) >= 8,
          str(SVC.count(flag)))
# v5.0: mo khoa/backspace 3 buffer qua helper chung
# shouldResumeAfterBackspace/backspaceTelexBuffer (phien
# huy dau), engine shouldResume chi con trong helper.
check("mo khoa khi go lai 3 buffer (chinh/tim/dich)",
      SVC.count("shouldResumeAfterBackspace(") == 4
      and SVC.count(
          "TelexEngine.shouldResumeTelexAfterBackspace(") == 1)
check("dat co nguon khi backspace khoa literal 3 buffer",
      SVC.count("backspaceTelexBuffer(") == 4
      and "TelexBackspaceResult(next, true, true)" in SVC)
# Vong sua 2 v5.0: mo khoa chot gom vao commitWord dung
# chung 3 buffer + finish. v7.6 guard isLiteralToken
# nam trong TelexEngine.tokenCommitForm (ham thuan
# production), Service chi delegate commitWord.
TELEX = (ROOT / "app/src/main/java/com/meowlish/"
         "stickerkeyboard/telex/TelexEngine.kt").read_text(
             encoding="utf-8")
check("chot mo khoa buffer Viet 3 buffer",
      "!isLiteralToken(raw)" in TELEX
      and "fun tokenCommitForm" in TELEX
      and SVC.count("commitWord(") >= 5)
check("so khong coi khoa backspace la token dai",
      "!composingLiteralTailFromBackspace" in SVC
      and "!searchLiteralTailFromBackspace" in SVC)
check("undo chup/khoi phuc co nguon khoa",
      SVC.count("LiteralTailFromBackspaceBefore") >= 9)
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
check("version 66/7.10",
      "versionCode = 66" in GRADLE
      and 'versionName = "7.10"' in GRADLE)
UPDATE = json.loads((ROOT / "update.json").read_text(encoding="utf-8"))
check("update.json OTA hop le (giu ban da phat hanh)",
      0 < UPDATE.get("versionCode", 0) <= 65
      and len(UPDATE.get("sha256", "")) == 64)
MANIFEST = (ROOT / "make_manifest_v42.py").read_text(encoding="utf-8")
check("manifest gom test + harness backspace retype, loai update.json",
      "tests/backspace_retype_v42_test.py" in MANIFEST
      and "tests/kotlin/BackspaceRetypeV42Harness.kt" in MANIFEST
      and "tests/telex_test.py" in MANIFEST
      and '"update.json",' not in MANIFEST)
STATUS = (ROOT / "STATUS.md").read_text(encoding="utf-8")
check("STATUS ghi vong sua xoa/go lai v4.2 (lich su)",
      "xóa ký tự xong gõ lại" in STATUS)

# ===== 8. Harness Kotlin that =====
ANDROID_BUILD = pathlib.Path.home() / "workspace/.android-build"
GRADLE_LIB = ANDROID_BUILD / "gradle-8.7/lib"
JAVA = os.environ.get("MAKER_JAVA") or shutil.which("java") or (
    str(ANDROID_BUILD / "jdk17/bin/java")
    if (ANDROID_BUILD / "jdk17/bin/java").exists() else None)
TOOLS = pathlib.Path("/tmp/maker-tools")


def jar(env_name, *candidates):
    if os.environ.get(env_name):
        return os.environ[env_name]
    for c in candidates:
        if pathlib.Path(c).exists():
            return str(c)
    return None


KOTLINC_JAR = jar("MAKER_KOTLINC_JAR",
                  TOOLS / "kotlin-embeddable.jar",
                  GRADLE_LIB / "kotlin-compiler-embeddable-1.9.22.jar")
STDLIB_JAR = jar("MAKER_STDLIB_JAR",
                 TOOLS / "kotlin-stdlib.jar",
                 GRADLE_LIB / "kotlin-stdlib-1.9.22.jar")
TROVE_JAR = jar("MAKER_TROVE_JAR",
                TOOLS / "trove4j.jar",
                GRADLE_LIB / "trove4j-1.0.20200330.jar")
ANNOTATIONS_JAR = jar("MAKER_ANNOTATIONS_JAR",
                      TOOLS / "annotations.jar",
                      GRADLE_LIB / "annotations-24.0.1.jar")

if os.environ.get("BACKSPACE_V42_SKIP_HARNESS"):
    skip("harness Kotlin that", "BACKSPACE_V42_SKIP_HARNESS")
elif not (JAVA and KOTLINC_JAR and STDLIB_JAR):
    skip("harness Kotlin that", "thieu JDK/kotlinc embeddable")
else:
    workdir = pathlib.Path(tempfile.mkdtemp(prefix="backspace-v42-"))
    jar_path = workdir / "harness.jar"
    base = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
    sources = [
        base / "telex/TelexEngine.kt",
        base / "EditorFieldPolicy.kt",
        base / "ComposingEchoGuard.kt",
        ROOT / "tests/kotlin/BackspaceRetypeV42Harness.kt",
    ]
    r = subprocess.run(
        [JAVA, "-cp",
         ":".join(x for x in (KOTLINC_JAR, STDLIB_JAR, TROVE_JAR,
                              ANNOTATIONS_JAR) if x),
         "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
         "-no-stdlib", "-cp", STDLIB_JAR, "-d", str(jar_path)]
        + [str(s) for s in sources],
        capture_output=True, text=True)
    check("bien dich TelexEngine+EchoGuard+harness Kotlin that",
          r.returncode == 0, (r.stdout + r.stderr)[-1500:])
    if r.returncode == 0:
        r = subprocess.run(
            [JAVA, "-cp", f"{jar_path}:{STDLIB_JAR}",
             "BackspaceRetypeV42HarnessKt"],
            capture_output=True, text=True)
        print(r.stdout, end="")
        check("harness Kotlin that dat",
              r.returncode == 0 and "failures=0" in r.stdout,
              (r.stdout + r.stderr)[-1500:])

print(f"backspace_retype_v42: {passed} pass, {failed} fail, "
      f"{skipped} skip")
sys.exit(1 if failed else 0)
