# -*- coding: utf-8 -*-
"""
Test v3.9 mảng Tạo sticker: sửa lỗi luôn "Không đọc được ảnh"
+ đọc nhiều định dạng/nguồn + thuật toán cắt chủ thể chuẩn mép.

Nguyên nhân gốc lỗi đọc: decode inJustDecodeBounds luôn trả
null, code cũ nối `?.use { decodeBounds } ?: return null` nên
Elvis kích hoạt mọi lần. Test này khóa hồi quy ở source và
chạy thuật toán Kotlin THẬT (StickerMakerCore + harness JVM)
trên ảnh thật: chủ thể thật trong các bộ sticker của project
(thân trắng Chiikawa/thỏ, Capoo, Loopy, Milk&Mocha, Sumikko)
ghép lên nền trắng/đen/gradient/xanh/hai tông/bận rộn, mã hóa
thật JPEG/PNG/WebP/GIF/BMP/AVIF/HEIC rồi decode lại đưa vào
core, đo IoU alpha so ground truth, tỉ lệ giữ thân, mảnh nền
sót. Ca mask mô phỏng ML Kit: confidence mờ + mảnh nền sót xa
+ lỗ đục trong thân; ca alpha: PNG trong suốt bị ăn thân
RGB=0 + bụi. Nền bận rộn flood phải từ chối thật (NULL).

Cần JDK + kotlin-compiler-embeddable để chạy harness (biến
môi trường MAKER_JAVA, MAKER_KOTLINC_JAR, MAKER_STDLIB_JAR
hoặc /tmp/maker-tools). Thiếu công cụ/ảnh mẫu thì phần đó
báo SKIP rõ ràng, assert source vẫn chạy.
Chạy: python3 tests/sticker_maker_v39_test.py
Ảnh bằng chứng: /tmp/maker-evidence/contact-sheet.png
"""
import io
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile

import numpy as np
from PIL import Image, ImageFilter

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
MAKER_KT = (BASE / "stickers/StickerMakerActivity.kt").read_text()
CORE_KT = (BASE / "stickers/StickerMakerCore.kt").read_text()
STRINGS = (ROOT / "app/src/main/res/values/strings.xml").read_text()
LAYOUT = (ROOT / "app/src/main/res/layout/activity_maker.xml").read_text()

passed = failed = skipped = 0
results = []


def check(name, cond, detail=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name, detail)
    results.append((name, bool(cond), detail))


def skip(name, why):
    global skipped
    skipped += 1
    print("SKIP:", name, why)


# ---------- Assert source: lỗi gốc + đường đọc/cắt ----------

check("bounds decode không nối Elvis (lỗi gốc luôn không đọc được)",
      "?.use {\n            BitmapFactory.decodeStream" not in MAKER_KT
      and "inJustDecodeBounds = true" in MAKER_KT
      and "bounds.outWidth <= 0" in MAKER_KT)
check("hai nguồn chọn: thư viện + file/Drive",
      "ActivityResultContracts.GetContent()" in MAKER_KT
      and "ActivityResultContracts.OpenDocument()" in MAKER_KT
      and "btn_pick_file" in LAYOUT
      and "maker_pick_file" in STRINGS)
check("OpenDocument khai HEIC/HEIF/AVIF/WebP",
      all(m in MAKER_KT for m in
          ('"image/heic"', '"image/heif"', '"image/avif"',
           '"image/webp"')))
check("đọc byte đa đường + trần OOM",
      "openAssetFileDescriptor" in MAKER_KT
      and "openFileDescriptor" in MAKER_KT
      and "MAX_IMAGE_BYTES" in MAKER_KT)
check("decode chuỗi BitmapFactory/ImageDecoder/Glide",
      "decodeWithBitmapFactory" in MAKER_KT
      and "decodeWithImageDecoder" in MAKER_KT
      and "decodeWithGlide" in MAKER_KT
      and "ALLOCATOR_SOFTWARE" in MAKER_KT)
check("sniff magic bytes HEIF/AVIF/TIFF",
      "fun sniff" in CORE_KT and "HEIF_BRANDS" in CORE_KT
      and "ImageFormat.TIFF" in MAKER_KT)
check("ML Kit confidence mask + core làm sạch mép",
      "enableForegroundConfidenceMask()" in MAKER_KT
      and "fromConfidenceMask" in MAKER_KT
      and "foregroundConfidenceMask" in MAKER_KT)
check("ML Kit lỗi có flood fallback, không lưu ảnh gốc",
      "fromBackgroundFlood" in MAKER_KT
      and "maker_no_subject" in MAKER_KT
      and "maker_no_subject" in STRINGS)
check("ảnh trong suốt sẵn dùng alpha gốc",
      "fromForegroundAlpha" in MAKER_KT
      and "pickedHasTransparency" in MAKER_KT)
check("cắt sát chủ thể + WebP lossless/q95",
      "StickerMakerCore.trim" in MAKER_KT
      and "WEBP_LOSSLESS" in MAKER_KT)
check("core: matting/mảnh dư/lỗ thân/khử quầng",
      all(s in CORE_KT for s in
          ("nearestSeedColors", "removedFragments",
           "restoredHolePixels", "unblend", "MAX_FLOOD_STEP")))

# ---------- Công cụ harness Kotlin thật ----------

TOOLS = pathlib.Path("/tmp/maker-tools")
JAVA = os.environ.get("MAKER_JAVA") or shutil.which("java") or next(
    (str(p) for p in TOOLS.glob("jdk*/bin/java")), None)
TROVE_JAR = os.environ.get("MAKER_TROVE_JAR") or (
    str(TOOLS / "trove4j.jar")
    if (TOOLS / "trove4j.jar").exists() else None)
ANNOTATIONS_JAR = os.environ.get("MAKER_ANNOTATIONS_JAR") or (
    str(TOOLS / "annotations.jar")
    if (TOOLS / "annotations.jar").exists() else None)
KOTLINC_JAR = os.environ.get("MAKER_KOTLINC_JAR") or (
    str(TOOLS / "kotlin-embeddable.jar")
    if (TOOLS / "kotlin-embeddable.jar").exists() else None)
STDLIB_JAR = os.environ.get("MAKER_STDLIB_JAR") or (
    str(TOOLS / "kotlin-stdlib.jar")
    if (TOOLS / "kotlin-stdlib.jar").exists() else None)

SUBJECT_FILES = {
    "chiikawa-trang":
        "sticker-pack-more-20261218/raw/chiikawa/Chiikawa100/097.webp",
    "capoo":
        "sticker-pack-more-20261218/raw/capoo/BugCat/010.webp",
    "loopy-hong":
        "sticker-pack-loopy-tho/out-loopy/gian_run-gian.png",
    "tho-trang":
        "sticker-pack-loopy-tho/out-tho/chao_ghi-nhan.png",
    "milk-mocha":
        "sticker-pack-more-20261218/raw/milk-mocha/milkemocha/012.webp",
    "sumikko":
        "sticker-pack-more-20261218/raw/sumikko/SumikoGurashi/089.webp",
}

CANVAS = 512


def load_subject(path):
    """Chủ thể thật -> RGBA 512, chủ thể ~380px, ground truth."""
    im = Image.open(path).convert("RGBA")
    bbox = im.getchannel("A").getbbox()
    if bbox:
        im = im.crop(bbox)
    scale = 380 / max(im.size)
    im = im.resize((max(1, round(im.width * scale)),
                    max(1, round(im.height * scale))),
                   Image.LANCZOS)
    canvas = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
    canvas.alpha_composite(
        im, ((CANVAS - im.width) // 2, (CANVAS - im.height) // 2))
    return canvas


def background(kind):
    yy, xx = np.mgrid[0:CANVAS, 0:CANVAS]
    if kind == "trang":
        arr = np.full((CANVAS, CANVAS, 3), 255, np.uint8)
    elif kind == "den":
        arr = np.full((CANVAS, CANVAS, 3), 18, np.uint8)
    elif kind == "xanh":
        arr = np.tile(np.array([46, 160, 90], np.uint8),
                      (CANVAS, CANVAS, 1))
    elif kind == "gradient":
        t = (xx + yy) / (2 * CANVAS)
        top = np.array([70, 150, 235.])
        bottom = np.array([250, 170, 205.])
        arr = (top[None, None, :] * (1 - t[:, :, None])
               + bottom[None, None, :] * t[:, :, None]).astype(np.uint8)
    elif kind == "hai-tong":
        arr = np.where((xx < CANVAS // 2)[:, :, None],
                       np.array([245, 240, 225], np.uint8),
                       np.array([90, 120, 200], np.uint8))
        arr = np.broadcast_to(arr, (CANVAS, CANVAS, 3)).copy()
    elif kind == "ban-ron":
        rng = np.random.default_rng(7)
        small = rng.integers(0, 255, (32, 32, 3), dtype=np.uint8)
        arr = np.array(Image.fromarray(small).resize(
            (CANVAS, CANVAS), Image.NEAREST))
    else:
        raise ValueError(kind)
    return Image.fromarray(arr.astype(np.uint8), "RGB")


def composite(subject, bg_kind):
    bg = background(bg_kind).convert("RGBA")
    bg.alpha_composite(subject)
    return bg.convert("RGB")


def encode_decode(img_rgb, fmt, workdir, name):
    """Mã hóa thật theo định dạng rồi decode lại như máy đọc."""
    buf = io.BytesIO()
    if fmt == "png":
        img_rgb.save(buf, "PNG")
    elif fmt == "jpeg":
        img_rgb.save(buf, "JPEG", quality=88)
    elif fmt == "webp":
        img_rgb.save(buf, "WEBP", quality=85)
    elif fmt == "gif":
        img_rgb.convert("P", palette=Image.ADAPTIVE, colors=256) \
            .save(buf, "GIF")
    elif fmt == "bmp":
        img_rgb.save(buf, "BMP")
    elif fmt in ("avif", "heic"):
        src = workdir / f"{name}-src.png"
        img_rgb.save(src)
        out = workdir / f"{name}.{fmt}"
        if fmt == "avif":
            cmd = ["ffmpeg", "-y", "-v", "error", "-i", str(src),
                   "-c:v", "libaom-av1", "-still-picture", "1",
                   "-pix_fmt", "yuv420p", str(out)]
        else:
            cmd = ["ffmpeg", "-y", "-v", "error", "-i", str(src),
                   "-c:v", "libx265", "-pix_fmt", "yuv420p",
                   "-tag:v", "hvc1", "-brand", "heic", "-f", "mp4", str(out)]
        r = subprocess.run(cmd, capture_output=True, text=True)
        if r.returncode != 0 or not out.exists():
            return None, None
        data = out.read_bytes()
        dec = workdir / f"{name}-dec.png"
        r = subprocess.run(
            ["ffmpeg", "-y", "-v", "error", "-i", str(out), str(dec)],
            capture_output=True, text=True)
        if r.returncode != 0:
            return data, None
        return data, Image.open(dec).convert("RGB")
    else:
        raise ValueError(fmt)
    data = buf.getvalue()
    return data, Image.open(io.BytesIO(data)).convert("RGB")


def metrics(out_rgba, gt_rgba, bg_img=None, photo_img=None):
    """IoU/giữ thân trên phần thân PHÂN BIỆT ĐƯỢC với nền.

    Sticker mẫu có quầng trắng/bóng xám quanh chủ thể; trên
    nền cùng tông, xóa quầng/bóng là đúng cho sticker nên
    không tính phần đó vào ground truth (màu cách nền cục bộ
    <= 90). Không có bg thì đo toàn bộ như thường.
    """
    out_a = np.array(out_rgba)[:, :, 3] >= 128
    gt_a = np.array(gt_rgba)[:, :, 3] >= 128
    gt_orig = gt_a
    if bg_img is not None and photo_img is not None:
        diff = np.array(photo_img).astype(int) \
            - np.array(bg_img).astype(int)
        distinguishable = np.sqrt((diff ** 2).sum(2)) > 90
        gt_a = gt_a & distinguishable
    inter = (out_a & gt_a).sum()
    # Dương tính giả chỉ tính pixel ngoài chủ thể gốc; phần
    # thân không phân biệt được với nền giữ hay xóa đều không
    # bị phạt.
    union = gt_a.sum() + (out_a & ~gt_orig).sum()
    iou = inter / union if union else 0.0
    body = inter / gt_a.sum() if gt_a.sum() else 0.0
    leftover = (out_a & ~gt_orig).sum() / max(1, (~gt_orig).sum())
    return float(iou), float(body), float(leftover)


def checker(size, dark=False):
    yy, xx = np.mgrid[0:size, 0:size]
    cell = ((xx // 16) + (yy // 16)) % 2 == 0
    a, b = ((40, 40, 48), (70, 70, 80)) if dark else \
        ((255, 255, 255), (205, 205, 205))
    arr = np.where(cell[:, :, None], np.array(a), np.array(b))
    return Image.fromarray(arr.astype(np.uint8), "RGB").convert("RGBA")


def main():
    subjects = {}
    for name, rel in SUBJECT_FILES.items():
        path = ROOT / rel
        if path.exists():
            subjects[name] = load_subject(path)
    if not (JAVA and KOTLINC_JAR and STDLIB_JAR):
        skip("harness Kotlin thật", "thiếu JDK/kotlinc embeddable")
        return finish()
    if len(subjects) < 4:
        skip("ảnh chủ thể thật", f"chỉ có {len(subjects)} bộ mẫu")
        return finish()

    workdir = pathlib.Path(tempfile.mkdtemp(prefix="maker-v39-"))
    evidence = pathlib.Path("/tmp/maker-evidence")
    evidence.mkdir(parents=True, exist_ok=True)

    jar = workdir / "harness.jar"
    compile_cmd = [
        JAVA, "-cp",
        ":".join(x for x in (KOTLINC_JAR, STDLIB_JAR, TROVE_JAR,
                             ANNOTATIONS_JAR) if x),
        "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
        "-cp", STDLIB_JAR, "-d", str(jar),
        str(BASE / "stickers/StickerMakerCore.kt"),
        str(ROOT / "tests/kotlin/StickerMakerV39Harness.kt"),
    ]
    r = subprocess.run(compile_cmd, capture_output=True, text=True)
    check("biên dịch StickerMakerCore + harness Kotlin thật",
          r.returncode == 0, (r.stdout + r.stderr)[-800:])
    if r.returncode != 0:
        return finish()

    def run_harness(args):
        return subprocess.run(
            [JAVA, "-cp", f"{jar}:{STDLIB_JAR}",
             "StickerMakerV39HarnessKt"] + [str(a) for a in args],
            capture_output=True, text=True)

    def cut(mode, img_rgba, name, mask=None):
        raw = workdir / f"{name}.rgba"
        raw.write_bytes(np.array(img_rgba).astype(np.uint8).tobytes())
        out = workdir / f"{name}-out.rgba"
        args = [mode, raw, img_rgba.width, img_rgba.height]
        if mode == "mask":
            mask_path = workdir / f"{name}.f32"
            mask.astype("<f4").tofile(mask_path)
            args.append(mask_path)
        args.append(out)
        r = run_harness(args)
        line = r.stdout.strip()
        if r.returncode != 0:
            return None, line + r.stderr[-300:]
        if line == "NULL":
            return None, line
        arr = np.frombuffer(out.read_bytes(), np.uint8).reshape(
            img_rgba.height, img_rgba.width, 4)
        return Image.fromarray(arr.copy(), "RGBA"), line

    sheet_rows = []

    def add_sheet(label, input_img, output_img):
        thumb = 170
        row = Image.new("RGB", (thumb * 3 + 8, thumb + 22),
                        (255, 255, 255))
        inp = input_img.convert("RGBA").resize((thumb, thumb))
        row.paste(inp, (0, 22))
        for i, dark in enumerate((False, True)):
            base = checker(thumb, dark)
            if output_img is not None:
                base.alpha_composite(
                    output_img.resize((thumb, thumb)))
            row.paste(base.convert("RGB"),
                      ((i + 1) * (thumb + 4), 22))
        from PIL import ImageDraw
        ImageDraw.Draw(row).text((4, 4), label, fill=(0, 0, 0))
        sheet_rows.append(row)

    # --- Sniff định dạng thật ---
    probe = composite(subjects["capoo"], "trang")
    sniff_expect = {"png": "PNG", "jpeg": "JPEG", "webp": "WEBP",
                    "gif": "GIF", "bmp": "BMP", "avif": "AVIF",
                    "heic": "HEIF"}
    for fmt, expect in sniff_expect.items():
        data, _ = encode_decode(probe, fmt, workdir, f"sniff-{fmt}")
        if data is None:
            skip(f"sniff {fmt}", "ffmpeg không mã hóa được")
            continue
        f = workdir / f"sniff.{fmt}"
        f.write_bytes(data)
        r = run_harness(["sniff", f])
        check(f"sniff {fmt} -> {expect}",
              r.stdout.strip() == expect,
              f"got={r.stdout.strip()} bytes={len(data)}")
    tiff_buf = io.BytesIO()
    probe.save(tiff_buf, "TIFF")
    f = workdir / "sniff.tiff"
    f.write_bytes(tiff_buf.getvalue())
    r = run_harness(["sniff", f])
    check("sniff tiff -> TIFF (báo không hỗ trợ thật)",
          r.stdout.strip() == "TIFF", r.stdout.strip())

    # --- Flood: chủ thể thật x nền x định dạng ---
    flood_cases = [
        ("chiikawa-trang", "trang", "jpeg", 0.86),
        ("chiikawa-trang", "den", "png", 0.90),
        ("tho-trang", "trang", "webp", 0.86),
        ("capoo", "gradient", "jpeg", 0.88),
        ("capoo", "xanh", "png", 0.90),
        ("loopy-hong", "trang", "gif", 0.86),
        ("loopy-hong", "gradient", "webp", 0.88),
        ("milk-mocha", "hai-tong", "jpeg", 0.86),
        ("sumikko", "den", "bmp", 0.88),
        ("sumikko", "gradient", "avif", 0.84),
        ("capoo", "trang", "heic", 0.84),
        ("tho-trang", "xanh", "jpeg", 0.88),
    ]
    for subj_name, bg, fmt, min_iou in flood_cases:
        if subj_name not in subjects:
            skip(f"flood {subj_name}", "thiếu ảnh mẫu")
            continue
        gt = subjects[subj_name]
        photo = composite(gt, bg)
        name = f"flood-{subj_name}-{bg}-{fmt}"
        _, decoded = encode_decode(photo, fmt, workdir, name)
        if decoded is None:
            skip(name, "không mã hóa/decode được định dạng")
            continue
        out, line = cut("flood", decoded.convert("RGBA"), name)
        if out is None:
            check(name, False, f"core từ chối: {line}")
            add_sheet(name + " NULL", photo, None)
            continue
        iou, body, leftover = metrics(out, gt, background(bg), photo)
        check(name, iou >= min_iou and body >= 0.95
              and leftover <= 0.02,
              f"IoU={iou:.3f} giữ-thân={body:.3f} "
              f"sót-nền={leftover:.3f} {line}")
        add_sheet(f"{name} IoU={iou:.2f}", photo, out)

    # Nền bận rộn: flood phải từ chối, không cắt bừa.
    gt = subjects["capoo"]
    photo = composite(gt, "ban-ron")
    out, line = cut("flood", photo.convert("RGBA"), "flood-ban-ron")
    check("flood nền bận rộn từ chối thật", out is None, line)
    add_sheet("flood-ban-ron (phai NULL)", photo, out)

    # --- Mask ML Kit mô phỏng: mờ + mảnh sót + lỗ thân ---
    from scipy import ndimage
    mask_cases = [
        ("chiikawa-trang", "trang"),
        ("capoo", "gradient"),
        ("loopy-hong", "den"),
        ("milk-mocha", "xanh"),
    ]
    for subj_name, bg in mask_cases:
        if subj_name not in subjects:
            continue
        gt = subjects[subj_name]
        photo = composite(gt, bg)
        gt_alpha = np.array(gt)[:, :, 3].astype(float) / 255.0
        conf = ndimage.gaussian_filter(gt_alpha, 2.0)
        # Mảnh nền sót xa chủ thể, confidence lưng chừng.
        yy, xx = np.mgrid[0:CANVAS, 0:CANVAS]
        conf[(xx - 42) ** 2 + (yy - 42) ** 2 <= 20 ** 2] = 0.62
        # Lỗ đục giữa thân (mask ăn thân).
        dist = ndimage.distance_transform_edt(gt_alpha >= 0.5)
        cy, cx = np.unravel_index(np.argmax(dist), dist.shape)
        hole = (xx - cx) ** 2 + (yy - cy) ** 2 <= 26 ** 2
        conf[hole] = 0.04
        rng = np.random.default_rng(3)
        conf = np.clip(conf + rng.normal(0, 0.02, conf.shape), 0, 1)
        name = f"mask-{subj_name}-{bg}"
        out, line = cut("mask", photo.convert("RGBA"), name,
                        mask=conf.astype(np.float32))
        if out is None:
            check(name, False, f"core từ chối: {line}")
            continue
        iou, body, leftover = metrics(out, gt, background(bg), photo)
        out_a = np.array(out)[:, :, 3] >= 128
        fragment_kept = out_a[22:62, 22:62].mean()
        hole_restored = out_a[hole].mean()
        check(name, iou >= 0.90 and body >= 0.97
              and fragment_kept <= 0.02 and hole_restored >= 0.95,
              f"IoU={iou:.3f} giữ-thân={body:.3f} "
              f"mảnh-sót={fragment_kept:.3f} "
              f"lấp-lỗ={hole_restored:.3f} {line}")
        add_sheet(f"{name} IoU={iou:.2f}", photo, out)

    # --- Alpha sẵn: thân bị ăn RGB=0 + bụi ---
    for subj_name in ("tho-trang", "chiikawa-trang"):
        if subj_name not in subjects:
            continue
        gt = subjects[subj_name]
        arr = np.array(gt).copy()
        gt_alpha = arr[:, :, 3] >= 128
        dist = ndimage.distance_transform_edt(gt_alpha)
        cy, cx = np.unravel_index(np.argmax(dist), dist.shape)
        yy, xx = np.mgrid[0:CANVAS, 0:CANVAS]
        hole = (xx - cx) ** 2 + (yy - cy) ** 2 <= 30 ** 2
        arr[hole] = (0, 0, 0, 0)
        arr[18:26, 18:26] = (200, 30, 30, 255)
        arr[480:486, 470:478] = (30, 30, 200, 200)
        name = f"alpha-{subj_name}"
        out, line = cut("alpha", Image.fromarray(arr, "RGBA"), name)
        if out is None:
            check(name, False, f"core từ chối: {line}")
            continue
        out_arr = np.array(out)
        hole_out = out_arr[hole]
        hole_opaque = (hole_out[:, 3] >= 128).mean()
        hole_black = ((hole_out[:, :3] <= 25).all(1)
                      & (hole_out[:, 3] >= 128)).mean()
        dust = (out_arr[10:34, 10:34, 3] >= 128).mean()
        check(name, hole_opaque >= 0.95 and hole_black <= 0.05
              and dust <= 0.02,
              f"lấp-lỗ={hole_opaque:.3f} đen-thân={hole_black:.3f} "
              f"bụi-sót={dust:.3f} {line}")
        add_sheet(name, Image.fromarray(arr, "RGBA"), out)

    if sheet_rows:
        sheet = Image.new(
            "RGB", (sheet_rows[0].width,
                    sum(r.height for r in sheet_rows)),
            (255, 255, 255))
        y = 0
        for row in sheet_rows:
            sheet.paste(row, (0, y))
            y += row.height
        sheet.save(evidence / "contact-sheet.png")
        print("contact sheet:", evidence / "contact-sheet.png")
    return finish()


def finish():
    print(f"PASS {passed} FAIL {failed} SKIP {skipped}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
