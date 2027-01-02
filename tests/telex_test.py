#!/usr/bin/env python3
"""Meowlish Keyboard v7.11 — nguyen tac user sau video
chr/chrra/chrac: khong chu dong sua/dao/nhan doi/xoa chu
noi dung, go sai giu nguyen sai de user xoa. Chi bien doi
tai cho dung Telex: nguyen am da co truoc + phim dau
s/f/r/x/j moi bam (ke ca sau coda, vieets=viet co dau),
cap modifier ke nhau aa/ee/oo/dd/aw/ow/uw tai cho.
Marker/modifier truoc nguyen am la chu thuong giu nguyen
vi tri moi phim trung gian (c/ch/chr/chra/chrac, chrrac
giu ca hai r, drama/shop/trend identity), khong pending
marker, khong reorder, khong echo nguyen am, khong hoan
vi cluster, khong d...d tha tu do, khong w sau coda ap
nguoc. Display = commit o moi bien (office/coffee hien
du doi, casse hien case, character/whatsapp/phuo/cook
giu oracle). Danh doi: tha dau tu do thu hep — phim dau
bam truoc nguyen am khong con ap nguoc khi nguyen am toi
sau; muon dau phai bam sau nguyen am dich/coda Telex
chuan (has/pheej/dar/quas). Mirror 1:1 cua TelexEngine.kt.
"""
from functools import lru_cache

VOWELS = "aeiouy"
_VOWEL_SET = frozenset(VOWELS)
TONE_KEYS = "sfrxj"
MARKER_KEYS = "sfrxjz"
# chu co doi khong-marker khoa literal: bb cc gg hh kk ll mm nn
# pp qq tt vv yy (doi = hai chu giong nhau thuoc tap nay)
NONMARKER_DOUBLE_LETTERS = "bcghklmnpqtvy"

# base vowel -> [ngang, sac, huyen, hoi, nga, nang]
TONE_TABLE = {
    "a": "aáàảãạ", "ă": "ăắằẳẵặ", "â": "âấầẩẫậ",
    "e": "eéèẻẽẹ", "ê": "êếềểễệ", "i": "iíìỉĩị",
    "o": "oóòỏõọ", "ô": "ôốồổỗộ", "ơ": "ơớờởỡợ",
    "u": "uúùủũụ", "ư": "ưứừửữự", "y": "yýỳỷỹỵ",
}
TONE_INDEX = {"s": 1, "f": 2, "r": 3, "x": 4, "j": 5}

ONSETS = {"", "b", "c", "ch", "d", "f", "g", "gh", "gi", "h", "k",
          "kh", "l", "m", "n", "ng", "ngh", "nh", "p", "ph", "qu", "j",
          "r", "s", "t", "th", "tr", "v", "x"}
CODAS = {"", "c", "ch", "m", "n", "ng", "nh", "p", "t"}

# cluster telex -> (nucleus rendered, tone index, explicit modifier?)
# implicit: ie/ye/uo/ue/ieu/yeu/uoi/uye chi thanh iê/yê/uô/uê/... khi
# co coda hoac dau (xu ly rieng, khong nam trong bang nay).
CLUSTERS = {}
def _cl(cluster, rendered, tone_idx, explicit=False):
    CLUSTERS[cluster] = (rendered, tone_idx, explicit)

for _c, _t in [("a",0),("ai",0),("ao",0),("au",0),("ay",0),
               ("e",0),("eo",0),("i",0),("ia",0),("io",0),("iu",0),
               ("o",0),("oa",1),("oe",1),("oi",0),
               ("u",0),("ua",0),("ui",0),("uy",1),("y",0),
               ("oai",1),("oay",1),("oeo",1),("uai",1),("uay",1),
               ("uya",1),("uyu",1),("iao",1),
               ("ie",1),("ye",1),("uo",1),("ue",1),
               ("ieu",1),("yeu",1),("uoi",1),("uye",2)]:
    _cl(_c, _c, _t)
for _c, _r, _t in [
        ("aa","â",0),("aau","âu",0),("aay","ây",0),("aw","ă",0),
        ("ee","ê",0),("eeu","êu",0),
        ("iee","iê",1),("ieeu","iêu",1),
        ("oo","ô",0),("ooi","ôi",0),("ow","ơ",0),("owi","ơi",0),
        ("oaw","oă",1),
        ("uw","ư",0),
        ("uwa","ưa",0),("uwi","ưi",0),
        ("uow","ươ",1),("uowi","ươi",1),("uoiw","ươi",1),
        ("uowu","ươu",1),
        ("uoo","uô",1),("uooi","uôi",1),("uee","uê",1),
        ("uaa","uâ",1),("uyee","uyê",2),("yee","yê",1),
        ("yeeu","yêu",1),("uayw","uây",1),("owu","ơu",0),("uwow","ươ",1),("uwu","ưu",0),("uuw","ưu",0),("uaay","uây",1),("uouw","ươu",1),("oiw","ơi",0),("uiw","ưi",0),
        ("uwowi","ươi",1),("uwowu","ươu",1)]:
    _cl(_c, _r, _t, explicit=True)
# implicit cluster -> rendered ca ngang (hue=huê, chieu=chiêu:
# uu tien am tiet Viet, khong tu dien Anh)
IMPLICIT = {"ie": ("iê",1), "ye": ("yê",1), "uo": ("uô",1),
            "ue": ("uê",1), "ieu": ("iêu",1), "yeu": ("yêu",1),
            "uoi": ("uôi",1), "uye": ("uyê",2)}
# v7.10 nguyen tac user: khong tu sua/dao/nhan doi/xoa chu.
# Modifier chi bien doi tai cho theo cap ke nhau (aa/ee/oo/
# aw/ow/uw/dd); hoan vi tu do eue/aua/oio... la dao chu nen
# bo han (keue/aua/oio identity, muon êu go keeu).
FREE_CLUSTER_ALIASES = {}
GLIDE_NUCLEI = {"ai","ao","au","ay","eo","io","iu","oi","ui","âu","ây",
                "êu","ôi","ơi","ươi","ươu","iêu","yêu","oai","oay",
                "uai","uay","iao","oeo","ưi","uôi","uây","ưu","ơu"}

def _apply_tone(rendered, tone_idx, tone_key):
    if not tone_key:
        return rendered
    i = tone_idx
    base = rendered[i]
    return rendered[:i] + TONE_TABLE[base][TONE_INDEX[tone_key]] + rendered[i+1:]

def _onset_ok(onset, rendered):
    if onset in ("gh", "ngh"):
        return rendered[0] in "eêi"
    if onset == "k":
        return rendered[0] in "eêiy"
    if onset == "c":
        return rendered[0] in "aăâoôơuư"
    if onset in ("g", "ng"):
        return rendered[0] in "aăâoôơuư"
    if onset == "qu":
        return rendered[0] in "aăâeêioôơy"
    return True

def _coda_ok(rendered, coda):
    if not coda:
        return True
    if rendered in GLIDE_NUCLEI:
        return False
    if coda == "ch":
        return rendered[-1] in "aeiê" or rendered == "uy"
    if coda == "nh":
        return rendered[-1] in "aeiêy" or rendered in ("uy", "oa")
    if coda == "c":
        return rendered[-1] in "aăâoôơuưêie" or rendered in ("oa", "oe", "oă", "uâ", "iê")
    if coda == "ng":
        return rendered[-1] in "aăâeêioôơuư" or rendered in (
            "ia", "ua", "oa", "ươ", "iê", "uô", "uyê")
    return True  # m n p t

class _Parse:
    __slots__ = ("output", "tone", "tone_positions", "explicit",
                 "complex", "kind", "onset", "coda", "dd", "rendered",
                 "cluster", "tone_idx")
    def __init__(self, output, tone="", tone_positions=(),
                 explicit=False, complex_=False, kind="viet",
                 onset="", coda="", dd=False, rendered="",
                 cluster="", tone_idx=0):
        self.output = output
        self.tone = tone
        self.tone_positions = tone_positions
        self.explicit = explicit
        self.complex = complex_
        self.kind = kind
        self.onset = onset
        self.coda = coda
        self.dd = dd
        self.rendered = rendered
        self.cluster = cluster
        self.tone_idx = tone_idx

@lru_cache(maxsize=32768)
def _parse_syllable(s):
    """Parse exact mot am tiet Viet tu chuoi phim thuong s.
    Tra _Parse hoac None. Moi chu tinh dung mot lan:
    onset + cluster + coda + phim dau (+ d thua cho đ)."""
    if not s or len(s) > 14 or not (s.isascii() and s.isalpha()
                                    and s.islower()):
        return None
    if s == "dd":
        return _Parse("đ", explicit=True, complex_=True, onset="d", dd=True)
    # Doi khong-marker (pp/ll/yy...) khong the la onset/coda/cluster
    # va phim dau/dd khong xoa duoc chung -> khong parse (ke ca echo:
    # echo can chu cuoi a/e/o, doi duy nhat tan cung nguyen am la yy
    # ma rendered khong co base map ra y). Cat som substring dai.
    for i in range(len(s) - 1):
        if s[i] == s[i + 1] and s[i] in NONMARKER_DOUBLE_LETTERS:
            return None
    # vi tri phim dau ung vien
    tone_pos = [i for i, c in enumerate(s) if c in TONE_KEYS]
    if len(tone_pos) >= 4:
        # chi dinh toi da 2 phim dau, phan con lai phai nam trong
        # onset ma onset chua toi da 1 chu sfrxj (s/f/r/x/j don)
        return None
    # cac cach chi dinh phim dau: khong, mot, hai (thay/huy)
    # v7.12 rule chung duy nhat khoi phuc marker (user:
    # "rule chung chu k phai rule phu am nay kia"): marker
    # s/f/r/x/j dung ngay truoc nguyen am la chu literal vo
    # dieu kien — khong bao gio la phim dau/huy/thay dau,
    # bat ke co/khong onset, V1/V2 nao, caps (compose ha
    # thuong truoc). i-s-o = iso (i, i sac, iso), a-s-i =
    # asi (danh doi: ai sac go sau cum ais; hoa go hoaf).
    # Mot diem duy nhat o designation: moi parse am tiet/
    # segment/whole-token deu qua day, khong nhanh onset,
    # khong va rieng iso/character (character r truoc a
    # literal cung rule nay). Doi marker truoc nguyen am
    # (isso/casse/office) designation cap bi loai cung
    # rule, ket qua don/doi do literalChunk/restoreDouble
    # cu quyet (casse=case, office giu doi) nhu v7.11.
    tone_pos = [i for i in tone_pos
                if not (i + 1 < len(s) and s[i + 1] in VOWELS)]
    designations = [()]
    for i in tone_pos:
        designations.append((i,))
    for a in range(len(tone_pos)):
        for b in range(a + 1, len(tone_pos)):
            designations.append((tone_pos[a], tone_pos[b]))
    best = None
    for des in designations:
        p = _parse_with_tones(s, des)
        if p is None:
            continue
        # uu tien onset that (seen=sen, khong phai en sac),
        # roi co dau, explicit; hoa thi phim dau muon hon thang
        # (rjac=rac nang: r onset j dau, khong phai j onset r dau)
        score = (len(p.onset), 1 if p.tone else 0,
                 1 if p.explicit else 0, -len(des), sum(des))
        if best is None or score > best[0]:
            best = (score, p)
    if best is not None:
        return best[1]
    # v7.10: khong echo nguyen am cuoi (tieengse khong xoa e
    # thanh tiếng; chu go thua giu nguyen de user xoa).
    return None

# v6.7: cum phu am dau theo template am vi, khong danh sach
# token: obstruent + liquid (br/cr/dr/fr/gr/kr/pr/tr/vr/zr,
# bl/cl/dl/fl/gl/kl/pl/tl/vl/zl), s + obstruent + liquid
# (str/scr/spr/skr/spl/skl...), digraph fricative/affricate +
# liquid (chr/shr/thr/phr/khr/ghr, chl/shl/thl/phl...). Phim
# dau (chi r la liquid trong sfrxj) dung o vi tri liquid cua
# cum la chu noi dung cua onset, khong phai dau hoi cua nguyen
# am sau (drama, bring, three, chrome). Cum khong hop le
# (hr/sr/xr/mr/nr/lr, ng/nh/ngh + r, gi/qu + r) khong vao
# template: phim dau sau onset van tha tu do (hra, sra, gira).
_OBSTRUENTS = "bcdfgkptvz"
_LIQUIDS = "lr"
_DIGRAPH_LIQUID_HEADS = ("ch", "sh", "th", "ph", "kh", "gh")

def _is_onset_cluster(seq):
    """seq = chuoi phu am dau segment gom phim dau dang xet o
    cuoi, truoc nguyen am. True khi seq la cum onset hop le."""
    if len(seq) == 2:
        return seq[0] in _OBSTRUENTS and seq[1] in _LIQUIDS
    if len(seq) == 3:
        return (seq[0] == "s" and seq[1] in _OBSTRUENTS
                and seq[2] in _LIQUIDS) or (
                seq[:2] in _DIGRAPH_LIQUID_HEADS
                and seq[2] in _LIQUIDS)
    return False

def _tone_after_onset(s, des, p, body_raw, removed_d_raw):
    """v7.10 nguyen tac user: phim dau/huy dau chi an khi bam
    SAU nguyen am dau tien cua cum (hoac sau coda cua am tiet
    da co nguyen am truoc, vieets=vi\u1ebft). Marker s/f/r/x/j
    dung truoc nguyen am hoac trong onset la chu thuong giu
    nguyen vi tri moi phim trung gian, khong pending, khong
    cho nguyen am sau de ap nguoc, khong dao thu tu:
    c/ch/chr/chra/chrac, drama/shop/trend, hso/phjee/sfa/
    hra/gira/qusa/gisa identity; doi marker truoc nguyen am
    cung literal (chrrac giu ca hai r, khong huy dau chua
    he an). Muon dau phai bam sau nguyen am/coda Telex chuan
    (has, pheej, dar, quas, gias). Danh doi: tha dau tu do
    thu hep, duong phim dau ngay sau onset khong con hop le.
    body_raw[len(p.onset)] la vi tri raw cua chu cum dau tien
    (onset qu/gi da gom u/i vao onset nen qusa/gisa bi chan).
    """
    if not des:
        return True
    cluster_start = len(p.onset)
    if cluster_start >= len(body_raw):
        return False
    # Phim dau phai sau nguyen am dich cua cum (ie/oa/uye:
    # vise/osa/uyse dau truoc nguyen am dich la chu literal,
    # muon dau go vies/oas/uyes) va sau cap modifier hoan
    # thien (oisw dau truoc w khong ap nguoc khi w toi,
    # muon ới go oiws). Marker truoc nguyen am literal
    # theo rule v7.12 (asi/aasu giu chu, muon dau go sau
    # cum ais/aaus), truoc coda van tai cho (hoawjc=hoặc).
    cluster = p.cluster
    offset = p.tone_idx
    pair_end = -1
    for k in range(len(cluster) - 1):
        if cluster[k:k + 2] in ("aa", "ee", "oo", "aw", "ow", "uw"):
            pair_end = k + 1
    if pair_end >= 0:
        offset = max(offset, pair_end)
    elif cluster.endswith("w") and len(cluster) > 1:
        offset = len(cluster) - 1
    offset = min(offset, len(cluster) - 1) if cluster else 0
    return min(des) > body_raw[cluster_start + offset]

def _parse_with_tones(s, des):
    tone = ""
    cancel = False
    if len(des) == 1:
        tone = s[des[0]]
    elif len(des) == 2:
        if s[des[0]] == s[des[1]]:
            # huy dau: khong co nguyen am giua hai phim dau
            between = s[des[0] + 1:des[1]]
            if any(c in VOWELS for c in between):
                return None
            cancel = True
        else:
            # thay dau chi khi hai phim dau ke nhau (thirst, hoafs);
            # nguyen am giua hai phim dau = nhom nguyen am moi
            if des[1] != des[0] + 1:
                return None
            tone = s[des[1]]
    if not des:
        rest_str = s
    elif len(des) == 1:
        rest_str = s[:des[0]] + s[des[0] + 1:]
    else:
        rest_str = s[:des[0]] + s[des[0] + 1:des[1]] + s[des[1] + 1:]
    # d thua cho đ: hai chu d, mot la onset, mot thua
    d_positions = [k for k, c in enumerate(rest_str) if c == "d"]
    # Vi tri raw cua tung chu trong rest/body de kiem thu tu
    # dau so voi nguyen am cum + cap modifier ke nhau (v7.10).
    rest_raw = [i for i in range(len(s)) if i not in des]
    # Cap modifier aa/ee/oo/aw/ow/uw trong rest phai ke nhau
    # trong chuoi phim that: phim dau chen giua cap (asa/asw/
    # ese/oso, echo nguyen am) khong tao mu/moc, chu giu
    # nguyen (asa=\u00e1a, muon \u1ea5 go aas; asw=\u00e1w, muon
    # \u1eaf go aws).
    for k in range(len(rest_str) - 1):
        pair = rest_str[k:k + 2]
        if pair in ("aa", "ee", "oo", "aw", "ow", "uw") \
                and rest_raw[k + 1] != rest_raw[k] + 1:
            return None
    variants = [(rest_str, False, rest_raw, -1)]
    if len(d_positions) == 2:
        # v7.10: dd chi bien doi tai cho khi hai d ke nhau o
        # dau am tiet (dda=\u0111a). d...d tha tu do (dad/dadu/
        # dodori/duowngd) khong con hoi to thanh \u0111, chu
        # giu nguyen (dad, \u0111\u01b0\u01a1ngd); muon \u0111 go dd
        # dau am tiet. dadd/daddy identity (v7.11 bo escape echo).
        if d_positions == [0, 1] and rest_raw[1] == rest_raw[0] + 1:
            k = 1
            variants.append((rest_str[:k] + rest_str[k+1:], True,
                             rest_raw[:k] + rest_raw[k+1:],
                             rest_raw[k]))
    elif len(d_positions) > 2:
        return None
    for body, dd, body_raw, removed_d_raw in variants:
        p = _parse_body(body, tone, dd)
        if p is None:
            continue
        if des and not _tone_after_onset(s, des, p, body_raw,
                                         removed_d_raw):
            continue
        if cancel:
            # Huy dau doi phim: bo phim dau dau, giu phim sau lam
            # chu literal. Nucleus tuong minh + coda thi modifier
            # giu nguyen, chi dau thanh bi huy (aatss=âts,
            # tieengss=tiêngs, duowngss=dươngs, ddanss=đans);
            # khong coda giu oracle cu (caass=caas, cass=cas).
            # v6.2: co coda thi nucleus giu nguyen ke ca
            # implicit (tiecss=tiêcs, tiengss=tiêngs nhu
            # explicit tieengss); khong coda oracle cu
            # (caass=caas, cass=cas).
            if p.coda and des[1] == len(s) - 1:
                # Chi khi cap huy dau o cuoi am tiet (tiecss);
                # ss giua token (tesst=test) giu literal drop.
                out = p.output + s[des[1]]
            else:
                out = s[:des[0]] + s[des[0] + 1:]
            return _Parse(out, tone="", tone_positions=des,
                          explicit=p.explicit or (
                              bool(p.coda)
                              and des[1] == len(s) - 1),
                          complex_=p.complex,
                          kind="cancel", onset=p.onset, coda=p.coda,
                          dd=dd, rendered=p.rendered,
                          cluster=p.cluster, tone_idx=p.tone_idx)
        return _Parse(p.output, tone=tone, tone_positions=des,
                      explicit=p.explicit or dd, complex_=p.complex,
                      onset=p.onset, coda=p.coda, dd=dd,
                      rendered=p.rendered, cluster=p.cluster,
                      tone_idx=p.tone_idx)
    return None

def _parse_body(body, tone, dd):
    # body = onset + cluster(vowels/w lien tuc) + coda
    n = len(body)
    # tim vung cluster: day lien tuc gom nguyen am/w
    i0 = -1
    for i, c in enumerate(body):
        if c in VOWELS or c == "w":
            i0 = i
            break
    if i0 < 0:
        return None
    i1 = i0
    while i1 < n and body[i1] in VOWELS + "w":
        i1 += 1
    onset = body[:i0]
    cluster = body[i0:i1]
    coda = body[i1:]
    # v7.10: w sau coda khong ap nguoc len nguyen am truoc
    # (hoacw/vuonw giu nguyen chu, muon moc go aw/ow/uw ke
    # nguyen am: hoawc). w truoc nguyen am cung literal
    # (wo/woi), chi uw/ow/aw sau nguyen am moi bien doi.
    if "w" in coda or not _VOWEL_SET.isdisjoint(coda):
        return None
    # onset qu/gi: chu u/i thuoc onset, cluster bat dau sau no.
    # Tach truoc khi kiem onset hop le (q/g don khong qua duoc
    # _onset_ok voi cluster bat dau u/i): qua=qu+a, gia=gi+a,
    # giow=gi+ow, quyen=qu+yen. Cluster mot chu giu nguyen
    # (qu, gi, gif literal).
    if onset == "q" and cluster.startswith("u") and len(cluster) > 1:
        onset, cluster = "qu", cluster[1:]
    elif onset == "g" and cluster.startswith("i") and len(cluster) > 1 \
            and cluster not in ("ie", "iee", "ieu", "ieeu"):
        onset, cluster = "gi", cluster[1:]
    if onset not in ONSETS and not (dd and onset == "d"):
        return None
    gi_i = onset == "g" and cluster in ("i", "ie", "iee", "ieu",
                                        "ieeu")  # gi/gie/gieu
    if coda not in CODAS:
        return None
    info = CLUSTERS.get(cluster)
    if info is None and cluster in IMPLICIT:
        rendered, tone_idx = IMPLICIT[cluster]
        info = (rendered, tone_idx, False)
    if info is None and cluster in FREE_CLUSTER_ALIASES:
        rendered, tone_idx = FREE_CLUSTER_ALIASES[cluster]
        info = (rendered, tone_idx, True)
    if info is None:
        return None
    # v7.10: kuee khong hoan vi thanh kêu; uee chi la uê khi
    # onset dung truoc uê (huee=huê), con lai giu nguyen chu.
    rendered, tone_idx, explicit = info
    if not gi_i and not _onset_ok(onset, rendered):
        return None
    if not _coda_ok(rendered, coda):
        return None
    # khong han che dau voi coda tac: free permutation exec=ễc
    onset_out = "đ" if dd else onset
    out = onset_out + _apply_tone(rendered, tone_idx, tone) + coda
    # complex cho segment trong token dai: coda/luot/dd, dau don
    # thuan khong du (safa trong safari khong mo segment Viet)
    complex_ = bool(coda or rendered in GLIDE_NUCLEI or dd
                    or cluster == "w")
    return _Parse(out, tone=tone, explicit=explicit or dd,
                  complex_=complex_, onset=onset, coda=coda, dd=dd,
                  rendered=rendered, cluster=cluster,
                  tone_idx=tone_idx)

def _escape_parse(s):
    """Phim thoat modifier lap: canww=canw, aaa=aa, seee=see,
    aww=aw, ww=w, ddd=dd. Tra output hoac None.
    v7.11 ra loi ngam: escape chi khi cap ke nhau da that su
    bien doi tai cho (ba phim lap, ww sau nguyen am da moc).
    Bo nhanh echo cu nguyen am doi cuoi + cung nguyen am o xa
    (dataa/degree/voodoo/estee) va d...dd (dadd/daddy): cap
    doi khong he render mu/đ (data/degree/dad identity tung
    phim) nen tha phim cuoi la mat chu tu sua. Gio identity,
    muon escape that go ba phim."""
    if len(s) >= 2 and s[-1] == s[-2] and s[-1] in "aeowd":
        c = s[-1]
        if len(s) >= 3 and s[-3] == c:
            return s[:-1]  # ba phim: aaa/eee/ooo/www/ddd
        if c == "w" and len(s) >= 3 and s[-3] in VOWELS:
            return s[:-1]  # canww/aww/uww/oww
    if s == "ww":
        return "w"
    return None

def _literal_chunk(s, commit):
    """Chunk literal: identity, tru doi marker huy dau sap don o
    display; commit khoi phuc doi theo dieu kien hinh dang."""
    out = []
    i = 0
    n = len(s)
    seen_vowel = False
    while i < n:
        c = s[i]
        if c in MARKER_KEYS:
            j = i
            while j < n and s[j] == c:
                j += 1
            run = j - i
            if run >= 2 and seen_vowel:
                if run == 2 and commit and _restore_double(s, i):
                    out.append(c * 2)
                else:
                    out.append(c * (run - 1))
                i = j
                continue
            out.append(c * run)
            i = j
            continue
        if c in VOWELS:
            seen_vowel = True
        out.append(c)
        i += 1
    return "".join(out)

def _silent_e_suffix(rest):
    """rest sau doi marker co dang e cam + hau to bien to khong:
    "" (musse), s/d/ly (musses/mussed/mussely), hau to phai
    sinh ful/less/ness/ment/hood/wise/ship/dom/like (ke ca
    noi chuoi: mussefulness), digit/_/- tail (musse2/
    musse_2/musse-2), moi dang deu cho phep tail digit/_/-
    va s/ly o cho hop le (mussedly/musselessly/musses2).
    Hau to bat dau nguyen am (coffees e+es, surreal e+al,
    musseing e+ing), hau to khong bien to (mussel e+l,
    russell e+ll, possess e+ss, possession e+ssion,
    terrestrial e+strial) va er/est so sanh (lesser/lessest,
    stem lese doc le co dau) tra False de doi that van khoi
    phuc; musser/fixxer go thang ban don identity."""
    if not rest.startswith("e"):
        return False
    suffix = rest[1:]
    if not suffix or suffix[0].isdigit() or suffix[0] in "_-":
        return True

    def tail_ok(tail, words):
        if not tail or tail[0].isdigit() or tail[0] in "_-":
            return True
        for word in words:
            if tail == word:
                return True
            if tail.startswith(word) and len(tail) > len(word) \
                    and (tail[len(word)].isdigit()
                         or tail[len(word)] in "_-"):
                return True
        return False

    # Bien to don: s khong nhan tail s (possess/possession),
    # d nhan ly (mussedly). Khong co r/st: lesser/lessest.
    for core, words in (("ly", ()), ("s", ()), ("d", ("ly",))):
        if suffix.startswith(core) \
                and tail_ok(suffix[len(core):], words):
            return True
    # Phai sinh noi chuoi mot tro len, tail s/ly/digit.
    deriv = ("less", "ness", "ment", "hood", "wise", "ship",
             "like", "ful", "dom")
    rest2 = suffix
    consumed = False
    while True:
        for core in deriv:
            if rest2.startswith(core):
                rest2 = rest2[len(core):]
                consumed = True
                break
        else:
            break
    return consumed and tail_ok(rest2, ("s", "ly"))

def _restore_double(s, i):
    """Doi marker tai i (run dung 2) khoi phuc khi commit:
    ngay sau nguyen am + con nguyen am phia sau trong segment +
    chunk phu am sau nguyen am dau tien do khong bat dau ck/tch/dge.
    Ngoai le escape e cam (v5.7 muse->musse, vong 2 hau to):
    doi marker + e cam + hau to bien to (_silent_e_suffix) ma
    ban don-marker cua stem toi e cam bi doc thanh dau Viet
    (compose don-stem != display doi-stem; xet stem vi ban don
    + hau to tu no da literal, muses identity) thi doi la phim
    thoat huy dau, commit giu chu don (musse=muse, musses=
    muses, mussed=mused, mussely=musely, musse2=muse2, liffe=
    life, liffed=lifed); ban don-stem da literal (giraffe/
    masse/finesse/mousse/amusse, ke ca giraffes/masses) thi
    doi la chu doi that, van khoi phuc. Danh doi: pierre/terre
    va pierres/terres/pierre2/posse/posses chot don piere/
    tere/pieres/teres/piere2/pose/poses vi stem don bi doc
    dau; muon doi that go ba phim marker (pierrre/terrres/
    possses)."""
    if i == 0 or s[i - 1] not in VOWELS:
        return False
    rest = s[i + 2:]
    # v7.11: doi marker + s so nhieu cuoi token la chu doi
    # that (staffs/cliffs/stuffs, errs/purrs); cassn van escape.
    if rest == "s" and s[i] in "frz":
        return True
    # nguyen am dau tien phia sau
    k = 0
    while k < len(rest) and rest[k] not in VOWELS:
        k += 1
    if k >= len(rest):
        return False
    chunk = rest[k + 1:]
    if chunk.startswith("ck") or chunk.startswith("tch") \
            or chunk.startswith("dge"):
        return False
    # v6.0 escape gn (dessign -> design): doi marker sau
    # onset+nguyen am, rest la nguyen am + "gn" (onset cum
    # cua am tiet sau kieu sign) thi doi la phim thoat huy
    # dau nhu ho e cam, commit giu chu don o moi marker
    # (dessign/ressign/deffign/derrign + hau to s/ed/ing/
    # er/ment/ate...). Nguyen am tran truoc doi (assign/
    # arraign, ke ca helloassign nguyen am truoc a) van
    # khoi phuc doi that; mission/office/coffee/possible/
    # assistant khong co gn sau nguyen am dau tien nen
    # khong doi. Muon doi that go ba phim (desssign).
    if (len(rest) >= 3 and rest[0] in VOWELS
            and rest[1:3] == "gn" and i >= 2
            and s[i - 2] not in VOWELS):
        return False
    # v7.9 escape marker doi (user may that character:
    # cha+r=cha hoi, r nua huy dau thanh char, acter hien
    # character nhung space chot charracter). Doi marker
    # la phim thoat huy dau khi: (1) marker x/j, chinh ta
    # Anh khong co xx/jj giua nguyen am (luxxury/oxygen/
    # exxample/ajjax/boxxes), z giu khoi phuc (dazzle/
    # puzzle); (2) echo nguyen am + cum phu am dong am
    # tiet + stem co onset (cha+rr+acter, pre+ss+ent),
    # giu doi that messenger/arrange (ng), embarrass/
    # harassment/assassin (ss), narrative/barrage (cum
    # don), essential/essence (stem khong onset), danh
    # doi terrestrial chot terestrial; (3) cum nguyen am
    # ngay truoc doi, khong e cam/ing/echo-ng (reason/
    # season/easy/cousin/poison/thousand), giu doi that
    # earring/rearrange/mousse. Ngoai ba ho nay doi
    # marker giua nguyen am van khoi phuc doi that
    # (office/coffee/messenger/lesson/mission/different/
    # possible/traffic/classic/carry/mirror/correct/
    # current/narrative), ke ca dang mo ho basic/music/
    # direct/parent/server/discover/software ma khong
    # tu dien Anh thi khong tach duoc hai y dinh.
    if s[i] in "xj":
        return False
    if (k == 0 and rest[0] == s[i - 1] and len(chunk) >= 2
            and chunk[0] not in VOWELS
            and chunk[1] not in VOWELS
            and chunk[:2] not in ("ng", "nh", "ch", "ss",
                                  "ff", "rr", "xx", "jj")
            and any(c not in VOWELS for c in s[:i])):
        return False
    # v7.11: cum nguyen am truoc doi chi escape voi ss
    # (quarrel/squirrel/bouffant giu doi rr/ff).
    if (s[i] == "s" and i >= 2 and s[i - 2] in VOWELS
            and not _silent_e_suffix(rest) and rest != "ing"
            and not (k == 0 and rest[0] == s[i - 1]
                     and chunk.startswith("ng"))):
        return False
    if _silent_e_suffix(rest):
        # x/j doi truoc e cam: escape. zz+e+hau to la Anh
        # that (buzzed/jazzed giu doi v7.11); zz+e don van
        # escape (mazze=maze).
        if s[i] in "xj":
            return False
        if s[i] == "z" and rest == "e":
            return False
        # v7.5 oracle casse/caffe: dang hep ca+ss/ff+e cam
        # cuoi token la escape huy dau (ca+s=cá, s nua huy
        # thanh cas, +e=case), chot chu don, khong khoi
        # phuc doi. Ngoai dang hep nay doi literal van khoi
        # phuc ke ca stem CV masse/basse/carre va stem dai
        # giraffe/finesse/classes (ma tran v5.7 khoa).
        if i == 2 and rest == "e" and s[0] == "c" \
                and s[1] == "a" and s[i] in "sf":
            return False
        single = s[:i + 1] + "e"
        stem = s[:i + 2] + "e"
        if _compose_cached(single, False) \
                != _literal_chunk(stem, False):
            return False
    return True

def _marker_sites(s):
    """Site doi marker trong chunk literal: (key, display_index,
    restore_commit)."""
    sites = []
    disp = 0
    i = 0
    n = len(s)
    seen_vowel = False
    while i < n:
        c = s[i]
        if c in MARKER_KEYS:
            j = i
            while j < n and s[j] == c:
                j += 1
            run = j - i
            if run >= 2 and seen_vowel:
                sites.append((c, disp, run == 2 and _restore_double(s, i)))
                disp += run - 1
            else:
                disp += run
            i = j
        else:
            if c in VOWELS:
                seen_vowel = True
            disp += 1
            i += 1
    return sites

# ---- segment selection (DP) + compose ----

@lru_cache(maxsize=8192)
def _has_explicit_marker(sub):
    # v7.10: marker tuong minh chi cap ke nhau aa/ee/oo/dd
    # hoac w sau nguyen am (aw/ow/uw); echo a-dau-a va d...d
    # khong ke khong con la marker.
    if "dd" in sub:
        return True
    for i in range(len(sub) - 1):
        if sub[i] in "aeo" and sub[i + 1] == sub[i]:
            return True
        if sub[i] in VOWELS and sub[i + 1] == "w":
            return True
    return False

def _triple_marker_run(s):
    """Run ba phim marker tro len sau nguyen am: escape tuong minh
    ra run-1 chu literal, thang moi parse Viet (asss=ass ke ca cuoi
    am tiet Viet hop le, hasssle=hassle, stufff=stuff).
    Tra (start, end, key) cua run dau tien hoac None."""
    i = 0
    n = len(s)
    seen_vowel = False
    while i < n:
        c = s[i]
        if c in MARKER_KEYS:
            j = i
            while j < n and s[j] == c:
                j += 1
            if j - i >= 3 and seen_vowel:
                return (i, j, c)
            i = j
        else:
            if c in VOWELS:
                seen_vowel = True
            i += 1
    return None

def _weak_segment_blocked(p, raw):
    """v5.9 audit: segment yeu khong pha token dai nhieu nhom
    nguyen am. Ho o/ow/uw/w (rendered chi co o/ow/uw modifier,
    khong dd/a-mu/a-tron/e-mu) chi mo segment khi bang chung
    manh: dau+coda hoac coda ng/nh/ch. Truoc day segment yeu
    an token Anh/IT thong dung: welcome/window/winter/
    wonderful (w+nguyen am), download/shutdown (ow+coda n),
    afternoon/reboot/doodle (oo khong dau), answer/write
    (w+dau khong coda). Segment Viet manh giu nguyen:
    duowngsupport (coda ng), hoocjlesson (dau+coda c),
    coonglesson (coda ng), muownglesson; danh doi segment
    ngang/dau luot khong coda ho nay trong concat khong cach
    (tuowilesson, muowiflesson) khong mo nua, toan token
    (tuowi=tuoi, muowif=muoi) khong doi. dd don le: mien
    tru dau+luot chi khi dd ke nhau trong raw segment
    (ddoilesson mo, android d...d khong ke bi chan)."""
    mods = {c for c in p.rendered if c in "ăâêôơư"}
    if mods and mods <= {"ô", "ơ", "ư"} and \
            (not p.dd or "dd" not in raw):
        if p.tone and p.coda:
            return False
        if p.coda in ("ng", "nh", "ch"):
            return False
        return True
    if p.dd and not mods:
        if "dd" in raw:
            return False
        if p.tone and p.coda:
            return False
        if p.coda in ("ng", "nh", "ch"):
            return False
        return True
    return False

def _echo_modifier_segment(raw):
    """Modifier aa/ee/oo tao bang nguyen am + phim dau + cung
    nguyen am (bara a+r+a, coson o+s+o, charac a+r+a): bang
    chung yeu, phim dau o day thuong la phu am onset/coda cua
    am tiet Anh ke tiep (ba-ra, co-son, cha-rac). Segment dang
    nay trong token dai khong mo (cosonba, characteristically,
    moronlesson identity); toan token giu nguyen theo corpus
    basic (bara=bẩ, casa=cấ, norson=nốn la duong phim tone
    trong nucleus), segment modifier ke nhau manh giu nguyen
    (duowngsupport, nguyeenxlesson, baatslesson). Danh doi:
    concat segment echo co y (cosonba muon cốn+ba) phai go
    modifier ke nhau (coonsba)."""
    for i, c in enumerate(raw):
        if c not in "aeo":
            continue
        j = i + 1
        while j < len(raw) and raw[j] in TONE_KEYS:
            j += 1
        if j > i + 1 and j < len(raw) and raw[j] == c:
            return True
    return False

def _dd_ee_only_segment_blocked(p):
    """Rule dd/ee don le: segment marker tuong minh duy nhat la dd
    hoac ee khong mo trong token nhieu nhom nguyen am, tru khi am
    tiet phuc (dau+coda, dau+luot, coda ng/nh/ch, nucleus phuc
    iê/uyê...). Kem loai marker khac (dodori dd+oo) khong bi chan.
    address/middle/ladder/sudden/seenlesson identity;
    nguyen/tieng/dang/bien segment van mo."""
    has_e = "ê" in p.rendered
    has_other = any(c in "ăâôơư" for c in p.rendered)
    # types == {"dd"} hoac {"ê"}: marker duy nhat dd / e-mu
    if has_other or (p.dd and has_e) or (not p.dd and not has_e):
        return False
    if p.tone and p.coda:
        return False
    if p.tone and p.rendered in GLIDE_NUCLEI:
        return False
    if p.coda in ("ng", "nh", "ch"):
        return False
    if len(p.rendered) >= 2 and any(c in "ăâêôơư" for c in p.rendered):
        return False
    return True

@lru_cache(maxsize=8192)
def _candidates(s):
    """Segment Viet explicit-modifier / escape trong s.
    Tra dict start -> list (end, output, tone). Dict chi doc,
    khong caller nao sua (cache nhu candCache ben Kotlin).
    v5.3: prefix-count O(1) thay scan substring, cat candidate
    chac chan bi chan boi rule segment truoc khi parse; thu tu
    escape-truoc/chan-sau giu nguyen v5.2."""
    n = len(s)
    cand = {}
    # prefix counts: nguyen am, d, w, marker doi (span2/span3), khoa
    vow = [0] * (n + 1)
    wcnt = [0] * (n + 1)
    expcnt = [0] * (n + 1)  # cap modifier ke nhau aa/ee/oo/dd/aw/ow/uw
    lockcnt = [0] * (n + 1)
    lock_start = [False] * n
    for i, c in enumerate(s):
        vow[i + 1] = vow[i] + (c in VOWELS)
        wcnt[i + 1] = wcnt[i] + (c == "w")
        expcnt[i + 1] = expcnt[i] + (i + 1 < n and (
            (c in "aeo" and s[i + 1] == c)
            or (c == "d" and s[i + 1] == "d")
            or (c in VOWELS and s[i + 1] == "w")))
        lock_start[i] = i + 1 < n and s[i + 1] == c and c in NONMARKER_DOUBLE_LETTERS
        lockcnt[i + 1] = lockcnt[i] + lock_start[i]
    for i in range(n):
        i_vowel = s[i] in VOWELS
        in_lock = i > 0 and lock_start[i - 1]  # le=i+1: le-2<i<le
        lock_before = i >= 2 and lockcnt[i - 1] > 0  # doi khoa <= i-2
        for j in range(i + 2, min(n, i + 12) + 1):
            # escape chi tra khi hai phim cuoi bang nhau (aeowd/ww)
            if s[j - 1] == s[j - 2] and s[j - 1] in "aeowd":
                esc = _escape_parse(s[i:j])
                if esc is not None:
                    cand.setdefault(i, []).append((j, esc, ""))
                    continue
            # parse am tiet toi da 11 phim (onset 3 + cluster 4 +
            # coda 2 + dau 1 + echo 1; cluster 5 la luot khong coda)
            if j - i > 11:
                continue
            if i > 0 and i_vowel:
                continue  # segment giua token khong bat dau nguyen am
            if j < n - 1 and lock_start[j]:
                continue  # segment Viet khong dung truoc doi khoa
            if in_lock:
                continue  # candidate bat dau trong doi khoa
            # marker tuong minh trong s[i:j] (tuong duong
            # _has_explicit_marker, O(1) bang prefix count)
            if not (j - i >= 2 and expcnt[j - 1] - expcnt[i] > 0):
                continue
            if vow[j] == vow[i] and wcnt[j] == wcnt[i] \
                    and not (j - i == 2 and s[i] == "d"
                             and s[i + 1] == "d"):
                continue  # khong nguyen am/w: chi "dd" parse duoc
            p = _parse_syllable(s[i:j])
            if p is None or not p.explicit:
                continue
            # v6.8 F8: segment doi nguyen am + coda c truoc k
            # la digraph ck Anh (chaack/phaack/gieeck identity
            # nhu cook), khong giu mu roi them k literal.
            if (j < n and s[j] == "k" and p.coda == "c"
                    and (any(d in s[i:j]
                             for d in ("aa", "ee", "oo"))
                         or _echo_modifier_segment(s[i:j]))):
                continue
            # v6.8 F8: segment onset d + doi nguyen am khong
            # coda truoc d cuoi (ke ca d+dau/dau+d) khong mo:
            # daad/deed/dood/daads/daasd identity, khong
            # dad/ded/dod mot nguyen am va dd dau giu cu.
            if (j < n and p.onset == "d" and not p.coda
                    and (any(d in s[i:j]
                             for d in ("aa", "ee", "oo"))
                         or _echo_modifier_segment(s[i:j]))
                    and (s[j:] == "d"
                         or (len(s[j:]) == 2 and s[j] == "d"
                             and s[j + 1] in TONE_KEYS)
                         or (len(s[j:]) == 2
                             and s[j] in TONE_KEYS
                             and s[j + 1] == "d"))):
                continue
            # v6.2 segment truoc chunk bat dau nguyen am: am
            # tiet da khep bang coda + bang chung manh (dau
            # thanh, moc w, dd ke) thi chunk sau la tu moi
            # (nguyeenxoffice/vieetjoffice/duowngoffice/
            # tieengsoffice); aa/ee/oo ngang khong dau van
            # chan (cooperate khong thanh côperate).
            if j < n and s[j] in VOWELS and not (
                    p.coda and (p.tone or "w" in s[i:j]
                                or "dd" in s[i:j])):
                continue
            # Segment ket bang phim dau truoc chunk nguyen am:
            # phim dau co the la onset cua chunk sau
            # (duowngsupport = duowng + support, khong phai
            # duowngs + upport). Chi mo khi chunk sau co doi
            # marker Anh (office ff) chung minh bien tu:
            # tieengsoffice/nguyeenxoffice/vieetjoffice.
            if j < n and s[j] in VOWELS and p.tone \
                    and s[j - 1] == p.tone and not any(
                        s[k] == s[k + 1]
                        and s[k] in MARKER_KEYS
                        for k in range(j, min(n - 1, j + 4))):
                continue
            # v6.2 segment dd tach + nucleus implicit trong
            # token dai la duoi Anh -died (studied), khong mo
            # segment; toan token died=điê giu corpus, dd ke
            # (ddieu...) van mo.
            if not (i == 0 and j == n) and p.dd \
                    and p.cluster in IMPLICIT \
                    and "dd" not in s[i:j]:
                continue
            if not (i == 0 and j == n) \
                    and _echo_modifier_segment(s[i:j]):
                continue  # segment echo yeu khong pha token dai
            if (vow[i] > 0 or vow[n] > vow[j]) and (
                    ((p.dd or "ê" in p.rendered)
                     and _dd_ee_only_segment_blocked(p))
                    or _weak_segment_blocked(p, s[i:j])):
                continue  # segment yeu/dd/ee don le khong pha token dai
            if not p.complex and not (i == 0 and j == n):
                continue  # weak segment chi toan token
            if p.onset == "f":
                continue  # f onset chi toan token (fas), khong segment
            if i > 0 and not p.onset:
                continue  # segment giua token phai co onset
            if lock_before and not p.tone and p.coda not in (
                    "ng", "nh", "ch"):
                # sau doi khoa segment khong dau bi chan, tru
                # coda manh ng/nh/ch (v6.2 supportduowng/
                # helloduowng mo nhu windowduowng)
                continue
            cand.setdefault(i, []).append((j, p.output, p.tone))
    return cand

def _elongation_parse(s):
    """Keo dai nguyen am sau am tiet co dau thanh (v6.3 vong 2,
    user: go dajaaaaa khong ra daaaaaa co dau nang, trong khi
    ddasiii=da iii dung). Run cung mot nguyen am o cuoi token
    dai >= 2 ma tien to con lai parse dung mot am tiet co dau
    thanh (kind viet, moi modifier/coda/luot, moi vi tri phim
    dau trong tien to) thi run la keo dai: giu nguyen am tiet
    co dau + run nguyen am tran, khong hoan literal/mat dau o
    bat ky phim lap nao tu phim lap thu hai (dajaaaaa=daaaaaa
    nang, dasaaa=daaaa sac, dusuuu=duuuu sac, dysyyy=dyyyy sac,
    ddisiii=di iii sac, hoajaaa=hoaaaa nang, tansaaa=tanaaa
    sac, nguyeenxeee=nguyen eee, daasaaa=daaaa sac mu,
    taisiii=taiiii sac). Nguyen am keo dai bat ky (da iii/
    da eee), khong chi nguyen am cuoi nucleus.

    Danh doi trung gian (xung dot oracle, chot v6.3 vong 2):
    phim lap DAU tien giu oracle cu de corpus basic 0 fail --
    daja=da nang mu (modifier sau dau), casa=ca sac mu,
    dasa=da sac mu, dusu=duu sac, ddasi=dai sac (luot),
    dysy/ddisi/hoaja/tansa literal nhu cu; tu phim lap thu
    hai reinterpret toan bo run thanh keo dai, ke ca escape
    cu casaa=casa bi thay bang casaa=caaa sac. Am tiet ngang
    (ke ca mu/moc khong dau thanh) khong vao rule: escape
    daaa=daa, seee=see, aaa=aa giu nguyen. Duong phim echo
    mo (daja=da mu nang roi lap aa trung raw voi da nang+aaa)
    doc theo reinterpret keo dai cua am tiet tran; muon keo
    dai am tiet mu thi go dau sau modifier (daajaa=daa mu
    nang). Thu split run dai nhat truoc (tien to ngan nhat)
    de reinterpret thang modifier echo.

    Vong 3 thu hep: am tiet co coda thi run keo dai phai
    >= 3 moi reinterpret; run 2 co coda tra ve compose
    thuong de cuu tu Anh ascii=ascii (asc+ii), estee=este
    (est+ee). Khong coda run >= 2 nhu cu (casaa=caaa sac);
    co coda run >= 3 van keo dai (tansaaa=tanaaa sac,
    nguyeenxeee, tieengsaaa).

    Am tiet mo luot/kep (user: doajaaa=doaaaa nang, rule
    tong quat khong rieng daaaa): dau dat som/giua nucleus
    (djoa/doja) roi lap nguyen am cuoi thi nguyen am cuoi
    nucleus khong bi split run dai nhat cuop thanh keo dai
    cua am tiet don (djoaaa khong phai doaaa nang tren o).
    Split r > 2 ma prefix+v parse dung am tiet mo co dau
    nucleus tran them dung v (o->oa, u->uy, i->ie, moi
    tone/vi tri dau) thi nhuong split
    r-1: dojaaa=djoaaa=doajaaa=doaaaa nang, khoreee=
    khoeeee hoi, thusyyy=thuyyyy sac. Con lai sau nucleus
    kep van >= 2 phim lap moi nhuong; r = 2 giu doc am
    tiet don + keo dai (dojaa=doaa nang tren o, nhu
    dajaa=daaa nang). Nucleus modifier don aa/ee/oo
    (a/e/o mu, rendered 1) khong nhuong: reinterpret
    daaaaaa/casaa giu nguyen, muon keo dai mu go dau sau
    modifier (daajaa). Am tiet co coda khong nhuong
    (nguyeenxeee giu nguyen + eee)."""
    if len(s) < 4 or s[-1] not in VOWELS:
        return None
    v = s[-1]
    run = 0
    for c in reversed(s):
        if c != v:
            break
        run += 1
    if run < 2:
        return None
    for r in range(run, 1, -1):
        prefix = s[:-r]
        if len(prefix) < 2:
            break
        p = _parse_syllable(prefix)
        if p is None or not p.tone or p.kind != "viet":
            continue
        # Vong 3: co coda + run 2 khong reinterpret
        # (ascii/estee); run >= 3 moi keo dai.
        if r < 3 and p.coda:
            continue
        # Run aa/ee/oo khac nguyen am cuoi nucleus co the la
        # modifier tao nucleus kep sau dau (isee=ie sac,
        # usoo=uo sac, usee=ue sac, usaa=ua sac mu,
        # uysee=uye sac): corpus basic thang, khong keo dai
        # o split nay. Run dai hon thi split ngan hon doc
        # am tiet kep + keo dai (iseee=ie sac + ee). Run
        # cung nguyen am cuoi (dasaa) hoac run i/u/y
        # (ddasiii) va run khong tao nucleus hop le
        # (ddasee=da sac + ee) van keo dai.
        if v in "aeo" and ((p.rendered, v) in (
                ("i", "e"), ("y", "e"), ("u", "o"),
                ("u", "e"), ("u", "a"), ("uy", "e"))
                or (p.rendered == "i" and p.onset == "g"
                    and v in "ao")):
            # gi + aa/oo = gia mu/gio mu (gisaa, gisoo)
            # Chi nucleus kep implicit iê/yê/uô/uê/uâ/uyê;
            # alias luot tu do (aua=âu, oio=ôi, uwe=êu) ma
            # compose thuong tra escape literal (ausaa=ausa)
            # thi keo dai thang (ausaa=auaa sac).
            q = _parse_syllable(prefix + v * 2)
            if q is not None and q.tone and q.kind == "viet":
                continue
        # Luot/kep mo: prefix+v la am tiet mo ma nucleus
        # tran them dung v o cuoi (o->oa, u->uy, i->ie)
        # thi v dau run thuoc nucleus, khong cuop thanh
        # keo dai am tiet don (djoaaa/dojaaa). Echo/modifier
        # cung nucleus tran (iees+e=ie sac, uas+a=ua sac
        # mu) khong nhuong. Onset gi: gis+u=giu sac.
        if r > 2 and not p.coda:
            q = _parse_syllable(prefix + v)
            if q is not None and q.tone and q.kind == "viet" \
                    and not q.coda:
                plain = {"ă": "a", "â": "a", "ê": "e",
                         "ô": "o", "ơ": "o", "ư": "u"}
                pp = "".join(plain.get(c, c)
                             for c in p.rendered)
                qq = "".join(plain.get(c, c)
                             for c in q.rendered)
                if qq == pp + v or (p.onset == "g"
                        and q.onset == "gi" and qq == v
                        and v in "aouy"):
                    continue
        return p.output + v * r
    return None

def _modifier_cancel_coda_parse(s):
    """Mirror modifierCancelCodaParse (Kotlin): huy modifier
    roi go coda khong hoi chu da huy (caaac=caac, cawwn=cawn,
    hoawwc=hoawc, caaacs=caacs). v7.11: bo ho dd sau nguyen
    am (daddn/daddy identity); chi aa/ee/oo lap ba va
    aw/ow/uw (nguyen am + ww). Repeat w/d sau coda cua am
    tiet da co modifier do (cawn+w, ddand+d) la phim huy."""
    if len(s) >= 4 and s[-1] in "wd":
        prefix = s[:-1]
        p = _parse_syllable(prefix)
        if p is not None and p.coda and (
                (s[-1] == "w" and any(c in "ăơư" for c in p.rendered))
                or (s[-1] == "d" and p.dd)):
            return prefix
    for i in range(3, len(s)):
        suffix = s[i:]
        if len(suffix) > 3 or any(c in VOWELS or c == "w"
                                  for c in suffix):
            continue
        prefix = s[:i]
        if not any(c in VOWELS for c in prefix):
            continue
        esc = _escape_parse(prefix)
        if esc is None:
            continue
        family = (
            (len(prefix) >= 3 and prefix[-1] in "aeo"
             and prefix[-2] == prefix[-1]
             and prefix[-3] == prefix[-1])
            or (prefix.endswith("ww") and len(prefix) >= 3
                and prefix[-3] in VOWELS))
        if not family:
            continue
        if _compose_cached(prefix, False) != esc:
            continue
        return esc + suffix
    return None

def _compose_lower(s, commit):
    if not s:
        return s
    if not (s.isascii() and s.isalpha() and s.islower()):
        return _literal_chunk(s, commit)
    elong = _elongation_parse(s)
    if elong is not None:
        return elong
    mcc = _modifier_cancel_coda_parse(s)
    if mcc is not None:
        return mcc
    # dd + phim dau cho nguyen am (ddxa=da~): onset dd da render
    # đ o phim truoc, phim dau chua co nguyen am de gan thi giu
    # đ + phim dau literal (đx), khong un-render thanh ddx roi
    # render lai khi nguyen am toi. Chi dau token: segment dd
    # sau dau literal (lessonddxa) van identity nhu cu.
    if len(s) > 2 and s[:2] == "dd" and all(c in TONE_KEYS
                                            for c in s[2:]):
        return "đ" + s[2:]
    # v6.2: z cuoi token go dau ca khi DP segment se an tien
    # to truoc (dduowisz=đươi, dduowusz=đươu; truoc day
    # segment dduo=đuô + wisz literal). Chi khi toan tien to
    # la mot am tiet co dau; z giua token khong vao day.
    if len(s) >= 2 and s[-1] == "z":
        p = _parse_syllable(s[:-1])
        if p is not None and p.tone:
            return ("đ" if p.dd else p.onset) + p.rendered + p.coda
    esc = _triple_marker_run(s)
    if esc is not None:
        i, j, c = esc
        if not _has_explicit_marker(s):
            return _literal_chunk(s, commit)
        # segment explicit truoc/sau run van doc Viet, run escape
        # ra run-1 chu literal (duowngsss=dươngss)
        # v7.11: duoi cap modifier don le (cofffee/asssee)
        # giu literal nhu segment token dai, khong thanh ê.
        tail = s[j:]
        tail_out = tail if tail in ("aa", "ee", "oo", "aw",
                                    "ow", "uw") else \
            _compose_lower(tail, commit)
        return (_compose_lower(s[:i], commit) + c * (j - i - 1)
                + tail_out)
    cand = _candidates(s)
    n = len(s)
    vow = [0] * (n + 1)
    for i, c in enumerate(s):
        vow[i + 1] = vow[i] + (c in VOWELS)
    max_cand_start = max(cand) if cand else -1
    # DP tren cac vi tri: 0, dau/cuoi candidate, n
    positions = {0, n}
    for i, lst in cand.items():
        positions.add(i)
        for j, _, _ in lst:
            positions.add(j)
    positions = sorted(positions)
    # DP day du O(P^2), predecessor pointer (khong copy segment list)
    dp = {0: ((0, 0, 0), None, None)}
    for pos in positions:
        if pos not in dp:
            continue
        (cov, neg_cand, neg_seg), _, _ = dp[pos]
        # literal chunk truoc pos (de kiem tra nguyen am truoc candidate)
        prev_seg = dp[pos][2]
        for nxt in positions:
            if nxt <= pos:
                continue
            key = (cov, neg_cand, neg_seg - 1)
            if nxt not in dp or key > dp[nxt][0]:
                dp[nxt] = (key, pos, ("lit", pos, nxt))
        for j, out, tone in cand.get(pos, []):
            if prev_seg is not None and prev_seg[0] == "lit":
                if vow[prev_seg[2]] == vow[prev_seg[1]]:
                    continue
            if j < n and vow[n] == vow[j] and max_cand_start < j:
                continue
            key = (cov + (j - pos), neg_cand - 1, neg_seg - 1)
            if j not in dp or key > dp[j][0]:
                dp[j] = (key, pos, ("viet", pos, j, out))
    segs = []
    pos = n
    while pos > 0:
        _, prev, seg = dp[pos]
        segs.append(seg)
        pos = prev
    segs.reverse()
    cov = dp[n][0][0]
    if cov == 0:
        # toan token mot am tiet Viet (dau/plain/huy/z-escape)
        p = _parse_syllable(s)
        if p is not None and p.kind == "cancel":
            if p.coda:
                return p.output
            return _literal_chunk(s, commit)
        whole = _whole_token(s)
        if whole is not None:
            return whole
        return _literal_chunk(s, commit)
    out = []
    lit_start = None
    lit_end = None
    for seg in segs:
        if seg[0] == "lit":
            # Gop lit ke nhau truoc _literal_chunk: DP cat lit
            # tuy y theo vi tri candidate, cat giua doi marker
            # (of|fice) lam mat khoi phuc doi khi chot
            # (nguyeenxoffice chot nguyễnofice thay office).
            if lit_start is None:
                lit_start = seg[1]
            lit_end = seg[2]
            continue
        if lit_start is not None:
            out.append(_literal_chunk(s[lit_start:lit_end],
                                      commit))
            lit_start = lit_end = None
        out.append(seg[3])
    if lit_start is not None:
        out.append(_literal_chunk(s[lit_start:lit_end], commit))
    return "".join(out)

def _whole_token(s):
    # z cuoi token go dau thanh: casz=ca, testz=tet, luxz=lu,
    # tieengsz=tieng. z giua token la chu literal (horizon,
    # freeze, caszebra identity) vi raw mang z, compose doc
    # ca token; muon z literal cuoi token thi zz (hertzz=hertz).
    if len(s) >= 2 and s[-1] == "z":
        p = _parse_syllable(s[:-1])
        if p is not None and p.tone:
            return ("đ" if p.dd else p.onset) + p.rendered + p.coda
    p = _parse_syllable(s)
    if p is not None:
        return p.output
    if len(s) >= 2 and s[-1] == s[-2] and s[-1] in "aeowd":
        esc = _escape_parse(s)
        if esc is not None:
            return esc
    # keo dai: am tiet Viet + chu lap cuoi (chusii, vuowfnn)
    for k in range(len(s) - 1, 1, -1):
        suffix = s[k:]
        if len(set(suffix)) == 1 and suffix[0] == s[k - 1]:
            p = _parse_syllable(s[:k])
            if p is not None and (p.tone or p.explicit):
                return p.output + suffix
    return None

def _apply_case(raw, result_lower):
    if result_lower == raw.lower():
        return raw
    if raw.isupper():
        return result_lower.upper()
    if raw[:1].isupper():
        return result_lower[:1].upper() + result_lower[1:]
    return result_lower

@lru_cache(maxsize=8192)
def _compose_cached(s, commit):
    return _compose_lower(s, commit)

# ---- display on dinh chong flicker (chi compose, khong commit) ----
_TONED_CHARS = frozenset(
    ch for tones in TONE_TABLE.values() for ch in tones[1:])
_MODIFIER_CHARS = frozenset("ăâêôơưđ")
# Hau to hoan thien am tiet: moc w, coda-prefix h/g/ng/nh/ch,
# phim dau, va cac cap w/h/gw + dau (thuwong+wf, dduyc+hs).
_COMPLETABLE_SUFFIXES = (
    ["w", "h", "s", "f", "r", "x", "j", "g", "ng", "nh", "ch", "gw"]
    + ["w" + t for t in TONE_KEYS]
    + ["h" + t for t in TONE_KEYS]
    + ["gw" + t for t in TONE_KEYS])
_ONSET_TAILS = frozenset(
    ["ch", "gh", "kh", "ng", "ngh", "nh", "ph", "qu", "th", "tr",
     "gi"])

def _toned_count(s):
    return sum(c in _TONED_CHARS for c in s)

def _accented(s):
    return any(c in _TONED_CHARS or c in _MODIFIER_CHARS for c in s)

def _completable_partial(s, plen, cp, tail):
    """s con duong hoan thien thanh am tiet Viet (parse toan token
    voi hau to ngan) hoac segment explicit + onset cho nguyen am
    (nguyeenxl+e=nguyenle co dau). Token literal het duong Viet
    (push/wish/bandwidth/reject/params) tra False."""
    for sfx in _COMPLETABLE_SUFFIXES:
        if len(s) + len(sfx) > 14:
            continue
        p = _parse_syllable(s + sfx)
        if p is not None and p.kind != "cancel" \
                and _accented(p.output):
            return True
    if plen >= 5 and len(s) <= 16 and len(tail) <= 2 \
            and tail.isalpha() \
            and not any(c in VOWELS or c in MARKER_KEYS for c in tail):
        pp = _parse_syllable(s[:plen])
        onset_tail = tail in _ONSET_TAILS or (
            len(tail) == 1 and (tail in "bdfgklqrvx" or plen >= 6))
        if onset_tail and pp is not None and pp.explicit \
                and _compose_cached(s + "e", False).startswith(cp):
            return True
    return False

@lru_cache(maxsize=8192)
def _stable_display_lower(s):
    base = _compose_cached(s, False)
    if len(s) >= 2 and s[-1] == s[-2] and s[-1] in MARKER_KEYS:
        # Doi phim marker cuoi la huy dau co chu y (canss=cans,
        # caanss=câns, caass=caas): khong cuu flicker hoi dau
        # cua tien to (cán/cấn) thanh cáns/cấns.
        return base
    if len(s) > 48 or not (s.isascii() and s.isalpha()
                           and s.islower()):
        return base
    # v6.8 F8: d + doi nguyen am + d cuoi (daad/deed/dood/
    # dieed, ke ca dau ke d) identity, khong cuu flicker
    # da/dê/dô + d du daad+ng con duong thanh dang.
    core = s
    if len(core) >= 2 and core[-1] in TONE_KEYS \
            and core[-2] == "d":
        core = core[:-2]
    elif len(core) >= 2 and core[-1] == "d" \
            and core[-2] in TONE_KEYS:
        core = core[:-2]
    elif core.endswith("d"):
        core = core[:-1]
    if (len(core) >= 3 and core[0] == "d"
            and core[-2:] in ("aa", "ee", "oo")
            and all(c in VOWELS for c in core[1:-2])):
        return base
    if base != s and (_toned_count(base) > 0
                      or not any(c in TONE_KEYS for c in s)):
        # Base da co dau thanh (hoac khong phim dau de mat): chi
        # can cuu ca base mat dau thanh du raw co phim dau
        # (dduwso base duso mat sac -> giu duo co sac).
        return base
    for plen in range(len(s) - 1, 0, -1):
        if len(s) - plen > 3:
            continue
        cp = _stable_display_lower(s[:plen])
        if not _accented(cp):
            continue
        tail = s[plen:]
        if _completable_partial(s, plen, cp, tail):
            cand = cp + tail
            if base == s or _toned_count(cand) > _toned_count(base):
                return cand
    return base

def compose(raw):
    """Dang hien thi tung phim = dang chot o bien (v7.10):
    chu doi Anh that hien du doi ngay tren man hinh
    (office/coffee), escape huy dau hien chu don da thoat
    (casse=case), commit khong con khac display. Ham noi bo
    _stable_display_lower/_compose_cached(commit=False) chi
    la buoc trung gian cua compose_for_commit."""
    return compose_for_commit(raw)


def _restore_only_diff(commit, display):
    """commit -> display bang cach xoa chu thu hai cua cap
    marker doi (office -> ofice), khong doi chu nao khac."""
    # DP nho: (i, j) commit[:i] khop display[:j]
    seen = {(0, 0)}
    frontier = [(0, 0)]
    while frontier:
        i, j = frontier.pop()
        if (i, j) == (len(commit), len(display)):
            return True
        nxt = []
        if i < len(commit) and j < len(display) \
                and commit[i] == display[j]:
            nxt.append((i + 1, j + 1))
        if i > 0 and i < len(commit) \
                and commit[i] == commit[i - 1] \
                and commit[i] in MARKER_KEYS:
            nxt.append((i + 1, j))
        for state in nxt:
            if state not in seen:
                seen.add(state)
                frontier.append(state)
    return False

def compose_for_commit(raw):
    if not raw:
        return raw
    try:
        lower = raw.lower()
        commit = _compose_cached(lower, True)
        display = _stable_display_lower(lower)
        if commit != display:
            # v7.5: chot dung chu tren man hinh, khac biet
            # duy nhat duoc phep la khoi phuc doi marker
            # literal user go that (office hien ofice chot
            # office, coffee/messenger tuong tu). Doi escape
            # huy dau thi _restore_double tra False nen
            # commit = display (casse->case, caffe->cafe,
            # dessign->design), khong tu them dau/chu khac.
            restores = sum(1 for _k, _i, r in _marker_sites(lower)
                           if r)
            if len(commit) - len(display) != restores or \
                    not _restore_only_diff(commit, display):
                commit = display
        return _apply_case(raw, commit)
    except Exception:
        return raw

def collapse_literal_tail(raw, for_commit=False):
    if not raw:
        return raw
    s = raw.lower()
    # bo phim thoat modifier trong duoi: canww->canw, aaa->aa
    # (v7.11: dataabase/daddbase identity, khong mat chu)
    out = []
    i = 0
    while i < len(s):
        # escape segment dai nhat bat dau tai i (toi 12 ky tu)
        hit = None
        for j in range(min(len(s), i + 12), i + 1, -1):
            if s[j - 1] != s[j - 2] or s[j - 1] not in "aeowd":
                continue
            esc = _escape_parse(s[i:j])
            if esc is not None:
                hit = (j, esc)
                break
        if hit:
            out.append(hit[1])
            i = hit[0]
        else:
            out.append(s[i])
            i += 1
    return _apply_case(raw, _literal_chunk("".join(out), for_commit))

def backspace(raw):
    return raw[:-1]

def remove_tone(raw):
    s = raw.lower()
    p = _parse_syllable(s)
    if p is None or not p.tone or not p.tone_positions:
        return None
    drop = set(p.tone_positions)
    return "".join(c for i, c in enumerate(raw) if i not in drop)

def find_tone_key_index(raw):
    p = _parse_syllable(raw.lower())
    if p is None or not p.tone_positions:
        return -1
    return p.tone_positions[-1]

def is_clean_syllable(raw):
    if not raw:
        return False
    p = _parse_syllable(raw.lower())
    return p is not None and p.kind == "viet"

def is_literal_token(raw):
    if not raw:
        return False
    if _parse_syllable(raw.lower()) is not None:
        return False
    cand = _candidates(raw.lower())
    # co segment Viet explicit phuc trong token -> khong literal thang
    for i, lst in cand.items():
        for j, out, tone in lst:
            if j - i >= 3:
                return False
    return True

def should_resume_telex_after_backspace(raw, key):
    if not raw:
        return True
    if not is_literal_token(raw):
        return True
    if key in ("z", "Z"):
        candidate = remove_tone(raw) or (raw + key)
    else:
        candidate = raw + key
    return compose(candidate) != candidate

def tone_cancel_sessions(raw):
    s = raw.lower()
    return [[key, idx, restore, restore]
            for key, idx, restore in _marker_sites(s)]

def is_tone_cancel_proven_double(raw):
    sites = _marker_sites(raw.lower())
    return bool(sites) and sites[-1][2]

def is_tone_cancel_literal_tail(raw):
    sites = _marker_sites(raw.lower())
    return bool(sites) and not sites[-1][2]

def is_tone_cancel_pending_single(raw):
    s = raw.lower()
    sites = _marker_sites(s)
    if not sites:
        return False
    # site cuoi chua khoi phuc va duoi sau site ngan (dang go do)
    return not sites[-1][2]

def tone_cancel_display_index(raw, key):
    k = key.lower()
    if k not in MARKER_KEYS and k not in "aeowd":
        return -1
    cand = (raw + key).lower()
    if k in MARKER_KEYS:
        sites = _marker_sites(cand)
        # site moi o cuoi buffer
        for site_key, idx, _ in sites:
            if site_key == k and cand.endswith(k * 2):
                return idx
        return -1
    esc = _escape_parse(cand)
    if esc is not None and cand.endswith(k * 2):
        return len(compose(cand)) - 1
    return -1

def has_escape_canonical_segment(raw):
    s = raw.lower()
    if _marker_sites(s):
        return True
    cand = _candidates(s)
    return any(j - i >= 3 for i, lst in cand.items()
               for j, _, _ in lst)

def compose_after_escape_boundary(raw, boundary, for_commit):
    if boundary <= 0 or boundary >= len(raw):
        return None
    return compose_for_commit(raw) if for_commit else compose(raw)

def prefix_commit_for_display_prefix(commit_full, target, display_full=""):
    for length in range(len(commit_full), -1, -1):
        prefix = commit_full[:length]
        if prefix != target and compose(prefix) == target:
            return prefix
    if display_full and commit_full \
            and commit_full[-1] == display_full[-1]:
        return commit_full[:-1]
    return target

def should_carry_z_as_segment_onset(raw):
    return False

def is_escape_repeat_literal(word, key):
    return key.lower() == "w" and bool(word) \
        and word[-1].lower() == "w" \
        and compose(word + key) == word

_TONE_REVERSE = {}
for _base, _tones in TONE_TABLE.items():
    for _i, _ch in enumerate(_tones):
        _TONE_REVERSE[_ch] = (_base, _i)

def readopt_buffer(word, key):
    if not word or len(word) > 10:
        return None
    key_lower = key.lower()
    if key_lower not in "sfrxjzwaeod":
        return None
    if any(not c.isalpha() for c in word):
        return None
    lower = word.lower()
    for i in range(1, len(lower)):
        if lower[i] == lower[i-1] and lower[i] in TONE_KEYS:
            return None
    raw_lower = []
    existing_tone = ""
    for c in lower:
        if c == "đ":
            raw_lower.append("dd")
        elif "a" <= c <= "z":
            raw_lower.append(c)
        elif c in _TONE_REVERSE:
            base, tone = _TONE_REVERSE[c]
            mapped = {"ă": "aw", "â": "aa", "ê": "ee", "ô": "oo",
                      "ơ": "ow", "ư": "uw"}.get(base, base)
            if tone > 0:
                existing_tone = "sfrxj"[tone - 1]
                mapped += existing_tone
            raw_lower.append(mapped)
        else:
            return None
    raw_lower = "".join(raw_lower)
    all_upper = word.isupper()
    if all_upper:
        cased = raw_lower.upper()
    elif word[:1].isupper() and word[1:].islower():
        cased = raw_lower[:1].upper() + raw_lower[1:]
    elif word.islower():
        cased = raw_lower
    else:
        return None
    plain_ascii = all(c.isascii() for c in word)
    if not plain_ascii and compose(cased) != word:
        return None
    key_cased = key.upper() if all_upper else key
    if key_lower == "z":
        raw_after = remove_tone(cased)
        if raw_after is None:
            return None
    elif existing_tone and key_lower in TONE_KEYS:
        # v6.2: chu da co dau, phim dau moi THAY dau cu nhu
        # trong buffer (ám+f=àm, tiếng+f=tièng, nguyễn+f=
        # nguyền, việt+s=viết, đổi+r=đôi cung dau thi huy).
        # Ban cu noi phim moi sau raw chua dau cu nam giua
        # (asm+f, tieesng+f) thanh literal. Raw sau = raw
        # bo phim dau cu + phim moi o cuoi.
        base_raw = remove_tone(cased)
        if base_raw is None:
            return None
        raw_after = (base_raw if key_lower == existing_tone
                     else base_raw + key_cased)
    else:
        raw_after = cased + key_cased
    result = compose(raw_after)
    if result == word or result == word + key \
            or (key_lower != "z" and result == raw_after
                and not (existing_tone
                         and key_lower == existing_tone)) \
            or len(result) < len(word):
        return None
    return raw_after

# stubs tuong thich suite cu (chi import, khong assert truc tiep)
def _vowel_groups(text):
    groups = []
    i = 0
    while i < len(text):
        if text[i] in VOWELS:
            j = i
            while j < len(text) and text[j] in VOWELS:
                j += 1
            groups.append(text[i:j])
            i = j
        else:
            i += 1
    return groups

def _dp_segment_score(seg):
    return (0, 0, 0, 0, 0, 0, 0, 0, 0)

def _segment_evidence_rank(seg):
    return 0

def _segment_exact(text, right_context=False):
    p = _parse_syllable(text)
    if p is not None:
        return ("viet", 5, "modifier" if p.explicit else "plain", False)
    return ("plain", 0, "plain", False)

MAX_COMPOSING_RAW = 48

def overflow_split(raw):
    """Diem cat buffer tran 48 (v6.2): chi cat khi dang chot
    va dang hien thi cua tien to + duoi ghep lai dung bang
    cua toan chuoi — cat giua echo/segment lam mat chu
    (nguyeenxhello lap: cat cu ...nguyeenxhe nuot e thanh
    nguyễnh) bi loai boi dang thuc ghep. Tien to phai da
    compose khac raw (co segment Viet) de token Anh dai
    giu duong duoi literal, khong cat roi Telex an duoi
    (accessibilities...tions). Duoi bat dau phu am de
    segment sau compose tiep nhu token moi."""
    s = raw.lower()
    if len(s) <= MAX_COMPOSING_RAW:
        return -1
    whole_commit = _compose_cached(s, True)
    whole_display = _stable_display_lower(s)
    # Hai luot: uu tien diem cat ma duoi da compose khac raw
    # (segment moi da hinh thanh, on dinh khi go tiep:
    # nguyeenx*6+n cat 40 duoi nguyeenxn -> nguyen n, khong
    # cat 46 duoi nxn literal lam segment sau khong bao gio
    # ghep lai duoc). Luot hai giu rule ghep dang thuc cu.
    for require_tail_segment in (True, False):
        for cut in range(len(s) - 2, 15, -1):
            prefix, tail = s[:cut], s[cut:]
            if tail[0] in VOWELS:
                continue
            prefix_commit = _compose_cached(prefix, True)
            if prefix_commit == prefix:
                continue
            tail_commit = _compose_cached(tail, True)
            if require_tail_segment and tail_commit == tail:
                continue
            if prefix_commit + tail_commit != whole_commit:
                continue
            if _stable_display_lower(prefix) \
                    + _stable_display_lower(tail) != whole_display:
                continue
            return cut
    return -1

class KeyboardSim:
    """Mo phong Service: buffer tho + text da chot, tran buffer 48.
    Backspace xoa dung 1 ky tu HIEN THI (invariant v5.1 cua
    Service backspaceTelexBuffer), khoa literal tien to hien thi
    con lai + nho dang chot cua tien to do (office DEL ra ofic,
    chot offic; DEL tiep ofi/of/o/'' khong DEL no-op); go lai
    dung duoi hien thi da xoa thi khoi phuc snapshot nhu go
    thang (office/mission/coffee/affuck/database)."""
    def __init__(self):
        self.buffer = ""
        self.committed = ""
        self._history = []
        self._locked = None      # display prefix sau backspace
        self._del = None         # [buffer, commit, deleted_tail, typed, disp]

    @property
    def composing(self):
        return self.buffer

    @property
    def literal_tail(self):
        # API cu suite v4.2: dang khoa literal sau backspace.
        return self._locked is not None

    def _commit_word(self):
        # API cu suite v5.1: dang chot cua buffer hien tai.
        if self._locked is not None:
            typed = self._del[3] if self._del else ""
            return self._commit_prefix(
                len(self._locked) + len(typed))
        return compose_for_commit(self.buffer)

    def display(self):
        if self._locked is not None:
            typed = self._del[3] if self._del else ""
            return self.committed + self._locked + typed
        return self.committed + compose(self.buffer)

    def _commit_prefix(self, disp_len):
        # v7.10: dang chot = dang hien thi (office hien du
        # doi, DEL ra offic chot offic), khong cong chu nao
        # o bien commit.
        typed = self._del[3] if self._del else ""
        return ((self._locked or "") + typed)[:disp_len]

    def press(self, ch):
        if self._del is not None:
            tail = self._del[2]
            typed = self._del[3]
            if tail.startswith(typed + ch):
                typed += ch
                self._del[3] = typed
                if typed == tail:
                    self.buffer = self._del[0]
                    self._locked = None
                    self._del = None
                return self.display()
            # go khac: buffer la tien to khoa + phan da go + phim moi
            self.buffer = (self._locked or "") + typed + ch
            self._locked = None
            self._del = None
            return self.display()
        self.buffer += ch
        if len(self.buffer) > MAX_COMPOSING_RAW:
            # Cat tai bien segment Viet hoan chinh neu co
            # (nguyeenx lap khong mat compose segment sau);
            # khong co bien an toan giu cat cu.
            cut = overflow_split(self.buffer)
            if cut <= 0:
                cut = len(self.buffer) - 16
            prefix, self.buffer = self.buffer[:cut], self.buffer[cut:]
            out = compose_for_commit(prefix)
            self.committed += out
            self._history.append((prefix, out, ""))
        return self.display()

    def type(self, text):
        for ch in text:
            self.press(ch)
        return self.display()

    def _commit(self, sep):
        if self._locked is not None:
            typed = self._del[3] if self._del else ""
            out = self._commit_prefix(len(self._locked) + len(typed))
            raw = self._del[0] if not self._del[2][len(typed):] else out
        else:
            out = compose_for_commit(self.buffer)
            raw = self.buffer
        self._history.append((raw, out, sep))
        self.committed += out + sep
        self.buffer = ""
        self._locked = None
        self._del = None
        return self.display()

    def space(self):
        return self._commit(" ")

    def punct(self, ch="."):
        return self._commit(ch)

    def enter_committext(self):
        return self._commit("\n")

    def backspace_key(self):
        if self._del is not None and self._del[3]:
            # xoa ky tu vua go lai, chua dong vao tien to khoa
            self._del[3] = self._del[3][:-1]
            return self.display()
        if self._locked:
            self._del[2] = self._locked[-1] + self._del[2]
            self._locked = self._locked[:-1]
            self.buffer = self._locked
            if not self._locked:
                # Xoa het chu hien thi: token da het, bo
                # snapshot de go lai dung chuoi phim nhu token
                # moi (access xoa het go lai access ra acces/
                # chot acces nhu go thang, stuff ra stuf; ban
                # cu khoi phuc snapshot o phim thu 5 roi phim
                # thu 6 thanh accesss/stufff chot doi).
                self._locked = None
                self._del = None
                self.buffer = ""
            return self.display()
        if self._locked is not None:
            # da xoa het token: DEL tiep xoa text da chot truoc do
            self._locked = None
            self._del = None
            self.buffer = ""
        elif self.buffer:
            disp = compose(self.buffer)
            if not disp:
                self.buffer = ""
                return self.display()
            self._del = [self.buffer, compose_for_commit(self.buffer),
                         disp[-1], "", disp]
            self._locked = disp[:-1]
            self.buffer = self._locked
            if not self._locked:
                self._locked = None
                self._del = None
                self.buffer = ""
            return self.display()
        if self._history:
            raw, out, sep = self._history.pop()
            tail = out + sep
            if self.committed.endswith(tail):
                self.committed = self.committed[:-len(tail)]
            self.buffer = raw
            self._locked = None
            self._del = None
        elif self.committed:
            self.committed = self.committed[:-1]
        return self.display()

def run_seq(seq):
    kb = KeyboardSim()
    for ch in seq:
        if ch == "B":
            kb.backspace_key()
        elif ch == " ":
            kb.space()
        elif ch == "\n":
            kb.enter_committext()
        else:
            kb.press(ch)
    return kb.display()

if __name__ == "__main__":
    import sys
    for raw in sys.argv[1:]:
        print(raw, compose(raw), compose_for_commit(raw))
