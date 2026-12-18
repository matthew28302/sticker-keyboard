#!/usr/bin/env python3
"""Sửa 52 sticker lỗi mép theo audit độc lập của tester
(~/workspace/sticker-keyboard-review/audit-sticker-edge-
fragments.md, 17/12/2026): 49 dư mảnh sticker kề + 3 cắt cụt.

Cách sửa:
- Dư mảnh: xóa đúng thành phần alpha rời khớp bbox tester ghi,
  crop bbox nội dung còn lại, refit căn giữa canvas với lề như
  pipeline gốc (đóng gói 384 lề 4, Cinnamoroll 512 hộp 456,
  import 512 lề 4). Nhân vật/chữ/hiệu ứng của chính sticker
  giữ nguyên pixel (chỉ đổi tỉ lệ/ vị trí rất nhẹ khi refit).
- Cắt cụt vật của mình mà còn sheet nguồn (ai-meo-dzo-dzo,
  ai-meo-bang-dung-nhan, ai-gau-truc-kinh-ram, ngu_cao-ngu-
  ngap): cắt lại từ sheet với cửa sổ rộng hơn ô 80px mỗi phía,
  giữ thành phần chính + hiệu ứng rời trong ô, loại mọi thành
  phần chạm biên cửa sổ rộng (mảnh/nhân vật ô kề), vẽ lại chữ
  Việt đúng như pipeline gốc.
- dudu-dudu-14 (không sheet): refit thu nhỏ để đầu kèn không
  còn dính mép khung.

Cập nhật đồng bộ: sticker-pack-v30/webp + assets stickers-b64
+ sticker-pack-v30/manifest.json; cinnamoroll.zip.b64 (entry
khác giữ nguyên byte, pack.json cập nhật) + catalog.json +
StickerPackCatalog.kt (version 1 -> 2 để app báo cập nhật bộ,
bytes/SHA khớp) + cinnamoroll-manifest.json + preview
prev_cinnamoroll_2 (sticker ngu-tren-may đã sửa) ở cả 2 nơi;
zip import Động vật biểu cảm + contact sheet +
sticker-pack-v31/import-manifest.json.
Xuất audit/fix-report.json + audit/fixed-contact-sheet.png
(trước/sau). Không push/build/gửi user.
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
YOUR_FILES = pathlib.Path.home() / "workspace/your_files"
FONT = "/usr/share/fonts/truetype/noto/NotoSans-Black.ttf"
STRUCT = np.ones((3, 3), dtype=int)

# file -> [bbox mảnh dư tester ghi] (rỗng = chỉ cắt cụt/refit)
BUNDLED_FIX = {
    "pack30_anuong_ai-meo-an-pizza.webp": [[356, 104, 380, 239]],
    "pack30_gian_ai-meo-chi-tay-mang.webp":
        [[89, 4, 142, 16], [161, 4, 241, 17], [352, 93, 377, 223]],
    "pack30_gian_ai-meo-dam-chan.webp":
        [[4, 80, 13, 107], [4, 113, 34, 148], [4, 156, 32, 190]],
    "pack30_gian_ai-meo-doi-hon.webp":
        [[143, 4, 262, 20], [27, 86, 42, 150]],
    "pack30_yeu_ai-meo-mat-tim.webp":
        [[94, 4, 220, 19], [228, 4, 282, 8]],
    "pack30_cuoi_meme-pepe-cuoi-deu-2.webp": [[315, 221, 380, 307]],
    "pack30_dethuong_ai-meo-ngai-ngung.webp":
        [[133, 4, 155, 7], [182, 4, 264, 13]],
    "pack30_gian_ai-meo-boc-khoi.webp":
        [[129, 4, 195, 12], [196, 4, 263, 14]],
    "pack30_gian_ai-meo-cam-dep.webp": [[179, 4, 241, 25]],
    "pack30_yeu_ai-meo-om-tim.webp":
        [[116, 4, 218, 16], [228, 4, 285, 8]],
    "pack30_anuong_ai-meo-cafe-buon-ngu.webp": [[272, 4, 290, 6]],
    "pack30_anuong_ai-meo-dua-hau.webp": [[252, 4, 297, 10]],
    "pack30_anuong_ai-meo-kem.webp": [[162, 4, 220, 11]],
    "pack30_dethuong_dudu-dudu-18.webp": [[4, 38, 7, 66]],
    "pack30_yeu_ai-meo-hon-gio.webp": [[171, 4, 204, 7]],
    "pack30_yeu_ai-meo-tang-hoa.webp":
        [[376, 102, 380, 122], [377, 125, 380, 139]],
    "pack30_chu_ai-meo-bang-dung-nhan.webp": [[378, 295, 380, 304]],
    "pack30_anuong_ai-meo-dzo-dzo.webp": [],
    "pack30_chucmung_dudu-dudu-14.webp": [],
    "pack30_ngau_ai-gau-truc-kinh-ram.webp": [],
}
CINNAMOROLL_FIX = {
    "packdl_dethuong_cinnamoroll-ai-mu-dau-tay.webp":
        [[28, 331, 48, 440]],
    "packdl_yeu_cinnamoroll-ai-mat-tim-om-tim.webp":
        [[28, 214, 48, 296]],
    "packdl_anuong_cinnamoroll-ai-an-pizza.webp":
        [[28, 247, 38, 303]],
    "packdl_ngu_cinnamoroll-ai-ngap-ngu.webp": [[28, 214, 43, 290]],
    "packdl_ngu_cinnamoroll-ai-ngu-tren-trang.webp":
        [[28, 289, 39, 349]],
    "packdl_anuong_cinnamoroll-ai-uong-tra-sua.webp":
        [[481, 188, 484, 211]],
    "packdl_buon_cinnamoroll-ai-khoc-duoi-mua.webp":
        [[481, 294, 484, 321]],
    "packdl_chucmung_cinnamoroll-ai-co-vu-pompom.webp":
        [[46, 258, 51, 292]],
    "packdl_chucmung_cinnamoroll-ai-tiec-bong-bay.webp":
        [[479, 137, 484, 176]],
    "packdl_dilam_cinnamoroll-ai-deadline-di.webp":
        [[481, 156, 484, 183]],
    "packdl_dilam_cinnamoroll-ai-go-laptop.webp":
        [[28, 217, 34, 261]],
    "packdl_ngau_cinnamoroll-ai-sieu-nhan.webp":
        [[479, 218, 484, 260]],
    "packdl_ngau_cinnamoroll-ai-truot-van.webp":
        [[479, 262, 484, 297]],
    "packdl_ngu_cinnamoroll-ai-ngu-tren-may.webp":
        [[28, 278, 30, 291]],
}
IMPORT_FIX = {
    "anuong_gau-an-mi.png": [[491, 317, 508, 443]],
    "nghi_lon-boi-roi.png": [[200, 4, 338, 22], [486, 430, 494, 463]],
    "yeu_gau-mat-tim-om-tim.png":
        [[476, 132, 508, 250], [472, 285, 508, 417]],
    "buon_gau-khoc-mua.png": [[237, 4, 314, 15]],
    "chao_cao-gio-ngon-cai.png": [[4, 162, 22, 214], [4, 230, 10, 256]],
    "chucmung_lon-cup-vang.png": [[498, 391, 508, 439]],
    "ngau_koala-kinh-ram.png": [[219, 4, 314, 21]],
    "soc_gau-soc.png": [[256, 4, 348, 23]],
    "yeu_axolotl-mat-tim.png": [[4, 192, 13, 269]],
    "ngu_cao-ngu-ngap.png": [[4, 314, 12, 331]],
    "anuong_axolotl-an-mi.png": [[4, 217, 9, 267]],
    "buon_axolotl-khoc.png": [[4, 196, 9, 237]],
    "buon_koala-khoc.png": [[252, 4, 299, 10]],
    "dethuong_gau-ngai-che-mat.png":
        [[497, 139, 508, 175], [501, 256, 508, 281]],
    "gian_cao-gian-boc-khoi.png":
        [[227, 4, 278, 11], [288, 4, 335, 11]],
    "ngau_axolotl-kinh-ram.png": [[304, 4, 325, 8]],
    "ngu_koala-om-la.png": [[4, 215, 9, 241]],
    "ngu_lon-ngu-chan.png": [[502, 161, 508, 183]],
}

# Cắt lại từ sheet cửa sổ rộng: file -> (sheet path, ô, chữ, vùng)
RECUT = {
    "pack30_anuong_ai-meo-dzo-dzo.webp": (
        "sticker-pack-v30/ai-sheets/sheet2-anuong-gian.webp",
        3, "Dzô dzô!", None, 384),
    "pack30_chu_ai-meo-bang-dung-nhan.webp": (
        "sticker-pack-v30/ai-sheets/sheet3-chao-yeu-chu.webp",
        10, "Đúng nhận\nsai cãi", (0.52, 0.03, 0.97, 0.38), 384),
    "pack30_ngau_ai-gau-truc-kinh-ram.webp": (
        "sticker-pack-v30/ai-sheets/sheet4-dongvat.webp",
        8, None, None, 384),
    "ngu_cao-ngu-ngap.png": (
        "sticker-pack-v31/sheets/sheet-a-gau-cao.webp",
        3, "Ngủ đây...", None, 512),
}


def erase_fragments(img, boxes):
    """Xóa thành phần rời khớp bbox mảnh dư; trả số đã xóa."""
    arr = np.asarray(img.convert("RGBA")).copy()
    mask = arr[..., 3] > 16
    labels, n = ndimage.label(mask, structure=STRUCT)
    sizes = ndimage.sum(mask, labels, range(1, n + 1))
    main_id = int(np.argmax(sizes)) + 1
    objects = ndimage.find_objects(labels)
    erased = []
    for box in boxes:
        best, best_overlap = None, 0
        for i, sl in enumerate(objects, start=1):
            if i == main_id or sl is None:
                continue
            x0, x1 = sl[1].start, sl[1].stop - 1
            y0, y1 = sl[0].start, sl[0].stop - 1
            ox = max(0, min(x1, box[2]) - max(x0, box[0]) + 1)
            oy = max(0, min(y1, box[3]) - max(y0, box[1]) + 1)
            overlap = ox * oy
            comp_box_area = (x1 - x0 + 1) * (y1 - y0 + 1)
            if overlap > best_overlap and \
                    overlap >= 0.5 * comp_box_area:
                best, best_overlap = i, overlap
        if best is None:
            raise SystemExit(f"không tìm thấy mảnh khớp bbox {box}")
        arr[labels == best, 3] = 0
        erased.append({"bbox": box,
                       "area": int(sizes[best - 1])})
    return Image.fromarray(arr, "RGBA"), erased


def refit(img, size, max_dim):
    bbox = img.getchannel("A").getbbox()
    if not bbox:
        raise SystemExit("sticker rỗng sau khi xóa mảnh")
    pad = 2
    bbox = (max(0, bbox[0] - pad), max(0, bbox[1] - pad),
            min(img.width, bbox[2] + pad),
            min(img.height, bbox[3] + pad))
    content = img.crop(bbox)
    scale = min(max_dim / content.width, max_dim / content.height)
    resized = content.resize(
        (max(1, round(content.width * scale)),
         max(1, round(content.height * scale))), Image.LANCZOS)
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    canvas.alpha_composite(
        resized, ((size - resized.width) // 2,
                  (size - resized.height) // 2))
    return canvas


def draw_text(img, text, region, stroke_w):
    draw = ImageDraw.Draw(img)
    if region:
        x0, y0, x1, y1 = (region[0] * img.width,
                          region[1] * img.height,
                          region[2] * img.width,
                          region[3] * img.height)
        fill, stroke, sw = (30, 30, 30, 255), None, 0
    else:
        x0, y0, x1, y1 = (img.width * 0.03, img.height * 0.80,
                          img.width * 0.97, img.height * 0.99)
        fill, stroke, sw = (255, 255, 255, 255), (0, 0, 0, 255), \
            stroke_w
    size = 110
    while size > 18:
        font = ImageFont.truetype(FONT, size)
        box = draw.multiline_textbbox(
            (0, 0), text, font=font, align="center", stroke_width=sw)
        if box[2] - box[0] <= x1 - x0 and box[3] - box[1] <= y1 - y0:
            break
        size -= 4
    font = ImageFont.truetype(FONT, size)
    box = draw.multiline_textbbox(
        (0, 0), text, font=font, align="center", stroke_width=sw)
    tx = x0 + (x1 - x0 - (box[2] - box[0])) / 2 - box[0]
    ty = y0 + (y1 - y0 - (box[3] - box[1])) / 2 - box[1]
    draw.multiline_text((tx, ty), text, font=font, fill=fill,
                        align="center", stroke_width=sw,
                        stroke_fill=stroke)
    return img


def recut_wide(sheet_path, index, text, region, size):
    """Cắt lại ô với cửa sổ rộng +80px, loại mảnh chạm biên
    cửa sổ (ô kề), giữ nhân vật chính + hiệu ứng trong ô."""
    sheet = Image.open(PROJECT / sheet_path)
    w, h = sheet.size
    cw, ch = w // 4, h // 4
    cx0, cy0 = (index % 4) * cw, (index // 4) * ch
    expand = 80
    x0, y0 = max(0, cx0 - expand), max(0, cy0 - expand)
    x1, y1 = min(w, cx0 + cw + expand), min(h, cy0 + ch + expand)
    win = sheet.crop((x0, y0, x1, y1)).convert("RGB")
    arr = np.asarray(win).astype(np.int16)
    r, g, b = arr[..., 0], arr[..., 1], arr[..., 2]
    blue = (b > 150) & (b - r > 90) & (b - g > 40)
    labels, _ = ndimage.label(blue)
    edge_labels = set(np.unique(np.concatenate([
        labels[0, :], labels[-1, :], labels[:, 0], labels[:, -1],
    ]))) - {0}
    mask = ~np.isin(labels, list(edge_labels))
    comp, n = ndimage.label(mask, structure=STRUCT)
    sizes = ndimage.sum(mask, comp, range(1, n + 1))
    # Nhân vật chính: thành phần lớn nhất có tâm trong ô gốc.
    objects = ndimage.find_objects(comp)
    main_id, main_size = None, -1
    for i, sl in enumerate(objects, start=1):
        cy = (sl[0].start + sl[0].stop) / 2 + y0
        cx = (sl[1].start + sl[1].stop) / 2 + x0
        if cx0 <= cx < cx0 + cw and cy0 <= cy < cy0 + ch \
                and sizes[i - 1] > main_size:
            main_id, main_size = i, sizes[i - 1]
    removed = []
    for i, sl in enumerate(objects, start=1):
        if i == main_id:
            continue
        by0, by1 = sl[0].start, sl[0].stop - 1
        bx0, bx1 = sl[1].start, sl[1].stop - 1
        touches = bx0 <= 2 or by0 <= 2 or bx1 >= win.width - 3 \
            or by1 >= win.height - 3
        # Hiệu ứng của mình nằm trong ô gốc (mở rộng 40px).
        cx = (bx0 + bx1) / 2 + x0
        cy = (by0 + by1) / 2 + y0
        inside = cx0 - 40 <= cx < cx0 + cw + 40 \
            and cy0 - 40 <= cy < cy0 + ch + 40
        if touches or not inside:
            removed.append({"area": int(sizes[i - 1]),
                            "bbox_window": [int(bx0), int(by0),
                                            int(bx1), int(by1)]})
            mask[comp == i] = False
    alpha = np.where(mask, 255, 0).astype(np.uint8)
    alpha = ndimage.binary_erosion(alpha > 0).astype(np.uint8) * 255
    alpha = ndimage.gaussian_filter(
        alpha.astype(np.float32), 0.6).clip(0, 255).astype(np.uint8)
    img = Image.fromarray(
        np.dstack([np.asarray(win), alpha]), "RGBA")
    bbox = img.getchannel("A").getbbox()
    pad = 6
    bbox = (max(0, bbox[0] - pad), max(0, bbox[1] - pad),
            min(img.width, bbox[2] + pad),
            min(img.height, bbox[3] + pad))
    img = img.crop(bbox)
    if text:
        img = draw_text(img, text, region,
                        7 if size == 384 else 8)
    return refit(img, size, size - 8), removed


def write_b64(path, data):
    text = base64.encodebytes(data).decode()
    path.write_text(text)
    return len(text.encode())


def main():
    report = {"bundled": [], "cinnamoroll": [], "import": []}
    before_after = []

    # --- Đóng gói 20 ---
    manifest_path = PROJECT / "sticker-pack-v30/manifest.json"
    bundled_manifest = json.loads(manifest_path.read_text())
    by_file = {e["file"]: e for e in bundled_manifest}
    for name, boxes in BUNDLED_FIX.items():
        path = PROJECT / "sticker-pack-v30/webp" / name
        before = Image.open(path).convert("RGBA")
        if name in RECUT:
            sheet, cell, text, region, size = RECUT[name]
            after, removed = recut_wide(sheet, cell, text, region,
                                        size)
            method = "cắt lại sheet cửa sổ rộng"
            erased = removed
        else:
            cleaned, erased = erase_fragments(before, boxes)
            after = refit(cleaned, 384, 376)
            method = "xóa mảnh + refit" if boxes else "refit"
        buf = io.BytesIO()
        after.save(buf, "WEBP", quality=88, method=6)
        data = buf.getvalue()
        path.write_bytes(data)
        write_b64(PROJECT / "app/src/main/assets/stickers-b64"
                  / (name + ".b64"), data)
        entry = by_file[name]
        entry["bytes"] = len(data)
        entry["sha256"] = hashlib.sha256(data).hexdigest()
        report["bundled"].append({
            "file": name, "method": method, "erased": erased,
            "bytes": len(data), "sha256": entry["sha256"]})
        before_after.append((f"bundled/{name}", before, after))
        print("bundled", name, method, len(data))
    manifest_path.write_text(json.dumps(
        bundled_manifest, ensure_ascii=False, indent=1))

    # --- Cinnamoroll 14 ---
    packs_dir = PROJECT / "sticker-packs"
    zip_b64_path = packs_dir / "cinnamoroll.zip.b64"
    with zipfile.ZipFile(io.BytesIO(base64.b64decode(
            zip_b64_path.read_bytes()))) as zf:
        entries = {n: zf.read(n) for n in zf.namelist()}
        order = zf.namelist()
    pack_json = json.loads(entries["pack.json"])
    fixed_canvases = {}
    for name, boxes in CINNAMOROLL_FIX.items():
        before = Image.open(io.BytesIO(entries[name])).convert("RGBA")
        cleaned, erased = erase_fragments(before, boxes)
        after = refit(cleaned, 512, 456)
        fixed_canvases[name] = after
        buf = io.BytesIO()
        after.save(buf, "WEBP", quality=71, method=4)
        data = buf.getvalue()
        entries[name] = data
        for s in pack_json["stickers"]:
            if s["file"] == name:
                s["bytes"] = len(data)
                s["sha256"] = hashlib.sha256(data).hexdigest()
        report["cinnamoroll"].append({
            "file": name, "method": "xóa mảnh + refit",
            "erased": erased, "bytes": len(data),
            "sha256": hashlib.sha256(data).hexdigest()})
        before_after.append((f"cinnamoroll/{name}", before, after))
        print("cinnamoroll", name, len(data))
    pack_json["version"] = 2
    entries["pack.json"] = json.dumps(
        pack_json, ensure_ascii=False, indent=1).encode()
    zip_buf = io.BytesIO()
    with zipfile.ZipFile(zip_buf, "w", zipfile.ZIP_DEFLATED) as zf:
        for name in order:
            zf.writestr(name, entries[name])
    b64_len = write_b64(zip_b64_path, zip_buf.getvalue())
    zip_sha = hashlib.sha256(zip_b64_path.read_bytes()).hexdigest()
    print("cinnamoroll zip.b64", b64_len, zip_sha)
    assert b64_len <= 1_950_000

    catalog_path = packs_dir / "catalog.json"
    catalog = json.loads(catalog_path.read_text())
    for pack in catalog["packs"]:
        if pack["id"] == "cinnamoroll":
            pack["version"] = 2
            pack["bytes"] = b64_len
            pack["sha256"] = zip_sha
    catalog_path.write_text(json.dumps(
        catalog, ensure_ascii=False, indent=1))

    kt_path = (PROJECT / "app/src/main/java/com/meowlish"
               "/stickerkeyboard/stickers/StickerPackCatalog.kt")
    kt = kt_path.read_text()
    old_sha = "becf5bd7fab756b747f73219cb1ed0cee78d885e8ab0ba07b" \
              "10b346e6b9f92cb"
    assert old_sha in kt and "1945077L" in kt
    kt = kt.replace(old_sha, zip_sha).replace(
        "1945077L", f"{b64_len}L")
    # version = 1 của riêng cinnamoroll (entry đầu tiên)
    idx = kt.index('id = "cinnamoroll"')
    v_idx = kt.index("version = 1,", idx)
    kt = kt[:v_idx] + "version = 2," + kt[v_idx + len("version = 1,"):]
    kt_path.write_text(kt)

    cin_manifest_path = (PROJECT / "sticker-pack-v30"
                         / "cinnamoroll-manifest.json")
    cin_manifest = json.loads(cin_manifest_path.read_text())
    cin_manifest["version"] = 2
    cin_manifest["zip_b64_bytes"] = b64_len
    cin_manifest["zip_b64_sha256"] = zip_sha
    fixed_by_name = {r["file"]: r for r in report["cinnamoroll"]}
    for s in cin_manifest["stickers"]:
        if s["file"] in fixed_by_name:
            s["bytes"] = fixed_by_name[s["file"]]["bytes"]
            s["sha256"] = fixed_by_name[s["file"]]["sha256"]
    cin_manifest_path.write_text(json.dumps(
        cin_manifest, ensure_ascii=False, indent=1))

    # Preview ngu-tren-may (prev_cinnamoroll_2) ở 2 nơi.
    preview_canvas = fixed_canvases[
        "packdl_ngu_cinnamoroll-ai-ngu-tren-may.webp"]
    prev = preview_canvas.resize((160, 160), Image.LANCZOS)
    buf = io.BytesIO()
    prev.save(buf, "WEBP", quality=82, method=4)
    for p in (PROJECT / "app/src/main/assets/pack-previews-b64"
              / "prev_cinnamoroll_2.webp.b64",
              packs_dir / "previews/prev_cinnamoroll_2.webp.b64"):
        write_b64(p, buf.getvalue())
    print("preview prev_cinnamoroll_2 regenerated")

    # --- Import Động vật biểu cảm 18 ---
    import_zip = (YOUR_FILES
                  / "meowlish-sticker-import-dong-vat-bieu-cam"
                    "-v31.zip")
    with zipfile.ZipFile(import_zip) as zf:
        import_entries = {n: zf.read(n) for n in zf.namelist()}
        import_order = zf.namelist()
    canvases = {}
    for name in import_order:
        canvases[name] = Image.open(
            io.BytesIO(import_entries[name])).convert("RGBA")
    for name, boxes in IMPORT_FIX.items():
        before = canvases[name]
        if name in RECUT:
            sheet, cell, text, region, size = RECUT[name]
            after, removed = recut_wide(sheet, cell, text, region,
                                        size)
            method = "cắt lại sheet cửa sổ rộng"
            erased = removed
        else:
            cleaned, erased = erase_fragments(before, boxes)
            after = refit(cleaned, 512, 504)
            method = "xóa mảnh + refit"
        canvases[name] = after
        buf = io.BytesIO()
        after.quantize(colors=256, method=Image.FASTOCTREE).save(
            buf, "PNG", optimize=True)
        data = buf.getvalue()
        import_entries[name] = data
        report["import"].append({
            "file": name, "method": method, "erased": erased,
            "bytes": len(data),
            "sha256": hashlib.sha256(data).hexdigest()})
        before_after.append((f"import/{name}", before, after))
        print("import", name, method, len(data))
    with zipfile.ZipFile(import_zip, "w",
                         zipfile.ZIP_DEFLATED) as zf:
        for name in import_order:
            zf.writestr(name, import_entries[name])
    print("import zip", import_zip.stat().st_size)

    # Contact sheet import sinh lại (thứ tự manifest cũ).
    imp_manifest_path = (PROJECT / "sticker-pack-v31"
                         / "import-manifest.json")
    imp_manifest = json.loads(imp_manifest_path.read_text())
    fixed_import = {r["file"]: r for r in report["import"]}
    for s in imp_manifest["stickers"]:
        if s["file"] in fixed_import:
            s["bytes"] = fixed_import[s["file"]]["bytes"]
            s["sha256"] = fixed_import[s["file"]]["sha256"]
            s["edge_fix_v32"] = fixed_import[s["file"]]["method"]
    imp_manifest_path.write_text(json.dumps(
        imp_manifest, ensure_ascii=False, indent=1))
    cols, cell, label_h = 8, 192, 30
    stickers = imp_manifest["stickers"]
    rows = (len(stickers) + cols - 1) // cols
    contact = Image.new("RGB", (cols * cell,
                                rows * (cell + label_h)),
                        (240, 240, 240))
    draw = ImageDraw.Draw(contact)
    label_font = ImageFont.truetype(FONT, 15)
    for i, s in enumerate(stickers):
        x = (i % cols) * cell
        y = (i // cols) * (cell + label_h)
        if (i // cols) % 2:
            draw.rectangle([x, y, x + cell, y + cell + label_h],
                           fill=(45, 45, 55))
        thumb = canvases[s["file"]].resize((cell, cell),
                                           Image.LANCZOS)
        contact.paste(thumb, (x, y), thumb)
        color = (255, 255, 255) if (i // cols) % 2 else (20, 20, 20)
        draw.text((x + 4, y + cell + 5),
                  f"{s['emotion']}/{s['name']}",
                  font=label_font, fill=color)
    contact_path = (YOUR_FILES
                    / "meowlish-sticker-import-dong-vat-bieu-cam"
                      "-v31-contact-sheet.png")
    contact.save(contact_path, "PNG", optimize=True)
    print("import contact", contact_path.stat().st_size)

    # Contact sheet trước/sau 52 sticker.
    cell2, label2, cols2 = 192, 26, 6
    rows2 = (len(before_after) + cols2 - 1) // cols2
    sheet_img = Image.new(
        "RGB", (cols2 * cell2 * 2, rows2 * (cell2 + label2)),
        (45, 45, 55))
    d2 = ImageDraw.Draw(sheet_img)
    f2 = ImageFont.truetype(FONT, 13)
    for i, (label, before, after) in enumerate(before_after):
        x = (i % cols2) * cell2 * 2
        y = (i // cols2) * (cell2 + label2)
        for j, im in enumerate((before, after)):
            thumb = im.resize((cell2, cell2), Image.LANCZOS)
            sheet_img.paste(thumb, (x + j * cell2, y), thumb)
        d2.text((x + 4, y + cell2 + 4), label[:58],
                font=f2, fill=(255, 255, 255))
    audit_dir = ROOT / "audit"
    audit_dir.mkdir(exist_ok=True)
    sheet_img.save(audit_dir / "fixed-before-after.png",
                   "PNG", optimize=True)
    (audit_dir / "fix-report.json").write_text(json.dumps(
        report, ensure_ascii=False, indent=1))
    print("fixed total", sum(len(v) for v in report.values()))


if __name__ == "__main__":
    main()
