#!/usr/bin/env python3
"""Sinh manifest push delta vòng v3.2 ngoài source
(~/workspace/sticker-keyboard-manifest-v32-lot*.txt):
NUL-delimited, text UTF-8, không workflow/binary, mỗi lô
<= 1,95 MB. Delta trên nền manifest v3.1: sửa 52 sticker lỗi
mép (20 đóng gói b64, Cinnamoroll zip.b64 + catalog version 2
+ preview, manifest các bộ) + script/manifest bộ import mới
"Đại dương biểu cảm" và script audit/sửa/hậu kiểm; kèm
code chiều cao phím chữ/ký tự không đổi (KeyboardCanvasView/
PanelGeometry), versionCode 18/3.2, test geometry mới và các
test cập nhật assert version. Sheet
AI-gen/zip/contact sheet là binary, không vào manifest (zip +
contact sheet ở ~/workspace/your_files/). catalog.json để
cuối cùng (push dở không trỏ file chưa có)."""
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = ROOT.parent
CAP = 1_950_000

BUNDLED_FIXED = [
    "pack30_anuong_ai-meo-an-pizza.webp",
    "pack30_gian_ai-meo-chi-tay-mang.webp",
    "pack30_gian_ai-meo-dam-chan.webp",
    "pack30_gian_ai-meo-doi-hon.webp",
    "pack30_yeu_ai-meo-mat-tim.webp",
    "pack30_cuoi_meme-pepe-cuoi-deu-2.webp",
    "pack30_dethuong_ai-meo-ngai-ngung.webp",
    "pack30_gian_ai-meo-boc-khoi.webp",
    "pack30_gian_ai-meo-cam-dep.webp",
    "pack30_yeu_ai-meo-om-tim.webp",
    "pack30_anuong_ai-meo-cafe-buon-ngu.webp",
    "pack30_anuong_ai-meo-dua-hau.webp",
    "pack30_anuong_ai-meo-kem.webp",
    "pack30_dethuong_dudu-dudu-18.webp",
    "pack30_yeu_ai-meo-hon-gio.webp",
    "pack30_yeu_ai-meo-tang-hoa.webp",
    "pack30_chu_ai-meo-bang-dung-nhan.webp",
    "pack30_anuong_ai-meo-dzo-dzo.webp",
    "pack30_chucmung_dudu-dudu-14.webp",
    "pack30_ngau_ai-gau-truc-kinh-ram.webp",
]

FILES = [
    "STATUS.md",
    "app/build.gradle.kts",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "KeyboardCanvasView.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "PanelGeometry.kt",
    "tests/keyboard_height_v32_test.py",
    "tests/animated_sticker_test.py",
    "tests/audit_v25_fix_test.py",
    "tests/audit_v26_fix_test.py",
    "tests/audit_v29_final_fix_test.py",
    "tests/canvas_v26_test.py",
    "tests/emoji_panel_v28_test.py",
    "tests/panel_geometry_v29_test.py",
    "tests/settings_test.py",
    "tests/v30_test.py",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "StickerPackCatalog.kt",
    "app/src/main/assets/pack-previews-b64/"
    "prev_cinnamoroll_2.webp.b64",
    "sticker-pack-v30/manifest.json",
    "sticker-pack-v30/cinnamoroll-manifest.json",
    "sticker-pack-v31/import-manifest.json",
    "sticker-pack-v32/audit_edge_fragments.py",
    "sticker-pack-v32/audit_peripheral.py",
    "sticker-pack-v32/audit_flat_cut.py",
    "sticker-pack-v32/fix_edge_fragments_v32.py",
    "sticker-pack-v32/make_import_pack_dai_duong.py",
    "sticker-pack-v32/verify_edge_clean.py",
    "sticker-pack-v32/make_manifest_v32.py",
    "sticker-pack-v32/import-manifest-dai-duong.json",
    "sticker-packs/previews/prev_cinnamoroll_2.webp.b64",
] + [f"app/src/main/assets/stickers-b64/{name}.b64"
     for name in BUNDLED_FIXED] + [
    "sticker-packs/cinnamoroll.zip.b64",
    "sticker-packs/catalog.json",
]


def main():
    missing = [f for f in FILES if not (ROOT / f).is_file()]
    if missing:
        raise SystemExit(f"thiếu file: {missing}")
    for rel in FILES:
        (ROOT / rel).read_bytes().decode("utf-8")
        if rel.startswith(".github/"):
            raise SystemExit(f"không đưa workflow vào manifest: {rel}")
    lots, current, current_bytes = [], [], 0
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
    for old in OUT.glob("sticker-keyboard-manifest-v32-lot*.txt"):
        old.unlink()
    for i, (lot, total) in enumerate(zip(lots, totals), 1):
        path = OUT / f"sticker-keyboard-manifest-v32-lot{i}.txt"
        path.write_bytes(
            b"\0".join(rel.encode() for rel in lot) + b"\0")
        print(path.name, len(lot), "files", total, "bytes")
    print("lots", len(lots),
          "entries", sum(len(lot) for lot in lots))


if __name__ == "__main__":
    main()
