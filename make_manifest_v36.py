#!/usr/bin/env python3
"""Sinh manifest push delta vòng v3.6 ngoài source
(~/workspace/sticker-keyboard-manifest-v36-lot1.txt):
NUL-delimited, text UTF-8, không workflow/binary/key/token,
một lô <= 1,95 MB. Delta từ bản phát hành v3.5: app chống
cache khi đọc update.json (URL tham số duy nhất mỗi lần kiểm
tra + header Cache-Control/Pragma/Expires no-cache + tắt cache
HttpURLConnection trong UpdateManager), version 22/3.6,
OTA_RELEASE.md quy trình không push update.json SHA rỗng cùng
code nữa, test chống cache v3.6 + assert version/update.json
cập nhật ở các test cũ. KHÔNG gồm update.json: file giữ
nguyên bản v3.5 đã điền SHA/size trên main cho tới khi
Release v3.6 sẵn sàng mới push bản mới đã điền SHA riêng
sau cùng (xem OTA_RELEASE.md). Không gồm .github/workflows."""
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent
OUT = ROOT.parent
CAP = 1_950_000

FILES = [
    "STATUS.md",
    "OTA_RELEASE.md",
    "app/build.gradle.kts",
    "app/src/main/java/com/meowlish/stickerkeyboard/"
    "update/UpdateManager.kt",
    "tests/ota_cache_v36_test.py",
    "tests/animated_sticker_test.py",
    "tests/audit_v25_fix_test.py",
    "tests/audit_v26_fix_test.py",
    "tests/audit_v29_final_fix_test.py",
    "tests/canvas_v26_test.py",
    "tests/clipboard_ota_v33_test.py",
    "tests/emoji_panel_v28_test.py",
    "tests/gif_compact_v34_test.py",
    "tests/gif_send_v35_test.py",
    "tests/keyboard_height_v32_test.py",
    "tests/panel_geometry_v29_test.py",
    "tests/settings_test.py",
    "tests/v30_test.py",
    "make_manifest_v36.py",
]


def main():
    missing = [f for f in FILES if not (ROOT / f).is_file()]
    if missing:
        raise SystemExit(f"thiếu file: {missing}")
    if "update.json" in FILES:
        raise SystemExit(
            "update.json không đổi ở vòng v3.6, không đưa vào "
            "manifest (giữ bản v3.5 đã điền SHA trên main)")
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
    for old in OUT.glob("sticker-keyboard-manifest-v36-lot*.txt"):
        old.unlink()
    path = OUT / "sticker-keyboard-manifest-v36-lot1.txt"
    path.write_bytes(b"\0".join(rel.encode() for rel in FILES) + b"\0")
    print(path.name, len(FILES), "files", total, "bytes")
    print("lots 1 entries", len(FILES))


if __name__ == "__main__":
    main()
