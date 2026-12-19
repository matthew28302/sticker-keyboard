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
literal (access/server/coffee/casa/sara/class/book). Đường thoát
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
    "aau", "aay", "eeu", "iee", "yee", "ieu", "yeu", "uye", "uyee",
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
    """Mirror modifierRestCompletesSyllable: phần còn lại sau phím
    gấp đôi mũ đặt muộn phải khép đúng âm tiết (hết token/kéo dài/
    dấu/hủy dấu/d muộn/phụ âm cuối/mở rộng coda), còn chữ âm tiết
    khác (manage/casual) thì không ghép mũ."""
    rest = text[idx + 1:]
    if not rest or all(c == text[idx] for c in rest):
        return True

    def tone_tail(i):
        if i >= len(rest):
            return True
        if rest[i] in TONE_KEYS:
            key = rest[i]
            i += 1
            if i < len(rest) and rest[i] == key:
                i += 1
            return i == len(rest)
        if rest[i] == 'd':
            i += 1
            if i < len(rest) and rest[i] in TONE_KEYS:
                i += 1
            return i == len(rest)
        return False

    i = 0
    if rest[0] == 'd':
        return tone_tail(0)
    if rest[0] in TONE_KEYS:
        if len(rest) == 1:
            return True
        if len(rest) == 2 and rest[1] == rest[0]:
            return True
        i = 1
    if allow_coda and i < len(rest):
        if rest[i:i + 2] in ("ch", "ng", "nh"):
            return tone_tail(i + 2)
        if rest[i] in VALID_CODAS:
            return tone_tail(i + 1)
    if not allow_coda and i < len(rest) and (
            (coda == "n" and rest[i] in "gh")
            or (coda == "c" and rest[i] == 'h')):
        return tone_tail(i + 1)
    return i > 0 and tone_tail(i)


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
                # Kéo dài sau dấu (meof+oo=mèooo): cụm đôi/ba hoặc
                # nguyên âm lặp >=2 sau phím dấu (casaa/chusuu) thì
                # phím dấu vẫn là dấu; casa/sara giữ literal.
                _eff_now = _eff_cluster(st)
                _elong = (len(_eff_now) >= 2 and nxt in _eff_now) or (
                    idx + 2 < len(text) and text[idx + 2] == nxt
                    and nxt in _eff_now)
                # Phím dấu chen giữa nguyên âm và chữ gấp đôi mà
                # phần sau đóng âm tiết (gafan=gần, cafau=cầu,
                # mirror v3.1): vẫn là dấu (asap=ấp, exec=ễc,
                # param=pẩm, reset=rết); casa/sara mở giữ literal
                # cấu trúc hai âm tiết.
                _after = text[idx + 2] if idx + 2 < len(text) else ''
                _closed = eff in CANCEL_PAIRS and (
                    len(st.vowel) + 1 > len(eff) or
                    (bool(_after) and (
                        _after in "cmnpt" or
                        eff + _after in ("aau", "aay", "eeu", "ooi"))))
                if not _elong and not _closed and (eff in CANCEL_PAIRS or (
                        eff not in VOWEL_CLUSTERS and eff not in CLUSTER_PREFIXES)):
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
                # v3.8: gấp đôi mũ a/e/o sau phụ âm cuối ghép mũ
                # (cana = cân, tene = tên, cono = côn, casna = cấn).
                if _eff_of(st.onset, st.vowel + ch) in ("aa", "ee", "oo") \
                        and _modifier_rest_completes(
                            text, idx, st.coda, False):
                    st.vowel += ch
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
                    ("aau", "aay", "eeu", "ooi"):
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
            # v3.8: gấp đôi mũ sau đuôi lướt ghép mũ (caia = câi,
            # coio = côi, ceue = cêu, casia = cấi).
            _eff_glide = _eff_cluster(st)
            if _eff_glide in ("ai", "ao", "au", "ay", "oi", "eu", "eo") \
                    and ch == _eff_glide[0] \
                    and _modifier_rest_completes(text, idx, st.coda, True):
                dem = st.vowel[:len(st.vowel) - len(_eff_glide)]
                st.vowel = dem + _eff_glide[0] + _eff_glide
                continue
            cand = st.vowel + ch
            eff = _eff_of(st.onset, cand)
            if st.tone and eff in ("aa", "ee", "oo") \
                    and len(cand) == len(eff) and not (
                    idx + 1 < len(text) and (
                        text[idx + 1] in "cmnpt" or
                        eff + text[idx + 1] in
                        ("aau", "aay", "eeu", "ooi"))):
                # casaa=cáaa: gấp đôi sau dấu là kéo dài ở đuôi,
                # trừ đóng âm tiết gafan=gần/cafau=cầu (v3.1).
                st.suffix += ch
            elif eff == "eu" and not (
                    idx + 1 < len(text) and text[idx + 1] == 'e'):
                # eu chỉ đệm của ceue = cêu; resume/refuse literal.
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
    return st



def _is_tone_cancel_literal_tail(st):
    """Đuôi sau đúp phím dấu hủy dấu sạch: chữ dấu lặp (hass/misss/
    offf) và/hoặc một phụ âm cuối Việt sau một chữ dấu (tesst=test).
    Đuôi trộn nguyên âm (coffee/hassle) không qua cổng này."""
    cancel = st.tone_cancelled_by
    if not cancel or not st.suffix or st.suffix[0] != cancel:
        return False
    i = 0
    while i < len(st.suffix) and st.suffix[i] == cancel:
        i += 1
    if i == len(st.suffix):
        return True
    return i == 1 and st.suffix[1:] in VALID_CODAS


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
        if (i == len(text) - 1 and c in TONE_KEYS and not st.tone
                and st.suffix and st.suffix[-1] == c
                and (len(st.suffix) == 1
                     or all(_is_vowel(x) for x in st.suffix[:-1]))):
            continue
        if (st.coda and st.coda[-1] == c and st.suffix
                and all(x == c for x in st.suffix)):
            continue
        return True
    suffix = st.suffix
    if not suffix:
        return False
    has_vowel = any(_is_vowel(c) for c in suffix)
    has_cons = any(not _is_vowel(c) for c in suffix)
    if has_vowel and has_cons:
        cancel_suffix = (
            len(suffix) >= 2 and all(_is_vowel(c) for c in suffix[:-1])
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
        if suffix == "h" and text.endswith("sh") and st.tone == 1:
            return True
    if has_vowel and st.coda and st.tone:
        before = len(text) - len(suffix) - 1
        if before >= 0 and text[before] in TONE_KEYS:
            return True
    return False


MODIFIED_OPEN_CLUSTERS = {"aa", "ee", "oo", "aw", "ow", "uw",
                          "uee", "uoo"}


def _is_literal_token(raw, text, st):
    # Chỉ cấu trúc: replay literal (class/casa) hoặc không thể là
    # một âm tiết Việt (access/server/coffee). Telex hợp lệ
    # (test/has/down/beef) không bao giờ literal.
    return (st.literal is not None
            or _is_impossible_vietnamese(text, st))


def is_literal_token(raw):
    if not raw:
        return False
    return _is_literal_token(raw, raw.lower(), _replay(raw))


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
        else:
            allow_ie = bool(st.tone or st.coda)
            cluster = _apply_tone(
                _apply_vowel_marks(_eff_cluster(st), allow_ie), st.tone)
        result = _eff_onset(st) + cluster + st.coda + st.suffix
    return _apply_case(result, capitalized, all_caps)


def should_resume_telex_after_backspace(raw, key):
    # Port TelexEngine.shouldResumeTelexAfterBackspace (v4.2,
    # loi user 19/12: nhawse xoa e con nhaws van khoa literal
    # nen go lai c ra nhawsc, phai xoa het tu). Mo lai Telex
    # khi buffer da ve am tiet/prefix Viet hoac phim moi khep
    # thanh am tiet Viet (casa + n = can sac); chi giu khoa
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
    # v3.8: bỏ 1-2 phím rồi dời một phím (casna -> casa -> caas
    # = cấ), trần 16 phím thô, chỉ khi bỏ thẳng đều trượt.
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
    ("usb", "úb"), ("url", "ủl"), ("os", "ó"), ("ux", "ũ"),
    ("swipe", "sưipe"), ("airpay", "ảipay"), ("ross", "ros"),
    ("paste", "páte"), ("cursor", "cuổ"), ("basis", "bais"),
    ("cursors", "cuố"), ("cisco", "cíco"), ("asus", "aus"),
    ("wix", "ữi"), ("suse", "sué"), ("bosch", "bóch"),
    ("corsair", "coải"), ("pes", "pé"), ("census", "cenus"),
    ("oasis", "oais"), ("haste", "háte"), ("chaste", "cháte"),
    # Chỉ tiếng Việt: thirst/mercy/... là chuỗi Telex hợp lệ nên
    # ra tiếng Việt; họ z compose nguyên token literal cấu trúc
    # (gõ thật từng phím z gỡ dấu, xem KEYSEQ).
    ("thirst", "thít"), ("mercy", "mẻcy"), ("casino", "cáino"),
    ("basil", "báil"), ("murmur", "mumur"), ("basin", "báin"),
    ("mason", "máon"), ("maximize", "maximize"),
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
    ("chats", "chát"), ("sara", "sara"),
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
    ("was", "ứa"), ("win", "ưin"), ("wrong", "ưởng"),
    ("swim", "sưim"), ("twin", "tưin"), ("two", "tươ"),
    ("asap", "ấp"), ("exec", "ễc"), ("param", "pẩm"),
    ("masan", "mấn"), ("saran", "sẩn"), ("reset", "rết"),
    ("aaps", "ấp"), ("reets", "rết"), ("paarm", "pẩm"),
    ("cheese", "chếe"), ("choosing", "chốing"),
    ("casa", "casa"), ("sara", "sara"),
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
    ("tese", "tese"), ("coon", "côn"), ("coos", "cố"), ("coso", "coso"),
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
    ("coffee", "coffee"), ("office", "office"), ("casb", "cáb"),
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
    ("wwas", "was"), ("dddos", "ddos"), ("laaw", "lâw"),
    ("server", "server"), ("coffee", "coffee"),
    ("different", "different"), ("hassle", "hassle"),
    ("miss", "mis"), ("boss", "bos"), ("off", "of"),
    ("cheese", "chếe"), ("caasa", "cấa"), ("cawsw", "cắw"),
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
    ("horizon", "hôin"), ("Horizon", "Hôin"),
    ("HORIZON", "HÔIN"), ("maximize", "maimie"),
    ("Maximize", "Maimie"), ("corazon", "coaon"),
    ("arizona", "aiona"), ("marzipan", "maipan"),
    ("hertz", "het"), ("berzerk", "bểk"), ("narzo", "nao"),
    ("isuzu", "iuu"),
    ("thirst", "thít"), ("mercy", "mẻcy"), ("casino", "cáino"),
    ("basil", "báil"), ("cansz", "can"), ("hasz", "ha"),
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
    # không literal, z gỡ dấu; casa/sara/server cấu trúc literal.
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
            ("casa", True, None), ("sara", True, None),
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
