#!/usr/bin/env python3
"""Sinh manifest push delta vòng v3.8 ngoài source
(~/workspace/sticker-keyboard-manifest-v38-lot1.txt):
NUL-delimited, text UTF-8, không workflow/binary/key/token,
một lô <= 1,95 MB. Delta từ bản phát hành v3.7: Telex thả dấu
tự do không vướng (đ đặt xen/sau nguyên âm/dấu/đuôi lướt/phụ âm
cuối dodori = đổi, mũ a/e/o sau phụ âm cuối/đuôi lướt cana =
cân/caia = câi, không autocorrect), bôi đen ấn phím xóa xóa
đúng vùng chọn mọi app (kể cả composing dở, giữ lặp, vuốt xóa
từ), version 24/3.8, test v3.8 + harness Kotlin + assert
version/update.json cập nhật ở các test cũ.
KHÔNG gồm update.json: file giữ nguyên bản v3.7 đã điền đầy đủ
SHA/size trên main cho tới khi Release v3.8 sẵn sàng mới push
bản mới đã điền SHA riêng sau cùng (xem OTA_RELEASE.md).
Không gồm .github/workflows."""
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent
OUT = ROOT.parent
CAP = 1_950_000

FILES = [
    "STATUS.md",
    "OTA_RELEASE.md",
    "app/build.gradle.kts",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "StickerKeyboardService.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/telex/"
    "TelexEngine.kt",
    "tests/free_telex_selection_v38_test.py",
    "tests/kotlin/FreeTelexV38Harness.kt",
    "tests/telex_test.py",
    "tests/english_corpus_test.py",
    "tests/elongation_v28_test.py",
    "tests/vietnamese_lock_v33_test.py",
    "tests/animated_sticker_test.py",
    "tests/audit_v25_fix_test.py",
    "tests/audit_v26_fix_test.py",
    "tests/audit_v29_final_fix_test.py",
    "tests/canvas_v26_test.py",
    "tests/clipboard_ota_v33_test.py",
    "tests/emoji_panel_v28_test.py",
    "tests/gif_compact_v34_test.py",
    "tests/gif_send_v35_test.py",
    "tests/keyboard_height_v32_test.py",
    "tests/ota_cache_v36_test.py",
    "tests/panel_geometry_v29_test.py",
    "tests/settings_test.py",
    "tests/sticker_tab_perf_v37_test.py",
    "tests/v30_test.py",
    "make_manifest_v38.py",
]


def main():
    missing = [f for f in FILES if not (ROOT / f).is_file()]
    if missing:
        raise SystemExit(f"thiếu file: {missing}")
    if "update.json" in FILES:
        raise SystemExit(
            "update.json không đổi ở vòng v3.8, không đưa vào "
            "manifest (giữ bản v3.7 đã điền SHA trên main)")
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
    for old in OUT.glob("sticker-keyboard-manifest-v38-lot*.txt"):
        old.unlink()
    path = OUT / "sticker-keyboard-manifest-v38-lot1.txt"
    path.write_bytes(b"\0".join(rel.encode() for rel in FILES) + b"\0")
    print(path.name, len(FILES), "files", total, "bytes")
    print("lots 1 entries", len(FILES))


if __name__ == "__main__":
    main()
