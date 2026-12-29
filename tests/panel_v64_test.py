# -*- coding: utf-8 -*-
"""Test v6.4: bo cuc lai panel sticker gon gang, nhanh gon
(user: "phan hien thi bo cuc sticker qua to, nut tim kiem
vo dung. r an vao cho, hien ra cac loai sticker cho. phien
qua. bo cuc lai cho gon gang, de thao tac va nhanh gon hon").

- Bo nut/tim kiem bo local han (chi tab KLIPY con o tim).
- Chip MOT cap phang cuon ngang: Gan day, Ghim, Meo/Cho/
  Meme/Cute/Thu/AI, roi tung bo; chon chip nhom la luoi
  gop cua nhom ngay (an Cho ra sticker cho, khong hien
  cac loai cho), chon chip bo la luoi bo do. Khong drill-
  down, khong chip quay lai.
- Luoi gon hon v6.3 (3 cot o 126x90dp panel 368dp thay 9)
  nhung cham >= 48dp: 5 cot x 3 hang o ~76x77dp o 390dp,
  panel 328dp, thay 15 sticker.
- Cham gui ngay, nhan giu xem truoc giu, recycled rows,
  thumbnail dung co, gom giong nhau, import chi Cua toi.
- Version 50/6.4, update.json khong dung (OTA parent lam).
"""
import json
import math
import pathlib
import re

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
GEO = (BASE / "PanelGeometry.kt").read_text()
SVC = (BASE / "StickerKeyboardService.kt").read_text()
PANEL_XML = (ROOT / "app/src/main/res/layout/sticker_panel.xml").read_text()
STRINGS = (ROOT / "app/src/main/res/values/strings.xml").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
UPDATE = json.loads((ROOT / "update.json").read_text())

passed = failed = 0


def check(name, cond, extra=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name, extra[:300] if extra else "")


def const(name):
    m = re.search(rf"const val {name} = (\d+)", GEO)
    assert m, name
    return int(m.group(1))


def rnd(x):
    return math.floor(x + 0.5)


TAB = const("TAB_BAR_DP"); DIV = const("DIVIDER_DP")
CHIP = const("CHIP_ROW_DP"); SEARCH = const("SEARCH_ROW_DP")
ROW_T = const("STICKER_TARGET_ROW_DP"); COL_T = const("STICKER_TARGET_COL_DP")
MIN_C = const("STICKER_MIN_COLUMNS"); MAX_C = const("STICKER_MAX_COLUMNS")


def panel_h(key_h=56, number_row=False):
    kb = 44 + (4 + (1 if number_row else 0)) * key_h + 4
    return kb + key_h + const("PANEL_EXTRA_DP")


def grid_h(ph, pack):
    extra = {"bundled": CHIP, "mine": CHIP, "klipy": SEARCH}.get(pack, 0)
    return ph - TAB - DIV - extra


def rows(ph, pack="bundled"):
    return max(2, rnd(grid_h(ph, pack) / ROW_T))


def cols(w):
    return max(MIN_C, min(MAX_C, rnd(w / COL_T)))


# --- Hinh hoc gon hon v6.3, cham >= 48dp ---
check("panel mac dinh 328dp (ban phim 272 + 1 hang phim, khong +40)",
      panel_h() == 328 and const("PANEL_EXTRA_DP") == 0)
check("panel XML mac dinh 328dp", 'android:layout_height="328dp"' in PANEL_XML)
check("cot 320/360/390/411/480/600/800 = 4/5/5/5/6/8/10",
      [cols(w) for w in (320, 360, 390, 411, 480, 600, 800)]
      == [4, 5, 5, 5, 6, 8, 10], str([cols(w) for w in (320, 360, 390, 411, 480, 600, 800)]))
check("390dp: 5 cot x 3 hang = 15 sticker thay ngay (v6.3: 9)",
      cols(390) == 5 and rows(panel_h()) == 3 and cols(390) * rows(panel_h()) == 15)
cell_w = (390 - 12) / cols(390)
cell_h = grid_h(panel_h(), "bundled") / rows(panel_h())
check("o 390dp ~76x77dp, cham >= 48dp moi chieu",
      75 < cell_w < 77 and 76 < cell_h < 78 and cell_w >= 48 and cell_h >= 48,
      f"{cell_w:.1f}x{cell_h:.1f}")
for key_h in (48, 52, 56, 60, 64, 72):
    for number_row in (False, True):
        ph = panel_h(key_h, number_row)
        for pack in ("bundled", "mine", "klipy"):
            ch = grid_h(ph, pack) / rows(ph, pack)
            check(f"o cao >=48dp phim {key_h} so={number_row} {pack}",
                  ch >= 48, f"{ch:.1f}")
            check(f"hang tron khong cat phim {key_h} so={number_row} {pack}",
                  abs(rows(ph, pack) * ch - grid_h(ph, pack)) < 0.01)
for w in (320, 360, 390, 411, 480):
    check(f"o rong >=48dp man {w}", (w - 12) / cols(w) >= 48)
check("chip cham 48dp, icon 24dp, min rong 56dp",
      CHIP == 48 and const("CHIP_ICON_DP") == 24
      and const("CHIP_MIN_WIDTH_DP") == 56)
check("tab 48dp giu nguyen", TAB == 48)

# --- Bo tim kiem bo local han ---
for gone in ("startLocalPackSearch", "runLocalPackSearch",
             "searchLocalPack", "ChipLevel", "chipLevel",
             "localSearchPackIds", "__search__", "addSearchChip",
             "addBackChip"):
    check(f"khong con {gone} trong service", gone not in SVC)
for gone in ("sticker_search_pack_chip", "sticker_search_pack_hint",
             "sticker_back_to_parents"):
    check(f"khong con chuoi {gone}", gone not in STRINGS and gone not in SVC)
check("o tim chi hien o tab KLIPY",
      'searchRow.visibility = if (packId == "klipy")' in SVC)
check("Enter o tim = tim KLIPY", "runKlipySearch()" in SVC)

# --- Chip mot cap phang, an Cho ra luoi cho gop ngay ---
build = SVC[SVC.index("private fun buildStickerChips("):]
build = build[:build.index("private fun isChipSelected")]
bundled_build = build[build.index("for (parent in parents)"):]
check("hang chip phang: nhom truoc, tung bo sau, + Tai them cuoi",
      bundled_build.index("for (pack in packs)")
      < bundled_build.index('"__packs__"'))
check("chip nhom chon = selectParent (luoi gop ngay)",
      "selectParent(parent.id)" in build)
check("chip bo chon = selectPack cung hang",
      "addPackChip(pack, pack.parentId)" in build
      and "onClick = { selectPack(pack, parentId) }" in build)
check("Cua toi phang + Nhap sticker cuoi hang, khong tim kiem",
      '"__import__"' in build and "MINE_PARENT_ID" in build)
check("v6.5 bo han chip Xoa het khoi hang phang (user: "
      "'loi ra nut xoa het? chi vay ni')",
      '"__recent_clear__"' not in build
      and "clearRecentStickers" not in SVC)
sel_parent = SVC[SVC.index("private fun selectParent"):]
sel_parent = sel_parent[:sel_parent.index("private fun selectPack")]
check("selectParent xoa pack cu -> luoi gop, khong cap con",
      "selectedPackId = null" in sel_parent
      and "submitSelectedPack()" in sel_parent)
items_fn = SVC[SVC.index("private fun itemsForSelection"):]
items_fn = items_fn[:items_fn.index("private fun submitSelectedPack")]
check("luoi gop childrenOf(parent) khử trùng theo duong dan",
      "childrenOf(parentId)" in items_fn
      and "seen.add(item.file.absolutePath)" in items_fn)
check("chip sang: bo khi xem bo, nhom khi xem luoi gop",
      "selectedPackId == null" in SVC[SVC.index("private fun isChipSelected"):][:400])
check("nhan giu chip bo van ghim/bo ghim",
      "onLongClick = { togglePinnedPack(pack) }" in build)
check("import chi Cua toi: nhom/Ghim chi bo co san (inParent)",
      "isAvailable" in (BASE / "stickers/StickerGroups.kt").read_text())

# --- Giu thao tac cu ---
check("cham sticker gui ngay", "onStickerFileClicked(item)" in SVC)
check("nhan giu xem truoc lon giu nguyen",
      "showStickerPreview(item)" in SVC
      and const("PREVIEW_IMAGE_DP") == 220)
check("recycled rows pool 30 + cache 15 cho luoi 5 cot",
      "setMaxRecycledViews(0, 30)" in SVC
      and "setItemViewCacheSize(15)" in SVC)
check("thumbnail dung co o moi (thumbPx theo o)",
      "adapter.thumbPx = thumb" in SVC)
check("cuon chip dang chon vao tam nhin",
      "scrollSelectedChipIntoView()" in SVC)

# --- Vong 2 (tester FAIL 36e28e6) ca 1: chip dang chon cuon
# vao tam nhin o duong chon/mo panel, ke ca cache-hit ---
check("buildStickerChips co co cuon, mac dinh tat (build nen "
      "khong giat khi user tu luot)",
      "scrollSelectedIntoView: Boolean = false" in build)
cache_hit = build[build.index("signature == builtGroupSignature"):]
cache_hit = cache_hit[:cache_hit.index("attachCachedChipRow")]
check("cache-hit: style + cuon khi co bat (an chip cat nua/"
      "mo lai panel khong treo chip sang ngoai tam nhin)",
      "styleStickerChips()" in cache_hit
      and "if (scrollSelectedIntoView)" in cache_hit
      and "scrollSelectedChipIntoView()" in cache_hit)
check("attach cache + dung lai deu cuon theo co, khong cuon "
      "moi build",
      build.count("if (scrollSelectedIntoView)") == 3
      and build.count("scrollSelectedChipIntoView()") == 3)
sel_pack = SVC[SVC.index("private fun selectPack"):]
sel_pack = sel_pack[:sel_pack.index("private fun itemsForSelection")]
check("selectParent bat co cuon chip",
      "buildStickerChips(scrollSelectedIntoView = true)"
      in sel_parent)
check("selectPack bat co cuon chip (chip cat nua o mep)",
      "buildStickerChips(scrollSelectedIntoView = true)"
      in sel_pack)
show_pack = SVC[SVC.index("private fun showPack("):]
show_pack = show_pack[:show_pack.index(
    "private fun showMineStickerOptions")]
check("showPack bat co cuon chip (chuyen tab/mo panel)",
      "buildStickerChips(scrollSelectedIntoView = true)"
      in show_pack)
show_stickers = SVC[SVC.index("private fun showStickers()"):]
show_stickers = show_stickers[:show_stickers.index(
    "private fun scheduleWarmOtherTab")]
check("showStickers mo lai panel di qua showPack(currentPack) "
      "nen chip dang chon duoc cuon vao tam nhin",
      "showPack(currentPack)" in show_stickers)
check("chi duong chon/mo/ghim bat co cuon (4 cho), build nen "
      "giu mac dinh tat",
      SVC.count("buildStickerChips(scrollSelectedIntoView = true)")
      == 4,
      str(SVC.count(
          "buildStickerChips(scrollSelectedIntoView = true)")))

# --- Vong 2 ca 2: bo ghim khi dang xem luoi Ghim ---
toggle = SVC[SVC.index("private fun togglePinnedPack"):]
toggle = toggle[:toggle.index("private fun mineGroupOf")]
check("toggle ghim ghi selection truoc + luu cuon luoi truoc "
      "khi doi ghim",
      "val parentBefore = selectedParentId" in toggle
      and "val packBefore = selectedPackId" in toggle
      and "savePackScroll(currentPack)" in toggle
      and toggle.index("savePackScroll(currentPack)")
      < toggle.index("persistPinned(next)"))
check("toggle ghim dung lai chip (ensureSelection fallback "
      "khi Ghim rong) truoc khi submit luoi",
      toggle.index("buildStickerChips(scrollSelectedIntoView = true)")
      < toggle.index("submitSelectionPreservingScroll(currentPack)"))
check("selection khong doi: submit lai luoi giu cuon (bo ghim "
      "1 bo khi con bo ghim khac, bo do roi luoi Ghim)",
      "selectedParentId == parentBefore" in toggle
      and "selectedPackId == packBefore" in toggle
      and "submitSelectionPreservingScroll(currentPack)" in toggle
      and "restorePackScroll(currentPack)" in toggle)
check("selection doi thi luu selection + submit luoi moi ve "
      "dau, khong treo luoi cu duoi chip moi (v6.5 bo ghim bo "
      "cuoi o lai Ghim rong, khong doi selection)",
      "persistSelection()" in toggle
      and "submitSelectedPack()" in toggle
      and toggle.index("submitSelectionPreservingScroll(currentPack)")
      < toggle.index("submitSelectedPack()"))

# --- Vong 2 ca 3: render dung so do that, khong phong dai ---
render = (ROOT / "tests/render_panel_v64.py").read_text()
check("render tab 56 + 4x80,5 trong padding 6+6",
      "tab_w = (W - 12 - 56) / 4" in render
      and "assert tab_w == 80.5" in render)
check("render vung anh fitCenter (o-12)x(o-12): v6.4 "
      "63,6x65dp, canh toi da 63,6",
      "img_w, img_h = cell_w - 12, cell_h - 12" in render
      and "63,6" in render
      and "min(cell_w, cell_h) - 8" not in render)
check("render the nen o card inset 3dp bo 14 + vien keyStroke",
      "(cell_x + 3) * S" in render
      and "radius=14 * S" in render
      and "outline=KEY_STROKE" in render
      and "fill=KEY_BG" in render)

# --- Version, khong dung update.json ---
check("versionCode 51 / versionName 6.5",
      "versionCode = 51" in GRADLE and 'versionName = "6.5"' in GRADLE)
check("update.json chua doi sang 6.5 (OTA parent lam sau Release)",
      UPDATE.get("versionName") != "6.5")

print(f"panel_v64: {passed} passed, {failed} failed")
raise SystemExit(1 if failed else 0)
