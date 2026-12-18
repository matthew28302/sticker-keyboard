# -*- coding: utf-8 -*-
"""
Port Python trung thực của TelexEngine.kt v2.4 (máy trạng thái replay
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
    "ai", "ao", "au", "ay", "eo", "ia", "ie", "iu", "oa", "oe", "oi",
    "ua", "ue", "ui", "uo", "uy", "ye",
    "aau", "aay", "eeu", "iee", "yee", "ieu", "yeu", "uye", "uyee",
    "uoi", "oai", "oay", "uay", "uya", "oeo", "ooi", "ieeu", "yeeu",
    "uee", "uoo", "uooi", "uaay",  # đệm u + gấp đôi: thuế/luôn/tuổi/khuấy
    "uau", "oau",
    "uow", "uwo", "wuo", "uwa", "uaw", "wua", "owi", "uwi", "uwu",
    "oiw", "uiw", "uoiw", "uwoi", "uowi", "uowu", "uwou", "owu",
}
CLUSTER_PREFIXES = set()
for _c in VOWEL_CLUSTERS:
    for _i in range(1, len(_c)):
        CLUSTER_PREFIXES.add(_c[:_i])
CANCEL_PAIRS = {"aa", "ee", "oo", "aw", "ow", "uw"}
# Từ điển Anh đóng gói: đọc thẳng từ EnglishWordlist.kt (5.822 từ)
# để mirror không lệch danh sách với code thật.
import pathlib as _pathlib
import re as _re
_wordlist_kt = (_pathlib.Path(__file__).resolve().parent.parent
                / "app/src/main/java/com/meowlish/stickerkeyboard"
                / "telex/EnglishWordlist.kt").read_text()
ENGLISH_WORDS = set()
for _chunk in _re.findall(r'"([a-z ]+)"', _wordlist_kt):
    ENGLISH_WORDS.update(_chunk.split())
# Tập tiền tố từ điển (vòng sửa 7): phím z tra buffer + z có
# phải tiền tố từ Anh không, mirror EnglishWordlist.prefixes.
ENGLISH_PREFIXES = set()
for _w in ENGLISH_WORDS:
    for _i in range(1, len(_w) + 1):
        ENGLISH_PREFIXES.add(_w[:_i])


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
                # mirror v3.1): vẫn là dấu; casa/sara mở giữ
                # literal, asap/exec/param/masan/saran/reset từ
                # điển Anh thắng.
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
        if st.suffix or st.cluster_cancelled or st.onset_cancelled:
            st.suffix += ch
            continue
        if _is_vowel(ch) or ch == 'w':
            if not st.vowel and not st.coda:
                st.vowel = ch
                continue
            if st.coda:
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
            if st.vowel == 'w' and ch == 'w':
                st.cluster_cancelled = True
                continue
            # Chỉ hủy khi lặp phím biến đổi (vowel[1]); uw+u là cụm ưu.
            if len(st.vowel) == 2 and st.vowel in CANCEL_PAIRS and \
                    ch == st.vowel[1]:
                st.cluster_cancelled = True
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
                # j chỉ là phụ âm đầu trước cụm mũ/móc (jooj=jộ)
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



def _is_english_base(base):
    # Mirror v2.7: gốc phái sinh Anh luôn có nguyên âm; phụ âm
    # đầu Việt ch/gh/kh/ng/ph/th/tr (viết tắt trong từ điển)
    # không phải gốc -ism/-ist (phis+m=phím, không phải phism).
    if not any(c in "aeiouy" for c in base):
        return False
    if base in ENGLISH_WORDS:
        return True
    if len(base) > 2 and base[-1] == base[-2] and base[:-1] in ENGLISH_WORDS:
        return True
    # i->y chi goc >=4 (happi->happy); mai/tai/sai la am tiet Viet
    if len(base) > 3 and base[-1] == "i" and base[:-1] + "y" in ENGLISH_WORDS:
        return True
    return False


def _is_english_word(text):
    """Mirror TelexEngine.isEnglishWord (từ điển + hậu tố Anh)."""
    if text in ENGLISH_WORDS:
        return True
    n = len(text)
    suffixes = [
        (7, "ness", 4), (7, "less", 4), (7, "ments", 5), (6, "ment", 4),
        (6, "fully", 5), (6, "nesses", 6), (5, "ally", 4), (5, "able", 4),
        (5, "ible", 4), (5, "ence", 4), (5, "ance", 4), (5, "ship", 4),
        (5, "hood", 4), (5, "eous", 4), (5, "ious", 4), (5, "tion", 4),
        (5, "sion", 4), (4, "ful", 3), (4, "ous", 3), (4, "ive", 3),
        (4, "ity", 3), (4, "ism", 3), (4, "ist", 3), (4, "ists", 4),
        (4, "ize", 3), (4, "ise", 3), (4, "age", 3), (4, "ure", 3),
        (4, "ory", 3), (4, "ary", 3), (4, "ery", 3),
    ]
    for min_len, suf, cut in suffixes:
        if n > min_len and text.endswith(suf):
            if _is_english_base(text[:n - cut]):
                return True
            if suf == "ally" and _is_english_base(text[:n - 2]):
                return True
            if suf == "ity" and _is_english_base(text[:n - 3] + "e"):
                return True
    if n > 4 and text.endswith("ies"):
        if _is_english_base(text[:n - 3] + "y"):
            return True
    if n > 5 and text.endswith("ing"):
        if _is_english_base(text[:n - 3]) or _is_english_base(text[:n - 3] + "e"):
            return True
    if n > 5 and text.endswith("ers"):
        if _is_english_base(text[:n - 3]):
            return True
    if n > 5 and text.endswith("est"):
        if _is_english_base(text[:n - 3]):
            return True
    if n > 4 and text.endswith("ed"):
        if _is_english_base(text[:n - 2]) or _is_english_base(text[:n - 1]):
            return True
    if n > 4 and text.endswith("er"):
        if _is_english_base(text[:n - 2]) or _is_english_base(text[:n - 1]):
            return True
    if n > 4 and text.endswith("ly"):
        if _is_english_base(text[:n - 2]):
            return True
    if n > 4 and text.endswith("es"):
        if _is_english_base(text[:n - 2]) or _is_english_base(text[:n - 1]):
            return True
    if n > 3 and text.endswith("s"):
        if _is_english_base(text[:n - 1]):
            return True
    return False


def _is_impossible_vietnamese(text, st):
    """Mirror TelexEngine.isImpossibleVietnamese (vòng sửa 3)."""
    if any(not ("a" <= c <= "z") for c in text):
        return True
    if text.startswith("www"):
        return True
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
GLIDE_FINAL_CLUSTERS = {
    "ai", "ao", "au", "ay", "eo", "iu", "oa", "oe", "oi", "ui",
    "uy", "aau", "aay", "eeu", "ieu", "yeu", "uoi", "oai", "oay",
    "uay", "uya", "oeo", "ooi", "ieeu", "yeeu", "uooi", "uaay",
    "uau", "oau", "owi", "oiw", "uwi", "uiw", "uoiw", "uwoi",
    "uowi", "uowu", "uwou",
}
STOP_CODAS = {"c", "ch", "p", "t"}

# Re-audit cuối v2.9: Việt cực thường thắng phái sinh Anh gốc+-s
# (mays=máy, trais=trái, vias=vía); chaos/hair/chair/vary/days/
# pays/says giữ Anh. Danh sách homograph có chủ đích duy nhất
# ngoài cơ chế khóa dưới. may/mary/marys/via không đổi.
VIETNAMESE_WINS_DERIVED = {"mays", "trais", "vias"}


def _is_vietnamese_lock(raw, text, st):
    """Mirror TelexEngine.isVietnameseLock (v3.3, user chốt ưu
    tiên tiếng Việt/không nhảy loạn sau lỗi ddos=đó): âm tiết
    Việt sạch + marker Telex rõ thì Việt thắng lớp Anh ở mọi
    đường compose/is_literal_token/remove_tone/backspace.
    Marker: phụ âm đầu dd; cặp aa/uw liền nhau (caa=câ); cặp
    ee/oo/aw/ow liền nhau + dấu thanh (beef=bề, door=dổ,
    aws=ắ, laws=lắ, rooms=rốm, keeps=kếp, downs=dớn, soos=số).
    Viết tắt/toàn hoa/hoa bất thường có trực tiếp trong từ
    điển giữ Anh (DDoS/DDOS/AWS/BEEF/DOOR); thường/hoa đầu
    khóa Việt; phái sinh toàn hoa SOOS/MAYS giữ Việt.
    Không khóa (Anh có chủ đích): chỉ dấu thanh không mũ/móc/
    dd (has/is/test/chest/list/songs/chats/days/chaos/hair),
    ee/oo/aw/ow không dấu trong từ điển (bee/see/tree/law/
    keep/meet/soon/down/town/chown; been/teen/moon/room/how
    không trong từ điển vẫn Việt), w phụ âm đầu Anh (was/win/
    wrong/swim/twin/two/kw/tws), dấu chen trước gấp đôi cặp
    không liền (asap/exec/param/masan/saran/reset; aaps/reets/
    paarm vẫn khóa), cấu trúc literal/đuôi thừa/hủy mũ
    (casa/sara/java/cheese/google/book/coffee/access/info),
    âm vị không thể Việt (choosing cụm ôi+ng, coda c/ch/p/t
    dấu huyền/hỏi/ngã).
    """
    if text in VIETNAMESE_WINS_DERIVED:
        return True
    if (st.literal is not None or st.suffix or st.cluster_cancelled
            or st.onset_cancelled or not st.vowel):
        return False
    plain_or_title = raw == text or (
        raw[:1].isupper() and raw[1:] == text[1:])
    if not plain_or_title and text in ENGLISH_WORDS:
        return False
    if st.coda and _eff_cluster(st) in GLIDE_FINAL_CLUSTERS:
        return False
    if st.coda in STOP_CODAS and st.tone not in (0, 1, 5):
        return False
    if st.onset == "dd":
        return True
    cluster = _eff_cluster(st)
    if ("aa" in cluster and "aa" in text) or \
            ("uw" in cluster and "uw" in text):
        return True
    if not st.tone:
        return False
    return any(pair in cluster and pair in text
               for pair in ("ee", "oo", "aw", "ow"))


def _is_literal_token(raw, text, st):
    return (not _is_vietnamese_lock(raw, text, st)
            and (st.literal is not None or _is_english_word(text)
                 or _is_impossible_vietnamese(text, st)))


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
    # Buffer dở + z là tiền tố từ Anh (horiz/maximiz/coraz/
    # ariz/marz/hertz/berz): z là chữ Anh, không gỡ dấu.
    if raw.lower() + "z" in ENGLISH_PREFIXES:
        return None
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


def compose(raw):
    if not raw:
        return raw
    capitalized = raw[0].isupper()
    all_caps = all(not ch.isalpha() or ch.isupper() for ch in raw)
    text = raw.lower()
    st = _replay(raw)
    if not _is_vietnamese_lock(raw, text, st) \
            and _is_english_word(text):
        return raw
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

    for k in range(1, min(4, len(raw)) + 1):  # beefs=bế -> b bỏ 4 phím
        found = search(window_from, k, set())
        if found is not None:
            return found
    # gafan=gần/cafau=cầu (v3.1): bỏ ký tự cuối + dời phím dấu
    # xuống cuối (gaaf/caaf) mới compose đúng gầ/cầ.
    trimmed = raw[:-1]
    for i, ch in enumerate(trimmed):
        if ch.lower() in TONE_KEYS:
            moved = trimmed[:i] + trimmed[i + 1:] + ch
            if compose(moved) == target:
                return moved
            break
    return raw[:-1]

MAX_COMPOSING_RAW = 48  # mirror StickerKeyboardService (vòng sửa 4)


class KeyboardSim:
    """Mô phỏng Service: append-only, z gỡ dấu, trần buffer 48 +
    đuôi token dài literal (vòng sửa 4 audit r3)."""

    def __init__(self):
        self.composing = ""
        self.committed = ""
        self.literal_tail = False

    def _composed(self):
        return self.composing if self.literal_tail else compose(self.composing)

    def display(self):
        return self.committed + (self._composed() if self.composing else "")

    def _commit(self):
        if self.composing:
            self.committed += self._composed()
            self.composing = ""
        self.literal_tail = False

    def press(self, key):
        ch = key
        if ch.isdigit():
            # Số giữa token dài literal: đuôi chữ sau vẫn literal.
            in_long = self.literal_tail or (
                len(self.composing) > 12
                and compose(self.composing) == self.composing)
            self._commit()
            self.committed += ch
            self.literal_tail = in_long
            return self.display()
        # Đuôi literal đã xóa hết buffer: chỉ còn literal khi ký tự
        # trước con trỏ vẫn là chữ/số của token dài.
        if not self.composing and self.literal_tail:
            if not self.committed or not self.committed[-1].isalnum():
                self.literal_tail = False
        if len(self.composing) >= MAX_COMPOSING_RAW:
            self._commit()
            self.literal_tail = True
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
            # Xoa lui tu token Anh/literal: tien to giu literal
            if not self.literal_tail and is_literal_token(self.composing):
                self.literal_tail = True
            self.composing = (self.composing[:-1] if self.literal_tail
                              else backspace(self.composing))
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
    ("ter", "tẻ"), ("tenor", "tenor"), ("ass", "as"), ("tess", "tess"),  # r5: ten Tess vao tu dien
    ("usb", "usb"), ("url", "url"), ("os", "os"), ("ux", "ux"),
    ("swipe", "swipe"), ("airpay", "airpay"), ("ross", "ross"),
    ("paste", "paste"), ("cursor", "cursor"), ("basis", "basis"),
    ("cursors", "cursors"), ("cisco", "cisco"), ("asus", "asus"),
    ("wix", "wix"), ("suse", "suse"), ("bosch", "bosch"),
    ("corsair", "corsair"), ("pes", "pes"), ("census", "census"),
    ("oasis", "oasis"), ("haste", "haste"), ("chaste", "chaste"),
    # vòng sửa 7 (audit r6): nhóm thirst/... + họ z
    ("thirst", "thirst"), ("mercy", "mercy"), ("casino", "casino"),
    ("basil", "basil"), ("murmur", "murmur"), ("basin", "basin"),
    ("mason", "mason"), ("maximize", "maximize"),
    ("horizon", "horizon"), ("corazon", "corazon"),
    ("arizona", "arizona"), ("marzipan", "marzipan"),
    ("hertz", "hertz"), ("berzerk", "berzerk"), ("narzo", "narzo"),
    ("isuzu", "isuzu"),
    ("Thirst", "Thirst"), ("MAXIMIZE", "MAXIMIZE"),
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
    ("hello", "hello"), ("test", "test"), ("tests", "tests"),
    ("chats", "chats"), ("sara", "sara"),
    ("ddd", "dd"), ("dd", "đ"), ("ddi", "đi"),
    # v3.3 lỗi user video 18/12: ddos = đó (từ điển Anh/IT có
    # "ddos" cho DDoS từng lật đo -> ddos ở phím s cuối, mọi
    # tốc độ). Dạng thường Việt thắng, viết tắt hoa giữ Anh.
    ("ddos", "đó"), ("Ddos", "Đó"), ("DDoS", "DDoS"),
    ("DDOS", "DDOS"), ("ddof", "đò"), ("ddor", "đỏ"),
    ("ddox", "đõ"), ("ddoj", "đọ"), ("ddaay", "đây"),
    ("ddays", "đáy"), ("ddoos", "đố"),
    # Khóa tiếng Việt v3.3 (user: ưu tiên tiếng Việt, không
    # nhảy loạn): mũ/móc/dd + dấu thắng từ điển Anh dạng
    # thường/hoa đầu, viết tắt hoa giữ Anh, dấu thanh thường/
    # w đầu Anh/mũ không dấu/dấu chen trước gấp đôi giữ Anh.
    ("aws", "ắ"), ("Aws", "Ắ"), ("AWS", "AWS"),
    ("beef", "bề"), ("Beef", "Bề"), ("BEEF", "BEEF"),
    ("door", "dổ"), ("Door", "Dổ"), ("DOOR", "DOOR"),
    ("laws", "lắ"), ("rows", "rớ"), ("bees", "bế"),
    ("fees", "fế"), ("trees", "trế"), ("rooms", "rốm"),
    ("keeps", "kếp"), ("downs", "dớn"), ("soons", "sốn"),
    ("boost", "bốt"), ("troops", "trốp"), ("caa", "câ"),
    ("Caa", "Câ"), ("CAA", "CAA"),
    ("keep", "keep"), ("down", "down"), ("soon", "soon"),
    ("tree", "tree"), ("see", "see"), ("law", "law"),
    ("has", "has"), ("is", "is"), ("as", "as"), ("us", "us"),
    ("if", "if"), ("of", "of"), ("its", "its"), ("we", "we"),
    ("way", "way"), ("test", "test"), ("chest", "chest"),
    ("list", "list"), ("songs", "songs"), ("chats", "chats"),
    ("was", "was"), ("win", "win"), ("wrong", "wrong"),
    ("swim", "swim"), ("twin", "twin"), ("two", "two"),
    ("asap", "asap"), ("exec", "exec"), ("param", "param"),
    ("masan", "masan"), ("saran", "saran"), ("reset", "reset"),
    ("aaps", "ấp"), ("reets", "rết"), ("paarm", "pẩm"),
    ("cheese", "cheese"), ("choosing", "choosing"),
    ("casa", "casa"), ("sara", "sara"),
    ("been", "bên"), ("teen", "tên"), ("moon", "môn"),
    ("lafm", "làm"), ("gafan", "gần"),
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
    ("cuawr", "cửa"), ("cuwra", "cửa"), ("bias", "bias"), ("bais", "bái"),  # r6: bias Anh thang, bia go bisa
    ("mowis", "mới"), ("mosiw", "mới"), ("tusw", "tứ"), ("casw", "cắ"),
    ("cosw", "cớ"), ("cawn", "căn"), ("canw", "căn"), ("caswn", "cắn"),
    ("cansw", "cắn"), ("caan", "cân"), ("cana", "cana"),
    ("caas", "cấ"),  # audit cuối v2.9: cấ thắng phái sinh caa+s ("casa", "casa"), ("ceen", "cên"), ("tees", "tế"),
    ("tese", "tese"), ("coon", "côn"), ("coos", "cố"), ("coso", "coso"),
    ("giups", "giúp"), ("gias", "giá"), ("giuwx", "giữ"), ("quys", "quý"),
    ("gif", "gì"), ("gis", "gí"), ("chuyeenj", "chuyện"),
    ("nguyeenx", "nguyễn"), ("dduowcj", "được"), ("ruowuj", "rượu"),
    ("nguowif", "người"), ("quyeenr", "quyển"), ("thuyr", "thuỷ"),
    ("khuys", "khuý"), ("muowif", "mười"), ("hieeur", "hiểu"),
    ("ddieeuf", "điều"), ("ngooif", "ngồi"),
    # --- tiếng Anh / tự ngừng bỏ dấu ---
    ("google", "google"), ("check", "check"), ("send", "send"),
    ("file", "file"), ("face", "face"), ("next", "next"),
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
]
BACKSPACE_CASES = [
    ("if", "i", "i"), ("cas", "c", "c"), ("aaf", "", ""),
    ("aa", "", ""), ("dd", "", ""), ("tieengs", "tieens", "tiến"),
    ("as", "a", "a"), ("tw", "t", "t"), ("w", "", ""),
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
]
KEYSEQ_CASES = [
    ("ter", "tẻ"), ("terr", "ter"), ("tenorr", "tenor"),
    ("ass", "as"), ("fasf", "fà"), ("casz", "ca"),
    ("tieengs", "tiếng"), ("tieesng", "tiếng"), ("class", "class"),
    ("hello\n", "hello\n"), ("hello\n\n", "hello\n\n"),
    ("ifB", "i"), ("casB", "c"), ("tieengsB", "tiến"),
    ("aaB", ""), ("ddB", ""), ("chao ", "chao "),
    ("chao hello ", "chao hello "), ("w", "ư"), ("ww", "w"),
    ("test", "test"), ("tenor", "tenor"),
    # v2.4: chuỗi phím video từng phím một
    ("c", "c"), ("ch", "ch"), ("chu", "chu"), ("chus", "chú"),
    ("chusi", "chúi"), ("chusii", "chúii"), ("chusiii", "chúiii"),
    ("Chusi", "Chúi"), ("Chusii", "Chúii"),
    ("vuowfn", "vườn"), ("vuowfnn", "vườnn"), ("vuowfnnn", "vườnnn"),
    ("vuownf", "vườn"), ("vuwownf", "vườn"), ("vuonwf", "vườn"),
    # z gỡ toàn bộ dấu kể cả đã thay dấu; z không dấu là chữ z
    ("casfz", "ca"), ("chusiz", "chui"), ("vuowfnz", "vươn"),
    ("caz", "caz"), ("z", "z"),
    # vòng sửa 7: z là chữ Anh khi buffer+z là tiền tố từ điển
    # (horizon/maximize gõ thật từng phím), z gỡ dấu Việt giữ nguyên
    ("horizon", "horizon"), ("Horizon", "Horizon"),
    ("HORIZON", "HORIZON"), ("maximize", "maximize"),
    ("Maximize", "Maximize"), ("corazon", "corazon"),
    ("arizona", "arizona"), ("marzipan", "marzipan"),
    ("hertz", "hertz"), ("berzerk", "berzerk"), ("narzo", "narzo"),
    ("isuzu", "isuzu"),
    ("thirst", "thirst"), ("mercy", "mercy"), ("casino", "casino"),
    ("basil", "basil"), ("cansz", "can"), ("hasz", "hasz"),
    ("excellentz", "excellentz"),
    # backspace từng phím sau dấu tự do
    ("chusiB", "chú"), ("chusiiB", "chúi"), ("vuowfnB", "vườ"),
    # vòng sửa 2: chuỗi phím cụm mới + ưu + z gỡ dấu ưu
    ("thuees ", "thuế "), ("luoon ", "luôn "), ("huwux ", "hữu "),
    ("hueesB", "hu"), ("luoonB", "luô"), ("huwuxB", "hữ"),
    ("huwuxz", "hưu"), ("luwu", "lưu"), ("cuwus", "cứu"),
    # v3.3: lặp đó + chốt space, đó là/đây, viết tắt Anh, z/B
    ("ddos ", "đó "), ("ddos ddos ddos ", "đó đó đó "),
    ("Ddos ", "Đó "), ("ddos laf ", "đó là "),
    ("ddaay ", "đây "), ("ddos ddaay ", "đó đây "),
    ("DDoS ", "DDoS "), ("DDOS ", "DDOS "),
    ("ddosz", "đo"), ("ddosB", "đ"), ("DDoSB", "DDo"),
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
    # Khóa Việt từng phím: door/aws/rooms ổn định từ marker,
    # beef/laws/keeps gốc mũ không dấu giữ Anh (bee/law/keep)
    # rồi phím dấu cuối khóa Việt, không lật ngược lại Anh.
    ("door", ["d", "do", "dô", "dổ"]),
    ("aws", ["a", "ă", "ắ"]),
    ("rooms", ["r", "ro", "rô", "rôm", "rốm"]),
    ("beef", ["b", "be", "bee", "bề"]),
    ("laws", ["l", "la", "law", "lắ"]),
    ("keeps", ["k", "ke", "kê", "keep", "kếp"]),
    ("test", ["t", "te", "té", "test"]),
    ("has", ["h", "ha", "has"]),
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
    # v3.3 ddos: literal/z theo dạng hoa (Service backspace/z
    # dựa is_literal_token + remove_tone, không chỉ compose).
    for raw, exp_literal, exp_remove in (
            ("ddos", False, "ddo"), ("Ddos", False, "Ddo"),
            ("DDoS", True, None), ("DDOS", True, None),
            ("beef", False, "bee"), ("Beef", False, "Bee"),
            ("BEEF", True, None), ("door", False, "doo"),
            ("aws", False, "aw"), ("AWS", True, None),
            ("rooms", False, "room"), ("keeps", False, "keep"),
            ("keep", True, None), ("test", True, None),
            ("has", True, None), ("asap", True, None),
            ("casa", True, None), ("sara", True, None)):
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
