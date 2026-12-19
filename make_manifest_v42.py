#!/usr/bin/env python3
"""Sinh manifest push delta vòng v4.2 ngoài source
(~/workspace/sticker-keyboard-manifest-v42-lot1.txt):
NUL-delimited, text UTF-8, không workflow/binary/key/token,
một lô <= 1,95 MB. Delta từ bản phát hành v4.1: sửa hàng loạt
GIF/sticker gửi đơ, nền trắng/đen, to chiếm tin nhắn, mất
trong suốt/chuyển động ở mọi nguồn import/đóng gói/tải thêm/
KLIPY/clipboard/share dự phòng. GIF gửi bản động cạnh dài tối
đa 240px trong suốt, giữ frame/delay/loop/alpha; resize lỗi
thử 160px rồi gửi GIF gốc động thay vì hạ tĩnh PNG; WebP/APNG
động chuyển GIF (WhatsApp giữ WebP sticker gốc <=512px); GIF
không loop/loop hữu hạn re-encode loop vô hạn, frame đầu trống
xoay vòng, delay sàn 20ms, GIF nhiều frame subsample gộp
delay, GIF >16MB quét block nhận diện động; sticker tĩnh nền
đục đồng nhất tách nền; app không nhận MIME động thì clipboard
chính file động; clipboard ảnh động qua cùng đường compact;
share kèm ClipData cấp quyền đọc URI; KLIPY tiny tĩnh không
dừng sớm mà thử tiếp bản thường có thể động; cache compact
khóa mới _240_v42loop. Gộp sửa xóa ký tự xong gõ lại vướng
tiếng Việt (video nhawsc: khóa literal backspace mở lại
Telex khi buffer về âm tiết Việt, token lạ/token dài giữ
literal). Version 28/4.2, test hàng loạt GIF
Donut thật + synthetic loop/blank-first/delay/nền đục/250
frame/WebP/APNG động + assert version/update.json cập nhật ở
các test cũ.
KHÔNG gồm update.json: file giữ nguyên bản v4.1 đã điền đầy
đủ SHA/size trên main cho tới khi Release v4.2 sẵn sàng mới
push bản mới đã điền SHA riêng sau cùng (xem OTA_RELEASE.md).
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
    "app/src/main/java/com/meowlish/stickerkeyboard/telex/"
    "TelexEngine.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "AnimatedGifResizer.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "AnimatedImage.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "AnimatedToGif.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "StickerAlphaRepair.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "KlipyClient.kt",
    "tests/gif_mass_v42_test.py",
    "tests/kotlin/GifMassV42Harness.kt",
    "tests/backspace_retype_v42_test.py",
    "tests/kotlin/BackspaceRetypeV42Harness.kt",
    "tests/telex_test.py",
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
    "tests/ota_cache_v36_test.py",
    "tests/panel_geometry_v29_test.py",
    "tests/pinned_groups_v41_test.py",
    "tests/settings_sections_v39_test.py",
    "tests/settings_test.py",
    "tests/sticker_alpha_repair_v35_test.py",
    "tests/sticker_send_plan_test.py",
    "tests/sticker_tab_perf_v37_test.py",
    "tests/v30_test.py",
    "make_manifest_v42.py",
]


def main():
    missing = [f for f in FILES if not (ROOT / f).is_file()]
    if missing:
        raise SystemExit(f"thiếu file: {missing}")
    if "update.json" in FILES:
        raise SystemExit(
            "update.json không đổi ở vòng v4.2, không đưa vào "
            "manifest (giữ bản v4.1 đã điền SHA trên main)")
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
    for old in OUT.glob("sticker-keyboard-manifest-v42-lot*.txt"):
        old.unlink()
    path = OUT / "sticker-keyboard-manifest-v42-lot1.txt"
    path.write_bytes(b"\0".join(rel.encode() for rel in FILES) + b"\0")
    print(path.name, len(FILES), "files", total, "bytes")
    print("lots 1 entries", len(FILES))


if __name__ == "__main__":
    main()
