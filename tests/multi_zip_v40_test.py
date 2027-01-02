# -*- coding: utf-8 -*-
"""
Test v4.0 (tester độc lập): import NHIỀU file zip cùng lúc.

Yêu cầu: chọn nhiều zip một lần, mỗi file là một nhóm sticker
riêng tự tên theo tên file, tiến độ/lỗi từng file không chặn
file khác, trùng thì gộp không nhân đôi.

Hai tầng kiểm:
1. Harness Kotlin THẬT (tests/kotlin/multi_zip_v40_harness.kt)
   biên dịch StickerImporter + StickerStore + AnimatedImage
   (stub Android tối thiểu như v3.9) và chạy vòng lặp nhiều zip
   trên zip THẬT dựng từ sticker thật trong ~/workspace/
   your_files/: 3 zip hợp lệ -> 3 nhóm đúng tên/số; zip hỏng/
   rỗng/không phải zip/thư mục xen giữa -> file khác vẫn qua,
   không nhóm rỗng; nhập lại cùng zip + chọn trùng một file
   trong cùng lượt -> không nhân đôi; trùng tên (1) gộp thêm
   sticker mới; tên gần giống tách nhóm riêng; trùng slug
   (tên dài cắt 32) giữ hai nhóm; GIF giữ nguyên byte; tên file
   có (1), khoảng trắng, dấu gạch dưới/gạch ngang, tiền tố
   meowlish-sticker-import-.
2. Assert source/UI contract v4.0: picker zip chọn nhiều
   (OpenMultipleDocuments), vòng lặp từng URI suy tên nhóm theo
   từng file, lỗi từng file bắt riêng, tiến độ + tổng kết,
   refresh UI/cache, versionCode 26/versionName 4.0. Tầng này
   FAIL khi coder chưa xong v4.0 — đó là tín hiệu đúng, chạy
   lại file này sau khi coder xong để xác nhận.

Chạy: python3 tests/multi_zip_v40_test.py
"""
import base64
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

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
YOUR_FILES = pathlib.Path.home() / "workspace/your_files"
MAIN_KT = (BASE / "MainActivity.kt").read_text()
IMPORTER_KT = (BASE / "stickers/StickerImporter.kt").read_text()
STORE_KT = (BASE / "stickers/StickerStore.kt").read_text()
STRINGS = (ROOT / "app/src/main/res/values/strings.xml").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
SERVICE_KT = (BASE / "StickerKeyboardService.kt").read_text()
CATALOG_KT = (BASE / "stickers/StickerPackCatalog.kt").read_text()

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


# ---------- Tầng 2: source/UI contract v4.0 ----------


def launcher_segment(var):
    """Đoạn định nghĩa launcher `var` trong MainActivity."""
    m = re.search(rf"val\s+{re.escape(var)}\b", MAIN_KT)
    if not m:
        return ""
    return MAIN_KT[m.start():m.start() + 900]


def zip_picker_is_multi():
    """Launcher được launch với mime zip phải là chọn nhiều."""
    evidence = []
    ok = False
    for m in re.finditer(r"(\w+)\.launch\(", MAIN_KT):
        window = MAIN_KT[m.start():m.start() + 400]
        if "application/zip" not in window and \
                "x-zip" not in window:
            continue
        seg = launcher_segment(m.group(1))
        multi = "OpenMultipleDocuments" in seg
        single = bool(re.search(r"OpenDocument\(\)", seg))
        evidence.append(
            f"{m.group(1)}: multi={multi} single={single}")
        ok = ok or (multi and not single)
    return ok, "; ".join(evidence) or "khong thay launch mime zip"


def source_contract():
    m_code = re.search(r"versionCode\s*=\s*(\d+)", GRADLE)
    m_name = re.search(r'versionName\s*=\s*"([^"]+)"', GRADLE)
    check("versionCode 68 / versionName 7.12",
          bool(m_code and m_name)
          and m_code.group(1) == "68"
          and m_name.group(1) == "7.12",
          f"hien tai code={m_code.group(1) if m_code else '?'} "
          f"name={m_name.group(1) if m_name else '?'}")

    ok, ev = zip_picker_is_multi()
    check("picker zip chon nhieu file (OpenMultipleDocuments)",
          ok, ev)

    both = MAIN_KT + "\n" + IMPORTER_KT
    loop = re.search(
        r"for\s*\([^)]*\bin\s+uris\b|uris\s*\.\s*"
        r"(forEach|map|forEachIndexed|mapIndexed)\b|"
        r"for\s*\([^)]*\bin\s+sources\b|sources\s*\.\s*"
        r"(forEach|forEachIndexed)\b",
        both)
    check("vong lap tung URI/file khi import nhieu zip",
          bool(loop),
          "khong thay for/forEach tren uris/sources")
    per_file_name = re.search(
        r"groupNameFromFileName\(\s*displayNameOf\(\s*\w+\s*\)\s*\)",
        MAIN_KT) or re.search(
        r"groupNameFromFileName\(\s*\w+\.(fileName|name)\s*\)|"
        r"groupNameFromFileName\(\s*\w*(name|Name)\w*\s*\)",
        IMPORTER_KT)
    check("ten nhom suy rieng theo tung file zip",
          bool(per_file_name),
          "khong thay groupNameFromFileName(displayNameOf(<uri>))")

    # Lỗi từng file bắt riêng: try/catch nằm trong vùng vòng lặp
    # nhiều file (MainActivity) hoặc hàm import nhiều file của
    # StickerImporter, không phải một try bao cả lượt.
    region = ""
    if loop:
        region = both[loop.start():loop.start() + 3500]
    check("loi tung file duoc bat rieng trong vong lap",
          "try" in region and "catch" in region,
          "vung vong lap khong co try/catch rieng tung file")

    progress = re.search(
        r"ProgressBar|setProgress|import\w*[Pp]rogress|"
        r"onProgress|import_zip_progress|"
        r"[Đđ]ang nhập|importing", MAIN_KT + STRINGS)
    check("co tien do import nhieu zip (progress/dang nhap x/y)",
          bool(progress), "khong thay progress/dang nhap")
    summary = re.search(
        r"import\w*(multi|summary|done_multi|result)|"
        r"import_zip_summary|zipSummaryText|MultiZipResult|"
        r"(thành công|thất bại)[^<]{0,80}(nhóm|file|zip)|"
        r"(nhóm|file|zip)[^<]{0,80}(thành công|thất bại|lỗi)",
        MAIN_KT + STRINGS)
    check("co tong ket sau import nhieu zip (thanh cong/loi)",
          bool(summary), "khong thay tong ket nhieu file/nhom")

    check("refresh danh sach nhom sau import (UI)",
          "refreshImportGroups()" in MAIN_KT)
    check("cache ban phim tu bo qua myStickersSignature",
          "fun myStickersSignature" in STORE_KT
          and "IMPORTED_DIR" in STORE_KT)
    check("chuoi mo ta noi chon nhieu zip",
          bool(re.search(r"nhiều[^<]{0,60}(zip|\.zip)", STRINGS))
          or bool(re.search(r"(zip|\.zip)[^<]{0,40}nhiều",
                            STRINGS)),
          "strings chua noi chon nhieu file zip")


# ---------- Nhóm theo tên bộ, bỏ chip cảm xúc (v4.0 bổ sung) ----------

EMOTION_LABELS = [
    "Cười / hài", "Dễ thương", "Yêu thương", "Buồn / khóc",
    "Giận", "Sốc / ngạc nhiên", "Ngủ / mệt", "Suy nghĩ",
    "Ngầu", "Chào / OK", "Ăn uống", "Đi làm / học",
    "Chúc mừng", "Kèm chữ",
]


def fun_region(source, name, next_name=None):
    start = source.find(f"fun {name}")
    if start < 0:
        return ""
    if next_name:
        end = source.find(f"fun {next_name}", start + 1)
        if end > start:
            return source[start:end]
    return source[start:start + 6000]


def grouping_contract():
    # v4.4: chip cha/con drill-down từ catalog hợp nhất thay
    # chip phẳng từng bộ; lọc bộ theo catalog đã gộp/dedupe.
    chips = fun_region(SERVICE_KT, "buildStickerChips",
                       "styleStickerChips") + SERVICE_KT
    filt = fun_region(SERVICE_KT, "buildCatalogIfNeeded",
                      "ensureSelection")
    # Chỉ soi đường chip/lọc sticker: gợi ý emoji nội bộ vẫn
    # dùng khóa biểu cảm trong tên file (EmojiCatalog) là được,
    # không phải chip cảm xúc trên UI.
    emotion_in_chips = [x for x in EMOTION_LABELS if x in chips]
    check("chip tab Sticker khong con nhan cam xuc",
          bool(chips) and not emotion_in_chips
          and "GROUP_LABELS" not in chips
          and "groupLabel" not in chips,
          f"con={emotion_in_chips}")
    # v6.4: chip phang mot cap tu catalog hop nhat, khong drill-down.
    check("chip phang theo catalog hop nhat dong goi+tai+import",
          "parentsPresent()" in chips
          and "childrenOf(parent.id)" in chips
          and "ChipLevel" not in SERVICE_KT
          and "itemsForSelection" in SERVICE_KT)
    check("loc chon bo: catalog gop canonical Bubu/Mochi/AI, "
          "khong lan bo khac",
          "StickerGroups.canonicalPack" in filt
          and "bundledPackOf" in filt
          and "GROUP_LABELS" not in filt)
    # Yêu cầu tester ghi rõ bỏ cả chip "Tất cả" ở hàng lọc này;
    # nếu còn, báo FAIL để parent/user chốt (nó là lọc tất cả
    # bộ, không phải cảm xúc).
    check("khong con chip Tat ca o hang loc tab Sticker",
          '"Tất cả"' not in chips and '"all"' not in chips,
          "chip Tat ca van con (loc moi bo, khong phai cam xuc)")
    # v4.5: tab Của tôi chỉ bộ import/tự tạo (MINE_PARENT_ID).
    check("tab Cua toi chi bo import cua catalog hop nhat",
          "StickerGroups.MINE_PARENT_ID" in SERVICE_KT
          and "mineGroupOf" in SERVICE_KT)
    check("mo ta bo tai them noi chip ten bo, khong chip bieu cam",
          "chip tên bộ" in STRINGS
          and "chip biểu cảm" not in STRINGS)
    # Catalog bộ tải thêm: tên bộ duy nhất, không trống, không
    # trùng nguyên văn tên cảm xúc (vd "Cặp đôi yêu thương" là
    # tên bộ thật, chỉ chứa chữ yêu thương nên được), số lượng
    # khớp tổng phân bổ nội bộ.
    packs = re.findall(
        r'id = "([^"]+)",\s*name = "([^"]+)",.*?'
        r'count = (\d+),',
        CATALOG_KT, re.S)
    names = [p[1] for p in packs]
    counts_ok = all(int(p[2]) > 0 for p in packs)
    check(f"catalog {len(packs)} bo tai them: ten duy nhat, "
          "khong ten cam xuc, so luong khop",
          len(packs) >= 10 and len(names) == len(set(names))
          and all(n.strip() for n in names)
          and not any(n in EMOTION_LABELS for n in names)
          and counts_ok,
          f"names={names}")
    # Số sticker từng bộ tải thêm khớp zip thật trong repo
    # (webp trong sticker-packs/<id>.zip.b64, trừ meta json).
    zip_counts_ok = True
    zip_detail = []
    for pid, _name, count in packs:
        zpath = ROOT / "sticker-packs" / f"{pid}.zip.b64"
        if not zpath.exists():
            zip_counts_ok = False
            zip_detail.append(f"{pid}:thieu-zip")
            continue
        with zipfile.ZipFile(io.BytesIO(
                base64.b64decode(zpath.read_bytes()))) as z:
            webp = sum(1 for i in z.infolist()
                       if i.filename.endswith(".webp"))
        if webp != int(count):
            zip_counts_ok = False
            zip_detail.append(f"{pid}:catalog={count},zip={webp}")
    check("so sticker 15 bo tai them khop zip that trong repo",
          zip_counts_ok, "; ".join(zip_detail))
    # Dữ liệu đóng gói thật: asset khớp manifest, bộ AI gen
    # đếm từ nguồn manifest để đối chiếu harness.
    manifest = json.loads(
        (ROOT / "sticker-pack-v30/manifest.json").read_text())
    asset_names = sorted(
        p.name.removesuffix(".b64") for p in
        (ROOT / "app/src/main/assets/stickers-b64")
        .glob("pack30_*.webp.b64"))
    # Manifest v30 la tap con lich su; asset dong goi da
    # them bo moi sau v4.4 nen khong khoa cung tong so.
    check("asset dong goi chua du manifest v30",
          len(asset_names) >= len(manifest)
          and set(x["file"] for x in manifest)
          <= set(asset_names),
          f"assets={len(asset_names)} manifest={len(manifest)}")
    ai_count = sum(1 for x in manifest
                   if "AI-gen" in x.get("source", ""))
    print(f"INFO bo AI gen theo manifest: {ai_count} sticker")
    return asset_names, ai_count


# ---------- Tầng 1: harness Kotlin với zip thật ----------

TOOLS = pathlib.Path("/tmp/maker-tools")
ANDROID_BUILD = pathlib.Path.home() / "workspace/.android-build"


def find_tool(env, *candidates):
    if os.environ.get(env):
        return os.environ[env]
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


def real_entries(zip_name, ext, count, start=0):
    """Lấy `count` sticker thật (hash khác nhau) từ zip thật."""
    path = YOUR_FILES / zip_name
    out, seen = [], set()
    with zipfile.ZipFile(path) as z:
        for info in z.infolist():
            if info.is_dir() or not info.filename.lower() \
                    .endswith(ext):
                continue
            data = z.read(info.filename)
            digest = hashlib.sha256(data).hexdigest()
            if digest in seen:
                continue
            seen.add(digest)
            out.append((pathlib.Path(info.filename).name, data))
    return out[start:start + count]


def write_zip(path, entries):
    path.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as z:
        for name, data in entries:
            z.writestr(name, data)


def build_fixture(fixture):
    sanrio = real_entries(
        "meowlish-sticker-import-sanrio.zip", ".png", 10)
    hamster = real_entries(
        "meowlish-sticker-import-hamster.zip", ".png", 10)
    vit = real_entries(
        "meowlish-sticker-import-vit-trang-heo-hong.zip",
        ".png", 4)
    chiikawa = real_entries(
        "meowlish-sticker-import-chiikawa.zip", ".png", 4)
    mofusand = real_entries(
        "meowlish-sticker-import-mofusand.zip", ".png", 3)
    loopy_gif = real_entries(
        "meowlish-sticker-gif-loopy-hong.zip", ".gif", 3)
    peach = real_entries(
        "meowlish-sticker-import-peach-goma.zip", ".png", 3)
    bubu = real_entries(
        "meowlish-sticker-import-bubu-dudu-them.zip", ".png", 3)
    for label, entries, want in [
            ("sanrio", sanrio, 10), ("hamster", hamster, 10),
            ("vit", vit, 4), ("chiikawa", chiikawa, 4),
            ("mofusand", mofusand, 3), ("loopy gif", loopy_gif, 3),
            ("peach", peach, 3), ("bubu", bubu, 3)]:
        check(f"sticker that {label}: du {want} file khac nhau",
              len(entries) == want, f"lay duoc {len(entries)}")

    manifest = []

    def add(batch, filename, entries, imported, group,
            error=0):
        write_zip(fixture / batch / filename, entries)
        manifest.append((batch, filename, imported, group, error))

    # Batch 1: 3 zip hợp lệ khác nhau -> 3 nhóm đúng tên/số.
    add("b1_3zip", "meowlish-sticker-import-sanrio.zip",
        sanrio[:6], 6, "Sanrio")
    add("b1_3zip", "hamster.zip", hamster[:5], 5, "Hamster")
    add("b1_3zip", "vit trang heo hong.zip", vit, 4,
        "Vit Trang Heo Hong")

    # Batch 2: hỏng/rỗng/không phải zip/thư mục xen giữa.
    add("b2_hong", "meowlish-sticker-import-chiikawa.zip",
        chiikawa, 4, "Chiikawa")
    broken = fixture / "b2_hong/hong-khong-phai-zip.zip"
    broken.parent.mkdir(parents=True, exist_ok=True)
    broken.write_bytes("day khong phai file zip".encode())
    manifest.append(("b2_hong", broken.name, -1, "-", 1))
    add("b2_hong", "rong.zip", [], -1, "-", 1)
    corrupt_png = bytearray(sanrio[0][1])
    for i in range(100, min(200, len(corrupt_png))):
        corrupt_png[i] ^= 0xFF
    add("b2_hong", "anh-hong.zip",
        [("hong.png", bytes(corrupt_png))], -1, "-", 1)
    (fixture / "b2_hong/thu-muc.zip").mkdir(
        parents=True, exist_ok=True)
    manifest.append(("b2_hong", "thu-muc.zip", -1, "-", 1))
    add("b2_hong", "meowlish-sticker-import-mofusand (1).zip",
        mofusand, 3, "Mofusand")

    # Batch 3: nhập lại đúng 3 zip batch 1 -> không nhân đôi.
    for filename, entries, group in [
            ("meowlish-sticker-import-sanrio.zip", sanrio[:6],
             "Sanrio"),
            ("hamster.zip", hamster[:5], "Hamster"),
            ("vit trang heo hong.zip", vit, "Vit Trang Heo Hong")]:
        add("b3_nhap_lai", filename, entries, 0, group)

    # Batch 4: trùng tên (1) gộp thêm mới, chọn trùng cùng lượt,
    # tên gần giống tách nhóm riêng.
    overlap = sanrio[:3] + sanrio[6:8]
    add("b4_trung_gop", "Sanrio (1).zip", overlap, 2, "Sanrio")
    manifest.append(
        ("b4_trung_gop", "Sanrio (1).zip", 0, "Sanrio", 0))
    add("b4_trung_gop", "sanrio-them.zip", sanrio[8:10], 2,
        "Sanrio Them")

    # Batch 5: GIF giữ nguyên + tên khoảng trắng/gạch/(2)/gạch dưới.
    add("b5_gif_ten", "meowlish-sticker-import-loopy-hong.zip",
        loopy_gif, 3, "Loopy Hong")
    add("b5_gif_ten", "Peach Goma - them (2).zip", peach, 3,
        "Peach Goma Them")
    add("b5_gif_ten", "bubu_dudu.zip", bubu, 3, "Bubu Dudu")

    # Batch 6: hai tên khác nhau trùng slug sau cắt 32 ký tự.
    long_base = "abcdefghijklmnopqrstuvwxyz0123456789"
    add("b6_slug", f"{long_base}-alpha.zip", hamster[5:7], 2,
        "Abcdefghijklmnopqrstuvwxyz0123456789 Alpha")
    add("b6_slug", f"{long_base}-beta.zip", hamster[7:10], 3,
        "Abcdefghijklmnopqrstuvwxyz0123456789 Beta")

    (fixture / "manifest.tsv").write_text(
        "\n".join("\t".join(map(str, row)) for row in manifest)
        + "\n")
    expected_groups = [
        ("Sanrio", 8, 0), ("Hamster", 5, 0),
        ("Vit Trang Heo Hong", 4, 0), ("Chiikawa", 4, 0),
        ("Mofusand", 3, 0), ("Sanrio Them", 2, 0),
        ("Loopy Hong", 3, 3), ("Peach Goma Them", 3, 0),
        ("Bubu Dudu", 3, 0),
        ("Abcdefghijklmnopqrstuvwxyz0123456789 Alpha", 2, 0),
        ("Abcdefghijklmnopqrstuvwxyz0123456789 Beta", 3, 0),
    ]
    (fixture / "expected_groups.tsv").write_text(
        "\n".join("\t".join(map(str, row))
                  for row in expected_groups) + "\n")
    (fixture / "expected_gif_hashes.txt").write_text(
        "\n".join(hashlib.sha256(data).hexdigest()
                  for _, data in loopy_gif) + "\n")


def harness(asset_names, ai_count):
    if not (JAVA and KOTLINC_JAR and STDLIB_JAR):
        skip("harness Kotlin that", "thieu JDK/kotlinc embeddable")
        return
    workdir = pathlib.Path(tempfile.mkdtemp(prefix="multi-zip-v40-"))
    fixture = workdir / "fixture"
    fixture.mkdir(parents=True)
    build_fixture(fixture)
    (fixture / "bundled_names.txt").write_text(
        "\n".join(asset_names) + "\n")
    jar = workdir / "harness.jar"
    sources = [
        BASE / "stickers/StickerImporter.kt",
        BASE / "stickers/StickerStore.kt",
        BASE / "stickers/LegacyImportedManifest.kt",
        BASE / "stickers/AnimatedImage.kt",
        ROOT / "tests/kotlin/import-stubs/Context.kt",
        ROOT / "tests/kotlin/import-stubs/AndroidNet.kt",
        ROOT / "tests/kotlin/import-stubs/FileProvider.kt",
        ROOT / "tests/kotlin/import-stubs/BitmapFactory.kt",
        ROOT / "tests/kotlin/multi_zip_v40_harness.kt",
    ]
    compile_cmd = [
        JAVA, "-cp",
        ":".join(x for x in (KOTLINC_JAR, STDLIB_JAR, TROVE_JAR,
                             ANNOTATIONS_JAR) if x),
        "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
        "-cp", STDLIB_JAR, "-d", str(jar),
    ] + [str(s) for s in sources]
    r = subprocess.run(compile_cmd, capture_output=True, text=True)
    check("bien dich StickerImporter+StickerStore+harness v4.0",
          r.returncode == 0, (r.stdout + r.stderr)[-1500:])
    if r.returncode != 0:
        return
    r = subprocess.run(
        [JAVA, "-Djava.awt.headless=true", "-cp",
         f"{jar}:{STDLIB_JAR}", "Multi_zip_v40_harnessKt",
         str(fixture)],
        capture_output=True, text=True)
    print(r.stdout, end="")
    if r.stderr.strip():
        print(r.stderr[-1500:])
    harness_pass = r.stdout.count("\nPASS ") + (
        1 if r.stdout.startswith("PASS ") else 0)
    harness_fail = r.stdout.count("\nFAIL ") + (
        1 if r.stdout.startswith("FAIL ") else 0)
    pack_counts = {}
    for line in r.stdout.splitlines():
        if line.startswith("PACKCOUNT "):
            pid, label, count = line[10:].split("\t")
            pack_counts[pid] = (label, int(count))
    print("INFO phan bo bo dong goi:", pack_counts)
    check("tong sticker theo bo = tong asset, moi bo co sticker",
          sum(c for _, c in pack_counts.values())
          == len(asset_names)
          and all(c > 0 for _, c in pack_counts.values()),
          f"packs={pack_counts}")
    # v4.4: 6 bộ AI đóng gói (Meowlish AI 108 + 5 bộ AI mới
    # 203) tổng khớp số AI-gen trong manifest.
    ai_packs = ["meowlish-ai", "ai-capybara-chill",
                "ai-shiba-corgi", "ai-meo-van-phong",
                "ai-dong-vat", "ai-dai-duong"]
    check(f"6 bo AI dung {ai_count} sticker AI gen "
          "theo manifest, khong lan sticker nguon khac",
          sum(pack_counts.get(p, ("", 0))[1] for p in ai_packs)
          == ai_count,
          f"thuc te={[pack_counts.get(p) for p in ai_packs]}")
    check(f"harness import nhieu zip that ({harness_pass} ca dat)",
          r.returncode == 0 and harness_fail == 0
          and harness_pass >= 40,
          f"rc={r.returncode} fail={harness_fail}")


def main():
    source_contract()
    asset_names, ai_count = grouping_contract()
    harness(asset_names, ai_count)
    print(f"RESULT passed={passed} failed={failed} "
          f"skipped={skipped}")
    return 1 if failed else 0


if __name__ == "__main__":
    raise SystemExit(main())
