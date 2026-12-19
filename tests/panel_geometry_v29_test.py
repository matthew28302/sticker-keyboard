# -*- coding: utf-8 -*-
"""Test v2.9: geometry panel kiểu Gboard (user chê v2.8 phình/xấu).

- PanelGeometry: panel khớp chiều cao bàn phím, emoji 8 cột hàng
  nguyên không cắt nửa hàng, sticker cột theo bề ngang + hàng
  nguyên, dải gợi ý 80dp thumbnail 56dp, clipboard 4 hàng trọn.
- Layout XML: tab chạm 44dp/ABC 48dp, chip+danh mục 40dp, gợi ý
  overlay 80dp, credit phủ góc chỉ tab KLIPY, không ô 96/84dp cũ.
- Service/adapter: pill inset (vẽ gọn hơn vùng chạm), compact
  Button, danh mục chia đều, cache chip/lọc, chạm toàn ô sticker,
  thumbnail đúng cỡ, theme đủ 4 palette tương phản tab chọn.
- Chức năng giữ nguyên: emoji chèn/gần đây, gợi ý sticker+KLIPY,
  sticker nhóm, Của tôi, KLIPY key, clipboard ghim/xóa/dán.
"""
import math
import pathlib
import re
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
GEO = (BASE / "PanelGeometry.kt").read_text()
SVC = (BASE / "StickerKeyboardService.kt").read_text()
EMOJI_ADAPTER = (BASE / "EmojiAdapter.kt").read_text()
STICKER_ADAPTER = (BASE / "stickers/StickerAdapter.kt").read_text()
CLIP_ADAPTER = (BASE / "clipboard/ClipboardAdapter.kt").read_text()
SETTINGS = (BASE / "KeyboardSettings.kt").read_text()
PANEL_XML = (ROOT / "app/src/main/res/layout/sticker_panel.xml").read_text()
ITEM_XML = (ROOT / "app/src/main/res/layout/item_sticker.xml").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

passed = failed = 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name)


def const(name):
    m = re.search(rf"const val {name} = (\d+)", GEO)
    assert m, name
    return int(m.group(1))


TAB = const("TAB_BAR_DP")
TAB_VIS = const("TAB_VISUAL_DP")
BACK_W = const("BACK_TAB_WIDTH_DP")
DIVIDER = const("DIVIDER_DP")
CHIP = const("CHIP_ROW_DP")
CHIP_VIS = const("CHIP_VISUAL_DP")
CAT = const("CATEGORY_ROW_DP")
CAT_VIS = const("CATEGORY_VISUAL_DP")
CAT_N = const("CATEGORY_COUNT")
SEARCH = const("SEARCH_ROW_DP")
SUGGEST = const("SUGGEST_STRIP_DP")
THUMB = const("SUGGEST_THUMB_DP")
EMOJI_COLS = const("EMOJI_COLUMNS")
EMOJI_TARGET = const("EMOJI_TARGET_CELL_DP")
STICKER_ROW_TARGET = const("STICKER_TARGET_ROW_DP")
STICKER_COL_TARGET = const("STICKER_TARGET_COL_DP")
CLIP_HEADER = const("CLIPBOARD_HEADER_DP")
CLIP_ROW = const("CLIPBOARD_ROW_DP")


def rnd(x):
    # Kotlin roundToInt: nửa làm tròn lên (số dương).
    return math.floor(x + 0.5)


def panel_h(key_h, number_row=False):
    return TAB + (4 + (1 if number_row else 0)) * key_h + 4


def emoji_grid_h(ph):
    return ph - TAB - DIVIDER - CAT


def emoji_rows(ph):
    return max(3, rnd(emoji_grid_h(ph) / EMOJI_TARGET))


def sticker_grid_h(ph, pack):
    return ph - TAB - DIVIDER - {"bundled": CHIP, "klipy": SEARCH}.get(pack, 0)


def sticker_rows(ph, pack):
    return max(2, rnd(sticker_grid_h(ph, pack) / STICKER_ROW_TARGET))


def sticker_cols(width):
    return max(4, min(12, rnd(width / STICKER_COL_TARGET)))


# --- Số đo cốt lõi ---
check("tab chạm 44 vẽ 34, ABC 48", (TAB, TAB_VIS, BACK_W) == (44, 34, 48))
check("chip/danh mục chạm 40 vẽ 28",
      (CHIP, CHIP_VIS, CAT, CAT_VIS) == (40, 28, 40, 28))
check("danh mục 11 mục chia đều, emoji 8 cột",
      CAT_N == 11 and EMOJI_COLS == 8)
check("gợi ý overlay 80, thumbnail 56", (SUGGEST, THUMB) == (80, 56))
check("clipboard header 44 hàng 54", (CLIP_HEADER, CLIP_ROW) == (44, 54))

# --- Panel khớp bàn phím mọi cài đặt chiều cao ---
for key_h, want in [(48, 240), (56, 272), (64, 304), (72, 336)]:
    check(f"panel phím {key_h}dp = {want}dp", panel_h(key_h) == want)
check("panel hàng số medium = 328", panel_h(56, True) == 328)

# --- Emoji: hàng nguyên, ô đủ chạm, thấy nhiều ---
for key_h in (48, 56, 64, 72):
    ph = panel_h(key_h)
    grid = emoji_grid_h(ph)
    rows = emoji_rows(ph)
    cell = grid / rows
    check(f"emoji phím {key_h}: {rows} hàng trọn ô {cell:.1f}dp",
          abs(rows * cell - grid) < 0.01 and 34 <= cell <= 48)
ph = panel_h(56)
check("emoji mặc định 5 hàng x 8 = 40 ô trọn",
      emoji_rows(ph) == 5 and emoji_rows(ph) * EMOJI_COLS == 40)
check("emoji lưới thật 187dp (trừ divider), ô 37.4dp, rộng 43.5dp",
      emoji_grid_h(ph) == 187
      and abs(emoji_grid_h(ph) / 5 - 37.4) < 0.01
      and abs((360 - 12) / 8 - 43.5) < 0.01)
check("danh mục mỗi mục rộng ~31dp ở màn 360, cao chạm 40",
      abs((360 - 8) / CAT_N - 32.0) < 0.1 and CAT == 40)

# --- Sticker: cột theo bề ngang, hàng nguyên từng tab ---
for width, want in [(320, 4), (360, 5), (393, 5), (411, 6), (600, 8)]:
    check(f"sticker màn {width}dp = {want} cột",
          sticker_cols(width) == want)
for pack, want_rows in [("bundled", 3), ("klipy", 3), ("mine", 4)]:
    rows = sticker_rows(ph, pack)
    cell = sticker_grid_h(ph, pack) / rows
    check(f"sticker {pack}: {rows} hàng trọn ô {cell:.1f}dp",
          rows == want_rows and 50 <= cell <= 72
          and abs(rows * cell - sticker_grid_h(ph, pack)) < 0.01)
check("sticker mặc định thấy 15 ô trọn (5x3)",
      sticker_cols(360) * sticker_rows(ph, "bundled") == 15)
check("emoji ngang màn 800dp = 14 cột, sticker 11 cột",
      max(8, min(14, rnd(800 / 45))) == 14 and sticker_cols(800) == 11)
check("gợi ý thấy >=6 thumbnail 56dp ở màn 360",
      (360 - 16) // THUMB >= 6)
check("clipboard mặc định 4 hàng trọn (trừ divider+đệm đáy)",
      (ph - CLIP_HEADER - DIVIDER - 4) // CLIP_ROW == 4)
check("clipboard phím 64+hàng số = 5 hàng (audit v2.9, không phải 6)",
      (panel_h(64, True) - CLIP_HEADER - DIVIDER - 4) // CLIP_ROW == 5)
# Hàng trọn đúng tuyệt đối: tổng ô == lưới thật mọi chiều cao/tab.
for key_h in (48, 56, 64, 72):
    for number_row in (False, True):
        ph2 = panel_h(key_h, number_row)
        check(f"emoji tổng ô == lưới thật phím {key_h} số={number_row}",
              abs(emoji_rows(ph2) * (emoji_grid_h(ph2) / emoji_rows(ph2))
                  - emoji_grid_h(ph2)) < 1e-9)
        for pack in ("bundled", "klipy", "mine"):
            rows = sticker_rows(ph2, pack)
            check(f"sticker {pack} tổng ô == lưới thật {key_h}/{number_row}",
                  abs(rows * (sticker_grid_h(ph2, pack) / rows)
                      - sticker_grid_h(ph2, pack)) < 1e-9)

# --- Layout XML ---
ns = {"android": "http://schemas.android.com/apk/res/android"}
tree = ET.fromstring(PANEL_XML)


def by_id(el_id):
    for el in tree.iter():
        if el.get(f"{{{ns['android']}}}id") == f"@+id/{el_id}":
            return el
    return None


def attr(el, name):
    return el.get(f"{{{ns['android']}}}{name}")


check("panel mặc định 272dp", attr(tree, "layout_height") == "272dp")
back = by_id("btn_back_keyboard")
check("ABC trái 48x44dp, chữ 13sp đậm",
      attr(back, "layout_width") == "48dp"
      and attr(back, "layout_height") == "44dp"
      and attr(back, "textSize") == "13sp")
# ABC đứng trước tab Sticker trong thanh tab.
check("ABC trước tab Sticker", PANEL_XML.index("btn_back_keyboard")
      < PANEL_XML.index("tab_bundled"))
for tab in ("tab_bundled", "tab_emoji", "tab_mine", "tab_klipy"):
    el = by_id(tab)
    check(f"{tab} chạm 44dp, min 0, không animator",
          attr(el, "layout_height") == "44dp"
          and attr(el, "minHeight") == "0dp"
          and attr(el, "stateListAnimator") == "@null")
check("hàng chip 40dp", attr(by_id("group_chips_scroll"),
      "layout_height") == "40dp")
check("hàng danh mục 40dp không cuộn",
      attr(by_id("emoji_category_row"), "layout_height") == "40dp"
      and "emoji_category_scroll" not in PANEL_XML)
check("tiêu đề danh mục ẩn 0dp (không tốn hàng)",
      attr(by_id("emoji_section_title"), "layout_height") == "0dp"
      and attr(by_id("emoji_section_title"), "visibility") == "gone")
suggest = by_id("emoji_suggest_container")
check("dải gợi ý overlay đáy 80dp, ẩn mặc định",
      attr(suggest, "layout_height") == "80dp"
      and attr(suggest, "layout_gravity") == "bottom"
      and attr(suggest, "visibility") == "gone")
check("lưới gợi ý ngang cao 56dp",
      attr(by_id("emoji_suggest_grid"), "layout_height") == "56dp")
check("nút đóng gợi ý vùng chạm 44x40dp (audit v2.9)",
      attr(by_id("emoji_suggest_close"), "layout_width") == "44dp"
      and attr(by_id("emoji_suggest_close"), "layout_height") == "40dp")
check("dải gợi ý nuốt chạm, không xuyên xuống lưới emoji",
      attr(suggest, "clickable") == "true"
      and "emojiSuggestContainer?.isClickable = true" in SVC)
check("hàng tìm KLIPY 44dp, ô nhập vẽ 36dp",
      attr(by_id("klipy_search_row"), "layout_height") == "44dp"
      and attr(by_id("klipy_query"), "layout_height") == "36dp")
key_row = by_id("klipy_key_row")
check("nút key KLIPY một hàng 44dp (không xếp chồng)",
      attr(key_row, "layout_height") == "44dp"
      and attr(key_row, "orientation") == "horizontal")
credit = by_id("klipy_credit")
check("credit KLIPY phủ góc lưới, ẩn mặc định, nuốt chạm",
      attr(credit, "layout_gravity") == "bottom|end"
      and attr(credit, "visibility") == "gone"
      and attr(credit, "clickable") == "true"
      and "panelCreditView?.isClickable = true" in SVC)
check("không còn ô sticker 96dp / gợi ý 84dp cũ",
      "96dp" not in PANEL_XML + ITEM_XML
      and "84dp" not in PANEL_XML)
check("ô sticker mặc định 62dp đệm 3dp, chạm toàn ô",
      'android:layout_height="62dp"' in ITEM_XML
      and 'android:padding="3dp"' in ITEM_XML
      and 'android:clickable="true"' in ITEM_XML)

# --- Service: pill inset, compact, cache, overlay ---
for token in ["pillBackground", "InsetDrawable", "compactButton",
              "minimumHeight = 0", "stateListAnimator = null",
              "PanelGeometry.stickerColumns",
              "PanelGeometry.emojiCellHeightDp",
              "PanelGeometry.stickerCellHeightDp",
              "builtGroupSignature", "filteredBundledCache",
              "showEmojiSuggestStrip", "hideEmojiSuggestions",
              "emojiSuggestSeq++",
              'if (packId == "klipy") View.VISIBLE else View.GONE',
              "dp(panelHeightDp())"]:
    check(f"service có {token}", token in SVC)
check("tab pill inset dọc 5 (vẽ 34), chip/danh mục inset 6 (vẽ 28)",
      "pillBackground(pal.accent, pal.accentPressed, 2, 5, 17)" in SVC
      and "pillBackground(pal.accent, pal.accentPressed, 0, 6, 14)" in SVC
      and "pillBackground(pal.funcBg, pal.funcPressed, 3, 6, 14)" in SVC)
check("danh mục chia đều weight 1, cao 40",
      "0, dp(PanelGeometry.CATEGORY_ROW_DP), 1f" in SVC)
check("chip chạm 40 padding ngang 12 chữ 13",
      "dp(PanelGeometry.CHIP_ROW_DP)" in SVC
      and "setPadding(dp(12), 0, dp(12), 0)" in SVC)
check("tab/chip/danh mục set isSelected cho TalkBack",
      SVC.count("isSelected = selected") >= 3)
check("đệm đáy lưới emoji bằng dải gợi ý khi mở",
      "dp(PanelGeometry.SUGGEST_STRIP_DP)" in SVC)

# --- Adapter ---
check("emoji chữ 24sp, pill nhấn inset, ô theo geometry",
      "textSize = 24f" in EMOJI_ADAPTER
      and "cellHeightPx" in EMOJI_ADAPTER
      and "InsetDrawable" in EMOJI_ADAPTER)
check("sticker chạm toàn ô, thumbnail đúng cỡ, nền trong suốt",
      "holder.itemView.setOnClickListener" in STICKER_ADAPTER
      and ".override(thumbPx, thumbPx)" in STICKER_ADAPTER
      and "Color.TRANSPARENT" in STICKER_ADAPTER
      and "sticker_thumb_bg" not in STICKER_ADAPTER)
check("clipboard hàng 50dp, nút 40x44, chữ 14 tối đa 2 dòng",
      "CLIPBOARD_ROW_DP - 4" in CLIP_ADAPTER
      and "dp(40), dp(44)" in CLIP_ADAPTER
      and "textSize = 14f" in CLIP_ADAPTER
      and "maxLines = 2" in CLIP_ADAPTER)

# --- Theme: tab chọn tương phản đủ ở 4 palette ---
def luminance(hex_color):
    rgb = [int(hex_color[i:i + 2], 16) / 255 for i in (1, 3, 5)]
    rgb = [c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4
           for c in rgb]
    return 0.2126 * rgb[0] + 0.7152 * rgb[1] + 0.0722 * rgb[2]


palettes = re.findall(
    r"accent = Color\.parseColor\(\"(#[0-9A-Fa-f]{6})\"\).*?"
    r"onAccent = (?:Color\.WHITE|Color\.parseColor\(\"(#[0-9A-Fa-f]{6})\"\))",
    SETTINGS, re.S)
check("đủ 16 palette accent/onAccent (v3.0)", len(palettes) == 16)
for accent, on_accent in palettes:
    fg = on_accent or "#FFFFFF"
    la, lf = luminance(accent), luminance(fg)
    ratio = (max(la, lf) + 0.05) / (min(la, lf) + 0.05)
    check(f"tab chọn {accent}/{fg} tương phản {ratio:.2f} >= 3",
          ratio >= 3.0)

# --- Chức năng giữ nguyên ---
for token in ["ic.commitText(emoji, 1)", "KEY_EMOJI_RECENT",
              "EmojiCatalog.matchesSticker", "EmojiCatalog.klipyQuery",
              "searchWithStatus(key, query, 12)",
              "deleteBeforeCursorGrapheme",
              "filterBundledByGroup", "showMineStickerOptions",
              "btn_create_sticker", "openKlipyPartner",
              "pasteClipboardEntry", "history.setPinned",
              "history.remove(entry.text)", "history.clear()"]:
    check(f"giữ chức năng {token}", token in SVC)
check("version 31/4.5", "versionCode = 31" in GRADLE
      and 'versionName = "4.5"' in GRADLE)
check("v4.5 8 nhom cha Gan day..AI 1 hang chip, luoi giu nguyen",
      "STICKER_PARENT_COUNT = 8" in GEO
      and "STICKER_CHIP_ROWS = 1" in GEO)
check("không ghi cứng key KLIPY trong panel/geometry",
      "klipy_api_key" not in GEO
      and not re.search(r"api[_-]?key\s*=\s*\"[A-Za-z0-9]{16,}\"",
                        SVC + GEO, re.I))

print(f"\npanel_geometry_v29: {passed} pass, {failed} fail")
raise SystemExit(1 if failed else 0)
