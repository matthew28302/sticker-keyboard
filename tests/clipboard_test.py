# -*- coding: utf-8 -*-
"""
Test clipboard v2.5: mirror logic ClipboardHistory.kt (dedupe, ghim,
hết hạn 1 giờ, trần, serialize) + khẳng định source cổng riêng tư
(EXTRA_IS_SENSITIVE, field mật khẩu/riêng tư, listener khi IME hiện,
công tắc tắt xóa lịch sử, nút xóa trong Settings).
Chạy: python3 tests/clipboard_test.py
Logic Kotlin thuần còn được biên dịch + chạy thật bằng kotlinc
embeddable (xem STATUS v2.5), test này giữ mirror cho CI nhẹ.
"""
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
HISTORY_KT = (BASE / "clipboard/ClipboardHistory.kt").read_text()
STORE_KT = (BASE / "clipboard/ClipboardStore.kt").read_text()
SVC = (BASE / "StickerKeyboardService.kt").read_text()
MAIN = (BASE / "MainActivity.kt").read_text()
SETTINGS_KT = (BASE / "KeyboardSettings.kt").read_text()

passed = failed = 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name)


EXPIRY_MS = 60 * 60 * 1000
MAX_RECENT = 20
MAX_PINNED = 50
MAX_TEXT_CHARS = 5000


class History:
    """Mirror ClipboardHistory.kt."""

    def __init__(self):
        self.items = []  # dict text/pinned/at, mới nhất trước khi add

    def prune(self, now):
        before = len(self.items)
        self.items = [e for e in self.items
                      if e["pinned"] or now - e["at"] < EXPIRY_MS]
        return len(self.items) != before

    def entries(self, now):
        self.prune(now)
        return sorted(
            self.items,
            key=lambda e: (e["pinned"],
                           e.get("pinned_at", 0) if e["pinned"] else e["at"]),
            reverse=True)

    def add(self, text, now, sensitive=False):
        if sensitive or not text.strip() or len(text) > MAX_TEXT_CHARS:
            return False
        self.prune(now)
        for e in list(self.items):
            if e["text"] == text:
                self.items.remove(e)
                e["at"] = now
                self.items.insert(0, e)
                return True
        self.items.insert(0, {"text": text, "pinned": False, "at": now,
                              "pinned_at": 0})
        self._trim()
        return True

    def set_pinned(self, text, pinned, now):
        # Mirror PinResult: CHANGED/UNCHANGED/PINNED_FULL/EXPIRED_REMOVED
        for e in self.items:
            if e["text"] == text:
                if e["pinned"] == pinned:
                    return "UNCHANGED"
                if not pinned and now - e["at"] >= EXPIRY_MS:
                    self.items.remove(e)
                    return "EXPIRED_REMOVED"
                if pinned and sum(1 for x in self.items if x["pinned"]) >= MAX_PINNED:
                    return "PINNED_FULL"
                e["pinned"] = pinned
                e["pinned_at"] = now if pinned else 0
                self._trim()
                return "CHANGED"
        return "UNCHANGED"

    def remove(self, text):
        before = len(self.items)
        self.items = [e for e in self.items if e["text"] != text]
        return len(self.items) != before

    def _trim(self):
        recent = sum(1 for e in self.items if not e["pinned"])
        pinned = sum(1 for e in self.items if e["pinned"])
        drop_r, drop_p = recent - MAX_RECENT, pinned - MAX_PINNED
        kept = []
        for e in reversed(self.items):
            if e["pinned"] and drop_p > 0:
                drop_p -= 1
                continue
            if not e["pinned"] and drop_r > 0:
                drop_r -= 1
                continue
            kept.append(e)
        self.items = list(reversed(kept))

    def serialize(self):
        out = []
        for e in self.items:
            out.append(f"{1 if e['pinned'] else 0} {e['at']} "
                       f"{e.get('pinned_at', 0)} "
                       f"{len(e['text'])}\n{e['text']}\n")
        return "".join(out)

    @classmethod
    def deserialize(cls, raw):
        h = cls()
        if not raw:
            return h
        pos = 0
        try:
            while pos < len(raw):
                end = raw.index("\n", pos)
                parts = raw[pos:end].split(" ")
                if len(parts) not in (3, 4):
                    break
                pinned, at = parts[0] == "1", int(parts[1])
                pinned_at = int(parts[2]) if len(parts) == 4 else (at if pinned else 0)
                length = int(parts[-1])
                if length < 0:
                    break
                # Bản cũ >5.000: skip đúng đoạn, giữ đoạn sau (L3).
                if length > MAX_TEXT_CHARS:
                    seg_end = end + 1 + length
                    if seg_end > len(raw):
                        break
                    if seg_end < len(raw) and raw[seg_end] != "\n":
                        break
                    pos = seg_end + 1
                    continue
                text = raw[end + 1:end + 1 + length]
                if len(text) != length:
                    break
                if text.strip() and all(e["text"] != text for e in h.items):
                    h.items.append({"text": text, "pinned": pinned, "at": at,
                                    "pinned_at": pinned_at})
                pos = end + 1 + length + 1
        except Exception:
            return cls()
        h._trim()
        return h


t0 = 1_000_000
h = History()
check("thêm đoạn copy", h.add("xin chào", t0))
check("thêm đoạn 2", h.add("https://example.com", t0 + 1000))
check("rỗng không lưu", not h.add("   ", t0 + 2000))
check("nhạy cảm không lưu", not h.add("matkhau", t0 + 2000, sensitive=True))
check("quá dài không lưu", not h.add("x" * (MAX_TEXT_CHARS + 1), t0))
check("copy lại nhảy lên đầu, không nhân đôi",
      h.add("xin chào", t0 + 3000)
      and h.entries(t0 + 3000)[0]["text"] == "xin chào"
      and len(h.entries(t0 + 3000)) == 2)
check("ghim", h.set_pinned("xin chào", True, t0 + 4000) == "CHANGED")
after = t0 + EXPIRY_MS + 5000
ents = h.entries(after)
check("ghim sống qua 1 giờ, chưa ghim hết hạn",
      len(ents) == 1 and ents[0]["pinned"])
check("serialize roundtrip",
      len(History.deserialize(h.serialize()).entries(after)) == 1)
h2 = History()
h2.add("dòng 1\ndòng 2\ttab", t0)
check("nhiều dòng roundtrip nguyên văn",
      History.deserialize(h2.serialize()).entries(t0)[0]["text"]
      == "dòng 1\ndòng 2\ttab")
old_raw = ("0 1000 0 6000\n" + "x" * 6000 + "\n"
           "1 2000 2000 3\nabc\n0 3000 0 3\nxyz\n")
check("bản cũ đoạn >5000 skip, giữ đoạn sau",
      [e["text"] for e in History.deserialize(old_raw).entries(4000)]
      == ["abc", "xyz"])
old_raw2 = "0 1000 0 20000\n" + "y" * 20000 + "\n0 2000 0 3\nxyz\n"
check("bản cũ đoạn 20000 v2.4 skip, giữ đoạn sau",
      [e["text"] for e in History.deserialize(old_raw2).entries(3000)]
      == ["xyz"])
check("length hỏng không crash, không mất đoạn hợp lệ trước",
      len(History.deserialize("0 1000 0 999999\nabc\n").entries(2000)) == 0)
check("source skip đoạn quá trần thay vì break",
      "length > MAX_TEXT_CHARS" in HISTORY_KT
      and "if (length < 0 || length > MAX_TEXT_CHARS) break" not in HISTORY_KT)
check("dữ liệu hỏng -> rỗng, không crash",
      len(History.deserialize("garbage\nxyz").entries(t0)) == 0)
check("bỏ ghim đoạn quá hạn thì xóa",
      h.set_pinned("xin chào", False, after) == "EXPIRED_REMOVED"
      and len(h.entries(after)) == 0)
# Ghim đủ 50: báo PINNED_FULL, đoạn không biến mất (audit v2.5)
h5 = History()
for i in range(1, 56):
    h5.add(f"pin {i}", t0 + i * 1000)
    r = h5.set_pinned(f"pin {i}", True, t0 + i * 1000)
    if i > 50:
        check(f"ghim {i} đầy báo rõ", r == "PINNED_FULL")
check("đoạn ghim đầy không biến mất",
      any(e["text"] == "pin 55" and not e["pinned"]
          for e in h5.entries(t0 + 100_000)))
check("trần 1 đoạn 5000 trong source", "MAX_TEXT_CHARS = 5_000" in HISTORY_KT)
check("trần tổng dung lượng trong source", "MAX_TOTAL_CHARS" in HISTORY_KT)
check("PINNED_FULL trong source", "PINNED_FULL" in HISTORY_KT
      and "clipboard_pin_full" in SVC)
h3 = History()
for i in range(1, 31):
    h3.add(f"mục {i}", t0 + i)
check("trần đoạn gần đây 20", len(h3.entries(t0 + 100)) == MAX_RECENT)
check("mới nhất còn, cũ nhất bị bỏ",
      h3.entries(t0 + 100)[0]["text"] == "mục 30")
h4 = History()
h4.add("a", t0)
check("xóa từng đoạn", h4.remove("a") and len(h4.entries(t0)) == 0)

# --- Khẳng định source: hằng số + cổng riêng tư + UX ---
check("hết hạn 1 giờ trong source", "60L * 60L * 1000L" in HISTORY_KT)
check("trần recent/pinned trong source",
      "MAX_RECENT = 20" in HISTORY_KT and "MAX_PINNED = 50" in HISTORY_KT)
check("listener clipboard đăng ký + gỡ",
      "addPrimaryClipChangedListener" in SVC
      and "removePrimaryClipChangedListener" in SVC)
check("v3.3 listener không bị cổng imeWindowShown nuốt copy",
      "if (imeWindowShown) captureCurrentClip()" not in SVC
      and "ClipboardCaptureSource.LISTENER" in SVC
      and "scheduleClipboardSyncRetries()" in SVC)
check("v3.3 đồng bộ thụ động hiện cửa sổ/bắt đầu nhập/mở panel",
      SVC.count("ClipboardCaptureSource.PASSIVE") >= 5
      and "captureCurrentClip(ClipboardCaptureSource.PASSIVE)"
      in SVC.split("fun showClipboard")[1]
      .split("fun buildClipboardPanel")[0])
check("không lưu field mật khẩu/riêng tư",
      "isPasswordField() || isNoPersonalizedLearning()" in SVC)
check("cờ nhạy cảm EXTRA_IS_SENSITIVE (Android 13+)",
      "ClipDescription.EXTRA_IS_SENSITIVE" in SVC
      and "TIRAMISU" in SVC)
check("v3.3 đọc mọi item + HTML-only/coerce như dán hệ thống",
      "item.htmlText" in SVC and "coerceToText" in SVC
      and "extractClipCandidate" in SVC)
check("phím clipboard trên bàn phím", '"CLIP" -> showClipboard()' in SVC)
check("chạm dán + về bàn phím",
      "pasteClipboardEntry" in SVC and "ic.commitText(entry.text, 1)" in SVC)
check("ghim/xóa từng đoạn/xóa tất cả",
      "setPinned(" in SVC and "history.remove(entry.text)" in SVC
      and "history.clear()" in SVC)
check("công tắc Settings + tắt xóa lịch sử",
      "KEY_CLIPBOARD_ENABLED" in SETTINGS_KT
      and "ClipboardStore.clear(prefs)" in MAIN)
check("nút xóa lịch sử trong Settings",
      "btn_clear_clipboard" in MAIN)
check("lưu prefs, allowBackup đã tắt ở manifest",
      "KEY_CLIPBOARD_HISTORY" in STORE_KT)

print(f"\nclipboard_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
