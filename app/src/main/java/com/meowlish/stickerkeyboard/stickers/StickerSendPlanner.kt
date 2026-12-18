package com.meowlish.stickerkeyboard.stickers

/**
 * Chọn định dạng gửi sticker theo app đích (v2.5, sửa audit cuối
 * v2.9) — logic thuần, test độc lập được.
 *
 * Bối cảnh lỗi user báo ở v2.4: sticker KLIPY động gửi vào Zalo
 * thành ảnh GIF chữ nhật to hết chiều ngang, nền đen, nhãn GIF.
 * Audit cuối v2.9 đo planner cũ xếp MIME trước kích thước nên
 * WebP động 800 thắng tinygif 220 ở Zalo, GIF 1024 một mình gửi
 * nguyên, Messenger GIF 800 thắng tinywebp 220 — to đùng chiếm
 * chỗ tin nhắn, trái tiêu chí "GIF gửi Zalo nhỏ như sticker".
 *
 * Thứ tự ưu tiên khi chọn trong các ứng viên đã tải:
 * 1. Động + app nhận được MIME đó (giữ animation, không gửi tĩnh
 *    trong im lặng khi còn đường động).
 * 2. Bản động DÙNG ĐƯỢC trước bản động phải hạ tĩnh: trong trần
 *    theo MIME, hoặc GIF quá khổ (thu về 240 giữ động được).
 *    WebP/APNG >512 không encode lại được nên xếp sau, kể cả
 *    WhatsApp (GIF 220 thắng WebP 800).
 * 3. MIME đúng dạng app đích (MediaMime.animatedMimeRank) trong
 *    nhóm động dùng được: GIF hạng 0 mọi app trừ WhatsApp
 *    (WebP động vào Telegram/Messenger chỉ một khung, R2: GIF
 *    800 chờ thu 240 thắng WebP 512), WhatsApp WebP hạng 0.
 * 4. Trần cứng kích thước + trần mềm dung lượng trong cùng
 *    hạng MIME (bản tĩnh giữ nguyên thứ tự trần trước MIME).
 * 5. Độ nét trong cùng nhóm: Zalo ưu tiên bản <= [ZALO_PREFERRED_PX]
 *    (384, gần tiny ~220 của KLIPY) — trong nhóm <=384 lấy bản
 *    lớn hơn, bản 385-512 xếp sau mọi bản <=384 cùng MIME; app
 *    khác lấy bản lớn hơn trong <=512 (sticker native 512).
 *    Nhóm >512 lấy bản nhỏ hơn (đỡ nặng khi phải re-encode).
 * 6. Không ứng viên động nào app nhận: chọn bản tĩnh trong suốt
 *    (WebP/PNG) và báo [Decision.staticFallback] để Service hiện
 *    toast rõ ràng — không hạ tĩnh trong im lặng. Không có cả bản
 *    tĩnh thì trả null, Service fallback clipboard bằng bản động
 *    tốt nhất ([bestAnimatedForClipboard], cũng theo trần trên).
 *
 * GIF động >240 (hoặc không rõ kích thước): Decision gắn
 * [Decision.needsResize] — Service re-encode GIF về cạnh dài
 * <=[GIF_MAX_PX] giữ động + alpha (AnimatedGifResizer); WebP động/
 * APNG >512 không encode được thì hạ tĩnh PNG <=512 kèm toast,
 * tuyệt đối không gửi nguyên bản to.
 *
 * Giới hạn thật (không hứa quá): app đích quyết định hiển thị cuối
 * cùng. Zalo không mở sticker native cho bàn phím bên thứ ba nên
 * vẫn là "ảnh" trong khung chat, chỉ khác là nhỏ + trong suốt +
 * động nếu Zalo nhận image/webp qua commitContent; bản nhỏ là GIF
 * thì trong suốt 1-bit vẫn có thể bệt nền phía Zalo.
 */
object StickerSendPlanner {

    /** Cạnh dài tối đa của dáng sticker (chuẩn 512 của app chat). */
    const val STICKER_MAX_PX = 512

    /**
     * Cạnh dài tối đa của GIF động gửi đi (v3.4): app chat xếp GIF
     * vào animation/ảnh media, bong bóng phóng theo pixel nên GIF
     * 512 chiếm gần hết màn hình + bệt alpha trắng/đen (lỗi user
     * báo Telegram PC/điện thoại). 240px cho bong bóng tương đương
     * sticker tĩnh/sticker Telegram gốc; WebP động vẫn trần 512 vì
     * được xếp loại sticker nhỏ gọn trong suốt.
     */
    const val GIF_MAX_PX = 240

    /** Zalo hiện ảnh theo pixel: ưu tiên bản <=384/tiny ~220. */
    const val ZALO_PREFERRED_PX = 384

    /** Trần mềm dung lượng bản động gửi đi (~1 MB). */
    const val SOFT_MAX_BYTES = 1_000_000L

    data class Candidate(
        /** Định danh ứng viên (format key KLIPY hoặc đường file). */
        val id: String,
        val mimeType: String,
        val animated: Boolean,
        /** Kích thước canvas; 0 = không đọc được header. */
        val width: Int = 0,
        val height: Int = 0,
        /** Dung lượng file thật; 0 = chưa rõ. */
        val sizeBytes: Long = 0,
    ) {
        val maxDim: Int get() = maxOf(width, height)
    }

    data class Decision(
        val candidate: Candidate,
        /** true khi phải gửi tĩnh dù có bản động (app không nhận
         *  MIME động nào) — Service phải báo user, không im lặng. */
        val staticFallback: Boolean,
        /** true khi bản động chọn được vượt trần 512 (hoặc không
         *  rõ kích thước): Service phải re-encode/hạ tĩnh trước
         *  khi gửi, không gửi nguyên. */
        val needsResize: Boolean = false,
    )

    /** Cạnh vuông đích khi hạ tĩnh bản động quá khổ. */
    fun targetSidePx(targetPackage: String): Int =
        if (MediaMime.isZalo(targetPackage)) {
            ZALO_PREFERRED_PX
        } else {
            STICKER_MAX_PX
        }

    /** Trần cạnh dài của bản động theo MIME (GIF 240, còn lại 512). */
    fun animatedMaxPx(mimeType: String): Int =
        if (mimeType == "image/gif") GIF_MAX_PX else STICKER_MAX_PX

    /** Bản động này có cần thu nhỏ trước khi gửi không. */
    fun needsAnimatedResize(candidate: Candidate): Boolean =
        candidate.animated &&
            candidate.maxDim !in 1..animatedMaxPx(candidate.mimeType)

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
            val chosen = best(animated, targetPackage)
            return Decision(
                chosen,
                staticFallback = false,
                needsResize = needsAnimatedResize(chosen),
            )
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

    /** Bản động tốt nhất để fallback clipboard khi app không nhận
     *  (cũng theo trần cứng: bản nhỏ khác MIME thắng bản >512). */
    fun bestAnimatedForClipboard(
        candidates: List<Candidate>,
        targetPackage: String = "",
    ): Candidate? = candidates.filter { it.animated }
        .takeIf { it.isNotEmpty() }?.let { best(it, targetPackage) }

    /** Ứng viên này đã đủ tốt để khỏi tải thêm format khác chưa:
     *  động + MIME đúng dạng app đích + dáng đích (Zalo <=384,
     *  app khác <=512) + trong trần mềm byte. WebP 512 ở Zalo
     *  chưa lý tưởng: còn phải tải tinywebp ~220 (audit v2.9). */
    fun isIdeal(candidate: Candidate, targetPackage: String = ""): Boolean =
        candidate.animated &&
            MediaMime.animatedMimeRank(candidate.mimeType, targetPackage) == 0 &&
            candidate.maxDim in 1..animatedMaxPx(candidate.mimeType) &&
            candidate.sizeBytes <= SOFT_MAX_BYTES

    private fun mimeRank(mimeType: String, targetPackage: String): Int =
        MediaMime.animatedMimeRank(mimeType, targetPackage)

    /** Nhóm trần cứng: <=512 trước, không rõ cỡ, rồi >512. */
    private fun sizeRank(candidate: Candidate): Int = when {
        candidate.maxDim in 1..STICKER_MAX_PX -> 0
        candidate.maxDim == 0 -> 1
        else -> 2
    }

    /** Nhóm trần mềm byte: <=1 MB (hoặc chưa rõ) trước bản nặng. */
    private fun byteRank(candidate: Candidate): Int =
        if (candidate.sizeBytes <= SOFT_MAX_BYTES) 0 else 1

    /**
     * Khóa độ nét (nhỏ hơn = tốt hơn) trong cùng nhóm/MIME:
     * Zalo: bản <=384 xếp theo lớn dần (384 nét nhất trong nhóm
     * ưu tiên), bản 385-512 xếp sau; app khác: lớn hơn nét hơn
     * trong <=512. Nhóm >512/không rõ: nhỏ hơn tốt hơn.
     */
    private fun sharpnessRank(
        candidate: Candidate,
        targetPackage: String,
    ): Int {
        val dim = candidate.maxDim
        if (sizeRank(candidate) != 0) return dim
        return if (MediaMime.isZalo(targetPackage)) {
            if (dim <= ZALO_PREFERRED_PX) {
                -dim
            } else {
                dim
            }
        } else {
            -dim
        }
    }

    /**
     * Bản động phải hạ tĩnh mới gửi được (WebP/APNG quá trần,
     * không encode lại được) xếp sau bản động dùng được; GIF
     * quá khổ thu về 240 giữ động nên vẫn dùng được (R2).
     */
    private fun unusableAnimatedRank(candidate: Candidate): Int =
        if (candidate.animated && needsAnimatedResize(candidate) &&
            candidate.mimeType != "image/gif"
        ) {
            1
        } else {
            0
        }

    private fun best(
        candidates: List<Candidate>,
        targetPackage: String = "",
    ): Candidate =
        candidates.sortedWith(
            // Động dùng được: animatedMimeRank TRƯỚC trần kích
            // thước (R2: GIF 800 chờ thu 240 thắng WebP 512 một
            // khung ở Telegram/Messenger). Bản tĩnh không xét
            // hạng MIME ở khóa này nên giữ trần 512 trước MIME
            // như audit v2.9.
            compareBy<Candidate> { unusableAnimatedRank(it) }
                .thenBy {
                    if (it.animated) {
                        mimeRank(it.mimeType, targetPackage)
                    } else {
                        0
                    }
                }
                .thenBy { sizeRank(it) }
                .thenBy { byteRank(it) }
                .thenBy { mimeRank(it.mimeType, targetPackage) }
                .thenBy { sharpnessRank(it, targetPackage) }
                .thenBy { it.sizeBytes },
        ).first()
}
