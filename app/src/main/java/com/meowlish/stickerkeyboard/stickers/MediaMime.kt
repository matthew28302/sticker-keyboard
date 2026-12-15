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
 * - Sticker ĐỘNG (v2.4): gửi file gốc động với MIME đúng, tuyệt đối
 *   không transcode/vuông hóa thành tĩnh (PNG-first cho Zalo và vuông
 *   512 cho Messenger đều giết animation — lỗi user báo ở v2.3).
 *   Xem [candidatesForAnimated] và [klipyFormatOrder].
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

    fun isZalo(packageName: String): Boolean =
        packageName == "com.zing.zalo"

    fun isTelegram(packageName: String): Boolean =
        packageName == "org.telegram.messenger" ||
            packageName == "org.telegram.messenger.web" ||
            packageName.startsWith("org.telegram.messenger.") ||
            packageName == "org.thunderdog.challegram"

    /**
     * Thứ tự MIME ứng viên để thử khi gửi (thử theo thứ tự, MIME nào
     * app nhận thì dùng, tất cả đều thất bại thì fallback clipboard).
     *
     * Zalo: thử PNG trước WebP. Zalo nhận ảnh từ bàn phím rồi hiển thị
     * như ảnh thường; WebP trong suốt qua đường xử lý ảnh của Zalo dễ
     * bị bệt nền đen, PNG giữ alpha tốt hơn. (Zalo không mở sticker
     * native cho bàn phím bên thứ ba nên vẫn là ảnh, chỉ đỡ nền đen.)
     */
    fun candidatesFor(sendMime: String, targetPackage: String): List<String> {
        return when (sendMime) {
            "image/gif" -> listOf("image/gif")
            "image/webp" -> when {
                isWhatsApp(targetPackage) ->
                    listOf(WHATSAPP_STICKER, "image/webp", "image/png")
                isZalo(targetPackage) ->
                    listOf("image/png", "image/webp")
                else ->
                    listOf("image/webp", "image/png")
            }
            else -> listOf(sendMime)
        }
    }

    /**
     * MIME ứng viên cho sticker ĐỘNG: chỉ file gốc động, không bao giờ
     * PNG/vuông hóa (transcode là mất animation). WhatsApp nhận WebP
     * động dạng wasticker (cùng file, khác nhãn MIME) trước.
     * App không nhận MIME động nào trong danh sách thì Service fallback
     * clipboard bằng chính file động gốc, không im lặng gửi bản tĩnh.
     */
    fun candidatesForAnimated(sendMime: String, targetPackage: String): List<String> {
        return when (sendMime) {
            "image/gif" -> listOf("image/gif")
            "image/webp" -> if (isWhatsApp(targetPackage)) {
                listOf(WHATSAPP_STICKER, "image/webp")
            } else {
                listOf("image/webp")
            }
            else -> listOf(sendMime)
        }
    }

    /**
     * Thứ tự format KLIPY cần tải/kiểm tra động cho từng app đích
     * (v2.4): Telegram/WhatsApp ưu tiên WebP động dạng sticker, chỉ có
     * GIF động thì gửi GIF; Zalo/Messenger/app khác ưu tiên GIF động
     * (app chat hiển thị GIF động ổn định qua commitContent), WebP động
     * là lựa chọn thứ hai. Format đầu tiên kiểm tra thấy động thật
     * (AnimatedImage đọc header/frame) sẽ được gửi nguyên gốc; không
     * format nào động thì gửi bản tĩnh trong suốt như cũ.
     */
    fun klipyFormatOrder(targetPackage: String): List<String> {
        return if (isTelegram(targetPackage) || isWhatsApp(targetPackage)) {
            listOf("image/webp", "image/gif")
        } else {
            listOf("image/gif", "image/webp")
        }
    }

    /**
     * Chọn MIME trong danh sách app chấp nhận: khớp chính xác trước
     * (theo thứ tự ứng viên), wildcard sau — gồm wildcard mọi loại
     * (sao gạch chéo sao; app nhận mọi loại, thiếu nó thì sticker
     * động rơi xuống clipboard, vòng sửa 2) và wildcard theo type
     * (type hoặc image, rồi gạch chéo sao). Thứ tự ưu tiên ứng
     * viên không đổi. Viết bằng chữ vì chuỗi wildcard thật chứa
     * dấu đóng/mở block comment, để nguyên trong KDoc là vỡ biên
     * dịch (vòng sửa 3).
     */
    fun choose(accepted: Array<String>?, offered: List<String>): String? {
        if (accepted == null) return null
        for (mime in offered) {
            if (accepted.any { it == mime }) return mime
        }
        for (mime in offered) {
            val type = mime.substringBefore("/")
            if (accepted.any { it == "*/*" || it == "$type/*" || it == "image/*" }) {
                return mime
            }
        }
        return null
    }
}
