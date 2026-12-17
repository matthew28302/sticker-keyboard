#!/usr/bin/env python3
"""Vá audit v3.0 B4 cho pack30 (chạy một lần trên bộ 869 sticker).

1. Khử trùng hình thật: MAE thumbnail 32x32 (nền trắng, LANCZOS)
   < 3,0 — đúng phương pháp tester đo ra 71 cặp trùng. Mỗi cặp giữ
   1 bản: ưu tiên biểu cảm hiếm/đúng nghĩa (cân chip yếu), tên meme
   curated, file nặng hơn (nét hơn).
2. Chữ nước ngoài sót: sửa thành chữ Việt/xóa chữ ở chỗ sửa sạch
   được (Doge WOW/TELL ME MORE..., I'm OK, KISSING BOOTH, THIS IS
   FINE, hug department, EWWW, NO, meh, WAOW, OMG, WELL..., chữ
   Hán/Nga/Bồ Đào Nha), bỏ hẳn chỗ chữ là nội dung chính và sửa
   sẽ giả (NAO, WTF, not hehe, love gun...).
3. Cân biểu cảm yếu: chuyển sticker tiệc/quà/bánh sang Chúc mừng,
   sticker kèm chữ Việt sang Kèm chữ, sticker họp/biểu đồ/thứ Hai
   sang Đi làm/học, trà sữa sang Ăn uống.
Cập nhật đồng bộ webp/ + b64/ + assets stickers-b64 + manifest.json.
"""
import base64
import hashlib
import io
import json
import pathlib
from collections import Counter

import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = pathlib.Path.home() / "workspace/sticker-keyboard"
PACK = ROOT / "sticker-pack-v30"
WEBP = PACK / "webp"
B64 = PACK / "b64"
ASSETS = ROOT / "app/src/main/assets/stickers-b64"
FONT = "/usr/share/fonts/truetype/noto/NotoSans-Black.ttf"

manifest = json.loads((PACK / "manifest.json").read_text())
assert len(manifest) == 869, f"chỉ chạy trên bộ gốc 869, thấy {len(manifest)}"
by_file = {x["file"]: x for x in manifest}

# ---------- 1. Tìm cặp trùng hình ----------
files = sorted(by_file)
thumbs = []
for name in files:
    im = Image.open(WEBP / name).convert("RGBA")
    bg = Image.new("RGBA", im.size, (255, 255, 255, 255))
    thumb = Image.alpha_composite(bg, im).convert("RGB").resize(
        (32, 32), Image.LANCZOS)
    thumbs.append(np.asarray(thumb, dtype=np.float32).ravel())
arr = np.stack(thumbs)
pairs = []
for i in range(len(files)):
    mae = np.abs(arr[i + 1:] - arr[i]).mean(axis=1)
    for j, m in enumerate(mae):
        if m < 3.0:
            pairs.append((float(m), files[i], files[i + 1 + j]))
print(f"cặp trùng MAE<3: {len(pairs)}")
assert len(pairs) == 71

RARITY = {"chucmung": 50, "chu": 45, "dilam": 40, "anuong": 35,
          "gian": 30, "chao": 28, "ngau": 24, "buon": 20,
          "nghi": 19, "ngu": 18, "soc": 16, "yeu": 12,
          "dethuong": 8, "cuoi": 0}
KEYWORDS = {
    "cuoi": ["cuoi", "haha", "he-"],
    "buon": ["buon", "khoc", "suy"],
    "gian": ["gian", "dien", "lua"],
    "soc": ["soc", "omg", "wtf", "ua", "ha"],
    "ngu": ["ngu", "met", "chan"],
    "nghi": ["nghi", "liem", "hoi"],
    "ngau": ["ngau", "khoe", "cam-lanh"],
    "chao": ["chao", "ok", "like", "vo-tay", "xin"],
    "yeu": ["yeu", "tim", "hon", "om", "thuong"],
    "dethuong": ["dethuong", "de-thuong", "dang-yeu", "mochi", "dudu"],
    "anuong": ["cafe", "an-", "tra-sua", "anuong"],
    "dilam": ["deadline", "code", "lam-viec", "dilam", "hop", "sep",
              "tang-ca", "luong", "bac-si"],
    "chucmung": ["sinh-nhat", "chucmung", "li-xi"],
    "chu": ["chu-"],
}
# Bản giữ bắt buộc (bản sẽ sửa chữ nước ngoài / đúng biểu cảm yếu).
KEEP_OVERRIDE = {
    frozenset(["pack30_chao_meme-meo-im-ok.webp",
               "pack30_chao_memeswithcats-21.webp"]):
        "pack30_chao_meme-meo-im-ok.webp",
    frozenset(["pack30_cuoi_dogethedog-02.webp",
               "pack30_cuoi_meme-doge-wow.webp"]):
        "pack30_cuoi_dogethedog-02.webp",
    frozenset(["pack30_cuoi_meme-pepe-this-is-fine.webp",
               "pack30_cuoi_pepetopanim-36.webp"]):
        "pack30_cuoi_meme-pepe-this-is-fine.webp",
    frozenset(["pack30_yeu_boysclub-16.webp",
               "pack30_yeu_meme-apu-om.webp"]):
        "pack30_yeu_meme-apu-om.webp",
    frozenset(["pack30_yeu_meme-meo-hon.webp",
               "pack30_yeu_memeswithcats-01.webp"]):
        "pack30_yeu_meme-meo-hon.webp",
}


def keeper_score(name):
    entry = by_file[name]
    score = RARITY.get(entry["emotion"], 10)
    stem = name.split("_", 2)[-1]
    if any(k in stem for k in KEYWORDS.get(entry["emotion"], [])):
        score += 6
    if stem.startswith(("meme-", "genz-", "chu-", "dongvat-",
                        "hoatdong-", "dilam-", "chucmung-",
                        "anuong-")):
        score += 3
    score += min(entry["bytes"] / 20000.0, 2.0)
    return score


removed = {}  # file -> lý do
for mae, a, b in pairs:
    keep = KEEP_OVERRIDE.get(frozenset([a, b]))
    if keep is None:
        keep = a if keeper_score(a) >= keeper_score(b) else b
    drop = b if keep == a else a
    removed[drop] = f"trùng hình với {keep} (MAE {mae:.2f})"

# ---------- 2. Chữ nước ngoài: bỏ hẳn ----------
FOREIGN_REMOVE = {
    "pack30_dethuong_lolanimals-14.webp": "chữ Nga dưới ảnh",
    "pack30_buon_lovekittens-46.webp": "chữ 'not hehe'",
    "pack30_gian_gatinhuus-21.webp": "chữ 'NAO'",
    "pack30_soc_meme-meo-wtf.webp": "chữ 'WTF'",
    "pack30_yeu_lovekittens-27.webp": "nhãn 'love gun'",
    "pack30_ngu_boysclub-12.webp":
        "chữ 'meh' + trùng nhân vật meme-apu-ke-di, sai biểu cảm Ngủ",
    "pack30_buon_brokencats-35.webp": "chữ 'HALP' trên nền cát",
    "pack30_buon_gatinhuus-11.webp": "chữ 'Desculpa, vai??'",
    "pack30_gian_basicdogmeme-24.webp": "chữ 'NO NO' hai bên mặt",
    "pack30_cuoi_meme-apu-ke-di.webp":
        "chữ 'meh' đè vai, xóa để lại vệt đen",
}
for name, why in FOREIGN_REMOVE.items():
    removed.setdefault(name, why)

# ---------- 2b. Chữ nước ngoài: sửa thành chữ Việt ----------
# Mỗi mục: (hộp xóa [x0,y0,x1,y1] hoặc None, màu nền hộp hoặc None
# = trong suốt, chữ Việt thay thế hoặc None, vị trí chữ, cỡ chữ,
# màu chữ, màu viền chữ). Tọa độ trên canvas 384x384.
EDITS = {
    # Loạt Doge chữ Anh -> chữ Việt (chuyển sang chip Kèm chữ).
    "pack30_cuoi_dogethedog-00.webp":
        ((0, 190, 384, 384), None, "Chó nè", (192, 242), 66,
         "#8A5A12", "white"),
    "pack30_cuoi_dogethedog-02.webp":
        ((0, 190, 384, 384), None, "Đỉnh vậy!", (192, 242), 62,
         "#8A5A12", "white"),
    "pack30_cuoi_dogethedog-03.webp":
        ((0, 190, 384, 384), None, "Kể tiếp đi", (192, 242), 60,
         "#8A5A12", "white"),
    "pack30_cuoi_dogethedog-04.webp":
        ((0, 190, 384, 384), None, "Sâu sắc ghê", (192, 242), 56,
         "#8A5A12", "white"),
    "pack30_cuoi_dogethedog-05.webp":
        ((0, 190, 384, 384), None, "Nhiều ghê", (192, 242), 62,
         "#8A5A12", "white"),
    "pack30_cuoi_dogethedog-07.webp":
        ((0, 190, 384, 384), None, "Hay ho ghê", (192, 242), 60,
         "#8A5A12", "white"),
    "pack30_cuoi_dogethedog-08.webp":
        ((0, 190, 384, 384), None, "Lấp lánh", (192, 242), 62,
         "#8A5A12", "white"),
    "pack30_cuoi_dogethedog-09.webp":
        ((0, 190, 384, 384), None, "Sợ ghê", (192, 242), 66,
         "#8A5A12", "white"),
    # I'm OK -> Ổn mà!
    "pack30_chao_meme-meo-im-ok.webp":
        ((0, 0, 138, 178), None, "Ổn\nmà!", (66, 78), 52,
         "#D61F1F", "white"),
    # KISSING BOOTH -> Hôn nè (biển nền kem).
    "pack30_yeu_meme-meo-hon.webp":
        ((18, 258, 366, 372), "#F3DFBA", "Hôn nè", (192, 316), 74,
         "#D61F1F", None),
    # THIS IS FINE. -> Ổn mà. (bong bóng thoại trắng).
    "pack30_cuoi_meme-pepe-this-is-fine.webp":
        ((98, 8, 372, 52), "white", "Ổn mà.", (235, 30), 38,
         "black", None),
    # hug department always OPEN -> Ôm nè!
    "pack30_yeu_meme-apu-om.webp":
        ((0, 0, 384, 148), None, "Ôm nè!", (192, 64), 68,
         "#1FA84F", "white"),
    # meh -> xóa, giữ Kệ đi.
    # EWWW -> xóa, giữ Chê! / mặt mèo giận.
    "pack30_cuoi_meme-meo-che.webp":
        ((40, 0, 350, 78), None, None, None, None, None, None),
    # WAOW! -> xóa, giữ Đúng nhận sai cãi.
    "pack30_cuoi_meme-soyjak-het.webp":
        ((245, 0, 384, 92), None, None, None, None, None, None),
    # NO -> xóa, giữ Không bé ơi / mặt mèo.
    # Chữ Hán 歪~ -> xóa.
    "pack30_dethuong_dudu-dudu-20.webp":
        ((128, 0, 232, 56), None, None, None, None, None, None),
    "pack30_dethuong_dudu-dudu-24.webp":
        ((168, 8, 262, 62), None, None, None, None, None, None),
    # Desculpa, vai?? -> xóa dải chữ dưới (nền đen).
    # NO NO hai vòng vàng -> xóa.
    # OMG -> Trời ơi!
    "pack30_soc_meme-meo-omg.webp":
        ((0, 272, 384, 384), None, "Trời ơi!", (192, 328), 62,
         "white", "black"),
    # WELL WELL WELL -> xóa.
    # WTF?! (chip Kèm chữ) -> Gì vậy?!
    "pack30_ngau_meme-meo-ngau-2.webp":
        ((0, 0, 186, 268), None, None, None, None, None, None),
    "pack30_chu_chu-wtf.webp":
        ((40, 298, 350, 384), None, "Gì vậy?!", (192, 340), 60,
         "#F5C400", "black"),
}
CLONE_EDITS = {}


# Xóa chữ theo màu (chữ đè lên nhân vật, xóa hộp sẽ cắt nhân vật):
# tên -> (hộp, loại màu chữ).
COLOR_ERASE = {
    "pack30_gian_memeswithcats-06.webp": ((0, 0, 384, 82), "cyan"),
    "pack30_yeu_meme-meo-khong-be-oi.webp": ((0, 0, 185, 145), "red"),
    "pack30_gian_memeswithcats-05.webp": ((0, 0, 190, 165), "red"),
    "pack30_ngau_meme-meo-ngau-2.webp": ((185, 0, 240, 265), "orange"),
    "pack30_yeu_meme-apu-om.webp": ((0, 132, 384, 178), "green"),
}
SAMPLE_FILL = {}


def _is_text_color(kind, r, g, b):
    if kind == "green":
        return (g > 90 and g > r + 15 and g > b + 10) or \
            min(r, g, b) > 168
    if kind == "cyan":
        return (b > 130 and g > 130 and r < 170) or \
            (b > 148 and g > 148 and r > 120)
    if kind == "red":
        return (r > 140 and g < 100 and b < 100) or \
            min(r, g, b) > 178
    if kind == "orange":
        return r > 150 and r - b > 35 and g > 95
    return False


def apply_edit(name):
    im = Image.open(WEBP / name).convert("RGBA")
    if name in SAMPLE_FILL:
        px = im.load()
        for (x0, y0, x1, y1) in SAMPLE_FILL[name]:
            border = [px[x, y0] for x in range(x0, x1)] + \
                [px[x, y1 - 1] for x in range(x0, x1)]
            avg = tuple(sum(c[i] for c in border) // len(border)
                        for i in range(3)) + (255,)
            ImageDraw.Draw(im).rectangle((x0, y0, x1, y1), fill=avg)
        return im
    if name in COLOR_ERASE and name not in EDITS:
        # Xoa cung dai tren (vien chu con sot o mep tren).
        pre_clear = {
            "pack30_gian_memeswithcats-06.webp": (0, 0, 384, 78),
            "pack30_yeu_meme-meo-khong-be-oi.webp": (0, 0, 205, 82),
            "pack30_gian_memeswithcats-05.webp": (0, 0, 210, 82),
        }.get(name)
        if pre_clear:
            bx = pre_clear
            im.paste(Image.new("RGBA", (bx[2] - bx[0], bx[3] - bx[1]),
                               (0, 0, 0, 0)), (bx[0], bx[1]))
        (x0, y0, x1, y1), kind = COLOR_ERASE[name]
        px = im.load()
        for yy in range(y0, min(y1, 384)):
            for xx in range(x0, min(x1, 384)):
                r, g, b, a = px[xx, yy]
                keep = (r > 185 and g > 135 and b < 120) or \
                    (r > 165 and g < 115 and b < 115)
                if a > 0 and _is_text_color(kind, r, g, b) and \
                        not (name.endswith("meme-apu-ke-di.webp")
                             and keep):
                    px[xx, yy] = (0, 0, 0, 0)
                elif a > 0 and name.endswith("meme-apu-ke-di.webp") \
                        and not keep:
                    # Vien den cua chu meh: xoa not, giu vang/do.
                    px[xx, yy] = (0, 0, 0, 0)
        return im
    if name in CLONE_EDITS:
        (x0, y0, x1, y1), (sx0, sy0, sx1, sy1) = CLONE_EDITS[name]
        patch = im.crop((sx0, sy0, sx1, sy1)).transpose(
            Image.FLIP_LEFT_RIGHT).resize((x1 - x0, y1 - y0))
        im.paste(patch, (x0, y0))
        return im
    box, fill, text, pos, size, color, stroke = EDITS[name]
    draw = ImageDraw.Draw(im)
    if fill is None:
        # Xóa về trong suốt.
        clear = Image.new("RGBA", (box[2] - box[0], box[3] - box[1]),
                          (0, 0, 0, 0))
        im.paste(clear, (box[0], box[1]))
        draw = ImageDraw.Draw(im)
    else:
        draw.rectangle(box, fill=fill)
    if name in COLOR_ERASE:
        (x0, y0, x1, y1), kind = COLOR_ERASE[name]
        px = im.load()
        for yy in range(y0, min(y1, 384)):
            for xx in range(x0, min(x1, 384)):
                r, g, b, a = px[xx, yy]
                if a > 0 and _is_text_color(kind, r, g, b):
                    px[xx, yy] = (0, 0, 0, 0)
        draw = ImageDraw.Draw(im)
    if text:
        font = ImageFont.truetype(FONT, size)
        draw.multiline_text(
            pos, text, font=font, fill=color, anchor="mm",
            align="center", stroke_width=6 if stroke else 0,
            stroke_fill=stroke)
    return im


# ---------- 3. Cân biểu cảm yếu ----------
REASSIGN = {}
for name in [
    # Tiệc/quà/bánh/karaoke/champagne/tiền -> Chúc mừng.
    "pack30_cuoi_genz-chot.webp", "pack30_cuoi_genz-dinh-noc.webp",
    "pack30_cuoi_genz-kich-tran.webp",
    "pack30_dethuong_dudu-dudu-07.webp",
    "pack30_dethuong_dudu-dudu-14.webp",
    "pack30_dethuong_dudu-dudu-21.webp",
    "pack30_dethuong_raccoonreactions-28.webp",
    "pack30_yeu_capybaraandco-15.webp",
    "pack30_soc_eggyolk-14.webp",
    "pack30_soc_hoatdong-hat-karaoke.webp",
    "pack30_soc_hoatdong-nhay-mua.webp",
    "pack30_nghi_chucmung-thoi-ken-tiec.webp",
    "pack30_anuong_basicdogmeme-28.webp",
    "pack30_ngau_memeswithcats-12.webp",
    "pack30_ngau_capybaraandco-10.webp",
]:
    REASSIGN[name] = "chucmung"
for name in [
    # Sticker kèm chữ Việt -> Kèm chữ.
    "pack30_cuoi_gatinhuus-42.webp",
    "pack30_cuoi_meme-apu-bong-ngo.webp",
    "pack30_cuoi_meme-apu-cai.webp",
    "pack30_cuoi_meme-apu-chill.webp",
    "pack30_cuoi_meme-cuoi-lon.webp",
    "pack30_cuoi_meme-doge-lien.webp",
    "pack30_cuoi_meme-meo-cuoi-e.webp",
    "pack30_cuoi_meme-meo-het.webp",
    "pack30_cuoi_meme-meo-lien.webp",
    "pack30_cuoi_meme-pepe-bong-ngo.webp",
    "pack30_cuoi_meme-pepe-chiu-luon.webp",
    "pack30_cuoi_meme-pepe-he-2.webp",
    "pack30_cuoi_meme-pepe-he-toan.webp",
    "pack30_cuoi_meme-pepe-he.webp",
    "pack30_cuoi_meme-pepe-mat-to-2.webp",
    "pack30_cuoi_meme-pepe-o-roi-sao.webp",
    "pack30_cuoi_meme-soyjak-het.webp",
    "pack30_cuoi_meme-wojak-mat-do.webp",
    # Loạt Doge vừa sửa chữ Việt -> Kèm chữ.
    "pack30_cuoi_dogethedog-00.webp",
    "pack30_cuoi_dogethedog-02.webp",
    "pack30_cuoi_dogethedog-03.webp",
    "pack30_cuoi_dogethedog-04.webp",
    "pack30_cuoi_dogethedog-05.webp",
    "pack30_cuoi_dogethedog-07.webp",
    "pack30_cuoi_dogethedog-08.webp",
]:
    REASSIGN[name] = "chu"
REASSIGN["pack30_cuoi_dogethedog-09.webp"] = "soc"  # Sợ ghê
for name in [
    "pack30_buon_dilam-hop-buon-ngu.webp",
    "pack30_soc_dilam-thu-hai.webp",
    "pack30_nghi_dilam-sep-nghiem.webp",
    "pack30_nghi_meme-meo-choi-game.webp",
]:
    REASSIGN[name] = "dilam"
REASSIGN["pack30_soc_anuong-tra-sua.webp"] = "anuong"

EDIT_TEXT = {
    "pack30_cuoi_dogethedog-00.webp": "Chó nè",
    "pack30_cuoi_dogethedog-02.webp": "Đỉnh vậy!",
    "pack30_cuoi_dogethedog-03.webp": "Kể tiếp đi",
    "pack30_cuoi_dogethedog-04.webp": "Sâu sắc ghê",
    "pack30_cuoi_dogethedog-05.webp": "Nhiều ghê",
    "pack30_cuoi_dogethedog-07.webp": "Hay ho ghê",
    "pack30_cuoi_dogethedog-08.webp": "Lấp lánh",
    "pack30_cuoi_dogethedog-09.webp": "Sợ ghê",
    "pack30_chao_meme-meo-im-ok.webp": "Ổn mà!",
    "pack30_yeu_meme-meo-hon.webp": "Hôn nè",
    "pack30_cuoi_meme-pepe-this-is-fine.webp": "Ổn mà.",
    "pack30_yeu_meme-apu-om.webp": "Ôm nè!",
    "pack30_soc_meme-meo-omg.webp": "Trời ơi!",
    "pack30_ngau_meme-meo-ngau-2.webp":
        ((0, 0, 186, 268), None, None, None, None, None, None),
    "pack30_chu_chu-wtf.webp": "Gì vậy?!",
}

# ---------- Áp dụng ----------
new_manifest = []
for entry in manifest:
    name = entry["file"]
    if name in removed:
        continue
    emotion = REASSIGN.get(name, entry["emotion"])
    stem = name[len("pack30_"):].split("_", 1)[1]
    new_name = f"pack30_{emotion}_{stem}"
    if name in EDITS or name in CLONE_EDITS or name in COLOR_ERASE or name in SAMPLE_FILL:
        im = apply_edit(name)
        buf = io.BytesIO()
        im.save(buf, "WEBP", quality=80, method=6)
        data = buf.getvalue()
    else:
        data = (WEBP / name).read_bytes()
    # Ghi webp + b64 (pack và assets) theo tên mới.
    (WEBP / new_name).write_bytes(data)
    encoded = base64.b64encode(data)
    (B64 / (new_name + ".b64")).write_bytes(encoded)
    (ASSETS / (new_name + ".b64")).write_bytes(encoded)
    if new_name != name:
        for old in (WEBP / name, B64 / (name + ".b64"),
                    ASSETS / (name + ".b64")):
            old.unlink(missing_ok=True)
    new_entry = dict(entry)
    new_entry.update(
        file=new_name,
        emotion=emotion,
        name=stem[:-len(".webp")],
        text=EDIT_TEXT.get(name, entry.get("text")),
        bytes=len(data),
        sha256=hashlib.sha256(data).hexdigest(),
    )
    new_manifest.append(new_entry)

for name in removed:
    for old in (WEBP / name, B64 / (name + ".b64"),
                ASSETS / (name + ".b64")):
        old.unlink(missing_ok=True)

(PACK / "manifest.json").write_text(
    json.dumps(new_manifest, ensure_ascii=False, indent=1) + "\n")

counts = Counter(x["emotion"] for x in new_manifest)
print(f"trước 869 -> sau {len(new_manifest)} "
      f"(bỏ {len(removed)}: 71 trùng + "
      f"{len(removed) - 71} chữ nước ngoài/trùng nhân vật)")
print("sửa chữ:", len(EDITS) + len(CLONE_EDITS) + len(COLOR_ERASE) + len(SAMPLE_FILL) - 1,
      "| chuyển biểu cảm:", len(REASSIGN))
for emotion in ["cuoi", "dethuong", "yeu", "buon", "gian", "soc",
                "ngu", "nghi", "ngau", "chao", "anuong", "dilam",
                "chucmung", "chu"]:
    print(f"  {emotion}: {counts[emotion]}")
print("tổng byte webp:", sum(x["bytes"] for x in new_manifest))
# Contact sheet moi (788 sticker, sap theo bieu cam).
order = ["cuoi", "dethuong", "yeu", "buon", "gian", "soc", "ngu",
         "nghi", "ngau", "chao", "anuong", "dilam", "chucmung", "chu"]
entries = sorted(new_manifest,
                 key=lambda x: (order.index(x["emotion"]), x["file"]))
cols, cell = 16, 96
rows = (len(entries) + cols - 1) // cols
sheet = Image.new("RGB", (cols * cell, rows * cell), (245, 245, 245))
for i, e in enumerate(entries):
    thumb = Image.open(WEBP / e["file"]).convert("RGBA")
    thumb.thumbnail((cell - 4, cell - 4))
    bg = Image.new("RGBA", (cell, cell), (255, 255, 255, 255))
    bg.alpha_composite(thumb, ((cell - thumb.width) // 2,
                               (cell - thumb.height) // 2))
    sheet.paste(bg.convert("RGB"), ((i % cols) * cell, (i // cols) * cell))
sheet.save(PACK / "contact-sheet-v30.png")
print("contact sheet", sheet.size)
