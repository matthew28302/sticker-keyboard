#!/usr/bin/env python3
"""Render mock panel v4.5 cỡ điện thoại 390dp cho tester so
Gboard (mock PIL, chưa phải Android/máy thật): đúng dp/màu/
layout code (tab 44, chip chạm 40/pill 28, chữ 12, padding
ngang 6, lề 1, lưới 5 cột 3 hàng), thumbnail sticker thật.

Trạng thái: hàng cha tab Sticker (🔍 + Gần đây/Ghim/Mèo/Chó/
Meme/Cute/Thú/AI thấy hết không lướt), nhóm Mèo bộ con tên
ngắn không số/badge, lưới Gần đây, tab Của tôi chỉ bộ import,
nhóm Cute bộ Mochi Peach đã gộp Peach Goma. Nhãn bỏ emoji vì
font PIL thiếu glyph (🔍 vẽ "Tìm", 📌 bỏ), Android thật hiện
emoji như code; bề ngang 🔍 tính 16dp khi assert vừa 390dp.
"""
import io
import pathlib
import zipfile
from PIL import Image, ImageDraw, ImageFont

ROOT = pathlib.Path(__file__).resolve().parent.parent
YF = pathlib.Path.home() / "workspace/your_files"
W, H = 390, 272
BG = (245, 246, 248)
ACCENT = (15, 118, 110)
FUNC = (232, 235, 238)
TEXT = (30, 34, 38)
MUTED = (105, 114, 124)
FONT = "/usr/share/fonts/truetype/noto/NotoSans-Regular.ttf"
BOLD = "/usr/share/fonts/truetype/noto/NotoSans-Bold.ttf"


def font(size, bold=False):
    return ImageFont.truetype(BOLD if bold else FONT, size)


def chip_width(draw, label):
    text = label.replace("🔍", "").replace("📌", "").strip()
    emoji = 16 + (3 if text else 0) if "🔍" in label else 0
    pin = 18 if "📌" in label else 0
    return int(draw.textlength(text, font=font(12))) + emoji + pin + 14


def chip(draw, x, y, label, selected=False):
    w = chip_width(draw, label) - 2
    draw.rounded_rectangle([x, y + 6, x + w, y + 34], 14,
                           fill=ACCENT if selected else FUNC)
    text = label.replace("🔍", "").replace("📌", "").strip() or "Tìm"
    draw.text((x + 6, y + 11), text, font=font(12),
              fill=(255, 255, 255) if selected else TEXT)
    return x + w + 2


def bundled(pattern, count=15):
    files = sorted((ROOT / "sticker-pack-v30/webp").glob(pattern))
    return [Image.open(p).convert("RGBA") for p in files[:count]]


def zipped(name, count=15):
    out = []
    with zipfile.ZipFile(YF / name) as z:
        for info in z.infolist():
            if info.is_dir() or len(out) >= count:
                continue
            try:
                im = Image.open(io.BytesIO(z.read(info.filename)))
                im.seek(0)
                out.append(im.convert("RGBA"))
            except Exception:
                continue
    return out


def render(name, chips, selected_chip, images, tab="Sticker",
           status=None):
    im = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(im)
    tabs = ["ABC", "Sticker", "Emoji", "Của tôi", "KLIPY"]
    x = 6
    for label, w in zip(tabs, [48, 82, 52, 82, 82]):
        sel = label == tab
        if sel:
            d.rounded_rectangle([x, 5, x + w, 39], 17, fill=ACCENT)
        d.text((x + w / 2, 22), label, font=font(13, sel),
               fill=(255, 255, 255) if sel else MUTED, anchor="mm")
        x += w + 4
    d.line([0, 44, W, 44], fill=(215, 219, 224))
    y = 45
    x = 1
    for label in chips:
        x = chip(d, x, y, label, label == selected_chip)
        if x > W:
            break
    print(name, "chip row end x =", x, "/ 390")
    y += 40
    if status:
        d.text((W / 2, y + 40), status, font=font(12), fill=MUTED,
               anchor="mm")
    cols, rows = 5, 3
    cell_w = (W - 12) / cols
    cell_h = (H - y) / rows
    for i, thumb in enumerate(images[:cols * rows]):
        thumb = thumb.copy()
        thumb.thumbnail((int(cell_w - 8), int(cell_h - 6)))
        cx = 6 + (i % cols) * cell_w
        cy = y + (i // cols) * cell_h
        im.paste(thumb,
                 (int(cx + (cell_w - thumb.width) / 2),
                  int(cy + (cell_h - thumb.height) / 2)), thumb)
    im.save(ROOT / name)
    print(name, im.size)


PARENT_CHIPS = ["🔍", "Gần đây", "Ghim", "Mèo", "Chó", "Meme",
                "Cute", "Thú", "AI"]
_probe = ImageDraw.Draw(Image.new("RGB", (8, 8)))
_parent_w = sum(chip_width(_probe, c) for c in PARENT_CHIPS)
print("parent+search width", _parent_w, "/ 390dp")
assert _parent_w <= 390, _parent_w

recent = (bundled("*mochi-mochi*", 5) + bundled("*dudu-dudu*", 5)
          + zipped("meowlish-sticker-import-peach-goma.zip", 5))
render("panel-v45-parent.png", PARENT_CHIPS, "Gần đây", recent)
# Mèo sau gộp lớn: chỉ Mèo meme + Mofusand + Capoo (+Pusheen
# nếu import), không còn 12 chip mèo nhỏ.
render("panel-v45-cat.png",
       ["‹ Mèo", "🔍", "Mèo meme", "Mofusand", "Capoo",
        "+ Tải thêm"],
       "Mèo meme", bundled("*meme-meo*"))
render("panel-v45-recent.png",
       ["‹ Gần đây", "🔍", "Xóa hết"], "‹ Gần đây", recent)
render("panel-v45-cute.png",
       ["‹ Cute", "🔍", "Bubu & Dudu", "Mochi Peach", "Qubylin",
        "EggYolk", "Cinnamoroll", "Chiikawa"],
       "Mochi Peach",
       zipped("meowlish-sticker-import-peach-goma.zip"))
render("panel-v45-mine.png",
       ["🔍", "📌 Gấu trúc", "Trứng Bắc Thảo Xanh", "Milk & Mocha",
        "Pusheen", "Loopy", "+ Nhập sticker"],
       "Trứng Bắc Thảo Xanh",
       zipped("meowlish-sticker-import-trung-bac-thao-xanh.zip"),
       tab="Của tôi")
