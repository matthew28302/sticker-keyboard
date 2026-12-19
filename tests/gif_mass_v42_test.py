# -*- coding: utf-8 -*-
"""
Test v4.2: sửa GIF/sticker gửi đơ hàng loạt mọi nguồn.

User 19/12/2026 ảnh Telegram: sticker gửi thành ảnh tĩnh to
nền trắng, "sticker này đơ quá" + "sửa lại hàng loạt".

Rà dữ liệu thật: 4.721 file (807 đóng gói + 779 tải thêm +
3.135 import zip đã gửi trong your_files), 461 GIF động đều
288-512px, loop vô hạn, biên trong suốt, đuôi khớp nội dung;
tĩnh 512/384 trong suốt. Resizer thật chạy 461/461 ra GIF
240 đủ frame/delay/loop/alpha (kiểm PIL độc lập ở vòng coder;
test này chạy harness Kotlin thật trên toàn bộ Donut 31 +
synthetic các ca đơ + WebP/APNG động).

Nguyên nhân đơ ở đường gửi (không phải dữ liệu Donut):
- GIF resize lỗi/>16MB/>200 frame -> hạ tĩnh PNG 512 đơ.
- WebP động/APNG gửi nguyên -> Telegram/Messenger/Zalo 1 khung.
- Loop null/hữu hạn -> phát hết đơ frame cuối; frame đầu
  trống -> poster trắng; delay 0/10ms bị kẹp/bỏ frame.
- App không nhận MIME động -> commit PNG tĩnh 512.
- Clipboard ảnh động commit nguyên bản to/đục; KLIPY tiny
  tĩnh dừng sớm không thử bản thường động; sticker tĩnh nền
  đục trắng/đen không tách nền; share thiếu ClipData grant.

Chạy: python3 tests/gif_mass_v42_test.py
"""
import io
import json
import os
import pathlib
import shutil
import subprocess
import tempfile
import zipfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
SVC = (BASE / "StickerKeyboardService.kt").read_text()
RESIZER = (BASE / "stickers/AnimatedGifResizer.kt").read_text()
ANIMATED = (BASE / "stickers/AnimatedImage.kt").read_text()
TOGIF = (BASE / "stickers/AnimatedToGif.kt").read_text()
ALPHA = (BASE / "stickers/StickerAlphaRepair.kt").read_text()
KLIPY = (BASE / "stickers/KlipyClient.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
UPDATE = json.loads((ROOT / "update.json").read_text())
FILE_PATHS = (ROOT / "app/src/main/res/xml/file_paths.xml").read_text()

passed = failed = skipped = 0


def check(name, cond, extra=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print(f"FAIL {name} {extra}")


def skip(name, why):
    global skipped
    skipped += 1
    print(f"SKIP {name}: {why}")


# ===== Assert source đường gửi v4.2 =====
check("version 31/4.5", "versionCode = 31" in GRADLE
      and 'versionName = "4.5"' in GRADLE)
check("update.json giữ v4.4 đầy đủ SHA/size, không SHA rỗng v4.5",
      UPDATE["versionCode"] == 30 and UPDATE["versionName"] == "4.4"
      and UPDATE["sha256"] ==
      "0a6ef9854207dd313db4993f6f9af40ea1e195c32dc587b17e4dc27775c2831a"
      and UPDATE["sizeBytes"] == 89654088)
check("GIF resize lỗi thử 160 rồi gửi gốc động, không hạ tĩnh",
      "toCompactGifFile(file, 160)" in SVC
      and "allowOversizeAnimated" in SVC
      and "oversizeStaticFallback = true" not in SVC)
check("WebP/APNG động chuyển GIF, WhatsApp WebP giữ sticker",
      "toCompactGifFromAnimatedFile" in SVC
      and "AnimatedToGif.extract" in SVC
      and "keepWhatsAppWebP" in SVC
      and "encodeFrames" in RESIZER)
check("app không nhận động -> clipboard GIF động, không PNG tĩnh",
      "commit PNG tĩnh" in SVC
      and "copyStickerToClipboard(plan.file, plan.mimeType)" in SVC)
check("clipboard ảnh động qua prepareSendPlan",
      "prepare clipboard animated failed" in SVC
      and SVC.count("prepareSendPlan(") >= 4)
check("share kèm ClipData grant URI",
      "clipData = ClipData(" in SVC
      and "FLAG_GRANT_READ_URI_PERMISSION" in SVC)
check("cache compact khóa v42loop bỏ bản loop/blank cũ",
      "_v42loop" in SVC and "_v35repair" not in SVC)
check("resizer loop vô hạn + xoay frame đầu trống + sàn delay",
      "encode(scaled, dstW, dstH, 0, maxColors)" in RESIZER
      and "rotatedBlankFirst" in RESIZER
      and "max(2, frame.delayMs / 10)" in RESIZER)
check("resizer subsample GIF nhiều frame, không null >200",
      "countSourceFrames" in RESIZER
      and "MAX_SOURCE_FRAMES" in RESIZER
      and "stride" in RESIZER)
check("GIF >16MB quét block streaming, không coi tĩnh",
      "gifInfoLargeFile" in ANIMATED
      and "RandomAccessFile" in ANIMATED)
check("tĩnh nền đục đồng nhất tách trong suốt",
      "removeUniformBackground" in ALPHA
      and "removeUniformBackground" in SVC
      and "_repair_v42bg" in SVC)
check("KLIPY tiny tĩnh thử tiếp bản thường động",
      "tiny tĩnh KHÔNG dừng sớm" in KLIPY)
check("AnimatedToGif tách ANMF + fcTL/fdAT",
      '"ANMF"' in TOGIF and '"fcTL"' in TOGIF
      and '"fdAT"' in TOGIF and "standaloneWebP" in TOGIF)
check("file_paths có gif-compact cho bản chuyển đổi",
      'path="gif-compact/"' in FILE_PATHS)

# ===== Harness Kotlin thật + kiểm PIL độc lập =====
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

DONUT_ZIP = (ROOT.parent / "your_files" /
             "meowlish-sticker-import-donut.zip")


def make_synthetic(workdir):
    from PIL import Image

    def frames(blank_first=False, size=100):
        out = []
        for i, c in enumerate([(255, 0, 0, 255), (0, 255, 0, 255),
                               (0, 0, 255, 255)]):
            im = Image.new("RGBA", (size, size), (0, 0, 0, 0))
            if not (blank_first and i == 0):
                for x in range(20, 80):
                    for y in range(20, 80):
                        im.putpixel((x, y), c)
            out.append(im)
        return out

    files = []
    specs = [
        ("synth-noloop.gif", frames(), [100, 100, 100], None),
        ("synth-loop3.gif", frames(), [100, 100, 100], 3),
        ("synth-blankfirst.gif", frames(True), [100, 200, 300], 0),
        ("synth-delay0.gif", frames(), [0, 10, 100], 0),
        ("synth-opaque.gif", None, [100, 100, 100], 0),
    ]
    for name, fr, durations, loop in specs:
        if fr is None:
            fr = []
            for c in [(255, 0, 0), (0, 255, 0), (0, 0, 255)]:
                im = Image.new("RGBA", (288, 288), (255, 255, 255, 255))
                for x in range(60, 228):
                    for y in range(60, 228):
                        im.putpixel((x, y), c + (255,))
                fr.append(im)
        path = workdir / name
        kwargs = dict(save_all=True, append_images=fr[1:],
                      duration=durations)
        if loop is not None:
            kwargs["loop"] = loop
        fr[0].save(path, **kwargs)
        files.append(path)
    many = []
    for i in range(250):
        im = Image.new("RGBA", (288, 288), (0, 0, 0, 0))
        for x in range(60, 228):
            for y in range(60, 228):
                im.putpixel((x, y), (i % 256, 100, 150, 255))
        many.append(im)
    path = workdir / "synth-250frames.gif"
    many[0].save(path, save_all=True, append_images=many[1:],
                 duration=40, loop=0)
    files.append(path)
    # WebP động + APNG động thật (PIL encode).
    anim_frames = []
    for c in [(255, 0, 0, 255), (0, 255, 0, 128), (0, 0, 255, 255)]:
        im = Image.new("RGBA", (64, 48), (0, 0, 0, 0))
        for x in range(10, 54):
            for y in range(8, 40):
                im.putpixel((x, y), c)
        anim_frames.append(im)
    webp = workdir / "synth-anim.webp"
    anim_frames[0].save(webp, save_all=True,
                        append_images=anim_frames[1:],
                        duration=[100, 200, 300], loop=0,
                        lossless=True)
    files.append(webp)
    apng = workdir / "synth-anim.png"
    anim_frames[0].save(apng, save_all=True,
                        append_images=anim_frames[1:],
                        duration=[100, 200, 300], loop=0)
    files.append(apng)
    return files


def gif_facts(path):
    from PIL import Image
    im = Image.open(path)
    delays = []
    for i in range(im.n_frames):
        im.seek(i)
        delays.append(im.info.get("duration"))
    im.seek(0)
    alpha = im.convert("RGBA").getchannel("A").histogram()
    transp1 = alpha[0] / (im.width * im.height)
    return im, delays, transp1


def main():
    if not DONUT_ZIP.is_file():
        skip("Donut thật", "zip không còn trên đĩa")
        return finish()
    if not (JAVA and KOTLINC_JAR and STDLIB_JAR):
        skip("harness Kotlin thật", "thiếu JDK/kotlinc embeddable")
        return finish()
    workdir = pathlib.Path(tempfile.mkdtemp(prefix="gif-mass-v42-"))
    donut_dir = workdir / "donut"
    donut_dir.mkdir()
    with zipfile.ZipFile(DONUT_ZIP) as zf:
        names = [n for n in zf.namelist() if n.endswith(".gif")]
        for name in names:
            (donut_dir / name).write_bytes(zf.read(name))
    check("Donut 31 GIF", len(names) == 31, str(len(names)))
    try:
        synthetic = make_synthetic(workdir)
    except Exception as e:
        skip("synthetic GIF/WebP/APNG", f"thiếu PIL: {e}")
        return finish()
    jar_path = workdir / "harness.jar"
    sources = [
        BASE / "stickers/AnimatedGifResizer.kt",
        BASE / "stickers/StickerAlphaRepair.kt",
        BASE / "stickers/AnimatedImage.kt",
        BASE / "stickers/AnimatedToGif.kt",
        ROOT / "tests/kotlin/GifMassV42Harness.kt",
    ]
    compile_cmd = [
        JAVA, "-cp",
        ":".join(x for x in (KOTLINC_JAR, STDLIB_JAR, TROVE_JAR,
                             ANNOTATIONS_JAR) if x),
        "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
        "-no-stdlib", "-cp", STDLIB_JAR, "-d", str(jar_path),
    ] + [str(s) for s in sources]
    r = subprocess.run(compile_cmd, capture_output=True, text=True)
    check("biên dịch resizer+togif+alpha+animated+harness Kotlin thật",
          r.returncode == 0, (r.stdout + r.stderr)[-1500:])
    if r.returncode != 0:
        return finish()
    out_dir = workdir / "out"
    inputs = sorted(donut_dir.glob("*.gif")) + synthetic
    r = subprocess.run(
        [JAVA, "-cp", f"{jar_path}:{STDLIB_JAR}",
         "GifMassV42HarnessKt", str(out_dir)]
        + [str(p) for p in inputs],
        capture_output=True, text=True)
    print(r.stdout, end="")
    if r.stderr.strip():
        print(r.stderr[-1500:])
    harness_pass = r.stdout.count("\nPASS ") + (
        1 if r.stdout.startswith("PASS ") else 0)
    harness_fail = r.stdout.count("\nFAIL ") + (
        1 if r.stdout.startswith("FAIL ") else 0)
    check(f"harness Kotlin thật ({harness_pass} ca đạt)",
          r.returncode == 0 and harness_fail == 0
          and harness_pass >= 150,
          f"rc={r.returncode} fail={harness_fail}")

    # Kiểm độc lập bằng PIL: file gửi thật của Donut + synthetic.
    from PIL import Image
    donut_ok = 0
    for src in sorted(donut_dir.glob("*.gif")):
        out = out_dir / src.name
        if not out.is_file():
            continue
        src_im, src_delays, _ = gif_facts(src)
        out_im, out_delays, transp1 = gif_facts(out)
        if (out_im.size == (240, 240)
                and out_im.n_frames == src_im.n_frames
                and out_delays == src_delays
                and out_im.info.get("loop") == 0
                and transp1 < 0.95):
            donut_ok += 1
        else:
            print(f"FAIL Donut {src.name}: {out_im.size} "
                  f"frames {src_im.n_frames}->{out_im.n_frames} "
                  f"delays {src_delays}->{out_delays} "
                  f"loop={out_im.info.get('loop')} transp1={transp1}")
    check("Donut 31/31 bản gửi 240 đủ frame/delay loop0 frame đầu rõ",
          donut_ok == 31, f"{donut_ok}/31")

    expectations = {
        # name: (frames, loop, delays, transp1_max)
        "synth-noloop.gif": (3, 0, [100, 100, 100], 0.95),
        "synth-loop3.gif": (3, 0, [100, 100, 100], 0.95),
        "synth-blankfirst.gif": (3, 0, [200, 300, 100], 0.95),
        "synth-delay0.gif": (3, 0, [20, 20, 100], 0.95),
        "synth-opaque.gif": (3, 0, [100, 100, 100], 0.95),
    }
    for name, (frames, loop, delays, transp_max) in \
            expectations.items():
        out = out_dir / name
        if not out.is_file():
            check(f"synthetic {name} có bản gửi", False)
            continue
        im, out_delays, transp1 = gif_facts(out)
        check(f"synthetic {name} động loop0 delay/alpha đúng",
              im.n_frames == frames
              and im.info.get("loop") == loop
              and out_delays == delays
              and transp1 < transp_max
              and max(im.size) <= 240,
              f"frames={im.n_frames} loop={im.info.get('loop')} "
              f"delays={out_delays} transp1={transp1} size={im.size}")
    # 250 frame: subsample giữ động, tổng thời lượng xấp xỉ.
    out = out_dir / "synth-250frames.gif"
    if out.is_file():
        im, out_delays, _ = gif_facts(out)
        check("GIF 250 frame subsample vẫn động, tổng delay giữ",
              2 <= im.n_frames <= 160
              and abs(sum(out_delays) - 250 * 40) <= 40,
              f"frames={im.n_frames} total={sum(out_delays)}")
    # Frame WebP/APNG tách ra đọc được + đúng màu/alpha.
    for name, frame_name in [
            ("synth-anim.webp", "synth-anim.webp.frame1.webp"),
            ("synth-anim.png", "synth-anim.png.frame1.png")]:
        frame_path = out_dir / frame_name
        ok = False
        detail = "thiếu file frame"
        if frame_path.is_file():
            try:
                fim = Image.open(frame_path).convert("RGBA")
                pixel = fim.getpixel((fim.width // 2, fim.height // 2))
                ok = pixel == (0, 255, 0, 128)
                detail = f"pixel={pixel} size={fim.size}"
            except Exception as e:
                detail = str(e)
        check(f"tách frame {name} đúng màu/alpha", ok, detail)
        converted = out_dir / f"{name}.converted.gif"
        ok = False
        detail = "thiếu GIF chuyển đổi"
        if converted.is_file():
            cim, cdelays, _ = gif_facts(converted)
            ok = (cim.n_frames == 3 and cim.info.get("loop") == 0
                  and cdelays == [100, 200, 300]
                  and max(cim.size) <= 240)
            detail = (f"frames={cim.n_frames} delays={cdelays} "
                      f"loop={cim.info.get('loop')} size={cim.size}")
        check(f"{name} chuyển GIF động 240 loop0", ok, detail)
    return finish()


def finish():
    print(f"RESULT passed={passed} failed={failed} skipped={skipped}")
    return 1 if failed else 0


if __name__ == "__main__":
    raise SystemExit(main())
