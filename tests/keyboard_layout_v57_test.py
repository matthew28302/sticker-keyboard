# -*- coding: utf-8 -*-
"""Test v5.7: bố cục bàn phím một lưới tâm chung, đỡ gõ hụt.

User báo: "bố cục hơi lệch nhẹ, gõ hụt hoài, cảm giác gõ k đã,
dùng gboard ít gõ sai". Đo từ code v5.6 (màn 360dp): hàng chữ
tổng 10 đơn vị (đơn vị 36dp) nhưng hàng đáy chỉ 9,3 (đơn vị
38,7dp) nên tâm "," lệch +5,4dp khỏi cột z/s, tâm "." lệch
-5,4dp khỏi cột m/k, ENTER lệch -2dp khỏi DEL, space chỉ
123,9dp (34%). Tắt phím sticker hàng đáy 8,2 đơn vị ("." lệch
-15,8dp), trang ký tự 10,8 đơn vị, hàng SHIFT trang ký tự 2
11 đơn vị (SHIFT/DEL co 54 -> 49dp). Thêm vách đứng trên hàng
đầu: chạm cao hơn mép q-p 1dp là trúng toolbar/gợi ý.

Sửa v5.7: mọi hàng mọi trang tổng đúng 10 đơn vị, SPACE nhận
phần còn lại, SHIFT/DEL/?123/ABC/ENTER luôn 1,5u, STICKER và
=< = 1u, 8 ký tự giữa SHIFT/DEL trang ký tự 2 mỗi phím
0,875u; dải vớt 8dp đáy strip thuộc hàng đầu; khe vẽ hẹp
4/5dp -> 3/4dp; rung phím qua Vibrator 12ms theo công tắc app
(không bị cài đặt phản hồi chạm hệ thống nuốt).

Mirror hình học KeyboardCanvasView + khẳng định source, đo bề
rộng 320/360/390/412/480dp x trang chữ/ký tự 1/ký tự 2 x
sticker bật/tắt x hàng số bật/tắt.
Chạy: python3 tests/keyboard_layout_v57_test.py
"""
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
CANVAS = (BASE / "KeyboardCanvasView.kt").read_text()
SERVICE = (BASE / "StickerKeyboardService.kt").read_text()
MANIFEST = (ROOT / "app/src/main/AndroidManifest.xml").read_text()

passed = failed = 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
        print("PASS", name)
    else:
        failed += 1
        print("FAIL", name)


# --- Mirror weightFor/layoutKeys v5.7 ---
def weight(key, row):
    if key in ("SHIFT", "DEL", "?123", "ABC", "ENTER"):
        return 1.5
    if key == "SPACE":
        return 0.0
    if len(row) == 10 and row[0] == "SHIFT":
        return 0.875
    return 1.0


def layout(row, inset, width):
    weights = [weight(k, row) for k in row]
    others = sum(weights) + inset * 2
    space_w = max(2.0, 10.0 - others) if "SPACE" in row else 0.0
    unit = width / (others + space_w)
    x = inset * unit
    rects = {}
    for i, k in enumerate(row):
        w = (space_w if k == "SPACE" else weights[i]) * unit
        rects[k] = (x, x + w)
        x += w
    return unit, rects


def bottom(symbol, page2, sticker):
    row = ["ABC" if symbol else "?123", ","]
    if symbol:
        row.append("?123" if page2 else "=\\<")
    if sticker:
        row.append("STICKER")
    return row + ["SPACE", ".", "ENTER"]


def pages(number_row, sticker):
    letter = []
    if number_row:
        letter.append((list("1234567890"), 0.0))
    letter += [
        (list("qwertyuiop"), 0.0),
        (list("asdfghjkl"), 0.5),
        (["SHIFT"] + list("zxcvbnm") + ["DEL"], 0.0),
        (bottom(False, False, sticker), 0.0),
    ]
    sym1 = [(list("1234567890"), 0.0)]
    if number_row:
        sym1.append((list("₫§©®™±²³½★"), 0.0))
    sym1 += [
        (list("@#$%&*-+()"), 0.0),
        (["SHIFT", "!", '"', "'", ":", ";", "/", "?", "DEL"], 0.0),
        (bottom(True, False, sticker), 0.0),
    ]
    sym2 = []
    if number_row:
        sym2.append((list("1234567890"), 0.0))
    sym2 += [
        (list("~`|•√π÷×¶∆"), 0.0),
        (list("£¥€¢^°={}\\"), 0.0),
        (["SHIFT", "[", "]", "<", ">", "_", "…", "¡", "¿", "DEL"], 0.0),
        (bottom(True, True, sticker), 0.0),
    ]
    return {"letter": letter, "sym1": sym1, "sym2": sym2}


WIDTHS = (320, 360, 390, 412, 480)
for width in WIDTHS:
    for number_row in (False, True):
        for sticker in (False, True):
            pg = pages(number_row, sticker)
            tag = f"W={width} num={number_row} sticker={sticker}"
            # Mọi hàng: đơn vị = width/10, phủ kín 0..width,
            # không khe chết giữa các phím kề.
            ok = True
            for rows in pg.values():
                for row, inset in rows:
                    unit, rects = layout(row, inset, width)
                    if abs(unit - width / 10) > 1e-6:
                        ok = False
                    spans = [rects[k] for k in row]
                    if abs(spans[0][0] - inset * unit) > 1e-6:
                        ok = False
                    if abs(spans[-1][1] - (width - inset * unit)) > 1e-6:
                        ok = False
                    for (_, r1), (l2, _) in zip(spans, spans[1:]):
                        if abs(r1 - l2) > 1e-6:
                            ok = False
            check(f"mọi hàng tổng 10u, phủ kín, không khe ({tag})", ok)

            # Tâm phím chức năng/hàng đáy đứng yên giữa các
            # trang và trùng cột hàng trên: ?123/ABC = SHIFT,
            # "," = z = s, "." = m = k, ENTER = DEL.
            def center(page, row_idx, key):
                row, inset = pg[page][row_idx]
                _, rects = layout(row, inset, width)
                l, r = rects[key]
                return (l + r) / 2, r - l

            li = len(pg["letter"]) - 1
            shift_c, shift_w = center("letter", li - 1, "SHIFT")
            del_c, del_w = center("letter", li - 1, "DEL")
            z_c, _ = center("letter", li - 1, "z")
            s_c, _ = center("letter", li - 2, "s")
            m_c, _ = center("letter", li - 1, "m")
            k_c, _ = center("letter", li - 2, "k")
            same = abs(z_c - s_c) < 1e-6 and abs(m_c - k_c) < 1e-6
            for page in ("letter", "sym1", "sym2"):
                bi = len(pg[page]) - 1
                first = pg[page][bi][0][0]
                fc, fw = center(page, bi, first)
                comma_c, _ = center(page, bi, ",")
                dot_c, _ = center(page, bi, ".")
                enter_c, enter_w = center(page, bi, "ENTER")
                space_l, space_r = layout(
                    pg[page][bi][0], 0.0, width)[1]["SPACE"]
                same = same and abs(fc - shift_c) < 1e-6 \
                    and abs(fw - shift_w) < 1e-6 \
                    and abs(comma_c - z_c) < 1e-6 \
                    and abs(dot_c - m_c) < 1e-6 \
                    and abs(enter_c - del_c) < 1e-6 \
                    and abs(enter_w - del_w) < 1e-6 \
                    and abs(space_r - 7.5 * width / 10) < 1e-6
                # SHIFT/DEL hàng ký tự cùng tâm + bề rộng trang chữ.
                if page != "letter":
                    sc, sw = center(page, bi - 1, "SHIFT")
                    dc, dw = center(page, bi - 1, "DEL")
                    same = same and abs(sc - shift_c) < 1e-6 \
                        and abs(sw - shift_w) < 1e-6 \
                        and abs(dc - del_c) < 1e-6 \
                        and abs(dw - del_w) < 1e-6
            check(f"tâm SHIFT/DEL/,/./ENTER trùng lưới mọi trang ({tag})",
                  same)

# Space trang chữ: sticker bật 4u (40%), tắt 5u (50%),
# tâm space không sticker đúng giữa màn.
for width in WIDTHS:
    _, r_on = layout(bottom(False, False, True), 0.0, width)
    _, r_off = layout(bottom(False, False, False), 0.0, width)
    check(f"space chữ W={width}: bật sticker 4u, tắt 5u tâm giữa màn",
          abs((r_on["SPACE"][1] - r_on["SPACE"][0]) - 0.4 * width) < 1e-6
          and abs((r_off["SPACE"][1] - r_off["SPACE"][0])
                  - 0.5 * width) < 1e-6
          and abs((r_off["SPACE"][0] + r_off["SPACE"][1]) / 2
                  - width / 2) < 1e-6)

# --- Khẳng định source ---
check("weightFor không còn SPACE 3.2 / STICKER 1.1 / =< 1.5",
      "3.2f" not in CANVAS and "1.1f" not in CANVAS
      and '"SHIFT", "DEL", "?123", "ABC", "ENTER" -> 1.5f' in CANVAS
      and "0.875f" in CANVAS)
check("layoutKeys cấp SPACE phần còn lại đủ 10u",
      "(10f - others).coerceAtLeast(2f)" in CANVAS)
check("dải vớt 8dp trên hàng đầu ở cellAt + stripIndexAt",
      "firstTop - dp(8f)" in CANVAS
      and "stripHeightPx() - dp(8f)" in CANVAS)
check("khe vẽ ngang 3dp dọc 4dp (gapX 1.5 / gapY 2)",
      "val gapX = dp(1.5f)" in CANVAS
      and "val gapY = dp(2f)" in CANVAS)
check("rung phím Vibrator 12ms theo công tắc app",
      "VibrationEffect.createOneShot(12L, 96)" in SERVICE
      and "private fun keyHaptic()" in SERVICE
      and "if (!settings.haptic) return" in SERVICE
      and "android.permission.VIBRATE" in MANIFEST)
check("keyFeedback dùng keyHaptic, không KEYBOARD_TAP nữa",
      "keyHaptic()\n        keySound(key)" in SERVICE)
check("preview phím giữ nguyên (bong bóng 52x48dp)",
      "maxOf(cell.rect.width(), dp(52f))" in CANVAS
      and "val h = dp(48f)" in CANVAS)

print(f"\n{passed} passed, {failed} failed")
raise SystemExit(1 if failed else 0)
