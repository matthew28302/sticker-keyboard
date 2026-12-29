# -*- coding: utf-8 -*-
"""Test v6.5: Ghim dau hang chip + bo nut Xoa het
(user: "ghim k con o dau, roi loi ra nut xoa het? chi vay ni").

- Chip Ghim DUNG DAU TIEN hang chip mot cap phang (truoc
  Gan day), LUON hien ke ca chua ghim bo nao; an chip Ghim
  rong o lai Ghim voi trang thai rong ro (huong dan nhan
  giu chip bo de ghim), khong bi fallback da sang nhom khac.
  Mo panel lan dau (chua co lua chon nho) van vao muc dau
  tien CO bo, khong roi vao luoi Ghim/Gan day rong.
- Bo han chip/nut "Xoa het" khoi panel sticker o moi
  trang thai (Gan day/Ghim/nhom/bo/Cua toi): khong con
  __recent_clear__, clearRecentStickers, chuoi
  sticker_recent_clear*; signature hang chip khong con
  rclear. Nhan giu sticker xem truoc + nhan giu chip bo
  ghim/bo ghim giu nguyen.
- Giu bo cuc gon v6.4: luoi 5 cot o 390dp, mot cap chip,
  an nhom ra sticker ngay, khong tim kiem local, cham
  gui ngay.
- Version 53/6.7, update.json khong dung (OTA parent lam).
"""
import json
import pathlib
import re

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
SVC = (BASE / "StickerKeyboardService.kt").read_text()
GROUPS = (BASE / "stickers/StickerGroups.kt").read_text()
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


# --- Ghim dau tien, luon hien ---
parents = re.findall(r'Parent\("(\w+)",', GROUPS)
check("thu tu chip: Ghim, Gan day, Meo, Cho, Meme, Cute, Thu, AI",
      parents == ["pinned", "recent", "cat", "dog", "meme",
                  "cute", "animal", "ai"], str(parents))
labels = re.findall(r'Parent\("[^"]+", "([^"]+)",', GROUPS)
check("nhan chip dau tien la Ghim, thu hai Gan day",
      labels[:2] == ["Ghim", "Gần đây"], str(labels))
check("PINNED_PARENT_ID const + inParent dung const",
      'const val PINNED_PARENT_ID = "pinned"' in GROUPS
      and "PINNED_PARENT_ID ->" in GROUPS)
present = SVC[SVC.index("private fun parentsPresent"):]
present = present[:present.index("private fun selectedPack")]
check("parentsPresent: Ghim + Gan day luon hien ke ca rong, "
      "chu de chi khi co bo",
      "it.id == StickerGroups.PINNED_PARENT_ID ||" in present
      and "it.id == StickerGroups.RECENT_PARENT_ID ||" in present
      and "childrenOf(it.id).isNotEmpty()" in present)
build = SVC[SVC.index("private fun buildStickerChips("):]
build = build[:build.index("private fun isChipSelected")]
check("hang chip phang: nhom (Ghim dau) truoc, tung bo sau, "
      "+ Tai them cuoi; Cua toi + Nhap sticker cuoi",
      build.index("for (parent in parents)")
      < build.index("for (pack in packs)",
                    build.index("for (parent in parents)"))
      < build.index('"__packs__"')
      and '"__import__"' in build)

# --- Ghim rong: o lai + trang thai ro; mac dinh khong roi rong ---
ensure = SVC[SVC.index("private fun ensureSelection"):]
ensure = ensure[:ensure.index("private fun persistSelection")]
check("ensureSelection: Ghim rong chu y chon thi o lai Ghim "
      "(khong fallback da sang Meo)",
      "StickerGroups.PINNED_PARENT_ID &&" in ensure
      and "selectedPackId == null" in ensure)
check("fallback mac dinh: muc dau tien CO bo (khong roi luoi "
      "Ghim/Gan day rong khi mo panel lan dau)",
      "it.id != StickerGroups.RECENT_PARENT_ID &&" in ensure
      and "childrenOf(it.id).isNotEmpty()" in ensure)
check("trang thai Ghim rong ro + huong dan nhan giu chip bo",
      "sticker_pinned_empty" in SVC
      and "sticker_pinned_empty" in STRINGS
      and "Nhấn giữ chip tên bộ" in STRINGS)
check("ca hai duong submit deu hien trang thai rong Ghim/Gan day",
      SVC.count("selectionEmptyMessage(items)") == 2
      and "isPinnedSelected() -> R.string.sticker_pinned_empty" in SVC
      and "isRecentSelected() -> R.string.sticker_recent_empty" in SVC)

# --- Bo han Xoa het moi trang thai ---
for gone in ("__recent_clear__", "clearRecentStickers",
             "sticker_recent_clear", "rclear"):
    check(f"khong con {gone} trong service/strings",
          gone not in SVC and gone not in STRINGS)
check("khong con chu Xoa het tren panel sticker (strings)",
      ">Xóa hết<" not in STRINGS)
check("nhan giu chip bo van ghim/bo ghim (xoa tung ghim qua do)",
      "onLongClick = { togglePinnedPack(pack) }" in build)
check("nhan giu sticker xem truoc giu nguyen",
      "showStickerPreview(item)" in SVC)

# --- Giu bo cuc v6.4 ---
geo = (BASE / "PanelGeometry.kt").read_text()
check("luoi 5 cot gon v6.4 giu nguyen (target cot 78, panel +0)",
      "STICKER_TARGET_COL_DP = 78" in geo
      and "PANEL_EXTRA_DP = 0" in geo
      and "CHIP_ROW_DP = 48" in geo)
check("an nhom ra luoi gop ngay, khong tim kiem local",
      "selectParent(parent.id)" in build
      and "fun runLocalPackSearch" not in SVC
      and "addSearchChip" not in SVC)
check("cham sticker gui ngay", "onStickerFileClicked(item)" in SVC)
check("cuon chip dang chon vao tam nhin giu nguyen",
      SVC.count("buildStickerChips(scrollSelectedIntoView = true)")
      == 4)

# --- Render v6.5 ---
render = (ROOT / "tests/render_panel_v65.py").read_text()
check("render: Ghim dau, Gan day sau, khong Xoa het o panel sau",
      'after[0][0] == "Ghim"' in render
      and 'all(c[0] != "Xóa hết" for c in after)' in render
      and "meowlish-keyboard-v65-panel.png" in render)

# --- Version, khong dung update.json ---
check("versionCode 54 / versionName 6.8",
      "versionCode = 54" in GRADLE
      and 'versionName = "6.8"' in GRADLE)
check("update.json chua doi sang 6.8 (OTA parent lam sau Release)",
      UPDATE.get("versionName") != "6.8"
      and 0 < UPDATE["versionCode"] <= 53)

print(f"panel_v65: {passed} passed, {failed} failed")
raise SystemExit(1 if failed else 0)
