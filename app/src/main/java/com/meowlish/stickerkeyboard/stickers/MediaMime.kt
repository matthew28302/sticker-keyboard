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
 * - Sticker ĐỘNG (v2.4, chọn format lại ở v2.5): gửi file gốc động
 *   với MIME đúng, tuyệt đối không transcode/vuông hóa thành tĩnh
 *   (PNG-first cho Zalo và vuông 512 cho Messenger đều giết
 *   animation). Ưu tiên WebP động trong suốt dáng nhỏ thay GIF to
 *   nền đen ở Zalo. Xem [candidatesForAnimated],
 *   [klipyFormatKeysOrder] và StickerSendPlanner.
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
    /**
     * Hạng MIME động theo app đích (v3.4 sửa nhận định v2.8):
     * chỉ WhatsApp phát WebP động dạng sticker thật (wasticker).
     * Telegram/Messenger nhận file WebP động nhưng chỉ hiện một
     * khung tĩnh, nên giữ chuyển động phải gửi GIF — và GIF phải
     * thu cạnh dài <=240 (StickerSendPlanner.GIF_MAX_PX) để bong
     * bóng animation nhỏ như sticker, alpha giữ trong file. Zalo
     * không mở sticker native cho bàn phím bên thứ ba, GIF nhỏ
     * trong suốt là đường giữ động chắc chắn nhất. Không bao giờ
     * dùng video/….
     */
    fun animatedMimeRank(mimeType: String, targetPackage: String): Int =
        when {
            mimeType.startsWith("video/") -> 99
            isWhatsApp(targetPackage) -> when (mimeType) {
                "image/webp" -> 0
                "image/gif" -> 1
                "image/png" -> 2
                else -> 3
            }
            else -> when (mimeType) {
                "image/gif" -> 0
                "image/webp" -> 1
                "image/png" -> 2
                else -> 3
            }
        }

    fun candidatesForAnimated(sendMime: String, targetPackage: String): List<String> {
        // Tuyệt đối không gửi video/…: sticker động gửi dạng video
        // là đúng lỗi user báo; app chỉ nhận video thì fallback
        // clipboard bằng file động + toast, không commit video.
        if (sendMime.startsWith("video/")) return emptyList()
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
     * Thứ tự MIME format KLIPY cần tải/kiểm tra động cho từng app
     * đích. v2.5 đảo ưu tiên cho Zalo/Messenger/app khác: WebP động
     * trong suốt TRƯỚC GIF — GIF KLIPY to và trong suốt 1-bit nên
     * Zalo hiển thị thành ảnh chữ nhật to hết chiều ngang, nền đen
     * (lỗi user báo ở v2.4). WebP giữ alpha thật và dáng sticker
     * nhỏ. Chọn cuối cùng theo contentMimeTypes + kích thước thật
     * do StickerSendPlanner quyết, thứ tự này chỉ là thứ tự tải.
     */
    fun klipyFormatOrder(targetPackage: String): List<String> =
        if (isWhatsApp(targetPackage)) {
            listOf("image/webp", "image/gif")
        } else {
            listOf("image/gif", "image/webp")
        }

    /**
     * Thứ tự format key KLIPY cần tải (v3.4): bản TINY (~220px,
     * dưới trần GIF 240) TRƯỚC. WhatsApp tinywebp trước vì phát
     * WebP động dạng sticker; mọi app khác tinygif trước vì WebP
     * động vào Telegram/Messenger chỉ hiện một khung tĩnh, còn
     * tinygif giữ chuyển động + alpha + bong bóng nhỏ. Bản thường
     * chỉ dự phòng khi thiếu tiny (GIF thường sẽ được thu 240 ở
     * đường gửi, WebP thường >512 hạ tĩnh kèm toast).
     */
    fun klipyFormatKeysOrder(targetPackage: String): List<String> {
        return if (isWhatsApp(targetPackage)) {
            listOf("tinywebp", "tinygif", "webp", "gif")
        } else {
            listOf("tinygif", "tinywebp", "gif", "webp")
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
