# -*- coding: utf-8 -*-
"""
Test vòng hoàn thiện v2.9: clipboard ảnh (mirror
ClipboardImageHistory.kt: dedupe hash, ghim, hết hạn 1 giờ, trần
số/dung lượng, serialize, nhạy cảm), icon vector một bộ (không
emoji phím/toolbar, drawable ic_*), cài đặt tại bàn phím (đồng bộ
prefs), dịch ML Kit on-device (không key ghi cứng), KLIPY hạ tĩnh
PNG + toast, trang ký tự 2, toolbar 5 icon.
Chạy: python3 tests/completion_v29_test.py
"""
import pathlib
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
SVC = (BASE / "StickerKeyboardService.kt").read_text()
CANVAS = (BASE / "KeyboardCanvasView.kt").read_text()
ICONS = (BASE / "KeyboardIcons.kt").read_text()
IMG = (BASE / "clipboard/ClipboardImageHistory.kt").read_text()
ADAPTER = (BASE / "clipboard/ClipboardAdapter.kt").read_text()
MAIN = (BASE / "MainActivity.kt").read_text()
SETTINGS = (BASE / "KeyboardSettings.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
STRINGS = (ROOT / "app/src/main/res/values/strings.xml").read_text()
FILE_PATHS = (ROOT / "app/src/main/res/xml/file_paths.xml").read_text()

passed = failed = 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name)


# --- Mirror ClipboardImageHistory ---
EXPIRY = 60 * 60 * 1000
MAX_RECENT, MAX_PINNED = 10, 20
MAX_IMAGE = 10 * 1024 * 1024
MAX_TOTAL = 40 * 1024 * 1024


class ImgHistory:
    def __init__(self):
        self.items = []

    def prune(self, now):
        gone = [e for e in self.items
                if not e["pinned"] and now - e["at"] >= EXPIRY]
        self.items = [e for e in self.items if e not in gone]
        return gone

    def entries(self, now):
        self.prune(now)
        return sorted(self.items,
                      key=lambda e: (e["pinned"],
                                     e["pinned_at"] if e["pinned"]
                                     else e["at"]),
                      reverse=True)

    def _trim(self, keep):
        removed = []
        def drop(victim):
            if victim and victim["hash"] != keep:
                self.items.remove(victim)
                removed.append(victim)
        while sum(1 for e in self.items if not e["pinned"]) > MAX_RECENT:
            cands = [e for e in self.items
                     if not e["pinned"] and e["hash"] != keep]
            if not cands:
                break
            drop(min(cands, key=lambda e: e["at"]))
        while sum(1 for e in self.items if e["pinned"]) > MAX_PINNED:
            cands = [e for e in self.items
                     if e["pinned"] and e["hash"] != keep]
            if not cands:
                break
            drop(min(cands, key=lambda e: e["pinned_at"]))
        while (sum(e["size"] for e in self.items) > MAX_TOTAL
               and len(self.items) > 1):
            cands = [e for e in self.items
                     if not e["pinned"] and e["hash"] != keep]
            if cands:
                drop(min(cands, key=lambda e: e["at"]))
            else:
                cands = [e for e in self.items if e["hash"] != keep]
                if not cands:
                    break
                drop(min(cands, key=lambda e: e["pinned_at"]))
        return removed

    def add(self, entry, now, sensitive=False):
        if sensitive or not entry["mime"].startswith("image/"):
            return None
        if entry["size"] <= 0 or entry["size"] > MAX_IMAGE:
            return None
        removed = self.prune(now)
        for e in self.items:
            if e["hash"] == entry["hash"]:
                self.items.remove(e)
                e["at"] = now
                self.items.insert(0, e)
                return removed
        e = dict(entry, pinned=False, at=now, pinned_at=0)
        self.items.insert(0, e)
        return removed + self._trim(entry["hash"])

    def set_pinned(self, h, pinned, now):
        for e in self.items:
            if e["hash"] == h:
                if e["pinned"] == pinned:
                    return "UNCHANGED", []
                if not pinned and now - e["at"] >= EXPIRY:
                    self.items.remove(e)
                    return "EXPIRED_REMOVED", [e]
                if pinned and sum(1 for x in self.items
                                  if x["pinned"]) >= MAX_PINNED:
                    return "PINNED_FULL", []
                e["pinned"] = pinned
                e["pinned_at"] = now if pinned else 0
                return "CHANGED", self._trim(h)
        return "UNCHANGED", []


def img(h, size=1000, mime="image/png"):
    return {"hash": h, "size": size, "mime": mime,
            "file": f"clip_{h}.png"}


h = ImgHistory()
check("thêm ảnh", h.add(img("a"), 0) == [] and len(h.entries(0)) == 1)
check("nhạy cảm không lưu", h.add(img("b"), 0, sensitive=True) is None)
check("mime không phải ảnh không lưu",
      h.add(img("b", mime="text/plain"), 0) is None)
check("ảnh quá 10MB không lưu",
      h.add(img("b", size=MAX_IMAGE + 1), 0) is None)
h.add(img("b"), 1000)
check("mới nhất lên đầu", h.entries(1000)[0]["hash"] == "b")
h.set_pinned("a", True, 2000)
h.add(img("a"), 3000)  # copy lại: giữ ghim, làm mới hạn
check("copy lại giữ ghim không nhân đôi",
      len(h.items) == 2 and h.entries(3000)[0]["hash"] == "a"
      and h.entries(3000)[0]["pinned"])
check("chưa ghim hết hạn 1 giờ",
      [e["hash"] for e in h.entries(1000 + EXPIRY)] == ["a"])
check("ghim không hết hạn", len(h.entries(10 * EXPIRY)) == 1)
res, gone = h.set_pinned("a", False, 10 * EXPIRY)
check("bỏ ghim quá hạn xóa luôn",
      res == "EXPIRED_REMOVED" and len(gone) == 1 and not h.items)

h2 = ImgHistory()
for i in range(15):
    h2.add(img(f"h{i}"), i)
check("trần 10 ảnh gần đây, cũ nhất bị loại trả về để xóa file",
      len(h2.items) == MAX_RECENT
      and h2.entries(100)[-1]["hash"] == "h5")
h3 = ImgHistory()
for i in range(MAX_PINNED + 1):
    h3.add(img(f"p{i}"), i)
    h3.set_pinned(f"p{i}", True, 100 + i)
check("ghim đủ 20 thì PINNED_FULL không mất ảnh",
      h3.set_pinned("p20", True, 999)[0] in ("PINNED_FULL", "UNCHANGED")
      and sum(1 for e in h3.items if e["pinned"]) == MAX_PINNED)
h4 = ImgHistory()
for i in range(6):
    h4.add(img(f"big{i}", size=9 * 1024 * 1024), i)
check("trần tổng 40MB bỏ chưa-ghim cũ nhất",
      sum(e["size"] for e in h4.items) <= MAX_TOTAL
      and h4.entries(100)[0]["hash"] == "big5")
check("hằng số Kotlin khớp mirror",
      all(s in IMG for s in [
          "MAX_RECENT = 10", "MAX_PINNED = 20",
          "MAX_IMAGE_BYTES = 10L * 1024 * 1024",
          "MAX_TOTAL_BYTES = 40L * 1024 * 1024",
          "EXPIRY_MS = 60L * 60L * 1000L"]))

# --- Đường đi clipboard ảnh trong Service/adapter/app ---
for name, needle in [
    ("capture URI ảnh", "captureImageClip(imageUri)"),
    ("bỏ URI chính bàn phím", '"$packageName.fileprovider"'),
    ("cổng nhạy cảm trước capture ảnh",
     SVC.index("if (sensitive) return") < SVC.index("captureImageClip")),
    ("hash SHA-256 dedupe", 'MessageDigest.getInstance("SHA-256")'),
    ("file filesDir/clipboard-images", '"clipboard-images"'),
    ("FileProvider khai clipboard-images", "clipboard-images/" in FILE_PATHS),
    ("dán theo contentMimeTypes", "pasteClipboardImage"),
    ("fallback clipboard + toast ảnh",
     "R.string.clipboard_image_unsupported"),
    ("thumbnail Glide hàng ảnh", "Glide.with(holder.thumb)" in ADAPTER),
    ("xóa tất cả gồm ảnh", "deleteClipboardImageFiles(images.clear())"),
    ("app xóa gồm file ảnh", "clearClipboardAll" in MAIN),
    ("khóa prefs ảnh", "KEY_CLIPBOARD_IMAGE_HISTORY" in SETTINGS),
]:
    check(name, needle if isinstance(needle, bool) else needle in SVC)

# --- Icon vector một bộ ---
for icon in ["STICKER", "EMOJI", "CLIPBOARD", "SETTINGS", "TRANSLATE",
             "DELETE", "ENTER", "SEARCH", "SEND", "SHIFT", "CAPS",
             "PIN", "CLOSE", "CHECK"]:
    check(f"icon {icon}", icon in ICONS)
check("toolbar 5 icon vector không emoji",
      CANVAS.count("KeyboardIcons.Icon.") >= 5
      and "🐱" not in CANVAS and "📋" not in CANVAS
      and "⚙" not in CANVAS)
check("phím chức năng vẽ icon", "iconFor(cell)" in CANVAS)
check("adapter không emoji ghim", "📌" not in ADAPTER
      and "📍" not in ADAPTER and "R.drawable.ic_pin" in ADAPTER)
for name in ["ic_emoji", "ic_close", "ic_pin", "ic_pin_filled",
             "ic_delete", "ic_search", "ic_sticker", "ic_clipboard",
             "ic_settings", "ic_translate", "ic_check"]:
    path = ROOT / f"app/src/main/res/drawable/{name}.xml"
    ok = path.exists()
    if ok:
        try:
            ET.parse(path)
        except Exception:
            ok = False
    check(f"drawable {name} vector parse được", ok)
check("tab emoji icon vector", "R.drawable.ic_emoji" in SVC)
check("nút đóng/xóa icon vector", "R.drawable.ic_close" in SVC)
check("trang ký tự 2", "symbolPage2" in CANVAS and '"=\\\\<"' in SVC)

# --- Cài đặt tại bàn phím ---
for name, needle in [
    ("mở panel cài đặt tại chỗ", "showImeSettings()"),
    ("toolbar SETTINGS không nhảy app",
     '"SETTINGS" -> showImeSettings()' in SVC),
    ("ghi prefs + áp dụng ngay", "settingsDirty = true" in SVC
     and "applySettings()" in SVC),
    ("theme tại chỗ", "KeyboardSettings.KEY_THEME" in SVC),
    ("chiều cao tại chỗ", "KEY_KEYBOARD_HEIGHT" in SVC),
    ("rung tại chỗ", "KEY_HAPTIC" in SVC),
    ("gợi ý tại chỗ", "KEY_SHOW_SUGGESTIONS" in SVC),
    ("nút mở app dự phòng", "ime_settings_open_app" in STRINGS),
]:
    check(name, needle if isinstance(needle, bool) else needle in SVC)

# --- Dịch ML Kit ---
check("dependency ML Kit translate 17.0.3",
      "com.google.mlkit:translate:17.0.3" in GRADLE)
for name, needle in [
    ("dịch vi -> đích", 'setSourceLanguage("vi")'),
    ("tải model có trạng thái", "downloadModelIfNeeded"),
    ("chèn bản dịch khớp input vào ô nhập", "ic.commitText(result, 1)"),
    ("không dịch ô mật khẩu", "translate_password_field"),
    ("debounce dịch", "postDelayed(translateDebounce, 700L)"),
    ("đóng translator", "translator.close()"),
]:
    check(name, needle in SVC)
check("không ghi cứng API key nào",
      "apiKey =" not in SVC and "API_KEY =" not in SVC
      and "sk-" not in SVC)

# --- KLIPY hạ tĩnh rõ ràng ---
check("KLIPY/sticker động hạ tĩnh PNG + cờ toast",
      "staticFallback = true" in SVC
      and "plan.staticFallback" in SVC)

print(f"\ncompletion_v29: {passed} pass, {failed} fail")
raise SystemExit(1 if failed else 0)
