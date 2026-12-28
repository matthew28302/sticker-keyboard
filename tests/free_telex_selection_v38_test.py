# -*- coding: utf-8 -*-
"""
Test v3.8: Telex thả dấu tự do không vướng + bôi đen ấn xóa.

User gửi 2 video 22:21 18/12/2026: gõ "dodori" ra nguyên
"dodori" thay vì "đổi"; bôi đen chữ ấn phím xóa không xóa vùng
chọn. User chốt thêm: không cần autocorrect/tự sửa lỗi, chỉ gõ
thả dấu tự do không vướng, gõ sao ra vậy ngoài dấu.

Chạy: python3 tests/free_telex_selection_v38_test.py
"""
import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "tests"))
from telex_test import (  # noqa: E402
    KeyboardSim, backspace, compose, is_literal_token, remove_tone,
)

passed = failed = 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name)


def typed(raw):
    kb = KeyboardSim()
    kb.type(raw)
    return kb.display()


# v6.2 suite cleanup: oracle tha marker sau coda/duoi luot
# (cana/casna/danad...) da superseded, ky vong duoi day la
# oracle hien hanh; dodori va ho con lai van khoa nguyen.
# ===== 1. dodori và họ đ đặt xen/sau mọi vị trí =====
for raw, want in [
    ("dodori", "đổi"), ("Dodori", "Đổi"), ("DODORI", "ĐỔI"),
    ("doidr", "đỏi"), ("dorid", "đỏi"), ("dodir", "đỏi"),
    ("dodri", "đỏi"), ("dordio", "đổi"), ("duowcdj", "được"),
    ("dad", "đa"), ("did", "đi"), ("dodo", "đô"), ("dada", "đâ"),
    ("doid", "đoi"), ("dooid", "đôi"), ("dosd", "đó"),
    ("dand", "đan"), ("danad", "danad"), ("doiid", "doiid"),
    # d thứ ba hủy đ ở mọi vị trí (đường thoát literal)
    ("dodod", "dodod"), ("dddos", "ddos"), ("ddd", "dd"),
]:
    check(f"đ tự do {raw}->{want}", compose(raw) == want)
    check(f"đ tự do gõ thật {raw}->{want}", typed(raw) == want)

# Gõ từng phím dodori: không bước nào hiện nguyên văn thô vỡ dấu
kb = KeyboardSim()
steps = [kb.press(ch) for ch in "dodori"]
check("dodori từng bước", steps == ["d", "do", "đo", "đô", "đổ", "đổi"])

# ===== 2. Mũ a/e/o đặt sau phụ âm cuối / sau đuôi lướt =====
for raw, want in [
    ("cana", "cana"), ("tene", "tene"), ("cono", "cono"),
    ("casna", "casna"), ("cansa", "cansa"), ("canas", "canas"),
    ("cosno", "cosno"), ("conso", "conso"), ("cacha", "cacha"),
    ("canha", "canha"), ("canga", "canga"), ("canag", "canag"),
    ("canags", "canags"), ("giana", "giana"),
    ("caia", "caia"), ("caua", "câu"), ("caya", "cây"),
    ("caoa", "caoa"), ("coio", "côi"), ("ceue", "ceue"),
    ("ceoe", "ceoe"), ("casia", "casia"), ("caias", "caias"),
    # w móc sau phụ âm cuối/đuôi lướt (đã có, khóa hồi quy)
    ("canw", "căn"), ("cansw", "cắn"), ("coiw", "cơi"),
    ("vuonwf", "vườn"),
]:
    check(f"mũ/móc tự do {raw}->{want}", compose(raw) == want)
    check(f"mũ/móc tự do gõ thật {raw}->{want}", typed(raw) == want)

# ===== 3. Không autocorrect: chữ lạ giữ nguyên, không nuốt chữ =====
for raw in [
    "manage", "casual", "energy", "papaya", "chotot", "resume",
    "refuse", "lexus", "server",
    "case", "cafe", "info", "banana", "canada",
    "tenet", "dodge", "google", "book",
]:
    check(f"không autocorrect {raw} nguyên văn", compose(raw) == raw)

# Chỉ tiếng Việt + đường thoát đúp phím giữ nguyên (v3.4)
for raw, want in [
    ("lux", "lũ"), ("ddos", "đó"), ("test", "tét"),
    ("hass", "has"), ("tesst", "test"), ("luxx", "lux"),
    ("beeef", "beeef"), ("dowwn", "dowwn"), ("casaa", "casa"),
    ("cheese", "chế"), ("class", "clas"), ("coffee", "cofee"),
    ("access", "acces"), ("chusii", "chúii"), ("gafan", "gần"),
]:
    check(f"chỉ Việt/thoát {raw}->{want}", compose(raw) == want)

# z gỡ dấu trên dạng thả tự do
check("z dodori -> đôi", typed("dodori") == "đổi"
      and (lambda kb: (kb.type("dodori"), kb.press("z"))[1])(
          KeyboardSim()) == "đôi")
check("remove_tone dodori", remove_tone("dodori") == "dodoi")
check("remove_tone casna None v6.2", remove_tone("casna") is None)
check("không literal casa v4.3", not is_literal_token("casa"))
check("literal case", is_literal_token("case"))
check("không literal dodori", not is_literal_token("dodori"))

# ===== 4. Backspace xóa đúng 1 ký tự hiển thị, dạng tự do =====
for raw, want_display in [
    ("dodori", "đổ"), ("dodor", "đô"), ("casna", "cán"),
    ("casia", "cái"), ("cana", "can"), ("cono", "con"),
    ("caia", "cai"), ("duowcdj", "đươc"),
]:
    got = backspace(raw)
    check(f"backspace {raw}->{want_display}",
          (compose(got) if got else "") == want_display)
# Xóa dần dodori tới hết: đổi -> đổ -> đ -> rỗng
cur, seq = "dodori", []
while cur:
    cur = backspace(cur)
    seq.append(compose(cur) if cur else "")
check("backspace dodori dần", seq == ["đổ", "đô", "đo", "do", "d", ""])

# ===== 5. Bôi đen ấn xóa: mô phỏng editor + assert source Service =====
# Mô hình đúng ngữ nghĩa đã sửa: có vùng chọn thì xóa đúng vùng
# chọn (kể cả composing dở), vùng chọn rỗng thì xóa 1 ký tự
# trước con trỏ, giữ lặp xóa tiếp từng ký tự sau vùng chọn.
class Editor:
    def __init__(self, text, sel_start, sel_end, composing=""):
        self.text = text
        self.sel = (sel_start, sel_end)
        self.composing = composing

    def backspace(self):
        start, end = self.sel
        if end > start:  # deleteSelectedText: commitText("")
            self.text = self.text[:start] + self.text[end:]
            self.sel = (start, start)
            self.composing = ""
            return end - start
        if start > 0:
            self.text = self.text[:start - 1] + self.text[start:]
            self.sel = (start - 1, start - 1)
            return 1
        return 0


ed = Editor("lẽ ra phải là đổi, chứ k phải dodori", 0, 36)
ed.backspace()
check("bôi đen tất cả + xóa -> rỗng", ed.text == "" and ed.sel == (0, 0))
ed = Editor("xin chào bạn", 4, 8)
ed.backspace()
check("bôi đen giữa + xóa đúng vùng", ed.text == "xin  bạn")
ed = Editor("đổi", 0, 3, composing="dodori")
ed.backspace()
check("composing dở + bôi đen + xóa", ed.text == "" and not ed.composing)
ed = Editor("abc", 3, 3)
ed.backspace()
check("vùng chọn rỗng xóa 1 ký tự", ed.text == "ab")
ed = Editor("abcdef", 2, 4)
for _ in range(3):  # giữ xóa lặp: vùng chọn rồi từng ký tự
    ed.backspace()
check("giữ xóa lặp sau vùng chọn", ed.text == "ef")
ed = Editor("abc", 0, 0)
check("đầu văn bản xóa không ăn gì", ed.backspace() == 0 and ed.text == "abc")

SVC = (ROOT / "app/src/main/java/com/meowlish/stickerkeyboard/"
       "StickerKeyboardService.kt").read_text()
check("Service hỏi getSelectedText", "ic.getSelectedText(0)" in SVC)
check("Service xóa vùng chọn bằng commitText rỗng",
      'ic.commitText("", 1)' in SVC)
check("Service fallback KEYCODE_DEL khi commit bị từ chối",
      "KEYCODE_DEL" in SVC)
check("Service theo dõi vùng chọn onUpdateSelection",
      "editorSelStart = newSelStart" in SVC
      and "editorSelEnd = newSelEnd" in SVC)
# onBackspace: nhánh vùng chọn đứng trước nhánh composing
_bs = SVC[SVC.index("private fun onBackspace()"):]
check("onBackspace xóa vùng chọn trước composing",
      _bs.index("deleteSelectedText(ic)")
      < _bs.index("if (composing.isNotEmpty())"))
_dw = SVC[SVC.index("private fun deleteWord()"):]
check("deleteWord xóa vùng chọn trước composing",
      _dw.index("deleteSelectedText(ic)")
      < _dw.index("if (composing.isNotEmpty())"))
_snap = SVC[SVC.index("private fun captureDeleteSnapshot()"):]
check("snapshot cử chỉ xóa nhận vùng chọn",
      "selectedTextLength(it)" in _snap[:2000]
      and "delInitialWasWholeWord = true" in _snap[:2000])
check("composing dở chốt giữ chữ trước khi xóa vùng chọn",
      "ic.finishComposingText()" in SVC[
          SVC.index("private fun deleteSelectedText"):][:1200])

# ===== 6. Version / update.json / manifest / STATUS =====
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
check("version 48/6.2", "versionCode = 48" in GRADLE
      and 'versionName = "6.2"' in GRADLE)
UPDATE = json.loads((ROOT / "update.json").read_text())
check("update.json giữ v4.2 đầy đủ SHA, không SHA rỗng v4.3",
      0 < UPDATE["versionCode"] <= 48 and UPDATE["versionName"] in UPDATE["apkUrl"]
      and len(UPDATE["sha256"]) == 64 and UPDATE["sizeBytes"] > 0)
MANIFEST_PY = (ROOT / "make_manifest_v38.py").read_text()
check("manifest v3.8 loại update.json, không workflow",
      '"update.json" in FILES' in MANIFEST_PY
      and '"update.json",' not in MANIFEST_PY
      and ".github/" in MANIFEST_PY)
STATUS = (ROOT / "STATUS.md").read_text()
check("STATUS có mục v3.8 dodori + bôi đen + không autocorrect",
      "v3.8" in STATUS and "dodori" in STATUS
      and "bôi đen" in STATUS and "autocorrect" in STATUS)

print(f"\nfree_telex_selection_v38_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
