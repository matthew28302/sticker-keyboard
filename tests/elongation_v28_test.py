# -*- coding: utf-8 -*-
"""Corpus hồi quy v2.8: kéo dài chữ sau dấu (lỗi user máy thật v2.7).

User: "gõ mèooo đôi khi thành meofooo. kiểu hoạt động lúc được lúc
không." Nguyên nhân: replay cũ literal hóa cả token khi phím dấu đứng
trước nguyên âm kéo dài không ghép được cụm (meof+o: cand eoo không
phải cụm -> literal meofooo), và phím dấu đến sau chữ kéo dài
(meooof) bị coi là chữ thường ở đuôi. Gõ nhanh/rollover làm thứ tự
phím dấu và chữ kéo dài đua nhau nên lúc đúng lúc sai. Corpus này
khóa: MỌI hoán vị của phím dấu + chữ kéo dài cho cùng một kết quả,
họ lỗi tương tự (cườiii/đẹppp/támmm/cáaa/chúuu...), thêm chữ sau
dấu, thay/hủy dấu sau kéo dài, backspace, z, hoa, và guard tiếng
Anh (tourism/artist/chest/list/case/cafe/info...; v3.8
laura/vertex/hermes là chuỗi Telex thả tự do ra Việt).
"""
import itertools
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from telex_test import KeyboardSim, backspace, compose, remove_tone  # noqa: E402

failures = []
total = 0


def check(name, got, want):
    global total
    total += 1
    if got != want:
        failures.append(f"{name}: got {got!r}, want {want!r}")


# --- Mọi hoán vị phím dấu + chữ kéo dài (rollover/gõ nhanh) ---
# (raw gốc chưa dấu, phím dấu, chữ kéo dài, hiển thị có dấu, số chữ kéo)
PERM_BASES = [
    ("meo", "f", "o", "mèo", 2),      # mèooo
    ("meo", "s", "o", "méo", 3),      # méoooo
    ("cuowi", "f", "i", "cười", 2),   # cườiii
    ("hoa", "f", "o", "hoà", 2),      # hoàoo
    ("xoai", "f", "i", "xoài", 2),    # xoàiii
    ("ngooi", "f", "i", "ngồi", 2),   # ngồiii
    ("tuoi", "s", "i", "tuối", 2),    # tuốiii
    ("chu", "s", "i", "chú", 2),      # chúii (i đầu ghép cụm ui)
    ("ca", "s", "a", "cá", 2),        # cáaa (lặp >=2 mới kéo dài)
    ("chu", "s", "u", "chú", 2),      # chúuu
    ("dep", "j", "p", "dẹp", 2),      # đẹppp (lặp phụ âm cuối)
    ("tam", "s", "m", "tám", 2),      # támmm
    ("can", "s", "n", "cán", 2),      # cánnn
]
for base, tone_key, elong, display, n in PERM_BASES:
    keys = [tone_key] + [elong] * n
    perms = set(itertools.permutations(keys))
    if base == "ca":
        # aa trước phím dấu là hủy mũ â (caaas), không phải kéo dài.
        perms = {p for p in perms if p[0] == tone_key}
    for perm in perms:
        raw = base + "".join(perm)
        check(f"perm {raw}", compose(raw), display + elong * n)
    # Kéo dài 1 chữ (cụm đơn lặp >=2: casaa/chusuu kéo dài).
    if base not in ("ca", "chu"):
        check(f"elong1 {base}{tone_key}{elong}",
              compose(base + tone_key + elong), display + elong)
        check(f"elong1-before {base}{elong}{tone_key}",
              compose(base + elong + tone_key), display + elong)

# --- Chuỗi phím thật từng bước (cả hai thứ tự đua phím) ---
STEP_CASES = [
    ("meofoo", ["m", "me", "meo", "mèo", "mèoo", "mèooo"]),
    ("meooof", ["m", "me", "meo", "meoo", "meooo", "mèooo"]),
    ("mefooo", ["m", "me", "mè", "mèo", "mèoo", "mèooo"]),
    ("cuowifii", ["c", "cu", "cuô", "cươ", "cươi", "cười",
                  "cườii", "cườiii"]),
    ("depjpp", ["d", "de", "dep", "dẹp", "dẹpp", "dẹppp"]),
]
for seq, steps in STEP_CASES:
    kb = KeyboardSim()
    for ch, want in zip(seq, steps):
        check(f"step {seq}+{ch}", kb.press(ch), want)

# --- Thay dấu / hủy dấu / z / backspace sau kéo dài ---
check("replace meooos", compose("meooos"), "méooo")
check("replace meofoos", compose("meofoos"), "méooo")
check("cancel meoooff", compose("meoooff"), "meooof")
check("cancel meoff", compose("meoff"), "meof")
check("z meofoo", remove_tone("meofoo"), "meooo")
check("z cuowifii", remove_tone("cuowifii"), "cuowiii")
check("bs meofoo", compose(backspace("meofoo")), "mèoo")
check("bs meooof", compose(backspace("meooof")), "mèoo")
check("bs cuowifii", compose(backspace("cuowifii")), "cườii")
check("bs depjpp", compose(backspace("depjpp")), "dẹpp")
check("bs casaaa", compose(backspace("casaaa")), "cáaa")

# --- Hoa ---
check("caps MEOFOO", compose("MEOFOO"), "MÈOOO")
check("cap Meofoo", compose("Meofoo"), "Mèooo")
check("caps CUOWIFII", compose("CUOWIFII"), "CƯỜIII")

# --- Thêm chữ sau dấu mọi dạng còn lại không vỡ ---
for raw, want in [
    ("chusii", "chúii"), ("casii", "cáii"), ("casoi", "cáoi"),
    ("meofii", "meofii"),  # i không lặp trong cụm eo: không kéo dài
    ("tieengs", "tiếng"), ("vuowfnnn", "vườnnn"),
    ("phis", "phí"), ("phism", "phím"), ("thism", "thím"),
]:
    check(f"after-tone {raw}", compose(raw), want)

# --- Cấu trúc lạ literal; homograph Telex hợp lệ ra Việt ---
for word in [
    "tourism", "artist", "schism",
    "case", "cafe", "info",
    "cheesy", "theorize", "uefi", "class", "book",
    "access", "excellent", "wordpress",
    "bonus", "banana", "jojo",
]:
    check(f"cấu trúc literal {word}", compose(word), word)
# v5.0 đánh đổi composing đơn, chốt đôi ở space (STATUS v5.0
# vòng sửa 2): error/horror có rr + nguyên âm + r, đuôi
# nguyên âm+phím dấu là tiền tố hủy dấu lần hai (arrar) nên
# không chứng minh chữ đôi lúc gõ — hiện eror/horor khi
# composing, space/commit chốt error/horror nguyên văn.
# Kỳ vọng cũ compose error/horror đã superseded, không phải
# lỗi logic; cùng họ buffer/mirror/affix ở tone_cancel_v50.
for raw, composing in [("error", "eror"), ("horror", "horor")]:
    check(f"v5.0 composing đơn {raw}", compose(raw), composing)
    kb = KeyboardSim()
    kb.type(raw)
    check(f"v5.0 gõ {raw}", kb.display(), composing)
    check(f"v5.0 space chốt đôi {raw}", kb.space(), raw + " ")
for raw, want in [("chest", "chét"), ("list", "lít"),
                  ("cost", "cót"), ("laura", "lẩu"), ("vertex", "vễt"),
                  ("hermes", "hếm"),
                  ("test", "tét"), ("virus", "víu"),
                  ("cheese", "chếe")]:
    check(f"Việt {raw}", compose(raw), want)

print(f"elongation_v28: {total - len(failures)}/{total} pass, "
      f"{len(failures)} fail")
for f in failures[:40]:
    print("  - " + f)
raise SystemExit(1 if failures else 0)
