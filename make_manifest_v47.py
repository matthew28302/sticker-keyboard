#!/usr/bin/env python3
"""Sinh manifest push delta vòng v4.7 ngoài source
(~/workspace/sticker-keyboard-manifest-v47-lot*.txt):
NUL-delimited, text UTF-8, không workflow/binary/key/token,
mỗi lô <= 1,95 MB. Delta từ bản phát hành v4.6: sửa không gõ
tiếng Việt trong Firefox/trình duyệt theo rule tổng quát
(EditorFieldPolicy tách trục Telex/gợi ý/structured: URI thanh
địa chỉ bật Telex, NO_SUGGESTIONS chỉ tắt gợi ý, hint tìm kiếm
không tắt Telex; guard đuôi autocomplete; restartInput cùng ô
giữ buffer; editor từ chối composing thì commit-viết-lại;
tester fail 2 ca: DEL/vuốt/giữ không ăn đuôi autocomplete
bôi đen giết buffer (tiếng -> tiến, phân biệt bôi đen tay,
readopt qua đuôi), onStartInput cùng danh tính không kèm
onStartInputView giữ trạng thái viết-lại khi giữ buffer
không nhân đôi tiêtiếng),
version 33/4.7.
KHÔNG gồm update.json: file giữ nguyên bản v4.6 đã điền đầy
đủ SHA/size/URL trên main cho tới khi Release v4.7 sẵn sàng
mới push bản mới đã điền SHA riêng sau cùng (xem
OTA_RELEASE.md). Không gồm .github/workflows."""
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent
OUT = ROOT.parent
CAP = 1_950_000

FILES = [
    "STATUS.md",
    "app/build.gradle.kts",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "EditorFieldPolicy.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "ComposingEchoGuard.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "StickerKeyboardService.kt",
    "tests/firefox_v47_test.py",
    "tests/kotlin/FirefoxV47Harness.kt",
    "tests/kotlin/V31Harness.kt",
    "tests/tone_before_coda_v31_test.py",
    "tests/readopt_tone_v39_test.py",
    "make_manifest_v47.py",
]


def main():
    missing = [f for f in FILES if not (ROOT / f).is_file()]
    if missing:
        raise SystemExit(f"thiếu file: {missing}")
    if "update.json" in FILES:
        raise SystemExit(
            "update.json không đổi ở vòng v4.7, không đưa vào "
            "manifest (giữ bản v4.6 đã điền SHA trên main)")
    if len(FILES) != len(set(FILES)):
        raise SystemExit("manifest có file trùng")
    lots = []
    current = []
    current_bytes = 0
    for rel in FILES:
        data = (ROOT / rel).read_bytes()
        data.decode("utf-8")
        if rel.startswith(".github/"):
            raise SystemExit(f"không đưa workflow vào manifest: {rel}")
        if current and current_bytes + len(data) > CAP:
            lots.append((current, current_bytes))
            current = []
            current_bytes = 0
        current.append(rel)
        current_bytes += len(data)
    if current:
        lots.append((current, current_bytes))
    for old in OUT.glob("sticker-keyboard-manifest-v47-lot*.txt"):
        old.unlink()
    for index, (files, total) in enumerate(lots, 1):
        path = OUT / f"sticker-keyboard-manifest-v47-lot{index}.txt"
        path.write_bytes(
            b"\0".join(rel.encode() for rel in files) + b"\0")
        print(path.name, len(files), "files", total, "bytes")
    print("lots", len(lots), "entries", len(FILES))


if __name__ == "__main__":
    main()
