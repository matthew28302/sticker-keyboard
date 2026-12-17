#!/usr/bin/env python3
"""Sinh manifest push v3.0 ngoài source
(~/workspace/sticker-keyboard-manifest-v30-lot*.txt):
NUL-delimited, text UTF-8, không workflow/binary, mỗi lô tổng
dung lượng file <= 1,95 MB. Code/docs/test xếp trước, sticker
đóng gói b64 + xem trước + bộ tải thêm zip.b64 xếp sau, đóng
gói greedy liên tục theo trần lô (code vượt 1 lô thì tràn sang
lô kế, sửa F1/F2 17/12 code 114 file/1,95 MB+ nên tràn).
sticker-packs/catalog.json xếp CUỐI CÙNG (vá audit Cinnamoroll
17/12): push dở giữa chừng thì catalog remote cũ chưa trỏ tới
zip/preview chưa có trên repo. Push đúng thứ tự, build/tải bộ
chỉ đúng sau lô cuối.
"""
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = ROOT.parent
CAP = 1_950_000

CODE_FILES = [
    ".gitignore", "README.md", "RESEARCH_GBOARD_LABAN.md",
    "RESEARCH_OSS_KEYBOARD_V26.md", "STATUS.md", "V12-READY.md",
    "app/build.gradle.kts", "build.gradle.kts",
    "gradle.properties", "gradle/wrapper/gradle-wrapper.properties",
    "gradlew", "gradlew.bat", "settings.gradle.kts",
    "sticker-pack-v28/make_pack_v28.py",
    "sticker-pack-v28/manifest.json",
    "sticker-pack-v30/cinnamoroll-manifest.json",
    "sticker-pack-v30/fix_pack_v30_audit.py",
    "sticker-pack-v30/make_cinnamoroll_pack.py",
    "sticker-pack-v30/make_ai_stickers_v30.py",
    "sticker-pack-v30/make_downloadable_packs.py",
    "sticker-pack-v30/make_manifest_v30.py",
    "sticker-pack-v30/make_pack_v30.py",
    "sticker-pack-v30/manifest.json",
    "sticker-pack-v30/pack_defs_v30.py",
]


def collect(patterns):
    files = []
    for pattern in patterns:
        files += sorted(
            str(p.relative_to(ROOT)) for p in ROOT.glob(pattern)
            if p.is_file())
    return files


def main():
    code = list(CODE_FILES)
    code += collect([
        "app/src/main/AndroidManifest.xml",
        "app/src/main/java/**/*.kt",
        "app/src/main/res/**/*.xml",
        "tests/*.py",
        "tests/kotlin/*.kt",
    ])
    code = sorted(set(code))
    missing = [f for f in code if not (ROOT / f).is_file()]
    if missing:
        raise SystemExit(f"thiếu file code: {missing}")
    rest = collect([
        "app/src/main/assets/stickers-b64/*.b64",
        "app/src/main/assets/pack-previews-b64/*.b64",
        "sticker-packs/*.zip.b64",
        "sticker-packs/previews/*.b64",
    ])
    lots = []
    current, current_bytes = [], 0
    # catalog.json cuối cùng: xem docstring (push dở an toàn).
    for rel in code + rest + ["sticker-packs/catalog.json"]:
        size = (ROOT / rel).stat().st_size
        if size > CAP:
            raise SystemExit(f"file vượt trần lô: {rel} {size}")
        if current and current_bytes + size > CAP:
            lots.append(current)
            current, current_bytes = [], 0
        current.append(rel)
        current_bytes += size
    if current:
        lots.append(current)
    # Kiểm trần mọi lô TRƯỚC khi xóa manifest cũ: sinh lỗi thì
    # manifest cũ còn nguyên, không mất đường push.
    totals = [sum((ROOT / rel).stat().st_size for rel in lot)
              for lot in lots]
    for i, total in enumerate(totals, 1):
        if total > CAP:
            raise SystemExit(f"lô {i} vượt trần: {total}")
    # Xóa manifest cũ thừa lô.
    for old in OUT.glob("sticker-keyboard-manifest-v30-lot*.txt"):
        old.unlink()
    for i, (lot, total) in enumerate(zip(lots, totals), 1):
        path = OUT / f"sticker-keyboard-manifest-v30-lot{i}.txt"
        path.write_bytes(
            b"\0".join(rel.encode() for rel in lot) + b"\0")
        print(path.name, len(lot), "files", total, "bytes")
    print("lots", len(lots),
          "entries", sum(len(lot) for lot in lots))


if __name__ == "__main__":
    main()
