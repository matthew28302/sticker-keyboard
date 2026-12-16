# -*- coding: utf-8 -*-
"""Test v2.8: panel biểu cảm Gboard + sticker pack 255.

- EmojiCatalog: đủ 10 danh mục theo mẫu Gboard, emoji không trùng
  trong danh mục, gần đây dedupe/trần 48, từ khóa gợi ý sticker +
  truy vấn KLIPY theo biểu cảm khớp tên file pack28_ thật.
- Panel: tab emoji, hàng danh mục, lưới 8 cột, chèn commitText,
  lưu gần đây prefs, gợi ý sticker lọc + KLIPY có/không key báo rõ.
- Pack: manifest 255, assets pack28_ 255, b64 khớp webp, hash
  không trùng, 512x512, có alpha, nhóm meme 163/mochi 24/dudu 24.
"""
import base64
import hashlib
import json
import pathlib
import re
import sys
from collections import Counter

from PIL import Image

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
CATALOG = (BASE / "EmojiCatalog.kt").read_text()
SVC = (BASE / "StickerKeyboardService.kt").read_text()
PANEL = (ROOT / "app/src/main/res/layout/sticker_panel.xml").read_text()
STORE = (BASE / "stickers/StickerStore.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

passed = failed = 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name)


# --- Danh mục trích từ EmojiCatalog.kt ---
cats = re.findall(r'Category\(\s*"(\w+)",\s*"([^"]+)",\s*"([^"]+)"',
                  CATALOG)
check("10 danh mục Gboard đúng thứ tự",
      [c[0] for c in cats] == ["recent", "smileys", "people", "animals",
                               "food", "activities", "travel", "objects",
                               "symbols", "flags"])
check("nhãn gần đây/mặt cười khớp mẫu Gboard",
      cats[0][2] == "Biểu tượng cảm xúc gần đây"
      and cats[1][2] == "Mặt cười và biểu tượng cảm xúc")
# Emoji từng danh mục: chuỗi list(...) trong source
blocks = re.findall(r"list\((.*?)\)\s*,\s*\)", CATALOG, re.S)[1:]
check("9 danh mục có emoji (recent rỗng)", len(blocks) == 9)
total_emoji = 0
for block in blocks:
    text = "".join(re.findall(r'"([^"]*)"', block))
    emojis = list(dict.fromkeys(text.split()))  # mirror distinct()
    total_emoji += len(emojis)
    check(f"danh mục {len(emojis)} emoji không trùng/rỗng",
          len(emojis) >= 40 and len(set(emojis)) == len(emojis))
check(f"tổng emoji mặc định >= 600 ({total_emoji})", total_emoji >= 600)
check("có emoji cốt lõi", all(e in CATALOG for e in
      ["😂", "😭", "😡", "🥰", "🐱", "🍔", "⚽", "🚗", "💡", "❤️", "🇻🇳"]))

# --- Gần đây mirror ---
def add_recent(recent, emoji):
    return ([emoji] + [e for e in recent if e != emoji])[:48]


r = []
for e in ["😂", "😭", "😂", "🥰"]:
    r = add_recent(r, e)
check("gần đây dedupe + mới nhất đầu", r == ["🥰", "😂", "😭"])
check("gần đây trần 48", len(add_recent([str(i) for i in range(60)], "😂")) == 48)
check("catalog list distinct không trùng ô", ".distinct()" in CATALOG)
check("catalog recent logic + prefs key",
      "RECENT_MAX = 48" in CATALOG and "addRecent" in CATALOG
      and "KEY_EMOJI_RECENT" in SVC
      and "emoji_recent" in (BASE / "KeyboardSettings.kt").read_text())

# --- Gợi ý theo biểu cảm ---
manifest = json.loads(
    (ROOT / "sticker-pack-v28/manifest.json").read_text())
names = [m["file"] for m in manifest]
KEYWORDS = {
    "😂": ["cuoi", "he"], "😭": ["khoc", "buon"], "😡": ["gian", "dien"],
    "🥰": ["yeu", "tim", "om"], "😱": ["soc", "omg"], "😴": ["ngu", "met"],
    "🐱": ["meo", "mochi"], "🐶": ["doge", "cheems"], "🎂": ["sinh-nhat"],
}
for emoji, kws in KEYWORDS.items():
    hits = [n for n in names if any(k in n for k in kws)]
    check(f"gợi ý sticker {emoji} có >=3 sticker thật ({len(hits)})",
          len(hits) >= 3)
check("catalog keyword/query theo biểu cảm",
      "stickerKeywords" in CATALOG and "klipyQuery" in CATALOG
      and "matchesSticker" in CATALOG
      and '"laughing funny"' in CATALOG and '"crying sad"' in CATALOG)

# --- Panel wiring ---
for token in ["tab_emoji", "emoji_container", "emoji_category_row",
              "emoji_grid", "emoji_section_title", "emoji_suggest_status",
              "emoji_suggest_grid"]:
    check(f"layout có {token}", token in PANEL)
for token in ["setupEmojiPanel", "buildEmojiCategories",
              "showEmojiCategory", "onEmojiClicked",
              "showEmojiSuggestions", "EmojiCatalog.matchesSticker",
              "EmojiCatalog.klipyQuery", "ic.commitText(emoji, 1)",
              "GridLayoutManager(this@StickerKeyboardService, 8)",
              'showPack("emoji")']:
    check(f"service có {token}", token in SVC)
check("không key KLIPY thì báo rõ, có key thì tìm GIF",
      "Thêm key KLIPY" in SVC and "searchWithStatus(key, query, 12)" in SVC)

# --- Pack 255 ---
check("manifest 255", len(manifest) == 255)
groups = Counter(m["group"] for m in manifest)
check("nhóm meme163/mochi24/dudu24/cũ44",
      groups["meme"] == 163 and groups["mochi"] == 24
      and groups["dudu"] == 24
      and sum(v for k, v in groups.items()
              if k not in ("meme", "mochi", "dudu")) == 44)
check("mọi file pack28_ + nguồn + biểu cảm",
      all(m["file"].startswith("pack28_") and m["source"]
          and m["emotions"] for m in manifest))
check("hash không trùng", len({m["sha256"] for m in manifest}) == 255)
assets = sorted((ROOT / "app/src/main/assets/stickers-b64")
                .glob("*.webp.b64"))
check("assets 255 pack28_", len(assets) == 255
      and all(a.name.startswith("pack28_") for a in assets))
bad = 0
for m in manifest:
    webp = (ROOT / "sticker-pack-v28/webp" / m["file"]).read_bytes()
    b64 = (ROOT / "app/src/main/assets/stickers-b64"
           / (m["file"] + ".b64")).read_text()
    if base64.b64decode(b64) != webp:
        bad += 1
    if hashlib.sha256(webp).hexdigest() != m["sha256"]:
        bad += 1
    im = Image.open(ROOT / "sticker-pack-v28/webp" / m["file"])
    if im.size != (512, 512) or im.mode != "RGBA":
        bad += 1
    elif im.split()[3].getextrema()[0] >= 250:
        bad += 1  # phải có pixel trong suốt
check("b64/hash/512/RGBA/alpha khớp hết", bad == 0)
check("allowlist pack28_ build+store, bundled-v28, version 14/2.8",
      'startsWith("pack28_")' in GRADLE
      and 'startsWith("pack28_")' in STORE
      and "bundled-v28" in STORE
      and "versionCode = 14" in GRADLE
      and 'versionName = "2.8"' in GRADLE)
check("contact sheet v28 tồn tại",
      (ROOT / "sticker-pack-v28/contact-sheet-v28.png").exists())

print(f"\nemoji_panel_v28_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
