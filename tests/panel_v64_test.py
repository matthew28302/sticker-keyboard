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
build = SVC[SVC.index("private fun buildStickerChips()"):]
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
check("Xoa het Gan day ngay trong hang phang",
      '"__recent_clear__"' in build)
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

# --- Version, khong dung update.json ---
check("versionCode 50 / versionName 6.4",
      "versionCode = 50" in GRADLE and 'versionName = "6.4"' in GRADLE)
check("update.json chua doi sang 6.4 (OTA parent lam sau Release)",
      UPDATE.get("versionName") != "6.4")

print(f"panel_v64: {passed} passed, {failed} failed")
raise SystemExit(1 if failed else 0)
