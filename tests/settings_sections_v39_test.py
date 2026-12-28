# -*- coding: utf-8 -*-
"""Test v3.9: Realme "Developer identity not verified" + cài đặt
chia từng phần (app 7 mục, tại bàn phím 5 tab), version 48/6.2,
update.json giữ v4.2 đã điền SHA, manifest loại update.json.
Chạy: python3 tests/settings_sections_v39_test.py
"""
import json
import pathlib
import re
import sys
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
MANIFEST = (ROOT / "app/src/main/AndroidManifest.xml").read_text()
METHOD = (ROOT / "app/src/main/res/xml/method.xml").read_text()
LAYOUT = (ROOT / "app/src/main/res/layout/activity_main.xml").read_text()
STRINGS = (ROOT / "app/src/main/res/values/strings.xml").read_text()
MAIN = (BASE / "MainActivity.kt").read_text()
SVC = (BASE / "StickerKeyboardService.kt").read_text()
STATUS = (ROOT / "STATUS.md").read_text()
CATALOG = (BASE / "EmojiCatalog.kt").read_text()
MANIFEST_PY = (ROOT / "make_manifest_v39.py").read_text()
UPDATE = json.loads((ROOT / "update.json").read_text())

passed = failed = 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name)


# --- Version + danh tính app không đổi ---
check("version 48/6.2", "versionCode = 48" in GRADLE
      and 'versionName = "6.2"' in GRADLE)
check("applicationId giữ nguyên",
      'applicationId = "com.meowlish.stickerkeyboard"' in GRADLE
      and 'namespace = "com.meowlish.stickerkeyboard"' in GRADLE)
check("khóa ký cố định v1+v2+v3 giữ nguyên",
      all(f"enableV{n}Signing = true" in GRADLE
          for n in (1, 2, 3))
      and "MEOWLISH_KEYSTORE_PATH" in GRADLE)
check("release không debuggable khai rõ",
      "isDebuggable = false" in GRADLE
      and 'android:debuggable="true"' not in MANIFEST)
check("metadata chuẩn: description + cleartext tắt",
      'android:description="@string/app_description"' in MANIFEST
      and 'android:usesCleartextTraffic="false"' in MANIFEST
      and 'name="app_description"' in STRINGS)
check("không meta-data giả xác minh nhà phát triển",
      not re.search(r"meta-data[^>]*(verif|developer)",
                    MANIFEST, re.I)
      and "không có cờ manifest tự khai xác minh" in STATUS)
perms = re.findall(r'uses-permission android:name="([^"]+)"',
                   MANIFEST)
check("quyền tối thiểu đúng 4", perms == [
    "android.permission.VIBRATE",
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.REQUEST_INSTALL_PACKAGES",
])
check("FileProvider không exported + allowBackup false",
      'android:exported="false"' in MANIFEST
      and 'android:allowBackup="false"' in MANIFEST)
check("settingsActivity bàn phím có sẵn",
      'android:settingsActivity="com.meowlish.stickerkeyboard.'
      'MainActivity"' in METHOD)
check("STATUS nói thẳng không hứa hết cảnh báo Realme",
      "Developer identity not verified" in STATUS
      and "không hứa hết cảnh báo" in STATUS
      and "continue installation" in STATUS
      and "đăng ký đúng package" in STATUS)

# --- Cài đặt trong app: danh sách 7 mục, mở từng phần ---
cards = ["card_setup", "card_appearance", "card_vietnamese",
         "card_suggestions", "card_keyboard", "card_sticker",
         "card_guide"]
for cid in cards + ["settings_nav", "settings_nav_rows",
                    "settings_back_bar", "btn_settings_back",
                    "settings_section_title"]:
    check(f"layout có {cid}", f"@+id/{cid}" in LAYOUT)
for cid in cards:
    check(f"nav có mục {cid}", f"R.id.{cid}" in MAIN)
check("màn đầu chỉ danh sách mục, thẻ ẩn hết",
      "showSettingsHome()" in MAIN
      and "R.id.settings_nav).visibility" in MAIN
      and "View.GONE" in MAIN.split("private fun showSettingsHome")[1]
      .split("private fun showSettingsSection")[0])
check("mở mục chỉ hiện thẻ đó + thanh quay lại",
      "showSettingsSection(cardId: Int)" in MAIN
      and "R.id.settings_back_bar).visibility" in MAIN
      and "settings_section_title" in MAIN)
check("Back hệ thống quay về danh sách mục",
      "OnBackPressedCallback" in MAIN
      and "settingsBackCallback.isEnabled = true" in MAIN
      and "settingsBackCallback.isEnabled = false" in MAIN)
check("khôi phục mục đang xem khi xoay máy",
      "settings_section_card" in MAIN
      and "onSaveInstanceState" in MAIN)
check("deep link cập nhật mở đúng mục guide",
      MAIN.count("showSettingsSection(R.id.card_guide)") >= 2
      and "scrollToUpdate()" in MAIN)
check("deep link sticker mở đúng mục sticker",
      MAIN.count("showSettingsSection(R.id.card_sticker)") >= 2)
# Tester v3.9: deep link chỉ lần tạo đầu, recreate ưu tiên mục
# đã lưu, extra tiêu thụ ngay, build group không tự đọc intent.
_on_create = MAIN.split("override fun onCreate")[1] \
    .split("override fun onResume")[0]
check("onCreate deep link chỉ khi savedInstanceState == null",
      "savedInstanceState == null && deepLink != null" in _on_create
      and "handleDeepLink(deepLink)" in _on_create)
check("recreate ưu tiên mục đã lưu, không deep link lại",
      _on_create.index("savedInstanceState == null")
      < _on_create.index("settings_section_card")
      and "showSettingsSection(restored)" in _on_create)
check("tiêu thụ/xóa cả 3 extra sau khi đọc",
      all(f'removeExtra("{k}")' in MAIN for k in
          ("open_import", "open_packs", "open_update"))
      and MAIN.count('getBooleanExtra("open_') == 3)
_handle = MAIN.split("private fun handleDeepLink")[1] \
    .split("override fun onResume")[0]
check("import/packs mở card_sticker, update mở card_guide",
      "DeepLink.IMPORT" in _handle
      and "askImportGroupName()" in _handle
      and "DeepLink.PACKS" in _handle
      and "scrollToPacks()" in _handle
      and _handle.count("showSettingsSection(R.id.card_sticker)")
      == 2
      and "DeepLink.UPDATE" in _handle
      and "showSettingsSection(R.id.card_guide)" in _handle
      and "checkForUpdate(manual = true)" in _handle)
_import_group = MAIN.split("private fun buildImportGroup")[1] \
    .split("private fun askImportGroupName")[0]
_pack_group = MAIN.split("private fun buildPackGroup")[1] \
    .split("private fun refreshPackList")[0]
check("buildImportGroup/buildPackGroup không tự đọc intent",
      "getBooleanExtra" not in _import_group
      and "getBooleanExtra" not in _pack_group)
check("onNewIntent tiêu thụ extra một lần",
      "consumeDeepLinkExtras(intent)?.let" in MAIN)
for builder in ("buildAppearanceGroup", "buildVietnameseGroup",
                "buildSuggestionsGroup", "buildKeyboardGroup",
                "buildKlipyGroup", "buildImportGroup",
                "buildPackGroup", "buildGuideGroup",
                "buildUpdateGroup", "buildSettingsNav"):
    check(f"giữ đủ dựng nhóm {builder}", f"{builder}()" in MAIN)
for sname in ("settings_nav_title", "settings_back_all",
              "settings_group_setup",
              "settings_nav_appearance_desc",
              "settings_nav_sticker_desc",
              "settings_nav_guide_desc"):
    check(f"string {sname}", f'name="{sname}"' in STRINGS)

# --- Cài đặt tại bàn phím: 5 tab từng phần ---
for sec in ("appearance", "vietnamese", "suggestions",
            "keyboard", "update"):
    check(f"tab IME {sec}",
          f'"{sec}" to R.string.' in SVC
          and f'imeSettingsSection == "{sec}"' in SVC)
check("tab IME cuộn ngang + về đầu khi chuyển tab",
      "HorizontalScrollView" in SVC
      and "imeSettingsSection = sectionId" in SVC
      and "scrollTo(0, 0)" in SVC)
ime_body = SVC.split("private fun refreshImeSettingsBody")[1] \
    .split("private fun applyImeSettingsTheme")[0]
check("IME giữ đủ công tắc", ime_body.count("toggle(\n") >= 14)
check("IME giữ đủ chip lựa chọn",
      ime_body.count("chips(\n") >= 5)
check("IME giữ nút kiểm tra cập nhật mở app",
      "update_ime_open_app" in ime_body
      and '"open_update", true' in ime_body)

# --- Emoji gợi ý sticker: gửi xong xóa đúng emoji (v3.9) ---
check("chỉ dải gợi ý emoji đánh dấu nguồn",
      SVC.count("fromEmojiSuggestion = true") == 2
      and SVC.count("fromEmojiSuggestion: Boolean = false") == 2)
check("xóa emoji chỉ qua onSent khi commitContent SENT",
      "onSent?.invoke()" in SVC
      and SVC.index("result == CommitResult.SENT")
      < SVC.index("onSent?.invoke()")
      < SVC.index("copyStickerToClipboard(plan.file"))
check("đóng dải gợi ý bỏ kích hoạt chờ xóa",
      "pendingEmojiTrigger = null" in
      SVC.split("private fun hideEmojiSuggestions")[1]
      .split("private fun showEmojiCategory")[0])
check("vị trí emoji cộng startOffset đoạn trích",
      "it.startOffset + it.selectionStart" in SVC
      and "extracted.startOffset +" in SVC)
check("kiểm đúng khoảng emoji trước khi xóa",
      "ic.getSelectedText(0)?.toString() !=" in SVC
      and "trigger.generation != inputGeneration" in SVC)


def delete_trigger(text, sel, emoji, cursor_after,
                   generation_ok=True):
    """Mirror deleteEmojiTrigger: chỉ xóa khoảng đã ghi khi
    nội dung khoảng vẫn đúng emoji, giữ mọi chữ khác."""
    if not generation_ok or cursor_after < len(emoji):
        return text, sel, False
    start = cursor_after - len(emoji)
    if text[start:cursor_after] != emoji:
        return text, sel, False
    new_text = text[:start] + text[cursor_after:]
    def adj(pos):
        if pos >= cursor_after:
            return pos - len(emoji)
        return start if pos > start else pos
    return new_text, (adj(sel[0]), adj(sel[1])), True


wink = "\U0001F609"
check("emoji cuối ô nhập bị xóa, chữ trước giữ nguyên",
      delete_trigger(f"abc {wink}", (5, 5), wink, 5)
      == ("abc ", (4, 4), True))
check("chỉ emoji trong ô nhập bị xóa hết",
      delete_trigger(wink, (1, 1), wink, 1) == ("", (0, 0), True))
check("gõ thêm chữ sau emoji vẫn xóa đúng emoji",
      delete_trigger(f"abc {wink} xyz", (9, 9), wink, 5)
      == ("abc  xyz", (8, 8), True))
check("hai emoji giống nhau chỉ xóa emoji kích hoạt",
      delete_trigger(wink + wink, (2, 2), wink, 2)
      == (wink, (1, 1), True))
check("user đã thay emoji bằng chữ khác thì không xóa",
      delete_trigger("abc x", (5, 5), wink, 5)
      == ("abc x", (5, 5), False))
check("lệch thế hệ ô nhập thì không xóa",
      delete_trigger(wink, (1, 1), wink, 1,
                     generation_ok=False)
      == (wink, (1, 1), False))
family = "\U0001F468\u200d\U0001F469\u200d\U0001F467"
check("emoji ZWJ nhiều đơn vị xóa trọn một emoji",
      delete_trigger(f"hi {family}!", (3 + len(family) + 1,) * 2,
                     family, 3 + len(family))
      == ("hi !", (4, 4), True))

# --- Gợi ý sticker đúng chủ đề emoji (v3.9, ảnh 😋 ăn ngon) ---
import re as _re
_blocks = _re.findall(r"list\((.*?)\)\s*,\s*\)", CATALOG, _re.S)[1:]
_cat_emojis = []
for _b in _blocks:
    _cat_emojis += list(dict.fromkeys(
        "".join(_re.findall(r'"([^"]*)"', _b)).split()))
_groups = []
for _emojis, _kws, _query in _re.findall(
        r'setOf\((.*?)\)\s*,\s*listOf\((.*?)\)\s*,\s*"([^"]*)"',
        CATALOG, _re.S):
    _groups.append((_re.findall(r'"([^"]*)"', _emojis),
                    _re.findall(r'"([^"]*)"', _kws), _query))
_by_emoji = {}
_dup = []
for _emojis, _kws, _query in _groups:
    for _e in _emojis:
        if _e in _by_emoji:
            _dup.append(_e)
        _by_emoji[_e] = (_kws, _query)
check("mọi emoji catalog có nhóm gợi ý, không trùng nhóm",
      set(_cat_emojis) <= set(_by_emoji) and not _dup
      and len(set(_cat_emojis)) >= 1200)
_EXPRS = {"cuoi", "dethuong", "yeu", "buon", "gian", "soc", "ngu",
          "nghi", "ngau", "chao", "anuong", "dilam", "chucmung",
          "chu"}
check("biểu cảm gợi ý đều thuộc 14 nhóm sticker thật",
      all(_kws and all(k in _EXPRS for k in _kws)
          for _, _kws, _ in _groups))
# Ca user: 😋 ăn ngon phải ra ăn uống, không cười; 😛 lè lưỡi
# trêu mới là cười, không ăn uống.
check("😋🤤 ăn ngon -> anuong + yummy, không cười",
      _by_emoji["😋"] == (["anuong"], "yummy delicious food")
      and _by_emoji["🤤"][0] == ["anuong"])
check("😛😜🤪😝 lè lưỡi -> cười, không ăn uống",
      all(_by_emoji[e][0] == ["cuoi"]
          for e in ("😛", "😜", "🤪", "😝")))
_REPS = {
    "😂": "cuoi", "😭": "buon", "😡": "gian", "🥰": "yeu",
    "❤️": "yeu", "💔": "buon", "😱": "soc", "😴": "ngu",
    "🤔": "nghi", "😎": "ngau", "👋": "chao", "👍": "chao",
    "🍔": "anuong", "☕": "anuong", "🍺": "anuong",
    "💻": "dilam", "🎉": "chucmung", "🎂": "chucmung",
    "💯": "chu", "🐱": "dethuong", "🐶": "dethuong",
    "🐸": "cuoi", "🦁": "ngau", "🕷️": "soc", "💐": "yeu",
    "⚽": "ngau", "🎮": "cuoi", "🎸": "cuoi", "🏆": "chucmung",
    "🚗": "chao", "✈️": "chao", "🏠": "yeu", "💡": "nghi",
    "💰": "chucmung", "😷": "ngu", "🤡": "cuoi", "🇻🇳": "chao",
}
for _e, _want in _REPS.items():
    check(f"gợi ý {_e} biểu cảm chính {_want}",
          _by_emoji[_e][0][0] == _want)
_food = list(dict.fromkeys(
    "".join(_re.findall(r'"([^"]*)"', _blocks[3])).split()))
check("mọi emoji ăn uống biểu cảm chính anuong (trừ 🎂)",
      all(_by_emoji[e][0][0] == "anuong"
          for e in _food if e != "🎂"))
check("khớp đúng đoạn biểu cảm, không khớp chuỗi con",
      "stickerExpression" in CATALOG
      and 'expression in expressions' in CATALOG
      and "any { it in name }" not in CATALOG)
check("xếp biểu cảm chính trước phụ ở dải gợi ý",
      "suggestionRank" in CATALOG
      and "EmojiCatalog.suggestionRank" in SVC
      and "sortedBy" in SVC)

# --- OTA/manifest/STATUS ---
check("update.json giữ v4.2 đầy đủ SHA, không SHA rỗng v4.3",
      0 < UPDATE["versionCode"] <= 48
      and UPDATE["versionName"] in UPDATE["apkUrl"]
      and len(UPDATE["sha256"]) == 64
      and UPDATE["sizeBytes"] > 0)
check("manifest v3.9 loại update.json, không workflow",
      '"update.json" in FILES' in MANIFEST_PY
      and '"update.json",' not in MANIFEST_PY
      and ".github/" in MANIFEST_PY)
check("STATUS có mục v3.9 từng phần + emoji gợi ý",
      "v3.9" in STATUS and "từng phần" in STATUS
      and "Tất cả mục" in STATUS
      and "xóa đúng emoji kích hoạt" in STATUS
      and "yummy delicious" in STATUS)

for f in (ROOT / "app/src/main/res").rglob("*.xml"):
    try:
        ET.parse(f)
        check(f"XML ok {f.name}", True)
    except Exception as e:
        check(f"XML ok {f.name}: {e}", False)
ET.parse(ROOT / "app/src/main/AndroidManifest.xml")
check("XML ok AndroidManifest", True)

print(f"\nsettings_sections_v39_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
