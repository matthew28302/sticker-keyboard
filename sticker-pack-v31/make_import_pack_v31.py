#!/usr/bin/env python3
"""Bộ sticker import v3.1 "Động vật biểu cảm" cho Meowlish Keyboard.

Nguồn: 4 sheet AI-gen 4x4 (sheets/, nền xanh chroma, viền trắng
die-cut, không chữ) — nhân vật mới chưa có trong 852 đóng gói +
779 tải thêm: gấu nâu/cáo cam, cú mèo xanh/rái cá, lợn hồng/
koala, sóc đỏ/axolotl hồng. Cắt ô, tách nền xanh liên thông từ
mép ô, vẽ chữ Việt đúng dấu bằng code (bảng trống + đáy một số
sticker), xuất PNG 512x512 nền trong suốt đóng zip phẳng để
import trực tiếp trong app v3.0 (Import sticker -> chọn zip,
đặt tên nhóm "Động vật biểu cảm").

Khử trùng: SHA-256 + MAE thumbnail 32x32 (nền trắng) so với
toàn bộ 1.631 sticker hiện có (852 webp đóng gói ở
sticker-pack-v30/webp + 779 trong 15 bộ sticker-packs) và trong
bộ mới; ngưỡng trùng MAE < 4,0 như các vòng trước. Sticker nào
trùng/yếu sẽ bị loại và ghi vào manifest.

Xuất:
- ~/workspace/your_files/meowlish-sticker-import-dong-vat-bieu-cam-v31.zip
- ~/workspace/your_files/meowlish-sticker-import-dong-vat-bieu-cam-v31-contact-sheet.png
- sticker-pack-v31/import-manifest.json (nguồn từng sticker)
Sheet nguồn là binary, không vào manifest push.
"""
import base64
import hashlib
import io
import json
import pathlib
import zipfile

import numpy as np
from PIL import Image, ImageDraw, ImageFont
from scipy import ndimage

ROOT = pathlib.Path(__file__).resolve().parent
PROJECT = ROOT.parent
SHEETS = ROOT / "sheets"
OUT_DIR = pathlib.Path.home() / "workspace/your_files"
ZIP_NAME = "meowlish-sticker-import-dong-vat-bieu-cam-v31.zip"
CONTACT_NAME = ("meowlish-sticker-import-dong-vat-bieu-cam-v31"
                "-contact-sheet.png")
FONT = "/usr/share/fonts/truetype/noto/NotoSans-Black.ttf"
SIZE = 512

SHEET_FILES = {
    "sheet-a": "sheet-a-gau-cao.webp",
    "sheet-b": "sheet-b-cu-rai-ca.webp",
    "sheet-c": "sheet-c-lon-koala.webp",
    "sheet-d": "sheet-d-soc-axolotl.webp",
}
SHEET_PROMPT_THEME = {
    "sheet-a": "AI-gen sheet 4x4 gấu nâu + cáo cam, nền xanh chroma, "
               "viền trắng die-cut, không chữ",
    "sheet-b": "AI-gen sheet 4x4 cú mèo xanh + rái cá, nền xanh "
               "chroma, viền trắng die-cut, không chữ",
    "sheet-c": "AI-gen sheet 4x4 lợn hồng + koala, nền xanh chroma, "
               "viền trắng die-cut, không chữ",
    "sheet-d": "AI-gen sheet 4x4 sóc đỏ + axolotl hồng, nền xanh "
               "chroma, viền trắng die-cut, không chữ",
}

# (sheet, ô 0-15) -> (biểu cảm, tên, chữ Việt vẽ thêm|None,
# vùng chữ tỉ lệ trong ô đã cắt|None = đáy sticker)
SIGN = (0.07, 0.03, 0.93, 0.40)
CELLS = {
    ("sheet-a", 0): ("cuoi", "gau-cuoi-ra-nuoc-mat", None, None),
    ("sheet-a", 1): ("chao", "cao-gio-ngon-cai", "OK luôn!", None),
    ("sheet-a", 2): ("yeu", "gau-mat-tim-om-tim", None, None),
    ("sheet-a", 3): ("ngu", "cao-ngu-ngap", "Ngủ đây...", None),
    ("sheet-a", 4): ("soc", "gau-soc", None, None),
    ("sheet-a", 5): ("gian", "cao-gian-boc-khoi", None, None),
    ("sheet-a", 6): ("buon", "gau-khoc-mua", None, None),
    ("sheet-a", 7): ("nghi", "cao-nay-y-tuong", None, None),
    ("sheet-a", 8): ("ngau", "gau-kinh-ram", None, None),
    ("sheet-a", 9): ("chao", "cao-vay-chao", "Chào bạn!", None),
    ("sheet-a", 10): ("anuong", "gau-an-mi", None, None),
    ("sheet-a", 11): ("chucmung", "cao-banh-sinh-nhat",
                      "Chúc mừng!", None),
    ("sheet-a", 12): ("dilam", "gau-laptop-met", "Deadline dí!",
                      None),
    ("sheet-a", 13): ("chu", "cao-bang-co-len", "Cố lên nhé!", SIGN),
    ("sheet-a", 14): ("dethuong", "gau-ngai-che-mat", None, None),
    ("sheet-a", 15): ("chucmung", "cao-nhay-mung", None, None),
    ("sheet-b", 0): ("cuoi", "cu-cuoi", None, None),
    ("sheet-b", 1): ("yeu", "rai-ca-om-tim", None, None),
    ("sheet-b", 2): ("ngu", "cu-ngu-trang", None, None),
    ("sheet-b", 3): ("soc", "rai-ca-soc-nuoc", None, None),
    ("sheet-b", 4): ("gian", "cu-gian", None, None),
    ("sheet-b", 5): ("buon", "rai-ca-khoc", None, None),
    ("sheet-b", 6): ("nghi", "cu-doc-sach", None, None),
    ("sheet-b", 7): ("ngau", "rai-ca-mu-kinh", None, None),
    ("sheet-b", 8): ("chao", "cu-vay-canh", "Hê lô!", None),
    ("sheet-b", 9): ("anuong", "rai-ca-dua-hau", None, None),
    ("sheet-b", 10): ("chucmung", "cu-tiec-bong-bay", None, None),
    ("sheet-b", 11): ("dilam", "rai-ca-be-thung", "Cố lên!", None),
    ("sheet-b", 12): ("dethuong", "cu-ngai-che-mat", None, None),
    ("sheet-b", 13): ("chu", "rai-ca-bang-chot-don", "Chốt đơn!",
                      SIGN),
    ("sheet-b", 14): ("yeu", "cu-hoa-mat-tim", None, None),
    ("sheet-b", 15): ("cuoi", "rai-ca-nhay-nhac", None, None),
    ("sheet-c", 0): ("cuoi", "lon-cuoi-lan", None, None),
    ("sheet-c", 1): ("ngu", "koala-om-la", None, None),
    ("sheet-c", 2): ("yeu", "lon-hon-gio", None, None),
    ("sheet-c", 3): ("soc", "koala-soc", None, None),
    ("sheet-c", 4): ("gian", "lon-gian-dam-chan", None, None),
    ("sheet-c", 5): ("buon", "koala-khoc", None, None),
    ("sheet-c", 6): ("nghi", "lon-boi-roi", None, None),
    ("sheet-c", 7): ("ngau", "koala-kinh-ram", None, None),
    ("sheet-c", 8): ("chao", "lon-vay-chao", "Hê lô bạn!", None),
    ("sheet-c", 9): ("anuong", "koala-banh-pancake", None, None),
    ("sheet-c", 10): ("chucmung", "lon-cup-vang",
                      "Đỉnh của chóp!", None),
    ("sheet-c", 11): ("dilam", "koala-laptop-cafe",
                      "Tan làm chưa?", None),
    ("sheet-c", 12): ("dethuong", "lon-ngai", None, None),
    ("sheet-c", 13): ("chu", "koala-bang-xin-via",
                      "Xin vía\nmay mắn", SIGN),
    ("sheet-c", 14): ("ngu", "lon-ngu-chan", None, None),
    ("sheet-c", 15): ("chao", "koala-gio-ngon-cai", "OK luôn!",
                      None),
    ("sheet-d", 0): ("cuoi", "soc-om-hat-de", None, None),
    ("sheet-d", 1): ("yeu", "axolotl-mat-tim", None, None),
    ("sheet-d", 2): ("ngu", "soc-ngu-to", None, None),
    ("sheet-d", 3): ("soc", "axolotl-soc", None, None),
    ("sheet-d", 4): ("gian", "soc-gian", None, None),
    ("sheet-d", 5): ("buon", "axolotl-khoc", None, None),
    ("sheet-d", 6): ("nghi", "soc-kinh-lup", None, None),
    ("sheet-d", 7): ("ngau", "axolotl-kinh-ram", None, None),
    ("sheet-d", 8): ("chao", "soc-vay-chao", "Chào bạn!", None),
    ("sheet-d", 9): ("anuong", "axolotl-an-mi", None, None),
    ("sheet-d", 10): ("chucmung", "soc-phao-giay", None, None),
    ("sheet-d", 11): ("dilam", "axolotl-laptop",
                      "Làm việc thôi!", None),
    ("sheet-d", 12): ("dethuong", "soc-om-duoi", None, None),
    ("sheet-d", 13): ("chu", "axolotl-bang-dung-nhan",
                      "Đúng nhận\nsai cãi", SIGN),
    ("sheet-d", 14): ("yeu", "soc-hat-de-tim", None, None),
    ("sheet-d", 15): ("cuoi", "axolotl-nhay-nhac", None, None),
}

# Che logo táo trên laptop AI-gen vẽ (ô sheet-a 12, sheet-c 11):
# vùng tỉ lệ trên canvas 512 + màu nắp laptop quanh logo.
# Đa giác mặt nắp laptop trên canvas 512 + màu gradient trên/dưới.
LOGO_PATCHES = {
    ("sheet-a", 12): ([(42, 308), (228, 322), (242, 400),
                       (58, 400)], (84, 90, 98), (58, 62, 70)),
    ("sheet-c", 11): ([(28, 308), (162, 320), (176, 400),
                       (42, 400)], (246, 246, 244), (232, 232, 230)),
}


def cut_cell(sheet_img, sheet, index):
    """Cắt ô index (4x4), tách nền xanh liên thông từ mép ô."""
    w, h = sheet_img.size
    cw, ch = w // 4, h // 4
    x0, y0 = (index % 4) * cw, (index // 4) * ch
    cell = sheet_img.crop((x0, y0, x0 + cw, y0 + ch)).convert("RGB")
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
    """Chữ Việt: trong bảng trắng chữ đen; đáy chữ trắng viền đen."""
    draw = ImageDraw.Draw(img)
    if region:
        x0, y0, x1, y1 = (region[0] * img.width,
                          region[1] * img.height,
                          region[2] * img.width,
                          region[3] * img.height)
        fill, stroke, stroke_w = (30, 30, 30, 255), None, 0
    else:
        x0, y0, x1, y1 = (img.width * 0.03, img.height * 0.80,
                          img.width * 0.97, img.height * 0.99)
        fill, stroke, stroke_w = (255, 255, 255, 255), (0, 0, 0, 255), 8
    size = 110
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


def thumb32(img):
    bg = Image.new("RGBA", img.size, (255, 255, 255, 255))
    bg.alpha_composite(img)
    return np.asarray(
        bg.convert("RGB").resize((32, 32)), dtype=np.float32)


def load_existing():
    """Hash + thumbnail 852 đóng gói + 779 tải thêm (15 bộ)."""
    hashes = set()
    thumbs = []
    bundled = sorted(
        (PROJECT / "sticker-pack-v30/webp").glob("*.webp"))
    for f in bundled:
        data = f.read_bytes()
        hashes.add(hashlib.sha256(data).hexdigest())
        thumbs.append(thumb32(Image.open(io.BytesIO(data))
                              .convert("RGBA")))
    packs_dir = PROJECT / "sticker-packs"
    catalog = json.loads((packs_dir / "catalog.json").read_text())
    downloadable = 0
    for pack in catalog["packs"]:
        b64 = (packs_dir / pack["file"]).read_bytes()
        with zipfile.ZipFile(io.BytesIO(base64.b64decode(b64))) as zf:
            for name in zf.namelist():
                if name.endswith((".webp", ".png")):
                    data = zf.read(name)
                    downloadable += 1
                    hashes.add(hashlib.sha256(data).hexdigest())
                    thumbs.append(thumb32(Image.open(io.BytesIO(data))
                                          .convert("RGBA")))
    return hashes, thumbs, len(bundled), downloadable


def main():
    sheets = {k: Image.open(SHEETS / v)
              for k, v in SHEET_FILES.items()}
    existing_hashes, existing_thumbs, n_bundled, n_downloadable = \
        load_existing()
    print(f"existing bundled={n_bundled} "
          f"downloadable={n_downloadable} "
          f"total={n_bundled + n_downloadable}")
    assert n_bundled == 852 and n_downloadable == 779, \
        (n_bundled, n_downloadable)
    existing_matrix = np.stack(existing_thumbs)

    entries = []
    dropped = []
    pending_thumbs = []
    seen_hashes = set()
    for (sheet, index), (emotion, name, text, region) in \
            sorted(CELLS.items()):
        img = cut_cell(sheets[sheet], sheet, index)
        if text:
            img = draw_text(img, text, region)
        canvas = to_canvas(img)
        patch = LOGO_PATCHES.get((sheet, index))
        if patch:
            polygon, top, bottom = patch
            gradient = np.zeros((SIZE, SIZE, 4), dtype=np.uint8)
            for y in range(SIZE):
                frac = y / SIZE
                gradient[y, :, :3] = [
                    round(top[i] + (bottom[i] - top[i]) * frac)
                    for i in range(3)]
                gradient[y, :, 3] = 255
            mask = Image.new("L", (SIZE, SIZE), 0)
            ImageDraw.Draw(mask).polygon(polygon, fill=255)
            canvas.paste(Image.fromarray(gradient, "RGBA"),
                         (0, 0), mask)
        buf = io.BytesIO()
        # PNG palette 256 màu: nhẹ ~6 lần bản truecolor
        # (~45 KB thay ~260 KB/sticker), alpha giữ nguyên,
        # MAE so bản gốc ~1,5 — import/gửi nhanh hơn hẳn.
        canvas.quantize(colors=256, method=Image.FASTOCTREE).save(
            buf, "PNG", optimize=True)
        data = buf.getvalue()
        sha = hashlib.sha256(data).hexdigest()
        thumb = thumb32(canvas)
        mae_existing = float(np.min(np.mean(
            np.abs(existing_matrix - thumb), axis=(1, 2, 3))))
        mae_inpack = None
        if pending_thumbs:
            mae_inpack = float(np.min(np.mean(
                np.abs(np.stack(pending_thumbs) - thumb),
                axis=(1, 2, 3))))
        file_name = f"{emotion}_{name}.png"
        record = {
            "file": file_name,
            "emotion": emotion,
            "name": name,
            "text": text,
            "source": f"{SHEET_PROMPT_THEME[sheet]}; "
                      f"file {SHEET_FILES[sheet]} ô {index} "
                      f"(hàng {index // 4 + 1}, cột {index % 4 + 1})"
                      + ("; chữ Việt vẽ code NotoSans-Black"
                         if text else ""),
            "sheet": SHEET_FILES[sheet],
            "cell": index,
            "sha256": sha,
            "bytes": len(data),
            "mae_vs_existing_1631": round(mae_existing, 2),
            "mae_vs_inpack": (round(mae_inpack, 2)
                              if mae_inpack is not None else None),
        }
        if sha in existing_hashes or sha in seen_hashes \
                or mae_existing < 4.0 \
                or (mae_inpack is not None and mae_inpack < 4.0):
            record["dropped"] = "trùng hash/MAE<4,0"
            dropped.append(record)
            print("DROP", file_name, mae_existing, mae_inpack)
            continue
        seen_hashes.add(sha)
        pending_thumbs.append(thumb)
        record["_data"] = data
        record["_canvas"] = canvas
        entries.append(record)
        print(file_name, len(data), "mae", round(mae_existing, 2),
              round(mae_inpack, 2) if mae_inpack else None)

    OUT_DIR.mkdir(parents=True, exist_ok=True)
    zip_path = OUT_DIR / ZIP_NAME
    with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED) as zf:
        for e in entries:
            zf.writestr(e["file"], e["_data"])
    # Contact sheet nền sáng/tối xen kẽ hàng + nhãn biểu cảm/tên.
    cols, cell, label_h = 8, 192, 30
    rows = (len(entries) + cols - 1) // cols
    contact = Image.new(
        "RGB", (cols * cell, rows * (cell + label_h)),
        (240, 240, 240))
    draw = ImageDraw.Draw(contact)
    label_font = ImageFont.truetype(FONT, 15)
    for i, e in enumerate(entries):
        x = (i % cols) * cell
        y = (i // cols) * (cell + label_h)
        if (i // cols) % 2:
            draw.rectangle(
                [x, y, x + cell, y + cell + label_h],
                fill=(45, 45, 55))
        thumb = e["_canvas"].resize((cell, cell), Image.LANCZOS)
        contact.paste(thumb, (x, y), thumb)
        label = f"{e['emotion']}/{e['name']}"
        color = (255, 255, 255) if (i // cols) % 2 else (20, 20, 20)
        draw.text((x + 4, y + cell + 5), label,
                  font=label_font, fill=color)
    contact_path = OUT_DIR / CONTACT_NAME
    contact.save(contact_path, "PNG", optimize=True)

    for e in entries:
        del e["_data"], e["_canvas"]
    manifest = {
        "pack": "Động vật biểu cảm v3.1 (import trực tiếp)",
        "group_name_suggested": "Động vật biểu cảm",
        "zip": ZIP_NAME,
        "contact_sheet": CONTACT_NAME,
        "count": len(entries),
        "dropped": dropped,
        "existing_checked": {
            "bundled": n_bundled,
            "downloadable": n_downloadable,
            "total": n_bundled + n_downloadable,
            "mae_threshold": 4.0,
        },
        "stickers": entries,
    }
    (ROOT / "import-manifest.json").write_text(
        json.dumps(manifest, ensure_ascii=False, indent=1))
    emotions = {}
    for e in entries:
        emotions[e["emotion"]] = emotions.get(e["emotion"], 0) + 1
    print("count", len(entries), "dropped", len(dropped))
    print("emotions", emotions)
    print("zip", zip_path, zip_path.stat().st_size)
    print("contact", contact_path, contact_path.stat().st_size)


if __name__ == "__main__":
    main()
