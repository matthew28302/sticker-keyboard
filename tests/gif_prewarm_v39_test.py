# -*- coding: utf-8 -*-
"""
Test v3.9 tốc độ gửi GIF động (lỗi user: ấn GIF Capoo chờ lâu).

Nguyên nhân: bản gửi 240px chỉ resize lúc bấm; encoder cũ quét
lại range median-cut mọi box mỗi vòng chia + HashMap boxing LZW
+ ArrayList boxing từng pixel. Sửa: (1) hâm nóng cache
gif-compact ở worker nền khi lưới hiện/cuộn dừng/chạm xuống,
dedupe resize đang chạy, xóa hàng đợi khi ẩn bàn phím;
(2) tối ưu encoder giữ byte đầu ra y hệt; (3) gifInfoFile một
lần quét thay isAnimatedFile+mimeOfFile+dimensionsOfFile.

Harness Kotlin thật (AnimatedGifResizer + StickerAlphaRepair +
AnimatedImage) trên GIF thật Capoo/Loopy/thỏ/nền đục: hash
byte-identical mốc encoder cũ, đo lần đầu (resize) vs lần sau
(trúng cache). Thiếu JDK/kotlinc thì harness SKIP, assert
nguồn vẫn chạy.
Chạy: python3 tests/gif_prewarm_v39_test.py
"""
import os
import pathlib
import shutil
import subprocess
import tempfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
SVC = (BASE / "StickerKeyboardService.kt").read_text()
ADAPTER = (BASE / "stickers/StickerAdapter.kt").read_text()
RESIZER = (BASE / "stickers/AnimatedGifResizer.kt").read_text()
ALPHA = (BASE / "stickers/StickerAlphaRepair.kt").read_text()
ANIMATED = (BASE / "stickers/AnimatedImage.kt").read_text()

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


# ---------- Assert nguồn: hâm nóng cache trước khi chạm ----------

check("worker ham nong 1 thread uu tien nen",
      "gifPrewarmLoop" in SVC
      and "THREAD_PRIORITY_BACKGROUND" in SVC
      and "meowlish-gif-prewarm" in SVC)
check("submit luoi qua submitStickerItems + schedule prewarm",
      "private fun submitStickerItems" in SVC
      and SVC.count("submitStickerItems(") >= 6)
check("cuon dung ham nong cua so dang nhin",
      "SCROLL_STATE_IDLE" in SVC
      and "lastStickerGridItems" in SVC)
check("cham xuong dua GIF len dau hang doi (adapter+service)",
      "onTouchDown" in ADAPTER
      and "ACTION_DOWN" in ADAPTER
      and SVC.count("prioritizeGifPrewarm(item)") == 2
      and "addFirst" in SVC)
check("hang doi thay theo cua so, tab kia/goi y xep sau",
      "replace: Boolean = true" in SVC
      and "replace = false" in SVC)
check("an ban phim/ve ban phim chu xoa hang doi",
      SVC.count("cancelGifPrewarm()") >= 3)
check("GIF loi/xong nho trong phien, khong thu lai khi cuon",
      "gifPrewarmDone" in SVC and "gifPrewarmFailed" in SVC)
check("prewarm chi GIF dong that, loi khong toast",
      "prewarmCompactGif" in SVC
      and "info == null || !info.animated" in SVC)
check("dedupe resize dang chay cho chung ket qua",
      "gifCompactInFlight" in SVC
      and "CountDownLatch" in SVC
      and "putIfAbsent" in SVC
      and "existing.latch.await()" in SVC)
check("duong gui GIF mot lan quet gifInfoFile",
      "AnimatedImage.gifInfoFile(file)" in SVC
      and "fun gifInfoFile" in ANIMATED)
check("kiem cache compact mot lan quet",
      "usableCompactGif" in SVC
      and "AnimatedImage.isAnimatedFile(file)\n            }" not in SVC)
check("candidate dung canh da biet, khong doc lai file",
      "knownMaxDim" in SVC)

# ---------- Assert nguồn: tối ưu encoder ----------

check("palette cache score box, khong quet range moi vong",
      "val score: Int" in RESIZER
      and "box.score > bestScore" in RESIZER
      and "range(box.widestChannel())" not in RESIZER)
check("counting sort on dinh theo kenh",
      "countingSortByChannel" in RESIZER)
check("LZW decode prefix/suffix, encode bam IntArray",
      "val prefix = IntArray(4096)" in RESIZER
      and "tableKeys" in RESIZER
      and "HashMap<Int, Int>" not in RESIZER)
check("tach nen khoang cach binh phuong + memo flood",
      "colorDistanceSq" in RESIZER
      and "floodMemo" in RESIZER
      and "import kotlin.math.sqrt" not in RESIZER)
check("scale span tien tinh, alpha repair buffer IntArray",
      "fun spans(" in RESIZER
      and "compBuf" in ALPHA
      and "ArrayList<Int>()" not in ALPHA)
check("giu nguyen tran 240 + alpha repair + tach nen",
      "DEFAULT_TARGET_MAX_PX = 240" in RESIZER
      and "StickerAlphaRepair.repair" in RESIZER
      and "removeBackgroundConsistent" in RESIZER)

# ---------- Harness Kotlin thật ----------

ANDROID_BUILD = pathlib.Path.home() / "workspace/.android-build"
GRADLE_LIB = ANDROID_BUILD / "gradle-8.7/lib"
JAVA = os.environ.get("MAKER_JAVA") or shutil.which("java") or (
    str(ANDROID_BUILD / "jdk17/bin/java")
    if (ANDROID_BUILD / "jdk17/bin/java").exists() else None)
TOOLS = pathlib.Path("/tmp/maker-tools")


def jar(env_name, *candidates):
    if os.environ.get(env_name):
        return os.environ[env_name]
    for c in candidates:
        if pathlib.Path(c).exists():
            return str(c)
    return None


KOTLINC_JAR = jar("MAKER_KOTLINC_JAR",
                  TOOLS / "kotlin-embeddable.jar",
                  GRADLE_LIB / "kotlin-compiler-embeddable-1.9.22.jar")
STDLIB_JAR = jar("MAKER_STDLIB_JAR",
                 TOOLS / "kotlin-stdlib.jar",
                 GRADLE_LIB / "kotlin-stdlib-1.9.22.jar")
TROVE_JAR = jar("MAKER_TROVE_JAR",
                TOOLS / "trove4j.jar",
                GRADLE_LIB / "trove4j-1.0.20200330.jar")
ANNOTATIONS_JAR = jar("MAKER_ANNOTATIONS_JAR",
                      TOOLS / "annotations.jar",
                      GRADLE_LIB / "annotations-24.0.1.jar")

REAL_GIFS = [
    ROOT / "sticker-pack-more-20261218/out/capoo/dethuong_capoo-053.gif",
    ROOT / "sticker-pack-more-20261218/out/capoo/dethuong_capoo-059.gif",
    ROOT / "gif-fix-work/loopy-out/buon_khoc-loopy.gif",
    ROOT / "gif-fix-work/giphy-tho/3og0IP3fFcOMIXrbuU.gif",
    ROOT / "gif-fix-work/tho-out/buon_nham-nho-tho.gif",
]


def main():
    missing = [str(p) for p in REAL_GIFS if not p.exists()]
    if missing:
        skip("harness GIF that", f"thieu file mau {missing}")
        return finish()
    if not (JAVA and KOTLINC_JAR and STDLIB_JAR):
        skip("harness Kotlin that", "thieu JDK/kotlinc embeddable")
        return finish()
    workdir = pathlib.Path(tempfile.mkdtemp(prefix="gif-prewarm-v39-"))
    # GIF tĩnh tổng hợp cho ca gifInfo animated=false.
    static_gif = workdir / "static.gif"
    try:
        from PIL import Image
        Image.new("RGBA", (64, 64), (255, 0, 0, 255)).save(static_gif)
    except Exception as e:
        skip("harness GIF that", f"thieu PIL tao GIF tinh: {e}")
        return finish()
    jar_path = workdir / "harness.jar"
    sources = [
        BASE / "stickers/AnimatedGifResizer.kt",
        BASE / "stickers/StickerAlphaRepair.kt",
        BASE / "stickers/AnimatedImage.kt",
        ROOT / "tests/kotlin/GifPrewarmV39Harness.kt",
    ]
    compile_cmd = [
        JAVA, "-cp",
        ":".join(x for x in (KOTLINC_JAR, STDLIB_JAR, TROVE_JAR,
                             ANNOTATIONS_JAR) if x),
        "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
        "-no-stdlib", "-cp", STDLIB_JAR, "-d", str(jar_path),
    ] + [str(s) for s in sources]
    r = subprocess.run(compile_cmd, capture_output=True, text=True)
    check("bien dich resizer+alpha+animated+harness Kotlin that",
          r.returncode == 0, (r.stdout + r.stderr)[-1200:])
    if r.returncode != 0:
        return finish()
    r = subprocess.run(
        [JAVA, "-cp", f"{jar_path}:{STDLIB_JAR}",
         "GifPrewarmV39HarnessKt"]
        + [str(p) for p in REAL_GIFS] + [str(static_gif)],
        capture_output=True, text=True)
    print(r.stdout, end="")
    if r.stderr.strip():
        print(r.stderr[-1200:])
    harness_pass = r.stdout.count("\nPASS ") + (
        1 if r.stdout.startswith("PASS ") else 0)
    harness_fail = r.stdout.count("\nFAIL ") + (
        1 if r.stdout.startswith("FAIL ") else 0)
    check(f"harness GIF that ({harness_pass} ca dat)",
          r.returncode == 0 and harness_fail == 0
          and harness_pass >= 25,
          f"rc={r.returncode} fail={harness_fail}")
    return finish()


def finish():
    print(f"RESULT passed={passed} failed={failed} skipped={skipped}")
    return 1 if failed else 0


if __name__ == "__main__":
    raise SystemExit(main())
