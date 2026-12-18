# -*- coding: utf-8 -*-
"""
Test v3.6: OTA chống cache update.json.

Bối cảnh: user v3.4 bấm Kiểm tra cập nhật báo bản mới chưa có
SHA-256 dù update.json trên main đã điền SHA v3.5
(44408c38..., sizeBytes 85261478, versionCode 21) và raw kiểm
khớp; raw header Cache-Control: max-age=300. Nguyên nhân khả
năng: bản update.json SHA rỗng push cùng code v3.5 trước khi
Release sẵn sàng bị CDN raw cache, app không chống cache nên
đọc phải bản cũ.

V3.6 sửa hai lớp: (1) app mỗi lần kiểm tra dùng URL update.json
có tham số duy nhất + header Cache-Control/Pragma/Expires
no-cache + tắt cache HttpURLConnection; (2) quy trình phát
hành không push update.json SHA rỗng cùng code nữa, giữ
update.json bản cũ đã điền SHA tới khi Release sẵn sàng rồi
mới push bản mới đã điền SHA. update.json vòng này giữ nguyên
v3.5 đã điền SHA, không ghi SHA rỗng cho v3.6.

Test này: rà mọi đường đọc update.json trong source (chỉ
UpdateManager.checkForUpdate, tự kiểm tra + bấm tay đều qua
đây), assert chống cache qua source, mirror tính duy nhất của
URL, update.json giữ v3.5 đã điền SHA, quy trình OTA_RELEASE,
manifest v3.6 một lô loại update.json, version 25/3.9 (v3.8).
Chạy: python3 tests/ota_cache_v36_test.py
"""
import itertools
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
UPDATE_KT = (BASE / "update/UpdateManager.kt").read_text()
MAIN_KT = (BASE / "MainActivity.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
OTA_DOC = (ROOT / "OTA_RELEASE.md").read_text()
STATUS = (ROOT / "STATUS.md").read_text()
MANIFEST_PY = (ROOT / "make_manifest_v36.py").read_text()
UPDATE_JSON = json.loads((ROOT / "update.json").read_text())
KT_FILES = {p.relative_to(BASE).as_posix(): p.read_text()
            for p in sorted(BASE.rglob("*.kt"))}

SHA_V38 = ("1352e860bb373c40efb4f0f7ad601400bf7e6948e60d5380c149fa19cf"
           "727504")

passed = failed = 0


def check(name, cond, extra=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print(f"FAIL {name} {extra}")


# ===== Version + update.json giữ v3.8 đã điền SHA =====
check("version 25/3.9", "versionCode = 25" in GRADLE
      and 'versionName = "3.9"' in GRADLE)
check("update.json giữ nguyên v3.8 đã điền SHA/size (v3.9 chưa release)",
      UPDATE_JSON["versionCode"] == 24
      and UPDATE_JSON["versionName"] == "3.8"
      and UPDATE_JSON["sha256"] == SHA_V38
      and UPDATE_JSON["sizeBytes"] == 85277833
      and "/v3.8/meowlish-keyboard-v3.8.apk"
      in UPDATE_JSON["apkUrl"]
      and UPDATE_JSON["releaseUrl"].endswith("/tag/v3.8"))
check("update.json không phải bản v3.9 SHA rỗng",
      UPDATE_JSON["versionName"] != "3.9"
      and UPDATE_JSON["sha256"] != ""
      and UPDATE_JSON["sizeBytes"] != 0)

# ===== Rà mọi đường đọc update.json: chỉ một đường duy nhất =====
# Mọi file Kotlin nhắc tới update.json / URL raw của nó.
readers = [rel for rel, text in KT_FILES.items()
           if "update.json" in text
           or "UPDATE_JSON_URL" in text
           or "freshUpdateJsonUrl" in text]
check("chỉ UpdateManager.kt đọc update.json",
      readers == ["update/UpdateManager.kt"], str(readers))
check("URL gốc raw repo chính thức giữ nguyên",
      '"https://raw.githubusercontent.com/matthew28302/"'
      in UPDATE_KT
      and '"sticker-keyboard/main/update.json"' in UPDATE_KT)
# httpGetBytes chỉ có một caller: checkForUpdate.
check("httpGetBytes một caller duy nhất trong checkForUpdate",
      UPDATE_KT.count("httpGetBytes(") == 2  # định nghĩa + 1 gọi
      and "fun checkForUpdate" in UPDATE_KT)
check_fn = UPDATE_KT[UPDATE_KT.index("fun checkForUpdate"):]
check_fn = check_fn[:check_fn.index("fun parseUpdateJson")]
check("checkForUpdate đọc bằng URL chống cache + noCache",
      "freshUpdateJsonUrl()" in check_fn
      and "noCache = true" in check_fn
      and "httpGetBytes(UPDATE_JSON_URL" not in UPDATE_KT)
check("tự kiểm tra + bấm tay đều qua UpdateManager.checkForUpdate",
      "UpdateManager.checkForUpdate(currentCode)" in MAIN_KT
      and "maybeAutoCheckUpdate" in MAIN_KT
      and MAIN_KT.count("checkForUpdate(manual = true)") >= 2
      and "checkForUpdate(manual = false)" in MAIN_KT)
check("MainActivity không tự fetch update.json",
      "update.json" not in MAIN_KT
      and "raw.githubusercontent" not in MAIN_KT)

# ===== Chống cache: URL duy nhất + header + tắt cache =====
check("freshUpdateJsonUrl: mili-giây + bộ đếm + nanoTime",
      "fun freshUpdateJsonUrl(): String" in UPDATE_KT
      and '"$UPDATE_JSON_URL?t=${System.currentTimeMillis()}"'
      in UPDATE_KT
      and "updateCheckCounter.incrementAndGet()" in UPDATE_KT
      and "System.nanoTime()" in UPDATE_KT
      and "AtomicLong" in UPDATE_KT)
check("header no-cache đủ Cache-Control/Pragma/Expires",
      '"Cache-Control"' in UPDATE_KT
      and '"no-cache, no-store, max-age=0"' in UPDATE_KT
      and '"Pragma", "no-cache"' in UPDATE_KT
      and '"Expires", "0"' in UPDATE_KT)
check("tắt cache HttpURLConnection khi noCache",
      "useCaches = false" in UPDATE_KT
      and "if (noCache)" in UPDATE_KT
      and "noCache: Boolean = false" in UPDATE_KT)
check("openConnection/httpGetBytes truyền cờ noCache",
      "openConnection(url, noCache = noCache)" in UPDATE_KT
      and "private fun openConnection(" in UPDATE_KT)
check("tải APK không chống cache (asset bất biến + kiểm SHA)",
      "openConnection(info.apkUrl)" in UPDATE_KT
      and "openConnection(info.apkUrl, noCache" not in UPDATE_KT)
check("ghi rõ nguyên nhân max-age=300 + bản SHA rỗng bị cache",
      "max-age=300" in UPDATE_KT
      and "SHA rỗng" in UPDATE_KT)

# Mirror logic URL: bộ đếm tăng dần bảo đảm duy nhất kể cả
# cùng mili-giây và đồng hồ lùi.
_counter = itertools.count(1)


def mirror_url(now_ms, nano):
    return (f"https://raw.githubusercontent.com/matthew28302/"
            f"sticker-keyboard/main/update.json"
            f"?t={now_ms}-{next(_counter)}-{nano}")


urls = [mirror_url(1_700_000_000_000, 12345) for _ in range(1000)]
check("mirror: 1000 URL cùng mili-giây/nanoTime vẫn duy nhất",
      len(set(urls)) == 1000
      and all(u.startswith(
          "https://raw.githubusercontent.com/matthew28302/"
          "sticker-keyboard/main/update.json?t=") for u in urls))
urls_back = [mirror_url(1_700_000_000_000 - i * 60_000, -i)
             for i in range(100)]
check("mirror: đồng hồ lùi vẫn duy nhất, không trùng URL trước",
      len(set(urls_back)) == 100
      and not set(urls_back) & set(urls))

# ===== Hồi quy kiểm chứng OTA giữ nguyên =====
check("bản mới thiếu SHA vẫn bị chặn tải",
      "SHA256_REGEX" in UPDATE_KT
      and "chưa có mã kiểm chứng SHA-256" in UPDATE_KT
      and "validateDownloadInfo(info)" in UPDATE_KT)
check("kiểm SHA/size/url allowlist/versionCode giữ nguyên",
      "isAllowedApkUrl" in UPDATE_KT
      and "info.sizeBytes !in 1..MAX_APK_BYTES" in UPDATE_KT
      and "versionCode <= currentVersionCode" in UPDATE_KT
      and "sha256Hex(part!!) != info.sha256" in UPDATE_KT)
check("không token/Authorization khi đọc update.json",
      "Authorization" not in UPDATE_KT)

# ===== Quy trình phát hành mới trong OTA_RELEASE.md =====
check("OTA_RELEASE: không push update.json SHA rỗng cùng code",
      "không bao giờ\npush `update.json` SHA rỗng cùng code nữa"
      in OTA_DOC
      or "không push `update.json` SHA rỗng cùng code"
      in OTA_DOC.replace("\n", " "))
check("OTA_RELEASE: giữ update.json bản cũ đã điền SHA",
      "giữ nguyên `update.json`" in OTA_DOC
      and "bản cũ đã điền SHA trên `main`" in OTA_DOC)
check("OTA_RELEASE: chỉ push bản mới đã điền SHA sau Release",
      "Chỉ khi Release + asset đã sẵn sàng mới cập nhật"
      in OTA_DOC
      and "push\n   riêng file này sau cùng" in OTA_DOC)
check("OTA_RELEASE: manifest loại update.json khi không đổi",
      "manifest loại\n   `update.json` nếu file không đổi"
      in OTA_DOC)
check("OTA_RELEASE: giải thích max-age=300 + app chống cache",
      "Cache-Control: max-age=300" in OTA_DOC
      and "useCaches = false" in OTA_DOC
      and "Pragma: no-cache" in OTA_DOC)
check("OTA_RELEASE: update.json hiện tại v3.8 đã điền, v3.9 giữ nguyên",
      "update.json` trên `main`/trên đĩa hiện tại là bản v3.8"
      in OTA_DOC
      and "không ghi SHA rỗng cho v3.9" in OTA_DOC)
check("OTA_RELEASE: bỏ quy trình mẫu SHA rỗng cũ",
      "mẫu hiện tại ghi v3.3" not in OTA_DOC
      and "`sha256` rỗng/`sizeBytes`\n0: app v3.3" not in OTA_DOC)

# ===== STATUS + manifest v3.6 một lô, loại update.json =====
check("STATUS có mục v3.6 chống cache chưa push/build",
      "v3.6 — OTA chống cache update.json" in STATUS
      and "CHƯA push/build/release" in STATUS
      and "freshUpdateJsonUrl" in STATUS
      and "max-age=300" in STATUS)
check("STATUS ghi giới hạn app cũ chờ cache + chưa máy thật",
      "chỉ\n  giúp các lần kiểm tra từ v3.6 trở đi" in STATUS
      or "từ v3.6 trở đi" in STATUS)
check("manifest v3.6 loại update.json, không workflow",
      '"update.json" in FILES' in MANIFEST_PY  # assert chặn
      and '"update.json",' not in MANIFEST_PY
      and ".github/workflows" in MANIFEST_PY)  # docstring cấm
for rel in ["STATUS.md", "OTA_RELEASE.md", "app/build.gradle.kts",
            "update/UpdateManager.kt",
            "tests/ota_cache_v36_test.py",
            "make_manifest_v36.py"]:
    check(f"manifest gồm {rel}", rel in MANIFEST_PY)
manifest_files = re.findall(r'^\s+"([^"]+)",?$', MANIFEST_PY,
                            flags=re.M)
# Hai entry đường dẫn nối chuỗi bị regex tách; chỉ kiểm phần
# còn lại tồn tại thật và không có update.json/workflow.
plain = [f for f in manifest_files
         if not f.endswith("/") and f != "update/UpdateManager.kt"]
check("mọi entry manifest (không nối chuỗi) tồn tại thật",
      all((ROOT / f).is_file() for f in plain
          if "/" in f or f.endswith((".md", ".py", ".kts"))),
      str(plain))
check("manifest không entry workflow/update.json",
      not any(f.startswith(".github/") for f in manifest_files)
      and "update.json" not in manifest_files)

print(f"ota_cache_v36_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
