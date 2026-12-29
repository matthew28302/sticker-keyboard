#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""v6.3: panel sticker de nhin/chon + go cau dai khong mat chu.

Panel: 3 cot o ~126x90dp o 390dp (truoc 4 cot 94x77), the o
trang am tren nen kem, chip icon sticker dai dien + ten ngan,
Gan day/Ghim dau, tim bo theo ten giu nguyen, nhan giu xem
truoc lon 220dp bam Gui, cham gui ngay, thumbnail dung co o,
recycled rows giu nguyen.
Go: video user cau 65 ky tu go tiep "fix" mat "fi" thanh "x",
"chu" mat dau; goc echo span composing bi bao la vung chon +
contextGone/stale phan sai khi anh chup bao hoa cua so 64.
Khong gioi han do dai: doan 1000+ ky tu go/xoa/go lai.
"""
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile
import time

sys.path.insert(0, str(pathlib.Path(__file__).parent))
from telex_test import KeyboardSim, compose, run_seq  # noqa: E402

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
SVC = (BASE / "StickerKeyboardService.kt").read_text()
GEO = (BASE / "PanelGeometry.kt").read_text()
ADAPTER = (BASE / "stickers/StickerAdapter.kt").read_text()
GROUPS = (BASE / "stickers/StickerGroups.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
ITEM_XML = (ROOT / "app/src/main/res/layout/item_sticker.xml").read_text()

passed = failed = 0


def check(name, cond, extra=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name, extra)


check("version 52/6.6", "versionCode = 52" in GRADLE
      and 'versionName = "6.6"' in GRADLE)
check("geometry 5 cot gon v6.4", "STICKER_TARGET_COL_DP = 78" in GEO
      and "PANEL_EXTRA_DP = 0" in GEO)
check("chip icon", "CHIP_ICON_DP = 24" in GEO
      and "iconFile = pack.items.firstOrNull()?.file" in SVC
      and "iconFile = repFile" in SVC)
check("preview lon", "PREVIEW_IMAGE_DP = 220" in GEO
      and "fun showStickerPreview" in SVC
      and SVC.count("showStickerPreview(") >= 3
      and "sticker_preview_send" in SVC)
check("the o tuong phan", "pill(pal.keyBg, pal.keyStroke)" in ADAPTER)
check("fitCenter padding", 'android:scaleType="fitCenter"' in ITEM_XML
      and 'android:padding="6dp"' in ITEM_XML)
check("recycled/thumb", "setItemViewCacheSize(15)" in SVC
      and "override(thumbPx, thumbPx)" in ADAPTER
      and "onViewRecycled" in ADAPTER)
check("ghim dau tien, gan day ngay sau (v6.5)",
      GROUPS.index('"pinned"') < GROUPS.index('"recent"')
      < GROUPS.index('"cat"'))
check("v6.4 bo tim bo local, chi KLIPY con tim",
      "fun runLocalPackSearch" not in SVC
      and "fun runKlipySearch" in SVC)
check("import chi cua toi", "isMineOnly" in GROUPS
      and "isAvailable" in GROUPS)
check("span selection guard",
      "isComposingSpanSelection" in SVC
      and SVC.count("isComposingSpanSelection(") >= 2)
check("gui tin xoa buffer giu nguyen",
      "discardComposingFromEditor" in SVC
      and "editorEmptyState" in SVC)

# --- Cau video user, tung phim ---
SENT_KEYS = ("cachs boos tris sticker khos nhinf vaf chonx quas ta, "
             "banj xem cos cachs naof ")
kb = KeyboardSim()
for ch in SENT_KEYS:
    if ch == " ":
        kb.space()
    elif ch == ",":
        kb.punct(",")
    else:
        kb.press(ch)
check("cau video 65 ky tu",
      kb.display() == "cách bố trí sticker khó nhìn và chõn quá ta, "
      "bạn xem có cách nào ", repr(kb.display()))
for ch, want in [("f", "f"), ("i", "fi")]:
    kb.press(ch)
    check(f"fix phim {ch}", kb.display().endswith("nào " + want),
          repr(kb.display()))
kb.press("x")
check("fix phim x khong mat fi", kb.display().endswith("nào fĩ"),
      repr(kb.display()))
kb.press("x")
check("fixx literal", kb.display().endswith("nào fix"),
      repr(kb.display()))
kb.space()
for ch in "dduowcj":
    kb.press(ch)
check("duoc sau fix", kb.display().endswith("fix được"),
      repr(kb.display()))
kb.space(); kb.press("k")
check("k cuoi cau", kb.display().endswith("được k"), repr(kb.display()))

# --- Chu: moi duong tha dau ---
for keys in ["chuwx", "chuxw"]:
    check(f"chu {keys}", run_seq(keys) == "chữ", run_seq(keys))
check("cau mat chu",
      run_seq("gox towsi ddaay laf maats chuwx")
      == "gõ tới đây là mất chữ",
      run_seq("gox towsi ddaay laf maats chuwx"))

# --- Doan 1000+ ky tu: go/xoa/go lai, hieu nang khong suy ---
kb = KeyboardSim()
t0 = time.perf_counter()
first100 = None
keys_typed = 0
want_parts = []
for rep in range(18):
    for ch in SENT_KEYS + "fixx dduowcj k. ":
        if ch == " ":
            kb.space()
        elif ch in ",.":
            kb.punct(ch)
        else:
            kb.press(ch)
        keys_typed += 1
        if keys_typed == 100:
            first100 = time.perf_counter() - t0
    want_parts.append(
        "cách bố trí sticker khó nhìn và chõn quá ta, "
        "bạn xem có cách nào fix được k. ")
elapsed = time.perf_counter() - t0
check("doan 1000+ ky tu dung", kb.display() == "".join(want_parts),
      f"len={len(kb.display())}")
check("doan dai >1000", len(kb.display()) > 1000, str(len(kb.display())))
per_key_ms = elapsed / keys_typed * 1000
check("hieu nang phim <5ms", per_key_ms < 5, f"{per_key_ms:.3f}ms")
print(f"long: {len(kb.display())} ky tu, {keys_typed} phim, "
      f"{per_key_ms:.3f}ms/phim, 100 phim dau {first100*1000:.0f}ms")
# Xoa 200 ky tu cuoi + go lai cau moi
for _ in range(200):
    kb.backspace_key()
check("xoa 200 cuoi doan dai",
      len(kb.display()) == len("".join(want_parts)) - 200,
      str(len(kb.display())))
kb.space()
for ch in "chuwx":
    kb.press(ch)
check("go lai sau xoa dai", kb.display().endswith(" chữ"),
      repr(kb.display()[-20:]))

# --- Hoi quy named ---
for keys, want in [("shop", "shop"), ("pheej", "phệ"),
                   ("keue", "kêu"), ("welcome", "welcome")]:
    check(f"named {keys}", run_seq(keys) == want, run_seq(keys))
kb = KeyboardSim()
for ch in "dessign":
    kb.press(ch)
kb.space()
check("dessign+space", kb.display() == "design ", repr(kb.display()))
kb = KeyboardSim()
for ch in "muse":
    kb.press(ch)
kb.space()
check("muse+space giu oracle", kb.display() in ("muế ", "muse "),
      repr(kb.display()))
print("muse+space =", repr(kb.display()))
check("shopee dau",
      run_seq("tieengs vieetj shopee") == "tiếng việt shopee",
      run_seq("tieengs vieetj shopee"))
check("compose fix", compose("fix") == "fĩ")

# --- Harness Kotlin that ---
ANDROID_BUILD = pathlib.Path.home() / "workspace/.android-build"
GRADLE_LIB = ANDROID_BUILD / "gradle-8.7/lib"
TOOLS = pathlib.Path("/tmp/maker-tools")


def _jar(env_name, *candidates):
    if os.environ.get(env_name):
        return os.environ[env_name]
    for c in candidates:
        if pathlib.Path(c).exists():
            return str(c)
    return None


java = os.environ.get("MAKER_JAVA") or shutil.which("java")
embeddable = _jar("MAKER_KOTLINC_JAR", TOOLS / "kotlin-embeddable.jar",
                  GRADLE_LIB / "kotlin-compiler-embeddable-1.9.22.jar")
stdlib = _jar("MAKER_STDLIB_JAR", TOOLS / "kotlin-stdlib.jar",
              GRADLE_LIB / "kotlin-stdlib-1.9.22.jar")
trove = _jar("MAKER_TROVE_JAR", TOOLS / "trove4j.jar",
             GRADLE_LIB / "trove4j-1.0.20200330.jar")
annotations = _jar("MAKER_ANNOTATIONS_JAR", TOOLS / "annotations.jar",
                   GRADLE_LIB / "annotations-24.0.1.jar")
sources = [BASE / "EditorFieldPolicy.kt", BASE / "EditorCompat.kt",
           BASE / "ComposingEchoGuard.kt", BASE / "PanelGeometry.kt",
           ROOT / "tests/kotlin/V63Harness.kt"]
if java and embeddable and stdlib and all(s.exists() for s in sources):
    with tempfile.TemporaryDirectory() as tmp:
        out = pathlib.Path(tmp) / "classes"
        out.mkdir()
        proc = subprocess.run(
            [java, "-cp",
             ":".join(x for x in (embeddable, stdlib, trove, annotations)
                      if x),
             "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
             "-no-stdlib", "-cp", stdlib, "-d", str(out)]
            + [str(s) for s in sources],
            capture_output=True, text=True, timeout=600)
        check("bien dich harness Kotlin v6.3", proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}", "V63HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness Kotlin v6.3 failures=0",
                  run.returncode == 0 and "failures=0" in run.stdout,
                  run.stdout + run.stderr)
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"\nv63 test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
