# -*- coding: utf-8 -*-
"""Test v3.2: chiều cao phím chữ và ký tự không đổi.

User chốt kèm ảnh hai trang: "làm chiều cao phím chữ và ký tự
k đổi". Nguyên nhân cũ: bật hàng số thì trang chữ 5 hàng còn
trang ký tự (?123 và =\\<) luôn 4 hàng, chuyển trang bàn phím
co lại đúng một hàng (48-72dp). Sửa: số hàng chung không phụ
thuộc trang (PanelGeometry.keyboardRowCount), trang ký tự bù
đủ hàng khi bật hàng số (trang 1 thêm hàng ký tự phụ dưới hàng
số, trang 2 thêm hàng số trên cùng).

Mirror hình học KeyboardCanvasView/PanelGeometry + khẳng định
source, đo mọi tổ hợp chiều cao phím 48/56/64/72dp x bề rộng
320/360/412dp x hàng số bật/tắt x strip hiện/ẩn: tổng chiều
cao và chiều cao/tọa độ từng hàng của trang chữ = trang ký tự
1 = trang ký tự 2, bằng nhau tuyệt đối.
Chạy: python3 tests/keyboard_height_v32_test.py
"""
import pathlib
import re

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
CANVAS = (BASE / "KeyboardCanvasView.kt").read_text()
PANEL = (BASE / "PanelGeometry.kt").read_text()
SETTINGS = (BASE / "KeyboardSettings.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

passed = failed = 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name)


# --- Hằng số / hàm hình học dùng chung ---
check("PanelGeometry STRIP 44 / đệm đáy 4 / hàng gốc 4",
      "const val STRIP_DP = 44" in PANEL
      and "const val BOTTOM_PAD_DP = 4" in PANEL
      and "const val BASE_ROW_COUNT = 4" in PANEL)
check("keyboardRowCount chỉ phụ thuộc hàng số, không phụ thuộc trang",
      "fun keyboardRowCount(numberRow: Boolean): Int =" in PANEL
      and "BASE_ROW_COUNT + if (numberRow) 1 else 0" in PANEL
      and "symbolMode" not in PANEL)
check("keyboardHeightDp = strip + hàng*cao phím + đệm đáy",
      "fun keyboardHeightDp(" in PANEL
      and "(if (stripVisible) STRIP_DP else 0)" in PANEL
      and "keyboardRowCount(numberRow) * keyHeightDp + BOTTOM_PAD_DP"
      in PANEL)
check("panelHeightDp giữ nguyên giá trị cũ qua keyboardHeightDp",
      "keyboardHeightDp(keyHeightDp, numberRow, stripVisible = true)"
      in PANEL)
check("Canvas rowCount dùng chung, không còn !symbolMode",
      "PanelGeometry.keyboardRowCount(snapshot.numberRow)" in CANVAS
      and "snapshot.numberRow && !symbolMode" not in CANVAS)
check("Canvas strip/đệm đáy dùng hằng PanelGeometry",
      "dp(PanelGeometry.STRIP_DP.toFloat())" in CANVAS
      and "dp(PanelGeometry.BOTTOM_PAD_DP.toFloat())" in CANVAS
      and "StripMode.GONE" in CANVAS)
check("version 20/3.4",
      "versionCode = 20" in GRADLE
      and 'versionName = "3.4"' in GRADLE)

heights = [int(v) for v in re.findall(
    r'(?:LOW|MEDIUM|HIGH|EXTRA_HIGH)\("[a-z_]+", (\d+)\)', SETTINGS)]
check("4 mức chiều cao phím 48/56/64/72dp",
      heights == [48, 56, 64, 72])

# --- Hàng phím từng trang (mirror rows(), khóa bằng source) ---
NUMBERS = list("1234567890")
EXTRA = ["₫", "§", "©", "®", "™", "±", "²", "³", "½", "★"]
SYM1 = [NUMBERS,
        list("@#$%&*-+()"),
        ["SHIFT", "!", '"', "'", ":", ";", "/", "?", "DEL"]]
SYM2 = [["~", "`", "|", "•", "√", "π", "÷", "×", "¶", "∆"],
        ["£", "¥", "€", "¢", "^", "°", "=", "{", "}", "\\"],
        ["SHIFT", "[", "]", "<", ">", "_", "…", "¡", "¿", "DEL"]]
ALPHA = [list("qwertyuiop"), list("asdfghjkl"),
         ["SHIFT"] + list("zxcvbnm") + ["DEL"]]


def rows(page, number_row):
    """Hàng nội dung + hàng đáy (đáy chung mọi trang)."""
    if page == "alpha":
        body = ([NUMBERS] if number_row else []) + ALPHA
    elif page == "sym1":
        body = [NUMBERS] + ([EXTRA] if number_row else []) + SYM1[1:]
    else:
        body = ([NUMBERS] if number_row else []) + SYM2
    return body + [["BOTTOM"]]


flat = re.sub(r"\s+", " ", CANVAS)
for name, row in [("hàng số", NUMBERS), ("hàng ký tự phụ", EXTRA)]:
    literal = "listOf(" + ", ".join(f'"{k}"' for k in row) + ")"
    check(f"source có {name} 10 phím", literal in flat)
check("trang ký tự 1 bù hàng phụ chỉ khi bật hàng số",
      flat.count("if (snapshot.numberRow)") == 3)
check("hàng ký tự phụ không trùng phím trang ký tự 1/2",
      not (set(EXTRA) & set(sum(SYM1 + SYM2, [])))
      and len(set(EXTRA)) == 10)
for number_row in (False, True):
    counts = {p: len(rows(p, number_row))
              for p in ("alpha", "sym1", "sym2")}
    check(f"số hàng 3 trang bằng nhau (hàng số={number_row}): {counts}",
          len(set(counts.values())) == 1
          and counts["alpha"] == 4 + (1 if number_row else 0))

# --- Đo geometry: mọi tổ hợp, bằng nhau tuyệt đối ---
STRIP_DP, BOTTOM_PAD_DP = 44, 4


def geometry(page, key_h, width, number_row, strip_visible):
    strip = STRIP_DP if strip_visible else 0
    page_rows = rows(page, number_row)
    tops = [strip + i * key_h for i in range(len(page_rows))]
    total = strip + len(page_rows) * key_h + BOTTOM_PAD_DP
    # Hàng 10 phím (số/ký tự phụ) phủ kín bề ngang mọi bề rộng.
    unit10 = width / 10
    return {
        "rows": len(page_rows), "row_h": key_h, "tops": tops,
        "total": total, "unit10": unit10,
        "span10": unit10 * 10,
    }


print("keyH width numberRow strip | total alpha=sym1=sym2 (dp)")
for key_h in heights:
    for width in (320, 360, 412):
        for number_row in (False, True):
            for strip_visible in (True, False):
                geos = {p: geometry(p, key_h, width, number_row,
                                     strip_visible)
                        for p in ("alpha", "sym1", "sym2")}
                same = len({(g["rows"], g["row_h"], tuple(g["tops"]),
                             g["total"]) for g in geos.values()}) == 1
                check(
                    f"geometry {key_h}dp w{width} "
                    f"số={number_row} strip={strip_visible} "
                    f"tổng={geos['alpha']['total']}dp",
                    same
                    and geos["alpha"]["span10"] == width)
                if width == 360:
                    print(f"{key_h:4} {width:5} {str(number_row):9} "
                          f"{str(strip_visible):5} | "
                          f"{geos['alpha']['total']} "
                          f"({geos['alpha']['rows']} hàng x {key_h}dp)")

# Trước sửa (hàng số bật): trang chữ hơn trang ký tự đúng 1 hàng.
for key_h in heights:
    old_alpha = STRIP_DP + 5 * key_h + BOTTOM_PAD_DP
    old_sym = STRIP_DP + 4 * key_h + BOTTOM_PAD_DP
    check(f"lệch cũ ở {key_h}dp đúng một hàng",
          old_alpha - old_sym == key_h)

print(f"\n{passed} pass / {failed} fail")
raise SystemExit(1 if failed else 0)
