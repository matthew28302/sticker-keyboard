# -*- coding: utf-8 -*-
"""
Test v4.1: ghim bộ/nhóm sticker lên đầu hàng chip + xóa hẳn
Basic Dog Meme (30) và BoysClub (15) khỏi bộ đóng gói.

User 02:18 19/12/2026: "thêm ghim bộ sticker, cho ghim sticker
ở đầu để dễ tìm"; bổ sung cùng đêm gửi ảnh Basic Dog Meme +
BoysClub: "xoá 2 bộ này, xấu kinh".

Hai tầng kiểm:
1. Harness Kotlin THẬT (tests/kotlin/PinnedGroupsV41Harness.kt)
   biên dịch PinnedStickerGroups + StickerStore (stub Android
   tối thiểu) và chạy: ghim một/nhiều bộ (mới nhất trước nhất,
   ghim cũ giữ thứ tự tương đối), bỏ ghim về vị trí tự nhiên,
   ghim lại lên đầu, tab Của tôi ghim nhóm import, bộ ghim bị
   xóa bị bỏ qua/tải lại ghim trở lại, encode/decode prefs,
   trần 128; Basic Dog Meme/BoysClub không còn nhãn bộ, file
   hai bộ không thuộc bộ nào + không phải bundled hợp lệ, bộ
   khác nguyên vẹn, packdl/import không bị chặn nhầm.
2. Assert source/dữ liệu thật: asset đóng gói 807 file (852-45),
   0 file basicdogmeme/boysclub, manifest nguồn khớp asset và
   đếm theo bộ khớp STATUS v4.0 trừ hai bộ đã xóa, service nhấn
   giữ chip hai tab + dấu 📌 + lưu prefs + dấu hiệu hàng chip
   gồm thứ tự ghim, khóa prefs không bị reset, build.gradle.kts
   denylist chặn file .b64 sót trên remote, version 29/4.3,
   update.json giữ v4.2 đã điền SHA (không SHA rỗng v4.3),
   manifest v4.1 loại update.json.

Chạy: python3 tests/pinned_groups_v41_test.py
"""
import json
import os
import pathlib
import re
import shutil
import subprocess
import tempfile
from collections import Counter

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
SERVICE = (BASE / "StickerKeyboardService.kt").read_text()
STORE = (BASE / "stickers/StickerStore.kt").read_text()
PINNED = (BASE / "stickers/PinnedStickerGroups.kt").read_text()
SETTINGS = (BASE / "KeyboardSettings.kt").read_text()
GROUPS = (BASE / "stickers/StickerGroups.kt").read_text()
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


# ---------- Dữ liệu đóng gói thật: 807, không còn hai bộ ----------
# Chi asset pack30_ dong goi hien hanh; thu muc con chua
# asset cu pack28_/meo_/pack_ khong vao APK (allowlist
# build.gradle + isBundledName), khong dem vao tong dong goi.
assets = sorted(
    p.name for p in
    (ROOT / "app/src/main/assets/stickers-b64").iterdir()
    if p.name.startswith("pack30_")
    and p.name.endswith(".webp.b64"))
asset_names = [n.removesuffix(".b64") for n in assets]
manifest = json.loads(
    (ROOT / "sticker-pack-v30/manifest.json").read_text())
manifest_files = sorted(e["file"] for e in manifest)
check("asset dong goi 1231 (1010 v4.4 + meme-meo/doge bo sung)",
      len(assets) == 1231, f"assets={len(assets)}")
check("manifest nguon 1010 la tap con asset dong goi",
      len(manifest) == 1010
      and set(manifest_files) <= set(asset_names))
check("0 file basicdogmeme/boysclub trong asset+manifest",
      not any("basicdogmeme" in n or "boysclub" in n
              for n in asset_names + manifest_files))


def pack_of(file_name):
    """Mirror StickerStore.bundledPackOf (v4.1, hai bộ đã xóa)."""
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
# Đếm theo bộ ở STATUS v4.0, trừ Basic Dog Meme 30 + BoysClub 15.
expected = {
    "meowlish-ai": 108, "ai-capybara-chill": 25,
    "ai-shiba-corgi": 25, "ai-meo-van-phong": 25,
    "ai-dong-vat": 64, "ai-dai-duong": 64, "meme-pepe": 68, "meme-meo": 153,
    "meme-apu": 18, "meme-wojak": 7, "meme-doge": 115,
    "meme-khac": 3, "lolanimals": 54, "raccoonreactions": 51,
    "brokencats": 48, "lovekittens": 47, "gatinhuus": 46,
    "miaww": 46, "capybaraandco": 44, "sillygoofyhamster": 36,
    "eggyolk": 30, "pepetopanim": 27, "mochi": 24,
    "bubu-dudu": 24, "hamsterstg": 20, "memeswithcats": 18,
    "dogethedog": 15, "goose-honk": 9, "cats-memes-tiktok": 9,
    "qubylin": 8,
}
check("30 bo dong goi, dem tung bo (25 cu + 5 AI v4.4)",
      dict(counts) == expected,
      f"counts={dict(sorted(counts.items()))}")
check("tong theo bo = 1231, 0 sticker lac bo khac",
      sum(counts.values()) == 1231 and counts.get("khac", 0) == 0
      and counts.get("", 0) == 0)

# ---------- Source: ghim bộ ----------
check("version 63/7.7",
      "versionCode = 63" in GRADLE
      and 'versionName = "7.7"' in GRADLE)
check("update.json giu ban truoc da dien SHA (7.7 chua release)",
      0 < UPDATE["versionCode"] <= 62
      and UPDATE["versionName"] != "7.7"
      and UPDATE["versionName"] in UPDATE["apkUrl"]
      and len(UPDATE["sha256"] or "") == 64
      and (UPDATE["sizeBytes"] or 0) > 0)
check("khoa prefs ghim hai tab",
      'KEY_PINNED_STICKER_GROUPS = "pinned_sticker_groups"'
      in SETTINGS
      and 'KEY_PINNED_MINE_GROUPS = "pinned_mine_groups"'
      in SETTINGS)
resettable = SETTINGS.split(
    "val RESETTABLE_KEYS: List<String> = listOf(")[1].split(")")[0]
check("ghim khong bi dat lai mac dinh xoa",
      "PINNED" not in resettable)
# v4.4: ghim hợp nhất một danh sách canonical cho cả catalog,
# nhấn giữ chip bộ con, nhóm Ghim ở đầu; hai khóa prefs cũ
# vẫn đọc/ghi để không mất ghim và rollback được.
check("service nhan giu chip bo con ghim/bo ghim hop nhat",
      "togglePinnedPack(pack)" in SERVICE
      and "unifiedPinned" in SERVICE
      and "HapticFeedbackConstants.LONG_PRESS" in SERVICE)
check("chip ghim co dau pin + mo ta tro nang",
      '"📌 "' in GROUPS
      and "StickerGroups.chipLabel(" in SERVICE
      and "sticker_group_chip_desc_pinned" in SERVICE
      and "sticker_group_chip_desc" in SERVICE)
check("thu tu bo ghim dau nhom qua unifiedPinned",
      "pinned.indexOf(it.id)" in SERVICE
      and "KEY_PINNED_STICKER_GROUPS" in SERVICE
      and "KEY_PINNED_MINE_GROUPS" in SERVICE)
check("dau hieu hang chip gom thu tu ghim (dung lai khi ghim)",
      '"|pin:" + pinned.joinToString(",")' in SERVICE)
check("luu ghim prefs ngay khi nhan giu + toast huong dan",
      "PinnedStickerGroups.encode(pinned)" in SERVICE
      and "persistPinned(next)" in SERVICE
      and ".apply()" in SERVICE
      and "R.string.sticker_group_pinned" in SERVICE
      and "R.string.sticker_group_unpinned" in SERVICE)
check("chuoi huong dan nhan giu ghim trong app",
      "Nhấn giữ chip tên bộ trên bàn phím để ghim" in STRINGS
      and "nhóm Ghim" in STRINGS
      and 'name="sticker_group_pinned"' in STRINGS
      and 'name="sticker_group_unpinned"' in STRINGS)
check("loi ghim: moi nhat truoc, bo ghim ve vi tri tu nhien",
      "listOf(group) + clean" in PINNED
      and "pinnedFirst + present.filter" in PINNED)

# ---------- Source: xóa hai bộ ----------
check("StickerStore khong con nhan hai bo",
      '"basicdogmeme" to "Basic Dog Meme"' not in STORE
      and '"boysclub" to "BoysClub"' not in STORE)
check("StickerStore chan file hai bo o isBundledName/bundledPackOf",
      "REMOVED_BUNDLED_SOURCES" in STORE
      and '"basicdogmeme-"' in STORE
      and '"boysclub-"' in STORE
      and "isRemovedBundledName" in STORE
      and "!isRemovedBundledName(name)" in STORE)
check("gradle denylist khong giai ma file hai bo sot tren remote",
      '"_basicdogmeme-"' in GRADLE
      and '"_boysclub-"' in GRADLE
      and "removedBundledSources.none" in GRADLE)
generator = (ROOT / "sticker-pack-v30/make_pack_v30.py").read_text()
check("generator khong con hai bo trong PACKS",
      '"BoysClub":' not in generator
      and '"BasicDogMeme":' not in generator)
check("goi y emoji/KLIPY khong map hai bo",
      "basicdog" not in (BASE / "EmojiCatalog.kt").read_text().lower()
      and "boysclub" not in (BASE / "EmojiCatalog.kt").read_text().lower()
      and "basicdog" not in
      (BASE / "stickers/StickerPackCatalog.kt").read_text().lower()
      and "boysclub" not in
      (BASE / "stickers/StickerPackCatalog.kt").read_text().lower())

# Manifest v4.1: loại update.json, gồm file ghim/xóa bộ.
manifest_script = ROOT / "make_manifest_v41.py"
if manifest_script.is_file():
    script = manifest_script.read_text()
    check("manifest v4.1 loai update.json, gom file ghim",
          '"update.json" in FILES' in script
          and "PinnedStickerGroups.kt" in script
          and "pinned_groups_v41_test.py" in script)
else:
    check("manifest v4.1 loai update.json, gom file ghim", False,
          "thieu make_manifest_v41.py")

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
    workdir = pathlib.Path(tempfile.mkdtemp(prefix="pinned-v41-"))
    jar = workdir / "harness.jar"
    sources = [
        BASE / "stickers/PinnedStickerGroups.kt",
        BASE / "stickers/StickerStore.kt",
        BASE / "stickers/TelegramStickerLogic.kt",
        BASE / "stickers/AnimatedImage.kt",
        ROOT / "tests/kotlin/import-stubs/Context.kt",
        ROOT / "tests/kotlin/import-stubs/AndroidNet.kt",
        ROOT / "tests/kotlin/import-stubs/FileProvider.kt",
        ROOT / "tests/kotlin/PinnedGroupsV41Harness.kt",
    ]
    compile_cmd = [
        JAVA, "-cp",
        ":".join(x for x in (KOTLINC_JAR, STDLIB_JAR, TROVE_JAR,
                             ANNOTATIONS_JAR) if x),
        "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
        "-cp", STDLIB_JAR, "-d", str(jar),
    ] + [str(s) for s in sources]
    r = subprocess.run(compile_cmd, capture_output=True, text=True)
    check("bien dich PinnedStickerGroups+StickerStore+harness that",
          r.returncode == 0, (r.stdout + r.stderr)[-1500:])
    if r.returncode != 0:
        return
    r = subprocess.run(
        [JAVA, "-Djava.awt.headless=true", "-cp",
         f"{jar}:{STDLIB_JAR}", "PinnedGroupsV41HarnessKt"],
        capture_output=True, text=True)
    print(r.stdout, end="")
    if r.stderr.strip():
        print(r.stderr[-1200:])
    harness_pass = r.stdout.count("\nPASS ") + (
        1 if r.stdout.startswith("PASS ") else 0)
    harness_fail = r.stdout.count("\nFAIL ") + (
        1 if r.stdout.startswith("FAIL ") else 0)
    check(f"harness ghim/xoa bo ({harness_pass} ca dat)",
          r.returncode == 0 and harness_fail == 0
          and harness_pass >= 20,
          f"rc={r.returncode} fail={harness_fail}")


run_harness()

print(f"\n{passed} pass, {failed} fail, {skipped} skip")
raise SystemExit(1 if failed else 0)
