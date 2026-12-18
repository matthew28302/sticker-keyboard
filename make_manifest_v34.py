#!/usr/bin/env python3
"""Sinh manifest push delta vòng v3.4 ngoài source
(~/workspace/sticker-keyboard-manifest-v34-lot1.txt):
NUL-delimited, text UTF-8, không workflow/binary/key/token,
một lô <= 1,95 MB. Gồm đường gửi GIF động nhỏ gọn 240px +
trong suốt (AnimatedGifResizer mới, planner/MediaMime/KLIPY/
Service), Telex chỉ tiếng Việt bỏ hẳn từ điển Anh
(TelexEngine, xóa EnglishWordlist.kt trên repo khi push +
mirror/test telex/vietnamese_lock/english_corpus/tone_coda/
tone_before_coda/elongation + harness AuditV25/V31/V30/V28/
FastTyping), version 20/3.4, test
v3.4 + assert version/hành vi cập nhật, update.json 20/3.4
chưa điền SHA/size để cuối cùng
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
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "AnimatedGifResizer.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "StickerSendPlanner.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "MediaMime.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "KlipyClient.kt",
    "app/src/main/res/values/strings.xml",
    "tests/gif_compact_v34_test.py",
    "tests/sticker_send_plan_test.py",
    "tests/animated_sticker_test.py",
    "tests/audit_v29_final_fix_test.py",
    "tests/v30_test.py",
    "tests/clipboard_ota_v33_test.py",
    "tests/audit_v25_fix_test.py",
    "tests/audit_v26_fix_test.py",
    "tests/canvas_v26_test.py",
    "tests/emoji_panel_v28_test.py",
    "tests/keyboard_height_v32_test.py",
    "tests/panel_geometry_v29_test.py",
    "tests/settings_test.py",
    "tests/kotlin/AuditV29FinalHarness.kt",
    "tests/kotlin/GifCompactV34Harness.kt",
    "tests/kotlin/KlipyAnimatedR2Harness.kt",
    "tests/kotlin/stubs/ContextStub.kt",
    "tests/kotlin/stubs/JsonStub.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/telex/"
    "TelexEngine.kt",
    "tests/telex_test.py",
    "tests/vietnamese_lock_v33_test.py",
    "tests/english_corpus_test.py",
    "tests/tone_coda_v27_test.py",
    "tests/tone_before_coda_v31_test.py",
    "tests/elongation_v28_test.py",
    "tests/kotlin/AuditV25Harness.kt",
    "tests/kotlin/V31Harness.kt",
    "tests/kotlin/V30Harness.kt",
    "tests/kotlin/V28Harness.kt",
    "tests/kotlin/FastTypingV29Harness.kt",
    "tests/kotlin/FastTypingBench.kt",
    "make_manifest_v34.py",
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
    for old in OUT.glob("sticker-keyboard-manifest-v34-lot*.txt"):
        old.unlink()
    path = OUT / "sticker-keyboard-manifest-v34-lot1.txt"
    path.write_bytes(b"\0".join(rel.encode() for rel in FILES) + b"\0")
    print(path.name, len(FILES), "files", total, "bytes")
    print("lots 1 entries", len(FILES))


if __name__ == "__main__":
    main()
