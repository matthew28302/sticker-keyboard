package com.meowlish.stickerkeyboard.stickers

/**
 * Logic chọn MIME khi gửi sticker — theo wmkeyboard
 * (core/content/.../core/media/MediaMime.kt, MIT).
 *
 * Quy tắc đã xác minh:
 * - WhatsApp quảng cáo MIME riêng "image/webp.wasticker" chứ KHÔNG
 *   quảng cáo "image/webp" thường — chỉ gửi webp thường thì WhatsApp
 *   từ chối thẳng. Phải thử wasticker trước.
 * - Messenger (com.facebook.orca / com.facebook.mlite) bắt sticker
 *   phải vuông 512×512 — nhận diện bằng package name, không dựa vào
 *   MIME (vì Messenger quảng cáo webp thường, không lộ yêu cầu vuông).
 * - WebP động gửi dạng GIF (Messenger/Telegram chỉ hiện 1 frame của
 *   WebP động).
 * - Khớp tên chính xác thắng khớp wildcard khi chọn MIME.
 */
object MediaMime {

    /** MIME sticker riêng của WhatsApp. */
    const val WHATSAPP_STICKER = "image/webp.wasticker"

    private val MESSENGER_PACKAGES = setOf(
        "com.facebook.orca",
        "com.facebook.mlite",
    )

    fun isMessenger(packageName: String): Boolean =
        packageName in MESSENGER_PACKAGES

    fun isWhatsApp(packageName: String): Boolean =
        packageName == "com.whatsapp" || packageName == "com.whatsapp.w4b"

    /**
     * Thứ tự MIME ứng viên để thử khi gửi (thử theo thứ tự, MIME nào
     * app nhận thì dùng, tất cả đều thất bại thì fallback clipboard).
     */
    fun candidatesFor(sendMime: String, targetPackage: String): List<String> {
        return when (sendMime) {
            "image/gif" -> listOf("image/gif")
            "image/webp" -> if (isWhatsApp(targetPackage)) {
                listOf(WHATSAPP_STICKER, "image/webp", "image/png")
            } else {
                listOf("image/webp", "image/png")
            }
            else -> listOf(sendMime)
        }
    }

    /** Chọn MIME trong danh sách app chấp nhận: khớp chính xác trước, wildcard sau. */
    fun choose(accepted: Array<String>?, offered: List<String>): String? {
        if (accepted == null) return null
        for (mime in offered) {
            if (accepted.any { it == mime }) return mime
        }
        for (mime in offered) {
            val type = mime.substringBefore("/")
            if (accepted.any { it == "$type/*" || it == "image/*" }) return mime
        }
        return null
    }
}
