#!/usr/bin/env python3
"""Sinh manifest push delta vòng v4.8 ngoài source
(~/workspace/sticker-keyboard-manifest-v48-lot*.txt):
NUL-delimited, text UTF-8, không workflow/binary/key/token,
mỗi lô <= 1,95 MB. Delta từ bản phát hành v4.7: panel
sticker dễ ấn theo ảnh máy thật user "sắp xếp khó ấn"
(lưới 4 cột ô 94,5x77dp ở 390dp thay 6 cột nhỏ, panel
328dp = bàn phím + 1 hàng phím, chip/tab/danh mục/tìm/
xóa/quay lại vùng chạm >= 48dp, chip chữ 14 đệm 14 cách
nhau 8 min rộng 56, hàng chip cuộn ngang Gần đây/Ghim
đầu + chip đang chọn cuộn vào tầm nhìn, emoji 7 cột,
gợi ý thumb 64 nút đóng 48, clipboard 48, thumbnail theo
ô mới, tìm local tính lại hàng trọn), version 34/4.8.
KHÔNG gồm update.json: file giữ nguyên bản v4.7 đã điền
đầy đủ SHA/size/URL trên main cho tới khi Release v4.8
sẵn sàng mới push bản mới đã điền SHA riêng sau cùng
(xem OTA_RELEASE.md). Không gồm .github/workflows.
PNG render panel-v48-*.png là binary, chỉ để tester/parent
so ảnh user, không đưa vào manifest."""
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent
OUT = ROOT.parent
CAP = 1_950_000
BASE = "app/src/main/java/com/meowlish/stickerkeyboard/"

FILES = [
    "STATUS.md",
    "app/build.gradle.kts",
    BASE + "PanelGeometry.kt",
    BASE + "StickerKeyboardService.kt",
    BASE + "EmojiAdapter.kt",
    BASE + "clipboard/ClipboardAdapter.kt",
    BASE + "stickers/StickerAdapter.kt",
    BASE + "stickers/StickerGroups.kt",
    "app/src/main/res/layout/sticker_panel.xml",
    "app/src/main/res/layout/item_sticker.xml",
    "tests/panel_v48_test.py",
    "tests/kotlin/PanelV48Harness.kt",
    "sticker-pack-v48/render_panel_v48.py",
    "make_manifest_v48.py",
]


def main():
    missing = [f for f in FILES if not (ROOT / f).is_file()]
    if missing:
        raise SystemExit(f"thiếu file: {missing}")
    if "update.json" in FILES:
        raise SystemExit(
            "update.json không đổi ở vòng v4.8, không đưa vào "
            "manifest (giữ bản v4.7 đã điền SHA trên main)")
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
    for old in OUT.glob("sticker-keyboard-manifest-v48-lot*.txt"):
        old.unlink()
    for index, (files, total) in enumerate(lots, 1):
        path = OUT / f"sticker-keyboard-manifest-v48-lot{index}.txt"
        path.write_bytes(
            b"\0".join(rel.encode() for rel in files) + b"\0")
        print(path.name, len(files), "files", total, "bytes")
    print("lots", len(lots), "entries", len(FILES))


if __name__ == "__main__":
    main()
