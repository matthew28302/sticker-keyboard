#!/usr/bin/env python3
"""Sticker AI-gen bổ sung v3.0: cắt 4 sheet 4x4 (ai-sheets/, nền
xanh chroma, viền trắng die-cut) thành 64 sticker trong suốt
384x384, vẽ chữ Việt đúng dấu bằng code lên bảng trống + vài
sticker kèm chữ. Tập trung biểu cảm yếu của bộ đóng gói
(dilam/chucmung/anuong/gian/chao/chu).

Tách nền: flood-fill từ mép ô theo vùng xanh liên thông (viền
trắng của sticker chặn flood nên chi tiết xanh bên trong nhân
vật không bị khoét), khử viền xanh còn sót bằng co alpha 1px.
Xuất /tmp/v31/ai-out/<emotion>_<name>.webp + contact sheet để
tester xem. Việc đóng vào assets/manifest do
make_downloadable_packs.py làm (gộp chung khử trùng).
"""
import json
import pathlib

import numpy as np
from PIL import Image, ImageDraw, ImageFont
from scipy import ndimage

ROOT = pathlib.Path(__file__).resolve().parent
SHEETS = ROOT / "ai-sheets"
OUT = pathlib.Path("/tmp/v31/ai-out")
FONT = "/usr/share/fonts/truetype/noto/NotoSans-Black.ttf"
SIZE = 384

# (sheet, chỉ số ô 0-15) -> (biểu cảm, tên, chữ Việt vẽ thêm|None,
# vùng chữ (x0,y0,x1,y1) tỉ lệ trong ô đã cắt|None = đáy sticker)
CELLS = {
    # Sheet 1: đi làm / chúc mừng
    ("sheet1", 0): ("dilam", "ai-meo-go-laptop", None, None),
    ("sheet1", 1): ("dilam", "ai-meo-deadline", "Deadline dí!", None),
    ("sheet1", 2): ("dilam", "ai-meo-ngu-gat-ban", None, None),
    ("sheet1", 3): ("dilam", "ai-meo-cafe-lam-viec", None, None),
    ("sheet1", 4): ("chucmung", "ai-meo-banh-sinh-nhat", None, None),
    ("sheet1", 5): ("chucmung", "ai-meo-tiec-phao-giay", None, None),
    ("sheet1", 6): ("chucmung", "ai-meo-tang-qua", None, None),
    ("sheet1", 7): ("chucmung", "ai-meo-cup-vang", "Đỉnh của chóp!", None),
    ("sheet1", 8): ("dilam", "ai-meo-hop-online", None, None),
    ("sheet1", 9): ("dilam", "ai-meo-om-tai-lieu", None, None),
    ("sheet1", 10): ("nghi", "ai-meo-nay-y-tuong", None, None),
    ("sheet1", 11): ("dilam", "ai-meo-tan-lam-met", "Tan làm rồi!", None),
    ("sheet1", 12): ("chucmung", "ai-meo-thoi-nen", None, None),
    ("sheet1", 13): ("chucmung", "ai-meo-nhay-mung", None, None),
    ("sheet1", 14): ("yeu", "ai-meo-tang-hoa", None, None),
    ("sheet1", 15): ("chucmung", "ai-meo-co-vu", "Cố lên!", None),
    # Sheet 2: ăn uống / giận
    ("sheet2", 0): ("anuong", "ai-meo-tra-sua", None, None),
    ("sheet2", 1): ("anuong", "ai-meo-an-mi", None, None),
    ("sheet2", 2): ("anuong", "ai-meo-an-pizza", None, None),
    ("sheet2", 3): ("anuong", "ai-meo-dzo-dzo", "Dzô dzô!", None),
    ("sheet2", 4): ("gian", "ai-meo-boc-khoi", None, None),
    ("sheet2", 5): ("gian", "ai-meo-doi-hon", None, None),
    ("sheet2", 6): ("gian", "ai-meo-chi-tay-mang", None, None),
    ("sheet2", 7): ("gian", "ai-meo-cam-dep", "Đứng lại đó!", None),
    ("sheet2", 8): ("anuong", "ai-meo-ga-ran", None, None),
    ("sheet2", 9): ("anuong", "ai-meo-kem", None, None),
    ("sheet2", 10): ("anuong", "ai-meo-cafe-buon-ngu", None, None),
    ("sheet2", 11): ("anuong", "ai-meo-dua-hau", None, None),
    ("sheet2", 12): ("gian", "ai-meo-loa-het", None, None),
    ("sheet2", 13): ("gian", "ai-meo-dam-chan", None, None),
    ("sheet2", 14): ("nghi", "ai-meo-liem-nghi-ngo", None, None),
    ("sheet2", 15): ("gian", "ai-meo-quay-lung", "Không thèm!", None),
    # Sheet 3: chào / yêu / bảng chữ
    ("sheet3", 0): ("chao", "ai-meo-vay-chao", "Chào bạn!", None),
    ("sheet3", 1): ("chao", "ai-meo-ok", "OK luôn!", None),
    ("sheet3", 2): ("chao", "ai-meo-cui-dau-cam-on", "Cảm ơn nhé!", None),
    ("sheet3", 3): ("chao", "ai-meo-xin-xo", "Làm ơn màaa", None),
    ("sheet3", 4): ("yeu", "ai-meo-mat-tim", None, None),
    ("sheet3", 5): ("yeu", "ai-meo-om-tim", None, None),
    ("sheet3", 6): ("yeu", "ai-meo-hon-gio", None, None),
    ("sheet3", 7): ("dethuong", "ai-meo-ngai-ngung", None, None),
    ("sheet3", 8): ("chu", "ai-meo-bang-co-len", "Cố lên nhé!",
                    (0.06, 0.03, 0.94, 0.30)),
    ("sheet3", 9): ("chu", "ai-meo-bang-chot-don", "Chốt đơn!",
                    (0.10, 0.55, 0.90, 0.95)),
    ("sheet3", 10): ("chu", "ai-meo-bang-dung-nhan",
                     "Đúng nhận\nsai cãi", (0.52, 0.03, 0.97, 0.38)),
    ("sheet3", 11): ("chu", "ai-meo-bang-xin-via", "Xin vía\nmay mắn",
                     (0.55, 0.03, 0.98, 0.40)),
    ("sheet3", 12): ("chao", "ai-meo-chao-nghiem", "Rõ, thưa sếp!", None),
    ("sheet3", 13): ("chao", "ai-meo-vo-tay", None, None),
    ("sheet3", 14): ("yeu", "ai-meo-ban-tim", None, None),
    ("sheet3", 15): ("chao", "ai-meo-tam-biet", "Tạm biệt!", None),
    # Sheet 4: động vật đa dạng
    ("sheet4", 0): ("cuoi", "ai-capybara-cuoi-lan", None, None),
    ("sheet4", 1): ("ngu", "ai-capybara-ngu-cam", None, None),
    ("sheet4", 2): ("soc", "ai-hamster-soc", None, None),
    ("sheet4", 3): ("anuong", "ai-hamster-hat-huong-duong", None, None),
    ("sheet4", 4): ("cuoi", "ai-vit-cuoi-ra-nuoc-mat", None, None),
    ("sheet4", 5): ("gian", "ai-vit-gian-chi-tay", None, None),
    ("sheet4", 6): ("nghi", "ai-ech-kinh-lup", None, None),
    ("sheet4", 7): ("buon", "ai-ech-buon-mua", None, None),
    ("sheet4", 8): ("ngau", "ai-gau-truc-kinh-ram", None, None),
    ("sheet4", 9): ("anuong", "ai-gau-truc-an-tre", None, None),
    ("sheet4", 10): ("cuoi", "ai-shiba-cuoi", None, None),
    ("sheet4", 11): ("nghi", "ai-shiba-boi-roi", None, None),
    ("sheet4", 12): ("yeu", "ai-tho-mat-tim", None, None),
    ("sheet4", 13): ("ngu", "ai-tho-ngap", None, None),
    ("sheet4", 14): ("chucmung", "ai-canh-cut-mung", None, None),
    ("sheet4", 15): ("dethuong", "ai-canh-cut-ngai", None, None),
}

SHEET_FILES = {
    "sheet1": "sheet1-dilam-chucmung.webp",
    "sheet2": "sheet2-anuong-gian.webp",
    "sheet3": "sheet3-chao-yeu-chu.webp",
    "sheet4": "sheet4-dongvat.webp",
}


def cut_cell(sheet_img, index):
    """Cắt ô index (4x4), tách nền xanh liên thông từ mép ô."""
    w, h = sheet_img.size
    cw, ch = w // 4, h // 4
    x0, y0 = (index % 4) * cw, (index // 4) * ch
    cell = sheet_img.crop((x0, y0, x0 + cw, y0 + ch)).convert("RGB")
    arr = np.asarray(cell).astype(np.int16)
    # Nền xanh chroma: B cao, B vượt R nhiều, G trung bình.
    r, g, b = arr[..., 0], arr[..., 1], arr[..., 2]
    blue = (b > 150) & (b - r > 90) & (b - g > 40)
    # Chỉ xóa vùng xanh liên thông với mép ô (nền thật), giữ
    # chi tiết xanh bên trong viền trắng của sticker.
    labels, _ = ndimage.label(blue)
    edge_labels = set(np.unique(np.concatenate([
        labels[0, :], labels[-1, :], labels[:, 0], labels[:, -1],
    ]))) - {0}
    bg = np.isin(labels, list(edge_labels))
    alpha = np.where(bg, 0, 255).astype(np.uint8)
    # Co alpha 1px khử viền xanh anti-alias còn sót.
    alpha = ndimage.binary_erosion(alpha > 0).astype(np.uint8) * 255
    # Feather nhẹ 1px cho mép mượt khi thu nhỏ.
    alpha = ndimage.gaussian_filter(
        alpha.astype(np.float32), 0.6).clip(0, 255).astype(np.uint8)
    rgba = np.dstack([np.asarray(cell), alpha])
    img = Image.fromarray(rgba, "RGBA")
    bbox = img.getchannel("A").getbbox()
    if bbox:
        pad = 6
        bbox = (max(0, bbox[0] - pad), max(0, bbox[1] - pad),
                min(img.width, bbox[2] + pad),
                min(img.height, bbox[3] + pad))
        img = img.crop(bbox)
    return img


def draw_text(img, text, region):
    """Vẽ chữ Việt: trong vùng bảng (region tỉ lệ) chữ đen trên
    bảng trắng; không region thì chữ trắng viền đen ở đáy."""
    draw = ImageDraw.Draw(img)
    if region:
        x0, y0, x1, y1 = (region[0] * img.width, region[1] * img.height,
                          region[2] * img.width, region[3] * img.height)
        fill, stroke, stroke_w = (30, 30, 30, 255), None, 0
    else:
        x0, y0, x1, y1 = (img.width * 0.03, img.height * 0.80,
                          img.width * 0.97, img.height * 0.99)
        fill, stroke, stroke_w = (255, 255, 255, 255), (0, 0, 0, 255), 7
    size = 90
    while size > 18:
        font = ImageFont.truetype(FONT, size)
        box = draw.multiline_textbbox(
            (0, 0), text, font=font, align="center",
            stroke_width=stroke_w)
        if box[2] - box[0] <= x1 - x0 and box[3] - box[1] <= y1 - y0:
            break
        size -= 4
    font = ImageFont.truetype(FONT, size)
    box = draw.multiline_textbbox(
        (0, 0), text, font=font, align="center",
        stroke_width=stroke_w)
    tx = x0 + (x1 - x0 - (box[2] - box[0])) / 2 - box[0]
    ty = y0 + (y1 - y0 - (box[3] - box[1])) / 2 - box[1]
    draw.multiline_text(
        (tx, ty), text, font=font, fill=fill, align="center",
        stroke_width=stroke_w, stroke_fill=stroke)
    return img


def to_canvas(img):
    canvas = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    scale = min((SIZE - 8) / img.width, (SIZE - 8) / img.height)
    resized = img.resize(
        (max(1, round(img.width * scale)),
         max(1, round(img.height * scale))),
        Image.LANCZOS)
    canvas.alpha_composite(
        resized,
        ((SIZE - resized.width) // 2, (SIZE - resized.height) // 2))
    return canvas


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    sheets = {k: Image.open(SHEETS / v) for k, v in SHEET_FILES.items()}
    entries = []
    for (sheet, index), (emotion, name, text, region) in \
            sorted(CELLS.items()):
        img = cut_cell(sheets[sheet], index)
        if text:
            img = draw_text(img, text, region)
        img = to_canvas(img)
        out = OUT / f"{emotion}_{name}.webp"
        img.save(out, "WEBP", quality=88, method=6)
        entries.append({
            "emotion": emotion, "name": name, "text": text,
            "sheet": SHEET_FILES[sheet], "cell": index,
            "file": out.name, "bytes": out.stat().st_size,
        })
        print(out.name, out.stat().st_size)
    (OUT / "ai-manifest.json").write_text(
        json.dumps(entries, ensure_ascii=False, indent=1))
    # Contact sheet nền caro sáng/tối để tester xem alpha + chữ.
    cols, cell = 8, 160
    rows = (len(entries) + cols - 1) // cols
    sheet = Image.new("RGB", (cols * cell, rows * cell), (240, 240, 240))
    draw = ImageDraw.Draw(sheet)
    for i, e in enumerate(entries):
        x, y = (i % cols) * cell, (i // cols) * cell
        if (i // cols) % 2:
            draw.rectangle([x, y, x + cell, y + cell],
                           fill=(45, 45, 55))
        thumb = Image.open(OUT / e["file"]).resize((cell, cell))
        sheet.paste(thumb, (x, y), thumb)
    sheet.save(ROOT / "contact-sheet-ai-v30.png")
    print("total", len(entries),
          "bytes", sum(e["bytes"] for e in entries))


if __name__ == "__main__":
    main()
