#!/usr/bin/env python3
"""Sinh manifest push delta vòng v4.5 ngoài source
(~/workspace/sticker-keyboard-manifest-v45-lot*.txt):
NUL-delimited, text UTF-8, không workflow/binary/key/token,
mỗi lô <= 1,95 MB. Delta từ bản phát hành v4.4: gộp Peach
Goma vào Mochi Peach (cùng nhân vật, 110+138=248) + alias
Mofusand 1+2/Milk & Mocha/Pusheen/Capoo/Cinnamoroll/
Chiikawa, import thủ công chỉ ở tab Của tôi (bộ có sẵn chỉ
ở tab Sticker, tìm theo phạm vi tab), nhóm Gần đây đầu hàng
cha (sticker vừa gửi, trần 60, nhớ qua restart), chip bộ con
tên ngắn bỏ số/badge, version 31/4.5.
KHÔNG gồm update.json: file giữ nguyên bản v4.4 đã điền đầy
đủ SHA/size/URL trên main cho tới khi Release v4.5 sẵn sàng
mới push bản mới đã điền SHA riêng sau cùng (xem
OTA_RELEASE.md). Không gồm .github/workflows, không gồm PNG
render panel mock panel-v45-*.png (binary, chỉ để tester so
ở máy local)."""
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
    "PanelGeometry.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "StickerGroups.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "RecentStickers.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "StickerDedupe.kt",
    "app/src/main/res/values/strings.xml",
    "sticker-pack-v45/render_panel_v45.py",
    "sticker-pack-v45/audit_merge_v45.py",
    "tests/sticker_groups_v45_test.py",
    "tests/kotlin/StickerGroupsV45Harness.kt",
    "tests/sticker_groups_v44_test.py",
    "tests/kotlin/StickerGroupsV44Harness.kt",
    "tests/pinned_groups_v41_test.py",
    "tests/multi_zip_v40_test.py",
    "tests/sticker_tab_perf_v37_test.py",
    "tests/gif_mass_v42_test.py",
    "tests/panel_geometry_v29_test.py",
    "app/src/main/java/com/meowlish/stickerkeyboard/telex/TelexEngine.kt",
    "tests/english_it_v45_test.py",
    "tests/kotlin/EnglishItV45Harness.kt",
    "tests/telex_test.py",
    "tests/english_corpus_test.py",
    "make_manifest_v45.py",
]


def main():
    missing = [f for f in FILES if not (ROOT / f).is_file()]
    if missing:
        raise SystemExit(f"thiếu file: {missing}")
    if "update.json" in FILES:
        raise SystemExit(
            "update.json không đổi ở vòng v4.5, không đưa vào "
            "manifest (giữ bản v4.4 đã điền SHA trên main)")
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
    for old in OUT.glob("sticker-keyboard-manifest-v45-lot*.txt"):
        old.unlink()
    for index, (files, total) in enumerate(lots, 1):
        path = OUT / f"sticker-keyboard-manifest-v45-lot{index}.txt"
        path.write_bytes(
            b"\0".join(rel.encode() for rel in files) + b"\0")
        print(path.name, len(files), "files", total, "bytes")
    print("lots", len(lots), "entries", len(FILES))


if __name__ == "__main__":
    main()
