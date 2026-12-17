# -*- coding: utf-8 -*-
"""
Test hồi quy audit cuối v2.9 (4 cụm chặn + điểm nhỏ):
1. soos họ âm tiết mở (corpus đầy đủ ở tone_coda_v27_test.py).
2. Toolbar 5 mục luôn tới được: chip Dán cạnh icon, tắt gợi ý
   vẫn mở Cài đặt tại bàn phím (mirror hình học strip + source).
3. GIF/sticker động trần cứng 512 trước MIME, Zalo <=384, trần
   mềm byte, re-encode GIF vuông trong suốt/hạ tĩnh PNG + toast
   (mirror planner từng app đích + source; GIF thật ở
   tests/kotlin/AuditV29FinalHarness.kt).
4. Dịch: sửa/xóa input vô hiệu bản cũ ngay, Chèn khớp input,
   trần chiều cao ô nhập/kết quả (mirror máy trạng thái + source).
Điểm nhỏ: bánh răng răng dày, accent Hồng tương phản >=4.5,
toolbar chia đều bề ngang.
Chạy: python3 tests/audit_v29_final_fix_test.py
"""
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
SVC = (BASE / "StickerKeyboardService.kt").read_text()
CANVAS = (BASE / "KeyboardCanvasView.kt").read_text()
ICONS = (BASE / "KeyboardIcons.kt").read_text()
SETTINGS = (BASE / "KeyboardSettings.kt").read_text()
PLANNER = (BASE / "stickers/StickerSendPlanner.kt").read_text()
RESIZER = (BASE / "stickers/AnimatedGifResizer.kt").read_text()
KLIPY = (BASE / "stickers/KlipyClient.kt").read_text()
TELEX = (BASE / "telex/TelexEngine.kt").read_text()
STRINGS = (ROOT / "app/src/main/res/values/strings.xml").read_text()
GEAR_XML = (ROOT / "app/src/main/res/drawable/ic_settings.xml").read_text()

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from telex_test import compose  # noqa: E402

passed = failed = 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name)


# --- 1. Họ soos + Anh thật ---
for raw, expected in [
        ("soos", "số"), ("saas", "sấ"), ("sees", "sế"),
        ("saws", "sắ"), ("foos", "fố"), ("roos", "rố"),
        ("jooj", "jộ"), ("caas", "cấ"), ("maas", "mấ"),
        ("beef", "beef"), ("door", "door"), ("bees", "bees"),
        ("java", "java"), ("casa", "casa"), ("casaa", "cáaa"),
        # Re-audit: mays/trais/vias Việt thắng phái sinh Anh,
        # may/mary/marys/via + chaos/hair/chair/vary giữ Anh.
        ("mays", "máy"), ("Mays", "Máy"), ("trais", "trái"),
        ("vias", "vía"), ("may", "may"), ("mary", "mary"),
        ("marys", "marys"), ("via", "via"), ("chaos", "chaos"),
        ("hair", "hair"), ("chair", "chair"), ("vary", "vary"),
        ("days", "days"), ("pays", "pays"), ("says", "says")]:
    check(f"telex {raw}->{expected}", compose(raw) == expected)
check("telex source isModifiedOpenSyllable + onset j hẹp",
      "isModifiedOpenSyllable" in TELEX
      and "MODIFIED_OPEN_CLUSTERS" in TELEX)
check("telex VIETNAMESE_WINS_DERIVED mays/trais/vias",
      'VIETNAMESE_WINS_DERIVED = setOf("mays", "trais", "vias")'
      in TELEX)

# --- 2. Toolbar mirror hình học ---
def strip_index(mode, x_dp, width_dp):
    """Mirror KeyboardCanvasView.stripIndexAt (dp)."""
    if mode == "TOOLBAR":
        idx = int(x_dp / (width_dp / 5))
        return idx if 0 <= idx < 5 else -1
    if mode == "TOOLBAR_PASTE":
        return int(x_dp / 44) if x_dp < 44 * 5 else 5
    return -1


for width in (320, 360, 412):
    centers = [strip_index("TOOLBAR", width * (i + 0.5) / 5, width)
               for i in range(5)]
    check(f"toolbar {width}dp 5 icon chia đều chạm được",
          centers == [0, 1, 2, 3, 4])
    paste = [strip_index("TOOLBAR_PASTE", 22 + 44 * i, width)
             for i in range(5)]
    check(f"toolbar+Dán {width}dp icon vẫn chạm được",
          paste == [0, 1, 2, 3, 4])
    check(f"toolbar+Dán {width}dp chip Dán chạm được",
          strip_index("TOOLBAR_PASTE", width - 20, width) == 5)
    check(f"chip Dán {width}dp rộng >=64dp",
          width - 8 - (44 * 5 + 4) >= 64)
check("canvas TOOLBAR_PASTE + Dán dispatch",
      "TOOLBAR_PASTE" in CANVAS and 'onSuggestion("Dán")' in CANVAS)
check("service rảnh luôn toolbar (tắt gợi ý vẫn tới Cài đặt)",
      "imeMode == ImeMode.TEXT && composing.isEmpty()" in SVC
      and "StripMode.TOOLBAR_PASTE" in SVC
      and "StripMode.TOOLBAR" in SVC)
check("toolbar không còn cell 52dp dồn trái",
      "dp(52f)" not in CANVAS.split("drawStrip")[1].split("previewRectInto")[0])

# --- 3. Planner mirror từng app đích ---
def mime_rank(mime, pkg):
    if pkg in ("com.facebook.orca", "com.facebook.mlite"):
        return {"image/gif": 0, "image/webp": 1}.get(mime, 2)
    return {"image/webp": 0, "image/png": 1, "image/gif": 2}.get(mime, 3)


def choose(pkg, cands):
    def key(c):
        d = max(c[2], c[3])
        size_rank = 0 if 1 <= d <= 512 else (1 if d == 0 else 2)
        if size_rank != 0:
            sharp = d
        elif pkg == "com.zing.zalo":
            sharp = -d if d <= 384 else d
        else:
            sharp = -d
        return (size_rank, 0 if c[4] <= 1_000_000 else 1,
                mime_rank(c[1], pkg), sharp, c[4])
    chosen = sorted(cands, key=key)[0]
    return chosen[0], max(chosen[2], chosen[3])


ZALO, MSG, TG = "com.zing.zalo", "com.facebook.orca", "org.telegram.messenger"
cases = [
    ("Zalo webp800+tinygif220", ZALO,
     [("webp800", "image/webp", 800, 800, 0),
      ("tinygif220", "image/gif", 220, 165, 0)], "tinygif220", 220),
    ("Zalo gif1024 một mình (needsResize ở planner Kotlin)", ZALO,
     [("gif1024", "image/gif", 1024, 768, 0)], "gif1024", 1024),
    ("Zalo webp512+tinywebp220", ZALO,
     [("webp512", "image/webp", 512, 512, 0),
      ("tinywebp220", "image/webp", 220, 220, 0)], "tinywebp220", 220),
    ("Messenger gif800+tinywebp220", MSG,
     [("gif800", "image/gif", 800, 600, 0),
      ("tinywebp220", "image/webp", 220, 220, 0)], "tinywebp220", 220),
    ("Messenger gif480 trong trần thắng webp320", MSG,
     [("gif480", "image/gif", 480, 480, 0),
      ("webp320", "image/webp", 320, 320, 0)], "gif480", 480),
    ("Telegram webp512 thắng gif480", TG,
     [("gif480", "image/gif", 480, 480, 0),
      ("webp512", "image/webp", 512, 512, 0)], "webp512", 512),
    ("Zalo webp512/3MB thua webp220 nhẹ", ZALO,
     [("webp512", "image/webp", 512, 512, 3_000_000),
      ("webp220", "image/webp", 220, 220, 200_000)], "webp220", 220),
]
for name, pkg, cands, expected_id, expected_dim in cases:
    got_id, got_dim = choose(pkg, cands)
    check(f"planner {name} -> {expected_id} {expected_dim}px",
          got_id == expected_id and got_dim == expected_dim)
check("planner sizeBytes + trần mềm + needsResize",
      "val sizeBytes: Long" in PLANNER
      and "SOFT_MAX_BYTES = 1_000_000L" in PLANNER
      and "needsResize" in PLANNER
      and "ZALO_PREFERRED_PX = 384" in PLANNER)
check("KLIPY sizeBytes từ file thật + dừng tải chỉ khi ideal",
      "sizeBytes = file.length()" in KLIPY
      and "animatedSmallSupported" not in KLIPY)
check("GIF re-encode vuông trong suốt giữ động",
      "object AnimatedGifResizer" in RESIZER
      and "median-cut" in RESIZER
      and "canvasSide" in RESIZER
      and "không phóng to" in RESIZER)
check("GIF loop NETSCAPE2.0 gốc giữ nguyên (hữu hạn/vô hạn/1 lần)",
      "loopCount" in RESIZER
      and "decoded.loopCount" in RESIZER
      and "if (loopCount != null)" in RESIZER)
check("service quá khổ: re-encode hoặc hạ tĩnh PNG + toast riêng",
      "resizeAnimatedGifFile" in SVC
      and "oversizeStaticFallback" in SVC
      and "sticker_animated_oversize_static" in SVC
      and "sticker_animated_oversize_static" in STRINGS)
# Mirror canvas/content của resizer: không phóng to, đệm vuông.
def canvas_side(max_dim, target):
    return min(target, max_dim)

def content_size(w, h, side):
    scale = side / max(w, h)
    if scale >= 1:
        return w, h
    return max(1, int(w * scale)), max(1, int(h * scale))

check("resizer 1024x768 -> canvas 384 nội dung 384x288",
      canvas_side(1024, 384) == 384
      and content_size(1024, 768, 384) == (384, 288))
check("resizer 220x165 đích 384 không phóng to",
      canvas_side(220, 384) == 220
      and content_size(220, 165, 220) == (220, 165))

# --- 4. Dịch mirror máy trạng thái ---
class TranslateSim:
    def __init__(self):
        self.input = ""
        self.result = ""
        self.result_for = None
        self.target = "en"
        self.result_target = None
        self.seq = 0

    def invalidate(self):
        self.result = ""
        self.result_for = None
        self.result_target = None
        self.seq += 1

    def edit(self, text):
        self.invalidate()
        self.input = text

    def translated(self, text, result, target="en"):
        self.input = text
        self.result = result
        self.result_for = text.strip()
        self.result_target = target
        self.target = target

    def current(self):
        if (self.result_for == self.input.strip()
                and self.result_target == self.target):
            return self.result
        return ""

    def insert(self):
        return self.current() or "RETRANSLATE"


sim = TranslateSim()
sim.translated("xin chào", "hello")
check("dịch khớp input chèn được", sim.insert() == "hello")
sim.edit("xin chào bạn")
check("sửa nguồn: bản cũ vô hiệu, Chèn dịch lại",
      sim.current() == "" and sim.insert() == "RETRANSLATE")
sim.translated("xin chào bạn", "hello friend")
sim.edit("")
check("xóa hết nguồn: không còn bản cũ để chèn",
      sim.current() == "" and sim.insert() == "RETRANSLATE")
sim.translated("cảm ơn", "thank you")
sim.invalidate()  # đổi ngôn ngữ đích
check("đổi ngôn ngữ đích vô hiệu bản cũ", sim.current() == "")
check("service invalidate mọi đường sửa/xóa/đổi đích",
      SVC.count("invalidateTranslateResult()") >= 5
      and "translateResultForInput" in SVC
      and "currentTranslation()" in SVC)
check("long-press ký tự phụ panel dịch vào ô dịch, undo tại ô dịch",
      "translateQueryLenBefore" in SVC
      and "st.mode == ImeMode.TRANSLATE" in SVC
      and "translateQuery.append(text)" in SVC)
check("dịch trần chiều cao 56dp/2 dòng",
      SVC.count("maxHeight = dp(56)") == 2
      and SVC.count("maxLines = 2") == 2)

# --- Điểm nhỏ ---
check("bánh răng silhouette răng dày (Canvas + XML evenOdd)",
      "EVEN_ODD" in ICONS and "evenOdd" in GEAR_XML
      and "spokes" not in ICONS)
def luminance(hex_color):
    channels = [int(hex_color[i:i + 2], 16) / 255 for i in (1, 3, 5)]
    channels = [c / 12.92 if c <= 0.03928
                else ((c + 0.055) / 1.055) ** 2.4 for c in channels]
    return 0.2126 * channels[0] + 0.7152 * channels[1] \
        + 0.0722 * channels[2]

def contrast(a, b):
    la, lb = luminance(a), luminance(b)
    return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)

check("accent Hồng #C2255C trên panel #F7E8EE tương phản >=4.5",
      "#C2255C" in SETTINGS
      and contrast("#C2255C", "#F7E8EE") >= 4.5
      and contrast("#FFFFFF", "#C2255C") >= 4.5)
check("version giữ 15/2.9",
      "versionCode = 15" in (ROOT / "app/build.gradle.kts").read_text()
      and 'versionName = "2.9"' in (ROOT / "app/build.gradle.kts").read_text())

print(f"\naudit_v29_final_fix: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
