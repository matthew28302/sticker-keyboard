#!/usr/bin/env python3
"""Sinh manifest push delta vòng v4.1 ngoài source
(~/workspace/sticker-keyboard-manifest-v41-lot1.txt):
NUL-delimited, text UTF-8, không workflow/binary/key/token,
một lô <= 1,95 MB. Delta từ bản phát hành v4.0: ghim bộ/nhóm
sticker lên đầu hàng chip (nhấn giữ chip tab Sticker cả bộ
đóng gói/tải thêm + tab Của tôi nhóm nhập/Tự tạo, dấu 📌,
ghim mới nhất trước nhất, bỏ ghim về vị trí tự nhiên, nhớ
SharedPreferences qua khởi động lại, bộ ghim đầu hàng là bộ
mặc định) + xóa hẳn Basic Dog Meme (30) và BoysClub (15)
khỏi bộ đóng gói (807 sticker/25 bộ còn lại), version 27/4.1,
test assert version/update.json/tổng đóng gói cập nhật ở các
test cũ + test ghim/xóa bộ mới.
KHÔNG gồm update.json: file giữ nguyên bản v4.0 đã điền đầy
đủ SHA/size trên main cho tới khi Release v4.1 sẵn sàng mới
push bản mới đã điền SHA riêng sau cùng (xem OTA_RELEASE.md).
Không gồm .github/workflows.
File đã xóa ở local (45 .b64 trong stickers-b64 + 45 webp
nguồn sticker-pack-v30/webp của hai bộ) KHÔNG nằm trong
manifest: snapshot push không xóa được file trên remote nên
manifest text không phản ánh được việc xóa file. Cơ chế thay
thế nằm trong các file của manifest này: denylist
_basicdogmeme-/_boysclub- ở app/build.gradle.kts (không giải
mã file .b64 sót trên remote vào APK) + StickerStore
isBundledName/isRemovedBundledName (loại khỏi danh sách/chip/
gợi ý, dọn file đã copy trên máy) + manifest.json nguồn ghi
đè bản 807 mục. Remote còn file .b64/webp của hai bộ tới khi
xóa tay trên GitHub/git thật, nhưng APK/app không hiện nữa."""
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent
OUT = ROOT.parent
CAP = 1_950_000

FILES = [
    "STATUS.md",
    "app/build.gradle.kts",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "KeyboardSettings.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "StickerKeyboardService.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "PinnedStickerGroups.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "StickerStore.kt",
    "app/src/main/res/values/strings.xml",
    "sticker-pack-v30/manifest.json",
    "sticker-pack-v30/make_pack_v30.py",
    "tests/pinned_groups_v41_test.py",
    "tests/kotlin/PinnedGroupsV41Harness.kt",
    "tests/animated_sticker_test.py",
    "tests/audit_v25_fix_test.py",
    "tests/audit_v26_fix_test.py",
    "tests/audit_v29_final_fix_test.py",
    "tests/canvas_v26_test.py",
    "tests/clipboard_ota_v33_test.py",
    "tests/emoji_panel_v28_test.py",
    "tests/free_telex_selection_v38_test.py",
    "tests/gif_compact_v34_test.py",
    "tests/gif_send_v35_test.py",
    "tests/keyboard_height_v32_test.py",
    "tests/multi_zip_v40_test.py",
    "tests/kotlin/multi_zip_v40_harness.kt",
    "tests/kotlin/EmojiSuggestHarness.kt",
    "tests/ota_cache_v36_test.py",
    "tests/panel_geometry_v29_test.py",
    "tests/settings_sections_v39_test.py",
    "tests/settings_test.py",
    "tests/sticker_alpha_repair_v35_test.py",
    "tests/sticker_tab_perf_v37_test.py",
    "tests/v30_audit_fix_test.py",
    "tests/v30_packs_test.py",
    "tests/v30_test.py",
    "make_manifest_v41.py",
]


def main():
    missing = [f for f in FILES if not (ROOT / f).is_file()]
    if missing:
        raise SystemExit(f"thiếu file: {missing}")
    if "update.json" in FILES:
        raise SystemExit(
            "update.json không đổi ở vòng v4.1, không đưa vào "
            "manifest (giữ bản v4.0 đã điền SHA trên main)")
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
    for old in OUT.glob("sticker-keyboard-manifest-v41-lot*.txt"):
        old.unlink()
    path = OUT / "sticker-keyboard-manifest-v41-lot1.txt"
    path.write_bytes(b"\0".join(rel.encode() for rel in FILES) + b"\0")
    print(path.name, len(FILES), "files", total, "bytes")
    print("lots 1 entries", len(FILES))


if __name__ == "__main__":
    main()
