#!/usr/bin/env python3
"""Sinh manifest push v3.1 delta ngoài source
(~/workspace/sticker-keyboard-manifest-v31-lot*.txt):
NUL-delimited, text UTF-8, không workflow/binary, mỗi lô tổng
dung lượng file <= 1,95 MB. Delta trên nền v3.0 đã push/build
(user đã test v3.0 máy thật): chỉ file đổi/thêm ở vòng v3.1 —
code gõ/echo, test, STATUS, script + manifest bộ sticker
import. Sheet AI-gen/zip/contact sheet là binary, không vào
manifest (zip + contact sheet nằm ở ~/workspace/your_files/).
"""
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = ROOT.parent
CAP = 1_950_000

FILES = [
    "STATUS.md",
    "app/build.gradle.kts",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "ComposingEchoGuard.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "StickerKeyboardService.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/telex/"
    "EnglishWordlist.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/telex/"
    "TelexEngine.kt",
    "sticker-pack-v31/import-manifest.json",
    "sticker-pack-v31/make_import_pack_v31.py",
    "sticker-pack-v31/make_manifest_v31.py",
    "tests/animated_sticker_test.py",
    "tests/audit_v25_fix_test.py",
    "tests/audit_v26_fix_test.py",
    "tests/audit_v29_final_fix_test.py",
    "tests/canvas_v26_test.py",
    "tests/emoji_panel_v28_test.py",
    "tests/kotlin/V31Harness.kt",
    "tests/panel_geometry_v29_test.py",
    "tests/settings_test.py",
    "tests/telex_test.py",
    "tests/tone_before_coda_v31_test.py",
    "tests/v30_test.py",
]


def main():
    missing = [f for f in FILES if not (ROOT / f).is_file()]
    if missing:
        raise SystemExit(f"thiếu file: {missing}")
    for rel in FILES:
        data = (ROOT / rel).read_bytes()
        data.decode("utf-8")  # chỉ text UTF-8
        if rel.startswith(".github/"):
            raise SystemExit(f"không đưa workflow vào manifest: {rel}")
    lots = []
    current, current_bytes = [], 0
    for rel in FILES:
        size = (ROOT / rel).stat().st_size
        if size > CAP:
            raise SystemExit(f"file vượt trần lô: {rel} {size}")
        if current and current_bytes + size > CAP:
            lots.append(current)
            current, current_bytes = [], 0
        current.append(rel)
        current_bytes += size
    if current:
        lots.append(current)
    totals = [sum((ROOT / rel).stat().st_size for rel in lot)
              for lot in lots]
    for i, total in enumerate(totals, 1):
        if total > CAP:
            raise SystemExit(f"lô {i} vượt trần: {total}")
    for old in OUT.glob("sticker-keyboard-manifest-v31-lot*.txt"):
        old.unlink()
    for i, (lot, total) in enumerate(zip(lots, totals), 1):
        path = OUT / f"sticker-keyboard-manifest-v31-lot{i}.txt"
        path.write_bytes(
            b"\0".join(rel.encode() for rel in lot) + b"\0")
        print(path.name, len(lot), "files", total, "bytes")
    print("lots", len(lots),
          "entries", sum(len(lot) for lot in lots))


if __name__ == "__main__":
    main()
