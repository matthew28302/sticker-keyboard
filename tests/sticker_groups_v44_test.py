# -*- coding: utf-8 -*-
"""
Test v4.4: gom nhóm sticker cha/con + Bubu/Mochi gộp một +
sticker AI đóng gói mặc định + dedupe toàn bộ nguồn + tìm bộ
không dấu + panel gọn drill-down.

User 19/12/2026: "gom nhóm các sticker cũ trong app và
sticker import tay lại. cho dễ tìm, chứ add nhiều quá. mỗi
cái 1 mục, lướt quá trời luôn" + "bubududu gom chung lại" +
bổ sung: AI đóng gói mặc định, Mochi Peach gộp một, dedupe
hash + gần trùng ngưỡng chặt, panel gọn như Gboard.

Hai tầng kiểm:
1. Harness Kotlin THẬT (StickerGroupsV44Harness): bảng phân
   loại 30 bộ đóng gói + 15 bộ tải thêm + tên import đa dạng,
   Bubu/Mochi/AI gộp một + ghim cũ chuyển, tìm không dấu,
   dedupe trùng hệt/gần trùng/GIF/khác hình giữ cả hai.
2. Dữ liệu thật: 1.010 sticker đóng gói (807 + 203 AI), đếm
   từng bộ, Bubu/Mochi đóng gói + import thật gộp 110/bộ
   không trùng, AI import PNG vs AI đóng gói WebP gần trùng
   MAE16 < 2 toàn bộ 203 (dedupe không hiện đôi), cặp khác
   hình gần nhất MAE16 >= 4,8 (ngưỡng chặt không mất duy
   nhất), source panel/search/ghim/dedupe cache, version
   30/4.4, update.json giữ v4.3 đầy đủ SHA, render panel.

Chạy: python3 tests/sticker_groups_v44_test.py
"""
import hashlib
import io
import json
import os
import pathlib
import shutil
import subprocess
import tempfile
import zipfile
from collections import Counter

import numpy as np
from PIL import Image

ROOT = pathlib.Path(__file__).resolve().parent.parent
YF = pathlib.Path.home() / "workspace/your_files"
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
SERVICE = (BASE / "StickerKeyboardService.kt").read_text()
STORE = (BASE / "stickers/StickerStore.kt").read_text()
GROUPS = (BASE / "stickers/StickerGroups.kt").read_text()
DEDUPE = (BASE / "stickers/StickerDedupe.kt").read_text()
ANIMATED = (BASE / "stickers/AnimatedImage.kt").read_text()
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


# ---------- Đóng gói: 807 + 203 AI = 1.010 ----------
assets = sorted(
    p.name for p in
    (ROOT / "app/src/main/assets/stickers-b64").iterdir())
asset_names = [n.removesuffix(".b64") for n in assets]
manifest = json.loads(
    (ROOT / "sticker-pack-v30/manifest.json").read_text())
check("dong goi 1010 (807 cu + 203 AI)",
      len(assets) == 1010 and len(manifest) == 1010,
      f"assets={len(assets)} manifest={len(manifest)}")
check("manifest nguon khop asset",
      sorted(e["file"] for e in manifest) == sorted(asset_names))


def pack_of(file_name):
    """Mirror StickerStore.bundledPackOf v4.4."""
    if not file_name.startswith("pack30_"):
        return ""
    rest = file_name[len("pack30_"):].split("_", 1)[-1]
    if rest.startswith(("basicdogmeme-", "boysclub-")):
        return ""
    rules = [
        (("aicapybara-",), "ai-capybara-chill"),
        (("aishibacorgi-",), "ai-shiba-corgi"),
        (("aimeovanphong-",), "ai-meo-van-phong"),
        (("aidongvat-",), "ai-dong-vat"),
        (("aidaiduong-",), "ai-dai-duong"),
        (("ai-", "dilam-", "nguoiyeu-", "chu-", "genz-",
          "dongvat-", "hoatdong-", "anuong-", "chucmung-"),
         "meowlish-ai"),
        (("meme-pepe-",), "meme-pepe"),
        (("meme-meo-",), "meme-meo"),
        (("meme-apu-",), "meme-apu"),
        (("meme-wojak", "meme-soyjak"), "meme-wojak"),
        (("meme-doge-", "meme-cheems-", "meme-cho-"), "meme-doge"),
        (("meme-",), "meme-khac"),
        (("lolanimals-",), "lolanimals"),
        (("raccoonreactions-",), "raccoonreactions"),
        (("brokencats-",), "brokencats"),
        (("lovekittens-",), "lovekittens"),
        (("gatinhuus-",), "gatinhuus"),
        (("miawwmiawwalsvaiyain_by_fstikbot-",), "miaww"),
        (("capybaraandco-",), "capybaraandco"),
        (("sillygoofyhamster-",), "sillygoofyhamster"),
        (("eggyolk-",), "eggyolk"),
        (("pepetopanim-",), "pepetopanim"),
        (("mochi-mochi-",), "mochi"),
        (("dudu-dudu-",), "bubu-dudu"),
        (("hamsterstg-",), "hamsterstg"),
        (("memeswithcats-",), "memeswithcats"),
        (("dogethedog-",), "dogethedog"),
        (("goose_honk-",), "goose-honk"),
        (("cats_memes_tiktok-",), "cats-memes-tiktok"),
        (("qubylin-",), "qubylin"),
    ]
    for prefixes, pack in rules:
        if rest.startswith(prefixes):
            return pack
    return "khac"


counts = Counter(pack_of(n) for n in asset_names)
expected = {
    "meowlish-ai": 108, "ai-capybara-chill": 25,
    "ai-shiba-corgi": 25, "ai-meo-van-phong": 25,
    "ai-dong-vat": 64, "ai-dai-duong": 64,
    "meme-pepe": 68, "meme-meo": 40, "meme-apu": 18,
    "meme-wojak": 7, "meme-doge": 7, "meme-khac": 3,
    "lolanimals": 54, "raccoonreactions": 51,
    "brokencats": 48, "lovekittens": 47, "gatinhuus": 46,
    "miaww": 46, "capybaraandco": 44,
    "sillygoofyhamster": 36, "eggyolk": 30,
    "pepetopanim": 27, "mochi": 24, "bubu-dudu": 24,
    "hamsterstg": 20, "memeswithcats": 18,
    "dogethedog": 15, "goose-honk": 9,
    "cats-memes-tiktok": 9, "qubylin": 8,
}
check("30 bo dong goi dem tung bo (25 cu + 5 AI)",
      dict(counts) == expected,
      f"counts={dict(sorted(counts.items()))}")
check("tong dong goi 1010, 0 lac bo",
      sum(counts.values()) == 1010
      and counts.get("khac", 0) == 0 and counts.get("", 0) == 0)
ai_manifest = json.loads(
    (ROOT / "sticker-pack-v44/ai-bundled-manifest.json")
    .read_text())
check("manifest AI v44: 5 bo, +203, tong 1010",
      ai_manifest["added"] == 203
      and ai_manifest["bundled_total"] == 1010
      and [p["count"] for p in ai_manifest["packs"]] ==
      [25, 25, 25, 64, 64])

catalog = json.loads(
    (ROOT / "sticker-packs/catalog.json").read_text())
check("15 bo tai them 779 sticker",
      len(catalog["packs"]) == 15
      and sum(p["count"] for p in catalog["packs"]) == 779)

# ---------- Dedupe dữ liệu thật Bubu/Mochi/AI ----------
def fingerprint(data):
    im = Image.open(io.BytesIO(data))
    im.seek(0)
    return np.asarray(
        im.convert("RGBA").resize((16, 16), Image.LANCZOS),
        dtype=np.float32)


def mae(a, b):
    return float(np.abs(a - b).mean())


def dedupe_count(items):
    """Mirror StickerDedupe: SHA hệt + MAE16 < 2, giữ thứ tự."""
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
        if any(mae(fp, other) < 2.0 for other in kept_fp):
            near += 1
            continue
        kept_fp.append(fp)
    return len(kept_fp), exact, near


def bundled_bytes(substr):
    return [p.read_bytes() for p in sorted(
        (ROOT / "sticker-pack-v30/webp").glob(f"*{substr}*"))]


def zip_bytes(name):
    with zipfile.ZipFile(YF / name) as z:
        return [z.read(i.filename) for i in z.infolist()
                if not i.is_dir()]


for label, substr, zip_name in [
    ("Bubu", "dudu-dudu",
     "meowlish-sticker-import-bubu-dudu-them-tinh-dong.zip"),
    ("Mochi", "mochi-mochi",
     "meowlish-sticker-import-mochi-peach-them-tinh-dong.zip"),
]:
    bundled = bundled_bytes(substr)
    imported = zip_bytes(zip_name)
    kept, exact, near = dedupe_count(bundled + imported)
    print(f"INFO {label}: dong goi {len(bundled)} + import "
          f"{len(imported)} -> hien {kept}, trung het {exact}, "
          f"gan trung {near}")
    check(f"{label} gop mot 24+86=110 khong trung",
          len(bundled) == 24 and len(imported) == 86
          and kept == 110 and exact == 0 and near == 0)

# Cặp khác hình gần nhất trong Bubu đóng gói phải giữ cả hai.
bubu_fps = [fingerprint(d) for d in bundled_bytes("dudu-dudu")]
closest = min(
    mae(bubu_fps[i], bubu_fps[j])
    for i in range(len(bubu_fps))
    for j in range(i + 1, len(bubu_fps)))
print(f"INFO cap khac hinh gan nhat Bubu MAE16={closest:.2f}")
check("nguong chat MAE<2 khong gop cap khac hinh gan nhat",
      closest >= 4.8, f"closest={closest:.2f}")

# AI import PNG vs AI đóng gói WebP: gần trùng toàn bộ 203,
# dedupe hiển thị không hiện đôi nếu user đã import tay.
ai_pairs = [
    ("meowlish-sticker-import-ai-capybara-chill.zip",
     "aicapybara-"),
    ("meowlish-sticker-import-ai-shiba-corgi-meme.zip",
     "aishibacorgi-"),
    ("meowlish-sticker-import-ai-meo-van-phong-luoi.zip",
     "aimeovanphong-"),
    ("meowlish-sticker-import-dong-vat-bieu-cam-v31.zip",
     "aidongvat-"),
    ("meowlish-sticker-import-dai-duong-bieu-cam-v32.zip",
     "aidaiduong-"),
]
ai_before = ai_after = ai_exact = ai_near = 0
for zip_name, substr in ai_pairs:
    imported = zip_bytes(zip_name)
    bundled = bundled_bytes(substr)
    kept, exact, near = dedupe_count(bundled + imported)
    ai_before += len(bundled) + len(imported)
    ai_after += kept
    ai_exact += exact
    ai_near += near
print(f"INFO AI dong goi+import trung: truoc {ai_before}, "
      f"sau {ai_after}, trung het {ai_exact}, gan {ai_near}")
check("AI import trung dong goi dedupe khong hien doi",
      ai_before == 406 and ai_after == 203 and ai_near == 203)

# ---------- Source: nhóm cha/con, ghim, tìm, dedupe ----------
# v4.5: version 31/4.5, update.json giữ v4.4 đã phát hành.
check("version 31/4.5",
      "versionCode = 31" in GRADLE
      and 'versionName = "4.5"' in GRADLE)
check("update.json giu v4.4 day du SHA/size",
      UPDATE["versionCode"] == 30
      and UPDATE["versionName"] == "4.4"
      and UPDATE["sha256"] ==
      "0a6ef9854207dd313db4993f6f9af40ea1e195c32dc587b17e4dc27775c2831a"
      and UPDATE["sizeBytes"] == 89654088)
check("8 nhom cha ten ngan, Gan day dau, khong chip Cua",
      GROUPS.count('Parent("') == 8
      and 'Parent("recent", "Gần đây", "Gần đây")' in GROUPS
      and 'Parent("pinned", "Ghim", "Ghim")' in GROUPS
      and 'Parent("animal", "Thú", "Động vật khác")' in GROUPS
      and 'Parent("mine"' not in GROUPS)
check("catalog hop nhat + drill-down cha/con + nut ve",
      "buildCatalogIfNeeded" in SERVICE
      and "ChipLevel.PARENT" in SERVICE
      and "ChipLevel.CHILD" in SERVICE
      and "sticker_back_to_parents" in SERVICE
      and "childrenOf(parentId)" in SERVICE)
# v4.5: chip con tên ngắn, bỏ số lượng/badge cho bớt rối.
check("chip con ten ngan khong so/badge",
      "StickerGroups.chipLabel(" in SERVICE
      and "·${pack.items.size}" not in SERVICE
      and '" ⬇"' not in SERVICE and '" 📥"' not in SERVICE
      and '"📌 "' in GROUPS)
check("ghim hop nhat hai khoa prefs cu, nhan giu chip con",
      "unifiedPinned" in SERVICE
      and "KEY_PINNED_STICKER_GROUPS" in SERVICE
      and "KEY_PINNED_MINE_GROUPS" in SERVICE
      and "togglePinnedPack(pack)" in SERVICE
      and "canonicalPinId" in GROUPS)
check("nho nhom cha/bo qua restart",
      "KEY_STICKER_PARENT" in SERVICE
      and "KEY_STICKER_PACK" in SERVICE
      and "persistSelection" in SERVICE)
check("tim bo local khong dau phan biet KLIPY",
      "runLocalPackSearch" in SERVICE
      and "searchLocalPack" in SERVICE
      and "matchesSearch" in GROUPS
      and "sticker_search_pack_hint" in STRINGS
      and "runKlipySearch" in SERVICE)
check("dedupe nen + cache fingerprint khong quet lai",
      "scheduleDedupe" in SERVICE
      and "dedupe-cache-v44.bin" in SERVICE
      and "loadFingerprintCache" in SERVICE
      and "NEAR_DUP_MAX_SUM = 2048" in DEDUPE
      and "StickerDedupe.dedupe(candidates)" in SERVICE)
check("khong xoa file goc khi gop/dedupe",
      "không bị xóa" in GROUPS
      and "item.file.delete" not in SERVICE.split(
          "private fun scheduleDedupe")[1].split("Panel biểu cảm")[0]
      and "deleteRecursively" not in SERVICE.split(
          "private fun scheduleDedupe")[1].split("Panel biểu cảm")[0])
check("goi y emoji tu catalog dedupe",
      "catalogPacks.flatMap { it.items }" in SERVICE)
# Vòng 2: dính chữ, tìm ai, dedupe động, back tìm, chip gọn, ghim.
check("dinh chu bubududu/mochipeach/ai flat + ca am",
      "hasCompoundCore" in GROUPS
      and '"capybarachill" in flat' in GROUPS
      and '"dongvatbieucam" in flat' in GROUPS
      and '"meowlishai" in flat' in GROUPS
      and "mochila/bubur/dudung" in GROUPS)
check("tim ai khop token, tai them van ra, tim flat",
      "word.length <= 2" in GROUPS
      and "word in hayTokens" in GROUPS
      and "word in hayFlat" in GROUPS)
check("dedupe dong webp/apng/gif frame+delay that",
      "AnimatedImage.animationInfoFile(file)" in SERVICE
      and "animated = entry.animated" in SERVICE
      and "delaySignature" in SERVICE
      and "delaySignature" in DEDUPE
      and "0x4D4C4436" in SERVICE
      and "entry.frameCount == 0" not in SERVICE)
check("back tim khong ket qua submit lai luoi dang chon",
      SERVICE.count("submitSelectedPack()") >= 5
      and "searchRow.visibility = View.GONE" in SERVICE
      and "localSearchPackIds.isEmpty()" in SERVICE)
check("ghim remap luon ke ca hai khoa bang nhau",
      "if (bundled == mine) return bundled" not in SERVICE
      and "bySourceId[sourceId] = pack.id" in SERVICE
      and "bySourceId[oldId]" in SERVICE
      and "merged == bundled && merged == mine" in SERVICE)
check("chip gon padding6 le1 chu12, tim o dau hang cha",
      "setPadding(dp(6), 0, dp(6), 0)" in SERVICE
      and "setMargins(dp(1), 0, dp(1), 0)" in SERVICE
      and "textSize = 12f" in SERVICE
      and SERVICE.index("ChipLevel.PARENT -> {")
      < SERVICE.index("addSearchChip()", SERVICE.index(
          "ChipLevel.PARENT -> {"))
      < SERVICE.index("for (parent in parentsPresent())")
      and "addSearchChip()" in SERVICE
      and "parentChipLabel(parentId)" in SERVICE)
# Ước lượng bề ngang hàng cha + tìm ở 390dp bằng font PIL 12
# (emoji 🔍 tính 16dp): chip = chữ + padding 6x2 + lề 1x2.
import re as _re
from PIL import ImageFont as _ImageFont
_font = _ImageFont.truetype(
    "/usr/share/fonts/truetype/noto/NotoSans-Regular.ttf", 12)
def _chip_w(label):
    text = label.replace("🔍", "").strip()
    emoji = 16 + (3 if text else 0) if "🔍" in label else 0
    from PIL import ImageDraw as _ImageDraw, Image as _Image
    _d = _ImageDraw.Draw(_Image.new("RGB", (8, 8)))
    return _d.textlength(text, font=_font) + emoji + 12 + 2
_chip_labels = _re.findall(
    r'Parent\("[^"]+", "([^"]+)",', GROUPS)
_search_label = _re.search(
    r'sticker_search_pack_chip">([^<]+)<', STRINGS).group(1)
_parent_row_w = _chip_w(_search_label) + sum(
    _chip_w(x) for x in _chip_labels)
print(f"INFO hang cha+tim uoc luong {_parent_row_w:.0f}dp/390 "
      f"labels={[_search_label] + _chip_labels}")
check("hang cha + tim vua 390dp khong luot ngang",
      len(_chip_labels) == 8 and _parent_row_w <= 390,
      f"width={_parent_row_w:.0f}")
_child_labels = ["‹ Cute", "🔍", "Bubu & Dudu",
                 "Mochi Peach", "Qubylin"]
_child_w = sum(_chip_w(x) for x in _child_labels)
print(f"INFO hang con Cute 3 bo dau uoc luong {_child_w:.0f}dp/390")
check("hang con thay it nhat 3 bo dau trong 390dp",
      _child_w <= 390, f"width={_child_w:.0f}")
# Vòng 3: alias đảo hai bộ gộp + file động cụt không claim chắc.
check("alias dao dudububu/peachmochi/peachgoma bo gop",
      '"bubududu dudububu"' in GROUPS
      and '"mochipeach peachmochi peachgoma gomapeach "' in GROUPS
      and "canonicalPack(packId, label).first" in GROUPS)
check("webp/gif/apng cut -> frameCount 0 delay rong",
      "riffEnd > bytes.size.toLong()" in ANIMATED
      and "truncated && (sawAnim || frames >= 2)" in ANIMATED
      and "frames >= 2 && sawTrailer" in ANIMATED
      and "truncated || !sawIend" in ANIMATED)
check("StickerStore nhan/rule 5 bo AI",
      STORE.count('"ai-') >= 5
      and '"aicapybara-"' in STORE
      and '"aidaiduong-"' in STORE)

# Render panel mock cỡ điện thoại cho tester so Gboard.
for name in [
    "panel-v44-parent.png", "panel-v44-child.png",
    "panel-v44-grid.png", "panel-v44-pinned.png",
    "panel-v44-search.png",
]:
    path = ROOT / name
    if path.is_file():
        with Image.open(path) as im:
            check(f"render {name} 390px",
                  im.width == 390 and im.height >= 272,
                  f"size={im.size}")
    else:
        check(f"render {name} 390px", False, "thieu file")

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
    workdir = pathlib.Path(tempfile.mkdtemp(prefix="groups-v44-"))
    jar = workdir / "harness.jar"
    sources = [
        BASE / "stickers/StickerGroups.kt",
        BASE / "stickers/StickerDedupe.kt",
        BASE / "stickers/AnimatedImage.kt",
        ROOT / "tests/kotlin/StickerGroupsV44Harness.kt",
    ]
    compile_cmd = [
        JAVA, "-cp",
        ":".join(x for x in (KOTLINC_JAR, STDLIB_JAR, TROVE_JAR,
                             ANNOTATIONS_JAR) if x),
        "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
        "-cp", STDLIB_JAR, "-d", str(jar),
    ] + [str(s) for s in sources]
    r = subprocess.run(compile_cmd, capture_output=True, text=True)
    check("bien dich StickerGroups+StickerDedupe+harness that",
          r.returncode == 0, (r.stdout + r.stderr)[-1500:])
    if r.returncode != 0:
        return
    r = subprocess.run(
        [JAVA, "-Djava.awt.headless=true", "-cp",
         f"{jar}:{STDLIB_JAR}", "StickerGroupsV44HarnessKt"],
        capture_output=True, text=True)
    print(r.stdout, end="")
    if r.stderr.strip():
        print(r.stderr[-1200:])
    harness_pass = r.stdout.count("\nPASS ") + (
        1 if r.stdout.startswith("PASS ") else 0)
    harness_fail = r.stdout.count("\nFAIL ") + (
        1 if r.stdout.startswith("FAIL ") else 0)
    check(f"harness gom nhom/dedupe ({harness_pass} ca dat)",
          r.returncode == 0 and harness_fail == 0
          and harness_pass >= 90,
          f"rc={r.returncode} fail={harness_fail}")


run_harness()

print(f"\n{passed} pass, {failed} fail, {skipped} skip")
raise SystemExit(1 if failed else 0)
