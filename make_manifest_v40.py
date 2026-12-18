#!/usr/bin/env python3
"""Sinh manifest push delta vòng v4.0 ngoài source
(~/workspace/sticker-keyboard-manifest-v40-lot1.txt):
NUL-delimited, text UTF-8, không workflow/binary/key/token,
một lô <= 1,95 MB. Delta từ bản phát hành v3.9: nhập nhiều
file zip cùng lúc mỗi zip một nhóm riêng tự đặt tên theo tên
file (OpenMultipleDocuments, nhập tuần tự, tiến độ + tổng kết
từng file/nhóm, lỗi một file không chặn file khác, không
nhóm rỗng, trùng gộp không nhân đôi/ghi đè), bỏ hẳn chip
chia theo cảm xúc khỏi tab Sticker/thẻ bộ tải thêm, nhóm
theo tên bộ sticker (bộ đóng gói 27 bộ tên thật/nhân vật,
AI gen tự đặt tên Meowlish AI, bộ tải thêm/import theo tên
bộ/nhóm), version 26/4.0, test assert version/update.json/
nhãn bộ cập nhật ở các test cũ + test multi-zip của tester.
KHÔNG gồm update.json: file giữ nguyên bản v3.9 đã điền đầy
đủ SHA/size trên main cho tới khi Release v4.0 sẵn sàng mới
push bản mới đã điền SHA riêng sau cùng (xem OTA_RELEASE.md).
Không gồm .github/workflows."""
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent
OUT = ROOT.parent
CAP = 1_950_000

FILES = [
    "STATUS.md",
    "app/build.gradle.kts",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "MainActivity.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "StickerKeyboardService.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "StickerImporter.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "StickerStore.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "StickerPackDownloader.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "StickerPackCatalog.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "StickerAdapter.kt",
    "app/src/main/res/values/strings.xml",
    "sticker-pack-v30/make_downloadable_packs.py",
    "sticker-pack-v30/make_cinnamoroll_pack.py",
    "tests/multi_zip_v40_test.py",
    "tests/kotlin/multi_zip_v40_harness.kt",
    "tests/import_zip_name_v39_test.py",
    "tests/animated_sticker_test.py",
    "tests/audit_v25_fix_test.py",
    "tests/audit_v26_fix_test.py",
    "tests/audit_v29_final_fix_test.py",
    "tests/canvas_v26_test.py",
    "tests/clipboard_ota_v33_test.py",
    "tests/emoji_panel_v28_test.py",
    "tests/free_telex_selection_v38_test.py",
    "tests/gif_compact_v34_test.py",
    "tests/gif_send_v35_test.py",
    "tests/keyboard_height_v32_test.py",
    "tests/ota_cache_v36_test.py",
    "tests/panel_geometry_v29_test.py",
    "tests/settings_sections_v39_test.py",
    "tests/settings_test.py",
    "tests/sticker_tab_perf_v37_test.py",
    "tests/v30_test.py",
    "tests/v30_audit_fix_test.py",
    "make_manifest_v40.py",
]


def main():
    missing = [f for f in FILES if not (ROOT / f).is_file()]
    if missing:
        raise SystemExit(f"thiếu file: {missing}")
    if "update.json" in FILES:
        raise SystemExit(
            "update.json không đổi ở vòng v4.0, không đưa vào "
            "manifest (giữ bản v3.9 đã điền SHA trên main)")
    if len(FILES) != len(set(FILES)):
        raise SystemExit("manifest có file trùng")
    total = 0
    for rel in FILES:
        data = (ROOT / rel).read_bytes()
        data.decode("utf-8")
        if rel.startswith(".github/"):
            raise SystemExit(f"không đưa workflow vào manifest: {rel}")
        total += len(data)
    if total > CAP:
        raise SystemExit(f"manifest vượt trần 1 lô: {total} > {CAP}")
    for old in OUT.glob("sticker-keyboard-manifest-v40-lot*.txt"):
        old.unlink()
    path = OUT / "sticker-keyboard-manifest-v40-lot1.txt"
    path.write_bytes(b"\0".join(rel.encode() for rel in FILES) + b"\0")
    print(path.name, len(FILES), "files", total, "bytes")
    print("lots 1 entries", len(FILES))


if __name__ == "__main__":
    main()
