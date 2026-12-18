#!/usr/bin/env python3
"""Phân tích vòng 3: cạnh cắt phẳng của thành phần alpha.

Mảnh dư của sticker kề bị biên ô lưới cắt nên có một cạnh
thẳng đứng/ngang mà alpha lấp gần kín chiều dài cạnh đó.
Tim/sao/chữ/nhân vật phụ hợp lệ có mọi cạnh cong/khuyết.
Đo cho từng thành phần rời (không phải chính) và cả thành
phần chính (cắt cụt tai/chân): độ đầy (occupancy) của 4 cạnh
bbox. Nghi phạm khi cạnh ngoài (hướng ra mép khung gần nhất
hoặc vượt bbox chính) đầy >=0,65 và dài >=18px, diện tích
thành phần <12% canvas (mảnh, không phải nhân vật thứ hai
trọn vẹn — nhân vật phụ bị cắt cụt cũng sẽ lộ cạnh phẳng).
"""
import base64
import io
import json
import pathlib
import zipfile

import numpy as np
from PIL import Image
from scipy import ndimage

ROOT = pathlib.Path(__file__).resolve().parent
PROJECT = ROOT.parent
IMPORT_ZIP = (pathlib.Path.home() / "workspace/your_files"
              / "meowlish-sticker-import-dong-vat-bieu-cam-v31.zip")
STRUCT = np.ones((3, 3), dtype=int)


def side_occupancy(comp_mask, sl):
    sub = comp_mask[sl]
    return {
        "top": float(sub[0, :].mean()),
        "bottom": float(sub[-1, :].mean()),
        "left": float(sub[:, 0].mean()),
        "right": float(sub[:, -1].mean()),
    }


def analyze(img):
    rgba = img.convert("RGBA")
    w, h = rgba.size
    mask = np.asarray(rgba)[..., 3] > 16
    labels, n = ndimage.label(mask, structure=STRUCT)
    if n == 0:
        return []
    sizes = ndimage.sum(mask, labels, range(1, n + 1))
    main_id = int(np.argmax(sizes)) + 1
    objects = ndimage.find_objects(labels)
    out = []
    for i, sl in enumerate(objects, start=1):
        if sl is None:
            continue
        area = int(sizes[i - 1])
        if area < max(18, int(0.0004 * w * h)):
            continue
        y0, y1 = sl[0].start, sl[0].stop - 1
        x0, x1 = sl[1].start, sl[1].stop - 1
        bw, bh = x1 - x0 + 1, y1 - y0 + 1
        occ = side_occupancy(labels == i, sl)
        side_len = {"top": bw, "bottom": bw,
                    "left": bh, "right": bh}
        flat = {k: round(v, 2) for k, v in occ.items()
                if v >= 0.65 and side_len[k] >= 18}
        if not flat:
            continue
        out.append({
            "is_main": i == main_id,
            "area": area,
            "rel_area": round(area / (w * h), 4),
            "bbox": [x0, y0, x1, y1],
            "edge_dist": int(min(x0, y0, w - 1 - x1, h - 1 - y1)),
            "flat_sides": flat,
            "occupancy": {k: round(v, 2) for k, v in occ.items()},
            "size": [w, h],
        })
    return out


def main():
    records = []

    def add(source, pack, name, data):
        img = Image.open(io.BytesIO(data))
        img.load()
        if getattr(img, "is_animated", False):
            img.seek(0)
        for comp in analyze(img):
            comp.update({"source": source, "pack": pack,
                         "file": name})
            records.append(comp)

    for f in sorted((PROJECT / "sticker-pack-v30/webp")
                    .glob("*.webp")):
        add("bundled", "pack30", f.name, f.read_bytes())
    catalog = json.loads(
        (PROJECT / "sticker-packs/catalog.json").read_text())
    for pack in catalog["packs"]:
        b64 = (PROJECT / "sticker-packs" / pack["file"]).read_bytes()
        with zipfile.ZipFile(io.BytesIO(base64.b64decode(b64))) as zf:
            for name in sorted(zf.namelist()):
                if name.endswith((".webp", ".png")):
                    add("downloadable", pack["id"], name,
                        zf.read(name))
    with zipfile.ZipFile(IMPORT_ZIP) as zf:
        for name in sorted(zf.namelist()):
            if name.endswith(".png"):
                add("import", "dong-vat-bieu-cam", name,
                    zf.read(name))

    # Mảnh rời có cạnh phẳng + thành phần chính cạnh phẳng
    # (cắt cụt) nhưng loại full-bleed (chính phủ >92% canvas).
    frag = [r for r in records if not r["is_main"]
            and r["rel_area"] < 0.12]
    main_flat = [r for r in records if r["is_main"]
                 and r["rel_area"] < 0.92]
    out = ROOT / "audit/flat-cut-report.json"
    out.write_text(json.dumps(
        {"fragments": frag, "main_flat": main_flat},
        ensure_ascii=False, indent=1))
    from collections import Counter
    print("fragment suspects", len(frag),
          Counter((r["source"], r["pack"]) for r in frag))
    for r in sorted(frag, key=lambda r: -r["area"]):
        print(f"FRAG {r['source']}/{r['pack']}/{r['file']} "
              f"area={r['area']} rel={r['rel_area']} "
              f"bbox={r['bbox']} edge={r['edge_dist']} "
              f"flat={r['flat_sides']}")
    print("main-flat suspects", len(main_flat),
          Counter((r["source"], r["pack"]) for r in main_flat))
    for r in sorted(main_flat,
                    key=lambda r: -max(r["flat_sides"].values())):
        print(f"MAIN {r['source']}/{r['pack']}/{r['file']} "
              f"rel={r['rel_area']} bbox={r['bbox']} "
              f"edge={r['edge_dist']} flat={r['flat_sides']} "
              f"occ={r['occupancy']}")
    print("report", out)


if __name__ == "__main__":
    main()
