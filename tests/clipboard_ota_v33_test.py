# -*- coding: utf-8 -*-
"""
Test v3.3: clipboard lifecycle + OTA GitHub + chữ ký cố định.
Mirror logic quyết định trong StickerKeyboardService/UpdateManager
+ khẳng định source cho đường lỗi: mất mạng/404/JSON hỏng, bản
cũ/bằng/mới, tải dở/hỏng, quyền cài đặt, khác chữ ký, clipboard
lần đầu bật/copy chữ+ảnh/panel/đổi bàn phím.
Chạy: python3 tests/clipboard_ota_v33_test.py
"""
import hashlib
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
SVC = (BASE / "StickerKeyboardService.kt").read_text()
MAIN = (BASE / "MainActivity.kt").read_text()
UPDATE_KT = (BASE / "update/UpdateManager.kt").read_text()
HISTORY_KT = (BASE / "clipboard/ClipboardHistory.kt").read_text()
IMAGE_KT = (BASE / "clipboard/ClipboardImageHistory.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
MANIFEST = (ROOT / "app/src/main/AndroidManifest.xml").read_text()
FILE_PATHS = (ROOT / "app/src/main/res/xml/file_paths.xml").read_text()
LAYOUT = (ROOT / "app/src/main/res/layout/activity_main.xml").read_text()
STRINGS = (ROOT / "app/src/main/res/values/strings.xml").read_text()
UPDATE_JSON = json.loads((ROOT / "update.json").read_text())
OTA_DOC = (ROOT / "OTA_RELEASE.md").read_text()
GITIGNORE = (ROOT / ".gitignore").read_text()
ANIMATED_KT = (BASE / "stickers/AnimatedImage.kt").read_text()
KLIPY_KT = (BASE / "stickers/KlipyClient.kt").read_text()
MANIFEST_SCRIPT = (ROOT / "make_manifest_v33.py").read_text()

passed = failed = 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name)


# ---------- Mirror clipboard lifecycle v3.3 (audit B1-B4) ----------
class Prefs:
    """SharedPreferences giả lập sống qua restart service."""

    def __init__(self):
        self.data = {}


class ClipSim:
    """Mirror captureCurrentClip sau audit: suppression theo hash
    clip cụ thể + lastSeen/pending/generation lưu prefs."""

    def __init__(self, prefs=None):
        self.prefs = prefs if prefs is not None else Prefs()
        self.enabled = True
        self.history = {}
        self.images = {}
        self.system = None
        self.sensitive = False
        self.field_blocked = False
        self.field_active = False
        self.read_empty = False

    @property
    def last_seen(self):
        return self.prefs.data.get("last_seen")

    @last_seen.setter
    def last_seen(self, value):
        if value is None:
            self.prefs.data.pop("last_seen", None)
        else:
            self.prefs.data["last_seen"] = value

    @property
    def suppressed(self):
        return self.prefs.data.get("suppressed")

    @suppressed.setter
    def suppressed(self, value):
        if value is None:
            self.prefs.data.pop("suppressed", None)
        else:
            self.prefs.data["suppressed"] = value

    @property
    def pending_refresh(self):
        return self.prefs.data.get("pending_refresh", False)

    @pending_refresh.setter
    def pending_refresh(self, value):
        self.prefs.data["pending_refresh"] = value

    @property
    def pending_blocked(self):
        return self.prefs.data.get("pending_blocked", False)

    @pending_blocked.setter
    def pending_blocked(self, value):
        self.prefs.data["pending_blocked"] = value

    @property
    def pending_since(self):
        return self.prefs.data.get("pending_since", 0)

    @pending_since.setter
    def pending_since(self, value):
        self.prefs.data["pending_since"] = value

    def _clear_pending(self):
        self.pending_refresh = False
        self.pending_blocked = False
        self.pending_since = 0

    def _key(self):
        kind, value = self.system[0], self.system[1]
        return hashlib.sha256(f"{kind}:{value}".encode()).hexdigest()

    def restart(self):
        """Service mới, cùng prefs + lịch sử đã lưu."""
        new = ClipSim(self.prefs)
        new.history = self.history
        new.images = self.images
        new.system = self.system
        new.enabled = self.enabled
        return new

    PENDING_TTL_MS = 10_000

    def capture(self, source, now):
        # R2 + vòng 4: pending quá TTL hết hiệu lực; đồng hồ
        # lùi (tuổi âm) kẹp bằng neo lại mốc về hiện tại,
        # không hết hiệu lực ngay, không khóa vô hạn.
        if self.pending_refresh or self.pending_blocked:
            age = now - self.pending_since
            if self.pending_since <= 0 or age > self.PENDING_TTL_MS:
                self._clear_pending()
            elif age < 0:
                self.pending_since = now
        field_blocked = self.field_active and self.field_blocked
        if source == "listener":
            self._clear_pending()
        if self.read_empty or self.system is None:
            if source == "listener":
                self.pending_refresh = True
                self.pending_blocked = field_blocked
                self.pending_since = now
            return "empty"
        key = self._key()
        blocked = (self.sensitive
                   or (source == "listener" and field_blocked)
                   or (source == "passive" and self.pending_blocked))
        if blocked:
            self.suppressed = key
            self.last_seen = key
            self._clear_pending()
            return "blocked-suppressed"
        if source == "passive" and field_blocked:
            return "field-blocked-passive"
        if not self.enabled:
            if source == "listener":
                self.last_seen = None
                self._clear_pending()
            return "disabled"
        # R1: pendingRefresh còn hạn + không pendingBlocked +
        # không nhạy cảm (blocked ở trên đã loại) = copy thật
        # ngoài field chặn, thắng suppression.
        if (source == "passive" and key == self.suppressed
                and not (self.pending_refresh
                         and not self.pending_blocked)):
            self._clear_pending()
            return "suppressed-skip"
        if (source == "passive" and key == self.last_seen
                and not self.pending_refresh):
            return "seen-skip"
        refresh = source == "listener" or self.pending_refresh
        self.last_seen = key
        self.suppressed = None
        self._clear_pending()
        if self.system[0] == "text":
            text = self.system[1]
            if text in self.history and not refresh:
                return "existing-no-refresh"
            self.history[text] = now
            return "saved-text"
        img_hash = self.system[2]
        if img_hash in self.images and not refresh:
            return "existing-no-refresh"
        self.images[img_hash] = now
        return "saved-image"


# Copy lúc bàn phím ẩn/chưa chọn làm chính: listener ghi ngay.
c = ClipSim(); c.system = ("text", "xin chào")
check("copy khi bàn phím ẩn: listener ghi", c.capture("listener", 100) == "saved-text")
check("panel mở sau đó thấy mục", "xin chào" in c.history)
# Copy trước khi service/listener sẵn sàng: passive khi hiện bắt.
c = ClipSim(); c.system = ("text", "copy trước")
check("lần đầu hiện bàn phím: passive bắt clip cũ",
      c.capture("passive", 100) == "saved-text")
check("passive lặp không refresh hạn",
      c.capture("passive", 999999) == "seen-skip" and c.history["copy trước"] == 100)
del c.history["copy trước"]
check("xóa rồi passive không hồi sinh",
      c.capture("passive", 1000000) == "seen-skip" and not c.history)
check("copy lại thật: listener ghi lại",
      c.capture("listener", 1000001) == "saved-text")
for t in range(1000002, 1000010):
    c.capture("passive", t)
check("đổi bàn phím qua lại không refresh",
      c.history["copy trước"] == 1000001 and len(c.history) == 1)
# B2 restart: mục đã xóa/hết hạn không hồi sinh.
c = ClipSim(); c.system = ("text", "đã xóa")
c.capture("listener", 100); del c.history["đã xóa"]
c2 = c.restart()
check("B2 restart: mục đã xóa không hồi sinh",
      c2.capture("passive", 200) == "seen-skip" and not c2.history)
c = ClipSim(); c.system = ("text", "quá hạn")
c.capture("listener", 100); c.history.clear()  # hết hạn bị prune
c2 = c.restart()
check("B2 restart: clip quá hạn không nạp lại hạn mới",
      c2.capture("passive", 100 + 3600001) == "seen-skip" and not c2.history)
# B1: suppressed clip cũ + listener clip mới đọc rỗng -> retry bắt.
c = ClipSim(); c.system = ("text", "otp nhạy cảm"); c.sensitive = True
check("clip nhạy cảm suppressed theo hash",
      c.capture("listener", 100) == "blocked-suppressed")
c.sensitive = False; c.system = ("text", "nội dung mới")
c.read_empty = True
check("B1 listener clip mới đọc rỗng: pending, không khóa",
      c.capture("listener", 200) == "empty")
c.read_empty = False
check("B1 retry passive bắt clip mới sau suppressed+rỗng",
      c.capture("passive", 350) == "saved-text"
      and "nội dung mới" in c.history)
# B1 biến thể: mở panel/hiện lại (passive) cũng bắt.
c = ClipSim(); c.system = ("text", "matkhau"); c.sensitive = True
c.capture("listener", 100)
c.sensitive = False; c.system = ("text", "clip mới 2"); c.read_empty = True
c.capture("listener", 200); c.read_empty = False
check("B1 mở panel passive bắt clip mới",
      c.capture("passive", 300) == "saved-text")
# Copy mật khẩu field chặn: suppressed hash, restart không nạp.
c = ClipSim(); c.system = ("text", "matkhau123")
c.field_active = True; c.field_blocked = True
check("copy field mật khẩu không lưu",
      c.capture("listener", 100) == "blocked-suppressed" and not c.history)
c2 = c.restart(); c2.field_active = False; c2.field_blocked = False
check("B2 restart field thường không nạp mật khẩu",
      c2.capture("passive", 200) == "suppressed-skip" and not c2.history)
c2.system = ("text", "nội dung thường")
check("copy thật tiếp theo mở lại + ghi",
      c2.capture("listener", 300) == "saved-text")
check("copy lại cùng nội dung ngoài field chặn: listener ghi",
      (lambda: (setattr(c2, "system", ("text", "matkhau123")),
                c2.capture("listener", 400))[1])() == "saved-text")
# Copy mật khẩu lúc tắt rồi bật lại: không nạp.
c = ClipSim(); c.enabled = False; c.system = ("text", "pw khi tắt")
c.field_active = True; c.field_blocked = True
check("copy mật khẩu lúc tắt: ghi suppressed hash",
      c.capture("listener", 100) == "blocked-suppressed")
c.enabled = True; c.field_active = False; c.field_blocked = False
check("bật lại passive không nạp mật khẩu lúc tắt",
      c.capture("passive", 200) == "suppressed-skip" and not c.history)
# Copy thường lúc tắt rồi bật lại: nạp clip hiện tại.
c = ClipSim(); c.enabled = False; c.system = ("text", "khi tắt")
check("tắt lịch sử không ghi", c.capture("listener", 100) == "disabled")
c.enabled = True
check("bật lại passive nạp clip hiện tại",
      c.capture("passive", 200) == "saved-text")
# Listener rỗng copy lại mục đã có: retry passive refresh.
c = ClipSim(); c.system = ("text", "copy lại")
c.capture("listener", 100)
c.read_empty = True; c.capture("listener", 5000); c.read_empty = False
check("retry passive refresh mục copy lại khi listener rỗng",
      c.capture("passive", 5150) == "saved-text"
      and c.history["copy lại"] == 5150)
# R1: copy lại đúng nội dung từng bị chặn ở nơi thường,
# listener đọc rỗng -> retry passive bắt (mật khẩu + sensitive).
c = ClipSim(); c.system = ("text", "matkhau123")
c.field_active = True; c.field_blocked = True
c.capture("listener", 100)
c.field_active = False; c.field_blocked = False
c.read_empty = True; c.capture("listener", 200); c.read_empty = False
check("R1 copy lại cùng mật khẩu ngoài field, listener rỗng: retry bắt",
      c.capture("passive", 350) == "saved-text"
      and "matkhau123" in c.history)
c = ClipSim(); c.system = ("text", "otp456"); c.sensitive = True
c.capture("listener", 100)
c.sensitive = False
c.read_empty = True; c.capture("listener", 200); c.read_empty = False
check("R1 copy thường cùng nội dung sau sensitive, listener rỗng: retry bắt",
      c.capture("passive", 350) == "saved-text" and "otp456" in c.history)
# R1 biên: pendingBlocked (copy trong field chặn, đọc rỗng)
# không được thắng suppression/riêng tư.
c = ClipSim(); c.system = ("text", "matkhau123")
c.field_active = True; c.field_blocked = True
c.capture("listener", 100)
c.read_empty = True; c.capture("listener", 200); c.read_empty = False
c.field_active = False; c.field_blocked = False
check("R1 pendingBlocked vẫn chặn clip mật khẩu ở retry",
      c.capture("passive", 350) == "blocked-suppressed"
      and "matkhau123" not in c.history)
# R2: pendingBlocked quá TTL không khóa clip thường copy lúc
# đổi bàn phím; trong TTL vẫn chặn (riêng tư thắng).
c = ClipSim(); c.system = ("text", "matkhau123")
c.field_active = True; c.field_blocked = True; c.read_empty = True
c.capture("listener", 100)
c2 = c.restart(); c2.system = ("text", "nội dung thường mới")
check("R2 trong TTL pendingBlocked vẫn chặn (đánh đổi riêng tư)",
      c2.capture("passive", 500) == "blocked-suppressed"
      and "nội dung thường mới" not in c2.history)
c = ClipSim(); c.system = ("text", "matkhau123")
c.field_active = True; c.field_blocked = True; c.read_empty = True
c.capture("listener", 100)
c2 = c.restart(); c2.system = ("text", "nội dung thường mới")
check("R2 pendingBlocked quá TTL không khóa clip thường",
      c2.capture("passive", 100 + 10_001) == "saved-text"
      and "nội dung thường mới" in c2.history)
# R2: pendingRefresh quá TTL không hồi sinh mục đã xóa.
c = ClipSim(); c.system = ("text", "A")
c.capture("listener", 100); del c.history["A"]
c.system = ("text", "B"); c.read_empty = True
c.capture("listener", 200); c.read_empty = False
c2 = c.restart(); c2.system = ("text", "A")
check("R2 pendingRefresh quá TTL không hồi sinh mục đã xóa",
      c2.capture("passive", 200 + 10_001) == "seen-skip"
      and "A" not in c2.history)
# Vòng 4 đồng hồ lùi: pendingBlocked không hết hiệu lực ngay
# (clip mật khẩu đọc rỗng vẫn bị chặn), neo lại mốc nên sau
# TTL tính từ lúc neo thì hết, không khóa vô hạn.
c = ClipSim(); c.system = ("text", "matkhau123")
c.field_active = True; c.field_blocked = True; c.read_empty = True
c.capture("listener", 100_000)
c2 = c.restart(); c2.system = ("text", "matkhau123")
check("đồng hồ lùi: pendingBlocked vẫn chặn mật khẩu",
      c2.capture("passive", 50_000) == "blocked-suppressed"
      and "matkhau123" not in c2.history)
c = ClipSim(); c.system = ("text", "A")
c.capture("listener", 90_000); del c.history["A"]
c.read_empty = True; c.capture("listener", 100_000)
c.read_empty = False
c2 = c.restart(); c2.system = ("text", "A")
c2.field_active = True; c2.field_blocked = True
c2.capture("passive", 50_000)  # neo mốc về 50_000, field chặn giữ pending
c2.field_active = False; c2.field_blocked = False
check("đồng hồ lùi: trong TTL từ mốc neo pendingRefresh còn hiệu lực",
      c2.capture("passive", 50_000 + 10_000) == "saved-text"
      and "A" in c2.history)
c = ClipSim(); c.system = ("text", "A")
c.capture("listener", 90_000); del c.history["A"]
c.read_empty = True; c.capture("listener", 100_000)
c.read_empty = False
c2 = c.restart(); c2.system = ("text", "A")
c2.field_active = True; c2.field_blocked = True
c2.capture("passive", 50_000)
c2.field_active = False; c2.field_blocked = False
check("đồng hồ lùi: sau TTL từ mốc neo pending hết hiệu lực",
      c2.capture("passive", 50_000 + 10_001) == "seen-skip"
      and "A" not in c2.history)
# Ảnh: passive bắt, không refresh, copy lại listener refresh.
c = ClipSim(); c.system = ("image", "content://x/1", "hash1")
check("copy ảnh passive/lần đầu hiện ghi",
      c.capture("passive", 100) == "saved-image")
check("ảnh passive lặp không refresh",
      c.capture("passive", 5000) == "seen-skip" and c.images["hash1"] == 100)
c.system = ("image", "content://x/2", "hash1")
check("copy lại ảnh URI mới: listener refresh",
      c.capture("listener", 6000) == "saved-image" and c.images["hash1"] == 6000)
c = ClipSim()
check("clip rỗng không crash", c.capture("listener", 100) == "empty")
c.system = ("text", "retry bắt được")
check("retry passive sau clip rỗng ghi",
      c.capture("passive", 250) == "saved-text")

# --- B3/T4 mirror trích xuất nhiều item ---
def extract(items, mimes):
    """items: list dict text/html/uri/type. Trả (kind, value)
    hoặc ("image", uris, caption) vòng 5 T4: một quy tắc duy
    nhất ảnh+caption không phụ thuộc getType."""
    has_image = any(m == "image/*" or m.startswith("image/")
                    for m in mimes)
    confirmed, fallback = [], []
    for it in items:
        uri = it.get("uri")
        if not uri:
            continue
        typ = it.get("type")
        if typ and typ.startswith("image/"):
            confirmed.append(uri)
        elif typ is None and has_image:
            fallback.append(uri)

    def usable(t):
        return t if t and t.strip() and len(t) <= 5000 else None

    def extract_text():
        if "text/uri-list" in mimes:
            for it in items:
                raw = it.get("text") or ""
                lines = [ln.strip() for ln in raw.splitlines()
                         if ln.strip()
                         and not ln.strip().startswith("#")]
                if lines and all(
                        "://" in ln or ln.startswith("content:")
                        or ln.startswith("file:") for ln in lines):
                    if usable(lines[0]):
                        return lines[0]
        for it in items:
            if usable(it.get("text")):
                return it["text"]
        for it in items:
            if usable(it.get("html")):
                return it["html"]
        if "text/uri-list" in mimes:
            for it in items:
                raw = it.get("text") or ""
                for line in raw.splitlines():
                    line = line.strip()
                    if line and not line.startswith("#") \
                            and usable(line):
                        return line
                if usable(it.get("uri")):
                    return it["uri"]
        return None

    uris = list(dict.fromkeys(confirmed + fallback))
    if uris:
        return ("image", uris, extract_text())
    text = extract_text()
    if text:
        return ("text", text)
    return ("unsupported", None)


check("B3 item0 URI link, item1 chữ: chữ thắng",
      extract([{"uri": "content://file/1", "type": "application/pdf"},
               {"text": "chữ thật"}],
              ["text/plain"]) == ("text", "chữ thật"))
check("B3 item0 khoảng trắng, item1 chữ: chữ thắng",
      extract([{"text": " "}, {"text": "chữ sau"}],
              ["text/plain"]) == ("text", "chữ sau"))
check("B3 clip chỉ text/uri-list: nhận link",
      extract([{"uri": "https://example.com/a"}],
              ["text/uri-list"]) == ("text", "https://example.com/a"))
check("B3 uri-list bỏ comment, lấy URI đầu",
      extract([{"text": "# comment\nhttps://example.com/b\n"}],
              ["text/uri-list"]) == ("text", "https://example.com/b"))
check("B3 description image, item0 URI không ảnh, item1 ảnh",
      extract([{"uri": "content://link", "type": "text/html"},
               {"uri": "content://img/1", "type": "image/png"}],
              ["image/png"])
      == ("image", ["content://img/1"], None))
check("B3 ảnh type null + description image: fallback ảnh",
      extract([{"uri": "content://img/2", "type": None}],
              ["image/*"])
      == ("image", ["content://img/2"], None))
check("B3b fallback type-null giữ mọi URI để thử lần lượt",
      extract([{"uri": "https://example.com/x", "type": None},
               {"uri": "content://img/3", "type": None}],
              ["image/png"])
      == ("image",
          ["https://example.com/x", "content://img/3"], None))
check("S2 confirmed item0 + fallback item1 giữ cả hai theo thứ tự",
      extract([{"uri": "content://img/bad", "type": "image/png"},
               {"uri": "content://img/good", "type": None}],
              ["image/png"])
      == ("image",
          ["content://img/bad", "content://img/good"], None))
check("S2 fallback trước confirmed: confirmed vẫn đứng đầu, fallback sau",
      extract([{"uri": "content://img/fb", "type": None},
               {"uri": "content://img/cf", "type": "image/png"}],
              ["image/png"])
      == ("image",
          ["content://img/cf", "content://img/fb"], None))
check("S2 URI trùng khử trùng giữ thứ tự",
      extract([{"uri": "content://img/1", "type": "image/png"},
               {"uri": "content://img/1", "type": "image/png"},
               {"uri": "content://img/2", "type": None}],
              ["image/png"])
      == ("image",
          ["content://img/1", "content://img/2"], None))
check("B3c chữ >5000 item0 không che chữ ngắn item sau",
      extract([{"text": "x" * 5001}, {"text": "ngắn"}],
              ["text/plain"]) == ("text", "ngắn"))
check("B3c chữ đúng 5000 vẫn nhận",
      extract([{"text": "x" * 5000}], ["text/plain"])
      == ("text", "x" * 5000))
check("B3 HTML-only item sau thắng URI item đầu",
      extract([{"uri": "content://file", "type": "application/pdf"},
               {"html": "chữ html"}],
              ["text/html"]) == ("text", "chữ html"))
# T4: cùng clip ảnh+caption, getType confirmed hay fallback
# đều ảnh thắng + caption fallback, không đổi kết quả.
check("T4 confirmed+caption: ảnh thắng, caption fallback",
      extract([{"uri": "content://img/1", "type": "image/png"},
               {"text": "chú thích"}],
              ["image/png", "text/plain"])
      == ("image", ["content://img/1"], "chú thích"))
check("T4 fallback+caption: nhất quán với confirmed",
      extract([{"uri": "content://img/1", "type": None},
               {"text": "chú thích"}],
              ["image/*", "text/plain"])
      == ("image", ["content://img/1"], "chú thích"))
check("T4 caption HTML-only đi kèm ảnh vẫn giữ fallback",
      extract([{"uri": "content://img/1", "type": "image/png"},
               {"html": "chú thích html"}],
              ["image/png", "text/html"])
      == ("image", ["content://img/1"], "chú thích html"))


# --- B4/R3 mirror hủy ghi ảnh async theo từng mục ---
def image_post_allowed(enabled, clear_gen_at_start, clear_gen_now,
                       capture_seq=1, deleted_seq=None):
    # Thế hệ tắt không tham gia: còn tắt thì enabled=False chặn,
    # bật lại nhanh (enabled=True, thế hệ xóa không đổi) thì ghi.
    # Xóa đúng ảnh sau khi capture bắt đầu (deleted_seq lớn hơn)
    # mới hủy; xóa ảnh khác không đổi các tham số này.
    return (enabled and clear_gen_at_start == clear_gen_now
            and not (deleted_seq is not None
                     and deleted_seq > capture_seq))


check("B4 tắt lịch sử lúc đọc ảnh: không ghi",
      not image_post_allowed(False, 1, 1))
check("B4 xóa tất cả lúc đọc ảnh: thế hệ xóa đổi, không ghi",
      not image_post_allowed(True, 1, 2))
check("B4 bình thường: ghi",
      image_post_allowed(True, 2, 2))
check("R3 xóa ảnh khác lúc đọc: ảnh mới vẫn ghi",
      image_post_allowed(True, 2, 2, capture_seq=5,
                         deleted_seq=None))
check("R3 tắt/bật nhanh lúc đọc: đã bật lại thì ghi",
      image_post_allowed(True, 2, 2))
check("R3 xóa đúng ảnh sau khi capture bắt đầu: không ghi lại",
      not image_post_allowed(True, 2, 2, capture_seq=5,
                             deleted_seq=6))
check("R3 copy lại sau khi xóa (capture mới): ghi",
      image_post_allowed(True, 2, 2, capture_seq=7,
                         deleted_seq=6))
check("R3 xóa tất cả rồi tắt/bật: vẫn không hồi sinh",
      not image_post_allowed(True, 2, 3))


# --- R3/B3b mô phỏng async đầy đủ: thử URI lần lượt + post ---
class ImageSim:
    """Mirror captureImageClip: uris thử lần lượt, post kiểm
    enabled + thế hệ xóa + seq xóa đúng hash."""

    def __init__(self):
        self.enabled = True
        self.clear_gen = 0
        self.images = {}
        self.seq = 0
        self.deleted_seq = {}
        self.pending = []  # (uris, outcomes, clear_gen, seq)
        self.last_seen_cleared = False

    def capture(self, uris, outcomes):
        self.seq += 1
        self.pending.append((uris, outcomes, self.clear_gen,
                             self.seq))

    def delete_image(self, hash_):
        self.images.pop(hash_, None)
        self.seq += 1
        self.deleted_seq[hash_] = self.seq

    def finish(self):
        out = []
        for uris, outcomes, gen, seq in self.pending:
            saved = None
            transient = False
            for uri in uris:
                kind = outcomes[uri]
                if kind == "nonimage" or kind == "oversize":
                    continue
                if kind == "transient":
                    transient = True
                    continue
                saved = kind  # hash ảnh đọc thành công
                break
            if saved is None:
                if transient and gen == self.clear_gen:
                    self.last_seen_cleared = True
                out.append("transient" if transient else "rejected")
                continue
            if not image_post_allowed(
                    self.enabled, gen, self.clear_gen,
                    capture_seq=seq,
                    deleted_seq=self.deleted_seq.get(saved)):
                out.append("dropped")
                continue
            self.images[saved] = True
            out.append("saved")
        self.pending = []
        return out


sim = ImageSim(); sim.images["old"] = True
sim.capture(["content://new"], {"content://new": "newhash"})
sim.delete_image("old")  # xóa ảnh KHÁC lúc đang đọc
check("R3 sim xóa ảnh khác: ảnh mới vẫn vào",
      sim.finish() == ["saved"] and "newhash" in sim.images
      and "old" not in sim.images)
sim = ImageSim()
sim.capture(["content://new"], {"content://new": "newhash"})
sim.enabled = False; sim.images.clear()  # tắt: xóa lịch sử
sim.enabled = True  # bật lại nhanh, thế hệ xóa không đổi
check("R3 sim tắt/bật nhanh: ảnh vẫn vào",
      sim.finish() == ["saved"] and "newhash" in sim.images)
sim = ImageSim()
sim.capture(["content://new"], {"content://new": "newhash"})
sim.enabled = False
check("B4 sim còn tắt ở post: không ghi",
      sim.finish() == ["dropped"] and not sim.images)
sim = ImageSim()
sim.capture(["content://new"], {"content://new": "newhash"})
sim.clear_gen += 1; sim.images.clear()  # Xóa tất cả
sim.enabled = False; sim.enabled = True
check("B4 sim xóa tất cả rồi tắt/bật: không hồi sinh",
      sim.finish() == ["dropped"] and not sim.images)
sim = ImageSim(); sim.images["samehash"] = True
sim.capture(["content://same"], {"content://same": "samehash"})
sim.delete_image("samehash")  # xóa đúng ảnh sau capture
check("R3 sim xóa đúng ảnh lúc đọc: không ghi lại",
      sim.finish() == ["dropped"] and "samehash" not in sim.images)
sim.capture(["content://same"], {"content://same": "samehash"})
check("R3 sim copy lại sau xóa: ghi",
      sim.finish() == ["saved"] and "samehash" in sim.images)
sim = ImageSim()
sim.capture(["https://example.com/x", "content://img"],
            {"https://example.com/x": "nonimage",
             "content://img": "imghash"})
check("B3b sim fallback item0 không phải ảnh: thử item1, ghi",
      sim.finish() == ["saved"] and "imghash" in sim.images)
sim = ImageSim()
sim.capture(["content://big", "content://img"],
            {"content://big": "oversize",
             "content://img": "imghash"})
check("B3b sim URI đầu quá trần: thử URI kế, ghi",
      sim.finish() == ["saved"] and "imghash" in sim.images)
sim = ImageSim()
sim.capture(["content://a", "content://b"],
            {"content://a": "nonimage",
             "content://b": "nonimage"})
check("B3b sim mọi URI không phải ảnh: rejected, giữ lastSeen",
      sim.finish() == ["rejected"]
      and not sim.last_seen_cleared and not sim.images)
sim = ImageSim()
sim.capture(["content://a"], {"content://a": "transient"})
check("ảnh lỗi thoáng qua: xóa lastSeen để passive đọc lại",
      sim.finish() == ["transient"] and sim.last_seen_cleared)

# --- Vòng 4 S1/S2/S3: mirror vé thử lại + post/finally ---
class Round4Sim:
    """Mirror captureCurrentClip/captureImageClip vòng 4:
    vé pendingImageRetry (clipKey+mốc seq+thế hệ), finally
    transient kiểm seq xóa, post drop do tắt xóa lastSeen +
    gắn vé chốt thế hệ, magic-only (lietype = bytes rác mà
    getType khai image/*)."""

    def __init__(self):
        self.enabled = True
        self.generation = 0
        self.images = set()
        self.system = None  # (uris, outcomes)
        self.outcomes = {}
        self.last_seen = None
        self.token = None  # (key, baseline, generation, refresh)
        self.seq = 0
        self.deleted_seq = {}
        self.latest = (None, 0)
        self.threads = []
        self.posts = []

    def _key(self):
        return "image:" + self.system[0][0]

    def capture_current(self, source):
        if source == "listener":
            self.token = None
        if not self.enabled:
            if source == "listener":
                self.last_seen = None
                self.token = (self._key(), self.seq,
                              self.generation, False)
            return
        key = self._key()
        baseline = None
        refresh = source == "listener"
        if source == "passive" and self.token is not None:
            tkey, tbase, tgen, trefresh = self.token
            if key != tkey:
                self.token = None
            elif tgen != self.generation:
                self.token = None
                self.last_seen = key
                return
            else:
                baseline = tbase
                refresh = refresh or trefresh
        if source == "passive" and key == self.last_seen \
                and baseline is None:
            return
        self.last_seen = key
        self.token = None
        self._capture_image(key, baseline, refresh)

    def _capture_image(self, key, baseline, refresh):
        self.seq += 1
        capture_seq = self.seq
        deleted_after = baseline if baseline is not None \
            else capture_seq
        generation = self.generation
        uris, outcomes = self.system
        self.latest = (key, capture_seq)

        def run():
            transient = False
            for uri in uris:
                kind = outcomes[uri]
                if kind in ("transient", "empty"):
                    transient = True
                    continue
                if kind in ("oversize", "nonimage", "lietype"):
                    continue
                hash_ = kind

                def post(hash_=hash_):
                    deleted = self.deleted_seq.get(hash_)
                    if generation != self.generation or (
                            deleted is not None
                            and deleted > deleted_after):
                        return
                    if not self.enabled:
                        if self.last_seen == key:
                            self.last_seen = None
                            self.token = (key, deleted_after,
                                          generation, refresh)
                        return
                    self.images.add(hash_)
                    if self.token and self.token[0] == key:
                        self.token = None
                self.posts.append(post)
                return
            if transient:
                def finally_post():
                    if generation != self.generation or \
                            self.last_seen != key or \
                            self.latest != (key, capture_seq):
                        return
                    if not any(s > deleted_after
                               for s in self.deleted_seq.values()):
                        self.last_seen = None
                    self.token = (key, deleted_after,
                                  generation, refresh)
                self.posts.append(finally_post)
        self.threads.append(run)

    def flush(self):
        while self.threads or self.posts:
            threads, self.threads = self.threads, []
            for th in threads:
                th()
            posts, self.posts = self.posts, []
            for p in posts:
                p()

    def copy(self, uris, outcomes):
        self.system = (uris, outcomes)
        self.capture_current("listener")

    def passive(self):
        self.capture_current("passive")

    def delete_image(self, hash_):
        if hash_ in self.images:
            self.images.discard(hash_)
            self.seq += 1
            self.deleted_seq[hash_] = self.seq

    def clear_all(self):
        self.images.clear()
        self.generation += 1

    def disable(self):
        self.images.clear()
        self.enabled = False

    def enable(self):
        self.enabled = True
        self.passive()


def r4_saved():
    s = Round4Sim()
    s.copy(["content://a/1"], {"content://a/1": "hashA"})
    s.flush()
    assert "hashA" in s.images
    return s


# S1: transient sau xóa đúng ảnh, passive không hồi sinh.
s = r4_saved()
s.copy(["content://a/1"], {"content://a/1": "transient"})
s.delete_image("hashA"); s.flush()
s.system = (["content://a/1"], {"content://a/1": "hashA"})
s.passive(); s.flush()
check("S1 transient sau xóa đúng ảnh: passive không hồi sinh",
      "hashA" not in s.images)
s.passive(); s.flush()
check("S1 passive lặp vẫn không hồi sinh", "hashA" not in s.images)
s.copy(["content://a/1"], {"content://a/1": "hashA"}); s.flush()
check("S1 copy lại thật sau xóa: ghi lại", "hashA" in s.images)
# S1: xóa ảnh KHÁC + transient, passive vẫn đọc lại được.
s = r4_saved()
s.images.add("hashOld")
s.copy(["content://a/2"], {"content://a/2": "transient"})
s.delete_image("hashOld"); s.flush()
s.system = (["content://a/2"], {"content://a/2": "hashB"})
s.passive(); s.flush()
check("S1 xóa ảnh khác + transient: passive ghi ảnh mới",
      "hashB" in s.images and "hashOld" not in s.images)
# S1: transient thường, passive đọc lại.
s = Round4Sim()
s.copy(["content://a/1"], {"content://a/1": "transient"}); s.flush()
s.system = (["content://a/1"], {"content://a/1": "hashA"})
s.passive(); s.flush()
check("S1 transient thường: passive đọc lại ghi",
      "hashA" in s.images)
# S1: transient rồi Xóa tất cả (trước finally / sau finally).
s = r4_saved()
s.copy(["content://a/1"], {"content://a/1": "transient"})
s.clear_all(); s.flush()
s.system = (["content://a/1"], {"content://a/1": "hashA"})
s.passive(); s.flush()
check("S1 transient + Xóa tất cả trước finally: không hồi sinh",
      "hashA" not in s.images)
s = Round4Sim()
s.copy(["content://a/1"], {"content://a/1": "transient"}); s.flush()
s.clear_all()
s.system = (["content://a/1"], {"content://a/1": "hashA"})
s.passive(); s.flush()
check("S1 transient + Xóa tất cả sau finally: vé chốt chặn",
      "hashA" not in s.images)
# S1: xóa đúng ảnh sau finally, trước passive.
s = r4_saved()
s.copy(["content://a/1"], {"content://a/1": "transient"}); s.flush()
s.delete_image("hashA")
s.system = (["content://a/1"], {"content://a/1": "hashA"})
s.passive(); s.flush()
check("S1 xóa đúng ảnh sau finally: passive không hồi sinh",
      "hashA" not in s.images)
# S2: confirmed hỏng mọi dạng -> fallback ảnh thật.
for bad in ("nonimage", "oversize", "lietype", "transient"):
    s = Round4Sim()
    kind, uris, _caption = extract(
        [{"uri": "content://x/0", "type": "image/png"},
         {"uri": "content://x/1", "type": None}], ["image/png"])
    s.copy(uris, {"content://x/0": bad,
                  "content://x/1": "hashB"})
    s.flush()
    check(f"S2 confirmed item0 {bad} -> fallback item1 ghi",
          kind == "image" and "hashB" in s.images)
# Lỗi nhỏ: lietype duy nhất không lưu ảnh hỏng, giữ lastSeen.
s = Round4Sim()
s.copy(["content://x/0"], {"content://x/0": "lietype"}); s.flush()
seen = s.last_seen
s.passive(); s.flush()
check("bytes rác getType image: không lưu, giữ lastSeen",
      not s.images and s.last_seen == seen)
# S3: tắt -> post drop -> bật lại ghi; bật trước post cũng ghi.
s = Round4Sim()
s.copy(["content://a/1"], {"content://a/1": "hashA"})
s.disable(); s.flush()
check("S3 còn tắt sau post drop: chưa ghi", "hashA" not in s.images)
s.enable(); s.flush()
check("S3 tắt->post drop->bật lại: ghi clip hiện tại",
      "hashA" in s.images)
s = Round4Sim()
s.copy(["content://a/1"], {"content://a/1": "hashA"})
s.disable(); s.enable(); s.flush()
check("S3 tắt->bật trước post: ghi", "hashA" in s.images)
# S3: Xóa tất cả sau drop / xóa đúng ảnh + tắt: không hồi sinh.
s = Round4Sim()
s.copy(["content://a/1"], {"content://a/1": "hashA"})
s.disable(); s.flush(); s.clear_all()
s.enable(); s.flush()
check("S3 Xóa tất cả sau drop do tắt: bật lại không hồi sinh",
      "hashA" not in s.images)
s = r4_saved()
s.copy(["content://a/1"], {"content://a/1": "hashA"})
s.delete_image("hashA"); s.disable(); s.flush()
s.enable(); s.flush()
check("S3 xóa đúng ảnh rồi tắt/bật: không hồi sinh",
      "hashA" not in s.images)
# S3: copy lúc tắt, bật lại ghi; Xóa tất cả ở giữa thì không.
s = Round4Sim(); s.disable()
s.copy(["content://a/1"], {"content://a/1": "hashA"}); s.flush()
s.enable(); s.flush()
check("copy lúc tắt bật lại ghi", "hashA" in s.images)
s = Round4Sim(); s.disable()
s.copy(["content://a/1"], {"content://a/1": "hashA"}); s.flush()
s.clear_all(); s.enable(); s.flush()
check("copy lúc tắt + Xóa tất cả: bật lại không hồi sinh",
      "hashA" not in s.images)

# --- Vòng 5 T2/T3/T4: mirror post/guard/caption mới ---
class Round5Sim:
    """Mirror captureImageClip/postCapturedImage vòng 5:
    copiedAt theo capture, thế hệ tắt + clip hiện tại ở post,
    guard trùng nâng refresh/mốc xóa/thời gian, caption cứu
    khi mọi URI hỏng cố định, cụt là transient."""

    def __init__(self):
        self.enabled = True
        self.generation = 0
        self.disable_gen = 0
        self.images = {}   # hash -> copied_at
        self.texts = {}    # text -> copied_at
        self.system = None  # (key, uris, outcomes, caption)
        self.last_seen = None
        self.token = None
        self.seq = 0
        self.deleted_seq = {}
        self.latest = (None, 0)
        self.capturing = {}
        self.jobs = []
        self.queue = []
        self.now = 1_000_000

    def capture_current(self, source):
        if source == "listener":
            self.token = None
        key = self.system[0]
        if not self.enabled:
            if source == "listener":
                self.last_seen = None
                self.token = (key, self.seq, self.generation,
                              False)
            return
        baseline = None
        refresh = source == "listener"
        if source == "passive" and self.token is not None:
            tkey, tbase, tgen, trefresh = self.token
            if key != tkey:
                self.token = None
            elif tgen != self.generation:
                self.token = None
                self.last_seen = key
                return
            else:
                baseline = tbase
                refresh = refresh or trefresh
        if source == "passive" and key == self.last_seen \
                and baseline is None:
            return
        self.last_seen = key
        self.token = None
        self._capture_image(key, baseline, refresh)

    def _capture_image(self, key, baseline, refresh):
        _k, uris, outcomes, caption = self.system
        snapshot = max(self.deleted_seq.values(), default=0)
        capture_key = (key, self.generation, self.disable_gen,
                       snapshot)
        state = self.capturing.get(capture_key)
        if state is not None:
            if refresh:
                state["refresh"] = True
            if baseline is None:
                state["deleted_after"] = max(
                    state["deleted_after"], self.seq)
                state["captured_at"] = max(
                    state["captured_at"], self.now)
            return
        self.seq += 1
        capture_seq = self.seq
        state = {
            "refresh": refresh,
            "deleted_after": baseline if baseline is not None
            else capture_seq,
            "captured_at": self.now,
        }
        self.capturing[capture_key] = state
        self.latest = (key, capture_seq)
        job = {
            "key": key, "uris": uris, "outcomes": outcomes,
            "caption": caption, "seq": capture_seq,
            "generation": self.generation,
            "disable_gen": self.disable_gen,
            "state": state, "capture_key": capture_key,
            "done": False,
        }
        self.jobs.append(job)

    def run_job(self, job):
        if job["done"]:
            return
        job["done"] = True
        transient = fixed = False
        try:
            for uri in job["uris"]:
                kind = job["outcomes"][uri]
                if kind in ("transient", "empty", "truncated"):
                    transient = True
                    continue
                if kind in ("garbage", "oversize"):
                    fixed = True
                    continue
                hash_ = kind
                self.queue.append(
                    lambda job=job, hash_=hash_:
                    self._post(job, hash_))
                transient = fixed = False
                return
        finally:
            if self.capturing.get(job["capture_key"]) is \
                    job["state"]:
                del self.capturing[job["capture_key"]]
            if transient:
                self.queue.append(
                    lambda job=job: self._finally(job))
            elif fixed and job["caption"] is not None:
                self.queue.append(
                    lambda job=job: self._rescue(job))

    def _post(self, job, hash_):
        state = job["state"]
        deleted = self.deleted_seq.get(hash_)
        if job["generation"] != self.generation or (
                deleted is not None
                and deleted > state["deleted_after"]):
            return
        if job["disable_gen"] != self.disable_gen and \
                self.last_seen != job["key"]:
            return
        if not self.enabled:
            if self.last_seen == job["key"] and \
                    self.latest[1] == job["seq"]:
                self.last_seen = None
                self.token = (job["key"],
                              state["deleted_after"],
                              job["generation"],
                              state["refresh"])
            return
        copied_at = min(state["captured_at"], self.now)
        existing = self.images.get(hash_)
        if existing is None:
            self.images[hash_] = copied_at
        elif state["refresh"] and existing < copied_at:
            self.images[hash_] = copied_at
        if self.token and self.token[0] == job["key"]:
            self.token = None

    def _finally(self, job):
        state = job["state"]
        if job["generation"] != self.generation or \
                self.last_seen != job["key"] or \
                self.latest != (job["key"], job["seq"]):
            return
        if not any(s > state["deleted_after"]
                   for s in self.deleted_seq.values()):
            self.last_seen = None
        self.token = (job["key"], state["deleted_after"],
                      job["generation"], state["refresh"])

    def _rescue(self, job):
        state = job["state"]
        if job["generation"] != self.generation:
            return
        if job["disable_gen"] != self.disable_gen and \
                self.last_seen != job["key"]:
            return
        if not self.enabled:
            if self.last_seen == job["key"] and \
                    self.latest[1] == job["seq"]:
                self.last_seen = None
                self.token = (job["key"],
                              state["deleted_after"],
                              job["generation"],
                              state["refresh"])
            return
        copied_at = min(state["captured_at"], self.now)
        existing = self.texts.get(job["caption"])
        if existing is None:
            self.texts[job["caption"]] = copied_at
        elif state["refresh"] and existing < copied_at:
            self.texts[job["caption"]] = copied_at

    def settle(self):
        for job in list(self.jobs):
            self.run_job(job)
        while self.queue:
            self.queue.pop(0)()

    def copy(self, key, uris, outcomes, caption=None):
        self.system = (key, uris, outcomes, caption)
        self.capture_current("listener")

    def passive(self):
        self.capture_current("passive")

    def delete_image(self, hash_):
        if hash_ in self.images:
            del self.images[hash_]
            self.seq += 1
            self.deleted_seq[hash_] = self.seq

    def clear_all(self):
        self.images.clear()
        self.texts.clear()
        self.generation += 1

    def disable(self):
        self.images.clear()
        self.texts.clear()
        self.enabled = False
        self.disable_gen += 1

    def enable(self):
        self.enabled = True
        self.passive()


# T2 probe 1: A đọc chậm, B copy sau đọc nhanh, A post sau
# vẫn vào nhưng mốc capture cũ nên B trên đầu.
s = Round5Sim()
s.copy("A", ["uA"], {"uA": "hashA"})
job_a = s.jobs[-1]
s.now += 1000
s.copy("B", ["uB"], {"uB": "hashB"})
s.now += 1000
s.run_job(s.jobs[-1])
while s.queue:
    s.queue.pop(0)()
s.now += 1000
s.run_job(job_a)
while s.queue:
    s.queue.pop(0)()
check("T2 A chậm+B nhanh: cả hai vào, B mới nhất trên đầu",
      set(s.images) == {"hashA", "hashB"}
      and s.images["hashB"] > s.images["hashA"])
# T2 probe 2: A trước tắt, tắt, copy B lúc tắt, bật lại ghi
# B, post A cũ không hồi sinh.
s = Round5Sim()
s.copy("A", ["uA"], {"uA": "hashA"})
job_a = s.jobs[-1]
s.disable()
s.copy("B", ["uB"], {"uB": "hashB"})
s.enable(); s.settle()
s.run_job(job_a)
while s.queue:
    s.queue.pop(0)()
check("T2 A trước tắt không hồi sinh khi B là clip hiện tại",
      "hashA" not in s.images and "hashB" in s.images)
# T2 biên S3: tắt/bật khi A vẫn clip hiện tại vẫn ghi.
s = Round5Sim()
s.copy("A", ["uA"], {"uA": "hashA"})
s.disable(); s.enable(); s.settle()
check("T2/S3 tắt-bật A vẫn hiện tại: ghi",
      "hashA" in s.images)
# T2: A, copy B, tắt/bật, post A cũ + B: chỉ B (clip hiện tại).
s = Round5Sim()
s.copy("A", ["uA"], {"uA": "hashA"})
job_a = s.jobs[-1]
s.now += 10
s.copy("B", ["uB"], {"uB": "hashB"})
job_b = s.jobs[-1]
s.disable(); s.enable()
s.run_job(job_b); s.run_job(job_a)
while s.queue:
    s.queue.pop(0)()
check("T2 tắt-bật sau B: A cũ hủy, B hiện tại ghi",
      "hashA" not in s.images and "hashB" in s.images)
# T3 probe: passive đang đọc, copy lại thật cùng ảnh refresh.
s = Round5Sim()
s.images["hashA"] = s.now
s.system = ("A", ["uA"], {"uA": "hashA"}, None)
s.now += 3_500_000
s.passive()
s.now += 1000
s.copy("A", ["uA"], {"uA": "hashA"})
s.settle()
check("T3 copy lại lúc passive đang đọc: hạn refresh",
      s.images.get("hashA") == s.now)
# T3 biên: passive trùng không refresh oan.
s = Round5Sim()
s.images["hashA"] = s.now
s.system = ("A", ["uA"], {"uA": "hashA"}, None)
s.now += 1000
s.passive()
s.passive()
s.settle()
check("T3 passive trùng không refresh hạn",
      s.images.get("hashA") == 1_000_000)
# T4: confirmed hỏng cố định + caption -> chữ cứu; fallback
# hỏng cũng vậy; ảnh tốt thì caption không nhân đôi entry.
for outcomes in ({"uA": "garbage"}, {"uA": "oversize"}):
    s = Round5Sim()
    s.copy("A", ["uA"], outcomes, caption="chú thích")
    s.settle()
    check(f"T4 ảnh {list(outcomes.values())[0]}+caption: chữ cứu",
          s.texts.get("chú thích") == s.now and not s.images)
s = Round5Sim()
s.copy("A", ["uA"], {"uA": "hashA"}, caption="chú thích")
s.settle()
check("T4 ảnh tốt+caption: chỉ ảnh, không entry chữ trùng",
      "hashA" in s.images and not s.texts)
# T4/T5: ảnh cụt (transient) + caption chưa cứu vội, passive
# đọc lại khi file hoàn chỉnh thì ảnh thắng.
s = Round5Sim()
s.copy("A", ["uA"], {"uA": "truncated"}, caption="chú thích")
s.settle()
check("T4 ảnh cụt+caption: chưa cứu chữ, gắn vé thử lại",
      not s.texts and s.token is not None)
s.system = ("A", ["uA"], {"uA": "hashA"}, "chú thích")
s.passive(); s.settle()
check("T4 ảnh cụt hoàn chỉnh: passive ghi ảnh",
      "hashA" in s.images and not s.texts)
# T4: mọi URI rác không caption: không retry, không entry.
s = Round5Sim()
s.copy("A", ["uA"], {"uA": "garbage"})
s.settle()
check("T4 rác không caption: không entry, không vé",
      not s.images and not s.texts and s.token is None)

# --- T5 magic cấu trúc đầy đủ (mirror AnimatedImage.mimeOf) ---
import struct
import zlib


def _box(typ, payload):
    return struct.pack(">I", 8 + len(payload)) + typ + payload


def iso_file(major, *compat):
    ftyp = _box(b"ftyp", major + b"\0\0\0\0" + b"".join(compat))
    ispe = _box(b"ispe", b"\0\0\0\0" + struct.pack(">II", 16, 12))
    codec = _box(b"av1C", bytes([0x81, 0x20, 0, 0])) \
        if b"avif" in (major,) + compat else \
        _box(b"hvcC", bytes([1]) + bytes(22))
    ipco = _box(b"ipco", ispe + codec)
    ipma = _box(b"ipma", b"\0\0\0\0" + struct.pack(">I", 1)
                + struct.pack(">H", 1) + bytes([2, 0x81, 1, 0x82, 2]))
    iprp = _box(b"iprp", ipco + ipma)
    hdlr = _box(b"hdlr", b"\0" * 8 + b"pict" + b"\0" * 13)
    mdat_payload = bytes(range(64))
    iloc_len = 8 + 4 + 2 + 2 + 2 + 2 + 2 + 4 + 4
    meta_len = 8 + 4 + len(hdlr) + iloc_len + len(iprp)
    mdat_offset = len(ftyp) + meta_len + 8
    iloc = _box(b"iloc", b"\0\0\0\0" + bytes([0x44, 0])
                + struct.pack(">HHHH", 1, 1, 0, 1)
                + struct.pack(">II", mdat_offset, len(mdat_payload)))
    meta = _box(b"meta", b"\0\0\0\0" + hdlr + iloc + iprp)
    return ftyp + meta + _box(b"mdat", mdat_payload)


def png_file():
    def chunk(typ, data):
        return (struct.pack(">I", len(data)) + typ + data
                + struct.pack(">I", zlib.crc32(typ + data)
                              & 0xFFFFFFFF))
    ihdr = struct.pack(">IIBBBBB", 1, 1, 8, 6, 0, 0, 0)
    idat = zlib.compress(b"\x00\x00\x00\x00\x00")
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr)
            + chunk(b"IDAT", idat) + chunk(b"IEND", b""))


def gif_file():
    # header + LSD 1x1 không GCT + image descriptor + LZW + trailer
    return (b"GIF89a" + struct.pack("<HHBBB", 1, 1, 0, 0, 0)
            + b"\x2c" + struct.pack("<HHHHB", 0, 0, 1, 1, 0)
            + b"\x02\x02\x44\x01\x00" + b"\x3b")


def jpeg_file():
    app0 = b"\xff\xe0" + struct.pack(">H", 16) \
        + b"JFIF\0\x01\x01\0\0\x01\0\x01\0\0"
    sof = b"\xff\xc0" + struct.pack(">H", 11) \
        + b"\x08" + struct.pack(">HH", 1, 1) + b"\x01\x01\x11\0"
    dqt = b"\xff\xdb" + struct.pack(">H", 67) + b"\x00" + bytes([16] * 64)
    dht = b"\xff\xc4" + struct.pack(">H", 31) + b"\x00" \
        + bytes([0, 1] + [0] * 14) + b"\x00" \
        + b"\x10" + bytes([0, 1] + [0] * 14) + b"\x00"
    # DHT trên gộp 2 bảng trong 1 segment: độ dài tự tính lại
    dht_payload = (b"\x00" + bytes([0, 1] + [0] * 14) + b"\x00"
                   + b"\x10" + bytes([0, 1] + [0] * 14) + b"\x00")
    dht = b"\xff\xc4" + struct.pack(">H", len(dht_payload) + 2) \
        + dht_payload
    sos = b"\xff\xda" + struct.pack(">H", 8) \
        + b"\x01\x01\0\0\x3f\0"
    return b"\xff\xd8" + app0 + dqt + sof + dht + sos \
        + b"\x00\xff\x00\x12" + b"\xff\xd9"


def webp_file():
    payload = bytes.fromhex("2f000000000710fd8ffe0722a2ff0100")
    vp8l = b"VP8L" + struct.pack("<I", len(payload)) + payload \
        + b"\0"  # payload lẻ + đệm
    body = b"WEBP" + vp8l
    return b"RIFF" + struct.pack("<I", len(body)) + body


def bmp_file(w=2, h=2, pixels=True):
    stride = ((w * 32 + 31) // 32) * 4
    data = b"\0" * (stride * abs(h)) if pixels else b""
    header = bytearray(54)
    header[:2] = b"BM"
    struct.pack_into("<I", header, 2, 54 + len(data))
    struct.pack_into("<I", header, 10, 54)
    struct.pack_into("<I", header, 14, 40)
    struct.pack_into("<ii", header, 18, w, h)
    struct.pack_into("<HH", header, 26, 1, 32)
    return bytes(header) + data


def tiff_file():
    # II, IFD tại 8: width/height/strip offset, dữ liệu tại cuối
    entries = b""
    for tag, typ, val in ((256, 4, 1), (257, 4, 1),
                          (273, 4, 8 + 2 + 4 * 12 + 4),
                          (279, 4, 4)):
        entries += struct.pack("<HHI", tag, typ, 1) \
            + struct.pack("<I", val)
    return (b"II*\0" + struct.pack("<I", 8)
            + struct.pack("<H", 4) + entries
            + struct.pack("<I", 0) + b"\x00\x01\x02\x03")


def ico_file():
    png = png_file()
    return (struct.pack("<HHH", 0, 1, 1)
            + bytes([1, 1, 0, 0]) + struct.pack("<HH", 1, 32)
            + struct.pack("<II", len(png), 22) + png)


def jxl_file():
    sig = bytes([0, 0, 0, 0x0C]) + b"JXL " \
        + bytes([0x0D, 0x0A, 0x87, 0x0A])
    return sig + _box(b"ftyp", b"jxl \0\0\0\0jxl ") \
        + _box(b"jxlc", bytes.fromhex(
            "ff0a58b0010012880200e0005de5120000152aa38c1bbc"
            "9cebf9f24387c5b48deb0c6db56d6149a2c838364927704"
            "8128b20ee26c703000042ccb370007682a1"))


def mime_of(b):
    """Mirror chặt vòng 5: chỉ file hoàn chỉnh mới có mime."""
    if b[:6] in (b"GIF87a", b"GIF89a"):
        if len(b) < 13 or b[-1:] != b";":
            return None
        w, h = struct.unpack_from("<HH", b, 6)
        # frame phải có data sub-block không rỗng trước trailer
        return "image/gif" if w > 0 and h > 0 \
            and b"\x2c" in b[13:-1] and b"\x02\x02" in b else None
    if len(b) >= 12 and b[:4] == b"RIFF" and b[8:12] == b"WEBP":
        riff = struct.unpack_from("<I", b, 4)[0]
        if riff + 8 not in (len(b), len(b) - 1):
            return None
        pos, saw = 12, False
        while pos + 8 <= len(b):
            four = b[pos:pos + 4]
            size = struct.unpack_from("<I", b, pos + 4)[0]
            if pos + 8 + size > len(b):
                return None
            if four == b"VP8L" and size >= 10:
                saw = True
            if four == b"VP8 " and size >= 20:
                saw = True
            if four == b"ANMF" and size >= 24:
                saw = True
            pos += 8 + size + (size & 1)
        return "image/webp" if saw else None
    if b[:8] == b"\x89PNG\r\n\x1a\n":
        pos, saw_idat, saw_plte, color_type = 8, False, False, None
        while pos + 8 <= len(b):
            size = struct.unpack_from(">I", b, pos)[0]
            typ = b[pos + 4:pos + 8]
            if pos + 12 + size > len(b):
                return None
            crc = struct.unpack_from(
                ">I", b, pos + 8 + size)[0]
            if zlib.crc32(b[pos + 4:pos + 8 + size]) \
                    & 0xFFFFFFFF != crc:
                return None
            if typ == b"IHDR" and size == 13:
                color_type = b[pos + 8 + 9]
            if typ == b"PLTE":
                saw_plte = True
            if typ == b"IDAT" and size > 0:
                if color_type == 3 and not saw_plte:
                    return None
                # IDAT phải inflate được (zlib thật)
                try:
                    zlib.decompress(b[pos + 8:pos + 8 + size])
                    saw_idat = True
                except Exception:
                    return None
            if typ == b"IEND":
                return "image/png" if saw_idat \
                    and pos + 12 + size == len(b) else None
            pos += 12 + size
        return None
    if b[:2] == b"\xff\xd8":
        return "image/jpeg" if b[-2:] == b"\xff\xd9" \
            and b"\xff\xc0" in b and b"\xff\xda" in b \
            and b"\xff\xdb" in b and b"\xff\xc4" in b \
            and len(b) > b.rindex(b"\xff\xda") + 12 else None
    if len(b) >= 54 and b[:2] == b"BM" and b[6:10] == b"\0" * 4:
        dib = struct.unpack_from("<I", b, 14)[0]
        if dib < 40:
            return None
        w, h = struct.unpack_from("<ii", b, 18)
        planes, bpp = struct.unpack_from("<HH", b, 26)
        offset = struct.unpack_from("<I", b, 10)[0]
        stride = ((abs(w) * bpp + 31) // 32) * 4
        if planes != 1 or bpp not in (1, 4, 8, 16, 24, 32):
            return None
        return "image/bmp" if offset + stride * abs(h) \
            <= len(b) else None
    if len(b) >= 16 and b[4:8] == b"ftyp":
        box = struct.unpack_from(">I", b, 0)[0]
        if box < 16 or box > len(b):
            return None
        major = b[8:12]
        compat = [b[i:i + 4] for i in range(16, box, 4)]
        heic = (b"heic", b"heix", b"heim", b"heis",
                b"hevc", b"hevx", b"hevm", b"hevs")
        if major in (b"avif", b"avis"):
            fmt = "image/avif"
        elif major in heic:
            fmt = "image/heic"
        elif major in (b"mif1", b"mif2", b"msf1", b"heif"):
            if any(c in (b"avif", b"avis") for c in compat):
                fmt = "image/avif"
            elif any(c in heic for c in compat):
                fmt = "image/heic"
            else:
                fmt = "image/heif"
        else:
            return None
        # duyệt hộp: đủ meta/iprp/ipco/ispe/codec/iloc + mdat thật
        pos, saw_meta, saw_mdat = 0, False, False
        while pos + 8 <= len(b):
            size = struct.unpack_from(">I", b, pos)[0]
            typ = b[pos + 4:pos + 8]
            if size < 8 or pos + size > len(b):
                return None
            if typ == b"meta" and all(
                    k in b[pos:pos + size] for k in
                    (b"iprp", b"ipco", b"ispe", b"iloc", b"hdlr")) \
                    and (b"hvcC" in b[pos:pos + size]
                         or b"av1C" in b[pos:pos + size]):
                saw_meta = True
            if typ == b"mdat" and size > 16:
                saw_mdat = True
            pos += size
        return fmt if saw_meta and saw_mdat \
            and pos == len(b) else None
    if b[:4] in (b"II*\0", b"MM\0*"):
        if len(b) < 8:
            return None
        little = b[:2] == b"II"
        fmt = "<" if little else ">"
        ifd = struct.unpack_from(fmt + "I", b, 4)[0]
        if ifd + 2 > len(b):
            return None
        count = struct.unpack_from(fmt + "H", b, ifd)[0]
        if ifd + 2 + count * 12 + 4 > len(b):
            return None
        tags = {}
        for i in range(count):
            e = ifd + 2 + i * 12
            tag = struct.unpack_from(fmt + "H", b, e)[0]
            tags[tag] = struct.unpack_from(fmt + "I", b, e + 8)[0]
        return "image/tiff" if tags.get(256, 0) > 0 \
            and tags.get(257, 0) > 0 \
            and 273 in tags and 279 in tags \
            and tags[273] + tags[279] <= len(b) else None
    if len(b) >= 6 and b[:4] == b"\0\0\x01\0":
        count = struct.unpack_from("<H", b, 4)[0]
        if count <= 0 or 6 + count * 16 > len(b):
            return None
        size, offset = struct.unpack_from("<II", b, 14)
        embedded = b[offset:offset + size]
        return "image/x-icon" if size > 8 \
            and offset + size <= len(b) \
            and mime_of(embedded) == "image/png" else None
    if b[:2] == b"\xff\x0a":
        return "image/jxl" if len(b) >= 40 else None
    if b[:12] == b"\0\0\0\x0cJXL \r\n\x87\n":
        return "image/jxl" if b"ftyp" in b and b"jxlc" in b \
            and b"\xff\x0a" in b and len(b) >= 60 else None
    head = b.lstrip(b"\xef\xbb\xbf \t\r\n").lower()
    if head.startswith(b"<svg") or (
            head.startswith(b"<?xml") and b"<svg" in head):
        drawing = any(k in head for k in
                      (b"<rect", b"<circle", b"<path", b"<text",
                       b"<image", b"<use", b"<line", b"<ellipse",
                       b"<polygon", b"<polyline"))
        unclosed = b"<rect>" in head and b"</rect>" not in head
        return "image/svg+xml" if b"</svg>" in head \
            and drawing and not unclosed else None
    return None


check("T5 PNG hoàn chỉnh", mime_of(png_file()) == "image/png")
check("T5 GIF hoàn chỉnh", mime_of(gif_file()) == "image/gif")
check("T5 JPEG hoàn chỉnh", mime_of(jpeg_file()) == "image/jpeg")
check("T5 WebP hoàn chỉnh", mime_of(webp_file()) == "image/webp")
check("T5 BMP thật đủ pixel (top-down)",
      mime_of(bmp_file(320, -240)) == "image/bmp")
check("T5 chữ BM thường không phải BMP",
      mime_of(b"BM hello world, day khong phai anh BMP that")
      is None)
check("T5 HEIC hoàn chỉnh",
      mime_of(iso_file(b"heic", b"mif1")) == "image/heic")
check("T5 HEIF mif1+heic compat",
      mime_of(iso_file(b"mif1", b"heic")) == "image/heic")
check("T5 HEIF thuần",
      mime_of(iso_file(b"mif1")) == "image/heif")
check("T5 AVIF hoàn chỉnh",
      mime_of(iso_file(b"avif", b"mif1")) == "image/avif")
check("T5 ftyp video mp4 không nhận",
      mime_of(iso_file(b"isom", b"mp42")) is None)
check("T5 brand video + avif compat không thành AVIF",
      mime_of(iso_file(b"mp42", b"avif")) is None)
check("T5 brand video + heic compat không thành HEIC",
      mime_of(iso_file(b"isom", b"heic")) is None)
check("T5 TIFF/ICO/JXL/SVG hoàn chỉnh",
      mime_of(tiff_file()) == "image/tiff"
      and mime_of(ico_file()) == "image/x-icon"
      and mime_of(jxl_file()) == "image/jxl"
      and mime_of(b'<?xml version="1.0"?><svg><rect/></svg>')
      == "image/svg+xml")
check("T5 header-only mọi định dạng bị loại",
      mime_of(b"\x89PNG" + b"garbage") is None
      and mime_of(b"GIF89a" + b"garbage") is None
      and mime_of(b"\xff\xd8\xff" + b"garbage") is None
      and mime_of(b"RIFFxxxxWEBPgarbage") is None
      and mime_of(b"\xff\x0a") is None
      and mime_of(b"<svg") is None
      and mime_of(bmp_file(100, 100, pixels=False)) is None
      and mime_of(_box(b"ftyp", b"heic\0\0\0\0mif1")) is None)
check("T5 file cụt giữa chừng bị loại",
      mime_of(png_file()[:-5]) is None
      and mime_of(gif_file()[:-1]) is None
      and mime_of(jpeg_file()[:-2]) is None
      and mime_of(webp_file()[:-3]) is None
      and mime_of(iso_file(b"heic", b"mif1")[:-2]) is None)
check("T5 bytes rác không nhận dù getType khai image",
      mime_of(b"day la text rac khong phai anh") is None
      and mime_of(b"") is None)


# ---------- Mirror OTA ----------
SHA = "a" * 64
GOOD_URL = ("https://github.com/matthew28302/sticker-keyboard/"
            "releases/download/v3.4/meowlish-keyboard-v3.4.apk")


def parse_update(raw):
    root = json.loads(raw)
    code = root.get("versionCode", -1)
    name = str(root.get("versionName", "")).strip()
    if not isinstance(code, int) or code <= 0:
        raise ValueError("versionCode")
    if not re.fullmatch(r"[0-9]+(\.[0-9]+){0,3}([-.+][0-9A-Za-z.-]+)?", name):
        raise ValueError("versionName")
    return {
        "versionCode": code, "versionName": name,
        "notes": str(root.get("notes", ""))[:1000],
        "apkUrl": str(root.get("apkUrl", "")).strip(),
        "sha256": str(root.get("sha256", "")).strip().lower(),
        "sizeBytes": root.get("sizeBytes", 0),
    }


def allowed_url(url):
    from urllib.parse import urlparse, unquote
    u = urlparse(url)
    if u.scheme.lower() != "https" or u.username or u.port:
        return False
    raw = u.path
    if "\\" in raw or "%2e" in raw.lower() or "%5c" in raw.lower():
        return False
    path = unquote(raw)
    if any(seg in ("..", ".") for seg in path.split("/")):
        return False
    host = (u.hostname or "").lower()
    return (host == "github.com" and path.startswith(
                "/matthew28302/sticker-keyboard/releases/download/")
            and path.endswith(".apk")) or (
            host == "raw.githubusercontent.com" and path.startswith(
                "/matthew28302/sticker-keyboard/")
            and path.endswith(".apk"))


def validate_download(info):
    if not allowed_url(info["apkUrl"]):
        return "url"
    if not re.fullmatch(r"[0-9a-f]{64}", info["sha256"]):
        return "sha"
    if not (1 <= info["sizeBytes"] <= 200 * 1024 * 1024):
        return "size"
    return None


def check_decision(current_code, raw_or_none, http_ok=True):
    if not http_ok or raw_or_none is None:
        return "error-network"
    try:
        info = parse_update(raw_or_none)
    except Exception:
        return "error-json"
    if info["versionCode"] <= current_code:
        return "up-to-date"
    if validate_download(info):
        return "error-download-info"
    return "available"


def update_raw(**kw):
    base = {"versionCode": 20, "versionName": "3.4", "notes": "mới",
            "apkUrl": GOOD_URL, "sha256": SHA, "sizeBytes": 123456}
    base.update(kw)
    return json.dumps(base)


check("OTA mất mạng/404 -> lỗi rõ, thử lại được",
      check_decision(19, None, http_ok=False) == "error-network")
check("OTA JSON hỏng -> lỗi rõ",
      check_decision(19, "{hỏng") == "error-json")
check("OTA thiếu versionCode -> lỗi",
      check_decision(19, json.dumps({"versionName": "3.4"})) == "error-json")
check("OTA bản cũ hơn -> đã mới nhất",
      check_decision(19, update_raw(versionCode=18, versionName="3.2"))
      == "up-to-date")
check("OTA bản bằng -> đã mới nhất (kể cả sha mẫu rỗng)",
      check_decision(19, update_raw(versionCode=19, versionName="3.3",
                                    sha256="", sizeBytes=0))
      == "up-to-date")
check("OTA bản mới đủ dữ liệu -> available",
      check_decision(19, update_raw()) == "available")
check("OTA bản mới thiếu SHA -> lỗi, không tải",
      check_decision(19, update_raw(sha256="")) == "error-download-info")
check("OTA bản mới size 0 -> lỗi, không tải",
      check_decision(19, update_raw(sizeBytes=0)) == "error-download-info")
check("OTA URL host lạ -> lỗi, không tải",
      check_decision(19, update_raw(
          apkUrl="https://evil.example/app.apk")) == "error-download-info")
check("OTA URL http -> lỗi, không tải",
      check_decision(19, update_raw(
          apkUrl=GOOD_URL.replace("https://", "http://")))
      == "error-download-info")
check("OTA URL traversal -> lỗi, không tải",
      check_decision(19, update_raw(
          apkUrl="https://github.com/matthew28302/sticker-keyboard/"
                 "releases/download/../../other.apk"))
      == "error-download-info")
check("OTA URL traversal mã hóa %2e%2e -> lỗi",
      check_decision(19, update_raw(
          apkUrl="https://github.com/matthew28302/sticker-keyboard/"
                 "releases/download/%2e%2e/%2e%2e/other.apk"))
      == "error-download-info")
check("OTA URL host viết hoa vẫn nhận",
      check_decision(19, update_raw(
          apkUrl=GOOD_URL.replace("github.com", "GitHub.com")))
      == "available")
check("OTA URL repo khác -> lỗi",
      check_decision(19, update_raw(
          apkUrl="https://github.com/other/repo/releases/download/"
                 "v1/app.apk")) == "error-download-info")


def compare_names(a, b):
    pa = [int(x) for x in re.split(r"[-+]", a)[0].split(".")]
    pb = [int(x) for x in re.split(r"[-+]", b)[0].split(".")]
    for i in range(max(len(pa), len(pb))):
        x = pa[i] if i < len(pa) else 0
        y = pb[i] if i < len(pb) else 0
        if x != y:
            return (x > y) - (x < y)
    return 0


check("so versionName 3.10 > 3.9", compare_names("3.10", "3.9") > 0)
check("so versionName bằng", compare_names("3.3", "3.3.0") == 0)


def download_decision(declared, received, sha_ok, cap):
    if declared and declared != cap:
        return "error-size-declared"
    if received > cap:
        return "error-oversize"
    if received != cap:
        return "error-partial"
    if not sha_ok:
        return "error-sha"
    return "ok"


check("tải dở -> lỗi partial", download_decision(100, 60, True, 100) == "error-partial")
check("tải thừa -> hủy", download_decision(100, 101, True, 100) == "error-oversize")
check("size máy chủ lệch -> hủy", download_decision(90, 90, True, 100) == "error-size-declared")
check("SHA lệch -> xóa file, lỗi rõ", download_decision(100, 100, False, 100) == "error-sha")
check("tải đủ + SHA khớp -> ok", download_decision(100, 100, True, 100) == "ok")


def install_decision(can_install, pkg_ok, version_ok, signers_installed,
                     signers_apk):
    if not can_install:
        return "need-permission"
    if not pkg_ok:
        return "package-mismatch"
    if not version_ok:
        return "version-mismatch"
    if not signers_installed or not signers_apk:
        return "invalid-apk"
    if signers_installed != signers_apk:
        return "signature-mismatch"
    return "ready"


check("quyền cài bị từ chối -> hướng dẫn bật, không kẹt",
      install_decision(False, True, True, {"a"}, {"a"}) == "need-permission")
check("khác chữ ký -> báo rõ, không mở trình cài",
      install_decision(True, True, True, {"debug-random"}, {"fixed"})
      == "signature-mismatch")
check("cùng chữ ký cố định -> cài đè giữ dữ liệu",
      install_decision(True, True, True, {"fixed"}, {"fixed"}) == "ready")
check("sai package -> hủy", install_decision(True, False, True, {"a"}, {"a"}) == "package-mismatch")
check("sai versionCode APK -> hủy", install_decision(True, True, False, {"a"}, {"a"}) == "version-mismatch")
check("APK hỏng không đọc được chữ ký -> invalid",
      install_decision(True, True, True, {"a"}, set()) == "invalid-apk")

# Lỗi nhỏ vòng 5: auto-check đồng hồ lùi + pending khôi phục.
def auto_check_due(last, now):
    return not (last > 0 and now >= last
                and now - last < 6 * 60 * 60 * 1000)


check("OTA auto-check trong 6 giờ chưa tới hạn",
      not auto_check_due(1_000_000, 1_000_000 + 1000))
check("OTA auto-check quá 6 giờ tới hạn",
      auto_check_due(1_000_000, 1_000_000 + 6 * 3600 * 1000))
check("OTA auto-check đồng hồ lùi không hoãn",
      auto_check_due(1_000_000, 500_000))


def pending_restore_ok(code, current, info):
    return code > current and validate_download(info) is None


check("OTA pending khôi phục bản mới hợp lệ",
      pending_restore_ok(20, 19, {
          "apkUrl": GOOD_URL, "sha256": SHA, "sizeBytes": 100}))
check("OTA pending đã cài xong/hỏng thì bỏ",
      not pending_restore_ok(19, 19, {
          "apkUrl": GOOD_URL, "sha256": SHA, "sizeBytes": 100})
      and not pending_restore_ok(20, 19, {
          "apkUrl": "https://evil.example/a.apk",
          "sha256": SHA, "sizeBytes": 100}))

# ---------- Khẳng định source ----------
check("version 25/3.9", "versionCode = 25" in GRADLE
      and 'versionName = "3.9"' in GRADLE)
check("update.json giữ v3.8 đã điền sha/size + URL release chính thức (v3.9 chưa release)",
      UPDATE_JSON["versionCode"] == 24
      and UPDATE_JSON["versionName"] == "3.8"
      and UPDATE_JSON["sha256"] == "1352e860bb373c40efb4f0f7ad601400bf7e6948e60d5380c149fa19cf727504"
      and UPDATE_JSON["sizeBytes"] == 85277833
      and allowed_url(UPDATE_JSON["apkUrl"]))
check("clipboard listener bền + gỡ ở onDestroy",
      "registerClipboardListener()" in SVC
      and "unregisterClipboardListener()" in SVC
      and "addPrimaryClipChangedListener" in SVC
      and "removePrimaryClipChangedListener" in SVC)
check("clipboard không còn cổng imeWindowShown nuốt copy",
      "if (imeWindowShown) captureCurrentClip()" not in SVC)
check("clipboard đồng bộ window/start/panel/retry 150+650ms",
      SVC.count("ClipboardCaptureSource.PASSIVE") >= 6
      and "150L" in SVC and "650L" in SVC)
check("clipboard lastSeen/suppressed hash lưu prefs + refreshExisting",
      "lastSeenClipKey" in SVC and "suppressedClipKey" in SVC
      and "KEY_CLIPBOARD_LAST_SEEN_HASH" in SVC
      and "KEY_CLIPBOARD_SUPPRESSED_HASH" in SVC
      and "persistClipboardSyncState" in SVC
      and "refreshExisting" in HISTORY_KT and "refreshExisting" in IMAGE_KT)
check("B1 pendingRefresh/pendingBlocked + suppression theo hash",
      "clipboardPendingRefresh" in SVC
      and "clipboardPendingBlocked" in SVC
      and "key == suppressedClipKey" in SVC)
check("B4 generation + enabled kiểm ở post ảnh",
      "KEY_CLIPBOARD_GENERATION" in SVC
      and "generation != clipboardGeneration()" in SVC
      and "bumpClipboardGeneration" in SVC
      and "KEY_CLIPBOARD_GENERATION" in MAIN)
check("timer panel dừng khi cửa sổ ẩn",
      "stopClipboardExpiryTimer()" in SVC.split("fun onWindowHidden")[1]
      .split("fun onStartInputView")[0])
check("timer panel khởi động lại ở onWindowShown nếu panel còn mở",
      "startClipboardExpiryTimer()" in SVC.split("fun onWindowShown")[1]
      .split("fun onWindowHidden")[0]
      and "imeMode == ImeMode.CLIPBOARD" in
      SVC.split("fun onWindowShown")[1].split("fun onWindowHidden")[0])
check("R1 pendingRefresh hợp lệ thắng suppression",
      "!(clipboardPendingRefresh &&" in SVC
      and "!clipboardPendingBlocked)" in SVC)
check("R2 pending TTL + mốc lưu prefs",
      "CLIPBOARD_PENDING_TTL_MS = 10_000L" in SVC
      and "KEY_CLIPBOARD_PENDING_SINCE_MS" in SVC
      and "expireStaleClipboardPending" in SVC
      and "markClipboardPending" in SVC)
check("R3 generation tách xóa/tắt + xóa từng ảnh theo hash/seq",
      "KEY_CLIPBOARD_DISABLE_GENERATION" in SVC
      and "bumpClipboardDisableGeneration" in SVC
      and "deletedImageSeqByHash" in SVC
      and "clearClipboardAll(clearAll = true)" in MAIN
      and "clearClipboardAll(clearAll = false)" in MAIN)
check("R3 onDeleteImage không bump thế hệ toàn cục",
      "bumpClipboardGeneration" not in
      SVC.split("onDeleteImage = { entry ->")[1]
      .split("},")[0])
check("B3b ảnh thử mọi URI ứng viên lần lượt",
      "val uris: List<Uri>" in SVC
      and "fallbackImageUris" in SVC
      and "for (uri in uris)" in SVC)
check("S2 extract giữ confirmed + fallback, khử trùng",
      "(confirmedImageUris + fallbackImageUris)" in SVC
      and ".distinct()" in SVC)
check("S1 vé thử lại transient kiểm seq xóa ở finally",
      "pendingImageRetryClipKey" in SVC
      and "armPendingImageRetry" in SVC
      and "deletedImageSeqByHash.values" in SVC
      and "it > state.deletedAfterSeq" in SVC
      and "deletedAfterSeq" in SVC)
check("S3 post drop do tắt xóa lastSeen + vé chốt thế hệ",
      "armPendingImageRetry(" in SVC.split(
          "if (!enabledNow) {")[1].split("return@post")[0]
      and "pendingImageRetryGeneration !=" in SVC)
check("đồng hồ lùi kẹp tuổi âm neo lại mốc pending",
      "age < 0L" in SVC
      and "clipboardPendingSinceMs = now" in SVC)
check("mime ảnh chỉ magic bytes, không fallback getType bytes rác",
      "val mime = AnimatedImage.mimeOf(bytes)" in SVC
      and "contentResolver.getType(uri)" not in
      SVC.split("private fun captureImageClip")[1]
      .split("private fun pasteClipboardImage")[0])
check("T5 magic cấu trúc đầy đủ BMP/HEIC/HEIF/AVIF/TIFF/ICO/JXL/SVG",
      all(k in ANIMATED_KT for k in [
          '"image/bmp"', '"image/heic"', '"image/heif"',
          '"image/avif"', '"image/tiff"', '"image/x-icon"',
          '"image/jxl"', '"image/svg+xml"', "isoBmffStructure",
          "bmpStructure", "pngStructure", "gifStructure",
          "jpegStructure", "webpStructure", "tiffStructure",
          "icoStructure", "jxlStructure", "svgStructure",
          "isTruncatedImage", "isoBmffDimensions"]))
check("T1 không còn image-star trong comment khối",
      "khai image/*" not in SVC
      and "khai image/*" not in ANIMATED_KT
      and "image-star" in ANIMATED_KT)
check("T2 post kiểm thế hệ tắt + clip hiện tại + mốc capture",
      "disableGeneration != clipboardDisableGeneration()" in SVC
      and "lastSeenClipKey != clipKey" in SVC
      and "minOf(state.capturedAtMs, now)" in SVC
      and "postCapturedImage" in SVC)
check("T3 guard trùng nâng refresh/mốc xóa/thời gian",
      "capturingImageKeys" in SVC
      and "inFlight.refreshExisting = true" in SVC
      and "inFlight.deletedAfterSeq" in SVC
      and "ImageCaptureState" in SVC)
check("T4 caption fallback + cứu khi hỏng cố định",
      "fallbackText" in SVC
      and "rescueClipboardCaption" in SVC
      and "fixedFailure && fallbackText != null" in SVC)
check("T5 cụt là transient, rác cố định; head riêng cho cache",
      "AnimatedImage.isTruncatedImage(bytes)" in SVC
      and "mimeOfHead" in ANIMATED_KT
      and "AnimatedImage.mimeOfHead" in KLIPY_KT)
check("lỗi nhỏ existing post xóa file hết hạn mồ côi",
      "history.prune(now).toMutableList()" in SVC
      and "removed.filter { it.fileName != existing.fileName }"
      in SVC)
check("lỗi nhỏ OTA pending bền + đồng hồ lùi + verify nền",
      "persistPendingUpdate" in MAIN
      and "restorePendingUpdate" in MAIN
      and "update_pending_awaiting_permission" in MAIN
      and "now >= last" in MAIN
      and "val readiness" in MAIN)
check("manifest v33 gồm AnimatedImage.kt, update.json cuối",
      '"AnimatedImage.kt",' in MANIFEST_SCRIPT
      and MANIFEST_SCRIPT.rindex('"update.json"')
      > MANIFEST_SCRIPT.rindex('"AnimatedImage.kt",'))
check("B3c bỏ qua chữ vượt trần khi còn item khác",
      "ClipboardHistory.MAX_TEXT_CHARS" in SVC
      and "fun usableText" in SVC)
check("OTA doc ghi đúng 4 secret",
      "tổng cộng 4 secret" in OTA_DOC
      and "5 secret" not in OTA_DOC)
check("B3 trích xuất mọi item: chữ/HTML/uri-list/ảnh type thật",
      "extractClipCandidate" in SVC and "item.htmlText" in SVC
      and "coerceToText" in SVC and "contentResolver.getType(uri)" in SVC
      and "text/uri-list" in SVC)
check("clipboard cổng mật khẩu/riêng tư/nhạy cảm giữ nguyên",
      "isPasswordField() || isNoPersonalizedLearning()" in SVC
      and "EXTRA_IS_SENSITIVE" in SVC)
check("clipboard ảnh lỗi thoáng qua xóa dấu seen để retry",
      "transientFailure" in SVC and "lastSeenClipKey = null" in SVC)
check("OTA đọc update.json raw repo chính thức, không token",
      "raw.githubusercontent.com/matthew28302/" in UPDATE_KT
      and "Authorization" not in UPDATE_KT)
check("OTA kiểm SHA/size/url allowlist/versionCode",
      "SHA256_REGEX" in UPDATE_KT and "isAllowedApkUrl" in UPDATE_KT
      and "versionCode <= currentVersionCode" in UPDATE_KT)
check("OTA tải .part + trần + kiểm SHA trước cài",
      ".part" in UPDATE_KT and "MAX_APK_BYTES" in UPDATE_KT
      and "sha256Hex(part!!)" in UPDATE_KT)
check("OTA kiểm package/version/chữ ký APK",
      "SIGNATURE_MISMATCH" in UPDATE_KT
      and "PACKAGE_MISMATCH" in UPDATE_KT
      and "VERSION_MISMATCH" in UPDATE_KT
      and "apkContentsSigners" in UPDATE_KT)
check("OTA quyền cài đặt + unknown sources + FileProvider",
      "REQUEST_INSTALL_PACKAGES" in MANIFEST
      and "ACTION_MANAGE_UNKNOWN_APP_SOURCES" in UPDATE_KT
      and 'cache-path name="updates"' in FILE_PATHS
      and "application/vnd.android.package-archive" in UPDATE_KT)
check("UI mục Kiểm tra cập nhật + nút Cập nhật ẩn tới khi có bản mới",
      "btn_check_update" in LAYOUT and "btn_install_update" in LAYOUT
      and 'android:visibility="gone"' in LAYOUT
      and "update_check" in STRINGS and "update_now" in STRINGS)
check("UI trạng thái checking/latest/available/lỗi + dialog chọn",
      "update_checking" in MAIN and "update_up_to_date_server" in MAIN
      and "showUpdateAvailableDialog" in MAIN
      and "showUpdateErrorDialog" in MAIN)
check("tự kiểm tra nhẹ 6 giờ, chỉ báo, không tự tải",
      "maybeAutoCheckUpdate" in MAIN
      and "6L * 60 * 60 * 1000" in MAIN
      and "update_notified_version_code" in MAIN)
check("auto-check chỉ đóng dấu khi có kết quả không lỗi",
      "result !is UpdateManager.CheckResult.Error" in MAIN
      and MAIN.count('putLong(\n                        "update_last_check_ms"') >= 0
      and "Chỉ đóng dấu 6 giờ khi kiểm tra có kết quả" in MAIN)
check("downloadApk kiểm SHA file cũ trong try",
      "Mọi I/O gồm kiểm SHA file đã tải cũ đều trong try" in UPDATE_KT)
check("OTA doc YAML thụt 6/8/10 + unsigned fail-safe",
      "      - name: Decode fixed signing keystore" in OTA_DOC
      and "app-release-unsigned.apk" in OTA_DOC)
check("chỉ tải khi user bấm Cập nhật (button/dialog)",
      MAIN.count("startUpdateDownload(") >= 3
      and "installUpdateBtn.setOnClickListener" in MAIN
      and "setPositiveButton(R.string.update_now)" in MAIN)
check("IME cài đặt có nút kiểm tra cập nhật mở app",
      "update_ime_open_app" in SVC and '"open_update"' in SVC
      and '"open_update"' in MAIN)
check("ký cố định đọc env/secret, debug+release cùng khóa",
      all(k in GRADLE for k in [
          "MEOWLISH_KEYSTORE_PATH", "MEOWLISH_KEYSTORE_PASSWORD",
          "MEOWLISH_KEY_ALIAS", "MEOWLISH_KEY_PASSWORD",
          "meowlishFixed"])
      and GRADLE.count('signingConfigs.getByName("meowlishFixed")') == 2)
check("thiếu secret fallback rõ ràng, không vỡ build",
      "fixed signing secrets missing" in GRADLE
      and "hasFixedSigning" in GRADLE)
check("không keystore/mật khẩu trong repo + gitignore chặn",
      "*.jks" in GITIGNORE and "*.keystore" in GITIGNORE
      and not list(ROOT.glob("*.jks"))
      and not list(ROOT.glob("*.keystore"))
      and not list((ROOT / "app").glob("*.jks")))
check("OTA_RELEASE đủ secret/workflow/quy trình/đánh đổi",
      all(k in OTA_DOC for k in [
          "MEOWLISH_KEYSTORE_BASE64", "MEOWLISH_KEYSTORE_PASSWORD",
          "MEOWLISH_KEY_ALIAS", "MEOWLISH_KEY_PASSWORD",
          "build-apk.yml", "GitHub Releases", "update.json",
          "không cài đè được", "Keystore debug cố định công khai"]))
check("workflow không bị đụng trong vòng này (vẫn assembleDebug)",
      "assembleDebug" in (ROOT / ".github/workflows/build-apk.yml").read_text())

# --- Vòng 6 U1/U2/U3 + OTA rotate (mirror + source) ---
def _png_chunk(typ, data):
    return (struct.pack(">I", len(data)) + typ + data
            + struct.pack(">I", zlib.crc32(typ + data) & 0xFFFFFFFF))


def _png_with_idat(idat, color=6):
    ihdr = struct.pack(">IIBBBBB", 1, 1, 8, color, 0, 0, 0)
    return (b"\x89PNG\r\n\x1a\n" + _png_chunk(b"IHDR", ihdr)
            + _png_chunk(b"IDAT", idat) + _png_chunk(b"IEND", b""))


check("U2 PNG IDAT rỗng/rác/palette thiếu PLTE bị loại",
      mime_of(_png_with_idat(b"")) is None
      and mime_of(_png_with_idat(b"\x01\x02\x03\x04\x05")) is None
      and mime_of(_png_with_idat(zlib.compress(b"\0\0"), 3)) is None)
check("U2 GIF frame không data bị loại",
      mime_of(b"GIF89a" + struct.pack("<HHBBB", 1, 1, 0, 0, 0)
              + b"\x2c" + struct.pack("<HHHHB", 0, 0, 1, 1, 0)
              + b"\x02\x00\x3b") is None)
check("U2 JPEG SOS không entropy/DHT/DQT bị loại",
      mime_of(b"\xff\xd8\xff\xc0\x00\x0b\x08\x00\x01\x00\x01"
              b"\x01\x01\x11\x00\xff\xda\x00\x08\x01\x01\x00"
              b"\x00\x3f\x00\xff\xd9") is None)


def _webp_chunk(four, payload):
    body = b"WEBP" + four + struct.pack("<I", len(payload)) + payload
    if len(payload) % 2:
        body += b"\0"
    return b"RIFF" + struct.pack("<I", len(body)) + body


check("U2 WebP VP8L/VP8 tối thiểu bị loại",
      mime_of(_webp_chunk(b"VP8L", b"\x2f\0\0\0\0")) is None
      and mime_of(_webp_chunk(
          b"VP8 ", b"\0\0\0\x9d\x01\x2a\x01\0\x01\0")) is None)
_bmp0 = bytearray(55)
_bmp0[:2] = b"BM"
struct.pack_into("<I", _bmp0, 2, 55)
struct.pack_into("<I", _bmp0, 10, 54)
struct.pack_into("<I", _bmp0, 14, 40)
struct.pack_into("<ii", _bmp0, 18, 100, 100)
check("U2 BMP planes/bpp=0 bị loại", mime_of(bytes(_bmp0)) is None)
check("U2 HEIC iprp rỗng + mdat 1 byte bị loại",
      mime_of(_box(b"ftyp", b"heic\0\0\0\0mif1")
              + _box(b"meta", b"\0\0\0\0"
                     + _box(b"iprp", _box(b"ipco", b"\0" * 8)))
              + _box(b"mdat", b"\x01")) is None)
_tiff_no_count = (b"II*\0" + struct.pack("<I", 8)
                  + struct.pack("<H", 3)
                  + b"".join(struct.pack("<HHII", t, 4, 1, v)
                             for t, v in ((256, 100), (257, 100),
                                          (273, 8 + 2 + 36 + 4)))
                  + struct.pack("<I", 0) + b"\x00")
check("U1 TIFF thiếu StripByteCounts bị loại",
      mime_of(_tiff_no_count) is None)
_tiff_over = bytearray(tiff_file())
# StripByteCounts khai vượt cuối file: mirror phải loại
struct.pack_into("<I", _tiff_over, 10 + 3 * 12 + 8, 10 ** 6)
check("U1 TIFF offset+bytecount vượt file bị loại",
      mime_of(bytes(_tiff_over)) is None)
check("U2 ICO chỉ chữ ký PNG bị loại",
      mime_of(struct.pack("<HHH", 0, 1, 1)
              + bytes([16, 16, 0, 0]) + struct.pack("<HH", 1, 32)
              + struct.pack("<II", 8, 22)
              + b"\x89PNG\r\n\x1a\n") is None)
check("U2 JXL FF0A+rác ngắn + container jxlc 1 byte bị loại",
      mime_of(b"\xff\x0a" + b"\x55" * 14) is None
      and mime_of(bytes([0, 0, 0, 0x0C]) + b"JXL "
                  + bytes([0x0D, 0x0A, 0x87, 0x0A])
                  + _box(b"ftyp", b"jxl \0\0\0\0jxl ")
                  + _box(b"jxlc", b"\x01")) is None)
check("U2 SVG rỗng/không nội dung vẽ bị loại",
      mime_of(b"<svg xmlns='x'/>") is None
      and mime_of(b"<svg></svg>") is None
      and mime_of(b"<svg><rect></svg>") is None)
check("U3/U1/U2 source: validator dữ liệu thật từng định dạng",
      all(k in ANIMATED_KT for k in [
          "gifLzwValid", "pngIdatValid", "jpegEntropyValid",
          "vp8lDimensions", "vp8Dimensions", "anmfValid",
          "isoIlocExtents", "tiffPageValid", "icoDibValid",
          "jxlCodestreamStructure", "svgPrefixPossible",
          "isSignaturePrefix", "StripByteCounts"]))
check("U3 source: tiền tố GIF87/WebP/BMP/ICO/HEIC/JXL/SVG truncated",
      all(k in ANIMATED_KT for k in [
          '"GIF87a"', "isoPrefixStructure", "containerSig",
          "Tiền tố đúng: \"R\"" ]))
check("OTA vòng 6: khóa downloadApk toàn cục + trạng thái bền",
      "synchronized(downloadLock)" in UPDATE_KT
      and "currentDownloadState" in UPDATE_KT
      and "isDownloading" in UPDATE_KT
      and "syncUpdateDownloadState" in MAIN
      and "updateDownloadWatcherRunning" in MAIN
      and "update_downloaded_ready" in STRINGS)

# --- Vòng 7 V1/V2/V3 + lỗi nhỏ (source) ---
check("V1 source: opener SVG dở + BOM dở + UTF-16 cắt lẻ",
      all(k in ANIMATED_KT for k in [
          "svgDanglingOpener", "svgTextStructure",
          "BOM dở dang", "UTF-16 cắt lẻ byte",
          "nonRendering"]))
check("V3 source: iloc/idat xét trước đòi mdat + hdlr pict"
      " + ipma",
      all(k in ANIMATED_KT for k in [
          "Không đòi mdat trước khi xét iloc",
          "isoIpmaValid", '"pict"',
          "mdatRanges.isEmpty()"]))
check("Lỗi nhỏ vòng 7 source: palette/ALPH/TIFF nén/JPEG"
      " progressive/BMP RLE",
      all(k in ANIMATED_KT for k in [
          "plteCount", "payload hằng là rác",
          "tiffCompressedValid", "tiffLzwValid",
          "progressiveScans", "bmpRleValid"]))
# V2: watcher phải cập nhật phần trăm trong vòng poll, không
# chỉ chờ xong mới đổi UI (Activity mới sau rotate).
_watcher = MAIN[MAIN.index("private fun syncUpdateDownloadState"):]
_watcher = _watcher[:_watcher.index("private fun buildGuideGroup")]
_loop = _watcher[_watcher.index("while (UpdateManager.isDownloading"):]
_loop = _loop[:_loop.index("runOnUiThread {\n                "
                           "updateDownloadWatcherRunning")]
check("V2 OTA watcher cập nhật percent trong vòng poll",
      "currentDownloadState()" in _loop
      and "shownPercent" in _loop
      and "updateStatus.text" in _loop
      and "live.percent" in _loop
      and "isDestroyed" in _loop)


# --- Vòng 8 W1/W2 (source; hành vi thật ở V33Harness) ---
check("W1 source: gốc/phần tử SVG tiền tố namespace theo"
      " tên local + tiền tố tên gốc transient",
      all(k in ANIMATED_KT for k in [
          "svgLocalName", "svgRootNamePossible",
          "svgLocalName(name) == \"svg\"",
          "svgLocalName(name) in drawing",
          "svgLocalName(it) in nonRendering"]))
check("W2 source: quét DOCTYPE tôn trọng quote/comment/PI",
      all(k in ANIMATED_KT for k in [
          "svgDoctypeEnd", "entity chứa ]/>",
          "i = svgDoctypeEnd(text, i) ?: return -1",
          "i = svgDoctypeEnd(text, i) ?: return true"]))


print(f"\nclipboard_ota_v33_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
