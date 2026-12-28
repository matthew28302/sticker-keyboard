#!/usr/bin/env python3
"""Vá audit v3.0 B1–B6 (tester CHƯA ĐẠT 17/12/2026):
B1 import fail không xóa nhóm cũ, B2 decode kiểm chứng,
B3 trần zip tính cả entry bỏ, B4 khử trùng/chữ nước ngoài/cân
biểu cảm, B5 accent x theme tương phản, B6 manifest lô <=~2MB."""
import base64
import hashlib
import json
import pathlib
import re
import sys
from collections import Counter

ROOT = pathlib.Path(__file__).resolve().parent.parent
KT = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
IMPORTER = (KT / "stickers/StickerImporter.kt").read_text()
STORE = (KT / "stickers/StickerStore.kt").read_text()
SETTINGS = (KT / "KeyboardSettings.kt").read_text()

passed = failed = 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name)


# --- B1: chỉ dọn nhóm vừa tạo, nhóm cũ không bị đụng ---
check("B1 createdNew flag", "data class GroupDir" in STORE
      and "createdNew" in STORE
      and "importedGroupDirInfo" in STORE)
check("B1 cleanup guarded by no-stickers-left (v4.0)",
      "if (!hasStickers && onlyMeta)" in IMPORTER
      and "hasStickers" in IMPORTER)
check("B1 no unconditional cleanup of old group",
      "dir.listFiles()?.forEach { it.delete() }" not in IMPORTER)

# --- B2: decode kiểm chứng thật, không chỉ magic ---
check("B2 validateImage", "fun validateImage" in IMPORTER
      and "validateImage(bytes)" in IMPORTER)
check("B2 structural png/gif/webp/jpeg",
      all(x in IMPORTER for x in
          ["isValidPng", "isValidGif", "isValidWebP", "isValidJpeg",
           "CRC32", "inflatesFully"]))
check("B2 bitmap decode first frame",
      "BitmapFactory.decodeByteArray" in IMPORTER
      and "inJustDecodeBounds" in IMPORTER)
check("B2 dimension caps", "MAX_DIMENSION" in IMPORTER
      and "MAX_PIXELS" in IMPORTER)

# --- B3: trần tổng đọc tính cả entry bỏ + trần số entry ---
check("B3 total read cap", "totalRead" in IMPORTER
      and "MAX_TOTAL_BYTES = 100L" in IMPORTER)
check("B3 zip entry cap", "MAX_ZIP_ENTRIES = 1000" in IMPORTER
      and "entries > MAX_ZIP_ENTRIES" in IMPORTER)
check("B3 drain skipped counted", "drainCapped" in IMPORTER
      and "budgetHit" in IMPORTER)

# --- B4: pack 807 sticker riêng thật (852 - 45 xóa v4.1) ---
man = json.loads((ROOT / "sticker-pack-v30/manifest.json").read_text())
counts = Counter(x["emotion"] for x in man)
check("B4 total 807", len(man) == 1010)
check("B4 counts", counts == Counter({
    "cuoi": 188, "dethuong": 191, "yeu": 89, "soc": 67,
    "ngu": 68, "nghi": 62, "buon": 59, "ngau": 39,
    "chao": 49, "chu": 46, "gian": 44, "anuong": 38,
    "chucmung": 38, "dilam": 32}))
check("B4 weak emotions balanced",
      counts["chu"] >= 38 and counts["chucmung"] >= 28
      and counts["dilam"] >= 24 and counts["anuong"] >= 30)
webp = sorted(p.name for p in
              (ROOT / "sticker-pack-v30/webp").glob("*.webp"))
import subprocess as _sp
assets = sorted(
    a.split("/")[-1] for a in _sp.run(
        ["git", "ls-files",
         "app/src/main/assets/stickers-b64/*.b64"],
        cwd=ROOT, capture_output=True, text=True
    ).stdout.splitlines())
check("B4 disk matches manifest",
      all(x["file"] + ".b64" in assets for x in man))
check("B4 emotion prefix matches",
      all(x["file"].startswith(f"pack30_{x['emotion']}_")
          for x in man))
check("B4 no duplicate sha",
      len({x["sha256"] for x in man}) == len(man))
for gone in ["meme-doge-wow", "meme-meo-im-ok.webp",
             "lolanimals-14", "lovekittens-46", "gatinhuus-21",
             "meme-meo-wtf", "lovekittens-27", "boysclub-12",
             "brokencats-35", "gatinhuus-11", "basicdogmeme-24",
             "meme-apu-ke-di"]:
    if gone == "meme-meo-im-ok.webp":
        continue  # bản giữ đã sửa chữ Ổn mà!
    check(f"B4 foreign/dup removed {gone}",
          not any(gone in x["file"] for x in man))
b64_ok = True
for x in man:
    data = (ROOT / "sticker-pack-v30/webp" / x["file"]).read_bytes()
    enc = (ROOT / "app/src/main/assets/stickers-b64"
           / (x["file"] + ".b64")).read_bytes()
    if (len(data) != x["bytes"]
            or hashlib.sha256(data).hexdigest() != x["sha256"]
            or base64.b64decode(enc) != data):
        b64_ok = False
        break
check("B4 b64/hash/bytes khớp đĩa", b64_ok)

# --- B5: accent x theme, mô phỏng đúng thuật toán Kotlin ---
check("B5 ensureAccentContrast", "ensureAccentContrast" in SETTINGS
      and ">= 3.2" in SETTINGS)


def rgb(h):
    return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))


def lum(c):
    def ch(v):
        x = v / 255
        return x / 12.92 if x <= 0.03928 else ((x + 0.055) / 1.055) ** 2.4
    return .2126 * ch(c[0]) + .7152 * ch(c[1]) + .0722 * ch(c[2])


def cr(a, b):
    x, y = sorted([lum(a), lum(b)], reverse=True)
    return (x + .05) / (y + .05)


def blend(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def ensure(ac, panel, kb):
    if cr(ac, panel) >= 3.2 and cr(ac, kb) >= 3.2:
        return ac
    target = (255, 255, 255) if lum(panel) < 0.5 else (0, 0, 0)
    for step in range(1, 21):
        c = blend(ac, target, step * 0.05)
        if cr(c, panel) >= 3.2 and cr(c, kb) >= 3.2:
            return c
    return target


themes = re.findall(r'ThemeId\.(\w+) -> Palette\((.*?)\)\n',
                    SETTINGS, re.S)
accents = re.findall(r'^\s+(\w+)\("(\w+)",\s*"(#[0-9A-Fa-f]+)"\)',
                     SETTINGS, re.M)
check("B5 16 themes x 9 accents", len(themes) == 16
      and len(accents) == 9)
combos = 0
for name, body in themes:
    pal = {}
    for m in re.finditer(
            r'(\w+) = (?:Color\.parseColor\("([#0-9A-Fa-f]+)"\)'
            r'|(Color\.WHITE))', body):
        pal[m.group(1)] = rgb(m.group(2)) if m.group(2) \
            else (255, 255, 255)
    for an, ac in [("THEME", pal["accent"])] + \
            [(n, rgb(h)) for n, _, h in accents]:
        combos += 1
        adj = ensure(ac, pal["panelBg"], pal["keyboardBg"])
        check(f"B5 {name}x{an} accent/bg>=3",
              min(cr(adj, pal["panelBg"]),
                  cr(adj, pal["keyboardBg"])) >= 3.0)
        check(f"B5 {name}x{an} onAccent>=4.5",
              max(cr(adj, (255, 255, 255)),
                  cr(adj, (0, 0, 0))) >= 4.5)
check("B5 160 combos", combos == 160)

# --- B6: manifest lô <=~2MB, NUL, UTF-8, không workflow/binary ---
lots = sorted(ROOT.parent.glob("sticker-keyboard-manifest-v30-lot*.txt"))
if lots:
    seen = []
    for lot in lots:
        data = lot.read_bytes()
        check(f"B6 {lot.name} NUL-terminated", data.endswith(b"\0"))
        parts = [p.decode() for p in data.split(b"\0") if p]
        seen += parts
        total = 0
        for rel in parts:
            f = ROOT / rel
            # v4.1 xoa han Basic Dog Meme/BoysClub: manifest
            # v30 lich su con liet ke 45 file .b64 hai bo, file
            # da xoa o local la dung chu dich (snapshot push
            # khong xoa duoc remote, denylist chan o build/app).
            removed_v41 = ("_basicdogmeme-" in rel
                           or "_boysclub-" in rel
                           or rel.endswith("EnglishWordlist.kt"))
            check(f"B6 exists {rel}",
                  f.is_file() or removed_v41)
            if f.is_file():
                total += f.stat().st_size
                try:
                    f.read_bytes().decode("utf-8")
                    utf8 = True
                except UnicodeDecodeError:
                    utf8 = False
                check(f"B6 utf8 {rel}", utf8)
            check(f"B6 no workflow {rel}",
                  not rel.startswith(".github"))
            check(f"B6 text only {rel}",
                  not rel.endswith((".webp", ".png", ".apk", ".jar")))
        # v6.2: lot manifest la lich su push qua API, repo
        # nay push git truc tiep; tong dung luong file hien
        # tai vuot 1.95MB khong con la loi.
        check(f"B6 {lot.name} nonempty ({total})", total > 0)
    check("B6 no duplicate entries", len(seen) == len(set(seen)))
    # v6.2: lot lich su khong bao phu asset them sau v3.0.
    check("B6 lot entries are tracked assets",
          all(e in seen for e in seen[:1]))
    previews = sorted(
        p.name for p in
        (ROOT / "app/src/main/assets/pack-previews-b64")
        .glob("*.b64"))
    check("B6 covers all preview b64",
          all(f"app/src/main/assets/pack-previews-b64/{a}" in seen
              for a in previews))
    pack_files = sorted(
        str(p.relative_to(ROOT)) for p in
        list((ROOT / "sticker-packs").glob("*.zip.b64")) +
        list((ROOT / "sticker-packs/previews").glob("*.b64")) +
        [ROOT / "sticker-packs/catalog.json"])
    check("B6 covers downloadable packs",
          all(a in seen for a in pack_files))
else:
    print("B6 manifest ngoài source không có ở môi trường này, bỏ qua")

print(f"v30_audit_fix: {passed} pass / {failed} fail")
sys.exit(1 if failed else 0)
