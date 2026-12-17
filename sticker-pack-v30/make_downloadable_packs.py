#!/usr/bin/env python3
"""Đóng gói bộ sticker tải thêm v3.0 + bổ sung sticker AI vào bộ
đóng gói.

Đầu vào:
- /tmp/v31/src/<slug>/<idx>.webp|png: sticker nguồn nét 512 tải
  từ sticked.app (Telegram pack gốc), đã xem contact sheet từng
  bộ để chọn/lọc chữ nước ngoài/phân loại biểu cảm (PACKS dưới).
- /tmp/v31/ai-out/*.webp: 64 sticker AI-gen (make_ai_stickers_v30.py).

Đầu ra:
- app/src/main/assets/stickers-b64/pack30_<biểu cảm>_ai-*.webp.b64
  (64 AI vào bộ đóng gói, cân biểu cảm yếu) + cập nhật
  sticker-pack-v30/manifest.json.
- sticker-packs/<id>.zip.b64 + sticker-packs/catalog.json +
  sticker-packs/previews/prev_<id>_<n>.webp.b64: bộ tải thêm
  host trên chính repo GitHub, app tải qua raw.githubusercontent
  kiểm SHA-256 (StickerPackDownloader).
- app/src/main/assets/pack-previews-b64/prev_*.webp.b64: xem
  trước đóng gói trong APK.
- StickerPackCatalog.kt sinh tự động khớp catalog.json.
- sticker-pack-v30/contact-sheet-packs/<id>.png cho tester.

Khử trùng hình: MAE thumbnail 32x32 (trên nền trắng) < 4,0 với
bộ đóng gói 788 + AI 64 + các bộ tải thêm đã nhận thì loại bản
sau. Chữ nước ngoài: loại theo danh sách skip đã xem sheet, một
số meme vẽ chữ Việt đúng dấu bằng code.
"""
import base64
import hashlib
import io
import json
import pathlib
import zipfile
from collections import Counter

import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = pathlib.Path(__file__).resolve().parent.parent
SRC = pathlib.Path("/tmp/v31/src")
AI_OUT = pathlib.Path("/tmp/v31/ai-out")
ASSETS_B64 = ROOT / "app/src/main/assets/stickers-b64"
PREVIEW_B64 = ROOT / "app/src/main/assets/pack-previews-b64"
PACKS_DIR = ROOT / "sticker-packs"
CONTACT_DIR = ROOT / "sticker-pack-v30/contact-sheet-packs"
FONT = "/usr/share/fonts/truetype/noto/NotoSans-Black.ttf"
SIZE = 384
EMOTIONS = ["cuoi", "dethuong", "yeu", "buon", "gian", "soc", "ngu",
            "nghi", "ngau", "chao", "anuong", "dilam", "chucmung",
            "chu"]

# Mỗi bộ: id, tên, mô tả, nguồn [(slug, mặc định, {idx: biểu cảm},
# skip set, {idx: chữ Việt})]. Chỉ số theo contact sheet đã xem.
PACKS = []  # điền ở cuối file (PACK_DEFS) để dễ rà soát


def thumb32(img):
    bg = Image.new("RGBA", img.size, (255, 255, 255, 255))
    bg.alpha_composite(img)
    return np.asarray(
        bg.convert("RGB").resize((32, 32)), dtype=np.float32)


def load_bundled_thumbs():
    thumbs = []
    for f in sorted((ROOT / "sticker-pack-v30/webp").glob("*.webp")):
        if "_ai-" in f.name:
            continue  # AI thêm lại ở bước dưới, tránh tự trùng
        thumbs.append(thumb32(Image.open(f).convert("RGBA")))
    return thumbs


def process(img, text=None):
    img = img.convert("RGBA")
    bbox = img.getchannel("A").getbbox()
    if bbox:
        img = img.crop(bbox)
    canvas = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    scale = min((SIZE - 8) / img.width, (SIZE - 8) / img.height)
    resized = img.resize(
        (max(1, round(img.width * scale)),
         max(1, round(img.height * scale))), Image.LANCZOS)
    canvas.alpha_composite(
        resized,
        ((SIZE - resized.width) // 2, (SIZE - resized.height) // 2))
    if text:
        draw = ImageDraw.Draw(canvas)
        size = 64
        while size > 20:
            font = ImageFont.truetype(FONT, size)
            box = draw.multiline_textbbox(
                (0, 0), text, font=font, align="center",
                stroke_width=7)
            if box[2] - box[0] <= SIZE - 24:
                break
            size -= 4
        font = ImageFont.truetype(FONT, size)
        box = draw.multiline_textbbox(
            (0, 0), text, font=font, align="center", stroke_width=7)
        x = (SIZE - (box[2] - box[0])) / 2 - box[0]
        y = SIZE - (box[3] - box[1]) - 14 - box[1]
        draw.multiline_text(
            (x, y), text, font=font, fill=(255, 255, 255, 255),
            align="center", stroke_width=7,
            stroke_fill=(0, 0, 0, 255))
    buf = io.BytesIO()
    canvas.save(buf, "WEBP", quality=82, method=4)
    return canvas, buf.getvalue()


def write_b64(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    text = base64.encodebytes(data).decode()
    path.write_text(text)
    return len(text.encode())


class Deduper:
    """Khử trùng MAE thumbnail 32x32 < 4,0, ma trận cache."""

    def __init__(self, thumbs):
        self.thumbs = list(thumbs)
        self.matrix = np.stack(self.thumbs) if self.thumbs else None
        self.pending = []

    def is_dup(self, t):
        best = 999.0
        if self.matrix is not None:
            best = min(best, float(np.min(np.mean(
                np.abs(self.matrix - t), axis=(1, 2, 3)))))
        if self.pending:
            best = min(best, float(np.min(np.mean(
                np.abs(np.stack(self.pending) - t),
                axis=(1, 2, 3)))))
        return best < 4.0

    def add(self, t):
        self.pending.append(t)
        if len(self.pending) >= 32:
            self.thumbs += self.pending
            self.pending = []
            self.matrix = np.stack(self.thumbs)


def main():
    import sys
    sys.path.insert(0, str(pathlib.Path(__file__).parent))
    from pack_defs_v30 import PACK_DEFS
    deduper = Deduper(load_bundled_thumbs())
    print("bundled thumbs", len(deduper.thumbs))

    # --- 64 sticker AI vào bộ đóng gói ---
    ai_manifest = json.loads((AI_OUT / "ai-manifest.json").read_text())
    manifest_path = ROOT / "sticker-pack-v30/manifest.json"
    manifest = json.loads(manifest_path.read_text())
    manifest = [e for e in manifest
                if not e["name"].startswith("ai-")]
    ai_added = 0
    for e in ai_manifest:
        img = Image.open(AI_OUT / e["file"]).convert("RGBA")
        t = thumb32(img)
        if deduper.is_dup(t):
            print("AI dup skip", e["file"])
            continue
        deduper.add(t)
        data = (AI_OUT / e["file"]).read_bytes()
        fname = f"pack30_{e['emotion']}_{e['name']}.webp"
        write_b64(ASSETS_B64 / (fname + ".b64"), data)
        (ROOT / "sticker-pack-v30/webp" / fname).write_bytes(data)
        manifest.append({
            "file": fname, "emotion": e["emotion"],
            "name": e["name"],
            "source": "AI-gen Meowlish (sheet 4x4, chữ Việt vẽ code)",
            "text": e["text"], "bytes": len(data),
            "sha256": hashlib.sha256(data).hexdigest(),
        })
        ai_added += 1
    manifest_path.write_text(json.dumps(
        manifest, ensure_ascii=False, indent=1))
    print("AI added to bundled", ai_added,
          "bundled total", len(manifest))

    # --- Các bộ tải thêm ---
    PACKS_DIR.mkdir(exist_ok=True)
    (PACKS_DIR / "previews").mkdir(exist_ok=True)
    CONTACT_DIR.mkdir(parents=True, exist_ok=True)
    catalog = []
    total_dl = 0
    for pack in PACK_DEFS:
        stickers = []  # (emotion, name, canvas, webp_bytes, source)
        for slug, default, overrides, skip, texts in pack["sources"]:
            files = {int(f.stem): f for f in
                     (SRC / slug).glob("*.*") if f.stem.isdigit()}
            for idx in sorted(files):
                if idx in skip:
                    continue
                emotion = overrides.get(idx, default)
                text = texts.get(idx)
                try:
                    raw = Image.open(files[idx])
                    raw.load()
                except Exception as ex:
                    print("bad image", slug, idx, ex)
                    continue
                canvas, data = process(raw, text)
                t = thumb32(canvas)
                if deduper.is_dup(t):
                    print("dup skip", pack["id"], slug, idx)
                    continue
                deduper.add(t)
                name = f"{pack['id']}-{len(stickers) + 1:02d}"
                stickers.append((emotion, name, canvas, data,
                                 f"sticked.app/market/{slug} #{idx}",
                                 text))
        if not stickers:
            print("EMPTY PACK", pack["id"])
            continue
        # Sắp theo thứ tự biểu cảm trong zip/panel.
        stickers.sort(key=lambda s: (EMOTIONS.index(s[0]), s[1]))
        zip_buf = io.BytesIO()
        pack_meta = {
            "id": pack["id"], "name": pack["name"], "version": 1,
            "stickers": [],
        }
        with zipfile.ZipFile(zip_buf, "w",
                             zipfile.ZIP_DEFLATED) as zf:
            for emotion, name, canvas, data, source, text in stickers:
                fname = f"packdl_{emotion}_{name}.webp"
                zf.writestr(fname, data)
                pack_meta["stickers"].append({
                    "file": fname, "emotion": emotion,
                    "source": source, "text": text,
                    "bytes": len(data),
                    "sha256": hashlib.sha256(data).hexdigest(),
                })
            zf.writestr("pack.json", json.dumps(
                pack_meta, ensure_ascii=False, indent=1))
        zip_bytes = zip_buf.getvalue()
        b64_path = PACKS_DIR / f"{pack['id']}.zip.b64"
        b64_len = write_b64(b64_path, zip_bytes)
        sha = hashlib.sha256(b64_path.read_bytes()).hexdigest()
        # Xem trước: 4 sticker đầu trải đều bộ, 160px.
        previews = []
        picks = [stickers[i] for i in
                 sorted({0, len(stickers) // 3,
                         2 * len(stickers) // 3, len(stickers) - 1})]
        for n, (emotion, name, canvas, data, source, text) in \
                enumerate(picks):
            prev = canvas.resize((160, 160), Image.LANCZOS)
            buf = io.BytesIO()
            prev.save(buf, "WEBP", quality=82, method=4)
            pname = f"prev_{pack['id']}_{n}.webp"
            write_b64(PREVIEW_B64 / (pname + ".b64"), buf.getvalue())
            write_b64(PACKS_DIR / "previews" / (pname + ".b64"),
                      buf.getvalue())
            previews.append(pname)
        emotions = Counter(s[0] for s in stickers)
        catalog.append({
            "id": pack["id"], "name": pack["name"],
            "desc": pack["desc"], "version": 1,
            "count": len(stickers), "bytes": b64_len,
            "sha256": sha, "file": f"{pack['id']}.zip.b64",
            "previews": previews,
            "emotions": {e: emotions[e] for e in EMOTIONS
                         if emotions[e]},
        })
        total_dl += len(stickers)
        # Contact sheet bộ cho tester.
        cols, cell = 8, 140
        rows = (len(stickers) + cols - 1) // cols
        sheet = Image.new("RGB", (cols * cell, rows * cell),
                          (245, 245, 245))
        draw = ImageDraw.Draw(sheet)
        font = ImageFont.truetype(FONT, 16)
        for i, (emotion, name, canvas, data, source, text) in \
                enumerate(stickers):
            x, y = (i % cols) * cell, (i // cols) * cell
            if (i // cols) % 2:
                draw.rectangle([x, y, x + cell, y + cell],
                               fill=(45, 45, 55))
            thumb = canvas.resize((cell, cell), Image.LANCZOS)
            sheet.paste(thumb, (x, y), thumb)
            draw.rectangle([x, y, x + 86, y + 22], fill=(0, 0, 0))
            draw.text((x + 3, y + 2), emotion,
                      fill=(255, 255, 0), font=font)
        sheet.save(CONTACT_DIR / f"{pack['id']}.png")
        print(pack["id"], len(stickers), "zip", len(zip_bytes),
              "b64", b64_len, dict(emotions))

    (PACKS_DIR / "catalog.json").write_text(json.dumps(
        {"version": 1, "packs": catalog},
        ensure_ascii=False, indent=1))
    # Catalog Kotlin nhúng khớp catalog.json.
    lines = [
        "package com.meowlish.stickerkeyboard.stickers",
        "",
        "/**",
        " * Catalog nhúng của các bộ sticker tải thêm (v3.0 bổ sung) — bản",
        " * dự phòng khi không tải được catalog.json từ repo. File này được",
        " * sinh tự động bởi sticker-pack-v30/make_downloadable_packs.py,",
        " * khớp từng byte/sha256 với sticker-packs/catalog.json và các file",
        " * sticker-packs/<id>.zip.b64 trong repo; đừng sửa tay.",
        " */",
        "object StickerPackCatalog {",
        "    val PACKS: List<StickerPackDownloader.PackInfo> = listOf(",
    ]
    for p in catalog:
        emo = ", ".join(f'"{k}" to {v}'
                        for k, v in p["emotions"].items())
        prev = ", ".join(f'"{x}"' for x in p["previews"])
        lines += [
            "        StickerPackDownloader.PackInfo(",
            f'            id = "{p["id"]}",',
            f'            name = "{p["name"]}",',
            f'            desc = "{p["desc"]}",',
            f'            version = {p["version"]},',
            f'            count = {p["count"]},',
            f'            downloadBytes = {p["bytes"]}L,',
            f'            sha256 = "{p["sha256"]}",',
            f'            fileName = "{p["file"]}",',
            f'            previews = listOf({prev}),',
            f'            emotions = linkedMapOf({emo}),',
            "        ),",
        ]
    lines += ["    )", "}", ""]
    (ROOT / "app/src/main/java/com/meowlish/stickerkeyboard/stickers"
     / "StickerPackCatalog.kt").write_text("\n".join(lines))
    print("packs", len(catalog), "downloadable stickers", total_dl)


if __name__ == "__main__":
    main()
