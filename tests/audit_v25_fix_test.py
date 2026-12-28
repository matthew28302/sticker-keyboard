# -*- coding: utf-8 -*-
"""
Test hồi quy vòng sửa audit v2.5 (tester CHƯA ĐẠT -> coder sửa):
6 lỗi chặn B1-B6 + chặn phụ B7 + lỗi vặt đáng kể. Mirror logic
thuần (learned sync, clipboard sync, rollover thứ tự, hoàn tác
nhấn giữ chen ngón) + khẳng định source cho phần Android.
Logic Kotlin thuần còn chạy thật bằng harness:
tests/kotlin/AuditV25Harness.kt (biên dịch kotlinc embeddable).
Chạy: python3 tests/audit_v25_fix_test.py
"""
import pathlib
import re
import sys
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
SVC = (BASE / "StickerKeyboardService.kt").read_text()
MAIN = (BASE / "MainActivity.kt").read_text()
LEARNED = (BASE / "LearnedWords.kt").read_text()
HISTORY = (BASE / "clipboard/ClipboardHistory.kt").read_text()
PLANNER = (BASE / "stickers/StickerSendPlanner.kt").read_text()
TELEX = (BASE / "telex/TelexEngine.kt").read_text()
STORE = (BASE / "stickers/StickerStore.kt").read_text()
MAKER = (BASE / "stickers/StickerMakerActivity.kt").read_text()
KLIPY = (BASE / "stickers/KlipyClient.kt").read_text()
STRINGS = (ROOT / "app/src/main/res/values/strings.xml").read_text()
PANEL = (ROOT / "app/src/main/res/layout/sticker_panel.xml").read_text()
MAIN_LAYOUT = (ROOT / "app/src/main/res/layout/activity_main.xml").read_text()
FILE_PATHS = (ROOT / "app/src/main/res/xml/file_paths.xml").read_text()

passed = failed = 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name)


# ===== B1: học từ không revert (mirror LearnedWordsState) =====
class LearnedState:
    def __init__(self):
        self.words = {}
        self.persisted = None
        self.dirty = False
        self.loaded = False

    def sync(self, raw):
        if not self.loaded:
            self.words = dict(
                line.split("\t") for line in raw.split("\n") if "\t" in line)
            self.words = {k: int(v) for k, v in self.words.items()}
            self.persisted = raw
            self.loaded = True
            return True
        if raw == self.persisted:
            return False
        if raw == "":
            self.words = {}
            self.persisted = raw
            self.dirty = False
            return True
        return True

    def learn(self, w):
        self.words[w] = self.words.get(w, 0) + 1
        self.dirty = True

    def pending(self):
        if not self.dirty:
            return None
        return "\n".join(f"{k}\t{v}" for k, v in self.words.items())


ls = LearnedState()
ls.sync("")
ls.learn("meowlish")
ls.sync("")  # refresh/sync với prefs cũ, debounce chưa ghi
check("B1 learn->sync prefs cũ không revert", ls.words.get("meowlish") == 1)
raw = ls.pending()
check("B1 persist chứa từ vừa học", raw is not None and "meowlish" in raw)
ls.persisted = raw
ls.dirty = False
ls.learn("chusi")
ls.sync(raw)
check("B1 dirty giữ cả từ cũ+mới",
      "meowlish" in ls.words and "chusi" in ls.words)
ls.sync("")  # xóa trong Settings thắng persist đang chờ
check("B1 xóa ngoài thắng pending",
      ls.words == {} and not ls.dirty and ls.pending() is None)
check("B1 source cache nguồn sự thật",
      "learnedState.words" in SVC and "syncLearnedFromPrefs" in SVC
      and "learnedCacheRaw" not in SVC)
check("B1 học khi chốt dấu câu/Enter/sticker",
      SVC.count("commitComposing(learn = true)") >= 5)

# ===== B2: clipboard xóa/tắt không sống lại (mirror sync) =====
class ClipSync:
    def __init__(self):
        self.items = []
        self.persisted = None

    def sync(self, raw):
        if self.persisted is not None and raw == self.persisted:
            return False
        self.items = [x for x in raw.split("|") if x]
        self.persisted = raw
        return True

    def save(self):
        self.persisted = "|".join(self.items)


cs = ClipSync()
cs.sync("")
cs.items.append("doan A")
cs.save()
check("B2 xóa trong Settings không sống lại",
      cs.sync("") and cs.items == [])
cs.items.append("doan B")
cs.save()
check("B2 ghi lại không chứa đoạn đã xóa", "doan A" not in cs.persisted)
check("B2 source sync clipboard",
      "ClipboardSyncState" in SVC and "syncClipboardFromPrefs" in SVC
      and "saveClipboardHistory" in SVC)
check("B2 capture sync trước khi add",
      "clipboardHistory()" in SVC.split("fun captureCurrentClip")[1]
      .split("fun showClipboard")[0])

# ===== B3: file_paths đủ thư mục cache FileProvider =====
paths_root = ET.fromstring(FILE_PATHS)
declared = {el.get("path").rstrip("/") for el in paths_root}
# v3.5: [a-z0-9-]+ + \\s* — regex cũ [a-z]+ và call xuống dòng
# làm "gif-compact" (v3.4) lọt lưới, sticker động gửi không được.
used = set(re.findall(r'File\(cacheDir, "([a-z0-9-]+)"\)', SVC))
used |= set(re.findall(r'transcodeCacheFile\(\s*"([a-z0-9-]+)"', SVC))
used |= {"klipy"}  # KlipyClient cache/klipy
check(f"B3 file_paths đủ {sorted(used)}", used <= declared)
check("B3 có resized", "resized" in declared)
check("B3 exception không nuốt im lặng",
      'Log.w("MeowlishKeyboard", "commitContent failed' in SVC)

# ===== B4: rollover space/Enter thứ tự (mô phỏng sự kiện) =====
def simulate(events):
    """Mirror: chữ commit lúc xuống; space pending flush trước phím
    kế; Enter commit lúc xuống."""
    out = []
    composing = ""
    pending_space = False
    for ev in events:
        kind, key = ev
        if kind == "down" and key == "SPACE":
            pending_space = True
        elif kind == "down" and key == "ENTER":
            if pending_space:
                out.append(composing + " ")
                composing = ""
                pending_space = False
            out.append(composing + "<ENTER>")
            composing = ""
        elif kind == "down":
            if pending_space:
                out.append(composing + " ")
                composing = ""
                pending_space = False
            composing += key
        elif kind == "up" and key == "SPACE":
            if pending_space:
                out.append(composing + " ")
                composing = ""
                pending_space = False
    out.append(composing)
    return "".join(out)


check("B4 a-space-b rollover ra 'a b'",
      simulate([("down", "a"), ("down", "SPACE"), ("down", "b"),
                ("up", "SPACE")]) == "a b")
check("B4 a-enter-b thứ tự đúng",
      simulate([("down", "a"), ("down", "ENTER"), ("down", "b"),
                ("up", "ENTER")]) == "a<ENTER>b")
check("B4 space thường vẫn ra khoảng trắng",
      simulate([("down", "a"), ("down", "SPACE"),
                ("up", "SPACE")]) == "a ")
check("B4 source pending+flush, Enter commit xuống",
      "pendingSpace" in SVC and "flushPendingSpace()" in SVC
      and "commitOnDown" not in SVC)

# ===== B5: preview canvas v2.6 không measure/layout hot path =====
CANVAS = (ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
          / "KeyboardCanvasView.kt").read_text()
check("B5 preview vẽ canvas, không measure/bringToFront/PopupWindow",
      "drawPreview" in CANVAS and "bringToFront" not in CANVAS
      and "PopupWindow" not in CANVAS)
check("B5 preview theo pointer, rollover không tắt preview ngón kia",
      "previewCell" in CANVAS and "pointers" in CANVAS)
check("L2 preview có chỗ giữ RESERVED khi tắt gợi ý",
      "StripMode.RESERVED" in SVC and "settings.keyPreview" in SVC)

# ===== B6: planner animatedMimeRank trước size (R2 v3.4 thay
# thứ tự audit v2.9 cho bản động dùng được; mirror ở sticker test)
check("B6 R2 unusableAnimatedRank + mimeRank trước sizeRank",
      "unusableAnimatedRank" in PLANNER
      and PLANNER.index("unusableAnimatedRank(it)")
      < PLANNER.index("sizeRank(it)"))

# ===== B7: hoàn tác nhấn giữ chen ngón + Shift mọi nhánh =====
def pick_alt(seq_snapshot, seq_now, generation_ok=True):
    """Mirror pickAlternate: undo chỉ khi seq khớp + field không đổi."""
    if not generation_ok:
        return "discard"
    return "undo" if seq_snapshot == seq_now else "insert-no-undo"


check("B7 không chen ngón thì undo", pick_alt(3, 3) == "undo")
check("B7 chen ngón thì không undo", pick_alt(3, 4) == "insert-no-undo")
check("B7 đổi field thì bỏ", pick_alt(3, 3, False) == "discard")
check("B7 source seq+generation+shift mọi nhánh",
      "downUndoState.seq == seq" in SVC
      and "generation != inputGeneration" in SVC
      and "st.shiftBefore" in SVC)

# ===== Lỗi vặt đáng kể =====
# Chỉ tiếng Việt (18/12/2026): không từ điển Anh đóng gói,
# không hậu tố Anh; literal chỉ theo cấu trúc âm tiết.
check("Telex không từ điển Anh, literal cấu trúc",
      not (BASE / "telex/EnglishWordlist.kt").exists()
      and "EnglishWordlist" not in TELEX)
check("Telex không hậu tố Anh/khóa từng từ",
      "isEnglishWord" not in TELEX
      and "isVietnameseLock" not in TELEX
      and "VIETNAMESE_WINS" not in TELEX)
check("structured tắt Telex + username hint",
      "isTelexAllowedField()" in SVC.split("fun onTextKey")[1]
      .split("fun appendTelexKey")[0]
      and "isUsernameLikeHint" in
      (BASE / "EditorFieldPolicy.kt").read_text())
check("buffer composing có trần", "MAX_COMPOSING_RAW = 48" in SVC and "composingLiteralTail" in SVC)
check("ô tìm KLIPY Telex", "searchComposing" in SVC
      and "onSearchTextKey" in SVC)
check("pack mine trống hướng dẫn + nút tạo",
      "mine_empty_row" in PANEL and "btn_create_sticker" in PANEL
      and "mine_empty" in STRINGS)
check("xóa sticker tự tạo", "deleteMySticker" in STORE
      and "showMineStickerOptions" in SVC)
check("gửi sticker chuẩn bị luồng nền",
      "prepareSendPlan" in SVC and "commitSendPlan" in SVC
      and "Thread {" in SVC.split("fun onStickerFileClicked")[1]
      .split("fun onKlipyClicked")[0])
check("ghim đầy báo rõ", "PINNED_FULL" in HISTORY
      and "clipboard_pin_full" in SVC and "clipboard_pin_full" in STRINGS)
check("clipboard trần dung lượng", "MAX_TOTAL_CHARS" in HISTORY
      and "MAX_TEXT_CHARS = 5_000" in HISTORY)
check("riêng tư hứa trung thực",
      "không phân biệt được mật khẩu copy từ nơi khác" in STRINGS
      and "lịch sử bảng tạm" in STRINGS.split("settings_about")[1]
      .split("</string>")[0])
check("Shift không mang qua field",
      "if (!restarting)" in SVC and "shiftState = ShiftState.OFF" in SVC)
check("space/DEL thả ngoài không ăn",
      "delDownGeneration == inputGeneration && inside" in SVC
      and "spaceDownGeneration == inputGeneration && inside" in SVC
      and "cell.rect.contains(x, y)" in CANVAS)
check("hot path bỏ setOf phím", "in setOf(" not in SVC)
check("race bundled khóa + validate",
      "bundledLock" in STORE and "isValidWebP" in STORE)
check("maker downsample + EXIF + vuông 512",
      "inSampleSize" in MAKER and "ExifInterface" in MAKER
      and "toSquare512" in MAKER)
check("maker EXIF lật gương đủ 8 orientation",
      all(x in MAKER for x in
          ["ORIENTATION_FLIP_HORIZONTAL", "ORIENTATION_FLIP_VERTICAL",
           "ORIENTATION_TRANSPOSE", "ORIENTATION_TRANSVERSE",
           "ORIENTATION_ROTATE_90", "ORIENTATION_ROTATE_180",
           "ORIENTATION_ROTATE_270", "postScale(-1f, 1f)"]))
check("applySettings chưa có view không đánh dấu",
      "rootView == null" in SVC.split("fun applySettings")[1]
      .split("fun applyPanelTheme")[0])
check("KLIPY cache cụt validate lần đầu",
      "!isCacheUsable(tmpFile, mime)" in KLIPY)
check("tìm KLIPY rỗng phản hồi + seq",
      "klipySearchSeq" in SVC)
check("key KLIPY ô mật khẩu", "textPassword" in MAIN_LAYOUT)
check("MainActivity cache quét nền + reset suppress",
      "refreshingBindings" in MAIN
      and "Thread {" in MAIN.split("fun refreshCacheSize")[1]
      .split("fun clearStickerCache")[0])
check("version 48/6.2",
      "versionCode = 48" in (ROOT / "app/build.gradle.kts").read_text()
      and 'versionName = "6.2"' in (ROOT / "app/build.gradle.kts").read_text())

print(f"\naudit_v25_fix_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
