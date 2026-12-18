#!/usr/bin/env python3
"""Rà soát lỗi cắt sticker hiện có: dư mảnh sticker kề / cắt cụt.

Phân tích alpha (connected components 8 hướng, alpha>16) trên:
- 852 đóng gói: sticker-pack-v30/webp/*.webp (nguồn của
  app/src/main/assets/stickers-b64/pack30_*.webp.b64)
- 779 tải thêm: sticker-packs/<id>.zip.b64 (15 bộ, catalog.json)
- 64 import "Động vật biểu cảm": zip ở ~/workspace/your_files/

Nghi dư mảnh: thành phần alpha KHÔNG phải thành phần chính,
chạm/sát mép khung (bbox cách mép <=2px), diện tích đủ lớn
(>=40px ở 384, tỉ lệ theo cạnh), tách khỏi nhân vật chính.
Mảnh trang trí hợp lệ (tim/sao/chữ) thường không chạm mép khung
và có hình trọn; mảnh dư do cắt quá tay bị khung cắt phẳng một
cạnh nên dính sát mép.

Nghi cắt cụt: thành phần chính chạm mép khung với đoạn thẳng
dài (>=12% cạnh) trên một cạnh, trong khi sticker không phải
ảnh full-bleed (độ phủ alpha <92% hoặc không chạm cả 4 cạnh).
Ảnh meme full-bleed chạm cả 4 cạnh là chủ đích, loại khỏi nghi.

Xuất audit/audit-report.json + in tóm tắt. Chỉ đọc, không sửa.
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
    alpha = np.asarray(rgba)[..., 3]
    mask = alpha > 16
    coverage = float(mask.mean())
    labels, n = ndimage.label(mask, structure=STRUCT)
    if n == 0:
        return {"size": [w, h], "coverage": 0.0, "empty": True}
    sizes = ndimage.sum(mask, labels, range(1, n + 1))
    main_id = int(np.argmax(sizes)) + 1
    objects = ndimage.find_objects(labels)
    scale = max(w, h) / 384.0
    min_frag = max(25, int(40 * scale * scale))
    fragments = []
    for i, sl in enumerate(objects, start=1):
        if i == main_id or sl is None:
            continue
        area = int(sizes[i - 1])
        if area < min_frag:
            continue
        y0, y1 = sl[0].start, sl[0].stop - 1
        x0, x1 = sl[1].start, sl[1].stop - 1
        edge_dist = min(x0, y0, w - 1 - x1, h - 1 - y1)
        if edge_dist <= 2:
            fragments.append({
                "area": area,
                "bbox": [x0, y0, x1, y1],
                "edge_dist": int(edge_dist),
                "rel_area": round(area / (w * h), 5),
            })
    # Thành phần chính chạm mép: đoạn alpha liên tục dài nhất
    # trên từng cạnh khung.
    main_mask = labels == main_id
    edge_runs = {}
    for name, line in (("top", main_mask[0, :]),
                       ("bottom", main_mask[-1, :]),
                       ("left", main_mask[:, 0]),
                       ("right", main_mask[:, -1])):
        best = cur = 0
        for v in line:
            cur = cur + 1 if v else 0
            best = max(best, cur)
        edge_runs[name] = int(best)
    touching = [k for k, v in edge_runs.items() if v > 0]
    full_bleed = coverage > 0.92 and len(touching) == 4
    cropped = []
    if not full_bleed:
        for name, run in edge_runs.items():
            side = w if name in ("top", "bottom") else h
            if run >= max(24, 0.12 * side):
                cropped.append({"edge": name, "run": run,
                                "side": side})
    return {
        "size": [w, h],
        "coverage": round(coverage, 4),
        "components": int(n),
        "main_area": int(sizes[main_id - 1]),
        "full_bleed": full_bleed,
        "edge_fragments": fragments,
        "main_edge_runs": edge_runs,
        "cropped_suspect": cropped,
    }


def main():
    records = []

    def add(source, pack, name, data):
        try:
            img = Image.open(io.BytesIO(data))
            img.load()
            # Sticker động: xét khung đầu.
            if getattr(img, "is_animated", False):
                img.seek(0)
            info = analyze(img)
        except Exception as exc:  # noqa: BLE001
            info = {"error": str(exc)}
        info.update({"source": source, "pack": pack, "file": name})
        records.append(info)

    bundled = sorted((PROJECT / "sticker-pack-v30/webp")
                     .glob("*.webp"))
    for f in bundled:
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

    suspects = [r for r in records
                if r.get("edge_fragments") or r.get("cropped_suspect")
                or r.get("error") or r.get("empty")]
    out = ROOT / "audit/audit-report.json"
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(
        {"total": len(records), "suspects": suspects,
         "all_count_by_source": {
             s: sum(1 for r in records if r["source"] == s)
             for s in ("bundled", "downloadable", "import")}},
        ensure_ascii=False, indent=1))
    print("total", len(records),
          {s: sum(1 for r in records if r["source"] == s)
           for s in ("bundled", "downloadable", "import")})
    print("suspects", len(suspects))
    for r in suspects:
        frag = r.get("edge_fragments") or []
        crop = r.get("cropped_suspect") or []
        print(f"{r['source']}/{r['pack']}/{r['file']} "
              f"cov={r.get('coverage')} comp={r.get('components')} "
              f"frag={[(f['area'], f['bbox']) for f in frag]} "
              f"crop={crop} err={r.get('error')}")
    print("report", out)


if __name__ == "__main__":
    main()
