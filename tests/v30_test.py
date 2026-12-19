#!/usr/bin/env python3
"""v3.0: GIF tiny-first, 16 theme tương phản, kiểu phím/màu nhấn,
import sticker (magic/zip/caps), pack30 biểu cảm, geometry mine."""
import pathlib, re, sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
KT = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
SETTINGS = (KT / "KeyboardSettings.kt").read_text()
CANVAS = (KT / "KeyboardCanvasView.kt").read_text()
SERVICE = (KT / "StickerKeyboardService.kt").read_text()
MAIN = (KT / "MainActivity.kt").read_text()
MEDIA = (KT / "stickers/MediaMime.kt").read_text()
KLIPY = (KT / "stickers/KlipyClient.kt").read_text()
STORE = (KT / "stickers/StickerStore.kt").read_text()
IMPORTER = (KT / "stickers/StickerImporter.kt").read_text()
GEOM = (KT / "PanelGeometry.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
STRINGS = (ROOT / "app/src/main/res/values/strings.xml").read_text()

passed = failed = 0
def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name)

# --- version ---
check("versionCode 28", "versionCode = 28" in GRADLE)
check("versionName 4.2", 'versionName = "4.2"' in GRADLE)
check("allowlist pack30", 'startsWith("pack30_")' in GRADLE)
check("store pack30", 'startsWith("pack30_")' in STORE)
check("bundled dir v30", "bundled-v30" in STORE)

# --- GIF tiny-first, gửi thẳng ---
check("app khác tinygif first (v3.4 giữ động)",
      'listOf("tinygif", "tinywebp", "gif", "webp")' in MEDIA)
check("WhatsApp tinywebp first (v3.4)",
      'listOf("tinywebp", "tinygif", "webp", "gif")' in MEDIA)
check("prepare returns first animated small (v3.4)",
      "animated && !prepared.needsResize" in KLIPY
      and "return prepared" in KLIPY)
check("no planner multi-download", "StickerSendPlanner.choose" not in KLIPY
      and "isIdeal" not in KLIPY)
check("gif re-encode 240 in service (v3.4)",
      "AnimatedGifResizer.resize(" in SERVICE)
check("resizer file exists (v3.4)",
      (KT / "stickers/AnimatedGifResizer.kt").exists())
check("oversize static first frame",
      "hạ tĩnh khung đầu" in SERVICE and "oversizeStaticFallback = true" in SERVICE)
check("no heavy byte resize trigger",
      "SOFT_MAX_BYTES && maxDim > side" not in SERVICE)

# --- themes: 16 + contrast ---
themes = re.findall(r'ThemeId\.(\w+) -> Palette\((.*?)\)\n', SETTINGS, re.S)
check("16 palettes", len(themes) == 16)
def lum(hexcolor):
    if hexcolor == "Color.WHITE":
        return 1.0
    c = hexcolor.strip('"#')
    if len(c) == 8:
        c = c[2:]
    r, g, b = (int(c[i:i+2], 16) / 255 for i in (0, 2, 4))
    f = lambda x: x / 12.92 if x <= 0.03928 else ((x + 0.055) / 1.055) ** 2.4
    return .2126 * f(r) + .7152 * f(g) + .0722 * f(b)
def cr(a, b):
    x, y = sorted([lum(a), lum(b)], reverse=True)
    return (x + .05) / (y + .05)
for name, body in themes:
    pal = {}
    for m in re.finditer(r'(\w+) = (?:Color\.parseColor\("([#0-9A-Fa-f]+)"\)|(Color\.WHITE))', body):
        pal[m.group(1)] = m.group(2) or m.group(3)
    check(f"{name} keyText/keyBg>=7", cr(pal["keyText"], pal["keyBg"]) >= 7)
    check(f"{name} muted/panel>=4.5", cr(pal["mutedText"], pal["panelBg"]) >= 4.5)
    check(f"{name} hint/keyBg>=4.5", cr(pal["hintText"], pal["keyBg"]) >= 4.5)
    check(f"{name} onAccent/accent>=4.5", cr(pal["onAccent"], pal["accent"]) >= 4.5)
    check(f"{name} accent/panel>=3", cr(pal["accent"], pal["panelBg"]) >= 3)
    check(f"{name} funcText/funcBg>=4.5", cr(pal["funcText"], pal["funcBg"]) >= 4.5)

check("key styles 4", all(x in SETTINGS for x in
      ["ROUNDED", "SQUARE", "PILL", "FLAT"]))
check("canvas uses keyStyle", "snapshot.keyStyle.cornerDp" in CANVAS
      and "snapshot.keyStyle.flat" in CANVAS)
check("accent colors", "enum class AccentColor" in SETTINGS
      and "contrastRatio" in SETTINGS)
check("ime settings all themes",
      "ThemeId.entries.map" in SERVICE and "KEY_KEY_STYLE" in SERVICE
      and "KEY_ACCENT_COLOR" in SERVICE)
check("main theme grid+preview",
      "refreshAppearancePickers" in MAIN and "refreshPreview()" in MAIN)
check("reset includes style/accent",
      "KEY_KEY_STYLE, KEY_ACCENT_COLOR" in SETTINGS)

# --- import ---
check("importer magic png/jpg/gif/webp",
      all(x in IMPORTER for x in ['"png"', '"jpg"', '"gif"', '"webp"',
                                  "GIF8", "RIFF"]))
check("importer zip", "ZipInputStream" in IMPORTER and "isZip" in IMPORTER)
check("importer caps", "MAX_FILE_BYTES = 10L" in IMPORTER
      and "MAX_COUNT = 300" in IMPORTER
      and "MAX_TOTAL_BYTES = 100L" in IMPORTER)
check("importer dedupe sha", "SHA-256" in IMPORTER)
check("imported dir persistent", "stickers/imported" in STORE
      and "GROUP_NAME_FILE" in STORE)
check("group rename/delete", "renameImportedGroup" in STORE
      and "deleteImportedGroup" in STORE)
check("mine includes imported", "getImportedGroups(context)" in STORE
      and "flatMap { it.stickers }" in STORE)
check("delete imported sticker allowed",
      "parent.parentFile == importedRoot" in STORE)
check("main import pickers", MAIN.count("OpenMultipleDocuments") >= 2
      and "runImportZips" in MAIN and "askImportGroupName" in MAIN)
check("main manage groups", "refreshImportGroups" in MAIN
      and "import_delete_confirm" in MAIN)
check("ime mine chips + import chip",
      "buildMineChips" in SERVICE and "mine_import" in SERVICE
      and '"open_import"' in SERVICE)
check("geometry mine chip row", '"bundled", "mine" -> CHIP_ROW_DP' in GEOM)
check("jpeg dims", "jpegDimensions" in
      (KT / "stickers/AnimatedImage.kt").read_text())
check("jpg send convert", 'contentMime == "image/jpeg"' in SERVICE)

# --- v4.0: chip theo tên bộ, không nhãn cảm xúc ---
for label in ["Meowlish AI", "Meme Pepe", "Meme mèo", "LolAnimals",
              "BrokenCats", "Mochi Peach", "Bubu & Dudu",
              "Capybara & Co", "Qubylin"]:
    check(f"pack label {label}", label in STORE)
for label in ["Cười / hài", "Dễ thương", "Yêu thương", "Buồn / khóc"]:
    check(f"no emotion label {label}", label not in STORE)

print(f"v30: {passed} pass / {failed} fail")
sys.exit(1 if failed else 0)
