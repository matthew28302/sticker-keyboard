#!/usr/bin/env python3
"""Sinh manifest push delta vòng v5.0 ngoài source
(~/workspace/sticker-keyboard-manifest-v50-lot*.txt):
NUL-delimited, text UTF-8, không workflow/binary/key/token,
mỗi lô <= 1,95 MB. Delta từ bản phát hành v4.9: phím hủy
dấu đúp kề nhau là phím chức năng nhớ trong phiên
(toneCancelFunction + ToneCancelSession), mơ hồ hiện chữ
đơn từng phím (a->à->af->afu->afuc->afuck, không affu/
affuc), đuôi chứng minh chính tả chữ đôi thật mới hiện
đôi một lần ở phím khép đuôi (office/mission/coffee),
đuôi cuối từ Anh chốt composeForCommit (traffic/giraffe/
lessen/luffy/passes), vòng 2 tester KHÔNG ĐẠT: tiền tố
tch/dge (nguyên âm+t/d, nguyên âm+tc/dg) + rr+y trước ck
không chứng minh chữ đôi trung gian (affatch/affedge/
arryck sạch từng phím, ma trận 540 kiểm mọi tiền tố),
asset/carry/passed/buffet composing đơn chốt đôi ở
commit, xóa-gõ lại/readopt/restart/đổi ô
giữ trạng thái, editor rewrite-mode chỉ xoá khi kiểm
chứng chữ trước con trỏ, echo hỗn hợp không học sai
region start, version 36/5.0. Vòng sửa 2 tester độc lập:
commit/finish không mở khóa literal khi phiên hủy dấu còn
sống (af/afu/of/mis/cof/pus mọi đường chốt), finish
rewrite chốt composeForCommit có guard chữ trước con trỏ,
nhiều site hủy dấu trong một token (assaffuck=asafuck từng
phím, assof=asof), echo selection chưa biết -1 giữ region
cũ không chốt, mảnh đuôi qua trần 48 collapse cặp hủy
(affuck x10 = afuck x10), đuôi er/or/ix composing đơn
chốt đôi (buffer/mirror/error/affix). Vòng 3 hẹp: cập
nhật kỳ vọng hồi quy elongation_v28 (error/horror
composing eror/horor, space chốt đôi) + tone_cancel_v46
(usser composing user chốt usser, buffer/affix đơn chốt
đôi, disscussion nguyên văn, meta superseded v5.0) +
harness v46, không đổi logic.
KHÔNG gồm update.json: file giữ nguyên bản v4.9 đã điền
đầy đủ SHA/size/URL trên main cho tới khi Release v5.0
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
    BASE + "StickerKeyboardService.kt",
    BASE + "ComposingEchoGuard.kt",
    "tests/telex_test.py",
    "tests/tone_cancel_v50_test.py",
    "tests/kotlin/ToneCancelV50Harness.kt",
    "tests/tone_cancel_v49_test.py",
    "tests/kotlin/ToneCancelV49Harness.kt",
    "tests/english_it_v45_test.py",
    "tests/kotlin/EnglishItV45Harness.kt",
    "tests/backspace_retype_v42_test.py",
    "tests/free_telex_v43_test.py",
    "tests/kotlin/FreeTelexV43Harness.kt",
    "tests/perf_hotpath_test.py",
    "tests/firefox_v47_test.py",
    "tests/kotlin/FirefoxV47Harness.kt",
    "tests/tone_before_coda_v31_test.py",
    "tests/kotlin/V31Harness.kt",
    "tests/elongation_v28_test.py",
    "tests/tone_cancel_v46_test.py",
    "tests/kotlin/ToneCancelV46Harness.kt",
    "make_manifest_v50.py",
]


def main():
    missing = [f for f in FILES if not (ROOT / f).is_file()]
    if missing:
        raise SystemExit(f"thiếu file: {missing}")
    if "update.json" in FILES:
        raise SystemExit(
            "update.json không đổi ở vòng v5.0, không đưa vào "
            "manifest (giữ bản v4.9 đã điền SHA trên main)")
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
    for old in OUT.glob("sticker-keyboard-manifest-v50-lot*.txt"):
        old.unlink()
    for index, (files, total) in enumerate(lots, 1):
        path = OUT / f"sticker-keyboard-manifest-v50-lot{index}.txt"
        path.write_bytes(
            b"\0".join(rel.encode() for rel in files) + b"\0")
        print(path.name, len(files), "files", total, "bytes")
    print("lots", len(lots), "entries", len(FILES))


if __name__ == "__main__":
    main()
