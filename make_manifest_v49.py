#!/usr/bin/env python3
"""Sinh manifest push delta vòng v4.9 ngoài source
(~/workspace/sticker-keyboard-manifest-v49-lot*.txt):
NUL-delimited, text UTF-8, không workflow/binary/key/token,
mỗi lô <= 1,95 MB. Delta từ bản phát hành v4.8: sửa
affuck theo video máy thật (a->à->af->affu->affuck muốn
afuck) theo rule tổng quát đuôi nguyên âm + ck/tch/dge
không thể là chính tả Anh của chữ đôi thật nên phím hủy
dấu là phím chức năng không hồi chữ, mọi dấu s/f/r/x/j
kể cả nguyên âm đuôi không ghép cụm Việt (affeck/essack/
uffuck), chữ đôi thật đuôi mơ hồ giữ nguyên văn
(office/mission/coffee/effect/missing), audit w/dd,
thả dấu tự do/xóa-gõ lại, version 35/4.9.
KHÔNG gồm update.json: file giữ nguyên bản v4.8 đã điền
đầy đủ SHA/size/URL trên main cho tới khi Release v4.9
sẵn sàng mới push bản mới đã điền SHA riêng sau cùng
(xem OTA_RELEASE.md). Không gồm .github/workflows."""
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent
OUT = ROOT.parent
CAP = 1_950_000
BASE = "app/src/main/java/com/meowlish/stickerkeyboard/"

FILES = [
    "STATUS.md",
    "app/build.gradle.kts",
    BASE + "telex/TelexEngine.kt",
    "tests/telex_test.py",
    "tests/tone_cancel_v49_test.py",
    "tests/kotlin/ToneCancelV49Harness.kt",
    "make_manifest_v49.py",
]


def main():
    missing = [f for f in FILES if not (ROOT / f).is_file()]
    if missing:
        raise SystemExit(f"thiếu file: {missing}")
    if "update.json" in FILES:
        raise SystemExit(
            "update.json không đổi ở vòng v4.9, không đưa vào "
            "manifest (giữ bản v4.8 đã điền SHA trên main)")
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
    for old in OUT.glob("sticker-keyboard-manifest-v49-lot*.txt"):
        old.unlink()
    for index, (files, total) in enumerate(lots, 1):
        path = OUT / f"sticker-keyboard-manifest-v49-lot{index}.txt"
        path.write_bytes(
            b"\0".join(rel.encode() for rel in files) + b"\0")
        print(path.name, len(files), "files", total, "bytes")
    print("lots", len(lots), "entries", len(FILES))


if __name__ == "__main__":
    main()
