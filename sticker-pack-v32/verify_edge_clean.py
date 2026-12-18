#!/usr/bin/env python3
"""Hậu kiểm mép theo tiêu chí S1 của tester độc lập
(audit-sticker-edge-fragments.md): alpha>32, connected
components 8 hướng; nghi dư mảnh khi thành phần rời diện tích
<=8% thành phần chính, một cạnh trùng biên bbox nội dung
(<=2px), cạnh phẳng kiểu dao cắt: tiếp xúc >=15px và >=30%
chiều dài cạnh. Chạy trên 852 đóng gói + 779 tải thêm + 64
import Động vật + 64 bộ mới Đại dương. In mọi nghi phạm còn
lại để đối chiếu danh sách dương tính giả tester đã loại.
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
YOUR_FILES = pathlib.Path.home() / "workspace/your_files"
STRUCT = np.ones((3, 3), dtype=int)


def s1_suspects(img):
    rgba = img.convert("RGBA")
    mask = np.asarray(rgba)[..., 3] > 32
    labels, n = ndimage.label(mask, structure=STRUCT)
    if n <= 1:
        return []
    sizes = ndimage.sum(mask, labels, range(1, n + 1))
    main_id = int(np.argmax(sizes)) + 1
    main_area = sizes[main_id - 1]
    objects = ndimage.find_objects(labels)
    # Bbox nội dung toàn sticker.
    ys, xs = np.where(mask)
    cx0, cx1, cy0, cy1 = xs.min(), xs.max(), ys.min(), ys.max()
    out = []
    for i, sl in enumerate(objects, start=1):
        if i == main_id or sl is None:
            continue
        area = int(sizes[i - 1])
        if area > 0.08 * main_area or area < 12:
            continue
        y0, y1 = sl[0].start, sl[0].stop - 1
        x0, x1 = sl[1].start, sl[1].stop - 1
        sub = labels[sl] == i
        sides = []
        if x0 - cx0 <= 2:
            sides.append(("left", int(sub[:, 0].sum()),
                          y1 - y0 + 1))
        if cx1 - x1 <= 2:
            sides.append(("right", int(sub[:, -1].sum()),
                          y1 - y0 + 1))
        if y0 - cy0 <= 2:
            sides.append(("top", int(sub[0, :].sum()),
                          x1 - x0 + 1))
        if cy1 - y1 <= 2:
            sides.append(("bottom", int(sub[-1, :].sum()),
                          x1 - x0 + 1))
        for side, contact, length in sides:
            if contact >= 15 and contact >= 0.30 * length:
                out.append({"area": area,
                            "bbox": [int(x0), int(y0),
                                     int(x1), int(y1)],
                            "side": side, "contact": contact,
                            "side_len": int(length)})
                break
    return out


def main():
    groups = {}

    def add(group, name, data):
        img = Image.open(io.BytesIO(data))
        img.load()
        if getattr(img, "is_animated", False):
            img.seek(0)
        sus = s1_suspects(img)
        if sus:
            groups.setdefault(group, []).append((name, sus))

    bundled = sorted((PROJECT / "app/src/main/assets/stickers-b64")
                     .glob("*.webp.b64"))
    for f in bundled:
        add("bundled", f.name[:-4],
            base64.b64decode(f.read_bytes()))
    catalog = json.loads(
        (PROJECT / "sticker-packs/catalog.json").read_text())
    downloadable = 0
    for pack in catalog["packs"]:
        b64 = (PROJECT / "sticker-packs" / pack["file"]).read_bytes()
        with zipfile.ZipFile(io.BytesIO(base64.b64decode(b64))) as zf:
            for name in sorted(zf.namelist()):
                if name.endswith((".webp", ".png")):
                    downloadable += 1
                    add(pack["id"], name, zf.read(name))
    for group, zip_name in (
            ("import-dong-vat",
             "meowlish-sticker-import-dong-vat-bieu-cam-v31.zip"),
            ("import-dai-duong",
             "meowlish-sticker-import-dai-duong-bieu-cam-v32.zip")):
        with zipfile.ZipFile(YOUR_FILES / zip_name) as zf:
            for name in sorted(zf.namelist()):
                if name.endswith(".png"):
                    add(group, name, zf.read(name))

    print(f"checked bundled={len(bundled)} "
          f"downloadable={downloadable} import=64+64")
    total = 0
    for group in sorted(groups):
        print(f"[{group}] {len(groups[group])} sticker nghi S1")
        for name, sus in groups[group]:
            total += 1
            print(" ", name, sus)
    print("total S1 suspects", total)


if __name__ == "__main__":
    main()
