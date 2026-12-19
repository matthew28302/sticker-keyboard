# -*- coding: utf-8 -*-
"""
Test v4.5: gộp Peach Goma vào Mochi Peach + import thủ công
chỉ ở Của tôi + nhóm Gần đây đầu panel + chip gọn bớt rối.

User 19/12/2026 (ảnh panel): "gom sao mà peach goma với
mochi peach k gộp, 2 cái cùng 1 nhân vật mà. r số lượng tab
sticker 1 đống. tùm lum luôn. trứng bắc thảo xanh nhớ là
import thủ công mà ta, v mà có ở cả bên tab có sẵn. nói
chung là cảm giác nó nhiều dữ quá. với cho thêm 1 tab là
sticker dùng gần đây"

Hai tầng kiểm:
1. Harness Kotlin THẬT (StickerGroupsV45Harness): biến thể
   Peach Goma/Mochi gộp một, Milk & Mocha riêng, Mofusand
   1+2 gộp, cùng loài khác series không gộp, tách nguồn
   import/Của tôi, ghim chuyển bộ gộp, tìm theo phạm vi,
   chip tên ngắn không số/badge, Gần đây thứ tự/dedupe/
   trần/restart/rỗng/prune, dedupe giữ nguyên.
2. Dữ liệu thật: Mochi đóng gói 24 + import 86 + Peach Goma
   import 138 = bộ gộp 248, trùng hệt/gần 0; Mofusand tải
   thêm 46+49=95; đóng gói 1.010 giữ nguyên; source panel/
   tìm/ghi Gần đây khi gửi; hàng cha + tìm vừa 390dp;
   version 31/4.5, update.json giữ v4.4 đầy đủ SHA; render
   panel v45; manifest v45 loại update.json.

Chạy: python3 tests/sticker_groups_v45_test.py
"""
import hashlib
import io
import json
import os
import pathlib
import re
import shutil
import subprocess
import tempfile
import zipfile

import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = pathlib.Path(__file__).resolve().parent.parent
YF = pathlib.Path.home() / "workspace/your_files"
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
SERVICE = (BASE / "StickerKeyboardService.kt").read_text()
GROUPS = (BASE / "stickers/StickerGroups.kt").read_text()
RECENT = (BASE / "stickers/RecentStickers.kt").read_text()
SETTINGS = (BASE / "KeyboardSettings.kt").read_text()
STRINGS = (ROOT / "app/src/main/res/values/strings.xml").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
UPDATE = json.loads((ROOT / "update.json").read_text())

passed = failed = skipped = 0


def check(name, cond, detail=""):
    global passed, failed
    if cond:
        passed += 1
        print("PASS", name)
    else:
        failed += 1
        print("FAIL", name, detail)


def skip(name, why):
    global skipped
    skipped += 1
    print("SKIP", name, why)


# ---------- Version / OTA ----------
check("version 31/4.5",
      "versionCode = 31" in GRADLE
      and 'versionName = "4.5"' in GRADLE)
check("update.json giu v4.4 day du SHA/size, khong sua",
      UPDATE["versionCode"] == 30
      and UPDATE["versionName"] == "4.4"
      and UPDATE["sha256"] ==
      "0a6ef9854207dd313db4993f6f9af40ea1e195c32dc587b17e4dc27775c2831a"
      and UPDATE["sizeBytes"] == 89654088)

# ---------- Dữ liệu thật bộ gộp ----------
assets = sorted(
    p.name for p in
    (ROOT / "app/src/main/assets/stickers-b64").iterdir())
check("dong goi giu 1010 sticker", len(assets) == 1010,
      f"assets={len(assets)}")


def fingerprint(data):
    im = Image.open(io.BytesIO(data))
    im.seek(0)
    return np.asarray(
        im.convert("RGBA").resize((16, 16), Image.LANCZOS),
        dtype=np.float32)


def dedupe_count(items):
    seen_sha = set()
    kept_fp = []
    exact = near = 0
    for data in items:
        sha = hashlib.sha256(data).hexdigest()
        if sha in seen_sha:
            exact += 1
            continue
        seen_sha.add(sha)
        fp = fingerprint(data)
        if any(float(np.abs(fp - o).mean()) < 2.0
               for o in kept_fp):
            near += 1
            continue
        kept_fp.append(fp)
    return len(kept_fp), exact, near


def zip_bytes(name):
    with zipfile.ZipFile(YF / name) as z:
        return [z.read(i.filename) for i in z.infolist()
                if not i.is_dir()]


bundled_mochi = [p.read_bytes() for p in sorted(
    (ROOT / "sticker-pack-v30/webp").glob("*mochi-mochi*"))]
import_mochi = zip_bytes(
    "meowlish-sticker-import-mochi-peach-them-tinh-dong.zip")
peach_goma = zip_bytes("meowlish-sticker-import-peach-goma.zip")
kept, exact, near = dedupe_count(
    bundled_mochi + import_mochi + peach_goma)
print(f"INFO Mochi Peach gop: dong goi {len(bundled_mochi)} + "
      f"import {len(import_mochi)} + Peach Goma "
      f"{len(peach_goma)} -> hien {kept}, trung het {exact}, "
      f"gan trung {near}")
check("Mochi Peach+Peach Goma mot bo 110+138=248 khong trung",
      len(bundled_mochi) == 24 and len(import_mochi) == 86
      and len(peach_goma) == 138 and kept == 248
      and exact == 0 and near == 0)

catalog = json.loads(
    (ROOT / "sticker-packs/catalog.json").read_text())
counts = {p["id"]: p["count"] for p in catalog["packs"]}
print(f"INFO Mofusand tai them: {counts.get('mofusand')} + "
      f"{counts.get('mofusand-2')} = "
      f"{counts.get('mofusand', 0) + counts.get('mofusand-2', 0)}")
check("Mofusand 1+2 tai them 46+49=95 mot bo",
      counts.get("mofusand") == 46
      and counts.get("mofusand-2") == 49)

# ---------- Source: gộp alias / tách nguồn ----------
check("peach goma moi bien the gop Mochi, milk mocha rieng",
      "isPeachGoma" in GROUPS
      and '"peachgoma" in flat' in GROUPS
      and '"gomapeach" in flat' in GROUPS
      and "merged:milk-mocha" in GROUPS
      and "merged:mofusand" in GROUPS
      and "merged:pusheen" in GROUPS)
check("hang cha Gan day dau, khong chip Cua trong Sticker",
      GROUPS.index('Parent("recent"')
      < GROUPS.index('Parent("pinned"')
      < GROUPS.index('Parent("cat"')
      and 'Parent("mine"' not in GROUPS
      and GROUPS.count('Parent("') == 8)
check("tach nguon isAvailable/isMineOnly/inParent",
      "fun isAvailable" in GROUPS
      and "fun isMineOnly" in GROUPS
      and "RECENT_PARENT_ID -> false" in GROUPS
      and "isAvailable(sources) && packId in pinned" in GROUPS
      and "MINE_PARENT_ID -> isMineOnly(sources)" in GROUPS)
check("panel childrenOf dung inParent tach nguon",
      "StickerGroups.inParent(" in SERVICE
      and "pack.sources" in SERVICE)
check("tim theo pham vi tab, bao ro tab kia",
      "val inMineTab" in SERVICE
      and "StickerGroups.isMineOnly(pack.sources)" in SERVICE
      and "StickerGroups.isAvailable(pack.sources)" in SERVICE
      and "sticker_search_no_result_mine" in SERVICE
      and "sticker_search_no_result_mine" in STRINGS)
check("chip con ten ngan khong so/badge",
      "StickerGroups.chipLabel(" in SERVICE
      and "·${pack.items.size}" not in SERVICE
      and '" ⬇"' not in SERVICE and '" 📥"' not in SERVICE
      and "fun chipLabel" in GROUPS
      and "fun shortLabel" in GROUPS)
check("chip hanh dong khong chen hang cha",
      SERVICE.index("ChipLevel.PARENT -> {")
      < SERVICE.index("for (parent in parentsPresent())")
      and "__packs__" not in SERVICE[
          SERVICE.index("ChipLevel.PARENT -> {"):
          SERVICE.index("ChipLevel.CHILD -> {")])

# ---------- Source: Gần đây ----------
check("RecentStickers tran 60 encode/decode/prune",
      "MAX_RECENT = 60" in RECENT
      and "fun add(" in RECENT and "fun prune(" in RECENT
      and "fun encode(" in RECENT and "fun decode(" in RECENT)
check("khoa prefs Gan day khong reset cung settings",
      'KEY_STICKER_RECENT = "sticker_recent_v45"' in SETTINGS
      and "KEY_STICKER_RECENT" not in SETTINGS.split(
          "RESETTABLE_KEYS")[1].split(")")[0])
check("ghi Gan day khi gui file/KLIPY thanh cong",
      "recordRecentSticker(it)" in SERVICE
      and "commitSendPlan(plan, item.file)" in SERVICE
      and "commitSendPlan(plan, prepared.file)" in SERVICE
      and "recentSourceFile" in SERVICE)
check("Gan day rong trang thai ro + xoa het",
      "sticker_recent_empty" in SERVICE
      and "sticker_recent_empty" in STRINGS
      and "clearRecentStickers" in SERVICE
      and "sticker_recent_clear" in STRINGS)
check("luoi Gan day file con ton tai, ban catalog dedupe",
      "recentItems()" in SERVICE
      and "RecentStickers.prune(recentPaths())" in SERVICE
      and "catalogByPath" in SERVICE)

# ---------- Hàng cha vừa 390dp ----------
_font = ImageFont.truetype(
    "/usr/share/fonts/truetype/noto/NotoSans-Regular.ttf", 12)


def _chip_w(label):
    text = label.replace("🔍", "").replace("📌", "").strip()
    emoji = 16 + (3 if text else 0) if "🔍" in label else 0
    pin = 18 if "📌" in label else 0
    draw = ImageDraw.Draw(Image.new("RGB", (8, 8)))
    return draw.textlength(text, font=_font) + emoji + pin + 14


_parent_labels = re.findall(r'Parent\("[^"]+", "([^"]+)",', GROUPS)
_search_label = re.search(
    r'sticker_search_pack_chip">([^<]+)<', STRINGS).group(1)
_parent_row_w = _chip_w(_search_label) + sum(
    _chip_w(x) for x in _parent_labels)
print(f"INFO hang cha+tim uoc luong {_parent_row_w:.0f}dp/390 "
      f"labels={[_search_label] + _parent_labels}")
check("hang cha Gan day..AI + tim vua 390dp khong luot",
      _parent_labels == ["Gần đây", "Ghim", "Mèo", "Chó",
                         "Meme", "Cute", "Thú", "AI"]
      and _parent_row_w <= 390,
      f"width={_parent_row_w:.0f} labels={_parent_labels}")
_child_labels = ["‹ Mèo", "🔍", "Meme mèo", "BrokenCats",
                 "LoveKittens"]
_child_w = sum(_chip_w(x) for x in _child_labels)
print(f"INFO hang con Meo 3 bo dau {_child_w:.0f}dp/390")
check("hang con thay it nhat 3 bo dau trong 390dp",
      _child_w <= 390, f"width={_child_w:.0f}")

# Vòng tester: 2a/2b/3/5.
check("2a tim tai them chua tai goi y + Tai them",
      "downloadableSearchHints" in GROUPS
      and "StickerPackCatalog.PACKS" in SERVICE
      and "localSearchDownloadHints" in SERVICE
      and "sticker_search_downloadable" in SERVICE
      and "sticker_search_downloadable" in STRINGS
      and "+ Tải thêm ở cuối hàng bộ" in STRINGS)
check("2b bo co san fallback Cute khong mo coi mine",
      "fun topicParentOf" in GROUPS
      and "StickerGroups.topicParentOf(" in SERVICE
      and 'return if (parent == MINE_PARENT_ID' in GROUPS)
check("3 gan day canonical klipy + map dedupe loai->giu",
      "fun canonicalKey" in RECENT
      and "fun canonicalize" in RECENT
      and "mergedInto" in (BASE / "stickers/StickerDedupe.kt").read_text()
      and "resolveDedupeKept" in SERVICE
      and "dedupeMergedInto = result.mergedInto" in SERVICE
      and "pruneRecentPaths()" in SERVICE)
check("5 selection rieng tung tab + migrate khoa cu",
      "KEY_STICKER_PARENT_BUNDLED" in SETTINGS
      and "KEY_STICKER_PACK_MINE" in SETTINGS
      and "loadTabSelections" in SERVICE
      and "rememberTabSelection" in SERVICE
      and "restoreTabSelection(packId)" in SERVICE
      and "legacyParent == StickerGroups.MINE_PARENT_ID"
      in SERVICE)

# Render panel mock v45.
for name in ["panel-v45-parent.png", "panel-v45-cat.png",
             "panel-v45-recent.png", "panel-v45-cute.png",
             "panel-v45-mine.png"]:
    path = ROOT / name
    if path.is_file():
        with Image.open(path) as im:
            check(f"render {name} 390px",
                  im.width == 390 and im.height >= 272,
                  f"size={im.size}")
    else:
        check(f"render {name} 390px", False, "thieu file")

# Manifest v45 (sinh bởi make_manifest_v45.py ngoài source).
manifest_py = ROOT / "make_manifest_v45.py"
if manifest_py.is_file():
    script = manifest_py.read_text()
    check("manifest v45 loai update.json/workflow/binary",
          '"update.json" in FILES' in script
          and '".github/"' in script
          and "1_950_000" in script)
else:
    check("manifest v45 loai update.json/workflow/binary",
          False, "thieu make_manifest_v45.py")

# ---------- Harness Kotlin thật ----------
TOOLS = pathlib.Path("/tmp/maker-tools")
ANDROID_BUILD = pathlib.Path.home() / "workspace/.android-build"


def find_tool(env, *candidates):
    if os.environ.get(env):
        candidates = (os.environ[env],) + candidates
    for c in candidates:
        if c and pathlib.Path(c).exists():
            return str(c)
    return None


JAVA = find_tool(
    "MAKER_JAVA", shutil.which("java"),
    ANDROID_BUILD / "jdk17/bin/java",
    next((str(p) for p in TOOLS.glob("jdk*/bin/java")), None))
KOTLINC_JAR = find_tool(
    "MAKER_KOTLINC_JAR", TOOLS / "kotlin-embeddable.jar",
    next((str(p) for p in (ANDROID_BUILD / "gradle-8.7/lib")
          .glob("kotlin-compiler-embeddable-*.jar")), None))
STDLIB_JAR = find_tool(
    "MAKER_STDLIB_JAR", TOOLS / "kotlin-stdlib.jar",
    next((str(p) for p in (ANDROID_BUILD / "gradle-8.7/lib")
          .glob("kotlin-stdlib-*.jar")), None))
TROVE_JAR = find_tool(
    "MAKER_TROVE_JAR", TOOLS / "trove4j.jar",
    next((str(p) for p in (ANDROID_BUILD / "gradle-8.7/lib")
          .glob("trove*.jar")), None))
ANNOTATIONS_JAR = find_tool(
    "MAKER_ANNOTATIONS_JAR", TOOLS / "annotations.jar",
    next((str(p) for p in (ANDROID_BUILD / "gradle-8.7/lib")
          .glob("annotations-*.jar")), None))


def run_harness():
    if not (JAVA and KOTLINC_JAR and STDLIB_JAR):
        skip("harness Kotlin that", "thieu JDK/kotlinc embeddable")
        return
    workdir = pathlib.Path(tempfile.mkdtemp(prefix="groups-v45-"))
    jar = workdir / "harness.jar"
    sources = [
        BASE / "stickers/StickerGroups.kt",
        BASE / "stickers/StickerDedupe.kt",
        BASE / "stickers/RecentStickers.kt",
        ROOT / "tests/kotlin/StickerGroupsV45Harness.kt",
    ]
    compile_cmd = [
        JAVA, "-cp",
        ":".join(x for x in (KOTLINC_JAR, STDLIB_JAR, TROVE_JAR,
                             ANNOTATIONS_JAR) if x),
        "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
        "-cp", STDLIB_JAR, "-d", str(jar),
    ] + [str(s) for s in sources]
    r = subprocess.run(compile_cmd, capture_output=True, text=True)
    check("bien dich StickerGroups+Recent+harness that",
          r.returncode == 0, (r.stdout + r.stderr)[-1500:])
    if r.returncode != 0:
        return
    r = subprocess.run(
        [JAVA, "-Djava.awt.headless=true", "-cp",
         f"{jar}:{STDLIB_JAR}", "StickerGroupsV45HarnessKt"],
        capture_output=True, text=True)
    print(r.stdout, end="")
    if r.stderr.strip():
        print(r.stderr[-1200:])
    harness_pass = r.stdout.count("\nPASS ") + (
        1 if r.stdout.startswith("PASS ") else 0)
    harness_fail = r.stdout.count("\nFAIL ") + (
        1 if r.stdout.startswith("FAIL ") else 0)
    check(f"harness v45 ({harness_pass} ca dat)",
          r.returncode == 0 and harness_fail == 0
          and harness_pass >= 35,
          f"rc={r.returncode} fail={harness_fail}")


run_harness()

print(f"\n{passed} pass, {failed} fail, {skipped} skip")
raise SystemExit(1 if failed else 0)
