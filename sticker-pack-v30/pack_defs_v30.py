#!/usr/bin/env python3
"""Định nghĩa các bộ sticker tải thêm v3.0: chọn/lọc/phân loại
biểu cảm theo contact sheet đã xem từng bộ (chỉ số = thứ tự ảnh
trên trang sticked.app/market/<slug>). skip = chữ nước ngoài,
mờ/tối, nền đen bệt, trùng, không phù hợp. texts = chữ Việt vẽ
code đúng dấu lên meme."""

PACK_DEFS = [
    {
        "id": "meo-meme-anh",
        "name": "Mèo meme ảnh thật",
        "desc": "Mèo thật biểu cảm bựa kiểu meme Facebook/TikTok.",
        "sources": [
            ("Meme_cats2118_by_TgEmodziBot", "cuoi", {
                1: "dethuong", 2: "dethuong", 4: "ngu",
                5: "dethuong", 6: "ngu", 9: "dethuong",
                11: "ngu", 14: "dethuong", 15: "dethuong",
                16: "ngau", 20: "soc", 21: "ngu", 24: "gian",
                25: "soc", 26: "buon", 28: "buon",
                31: "dethuong", 32: "soc", 35: "ngu",
                36: "ngu", 37: "dethuong", 38: "ngau",
                40: "dethuong", 41: "soc", 43: "nghi",
                44: "anuong", 45: "ngau", 47: "dethuong",
                49: "soc", 51: "cuoi", 53: "cuoi",
                54: "dethuong", 55: "nghi",
            }, {0, 7, 10, 12, 13, 18, 19, 22, 23, 27, 29, 30,
                34, 42, 46, 48, 52}, {}),
        ],
    },
    {
        "id": "meo-hoa-trang",
        "name": "Mèo hóa trang",
        "desc": "Mèo thật mặc đồ hóa trang đủ nghề đủ kiểu.",
        "sources": [
            ("goddamn_cats", "cuoi", {
                3: "dilam", 5: "anuong", 6: "chucmung",
                9: "anuong", 13: "ngau", 14: "chucmung",
                18: "gian", 19: "ngau", 21: "dilam",
                23: "anuong", 24: "ngau", 25: "ngau",
                31: "dilam", 33: "dilam", 35: "ngu",
                39: "ngau", 40: "ngau", 41: "gian",
                42: "dethuong", 43: "dilam", 47: "dilam",
                49: "ngau", 50: "ngu", 51: "dethuong",
                54: "chucmung", 57: "dethuong",
            }, {17, 46, 52, 55}, {}),
        ],
    },
    {
        "id": "mofusand",
        "name": "Mèo Mofusand",
        "desc": "Mèo vẽ Mofusand mềm mại, ngủ ngon ăn ngon.",
        "sources": [
            ("kittens_mofusand_2", "dethuong", {
                0: "chao", 1: "anuong", 2: "dilam", 3: "ngu",
                4: "ngu", 5: "ngu", 6: "ngu", 7: "anuong",
                9: "ngu", 10: "ngu", 11: "ngu", 12: "ngu",
                13: "ngu", 14: "ngu", 15: "ngu", 19: "yeu",
                27: "ngau", 28: "anuong", 29: "anuong",
                31: "yeu", 32: "soc", 34: "yeu", 35: "yeu",
                37: "yeu", 38: "yeu", 40: "yeu", 49: "anuong",
                50: "anuong", 51: "anuong", 52: "anuong",
                56: "yeu", 58: "cuoi", 59: "cuoi", 60: "cuoi",
                61: "anuong", 62: "ngu", 63: "ngu", 64: "cuoi",
                65: "cuoi", 67: "buon", 68: "anuong",
                69: "anuong", 70: "cuoi", 71: "cuoi",
            }, {8, 39, 55}, {}),
        ],
    },
    {
        "id": "capoo",
        "name": "Mèo xanh Capoo",
        "desc": "Bugcat Capoo xanh lè biểu cảm đủ mọi tâm trạng.",
        "sources": [
            ("kiki_jiji_bugcat_capoo_3_by_fStikBot", "cuoi", {
                0: "gian", 5: "nghi", 9: "gian", 13: "buon",
                18: "gian", 19: "yeu", 23: "dethuong",
                24: "yeu", 25: "ngau", 26: "ngu", 27: "chao",
                28: "soc", 32: "dethuong", 33: "yeu",
                34: "cuoi", 36: "ngu", 37: "ngu", 38: "ngau",
                39: "nghi", 40: "buon", 41: "yeu", 42: "ngu",
                43: "ngu", 45: "ngu", 47: "dethuong",
                54: "yeu", 55: "nghi", 58: "gian",
                59: "buon", 60: "buon", 65: "cuoi",
                66: "cuoi", 67: "anuong", 68: "ngu",
                69: "yeu",
            }, {1, 2, 3, 4, 6, 7, 8, 10, 11, 12, 14, 15, 16,
                17, 20, 21, 22, 29, 30, 31, 35, 44, 46, 48,
                49, 50, 51, 52, 53, 56, 57, 61, 62, 63, 64,
                70, 71}, {}),
        ],
    },
    {
        "id": "chiikawa",
        "name": "Chiikawa & Hachiware",
        "desc": "Chiikawa, Hachiware, Usagi nét vẽ tay siêu dễ thương.",
        "sources": [
            ("chiikawawawa_by_fStikBot", "dethuong", {
                0: "yeu", 2: "cuoi", 4: "anuong", 5: "dethuong",
                7: "ngu", 9: "ngu", 11: "ngu", 12: "soc",
                13: "chao", 15: "buon", 18: "cuoi", 19: "chao",
                20: "chao", 21: "yeu", 22: "dethuong",
                23: "buon", 25: "buon", 26: "ngu", 27: "dethuong",
                28: "buon", 29: "dethuong", 31: "anuong",
                32: "cuoi", 34: "dilam", 35: "cuoi",
                36: "cuoi", 38: "yeu", 39: "soc", 40: "chao",
                41: "yeu", 43: "cuoi", 45: "chao", 46: "yeu",
                47: "chao", 48: "yeu", 49: "cuoi",
                50: "chao", 51: "soc", 53: "buon", 55: "cuoi",
                57: "chao", 58: "cuoi", 60: "cuoi", 61: "soc",
            }, {3, 6, 8, 10, 14, 16, 17, 24, 30, 33, 37, 42,
                44, 52, 54, 62, 63}, {}),
        ],
    },
    {
        "id": "vit-ech",
        "name": "Vịt & ếch meme",
        "desc": "Vịt vàng biểu cảm và ếch xanh chill đủ kiểu.",
        "sources": [
            ("UtyaDuck", "cuoi", {
                1: "dethuong", 2: "dethuong", 4: "dethuong",
                5: "buon", 7: "gian", 8: "gian", 9: "ngau",
                10: "gian", 11: "chao", 12: "buon", 13: "gian",
                16: "nghi", 17: "chucmung", 18: "buon",
                20: "gian", 21: "dethuong", 23: "yeu",
                24: "ngu", 25: "dethuong", 26: "dethuong",
                27: "ngau", 29: "chucmung", 31: "dilam",
                32: "buon", 35: "soc", 37: "buon",
                38: "anuong", 39: "buon",
            }, {3, 6, 14, 15, 19, 22, 28, 30, 33, 34}, {}),
            ("Cutephrogs", "dethuong", {
                0: "yeu", 2: "ngu", 3: "anuong", 8: "dilam",
                9: "anuong", 11: "anuong", 12: "ngu",
                13: "ngau", 14: "cuoi", 15: "cuoi", 17: "soc",
                20: "ngau", 21: "buon", 22: "yeu", 23: "yeu",
                24: "cuoi", 25: "anuong", 26: "ngu",
                27: "cuoi", 29: "ngau", 30: "anuong",
                31: "ngu", 33: "ngau", 35: "dethuong",
                36: "anuong", 38: "cuoi", 39: "ngu",
            }, {4, 5, 18, 32, 37}, {}),
        ],
    },
    {
        "id": "hamster-meme",
        "name": "Hamster meme",
        "desc": "Hamster trắng meme vẽ tay biểu cảm cực bựa.",
        "sources": [
            ("hamstersmeme2_by_fStikBot", "cuoi", {
                2: "buon", 3: "soc", 4: "buon", 6: "nghi",
                7: "chucmung", 8: "dethuong", 10: "buon",
                13: "chao", 14: "nghi", 15: "buon",
                20: "soc", 21: "ngau", 22: "gian", 23: "gian",
                25: "gian", 26: "gian", 27: "dethuong",
                28: "nghi", 30: "dilam", 31: "anuong",
                32: "soc", 33: "gian", 34: "dethuong",
                37: "ngau", 38: "dethuong", 39: "nghi",
                40: "yeu", 41: "buon", 43: "ngau",
                44: "anuong", 47: "ngau", 50: "nghi",
                51: "ngau", 52: "dethuong", 54: "cuoi",
                55: "chao", 57: "ngau", 58: "yeu",
                59: "chucmung", 60: "soc", 61: "anuong",
                62: "cuoi", 63: "ngau",
            }, {1, 19, 24, 29, 35, 36, 42, 45, 46, 48, 53,
                56}, {}),
        ],
    },
    {
        "id": "shiba",
        "name": "Chó Shiba",
        "desc": "Shiba thật tròn vo, cười ngủ yêu đủ kiểu.",
        "sources": [
            ("ShibaTor2", "dethuong", {
                3: "ngu", 5: "ngu", 8: "gian", 9: "cuoi",
                10: "cuoi", 12: "gian", 15: "cuoi", 16: "yeu",
                17: "ngu", 18: "yeu", 20: "anuong",
                21: "cuoi", 23: "yeu", 27: "cuoi",
                29: "ngu", 31: "ngu", 33: "soc", 35: "anuong",
                36: "gian", 38: "ngu", 40: "cuoi", 41: "ngu",
                44: "ngau", 45: "cuoi", 46: "ngu", 47: "ngu",
                48: "anuong", 50: "ngu", 51: "anuong",
                54: "ngu", 55: "anuong", 57: "gian",
                61: "ngu", 62: "ngu", 63: "cuoi",
            }, {7, 11, 37, 58, 60}, {}),
        ],
    },
    {
        "id": "an-uong",
        "name": "Ăn uống ngon",
        "desc": "Kem, bánh, pizza, sushi… nhìn là thèm.",
        "sources": [
            ("foodtoday", "anuong", {
                15: "chucmung", 26: "chucmung",
            }, {4, 6, 7, 8, 9, 10, 11, 22, 23, 24, 25, 35,
                36, 37, 39, 40, 44, 45, 46, 47, 48, 49, 50,
                51, 52, 53, 54, 55, 56, 57, 58, 59, 60, 61,
                62, 63, 66, 69, 75}, {}),
        ],
    },
    {
        "id": "cap-doi",
        "name": "Cặp đôi yêu thương",
        "desc": "Cặp đôi anime đỏ xanh ôm ấp ngọt ngào.",
        "sources": [
            ("anicutecouple", "yeu", {
                0: "chao", 1: "chao", 3: "chao", 5: "chao",
                6: "ngu", 7: "cuoi", 8: "cuoi", 12: "soc",
                13: "ngu", 18: "soc", 24: "soc", 26: "chao",
                28: "chao", 32: "gian", 34: "cuoi",
                35: "dethuong", 36: "buon", 40: "chao",
                41: "chao", 43: "chao", 45: "chao",
                46: "ngu", 47: "cuoi", 48: "cuoi",
                50: "dethuong", 52: "soc", 53: "ngu",
                54: "soc", 60: "ngu", 62: "dethuong",
            }, {30}, {}),
        ],
    },
    {
        "id": "meme-chu-viet",
        "name": "Meme chữ Việt",
        "desc": "Mặt meme kinh điển kèm chữ Việt bựa đúng dấu.",
        "sources": [
            ("AllTheMemes", "cuoi", {
                3: "soc", 4: "cuoi", 5: "ngau", 6: "chu",
                7: "chu", 8: "dethuong", 12: "cuoi",
                15: "nghi", 16: "cuoi", 17: "gian",
                18: "ngau", 19: "chu", 20: "nghi",
                21: "buon", 22: "dethuong", 23: "nghi",
                24: "ngau", 25: "chu", 26: "chao",
                27: "yeu", 28: "cuoi", 29: "dilam",
                30: "soc", 31: "soc", 32: "chu",
                33: "ngau", 34: "dilam", 35: "gian",
                36: "nghi", 37: "gian", 38: "chu",
                39: "dilam", 40: "soc", 41: "ngau",
                42: "buon", 43: "buon", 44: "cuoi",
                45: "buon", 46: "buon", 47: "buon",
                48: "chu", 49: "nghi", 50: "buon",
                51: "chao", 52: "gian", 53: "anuong",
                56: "dilam", 57: "gian", 58: "gian",
                59: "gian", 60: "soc", 61: "gian",
                62: "ngau", 68: "soc", 69: "nghi",
                70: "nghi", 71: "chu", 72: "ngau",
                73: "dilam", 74: "chucmung", 75: "ngau",
                76: "cuoi", 78: "cuoi", 79: "cuoi",
            }, {9, 54, 55, 63, 64, 65, 66, 67}, {
                0: "Cười đểu", 1: "Cười xỉu", 3: "Trời đất ơi!",
                6: "Ờ rồi sao?", 7: "Chịu luôn", 11: "Hề chúa",
                15: "Để suy nghĩ đã", 19: "Không cảm xúc",
                21: "Khóc luôn á", 25: "Biết thừa",
                26: "Chuẩn luôn!", 30: "Ngơ ngác",
                32: "Ai biết đâu?", 35: "Khó chịu vô cùng",
                38: "Mệt mỏi", 43: "Khóc hết nước mắt",
                46: "Buồn của tôi", 48: "Hết cứu",
                51: "Làm ơn mà", 53: "Đói quá trời",
                56: "Sếp dí deadline", 57: "Bực mình!",
                60: "Sốc toàn tập", 62: "Ngầu chưa?",
                68: "Không thể tin được", 71: "Đau đầu quá",
                72: "Liếc nhẹ", 73: "Code chạy rồi!",
                74: "Quẩy lên!", 77: "Vui quá trời",
                78: "Haha chịu!",
            }),
        ],
    },
    {
        "id": "shin-kirby",
        "name": "Shin-chan & Kirby",
        "desc": "Shin bựa và Kirby hồng tròn vo.",
        "sources": [
            ("shinchanstikercentiluka", "cuoi", {
                0: "gian", 1: "gian", 2: "buon", 3: "yeu",
                5: "buon", 6: "yeu", 7: "yeu", 8: "gian",
                9: "ngu", 10: "gian", 13: "ngu", 14: "ngu",
                15: "ngu", 17: "buon", 18: "soc", 19: "buon",
                20: "buon", 21: "dethuong", 22: "ngau",
                23: "ngu", 25: "soc", 26: "ngu", 28: "buon",
                29: "cuoi", 30: "dilam", 31: "buon",
                35: "yeu", 36: "dethuong", 38: "soc",
                39: "nghi",
            }, {16, 24, 27, 32, 33, 34, 37}, {}),
            ("ilovekirby", "dethuong", {
                0: "soc", 1: "ngu", 2: "gian", 4: "ngu",
                5: "gian", 7: "gian", 9: "dethuong",
                10: "anuong", 11: "chucmung", 13: "anuong",
                14: "anuong", 15: "cuoi", 16: "cuoi",
                17: "soc", 18: "ngu",
            }, {3, 6, 8, 19, 20, 21, 22, 23, 24}, {}),
        ],
    },
    {
        "id": "meo-luna",
        "name": "Mèo Luna",
        "desc": "Mèo Luna mặt cận cảnh biểu cảm meme.",
        "sources": [
            ("monkey_cat_luna", "dethuong", {
                0: "soc", 2: "chucmung", 3: "ngu", 5: "soc",
                8: "cuoi", 10: "soc", 11: "anuong",
                12: "ngau", 13: "cuoi", 15: "cuoi",
                22: "yeu", 26: "soc", 27: "yeu", 30: "ngu",
                33: "cuoi", 34: "ngu", 36: "soc",
                37: "dethuong", 41: "chucmung", 43: "dilam",
                44: "nghi", 45: "chucmung", 49: "soc",
                50: "ngu", 51: "ngu", 52: "gian",
                54: "buon", 55: "gian", 56: "soc",
                57: "cuoi", 58: "anuong", 60: "nghi",
            }, {7, 19, 35, 47, 53, 61}, {}),
        ],
    },
]

# Mofusand nguồn có 98 sticker, file tải 2,3 MB vượt trần lô
# manifest 1,95 MB: tách 2 bộ theo khoảng chỉ số.
_mofu = next(p for p in PACK_DEFS if p["id"] == "mofusand")
_slug, _default, _over, _skip, _texts = _mofu["sources"][0]
_mofu["sources"] = [(_slug, _default, _over,
                     _skip | set(range(48, 120)), _texts)]
PACK_DEFS.insert(PACK_DEFS.index(_mofu) + 1, {
    "id": "mofusand-2",
    "name": "Mèo Mofusand 2",
    "desc": "Mèo Mofusand phần 2: ăn ngon, đạp xe, ngủ ấm.",
    "sources": [(_slug, _default, _over,
                 _skip | set(range(0, 48)), _texts)],
})

# Meme kèm chữ Việt: xếp biểu cảm Kèm chữ (cân chip chu yếu).
_meme = next(p for p in PACK_DEFS if p["id"] == "meme-chu-viet")
_meme["sources"][0][2].update({
    i: "chu" for i in
    [0, 1, 11, 21, 26, 30, 35, 43, 46, 51, 53, 56, 57, 60,
     62, 68, 72, 73, 74, 77, 78]
})
