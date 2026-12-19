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
    # v3.4: chỉ WhatsApp phát WebP động; app khác GIF giữ động.
    if m.startswith("video/"):
        return 99
    if pkg in ("com.whatsapp", "com.whatsapp.w4b"):
        return {"image/webp": 0, "image/gif": 1, "image/png": 2}.get(m, 3)
    return {"image/gif": 0, "image/webp": 1, "image/png": 2}.get(m, 3)


def size_rank(c):
    d = max(c["w"], c["h"])
    return 0 if 1 <= d <= MAX_PX else (1 if d == 0 else 2)


def _animated_max_px(mime):
    return 240 if mime == "image/gif" else 512


def best(cands, pkg=""):
    # R2: động dùng được theo animatedMimeRank trước trần kích
    # thước (GIF 800 chờ thu 240 thắng WebP 512 một khung);
    # WebP/APNG quá trần phải hạ tĩnh xếp sau; tĩnh giữ trần
    # 512 trước MIME như audit v2.9.
    def sharp(c):
        d = max(c["w"], c["h"])
        if size_rank(c) != 0:
            return d
        if pkg == "com.zing.zalo":
            return -d if d <= 384 else d
        return -d
    def unusable(c):
        d = max(c["w"], c["h"])
        return 1 if c["animated"] and c["mime"] != "image/gif" \
            and not (1 <= d <= _animated_max_px(c["mime"])) else 0
    def key(c):
        return (unusable(c),
                mime_rank(c["mime"], pkg) if c["animated"] else 0,
                size_rank(c),
                0 if c.get("bytes", 0) <= 1_000_000 else 1,
                mime_rank(c["mime"], pkg), sharp(c),
                c.get("bytes", 0))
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


def cand(cid, mime, animated, w, h, size_bytes=0):
    return {"id": cid, "mime": mime, "animated": animated, "w": w,
            "h": h, "bytes": size_bytes}


ZALO = "com.zing.zalo"
# Ca lỗi user v2.4: GIF động to vs WebP động nhỏ trong suốt ở Zalo
r = choose(ZALO, ["image/webp", "image/gif", "image/png"], [
    cand("gif", "image/gif", True, 480, 480),
    cand("webp", "image/webp", True, 320, 320),
])
check("Zalo: GIF động thắng WebP động (v3.4 giữ động, thu 240)",
      r[0]["id"] == "gif" and r[1] is False)
r = choose(ZALO, ["image/webp", "image/gif"], [
    cand("webp", "image/webp", True, 800, 800),
    cand("tinywebp", "image/webp", True, 220, 220),
    cand("gif", "image/gif", True, 480, 480),
])
check("Zalo: GIF 480 thắng WebP (thu 240 khi gửi, v3.4)", r[0]["id"] == "gif")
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
check("Telegram GIF động thắng WebP một khung (v3.4)",
      r[0]["id"] == "gif")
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
check("KLIPY ưu tiên động nhỏ gửi thẳng (v3.4)",
      "animated && !prepared.needsResize" in KLIPY_KT
      and "StickerSendPlanner.choose" not in KLIPY_KT)
check("thứ tự format tiny theo app (v3.4)",
      'listOf("tinywebp", "tinygif", "webp", "gif")' in MEDIA_KT
      and 'listOf("tinygif", "tinywebp", "gif", "webp")' in MEDIA_KT)
check("tĩnh >512 thu nhỏ trong suốt",
      "toResizedTransparentFile" in SVC
      and "STICKER_MAX_PX" in SVC)
check("GIF tĩnh mọi app sang PNG trong suốt",
      "isGif -> {" in SVC
      and 'toResizedTransparentFile(' in SVC
      and 'sourceFile, "image/png"' in SVC)
# Audit cuối v2.9: trần cứng 512 trước MIME (bản nhỏ khác MIME
# thắng bản >512 đúng MIME, không gửi to đùng vào Zalo)
r = choose(ZALO, ["image/webp", "image/gif"], [
    cand("webp800", "image/webp", True, 800, 800),
    cand("gif220", "image/gif", True, 220, 220),
])
check("Zalo tinygif 220 thắng WebP động 800", r[0]["id"] == "gif220")
r = choose(ZALO, ["image/webp", "image/gif"], [
    cand("webp0", "image/webp", True, 0, 0),
    cand("gif320", "image/gif", True, 320, 320),
])
check("Zalo GIF 320 rõ cỡ thắng WebP không rõ cỡ", r[0]["id"] == "gif320")
check("planner source animatedMimeRank trước sizeRank (R2)",
      "unusableAnimatedRank" in PLANNER_KT
      and PLANNER_KT.index("unusableAnimatedRank(it)")
      < PLANNER_KT.index("sizeRank(it)"))
r = choose("org.telegram.messenger", ["image/webp", "image/gif"], [
    cand("gif800", "image/gif", True, 800, 800),
    cand("webp512", "image/webp", True, 512, 512),
])
check("R2 Telegram GIF 800 chờ thu thắng WebP 512 một khung",
      r[0]["id"] == "gif800")
r = choose("com.facebook.orca", ["image/webp", "image/gif"], [
    cand("tinygif300", "image/gif", True, 300, 300),
    cand("tinywebp", "image/webp", True, 220, 220),
])
check("R2 Messenger tinygif 300 chờ thu thắng tinywebp",
      r[0]["id"] == "tinygif300")
r = choose("com.whatsapp", [WHATSAPP_STICKER, "image/gif"], [
    cand("webp800", "image/webp", True, 800, 800),
    cand("gif220", "image/gif", True, 220, 220),
])
check("WhatsApp WebP 800 hạ tĩnh thua GIF 220 động",
      r[0]["id"] == "gif220")
r = choose("com.whatsapp", [WHATSAPP_STICKER, "image/gif"], [
    cand("webp512", "image/webp", True, 512, 512),
    cand("gif800", "image/gif", True, 800, 800),
])
check("WhatsApp WebP 512 động vẫn thắng GIF 800",
      r[0]["id"] == "webp512")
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
check("GIF động thu 240, WebP >512 hạ tĩnh khung đầu (v3.4)",
      "oversizeStaticFallback" in SVC
      and "AnimatedGifResizer.resize(" in SVC
      and "GIF_MAX_PX = 240" in PLANNER_KT)

print(f"\nsticker_send_plan_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
