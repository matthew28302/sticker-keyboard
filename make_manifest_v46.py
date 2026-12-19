#!/usr/bin/env python3
"""Sinh manifest push delta vòng v4.6 ngoài source
(~/workspace/sticker-keyboard-manifest-v46-lot*.txt):
NUL-delimited, text UTF-8, không workflow/binary/key/token,
mỗi lô <= 1,95 MB. Delta từ bản phát hành v4.5: sửa rule
tổng quát phím hủy dấu là phím chức năng (pussh=push video
user, audit s/f/r/x/j + mũ/móc/đ, không vá riêng push),
version 32/4.6.
KHÔNG gồm update.json: file giữ nguyên bản v4.5 đã điền đầy
đủ SHA/size/URL trên main cho tới khi Release v4.6 sẵn sàng
mới push bản mới đã điền SHA riêng sau cùng (xem
OTA_RELEASE.md). Không gồm .github/workflows."""
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent
OUT = ROOT.parent
CAP = 1_950_000

FILES = [
    "STATUS.md",
    "app/build.gradle.kts",
    "app/src/main/java/com/meowlish/stickerkeyboard/telex/"
    "TelexEngine.kt",
    "tests/telex_test.py",
    "tests/tone_cancel_v46_test.py",
    "tests/kotlin/ToneCancelV46Harness.kt",
    "tests/english_corpus_test.py",
    "tests/english_it_v45_test.py",
    "tests/kotlin/EnglishItV45Harness.kt",
    "make_manifest_v46.py",
]


def main():
    missing = [f for f in FILES if not (ROOT / f).is_file()]
    if missing:
        raise SystemExit(f"thiếu file: {missing}")
    if "update.json" in FILES:
        raise SystemExit(
            "update.json không đổi ở vòng v4.6, không đưa vào "
            "manifest (giữ bản v4.5 đã điền SHA trên main)")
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
    for old in OUT.glob("sticker-keyboard-manifest-v46-lot*.txt"):
        old.unlink()
    for index, (files, total) in enumerate(lots, 1):
        path = OUT / f"sticker-keyboard-manifest-v46-lot{index}.txt"
        path.write_bytes(
            b"\0".join(rel.encode() for rel in files) + b"\0")
        print(path.name, len(files), "files", total, "bytes")
    print("lots", len(lots), "entries", len(FILES))


if __name__ == "__main__":
    main()
