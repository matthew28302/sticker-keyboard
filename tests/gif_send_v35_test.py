# -*- coding: utf-8 -*-
"""
Test v3.5: sticker động GIF gửi không được (video user 17:59
18/12/2026, Telegram, tab Của tôi/bubu dudu: tĩnh gửi được, động
ấn không gửi).

Nguyên nhân gốc: v3.4 thu GIF động về cacheDir/gif-compact nhưng
res/xml/file_paths.xml không khai cache-path gif-compact, nên
FileProvider.getUriForFile ném IllegalArgumentException ở cả
commitContent lẫn fallback clipboard/share — mọi GIF động >240
(import/bộ tải thêm/KLIPY) chết, tĩnh (file gốc files/stickers
hoặc cache webp/square/png/resized đã khai) vẫn gửi được. Test
B3 cũ mù vì regex [a-z]+ không bắt dấu gạch nối và call
transcodeCacheFile xuống dòng.

Test này: quét MỌI thư mục cache dùng cho FileProvider trong
toàn bộ source Kotlin đối chiếu file_paths.xml (regex bắt cả
gạch nối + xuống dòng), mô phỏng khớp root FileProvider, kiểm
74 GIF thật 4 bộ Loopy/thỏ bảy màu/Bubu Dudu/Mochi Peach (nếu
còn trên đĩa) đều động + >240 nên đều đi qua cache gif-compact,
assert chống im lặng (Throwable/toast/lỗi nội bộ phân biệt app
từ chối) và hồi quy Zalo/Messenger/WhatsApp/KLIPY qua source.
Chạy: python3 tests/gif_send_v35_test.py
"""
import io
import json
import pathlib
import re
import sys
import xml.etree.ElementTree as ET
import zipfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
SVC = (BASE / "StickerKeyboardService.kt").read_text()
MEDIA_KT = (BASE / "stickers/MediaMime.kt").read_text()
PLANNER_KT = (BASE / "stickers/StickerSendPlanner.kt").read_text()
SETTINGS_KT = (BASE / "KeyboardSettings.kt").read_text()
STRINGS = (ROOT / "app/src/main/res/values/strings.xml").read_text()
FILE_PATHS = (ROOT / "app/src/main/res/xml/file_paths.xml").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
UPDATE_JSON = json.loads((ROOT / "update.json").read_text())
ALL_KT = "\n".join(
    p.read_text() for p in sorted(BASE.rglob("*.kt")))

passed = failed = 0


def check(name, cond, extra=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print(f"FAIL {name} {extra}")


# ===== FileProvider roots đủ mọi cache dir gửi file =====
paths_root = ET.fromstring(FILE_PATHS)
declared_cache = {
    el.get("path").rstrip("/")
    for el in paths_root if el.tag == "cache-path"
}
declared_files = {
    el.get("path").rstrip("/")
    for el in paths_root if el.tag == "files-path"
}
# Regex bắt gạch nối + xuống dòng (điểm mù B3 cũ làm lọt v3.4).
used_cache = set(re.findall(
    r'transcodeCacheFile\(\s*"([a-z0-9-]+)"', ALL_KT))
used_cache |= set(re.findall(
    r'File\((?:context\.)?cacheDir,\s*"([a-z0-9-]+)"', ALL_KT))
check("quét thấy gif-compact trong source", "gif-compact" in used_cache,
      str(sorted(used_cache)))
check(f"file_paths khai đủ cache dir {sorted(used_cache)}",
      used_cache <= declared_cache,
      f"thiếu {sorted(used_cache - declared_cache)}")
check("file_paths có gif-compact", "gif-compact" in declared_cache)
check("file_paths có stickers + clipboard-images (files)",
      {"stickers", "clipboard-images"} <= declared_files)
# Settings xóa cache phải gồm gif-compact (không để cache mồ côi).
check("STICKER_CACHE_DIRS gồm gif-compact",
      '"gif-compact"' in SETTINGS_KT.split("STICKER_CACHE_DIRS")[1]
      .split(")")[0])


def provider_covers(kind, rel):
    """Mô phỏng FileProvider: file phải nằm dưới root đã khai."""
    roots = declared_cache if kind == "cache" else declared_files
    return any(rel == r or rel.startswith(r + "/") for r in roots)


# Đường gửi GIF động v3.4/v3.5: file compact trong cache/gif-compact.
check("URI file GIF compact tạo được",
      provider_covers("cache", "gif-compact/bubu_ab_123_1_240_v34.gif"))
check("URI sticker import gốc tạo được",
      provider_covers("files", "stickers/mine/bubu.gif"))
check("URI KLIPY cache tạo được",
      provider_covers("cache", "klipy/tinygif.gif"))
# Chứng minh hồi quy: bỏ gif-compact khỏi declared thì đúng ca
# user báo (động chết, tĩnh sống) tái hiện.
declared_cache.discard("gif-compact")
check("tái hiện v3.4: thiếu root thì GIF compact không có URI",
      not provider_covers("cache", "gif-compact/x.gif"))
check("tái hiện v3.4: tĩnh files/stickers vẫn có URI",
      provider_covers("files", "stickers/mine/bubu.webp"))
declared_cache.add("gif-compact")

# ===== 74 GIF thật: đều động + >240 nên đều qua gif-compact =====
your_files = ROOT.parent / "your_files"
zips = [
    "meowlish-sticker-gif-loopy-hong.zip",
    "meowlish-sticker-gif-tho-bay-mau.zip",
    "meowlish-sticker-gif-bubu-dudu.zip",
    "meowlish-sticker-gif-mochi-peach.zip",
]
if all((your_files / z).is_file() for z in zips):
    from PIL import Image
    total = animated = oversize = 0
    for zname in zips:
        with zipfile.ZipFile(your_files / zname) as zf:
            for name in zf.namelist():
                if not name.lower().endswith(".gif"):
                    continue
                total += 1
                im = Image.open(io.BytesIO(zf.read(name)))
                if getattr(im, "n_frames", 1) > 1:
                    animated += 1
                if max(im.size) > 240:
                    oversize += 1
    check("74 GIF thật 4 bộ", total == 74, str(total))
    check("74/74 GIF động nhiều frame", animated == 74, str(animated))
    check("74/74 >240 nên đều qua cache gif-compact (ca lỗi v3.4)",
          oversize == 74, str(oversize))
else:
    print("SKIP 74 GIF thật: zip không còn trên đĩa")

# ===== Chống im lặng / phân biệt lỗi nội bộ =====
check("CommitResult phân biệt SENT/REJECTED/INTERNAL_ERROR",
      "enum class CommitResult { SENT, REJECTED, INTERNAL_ERROR }"
      in SVC)
check("commitContentFile bắt Throwable -> INTERNAL_ERROR",
      "catch (e: Throwable)" in SVC.split("fun commitContentFile")[1]
      .split("fun fileForMime")[0])
check("lỗi nội bộ báo sticker_send_failed, không đổ app đích",
      "if (internalError)" in SVC
      and "R.string.sticker_send_failed" in SVC
      and 'name="sticker_send_failed"' in STRINGS)
check("commitSendPlan mất ic/info vẫn toast",
      SVC.split("fun commitSendPlan")[1].split("enum class")[0]
      .count("sticker_send_failed") >= 2)
check("prepare sticker bắt Throwable (OOM không kẹt cờ)",
      "prepare sticker failed" in SVC
      and SVC.split("fun onStickerFileClicked")[1]
      .split("fun onKlipyClicked")[0].count("catch (e: Throwable)") >= 1)
check("lệch generation báo rõ, không nuốt lần bấm",
      "Đổi ô nhập lúc đang chuẩn bị" in SVC)
check("toCompactGifFile bắt Throwable -> hạ tĩnh + toast",
      "compact gif failed" in SVC
      and "catch (e: Throwable)" in SVC.split("fun toCompactGifFile")[1]
      .split("fun copyStickerToClipboard")[0])
check("KLIPY/share prepare bắt Throwable",
      SVC.count("catch (e: Throwable)") >= 5,
      str(SVC.count("catch (e: Throwable)")))

# ===== Hồi quy đường gửi: trần/MIME/app đích =====
check("GIF động trần 240, tĩnh/WebP động 512",
      "const val GIF_MAX_PX = 240" in PLANNER_KT
      and "const val STICKER_MAX_PX = 512" in PLANNER_KT
      and 'if (mimeType == "image/gif") GIF_MAX_PX' in PLANNER_KT)
check("ứng viên GIF động chỉ image/gif (không hạ tĩnh lén)",
      '"image/gif" -> listOf("image/gif")' in MEDIA_KT)
check("WhatsApp wasticker chỉ cho WebP, GIF vẫn image/gif",
      "WHATSAPP_STICKER" in MEDIA_KT
      and 'targetMime == MediaMime.WHATSAPP_STICKER && '
      'fileMime == "image/webp"' in SVC)
check("KLIPY non-WhatsApp tinygif trước, WhatsApp tinywebp trước",
      'listOf("tinygif", "tinywebp", "gif", "webp")' in MEDIA_KT
      and 'listOf("tinywebp", "tinygif", "webp", "gif")' in MEDIA_KT)
# Nhánh GIF động chạy trước vuông hóa Messenger/PNG Zalo (tĩnh):
# Zalo/Messenger nhận GIF động 240, không bị vuông/PNG giết động.
plan = SVC.split("fun prepareSendPlan")[1].split("fun commitSendPlan")[0]
check("nhánh GIF động trước tĩnh Messenger/Zalo trong plan",
      plan.index("if (animated && isGif)")
      < plan.index("MediaMime.isMessenger"))
check("resize lỗi: thử 160 + gửi gốc động, không hạ tĩnh (v4.2)",
      "toCompactGifFile(file, 160)" in plan
      and "allowOversizeAnimated" in plan
      and "oversizeStaticFallback = true" not in plan)
check("app không nhận động: clipboard GIF động, không commit PNG tĩnh (v4.2)",
      "KHÔNG" in plan and "commit PNG tĩnh" in plan
      and "animated && candidates.isEmpty()" not in plan)
check("fallback clipboard giữ file động + toast",
      "sticker_animated_clipboard_fallback" in SVC
      and "copyStickerToClipboard(plan.file, plan.mimeType)" in SVC)

# ===== Version / OTA =====
check("version 29/4.3", "versionCode = 29" in GRADLE
      and 'versionName = "4.3"' in GRADLE)
check("update.json giữ v4.2 đã điền sha/size (v4.3 chưa release)",
      UPDATE_JSON["versionCode"] == 28
      and UPDATE_JSON["versionName"] == "4.2"
      and UPDATE_JSON["sha256"] == "7a2731bc0289b4a3c347f3c9c1d20af6373c813630c7c703f7d1c2cc51054060"
      and UPDATE_JSON["sizeBytes"] == 84223164
      and "/v4.2/meowlish-keyboard-v4.2.apk" in UPDATE_JSON["apkUrl"])

print(f"gif_send_v35_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
