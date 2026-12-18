#!/usr/bin/env python3
"""Sinh manifest push delta sửa lỗi compile v3.7 ngoài source
(~/workspace/sticker-keyboard-manifest-v37-fix-lot1.txt):
NUL-delimited, text UTF-8, không workflow/binary/key/token,
một lô <= 1,95 MB. Delta trên bản v3.7 đã push (CI run
50303416116 FAIL Unresolved reference dontTransition ở
StickerAdapter.kt:167 và 266): sửa đúng API Glide 4.16
transition(DrawableTransitionOptions().dontTransition()) ở
bind + preload (dontTransition là method của TransitionOptions,
không phải RequestBuilder; tuyệt đối không dontAnimate để giữ
preview GIF/WebP động), assert test khóa API đúng, STATUS ghi
CI fail + nguyên nhân. KHÔNG gồm update.json: file giữ nguyên
bản v3.6 đã điền SHA/size trên main cho tới khi Release v3.7
sẵn sàng mới push bản mới đã điền SHA riêng sau cùng (xem
OTA_RELEASE.md). Không gồm .github/workflows."""
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent
OUT = ROOT.parent
CAP = 1_950_000

FILES = [
    "STATUS.md",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "StickerAdapter.kt",
    "tests/sticker_tab_perf_v37_test.py",
    "tests/perf_hotpath_test.py",
    "make_manifest_v37_fix.py",
]


def main():
    missing = [f for f in FILES if not (ROOT / f).is_file()]
    if missing:
        raise SystemExit(f"thiếu file: {missing}")
    if "update.json" in FILES:
        raise SystemExit(
            "update.json không đổi ở vòng sửa v3.7, không đưa vào "
            "manifest (giữ bản v3.6 đã điền SHA trên main)")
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
    for old in OUT.glob("sticker-keyboard-manifest-v37-fix-lot*.txt"):
        old.unlink()
    path = OUT / "sticker-keyboard-manifest-v37-fix-lot1.txt"
    path.write_bytes(b"\0".join(rel.encode() for rel in FILES) + b"\0")
    print(path.name, len(FILES), "files", total, "bytes")
    print("lots 1 entries", len(FILES))


if __name__ == "__main__":
    main()
