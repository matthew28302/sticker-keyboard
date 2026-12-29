# -*- coding: utf-8 -*-
"""Render panel sticker v6.4 -> v6.5 dung so do layout that
(dp @2x, man 390dp), sticker cho that giai ma tu assets b64
trong git HEAD. Cung hinh hoc v6.4 (panel 328dp, chip mot
cap phang cham 48dp pill 38dp chu 14sp icon 24dp, luoi
5 cot o 75,6x77dp thay 15), chi doi hai diem user chi
(user: "ghim k con o dau, roi loi ra nut xoa het? chi vay
ni"), cung trang thai dang xem Gan day co sticker:

- TRUOC v6.4: Gan day dau hang, dang xem Gan day thi chip
  "Xoa het" loi ra ngay sau Gan day, Ghim dung thu ba.
- SAU v6.5: Ghim DAU TIEN (luon hien ke ca chua ghim),
  Gan day ngay sau, khong con chip/nut Xoa het o bat ky
  trang thai nao.

Chay: python3 tests/render_panel_v65.py [duong-dan-ra.png]
"""
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from render_panel_v64 import (  # noqa: E402
    ACCENT, PAGE_BG, S, TEXT, W, clipped, dog_stickers,
    draw_chips, draw_grid, draw_tabs, font, panel, text_center,
)
from PIL import Image, ImageDraw  # noqa: E402

OUT = pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else (
    pathlib.Path.home()
    / "workspace/your_files/meowlish-keyboard-v65-panel.png"
)


def main():
    stickers = dog_stickers(15)
    page_w, page_h = 390 * 2 + 36, 368 + 176
    img = Image.new("RGB", (page_w * S, page_h * S), PAGE_BG)
    d = ImageDraw.Draw(img)
    text_center(d, page_w / 2, 26,
                "Panel sticker Meowlish Keyboard — v6.4 → v6.5",
                font(17, True), TEXT)
    text_center(d, page_w / 2, 48,
                "Cùng màn 390dp, cùng đang xem Gần đây, đúng số đo layout",
                font(12), (110, 95, 80))

    # --- Truoc: v6.4 dang xem Gan day, Xoa het loi ra ---
    ox, oy = 12, 92
    before = [
        ("Gần đây", True, stickers[1]), ("Xóa hết", False, None),
        ("Ghim", False, stickers[2]), ("Mèo", False, stickers[3]),
        ("Chó", False, stickers[0]), ("Meme", False, stickers[5]),
        ("Cute", False, stickers[6]),
    ]
    assert [c[0] for c in before[:3]] == ["Gần đây", "Xóa hết", "Ghim"]
    text_center(d, ox + W / 2, oy - 12,
                "TRƯỚC v6.4 — Ghim không ở đầu, lòi nút Xóa hết",
                font(13, True), (160, 60, 40))
    panel(img, ox, oy, 328)
    clipped(img, ox, oy, 328, lambda layer: (
        draw_tabs(layer, ox, oy),
        draw_chips(layer, ox, oy + 49, before,
                   icon_dp=24, pad_left=8, pad_right=10, margin=3,
                   pad_left_no_icon=10),
        draw_grid(layer, ox, oy + 97, 5, 231 / 3, stickers[:15])))
    notes = ["Đang xem Gần đây: chip Xóa hết chèn ngay sau",
             "Gần đây, đẩy Ghim khỏi đầu hàng chip."]
    for k, line in enumerate(notes):
        text_center(d, ox + W / 2, oy + 368 + 16 + k * 18,
                    line, font(12), (110, 95, 80))

    # --- Sau: v6.5 Ghim dau tien, khong Xoa het ---
    ox2 = 12 + W + 12
    after = [
        ("Ghim", False, stickers[2]), ("Gần đây", True, stickers[1]),
        ("Mèo", False, stickers[3]), ("Chó", False, stickers[0]),
        ("Meme", False, stickers[5]), ("Cute", False, stickers[6]),
        ("Thú", False, stickers[7]), ("AI", False, stickers[8]),
    ]
    assert after[0][0] == "Ghim" and after[1][0] == "Gần đây"
    assert all(c[0] != "Xóa hết" for c in after)
    text_center(d, ox2 + W / 2, oy - 12,
                "SAU v6.5 — Ghim đầu tiên, không nút Xóa hết",
                font(13, True), ACCENT)
    panel(img, ox2, oy, 328)
    clipped(img, ox2, oy, 328, lambda layer: (
        draw_tabs(layer, ox2, oy),
        draw_chips(layer, ox2, oy + 49, after,
                   icon_dp=24, pad_left=8, pad_right=10, margin=3,
                   pad_left_no_icon=10),
        draw_grid(layer, ox2, oy + 97, 5, 231 / 3, stickers[:15])))
    notes = ["Ghim đứng đầu hàng chip (luôn hiện kể cả chưa",
             "ghim bộ nào), Gần đây ngay sau, bỏ hẳn Xóa hết;",
             "lưới 5 cột, một cấp chip, chạm gửi ngay giữ nguyên."]
    for k, line in enumerate(notes):
        text_center(d, ox2 + W / 2, oy + 368 + 16 + k * 18,
                    line, font(12), (110, 95, 80))

    OUT.parent.mkdir(parents=True, exist_ok=True)
    img.save(OUT)
    print(f"saved {OUT} {img.width}x{img.height}")


if __name__ == "__main__":
    main()
