# -*- coding: utf-8 -*-
"""Render so sanh panel sticker v6.3 -> v6.4 bang dung so do
layout that (dp @2x, man 390dp) + sticker cho that giai ma tu
assets b64 trong git HEAD. Khong phong dai anh: moi so do
lay tu sticker_panel.xml / item_sticker.xml / StickerAdapter
/ makeChip / palette kem am mac dinh.

So do that o man 390dp:
- Hang tab: padding 6+6dp, nut ABC 56dp, 4 tab con lai
  chia deu phan con lai (390-12-56)/4 = 80,5dp moi tab;
  cham cao 48dp, pill ve inset ngang 2dp / doc 5dp (38dp),
  tab chua chon trong suot, ABC nen funcBg, chon accent.
- Hang chip: container padding trai 4dp, chip le 3+3dp,
  cham 48dp pill 38dp, chu 14sp, icon 24dp (v6.4) fitCenter
  trong hop 24dp, dem chip co icon 8 trai / 10 phai +
  compoundDrawablePadding 5dp, rong toi thieu 56dp.
- Luoi v6.4: padding 6+6dp, 5 cot o (390-12)/5 = 75,6dp
  rong x 77dp cao (231/3); the nen o card inset 3dp bo
  14dp + vien 1dp keyStroke tren nen keyBg; vung anh
  item_sticker padding 6dp moi phia = 63,6 x 65dp,
  fitCenter nen canh anh toi da 63,6dp (khong keo theo o).
- Luoi v6.3: 3 cot o 126 x 90,3dp (271/3), cung the card
  inset 3dp + vien, vung anh 114 x 78,3dp fitCenter.

v6.3: panel 368dp, chip hai cap (an Cho -> hang bo con +
chip tim kiem), thay 9 sticker.
v6.4: panel 328dp, chip mot cap phang (Gan day/Ghim/Meo/
Cho/Meme/Cute/Thu/AI/tung bo), khong tim kiem, 5 cot x 3
hang thay 15 sticker, an Cho la luoi cho gop hien ngay.

Chay: python3 tests/render_panel_v64.py [duong-dan-ra.png]
"""
import base64
import io
import pathlib
import subprocess
import sys

from PIL import Image, ImageDraw, ImageFont

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else (
    pathlib.Path.home()
    / "workspace/your_files/meowlish-keyboard-v64-panel-before-after.png"
)
S = 2  # px per dp
W = 390
PANEL_BG = (243, 234, 223)      # #F3EADF panelBg
FUNC_BG = (231, 217, 196)       # #E7D9C4 funcBg
ACCENT = (15, 118, 110)         # #0F766E accent
TEXT = (43, 33, 24)             # #2B2118 keyText
FUNC_TEXT = (74, 58, 42)        # #4A3A2A funcText
MUTED = (102, 84, 63)           # #66543F mutedText
KEY_BG = (255, 252, 247)        # #FFFCF7 keyBg (the o)
KEY_STROKE = (224, 208, 184)    # #E0D0B8 keyStroke (vien the)
DIVIDER = (217, 198, 168)       # #D9C6A8 divider
WHITE = (255, 255, 255)
PAGE_BG = (250, 247, 242)

FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
FONT_B = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"


def font(size_dp, bold=False):
    return ImageFont.truetype(FONT_B if bold else FONT, int(size_dp * S))


def dog_stickers(count):
    """Sticker cho that tu assets b64 (git HEAD, cay local
    lech remote nen khong doc file tren dia)."""
    names = subprocess.run(
        ["git", "-C", str(ROOT), "ls-tree", "--name-only", "HEAD",
         "app/src/main/assets/stickers-b64/"],
        capture_output=True, text=True, check=True,
    ).stdout.splitlines()
    dogs = [n for n in names
            if ("dogethedog-" in n or "meme-doge-" in n
                or "basicdogmeme-" in n or "corgi" in n)
            and n.endswith(".webp.b64")]
    dogs.sort()
    imgs = []
    seen = set()
    for name in dogs:
        raw = subprocess.run(
            ["git", "-C", str(ROOT), "show", f"HEAD:{name}"],
            capture_output=True, check=True,
        ).stdout
        try:
            data = base64.b64decode(b"".join(raw.split()))
            img = Image.open(io.BytesIO(data)).convert("RGBA")
            img.seek(0)
        except Exception:
            continue
        if img.width >= 80 and img.height >= 80:
            key = (img.width, img.height,
                   hash(img.resize((16, 16)).tobytes()))
            if key not in seen:
                seen.add(key)
                imgs.append(img)
        if len(imgs) >= count:
            break
    assert len(imgs) >= count, f"chi giai ma duoc {len(imgs)} sticker cho"
    return imgs


def pill(draw, x, y, w, h, fill):
    draw.rounded_rectangle(
        [x * S, y * S, (x + w) * S, (y + h) * S],
        radius=h * S / 2, fill=fill)


def text_center(draw, cx, cy, text, fnt, fill):
    box = draw.textbbox((0, 0), text, font=fnt)
    draw.text((cx * S - (box[2] - box[0]) / 2 - box[0],
               cy * S - (box[3] - box[1]) / 2 - box[1]),
              text, font=fnt, fill=fill)


def draw_tabs(img, ox, oy):
    """Hang tab that: padding 6+6dp, ABC 56dp, 4 tab chia
    deu (390-12-56)/4 = 80,5dp; cham 48dp, pill inset
    ngang 2dp / doc 5dp cao 38dp; ABC nen funcBg chu
    keyText dam 15sp, tab chon accent chu trang, tab chua
    chon trong suot chu mutedText 15sp (icon bieu cam
    24dp o tab emoji)."""
    d = ImageDraw.Draw(img)
    tab_w = (W - 12 - 56) / 4  # 80,5dp
    assert tab_w == 80.5
    tabs = [("ABC", 56, "back"), ("Sticker", tab_w, "selected"),
            ("☺", tab_w, "plain"), ("Của tôi", tab_w, "plain"),
            ("KLIPY", tab_w, "plain")]
    x = ox + 6
    for label, w, kind in tabs:
        if kind == "back":
            pill(d, x + 2, oy + 5, w - 4, 38, FUNC_BG)
            text_center(d, x + w / 2, oy + 24, label,
                        font(15, True), TEXT)
        elif kind == "selected":
            pill(d, x + 2, oy + 5, w - 4, 38, ACCENT)
            text_center(d, x + w / 2, oy + 24, label,
                        font(15), WHITE)
        else:
            # Tab chua chon: nen trong suot, khong pill.
            text_center(d, x + w / 2, oy + 24, label,
                        font(15), MUTED)
        x += w
    assert abs(x - (ox + W - 6)) < 0.01
    d.line([(ox * S, (oy + 48) * S), ((ox + W) * S, (oy + 48) * S)],
           fill=DIVIDER, width=S)


def draw_chips(img, ox, oy, chips, icon_dp, pad_left,
               pad_right, margin, pad_left_no_icon=None):
    """chips: [(nhan, dang_chon, anh_icon|None)]; container
    padding trai 4dp, chip le margin moi phia, cham 48dp
    pill inset doc 5dp ve 38dp, chu 14sp; chip co icon dem
    trai pad_left / phai pad_right + icon fitCenter trong
    hop icon_dp + compoundDrawablePadding 5dp, rong toi
    thieu 56dp; cuon ngang (chip tran bi cat o mep)."""
    d = ImageDraw.Draw(img)
    x = ox + 4
    for label, selected, icon in chips:
        tw = d.textlength(label, font=font(14)) / S
        left = pad_left if icon else (
            pad_left if pad_left_no_icon is None
            else pad_left_no_icon)
        w = max(56, left + pad_right + tw
                + (icon_dp + 5 if icon else 0))
        if x + margin >= ox + W:
            break
        pill(d, x + margin, oy + 5, w, 38, ACCENT if selected else FUNC_BG)
        tx = x + margin + left
        if icon is not None:
            thumb = icon.copy()
            thumb.thumbnail((int(icon_dp * S), int(icon_dp * S)))
            # fitCenter: can giua icon trong hop icon_dp.
            img.paste(
                thumb,
                (int((tx + icon_dp / 2) * S - thumb.width / 2),
                 int((oy + 24) * S - thumb.height / 2)),
                thumb)
            tx += icon_dp + 5
        if label == "Tìm":
            # Chip tim kiem v6.3 chi co icon kinh lup.
            cx, cy = (x + margin + w / 2) * S, (oy + 24) * S
            r = 7 * S
            d.ellipse([cx - r, cy - r, cx + r, cy + r],
                      outline=TEXT, width=2 * S)
            d.line([cx + r * 0.7, cy + r * 0.7,
                    cx + r * 1.5, cy + r * 1.5],
                   fill=TEXT, width=2 * S)
        else:
            box = d.textbbox((0, 0), label, font=font(14))
            d.text((tx * S, (oy + 24) * S - (box[3] - box[1]) / 2
                    - box[1]),
                   label, font=font(14),
                   fill=WHITE if selected else FUNC_TEXT)
        x += w + margin * 2


def draw_grid(img, ox, oy, cols, cell_h, stickers):
    """Luoi that: RecyclerView padding 6+6dp, o rong
    (390-12)/cols; the nen o card inset 3dp bo 14dp nen
    keyBg + vien 1dp keyStroke (StickerAdapter.pressedPill);
    vung anh item_sticker padding 6dp moi phia nen anh
    fitCenter trong (cell_w-12) x (cell_h-12)dp — v6.4
    63,6 x 65dp, canh anh toi da 63,6dp, khong phong dai
    theo o 75,6 x 77dp."""
    d = ImageDraw.Draw(img)
    cell_w = (W - 12) / cols
    img_w, img_h = cell_w - 12, cell_h - 12
    rows = int(round((len(stickers)) / cols))
    for i, sticker in enumerate(stickers[:cols * rows]):
        cell_x = ox + 6 + (i % cols) * cell_w
        cell_y = oy + (i // cols) * cell_h
        d.rounded_rectangle(
            [(cell_x + 3) * S, (cell_y + 3) * S,
             (cell_x + cell_w - 3) * S,
             (cell_y + cell_h - 3) * S],
            radius=14 * S, fill=KEY_BG, outline=KEY_STROKE,
            width=S)
        cx = cell_x + cell_w / 2
        cy = cell_y + cell_h / 2
        thumb = sticker.copy()
        thumb.thumbnail((int(img_w * S), int(img_h * S)))
        assert thumb.width <= int(img_w * S) + 1
        assert thumb.height <= int(img_h * S) + 1
        img.paste(thumb,
                  (int(cx * S - thumb.width / 2),
                   int(cy * S - thumb.height / 2)), thumb)


def panel(img, ox, oy, height):
    d = ImageDraw.Draw(img)
    d.rounded_rectangle(
        [ox * S, oy * S, (ox + W) * S, (oy + height) * S],
        radius=10 * S, fill=PANEL_BG, outline=(205, 190, 168), width=S)


def clipped(img, ox, oy, height, draw_fn):
    """Ve noi dung panel tren layer rieng roi cat theo khung
    panel: chip cuon ngang tran mep bi cat nhu tren may."""
    layer = Image.new("RGBA", img.size, PANEL_BG + (255,))
    draw_fn(layer)
    mask = Image.new("L", img.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        [ox * S, oy * S, (ox + W) * S, (oy + height) * S],
        radius=10 * S, fill=255)
    img.paste(Image.composite(layer, Image.new(
        "RGBA", img.size, (0, 0, 0, 0)), mask), (0, 0), mask)


def main():
    stickers = dog_stickers(15)
    # Trang: tieu de + 2 panel + ghi chu duoi moi panel.
    page_w, page_h = 390 * 2 + 36, 368 + 176
    img = Image.new("RGB", (page_w * S, page_h * S), PAGE_BG)
    d = ImageDraw.Draw(img)
    text_center(d, page_w / 2, 26,
                "Panel sticker Meowlish Keyboard — v6.3 → v6.4",
                font(17, True), TEXT)
    text_center(d, page_w / 2, 48,
                "Cùng màn 390dp, cùng sticker chó thật, đúng số đo layout",
                font(12), (110, 95, 80))

    # --- Truoc: v6.3 (368dp, chip cap con + tim kiem, 3 cot) ---
    ox, oy = 12, 92
    text_center(d, ox + W / 2, oy - 12,
                "TRƯỚC v6.3 — panel 368dp · ô 126×90dp · thấy 9",
                font(13, True), (160, 60, 40))
    panel(img, ox, oy, 368)
    clipped(img, ox, oy, 368, lambda layer: (
        draw_tabs(layer, ox, oy),
        draw_chips(layer, ox, oy + 49, [
        ("‹ Chó", True, None), ("Tìm", False, None),
        ("Doge The Dog", False, stickers[0]),
        ("Meme Doge", False, stickers[5]),
        ("Corgi", False, stickers[10]),
    ], icon_dp=30, pad_left=14, pad_right=14, margin=4),
        draw_grid(layer, ox, oy + 97, 3, 271 / 3, stickers[:9])))
    notes = ["Ấn Chó → hiện các loại chó + nút tìm kiếm,",
             "phải chọn thêm một cấp nữa mới gửi được."]
    for k, line in enumerate(notes):
        text_center(d, ox + W / 2, oy + 368 + 16 + k * 18,
                    line, font(12), (110, 95, 80))

    # --- Sau: v6.4 (328dp, chip phang, 5 cot x 3 hang) ---
    ox2 = 12 + W + 12
    text_center(d, ox2 + W / 2, oy - 12,
                "SAU v6.4 — panel 328dp · ô 75,6×77dp · thấy 15",
                font(13, True), ACCENT)
    panel(img, ox2, oy, 328)
    clipped(img, ox2, oy, 328, lambda layer: (
        draw_tabs(layer, ox2, oy),
        draw_chips(layer, ox2, oy + 49, [
        ("Gần đây", False, stickers[1]), ("Ghim", False, stickers[2]),
        ("Mèo", False, stickers[3]), ("Chó", True, stickers[0]),
        ("Meme", False, stickers[5]), ("Cute", False, stickers[6]),
        ("Thú", False, stickers[7]), ("AI", False, stickers[8]),
        ("Doge The Dog", False, stickers[9]),
    ], icon_dp=24, pad_left=8, pad_right=10, margin=3),
        draw_grid(layer, ox2, oy + 97, 5, 231 / 3, stickers[:15])))
    notes = ["Một hàng chip phẳng: Gần đây · Ghim · Mèo · Chó ·",
             "Meme · Cute · Thú · AI · từng bộ — ấn Chó là lưới",
             "chó gộp hiện ngay, không tìm kiếm, chạm gửi luôn."]
    for k, line in enumerate(notes):
        text_center(d, ox2 + W / 2, oy + 368 + 16 + k * 18,
                    line, font(12), (110, 95, 80))

    OUT.parent.mkdir(parents=True, exist_ok=True)
    img.save(OUT)
    print(f"saved {OUT} {img.width}x{img.height}")


if __name__ == "__main__":
    main()
