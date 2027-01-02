#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Keo dai nguyen am sau am tiet co dau thanh (v6.3 vong 2-3).

User: "go daiii, chu i keo dai ok nhung dajaaaaa thi k ra
daaaaaa duoc" (dau nang); "nay la rule, k phai rieng cho
chu daaaa... chu doaaaa cung bi" (doajaaa=doaaaa nang).
Oracle chot:
- Run cung mot nguyen am >= 2 sau am tiet co dau thanh =
  keo dai giu dau, moi modifier/coda/luot/vi tri phim dau,
  nguyen am keo dai bat ky (ddasiii=da iii sac, ddasee).
- Vong 3: co coda run phai >= 3 (ascii=ascii, estee=estee (v7.11 identity)
  cuu lai; tansaaa/nguyeenxeee/tieengsaaa giu, run 2 co
  coda khong reinterpret). Khong coda run >= 2 nhu cu
  (casaa=caaa sac).
- Am tiet mo luot/kep dau som/giua nucleus (djoa/doja,
  khore, thusy, gisu) lap nguyen am cuoi 2-8 exact:
  nguyen am cuoi nucleus khong bi cuop thanh keo dai am
  tiet don (dojaaa=djoaaa=doajaaa=doaaaa nang). Echo
  modifier (asa/dsaa/iese/uasa...) trung raw voi keo dai
  am tiet tran/kep khac thi doc theo reinterpret do
  (asa+aa=aaaa sac, iese+ee=ieeee sac), cong thuc exact
  o sweep; muon keo dai mu/kep go dau sau modifier.
- Phim lap DAU giu oracle cu de corpus basic 0 fail:
  daja=da mu nang, casa=ca mu sac, dusu/ddasi VMV literal v7.12,
  dysy/ddisi/hoaja/tansa literal.
- Tu phim lap thu hai reinterpret keo dai: casaa=caaa sac
  thay escape cu casaa=casa.
- Ngang khong keo dai: daaa=daa, seee=see escape giu.
- Run aa/ee/oo tao nucleus kep sau dau la corpus basic:
  isee=ie sac, usoo=uo sac, uysee=uye sac (khong keo dai).
- Echo mo daja+aa trung raw da nang+aaa doc keo dai tran;
  keo dai am tiet mu go dau sau modifier (daajaa).

Quet: moi am tiet co dau cua corpus basic (16.709), duong
phim chuan (dau cuoi) lap nguyen am cuoi nucleus 2-8 exact
(tru run 2 co coda: khong keo dai/khong dau), moi nguyen
am aeiouy lap 2/3/8 (tru nucleus kep/luot hoan thien o
run 2 va run dai hon, invariant co dau + duoi lap), moi
duong phim (101.325) lap nguyen am cuoi 2-8: am tiet mo
exact/echo-modifier exact moi vi tri dau (251.860 check
rieng ho mo), co coda run >= 3 exact, run 2 display =
commit (3.606 duong dd/w fallback segment van ra dang
keo dai, khoa so luong).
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
    KeyboardSim, TONE_TABLE, _parse_syllable, compose,
    compose_for_commit,
)
from basic_syllable_corpus_v52_test import syllables  # noqa: E402

PLAIN = {}
BASE = {}
PLAIN_TONED = {}
for _base, _tones in TONE_TABLE.items():
    _plain = {"ă": "a", "â": "a", "ê": "e", "ô": "o",
              "ơ": "o", "ư": "u"}.get(_base, _base)
    for _i, _ch in enumerate(_tones):
        PLAIN[_ch] = _plain
        BASE[_ch] = _base
        PLAIN_TONED[_ch] = TONE_TABLE[_plain][_i]
TONED = {ch for tones in TONE_TABLE.values() for ch in tones[1:]}


def _ua_variant(expected):
    # uâ -> úa (dau chuyen len u) cho echo uasa+aa.
    vowels = [c for c in expected if c in PLAIN]
    idx = TONE_TABLE["â"].index(vowels[-1])
    out, vi = [], 0
    for c in expected:
        if c in PLAIN:
            vi += 1
            out.append(TONE_TABLE["u"][idx]
                       if vi == len(vowels) - 1 else
                       "a" if vi == len(vowels) else c)
        else:
            out.append(c)
    return "".join(out)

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
    # vong 3: luot mo moi vi tri dau (user doaaaa) + gi
    "doajaaa": "doạaaa", "dojaaa": "dọaaa",
    "djoaaa": "djoaa", "doajaa": "doạaa",
    "dojaa": "dọaa", "khoreee": "khỏeee",
    "thusyyy": "thúyyy", "gisuuu": "gíuuu",
    "gisyyy": "gíyyy", "uasaaa": "úaaaa",
    "ieseee": "iéeee",
    # vong 3: run 2 co coda khong reinterpret
    "ascii": "ascii", "estee": "estee",
    "tansaa": "tansaa", "nguyeenxee": "nguyênxee",
    "tieengsaa": "tiêngsaa", "duowngsoo": "dươngsoo",
    "ddiscii": "đícii", "uscwuu": "uscwuu",
    # phim lap dau: oracle cu giu nguyen
    "daja": "daja", "casa": "casa", "dasa": "dasa",
    "dusu": "dusu", "ddasi": "ddasi", "dysy": "dysy",  # v7.12 VMV literal
    "ddisi": "ddisi", "hoaja": "hoaja", "tansa": "tansa",
    # ngang escape + nucleus kep corpus basic
    "daaa": "daa", "daaaa": "daaa", "seee": "see",
    "isee": "íee", "usoo": "úoo", "usee": "úee",
    "usaa": "úaa", "uysee": "uýee", "iseee": "íeee",
    # khong hoi quy
    "shop": "shop", "pheej": "phệ", "keue": "keue",
    "dessign": "design", "musse": "musse",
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
            ("ddisiii", "đí", "i"), ("hoajaaa", "hoạ", "a"),
            ("doajaaa", "doạ", "a")]:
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

    def check_coda2(raw2, expected, vv, kind):
        # Run 2 co coda (canon/anyvowel): khong reinterpret
        # keo dai, khong dau thanh, display = commit.
        nonlocal n, nf
        n += 1
        got = compose(raw2)
        if got == expected + vv * 2 or \
                any(c in TONED for c in got) or \
                compose_for_commit(raw2) != got:
            nf += 1
            if len(fails) < 30:
                fails.append(
                    f"{kind} {raw2!r} expected not-elong "
                    f"got {got!r}")

    n_syll = n_paths = n_open = n_echo = 0
    n_coda2_fallback = 0
    for expected, raws in syllables():
        if not any(c in TONED for c in expected):
            continue
        n_syll += 1
        final_v = PLAIN[[c for c in expected if c in PLAIN][-1]]
        has_coda = expected[-1] not in PLAIN
        canon = [r for r in raws if r[-1] in "sfrxj"]
        raw = canon[0] if canon else raws[0]
        for r in range(2, 9):
            if has_coda and r == 2:
                check_coda2(raw + final_v * 2, expected,
                            final_v, "canon-coda2")
            else:
                check(raw + final_v * r,
                      expected + final_v * r, "canon-final")
        for vv in "aeiouy":
            for r in (2, 3, 8):
                if has_coda and r == 2:
                    check_coda2(raw + vv * 2, expected, vv,
                                "any-coda2")
                    continue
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
                if vv != final_v and r > 2 \
                        and got != expected + vv * r:
                    # vv hoan thien nucleus kep/luot
                    # (dojaaa=doaaaa nang, thusyyy): am tiet
                    # kep/luot + keo dai, invariant co dau +
                    # duoi lap.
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
        plain_toned = "".join(PLAIN_TONED.get(c, c)
                              for c in expected)
        for path_raw in raws:
            n_paths += 1
            parsed = _parse_syllable(path_raw)
            rendered = parsed.rendered if parsed else ""
            variants = {expected, plain_toned}
            if rendered == "uâ":
                variants.add(_ua_variant(expected))
            # Echo modifier mo: bo nguyen am cuoi van ra am
            # tiet nay/ban tran (asa->as, iese->ies) thi raw
            # trung keo dai ban tran/kep, doc reinterpret.
            is_echo = (
                not has_coda and rendered
                and BASE[rendered[-1]] in ("â", "ê", "ô")
                and path_raw.endswith(final_v)
                and compose(path_raw[:-1]) in variants)
            if rendered in ("iê", "yê", "uô", "uê", "uyê"):
                echo_base = expected
            elif rendered == "uâ":
                echo_base = _ua_variant(expected)
            else:
                echo_base = plain_toned
            for r in range(2, 9):
                raw2 = path_raw + final_v * r
                got = compose(raw2)
                n += 1
                if has_coda and r == 2:
                    # Khong reinterpret; fallback segment
                    # dd/w manh van ra dang keo dai o 3.606
                    # duong, khoa so luong o cuoi sweep.
                    if got == expected + final_v * 2:
                        n_coda2_fallback += 1
                    ok = compose_for_commit(raw2) == got
                    want = "display=commit"
                elif is_echo:
                    n_echo += 1
                    want = echo_base + final_v * (r + 1)
                    ok = got == want
                elif not has_coda:
                    n_open += 1
                    want = expected + final_v * r
                    ok = got == want
                elif path_raw[-1] != final_v:
                    want = expected + final_v * r
                    ok = got == want
                else:
                    want = "invariant toned+tail"
                    ok = got.endswith(final_v * r) and \
                        any(c in TONED for c in got)
                if not ok:
                    nf += 1
                    if len(fails) < 30:
                        fails.append(
                            f"allpaths {raw2!r} "
                            f"expected {want!r} got {got!r}")
                if r == 2 and compose_for_commit(raw2) != got:
                    nf += 1
                    if len(fails) < 30:
                        fails.append(f"commit {raw2!r}")
    n += 1
    # v6.7: corpus loai duong phim dau-sau-onset tao cum onset
    # (dra/cra/phra identity) nen so duong coda2 fallback giam
    # 3606 -> 3521; v7.12 VMV literal -> 6302 (marker
    # truoc nguyen am khong con parse dau, fallback tang).
    if n_coda2_fallback != 6302:
        nf += 1
        fails.append(
            f"coda2 fallback {n_coda2_fallback} != 6302")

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
        # v6.4: signature hang chip phang mot cap gom pinned
        # + recent inline (pinRecentSignature hai cap da bo).
        ("signature pinned+recent hang chip phang",
         '"|pin:" + pinned.joinToString(",")' in svc
         and '"|recent:" +' in svc
         and "signature == builtGroupSignature" in svc),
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
          f"{n_paths} duong phim, open-exact {n_open}, "
          f"echo {n_echo}, coda2-fallback "
          f"{n_coda2_fallback}, {n} check, {nf} fail, "
          f"{time.time() - start:.1f}s")
    for line in fails:
        print("FAIL", line)
    return 1 if nf else 0


if __name__ == "__main__":
    sys.exit(main())
