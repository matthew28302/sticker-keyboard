# -*- coding: utf-8 -*-
"""
Test chọn định dạng sticker v2.5: mirror StickerSendPlanner.kt +
parser kích thước AnimatedImage.dimensions + khẳng định source
(WebP động nhỏ trong suốt thắng GIF to nền đen ở Zalo, tĩnh >512
thu nhỏ, fallback tĩnh/clipboard báo rõ, sticker meo_* không hồi quy).
Chạy: python3 tests/sticker_send_plan_test.py
"""
import pathlib
import struct
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
PLANNER_KT = (BASE / "stickers/StickerSendPlanner.kt").read_text()
ANIMATED_KT = (BASE / "stickers/AnimatedImage.kt").read_text()
KLIPY_KT = (BASE / "stickers/KlipyClient.kt").read_text()
MEDIA_KT = (BASE / "stickers/MediaMime.kt").read_text()
SVC = (BASE / "StickerKeyboardService.kt").read_text()

passed = failed = 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name)


MAX_PX = 512
WHATSAPP_STICKER = "image/webp.wasticker"


def is_whatsapp(pkg):
    return pkg in ("com.whatsapp", "com.whatsapp.w4b")


def mime_supported(supported, mime, pkg):
    if supported is None:
        return False
    offered = [mime]
    if mime == "image/webp" and is_whatsapp(pkg):
        offered = [WHATSAPP_STICKER, "image/webp"]
    for o in offered:
        if o in supported:
            return True
    for o in offered:
        t = o.split("/")[0]
        if "*/*" in supported or f"{t}/*" in supported \
                or "image/*" in supported:
            return True
    return False


def mime_rank(m, pkg=""):
    if m.startswith("video/"):
        return 99
    if pkg in ("com.facebook.orca", "com.facebook.mlite"):
        return {"image/gif": 0, "image/webp": 1, "image/png": 2}.get(m, 3)
    return {"image/webp": 0, "image/png": 1, "image/gif": 2}.get(m, 3)


def size_rank(c):
    d = max(c["w"], c["h"])
    return 0 if 1 <= d <= MAX_PX else (1 if d == 0 else 2)


def best(cands, pkg=""):
    # v2.8: MIME đúng dạng app đích TRƯỚC kích thước.
    def key(c):
        d = max(c["w"], c["h"])
        return (mime_rank(c["mime"], pkg), size_rank(c),
                -d if size_rank(c) == 0 else d)
    return sorted(cands, key=key)[0]


def choose(pkg, supported, cands):
    """Mirror StickerSendPlanner.choose -> (candidate, static_fallback)|None"""
    if not cands:
        return None
    sup = [c for c in cands if not c["mime"].startswith("video/")
           and mime_supported(supported, c["mime"], pkg)]
    anim = [c for c in sup if c["animated"]]
    if anim:
        return best(anim, pkg), False
    stat = [c for c in sup if not c["animated"]]
    if stat:
        return best(stat, pkg), any(c["animated"] for c in cands)
    return None


def cand(cid, mime, animated, w, h):
    return {"id": cid, "mime": mime, "animated": animated, "w": w, "h": h}


ZALO = "com.zing.zalo"
# Ca lỗi user v2.4: GIF động to vs WebP động nhỏ trong suốt ở Zalo
r = choose(ZALO, ["image/webp", "image/gif", "image/png"], [
    cand("gif", "image/gif", True, 480, 480),
    cand("webp", "image/webp", True, 320, 320),
])
check("Zalo: WebP động nhỏ thắng GIF động to", r[0]["id"] == "webp"
      and r[1] is False)
r = choose(ZALO, ["image/webp", "image/gif"], [
    cand("webp", "image/webp", True, 800, 800),
    cand("tinywebp", "image/webp", True, 220, 220),
    cand("gif", "image/gif", True, 480, 480),
])
check("Zalo: tinywebp <=512 thắng webp 800 + gif", r[0]["id"] == "tinywebp")
r = choose(ZALO, ["image/webp", "image/gif"], [
    cand("tinywebp", "image/webp", True, 110, 110),
    cand("webp", "image/webp", True, 320, 320),
])
check("cùng <=512 lấy bản nét hơn", r[0]["id"] == "webp")
r = choose(ZALO, ["image/gif", "image/png"], [
    cand("webp", "image/webp", True, 320, 320),
    cand("gif", "image/gif", True, 480, 480),
])
check("Zalo không nhận webp -> GIF động (giữ động)",
      r[0]["id"] == "gif" and r[1] is False)
r = choose(ZALO, ["image/png"], [
    cand("webp", "image/webp", True, 320, 320),
    cand("png", "image/png", False, 320, 320),
])
check("không nhận MIME động -> tĩnh + cờ báo", r[0]["id"] == "png" and r[1])
r = choose("com.whatsapp", [WHATSAPP_STICKER],
           [cand("webp", "image/webp", True, 512, 512)])
check("WhatsApp wasticker nhận WebP động", r[0]["id"] == "webp")
r = choose("org.telegram.messenger", ["image/webp", "image/gif"], [
    cand("gif", "image/gif", True, 480, 480),
    cand("webp", "image/webp", True, 512, 512),
])
check("Telegram WebP động sticker native", r[0]["id"] == "webp")
r = choose("com.facebook.orca", ["image/webp", "image/gif"], [
    cand("gif", "image/gif", True, 480, 480),
    cand("webp", "image/webp", True, 320, 320),
])
check("Messenger GIF động native thắng WebP (v2.8)", r[0]["id"] == "gif")
check("không format nào được nhận -> None (clipboard fallback)",
      choose(ZALO, ["text/plain"],
             [cand("gif", "image/gif", True, 480, 480)]) is None)
r = choose(ZALO, ["image/png", "image/webp"], [
    cand("webp", "image/webp", False, 512, 512),
    cand("png", "image/png", False, 512, 512),
])
check("tĩnh: webp trong suốt, không cờ fallback",
      r[0]["id"] == "webp" and r[1] is False)


# --- Parser kích thước (mirror AnimatedImage.dimensions) ---
def dimensions(b):
    if len(b) >= 6 and b[:4] == b"GIF8":
        return struct.unpack_from("<HH", b, 6)
    if len(b) >= 24 and b[1:4] == b"PNG":
        return struct.unpack_from(">II", b, 16)
    if len(b) >= 21 and b[:4] == b"RIFF" and b[8:12] == b"WEBP":
        fourcc = b[12:16]
        if fourcc == b"VP8X":
            w = 1 + b[24] + (b[25] << 8) + (b[26] << 16)
            h = 1 + b[27] + (b[28] << 8) + (b[29] << 16)
            return w, h
        if fourcc == b"VP8L" and b[20] == 0x2F:
            bits = struct.unpack_from("<I", b, 21)[0]
            return 1 + (bits & 0x3FFF), 1 + ((bits >> 14) & 0x3FFF)
    return None


gif = b"GIF89a" + struct.pack("<HH", 480, 200) + b"\x00\x00\x00\x3b"
check("GIF dims", dimensions(gif) == (480, 200))
png = b"\x89PNG\r\n\x1a\n" + b"\x00" * 8 + struct.pack(">II", 512, 512)
check("PNG dims", dimensions(png) == (512, 512))
webp = bytearray(30)
webp[0:4] = b"RIFF"; webp[8:12] = b"WEBP"; webp[12:16] = b"VP8X"
webp[24:27] = (319).to_bytes(3, "little")
webp[27:30] = (239).to_bytes(3, "little")
check("WebP VP8X dims", dimensions(bytes(webp)) == (320, 240))
check("file hỏng dims None", dimensions(b"\x01\x02\x03") is None)

# --- Khẳng định source ---
check("planner trần 512", "STICKER_MAX_PX = 512" in PLANNER_KT)
check("dimensions parser trong AnimatedImage",
      "fun dimensions(" in ANIMATED_KT and "VP8X" in ANIMATED_KT
      and "VP8L" in ANIMATED_KT)
check("KLIPY giữ tinywebp/tinygif",
      "tinyWebpUrl" in KLIPY_KT and "tinyGifUrl" in KLIPY_KT)
check("KLIPY chọn theo planner + contentMimeTypes",
      "StickerSendPlanner.choose" in KLIPY_KT
      and "supportedMimes" in KLIPY_KT)
check("thứ tự format webp trước gif",
      'listOf("image/webp", "image/gif")' in MEDIA_KT
      and '"webp", "tinywebp", "gif", "tinygif"' in MEDIA_KT)
check("tĩnh >512 thu nhỏ trong suốt",
      "toResizedTransparentFile" in SVC
      and "STICKER_MAX_PX" in SVC)
check("GIF tĩnh mọi app sang PNG trong suốt",
      "isGif -> {" in SVC
      and 'toResizedTransparentFile(file, "image/png")' in SVC)
# v2.8: MIME đúng dạng app đích thắng kích thước (GIF không thành video)
r = choose(ZALO, ["image/webp", "image/gif"], [
    cand("webp800", "image/webp", True, 800, 800),
    cand("gif220", "image/gif", True, 220, 220),
])
check("Zalo WebP động 800 thắng GIF tiny (không thành video)", r[0]["id"] == "webp800")
r = choose(ZALO, ["image/webp", "image/gif"], [
    cand("webp0", "image/webp", True, 0, 0),
    cand("gif320", "image/gif", True, 320, 320),
])
check("Zalo WebP không rõ cỡ thắng GIF 320", r[0]["id"] == "webp0")
check("planner source mimeRank trước sizeRank (v2.8)",
      PLANNER_KT.index("mimeRank(it.mimeType, targetPackage)")
      < PLANNER_KT.index("sizeRank(it)"))
check("planner/MediaMime không gửi video/*",
      'startsWith("video/")' in PLANNER_KT
      and 'startsWith("video/")' in MEDIA_KT
      and "animatedMimeRank" in MEDIA_KT)
r = choose("org.telegram.messenger", ["image/webp", "image/gif", "video/mp4"], [
    cand("mp4", "video/mp4", True, 320, 320),
    cand("webp", "image/webp", True, 512, 512),
])
check("Telegram không chọn video/mp4", r[0]["id"] == "webp")
r = choose("com.facebook.mlite", ["image/webp", "image/gif"], [
    cand("webp", "image/webp", True, 320, 320),
    cand("tinygif", "image/gif", True, 220, 220),
])
check("Messenger Lite GIF động native", r[0]["id"] == "tinygif")
check("fallback tĩnh báo toast rõ",
      "sticker_animated_static_fallback" in SVC
      and "staticFallback" in SVC)
check("fallback clipboard file động + toast",
      "sticker_animated_clipboard_fallback" in SVC)
check("Messenger tĩnh vuông 512 giữ nguyên",
      "toSquareWebPFile" in SVC)
check("động không transcode (guard !animated)",
      "if (!animated) {" in SVC)

print(f"\nsticker_send_plan_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
