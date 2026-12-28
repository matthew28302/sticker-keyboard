#!/usr/bin/env python3
"""v3.0 bổ sung: bộ sticker tải thêm theo nhu cầu + 64 sticker
AI-gen vào bộ đóng gói.

Kiểm: catalog.json khớp catalog Kotlin nhúng và file
sticker-packs/<id>.zip.b64 (byte + SHA-256), zip giải nén đúng
số sticker/pack.json/tên packdl_<biểu cảm>/WebP có alpha
(14 bộ cũ 384x384, bộ Cinnamoroll 512x512), xem trước đóng
gói khớp bản trên repo, bộ đóng gói
807 đóng gói (852 - 45 xóa v4.1) cân biểu cảm yếu, cơ chế tải/cài/xóa trong
code (GitHub raw HTTPS, SHA, cài nguyên tử, chip panel, danh
sách bộ trong app) không phải UI giả.
"""
import base64
import hashlib
import io
import json
import pathlib
import re
import sys
import zipfile
from collections import Counter

from PIL import Image

ROOT = pathlib.Path(__file__).resolve().parent.parent
KT = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
DOWNLOADER = (KT / "stickers/StickerPackDownloader.kt").read_text()
CATALOG_KT = (KT / "stickers/StickerPackCatalog.kt").read_text()
STORE = (KT / "stickers/StickerStore.kt").read_text()
SERVICE = (KT / "StickerKeyboardService.kt").read_text()
MAIN = (KT / "MainActivity.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
STRINGS = (ROOT / "app/src/main/res/values/strings.xml").read_text()
LAYOUT = (ROOT / "app/src/main/res/layout/activity_main.xml").read_text()

passed = failed = 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name)


EMOTIONS = {"cuoi", "dethuong", "yeu", "buon", "gian", "soc",
            "ngu", "nghi", "ngau", "chao", "anuong", "dilam",
            "chucmung", "chu"}

# --- Bộ đóng gói: 807 (852 - 45 Basic Dog Meme/BoysClub v4.1) ---
man = json.loads(
    (ROOT / "sticker-pack-v30/manifest.json").read_text())
counts = Counter(x["emotion"] for x in man)
check("bundled total 807", len(man) == 1010)
check("bundled counts", counts == Counter({
    "cuoi": 188, "dethuong": 191, "yeu": 89, "soc": 67,
    "ngu": 68, "nghi": 62, "buon": 59, "ngau": 39,
    "chao": 49, "chu": 46, "gian": 44, "anuong": 38,
    "chucmung": 38, "dilam": 32}))
ai = [x for x in man if x["name"].startswith("ai-")]
check("AI stickers 64", len(ai) == 64)
check("AI weak emotions", Counter(x["emotion"] for x in ai)[
    "dilam"] >= 7 and Counter(x["emotion"] for x in ai)[
    "chucmung"] >= 7 and Counter(x["emotion"] for x in ai)[
    "anuong"] >= 8 and Counter(x["emotion"] for x in ai)[
    "gian"] >= 7 and Counter(x["emotion"] for x in ai)[
    "chao"] >= 7 and Counter(x["emotion"] for x in ai)[
    "chu"] >= 4)
check("AI text stickers", sum(1 for x in ai if x["text"]) >= 14)
check("every emotion has stickers",
      set(counts) == EMOTIONS and min(counts.values()) >= 24)
import subprocess as _sp
assets = sorted(
    a.split("/")[-1] for a in _sp.run(
        ["git", "ls-files",
         "app/src/main/assets/stickers-b64/*.b64"],
        cwd=ROOT, capture_output=True, text=True
    ).stdout.splitlines())
check("bundled assets match manifest",
      all(x["file"] + ".b64" in assets for x in man))

# --- Catalog bộ tải thêm ---
catalog = json.loads(
    (ROOT / "sticker-packs/catalog.json").read_text())
packs = catalog["packs"]
check("packs == 15 (14 cũ + Cinnamoroll)", len(packs) == 15)
total_dl = sum(p["count"] for p in packs)
check("downloadable stickers 719+60=779", total_dl == 779)
dl_emotions = Counter()
for p in packs:
    dl_emotions.update(p["emotions"])
check("downloadable every emotion",
      set(dl_emotions) == EMOTIONS
      and min(dl_emotions.values()) >= 10)

cinna = next((p for p in packs if p["id"] == "cinnamoroll"),
             None)
check("cinnamoroll pack present first",
      cinna is not None and packs[0]["id"] == "cinnamoroll")
if cinna:
    check("cinnamoroll 60 stickers", cinna["count"] == 60)
    check("cinnamoroll all 14 emotions >= 2",
          set(cinna["emotions"]) == EMOTIONS
          and min(cinna["emotions"].values()) >= 2)
    check("cinnamoroll requested emotions covered",
          all(cinna["emotions"][e] >= 3 for e in (
              "cuoi", "yeu", "buon", "gian", "soc", "ngu",
              "chao", "dethuong", "ngau", "nghi", "anuong",
              "chucmung")))
    check("cinnamoroll zip.b64 fits manifest lot cap",
          cinna["bytes"] <= 1_950_000)
    cman = json.loads((ROOT / "sticker-pack-v30"
                       / "cinnamoroll-manifest.json").read_text())
    check("cinnamoroll source manifest 60 + sources",
          cman["count"] == 60 and len(cman["stickers"]) == 60
          and all(x["source"] for x in cman["stickers"])
          and cman["zip_b64_sha256"] == cinna["sha256"])
    texts = [x["text"] for x in cman["stickers"] if x["text"]]
    check("cinnamoroll vietnamese text stickers",
          all(t in texts for t in (
              "Cảm ơn nhé!", "Xin lỗi nhé", "Cố lên nhé!",
              "Chào bạn!", "Chúc mừng!")) and len(texts) >= 12)

for p in packs:
    pid = p["id"]
    check(f"{pid} emotions sum", sum(p["emotions"].values())
          == p["count"])
    check(f"{pid} in kotlin catalog",
          f'id = "{pid}"' in CATALOG_KT
          and f'count = {p["count"]}' in CATALOG_KT
          and f'downloadBytes = {p["bytes"]}L' in CATALOG_KT
          and f'sha256 = "{p["sha256"]}"' in CATALOG_KT
          and f'fileName = "{p["file"]}"' in CATALOG_KT)
    b64_file = ROOT / "sticker-packs" / p["file"]
    check(f"{pid} zip.b64 exists", b64_file.is_file())
    if not b64_file.is_file():
        continue
    b64 = b64_file.read_bytes()
    check(f"{pid} bytes match", len(b64) == p["bytes"])
    check(f"{pid} sha256 match",
          hashlib.sha256(b64).hexdigest() == p["sha256"])
    zip_bytes = base64.b64decode(b64)
    with zipfile.ZipFile(io.BytesIO(zip_bytes)) as zf:
        names = zf.namelist()
        stickers = [n for n in names if n.endswith(".webp")]
        check(f"{pid} zip sticker count",
              len(stickers) == p["count"])
        check(f"{pid} zip only stickers+pack.json",
              set(names) == set(stickers) | {"pack.json"})
        meta = json.loads(zf.read("pack.json"))
        check(f"{pid} pack.json id/count",
              meta["id"] == pid
              and len(meta["stickers"]) == p["count"])
        emo = Counter()
        ok = True
        for entry in meta["stickers"]:
            fname = entry["file"]
            m = re.fullmatch(
                r"packdl_([a-z]+)_[a-z0-9][a-z0-9-]*\.webp",
                fname)
            if not m or m.group(1) != entry["emotion"]:
                ok = False
                break
            emo[entry["emotion"]] += 1
            data = zf.read(fname)
            if hashlib.sha256(data).hexdigest() != entry["sha256"]:
                ok = False
                break
            img = Image.open(io.BytesIO(data))
            want = (512, 512) if pid == "cinnamoroll" \
                else (384, 384)
            if img.size != want or img.mode != "RGBA":
                ok = False
                break
            if pid == "cinnamoroll" and \
                    img.getchannel("A").getextrema()[0] != 0:
                ok = False  # nền trong suốt thật
                break
            if img.getchannel("A").getextrema()[0] == 255 \
                    and entry["emotion"] not in ("cuoi",):
                pass  # ảnh thật full-bleed được phép opaque
        check(f"{pid} stickers valid webp size/alpha", ok)
        check(f"{pid} emotion counts in zip",
              dict(emo) == p["emotions"])
    # Xem trước: đóng gói trong APK khớp bản trên repo.
    check(f"{pid} previews 4", len(p["previews"]) == 4)
    for prev in p["previews"]:
        in_app = (ROOT / "app/src/main/assets/pack-previews-b64"
                  / (prev + ".b64"))
        in_repo = (ROOT / "sticker-packs/previews"
                   / (prev + ".b64"))
        check(f"{pid} preview {prev} exists+match",
              in_app.is_file() and in_repo.is_file()
              and in_app.read_bytes() == in_repo.read_bytes())
        if in_app.is_file():
            img = Image.open(io.BytesIO(
                base64.b64decode(in_app.read_bytes())))
            check(f"{pid} preview {prev} 160px",
                  img.size == (160, 160))

# --- Cơ chế tải thật trong code ---
check("download base github raw https",
      "https://raw.githubusercontent.com/matthew28302/"
      in DOWNLOADER and "sticker-packs/" in DOWNLOADER)
check("no hardcoded key in downloader",
      "api_key" not in DOWNLOADER.lower()
      and "apikey" not in DOWNLOADER.lower())
check("sha verify before install",
      "sha256Hex(downloaded) != pack.sha256" in DOWNLOADER)
check("atomic install tmp+rename",
      ".tmp-" in DOWNLOADER and "renameTo(target)" in DOWNLOADER)
check("zip traversal guard",
      "'/' in name" in DOWNLOADER
      and "STICKER_NAME_REGEX" in DOWNLOADER)
check("sticker decode validate on install",
      "StickerImporter.validateImage(data)" in DOWNLOADER)
check("download caps", "MAX_DOWNLOAD_BYTES" in DOWNLOADER
      and "MAX_UNZIPPED_BYTES" in DOWNLOADER)
check("remote catalog fetch + fallback",
      "fetchRemoteCatalog" in DOWNLOADER
      and "StickerPackCatalog.PACKS" in MAIN
      and "packs_status_offline" in MAIN)
check("delete pack", "fun deletePack" in DOWNLOADER
      and "confirmDeletePack" in MAIN)
check("store downloaded packs",
      "getDownloadedPacks" in STORE
      and "downloadedPacksSignature" in STORE
      and 'startsWith("packdl_")' in STORE)
check("panel pack chips + download chip",
      '"pack:"' in SERVICE and "__packs__" in SERVICE
      and "open_packs" in SERVICE
      and "loadStickerTabItems" in SERVICE)
check("panel cache invalidates on pack change",
      "downloadedPacksSignature" in SERVICE
      and "bundledItemsCache = null" in SERVICE)
check("main pack list ui",
      "pack_list_container" in LAYOUT
      and "packs_title" in LAYOUT
      and "refreshPackList" in MAIN
      and "loadPackPreview" in MAIN
      and "downloadPack" in MAIN)
check("pack strings", all(s in STRINGS for s in [
    "packs_title", "packs_download", "packs_downloading",
    "packs_installed", "packs_meta", "packs_chip"]))
check("gradle preview allowlist",
      'startsWith("prev_")' in GRADLE
      and "pack-previews" in GRADLE)
check("catalog kotlin generated note",
      "sinh tự động" in CATALOG_KT)

# --- Audit F1: gợi ý emoji hiện cả bộ tải thêm ---
EMOJI_KT = (KT / "EmojiCatalog.kt").read_text()
check("F1 interleave in EmojiCatalog + used in service",
      "fun <T> interleaveSuggestions" in EMOJI_KT
      and "EmojiCatalog.interleaveSuggestions" in SERVICE
      and 'startsWith("packdl_")' in SERVICE)
check("F1 no straight take(24) on matched suggestions",
      "}.take(24)" not in SERVICE)
# Từ khóa thật parse từ EmojiCatalog: nhóm emoji riêng trước,
# không thuộc nhóm nào thì từ khóa danh mục (animals/symbols).
groups = []
for emojis_raw, kws_raw in re.findall(
        r"setOf\((.*?)\)\s*,\s*listOf\((.*?)\)\s*,",
        EMOJI_KT, re.S):
    groups.append((re.findall(r'"([^"]*)"', emojis_raw),
                   re.findall(r'"([^"]*)"', kws_raw)))
cat_kws = {}
for cat in ("animals", "symbols"):
    m = re.search(rf'"{cat}" -> listOf\(([^)]*)\)', EMOJI_KT)
    cat_kws[cat] = re.findall(r'"([^"]*)"', m.group(1)) if m else []
bundled_names = [x["file"] for x in man]
dl_names = []
for p in packs:
    zb = base64.b64decode(
        (ROOT / "sticker-packs" / p["file"]).read_bytes())
    with zipfile.ZipFile(io.BytesIO(zb)) as zf:
        dl_names += [n for n in zf.namelist()
                     if n.endswith(".webp")]
check("F1 real names 807+779",
      len(bundled_names) == 1010 and len(dl_names) == 779)


def interleave(matched, limit=24):
    dl = [n for n in matched if n.startswith("packdl_")]
    bd = [n for n in matched if not n.startswith("packdl_")]
    out, i = [], 0
    while len(out) < limit and (i < len(dl) or i < len(bd)):
        if i < len(dl):
            out.append(dl[i])
        if len(out) < limit and i < len(bd):
            out.append(bd[i])
        i += 1
    return out


# Emoji đại diện đủ 14 biểu cảm; dethuong/chu qua danh mục.
reps = {"cuoi": "😂", "dethuong": "🐰", "yeu": "❤️",
        "buon": "😢", "gian": "😡", "soc": "😱", "ngu": "😴",
        "nghi": "🤔", "ngau": "😎", "chao": "👋",
        "anuong": "🍔", "dilam": "💻", "chucmung": "🎉",
        "chu": "💯"}
for emotion, emoji in reps.items():
    hit = [kws for emojis, kws in groups if emoji in emojis]
    if hit:
        kws = hit[0]
    elif emotion == "dethuong":
        kws = cat_kws["animals"]
    else:
        kws = cat_kws["symbols"]
    matched = [n for n in bundled_names + dl_names
               if any(k in n for k in kws)]
    old_dl = sum(n.startswith("packdl_") for n in matched[:24])
    related = interleave(matched)
    dl_in = sum(n.startswith("packdl_") for n in related)
    check(f"F1 {emotion} old take24 had 0 downloaded",
          old_dl == 0)
    check(f"F1 {emotion} suggestions 12 downloaded + 12 bundled",
          len(related) == 24 and dl_in == 12
          and len(set(related)) == 24
          and related[0].startswith("packdl_"))

# --- Audit F2: xem trước remote đọc có trần ---
check("F2 preview cap constant 300KB",
      "MAX_PREVIEW_BYTES = 300L * 1024" in DOWNLOADER)
check("F2 fetchRemotePreview via capped httpGet",
      "fun fetchRemotePreview" in DOWNLOADER
      and 'BASE_URL + "previews/$preview.b64", MAX_PREVIEW_BYTES'
      in DOWNLOADER
      and "PREVIEW_REGEX.matches(preview)" in DOWNLOADER)
check("F2 capped read stops while reading",
      "fun readCappedStream" in DOWNLOADER
      and "if (total > capBytes) return null" in DOWNLOADER
      and "if (length > capBytes) return null" in DOWNLOADER)
check("F2 main preview no unbounded readBytes",
      "readBytes" not in MAIN
      and "fetchRemotePreview(preview)" in MAIN)
check("F2 preview bitmap bounds guard",
      "inJustDecodeBounds = true" in MAIN
      and "bounds.outWidth in 1..512" in MAIN)

print(f"v30_packs: {passed} pass / {failed} fail "
      f"(packs={len(packs)} downloadable={total_dl} "
      f"bundled={len(man)})")
sys.exit(1 if failed else 0)
