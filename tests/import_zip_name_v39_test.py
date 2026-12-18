# -*- coding: utf-8 -*-
"""
Test v3.9 mảng import sticker: nhập zip tự đặt tên nhóm theo
tên file zip (meowlish-sticker-import-mofusand.zip -> nhóm
Mofusand), không hỏi tên mỗi lần, nhớ tên nhóm gần nhất, trùng
tên gộp nhóm không ghi đè/nhân đôi sticker.

Chạy harness Kotlin THẬT (StickerImporter + StickerStore +
AnimatedImage biên dịch JVM với stub Android tối thiểu trong
tests/kotlin/import-stubs/; decode pixel giả lập thành công,
kiểm chứng cấu trúc ảnh + logic nhóm/dedup là code thật).
Thiếu JDK/kotlinc thì phần harness báo SKIP, assert source
vẫn chạy.
Chạy: python3 tests/import_zip_name_v39_test.py
"""
import os
import pathlib
import shutil
import subprocess
import tempfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
IMPORTER_KT = (BASE / "stickers/StickerImporter.kt").read_text()
STORE_KT = (BASE / "stickers/StickerStore.kt").read_text()
MAIN_KT = (BASE / "MainActivity.kt").read_text()
STRINGS = (ROOT / "app/src/main/res/values/strings.xml").read_text()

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


# ---------- Assert source: luồng import v3.9 ----------

check("co groupNameFromFileName suy ten nhom tu ten file zip",
      "fun groupNameFromFileName" in IMPORTER_KT
      and "TECHNICAL_TOKENS" in IMPORTER_KT)
check("nut zip mo picker thang, khong qua dialog dat ten",
      "R.id.btn_import_zip" in MAIN_KT
      and "askImportGroupName(zip = true)" not in MAIN_KT
      and "askImportGroupName(zip" not in MAIN_KT)
check("zip lay ten hien thi file roi suy ten nhom",
      "StickerImporter.ZipSource(displayNameOf(uri))" in MAIN_KT
      and "groupNameFromFileName(source.fileName)" in IMPORTER_KT
      and "OpenableColumns.DISPLAY_NAME" in MAIN_KT)
check("nho ten nhom gan nhat ben trong prefs",
      "import_last_group_name" in MAIN_KT
      and "rememberedImportGroup()" in MAIN_KT
      and "rememberImportGroup(result.groupName)" in MAIN_KT
      and "rememberImportGroup(it.groupName)" in MAIN_KT)
check("dialog anh le dien san ten da nho, khong phai mac dinh",
      "setText(rememberedImportGroup())" in MAIN_KT)
check("trung ten khac hoa/thuong gop mot nhom",
      "normalize(it.readText()) == wanted" in STORE_KT)
check("nhap lai cung zip khong nhan doi (bam file da co)",
      "seenHashes" in IMPORTER_KT
      and "existing.inputStream()" in IMPORTER_KT)
check("mo ta import noi ro nhom tu dat theo ten file zip",
      "nhóm tự đặt tên theo tên file zip" in STRINGS)

# ---------- Harness Kotlin thật ----------

TOOLS = pathlib.Path("/tmp/maker-tools")
JAVA = os.environ.get("MAKER_JAVA") or shutil.which("java") or next(
    (str(p) for p in TOOLS.glob("jdk*/bin/java")), None)
TROVE_JAR = os.environ.get("MAKER_TROVE_JAR") or (
    str(TOOLS / "trove4j.jar")
    if (TOOLS / "trove4j.jar").exists() else None)
ANNOTATIONS_JAR = os.environ.get("MAKER_ANNOTATIONS_JAR") or (
    str(TOOLS / "annotations.jar")
    if (TOOLS / "annotations.jar").exists() else None)
KOTLINC_JAR = os.environ.get("MAKER_KOTLINC_JAR") or (
    str(TOOLS / "kotlin-embeddable.jar")
    if (TOOLS / "kotlin-embeddable.jar").exists() else None)
STDLIB_JAR = os.environ.get("MAKER_STDLIB_JAR") or (
    str(TOOLS / "kotlin-stdlib.jar")
    if (TOOLS / "kotlin-stdlib.jar").exists() else None)


def main():
    if not (JAVA and KOTLINC_JAR and STDLIB_JAR):
        skip("harness Kotlin that", "thieu JDK/kotlinc embeddable")
        return finish()
    workdir = pathlib.Path(tempfile.mkdtemp(prefix="import-v39-"))
    jar = workdir / "harness.jar"
    sources = [
        BASE / "stickers/StickerImporter.kt",
        BASE / "stickers/StickerStore.kt",
        BASE / "stickers/AnimatedImage.kt",
        ROOT / "tests/kotlin/import-stubs/Context.kt",
        ROOT / "tests/kotlin/import-stubs/AndroidNet.kt",
        ROOT / "tests/kotlin/import-stubs/FileProvider.kt",
        ROOT / "tests/kotlin/import-stubs/BitmapFactory.kt",
        ROOT / "tests/kotlin/ImportZipNameV39Harness.kt",
    ]
    compile_cmd = [
        JAVA, "-cp",
        ":".join(x for x in (KOTLINC_JAR, STDLIB_JAR, TROVE_JAR,
                             ANNOTATIONS_JAR) if x),
        "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
        "-cp", STDLIB_JAR, "-d", str(jar),
    ] + [str(s) for s in sources]
    r = subprocess.run(compile_cmd, capture_output=True, text=True)
    check("bien dich StickerImporter+StickerStore+harness Kotlin that",
          r.returncode == 0, (r.stdout + r.stderr)[-1200:])
    if r.returncode != 0:
        return finish()
    r = subprocess.run(
        [JAVA, "-Djava.awt.headless=true", "-cp",
         f"{jar}:{STDLIB_JAR}", "ImportZipNameV39HarnessKt"],
        capture_output=True, text=True)
    print(r.stdout, end="")
    if r.stderr.strip():
        print(r.stderr[-1200:])
    harness_pass = r.stdout.count("\nPASS ") + (
        1 if r.stdout.startswith("PASS ") else 0)
    harness_fail = r.stdout.count("\nFAIL ") + (
        1 if r.stdout.startswith("FAIL ") else 0)
    check(f"harness import zip ({harness_pass} ca dat)",
          r.returncode == 0 and harness_fail == 0
          and harness_pass >= 35,
          f"rc={r.returncode} fail={harness_fail}")
    return finish()


def finish():
    print(f"RESULT passed={passed} failed={failed} skipped={skipped}")
    return 1 if failed else 0


if __name__ == "__main__":
    raise SystemExit(main())
