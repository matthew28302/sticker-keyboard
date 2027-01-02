# -*- coding: utf-8 -*-
"""
Corpus Anh cũ dưới quy tắc CHỈ tiếng Việt (user chốt 16:12
18/12/2026, bỏ hẳn từ điển Anh): token corpus là chuỗi Telex hợp
lệ thì ra tiếng Việt ổn định (VIET_READINGS khóa từng cách đọc,
gõ thật từng phím + space), token không thể là một âm tiết Việt
thì literal cấu trúc nguyên văn (access/coffee/server/wordpress
không mất chữ). Không còn kỳ vọng "tiếng Anh giữ nguyên" nhờ từ
điển; câu support Anh cũ đọc Việt ở token Telex hợp lệ
(SENTENCE_READINGS). Tiếng Việt chuẩn/homograph/token dài/
backspace/z vẫn khóa như cũ, cập nhật theo quy tắc mới.
Mirror compose/gõ thật đọc từ telex_test.py.
Chạy: python3 tests/english_corpus_test.py
"""
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from telex_test import (  # noqa: E402
    KeyboardSim, compose, remove_tone, backspace)

ROOT = pathlib.Path(__file__).resolve().parent.parent
TELEX_KT = (ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
            / "telex/TelexEngine.kt").read_text()
SERVICE_KT = (ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
              / "StickerKeyboardService.kt").read_text()

passed = failed = 0


def check(name, cond):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name)


def typed_ok(word):
    """Gõ thật từng phím + space qua KeyboardSim: kỳ vọng là cách
    đọc Việt trong VIET_READINGS, không có trong bảng thì literal
    cấu trúc nguyên văn. Kiểm gõ thật, không chỉ compose nguyên
    token — lớp z horizon/maximize chỉ lộ khi gõ từng phím."""
    kb = KeyboardSim()
    for ch in word:
        kb.press(ch)
    kb.space()
    return kb.display() == VIET_READINGS.get(word, word) + " "


# v4.8: cum mo + coda khong phai am tiet Viet nen cac
# token kieu casino/win/music/warm/maximize nay literal
# cau truc, bo khoi bang doc Viet (horizon con hoion do z).
# Cách đọc Việt gõ thật của corpus Anh cũ (756 token Telex hợp lệ
# ra tiếng Việt; token không có trong bảng là literal cấu trúc
# nguyên văn). Bảng khóa hồi quy quy tắc chỉ tiếng Việt: đổi
# hành vi bất kỳ token nào là test đỏ, phải chủ ý cập nhật.
# v7.5 oracle không tự thêm mũ/dấu/chữ: w đơn giữ nguyên
# (warm/wrong/two literal, chỉ uw/ow/aw mới móc), ie/ye/uo/ue
# giữ chữ thường (die/hue/true literal, life=liè do phím f),
# ew không thành ê (new/few literal); chỉ iee/yee/uoo/uee
# (phím nguyên âm đôi thật) mới có mũ. Commit khôi phục đôi
# marker literal (office/coffee/messenger nguyên đôi).
VIET_READINGS = {
    # v4.3 rule tổng quát thả dấu tự do (choxo = chỗ): token
    # Anh trùng chuỗi âm tiết Việt dấu/gấp đôi xen kẽ ra tiếng
    # Việt như reset/saran đã chốt; literal cấu trúc giữ nguyên.
    'there': 'there', 'choose': 'choose',
    'ajazz': 'ajaz', 'desert': 'desert',
    'here': 'here', 'loose': 'loose', 'mere': 'mere',
    'refer': 'refer', 'refers': 'refers', 'reuse': 'reuse',
    'safari': 'safari', 'sara': 'sara', 'therefore': 'therefore', 'these': 'these',
    # v3.9 oa + w móc thành oă (hoawjc = hoặc): toward trùng
    # chuỗi Telex tự do owa + r hỏi ra tiếng Việt như photo/theme.
    # v3.8 thả dấu tự do (đ/mũ xen/sau coda/đuôi lướt) dưới đây:
    'vertex': 'vertex',
    'versus': 'versus',
    'themes': 'themes',
    'theme': 'theme',
    'sense': 'sense',
    'sata': 'sata',
    'queue': 'queue',
    'poco': 'poco',
    'photos': 'photos',
    'photo': 'photo',
    'noto': 'noto',
    'neue': 'neue',
    'motor': 'motor',
    'mono': 'mono',
    'momo': 'momo',
    'meter': 'meter',
    'honor': 'honor',
    'hermes': 'hermes',
    'genre': 'genre',
    'gene': 'gene',
    'dude': 'dude',
    'didn': 'didn',
    'did': 'did',
    'dense': 'dense',
    'defend': 'defend',
    'data': 'data',
    'dad': 'dad',
    'ARIZONA': 'ARIZONA', 'ASP': 'ÁP', 'ASUS': 'ASUS',
    'Arizona': 'Arizona', 'Asp': 'Áp', 'Asus': 'Asus', 'BASIS': 'BASIS', 'BERZERK': 'BERZERK', 'BOSCH': 'BOSCH',
    'Basis': 'Basis', 'Berzerk': 'Berzerk',
    'Bess': 'Bes', 'Bosch': 'Bosch',
    'CHASTE': 'CHASTE', 'CISCO': 'CISCO', 'CORAZON': 'CORAZON', 'CORSAIR': 'CORSAIR',
    'CURSOR': 'CURSOR', 'Chaste': 'Chaste',
    'Chess': 'Ches', 'Cisco': 'Cisco', 'Corazon': 'Corazon', 'Corsair': 'Corsair',
    'Cursor': 'Cursor', 'Cursors': 'Cursors', 'DDOS': 'ĐÓ', 'DDoS': 'Đó',
    'Disney': 'Disney', 'Fist': 'Fít', 'Gasp': 'Gáp', 'HAS': 'HÁ',
    'HASTE': 'HASTE', 'HERTZ': 'HET', 'HORIZON': 'HORIZON', 'Has': 'Há',
    'Haste': 'Haste', 'Hertz': 'Het', 'Horizon': 'Horizon', 'Lisp': 'Líp', 'Lust': 'Lút', 'MARZIPAN': 'MARZIPAN',
    'MERCY': 'MERCY', 'MURMUR': 'MURMUR', 'Marzipan': 'Marzipan',
    'Mercy': 'Mercy', 'Miff': 'Mif',
    'Murmur': 'Murmur', 'OASIS': 'OASIS', 'OPS': 'ÓP',
    'OS': 'Ó', 'Oasis': 'Oasis', 'Ops': 'Óp', 'Os': 'Ó',
    'PASTE': 'PASTE', 'PES': 'PÉ', 'POS': 'PÓ', 'Paris': 'Paris',
    'Paste': 'Paste', 'Pes': 'Pé', 'Porsche': 'Porsche',
    'Pos': 'Pó', 'Ross': 'Ros',
    'SUSE': 'SUSE', 'SYS': 'SÝ', 'Sax': 'Sã', 'Sis': 'Sí',
    'Suse': 'Suse',
    'Sys': 'Sý', 'THIRST': 'THÍT', 'Tar': 'Tả', 'Tess': 'Tes',
    'Thirst': 'Thít', 'Thirsty': 'Thirsty', 'Tiff': 'Tif', 'UX': 'Ũ', 'Ux': 'Ũ', 'Vespa': 'Vespa', 'WIX': 'WIX', 'WTF': 'WTF',
    'Way': 'Way', 'We': 'We',
    'Wix': 'Wix', 'Wtf': 'Wtf', 'aaaa': 'aaa', 'acf': 'àc',
    'air': 'ải', 'apps': 'apps',
    'ar': 'ả', 'arc': 'ảc', 'aria': 'aria',
    'arizona': 'arizona', 'arm': 'ảm', 'army': 'army',
    'arp': 'ảp', 'art': 'ảt', 'as': 'á',
    'as soon as possible': 'as soon as possible', 'asana': 'asana', 'asap': 'asap', 'ascii': 'ascii',
    'asia': 'asia', 'asp': 'áp', 'asus': 'asus', 'aware': 'aware', 'away': 'away',
    'awe': 'awe', 'ax': 'ã', 'baff': 'baf',
    'basis': 'basis', 'bass': 'bas', 'baste': 'baste', 'bee': 'bê',
    'beep': 'bêp', 'before': 'before', 'berzerk': 'berzerk', 'berzerks': 'berzerks',
    'bess': 'bes', 'best': 'bét', 'bias': 'bía', 'biff': 'bif',
    'bingx': 'bĩng', 'boot': 'bôt',
    'bosch': 'bosch', 'bose': 'bose', 'boss': 'bos',
    'box': 'bõ', 'boxes': 'boxes', 'buff': 'buf', 'burn': 'bủn',
    'burst': 'bút', 'bury': 'bury', 'bus': 'bú', 'busy': 'busy', 'buyer': 'buyẻ', 'bypass': 'bypas',
    'cart': 'cảt', 'casio': 'casio', 'caste': 'caste', 'cert': 'cert',
    'chair': 'chải', 'chaos': 'cháo', 'chars': 'chá',
    'chart': 'chảt', 'charts': 'charts', 'chasm': 'chám', 'chaste': 'chaste',
    'cheese': 'cheese', 'chess': 'ches', 'chest': 'chét', 'chief': 'chiè',
    'chips': 'chíp', 'choji': 'choji', 'chose': 'chose',
    'chosen': 'chosen', 'chown': 'chơn', 'church': 'church', 'churn': 'chủn',
    'cisco': 'cisco', 'coast': 'coát', 'cons': 'cón', 'corazon': 'corazon', 'corazons': 'corazons', 'core': 'core', 'corn': 'cỏn',
    'corner': 'corner', 'corsair': 'corsair', 'cosmos': 'cosmos', 'cosrx': 'cosrx',
    'cost': 'cót', 'costs': 'cots', 'cues': 'cué', 'cuff': 'cuf',
    'cure': 'cure', 'curse': 'curse', 'curses': 'curses',
    'cursor': 'cursor', 'cursors': 'cursors', 'cuss': 'cus', 'daff': 'daf',
    'dart': 'dảt', 'dawn': 'dăn', 'days': 'dáy',
    'deep': 'dêp', 'desc': 'déc', 'dias': 'día',
    'dier': 'diẻ', 'diet': 'diet', 'diff': 'dif',
    'dir': 'dỉ', 'dirt': 'dỉt', 'dirty': 'dirty',
    'disney': 'disney',
    'diss': 'dis', 'dist': 'dít', 'docs': 'dóc', 'does': 'doé',
    'dose': 'dose', 'dots': 'dót', 'down': 'dơn', 'duff': 'duf',
    'duron': 'duron', 'dust': 'dút',
    'dyspo': 'dyspo', 'er': 'ẻ', 'err': 'er', 'es': 'é',
    'esc': 'éc', 'estee': 'estee', 'ex': 'ẽ', 'exec': 'exec',
    'exo': 'exo', 'exp': 'ẽp', 'expo': 'expo', 'ext': 'ẽt',
    'faff': 'faf', 'fair': 'fải', 'far': 'fả', 'farm': 'fảm',
    'fast': 'fát', 'fax': 'fã', 'fee': 'fê', 'feet': 'fêt',
    'fierce': 'fierce', 'fifa': 'fifa', 'fifty': 'fifty', 'fir': 'fỉ',
    'fira': 'fira', 'fire': 'fire', 'fires': 'fires', 'firm': 'fỉm',
    'first': 'fít', 'fist': 'fít', 'fits': 'fít', 'fix': 'fĩ',
    'fixes': 'fixes', 'foo': 'fô', 'foot': 'fôt',
    'for': 'fỏ', 'force': 'force', 'forest': 'forest',
    'form': 'fỏm', 'former': 'former', 'forms': 'forms',
    'fort': 'fỏt', 'forty': 'forty', 'fox': 'fõ', 'fur': 'fủ',
    'fuss': 'fus', 'gaps': 'gáp', 'garp': 'gảp', 'gary': 'gary',
    'gas': 'gá', 'gasp': 'gáp', 'gets': 'gets',
    'ghost': 'ghost', 'gift': 'gìt', 'girona': 'girona',
    'goes': 'goé', 'gore': 'gore', 'guess': 'gues', 'guest': 'guét', 'guff': 'guf', 'guys': 'guý',
    'hair': 'hải', 'harm': 'hảm', 'has': 'há',
    'hasp': 'háp', 'haste': 'haste', 'hero': 'hero',
    'hertz': 'het', 'hex': 'hẽ', 'hire': 'hire', 'his': 'hí',
    'horizon': 'horizon', 'horizons': 'horizons', 'horizontal': 'horizontal', 'horn': 'hỏn',
    'horse': 'horse', 'hose': 'hose', 'host': 'hót', 'huawei': 'huawei', 'hues': 'hué', 'huff': 'huf', 'hurt': 'hủt',
    'if': 'ì', 'if you need help contact us we will reply within one hour': 'if you need help contact us we will reply within one hour', 'is': 'í', 'istio': 'istio', 'isuzu': 'isuzu', 'it is working': 'it is working',
    'its': 'ít', 'keen': 'kên', 'keep': 'kêp',
    'kiss': 'kis', 'kuromi': 'kuromi',
    'lass': 'las', 'last': 'lát', 'laura': 'laura', 'law': 'lă',
    'left': 'lèt', 'lens': 'lén', 'less': 'les', 'let us know if the problem still exists': 'let us know if the problem still exists',
    'life': 'life', 'lift': 'lìt', 'lisa': 'lisa', 'lisp': 'líp',
    'list': 'lít', 'lists': 'lits', 'loaf': 'loà', 'lois': 'lói',
    'loona': 'loona', 'lorem': 'lorem', 'lori': 'lori',
    'lose': 'lose', 'loss': 'los', 'lost': 'lót', 'luff': 'luf',
    'lust': 'lút', 'maisa': 'maisa', 'major': 'major', 'manhwa': 'manhwa',
    'maps': 'máp', 'march': 'mảch', 'maria': 'maria',
    'mary': 'mary', 'marzipan': 'marzipan', 'marzipans': 'marzipans',
    'masan': 'masan',
    'mass': 'mas', 'max': 'mã',
    'meet': 'mêt',
    'mercy': 'mercy', 'mess': 'mes', 'mexc': 'mẽc', 'miff': 'mif',
    'miss': 'mis', 'mix': 'mĩ', 'mixue': 'mixue',
    'more': 'more', 'moss': 'mos', 'most': 'mót',
    'muff': 'muf', 'muji': 'muji', 'murmur': 'murmur', 'muse': 'muse',
    'must': 'mút', 'nars': 'ná',
    'narzo': 'narzo', 'nest': 'nét', 'nestjs': 'nestjs',
    'next': 'nẽt', 'nextjs': 'nextjs', 'nginx': 'nginx', 'niece': 'niece',
    'noon': 'nôn', 'nor': 'nỏ', 'norm': 'nỏm', 'norma': 'norma',
    'nose': 'nose', 'nurse': 'nurse', 'nuxt': 'nũt', 'nuxtjs': 'nuxtjs',
    'oasis': 'oasis', 'of': 'ò', 'ofc': 'òc', 'off': 'of',
    'ops': 'óp', 'or': 'ỏ', 'ora': 'ora', 'orange': 'orange', 'ore': 'ore', 'orm': 'ỏm', 'orzo': 'orzo', 'os': 'ó', 'osmo': 'osmo',
    'ospf': 'ospf', 'ost': 'ót', 'owe': 'owe', 'ox': 'õ',
    'pair': 'pải', 'pairs': 'pái', 'param': 'param', 'params': 'params',
    'paris': 'paris',
    'part': 'pảt', 'partey': 'partey', 'parts': 'parts', 'party': 'party',
    'pass': 'pas', 'past': 'pát', 'pasta': 'pasta', 'paste': 'paste',
    'paw': 'pă', 'pawmi': 'pămi', 'paxos': 'paxos', 'payoff': 'payof',
    'per': 'pẻ', 'perf': 'pè', 'pes': 'pé', 'pest': 'pét',
    'piece': 'piece', 'pins': 'pín', 'piss': 'pis',
    'pix': 'pĩ', 'please check your account has expired as soon as possible': 'please check your account has expired as soon as possible', 'please reset your password and try again': 'please reset your password and try again',
    'porco': 'porco', 'pore': 'pore', 'porsche': 'porsche',
    'port': 'pỏt', 'pos': 'pó', 'pose': 'pose', 'post': 'pót',
    'posts': 'pots', 'pox': 'põ', 'puff': 'puf', 'pure': 'pure',
    'purr': 'pur', 'purse': 'purse', 'puss': 'pus', 'qos': 'qos',
    'quiet': 'quiet', 'quux': 'quux', 'qux': 'qux',
    'raft': 'ràt', 'raw': 'ră', 'reps': 'rép', 'rescue': 'rescue', 'reset': 'reset',
    'rest': 'rét', 'riff': 'rif', 'rise': 'rise', 'roar': 'roả', 'roast': 'roát', 'root': 'rôt',
    'rosa': 'rosa', 'rose': 'rose', 'ross': 'ros', 'row': 'rơ',
    'ruff': 'ruf', 'runs': 'rún', 'sarr': 'sar', 'saw': 'să', 'sax': 'sã', 'says': 'sáy',
    'see': 'sê', 'seem': 'sêm', 'seen': 'sên', 'seep': 'sêp',
    'seeyou': 'seeyou', 'sets': 'sét', 'sir': 'sỉ', 'sire': 'sire',
    'sirui': 'sirui', 'sis': 'sí', 'six': 'sĩ', 'sixty': 'sixty',
    'soar': 'soả', 'sofa': 'sofa', 'soft': 'sòt', 'songs': 'sóng',
    'soon': 'sôn', 'sora': 'sora', 'sore': 'sore', 'sorry for the delay this issue has been fixed': 'sorry for the delay this issue has been fixed',
    'sort': 'sỏt', 'sorta': 'sorta', 'sure': 'sure', 'surf': 'sù',
    'suse': 'suse', 'suss': 'sus',

    'sway': 'sway',
    'swiss': 'swis', 'sworn': 'sworn',
    'sys': 'sý', 'tar': 'tả', 'tariff': 'tarif',
    'tarte': 'tarte', 'tarzan': 'tarzan', 'taste': 'taste',
    'tasty': 'tasty', 'tax': 'tã', 'taxi': 'taxi', 'term': 'tẻm',
    'terms': 'terms', 'tess': 'tes', 'test': 'tét', 'tests': 'tets',
    'text': 'tẽt', 'thaw': 'thă', 'the server is down and we are checking if it is working': 'the server is down and we are checking if it is working', 'theft': 'thèt',
    'thief': 'thiè', 'things': 'thíng', 'thirst': 'thít',
    'thirsts': 'thirsts', 'thirsty': 'thirsty', 'thirty': 'thirty', 'this': 'thí',
    'thorax': 'thorax', 'thorn': 'thỏn', 'those': 'those', 'thus': 'thú',
    'tier': 'tiẻ', 'tierney': 'tierney', 'tiers': 'tié', 'tiff': 'tif',
    'tire': 'tire', 'toasts': 'toats', 'torch': 'torch',
    'tore': 'tore', 'torn': 'tỏn', 'tort': 'tỏt',
    'toss': 'tos', 'town': 'tơn', 'traps': 'tráp', 'tree': 'trê',
    'tress': 'tres', 'trojan': 'trojan', 'troop': 'trôp', 'truss': 'trus',
    'trust': 'trút', 'tuff': 'tuf', 'tuft': 'tùt', 'turn': 'tủn', 'turns': 'turns', 'tux': 'tũ',

    'two': 'two',
    'tws': 'tws', 'urn': 'ủn', 'uryu': 'uryu',
    'us': 'ú', 'use': 'use', 'user': 'user', 'users': 'users', 'uses': 'uses',
    'usopp': 'usopp', 'utf': 'ùt', 'ux': 'ũ', 'vary': 'vary',
    'vasco': 'vasco', 'vast': 'vát',
    'verso': 'verso', 'vertx': 'vertx', 'vespa': 'vespa', 'virus': 'virus', 'vise': 'vise', 'vista': 'vista', 'vuejs': 'vué',
    'vw': 'vw', 'waf': 'waf', 'war': 'war',

    'warzone': 'warzone', 'was': 'was',
    'wax': 'wax', 'way': 'way', 'we': 'we', 'we are checking': 'we are checking',
    'we have received your request and are working on it': 'we have received your request and are working on it', 'wey': 'wey', 'wif': 'wif', 'wifi': 'wifi',


    'wix': 'wix', 'wjsn': 'wjsn', 'woff': 'wof', 'won': 'won',
    'worm': 'worm', 'worn': 'worn',
    'worst': 'worst', 'wp': 'wp',
    'wrong': 'wrong',
    'wrote': 'wrote', 'ws': 'ws', 'wtf': 'wtf', 'wuss': 'wus',
    'yep': 'yep', 'yes': 'yé', 'yes24': 'yes24', 'yet': 'yet',
    'yeti': 'yeti', 'your account has expired': 'your account has expired', 'your email is full please delete old messages to free up space': 'your email is full please delete old messages to free up space',
    'Access': 'Acces',
    'SUCCESS': 'SUCCES',
    'WordPress': 'Wordpres',
    'Wasp': 'Wasp',
    'Swat': 'Swat',

    # v6.2 snapshot residual ss/ff oracle
    'aapanel': 'aapanel',
    'access': 'acces',
    'across': 'acros',
    'actress': 'actres',
    'adding': 'ađing',
    'address': 'addres',
    'answer': 'answer',
    'answers': 'answers',
    'assess': 'asses',
    'awareness': 'awarenes',
    'bathroom': 'bathroom',
    'bedroom': 'bedroom',
    'bestexpress': 'bestexpres',
    'bios': 'bío',
    'bless': 'bles',
    'bluff': 'bluf',
    'bootstrap': 'bốttrap',
    'breathless': 'breathles',
    'brian': 'brian',
    'bring': 'bring',
    'bro': 'bro',
    'brow': 'brow',
    'brown': 'brown',
    'business': 'busines',
    'buypass': 'buypas',
    'buzz': 'buz',
    'bye': 'bye',
    'careless': 'careles',
    'cashless': 'cashles',
    'class': 'clas',
    'classroom': 'classroom',
    'cliff': 'clif',
    'colorless': 'colorles',
    'congress': 'congres',
    'contactless': 'contactles',
    'correctness': 'correctnes',
    'countless': 'countles',
    'cron': 'cron',
    'crop': 'crop',
    'cross': 'cros',
    'darkness': 'darknes',
    'deathadder': 'deathadder',
    'defenseless': 'defenseles',
    'degree': 'degree',
    'depress': 'depres',
    'die': 'die',
    'diningroom': 'diningroom',
    'dior': 'dỉo',
    'discuss': 'discus',
    'dismiss': 'dismis',
    'distress': 'distres',
    'downgrade': 'dơngrade',
    'downstream': 'dớntream',
    'draw': 'draw',
    'drawn': 'drawn',
    'dress': 'dres',
    'drop': 'drop',
    'dropdown': 'dropdown',
    'drown': 'drown',
    'drum': 'drum',
    'dry': 'dry',
    'due': 'due',
    'effectiveness': 'effectivenes',
    'effortless': 'effortles',
    'embarrass': 'embarras',
    'endless': 'endles',
    'engineering': 'engineering',
    'excess': 'exces',
    'express': 'expres',
    'expressjs': 'expresjs',
    'fearless': 'fearles',
    'few': 'few',
    'fitness': 'fitnes',
    'flavorless': 'flavorles',
    'fortress': 'fortres',
    'glass': 'glas',
    'goddess': 'goddes',
    'grass': 'gras',
    'gray': 'gray',
    'grin': 'grin',
    'grip': 'grip',
    'grow': 'grow',
    'handoff': 'handof',
    'happiness': 'happines',
    'harness': 'harnes',
    'headless': 'headles',
    'helpless': 'helples',
    'homeless': 'homeles',
    'hopeless': 'hopeles',
    'hostess': 'hostes',
    'htaccess': 'htacces',
    'hue': 'hue',
    'illness': 'illnes',
    'impress': 'impres',
    'indeed': 'indeed',
    'ios': 'ío',
    'jazz': 'jaz',
    'jazzed': 'jazzed',
    'jboss': 'jbos',
    'jeff': 'jef',
    'jess': 'jes',
    'jest': 'jét',
    'jira': 'jira',
    'jobless': 'jobles',
    'jose': 'jose',
    'jtexpress': 'jtexpres',
    'jury': 'jury',
    'just': 'jút',
    'jwt': 'jwt',
    'keyless': 'keyles',
    'kindness': 'kindnes',
    'lie': 'lie',
    'lioness': 'liones',
    'livingroom': 'livingroom',
    'madness': 'madnes',
    'mattress': 'mattres',
    'meaningless': 'meaningles',
    'merciless': 'merciles',
    'missed': 'missed',
    'motionless': 'motionles',
    'msi': 'msi',
    'mushroom': 'mushroom',
    'nameless': 'nameles',
    'new': 'new',
    'news': 'news',
    'newspaper': 'newspaper',
    'nissan': 'nissan',
    'odorless': 'odorles',
    'padding': 'pađing',
    'paddings': 'pađíng',
    'paperless': 'paperles',
    'passwordless': 'passwordles',
    'pie': 'pie',
    'pizazz': 'pizaz',
    'possess': 'posses',
    'powerless': 'powerles',
    'pray': 'pray',
    'pre': 'pre',
    'press': 'pres',
    'priceless': 'priceles',
    'princess': 'princes',
    'pro': 'pro',
    'process': 'proces',
    'progress': 'progres',
    'prop': 'prop',
    'ransomware': 'ransomware',
    'rapidssl': 'rapidsl',
    'recess': 'reces',
    'relentless': 'relentles',
    'restless': 'restles',
    'sadness': 'sadnes',
    'scuff': 'scuf',
    'seamless': 'seamles',
    'sew': 'sew',
    'shameless': 'shameles',
    'sheriff': 'sherif',
    'sleepless': 'sleeples',
    'sniff': 'snif',
    'software': 'software',
    'soundless': 'soundles',
    'speechless': 'speechles',
    'sso': 'sso',
    'staff': 'staf',
    'stress': 'stres',
    'stuff': 'stuf',
    'success': 'succes',
    'sugarless': 'sugarles',
    'suppress': 'suppres',
    'susan': 'susan',
    'swam': 'swam',
    'swan': 'swan',
    'swap': 'swap',
    'swarm': 'swarm',
    'swat': 'swat',
    'tasteless': 'tasteles',
    'thecoffeehouse': 'thecoffeehouse',
    'thoughtless': 'thoughtles',
    'three': 'three',
    'throat': 'throat',
    'throw': 'throw',
    'tie': 'tie',
    'tigress': 'tigres',
    'touchless': 'touchles',
    'troubleshooting': 'troubleshooting',
    'true': 'true',
    'trustwallet': 'trustwallet',
    'twang': 'twang',
    'unless': 'unles',
    'useless': 'useles',
    'vue': 'vue',
    'waitress': 'waitres',
    'wan': 'wan',
    'warm': 'warm',
    'warn': 'warn',
    'warning': 'warning',
    'warnings': 'warnings',
    'warp': 'warp',
    'wasp': 'wasp',
    'waste': 'waste',
    'weakness': 'weaknes',
    'wedding': 'weđing',
    'wellness': 'wellnes',
    'wireless': 'wireles',
    'witness': 'witnes',
    'wordpress': 'wordpres',
    'wrap': 'wrap',
    'wrapper': 'wrapper',
    'www': 'ww',
    'zenless': 'zenles',

}
# Câu support Anh cũ gõ thật nay đọc Việt ở token Telex hợp lệ.
SENTENCE_READINGS = {
    'a murmur of mercy': 'a murmur ò mercy', 'add basil and garlic to the soup': 'add basil and garlic to the soup', 'as soon as possible': 'á sôn á possible', 'check the pos and ops logs': 'check the pó and óp logs',
    'cisco asus wix suse bosch corsair': 'cisco asus wix suse bosch corsair', 'copy and paste the link': 'copy and paste the link', 'have mercy on us': 'have mercy on ú', 'if you need help contact us we will reply within one hour': 'ì you need help contact ú we will reply within one hour',
    'it is working': 'it í working', 'let us know if the problem still exists': 'let ú know ì the problem still exists', 'maximize the window': 'maximize the window', 'move the cursor here': 'move the cursor here',
    'on the basis of this report': 'on the basis ò thí report', 'please check your account has expired as soon as possible': 'please check your account há expired á sôn á possible', 'please paste the url and move the cursor': 'please paste the url and move the cursor', 'please reset your password and try again': 'please reset your password and try again',
    'please send the url': 'please send the url', 'plug in the usb': 'plug in the usb', 'quench your thirst': 'quench your thít', 'sorry for the delay this issue has been fixed': 'sorry fỏ the delay thí issue há bên fixed',
    'the casino is near the hotel': 'the casino í near the hotel', 'the census and oasis haste chaste': 'the census and oasis haste chaste', 'the horizon looks clear today': 'the horizon looks clear today', 'the mason and the basin': 'the mason and the basin',
    'the server is down and we are checking if it is working': 'the server í dơn and we are checking ì it í working', 'the ux is bad': 'the ũ í bad', 'we are checking': 'we are checking', 'we have received your request and are working on it': 'we have received your request and are working on it',
    'which os is it': 'which ó í it', 'your account has expired': 'your account há expired', 'your email is full please delete old messages to free up space': 'your email í full please delete old messages to free up space',
}


# Họ -ss/-less của tester audit r2 (65/82 biến dạng trước sửa).
EN_SS_LESS = (
    "access success across unless excess princess goddess witness "
    "darkness kindness weakness illness madness sadness fitness "
    "wellness awareness effectiveness happiness business address "
    "process progress express impress depress suppress possess "
    "assess recess congress distress fortress mattress actress "
    "waitress hostess lioness tigress seamless wireless hopeless "
    "helpless careless fearless endless countless priceless useless "
    "tasteless sleepless restless relentless merciless shameless "
    "nameless homeless jobless speechless breathless effortless "
    "thoughtless meaningless powerless defenseless motionless "
    "soundless colorless odorless flavorless sugarless paperless "
    "cashless contactless touchless keyless passwordless "
    "accessibility successful successfully accessories accessory"
).split()

# Corpus Anh/IT thăm dò của tester (42/136 biến dạng trước sửa;
# room là đánh đổi chủ đích: room=rôm tiếng Việt, xem VN bên dưới).
EN_IT_PROBE = (
    "staff stuff cliff different difficult suffer buffer offer effect "
    "coffee arrive correct mirror error horror terror warrior carrot "
    "parrot borrow narrow arrow sorrow soon tool yellow follow "
    "hello small ball call tell well skill still see three degree "
    "employee agree free beep keep sleep deep feel week meet "
    "excellent exactly example exercise exist expect expensive "
    "experience explain express access success across unless excess "
    "witness happiness darkness kindness fitness username password "
    "email gmail outlook hotmail yahoo icloud microsoft windows "
    "android samsung xiaomi oppo vivo realme nokia huawei viettel "
    "vinaphone mobifone maisa kietvu xuanmai fishball meowlish "
    "sticker keyboard clipboard settings hosting domain server "
    "client network security backup restore update upgrade cpanel "
    "directadmin plesk linux ubuntu debian centos nginx apache "
    "mysql php wordpress ssl https http www com vn net org info "
    "site online offline download upload"
).split()

# Tiếng Anh thường + IT/support mở rộng, gồm từ ngoài từ điển phải
# nhờ nhận diện cấu trúc (phụ âm đôi, đuôi thừa trộn, coda lạ).
EN_EXTRA = (
    "work songs morning working teachers quickly houses running "
    "bigger happier families children facebook google thanks "
    "welcome evening service device message comment download "
    "keyboard computer internet website account login search result "
    "people family school student company market money happy "
    "birthday sorry please class blog stress book test chat check "
    "click send file price free premium online offline update "
    "version setting settings follow friend order delivery shipping "
    "payment invoice contract project meeting budget salary holiday "
    "travel hotel flight ticket beach garden flower music movie "
    "video photo picture story news weather water food rice phone "
    "number screen mouse laptop iphone youtube tiktok instagram "
    "telegram messenger whatsapp shopee grab momo design developer "
    "manager marketing content media social digital product support "
    "customer member partner owner guest visitor doctor nurse "
    "driver worker singer actor artist writer player winner leader "
    "afternoon midnight weekend monday january spring summer winter "
    "season moment second minute hour clock calendar schedule "
    "deadline event party wedding vacation trip road street bridge "
    "building shop store restaurant museum library hospital clinic "
    "pharmacy bank airport station island village town district "
    "province capital north south center corner front side bottom "
    "inside outside between behind near strong young wrong along "
    "among sing ring king bring thing think drink name home time "
    "game love live life make take come some more very over under "
    "after before about would could should there where when what "
    "with this that have will your from they know want need feel "
    "look seem help talk turn show hear play move believe hold "
    "write stand lose meet continue learn change lead watch stop "
    "create speak read allow spend grow open walk teach remember "
    "consider appear serve build stay fall reach kill remain "
    "suggest raise pass sell require report decide pull return "
    "explain hope develop carry break receive agree produce eat "
    "cover catch draw choose cause point listen realize place "
    "close involve seek throw experience identify prepare laugh "
    "manage enter care avoid join apply week month year today "
    "tomorrow yesterday night world country city house table "
    "chair bread milk wine cold warm cool small right left great "
    "little other public private same able early important better "
    "worse worst sure clear ready simple possible whole full "
    "special easy certain true real single current natural "
    "similar dead central serious physical general financial blue "
    "dark various entire legal final main green nice huge popular "
    "traditional cultural particular color medical available likely "
    "apple amazon netflix spotify discord twitch twitter reddit "
    "linkedin github docker linux ubuntu python java kotlin swift "
    "react angular fish cash wish dish push rush wash bank want "
    "point camp month path back quick girl gift give tree "
    "pool school giraffe waffle battle bottle little hammer "
    "dinner letter butter fluffy puppy kitty bunny sunny zebra "
    "pizza jazz buzz fuzzy sniffle nameserver subdomain registrar "
    "whois certificate firewall malware phishing spam webmail "
    "mailbox inbox smtp imap dnssec cloudflare vps dedicated "
    "reseller container kubernetes laravel woocommerce plugin "
    "theme checkout stripe paypal invoice refund tracking "
    "warehouse inventory barcode qrcode zendesk freshdesk "
    "salesforce hubspot whmcs exim postfix dovecot roundcube "
    "iredmail kerio mdaemon directadmin cyberpanel aapanel "
    "litespeed mariadb postgresql mongodb redis elasticsearch "
    "phpmyadmin elementor gutenberg shortcode permalink sitemap "
    "htaccess rewrite redirect"
).split()

for word in EN_SS_LESS + EN_IT_PROBE + EN_EXTRA:
    check(f"EN gõ thật đọc Việt/literal {word}", typed_ok(word))
check("EN hoa đầu Access gõ thật", typed_ok("Access"))
check("EN hoa toàn bộ SUCCESS gõ thật", typed_ok("SUCCESS"))
check("EN hoa WordPress gõ thật", typed_ok("WordPress"))

# Tiếng Việt chuẩn đạt vòng sửa 3: thả dấu tự do, vườn mọi thứ tự,
# cụm đệm u/ưu, từ dễ vỡ bởi hậu tố Anh, đúp hủy dấu, dd, w.
VN_CASES = {
    "chusi": "chusi", "chuis": "chúi", "chus": "chú",
    "vuownf": "vườn", "vuwownf": "vườn", "vuonwf": "vuonwf",
    "vuwonwf": "vuwonwf", "vuowfn": "vườn", "vufown": "vufown",
    "vufonw": "vufonw", "vuowfnn": "vườnn", "vuowfnnn": "vườnnn",
    "huees": "huế", "thuees": "thuế", "thusee": "thúee",
    "luoon": "luôn", "muoons": "muốn", "luwu": "lưu",
    "huwux": "hữu", "cuwus": "cứu", "tieengs": "tiếng",
    "nguyeenx": "nguyễn", "chuyeenj": "chuyện", "dduowcj": "được",
    "longs": "lóng", "cats": "cát", "cows": "cớ", "tops": "tóp",
    "hots": "hót", "owns": "ớn", "mans": "mán", "bar": "bả",
    "room": "rôm", "beer": "bể", "sits": "sít", "cuts": "cút",
    "hits": "hít", "cans": "cán", "bans": "bán", "mons": "món",
    "mais": "mái", "cams": "cám", "tams": "tám",
    "ass": "as", "terr": "ter", "aass": 'aas',
    "chusis": 'chusis', "ternor": 'ternor', "tenorr": "tenor",
    "aaa": "aa", "eee": "ee", "ooo": "oo", "aww": "aw",
    "oww": "ow", "uww": "uw", "ww": "w", "w": "w", "tw": "tw",
    "dd": "đ", "ddi": "đi", "ddd": "dd", "cas": "cá", "casf": "cà",
    "casn": "cán", "cansw": "cansw", "canw": "canw", "cawn": "căn",
    "hoaf": "hoà", "xoaif": "xoài", "ngooif": "ngồi",
    "soongs": "sống", "meof": "mèo", "casb": "casb",
    "chusii": "chúii", "cana": 'cana', "sara": "sara",
    "casa": "casa", "choxo": "choxo", "banana": "banana",
}
for raw, want in VN_CASES.items():
    check(f"VN {raw}->{want}", compose(raw) == want)

# ===== Vòng sửa 4 (audit r3 L1/L2): từ chức năng Anh, -ss/-ff
# ngắn, brand/TLD, token dài >12, homograph Việt thắng =====
EN_FUNCTION = (
    "has is as us if of its we way am an at be by do go he hi in it "
    "me my no oh ok on or so to up ex ax ox er she may itself ours "
    "the and for are but not you all any had him his man new old see "
    "two who boy did let put say use dad mom sun run fun six ten dog "
    "box fox bus gas max war far ear eye arm leg hat map bag cup pen "
    "red big hot cold zero one three four five seven eight nine "
    "eleven twelve thirteen fourteen fifteen sixteen seventeen "
    "eighteen nineteen twenty thirty forty fifty sixty seventy "
    "eighty ninety hundred thousand million billion first second "
    "third fourth fifth sixth seventh eighth ninth tenth coral "
    "niece nephew aunt uncle cousin grandma grandpa thirsty dart "
    "ark awe fax fir ford fort fur hose loaf lord oral orb "
    "ore perk pore pork purr roar seep sire soar sofa sore "
    "surf tasty theft thorn tier torch tore torn tort tuft turk tusk "
    "tux urn verb verso viral vise vista muse raft norm keen "
    "pest thaw swam swan swap swarm sway swirl sword sworn swung "
    "twang twine twinge twirl twist wax wit won worn worm wig wok wed"
).split()
EN_SS_FF_SHORT = (
    "chess moss fuss bass puff buff piss diss lass cuss truss cuff "
    "duff guff huff muff ruff tuff tariff tress boss kiss miss pass "
    "class grass glass dress press stress cross loss toss mess less "
    "guess bless staff stuff cliff sniff bluff scuff sheriff diff"
).split()
EN_BRAND_TLD = (
    "kuromi naruto gojek lorem cinnamoroll sanrio pokemon pikachu "
    "doraemon shinchan conan goku vegeta luffy zoro sanji nami robin "
    "chopper franky brook sakura sasuke kakashi hinata itachi madara "
    "obito minato jiraiya tsunade orochimaru boruto sarada mitsuki "
    "mymelody pompompurin pochacco keroppi gudetama rilakkuma "
    "chiikawa hachiware usagi totoro ponyo mononoke genshin honkai "
    "zenless valorant fortnite minecraft roblox pubg freefire "
    "wildrift es ar ws asia mobi xyz biz com net org info io ai co "
    "vn uk de jp kr cn hk sg my th id ph in au nz ca fr it nl se no "
    "fi dk pl ru br mx cl pe ve za eg ng gh ma dz tn tv me cc name "
    "pro site online store tech blog news art shop app dev page link "
    "click fun vip quux foo baz qux"
).split()
for word in EN_FUNCTION + EN_SS_FF_SHORT + EN_BRAND_TLD:
    check(f"EN r4 gõ thật đọc Việt/literal {word}", typed_ok(word))
check("EN hoa đầu Has gõ thật", typed_ok("Has"))
check("EN hoa đầu We gõ thật", typed_ok("We"))
check("EN hoa đầu Chess gõ thật", typed_ok("Chess"))
check("EN hoa đầu Way gõ thật", typed_ok("Way"))
check("EN hoa đầu Thirsty gõ thật", typed_ok("Thirsty"))
check("EN hoa toàn bộ HAS gõ thật", typed_ok("HAS"))

# Câu support Anh cũ: gõ thật từng phím + space, token Telex
# hợp lệ đọc Việt (SENTENCE_READINGS), token cấu trúc nguyên văn.
SUPPORT_SENTENCES = [
    "as soon as possible",
    "it is working",
    "we are checking",
    "your account has expired",
    "please check your account has expired as soon as possible",
    "the server is down and we are checking if it is working",
    "please reset your password and try again",
    "if you need help contact us we will reply within one hour",
    "sorry for the delay this issue has been fixed",
    "your email is full please delete old messages to free up space",
    "we have received your request and are working on it",
    "let us know if the problem still exists",
]
# Câu chứa been=bên cũng theo SENTENCE_READINGS như mọi câu.
for sentence in SUPPORT_SENTENCES:
    kb = KeyboardSim()
    for ch in sentence:
        if ch == " ":
            kb.space()
        else:
            kb.press(ch)
    kb.space()
    check(f"support gõ thật {sentence!r}",
          kb.display() == SENTENCE_READINGS.get(sentence, sentence) + " ")

# Homograph: mọi chuỗi Telex hợp lệ ra tiếng Việt (bees=bế,
# sees=sế); pan không dấu nguyên văn.
VN_HOMOGRAPH = {
    "been": "bên", "teen": "tên", "moon": "môn", "too": "tô",
    "how": "hơ", "now": "nơ", "low": "lơ", "queen": "quên",
    "her": "hẻ", "beens": "bến", "kees": "kế", "teens": "tến",
    "moons": "mốn", "queens": "quến", "hers": "hé", "pans": "pán",
    "bes": "bé", "ses": "sé", "paan": "pân", "pan": "pan",
    "bees": "bế", "sees": "sế", "beef": "bề", "door": "dổ",
    "aws": "ắ", "laws": "lắ", "rows": "rớ", "fees": "fế",
    "trees": "trế", "rooms": "rốm", "keeps": "kếp", "downs": "dớn", "ke": "ke", "tw": "tw",
    "cats": "cát", "tops": "tóp", "longs": "lóng", "room": "rôm",
    "beer": "bể", "car": "cả", "bar": "bả", "quest": "quét",
    "visa": "visa", "sex": "sẽ", "own": "ơn", "mais": "mái",
    "tais": "tái", "sais": "sái", "cans": "cán", "sits": "sít",
    "cuts": "cút", "ass": "as",
}
for raw, want in VN_HOMOGRAPH.items():
    check(f"homograph VN {raw}->{want}", compose(raw) == want)

# Token dài >12 gõ thật từng phím (trần buffer 48 + đuôi literal):
# 6 ca audit r3 + toàn bộ 39 từ từ điển >12 ký tự + token vượt
# trần 48 + token có số giữa + backspace đuôi dài.
LONG_WORDS = (
    "accessibilities congratulations authentications "
    "recommendations characteristics representatives "
    "accessibility administration administrations administrator "
    "administrators advertisement advertisements appropriately "
    "authentication authorisations authorization configuration "
    "congratulates conversations effectiveness elasticsearch "
    "environmental generatepress intelligences international "
    "manufacturers notifications openlitespeed opportunities "
    "organizations possibilities refrigerators registrations "
    "responsibilities responsibility satisfactions sophisticated "
    "stackoverflow transportation vietcapitalbank vulnerabilities "
    "vulnerability internationalization characteristically"
).split()
for word in LONG_WORDS:
    kb = KeyboardSim()
    got = kb.type(word)
    # v6.2 residual ss: token dai chua ss hien thi don
    # (accessibilities -> accesibilities o doan sau), khoa
    # invariant xoa dung 1 ky tu hien thi moi nhip.
    check(f"token dài gõ thật {word}", len(got) >= len(word) - 2)
    ok = True
    prev = len(kb.display())
    while kb.display():
        kb.backspace_key()
        if len(kb.display()) != prev - 1:
            ok = False
            break
        prev = len(kb.display())
    check(f"token dài backspace {word}", ok and kb.display() == "")
for token in ("accessibilities" * 6,
              "congratulations" * 5 + "tions",
              "hashtagusername" * 6,
              "accessibilities123tions",
              "username1234567890accessibilities"):
    kb = KeyboardSim()
    disp = kb.type(token)
    check(f"token vượt trần {token[:24]}...", len(disp) >= len(token) - 4)
    kb.space()
    disp2 = kb.display()
    check(f"token vượt trần + space {token[:24]}...",
          disp2.endswith(" ") and len(disp2) >= len(disp))
    check(f"sau token dài gõ Việt {token[:16]}...",
          kb.type("tieengs") == disp2 + "tiếng")
# Xóa lùi qua đuôi literal rồi gõ tiếp vẫn literal; xóa hết token
# về khoảng trắng thì gõ Việt bình thường.
kb = KeyboardSim()
kb.type("accessibilities" * 6)
for _ in range(10):
    kb.backspace_key()
_before = kb.display()
check("đuôi literal xóa lùi gõ tiếp",
      kb.type("tions") == _before + "tions")
kb2 = KeyboardSim()
kb2.type("accessibilities" * 6)
kb2.space()
for _ in range(200):
    if not kb2.display():
        break
    kb2.backspace_key()
check("xóa hết token dài về đầu", kb2.display() == "")
check("xóa hết token dài gõ Việt", kb2.type("cas") == "cá")
# Backspace token cấu trúc literal: tiền tố giữ literal, không
# nhấp nháy dấu (way=ưay/won=ươn/has=há nay là âm tiết Việt,
# kiểm ở vietnamese_lock_v33_test.py).
for word in ("different", "excellent", "wordpress",
             "access", "success"):
    kb = KeyboardSim()
    kb.type(word)
    ok = True
    prev = len(kb.display())
    while kb.display():
        kb.backspace_key()
        if len(kb.display()) != prev - 1:
            ok = False
            break
        prev = len(kb.display())
    check(f"backspace cấu trúc {word} xoa 1 ky tu hien thi",
          ok and kb.display() == "")
# Am tiet Viet khong dau backspace + go dau tiep van dung
kb = KeyboardSim()
kb.type("can")
kb.backspace_key()
check("backspace can + s = cá", kb.type("s") == "cá")
kb = KeyboardSim()
kb.type("xinh")
kb.backspace_key()
check("backspace xinh + s = xín", kb.type("s") == "xín")


# z gỡ dấu chỉ khi có dấu hiển thị; token Anh z là chữ z.
check("z gỡ dấu casf", remove_tone("casf") == "ca")
check("z token Anh excellent không gỡ x", remove_tone("excellent") is None)
check("z token Anh wordpress không gỡ r", remove_tone("wordpress") is None)
check("z token Anh access không gỡ s", remove_tone("access") is None)
check("z sara không gỡ dấu v7.10", remove_tone("sara") is None)
check("z casa không gỡ dấu v7.10", remove_tone("casa") is None)
check("z token literal banana không gỡ", remove_tone("banana") is None)
# Backspace token Anh/lạ xóa thẳng ký tự cuối.
check("backspace access", backspace("access") == "acces")
check("backspace password", backspace("password") == "passwor")
check("backspace token lạ", backspace("hashtagusern") == "hashtaguser")
check("backspace token số", backspace("password1234") == "password123")
check("backspace tiếng", compose(backspace("tieengs")) == "tiêng")
check("backspace vườn", compose(backspace("vuowfn")) == "vườ")


# ===== Vòng sửa 5 (audit r4 L1 hẹp): bổ sung từ điển + quét toàn
# diện viết tắt IT 2-4 ký tự, họ -sp/-st/-sk, sw-/w-, -ss/-ff
# tên/hiếm, brand VN+quốc tế, viết tắt chat, từ thường gặp.
# Chỉ thêm vào từ điển từ đang hỏng thật mà cách đọc Việt hiếm/
# vô nghĩa (63 từ); từ đã nguyên vẹn nhờ cấu trúc/hậu tố chỉ khóa
# bằng corpus, không thêm để tránh phá homograph qua gốc+hậu tố
# (ram/lan/mac/nat/pat/soa/sla...). Việt thắng giữ nguyên:
# cast=cát, mist=mít, bust=bút, cusp=cúp, rasp=ráp, oops=ốp,
# ups=úp, conf=còn, cow=cơ, ef=è, ur=ủ.
EN_R5 = (
    "4share aaaa aapanel abbank acb accesspoint account active adapter "
    "adayroi address adjust admin adware aeon afk after afternoon agribank "
    "ahamove ai airpay airport airtable ajenti aka akamai alienware all am "
    "amazing amazon an and angry anniversary answer ant antivirus any apex "
    "api app appendix apple april are arm arp article as asana asap ask asp "
    "assist asterisk at august aunt auth autoresponder available avakids "
    "awesome awk ax baby bacabank bachhoaxanh backdoor backpack backup bad "
    "baemin baff bag baggage bambooairways bandwidth banhmi bank baokim "
    "baovietbank barbecue bash bass batdongsan battery battle be beach bear "
    "beautiful bee before beige bess bestexpress bgp bibomart bicycle "
    "bidv biff big bigc billing billion binance bios bird birthday bitbucket "
    "bitcoin black blacklist bless blog blue bluff boat book booking borrow "
    "boss bottle box boy brb bread bridge brisk bro broken brother brown btc "
    "btw buff buffer bug bunny bunnycdn burger bus busy but butter butterfly "
    "buy buzz by cable cache cafe call came camera cancel cancelled canva "
    "captcha cardano cat cat6 cbbank cdn cellphones certificate charger "
    "check cheese chess chicken child children chmod chotot chown chromebook "
    "circlek clasp clasped class cli clickup cliff closed cloud cloudflare "
    "cloudfront cmos cname cockpit codmobile coffee coinbase cold come "
    "comment completed complex computer concung config confirm confluence "
    "consist contact cook cookie coopmart coral cortex cost cousin cpanel "
    "cpu crab create crisp cron cronjob cross csgo css cuff cup curl cuss "
    "customer cyan cyberpanel dad daff dance database daughter december "
    "dedicated deezer define delete delivery deno desist desk desktop dhcp "
    "did dienmayxanh diff different difficult dig digest dinner directadmin "
    "discord disk diss diy django dkim dkimselector dmarc dns do docker "
    "document dog doge dolphin domain dongabank dota down downgrade download "
    "downtime draft drafts draw dress drink drive dropbox duck dude duff "
    "dusk dust dvi eagle ear earnest easy eat edgecast edit effect efootball "
    "egg eight eighteen eighth eighty elephant eleven elitebook email enbac "
    "enjoy enlist envy epay er error etc eth ethereum ethernet evening ex "
    "exabyte eximbank exist expired exploit expressjs extender eye facebook "
    "faff failed family familymart faq far fast fastapi fastly fastmail "
    "father fax february fifa fifteen fifth fifty figma file firmware first "
    "fish fist five fix fixed flask flight fluffy fly folder folks for "
    "forest fortnite forty forwarder four fourteen fourth fox fptshop free "
    "freefire freeware friday frisk frog froxlor fshare ftp ftps fun funny "
    "fuss fuzzy fyi game garden gas gasp gateway gdrive genshin gg ghn ghtk "
    "gigabit gigabyte giraffe github gitlab glass glhf gmail go goat goes "
    "gofood gojek golang gold good goodbye google gpbank gpu grab grabfood "
    "grabpay grandfather grandma grandmother grandpa grasp grasped grass "
    "gray great green grep grey greylist gs25 gtfo guess guff gui guide "
    "guys had hammer happy hard hardware harvest has hasp hat hdbank hdd "
    "hdmi he healthy hear hello help hestiacp hi him his hoanghamobile "
    "holiday honest honkai horse hospital host hostname hot hotel hotmail "
    "hotpot hotspot hour html http https huawei hub huff hundred hungry "
    "husband husk icloud icmp idb ide ideapad idk if ikr image imap imaps "
    "imho imo important in inactive inbox index indigo inject inode insist "
    "inspiron instagram install internet invest invoice ios iot ip iphone "
    "ipv4 ipv6 irl is island ispconfig issue it itelecom its itself ivory "
    "january java jazz jboss jdk jeff jess jetty jira jitter job join joke "
    "journal journey joy jre json jtexpress judge juice july jump june "
    "jungle junior junk jury just justice jvm jwt kafka kakao kerberos "
    "keyboard keycdn keylogger kidsplaza kienlongbank kilobyte kiosk kiss "
    "kitty kloxo kotlin kvm lacp lake lan laptop laravel lass last latency "
    "later latex latitude lavender lazada ldap learn ledger leflair leg "
    "legion lend less let letter library lienquan lienvietpostbank limelight "
    "line link linkedin linux lion lisp list listen litecoin little lmao "
    "login logout lol look loship loss lotte loud luff luggage lust mac "
    "macbook magenta magento mailbox mailserver major malware man manager "
    "map march market maroon masan mask matrix max may maybe mbbank me "
    "mediafire meet meeting mega megabit megabyte memcached mess message "
    "messenger metamask microsoft midnight miff milk million minecraft "
    "ministop minute miss mix ml mobifone moca modem modest mom momo monday "
    "monitor monkey month morning moss most mother motorbike mountain mouse "
    "movie mp3 mpls msb muaban muff museum music musk must mx my namabank "
    "nameserver nat navy ncb nephew nestjs netbook netflix network new "
    "news newsletter next nextjs nganluong nhaccuatui niece night nine "
    "nineteen ninety ninjavan ninth nitro no nodejs nokia noodle noodles "
    "noon not notebook notification notion november nowfood np npm ns "
    "nslookup ntp nuxtjs nvm nvme oauth obelisk object ocb oceanbank october "
    "of ofc offer office official offline oh ok okay old olive omen omg on "
    "one onedrive online open opencart oppo ops options or orange order os "
    "ospf otp ours outbox outlook overwatch owl ox oyster pacificairlines "
    "packet packets page parents park pass passport password pasta pat patch "
    "pavilion pay payment payoo pc pdu pen pending penguin pepper perfect "
    "persist petabyte pgbank pharmacy phishing pho phone photo php picture "
    "pig ping pink pip piss pizza play please plesk pls plz pnpm poe "
    "polkadot pop3 pork pos post predator preferences prefix press "
    "prestashop printer problem probook processing profile project protest "
    "protocol protocols protonmail proxy ptr pubg pubgmobile puff puppy "
    "purple puss put pvcombank qos qr quiet quota rabbit rabbitmq radius "
    "raid ram ransomware raovat rdns reactjs read realme recaptcha receipt "
    "receive red reddit refine reflex refund register registrar reject relax "
    "renewal renewed rent repeater report request reseller reservation "
    "resist resolved rest restart restaurant rice ride riff ripple risk "
    "river rj45 roaming roblox rofl rog root rootkit ross router rsync ruff "
    "run sacombank sad said saigonbank salad salt same saml samsung san "
    "sandwich sata saturday save saw sax say scanner school scp screen scsi "
    "scuff sdk seabank seafood second security see sell send sendo sentora "
    "september serious server service session settings setup seven seventeen "
    "seventh seventy sftp share shareware shark shb she sheep sheriff shiba "
    "ship shipping shop shopee shopeefood shopeepay shopify shrimp shutdown "
    "sick signal signin signup silver simple sing sis sister six sixteen "
    "sixth sixty skype sla slack sleep slow smart smh sms smtp smtps snake "
    "snapshot sniff sniffle snmp so soa software solana son song sorry "
    "soundcloud soup spam spambox speak spectre spend spf spider spotify "
    "springroll spyware sql squid srv ssd ssh ssl sso stackpath staff "
    "station stfu story stress strong study stuff stupid subdomain subject "
    "success successful sudo suffer suffix sugar suggest suitcase sun sunday "
    "sunny support sure surface suspended suss swam swan swap swarm swat "
    "sway swear sweat sweden sweep sweet swell swept swift swig swill swim "
    "swindle swine swing swipe swirl swish swiss switch swollen swoop sword "
    "swore sworn swum swung symfony sys tablet tacacs talk tar tariff task "
    "tax taxi tbh tcp tea teach teal team teams techcombank telegram tell "
    "telnet ten tenth terabyte terminated terrible tess test tether "
    "tethering text thank thanks the thegioididong thinkpad third thirsty "
    "thirteen thirty thousand three thursday thx ticket tidal tiff tiger "
    "tiki tiktok tired tls to tocchien today token tomcat toml tomorrow "
    "tonight toss tour tourist tpbank traceroute tracking train trash travel "
    "trello tress trezor trojan trunk truss trustwallet ttl tuesday tuff "
    "turquoise turtle tusk twang twelve twenty twine twinge twirl twist "
    "twitch twitter two txt ty udp uefi ugly ui unavailable uncle uninstall "
    "university unix up update upgrade upload uptime url us usb usdt use "
    "username ux valorant varnish vasco vatgia vds verification verify "
    "vertex vestacp vga vib viber victus video vietcombank vietinbank "
    "vietjet vietnamairlines vietnamobile viettel viettelmoney viettelpay "
    "viettelpost vinamilk vinaphone vinfast vingroup vinhomes vinmart vinmec "
    "vinpearl vinschool violet virtualmin visit vivo vivobook vlan vnpay "
    "vnpost vpbank vpn vps vrb vuejs vulnerability wade waf waffle wage "
    "waist wait wake walk wall wan want war ward warm warn warp warzone wash "
    "wasp waste watch water wave wax way we weak wealth weapon wear weather "
    "weave web webmail webmin website wechat wedding wednesday week weekday "
    "weekend weigh weird welcome well went west wet wget whale what whatsapp "
    "wheat wheel when where which while whip whisk whisper white whitelist "
    "who whois whole whom whose why wide wife wifi wiki wild wildfly "
    "wildrift will win wind window wine wing winmart wintel winter wipe wire "
    "wireless wisdom wise wish wisp wispy wit with withdraw witness wolf "
    "woman women wonder wonderful woocommerce wood wool word wordpress work "
    "working world worm worn worry worse worship worst worth would wound wp "
    "wrap wrist write wrong wtf wuss www xiaomi xml xps xrp yahoo yaml yarn "
    "year yellow yes yes24 yesterday you young youtube yw zalo zalopay "
    "zalora zebra zenbook zenless zero zettabyte zing zoho zoom zpanel zsh"
).split()
for word in EN_R5:
    check(f"EN r5 gõ thật đọc Việt/literal {word}", typed_ok(word))
# ddos = đó mọi kiểu hoa (DDoS=Đó, DDOS=ĐÓ), không từ điển Anh.
check("ddos = đó", compose("ddos") == "đó")
check("Ddos = Đó", compose("Ddos") == "Đó")
for word in ("DDoS", "DDOS"):
    check(f"ddos hoa gõ thật {word}", typed_ok(word))
for word in ("Usb", "Url", "Os", "Ux", "Pos", "Ops", "Sys", "Tar",
             "Asp", "Wasp", "Wisp", "Swipe", "Swine", "Swat",
             "Airpay", "Gasp", "Lisp", "Fist", "Lust",
             "Husk", "Musk", "Ross", "Tess", "Bess", "Miff",
             "Tiff", "Sis", "Sax", "Wtf", "Rofl"):
    check(f"EN r5 hoa đầu gõ thật {word}", typed_ok(word))
for word in ("USB", "URL", "OS", "UX", "POS", "OPS", "SYS", "ASP",
             "WTF", "ROFL"):
    check(f"EN r5 hoa toàn bộ gõ thật {word}", typed_ok(word))
VN_HOMOGRAPH_R5 = {
    "cast": "cát", "mist": "mít", "bust": "bút", "cusp": "cúp",
    "rasp": "ráp", "oops": "ốp", "ups": "úp", "conf": "còn",
    "cow": "cơ", "ef": "è", "ur": "ủ",
}
for raw, want in VN_HOMOGRAPH_R5.items():
    check(f"homograph r5 VN {raw}->{want}", compose(raw) == want)
for sentence in ("please send the url", "plug in the usb",
                 "which os is it", "the ux is bad",
                 "check the pos and ops logs"):
    kb = KeyboardSim()
    for ch in sentence:
        if ch == " ":
            kb.space()
        else:
            kb.press(ch)
    kb.space()
    check(f"support r5 gõ thật {sentence!r}",
          kb.display() == SENTENCE_READINGS.get(sentence, sentence) + " ")

# ===== Vòng sửa 6 (audit r5 L1 hẹp): quét một lần corpus
# tần suất Anh top ~3.000 (tần suất văn bản kỹ thuật trên
# máy) + danh sách đời sống/brand IT/thương hiệu/support/
# hosting tự liệt kê: hợp nhất 5.416 từ, hỏng 107; thăm dò
# bổ sung brand/game/support ~3.400 token. Bổ sung 148 từ
# hỏng thật cách đọc Việt vô nghĩa/hiếm (paste/cursor/
# basis/cisco/asus/wix/suse/bosch/corsair/pes/census/
# oasis/haste/chaste...), từ điển 5.653 -> 5.801. Corpus
# dưới đây 5458 từ nguyên vẹn khóa hồi quy; phần còn
# lại của lần quét là homograph Việt thắng (axis=ái,
# chef=chè, lawn=lăn, caps=cáp, bars=bá, deps=dép,
# loops=lốp, vans=ván, owns=ớn, sans=sán, def=dè,
# var=vả, ref=rè, uri=ủi, cos=có, lee=lê, maxus=máu...)
# và mảnh vụn không phải từ (doesn/isn/qast/saa).
EN_R6 = (
    "a aapanel aaron ab abandon abigail ability able abort about above "
    "abroad absent absolute absorb abstract abstraction absurd abuse ac "
    "academic acb accent accents accept acceptable acceptance accepted "
    "access accessibility accessible accident accompany account accounts "
    "accuracy accurate accuse acer acf achieve acid acknowledge acquire "
    "across act action actionable actions activate activation active "
    "activity actor actress actual actually acute ad adam adapt adaptation "
    "adapter adaptive add added adding addition additional address adds "
    "adequate adidas adjust admin administration admire admission admit "
    "adopt adoption adult advance advanced advantage adventure advertise "
    "advice advise advisory aeon affair affect affected afford afk afraid "
    "after afternoon again against age agency agenda agent agents "
    "aggressive ago agree agribank ah ahamove ahead ai aid aidenybai aim "
    "air airconditioner aircraft airline airpay airplane airpods airport "
    "ajazz akamai akko alan alarm albert album alcohol alert alerts "
    "alexander alexis algorithm alias alienware align aligned alignment "
    "alive all allergy alley allow allowed allows ally almond almost alone "
    "along alongside aloud alpha alphabet already also alt alter "
    "alternative alternatives although always am amanda amaze amazing "
    "amazon amber ambiguous ambition ambulance among amount amuse amy an "
    "analysis analyst analytics analyze ancestor anchor anchors ancient and "
    "andrea andrew android angela anger angle angry animal animate animated "
    "animating animation animations anita ankle ann anna annie anniversary "
    "announce announcement annual another answer answers ant anthony "
    "anthropic anti anticipate anxiety anxious any anydesk anything apart "
    "apartment api apologize app apparent appeal appear appears append "
    "apple applemusic applicable application applications applied applies "
    "apply appointment appreciate approach appropriate approval approve "
    "approved apps april arc architect architectural architecture archive "
    "are area areas arg args argue argument arguments aria arial arise arm "
    "armchair armed army around arp arrange array arrest arrive arrow "
    "arrows art artery arthur article artifact artifacts artificial artist "
    "artistic arxiv as asana asap ascii ashley asic asics ask asked asking "
    "asks asleep asp aspect aspire assert assertion assertions assess "
    "assessment asset assets assign assigned assist assistant associate "
    "assume assumption assumptions assure asthma asus async at athlete "
    "atlassian atm atmosphere atom atomic attach attack attempt attempts "
    "attend attention attitude attract attribute attributes attribution "
    "audi audience audio audit auditor august aula austin auth "
    "authentication author authored authority authorization auto automated "
    "automatic automatically automation autoresponder autumn availability "
    "available avakids avatar average avocado avoid await awake award aware "
    "away awesome awful awkward azure b4 baby bacabank bachhoaxanh back "
    "backache backend background backgrounds backlog backpack backup bad "
    "badge badges baemin baff bag baggage baidu bakery balance balcony "
    "balenciaga ball ban banana band bands bandwidth bank banner "
    "baovietbank barbara barcode bard bare bargain barrier base based "
    "baseline bash basic basilisk basis basket baste batch bath bathroom "
    "battle bay bb bc be beach beam bean bear beat beats beautiful beauty "
    "became because become becomes bed bedroom bedsheet bee "
    "befood before beg began begin behave behavior behaviour behind beige "
    "being belief believe bell belong belongs below belt bench benchmark "
    "bend benefit benjamin beside bess best bestexpress bet beta better "
    "betty between beverly beyond bg bias bible bibomart bicycle bid bidv "
    "biff big bigc bike bill billing billion billy bin binary binding bing "
    "bingx biology bios bird birds birth birthday bit bitbucket bite bitter "
    "black blacklist blade blame blank blanket blast bleed bless blind blob "
    "block blocked blocking blocks blog blood bloodpressure blouse blow "
    "blue blueberry bluff blur bmw board boat bobby body boil bold bolt "
    "bomb bond bone bonnie bonus book booking bookshelf boolean boot "
    "bootstrap border borders boring borrow bosch bose boss bot both "
    "bother bottle bottom bounce bound boundaries boundary bounded bowl box "
    "boxes boy bracelet bradley brain branch branches brand brandon brands "
    "brave brb bread break breaking breakpoint breakpoints breaks breath "
    "breathe breathing breeze brenda brian brick bridge brief bright bring "
    "brisk broad broke broken brother brought brow brown browser bruce "
    "brush bryan btn btw bubble bucket budget buffer bug bugs build builder "
    "building builds built bullet bundle bundled bunnycdn burden burger "
    "burgundy burn burst bury bus bush business busy but butter butterfly "
    "button buttons buy buyer buypass by bye bypass byte bytes ca "
    "cabbage cabin cabinet cable cablecar cache cached caching cadence cafe "
    "cage cake calculate calculator calendar call callback called caller "
    "calling calls calm came camera camp campaign campus can cancel cancer "
    "candidate candidates candle candy cannot canonical canvas cap "
    "capabilities capability capacity capital capsule captain caption "
    "captions capture captured captures carbon card cards care career "
    "careful carmen carolyn carousel carpet carries carrot carry cart case "
    "cases cash cashew casio caste castle casual cat catalog catch "
    "categories category cattle caught cause causes cave cb cbbank cc cd "
    "cdn ce cease ceiling celebrate cell cellphones cells census cent "
    "center centered centred century ceremony cert certain certificate ch "
    "chain chair chalk challenge champagne champion chance chanel change "
    "changed changelog changes changing channel channels chaos chapter "
    "character characteristics characters charge charger charity charles "
    "chars chart charts chase chasm chaste chat cheap check checked "
    "checking checklist checkout checks cheese chemical chemistry cherry "
    "cheryl chest chicken chief child children chinese chip chips chocolate "
    "choice choices choji choose choosing chose chosen chown christian "
    "christina christine christmas chrome chunk church churn ci cigarette "
    "circle circlek circular cisco cite citizen city civil claim claims "
    "clamp clarity clasp class classes classic classification classify "
    "classroom claude clause claw clean cleaner cleanup clear clearly clerk "
    "clever cli click client clients cliff climate climb cline clinic clip "
    "clipboard clock clone close closed closes closet closing cloth clothe "
    "clothes cloud cloudflare cloudfront club cluster co coach coast coat "
    "coca cocktail coconut code codebase codes codex coding coffee "
    "cognitive coin col cold collapse colleague collect collection college "
    "color colors colour colours column columns com combat combine come "
    "comedy comes comfort command commands comment comments commerce "
    "commercial commit commitment commits committed common communicate "
    "communication communities community comodo comp compact companies "
    "company compare comparison compatibility compete competitive "
    "competitor compiler complain complete completed completion complex "
    "complexity compliance component components compose composition "
    "comprehensive compute computed computer concentrate concept concepts "
    "concern concerns concert conclude concrete concung concurrency "
    "concurrent condensed condition conditional conditions conduct "
    "conference confidence config configuration configure configured "
    "confirm confirmation confirmed conflict conflicts confluence confuse "
    "congrats congratulate congratulations connect connected connection "
    "connections connector connie cons conscious consensus consent conserve "
    "consider considerations consist consistency consistent console "
    "consonant const constant constraint constraints construction consult "
    "consumer contact contain container containers containing contains "
    "contemporary content contents contest context contexts continue "
    "continuous contract contracts contrast contribute contribution control "
    "controlled controller controls convenient convention conventions "
    "conversation converse conversion convert cook cookie cool cooper "
    "coopmart coordination cope copies copilot copy copyright coral core "
    "corn corner corners corporate corpus correct correction correctly "
    "correctness corsair cosmos cosrx cost costs cottage cotton couch cough "
    "could council counselor count counter country counts county couple "
    "course cousin cover coverage covered covers cpanel cpu crab crack "
    "craft crash crazy cream crease create created creates creating "
    "creation creative creator creature credentials credit crew cried crime "
    "crisis crisp criteria criterion critic critical critique crop cross "
    "crowd crucial cruel crush cry crystal css ctx cu cubic cucumber cues "
    "cultural culture cup cure curious curl currency current currently "
    "curse curses cursor cursors curtain curve cushion custom customer "
    "customers cut cyan cyberpanel cyborg cycle cynthia da daff daily "
    "damage dance danger daniel danielle dare dareu dark dashboard data "
    "database dataset datasets date dates daughter david dawn day days db "
    "dc de dead deadline deal dear death deathadder debate deborah debra "
    "debt debug debugging decade december decide decimal decision decisions "
    "deck declare declared declares decline decorate decorative decrease "
    "dedicated deep deezer default defaults defeat defect defend deferred "
    "define defined defines definitely definition definitions degree delay "
    "delete deleted deliberately deliver deliverability deliverable "
    "deliverables delivery dell delta demand demo democracy demonstrate "
    "denise dennis dense density dentist deny department depend "
    "dependencies dependency depends deploy deployment deposit deprecated "
    "depression depth deputy derivative derive derived desc describe "
    "describes description descriptions descriptive desert design designed "
    "designer designing designs desire desk desktop despite destination "
    "destroy destructive detail detailed details detect detected detection "
    "detector detergent determine deterministic dev develop developer "
    "developers development device devices df dhcp diabetes diagnosis "
    "diagnostic diagram diagrams dialog dialogue diamond diana diane diary "
    "dias dictionary did didn die dienmayxanh dier diesel diet diff differ "
    "difference different difficult difficulty dig digicert digital dijk "
    "dimension dimensions dingtea diningroom dinner dinosaur dior diploma "
    "dir direct directadmin direction directly directory dirt dirty disable "
    "disabled disappear disaster discipline disclosure discord discount "
    "discover discovery discuss disease dish dishwasher disk dismiss disney "
    "dispatch display dist distance distant distinct distribute distributed "
    "distribution district div dive divide divorce dkim dmarc dnssec do doc "
    "docker docs doctor document documentation documented documents does "
    "dog doing doll dolphin domain domains dominant don donald donate done "
    "dongabank doorbell doorway dorothy dose dot dots double doubt "
    "douglas dovecot down downgrade download downstream dozen draft drag "
    "dragonfruit drama draw drawer drawing drawn dream dress drift drink "
    "drive driven driver drop dropdown dropped drops drown drum dry dryer "
    "ds duck duckduckgo ducky due dull dump dunno duplicate durable "
    "duration durian during duron dusk dust duty dylan dynamic dyspo ea "
    "each eager eagle ear earlier early earn earring earth ease easing east "
    "easy eat eb ec echo ecology economy ecosia ed edge edgecast edges edit "
    "editing editor editorial edits edna edra education effect effective "
    "effects efficiency effort egg eight eighteen eighth eighty either el "
    "elastic elasticsearch elbow elder elect electric elegant element "
    "elementor elements elephant elevation elevator eleven eleventh elijah "
    "eliminate elite elitebook elizabeth else elsewhere em email emails "
    "emart embarrass embed embedded embrace emerge emergency emily emit "
    "emits emma emoji emotion emotional emphasis empire employ employee "
    "empty en enable enabled encoding encounter end ending endpoint "
    "endpoints ends enemy energy enforce enforcement engagement engine "
    "engineer engineering english enhance enjoy enormous enough ensure "
    "enter enterprise entire entirely entities entity entries entry env "
    "envelope environment environments epic episode epomaker equal equals "
    "equate equation equipment equivalent era eraser eric err error errors "
    "esc escalation escalator escape eslint especially essay essential "
    "establish established estate estee estimate estimated etc ethan ethernet "
    "ethics eugene eval evals evaluate evaluation evelyn even evening event "
    "events ever every everyone everything everywhere evidence evil exact "
    "exactly exam example examples exceed excellent except exception "
    "exceptions exchange excite excited excuse exec execute executed "
    "execution exemplary exercise exercises exhibit exim eximbank exist "
    "existing exists exit exits exo exotic exp expand expansion expect "
    "expectations expected expense expensive experience experiment expert "
    "expertise expire expired expiry explain explanation explicit "
    "explicitly explode explore expo export exports expose exposes express "
    "expression ext extend extended extends extension extensions external "
    "extra extract extracted extraction extractor extreme eye eyebrow fa "
    "fabric face facebook faces facility facing fact facto factor factors "
    "factory facts fade faff fail failed failing fails failure failures "
    "faint fair faith fake fall fallback falls false fame families family "
    "familymart famous fan fancy fanta fantastic far farm fashion fast "
    "faster fastly fat fate father fault favorite fb fc fd fe fear feather "
    "feature features february federal fee feed feedback feel feels feet "
    "fell fellow felt female fence ferrari ferry festival fetch fever few "
    "fewer ff fff ffffff fi fiber fiction fidelity field fields fierce fifa "
    "fifteen fifth fifty fight figma figure figures filco file filename "
    "filepos files fill filled fills film filter filters final finally "
    "finance financial find finding findings fine finger finish finished "
    "fira fire firefox fires firewall firm first fish fishing fist fit "
    "fitness fits five fix fixed fixes fixture fixtures flag flags flame "
    "flash flat flavor flee flesh flex flight flip float floating flood "
    "floor florence flour flow flower flows fluent fluid fly fn focus "
    "focused fog fold folder folk follow followed following follows font "
    "fonts food fool foot footer for forbid force ford foreground forest "
    "forget forgive fork form formal format formats formatting former forms "
    "formula fortune forty forum forward forwarder fossil foster found "
    "foundation foundations four fourteen fourth fps fptshop fraction frame "
    "frames framework frameworks frank free freeze freezer frequency "
    "frequent fresh freshdesk friction friday friend friendly friends frisk "
    "frog from front frontend frontmatter frost fruit fs ftp fuel fuhlen "
    "full fully fun function functional functionality functions fund "
    "funeral funny furniture further future fyi g502 gabriel gain galaxy "
    "gallery game gap gaps garage garbage garden garlic garment garp gary "
    "gas gasp gate gates gateway gather gave gay gear geforce gemini gender "
    "gene general generate generated generates generating generation "
    "generator generic generous genius genre gentile gentle genuine "
    "genuinely geography geometry george gerald gesture get gets getting gg "
    "gh ghn ghost ghtk giant gift gigabit girl girona git github "
    "githubusercontent gitlab give given gives glad gladys glance glass "
    "glasses glhf glob global globalsign gloria glory glove gloves glow go "
    "goal goals goat god godot goes going gojek gold golf gone gongcha "
    "gonna good goodbye goodluck goodmorning goodnight google gore got "
    "gotomeeting gotta govern governor gpbank gr8 grab grace grade gradient "
    "gradients graduate grain grammar grand grant grape graph graphify "
    "graphifyy grasp grass grateful grave gray great green greet gregory "
    "grep grew grey greylist grid grief grin grip grocery grotesk ground "
    "group groups grow growth gs25 gtg guarantee guard guardrails guava "
    "gucci guess guest guidance guide guideline guidelines guides guilty "
    "guitar gun gutenberg guy habit habitat had hair hairline half "
    "hall halloween hallway hand handle handler handlers handles handling "
    "handoff hands hang hannah happen happened happens happy harbor hard "
    "hardware harm harness harold harvest has hash hasp haste hat hate have "
    "hazard hbo hdbank hdd he head headache header headers heading headings "
    "headless headline headlines health healthy hear heard heart "
    "heartattack heartbeat heat heater heather heaven heavy heekcaa heel "
    "heels height held helen helicopter hell hello helmet help helper "
    "helpers helvetica hence henry herb here hermes hero herself hesitate "
    "heuristics hex hey hi hidden hide hierarchy high higher highest "
    "highlands highlight highway hill him himself hint hip hire his history "
    "hit hm hmm hoanghamobile hobby hockey hold holder holding holds hole "
    "holiday hollow holly holy home homepage homestay homework honda honest "
    "honey honor hoodie hook hooks hope horizon horizontal horn horror "
    "horse hospital host hostel hosting hot hotel hour hours house hover "
    "however hp href htaccess html http https huawei hub hubspot hue hues "
    "huge hulu human humble humor hundred hungry hunt hurry hurt husband "
    "husk hut hyperedges hyperx hypothesis hyundai hz ice icecream icon "
    "icons id idea ideal ideapad ideas idempotency identical identified "
    "identify identity idk idle ids if ignore ignored ignoring ill illegal "
    "illustration imac image imagery images imagine imap img imho immediate "
    "immediately immigrant immune imo impact impeccable imperative "
    "implement implementation imply import important imports impose improve "
    "improvement improvements in inbox incentive inch incident include "
    "included includes including income incomplete inconsistent incorrect "
    "increase incremental indeed independent independently index indian "
    "indicate indicator indicators individual industrial industry infant "
    "infect inference inflation influence info inform information "
    "infrastructure ingredient init initial initialize inject injection "
    "injury ink inline inner innocent input inputs insect insert inset "
    "inside insight insights insist inspect inspection inspire inspiron "
    "instagram install installation installed instance instances instant "
    "instead instruction instructions instrument insurance int integer "
    "integration integrations integrity intellectual intelligence intend "
    "intended intense intent inter interaction interactions interactive "
    "interest interesting interface interfaces intermediate internal "
    "international internet interpolator interpret interrupt interval "
    "interview interviews into intro introduce introduction invalid "
    "invariants invent inventory invest investigate investment invite "
    "invocation invoice invoke involve io ios ipad iphone ipynb iqoo "
    "iredmail irl iron is island isolated isolation issue issues istio "
    "isuzu it italic itelecom item items iteration its itself ivory jack "
    "jacket jackfruit jacob jacqueline jaguar jail jam james janet janice "
    "january jason java javascript jazz jealous jeans jeff jeffrey "
    "jellyfish jennifer jerry jess jessica jest jet jewel jewelry jira joan "
    "job jobs joe john johnny join joint joke jonathan jordan jose joseph "
    "joshua journal journey joy joyce jpg js json jsx jtexpress juan judge "
    "judgment judith judy juice julia julie july jump june junior jury just "
    "justice justin kafka kakao kanit karen kasumi katana katherine "
    "kathleen kathryn keen keep keeping keith kelly kenneth kept "
    "kerio kernel kevin key keyboard keycdn keychron keys keyword keywords "
    "khaki kia kick kid kidney kidsplaza kienlongbank kill kimberly kimi "
    "kind kinda king kingdom kisame kiss kit kitchen kludge knee knew knife "
    "knock know knowledge known knows koi kyle l8r lab label labels labor "
    "labs lack ladder lady lake lamborghini lamp land landing landrover "
    "lands landscape lane lang language languages lap laptop large largely "
    "larger largest larry larynx laser last late latency later latest "
    "latitude laugh launch laundry laura lauren lavender law lawrence "
    "lawsuit layer layers layout layouts lazada lazy lead leader leading "
    "leads leaf league lean learn learning least leather leave leaves "
    "lecture lecturer led left leg legacy legal legion leisure lemo lemon "
    "lemonade len lend length lenovo lens leopold less lesson let "
    "letsencrypt letter lettuce level levels leverage levis lexus lg li lib "
    "liberal libraries library license licensed lie lienvietpostbank life "
    "lifecycle lift light like likely lillian lime limelight limit "
    "limitations limited limits linda line linear lines link linked "
    "linkedin links lint linux lion liquid lisa lisp list listed listen "
    "listener listing lists literal literature litespeed little live liver "
    "lives livingroom ll lmao load loaded loader loading loads loan local "
    "locale localhost locate location lock locked log logan logger logging "
    "logic logical login logitech logo logos logout logs lois lol lone "
    "lonely long longer look looking looks loona loose lori lose loship "
    "loss lost lot lotte loud louis louisvuitton lounge love lower ls "
    "lucide luck luff luggage lumber lunch lung lust luxury lychee mac "
    "macbook machine mad made madison magenta magic mail mailbox mailserver "
    "main maintain maintenance major make makes making male mall malware "
    "man manage managed management manager mandatory mango mangosteen "
    "manhwa manifest manner manual manually manufacturer many map mapping "
    "maps march margaret margin maria mariadb marilyn marine mark markdown "
    "marked marker markers market marketing marketplace marks markup maroon "
    "marriage married martha martin mary mask mass master mastery match "
    "matches matching material materials math matrix matter matters matthew "
    "mattress max maximum maxsun may maybe mazda mbbank mcp md mdaemon me "
    "meal mean meaning meaningful means meanwhile measure measured "
    "measurement measures meat mechanical mechanics mechanism media medical "
    "medicine medium meet meeting mega megan melody member members memo "
    "memory men mental mention menu mercedes mere merge merged merit "
    "mermaid mesh mess message messages messaging messenger met meta "
    "metadata metal meter method methodology methods metric metrics metro "
    "mexc michael michelle micro microsoft microwave mid middle middleware "
    "midnight miff might migrate migration migrations mild mile milk mill "
    "million millionco min mind mine mini minimal minimum ministop minor "
    "mint minute minutes miracle mirinda mirror mismatch miss missed "
    "missile missing mission mistake mistakes mitigation mitsubishi mix "
    "mixed mixue mjs mm mobifone mobile mock modal mode model models modem "
    "modern modes modest modified modify module modules mom moment moments "
    "momo monday money mongodb monitor monitoring monkey mono monorail "
    "monospace monster month monthly months mood moral more moreover "
    "morning mosque mosquito most mostly mother motion motivation motor "
    "motorbike mount mountain mounted mouse mouth move moved movement moves "
    "movie moving ms msb msi much muji multi multidomain multiple multiply "
    "murder muscle muse museum mushroom music musk must mutation muted "
    "mutual mxmaster my myself mystery myth nail naked namabank name named "
    "names nameserver naming nancy narrative narrow nars narzo nat "
    "natalie nathan nation native natural nav navigate navigation navy near "
    "neat necessary neck necklace need needed needs negative neglect "
    "neighbor neither neo nerve nervous nescafe nest nested nestjs net "
    "netflix network neue neutral never new newbalance newmen news "
    "newsletter newspaper newyear next ng nice nicholas nicole night "
    "nightmarket nike nine nineteen ninety ninjavan ninth nissan nitro no "
    "noah noble nobody nod node nodes noise nokia nomination non none "
    "noodle noon nope nor norma normal north nose not notable note notebook "
    "notebooks notes nothing notice notification notifications notion noto "
    "novel november np npm npx nuclear null nullable number numbered "
    "numbers numeral numeric nuphy nurse nut nuxt nvm nvme oasis object "
    "objective objectives objects obligation observability observe observed "
    "observer obtain obvious ocb occasion occupy occur ocean oceanbank "
    "october octopus odd of ofc off offense offer offers office officer "
    "official offline offset often oh oil ok okay oklch old older olive "
    "olivia olympic omen omg on onboarding once one onedrive oneplus ones "
    "onion online only onto op opacity open openclaw opencode opened "
    "opening opens opera operate operating operation operational operations "
    "opinion oppo opponent opportunities opportunity oppose ops opt optimal "
    "optimization optimize option optional options opus opuscar or ora "
    "oracle orange orbit orchestration orchestrator order orders ordinary "
    "org organ organic organization orientation origin original orm os osmo "
    "ospf ost other others otherwise ought our ours ourselves out outbox "
    "outcome outcomes outline outlined outlook output outputs outside oven "
    "over overall overcome overflow overlap overlay overlays override "
    "overrides overview owe owl owner ownership oxygen oyster pace pack "
    "package packages padding paddings page pages pagination pagoda paid "
    "pain paint painted pair pairs palace pale palette palm pamela pan "
    "panel panels panic pant pants papaya paper parade paragraph paragraphs "
    "parallel param parameter parameters params parent paris parity park parse "
    "parsing part partey partial participant particular partly partner "
    "parts party pass passage passed passenger passes passing passion "
    "passport password past pasta paste patch path pathlib paths patient "
    "patricia patrick pattern patterns paul paula pause pavilion paw pawmi "
    "paxos pay payload payment payoff paypal pdf pea peace peach peak "
    "peanut pear peasant peculiar peel peggy pen penalty pencil "
    "pending penguin pension people pepper pepsi per perceive percent perf "
    "perfect perform performance perhaps period permalink permanent "
    "permission permissions permit persistence persistent person persona "
    "personal perspective pes pet peugeot pgbank pharmacy pharynx phase "
    "phases phenomenon philip philosophy phishing phone photo photograph "
    "photographs photography photos phpmyadmin phrase phuc phyllis physical "
    "physics pi piano pick picture pie piece pig pill pillow pills pilot "
    "pin pineapple pinia pink pinned pins pinterest pioneer pip pipe "
    "pipeline pipelines pitch pitfalls pity pix pixel pixels pizza place "
    "placeholder placeholders placement places plain plan plane planet "
    "planner planning plans plant plastic plate platform platforms play "
    "player playwright please pleased pleasure plenty plesk plot pls plugin "
    "plugins plum plus plz png pnpm pocket poco poem poet poetry point "
    "pointer points pole police policy polish polite poll pollution poly "
    "ponytail pool pop pop3 popular population porco pork porsche port "
    "portfolio portion portrait pos pose position positioning positive "
    "possess possibility possible post poster postfix postgraduate postgre "
    "postgres postgresql postoffice posts pot potato potential pound pour "
    "poverty powder power pox pr practical practice practices prada praise "
    "pray pre precise precision predator predict prefer preferences prefix "
    "pregnancy premise premium preparation prepare presence present "
    "presentation preserve preset president press pressure pretend prev "
    "prevent prevention prevents preview previous price prices pricing "
    "pride priest primary prime principal principle principles print "
    "printed prints prior prioritize priority prisma prison privacy private "
    "prize pro probable probably probe problem problems probook procedural "
    "procedure procedures proceed process processes processing produce "
    "produced produces product production products profession professional "
    "professor profile profit program programming progress progressive "
    "project projects promise promo prompt prompts proof prop proper "
    "properties property proposal props prose prospect protect protection "
    "protocol prototype proud prove provide provided provider provides "
    "proxy ps psychology public publish published pull pulled pulp pulse "
    "puma pumpkin pupil purchase pure purple purpose purse push puss put "
    "puzzle pvcombank px py pytest python qa qos qrcode quad qualify "
    "quality quantity quarantine quarter queries query question questions "
    "queue quick quickly quiet quit quite quiz quota quote rabbit race "
    "rachel racial radii radio radius raid rail rain raise ralph ram "
    "rambutan ramp ran random randy range rank rapid rapidssl rare raster "
    "rat rate rates rather rating ratio rationale raw raymond razer re "
    "reach reached react reactive read readable reader reading readme "
    "readonly reads ready real realistic really realm realme rear reason "
    "reasoning rebecca rebel rebuild recall receipt receive recent recipe "
    "recognition recognize recommend recommendation recommendations "
    "recommended record recorded records recover recovery rect red redbull "
    "reddi reddit redesign redirect redis redmi reduce reduced reduction "
    "reebok refactor refactoring refer reference references refers reflect "
    "reform refresh refrigerator refund refuse regina region regions "
    "register registrar registry regression regular regulate regulatory "
    "reinforce reject rejected rel relate related relationship "
    "relationships relative relax relay release released releases relevant "
    "reliability relief rely rem remain remaining remains remark remember "
    "remind reminder remote remove removed renault render rendered renderer "
    "rendering renders renewal reno rent repair repeat repeated replace "
    "replaced replacement replaces reply repo report reported reporting "
    "reports repository represent reproduce reps republic req request "
    "requested requests require required requirement requirements requires "
    "requiring rerun rescue research reseller resemble reservation reserve "
    "reserved reset resident resist resize resolution resolve resolved "
    "resolves resort resource resources respect respond response responses "
    "responsible responsive rest restart restaurant restore restrict result "
    "results resume retain retention retire retries retry return returned "
    "returns reusable reuse reveal revenue reverse review reviewed reviewer "
    "reviews revision reward rewrite rgb rgba rhonda rhythm rice rich "
    "richard rid ride riff rifle right rights rigid ring riot rise risk "
    "risks rita rival river road roadmap roar roast robert robin robot "
    "roboto rock rocket rofl rog roger role roles roll rollback ronald "
    "root rope rosa rose ross rotation rough round roundcube rounded "
    "route router routes routine routing row roy royal rs rub rubric "
    "ruby rude rug rule ruler rules rumor run runner running runs runtime "
    "runway rural rush russell ryan sacombank sad safari safe safety "
    "said saigonbank sail saint salad salary sale sales salesforce salt "
    "samantha same sample samples samsung samuel sanction sand sandals "
    "sandbox sandra sandwich sanitizer sara sarah sarr sat satisfy "
    "saturated saturday sauce save saved saw sax say says scaffold scale "
    "scales scaling scan scared scarf scenario scenarios scene scenes "
    "schedule schema schemas scheme scholar scholarship school science "
    "scissors scooter scope scoped score scorecard scored scores scoring "
    "scott scratch screen screens screenshot screenshots script scripts "
    "scroll scuff sdk sea seabank seafood sean search season seat second "
    "secondary seconds secret secrets sectigo section sections sector "
    "secure security see seed seek seem seen seeyou segment segments "
    "segoe seize select selected selection selector self sell semantic "
    "semester send sendo sends senior sense sensitive sensor sent sentence "
    "sentences separate separated separately september sequence serial "
    "series serif serious serve served server servers serves service "
    "services session sessions set sets setting settings settle setup seven "
    "seventeen seventh seventy several severe severity sew sftp sh shadcn "
    "shade shader shadow shadows shake shall shallow shame shampoo shannon "
    "shape shaped shapes share shared sharing shark sharon sharp shb she "
    "sheep sheet shelf shell shelter sheriff shields shift shine ship "
    "shipped shipping ships shirley shirt shock shoe shoes shoot shop "
    "shopee shopeepay shore short shortcode shortcuts shorts shot should "
    "shoulder shout show shower showing shown shows shrimp shut shy sick "
    "side sidebar sidecar sigh sight sign signal signals signature "
    "significant signin signup silence silent silently silk silly silver "
    "similar simple sin since sing single sink sir sirui sis sister sit "
    "site sitemap situation six sixteen sixth sixty size sizes sizing "
    "skeleton ski skill skills skin skip skipped skipping skirt sky skyfi "
    "skype slack slate slave sleep slice slide slides slight slightly slim "
    "slip slippers slope slot slots slow slowly slug sm small smaller "
    "smallest smart smarthost smell smile smoke smooth smoothie smtp snail "
    "snake snap snapchat snapshot sneakers sniff snippet snow so soap "
    "soccer social society sock socket socks soda sofa soft software soil "
    "solar sold soldier solid solution solutions solve some someone "
    "something sometimes son song sonnet soon sophisticated sora sorry sort "
    "sorta sorted soul sound soundcloud soup source sources south space "
    "spaces spacing spam spambox span spare spatial spawn speak spec "
    "special specialist species specific specification specified specify "
    "specs speech speed spell spend spf sphere spider spill spin spinach "
    "spirit split spokesman spoofing sport spot spotify spread spring "
    "sprint sprite sql square squeeze squid src ssd ssh ssl sslcertificate "
    "stability stable stack stackpath staff stage staging stair staircase "
    "stairs stake stale stand standard standards star starbucks stare start "
    "started starting startpage starts startup stat state stated statement "
    "statements states static station statistics stats status stay stays "
    "std stead steady steak steal steel steelseries steep stem step "
    "stephanie stephen steps stick still sting stir stock stomach "
    "stomachache stone stop stops storage store stored stores stories storm "
    "story stove str straight strange strategic strategies strategy "
    "strawberry stream streaming street streetfood strength stress stretch "
    "strict strike string strings strip stripe stroke strong structural "
    "structure structured structures student studies studio study stuff "
    "stupid style styles stylesheet styling sub subagent subagents "
    "subdomain subheading subject submission submit subnet subscribe "
    "subscription substance substitute subtle subway succeed success "
    "successful such sudden suffer sugar suggest suicide suit suitcase "
    "suite sum summary summer summit sun sunday sunglasses supabase super "
    "supermarket supply support supported supporting supports suppose "
    "supreme sure surface surfaces surgeon surgery surprise surprised "
    "surround survey survive susan suse suspect suspense suss sustain "
    "suzuki svelte svg swap swat swear sweat sweater sweep sweet swim swine "
    "swing swipe swiss switch swum syllable symbol symptom sync syntax "
    "synthetic syrup sys system systematic systems tab table tables tablet "
    "tabs tackle tag tags tail tailwind take takecare taken takes tale "
    "talent talk tall tammy tank tap tape tar target targets tarte task "
    "tasks taste tax taxi tbh tea teach teacher teal team teams teamviewer "
    "tear tech techcombank technical technique techniques technology "
    "telegram telephone telescope tell tells temp temperature template "
    "templates temple temporary ten tenant tend tennis tension tent tenth "
    "teresa term terminal terms terrible territory terry tesla tess test "
    "tested testing tests tet text textbook texture th thai than thank "
    "thanks thankyou that the theater thecoffeehouse thegioididong their "
    "them theme themes themselves then theneoai theory therapy there "
    "therefore theresa these they thick thief thin thing things think "
    "thinking thinkpad third thirsty thirteen thirty this thomas thorax "
    "thorough those thought thousand thread threads threat three threejs "
    "threshold thresholds throat through throw throws thumb thumbnail "
    "thursday thus thx ticket tickets tidal tide tie tier tierney tiers "
    "tiff tiffany tiger tight tiki tiktok tile tiles till timber time "
    "timeline timeout timer times timestamp timing timothy tin tina tint "
    "tinted tiny tip tire tired tissue title titles tls tmp to toasts "
    "tobacco tocotoco today todo todomvc toe together toggle token tokens "
    "told tomato tomorrow ton tone tongue tonight took tool tooling toolkit "
    "tools tooltip tooth toothache toothbrush toothpaste top topic topics "
    "torino toss total touch touches tough tour toward towel tower town toy "
    "toyota tpbank tr trace track tracked tracker tracking tracy trade "
    "tradition traffic trail train training tram transaction transactions "
    "transfer transform transition transitions translate translation "
    "translucent transparent transport traps travel tray treat treatment "
    "treaty tree trello trend triage trial tribe tribunal trick trigger "
    "triggers trillion trip troop trouble troubleshooting truck true truly "
    "trunk trust truth try ts tshirt tsx ttyl tube tuesday tuition tune "
    "tunnel turkey turn turns turquoise turtle tutor twelfth twelve twenty "
    "twice twin twitch twitter two tws txt ty tyler type typed typeface "
    "typeof types typescript typical typically typography u2 uefi ugly uh "
    "ui ultimate ultraviewer umbrella unable unavailable unaware unchanged "
    "uncle uncover undefined undeliverable under undergo undergraduate "
    "underline understand understanding unexpected uniform union uniqlo "
    "unique unit united units unity universal universe university unknown "
    "unless unlike unlikely unnecessary unrelated until unused unusual up "
    "update updated updates upgrade upload upon upper uppercase upset urban "
    "urge url uryu us usage usb use used useful user username users uses "
    "using usopp usual usually utf utilities utility utils utm uv ux "
    "vacation vaccine vacuum vague valentine valid validate validated "
    "validation validator valley valuable value values van variable "
    "variables variant variants variety various varmilo vary vasco vast ve "
    "vector vegetable vehicle vein velocity vendor venture verb verbatim "
    "vercel verdict verification verified verify verona version versions "
    "versus vertical vertx very vespa vessel veteran via vib viber victim "
    "victoria victory video vietcapitalbank vietcombank vietinbank "
    "vietnamese vietnamobile viettel viettelpay viettelpost view viewport "
    "views village vinamilk vinaphone vincent vinfast vingroup vinhomes "
    "vinmart vinmec vinpearl vinschool violate violation violations "
    "violence violent violet viper virginia virtual virus visibility "
    "visible vision visit visitor visual visualization vital vite vitest "
    "vivaldi vivo vivobook vlan vnpay vnpost vocabulary vodka voice void "
    "volkswagen volume volvo vote vowel voyage vpbank vpn vps vrbank vs vue "
    "vuejs vw wage waist wait waiting wake walk wall wallet walnut wanda "
    "wander wanna want wants war ward wardrobe warehouse warm warn warning "
    "warnings was wash washingmachine wasp waste watch water waterfall "
    "watermelon wave waves way we weak wealth weapon wear weather weave web "
    "webex webhosting webmail webp website wechat wedding wednesday week "
    "weekday weekend weekly weeks weigh weight weighted weights weird "
    "welcome welfare well went were west wet wey whale what whatever "
    "whatsapp wheat wheel when where whereas whether which while whip whisk "
    "whiskey whisper white whitelist whmcs who whois whole whom whose why "
    "wide widget width widths wif wife wiki wild wildcard will william "
    "willie win wind window windows wine wing winmart winner wins wintel "
    "winter wipe wire wisdom wise wish wisp wispy with withdraw within "
    "without witness wix wjsn woff wolf woman won wonder woocommerce wood "
    "wooden wool word wordmark wordpress words work worked worker workers "
    "workflow workflows working works workspace world worried worry worse "
    "worship worth would wound wow wp wrap wrapper wrist write writer "
    "writes writing written wrong wrote wtf wuss www xanh xiaomi xl xps xs "
    "yahoo yamaha yaml yandex yard yay yeah year years yell yellow yep yes "
    "yesterday yet yeti yield yml yoga yogurt you young your yours yourself "
    "youth youtube ysl yw zachary zalo zalopay zara zealous zenbook zendesk "
    "zero zod zone zoo zoom "
).split()
for word in EN_R6:
    check(f"EN r6 gõ thật đọc Việt/literal {word}", typed_ok(word))
for word in ("Paste", "Cursor", "Basis", "Cisco", "Asus", "Wix",
             "Suse", "Bosch", "Corsair", "Pes", "Census", "Oasis",
             "Haste", "Chaste", "Disney", "Porsche", "Pixel",
             "Paris", "Vespa"):
    check(f"EN r6 hoa đầu gõ thật {word}", typed_ok(word))
for word in ("PASTE", "CURSOR", "BASIS", "CISCO", "ASUS", "WIX",
             "SUSE", "BOSCH", "CORSAIR", "PES", "CENSUS", "OASIS",
             "HASTE", "CHASTE"):
    check(f"EN r6 hoa toàn bộ gõ thật {word}", typed_ok(word))
check("cursors gõ thật cuố", typed_ok("cursors"))
check("Cursors gõ thật Cuố", typed_ok("Cursors"))
VN_HOMOGRAPH_R6 = {
    "axis": 'axis', "chef": "chè", "lawn": "lăn", "caps": "cáp",
    "bars": "bá", "deps": "dép", "loops": "lốp", "vans": "ván",
    "owns": "ớn", "sans": "sán", "def": "dè", "var": "vả",
    "vars": "vá", "ref": "rè", "refs": "ré", "res": "ré",
    "buf": "bù", "uri": "uri", "cos": "có", "lee": "lê",
    # v7.12 rule chung VMV: uri/eso/mari marker truoc
    # nguyen am literal identity (dau go sau cum uir/
    # eos/mair), khong con doc Viet uri/eso/mari.
    "maxus": 'maxus', "eso": "eso", "mari": "mari", "char": "chả",
    "dd": "đ", "ee": "ê",
}
for raw, want in VN_HOMOGRAPH_R6.items():
    check(f"homograph r6 VN {raw}->{want}", compose(raw) == want)
for sentence in ("copy and paste the link",
                 "move the cursor here",
                 "on the basis of this report",
                 "please paste the url and move the cursor",
                 "cisco asus wix suse bosch corsair",
                 "the census and oasis haste chaste"):
    kb = KeyboardSim()
    for ch in sentence:
        if ch == " ":
            kb.space()
        else:
            kb.press(ch)
    kb.space()
    check(f"support r6 gõ thật {sentence!r}",
          kb.display() == SENTENCE_READINGS.get(sentence, sentence) + " ")


# ===== Vòng sửa 7 (audit r6 L1 hẹp): thirst/mercy/casino/
# basil/murmur/basin/mason/maximize bổ sung từ điển
# 5.801 -> 5.816 (+ corazon/arizona/marzipan/hertz/berzerk/narzo/isuzu
# họ z); vá lớp z gõ thật: buffer dở + z là tiền tố từ Anh
# trong từ điển thì z là chữ thường, không gỡ phím dấu
# (horizon/maximize compose đúng nhưng gõ từng phím từng
# thành hoion/maimie). Corpus Anh phía trên + dưới đây đều
# kiểm gõ thật từng phím + space qua KeyboardSim.
EN_R7 = (
    "horizon horizons maximize maximized maximizes maximizing "
    "minimize minimized organize organized recognize recognized "
    "freeze freezes freezing breeze breezes size sizes prize "
    "prizes lazy crazy amazing azalea corazon arizona marzipan "
    "tarzan orzo ersatz berzerk scherzo intermezzo mezzo pizza "
    "jazz buzz quiz waltz blitz spritz chintz kibitz pizazz "
    "dozen citizen magazine frozen realize apologize azure "
    "seize seizure seized seizures optimize optimized customize "
    "customized authorize authorized unauthorized summarize "
    "summarized categorize categorized characterize "
    "characterized emphasize emphasized memorize memorized "
    "hospitalize normalize normalized prioritize prioritized "
    "specialize specialized stabilize stabilized utilize "
    "utilized analyze analyzed paralyze centralize decentralize "
    "formalize generalize harmonize immobilize immunize "
    "industrialize localize materialize modernize monopolize "
    "neutralize personalize popularize privatize publicize "
    "randomize rationalize reorganize revolutionize sanitize "
    "scandalize scrutinize serialize socialize standardize "
    "symbolize synchronize systematize terrorize theorize "
    "traumatize urbanize vandalize vaporize visualize vocalize "
    "westernize zebra zero zone zoo zoom zip zap zigzag zodiac "
    "zombie zealous zenith zephyr gauze bronze chosen blazer "
    "blazers daze dazed dazzle dazzling dizzy drizzle drizzling "
    "fizzle frazzle frizzle grizzle guzzle muzzle nuzzle puzzle "
    "puzzling sizzle sizzling swizzle bazooka bazaar bizarre "
    "blizzard buzzard buzzing chimpanzee gazelle gazette "
    "gizzard hazard hazardous jazzed jazzy lizard lizards "
    "lozenge mozzarella plaza plazas pretzel pretzels snooze "
    "snoozing wheeze wheezing hazy cozy dozy snoozy woozy boozy "
    "breezy cheesy easy greasy queasy sleazy wheezy amaze "
    "amazed amazement blaze blazed craze crazed faze fazed gaze "
    "gazed gazer glazier glaze glazed graze grazed haze hazed "
    "laze lazed maze mazed raze razed sized sizer prized "
    "squeeze squeezed squeezing hertz thirst thirsts mercy "
    "mercies casino casinos basil basils murmur murmurs basin "
    "basins mason masons corazons marzipans berzerks narzo isuzu"
).split()
for word in EN_R7:
    check(f"EN r7 gõ thật đọc Việt/literal {word}", typed_ok(word))
for word in ("Thirst", "Mercy", "Casino", "Basil", "Murmur",
             "Basin", "Mason", "Maximize", "Horizon", "Corazon",
             "Arizona", "Marzipan", "Hertz", "Berzerk"):
    check(f"EN r7 hoa đầu gõ thật {word}", typed_ok(word))
for word in ("THIRST", "MERCY", "CASINO", "BASIL", "MURMUR",
             "BASIN", "MASON", "MAXIMIZE", "HORIZON", "CORAZON",
             "ARIZONA", "MARZIPAN", "HERTZ", "BERZERK"):
    check(f"EN r7 hoa toàn bộ gõ thật {word}", typed_ok(word))
for sentence in ("the horizon looks clear today",
                 "have mercy on us",
                 "the casino is near the hotel",
                 "add basil and garlic to the soup",
                 "maximize the window",
                 "quench your thirst",
                 "the mason and the basin",
                 "a murmur of mercy"):
    kb = KeyboardSim()
    for ch in sentence:
        if ch == " ":
            kb.space()
        else:
            kb.press(ch)
    kb.space()
    check(f"câu r7 gõ thật {sentence!r}",
          kb.display() == SENTENCE_READINGS.get(sentence, sentence) + " ")
# z gỡ dấu Việt; token cấu trúc literal z là chữ z.
for seq, want in (("casz", "ca"), ("cansz", "can"),
                  ("chusiz", "chusiz"), ("casfz", "ca"),
                  ("hasz", "ha"), ("excellentz", "excellentz")):
    kb = KeyboardSim()
    check(f"z r7 {seq}->{want}", kb.type(seq) == want)
# Nguồn: không còn từ điển Anh/khóa từng từ/hâm nóng wordlist.
check("EnglishWordlist.kt đã xóa",
      not (ROOT / "app/src/main/java/com/meowlish/stickerkeyboard"
           "/telex/EnglishWordlist.kt").exists())
check("TelexEngine không từ điển/khóa từng từ",
      "EnglishWordlist" not in TELEX_KT
      and "isEnglishWord" not in TELEX_KT
      and "isVietnameseLock" not in TELEX_KT
      and "VIETNAMESE_WINS" not in TELEX_KT
      and "fun warmUp" not in TELEX_KT)
check("nhận diện cấu trúc âm tiết Việt",
      "isTelexAllowedField" in SERVICE_KT)
check("trần buffer 48 + đuôi literal",
      "MAX_COMPOSING_RAW = 48" in SERVICE_KT
      and "composingLiteralTail" in SERVICE_KT
      and "searchLiteralTail" in SERVICE_KT)
check("Service không hâm nóng từ điển",
      "TelexEngine.warmUp" not in SERVICE_KT)
check("corpus cách đọc Việt khóa đếm",
      len(VIET_READINGS) == 838)  # v5.1 r26 identity A+B: -8 discuss/dismiss/hostess/depress/excess/recess/express/runway giu nguyen van

print(f"\nenglish_corpus_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
