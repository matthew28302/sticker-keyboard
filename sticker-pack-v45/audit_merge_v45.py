#!/usr/bin/env python3
"""Audit gộp bộ + khử trùng pose v4.5 (vòng user chốt "gom
mấy cái giống nhau lại" + "sticker lặp nhiều").

Nạp sticker thật: đóng gói 1.010 (sticker-pack-v30/webp),
tải thêm 779 (sticker-packs/*.zip.b64), zip import đã gửi
trong your_files. Gán mỗi nguồn vào bộ gộp đề xuất, tính:
- MAE16 toàn khung như fingerprint v4.4 (ngưỡng <2,0)
- Điểm masked/bbox: cắt theo hộp alpha, resize 16x16, MAE
  RGB chỉ trên pixel có alpha + phạt lệch alpha — pose trùng
  khác nền/viền/cỡ vẫn gần, pose khác xa hơn.
Báo số trước/sau từng bộ gộp ở các ngưỡng và xuất contact
sheet các cặp gần nhất để mắt kiểm không mất pose khác.
"""
import base64
import hashlib
import io
import json
import pathlib
import zipfile
from collections import Counter, defaultdict

import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = pathlib.Path(__file__).resolve().parent.parent
YF = pathlib.Path.home() / "workspace/your_files"

# Nguồn đóng gói (theo đoạn nguồn trong tên file) -> bộ gộp.
BUNDLED_MAP = [
    (("aicapybara-", "aishibacorgi-", "aimeovanphong-",
      "aidongvat-", "aidaiduong-", "ai-", "dilam-",
      "nguoiyeu-", "chu-", "genz-", "dongvat-", "hoatdong-",
      "anuong-", "chucmung-"), "Meowlish AI"),
    (("meme-meo-", "brokencats-", "lovekittens-",
      "gatinhuus-", "miawwmiawwalsvaiyain_by_fstikbot-",
      "memeswithcats-", "cats_memes_tiktok-"), "Mèo meme"),
    (("meme-doge-", "meme-cheems-", "meme-cho-",
      "dogethedog-"), "Chó meme"),
    (("meme-pepe-", "meme-apu-", "pepetopanim-"), "Pepe"),
    (("meme-wojak", "meme-soyjak", "meme-"), "Meme chữ Việt"),
    (("sillygoofyhamster-", "hamsterstg-"), "Hamster"),
    (("capybaraandco-",), "Capybara"),
    (("lolanimals-", "raccoonreactions-", "goose_honk-"),
     "Thú meme"),
    (("mochi-mochi-",), "Mochi Peach"),
    (("dudu-dudu-",), "Bubu & Dudu"),
    (("eggyolk-",), "EggYolk"),
    (("qubylin-",), "Qubylin"),
]
DOWNLOADED_MAP = {
    "cinnamoroll": "Cinnamoroll",
    "meo-meme-anh": "Mèo meme", "meo-hoa-trang": "Mèo meme",
    "meo-luna": "Mèo meme",
    "mofusand": "Mofusand", "mofusand-2": "Mofusand",
    "capoo": "Capoo", "chiikawa": "Chiikawa",
    "vit-ech": "Vịt & ếch", "hamster-meme": "Hamster",
    "shiba": "Chó meme", "an-uong": "Ăn uống",
    "cap-doi": "Cặp đôi", "meme-chu-viet": "Meme chữ Việt",
    "shin-kirby": "Shin & Kirby",
}
IMPORT_MAP = {
    "banana-cat": "Mèo meme", "crying-cat": "Mèo meme",
    "meo-meme-anh-that": "Mèo meme",
    "meo-meme-anh-that-2": "Mèo meme",
    "meo-meme-viet": "Mèo meme",
    "meo-trang-no-hong": "Mèo meme",
    "meo-trang-no-hong-2": "Mèo meme",
    "cats-memes-tiktok-2": "Mèo meme",
    "cho-meme-anh-that": "Chó meme",
    "chihuahua-meme": "Chó meme",
    "corgi-1corgi-mrlee": "Chó meme", "pug-mao": "Chó meme",
    "be-shiba": "Chó meme", "shiba-inu-chubby": "Chó meme",
    "doge-cheems": "Chó meme", "doge-cheems-2": "Chó meme",
    "cho-meo-meme-dong": "Thú meme",
    "be-gai-bieu-cam": "Meme chữ Việt",
    "be-gai-bieu-cam-2": "Meme chữ Việt",
    "chill-guy": "Meme chữ Việt",
    "hamster": "Hamster", "hamsters-tg-2": "Hamster",
    "capybara-kapi-pipi": "Capybara",
    "goose-honk-2": "Thú meme",
    "gau-truc-meme-viet": "Gấu trúc",
    "gau-truc-meme-them": "Gấu trúc",
    "ai-capybara-chill": "Meowlish AI",
    "ai-shiba-corgi-meme": "Meowlish AI",
    "ai-meo-van-phong-luoi": "Meowlish AI",
    "dong-vat-bieu-cam-v31": "Meowlish AI",
    "dai-duong-bieu-cam-v32": "Meowlish AI",
    "bubu-dudu-them": "Bubu & Dudu",
    "bubu-dudu-them-tinh-dong": "Bubu & Dudu",
    "mochi-peach-them": "Mochi Peach",
    "mochi-peach-them-tinh-dong": "Mochi Peach",
    "peach-goma": "Mochi Peach",
    "milk-mocha": "Milk & Mocha", "pusheen": "Pusheen",
    "capoo": "Capoo", "chiikawa": "Chiikawa",
    "mofusand": "Mofusand", "quby": "Qubylin",
    "egg-yolk-2": "EggYolk", "donut": "Donut",
    "loopy-hong": "Loopy", "loopy-hong-tinh-dong": "Loopy",
    "sanrio": "Sanrio", "sumikko": "Sumikko",
    "usagyuuun": "Usagyuuun",
    "tho-bay-mau": "Thỏ bảy màu",
    "tho-bay-mau-tinh-dong": "Thỏ bảy màu",
    "vit-trang-heo-hong": "Vịt trắng heo hồng",
    "vit-trang-heo-hong-2": "Vịt trắng heo hồng",
    "trung-bac-thao-xanh": "Trứng Bắc Thảo Xanh",
    "trung-bac-thao-xanh-v2": "Trứng Bắc Thảo Xanh",
    "trung-bac-thao-xanh-v3": "Trứng Bắc Thảo Xanh",
}
GIF_MAP = {
    "bubu-dudu": "Bubu & Dudu", "mochi-peach": "Mochi Peach",
    "loopy-hong": "Loopy", "tho-bay-mau": "Thỏ bảy màu",
}


def bundled_group(name):
    rest = name[len("pack30_"):].split("_", 1)[-1]
    for prefixes, group in BUNDLED_MAP:
        if rest.startswith(prefixes):
            return group
    return "Khác:" + rest.split("-")[0]


def features(data):
    im = Image.open(io.BytesIO(data))
    frames = getattr(im, "n_frames", 1)
    delays = []
    if frames > 1:
        try:
            for i in range(min(frames, 400)):
                im.seek(i)
                delays.append(im.info.get("duration", 0))
        except Exception:
            pass
    im.seek(0)
    rgba = im.convert("RGBA")
    whole = np.asarray(
        rgba.resize((16, 16), Image.LANCZOS), dtype=np.float32)
    alpha = np.asarray(rgba)[:, :, 3]
    ys, xs = np.where(alpha > 16)
    if len(xs):
        box = (xs.min(), ys.min(), xs.max() + 1, ys.max() + 1)
        cropped = rgba.crop(box)
    else:
        cropped = rgba
    masked = np.asarray(
        cropped.resize((16, 16), Image.LANCZOS),
        dtype=np.float32)
    return whole, masked, frames, tuple(delays)


def load_all():
    items = []  # group, source, name, data
    for p in sorted((ROOT / "sticker-pack-v30/webp").glob("*")):
        if p.is_file():
            items.append((bundled_group(p.name), "dong-goi",
                          p.name, p.read_bytes()))
    catalog = json.loads(
        (ROOT / "sticker-packs/catalog.json").read_text())
    for pack in catalog["packs"]:
        raw = base64.b64decode(
            (ROOT / "sticker-packs" / pack.get("fileName", pack["id"] + ".zip.b64"))
            .read_bytes())
        with zipfile.ZipFile(io.BytesIO(raw)) as z:
            for info in z.infolist():
                if not info.is_dir():
                    items.append((
                        DOWNLOADED_MAP[pack["id"]], "tai-them",
                        info.filename, z.read(info.filename)))
    for p in sorted(YF.glob("meowlish-sticker-import-*.zip")):
        key = p.name[len("meowlish-sticker-import-"):-4]
        group = IMPORT_MAP.get(key)
        if group is None:
            print("CHUA GAN import", key)
            continue
        with zipfile.ZipFile(p) as z:
            for info in z.infolist():
                if not info.is_dir():
                    items.append((group, "import",
                                  p.name + ":" + info.filename,
                                  z.read(info.filename)))
    for p in sorted(YF.glob("meowlish-sticker-gif-*.zip")):
        key = p.name[len("meowlish-sticker-gif-"):-4]
        group = GIF_MAP.get(key)
        if group is None:
            continue
        with zipfile.ZipFile(p) as z:
            for info in z.infolist():
                if not info.is_dir():
                    items.append((group, "import",
                                  p.name + ":" + info.filename,
                                  z.read(info.filename)))
    return items


def masked_score(a, b):
    alpha_a, alpha_b = a[:, :, 3], b[:, :, 3]
    mask = np.maximum(alpha_a, alpha_b) > 96
    if mask.sum() < 8:
        return 999.0
    rgb = np.abs(a[:, :, :3] - b[:, :, :3])[mask].mean()
    alpha = np.abs(alpha_a - alpha_b).mean()
    return float(rgb + alpha * 0.35)


def distance_matrices(records):
    """Ma trận khoảng cách whole-MAE và masked, vector hóa."""
    whole = np.stack([r["whole"].reshape(-1) for r in records])
    masked = np.stack([r["masked"] for r in records])  # N,16,16,4
    n = len(records)
    whole_d = np.zeros((n, n), dtype=np.float32)
    masked_d = np.full((n, n), 999.0, dtype=np.float32)
    rgb = masked[:, :, :, :3].reshape(n, 256, 3)
    alpha = masked[:, :, :, 3].reshape(n, 256)
    for i in range(0, n, 64):
        chunk = slice(i, min(i + 64, n))
        whole_d[chunk] = np.abs(
            whole[chunk, None, :] - whole[None, :, :]).mean(axis=2)
        union = np.maximum(
            alpha[chunk, None, :], alpha[None, :, :]) > 96
        rgb_diff = np.abs(
            rgb[chunk, None, :, :] - rgb[None, :, :, :])
        rgb_sum = (rgb_diff * union[:, :, :, None]).sum(axis=(2, 3))
        union_n = union.sum(axis=2)
        alpha_mae = np.abs(
            alpha[chunk, None, :] - alpha[None, :, :]).mean(axis=2)
        with np.errstate(invalid="ignore", divide="ignore"):
            score = rgb_sum / np.maximum(union_n * 3, 1) \
                + alpha_mae * 0.35
        score[union_n < 8] = 999.0
        masked_d[chunk] = score
    return whole_d, masked_d


def dedupe_sim(records, dist, threshold):
    """Giữ bản động > nét (pixel) > lớn, như Kotlin ranking."""
    order = sorted(
        range(len(records)),
        key=lambda i: (not records[i]["animated"],
                       -records[i]["pixels"],
                       -len(records[i]["data"])))
    seen_sha = set()
    kept = []
    for i in order:
        r = records[i]
        if r["sha"] in seen_sha:
            continue
        seen_sha.add(r["sha"])
        dup = False
        for k in kept:
            other = records[k]
            if r["animated"] and other["animated"] and (
                    r["frames"] != other["frames"]
                    or r["delays"] != other["delays"]):
                continue
            if dist[i, k] < threshold:
                dup = True
                break
        if not dup:
            kept.append(i)
    return len(kept)


def main():
    items = load_all()
    print("tong sticker audit", len(items),
          Counter(s for _, s, _, _ in items))
    by_group = defaultdict(list)
    for group, source, name, data in items:
        try:
            whole, masked, frames, delays = features(data)
            with Image.open(io.BytesIO(data)) as im:
                pixels = im.width * im.height
        except Exception as e:
            print("LOI doc", name, e)
            continue
        by_group[group].append({
            "source": source, "name": name, "data": data,
            "whole": whole, "masked": masked,
            "animated": frames > 1, "frames": frames,
            "delays": delays, "pixels": pixels,
            "sha": hashlib.sha256(data).hexdigest(),
        })
    print(f"{'bo gop':24} {'truoc':>6} {'MAE<2':>6} "
          f"{'mask<6':>7} {'mask<7':>7} {'mask<9':>7} "
          f"{'mask<12':>8} {'mask<16':>8}")
    totals = Counter()
    nearest_pairs = []
    for group in sorted(by_group, key=lambda g: -len(by_group[g])):
        records = by_group[group]
        whole_d, masked_d = distance_matrices(records)
        row = [len(records),
               dedupe_sim(records, whole_d, 2.0),
               dedupe_sim(records, masked_d, 6.0),
               dedupe_sim(records, masked_d, 7.0),
               dedupe_sim(records, masked_d, 9.0),
               dedupe_sim(records, masked_d, 12.0),
               dedupe_sim(records, masked_d, 16.0)]
        totals.update(dict(zip(
            ["truoc", "mae2", "m6", "m7", "m9", "m12",
             "m16"], row)))
        print(f"{group:24} " + " ".join(f"{v:6}" for v in row))
        # Cặp gần nhất masked trong khoảng tranh cãi 4..18.
        dist = masked_d.copy()
        np.fill_diagonal(dist, 999.0)
        for i in range(len(records)):
            best_j = int(np.argmin(dist[i]))
            best = float(dist[i, best_j])
            if 6.0 <= best <= 12.0:
                nearest_pairs.append(
                    (best, group, records[i], records[best_j]))
    print("TONG", dict(totals))
    # Tập có sẵn trên panel Sticker (đóng gói + tải thêm đã
    # tải hết): số trước/sau khử trùng masked<7 từng bộ.
    print("--- CO SAN (dong goi + tai them) mask<7 ---")
    avail_total = [0, 0]
    for group in sorted(by_group, key=lambda g: -len(by_group[g])):
        records = [r for r in by_group[group]
                   if r["source"] in ("dong-goi", "tai-them")]
        if not records:
            continue
        _, masked_d = distance_matrices(records)
        kept = dedupe_sim(records, masked_d, 7.0)
        avail_total[0] += len(records)
        avail_total[1] += kept
        print(f"{group:24} {len(records):6} -> {kept:6}")
    print("CO SAN TONG", avail_total)
    nearest_pairs.sort(key=lambda x: x[0])
    # Contact sheet 24 cặp gần nhất khoảng tranh cãi.
    pairs = nearest_pairs[:24]
    cell, label_h = 110, 16
    sheet = Image.new(
        "RGB", (cell * 4, (cell + label_h) * 12), (245, 246, 248))
    draw = ImageDraw.Draw(sheet)
    try:
        font = ImageFont.truetype(
            "/usr/share/fonts/truetype/noto/NotoSans-Regular.ttf",
            11)
    except Exception:
        font = ImageFont.load_default()
    for idx, (dist, group, a, b) in enumerate(pairs):
        for col, rec in enumerate([a, b]):
            x = (idx % 2) * cell * 2 + col * cell
            y = (idx // 2) * (cell + label_h)
            im = Image.open(io.BytesIO(rec["data"]))
            im.seek(0)
            thumb = im.convert("RGBA")
            thumb.thumbnail((cell - 8, cell - 8))
            sheet.paste(thumb, (x + 4, y + 4), thumb)
            if col == 0:
                draw.text((x + 4, y + cell + 1),
                          f"{group} {dist:.1f}", font=font,
                          fill=(30, 34, 38))
    out = ROOT / "audit-v45-nearest-pairs.png"
    sheet.save(out)
    print("contact sheet", out, sheet.size)
    for dist, group, a, b in pairs:
        print(f"PAIR {dist:.2f} {group} | {a['name']} | {b['name']}")


if __name__ == "__main__":
    main()
