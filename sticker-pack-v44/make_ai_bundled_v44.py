#!/usr/bin/env python3
"""Đóng gói mặc định 5 bộ sticker AI import vào app (v4.4).

User chốt 19/12/2026: mọi bộ AI đã tạo phải có sẵn trong app,
mở app là có, không cần import/tải. Ngoài Meowlish AI 108 đã
đóng gói từ v3.0, còn 5 bộ AI từng gửi dạng zip import:
Capybara Chill 25, Shiba Corgi Meme 25, Mèo Văn Phòng Lười 25
(sheet AI-gen 5x5), Động vật biểu cảm 64 (v3.1), Đại dương
biểu cảm 64 (v3.2) — tổng +203, đóng gói 807 -> 1.010.

Chuyển PNG 512 -> WebP 384 q80 như bộ đóng gói hiện tại, ghi
sticker-pack-v30/webp/*.webp + assets/stickers-b64/*.webp.b64
(base64 một dòng như 807 file cũ) + mục manifest nguồn
sticker-pack-v30/manifest.json. Tên file pack30_<biểu cảm>_
<nguồn AI>-<tên> để StickerStore.bundledPackOf xếp đúng bộ
con AI và gợi ý emoji vẫn khớp đoạn biểu cảm. Chạy lại được:
mục AI v4.4 cũ trong manifest bị thay, không nhân đôi.
"""
import base64
import hashlib
import io
import json
import pathlib
import zipfile

from PIL import Image

ROOT = pathlib.Path(__file__).resolve().parent.parent
YF = pathlib.Path.home() / "workspace/your_files"
WEBP_DIR = ROOT / "sticker-pack-v30/webp"
B64_DIR = ROOT / "app/src/main/assets/stickers-b64"
MANIFEST = ROOT / "sticker-pack-v30/manifest.json"
OUT_MANIFEST = ROOT / "sticker-pack-v44/ai-bundled-manifest.json"
SIZE = 384
EMOTIONS = {
    "cuoi", "chao", "yeu", "ngu", "chucmung", "soc", "gian",
    "buon", "nghi", "ngau", "anuong", "dilam", "chu", "dethuong",
}

# (zip nguồn, tiền tố nguồn trong tên file, nhãn bộ, biểu cảm mặc định)
PACKS = [
    ("meowlish-sticker-import-ai-capybara-chill.zip",
     "aicapybara", "Capybara Chill (AI)", "dethuong"),
    ("meowlish-sticker-import-ai-shiba-corgi-meme.zip",
     "aishibacorgi", "Shiba Corgi Meme (AI)", "dethuong"),
    ("meowlish-sticker-import-ai-meo-van-phong-luoi.zip",
     "aimeovanphong", "Mèo Văn Phòng Lười (AI)", "dethuong"),
    ("meowlish-sticker-import-dong-vat-bieu-cam-v31.zip",
     "aidongvat", "Động vật biểu cảm (AI)", None),
    ("meowlish-sticker-import-dai-duong-bieu-cam-v32.zip",
     "aidaiduong", "Đại dương biểu cảm (AI)", None),
]
AI_PREFIXES = tuple(p[1] + "-" for p in PACKS)


def convert(data: bytes) -> bytes:
    im = Image.open(io.BytesIO(data)).convert("RGBA")
    im.thumbnail((SIZE, SIZE), Image.LANCZOS)
    canvas = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    canvas.alpha_composite(
        im, ((SIZE - im.width) // 2, (SIZE - im.height) // 2))
    buf = io.BytesIO()
    canvas.save(buf, "WEBP", quality=80, method=4)
    return buf.getvalue()


def main() -> None:
    entries = []
    summary = []
    for zip_name, prefix, label, default_emotion in PACKS:
        zpath = YF / zip_name
        if not zpath.is_file():
            raise SystemExit(f"thiếu zip AI nguồn: {zpath}")
        count = 0
        with zipfile.ZipFile(zpath) as z:
            names = sorted(
                i.filename for i in z.infolist()
                if not i.is_dir()
                and i.filename.lower().endswith(".png"))
            for name in names:
                stem = pathlib.Path(name).stem
                if default_emotion:
                    emotion, short = default_emotion, stem
                else:
                    emotion, _, short = stem.partition("_")
                    if emotion not in EMOTIONS or not short:
                        raise SystemExit(
                            f"tên file không có biểu cảm hợp lệ: {name}")
                fname = f"pack30_{emotion}_{prefix}-{short}.webp"
                data = convert(z.read(name))
                (WEBP_DIR / fname).write_bytes(data)
                (B64_DIR / (fname + ".b64")).write_bytes(
                    base64.b64encode(data))
                entries.append({
                    "file": fname,
                    "emotion": emotion,
                    "name": f"{prefix}-{short}",
                    "source": f"AI-gen import zip {zip_name} ({label})",
                    "text": None,
                    "bytes": len(data),
                    "sha256": hashlib.sha256(data).hexdigest(),
                })
                count += 1
        summary.append({"pack": label, "zip": zip_name,
                        "count": count})
        print(label, count)
    manifest = json.loads(MANIFEST.read_text())
    kept = [e for e in manifest
            if not any(f"_{p}" in e["file"] for p in AI_PREFIXES)]
    manifest = kept + entries
    MANIFEST.write_text(json.dumps(
        manifest, ensure_ascii=False, indent=1))
    OUT_MANIFEST.write_text(json.dumps({
        "version": "4.4",
        "packs": summary,
        "added": len(entries),
        "bundled_total": len(manifest),
        "files": [e["file"] for e in entries],
    }, ensure_ascii=False, indent=1))
    print("added", len(entries), "bundled_total", len(manifest))


if __name__ == "__main__":
    main()
