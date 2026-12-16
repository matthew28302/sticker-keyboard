# -*- coding: utf-8 -*-
"""Port Python của EnterAction.kt + SuggestionEngine.kt (v2.2).
Chạy: python3 tests/enter_suggestion_test.py (thoát 0 khi tất cả pass)."""
import sys, unicodedata

# Hằng số Android EditorInfo/InputType
IME_MASK_ACTION = 0xFF
UNSPEC, NONE, GO, SEARCH, SEND, NEXT, DONE, PREV = range(8)
NO_ENTER = 0x40000000
MULTI = 0x00020000

def resolve(ime_options, input_type=0, action_id=0, action_label=None):
    # Trả (kind, actionId, label) khớp EnterAction.kt v2.2
    multiline = bool(input_type & MULTI)
    if ime_options & NO_ENTER:
        return ("NEWLINE" if multiline else "KEY_ENTER", 0, "⏎")
    if action_id != 0 and action_label and action_label.strip():
        return ("ACTION", action_id, action_label)
    masked = ime_options & IME_MASK_ACTION
    label = {SEARCH: "🔍", SEND: "➤", GO: "→", DONE: "✓",
             NEXT: "⇥", PREV: "⇤"}.get(masked)
    if label:
        return ("ACTION", masked, label)
    return ("NEWLINE" if multiline else "KEY_ENTER", 0, "⏎")

COMMON = ["cảm", "cầm", "cơm", "chào", "chị", "không", "khỏe", "mèo",
          "mai", "muốn", "ngon", "nhớ", "thương", "thích", "yêu"]

def fold(t):
    nfd = unicodedata.normalize("NFD", t.lower())
    return "".join(c for c in nfd if unicodedata.category(c) != "Mn").replace("đ", "d")

def suggest(prefix, learned=None, limit=3):
    learned = learned or {}
    p = prefix.strip().lower()
    if len(p) < 2:
        return []
    f = fold(p)
    has_tone = any(ord(c) > 127 for c in p)
    m = lambda w: w != p and (w.startswith(p) if has_tone else fold(w).startswith(f))
    hits = [w for w, _ in sorted(learned.items(), key=lambda kv: -kv[1]) if m(w)]
    hits += [w for w in COMMON if m(w)]
    out = []
    for w in hits:
        if w not in out:
            out.append(w)
    return out[:limit]

CASES = [
    # Enter action
    (resolve(SEARCH), ("ACTION", SEARCH, "🔍")),
    (resolve(SEND), ("ACTION", SEND, "➤")),
    (resolve(GO), ("ACTION", GO, "→")),
    (resolve(DONE), ("ACTION", DONE, "✓")),
    (resolve(NEXT), ("ACTION", NEXT, "⇥")),
    (resolve(PREV), ("ACTION", PREV, "⇤")),
    (resolve(UNSPEC), ("KEY_ENTER", 0, "⏎")),
    (resolve(NONE), ("KEY_ENTER", 0, "⏎")),
    # Multiline: app đặt NO_ENTER_ACTION kèm SEND -> vẫn xuống dòng
    (resolve(SEND | NO_ENTER, MULTI), ("NEWLINE", 0, "⏎")),
    (resolve(SEARCH | NO_ENTER), ("KEY_ENTER", 0, "⏎")),
    # Flag khác lẫn vào imeOptions không phá mask
    (resolve(SEND | 0x2000000), ("ACTION", SEND, "➤")),
    # Nhãn tùy chỉnh của app thắng
    (resolve(UNSPEC, 0, 42, "Gửi ngay"), ("ACTION", 42, "Gửi ngay")),
    (resolve(SEND, 0, 42, "  "), ("ACTION", SEND, "➤")),
    (resolve(UNSPEC, MULTI), ("NEWLINE", 0, "⏎")),
    (resolve(SEND, MULTI), ("ACTION", SEND, "➤")),
    # Gợi ý
    (suggest("ca"), ["cảm", "cầm"]),
    (suggest("cả"), ["cảm"]),
    (suggest("kh"), ["không", "khỏe"]),
    (suggest("c"), []),
    (suggest(""), []),
    (suggest("xyz"), []),
    (suggest("me"), ["mèo"]),
    (suggest("th"), ["thương", "thích"]),
    (suggest("ca", {"canh": 5, "cảm": 1}), ["canh", "cảm", "cầm"]),
    (suggest("cảm"), []),  # đã hoàn chỉnh, không gợi ý chính nó
    (fold("Đường"), "duong"),
]

fails = 0
for i, (got, want) in enumerate(CASES):
    if got != want:
        fails += 1
        print(f"FAIL #{i}: got={got!r} want={want!r}")
print(f"{len(CASES) - fails}/{len(CASES)} pass")
sys.exit(1 if fails else 0)
