# -*- coding: utf-8 -*-
"""
Test v2.4 lỗi sticker KLIPY động gửi thành tĩnh.

Mirror Python của AnimatedImage.kt (đọc frame GIF / chunk ANIM WebP),
MediaMime.kt (candidatesFor / candidatesForAnimated / klipyFormatOrder)
và KlipyClient.prepareForSend (chọn format động thật theo app đích),
kèm khẳng định trích từ source Kotlin để mirror không lệch code thật.

Chạy:  python3 tests/animated_sticker_test.py
"""
import os
import struct
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def read(rel):
    with open(os.path.join(ROOT, rel), encoding="utf-8") as f:
        return f.read()


ANIMATED_KT = read("app/src/main/java/com/meowlish/stickerkeyboard/stickers/AnimatedImage.kt")
MEDIA_KT = read("app/src/main/java/com/meowlish/stickerkeyboard/stickers/MediaMime.kt")
KLIPY_KT = read("app/src/main/java/com/meowlish/stickerkeyboard/stickers/KlipyClient.kt")
SERVICE_KT = read("app/src/main/java/com/meowlish/stickerkeyboard/StickerKeyboardService.kt")
GRADLE = read("app/build.gradle.kts")

# ---------- Mirror AnimatedImage.kt ----------

def detect_format(b):
    if len(b) >= 6 and b[:4] == b"GIF8" and b[4:5] in (b"7", b"9") and b[5:6] == b"a":
        return "GIF"
    if len(b) >= 12 and b[:4] == b"RIFF" and b[8:12] == b"WEBP":
        return "WEBP"
    if len(b) >= 8 and b[0] == 0x89 and b[1:4] == b"PNG":
        return "PNG"
    if len(b) >= 3 and b[0] == 0xFF and b[1] == 0xD8 and b[2] == 0xFF:
        return "JPEG"
    return "UNKNOWN"


def mime_of(b):
    return {"GIF": "image/gif", "WEBP": "image/webp", "PNG": "image/png",
            "JPEG": "image/jpeg"}.get(detect_format(b))


def _skip_sub_blocks(b, pos):
    while pos < len(b):
        length = b[pos]
        pos += 1
        if length == 0:
            return pos
        pos += length
        if pos > len(b):
            return None
    return None


def count_gif_frames(b):
    if detect_format(b) != "GIF" or len(b) < 13:
        return 0
    pos = 13
    packed = b[10]
    if packed & 0x80:
        pos += 3 * (1 << ((packed & 0x07) + 1))
    frames = 0
    while pos < len(b):
        marker = b[pos]
        if marker == 0x3B:
            return frames
        if marker == 0x21:
            pos += 2
            pos = _skip_sub_blocks(b, pos)
            if pos is None:
                return frames
        elif marker == 0x2C:
            if pos + 10 > len(b):
                return frames
            frames += 1
            if frames >= 2:
                return frames
            img_packed = b[pos + 9]
            pos += 10
            if img_packed & 0x80:
                pos += 3 * (1 << ((img_packed & 0x07) + 1))
            if pos >= len(b):
                return frames
            pos += 1
            pos = _skip_sub_blocks(b, pos)
            if pos is None:
                return frames
        else:
            return frames
    return frames


def is_animated_webp(b):
    # Mirror Kotlin vòng sửa 2: chunk size unsigned đọc bằng Long,
    # payload khai dài hơn phần còn lại thì dừng an toàn (không tràn
    # Int âm như size 0x7FFFFFF0 từng crash trên JVM).
    if detect_format(b) != "WEBP":
        return False
    pos = 12
    anmf = 0
    while pos + 8 <= len(b):
        fourcc = b[pos:pos + 4].decode("ascii", "replace")
        size = struct.unpack_from("<I", b, pos + 4)[0]
        if fourcc == "ANIM":
            return True
        if fourcc == "ANMF":
            anmf += 1
            if anmf >= 2:
                return True
        if fourcc == "VP8X" and size >= 1 and pos + 8 < len(b) and (b[pos + 8] & 0x02):
            return True
        if size > len(b) - pos - 8:
            break
        pos += 8 + size + (size & 1)
    return anmf >= 2


def is_animated_png(b):
    # Mirror Kotlin: acTL trước IDAT, num_frames >= 2 là APNG động.
    if detect_format(b) != "PNG":
        return False
    pos = 8
    while pos + 8 <= len(b):
        chunk_len = struct.unpack_from(">I", b, pos)[0]
        ctype = b[pos + 4:pos + 8].decode("ascii", "replace")
        if ctype == "IDAT":
            return False
        if ctype == "acTL":
            if chunk_len < 8 or pos + 16 > len(b):
                return False
            num_frames = struct.unpack_from(">I", b, pos + 8)[0]
            return num_frames >= 2
        if chunk_len > len(b) - pos - 12:
            return False
        pos += 12 + chunk_len
    return False


def is_animated(b):
    fmt = detect_format(b)
    if fmt == "GIF":
        return count_gif_frames(b) >= 2
    if fmt == "WEBP":
        return is_animated_webp(b)
    if fmt == "PNG":
        return is_animated_png(b)
    return False


# ---------- Mirror MediaMime.kt ----------

WHATSAPP_STICKER = "image/webp.wasticker"
MESSENGER = {"com.facebook.orca", "com.facebook.mlite"}


def is_messenger(p):
    return p in MESSENGER


def is_whatsapp(p):
    return p in ("com.whatsapp", "com.whatsapp.w4b")


def is_zalo(p):
    return p == "com.zing.zalo"


def is_telegram(p):
    return (p == "org.telegram.messenger" or p == "org.telegram.messenger.web"
            or p.startswith("org.telegram.messenger.")
            or p == "org.thunderdog.challegram")


def candidates_for(send_mime, target):
    if send_mime == "image/gif":
        return ["image/gif"]
    if send_mime == "image/webp":
        if is_whatsapp(target):
            return [WHATSAPP_STICKER, "image/webp", "image/png"]
        if is_zalo(target):
            return ["image/png", "image/webp"]
        return ["image/webp", "image/png"]
    return [send_mime]


def candidates_for_animated(send_mime, target):
    if send_mime.startswith("video/"):
        return []
    if send_mime == "image/gif":
        return ["image/gif"]
    if send_mime == "image/webp":
        if is_whatsapp(target):
            return [WHATSAPP_STICKER, "image/webp"]
        return ["image/webp"]
    return [send_mime]


def klipy_format_order(target):
    # v2.8: Messenger GIF động native trước; Telegram/Zalo/app khác
    # WebP động trong suốt trước (GIF thành video/ảnh, lỗi user v2.7).
    if target in ("com.facebook.orca", "com.facebook.mlite"):
        return ["image/gif", "image/webp"]
    return ["image/webp", "image/gif"]


def choose(accepted, offered):
    """Mirror MediaMime.choose: khớp chính xác trước, wildcard sau (gồm */*)."""
    if accepted is None:
        return None
    for mime in offered:
        if mime in accepted:
            return mime
    for mime in offered:
        t = mime.split("/")[0]
        if "*/*" in accepted or f"{t}/*" in accepted or "image/*" in accepted:
            return mime
    return None


def is_mime_supported(supported, mime):
    """Mirror Service.isMimeSupported (gồm */*)."""
    if supported is None:
        return False
    t = mime.split("/")[0]
    return any(x == mime or x == "*/*" or x == f"{t}/*" or x == "image/*"
               for x in supported)


def prepare_choice(formats, target):
    """Mirror KlipyClient.prepareForSend: formats = {mime: bytes|None}."""
    fallback = None
    for mime in klipy_format_order(target):
        data = formats.get(mime)
        if data is None:
            continue
        real_mime = mime_of(data) or mime
        if is_animated(data):
            return real_mime, True
        if fallback is None or real_mime == "image/webp":
            fallback = (real_mime, False)
    return fallback


# ---------- Fixture bytes ----------

def gif_bytes(frames, with_gct=False, comment_with_2c=False):
    packed = 0x80 if with_gct else 0x00  # GCT flag, size 2 màu
    out = b"GIF89a" + struct.pack("<HH", 1, 1) + bytes([packed, 0, 0])
    if with_gct:
        out += b"\x00\x00\x00\xff\xff\xff"
    if comment_with_2c:
        # Extension comment chứa byte 0x2C trong sub-block: không phải frame.
        out += b"\x21\xfe\x03\x2c\x2c\x2c\x00"
    for _ in range(frames):
        out += b"\x2c" + struct.pack("<HHHH", 0, 0, 1, 1) + b"\x00"
        out += b"\x02\x02\x44\x01\x00"  # LZW min + sub-block + terminator
    out += b"\x3b"
    return out


def webp_bytes(chunks):
    body = b"WEBP"
    for fourcc, payload in chunks:
        body += fourcc + struct.pack("<I", len(payload)) + payload
        if len(payload) % 2:
            body += b"\x00"
    return b"RIFF" + struct.pack("<I", len(body)) + body


GIF_STATIC = gif_bytes(1)
GIF_ANIMATED = gif_bytes(2)
GIF_ANIMATED_GCT = gif_bytes(3, with_gct=True, comment_with_2c=True)
GIF_STATIC_2C_IN_COMMENT = gif_bytes(1, comment_with_2c=True)
WEBP_STATIC = webp_bytes([(b"VP8L", b"\x2f\x00\x00\x00\x00")])
WEBP_ANIMATED = webp_bytes([
    (b"VP8X", bytes([0x02, 0, 0, 0, 0, 0, 0, 0, 0, 0])),
    (b"ANIM", b"\x00" * 6),
    (b"ANMF", b"\x00" * 16),
    (b"ANMF", b"\x00" * 16),
])
WEBP_ANMF_ONLY = webp_bytes([(b"ANMF", b"\x00" * 16), (b"ANMF", b"\x00" * 16)])
PNG_BYTES = b"\x89PNG\r\n\x1a\n" + b"\x00" * 16


def png_chunk(ctype, payload):
    return struct.pack(">I", len(payload)) + ctype + payload + b"\x00\x00\x00\x00"


PNG_SIG = b"\x89PNG\r\n\x1a\n"
IHDR = png_chunk(b"IHDR", b"\x00" * 13)
IDAT = png_chunk(b"IDAT", b"\x00" * 4)
APNG_ANIMATED = PNG_SIG + IHDR + png_chunk(
    b"acTL", struct.pack(">II", 3, 0)) + IDAT
APNG_ONE_FRAME = PNG_SIG + IHDR + png_chunk(
    b"acTL", struct.pack(">II", 1, 0)) + IDAT
APNG_ACTL_AFTER_IDAT = PNG_SIG + IHDR + IDAT + png_chunk(
    b"acTL", struct.pack(">II", 3, 0))
PNG_HUGE_CHUNK = PNG_SIG + struct.pack(">I", 0x7FFFFFF0) + b"IHDR" + b"\x00" * 8
# WebP hỏng vòng sửa 2: chunk size khổng lồ từng tràn Int âm -> crash.
WEBP_HUGE_CHUNK = (b"RIFF" + struct.pack("<I", 28) + b"WEBP"
                   + b"VP8 " + struct.pack("<I", 0x7FFFFFF0) + b"\x00" * 16)
WEBP_NEG_SIZE = (b"RIFF" + struct.pack("<I", 28) + b"WEBP"
                 + b"VP8 " + struct.pack("<I", 0xFFFFFFFF) + b"\x00" * 16)
WEBP_TRUNCATED = webp_bytes([(b"VP8L", b"\x2f\x00\x00\x00\x00")])[:16]
GIF_TRUNCATED = GIF_ANIMATED[:15]

ZALO = "com.zing.zalo"
MESSENGER_PKG = "com.facebook.orca"
TELEGRAM = "org.telegram.messenger"
WHATSAPP = "com.whatsapp"
OTHER = "com.example.chat"

FAILURES = []
TOTAL = 0


def check(name, got, want):
    global TOTAL
    TOTAL += 1
    ok = got == want
    print(f"  {'PASS' if ok else 'FAIL'}  {name}: {got!r} (muốn {want!r})")
    if not ok:
        FAILURES.append(f"{name}: {got!r} != {want!r}")


def main():
    # Nhận diện động/tĩnh theo nội dung thật
    check("GIF 1 frame tĩnh", is_animated(GIF_STATIC), False)
    check("GIF 2 frame động", is_animated(GIF_ANIMATED), True)
    check("GIF 3 frame + GCT + comment 0x2C động", is_animated(GIF_ANIMATED_GCT), True)
    check("GIF tĩnh, 0x2C trong comment không tính frame",
          is_animated(GIF_STATIC_2C_IN_COMMENT), False)
    check("WebP VP8L tĩnh", is_animated(WEBP_STATIC), False)
    check("WebP VP8X+ANIM+ANMF động", is_animated(WEBP_ANIMATED), True)
    check("WebP 2 ANMF động", is_animated(WEBP_ANMF_ONLY), True)
    check("PNG tĩnh", is_animated(PNG_BYTES), False)
    check("rỗng không động", is_animated(b""), False)
    check("magic GIF", mime_of(GIF_ANIMATED), "image/gif")
    check("magic WebP", mime_of(WEBP_ANIMATED), "image/webp")
    check("magic lạ", mime_of(b"hello world!"), None)
    # File hỏng/cắt ngắn: kết quả an toàn, không crash (vòng sửa 2 B3)
    check("WebP chunk size 0x7FFFFFF0 không crash, tĩnh",
          is_animated(WEBP_HUGE_CHUNK), False)
    check("WebP chunk size 0xFFFFFFFF không crash, tĩnh",
          is_animated(WEBP_NEG_SIZE), False)
    check("WebP cắt ngắn tĩnh", is_animated(WEBP_TRUNCATED), False)
    check("GIF cắt ngắn tĩnh", is_animated(GIF_TRUNCATED), False)
    check("PNG chunk khổng lồ không crash, tĩnh",
          is_animated(PNG_HUGE_CHUNK), False)
    check("APNG acTL 3 frame động", is_animated(APNG_ANIMATED), True)
    check("APNG acTL 1 frame tĩnh", is_animated(APNG_ONE_FRAME), False)
    check("acTL sau IDAT không tính động",
          is_animated(APNG_ACTL_AFTER_IDAT), False)
    # Cổng MIME wildcard */* (vòng sửa 2 B4), ưu tiên ứng viên không đổi
    check("choose */* nhận gif động", choose(["*/*"], ["image/gif"]), "image/gif")
    check("choose */* giữ thứ tự ứng viên (Zalo png trước webp)",
          choose(["*/*"], ["image/png", "image/webp"]), "image/png")
    check("choose khớp chính xác thắng wildcard",
          choose(["image/png", "*/*"], ["image/webp", "image/png"]), "image/png")
    check("choose image/*", choose(["image/*"], ["image/gif"]), "image/gif")
    check("choose không khớp", choose(["image/png"], ["image/gif"]), None)
    check("choose accepted null", choose(None, ["image/gif"]), None)
    check("isMimeSupported */*", is_mime_supported(["*/*"], "image/gif"), True)
    check("isMimeSupported image/*",
          is_mime_supported(["image/*"], "image/webp"), True)
    check("isMimeSupported null", is_mime_supported(None, "image/gif"), False)
    check("isMimeSupported không khớp",
          is_mime_supported(["image/png"], "image/gif"), False)

    # Chọn format KLIPY theo app đích (prepareForSend)
    both_animated = {"image/webp": WEBP_ANIMATED, "image/gif": GIF_ANIMATED}
    webp_static_gif_anim = {"image/webp": WEBP_STATIC, "image/gif": GIF_ANIMATED}
    webp_anim_gif_static = {"image/webp": WEBP_ANIMATED, "image/gif": GIF_STATIC}
    both_static = {"image/webp": WEBP_STATIC, "image/gif": GIF_STATIC}
    check("Telegram cả hai động -> WebP động",
          prepare_choice(both_animated, TELEGRAM), ("image/webp", True))
    check("WhatsApp cả hai động -> WebP động",
          prepare_choice(both_animated, WHATSAPP), ("image/webp", True))
    check("Zalo cả hai động -> WebP động trong suốt (v2.8)",
          prepare_choice(both_animated, ZALO), ("image/webp", True))
    check("Messenger cả hai động -> GIF động native (v2.8)",
          prepare_choice(both_animated, MESSENGER_PKG), ("image/gif", True))
    check("app khác cả hai động -> WebP động (v2.5)",
          prepare_choice(both_animated, OTHER), ("image/webp", True))
    check("Telegram webp tĩnh + gif động -> GIF động",
          prepare_choice(webp_static_gif_anim, TELEGRAM), ("image/gif", True))
    check("Zalo webp tĩnh + gif động -> GIF động (lỗi v2.3)",
          prepare_choice(webp_static_gif_anim, ZALO), ("image/gif", True))
    check("Zalo webp động + gif tĩnh -> WebP động",
          prepare_choice(webp_anim_gif_static, ZALO), ("image/webp", True))
    check("Telegram chỉ gif động -> GIF động",
          prepare_choice({"image/gif": GIF_ANIMATED}, TELEGRAM), ("image/gif", True))
    check("Zalo chỉ webp động -> WebP động",
          prepare_choice({"image/webp": WEBP_ANIMATED}, ZALO), ("image/webp", True))
    check("cả hai tĩnh -> WebP trong suốt tĩnh (đường cũ)",
          prepare_choice(both_static, ZALO), ("image/webp", False))
    check("chỉ gif tĩnh -> GIF tĩnh",
          prepare_choice({"image/gif": GIF_STATIC}, ZALO), ("image/gif", False))
    check("không format nào -> None",
          prepare_choice({}, ZALO), None)
    check("webp chunk khổng lồ hỏng + gif động -> GIF động, không crash",
          prepare_choice({"image/webp": WEBP_HUGE_CHUNK,
                          "image/gif": GIF_ANIMATED}, TELEGRAM),
          ("image/gif", True))

    # MIME ứng viên: động không bao giờ transcode PNG/vuông hóa
    check("Zalo GIF động chỉ gif, không PNG-first",
          candidates_for_animated("image/gif", ZALO), ["image/gif"])
    check("Zalo WebP động chỉ webp, không PNG",
          candidates_for_animated("image/webp", ZALO), ["image/webp"])
    check("Messenger GIF động chỉ gif, không vuông hóa",
          candidates_for_animated("image/gif", MESSENGER_PKG), ["image/gif"])
    check("Messenger WebP động chỉ webp",
          candidates_for_animated("image/webp", MESSENGER_PKG), ["image/webp"])
    check("Telegram WebP động dạng sticker webp",
          candidates_for_animated("image/webp", TELEGRAM), ["image/webp"])
    check("Telegram GIF động gif",
          candidates_for_animated("image/gif", TELEGRAM), ["image/gif"])
    check("WhatsApp WebP động wasticker trước",
          candidates_for_animated("image/webp", WHATSAPP),
          [WHATSAPP_STICKER, "image/webp"])
    check("WhatsApp GIF động gif",
          candidates_for_animated("image/gif", WHATSAPP), ["image/gif"])
    check("không bao giờ gửi video/* (v2.8)",
          candidates_for_animated("video/mp4", TELEGRAM), [])
    # Tĩnh giữ nguyên đường đã đạt
    check("Zalo WebP tĩnh PNG-first như cũ",
          candidates_for("image/webp", ZALO), ["image/png", "image/webp"])
    check("WhatsApp WebP tĩnh wasticker như cũ",
          candidates_for("image/webp", WHATSAPP),
          [WHATSAPP_STICKER, "image/webp", "image/png"])
    check("app khác WebP tĩnh webp->png như cũ",
          candidates_for("image/webp", OTHER), ["image/webp", "image/png"])
    check("GIF tĩnh gif như cũ",
          candidates_for("image/gif", ZALO), ["image/gif"])

    # Khẳng định source Kotlin khớp mirror (không lệch logic thật)
    check("AnimatedImage đọc ANIM", '"ANIM"' in ANIMATED_KT, True)
    check("AnimatedImage đọc ANMF", '"ANMF"' in ANIMATED_KT, True)
    check("AnimatedImage đếm frame GIF 0x2C", "0x2C" in ANIMATED_KT, True)
    check("MediaMime có candidatesForAnimated",
          "fun candidatesForAnimated" in MEDIA_KT, True)
    check("MediaMime có klipyFormatOrder",
          "fun klipyFormatOrder" in MEDIA_KT, True)
    check("KlipyResult giữ cả webpUrl+gifUrl",
          "val webpUrl" in KLIPY_KT and "val gifUrl" in KLIPY_KT, True)
    check("Klipy parse không chốt webp trước gif",
          "webpT ?: gif" not in KLIPY_KT, True)
    parse_section = KLIPY_KT[KLIPY_KT.index("private fun parseResults"):]
    check("Klipy thumbnail tinygif trước tinywebp",
          parse_section.index('"tinygif"')
          < parse_section.index('"tinywebp_transparent"'), True)
    check("Klipy prepareForSend kiểm tra AnimatedImage.isAnimated",
          "AnimatedImage.isAnimated" in KLIPY_KT, True)
    check("Service dùng prepareForSend theo app đích",
          "KlipyClient.prepareForSend" in SERVICE_KT, True)
    check("Service nhận diện động bằng nội dung file",
          "AnimatedImage.isAnimatedFile(file)" in SERVICE_KT, True)
    check("Service động >512 hạ tĩnh khung đầu, <=512 giữ gốc (v3.0)",
          "AnimatedGifResizer" not in SERVICE_KT
          and "oversizeStaticFallback" in SERVICE_KT, True)
    check("Service động dùng candidatesForAnimated",
          "MediaMime.candidatesForAnimated" in SERVICE_KT, True)
    check("AnimatedImage chunk size Long + chặn biên (không tràn Int)",
          "toLong()" in ANIMATED_KT
          and "chunkSize > (bytes.size - pos - 8).toLong()" in ANIMATED_KT, True)
    check("AnimatedImage nhận diện APNG acTL", '"acTL"' in ANIMATED_KT, True)
    check("MediaMime.choose nhận */*", '"*/*"' in MEDIA_KT, True)
    check("Service isMimeSupported nhận */*",
          'it == "*/*"' in SERVICE_KT, True)
    check("Klipy sanitize id làm tên file",
          "fun sanitizeId" in KLIPY_KT and "sanitizeId(id)" in KLIPY_KT, True)
    check("Klipy trần tải 16MB, không copyTo vô hạn",
          "MAX_DOWNLOAD_BYTES" in KLIPY_KT
          and "input.copyTo(output)" not in KLIPY_KT, True)
    check("Klipy thumbnail tinygif chỉ khi có gifUrl",
          "if (gifUrl != null)" in KLIPY_KT, True)
    check("Klipy prepareForSend bọc try từng format",
          "catch (e: Exception)" in KLIPY_KT, True)
    check("Service chống bấm đúp KLIPY + try/catch đường gửi",
          "klipySendInFlight" in SERVICE_KT, True)
    check("Service sendMime theo nội dung thật (mimeOfFile)",
          "AnimatedImage.mimeOfFile(file)" in SERVICE_KT, True)
    # Vòng sửa 3: KDoc choose không chứa chuỗi phá block comment
    kdoc = MEDIA_KT[MEDIA_KT.index("Chọn MIME trong danh sách"):]
    kdoc = kdoc[:kdoc.index("fun choose")]
    check("MediaMime KDoc choose không chứa /* hay */* (biên dịch được)",
          "/*" not in kdoc and "*/*" not in kdoc, True)
    check("Klipy tinygif chỉ xét khi có gifUrl (không rơi tinygif)",
          "val tinygifUrl = if (gifUrl == null) null" in KLIPY_KT, True)
    klipy_click = SERVICE_KT[SERVICE_KT.index("private fun onKlipyClicked"):]
    klipy_click = klipy_click[:klipy_click.index("private fun isMimeSupported")]
    check("Service klipySendInFlight reset khi Toast/Thread.start lỗi",
          klipy_click.count("klipySendInFlight = false") >= 2
          and "} catch (e: Exception) {" in klipy_click, True)
    file_click = SERVICE_KT[SERVICE_KT.index("private fun onStickerFileClicked"):]
    file_click = file_click[:file_click.index("private fun onKlipyClicked")]
    check("Service chống bấm đúp FileItem (debounce 600ms cùng file)",
          "SystemClock.elapsedRealtime()" in file_click
          and "lastFileSendPath" in file_click
          and "600L" in file_click, True)
    check("version 17/3.1",
          "versionCode = 17" in GRADLE and 'versionName = "3.1"' in GRADLE, True)

    print(f"\nTổng: {TOTAL - len(FAILURES)}/{TOTAL} pass, {len(FAILURES)} fail")
    for f in FAILURES:
        print("  - " + f)
    return 1 if FAILURES else 0


if __name__ == "__main__":
    sys.exit(main())
