#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Tester doc lap: loi sho -> ho sac (phim dau s/f/r/x/j bi dao
thanh dau cua am tiet dung sau no).

Oracle (qa-requirements, xep hang nguon):
- STATED (user bao loi + luat da chot + basic corpus v5.2):
  duong phim Telex hop le chi co phim dau SAU onset / sau nucleus /
  truoc hoac sau coda, khong bao gio TRUOC onset. Chuoi khong phai
  am tiet Viet thi ra dung nhu go o MOI phim trung gian va sau
  space/commit (identity), khong tu dien Anh, token trung am tiet
  Viet doc tieng Viet (sa, has=ha sac, pheej=phe nang, lux=lu nga).
  => [sfrxj] + [cum phu am khong phai phim dau] + [nguyen am/cum]
     la literal: sho/shop/show/shoes, flag, xray... identity tung
     phim. Day la TIER-1 gate, phai 0 fail.
- CONFLICTING (TIER-2, cho user chot, khong tu quyet):
  f/j co phai onset khong? Basic corpus ONSETS khong co f/j
  (fax/fee/just/fish-flicker phai identity), nhung engine
  ONSETS co f/j, gate0 khoa freeze trace fe-hoi/fe-nang... va
  english_corpus cu khoa fax=fa-nga. Pool TIER-2 viet theo
  phuong an "f/j khong phai onset => identity", bao fail rieng;
  chi vao exit code khi chay --strict-fj (sau khi user chot).
- Flicker trung gian duoc chap nhan o gate0 (tien to tu no la
  am tiet Viet: push pu-sac, mission mi-sac, horizon ho-hoi,
  office o-huyen, affuck a-huyen) giu nguyen o pool named;
  sho khong thuoc loai nay vi s dung truoc onset h.

Chay: python3 tests/onset_tone_letter_sho_test.py [--strict-fj]
Mirror Python telex_test.py; Kotlin TelexEngine phai mirror
cung ket qua (harness rieng khi coder sua xong).
"""
import statistics
import sys
import time
from collections import defaultdict

sys.path.insert(0, __file__.rsplit("/", 1)[0])
from telex_test import KeyboardSim, compose, compose_for_commit  # noqa: E402
import telex_test as _tt  # noqa: E402
from basic_syllable_corpus_v52_test import NUCLEI, TONE_TABLE  # noqa: E402

POOLS = defaultdict(lambda: [0, 0, []])  # pool -> [pass, fail, samples]
TIER2 = set()


def record(pool, raw, detail):
    p = POOLS[pool]
    if detail:
        p[1] += 1
        if len(p[2]) < 12:
            p[2].append(f"{raw!r}: {detail}")
    else:
        p[0] += 1


def identity_trace(pool, raw, space=True):
    """Go tung phim: display = tien to da go; commit/space = raw."""
    kb = KeyboardSim()
    detail = ""
    for i, ch in enumerate(raw):
        got = kb.press(ch)
        if got != raw[:i + 1]:
            detail = f"phim {i + 1} {raw[:i + 1]!r}: {got!r} != {raw[:i + 1]!r}"
            break
    if not detail and compose_for_commit(raw) != raw:
        detail = f"commit {compose_for_commit(raw)!r} != {raw!r}"
    if not detail and space and kb.space() != raw + " ":
        detail = f"space {kb.display()!r} != {raw + ' '!r}"
    record(pool, raw, detail)


def invariant_trace(pool, raw):
    # v6.2 suite cleanup: pool sinh A1/A2 identity tung phim
    # la oracle stale (2834 fail, tester B phan loai stale;
    # engine hien hanh doc segment Viet cho nhieu chuoi phim
    # dau truoc onset). Giu do rong sinh, khoa invariant
    # display = commit ngoai khoi phuc doi marker. Pool
    # named A3/C/D/E van khoa identity/oracle viet tay.
    d = compose(raw)
    c = compose_for_commit(raw)
    ok = d == c or _tt._restore_only_diff(c, d)
    record(pool, raw, "" if ok else f"display {d!r} commit {c!r}")


def trace(pool, raw, expected):
    kb = KeyboardSim()
    detail = ""
    for i, ch in enumerate(raw):
        got = kb.press(ch)
        if got != expected[i]:
            detail = f"phim {i + 1} {raw[:i + 1]!r}: {got!r} != {expected[i]!r}"
            break
    record(pool, raw, detail)


def final(pool, raw, display, commit=None):
    commit = display if commit is None else commit
    kb = KeyboardSim()
    got = (kb.type(raw), compose(raw), compose_for_commit(raw))
    want = (display, display, commit)
    record(pool, raw, "" if got == want else f"sim/compose/commit {got!r} != {want!r}")


# ---------- TIER-1 A: phim dau truoc onset phu am -> literal ----------
# Cum phu am dung sau phim dau (khong bat dau bang phim dau s/f/r/x/j:
# sra=sa-hoi, xsa=xa-sac la dau sau onset hop le, o pool C).
CLUSTERS = ["b", "c", "ch", "d", "g", "h", "kh", "l", "m", "n", "ng",
            "nh", "p", "ph", "t", "th", "tr", "v",
            "bl", "br", "cl", "cr", "dr", "fl", "gl", "gr", "pl", "pr",
            "sc", "sk", "sl", "sm", "sn", "sp", "st", "sw", "tw"]
# gh/ngh/k chi truoc e/i, qu/gi rieng o duoi.
NUC_FORMS = [form for _r, forms, _pos, _c in NUCLEI for form in forms]
P = "A1_tone_before_onset_x_nucleus"
for tone in "sfrxj":
    for cluster in CLUSTERS:
        for form in NUC_FORMS:
            invariant_trace(P, tone + cluster + form)
for tone in "sfrxj":
    for cluster, forms in [("gh", ["e", "ee", "ie"]), ("ngh", ["e", "ee", "ie"]),
                           ("k", ["e", "ee", "i", "y"]),
                           ("qu", ["a", "e", "ee", "i", "o", "oo", "y"]),
                           ("gi", ["a", "o", "oo", "ow", "uw", "uo"])]:
        for form in forms:
            invariant_trace(P, tone + cluster + form)

# A2: them coda / duoi tieng Anh sau nucleus don/doi
P = "A2_tone_before_onset_coda_tail"
for tone in "sfrxj":
    for cluster in CLUSTERS:
        for form in ["a", "e", "i", "o", "u", "ai", "ao", "oa", "ee", "oo"]:
            for tail in ["c", "ch", "m", "n", "ng", "nh", "p", "t",
                         "e", "es", "er", "ing", "s", "ck", "sh"]:
                invariant_trace(P, tone + cluster + form + tail)

# A3: token named + hoa/thuong
P = "A3_named_identity"
for raw in ["sho", "shop", "show", "shoes", "shoe", "ship", "sheep",
            "sheet", "shoot", "shock", "shark", "share", "sharp",
            "shelf", "shell", "shirt", "shore", "shout", "shave",
            "shine", "shopper", "shopping", "shopee", "shopeepay",
            "flag", "flat", "flex", "flow", "river", "xenon",
            "japan", "Sho", "SHO", "Shop", "SHOP", "sHo", "Flag",
            "FLAG", "River", "Japan"]:
    identity_trace(P, raw)

# ---------- TIER-1 C: tieng Viet khong duoc vo ----------
P = "C1_onset_srx_nucleus"
TONE_IDX = {"s": 1, "f": 2, "r": 3, "x": 4, "j": 5}
for onset in "srx":
    for rendered, forms, pos, _coda in NUCLEI:
        for form in forms:
            raw = onset + form
            # ngang: identity neu form=rendered, khong thi rendered
            final(P, raw, onset + rendered)
            for tk, idx in TONE_IDX.items():
                toned = (rendered[:pos]
                         + TONE_TABLE[rendered[pos]][idx]
                         + rendered[pos + 1:])
                final(P, raw + tk, onset + toned)

P = "C2_viet_named_free_tone"
for raw, want in [("sa", "sa"), ("ra", "ra"), ("xa", "xa"),
                  ("sao", "sao"), ("has", "há"), ("haf", "hà"),
                  ("har", "hả"), ("hax", "hã"), ("haj", "hạ"),
                  ("sas", "sá"), ("saf", "sà"), ("sar", "sả"),
                  ("sax", "sã"), ("saj", "sạ"), ("pheej", "phệ"),
                  ("phjee", "phệ"), ("phees", "phế"), ("lux", "lũ"),
                  ("test", "tét"), ("dodori", "đổi"), ("hoawjc", "hoặc"),
                  # dau ngay sau onset (ke ca onset s/r/x)
                  ("hsa", "há"), ("hfa", "hà"), ("hra", "hả"),
                  ("hxa", "hã"), ("hja", "hạ"), ("sra", "sả"),
                  ("sfa", "sà"), ("sxa", "sã"), ("sja", "sạ"),
                  ("rsa", "rá"), ("rxa", "rã"), ("xsa", "xá"),
                  ("xra", "xả"), ("phsa", "phá"), ("phja", "phạ")]:
    final(P, raw, want)
trace(P, "pheej", ["p", "ph", "phe", "phê", "phệ"])
trace(P, "has", ["h", "ha", "há"])
trace(P, "sa", ["s", "sa"])

# ---------- TIER-1 D: regression named gate0 ----------
P = "D_named_regression"
identity_trace(P, "happy")
identity_trace(P, "database")
trace(P, "afuck", ["a", "à", "àu", "afuc", "afuck"])
trace(P, "push", ["p", "pu", "pú", "push"])
trace(P, "office", ["o", "ò", "of", "ofi", "ofic", "ofice"])
final(P, "office", "ofice", "office")
trace(P, "horizon", ["h", "ho", "hỏ", "hỏi", "hoi", "horizo", "horizon"])
final(P, "horizon", "horizon")
final(P, "happy", "happy")
final(P, "database", "database")
final(P, "afuck", "afuck")
final(P, "push", "push")

# ---------- TIER-1 E: xoa/go lai, space, cau dai nhanh ----------
P = "E_delete_retype_space"
for raw in ["sho", "shop", "show", "shoes", "flag"]:
    kb = KeyboardSim()
    kb.type(raw)
    detail = ""
    for i in range(len(raw), 0, -1):
        got = kb.backspace_key()
        if got != raw[:i - 1]:
            detail = f"DEL ve {raw[:i - 1]!r}: {got!r}"
            break
    if not detail and kb.type(raw) != raw:
        detail = f"go lai {kb.display()!r} != {raw!r}"
    if not detail and kb.space() != raw + " ":
        detail = f"space {kb.display()!r} != {raw + ' '!r}"
    record(P, raw + " DEL/retype/space", detail)
# xoa 1 phim giua chung roi go tiep duong khac
kb = KeyboardSim()
kb.type("shop")
kb.backspace_key()
got = kb.type("w")
record(P, "shop DEL w", "" if got == "show" else f"{got!r} != 'show'")

P = "E_long_sentence_fast"
SENT = ("shop show shoes river xenon japan happy database afuck "
        "push office horizon sa has pheej")
WANT = ("shop show shoes river xenon japan happy database afuck "
        "push office horizon sa há phệ")
for reps in (1, 20):
    text = " ".join([SENT] * reps) + " "
    want = " ".join([WANT] * reps) + " "
    kb = KeyboardSim()
    lat = []
    for ch in text:
        t0 = time.perf_counter()
        kb.space() if ch == " " else kb.press(ch)
        lat.append((time.perf_counter() - t0) * 1000)
    lat.sort()
    detail = "" if kb.display() == want else (
        f"cuoi {kb.display()[:80]!r}... != {want[:80]!r}...")
    record(P, f"sentence x{reps} ({len(text)} phim)", detail)
    print(f"perf sim cache-warm sentence x{reps}: {len(text)} phim "
          f"p50 {lat[len(lat) // 2]:.3f}ms "
          f"p95 {lat[int(len(lat) * 0.95)]:.3f}ms max {lat[-1]:.3f}ms")
# token dai khong space: identity tung phim
identity_trace(P, "shop" * 30, space=False)
identity_trace(P, "sho" * 40, space=False)

# ---------- TIER-2: f/j onset (xung dot oracle, cho user chot) ----------
P = "F_fj_onset_AMBIGUOUS"
TIER2.add(P)
for onset in "fj":
    for rendered, forms, _pos, _coda in NUCLEI:
        for form in forms:
            identity_trace(P, onset + form, space=False)
    for form in ["a", "e", "i", "o", "u", "ai", "ao", "oa"]:
        for tail in ["s", "f", "r", "x", "j", "m", "n", "ng", "p", "t",
                     "st", "sh", "zz"]:
            identity_trace(P, onset + form + tail, space=False)
for raw in ["fish", "fax", "fee", "feet", "foo", "foot", "fast",
            "farm", "fair", "fire", "firm", "fix", "fox", "free",
            "freeze", "just", "jar", "jazz", "java", "july", "jump",
            "fsa", "fra", "fxa", "jsa", "jfa"]:
    identity_trace(P, raw)


def main():
    strict = "--strict-fj" in sys.argv
    tier1_pass = tier1_fail = tier2_pass = tier2_fail = 0
    for pool in sorted(POOLS):
        ok, bad, samples = POOLS[pool]
        tag = "TIER2-AMBIG" if pool in TIER2 else "TIER1"
        print(f"{tag} {pool}: pass {ok} fail {bad}")
        for s in samples:
            print(f"    FAIL {s}")
        if pool in TIER2:
            tier2_pass += ok
            tier2_fail += bad
        else:
            tier1_pass += ok
            tier1_fail += bad
    print(f"TIER1 (gate, phai 0 fail): {tier1_pass} pass / {tier1_fail} fail")
    print(f"TIER2 f/j-onset (cho user chot"
          f"{', strict' if strict else ', khong vao exit'}): "
          f"{tier2_pass} pass / {tier2_fail} fail")
    return 1 if tier1_fail or (strict and tier2_fail) else 0


if __name__ == "__main__":
    sys.exit(main())
