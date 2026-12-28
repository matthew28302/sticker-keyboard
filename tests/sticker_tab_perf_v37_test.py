# -*- coding: utf-8 -*-
"""
Test v3.7: sửa lag chuyển tab Sticker <-> Của tôi.

User báo 19:50 18/12/2026 chuyển từ sticker qua sticker của tôi
bị lag. Nguyên nhân đo/mô phỏng:
- Tab Sticker 807 đóng gói + 779 tải thêm = 1.586 mục, tab Của
  tôi vài trăm mục nhập (4 bộ crawl thật: 348 file/44MB, 74 GIF
  320-512px). Hai danh sách rời nhau nên DiffUtil Myers trên
  luồng chính chạy ~568 nghìn phép so areItemsSame, mỗi phép cũ
  cấp phát 2 chuỗi stableKey ("file:" + absolutePath) = ~1,13
  triệu chuỗi cấp phát cho một lần chuyển tab.
- Hàng chip bị dựng lại mỗi lần chuyển (signature bundled/mine
  khác nhau): ~23 Button + 5 drawable/chip + quét groupOf
  1.631+348 mục tính nhóm hiện diện.
- Cache Của tôi bị xóa mỗi onWindowShown nên lần chuyển đầu
  tiên luôn quét đĩa lại; sắp xếp gọi lastModified() stat đĩa ở
  mỗi phép so sánh; downloadedPacksSignature liệt kê tới 779
  tên file trên luồng chính mỗi lần bàn phím hiện.
- Glide DiskCacheStrategy.ALL sao chép file gốc (tới 44MB bộ
  nhập) vào disk cache khi cuộn.

Sửa: DiffUtil chỉ khi chồng lấp nhiều + đủ nhỏ, còn lại thay
thẳng; stableKey/signature tính một lần ở luồng nền; cache
thumbnail RESOURCE + transition(DrawableTransitionOptions()
.dontTransition()) (KHÔNG dontAnimate: Glide 4.16 dontAnimate
tắt decoder động, preview GIF/WebP đứng hình khung đầu; Glide
v4 không crossfade mặc định; dontTransition là method của
TransitionOptions, không phải RequestBuilder — gọi thẳng trên
request làm CI run 50303416116 Unresolved reference) + preload
20 mục
từ vị trí cuộn đã nhớ của tab còn lại sau 350ms; cache hàng
chip + tập nhóm riêng từng tab + lọc Của
tôi; style chip/tab bỏ qua khi không đổi; nhớ cuộn từng tab;
cache Của tôi đối chiếu dấu hiệu thư mục ở nền thay vì xóa mỗi
lần hiện; khóa sắp xếp tính một lần; signature bộ tải thêm
không liệt kê file; pool holder 24; pause Glide khi fling.
File gửi không đổi: GIF động vẫn thu 240px trong suốt giữ
chuyển động (v3.4/v3.5), sticker tĩnh giữ dáng nét.

Số mô phỏng là đếm thao tác suy từ code + đo Python minh họa,
không phải đo máy thật (máy thật user/tester kiểm).
Chạy: python3 tests/sticker_tab_perf_v37_test.py
"""
import json
import pathlib
import sys
import time

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
SVC = (BASE / "StickerKeyboardService.kt").read_text()
ADAPTER = (BASE / "stickers/StickerAdapter.kt").read_text()
STORE = (BASE / "stickers/StickerStore.kt").read_text()
PLANNER = (BASE / "stickers/StickerSendPlanner.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
STATUS = (ROOT / "STATUS.md").read_text()
UPDATE_JSON = json.loads((ROOT / "update.json").read_text())
MANIFEST_PY = (ROOT / "make_manifest_v37.py").read_text()

passed = failed = 0


def check(name, cond, extra=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name, extra)


# ===== Mô phỏng DiffUtil cũ vs thay thẳng mới =====
def myers_probes(n, m):
    """Đếm phép so areItemsSame của Myers greedy (họ thuật toán
    DiffUtil) cho hai danh sách rời nhau n x m."""
    v = {1: 0}
    probes = 0
    for d in range(n + m + 1):
        for k in range(-d, d + 1, 2):
            if k == -d or (k != d and v.get(k - 1, 0) < v.get(k + 1, 0)):
                x = v.get(k + 1, 0)
            else:
                x = v.get(k - 1, 0) + 1
            y = x - k
            while x < n and y < m:
                probes += 1
                break  # rời nhau: không bao giờ khớp
            v[k] = x
            if x >= n and y >= m:
                return probes
    return probes


def should_use_diff(old, new):
    """Mirror StickerAdapter.shouldUseDiff (kèm chặn đảo thứ tự:
    đa số mục chung phải còn gần vị trí cũ, lệch <=16)."""
    if not old or not new:
        return False
    if len(old) > 512 or len(new) > 512:
        return False
    old_index = {x: i for i, x in enumerate(old)}
    common = near = 0
    for i, x in enumerate(new):
        if x in old_index:
            common += 1
            if abs(old_index[x] - i) <= 16:
                near += 1
    return common * 2 >= min(len(old), len(new)) and near * 2 >= common


bundled = [f"file:/bundled/{i}.webp" for i in range(1631)]
mine = [f"file:/mine/{i}.png" for i in range(348)]
probes = myers_probes(len(bundled), len(mine))
print(f"mô phỏng chuyển tab: DiffUtil cũ ~{probes} phép so "
      f"+ ~{2 * probes} chuỗi stableKey cấp phát/lần chuyển")
check("DiffUtil rời nhau 1631x348 tốn >500k phép so (nguyên nhân gốc)",
      probes > 500_000, str(probes))
check("chuyển tab bundled<->mine không dùng DiffUtil nữa",
      not should_use_diff(bundled, mine)
      and not should_use_diff(mine, bundled))
check("lọc Tất cả -> 1 nhóm không dùng DiffUtil",
      not should_use_diff(bundled, bundled[:110]))
check("danh sách nhỏ chồng lấp nhiều vẫn DiffUtil (KLIPY/gợi ý)",
      should_use_diff([f"k{i}" for i in range(40)],
                      [f"k{i}" for i in range(10, 50)]))
check("danh sách nhỏ rời nhau thay thẳng",
      not should_use_diff([f"a{i}" for i in range(40)],
                          [f"b{i}" for i in range(40)]))
check("rỗng thay thẳng, không DiffUtil",
      not should_use_diff([], mine) and not should_use_diff(mine, []))
rev512 = [f"r{i}" for i in range(512)]
check("đảo thứ tự 512 mục chung 100% vẫn thay thẳng (Myers ~261k)",
      not should_use_diff(rev512, rev512[::-1])
      and not should_use_diff(rev512, rev512[256:] + rev512[:256]))
check("thêm/xóa ít mục lệch vị trí nhỏ vẫn DiffUtil",
      should_use_diff(rev512[:348], [f"new{i}" for i in range(12)]
                      + rev512[:348])
      and should_use_diff(rev512[:348], rev512[1:348]))
t0 = time.perf_counter()
for _ in range(200):
    should_use_diff(bundled, mine)
overlap_ms = (time.perf_counter() - t0) * 1000 / 200
print(f"mô phỏng kiểm tra chồng lấp mới: {overlap_ms:.3f}ms/lần "
      f"(Python minh họa, thoát sớm theo cỡ danh sách)")
check("kiểm tra chồng lấp rẻ hơn bậc độ lớn", overlap_ms < 1.0)

# Chip/groupOf cũ vs cache mới: đếm thao tác mỗi lần chuyển.
old_group_scans = 1631 + 348
old_chip_buttons = 17 + 6
print(f"mô phỏng chip: cũ quét nhóm {old_group_scans} mục + dựng "
      f"{old_chip_buttons} Button/lần chuyển -> mới 0 quét, "
      f"0 Button mới (gắn lại hàng cache)")
check("cache hàng chip + tập nhóm + lọc mine trong source",
      "chipRowCache" in SVC and "attachCachedChipRow" in SVC
      and "chipPresentGroups" in SVC and "filteredMineCache" in SVC)

# ===== Assert source adapter =====
check("stableKey tính một lần, không getter cấp phát mỗi phép so",
      'override val stableKey: String = "file:" + file.absolutePath'
      in ADAPTER
      and "override val stableKey: String get()" not in ADAPTER)
check("signature Glide theo length+lastModified tính lúc tạo item",
      "glideSignature" in ADAPTER
      and "file.length()" in ADAPTER
      and ".signature(item.glideSignature)" in ADAPTER)
check("chỉ cache thumbnail RESOURCE, bỏ sao chép file gốc ALL",
      "DiskCacheStrategy.RESOURCE" in ADAPTER
      and "DiskCacheStrategy.ALL" not in ADAPTER)
check("cấm dontAnimate (tắt decoder động, preview GIF đứng hình),"
      " dùng transition(DrawableTransitionOptions().dontTransition())"
      " giữ GIF/WebP động, không gọi dontTransition thẳng trên"
      " RequestBuilder (CI 50303416116 Unresolved reference)",
      ".dontAnimate()" not in ADAPTER
      and "import com.bumptech.glide.load.resource.drawable." 
          "DrawableTransitionOptions" in ADAPTER
      and ADAPTER.count(
          ".transition(DrawableTransitionOptions().dontTransition())")
          >= 2
      and not any(line.strip() == ".dontTransition()"
                  for line in ADAPTER.splitlines())
      and "withNoTransition" not in ADAPTER)
check("preload thumbnail tab còn lại đúng cỡ + signature + offset cuộn",
      "fun preloadThumbs" in ADAPTER and ".preload()" in ADAPTER
      and "startIndex: Int = 0" in ADAPTER
      and "drop(start).take(count)" in ADAPTER)
check("submitItems thay thẳng khi rời nhau, DiffUtil khi chồng lấp",
      "fun shouldUseDiff" in ADAPTER
      and "notifyDataSetChanged()" in ADAPTER
      and "DiffUtil.calculateDiff" in ADAPTER)
check("hủy request khi recycle giữ nguyên",
      "onViewRecycled" in ADAPTER and "clear(holder.image)" in ADAPTER)

# ===== Assert source service =====
check("không xóa cache Của tôi mỗi onWindowShown nữa",
      "mineItemsCache = null\n        // Bộ tải thêm" not in SVC
      and "refreshMineCacheAsync" in SVC
      and "myStickersSignature" in SVC)
check("hâm nóng tab còn lại sau 350ms, hủy khi ẩn bàn phím",
      "scheduleWarmOtherTab" in SVC and "350L" in SVC
      and "removeCallbacks(warmOtherTabRunnable)" in SVC)
check("preload 20 mục từ vị trí cuộn đã nhớ tab đích, không cả pack",
      "fun preloadPackThumbs" in SVC
      and "packScrollPositions[packId]?.first" in SVC
      and SVC.count("preloadPackThumbs(") >= 4
      and "preloadThumbs(this, filteredItems, 20, start)" in SVC)
check("nhớ vị trí cuộn riêng từng tab",
      "packScrollPositions" in SVC and "savePackScroll" in SVC
      and "restorePackScroll" in SVC
      and "scrollToPositionWithOffset" in SVC)
# v4.4: catalog hợp nhất, khóa cuộn theo bộ đang chọn
# (currentPack) thay hai khóa tab cũ; chọn bộ mới reset cuộn.
check("chip click reset cuộn bộ về đầu",
      "packScrollPositions[currentPack] = 0 to 0" in SVC)
# v4.4: một hàng chip drill-down thay hai hàng tab cũ.
check("style chip/tab bỏ qua khi trạng thái+palette không đổi",
      SVC.count("if (chip.tag == styleKey) continue") == 1
      and "if (btn.tag == styleKey) continue" in SVC)
check("pool holder 24, chuyển tab không inflate lại ô",
      "setMaxRecycledViews(0, 24)" in SVC)
check("pause Glide khi fling, resume khi dừng/chuyển tab/ẩn",
      "SCROLL_STATE_SETTLING" in SVC and "pauseRequests()" in SVC
      and SVC.count("resumeRequests()") >= 3)
check("xóa sticker vô hiệu cache + signature + lọc",
      "mineCacheSignature = null" in SVC
      and "filteredMineCache.clear()" in SVC)
check("tập nhóm hiện diện cache riêng từng tab, không ô dùng chung",
      "chipPresentCacheByKind" in SVC
      and "chipPresentCacheKind" not in SVC
      and "chipPresentCacheItems" not in SVC)
check("cờ nạp nền @Volatile (đọc/ghi khác luồng)",
      "@Volatile\n    private var mineLoadInFlight" in SVC
      and "@Volatile\n    private var bundledLoadInFlight" in SVC)
check("race refresh mine: giữ signature trước nạp, lệch thì nạp lại",
      "mineCacheSignature = signatureBefore" in SVC
      and "signatureAfter == signatureBefore" in SVC
      and "attempt >= 3" in SVC
      and "mineCacheSignature =\n                        StickerStore" not in SVC)

# ===== Assert source store =====
check("signature bộ tải thêm không liệt kê file trên luồng chính",
      "dir.list()?.size" not in STORE
      and "dir.lastModified()" in STORE)
check("myStickersSignature chỉ stat thư mục + _group.txt",
      "fun myStickersSignature" in STORE
      and "GROUP_NAME_FILE" in STORE.split("myStickersSignature")[1]
      .split("fun getMyStickers")[0])
check("khóa sắp xếp lastModified tính một lần/file",
      STORE.count("map { it to it.lastModified() }") == 2
      and "sortedByDescending { it.lastModified() }" not in STORE)
check("bundled kiểm tra WebP một lần/file + set tên",
      "nameSet" in STORE and "var valid = isValidWebP(out)" in STORE)

# ===== Hồi quy đường gửi: chất lượng file gửi không đổi =====
check("GIF động vẫn trần 240px ở planner",
      "GIF_MAX_PX = 240" in PLANNER or "240" in PLANNER)
check("đường gửi GIF compact + alpha repair giữ nguyên",
      "toCompactGifFile" in SVC and "StickerAlphaRepair" in SVC)
check("thumbnail chỉ hiển thị, không ghi đè file gốc",
      "preloadThumbs" in ADAPTER and "file.delete" not in ADAPTER)

# ===== Version / OTA / manifest / STATUS =====
check("version 48/6.2", "versionCode = 48" in GRADLE
      and 'versionName = "6.2"' in GRADLE)
check("update.json giữ v4.4 đã điền SHA/size, không SHA rỗng v4.5",
      0 < UPDATE_JSON["versionCode"] <= 48
      and UPDATE_JSON["versionName"] in UPDATE_JSON["apkUrl"]
      and len(UPDATE_JSON["sha256"]) == 64
      and UPDATE_JSON["sizeBytes"] > 0)
check("manifest v3.7 loại update.json, không workflow",
      '"update.json" in FILES' in MANIFEST_PY
      and '"update.json",' not in MANIFEST_PY)
for rel in ["STATUS.md", "app/build.gradle.kts", "StickerAdapter.kt",
            "StickerKeyboardService.kt", "StickerStore.kt",
            "tests/sticker_tab_perf_v37_test.py",
            "make_manifest_v37.py"]:
    check(f"manifest gồm {rel}", rel in MANIFEST_PY)
check("STATUS có mục v3.7 lag chuyển tab chưa push/build",
      "v3.7" in STATUS and "lag chuyển tab" in STATUS
      and "CHƯA push/build" in STATUS)
_v37 = STATUS.split("v3.6 —")[0]
check("STATUS số đo đúng: stat sắp xếp cũ ~5.800, không khẳng định"
      " tuyệt đối disk cache GIF, không wording crossfade/dontAnimate cũ",
      "5.800" in _v37 and "2.900" not in _v37
      and "chỉ thumbnail ~168px" not in _v37
      and "cần đo máy thật" in _v37
      and "dontAnimate bỏ crossfade" not in _v37
      and "crossfade mặc định mỗi bind" not in _v37)

print(f"\nsticker_tab_perf_v37_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
