#!/usr/bin/env python3
"""Phân tích vòng 2: thành phần alpha rời ở ngoại vi.

Sticker cắt từ sheet được đệm lề vào canvas nên mảnh dư của
sticker kề thường không chạm mép khung mà nằm ngoài bbox nhân
vật chính, tách một khoảng trống. Liệt kê mọi thành phần không
phải chính có diện tích >= ~0,04% canvas, kèm: khoảng cách mép
khung, phần vượt ra ngoài bbox chính, khoảng cách tới chính,
độ đặc (fill) và tỉ lệ khung — để xếp hạng nghi phạm rồi xem
crop phóng to bằng mắt (tim/sao/chữ hợp lệ sẽ lộ rõ khi xem).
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


def analyze(img):
    rgba = img.convert("RGBA")
    w, h = rgba.size
    mask = np.asarray(rgba)[..., 3] > 16
    labels, n = ndimage.label(mask, structure=STRUCT)
    if n <= 1:
        return []
    sizes = ndimage.sum(mask, labels, range(1, n + 1))
    main_id = int(np.argmax(sizes)) + 1
    objects = ndimage.find_objects(labels)
    msl = objects[main_id - 1]
    mx0, mx1 = msl[1].start, msl[1].stop - 1
    my0, my1 = msl[0].start, msl[0].stop - 1
    dist_to_main = ndimage.distance_transform_edt(labels != main_id)
    min_area = max(18, int(0.0004 * w * h))
    out = []
    for i, sl in enumerate(objects, start=1):
        if i == main_id or sl is None:
            continue
        area = int(sizes[i - 1])
        if area < min_area:
            continue
        y0, y1 = sl[0].start, sl[0].stop - 1
        x0, x1 = sl[1].start, sl[1].stop - 1
        bw, bh = x1 - x0 + 1, y1 - y0 + 1
        beyond = {
            "left": max(0, mx0 - x0), "right": max(0, x1 - mx1),
            "top": max(0, my0 - y0), "bottom": max(0, y1 - my1),
        }
        gap = float(dist_to_main[labels == i].min())
        out.append({
            "area": area, "bbox": [x0, y0, x1, y1],
            "edge_dist": int(min(x0, y0, w - 1 - x1, h - 1 - y1)),
            "beyond_main": beyond,
            "beyond_max": int(max(beyond.values())),
            "gap_to_main": round(gap, 1),
            "fill": round(area / (bw * bh), 2),
            "aspect": round(max(bw, bh) / max(1, min(bw, bh)), 2),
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

    # Nghi phạm: sát mép khung HOẶC vượt hẳn bbox chính, tách
    # khỏi chính >=3px. Xếp hạng: sát mép trước, diện tích lớn.
    suspects = [r for r in records
                if r["gap_to_main"] >= 3
                and (r["edge_dist"] <= 14
                     or r["beyond_max"] >= 10)]
    suspects.sort(key=lambda r: (r["edge_dist"], -r["area"]))
    out = ROOT / "audit/peripheral-report.json"
    out.write_text(json.dumps(
        {"components_total": len(records),
         "suspects": suspects}, ensure_ascii=False, indent=1))
    print("detached components", len(records),
          "suspects", len(suspects))
    from collections import Counter
    print(Counter((r["source"], r["pack"]) for r in suspects))
    for r in suspects[:80]:
        print(f"{r['source']}/{r['pack']}/{r['file']} "
              f"area={r['area']} bbox={r['bbox']} "
              f"edge={r['edge_dist']} beyond={r['beyond_main']} "
              f"gap={r['gap_to_main']} fill={r['fill']} "
              f"aspect={r['aspect']}")
    print("report", out)


if __name__ == "__main__":
    main()
