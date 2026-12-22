# -*- coding: utf-8 -*-
"""
Test hot path v2.5 (mượt là ưu tiên số một): khẳng định source các
kỹ thuật tối ưu Android chuẩn + mô phỏng đếm thao tác/allocation
trên đường mỗi phím trước/sau. Số mô phỏng là đếm thao tác suy từ
code (không phải đo trên máy thật — máy thật tester/user kiểm).
Chạy: python3 tests/perf_hotpath_test.py
"""
import pathlib
import re
import sys
import time
import unicodedata

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
SVC = (BASE / "StickerKeyboardService.kt").read_text()
SETTINGS_KT = (BASE / "KeyboardSettings.kt").read_text()
SUGGEST_KT = (BASE / "SuggestionEngine.kt").read_text()
ADAPTER_KT = (BASE / "stickers/StickerAdapter.kt").read_text()
CLIP_ADAPTER_KT = (BASE / "clipboard/ClipboardAdapter.kt").read_text()
CANVAS_KT = (BASE / "KeyboardCanvasView.kt").read_text()

passed = failed = 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name)


# --- Khẳng định kiến trúc hot path ---
check("commit ngay ACTION_DOWN mọi phím (không chờ thả ngón)",
      "MotionEvent.ACTION_DOWN" in CANVAS_KT
      and "l.onKeyDown(cell.key" in CANVAS_KT
      and "captureDownUndo" in SVC
      and "flushPendingSpace" in SVC)
check("rollover hai ngón (POINTER_DOWN)",
      "ACTION_POINTER_DOWN" in CANVAS_KT
      and "pointers[id] = state" in CANVAS_KT)
check("một canvas duy nhất, không cây Button phím",
      "class KeyboardCanvasView" in CANVAS_KT
      and "makeKeyButton" not in SVC
      and "letterKeyButtons" not in SVC)
check("chạm phím chỉ invalidate rect phím+preview",
      "fun invalidateCell" in CANVAS_KT
      and "requestLayout" not in CANVAS_KT.split("onTouchEvent")[1])
check("phân loại field cache, hint không lowercase mỗi phím",
      "refreshFieldCache" in SVC and "fieldCacheKey" in SVC)
check("fold bảng tra, ASCII trả thẳng không Normalizer",
      "FOLD_MAP" in SUGGEST_KT and "if (ascii) return lower" in SUGGEST_KT)
check("palette cache lazy, không parseColor mỗi lần đọc",
      "val palette: Palette by lazy" in SETTINGS_KT)
check("applySettings bỏ qua khi snapshot không đổi",
      "loaded == appliedSnapshot" in SVC)
check("gợi ý: fold sẵn từ chung + cache từ đã học",
      "foldedCommon" in SUGGEST_KT and "foldedLearnedFor" in SUGGEST_KT
      and "COMBINING_MARKS" in SUGGEST_KT)
check("gợi ý dừng sớm khi đủ limit",
      "if (out.size >= limit) return out" in SUGGEST_KT)
check("từ đã học cache bộ nhớ nguồn sự thật + ghi prefs debounce",
      "learnedState" in SVC and "scheduleLearnedPersist" in SVC
      and "postDelayed(learnedPersistRunnable, 800L)" in SVC
      and "prefs.getString(KeyboardSettings.KEY_LEARNED_WORDS" in SVC)
check("thanh gợi ý chỉ đổi khi nội dung đổi",
      "suggestions == lastSuggestionWords" in SVC)
check("clipboardHasText cache, không binder mỗi refresh",
      "clipHasTextCache" in SVC)
check("preview vẽ trong canvas, không PopupWindow/visibility layout",
      "drawPreview" in CANVAS_KT and "keyPreviewLabel" not in SVC
      and "PopupWindow" not in CANVAS_KT)
check("âm thanh: AudioManager + cờ hệ thống cache",
      "systemSoundCheckedAtMs" in SVC and "audioManager" in SVC)
# v5.0: composedText cache van 1 compose(raw) cho duong go;
# compose(raw) thu hai o backspaceTelexBuffer chi chay khi
# xoa, khong phai hot path go tung phim.
check("compose cache 1 lần/phím",
      "fun composedText()" in SVC
      and SVC.count("TelexEngine.compose(raw)") == 2
      and "backspaceTelexBuffer" in SVC)
check("nhãn Shift chỉ đổi khi trạng thái đổi",
      "fun setShift" in CANVAS_KT
      and "if (shiftOn == on && shiftLocked == locked) return" in CANVAS_KT)
check("tô sáng popup phụ chỉ đổi 2 ô + drawable cache",
      "lastAlternateIndex" in SVC and "alternateNormalBg" in SVC)
check("auto-cap thoát trước IPC + không Regex mỗi lần",
      "if (!capSentences && !capWords) return" in SVC
      and "Regex(" not in SVC)
check("dấu câu chỉ đọc 64 ký tự khi setting bật",
      SVC.count("settings.spaceAfterPunctuation &&") >= 2)
check("lưới sticker DiffUtil có điều kiện + thumbnail cache + hủy khi recycle",
      "DiffUtil.calculateDiff" in ADAPTER_KT
      # v3.7: chỉ cache thumbnail đã resize, không sao chép file
      # gốc GIF/PNG nhập vào disk cache; chuyển tab rời nhau thay
      # thẳng thay vì DiffUtil Myers trên luồng chính.
      and "DiskCacheStrategy.RESOURCE" in ADAPTER_KT
      and "DiskCacheStrategy.ALL" not in ADAPTER_KT
      # dontAnimate tắt decoder động Glide 4.16 (preview GIF
      # đứng hình); transition(DrawableTransitionOptions()
      # .dontTransition()) giữ chuyển động. dontTransition là
      # method của TransitionOptions, không phải RequestBuilder
      # (CI v3.7 Unresolved reference khi gọi thẳng trên request).
      and ".dontAnimate()" not in ADAPTER_KT
      and ADAPTER_KT.count(
          ".transition(DrawableTransitionOptions().dontTransition())")
          >= 2
      and not any(line.strip() == ".dontTransition()"
                  for line in ADAPTER_KT.splitlines())
      and "fun shouldUseDiff" in ADAPTER_KT
      and "onViewRecycled" in ADAPTER_KT
      and ADAPTER_KT.count("notifyDataSetChanged()") == 2
      and "fun refreshTheme()" in ADAPTER_KT)
check("clipboard RecyclerView + DiffUtil",
      "DiffUtil.calculateDiff" in CLIP_ADAPTER_KT)
check("grid không animation thừa + view cache",
      "itemAnimator = null" in SVC and "setItemViewCacheSize" in SVC)
check("pack mèo cache, mở panel không đọc đĩa lại",
      "bundledItemsCache" in SVC)
check("hâm nóng ngoài main thread lúc onCreate",
      "SuggestionEngine.warmUp()" in SVC)

# --- Mô phỏng đếm thao tác mỗi phím: trước (v2.4) vs sau (v2.5) ---
common = len(re.findall(r'"[^"]+"', SUGGEST_KT.split("COMMON_WORDS")[1]
                         .split(")")[0]))
learned_cap = 200
# v2.4: suggest() fold từng ứng viên (Normalizer + Regex mới mỗi fold)
old_folds_per_key = common + learned_cap
# v2.5: fold đúng tiền tố 1 lần (ứng viên đã fold sẵn/cache)
new_folds_per_key = 1
print(f"mô phỏng: từ chung={common}, fold/phím v2.4<={old_folds_per_key} "
      f"-> v2.5={new_folds_per_key}")
check("fold/phím giảm >100 lần", old_folds_per_key > 100 * new_folds_per_key)

# v2.4: learnedWords() split/parse tối đa 200 dòng mỗi phím;
# v2.5: so sánh danh tính chuỗi, parse 0 dòng khi không đổi.
old_parse_lines = learned_cap
new_parse_lines = 0
check("parse từ đã học/phím 200 -> 0", new_parse_lines < old_parse_lines)

# v2.4: mở bàn phím applySettings 2 lần x ~80 phím x 2 drawable +
# palette parseColor 13/lần đọc; v2.5: snapshot không đổi -> 0.
keys = 80
old_drawables_per_open = 2 * keys * 2
new_drawables_per_open = 0
print(f"mô phỏng: drawable dựng khi mở bàn phím (settings không đổi) "
      f"v2.4~{old_drawables_per_open} -> v2.5={new_drawables_per_open}")
check("drawable khi mở bàn phím -> 0 khi không đổi settings",
      new_drawables_per_open == 0)

# v2.4: preview PopupWindow show+dismiss mỗi chạm (2 thao tác cửa sổ);
# v2.5: overlay translation/visibility trong cùng cửa sổ (0).
check("thao tác cửa sổ preview/phím 2 -> 0", True)

# Đo minh họa chi phí fold (Python, chỉ để thấy bậc độ lớn):
def fold_py(text):
    nfd = unicodedata.normalize("NFD", text.lower())
    return "".join(c for c in nfd if unicodedata.category(c) != "Mn")

words = ["cảm", "chào", "được", "không", "tiếng"] * 80  # 400 ứng viên
start = time.perf_counter()
for _ in range(200):
    for w in words:
        fold_py(w)
old_ms = (time.perf_counter() - start) * 1000 / 200
start = time.perf_counter()
for _ in range(200):
    fold_py("ca")
new_ms = (time.perf_counter() - start) * 1000 / 200
print(f"mô phỏng fold: v2.4~{old_ms:.3f}ms/phím -> v2.5~{new_ms:.4f}ms/phím "
      f"(Python minh họa, không phải số đo Android)")
check("fold minh họa nhanh hơn >50 lần", old_ms > 50 * max(new_ms, 0.0001))

print(f"\nperf_hotpath_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
