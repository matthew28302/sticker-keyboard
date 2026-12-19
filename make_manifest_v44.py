#!/usr/bin/env python3
"""Sinh manifest push delta vòng v4.4 ngoài source
(~/workspace/sticker-keyboard-manifest-v44-lot*.txt):
NUL-delimited, text UTF-8, không workflow/binary/key/token,
mỗi lô <= 1,95 MB. Delta từ bản phát hành v4.3: gom nhóm
sticker cha/con (8 nhóm cha drill-down một hàng chip), Bubu
& Dudu + Mochi Peach mỗi nhân vật một bộ gộp, sticker AI
đóng gói mặc định +203 (807 -> 1.010), dedupe trùng hệt
SHA-256 + gần trùng fingerprint 16x16 ngưỡng chặt ở nền có
cache, ghim hợp nhất giữ hai khóa prefs cũ, tìm bộ local
không dấu, version 30/4.4.
KHÔNG gồm update.json: file giữ nguyên bản v4.3 đã điền đầy
đủ SHA/size/URL trên main cho tới khi Release v4.4 sẵn sàng
mới push bản mới đã điền SHA riêng sau cùng (xem
OTA_RELEASE.md). Không gồm .github/workflows, không gồm
PNG render panel mock panel-v44-*.png (binary, chỉ để tester
so Gboard ở máy local)."""
import json
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent
OUT = ROOT.parent
CAP = 1_950_000

CODE_FILES = [
    "STATUS.md",
    "app/build.gradle.kts",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "StickerKeyboardService.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "KeyboardSettings.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "PanelGeometry.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "StickerStore.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "StickerGroups.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "StickerDedupe.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "AnimatedImage.kt",
    "app/src/main/res/values/strings.xml",
    "sticker-pack-v44/make_ai_bundled_v44.py",
    "sticker-pack-v44/render_panel_v44.py",
    "sticker-pack-v44/ai-bundled-manifest.json",
    "tests/sticker_groups_v44_test.py",
    "tests/kotlin/StickerGroupsV44Harness.kt",
    "tests/pinned_groups_v41_test.py",
    "tests/multi_zip_v40_test.py",
    "tests/sticker_tab_perf_v37_test.py",
    "tests/gif_mass_v42_test.py",
    "tests/panel_geometry_v29_test.py",
    "make_manifest_v44.py",
]

# 203 file b64 sticker AI đóng gói mới, rồi manifest nguồn
# sau cùng để asset về trước manifest khớp.
AI = json.loads(
    (ROOT / "sticker-pack-v44/ai-bundled-manifest.json")
    .read_text())
FILES = CODE_FILES + [
    f"app/src/main/assets/stickers-b64/{name}.b64"
    for name in AI["files"]
] + ["sticker-pack-v30/manifest.json"]


def main():
    missing = [f for f in FILES if not (ROOT / f).is_file()]
    if missing:
        raise SystemExit(f"thiếu file: {missing}")
    if "update.json" in FILES:
        raise SystemExit(
            "update.json không đổi ở vòng v4.4, không đưa vào "
            "manifest (giữ bản v4.3 đã điền SHA trên main)")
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
    for old in OUT.glob("sticker-keyboard-manifest-v44-lot*.txt"):
        old.unlink()
    for index, (files, total) in enumerate(lots, 1):
        path = OUT / f"sticker-keyboard-manifest-v44-lot{index}.txt"
        path.write_bytes(
            b"\0".join(rel.encode() for rel in files) + b"\0")
        print(path.name, len(files), "files", total, "bytes")
    print("lots", len(lots), "entries", len(FILES))


if __name__ == "__main__":
    main()
