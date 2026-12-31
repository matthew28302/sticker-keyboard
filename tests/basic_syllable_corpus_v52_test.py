#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Cong dau tien v5.2: corpus basic exhaustive tieng Viet.

User bao may that v5.1 "go chu pheej k duoc" (p h e e -> phe,
them j -> pheej thay vi phe nang) va "check 1 dong ma xong van
loi basic trong go tieng Viet". Pool synthetic chi sau corpus nay.

Oracle doc lap voi engine: bang am tiet hop le theo cau truc
onset x nucleus (don/doi/ba) x coda x 6 thanh, rang buoc onset
(gh/ngh/k truoc e/e/i, c/g/ng khong truoc e/i, qu, gi) va coda
(am tiet tac p/t/c/ch chi sac/nang; nucleus luot khong coda).
Moi am tiet kiem moi duong Telex hop le:
  - tone cuoi (sau coda), tone truoc coda,
  - tone tha som ngay sau phim nguyen am dau (modifier sau tone:
    aa/ee/oo/aw/ow/uw/dd deu phai an),
  - tone ngay sau onset (tru khi trung phim cuoi onset tao doi
    marker huy dau, vd s+s; tru khi onset+phim dau tao cum phu
    am dau hop le Viet/Anh/IT — v6.7 user chot chu da go thuoc
    onset la noi dung, khong tai dien giai thanh dau: dra/cra/
    gra/phra/thra la cum identity, dau hoi go sau nguyen am
    dar/car/gar; template cum doc lap o duoi, khong danh sach
    token),
  - moi dang phim cua nucleus (ee/ew, iee/ie, uw/w, uow/wo...),
  - onset d: dd dau, d...d sau nucleus/coda.
Moi duong: go tung phim qua KeyboardSim (display tung phim =
compose tien to), final display/commit/space dung am tiet,
xoa 1 ky tu hien thi + go lai, xoa het + go lai duong phim.
Khong tu dien Anh: token trung am tiet Viet doc tieng Viet
(pheej=phe nang, deer=de hoi, bees=be sac).

Chay: python3 tests/basic_syllable_corpus_v52_test.py
"""
import sys
import time

sys.path.insert(0, __file__.rsplit("/", 1)[0])
from telex_test import KeyboardSim, compose, compose_for_commit  # noqa: E402

TONE_TABLE = {
    "a": "aáàảãạ", "ă": "ăắằẳẵặ", "â": "âấầẩẫậ",
    "e": "eéèẻẽẹ", "ê": "êếềểễệ", "i": "iíìỉĩị",
    "o": "oóòỏõọ", "ô": "ôốồổỗộ", "ơ": "ơớờởỡợ",
    "u": "uúùủũụ", "ư": "ưứừửữự", "y": "yýỳỷỹỵ",
}
TONE_KEYS = " sfrxj"  # index = thanh: ngang sac huyen hoi nga nang
IMPLICIT_FORMS = {"ie", "ye", "uo", "ue", "ieu", "yeu", "uoi", "uye"}

# (nucleus hien thi, [dang phim telex], vi tri thanh, coda hop le)
NUCLEI = [
    ("a", ["a"], 0, "c ch m n ng nh p t"),
    ("ă", ["aw"], 0, "c m n ng p t"),
    ("â", ["aa"], 0, "c m n ng p t"),
    ("e", ["e"], 0, "c m n ng p t"),
    ("ê", ["ee"], 0, "ch m n nh p t"),
    ("i", ["i"], 0, "c ch m n nh p t"),
    ("o", ["o"], 0, "c m n ng p t"),
    ("ô", ["oo"], 0, "c m n ng p t"),
    ("ơ", ["ow"], 0, "m n p t"),
    ("u", ["u"], 0, "c m n ng p t"),
    ("ư", ["uw"], 0, "c m n ng p t"),
    ("y", ["y"], 0, ""),
    ("ai", ["ai"], 0, ""), ("ao", ["ao"], 0, ""),
    ("au", ["au"], 0, ""), ("ay", ["ay"], 0, ""),
    ("eo", ["eo"], 0, ""), ("ia", ["ia"], 0, ""),
    ("io", ["io"], 0, ""), ("iu", ["iu"], 0, ""),
    ("oi", ["oi"], 0, ""), ("ua", ["ua"], 0, ""),
    ("ui", ["ui"], 0, ""), ("âu", ["aau"], 0, ""),
    ("ây", ["aay"], 0, ""), ("êu", ["eeu"], 0, ""),
    ("ôi", ["ooi"], 0, ""), ("ơi", ["owi", "oiw"], 0, ""),
    ("ưi", ["uwi", "uiw"], 0, ""), ("ưu", ["uwu", "uuw"], 0, ""),
    ("ơu", ["owu"], 0, ""),
    ("oa", ["oa"], 1, "c ch m n ng nh p t"),
    ("oe", ["oe"], 1, "c n t"),
    ("uy", ["uy"], 1, "ch n nh p t"),
    ("iê", ["iee"], 1, "c m n ng p t"),
    ("yê", ["yee"], 1, "m n p t"),
    ("uô", ["uoo"], 1, "c m n ng p t"),
    ("uê", ["uee"], 1, "ch nh"),
    ("ưa", ["uwa", "uaw"], 0, ""),
    ("ươ", ["uow", "uwow"], 1, "c m n ng p t"),
    ("oă", ["oaw"], 1, "c n ng t"),
    ("uâ", ["uaa"], 1, "n t"),
    ("uyê", ["uyee"], 2, "n t"),
    ("oai", ["oai"], 1, ""), ("oay", ["oay"], 1, ""),
    ("oeo", ["oeo"], 1, ""), ("uai", ["uai"], 1, ""),
    ("uay", ["uay"], 1, ""), ("uya", ["uya"], 1, ""),
    ("uyu", ["uyu"], 1, ""), ("iao", ["iao"], 1, ""),
    ("iêu", ["ieeu"], 1, ""), ("yêu", ["yeeu"], 1, ""),
    ("uôi", ["uooi"], 1, ""), ("ươi", ["uowi"], 1, ""),
    ("ươu", ["uowu", "uouw"], 1, ""), ("uây", ["uayw", "uaay"], 1, ""),
]
ONSETS = ["", "b", "c", "ch", "d", "đ", "g", "gh", "gi", "h", "k",
          "kh", "l", "m", "n", "ng", "ngh", "nh", "p", "ph", "qu",
          "r", "s", "t", "th", "tr", "v", "x"]


# Template cum onset doc lap voi engine (v6.7): obstruent +
# liquid, s + obstruent + liquid, digraph fricative/affricate
# + liquid. Duong phim tone ngay sau onset ma onset+tone tao
# cum nay khong con la duong phim hop le (chu onset la noi
# dung, drama identity); moi duong khac giu nguyen.
_OBSTRUENTS = "bcdfgkptvz"
_LIQUIDS = "lr"
_DIGRAPH_LIQUID_HEADS = ("ch", "sh", "th", "ph", "kh", "gh")


def is_onset_cluster(seq):
    if len(seq) == 2:
        return seq[0] in _OBSTRUENTS and seq[1] in _LIQUIDS
    if len(seq) == 3:
        return (seq[0] == "s" and seq[1] in _OBSTRUENTS
                and seq[2] in _LIQUIDS) or (
                seq[:2] in _DIGRAPH_LIQUID_HEADS
                and seq[2] in _LIQUIDS)
    return False


def onset_ok(onset, rendered):
    first = rendered[0]
    if onset in ("gh", "ngh"):
        return first in "eêi"
    if onset == "k":
        return first in "eêiy"
    if onset in ("c", "g", "ng"):
        return first in "aăâoôơuư"
    if onset == "qu":
        return first in "aăâeêioôơy"
    if onset == "gi":
        # gi+i/iê/iêu rieng o duoi; gi+e khong ton tai chinh ta
        # (gie=giê implicit ie, khong phai gi+e), gi+ê trung gi+iê
        return first not in "ieê"
    return True


def paths_for(onset, form, coda, tone_key):
    """Moi duong phim hop le cho mot am tiet. Tra list chuoi phim."""
    tk = "" if tone_key == " " else tone_key
    out = []
    if onset == "đ":
        # dd dau / d...d sau nucleus / d...d sau coda, tone moi vi tri
        # v6.8 oracle: form ket thuc doi nguyen am aa/ee/oo va
        # khong coda thi d cuoi khong con la dd (daad/deed/
        # dood identity), chi con dd dau; co coda van d...d.
        if not coda and form[-2:] in ("aa", "ee", "oo"):
            bases = [("dd", form, coda)]
        else:
            bases = [("dd", form, coda), ("d", form + "d", coda),
                     ("d", form, coda + "d")]
    else:
        bases = [(onset, form, coda)]
    for head, cluster, tail in bases:
        cands = [head + cluster + tail + tk]          # tone cuoi
        if tk and tail:
            cands.append(head + cluster + tk + tail)  # tone truoc coda
        if tk and len(cluster) > 1:
            # tone tha moi vi tri trong nucleus (modifier sau tone)
            for k in range(1, len(cluster)):
                cands.append(head + cluster[:k] + tk + cluster[k:]
                             + tail)
        if tk and head and head[-1] != tk \
                and not is_onset_cluster(head + tk):
            # tone sau onset; tru khi head+tone tao cum onset
            # hop le (v6.7: tra/dra/cra/gra/phra/thra... la cum
            # identity, khong the vua am tiet co dau hoi vua
            # token cum ngang; dau hoi go sau nguyen am)
            cands.append(head + tk + cluster + tail)
        if cluster.endswith("w") and len(cluster) > 1 and tail \
                and onset != "đ":
            # w moc tha sau coda / sau tone (hoacwj, hoajwc)
            stem = cluster[:-1]
            cands.append(head + stem + tail + "w" + tk)
            if tk:
                cands.append(head + stem + tk + tail + "w")
        for raw in cands:
            if raw not in out:
                out.append(raw)
    if onset == "đ" and tk and not (
            not coda and form[-2:] in ("aa", "ee", "oo")):
        # d tha sau tone (dodori kieu, tone truoc d thu hai)
        for raw in ("d" + form + tk + "d" + coda,
                    "d" + form + coda + tk + "d"):
            if raw not in out:
                out.append(raw)
    return out


def syllables():
    """Sinh (expected, [duong phim]) cho toan corpus."""
    for onset in ONSETS:
        for rendered, forms, tone_idx, codas in NUCLEI:
            if not onset_ok(onset, rendered):
                continue
            for coda in [""] + codas.split():
                tones = " sj" if coda in ("p", "t", "c", "ch") \
                    else TONE_KEYS
                for tone_key in tones:
                    if tone_key == " ":
                        nucleus = rendered
                    else:
                        i = tone_idx
                        nucleus = (rendered[:i]
                                   + TONE_TABLE[rendered[i]][
                                       TONE_KEYS.index(tone_key)]
                                   + rendered[i + 1:])
                    expected = onset + nucleus + coda
                    raws = []
                    for form in forms:
                        # implicit ca ngang: hue=huê, chieu=chiêu
                        raws += paths_for(onset, form, coda, tone_key)
                    yield expected, sorted(set(raws))
    # gi + iê/iêu: gie=giê, gieu=giêu (phim g+form, khong tach gi)
    for rendered, forms, tone_idx, codas in NUCLEI:
        if rendered not in ("iê", "iêu"):
            continue
        for coda in [""] + codas.split():
            tones = " sj" if coda in ("p", "t", "c", "ch") \
                else TONE_KEYS
            for tone_key in tones:
                if tone_key == " ":
                    nucleus = rendered
                else:
                    i = tone_idx
                    nucleus = (rendered[:i]
                               + TONE_TABLE[rendered[i]][
                                   TONE_KEYS.index(tone_key)]
                               + rendered[i + 1:])
                expected = "g" + nucleus + coda
                raws = []
                for form in forms:
                    raws += paths_for("g", form, coda, tone_key)
                yield expected, sorted(set(raws))
    # gi + i: gi / gi / gin... phim g i [coda] [tone], tone tha tu do
    for coda in ["", "c", "ch", "m", "n", "nh", "p", "t"]:
        tones = " sj" if coda in ("p", "t", "c", "ch") else TONE_KEYS
        for tone_key in tones:
            tk = "" if tone_key == " " else tone_key
            expected = "g" + TONE_TABLE["i"][TONE_KEYS.index(tone_key)] \
                + coda
            raws = {"gi" + coda + tk}
            if tk and coda:
                raws.add("gi" + tk + coda)
            yield expected, sorted(raws)


def main():
    start = time.time()
    n_syll = n_paths = n_keys = n_del = 0
    fails = []

    def fail(kind, raw, expected, got):
        if len(fails) < 40:
            fails.append(f"{kind} {raw!r} expected {expected!r} "
                         f"got {got!r}")
        return 1

    n_fail = 0
    for expected, raws in syllables():
        n_syll += 1
        for raw in raws:
            n_paths += 1
            if compose(raw) != expected:
                n_fail += fail("compose", raw, expected, compose(raw))
                continue
            if compose_for_commit(raw) != expected:
                n_fail += fail("commit", raw, expected,
                               compose_for_commit(raw))
                continue
            kb = KeyboardSim()
            ok = True
            for i, ch in enumerate(raw):
                n_keys += 1
                disp = kb.press(ch)
                if disp != compose(raw[:i + 1]):
                    n_fail += fail("key-by-key", raw[:i + 1],
                                   compose(raw[:i + 1]), disp)
                    ok = False
                    break
            if not ok:
                continue
            if kb.display() != expected:
                n_fail += fail("sim-final", raw, expected, kb.display())
                continue
            # xoa 1 ky tu hien thi + go lai dung ky tu do
            kb.backspace_key()
            n_del += 1
            if kb.press(expected[-1]) != expected:
                n_fail += fail("del-retype-1", raw, expected,
                               kb.display())
                continue
            if kb.space() != expected + " ":
                n_fail += fail("space", raw, expected + " ",
                               kb.display())
                continue
        # xoa het am tiet + go lai duong chuan (duong dau tien)
        if raws:
            kb = KeyboardSim()
            kb.type(raws[0])
            for _ in expected:
                kb.backspace_key()
            n_del += 1
            if kb.display() != "" or kb.type(raws[0]) != expected:
                n_fail += fail("del-all-retype", raws[0], expected,
                               kb.display())

    # Ca neo: loi user bao + ma tran modifier x tone + huy dau dup
    # khong hoi chu + identity khong-marker (khong tu dien Anh).
    named = {
        "pheej": "phệ", "phees": "phế", "pheef": "phề",
        "pheer": "phể", "pheex": "phễ", "phjee": "phệ",
        "phewj": "phewj", "w": "w", "uw": "ư",
        "phuo": "phuo", "phuoo": "phuô", "casse": "case",
        "caffe": "cafe", "whatsapp": "whatsapp",
        "tieng": "tieng", "tieeng": "tiêng", "deer": "dể",
        "peer": "pể", "cheer": "chể", "bees": "bế", "beef": "bề",
        "gif": "gì", "gis": "gí", "ginhf": "gình", "bics": "bíc",
        "riee": "riê", "siee": "siê", "triee": "triê",
        "happy": "happy", "database": "database", "push": "push",
        "pheejj": "pheej", "caass": "caas", "tass": "tas",
        "tasss": "tass", "hassle": "hasle",
    }
    for raw, expected in named.items():
        n_paths += 1
        kb = KeyboardSim()
        got = kb.type(raw)
        if got != expected or compose(raw) != expected:
            n_fail += fail("named", raw, expected, got)
    # v7.5: commit khoi phuc doi marker literal (office
    # hien ofice chot office), doi escape huy dau stem CV
    # + e cam chot don (casse->case, caffe o named tren).
    for raw, disp, commit in [("office", "ofice", "office"),
                              ("casse", "case", "case"),
                              ("offfice", "office", "office"),
                              ("afuck", "afuck", "afuck")]:
        n_paths += 1
        if compose(raw) != disp or compose_for_commit(raw) != commit:
            n_fail += fail("named-commit", raw, (disp, commit),
                           (compose(raw), compose_for_commit(raw)))

    elapsed = time.time() - start
    print(f"basic corpus: {n_syll} am tiet, {n_paths} duong phim, "
          f"{n_keys} phim trung gian, {n_del} ca xoa-go lai, "
          f"{n_fail} fail, {elapsed:.1f}s")
    for line in fails:
        print("FAIL", line)
    return 1 if n_fail else 0


if __name__ == "__main__":
    sys.exit(main())
