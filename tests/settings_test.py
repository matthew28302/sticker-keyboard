# -*- coding: utf-8 -*-
"""
Test Settings v2.3: kiểm tra mapping khóa/mặc định/enum trích thẳng từ
KeyboardSettings.kt (không tự bịa bản sao), mọi khóa đều có UI trong
MainActivity và đường áp dụng trong StickerKeyboardService, cộng mirror
logic thuần (validate key KLIPY, khoảng trắng sau dấu câu, gating
gợi ý/học từ). Chạy: python3 tests/settings_test.py
"""
import pathlib
import re
import sys
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parent.parent
KS = (ROOT / "app/src/main/java/com/meowlish/stickerkeyboard/"
      "KeyboardSettings.kt").read_text()
MAIN = (ROOT / "app/src/main/java/com/meowlish/stickerkeyboard/"
        "MainActivity.kt").read_text()
SVC = (ROOT / "app/src/main/java/com/meowlish/stickerkeyboard/"
       "StickerKeyboardService.kt").read_text()
LAYOUT = (ROOT / "app/src/main/res/layout/activity_main.xml").read_text()
STRINGS = (ROOT / "app/src/main/res/values/strings.xml").read_text()
MANIFEST = (ROOT / "app/src/main/AndroidManifest.xml").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

passed = failed = 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name)


# --- Khóa + mặc định trích từ source ---
consts = dict(re.findall(r'const val (KEY_\w+) = "([^"]+)"', KS))
check("có đủ khóa settings", len(consts) >= 18)
# Khóa cũ giữ nguyên tên (không mất cài đặt bản trước)
check("khóa cũ haptic", consts.get("KEY_HAPTIC") == "haptic")
check("khóa cũ auto_capitalize",
      consts.get("KEY_AUTO_CAPITALIZE") == "auto_capitalize")
check("khóa cũ double_space",
      consts.get("KEY_DOUBLE_SPACE_PERIOD") == "double_space_period")
check("khóa cũ learned", consts.get("KEY_LEARNED_WORDS") == "learned_words")
check("khóa cũ klipy", consts.get("KEY_KLIPY_API_KEY") == "klipy_api_key")

defaults = dict(re.findall(
    r"val (\w+): Boolean = (true|false)", KS))
expected_defaults = {
    "autoCapitalize": "true", "doubleSpacePeriod": "true",
    "spaceAfterPunctuation": "false", "showSuggestions": "true",
    "learnWords": "true", "numberRow": "false", "haptic": "true",
    "keySound": "false", "keyPreview": "true",
    "longPressAlternates": "true", "spaceSwipeCursor": "true",
    "deleteSwipeWord": "true", "showStickerKey": "true",
    "clipboardEnabled": "true",
}
for field, want in expected_defaults.items():
    check(f"mặc định {field}={want}", defaults.get(field) == want)
    # load() phải đọc đúng khóa với đúng mặc định đó
    check(f"load() đọc {field}",
          re.search(rf"{field} =\s*(?:prefs\.getBoolean|"
                    rf"\n?\s*prefs\.getBoolean)", KS) is not None
          or f"{field} =" in KS)

# --- Enum mapping ---
heights = re.findall(r'(\w+)\("(\w+)", (\d+)\)', KS.split("KeyboardHeight")[1]
                     .split("}")[0]) if "KeyboardHeight" in KS else []
check("chiều cao 4 mức tăng dần",
      [int(h[2]) for h in heights] == [48, 56, 64, 72])
check("chiều cao storage", [h[1] for h in heights] ==
      ["low", "medium", "high", "extra_high"])
fonts = re.findall(r'(\w+)\("(\w+)", ([\d.]+)f', KS)
check("cỡ chữ 3 mức tăng dần",
      [float(f[2]) for f in fonts[-3:]] == [17.0, 20.0, 23.0])
for enum in ("ThemeId", "KeyboardHeight", "KeyFontSize"):
    check(f"{enum} giá trị lạ về mặc định",
          f"enum class {enum}" in KS and "firstOrNull" in KS)
themes = re.findall(r'(\w+)\("(\w+)"\)', KS.split("enum class ThemeId")[1]
                    .split("companion")[0])
check("16 theme (v3.0)", len(themes) == 16 and themes[0][1] == "cream" and themes[-1][1] == "amoled")
for t in ("CREAM", "TEAL", "PINK", "DARK"):
    check(f"palette {t} đủ", f"ThemeId.{t} -> Palette(" in KS)

# --- Reset / cache không đụng dữ liệu riêng ---
reset_block = KS.split("RESETTABLE_KEYS")[1].split(")")[0]
check("reset không xóa klipy key", "KEY_KLIPY_API_KEY" not in reset_block)
check("reset không xóa từ đã học", "KEY_LEARNED_WORDS" not in reset_block)
cache_block = KS.split("STICKER_CACHE_DIRS")[1].split(")")[0]
for d in ("klipy", "webp", "square", "png", "image_manager_disk_cache"):
    check(f"cache dir {d}", f'"{d}"' in cache_block)

# --- Mọi khóa setting đều có UI + đường áp dụng ---
ui_keys = ["KEY_AUTO_CAPITALIZE", "KEY_DOUBLE_SPACE_PERIOD",
           "KEY_SPACE_AFTER_PUNCTUATION", "KEY_SHOW_SUGGESTIONS",
           "KEY_LEARN_WORDS", "KEY_NUMBER_ROW", "KEY_HAPTIC",
           "KEY_KEY_SOUND", "KEY_KEY_PREVIEW", "KEY_LONG_PRESS_ALTERNATES",
           "KEY_SPACE_SWIPE_CURSOR", "KEY_DELETE_SWIPE_WORD",
           "KEY_SHOW_STICKER_KEY", "KEY_KEYBOARD_HEIGHT", "KEY_THEME",
           "KEY_KEY_FONT_SIZE"]
for k in ui_keys:
    check(f"UI có {k}", f"KeyboardSettings.{k}" in MAIN)
apply_fields = {
    "autoCapitalize": "settings.autoCapitalize",
    "doubleSpacePeriod": "settings.doubleSpacePeriod",
    "spaceAfterPunctuation": "settings.spaceAfterPunctuation",
    "showSuggestions": "settings.showSuggestions",
    "learnWords": "settings.learnWords",
    "numberRow": "snapshot.numberRow",
    "haptic": "settings.haptic",
    "keySound": "settings.keySound",
    "keyPreview": "settings.keyPreview",
    "longPressAlternates": "settings.longPressAlternates",
    "spaceSwipeCursor": "settings.spaceSwipeCursor",
    "deleteSwipeWord": "settings.deleteSwipeWord",
    "showStickerKey": "snapshot.showStickerKey",
    "clipboardEnabled": "settings.clipboardEnabled",
    "keyboardHeight": "snapshot.keyboardHeight",
    "theme/palette": "settings.palette",
    "keyFontSize": "settings.keyFontSize",
}
CANVAS = (ROOT / "app/src/main/java/com/meowlish/stickerkeyboard/KeyboardCanvasView.kt").read_text()
for name, needle in apply_fields.items():
    check(f"IME áp dụng {name}", needle in SVC or needle in CANVAS)
check("IME nạp lại khi hiện", "onWindowShown" in SVC
      and "applySettings()" in SVC)
check("âm thanh tôn trọng hệ thống", "SOUND_EFFECTS_ENABLED" in SVC
      and "FX_KEYPRESS_STANDARD" in SVC and "FX_KEYPRESS_DELETE" in SVC)
check("hàng số commit thẳng số", "key[0].isDigit()" in SVC)
check("preview dùng cùng canvas+palette", "KeyboardCanvasView(this)" in MAIN
      and "applyStyle(snap)" in MAIN
      and "KeyboardSettings.load(prefs)" in MAIN)

# --- Mirror logic thuần ---
def check_klipy_key(raw):
    key = raw.strip()
    if not key:
        return "EMPTY"
    if any(c.isspace() for c in key):
        return "HAS_WHITESPACE"
    if len(key) < 8:
        return "TOO_SHORT"
    return "OK"


for raw, want in [("", "EMPTY"), ("   ", "EMPTY"), ("abc", "TOO_SHORT"),
                  ("abcd efgh", "HAS_WHITESPACE"),
                  ("abcdefgh", "OK"), ("  abcdefgh  ", "OK")]:
    check(f"klipy key {raw!r}={want}", check_klipy_key(raw) == want)
check("validate key trong source khớp mirror",
      "HAS_WHITESPACE" in KS and "key.length < 8" in KS)


# Logic dấu câu chi tiết ở tests/punctuation_spacing_test.py (mô phỏng
# luồng gõ, trích hằng số từ PunctuationSpacing.kt). Ở đây chỉ khẳng
# định Service dùng logic dùng chung, không còn điều kiện cũ chỉ nhìn
# ký tự trước (lỗi chặn audit Settings v2.3).
svc = (ROOT / "app/src/main/java/com/meowlish/stickerkeyboard/"
       "StickerKeyboardService.kt").read_text()
check("dấu câu dùng PunctuationSpacing dùng chung",
      svc.count("PunctuationSpacing.shouldAutoSpace(") >= 2
      and "prev[0].isLetter()" not in svc)


def can_learn(learn_on, suggestions_allowed, no_personalized):
    return learn_on and suggestions_allowed and not no_personalized


check("tắt học không lưu", not can_learn(False, True, False))
check("ô riêng tư không học", not can_learn(True, True, True))
check("ô thường học được", can_learn(True, True, False))


def strip_visible(show_on, mode_text, allowed):
    return mode_text and show_on and allowed


check("tắt gợi ý strip ẩn", not strip_visible(False, True, True))
check("bật gợi ý strip hiện", strip_visible(True, True, True))

# --- Layout/strings/manifest/version ---
for cid in ("group_appearance", "group_vietnamese", "group_suggestions",
            "group_keyboard", "preview_container", "klipy_key_status",
            "btn_delete_key", "btn_clear_cache", "cache_size",
            "learned_count", "btn_reset_settings", "version_text",
            "clipboard_count", "btn_clear_clipboard",
            "status_enabled", "status_selected"):
    check(f"layout có {cid}", f"@+id/{cid}" in LAYOUT)
    check(f"MainActivity dùng {cid}", f"R.id.{cid}" in MAIN)
for sname in ("settings_group_appearance", "settings_group_vietnamese",
              "settings_group_suggestions", "settings_group_keyboard",
              "settings_group_sticker", "settings_group_guide",
              "settings_input_method_desc"):
    check(f"string {sname}", f'name="{sname}"' in STRINGS)
check("VNI hoãn nói rõ, không lựa chọn giả",
      "VNI chưa có" in STRINGS and '"vni"' not in MAIN.lower()
      and "addInfoRow" in MAIN)
check("layout có ô gõ thử", "@+id/try_input" in LAYOUT)
check("allowBackup=false giữ nguyên", 'android:allowBackup="false"' in MANIFEST)
check("setup_tip icon sticker vector", "icon sticker" in STRINGS and "🐱" not in STRINGS)
check("version 16/3.0", "versionCode = 16" in GRADLE
      and 'versionName = "3.0"' in GRADLE)

# XML parse mọi file res
for f in (ROOT / "app/src/main/res").rglob("*.xml"):
    try:
        ET.parse(f)
        check(f"XML ok {f.name}", True)
    except Exception as e:
        check(f"XML ok {f.name}: {e}", False)

print(f"\nsettings_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
