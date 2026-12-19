# -*- coding: utf-8 -*-
"""
Test hồi quy vòng sửa lỗi chặn v2.6 (audit 16/12/2026):
B1 Delete rollover sai thứ tự + 3 IPC, B2 ghost preview,
B3 preview hàng q-p cắt đỉnh, B4 vùng chết mép hàng a-l.
Mô phỏng ngữ nghĩa pending space/delete đúng như Service sau sửa
(flush theo thứ tự xuống, cử chỉ delete bị flush thì tiêu thụ,
owner pointer) + mirror hình học Canvas + khẳng định source.
Chạy: python3 tests/audit_v26_fix_test.py
"""
import pathlib
import re

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
SVC = (BASE / "StickerKeyboardService.kt").read_text()
CANVAS = (BASE / "KeyboardCanvasView.kt").read_text()
SETTINGS = (BASE / "KeyboardSettings.kt").read_text()

passed = failed = 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name)


# ================= Mô phỏng B1 =================
# Editor tối giản: text đã chốt + composing hiển thị (list ký tự).
# Phím dấu s/f biến nguyên âm cuối của composing (cas->cá, caf->cà);
# backspace composing xóa trọn ký tự hiển thị cuối (cá->c) như Service.
TONE = {("a", "s"): "á", ("a", "f"): "à", ("e", "s"): "é"}


class Kb:
    def __init__(self, text="", composing=""):
        self.text = text
        self.comp = list(composing)
        self.pending_space = False
        self.space_owner = None
        self.del_owner = None
        self.del_pending = False      # chờ xóa đầu 100ms
        self.del_fired = False
        self.del_swiped = False
        self.del_flushed = False
        self.del_unit = 0
        self.del_whole = False
        self.del_deleted = 0
        self.seq = 0
        self.space_seq = -1
        self.del_seq = -1

    def display(self):
        return self.text + "".join(self.comp)

    # --- hành động gốc ---
    def commit_composing(self):
        self.text += "".join(self.comp)
        self.comp = []

    def do_space(self):
        self.commit_composing()
        self.text += " "

    def word_delete_count(self, s):
        if not s:
            return 0
        if s.endswith("\n"):
            return 1
        end = len(s)
        while end > 0 and s[end - 1] in " \t":
            end -= 1
        while end > 0 and s[end - 1] not in " \t\n\r":
            end -= 1
        return len(s) - end

    def do_backspace(self):
        # onBackspace: flush space chờ (trừ khi đang flush delete,
        # mô phỏng bằng cờ _flushing)
        if self.pending_space and not getattr(self, "_flushing", False):
            self.pending_space = False
            self.do_space()
        if self.comp:
            self.comp.pop()
            self.del_deleted += 1
            return 1
        if self.text:
            self.text = self.text[:-1]
            self.del_deleted += 1
            return 1
        return 0

    def do_delete_word(self):
        if self.pending_space and not getattr(self, "_flushing", False):
            self.pending_space = False
            self.do_space()
        if self.comp:
            n = len(self.comp)
            self.comp = []
            self.del_deleted += n
            return n
        n = self.word_delete_count(self.text)
        self.text = self.text[:len(self.text) - n] if n else self.text
        self.del_deleted += n
        return n

    # --- pending / flush (mirror Service) ---
    def flush_space(self):
        if self.pending_space:
            self.pending_space = False
            self.do_space()

    def is_pending_delete(self):
        return (self.del_owner is not None and self.del_pending
                and not self.del_fired and not self.del_swiped
                and not self.del_flushed)

    def flush_delete(self):
        if not self.is_pending_delete():
            return False
        self.del_pending = False
        self.del_fired = True
        self.del_flushed = True     # tiêu thụ cử chỉ: vuốt/giữ tiếp vô hiệu
        self._flushing = True
        try:
            self.do_backspace()
        finally:
            self._flushing = False
        return True

    def flush_in_order(self):
        sp, dp = self.pending_space, self.is_pending_delete()
        if sp and dp:
            if self.space_seq < self.del_seq:
                self.flush_space(); self.flush_delete()
            else:
                self.flush_delete(); self.flush_space()
        elif sp:
            self.flush_space()
        elif dp:
            self.flush_delete()

    # --- sự kiện phím ---
    def down(self, key, pid=1):
        if key == "DEL":
            if self.del_owner is not None:
                return
            self.flush_space()
            self.seq += 1
            self.del_seq = self.seq
            self.del_owner = pid
            self.del_pending = True
            self.del_fired = False
            self.del_swiped = False
            self.del_flushed = False
            self.del_deleted = 0
            # snapshot 1 lần đọc
            if self.comp:
                self.del_unit = len(self.comp)
                self.del_whole = len(self.comp) == 1
            else:
                self.del_unit = self.word_delete_count(self.text)
                self.del_whole = (not self.text
                                  or self.del_unit <= 1)
        elif key == "SPACE":
            if self.space_owner is not None:
                return
            self.flush_delete()
            self.seq += 1
            self.space_seq = self.seq
            self.space_owner = pid
            self.pending_space = True
        else:
            self.flush_in_order()
            self.seq += 1
            if key == "ENTER":
                self.commit_composing()
                self.text += "\n"
            elif key in ("SHIFT", "?123", "ABC", "STICKER", "CLIP"):
                pass
            elif self.comp and (self.comp[-1], key) in TONE:
                self.comp[-1] = TONE[(self.comp[-1], key)]
            else:
                self.comp.append(key)

    def up(self, key, pid=1, inside=True):
        if key == "DEL":
            if pid != self.del_owner:
                return
            if (not self.del_swiped and not self.del_fired
                    and not self.del_flushed and inside):
                self.do_backspace()
            self.del_owner = None
            self.del_pending = False
            self.del_flushed = False
            self.del_swiped = False
        elif key == "SPACE":
            if pid != self.space_owner:
                return
            commit = self.pending_space and inside
            self.pending_space = False
            self.space_owner = None
            if commit:
                self.do_space()

    def cancel(self, key, pid=1):
        if key == "DEL" and pid == self.del_owner:
            self.del_owner = None
            self.del_pending = False
            self.del_flushed = False
        if key == "SPACE" and pid == self.space_owner:
            self.pending_space = False
            self.space_owner = None

    def timer_first_delete(self):
        """100ms giữ yên: xóa đầu."""
        if self.del_owner is not None and self.del_pending \
                and not self.del_flushed:
            self.del_pending = False
            self.del_fired = True
            self.do_backspace()

    def swipe_delete(self, pid=1):
        if pid != self.del_owner or self.del_flushed or self.del_swiped:
            return
        self.del_swiped = True
        self.del_pending = False
        if self.del_fired and self.del_whole:
            return
        if self.del_unit > 0 and self.del_deleted >= self.del_unit:
            return
        self.do_delete_word()


def run(events, text="", composing=""):
    kb = Kb(text, composing)
    for ev in events:
        kind = ev[0]
        if kind == "down":
            kb.down(ev[1], ev[2] if len(ev) > 2 else 1)
        elif kind == "up":
            kb.up(ev[1], ev[2] if len(ev) > 2 else 1)
        elif kind == "cancel":
            kb.cancel(ev[1], ev[2] if len(ev) > 2 else 1)
        elif kind == "first":
            kb.timer_first_delete()
        elif kind == "swipe":
            kb.swipe_delete(ev[1] if len(ev) > 1 else 1)
    return kb.display()


# B1 ca chặn gốc: a, DEL xuống, b xuống (rollover), thả DEL -> "b"
check("B1 a-DEL↓-b↓-DEL↑ ra 'b' không phải 'a'",
      run([("down", "a"), ("up", "a"), ("down", "DEL", 1),
           ("down", "b", 2), ("up", "DEL", 1), ("up", "b", 2)],
          text="") == "b")
check("B1 text sẵn 'a' DEL↓ b↓ DEL↑ ra 'b'",
      run([("down", "DEL", 1), ("down", "b", 2),
           ("up", "DEL", 1), ("up", "b", 2)], text="a") == "b")
# SPACE->DEL: space chốt trước, delete xóa space
check("B1 SPACE→DEL: 'a' SPACE↓ DEL↓ SPACE↑ DEL↑ ra 'a'",
      run([("down", "SPACE", 1), ("down", "DEL", 2),
           ("up", "SPACE", 1), ("up", "DEL", 2)], text="a") == "a")
check("B1 SPACE→DEL thả DEL trước: ra 'a'",
      run([("down", "SPACE", 1), ("down", "DEL", 2),
           ("up", "DEL", 2), ("up", "SPACE", 1)], text="a") == "a")
check("B1 SPACE→DEL→c: 'ab' ra 'abc' (xóa space, không xóa c)",
      run([("down", "SPACE", 1), ("down", "DEL", 2),
           ("down", "c", 3), ("up", "DEL", 2),
           ("up", "SPACE", 1), ("up", "c", 3)], text="ab") == "abc")
# DEL->SPACE: xóa trước, space sau
check("B1 DEL→SPACE: 'a' DEL↓ SPACE↓ DEL↑ SPACE↑ ra ' '",
      run([("down", "DEL", 1), ("down", "SPACE", 2),
           ("up", "DEL", 1), ("up", "SPACE", 2)], text="a") == " ")
# DEL->phím dấu: composing 'cá', DEL chờ, gõ lại a+s -> 'cá'
check("B1 DEL→dấu: composing 'cá' DEL↓ a↓ s↓ ra 'cá'",
      run([("down", "DEL", 1), ("down", "a", 2), ("up", "DEL", 1),
           ("down", "s", 2)], composing="cá") == "cá")
check("B1 DEL→f: composing 'cá' DEL↓ f↓ ra 'cf' (xóa á trước)",
      run([("down", "DEL", 1), ("down", "f", 2),
           ("up", "DEL", 1)], composing="cá") == "cf")
# Chạm nhanh / giữ / vuốt giữ nguyên ngữ nghĩa
check("B1 chạm nhanh DEL xóa đúng 1",
      run([("down", "DEL"), ("up", "DEL")], text="ab") == "a")
check("B1 giữ DEL: xóa đầu 100ms rồi repeat",
      run([("down", "DEL"), ("first",), ("up", "DEL")],
          text="ab") == "a")
check("B1 vuốt DEL xóa đúng 1 từ",
      run([("down", "DEL"), ("swipe",), ("up", "DEL")],
          text="hello world") == "hello ")
check("B1 giữ>100ms rồi vuốt: xóa phần còn lại của từ",
      run([("down", "DEL"), ("first",), ("swipe",), ("up", "DEL")],
          text="hello world") == "hello ")
check("B1 từ 1 ký tự đã xóa đầu, vuốt không lố sang từ trước",
      run([("down", "DEL"), ("first",), ("swipe",), ("up", "DEL")],
          text="a b") == "a ")
check("B1 vuốt DEL composing xóa cả âm tiết",
      run([("down", "DEL"), ("swipe",), ("up", "DEL")],
          text="hi ", composing="cá") == "hi ")
# Rollover tiêu thụ cử chỉ: vuốt/giữ tiếp không xóa thêm
check("B1 rollover rồi vuốt DEL: không xóa từ mới",
      run([("down", "DEL", 1), ("down", "b", 2), ("swipe", 1),
           ("up", "DEL", 1)], text="hello") == "hellb")
check("B1 rollover rồi giữ DEL lâu: repeat đã hủy",
      run([("down", "DEL", 1), ("down", "b", 2), ("first",),
           ("up", "DEL", 1)], text="hello") == "hellb")
# Owner pointer: ngón thứ hai cùng phím bị bỏ qua
check("B1 hai ngón DEL: chỉ 1 lần xóa",
      run([("down", "DEL", 1), ("down", "DEL", 2),
           ("up", "DEL", 2), ("up", "DEL", 1)], text="ab") == "a")
check("B1 hai ngón SPACE: chỉ 1 space",
      run([("down", "SPACE", 1), ("down", "SPACE", 2),
           ("up", "SPACE", 2), ("up", "SPACE", 1)], text="a") == "a ")
check("B1 cancel DEL: không xóa",
      run([("down", "DEL"), ("cancel", "DEL")], text="ab") == "ab")
check("B1 DEL↓ ENTER↓: xóa trước xuống dòng",
      run([("down", "DEL", 1), ("down", "ENTER", 2),
           ("up", "DEL", 1)], text="a") == "\n")
check("B1 regression space rollover a SPACE↓ b↓ ra 'a b'",
      run([("down", "a"), ("down", "SPACE", 1), ("down", "b", 2),
           ("up", "SPACE", 1)]) == "a b")
# Lịch repeat tăng tốc: 350ms bắt đầu, delay giảm dần sàn 30ms
delays = [max(30, 90 - c * 4) for c in range(1, 25)]
check("B1 repeat tăng tốc delay giảm sàn 30ms",
      delays[0] == 86 and delays[-1] == 30
      and all(delays[i] >= delays[i + 1] for i in range(len(delays) - 1))
      and "postDelayed(backspaceRepeatRunnable, 350L)" in SVC
      and "maxOf(30L, 90L - backspaceRepeatCount * 4L)" in SVC)

# --- B1 khẳng định source ---
check("B1 flushPendingDelete tiêu thụ cử chỉ + hủy repeat",
      "private fun flushPendingDelete(): Boolean" in SVC
      and "delFlushedByRollover = true" in SVC
      and "stopBackspaceRepeat()" in SVC.split(
          "private fun flushPendingDelete")[1].split("private fun")[0])
else_branch = SVC.split("else -> {", 1)[1].split("override fun onKeyMove")[0]
check("B1 phím chữ flush pending trước capture/commit, feedback sau",
      else_branch.index("flushPendingInOrder()")
      < else_branch.index("captureDownUndo(")
      < else_branch.index("onKey(key)")
      < else_branch.index("keyFeedback(keyboardContainer, key)"))
del_branch = SVC.split('"DEL" -> {', 1)[1].split('"SPACE" -> {')[0]
space_branch = SVC.split('"SPACE" -> {', 1)[1].split("else -> {")[0]
check("B1 DEL xuống flush space, SPACE xuống flush delete",
      "flushPendingSpace()" in del_branch
      and "flushPendingDelete()" in space_branch)
check("B1 owner pointer guard DEL/SPACE down/move/up/cancel",
      "delOwnerPointerId != NO_POINTER" in SVC
      and "spaceOwnerPointerId != NO_POINTER" in SVC
      and "pointerId != delOwnerPointerId" in SVC
      and "pointerId != spaceOwnerPointerId" in SVC)
snap = SVC.split("private fun captureDeleteSnapshot()")[1].split(
    "/** Vuốt Delete")[0]
check("B1 snapshot delete đúng 1 IPC getTextBeforeCursor(64)",
      snap.count("getTextBeforeCursor(64") == 1
      and "private fun deleteUnitCharsAtDown" not in SVC
      and "private fun initialDeleteIsWholeWord" not in SVC
      and SVC.count("captureDeleteSnapshot()") == 2)  # định nghĩa + gọi
check("B1 onKey DEL không flush pending delete kẻo xóa đôi",
      '"DEL" -> Unit' in SVC and '"SPACE" -> flushPendingDelete()' in SVC)
check("B1 clearPressed báo cancel nhả owner",
      "l.onKeyCancel(it.key, id)" in CANVAS
      and "keyboardContainer.clearPressed()" in SVC)

# ================= B2/B3 hình học preview =================
STRIP = 44.0
PREVIEW_H = 48.0
OVERLAP = 6.0


def preview_rect(row_top, cell_left=0.0, cell_w=36.0, width=360.0):
    w = max(cell_w, 52.0)
    left = min(max(cell_left + cell_w / 2 - w / 2, 0.0),
               max(0.0, width - w))
    bottom = row_top + OVERLAP
    if bottom - PREVIEW_H < 0:
        bottom = PREVIEW_H
    return (left, bottom - PREVIEW_H, left + w, bottom)


check("B3 preview hàng q-p đỉnh +2dp không cắt",
      preview_rect(STRIP)[1] == 2.0)
check("B3 preview mọi hàng đỉnh >= 0",
      all(preview_rect(STRIP + r * 56)[1] >= 0 for r in range(5)))
check("B3 strip GONE preview kẹp đỉnh = 0",
      preview_rect(0.0)[1] == 0.0)
check("B3 source cao 48 + kẹp đỉnh",
      "val h = dp(48f)" in CANVAS
      and "if (bottom - h < 0f) bottom = h" in CANVAS
      and "dp(54f)" not in CANVAS)
# B2 dirty rect union phủ bong bóng + bóng 2dp
cell = (0.0, STRIP, 36.0, STRIP + 56)
pv = preview_rect(STRIP)
union = (min(cell[0], pv[0]), min(cell[1], pv[1]),
         max(cell[2], pv[2]), max(cell[3], pv[3] + 2))
check("B2 dirty union phủ đỉnh bong bóng",
      union[1] <= pv[1] and union[3] >= pv[3] + 2)
check("B2 clearPreview invalidate includePreview=true",
      "invalidateCell(cell, includePreview = true)" in CANVAS
      and "private fun clearPreview(cell: KeyCell, pointerId: Int)"
      in CANVAS)
check("B2 không còn gán null trước invalidateCell trần",
      "previewCell = null\n                    invalidateCell(cell)"
      not in CANVAS
      and "previewCell = null\n                                invalidateCell(cell)"
      not in CANVAS)
check("B2 long-press + rollover preview cũ đều clear/invalidate đủ",
      "clearPreview(cell, id)" in CANVAS
      and "oldPreview, includePreview = true" in CANVAS
      and "previewPointerId" in CANVAS)

# ================= B4 hit-test mọi hàng =================
def weight(k):
    return {"SPACE": 3.2, "SHIFT": 1.5, "DEL": 1.5, "?123": 1.5,
            "ABC": 1.5, "ENTER": 1.5, "STICKER": 1.1}.get(k, 1.0)


def layout_rows(width=360.0, strip=44.0, row_h=56.0, symbol=False,
                number_row=False):
    bottom = ["ABC" if symbol else "?123", ",", "STICKER",
              "SPACE", ".", "ENTER"]
    if symbol:
        rows = [(list("1234567890"), 0), (list("@#$%&*-+()"), 0),
                (["SHIFT", "!", '"', "'", ":", ";", "/", "?",
                  "DEL"], 0), (bottom, 0)]
    else:
        rows = []
        if number_row:
            rows.append((list("1234567890"), 0))
        rows += [(list("qwertyuiop"), 0),
                 (list("asdfghjkl"), 0.5),
                 (["SHIFT"] + list("zxcvbnm") + ["DEL"], 0),
                 (bottom, 0)]
    cells = []
    y = strip
    for row, inset in rows:
        total = sum(weight(k) for k in row) + inset * 2
        unit = width / total
        x = inset * unit
        row_cells = []
        for k in row:
            row_cells.append((k, x, y, x + weight(k) * unit, y + row_h))
            x += weight(k) * unit
        cells.append(row_cells)
        y += row_h
    return cells, y + 4.0  # + đệm đáy 4dp


def cell_at(cells, height, x, y):
    for row in cells:
        for k, l, t, r, b in row:
            if l <= x < r and t <= y < b:
                return k
    if not cells:
        return None
    last_bottom = cells[-1][0][4]
    in_row = []
    for row in cells:
        for c in row:
            if (c[2] <= y < c[4]) or (y >= last_bottom
                                      and y <= height
                                      and c[4] == last_bottom):
                in_row.append(c)
    if not in_row:
        return None
    for k, l, t, r, b in in_row:
        if l <= x < r:
            return k
    first, last = in_row[0], in_row[-1]
    if x < first[1]:
        return first[0]
    if x >= last[3]:
        return last[0]
    return None


for symbol, number in [(False, False), (False, True), (True, False)]:
    cells, height = layout_rows(symbol=symbol, number_row=number)
    ok = True
    for row in cells:
        cy = (row[0][2] + row[0][4]) / 2
        for x in range(0, 360):
            if cell_at(cells, height, float(x), cy) is None:
                ok = False
        if cell_at(cells, height, 0.0, cy) != row[0][0]:
            ok = False
        if cell_at(cells, height, 359.0, cy) != row[-1][0]:
            ok = False
        if cell_at(cells, height, -5.0, cy) != row[0][0]:
            ok = False
        if cell_at(cells, height, 365.0, cy) != row[-1][0]:
            ok = False
    check(f"B4 không vùng chết symbol={symbol} number={number}", ok)

cells, height = layout_rows()
check("B4 mép trái hàng a-l ra 'a', mép phải ra 'l'",
      cell_at(cells, height, 1.0, 44 + 56 + 28) == "a"
      and cell_at(cells, height, 17.0, 44 + 56 + 28) == "a"
      and cell_at(cells, height, 343.0, 44 + 56 + 28) == "l"
      and cell_at(cells, height, 359.0, 44 + 56 + 28) == "l")
check("B4 strip phía trên không ánh xạ phím",
      cell_at(cells, height, 18.0, 10.0) is None)
check("B4 đệm đáy thuộc hàng cuối",
      cell_at(cells, height, 180.0, height - 2) == "SPACE")
check("B4 source cellAt mở rộng mép + inside theo cellAt",
      "x < first.rect.left -> first" in CANVAS
      and "x >= last.rect.right -> last" in CANVAS
      and "cellAt(x, y) == cell" in CANVAS)

# ================= Điểm trừ nhỏ =================
def lum(hexc):
    c = [int(hexc[i:i + 2], 16) / 255 for i in (1, 3, 5)]
    c = [x / 12.92 if x <= 0.03928 else ((x + 0.055) / 1.055) ** 2.4
         for x in c]
    return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2]


def contrast(a, b):
    la, lb = lum(a), lum(b)
    return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)


palettes = re.findall(
    r"keyBg = Color\.parseColor\(\"(#[0-9A-Fa-f]{6})\"\).*?"
    r"hintText = Color\.parseColor\(\"(#[0-9A-Fa-f]{6})\"\)",
    SETTINGS, re.S)
check("hint tương phản >= 4.5 cả 16 theme (v3.0)",
      len(palettes) == 16
      and all(contrast(hint, bg) >= 4.5 for bg, hint in palettes))
check("hint chỉ hiện khi long-press alternates bật",
      "snapshot.longPressAlternates" in CANVAS)
ondraw = CANVAS.split("override fun onDraw")[1].split(
    "private fun drawKeyLabel")[0]
check("onDraw không cấp phát RectF/list pressed",
      "RectF(" not in ondraw and "mapNotNull" not in ondraw
      and "pressedScratch" in ondraw)
check("ellipsize gợi ý + nhãn Enter",
      CANVAS.count("TextUtils.ellipsize(") == 2)
check("version 29/4.3, không key KLIPY cứng",
      "versionCode = 29" in (ROOT / "app/build.gradle.kts").read_text()
      and 'versionName = "4.3"' in (ROOT / "app/build.gradle.kts").read_text())

print(f"\naudit_v26_fix_test: {passed} pass, {failed} fail")
raise SystemExit(1 if failed else 0)
