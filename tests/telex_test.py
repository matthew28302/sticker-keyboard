# -*- coding: utf-8 -*-
"""
Port Python trung thực của TelexEngine.kt (máy trạng thái replay
từng phím thô: dấu thanh là trạng thái riêng của âm tiết, thả dấu tự do
mọi vị trí như Gboard/Laban/UniKey) + mô phỏng phím của
StickerKeyboardService.kt (append buffer, z gỡ dấu qua remove_tone).

Chạy:  python3 tests/telex_test.py   (thoát 0 khi tất cả pass)

Hồi quy lỗi user báo trên máy thật v2.3 (Zalo):
- Gõ "Chúi": chu+s=chú, +i=chúi, +i nữa v2.3 vỡ thành "Chusii" mất
  dấu/chữ s hiện lại. Kỳ vọng v2.4: chúi giữ dấu, chữ i thừa hiện
  nguyên văn ở đuôi: chusii=chúii, chusiii=chúiii (không sinh rác thô).
- Gõ "vườn": v2.3 hiện "vuờn" rồi "vuowfnnn" thô. Kỳ vọng v2.4: mọi
  thứ tự hợp lệ vuownf/vuwownf/vuonwf/vuwonwf/vuowfn/vufown đều vườn;
  phím n thừa hiện ở đuôi: vuowfnnn=vườnnn.

Quy tắc từ 18/12/2026 (user chốt 16:12 "gõ tiếng việt thì chỉ là
tiếng việt thôi"): KHÔNG từ điển tiếng Anh, không khóa từng từ,
không kiểu hoa là tín hiệu Anh. Chuỗi Telex hợp lệ luôn ra tiếng
Việt ổn định (ddos=đó, lux=lũ, beef=bề, door=dổ, test=tét, has=há,
down=dơn, DDOS=ĐÓ); chỉ cấu trúc không thể là một âm tiết Việt mới
literal (access/server/coffee/case/cafe/class/book). Đường thoát
Anh chủ ý: đúp phím dấu hủy dấu (hass=has, tesst=test, luxx=lux),
đúp phím mũ/móc hủy mũ (beeef=beef, dowwn=down, wwas=was), ddd hủy
đ (dddos=ddos), z gỡ dấu (casz=ca). Không công tắc cài đặt Anh/Việt.
"""
import sys

TONE_KEYS = set("sfrxj")
TONE_TABLE = {
    'a': "aáàảãạ", 'ă': "ăắằẳẵặ", 'â': "âấầẩẫậ",
    'e': "eéèẻẽẹ", 'ê': "êếềểễệ", 'i': "iíìỉĩị",
    'o': "oóòỏõọ", 'ô': "ôốồổỗộ", 'ơ': "ơớờởỡợ",
    'u': "uúùủũụ", 'ư': "ưứừửữự", 'y': "yýỳỷỹỵ",
}
ONSET_PREFIXES = {
    "b", "c", "ch", "d", "dd", "f", "g", "gh", "h", "k", "kh",
    "l", "m", "n", "ng", "ngh", "nh", "p", "ph", "q", "r", "s",
    "t", "th", "tr", "v", "x",
}
VALID_CODAS = {"c", "ch", "m", "n", "ng", "nh", "p", "t"}
VOWEL_CLUSTERS = {
    "a", "e", "i", "o", "u", "y", "w",
    "aa", "ee", "oo", "aw", "ow", "uw", "wa", "wo", "wi", "wu",
    "ai", "ao", "au", "ay", "eo", "eu", "ia", "ie", "iu", "oa", "oe", "oi",
    "ua", "ue", "ui", "uo", "uy", "ye",
    "aai", "aao", "aau", "aay", "eeo", "eeu", "iee", "yee", "ieu", "yeu",
    "uye", "uyee",
    "uoi", "oai", "oay", "uay", "uya", "oeo", "ooi", "ieeu", "yeeu",
    "uee", "uoo", "uooi", "uaay",  # đệm u + gấp đôi: thuế/luôn/tuổi/khuấy
    "uau", "oau",
    "uow", "uwo", "wuo", "uwa", "uaw", "wua", "owi", "uwi", "uwu",
    "oaw", "owa",  # oa + w moc thanh oa breve (hoac/xoan/ngoac)
    "oiw", "uiw", "uoiw", "uwoi", "uowi", "uowu", "uwou", "owu",
}
CLUSTER_PREFIXES = set()
for _c in VOWEL_CLUSTERS:
    for _i in range(1, len(_c)):
        CLUSTER_PREFIXES.add(_c[:_i])
CANCEL_PAIRS = {"aa", "ee", "oo", "aw", "ow", "uw"}
# Cum duoi luot/mo chi dung am tiet mo (v4.8, user bao afuck:
# au + c thanh auc khong phai am tiet Viet, dau nha ngay o c).
# oa/oe/oaw/ie/ye/ue/uo/uow/uye dong duoc; uy chi dong
# nh/ch/t/p (huynh/quyt) xet rieng o _is_impossible_vietnamese.
OPEN_ONLY_CLUSTERS = {
    "ai", "ao", "au", "ay", "eo", "ia", "iu", "oi", "ui", "ua",
    "wa", "wi", "wu",
    "aai", "aao", "aau", "aay", "eeo", "eeu", "ieu", "yeu",
    "uoi", "oai", "oay", "uay", "uya", "oeo", "ooi",
    "ieeu", "yeeu", "uooi", "uaay", "uau", "oau",
    "uwa", "uaw", "wua", "owi", "uwi", "uwu",
    "oiw", "uiw", "uoiw", "uwoi", "uowi", "uowu", "uwou", "owu",
}
def _tone_index(k):
    return {'s': 1, 'f': 2, 'r': 3, 'x': 4, 'j': 5}.get(k, 0)


def _is_vowel(c):
    return c in "aeiouy"


class _State:
    def __init__(self):
        self.onset = ""
        self.onset_cancelled = False
        self.vowel = ""
        self.cluster_cancelled = False
        self.coda = ""
        self.tone = 0
        self.tone_key = ""
        self.tone_cancelled_by = ""
        self.tone_indices = []
        self.suffix = ""
        self.literal = None


def _eff_cluster(st):
    v = st.vowel
    if st.onset == "g" and v.startswith("i") and len(v) >= 2:
        return v[1:]
    if st.onset == "q" and v.startswith("u") and len(v) >= 2:
        return v[1:]
    return v


def _eff_onset(st):
    if st.onset == "dd":
        return "dd" if st.onset_cancelled else "đ"
    if st.onset == "g" and st.vowel.startswith("i") and len(st.vowel) >= 2:
        return "gi"
    if st.onset == "q" and st.vowel.startswith("u") and len(st.vowel) >= 2:
        return "qu"
    return st.onset


def _eff_of(onset, cand):
    if onset == "g" and cand.startswith("i") and len(cand) >= 2:
        return cand[1:]
    if onset == "q" and cand.startswith("u") and len(cand) >= 2:
        return cand[1:]
    return cand



def _modifier_rest_completes(text, idx, coda, allow_coda):
    """Mirror modifierRestCompletesSyllable (v4.3): phan con
    lai sau phim gap doi muon chi gom phim dau (dat/thay/dup
    huy), phim d cua d muon, phu am cuoi va mo rong phu am
    cuoi theo moi thu tu xen ke (danagsd/danadgs = dang sac);
    con chu am tiet khac (manage: ge) thi khong ghep mu."""
    rest = text[idx + 1:]
    if not rest or all(c == text[idx] for c in rest):
        return True
    pending = coda
    for ch in rest:
        if ch in TONE_KEYS or ch == 'd':
            continue
        if allow_coda and not pending and ch in VALID_CODAS:
            pending = ch
            continue
        if (pending == "n" and ch in "gh") or \
                (pending == "c" and ch == 'h'):
            pending += ch
            continue
        return False
    return True


def _late_doubling_cluster(eff, ch):
    """Mirror lateDoublingCluster (v4.3 rule tong quat): phim
    gap doi mu a/e/o den muon/xen ke (sau dau, duoi luot, phu
    am cuoi) ghep vao cum neu cum ket qua la cum Viet hop le:
    a->aa, ai->aai, au->aau, eo->eeo, eu->eeu, ie->iee,
    ieu->ieeu, uye->uyee, o->oo, oi->ooi, uo->uoo, uay->uaay.
    Khong thanh cum Viet (ao+a, oa+a, ia+a) tra None."""
    if ch not in "aeo" or ch not in eff:
        return None
    for i, c in enumerate(eff):
        if c != ch:
            continue
        for pos in (i, i + 1):
            cand = eff[:pos] + ch + eff[pos:]
            if cand in VOWEL_CLUSTERS:
                return cand
    return None


def _eu_doubling_ahead(text, idx, tone):
    """Mirror euDoublingAhead: cum dem eu cua eu khi phim gap
    doi e den muon sau dau/d/phu am cuoi theo moi thu tu
    (ceuse/ceune/deusde), chi khi chua co dau truoc u;
    resume/refuse/versus giu literal."""
    if tone:
        return False
    i = idx + 1
    pending = ""
    while i < len(text):
        ch = text[i]
        if ch == 'e':
            return True
        if ch in TONE_KEYS or ch == 'd':
            i += 1
        elif not pending and ch in VALID_CODAS:
            pending = ch
            i += 1
        elif (pending == "n" and ch in "gh") or \
                (pending == "c" and ch == 'h'):
            pending += ch
            i += 1
        else:
            return False
    return False


def _permuted_cluster(letters):
    """Mirror permutedCluster: cum Viet hop le hoan vi tu dung
    cac chu da go, cung chu dau, khac thu tu (uey -> uye)."""
    if len(letters) > 5:
        return None
    for cluster in sorted(VOWEL_CLUSTERS):
        if len(cluster) == len(letters) and cluster[0] == letters[0] \
                and cluster != letters \
                and sorted(cluster) == sorted(letters):
            return cluster
    return None


def _absorb_suffix_cluster(st, ch, w_ahead=False):
    """Mirror absorbSuffixCluster (v4.3): duoi nguyen am cho
    phim bien doi (luuw/luujw = luu, ngueye/ngueys/ngueyn =
    nguyen) hap thu vao cum khi toan bo chu hoan vi thanh
    dung mot cum Viet hop le cung chu dau va khac thu tu
    hien tai. Duoi keo dai thuan (casaa/cheese/chusii)
    khong thanh cum nen khong bi hap thu."""
    if not st.suffix or st.cluster_cancelled or st.onset_cancelled \
            or st.coda:
        return False
    if not all(_is_vowel(c) for c in st.suffix):
        return False
    eff = _eff_cluster(st)
    if not eff:
        return False
    if _is_vowel(ch) and ch not in eff:
        return False
    if _is_vowel(ch) or ch == 'w':
        letters = eff + st.suffix + ch
    elif ch in TONE_KEYS or ch in VALID_CODAS or \
            (ch == 'd' and st.onset in ('d', 'dd')):
        letters = eff + st.suffix
    else:
        return False
    if len(letters) > 5:
        return False
    if ch in TONE_KEYS and (st.tone or all(c in eff for c in st.suffix)):
        return False
    dem = st.vowel[:len(st.vowel) - len(eff)]
    cand = None
    for cluster in sorted(VOWEL_CLUSTERS):
        if len(cluster) == len(letters) \
                and (cluster[0] == letters[0] or dem) \
                and cluster != letters \
                and sorted(cluster) == sorted(letters):
            cand = cluster
            break
    if cand is None:
        # Dau den truoc moc w cua ou/uu/uou (bousw = bou sac):
        # giu duoi cho w, chi dat dau; khong co w phia sau
        # (bous) thi giu duong cu.
        if (ch in TONE_KEYS or ch == 'd') and w_ahead:
            with_w = letters + 'w'
            return any(
                len(cluster) == len(with_w)
                and cluster[0] == with_w[0] and cluster != with_w
                and sorted(cluster) == sorted(with_w)
                for cluster in VOWEL_CLUSTERS)
        return False
    st.vowel = dem + cand
    st.suffix = ""
    return True


def _replay(raw):
    text = raw.lower()
    st = _State()
    for idx, ch in enumerate(text):
        if st.literal is not None:
            st.literal += ch
            continue
        if ch == 'z' and st.tone and not st.suffix:
            st.literal = text[:idx + 1]
            continue
        # Token da nha nguyen van (impossible: music/choosing/
        # warm/extra/aaron) + phim dau trung phim da an dau
        # la chu literal noi thang, khong huy dau mat chu
        # (musics/choosings/warmr/extrar, tester v4.8). Am
        # tiet Viet hop le chua impossible van huy dau
        # (hass=has, pussh=push, ajjax=ajax, ternor=tenor).
        if ch in TONE_KEYS and st.tone and ch == st.tone_key \
                and st.vowel and not st.cluster_cancelled \
                and not st.onset_cancelled \
                and _is_impossible_vietnamese(text[:idx], st):
            st.literal = text[:idx + 1]
            continue
        # v4.3: hap thu duoi nguyen am cho phim bien doi
        # (luuw, ngueye/ngueys/ngueyn) vao cum truoc khi xu
        # ly phim moi (mirror absorbSuffixCluster).
        if st.suffix and _absorb_suffix_cluster(
                st, ch, 'w' in text[idx + 1:]):
            if ch in TONE_KEYS:
                st.tone = _tone_index(ch)
                st.tone_key = ch
                st.tone_indices.append(idx)
            elif _is_vowel(ch) or ch == 'w':
                pass
            elif ch == 'd':
                if st.onset == 'd':
                    st.onset = 'dd'
                else:
                    st.onset_cancelled = True
            else:
                st.coda = ch
            continue
        if ch in TONE_KEYS and st.vowel and not st.cluster_cancelled \
                and not st.onset_cancelled:
            if st.suffix:
                # Đuôi kéo dài thuần (meooof/cuowiiif/depppj): phím
                # dấu đến sau chữ lặp vẫn là dấu (mirror v2.8).
                _eff = _eff_cluster(st)
                _elong = (not st.coda and all(_is_vowel(c) and c in _eff for c in st.suffix)) or \
                    (st.coda and all(c == st.coda[-1] for c in st.suffix))
                if _elong and st.tone and ch == st.tone_key:
                    st.tone = 0
                    st.tone_cancelled_by = ch
                    st.tone_key = ""
                    st.tone_indices = []
                    st.suffix += ch
                elif _elong:
                    st.tone = _tone_index(ch)
                    st.tone_key = ch
                    st.tone_indices.append(idx)
                elif st.tone and ch == st.tone_key:
                    st.tone = 0
                    st.tone_cancelled_by = ch
                    st.tone_key = ""
                    st.tone_indices = []
                    st.suffix += ch
                elif st.suffix[-1:] == ch and any(_is_vowel(c) for c in st.suffix):
                    pass  # tenorr -> tenor
                else:
                    st.suffix += ch
                continue
            nxt = text[idx + 1] if idx + 1 < len(text) else ''
            if nxt and _is_vowel(nxt) and not st.coda:
                eff = _eff_of(st.onset, st.vowel + nxt)
                # Keo dai sau dau (meof+oo=meooo): cum doi/ba hoac
                # nguyen am lap >=2 sau phim dau (casaa/chusuu)
                # thi phim dau van la dau. Lap dung 1 lan la phim
                # gap doi mu den sau dau (v4.3: choxo=cho,
                # casa=ca, ceuse=ceu, casai=cai) nen van la dau
                # theo rule tong quat am tiet Viet; chi nguyen am
                # sau dau khong ghep duoc cum Viet (case/cafe/
                # cesi/cosu) moi la chu cua am tiet sau.
                _eff_now = _eff_cluster(st)
                _elong = (len(_eff_now) >= 2 and nxt in _eff_now) or (
                    idx + 2 < len(text) and text[idx + 2] == nxt
                    and nxt in _eff_now)
                _late = _late_doubling_cluster(_eff_now, nxt) is not None \
                    or _permuted_cluster(_eff_now + nxt) is not None \
                    or ('w' in text[idx + 2:]
                        and _permuted_cluster(_eff_now + nxt + 'w')
                        is not None)
                # v4.9: phim huy dau + duoi nguyen am +
                # ck/tch/dge phia truoc la thoat chu y
                # (affeck=afeck, essack=esack, uffuck=ufuck)
                # ke ca khi nguyen am duoi khong ghep cum
                # Viet (ae/ea/uu), khong phai case/cafe.
                _cancel_digraph = bool(st.tone) \
                    and ch == st.tone_key \
                    and idx + 3 < len(text) \
                    and text[idx + 2:].startswith(
                        ("ck", "tch", "dge"))
                if not _elong and not _late \
                        and not _cancel_digraph and (
                        eff not in VOWEL_CLUSTERS
                        and eff not in CLUSTER_PREFIXES):
                    st.literal = text[:idx + 1]
                    continue
            if st.tone and ch == st.tone_key:
                st.tone = 0
                st.tone_cancelled_by = ch
                st.tone_key = ""
                st.tone_indices = []
                st.suffix += ch
            else:
                st.tone = _tone_index(ch)
                st.tone_key = ch
                st.tone_indices.append(idx)
            continue
        # v3.8: phím d thứ hai của đ thả tự do xen/sau nguyên âm,
        # dấu thanh, đuôi lướt, phụ âm cuối (dodori/duowcdj
        # = đổi/được, dorid = đỏi, dad = đa); d thứ ba hủy đ (dodod = ddô).
        # Chỉ khi chưa có chữ thừa thật (đuôi kéo dài vẫn được).
        if ch == 'd' and st.vowel and not st.cluster_cancelled \
                and not st.onset_cancelled \
                and st.onset in ('d', 'dd'):
            _eff = _eff_cluster(st)
            _elong = (not st.suffix
                      or (not st.coda and all(
                          _is_vowel(c) and c in _eff for c in st.suffix))
                      or (st.coda and all(
                          c == st.coda[-1] for c in st.suffix)))
            if _elong:
                if st.onset == 'd':
                    st.onset = 'dd'
                else:
                    st.onset_cancelled = True
                continue
        if st.suffix or st.cluster_cancelled or st.onset_cancelled:
            st.suffix += ch
            continue
        if _is_vowel(ch) or ch == 'w':
            if not st.vowel and not st.coda:
                st.vowel = ch
                continue
            if st.coda:
                # Gap doi mu sau phu am cuoi ghep theo rule tong
                # quat v4.3: cana=can, casna=can, tiene/tieneg/
                # tiengse=tien/tieng, muono/muonos=muon/muon,
                # nguyene/nguyenes=nguyen/nguyen.
                _eff_coda = _eff_cluster(st)
                _late_cluster = _late_doubling_cluster(_eff_coda, ch)
                if _late_cluster is not None \
                        and _modifier_rest_completes(
                            text, idx, st.coda, False):
                    dem = st.vowel[:len(st.vowel) - len(_eff_coda)]
                    st.vowel = dem + _late_cluster
                    continue
                if ch == 'w' and 'w' in st.vowel and len(_eff_cluster(st)) >= 3:
                    continue
                if ch == 'w' and _eff_of(st.onset, st.vowel + 'w') in VOWEL_CLUSTERS:
                    st.vowel += 'w'
                    continue
                st.suffix += ch
                continue
            if ch == 'w' and 'w' in st.vowel and len(_eff_cluster(st)) >= 3:
                continue
            # Chữ gấp đôi đến muộn sau dấu + đuôi lướt
            # (caafau=cầu, mirror v3.1): nuốt, không hủy mũ.
            _eff_now = _eff_cluster(st)
            if st.tone and _eff_now in ("aa", "ee", "oo") \
                    and ch == _eff_now[1] and idx + 1 < len(text) \
                    and _eff_now + text[idx + 1] in \
                    ("aai", "aau", "aay", "eeo", "eeu", "ooi"):
                continue
            if st.tone and ((st.vowel == 'w' and ch == 'w') or (
                    len(st.vowel) == 2 and st.vowel in CANCEL_PAIRS
                    and ch == st.vowel[1])):
                # Đã có dấu mà lặp phím biến đổi (cheese=chếe,
                # caasa=cấa): kéo dài ở đuôi như casaa=cáaa, không
                # hủy mũ mất dấu/chữ (bỏ từ điển Anh cứu cheese).
                st.suffix += ch
                continue
            if st.vowel == 'w' and ch == 'w':
                st.cluster_cancelled = True
                continue
            # Chỉ hủy khi lặp phím biến đổi (vowel[1]); uw+u là cụm ưu.
            # Chưa có dấu mới hủy: đường thoát beeef=beef/dowwn=down.
            if len(st.vowel) == 2 and st.vowel in CANCEL_PAIRS and \
                    ch == st.vowel[1]:
                st.cluster_cancelled = True
                continue
            # Gap doi mu sau duoi luot ghep theo rule tong quat
            # v4.3 (caia=cai, coio=coi, ceue=ceu, casia=cai,
            # tieue=tieu, yeue=yeu, cuaya=cuay, quoio=quoi).
            _eff_glide = _eff_cluster(st)
            _late_glide = (_late_doubling_cluster(_eff_glide, ch)
                           if len(_eff_glide) >= 2 else None)
            if _late_glide is not None \
                    and _modifier_rest_completes(text, idx, st.coda, True):
                dem = st.vowel[:len(st.vowel) - len(_eff_glide)]
                st.vowel = dem + _late_glide
                continue
            # w dap som sau dem gi/qu (giwof=gio, quwanj=quan):
            # w gan vao nguyen am nhan sau (o/u/a), doi w ve
            # sau nhan iw+o->iow, uw+a->uaw (mirror Kotlin).
            if ((st.onset == "g" and st.vowel == "iw")
                    or (st.onset == "q" and st.vowel == "uw")) \
                    and ch in "aou":
                st.vowel = st.vowel[0] + ch + "w"
                continue
            cand = st.vowel + ch
            eff = _eff_of(st.onset, cand)
            if st.tone and eff in ("aa", "ee", "oo") \
                    and len(cand) == len(eff) \
                    and idx + 1 < len(text) and text[idx + 1] == ch:
                # casaa=caaa/choxoo=chooo: nguyen am lap >=2 sau
                # dau la keo dai o duoi; lap dung 1 lan la gap
                # doi mu den sau dau (v4.3 choxo=cho, casa=ca)
                # ghep o nhanh cum hop le ngay duoi.
                st.suffix += ch
            elif eff == "eu" and not (
                    idx + 1 < len(text) and text[idx + 1] == 'e') \
                    and not _eu_doubling_ahead(text, idx, st.tone):
                # eu chi dem cua eu khi e gap doi den sau duoi
                # luot/dau/phu am cuoi (ceue/ceuse/ceune);
                # resume/refuse/versus giu literal.
                st.suffix += ch
            elif eff in VOWEL_CLUSTERS or eff in CLUSTER_PREFIXES:
                st.vowel = cand
            else:
                st.suffix += ch
            continue
        if not st.vowel:
            if (ch == 'j' and not st.onset
                    and (text[idx + 1:idx + 3] in
                         {"aa", "ee", "oo", "aw", "ow", "uw"}
                         or text[idx + 1:idx + 4] in
                         {"uee", "uoo"})):
                # j chỉ là phụ âm đầu trước cụm mũ/móc (jooj=jộ);
                # java/json literal cấu trúc
                st.onset += ch
            elif st.onset == 'dd' and ch == 'd':
                st.onset_cancelled = True
            elif st.onset + ch in ONSET_PREFIXES:
                st.onset += ch
            else:
                st.literal = text[:idx + 1]
            continue
        if st.coda + ch in VALID_CODAS:
            st.coda += ch
            continue
        if not st.coda and not st.tone:
            cluster = _apply_vowel_marks(_eff_cluster(st), allow_ie=False)
            if any(c in "ăâêôơư" for c in cluster):
                st.literal = text[:idx + 1]
                continue
        st.suffix += ch
    # Duoi luot den lech thu tu o cuoi buffer (nguey/nguefy/
    # chuesy = nguye/nguye/chuye): hap thu vao cum neu hoan
    # vi thanh cum Viet hop le; duoi keo dai thuan khong.
    if st.literal is None and st.suffix == "y" and not st.coda \
            and not st.cluster_cancelled and not st.onset_cancelled:
        eff = _eff_cluster(st)
        cand = _permuted_cluster(eff + st.suffix) if eff else None
        if cand is not None:
            dem = st.vowel[:len(st.vowel) - len(eff)]
            st.vowel = dem + cand
            st.suffix = ""
    return st



def _is_tone_cancel_literal_tail(st):
    """Mirror isToneCancelLiteralTail v4.6: phim huy dau la phim
    chuc nang, chu go tiep noi thang (pussh=push, tassk=task,
    worrking=working, serrver=server, ajjax=ajax, boxxes=boxes,
    offfice=office, hasssle=hassle) khi phan sau khong the la
    cach viet Anh cua chu doi do. Chu doi Anh that giu nguyen
    van: chu doi+nguyen am (mission/coffee), ss+l/w/p/t
    (hassle/password/passport/misstep), ff+l/r/h/s
    (baffle/saffron/offhand/offset). Go ba phim dau, duoi toan
    phu am, x/j doi, rr truoc phu am, cum la sau ss/ff
    (sh/sk/ft/rk...) la phim huy chu y. Danh doi hep:
    asshole=ashole, exxon=exon.
    v4.9 (video may that v4.8 a->a huyen->af->affu->affuck,
    muon afuck): duoi nguyen am + ck/tch/dge khong the la
    chinh ta Anh cua chu doi that (ck/tch/dge chi dung ngay
    sau nguyen am ngan, khong sau chu doi + nguyen am) nen
    affuck/assuck/arruck/affatch/affedge/affucking la phim
    huy chu y, phim huy khong hoi thanh chu. Duoi nguyen am
    mo ho khac (office/mission/coffee/effect/missing) giu
    nguyen van, thoat bang ba phim dau (offfice/misssion).
    affu/affuc con hien ff toi khi k khep ck moi nha afuck,
    cung kieu nhap nhay coffee (cofe->coffee)."""
    cancel = st.tone_cancelled_by
    if not cancel or not st.suffix or st.suffix[0] != cancel:
        return False
    i = 0
    while i < len(st.suffix) and st.suffix[i] == cancel:
        i += 1
    if i == len(st.suffix):
        return True
    # Rule collapse moi chi cho am tiet sach chua dong coda va
    # cum chua mu/moc (tru w dau token): forward/expressjs giu
    # nguyen van, khong coi phim dau lap xa la phim huy.
    eff_gate = _eff_cluster(st)
    clean = (not st.coda
             and (_apply_vowel_marks(eff_gate) == eff_gate
                  or (not st.onset and st.vowel.startswith("w"))))
    rest = st.suffix[1:]
    if clean:
        if i >= 2:
            return True  # hasssle/offfice/errror: khong chu ba
        if all(not _is_vowel(c) for c in rest):
            return True  # pussh/tassk/worrk/urrl/porrt
        if cancel in "xj":
            return True  # ajjax/boxxes/nexxt
        # v4.9: duoi nguyen am + ck/tch/dge khong phai chinh
        # ta Anh cua chu doi that: affuck/assuck/arruck/
        # affatch/affedge la phim huy roi go tiep.
        if _is_vowel(rest[0]) and len(rest) >= 3 and \
                rest[1:].startswith(("ck", "tch", "dge")):
            return True
        if not _is_vowel(rest[0]):
            if cancel == "s":
                return rest[0] not in "lwpt"
            if cancel == "f":
                return rest[0] not in "lrhs"
            if cancel == "r":
                return rest[0] != "h"
            return True
    if rest in VALID_CODAS:
        return True
    # v4.3: dup phim dau thoat literal cho am tiet tha dau tu
    # do (cassa=casa, choxxo=choxo, cassai=casai, cassan=casan).
    eff = _eff_cluster(st)
    if all(_is_vowel(c) for c in rest):
        # array: khong onset + dup r huy hoi + duoi ay la Anh.
        if not st.onset and cancel == "r" and rest == "ay":
            return False
        return (len(rest) == 1 and rest[0] in "aeo") or \
            (bool(eff) and rest[0] == eff[-1])
    return len(rest) >= 2 and bool(eff) and rest[0] == eff[-1] \
        and rest[1:] in VALID_CODAS


def _is_impossible_vietnamese(text, st):
    """Mirror isImpossibleVietnamese: cấu trúc thuần, không từ
    điển Anh. Hủy chủ ý (ddd/đúp mũ-móc/đúp dấu đuôi sạch) là
    đường thoát literal, không bị guard lật lại buffer thô."""
    if any(not ("a" <= c <= "z") for c in text):
        return True
    if text.startswith("www"):
        return True
    if st.onset_cancelled or st.cluster_cancelled:
        return False  # dddos=ddos, beeef=beef, dowwn=down, wwas=was
    if _is_tone_cancel_literal_tail(st):
        return False  # hass=has, tesst=test, misss=miss, offf=off
    for i in range(1, len(text)):
        c = text[i]
        if c != text[i - 1] or _is_vowel(c):
            continue
        if c == "d" and i <= 2 and text[0] == "d":
            continue
        if c == "w" and st.cluster_cancelled and i == len(text) - 1:
            continue
        # Moc w thua ke nhau trong cum da moc dai >=3 (thuowwng
        # = thuong, cuowwif = cuoi, hoawwjc = hoac): replay bo
        # qua w thua, guard khong literal hoa ca token (v4.8).
        if (c == "w" and not st.cluster_cancelled
                and "w" in st.vowel and len(_eff_cluster(st)) >= 3):
            continue
        if (i == len(text) - 1 and c in TONE_KEYS and not st.tone
                and st.suffix and st.suffix[-1] == c
                and (len(st.suffix) == 1
                     or all(_is_vowel(x) for x in st.suffix[:-1]))):
            continue
        if (st.coda and st.coda[-1] == c and st.suffix
                and all(x == c for x in st.suffix)):
            continue
        return True
    # Cum duoi luot/mo + phu am cuoi khong phai am tiet Viet:
    # dau nha ngay tai phim phu am cuoi (afuc/afuck, caisc,
    # cianf, xuans). uy chi dong nh/ch/t/p (huynh/quyt).
    # Dem gi/qu xet cum hieu dung (giac/quan eff a dong thuong).
    if st.coda:
        eff = _eff_cluster(st)
        if eff in OPEN_ONLY_CLUSTERS:
            return True
        if eff == "uy" and st.coda not in ("nh", "ch", "t", "p"):
            return True
    suffix = st.suffix
    if not suffix:
        return False
    has_vowel = any(_is_vowel(c) for c in suffix)
    has_cons = any(not _is_vowel(c) for c in suffix)
    if has_vowel and has_cons:
        cancel_suffix = (
            len(suffix) >= 2
            and not (st.coda and len(st.vowel) > 1)
            and all(_is_vowel(c) for c in suffix[:-1])
            and suffix[-1] in TONE_KEYS and not st.tone
            and (st.tone_cancelled_by == suffix[-1]
                 or (len(suffix) == 2 and len(text) >= 2
                     and text[-1] == suffix[1] and text[-2] == suffix[1])))
        return not cancel_suffix
    if has_cons:
        if len(suffix) >= 2 and not all(x == suffix[0] for x in suffix):
            return True
        if st.coda and not (
                len(suffix) == 1 and not st.tone and suffix[0] in TONE_KEYS) \
                and not all(x == st.coda[-1] for x in suffix):
            return True
        # push/task/disk/url/org/work/word: phu am thua duy
        # nhat khong the la coda Viet (k/l/g/b/d/v/f/h) sau cum
        # nguyen am thi token Anh, giu nguyen van.
        if len(suffix) == 1 and suffix not in VALID_CODAS:
            return True
    if has_vowel and st.coda and st.tone:
        before = len(text) - len(suffix) - 1
        if before >= 0 and text[before] in TONE_KEYS:
            return True
    return False


MODIFIED_OPEN_CLUSTERS = {"aa", "ee", "oo", "aw", "ow", "uw",
                          "uee", "uoo"}


def _is_literal_token(raw, text, st):
    # Chỉ cấu trúc: replay literal (class/case) hoặc không thể là
    # một âm tiết Việt (access/server/coffee). Telex hợp lệ
    # (test/has/down/beef) không bao giờ literal.
    return (st.literal is not None
            or _is_impossible_vietnamese(text, st))


def is_literal_token(raw):
    if not raw:
        return False
    return _is_literal_token(raw, raw.lower(), _replay(raw))


def is_clean_syllable(raw):
    """Mirror TelexEngine.isCleanSyllable: mot am tiet Viet sach."""
    if not raw:
        return False
    st = _replay(raw)
    return (st.literal is None and not st.suffix and st.vowel
            and not st.cluster_cancelled and not st.onset_cancelled
            and not _is_impossible_vietnamese(raw.lower(), st))


def find_tone_key_index(raw):
    st = _replay(raw)
    if _is_literal_token(raw, raw.lower(), st):
        return -1
    return st.tone_indices[-1] if st.tone_indices else -1


def remove_tone(raw):
    """None khi không có dấu (z là chữ z); ngược lại buffer đã gỡ dấu."""
    st = _replay(raw)
    if not st.tone or not st.tone_indices:
        return None
    if _is_literal_token(raw, raw.lower(), st):
        return None
    # z luôn gỡ dấu âm tiết Việt, không tra từ điển Anh nữa
    # (hori+z của horizon gỡ r thành hoi; server/excellent cấu
    # trúc literal thì z là chữ z).
    drop = set(st.tone_indices)
    return "".join(c for i, c in enumerate(raw) if i not in drop)


def _apply_case(s, capitalized, all_caps):
    if all_caps:
        return s.upper()
    if capitalized and s:
        return s[0].upper() + s[1:]
    return s


def _apply_vowel_marks(cluster_raw, allow_ie=True):
    special = {
        "oaw": "oă", "owa": "oă",
        "uow": "ươ", "uwo": "ươ", "wuo": "ươ", "wo": "ươ",
        "uwa": "ưa", "uaw": "ưa", "wua": "ưa", "wa": "ưa",
        "wi": "ưi", "uwi": "ưi", "uiw": "ưi", "wu": "ưu", "uwu": "ưu",
        "owi": "ơi", "oiw": "ơi",
        "uoiw": "ươi", "uwoi": "ươi", "uowi": "ươi",
        "uowu": "ươu", "uwou": "ươu", "owu": "ơu",
        "uee": "uê", "uoo": "uô", "uooi": "uôi", "uaay": "uây",
    }
    if cluster_raw in special:
        return special[cluster_raw]
    if cluster_raw == "w":
        return "ư"
    out = []
    i = 0
    while i < len(cluster_raw):
        c = cluster_raw[i]
        n = cluster_raw[i + 1] if i + 1 < len(cluster_raw) else '\0'
        after = cluster_raw[i + 2] if i + 2 < len(cluster_raw) else '\0'
        if c == 'u' and n == 'o':
            out.append("uô")
            i += 2
            continue
        if c in ('i', 'y') and n == 'e' and after != 'e' and (
                after != '\0' or allow_ie):
            out.append("iê" if c == 'i' else "yê")
            i += 2
            continue
        comb = {('a', 'a'): 'â', ('a', 'w'): 'ă', ('e', 'e'): 'ê',
                ('o', 'o'): 'ô', ('o', 'w'): 'ơ', ('u', 'w'): 'ư'}.get((c, n))
        if comb is not None:
            out.append(comb)
            i += 2
        elif c == 'w':
            out.append('ư')
            i += 1
        else:
            out.append(c)
            i += 1
    return "".join(out)


def _tone_target_index(cluster):
    if cluster.startswith(("ưa", "ua", "ia")):
        return 0
    for c in ('a', 'ă', 'â'):
        if c in cluster:
            return cluster.index(c)
    for c in ('e', 'ê'):
        if c in cluster:
            return cluster.index(c)
    for c in ('o', 'ô', 'ơ'):
        if c in cluster:
            return cluster.index(c)
    if cluster.startswith(("ui", "ưi", "iu", "iư", "ưu")):
        return 0
    return len(cluster) - 1


def _apply_tone(cluster, tone):
    if not tone or not cluster:
        return cluster
    idx = _tone_target_index(cluster)
    row = TONE_TABLE.get(cluster[idx])
    if row is None:
        return cluster
    return cluster[:idx] + row[tone] + cluster[idx + 1:]


def readopt_buffer(word, key):
    """Port TelexEngine.readoptBuffer: nap lai chu da chot truoc
    con tro de them dau thoai mai (gi + cach + xoa cach + f = gi
    huyen). Tra buffer tho sau khi ap phim, None khi phim khong
    that su bien doi chu (khong autocorrect/nuot chu)."""
    if not word or len(word) > 10:
        return None
    key_lower = key.lower()
    if key_lower not in "sfrxj wzaeod".replace(" ", ""):
        return None
    if not word.isalpha():
        return None
    raw_lower = ""
    for c in word.lower():
        if c == 'đ':
            raw_lower += "dd"
        elif 'a' <= c <= 'z':
            raw_lower += c
        else:
            mapped = None
            for base, tones in TONE_TABLE.items():
                tone = tones.find(c)
                if tone >= 0:
                    mapped = {'ă': "aw", 'â': "aa", 'ê': "ee",
                              'ô': "oo", 'ơ': "ow", 'ư': "uw"}.get(
                                  base, base)
                    if tone > 0:
                        mapped += "sfrxj"[tone - 1]
                    break
            if mapped is None:
                return None
            raw_lower += mapped
    all_upper = word.isupper()
    if all_upper:
        cased_raw = raw_lower.upper()
    elif word[0].isupper() and word[1:].islower():
        cased_raw = raw_lower[0].upper() + raw_lower[1:]
    elif word.islower():
        cased_raw = raw_lower
    else:
        return None
    # Chu ASCII thuan la chinh buffer tho (tieng/muon/tuoi/yeu
    # engine tu ghep ie/uo/yeu khi go lien) nen khong can
    # round-trip; chu la/Anh van bi cong ket qua o duoi chan.
    plain_ascii = all(('a' <= c <= 'z') or ('A' <= c <= 'Z')
                      for c in word)
    if not plain_ascii and compose(cased_raw) != word:
        return None
    key_cased = key.upper() if all_upper else key
    if key_lower == 'z':
        raw_after = remove_tone(cased_raw)
        if raw_after is None:
            return None
    else:
        raw_after = cased_raw + key_cased
    result = compose(raw_after)
    if result == word + key or \
            (key_lower != 'z' and result == raw_after) or \
            len(result) < len(word):
        return None
    return raw_after


def compose(raw):
    if not raw:
        return raw
    capitalized = raw[0].isupper()
    all_caps = all(not ch.isalpha() or ch.isupper() for ch in raw)
    text = raw.lower()
    st = _replay(raw)
    # Chỉ tiếng Việt: không lớp từ điển Anh thắng/lật token;
    # cấu trúc không thể là một âm tiết Việt mới nguyên văn.
    if _is_impossible_vietnamese(text, st):
        return raw
    if st.literal is not None:
        result = st.literal
    else:
        if st.cluster_cancelled:
            cluster = st.vowel
        elif (not st.onset and st.vowel.startswith("w")
              and len(st.suffix) >= 2
              and _is_tone_cancel_literal_tail(st)):
            # worrk=work, wassh=wash: w dau token + huy dau +
            # chu tiep la token Anh. wass/wuss/woff/awss van
            # la am tiet Viet huy dau (uas/uus/uof/as).
            cluster = st.vowel
        else:
            allow_ie = bool(st.tone or st.coda)
            cluster = _apply_tone(
                _apply_vowel_marks(_eff_cluster(st), allow_ie), st.tone)
        result = _eff_onset(st) + cluster + st.coda + st.suffix
    # v4.5 chốt gõ: literal đúng từng chữ buffer thô thì giữ
    # nguyên văn kiểu hoa camelCase (JavaScript/StackOverflow);
    # Telex sạch (Test=Tét) kết quả khác buffer nên không lật.
    if result == text:
        return raw
    return _apply_case(result, capitalized, all_caps)


def should_resume_telex_after_backspace(raw, key):
    # Port TelexEngine.shouldResumeTelexAfterBackspace (v4.2,
    # loi user 19/12: nhawse xoa e con nhaws van khoa literal
    # nen go lai c ra nhawsc, phai xoa het tu). Mo lai Telex
    # khi buffer da ve am tiet/prefix Viet hoac phim moi khep
    # thanh am tiet Viet; chi giu khoa
    # khi token cau truc la go tiep nguyen van (server + e).
    if not raw:
        return True
    if not is_literal_token(raw):
        return True
    if key in ("z", "Z"):
        candidate = remove_tone(raw) or (raw + key)
    else:
        candidate = raw + key
    return compose(candidate) != candidate


def backspace(raw):
    if not raw:
        return raw
    composed = compose(raw)
    if composed == raw:
        return raw[:-1]
    target = composed[:-1]
    window_from = max(0, len(raw) - 7)

    def search(start, left, drop):
        if left == 0:
            cand = "".join(ch for i, ch in enumerate(raw) if i not in drop)
            return cand if compose(cand) == target else None
        for i in range(len(raw) - left, start - 1, -1):
            found = search(i + 1, left - 1, drop | {i})
            if found is not None:
                return found
        return None

    for k in range(1, min(4, len(raw)) + 1):  # beefs=bế -> b, test=tét -> tes
        found = search(window_from, k, set())
        if found is not None:
            return found
    # gafan=gần/cafau=cầu (v3.1), saran=sẩn/reset=rết: bỏ ký tự
    # cuối + dời phím dấu xuống cuối (gaaf/caaf/saar/rees) mới
    # compose đúng mục tiêu. Thử mọi vị trí phím dấu: phụ âm đầu
    # s/r/f/x/j cũng là phím dấu (saran/reset).
    trimmed = raw[:-1]
    for i, ch in enumerate(trimmed):
        if ch.lower() in TONE_KEYS:
            moved = trimmed[:i] + trimmed[i + 1:] + ch
            if compose(moved) == target:
                return moved
    # Bỏ 1-2 phím rồi dời một phím, trần 16 phím thô, chỉ
    # khi bỏ thẳng đều trượt.
    if len(raw) <= 16:
        import itertools as _it
        for remove_count in (1, 2):
            for drop in _it.combinations(
                    range(len(raw) - 1, -1, -1), remove_count):
                base = "".join(
                    ch for i, ch in enumerate(raw) if i not in drop)
                for frm in range(len(base)):
                    rest = base[:frm] + base[frm + 1:]
                    for to in range(len(rest) + 1):
                        if to == frm:
                            continue
                        cand = rest[:to] + base[frm] + rest[to:]
                        if compose(cand) == target:
                            return cand
        # Gap doi mu sau phu am cuoi (uyep/biec): chen lai
        # phim gap doi sau khi bo 1-2 phim (uyee/biee).
        for remove_count in (1, 2):
            for drop in _it.combinations(
                    range(len(raw) - 1, -1, -1), remove_count):
                base = "".join(
                    ch for i, ch in enumerate(raw) if i not in drop)
                for ins in "aeo":
                    for at in range(len(base) + 1):
                        cand = base[:at] + ins + base[at:]
                        if compose(cand) == target:
                            return cand
    return raw[:-1]

MAX_COMPOSING_RAW = 48  # mirror StickerKeyboardService (vòng sửa 4)


class KeyboardSim:
    """Mô phỏng Service: append-only, z gỡ dấu, trần buffer 48 +
    đuôi token dài literal (vòng sửa 4 audit r3)."""

    def __init__(self):
        self.composing = ""
        self.committed = ""
        self.literal_tail = False
        # Khoa literal do backspace dat (toan bo buffer) khac
        # duoi literal tran tran/so (manh duoi token dai).
        self.literal_tail_from_backspace = False

    def _composed(self):
        return self.composing if self.literal_tail else compose(self.composing)

    def display(self):
        return self.committed + (self._composed() if self.composing else "")

    def _set_literal_tail(self, value):
        self.literal_tail = value
        if not value:
            self.literal_tail_from_backspace = False

    def _commit(self):
        if self.composing:
            # Xoa ky tu go nham roi chot luon: buffer da ve am
            # tiet Viet thi chot dang co dau (nhaws -> nha sac).
            if self.literal_tail and \
                    self.literal_tail_from_backspace and \
                    not is_literal_token(self.composing):
                self._set_literal_tail(False)
            self.committed += self._composed()
            self.composing = ""
        self._set_literal_tail(False)

    def press(self, key):
        ch = key
        if ch.isdigit():
            # Số giữa token dài literal: đuôi chữ sau vẫn literal.
            in_long = (self.literal_tail and
                       not self.literal_tail_from_backspace) or (
                len(self.composing) > 12
                and compose(self.composing) == self.composing)
            self._commit()
            self.committed += ch
            self._set_literal_tail(in_long)
            return self.display()
        # Đuôi literal đã xóa hết buffer: chỉ còn literal khi ký tự
        # trước con trỏ vẫn là chữ/số của token dài.
        if not self.composing and self.literal_tail:
            if self.literal_tail_from_backspace or \
                    not self.committed or \
                    not self.committed[-1].isalnum():
                self._set_literal_tail(False)
        # Go lai sau xoa ky tu: mo khoa literal backspace khi
        # buffer/phim moi da la tieng Viet (nhaws + c = nhac).
        if self.composing and self.literal_tail and \
                self.literal_tail_from_backspace and \
                should_resume_telex_after_backspace(
                    self.composing, ch):
            self._set_literal_tail(False)
        # Nap lai chu da chot truoc con tro de them dau (v3.9):
        # buffer trong, chu ngay truoc con tro + phim bien doi
        # Telex thi chu vao lai composing, dau an nhu dang go do.
        if not self.composing and not self.literal_tail and \
                ch.isalpha():
            i = len(self.committed)
            while i > 0 and self.committed[i - 1].isalpha():
                i -= 1
            word = self.committed[i:]
            # Ky tu truoc chu la chu/so/_/./@ thi la token cau
            # truc (username/email), khong nap lai (mirror
            # tryReadoptWordBeforeCursor o Service).
            prev_ok = i == 0 or not (
                self.committed[i - 1].isalnum()
                or self.committed[i - 1] in "_.@")
            if word and prev_ok:
                raw_after = readopt_buffer(word, ch)
                if raw_after is not None:
                    self.committed = self.committed[:i]
                    self.composing = raw_after
                    return self.display()
        if len(self.composing) >= MAX_COMPOSING_RAW:
            self._commit()
            self._set_literal_tail(True)
        if self.literal_tail:
            self.composing += ch
        elif ch in ("z", "Z"):
            without = remove_tone(self.composing)
            if without is not None:
                self.composing = without
            else:
                self.composing += ch
        else:
            self.composing += ch
        return self.display()

    def type(self, s):
        for ch in s:
            self.press(ch)
        return self.display()

    def backspace_key(self):
        if self.composing:
            # Xoa lui tu token cau truc la/literal: tien to giu literal
            if not self.literal_tail and is_literal_token(self.composing):
                self._set_literal_tail(True)
                self.literal_tail_from_backspace = True
            self.composing = (self.composing[:-1] if self.literal_tail
                              else backspace(self.composing))
            if not self.composing and \
                    self.literal_tail_from_backspace:
                self._set_literal_tail(False)
        elif self.committed:
            self.committed = self.committed[:-1]
        return self.display()

    def space(self):
        self._commit()
        self.committed += " "
        return self.display()

    def enter_committext(self):
        self._commit()
        self.committed += "\n"
        return self.display()


def run_seq(seq):
    kb = KeyboardSim()
    for ch in seq:
        if ch == 'B':
            kb.backspace_key()
        elif ch == ' ':
            kb.space()
        elif ch == '\n':
            kb.enter_committext()
        else:
            kb.press(ch)
    return kb.display()


COMPOSE_CASES = [
    ("ter", "tẻ"), ("tenor", "tenor"), ("ass", "as"), ("tess", "tes"),  # đúp s hủy dấu
    ("usb", "usb"), ("url", "url"), ("os", "ó"), ("ux", "ũ"),
    ("swipe", "swipe"), ("airpay", "airpay"), ("ross", "ros"),  # v4.8 wi/ai+coda la
    ("paste", "páte"), ("cursor", "cuổ"), ("basis", "bais"),
    ("cursors", "cuố"), ("cisco", "cíco"), ("asus", "aus"),
    ("wix", "ữi"), ("suse", "sué"), ("bosch", "bóch"),
    ("corsair", "coải"), ("pes", "pé"), ("census", "census"),
    ("oasis", "oais"), ("haste", "háte"), ("chaste", "cháte"),
    # Chỉ tiếng Việt: thirst/mercy/... là chuỗi Telex hợp lệ nên
    # ra tiếng Việt; họ z compose nguyên token literal cấu trúc
    # (gõ thật từng phím z gỡ dấu, xem KEYSEQ).
    ("thirst", "thít"), ("mercy", "mẻcy"), ("casino", "casino"),  # v4.8 ai+n la
    ("basil", "basil"), ("murmur", "mumur"), ("basin", "basin"),
    ("mason", "mason"), ("maximize", "maximize"),
    ("horizon", "horizon"), ("corazon", "corazon"),
    ("arizona", "arizona"), ("marzipan", "marzipan"),
    ("hertz", "hertz"), ("berzerk", "berzerk"), ("narzo", "narzo"),
    ("isuzu", "isuzu"),
    ("Thirst", "Thít"), ("MAXIMIZE", "MAXIMIZE"),
    ("terr", "ter"), ("tenorr", "tenor"), ("aass", "âs"),
    ("aaa", "aa"), ("eee", "ee"), ("ooo", "oo"), ("ww", "w"),
    ("aww", "aw"), ("uww", "uw"), ("oww", "ow"),
    ("casz", "casz"),  # compose-level: z do Service xử lý, xem ca phím
    ("fas", "fá"), ("fasf", "fà"),
    ("tieengs", "tiếng"), ("tieesng", "tiếng"), ("tiengs", "tiếng"),
    ("tien", "tiên"), ("muon", "muôn"), ("tuoi", "tuôi"), ("tuois", "tuối"), ("muons", "muốn"),
    ("hieu", "hiêu"), ("yeu", "yêu"), ("tie", "tie"),
    ("w", "ư"), ("tw", "tư"),
    ("class", "class"), ("book", "book"), ("web", "web"),
    ("hello", "hello"), ("test", "tét"), ("tests", "tets"),
    ("chats", "chát"), ("sara", "sẩ"),
    ("ddd", "dd"), ("dd", "đ"), ("ddi", "đi"),
    # ddos = đó mọi kiểu hoa (DDoS=Đó, DDOS=ĐÓ): không từ điển
    # Anh, hoa không còn là tín hiệu Anh. Thoát: dddos=ddos.
    ("ddos", "đó"), ("Ddos", "Đó"), ("DDoS", "Đó"),
    ("DDOS", "ĐÓ"), ("ddof", "đò"), ("ddor", "đỏ"),
    ("ddox", "đõ"), ("ddoj", "đọ"), ("ddaay", "đây"),
    ("ddays", "đáy"), ("ddoos", "đố"),
    # Chỉ tiếng Việt (user 16:12 18/12): mọi chuỗi Telex hợp lệ
    # ra tiếng Việt ổn định, kể cả chỉ dấu thanh (has/test),
    # mũ/móc không dấu (keep/down/law), w đầu (was/win/two),
    # dấu chen trước gấp đôi (asap/exec/reset), toàn hoa.
    ("aws", "ắ"), ("Aws", "Ắ"), ("AWS", "Ắ"),
    ("beef", "bề"), ("Beef", "Bề"), ("BEEF", "BỀ"),
    ("door", "dổ"), ("Door", "Dổ"), ("DOOR", "DỔ"),
    ("laws", "lắ"), ("rows", "rớ"), ("bees", "bế"),
    ("fees", "fế"), ("trees", "trế"), ("rooms", "rốm"),
    ("keeps", "kếp"), ("downs", "dớn"), ("soons", "sốn"),
    ("boost", "bốt"), ("troops", "trốp"), ("caa", "câ"),
    ("Caa", "Câ"), ("CAA", "CÂ"),
    ("keep", "kêp"), ("down", "dơn"), ("soon", "sôn"),
    ("tree", "trê"), ("see", "sê"), ("law", "lă"),
    ("has", "há"), ("is", "í"), ("as", "á"), ("us", "ú"),
    ("if", "ì"), ("of", "ò"), ("its", "ít"), ("we", "ưe"),
    ("way", "ưay"), ("test", "tét"), ("chest", "chét"),
    ("list", "lít"), ("songs", "sóng"), ("chats", "chát"),
    ("was", "ứa"), ("win", "win"), ("wrong", "ưởng"),  # v4.8 wi+n la
    ("swim", "swim"), ("twin", "twin"), ("two", "tươ"),
    ("asap", "ấp"), ("exec", "ễc"), ("param", "pẩm"),
    ("masan", "mấn"), ("saran", "sẩn"), ("reset", "rết"),
    ("aaps", "ấp"), ("reets", "rết"), ("paarm", "pẩm"),
    ("cheese", "chếe"), ("choosing", "choosing"),  # v4.8 ooi+ng la
    ("casa", "cấ"), ("sara", "sẩ"), ("choxo", "chỗ"),
    ("been", "bên"), ("teen", "tên"), ("moon", "môn"),
    ("lafm", "làm"), ("gafan", "gần"),
    # lux=lũ và mọi homograph chỉ dấu thanh cùng quy tắc chung,
    # không danh sách từng từ; đúp phím dấu hủy dấu ra Anh.
    ("lux", "lũ"), ("Lux", "Lũ"), ("LUX", "LŨ"),
    ("luxx", "lux"), ("rex", "rẽ"), ("tuf", "tù"),
    ("kef", "kè"), ("barn", "bản"), ("Barn", "Bản"),
    ("BARN", "BẢN"), ("gust", "gút"), ("rust", "rút"),
    ("tins", "tín"), ("nas", "ná"), ("Nas", "Ná"),
    ("NAS", "NÁ"), ("asp", "áp"), ("Asp", "Áp"),
    ("max", "mã"), ("six", "sĩ"), ("its", "ít"),
    ("thus", "thú"), ("last", "lát"), ("lost", "lót"),
    ("lots", "lót"), ("nest", "nét"), ("nets", "nét"),
    ("sets", "sét"), ("rest", "rét"), ("hats", "hát"),
    ("cups", "cúp"), ("nuts", "nút"), ("taps", "táp"),
    ("moms", "móm"), ("rams", "rám"), ("tax", "tã"),
    ("tar", "tả"), ("sir", "sỉ"), ("bus", "bú"),
    ("aaf", "ầ"), ("ee", "ê"), ("oo", "ô"), ("uw", "ư"),
    ("aw", "ă"), ("ow", "ơ"), ("aas", "ấ"), ("duowng", "dương"),
    ("quas", "quá"), ("giang", "giang"), ("xinh", "xinh"),
    ("nguw", "ngư"), ("chao", "chao"), ("Ter", "Tẻ"),
    ("Class", "Class"), ("tern", "tẻn"), ("cuwar", "cửa"), ("suwar", "sửa"),
    ("muwar", "mửa"), ("cuar", "của"), ("muaf", "mùa"),
    # --- v2.4 hồi quy video: Chúi (dấu trước nguyên âm cuối) ---
    ("chus", "chú"), ("chusi", "chúi"), ("chuis", "chúi"),
    ("chusii", "chúii"), ("chusiii", "chúiii"),
    ("Chusi", "Chúi"), ("Chusii", "Chúii"), ("CHUSI", "CHÚI"),
    ("chusif", "chùi"), ("chusis", "chuis"),  # thay dấu / đúp hủy dấu
    ("casi", "cái"), ("casu", "cáu"), ("tuosi", "tuối"),
    ("hiesu", "hiếu"), ("yesu", "yếu"), ("bisa", "bía"),
    # --- v2.4 hồi quy video: vườn mọi thứ tự hợp lệ ---
    ("vuownf", "vườn"), ("vuwownf", "vườn"), ("vuonwf", "vườn"),
    ("vuwonwf", "vườn"), ("vuowfn", "vườn"), ("vuwonf", "vườn"),
    ("vufown", "vườn"), ("vufonw", "vườn"), ("VUOWNF", "VƯỜN"),
    ("vuowfnn", "vườnn"), ("vuowfnnn", "vườnnn"),
    ("vuonf", "vuồn"),  # không w là uô, không tự thành ươ
    # --- thả dấu mọi vị trí: đầu/giữa/cuối, trước/sau phụ âm cuối ---
    ("casn", "cán"), ("cans", "cán"), ("casch", "cách"), ("cachs", "cách"),
    ("tiesng", "tiếng"), ("tieens", "tiến"), ("tiens", "tiến"),
    ("muosn", "muốn"), ("casf", "cà"), ("cafs", "cá"),
    # --- cụm nguyên âm mọi thứ tự biến đổi ---
    ("cuawr", "cửa"), ("cuwra", "cửa"), ("bias", "bía"), ("bais", "bái"),
    ("mowis", "mới"), ("mosiw", "mới"), ("tusw", "tứ"), ("casw", "cắ"),
    ("cosw", "cớ"), ("cawn", "căn"), ("canw", "căn"), ("caswn", "cắn"),
    ("cansw", "cắn"), ("caan", "cân"), ("cana", "cân"),
    ("caas", "cấ"), ("ceen", "cên"), ("tees", "tế"),
    ("tese", "tế"), ("coon", "côn"), ("coos", "cố"), ("coso", "cố"),
    ("giups", "giúp"), ("gias", "giá"), ("giuwx", "giữ"), ("quys", "quý"),
    ("gif", "gì"), ("gis", "gí"), ("chuyeenj", "chuyện"),
    ("nguyeenx", "nguyễn"), ("dduowcj", "được"), ("ruowuj", "rượu"),
    ("nguowif", "người"), ("quyeenr", "quyển"), ("thuyr", "thuỷ"),
    ("khuys", "khuý"), ("muowif", "mười"), ("hieeur", "hiểu"),
    ("ddieeuf", "điều"), ("ngooif", "ngồi"),
    # --- cấu trúc không thể là một âm tiết Việt: literal ---
    ("google", "google"), ("check", "check"), ("send", "send"),
    ("file", "file"), ("face", "face"), ("next", "nẽt"),
    ("stress", "stress"), ("blog", "blog"), ("pizza", "pizza"),
    ("coffee", "coffee"), ("office", "office"), ("casb", "casb"),
    # --- vòng sửa 2 B1: đệm u + gấp đôi uee/uoo/uooi/uaay, mọi thứ tự dấu ---
    ("huees", "huế"), ("Huees", "Huế"), ("HUEES", "HUẾ"),
    ("thuees", "thuế"), ("thusee", "thuế"), ("thuese", "thuế"),
    ("tueej", "tuệ"), ("tuseej", "tuệ"), ("khuees", "khuế"),
    ("ngueejch", "nguệch"), ("quees", "quế"), ("quaays", "quấy"),
    ("luoon", "luôn"), ("muoons", "muốn"), ("muoson", "muốn"),
    ("musoon", "muốn"), ("cuoonj", "cuộn"), ("buoonf", "buồn"),
    ("chuoonf", "chuồn"), ("nguoonf", "nguồn"), ("luoonf", "luồn"),
    ("tuooir", "tuổi"), ("tuoori", "tuổi"), ("turooi", "tuổi"),
    ("khuaays", "khuấy"), ("khusaay", "khuấy"), ("khuaasy", "khuấy"),
    ("nguaay", "nguây"), ("nguaayr", "nguẩy"), ("ngusaayr", "nguẩy"),
    # --- vòng sửa 2 B2: cụm ưu không bị luật hủy nuốt, dấu lên ư đầu ---
    ("luwu", "lưu"), ("buwu", "bưu"), ("huwu", "hưu"), ("muwu", "mưu"),
    ("huwux", "hữu"), ("huwxu", "hữu"), ("huxwu", "hữu"),
    ("cuwuj", "cựu"), ("luwuj", "lựu"), ("cuwur", "cửu"),
    ("cuwus", "cứu"), ("luwus", "lứu"),
    # hủy đúp đúng chuẩn vẫn nguyên: lặp phím biến đổi mới hủy
    ("ass", "as"), ("chusis", "chuis"), ("ternor", "tenor"),
    ("awa", "ăa"), ("owo", "ơo"),
    # Đường thoát Anh chủ ý: đúp dấu hủy dấu / đúp mũ-móc hủy
    # mũ / ddd hủy đ (compose nguyên token; gõ thật ở KEYSEQ).
    ("hass", "has"), ("tesst", "test"), ("lisst", "list"),
    ("hosst", "host"), ("texxt", "text"), ("sixx", "six"),
    ("maxx", "max"), ("iss", "is"), ("uss", "us"), ("iff", "if"),
    ("misss", "miss"), ("offf", "off"), ("luxx", "lux"),
    ("beeef", "beef"), ("dooor", "door"), ("dowwn", "down"),
    ("wwas", "was"), ("dddos", "ddos"), ("laaw", "laaw"),
    ("server", "server"), ("coffee", "coffee"),
    ("different", "different"), ("hassle", "hassle"),
    ("miss", "mis"), ("boss", "bos"), ("off", "of"),
    ("cheese", "chếe"), ("caasa", "cấa"), ("cawsw", "cawsw"),
]
BACKSPACE_CASES = [
    ("if", "", ""), ("cas", "c", "c"), ("aaf", "", ""),
    ("aa", "", ""), ("dd", "", ""), ("tieengs", "tieens", "tiến"),
    ("as", "", ""), ("tw", "t", "t"), ("w", "", ""),
    ("hello", "hell", "hell"), ("tieeng", "tieen", "tiên"),
    ("aw", "", ""), ("uw", "", ""),
    # v2.4: backspace sau dấu thả tự do / chữ thừa
    ("chusi", "chus", "chú"), ("chusii", "chusi", "chúi"),
    ("vuowfn", "vuowf", "vườ"), ("vuowfnnn", "vuowfnn", "vườnn"),
    ("casn", "cas", "cá"), ("cans", "cas", "cá"),
    ("hoaf", "ho", "ho"), ("xoaif", "xoaf", "xoà"),
    ("ngooif", "ngoof", "ngồ"), ("casch", "casc", "các"),
    # vòng sửa 2: backspace trên cụm mới / ưu
    ("ddos", "dd", "đ"), ("Ddos", "Dd", "Đ"),  # v3.3 ddos = đó
    ("huees", "hu", "hu"), ("luoon", "luoo", "luô"),
    ("muoons", "muoos", "muố"), ("huwux", "huwx", "hữ"),
    ("khuaays", "khuaas", "khuấ"),
    # lux=lũ/test=tét/has=há/down=dơn: backspace xóa đúng 1 ký
    # tự hiển thị cuối, không lật Anh
    ("lux", "l", "l"), ("rex", "r", "r"), ("tuf", "t", "t"),
    ("kef", "k", "k"), ("nas", "n", "n"),
    ("barn", "bar", "bả"), ("gust", "gus", "gú"),
    ("rust", "rus", "rú"), ("tins", "tis", "tí"),
    ("test", "tes", "té"), ("has", "h", "h"),
    ("down", "dow", "dơ"), ("beef", "b", "b"),
    ("door", "d", "d"), ("server", "serve", "serve"),
    ("cheese", "chees", "chế"),
]
KEYSEQ_CASES = [
    ("ter", "tẻ"), ("terr", "ter"), ("tenorr", "tenor"),
    ("ass", "as"), ("fasf", "fà"), ("casz", "ca"),
    ("tieengs", "tiếng"), ("tieesng", "tiếng"), ("class", "class"),
    ("hello\n", "hello\n"), ("hello\n\n", "hello\n\n"),
    ("ifB", ""), ("casB", "c"), ("tieengsB", "tiến"),
    ("aaB", ""), ("ddB", ""), ("chao ", "chao "),
    ("chao hello ", "chao hello "), ("w", "ư"), ("ww", "w"),
    ("test", "tét"), ("tenor", "tenor"),
    # v2.4: chuỗi phím video từng phím một
    ("c", "c"), ("ch", "ch"), ("chu", "chu"), ("chus", "chú"),
    ("chusi", "chúi"), ("chusii", "chúii"), ("chusiii", "chúiii"),
    ("Chusi", "Chúi"), ("Chusii", "Chúii"),
    ("vuowfn", "vườn"), ("vuowfnn", "vườnn"), ("vuowfnnn", "vườnnn"),
    ("vuownf", "vườn"), ("vuwownf", "vườn"), ("vuonwf", "vườn"),
    # z gỡ toàn bộ dấu kể cả đã thay dấu; z không dấu là chữ z
    ("casfz", "ca"), ("chusiz", "chui"), ("vuowfnz", "vươn"),
    ("caz", "caz"), ("z", "z"),
    # z luôn gỡ dấu âm tiết Việt (không tra từ điển Anh): từ Anh
    # có z sau dấu (horizon/maximize/corazon/arizona/marzipan/
    # hertz/berzerk/narzo/isuzu) gõ thật không nguyên văn được,
    # đánh đổi đã ghi. Token cấu trúc literal z là chữ z.
    ("horizon", "hoion"), ("Horizon", "Hoion"),  # v4.8 oi+coda la
    ("HORIZON", "HOION"), ("maximize", "maximize"),
    ("Maximize", "Maximize"), ("corazon", "coaon"),
    ("arizona", "aiona"), ("marzipan", "maipan"),
    ("hertz", "het"), ("berzerk", "beerk"), ("narzo", "nao"),
    ("isuzu", "iuu"),
    ("thirst", "thít"), ("mercy", "mẻcy"), ("casino", "casino"),  # v4.8 ai+n la
    ("basil", "basil"), ("cansz", "can"), ("hasz", "ha"),
    ("excellentz", "excellentz"), ("serverz", "serverz"),
    # backspace từng phím sau dấu tự do
    ("chusiB", "chú"), ("chusiiB", "chúi"), ("vuowfnB", "vườ"),
    # vòng sửa 2: chuỗi phím cụm mới + ưu + z gỡ dấu ưu
    ("thuees ", "thuế "), ("luoon ", "luôn "), ("huwux ", "hữu "),
    ("hueesB", "hu"), ("luoonB", "luô"), ("huwuxB", "hữ"),
    ("huwuxz", "hưu"), ("luwu", "lưu"), ("cuwus", "cứu"),
    # Lặp đó + chốt space, đó là/đây, hoa cũng Việt, z/B
    ("ddos ", "đó "), ("ddos ddos ddos ", "đó đó đó "),
    ("Ddos ", "Đó "), ("ddos laf ", "đó là "),
    ("ddaay ", "đây "), ("ddos ddaay ", "đó đây "),
    ("DDoS ", "Đó "), ("DDOS ", "ĐÓ "),
    ("ddosz", "đo"), ("ddosB", "đ"), ("DDoSB", "Đ"),
    # lũ/test/has/down gõ thật + z gỡ dấu + backspace; server
    # literal cấu trúc, is/down ra Việt theo quy tắc chung
    ("lux ", "lũ "), ("lux lux ", "lũ lũ "),
    ("luxz", "lu"), ("luxB", "l"), ("barnz", "ban"),
    ("LUX ", "LŨ "), ("NAS ", "NÁ "),
    ("the server is down ", "the server í dơn "),
    ("test ", "tét "), ("has ", "há "), ("down ", "dơn "),
    ("testz", "tet"), ("testB", "té"), ("hasB", "h"),
    ("downB", "dơ"),
    # Đường thoát Anh chủ ý gõ thật từng phím
    ("hass ", "has "), ("tesst ", "test "), ("luxx ", "lux "),
    ("beeef ", "beef "), ("dooor ", "door "),
    ("dowwn ", "down "), ("wwas ", "was "), ("dddos ", "ddos "),
    ("misss ", "miss "), ("offf ", "off "),
]
# Từng phím của chuỗi video: hiển thị sau mỗi phím phải đúng kỳ vọng.
STEP_CASES = [
    ("chusi", ["c", "ch", "chu", "chú", "chúi"]),
    ("chusii", ["c", "ch", "chu", "chú", "chúi", "chúii"]),
    ("chusiii", ["c", "ch", "chu", "chú", "chúi", "chúii", "chúiii"]),
    ("vuowfnnn", ["v", "vu", "vuô", "vươ", "vườ", "vườn", "vườnn", "vườnnn"]),
    ("vuownf", ["v", "vu", "vuô", "vươ", "vươn", "vườn"]),
    ("thuees", ["t", "th", "thu", "thue", "thuê", "thuế"]),
    ("luwu", ["l", "lu", "lư", "lưu"]),
    ("huwux", ["h", "hu", "hư", "hưu", "hữu"]),
    # v3.3: từng phím ddos không lật ngược ở phím s cuối
    ("ddos", ["d", "đ", "đo", "đó"]),
    ("Ddos", ["D", "Đ", "Đo", "Đó"]),
    # Chỉ tiếng Việt từng phím: ổn định từ đầu, phím cuối không
    # lật Anh (beef qua bê, laws qua lă, keeps qua kêp).
    ("door", ["d", "do", "dô", "dổ"]),
    ("aws", ["a", "ă", "ắ"]),
    ("rooms", ["r", "ro", "rô", "rôm", "rốm"]),
    ("beef", ["b", "be", "bê", "bề"]),
    ("laws", ["l", "la", "lă", "lắ"]),
    ("keeps", ["k", "ke", "kê", "kêp", "kếp"]),
    ("test", ["t", "te", "té", "tét"]),
    ("has", ["h", "ha", "há"]),
    ("down", ["d", "do", "dơ", "dơn"]),
    ("lux", ["l", "lu", "lũ"]),
    ("barn", ["b", "ba", "bả", "bản"]),
    ("asp", ["a", "á", "áp"]),
]


def main():
    failures = []
    total = 0
    for raw, expected in COMPOSE_CASES:
        total += 1
        got = compose(raw)
        ok = got == expected
        if not ok:
            failures.append(f"compose({raw!r}) = {got!r}, muốn {expected!r}")
        print(f"  {'PASS' if ok else 'FAIL'}  compose {raw!r:>10} -> {got!r:>10}  (muốn {expected!r})")
    for raw, exp_raw, exp_disp in BACKSPACE_CASES:
        total += 1
        got_raw = backspace(raw)
        got_disp = compose(got_raw) if got_raw else ""
        ok = got_raw == exp_raw and got_disp == exp_disp
        if not ok:
            failures.append(f"backspace({raw!r}) = {got_raw!r} ({got_disp!r}), muốn {exp_raw!r} ({exp_disp!r})")
        print(f"  {'PASS' if ok else 'FAIL'}  backspace {raw!r:>10} -> {got_raw!r:>10} / {got_disp!r}")
    for seq, expected in KEYSEQ_CASES:
        total += 1
        got = run_seq(seq)
        ok = got == expected
        if not ok:
            failures.append(f"keys({seq!r}) = {got!r}, muốn {expected!r}")
        print(f"  {'PASS' if ok else 'FAIL'}  phím {seq!r:>12} -> {got!r:>12}  (muốn {expected!r})")
    for seq, steps in STEP_CASES:
        kb = KeyboardSim()
        for ch, expected in zip(seq, steps):
            total += 1
            got = kb.press(ch)
            ok = got == expected
            if not ok:
                failures.append(f"step {seq!r} phím {ch!r} = {got!r}, muốn {expected!r}")
            print(f"  {'PASS' if ok else 'FAIL'}  bước {seq!r} +{ch!r} -> {got!r}  (muốn {expected!r})")
    # literal/z chỉ theo cấu trúc: Telex hợp lệ mọi kiểu hoa
    # không literal, z gỡ dấu; server cấu trúc literal;
    # casa/sara thả dấu tự do v4.3 ra cấ/sẩ, z gỡ dấu.
    for raw, exp_literal, exp_remove in (
            ("ddos", False, "ddo"), ("Ddos", False, "Ddo"),
            ("DDoS", False, "DDo"), ("DDOS", False, "DDO"),
            ("beef", False, "bee"), ("Beef", False, "Bee"),
            ("BEEF", False, "BEE"), ("door", False, "doo"),
            ("aws", False, "aw"), ("AWS", False, "AW"),
            ("rooms", False, "room"), ("keeps", False, "keep"),
            ("keep", False, None), ("test", False, "tet"),
            ("has", False, "ha"), ("asap", False, "aap"),
            ("down", False, None), ("server", True, None),
            ("casa", False, "caa"), ("sara", False, "saa"),
            ("lux", False, "lu"), ("Lux", False, "Lu"),
            ("LUX", False, "LU"), ("rex", False, "re"),
            ("barn", False, "ban"), ("nas", False, "na"),
            ("NAS", False, "NA"), ("asp", False, "ap"),
            ("max", False, "ma"), ("six", False, "si"),
            ("last", False, "lat")):
        total += 1
        got_literal = is_literal_token(raw)
        got_remove = remove_tone(raw)
        ok = got_literal == exp_literal and got_remove == exp_remove
        if not ok:
            failures.append(
                f"literal/z {raw!r} = {got_literal}/{got_remove!r}, "
                f"muốn {exp_literal}/{exp_remove!r}")
        print(f"  {'PASS' if ok else 'FAIL'}  literal/z {raw!r:>10} "
              f"-> {got_literal}/{got_remove!r}")
    print(f"\nTổng: {total - len(failures)}/{total} pass, {len(failures)} fail")
    for f in failures:
        print("  - " + f)
    return 1 if failures else 0


if __name__ == "__main__":
    raise SystemExit(main())
