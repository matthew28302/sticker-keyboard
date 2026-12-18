#!/usr/bin/env python3
"""Sinh manifest push delta vòng v3.9 ngoài source
(~/workspace/sticker-keyboard-manifest-v39-lot1.txt):
NUL-delimited, text UTF-8, không workflow/binary/key/token,
một lô <= 1,95 MB. Delta từ bản phát hành v3.8: rà nguyên nhân
Realme báo "Developer identity not verified" (package + khóa ký
chưa đăng ký với nhà phát triển đã xác minh ngoài APK; chuẩn hóa
metadata release isDebuggable=false/description/cleartext tắt,
không giả xác minh, không đổi applicationId/khóa ký), cài đặt
trong app chia 7 mục mở từng phần + Back/quay lại/deep link,
cài đặt tại bàn phím chia 5 tab từng phần, emoji gợi ý sticker
gửi xong tự xóa đúng emoji kích hoạt, ánh xạ gợi ý đúng chủ đề
toàn bộ emoji (😋 ăn ngon -> anuong/yummy), thêm dấu thoải mái
vào chữ đã chốt sau xóa cách/di chuyển con trỏ (gi + cách +
xóa cách + f = gì) + cụm oaw/owa (hoawjc = hoặc), tạo sticker
đọc ảnh đa định dạng/nguồn (sửa bounds decode luôn null) +
xóa nền/cắt chủ thể chuẩn mép StickerMakerCore, icon mèo kem
tai cam/bàn phím teal-coral (chỉ 3 XML icon trong manifest
text; 16 PNG binary icon push riêng bằng git/GitHub upload
trước CI, danh sách sticker-keyboard-icon-v39-binary.txt),
nhập zip tự tên nhóm theo tên file (Mofusand), nhớ tên gần
nhất, trùng tên gộp không ghi đè/nhân đôi, GIF hâm nóng
cache bản gửi 240px ở worker nền + encoder nhanh byte-
identical + gifInfoFile một lần quét, version 25/3.9,
test v3.9 + assert version/update.json cập nhật ở các test cũ.
KHÔNG gồm update.json: file giữ nguyên bản v3.8 đã điền đầy đủ
SHA/size trên main cho tới khi Release v3.9 sẵn sàng mới push
bản mới đã điền SHA riêng sau cùng (xem OTA_RELEASE.md).
Không gồm .github/workflows."""
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent
OUT = ROOT.parent
CAP = 1_950_000

FILES = [
    "STATUS.md",
    "OTA_RELEASE.md",
    "app/build.gradle.kts",
    "app/src/main/AndroidManifest.xml",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "EmojiCatalog.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "MainActivity.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "StickerKeyboardService.kt",
    "app/src/main/res/layout/activity_main.xml",
    "app/src/main/res/values/strings.xml",
    "app/src/main/java/com/meowlish/stickerkeyboard/telex/"
    "TelexEngine.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "StickerMakerActivity.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "StickerMakerCore.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "StickerAdapter.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "StickerStore.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "StickerImporter.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "AnimatedGifResizer.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "StickerAlphaRepair.kt",
    "app/src/main/java/com/meowlish/stickerkeyboard/stickers/"
    "AnimatedImage.kt",
    "app/src/main/res/layout/activity_maker.xml",
    "app/src/main/res/drawable/ic_launcher_background.xml",
    "app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml",
    "app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml",
    "tests/settings_sections_v39_test.py",
    "tests/readopt_tone_v39_test.py",
    "tests/sticker_maker_v39_test.py",
    "tests/import_zip_name_v39_test.py",
    "tests/gif_prewarm_v39_test.py",
    "tests/kotlin/GifPrewarmV39Harness.kt",
    "tests/kotlin/ImportZipNameV39Harness.kt",
    "tests/kotlin/import-stubs/AndroidNet.kt",
    "tests/kotlin/import-stubs/BitmapFactory.kt",
    "tests/kotlin/import-stubs/Context.kt",
    "tests/kotlin/import-stubs/FileProvider.kt",
    "tests/telex_test.py",
    "tests/kotlin/EmojiSuggestV39Harness.kt",
    "tests/kotlin/ReadoptToneV39Harness.kt",
    "tests/kotlin/StickerMakerV39Harness.kt",
    "tests/kotlin/FreeTelexV38Harness.kt",
    "tests/elongation_v28_test.py",
    "tests/english_corpus_test.py",
    "tests/perf_hotpath_test.py",
    "tests/vietnamese_lock_v33_test.py",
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
    "tests/ota_cache_v36_test.py",
    "tests/panel_geometry_v29_test.py",
    "tests/settings_test.py",
    "tests/sticker_tab_perf_v37_test.py",
    "tests/v30_test.py",
    "make_manifest_v39.py",
]


def main():
    missing = [f for f in FILES if not (ROOT / f).is_file()]
    if missing:
        raise SystemExit(f"thiếu file: {missing}")
    if "update.json" in FILES:
        raise SystemExit(
            "update.json không đổi ở vòng v3.9, không đưa vào "
            "manifest (giữ bản v3.8 đã điền SHA trên main)")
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
    for old in OUT.glob("sticker-keyboard-manifest-v39-lot*.txt"):
        old.unlink()
    path = OUT / "sticker-keyboard-manifest-v39-lot1.txt"
    path.write_bytes(b"\0".join(rel.encode() for rel in FILES) + b"\0")
    print(path.name, len(FILES), "files", total, "bytes")
    print("lots 1 entries", len(FILES))


if __name__ == "__main__":
    main()
