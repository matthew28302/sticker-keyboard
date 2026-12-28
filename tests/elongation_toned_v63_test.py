#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Keo dai nguyen am sau am tiet co dau thanh (v6.3 vong 2).

User: "go daiii, chu i keo dai ok nhung dajaaaaa thi k ra
daaaaaa duoc" (dau nang). Oracle chot:
- Run cung mot nguyen am >= 2 sau am tiet co dau thanh =
  keo dai giu dau, moi modifier/coda/luot/vi tri phim dau,
  nguyen am keo dai bat ky (ddasiii=da iii sac, ddasee).
- Phim lap DAU giu oracle cu de corpus basic 0 fail:
  daja=da mu nang, casa=ca mu sac, dusu=duu sac,
  ddasi=dai sac, dysy/ddisi/hoaja/tansa literal.
- Tu phim lap thu hai reinterpret keo dai: casaa=caaa sac
  thay escape cu casaa=casa.
- Ngang khong keo dai: daaa=daa, seee=see escape giu.
- Run aa/ee/oo tao nucleus kep sau dau la corpus basic:
  isee=ie sac, usoo=uo sac, uysee=uye sac (khong keo dai).
- Echo mo daja+aa trung raw da nang+aaa doc keo dai tran;
  keo dai am tiet mu go dau sau modifier (daajaa).

Quet: moi am tiet co dau cua corpus basic (16.709), duong
phim chuan (dau cuoi) lap nguyen am cuoi nucleus 2-8 exact,
moi nguyen am aeiouy lap 2/3/8 (tru nucleus kep o run 2),
moi duong phim (101.325) lap nguyen am cuoi 2-8: exact khi
duong phim khong ket bang nguyen am lap, invariant co dau +
duoi lap khi ket bang nguyen am lap (echo reinterpret).
Display = commit = space, tung phim trung gian tu lap thu
hai khong mat dau/hoan literal. Chip icon fitCenter/chua
cho/signature pinned+recent va nut preview gon kiem tra
tinh tren source Kotlin (may that la cong cuoi).

Chay: python3 tests/elongation_toned_v63_test.py
"""
import sys
import time

sys.path.insert(0, __file__.rsplit("/", 1)[0])
from telex_test import (  # noqa: E402
    KeyboardSim, TONE_TABLE, compose, compose_for_commit,
)
from basic_syllable_corpus_v52_test import syllables  # noqa: E402

PLAIN = {}
for _base, _tones in TONE_TABLE.items():
    for _ch in _tones:
        PLAIN[_ch] = {"ă": "a", "â": "a", "ê": "e", "ô": "o",
                      "ơ": "o", "ư": "u"}.get(_base, _base)
TONED = {ch for tones in TONE_TABLE.values() for ch in tones[1:]}

NAMED = {
    # user bao + hoi quy keo dai
    "dajaaaaa": "dạaaaaa", "dasaaa": "dáaaa",
    "deseee": "déeee", "dosooo": "dóooo",
    "dusuuu": "dúuuu", "dysyyy": "dýyyy",
    "ddisiii": "đíiii", "hoajaaa": "hoạaaa",
    "ddasiii": "đáiii", "ddasee": "đáee",
    "casaa": "cáaa", "casaaa": "cáaaa",
    "dajaa": "dạaa", "dasaa": "dáaa",
    "chusuu": "chúuu", "choxoo": "chõoo",
    "tansaaa": "tánaaa", "nguyeenxeee": "nguyễneee",
    "daasaaa": "dấaaa", "daajaa": "dậaa",
    "taisiii": "táiiii", "tieengsaaa": "tiếngaaa",
    "duowngsooo": "dướngooo", "cheesee": "chếee",
    # phim lap dau: oracle cu giu nguyen
    "daja": "dậ", "casa": "cấ", "dasa": "dấ",
    "dusu": "dúu", "ddasi": "đái", "dysy": "dysy",
    "ddisi": "ddisi", "hoaja": "hoaja", "tansa": "tansa",
    # ngang escape + nucleus kep corpus basic
    "daaa": "daa", "daaaa": "daaa", "seee": "see",
    "isee": "iế", "usoo": "uố", "usee": "uế",
    "usaa": "uấ", "uysee": "uyế", "iseee": "iếee",
    # khong hoi quy
    "shop": "shop", "pheej": "phệ", "keue": "kêu",
    "dessign": "design", "musse": "muse",
    "welcome": "welcome", "window": "window",
    "download": "download", "happy": "happy",
    "database": "database", "agree": "agree",
}


def main():
    start = time.time()
    n = nf = 0
    fails = []

    def check(raw, expected, kind="exact"):
        nonlocal n, nf
        n += 1
        got = compose(raw)
        if got != expected or compose_for_commit(raw) != expected:
            nf += 1
            if len(fails) < 30:
                fails.append(
                    f"{kind} {raw!r} expected {expected!r} "
                    f"got {got!r}/{compose_for_commit(raw)!r}")

    for raw, expected in NAMED.items():
        check(raw, expected, "named")
        kb = KeyboardSim()
        if kb.type(raw) != expected or \
                kb.space() != expected + " ":
            nf += 1
            fails.append(f"sim {raw!r} {kb.display()!r}")
        n += 1

    # Tung phim trung gian: tu lap thu hai khong mat dau.
    for raw, base, v in [
            ("dajaaaaa", "dạ", "a"), ("dasaaa", "dá", "a"),
            ("dusuuu", "dú", "u"), ("dysyyy", "dý", "y"),
            ("ddisiii", "đí", "i"), ("hoajaaa", "hoạ", "a")]:
        kb = KeyboardSim()
        path = [kb.press(ch) for ch in raw]
        n += 1
        # path[-1] = base + v*run; moi buoc tu lap 2 tro di
        # phai la base + v*k (k>=2), khong literal/mat dau.
        run = len(raw) - len(raw.rstrip(v))
        tail = path[len(path) - (run - 1):]
        want = [base + v * k for k in range(2, run + 1)]
        if tail != want:
            nf += 1
            fails.append(f"path {raw!r} {path!r} want {want!r}")

    n_syll = n_paths = 0
    for expected, raws in syllables():
        if not any(c in TONED for c in expected):
            continue
        n_syll += 1
        final_v = PLAIN[[c for c in expected if c in PLAIN][-1]]
        canon = [r for r in raws if r[-1] in "sfrxj"]
        raw = canon[0] if canon else raws[0]
        for r in range(2, 9):
            check(raw + final_v * r, expected + final_v * r,
                  "canon-final")
        for vv in "aeiouy":
            for r in (2, 3, 8):
                got = compose(raw + vv * r)
                n += 1
                if vv in "aeo" and vv != final_v and r == 2 \
                        and got != expected + vv * r:
                    # Nucleus kep sau dau (isee/usoo): corpus
                    # basic thang, chi doi co dau thanh that.
                    if not any(c in TONED for c in got):
                        nf += 1
                        if len(fails) < 30:
                            fails.append(
                                f"compound {raw + vv * r!r} "
                                f"{got!r}")
                    continue
                if vv in "aeo" and vv != final_v and r > 2 \
                        and got != expected + vv * r:
                    # Run dai hon nucleus kep: am tiet kep/
                    # luot + keo dai, invariant co dau + duoi.
                    if not (got.endswith(vv * 2) and
                            any(c in TONED for c in got)):
                        nf += 1
                        if len(fails) < 30:
                            fails.append(
                                f"compound-long "
                                f"{raw + vv * r!r} {got!r}")
                    continue
                if got != expected + vv * r:
                    nf += 1
                    if len(fails) < 30:
                        fails.append(
                            f"anyvowel {raw + vv * r!r} "
                            f"expected {expected + vv * r!r} "
                            f"got {got!r}")
        for path_raw in raws:
            n_paths += 1
            for r in range(2, 9):
                raw2 = path_raw + final_v * r
                got = compose(raw2)
                n += 1
                if path_raw[-1] != final_v:
                    ok = got == expected + final_v * r
                else:
                    ok = got.endswith(final_v * r) and \
                        any(c in TONED for c in got)
                if not ok:
                    nf += 1
                    if len(fails) < 30:
                        fails.append(
                            f"allpaths {raw2!r} "
                            f"expected {expected + final_v * r!r} "
                            f"got {got!r}")
                if r == 2 and compose_for_commit(raw2) != got:
                    nf += 1
                    if len(fails) < 30:
                        fails.append(f"commit {raw2!r}")

    # Cau dai 1000+ ky tu: keo dai dai + token dai khong mat.
    long_raw = "daj" + "a" * 1000
    check(long_raw, "dạ" + "a" * 1000, "long-elong")
    kb = KeyboardSim()
    text = " ".join(["nguyeenx"] * 200)
    got = kb.type(text.replace(" ", ""))
    n += 1
    if "nguyễn" not in got:
        nf += 1
        fails.append("long-token segment mat")

    # Chip icon + preview: kiem tra tinh tren source.
    root = __file__.rsplit("/tests/", 1)[0]
    svc = open(root + "/app/src/main/java/com/meowlish/"
               "stickerkeyboard/StickerKeyboardService.kt",
               encoding="utf-8").read()
    strings = open(root + "/app/src/main/res/values/"
                   "strings.xml", encoding="utf-8").read()
    static = [
        ("fitCenter wrapper", "class FitCenterDrawable" in svc
         and ".fitCenter()" in svc),
        ("placeholder co dinh", "ColorDrawable(Color.TRANSPARENT)"
         in svc and "chipPlaceholder(), null, null, null" in svc),
        ("khong setBounds meo icon",
         "resource.setBounds(0, 0, iconPx, iconPx)" not in svc),
        ("signature pinned+recent moi cap",
         "pinRecentSignature" in svc
         and svc.count("pinRecentSignature") >= 4),
        ("preview nhan ngan",
         "sticker_preview_send_short" in svc
         and "sticker_preview_share_short" in strings),
        ("preview 4 nut 2x2",
         "buttonsPerRow = if (buttonCount > 3) 2 else 3"
         in svc),
    ]
    for name, ok in static:
        n += 1
        if not ok:
            nf += 1
            fails.append(f"static {name}")

    print(f"elongation v6.3: {n_syll} am tiet co dau, "
          f"{n_paths} duong phim, {n} check, {nf} fail, "
          f"{time.time() - start:.1f}s")
    for line in fails:
        print("FAIL", line)
    return 1 if nf else 0


if __name__ == "__main__":
    sys.exit(main())
