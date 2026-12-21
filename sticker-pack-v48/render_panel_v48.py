#!/usr/bin/env python3
"""Render mock panel v4.8 cỡ điện thoại 390dp (vẽ 2x = 780px)
cho tester/parent so ảnh máy thật user v4.7 (mock PIL, chưa
phải Android/máy thật): đúng dp/màu/layout code v4.8 — panel
328dp, tab chạm 48/pill 38 chữ 15, chip chạm 48/pill 38 chữ
14 đệm ngang 14 cách nhau 8 rộng tối thiểu 56, lưới 4 cột x
3 hàng ô 94,5x77dp, accent cam #C14315 như theme máy user.
Trạng thái: hàng cha (Gần đây/Ghim đầu, hàng cuộn ngang),
nhóm Mèo bộ con, Gần đây + Xóa hết, Của tôi, emoji 7 cột +
danh mục 52x48 cuộn ngang. Nhãn bỏ emoji vì font PIL thiếu
glyph (🔍 vẽ "Tìm", 📌 bỏ), Android thật hiện emoji như code.
"""
import io
import pathlib
import zipfile
from PIL import Image, ImageDraw, ImageFont

ROOT = pathlib.Path(__file__).resolve().parent.parent
YF = pathlib.Path.home() / "workspace/your_files"
S = 2  # 390dp -> 780px
W, H = 390 * S, 328 * S
BG = (245, 246, 248)
ACCENT = (193, 67, 21)  # #C14315 theme máy user
FUNC = (232, 235, 238)
TEXT = (30, 34, 38)
MUTED = (105, 114, 124)
FONT = "/usr/share/fonts/truetype/noto/NotoSans-Regular.ttf"
BOLD = "/usr/share/fonts/truetype/noto/NotoSans-Bold.ttf"


def font(sp, bold=False):
    return ImageFont.truetype(BOLD if bold else FONT, sp * S)


def chip(draw, x, y, label, selected=False):
    text = label.replace("🔍", "").replace("📌", "").strip() or "Tìm"
    pin = 20 * S if "📌" in label else 0
    w = max(56 * S,
            int(draw.textlength(text, font=font(14))) + pin + 28 * S)
    # vùng chạm 48dp, pill vẽ 38dp (inset dọc 5dp), lề 4dp
    draw.rounded_rectangle(
        [x + 4 * S, y + 5 * S, x + 4 * S + w, y + 43 * S],
        19 * S, fill=ACCENT if selected else FUNC)
    draw.text((x + 4 * S + w / 2, y + 24 * S), text, font=font(14),
              fill=(255, 255, 255) if selected else TEXT, anchor="mm")
    return x + w + 8 * S


def bundled(pattern, count=12):
    files = sorted((ROOT / "sticker-pack-v30/webp").glob(pattern))
    return [Image.open(p).convert("RGBA") for p in files[:count]]


def zipped(name, count=12):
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


def tabs(draw, selected_tab):
    labels = ["ABC", "Sticker", "Emoji", "Của tôi", "KLIPY"]
    widths = [56, 80, 64, 84, 84]  # dp, ABC cố định còn lại chia đều
    x = 6 * S
    for label, wdp in zip(labels, widths):
        w = wdp * S
        sel = label == selected_tab
        if sel or label == "ABC":
            draw.rounded_rectangle(
                [x + 2 * S, 5 * S, x + w - 2 * S, 43 * S], 19 * S,
                fill=ACCENT if sel else FUNC)
        draw.text((x + w / 2, 24 * S), label,
                  font=font(15, sel or label == "ABC"),
                  fill=(255, 255, 255) if sel else
                  (TEXT if label == "ABC" else MUTED), anchor="mm")
        x += w
    draw.line([0, 48 * S, W, 48 * S], fill=(215, 219, 224), width=S)


def render(name, chips, selected_chip, images, tab="Sticker"):
    im = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(im)
    tabs(d, tab)
    y = 49 * S
    x = 4 * S
    for label in chips:
        x = chip(d, x, y, label, label == selected_chip)
    print(name, "chip row end dp =", x // S, "/ 390 (cuon ngang neu >390)")
    y += 48 * S
    cols, rows = 4, 3
    cell_w = (W - 12 * S) / cols
    cell_h = (H - y) / rows
    print(name, "cell dp =", cell_w / S, "x", cell_h / S)
    for i, thumb in enumerate(images[:cols * rows]):
        thumb = thumb.copy()
        thumb.thumbnail((int(cell_w - 8 * S), int(cell_h - 8 * S)))
        cx = 6 * S + (i % cols) * cell_w
        cy = y + (i // cols) * cell_h
        im.paste(thumb,
                 (int(cx + (cell_w - thumb.width) / 2),
                  int(cy + (cell_h - thumb.height) / 2)), thumb)
    im.save(ROOT / name)
    print(name, im.size)


def render_emoji(name):
    im = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(im)
    tabs(d, "Emoji")
    y = 49 * S
    # 10 danh muc cuon ngang o phan con lai (390-52dp), nut
    # xoa ghim co dinh 52x48dp cuoi hang luon thay (tester).
    cats = ["Gần đây", "Mặt", "Người", "Thú", "Ăn", "Đi", "Vật",
            "Dấu", "Cờ", "Tim"]
    # Ve danh muc len lop rieng roi cat dung be ngang vung
    # cuon (338dp) nhu HorizontalScrollView clip that.
    layer = Image.new("RGB", ((390 - 52) * S, 48 * S), BG)
    ld = ImageDraw.Draw(layer)
    x = 4 * S
    for i, label in enumerate(cats):
        w = 52 * S
        if i == 1:
            ld.rounded_rectangle(
                [x + 3 * S, 5 * S, x + w - 3 * S, 43 * S],
                19 * S, fill=FUNC)
        ld.text((x + w / 2, 24 * S), label, font=font(13),
                fill=TEXT if i == 1 else MUTED, anchor="mm")
        x += w
    im.paste(layer, (0, y))
    print(name, "category scroll end dp =", x // S,
          "/ 338 (390-52 xoa ghim)")
    # Nut xoa ghim: ve icon backspace thu cong (mock).
    dx = W - 52 * S
    cx, cy = dx + 26 * S, y + 24 * S
    d.rounded_rectangle([cx - 13 * S, cy - 9 * S, cx + 13 * S,
                         cy + 9 * S], 4 * S, outline=MUTED, width=2 * S)
    d.line([cx - 4 * S, cy - 4 * S, cx + 5 * S, cy + 4 * S],
           fill=MUTED, width=2 * S)
    d.line([cx + 5 * S, cy - 4 * S, cx - 4 * S, cy + 4 * S],
           fill=MUTED, width=2 * S)
    y += 48 * S
    cols, rows = 7, 4
    cell_w = (W - 12 * S) / cols
    cell_h = (H - y) / rows
    print(name, "emoji cell dp =", cell_w / S, "x", cell_h / S)
    glyphs = ["😀", "😁", "😂", "🤣", "😊", "😍", "😘", "😎",
              "🤔", "😴", "😭", "😡", "🥳", "😇", "🙂", "🙃",
              "😉", "😌", "😋", "😜", "🤪", "😝", "🤑", "🤗",
              "🤭", "🤫", "🤨", "😐", "😑", "🙄"]
    # NotoColorEmoji chi co strike 109px: ve tung glyph o 109
    # roi thu ve o 28sp*2, khong thi PIL ra o tofu.
    try:
        efont = ImageFont.truetype(
            "/usr/share/fonts/truetype/noto/NotoColorEmoji.ttf", 109)
    except Exception:
        efont = None
    for i, g in enumerate(glyphs[:cols * rows]):
        cx = 6 * S + (i % cols) * cell_w + cell_w / 2
        cy = y + (i // cols) * cell_h + cell_h / 2
        if efont is None:
            d.text((cx, cy), g, font=font(28), anchor="mm")
            continue
        tile = Image.new("RGBA", (160, 160), (0, 0, 0, 0))
        ImageDraw.Draw(tile).text((80, 80), g, font=efont,
                                  anchor="mm", embedded_color=True)
        tile = tile.resize((28 * S, 28 * S), Image.LANCZOS)
        im.paste(tile, (int(cx - 14 * S), int(cy - 14 * S)), tile)
    im.save(ROOT / name)
    print(name, im.size)


PARENT_CHIPS = ["🔍", "Gần đây", "Ghim", "Mèo", "Chó", "Meme",
                "Cute", "Thú", "AI"]
recent = (bundled("*mochi-mochi*", 4) + bundled("*dudu-dudu*", 4)
          + zipped("meowlish-sticker-import-peach-goma.zip", 4))
render("panel-v48-parent.png", PARENT_CHIPS, "Gần đây", recent)
render("panel-v48-cat.png",
       ["‹ Mèo", "🔍", "📌 Mèo meme", "Mofusand", "Capoo",
        "+ Tải thêm"],
       "📌 Mèo meme", bundled("*meme-meo*"))
render("panel-v48-recent.png",
       ["‹ Gần đây", "🔍", "Xóa hết"], "‹ Gần đây", recent)
render("panel-v48-mine.png",
       ["🔍", "📌 Gấu trúc", "Trứng Bắc Thảo Xanh", "Milk & Mocha",
        "Pusheen", "+ Nhập sticker"],
       "Trứng Bắc Thảo Xanh",
       zipped("meowlish-sticker-import-trung-bac-thao-xanh.zip"),
       tab="Của tôi")
render_emoji("panel-v48-emoji.png")
