#!/usr/bin/env python3
"""Meowlish Keyboard v3.0 sticker pack.

255 sticker v2.8 (pack28_) đổi tên theo biểu cảm + nén 384px/q80
(~19KB/cái thay 40KB ở 512) để tăng mạnh số lượng trong cùng dung
lượng APK, cộng sticker mới tải từ sticked.app (nguồn nét 512 gốc
Telegram: BrokenCats/Lovekittens/gatinhuus/miaww/EggYolk/
capybaraandco/BoysClub/Pepetopanim/MemesWithCats/Qubylin/
HamstersTG/SillyGoofyHamster/DogeTheDog/cats_memes_tiktok),
lọc trùng bằng perceptual hash với bộ cũ + trong bộ mới, bỏ ảnh
chữ nước ngoài/nền đen bệt, phân loại mọi sticker theo biểu cảm
(cuoi/dethuong/yeu/buon/gian/soc/ngu/nghi/ngau/chao/anuong/
dilam/chucmung/chu). Một số meme mới vẽ chữ Việt đúng dấu.
Xuất WebP 384 + .b64 vào assets (chỉ pack30_), manifest nguồn.
"""
import base64, hashlib, io, json, pathlib, shutil
from collections import Counter
from PIL import Image, ImageDraw, ImageFont

ROOT = pathlib.Path.home() / "workspace/sticker-keyboard"
OLD = ROOT / "sticker-pack-v28"
SRC = pathlib.Path("/tmp/v30/packs")
OUT = ROOT / "sticker-pack-v30"
ASSETS = ROOT / "app/src/main/assets/stickers-b64"
FONT = "/usr/share/fonts/truetype/noto/NotoSans-Black.ttf"
SIZE = 384

EMOTIONS = ["cuoi", "dethuong", "yeu", "buon", "gian", "soc", "ngu",
            "nghi", "ngau", "chao", "anuong", "dilam", "chucmung", "chu"]

# --- Biểu cảm cho bộ cũ theo tên/manifest ---
KEYWORD_EMOTION = [
    ("khoc", "buon"), ("buon", "buon"), ("suy", "buon"),
    ("gian", "gian"), ("dien", "gian"), ("het-cuu", "buon"),
    ("soc", "soc"), ("omg", "soc"), ("ua", "soc"), ("wtf", "soc"),
    ("troi-oi", "soc"), ("ha", "soc"),
    ("yeu", "yeu"), ("tim", "yeu"), ("hon", "yeu"), ("om-", "yeu"),
    ("thuong", "yeu"), ("nho", "yeu"), ("nguoiyeu", "yeu"),
    ("ngu", "ngu"), ("met", "ngu"), ("chan", "ngu"),
    ("nghi", "nghi"), ("hoi", "nghi"), ("liem", "nghi"),
    ("ngau", "ngau"), ("khoe", "ngau"), ("cam-lanh", "ngau"),
    ("chao", "chao"), ("ok", "chao"), ("like", "chao"),
    ("vo-tay", "chao"), ("xin", "chao"), ("co-len", "chao"),
    ("cafe", "anuong"), ("an-", "anuong"), ("tra-sua", "anuong"),
    ("anuong", "anuong"),
    ("sinh-nhat", "chucmung"), ("chucmung", "chucmung"),
    ("li-xi", "chucmung"),
    ("deadline", "dilam"), ("code", "dilam"), ("lam-viec", "dilam"),
    ("dilam", "dilam"), ("hop", "dilam"), ("sep", "dilam"),
    ("tang-ca", "dilam"), ("luong", "dilam"),
    ("cuoi", "cuoi"), ("he", "cuoi"), ("haha", "cuoi"),
    ("dang-yeu", "dethuong"), ("de-thuong", "dethuong"),
    ("mochi", "dethuong"), ("dudu", "dethuong"),
]
MANIFEST_EMOTION = {
    "funny": "cuoi", "cute": "dethuong", "love": "yeu",
    "happy": "cuoi", "thinking": "nghi", "sleepy": "ngu",
    "text": "chu", "work": "dilam", "sad": "buon",
    "surprised": "soc", "cool": "ngau", "bored": "ngu",
    "tired": "ngu", "animal": "dethuong", "activity": "cuoi",
    "please": "chao", "angry": "gian", "food": "anuong",
    "birthday": "chucmung", "celebrate": "chucmung",
    "coffee": "anuong", "popcorn": "cuoi", "clap": "chao",
    "game": "cuoi", "selfie": "dethuong", "like": "chao",
    "hello": "chao",
}

def old_emotion(entry):
    hay = f"{entry['group']}-{entry['name']}"
    if entry["group"] == "chu":
        return "chu"
    for kw, emo in KEYWORD_EMOTION:
        if kw in hay:
            return emo
    for tag in entry.get("emotions", []):
        if tag in MANIFEST_EMOTION:
            return MANIFEST_EMOTION[tag]
    return "cuoi"

# --- Pack mới: mặc định + ghi đè theo chỉ số + bỏ qua ---
# Chỉ số theo thứ tự ảnh trên trang sticked.app/market/<pack>.
PACKS = {
    "EggYolk": ("dethuong", {
        0: "cuoi", 3: "soc", 5: "ngau", 6: "cuoi", 8: "buon",
        9: "soc", 10: "yeu", 11: "ngau", 12: "ngu", 13: "buon",
        14: "soc", 15: "soc", 16: "gian", 18: "nghi", 19: "chao",
        20: "buon", 21: "chao", 22: "ngu", 23: "anuong",
        24: "cuoi", 25: "yeu", 26: "chao", 28: "ngu", 29: "cuoi",
    }, set()),
    "capybaraandco": ("dethuong", {
        1: "chucmung", 2: "chao", 3: "ngu", 4: "chao", 5: "gian",
        6: "buon", 8: "buon", 9: "buon", 10: "ngau", 13: "nghi",
        15: "yeu", 18: "yeu", 19: "anuong", 21: "ngu", 22: "ngu",
        23: "gian", 24: "buon", 25: "anuong", 26: "cuoi",
        27: "yeu", 29: "ngu", 30: "ngu", 31: "cuoi", 35: "chucmung",
        36: "anuong", 37: "chao", 38: "ngau", 39: "cuoi",
        40: "cuoi", 41: "cuoi", 43: "cuoi", 44: "yeu", 45: "yeu",
    }, {42}),
    "BoysClub": ("cuoi", {
        2: "chao", 3: "soc", 7: "nghi", 9: "nghi", 10: "ngu",
        11: "ngu", 12: "ngu", 13: "ngau", 15: "buon", 16: "yeu",
        18: "ngau", 19: "gian", 20: "ngau", 21: "ngu", 23: "gian",
        24: "dethuong", 25: "chao", 26: "dilam", 27: "dilam",
        29: "cuoi", 30: "ngau", 31: "cuoi", 32: "yeu", 34: "cuoi",
        35: "nghi",
    }, {1, 4, 6, 14}),
    "Pepetopanim": ("cuoi", {
        1: "nghi", 2: "ngu", 3: "gian", 5: "ngau", 6: "chucmung",
        7: "buon", 8: "ngau", 11: "nghi", 12: "nghi", 14: "nghi",
        15: "ngu", 16: "dilam", 17: "buon", 18: "buon", 19: "soc",
        20: "yeu", 21: "yeu", 22: "nghi", 23: "buon", 24: "ngau",
        25: "buon", 27: "dilam", 28: "cuoi", 30: "buon",
        32: "ngu", 34: "buon", 35: "yeu", 37: "nghi", 38: "gian",
        39: "buon", 40: "cuoi", 41: "gian", 42: "buon",
        46: "ngau", 47: "nghi", 48: "nghi", 51: "ngau",
    }, {9, 13, 29, 31, 33}),
    "MemesWithCats": ("cuoi", {
        1: "yeu", 2: "ngau", 3: "soc", 4: "chao", 5: "gian",
        6: "gian", 8: "yeu", 9: "ngu", 10: "nghi", 11: "yeu",
        12: "ngau", 13: "ngu", 14: "gian", 15: "chucmung",
        16: "ngu", 17: "ngau", 18: "buon", 20: "dethuong",
        21: "chao", 22: "buon", 23: "dethuong", 25: "yeu",
        27: "dethuong", 28: "yeu", 29: "buon", 30: "yeu",
        31: "dethuong", 32: "yeu", 33: "cuoi", 34: "gian",
        36: "dethuong", 37: "ngu", 38: "yeu",
    }, {7, 19, 24, 26, 35}),
    "BrokenCats": ("cuoi", {
        0: "gian", 2: "chao", 4: "soc", 6: "ngau", 7: "ngu",
        9: "anuong", 11: "soc", 12: "ngu", 13: "gian", 14: "soc",
        16: "gian", 18: "soc", 19: "soc", 21: "nghi", 23: "soc",
        24: "nghi", 30: "nghi", 31: "ngu", 32: "buon", 34: "nghi",
        35: "buon", 37: "dethuong", 38: "chao", 39: "soc",
        43: "ngau", 44: "cuoi", 45: "ngu", 46: "ngau", 47: "cuoi",
        48: "cuoi", 49: "cuoi", 50: "soc", 51: "cuoi", 52: "ngu",
        53: "ngu", 54: "soc", 56: "cuoi", 57: "gian", 62: "ngau",
        63: "ngu",
    }, {8, 26, 27, 28, 29, 33, 40, 42, 55, 58, 59, 60, 61}),
    "Lovekittens": ("yeu", {
        1: "soc", 3: "soc", 10: "cuoi", 19: "cuoi", 25: "cuoi",
        31: "buon", 33: "ngu", 34: "dethuong", 39: "ngu",
        40: "yeu", 43: "cuoi", 44: "cuoi", 45: "cuoi", 46: "buon",
        50: "cuoi", 51: "nghi", 52: "gian", 53: "cuoi",
    }, {48, 49}),
    "gatinhuus": ("cuoi", {
        0: "soc", 11: "buon", 12: "dethuong", 13: "cuoi",
        14: "yeu", 15: "ngu", 16: "ngu", 17: "cuoi", 18: "nghi",
        19: "nghi", 21: "gian", 22: "ngau", 23: "nghi",
        24: "ngau", 25: "soc", 26: "nghi", 27: "nghi",
        28: "dethuong", 29: "dethuong", 30: "dethuong",
        31: "dethuong", 32: "gian", 34: "ngu", 35: "cuoi",
        37: "ngau", 38: "soc", 39: "buon", 40: "ngu",
        41: "dethuong", 42: "cuoi", 43: "dethuong", 44: "cuoi",
        45: "soc", 46: "buon", 47: "dethuong", 49: "ngau",
        50: "soc", 51: "gian", 52: "ngau", 53: "cuoi",
        54: "cuoi", 55: "cuoi", 56: "buon", 58: "nghi",
        60: "dethuong", 61: "cuoi", 62: "soc", 63: "chao",
    }, {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 20, 33, 36, 48, 57, 59}),
    "miawwmiawwalsvaiyain_by_fStikBot": ("dethuong", {
        0: "gian", 1: "ngau", 2: "cuoi", 3: "yeu", 4: "chao",
        5: "yeu", 7: "nghi", 9: "buon", 10: "buon", 11: "ngu",
        12: "cuoi", 13: "ngau", 15: "buon", 16: "cuoi",
        17: "buon", 18: "chao", 19: "soc", 20: "nghi",
        21: "chao", 23: "nghi", 24: "dilam", 25: "buon",
        26: "buon", 27: "ngu", 28: "ngu", 29: "ngu", 30: "ngu",
        32: "gian", 34: "nghi", 40: "buon", 41: "soc",
        42: "gian", 43: "cuoi", 44: "ngu", 45: "buon",
        46: "cuoi", 47: "yeu", 48: "chao", 50: "buon",
        51: "cuoi", 53: "yeu", 54: "soc",
    }, {14, 22, 33, 52}),
    "Qubylin": ("dethuong", {
        2: "cuoi", 3: "buon", 9: "ngu", 28: "anuong",
        30: "soc", 31: "nghi", 33: "gian", 37: "yeu",
    }, set(range(64)) - {2, 3, 9, 28, 30, 31, 33, 37}),
    "HamstersTG": ("cuoi", {
        2: "dethuong", 3: "soc", 5: "chao", 7: "cuoi",
        14: "cuoi", 16: "chucmung", 20: "cuoi", 23: "ngu",
        24: "buon",
    }, {6, 13, 17, 21}),
    "SillyGoofyHamster": ("cuoi", {}, set(range(36, 80))),
    "DogeTheDog": ("cuoi", {}, set()),
    "RaccoonReactions": ("dethuong", {
        1: "nghi", 2: "ngu", 3: "ngu", 6: "nghi", 7: "chao",
        8: "cuoi", 9: "anuong", 10: "cuoi", 13: "yeu", 15: "anuong",
        16: "cuoi", 17: "anuong", 18: "ngu", 20: "cuoi", 21: "ngu",
        22: "soc", 23: "cuoi", 24: "anuong", 25: "chao", 26: "anuong",
        27: "yeu", 29: "nghi", 30: "cuoi", 31: "anuong", 32: "ngu",
        33: "cuoi", 35: "chao", 38: "chao", 39: "anuong", 40: "yeu",
        41: "ngu", 43: "anuong", 44: "ngu", 45: "anuong",
        46: "dilam", 47: "gian", 48: "cuoi", 49: "buon", 50: "anuong",
    }, {51, 52, 53, 54}),
    "LolAnimals": ("cuoi", {
        2: "soc", 3: "chao", 5: "buon", 6: "ngu", 7: "chao",
        8: "soc", 9: "cuoi", 14: "dethuong", 15: "nghi",
        17: "soc", 18: "ngu", 23: "buon", 24: "ngu", 27: "dethuong",
        28: "ngu", 29: "cuoi", 30: "soc", 33: "soc", 34: "ngu",
        36: "dethuong", 37: "ngu", 39: "chao", 40: "gian",
        41: "buon", 42: "nghi", 43: "ngau", 44: "nghi",
        45: "cuoi", 46: "soc", 48: "soc", 49: "ngu", 52: "nghi",
        53: "dethuong", 54: "cuoi", 55: "dethuong", 56: "ngu",
        59: "dethuong", 60: "dethuong", 61: "ngu", 62: "buon",
    }, {11, 12, 13, 22, 31, 38}),
    "BasicDogMeme": ("ngau", {
        0: "yeu", 2: "ngau", 4: "dethuong", 7: "yeu", 10: "cuoi",
        11: "cuoi", 12: "soc", 13: "buon", 15: "chucmung",
        17: "cuoi", 18: "nghi", 19: "chao", 20: "chao",
        21: "dilam", 22: "ngau", 23: "chao", 24: "gian",
        27: "anuong", 28: "anuong", 29: "anuong", 30: "anuong",
        31: "anuong", 32: "cuoi", 33: "anuong", 35: "cuoi",
        36: "ngu", 37: "nghi", 38: "ngau",
    }, {8, 9, 34, 39}),
    "Goose_honk": ("cuoi", {
        1: "yeu", 2: "gian", 11: "gian", 14: "cuoi", 16: "nghi",
        17: "nghi", 19: "buon",
    }, {0, 3, 5, 8, 9, 10, 12, 13, 15, 18, 20}),
    "cats_memes_tiktok": ("cuoi", {
        1: "gian", 4: "nghi", 11: "soc", 12: "nghi", 35: "soc",
        38: "dethuong", 53: "nghi", 55: "buon", 57: "nghi",
    }, set(range(64)) - {1, 4, 11, 12, 35, 38, 53, 55, 57}),
}

# Chữ Việt vẽ thêm cho meme mới chọn lọc (pack, chỉ số) -> chữ
TEXT = {
    ("BrokenCats", 18): "Hét nè", ("BrokenCats", 35): "Cứu tui",
    ("BrokenCats", 57): "Nhìn gì?", ("gatinhuus", 25): "Ủa alo?",
    ("gatinhuus", 42): "Cười xỉu", ("gatinhuus", 50): "Sốc ngang",
    ("Lovekittens", 45): "He he", ("miawwmiawwalsvaiyain_by_fStikBot", 9): "Khóc thét",
    ("Pepetopanim", 30): "Buồn quá", ("BoysClub", 12): "Kệ đi",
    ("EggYolk", 13): "Khóc luôn", ("capybaraandco", 23): "Điên rồi",
}

def dhash(im):
    g = im.convert("RGBA")
    bg = Image.new("RGBA", g.size, (255, 255, 255, 255))
    bg.alpha_composite(g)
    small = bg.convert("L").resize((17, 16))
    px = list(small.getdata())
    bits = 0
    for y in range(16):
        for x in range(16):
            bits = (bits << 1) | (1 if px[y * 17 + x] > px[y * 17 + x + 1] else 0)
    return bits

def is_dup(h, seen):
    return any(bin(h ^ s).count("1") <= 10 for s in seen)

def normalize(im, text=None):
    im = im.convert("RGBA")
    alpha = im.split()[3]
    if alpha.getextrema()[0] < 200:
        bbox = alpha.point(lambda v: 255 if v > 12 else 0).getbbox()
        if bbox:
            im = im.crop(bbox)
    max_h = SIZE - 64 if text else SIZE - 8
    scale = min((SIZE - 8) / im.width, max_h / im.height)
    if scale != 1:
        im = im.resize((max(1, round(im.width * scale)),
                        max(1, round(im.height * scale))),
                       Image.LANCZOS)
    canvas = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    canvas.alpha_composite(im, ((SIZE - im.width) // 2,
                                (SIZE - im.height) // 2 - (28 if text else 0)))
    if text:
        draw = ImageDraw.Draw(canvas)
        size = 44
        while size > 20:
            font = ImageFont.truetype(FONT, size)
            if draw.textlength(text, font=font) <= SIZE - 24:
                break
            size -= 4
        font = ImageFont.truetype(FONT, size)
        w = draw.textlength(text, font=font)
        draw.text(((SIZE - w) / 2, SIZE - size - 14), text, font=font,
                  fill=(255, 255, 255, 255), stroke_width=6,
                  stroke_fill=(0, 0, 0, 255))
    return canvas

def encode(im, quality=80):
    buf = io.BytesIO()
    im.save(buf, "WEBP", quality=quality, method=4)
    return buf.getvalue()

def main():
    entries = []
    seen = []
    # Bộ cũ 255
    manifest_old = json.loads((OLD / "manifest.json").read_text())
    for entry in manifest_old:
        path = OLD / "webp" / entry["file"]
        im = Image.open(path)
        emo = old_emotion(entry)
        name = f"{entry['group']}-{entry['name']}"
        entries.append({
            "emotion": emo, "name": name, "image": im.copy(),
            "source": entry.get("source", "pack-v28"),
            "text": entry.get("text"),
        })
        seen.append(dhash(im))
    print("old", len(entries))
    # Pack mới
    skipped_dup = skipped_bad = 0
    for pack, (default, overrides, skip) in PACKS.items():
        folder = SRC / pack
        if not folder.exists():
            print("missing pack", pack)
            continue
        added = 0
        for f in sorted(folder.glob("*.bin")):
            idx = int(f.stem)
            if idx in skip:
                continue
            try:
                im = Image.open(f)
                im.load()
            except Exception:
                skipped_bad += 1
                continue
            if min(im.size) < 200:
                skipped_bad += 1
                continue
            h = dhash(im)
            if is_dup(h, seen):
                skipped_dup += 1
                continue
            seen.append(h)
            emo = overrides.get(idx, default)
            text = TEXT.get((pack, idx))
            entries.append({
                "emotion": emo,
                "name": f"{pack.lower()}-{idx:02d}",
                "image": normalize(im, text),
                "source": f"sticked.app/market/{pack}#{idx}",
                "text": text,
            })
            added += 1
        print(pack, "added", added)
    print("total", len(entries), "dup", skipped_dup, "bad", skipped_bad)
    # Chuẩn hóa bộ cũ (chưa normalize ở trên để giữ chữ cũ nguyên)
    for e in entries[:255]:
        e["image"] = normalize(e["image"])
    # Encode, cân dung lượng: q80, quá 12MB thì q72
    for quality in (80, 72, 68, 65):
        from concurrent.futures import ThreadPoolExecutor
        with ThreadPoolExecutor(4) as ex:
            encoded = list(ex.map(
                lambda e: encode(e["image"], quality), entries))
        total = sum(len(b) for b in encoded)
        print("quality", quality, "total MB", round(total / 1e6, 2))
        if total <= 12_500_000:
            break
    # Xuất
    webp_dir = OUT / "webp"; b64_dir = OUT / "b64"
    for d in (webp_dir, b64_dir):
        if d.exists():
            shutil.rmtree(d)
        d.mkdir(parents=True)
    if ASSETS.exists():
        for f in ASSETS.glob("*.b64"):
            f.unlink()
    ASSETS.mkdir(parents=True, exist_ok=True)
    manifest = []
    used_names = Counter()
    for e, data in zip(entries, encoded):
        base = f"pack30_{e['emotion']}_{e['name']}"
        used_names[base] += 1
        if used_names[base] > 1:
            base = f"{base}-{used_names[base]}"
        fname = base + ".webp"
        (webp_dir / fname).write_bytes(data)
        b64 = base64.encodebytes(data)
        (b64_dir / (fname + ".b64")).write_bytes(b64)
        (ASSETS / (fname + ".b64")).write_bytes(b64)
        manifest.append({
            "file": fname, "emotion": e["emotion"], "name": e["name"],
            "source": e["source"], "text": e["text"],
            "bytes": len(data),
            "sha256": hashlib.sha256(data).hexdigest(),
        })
    (OUT / "manifest.json").write_text(
        json.dumps(manifest, ensure_ascii=False, indent=1))
    counts = Counter(e["emotion"] for e in entries)
    print("counts", dict(counts))
    print("total bytes", sum(len(b) for b in encoded))
    # Contact sheet 96px
    cols = 16
    cell = 96
    rows = (len(entries) + cols - 1) // cols
    sheet = Image.new("RGB", (cols * cell, rows * cell), (245, 245, 245))
    for i, e in enumerate(entries):
        thumb = e["image"].copy()
        thumb.thumbnail((cell - 4, cell - 4))
        bg = Image.new("RGBA", (cell, cell), (255, 255, 255, 255))
        bg.alpha_composite(thumb, ((cell - thumb.width) // 2,
                                   (cell - thumb.height) // 2))
        sheet.paste(bg.convert("RGB"), ((i % cols) * cell, (i // cols) * cell))
    sheet.save(OUT / "contact-sheet-v30.png")
    print("sheet", sheet.size)

if __name__ == "__main__":
    main()
