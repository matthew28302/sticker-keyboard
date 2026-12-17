#!/usr/bin/env python3
"""Tạo bộ sticker tải thêm Cinnamoroll (v3.0, bộ thứ 15).

Nguồn:
- 19 sticker nét 512 từ bộ Telegram "Cinnamoroll: All
  Expressions" (@wearexosticker) qua fstik.app/stickerSet/
  CinnamorollAllExpressions (file gốc tải về /tmp/cinna/src/
  fstik-all/<idx>.webp, chỉ số theo thứ tự trang). Bỏ #8
  (chữ HAPPY BEAM không sửa sạch), 5 sticker chữ Anh
  (#0/#3/#9/#14/#20) xóa chữ gốc rồi vẽ chữ Việt đúng dấu.
- 41 sticker AI-gen (48 ô trừ 7 ô trùng/yếu, xem SKIP_AI) 3 sheet 4x4 (cinnamoroll-sheets/, nền xanh
  chroma, viền trắng die-cut), tách nền flood-fill từ mép ô,
  bảng trống vẽ chữ Việt bằng code.

Đầu ra đúng cơ chế bộ tải thêm v3.0, riêng kích thước 512x512
(các bộ cũ 384; downloader cho phép, trần sticker 512 KB):
- sticker-packs/cinnamoroll.zip.b64 (zip chứa
  packdl_<biểu cảm>_cinnamoroll-<nn>.webp 512x512 RGBA alpha
  thật + pack.json ghi nguồn từng sticker)
- sticker-packs/catalog.json: thêm/thay entry cinnamoroll ở
  đầu danh sách (15 bộ), 14 bộ cũ giữ nguyên từng byte entry.
- StickerPackCatalog.kt sinh lại từ catalog.json.
- Xem trước 160px: app assets pack-previews-b64 + sticker-
  packs/previews (khớp nhau như 14 bộ cũ).
- sticker-pack-v30/cinnamoroll-manifest.json (nguồn từng
  sticker) + contact-sheet-packs/cinnamoroll.png cho tester.

Khử trùng: MAE thumbnail 32x32 trên nền trắng < 4,0 với bộ
đóng gói 852 + 14 bộ tải thêm 719 + trong bộ mới thì loại bản
sau (báo rõ, không lặng lẽ). Chạy lại script cho kết quả
giống hệt (zip timestamp cố định).
"""
import base64
import hashlib
import io
import json
import pathlib
import zipfile
from collections import Counter

import numpy as np
from PIL import Image, ImageDraw, ImageEnhance, ImageFont
from scipy import ndimage

ROOT = pathlib.Path(__file__).resolve().parent.parent
FSTIK_SRC = pathlib.Path("/tmp/cinna/src/fstik-all")
SHEETS = ROOT / "sticker-pack-v30/cinnamoroll-sheets"
PACKS_DIR = ROOT / "sticker-packs"
PREVIEW_B64 = ROOT / "app/src/main/assets/pack-previews-b64"
CONTACT_DIR = ROOT / "sticker-pack-v30/contact-sheet-packs"
FONT = "/usr/share/fonts/truetype/noto/NotoSans-Black.ttf"
SIZE = 512
EMOTIONS = ["cuoi", "dethuong", "yeu", "buon", "gian", "soc",
            "ngu", "nghi", "ngau", "chao", "anuong", "dilam",
            "chucmung", "chu"]
PACK_ID = "cinnamoroll"
PACK_NAME = "Cinnamoroll"
PACK_DESC = ("Cinnamoroll tai dài trắng hồng: cười, yêu, buồn, "
             "giận, sốc, ngủ, chào, cảm ơn, xin lỗi, cố lên…")

# fstik: idx -> (biểu cảm, tên, chữ Việt vẽ thêm|None,
# vùng xóa chữ Anh [(x0,y0,x1,y1) tỉ lệ]|None,
# vị trí chữ "bottom"|"top"|"cloud")
FSTIK = {
    0: ("cuoi", "bay-bay", "Bay bay nào!", "bluetext", "bottom"),
    1: ("chucmung", "lap-lanh", None, None, "bottom"),
    2: ("dethuong", "hoa-hong", None, None, "bottom"),
    3: ("chucmung", "vo-tay", "Vỗ tay nào!",
        ("components", 0.46), "top"),
    4: ("yeu", "om-tim-hong", None, None, "bottom"),
    5: ("yeu", "ngai-tim", None, None, "bottom"),
    6: ("chao", "lam-on-ma", "Làm ơn mà", None, "bottom"),
    7: ("dethuong", "om-ban-vang", None, None, "bottom"),
    # 8 bỏ: chữ HAPPY BEAM + sao che nửa mặt, không sửa sạch.
    # 7/10/12/16 bỏ ở SKIP_FSTIK (nhân vật phụ chiếm khung,
    # trùng tư thế) để zip.b64 vừa trần lô
    # manifest ~1,95 MB mà vẫn giữ 512px nét.
    9: ("nghi", "o-ha", "Ờ ha!", ("components", 0.36), "top"),
    10: ("dethuong", "hat-voi-ban", None, None, "bottom"),
    11: ("cuoi", "nam-cuoi", None, None, "bottom"),
    12: ("yeu", "mo-tim", None, None, "bottom"),
    13: ("dethuong", "xep-chong-ban", None, None, "bottom"),
    14: ("yeu", "om-cai-nao", "Ôm cái nào", "cloud", "cloud"),
    15: ("buon", "khoc-nhe", None, None, "bottom"),
    16: ("soc", "bat-ngo-sang", None, None, "bottom"),
    17: ("dethuong", "che-mat-ngai", None, None, "bottom"),
    18: ("gian", "liet-nguoi", None, None, "bottom"),
    19: ("yeu", "om-em-nho", None, None, "bottom"),
    20: ("cuoi", "hi-hi", "Hì hì", ("components", 0.30), "top"),
    21: ("buon", "dau-bung", None, None, "bottom"),
    22: ("soc", "nga-soc", None, None, "bottom"),
    23: ("nghi", "hoi-cham", None, None, "bottom"),
}

# Layout riêng 4 sticker vá audit: idx -> (rộng nhân vật px,
# y nhân vật, y chữ) trên canvas 512. Nhân vật phóng gần hết
# chiều ngang (tai không bị cắt), khối chữ+nhân vật căn giữa
# dọc khung thay vì dồn mép trên/dưới.
LAYOUT = {
    0: (480, 54, 374),
    3: (496, 196, 92),
    9: (456, 139, 41),
    20: (496, 178, 79),
}

# AI sheet: (sheet, ô 0-15) -> (biểu cảm, tên, chữ Việt|None,
# vùng bảng chữ tỉ lệ trên canvas 512 cuối|None = chữ đáy)
SKIP_FSTIK = {7, 10, 12, 16}
# Ô AI bỏ: trùng tư thế/biểu cảm đã có bản đẹp hơn trong bộ.
SKIP_AI = {("sheet-b", 2), ("sheet-b", 9), ("sheet-b", 11),
           ("sheet-b", 15), ("sheet-c", 1)}

AI_CELLS = {
    ("sheet-a", 0): ("cuoi", "ai-cuoi-ra-nuoc-mat", None, None),
    ("sheet-a", 1): ("yeu", "ai-mat-tim-om-tim", None, None),
    ("sheet-a", 2): ("buon", "ai-khoc-duoi-mua", None, None),
    ("sheet-a", 3): ("gian", "ai-gian-phong-ma", None, None),
    ("sheet-a", 4): ("soc", "ai-soc-om-ma", None, None),
    ("sheet-a", 5): ("ngu", "ai-ngu-tren-may", None, None),
    ("sheet-a", 6): ("chao", "ai-vay-chao", "Chào bạn!", None),
    ("sheet-a", 7): ("chao", "ai-cui-dau-cam-on",
                     "Cảm ơn nhé!", None),
    ("sheet-a", 8): ("buon", "ai-xin-loi", "Xin lỗi nhé", None),
    ("sheet-a", 9): ("chucmung", "ai-co-vu-pompom",
                     "Cố lên!", None),
    ("sheet-a", 10): ("dethuong", "ai-ngai-do-ma", None, None),
    ("sheet-a", 11): ("ngau", "ai-kinh-ram-ngau", None, None),
    ("sheet-a", 12): ("nghi", "ai-suy-nghi", None, None),
    ("sheet-a", 13): ("anuong", "ai-an-banh-que", None, None),
    ("sheet-a", 14): ("anuong", "ai-uong-tra-sua", None, None),
    ("sheet-a", 15): ("chucmung", "ai-banh-sinh-nhat",
                      "Chúc mừng!", None),
    ("sheet-b", 0): ("cuoi", "ai-cuoi-lan", None, None),
    ("sheet-b", 1): ("yeu", "ai-hon-gio", None, None),
    ("sheet-b", 2): ("buon", "ai-buon-mot-minh", None, None),
    ("sheet-b", 3): ("gian", "ai-dam-chan-gian", None, None),
    ("sheet-b", 4): ("soc", "ai-giat-minh-nhay", None, None),
    ("sheet-b", 5): ("ngu", "ai-ngap-ngu", None, None),
    ("sheet-b", 6): ("chao", "ai-ok-luon", "OK luôn!", None),
    ("sheet-b", 7): ("chu", "ai-bang-co-len", "Cố lên nhé!",
                     (0.13, 0.08, 0.87, 0.52)),
    ("sheet-b", 8): ("chu", "ai-bang-chuc-mung", "Chúc\nmừng!",
                     (0.58, 0.62, 0.95, 0.92)),
    ("sheet-b", 9): ("dethuong", "ai-mat-cun-con", None, None),
    ("sheet-b", 10): ("ngau", "ai-sieu-nhan", None, None),
    ("sheet-b", 11): ("nghi", "ai-doc-sach", None, None),
    ("sheet-b", 12): ("anuong", "ai-an-mi", None, None),
    ("sheet-b", 13): ("dilam", "ai-go-laptop", None, None),
    ("sheet-b", 14): ("dilam", "ai-deadline-di", None, None),
    ("sheet-b", 15): ("chucmung", "ai-cup-vang", None, None),
    ("sheet-c", 0): ("cuoi", "ai-nhay-mat-leu", None, None),
    ("sheet-c", 1): ("yeu", "ai-om-goi-tim", None, None),
    ("sheet-c", 2): ("buon", "ai-om-dap-chan", None, None),
    ("sheet-c", 3): ("gian", "ai-duoi-o-gian", None, None),
    ("sheet-c", 4): ("soc", "ai-chong-mat", None, None),
    ("sheet-c", 5): ("ngu", "ai-ngu-tren-trang", None, None),
    ("sheet-c", 6): ("chao", "ai-chao-nghiem", "Rõ rồi!", None),
    ("sheet-c", 7): ("chu", "ai-bang-xin-via",
                     "Xin vía\nmay mắn", (0.10, 0.09, 0.67, 0.52)),
    ("sheet-c", 8): ("chu", "ai-bang-chot-don", "Chốt đơn!",
                     (0.25, 0.09, 0.78, 0.52)),
    ("sheet-c", 9): ("dethuong", "ai-mu-dau-tay", None, None),
    ("sheet-c", 10): ("ngau", "ai-truot-van", None, None),
    ("sheet-c", 11): ("nghi", "ai-nay-y-tuong", None, None),
    ("sheet-c", 12): ("anuong", "ai-an-kem", None, None),
    ("sheet-c", 13): ("anuong", "ai-an-pizza", None, None),
    ("sheet-c", 14): ("chucmung", "ai-tiec-bong-bay",
                      None, None),
    ("sheet-c", 15): ("dethuong", "ai-bay-tren-may",
                      None, None),
}


def thumb32(img):
    bg = Image.new("RGBA", img.size, (255, 255, 255, 255))
    bg.alpha_composite(img)
    return np.asarray(
        bg.convert("RGB").resize((32, 32)), dtype=np.float32)


def load_existing_thumbs():
    """Thumbnail 852 đóng gói + 719 của 14 bộ tải thêm cũ."""
    thumbs = []
    for f in sorted((ROOT / "sticker-pack-v30/webp").glob("*.webp")):
        thumbs.append(thumb32(Image.open(f).convert("RGBA")))
    catalog = json.loads((PACKS_DIR / "catalog.json").read_text())
    for pack in catalog["packs"]:
        if pack["id"] == PACK_ID:
            continue
        b64 = (PACKS_DIR / pack["file"]).read_bytes()
        with zipfile.ZipFile(io.BytesIO(base64.b64decode(b64))) as zf:
            for name in zf.namelist():
                if name.endswith(".webp"):
                    thumbs.append(thumb32(Image.open(
                        io.BytesIO(zf.read(name))).convert("RGBA")))
    return thumbs


class Deduper:
    def __init__(self, thumbs):
        self.matrix = np.stack(thumbs)
        self.pending = []

    def min_mae(self, t):
        best = float(np.min(np.mean(
            np.abs(self.matrix - t), axis=(1, 2, 3))))
        if self.pending:
            best = min(best, float(np.min(np.mean(
                np.abs(np.stack(self.pending) - t),
                axis=(1, 2, 3)))))
        return best

    def add(self, t):
        self.pending.append(t)


def draw_text_bottom(canvas, text, where="bottom", text_y=None):
    """Chữ Việt xanh đậm viền trắng, đáy hoặc đỉnh sticker."""
    draw = ImageDraw.Draw(canvas)
    size = 76
    while size > 24:
        font = ImageFont.truetype(FONT, size)
        box = draw.multiline_textbbox(
            (0, 0), text, font=font, align="center",
            stroke_width=9)
        if box[2] - box[0] <= SIZE - 36:
            break
        size -= 4
    font = ImageFont.truetype(FONT, size)
    box = draw.multiline_textbbox(
        (0, 0), text, font=font, align="center", stroke_width=9)
    x = (SIZE - (box[2] - box[0])) / 2 - box[0]
    if text_y is not None:
        y = text_y - box[1]
    elif where == "top":
        y = 16 - box[1]
    else:
        y = SIZE - (box[3] - box[1]) - 16 - box[1]
    draw.multiline_text(
        (x, y), text, font=font, fill=(29, 78, 216, 255),
        align="center", stroke_width=9,
        stroke_fill=(255, 255, 255, 255))


def draw_text_region(img, text, region):
    """Chữ đen-xanh trên bảng trắng (region tỉ lệ của img)."""
    draw = ImageDraw.Draw(img)
    x0, y0, x1, y1 = (region[0] * img.width, region[1] * img.height,
                      region[2] * img.width, region[3] * img.height)
    size = 84
    while size > 20:
        font = ImageFont.truetype(FONT, size)
        box = draw.multiline_textbbox(
            (0, 0), text, font=font, align="center")
        if box[2] - box[0] <= (x1 - x0) * 0.92 and \
                box[3] - box[1] <= (y1 - y0) * 0.88:
            break
        size -= 4
    font = ImageFont.truetype(FONT, size)
    box = draw.multiline_textbbox(
        (0, 0), text, font=font, align="center")
    x = x0 + ((x1 - x0) - (box[2] - box[0])) / 2 - box[0]
    y = y0 + ((y1 - y0) - (box[3] - box[1])) / 2 - box[1]
    draw.multiline_text(
        (x, y), text, font=font, fill=(29, 78, 216, 255),
        align="center")


def to_canvas(img, text=None, where="bottom", layout=None):
    """Cắt bbox alpha, đặt giữa canvas 512, vẽ chữ, encode WebP.

    layout=(rộng, y nhân vật, y chữ): phóng/căn giữa riêng cho
    sticker vá audit; bbox cắt theo alpha>10 để fringe alpha
    thấp sót sau khi xóa chữ không kéo lệch khung.
    """
    img = img.convert("RGBA")
    if layout:
        width, char_y, text_y = layout
        alpha = np.asarray(img.getchannel("A")) > 10
        ys, xs = np.where(alpha)
        img = img.crop((xs.min(), ys.min(),
                        xs.max() + 1, ys.max() + 1))
        resized = img.resize(
            (width, round(img.height * width / img.width)),
            Image.LANCZOS)
        canvas = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
        canvas.alpha_composite(
            resized, ((SIZE - width) // 2, char_y))
        if text:
            draw_text_bottom(canvas, text, where, text_y=text_y)
        return canvas, encode(canvas)
    bbox = img.getchannel("A").getbbox()
    if bbox:
        img = img.crop(bbox)
    canvas = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    # Chừa chỗ chữ đáy/đỉnh: thu nội dung còn 440px cạnh dài.
    limit = SIZE - 92 if text else SIZE - 56
    scale = min(limit / img.width, limit / img.height)
    if scale > 1.6:
        scale = 1.6
    resized = img.resize(
        (max(1, round(img.width * scale)),
         max(1, round(img.height * scale))), Image.LANCZOS)
    y = (SIZE - resized.height) // 2
    if text and where == "bottom":
        y = max(4, SIZE - 92 - resized.height)
    if text and where == "top":
        y = min(SIZE - resized.height - 4, 92)
    canvas.alpha_composite(
        resized, ((SIZE - resized.width) // 2, y))
    if text:
        draw_text_bottom(canvas, text, where)
    return canvas, encode(canvas)


def encode(canvas):
    buf = io.BytesIO()
    canvas.save(buf, "WEBP", quality=71, method=4)
    return buf.getvalue()


def erase_regions(img, regions):
    arr = np.asarray(img.convert("RGBA")).copy()
    h, w = arr.shape[:2]
    for x0, y0, x1, y1 in regions:
        arr[int(y0 * h):int(y1 * h), int(x0 * w):int(x1 * w), 3] = 0
    return Image.fromarray(arr, "RGBA")


def remove_text_components(img, max_y_frac):
    """Xóa component chữ Anh tách rời nhân vật (#3/#9/#20).

    Chữ gốc (kèm dấu phụ) là component alpha riêng nằm trên
    đầu tai, nhân vật là component lớn nhất; xóa đúng các
    component không phải nhân vật có đáy <= max_y_frac chiều
    cao ảnh (giữ tam giác cam #9 ở giữa ảnh). Không dùng vùng
    chữ nhật: vùng cũ ăn notch vào tai phải #9/#3 và sót vệt
    chữ. Fringe alpha thấp quanh chữ cũng dọn (chỉ pixel
    alpha<=32 trong vùng giãn 3px, không ăn viền tai).
    """
    arr = np.asarray(img.convert("RGBA")).copy()
    labels, count = ndimage.label(arr[..., 3] > 10)
    sizes = ndimage.sum(arr[..., 3] > 10, labels,
                        range(1, count + 1))
    largest = int(np.argmax(sizes)) + 1
    mask = np.zeros(arr.shape[:2], bool)
    for i, sl in enumerate(ndimage.find_objects(labels), 1):
        if i != largest and \
                sl[0].stop <= max_y_frac * arr.shape[0]:
            mask |= labels == i
    arr[mask, 3] = 0
    fringe = ndimage.binary_dilation(mask, iterations=3) & \
        (arr[..., 3] <= 32)
    arr[fringe, 3] = 0
    arr[arr[..., 3] <= 10, 3] = 0
    return Image.fromarray(arr, "RGBA")


def remove_blue_side_text(img):
    """Xóa "flippity/flappity" hai bên dưới tai (#0) + bóng.

    Chữ dính halo trắng vào thân/đuôi nên không tách được
    theo component alpha; nét chữ xanh đậm thì tách khỏi
    viền nhân vật (component xanh lớn nhất). Xóa component
    xanh nhỏ ở hai vùng chữ dưới tai (y>165, x ngoài thân)
    giãn 5px để lấy hết halo trắng quanh chữ — tai trắng ở
    trên cách nét chữ đủ xa nên không bị notch như vùng chữ
    nhật cũ. Bóng xanh mờ dưới chân (component riêng
    y>310) bỏ luôn để không sót vệt trên dòng chữ Việt.
    """
    arr = np.asarray(img.convert("RGBA")).copy()
    r, g, b, a = (arr[..., i].astype(int) for i in range(4))
    dark_blue = (a > 10) & (b > 90) & (b - r > 70) & \
        (b - g > 25) & (r < 110)
    labels, count = ndimage.label(dark_blue)
    sizes = ndimage.sum(dark_blue, labels, range(1, count + 1))
    mask = np.zeros(dark_blue.shape, bool)
    for i, sl in enumerate(ndimage.find_objects(labels), 1):
        if sizes[i - 1] < sizes.max() * 0.5 and \
                sl[0].start > 165 and \
                (sl[1].stop < 230 or sl[1].start > 290):
            mask |= labels == i
    arr[ndimage.binary_dilation(mask, iterations=5), 3] = 0
    labels, count = ndimage.label(arr[..., 3] > 10)
    for i, sl in enumerate(ndimage.find_objects(labels), 1):
        if sl[0].start > 310:
            shadow = labels == i
            arr[shadow, 3] = 0
            fringe = ndimage.binary_dilation(
                shadow, iterations=3) & (arr[..., 3] <= 32)
            arr[fringe, 3] = 0
    arr[arr[..., 3] <= 10, 3] = 0
    return Image.fromarray(arr, "RGBA")


def fix_cloud_text(img, text):
    """#14: phủ hồng lên chữ HUGS trong đám mây, vẽ chữ Việt."""
    img = img.convert("RGBA").copy()
    draw = ImageDraw.Draw(img)
    w, h = img.size
    # Đám mây hồng quanh x 0.33-0.67, y 0.05-0.52 (421px cao).
    draw.rounded_rectangle(
        [w * 0.365, h * 0.24, w * 0.635, h * 0.44],
        radius=40, fill=(240, 166, 188, 255))
    font = ImageFont.truetype(FONT, 46)
    box = draw.textbbox((0, 0), text, font=font, stroke_width=2)
    x = w / 2 - (box[2] - box[0]) / 2 - box[0]
    y = h * 0.34 - (box[3] - box[1]) / 2 - box[1]
    draw.text((x, y), text, font=font, fill=(190, 24, 93, 255),
              stroke_width=4, stroke_fill=(255, 255, 255, 255))
    return img


def cut_ai_cell(sheet_img, index):
    """Cắt ô 4x4, tách nền xanh liên thông từ mép ô."""
    w, h = sheet_img.size
    cw, ch = w // 4, h // 4
    x0, y0 = (index % 4) * cw, (index // 4) * ch
    cell = sheet_img.crop((x0, y0, x0 + cw, y0 + ch)).convert("RGB")
    cell = ImageEnhance.Color(cell).enhance(1.12)
    cell = ImageEnhance.Contrast(cell).enhance(1.04)
    arr = np.asarray(cell).astype(np.int16)
    r, g, b = arr[..., 0], arr[..., 1], arr[..., 2]
    blue = (b > 150) & (b - r > 90) & (b - g > 40)
    labels, _ = ndimage.label(blue)
    edge_labels = set(np.unique(np.concatenate([
        labels[0, :], labels[-1, :], labels[:, 0], labels[:, -1],
    ]))) - {0}
    bg = np.isin(labels, list(edge_labels))
    alpha = np.where(bg, 0, 255).astype(np.uint8)
    alpha = ndimage.binary_erosion(alpha > 0).astype(np.uint8) * 255
    alpha = ndimage.gaussian_filter(
        alpha.astype(np.float32), 0.6).clip(0, 255).astype(np.uint8)
    return Image.fromarray(
        np.dstack([np.asarray(cell), alpha]), "RGBA")


def write_b64(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    text = base64.encodebytes(data).decode()
    path.write_text(text)
    return len(text.encode())


def regen_catalog_kt(catalog):
    lines = [
        "package com.meowlish.stickerkeyboard.stickers",
        "",
        "/**",
        " * Catalog nhúng của các bộ sticker tải thêm (v3.0 bổ sung) — bản",
        " * dự phòng khi không tải được catalog.json từ repo. File này được",
        " * sinh tự động bởi sticker-pack-v30/make_downloadable_packs.py và",
        " * sticker-pack-v30/make_cinnamoroll_pack.py, khớp từng byte/sha256",
        " * với sticker-packs/catalog.json và các file",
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


def main():
    deduper = Deduper(load_existing_thumbs())
    print("existing thumbs", deduper.matrix.shape[0])
    stickers = []  # (emotion, name, canvas, data, source, text)

    def accept(emotion, name, canvas, data, source, text):
        mae = deduper.min_mae(thumb32(canvas))
        if mae < 4.0:
            print(f"DUP skip {name} MAE={mae:.2f}")
            return
        deduper.add(thumb32(canvas))
        stickers.append((emotion, name, canvas, data, source,
                         text, round(mae, 2)))
        print(f"ok {emotion:9s} {name:28s} {len(data):6d}B "
              f"minMAE={mae:.2f}")

    for idx, (emotion, slug, text, erase, where) in \
            sorted(FSTIK.items()):
        if idx in SKIP_FSTIK:
            print("skip fstik", idx, slug)
            continue
        src = FSTIK_SRC / f"{idx:02d}.webp"
        img = Image.open(src).convert("RGBA")
        source = ("fstik.app/stickerSet/CinnamorollAllExpressions "
                  f"#{idx} (Telegram @wearexosticker)")
        if erase == "cloud":
            img = fix_cloud_text(img, text)
            canvas, data = to_canvas(img)
            accept(emotion, f"cinnamoroll-{slug}", canvas, data,
                   source + "; chữ HUGS thay bằng chữ Việt", text)
            continue
        if erase == "bluetext":
            img = remove_blue_side_text(img)
            source += ("; xóa nét chữ Anh + bóng theo màu, "
                       "vẽ chữ Việt (vá audit 17/12)")
        elif isinstance(erase, tuple):
            img = remove_text_components(img, erase[1])
            source += ("; xóa component chữ Anh, vẽ chữ Việt "
                       "(vá audit 17/12)")
        elif erase:
            img = erase_regions(img, erase)
            source += "; xóa chữ Anh gốc, vẽ chữ Việt"
        canvas, data = to_canvas(img, text, where,
                                 layout=LAYOUT.get(idx))
        accept(emotion, f"cinnamoroll-{slug}", canvas, data,
               source, text)

    sheets = {}
    for (sheet, cell_idx), (emotion, slug, text, region) in \
            sorted(AI_CELLS.items()):
        if (sheet, cell_idx) in SKIP_AI:
            print("skip ai", sheet, cell_idx, slug)
            continue
        if sheet not in sheets:
            sheets[sheet] = Image.open(
                SHEETS / f"{sheet}.webp").convert("RGB")
        img = cut_ai_cell(sheets[sheet], cell_idx)
        source = (f"AI-gen Meowlish sheet {sheet} ô {cell_idx}"
                  + ("; chữ Việt vẽ code" if text else ""))
        if text and region:
            # Vẽ chữ vào bảng trên canvas 512 cuối: region đo
            # trực tiếp trên sticker đã đóng khung.
            canvas, _ = to_canvas(img)
            draw_text_region(canvas, text, region)
            data = encode(canvas)
        else:
            canvas, data = to_canvas(img, text)
        accept(emotion, f"cinnamoroll-{slug}", canvas, data,
               source, text)

    stickers.sort(key=lambda s: (EMOTIONS.index(s[0]), s[1]))
    print("stickers", len(stickers),
          dict(Counter(s[0] for s in stickers)))

    pack_meta = {"id": PACK_ID, "name": PACK_NAME, "version": 1,
                 "stickers": []}
    zip_buf = io.BytesIO()
    with zipfile.ZipFile(zip_buf, "w",
                         zipfile.ZIP_DEFLATED) as zf:
        for emotion, name, canvas, data, source, text, mae \
                in stickers:
            fname = f"packdl_{emotion}_{name}.webp"
            info = zipfile.ZipInfo(fname, date_time=(2026, 12, 17,
                                                     0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            zf.writestr(info, data)
            pack_meta["stickers"].append({
                "file": fname, "emotion": emotion,
                "source": source, "text": text,
                "bytes": len(data),
                "sha256": hashlib.sha256(data).hexdigest(),
            })
        info = zipfile.ZipInfo("pack.json",
                               date_time=(2026, 12, 17, 0, 0, 0))
        info.compress_type = zipfile.ZIP_DEFLATED
        zf.writestr(info, json.dumps(pack_meta,
                                     ensure_ascii=False, indent=1))
    zip_bytes = zip_buf.getvalue()
    b64_path = PACKS_DIR / f"{PACK_ID}.zip.b64"
    b64_len = write_b64(b64_path, zip_bytes)
    sha = hashlib.sha256(b64_path.read_bytes()).hexdigest()
    print("zip", len(zip_bytes), "b64", b64_len, "sha256", sha)
    if b64_len > 1_950_000:
        raise SystemExit(
            f"zip.b64 {b64_len} vượt trần lô manifest 1,95 MB")

    # Xem trước 4 sticker trải đều bộ, 160px, 2 nơi khớp nhau.
    previews = []
    pick_names = ["cinnamoroll-ai-cuoi-ra-nuoc-mat",
                  "cinnamoroll-om-tim-hong",
                  "cinnamoroll-ai-ngu-tren-may",
                  "cinnamoroll-ai-bang-co-len"]
    by_name = {s[1]: s for s in stickers}
    picks = [by_name[n] for n in pick_names]
    for n, (emotion, name, canvas, data, source, text, mae) \
            in enumerate(picks):
        prev = canvas.resize((160, 160), Image.LANCZOS)
        buf = io.BytesIO()
        prev.save(buf, "WEBP", quality=82, method=4)
        pname = f"prev_{PACK_ID}_{n}.webp"
        write_b64(PREVIEW_B64 / (pname + ".b64"), buf.getvalue())
        write_b64(PACKS_DIR / "previews" / (pname + ".b64"),
                  buf.getvalue())
        previews.append(pname)
        print("preview", pname, emotion, name)

    emotions = Counter(s[0] for s in stickers)
    entry = {
        "id": PACK_ID, "name": PACK_NAME, "desc": PACK_DESC,
        "version": 1, "count": len(stickers), "bytes": b64_len,
        "sha256": sha, "file": f"{PACK_ID}.zip.b64",
        "previews": previews,
        "emotions": {e: emotions[e] for e in EMOTIONS
                     if emotions[e]},
    }
    catalog = json.loads((PACKS_DIR / "catalog.json").read_text())
    packs = [p for p in catalog["packs"] if p["id"] != PACK_ID]
    catalog["packs"] = [entry] + packs
    (PACKS_DIR / "catalog.json").write_text(json.dumps(
        catalog, ensure_ascii=False, indent=1))
    regen_catalog_kt(catalog["packs"])
    print("catalog packs", len(catalog["packs"]),
          "total downloadable",
          sum(p["count"] for p in catalog["packs"]))

    # Manifest nguồn của bộ (text, vào manifest push).
    manifest = {
        "id": PACK_ID, "name": PACK_NAME, "version": 1,
        "count": len(stickers), "size": "512x512",
        "zip_b64_bytes": b64_len, "zip_b64_sha256": sha,
        "emotions": entry["emotions"],
        "stickers": [
            {"file": f"packdl_{e}_{n}.webp", "emotion": e,
             "name": n, "source": s, "text": t,
             "bytes": len(d),
             "sha256": hashlib.sha256(d).hexdigest(),
             "min_mae_vs_existing": mae}
            for e, n, c, d, s, t, mae in stickers],
    }
    (ROOT / "sticker-pack-v30/cinnamoroll-manifest.json"
     ).write_text(json.dumps(manifest, ensure_ascii=False,
                             indent=1))

    # Contact sheet cho tester: nhãn biểu cảm + số thứ tự.
    cols, cell = 8, 170
    rows = (len(stickers) + cols - 1) // cols
    sheet = Image.new("RGB", (cols * cell, rows * cell),
                      (245, 245, 245))
    draw = ImageDraw.Draw(sheet)
    font = ImageFont.truetype(FONT, 17)
    for i, (emotion, name, canvas, data, source, text, mae) \
            in enumerate(stickers):
        x, y = (i % cols) * cell, (i // cols) * cell
        if (i // cols) % 2:
            draw.rectangle([x, y, x + cell, y + cell],
                           fill=(45, 45, 55))
        thumb = canvas.resize((cell, cell), Image.LANCZOS)
        sheet.paste(thumb, (x, y), thumb)
        draw.rectangle([x, y, x + 118, y + 24], fill=(0, 0, 0))
        draw.text((x + 3, y + 2), f"{i} {emotion}",
                  fill=(255, 255, 0), font=font)
    CONTACT_DIR.mkdir(parents=True, exist_ok=True)
    sheet.save(CONTACT_DIR / f"{PACK_ID}.png")
    print("contact sheet", CONTACT_DIR / f"{PACK_ID}.png",
          sheet.size)


if __name__ == "__main__":
    main()
