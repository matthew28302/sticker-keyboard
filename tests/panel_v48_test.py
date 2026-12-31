# -*- coding: utf-8 -*-
"""Test v4.8: panel sticker dễ ấn (user: "sắp xếp khó ấn",
ảnh máy thật v4.7 lưới 6 cột + chip/tab nhỏ).

- Lưới ít cột sticker to: 4 cột ở 360-411dp (máy user 6->4),
  3 hàng trọn ô ~94,5x77dp ở 390dp, panel 328dp = bàn phím
  272 + 1 hàng phím; không cắt nửa hàng mọi chiều cao phím/
  hàng số/tab, kể cả khi hàng tìm local hiện thêm.
- Mọi vùng chạm >= 48dp: ô sticker, chip bộ/cha (chữ 14, đệm
  14, cách nhau 8, min rộng 56), tab, ABC 56x48, tìm/xóa tìm,
  Xóa hết (chip), danh mục emoji 52x48 cuộn ngang + nút xóa ghim
  cố định 52x48 cuối hàng, ô emoji,
  nút đóng gợi ý 48x48, thumbnail gợi ý 64, clipboard 48.
- Giữ hành vi v4.5: Gần đây/Ghim đầu hàng cha, nhấn giữ chip
  ghim bộ, gom giống nhau, import chỉ ở Của tôi, KLIPY, tìm
  bộ, gợi ý sticker, GIF động <=240px trong suốt, animate
  trong panel, dedupe, nhớ cuộn từng tab, recycled rows +
  thumbnail đúng cỡ ô mới.
- Version 34/4.8, update.json giữ nguyên v4.7 đầy đủ SHA.
- Render panel-v48-*.png 780x656 (390x328dp @2x).
- Harness Kotlin thật PanelV48Harness biên dịch cùng
  PanelGeometry.kt nếu có JDK + kotlinc jar, không thì SKIP.
"""
import json
import math
import os
import pathlib
import re
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
GEO = (BASE / "PanelGeometry.kt").read_text()
SVC = (BASE / "StickerKeyboardService.kt").read_text()
EMOJI_ADAPTER = (BASE / "EmojiAdapter.kt").read_text()
STICKER_ADAPTER = (BASE / "stickers/StickerAdapter.kt").read_text()
CLIP_ADAPTER = (BASE / "clipboard/ClipboardAdapter.kt").read_text()
GROUPS = (BASE / "stickers/StickerGroups.kt").read_text()
PANEL_XML = (ROOT / "app/src/main/res/layout/sticker_panel.xml").read_text()
ITEM_XML = (ROOT / "app/src/main/res/layout/item_sticker.xml").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
UPDATE = json.loads((ROOT / "update.json").read_text())

passed = failed = 0


def check(name, cond, extra=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name, extra[:500] if extra else "")


def const(name):
    m = re.search(rf"const val {name} = (\d+)", GEO)
    assert m, name
    return int(m.group(1))


TAB = const("TAB_BAR_DP"); BACK_W = const("BACK_TAB_WIDTH_DP")
DIV = const("DIVIDER_DP"); CHIP = const("CHIP_ROW_DP")
CHIP_MIN_W = const("CHIP_MIN_WIDTH_DP")
CAT = const("CATEGORY_ROW_DP"); CAT_W = const("CATEGORY_ITEM_WIDTH_DP")
SEARCH = const("SEARCH_ROW_DP")
SUGGEST = const("SUGGEST_STRIP_DP"); THUMB = const("SUGGEST_THUMB_DP")
ROW_T = const("STICKER_TARGET_ROW_DP"); COL_T = const("STICKER_TARGET_COL_DP")
MIN_C = const("STICKER_MIN_COLUMNS"); MAX_C = const("STICKER_MAX_COLUMNS")
EMOJI_T = const("EMOJI_TARGET_CELL_DP")
CLIP_H = const("CLIPBOARD_HEADER_DP"); CLIP_R = const("CLIPBOARD_ROW_DP")


def rnd(x):
    return math.floor(x + 0.5)


def panel_h(key_h, number_row=False):
    # bàn phím (strip 44 + hàng phím + đệm 4) + 1 hàng phím
    return 44 + (4 + (1 if number_row else 0)) * key_h + 4 + key_h  # v6.4 PANEL_EXTRA=0


def sticker_grid(ph, pack, search=False):
    # v6.4: bo tim bo local, search khong tru them o bundled/mine.
    extra = {"bundled": CHIP, "mine": CHIP,
             "klipy": SEARCH}.get(pack, 0)
    return ph - TAB - DIV - extra


def sticker_rows(ph, pack, search=False):
    return max(2, rnd(sticker_grid(ph, pack, search) / ROW_T))


def sticker_cols(w):
    return max(MIN_C, min(MAX_C, rnd(w / COL_T)))


def emoji_grid(ph):
    return ph - TAB - DIV - CAT


def emoji_rows(ph):
    return max(3, math.floor(emoji_grid(ph) / EMOJI_T))


def emoji_cols(w):
    return max(6, min(12, math.floor(w / EMOJI_T)))


# --- Vùng chạm >= 48dp ---
check("tab/chip/danh mục/tìm/clipboard header 48dp",
      (TAB, CHIP, CAT, SEARCH, CLIP_H) == (48, 48, 48, 48, 48))
check("ABC 56 rộng, chip min 56, danh mục 52, gợi ý thumb 64",
      (BACK_W, CHIP_MIN_W, CAT_W, THUMB) == (56, 56, 52, 64))
check("dải gợi ý 113 = 1 + 48 tiêu đề + 64 thumb",
      SUGGEST == 1 + 48 + THUMB and const("SUGGEST_STATUS_DP") == 49)

# --- Panel + lưới mặc định ---
ph = panel_h(56)
check("panel mặc định 328dp v6.4 (bàn phím 272 + 56)", ph == 328)
check("lưới bundled/mine/klipy 231dp, 3 hàng ô 77dp v6.4",
      all(sticker_grid(ph, p) == 231 and sticker_rows(ph, p) == 3
          and abs(sticker_grid(ph, p) / 3 - 77) < 0.01
          for p in ("bundled", "mine", "klipy")))
check("v6.4 khong con hang tim local tru luoi",
      sticker_grid(ph, "bundled", True) == 231
      and sticker_rows(ph, "bundled", True) == 3)
for w, want in [(320, 4), (360, 5), (390, 5), (411, 5),
                (480, 6), (600, 8), (800, 10)]:  # v6.4 5 cot gon
    check(f"sticker màn {w}dp = {want} cột, ô rộng "
          f"{(w - 12) / want:.1f}dp >= 48",
          sticker_cols(w) == want and (w - 12) / want >= 48)
check("390dp thấy 15 ô trọn 5x3, ô ~76x77dp v6.4",
      sticker_cols(390) * sticker_rows(ph, "bundled") == 15
      and abs((390 - 12) / 5 - 75.6) < 0.01)
# Mọi cài đặt: hàng trọn tuyệt đối + ô >= 48dp.
for key_h in (48, 56, 64, 72):
    for num in (False, True):
        ph2 = panel_h(key_h, num)
        for pack in ("bundled", "mine", "klipy"):
            for search in (False, True):
                rows = sticker_rows(ph2, pack, search)
                cell = sticker_grid(ph2, pack, search) / rows
                check(f"sticker trọn {key_h}/{num}/{pack}/{search} "
                      f"ô {cell:.1f}dp",
                      abs(rows * cell - sticker_grid(ph2, pack, search)) < 1e-9
                      and cell >= 48)
        er = emoji_rows(ph2)
        ecell = emoji_grid(ph2) / er
        check(f"emoji trọn {key_h}/{num} ô {ecell:.1f}dp",
              abs(er * ecell - emoji_grid(ph2)) < 1e-9 and ecell >= 48)
for w, want in [(320, 6), (360, 6), (390, 7), (411, 7), (800, 12)]:
    check(f"emoji màn {w}dp = {want} cột ô rộng >= 48",
          emoji_cols(w) == want and (w - 12) / want >= 48)
check("emoji mặc định 4 hàng x 7 = 28 ô v6.4 panel gon hon",
      emoji_rows(ph) == 4 and emoji_cols(390) == 7)
check("clipboard mặc định 5 hàng trọn",
      (ph - CLIP_H - DIV - 4) // CLIP_R == 5)
check("geometry v6.4 khong tru hang tim o bundled/mine",
      "searchRowVisible: Boolean = false" in GEO
      and '"bundled", "mine" -> CHIP_ROW_DP' in GEO)
check("panel = bàn phím + 1 hàng phím trong code",
      "keyboardHeightDp(keyHeightDp, numberRow, stripVisible = true) +\n"
      "            keyHeightDp" in GEO)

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


check("panel XML mặc định 328dp v6.4", attr(tree, "layout_height") == "328dp")
back = by_id("btn_back_keyboard")
check("ABC 56x48dp chữ 15sp",
      (attr(back, "layout_width"), attr(back, "layout_height"),
       attr(back, "textSize")) == ("56dp", "48dp", "15sp"))
for tab in ("tab_bundled", "tab_emoji", "tab_mine", "tab_klipy"):
    el = by_id(tab)
    check(f"{tab} chạm 48dp", attr(el, "layout_height") == "48dp")
check("hàng chip 48dp", attr(by_id("group_chips_scroll"),
      "layout_height") == "48dp"
      and attr(by_id("group_chips"), "layout_height") == "48dp")
check("danh mục emoji cuộn ngang 48dp",
      attr(by_id("emoji_category_scroll"), "layout_height") == "48dp"
      and attr(by_id("emoji_category_row"), "layout_height") == "48dp")
suggest = by_id("emoji_suggest_container")
check("dải gợi ý overlay 113dp ẩn mặc định",
      attr(suggest, "layout_height") == "113dp"
      and attr(suggest, "visibility") == "gone")
check("lưới gợi ý 64dp, nút đóng 48x48dp trong hàng tiêu đề",
      attr(by_id("emoji_suggest_grid"), "layout_height") == "64dp"
      and attr(by_id("emoji_suggest_close"), "layout_width") == "48dp"
      and attr(by_id("emoji_suggest_close"), "layout_height") == "48dp")
check("hàng tìm 48dp, ô nhập 48dp, nút tìm 76x48, xóa 56x48",
      attr(by_id("klipy_search_row"), "layout_height") == "48dp"
      and attr(by_id("klipy_query"), "layout_height") == "48dp"
      and attr(by_id("btn_klipy_search"), "layout_width") == "76dp"
      and attr(by_id("btn_klipy_search"), "layout_height") == "48dp"
      and attr(by_id("btn_klipy_clear"), "layout_width") == "56dp"
      and attr(by_id("btn_klipy_clear"), "layout_height") == "48dp")
check("hàng key KLIPY 48dp, nút tạo sticker 48dp",
      attr(by_id("klipy_key_row"), "layout_height") == "48dp"
      and attr(by_id("btn_create_sticker"), "layout_height") == "48dp")
check("không còn vùng chạm 40/44dp trong panel XML",
      "40dp" not in PANEL_XML and "44dp" not in PANEL_XML)
check("ô sticker mặc định 77dp đệm 6dp chạm toàn ô v6.4",
      'android:layout_height="77dp"' in ITEM_XML
      and 'android:padding="6dp"' in ITEM_XML
      and 'android:clickable="true"' in ITEM_XML)

# --- Service: chip/tab to, thumbnail ô mới, cuộn chip chọn ---
for token in ["textSize = 14f",
              "minimumWidth = dp(PanelGeometry.CHIP_MIN_WIDTH_DP)",
              "setMargins(dp(3), 0, dp(3), 0)",
              "setPadding(dp(10), 0, dp(10), 0)",
              "scrollSelectedChipIntoView()",
              "requestRectangleOnScreen",
              "val searchVisible = ::searchRow.isInitialized",
              "coerceIn(dp(56), dp(112))",
              "dp(PanelGeometry.CATEGORY_ITEM_WIDTH_DP)",
              "pillBackground(pal.accent, pal.accentPressed, 0, 5, 19)",
              "pillBackground(pal.accent, pal.accentPressed, 2, 5, 19)"]:
    check(f"service có {token}", token in SVC)
check("emoji chữ 28sp", "textSize = 28f" in EMOJI_ADAPTER)
check("clipboard nút/thumbnail 48x48",
      CLIP_ADAPTER.count("dp(48), dp(48)") == 2)

# --- Hồi quy tester v4.8 (3 ca chưa đạt vòng đầu) ---
# Ca 1: minimumWidth chip phải đặt SAU compactButton (hàm đó
# đặt minimumWidth = 0), nếu không chip ngắn AI/🔍 < 48dp.
make_chip = SVC[SVC.index("private fun makeChip("):]
make_chip = make_chip[:make_chip.index("private fun openMainActivity")]
check("makeChip: minimumWidth đặt sau compactButton",
      make_chip.index("compactButton(this)")
      < make_chip.index(
          "minimumWidth = dp(PanelGeometry.CHIP_MIN_WIDTH_DP)"))
for label, text_w in [("AI", 16), ("Chó", 30), ("Mèo", 34)]:
    # v6.4: rộng chip = max(min 56, chữ + đệm ngang 10+10)
    check(f"chip ngắn {label} rộng >= 56dp",
          max(CHIP_MIN_W, text_w + 20) >= 56 and CHIP_MIN_W == 56)
# Ca 2: credit KLIPY không clickable (không vùng chết nuốt
# chạm sticker góc dưới-phải), cả XML lẫn service.
credit = by_id("klipy_credit")
check("credit KLIPY clickable=false trong XML",
      attr(credit, "clickable") == "false")
check("service không bật clickable cho credit",
      "panelCreditView?.isClickable = true" not in SVC
      and "panelCreditView?.isClickable = false" in SVC)
# Ca 3: nút xóa emoji ghim cố định 52x48 ngoài vùng cuộn,
# danh mục cuộn ở phần còn lại (scroll weight 1).
del_btn = by_id("emoji_category_delete")
check("nút xóa emoji cố định 52x48dp trong XML",
      (attr(del_btn, "layout_width"), attr(del_btn, "layout_height"))
      == ("52dp", "48dp"))
check("vùng cuộn danh mục weight 1, nút xóa ngoài scroll",
      attr(by_id("emoji_category_scroll"), "layout_weight") == "1"
      and PANEL_XML.index("emoji_category_scroll")
      < PANEL_XML.index("emoji_category_delete")
      and attr(by_id("emoji_category_bar"), "layout_height") == "48dp")
check("service: xóa emoji không thêm vào hàng cuộn, click wired",
      "row.addView(delBtn)" not in SVC
      and "R.id.emoji_category_delete" in SVC
      and 'emojiCategoryButtons.add(delBtn to "__del__")' in SVC)

# --- Giữ hành vi v4.5 ---
parents = re.findall(r'Parent\("(\w+)",', GROUPS)
check("hàng cha v6.5: Ghim đầu tiên, Gần đây rồi Mèo/Chó/Meme/Cute/Thú/AI",
      parents == ["pinned", "recent", "cat", "dog", "meme",
                  "cute", "animal", "ai"], str(parents))
for token in ["togglePinnedPack", "onLongClick = { togglePinnedPack(pack) }",
              "isAvailable",
              "runKlipySearch", "showEmojiSuggestions",
              "packScrollPositions", "savePackScroll",
              "restorePackScroll", "chipRowCache",
              "setItemViewCacheSize(15)",
              "recycledViewPool.setMaxRecycledViews(0, 30)"]:
    check(f"giữ hành vi {token}", token in SVC)
check("gom Peach Goma = Mochi Peach còn trong StickerGroups",
      "Mochi Peach" in GROUPS and "peach" in GROUPS.lower())
check("GIF gửi 240px + animate panel (không gọi dontAnimate)",
      "240" in SVC and ".dontAnimate()" not in STICKER_ADAPTER)
check("thumbnail Glide đúng cỡ + recycle hủy request",
      ".override(thumbPx, thumbPx)" in STICKER_ADAPTER
      and "onViewRecycled" in STICKER_ADAPTER)

# --- Version / OTA / render ---
check("version 63/7.7", "versionCode = 63" in GRADLE
      and 'versionName = "7.7"' in GRADLE)
check("update.json giữ nguyên ban truoc đầy đủ SHA (OTA parent lam)",
      0 < UPDATE["versionCode"] <= 62 and UPDATE["versionName"] != "7.7"
      and UPDATE["versionName"] in UPDATE["apkUrl"]
      and len(UPDATE["sha256"] or "") == 64
      and (UPDATE["sizeBytes"] or 0) > 0)
try:
    from PIL import Image
    for name in ["panel-v48-parent.png", "panel-v48-cat.png",
                 "panel-v48-recent.png", "panel-v48-mine.png",
                 "panel-v48-emoji.png"]:
        # PNG render mau khong commit trong repo (chi co o
        # working tree tao ra chung): thieu file thi skip ro
        # ly do thay vi crash o commit sach; co file van
        # kiem dung kich thuoc nhu cu.
        if not (ROOT / name).is_file():
            print(f"SKIP render {name}: file mau khong commit")
            continue
        im = Image.open(ROOT / name)
        check(f"render {name} 780x656 (390x328dp @2x)",
              im.size == (780, 656), str(im.size))
except ImportError:
    print("SKIP render check: thieu PIL")

# --- Harness Kotlin thật nếu có toolchain ---
TOOLS = pathlib.Path("/tmp/maker-tools")


def _jar(env_name, *candidates):
    if os.environ.get(env_name):
        return os.environ[env_name]
    for c in candidates:
        if pathlib.Path(c).exists():
            return str(c)
    return None


java = os.environ.get("MAKER_JAVA") or shutil.which("java")
embeddable = _jar("MAKER_KOTLINC_JAR", TOOLS / "kotlin-embeddable.jar")
stdlib = _jar("MAKER_STDLIB_JAR", TOOLS / "kotlin-stdlib.jar")
trove = _jar("MAKER_TROVE_JAR", TOOLS / "trove4j.jar")
annotations = _jar("MAKER_ANNOTATIONS_JAR", TOOLS / "annotations.jar")
sources = [BASE / "PanelGeometry.kt",
           ROOT / "tests/kotlin/PanelV48Harness.kt"]
if java and embeddable and stdlib and all(s.exists() for s in sources):
    with tempfile.TemporaryDirectory() as tmp:
        out = pathlib.Path(tmp) / "classes"
        out.mkdir()
        proc = subprocess.run(
            [java, "-cp",
             ":".join(x for x in (embeddable, stdlib, trove, annotations) if x),
             "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
             "-no-stdlib", "-cp", stdlib, "-d", str(out)]
            + [str(s) for s in sources],
            capture_output=True, text=True, timeout=600)
        check("bien dich harness Kotlin v4.8", proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}", "PanelV48HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness Kotlin v4.8 failures=0",
                  run.returncode == 0 and "failures=0" in run.stdout,
                  run.stdout + run.stderr)
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc jar "
          f"(java={bool(java)}, embeddable={bool(embeddable)}, "
          f"stdlib={bool(stdlib)}) — compilation chua kiem chung")

print(f"\npanel_v48_test: {passed} pass, {failed} fail")
raise SystemExit(1 if failed else 0)
