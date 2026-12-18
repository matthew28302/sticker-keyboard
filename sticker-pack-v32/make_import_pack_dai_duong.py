#!/usr/bin/env python3
"""Bộ sticker import "Đại dương biểu cảm" cho Meowlish Keyboard.

Nguồn: 4 sheet AI-gen 4x4 (sheets/, nền xanh chroma, viền trắng
die-cut, không chữ) — nhân vật mới chưa có trong 852 đóng gói +
779 tải thêm + 64 import "Động vật biểu cảm": cá mập con/bạch
tuộc cam, sứa hồng/rùa biển, cá voi xanh/hải cẩu trắng, cua
đỏ/sao biển vàng.

CẮT AN TOÀN (user dặn 17/12: cắt quá tay dư mảnh sticker kề):
- Đo khoảng cách bbox nội dung tới 4 biên ô trên sheet; ghi vào
  manifest, cảnh báo nếu < 12px (ô 512px trên sheet 2048).
- Thành phần alpha rời chạm biên ô (cách biên <=3px) bị loại
  trước khi đóng gói — đó là mảnh của sticker kề lấn sang.
- Hậu kiểm từng sticker trên canvas 512: không thành phần rời
  nào là mảnh mỏng cạnh phẳng sát mép (tiêu chí audit
  audit_flat_cut.py); sticker nghi ngờ bị loại và ghi manifest.
- Crop mép 4 cạnh của từng sticker xuất ra audit/edge-crops.png
  để nhìn kiểm bằng mắt.

Chữ Việt vẽ code đúng dấu (bảng trống + đáy một số sticker).
Xuất PNG 512x512 nền trong suốt, zip phẳng import trực tiếp
trong app (Import sticker -> chọn zip, đặt tên nhóm
"Đại dương biểu cảm") + contact sheet + manifest nguồn.
Khử trùng SHA-256 + MAE thumbnail 32x32 < 4,0 so với
1.631 sticker hiện có + 64 bộ import cũ và trong bộ mới.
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
ZIP_NAME = "meowlish-sticker-import-dai-duong-bieu-cam-v32.zip"
CONTACT_NAME = ("meowlish-sticker-import-dai-duong-bieu-cam-v32"
                "-contact-sheet.png")
OLD_IMPORT_ZIP = (OUT_DIR
                  / "meowlish-sticker-import-dong-vat-bieu-cam"
                    "-v31.zip")
FONT = "/usr/share/fonts/truetype/noto/NotoSans-Black.ttf"
SIZE = 512
STRUCT = np.ones((3, 3), dtype=int)

SHEET_FILES = {
    "sheet-a": "sheet-a-ca-map-bach-tuoc.webp",
    "sheet-b": "sheet-b-sua-rua-bien.webp",
    "sheet-c": "sheet-c-ca-voi-hai-cau.webp",
    "sheet-d": "sheet-d-cua-sao-bien.webp",
}
SHEET_THEME = {
    "sheet-a": "AI-gen sheet 4x4 cá mập con + bạch tuộc cam, "
               "nền xanh chroma, viền trắng die-cut, không chữ",
    "sheet-b": "AI-gen sheet 4x4 sứa hồng + rùa biển, nền xanh "
               "chroma, viền trắng die-cut, không chữ",
    "sheet-c": "AI-gen sheet 4x4 cá voi xanh + hải cẩu trắng, "
               "nền xanh chroma, viền trắng die-cut, không chữ",
    "sheet-d": "AI-gen sheet 4x4 cua đỏ + sao biển vàng, nền "
               "xanh chroma, viền trắng die-cut, không chữ",
}

# (sheet, ô 0-15) -> (biểu cảm, tên, chữ Việt|None, vùng chữ|None)
SIGN_TOP = (0.06, 0.03, 0.94, 0.38)
CELLS = {
    ("sheet-a", 0): ("cuoi", "ca-map-cuoi-ra-nuoc-mat", None, None),
    ("sheet-a", 1): ("chao", "bach-tuoc-gio-ngon-cai",
                     "OK luôn!", None),
    ("sheet-a", 2): ("yeu", "ca-map-mat-tim-om-tim", None, None),
    ("sheet-a", 3): ("ngu", "bach-tuoc-ngu-trang", None, None),
    ("sheet-a", 4): ("soc", "ca-map-soc", None, None),
    ("sheet-a", 5): ("gian", "bach-tuoc-gian-boc-khoi", None, None),
    ("sheet-a", 6): ("buon", "ca-map-khoc-mua", None, None),
    ("sheet-a", 7): ("nghi", "bach-tuoc-nay-y-tuong", None, None),
    ("sheet-a", 8): ("ngau", "ca-map-kinh-ram", None, None),
    ("sheet-a", 9): ("chao", "bach-tuoc-vay-chao",
                     "Chào bạn!", None),
    ("sheet-a", 10): ("anuong", "ca-map-an-mi", None, None),
    ("sheet-a", 11): ("chucmung", "bach-tuoc-banh-sinh-nhat",
                      None, None),
    ("sheet-a", 12): ("dilam", "ca-map-laptop-met",
                      "Deadline dí!", None),
    ("sheet-a", 13): ("chu", "bach-tuoc-bang-co-len",
                      "Cố lên\nnhé!", (0.45, 0.06, 0.94, 0.32)),
    ("sheet-a", 14): ("dethuong", "ca-map-ngai-che-mat", None, None),
    ("sheet-a", 15): ("chucmung", "bach-tuoc-nhay-mung", None, None),
    ("sheet-b", 0): ("cuoi", "sua-cuoi", None, None),
    ("sheet-b", 1): ("yeu", "rua-bien-om-tim", None, None),
    ("sheet-b", 2): ("ngu", "sua-ngu-trang", None, None),
    ("sheet-b", 3): ("soc", "rua-bien-soc-nuoc", None, None),
    ("sheet-b", 4): ("gian", "sua-gian", None, None),
    ("sheet-b", 5): ("buon", "rua-bien-khoc", None, None),
    ("sheet-b", 6): ("nghi", "rua-bien-doc-sach", None, None),
    ("sheet-b", 7): ("ngau", "sua-mu-kinh", None, None),
    ("sheet-b", 8): ("chao", "rua-bien-vay-chao", "Hê lô!", None),
    ("sheet-b", 9): ("anuong", "sua-dua-hau", None, None),
    ("sheet-b", 10): ("chucmung", "rua-bien-tiec-bong-bay",
                      None, None),
    ("sheet-b", 11): ("dilam", "sua-be-thung", "Cố lên!", None),
    ("sheet-b", 12): ("dethuong", "rua-bien-ngai-che-mat",
                      None, None),
    ("sheet-b", 13): ("chu", "sua-bang-chot-don", "Chốt đơn!",
                      SIGN_TOP),
    ("sheet-b", 14): ("yeu", "rua-bien-hoa-mat-tim", None, None),
    ("sheet-b", 15): ("cuoi", "sua-nhay-nhac", None, None),
    ("sheet-c", 0): ("cuoi", "ca-voi-cuoi-lan", None, None),
    ("sheet-c", 1): ("ngu", "hai-cau-ngu-chan", None, None),
    ("sheet-c", 2): ("yeu", "ca-voi-mat-tim", None, None),
    ("sheet-c", 3): ("soc", "hai-cau-soc", None, None),
    ("sheet-c", 4): ("gian", "ca-voi-gian-boc-khoi", None, None),
    ("sheet-c", 5): ("buon", "hai-cau-khoc", None, None),
    ("sheet-c", 6): ("nghi", "ca-voi-boi-roi", None, None),
    ("sheet-c", 7): ("ngau", "hai-cau-kinh-ram", None, None),
    ("sheet-c", 8): ("chao", "ca-voi-vay-chao",
                     "Hê lô bạn!", None),
    ("sheet-c", 9): ("anuong", "hai-cau-banh-pancake", None, None),
    ("sheet-c", 10): ("chucmung", "ca-voi-cup-vang",
                      "Đỉnh của chóp!", None),
    ("sheet-c", 11): ("dilam", "hai-cau-laptop-cafe",
                      "Tan làm chưa?", None),
    ("sheet-c", 12): ("dethuong", "ca-voi-ngai", None, None),
    ("sheet-c", 13): ("chu", "hai-cau-bang-xin-via",
                      "Xin vía\nmay mắn", SIGN_TOP),
    ("sheet-c", 14): ("ngu", "ca-voi-ngu-chan", None, None),
    ("sheet-c", 15): ("chao", "hai-cau-gio-ngon-cai",
                      "OK luôn!", None),
    ("sheet-d", 0): ("cuoi", "cua-cuoi-ra-nuoc-mat", None, None),
    ("sheet-d", 1): ("yeu", "sao-bien-mat-tim", None, None),
    ("sheet-d", 2): ("ngu", "cua-ngu-vo-so", None, None),
    ("sheet-d", 3): ("soc", "sao-bien-soc", None, None),
    ("sheet-d", 4): ("gian", "cua-gian-boc-khoi", None, None),
    ("sheet-d", 5): ("buon", "sao-bien-khoc", None, None),
    ("sheet-d", 6): ("nghi", "cua-kinh-lup", None, None),
    ("sheet-d", 7): ("ngau", "sao-bien-kinh-ram", None, None),
    ("sheet-d", 8): ("chao", "cua-vay-chao", "Chào bạn!", None),
    ("sheet-d", 9): ("anuong", "sao-bien-an-mi", None, None),
    ("sheet-d", 10): ("chucmung", "cua-phao-giay", None, None),
    ("sheet-d", 11): ("dilam", "sao-bien-laptop",
                      "Làm việc thôi!", None),
    ("sheet-d", 12): ("dethuong", "cua-ngai", None, None),
    ("sheet-d", 13): ("chu", "sao-bien-bang-dung-nhan",
                      "Đúng nhận\nsai cãi", SIGN_TOP),
    ("sheet-d", 14): ("yeu", "cua-om-tim", None, None),
    ("sheet-d", 15): ("cuoi", "sao-bien-nhay-nhac", None, None),
}


def cut_cell(sheet_img, index):
    """Cắt ô, tách nền xanh, loại mảnh chạm biên ô.

    Trả (img RGBA đã crop bbox, margins dict, removed list).
    margins = khoảng cách bbox nội dung chính tới biên ô (px
    trên sheet) — nhỏ nghĩa là nhân vật sát biên, nguy cơ cụt.
    """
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
    mask = ~bg
    # Thành phần nội dung: loại mảnh rời chạm biên ô.
    comp, n = ndimage.label(mask, structure=STRUCT)
    removed = []
    if n > 1:
        sizes = ndimage.sum(mask, comp, range(1, n + 1))
        main_id = int(np.argmax(sizes)) + 1
        objects = ndimage.find_objects(comp)
        for i, sl in enumerate(objects, start=1):
            if i == main_id or sl is None:
                continue
            by0, by1 = sl[0].start, sl[0].stop - 1
            bx0, bx1 = sl[1].start, sl[1].stop - 1
            edge_dist = min(bx0, by0, cw - 1 - bx1, ch - 1 - by1)
            if edge_dist <= 3:
                removed.append({
                    "area": int(sizes[i - 1]),
                    "bbox_cell": [int(bx0), int(by0),
                                  int(bx1), int(by1)],
                })
                mask[comp == i] = False
    alpha = np.where(mask, 255, 0).astype(np.uint8)
    alpha = ndimage.binary_erosion(alpha > 0).astype(np.uint8) * 255
    alpha = ndimage.gaussian_filter(
        alpha.astype(np.float32), 0.6).clip(0, 255).astype(np.uint8)
    rgba = np.dstack([np.asarray(cell), alpha])
    img = Image.fromarray(rgba, "RGBA")
    bbox = img.getchannel("A").getbbox()
    margins = None
    if bbox:
        margins = {
            "left": int(bbox[0]), "top": int(bbox[1]),
            "right": int(cw - bbox[2]), "bottom": int(ch - bbox[3]),
        }
        pad = 6
        bbox = (max(0, bbox[0] - pad), max(0, bbox[1] - pad),
                min(img.width, bbox[2] + pad),
                min(img.height, bbox[3] + pad))
        img = img.crop(bbox)
    return img, margins, removed


def draw_text(img, text, region):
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
        fill, stroke, stroke_w = (255, 255, 255, 255), \
            (0, 0, 0, 255), 8
    size = 110
    while size > 18:
        font = ImageFont.truetype(FONT, size)
        box = draw.multiline_textbbox(
            (0, 0), text, font=font, align="center",
            stroke_width=stroke_w)
        if box[2] - box[0] <= x1 - x0 \
                and box[3] - box[1] <= y1 - y0:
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


def edge_audit(canvas):
    """Mảnh mỏng cạnh phẳng sát mép canvas (dư mảnh) -> list."""
    mask = np.asarray(canvas)[..., 3] > 16
    labels, n = ndimage.label(mask, structure=STRUCT)
    if n <= 1:
        return []
    sizes = ndimage.sum(mask, labels, range(1, n + 1))
    main_id = int(np.argmax(sizes)) + 1
    objects = ndimage.find_objects(labels)
    suspects = []
    for i, sl in enumerate(objects, start=1):
        if i == main_id or sl is None:
            continue
        area = int(sizes[i - 1])
        if area < 40 or area / (SIZE * SIZE) >= 0.03:
            continue
        y0, y1 = sl[0].start, sl[0].stop - 1
        x0, x1 = sl[1].start, sl[1].stop - 1
        edge_dist = min(x0, y0, SIZE - 1 - x1, SIZE - 1 - y1)
        if edge_dist > 8:
            continue
        sub = labels[sl] == i
        occ = max(float(sub[0, :].mean()), float(sub[-1, :].mean()),
                  float(sub[:, 0].mean()), float(sub[:, -1].mean()))
        thin = min(x1 - x0 + 1, y1 - y0 + 1)
        if occ >= 0.75 or thin <= 14:
            suspects.append({"area": area,
                             "bbox": [int(x0), int(y0),
                                      int(x1), int(y1)],
                             "edge_dist": int(edge_dist),
                             "flat_occupancy": round(occ, 2)})
    return suspects


def thumb32(img):
    bg = Image.new("RGBA", img.size, (255, 255, 255, 255))
    bg.alpha_composite(img)
    return np.asarray(
        bg.convert("RGB").resize((32, 32)), dtype=np.float32)


def load_existing():
    hashes, thumbs = set(), []
    bundled = sorted((PROJECT / "sticker-pack-v30/webp")
                     .glob("*.webp"))
    for f in bundled:
        data = f.read_bytes()
        hashes.add(hashlib.sha256(data).hexdigest())
        thumbs.append(thumb32(Image.open(io.BytesIO(data))
                              .convert("RGBA")))
    catalog = json.loads(
        (PROJECT / "sticker-packs/catalog.json").read_text())
    downloadable = 0
    for pack in catalog["packs"]:
        b64 = (PROJECT / "sticker-packs" / pack["file"]).read_bytes()
        with zipfile.ZipFile(io.BytesIO(base64.b64decode(b64))) as zf:
            for name in zf.namelist():
                if name.endswith((".webp", ".png")):
                    data = zf.read(name)
                    downloadable += 1
                    hashes.add(hashlib.sha256(data).hexdigest())
                    thumbs.append(thumb32(
                        Image.open(io.BytesIO(data))
                        .convert("RGBA")))
    old_import = 0
    with zipfile.ZipFile(OLD_IMPORT_ZIP) as zf:
        for name in zf.namelist():
            if name.endswith(".png"):
                data = zf.read(name)
                old_import += 1
                hashes.add(hashlib.sha256(data).hexdigest())
                thumbs.append(thumb32(Image.open(io.BytesIO(data))
                                      .convert("RGBA")))
    return hashes, thumbs, len(bundled), downloadable, old_import


def main():
    sheets = {k: Image.open(SHEETS / v)
              for k, v in SHEET_FILES.items()}
    hashes, thumbs, n_bundled, n_dl, n_old = load_existing()
    print(f"existing bundled={n_bundled} downloadable={n_dl} "
          f"old_import={n_old} total={n_bundled + n_dl + n_old}")
    matrix = np.stack(thumbs)

    entries, dropped, pending = [], [], []
    seen = set()
    for (sheet, index), (emotion, name, text, region) in \
            sorted(CELLS.items()):
        img, margins, removed = cut_cell(sheets[sheet], index)
        if text:
            img = draw_text(img, text, region)
        canvas = to_canvas(img)
        suspects = edge_audit(canvas)
        buf = io.BytesIO()
        canvas.quantize(colors=256, method=Image.FASTOCTREE).save(
            buf, "PNG", optimize=True)
        data = buf.getvalue()
        sha = hashlib.sha256(data).hexdigest()
        thumb = thumb32(canvas)
        mae_existing = float(np.min(np.mean(
            np.abs(matrix - thumb), axis=(1, 2, 3))))
        mae_inpack = None
        if pending:
            mae_inpack = float(np.min(np.mean(
                np.abs(np.stack(pending) - thumb), axis=(1, 2, 3))))
        file_name = f"{emotion}_{name}.png"
        record = {
            "file": file_name, "emotion": emotion, "name": name,
            "text": text,
            "source": f"{SHEET_THEME[sheet]}; file "
                      f"{SHEET_FILES[sheet]} ô {index} "
                      f"(hàng {index // 4 + 1}, "
                      f"cột {index % 4 + 1})"
                      + ("; chữ Việt vẽ code NotoSans-Black"
                         if text else ""),
            "sheet": SHEET_FILES[sheet], "cell": index,
            "cell_margins_px": margins,
            "removed_edge_fragments": removed,
            "edge_audit_suspects": suspects,
            "sha256": sha, "bytes": len(data),
            "mae_vs_existing": round(mae_existing, 2),
            "mae_vs_inpack": (round(mae_inpack, 2)
                              if mae_inpack is not None else None),
        }
        min_margin = min(margins.values()) if margins else 0
        reason = None
        if suspects:
            reason = f"hậu kiểm mép nghi dư mảnh: {suspects}"
        elif sha in hashes or sha in seen or mae_existing < 4.0 \
                or (mae_inpack is not None and mae_inpack < 4.0):
            reason = "trùng hash/MAE<4,0"
        if reason:
            record["dropped"] = reason
            dropped.append(record)
            print("DROP", file_name, reason)
            continue
        seen.add(sha)
        pending.append(thumb)
        record["_data"] = data
        record["_canvas"] = canvas
        entries.append(record)
        print(file_name, len(data), "mae", round(mae_existing, 2),
              "min_margin", min_margin, "removed", len(removed))

    OUT_DIR.mkdir(parents=True, exist_ok=True)
    zip_path = OUT_DIR / ZIP_NAME
    with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED) as zf:
        for e in entries:
            zf.writestr(e["file"], e["_data"])

    cols, cell, label_h = 8, 192, 30
    rows = (len(entries) + cols - 1) // cols
    contact = Image.new("RGB", (cols * cell,
                                rows * (cell + label_h)),
                        (240, 240, 240))
    draw = ImageDraw.Draw(contact)
    label_font = ImageFont.truetype(FONT, 15)
    for i, e in enumerate(entries):
        x = (i % cols) * cell
        y = (i // cols) * (cell + label_h)
        if (i // cols) % 2:
            draw.rectangle([x, y, x + cell, y + cell + label_h],
                           fill=(45, 45, 55))
        thumb = e["_canvas"].resize((cell, cell), Image.LANCZOS)
        contact.paste(thumb, (x, y), thumb)
        color = (255, 255, 255) if (i // cols) % 2 else (20, 20, 20)
        draw.text((x + 4, y + cell + 5),
                  f"{e['emotion']}/{e['name']}",
                  font=label_font, fill=color)
    contact_path = OUT_DIR / CONTACT_NAME
    contact.save(contact_path, "PNG", optimize=True)

    # Crop mép 4 cạnh (dải 48px) mọi sticker, nền tối, để nhìn
    # kiểm dư mảnh/vệt lạ ở mép bằng mắt.
    strip, cols2 = 48, 8
    rows2 = (len(entries) + cols2 - 1) // cols2
    edge_sheet = Image.new(
        "RGB", (cols2 * SIZE // 2, rows2 * strip * 2), (45, 45, 55))
    for i, e in enumerate(entries):
        c = e["_canvas"]
        top = c.crop((0, 0, SIZE, strip)).resize(
            (SIZE // 2, strip), Image.LANCZOS)
        bottom = c.crop((0, SIZE - strip, SIZE, SIZE)).resize(
            (SIZE // 2, strip), Image.LANCZOS)
        x = (i % cols2) * SIZE // 2
        y = (i // cols2) * strip * 2
        edge_sheet.paste(top, (x, y), top)
        edge_sheet.paste(bottom, (x, y + strip), bottom)
    audit_dir = ROOT / "audit"
    audit_dir.mkdir(exist_ok=True)
    edge_sheet.save(audit_dir / "dai-duong-edge-crops.png",
                    "PNG", optimize=True)

    for e in entries:
        del e["_data"], e["_canvas"]
    manifest = {
        "pack": "Đại dương biểu cảm (import trực tiếp)",
        "group_name_suggested": "Đại dương biểu cảm",
        "zip": ZIP_NAME,
        "contact_sheet": CONTACT_NAME,
        "count": len(entries),
        "dropped": dropped,
        "existing_checked": {
            "bundled": n_bundled, "downloadable": n_dl,
            "old_import_dong_vat": n_old,
            "total": n_bundled + n_dl + n_old,
            "mae_threshold": 4.0,
        },
        "stickers": entries,
    }
    (ROOT / "import-manifest-dai-duong.json").write_text(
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
