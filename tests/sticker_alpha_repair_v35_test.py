# -*- coding: utf-8 -*-
"""
Test v3.5 bổ sung: sticker thân sáng bị ăn thành lỗ trong
suốt kín (thỏ 7 màu đen thân trên Telegram nền tối 18:04
18/12/2026) + lỗi im lặng KLIPY lệch generation (tester).

Bằng chứng gốc: sticker user bấm là PNG tĩnh
buon_khoc-cau-vong.png 512 (bộ thỏ import), thân trắng trong
file nguồn đã là lỗ trong suốt kín 17,7% canvas còn viền mờ
trắng + viền tối + quầng trắng; panel nền sáng che lỗi,
Telegram nền tối lộ nền chat qua thân. GIF thỏ thân trắng
đục nguyên, 74/74 GIF Loopy/thỏ/Bubu/Mochi không lỗ thân —
encoder GIF 240/palette/disposal không phải nguyên nhân,
nhưng GIF nguồn bị ăn + flood tách nền lọt khe viền vẫn
phải sửa. Mirror tiêu chí StickerAlphaRepair.kt (lỗ kín
0,35-60%, nhánh viền mờ sandwich trắng-viền tối-quầng,
nhánh alpha nhị phân kề tối + sandwich vòng xa) trên 4 bộ
thật + 807 sticker đóng gói, ca tổng hợp donut/khe tay, và
assert source đường gửi (tĩnh/WebP/GIF/KLIPY/share/clipboard,
cache v35, KLIPY lệch generation toast, Thread.start trong
try, clipboard bắt Throwable).
Chạy: python3 tests/sticker_alpha_repair_v35_test.py
"""
import base64
import io
import pathlib
import zipfile

import numpy as np
from PIL import Image

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
REPAIR_KT = (BASE / "stickers/StickerAlphaRepair.kt").read_text()
RESIZER_KT = (BASE / "stickers/AnimatedGifResizer.kt").read_text()
SVC = (BASE / "StickerKeyboardService.kt").read_text()
MANIFEST_PY = (ROOT / "make_manifest_v35.py").read_text()

passed = failed = 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name)


# ---------- Mirror tiêu chí StickerAlphaRepair.kt ----------

try:
    from scipy import ndimage
    HAVE_SCIPY = True
except ImportError:
    HAVE_SCIPY = False


def analyze(a):
    """[(area_frac, verdict)] cho lỗ kín >=0,35% (mirror Kotlin,
    không nhánh leaked vì cần closing sau tách nền)."""
    h, w = a.shape[:2]
    side = min(w, h)
    trans = a[:, :, 3] < 128
    lab, n = ndimage.label(trans)
    border = set(np.unique(np.concatenate(
        [lab[0], lab[-1], lab[:, 0], lab[:, -1]]))) - {0}
    r1 = max(2, round(0.016 * side))
    r2 = max(r1 + 2, round(0.034 * side))
    out = []
    for i in range(1, n + 1):
        if i in border:
            continue
        m = lab == i
        area = float(m.mean())
        if area < 0.0035 or area > 0.60:
            continue
        adj = a[ndimage.binary_dilation(m) & ~m]
        adj = adj[adj[:, 3] >= 128]
        if len(adj) == 0:
            continue
        adj_white = float(((adj[:, :3] >= 235).all(1)).mean())
        adj_dark = float(((adj[:, :3] <= 120).all(1)).mean())
        semi = a[m]
        semi = semi[(semi[:, 3] > 0) & (semi[:, 3] < 128)]
        semi_white = (float(((semi[:, :3] >= 235).all(1)).mean())
                      if len(semi) else None)
        ring = a[ndimage.binary_dilation(m, iterations=r2)
                 & ~ndimage.binary_dilation(m, iterations=r1)]
        ring = ring[ring[:, 3] >= 128]
        if len(ring) == 0:
            continue
        ring_dark = float(((ring[:, :3] <= 120).all(1)).mean())
        ring_white = float(((ring[:, :3] >= 235).all(1)).mean())
        fringe = (adj_white >= 0.70
                  and (semi_white is None or semi_white >= 0.70)
                  and ring_dark >= 0.30 and ring_white >= 0.05)
        binary = (len(semi) < 20 and adj_dark >= 0.60
                  and ring_white >= 0.10
                  and ring_dark + ring_white >= 0.60)
        out.append((area, fringe or binary))
    return out


def frames_of(data):
    im = Image.open(io.BytesIO(data))
    frames = []
    try:
        while True:
            frames.append(np.array(im.convert("RGBA")).astype(int))
            im.seek(im.tell() + 1)
    except EOFError:
        pass
    return frames


if HAVE_SCIPY:
    your_files = ROOT.parent / "your_files"
    packs = {
        "meowlish-sticker-import-tho-bay-mau-tinh-dong.zip": 14,
        "meowlish-sticker-import-loopy-hong-tinh-dong.zip": 0,
        "meowlish-sticker-import-bubu-dudu-them-tinh-dong.zip": None,
        "meowlish-sticker-import-mochi-peach-them-tinh-dong.zip": 0,
    }
    if all((your_files / z).is_file() for z in packs):
        for zname, expected_min in packs.items():
            positive_files = []
            gif_positive = []
            with zipfile.ZipFile(your_files / zname) as zf:
                for name in zf.namelist():
                    file_pos = False
                    for a in frames_of(zf.read(name)):
                        if any(v for _, v in analyze(a)):
                            file_pos = True
                    if file_pos:
                        positive_files.append(name)
                        if name.endswith(".gif"):
                            gif_positive.append(name)
            print(zname, "positive:", positive_files)
            check(f"{zname}: 0 GIF dương tính giả",
                  gif_positive == [])
            if expected_min is not None:
                check(f"{zname}: >= {expected_min} file bị ăn thân",
                      len(positive_files) >= expected_min)
            if "tho-bay-mau" in zname:
                check("thỏ: buon_khoc-cau-vong bị ăn thân",
                      "buon_khoc-cau-vong.png" in positive_files)
            if "loopy" in zname:
                check("loopy: khe tay chu_okay không lấp",
                      "chu_okay.png" not in positive_files)
            if "mochi" in zname:
                check("mochi: lỗ sách/phao không lấp",
                      positive_files == [])
    else:
        print("SKIP 4 bộ thật: zip không còn trên đĩa")

    # 807 sticker đóng gói: 0 dương tính giả.
    assets = sorted((ROOT / "app/src/main/assets/stickers-b64")
                    .glob("*.b64"))
    if assets:
        pos = 0
        for path in assets:
            data = base64.b64decode(path.read_text())
            a = np.array(Image.open(io.BytesIO(data))
                         .convert("RGBA")).astype(int)
            if any(v for _, v in analyze(a)):
                pos += 1
        print("packaged", len(assets), "positive", pos)
        check("807 đóng gói: 0 dương tính giả", pos == 0)
else:
    print("SKIP mirror thật: thiếu scipy")

# ---------- Assert source: sửa alpha mọi đường gửi ----------

check("repair: lỗ kín + trần diện tích",
      "MIN_HOLE_FRACTION = 0.0035" in REPAIR_KT
      and "MAX_HOLE_FRACTION = 0.60" in REPAIR_KT
      and "touchesBorder" in REPAIR_KT)
check("repair: nhánh viền mờ sandwich",
      "adjWhiteFrac >= 0.70" in REPAIR_KT
      and "ringDarkFrac >= 0.30" in REPAIR_KT
      and "ringWhiteFrac >= 0.05" in REPAIR_KT)
check("repair: nhánh alpha nhị phân GIF",
      "semiCount < 20" in REPAIR_KT
      and "adjDarkFrac >= 0.60" in REPAIR_KT
      and "ringDarkFrac + ringWhiteFrac >= 0.60" in REPAIR_KT)
check("repair: nhánh flood lọt khe viền lấp màu nền",
      "leakedBranch" in REPAIR_KT
      and "leakedFillColor" in REPAIR_KT)
check("resizer: sửa mọi frame + cờ alphaRepaired",
      "StickerAlphaRepair.repair(" in RESIZER_KT
      and "alphaRepaired" in RESIZER_KT)
check("resizer: GIF <=240 thân bị ăn không giữ byte gốc",
      "!decoded.alphaRepaired" in RESIZER_KT)
check("resizer: tách nền truyền màu nền + nở mặt nạ",
      "bgColor" in RESIZER_KT and "closeRadius" in RESIZER_KT)
check("service: sửa tĩnh trước transcode, nguồn đã sửa",
      "repairedStaticSourceFile(file, contentMime)" in SVC
      and "sourceFile" in SVC)
check("service: WebP động thân bị ăn hạ tĩnh + toast",
      "staticFallback = true" in SVC
      and "WebP động thân bị ăn" in SVC)
check("service: cache sửa ở thư mục png đã khai file_paths",
      '"png", srcFile, "_repair_v42bg", "png"' in SVC)
check("service: cache GIF đổi khóa v42loop",
      "_v42loop" in SVC and "_v35repair" not in SVC)
check("service: không lọt GIF tĩnh gốc đen thân",
      "sourceFile == file" in SVC)

# ---------- Assert source: hết im lặng (tester v3.5) ----------

klipy = SVC[SVC.index("private fun onKlipyClicked"):
            SVC.index("private fun isMimeSupported")]
check("klipy: lệch generation có toast rõ",
      "} else {" in klipy
      and "R.string.sticker_send_failed" in klipy
      and "generation == inputGeneration" in klipy)
check("klipy: post bắt Throwable + reset cờ finally",
      "catch (e: Throwable)" in klipy
      and "klipySendInFlight = false" in klipy)
check("klipy: Thread.start trong try bắt Throwable",
      "start klipy thread failed" in SVC)
file_click = SVC[SVC.index("private fun onStickerFileClicked"):
                 SVC.index("private fun onKlipyClicked")]
check("file: Thread.start trong try, lỗi reset cờ + toast",
      "start sticker thread failed" in file_click
      and "fileSendInFlight = false" in file_click)
share = SVC[SVC.index("private fun shareStickerFile"):]
share = share[:share.index("Clipboard ảnh (v2.9")]
check("share: Thread.start trong try bắt Throwable",
      "start share thread failed" in share)
clip = SVC[SVC.index("private fun copyStickerToClipboard"):
           SVC.index("private fun shareStickerFile")]
check("clipboard: bắt Throwable trả false cho caller toast",
      "catch (e: Throwable)" in clip)

# ---------- Manifest v3.5 gồm file mới ----------

for rel in [
    "stickers/StickerAlphaRepair.kt",
    "stickers/AnimatedGifResizer.kt",
    "tests/sticker_alpha_repair_v35_test.py",
    "tests/kotlin/StickerAlphaRepairHarness.kt",
]:
    check(f"manifest gồm {rel}", rel in MANIFEST_PY)

print(f"passed={passed} failed={failed}")
raise SystemExit(1 if failed else 0)
