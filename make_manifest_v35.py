#!/usr/bin/env python3
"""Sinh manifest push delta vòng v3.5 ngoài source
(~/workspace/sticker-keyboard-manifest-v35-lot1.txt):
NUL-delimited, text UTF-8, không workflow/binary/key/token,
một lô <= 1,95 MB. Delta từ bản phát hành v3.4: khai cache-path
gif-compact trong file_paths.xml (nguyên nhân gốc sticker động
gửi không được), Service CommitResult/Throwable/toast lỗi gửi,
KeyboardSettings STICKER_CACHE_DIRS, strings sticker_send_failed,
version 21/3.5, test v3.5 + sửa regex B3 + assert version cập
nhật, update.json 21/3.5 chưa điền SHA/size để cuối cùng
(push dở không công bố bản mới trước code; phát hành thật mới
điền SHA/size asset theo OTA_RELEASE.md).
Không gồm .github/workflows."""
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent
OUT = ROOT.parent
CAP = 1_950_000

FILES = [
    "STATUS.md",
    "app/build.gradle.kts",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "StickerKeyboardService.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "KeyboardSettings.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "stickers/StickerAlphaRepair.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "stickers/AnimatedGifResizer.kt",
    "app/src/main/res/xml/file_paths.xml",
    "app/src/main/res/values/strings.xml",
    "tests/gif_send_v35_test.py",
    "tests/sticker_alpha_repair_v35_test.py",
    "tests/kotlin/StickerAlphaRepairHarness.kt",
    "tests/audit_v25_fix_test.py",
    "tests/animated_sticker_test.py",
    "tests/audit_v26_fix_test.py",
    "tests/audit_v29_final_fix_test.py",
    "tests/canvas_v26_test.py",
    "tests/clipboard_ota_v33_test.py",
    "tests/emoji_panel_v28_test.py",
    "tests/gif_compact_v34_test.py",
    "tests/keyboard_height_v32_test.py",
    "tests/panel_geometry_v29_test.py",
    "tests/settings_test.py",
    "tests/v30_test.py",
    "make_manifest_v35.py",
    "update.json",
]


def main():
    missing = [f for f in FILES if not (ROOT / f).is_file()]
    if missing:
        raise SystemExit(f"thiếu file: {missing}")
    if FILES[-1] != "update.json":
        raise SystemExit("update.json phải là entry cuối")
    total = 0
    for rel in FILES:
        data = (ROOT / rel).read_bytes()
        data.decode("utf-8")
        if rel.startswith(".github/"):
            raise SystemExit(f"không đưa workflow vào manifest: {rel}")
        total += len(data)
    if total > CAP:
        raise SystemExit(f"manifest vượt trần 1 lô: {total} > {CAP}")
    for old in OUT.glob("sticker-keyboard-manifest-v35-lot*.txt"):
        old.unlink()
    path = OUT / "sticker-keyboard-manifest-v35-lot1.txt"
    path.write_bytes(b"\0".join(rel.encode() for rel in FILES) + b"\0")
    print(path.name, len(FILES), "files", total, "bytes")
    print("lots 1 entries", len(FILES))


if __name__ == "__main__":
    main()
