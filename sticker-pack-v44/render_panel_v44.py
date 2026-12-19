#!/usr/bin/env python3
"""Render mock panel v4.4 vòng 2 (nhãn bỏ emoji vì font PIL
thiếu glyph, riêng 🔍 tính bề ngang 16dp + vẽ chữ "Tìm";
Android thật hiện emoji như code) cỡ điện thoại 390dp cho
tester so Gboard: đúng dp/màu/layout code vòng 2 (tab 44,
chip 40 chạm/pill 28, chữ 12, padding ngang 6, lề 1, tìm ở
đầu hàng cha, chip cha tên ngắn, lưới 3 hàng đầy, 5 cột ở
390dp), thumbnail sticker thật. Script in + assert bề ngang
hàng cha + tìm <= 390dp. Đây là mock PIL, chưa phải
Android/máy thật."""
import pathlib
from PIL import Image, ImageDraw, ImageFont

ROOT = pathlib.Path(__file__).resolve().parent.parent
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
    # Code: padding ngang 6x2 + lề 1x2, chữ 12sp; emoji 🔍
    # trên Android rộng ~16dp (mock vẽ chữ thay glyph).
    text = label.replace("🔍", "").strip()
    emoji = 16 + (3 if text else 0) if "🔍" in label else 0
    return int(draw.textlength(text, font=font(12))) + emoji + 14

def chip(draw, x, y, label, selected=False):
    f = font(12)
    w = chip_width(draw, label) - 2  # trừ lề 1x2
    draw.rounded_rectangle([x, y + 6, x + w, y + 34], 14,
                           fill=ACCENT if selected else FUNC)
    draw.text((x + 6, y + 11), label.replace("🔍", "").strip()
              or "Tìm", font=f,
              fill=(255, 255, 255) if selected else TEXT)
    return x + w + 2

def thumbs(pattern, count=15):
    files = sorted((ROOT / "sticker-pack-v30/webp").glob(pattern))
    return files[:count]

def render(name, chips, selected_chip, pattern, search=None,
           tab="Sticker"):
    im = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(im)
    # Tab bar 44dp
    tabs = ["ABC", "Sticker", "Emoji", "Của tôi", "KLIPY"]
    x = 6
    widths = [48, 82, 52, 82, 82]
    for label, w in zip(tabs, widths):
        sel = label == tab
        if sel:
            d.rounded_rectangle([x, 5, x + w, 39], 17, fill=ACCENT)
        d.text((x + w / 2, 22), label, font=font(13, sel),
               fill=(255, 255, 255) if sel else MUTED,
               anchor="mm")
        x += w + 4
    d.line([0, 44, W, 44], fill=(215, 219, 224))
    y = 45
    if search:
        d.rounded_rectangle([8, y + 4, 300, y + 40], 18,
                            fill=(255, 255, 255),
                            outline=(205, 211, 217))
        d.text((20, y + 22), search, font=font(13), fill=TEXT,
               anchor="lm")
        d.rounded_rectangle([306, y + 4, 382, y + 40], 18,
                            fill=ACCENT)
        d.text((344, y + 22), "Tìm bộ", font=font(13, True),
               fill=(255, 255, 255), anchor="mm")
        y += 44
    # Chip row 40dp, pill 28dp, bắt đầu x=1 (lề chip đầu)
    x = 1
    for label in chips:
        x = chip(d, x, y, label, label == selected_chip)
        if x > W:
            break
    print(name, "chip row end x =", x, "/ 390")
    y += 40
    # Grid: 5 cols, 3 full rows
    files = thumbs(pattern)
    cols, rows = 5, 3
    cell_w = (W - 12) / cols
    cell_h = (H - y) / rows
    for i, path in enumerate(files[:cols * rows]):
        cx = 6 + (i % cols) * cell_w
        cy = y + (i // cols) * cell_h
        thumb = Image.open(path).convert("RGBA")
        thumb.thumbnail((int(cell_w - 8), int(cell_h - 6)))
        im.paste(thumb,
                 (int(cx + (cell_w - thumb.width) / 2),
                  int(cy + (cell_h - thumb.height) / 2)),
                 thumb)
    im.save(ROOT / name)
    print(name, im.size)

PARENT_CHIPS = ["🔍 Tìm", "Ghim", "Mèo", "Chó", "Meme",
                "Cute", "Thú", "AI", "Của"]
_probe = ImageDraw.Draw(Image.new("RGB", (8, 8)))
_parent_w = sum(chip_width(_probe, c) for c in PARENT_CHIPS)
print("parent+search width", _parent_w, "/ 390dp")
assert _parent_w <= 390, _parent_w
render("panel-v44-parent.png",
       PARENT_CHIPS + ["+ Bộ tải thêm", "+ Nhập sticker"],
       "Cute", "*dudu-dudu*")
render("panel-v44-child.png",
       ["‹ Cute", "🔍", "Bubu & Dudu ·110", "Mochi Peach ·110",
        "Qubylin ·8", "EggYolk ·30"],
       "Mochi Peach ·110", "*mochi-mochi*")
render("panel-v44-grid.png",
       ["‹ Mèo", "🔍", "Meme mèo ·40", "BrokenCats ·48",
        "LoveKittens ·47", "Gatinhuus ·46"],
       "Meme mèo ·40", "*meme-meo*")
render("panel-v44-pinned.png",
       ["‹ Ghim", "🔍", "Bubu & Dudu ·110",
        "Mochi Peach ·110", "Meme Pepe ·68"],
       "Bubu & Dudu ·110", "*dudu-dudu*")
render("panel-v44-search.png",
       ["‹ Nhóm", "Bubu & Dudu ·110", "🔍 Tìm"],
       "Bubu & Dudu ·110", "*dudu-dudu*", search="bubu")
