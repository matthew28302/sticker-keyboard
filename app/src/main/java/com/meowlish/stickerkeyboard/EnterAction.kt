package com.meowlish.stickerkeyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo

/**
 * Quyết định phím Enter làm gì, theo chuẩn Android/Gboard:
 * - App khai báo action (SEARCH/SEND/GO/DONE/NEXT/PREVIOUS) qua
 *   imeOptions và không đặt IME_FLAG_NO_ENTER_ACTION →
 *   performEditorAction(), phím Enter đổi nhãn theo action.
 * - App đặt actionLabel/actionId tùy chỉnh → tôn trọng nhãn của app.
 * - Ô multiline (hoặc IME_FLAG_NO_ENTER_ACTION trên ô multiline) →
 *   xuống dòng thật bằng commitText("\n").
 * - Ô một dòng không action → gửi KEYCODE_ENTER để app tự xử lý
 *   (không commit newline vào ô một dòng).
 * Logic tách riêng, không phụ thuộc View, để test bằng port Python
 * (tests/enter_suggestion_test.py).
 */
object EnterAction {

    enum class Kind { ACTION, NEWLINE, KEY_ENTER }

    data class Decision(val kind: Kind, val actionId: Int, val label: String)

    fun resolve(
        imeOptions: Int,
        inputType: Int,
        actionId: Int = 0,
        actionLabel: CharSequence? = null,
    ): Decision {
        val multiline = isMultiline(inputType)
        val noEnterAction = imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
        if (noEnterAction) {
            return if (multiline) Decision(Kind.NEWLINE, 0, "⏎")
            else Decision(Kind.KEY_ENTER, 0, "⏎")
        }
        // Nhãn tùy chỉnh của app thắng mọi nhãn mặc định.
        if (actionId != 0 && !actionLabel.isNullOrBlank()) {
            return Decision(Kind.ACTION, actionId, actionLabel.toString())
        }
        val masked = imeOptions and EditorInfo.IME_MASK_ACTION
        val label = when (masked) {
            EditorInfo.IME_ACTION_SEARCH -> "🔍"
            EditorInfo.IME_ACTION_SEND -> "➤"
            EditorInfo.IME_ACTION_GO -> "→"
            EditorInfo.IME_ACTION_DONE -> "✓"
            EditorInfo.IME_ACTION_NEXT -> "⇥"
            EditorInfo.IME_ACTION_PREVIOUS -> "⇤"
            else -> null
        }
        if (label != null) return Decision(Kind.ACTION, masked, label)
        return if (multiline) Decision(Kind.NEWLINE, 0, "⏎")
        else Decision(Kind.KEY_ENTER, 0, "⏎")
    }

    fun isMultiline(inputType: Int): Boolean =
        inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0
}
