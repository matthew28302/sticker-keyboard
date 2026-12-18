#!/usr/bin/env python3
"""Sinh manifest push delta vòng v3.3 ngoài source
(~/workspace/sticker-keyboard-manifest-v33-lot*.txt):
NUL-delimited, text UTF-8, không workflow/binary, mỗi lô
<= 1,95 MB. Gồm clipboard lifecycle, OTA GitHub, chữ ký cố
định đọc secret, sửa gõ ddos = đó + khóa tiếng Việt
(TelexEngine + test/harness hồi quy), update.json mẫu 19/3.3 (để cuối cùng: push dở
không công bố bản mới trước code), test + assert version.
Không gồm .github/workflows (GitHub App không có quyền
Workflows; sửa qua web UI theo OTA_RELEASE.md)."""
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent
OUT = ROOT.parent
CAP = 1_950_000

FILES = [
    "STATUS.md",
    "OTA_RELEASE.md",
    ".gitignore",
    "app/build.gradle.kts",
    "app/src/main/AndroidManifest.xml",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "MainActivity.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "StickerKeyboardService.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "KeyboardSettings.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/clipboard/"
    "ClipboardHistory.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/clipboard/"
    "ClipboardImageHistory.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/update/"
    "UpdateManager.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "AnimatedImage.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "KlipyClient.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/telex/"
    "TelexEngine.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/telex/"
    "EnglishWordlist.kt",
    "app/src/main/res/layout/activity_main.xml",
    "app/src/main/res/values/strings.xml",
    "app/src/main/res/xml/file_paths.xml",
    "tests/clipboard_ota_v33_test.py",
    "tests/clipboard_test.py",
    "tests/completion_v29_test.py",
    "tests/kotlin/V33Harness.kt",
    "tests/animated_sticker_test.py",
    "tests/audit_v25_fix_test.py",
    "tests/audit_v26_fix_test.py",
    "tests/audit_v29_final_fix_test.py",
    "tests/canvas_v26_test.py",
    "tests/emoji_panel_v28_test.py",
    "tests/keyboard_height_v32_test.py",
    "tests/panel_geometry_v29_test.py",
    "tests/settings_test.py",
    "tests/v30_test.py",
    "tests/telex_test.py",
    "tests/vietnamese_lock_v33_test.py",
    "tests/english_corpus_test.py",
    "tests/kotlin/V31Harness.kt",
    "tests/kotlin/AuditV25Harness.kt",
    "tests/tone_coda_v27_test.py",
    "tests/tone_before_coda_v31_test.py",
    "tests/kotlin/AuditV29FinalHarness.kt",
    "tests/kotlin/V30Harness.kt",
    "make_manifest_v33.py",
    "update.json",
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
    for old in OUT.glob("sticker-keyboard-manifest-v33-lot*.txt"):
        old.unlink()
    for i, (lot, total) in enumerate(zip(lots, totals), 1):
        path = OUT / f"sticker-keyboard-manifest-v33-lot{i}.txt"
        path.write_bytes(
            b"\0".join(rel.encode() for rel in lot) + b"\0")
        print(path.name, len(lot), "files", total, "bytes")
    print("lots", len(lots),
          "entries", sum(len(lot) for lot in lots))


if __name__ == "__main__":
    main()
