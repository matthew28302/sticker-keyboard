package com.meowlish.stickerkeyboard.clipboard

import android.content.SharedPreferences
import com.meowlish.stickerkeyboard.KeyboardSettings

/**
 * Lưu lịch sử clipboard trong SharedPreferences của app (cùng file
 * prefs với Settings; allowBackup=false nên không vào Auto Backup /
 * chuyển máy). Logic hết hạn/ghim/trần nằm ở [ClipboardHistory]
 * thuần; file này chỉ đọc/ghi chuỗi đã serialize.
 */
object ClipboardStore {

    fun load(prefs: SharedPreferences, nowMs: Long): ClipboardHistory {
        val history = ClipboardHistory.deserialize(
            prefs.getString(KeyboardSettings.KEY_CLIPBOARD_HISTORY, null),
        )
        // Dọn đoạn hết hạn ngay khi nạp và ghi lại nếu có thay đổi,
        // để đoạn quá 1 giờ không nằm mãi trong prefs.
        if (history.prune(nowMs)) save(prefs, history)
        return history
    }

    fun save(prefs: SharedPreferences, history: ClipboardHistory) {
        prefs.edit()
            .putString(
                KeyboardSettings.KEY_CLIPBOARD_HISTORY,
                history.serialize(),
            )
            .apply()
    }

    fun clear(prefs: SharedPreferences) {
        prefs.edit().remove(KeyboardSettings.KEY_CLIPBOARD_HISTORY).apply()
    }

    fun count(prefs: SharedPreferences, nowMs: Long): Int =
        load(prefs, nowMs).size(nowMs)
}
