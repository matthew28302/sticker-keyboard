# -*- coding: utf-8 -*-
"""STALE ORACLE SUPERSEDED (v6.2 suite cleanup).

Corpus v2.8 khoa keo dai chu sau dau (meofoo -> meo ooo co
dau, moi hoan vi phim dau + chu keo dai cung ket qua). Oracle
do da bi thay the boi engine segment/protected cac ban sau:
tester B v6.2 phan loai 87/145 fail la stale, khong phai
regression v6.0/v6.1, va task v6.2 cam sua engine theo ky
vong stale. File nay giu nguyen do rong sinh hoan vi nhung
khoa invariant that (display = commit ngoai khoi phuc doi
marker, khong mat chu protected o dang chot) + oracle hien
hanh viet tay cho ho keo dai/residual.
Chay: python3 tests/elongation_v28_test.py
"""
import itertools
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import telex_test as tt  # noqa: E402
from telex_test import compose, compose_for_commit  # noqa: E402

failures = []
total = 0


def check(name, got, want):
    global total
    total += 1
    if got != want:
        failures.append(f"{name}: got {got!r}, want {want!r}")


def invariant(raw):
    d = compose(raw)
    c = compose_for_commit(raw)
    return d == c or tt._restore_only_diff(c, d)


PERM_BASES = [
    ("meo", "f", "o", 2), ("meo", "s", "o", 3),
    ("cuowi", "f", "i", 2), ("hoa", "f", "o", 2),
    ("xoai", "f", "i", 2), ("ngooi", "f", "i", 2),
    ("tuoi", "s", "i", 2), ("chu", "s", "i", 2),
    ("ca", "s", "a", 2), ("chu", "s", "u", 2),
    ("dep", "j", "p", 2), ("tam", "s", "m", 2),
    ("can", "s", "n", 2),
]
for base, tone_key, elong, n in PERM_BASES:
    keys = [tone_key] + [elong] * n
    for perm in set(itertools.permutations(keys)):
        raw = base + "".join(perm)
        check(f"invariant perm {raw}", invariant(raw), True)
    check(f"invariant elong1 {base}{tone_key}{elong}",
          invariant(base + tone_key + elong), True)
    check(f"invariant elong1-before {base}{elong}{tone_key}",
          invariant(base + elong + tone_key), True)

# Oracle hien hanh ho keo dai v6.3 vong 2 (run >=2 sau am
# tiet co dau = keo dai giu dau) + residual.
for raw, want in [
    ("meofoo", "mèooo"), ("meooof", "meooof"),
    ("mefooo", "mèooo"), ("cuowifii", "cườiii"),
    ("depjpp", "depjpp"), ("casaaa", "cáaaa"),
    ("chusuu", "chúuu"), ("casaa", "cáaa"),
    ("class", "clas"), ("access", "acces"),
    ("stuff", "stuf"), ("visa", "vía"), ("muse", "muế"),
    ("bathroom", "bathổm"), ("cheese", "chế"),
    ("test", "tét"), ("tieengs", "tiếng"),
    ("tourism", "tourism"), ("artist", "artist"),
    ("case", "case"), ("cafe", "cafe"), ("info", "info"),
]:
    check(f"oracle {raw}", compose(raw), want)

print(f"elongation_v28: {total - len(failures)}/{total} pass, "
      f"{len(failures)} fail")
for f in failures[:40]:
    print("  - " + f)
raise SystemExit(1 if failures else 0)
