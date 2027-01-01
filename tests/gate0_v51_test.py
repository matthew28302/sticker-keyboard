#!/usr/bin/env python3
"""Cong 0 Meowlish Keyboard v5.1 — oracle dong nhat user chot r58.

pp identity tung phim; doi khong-marker identity; ss/ff/rr huy dau
display don khong hoi, commit khoi phuc doi chi khi sau nguyen am +
con nguyen am phia sau trong segment + khong ket thuc ck/tch/dge;
ba phim marker escape doi literal; khong tu dien Anh; token mot am
tiet Viet doc Viet; nhieu nhom nguyen am khong marker identity
(bac data=dat); concat expected la ham chuoi phim, khong ghep segment.
"""
import statistics
import sys
import time
from collections import defaultdict

sys.path.insert(0, __file__.rsplit("/", 1)[0])
from telex_test import KeyboardSim, compose, compose_for_commit  # noqa: E402

CASES = []
ORACLE = {}
CONFLICTS = []

def _register(key, expected):
    if key in ORACLE and ORACLE[key] != expected:
        CONFLICTS.append((key, ORACLE[key], expected))
    ORACLE[key] = expected

def trace(pool, raw, expected):
    assert len(expected) == len(raw), (raw, expected)
    _register(("trace", raw), tuple(expected))
    CASES.append((pool, "trace", raw, expected))

def final(pool, raw, display, commit=None):
    commit = display if commit is None else commit
    _register(("final", raw), (display, commit))
    CASES.append((pool, "final", raw, (display, commit)))

def seq(pool, ops, expected, checkpoints=None):
    _register(("seq", ops), expected)
    CASES.append((pool, "seq", ops, (expected, checkpoints or {})))

def identity_trace(pool, raw):
    trace(pool, raw, [raw[:i + 1] for i in range(len(raw))])

# A named stated, tung phim
P = "A_named"
identity_trace(P, "happy")
identity_trace(P, "database")
trace(P, "affuck", ["a", "à", "af", "afu", "afuc", "afuck"])
trace(P, "office", ["o", "ò", "of", "ofi", "ofic", "ofice"])
trace(P, "mission", ["m", "mi", "mí", "mis", "misi", "misio", "mision"])
trace(P, "coffee", ["c", "co", "cò", "cof", "cofe", "cofee"])
trace(P, "push", ["p", "pu", "pú", "push"])
trace(P, "thissav", ["t", "th", "thi", "thí", "this", "thisa", "thisav"])
trace(P, "lux", ["l", "lu", "lũ"])
trace(P, "test", ["t", "te", "té", "tét"])
trace(P, "dodori", ["d", "do", "đo", "đô", "đổ", "đổi"])
trace(P, "hoawjc", ["h", "ho", "hoa", "hoă", "hoặ", "hoặc"])
# forest/safari: flicker trung gian foẻ/sầ la he qua shape (casa=cấ,
# sara=sẩ cung hinh dang), chi chot final identity o pool E.
# horizon: z cuoi tien to hoi go dau flicker hoi (v5.4), them o/n
# z thanh chu literal giua token, final identity.
trace(P, "horizon", ["h", "ho", "hỏ", "hỏi", "hoi", "horizo", "horizon"])
# v5.6: onset ngoai lai f khong nhan dau truoc nguyen am, freeze
# identity tung phim (truoc day fre/fe flicker dau hoi/huyen).
trace(P, "freeze", ["f", "fr", "fre", "free", "freez", "freeze"])
trace(P, "shop", ["s", "sh", "sho", "shop"])
# dd + phim dau cho nguyen am: đ giu nguyen, khong flicker ddx (v5.5)
trace(P, "ddxa", ["d", "đ", "đx", "đã"])
trace(P, "ddsa", ["d", "đ", "đs", "đá"])
trace(P, "ddx", ["d", "đ", "đx"])
trace(P, "DDXA", ["D", "Đ", "ĐX", "ĐÃ"])
for raw, disp, com in [
        ("office", "ofice", "office"), ("mission", "mision", "mission"),
        ("coffee", "cofee", "coffee"), ("affuck", "afuck", "afuck"),
        ("happy", "happy", "happy"), ("database", "database", "database")]:
    final(P, raw, disp, com)

# B identity doi khong-marker, moi vi tri + khoa literal
P = "B_identity_nonmarker"
for d in ("bb", "cc", "gg", "hh", "kk", "ll", "mm", "nn", "pp",
          "qq", "tt", "vv", "yy"):
    for raw in (f"a{d}a", f"ta{d}o", f"{d}ama", f"ta{d}", f"su{d}er",
                f"a{d}ly", f"su{d}ort"):
        identity_trace(P, raw)
    # ye{d}ow: yem/yen/yep/yet la am tiet Viet dung rieng (yêm/yên),
    # chi chot final identity, khong identity tung phim tien to do.
    final(P, f"ye{d}ow", f"ye{d}ow")
for raw in ("happy", "apply", "apple", "support", "copperfield",
            "summer", "dinner", "letter", "balloon",
            "rabbit", "kitten", "mitten", "kettle", "hello",
            "pillow", "follow", "mummy", "dummy", "hobby",
            "lobby", "puppy", "upper", "pepper", "hammer", "common",
            "channel", "tunnel", "cappuccino"):
    identity_trace(P, raw)
# jelly/willow/basketball/yellow: tien to nhap nhay Viet (w=ư,
# bas=bá, ye=yê implicit ngang v5.2) -> chi chot final identity.
for raw in ("jelly", "willow", "basketball", "yellow"):
    final(P, raw, raw)

# C doi marker huy dau / khoi phuc commit / escape ba phim
P = "C_marker_double"
for raw, disp, com in [
        ("hass", "has", "has"), ("stuff", "stuf", "stuf"),
        ("staff", "staf", "staf"), ("glass", "glas", "glas"),
        ("dress", "dres", "dres"), ("miss", "mis", "mis"),
        ("cliff", "clif", "clif"), ("happycoss", "happycos", "happycos"),
        ("tesst", "test", "test"), ("canssbase", "cansbase", "cansbase"),
        ("hassle", "hasle", "hassle"), ("baffle", "bafle", "baffle"),
        ("saffron", "safron", "saffron"), ("password", "pasword", "password"),
        ("offshore", "ofshore", "offshore"), ("passcode", "pascode", "passcode"),
        ("lesson", "leson", "lesson"), ("cassy", "casy", "cassy"),
        ("giraffe", "girafe", "giraffe"), ("possession", "posesion", "possession"),
        ("effect", "efect", "effect"), ("missing", "mising", "missing"),
        ("muffin", "mufin", "muffin"), ("successful", "succesful", "successful"),
        ("affair", "afair", "affair"), ("issue", "isue", "issue"),
        ("suffuse", "sufuse", "suffuse"), ("assault", "asault", "assault"),
        ("databasse", "database", "databasse"),
        ("affuck", "afuck", "afuck"), ("assuck", "asuck", "asuck"),
        ("arruck", "aruck", "aruck"), ("affudge", "afudge", "afudge"),
        ("stufff", "stuff", "stuff"), ("hasssle", "hassle", "hassle"),
        ("aaa", "aa", "aa"), ("seee", "see", "see"),
        ("dataa", "dataa", "dataa"), ("canww", "canw", "canw"),
        ("dadd", "dadd", "dadd")]:
    final(P, raw, disp, com)
for onset in ("", "t", "m"):
    for v in "aeiou":
        final(P, f"{onset}{v}ss", f"{onset}{v}s")
        final(P, f"{onset}{v}ff", f"{onset}{v}f")
        final(P, f"{onset}{v}rr", f"{onset}{v}r")
        final(P, f"{onset}{v}ssle", f"{onset}{v}sle", f"{onset}{v}ssle")
        final(P, f"{onset}{v}ffle", f"{onset}{v}fle", f"{onset}{v}ffle")
        final(P, f"{v}ffuck", f"{v}fuck")
        final(P, f"{v}ssuck", f"{v}suck")
        final(P, f"{onset}{v}ssion", f"{onset}{v}sion", f"{onset}{v}ssion")

# D tha dau tu do
P = "D_free_telex"
for raw, exp in (
        ("dodori", "đổi"), ("hoawjc", "hoặc"), ("hoawcj", "hoặc"),
        ("hoajwc", "hoặc"), ("duowcdj", "được"), ("duowcjd", "được"),
        ("dduowcj", "được"), ("gaafn", "gần"), ("gafan", "gần"),
        ("caafu", "cầu"), ("cafau", "cầu"), ("tieengs", "tiếng"),
        ("tiengse", "tiếng"), ("tieesng", "tiếng"),
        ("truowngf", "trường"), ("truowfng", "trường"),
        ("truwowngf", "trường"), ("nguowif", "người"),
        ("nguwowif", "người"), ("nguowfi", "người"),
        ("vieetj", "việt"), ("dduowc", "đươc"), ("hoawc", "hoăc"),
        ("truowng", "trương"), ("chusis", "chusis"),
        ("chusiz", "chui"), ("chusi", "chúi"), ("cas", "cá"),
        ("cans", "cán"), ("casn", "cán"), ("casch", "cách"),
        ("cachs", "cách"), ("muosn", "muốn"), ("casf", "cà"),
        ("cafs", "cá"), ("cuwar", "cửa"), ("cuwra", "cửa"),
        ("bias", "bía"), ("bais", "bái"), ("vuownf", "vườn"),
        ("vuwownf", "vườn"), ("vuonwf", "vườn"), ("vuowfn", "vườn"),
        ("casa", "cấ"), ("sara", "sẩ"), ("choxo", "chỗ"),
        ("asap", "ấp"), ("exec", "ễc"), ("param", "pẩm"),
        ("saran", "sẩn"), ("reset", "rết"), ("thirst", "thít")):
    final(P, raw, exp)

# E token Viet trung Anh / nhieu nhom nguyen am identity
P = "E_homograph_multi"
for raw, exp in (
        ("lux", "lũ"), ("test", "tét"), ("data", "data"),
        ("forest", "forest"), ("safari", "safari"),
        ("hermes", "hermes"), ("horizon", "horizon"),
        ("marzipan", "marzipan"), ("canoo", "canoo"),
        ("moon", "môn"), ("seen", "sên"), ("can", "can"),
        ("ban", "ban"), ("sang", "sang"), ("database", "database"),
        ("paste", "paste"), ("cursor", "cursor"), ("basis", "basis"),
        ("casino", "casino"), ("basil", "basil"), ("mercy", "mercy"),
        ("testz", "tet"), ("luxx", "lux")):
    final(P, raw, exp)

# E2 z: cuoi token go dau, giua token chu literal (v5.4)
P = "E2_z_literal"
for raw, exp in (
        ("casz", "ca"), ("luxz", "lu"), ("hoafz", "hoa"),
        ("tieengsz", "tiêng"), ("nguyeenxz", "nguyên"),
        ("vieetjz", "viêt"), ("ddaasz", "đâ"), ("asaz", "â"),
        ("freeze", "freeze"), ("prize", "prize"),
        ("crazy", "crazy"), ("arizona", "arizona"),
        ("berzerk", "berzerk"), ("bronze", "bronze"),
        ("sneeze", "sneeze"), ("caszebra", "caszebra"),
        ("tieengszebra", "tiếngzebra"), ("hertzz", "hertz"),
        ("caszz", "casz"), ("quiz", "quiz"), ("zalo", "zalo")):
    final(P, raw, exp)

# F xoa-go lai (checkpoint sau xoa, go lai dung duoi)
P = "F_delete_retype"
seq(P, "affuckBBBuck", "afuck", {9: "af"})
seq(P, "officeBBBBfice", "ofice", {10: "o"})
seq(P, "missionBBBBsion", "mision", {11: "mi"})
seq(P, "coffeeBBBfee", "cofee", {9: "co"})
seq(P, "happyBBpy", "happy", {7: "hap"})
seq(P, "happyBBBppy", "happy", {8: "ha"})
seq(P, "databaseBBBBbase", "database", {12: "data"})
seq(P, "thissavBBav", "thisav", {9: "this"})
seq(P, "pushBh", "push", {5: "pus"})
seq(P, "summerBBer", "summer", {8: "summ"})
seq(P, "supportBBBort", "support", {10: "supp"})
seq(P, "dodoriBi", "đổi", {7: "đổ"})
seq(P, "luxBBlus", "lú", {5: ""})
seq(P, "happyBBBBBoffice", "ofice", {10: ""})
seq(P, "affuckBBBBfuck", "afuck", {10: "a"})
seq(P, "officeBBBBBfice", "fice", {11: ""})
# DEL dung 1 ky tu hien thi, chot tien to giu doi marker da chung minh
seq(P, "officeB ", "offic ")
seq(P, "officeBBB ", "off ")
seq(P, "missionBBB ", "miss ")
seq(P, "coffeeBB ", "coff ")
seq(P, "officeBBc ", "offic ")

# G space/commit/dau cau
P = "G_space_commit"
for raw, exp in (("happy", "happy"), ("office", "office"),
                 ("affuck", "afuck"), ("database", "database"),
                 ("lux", "lũ"), ("dodori", "đổi"), ("stuff", "stuf"),
                 ("support", "support"), ("password", "password"),
                 ("hassle", "hassle"), ("lesson", "lesson")):
    seq(P, raw + " ", exp + " ")
    seq(P, raw + ".", exp + ".")
seq(P, "happy office ", "happy office ")
seq(P, "lux test ", "lũ tét ")
seq(P, "affuck database ", "afuck database ")
seq(P, "dodori hoawjc ", "đổi hoặc ")
seq(P, "dodoi Br", "đổi")

# H concat khong space = ham chuoi phim
P = "H_concat"
for raw, disp, com in (
        ("nguyeenxlesson", "nguyễnleson", "nguyễnlesson"),
        ("duowngsupport", "dươngsupport", "dươngsupport"),
        ("hassoffice", "hasofice", "hassoffice"),
        ("assaffuck", "asafuck", "assafuck"),
        ("officeassuck", "oficeasuck", "officeasuck"),
        ("officecassy", "oficecasy", "officecassy"),
        ("dodorihoawjc", "dodorihoặc", "dodorihoặc"),  # v6.2 weak segment
        ("lessonnguyeenx", "lesonnguyễn", "lessonnguyễn"),
        ("bluffpassmountainview", "blufpasmountainview",
         "bluffpassmountainview"),
        ("dataabase", "dataabase", "dataabase")):
    final(P, raw, disp, com)

# I vong 2 r58: ba phim escape cuoi am tiet Viet, onset qu/gi,
# rule dd/ee don le (segment dd/ee-only khong mo trong token nhieu
# nhom nguyen am tru khi phuc dau+coda/dau+luot/coda ng-nh-ch/
# nucleus phuc; v5.2 corpus basic: toan token ee+dau khong coda
# doc tieng Viet (pheej/deer/bees), gif=gi huyen; dee/seen/ddas)
P = "I_r58_round2"
for onset in ("", "t", "m", "th", "ng", "ch", "bl", "str"):
    for v in "aeiou":
        for marker in "sfrxjz":
            for tail in ("", "le", "a"):
                final(P, f"{onset}{v}{marker * 3}{tail}",
                      f"{onset}{v}{marker * 2}{tail}")
trace(P, "tasss", ["t", "ta", "tá", "tas", "tass"])
trace(P, "quas", ["q", "qu", "qua", "quá"])
trace(P, "giowf", ["g", "gi", "gio", "giơ", "giờ"])
for raw, exp in (
        ("quas", "quá"), ("quangs", "quáng"), ("quyeenr", "quyển"),
        ("quyenr", "quyển"), ("quxe", "quẽ"), ("quys", "quý"),
        ("gias", "giá"), ("giangs", "giáng"), ("giauf", "giàu"),
        ("giuwowngf", "giường"), ("giowf", "giờ"), ("giuwx", "giữ"),
        ("gia", "gia"), ("quy", "quy"), ("gif", "gì"),
        ("pheej", "phệ"), ("bees", "bế"),
        ("address", "addres"), ("addresss", "address"),
        ("middle", "middle"), ("ladder", "ladder"),
        ("sudden", "sudden"), ("deer", "dể"), ("peer", "pể"),
        ("cheer", "chể"), ("dee", "dê"),
        ("ddas", "đá"), ("dewr", "dể"), ("ddeer", "để"),
        ("duowngsss", "dươngss"), ("nguyeenxsssle", "nguyễnssle")):
    final(P, raw, exp)
for raw, disp, com in (
        ("nguyeenlesson", "nguyênleson", "nguyênlesson"),
        ("ddangslesson", "đángleson", "đánglesson"),
        ("bieenlesson", "biênleson", "biênlesson"),
        ("seenlesson", "seenleson", "seenlesson")):
    final(P, raw, disp, com)

def run_case(case):
    pool, kind, raw, expected = case
    kb = KeyboardSim()
    if kind == "trace":
        for i, ch in enumerate(raw):
            got = kb.press(ch)
            if got != expected[i]:
                return f"phim {i+1} {raw[:i+1]!r}: {got!r} != {expected[i]!r}"
        return ""
    if kind == "final":
        disp, com = expected
        got = (compose(raw), compose_for_commit(raw), kb.type(raw))
        if got != (disp, com, disp):
            return f"compose/commit/sim {got!r} != {(disp, com, disp)!r}"
        return ""
    exp, checkpoints = expected
    for i, ch in enumerate(raw):
        if ch == "B":
            got = kb.backspace_key()
        elif ch == " ":
            got = kb.space()
        elif ch == ".":
            got = kb.punct(".")
        else:
            got = kb.press(ch)
        if i + 1 in checkpoints and got != checkpoints[i + 1]:
            return (f"sau op {i+1} {raw[:i+1]!r}: {got!r} "
                    f"!= checkpoint {checkpoints[i+1]!r}")
    if kb.display() != exp:
        return f"cuoi {kb.display()!r} != {exp!r}"
    return ""

def main():
    pools = defaultdict(lambda: [0, 0, []])
    for case in CASES:
        detail = run_case(case)
        p = pools[case[0]]
        if detail:
            p[1] += 1
            if len(p[2]) < 15:
                p[2].append(f"{case[2]!r}: {detail}")
        else:
            p[0] += 1
    total_pass = sum(v[0] for v in pools.values())
    total_fail = sum(v[1] for v in pools.values())
    print(f"oracle conflict key: {len(CONFLICTS)}")
    for k, v in sorted(pools.items()):
        print(f"{k}: pass {v[0]} fail {v[1]}")
        for e in v[2]:
            print(f"    FAIL {e}")
    print(f"TONG: {total_pass} pass / {total_fail} fail / {len(CASES)} ca")
    # perf token dai: compose lanh 556 + go tung phim qua sim (tran 48)
    tok = ("databasehappyoffice" * 30)[:556]
    times = []
    for _ in range(5):
        t0 = time.perf_counter()
        compose(tok + "x" * len(times))  # tranh cache trung token
        times.append((time.perf_counter() - t0) * 1000)
    kb = KeyboardSim()
    lat = []
    for ch in tok:
        t0 = time.perf_counter()
        kb.press(ch)
        lat.append((time.perf_counter() - t0) * 1000)
    lat.sort()
    print(f"perf compose556 median {statistics.median(times):.2f}ms "
          f"runs {[round(t, 2) for t in times]} gate150 "
          f"{'DAT' if statistics.median(times) < 150 else 'CHUA DAT'}")
    print(f"perf typed556 p50 {lat[len(lat)//2]:.3f}ms "
          f"p95 {lat[int(len(lat)*0.95)]:.3f}ms max {lat[-1]:.3f}ms")
    return 0 if total_fail == 0 and not CONFLICTS else 1

if __name__ == "__main__":
    sys.exit(main())
