# -*- coding: utf-8 -*-
"""
Test v3.4: GIF sticker gửi nhỏ gọn (cạnh dài <=240) + trong suốt thật.

Bối cảnh: GIF import 512/384 trong suốt thật nhưng gửi nguyên file
(trần cũ <=512) nên Telegram PC/điện thoại xếp vào animation, bong
bóng phóng hết chiều ngang, alpha bệt trắng/đen; sticker tĩnh WebP
384 + sticker Telegram gốc hiển thị nhỏ gọn. Mirror pipeline
AnimatedGifResizer.kt (decode composite -> tách nền đục đồng nhất
-> scale area-average premultiplied -> quantize -> encode giữ
frame/delay/loop) + mirror LZW encode/decode đúng logic Kotlin,
kiểm đầu ra bằng PIL độc lập. Nguồn mô phỏng: import 512, bộ crawl
Loopy 320/thỏ 320/Bubu 512/Mochi 384, KLIPY tinygif 220/gif 800,
GIF nền đục kiểu Pinterest, nền không đồng nhất, GIF nhỏ đã trong
suốt (giữ nguyên byte), hồi quy gửi tĩnh qua assert source.
Chạy: python3 tests/gif_compact_v34_test.py
"""
import io
import json
import pathlib
import random
import struct
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageSequence

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
RESIZER_KT = (BASE / "stickers/AnimatedGifResizer.kt").read_text()
PLANNER_KT = (BASE / "stickers/StickerSendPlanner.kt").read_text()
MEDIA_KT = (BASE / "stickers/MediaMime.kt").read_text()
KLIPY_KT = (BASE / "stickers/KlipyClient.kt").read_text()
SVC = (BASE / "StickerKeyboardService.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
UPDATE_JSON = json.loads((ROOT / "update.json").read_text())

passed = failed = 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name)


GIF_MAX_PX = 240
ALPHA_THRESHOLD = 128

# ---------- Mirror LZW đúng logic Kotlin ----------


def lzw_encode(indices, min_code=8):
    clear, eoi = 1 << min_code, (1 << min_code) + 1
    bits = []

    def emit(code, size):
        for i in range(size):
            bits.append((code >> i) & 1)

    table = {}
    next_code, code_size = eoi + 1, min_code + 1
    emit(clear, code_size)
    prefix = indices[0]
    for pixel in indices[1:]:
        key = (prefix << 8) | pixel
        if key in table:
            prefix = table[key]
            continue
        emit(prefix, code_size)
        table[key] = next_code
        next_code += 1
        if next_code - 1 >= (1 << code_size) and code_size < 12:
            code_size += 1
        if next_code > 4094:
            emit(clear, code_size)
            table, next_code, code_size = {}, eoi + 1, min_code + 1
        prefix = pixel
    emit(prefix, code_size)
    emit(eoi, code_size)
    out = bytearray()
    for i in range(0, len(bits), 8):
        byte = 0
        for j, bit in enumerate(bits[i:i + 8]):
            byte |= bit << j
        out.append(byte)
    return bytes(out)


def lzw_decode(data, min_code, expected):
    clear, eoi = 1 << min_code, (1 << min_code) + 1
    bitpos = 0

    def read(size):
        nonlocal bitpos
        value = 0
        for i in range(size):
            value |= ((data[bitpos // 8] >> (bitpos % 8)) & 1) << i
            bitpos += 1
        return value

    def reset():
        return [[i] for i in range(clear)] + [[], []]

    table, code_size, prev, out = reset(), min_code + 1, None, []
    while len(out) < expected:
        code = read(code_size)
        if code == clear:
            table, code_size, prev = reset(), min_code + 1, None
            continue
        if code == eoi:
            break
        if prev is None:
            entry = table[code]
            out += entry
            prev = entry
            continue
        entry = table[code] if code < len(table) and table[code] \
            else prev + [prev[0]]
        out += entry
        if len(table) < 4096:
            table.append(prev + [entry[0]])
            if len(table) == (1 << code_size) and code_size < 12:
                code_size += 1
        prev = entry
    return out[:expected]


def gif_with_indices(indices, w, h):
    data = lzw_encode(indices)
    sub = b"".join(bytes([len(data[i:i + 255])]) + data[i:i + 255]
                   for i in range(0, len(data), 255)) + b"\x00"
    pal = b"".join(bytes([i, i, i]) for i in range(256))
    return (b"GIF89a" + struct.pack("<HH", w, h) + bytes([0xF7, 0, 0])
            + pal + b"\x2c" + struct.pack("<HHHH", 0, 0, w, h)
            + b"\x00\x08" + sub + b"\x3b")


random.seed(34)
for name, indices, w, h in [
    ("random", [random.randrange(256) for _ in range(240 * 240)], 240, 240),
    ("pattern", [(x // 7 + y // 5) % 13
                 for y in range(240) for x in range(240)], 240, 240),
    ("solid", [7] * (240 * 240), 240, 240),
]:
    gif = gif_with_indices(indices, w, h)
    im = Image.open(io.BytesIO(gif))
    im.load()
    check(f"LZW encode Kotlin-mirror PIL đọc đúng {name}",
          list(im.getdata()) == indices)
    check(f"LZW decode Kotlin-mirror đúng {name}",
          lzw_decode(lzw_encode(indices), 8, w * h) == indices)

# ---------- Mirror pipeline AnimatedGifResizer ----------


def _border(arr):
    return np.concatenate([arr[0], arr[-1], arr[:, 0], arr[:, -1]])


def border_opaque_frac(arr):
    border = _border(arr)
    return (border[:, 3] >= ALPHA_THRESHOLD).mean()


def border_bg(arr, min_uniform=0.85):
    border = _border(arr)
    opaque = border[border[:, 3] >= ALPHA_THRESHOLD]
    if len(opaque) < len(border) * 0.9:
        return None
    bg = np.median(opaque[:, :3], axis=0)
    dist = np.sqrt(((opaque[:, :3].astype(float) - bg) ** 2).sum(axis=1))
    return bg if (dist <= 36).mean() >= min_uniform else None


def border_support(arr, bg):
    border = _border(arr)
    dist = np.sqrt(((border[:, :3].astype(float) - bg) ** 2).sum(axis=1))
    return ((border[:, 3] >= ALPHA_THRESHOLD) & (dist <= 36)).mean()


def remove_bg_color(arr, bg):
    """Mirror removeBackgroundWithColor: flood biên + khử quầng
    6 vòng ngưỡng 60..140."""
    h, w = arr.shape[:2]
    dist = np.sqrt(((arr[:, :, :3].astype(float) - bg) ** 2).sum(axis=2))
    candidate = (dist <= 36) & (arr[:, :, 3] >= ALPHA_THRESHOLD)
    visited = np.zeros((h, w), bool)
    stack = [(0, x) for x in range(w)] + [(h - 1, x) for x in range(w)] \
        + [(y, 0) for y in range(h)] + [(y, w - 1) for y in range(h)]
    stack = [(y, x) for y, x in stack if candidate[y, x]]
    for y, x in stack:
        visited[y, x] = True
    while stack:
        y, x = stack.pop()
        for ny, nx in ((y - 1, x), (y + 1, x), (y, x - 1), (y, x + 1)):
            if 0 <= ny < h and 0 <= nx < w and candidate[ny, nx] \
                    and not visited[ny, nx]:
                visited[ny, nx] = True
                stack.append((ny, nx))
    result = arr.copy()
    result[visited] = 0
    for threshold in (60, 76, 92, 108, 124, 140):
        near = np.zeros((h, w), bool)
        near[1:] |= visited[:-1]
        near[:-1] |= visited[1:]
        near[:, 1:] |= visited[:, :-1]
        near[:, :-1] |= visited[:, 1:]
        fringe = near & ~visited & (dist <= threshold) \
            & (arr[:, :, 3] >= ALPHA_THRESHOLD)
        if not fringe.any():
            break
        visited |= fringe
        result[fringe] = 0
    return result


def remove_bg_consistent(frames):
    """Mirror removeBackgroundConsistent (R1): cụm màu nền chốt
    theo đa số frame đục, flood mọi frame bằng màu đã chốt."""
    before = [(a[:, :, 3] < ALPHA_THRESHOLD).mean() for a in frames]
    opaque_idx = [i for i, a in enumerate(frames)
                  if before[i] < 0.85 and border_opaque_frac(a) >= 0.85]
    if not opaque_idx:
        return frames, False
    clusters = []  # dict color/strict/supporting(set)
    for i in opaque_idx:
        strict = border_bg(frames[i], 0.85)
        candidate = strict if strict is not None \
            else border_bg(frames[i], 0.72)
        if candidate is None:
            continue
        trial = remove_bg_color(frames[i], candidate)
        frac = (trial[:, :, 3] < ALPHA_THRESHOLD).mean()
        if not (0.03 <= frac <= 0.95) or frac - before[i] < 0.03:
            continue
        cluster = next(
            (c for c in clusters
             if np.sqrt(((c["color"] - candidate) ** 2).sum()) <= 36),
            None)
        if cluster is None:
            cluster = {"color": candidate, "strict": 0,
                       "prov": 0, "supporting": set()}
            clusters.append(cluster)
        cluster["prov"] += 1
        if strict is not None:
            cluster["strict"] += 1
    if not clusters:
        return frames, False
    for cluster in sorted(clusters, key=lambda c: -c["prov"])[:8]:
        for i in opaque_idx:
            if border_support(frames[i], cluster["color"]) < 0.60:
                continue
            trial = remove_bg_color(frames[i], cluster["color"])
            frac = (trial[:, :, 3] < ALPHA_THRESHOLD).mean()
            if 0.03 <= frac <= 0.95 and frac - before[i] >= 0.03:
                cluster["supporting"].add(i)
    accepted = [c for c in clusters
                if len(c["supporting"]) >= 1
                and (c["strict"] >= 1 or len(c["supporting"]) >= 2)]
    supporting = set()
    for c in accepted:
        supporting |= c["supporting"]
    if not accepted or len(supporting) * 2 <= len(opaque_idx):
        return frames, False
    processed, removed_any = [], False
    for i, arr in enumerate(frames):
        if before[i] >= 0.85:
            processed.append(arr)
            continue
        cluster = max(accepted,
                      key=lambda c: border_support(arr, c["color"]))
        if border_support(arr, cluster["color"]) < 0.05:
            processed.append(arr)
            continue
        removed = remove_bg_color(arr, cluster["color"])
        frac = (removed[:, :, 3] < ALPHA_THRESHOLD).mean()
        if frac > 0.99 or frac - before[i] < 0.005:
            processed.append(arr)
        else:
            processed.append(removed)
            removed_any = True
    return (processed, True) if removed_any else (frames, False)


def scale_frame(arr, dst_w, dst_h):
    src_h, src_w = arr.shape[:2]
    if (src_w, src_h) == (dst_w, dst_h):
        return arr.copy()
    premul = arr.astype(float)
    premul[:, :, :3] *= (arr[:, :, 3:4].astype(float) / 255.0)
    # Area-average bằng resize BOX trên premultiplied (xấp xỉ mirror).
    channels = []
    for c in range(4):
        im = Image.fromarray(
            np.clip(premul[:, :, c], 0, 255).astype(np.uint8))
        channels.append(np.asarray(
            im.resize((dst_w, dst_h), Image.BOX)).astype(float))
    alpha = channels[3]
    out = np.zeros((dst_h, dst_w, 4), np.uint8)
    opaque = alpha >= ALPHA_THRESHOLD
    for c in range(3):
        vals = np.zeros_like(alpha)
        vals[opaque] = channels[c][opaque] * 255.0 / alpha[opaque]
        out[:, :, c] = np.clip(vals, 0, 255).astype(np.uint8)
    out[:, :, 3] = np.where(opaque, 255, 0).astype(np.uint8)
    out[~opaque] = 0
    return out


def compact_gif(data, target=GIF_MAX_PX):
    """Mirror AnimatedGifResizer.resize -> dict kết quả."""
    im = Image.open(io.BytesIO(data))
    frames = [np.asarray(f.convert("RGBA")).copy()
              for f in ImageSequence.Iterator(im)]
    delays = []
    im2 = Image.open(io.BytesIO(data))
    for f in ImageSequence.Iterator(im2):
        delays.append(f.info.get("duration", 100))
    loop = im.info.get("loop")
    src_w, src_h = im.size
    processed, removed_any = remove_bg_consistent(frames)
    first_transp = (processed[0][:, :, 3] < ALPHA_THRESHOLD).mean()
    if max(src_w, src_h) <= target and not removed_any:
        # Đã nhỏ + không tách được nền (trong suốt hoặc gradient
        # đục): giữ nguyên byte gốc, không re-encode phình.
        return {"bytes": data, "w": src_w, "h": src_h,
                "frames": len(frames), "loop": loop, "delays": delays,
                "transp": first_transp, "removed": False,
                "unchanged": True}
    scale = min(1.0, target / max(src_w, src_h))
    dst_w = max(1, round(src_w * scale))
    dst_h = max(1, round(src_h * scale))
    scaled = [Image.fromarray(scale_frame(a, dst_w, dst_h))
              for a in processed]
    # Quantize 255 màu + trong suốt, encode giữ delay/loop.
    pal_frames = []
    for frame in scaled:
        alpha = frame.getchannel("A")
        pal = frame.convert("RGB").quantize(
            colors=255, method=Image.MEDIANCUT)
        pal.paste(255, mask=alpha.point(lambda a: 255 if a < 128 else 0))
        pal_frames.append(pal)
    out = io.BytesIO()
    save_kw = {"format": "GIF", "save_all": True,
               "append_images": pal_frames[1:], "duration": delays,
               "transparency": 255, "disposal": 2, "optimize": False}
    if loop is not None:
        save_kw["loop"] = loop
    pal_frames[0].save(out, **save_kw)
    result_bytes = out.getvalue()
    check_im = Image.open(io.BytesIO(result_bytes))
    first = np.asarray(check_im.convert("RGBA"))
    return {"bytes": result_bytes, "w": dst_w, "h": dst_h,
            "frames": len(frames), "loop": loop, "delays": delays,
            "transp": (first[:, :, 3] < ALPHA_THRESHOLD).mean(),
            "removed": removed_any, "unchanged": False}


def make_gif(size, frames_n=12, bg=None, loop=0, delay=80):
    """Nhân vật tròn có viền tối, dịch chuyển; bg None = trong suốt."""
    frames = []
    for i in range(frames_n):
        if bg is None:
            frame = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        elif bg == "gradient":
            arr = np.zeros((size, size, 4), np.uint8)
            arr[:, :, 0] = np.linspace(0, 255, size)[None, :]
            arr[:, :, 1] = np.linspace(255, 0, size)[:, None]
            arr[:, :, 3] = 255
            frame = Image.fromarray(arr)
        else:
            frame = Image.new("RGBA", (size, size), bg + (255,))
        draw = ImageDraw.Draw(frame)
        cx = size // 2 + int(size * 0.08 * np.sin(i / frames_n * 6.28))
        r = size // 4
        draw.ellipse([cx - r, size // 2 - r, cx + r, size // 2 + r],
                     fill=(214, 160, 140, 255), outline=(60, 35, 25, 255),
                     width=max(2, size // 64))
        draw.ellipse([cx - r // 3, size // 2 - r // 4,
                      cx - r // 6, size // 2 - r // 8],
                     fill=(40, 25, 20, 255))
        frames.append(frame)
    out = io.BytesIO()
    save_kw = {"format": "GIF", "save_all": True,
               "append_images": frames[1:], "duration": delay,
               "loop": loop, "disposal": 2, "optimize": False}
    if bg is None:
        save_kw["transparency"] = 0
    frames[0].save(out, **save_kw)
    return out.getvalue()


def verify_output(name, source, expect_w=None, expect_removed=None,
                  expect_unchanged=False):
    result = compact_gif(source)
    im = Image.open(io.BytesIO(result["bytes"]))
    frames = [f.convert("RGBA") for f in ImageSequence.Iterator(im)]
    delays = []
    im2 = Image.open(io.BytesIO(result["bytes"]))
    for f in ImageSequence.Iterator(im2):
        delays.append(f.info.get("duration", 0))
    src_im = Image.open(io.BytesIO(source))
    check(f"{name}: cạnh dài <=240", max(im.size) <= GIF_MAX_PX)
    if expect_w:
        check(f"{name}: đúng {expect_w}px", im.size[0] == expect_w)
    check(f"{name}: giữ số frame",
          len(frames) == getattr(src_im, "n_frames", 1))
    check(f"{name}: giữ loop", im.info.get("loop") == src_im.info.get("loop"))
    check(f"{name}: giữ delay", delays == result["delays"])
    # Composited từng frame (bắt ghost B1 delta/disposal 1):
    # tỉ lệ trong suốt đầu ra khớp nguồn từng frame, frame cuối
    # không tụt do bóng ma tích lũy.
    src_frames = [f.convert("RGBA")
                  for f in ImageSequence.Iterator(
                      Image.open(io.BytesIO(source)))]
    if len(src_frames) == len(frames) and not result["removed"]:
        diffs = []
        for sf, of in zip(src_frames, frames):
            s_transp = (np.asarray(sf)[:, :, 3] < 128).mean()
            o_transp = (np.asarray(of)[:, :, 3] < 128).mean()
            diffs.append(abs(o_transp - s_transp))
        check(f"{name}: composited trong suốt từng frame khớp nguồn",
              max(diffs) <= 0.03)
    arr = np.asarray(frames[0])
    corners = [arr[0, 0, 3], arr[0, -1, 3], arr[-1, 0, 3], arr[-1, -1, 3]]
    if expect_removed or result["transp"] >= 0.01:
        check(f"{name}: góc trong suốt thật", all(c < 128 for c in corners))
        check(f"{name}: tỉ lệ trong suốt >=10%", result["transp"] >= 0.10)
    if expect_removed is not None:
        check(f"{name}: backgroundRemoved={expect_removed}",
              result["removed"] == expect_removed)
    check(f"{name}: unchanged={expect_unchanged}",
          result["unchanged"] == expect_unchanged)
    check(f"{name}: dung lượng hợp lý <=800KB",
          len(result["bytes"]) <= 800_000)
    print(f"  {name}: {src_im.size} {len(source)}B -> {im.size} "
          f"{len(result['bytes'])}B frames={len(frames)} "
          f"transp={result['transp']:.1%} removed={result['removed']}")
    return result


# Mọi nguồn GIF: import 512, Bubu 512, Mochi 384, Loopy/thỏ 320,
# KLIPY gif thường 800, tinygif 220 (giữ nguyên), nền đục trắng,
# nền gradient không đồng nhất (không tách bừa).
verify_output("import/Bubu 512 trong suốt", make_gif(512), 240, False)
verify_output("Mochi 384 trong suốt", make_gif(384), 240, False)
verify_output("Loopy/thỏ 320 trong suốt", make_gif(320), 240, False)
verify_output("KLIPY gif 800", make_gif(800, frames_n=8), 240, False)
verify_output("KLIPY tinygif 220 giữ nguyên", make_gif(220), 220, False,
              expect_unchanged=True)
verify_output("loop hữu hạn 3", make_gif(512, loop=3), 240, False)
white = verify_output("nền trắng đục 512", make_gif(512, bg=(255, 255, 255)),
                      240, True)
verify_output("nền trắng đục nhỏ 220", make_gif(220, bg=(255, 255, 255)),
              220, True)
verify_output("delay 10ms giữ nguyên", make_gif(512, delay=10), 240, False)
# Nền trắng đục có sẵn lỗ trong suốt >=1%: vẫn tách nền.
_hole_frames = []
for _i in range(6):
    _f = Image.new("RGBA", (512, 512), (255, 255, 255, 255))
    _d = ImageDraw.Draw(_f)
    _cx = 256 + _i * 8
    _d.ellipse([_cx - 100, 156, _cx + 100, 356],
               fill=(214, 160, 140, 255),
               outline=(60, 35, 25, 255), width=8)
    # Lỗ trong suốt rải trong lòng nền (không chạm biên, biên
    # vẫn đồng nhất trắng): tổng >1% diện tích.
    for _hy in range(24, 512, 64):
        for _hx in range(24, 512, 64):
            _d.rectangle([_hx, _hy, _hx + 11, _hy + 11],
                         fill=(0, 0, 0, 0))
    _alpha = _f.getchannel("A")
    _pal = _f.convert("RGB").quantize(colors=255, method=Image.MEDIANCUT)
    _pal.paste(255, mask=_alpha.point(lambda a: 255 if a < 128 else 0))
    _hole_frames.append(_pal)
_hole_out = io.BytesIO()
_hole_frames[0].save(_hole_out, format="GIF", save_all=True,
                     append_images=_hole_frames[1:], duration=80,
                     loop=0, transparency=255, disposal=2,
                     optimize=False)
verify_output("nền trắng đục có lỗ trong suốt", _hole_out.getvalue(),
              240, True)
grad = compact_gif(make_gif(512, bg="gradient"))
check("nền gradient không tách bừa", grad["removed"] is False)
check("nền gradient vẫn thu 240", grad["w"] == 240)

# ---- R1: tách nền nhất quán mọi frame (mirror + harness Kotlin
# thật GifCompactV34Harness cùng ca) ----
_PALETTE = [0, 0, 0, 214, 60, 50, 255, 255, 255, 30, 30, 40,
            0, 0, 0, 232, 232, 232, 208, 208, 208, 184, 184, 184] \
    + [20, 20, 20] * 8


def _pal_gif(index_frames, size):
    frames = []
    for indices in index_frames:
        frame = Image.fromarray(indices.astype(np.uint8), mode="P")
        frame.putpalette(_PALETTE)
        frames.append(frame)
    out = io.BytesIO()
    frames[0].save(out, format="GIF", save_all=True,
                   append_images=frames[1:], duration=80, loop=0,
                   transparency=0, disposal=2, optimize=False)
    return out.getvalue()


def _rect_frame(background, top, size=320):
    frame = np.full((size, size), background, np.uint8)
    frame[top:top + 116, 50:270] = 1
    return frame


def _frame_transp(data):
    return [(np.asarray(f.convert("RGBA"))[:, :, 3] < 128).mean()
            for f in ImageSequence.Iterator(Image.open(io.BytesIO(data)))]


for _name, _frames in [
    ("R1 chạm biên frame sau",
     [_rect_frame(2, 102), _rect_frame(2, 102), _rect_frame(2, 204)]),
    ("R1 chạm biên frame đầu",
     [_rect_frame(2, 204), _rect_frame(2, 102), _rect_frame(2, 102)]),
    ("R1 chạm biên mọi frame",
     [_rect_frame(2, 204), _rect_frame(2, 203), _rect_frame(2, 204)]),
    ("R1 nền đổi trắng sang đen",
     [_rect_frame(2, 102), _rect_frame(2, 102),
      _rect_frame(4, 102), _rect_frame(4, 102)]),
    ("R1 frame đầu trong suốt frame sau đục",
     [_rect_frame(0, 102), _rect_frame(2, 102), _rect_frame(2, 102)]),
]:
    _result = compact_gif(_pal_gif(_frames, 320))
    _fracs = _frame_transp(_result["bytes"])
    check(f"{_name}: tách nền mọi frame không nháy "
          f"{[round(f, 3) for f in _fracs]}",
          _result["removed"] and all(0.65 <= f <= 0.85 for f in _fracs)
          and max(_fracs) - min(_fracs) <= 0.05)

_split = _rect_frame(2, 102)
_split[:, 160:] = np.where(_split[:, 160:] == 2, 3, _split[:, 160:])
_minority = compact_gif(_pal_gif(
    [_rect_frame(2, 102), _split, _split, _split], 320))
check("R1 đa số không đồng nhất: không tách lẻ, đục nhất quán",
      _minority["removed"] is False
      and all(f < 0.01 for f in _frame_transp(_minority["bytes"])))

_grad220_src = make_gif(220, bg="gradient")
_grad220 = compact_gif(_grad220_src)
check("gradient 220 không tách được: giữ nguyên byte gốc",
      _grad220["unchanged"] and _grad220["bytes"] == _grad220_src)

_halo = []
for _i in range(3):
    _frame = np.full((320, 320), 2, np.uint8)
    _yy, _xx = np.mgrid[0:320, 0:320]
    _d2 = (_xx - (156 + _i * 4)) ** 2 + (_yy - 160) ** 2
    _frame[_d2 <= 86 ** 2] = 5
    _frame[_d2 <= 84 ** 2] = 6
    _frame[_d2 <= 82 ** 2] = 7
    _frame[_d2 <= 80 ** 2] = 3
    _halo.append(_frame)
_halo_result = compact_gif(_pal_gif(_halo, 320))
_halo_arr = np.asarray(
    Image.open(io.BytesIO(_halo_result["bytes"])).convert("RGBA"))
_gray = ((_halo_arr[:, :, 3] >= 128)
         & (_halo_arr[:, :, 0] == _halo_arr[:, :, 1])
         & (_halo_arr[:, :, 1] == _halo_arr[:, :, 2])
         & (_halo_arr[:, :, 0] >= 150)
         & (_halo_arr[:, :, 0] <= 240)).mean()
check(f"quầng anti-alias dày: hết viền xám (gray={_gray:.4f})",
      _halo_result["removed"] and _gray < 0.005)
# Nhân vật không bị ăn: diện tích đục sau tách nền ~ diện tích tròn.
arr = np.asarray(Image.open(io.BytesIO(white["bytes"])).convert("RGBA"))
opaque_ratio = (arr[:, :, 3] >= 128).mean()
check("tách nền không ăn nhân vật (đục 15-30%)",
      0.15 <= opaque_ratio <= 0.30)

# ---------- Planner/MediaMime mirror ----------
check("planner GIF_MAX_PX=240", "GIF_MAX_PX = 240" in PLANNER_KT)
check("planner animatedMaxPx GIF 240/WebP 512",
      'if (mimeType == "image/gif") GIF_MAX_PX else STICKER_MAX_PX'
      in PLANNER_KT)
check("planner needsResize theo MIME",
      "needsAnimatedResize(chosen)" in PLANNER_KT)
check("MediaMime WhatsApp WebP động hạng 0",
      "isWhatsApp(targetPackage) -> when (mimeType)" in MEDIA_KT)
check("KLIPY order WhatsApp tinywebp trước",
      'listOf("tinywebp", "tinygif", "webp", "gif")' in MEDIA_KT)
check("KLIPY order app khác tinygif trước (giữ động Telegram)",
      'listOf("tinygif", "tinywebp", "gif", "webp")' in MEDIA_KT)
check("KLIPY ưu tiên động nhỏ, tĩnh dự phòng",
      "animated && !prepared.needsResize" in KLIPY_KT
      and "deferredAnimated" in KLIPY_KT)
check("R2 WebP động non-WhatsApp hoãn khi GIF chưa thử/chờ thu",
      "betterPending" in KLIPY_KT and "betterWaiting" in KLIPY_KT
      and "animatedMimeRank" in KLIPY_KT
      and 'realMime == "image/gif"' in KLIPY_KT)
check("R2 harness Kotlin thật prepareForSend 3 ca tester",
      (ROOT / "tests/kotlin/KlipyAnimatedR2Harness.kt").is_file()
      and (ROOT / "tests/kotlin/stubs/ContextStub.kt").is_file())
check("KLIPY bỏ format app không nhận MIME",
      "mimeSupported" in KLIPY_KT and "anySupported" in KLIPY_KT)

# ---------- Service source ----------
check("Service GIF động qua AnimatedGifResizer",
      "AnimatedGifResizer.resize(" in SVC and "toCompactGifFile" in SVC)
check("Service cache gif-compact theo nguồn",
      '"gif-compact"' in SVC and "transcodeCacheFile(" in SVC)
check("Service resize lỗi -> thử 160 rồi gửi GIF gốc động, không hạ tĩnh (v4.2)",
      "toCompactGifFile(file, 160)" in SVC
      and "allowOversizeAnimated" in SVC
      and "oversizeStaticFallback = true" not in SVC)
check("Service ứng viên GIF động trần 240",
      "StickerSendPlanner.animatedMaxPx(mime)" in SVC)
check("Service share qua prepareSendPlan (không lọt gốc to)",
      SVC.count("prepareSendPlan(") >= 3
      and "không chia sẻ lọt" in SVC)
check("Resizer giữ loop NETSCAPE + disposal + interlace",
      "NETSCAPE" in RESIZER_KT and "disposal" in RESIZER_KT
      and "rowOrder" in RESIZER_KT)
check("Resizer tách nền flood-fill biên + guard đồng nhất",
      "removeBackgroundConsistent" in RESIZER_KT
      and "borderBackgroundColor" in RESIZER_KT
      and "0.85" in RESIZER_KT and "0.72" in RESIZER_KT
      and "borderSupport" in RESIZER_KT)
check("Resizer scale premultiplied alpha",
      "premultiplied" in RESIZER_KT and "ALPHA_THRESHOLD = 128"
      in RESIZER_KT)
check("Resizer đã nhỏ+trong suốt giữ nguyên byte",
      "unchanged = true" in RESIZER_KT)
check("Resizer trần bộ nhớ decode mọi frame",
      "MAX_DECODED_PIXELS" in RESIZER_KT)
check("B1 frame đầy canvas disposal 2, không delta/disposal 1",
      "(2 shl 2) or 0x01" in RESIZER_KT
      and "(1 shl 2) or 0x01" not in RESIZER_KT
      and "delta" not in RESIZER_KT.split("fun encode")[1]
      .split("lzwEncode")[0].replace("Delta", ""))
check("delay sàn 20ms, delay thường giữ nguyên (v4.2)",
      "delayMs = delayHundredths * 10" in RESIZER_KT
      and "max(2, frame.delayMs / 10)" in RESIZER_KT)
check("nền đục có sẵn ít alpha vẫn tách nền",
      "beforeFractions[it] < 0.85" in RESIZER_KT
      and "fraction - beforeFractions[index] >= 0.03" in RESIZER_KT)
check("share hạ tĩnh có toast",
      SVC.count("sticker_animated_oversize_static") >= 2)
check("KLIPY tiny tĩnh không dừng sớm, thử bản thường tìm động (v4.2)",
      "tiny tĩnh KHÔNG dừng sớm" in KLIPY_KT
      and "animatedUnavailable" in KLIPY_KT
      and "klipy_static_fallback" in SVC)
check("Resizer giảm màu khi vượt trần byte",
      "intArrayOf(255, 160, 96)" in RESIZER_KT)

# ---------- Hồi quy gửi tĩnh ----------
check("tĩnh Messenger vuông 512 giữ nguyên", "toSquareWebPFile" in SVC)
check("GIF tĩnh mọi app sang PNG trong suốt",
      "isGif -> {" in SVC
      and 'toResizedTransparentFile(' in SVC
      and 'sourceFile, "image/png"' in SVC)
check("tĩnh >512 thu nhỏ trong suốt",
      "toResizedTransparentFile" in SVC and "STICKER_MAX_PX" in SVC)
check("fallback tĩnh/clipboard toast rõ",
      "sticker_animated_static_fallback" in SVC
      and "sticker_animated_clipboard_fallback" in SVC)
_paste = SVC[SVC.index("private fun pasteClipboardImage"):]
check("clipboard ảnh user không bị thu nhỏ (không qua resizer)",
      "toCompactGifFile" not in _paste
      and "AnimatedGifResizer" not in _paste)

check("version 29/4.3", "versionCode = 29" in GRADLE
      and 'versionName = "4.3"' in GRADLE)
check("update.json giữ v4.2 đã điền sha/size (v4.3 chưa release)",
      UPDATE_JSON["versionCode"] == 28
      and UPDATE_JSON["versionName"] == "4.2"
      and UPDATE_JSON["sha256"] == "7a2731bc0289b4a3c347f3c9c1d20af6373c813630c7c703f7d1c2cc51054060"
      and UPDATE_JSON["sizeBytes"] == 84223164)

print(f"\ngif_compact_v34_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
