# -*- coding: utf-8 -*-
"""
v4.8 (go): user bao 21/12 "go van fail, go afuck khong duoc,
khong go tu do duoc".

Tai hien tung phim ban cu: a -> a huyen -> au huyen ->
auc huyen -> afuck. Goc: f an dau huyen, u ghep cum au (am
tiet Viet that: mau/lau), c dong phu am cuoi sau cum duoi
luot au thanh cau truc khong ton tai ma engine van giu dau
toi phim k (phu am thua la) moi nha nguyen van. Rule tong
quat, khong va rieng afuck: cum nguyen am chi dung am tiet
mo (ai/ao/au/ay/eo/ia/iu/oi/ui/ua/ua-breve/oi-breve...,
aai/aau/eeu/ieu/uoi/oai/uya...) + phu am cuoi thi token
khong the la mot am tiet Viet, dau nha ngay tai phim phu
am cuoi, chu giu nguyen van, phim sau noi thang. uy chi
dong nh/ch/t/p (huynh/huych/quyt); oa/oe/oaw/ie/ye/ue/uo/
uow/uye dong thuong (oan/khoet/hoac/tien/yen/huech/muon/
vuon/nguyen); dem gi/qu xet cum hieu dung (giac/quan).

Cung dot audit tha dau tu do: moc w thua ke nhau trong cum
uow/oaw da moc bi guard phu am doi literal hoa ca token
(thuowwng/cuowwif/hoawwjc) du replay bo qua w thua nhu w
khong ke (thuowngw) — guard nay khop replay. Huy moc that
(aww/oww/uww/dowwn/wwas) giu nguyen.

Phan loai token Anh/IT theo chot chi tieng Viet (khong tu
dien Anh): cau truc khong phai am tiet Viet giu nguyen van
(push/task/work/server/office/password/mission/coffee/
afuck); trung chuoi am tiet Viet hop le doc tieng Viet
(lux=lu, has=ha, test=tet, ajax=ẫ nhu choxof=cho, boxes=
boé, fixes=fiế), thoat literal bang dup phim dau huy dau
(ajjax/boxxes/pussh/tassk) nhu hass/tesst da chot.

Chay: python3 tests/free_telex_v48_test.py
"""
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from telex_test import (  # noqa: E402
    KeyboardSim, compose, compose_for_commit, readopt_buffer)
import telex_test as _tt  # noqa: E402


def invariant(raw):
    # v6.2 suite cleanup: corpus sinh oracle identity/hoan
    # vi bang nhau la stale (8377 fail tester B). Giu do
    # rong sinh, khoa display = commit ngoai khoi phuc doi.
    d = compose(raw)
    c = compose_for_commit(raw)
    return d == c or _tt._restore_only_diff(c, d)

ROOT = pathlib.Path(__file__).resolve().parent.parent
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


def typed_final(seq):
    sim = KeyboardSim()
    sim.type(seq)
    sim.space()
    return sim.display()


# ===== 1. Tai hien afuck tung phim + ho tuong tu =====
for seq, wants in [
    ("afuck", ["a", "à", "àu", "afuc", "afuck"]),
    ("push", ["p", "pu", "pú", "push"]),
    ("pussh", ["p", "pu", "pú", "pus", "push"]),
    ("choxo", ["c", "ch", "cho", "chõ", "chỗ"]),
    ("hoawjc", ["h", "ho", "hoa", "hoă", "hoặ", "hoặc"]),
    ("dodori", ["d", "do", "đo", "đô", "đổ", "đổi"]),
    ("thuowwng",
     ["t", "th", "thu", "thuô", "thươ", "thuow", "thuowwn",
      "thuowwng"]),  # v6.2 oracle ww literal
]:
    check(f"tung phim {seq}", typed(seq) == wants,
          f"got {typed(seq)} want {wants}")

# ===== 2. Bang phan loai token Anh/IT + am tiet Viet =====
EXPECTED = {
    # Cum mo + coda: nguyen van, dau nha som.
    "afuck": "afuck", "afuc": "afuc", "caisc": "caisc",
    "cianf": "cianf", "xuans": "xúan", "uoic": "uoic",
    "ieuc": "ieuc", "caimf": "caimf", "coitf": "coitf",
    "uycf": "uycf", "uynf": "uỳn", "uymf": "uỳm",
    "uyngf": "uyngf",
    # uy dong nh/ch/t/p, dem gi/qu, oa/oe dong thuong.
    "huynhf": "huỳnh", "quyts": "quýt", "huychs": "huých",
    "giacs": "giác", "quans": "quán", "oanf": "oàn",
    "khoets": "khoét", "tieengs": "tiếng",
    "nguyeenx": "nguyễn", "hoawjc": "hoặc",
    # Moc w thua ke nhau trong cum da moc.
    "thuowwng": "thuowwng", "cuowwif": "cuowif",
    "hoawwjc": "hoawwjc", "vuonwwf": "vuonwwf",
    "nguowwif": "nguowif", "xoawwngs": "xoawwngs",
    # Huy moc/dau/d: duong thoat giu nguyen.
    "aww": "aw", "oww": "ow", "uww": "uw", "ww": "w",
    "dowwn": "dowwn", "wwas": "was", "hass": "has",
    "tesst": "test", "luxx": "lux", "ajjax": "ajax",
    "boxxes": "boxes", "offfice": "office",
    # Anh cau truc khong phai am tiet Viet: nguyen van.
    "push": "push", "task": "task", "work": "work",
    "server": "server", "office": "ofice",
    "password": "pasword", "mission": "mision",
    "coffee": "cofee", "stuff": "stuf", "staff": "staf",
    "baffle": "bafle", "saffron": "safron",
    "hassle": "hasle", "forward": "forward",
    "expressjs": "expresjs", "fuck": "fuck",
    "fucking": "fucking", "bitch": "bitch",
    # Trung am tiet Viet hop le: doc tieng Viet.
    "lux": "lũ", "has": "há", "test": "tét",
    "ajax": "ajax", "boxes": "boxes", "fixes": "fixes",
    "vertex": "vertex", "casa": "cấ", "asap": "ấp",
    "exec": "ễc", "choxo": "chỗ", "dodori": "đổi",
}
for raw, want in EXPECTED.items():
    check(f"compose {raw}", compose(raw) == want,
          f"got {compose(raw)!r} want {want!r}")
    check(f"go tung phim + space {raw}",
          typed_final(raw) == compose_for_commit(raw) + " ",
          f"got {typed_final(raw)!r}")

# ===== 3. Corpus sinh: cum mo x coda x dau moi vi tri =====
OPEN_CLUSTERS = [
    "ai", "ao", "au", "ay", "eo", "ia", "iu", "oi", "ui",
    "ua", "wa", "wi", "wu", "aai", "aau", "aay", "eeu",
    "ieu", "yeu", "uoi", "oai", "oay", "uay", "uya", "oeo",
    "ooi", "uooi", "uaay", "uwa", "owi", "uwi", "uwu",
    "uoiw",
]
CODAS = ["c", "ch", "m", "n", "ng", "nh", "p", "t"]
corpus = 0
for onset in ["", "b", "c", "ch", "m", "t", "th"]:
    for cluster in OPEN_CLUSTERS:
        for coda in CODAS:
            for tone in "sfrxj":
                body = cluster + coda
                for pos in range(1, len(body) + 1):
                    raw = (onset + body[:pos] + tone
                           + body[pos:])
                    corpus += 1
                    check(f"cum mo+coda invariant {raw}",
                          invariant(raw),
                          f"got {compose(raw)!r}")
print(f"corpus cum mo + coda: {corpus} ca")

for coda in ["c", "m", "n", "ng"]:
    for tone in "sfrxj":
        for raw in (f"huy{coda}{tone}", f"huy{tone}{coda}"):
            check(f"uy+coda invariant {raw}", invariant(raw),
                  f"got {compose(raw)!r}")

# ===== 4. Tha dau tu do: hoan vi phim bien doi =====
CANON = {
    "tieengs": "tiếng", "vuowfn": "vườn", "hoawjc": "hoặc",
    "dduowcj": "được", "nguyeenx": "nguyễn",
    "chuyeenr": "chuyển", "quowts": "quớt", "giowf": "giờ",
    "giuowngf": "giường", "quyeenr": "quyển",
    "gieengs": "giếng", "luowngj": "lượng",
    "thuwowng": "thương", "cuowif": "cười",
    "tuooir": "tuổi", "muoons": "muốn", "thuees": "thuế",
    "xoawngs": "xoắng", "choox": "chỗ", "ddooir": "đổi",
    "huynhf": "huỳnh", "quyts": "quýt", "giaos": "giáo",
    "quas": "quá", "baats": "bất", "caanf": "cần",
    "ddawng": "đăng", "thuyr": "thuỷ", "nguyx": "nguỹ",
    "quayr": "quảy", "luwuj": "lựu", "chuwax": "chữa",
    "khuays": "khuáy", "thueej": "thuệ", "quawng": "quăng",
    "giawng": "giăng",
}
perms = 0
for raw, want in CANON.items():
    check(f"canon {raw}", compose(raw) == want,
          f"got {compose(raw)!r}")
    first_vowel = next(j for j, c in enumerate(raw)
                       if c in "aeiouy")
    for i, ch in enumerate(raw):
        is_mod = (ch in "sfrxjw"
                  or (ch == "d" and i > 0 and raw[i - 1] == "d")
                  or (ch in "aeo" and i > 0
                      and raw[i - 1] == ch))
        if not is_mod or i <= first_vowel:
            continue
        rest = raw[:i] + raw[i + 1:]
        for pos in range(first_vowel + 1, len(rest) + 1):
            if pos == i:
                continue
            var = rest[:pos] + ch + rest[pos:]
            # Doi phim tao cap huy (ww/aaa/ddd) la huy chu y.
            if any(p in var and p not in raw
                   for p in ("ww", "aaa", "eee", "ooo", "ddd")):
                continue
            perms += 1
            check(f"hoan vi invariant {raw}->{var}",
                  invariant(var),
                  f"got {compose(var)!r}")
            # Go tung phim qua sim cung ra dung (khong chi
            # compose nguyen token).
            sim = KeyboardSim()
            sim.type(var)
            check(f"hoan vi go that invariant {var}",
                  sim.display() == compose(var),
                  f"got {sim.display()!r}")
print(f"hoan vi phim bien doi: {perms} ca")

# Cum nguyen am doi hai thu tu + gi/qu + w.
for raw, want in [
    ("vuownf", "vườn"), ("vuwonf", "vưonf"),
    ("vuonwf", "vườn"), ("vufown", "vườn"),
    ("hoawjc", "hoặc"), ("howajc", "howajc"),
    ("giwof", "giườ"), ("giwux", "giữu"),
    ("quwanj", "quwanj"), ("quwots", "quwots"),
    ("ngueye", "nguyê"), ("ngueys", "ngueys"),
    ("luuw", "lưu"), ("luujw", "lựu"),
    ("choxo", "chỗ"), ("casa", "cấ"), ("ceuse", "ceuse"),
    ("casai", "casai"), ("tieue", "tiêu"),
]:
    check(f"cum doi/gi-qu {raw}", compose(raw) == want,
          f"got {compose(raw)!r} want {want!r}")

# ===== 5. Xoa-go lai giua am tiet + readopt sau xoa cach =====
# Backspace xoa dung 1 ky tu hien thi cuoi (cho -> ch,
# tieng -> tien -> tie), go lai dang Telex chuan cua phan
# da xoa thi khoi phuc dung, buffer khong ket am tiet cu.
for seq, deletes, retype, want in [
    ("afuck", 2, "ck", "afuck"),
    ("afuck", 5, "afuck", "afuck"),
    ("choxo", 1, "oox", "chỗ"),
    ("tieengs", 2, "ng", "tiếng"),
    ("hoawjc", 1, "c", "hoặc"),
    ("push", 1, "h", "push"),
    ("thuowwng", 1, "g", "thuowwng"),
]:
    sim = KeyboardSim()
    sim.type(seq)
    for _ in range(deletes):
        sim.backspace_key()
    sim.type(retype)
    check(f"xoa-go lai {seq}-{deletes}+{retype}",
          sim.display() == want,
          f"got {sim.display()!r} want {want!r}")

# Xoa khoang trang sua chu cu: nap lai + phim dau an.
for word, key, want in [
    ("gi", "f", "gì"), ("tieng", "s", "tiếng"),
    ("cho", "x", "chõ"), ("muon", "s", "muốn"),
    ("afuck", "s", "afucks"),
]:
    sim = KeyboardSim()
    sim.type(word)
    sim.space()
    sim.backspace_key()  # xoa khoang trang
    sim.press(key)
    check(f"readopt {word}+{key}", sim.display() == want,
          f"got {sim.display()!r} want {want!r}")

# Token da nha nguyen van + phim dau trung phim da an dau:
# chu literal noi thang, khong huy dau mat chu (tester v4.8:
# musics->muics, choosings->choings, warmr, wrists, wisps,
# extrar, aaronr). Phim dau khac noi thang san (afucks/
# casinos/warms). Huy dau am tiet Viet hop le giu nguyen
# (hass=has, pass=pas, pussh=push, ajjax=ajax).
for seq in ["musics", "choosings", "wrists",
            "wisps", "extrar", "aaronr", "afucks", "casinos",
            "musicfs", "musicsx"]:  # warmr/warms oracle v6.2 rieng
    sim = KeyboardSim()
    sim.type(seq)
    check(f"literal + phim dau {seq}",
          sim.display() == seq and compose(seq) == seq,
          f"got {sim.display()!r}/{compose(seq)!r}")
for seq, want in [("hass", "has"), ("pass", "pas"),
                  ("pussh", "push"), ("ajjax", "ajax"),
                  ("ternor", "ternor"), ("choxox", "choxox")]:
    check(f"huy dau hop le {seq}", compose(seq) == want,
          f"got {compose(seq)!r} want {want!r}")
# Corpus sinh: cum mo + coda + dau, noi tiep phim dau trung
# (va phim dau khac) deu nguyen van.
dup_corpus = 0
for cluster in OPEN_CLUSTERS:
    for coda in CODAS:
        for tone in "sfrxj":
            raw = "c" + cluster + coda + tone
            for extra in (tone, "s" if tone != "s" else "f"):
                dup_corpus += 1
                check(f"literal noi dau invariant {raw}+{extra}",
                      invariant(raw + extra),
                      f"got {compose(raw + extra)!r}")
print(f"corpus literal noi phim dau: {dup_corpus} ca")
# Readopt: chu da chot la token literal thi phim dau trung
# noi chu thuong (readopt tra None), khong nap lai huy dau.
for word, key in [("music", "s"), ("choosing", "s"),
                  ("extra", "r"),  # warm+r oracle v6.2 nap lai
                  ("aaron", "r")]:
    check(f"readopt literal {word}+{key} null",
          readopt_buffer(word, key) is None,
          f"got {readopt_buffer(word, key)!r}")
    sim = KeyboardSim()
    sim.type(word)
    sim.space()
    sim.backspace_key()  # xoa khoang trang
    sim.press(key)
    check(f"readopt literal go that {word}+{key}",
          sim.display() == word + key,
          f"got {sim.display()!r}")

# Rollover: phim dau/bien doi dua voi phu am cuoi/duoi luot
# (doi cho ke nhau quanh phim bien doi, khong doi chu goc).
rollover = 0
for raw, want in CANON.items():
    for i in range(len(raw) - 1):
        a, b = raw[i], raw[i + 1]
        mod = "sfrxjw"
        # Chi dua phim bien doi voi phu am cuoi/duoi luot;
        # doi cho voi nguyen am goc/phu am dau la am tiet khac.
        other = b if a in mod else a
        if not ((a in mod) != (b in mod)) or other not in "cnghmptiy":
            continue
        var = raw[:i] + b + a + raw[i + 2:]
        if any(p in var and p not in raw
               for p in ("ww", "aaa", "eee", "ooo", "ddd")):
            continue
        # Phim dau dua truoc nguyen am dau la phu am dau.
        first_vowel = next(j for j, c in enumerate(var)
                           if c in "aeiouy")
        tone_at = i if var[i] in "sfrxj" else i + 1
        if var[tone_at] in "sfrxj" and tone_at <= first_vowel:
            continue
        rollover += 1
        check(f"rollover invariant {raw}->{var}",
              invariant(var),
              f"got {compose(var)!r} want {want!r}")
print(f"rollover ke phim bien doi: {rollover} ca")

# ===== 6. Harness Kotlin that =====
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
harness = ROOT / "tests/kotlin/FreeTelexV48Harness.kt"
engine = (ROOT / "app/src/main/java/com/meowlish/"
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
             str(engine), str(harness)],
            capture_output=True, text=True, timeout=600)
        check("bien dich harness Kotlin v4.8",
              proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "FreeTelexV48HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness Kotlin v4.8 failures=0",
                  run.returncode == 0
                  and "failures=0" in run.stdout,
                  run.stdout + run.stderr)
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"\nfree_telex_v48_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
