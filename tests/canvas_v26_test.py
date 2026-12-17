# -*- coding: utf-8 -*-
"""
Test v2.6: render Canvas 1 view + phím dấu đồng bộ + nhóm sticker.
Mirror hình học phím (trọng số/thụt hàng a-l/hit-test) và lọc nhóm
pack28_<nhóm>_*, khẳng định source: không debounce/xếp hàng trên
đường phím dấu, rollover theo pointer, preview/gợi ý/toolbar vẽ
trong canvas, allowlist pack28_ chặn sticker cũ sót trên remote
(meo_* mèo v2.6 + pack_* bộ v2.6 + sticker mờ cũ hơn).
Chạy: python3 tests/canvas_v26_test.py
"""
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
SVC = (BASE / "StickerKeyboardService.kt").read_text()
CANVAS = (BASE / "KeyboardCanvasView.kt").read_text()
STORE = (BASE / "stickers/StickerStore.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
PANEL_XML = (ROOT / "app/src/main/res/layout/sticker_panel.xml").read_text()

passed = failed = 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name)


# --- Kiến trúc render ---
check("một custom view Canvas, không cây Button phím",
      "class KeyboardCanvasView" in CANVAS
      and "override fun onDraw" in CANVAS
      and "makeKeyButton" not in SVC
      and "buildRows" not in SVC)
check("preview/gợi ý/toolbar vẽ trong canvas",
      "drawPreview" in CANVAS and "drawStrip" in CANVAS
      and "StripMode.TOOLBAR" in CANVAS
      and "PopupWindow" not in CANVAS)
check("chạm chỉ invalidate rect phím+preview, không layout",
      "fun invalidateCell" in CANVAS
      and "requestLayout" not in CANVAS.split("onTouchEvent")[1])
check("accessibility phím ảo + click",
      "getAccessibilityNodeProvider" in CANVAS
      and "ACTION_CLICK" in CANVAS)
check("preview Cài đặt dùng đúng canvas IME",
      "KeyboardCanvasView(this)" in
      (BASE / "MainActivity.kt").read_text())

# --- Phím dấu đồng bộ, rollover ---
check("commit ngay DOWN + POINTER_DOWN rollover theo pointerId",
      "ACTION_POINTER_DOWN" in CANVAS
      and "pointers[id] = state" in CANVAS
      and "l.onKeyDown(cell.key" in CANVAS)
on_text = SVC.split("private fun onTextKey")[1].split(
    "private fun appendTelexKey")[0]
check("đường phím chữ/dấu không debounce/xếp hàng",
      "postDelayed" not in on_text and "Handler" not in on_text
      and "updateComposing()" in on_text
      and "refreshSuggestions()" in on_text)
check("phân loại field cache, không lowercase hint mỗi phím",
      "refreshFieldCache" in SVC and "fieldCacheKey" in SVC)
check("captureDownUndo chỉ khi nhấn giữ bật",
      "if (settings.longPressAlternates)" in SVC)

# --- Hình học phím (mirror weightFor/rows) ---
def weight(key):
    return {"SPACE": 3.2, "SHIFT": 1.5, "DEL": 1.5, "?123": 1.5,
            "ABC": 1.5, "ENTER": 1.5, "STICKER": 1.1}.get(key, 1.0)


def layout(row, inset, width=1080):
    total = sum(weight(k) for k in row) + inset * 2
    unit = width / total
    x = inset * unit
    rects = {}
    for k in row:
        rects[k] = (x, x + weight(k) * unit)
        x += weight(k) * unit
    return rects


row1 = layout(list("qwertyuiop"), 0)
check("hàng qwerty 10 phím đều, phủ kín ngang",
      abs(row1["q"][0]) < 0.01 and abs(row1["p"][1] - 1080) < 0.01
      and abs((row1["w"][1] - row1["w"][0]) - 108) < 0.01)
row2 = layout(list("asdfghjkl"), 0.5)
check("hàng a-l thụt nửa phím mỗi bên",
      abs(row2["a"][0] - 54) < 0.01 and abs(row2["l"][1] - 1026) < 0.01)
bottom = layout(["?123", ",", "STICKER", "SPACE", ".", "ENTER"], 0)
check("spacebar rộng nhất hàng dưới, enter mép phải",
      bottom["SPACE"][1] - bottom["SPACE"][0] >
      bottom["ENTER"][1] - bottom["ENTER"][0]
      and abs(bottom["ENTER"][1] - 1080) < 0.01)
check("hit-test tâm phím s/f/r/x/j đúng phím dấu",
      all(layout(list("asdfghjkl"), 0.5)[k][0] <=
          (layout(list("asdfghjkl"), 0.5)[k][0] +
           layout(list("asdfghjkl"), 0.5)[k][1]) / 2 <
          layout(list("asdfghjkl"), 0.5)[k][1]
          for k in "sfj"))

# --- Sticker 100: allowlist + nhóm ---
def is_bundled(name):
    return name.startswith("pack28_") and name.endswith(".webp")


check("allowlist CHỈ pack28_, loại meo_/pack_ cũ sót remote + mờ cũ",
      is_bundled("pack28_meme_cuoi.webp")
      and is_bundled("pack28_genz_1.webp")
      and is_bundled("pack28_mochi_vui.webp")
      and not is_bundled("meo_happy.webp")
      and not is_bundled("pack_meme_cuoi.webp")
      and not is_bundled("pack_genz_1.webp")
      and not is_bundled("maotuan_01.webp")
      and not is_bundled("egg_01.webp")
      and not is_bundled("ai_cat.webp")
      and not is_bundled("pack28_meme_cuoi.png"))
check("allowlist khớp build + store, không còn meo_/pack_ cũ",
      'startsWith("pack28_")' in GRADLE and 'startsWith("pack28_")' in STORE
      and 'startsWith("meo_")' not in GRADLE
      and 'startsWith("meo_")' not in STORE
      and 'startsWith("pack_")' not in GRADLE
      and 'startsWith("pack_")' not in STORE
      and "bundled-v28" in STORE)


def group_of(name):
    if name.startswith("pack28_"):
        return name[len("pack28_"):].split("_")[0] or "khac"
    return "khac"


check("nhóm từ tên file pack28_<nhóm>_, tên cũ rơi khac",
      group_of("pack28_dilam_01.webp") == "dilam"
      and group_of("pack28_nguoiyeu_02.webp") == "nguoiyeu"
      and group_of("pack28_genz_03.webp") == "genz"
      and group_of("pack28_meme_cuoi.webp") == "meme"
      and group_of("meo_happy.webp") == "khac"
      and group_of("pack_dilam_01.webp") == "khac")
for group in ["camxuc", "hoatdong", "bieucam", "meme", "genz", "dethuong", "kemchu",
              "dongvat", "anuong", "ngunghi", "dilam", "lamviec",
              "hoc", "nguoiyeu", "yeuthuong", "chucmung", "sinhnhat",
              "thethao", "thoitiet", "tienbac", "congnghe"]:
    check(f"nhãn nhóm {group}", f'"{group}" to' in STORE)
check("chip lọc nhóm trong panel + lọc tại chỗ DiffUtil",
      "group_chips" in PANEL_XML and "buildGroupChips" in SVC
      and "filterBundledByGroup" in SVC
      and "Tất cả" in SVC)
check("lưới 100 sticker: thumbnail đúng cỡ + recycle + placeholder",
      "override(thumbPx, thumbPx)" in
      (BASE / "stickers/StickerAdapter.kt").read_text()
      and "onViewRecycled" in
      (BASE / "stickers/StickerAdapter.kt").read_text()
      and "placeholder" in
      (BASE / "stickers/StickerAdapter.kt").read_text())
import glob as _glob
_assets = _glob.glob(str(ROOT / "app/src/main/assets/stickers-b64/*.webp.b64"))
check("đóng gói v2.8: 255 pack28_ (meme 163 + mochi 24 + dudu 24 + cũ 44), không meo_/pack_ cũ",
      len(_assets) == 255
      and sum("/pack28_" in a for a in _assets) == 255
      and sum("/pack28_meme_" in a for a in _assets) == 163
      and sum("/pack28_mochi_" in a for a in _assets) == 24
      and sum("/pack28_dudu_" in a for a in _assets) == 24
      and not any("/meo_" in a for a in _assets)
      and not any("/pack_" in a for a in _assets)
      and not any("tan-lam" in a or "zombie" in a for a in _assets))
check("version 15/2.9", "versionCode = 15" in GRADLE
      and 'versionName = "2.9"' in GRADLE)

print(f"\ncanvas_v26_test: {passed} pass, {failed} fail")
raise SystemExit(1 if failed else 0)
