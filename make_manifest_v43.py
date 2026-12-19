#!/usr/bin/env python3
"""Sinh manifest push delta vòng v4.3 ngoài source
(~/workspace/sticker-keyboard-manifest-v43-lot1.txt):
NUL-delimited, text UTF-8, không workflow/binary/key/token,
một lô <= 1,95 MB. Delta từ bản phát hành v4.2: Telex thả
dấu tự do theo rule tổng quát âm tiết Việt (user báo chõ + o
thành choxo thay vì chỗ; nhấn mạnh nhiều trường hợp tương
tự, không vá riêng chữ chỗ). Phím biến đổi đến muộn/xen kẽ
(dấu thanh, gấp đôi mũ a/e/o, móc w, d thứ hai của đ) ghép
cùng âm tiết nếu cụm kết quả là cụm nguyên âm Việt hợp lệ,
kể cả âm tiết mở: choxo = chỗ, casa = cấ, casai = cấi,
ceuse = cếu, tieue = tiêu, tiengse = tiếng, ngueyens =
nguyến, luuwj = lựu, queye = quyê, danagsd = đấng. Escape
đúp phím dấu mở rộng cho họ này (cassa = casa, choxxo =
choxo), kéo dài và literal cấu trúc giữ nguyên, chỉ tiếng
Việt (lux/test giữ nguyên), không autocorrect. Xóa ký tự gõ
lại giữ semantics v4.2 (khóa literal backspace, gõ lại/chốt
mở khóa; ceuseq xóa q space chốt cếu), xóa lui token lạ
dài giữ literal. Version 29/4.3, corpus sinh hệ thống từ
cấu trúc âm tiết Việt + harness Kotlin thật, kỳ vọng/assert
version/update cập nhật ở các test cũ.
KHÔNG gồm update.json: file giữ nguyên bản v4.2 đã điền đầy
đủ SHA/size/URL trên main cho tới khi Release v4.3 sẵn sàng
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
    "tests/free_telex_v43_test.py",
    "tests/kotlin/FreeTelexV43Harness.kt",
    "tests/telex_test.py",
    "tests/english_corpus_test.py",
    "tests/free_telex_selection_v38_test.py",
    "tests/kotlin/FreeTelexV38Harness.kt",
    "tests/elongation_v28_test.py",
    "tests/tone_coda_v27_test.py",
    "tests/tone_before_coda_v31_test.py",
    "tests/vietnamese_lock_v33_test.py",
    "tests/backspace_retype_v42_test.py",
    "tests/kotlin/BackspaceRetypeV42Harness.kt",
    "tests/animated_sticker_test.py",
    "tests/audit_v25_fix_test.py",
    "tests/audit_v26_fix_test.py",
    "tests/audit_v29_final_fix_test.py",
    "tests/canvas_v26_test.py",
    "tests/clipboard_ota_v33_test.py",
    "tests/emoji_panel_v28_test.py",
    "tests/gif_compact_v34_test.py",
    "tests/gif_mass_v42_test.py",
    "tests/gif_send_v35_test.py",
    "tests/keyboard_height_v32_test.py",
    "tests/multi_zip_v40_test.py",
    "tests/ota_cache_v36_test.py",
    "tests/panel_geometry_v29_test.py",
    "tests/pinned_groups_v41_test.py",
    "tests/settings_sections_v39_test.py",
    "tests/settings_test.py",
    "tests/sticker_tab_perf_v37_test.py",
    "tests/v30_test.py",
    "make_manifest_v43.py",
]


def main():
    missing = [f for f in FILES if not (ROOT / f).is_file()]
    if missing:
        raise SystemExit(f"thiếu file: {missing}")
    if "update.json" in FILES:
        raise SystemExit(
            "update.json không đổi ở vòng v4.3, không đưa vào "
            "manifest (giữ bản v4.2 đã điền SHA trên main)")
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
    for old in OUT.glob("sticker-keyboard-manifest-v43-lot*.txt"):
        old.unlink()
    path = OUT / "sticker-keyboard-manifest-v43-lot1.txt"
    path.write_bytes(b"\0".join(rel.encode() for rel in FILES) + b"\0")
    print(path.name, len(FILES), "files", total, "bytes")
    print("lots 1 entries", len(FILES))


if __name__ == "__main__":
    main()
