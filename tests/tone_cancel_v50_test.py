# -*- coding: utf-8 -*-
"""
v5.0: video may that user go a f f u c k thay
a->a huyen->af->affu->affuc->afuck roi giu DEL xoa het.
User bac logic hien chu doi trung gian roi nha o phim
cuoi. Nguyen nhan goc: replay khong trang thai + guard
chu doi coi ff+nguyen am la office/mission nen hoi phim
huy thanh chu, chi duoi ck moi chung minh nguoc lai.
Phan xoa het trong video la giu DEL (chi bao cham tren
phim DEL 5,7-6,6s), khong phai space/commit tu xoa;
van audit editor layer (rewrite-mode xoa khong kiem
chung, echo hon hop hoc sai region start).

Co che: dup phim dau ke nhau la phim chuc nang nho
trong phien (toneCancelFunction + ToneCancelSession
phim/vi tri/proven o Service, buffer tho mang cap dup
nen restart/readopt/undo khong lech). Mo ho hien chu
don (afu/afuc, ofi/ofic, misi/misio), duoi chung minh
chinh ta chu doi that moi hien doi mot lan o phim khep
duoi (office/mission/coffee), duoi cuoi tu Anh chua
chung minh (traffic/giraffe/lessen/luffy/passes) chot
composeForCommit. Danh doi ghi STATUS.md v5.0.

Vong 2 (tester doc lap KHONG DAT): tien to tch/dge va
rr+y truoc ck van chung minh chu doi trung gian roi bi
xoa o phim khep (affatch afat->affatc->afatch, affedge
afe->affed->affedg->afedge, assutch/affudge tuong tu,
arryck arry->aryc->aryck; quet ma tran 540 chuoi kiem
moi phim trung gian: 221/540 co chu doi trung gian bi
xoa o phim cuoi, tch 108 + dge 108 + ck 5 ho rryck, chi
s/f/r, x/j sach, ket qua cuoi+space dung). Nguyen nhan:
ma tran vong 1 chi kiem compose() cuoi + tien to truoc
digraph, khong kiem phim ben trong tch/dge; proof kich
hoat o tien to tch/dge (atc/ad/adg/utc/udg) va rr+y+c.
Sua rule tong quat: tien to cua duoi khoa literal
nguyen am+ck/tch/dge (nguyen am+t/d, nguyen am+tc/dg,
y sau rr) khong chung minh chu doi luc go; asset/
carry/passed/buffet trung hinh dang hien aset/cary/
pased/bufet composing, space chot doi, go tiep duoi
khac thi chung minh (assets/carrying). Ma tran 540 nay
kiem TUNG PHIM moi tien to ca Python lan harness
Kotlin.

Chay: python3 tests/tone_cancel_v50_test.py
"""
import json
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from telex_test import (  # noqa: E402
    KeyboardSim, collapse_literal_tail, compose,
    compose_for_commit, readopt_buffer, tone_cancel_sessions)

ROOT = pathlib.Path(__file__).resolve().parent.parent
passed = failed = 0


def check(name, cond, extra=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        if failed <= 40:
            print("FAIL:", name, extra)


def typed(seq):
    sim = KeyboardSim()
    return [sim.press(ch) for ch in seq]


def typed_space(seq):
    sim = KeyboardSim()
    sim.type(seq)
    sim.space()
    return sim.display()


# 1. Duong video tung phim, moi dau, w/dd.
for seq, wants in [
    ("affuck", ["a", "à", "af", "afu", "afuc", "afuck"]),
    ("assuck", ["a", "á", "as", "asu", "asuc", "asuck"]),
    ("arruck", ["a", "ả", "ar", "aru", "aruc", "aruck"]),
    ("axxuck", ["a", "ã", "ax", "axu", "axuc", "axuck"]),
    ("ajjuck", ["a", "ạ", "aj", "aju", "ajuc", "ajuck"]),
    ("affeck", ["a", "à", "af", "afe", "afec", "afeck"]),
    # Vong 2 tester: tien to tch/dge + rr+y truoc ck sach
    # tung phim, khong hien doi roi xoa o phim khep.
    ("affatch",
     ["a", "à", "af", "afa", "afat", "afatc", "afatch"]),
    ("affedge",
     ["a", "à", "af", "afe", "afed", "afedg", "afedge"]),
    ("assutch",
     ["a", "á", "as", "asu", "asut", "asutc", "asutch"]),
    ("affudge",
     ["a", "à", "af", "afu", "afud", "afudg", "afudge"]),
    ("arryck", ["a", "ả", "ar", "ary", "aryc", "aryck"]),
]:
    check(f"tung phim {seq}", typed(seq) == wants,
          f"got {typed(seq)}")
    check(f"space {seq}", typed_space(seq) == wants[-1] + " ",
          f"got {typed_space(seq)!r}")
for raw, want in [("awwake", "awake"),
                  ("dowwnload", "download"),
                  ("dddog", "ddog")]:
    check(f"huy w/dd {raw}", typed_space(raw) == want + " ",
          f"got {typed_space(raw)!r}")

# 2. Audit chu doi that tung phim + space.
for seq, wants in [
    ("office", ["o", "ò", "of", "ofi", "ofic", "office"]),
    ("mission",
     ["m", "mi", "mí", "mis", "misi", "misio", "mission"]),
    ("coffee", ["c", "co", "cò", "cof", "cofe", "coffee"]),
    ("effect", ["e", "è", "ef", "efe", "efec", "effect"]),
    # Vong sua 2: duoi er/or/ix (nguyen am+phim dau) la
    # tien to huy dau lan hai, composing don, space chot doi
    # nhu traffic/lessen.
    ("buffer", ["b", "bu", "bù", "buf", "bufe", "bufer"]),
    ("mirror", ["m", "mi", "mỉ", "mir", "miro", "miror"]),
    ("error", ["e", "ẻ", "er", "ero", "eror"]),
    ("offer", ["o", "ò", "of", "ofe", "ofer"]),
    ("muffin", ["m", "mu", "mù", "muf", "mufi", "muffin"]),
    # Vong 2: asset nguyen am+t tien to tch, composing
    # aset, space chot asset (kiem o vong commit duoi).
    ("asset", ["a", "á", "as", "ase", "aset"]),
    ("carry", ["c", "ca", "cả", "car", "cary"]),
    ("passed", ["p", "pa", "pá", "pas", "pase", "pased"]),
    ("buffet", ["b", "bu", "bù", "buf", "bufe", "bufet"]),
    ("affair", ["a", "à", "af", "afa", "afai", "affair"]),
    ("affix", ["a", "à", "af", "afi", "afix"]),
    ("suffuse",
     ["s", "su", "sù", "suf", "sufu", "sufus", "suffuse"]),
    ("issue", ["i", "í", "is", "isu", "issue"]),
    ("missing",
     ["m", "mi", "mí", "mis", "misi", "misin", "missing"]),
    ("correct",
     ["c", "co", "cỏ", "cor", "core", "corec", "correct"]),
    ("assign", ["a", "á", "as", "assi", "assig", "assign"]),
    ("hassle", ["h", "ha", "há", "has", "hasl", "hassle"]),
]:
    check(f"chu doi {seq}", typed(seq) == wants,
          f"got {typed(seq)}")
    check(f"chu doi space {seq}",
          typed_space(seq) == seq + " ",
          f"got {typed_space(seq)!r}")
# Go tiep duoi khac tch/dge/ck thi chung minh doi o phim do.
for seq, wants in [
    ("assets", ["a", "á", "as", "ase", "aset", "assets"]),
    ("carrying",
     ["c", "ca", "cả", "car", "cary", "caryi", "carryin",
      "carrying"]),
    ("cassat", ["c", "ca", "cá", "cas", "casa", "casat"]),
]:
    check(f"chung minh tiep {seq}", typed(seq) == wants,
          f"got {typed(seq)}")
    check(f"chung minh tiep space {seq}",
          typed_space(seq)
          == ("casat" if seq == "cassat" else seq) + " ",
          f"got {typed_space(seq)!r}")
# Duoi cuoi tu chot commit.
for seq, composing in [("traffic", "trafic"),
                       ("giraffe", "giafe"),
                       ("lessen", "lesen"),
                       ("luffy", "lufy"),
                       ("passes", "pases"),
                       ("possess", "poses")]:
    check(f"composing {seq}", compose(seq) == composing,
          f"got {compose(seq)}")
    check(f"commit {seq}",
          compose_for_commit(seq) == seq
          and typed_space(seq) == seq + " ",
          f"got {typed_space(seq)!r}")

# 3. Cot loi giu nguyen.
for raw, want in [
    ("push", "push"), ("pussh", "push"), ("task", "task"),
    ("tassk", "task"), ("music", "music"),
    ("casino", "casino"), ("choxo", "choxo")  # v7.12 VMV literal,
    ("hoawjc", "hoặc"), ("dodori", "đổi"), ("lux", "lũ"),
    ("forward", "forward"), ("fortress", "fortress"),
    ("offfice", "office"), ("misssion", "mission"),
    ("cofffee", "coffee"),
]:
    check(f"cot loi {raw}", typed_space(raw) == want + " ",
          f"got {typed_space(raw)!r}")

# 4. Xoa-go lai nhieu do sau, phien huy dau.
def delete_retype(seq, delete_count, retype):
    sim = KeyboardSim()
    sim.type(seq)
    for _ in range(delete_count):
        sim.backspace_key()
    return [sim.press(ch) for ch in retype]


for seq, dels, retype, wants in [
    ("affuck", 3, "uck", ["afu", "afuc", "afuck"]),
    ("affuck", 3, "fuck", ["af", "afu", "afuc", "afuck"]),
    ("affuck", 1, "k", ["afuck"]),
    ("office", 4, "ice", ["ofi", "ofic", "ofice"]),
    ("office", 4, "fice", ["of", "ofi", "ofic", "office"]),
    ("office", 1, "e", ["office"]),
    ("mission", 4, "sion",
     ["mis", "misi", "misio", "mission"]),
    ("coffee", 3, "fee", ["cof", "cofe", "coffee"]),
    ("pussh", 1, "h", ["push"]),
]:
    got = delete_retype(seq, dels, retype)
    check(f"xoa-go lai {seq}-{dels}+{retype}", got == wants,
          f"got {got}")
# Quan sat phu tester vong 2 (danh doi, ghi STATUS):
# traffic xoa 3 ve tra go lai fic ra trafic, space giu
# trafic; luffy xoa 2 ve lu go lai fy ra luy co dau. Ca
# hai deu xoa QUA vi tri huy dau (cap ff hien thi mot chu
# f bi xoa cung luc) nen phien huy dau bi xoa theo thiet
# ke: go lai f la phim dau/phu am thuong, khong con bang
# chung chu doi de chot. Muon doi phai go lai dup phim
# (tra + ffic, lu + ffy) hoac xoa it hon giu phien (office
# xoa ve of go ice = ofice la mat thoat literal cung co
# che). Giu phien sau khi xoa qua chu huy se pha duong
# xoa chu huy roi bam lai phim dau de an dau lai.
for seq, dels, retype, wants, space_want in [
    ("traffic", 3, "fic", ["trà", "trài", "trafic"],
     "trafic "),
    ("luffy", 2, "fy", ["lù", "luỳ"], "luỳ "),
    ("traffic", 3, "ffic",
     ["trà", "traf", "trafi", "trafic"], "traffic "),
    ("luffy", 2, "ffy", ["lù", "luf", "lufy"], "luffy "),
    # Xoa it hon giu phien: go lai duoi la thoat literal
    # chu don ca o space (aset/cary/lufy), khong lat dau
    # Viet (cay/luy) o phim chot.
    ("asset", 1, "t", ["aset"], "aset "),
    ("carry", 1, "y", ["cary"], "cary "),
    ("luffy", 1, "y", ["lufy"], "lufy "),
]:
    sim = KeyboardSim()
    sim.type(seq)
    for _ in range(dels):
        sim.backspace_key()
    got = [sim.press(ch) for ch in retype]
    check(f"quan sat xoa-go lai {seq}-{dels}+{retype}",
          got == wants, f"got {got}")
    sim.space()
    check(f"quan sat space {seq}-{dels}+{retype}",
          sim.display() == space_want,
          f"got {sim.display()!r}")
# Xoa het tung ky tu hien thi.
for seq, wants in [
    ("affuck", ["afuc", "afu", "af", "a", ""]),
    ("office", ["offic", "offi", "off", "of", "o", ""]),
    ("mission",
     ["missio", "missi", "miss", "mis", "mi", "m", ""]),
    ("pussh", ["pus", "pu", "p", ""]),
]:
    sim = KeyboardSim()
    sim.type(seq)
    got = [sim.backspace_key() for _ in wants]
    check(f"xoa het {seq}", got == wants, f"got {got}")

# 4b. Ma tran tong quat moi dau/nguyen am/onset gi-qu/hau to.
# Vong 2: kiem TUNG PHIM moi tien to cua 540 chuoi (vong 1
# chi kiem compose cuoi + tien to truoc digraph nen lot
# 221/540 hien doi trung gian bi xoa o phim khep tch/dge/
# ck). Ky vong tung phim: nguyen am -> nguyen am co dau ->
# chu don huy dau -> chu don + nguyen am duoi -> noi tung
# ky tu digraph, khong phim nao hien chu doi.
TONED = {
    "a": "áàảãạ", "e": "éèẻẽẹ", "i": "íìỉĩị",
    "o": "óòỏõọ", "u": "úùủũụ", "y": "ýỳỷỹỵ",
}
matrix = 0
matrix_prefixes = 0
for pre in "aeiouy":
    for tone in "sfrxj":
        for tail in "aeiouy":
            for dig in ("ck", "tch", "dge"):
                seq = f"{pre}{tone}{tone}{tail}{dig}"
                want = f"{pre}{tone}{tail}{dig}"
                wants = [pre,
                         TONED[pre]["sfrxj".index(tone)],
                         f"{pre}{tone}",
                         f"{pre}{tone}{tail}"] + [
                    f"{pre}{tone}{tail}{dig[:k]}"
                    for k in range(1, len(dig) + 1)]
                matrix += 1
                matrix_prefixes += len(wants)
                check(f"ma tran tung phim {seq}",
                      typed(seq) == wants,
                      f"got {typed(seq)} want {wants}")
                for k, prefix_want in enumerate(wants, 1):
                    check(f"ma tran tien to {seq[:k]}",
                          compose(seq[:k]) == prefix_want,
                          f"got {compose(seq[:k])!r} "
                          f"want {prefix_want!r}")
                check(f"ma tran space {seq}",
                      typed_space(seq) == want + " ",
                      f"got {typed_space(seq)!r}")
print(f"ma tran huy dau + ck/tch/dge: {matrix} chuoi, "
      f"{matrix_prefixes} tien to tung phim")
onset_matrix = 0
for onset in ("", "b", "c", "ch", "m", "t", "th", "ng",
              "nh", "ph", "tr", "gi", "qu"):
    for tone in "sfrxj":
        for dig in ("ck", "tch", "dge"):
            for suf in ("", "ing", "ed", "er", "s"):
                seq = f"{onset}a{tone}{tone}u{dig}{suf}"
                want = f"{onset}a{tone}u{dig}{suf}"
                onset_matrix += 1
                check(f"onset {seq}", compose(seq) == want,
                      f"got {compose(seq)!r}")
print(f"ma tran onset/hau to: {onset_matrix} ca")
for word, key in [("office", "s"), ("mission", "s"),
                  ("coffee", "s"), ("hassle", "s"),
                  ("afuck", "s"), ("afuck", "f")]:
    check(f"readopt {word}+{key} null",
          readopt_buffer(word, key) is None,
          f"got {readopt_buffer(word, key)!r}")
check("readopt gi+f an dau",
      readopt_buffer("gi", "f") is not None)

# 5. Editor sim: space/commit giu chu, go tiep tu sau,
# readopt sau xoa space, restart cung o (session giu),
# doi o (commit + clear session).
sim = KeyboardSim()
sim.type("affuck")
sim.space()
check("afuck + space nguyen ven", sim.display() == "afuck ",
      f"got {sim.display()!r}")
sim.type("office")
sim.space()
check("go tiep tu sau khong mat tu truoc",
      sim.display() == "afuck office ",
      f"got {sim.display()!r}")
sim = KeyboardSim()
sim.type("afuck")
sim.space()
sim.backspace_key()  # xoa space, con tro cuoi afuck
check("xoa space giu afuck", sim.display() == "afuck",
      f"got {sim.display()!r}")
sim.press("f")  # readopt + huy? afuck+f khong mat chu
check("readopt khong mat chu",
      sim.display().startswith("afuck"),
      f"got {sim.display()!r}")
# Restart cung o: buffer + session giu nguyen (sim khong
# reset), xoa-go lai van sach.
sim = KeyboardSim()
sim.type("affuck")
session = (sim.cancel_key, sim.cancel_index)
check("session huy dau", session[0] == "f" and session[1] == 1,
      f"got {session}")
for _ in range(3):
    sim.backspace_key()
check("restart cung o xoa ve af", sim.display() == "af",
      f"got {sim.display()!r}")
check("restart go lai uck",
      [sim.press(c) for c in "uck"]
      == ["afu", "afuc", "afuck"])
# Doi o: commit token, session clear, token moi sach.
sim.space()
check("doi o clear session", sim.cancel_key == "",
      f"got {sim.cancel_key!r}")
sim.type("affuck")
check("token moi sau doi o", sim.display() == "afuck afuck",
      f"got {sim.display()!r}")

# 5b. Vong sua 2: 5 loi tester doc lap.
# Loi 1: xoa lui ve diem huy roi chot luon khong lat dau,
# moi duong chot space/Enter/dau cau/so/finish.
def delete_then(seq, deletes, action, extra=""):
    sim = KeyboardSim()
    sim.type(seq)
    for _ in range(deletes):
        sim.backspace_key()
    if extra:
        sim.type(extra)
    if action == "space":
        return sim.space()
    if action == "enter":
        return sim.enter_committext()
    if action == "punct":
        return sim.punct(".")
    if action == "digit":
        return sim.press("1")
    if action == "finish":
        return sim.finish()
    raise ValueError(action)


for seq, deletes, extra, want in [
        ("affuck", 3, "", "af"),
        ("affuck", 3, "u", "afu"),
        ("office", 4, "", "of"),
        ("mission", 4, "", "mis"),
        ("coffee", 3, "", "cof"),
        ("pussh", 1, "", "pus")]:
    for action, suffix in [("space", " "), ("enter", "\n"),
                           ("punct", "."), ("digit", "1"),
                           ("finish", "")]:
        got = delete_then(seq, deletes, action, extra)
        check(f"loi1 {seq} xoa{deletes}{extra} {action}",
              got == want + suffix, f"got {got!r}")

# Loi 2: finish chot chu doi duoi chua chung minh.
for seq in ("traffic", "giraffe", "lessen", "luffy",
            "passes", "possess", "buffer", "affix", "error"):
    sim = KeyboardSim()
    sim.type(seq)
    check(f"loi2 finish {seq}", sim.finish() == seq,
          f"got {sim.display()!r}")

# Loi 3: hai lan huy dau trong mot tu, tung phim chu don.
for seq, wants in [
        ("assaffuck",
         ["a", "á", "as", "assa", "assaf", "assaf", "assaffu",
          "assaffuc", "asafuck"]),
        ("assoff", ["a", "á", "as", "asso", "assof", "assof"]),
        ("affassuck",
         ["a", "à", "af", "affa", "affas", "affas", "affassu",
          "affassuc", "afasuck"])]:
    check(f"loi3 tung phim {seq}", typed(seq) == wants,
          f"got {typed(seq)}")
for seq, want in [
        ("assaffuck", "asafuck"), ("assoff", "asof"),
        ("affass", "afas"), ("affuckassuck", "afuckasuck"),
        ("officeassuck", "officeasuck"),
        ("assuckoffice", "asuckoffice"),
        ("assassin", "assassin"), ("assess", "assess"),
        ("possess", "possess"), ("mississippi", "mississippi"),
        ("effectiveness", "effectiveness"),
        ("assessment", "assessment"),
        ("affucklessen", "afucklessen")]:
    check(f"loi3 space {seq}",
          typed_space(seq) == want + " ",
          f"got {typed_space(seq)!r}")
check("loi3 composing assessment",
      compose("assessment") == "asesment",
      f"got {compose('assessment')}")
sim = KeyboardSim()
sim.type("assaffuck")
check("loi3 session hai entry",
      sim.cancel_sessions == [["s", 1, False], ["f", 3, False]],
      f"got {sim.cancel_sessions}")
check("loi3 engine sessions",
      tone_cancel_sessions("assaffuck")
      == [("s", 1, False), ("f", 3, False)],
      f"got {tone_cancel_sessions('assaffuck')}")
# Xoa lui qua site thu hai, phien truoc van khoa chot.
check("loi3 xoa ve asaf space",
      delete_then("assaffuck", 3, "space") == "asaf ")
check("loi3 xoa ve as space",
      delete_then("assaffuck", 5, "space") == "as ")
check("loi3 xoa officeassuck ve officea space",
      delete_then("officeassuck", 4, "space") == "officea ")
# Xoa ve tien to literal roi huy dau lai site thu hai.
sim = KeyboardSim()
sim.type("assaffuck")
for _ in range(4):
    sim.backspace_key()
check("loi3 xoa ve asa", sim.display() == "asa",
      f"got {sim.display()!r}")
check("loi3 go lai ffuck",
      [sim.press(c) for c in "ffuck"]
      == ["asaf", "asaf", "asafu", "asafuc", "asafuck"])

# Loi 5: token qua tran buffer 48, manh duoi collapse cap
# huy dung tung site, chu doi that giu/chot doi.
sim = KeyboardSim()
sim.type("affuck" * 10)
check("loi5 affuck x10 composing",
      sim.display() == "afuck" * 10,
      f"got {sim.display()!r}")
check("loi5 affuck x10 space",
      sim.space() == "afuck" * 10 + " ",
      f"got {sim.display()!r}")
for raw, want, want_commit in [
        ("affuckaffuck", "afuckafuck", "afuckafuck"),
        ("office", "office", "office"),
        ("traffic", "trafic", "traffic"),
        ("lessen", "lesen", "lessen"),
        ("affix", "afix", "affix"),
        ("pussh", "push", "push"),
        ("tions", "tions", "tions"),
        ("cafe", "cafe", "cafe")]:
    check(f"loi5 collapse {raw}",
          collapse_literal_tail(raw) == want
          and collapse_literal_tail(raw, for_commit=True)
          == want_commit,
          f"got {collapse_literal_tail(raw)!r}/"
          f"{collapse_literal_tail(raw, for_commit=True)!r}")

# Mirror ComposingEchoGuard v5.0.
def region_start_after(known, cand_start, cand_end,
                       composed_len, sel_start=-1, sel_end=-1):
    if cand_start < 0 or cand_end < cand_start:
        return known
    if sel_start < 0 or sel_end < 0:
        return known
    anchor = min(sel_start, sel_end)
    if anchor < cand_start or anchor > cand_end:
        return known
    if composed_len > 0 and cand_end - cand_start == composed_len:
        return cand_start
    return known


def should_finish(raw_len, composed_len, known, sel_start,
                  sel_end, cand_start, cand_end):
    if raw_len <= 0:
        return False
    if sel_start < 0 or sel_end < 0:
        return False
    start = region_start_after(known, cand_start, cand_end,
                               composed_len, sel_start, sel_end)
    if start < 0:
        return False
    anchor = min(sel_start, sel_end)
    sel_end_max = max(sel_start, sel_end)
    if (cand_start >= 0 and cand_end <= start
            and cand_start <= anchor <= cand_end):
        return False
    expected_end = (max(cand_end, start + composed_len)
                    if cand_start == start
                    else start + composed_len)
    if anchor < start or anchor > expected_end:
        return True
    if sel_end_max <= expected_end:
        return False
    if anchor == expected_end:
        return False
    if (cand_start == start
            and start <= cand_end < expected_end
            and anchor <= cand_end):
        return False
    return True


check("echo hon hop khong hoc sai region",
      region_start_after(10, 0, 5, 5, 15, 15) == 10)
check("echo cung vung hoc region",
      region_start_after(-1, 10, 15, 5, 15, 15) == 10)
check("composing co 6->5 echo khong chot",
      not should_finish(6, 5, 10, 16, 16, 10, 16))
check("composing gian echo khong chot",
      not should_finish(5, 6, 10, 15, 15, 10, 15))
check("echo tre token cu khong chot",
      not should_finish(6, 5, 10, 3, 3, 0, 5))
check("nhay con tro that thi chot giu chu",
      should_finish(6, 5, 10, 30, 30, 10, 15))
# Vong sua 2 loi 4: selection chua biet (-1) giu region cu,
# khong chot buffer.
check("echo selection chua biet giu region",
      region_start_after(10, 0, 5, 5, -1, -1) == 10)
check("echo selection chua biet khong chot",
      not should_finish(5, 5, 10, -1, -1, 10, 15))
check("echo selection chua biet cand cu khong chot",
      not should_finish(5, 5, 10, -1, -1, 0, 5))

# 6. Version / update.json / source guards.
gradle = (ROOT / "app/build.gradle.kts").read_text()
check("version 36/5.0",
      "versionCode = 36" in gradle
      and 'versionName = "5.0"' in gradle)
update = json.loads((ROOT / "update.json").read_text())
check("update.json giu v4.9 day du SHA",
      update.get("versionCode") == 35
      and update.get("versionName") == "4.9"
      and update.get("sha256") ==
      "d9f6896918aa6307baa0c348d04eb1f433de72dcd0c8c2536a32844faff1e78b"
      and update.get("sizeBytes") == 89675178,
      f"got {update}")
service = (ROOT / "app/src/main/java/com/meowlish/"
           "stickerkeyboard/StickerKeyboardService.kt"
           ).read_text()
check("service session + rewrite kiem chung",
      "ToneCancelSession" in service
      and service.count("composingCancel.clear()") >= 3
      and "getTextBeforeCursor(\n                    "
          "composingCommittedText.length, 0,\n                )"
          "?.toString() == composingCommittedText" in service)
# Vong sua 2 source guards: session danh sach nhieu site,
# commitWord dung chung khong mo khoa khi con phien, finish
# rewrite chot commitWord, duoi tran collapse.
check("service session nhieu site",
      "val entries = mutableListOf<Entry>()" in service
      and "fun prune(displayLength: Int)" in service
      and "toneCancelSessions(" in service)
check("service commitWord khong mo khoa khi con phien",
      "session.isEmpty" in service
      and service.count("commitWord(") >= 5
      and "searchCancel.key ==" not in service
      and "translateCancel.key ==" not in service
      and "composingCancel.key ==" not in service)
check("service finish rewrite chot commitWord",
      "if (composingRewriteMode)" in service
      and "rewriteComposingInEditor(ic, word)" in service)
check("service duoi tran collapse",
      service.count("collapseLiteralTail(") >= 4)
status = (ROOT / "STATUS.md").read_text()
check("STATUS co muc v5.0",
      "v5.0" in status[:4000] and "affuck" in status[:4000])

# 7. Harness Kotlin that (engine + echo guard).
ANDROID_BUILD = pathlib.Path.home() / "workspace/.android-build"
GRADLE_LIB = ANDROID_BUILD / "gradle-8.7/lib"
TOOLS = pathlib.Path("/tmp/maker-tools")


def _jar(env_name, *candidates):
    if os.environ.get(env_name):
        return os.environ[env_name]
    for c in candidates:
        if pathlib.Path(c).exists():
            return str(c)
    return None


java = os.environ.get("MAKER_JAVA") or shutil.which("java") or (
    str(ANDROID_BUILD / "jdk17/bin/java")
    if (ANDROID_BUILD / "jdk17/bin/java").exists() else None)
embeddable = _jar("MAKER_KOTLINC_JAR",
                  TOOLS / "kotlin-embeddable.jar",
                  GRADLE_LIB / "kotlin-compiler-embeddable-1.9.22.jar")
stdlib = _jar("MAKER_STDLIB_JAR", TOOLS / "kotlin-stdlib.jar",
              GRADLE_LIB / "kotlin-stdlib-1.9.22.jar")
trove = _jar("MAKER_TROVE_JAR", TOOLS / "trove4j.jar",
             GRADLE_LIB / "trove4j-1.0.20200330.jar")
annotations = _jar("MAKER_ANNOTATIONS_JAR",
                   TOOLS / "annotations.jar",
                   GRADLE_LIB / "annotations-24.0.1.jar")
harness = ROOT / "tests/kotlin/ToneCancelV50Harness.kt"
engine = (ROOT / "app/src/main/java/com/meowlish/"
          "stickerkeyboard/telex/TelexEngine.kt")
guard = (ROOT / "app/src/main/java/com/meowlish/"
         "stickerkeyboard/ComposingEchoGuard.kt")
if harness.exists() and java and embeddable and stdlib:
    with tempfile.TemporaryDirectory() as tmp:
        out = pathlib.Path(tmp) / "classes"
        out.mkdir()
        proc = subprocess.run(
            [java, "-cp",
             ":".join(x for x in (embeddable, stdlib, trove,
                                  annotations) if x),
             "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
             "-no-stdlib", "-cp", stdlib, "-d", str(out),
             str(engine), str(guard), str(harness)],
            capture_output=True, text=True, timeout=600)
        check("bien dich harness Kotlin v5.0",
              proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "ToneCancelV50HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness Kotlin v5.0 failures=0",
                  run.returncode == 0
                  and "failures=0" in run.stdout,
                  run.stdout + run.stderr)
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"\ntone_cancel_v50_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
