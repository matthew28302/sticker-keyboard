package com.meowlish.stickerkeyboard.stickers

/**
 * Chọn định dạng gửi sticker theo app đích (v2.5) — logic thuần,
 * test độc lập được.
 *
 * Bối cảnh lỗi user báo ở v2.4: sticker KLIPY động gửi vào Zalo
 * thành ảnh GIF chữ nhật to hết chiều ngang, nền đen, nhãn GIF.
 * Nguyên nhân: đường cũ ưu tiên GIF động cho Zalo/Messenger. GIF
 * của KLIPY kích thước lớn và trong suốt kiểu 1-bit; Zalo hiển thị
 * ảnh GIF như ảnh thường (to theo pixel, pixel trong suốt bệt đen).
 * Dáng sticker thật cần: nền trong suốt thật (WebP/PNG alpha),
 * kích thước hiển thị nhỏ (cạnh dài <= [STICKER_MAX_PX] như sticker
 * 512 của Telegram/WhatsApp/Messenger), và giữ động khi app đích
 * khai báo nhận định dạng động đó (contentMimeTypes).
 *
 * Thứ tự ưu tiên khi chọn trong các ứng viên đã tải:
 * 1. Động + app nhận được MIME đó (giữ animation, không gửi tĩnh
 *    trong im lặng khi còn đường động).
 * 2. MIME đúng dạng app đích trước kích thước (v2.8, xem MediaMime.animatedMimeRank);
 *    bản cũ xếp mimeRank trước nên WebP động 800 thắng GIF động
 *    tiny 220, Zalo hiện to hết chiều ngang): ứng viên cạnh dài
 *    <=512 thắng ứng viên to hơn BẤT KỂ MIME; không rõ kích thước
 *    (0) xếp sau bản rõ <=512 nhưng trước bản rõ >512.
 * 3. Trong cùng nhóm kích thước: WebP trước PNG trước GIF (alpha
 *    thật, dáng sticker; GIF trong suốt 1-bit dễ bệt đen). Cùng
 *    nhóm <=512 + cùng MIME thì lấy bản lớn hơn (nét hơn, vd 320px
 *    thắng tiny 110px); cùng nhóm >512 thì lấy bản nhỏ hơn.
 * 4. Không ứng viên động nào app nhận: chọn bản tĩnh trong suốt
 *    (WebP/PNG) và báo [Decision.staticFallback] để Service hiện
 *    toast rõ ràng — không hạ tĩnh trong im lặng. Không có cả bản
 *    tĩnh thì trả null, Service fallback clipboard bằng bản động
 *    tốt nhất ([bestAnimatedForClipboard]).
 *
 * Giới hạn thật (không hứa quá): app đích quyết định hiển thị cuối
 * cùng. Zalo không mở sticker native cho bàn phím bên thứ ba nên
 * vẫn là "ảnh" trong khung chat, chỉ khác là nhỏ + trong suốt +
 * động nếu Zalo nhận image/webp qua commitContent; nếu Zalo chỉ
 * nhận GIF thì GIF động vẫn có thể bệt nền đen phía Zalo. Android
 * không có API resize WebP/GIF động (Bitmap chỉ encode tĩnh) nên
 * bản động >512 không thu nhỏ được tại máy — planner ưu tiên bản
 * tiny động <=512 của KLIPY khi có, còn không thì gửi nguyên bản
 * động thay vì giết animation.
 */
object StickerSendPlanner {

    /** Cạnh dài tối đa của dáng sticker (chuẩn 512 của app chat). */
    const val STICKER_MAX_PX = 512

    data class Candidate(
        /** Định danh ứng viên (format key KLIPY hoặc đường file). */
        val id: String,
        val mimeType: String,
        val animated: Boolean,
        /** Kích thước canvas; 0 = không đọc được header. */
        val width: Int = 0,
        val height: Int = 0,
    ) {
        val maxDim: Int get() = maxOf(width, height)
    }

    data class Decision(
        val candidate: Candidate,
        /** true khi phải gửi tĩnh dù có bản động (app không nhận
         *  MIME động nào) — Service phải báo user, không im lặng. */
        val staticFallback: Boolean,
    )

    /** MIME ứng viên có được app đích khai báo nhận không. */
    fun isSupported(
        supported: Array<String>?,
        candidate: Candidate,
        targetPackage: String,
    ): Boolean {
        if (supported == null) return false
        // WhatsApp nhận WebP qua nhãn wasticker, không quảng cáo
        // image/webp thường.
        val offered = if (candidate.mimeType == "image/webp" &&
            MediaMime.isWhatsApp(targetPackage)
        ) {
            listOf(MediaMime.WHATSAPP_STICKER, "image/webp")
        } else {
            listOf(candidate.mimeType)
        }
        return MediaMime.choose(supported, offered) != null
    }

    fun choose(
        targetPackage: String,
        supported: Array<String>?,
        candidates: List<Candidate>,
    ): Decision? {
        if (candidates.isEmpty()) return null
        val supportedCandidates = candidates.filter {
            !it.mimeType.startsWith("video/") &&
                isSupported(supported, it, targetPackage)
        }
        val animated = supportedCandidates.filter { it.animated }
        if (animated.isNotEmpty()) {
            return Decision(best(animated, targetPackage), staticFallback = false)
        }
        val statics = supportedCandidates.filter { !it.animated }
        if (statics.isNotEmpty()) {
            return Decision(
                best(statics, targetPackage),
                staticFallback = candidates.any { it.animated },
            )
        }
        return null
    }

    /** Bản động tốt nhất để fallback clipboard khi app không nhận. */
    fun bestAnimatedForClipboard(
        candidates: List<Candidate>,
    ): Candidate? = candidates.filter { it.animated }
        .takeIf { it.isNotEmpty() }?.let { best(it) }

    /** Ứng viên này đã đủ tốt để khỏi tải thêm format khác chưa:
     *  động + MIME đúng dạng app đích + dáng sticker <=512. */
    fun isIdeal(candidate: Candidate, targetPackage: String = ""): Boolean =
        candidate.animated &&
            MediaMime.animatedMimeRank(candidate.mimeType, targetPackage) == 0 &&
            candidate.maxDim in 1..STICKER_MAX_PX

    private fun mimeRank(mimeType: String, targetPackage: String): Int =
        MediaMime.animatedMimeRank(mimeType, targetPackage)

    private fun sizeRank(candidate: Candidate): Int = when {
        candidate.maxDim in 1..STICKER_MAX_PX -> 0
        candidate.maxDim == 0 -> 1
        else -> 2
    }

    private fun best(
        candidates: List<Candidate>,
        targetPackage: String = "",
    ): Candidate =
        candidates.sortedWith(
            // MIME đúng dạng app đích TRƯỚC kích thước (v2.8): GIF
            // tiny không thắng WebP động ở Telegram/Zalo nữa (GIF
            // thành animation/video/ảnh chữ nhật — lỗi user báo),
            // WebP động không thắng GIF ở Messenger (dễ hiện tĩnh).
            // Trong cùng MIME: dáng <=512 trước, nét hơn trong nhóm.
            compareBy<Candidate> { mimeRank(it.mimeType, targetPackage) }
                .thenBy { sizeRank(it) }
                .thenBy {
                    if (sizeRank(it) == 0) -it.maxDim else it.maxDim
                },
        ).first()
}
