#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Meowlish Keyboard v4.3: rule tong quat tha dau tu do.

User bao 19/12/2026: "co van de, chua goi la tha dau tu do.
vi du chu cho. khi go nhanh, cho -> go them o von se thanh
cho. nhung nay lai thanh choxo." Va nhan manh: nhieu truong
hop tuong tu, sua theo RULE TONG QUAT am tiet tieng Viet,
khong va rieng chu cho.

Rule v4.3: phim bien doi den muon/xen ke (dau thanh, gap doi
mu a/e/o, moc w, d thu hai cua d) van ghep vao cung am tiet
neu cum ket qua la cum nguyen am Viet hop le, ke ca am tiet
mo. choxo = cho, casa = ca, casai = cai, ceuse = ceu,
tieue = tieu, ngueyens = nguyens, luuwj = luu. Literal muon
giu thi dup phim dau (cassa = casa, choxxo = choxo); keo dai
(casaa, choxoo, cheese) va literal cau truc (case, cafe,
server, coffee, manage) giu nguyen; chi tieng Viet
(lux = lu, test = tet); khong autocorrect.

Corpus sinh he thong tu cau truc am tiet Viet (khong chi vi
du tay): onset x cum nguyen am don/doi/ba + duoi luot x phu
am cuoi tuong thich x dau thanh; oracle canonical, di chuyen
tung phim bien doi toi moi vi tri sau nguyen am dau, hai phim
bien doi cung lech vi tri (mau ch/dd), backspace/z/thay dau/
huy dau tren dang hoan vi, detour go nham q + xoa + go tiep,
rollover ~80 tu/phut. Harness Kotlin that tu sinh hoan vi
trong Kotlin cho representative canonical syllables.
"""
import itertools
import json
import pathlib
import subprocess
import sys
import tempfile
import time

ROOT = pathlib.Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "tests"))
from telex_test import (  # noqa: E402
    KeyboardSim, backspace, compose, compose_for_commit,
    is_clean_syllable, is_literal_token, remove_tone,
)

passed = failed = 0
fail_names = []


def check(name, cond, extra=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        if len(fail_names) < 40:
            fail_names.append(f"{name} {extra}")
        print(f"FAIL {name} {extra}")


def typed(raw):
    kb = KeyboardSim()
    kb.type(raw)
    return kb.display()


# ===== 1. Ca cot loi user bao + ho tuong tu =====
CORE = {
    # cho + o = cho (chuoi phim choxo), moi thu tu phim bien doi
    "choxo": "chỗ", "choox": "chỗ",
    "choxos": "chố", "choxox": "chôx", "choxof": "chồ",
    "choxor": "chổ", "choxoj": "chộ",
    # am tiet mo dau truoc gap doi mu (truoc v4.3 literal)
    "casa": "cấ", "sara": "sẩ", "tese": "tế", "coso": "cố",
    "gafa": "gầ", "cafa": "cầ",
    # dau truoc duoi luot / cum aai, eeo
    "casai": "cấi", "caais": "cấi", "caasi": "cấi",
    "teseo": "tếo", "ceeos": "cếo", "ceeso": "cếo",
    # gap doi mu den muon sau duoi luot
    "ceuse": "cếu", "ceues": "cếu", "tieue": "tiêu",
    "tieues": "tiếu", "yeue": "yêu", "cuaya": "cuây",
    "quoio": "quôi",
    # gap doi mu sau phu am cuoi/dau, cum doi/ba
    "tiene": "tiên", "tieneg": "tiêng", "tiengse": "tiếng",
    "muono": "muôn", "muonos": "muốn", "nguyene": "nguyên",
    "nguyenes": "nguyến", "nguyense": "nguyến",
    # moc w den muon
    "luuw": "lưu", "luuwj": "lựu", "luujw": "lựu",
    "louw": "lơu", "cuouw": "cươu", "bousw": "bớu",
    # duoi luot y cua uye lech thu tu
    "ngueye": "nguyê", "ngueyen": "nguyên",
    "ngueyens": "nguyến", "ngueys": "nguyế",
    "ngueyn": "nguyên", "nguefy": "nguyề",
    "chuesyen": "chuyến",
    # hai phim bien doi cung lech / rollover
    "danagsd": "đấng", "danadgs": "đấng", "deusde": "đếu",
    "dueydengs": "đuyếng", "chosuw": "chớu",
    "doudws": "đớu", "dodori": "đổi", "duowcdj": "được",
    # w dap som sau dem gi/qu, gan vao nguyen am nhan sau
    # (tester doc lap bat: giwof=gio, khong phai giuo)
    "giwof": "giờ", "giwux": "giữ", "giwo": "giơ",
    "quwanj": "quặn", "quwots": "quớt", "quwa": "quă",
    "giwu": "giư", "giwuf": "giừ", "quwu": "quư",
    "giwa": "giă", "giwan": "giăn", "giwfo": "giờ",
    "giwon": "giơn", "giwong": "giơng", "giwua": "giưa",
    "quwua": "quưa", "giwoi": "giơi", "quwoi": "quơi",
    "doxod": "đỗ", "hoawjc": "hoặc", "hoajwc": "hoặc",
    "howajc": "hoặc", "caoa": "câo",
}
for raw, want in CORE.items():
    check(f"core {raw}={want}", compose(raw) == want,
          f"got {compose(raw)}")
    check(f"core typed {raw}={want}", typed(raw) == want,
          f"got {typed(raw)}")

# Tung buoc go nhanh: cho -> cho, them o thanh cho
kb = KeyboardSim()
steps = [kb.press(ch) for ch in "choxo"]
check("tung buoc choxo", steps == ["c", "ch", "cho", "chõ", "chỗ"],
      str(steps))
kb = KeyboardSim()
steps = [kb.press(ch) for ch in "casa"]
check("tung buoc casa", steps == ["c", "ca", "cá", "cấ"], str(steps))
check("z choxo go dau", typed("choxoz") == "chô", typed("choxoz"))
check("z casa go dau", remove_tone("casa") == "caa")
check("backspace choxo", compose(backspace("choxo")) == "ch",
      compose(backspace("choxo")))

# ===== 2. Khong autocorrect, chi tieng Viet, escape, keo dai =====
LITERAL = ["case", "cafe", "cesi", "cosu", "info", "manage",
           "casual", "banana", "canada", "server", "coffee",
           "access", "class", "java", "resume", "refuse",
           "europe",
           "royal", "different", "username"]
for w in LITERAL:
    check(f"literal {w}", typed(w) == w, typed(w))
# v5.0: luffy composing hien lufy (duoi y sau ff chua
# chung minh luc go), chot commit luffy nhu cu. Vong 2:
# rr+y cung vay (carry/hurry/larry composing cary/hury/
# lary de arryck khong hien arry roi xoa), commit giu doi.
check("literal luffy composing/commit",
      typed("luffy") == "lufy"
      and compose_for_commit("luffy") == "luffy",
      typed("luffy"))
for _w, _single in [("carry", "cary"), ("hurry", "hury"),
                    ("larry", "lary")]:
    check(f"literal {_w} composing/commit",
          typed(_w) == _single
          and compose_for_commit(_w) == _w,
          typed(_w))
VIET_ONLY = {"lux": "lũ", "test": "tét", "reset": "rết",
             "saran": "sẩn", "asap": "ấp", "exec": "ễc",
             "there": "thể", "these": "thế", "here": "hể"}
for raw, want in VIET_ONLY.items():
    check(f"chi tieng Viet {raw}={want}", typed(raw) == want,
          typed(raw))
ESCAPE = {"hass": "has", "tesst": "test", "luxx": "lux",
          "beeef": "beef", "dowwn": "down", "dddos": "ddos",
          "cassa": "casa", "choxxo": "choxo", "sarra": "sara",
          "cassai": "casai", "cassan": "casan",
          "choxxoi": "choxoi", "choxxou": "choxou",
          "quossa": "quosa"}
for raw, want in ESCAPE.items():
    check(f"escape {raw}={want}", typed(raw) == want, typed(raw))
ELONG = {"casaa": "cáaa", "choxoo": "chõoo", "cheese": "chếe",
         "caasa": "cấa", "chusii": "chúii", "goose": "gốe",
         "choose": "chốe", "loose": "lốe"}
for raw, want in ELONG.items():
    check(f"keo dai {raw}={want}", typed(raw) == want, typed(raw))
check("casa khong literal token", not is_literal_token("casa"))
check("choxo khong literal token", not is_literal_token("choxo"))
check("case literal token", is_literal_token("case"))
check("clean nhaws/ceuse/ngueyens",
      all(is_clean_syllable(w)
          for w in ("nhaws", "ceuse", "ngueyens", "luuwj",
                    "hoawjc")))
check("khong clean coffe/serve/acces/aaa",
      not any(is_clean_syllable(w)
              for w in ("coffe", "serve", "acces", "aaa")))

# ===== 3. Corpus sinh he thong: mot phim bien doi moi vi tri =====
ONSETS = ["", "b", "c", "ch", "d", "dd", "g", "gh", "h", "k",
          "kh", "l", "m", "n", "ng", "ngh", "nh", "p", "ph",
          "r", "s", "t", "th", "tr", "v", "x"]
# (cum tho canonical, co duoc phu am cuoi khong)
CLUSTERS = [
    ("a", True), ("aa", True), ("aw", True), ("e", True),
    ("ee", True), ("i", True), ("o", True), ("oo", True),
    ("ow", True), ("u", True), ("uw", True), ("y", True),
    ("ai", False), ("aai", False), ("ao", False),
    ("au", False), ("aau", False), ("ay", False),
    ("aay", False), ("eo", False), ("eeo", False),
    ("eeu", False), ("ia", False), ("ie", True),
    ("iee", True), ("iu", False), ("oa", True),
    ("oaw", True), ("oe", True), ("oi", False),
    ("ooi", False), ("owi", False), ("ua", False),
    ("uwa", True), ("ue", True), ("uee", True),
    ("ui", False), ("uwi", False), ("uo", True),
    ("uoo", True), ("uow", True), ("uy", True),
    ("ye", True), ("yee", True), ("ieu", False),
    ("ieeu", False), ("yeu", False), ("yeeu", False),
    ("oai", False), ("oay", False), ("uay", False),
    ("uaay", False), ("uya", False), ("uye", True),
    ("uyee", True), ("oeo", False), ("uoi", False),
    ("uooi", False), ("uoiw", False), ("uowu", False),
    ("owu", False), ("uwu", False), ("uau", False),
    ("oau", False),
]
CODAS = ["c", "ch", "m", "n", "ng", "nh", "p", "t"]
TONES = ["", "s", "f", "r", "x", "j"]
VOWELS = set("aeiouy")


def canonical_cases():
    cases = []
    for onset in ONSETS:
        for cluster, coda_ok in CLUSTERS:
            # g+i.../q+u... la dem gi/qu, ca rieng ben duoi;
            # g+ieu doc duoc gi+eu nen oracle canonical mo ho.
            if onset == "g" and cluster.startswith("i"):
                continue
            if onset == "q" and cluster.startswith("u"):
                continue
            # gi/qu dem rieng ben duoi; tranh onset+cum trung
            # chu cai dau gay mo ho (c + aai van hop le).
            codas = [""] + (CODAS if coda_ok else [])
            for coda in codas:
                # loc to hop phu am cuoi vo nghia ro rang
                if coda in ("ch", "nh") and cluster[-1] not in "aei":
                    continue
                if coda in ("c", "p", "t") and cluster.endswith("y"):
                    continue
                for tone in TONES:
                    if coda in ("c", "p", "t") and tone in ("f", "r", "x"):
                        continue
                    raw = onset + cluster + coda + tone
                    cases.append(raw)
    for onset, cluster in [("gi", "a"), ("gi", "aa"), ("gi", "e"),
                           ("gi", "ee"), ("gi", "o"), ("gi", "oo"),
                           ("gi", "u"), ("qu", "a"),
                           ("qu", "aa"), ("qu", "e"), ("qu", "ee"),
                           ("qu", "o"), ("qu", "oo"), ("qu", "y"),
                           ("qu", "ye"), ("qu", "yee")]:
        for coda in ["", "n", "ng", "m", "t", "c"]:
            for tone in TONES:
                cases.append(onset + cluster + coda + tone)
    # chi giu canonical sach mot am tiet
    return [r for r in cases if is_clean_syllable(r)]


def modifier_indices(raw):
    """Chi so phim bien doi: dau thanh, w, chu gap doi thu hai,
    d thu hai cua dd."""
    idx = []
    first_vowel = next((i for i, ch in enumerate(raw)
                        if ch in VOWELS), None)
    if first_vowel is None:
        return idx, None
    for i, ch in enumerate(raw):
        if i > first_vowel and ch in "sfrxj":
            idx.append(i)
        elif ch == "w" and i > 0:
            idx.append(i)
        elif i > first_vowel and ch in "aeo" and raw[i - 1] == ch:
            idx.append(i)
    if raw.startswith("dd"):
        idx.append(1)
    return sorted(set(idx)), first_vowel


def moved(raw, i, j):
    """Di chuyen phim tai i toi vi tri j (j sau nguyen am dau)."""
    ch = raw[i]
    rest = raw[:i] + raw[i + 1:]
    return rest[:j] + ch + rest[j:]


CANON = canonical_cases()
perm_total = perm_fail = 0
perm_examples = []
for raw in CANON:
    want = compose(raw)
    idxs, fv = modifier_indices(raw)
    for i in idxs:
        for j in range(fv + 1, len(raw)):
            if j == i:
                continue
            variant = moved(raw, i, j)
            if variant == raw:
                continue
            perm_total += 1
            got = compose(variant)
            if got != want:
                perm_fail += 1
                if len(perm_examples) < 20:
                    perm_examples.append(
                        f"{raw}->{variant} want {want} got {got}")
check(f"corpus sinh he thong 1 phim bien doi "
      f"({len(CANON)} canonical, {perm_total} hoan vi)",
      perm_fail == 0, "; ".join(perm_examples))
print(f"canonical={len(CANON)} perms={perm_total} "
      f"perm_fail={perm_fail}")

# ===== 3b. Corpus gi/qu + cum moc: w dap som sau dem =====
# Tester doc lap bat lop nay: w ngay sau i/u dem bi gan vao
# dem thay vi nguyen am nhan sau (giwof ra giuo thay vi gio).
# Sinh he thong gi/qu x cum moc x phu am cuoi x dau, dời w ve
# ngay sau dem, dau som moi vi tri, hai phim w+dau cung lech.
giqw_total = giqw_fail = giqw_canon = 0
giqw_examples = []
for _onset in ("gi", "qu"):
    for _cluster in ("aw", "ow", "uw", "owi", "uwi", "uwa",
                     "uow", "uowu", "owu", "uwu", "oaw"):
        for _coda in ("", "n", "ng", "m", "t", "c", "p",
                      "ch", "nh"):
            for _tone in ("", "s", "f", "r", "x", "j"):
                _raw = _onset + _cluster + _coda + _tone
                if not is_clean_syllable(_raw):
                    continue
                giqw_canon += 1
                _want = compose(_raw)
                _wi = _raw.index("w")
                _variants = {_raw[:2] + "w" + _raw[2:_wi]
                             + _raw[_wi + 1:]}
                if _tone:
                    _variants.add(_raw[:2] + "w" + _tone
                                  + _raw[2:_wi]
                                  + _raw[_wi + 1:-1])
                    _variants.add(_raw[:2] + _tone + "w"
                                  + _raw[2:_wi]
                                  + _raw[_wi + 1:-1])
                    for _pos in range(3, len(_raw)):
                        _variants.add(_raw[:_pos] + _tone
                                      + _raw[_pos:-1])
                for _v in _variants:
                    giqw_total += 1
                    if compose(_v) != _want:
                        giqw_fail += 1
                        if len(giqw_examples) < 20:
                            giqw_examples.append(
                                f"{_raw}->{_v} want {_want} "
                                f"got {compose(_v)}")
check(f"corpus gi/qu w som ({giqw_canon} canonical, "
      f"{giqw_total} hoan vi)", giqw_fail == 0,
      "; ".join(giqw_examples))
print(f"gi/qu-w canonical={giqw_canon} total={giqw_total} "
      f"fail={giqw_fail}")

# ===== 4. Hai phim bien doi cung lech vi tri (mau ch/dd) =====
two_total = two_fail = 0
two_examples = []
sample = [r for r in CANON if r.startswith(("ch", "dd"))
          and len(modifier_indices(r)[0]) >= 2][::7]
for raw in sample:
    want = compose(raw)
    idxs, fv = modifier_indices(raw)
    for i, k in itertools.combinations(idxs, 2):
        for j in range(fv + 1, len(raw)):
            v1 = moved(raw, i, j)
            # tim lai phim bien doi thu hai trong v1 theo ky tu
            ch2 = raw[k]
            positions = [p for p, c in enumerate(v1)
                         if c == ch2 and p > fv]
            for p in positions:
                for j2 in range(fv + 1, len(v1)):
                    variant = moved(v1, p, j2)
                    if sorted(variant) != sorted(raw):
                        continue
                    two_total += 1
                    if compose(variant) != want:
                        two_fail += 1
                        if len(two_examples) < 20:
                            two_examples.append(
                                f"{raw}->{variant} want {want} "
                                f"got {compose(variant)}")
check(f"corpus hai phim bien doi lech ({len(sample)} mau, "
      f"{two_total} hoan vi)", two_fail == 0,
      "; ".join(two_examples))
print(f"two-move sample={len(sample)} total={two_total} "
      f"fail={two_fail}")

# ===== 5. Backspace/z/thay dau/huy dau tren dang hoan vi =====
bs_total = bs_fail = 0
bs_examples = []
for raw in CANON[::13]:
    want = compose(raw)
    idxs, fv = modifier_indices(raw)
    variants = {raw}
    for i in idxs:
        for j in range(fv + 1, len(raw)):
            variants.add(moved(raw, i, j))
    for variant in variants:
        # backspace: bo ky tu hien thi cuoi cua canonical
        bs_total += 1
        if compose(backspace(variant)) != want[:-1]:
            bs_fail += 1
            if len(bs_examples) < 20:
                bs_examples.append(
                    f"bs {variant} want {want[:-1]} "
                    f"got {compose(backspace(variant))}")
        # z go dau qua KeyboardSim
        if raw[-1] in "sfrxj":
            bs_total += 1
            kb = KeyboardSim()
            kb.type(variant)
            kb.press("z")
            want_notone = compose(raw[:-1])
            if kb.display() != want_notone:
                bs_fail += 1
                if len(bs_examples) < 20:
                    bs_examples.append(
                        f"z {variant} want {want_notone} "
                        f"got {kb.display()}")
            # thay dau + dup huy dau
            for new_tone in "sfrxj":
                bs_total += 1
                kb = KeyboardSim()
                kb.type(variant)
                kb.press(new_tone)
                want_new = (compose(raw[:-1]) + new_tone
                            if new_tone == raw[-1]
                            else compose(raw[:-1] + new_tone))
                if kb.display() != want_new:
                    bs_fail += 1
                    if len(bs_examples) < 20:
                        bs_examples.append(
                            f"tone {variant}+{new_tone} "
                            f"want {want_new} got {kb.display()}")
            bs_total += 1
            kb = KeyboardSim()
            kb.type(variant)
            kb.press(raw[-1])
            want_cancel = compose(raw[:-1]) + raw[-1]
            if kb.display() != want_cancel:
                bs_fail += 1
                if len(bs_examples) < 20:
                    bs_examples.append(
                        f"cancel {variant}+{raw[-1]} "
                        f"want {want_cancel} got {kb.display()}")
check(f"backspace/z/thay/huy dau hoan vi ({bs_total} ca)",
      bs_fail == 0, "; ".join(bs_examples))
print(f"bs/z/repl/cancel total={bs_total} fail={bs_fail}")

# ===== 6. Xoa ky tu go lai: detour go nham + xoa =====
DETOUR_WORDS = ["choxo", "casa", "casai", "ceuse", "tieue",
                "ngueyens", "luuwj", "dodori", "hoawjc",
                "tienegs", "muonos", "nhawsc"]
for w in DETOUR_WORDS:
    want = typed(w)
    ok = True
    detail = ""
    for i in range(len(w)):
        kb = KeyboardSim()
        kb.type(w[:i])
        kb.press("q")          # go nham giua chung
        kb.backspace_key()     # xoa ky tu nham
        kb.type(w[i:])
        if kb.display() != want:
            ok = False
            detail = f"i={i} got {kb.display()}"
            break
    check(f"detour q giua chung {w}", ok, detail)
    # go nham cuoi tu, xoa: khoa literal backspace giu buffer
    # tho de xoa tiep/go lai phan con lai (v4.2), space chot
    # dung dang co dau
    kb = KeyboardSim()
    kb.type(w)
    kb.press("q")
    shown = kb.backspace_key()
    check(f"xoa nham cuoi {w} hien thi tho hoac co dau",
          shown in (w, want), shown)
    check(f"xoa nham cuoi {w} space chot",
          kb.space() == want + " ", kb.display())
# Hoi quy video v4.2: nhac xoa c, go nham e, xoa, go lai c
kb = KeyboardSim()
kb.type("nhawsc")
kb.backspace_key()
kb.press("e")
shown = kb.backspace_key()
check("video v4.2 xoa nham e giu buffer nhaws",
      shown == "nhaws", shown)
check("video v4.2 go lai c nhắc", kb.press("c") == "nhắc")
# Xoa lui token la dai giu literal tien to
kb = KeyboardSim()
kb.type("congratulations")
for _ in range(10):
    shown = kb.backspace_key()
check("xoa lui congratulations toi congr literal",
      shown == "congr", shown)
kb = KeyboardSim()
kb.type("coffee")
check("xoa coffee thanh coffe literal",
      kb.backspace_key() == "coffe")

# ===== 7. Rollover ~80 tu/phut, doan dai dang dau som =====
PARA = ("choxo casa tese coso casai ceuse tieue ngueyens "
        "luuwj dodori hoawjc tienegs muonos danagsd chosuw")
PARA_WANT = ("chỗ cấ tế cố cấi cếu tiêu nguyến lựu đổi hoặc "
             "tiếng muốn đấng chớu")
words = PARA.split()
start = time.perf_counter()
kb = KeyboardSim()
for rep in range(20):
    for w in words:
        kb.type(w)
        kb.space()
elapsed = time.perf_counter() - start
check("rollover doan dai dang dau som dung",
      kb.display() == (PARA_WANT + " ") * 20,
      kb.display()[:120])
per_word = elapsed / (20 * len(words))
check(f"rollover nhanh hon moc 80 tu/phut "
      f"({per_word * 1000:.2f}ms/tu mo phong)",
      per_word < 0.75)
print(f"rollover {20 * len(words)} tu trong {elapsed:.3f}s")

# ===== 8. Version / update.json / manifest / STATUS =====
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
check("version 29/4.3", "versionCode = 29" in GRADLE
      and 'versionName = "4.3"' in GRADLE)
UPDATE = json.loads((ROOT / "update.json").read_text())
check("update.json giu v4.2 day du SHA, khong SHA rong v4.3",
      UPDATE["versionCode"] == 28
      and UPDATE["versionName"] == "4.2"
      and UPDATE["sha256"] ==
      "7a2731bc0289b4a3c347f3c9c1d20af6373c813630c7c703f7d1c2cc51054060"
      and UPDATE["sizeBytes"] == 84223164
      and "/v4.2/meowlish-keyboard-v4.2.apk" in UPDATE["apkUrl"])
MANIFEST_PY = ROOT / "make_manifest_v43.py"
check("co make_manifest_v43.py", MANIFEST_PY.exists())
if MANIFEST_PY.exists():
    mp = MANIFEST_PY.read_text()
    check("manifest v4.3 loai update.json, khong workflow",
          '"update.json" in FILES' in mp
          and '"update.json",' not in mp
          and ".github/" in mp)
    for rel in ("tests/free_telex_v43_test.py",
                "tests/kotlin/FreeTelexV43Harness.kt",
                "app/src/main/java/com/meowlish/stickerkeyboard/"
                "telex/TelexEngine.kt",
                "app/build.gradle.kts", "STATUS.md"):
        normalized = mp.replace('"', "").replace("\\n", "")
        normalized = "".join(normalized.split())
        check(f"manifest v4.3 gom {rel}", rel in normalized)
MANIFEST = ROOT.parent / "sticker-keyboard-manifest-v43-lot1.txt"
check("co manifest v43 lot1", MANIFEST.exists())
if MANIFEST.exists():
    entries = [e for e in MANIFEST.read_bytes().split(b"\0")
               if e]
    check("manifest NUL-delimited, loai update.json/workflow",
          bool(entries)
          and not any(b"update.json" in e for e in entries)
          and not any(b".github/" in e for e in entries))
    total = sum(len(e) for e in entries)
    check(f"manifest tong {total} byte duoi tran 1950000",
          total < 1950000)
STATUS = (ROOT / "STATUS.md").read_text()
check("STATUS co muc v4.3 choxo + rule tong quat + chua push",
      "v4.3" in STATUS[:6000] and "choxo" in STATUS[:6000]
      and "chưa push" in STATUS[:6000])

# ===== 9. Harness Kotlin that =====
HARNESS = ROOT / "tests/kotlin/FreeTelexV43Harness.kt"
check("co harness Kotlin v4.3", HARNESS.exists())
ENGINE = (ROOT / "app/src/main/java/com/meowlish/"
          "stickerkeyboard/telex/TelexEngine.kt")
import os
import shutil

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
stdlib = _jar("MAKER_STDLIB_JAR",
              TOOLS / "kotlin-stdlib.jar",
              GRADLE_LIB / "kotlin-stdlib-1.9.22.jar")
trove = _jar("MAKER_TROVE_JAR", TOOLS / "trove4j.jar",
             GRADLE_LIB / "trove4j-1.0.20200330.jar")
annotations = _jar("MAKER_ANNOTATIONS_JAR",
                   TOOLS / "annotations.jar",
                   GRADLE_LIB / "annotations-24.0.1.jar")
if HARNESS.exists() and java and embeddable and stdlib:
    with tempfile.TemporaryDirectory() as tmp:
        out = pathlib.Path(tmp) / "classes"
        out.mkdir()
        compile_cmd = [
            java, "-cp",
            ":".join(x for x in (embeddable, stdlib, trove,
                                 annotations) if x),
            "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
            "-no-stdlib", "-cp", stdlib, "-d", str(out),
            str(ENGINE), str(HARNESS),
        ]
        proc = subprocess.run(compile_cmd, capture_output=True,
                              text=True, timeout=600)
        check("bien dich harness Kotlin v4.3",
              proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "FreeTelexV43HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness Kotlin v4.3 failures=0",
                  run.returncode == 0
                  and "failures=0" in run.stdout,
                  run.stdout + run.stderr)
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc embeddable")

print(f"\nfree_telex_v43_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
