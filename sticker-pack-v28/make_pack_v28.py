#!/usr/bin/env python3
"""Meowlish Keyboard v2.8 sticker pack (257 sticker).

Giữ 161 sticker v2.7 (đổi tiền tố pack_ -> pack28_) + thêm 96 meme
mạng từ cùng nguồn nét đã xác minh ở v2.7 (sticked.app pack
Pepetopanim / pepebest_by_fstikbot / BoysClub / MemesWithCats /
BrokenCats, file gốc 512 trong /tmp/meme-v27, không cắt màn hình,
không trùng source_file với v2.7). Chữ meme Việt vẽ code (Noto Sans
Black) đúng dấu. Xuất WebP 512x512 alpha + .webp.b64 vào
app/src/main/assets/stickers-b64 (thay toàn bộ bộ cũ, chỉ pack28_),
manifest ghi nguồn + nhãn biểu cảm từng sticker, contact sheet.
"""
import base64, hashlib, json, pathlib, shutil
from collections import Counter
from PIL import Image, ImageDraw, ImageFont

ROOT = pathlib.Path.home() / "workspace/sticker-keyboard"
SRC = pathlib.Path("/tmp/meme-v27")
OUT = ROOT / "sticker-pack-v28"
ASSETS = ROOT / "app/src/main/assets/stickers-b64"
FONT = "/usr/share/fonts/truetype/noto/NotoSans-Black.ttf"

# (pack thư mục nguồn, [(file, tên, chữ Việt hoặc None)])
NEW = {
    "sticked-Pepetopanim": ("sticked.app/market/Pepetopanim", [
        ("00.png", "pepe-ngau-2", None), ("01.png", "ech-that", "Ủa?"),
        ("02.png", "cuoi-lon", "Cười xỉu"), ("06.png", "pepe-cafe", "Cà phê đã"),
        ("11.png", "pepe-nghi-2", None), ("16.png", "pepe-mat-to-2", "Ủa alo?"),
        ("20.png", "pepe-ngu", "Ngủ đây"), ("21.png", "pepe-khoe", None),
        ("25.png", "pepe-yeu-2", None), ("26.png", "pepe-xin", "Xin vía"),
        ("27.png", "pepe-che-mat", None), ("28.png", "pepe-khoc-2", "Buồn quá"),
        ("30.png", "pepe-cuoi-mim", None), ("32.png", "pepe-luot-dt", None),
        ("34.png", "pepe-liem", "Nhìn gì?"), ("36.png", "pepe-bac-si", None),
        ("37.png", "pepe-nghiem", None), ("38.png", "pepe-nghi-3", None),
        ("40.png", "pepe-sinh-nhat", None), ("42.png", "pepe-tim-yeu", None),
        ("43.png", "pepe-om", None), ("46.png", "pepe-chan-2", "Chán ghê"),
        ("49.png", "pepe-gian", "Điên à?"),
    ]),
    "sticked-pepebest_by_fstikbot": ("sticked.app/market/pepebest_by_fstikbot", [
        ("01.png", "pepe-cuoi-to-2", None), ("05.png", "ve-tranh", None),
        ("06.png", "pepe-liem-2", None), ("07.png", "pepe-code", "Code thôi"),
        ("08.png", "pepe-liem-3", None), ("10.png", "pepe-vo-dau", None),
        ("11.png", "pepe-quay-lung", None), ("14.png", "pepe-dam", None),
        ("17.png", "pepe-xin-2", "Làm ơn"), ("19.png", "pepe-gian-2", None),
        ("24.png", "pepe-khoc-3", None), ("25.png", "pepe-khau-trang", None),
        ("27.png", "pepe-nghi-4", None), ("28.png", "pepe-nieng-rang", None),
        ("30.png", "pepe-buon", "Suy quá"), ("31.png", "pepe-khoe-2", None),
        ("34.png", "pepe-ngau-3", None), ("35.png", "pepe-ngau-4", None),
        ("38.png", "pepe-he-toan", "Hề toán"), ("39.png", "pepe-cafe-2", None),
        ("40.png", "pepe-cuoi-deu-2", None), ("41.png", "pepe-dan", None),
        ("42.png", "pepe-nghe-nhac", None), ("45.png", "pepe-cuoi-3", None),
        ("46.png", "pepe-he-2", "Hề chúa"), ("48.png", "pepe-nghe-2", None),
        ("49.png", "pepe-lam-viec", "Deadline"), ("51.png", "pepe-he-3", None),
        ("53.png", "pepe-he-khoc", None), ("56.png", "pepe-cuoi-to-3", None),
    ]),
    "sticked-BoysClub": ("sticked.app/market/BoysClub", [
        ("05.png", "apu-ngau", None), ("09.png", "apu-cai", "Cãi nè"),
        ("11.png", "apu-code", None), ("14.png", "apu-ngu", "Ngủ ngon"),
        ("15.png", "apu-nghi-2", None), ("24.png", "apu-chill", "Chill thôi"),
        ("29.png", "apu-om", None), ("30.png", "apu-sep", None),
        ("33.png", "apu-bong-ngo", "Hóng nè"), ("34.png", "apu-om-2", None),
        ("35.png", "apu-cuoi-deu", None),
    ]),
    "sticked-MemesWithCats": ("sticked.app/market/MemesWithCats", [
        ("01.png", "meo-ngu-2", None), ("02.png", "meo-soc-2", "Sốc ngang"),
        ("06.png", "meo-cuoi-2", None), ("08.png", "meo-yeu-tim", None),
        ("09.png", "meo-cuoi-3", None), ("14.png", "meo-liem-2", None),
        ("15.png", "meo-met", "Mệt mỏi quá"), ("16.png", "meo-sinh-nhat", None),
        ("17.png", "meo-buon-mua", None), ("18.png", "meo-choi-game", None),
        ("20.png", "meo-yeu-laptop", None), ("22.png", "meo-soc-3", None),
        ("23.png", "meo-chao", "Chào nha"), ("25.png", "meo-hon", None),
        ("26.png", "meo-chan-meo", None), ("28.png", "meo-soc-4", None),
        ("29.png", "meo-selfie", None), ("30.png", "meo-ngu-3", None),
        ("32.png", "meo-ngau", None), ("33.png", "meo-ngau-2", None),
        ("36.png", "meo-de-thuong", None), ("38.png", "meo-yeu-2", None),
    ]),
    "sticked-BrokenCats": ("sticked.app/market/BrokenCats", [
        ("01.png", "meo-ngu-anh", None), ("06.png", "meo-het", "Hét nè"),
        ("07.png", "meo-liem-anh", "Nhìn gì?"), ("09.png", "meo-cafe", None),
        ("13.png", "meo-soc-anh", None), ("14.png", "meo-omg-2", "Trời ơi"),
        ("22.png", "meo-nam-met", None), ("24.png", "meo-dung-2", None),
        ("27.png", "meo-beo", None), ("29.png", "meo-nam-2", None),
    ]),
}

EMOTION_KEYWORDS = [
    ("cuoi", "happy"), ("khoc", "sad"), ("buon", "sad"), ("gian", "angry"),
    ("soc", "surprised"), ("omg", "surprised"), ("yeu", "love"),
    ("tim", "love"), ("hon", "love"), ("om", "love"), ("ngu", "sleepy"),
    ("met", "tired"), ("chan", "bored"), ("nghi", "thinking"),
    ("hoi", "thinking"), ("ngau", "cool"), ("he", "funny"),
    ("xin", "please"), ("chao", "hello"), ("sinh-nhat", "birthday"),
    ("cafe", "coffee"), ("code", "work"), ("lam-viec", "work"),
    ("dilam", "work"), ("choi-game", "game"), ("selfie", "selfie"),
    ("bong-ngo", "popcorn"), ("like", "like"), ("vo-tay", "clap"),
    ("dang-yeu", "cute"), ("de-thuong", "cute"), ("mochi", "cute"),
    ("dudu", "cute"), ("nguoiyeu", "love"), ("anuong", "food"),
    ("dongvat", "animal"), ("hoatdong", "activity"),
    ("chucmung", "celebrate"), ("genz", "funny"), ("chu", "text"),
]


def emotions(group, name):
    tags = []
    hay = f"{group}-{name}"
    for kw, tag in EMOTION_KEYWORDS:
        if kw in hay and tag not in tags:
            tags.append(tag)
    return tags or ["funny"]


def normalize(path, text):
    im = Image.open(path).convert("RGBA")
    bbox = im.split()[3].point(lambda v: 255 if v > 12 else 0).getbbox()
    if bbox:
        im = im.crop(bbox)
    max_h = 372 if text else 496
    scale = min(496 / im.width, max_h / im.height)
    if scale != 1:
        im = im.resize((max(1, round(im.width * scale)),
                        max(1, round(im.height * scale))), Image.LANCZOS)
    canvas = Image.new("RGBA", (512, 512), (0, 0, 0, 0))
    y = max(2, 386 - im.height) if text else (512 - im.height) // 2
    canvas.alpha_composite(im, ((512 - im.width) // 2, y))
    if text:
        d = ImageDraw.Draw(canvas)
        size = 96
        while size > 30:
            font = ImageFont.truetype(FONT, size)
            sw = max(4, size // 8)
            bb = d.textbbox((0, 0), text, font=font, stroke_width=sw)
            if bb[2] - bb[0] <= 484 and bb[3] - bb[1] <= 118:
                break
            size -= 4
        font = ImageFont.truetype(FONT, size)
        sw = max(4, size // 8)
        bb = d.textbbox((0, 0), text, font=font, stroke_width=sw)
        x = (512 - (bb[2] - bb[0])) // 2 - bb[0]
        yy = 512 - (bb[3] - bb[1]) - 14 - bb[1]
        d.text((x, yy), text, font=font, fill="#FFE14D",
               stroke_width=sw, stroke_fill="#1A1A1A")
    return canvas


def save_webp(canvas, out):
    for q in (90, 86, 82, 78, 74):
        canvas.save(out, "WEBP", quality=q, method=4)
        if out.stat().st_size <= 72_000:
            break


def main():
    old_manifest = json.loads(
        (ROOT / "sticker-pack-v27/manifest.json").read_text())
    old_sources = {m["source_file"] for m in old_manifest}
    webp_dir, b64_dir = OUT / "webp", OUT / "b64"
    for d in (webp_dir, b64_dir):
        if d.exists():
            shutil.rmtree(d)
        d.mkdir(parents=True)
    manifest, seen, hashes = [], set(), set()

    def emit(group, name, source, source_file, text, canvas=None, raw=None):
        fname = f"pack28_{group}_{name}.webp"
        assert fname not in seen, fname
        seen.add(fname)
        out = webp_dir / fname
        if raw is not None:
            out.write_bytes(raw)
        else:
            save_webp(canvas, out)
        data = out.read_bytes()
        digest = hashlib.sha256(data).hexdigest()
        if digest in hashes:
            print("SKIP trùng nội dung", fname)
            out.unlink(); seen.discard(fname); return False
        hashes.add(digest)
        (b64_dir / (fname + ".b64")).write_text(
            base64.encodebytes(data).decode())
        manifest.append(dict(
            file=fname, group=group, name=name, source=source,
            source_file=source_file, text=text,
            emotions=emotions(group, name), bytes=len(data),
            sha256=digest))
        return True

    # Giữ nguyên 161 sticker v2.7 (byte-for-byte), chỉ đổi tiền tố.
    for m in old_manifest:
        raw = (ROOT / "sticker-pack-v27/webp" / m["file"]).read_bytes()
        emit(m["group"], m["name"], m["source"], m["source_file"],
             m["text"], raw=raw)

    new_count = 0
    for pack_dir, (source, items) in NEW.items():
        for fname, name, text in items:
            path = SRC / pack_dir / fname
            assert path.exists(), path
            assert str(path) not in old_sources, f"trùng nguồn v2.7 {path}"
            if emit("meme", name, source, str(path), text,
                    canvas=normalize(path, text)):
                new_count += 1

    # Thay toàn bộ assets đóng gói bằng bộ v2.8 (chỉ pack28_).
    for f in ASSETS.glob("*.webp.b64"):
        f.unlink()
    for f in b64_dir.glob("*.webp.b64"):
        shutil.copy(f, ASSETS / f.name)
    (OUT / "manifest.json").write_text(
        json.dumps(manifest, ensure_ascii=False, indent=1))
    print("TOTAL", len(manifest), "new", new_count,
          Counter(m["group"] for m in manifest),
          "webp bytes", sum(m["bytes"] for m in manifest),
          "max", max(m["bytes"] for m in manifest))
    cols, cell = 8, 128
    rows = (len(manifest) + cols - 1) // cols
    sheet = Image.new("RGB", (cols * cell, rows * (cell + 16)), (32, 32, 32))
    d = ImageDraw.Draw(sheet)
    for i, m in enumerate(manifest):
        im = Image.open(webp_dir / m["file"]).convert("RGBA")
        im.thumbnail((cell - 6, cell - 6))
        x, y = (i % cols) * cell, (i // cols) * (cell + 16)
        sheet.paste(im, (x + 3, y + 3), im)
        d.text((x + 3, y + cell + 2), f'{m["group"]}/{m["name"]}'[:24],
               fill=(255, 255, 0))
    sheet.save(OUT / "contact-sheet-v28.png")
    print("contact sheet", sheet.size)


if __name__ == "__main__":
    main()
