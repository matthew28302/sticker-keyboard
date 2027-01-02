package com.meowlish.stickerkeyboard

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.util.Log
import android.view.WindowManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.BitmapFactory
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.media.AudioManager
import android.provider.Settings as AndroidSettings
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.net.Uri
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.widget.PopupWindow
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.graphics.drawable.Drawable
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ScrollView
import android.widget.Switch
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.meowlish.stickerkeyboard.stickers.PinnedStickerGroups
import com.meowlish.stickerkeyboard.stickers.RecentStickers
import com.meowlish.stickerkeyboard.stickers.StickerPackCatalog
import com.meowlish.stickerkeyboard.stickers.StickerDedupe
import com.meowlish.stickerkeyboard.stickers.StickerGroups
import com.meowlish.stickerkeyboard.stickers.StickerAdapter
import com.meowlish.stickerkeyboard.stickers.StickerStore
import com.meowlish.stickerkeyboard.stickers.AnimatedGifResizer
import com.meowlish.stickerkeyboard.stickers.AnimatedToGif
import com.meowlish.stickerkeyboard.stickers.AnimatedImage
import com.meowlish.stickerkeyboard.stickers.KlipyClient
import com.meowlish.stickerkeyboard.stickers.MediaMime
import com.meowlish.stickerkeyboard.clipboard.ClipboardAdapter
import com.meowlish.stickerkeyboard.clipboard.ClipboardHistory
import com.meowlish.stickerkeyboard.clipboard.ClipboardImageHistory
import com.meowlish.stickerkeyboard.clipboard.ClipboardSyncState
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.meowlish.stickerkeyboard.stickers.StickerAlphaRepair
import com.meowlish.stickerkeyboard.stickers.StickerSendPlanner
import com.meowlish.stickerkeyboard.telex.TelexEngine
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Icon chip fitCenter trong hop vuong co dinh (v6.3 vong 2):
 * bounds luon boxPx x boxPx de chip khong nhay rong khi icon
 * tai xong, nhung anh con ve theo ti le goc can giua trong
 * hop, khong keo meo vuong nhu setBounds thang len drawable
 * khong vuong. Callback chuyen tiep de GIF dong van dong.
 */
private class FitCenterDrawable(
    private val child: Drawable,
    private val boxPx: Int,
) : Drawable(), Drawable.Callback {

    init {
        child.callback = this
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0) return
        val iw = child.intrinsicWidth.takeIf { it > 0 }
            ?: b.width()
        val ih = child.intrinsicHeight.takeIf { it > 0 }
            ?: b.height()
        val scale = min(
            b.width().toFloat() / iw,
            b.height().toFloat() / ih,
        )
        val w = (iw * scale).roundToInt().coerceAtLeast(1)
        val h = (ih * scale).roundToInt().coerceAtLeast(1)
        val left = b.left + (b.width() - w) / 2
        val top = b.top + (b.height() - h) / 2
        child.setBounds(left, top, left + w, top + h)
        child.draw(canvas)
    }

    override fun setAlpha(alpha: Int) {
        child.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        child.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getIntrinsicWidth(): Int = boxPx

    override fun getIntrinsicHeight(): Int = boxPx

    override fun setVisible(
        visible: Boolean,
        restart: Boolean,
    ): Boolean {
        val changed = super.setVisible(visible, restart)
        child.setVisible(visible, restart)
        return changed
    }

    override fun isStateful(): Boolean = child.isStateful

    override fun setState(stateSet: IntArray): Boolean =
        child.setState(stateSet)

    override fun invalidateDrawable(who: Drawable) {
        invalidateSelf()
    }

    override fun scheduleDrawable(
        who: Drawable,
        what: Runnable,
        `when`: Long,
    ) {
        scheduleSelf(what, `when`)
    }

    override fun unscheduleDrawable(
        who: Drawable,
        what: Runnable,
    ) {
        unscheduleSelf(what)
    }
}

/**
 * Bàn phím IME v2.0: gõ Telex chuẩn (UniKey/Laban) + panel sticker.
 *
 * Nền logic làm lại theo nghiên cứu Gboard/Laban Key/wmkeyboard/
 * FlorisBoard (xem báo cáo nghiên cứu 13/12/2026):
 * - Telex: TelexEngine.compose() lo bấm đúp hủy dấu, thay dấu, w→ư,
 *   tự ngừng khi không phải tiếng Việt; Service chỉ append phím.
 * - Chế độ input view là 1 enum ImeMode (TEXT/MEDIA/SEARCH), reset về
 *   TEXT khi đổi field/ẩn bàn phím (theo FlorisBoard).
 * - Gửi sticker: thử MIME theo thứ tự (WhatsApp wasticker trước),
 *   Messenger vuông hóa 512 cho sticker tĩnh; sticker ĐỘNG gửi file
 *   gốc động (GIF/WebP động, không transcode/vuông hóa), cuối cùng
 *   fallback clipboard bằng chính file gốc (theo wmkeyboard).
 * - Tìm sticker/GIF: KLIPY API v2 (Tenor API công khai đã chết
 *   30/06/2026).
 * Mượt (v2.5, ưu tiên số một): phím chữ commit ngay khi chạm xuống
 * (ACTION_DOWN như Gboard/FlorisBoard, không chờ thả ngón); đường
 * mỗi phím không I/O, không đọc SharedPreferences, không dựng lại
 * view/drawable, không Normalizer/Regex cho từng ứng viên gợi ý,
 * không PopupWindow cho preview phím (vẽ overlay trong cùng cửa sổ
 * IME), không truy vấn Settings.System/getSystemService theo phím.
 * Settings snapshot + palette + từ đã học + gợi ý đều cache và chỉ
 * áp dụng lại khi thật sự đổi. View bàn phím dựng 1 lần; lưới
 * sticker/clipboard dùng RecyclerView + DiffUtil + thumbnail đúng
 * cỡ. Clipboard lịch sử kiểu Gboard (ghim, hết hạn 1 giờ, không lưu
 * nội dung nhạy cảm) mở bằng phím 📋.
 *
 * Gửi sticker: kiểm tra app đang mở có hỗ trợ nhận ảnh từ bàn phím không
 * (EditorInfo.contentMimeTypes). Telegram nhận như sticker; Zalo/Messenger
 * nhận như ảnh (do app nhận quyết định, bàn phím chỉ gửi đúng định dạng
 * nhất: WebP vuông 512, nền trong suốt). Không hỗ trợ thì báo + cho bấm
 * giữ để chia sẻ.
 */
class StickerKeyboardService : InputMethodService() {

    private val mainHandler = Handler(Looper.getMainLooper())

    // --- Trạng thái gõ ---
    private val composing = StringBuilder()
    // v7.0: tang editor xac dinh delete+commit, thay composing
    // span + probe/rewrite/guard tren duong go chinh. composing
    // van la raw token; detEditor giu display da gui + con tro
    // ky vong + hang doi echo. Xem DeterministicEditor.kt.
    private val detEditor = DeterministicEditor().apply {
        // Dong ho that ghi moc gui batch (chan doan echo).
        nowMsProvider = { System.currentTimeMillis() }
    }

    /** Ket qua hau kiem mot op sau khi thuc thi. */
    private enum class VerifyOutcome {
        DONE,
        READBACK_NULL,
        ABANDONED,

        /**
         * Vong 5: lenh false/throw + anh chup chung minh
         * repair nhung readback+extracted co the cung stale
         * (false-after-do): hoan repair sang op sau doc lai
         * qua pendingVerifies, khong repair ngay nhan doi.
         * Lenh true + extracted tuoi xac nhan thi repair
         * ngay, khong vao day.
         */
        DEFERRED,

        /** Da repair 1 lan trong luot nay ma doc lai van
         *  verdict repair (stale sau repair hoac repair
         *  that bai): carry pending, khong repair lai
         *  ngay nhan doi. */
        DEFERRED_AFTER_REPAIR,
    }

    /** So lan repair toi da moi vong hau kiem (vong 5). */
    private val maxRepairAttempts = 3

    /**
     * Hau kiem hoan: readback null, hoac lenh false/throw
     * ma anh chup chung minh repair (co the stale ca hai
     * duong doc), hoac lenh true ma extracted khong xac
     * nhan duoc. Chay lai truoc op tiep theo voi con tro
     * ky vong + batch cua op cu, van null thi bo token
     * truoc khi op moi xoa nham tren display gia dinh sai.
     * Diverged (Enter ACTION/KEY_ENTER truoc action,
     * mismatch-reset/range/clear that, doi o, nhay con tro)
     * huy pending: repair sau clear hoi chu sang tin moi
     * (ca thay vi a). Chua diverged thi repair o op sau
     * la hop le va duoc giu.
     */
    private data class PendingVerify(
        val op: DeterministicEditor.Op,
        val commandFailed: Boolean,
        val expectedCursor: Int,
        val batchId: Int,
        // v7.13 vong 3: van ban intended da go SAU op nay
        // (space/Enter/tu ke tiep) trong khi pending chua
        // giai quyet. Snapshot chua dung suffix co dau
        // phan cach (space/newline/dau cau) la bang chung
        // fresh: snapshot stale truoc op khong the chua
        // suffix go sau op. Repair giu nguyen suffix.
        // suffixKnown=false khi op sau khong suy duoc net
        // effect (thay vung chon/xoa vao token pending):
        // khong repair mu, giu pending toi cap roi bo.
        var suffix: String = "",
        var suffixKnown: Boolean = true,
        var deferrals: Int = 0,
        var repairAttempts: Int = 0,
        var settleAttempts: Int = 0,
        var lastRepairVerdict: String = "",
    )

    private val pendingVerifies = mutableListOf<PendingVerify>()
    private var retryingPendingVerify = false

    // v7.13 vong 3 settle khong cho phim moi: pending
    // con lai sau mot luot op thi hen Handler debounce
    // 180ms sau phim cuoi, retry khi user dung go (chu
    // sai transient laji/nafy khong nam nguyen). Vong 4:
    // settle chi la lich retry, KHONG phai bang chung
    // tuoi: verdict novel repair o settle1, verdict mo
    // ho NOT_DONE chi repair khi suffix proof, stale keo
    // dai vo han thi giu pending toi cap (64 settle)
    // roi bo khong repair mu. Tradeoff: loi that mo ho
    // dung yen co the khong sua duoc; gui nut app thi
    // clear diverged huy pending, khong hoi chu vao
    // tin moi (Enter thi settle truoc khi gui, xem
    // settlePendingBeforeSend).
    private val pendingSettleRunnable = Runnable {
        settlePendingVerifies()
    }
    // v7.1: MOT hang doi phim FIFO duy nhat. Phim xu ly ngay
    // theo thu tu xuong, drain dong bo tren main thread; chi
    // khi callback tai nhap (echo/long-press goi nguoc vao
    // giua luc dang xu ly mot phim) phim ke moi nam cho trong
    // hang doi roi chay dung thu tu. Khong ambiguous buffer,
    // khong timeout phat lai, khong giu phim user cho echo.
    // App gui+xoa sach (clear mismatch) huy moi phim con cho
    // trong hang doi de khong type vao tin moi.
    private val keyActionQueue = ArrayDeque<() -> Unit>()
    private var drainingKeyQueue = false

    private fun <T> runKeyAction(
        default: T,
        action: () -> T,
    ): T {
        var result = default
        keyActionQueue.addLast { result = action() }
        drainKeyQueue()
        return result
    }

    private fun drainKeyQueue() {
        if (drainingKeyQueue) return
        drainingKeyQueue = true
        try {
            while (keyActionQueue.isNotEmpty()) {
                // Exception mot phim khong de lai phim cu
                // trong hang doi chay sau phim moi (residual
                // v7.1 vong 2): bo action loi, drain tiep
                // dung thu tu cac phim con lai.
                try {
                    keyActionQueue.removeFirst()()
                } catch (e: Exception) {
                    Log.w(
                        "MeowlishKeyboard",
                        "key action failed, queue continues",
                        e,
                    )
                }
            }
        } finally {
            drainingKeyQueue = false
        }
    }

    private fun cancelPendingKeyActions() {
        keyActionQueue.clear()
    }

    /** Huy pending hau kiem khi diverged (vong 5). */
    private fun cancelPendingVerifies() {
        pendingVerifies.clear()
        detEditor.clearDeferredRepair()
        mainHandler.removeCallbacks(pendingSettleRunnable)
    }

    /** Hen settle debounce khi con pending (vong 3). */
    private fun schedulePendingSettle() {
        mainHandler.removeCallbacks(pendingSettleRunnable)
        if (pendingVerifies.isNotEmpty()) {
            mainHandler.postDelayed(
                pendingSettleRunnable, 180L,
            )
        }
    }

    /**
     * Throw an toan vong 5: editor/IPC co the throw o
     * getTextBeforeCursor/batch/performEditorAction/
     * sendDownUpKeyEvents/sendKeyEvent. Throw-sau-khi-da-lam
     * khong gui lai (nhan doi/gui trung), throw-not-do thi
     * hau kiem/pending/op sau quyet dinh; tuyet doi khong
     * de exception pha FIFO/token/batch dang mo.
     */
    private fun safeSendDownUpKeyEvents(keyCode: Int) {
        try {
            sendDownUpKeyEvents(keyCode)
        } catch (e: Exception) {
            Log.w(
                "MeowlishKeyboard",
                "sendDownUpKeyEvents threw, no retry", e,
            )
        }
    }

    private fun safeSendKeyEvent(
        ic: android.view.inputmethod.InputConnection,
        event: android.view.KeyEvent,
    ) {
        try {
            ic.sendKeyEvent(event)
        } catch (e: Exception) {
            Log.w(
                "MeowlishKeyboard",
                "sendKeyEvent threw, no retry", e,
            )
        }
    }

    private fun safeTextBeforeCursor(
        ic: android.view.inputmethod.InputConnection,
        count: Int,
    ): String? = try {
        ic.getTextBeforeCursor(count, 0)?.toString()
    } catch (e: Exception) {
        null
    }

    private fun safeSelectedText(
        ic: android.view.inputmethod.InputConnection,
    ): String? = try {
        ic.getSelectedText(0)?.toString()
    } catch (e: Exception) {
        null
    }

    /** beginBatchEdit throw: chay khong batch, khong mat op. */
    private fun safeBeginBatchEdit(
        ic: android.view.inputmethod.InputConnection,
    ): Boolean = try {
        ic.beginBatchEdit()
    } catch (e: Exception) {
        Log.w(
            "MeowlishKeyboard",
            "beginBatchEdit threw, continuing unbatched", e,
        )
        false
    }

    /** endBatchEdit throw: khong chan hau kiem sau batch. */
    private fun safeEndBatchEdit(
        ic: android.view.inputmethod.InputConnection,
    ) {
        try {
            ic.endBatchEdit()
        } catch (e: Exception) {
            Log.w(
                "MeowlishKeyboard",
                "endBatchEdit threw, continuing", e,
            )
        }
    }
    // Đuôi token dài literal (vòng sửa 4): buffer chạm trần
    // MAX_COMPOSING_RAW thì phần đầu chốt thành chữ thường, phần
    // đuôi còn lại của CÙNG token giữ nguyên văn, không bị Telex
    // ăn dấu (accessibilities...tions không thành ...tión).
    // Cờ tắt ở mọi biên token: space/dấu câu/số thường/Enter/
    // gợi ý/đổi field/ẩn bàn phím (commitComposing/
    // finishComposingKeepText/acceptSuggestion).
    // Khóa literal đặt bởi backspace xóa lùi từ token cấu trúc
    // lạ (toàn bộ buffer là token đó) khác đuôi literal tràn
    // trần/số (buffer chỉ là mảnh đuôi, đầu đã chốt): khóa
    // backspace phải mở lại Telex khi gõ lại/chốt mà buffer đã
    // về âm tiết Việt (lỗi user 19/12: nhawse xóa e còn nhaws
    // vẫn khóa nên gõ lại c ra nhawsc, phải xóa hết từ). Cờ
    // nguồn tự tắt mỗi khi đuôi literal tắt (setter dưới).
    private var composingLiteralTailFromBackspace = false
    private var composingLiteralTail = false
        set(value) {
            field = value
            if (!value) {
                composingLiteralTailFromBackspace = false
                composingCancel.clearBoundary()
            }
        }
    // v5.0: trạng thái nhớ phiên hủy dấu của từ đang gõ.
    // Đúp phím dấu kề nhau là phím chức năng: mơ hồ hiện chữ
    // đơn (affu=afu, offi=ofi), đuôi chứng minh chữ đôi mới
    // hiện đôi một lần (office), không hiện đôi rồi xoá như
    // v4.9. Session nhớ phím hủy + vị trí hiển thị + đã chứng
    // minh chưa để xóa-lui-rồi-gõ-lại đuôi giữ literal chữ
    // đơn (office xóa về of gõ ice = ofice; affuck xóa về af
    // gõ uck = afuck), bấm lại đúng phím hủy ở cuối buffer
    // thì mở khóa hủy dấu lần nữa sạch từng phím. Xóa qua vị
    // trí hủy/chốt token/đổi field thì xóa session. Buffer
    // thô cũng mang cặp đúp nên engine tự hiển thị đúng kể
    // cả khi session mất (restart/undo).
    private class ToneCancelSession {
        // Vòng sửa 2: nhớ NHIỀU phím hủy trong một token
        // (assaffuck hai lần hủy), không chỉ phím cuối.
        // Xóa qua vị trí site nào thì bỏ phiên site đó,
        // phiên trước vẫn khóa literal khi chốt.
        class Entry(
            var key: Char,
            var index: Int,
            var proven: Boolean,
            var commitDouble: Boolean = false,
        )

        class Snapshot(
            val entries: List<Entry>,
            val literalBoundary: Int,
            val literalPrefixCommit: String,
        )

        val entries = mutableListOf<Entry>()
        // v5.1 vòng 4: biên tiền tố hiển thị khóa literal
        // sau xóa (buffer = tiền tố hiển thị + đuôi thô gõ
        // lại) và dạng chốt của tiền tố đó. Tiền tố không
        // bao giờ compose lại (conooffic không nuốt o),
        // đuôi chỉ compose độc lập khi có site segment,
        // chốt tiền tố giữ chữ đôi segment (casy->cassy,
        // trafic->traffic, giafe->giraffe).
        var literalBoundary: Int = -1
        var literalPrefixCommit: String = ""
        val isEmpty: Boolean get() = entries.isEmpty()
        val key: Char
            get() = entries.lastOrNull()?.key ?: '\u0000'
        val index: Int
            get() = entries.lastOrNull()?.index ?: -1
        val proven: Boolean
            get() = entries.lastOrNull()?.proven ?: false
        val commitDouble: Boolean
            get() = entries.lastOrNull()?.commitDouble ?: false

        fun clear() {
            entries.clear()
            literalBoundary = -1
            literalPrefixCommit = ""
        }

        fun clearBoundary() {
            literalBoundary = -1
            literalPrefixCommit = ""
        }

        fun add(key: Char, index: Int) {
            if (entries.none { it.index == index }) {
                entries.add(Entry(key, index, false))
            }
        }

        fun prune(displayLength: Int) {
            entries.removeAll { it.index >= displayLength }
        }

        fun snapshot(): Snapshot = Snapshot(
            entries.map {
                Entry(
                    it.key, it.index, it.proven,
                    it.commitDouble,
                )
            },
            literalBoundary,
            literalPrefixCommit,
        )

        fun restore(snapshot: Snapshot) {
            entries.clear()
            entries.addAll(
                snapshot.entries.map {
                    Entry(
                        it.key, it.index, it.proven,
                        it.commitDouble,
                    )
                },
            )
            literalBoundary = snapshot.literalBoundary
            literalPrefixCommit = snapshot.literalPrefixCommit
        }

        fun replaceAll(
            states: List<TelexEngine.ToneCancelSiteState>,
        ) {
            entries.clear()
            entries.addAll(
                states.map {
                    Entry(
                        it.key, it.index, it.proven,
                        it.commitDouble,
                    )
                },
            )
        }
    }
    private val composingCancel = ToneCancelSession()
    // Vòng 19: xóa ký tự cuối là phím thoát đã hủy
    // (mamaa/dataa/canss/canww/dadd) thì nhớ buffer/
    // phiên trước xóa; gõ lại đúng phím đó khôi phục
    // nguyên trạng như gõ thẳng, phím khác bỏ nhớ.
    private var pendingEscapeKey: Char = '\u0000'
    private var pendingEscapeDisplay: String = ""
    private var pendingEscapeBuffer: String = ""
    private var pendingEscapeLiteralTail: Boolean = false
    private var pendingEscapeFromBackspace: Boolean = false
    private var pendingEscapeSession:
        ToneCancelSession.Snapshot? = null
    private var pendingEscapeJustBackspaced = false

    private fun clearPendingEscape() {
        pendingEscapeKey = '\u0000'
        pendingEscapeDisplay = ""
        pendingEscapeBuffer = ""
        pendingEscapeSession = null
    }

    // Điểm bắt đầu vùng composing trong editor, học từ candidates
    // của onUpdateSelection (-1 = chưa biết). ComposingEchoGuard
    // dùng để phân biệt echo app báo trễ lúc gõ nhanh với nhảy
    // con trỏ thật (v3.1: echo trễ từng chốt tách la|fm, ga|fan).
    // Xóa ở mọi biên token cùng composingLiteralTail.
    private var composingRegionStart = -1
    // Editor không báo candidates (-1): số lần đọc văn bản
    // trước con trỏ trả null khi học neo vùng composing.
    // Quá vài lần null liên tiếp thì ngừng học neo trong
    // token này để không thêm IPC vô hạn vào đường gõ;
    // học được neo hoặc hết token thì đặt lại.
    private var composingAnchorUnknownReads = 0
    // Editor từ chối composing (setComposingText trả false và chữ
    // thật sự không vào editor, kiểm chứng bằng văn bản trước con
    // trỏ): chuyển sang commit-viết-lại cho phiên ô này — mỗi
    // phím xóa chữ âm tiết đã commit trước đó rồi commit chữ mới,
    // dấu vẫn ăn như composing thường (v4.7, lớp editor trình
    // duyệt/webview không nhận vùng composing). Chỉ bật khi đã
    // kiểm chứng chữ không vào editor, không bật theo package.
    // composingCommittedText là chữ âm tiết gần nhất đã hiện
    // trong editor (vùng composing thường hoặc đã commit ở chế
    // độ viết-lại), để viết-lại/xóa đúng phần đó.
    private var composingRewriteMode = false
    private var composingCommittedText = ""
    // Dò editor nuốt composing lặng lẽ (setComposingText trả
    // true mà chữ không vào, ô controlled-state): dò lại mỗi
    // âm tiết + định kỳ trong token dài vì editor debounce có
    // thể nuốt muộn, xem EditorCompat (v5.8).
    private val composingProbe = EditorCompat.ComposingProbe()
    // v6.0 kiem chung echo bat dong bo sau bien doi dau:
    // doc dong bo sau setComposingText co the thay chu moi
    // roi controlled-state render lai hoan ve chu cu (bien
    // doi cung do dai a->á con tro khong doi, echo co the
    // khong bao). Giu anh chup truoc bien doi + chu truoc/
    // sau, kiem lai khi onUpdateSelection toi, sau 70ms, va
    // truoc khi chot/xoa; chung minh bi hoan/nhan doi thi
    // chuyen commit-viet-lai nhu editor nuot composing.
    private var pendingEchoPrevious = ""
    private var pendingEchoComposed = ""
    private var pendingEchoBeforeSnapshot: String? = null
    private var pendingEchoWindow = 0
    // Vong 4: lich su stage (raw + composed) moi phim ke
    // tu pending som nhat. Editor ket o stage trung gian/
    // literal (co/cok/côk khi current cook) chi chung
    // minh duoc stale khi judge biet cac stage da gui,
    // khong chi previous/pending/current.
    private val pendingEchoStages =
        mutableListOf<EditorCompat.EchoStage>()
    private var pendingEchoSelectionChecked = false
    // v6.1: tuoi pending echo de phan biet editor controlled
    // nuot bien doi (echo toi trong 180ms sau phim dau, ngu
    // canh truoc am tiet con nguyen ke ca wipe "afuck ga"
    // -> "afuck " / nhan doi "afuck gaga", giu buffer de
    // verifyPendingEcho viet-lai dau) voi user cham nut
    // gui/xoa cua app sau khi go dau (o trong/ngu canh mat
    // la gui/xoa that, discard buffer bat ke tuoi pending;
    // pending cu cung discard).
    private var pendingEchoAtMs = 0L
    private val pendingEchoRunnable = Runnable {
        verifyPendingEcho(fromSelection = false)
    }

    private fun clearPendingEcho() {
        mainHandler.removeCallbacks(pendingEchoRunnable)
        pendingEchoPrevious = ""
        pendingEchoComposed = ""
        pendingEchoBeforeSnapshot = null
        pendingEchoWindow = 0
        pendingEchoStages.clear()
        pendingEchoSelectionChecked = false
        pendingEchoAtMs = 0L
    }

    // v6.9 anchor ngu canh dau token cho sua theo duoi do
    // that (EditorCompat.measuredRepair): chup toi da 48 ky
    // tu ngay truoc token o phim dau token, giu suot token.
    // Null = khong doc duoc luc bat dau, kiem chung fallback
    // judge cu. Rong = token o dau van ban. Ghi de o moi
    // token moi nen anchor cu khong ro sang token sau.
    private var tokenContextAnchor: String? = null
    // v6.9 tran sua lien tiep khong phim: editor ap dung
    // lenh tre co the tao vong echo -> verify -> rewrite ->
    // echo mai khong hoi tu. Qua tran thi dung sua tu dong
    // toi phim/commit ke, tranh vong lap va giat chu.
    private var consecutiveMeasuredRepairs = 0
    // v6.9 hai lan do on dinh: anh chup lech mot lan co the
    // la doc tre/ap dung tre chua kip cap nhat. Verify chi
    // sua khi cung expected+actualTail thay o hai lan cach
    // nhau mot timer; bien chot/DEL sua ngay.
    private var pendingEchoTimerGen = 0
    private var repairSightingExpected = ""
    private var repairSightingTail = ""
    private var repairSightingStage = 0
    private var repairSightingAtMs = 0L
    private var guardRepairAtMs = 0L
    private var lastGuardVerifyAtMs = 0L
    // v6.9 guard token vua chot: editor controlled hoan chu
    // sau khi da space sang token ke (revert tre hon phim
    // space) lam hong token da chot ma anchor token hien tai
    // khong thay. Giu anchor+word token vua chot de do lai
    // hau to word+separator+token hien tai va sua dung.
    private var lastCommitAnchor: String? = null
    private var lastCommitWord = ""
    private var lastCommitAtMs = 0L
    // v6.9 vong 2: guard dinh danh duy nhat. Loi vong 1
    // lastIndexOf(anchor) khop lan lap sau trong cau lap
    // tu, sua de token dang go va hen timer vo han. Guard
    // gio mang variants (dang hoan da biet) + vi tri trong
    // nhat ky commit; EditorCompat.guardPlan chi sua khi
    // duy nhat mot lan xuat hien anchor khop segment
    // variant + journalRest (separator + token da chot
    // sau) + token hien tai. Xoa chu da chot/nhay con
    // tro/Enter/doi o huy moi guard + nhat ky: chu cu
    // khong bao gio hoi sinh. Timer guard don (gen), tran
    // sua theo tung guard, khong vong verify/runaway.
    private class CommitGuard(
        var anchor: String?,
        val word: String,
        val variants: Set<String>,
        var journalOffset: Int,
        val atMs: Long,
    ) {
        var repairs = 0
        var sightingTail = ""
        var sightingAtMs = 0L
        var sightingPending = false
    }
    private val commitGuards = mutableListOf<CommitGuard>()
    private val commitJournal = StringBuilder()
    // v6.9 vong 3: ngu canh truoc journal, anchor guard/
    // token suy tu base + journal thay vi chup lai tu
    // editor da hong (cook anchor 'co' lam guard tuong
    // honored tren cocook). Tombstone chu vua xoa chong
    // editor async hoi sinh sau xoa xuyen bien da chot.
    private var journalBase: String? = null
    private val tombstone = StringBuilder()
    private var tombstoneAtMs = 0L
    private var tombstoneSighting = ""
    private var tombstoneSightingAtMs = 0L
    private var tombstoneSightingCount = 0
    private var guardChainGen = 0
    private var guardRecheckGen = 0
    private var lastKeyAfterEmpty: Boolean? = null
    // v6.9 vong 4 edit guard sua giua doan: prefix truoc
    // diem chen + journal phan chen sau nhay + token dang
    // go + tail sau diem chen. Editor revert/snapshot/ap
    // dung tre ghi de/teleport sau nhay thi dung lai dung
    // mo hinh + vi tri con tro, thay vi huy guard roi
    // mat/cut/nhan doi duoi.
    private class EditGuard(
        var prefix: String,
        var tail: String,
        val atMs: Long,
    ) {
        var repairs = 0
        var sightingKey = ""
        var sightingAtMs = 0L
        var endTapSuspect = false
        var lastRepairBefore = "\u0000"
        var lastRepairAfter = "\u0000"
        var capturedRawOpen = false
    }
    private var editGuard: EditGuard? = null
    // v6.9 vong 5 send guard: lenh editor hen truoc luc
    // gui/xoa o (revert/snapshot/ap dung tre) ban sau o
    // trong hoi chu cu truoc journal moi. Giu dang hoi
    // sinh cua model da gui, chi xoa khi phan thua dung
    // variant + journal/composed moi on dinh.
    private var sentVariants: Set<String> = emptySet()
    private var sentAnchorVariants: Set<String> = emptySet()
    private var sentModelLength = 0
    private var sentAtMs = 0L
    private var sentRepairs = 0
    private var sentSighting = ""
    private var sentSightingAtMs = 0L
    private var sentRepairKey = ""
    private var sentGen = 0
    // v6.9 vong 7 journal model guard + pending clear:
    // xem V69Harness (mo hinh journal authoritative cuoi
    // van ban, o trong tam thoi do hang doi ap dung tre
    // khong phai gui tin).
    private var modelSighting = ""
    private var modelSightingAtMs = 0L
    private var modelRepairs = 0
    private var modelRepairKey = ""
    private var lastJournalAtMs = 0L
    private var pendingClearGen = 0
    // Xoa xuyen bien roi go token moi: lenh xoa xep hang
    // ap dung sau khi token moi mo lam editor trong tam
    // thoi, discard-on-empty khong duoc giet token moi.
    private var lastBackspaceAtMs = 0L
    private var tokenStartedAtMs = 0L
    private fun recentDeleteToken(): Boolean =
        tokenStartedAtMs > lastBackspaceAtMs &&
            lastBackspaceAtMs > 0L &&
            System.currentTimeMillis() -
            lastBackspaceAtMs < 1500

    private fun inferJumpPos(
        intent: String, before: String, after: String,
    ): Int {
        fun commonPrefix(a: String, b: String): Int {
            var i = 0
            while (i < minOf(a.length, b.length) &&
                a[i].equals(b[i], ignoreCase = true)
            ) {
                i++
            }
            return i
        }
        fun commonSuffix(a: String, b: String): Int {
            var i = 0
            while (i < minOf(a.length, b.length) &&
                a[a.length - 1 - i].equals(
                    b[b.length - 1 - i], ignoreCase = true,
                )
            ) {
                i++
            }
            return i
        }
        var bestPos = 0
        var bestScore = -1
        for (pos in 0 until intent.length) {
            var score = commonPrefix(
                after, intent.substring(pos),
            ) * 2 + commonSuffix(
                before, intent.substring(0, pos),
            )
            if (pos == 0 ||
                intent[pos - 1] in " \n.,!?;:"
            ) {
                score += 2
            }
            if (score > bestScore) {
                bestScore = score
                bestPos = pos
            }
        }
        return bestPos
    }

    private fun captureEditGuard(
        cursorPos: Int,
        forceIntent: Boolean = false,
    ): EditGuard? {
        val rawOpenAtCapture = composing.isNotEmpty()
        val ic = currentInputConnection ?: return null
        val after = ic.getTextAfterCursor(4096, 0)
            ?.toString() ?: return null
        if (after.isEmpty() && !forceIntent) return null
        val before = readTextBeforeCursor(ic, 4096)
        val intent = (journalBase ?: "") +
            commitJournal.toString() + composedText()
        if (cursorPos in 0..intent.length &&
            intent.isNotEmpty()
        ) {
            val prefix = intent.substring(0, cursorPos)
            val tail = intent.substring(cursorPos)
            // Editor da hoan token dang mo truoc luc cham
            // (anh dd thay anh đ): after/before la dang
            // hoan cua tail/prefix intent, mo hinh intent
            // van dung, anh chup literal khong lam tail.
            val tailOk = tail == after ||
                tail.startsWith(after) ||
                after.startsWith(tail) ||
                EditorCompat.isRevertFormOf(after, tail) ||
                EditorCompat.isRevertFormOf(tail, after)
            val prefixOk = before == null ||
                before.startsWith(prefix) ||
                prefix.startsWith(before) ||
                before.endsWith(prefix) ||
                EditorCompat.isRevertFormOf(before, prefix) ||
                (prefix.isNotEmpty() &&
                    before.endsWith(
                        prefix.takeLast(
                            minOf(prefix.length, 16),
                        ),
                    ))
            if (before != null &&
                before.startsWith(prefix) &&
                before.length > prefix.length
            ) {
                val extra = before.substring(prefix.length)
                if (tail.endsWith(extra) &&
                    after == tail.dropLast(extra.length) &&
                    after.isNotEmpty()
                ) {
                    return EditGuard(
                        before, after,
                        System.currentTimeMillis(),
                    ).also {
                        it.capturedRawOpen = rawOpenAtCapture
                    }
                }
            }
            if (tailOk && prefixOk && tail.isNotEmpty()) {
                return EditGuard(
                    prefix, tail,
                    System.currentTimeMillis(),
                ).also {
                    it.capturedRawOpen = rawOpenAtCapture
                }
            }
            if (forceIntent && tail.isNotEmpty()) {
                return EditGuard(
                    prefix, tail,
                    System.currentTimeMillis(),
                ).also {
                    it.capturedRawOpen = rawOpenAtCapture
                }
            }
        }
        if (appendProbeLagCount == 0 && before != null &&
            (before.isEmpty() ||
                before.last() in " \n.,!?;:") &&
            after.firstOrNull()?.isLetter() == true
        ) {
            return EditGuard(
                before, after,
                System.currentTimeMillis(),
            ).also {
                it.capturedRawOpen = rawOpenAtCapture
            }
        }
        return null
    }

    private fun editGuardMismatch(): Boolean {
        val eg = editGuard ?: return false
        val ic = currentInputConnection ?: return false
        val expectedBefore = eg.prefix +
            commitJournal.toString() + composedText()
        val before = readTextBeforeCursor(
            ic, maxOf(4096, expectedBefore.length + 256),
        ) ?: return false
        val after = ic.getTextAfterCursor(
            maxOf(4096, eg.tail.length + 256), 0,
        )?.toString() ?: return false
        return before != expectedBefore || after != eg.tail
    }

    private fun assignEditGuard(eg: EditGuard?) {
        editGuard = eg
        if (eg != null) {
            if (!(pendingTapPos == 0 &&
                    eg.prefix.isEmpty())
            ) {
                pendingTapPos = -1
            }
            recordModelSnap()
            scheduleGuardRecheck()
        }
    }

    // Xoa de sua mo hinh: editor nuot deleteSurrounding
    // (snapshot khong doi, khong lag xep hang) thi DEL/
    // FORWARD_DEL dung so ky tu, khong commit chong len
    // van ban cu thanh nhan doi lap lai.
    private fun repairDeleteText(
        ic: android.view.inputmethod.InputConnection,
        beforeText: String,
        afterText: String,
    ) {
        if (beforeText.isEmpty() && afterText.isEmpty()) {
            return
        }
        recordOwnEcho(
            maxOf(0, modelCursorPos() - beforeText.length),
        )
        val snapBefore = readTextBeforeCursor(
            ic, maxOf(4096, beforeText.length + 256),
        )
        val snapAfter = ic.getTextAfterCursor(
            maxOf(4096, afterText.length + 256), 0,
        )?.toString()
        ic.deleteSurroundingText(
            beforeText.length, afterText.length,
        )
        if (appendProbeLagCount == 0 &&
            probeReadLagCount == 0 &&
            snapBefore != null &&
            readTextBeforeCursor(
                ic, maxOf(4096, beforeText.length + 256),
            ) == snapBefore &&
            ic.getTextAfterCursor(
                maxOf(4096, afterText.length + 256), 0,
            )?.toString() == snapAfter
        ) {
            repeat(beforeText.length) {
                safeSendDownUpKeyEvents(
                    android.view.KeyEvent.KEYCODE_DEL,
                )
            }
            repeat(afterText.length) {
                safeSendDownUpKeyEvents(
                    android.view.KeyEvent.KEYCODE_FORWARD_DEL,
                )
            }
        }
    }

    // v6.9 vong 8: echo ledger + model history + late
    // tap recovery. Echo cham con tro den muon (echo >=
    // interval, snapshot/revert teleport keo con tro ve
    // cuoi truoc phim chen) lam token chen nam sai cho
    // trong model du editor/model deu biet van ban dung.
    // Phan biet echo cham that voi echo cu cua chinh
    // minh (commit/stage/repair) bang ledger hinh hoc
    // echo du kien: echo khop ledger la cua minh, echo
    // la (khong khop) tai vi tri trong van ban la cham/
    // teleport ngoai. Model history giu van ban truoc
    // phan chen gan nhat; echo cham la thi dua phan chen
    // ve dung diem cham trong model cu, dung lai editor.
    private val echoLedger = mutableMapOf<String, Int>()
    private val echoLedgerAt = mutableMapOf<String, Long>()
    private fun recordOwnEcho(ns: Int, cs: Int = -1, ce: Int = -1) {
        if (ns < 0) return
        val key = "$ns|$cs|$ce"
        echoLedger[key] = (echoLedger[key] ?: 0) + 1
        echoLedgerAt[key] = System.currentTimeMillis()
        if (echoLedger.size > 256) {
            val old = echoLedgerAt.entries
                .sortedBy { it.value }.take(64)
            for ((k, _) in old) {
                echoLedger.remove(k); echoLedgerAt.remove(k)
            }
        }
    }
    private fun consumeOwnEcho(ns: Int, cs: Int, ce: Int): Boolean {
        val key = "$ns|$cs|$ce"
        val count = echoLedger[key] ?: 0
        if (count <= 0) return false
        if (System.currentTimeMillis() - (echoLedgerAt[key] ?: 0L) > 4000) {
            echoLedger.remove(key); echoLedgerAt.remove(key)
            return false
        }
        if (count == 1) {
            echoLedger.remove(key); echoLedgerAt.remove(key)
        } else {
            echoLedger[key] = count - 1
        }
        return true
    }
    private fun modelCursorPos(): Int {
        val eg = editGuard
        return if (eg != null) {
            eg.prefix.length + commitJournal.length +
                composedText().length
        } else {
            (journalBase?.length ?: 0) + commitJournal.length +
                composedText().length
        }
    }
    private fun fullModelText(): String {
        val eg = editGuard
        return if (eg != null) {
            eg.prefix + commitJournal.toString() + composedText() +
                eg.tail
        } else {
            (journalBase ?: "") + commitJournal.toString() +
                composedText()
        }
    }
    private class ModelSnap(
        val at: Long, val full: String, val keySeq: Int,
    )
    private val modelHistory = mutableListOf<ModelSnap>()
    private fun recordModelSnap() {
        val full = fullModelText()
        if (full.isEmpty() || full.length > 512) return
        if (modelHistory.lastOrNull()?.full == full) return
        modelHistory.add(ModelSnap(System.currentTimeMillis(), full, keySeq))
        while (modelHistory.size > 32) {
            modelHistory.removeAt(0)
        }
    }
    // Cham lai khi composing rong: chia lai edit guard tai
    // diem cham theo model (ke ca doc tre lam before/
    // after lech, double-tap stale), commitJournal chen cu
    // nhap vao prefix. Teleport ve cuoi khi capture luc
    // composing dang mo + van ban garble thi giu diem chia cu.
    private fun tryEditGuardResplit(ns: Int): Boolean {
        val eg = editGuard ?: return false
        val ic = currentInputConnection ?: return false
        if (composing.isNotEmpty() || ns < 0) return false
        val full = eg.prefix + commitJournal.toString() + eg.tail
        if (ns > full.length) return false
        val expBeforeLen = eg.prefix.length + commitJournal.length
        if (ns == expBeforeLen) return false
        if (ns > 0 && ns < full.length &&
            full[ns - 1] !in " \n.,!?;:"
        ) {
            return false
        }
        if (ns == full.length && eg.tail.isNotEmpty()) {
            val before = readTextBeforeCursor(ic, 4096) ?: ""
            val after = ic.getTextAfterCursor(4096, 0)
                ?.toString() ?: ""
            val intact = before + after == full
            if (eg.capturedRawOpen &&
                commitJournal.isEmpty() &&
                System.currentTimeMillis() - eg.atMs < 2000 ||
                !intact && commitJournal.isEmpty() &&
                    System.currentTimeMillis() - eg.atMs < 2000
            ) {
                // Teleport snapshot/revert, khong phai
                // cham cuoi: giu model, dua con tro ve.
                guardRepairAtMs =
                    System.currentTimeMillis()
                ic.setSelection(expBeforeLen, expBeforeLen)
                guardRepairAtMs =
                    System.currentTimeMillis()
                recordOwnEcho(expBeforeLen)
                return true
            }
            if (!intact) return false
        }
        val beforeNow = readTextBeforeCursor(ic, 4096) ?: ""
        val afterNow = ic.getTextAfterCursor(4096, 0)
            ?.toString() ?: ""
        if ((beforeNow.length != ns &&
                afterNow.length != full.length - ns) ||
            (ns > 0 && beforeNow.length == ns &&
                beforeNow != full.substring(0, ns) &&
                !(commitJournal.isNotEmpty() &&
                    beforeNow.length + afterNow.length <=
                    full.length + 1))
        ) {
            return false
        }
        val keepPrefix = full.substring(0, ns)
        val keepTail = full.substring(ns)
        commitJournal.clear(); commitGuards.clear()
        journalBase = null; tombstone.clear()
        editGuard = EditGuard(keepPrefix, keepTail, System.currentTimeMillis())
        pendingTapPos = -1
        recordModelSnap()
        scheduleGuardRecheck()
        return true
    }
    private var pendingTapPos = -1
    private var pendingTapAt = 0L
    private var pendingTapKeySeq = 0
    private var keySeq = 0
    private fun notePendingTap(ns: Int) {
        if (ns < 0) return
        if (ns == 0 &&
            (editGuard?.prefix?.isNotEmpty() == true ||
                (composing.isNotEmpty() &&
                    editGuard?.prefix?.isNotEmpty() != false))
        ) {
            return
        }
        val full = fullModelText()
        if (ns > full.length) return
        if (ns > 0 && full[ns - 1] !in " \n.,!?;:") {
            return
        }
        if (pendingTapPos >= 0 &&
            System.currentTimeMillis() - pendingTapAt < 350 &&
            kotlin.math.abs(ns - pendingTapPos) <= 4
        ) {
            return
        }
        pendingTapPos = ns
        pendingTapAt = System.currentTimeMillis()
        pendingTapKeySeq = keySeq
        val at = System.currentTimeMillis()
        mainHandler.postDelayed(
            {
                if (pendingTapPos == ns &&
                    pendingTapAt == at
                ) {
                    applyPendingTap()
                }
            },
            350L,
        )
    }
    private fun applyPendingTap() {
        val ns = pendingTapPos
        if (ns < 0) return
        if (System.currentTimeMillis() - pendingTapAt > 2500 ||
            keySeq - pendingTapKeySeq > 10
        ) {
            pendingTapPos = -1; return
        }
        if (tryLateTapRecovery(ns, pendingTapAt)) {
            pendingTapPos = -1
        }
    }
    private fun tryLateTapRecovery(
        ns: Int, pendingAt: Long = -1L,
    ): Boolean {
        if (ns < 0) return false
        val currentFull = fullModelText()
        if (currentFull.isEmpty() ||
            currentFull.length > 512
        ) {
            return false
        }
        val journalComposed = commitJournal.toString() +
            composedText()
        if (journalComposed.isEmpty() &&
            editGuard == null
        ) {
            return false
        }
        // Edit guard tail rong = dang go cuoi van ban
        // theo model, segment da dung cho.
        if (editGuard != null &&
            editGuard!!.tail.isEmpty()
        ) {
            return false
        }
        // Con tro that dang o ns (echo cham vua toi,
        // chua go chen): capture/resplit xu ly, recovery
        // chi cho echo cham den sau khi da go chen o
        // cho khac (con tro khong con o ns).
        val ic = currentInputConnection ?: return false
        val afterNow = ic.getTextAfterCursor(4096, 0)
            ?.toString() ?: ""
        if (ns <= currentFull.length &&
            afterNow == currentFull.substring(ns)
        ) {
            return false
        }
        for (snap in modelHistory.asReversed()) {
            if (System.currentTimeMillis() - snap.at > 2500) continue
            if (pendingAt >= 0 &&
                (snap.at > pendingAt + 200 ||
                    snap.keySeq < pendingTapKeySeq - 6 ||
                    snap.keySeq > pendingTapKeySeq + 1 ||
                    (ns == 0 &&
                        snap.keySeq < pendingTapKeySeq - 3))
            ) {
                continue
            }
            val base = snap.full
            if (base == currentFull ||
                (ns > base.length &&
                    snap.keySeq < pendingTapKeySeq - 1) ||
                base.none { it in " \n" } ||
                (ns == 0 && base.length < 8)
            ) {
                continue
            }
            // Phan chen = doan duy nhat xoa khoi current
            // thi ra base (tien to/hau to chung).
            var pre = 0
            while (pre < minOf(
                    base.length, currentFull.length,
                ) && base[pre] == currentFull[pre]
            ) {
                pre++
            }
            var suf = 0
            while (suf < minOf(
                    base.length - pre,
                    currentFull.length - pre,
                ) && base[base.length - 1 - suf] ==
                currentFull[currentFull.length - 1 - suf]
            ) {
                suf++
            }
            if (pre + suf < base.length) continue
            val segment = currentFull.substring(
                pre, currentFull.length - suf,
            )
            if (segment.isEmpty() ||
                segment.length > 32 ||
                !segment.first().isLetterOrDigit() ||
                pre == ns ||
                (ns in 1 until base.length &&
                    base[ns - 1] !in " \n.,!?;:")
            ) {
                continue
            }
            // Segment la token/commitJournal nguyen ven da
            // chot (ket thuc separator), hoac tach composing
            // cu/chen (comp ket thuc segment, base ket
            // thuc phan comp cu). Segment cat giua token
            // dang go (x/a cua ddax) khong phai phan chen.
            val compNow = composedText()
            val rawSplit = composing.isNotEmpty() &&
                compNow.length > segment.length &&
                segment.length >= 2 &&
                pre - ns >= 3 &&
                compNow.endsWith(segment) &&
                base.endsWith(
                    compNow.dropLast(segment.length),
                ) &&
                composing.length > segment.length &&
                TelexEngine.compose(
                    composing.toString()
                        .dropLast(segment.length),
                ) == compNow.dropLast(segment.length) &&
                compNow.dropLast(segment.length)
                    .any { it.code > 127 }
            if (!segment.last().isWhitespace() &&
                segment.last() !in ".,!?;:" &&
                !rawSplit
            ) {
                continue
            }
            if (pre > 0 &&
                currentFull[pre - 1] !in " \n.,!?;:" &&
                !rawSplit &&
                !(segment.length in 3..4 &&
                    base.lastOrNull()?.let { it.code > 127 } ==
                    true)
            ) {
                continue
            }
            if (pendingAt >= 0 && !rawSplit &&
                ns < base.length && pre - ns < 8 &&
                !(pre - ns >= 3 && segment.length in 3..4 &&
                    base.lastOrNull()?.let { it.code > 127 } ==
                    true)
            ) {
                continue
            }
            if (!journalComposed.endsWith(segment) &&
                !currentFull.endsWith(segment)
            ) {
                continue
            }
            // Segment la nguyen token dang mo (dd -> đ)
            // la token cu truoc cham, khong phai phan
            // chen sau cham.
            if (composing.isNotEmpty() &&
                segment == composedText()
            ) {
                continue
            }
            // Phan chen phai la token/commitJournal gan nhat,
            // khong phai toan bo van ban tu dau o.
            if (segment.length >= journalComposed.length &&
                editGuard == null &&
                journalBase.isNullOrEmpty() &&
                base.length < segment.length
            ) {
                continue
            }
            val splitAt = minOf(ns, base.length)
            val newPrefix = base.substring(0, splitAt)
            val newTail = base.substring(splitAt)
            val comp = composedText()
            var newJournal = segment
            var newRaw = composing.toString()
            if (composing.isNotEmpty() && comp.isNotEmpty() &&
                segment.endsWith(comp)
            ) {
                newJournal = segment.dropLast(comp.length)
            } else if (composing.isNotEmpty() &&
                comp.endsWith(segment) &&
                segment.length < comp.length
            ) {
                // Raw cu + token chen gop mot token
                // (dd + em -> dem): tach composing chen ra,
                // phan cu nam trong tail cua base.
                newJournal = ""
                newRaw = composing.toString()
                    .takeLast(segment.length)
            } else if (composing.isNotEmpty()) {
                continue
            }
            val before = readTextBeforeCursor(ic, 4096) ?: ""
            val after = ic.getTextAfterCursor(4096, 0)
                ?.toString() ?: ""
            commitJournal.clear(); commitJournal.append(newJournal)
            commitGuards.clear(); journalBase = null
            tombstone.clear()
            composing.clear(); composing.append(newRaw)
            val newComposed = composedText()
            editGuard = EditGuard(newPrefix, newTail, System.currentTimeMillis())
            val repaired = newPrefix + newJournal +
                newComposed + newTail
            guardRepairAtMs = System.currentTimeMillis()
            repairDeleteText(ic, before, after)
            ic.commitText(repaired, 1)
            ic.setSelection(
                newPrefix.length + newJournal.length +
                    newComposed.length,
                newPrefix.length + newJournal.length +
                    newComposed.length,
            )
            guardRepairAtMs = System.currentTimeMillis()
            recordOwnEcho(repaired.length)
            recordOwnEcho(
                newPrefix.length + newJournal.length +
                    newComposed.length,
            )
            if (composing.isNotEmpty()) {
                composingRewriteMode = true
                composingCommittedText = newComposed
                composingRegionStart = newPrefix.length +
                    newJournal.length
            } else {
                composingCommittedText = ""
                composingRegionStart = -1
            }
            tokenContextAnchor = null; clearPendingEcho()
            recordModelSnap()
            scheduleGuardRecheck()
            return true
        }
        return false
    }
    private fun verifyEditGuard(): Boolean {
        val eg = editGuard ?: return false
        val now = System.currentTimeMillis()
        if (now - eg.atMs > 6000 || eg.repairs >= 8) {
            editGuard = null; return false
        }
        val ic = currentInputConnection ?: return false
        val expectedBefore = eg.prefix +
            commitJournal.toString() + composedText()
        val expectedAfter = eg.tail
        val before = readTextBeforeCursor(
            ic, maxOf(4096, expectedBefore.length + 256),
        ) ?: return false
        val after = ic.getTextAfterCursor(
            maxOf(4096, expectedAfter.length + 256), 0,
        )?.toString() ?: return false
        if (before == expectedBefore &&
            after == expectedAfter
        ) {
            eg.sightingKey = ""
            return false
        }
        if (before == eg.lastRepairBefore &&
            (after == eg.lastRepairAfter ||
                after == expectedAfter)
        ) {
            return false
        }
        if (before.isEmpty() && after.isEmpty()) {
            // Gui/xoa o khi raw rong: khong hoi chu vao
        // o trong, nhung
            // lenh hen truoc gui ban sau thi send guard
            // xoa phan hoi sinh.
            captureSentGuard(expectedBefore + expectedAfter)
            editGuard = null
            cancelCommitGuards()
            if (composing.isNotEmpty()) {
                discardComposingFromEditor()
            }
            return false
        }
        if (before + after ==
            expectedBefore + expectedAfter
        ) {
            // Van ban nguyen, con tro lech diem chia:
            // - after == tail ky vong ma before lech:
            //   lenh xoa/chen xep hang chua ap dung het,
            //   khong phai cham lai, giu mo hinh.
            // - raw dang mo + sau con tro trong: editor
            //   teleport (snapshot/revert) keo con tro ve
            //   cuoi, dua con tro ve diem mo hinh, giu
            //   raw go tiep dung cho. Cham giua doan raw
            //   mo thi after con chu, jumpAtKey xu ly.
            if (after == expectedAfter ||
                (now - lastBackspaceAtMs < 700 &&
                    before.length < expectedBefore.length)
            ) {
                // Xoa xep hang dang ap dung dan: diem chia
                // lui dan ve diem mo hinh, khong chup lai
                // diem chia giua chung mat khoang trang.
                scheduleGuardRecheck()
                return false
            }
            if ((composing.isNotEmpty() ||
                    (eg.capturedRawOpen &&
                        commitJournal.isEmpty() &&
                        now - eg.atMs < 2000)) &&
                after.isEmpty() &&
                expectedAfter.isNotEmpty()
            ) {
                guardRepairAtMs = now
                ic.setSelection(expectedBefore.length, expectedBefore.length)
                recordOwnEcho(expectedBefore.length)
                eg.sightingKey = ""
                guardRepairAtMs =
                    System.currentTimeMillis()
                return false
            }
            // Cham con tro cho khac, van ban nguyen: chup
            // lai diem chia, huy guard token cu. Giu mo
            // hinh ke ca tail rong (cham cuoi/teleport
            // snapshot): lenh hen truoc ban sau xoa phan
            // chen van dung lai duoc.
            val keepPrefix = before
            val keepTail = after
            cancelCommitGuards()
            editGuard = EditGuard(keepPrefix, keepTail, now)
            scheduleGuardRecheck()
            return false
        }
        // Doc tre + cham lai trong tail: before la
        // snapshot diem mo hinh cu, after la hau to cua
        // tail (con tro da cham sang phai trong tail).
        // Diem chia moi suy tu mo hinh + after, khong
        // sua nguoc token chen ve diem cu.
        if (composing.isEmpty() &&
            before == expectedBefore &&
            after.isNotEmpty() &&
            after.length < expectedAfter.length &&
            expectedAfter.endsWith(after)
        ) {
            val moved = expectedAfter.dropLast(after.length)
            val keepPrefix = expectedBefore + moved
            val keepTail = after
            cancelCommitGuards()
            editGuard = EditGuard(keepPrefix, keepTail, now)
            scheduleGuardRecheck()
            return false
        }
        // Cham ve cuoi doan/doc tre: raw rong, sau con
        // tro trong, before la snapshot diem mo hinh cu
        // ma tail con chu. Go tiep o cuoi doan, khong
        // sua nguoc token ve diem chen cu.
        // Cham ve cuoi doan ma echo/doc tre chua toi:
        // raw rong, sau con tro trong, before la snapshot
        // diem mo hinh cu. Danh dau nghi cham cuoi, chi
        // sua mo hinh khi tail that su mat khoi van ban
        // (editor cat chu), tail con trong before thi
        // token go o cuoi la dung y user.
        if (composing.isEmpty() && after.isEmpty() &&
            before == expectedBefore &&
            expectedAfter.isNotEmpty()
        ) {
            if (!eg.endTapSuspect) {
                eg.endTapSuspect = true
                return false
            }
        }
        if (after.isEmpty() &&
            expectedAfter.isNotEmpty() &&
            before == eg.prefix + expectedAfter +
                commitJournal.toString() + composedText()
        ) {
            // Token chen sau khi cham ve cuoi doan nam
            // sau tail trong editor that (doc tre luc
            // cham lam before giong diem mo hinh cu):
            // van ban dung thu tu prefix+tail+token,
            // khong sua nguoc token ve diem chen cu.
            // Giu mo hinh toan van ban tail rong.
            val keepFull = before
            cancelCommitGuards()
            editGuard = EditGuard(keepFull, "", now)
            scheduleGuardRecheck()
            return false
        }
                if (before.startsWith(expectedBefore) &&
            after == expectedAfter
        ) {
            val extra = before.substring(
                expectedBefore.length,
            )
            val expectedFull = expectedBefore + expectedAfter
            if (extra.trim().isNotEmpty() &&
                !expectedFull.contains(extra.trim()) &&
                now - lastBackspaceAtMs >= 700 &&
                !(editorSelStart >= 0 &&
                    before.length > editorSelStart + 2) &&
                before !in sentVariants &&
                !EditorCompat.isDeletedResurrection(
                    tombstone.toString(), extra,
                )
            ) {
                val keepPrefix = before
                val keepTail = after
                cancelCommitGuards()
                editGuard = EditGuard(
                    keepPrefix, keepTail, now,
                )
                return false
            }
        }
        if (eg.endTapSuspect && after.isEmpty() &&
            expectedAfter.trim().isNotEmpty() &&
            before.contains(
                expectedAfter.trim(), ignoreCase = true,
            )
        ) {
            return false
        }
        // Editor ghi de da chung minh (mat phan chen,
        // con prefix+tail hoac dang hoan/cat cua no) va
        // khong lag: sua ngay truoc phim tiep theo.
        // Chi phan chen da chot (journal) mat moi la
        // ghi de; token dang go chua hien trong editor
        // luc phim dau chen giua doan cung cho
        // editorFull bang baseFull.
        val inserted = commitJournal.toString()
        val editorFull = before + after
        val baseFull = eg.prefix + eg.tail
        val provenOverwrite = appendProbeLagCount == 0 &&
            inserted.isNotEmpty() &&
            editorFull != expectedBefore + expectedAfter &&
            (editorFull == baseFull ||
                EditorCompat.isPlainEquivalent(
                    editorFull, baseFull,
                ) ||
                EditorCompat.isRevertFormOf(
                    editorFull, baseFull,
                ) ||
                (editorFull.length >= 2 &&
                    baseFull.startsWith(editorFull)))
        if (provenOverwrite) {
            guardRepairAtMs = now
            repairDeleteText(ic, before, after)
            ic.commitText(
                expectedBefore + expectedAfter, 1,
            )
            ic.setSelection(expectedBefore.length, expectedBefore.length)
            recordOwnEcho(
                expectedBefore.length +
                    expectedAfter.length,
            )
            recordOwnEcho(expectedBefore.length)
            eg.repairs++
            eg.sightingKey = ""
            eg.lastRepairBefore = before
            eg.lastRepairAfter = after
            guardRepairAtMs = System.currentTimeMillis()
            if (composing.isNotEmpty()) {
                composingRewriteMode = true
                composingCommittedText = composedText()
            }
            scheduleGuardRecheck()
            return true
        }
        val key = before + "|" + after + "|" +
            expectedBefore
        val sightingMs = if (appendProbeLagCount >= 1) {
            700L
        } else {
            150L
        }
        if (!(eg.sightingKey == key &&
                now - eg.sightingAtMs >= sightingMs)
        ) {
            if (eg.sightingKey != key) {
                eg.sightingKey = key
                eg.sightingAtMs = now
            }
            scheduleGuardRecheck()
            return false
        }
        guardRepairAtMs = now
        repairDeleteText(ic, before, after)
        ic.commitText(expectedBefore + expectedAfter, 1)
        ic.setSelection(expectedBefore.length, expectedBefore.length)
        recordOwnEcho(
            expectedBefore.length + expectedAfter.length,
        )
        recordOwnEcho(expectedBefore.length)
        eg.repairs++
        eg.sightingKey = ""
        eg.lastRepairBefore = before
        eg.lastRepairAfter = after
        guardRepairAtMs = System.currentTimeMillis()
        if (composing.isNotEmpty()) {
            composingRewriteMode = true
            composingCommittedText = composedText()
        }
        scheduleGuardRecheck()
        return true
    }

    // Ngu canh token moi sau gui/xoa khong duoc nuot chu
    // hoi sinh hoac chu vua xoa lam journalBase.
    private fun cleanSentAnchor(
        candidate: String?,
    ): String? {
        if (candidate == null ||
            commitJournal.isNotEmpty()
        ) {
            return candidate
        }
        if (System.currentTimeMillis() - sentAtMs >
            30000
        ) {
            sentAnchorVariants = emptySet()
        }
        val deleted = tombstone.toString()
        // Chu vua xoa hoi sinh mot phan (co/co/sh) nam
        // truoc token moi: candidate la chuoi con cua
        // tombstone thi khong phai ngu canh, anchor rong
        // de tombstone/guard xoa phan hoi sinh.
        if (deleted.isNotEmpty() &&
            System.currentTimeMillis() - tombstoneAtMs <
            2500 &&
            candidate.isNotEmpty() &&
            (deleted.contains(candidate, ignoreCase = true) ||
                EditorCompat.isDeletedResurrection(
                    deleted, candidate,
                ))
        ) {
            return ""
        }
        // Ngu canh xuat hien ngay sau xoa xuyen bien ma
        // dai khong hon chu vua xoa (coco/co sau khi xoa
        // cook, lenh xoa xep hang chua ap dung het) la
        // chu hoi sinh, khong phai ngu canh token moi.
        if (deleted.isNotEmpty() &&
            System.currentTimeMillis() - tombstoneAtMs < 2500 &&
            candidate.isNotEmpty() &&
            candidate.length <= deleted.length + 2 &&
            !candidate.endsWith(" ") &&
            !candidate.endsWith("\n")
        ) {
            return ""
        }
        if (deleted.length >= 2 &&
            System.currentTimeMillis() - tombstoneAtMs <
            2500 &&
            EditorCompat.sentResurrectVariants(deleted)
                .any { v ->
                    candidate == v ||
                        candidate.startsWith(v) ||
                        candidate.endsWith(v)
                }
        ) {
            return ""
        }
        if (sentAnchorVariants.isEmpty()) {
            return candidate
        }
        if (candidate in sentAnchorVariants ||
            sentAnchorVariants.any {
                candidate.isNotEmpty() &&
                    (it.startsWith(candidate) ||
                        (it.length >= 4 &&
                            candidate.startsWith(it)))
            }
        ) {
            return ""
        }
        val v = sentAnchorVariants.filter {
            candidate.endsWith(it)
        }.maxByOrNull { it.length }
        return if (v != null) {
            candidate.dropLast(v.length)
        } else {
            candidate
        }
    }

    private fun captureSentGuard(
        modelIn: String? = null, force: Boolean = false,
    ) {
        val ic = currentInputConnection ?: return
        if (!force && editorEmptyState(ic) != true) return
        if (recentDeleteToken()) return
        val model = modelIn ?: ((journalBase ?: "") +
            commitJournal.toString() + composedText())
        if (model.isBlank()) return
        val now = System.currentTimeMillis()
        // Gui tin lien tiep: lenh hen cua ca tin truoc
        // va tin nay deu co the ban sau o trong (apply-
        // delay xep hang qua hai lan gui). Giu union
        // dang hoi sinh moi tin trong cua so 4s, khong
        // giu rieng tin dai nhat roi sot dang cua tin
        // ngan vua gui (chao hoi lai truoc server).
        var fresh = EditorCompat.sentResurrectVariants(
            model,
        )
        fresh = fresh + (3..model.length).map {
            model.takeLast(it)
        }
        for (snap in modelHistory) {
            if (now - snap.at <= 2500 &&
                snap.full.length > model.length
            ) {
                fresh = fresh +
                    EditorCompat.sentResurrectVariants(
                        snap.full,
                    )
            }
        }
        sentVariants = if (sentVariants.isNotEmpty() &&
            now - sentAtMs < 4000
        ) {
            sentVariants + fresh
        } else {
            fresh
        }
        sentAnchorVariants = sentAnchorVariants + fresh
        sentModelLength = maxOf(sentModelLength, model.length)
        sentAtMs = now; sentRepairs = 0; sentSighting = ""
        sentRepairKey = ""
        val gen = ++sentGen
        for (d in listOf(250L, 600L, 1200L, 2500L, 3500L)) {
            mainHandler.postDelayed(
                {
                    if (gen == sentGen) {
                        verifyLastCommitGuard()
                    }
                },
                d,
            )
        }
    }

    private fun verifySentGuard(): Boolean {
        if (sentVariants.isEmpty()) return false
        val now = System.currentTimeMillis()
        if (now - sentAtMs > 4000 || sentRepairs >= 8) {
            sentVariants = emptySet(); return false
        }
        if (editGuard != null) return false
        val ic = currentInputConnection ?: return false
        if (ic.getTextAfterCursor(1, 0)?.toString()
                ?.isNotEmpty() == true
        ) {
            return false
        }
        val journalPart = (journalBase ?: "") +
            commitJournal.toString()
        val expected = journalPart + composedText()
        val before = readTextBeforeCursor(
            ic, maxOf(4096, expected.length + 512),
        ) ?: return false
        if (before == expected) {
            sentSighting = ""
            sentRepairKey = ""
            return false
        }
        var matched: String? = null
        for (v in sentVariants.sortedByDescending {
            it.length
        }) {
            if (before == v + expected) {
                matched = v; break
            }
            if (before == v) {
                // Snapshot hen truoc gui ghi de toan bo o,
                // tin moi mat sach: sua ve expected moi.
                matched = v; break
            }
            if (expected.isNotEmpty() &&
                before.startsWith(v)
            ) {
                val rem = before.substring(v.length)
                if (rem.isNotEmpty() &&
                    rem.length < expected.length &&
                    expected.endsWith(rem)
                ) {
                    matched = v; break
                }
            }
        }
        if (matched == null && expected.isNotEmpty() &&
            before.length > expected.length &&
            before.endsWith(expected, ignoreCase = true)
        ) {
            // Gui lien tiep nhanh: phan thua la ghep dang
            // hoi sinh cua nhieu tin (chao anh + em chao)
            // truoc journal moi.
            val extra = before.dropLast(expected.length)
            val pieces = (sentVariants + sentVariants
                .flatMap { v ->
                    (1 until v.length).map { v.substring(0, it) }
                }).filter { it.isNotEmpty() }
            val reachable = BooleanArray(extra.length + 1)
            reachable[0] = true
            for (i in extra.indices) {
                if (!reachable[i]) continue
                for (piece in pieces) {
                    if (extra.startsWith(piece, i)) {
                        reachable[i + piece.length] = true
                    }
                }
            }
            if (reachable[extra.length]) matched = extra
        }
        val v = matched ?: return false
        if (before == sentRepairKey) {
            return false
        }
        val exactMatch = before == v ||
            before == v + expected
        val sightingMs = if (appendProbeLagCount >= 1) {
            700L
        } else {
            150L
        }
        if (!(exactMatch &&
                appendProbeLagCount == 0 &&
                probeReadLagCount == 0) &&
            !(sentSighting == v &&
                now - sentSightingAtMs >= sightingMs)
        ) {
            if (sentSighting != v) {
                sentSighting = v; sentSightingAtMs = now
            }
            scheduleGuardRecheck(); return false
        }
        guardRepairAtMs = now
        repairDeleteText(ic, before, "")
        recordOwnEcho(journalPart.length)
        recordOwnEcho(
            journalPart.length + composedText().length,
        )
        if (journalPart.isNotEmpty()) {
            ic.commitText(journalPart, 1)
        }
        if (composedText().isNotEmpty()) {
            ic.setComposingText(composedText(), 1)
        }
        if (composing.isNotEmpty()) {
            composingRewriteMode = false
            composingCommittedText = composedText()
            composingRegionStart = journalPart.length
        }
        sentRepairs++; sentSighting = ""; sentAtMs = now
        sentRepairKey = before
        guardRepairAtMs = System.currentTimeMillis()
        scheduleGuardRecheck()
        return true
    }

    private fun verifyJournalModel(): Boolean {
        if (editGuard != null) return false
        if (commitJournal.isEmpty() &&
            composing.isEmpty()
        ) {
            return false
        }
        val now = System.currentTimeMillis()
        if (lastJournalAtMs == 0L ||
            now - lastJournalAtMs > 6000 ||
            modelRepairs >= 8
        ) {
            return false
        }
        val ic = currentInputConnection ?: return false
        if (ic.getTextAfterCursor(1, 0)?.toString()
                ?.isNotEmpty() == true
        ) {
            return false
        }
        val journalPart = (journalBase ?: "") +
            commitJournal.toString()
        val model = journalPart + composedText()
        if (model.isBlank()) return false
        val before = readTextBeforeCursor(
            ic, maxOf(4096, model.length + 512),
        ) ?: return false
        if (before.isEmpty()) return false
        if (before == model ||
            (!journalBase.isNullOrEmpty() &&
                before.endsWith(model))
        ) {
            modelSighting = ""
            modelRepairKey = ""
            return false
        }
        // Dang xoa xuyen bien: tombstone/commit guard
        // xu ly, model guard sua theo anh chup hang
        // doi xoa chua ap dung se pha journal.
        if ((tombstone.isNotEmpty() &&
                now - tombstoneAtMs < 2500) ||
            now - lastBackspaceAtMs < 1000
        ) {
            scheduleGuardRecheck()
            return false
        }
        if (before.startsWith(model)) {
            val extra = before.substring(model.length)
            val resurrect = extra in sentVariants ||
                EditorCompat.isDeletedResurrection(
                    tombstone.toString(), extra,
                ) ||
                before in sentVariants ||
                sentVariants.any {
                    before.startsWith(it) ||
                        it.startsWith(before) ||
                        it.startsWith(extra.trim()) ||
                        extra.trim().startsWith(it)
                } ||
                (editorSelStart >= 0 &&
                    before.length > editorSelStart + 2)
            if (!resurrect && extra.trim().isNotEmpty() &&
                now - lastBackspaceAtMs >= 700
            ) {
                cancelCommitGuards()
                journalBase = before.takeLast(48)
                return false
            }
        }
        val garble = EditorCompat.isModelGarble(
            before, model,
        ) || EditorCompat.isRevertFormOf(before, model) ||
            (before.length >= 2 &&
                model.startsWith(before))
        if (!garble || before.length > model.length + 32) {
            return false
        }
        val key = before + "|" + model
        if (before == modelRepairKey) return false
        val sightingMs = if (appendProbeLagCount >= 1) {
            700L
        } else {
            150L
        }
        val immediate = composing.isEmpty() &&
            appendProbeLagCount == 0 &&
            probeReadLagCount == 0
        if (!immediate &&
            !(modelSighting == key &&
                now - modelSightingAtMs >= sightingMs)
        ) {
            if (modelSighting != key) {
                modelSighting = key
                modelSightingAtMs = now
            }
            scheduleGuardRecheck()
            return false
        }
        val baseAt = if (journalBase.isNullOrEmpty()) {
            -1
        } else {
            before.lastIndexOf(journalBase!!)
        }
        guardRepairAtMs = now
        if (baseAt > 0) {
            repairDeleteText(
                ic, before.substring(baseAt), "",
            )
        } else {
            repairDeleteText(ic, before, "")
        }
        recordOwnEcho(journalPart.length)
        recordOwnEcho(
            journalPart.length + composedText().length,
        )
        if (journalPart.isNotEmpty()) {
            ic.commitText(journalPart, 1)
        }
        if (composedText().isNotEmpty()) {
            ic.setComposingText(composedText(), 1)
        }
        if (composing.isNotEmpty()) {
            composingRewriteMode = true
            composingCommittedText = composedText()
            composingRegionStart = journalPart.length +
                maxOf(0, baseAt)
        }
        modelRepairs++
        modelRepairKey = before
        modelSighting = ""
        guardRepairAtMs = System.currentTimeMillis()
        scheduleGuardRecheck()
        return true
    }

    private fun schedulePendingClear() {
        val oldModel = editGuard?.let {
            it.prefix + commitJournal.toString() +
                composedText() + it.tail
        } ?: ((journalBase ?: "") +
            commitJournal.toString() + composedText())
        if (oldModel.isBlank()) return
        val oldJournalLen = commitJournal.length
        val oldJournal = commitJournal.toString()
        val gen = ++pendingClearGen
        val guardGen = guardRecheckGen
        mainHandler.postDelayed(
            {
                if (gen != pendingClearGen) {
                    return@postDelayed
                }
                if (guardGen != guardRecheckGen) {
                    return@postDelayed
                }
                if (!commitJournal.toString()
                        .startsWith(oldJournal)
                ) {
                    return@postDelayed
                }
                val ic = currentInputConnection
                    ?: return@postDelayed
                val editorNow = (readTextBeforeCursor(
                    ic, 4096,
                ) ?: "") + (ic.getTextAfterCursor(
                    4096, 0,
                )?.toString() ?: "")
                if (editorNow == oldModel ||
                    editorNow.startsWith(oldModel) ||
                    (oldModel.trimEnd().isNotEmpty() &&
                        editorNow.startsWith(
                            oldModel.trimEnd(),
                        ))
                ) {
                    return@postDelayed
                }
                // Token dang mo luc hen co the bien doi sau
                // do (em d -> em da) nen editor khong con
                // tien to oldModel du o chua tung bi xoa
                // that: editor khop model hien tai (dang bat
                // kip, dung bang, hoac da go tiep sau model)
                // thi khong co bang chung gui/xoa o, tuyet
                // doi khong cat journal theo do dai cu (mat
                // em trong em da mail, send2 APPLY_DELAY
                // v7.12). Gui that + go tin moi: editor chi
                // bang phan journal sau oldJournal, khong
                // khop model day du, nen van tach o duoi.
                val currentModel = editGuard?.let {
                    it.prefix + commitJournal.toString() +
                        composedText() + it.tail
                } ?: ((journalBase ?: "") +
                    commitJournal.toString() + composedText())
                if (editorNow.isNotEmpty() &&
                    currentModel.isNotEmpty() &&
                    (currentModel.startsWith(editorNow) ||
                        editorNow.startsWith(currentModel) ||
                        (currentModel.trimEnd().isNotEmpty() &&
                            editorNow.startsWith(
                                currentModel.trimEnd(),
                            )) ||
                        EditorCompat.isRevertFormOf(
                            editorNow, currentModel,
                        ))
                ) {
                    return@postDelayed
                }
                val stillClear = editorNow.isEmpty() ||
                    editorNow in sentVariants ||
                    (editorNow.length <= oldModel.length &&
                        EditorCompat.isRevertFormOf(
                            editorNow, oldModel,
                        ))
                if (!stillClear &&
                    commitJournal.length <= oldJournalLen &&
                    composing.isEmpty()
                ) {
                    return@postDelayed
                }
                val newJournal = if (
                    commitJournal.length > oldJournalLen
                ) {
                    commitJournal.substring(oldJournalLen)
                } else {
                    ""
                }
                captureSentGuard(oldModel, force = true)
                cancelCommitGuards()
                if (newJournal.isNotEmpty()) {
                    commitJournal.append(newJournal)
                    journalBase = ""
                }
                scheduleGuardRecheck()
            },
            900L,
        )
    }

    private fun journalAnchor(): String? =
        journalBase?.let {
            (it + commitJournal.toString()).takeLast(48)
        }

    // Anchor token giua doan: prefix edit guard + journal
    // chen, khong phai journal cuoi doan/anh chup tre
    // (stale snapshot cuoi doan lam measuredRepair lech,
    // token chen bi finish giua chung thanh dax).
    private fun tokenAnchor(): String? = editGuard?.let {
        (it.prefix + commitJournal.toString()).takeLast(48)
    } ?: journalAnchor()

    private fun ensureJournalBase(
        anchor: String?,
        journalOffset: Int,
    ) {
        if (journalBase != null || anchor == null) return
        val prefix = commitJournal.substring(0, journalOffset)
        journalBase = if (prefix.isNotEmpty() &&
            anchor.endsWith(prefix)
        ) {
            anchor.dropLast(prefix.length)
        } else {
            anchor
        }
    }

    private fun recordDeleted(text: String) {
        if (text.isEmpty()) return
        val now = System.currentTimeMillis()
        if (now - tombstoneAtMs > 2500) tombstone.clear()
        tombstone.insert(0, text)
        if (tombstone.length > 128) {
            tombstone.delete(0, tombstone.length - 128)
        }
        tombstoneAtMs = now
        tombstoneSighting = ""
    }

    /** Cat tien to nhat ky truoc guard cu nhat khi dai:
     *  offset guard dich theo, dinh danh khong doi. Khong
     *  guard thi xoa han khi vuot tran. */
    private fun trimCommitJournal() {
        if (commitJournal.length <= 8192) return
        if (commitGuards.isEmpty()) {
            commitJournal.clear()
            journalBase = null
            return
        }
        val cut = commitGuards.minOf { it.journalOffset }
        if (cut <= 0) return
        journalBase = journalBase?.let {
            (it + commitJournal.substring(0, cut))
                .takeLast(48)
        }
        commitJournal.delete(0, cut)
        for (guard in commitGuards) {
            guard.journalOffset -= cut
        }
    }

    private fun cancelCommitGuards() {
        editGuard = null
        commitGuards.clear()
        commitJournal.clear()
        journalBase = null
        tombstone.clear()
        tombstoneSighting = ""
        guardChainGen++
        guardRecheckGen++
    }

    /** Editor async hoi sinh chu user vua xoa truoc/sau
     *  journal + token hien tai (kshop, kiem t, shop tr):
     *  xoa phan thua, dung lai dung journal. Lag doc/ap
     *  dung chi sua khi hai lan do on dinh 150ms. */
    private fun verifyTombstone(
        immediate: Boolean = false,
    ): Boolean {
        if (editGuard != null) return false
        if (tombstone.isEmpty()) return false
        val now = System.currentTimeMillis()
        // Dang xoa lien tuc + doc tre: phan chua xoa
        // trong editor trong nhu hoi sinh, sua ngay xep
        // delete+commit vao hang doi lam token sau chen
        // sau chu stale. Cho yen 250ms.
        if (probeReadLagCount >= 1 &&
            lastBackspaceAtMs > 0L &&
            now - lastBackspaceAtMs < 250
        ) {
            scheduleGuardRecheck(); return false
        }
        if (now - tombstoneAtMs > 2500) {
            tombstone.clear(); return false
        }
        val ic = currentInputConnection ?: return false
        if (ic.getTextAfterCursor(1, 0)?.toString()
                ?.isNotEmpty() == true
        ) {
            if (appendProbeLagCount >= 1 ||
                probeReadLagCount >= 1
            ) {
                scheduleGuardRecheck(); return false
            }
            tombstone.clear(); return false
        }
        val lagging = probeReadLagCount >= 2 ||
            appendProbeLagCount >= 1
        val expected = commitJournal.toString() +
            composedText()
        val base = journalBase ?: ""
        val window = base.length + tombstone.length +
            expected.length + 128
        val after = readTextBeforeCursor(ic, window)
            ?: return false
        if (base.isEmpty() && after.length >= window) {
            return false
        }
        val at = if (base.isEmpty()) {
            0
        } else {
            after.lastIndexOf(base, ignoreCase = true)
        }
        if (at < 0) return false
        val remainder = after.substring(at + base.length)
        if (remainder.equals(expected, ignoreCase = true)) {
            tombstoneSighting = ""
            return false
        }
        val core = expected.trimEnd(' ')
        val x = when {
            expected.isNotEmpty() && remainder.endsWith(
                expected, ignoreCase = true,
            ) -> remainder.dropLast(expected.length)
            core.isNotEmpty() && remainder.endsWith(
                core, ignoreCase = true,
            ) -> remainder.dropLast(core.length)
            expected.isNotEmpty() && remainder.startsWith(
                expected, ignoreCase = true,
            ) -> remainder.drop(expected.length)
            core.isNotEmpty() && remainder.startsWith(
                core, ignoreCase = true,
            ) -> remainder.drop(core.length)
            else -> {
                // Phan thua nam giua journal va token moi
                // (chao anh cookshop): diff tien to/hau to
                // chung, phan giua expected rong thi x la
                // phan hoi sinh.
                var pre = 0
                while (pre < minOf(
                        remainder.length, expected.length,
                    ) && remainder[pre].equals(
                        expected[pre], ignoreCase = true,
                    )
                ) {
                    pre++
                }
                var suf = 0
                while (suf < minOf(
                        remainder.length - pre,
                        expected.length - pre,
                    ) && remainder[
                        remainder.length - 1 - suf
                    ].equals(
                        expected[expected.length - 1 - suf],
                        ignoreCase = true,
                    )
                ) {
                    suf++
                }
                val expMid = expected.substring(
                    pre, expected.length - suf,
                )
                val mid = remainder.substring(
                    pre, remainder.length - suf,
                )
                if ((expMid.isEmpty() && pre + suf > 0) ||
                    (pre > 0 && mid.isNotEmpty() &&
                        EditorCompat.isDeletedResurrection(
                            tombstone.toString(), mid,
                        ))
                ) {
                    // Editor ghi de token moi bang dang
                    // cua chu vua xoa sau tien to journal
                    // chung (chao anh co thay shop): phan
                    // giua la hoi sinh, dung lai expected.
                    mid
                } else {
                    remainder
                }
            }
        }
        val deleted = tombstone.toString()
        val xIsResurrection =
            EditorCompat.isDeletedResurrection(deleted, x) ||
                (x.isNotEmpty() &&
                    deleted.contains(x, ignoreCase = true)) ||
                (x.length >= 2 && core.startsWith(
                    x, ignoreCase = true,
                )) ||
                // Trung lap mot ky tu dau token vua chot
                // (ccook): remainder = x + expected.
                (x.length == 1 && core.startsWith(
                    x, ignoreCase = true,
                ) && remainder.equals(
                    x + expected, ignoreCase = true,
                ))
        if (!xIsResurrection) return false
        val suffixProven = x.length >= 2 &&
            core.isNotEmpty() &&
            (remainder.endsWith(core, ignoreCase = true) ||
                remainder.startsWith(core, ignoreCase = true))
        // Ba lan do cung phan thua on dinh trong >=200ms
        // la chung minh hang doi editor da dung, sua ngay
        // khong cho 700ms (timer recheck co the bi gen
        // moi vo hieu hoa truoc khi sighting chin).
        val sightingStable = tombstoneSighting == x &&
            tombstoneSightingCount >= 3 &&
            now - tombstoneSightingAtMs >= 200
        if (lagging &&
            !(tombstoneSighting == x &&
                (now - tombstoneSightingAtMs >= 700 || sightingStable))
        ) {
            if (tombstoneSighting != x) {
                tombstoneSighting = x
                tombstoneSightingAtMs = now
                tombstoneSightingCount = 1
            } else {
                tombstoneSightingCount++
            }
            scheduleGuardRecheck()
            return false
        }
        if (!immediate && !suffixProven &&
            !(tombstoneSighting == x &&
                now - tombstoneSightingAtMs >= 150)
        ) {
            if (tombstoneSighting != x) {
                tombstoneSighting = x
                tombstoneSightingAtMs = now
            }
            scheduleGuardRecheck()
            return false
        }
        if (remainder.isNotEmpty()) {
            val (before, beforeWindow) = readSnapshot(
                ic,
                remainder.length +
                    EditorCompat.FALLBACK_CONTEXT_CHARS,
            )
            if (before?.endsWith(
                    remainder, ignoreCase = true,
                ) != true
            ) {
                return false
            }
            deleteBeforeCursorOrKeyEvents(
                ic, remainder.length,
                knownBefore = before,
                knownBeforeProvided = true,
            )
            if (EditorCompat.deleteAppliedVerdict(
                    before, remainder,
                    readTextBeforeCursor(ic, beforeWindow),
                    beforeWindow,
                ) == EditorCompat.AppliedVerdict.SWALLOWED
            ) {
                repeat(
                    if (appendProbeLagCount >= 1 ||
                        probeReadLagCount >= 1
                    ) {
                        0
                    } else {
                        remainder.length
                    },
                ) {
                    safeSendDownUpKeyEvents(
                        android.view.KeyEvent.KEYCODE_DEL,
                    )
                }
            }
        }
        if (expected.isNotEmpty()) {
            ic.commitText(expected, 1)
        }
        tombstoneSighting = ""
        guardRepairAtMs = now
        if (composing.isNotEmpty()) {
            composingRewriteMode = true
            composingCommittedText = composedText()
        }
        scheduleGuardRecheck()
        return true
    }

    private var guardChecksPending = false
    private var guardRecheckPending = false
    private var guardRecheckChain = 0
    private var guardRecheckJournalAtMs = -10000L
    private fun scheduleGuardChecks() {
        if (guardChecksPending) return
        guardChecksPending = true
        mainHandler.postDelayed(
            {
                guardChecksPending = false
                verifyLastCommitGuard()
                mainHandler.postDelayed(
                    { verifyLastCommitGuard() },
                    200L,
                )
            },
            120L,
        )
    }

    private fun scheduleGuardRecheck() {
        if (guardRecheckPending) return
        if (lastJournalAtMs != guardRecheckJournalAtMs) {
            guardRecheckJournalAtMs = lastJournalAtMs
            guardRecheckChain = 0
        }
        if (guardRecheckChain >= 60) return
        guardRecheckPending = true
        mainHandler.postDelayed(
            {
                guardRecheckPending = false
                guardRecheckChain++
                if (sentVariants.isNotEmpty() ||
                    editGuard != null ||
                    commitGuards.isNotEmpty() ||
                    tombstone.isNotEmpty() ||
                    commitJournal.isNotEmpty() ||
                    composing.isNotEmpty()
                ) {
                    verifyLastCommitGuard()
                }
            },
            250L,
        )
    }
    // v6.9 editor doc tre/ap dung tre: anh chup dong bo sau
    // setComposingText khong doi nhieu phim lien tiep. Lop
    // nay span composing van dung thu tu lenh, sua theo anh
    // chup cu moi la pha chu. Dem lag de commit/guard tin
    // span thay vi do theo anh chup chua cap nhat; verify
    // hai lan do on dinh van sua neu lech that con ton tai.
    private var probeReadLagCount = 0
    private var appendProbeLagCount = 0
    private var pendingEchoCheckedSelStart = Int.MIN_VALUE
    private var pendingEchoCheckedSelEnd = Int.MIN_VALUE

    /** Tran do dai duoi that hop ly cua token hien tai:
     *  dang dai nhat da gui (stage/previous/current) nhan
     *  ba cho duplicate burst, cong bien. */
    private fun measuredMaxTail(expected: String): Int {
        var longest = maxOf(
            expected.length, composingCommittedText.length,
            composing.length,
        )
        for (stage in pendingEchoStages) {
            longest = maxOf(
                longest, stage.composed.length,
                stage.raw.length,
            )
        }
        return longest * 3 + 16
    }

    /** Do duoi that cua token trong editor theo anchor.
     *  Doc cua so du chua anchor + duoi toi da, widen khi
     *  bao hoa ma chua phan quyet duoc. */
    private fun measureEditorTail(
        ic: android.view.inputmethod.InputConnection,
        expected: String,
    ): EditorCompat.MeasuredRepair =
        measureTailWithAnchor(ic, tokenContextAnchor, expected)

    private fun measureTailWithAnchor(
        ic: android.view.inputmethod.InputConnection,
        anchor: String?,
        expected: String,
    ): EditorCompat.MeasuredRepair {
        if (anchor == null) {
            return EditorCompat.MeasuredRepair(
                EditorCompat.MeasuredVerdict.UNKNOWN,
            )
        }
        val maxTail = measuredMaxTail(expected)
        var window = anchor.length + maxTail +
            EditorCompat.FALLBACK_CONTEXT_CHARS
        while (true) {
            val after = readTextBeforeCursor(ic, window)
                ?: return EditorCompat.MeasuredRepair(
                    EditorCompat.MeasuredVerdict.UNKNOWN,
                )
            val plan = EditorCompat.measuredRepair(
                anchor, expected, after, window, maxTail,
            )
            if (plan.verdict !=
                EditorCompat.MeasuredVerdict.UNKNOWN ||
                after.length < window ||
                window >= EditorCompat.MAX_SNAPSHOT_WINDOW
            ) {
                return plan
            }
            window = minOf(
                window * 2, EditorCompat.MAX_SNAPSHOT_WINDOW,
            )
        }
    }

    /** v6.9 vong 2 guard token vua chot: dinh danh duy
     *  nhat bang anchor + segment variant + journalRest +
     *  token hien tai (EditorCompat.guardPlan), khong
     *  lastIndexOf mo ho, khong sua chu user vua go khong
     *  thuoc tap dang hoan. Hai lan do on dinh nhu verify,
     *  bien chot goi immediate khi journalRest day du. */
    private fun verifyLastCommitGuard(
        immediate: Boolean = false,
    ): Boolean {
        if (verifySentGuard()) return true
        // Edit guard la mo hinh day du prefix+journal+
        // token+tail: commit guard/tombstone sua theo
        // anchor cuoi van ban se danh nhau voi mo hinh
        // khi editor revert/teleport giua doan.
        if (editGuard != null) return verifyEditGuard()
        if (verifyJournalModel()) return true
        // Sau con tro con chu khi dang go cuoi van ban =
        // nhay con tro giua doan (ke ca raw dang mo, echo
        // cham chua toi): chot giu chu tai cho, chup edit
        // guard theo intent, huy guard/journal cu.
        val icAfter = currentInputConnection
        if (editGuard == null &&
            icAfter != null &&
            icAfter.getTextAfterCursor(1, 0)?.toString()
                ?.isNotEmpty() == true
        ) {
            val intent = (journalBase ?: "") +
                commitJournal.toString() + composedText()
            val afterText = icAfter.getTextAfterCursor(
                4096, 0,
            )?.toString() ?: ""
            val beforeText =
                readTextBeforeCursor(icAfter, 4096) ?: ""
            var jumpPos = -1
            // Chia nguyen van ban intent tai con tro
            // (before + after == intent, con tro chua o
            // cuoi) la chung minh nhay con tro ke ca
            // raw rong sau on dinh/lag con dem: mo hinh
            // chia dung su that editor.
            if (intent.isNotEmpty() &&
                beforeText.length < intent.length &&
                beforeText + afterText == intent
            ) {
                jumpPos = beforeText.length
            } else if (intent.isNotEmpty() &&
                afterText.isNotEmpty() &&
                afterText.length <= intent.length &&
                intent.endsWith(afterText) &&
                beforeText == intent
            ) {
                // Doc tre: anh chup truoc con tro la
                // snapshot cuoi doan (before == intent)
                // trong khi sau con tro la hau to intent:
                // con tro da cham vao giua, diem chia suy
                // tu do dai hau to.
                jumpPos = intent.length - afterText.length
            } else if (lastKeyAfterEmpty == true &&
                (composing.isNotEmpty() ||
                    appendProbeLagCount == 0) &&
                intent.isNotEmpty() &&
                afterText.length >= 2
            ) {
                for (pos in 0 until intent.length) {
                    val tail = intent.substring(pos)
                    val boundary = pos == 0 ||
                        intent[pos - 1] in " \n.,!?;:"
                    if (!boundary && tail != afterText) {
                        continue
                    }
                    if (tail == afterText ||
                        (tail.startsWith(afterText) &&
                            beforeText ==
                            intent.substring(0, pos)) ||
                        (boundary &&
                            EditorCompat.isRevertFormOf(
                                afterText, tail,
                            ) &&
                            (beforeText ==
                                intent.substring(0, pos) ||
                                EditorCompat.isRevertFormOf(
                                    beforeText,
                                    intent.substring(0, pos),
                                )))
                    ) {
                        jumpPos = pos; break
                    }
                }
            }
            if (jumpPos >= 0) {
                val egJump = captureEditGuard(
                    jumpPos, forceIntent = true,
                )
                if (composing.isNotEmpty()) {
                    icAfter.finishComposingText()
                    composing.clear()
                    composingRegionStart = -1
                    composingCommittedText = ""
                    tokenContextAnchor = null
                    clearPendingEcho()
                }
                cancelCommitGuards()
                assignEditGuard(egJump)
                return false
            }
            if (commitGuards.isNotEmpty()) {
                val editorFull = beforeText + afterText
                if (intent.isNotEmpty() &&
                    (EditorCompat.isRevertFormOf(
                        editorFull, intent,
                    ) || EditorCompat.isModelGarble(
                        editorFull, intent,
                    ))
                ) {
                    scheduleGuardRecheck()
                    return false
                }
                cancelCommitGuards(); return false
            }
        }
        if (commitGuards.isEmpty()) {
            return verifyTombstone(immediate)
        }
        if (appendProbeLagCount >= 1) {
            return verifyTombstone(immediate)
        }
        lastGuardVerifyAtMs = System.currentTimeMillis()
        val now = System.currentTimeMillis()
        commitGuards.removeAll {
            now - it.atMs > 5000 ||
                commitJournal.length -
                (it.journalOffset + it.word.length) > 1024
        }
        if (commitGuards.isEmpty()) return false
        val ic = currentInputConnection ?: return false
        // Mot anh chup dung chung moi guard: echo tung phim
        // chi mot IPC doc, khong doc lai theo tung guard.
        val currentComposed = composedText()
        var window = currentComposed.length + 128
        for (guard in commitGuards) {
            val restLen = commitJournal.length -
                (guard.journalOffset + guard.word.length)
            window = maxOf(
                window,
                (guard.anchor?.length ?: 0) +
                    guard.word.length + restLen +
                    currentComposed.length + 128,
            )
        }
        var after: String? = null
        while (true) {
            after = readTextBeforeCursor(ic, window)
                ?: return false
            if (after.length < window ||
                window >= EditorCompat.MAX_SNAPSHOT_WINDOW
            ) {
                break
            }
            window = minOf(
                window * 2, EditorCompat.MAX_SNAPSHOT_WINDOW,
            )
        }
        // Duong nhanh honored: hau to editor khop dung
        // journal + token hien tai thi moi guard deu dung,
        // khong chay guardPlan tung guard moi echo.
        val expectedSuffix = commitJournal.toString() +
            currentComposed
        // After ngan hon journal ma la hau to cua journal
        // (lap tu bi snapshot cat con mot lan lap) la cut
        // chu, khong honored: chi honored khi editor chua
        // du journal + token hoac cua so bao hoa khop hau to.
        if (after != null && after.isNotEmpty() &&
            (after.endsWith(
                expectedSuffix, ignoreCase = true,
            ) || (after.length >= window &&
                expectedSuffix.endsWith(
                    after, ignoreCase = true,
                )))
        ) {
            return verifyTombstone(immediate)
        }
        // Mot guard sua mot luot: guard sau dung cung anh
        // chup truoc sua de sua tiep se xoa/commit chong
        // len van ban vua dung (chaof x4 thua chao). Luot
        // sau doc anh chup moi; tombstone chi khi khong
        // guard nao vua sua.
        for (guard in commitGuards.toList()) {
            if (verifyCommitGuard(
                    guard, immediate, after, window,
                )
            ) {
                return true
            }
        }
        return verifyTombstone(immediate)
    }

    private fun verifyCommitGuard(
        guard: CommitGuard,
        immediate: Boolean = false,
        afterIn: String? = null,
        windowIn: Int = 0,
    ): Boolean {
        var guardAnchor = guard.anchor ?: return false
        val guardWord = guard.word
        if (guardWord.isEmpty()) return false
        // Doc/ap dung tre (probeLag>=2): anh chup la trang
        // thai cu, lenh sua xep hang sau lenh chua ap dung
        // lam nhan doi; span dung thu tu lenh tu dung.
        if (appendProbeLagCount >= 1) return false
        val ic = currentInputConnection ?: return false
        val restStart = guard.journalOffset + guardWord.length
        if (restStart > commitJournal.length) return false
        val journalRest = commitJournal.substring(restStart)
        val laterSpans = commitGuards.filter {
            it.journalOffset > guard.journalOffset
        }.map {
            EditorCompat.GuardSpan(
                it.journalOffset - restStart, it.word,
                it.variants,
            )
        }
        val currentComposed = composedText()
        var window = if (windowIn > 0) {
            windowIn
        } else {
            guardAnchor.length + guardWord.length +
                journalRest.length + currentComposed.length +
                128
        }
        var after: String? = afterIn
        if (after == null) {
            while (true) {
                after = readTextBeforeCursor(ic, window)
                    ?: return false
                if (after.length < window ||
                    window >=
                    EditorCompat.MAX_SNAPSHOT_WINDOW
                ) {
                    break
                }
                window = minOf(
                    window * 2,
                    EditorCompat.MAX_SNAPSHOT_WINDOW,
                )
            }
        }
        var plan = EditorCompat.guardPlan(
            guardAnchor, guardWord, guard.variants,
            journalRest, laterSpans, currentComposed,
            measuredMaxTail(currentComposed), after, window,
            if (currentComposed.isEmpty()) {
                emptySet()
            } else {
                EditorCompat.revertVariants(
                    currentComposed, composing.toString(),
                    pendingEchoStages.map { it.composed },
                    (1..composing.length).map {
                        TelexEngine.compose(
                            composing.substring(0, it),
                        )
                    },
                )
            },
        )
        if (plan.verdict ==
            EditorCompat.GuardVerdict.UNKNOWN
        ) {
            // Anchor chup luc token bat dau co the chua
            // dang hoan cua word truoc (sẻrver) trong khi
            // editor da tu sua ve server: thu anchor suy
            // tu nhat ky commit truoc guard.
            val journalPrefix = commitJournal.substring(
                0, guard.journalOffset,
            )
            val effectiveAnchor = journalPrefix.takeLast(48)
            if (journalPrefix.isNotEmpty() &&
                effectiveAnchor != guardAnchor
            ) {
                val plan2 = EditorCompat.guardPlan(
                    effectiveAnchor, guardWord,
                    guard.variants, journalRest, laterSpans,
                    currentComposed,
                    measuredMaxTail(currentComposed),
                    after, window,
                    if (currentComposed.isEmpty()) {
                        emptySet()
                    } else {
                        EditorCompat.revertVariants(
                            currentComposed,
                            composing.toString(),
                            pendingEchoStages.map {
                                it.composed
                            },
                            (1..composing.length).map {
                                TelexEngine.compose(
                                    composing.substring(0, it),
                                )
                            },
                        )
                    },
                )
                if (plan2.verdict !=
                    EditorCompat.GuardVerdict.UNKNOWN
                ) {
                    plan = plan2
                    guardAnchor = effectiveAnchor
                }
            }
        }
        when (plan.verdict) {
            EditorCompat.GuardVerdict.HONORED -> {
                guard.sightingTail = ""
                return false
            }
            EditorCompat.GuardVerdict.UNKNOWN -> return false
            EditorCompat.GuardVerdict.REPAIR -> {}
        }
        if (guard.repairs >= 6) return false
        // Sua ngay khi token hien tai trong rest con nguyen
        // dang ky vong (hoac khong compose): dinh danh duy
        // nhat + rest khop journal + token nguyen chung
        // minh anh chup la hien tai, cho sighting 150ms chi
        // de editor xoa span composing lam nhan doi token
        // ke. Rest lech token hien tai moi can hai lan do.
        val restNow = if (plan.truncated) {
            journalRest + currentComposed
        } else {
            plan.tail.substring(plan.segment.length)
        }
        val remainderNow = if (restNow.length >=
            journalRest.length
        ) {
            restNow.substring(journalRest.length)
        } else {
            ""
        }
        // Cat hau to chi sua ngay khi hinh hoc chon chung
        // minh anh chup la van ban that truoc con tro
        // (selEnd == do dai anh chup chua bao hoa): doc tre
        // cho anh chup cu ma selEnd da di xa thi khong sua,
        // tranh xoa nham chu that o cuoi van ban.
        val truncatedProven = plan.truncated &&
            plan.truncatedMissing >= 2 &&
            appendProbeLagCount == 0 &&
            after != null && after.length < window &&
            editorSelEnd == after.length &&
            editorSelStart == editorSelEnd
        // Chi sua ngay khi rest quan sat du journalRest +
        // token hien tai nguyen dang va khong lag: corrected
        // tail/truncated suy luan tu anh chup cu (apply/
        // stale) sua ngay se nhan doi token ngan (9h30/aa).
        val currentIntact = truncatedProven ||
            (appendProbeLagCount == 0 &&
                restNow == journalRest + currentComposed)
        val sightingKey = plan.segment + "|" + plan.tail +
            "|" + journalRest + "|" + currentComposed
        val sightingMs = if (appendProbeLagCount >= 1) {
            700L
        } else {
            150L
        }
        if (!immediate && !currentIntact &&
            !(guard.sightingTail == sightingKey &&
                System.currentTimeMillis() -
                    guard.sightingAtMs >= sightingMs)
        ) {
            if (guard.sightingTail != sightingKey) {
                guard.sightingTail = sightingKey
                guard.sightingAtMs =
                    System.currentTimeMillis()
            }
            if (!guard.sightingPending) {
                guard.sightingPending = true
                mainHandler.postDelayed(
                    {
                        guard.sightingPending = false
                        verifyLastCommitGuard()
                    },
                    200L,
                )
            }
            return false
        }
        if (plan.segment == guardWord && !plan.truncated) {
            return false
        }
        val tail = plan.tail
        val rest = if (plan.truncated) {
            journalRest + currentComposed
        } else {
            tail.substring(plan.segment.length)
        }
        val corrected = plan.correctedTail ?: (guardWord + rest)
        if (tail.isNotEmpty()) {
            val (before, beforeWindow) = readSnapshot(
                ic,
                tail.length +
                    EditorCompat.FALLBACK_CONTEXT_CHARS,
            )
            if (before?.endsWith(
                    tail, ignoreCase = true,
                ) != true
            ) {
                return false
            }
            recordOwnEcho(
                maxOf(
                    0,
                    (before?.length ?: tail.length) -
                        tail.length,
                ),
            )
            guardRepairAtMs = System.currentTimeMillis()
            deleteBeforeCursorOrKeyEvents(
                ic, tail.length,
                knownBefore = before,
                knownBeforeProvided = true,
            )
            if (EditorCompat.deleteAppliedVerdict(
                    before, tail,
                    readTextBeforeCursor(ic, beforeWindow),
                    beforeWindow,
                ) == EditorCompat.AppliedVerdict.SWALLOWED
            ) {
                repeat(if (appendProbeLagCount >= 1 || probeReadLagCount >= 1) 0 else tail.length) {
                    safeSendDownUpKeyEvents(
                        android.view.KeyEvent.KEYCODE_DEL,
                    )
                }
            }
        }
        recordOwnEcho(modelCursorPos())
        recordOwnEcho(
            (journalBase?.length ?: 0) +
                guard.journalOffset + corrected.length,
        )
        if ((journalBase?.length ?: 0) +
            guard.journalOffset > 0
        ) {
            recordOwnEcho(
                (journalBase?.length ?: 0) +
                    guard.journalOffset,
            )
        }
        ic.commitText(corrected, 1)
        // Anchor guard sau chup luc segment con dang hoan
        // (mail anchor chua sẻer): cap nhat anchor theo
        // segment vua sua, khong thi guard sau UNKNOWN
        // vinh vien du segment cua no sua duoc.
        for (other in commitGuards) {
            val a = other.anchor ?: continue
            other.anchor = when {
                a.contains(guardAnchor + plan.segment) ->
                    a.replace(
                        guardAnchor + plan.segment,
                        guardAnchor + guardWord,
                    )
                plan.segment != guardWord &&
                    a.contains(plan.segment + " ") ->
                    a.replaceFirst(
                        plan.segment + " ",
                        guardWord + " ",
                    )
                else -> {
                    // Anchor chua dang hoan khac cua word
                    // (sẻer trong khi segment sua la
                    // sẻrver): thay variant + separator
                    // dai nhat trong anchor bang word.
                    val variant = guard.variants
                        .filter {
                            it != guardWord &&
                                a.contains(it + " ")
                        }
                        .maxByOrNull { it.length }
                    if (variant != null) {
                        a.replaceFirst(
                            variant + " ",
                            guardWord + " ",
                        )
                    } else {
                        a
                    }
                }
            }
        }
        guard.repairs++
        guard.sightingTail = ""
        guardRepairAtMs = System.currentTimeMillis()
        scheduleGuardRecheck()
        if (composing.isNotEmpty()) {
            composingRewriteMode = true
            composingCommittedText =
                if (plan.truncated) {
                    currentComposed
                } else if (rest.length >= journalRest.length) {
                    rest.substring(journalRest.length)
                } else {
                    currentComposed
                }
        }
        return true
    }

    /** Ghi stage composing hien tai vao lich su stage cua
     *  token (vong 4/5), khong trung stage lien truoc,
     *  tran 128 stage (token dai 65+ van du, bo stage cu
     *  nhat khi vuot tran de khong giu vo han). Vong 5 F4:
     *  ghi moi phim ke ca khi chua co pending (append
     *  sessionProven khong scheduleVerify): probe UNKNOWN
     *  len lich pending sau do van co lich su stage som
     *  (week ư/we/wee) de judge widen phan biet stale. */
    private fun recordPendingEchoStage(composed: String) {
        if (composed.isEmpty()) {
            return
        }
        val stage = EditorCompat.EchoStage(
            composing.toString(), composed,
        )
        if (pendingEchoStages.lastOrNull() == stage) return
        pendingEchoStages.add(stage)
        while (pendingEchoStages.size > 128) {
            pendingEchoStages.removeAt(0)
        }
    }

    /** Tuổi pending echo (ms), null khi không có pending. */
    private fun pendingEchoAgeMs(): Long? =
        if (pendingEchoComposed.isEmpty() || pendingEchoAtMs == 0L) {
            null
        } else {
            System.currentTimeMillis() - pendingEchoAtMs
        }

    /** Có văn bản trước vùng composing không: điểm đầu vùng
     *  đã học, hoặc ảnh chụp pending còn ngữ cảnh ngoài chữ
     *  âm tiết trước biến đổi. */
    private fun composingHasContext(): Boolean {
        if (composingRegionStart > 0) return true
        val snapshot = pendingEchoBeforeSnapshot ?: return false
        return snapshot.length > pendingEchoPrevious.length
    }

    /** Ngữ cảnh trước âm tiết pending đã mất khỏi editor
     *  chưa (gửi/xóa sạch), đọc ảnh chụp hiện tại cùng cửa
     *  sổ verifyPendingEcho. False = ngữ cảnh còn nguyên
     *  (editor controlled wipe/nhân đôi âm tiết, "afuck gà"
     *  -> "afuck "/"afuck gaga") hoặc không chứng minh được
     *  đã mất; syncActionOnSelection/Restart dùng cùng
     *  pending tươi để KEEP chờ verifyPendingEcho thay vì
     *  DISCARD mất chữ trước khi kiểm chứng echo. Ô trống
     *  chứng minh được vẫn DISCARD ở guard kể cả false. */
    private fun pendingContextGone(
        ic: android.view.inputmethod.InputConnection?,
    ): Boolean {
        if (ic == null || pendingEchoComposed.isEmpty()) {
            return false
        }
        // v6.6: doc lai dung cua so anh chup truoc, khong
        // phinh window: cua so phinh lam anh chup sau dai
        // hon ngu canh da chup bi cat dau, contextGone bao
        // mat ngu canh oan o prefix 65-68 ky tu (video
        // 29/12). Am tiet go them sau pending thi duoi van
        // nam trong cua so, ngu canh truot ra thi anh chup
        // bao hoa la khong gone.
        val window = pendingEchoWindow
        return EditorCompat.contextGone(
            pendingEchoBeforeSnapshot, pendingEchoPrevious,
            readTextBeforeCursor(ic, window), window,
        )
    }

    private fun schedulePendingEcho(
        previous: String,
        composed: String,
        beforeSnapshot: String?,
        window: Int,
    ) {
        // v6.8 F3: giu pending SOM NHAT chua kiem chung.
        // Go nhanh hon timer 70ms, phim bien doi/append sau
        // ghi de pending cu lam mat anh chup truoc bien doi
        // dau tien, verify chi doi chieu dang cuoi va editor
        // hoan dang giua khong ai sua toi space. Verify doi
        // chieu composedText() hien tai (ke ca append sau
        // pending) voi ngu canh som nhat; timer dat lai 70ms
        // sau phim moi nhat, tuoi pending giu nguyen de phan
        // biet gui/xoa that voi wipe controlled.
        if (pendingEchoComposed.isEmpty()) {
            pendingEchoPrevious = previous
            pendingEchoComposed = composed
            pendingEchoBeforeSnapshot = beforeSnapshot
            pendingEchoWindow = window
            pendingEchoAtMs = System.currentTimeMillis()
            // Vong 5 F4: lich su stage ghi moi phim tu dau
            // token giu nguyen khi pending mo muon (probe
            // UNKNOWN append sessionProven); chi seed stage
            // truoc pending khi lich su chua co stage cua
            // token nay.
            val hasTokenStages = pendingEchoStages.any {
                it.composed == composed ||
                    it.composed == previous
            }
            if (!hasTokenStages) {
                pendingEchoStages.clear()
                if (previous.isNotEmpty()) {
                    // Stage truoc pending: raw bo phim cuoi
                    // (phim bien doi/append vua bam).
                    pendingEchoStages.add(
                        EditorCompat.EchoStage(
                            composing.toString().dropLast(1),
                            previous,
                        ),
                    )
                }
            }
        }
        recordPendingEchoStage(composed)
        pendingEchoSelectionChecked = false
        mainHandler.removeCallbacks(pendingEchoRunnable)
        mainHandler.postDelayed(pendingEchoRunnable, 70L)
    }

    /** Cham pending echo hai pha (vong 4): cua so hep cua
     *  pending som nhat truoc (65, re tren duong echo moi
     *  phim); UNKNOWN (vong 5: ke ca anh hep chua bao hoa,
     *  probe append sessionProven) moi doc lai cua so
     *  adaptive rong hon (theo con tro/
     *  nhan doi, tran 16k) va cham lai voi beforeWindow
     *  hep giu nguyen dau bao hoa chup. Ngu canh lap dai
     *  hon cua so hep cho anh chup honored/ket/duplicate
     *  giong het, cua so rong phan biet duoc ma khong bat
     *  moi echo doc ca van ban dai. */
    private fun judgePendingEchoAdaptive(
        ic: android.view.inputmethod.InputConnection,
        current: String,
        afterNarrow: String?,
    ): Triple<EditorCompat.TransformJudgement, String?, Int> {
        val window = pendingEchoWindow
        val judged = EditorCompat.judgeEcho(
            pendingEchoBeforeSnapshot, pendingEchoPrevious,
            pendingEchoComposed, current, afterNarrow, window,
            beforeWindow = window,
            stageHistory = pendingEchoStages.toList(),
        )
        // Vong 5 F4: UNKNOWN thi widen ke ca anh hep chua
        // bao hoa (probe append sessionProven judge UNKNOWN
        // o cua so hep, khong pending/widen/history thi ket
        // vinh vien). Chi doc wide khi UNKNOWN, chi phi IPC
        // khong vao duong echo thuong.
        if (judged.verdict !=
            EditorCompat.SnapshotVerdict.UNKNOWN ||
            afterNarrow == null || window <= 0 ||
            window >= EditorCompat.MAX_SNAPSHOT_WINDOW
        ) {
            return Triple(judged, afterNarrow, window)
        }
        val (afterWide, verifyWindow) =
            readSnapshot(ic, window * 2)
        if (afterWide == null || verifyWindow <= window) {
            return Triple(judged, afterNarrow, window)
        }
        val judgedWide = EditorCompat.judgeEcho(
            pendingEchoBeforeSnapshot, pendingEchoPrevious,
            pendingEchoComposed, current, afterWide,
            verifyWindow,
            beforeWindow = window,
            stageHistory = pendingEchoStages.toList(),
        )
        return Triple(judgedWide, afterWide, verifyWindow)
    }

    /**
     * Kiem lai bien doi dau dang cho echo. Tra true khi da
     * chung minh editor hoan/nhan doi va da chuyen viet-lai
     * (chu hien tai da duoc viet lai dung trong editor).
     * HONORED/UNKNOWN giu pending de kiem lan cuoi truoc
     * khi chot, khong viet-lai mu khi khong doc duoc.
     */
    private fun verifyPendingEcho(
        fromSelection: Boolean,
        immediate: Boolean = false,
    ): Boolean {
        if (composing.isEmpty()) {
            return false
        }
        // Guard token da chot kiem cung echo/timer token
        // hien tai: editor hoan chu sau space bi bat o day
        // ke ca khi timer guard 120/320 da qua (delay 300+).
        // Mot anh chup dung chung moi guard trong
        // verifyLastCommitGuard nen echo tung phim chi
        // them mot IPC doc; hoan chu phai bat ngay truoc
        // khi span token ke mat lam nhan doi chu.
        verifyLastCommitGuard()
        if (pendingEchoComposed.isEmpty() &&
            !composingRewriteMode
        ) {
            return false
        }
        if (fromSelection) {
            // v6.9: echo dau tien co the toi truoc khi editor
            // controlled hoan chu, echo sau mang hinh hoc
            // chon khac phai duoc kiem lai; chi bo qua echo
            // trung hinh hoc da kiem.
            if (pendingEchoSelectionChecked &&
                pendingEchoCheckedSelStart == editorSelStart &&
                pendingEchoCheckedSelEnd == editorSelEnd
            ) {
                return false
            }
            pendingEchoSelectionChecked = true
            pendingEchoCheckedSelStart = editorSelStart
            pendingEchoCheckedSelEnd = editorSelEnd
        }
        val ic = currentInputConnection ?: return false
        val current = composedText()
        // v6.9: do duoi that theo anchor truoc khi doan
        // stale bang judge. REPAIR la bang chung editor
        // lech compose(raw): chuyen viet-lai xoa dung duoi
        // do duoc. HONORED giu pending cho echo/commit sau
        // (hoan muon van bi bat o lan kiem ke). UNKNOWN moi
        // fallback judge snapshot cu.
        val measured = measureEditorTail(ic, current)
        if (measured.verdict ==
            EditorCompat.MeasuredVerdict.REPAIR &&
            measured.actualTail.isEmpty() &&
            tokenContextAnchor.isNullOrEmpty() &&
            probeReadLagCount == 0 &&
            editorEmptyState(ic) == true
        ) {
            if (recentDeleteToken()) return false
            // O trong chung minh duoc la gui/xoa, khong sua
            // hoi am tiet vao o trong (v6.2).
            discardComposingFromEditor()
            return true
        }
        if (measured.verdict ==
            EditorCompat.MeasuredVerdict.REPAIR
        ) {
            if (consecutiveMeasuredRepairs >= 3) {
                return false
            }
            // appendLag>=2: anh chup tre (apply-delay/
            // stale) ke ca hinh hoc chon cung tre theo.
            // Tin span/lenh da xep hang dung thu tu, sua
            // theo duoi cu gay nhan doi. Revert dong bo
            // appendLag=0 nen van sua binh thuong.
            if (appendProbeLagCount >= 1) {
                return false
            }
            if (!immediate &&
                (repairSightingExpected != current ||
                    repairSightingTail != measured.actualTail ||
                    System.currentTimeMillis() -
                        repairSightingAtMs < 150)
            ) {
                if (repairSightingExpected == current &&
                    repairSightingTail == measured.actualTail
                ) {
                    repairSightingStage++
                } else {
                    repairSightingStage = 1
                }
                if (repairSightingExpected != current ||
                    repairSightingTail != measured.actualTail
                ) {
                    repairSightingAtMs =
                        System.currentTimeMillis()
                }
                repairSightingExpected = current
                repairSightingTail = measured.actualTail
                val gen = ++pendingEchoTimerGen
                mainHandler.postDelayed(
                    {
                        if (gen == pendingEchoTimerGen) {
                            verifyPendingEcho(false)
                        }
                    },
                    200L,
                )
                return false
            }
            repairSightingExpected = ""
            repairSightingTail = ""
            repairSightingStage = 0
            consecutiveMeasuredRepairs++
            composingRewriteMode = true
            composingCommittedText = measured.actualTail
            clearPendingEcho()
            rewriteComposingInEditor(ic, current)
            return true
        }
        if (measured.verdict ==
            EditorCompat.MeasuredVerdict.HONORED
        ) {
            if (composingRewriteMode) {
                // Duoi do that da dung: het pending, echo sau
                // lech lai thi onUpdateSelection do tiep.
                composingCommittedText = current
                clearPendingEcho()
            }
            return false
        }
        if (composingRewriteMode) {
            // Rewrite mode UNKNOWN: khong doan stale bang
            // judge, cho echo/phim sau do lai.
            return false
        }
        val window = pendingEchoWindow
        val afterNarrow = readTextBeforeCursor(ic, window)
        if (afterNarrow != null && afterNarrow.isEmpty() &&
            probeReadLagCount == 0 &&
            editorEmptyState(ic) == true
        ) {
            // v6.2: o trong chung minh duoc sau bien doi la
            // app gui/xoa (ke ca am tiet mot minh trong
            // 180ms): discard buffer, khong viet-lai hoi chu
            // cu vao o trong. Wipe co ngu canh o chua trong
            // khong vao day.
            if (recentDeleteToken()) return false
            discardComposingFromEditor()
            return true
        }
        if (tokenContextAnchor != null) {
            // v6.9 anchor co ma do UNKNOWN (doc tre/bao hoa/
            // ngu canh lap mo ho): giu pending cho echo/
            // commit do lai, khong doan stale bang judge
            // nang va khong sua mu. Judge chi con la fallback
            // khi khong chup duoc anchor luc dau token.
            return false
        }
        val (judged, after, verifyWindow) =
            judgePendingEchoAdaptive(ic, current, afterNarrow)
        if (judged.verdict !=
            EditorCompat.SnapshotVerdict.DISCARDED
        ) {
            // v6.1: ngu canh truoc am tiet da mat khoi editor
            // (app gui/xoa sach ca phan da chot) thi buffer
            // xoa theo, khong giu pending de phim/timer sau
            // viet lai chu cu vao o trong. Tra true de caller
            // dang chot (space/finish) biet buffer da discard,
            // khong commit dang chot da chup truoc do.
            if (probeReadLagCount == 0 &&
                EditorCompat.contextGone(
                    pendingEchoBeforeSnapshot,
                    pendingEchoPrevious, after, verifyWindow,
                )
            ) {
                if (recentDeleteToken()) return false
                discardComposingFromEditor()
                return true
            }
            return false
        }
        if (appendProbeLagCount >= 1) return false
        composingRewriteMode = true
        composingCommittedText = judged.staleInEditor
        clearPendingEcho()
        rewriteComposingInEditor(ic, current)
        return true
    }
    // Danh tính ô nhập lần start gần nhất để phân biệt
    // restartInput cùng ô (GeckoView/trình duyệt restart khi
    // ngữ cảnh nhập đổi, giữ buffer composing) với đổi ô thật
    // (chốt buffer): định danh mạnh fieldId/fieldName khi app
    // khai, còn lại chỉ là dấu hiệu yếu phải kiểm chứng chữ
    // trong editor, xem EditorFieldPolicy. Không vá riêng app.
    private var lastEditorIdentity: EditorFieldPolicy.FieldIdentity? = null
    // Vùng chọn hiện tại trong editor theo onUpdateSelection
    // (-1 = chưa biết). v3.8: bôi đen rồi ấn phím xóa phải xóa
    // đúng vùng chọn; bản cũ onBackspace không hề hỏi vùng chọn,
    // chỉ deleteSurroundingText trước con trỏ — chọn tất cả thì
    // văn bản trước vùng chọn rỗng nên xóa không ăn gì (video
    // user 22:21 18/12 trên Telegram), chọn giữa văn bản thì xóa
    // nhầm ký tự trước vùng chọn. Theo dõi vùng chọn ở đây để
    // app nào getSelectedText trả null vẫn xóa được, và vùng
    // chọn rỗng đã biết thì không tốn IPC mỗi lần ấn xóa.
    private var editorSelStart = -1
    private var editorSelEnd = -1
    // Shift 3 trạng thái như Gboard: tắt / hoa 1 chữ / khóa hoa (double-tap).
    private enum class ShiftState { OFF, ONCE, LOCKED }
    private var shiftState = ShiftState.OFF
    private val shiftOn: Boolean get() = shiftState != ShiftState.OFF
    private var lastShiftTapMs = 0L
    private var symbolMode = false
    private var lastSpaceMs = 0L
    // Khoảng trắng vừa tự thêm sau dấu câu (hoặc double-space ra ". "):
    // bấm space ngay sau đó thì nuốt, không tạo khoảng trắng thứ hai.
    // Cờ bị xóa khi gõ phím khác/xóa/Enter/đổi field/ẩn bàn phím, và
    // onSpace còn kiểm tra văn bản trước con trỏ thật sự kết thúc bằng
    // dấu câu + khoảng trắng mới nuốt (không nuốt space hợp lệ khác).
    private var autoSpacePending = false
    private var autoSpaceAtMs = 0L

    private fun markAutoSpace() {
        autoSpacePending = true
        autoSpaceAtMs = System.currentTimeMillis()
    }

    private fun clearAutoSpace() {
        autoSpacePending = false
    }

    // --- View (dựng 1 lần, dùng lại) ---
    private var rootView: FrameLayout? = null
    // v2.6: toàn bộ bàn phím + thanh gợi ý/toolbar + preview là MỘT
    // custom view Canvas (KeyboardCanvasView), không cây Button.
    private lateinit var keyboardContainer: KeyboardCanvasView
    private lateinit var stickerPanel: View
    private lateinit var stickerGrid: RecyclerView
    private lateinit var searchRow: View
    private lateinit var queryView: TextView
    private lateinit var klipyStatus: TextView
    private lateinit var tabBundled: Button
    private lateinit var tabEmoji: Button
    private lateinit var tabMine: Button
    private lateinit var tabKlipy: Button
    // Panel biểu cảm mặc định kiểu Gboard (v2.8)
    private var emojiContainer: View? = null
    private var emojiGrid: RecyclerView? = null
    private var emojiCategoryRow: LinearLayout? = null
    private var emojiCategoryDeleteBtn: Button? = null
    private var emojiSectionTitle: TextView? = null
    private var emojiSuggestStatus: TextView? = null
    private var emojiSuggestGrid: RecyclerView? = null
    private var emojiSuggestContainer: View? = null
    private var emojiSuggestClose: Button? = null
    private var emojiSuggestDivider: View? = null
    private var panelDivider: View? = null
    private var stickerArea: View? = null
    private var panelCreateBtn: Button? = null
    private var mineEmptyText: TextView? = null
    // Chip nhóm đã dựng cho bộ sticker nào (v2.9: đổi tab không
    // dựng lại hàng chip + lọc lại 255 sticker mỗi lần).
    private var builtGroupSignature: String? = null
    private var filteredCacheItems: List<StickerAdapter.Item>? = null
    private val filteredBundledCache =
        mutableMapOf<String, List<StickerAdapter.Item>>()
    // v3.7 chống lag chuyển tab: lọc Của tôi cache như tab
    // Sticker, hàng chip hai tab giữ lại để gắn lại thay vì dựng
    // mới ~23 Button + drawable mỗi lần chuyển, tập nhóm hiện diện
    // cache theo danh tính danh sách (không quét 1.631+348 mục
    // tính bộ mỗi lần chuyển), vị trí cuộn nhớ riêng từng
    // tab, hâm nóng tab còn lại sau khi tab hiện tại đã vẽ.
    private var filteredMineCacheItems: List<StickerAdapter.Item>? = null
    private val filteredMineCache =
        mutableMapOf<String, List<StickerAdapter.Item>>()
    private val chipRowCache =
        mutableMapOf<String, List<Pair<Button, String>>>()
    // Tập nhóm hiện diện cache riêng từng tab (bundled/mine) như
    // hàng chip: một ô cache dùng chung bị tab kia ghi đè nên
    // chuyển bundled->mine->bundled vẫn quét lại bộ 1.631 /
    // mineGroupOf 348 mục mỗi lần.
    private val chipPresentCacheByKind =
        mutableMapOf<
            String,
            Pair<List<StickerAdapter.Item>, Set<String>>,
            >()
    private val packScrollPositions =
        mutableMapOf<String, Pair<Int, Int>>()
    @Volatile
    private var mineCacheSignature: String? = null
    @Volatile
    private var mineLoadInFlight = false
    @Volatile
    private var bundledLoadInFlight = false
    // Tab mà lưới sticker đang thật sự hiển thị (khác currentPack
    // trong lúc tab mới còn nạp nền): quyết định khôi phục cuộn.
    private var displayedStickerPack: String? = null
    private val warmOtherTabRunnable = Runnable { warmOtherStickerTab() }
    private var emojiAdapter: EmojiAdapter? = null
    private var emojiSuggestAdapter: StickerAdapter? = null
    private var currentEmojiCategory = "smileys"
    private val emojiCategoryButtons = mutableListOf<Pair<Button, String>>()
    private var emojiSuggestSeq = 0
    // v3.9: emoji vừa ấn để gợi ý sticker (ảnh user 23:09
    // 18/12: gửi sticker gợi ý xong emoji vẫn nằm ô nhập phải
    // xóa tay). Ghi đúng emoji + thế hệ ô nhập + vị trí con trỏ
    // ngay sau emoji; gửi sticker từ dải gợi ý thành công mới
    // xóa đúng khoảng đó, không xóa chữ khác (xem
    // deleteEmojiTrigger). cursorAfter = -1 khi không biết vị
    // trí chắc chắn: thà giữ emoji còn hơn xóa nhầm.
    private data class EmojiTrigger(
        val emoji: String,
        val generation: Int,
        val cursorAfter: Int,
    )
    private var pendingEmojiTrigger: EmojiTrigger? = null
    private var groupChipsScroll: View? = null
    private var groupChipsContainer: LinearLayout? = null
    // v4.4: lựa chọn nhóm cha/bộ con ở currentParentId/
    // currentPackId (catalog hợp nhất), không còn lọc riêng
    // từng tab như v4.0-v4.3.
    private var mineGroupLabels: Map<String, String> = emptyMap()
    // v3.0 bổ sung: bộ sticker tải thêm đã cài (id -> tên) hiện
    // chip riêng trong tab Sticker; dấu hiệu tập bộ để bỏ cache
    // khi user vừa tải/xóa bộ trong app rồi quay lại bàn phím.
    @Volatile
    private var downloadedPackLabels: Map<String, String> = emptyMap()
    private var lastPacksSignature: String? = null
    private val groupChipButtons = mutableListOf<Pair<Button, String>>()
    // Giu tham chieu manh target Glide icon chip (v6.3):
    // CustomTarget khong gan view bi GC thi icon khong ve.
    private val chipIconTargets =
        mutableListOf<CustomTarget<Drawable>>()
    // Ghim bộ/nhóm sticker lên đầu hàng chip (v4.1, user 02:18
    // 19/12/2026): nhấn giữ chip tên bộ/nhóm để ghim/bỏ ghim,
    // chip ghim có dấu 📌 và đứng đầu hàng (ghim mới nhất trước
    // nhất, các ghim cũ giữ thứ tự tương đối). Danh sách ghim
    // lưu SharedPreferences nên nhớ qua khởi động lại/cập nhật
    // app; nạp lười lần đầu cần tới, sau đó bộ nhớ là nguồn sự
    // thật trong phiên (chỉ chính panel này ghi). null = chưa nạp.
    private var pinnedBundledGroups: List<String>? = null
    private var pinnedMineGroups: List<String>? = null

    // ---- Gom nhóm sticker hai tầng cha/con (v4.4 + v4.5) ----
    // Catalog hợp nhất mọi nguồn local (đóng gói + tải thêm +
    // import + tự tạo) nhưng một bộ logic chỉ hiện ở MỘT nơi
    // (v4.5): bộ có đóng gói/tải thêm ở tab Sticker (hàng cha
    // Ghim/Gần đây/Mèo/Chó/Meme/Cute/Thú/AI), bộ chỉ import/
    // tự tạo ở tab Của tôi. Cùng nhân vật gộp một bộ duy nhất
    // (Bubu, Mochi Peach gồm Peach Goma, Mofusand...), dedupe
    // hash + gần trùng ở tầng hiển thị (không xóa file gốc).
    // v6.4: hàng chip MỘT cấp phẳng (user: ấn Chó lại hiện
    // các loại chó, phiền): Ghim/Gần đây/nhóm chủ đề/từng bộ
    // cùng một hàng cuộn ngang, chọn chip nào lưới của mục
    // đó hiện ngay (nhóm = gộp mọi bộ trong nhóm). Không còn
    // drill-down cha -> con, không chip tìm kiếm bộ local.
    private data class LocalPack(
        val id: String,
        val label: String,
        val parentId: String,
        val sources: Set<StickerGroups.Source>,
        val sourceIds: Set<String>,
        val items: List<StickerAdapter.Item.FileItem>,
        val order: Int,
    )
    private var catalogPacks: List<LocalPack> = emptyList()
    private var catalogBundledRef: List<StickerAdapter.Item>? = null
    private var catalogMineRef: List<StickerAdapter.Item>? = null
    private var catalogDeduped = false
    @Volatile
    private var dedupeInFlight = false
    private var selectedParentId: String? = null
    private var selectedPackId: String? = null
    // Lựa chọn riêng từng tab (vòng tester v4.5): Sticker
    // (nhóm cha + bộ) và Của tôi (bộ import) nhớ độc lập,
    // chuyển tab/restart khôi phục đúng tab đó. null kèm cờ
    // loaded = chưa nạp từ prefs.
    private var bundledTabParentId: String? = null
    private var bundledTabPackId: String? = null
    private var mineTabPackId: String? = null
    private var tabSelectionsLoaded = false
    // Bản trùng bị dedupe loại -> bản giữ lại, để Gần đây
    // không hiện hai ô cùng hình (vòng tester v4.5).
    private var dedupeMergedInto: Map<String, String> =
        emptyMap()
    // Sticker dùng gần đây (v4.5): đường dẫn file vừa gửi,
    // mới nhất trước, nạp lười từ prefs rồi giữ trong bộ nhớ
    // như ghim; null = chưa nạp. Nhóm Gần đây ngay sau Ghim đầu hàng
    // tab Sticker hiện lưới này thay vì một bộ sticker.
    private var recentStickerPaths: List<String>? = null
    private var longPressPopup: PopupWindow? = null
    private val alternateButtons = mutableListOf<Button>()
    // Vị trí X thật của content popup ký tự phụ trên màn hình (sau khi
    // PopupWindow tự dịch vào trong ở mép màn hình), cập nhật trong
    // row.post{} sau show — không suy từ vị trí phím.
    private var alternatePopupContentX = 0f
    private var alternateLastRawX = 0f
    // Row popup ký tự phụ + bước ô thật (ô thu lại khi popup rộng hơn
    // màn hình) để alternateIndex/pickAlternate đọc vị trí content
    // đồng bộ, không phụ thuộc row.post{} đã chạy hay chưa.
    private var alternateRow: LinearLayout? = null
    private var alternateCellPx = 0f
    // --- Sticker ---
    private var currentPack = "bundled"
    private var klipyResults: List<KlipyClient.KlipyResult> = emptyList()
    // Đang tải/gửi 1 sticker KLIPY: bấm đúp trong lúc chờ không gửi trùng.
    private var klipySendInFlight = false
    // Chống bấm đúp sticker file local: gửi đồng bộ nên cờ in-flight
    // không đủ (tap thứ hai xếp hàng chạy sau tap đầu), dùng mốc thời
    // gian — cùng 1 file trong 600ms chỉ gửi 1 lần (vòng sửa 3).
    private var lastFileSendPath: String? = null
    private var lastFileSendAtMs = 0L
    private var imeMode = ImeMode.TEXT
    // Cache pack mèo có sẵn: mở panel lần sau không đọc đĩa lại.
    @Volatile
    private var bundledItemsCache: List<StickerAdapter.Item>? = null
    private val searchQuery = StringBuilder()
    // Buffer Telex đang gõ trong ô tìm KLIPY (sửa audit v2.5: ô tìm
    // không gõ được tiếng Việt có dấu, "mèo" thành "meof").
    private val searchComposing = StringBuilder()
    // Đuôi token dài literal trong ô tìm KLIPY, như composing chính.
    private var searchLiteralTailFromBackspace = false
    private var searchLiteralTail = false
        set(value) {
            field = value
            if (!value) {
                searchLiteralTailFromBackspace = false
                searchCancel.clearBoundary()
            }
        }
    private val searchCancel = ToneCancelSession()
    private var stickerAdapter: StickerAdapter? = null
    private var packLoadSeq = 0
    private var klipySearchSeq = 0
    // Cache pack "Của tôi": mở panel không đọc đĩa mỗi lần; vô hiệu
    // khi bàn phím hiện lại (user có thể vừa tạo sticker trong app)
    // và sau khi xóa sticker trong panel.
    @Volatile
    private var mineItemsCache: List<StickerAdapter.Item>? = null
    private var mineEmptyRow: View? = null
    // Gửi sticker file local đang chuẩn bị ở luồng nền: bấm đúp
    // trong lúc chờ không gửi trùng.
    private var fileSendInFlight = false

    // --- Hâm nóng cache GIF bản gửi 240px (v3.9 tốc độ gửi GIF) ---
    // Lỗi user báo: ấn GIF Capoo ở lưới chờ lâu mới gửi vì bản
    // 240px chỉ được resize lúc bấm (decode + tách nền + sửa
    // alpha + scale + quantize + encode LZW toàn bộ frame).
    // Nay lưới hiện/cuộn dừng/chạm xuống là GIF trong cửa sổ nhìn
    // thấy được chuẩn bị trước ở 1 worker ưu tiên nền, ghi vào
    // đúng cache gif-compact mà đường gửi dùng; bấm gửi trúng
    // cache thì commit gần như ngay. Hàng đợi thay theo cửa sổ
    // lưới hiện tại (cuộn/đổi tab/lọc chip), chạm xuống đưa GIF
    // đó lên đầu. Ẩn bàn phím/đổi về bàn phím chữ thì xóa hàng
    // đợi, không đốt CPU nền. GIF lỗi/chuẩn bị xong nhớ theo
    // đường dẫn trong phiên để không thử lại mỗi lần cuộn; đường
    // gửi bấm thật vẫn tự thử và báo lỗi rõ như cũ.
    private val gifPrewarmLock = Object()
    private val gifPrewarmQueue = ArrayDeque<File>()
    private val gifPrewarmQueued = HashSet<String>()
    private val gifPrewarmDone = HashSet<String>()
    private val gifPrewarmFailed = HashSet<String>()
    private var gifPrewarmEnabled = false
    private var gifPrewarmWorker: Thread? = null
    // Danh sách lưới sticker gần nhất đã submit: cuộn dừng hâm
    // nóng đúng cửa sổ đang nhìn, không cần adapter lộ items.
    private var lastStickerGridItems: List<StickerAdapter.Item> =
        emptyList()

    /** Resize GIF compact đang chạy: luồng khác chờ chung kết quả
     *  thay vì encode trùng cùng một file tranh CPU (v3.9). */
    private class CompactGifTask {
        val latch = CountDownLatch(1)
        @Volatile var result: File? = null
    }
    private val gifCompactInFlight =
        ConcurrentHashMap<String, CompactGifTask>()

    /**
     * Chế độ của input view — 1 enum duy nhất, không dùng boolean rời
     * rạc (theo FlorisBoard ImeUiMode). TEXT: bàn phím chữ. MEDIA:
     * panel sticker. SEARCH: đang gõ từ khóa tìm kiếm (bàn phím chữ
     * hiện lại dưới ô tìm). Đổi field / ẩn bàn phím thì reset về TEXT.
     */
    private enum class ImeMode { TEXT, MEDIA, SEARCH, CLIPBOARD, SETTINGS, TRANSLATE }

    private val prefs by lazy {
        getSharedPreferences(KeyboardSettings.PREFS_NAME, MODE_PRIVATE)
    }

    // Settings hiện tại, nạp lại mỗi lần bàn phím hiện (applySettings)
    // để đổi trong app rồi mở lại bàn phím là ăn ngay.
    private var settings: KeyboardSettings.Snapshot =
        KeyboardSettings.Snapshot()

    // Snapshot đã áp dụng lên view: applySettings() được gọi ở cả
    // onStartInputView lẫn onWindowShown mỗi lần mở bàn phím; nếu
    // snapshot không đổi thì bỏ qua toàn bộ việc dựng drawable/gán
    // layoutParams cho ~80 phím (v2.5).
    private var appliedSnapshot: KeyboardSettings.Snapshot? = null

    // Âm thanh phím: AudioManager + cờ hệ thống cache, không
    // getSystemService/truy vấn content provider mỗi phím.
    private var audioManager: AudioManager? = null
    // Rung phím v5.7: Vibrator + effect cache sẵn, không
    // getSystemService/cấp phát mỗi phím.
    private var vibrator: Vibrator? = null
    private var keyVibrationEffect: VibrationEffect? = null
    private var systemSoundOn = true
    private var systemSoundCheckedAtMs = 0L

    // Cache chuỗi đã compose: updateComposing + refreshSuggestions
    // dùng chung 1 lần TelexEngine.compose mỗi phím thay vì 2-3 lần.
    private var composedCacheRaw: String? = null
    private var composedCacheValue: String = ""
    private var composedCacheLiteralTail: Boolean = false
    private var composedCacheFromBackspace: Boolean = false
    private var composedCacheBoundary: Int = -1
    private var composedCachePrefixCommit: String = ""
    // v6.9: literalDisplay phu thuoc entries/proven cua phien
    // huy dau, cache cu chi khoa raw/boundary/prefixCommit
    // nen phien doi ma raw nguyen thi tra display cu.
    private var composedCacheSession: Int = 0

    // Từ đã học: cache bộ nhớ là nguồn sự thật (LearnedWordsState,
    // sửa B1 audit v2.5 — bản cũ refresh đọc prefs cũ revert cache,
    // từ vừa học mất). Refresh gợi ý chỉ đọc cache, không đọc prefs
    // mỗi phím; sync với prefs chỉ khi bàn phím hiện/settings đổi.
    private val learnedState = LearnedWordsState()
    private var learnedPersistPending = false

    // Settings đổi từ app (hoặc chính IME ghi prefs): listener đánh
    // dấu dirty, applySettings không nạp prefs lại khi không đổi.
    @Volatile
    private var settingsDirty = true
    private val prefsListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            settingsDirty = true
        }

    // Thế hệ field hiện tại + thứ tự phím xuống: chống residual
    // touch khi đổi field giữa cử chỉ và hoàn tác nhấn giữ sai khi
    // ngón thứ hai gõ chen (B7 audit v2.5).
    private var inputGeneration = 0
    private var keyDownSeq = 0

    // Space chờ chốt (B4): space xuống chưa commit ngay để vuốt
    // cursor/thả ngoài phím hủy được, nhưng phím kế tiếp xuống thì
    // flush space TRƯỚC phím đó — thứ tự a-space-b ra "a b".
    // Delete chờ xóa đầu (B1 v2.6-fix) đối xứng: lần xóa đầu trì
    // hoãn 100ms để nhận diện vuốt, nhưng phím kế tiếp xuống thì
    // flush lần xóa đó TRƯỚC phím kế — a-DEL-b ra "b", không còn
    // xóa mất "b" lúc thả DEL. Bất biến: tối đa 1 pending trong
    // hai cái (DEL xuống flush space, SPACE xuống flush delete);
    // seq ghi thứ tự xuống để flush đúng thứ tự kể cả khi bất
    // biến bị phá bởi đường vào lạ.
    private var pendingSpace = false
    private var pendingSpaceSeq = -1
    private var spaceOwnerPointerId = NO_POINTER
    private var delDownSeq = -1
    private var delOwnerPointerId = NO_POINTER
    private var delFlushedByRollover = false
    private var flushingPendingDelete = false

    // Shift ONCE do auto-cap tự bật (phân biệt Shift user tự bấm):
    // con trỏ nhảy khỏi đầu câu thì tự tắt lại.
    private var autoCapShift = false

    // Cache thanh gợi ý: chỉ vẽ lại strip khi nội dung thật sự đổi.
    private var lastSuggestionWords: List<String>? = null

    // Cache "clipboard có chữ": không gọi binder clipboard mỗi lần
    // refresh gợi ý; vô hiệu khi clip đổi/bàn phím hiện lại.
    private var clipHasTextCache: Boolean? = null

    // --- Clipboard lịch sử (v2.5) ---
    // Đồng bộ với Settings qua ClipboardSyncState (sửa B2 audit
    // v2.5: đoạn đã xóa/tắt trong Settings hiện lại từ bộ nhớ IME).
    private val clipboardSync = ClipboardSyncState()
    private var clipboardPanel: LinearLayout? = null
    private var clipboardList: RecyclerView? = null
    private var clipboardAdapter: ClipboardAdapter? = null
    private var clipboardEmptyView: TextView? = null
    private var clipboardClearAllBtn: Button? = null
    private var clipboardBackBtn: Button? = null
    private var clipboardTitleView: TextView? = null

    // --- Clipboard ảnh (v2.9 hoàn thiện) ---
    // Siêu dữ liệu nạp từ prefs mỗi lần mở panel/capture (không
    // nằm trên hot path phím); file ảnh ở filesDir/clipboard-images.
    private var clipboardImageHistory: ClipboardImageHistory? = null
    // Vòng 5 T3: guard capture trùng giữ trạng thái có thể nâng
    // cấp. Passive đang đọc (refresh=false) mà user copy lại thật
    // cùng ảnh (listener refresh=true) thì bản đọc đang chạy được
    // nâng refresh + mốc xóa + mốc thời gian của lần copy mới,
    // thay vì capture mới bị guard nuốt im lặng và mục sắp hết
    // hạn không được refresh.
    private class ImageCaptureState(
        @Volatile var refreshExisting: Boolean,
        @Volatile var deletedAfterSeq: Long,
        @Volatile var capturedAtMs: Long,
    )
    private val capturingImageKeys =
        mutableMapOf<String, ImageCaptureState>()
    // v3.3 (audit B1/B2): trạng thái đồng bộ clipboard hệ thống
    // -> lịch sử. Listener đăng ký bền suốt đời service; đồng bộ
    // thụ động khi cửa sổ hiện/bắt đầu nhập/mở panel bắt clip đã
    // copy trước khi listener kịp chạy hoặc khi IME chưa focus.
    // lastSeen/suppressed là HASH của clip cụ thể, lưu prefs (chỉ
    // hash, không nội dung) nên restart service/đổi bàn phím
    // không hồi sinh mục đã xóa/hết hạn, không nạp clip mật khẩu.
    // Suppression gắn theo clip: clip mới khác hash không bị chặn
    // bởi clip nhạy cảm trước, kể cả listener trúng race đọc rỗng.
    // pendingRefresh: listener thấy copy mới nhưng đọc rỗng thoáng
    // qua, retry passive được refresh mục copy lại. pendingBlocked:
    // copy trong field chặn nhưng chưa đọc được hash, retry đọc
    // được thì chặn đúng clip đó thay vì nạp.
    // Re-audit R1/R2: pending chỉ sống CLIPBOARD_PENDING_TTL_MS
    // kể từ sự kiện copy (mốc lưu prefs). Trong cửa sổ, pending
    // là bằng chứng copy thật vừa xảy ra: pendingRefresh không
    // kèm pendingBlocked + clip không nhạy cảm thì thắng
    // suppression cũ (copy lại đúng nội dung từng bị chặn ở nơi
    // thường, listener đọc rỗng, retry vẫn bắt). Quá cửa sổ,
    // pending hết hiệu lực: clip thường copy lúc đổi bàn phím
    // không bị pendingBlocked cũ khóa vô hạn, mục đã xóa không
    // bị pendingRefresh cũ hồi sinh. Đánh đổi có kiểm soát:
    // copy mật khẩu đọc rỗng mà hơn TTL sau mới đọc được lần
    // đầu ở field thường thì không còn dấu chặn (retry 150/650ms
    // + hiện bàn phím thường đọc được trong cửa sổ).
    private var clipboardListenerRegistered = false
    private var inputViewActive = false
    private var clipboardStateLoaded = false
    private var lastSeenClipKey: String? = null
    private var suppressedClipKey: String? = null
    private var clipboardPendingRefresh = false
    private var clipboardPendingBlocked = false
    private var clipboardPendingSinceMs = 0L
    // Re-audit R3: xóa một ảnh cụ thể chỉ hủy ghi async của
    // đúng ảnh đó, không giết ảnh khác đang đọc. Seq đơn điệu
    // trong service: capture ghi seq lúc bắt đầu, xóa ảnh ghi
    // seq lúc xóa theo hash nội dung; post bị hủy chỉ khi lần
    // xóa xảy ra sau khi capture bắt đầu (copy lại sau xóa là
    // capture mới, seq lớn hơn, vẫn ghi). Process chết thì
    // luồng đọc async cũng chết theo nên không cần lưu prefs.
    private var clipboardCaptureSeq = 0L
    private val deletedImageSeqByHash = mutableMapOf<String, Long>()
    // Re-audit vòng 4 S1/S3, vé thử lại ảnh duy nhất cho đúng
    // clipKey + mốc seq + thế hệ Xóa tất cả:
    // - S1 transient mà trong lúc đọc có lần xóa ảnh (chưa
    //   biết hash clip vì đọc hỏng): KHÔNG xóa lastSeen
    //   (passive thường sẽ hồi sinh ảnh vừa xóa nếu lần xóa
    //   là đúng ảnh đó), gắn vé. Passive dùng vé đọc lại:
    //   post kiểm hash thật với mốc seq cũ nên xóa đúng ảnh
    //   vẫn hủy, xóa ảnh khác thì ảnh vẫn vào.
    // - S3 post drop vì đang tắt: xóa lastSeen để bật lại
    //   passive nạp clip hiện tại, đồng thời gắn vé theo thế
    //   hệ hiện tại làm chốt: Xóa tất cả sau drop (thế hệ
    //   đổi) thì passive bật lại bị chặn, không hồi sinh.
    // Vé chỉ trong bộ nhớ: process chết ở S1 thì lastSeen còn
    // nguyên, không hồi sinh (chỉ mất lần thử lại); ở S3
    // lastSeen đã xóa trong prefs nên bật lại vẫn nạp.
    private var pendingImageRetryClipKey: String? = null
    private var pendingImageRetryBaselineSeq = 0L
    private var pendingImageRetryGeneration = -1L
    private var pendingImageRetryRefresh = false
    // Capture ảnh mới nhất (clipKey + seq) để finally/post của
    // bản đọc cũ bị thay thế (copy lại cùng ảnh) không xóa
    // lastSeen/gắn vé đè lên bản mới.
    private var latestImageCaptureClipKey: String? = null
    private var latestImageCaptureSeq = 0L
    private enum class ClipboardCaptureSource { LISTENER, PASSIVE }
    private val clipboardSyncRetryRunnable = Runnable {
        captureCurrentClip(ClipboardCaptureSource.PASSIVE)
    }

    private fun loadClipboardSyncState() {
        if (clipboardStateLoaded) return
        clipboardStateLoaded = true
        lastSeenClipKey = prefs.getString(
            KeyboardSettings.KEY_CLIPBOARD_LAST_SEEN_HASH, null,
        )
        suppressedClipKey = prefs.getString(
            KeyboardSettings.KEY_CLIPBOARD_SUPPRESSED_HASH, null,
        )
        clipboardPendingRefresh = prefs.getBoolean(
            KeyboardSettings.KEY_CLIPBOARD_PENDING_REFRESH, false,
        )
        clipboardPendingBlocked = prefs.getBoolean(
            KeyboardSettings.KEY_CLIPBOARD_PENDING_BLOCKED, false,
        )
        clipboardPendingSinceMs = prefs.getLong(
            KeyboardSettings.KEY_CLIPBOARD_PENDING_SINCE_MS, 0L,
        )
    }

    /**
     * Pending quá cửa sổ retry thì hết hiệu lực (R2). Đồng hồ
     * máy lùi (tuổi âm) không làm pending hết hiệu lực ngay
     * (vòng 4: pendingBlocked còn phải chặn clip mật khẩu đọc
     * rỗng): kẹp tuổi âm bằng cách neo lại mốc về hiện tại,
     * TTL tính tiếp từ đó nên pending cũng không khóa vô hạn
     * khi đồng hồ bị lùi xa.
     */
    private fun expireStaleClipboardPending() {
        if (!clipboardPendingRefresh && !clipboardPendingBlocked) {
            return
        }
        val now = System.currentTimeMillis()
        val age = now - clipboardPendingSinceMs
        when {
            clipboardPendingSinceMs <= 0L ||
                age > CLIPBOARD_PENDING_TTL_MS -> {
                clipboardPendingRefresh = false
                clipboardPendingBlocked = false
                clipboardPendingSinceMs = 0L
                persistClipboardSyncState()
            }
            age < 0L -> {
                clipboardPendingSinceMs = now
                persistClipboardSyncState()
            }
        }
    }

    /** Đánh dấu pending từ sự kiện copy thật đọc rỗng. */
    private fun markClipboardPending(fieldBlocked: Boolean) {
        clipboardPendingRefresh = true
        clipboardPendingBlocked = fieldBlocked
        clipboardPendingSinceMs = System.currentTimeMillis()
        persistClipboardSyncState()
    }

    private fun clearClipboardPending() {
        clipboardPendingRefresh = false
        clipboardPendingBlocked = false
        clipboardPendingSinceMs = 0L
    }

    /** Bỏ vé thử lại ảnh (S1/S3): copy thật mới, clip khác
     *  đã thay thế, clip bị chặn riêng tư, hoặc đã dùng xong. */
    private fun clearPendingImageRetry() {
        pendingImageRetryClipKey = null
        pendingImageRetryBaselineSeq = 0L
        pendingImageRetryGeneration = -1L
        pendingImageRetryRefresh = false
    }

    /** Gắn vé thử lại ảnh cho passive kế tiếp (S1/S3). */
    private fun armPendingImageRetry(
        clipKey: String,
        baselineSeq: Long,
        generation: Long,
        refreshExisting: Boolean,
    ) {
        pendingImageRetryClipKey = clipKey
        pendingImageRetryBaselineSeq = baselineSeq
        pendingImageRetryGeneration = generation
        pendingImageRetryRefresh = refreshExisting
    }

    private fun persistClipboardSyncState() {
        loadClipboardSyncState()
        val editor = prefs.edit()
        if (lastSeenClipKey == null) {
            editor.remove(
                KeyboardSettings.KEY_CLIPBOARD_LAST_SEEN_HASH,
            )
        } else {
            editor.putString(
                KeyboardSettings.KEY_CLIPBOARD_LAST_SEEN_HASH,
                lastSeenClipKey,
            )
        }
        if (suppressedClipKey == null) {
            editor.remove(
                KeyboardSettings.KEY_CLIPBOARD_SUPPRESSED_HASH,
            )
        } else {
            editor.putString(
                KeyboardSettings.KEY_CLIPBOARD_SUPPRESSED_HASH,
                suppressedClipKey,
            )
        }
        editor.putBoolean(
            KeyboardSettings.KEY_CLIPBOARD_PENDING_REFRESH,
            clipboardPendingRefresh,
        )
        editor.putBoolean(
            KeyboardSettings.KEY_CLIPBOARD_PENDING_BLOCKED,
            clipboardPendingBlocked,
        )
        editor.putLong(
            KeyboardSettings.KEY_CLIPBOARD_PENDING_SINCE_MS,
            clipboardPendingSinceMs,
        )
        // commit: dấu riêng tư/đã xóa phải sống qua process bị
        // giết ngay sau copy/xóa; chỉ chạy theo sự kiện copy,
        // không nằm trên hot path phím.
        editor.commit()
    }

    /** Thế hệ Xóa tất cả (B4/R3). */
    private fun clipboardGeneration(): Long = prefs.getLong(
        KeyboardSettings.KEY_CLIPBOARD_GENERATION, 0L,
    )

    /** Thế hệ tắt lịch sử, tách khỏi Xóa tất cả (R3). */
    private fun clipboardDisableGeneration(): Long =
        prefs.getLong(
            KeyboardSettings.KEY_CLIPBOARD_DISABLE_GENERATION, 0L,
        )

    /**
     * Xóa tất cả: hủy ghi ảnh async bắt đầu trước lần xóa,
     * kể cả bật/tắt sau đó (không hồi sinh mục vừa xóa).
     */
    private fun bumpClipboardGeneration() {
        prefs.edit().putLong(
            KeyboardSettings.KEY_CLIPBOARD_GENERATION,
            clipboardGeneration() + 1,
        ).commit()
        // Không bỏ vé thử lại ở đây: vé mang thế hệ cũ làm
        // chốt, passive kế tiếp thấy thế hệ đổi thì chặn clip
        // đó (S3 drop do tắt đã xóa lastSeen, Xóa tất cả sau
        // đó vẫn không hồi sinh). Xóa tất cả từ MainActivity
        // cũng đổi thế hệ trong prefs nên cùng đường chặn.
    }

    /**
     * Tắt lịch sử: ảnh async đang đọc không ghi khi còn tắt;
     * bật lại nhanh thì post thấy đã bật + thế hệ xóa không
     * đổi nên vẫn ghi clip hiện tại (R3, như passive bật lại).
     */
    private fun bumpClipboardDisableGeneration() {
        prefs.edit().putLong(
            KeyboardSettings.KEY_CLIPBOARD_DISABLE_GENERATION,
            clipboardDisableGeneration() + 1,
        ).commit()
    }

    // --- Cài đặt tại bàn phím + Dịch (v2.9 hoàn thiện) ---
    private var imeSettingsPanel: LinearLayout? = null
    private var imeSettingsBody: LinearLayout? = null
    // v3.9: cài đặt tại bàn phím chia tab từng phần như trong
    // app (giao diện/tiếng Việt/gợi ý/bàn phím/cập nhật), chỉ
    // hiện phần đang chọn thay vì một danh sách cuộn dài.
    private var imeSettingsSection: String = "appearance"
    private var translatePanel: LinearLayout? = null
    private var translateInputView: TextView? = null
    private var translateResultView: TextView? = null
    private var translateStatusView: TextView? = null
    private var translateChipsRow: LinearLayout? = null
    private val translateQuery = StringBuilder()
    private val translateComposing = StringBuilder()
    private var translateLiteralTailFromBackspace = false
    private var translateLiteralTail = false
        set(value) {
            field = value
            if (!value) {
                translateLiteralTailFromBackspace = false
                translateCancel.clearBoundary()
            }
        }
    private val translateCancel = ToneCancelSession()
    private var translateResult: String = ""
    // Input/ngôn ngữ mà translateResult thuộc về (audit cuối
    // v2.9): sửa/xóa chữ nguồn là bản dịch cũ bị vô hiệu ngay,
    // Chèn chỉ chèn bản khớp input hiện tại, không chèn bản cũ.
    private var translateResultForInput: String? = null
    private var translateResultForTarget: String? = null
    private var translateTarget: String = "en"
    private var translateSeq = 0
    private val translators = mutableMapOf<String, Translator>()
    private val translateDebounce = Runnable { runTranslate(auto = true) }
    private var imeWindowShown = false

    // Panel clipboard mở lâu: đoạn quá 1 giờ phải tự biến mất, không
    // dán được nữa (audit v2.5). Timer 30s chỉ chạy khi panel mở.
    private val clipboardExpiryRunnable = object : Runnable {
        override fun run() {
            if (imeMode != ImeMode.CLIPBOARD) return
            captureCurrentClip(ClipboardCaptureSource.PASSIVE)
            refreshClipboardPanel()
            mainHandler.postDelayed(this, 30_000L)
        }
    }

    private fun startClipboardExpiryTimer() {
        mainHandler.removeCallbacks(clipboardExpiryRunnable)
        mainHandler.postDelayed(clipboardExpiryRunnable, 30_000L)
    }

    private fun stopClipboardExpiryTimer() {
        mainHandler.removeCallbacks(clipboardExpiryRunnable)
    }

    /**
     * Nghe copy mới suốt đời service (v3.3). Bản cũ chỉ ghi khi
     * imeWindowShown=true: copy lúc bàn phím vừa ẩn để chọn chữ,
     * lúc mới chọn làm bàn phím mặc định, hoặc listener chạy trước
     * onWindowShown đều bị bỏ mất, trong khi dán hệ thống vẫn ra
     * nội dung. Android 10+ cho bàn phím mặc định đọc clipboard;
     * nếu lần đọc đầu bị chặn/chưa focus thì đồng bộ thụ động khi
     * cửa sổ hiện + retry ngắn bắt lại. Cổng riêng tư giữ nguyên:
     * tắt lịch sử, field mật khẩu/riêng tư đang active, clip nhạy
     * cảm đều không lưu.
     */
    private val clipChangedListener =
        ClipboardManager.OnPrimaryClipChangedListener {
            clipHasTextCache = null
            captureCurrentClip(ClipboardCaptureSource.LISTENER)
            scheduleClipboardSyncRetries()
        }

    private fun registerClipboardListener() {
        if (clipboardListenerRegistered) return
        val cm = getSystemService(Context.CLIPBOARD_SERVICE)
            as? ClipboardManager ?: return
        cm.addPrimaryClipChangedListener(clipChangedListener)
        clipboardListenerRegistered = true
    }

    private fun unregisterClipboardListener() {
        if (!clipboardListenerRegistered) return
        val cm = getSystemService(Context.CLIPBOARD_SERVICE)
            as? ClipboardManager
        cm?.removePrimaryClipChangedListener(clipChangedListener)
        clipboardListenerRegistered = false
    }

    /**
     * Retry đồng bộ thụ động sau 150/650ms: bắt race listener chạy
     * trước khi cửa sổ IME focus thật (primaryClip rỗng/bị chặn
     * thoáng qua) và race đổi bàn phím mặc định lần đầu. Cùng clip
     * đã xử lý thì lastSeenClipKey chặn ghi trùng/hồi sinh mục đã
     * xóa, nên retry không làm mới hạn mục cũ.
     */
    private fun scheduleClipboardSyncRetries() {
        mainHandler.removeCallbacks(clipboardSyncRetryRunnable)
        mainHandler.postDelayed(clipboardSyncRetryRunnable, 150L)
        mainHandler.postDelayed(clipboardSyncRetryRunnable, 650L)
    }

    // Vai trò màu phím cho nút panel/popup (phím bàn phím vẽ Canvas).
    private enum class KeyKind { NORMAL, FUNC, ENTER }
    // Trạng thái cử chỉ Delete/space/nhấn giữ ký tự phụ: trước v2.6
    // nằm trong closure từng Button, nay field dùng chung vì canvas
    // chỉ có 1 view (mỗi cử chỉ 1 pointer sở hữu tại một thời điểm
    // cho Delete/space/popup; rollover chữ thường không dùng các field này).
    private var delDownGeneration = -1
    private var spaceDownRawX = 0f
    private var spaceCursorSteps = 0
    private var spaceCursorMoved = false
    private var spaceDownGeneration = -1
    private var altActive = false
    private var altDownSeqSnapshot = -1
    private var altDownGenerationSnapshot = -1
    // View panel cần đổi màu theo theme.
    private var panelSearchBtn: Button? = null
    private var panelClearBtn: Button? = null
    private var panelBackBtn: Button? = null
    private var panelGetKeyBtn: Button? = null
    private var panelOpenAppBtn: Button? = null
    private var panelCreditView: TextView? = null

    companion object {
        /** Không ngón nào sở hữu cử chỉ Delete/space. */
        private const val NO_POINTER = -2

        /**
         * Cửa sổ sống của pending clipboard (R2): đủ cho retry
         * 150/650ms + race focus/đổi field nhanh, đủ ngắn để
         * pending cũ không khóa clip thường copy lúc đổi bàn
         * phím hay hồi sinh mục đã xóa.
         */
        private const val CLIPBOARD_PENDING_TTL_MS = 10_000L

        /** Giữ nút xóa đủ số lần lặp này thì chuyển sang xóa cả từ (như Gboard). */
        private const val WORD_DELETE_AFTER = 10

        /**
         * Trần buffer composing thô. Âm tiết Việt tối đa ~9 phím,
         * nhưng token Anh dài (accessibilities 15,
         * responsibilities 16, congratulations 15) phải đối chiếu
         * từ điển trên TOÀN token nên trần nâng 12 -> 48 (vòng sửa
         * 4, audit r3: trần 12 làm đuôi -tions thành -tión).
         * Compose/backspace vẫn O(n) với n <= 48, token literal
         * xóa thẳng ký tự cuối; vượt trần thì chốt phần đầu +
         * cờ đuôi literal, buffer không phình vô hạn.
         */
        private const val MAX_COMPOSING_RAW = 48
    }

    override fun onCreate() {
        super.onCreate()
        settings = KeyboardSettings.load(prefs)
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        audioManager =
            getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        registerClipboardListener()
        // Telex chỉ tiếng Việt, không từ điển Anh nên không còn
        // hâm nóng wordlist (bỏ hẳn 18/12/2026).
        // Hâm nóng ngoài main thread: sticker mèo có sẵn (mở panel
        // không chờ copy file), cache fold gợi ý, parse từ đã học,
        // nạp lịch sử clipboard (dọn đoạn hết hạn).
        Thread {
            StickerStore.getBundledStickers(this)
            SuggestionEngine.warmUp()
            syncLearnedFromPrefs()
            clipboardHistory()
        }.start()
    }

    override fun onDestroy() {
        unregisterClipboardListener()
        mainHandler.removeCallbacks(clipboardSyncRetryRunnable)
        prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        flushLearnedWords()
        for (translator in translators.values) {
            try {
                translator.close()
            } catch (e: Exception) {
                // Đóng lỗi thì thôi, service đang hủy.
            }
        }
        translators.clear()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ================= IME lifecycle =================

    override fun onCreateInputView(): View {
        rootView?.let { cached ->
            (cached.parent as? ViewGroup)?.removeView(cached)
            applySettings()
            return cached
        }
        val root = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setBackgroundColor(settings.palette.keyboardBg)
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        // Một view Canvas duy nhất cho thanh gợi ý/toolbar + mọi phím
        // + preview (v2.6, kiến trúc AOSP KeyboardView). Panel sticker
        // ở TRÊN, bàn phím ở DƯỚI: khi tìm KLIPY (SEARCH) ô tìm nằm
        // trên bàn phím như Gboard.
        keyboardContainer = KeyboardCanvasView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            listener = keyboardListener
        }
        stickerPanel = layoutInflater.inflate(R.layout.sticker_panel, column, false)
        setupStickerPanel()
        column.addView(stickerPanel)
        column.addView(keyboardContainer)
        stickerPanel.visibility = View.GONE
        root.addView(column)
        rootView = root
        // View mới dựng: bắt buộc áp settings lên view này kể cả
        // snapshot không đổi (applySettings trước khi có view không
        // được đánh dấu đã áp dụng — audit v2.5).
        appliedSnapshot = null
        settingsDirty = true
        applySettings()
        refreshKeyLabels()
        updateEnterLabels(currentInputEditorInfo)
        return root
    }

    override fun onWindowShown() {
        super.onWindowShown()
        imeWindowShown = true
        registerClipboardListener()
        clipHasTextCache = null
        // v3.7: không xóa cache Của tôi mỗi lần hiện bàn phím
        // nữa (bản cũ làm lần chuyển tab đầu tiên luôn quét đĩa
        // lại); refreshMineCacheAsync đối chiếu dấu hiệu thư mục
        // ở luồng nền khi mở panel, nhập/xóa trong app vẫn hiện
        // ngay ở lần mở panel tới.
        // Bộ tải thêm vừa tải/xóa trong app: bỏ cache tab Sticker
        // để bộ mới hiện ngay lần mở panel tới.
        val packsSignature =
            StickerStore.downloadedPacksSignature(this)
        if (lastPacksSignature != null &&
            packsSignature != lastPacksSignature
        ) {
            bundledItemsCache = null
            filteredCacheItems = null
            filteredBundledCache.clear()
        }
        lastPacksSignature = packsSignature
        // Đổi Settings trong app rồi quay lại gõ: nạp lại + áp dụng
        // ngay (applySettings tự bỏ qua nếu snapshot không đổi).
        if (rootView != null) {
            applySettings()
        }
        // Clip copy trước khi bàn phím hiện/chọn làm mặc định:
        // đồng bộ ngay khi cửa sổ hiện, không chờ mở panel.
        captureCurrentClip(ClipboardCaptureSource.PASSIVE)
        scheduleClipboardSyncRetries()
        // Panel clipboard còn mở qua ẩn/hiện cùng field (không
        // qua onStartInputView): khởi động lại timer hết hạn đã
        // dừng ở onWindowHidden + vẽ lại để mục quá hạn không
        // nằm stale trên panel.
        if (imeMode == ImeMode.CLIPBOARD) {
            startClipboardExpiryTimer()
            if (clipboardPanel != null) {
                refreshClipboardPanel()
            }
        }
        if (rootView != null) {
            refreshSuggestions()
        }
    }

    override fun onWindowHidden() {
        imeWindowShown = false
        mainHandler.removeCallbacks(warmOtherTabRunnable)
        cancelGifPrewarm()
        // Fling dở lúc ẩn bàn phím không được để Glide kẹt pause.
        try {
            Glide.with(this).resumeRequests()
        } catch (e: Exception) {
            // Glide chưa khởi tạo thì thôi.
        }
        stopClipboardExpiryTimer()
        if (::keyboardContainer.isInitialized) {
            keyboardContainer.clearPressed()
        }
        flushLearnedWords()
        super.onWindowHidden()
    }

    /** Danh tính ô nhập để so restart cùng ô với đổi ô thật.
     *  hintText/label chỉ là dấu hiệu yếu trong FieldIdentity:
     *  placeholder có thể đổi/mất giữa chừng khi app
     *  controlled-state restartInput sau mỗi phím nên khác
     *  hint không kết luận đổi ô, nhưng bỏ hint khỏi danh tính
     *  rồi coi null-read là cùng ô thì hai ô tìm kiếm trùng
     *  package+inputType bị nhập làm một. Quan hệ mạnh/yếu và
     *  điều kiện giữ buffer ở EditorFieldPolicy (v5.8). */
    private fun editorIdentity(
        info: EditorInfo?,
    ): EditorFieldPolicy.FieldIdentity =
        EditorFieldPolicy.FieldIdentity(
            packageName = info?.packageName ?: "",
            inputType = info?.inputType ?: 0,
            fieldId = info?.fieldId ?: 0,
            fieldName = info?.fieldName,
            hint = info?.hintText?.toString(),
            label = info?.label?.toString(),
            imeOptions = info?.imeOptions ?: 0,
        )

    /** Không vào fullscreen extract khi xoay ngang: editor trích
     *  xuất của IME làm mất ngữ cảnh ô thật (action tìm kiếm,
     *  composing của editor controlled) và che app; Gboard cũng
     *  giữ bàn phím thường ở đa số ô (v5.8). */
    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onStartInput(info: EditorInfo?, restarting: Boolean) {
        super.onStartInput(info, restarting)
        if (!restarting) {
            // Phien o moi: phim con cho trong FIFO cua o cu
            // khong mang sang o moi.
            cancelPendingKeyActions()
        }
        // v7.0: token chi song trong mot phien o nhap. Khong
        // restarting la phien moi (doi o/mo lai): bo token cu,
        // chu da gui o lai o cu nhu van ban thuong, khong mang
        // sang o moi. Restarting cung o (app controlled-state
        // restartInput, GeckoView) thi giu token neu vi tri con
        // tro biet gan nhat khong lech ky vong; app da gui/xoa
        // sach thi echo (0,0) lech ky vong se reset o
        // onUpdateSelection, khong hoi chu.
        fieldCacheKey = null
        updateEnterLabels(info)
        val identity = editorIdentity(info)
        syncComposingOnStartInput(identity, restarting, info)
        lastEditorIdentity = identity
    }

    /**
     * Editor hiện tại còn chứa đúng chữ đang compose ngay
     * trước con trỏ không: true/false khi đọc được, null khi
     * không đọc được văn bản (cả getTextBeforeCursor lẫn
     * extracted text đều null). Null KHÔNG tự nó là bằng
     * chứng cùng ô — quyết định giữ buffer theo quan hệ danh
     * tính + restarting ở EditorFieldPolicy.
     * shouldKeepComposingBuffer.
     */
    private fun editorStillContainsComposing(): Boolean? {
        val composed = composedText()
        val ic = currentInputConnection ?: return null
        val before = readTextBeforeCursor(
            ic, detEditor.nfdLength(composed),
        ) ?: return null
        return detEditor.nfc(before) == detEditor.nfc(composed)
    }

    /** Ô nhập hiện tại có trống thật không: đọc được cả hai
     *  phía con trỏ và đều rỗng. Null = không đọc được, không
     *  kết luận ô trống để discard mù. */
    private fun editorEmptyState(
        ic: android.view.inputmethod.InputConnection,
    ): Boolean? {
        val before = readTextBeforeCursor(ic, 1) ?: return null
        if (before.isNotEmpty()) return false
        val after = ic.getTextAfterCursor(1, 0)?.toString()
            ?: return null
        return after.isEmpty()
    }

    /** Chữ hiển thị đang compose còn nằm ngay quanh con trỏ
     *  trong editor hiện tại không. Null = một phía không đọc
     *  được và phía còn lại không khớp, chưa chứng minh được
     *  chữ đã mất. Dùng làm khóa chống hồi chữ: finish-keep
     *  chỉ ghi dạng chốt khi chữ hiển thị còn đó hoặc không
     *  đọc được, đọc được mà đã mất (ô đã gửi/xóa, ô mới)
     *  thì không setComposingText chen chữ cũ vào. */
    private fun displayedStillInEditor(
        ic: android.view.inputmethod.InputConnection,
        displayed: String,
    ): Boolean? {
        if (displayed.isEmpty()) return false
        // Editor phan ra NFD: doc cua so theo do dai phan ra
        // va so sanh chuan hoa NFC hai phia, khong ket luan
        // chu da mat chi vi dang luu tru khac dang display.
        val window = detEditor.nfdLength(displayed)
        val before = readTextBeforeCursor(ic, window)
        if (before != null &&
            detEditor.nfc(before).endsWith(
                detEditor.nfc(displayed), ignoreCase = true,
            )
        ) {
            return true
        }
        val after = ic.getTextAfterCursor(window, 0)
            ?.toString()
        if (after != null &&
            detEditor.nfc(after).startsWith(
                detEditor.nfc(displayed), ignoreCase = true,
            )
        ) {
            return true
        }
        return if (before != null && after != null) false else null
    }

    /** Chữ composing còn đúng vị trí vùng đã học trong editor
     *  không, đọc qua extracted text. Null = chưa học vùng,
     *  vùng quá xa, hoặc editor không cho đọc/trích xuất bị
     *  cắt; false = đọc được mà vị trí cũ không còn chữ đó
     *  (editor tự xóa, phân biệt với nhảy con trỏ thật mà chữ
     *  vẫn nằm nguyên ở vị trí cũ). */
    private fun composedAtExpectedRegion(
        ic: android.view.inputmethod.InputConnection,
        composed: String,
    ): Boolean? {
        val start = composingRegionStart
        if (start < 0 || composed.isEmpty() || start > 8192) {
            return null
        }
        val request =
            android.view.inputmethod.ExtractedTextRequest()
        request.hintMaxChars = start + composed.length + 64
        request.hintMaxLines = 0
        val extracted = try {
            ic.getExtractedText(request, 0)
        } catch (e: Exception) {
            null
        } ?: return null
        val text = extracted.text?.toString() ?: return null
        if (extracted.partialStartOffset > 0 ||
            extracted.startOffset > 0
        ) {
            return null
        }
        val end = start + composed.length
        if (text.length < end) return false
        return text.substring(start, end)
            .equals(composed, ignoreCase = true)
    }

    /**
     * Ý định (3) DISCARD buffer composing vì editor đã tự
     * gửi/xóa (v6.1): xóa buffer + mọi trạng thái đi kèm và
     * xóa span composing sót trong editor, tuyệt đối không
     * giữ/viết-lại chữ cũ. Khác finish-keep (chữ còn trong
     * editor, chốt thành chữ thường) và khác xóa bằng phím
     * DEL của user (deleteComposingFromEditor): ở đây editor
     * đã quyết định nội dung mới, bàn phím chỉ đồng bộ theo.
     * Chế độ viết-lại chữ đã commit chỉ xóa phần sót đúng
     * ngay trước con trỏ, ô đã trống thì không xóa gì thêm.
     */
    private fun discardComposingFromEditor() {
        // v7.0: editor da tu gui/xoa/doi noi dung, ban phim chi
        // bo token, tuyet doi khong sua editor tai vi tri moi
        // (display cu da la van ban thuong o vi tri cu, hoac da
        // bi app xoa sach).
        abandonToken()
        clearAutoSpace()
    }

    /** Editor cùng ô đã bị xóa sạch trong lúc buffer còn sống
     *  (gửi/xóa rồi ẩn/mở lại bàn phím) thì discard thay vì
     *  finish-keep giữ chữ sót. Đổi ô thật trả false để đường
     *  finish-keep giữ chữ ở ô cũ. */
    private fun discardIfEditorCleared(
        relation: EditorFieldPolicy.IdentityRelation,
    ): Boolean {
        // v7.0: khong doc editor de quyet dinh discard nua; echo
        // lech ky vong va doi phien o da reset token xac dinh.
        return false
    }

    /**
     * Seed vi tri con tro/vung chon ban dau tu
     * EditorInfo.initialSelStart/End ngay sau reset doi o:
     * biet vi tri tuyet doi tu dau thay vi cho echo dau tien
     * hoc (unknown-base). Editor khong bao (-1) thi bo qua,
     * DeterministicEditor giu stale dang offset lam du phong
     * khi echo tre den sau gui tin/reset. Chi goi sau
     * resetForFieldChange, khong seed khi restart cung o de
     * khong de len token/con tro dang go.
     */
    private fun seedInitialSelection(info: EditorInfo?) {
        val start = info?.initialSelStart ?: -1
        val end = info?.initialSelEnd ?: -1
        detEditor.seedInitialSelection(start, end)
    }

    /**
     * Đồng bộ buffer khi bắt đầu/restart input, dùng chung
     * onStartInput (kể cả restarting) và nhánh restart của
     * onStartInputView. Trả true khi giữ buffer + trạng thái
     * viết-lại đi kèm. Phán quyết ở
     * ComposingEchoGuard.syncActionOnRestart: ô trống/ngữ
     * cảnh mất/pending cũ mà chữ không còn ở vị trí cũ là
     * DISCARD, đổi ô hoặc con trỏ dời mà chữ còn là
     * FINISH_KEEP (finish-keep có khóa
     * displayedStillInEditor, không chen chữ cũ sang ô
     * mới/ô đã xóa), restart cùng ô chữ còn đó/không đọc
     * được là KEEP như GeckoView, pending tươi + ngữ cảnh
     * còn nguyên (wipe/nhân đôi âm tiết) là KEEP chờ
     * verifyPendingEcho viết-lại.
     */
    private fun syncComposingOnStartInput(
        identity: EditorFieldPolicy.FieldIdentity,
        restarting: Boolean,
        info: EditorInfo? = null,
    ): Boolean {
        val relation = lastEditorIdentity?.let {
            EditorFieldPolicy.identityRelation(it, identity)
        } ?: EditorFieldPolicy.IdentityRelation.AMBIGUOUS
        if (!restarting ||
            relation == EditorFieldPolicy.IdentityRelation.DIFFERENT
        ) {
            abandonToken()
            pendingVerifies.clear()
            detEditor.resetForFieldChange()
            seedInitialSelection(info)
            return false
        }
        // Restart sau gui/xoa sach ma echo clear chua toi:
        // awaiting/possible clear, hoac initialSel ve (0,0)
        // trong khi con tro ky vong > 0 (Telegram clear +
        // restartInput). Bo token, tuyet doi khong ghi lai
        // display cu vao o trong.
        if (composing.isNotEmpty() &&
            (detEditor.awaitingSendClear ||
                detEditor.possibleExternalClear ||
                (info != null && info.initialSelStart == 0 &&
                    info.initialSelEnd == 0 &&
                    detEditor.expectedCursor > 0))
        ) {
            abandonToken()
            return false
        }
        // Restart cung o: giu token tru khi vi tri biet gan nhat
        // da lech ky vong (con tro da doi cho/app da xoa).
        if (composing.isNotEmpty() &&
            detEditor.expectedCursor >= 0 &&
            detEditor.selectionStart >= 0 &&
            detEditor.selectionStart != detEditor.expectedCursor &&
            !detEditor.autocompleteTail
        ) {
            abandonToken()
            return false
        }
        return composing.isNotEmpty()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        inputViewActive = true
        registerClipboardListener()
        applySettings()
        fieldCacheKey = null
        val identity = editorIdentity(info)
        // restartInput cùng một ô (GeckoView/trình duyệt restart
        // khi ngữ cảnh nhập/selection đồng bộ lại, TYPE_NULL ->
        // text khi editor sẵn sàng là đổi danh tính nên không vào
        // đây): giữ buffer composing, panel, trang phím và touch
        // stream đang giữ. Bản cũ chốt buffer mọi restart nên
        // restart giữa âm tiết làm phím dấu tiếp theo thành token
        // mới nguyên văn. Restarting là tín hiệu framework báo
        // cùng ô nên danh tính yếu + null-read vẫn giữ buffer,
        // nhưng định danh mạnh đã khác (app restartInput sau
        // khi chuyển ô) hoặc đọc được mà chữ không khớp thì
        // chốt giữ chữ như đổi field để không nhân đôi/mang
        // buffer sang ô mới khi gõ tiếp.
        val identityRelation = lastEditorIdentity?.let {
            EditorFieldPolicy.identityRelation(it, identity)
        } ?: EditorFieldPolicy.IdentityRelation.AMBIGUOUS
        val sameEditorRestart = restarting &&
            lastEditorIdentity != null &&
            identityRelation !=
            EditorFieldPolicy.IdentityRelation.DIFFERENT
        if (sameEditorRestart) {
            // Đồng bộ như onStartInput restarting (v6.1): giữ
            // buffer khi chữ còn đó/không đọc được, discard khi
            // app đã gửi/xóa sạch ô rồi restartInput, finish-
            // keep khi con trỏ dời mà chữ còn trong editor.
            // Không giữ buffer thì trạng thái viết-lại của âm
            // tiết đó cũng reset trong sync.
            syncComposingOnStartInput(
                identity, restarting = true, info,
            )
        } else {
            // Đổi field: tăng thế hệ để touch stream đang giữ
            // (popup ký tự phụ/Delete/space) không chèn/xóa vào
            // field mới.
            inputGeneration++
            resetSpaceGesture()
            // Shift không mang qua field khác (LOCKED ở ô cũ không
            // khóa hoa ô mới); auto-cap tính lại ở dưới.
            if (!restarting) {
                shiftState = ShiftState.OFF
                autoCapShift = false
                refreshKeyLabels()
            }
            // Đổi field giữa chừng (app tự chuyển ô) cũng phải
            // dừng repeat/popup như khi ẩn bàn phím, kẻo repeat
            // xóa tiếp ở ô mới.
            stopBackspaceRepeat()
            resetDeleteGesture()
            clearAutoSpace()
            editorSelStart = -1
            editorSelEnd = -1
            longPressPopup?.dismiss()
            if (::keyboardContainer.isInitialized) {
                keyboardContainer.clearPressed()
            }
            // v7.0 doi field: bo token, display cu o lai o cu
            // nhu van ban thuong, khong sua editor moi.
            abandonToken()
            pendingVerifies.clear()
            detEditor.resetForFieldChange()
            seedInitialSelection(info)
            // Visibility phải khớp imeMode: ẩn khi đang panel/
            // SEARCH rồi mở lại thì về bàn phím chữ, không để
            // panel/ô tìm còn hiện trong khi gõ đi vào app.
            resetInputViewToText()
            // Ô số/điện thoại/ngày giờ: mở sẵn trang ký tự số.
            val cls = (info?.inputType ?: 0) and
                InputType.TYPE_MASK_CLASS
            if (::keyboardContainer.isInitialized) {
                setSymbolMode(
                    cls == InputType.TYPE_CLASS_NUMBER ||
                        cls == InputType.TYPE_CLASS_PHONE ||
                        cls == InputType.TYPE_CLASS_DATETIME
                )
            }
        }
        lastEditorIdentity = identity
        updateEnterLabels(info)
        if (composing.isEmpty()) {
            maybeAutoCapitalize()
        }
        // Bắt clip đã copy trước khi field này mở (thứ tự
        // onStartInputView/onWindowShown tùy ROM/app).
        captureCurrentClip(ClipboardCaptureSource.PASSIVE)
        refreshSuggestions()
    }

    /**
     * Ý định (1) CHỐT GIỮ chữ composing: finishComposingText() gỡ
     * gạch chân và giữ nguyên chữ thành chữ thường. Chỉ dùng khi đổi
     * field / nhảy con trỏ / ẩn bàn phím. TUYỆT ĐỐI không dùng để xóa
     * (xóa phải setComposingText("", 1) — xem deleteComposingFromEditor).
     */
    private fun finishComposingKeepText(
        captureEdit: Boolean = false,
    ) {
        // v7.0: display da nam trong editor nhu van ban thuong.
        // Con tro van dung ky vong thi chot dang cuoi (office);
        // da lech thi bo token, khong xoa/commit tai vi tri la.
        if (composing.isEmpty()) {
            resetTokenModel()
            return
        }
        val selMatches = detEditor.expectedCursor >= 0 &&
            (detEditor.autocompleteTail ||
                (detEditor.selectionStart ==
                    detEditor.expectedCursor &&
                    detEditor.selectionEnd ==
                    detEditor.selectionStart))
        val word = commitWord(
            composing, composingLiteralTail,
            composingLiteralTailFromBackspace, composingCancel,
        )
        when {
            detEditor.awaitingSendClear ||
                detEditor.possibleExternalClear -> {
                // App co the da gui/xoa: huy pending de repair
                // khong hoi chu khi mo lai ban phim.
                cancelPendingVerifies()
                detEditor.abandonToken()
            }
            // Dang cuoi da dung display trong editor: khong ghi
            // gi them, ke ca khi app da gui/xoa ma echo clear
            // chua toi (ghi lai la hoi chu cuoi).
            word == detEditor.sentDisplay -> {
                // Vong 3: finalize no-op van retry pending
                // (settle space/finish), khong de chu sai
                // transient nam nguyen khi dung go.
                executeDetOps(emptyList())
            }
            selMatches && !detEditor.hasManualSelection -> {
                // Chi rewrite dang cuoi khi display con chung
                // minh duoc trong editor (hoac khong doc duoc);
                // doc duoc ma display da mat = app da gui/xoa,
                // bo token khong hoi chu.
                val ic = currentInputConnection
                val stillThere = ic?.let {
                    displayedStillInEditor(
                        it, detEditor.sentDisplay,
                    )
                }
                if (stillThere == false) {
                    cancelPendingVerifies()
                    detEditor.abandonToken()
                } else {
                    executeDetOps(detEditor.finalizeTo(word))
                }
            }
            else -> {
                // Con tro lech ky vong la diverged: huy
                // pending repair op cu tai vi tri la.
                cancelPendingVerifies()
                detEditor.abandonToken()
            }
        }
        resetTokenModel()
    }

    /**
     * Ý định (2) XÓA chữ composing khỏi editor: thay vùng composing
     * bằng rỗng rồi mới finish gỡ span còn sót. finishComposingText()
     * một mình sẽ CHỐT chữ lại chứ không xóa (lỗi chặn audit r2).
     */
    private fun deleteComposingFromEditor(
        ic: android.view.inputmethod.InputConnection,
    ) {
        // v7.0: xoa dung display da gui truoc con tro.
        executeDetOps(detEditor.syncTo(""))
        composing.clear()
        composingCancel.clear()
        composingRegionStart = -1
        composingCommittedText = ""
    }

    /** Reset visibility về bàn phím chữ, khớp imeMode = TEXT. */
    private fun resetInputViewToText() {
        imeMode = ImeMode.TEXT
        stopClipboardExpiryTimer()
        // Về bàn phím chữ: dừng hâm nóng GIF lưới (dải gợi ý emoji
        // tự lên lịch lại khi hiện). Việc đang resize dở vẫn xong
        // và vào cache, chỉ hàng đợi chờ bị xóa.
        cancelGifPrewarm()
        if (::stickerPanel.isInitialized) {
            stickerPanel.visibility = View.GONE
            setPanelExpanded(true)
        }
        if (::keyboardContainer.isInitialized) {
            keyboardContainer.visibility = View.VISIBLE
        }
        stickerArea?.visibility = View.VISIBLE
        emojiContainer?.visibility = View.GONE
        clipboardPanel?.let { it.visibility = View.GONE }
        imeSettingsPanel?.let { it.visibility = View.GONE }
        translatePanel?.let { it.visibility = View.GONE }
        mainHandler.removeCallbacks(translateDebounce)
    }

    // Phân loại field cache theo (inputType, hint) bằng
    // EditorFieldPolicy (v4.7 tách trục Telex/gợi ý/structured:
    // ô URI thanh địa chỉ trình duyệt bật Telex nhưng vẫn
    // structured, NO_SUGGESTIONS chỉ tắt gợi ý). Tính 1 lần khi
    // field đổi, phím dấu chỉ đọc boolean; onStartInput/
    // onStartInputView xóa cache để ô mới phân loại lại ngay kể
    // cả khi inputType+hint trùng ô trước.
    private var fieldCacheKey: String? = null
    private var cachedPasswordField = false
    private var cachedTelexAllowed = true
    private var cachedStructuredField = false
    private var cachedSuggestionsAllowed = false
    private var cachedKeyEventsOnly = false

    private fun refreshFieldCache() {
        val info = currentInputEditorInfo
        val hint = info?.hintText?.toString() ?: ""
        val key = "${info?.inputType}|$hint"
        if (key == fieldCacheKey) return
        fieldCacheKey = key
        val policy = EditorFieldPolicy.classify(info?.inputType, hint)
        cachedPasswordField = policy.password
        cachedTelexAllowed = policy.telexAllowed
        cachedStructuredField = policy.structured
        cachedSuggestionsAllowed = policy.suggestionsAllowed
        cachedKeyEventsOnly = policy.keyEventsOnly
    }

    private fun isPasswordField(): Boolean {
        refreshFieldCache()
        return cachedPasswordField
    }

    /** Ô được compose Telex (URI/form web/NO_SUGGESTIONS vẫn
     *  được; mật khẩu/email/username/TYPE_NULL/số thì không). */
    private fun isTelexAllowedField(): Boolean {
        refreshFieldCache()
        return cachedTelexAllowed
    }

    /** Ô có cấu trúc (email/url/username/mật khẩu/số): tắt
     *  double-space, gợi ý, học từ, auto-cap. Riêng URI vẫn
     *  compose Telex để tìm kiếm tiếng Việt ở thanh địa chỉ. */
    private fun isStructuredField(): Boolean {
        refreshFieldCache()
        return cachedStructuredField
    }

    private fun suggestionsAllowed(): Boolean {
        refreshFieldCache()
        return cachedSuggestionsAllowed
    }

    /** Editor chỉ nhận phím cứng (TYPE_NULL): gửi KeyEvent thay
     *  commitText/deleteSurroundingText bị bỏ qua lặng lẽ. */
    private fun isKeyEventsOnlyField(): Boolean {
        refreshFieldCache()
        return cachedKeyEventsOnly
    }

    /** Gửi [text] như phím cứng theo [EditorCompat.keySendPlan]:
     *  phím vật lý cho ASCII; dãy ký tự không có phím vật lý
     *  (trang ký tự •√π÷×¶∆£¥€¢°…¡¿₫§©®™±²³½★, chữ Việt có
     *  dấu, emoji) thử KeyCharacterMap của hệ thống, map trả
     *  null/rỗng thì gửi KeyEvent ACTION_MULTIPLE mang nguyên
     *  chuỗi ký tự — đường editor chỉ-nhận-phím (terminal,
     *  view tự vẽ) nhận chữ qua characters, không ký tự nào
     *  rớt lặng lẽ như bản cũ chỉ dựa KeyCharacterMap. */
    /** Tra do dai tung buoc go phim cung de tang editor xac
     *  dinh mo rong ky vong echo thanh tung buoc trung gian. */
    private fun sendTextAsKeyEvents(text: String): List<Int> {
        val ic = currentInputConnection ?: return emptyList()
        val typedLengths = mutableListOf<Int>()
        for (step in EditorCompat.keySendPlan(text)) {
            when (step) {
                is EditorCompat.KeySend.Stroke -> {
                    typedLengths.add(1)
                    val stroke = step.stroke
                    val now = android.os.SystemClock.uptimeMillis()
                    safeSendKeyEvent(ic, 
                        android.view.KeyEvent(
                            now, now,
                            android.view.KeyEvent.ACTION_DOWN,
                            stroke.keyCode, 0, stroke.metaState,
                        ),
                    )
                    safeSendKeyEvent(ic, 
                        android.view.KeyEvent(
                            now, now,
                            android.view.KeyEvent.ACTION_UP,
                            stroke.keyCode, 0, stroke.metaState,
                        ),
                    )
                }
                is EditorCompat.KeySend.Characters -> {
                    typedLengths.add(step.text.length)
                    val events = android.view.KeyCharacterMap.load(
                        android.view.KeyCharacterMap.VIRTUAL_KEYBOARD,
                    ).getEvents(step.text.toCharArray())
                    if (!events.isNullOrEmpty()) {
                        events.forEach { safeSendKeyEvent(ic, it) }
                    } else {
                        val now =
                            android.os.SystemClock.uptimeMillis()
                        // Constructor public mang characters:
                        // KeyEvent(downTime, characters,
                        // deviceId, flags) tao ACTION_MULTIPLE
                        // KEYCODE_UNKNOWN chua nguyen chuoi.
                        safeSendKeyEvent(ic, 
                            android.view.KeyEvent(
                                now, step.text, 0, 0,
                            ),
                        )
                    }
                }
            }
        }
        return typedLengths
    }

    /**
     * Đọc tối đa [count] ký tự ngay trước con trỏ, null khi
     * editor không cho đọc. getTextBeforeCursor null thì thử
     * extracted text (một số editor WebView/framework chỉ
     * triển khai đường này) trước khi kết luận không đọc
     * được — phán quyết fallback/giữ buffer dựa trên null
     * phải là null thật ở mọi đường đọc, không phải thiếu
     * một API. Chỉ dùng ở đường kiểm chứng editor (probe,
     * fallback, danh tính ô), không thay mọi lần đọc nóng.
     */
    private fun readTextBeforeCursor(
        ic: android.view.inputmethod.InputConnection,
        count: Int,
    ): String? {
        if (count <= 0) return ""
        safeTextBeforeCursor(ic, count)?.let { return it }
        val request = android.view.inputmethod.ExtractedTextRequest()
        request.hintMaxChars = count
        // v6.8: khong gioi han 1 dong — extracted chi chua
        // dong hien tai lam anh chup truoc con tro thieu ngu
        // canh dong truoc, o nhieu dong bi cham o trong/gone
        // oan o do dai nhat dinh.
        request.hintMaxLines = 0
        val extracted = try {
            ic.getExtractedText(request, 0)
        } catch (e: Exception) {
            null
        } ?: return null
        val text = extracted.text?.toString() ?: return null
        if (extracted.selectionStart < 0) return null
        val end = minOf(extracted.selectionStart, text.length)
        // v6.8: extracted partial bat dau sau dau van ban ma
        // phan truoc con tro trong extracted it hon count:
        // con van ban truoc cua so partial khong doc duoc,
        // tra null thay vi anh chup cat dau gia danh anh chup
        // day du (editorEmptyState/contextGone cham oan).
        if ((extracted.partialStartOffset > 0 ||
                extracted.startOffset > 0) && end < count
        ) {
            return null
        }
        return text.substring(maxOf(0, end - count), end)
    }

    /**
     * Anh chup van ban truoc con tro voi cua so thich ung
     * (v6.8, xem EditorCompat.MAX_SNAPSHOT_WINDOW): cua so
     * dau du lon theo vi tri con tro da theo doi, anh chup
     * cham tran (bao hoa) thi nhan doi cua so doc lai truoc
     * khi ra lenh, toi tran. Tra anh chup + cua so da dung;
     * anh chup sau lenh phai doc cung cua so do. Cua so co
     * dinh 64+len bao hoa o van ban dai hon ~65 ky tu lam
     * moi fallback thanh UNKNOWN: space/DEL/commit bi editor
     * controlled nuot ma khong gui lai duoc, go den do dai
     * nhat dinh thi ket phai an cach may lan (user v6.7).
     */
    private fun readSnapshot(
        ic: android.view.inputmethod.InputConnection,
        minWindow: Int,
    ): Pair<String?, Int> {
        var window = EditorCompat.snapshotWindow(
            minWindow, maxOf(editorSelStart, editorSelEnd),
        )
        var text = readTextBeforeCursor(ic, window)
        while (text != null) {
            val next = EditorCompat.expandedSnapshotWindow(
                window, text.length,
            ) ?: break
            window = next
            text = readTextBeforeCursor(ic, window)
        }
        return text to window
    }

    /**
     * Commit [text] vào editor, không mất ký tự lặng lẽ ở
     * editor lạ và không nhân đôi ở editor trả false nhưng đã
     * áp dụng: ô chỉ-nhận-phím gửi KeyEvent ngay; còn lại
     * chụp văn bản trước con trỏ rồi commitText, trả true là
     * xong, trả false thì đối chiếu ảnh chụp sau theo
     * EditorCompat.commitFallbackVerdict — chỉ gửi lại bằng
     * KeyEvent khi chứng minh được văn bản không đổi. Đã đổi
     * hoặc không đọc được (null) thì không gửi lại. Ảnh chụp
     * trước là một lần đọc IPC mỗi lần commit thẳng (ký tự
     * literal/dấu câu/space/Enter, không phải đường composing
     * Telex từng phím); đổi lại fallback không bao giờ nhân
     * đôi chữ user đã thấy trong editor.
     */
    private fun commitTextOrKeyEvents(
        ic: android.view.inputmethod.InputConnection,
        text: String,
    ): Boolean {
        // v7.0: commit ngoai duong go (dan/emoji/sticker/dich).
        // Token phai da chot truoc o caller. Khong probe anh
        // chup truoc/sau: commitText tra false thi gui phim
        // cung theo hop dong API, TYPE_NULL gui phim cung ngay.
        if (text.isEmpty()) return true
        val selLen = detEditor.knownSelectionLength
        val tailBefore = if (selLen > 0) {
            ""
        } else {
            detEditor.committedTail ?: ""
        }
        detEditor.noteExternalCommit(
            text, trackTail = !isPasswordField(),
        )
        return executeDetOps(
            listOf(
                DeterministicEditor.Op.Append(
                    text, selLen,
                    oldDisplay = tailBefore,
                    newDisplay = tailBefore + text,
                    verifyAlways = true,
                ),
            ),
        )
    }

    /**
     * Xóa [count] ký tự trước con trỏ, cùng nguyên tắc kiểm
     * chứng như [commitTextOrKeyEvents]: ô chỉ-nhận-phím gửi
     * KEYCODE_DEL ngay; deleteSurroundingText trả false thì
     * đối chiếu ảnh chụp trước/sau, chỉ gửi KEYCODE_DEL khi
     * chứng minh được chưa xóa gì — editor false-nhưng-đã-xóa
     * mà DEL nữa là xóa thừa ký tự trước, không đọc được thì
     * không DEL mù. [knownBefore] là ảnh chụp caller đã đọc
     * ngay trước đó (backspace/viết-lại), tránh đọc IPC trùng;
     * ảnh chụp được cắt về cửa sổ so sánh và lần đọc sau dùng
     * đúng độ dài ảnh chụp đó.
     */
    private fun deleteBeforeCursorOrKeyEvents(
        ic: android.view.inputmethod.InputConnection,
        count: Int,
        knownBefore: String? = null,
        knownBeforeProvided: Boolean = false,
        deferDelFallback: Boolean = false,
    ) {
        // v7.0: xoa ngoai duong go chinh (hoan tac nhan giu,
        // xoa emoji trigger). Khong hau kiem anh chup/timer:
        // deleteSurroundingText tra false thi KEYCODE_DEL dung
        // so ky tu theo hop dong API.
        if (count <= 0) return
        val selLen = detEditor.knownSelectionLength
        val tailBefore = detEditor.committedTail ?: ""
        val cursorBefore = detEditor.expectedCursor
        detEditor.noteExternalDelete(count)
        executeDetOps(
            listOf(
                DeterministicEditor.Op.DeleteBefore(
                    count, selLen,
                    deletedText = tailBefore.takeLast(count),
                    tailBefore = tailBefore,
                    cursorBefore = cursorBefore,
                    cursorAfter = detEditor.expectedCursor,
                ),
            ),
        )
    }

    /**
     * Con trỏ nhảy sang chỗ khác giữa chừng: chốt phần đang gõ rồi xóa
     * buffer, không để âm tiết cũ dính vào vị trí mới.
     */
    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int,
        newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(
            oldSelStart, oldSelEnd, newSelStart, newSelEnd,
            candidatesStart, candidatesEnd,
        )
        // v7.0: chi phan loai echo, khong bao gio sua text o
        // day (bai hoc HeliBoard/FlorisBoard). Echo khop hang
        // doi ky vong/duoi autocomplete thi giu token; lech
        // (cham con tro, gui tin xoa sach, doi o) thi reset
        // token, chu da gui o lai nhu van ban thuong, phim sau
        // mo token moi tai vi tri moi. Khong probe, khong
        // timer, khong guard sua chu.
        editorSelStart = newSelStart
        editorSelEnd = newSelEnd
        val verdict = detEditor.onSelection(
            oldSelStart, oldSelEnd, newSelStart, newSelEnd,
        )
        if (verdict ==
            DeterministicEditor.SelectionVerdict.MISMATCH_RESET ||
            verdict ==
            DeterministicEditor.SelectionVerdict.RANGE_KNOWN ||
            detEditor.selectionClearDiverged
        ) {
            // Vong 5 diverged: app gui bang nut gui roi xoa
            // sach / cham con tro / boi den tay / clear that.
            // Huy pending hau kiem truoc phim sau: repair op
            // cu sau clear hoi chu sang tin moi (ca thay vi
            // a). Clear tre sau khi da go tin moi khong bat
            // selectionClearDiverged nen pending token moi
            // (repair hop le) duoc giu.
            cancelPendingVerifies()
        }
        if (verdict ==
            DeterministicEditor.SelectionVerdict.MISMATCH_RESET
        ) {
            // App gui bang nut gui roi xoa sach: huy moi phim
            // con cho trong FIFO, token da quen trong detEditor.
            if (newSelStart == 0 && newSelEnd == 0) {
                cancelPendingKeyActions()
            }
            resetTokenModel()
            clearAutoSpace()
            refreshSuggestions()
        }
        if (composing.isEmpty() && imeMode == ImeMode.TEXT) {
            maybeAutoCapitalize()
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        inputViewActive = false
        imeWindowShown = false
        inputGeneration++
        resetSpaceGesture()
        stopClipboardExpiryTimer()
        stopBackspaceRepeat()
        resetDeleteGesture()
        clearAutoSpace()
        longPressPopup?.dismiss()
        if (::keyboardContainer.isInitialized) {
            keyboardContainer.clearPressed()
        }
        // Phim con cho trong FIFO xu ly het truoc khi an, khong
        // mang sang o sau.
        drainKeyQueue()
        // An ban phim: chot dang cuoi neu con tro con dung ky
        // vong, nguoc lai bo token khong sua editor.
        finishComposingKeepText()
        // Panel/SEARCH visibility reset theo imeMode để lần mở sau
        // không thấy panel mở trong khi đang gõ vào app.
        resetInputViewToText()
    }

    // ================= Bàn phím =================

    /**
     * Nhận chạm từ KeyboardCanvasView (v2.6). Canvas lo hit-test/
     * pressed/preview/long-press timer theo từng pointer; logic cử
     * chỉ Delete/space/nhấn giữ ký tự phụ giữ nguyên ngữ nghĩa v2.5
     * (commit ngay chạm xuống, rollover, hoàn tác nhấn giữ B7, vuốt
     * Delete đúng 1 từ, space chờ chốt khóa thứ tự B4).
     */
    private val keyboardListener = object : KeyboardCanvasView.Listener {
        override fun onKeyDown(key: String, pointerId: Int, rawX: Float) {
            when (key) {
                "DEL" -> {
                    // Ngón thứ hai chạm DEL khi cử chỉ đang có chủ:
                    // bỏ qua, không khởi động lại repeat/xóa thêm.
                    if (delOwnerPointerId != NO_POINTER) return
                    // B1: space đang chờ xuống TRƯỚC delete này nên
                    // chốt space trước, snapshot delete đọc đúng
                    // văn bản sau space (SPACE→DEL đúng thứ tự).
                    flushPendingSpace()
                    keyDownSeq++
                    delDownSeq = keyDownSeq
                    delOwnerPointerId = pointerId
                    delDownGeneration = inputGeneration
                    delDownRawX = rawX
                    delStationaryRawX = rawX
                    delResumeAnchorRawX = rawX
                    delSwiped = false
                    delDriftPaused = false
                    delFlushedByRollover = false
                    startBackspaceRepeat()
                    keyFeedback(keyboardContainer, "DEL")
                }
                "SPACE" -> {
                    if (spaceOwnerPointerId != NO_POINTER) return
                    // B1: delete đang chờ xuống TRƯỚC space này nên
                    // xóa trước, space chờ chốt sau (DEL→SPACE ra
                    // đúng thứ tự, không bị delete ăn mất space).
                    flushPendingDelete()
                    keyDownSeq++
                    pendingSpaceSeq = keyDownSeq
                    spaceOwnerPointerId = pointerId
                    spaceDownGeneration = inputGeneration
                    spaceDownRawX = rawX
                    spaceCursorSteps = 0
                    spaceCursorMoved = false
                    pendingSpace = true
                    keyFeedback(keyboardContainer, "SPACE")
                }
                else -> {
                    altActive = false
                    altDownGenerationSnapshot = inputGeneration
                    // B1: flush pending space/delete theo thứ tự
                    // xuống TRƯỚC khi chụp undo + commit phím này
                    // (a-DEL-b ra "b"; DEL-phím dấu xóa trước rồi
                    // mới bỏ dấu). Feedback sau commit để haptic
                    // không chặn phím dấu trên hot path.
                    flushPendingInOrder()
                    captureDownUndo(
                        key,
                        if (settings.longPressAlternates) {
                            longPressAlternates(key)
                        } else {
                            emptyList()
                        },
                    )
                    onKey(key)
                    keyFeedback(keyboardContainer, key)
                    downUndoState.committedChars = lastDownCommittedChars
                    downUndoState.seq = keyDownSeq
                    altDownSeqSnapshot = keyDownSeq
                }
            }
        }

        override fun onKeyMove(
            key: String, pointerId: Int, xInKey: Float, rawX: Float,
        ) {
            when {
                key == "DEL" -> {
                    // Chỉ ngón sở hữu lái cử chỉ; cử chỉ đã bị
                    // flush bởi phím rollover thì vuốt/giữ tiếp
                    // không xóa nữa (đối xứng space đã flush thì
                    // vuốt cursor không chạy) — thả ra bấm lại.
                    if (pointerId != delOwnerPointerId ||
                        delFlushedByRollover
                    ) {
                        return
                    }
                    val left = delDownRawX - rawX
                    if (!delSwiped && settings.deleteSwipeWord &&
                        left > dp(60)
                    ) {
                        delSwiped = true
                        mainHandler.removeCallbacks(delResumeRunnable)
                        onDeleteSwipe()
                        haptic(
                            keyboardContainer,
                            HapticFeedbackConstants.KEYBOARD_TAP,
                        )
                    } else if (left > dp(12)) {
                        if (!delDriftPaused) {
                            val driftedFurther =
                                delResumeAnchorRawX - rawX > dp(12)
                            if (!delRepeatResumed || driftedFurther) {
                                delDriftPaused = true
                                delRepeatResumed = false
                                delStationaryRawX = rawX
                                stopBackspaceRepeat()
                                mainHandler.postDelayed(
                                    delResumeRunnable, 500L,
                                )
                            }
                        } else if (kotlin.math.abs(
                                rawX - delStationaryRawX,
                            ) > dp(3)
                        ) {
                            delStationaryRawX = rawX
                            mainHandler.removeCallbacks(delResumeRunnable)
                            mainHandler.postDelayed(
                                delResumeRunnable, 500L,
                            )
                        }
                    }
                }
                key == "SPACE" -> {
                    if (pendingSpace &&
                        pointerId == spaceOwnerPointerId &&
                        imeMode != ImeMode.SEARCH &&
                        settings.spaceSwipeCursor
                    ) {
                        val steps = ((rawX - spaceDownRawX) / dp(18))
                            .toInt()
                        if (steps != 0) {
                            spaceCursorMoved = true
                            pendingSpace = false
                        }
                        while (spaceCursorSteps < steps) {
                            moveCursor(1); spaceCursorSteps++
                        }
                        while (spaceCursorSteps > steps) {
                            moveCursor(-1); spaceCursorSteps--
                        }
                    }
                }
                altActive -> highlightAlternate(rawX)
            }
        }

        override fun onKeyUp(
            key: String, pointerId: Int, inside: Boolean, rawX: Float,
        ) {
            when (key) {
                "DEL" -> {
                    if (pointerId != delOwnerPointerId) return
                    stopBackspaceRepeat()
                    // Chạm nhanh thả trước 100ms và chưa bị flush
                    // bởi phím rollover: xóa đúng 1 ký tự tại đây.
                    if (!delSwiped && !delFirstDeleteFired &&
                        !delFlushedByRollover &&
                        delDownGeneration == inputGeneration && inside
                    ) {
                        onBackspace()
                    }
                    resetDeleteGesture()
                }
                "SPACE" -> {
                    if (pointerId != spaceOwnerPointerId) return
                    val commitSpace = pendingSpace &&
                        !spaceCursorMoved &&
                        spaceDownGeneration == inputGeneration && inside
                    resetSpaceGesture()
                    if (commitSpace) onSpace()
                }
                else -> {
                    if (altActive) {
                        altActive = false
                        pickAlternate(
                            rawX, altDownSeqSnapshot,
                            altDownGenerationSnapshot,
                        )
                    }
                }
            }
        }

        override fun onKeyCancel(key: String, pointerId: Int) {
            when (key) {
                "DEL" -> {
                    if (pointerId != delOwnerPointerId) return
                    stopBackspaceRepeat()
                    resetDeleteGesture()
                }
                "SPACE" -> {
                    if (pointerId == spaceOwnerPointerId) {
                        resetSpaceGesture()
                    }
                }
                else -> {
                    if (altActive) {
                        altActive = false
                        longPressPopup?.dismiss()
                    }
                }
            }
        }

        override fun hasLongPress(key: String): Boolean =
            settings.longPressAlternates &&
                longPressAlternates(key).isNotEmpty()

        override fun onKeyLongPress(key: String): Boolean {
            if (altDownGenerationSnapshot != inputGeneration) {
                return false
            }
            if (!settings.longPressAlternates) return false
            val alternates = longPressAlternates(key)
            if (alternates.isEmpty()) return false
            val anchor = keyboardContainer.keyRectOnScreen(key)
                ?: return false
            haptic(keyboardContainer, HapticFeedbackConstants.LONG_PRESS)
            altActive = true
            alternateDownSeq = altDownSeqSnapshot
            alternateDownGeneration = altDownGenerationSnapshot
            showAlternatesPopup(anchor, alternates)
            return true
        }

        override fun onSuggestion(word: String) {
            // acceptSuggestion flush pending space/delete theo
            // thứ tự xuống trước khi chèn gợi ý (B1).
            if (word.isNotEmpty()) acceptSuggestion(word)
            haptic(keyboardContainer, HapticFeedbackConstants.KEYBOARD_TAP)
        }

        override fun onToolbar(action: String) {
            // Mo panel/cai dat cung la hanh dong sau pending
            // space/delete va sau phim da xep hang: vao FIFO
            // nhu phim, flush pending inline trong than action.
            runKeyAction(Unit) { onToolbarNow(action) }
            keyFeedback(keyboardContainer, action)
        }

        private fun onToolbarNow(action: String) {
            flushPendingInOrder(inline = true)
            when (action) {
                "STICKER" -> onKeyNow("STICKER")
                "EMOJI" -> {
                    // Mở thẳng tab biểu cảm của panel sticker.
                    currentPack = "emoji"
                    onKeyNow("STICKER")
                }
                "CLIP" -> onKeyNow("CLIP")
                "TRANSLATE" -> showTranslate()
                // Cài đặt NGAY tại bàn phím (user chốt v2.9), không
                // nhảy sang app; trong panel vẫn có nút Mở app.
                "SETTINGS" -> showImeSettings()
            }
        }
    }

    // ================= Settings: áp dụng thật =================

    private fun roundedBg(
        color: Int, strokeColor: Int? = null, radiusDp: Int = 8,
    ): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(color)
            if (strokeColor != null) setStroke(dp(1), strokeColor)
        }

    /**
     * Pill gọn trong vùng chạm lớn (v4.8): drawable inset để hình
     * vẽ nhỏ hơn vùng chạm — tab/chip/danh mục chạm 48dp vẽ
     * 38dp, nút chính/phụ chạm 48dp vẽ 40dp, không phình mà
     * ngón tay vẫn bấm trúng vùng 48dp.
     */
    private fun pillBackground(
        normalColor: Int,
        pressedColor: Int,
        insetHDp: Int,
        insetVDp: Int,
        radiusDp: Int,
    ): StateListDrawable {
        fun pill(color: Int): InsetDrawable =
            InsetDrawable(
                roundedBg(color, radiusDp = radiusDp),
                dp(insetHDp), dp(insetVDp), dp(insetHDp), dp(insetVDp),
            )
        return StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_pressed),
                pill(pressedColor),
            )
            addState(intArrayOf(), pill(normalColor))
        }
    }

    /** Bỏ min-size/padding/animator mặc định của Button (Material
     *  phình nút panel ở v2.8) để kích thước đúng layout đã đặt. */
    private fun compactButton(btn: Button) {
        btn.minimumWidth = 0
        btn.minimumHeight = 0
        btn.stateListAnimator = null
        btn.isAllCaps = false
        btn.gravity = Gravity.CENTER
        btn.backgroundTintList = null
    }

    /** Chiều cao panel khớp bàn phím chữ theo cài đặt hiện tại. */
    private fun panelHeightDp(): Int = PanelGeometry.panelHeightDp(
        settings.keyboardHeight.keyHeightDp,
        settings.numberRow,
    )

    private fun dpFloat(v: Float): Int =
        (v * resources.displayMetrics.density).toInt()

    /**
     * Áp hình học panel v6.4: số cột sticker theo bề ngang
     * (5 cột ở 360-411dp), chiều cao ô emoji/sticker chia đều
     * hàng nguyên (không cắt nửa hàng), thumbnail Glide đúng
     * cỡ ô. Chỉ notify khi cỡ đổi.
     */
    private fun applyPanelGeometry() {
        val panelH = panelHeightDp()
        val widthDp = (resources.displayMetrics.widthPixels /
            resources.displayMetrics.density).toInt()
        if (::stickerGrid.isInitialized) {
            val lm = stickerGrid.layoutManager as? GridLayoutManager
            val cols = PanelGeometry.stickerColumns(widthDp)
            if (lm != null && lm.spanCount != cols) lm.spanCount = cols
        }
        emojiGrid?.let { grid ->
            val lm = grid.layoutManager as? GridLayoutManager
            val cols = PanelGeometry.emojiColumns(widthDp)
            if (lm != null && lm.spanCount != cols) lm.spanCount = cols
        }
        emojiAdapter?.let { adapter ->
            val cell = dpFloat(PanelGeometry.emojiCellHeightDp(panelH))
            if (adapter.cellHeightPx != cell) {
                adapter.cellHeightPx = cell
                adapter.notifyDataSetChanged()
            }
        }
        stickerAdapter?.let { adapter ->
            val pack = if (currentPack == "emoji") "bundled" else currentPack
            val searchVisible = ::searchRow.isInitialized &&
                searchRow.visibility == View.VISIBLE &&
                pack != "klipy"
            val cell = dpFloat(
                PanelGeometry.stickerCellHeightDp(
                    panelH, pack, searchVisible,
                ),
            )
            // Thumbnail theo cạnh nhỏ hơn của ô v6.4 (rộng
            // ~76dp, cao ~77dp ở 390dp) trừ đệm ô 4+4dp:
            // decode đúng cỡ hiển thị, không decode thừa.
            val cols = PanelGeometry.stickerColumns(widthDp)
            val cellWidthDp = (widthDp - 12).toFloat() / cols
            val thumb = dpFloat(
                minOf(
                    PanelGeometry.stickerCellHeightDp(
                        panelH, pack, searchVisible,
                    ),
                    cellWidthDp,
                ) - 8f,
            ).coerceIn(dp(56), dp(112))
            if (adapter.cellHeightPx != cell ||
                adapter.thumbPx != thumb
            ) {
                adapter.cellHeightPx = cell
                adapter.thumbPx = thumb
                adapter.notifyDataSetChanged()
            }
        }
        emojiSuggestAdapter?.let { adapter ->
            adapter.cellHeightPx = dp(PanelGeometry.SUGGEST_THUMB_DP)
            adapter.itemWidthPx = dp(PanelGeometry.SUGGEST_THUMB_DP)
            adapter.thumbPx = dp(PanelGeometry.SUGGEST_THUMB_DP - 6)
        }
        clipboardPanel?.let { panel ->
            val lp = panel.layoutParams
            if (lp != null && lp.height != dp(panelH)) {
                lp.height = dp(panelH)
                panel.layoutParams = lp
            }
        }
    }

    private fun keyBackground(kind: KeyKind): StateListDrawable {
        val pal = settings.palette
        val (normal, pressed, stroke) = when (kind) {
            KeyKind.NORMAL -> Triple(pal.keyBg, pal.keyPressed, pal.keyStroke)
            KeyKind.FUNC -> Triple(pal.funcBg, pal.funcPressed, pal.keyStroke)
            KeyKind.ENTER -> Triple(pal.accent, pal.accentPressed, null)
        }
        return StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_pressed),
                roundedBg(pressed, stroke),
            )
            addState(intArrayOf(), roundedBg(normal, stroke))
        }
    }

    /**
     * Nạp Settings từ SharedPreferences và áp dụng lên view đã dựng:
     * theme (phím/panel/gợi ý/popup), chiều cao + cỡ chữ phím, hàng số,
     * phím sticker. Các toggle hành vi đọc qua [settings] ngay tại luồng
     * phím. Gọi ở onCreateInputView/onStartInputView/onWindowShown.
     */
    private fun applySettings() {
        // Đồng bộ dữ liệu Settings có thể đã đổi ngoài IME (xóa từ
        // đã học, tắt/xóa clipboard): chỉ ở đây khi bàn phím hiện,
        // không phải mỗi phím. Cache bộ nhớ là nguồn sự thật khi
        // prefs không đổi từ bên ngoài (B1/B2 audit v2.5).
        syncLearnedFromPrefs()
        syncClipboardFromPrefs()
        if (rootView == null) {
            // Chưa có view: nạp snapshot hành vi nhưng KHÔNG đánh dấu
            // đã áp dụng — onCreateInputView sẽ áp lên view mới dựng
            // (bản cũ đánh dấu rồi bỏ qua, theme/chiều cao không ăn).
            settings = KeyboardSettings.load(prefs)
            appliedSnapshot = null
            return
        }
        if (!settingsDirty && appliedSnapshot != null) {
            // Mở bàn phím gọi applySettings 2 lần (onStartInputView +
            // onWindowShown) và prefs không đổi: không nạp prefs,
            // không dựng lại drawable/layout cho ~80 phím.
            return
        }
        val loaded = KeyboardSettings.load(prefs)
        settingsDirty = false
        if (loaded == appliedSnapshot) {
            settings = loaded
            return
        }
        settings = loaded
        appliedSnapshot = loaded
        val pal = settings.palette
        rootView?.setBackgroundColor(pal.keyboardBg)
        if (::keyboardContainer.isInitialized) {
            keyboardContainer.applyStyle(settings)
        }
        refreshKeyLabels()
        applyPanelTheme()
        applyClipboardTheme()
        applyImeSettingsTheme()
        applyTranslateTheme()
        applyPanelGeometry()
        if (imeMode != ImeMode.SEARCH) setPanelExpanded(true)
        refreshSuggestions()
    }

    /** Màu panel theo theme (v2.9): nền, tab pill, chip, danh
     *  mục, ô tìm, nút, dải gợi ý, credit — đủ 4 theme, đồng bộ
     *  palette bàn phím Canvas. */
    private fun applyPanelTheme() {
        if (!::stickerPanel.isInitialized) return
        val pal = settings.palette
        stickerPanel.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = floatArrayOf(
                dp(16).toFloat(), dp(16).toFloat(),
                dp(16).toFloat(), dp(16).toFloat(),
                0f, 0f, 0f, 0f,
            )
            setColor(pal.panelBg)
        }
        panelDivider?.setBackgroundColor(pal.divider)
        emojiSuggestDivider?.setBackgroundColor(pal.divider)
        emojiSuggestContainer?.setBackgroundColor(pal.panelBg)
        if (::queryView.isInitialized) {
            queryView.background = roundedBg(pal.keyBg, pal.divider, radiusDp = 24)
            queryView.setTextColor(pal.mutedText)
        }
        if (::klipyStatus.isInitialized) {
            klipyStatus.setTextColor(pal.mutedText)
        }
        mineEmptyText?.setTextColor(pal.mutedText)
        panelCreditView?.let {
            it.background = roundedBg(pal.funcBg, radiusDp = 10)
            it.setTextColor(pal.mutedText)
        }
        // Nút chính accent: pill vẽ 40dp trong vùng chạm 48dp.
        for (btn in listOfNotNull(
            panelSearchBtn, panelGetKeyBtn, panelCreateBtn,
        )) {
            compactButton(btn)
            btn.background = pillBackground(
                pal.accent, pal.accentPressed, 0, 4, 20,
            )
            btn.setTextColor(pal.onAccent)
        }
        // Nút phụ: pill funcBg vẽ 40dp (xóa tìm/mở app dán key).
        for (btn in listOfNotNull(panelClearBtn, panelOpenAppBtn)) {
            compactButton(btn)
            btn.background = pillBackground(
                pal.funcBg, pal.funcPressed, 0, 4, 20,
            )
            btn.setTextColor(pal.funcText)
        }
        // ABC về bàn phím: pill funcBg vẽ 38dp trong 56x48dp.
        panelBackBtn?.let {
            compactButton(it)
            it.background = pillBackground(
                pal.funcBg, pal.funcPressed, 2, 5, 19,
            )
            it.setTextColor(pal.keyText)
        }
        emojiSuggestClose?.let {
            compactButton(it)
            // Vùng chạm 48x48dp trong hàng tiêu đề gợi ý,
            // pill nhấn inset đều 6dp.
            fun closePill(color: Int): InsetDrawable =
                InsetDrawable(
                    roundedBg(color, radiusDp = 18),
                    dp(6), dp(6), dp(6), dp(6),
                )
            it.background = StateListDrawable().apply {
                addState(
                    intArrayOf(android.R.attr.state_pressed),
                    closePill(pal.funcPressed),
                )
                addState(intArrayOf(), closePill(Color.TRANSPARENT))
            }
            it.setTextColor(pal.mutedText)
        }
        // Overlay gợi ý nuốt chạm, không xuyên xuống lưới
        // bên dưới. Credit KLIPY chỉ là nhãn ghi nguồn,
        // KHÔNG clickable (tester v4.8): trước đây clickable
        // mà không có OnClickListener nên thành vùng chết
        // nuốt chạm sticker góc dưới-phải lưới.
        emojiSuggestContainer?.isClickable = true
        panelCreditView?.isClickable = false
        // Icon vector thay emoji/glyph: tab biểu cảm + nút đóng
        // dải gợi ý/xóa tìm, tint theo trạng thái/theme.
        if (::tabEmoji.isInitialized) {
            tabEmoji.text = ""
            val emojiIcon = ContextCompat.getDrawable(
                this, R.drawable.ic_emoji,
            )?.mutate()
            emojiIcon?.setBounds(0, 0, dp(24), dp(24))
            emojiIcon?.setTint(
                if (currentPack == "emoji") pal.onAccent
                else pal.mutedText,
            )
            tabEmoji.setCompoundDrawables(
                emojiIcon, null, null, null,
            )
            tabEmoji.compoundDrawablePadding = 0
        }
        for (btn in listOfNotNull(emojiSuggestClose, panelClearBtn)) {
            btn.text = ""
            val closeIcon = ContextCompat.getDrawable(
                this, R.drawable.ic_close,
            )?.mutate()
            closeIcon?.setBounds(0, 0, dp(20), dp(20))
            closeIcon?.setTint(pal.mutedText)
            btn.setCompoundDrawables(closeIcon, null, null, null)
            btn.compoundDrawablePadding = 0
        }
        emojiCategoryDeleteBtn?.let {
            val delIcon = ContextCompat.getDrawable(
                this, R.drawable.ic_delete,
            )?.mutate()
            delIcon?.setBounds(0, 0, dp(22), dp(22))
            delIcon?.setTint(pal.mutedText)
            it.setCompoundDrawables(delIcon, null, null, null)
            it.compoundDrawablePadding = 0
        }
        if (::tabBundled.isInitialized) updateTabs(currentPack)
        styleGroupChips()
        emojiSectionTitle?.setTextColor(pal.keyText)
        emojiSuggestStatus?.setTextColor(pal.mutedText)
        styleEmojiCategories()
        stickerAdapter?.refreshTheme()
        emojiSuggestAdapter?.refreshTheme()
        emojiAdapter?.refreshTheme()
    }

    /** Shift đổi: canvas vẽ lại nhãn chữ + phím Shift, không dựng view. */
    private fun refreshKeyLabels() {
        if (!::keyboardContainer.isInitialized) return
        keyboardContainer.setShift(
            shiftOn, shiftState == ShiftState.LOCKED,
        )
    }

    private var symbolPage2 = false

    private fun setSymbolMode(on: Boolean, page2: Boolean = false) {
        symbolMode = on
        symbolPage2 = on && page2
        if (::keyboardContainer.isInitialized) {
            keyboardContainer.setSymbolMode(on, page2)
        }
    }

    private fun haptic(v: View, kind: Int) {
        if (settings.haptic) v.performHapticFeedback(kind)
    }

    /**
     * Âm thanh khi gõ (Settings, mặc định tắt như Gboard): dùng hiệu ứng
     * phím hệ thống của Android, tôn trọng cài đặt âm thanh chạm của máy
     * (SOUND_EFFECTS_ENABLED tắt thì không kêu dù Settings bật).
     */
    private fun keySound(key: String) {
        if (!settings.keySound) return
        // Cờ âm thanh hệ thống cache 5 giây: bản cũ truy vấn content
        // provider + getSystemService ở MỖI phím bấm.
        val now = SystemClock.elapsedRealtime()
        if (now - systemSoundCheckedAtMs > 5_000L) {
            systemSoundCheckedAtMs = now
            systemSoundOn = AndroidSettings.System.getInt(
                contentResolver,
                AndroidSettings.System.SOUND_EFFECTS_ENABLED, 1,
            ) != 0
        }
        if (!systemSoundOn) return
        val effect = when (key) {
            "DEL" -> AudioManager.FX_KEYPRESS_DELETE
            "SPACE" -> AudioManager.FX_KEYPRESS_SPACEBAR
            "ENTER" -> AudioManager.FX_KEYPRESS_RETURN
            else -> AudioManager.FX_KEYPRESS_STANDARD
        }
        val manager = audioManager
            ?: (getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
                .also { audioManager = it }
        manager?.playSoundEffect(effect)
    }

    /**
     * Rung phím v5.7: đi thẳng Vibrator như Gboard, theo công
     * tắc rung trong Cài đặt của app. Trước đây dùng
     * performHapticFeedback(KEYBOARD_TAP): nhẹ, và bị hệ thống
     * nuốt hẳn khi user tắt "phản hồi chạm" của máy (Realme/
     * OPlus hay tắt sẵn) trong khi Gboard vẫn rung nhờ
     * Vibrator riêng — một phần cảm giác "gõ không đã" user
     * báo. 12ms biên độ ~38%: rõ một nhịp ngắn, không buzz.
     * Rung UI panel/toolbar giữ performHapticFeedback cũ.
     */
    private fun keyHaptic() {
        if (!settings.haptic) return
        val vib = vibrator
            ?: (getSystemService(Context.VIBRATOR_SERVICE)
                as? Vibrator).also { vibrator = it }
            ?: return
        if (!vib.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val effect = keyVibrationEffect
                ?: VibrationEffect.createOneShot(12L, 96)
                    .also { keyVibrationEffect = it }
            vib.vibrate(effect)
        } else {
            @Suppress("DEPRECATION")
            vib.vibrate(12L)
        }
    }

    /** Phản hồi 1 lần bấm phím: rung + âm thanh theo Settings. */
    private fun keyFeedback(v: View, key: String) {
        keyHaptic()
        keySound(key)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // ================= Xử lý phím =================

    /**
     * Chot space dang cho truoc phim ke tiep (khoa thu tu
     * B4). [inline] = caller dang la than mot action trong
     * hang doi FIFO (onKeyNow/onBackspaceNow/...): pending
     * xuong TRUOC phim dang chay nen phai chay ngay tai day,
     * qua runKeyAction se xep sau than phim chu dang chay
     * truc tiep thanh [c,SPACE] dao thu tu (B1 v7.1 vong 2).
     * Caller ngoai hang doi (listener cham) xep hang nhu cu:
     * pending vao hang truoc phim kich hoat flush.
     */
    private fun flushPendingSpace(inline: Boolean = false) {
        if (pendingSpace) {
            pendingSpace = false
            if (inline) onSpaceNow() else onSpace()
        }
    }

    /** Kết thúc cử chỉ space (thả/hủy/đổi field/ẩn bàn phím). */
    private fun resetSpaceGesture() {
        pendingSpace = false
        spaceOwnerPointerId = NO_POINTER
    }

    /**
     * Delete đang chờ lần xóa đầu (trì hoãn 100ms nhận diện vuốt)
     * và chưa bị tiêu thụ. Đã xóa đầu rồi (giữ >100ms) thì không
     * còn pending: repeat xảy ra sau phím chen vào là xóa mới
     * theo thời gian thật, không phải sai thứ tự.
     */
    private fun isPendingDelete(): Boolean =
        delGestureActive && !delFirstDeleteFired && !delSwiped &&
            !delFlushedByRollover &&
            delDownGeneration == inputGeneration

    /**
     * B1 v2.6-fix: phím kế tiếp xuống khi Delete đang chờ thì
     * thực hiện lần xóa đầu NGAY, trước phím kế, và tiêu thụ cử
     * chỉ (hủy repeat/vuốt/resume của lần giữ này — đối xứng
     * space đã flush thì vuốt cursor không chạy nữa). Không có
     * flush này, phím chữ commit ngay DOWN rồi thả DEL xóa mất
     * chính phím đó. Trả về true nếu đã flush.
     */
    private fun flushPendingDelete(
        inline: Boolean = false,
    ): Boolean {
        if (!isPendingDelete()) return false
        stopBackspaceRepeat()
        delFirstDeleteFired = true
        delFlushedByRollover = true
        flushingPendingDelete = true
        try {
            // inline: xem flushPendingSpace, tranh [c,DEL].
            if (inline) onBackspaceNow() else onBackspace()
        } finally {
            flushingPendingDelete = false
        }
        return true
    }

    /**
     * Flush pending space + pending delete theo đúng thứ tự
     * xuống phím. Bình thường tối đa 1 pending (DEL/SPACE xuống
     * đã flush cái kia); seq là lưới an toàn cho đường vào lạ.
     */
    private fun flushPendingInOrder(inline: Boolean = false) {
        val spacePending = pendingSpace
        val deletePending = isPendingDelete()
        when {
            spacePending && deletePending -> {
                if (pendingSpaceSeq < delDownSeq) {
                    flushPendingSpace(inline)
                    flushPendingDelete(inline)
                } else {
                    flushPendingDelete(inline)
                    flushPendingSpace(inline)
                }
            }
            spacePending -> flushPendingSpace(inline)
            deletePending -> flushPendingDelete(inline)
        }
    }

    /** Tiêu thụ Shift ONCE (chữ/số/dấu câu/ký tự phụ đều tiêu thụ). */
    private fun consumeShiftOnce() {
        if (shiftState == ShiftState.ONCE) {
            shiftState = ShiftState.OFF
            autoCapShift = false
            refreshKeyLabels()
        }
    }

    // ================= Tang editor xac dinh v7.0 =================

    /**
     * v7.13 vong 4: readback null tao pending nhung
     * verify khong noteDeferredRepair (khong co snapshot):
     * echo partial cua op (chen ook 2->5) mismatch-reset
     * huy pending truoc khi retry repair. Note khoang
     * con tro kha thi theo intended/old display.
     */
    private fun noteReadbackNullPending(
        op: DeterministicEditor.Op,
    ) {
        val intended = pendingIntendedDisplay(op)
        val oldDisplay = when (op) {
            is DeterministicEditor.Op.Replace -> op.oldDisplay
            is DeterministicEditor.Op.Append -> op.oldDisplay
            is DeterministicEditor.Op.DeleteBefore ->
                op.tailBefore
            is DeterministicEditor.Op.DeleteSelection -> ""
        }
        val expected = detEditor.expectedCursor
        val displayStart = expected -
            detEditor.editorTextLength(intended)
        detEditor.noteDeferredRepair(
            detEditor.lastCreatedBatchId(),
            expected, expected,
            displayStart +
                detEditor.editorTextLength(oldDisplay),
            possibleMin = displayStart,
            possibleMax = expected + 8,
        )
    }

    /**
     * Thuc thi ops cua [DeterministicEditor] qua InputConnection.
     * v7.1 vong 4:
     * - TYPE_NULL/key-only phan loai tu dau: phim cung cho moi
     *   op, echo expand tung phim. DEL phim cung xoa grapheme
     *   (keyDeletePresses), khong xoa theo UTF-16 phan ra.
     * - Editor thuong: Append=commitText, DeleteBefore=
     *   deleteSurroundingText, DeleteSelection=commitText(""),
     *   Replace=replaceText API34 khi range tuyet doi con
     *   chung minh duoc (con tro that, extra da hoc het,
     *   anh chup hau to display cu khop), khong thi
     *   delete+commit tuong doi trong batch.
     * - False/throw KHONG fallback mu: ca hai deu di hau
     *   kiem doc lai nhu nhau. Anh chup display moi (OK,
     *   gom false/throw-sau-khi-da-lam) khong gui lai nhan
     *   doi; anh chup chung minh repair (NOT_DONE/partial/
     *   delete/commit swallowed) thi HOAN repair sang op
     *   sau doc lai (vong 5: readback+extracted cung stale
     *   sau false-after-do, repair ngay nhan doi cooook/cc),
     *   tru extracted chung minh OK thi xong ngay. Op sau
     *   doc lai con loi moi repair, retry toi da 3 lan moi
     *   lan chung minh bang anh chup tuoi.
     * - Lenh tra true ma true-not-do (vong 5): Append
     *   boundary/verifyAlways + DeleteBefore moi count
     *   (gom count1) + Replace deu hau kiem; ung vien
     *   NOT_DONE/partial phai duoc extracted tuoi xac nhan
     *   moi repair ngay, extracted OK la readback stale,
     *   extracted null/UNKNOWN thi hoan pending sang op
     *   sau. Readback null + lenh true thi tin lenh (editor
     *   khong cho doc vinh vien khong bi pending chan phim).
     * - Hau kiem khong gioi han do dai van ban: cua so hau
     *   to + con tro tuyet doi tu extracted text, mo ho thi
     *   mo rong cua so toi con tro ky vong khong tran.
     *   Readback null + lenh false/throw hoan hau kiem sang
     *   op sau (pending), van null thi bo token truoc khi
     *   op sau xoa nham cong don loi. Pending huy khi
     *   diverged/Enter/clear (xem PendingVerify).
     * - Append chu trong token hau kiem khi false/throw, ky
     *   tu phan ra chua hoc dang, text nhieu ky tu, thay
     *   vung chon hoac verifyAlways (boundary/commit truc
     *   tiep). O mat khau khong hau kiem lenh true (readback
     *   che/null khong chung minh duoc, repair se nhan doi).
     */

    private fun executeDetOps(
        ops: List<DeterministicEditor.Op>,
    ): Boolean {
        // v7.13: ops rong (finalize dang cuoi trung
        // display) van phai retry pending verify truoc
        // bien commit/Enter: verdict NOT_DONE/stale hoan
        // tu phim truoc chua sua ma da gui thi chu sai
        // (iso con i sac) bi gui di, pending bi huy theo
        // clear. Chi bo qua khi khong con pending.
        if (ops.isEmpty() && pendingVerifies.isEmpty()) {
            return true
        }
        val ic = currentInputConnection ?: run {
            cancelPendingVerifies()
            detEditor.noteCursorMoved()
            resetTokenModel()
            return false
        }
        // Hau kiem hoan tu op truoc: doc lai + sua op cu
        // truoc khi op moi chay khi snapshot chung minh
        // duoc (verdict novel/suffix proof/settle).
        // v7.13 vong 3: verdict mo ho con stale sau keo
        // qua space/Enter/phim ke thi CARRY pending qua
        // op moi dung thu tu, khong abandon/block phim
        // user, khong repair tren snapshot stale nhan doi
        // (isiso/thisisa/characterr). Chi ABANDONED
        // (repair chung minh that bai het luot) moi chan.
        if (!retryPendingVerifies(ic)) {
            return false
        }
        val carriedPending = pendingVerifies.toList()
        val keyEventsOnly = isKeyEventsOnlyField()
        // O mat khau readback che/null: khong hau kiem lenh
        // true, repair theo anh chup che se nhan doi/xoa thua.
        val verifyTrueOps = !isPasswordField()
        var allOk = true
        var deletePresses = 0
        var surroundingDeleteCount = 0
        val typedLengths = mutableListOf<Int>()
        fun delKey() {
            deletePresses++
            safeSendDownUpKeyEvents(
                android.view.KeyEvent.KEYCODE_DEL,
            )
        }
        fun keyDelete(count: Int, selectionLength: Int) {
            // Phim DEL dau an tron vung chon neu co, sau do moi
            // xoa count grapheme truoc vung chon.
            repeat(count + if (selectionLength > 0) 1 else 0) {
                delKey()
            }
        }
        fun keyCommit(text: String) {
            if (text.isNotEmpty()) {
                val lengths = sendTextAsKeyEvents(text)
                    .toMutableList()
                if (lengths.isNotEmpty()) {
                    // Editor phan ra chu go phim cung theo
                    // dang da hoc tung ky tu/thanh phan: con
                    // tro tien them extra thuc te o buoc cuoi.
                    lengths[lengths.lastIndex] +=
                        detEditor.decomposedExtra(text)
                }
                typedLengths.addAll(lengths)
            }
        }
        val replaceOpsToVerify = mutableListOf<
            Pair<DeterministicEditor.Op.Replace, Boolean>>()
        val appendOpsToVerify = mutableListOf<
            Pair<DeterministicEditor.Op.Append, Boolean>>()
        val deleteOpsToVerify = mutableListOf<
            Pair<DeterministicEditor.Op.DeleteBefore, Boolean>>()
        var deleteSelectionFailed = false
        var deleteSelectionOp:
            DeterministicEditor.Op.DeleteSelection? = null
        safeBeginBatchEdit(ic)
        try {
            for (op in ops) {
                when (op) {
                    is DeterministicEditor.Op.Append -> {
                        if (keyEventsOnly) {
                            if (op.text.isEmpty() &&
                                op.selectionLength > 0
                            ) {
                                delKey()
                            } else {
                                keyCommit(op.text)
                            }
                        } else if (op.text.isNotEmpty() ||
                            op.selectionLength > 0
                        ) {
                            val committed = try {
                                ic.commitText(op.text, 1)
                            } catch (e: Exception) {
                                false
                            }
                            if (!committed) {
                                allOk = false
                                appendOpsToVerify.add(op to true)
                            } else if (verifyTrueOps) {
                                // v7.13: hau kiem MOI append ke
                                // ca chu don trong token. Editor
                                // controlled nuot append chu don
                                // tra true (true-not-do) truoc day
                                // khong hau kiem nen mat chu vinh
                                // vien, op sau xoa/commit theo
                                // display gia dinh sai lam mat/
                                // nhan doi chu (character mat a).
                                // Anh chup stale thi verdict
                                // NOT_DONE hoan sang op sau +
                                // xac nhan doc lan hai truoc
                                // repair, khong chen lai nhan doi.
                                appendOpsToVerify.add(op to false)
                            }
                        }
                    }
                    is DeterministicEditor.Op.Replace -> {
                        if (keyEventsOnly) {
                            keyDelete(
                                op.keyDeletePresses,
                                op.selectionLength,
                            )
                            keyCommit(op.text)
                        } else {
                            var effectiveOp = op
                            var commandFailed = false
                            val expectedBeforeLen =
                                op.replaceEnd - op.selectionLength
                            val api34 =
                                android.os.Build.VERSION.SDK_INT >= 34
                            // Anh chup hau to display cu (cua
                            // so hau to, khong doc ca van ban
                            // dai): hoc dang tung ky tu +
                            // deleteCount that + chung minh
                            // range con dung.
                            val snapshotWindow =
                                detEditor.nfdLength(
                                    op.oldDisplay,
                                ) + 2
                            val snapshot =
                                if (op.oldDisplay.isNotEmpty()) {
                                    readTextBeforeCursor(
                                        ic, snapshotWindow,
                                    )
                                } else {
                                    null
                                }
                            if (snapshot != null) {
                                effectiveOp = detEditor
                                    .analyzeReplaceBefore(
                                        snapshot, op,
                                    )
                            }
                            // Range tuyet doi chi dung khi hau
                            // to display cu con khop va vi tri
                            // chon thuc te (extracted) khong
                            // lech moc du doan: app da gui+xoa
                            // sach/tap cho khac thi delete+
                            // commit tuong doi tai con tro
                            // that (B3), khong replaceText
                            // range cu vao vung khac.
                            val suffixMismatch =
                                snapshot != null &&
                                    op.oldDisplay.isNotEmpty() &&
                                    !detEditor.nfc(snapshot)
                                        .endsWith(op.oldDisplay)
                            val selectionRange =
                                if (api34 &&
                                    effectiveOp.replaceStart >= 0
                                ) {
                                    readSelectionRange(ic)
                                } else {
                                    null
                                }
                            val rangeProvenStale = api34 &&
                                effectiveOp.replaceStart >= 0 &&
                                (suffixMismatch ||
                                    (snapshot?.let { before ->
                                        before.length <
                                            snapshotWindow &&
                                            before.length <
                                            expectedBeforeLen
                                    } == true) ||
                                    (selectionRange == null &&
                                        detEditor
                                            .hasUnaccountedExtra()) ||
                                    selectionRange?.let {
                                        (start, end) ->
                                        start !=
                                            effectiveOp.replaceStart +
                                            effectiveOp.deleteCount ||
                                            end !=
                                            effectiveOp.replaceEnd
                                    } == true)
                            var useReplaceText = api34 &&
                                effectiveOp.replaceStart >= 0 &&
                                effectiveOp.replaceEnd >=
                                effectiveOp.replaceStart &&
                                !rangeProvenStale
                            if (useReplaceText) {
                                try {
                                    if (!ic.replaceText(
                                            effectiveOp.replaceStart,
                                            effectiveOp.replaceEnd,
                                            effectiveOp.text, 1, null,
                                        )
                                    ) {
                                        allOk = false
                                        commandFailed = true
                                    }
                                } catch (e: Exception) {
                                    // Throw sau khi da lam/mot
                                    // phan cung di hau kiem nhu
                                    // false, khong fallback
                                    // delete+commit mu gay
                                    // cooook/co^ k/ook.
                                    allOk = false
                                    commandFailed = true
                                }
                            }
                            if (!useReplaceText &&
                                !commandFailed
                            ) {
                                val deleted = try {
                                    ic.deleteSurroundingText(
                                        effectiveOp.deleteCount, 0,
                                    )
                                } catch (e: Exception) {
                                    false
                                }
                                if (!deleted) {
                                    allOk = false
                                    commandFailed = true
                                } else {
                                    surroundingDeleteCount =
                                        effectiveOp.deleteCount
                                }
                                if (effectiveOp.text.isNotEmpty() ||
                                    effectiveOp.selectionLength > 0
                                ) {
                                    val committed = try {
                                        ic.commitText(
                                            effectiveOp.text, 1,
                                        )
                                    } catch (e: Exception) {
                                        false
                                    }
                                    if (!committed) {
                                        allOk = false
                                        commandFailed = true
                                    }
                                }
                            }
                            replaceOpsToVerify.add(
                                effectiveOp to commandFailed,
                            )
                        }
                    }
                    is DeterministicEditor.Op.DeleteBefore -> {
                        if (keyEventsOnly) {
                            keyDelete(
                                op.keyDeletePresses,
                                op.selectionLength,
                            )
                        } else {
                            val deleted = try {
                                ic.deleteSurroundingText(
                                    op.count, 0,
                                )
                            } catch (e: Exception) {
                                false
                            }
                            if (!deleted) {
                                allOk = false
                                deleteOpsToVerify.add(op to true)
                            } else {
                                surroundingDeleteCount = op.count
                                // Vong 5: hau kiem moi count gom
                                // count1 true-not-do (xoa bi nuot
                                // ma tra true, chu con lai gay
                                // lech token sau). Extracted tuoi
                                // phan biet stale readback trong
                                // verifyAndRepairDelete.
                                if (verifyTrueOps) {
                                    deleteOpsToVerify.add(
                                        op to false,
                                    )
                                }
                            }
                        }
                    }
                    is DeterministicEditor.Op.DeleteSelection -> {
                        if (keyEventsOnly) {
                            delKey()
                        } else {
                            val committed = try {
                                ic.commitText("", 1)
                            } catch (e: Exception) {
                                false
                            }
                            if (!committed) {
                                allOk = false
                                deleteSelectionFailed = true
                            }
                            // v7.13 vong 2: hau kiem ca lenh
                            // true (true-not-do con vung chon)
                            // tru o mat khau readback che;
                            // vung chon stale sau thi hoan DEL
                            // sang pending, khong DEL thua.
                            if (!committed || verifyTrueOps) {
                                deleteSelectionOp = op
                            }
                        }
                    }
                }
            }
        } finally {
            safeEndBatchEdit(ic)
        }
        if (keyEventsOnly) {
            detEditor.expandLastEchoKeyEventSequence(
                deletePresses, typedLengths,
                surroundingDeleteCount,
            )
        }
        for ((op, commandFailed) in replaceOpsToVerify) {
            val outcome =
                verifyAndRepairReplace(ic, op, commandFailed)
            if (outcome == VerifyOutcome.DEFERRED ||
                    outcome ==
                    VerifyOutcome.DEFERRED_AFTER_REPAIR ||
                outcome == VerifyOutcome.READBACK_NULL
            ) {
                if (outcome ==
                    VerifyOutcome.READBACK_NULL
                ) {
                    noteReadbackNullPending(op)
                }
                pendingVerifies.add(
                    PendingVerify(
                        op, commandFailed,
                        detEditor.expectedCursor,
                        detEditor.lastCreatedBatchId(),
                    ),
                )
            }
        }
        for ((op, commandFailed) in appendOpsToVerify) {
            val outcome =
                verifyAndRepairAppend(ic, op, commandFailed)
            if (outcome == VerifyOutcome.DEFERRED ||
                    outcome ==
                    VerifyOutcome.DEFERRED_AFTER_REPAIR ||
                outcome == VerifyOutcome.READBACK_NULL
            ) {
                if (outcome ==
                    VerifyOutcome.READBACK_NULL
                ) {
                    noteReadbackNullPending(op)
                }
                pendingVerifies.add(
                    PendingVerify(
                        op, commandFailed,
                        detEditor.expectedCursor,
                        detEditor.lastCreatedBatchId(),
                    ),
                )
            }
        }
        for ((op, commandFailed) in deleteOpsToVerify) {
            val outcome =
                verifyAndRepairDelete(ic, op, commandFailed)
            if (outcome == VerifyOutcome.DEFERRED ||
                    outcome ==
                    VerifyOutcome.DEFERRED_AFTER_REPAIR ||
                outcome == VerifyOutcome.READBACK_NULL
            ) {
                if (outcome ==
                    VerifyOutcome.READBACK_NULL
                ) {
                    noteReadbackNullPending(op)
                }
                pendingVerifies.add(
                    PendingVerify(
                        op, commandFailed,
                        detEditor.expectedCursor,
                        detEditor.lastCreatedBatchId(),
                    ),
                )
            }
        }
        deleteSelectionOp?.let { op ->
            val outcome = verifyDeleteSelection(ic, op)
            if (outcome == VerifyOutcome.DEFERRED ||
                    outcome ==
                    VerifyOutcome.DEFERRED_AFTER_REPAIR ||
                outcome == VerifyOutcome.READBACK_NULL
            ) {
                if (outcome ==
                    VerifyOutcome.READBACK_NULL
                ) {
                    noteReadbackNullPending(op)
                }
                pendingVerifies.add(
                    PendingVerify(
                        op, deleteSelectionFailed,
                        detEditor.expectedCursor,
                        detEditor.lastCreatedBatchId(),
                    ),
                )
            }
        }
        // v7.13 vong 3: pending carry qua op nay thi
        // suffix intended cong net effect cua op; op
        // ghi de/xoa vao vung pending thi pending cu bi
        // supersede boi op moi (verify cua op moi chiu
        // trach nhiem dang cuoi), khong repair chong.
        if (ops.isNotEmpty() && carriedPending.isNotEmpty()) {
            for (item in carriedPending) {
                if (!applyOpsToPendingSuffix(item, ops)) {
                    pendingVerifies.remove(item)
                    detEditor.removeDeferredRepair(
                        item.batchId,
                    )
                }
            }
            // Boundary vua chay (space/Enter newline/dau
            // cau) tao suffix co dau phan cach: retry
            // ngay sau boundary, snapshot chua suffix la
            // bang chung fresh repair loi that tai settle
            // space (is + space -> iso + space), snapshot
            // stale khong chua suffix thi carry tiep
            // khong nhan doi.
            if (carriedPending.any {
                    it in pendingVerifies &&
                        it.suffixKnown &&
                        (it.suffix.length >= 2 ||
                            it.suffix.any { ch ->
                                !ch.isLetterOrDigit()
                            })
                }
            ) {
                retryPendingVerifies(ic)
            }
        }
        schedulePendingSettle()
        return allOk
    }

    /** Dang intended cuoi cua op pending. */
    private fun pendingIntendedDisplay(
        op: DeterministicEditor.Op,
    ): String = when (op) {
        is DeterministicEditor.Op.Replace -> op.newDisplay
        is DeterministicEditor.Op.Append -> op.newDisplay
        is DeterministicEditor.Op.DeleteBefore ->
            if (op.tailBefore.endsWith(op.deletedText) &&
                op.deletedText.isNotEmpty()
            ) {
                op.tailBefore.dropLast(op.deletedText.length)
            } else {
                op.tailBefore
            }
        is DeterministicEditor.Op.DeleteSelection -> ""
    }

    /**
     * Cong net effect [ops] vao suffix intended cua
     * pending carry. Tra false khi pending bi supersede
     * (op sau ghi de/xoa vao vung pending, suffix qua
     * dai) de caller bo pending thay vi repair chong.
     */
    private fun applyOpsToPendingSuffix(
        item: PendingVerify,
        ops: List<DeterministicEditor.Op>,
    ): Boolean {
        val intended = pendingIntendedDisplay(item.op)
        var tail = intended + item.suffix
        for (op in ops) {
            when (op) {
                is DeterministicEditor.Op.Append -> {
                    if (item.op is
                        DeterministicEditor.Op.DeleteSelection
                    ) {
                        // Go tiep thay vung chon con lai
                        // hoac chen tai con tro da xoa:
                        // pending DEL bi supersede, DEL
                        // sau se xoa nham ky tu moi.
                        return false
                    }
                    if (op.selectionLength > 0) {
                        item.suffixKnown = false
                    } else {
                        tail += op.text
                    }
                }
                is DeterministicEditor.Op.Replace -> {
                    when {
                        op.oldDisplay.isNotEmpty() &&
                            tail.endsWith(op.oldDisplay) -> {
                            tail = tail.dropLast(
                                op.oldDisplay.length,
                            ) + op.newDisplay
                            if (!tail.startsWith(intended)) {
                                // Op sau bien doi/ghi de ca
                                // vung pending (finalize/
                                // tone tren token chua
                                // pending): verify op sau
                                // chiu dang cuoi.
                                return false
                            }
                        }
                        op.oldDisplay.isEmpty() ->
                            tail += op.text
                        else -> item.suffixKnown = false
                    }
                }
                is DeterministicEditor.Op.DeleteBefore -> {
                    if (tail.length >= op.count) {
                        tail = tail.dropLast(op.count)
                        if (tail.length < intended.length) {
                            return false
                        }
                    } else {
                        return false
                    }
                }
                is DeterministicEditor.Op.DeleteSelection ->
                    item.suffixKnown = false
            }
        }
        item.suffix = if (tail.startsWith(intended)) {
            tail.drop(intended.length)
        } else {
            item.suffixKnown = false
            item.suffix
        }
        return item.suffix.length <= 64
    }

    /**
     * Retry pending FIFO, toi da 2 pass khi mot pending
     * giai quyet mo duong cho pending truoc (suffix cua
     * pending truoc chua dang intended cua pending sau).
     * DEFERRED/READBACK_NULL carry qua op ke, chi
     * ABANDONED chan op moi. [settle] = Handler hen sau
     * khi dung go, [beforeSend] = Enter gui: chi repair
     * khi chung minh duoc, mo ho thi giu pending cho
     * caller huy truoc action, khong nhan doi/resurrect.
     */
    private fun retryPendingVerifies(
        ic: android.view.inputmethod.InputConnection,
        settle: Boolean = false,
        beforeSend: Boolean = false,
    ): Boolean {
        if (retryingPendingVerify ||
            pendingVerifies.isEmpty()
        ) {
            return true
        }
        retryingPendingVerify = true
        var blocked = false
        try {
            var passes = 0
            while (pendingVerifies.isNotEmpty() &&
                passes < 2
            ) {
                passes++
                val items = pendingVerifies.toList()
                pendingVerifies.clear()
                var resolvedAny = false
                for (item in items) {
                    if (settle) item.settleAttempts++
                    val outcome = when (val op = item.op) {
                        is DeterministicEditor.Op.Replace ->
                            verifyAndRepairReplace(
                                ic, op, item.commandFailed,
                                item.expectedCursor,
                                item.batchId,
                                isPendingRetry = true,
                                pendingItem = item,
                                settleAttempt =
                                if (settle) {
                                    item.settleAttempts
                                } else {
                                    0
                                },
                                beforeSend = beforeSend,
                            )
                        is DeterministicEditor.Op.Append ->
                            verifyAndRepairAppend(
                                ic, op, item.commandFailed,
                                item.expectedCursor,
                                item.batchId,
                                isPendingRetry = true,
                                pendingItem = item,
                                settleAttempt =
                                if (settle) {
                                    item.settleAttempts
                                } else {
                                    0
                                },
                                beforeSend = beforeSend,
                            )
                        is DeterministicEditor.Op.DeleteBefore ->
                            verifyAndRepairDelete(
                                ic, op, item.commandFailed,
                                item.batchId,
                                isPendingRetry = true,
                                pendingItem = item,
                                settleAttempt =
                                if (settle) {
                                    item.settleAttempts
                                } else {
                                    0
                                },
                                beforeSend = beforeSend,
                            )
                        is DeterministicEditor.Op.DeleteSelection ->
                            verifyDeleteSelection(
                                ic, op,
                                isPendingRetry = true,
                                settleAttempt =
                                if (settle) {
                                    item.settleAttempts
                                } else {
                                    0
                                },
                                beforeSend = beforeSend,
                            )
                    }
                    when (outcome) {
                        VerifyOutcome.DONE -> {
                            resolvedAny = true
                            detEditor.removeDeferredRepair(
                                item.batchId,
                            )
                        }
                        VerifyOutcome.DEFERRED,
                        VerifyOutcome.READBACK_NULL -> {
                            item.deferrals++
                            if (item.deferrals <= 128 &&
                                item.suffix.length <= 64
                            ) {
                                pendingVerifies.add(item)
                            } else {
                                detEditor
                                    .removeDeferredRepair(
                                        item.batchId,
                                    )
                            }
                        }
                        VerifyOutcome
                            .DEFERRED_AFTER_REPAIR -> {
                            item.repairAttempts++
                            item.deferrals++
                            pendingVerifies.add(item)
                        }
                        VerifyOutcome.ABANDONED -> {
                            blocked = true
                            detEditor.removeDeferredRepair(
                                item.batchId,
                            )
                        }
                    }
                }
                if (!resolvedAny) break
            }
            if (pendingVerifies.isEmpty()) {
                detEditor.clearDeferredRepair()
                mainHandler.removeCallbacks(
                    pendingSettleRunnable,
                )
            }
        } finally {
            retryingPendingVerify = false
        }
        return !blocked
    }

    /**
     * Handler settle khi user dung go: retry pending,
     * con mo ho thi hen lai toi da 64 lan settle roi bo
     * pending (khong repair mu vinh vien, khong chan
     * phim). Diverged/gui+xoa thi huy, khong hoi chu.
     */
    private fun settlePendingVerifies() {
        if (pendingVerifies.isEmpty()) return
        val ic = currentInputConnection ?: run {
            cancelPendingVerifies()
            return
        }
        if (detEditor.awaitingSendClear ||
            detEditor.selectionClearDiverged
        ) {
            cancelPendingVerifies()
            return
        }
        retryPendingVerifies(ic, settle = true)
        if (pendingVerifies.isNotEmpty()) {
            if (pendingVerifies.all {
                    it.settleAttempts >= 64
                }
            ) {
                cancelPendingVerifies()
            } else {
                mainHandler.removeCallbacks(
                    pendingSettleRunnable,
                )
                mainHandler.postDelayed(
                    pendingSettleRunnable, 180L,
                )
            }
        }
    }

    /**
     * Enter gui: settle pending truoc action chi khi
     * snapshot chung minh loi that (novel/suffix proof).
     * Mo ho stale che thi khong repair: repair tren
     * snapshot stale nhan doi chu trong tin gui, giu
     * pending qua clear hoi chu sang tin moi. Tradeoff
     * loi that mo ho dung luc gui co the gui chu sai.
     */
    private fun settlePendingBeforeSend() {
        val ic = currentInputConnection ?: return
        retryPendingVerifies(ic, beforeSend = true)
    }

    /** Anh chup hau kiem + con tro tuyet doi thuc te. */
    private data class ReadbackSnapshot(
        val text: String,
        val actualCursor: Int,
    )

    /**
     * Vung chon tuyet doi tu extracted text (startOffset +
     * selectionStart/End), null khi editor khong cho doc.
     * Con tro tuyet doi khong gioi han do dai van ban ma
     * khong phai doc ca van ban truoc con tro.
     */
    private fun readSelectionRange(
        ic: android.view.inputmethod.InputConnection,
    ): Pair<Int, Int>? {
        val request =
            android.view.inputmethod.ExtractedTextRequest()
        request.hintMaxChars = 64
        request.hintMaxLines = 1
        val extracted = try {
            ic.getExtractedText(request, 0)
        } catch (e: Exception) {
            null
        } ?: return null
        if (extracted.selectionStart < 0 ||
            extracted.selectionEnd < extracted.selectionStart ||
            extracted.startOffset < 0
        ) {
            return null
        }
        return (extracted.startOffset +
            extracted.selectionStart) to
            (extracted.startOffset + extracted.selectionEnd)
    }

    private fun readVerifySnapshot(
        ic: android.view.inputmethod.InputConnection,
        window: Int,
    ): ReadbackSnapshot? {
        val before = readTextBeforeCursor(ic, window)
            ?: return null
        val actualCursor = if (before.length < window) {
            // Cua so vuot dau van ban: do dai anh chup la
            // vi tri con tro thuc te.
            before.length
        } else {
            readSelectionRange(ic)?.first ?: -1
        }
        return ReadbackSnapshot(before, actualCursor)
    }

    /**
     * Anh chup extracted doc lap de xac nhan verdict repair
     * khi lenh false/throw: readback thu nhat stale (anh
     * cu du lenh da lam) ma extracted cho display moi thi
     * khong repair nhan doi. Extracted cung stale/null
     * thi khong phan biet duoc voi chua lam that.
     */
    private fun readExtractedSnapshot(
        ic: android.view.inputmethod.InputConnection,
        window: Int,
    ): ReadbackSnapshot? {
        val request =
            android.view.inputmethod.ExtractedTextRequest()
        request.hintMaxChars = window
        request.hintMaxLines = 0
        val extracted = try {
            ic.getExtractedText(request, 0)
        } catch (e: Exception) {
            null
        } ?: return null
        val text = extracted.text?.toString() ?: return null
        if (extracted.selectionStart < 0) return null
        val end = minOf(extracted.selectionStart, text.length)
        val snapshot = text.substring(
            maxOf(0, end - window), end,
        )
        val actualCursor = if (extracted.startOffset >= 0) {
            extracted.startOffset + end
        } else if (end < window) {
            end
        } else {
            -1
        }
        return ReadbackSnapshot(snapshot, actualCursor)
    }

    /**
     * Hau kiem sau Replace (vong 5):
     * - Anh chup OK: xong, gom false/throw-sau-khi-da-lam.
     * - Ung vien repair (NOT_DONE/PARTIAL/DELETE_SWALLOWED/
     *   COMMIT_SWALLOWED, gom true-not-do qua notDonePossible):
     *   extracted doc lap xac nhan OK thi readback stale,
     *   xong khong repair nhan doi. Lenh false/throw ma
     *   extracted cung chung minh repair van HOAN sang op
     *   sau (DEFERRED/pending): ca hai duong doc co the cung
     *   stale sau false-after-do, repair ngay nhan doi
     *   cooook. v7.13 vong 2: moi verdict repair luot dau
     *   (ke ca lenh true + extracted/confirm cung verdict,
     *   confirm null/throw) deu HOAN pending; chi confirm
     *   OK moi DONE, pending retry settle moi repair.
     * - Pending retry o op sau doc lai con loi moi repair,
     *   retry toi da [maxRepairAttempts] lan, moi lan anh
     *   chup tuoi chung minh con loi (+ extracted OK chan
     *   retry nhan doi khi anh chup sau repair stale).
     * - Het luot con loi: abandon token, phim sau khong xoa
     *   nham cong don. Readback null tra READBACK_NULL de
     *   caller hoan hau kiem khi lenh false/throw.
     */
    private fun verifyAndRepairReplace(
        ic: android.view.inputmethod.InputConnection,
        op: DeterministicEditor.Op.Replace,
        commandFailed: Boolean = false,
        expectedCursorOverride: Int? = null,
        batchId: Int? = null,
        isPendingRetry: Boolean = false,
        pendingItem: PendingVerify? = null,
        settleAttempt: Int = 0,
        beforeSend: Boolean = false,
    ): VerifyOutcome {
        // v7.13 vong 3 pending-retry settle tan goc:
        // verdict novel (partial/marker dao/corrupted/
        // commit-swallowed) la bang chung fresh repair
        // ngay o retry; verdict mo ho NOT_DONE (snapshot
        // = display truoc op) co the stale che loi that
        // hoac loi that chua lam, chi repair khi suffix
        // proof chung minh fresh (vong 4: settle/thoi
        // gian khong phai proof). Chua chung minh thi
        // carry pending qua space/Enter/phim ke toi cap.
        val suffix = pendingItem?.suffix ?: ""
        val suffixKnown = pendingItem?.suffixKnown ?: true
        val expectedCursorPos = expectedCursorOverride
            ?: detEditor.expectedCursor
        val detCursorAtStart = detEditor.expectedCursor
        fun currentExpected(): Int =
            if (suffix.isNotEmpty()) {
                expectedCursorPos
            } else if (detCursorAtStart >= 0 &&
                expectedCursorPos >= 0
            ) {
                expectedCursorPos +
                    (detEditor.expectedCursor - detCursorAtStart)
            } else {
                expectedCursorPos
            }
        val window = maxOf(
            detEditor.nfdLength(op.newDisplay),
            detEditor.nfdLength(op.oldDisplay) +
                detEditor.nfdLength(op.text),
        ) + detEditor.nfdLength(suffix) + 2
        var suffixRawLen = 0
        var suffixProven = false
        var lastCore: ReadbackSnapshot? = null
        var lastFull: ReadbackSnapshot? = null
        fun classify(
            snapshot: ReadbackSnapshot,
            failed: Boolean = commandFailed,
        ): DeterministicEditor.ReadbackVerdict {
            lastFull = snapshot
            val core = if (suffix.isEmpty()) {
                suffixRawLen = 0
                suffixProven = false
                snapshot
            } else {
                val rawLen = if (suffixKnown) {
                    detEditor.suffixActualLength(
                        snapshot.text, suffix,
                    )
                } else {
                    null
                } ?: run {
                    suffixRawLen = 0
                    suffixProven = false
                    lastCore = snapshot
                    return DeterministicEditor
                        .ReadbackVerdict.UNKNOWN
                }
                suffixRawLen = rawLen
                // Suffix go sau op: snapshot stale truoc
                // op khong chua suffix dai >=2 hoac co dau
                // phan cach; cursor core trong classify
                // chan trung hop hau to cu.
                suffixProven = suffix.length >= 2 ||
                    suffix.any { !it.isLetterOrDigit() }
                ReadbackSnapshot(
                    snapshot.text.dropLast(rawLen),
                    if (snapshot.actualCursor >= 0) {
                        snapshot.actualCursor - rawLen
                    } else {
                        -1
                    },
                )
            }
            lastCore = core
            return detEditor.classifyReplaceReadback(
                core.text, op,
                actualCursor = core.actualCursor,
                expectedCursorPos = currentExpected(),
                commandFailed = failed,
                notDonePossible = true,
            )
        }
        var snapshot = readVerifySnapshot(ic, window)
            ?: return VerifyOutcome.READBACK_NULL
        var verdict = classify(snapshot)
        snapshot = lastCore ?: snapshot
        fun deferred(): VerifyOutcome {
            val displayStart = currentExpected() -
                detEditor.editorTextLength(op.newDisplay)
            val prefixLen = (op.newDisplay.length -
                op.text.length).coerceIn(
                    0, op.oldDisplay.length,
                )
            detEditor.noteDeferredRepair(
                batchId ?: detEditor.lastCreatedBatchId(),
                snapshot.actualCursor + suffixRawLen,
                currentExpected() +
                    detEditor.editorTextLength(suffix),
                currentExpected() -
                    detEditor.editorTextLength(op.newDisplay) +
                    detEditor.editorTextLength(op.oldDisplay),
                possibleMin = displayStart +
                    detEditor.editorTextLength(
                        op.oldDisplay.substring(0, prefixLen),
                    ),
                possibleMax = displayStart + maxOf(
                    detEditor.editorTextLength(op.oldDisplay) + 1,
                    detEditor.editorTextLength(
                        op.oldDisplay + op.text,
                    ),
                    detEditor.editorTextLength(op.newDisplay),
                ) + suffixRawLen + 2,
            )
            return VerifyOutcome.DEFERRED
        }
        fun noteDelayedRepair() {
            detEditor.noteDelayedRepairEcho(
                batchId ?: -1,
                currentExpected() -
                    detEditor.editorTextLength(op.newDisplay),
                currentExpected() +
                    detEditor.editorTextLength(suffix),
                currentExpected() +
                    detEditor.editorTextLength(suffix),
            )
        }
        fun deferredAfterRepair(): VerifyOutcome {
            noteDelayedRepair()
            deferred()
            return VerifyOutcome.DEFERRED_AFTER_REPAIR
        }
        // v7.13 vong 4: thoi gian/settle KHONG phai
        // bang chung snapshot tuoi (stale keo >360ms
        // repair nhan doi chu). Proof tuoi that duy
        // nhat o day: suffix go sau op co mat trong
        // snapshot. Novel verdict (partial/marker dao/
        // corrupted khac moi trang thai stale kha di)
        // repair o retry/settle1 theo nhanh rieng.
        fun provenFresh(): Boolean = suffixProven
        fun withSuffix(
            plan: DeterministicEditor.RepairPlan,
        ): DeterministicEditor.RepairPlan =
            if (suffix.isEmpty()) {
                plan
            } else {
                plan.copy(
                    deleteCount = plan.deleteCount +
                        suffixRawLen,
                    text = plan.text + suffix,
                    actualCursor = if (plan.actualCursor >= 0) {
                        plan.actualCursor + suffixRawLen
                    } else {
                        -1
                    },
                    expectedCursor =
                    if (plan.expectedCursor >= 0) {
                        plan.expectedCursor +
                            detEditor.editorTextLength(suffix)
                    } else {
                        -1
                    },
                    actualDisplay = plan.actualDisplay + suffix,
                    expectedDisplay =
                    plan.expectedDisplay + suffix,
                )
            }
        // v7.5: mo rong cua so lay con tro that cho MOI
        // verdict chua OK khi chua biet con tro, khong chi
        // UNKNOWN: verdict repair dua hau to ngan (tien to
        // chung rong cua rewrite modifier dau token) tung
        // sua nham partial "w" thanh "wwh" o van ban dai
        // hon cua so hau kiem.
        fun settleRegionRepair(): VerifyOutcome? {
            // Snapshot thieu suffix/unknown form o settle
            // lan 2: vung thuc te tu displayStart toi con
            // tro khac intended tail thi repair tron vung
            // (cook mat sach chu do delete op an vao text
            // thieu), khong bo pending de chu sai.
            if (!provenFresh() ||
                (pendingItem?.repairAttempts ?: 0) >= 1
            ) {
                return null
            }
            val intended = op.newDisplay + suffix
            val oldRegion = op.oldDisplay + suffix
            val displayStart = currentExpected() -
                    detEditor.editorTextLength(op.newDisplay)
            val fullSnapshot = lastFull ?: snapshot
            val actualCursor = fullSnapshot.actualCursor
            if (displayStart < 0 || actualCursor < 0) {
                return null
            }
            val regionLen = actualCursor - displayStart
            if (regionLen < 0 ||
                regionLen >
                detEditor.nfdLength(intended) + 4 ||
                fullSnapshot.text.length < regionLen
            ) {
                return null
            }
            val actualRegion = fullSnapshot.text.takeLast(
                regionLen,
            )
            if (detEditor.nfc(actualRegion) == oldRegion &&
                verdict.name == "NOT_DONE"
            ) {
                // Dang ambiguous that: repair thuong
                // theo op, khong repair tron vung.
                return null
            }
            if (detEditor.nfc(actualRegion) == intended) {
                return VerifyOutcome.DONE
            }
            pendingItem?.lastRepairVerdict = "REGION"
            noteDelayedRepair()
            safeBeginBatchEdit(ic)
            try {
                if (regionLen > 0) {
                    try {
                        ic.deleteSurroundingText(regionLen, 0)
                    } catch (e: Exception) {
                    }
                }
                try {
                    ic.commitText(intended, 1)
                } catch (e: Exception) {
                }
            } finally {
                safeEndBatchEdit(ic)
            }
            deferred()
            return VerifyOutcome.DEFERRED_AFTER_REPAIR
        }
        if (verdict !=
            DeterministicEditor.ReadbackVerdict.OK &&
            snapshot.actualCursor < 0 &&
            expectedCursorPos >= 0 &&
            snapshot.text.length >= window
        ) {
            // Mo ho + van ban dai hon cua so hau to: mo rong
            // cua so toi con tro ky vong khong tran de lay
            // con tro thuc te.
            val expandedWindow = expectedCursorPos + window
            readVerifySnapshot(ic, expandedWindow)?.let {
                val expandedVerdict = classify(it)
                // v7.5 vong 2: mo rong xau di thanh UNKNOWN
                // thi giu verdict/anh chup dau da chung minh
                // repair, khong bo repair vi cua so dai.
                if (expandedVerdict !=
                    DeterministicEditor.ReadbackVerdict.UNKNOWN ||
                    verdict ==
                    DeterministicEditor.ReadbackVerdict.UNKNOWN
                ) {
                    snapshot = lastCore ?: it
                    verdict = expandedVerdict
                }
            }
        }
        val repairVerdicts = setOf(
            DeterministicEditor.ReadbackVerdict.NOT_DONE,
            DeterministicEditor.ReadbackVerdict.PARTIAL,
            DeterministicEditor.ReadbackVerdict
                .DELETE_SWALLOWED,
            DeterministicEditor.ReadbackVerdict
                .COMMIT_SWALLOWED,
        )
        if (verdict == DeterministicEditor.ReadbackVerdict
                .UNKNOWN || verdict in repairVerdicts
        ) {
            var extractedConfirmed = false
            val extracted = readExtractedSnapshot(ic, window)
            if (extracted != null) {
                val extractedVerdict = classify(extracted)
                if (extractedVerdict ==
                    DeterministicEditor.ReadbackVerdict.OK
                ) {
                    // Readback stale, lenh da lam that.
                    return VerifyOutcome.DONE
                }
                if (extractedVerdict in repairVerdicts) {
                    snapshot = lastCore ?: extracted
                    verdict = extractedVerdict
                    extractedConfirmed = true
                }
            }
            if (verdict ==
                DeterministicEditor.ReadbackVerdict.UNKNOWN
            ) {
                // Snapshot khong chua suffix/unknown form:
                // carry pending toi cap (vong 4: khong
                // DONE theo settle/Enter), chi region
                // repair khi suffix proof.
                settleRegionRepair()?.let { return it }
                // Vong 4: UNKNOWN giu pending toi cap
                // (khong DONE theo settle: laij NFD deep
                // stale mat space; region repair khi
                // suffix proof + actual lech intended),
                // nhung luot dau chi khi lenh false/throw
                // (text cat cut that). UNKNOWN lenh true
                // thuong la lech prefix do loi pending
                // truoc: pending thua an stale read cua
                // op sau, verify op sau READBACK_NULL
                // khong note, echo partial mismatch-reset
                // huy pending that (cook oôook). Khong
                // noteDeferredRepair cho UNKNOWN: note
                // thua nuot echo thuong lech FIFO.
                return if (isPendingRetry ||
                    commandFailed
                ) {
                    VerifyOutcome.DEFERRED
                } else {
                    VerifyOutcome.DONE
                }
            }
            if (!isPendingRetry &&
                verdict == DeterministicEditor.ReadbackVerdict
                    .NOT_DONE &&
                (commandFailed || !extractedConfirmed)
            ) {
                // NOT_DONE chua co extracted xac nhan (hoac
                // lenh false/throw) hoan ngay, khong can
                // confirm. Verdict con lai di qua confirm
                // ben duoi: luot dau khong OK deu hoan
                // pending (stale sau), repair echo chen
                // dung vi tri batch goc nen thu tu echo
                // batch ke tiep khong bi pha.
                return deferred()
            }
        }
        if (verdict !in repairVerdicts) {
            return VerifyOutcome.DONE
        }
        if (isPendingRetry &&
            (pendingItem?.repairAttempts ?: 0) >= 1 &&
            (verdict == DeterministicEditor.ReadbackVerdict
                .NOT_DONE ||
                verdict.name ==
                pendingItem?.lastRepairVerdict)
        ) {
            // Da repair 1 lan, verdict lap lai co the la
            // snapshot stale sau repair: bo pending thay
            // vi repair lai nhan doi/xoa thua.
            return VerifyOutcome.DONE
        }
        if (verdict == DeterministicEditor.ReadbackVerdict
                .NOT_DONE && isPendingRetry &&
            !provenFresh()
        ) {
            return deferred()
        }
        fun repairDeleteCommit(
            deleteCount: Int,
            text: String,
        ) {
            // Repair giu suffix da go sau op: xoa ca
            // suffix thuc te roi commit lai dung thu tu.
            val totalDelete = deleteCount + suffixRawLen
            val totalText = text + suffix
            safeBeginBatchEdit(ic)
            try {
                if (totalDelete > 0) {
                    try {
                        ic.deleteSurroundingText(totalDelete, 0)
                    } catch (e: Exception) {
                        // Doc lai ben duoi quyet dinh retry.
                    }
                }
                if (totalText.isNotEmpty() ||
                    op.selectionLength > 0
                ) {
                    try {
                        ic.commitText(totalText, 1)
                    } catch (e: Exception) {
                        // Doc lai ben duoi quyet dinh retry.
                    }
                }
            } finally {
                safeEndBatchEdit(ic)
            }
        }
        // v7.13 vong 2 rule chung stale sau: anh chup
        // trong cung mot luot op (readback + extracted +
        // confirm) co the cung stale theo thoi gian du
        // cung verdict, confirm null/throw cung khong
        // chung minh duoc loi that. Luot dau chi DONE khi
        // confirm OK (editor da settle, lenh lam that);
        // moi ket qua con lai (cung verdict/khac/UNKNOWN/
        // null/throw) DEFERRED sang pending retry o
        // op/phim sau, khong repair ngay nhan doi chu.
        // Pending retry da qua ranh gioi op (editor
        // settle): confirm OK thi khong repair, confirm
        // verdict repair thi repair theo anh chup moi
        // nhat, confirm null/khac thi repair theo
        // snapshot+extracted o ranh gioi settle.
        if (verdict.name == "NOT_DONE" && provenFresh()) {
            settleRegionRepair()?.let { return it }
        }
        run {
            val confirm = readVerifySnapshot(ic, window)
            if (confirm != null) {
                val confirmVerdict = classify(confirm)
                when {
                    confirmVerdict ==
                        DeterministicEditor.ReadbackVerdict.OK ->
                        return VerifyOutcome.DONE
                    !isPendingRetry ->
                        return deferred()
                    confirmVerdict in repairVerdicts -> {
                        snapshot = lastCore ?: confirm
                        verdict = confirmVerdict
                        if (verdict ==
                            DeterministicEditor.ReadbackVerdict
                                .NOT_DONE && !provenFresh()
                        ) {
                            return deferred()
                        }
                    }
                    else -> {
                        if (verdict ==
                            DeterministicEditor.ReadbackVerdict
                                .NOT_DONE && !provenFresh()
                        ) {
                            return deferred()
                        }
                    }
                }
            } else if (!isPendingRetry ||
                (verdict == DeterministicEditor.ReadbackVerdict
                    .NOT_DONE && !provenFresh())
            ) {
                return deferred()
            }
        }
        var attempts = 0
        var deleteSwallowedNoted = false
        var partialNoted = false
        while (verdict in repairVerdicts) {
            if (attempts >= 1) {
                // Mot repair moi luot: doc lai con verdict
                // repair co the stale sau repair, carry
                // pending thay vi repair lai nhan doi.
                val extracted =
                    readExtractedSnapshot(ic, window)
                if (extracted != null &&
                    classify(extracted) ==
                    DeterministicEditor.ReadbackVerdict.OK
                ) {
                    noteDelayedRepair()
                    return VerifyOutcome.DONE
                }
                return deferredAfterRepair()
            }
            if (attempts >= maxRepairAttempts) {
                // Extracted OK o luot cuoi chan abandon oan
                // khi anh chup sau repair stale.
                val extracted =
                    readExtractedSnapshot(ic, window)
                if (extracted != null &&
                    classify(extracted) ==
                    DeterministicEditor.ReadbackVerdict.OK
                ) {
                    return VerifyOutcome.DONE
                }
                if (verdict ==
                    DeterministicEditor.ReadbackVerdict
                        .COMMIT_SWALLOWED
                ) {
                    if (batchId == null) {
                        detEditor.noteVerifiedDisplay(
                            op.newDisplay
                                .dropLast(op.text.length),
                        )
                    }
                    return VerifyOutcome.DONE
                }
                abandonToken()
                return VerifyOutcome.ABANDONED
            }
            // Hoc dang mot lan khi da quyet dinh repair
            // that (classify verdict repair khong tu hoc,
            // idempotent - xem DeterministicEditor
            // .noteReadbackForm), dich plan theo delta hoc.
            when (verdict) {
                DeterministicEditor.ReadbackVerdict
                    .NOT_DONE -> {
                    detEditor.noteReadbackForm(
                        snapshot.text, op.oldDisplay,
                    )
                    repairDeleteCommit(
                        detEditor.actualDeletedSuffixLength(
                            snapshot.text, op,
                        ),
                        op.text,
                    )
                }
                DeterministicEditor.ReadbackVerdict
                    .DELETE_SWALLOWED -> {
                    val rawPlan =
                        detEditor.deleteSwallowedRepairPlan(
                            snapshot.text, op,
                            currentExpected(),
                        )
                    val plan = detEditor.shiftRepairPlan(
                        rawPlan,
                        detEditor.noteReadbackForm(
                            snapshot.text,
                            op.oldDisplay + op.text,
                            op.newDisplay,
                        ),
                    )
                    val tailLength =
                        plan.actualCursor - plan.oldCursor
                    val deleteCount =
                        plan.deleteCount - tailLength
                    repairDeleteCommit(
                        plan.deleteCount, op.text,
                    )
                    if (plan.oldCursor >= 0 &&
                        !deleteSwallowedNoted
                    ) {
                        deleteSwallowedNoted = true
                        detEditor.noteDeleteSwallowedRepair(
                            plan.oldCursor, tailLength,
                            deleteCount, batchId,
                            plan.expectedCursor,
                            plan.actualDisplay,
                            plan.expectedDisplay,
                        )
                    }
                }
                DeterministicEditor.ReadbackVerdict
                    .COMMIT_SWALLOWED -> {
                    detEditor.noteReadbackForm(
                        snapshot.text,
                        op.newDisplay.dropLast(op.text.length),
                    )
                    repairDeleteCommit(0, op.text)
                }
                DeterministicEditor.ReadbackVerdict
                    .PARTIAL -> {
                    val rawPlan = detEditor.partialReplaceRepair(
                        snapshot.text, op,
                        snapshot.actualCursor,
                        currentExpected(), true,
                    ) ?: return VerifyOutcome.DONE
                    val plan = detEditor.shiftRepairPlan(
                        rawPlan,
                        detEditor.noteReadbackForm(
                            snapshot.text, rawPlan.actualDisplay,
                            op.newDisplay,
                        ),
                    )
                    repairDeleteCommit(
                        plan.deleteCount, plan.text,
                    )
                    if (plan.oldCursor >= 0 &&
                        !partialNoted
                    ) {
                        partialNoted = true
                        detEditor.noteRepairEcho(withSuffix(plan), batchId)
                    }
                }
                else -> return VerifyOutcome.DONE
            }
            pendingItem?.lastRepairVerdict = verdict.name
            attempts++
            val after = readVerifySnapshot(ic, window)
                ?: return VerifyOutcome.READBACK_NULL
            verdict = classify(after, failed = true)
            snapshot = lastCore ?: after
            if (verdict in repairVerdicts &&
                attempts < maxRepairAttempts
            ) {
                // Retry transient chi khi extracted tuoi
                // xac nhan con loi (lenh true repair ngay)
                // hoac da hoan mot vong pending (doc lai o
                // op sau la bang chung thu hai). Extracted
                // OK = anh chup sau repair stale, khong
                // repair tiep nhan doi.
                var confirmed = false
                val extracted =
                    readExtractedSnapshot(ic, window)
                if (extracted != null) {
                    val extractedVerdict =
                        classify(extracted, failed = true)
                    if (extractedVerdict ==
                        DeterministicEditor.ReadbackVerdict.OK
                    ) {
                        return VerifyOutcome.DONE
                    }
                    if (extractedVerdict in repairVerdicts) {
                        snapshot = lastCore ?: extracted
                        verdict = extractedVerdict
                        confirmed = true
                    }
                }
                if (!isPendingRetry && !confirmed &&
                    verdict == DeterministicEditor
                        .ReadbackVerdict.NOT_DONE
                ) {
                    return deferred()
                }
            }
        }
        if (attempts >= 1) noteDelayedRepair()
        return VerifyOutcome.DONE
    }

    /**
     * Hau kiem Append moi do dai van ban (vong 5): boundary/
     * verifyAlways + text dai + thay vung chon + dau chua hoc
     * deu vao day ca khi lenh tra true. True-not-do chi
     * repair khi extracted tuoi xac nhan; false/throw repair
     * verdict hoan sang op sau (stale ca hai duong doc nhan
     * doi cc); pending retry doc lai con loi moi repair,
     * retry toi da [maxRepairAttempts] lan chung minh bang
     * anh chup tuoi.
     */
    private fun verifyAndRepairAppend(
        ic: android.view.inputmethod.InputConnection,
        op: DeterministicEditor.Op.Append,
        commandFailed: Boolean = false,
        expectedCursorOverride: Int? = null,
        batchId: Int? = null,
        isPendingRetry: Boolean = false,
        pendingItem: PendingVerify? = null,
        settleAttempt: Int = 0,
        beforeSend: Boolean = false,
    ): VerifyOutcome {
        if (op.text.isEmpty()) return VerifyOutcome.DONE
        // Vong 3: nhu Replace, NOT_DONE mo ho carry qua
        // boundary toi suffix proof, PARTIAL novel
        // novel repair o retry, repair giu suffix.
        val suffix = pendingItem?.suffix ?: ""
        val suffixKnown = pendingItem?.suffixKnown ?: true
        val expectedCursorPos = expectedCursorOverride
            ?: detEditor.expectedCursor
        val detCursorAtStart = detEditor.expectedCursor
        fun currentExpected(): Int =
            if (suffix.isNotEmpty()) {
                expectedCursorPos
            } else if (detCursorAtStart >= 0 &&
                expectedCursorPos >= 0
            ) {
                expectedCursorPos +
                    (detEditor.expectedCursor - detCursorAtStart)
            } else {
                expectedCursorPos
            }
        val window = detEditor.nfdLength(op.text) +
            detEditor.nfdLength(op.newDisplay) +
            detEditor.nfdLength(op.oldDisplay) +
            detEditor.nfdLength(suffix) + 2
        var suffixRawLen = 0
        var suffixProven = false
        var lastCore: ReadbackSnapshot? = null
        var lastFull: ReadbackSnapshot? = null
        fun classify(
            snapshot: ReadbackSnapshot,
            failed: Boolean = commandFailed,
        ): DeterministicEditor.AppendReadbackVerdict {
            lastFull = snapshot
            val core = if (suffix.isEmpty()) {
                suffixRawLen = 0
                suffixProven = false
                snapshot
            } else {
                val rawLen = if (suffixKnown) {
                    detEditor.suffixActualLength(
                        snapshot.text, suffix,
                    )
                } else {
                    null
                } ?: run {
                    suffixRawLen = 0
                    suffixProven = false
                    lastCore = snapshot
                    return DeterministicEditor
                        .AppendReadbackVerdict.UNKNOWN
                }
                suffixRawLen = rawLen
                // Suffix go sau op: snapshot stale truoc
                // op khong chua suffix dai >=2 hoac co dau
                // phan cach; cursor core trong classify
                // chan trung hop hau to cu.
                suffixProven = suffix.length >= 2 ||
                    suffix.any { !it.isLetterOrDigit() }
                ReadbackSnapshot(
                    snapshot.text.dropLast(rawLen),
                    if (snapshot.actualCursor >= 0) {
                        snapshot.actualCursor - rawLen
                    } else {
                        -1
                    },
                )
            }
            lastCore = core
            return detEditor.classifyAppendReadback(
                core.text, op,
                actualCursor = core.actualCursor,
                expectedCursorPos = currentExpected(),
                commandFailed = failed,
                notDonePossible = true,
            )
        }
        var snapshot = readVerifySnapshot(ic, window)
            ?: return VerifyOutcome.READBACK_NULL
        var verdict = classify(snapshot)
        snapshot = lastCore ?: snapshot
        fun deferred(): VerifyOutcome {
            detEditor.noteDeferredRepair(
                batchId ?: detEditor.lastCreatedBatchId(),
                snapshot.actualCursor + suffixRawLen,
                currentExpected() +
                    detEditor.editorTextLength(suffix),
                currentExpected() -
                    detEditor.editorTextLength(op.newDisplay) +
                    detEditor.editorTextLength(op.oldDisplay),
                possibleMin = currentExpected() -
                    detEditor.editorTextLength(op.text),
                possibleMax = currentExpected() +
                    suffixRawLen + 2,
            )
            return VerifyOutcome.DEFERRED
        }
        fun noteDelayedRepair() {
            detEditor.noteDelayedRepairEcho(
                batchId ?: -1,
                currentExpected() -
                    detEditor.editorTextLength(op.newDisplay),
                currentExpected() +
                    detEditor.editorTextLength(suffix),
                currentExpected() +
                    detEditor.editorTextLength(suffix),
            )
        }
        fun deferredAfterRepair(): VerifyOutcome {
            noteDelayedRepair()
            deferred()
            return VerifyOutcome.DEFERRED_AFTER_REPAIR
        }
        // v7.13 vong 4: thoi gian/settle KHONG phai
        // bang chung snapshot tuoi (stale keo >360ms
        // repair nhan doi chu). Proof tuoi that duy
        // nhat o day: suffix go sau op co mat trong
        // snapshot. Novel verdict (partial/marker dao/
        // corrupted khac moi trang thai stale kha di)
        // repair o retry/settle1 theo nhanh rieng.
        fun provenFresh(): Boolean = suffixProven
        fun withSuffix(
            plan: DeterministicEditor.RepairPlan,
        ): DeterministicEditor.RepairPlan =
            if (suffix.isEmpty()) {
                plan
            } else {
                plan.copy(
                    deleteCount = plan.deleteCount +
                        suffixRawLen,
                    text = plan.text + suffix,
                    actualCursor = if (plan.actualCursor >= 0) {
                        plan.actualCursor + suffixRawLen
                    } else {
                        -1
                    },
                    expectedCursor =
                    if (plan.expectedCursor >= 0) {
                        plan.expectedCursor +
                            detEditor.editorTextLength(suffix)
                    } else {
                        -1
                    },
                    actualDisplay = plan.actualDisplay + suffix,
                    expectedDisplay =
                    plan.expectedDisplay + suffix,
                )
            }
        fun settleRegionRepair(): VerifyOutcome? {
            // Snapshot thieu suffix/unknown form o settle
            // lan 2: vung thuc te tu displayStart toi con
            // tro khac intended tail thi repair tron vung
            // (cook mat sach chu do delete op an vao text
            // thieu), khong bo pending de chu sai.
            if (!provenFresh() ||
                (pendingItem?.repairAttempts ?: 0) >= 1
            ) {
                return null
            }
            val intended = op.newDisplay + suffix
            val oldRegion = op.oldDisplay + suffix
            val displayStart = currentExpected() -
                    detEditor.editorTextLength(op.newDisplay)
            val fullSnapshot = lastFull ?: snapshot
            val actualCursor = fullSnapshot.actualCursor
            if (displayStart < 0 || actualCursor < 0) {
                return null
            }
            val regionLen = actualCursor - displayStart
            if (regionLen < 0 ||
                regionLen >
                detEditor.nfdLength(intended) + 4 ||
                fullSnapshot.text.length < regionLen
            ) {
                return null
            }
            val actualRegion = fullSnapshot.text.takeLast(
                regionLen,
            )
            if (detEditor.nfc(actualRegion) == oldRegion &&
                verdict.name == "NOT_DONE"
            ) {
                // Dang ambiguous that: repair thuong
                // theo op, khong repair tron vung.
                return null
            }
            if (detEditor.nfc(actualRegion) == intended) {
                return VerifyOutcome.DONE
            }
            pendingItem?.lastRepairVerdict = "REGION"
            noteDelayedRepair()
            safeBeginBatchEdit(ic)
            try {
                if (regionLen > 0) {
                    try {
                        ic.deleteSurroundingText(regionLen, 0)
                    } catch (e: Exception) {
                    }
                }
                try {
                    ic.commitText(intended, 1)
                } catch (e: Exception) {
                }
            } finally {
                safeEndBatchEdit(ic)
            }
            deferred()
            return VerifyOutcome.DEFERRED_AFTER_REPAIR
        }
        if (verdict !=
            DeterministicEditor.AppendReadbackVerdict.OK &&
            snapshot.actualCursor < 0 &&
            expectedCursorPos >= 0 &&
            snapshot.text.length >= window
        ) {
            val expandedWindow = expectedCursorPos + window
            readVerifySnapshot(ic, expandedWindow)?.let {
                val expandedVerdict = classify(it)
                if (expandedVerdict !=
                    DeterministicEditor.AppendReadbackVerdict
                        .UNKNOWN ||
                    verdict ==
                    DeterministicEditor.AppendReadbackVerdict
                        .UNKNOWN
                ) {
                    snapshot = lastCore ?: it
                    verdict = expandedVerdict
                }
            }
        }
        val repairVerdicts = setOf(
            DeterministicEditor.AppendReadbackVerdict.NOT_DONE,
            DeterministicEditor.AppendReadbackVerdict.PARTIAL,
        )
        if (verdict == DeterministicEditor
                .AppendReadbackVerdict.UNKNOWN ||
            verdict in repairVerdicts
        ) {
            var extractedConfirmed = false
            val extracted = readExtractedSnapshot(ic, window)
            if (extracted != null) {
                val extractedVerdict = classify(extracted)
                if (extractedVerdict ==
                    DeterministicEditor.AppendReadbackVerdict.OK
                ) {
                    return VerifyOutcome.DONE
                }
                if (extractedVerdict in repairVerdicts) {
                    snapshot = lastCore ?: extracted
                    verdict = extractedVerdict
                    extractedConfirmed = true
                }
            }
            if (verdict ==
                DeterministicEditor.AppendReadbackVerdict.UNKNOWN
            ) {
                settleRegionRepair()?.let { return it }
                // Vong 4: UNKNOWN giu pending toi cap
                // (khong DONE theo settle: laij NFD deep
                // stale mat space; region repair khi
                // suffix proof + actual lech intended),
                // nhung luot dau chi khi lenh false/throw
                // (text cat cut that). UNKNOWN lenh true
                // thuong la lech prefix do loi pending
                // truoc: pending thua an stale read cua
                // op sau, verify op sau READBACK_NULL
                // khong note, echo partial mismatch-reset
                // huy pending that (cook oôook). Khong
                // noteDeferredRepair cho UNKNOWN: note
                // thua nuot echo thuong lech FIFO.
                return if (isPendingRetry ||
                    commandFailed
                ) {
                    VerifyOutcome.DEFERRED
                } else {
                    VerifyOutcome.DONE
                }
            }
            if (!isPendingRetry &&
                verdict == DeterministicEditor
                    .AppendReadbackVerdict.NOT_DONE &&
                (commandFailed || !extractedConfirmed)
            ) {
                // NOT_DONE chua co extracted xac nhan (hoac
                // lenh false/throw) hoan ngay, khong can
                // confirm. Verdict con lai di qua confirm
                // ben duoi: luot dau khong OK deu hoan
                // pending (stale sau), repair echo chen
                // dung vi tri batch goc nen thu tu echo
                // batch ke tiep khong bi pha.
                return deferred()
            }
        }
        if (verdict !in repairVerdicts) {
            return VerifyOutcome.DONE
        }
        if (isPendingRetry &&
            (pendingItem?.repairAttempts ?: 0) >= 1 &&
            (verdict == DeterministicEditor
                .AppendReadbackVerdict.NOT_DONE ||
                verdict.name ==
                pendingItem?.lastRepairVerdict)
        ) {
            return VerifyOutcome.DONE
        }
        if (verdict == DeterministicEditor
                .AppendReadbackVerdict.NOT_DONE &&
            isPendingRetry && !provenFresh()
        ) {
            return deferred()
        }
        if (verdict.name == "NOT_DONE" && provenFresh()) {
            settleRegionRepair()?.let { return it }
        }
        run {
            val confirm = readVerifySnapshot(ic, window)
            if (confirm != null) {
                val confirmVerdict = classify(confirm)
                when {
                    confirmVerdict ==
                        DeterministicEditor.AppendReadbackVerdict.OK ->
                        return VerifyOutcome.DONE
                    !isPendingRetry ->
                        return deferred()
                    confirmVerdict in repairVerdicts -> {
                        snapshot = lastCore ?: confirm
                        verdict = confirmVerdict
                        if (verdict ==
                            DeterministicEditor.AppendReadbackVerdict
                                .NOT_DONE && !provenFresh()
                        ) {
                            return deferred()
                        }
                    }
                    else -> {
                        if (verdict ==
                            DeterministicEditor.AppendReadbackVerdict
                                .NOT_DONE && !provenFresh()
                        ) {
                            return deferred()
                        }
                    }
                }
            } else if (!isPendingRetry ||
                (verdict == DeterministicEditor.AppendReadbackVerdict
                    .NOT_DONE && !provenFresh())
            ) {
                return deferred()
            }
        }
        var attempts = 0
        var partialNoted = false
        while (verdict in repairVerdicts) {
            if (attempts >= 1) {
                val extracted =
                    readExtractedSnapshot(ic, window)
                if (extracted != null &&
                    classify(extracted, failed = true) ==
                    DeterministicEditor
                        .AppendReadbackVerdict.OK
                ) {
                    noteDelayedRepair()
                    return VerifyOutcome.DONE
                }
                return deferredAfterRepair()
            }
            if (attempts >= maxRepairAttempts) {
                val extracted =
                    readExtractedSnapshot(ic, window)
                if (extracted != null &&
                    classify(extracted, failed = true) ==
                    DeterministicEditor
                        .AppendReadbackVerdict.OK
                ) {
                    return VerifyOutcome.DONE
                }
                return when (verdict) {
                    DeterministicEditor.AppendReadbackVerdict
                        .NOT_DONE -> {
                        if (batchId == null &&
                            op.newDisplay.isNotEmpty() &&
                            detEditor.sentDisplay ==
                            op.newDisplay
                        ) {
                            detEditor.noteVerifiedDisplay(
                                op.oldDisplay,
                            )
                        }
                        VerifyOutcome.DONE
                    }
                    else -> {
                        val plan =
                            detEditor.partialAppendRepair(
                                snapshot.text, op,
                                snapshot.actualCursor,
                                currentExpected(), true,
                            )
                        if (plan != null &&
                            batchId == null &&
                            detEditor.sentDisplay
                                .startsWith(plan.actualDisplay)
                        ) {
                            detEditor.noteVerifiedDisplay(
                                plan.actualDisplay,
                            )
                            VerifyOutcome.DONE
                        } else {
                            abandonToken()
                            VerifyOutcome.ABANDONED
                        }
                    }
                }
            }
            when (verdict) {
                DeterministicEditor.AppendReadbackVerdict
                    .NOT_DONE -> {
                    detEditor.noteReadbackForm(
                        snapshot.text, op.oldDisplay,
                    )
                    safeBeginBatchEdit(ic)
                    try {
                        if (suffixRawLen > 0) {
                            try {
                                ic.deleteSurroundingText(
                                    suffixRawLen, 0,
                                )
                            } catch (e: Exception) {
                            }
                        }
                        try {
                            ic.commitText(op.text + suffix, 1)
                        } catch (e: Exception) {
                            // Doc lai ben duoi quyet dinh retry.
                        }
                    } finally {
                        safeEndBatchEdit(ic)
                    }
                }
                DeterministicEditor.AppendReadbackVerdict
                    .PARTIAL -> {
                    val rawPlan = detEditor.partialAppendRepair(
                        snapshot.text, op,
                        snapshot.actualCursor,
                        currentExpected(), true,
                    ) ?: return VerifyOutcome.DONE
                    val plan = detEditor.shiftRepairPlan(
                        rawPlan,
                        detEditor.noteReadbackForm(
                            snapshot.text, rawPlan.actualDisplay,
                            op.newDisplay,
                        ),
                    )
                    safeBeginBatchEdit(ic)
                    try {
                        if (plan.deleteCount + suffixRawLen > 0) {
                            try {
                                ic.deleteSurroundingText(
                                    plan.deleteCount +
                                        suffixRawLen, 0,
                                )
                            } catch (e: Exception) {
                                // Doc lai quyet dinh retry.
                            }
                        }
                        if ((plan.text + suffix).isNotEmpty()) {
                            try {
                                ic.commitText(
                                    plan.text + suffix, 1,
                                )
                            } catch (e: Exception) {
                                // Doc lai quyet dinh retry.
                            }
                        }
                    } finally {
                        safeEndBatchEdit(ic)
                    }
                    if (plan.oldCursor >= 0 &&
                        !partialNoted
                    ) {
                        partialNoted = true
                        detEditor.noteRepairEcho(withSuffix(plan), batchId)
                    }
                }
                else -> return VerifyOutcome.DONE
            }
            pendingItem?.lastRepairVerdict = verdict.name
            attempts++
            val after = readVerifySnapshot(ic, window)
                ?: return VerifyOutcome.READBACK_NULL
            verdict = classify(after, failed = true)
            snapshot = lastCore ?: after
            if (verdict in repairVerdicts &&
                attempts < maxRepairAttempts
            ) {
                var confirmed = false
                val extracted =
                    readExtractedSnapshot(ic, window)
                if (extracted != null) {
                    val extractedVerdict =
                        classify(extracted, failed = true)
                    if (extractedVerdict ==
                        DeterministicEditor
                            .AppendReadbackVerdict.OK
                    ) {
                        return VerifyOutcome.DONE
                    }
                    if (extractedVerdict in repairVerdicts) {
                        snapshot = lastCore ?: extracted
                        verdict = extractedVerdict
                        confirmed = true
                    }
                }
                if (!isPendingRetry && !confirmed &&
                    verdict == DeterministicEditor
                        .AppendReadbackVerdict.NOT_DONE
                ) {
                    return deferred()
                }
            }
        }
        if (attempts >= 1) noteDelayedRepair()
        return VerifyOutcome.DONE
    }

    /**
     * Hau kiem DeleteBefore moi count gom count1 (vong 5):
     * true-not-do chi xoa tiep khi extracted tuoi xac nhan
     * chua xoa/xoa mot phan; false/throw repair verdict hoan
     * sang op sau (stale ca hai duong doc xoa thua); pending
     * retry doc lai con loi moi xoa tiep dung so don vi con
     * lai, retry toi da [maxRepairAttempts] lan chung minh
     * bang anh chup tuoi. Khong chung minh duoc thi khong
     * DEL mu.
     */
    private fun verifyAndRepairDelete(
        ic: android.view.inputmethod.InputConnection,
        op: DeterministicEditor.Op.DeleteBefore,
        commandFailed: Boolean = false,
        batchId: Int? = null,
        isPendingRetry: Boolean = false,
        pendingItem: PendingVerify? = null,
        settleAttempt: Int = 0,
        beforeSend: Boolean = false,
    ): VerifyOutcome {
        val suffix = pendingItem?.suffix ?: ""
        val suffixKnown = pendingItem?.suffixKnown ?: true
        val window = detEditor.nfdLength(op.tailBefore) +
            detEditor.nfdLength(op.deletedText) + op.count +
            detEditor.nfdLength(suffix) + 2
        var suffixRawLen = 0
        var suffixProven = false
        var lastCore: ReadbackSnapshot? = null
        var lastFull: ReadbackSnapshot? = null
        fun classify(
            snapshot: ReadbackSnapshot,
            failed: Boolean = commandFailed,
        ): DeterministicEditor.DeleteReadbackVerdict {
            lastFull = snapshot
            val core = if (suffix.isEmpty()) {
                suffixRawLen = 0
                suffixProven = false
                snapshot
            } else {
                val rawLen = if (suffixKnown) {
                    detEditor.suffixActualLength(
                        snapshot.text, suffix,
                    )
                } else {
                    null
                } ?: run {
                    suffixRawLen = 0
                    suffixProven = false
                    lastCore = snapshot
                    return DeterministicEditor
                        .DeleteReadbackVerdict.UNKNOWN
                }
                suffixRawLen = rawLen
                // Suffix go sau op: snapshot stale truoc
                // op khong chua suffix dai >=2 hoac co dau
                // phan cach; cursor core trong classify
                // chan trung hop hau to cu.
                suffixProven = suffix.length >= 2 ||
                    suffix.any { !it.isLetterOrDigit() }
                ReadbackSnapshot(
                    snapshot.text.dropLast(rawLen),
                    if (snapshot.actualCursor >= 0) {
                        snapshot.actualCursor - rawLen
                    } else {
                        -1
                    },
                )
            }
            lastCore = core
            return detEditor.classifyDeleteReadback(
                core.text, op,
                actualCursor = core.actualCursor,
                commandFailed = failed,
                notDonePossible = true,
            )
        }
        var snapshot = readVerifySnapshot(ic, window)
            ?: return VerifyOutcome.READBACK_NULL
        var verdict = classify(snapshot)
        snapshot = lastCore ?: snapshot
        fun deferred(): VerifyOutcome {
            detEditor.noteDeferredRepair(
                batchId ?: detEditor.lastCreatedBatchId(),
                snapshot.actualCursor + suffixRawLen,
                (if (op.cursorAfter >= 0) {
                    op.cursorAfter
                } else {
                    detEditor.expectedCursor
                }) + detEditor.editorTextLength(suffix),
                op.cursorBefore,
                possibleMin = if (op.cursorAfter >= 0) {
                    op.cursorAfter
                } else {
                    snapshot.actualCursor
                },
                possibleMax = (if (op.cursorBefore >= 0) {
                    op.cursorBefore
                } else {
                    snapshot.actualCursor
                }) + suffixRawLen + 2,
            )
            return VerifyOutcome.DEFERRED
        }
        fun noteDelayedRepair() {
            detEditor.noteDelayedRepairEcho(
                batchId ?: -1,
                if (op.cursorAfter >= 0) {
                    op.cursorAfter
                } else {
                    snapshot.actualCursor
                },
                (if (op.cursorBefore >= 0) {
                    op.cursorBefore
                } else {
                    snapshot.actualCursor
                }) + suffixRawLen,
                (if (op.cursorAfter >= 0) {
                    op.cursorAfter
                } else {
                    detEditor.expectedCursor
                }) + detEditor.editorTextLength(suffix),
            )
        }
        fun deferredAfterRepair(): VerifyOutcome {
            noteDelayedRepair()
            deferred()
            return VerifyOutcome.DEFERRED_AFTER_REPAIR
        }
        // v7.13 vong 4: thoi gian/settle KHONG phai
        // bang chung snapshot tuoi (stale keo >360ms
        // repair nhan doi chu). Proof tuoi that duy
        // nhat o day: suffix go sau op co mat trong
        // snapshot. Novel verdict (partial/marker dao/
        // corrupted khac moi trang thai stale kha di)
        // repair o retry/settle1 theo nhanh rieng.
        fun provenFresh(): Boolean = suffixProven
        fun withSuffix(
            plan: DeterministicEditor.RepairPlan,
        ): DeterministicEditor.RepairPlan =
            if (suffix.isEmpty()) {
                plan
            } else {
                plan.copy(
                    deleteCount = plan.deleteCount +
                        suffixRawLen,
                    text = plan.text + suffix,
                    actualCursor = if (plan.actualCursor >= 0) {
                        plan.actualCursor + suffixRawLen
                    } else {
                        -1
                    },
                    expectedCursor =
                    if (plan.expectedCursor >= 0) {
                        plan.expectedCursor +
                            detEditor.editorTextLength(suffix)
                    } else {
                        -1
                    },
                    actualDisplay = plan.actualDisplay + suffix,
                    expectedDisplay =
                    plan.expectedDisplay + suffix,
                )
            }
        fun settleRegionRepair(): VerifyOutcome? {
            // Snapshot thieu suffix/unknown form o settle
            // lan 2: vung thuc te tu displayStart toi con
            // tro khac intended tail thi repair tron vung
            // (cook mat sach chu do delete op an vao text
            // thieu), khong bo pending de chu sai.
            if (!provenFresh() ||
                (pendingItem?.repairAttempts ?: 0) >= 1
            ) {
                return null
            }
            val intended = (if (op.tailBefore.endsWith(op.deletedText) &&
                    op.deletedText.isNotEmpty()
                ) {
                    op.tailBefore.dropLast(
                        op.deletedText.length,
                    )
                } else {
                    op.tailBefore
                }) + suffix
            val oldRegion = op.tailBefore + suffix
            val displayStart = op.cursorAfter
            val fullSnapshot = lastFull ?: snapshot
            val actualCursor = fullSnapshot.actualCursor
            if (displayStart < 0 || actualCursor < 0) {
                return null
            }
            val regionLen = actualCursor - displayStart
            if (regionLen < 0 ||
                regionLen >
                detEditor.nfdLength(intended) + 4 ||
                fullSnapshot.text.length < regionLen
            ) {
                return null
            }
            val actualRegion = fullSnapshot.text.takeLast(
                regionLen,
            )
            if (detEditor.nfc(actualRegion) == oldRegion &&
                verdict.name == "NOT_DONE"
            ) {
                // Dang ambiguous that: repair thuong
                // theo op, khong repair tron vung.
                return null
            }
            if (detEditor.nfc(actualRegion) == intended) {
                return VerifyOutcome.DONE
            }
            pendingItem?.lastRepairVerdict = "REGION"
            noteDelayedRepair()
            safeBeginBatchEdit(ic)
            try {
                if (regionLen > 0) {
                    try {
                        ic.deleteSurroundingText(regionLen, 0)
                    } catch (e: Exception) {
                    }
                }
                try {
                    ic.commitText(intended, 1)
                } catch (e: Exception) {
                }
            } finally {
                safeEndBatchEdit(ic)
            }
            deferred()
            return VerifyOutcome.DEFERRED_AFTER_REPAIR
        }
        if (verdict !=
            DeterministicEditor.DeleteReadbackVerdict.OK &&
            snapshot.actualCursor < 0 &&
            op.cursorBefore >= 0 &&
            snapshot.text.length >= window
        ) {
            readVerifySnapshot(
                ic, op.cursorBefore + window,
            )?.let {
                val expandedVerdict = classify(it)
                if (expandedVerdict !=
                    DeterministicEditor.DeleteReadbackVerdict
                        .UNKNOWN ||
                    verdict ==
                    DeterministicEditor.DeleteReadbackVerdict
                        .UNKNOWN
                ) {
                    snapshot = lastCore ?: it
                    verdict = expandedVerdict
                }
            }
        }
        val repairVerdicts = setOf(
            DeterministicEditor.DeleteReadbackVerdict.NOT_DONE,
            DeterministicEditor.DeleteReadbackVerdict.PARTIAL,
        )
        if (verdict == DeterministicEditor
                .DeleteReadbackVerdict.UNKNOWN ||
            verdict in repairVerdicts
        ) {
            var extractedConfirmed = false
            val extracted = readExtractedSnapshot(ic, window)
            if (extracted != null) {
                val extractedVerdict = classify(extracted)
                if (extractedVerdict ==
                    DeterministicEditor.DeleteReadbackVerdict.OK
                ) {
                    return VerifyOutcome.DONE
                }
                if (extractedVerdict in repairVerdicts) {
                    snapshot = lastCore ?: extracted
                    verdict = extractedVerdict
                    extractedConfirmed = true
                }
            }
            if (verdict ==
                DeterministicEditor.DeleteReadbackVerdict.UNKNOWN
            ) {
                settleRegionRepair()?.let { return it }
                // Vong 4: UNKNOWN giu pending toi cap
                // (khong DONE theo settle: laij NFD deep
                // stale mat space; region repair khi
                // suffix proof + actual lech intended),
                // nhung luot dau chi khi lenh false/throw
                // (text cat cut that). UNKNOWN lenh true
                // thuong la lech prefix do loi pending
                // truoc: pending thua an stale read cua
                // op sau, verify op sau READBACK_NULL
                // khong note, echo partial mismatch-reset
                // huy pending that (cook oôook). Khong
                // noteDeferredRepair cho UNKNOWN: note
                // thua nuot echo thuong lech FIFO.
                return if (isPendingRetry ||
                    commandFailed
                ) {
                    VerifyOutcome.DEFERRED
                } else {
                    VerifyOutcome.DONE
                }
            }
            if (!isPendingRetry &&
                verdict == DeterministicEditor
                    .DeleteReadbackVerdict.NOT_DONE &&
                (commandFailed || !extractedConfirmed)
            ) {
                // NOT_DONE chua co extracted xac nhan (hoac
                // lenh false/throw) hoan ngay, khong can
                // confirm. Verdict con lai di qua confirm
                // ben duoi: luot dau khong OK deu hoan
                // pending (stale sau), repair echo chen
                // dung vi tri batch goc nen thu tu echo
                // batch ke tiep khong bi pha.
                return deferred()
            }
        }
        if (verdict !in repairVerdicts) {
            return VerifyOutcome.DONE
        }
        if (isPendingRetry &&
            (pendingItem?.repairAttempts ?: 0) >= 1 &&
            (verdict == DeterministicEditor
                .DeleteReadbackVerdict.NOT_DONE ||
                verdict.name ==
                pendingItem?.lastRepairVerdict)
        ) {
            return VerifyOutcome.DONE
        }
        if (verdict == DeterministicEditor
                .DeleteReadbackVerdict.NOT_DONE &&
            isPendingRetry && !provenFresh()
        ) {
            return deferred()
        }
        // v7.13 vong 2 rule chung stale sau: anh chup
        // trong cung mot luot op (readback + extracted +
        // confirm) co the cung stale theo thoi gian du
        // cung verdict, confirm null/throw cung khong
        // chung minh duoc loi that. Luot dau chi DONE khi
        // confirm OK (editor da settle, lenh lam that);
        // moi ket qua con lai (cung verdict/khac/UNKNOWN/
        // null/throw) DEFERRED sang pending retry o
        // op/phim sau, khong repair ngay nhan doi chu.
        // Pending retry da qua ranh gioi op (editor
        // settle): confirm OK thi khong repair, confirm
        // verdict repair thi repair theo anh chup moi
        // nhat, confirm null/khac thi repair theo
        // snapshot+extracted o ranh gioi settle.
        if (verdict.name == "NOT_DONE" && provenFresh()) {
            settleRegionRepair()?.let { return it }
        }
        run {
            val confirm = readVerifySnapshot(ic, window)
            if (confirm != null) {
                val confirmVerdict = classify(confirm)
                when {
                    confirmVerdict ==
                        DeterministicEditor.DeleteReadbackVerdict.OK ->
                        return VerifyOutcome.DONE
                    !isPendingRetry ->
                        return deferred()
                    confirmVerdict in repairVerdicts -> {
                        snapshot = lastCore ?: confirm
                        verdict = confirmVerdict
                        if (verdict ==
                            DeterministicEditor.DeleteReadbackVerdict
                                .NOT_DONE && !provenFresh()
                        ) {
                            return deferred()
                        }
                    }
                    else -> {
                        if (verdict ==
                            DeterministicEditor.DeleteReadbackVerdict
                                .NOT_DONE && !provenFresh()
                        ) {
                            return deferred()
                        }
                    }
                }
            } else if (!isPendingRetry ||
                (verdict == DeterministicEditor.DeleteReadbackVerdict
                    .NOT_DONE && !provenFresh())
            ) {
                return deferred()
            }
        }
        var attempts = 0
        var partialNoted = false
        while (verdict in repairVerdicts) {
            if (attempts >= 1) {
                val extracted =
                    readExtractedSnapshot(ic, window)
                if (extracted != null &&
                    classify(extracted, failed = true) ==
                    DeterministicEditor
                        .DeleteReadbackVerdict.OK
                ) {
                    noteDelayedRepair()
                    return VerifyOutcome.DONE
                }
                return deferredAfterRepair()
            }
            if (attempts >= maxRepairAttempts) {
                val extracted =
                    readExtractedSnapshot(ic, window)
                if (extracted != null &&
                    classify(extracted, failed = true) ==
                    DeterministicEditor
                        .DeleteReadbackVerdict.OK
                ) {
                    return VerifyOutcome.DONE
                }
                cancelPendingVerifies()
                detEditor.noteCursorMoved()
                resetTokenModel()
                return VerifyOutcome.ABANDONED
            }
            val repairCount = detEditor.deleteRepairCount(
                op, verdict, snapshot.actualCursor,
            )
            if (repairCount <= 0) {
                return VerifyOutcome.DONE
            }
            val learnDelta = detEditor.noteReadbackForm(
                snapshot.text, op.tailBefore,
            )
            safeBeginBatchEdit(ic)
            try {
                try {
                    ic.deleteSurroundingText(
                        repairCount + suffixRawLen, 0,
                    )
                } catch (e: Exception) {
                    // Doc lai ben duoi quyet dinh retry.
                }
                if (suffix.isNotEmpty()) {
                    try {
                        ic.commitText(suffix, 1)
                    } catch (e: Exception) {
                    }
                }
            } finally {
                safeEndBatchEdit(ic)
            }
            if (verdict ==
                DeterministicEditor.DeleteReadbackVerdict
                    .PARTIAL &&
                op.cursorBefore >= 0 &&
                op.cursorAfter >= 0 &&
                !partialNoted
            ) {
                partialNoted = true
                detEditor.noteRepairEcho(
                    withSuffix(DeterministicEditor.RepairPlan(
                        deleteCount = repairCount,
                        text = "",
                        actualDisplay = op.deletedText,
                        oldCursor = op.cursorBefore,
                        actualCursor =
                            op.cursorAfter + repairCount,
                        expectedCursor =
                            op.cursorAfter + learnDelta,
                    )),
                    batchId,
                )
            }
            pendingItem?.lastRepairVerdict = verdict.name
            attempts++
            val after = readVerifySnapshot(ic, window)
                ?: return VerifyOutcome.READBACK_NULL
            verdict = classify(after, failed = true)
            snapshot = lastCore ?: after
            if (verdict in repairVerdicts &&
                attempts < maxRepairAttempts
            ) {
                var confirmed = false
                val extracted =
                    readExtractedSnapshot(ic, window)
                if (extracted != null) {
                    val extractedVerdict =
                        classify(extracted, failed = true)
                    if (extractedVerdict ==
                        DeterministicEditor
                            .DeleteReadbackVerdict.OK
                    ) {
                        return VerifyOutcome.DONE
                    }
                    if (extractedVerdict in repairVerdicts) {
                        snapshot = lastCore ?: extracted
                        verdict = extractedVerdict
                        confirmed = true
                    }
                }
                if (!isPendingRetry && !confirmed &&
                    verdict == DeterministicEditor
                        .DeleteReadbackVerdict.NOT_DONE
                ) {
                    return VerifyOutcome.DEFERRED
                }
            }
        }
        if (attempts >= 1) noteDelayedRepair()
        return VerifyOutcome.DONE
    }

    /**
     * commitText("") xoa vung chon tra false/throw: chi
     * DEL phim cung khi doc lai chung minh vung chon con
     * nguyen (selected text hoac extracted range), da thu
     * gon thi khong DEL xoa thua, khong doc duoc thi hoan
     * hau kiem sang op sau thay vi DEL mu. sendDownUp throw
     * an toan qua safeSendDownUpKeyEvents, khong gui lai.
     */
    private fun verifyDeleteSelection(
        ic: android.view.inputmethod.InputConnection,
        op: DeterministicEditor.Op.DeleteSelection,
        isPendingRetry: Boolean = false,
        pendingItem: PendingVerify? = null,
        settleAttempt: Int = 0,
        beforeSend: Boolean = false,
    ): VerifyOutcome {
        // v7.13 vong 2 stale sau: vung chon doc duoc trong
        // cung luot op co the la anh stale (commitText("")
        // da xoa that), DEL ngay se xoa thua ky tu truoc.
        // Vong 4: vung chon con nguyen la verdict mo ho
        // (selected stale sau khi da xoa that, hoac chua
        // xoa that): thoi gian/settle khong chung minh
        // duoc, DEL theo settle xoa thua ky tu truoc.
        // Khong DEL mu: giu pending toi cap roi bo,
        // go tiep thay vung chon. Tradeoff: true-not-do
        // dung yen thi vung chon con nguyen.
        val canDelete = false
        val selected = safeSelectedText(ic)
        if (selected != null) {
            if (selected.isEmpty()) {
                return VerifyOutcome.DONE
            }
            if (!canDelete) {
                detEditor.noteDeferredRepair(
                    pendingItem?.batchId
                        ?: detEditor.lastCreatedBatchId(),
                    detEditor.expectedCursor +
                        op.selectionLength,
                    detEditor.expectedCursor,
                    detEditor.expectedCursor,
                    possibleMin = detEditor.expectedCursor,
                    possibleMax = detEditor.expectedCursor +
                        op.selectionLength,
                )
                return VerifyOutcome.DEFERRED
            }
            pendingItem?.lastRepairVerdict = "DELETE_SELECTION"
            safeSendDownUpKeyEvents(
                android.view.KeyEvent.KEYCODE_DEL,
            )
            return VerifyOutcome.DEFERRED_AFTER_REPAIR
        }
        val range = readSelectionRange(ic)
            ?: return VerifyOutcome.READBACK_NULL
        if (range.second <= range.first) {
            return VerifyOutcome.DONE
        }
        if (!canDelete) {
            detEditor.noteDeferredRepair(
                pendingItem?.batchId
                    ?: detEditor.lastCreatedBatchId(),
                range.second,
                range.first,
                range.first,
                possibleMin = range.first,
                possibleMax = range.second,
            )
            return VerifyOutcome.DEFERRED
        }
        pendingItem?.lastRepairVerdict = "DELETE_SELECTION"
        safeSendDownUpKeyEvents(
            android.view.KeyEvent.KEYCODE_DEL,
        )
        return VerifyOutcome.DEFERRED_AFTER_REPAIR
    }

    /** Xoa mo hinh raw token, khong sua editor. */
    private fun resetTokenModel() {
        composing.clear()
        composingCancel.clear()
        composingLiteralTail = false
        composingRegionStart = -1
        composingCommittedText = ""
        clearPendingEscape()
    }

    /** Bo token ca mo hinh lan display da gui, khong sua editor. */
    private fun abandonToken() {
        cancelPendingVerifies()
        detEditor.abandonToken()
        resetTokenModel()
    }

    /** Dong bo display cua raw token hien tai vao editor. */
    private fun syncDisplayToEditor() {
        executeDetOps(
            detEditor.syncTo(
                if (composing.isEmpty()) "" else composedText(),
            ),
        )
    }

    private fun onKey(key: String) {
        runKeyAction(Unit) { onKeyNow(key) }
    }

    private fun onKeyNow(key: String) {
        // SPACE: delete chờ xuống trước nên flush delete.
        // DEL: chính là hành động xóa, không flush pending delete
        // kẻo xóa đôi (onBackspace tự flush space chờ).
        // Còn lại: flush pending theo thứ tự xuống.
        when (key) {
            "SPACE" -> flushPendingDelete(inline = true)
            "DEL" -> Unit
            else -> {
                flushPendingInOrder(inline = true)
                clearAutoSpace()
            }
        }
        keyDownSeq++
        when (key) {
            "SHIFT" -> {
                autoCapShift = false
                val now = System.currentTimeMillis()
                shiftState = when {
                    shiftState == ShiftState.LOCKED -> ShiftState.OFF
                    shiftState == ShiftState.ONCE && now - lastShiftTapMs < 350 ->
                        ShiftState.LOCKED
                    shiftState == ShiftState.ONCE -> ShiftState.OFF
                    else -> ShiftState.ONCE
                }
                lastShiftTapMs = now
                refreshKeyLabels()
            }
            // DEL/SPACE chay Now truc tiep: onKeyNow da la
            // action trong FIFO, xep hang lai se nhay sau
            // phim den sau (B1 v7.1 vong 2).
            "DEL" -> onBackspaceNow()
            "SPACE" -> onSpaceNow()
            "ENTER" -> onEnter()
            "?123" -> setSymbolMode(true, page2 = false)
            "=\\<" -> setSymbolMode(true, page2 = true)
            "ABC" -> setSymbolMode(false)
            "STICKER" -> showStickers()
            "CLIP" -> showClipboard()
            else -> lastDownCommittedChars = onTextKey(key)
        }
    }

    /**
     * Xử lý 1 phím ký tự. Trả về số ký tự đã commit thẳng vào editor
     * (dấu câu/ký tự/số/mật khẩu/ô có cấu trúc); 0 khi phím đi vào
     * buffer composing Telex (kể cả ô tìm KLIPY). Số này để hoàn tác
     * đúng khi nhấn giữ chọn ký tự phụ sau khi đã commit lúc chạm
     * xuống (v2.5).
     */
    /**
     * Boi den trong vung composing roi go/space (v6.2):
     * thay dung phan boi den nhu Gboard, khong append cuoi
     * buffer/commit tron tu. Duoi autocomplete khong tinh
     * la vung chon tay (selectedTextLength da loai). Chot
     * span composing giu chu, bo buffer, commit chu thay
     * the qua duong chung (commitText thay vung chon).
     * Tra true khi da thay.
     */
    private fun replaceSelectionInComposing(text: String): Boolean {
        if (composing.isEmpty()) return false
        if (editorSelStart >= 0 && editorSelEnd <= editorSelStart) {
            return false
        }
        // v6.3: editor bao tron span composing la vung chon
        // (echo controlled o cau dai) khong phai boi den tay:
        // phim dau tiep theo di vao buffer Telex, khong thay
        // mat am tiet ("fi" + x thanh "x", "chu" + x mat
        // "u" co dau). Chi boi den mot phan trong vung moi
        // thay nhu v6.2.
        if (ComposingEchoGuard.isComposingSpanSelection(
                composedText().length, composingRegionStart,
                editorSelStart, editorSelEnd,
            )
        ) {
            return false
        }
        val ic = currentInputConnection ?: return false
        if (safeSelectedText(ic) == composedText()) {
            return false
        }
        selectedTextLength(ic) ?: return false
        if (composingRegionStart >= 0 && editorSelStart >= 0 &&
            (editorSelStart < composingRegionStart ||
                editorSelEnd >
                composingRegionStart + composedText().length)
        ) {
            return false
        }
        if (!composingRewriteMode) {
            ic.finishComposingText()
        }
        composing.clear()
        composingCancel.clear()
        composingLiteralTail = false
        composingRegionStart = -1
        composingCommittedText = ""
        clearPendingEcho()
        clearPendingEscape()
        commitTextOrKeyEvents(ic, text)
        editorSelStart = -1
        editorSelEnd = -1
        refreshSuggestions()
        return true
    }

    private fun onTextKey(key: String): Int {
        pendingEscapeJustBackspaced = false
        if (imeMode == ImeMode.SEARCH) {
            return onSearchTextKey(key)
        }
        if (imeMode == ImeMode.TRANSLATE) {
            return onTranslateTextKey(key)
        }
        if (imeMode == ImeMode.MEDIA || imeMode == ImeMode.CLIPBOARD ||
            imeMode == ImeMode.SETTINGS
        ) {
            return 0
        }
        if (isPasswordField() || !isTelexAllowedField()) {
            // Mat khau/email/username/TYPE_NULL/so: commit thang
            // tung ky tu, khong Telex, khong goi y. TYPE_NULL di
            // phim cung trong executeDetOps.
            if (composing.isNotEmpty()) abandonToken()
            var ch = key
            if (shiftOn && ch.length == 1 && ch[0].isLetter()) {
                ch = ch.uppercase()
                consumeShiftOnce()
            }
            val selLen = detEditor.knownSelectionLength
            detEditor.noteExternalCommit(
                ch, trackTail = !isPasswordField(),
            )
            executeDetOps(
                listOf(DeterministicEditor.Op.Append(ch, selLen)),
            )
            return ch.length
        }
        // Boi den tay: phim thay dung vung chon, token cu bo
        // (chu token cu ngoai vung chon o lai nhu van ban thuong).
        val replacingSelection = detEditor.hasManualSelection
        if (replacingSelection && composing.isNotEmpty()) {
            abandonToken()
        }
        if (key == "." || key == "," || key == "!" || key == "?" ||
            key == ";" || key == ":"
        ) {
            commitComposing(learn = true)
            consumeShiftOnce()
            val tail = detEditor.committedTail
            if (!replacingSelection && tail != null &&
                tail.length >= 2 && tail.endsWith(" ") &&
                tail[tail.length - 2].isLetterOrDigit()
            ) {
                executeDetOps(detEditor.deleteBefore(1))
            }
            val addSpace = settings.spaceAfterPunctuation &&
                PunctuationSpacing.shouldAutoSpace(
                    enabled = true,
                    structuredField = isStructuredField(),
                    punct = key,
                    textBeforePunct =
                        detEditor.committedTail ?: "",
                )
            executeDetOps(
                detEditor.commitBoundary(
                    if (addSpace) "$key " else key,
                ),
            )
            if (key == "." || key == "!" || key == "?") {
                lastSpaceMs = 0L
            }
            if (addSpace) {
                markAutoSpace()
                maybeAutoCapitalize()
            }
            refreshSuggestions()
            return if (addSpace) 2 else 1
        }
        if (key.length == 1 && key[0].isDigit()) {
            val digitInLongToken =
                (composingLiteralTail &&
                    !composingLiteralTailFromBackspace) ||
                    (composing.length > 12 &&
                        composedText() == composing.toString())
            commitComposing(learn = true)
            consumeShiftOnce()
            executeDetOps(detEditor.commitBoundary(key))
            if (digitInLongToken) composingLiteralTail = true
            refreshSuggestions()
            return 1
        }
        if (symbolMode) {
            commitComposing(learn = true)
            consumeShiftOnce()
            executeDetOps(detEditor.commitBoundary(key))
            refreshSuggestions()
            return 1
        }
        var ch = key
        if (shiftOn && ch.length == 1 && ch[0].isLetter()) {
            ch = ch.uppercase()
            consumeShiftOnce()
        }
        // Duoi literal da xoa het buffer: chi con literal khi
        // duoi van ban ta commit van ket thuc bang chu/so cua
        // token dai; mat theo doi thi tat co, go Viet thuong.
        if (composing.isEmpty() && composingLiteralTail) {
            if (composingLiteralTailFromBackspace) {
                composingLiteralTail = false
            } else {
                val last = detEditor.committedTail?.lastOrNull()
                if (last == null || !last.isLetterOrDigit()) {
                    composingLiteralTail = false
                }
            }
        }
        if (composing.isNotEmpty() && composingLiteralTail &&
            composingLiteralTailFromBackspace && ch.length == 1 &&
            shouldResumeAfterBackspace(
                composing, ch[0], composingCancel,
            )
        ) {
            composingLiteralTail = false
        }
        // Them dau vao chu da chot truoc con tro (xoa space roi
        // go f: gi -> gi huyen). Chi khi khong boi den tay.
        if (composing.isEmpty() && !composingLiteralTail &&
            !replacingSelection &&
            currentInputConnection?.let {
                tryReadoptWordBeforeCursor(it, ch)
            } == true
        ) {
            syncDisplayToEditor()
            refreshSuggestions()
            return 0
        }
        if (pendingEscapeSession != null) {
            val pendKey = pendingEscapeKey
            val pendDisplay = pendingEscapeDisplay
            val pendBuffer = pendingEscapeBuffer
            val pendLiteral = pendingEscapeLiteralTail
            val pendFromBs = pendingEscapeFromBackspace
            val pendSession = pendingEscapeSession
            clearPendingEscape()
            if (ch.length == 1 &&
                ch[0].lowercaseChar() == pendKey &&
                pendDisplay.isNotEmpty() &&
                composedText() == pendDisplay.dropLast(1)
            ) {
                composing.clear()
                composing.append(pendBuffer)
                composingLiteralTail = pendLiteral
                composingLiteralTailFromBackspace = pendFromBs
                if (pendSession != null) {
                    composingCancel.restore(pendSession)
                }
                syncDisplayToEditor()
                refreshSuggestions()
                return 0
            }
        }
        composingLiteralTail = appendTelexKey(
            composing, ch, composingLiteralTail,
            composingLiteralTailFromBackspace, composingCancel,
        ) { prefix ->
            commitComposingOverflowPrefix(prefix)
        }
        if (replacingSelection) {
            executeDetOps(
                detEditor.startTokenReplacingSelection(
                    composedText(),
                ),
            )
        } else {
            syncDisplayToEditor()
        }
        refreshSuggestions()
        return 0
    }

    /** Phím có thể biến đổi chữ trước con trỏ (dấu thanh, móc
     *  w, gỡ dấu z, gấp đôi mũ a/e/o, d thành đ) không. */
    private fun isTelexModifierKey(ch: String): Boolean =
        ch.length == 1 &&
            ch[0].lowercaseChar() in "sfrxjwzaeod"

    /**
     * Phim bien doi khi buffer rong ma vung chon la mot tu
     * duy nhat (v6.6 goc 2): span vua finish-keep bi editor
     * bao la vung chon (restartInput AMBIGUOUS/DIFFERENT
     * giua hai phim, candidates=-1 + span-selection, vung
     * chon dai hon span kem khoang trang). Readopt thuong bi
     * chan boi vung chon, phim dau roi vao buffer rong va
     * setComposingText de len vung chon mat tron chu
     * ("meod" + s -> "s"). O day commit dang sau bien doi
     * (readopt duoc thi dang co dau, khong thi noi literal
     * nhu "meods") thay dung vung chon do, giu khoang trang
     * dau/cuoi cua vung chon. Duoi autocomplete thanh dia
     * chi (o cau truc, chu truoc neo la chu cai + vung chon
     * bat dau khoang trang/noi tiep tu) khong vao day, giu
     * duong readopt chu truoc neo nhu cu. Chi tin
     * getSelectedText doc duoc; null thi khong doan vung
     * chon tu hinh hoc cu.
     */
    private fun tryReadoptSelectedWord(
        ic: android.view.inputmethod.InputConnection,
        ch: String,
    ): Boolean {
        val selectedRaw = safeSelectedText(ic)
            ?: return false
        // Vung chon dang phan ra: chuan hoa NFC truoc khi
        // tach chu, commit thay tron vung chon that nen do
        // dai vung chon khong can tinh lai.
        val selected = detEditor.nfc(selectedRaw)
        val core = ComposingEchoGuard.modifierSelectionWord(
            selected,
        ) ?: return false
        val beforeAnchor = safeTextBeforeCursor(ic, 24)
            ?: return false
        val prev = detEditor.nfc(beforeAnchor).lastOrNull()
        if (prev != null && prev.isLetterOrDigit() &&
            (selected.first() == ' ' || isStructuredField())
        ) {
            // Duoi autocomplete sau chu tron ven o thanh dia
            // chi / goi y tu tiep theo: phim dau thuoc ve chu
            // truoc neo, duong readopt thuong xu ly.
            return false
        }
        val rawAfter = TelexEngine.readoptBuffer(core, ch[0])
        val display = if (rawAfter != null) {
            TelexEngine.compose(rawAfter)
        } else {
            core + ch
        }
        val prefix = selected.takeWhile { it == ' ' }
        val suffix = selected.takeLastWhile { it == ' ' }
        commitTextOrKeyEvents(ic, prefix + display + suffix)
        editorSelStart = -1
        editorSelEnd = -1
        if (downUndoState.valid) {
            downUndoState.adoptedWordBefore = core
        }
        return true
    }

    /**
     * Nạp chữ ngay trước con trỏ vào buffer composing để thêm
     * dấu. Chỉ khi không có vùng chọn tay, chữ là một âm tiết
     * dựng lại được ([TelexEngine.readoptBuffer] tự kiểm
     * round-trip + phím thật sự biến đổi chữ; chữ Anh/lạ giữ
     * nguyên đường gõ thường), và ký tự trước chữ không phải
     * chữ/số/_/./@ của token cấu trúc (username/email). Đuôi
     * autocomplete thanh địa chỉ đang bôi đen sau chữ đã chốt
     * (tiến + đuôi "g việt", tiếng + đuôi " việt") không chặn
     * readopt: phím dấu nạp lại chữ trước neo chọn như không
     * có đuôi, [updateComposing] thay đuôi gợi ý bằng chữ
     * composing mới rồi editor tự điền đuôi mới. Bôi đen tay
     * trong chữ (neo chọn giữa âm tiết, phần được chọn là
     * phần còn lại của chữ) vẫn chặn, phím gõ thay vùng chọn
     * như thường. Xóa chữ cũ khỏi editor rồi
     * [updateComposing] vẽ lại dạng có dấu ở cùng vị trí; app
     * từ chối xóa thì không nạp.
     */
    private fun tryReadoptWordBeforeCursor(
        ic: android.view.inputmethod.InputConnection,
        ch: String,
    ): Boolean {
        // v7.0 xac dinh: doc chu ngay truoc con tro (dau vao cua
        // tinh nang them dau, khong phai probe sua chu), engine
        // xac nhan nap lai duoc va phim that su bien doi thi xoa
        // dung chu do roi token moi hien dang co dau qua
        // syncDisplayToEditor o caller. Xoa tra false thi huy,
        // phim di duong thuong, khong doan trang thai editor.
        if (!isTelexModifierKey(ch)) return false
        val beforeRaw = safeTextBeforeCursor(ic, 24)
            ?: return false
        // Chu truoc con tro dang phan ra (co + dau ket hop):
        // tach chu tren dang NFC, xoa theo do dai that cua
        // hau to phan ra trong editor.
        val before = detEditor.nfc(beforeRaw)
        var start = before.length
        while (start > 0 && before[start - 1].isLetter()) start--
        val word = before.substring(start)
        if (word.isEmpty() || word.length > 10) return false
        if (start == 0 && before.length >= 24) return false
        if (start > 0) {
            val prev = before[start - 1]
            if (prev.isLetterOrDigit() || prev == '_' ||
                prev == '.' || prev == '@'
            ) {
                return false
            }
        }
        val rawAfter = TelexEngine.readoptBuffer(word, ch[0])
        if (rawAfter == null) {
            if (!TelexEngine.isEscapeRepeatLiteral(word, ch[0])) {
                return false
            }
            executeDetOps(detEditor.commitBoundary(ch))
            return true
        }
        val actualWordLength =
            detEditor.suffixActualLength(beforeRaw, word)
                ?: word.length
        val readoptDeleted = try {
            ic.deleteSurroundingText(actualWordLength, 0)
        } catch (e: Exception) {
            false
        }
        if (!readoptDeleted) {
            return false
        }
        detEditor.noteReadopted(actualWordLength, word.length, word)
        composing.clear()
        composing.append(rawAfter)
        composingLiteralTail = false
        composingRegionStart = -1
        composingCommittedText = ""
        composingCancel.clear()
        val cancelIndex =
            TelexEngine.toneCancelDisplayIndex(word, ch[0])
        if (cancelIndex >= 0) {
            composingCancel.add(ch[0].lowercaseChar(), cancelIndex)
        }
        refreshToneCancelSession(composing, composingCancel)
        if (downUndoState.valid) {
            downUndoState.adoptedWordBefore = word
        }
        return true
    }

    /** Như [tryReadoptWordBeforeCursor] cho ô tìm/dịch: chữ cuối
     *  query đã chốt nạp lại vào buffer composing của ô đó. */
    private fun tryReadoptIntoBuffer(
        query: StringBuilder,
        buffer: StringBuilder,
        ch: String,
        session: ToneCancelSession,
    ): Boolean {
        if (!isTelexModifierKey(ch) || buffer.isNotEmpty()) {
            return false
        }
        var start = query.length
        while (start > 0 && query[start - 1].isLetter()) start--
        val word = query.substring(start)
        if (word.isEmpty() || word.length > 10) return false
        if (start > 0) {
            val prev = query[start - 1]
            if (prev.isLetterOrDigit() || prev == '_' ||
                prev == '.' || prev == '@'
            ) {
                return false
            }
        }
        val rawAfter = TelexEngine.readoptBuffer(word, ch[0])
        if (rawAfter == null) {
            if (!TelexEngine.isEscapeRepeatLiteral(word, ch[0])) {
                return false
            }
            query.append(ch)
            return true
        }
        query.delete(start, query.length)
        buffer.append(rawAfter)
        val cancelIndex = TelexEngine.toneCancelDisplayIndex(word, ch[0])
        if (cancelIndex >= 0) {
            session.add(ch[0].lowercaseChar(), cancelIndex)
        }
        refreshToneCancelSession(buffer, session)
        if (downUndoState.valid) {
            downUndoState.adoptedWordBefore = word
        }
        return true
    }

    /** Cập nhật cờ đã chứng minh chữ đôi của phiên hủy dấu.
     *  Buffer nhiều site thì dựng lại danh sách phiên từ
     *  engine (vị trí/proven từng site theo đuôi hiện tại). */
    private fun refreshToneCancelSession(
        buffer: StringBuilder,
        session: ToneCancelSession,
    ) {
        if (session.literalBoundary >= 0) {
            val boundary = session.literalBoundary
            val prefix = session.entries.filter {
                it.index < boundary
            }
            val suffix = if (boundary <= buffer.length) {
                buffer.substring(boundary)
            } else {
                ""
            }
            val suffixSessions =
                TelexEngine.toneCancelSegmentSessions(suffix)
                    .map {
                        ToneCancelSession.Entry(
                            it.key, it.index + boundary,
                            it.proven, it.commitDouble,
                        )
                    }
            session.entries.clear()
            session.entries.addAll(prefix + suffixSessions)
            return
        }
        if (session.isEmpty || buffer.isEmpty()) return
        val sessions = TelexEngine.toneCancelSegmentSessions(
            buffer.toString(),
        )
        if (sessions.isNotEmpty()) {
            session.replaceAll(sessions)
        } else {
            session.entries.last().proven =
                TelexEngine.isToneCancelProvenDouble(
                    buffer.toString(),
                )
        }
    }

    /** Biên segment thoát đã khớp trong phiên (cans/data/
     *  canw/dad/cǎs): buffer literal sau xóa giữ tiền tố
     *  segment thoát, đuôi gõ lại compose độc lập. Buffer
     *  xóa giữ chữ đôi tiền tố canonical (cansoffic/
     *  datacas) đã có phiên site đuôi nên không qua đây,
     *  hiển thị literal nguyên văn. */
    /** Nguyên âm hiển thị kể cả mũ/móc/dấu (cuôis: ô+i
     *  trước phím thoát s là cụm đã modifier). */
    private fun isDisplayVowel(c: Char): Boolean =
        c in "aeiouy" ||
            c in "ăâêôơưáàảãạắằẳẵặấầẩẫậéèẻẽẹếềểễệ" +
            "íìỉĩịóòỏõọốồổỗộớờởỡợúùủũụứừửữựýỳỷỹỵ"

    /** Phiên cuối là site thoát không canonical đã khớp
     *  segment: phím dấu segment canonical sau là site
     *  mới độc lập, không nuốt như hủy dấu cùng segment
     *  (asa+f+f, officea+s+s phiên canonical nguyên âm
     *  đơn vẫn nuốt). */
    private fun escapeSegmentComplete(
        buffer: StringBuilder,
        session: ToneCancelSession,
    ): Boolean {
        if (session.isEmpty) return false
        val buf = buffer.toString().lowercase()
        val index = session.index
        if (index < 1 || index >= buf.length ||
            buf[index] != session.key
        ) {
            return false
        }
        if (session.key in "aeowd") return true
        val before = buf[index - 1]
        return before !in "aeiouy" || before in "ăâêôơư" ||
            (index >= 2 && isDisplayVowel(buf[index - 2]))
    }

    /** Trang thai token hien tai dang ham thuan cua
     *  engine: moi bien commit/hien thi dung chung
     *  [TelexEngine.tokenCommitForm]/
     *  [TelexEngine.tokenDisplayForm] (v7.6, harness
     *  chay dung ham production thay mirror Service). */
    private fun tokenState(
        literalTail: Boolean,
        literalTailFromBackspace: Boolean,
        session: ToneCancelSession,
    ): TelexEngine.TokenState = TelexEngine.TokenState(
        literalTail = literalTail,
        literalTailFromBackspace = literalTailFromBackspace,
        literalBoundary = session.literalBoundary,
        literalPrefixCommit = session.literalPrefixCommit,
        sessionEntries = session.entries.map {
            TelexEngine.ToneCancelSiteState(
                it.key, it.index, it.proven, it.commitDouble,
            )
        },
    )

    /** Hiển thị/chốt buffer literal sau xóa: segment
     *  thoát/canonical trong buffer (officecanss gõ lại
     *  sau xóa) compose theo segment; đuôi gõ lại sau
     *  biên segment thoát (cans+office, data+cassy)
     *  compose độc lập khi đã có cặp site; còn lại
     *  literal nguyên văn (ofice/afu/cansoffic). */
    private fun literalDisplay(
        buffer: StringBuilder,
        session: ToneCancelSession,
        forCommit: Boolean,
    ): String = TelexEngine.literalTokenForm(
        buffer.toString(),
        tokenState(
            literalTail = true,
            literalTailFromBackspace = true,
            session = session,
        ),
        forCommit,
    )

    /**
     * Dạng chốt của buffer Telex ở mọi đường chốt
     * (space/Enter/dấu câu/số/ký tự/gợi ý/panel/finish/
     * tìm/dịch): phiên hủy dấu còn sống (bất kỳ site
     * nào) thì không mở khóa literal sau xóa, chốt giữ
     * chữ đơn đã thoát (casse->case, caffe->cafe,
     * af/afu/of/mis/cof/pus) không lật dấu Việt; không
     * phiên mà buffer đã về âm tiết Việt thì mở khóa
     * chốt có dấu (nhaws -> nhắ); đuôi tràn trần
     * collapse cặp hủy trong mảnh đuôi; chữ đôi Anh
     * thật khôi phục đủ đôi (office/coffee/messenger/
     * different), w/o đơn giữ nguyên (whatsapp/phuo).
     */
    private fun commitWord(
        buffer: StringBuilder,
        literalTail: Boolean,
        literalTailFromBackspace: Boolean,
        session: ToneCancelSession,
    ): String = TelexEngine.tokenCommitForm(
        buffer.toString(),
        tokenState(
            literalTail, literalTailFromBackspace, session,
        ),
    )

    /**
     * Gõ lại sau xóa: phiên hủy dấu còn sống thì giữ khóa
     * literal chữ đơn (af + u = afu, of + ice = ofice), trừ
     * bấm lại đúng phím hủy ở cuối buffer thì mở khóa để hủy
     * dấu lần nữa sạch từng phím (af + f = af rồi afu). Không
     * có phiên thì rule mở khóa Telex cũ (nhaws + c = nhắc).
     */
    private fun shouldResumeAfterBackspace(
        buffer: StringBuilder,
        ch: Char,
        session: ToneCancelSession,
    ): Boolean {
        if (!session.isEmpty) {
            // Vòng 4: biên segment sau xóa, phím đầu segment
            // sau trùng phím hủy segment trước
            // (dataa+affix, conoo+office, dadd+dataa) là
            // onset segment mới, không mở khóa. Chỉ mở khóa
            // âm tiết hủy dấu ngắn (af+f/of+f/pus+s).
            if (session.literalBoundary >= 0 &&
                (buffer.length > 3 || session.key in "aeowd")
            ) {
                return false
            }
            // Chỉ mở khóa khi buffer thô dựng lại đúng dạng
            // hiển thị literal (af+f=af, of+f=of, pus+s=pus).
            // Tiền tố nhiều site (asaf+f, officeas+s) dựng
            // lại thô sẽ lật dấu (asaff=âf) nên giữ literal,
            // phím hủy được nuốt ở appendTelexKey.
            return ch.lowercaseChar() == session.key &&
                buffer.isNotEmpty() &&
                buffer[buffer.length - 1].lowercaseChar() ==
                session.key &&
                TelexEngine.compose(
                    buffer.toString() + ch,
                ) == buffer.toString()
        }
        if (session.literalBoundary == buffer.length &&
            buffer.isNotEmpty() &&
            buffer[buffer.length - 1].lowercaseChar()
            in "aeowd" &&
            TelexEngine.compose(
                buffer.toString() +
                    buffer[buffer.length - 1]
                        .lowercaseChar(),
            ) == buffer.toString() &&
            ch.lowercaseChar() !in "aeiou"
        ) {
            // Tiền tố hiển thị kết phím thoát aeowd
            // (quungw/dadd/data/cans) + onset segment
            // sau: giữ biên literal, segment sau compose
            // độc lập (quungw+duowng), không mở khóa đọc
            // w/d/a/e/o thành modifier segment trước.
            return false
        }
        return TelexEngine.shouldResumeTelexAfterBackspace(
            buffer.toString(), ch,
        )
    }

    private class TelexBackspaceResult(
        val next: String,
        val literalTail: Boolean,
        val literalTailFromBackspace: Boolean,
    )

    /**
     * v5.1: DEL xóa đúng 1 ký tự HIỂN THỊ, mọi họ buffer.
     * Cơ chế gốc họ lỗi xóa (depressi DEL ra dêps mất 4
     * ký tự, papay DEL ra pâp, cuố DEL ra cuổ đổi dấu,
     * uých DEL ra uych, dataabase DEL hồi chữ thoát
     * dataabas): hiển thị là hàm mất mát của buffer thô
     * (modifier hấp thụ/unwind/phím thoát bị nuốt), dựng
     * lại buffer từ phím thô còn lại không bảo toàn tiền
     * tố hiển thị khi xóa qua biên hấp thụ/unwind. Rule ở
     * tầng cơ chế: kết quả xóa phải hiển thị đúng tiền tố
     * hiển thị bỏ ký tự cuối; không đạt thì buffer thành
     * đúng tiền tố đó khóa literal (phiên marker giữ chốt
     * literal khi tiền tố tự nó trùng chuỗi Telex như
     * papa/depress), gõ tiếp nối literal, xóa tiếp từng
     * ký tự. Áp mọi buffer composing/tìm/dịch qua hàm này.
     */
    private fun backspaceTelexBuffer(
        buffer: StringBuilder,
        literalTail: Boolean,
        literalTailFromBackspace: Boolean,
        session: ToneCancelSession,
    ): TelexBackspaceResult {
        // v7.10: display = commit o moi trang thai token
        // (office hien du doi, casse hien case), backspace
        // xoa dung 1 ky tu dang hien thi do.
        fun displayOf(
            raw: String,
            tail: Boolean,
            fromBackspace: Boolean,
        ): String = if (raw.isEmpty()) {
            ""
        } else {
            TelexEngine.tokenDisplayForm(
                raw, tokenState(tail, fromBackspace, session),
            )
        }
        val before = displayOf(
            buffer.toString(), literalTail,
            literalTailFromBackspace,
        )
        val beforeCommit = commitWord(
            buffer, literalTail, literalTailFromBackspace,
            session,
        )
        val result = backspaceTelexBufferInner(
            buffer, literalTail, literalTailFromBackspace,
            session,
        )
        if (before.isEmpty()) return result
        val target = before.dropLast(1)
        val after = displayOf(
            result.next, result.literalTail,
            result.literalTailFromBackspace,
        )
        if (after == target) return result
        session.literalBoundary = if (target.isNotEmpty()) {
            target.length
        } else {
            -1
        }
        session.literalPrefixCommit = if (target.isNotEmpty()) {
            TelexEngine.prefixCommitForDisplayPrefix(
                beforeCommit, target, before,
            )
        } else {
            ""
        }
        session.prune(target.length)
        if (session.isEmpty && target.isNotEmpty() &&
            TelexEngine.tokenCommitForm(target) != target
        ) {
            session.add(
                target[target.length - 1].lowercaseChar(),
                target.length - 1,
            )
        }
        return TelexBackspaceResult(
            target, target.isNotEmpty(), target.isNotEmpty(),
        )
    }

    /**
     * Xóa 1 ký tự hiển thị của buffer Telex, gồm phiên hủy
     * dấu v5.0: đuôi đã khóa literal (affuck/pussh) hoặc
     * đang mơ hồ chưa chứng minh (traffic/offic) thì buffer
     * về tiền tố hiển thị literal chữ đơn (trafic → trafi,
     * không hồi traffi), phiên còn sống để gõ lại đuôi sạch;
     * chữ đôi
     * đã chứng minh (office) xóa giữ chữ đôi tiền tố
     * (offic/offi/off/of) rồi gõ lại đuôi literal chữ đơn
     * được. Xóa qua vị trí hủy (còn a/o) thì xóa phiên.
     */
    private fun backspaceTelexBufferInner(
        buffer: StringBuilder,
        literalTail: Boolean,
        literalTailFromBackspace: Boolean,
        session: ToneCancelSession,
    ): TelexBackspaceResult {
        val raw = buffer.toString()
        if (!literalTail && !session.isEmpty &&
            TelexEngine.hasEscapeCanonicalSegment(raw)
        ) {
            // Xóa trong token segment: buffer thành tiền tố
            // hiển thị khóa literal + biên segment, gõ lại
            // đuôi như segment mới (cansscoffee xóa về
            // canscof gõ fee, cassycanss về casy gõ canss).
            val commitFull = commitWord(
                buffer, false, false, session,
            )
            val displayFull = TelexEngine.tokenDisplayForm(
                raw,
                tokenState(literalTail, literalTailFromBackspace, session),
            )
            val next = displayFull.dropLast(1)
            session.literalBoundary = if (next.isNotEmpty()) {
                next.length
            } else {
                -1
            }
            session.literalPrefixCommit =
                if (next.isNotEmpty()) {
                    TelexEngine.prefixCommitForDisplayPrefix(
                        commitFull, next, displayFull,
                    )
                } else {
                    ""
                }
            session.prune(next.length)
            return TelexBackspaceResult(
                next, next.isNotEmpty(), next.isNotEmpty(),
            )
        }
        // Xóa lui trong mảnh đuôi tràn trần có phiên hủy
        // dấu: xóa ký tự hiển thị collapse cuối, buffer
        // thành tiền tố literal (office -> offic,
        // affuck -> afuc), phiên còn sống khóa chốt.
        if (literalTail && !literalTailFromBackspace &&
            !session.isEmpty
        ) {
            val commitFull = commitWord(
                buffer, literalTail, literalTailFromBackspace,
                session,
            )
            val displayFull = TelexEngine.tokenDisplayForm(
                raw,
                tokenState(literalTail, literalTailFromBackspace, session),
            )
            val next = displayFull.dropLast(1)
            session.literalBoundary = next.length
            session.literalPrefixCommit =
                TelexEngine.prefixCommitForDisplayPrefix(
                    commitFull, next, displayFull,
                )
            session.prune(next.length)
            return TelexBackspaceResult(next, true, true)
        }
        val pair = if (session.isEmpty) {
            ""
        } else {
            "${session.key}${session.key}"
        }
        if (!session.isEmpty && !session.proven &&
            !literalTail &&
            (TelexEngine.isToneCancelLiteralTail(raw) ||
                TelexEngine.isToneCancelPendingSingle(raw)) &&
            raw.lowercase().contains(pair)
        ) {
            val commitFull = commitWord(
                buffer, literalTail, literalTailFromBackspace,
                session,
            )
            val displayFull = TelexEngine.tokenDisplayForm(
                raw,
                tokenState(literalTail, literalTailFromBackspace, session),
            )
            val next = displayFull.dropLast(1)
            session.literalBoundary = next.length
            session.literalPrefixCommit =
                TelexEngine.prefixCommitForDisplayPrefix(
                    commitFull, next, displayFull,
                )
            // Nhiều site: xóa qua site nào bỏ phiên site đó,
            // phiên trước vẫn còn (officeassuck -> officea).
            session.prune(next.length)
            return TelexBackspaceResult(next, true, true)
        }
        val displayFull = TelexEngine.tokenDisplayForm(
            raw,
            tokenState(literalTail, literalTailFromBackspace, session),
        )
        val commitFull = commitWord(
            buffer, literalTail, literalTailFromBackspace,
            session,
        )
        val deletedIndex = displayFull.length - 1
        val sessionsBefore = session.entries.map {
            ToneCancelSession.Entry(
                it.key, it.index, it.proven, it.commitDouble,
            )
        }
        var tail = literalTail
        var fromBackspace = literalTailFromBackspace
        if (!tail &&
            (TelexEngine.isLiteralToken(raw) ||
                (!session.isEmpty && session.proven)) &&
            !(!session.isEmpty && !session.proven &&
                raw.lowercase().contains(pair))
        ) {
            tail = true
            fromBackspace = true
        }
        val next = if (tail) {
            raw.dropLast(1)
        } else {
            TelexEngine.backspace(raw)
        }
        if (tail && fromBackspace &&
            (session.literalBoundary < 0 ||
                next.length <= session.literalBoundary)
        ) {
            session.literalBoundary = next.length
            if (session.literalPrefixCommit.isNotEmpty()) {
                var result =
                    session.literalPrefixCommit.dropLast(1)
                for (entry in sessionsBefore) {
                    if (entry.index == deletedIndex &&
                        entry.commitDouble &&
                        result.endsWith(entry.key)
                    ) {
                        result = result.dropLast(1)
                    }
                }
                if (next.isNotEmpty() &&
                    (result.startsWith(next) ||
                        (result.length < next.length &&
                            next.startsWith(result))) &&
                    TelexEngine.compose(result) != next &&
                    TelexEngine.compose(result) !=
                    next + next.last()
                ) {
                    result = next
                }
                session.literalPrefixCommit = result
            } else if (displayFull.dropLast(1) == next) {
                session.literalPrefixCommit =
                    TelexEngine.prefixCommitForDisplayPrefix(
                        commitFull, next, displayFull,
                    )
            }
        }
        if (next.isEmpty() && fromBackspace) {
            tail = false
            session.clearBoundary()
        }
        val displayLength = when {
            next.isEmpty() -> 0
            tail -> next.length
            else -> TelexEngine.compose(next).length
        }
        session.prune(displayLength)
        if (session.literalBoundary >= 0 ||
            (pair.isNotEmpty() &&
                next.lowercase().contains(pair))
        ) {
            // Buffer tiền tố literal (offic) không còn cặp
            // đúp trong buffer thô để engine chứng minh,
            // giữ cờ proven của phiên; còn cặp đúp thì làm
            // mới proven/vị trí từng site theo buffer mới.
            refreshToneCancelSession(
                StringBuilder(next), session,
            )
        }
        return TelexBackspaceResult(next, tail, fromBackspace)
    }

    /**
     * Thêm 1 phím chữ vào buffer Telex [buffer] (composing chính
     * hoặc ô tìm KLIPY), gồm 'z' gỡ dấu và trần buffer. Trả về cờ
     * đuôi literal mới. Buffer đạt [MAX_COMPOSING_RAW]: nếu có
     * biên segment Việt hoàn chỉnh ([TelexEngine.overflowSplit],
     * không phiên hủy dấu, không đuôi literal) thì chốt tiền tố
     * tới biên qua [commitOverflow] và đuôi segment sau compose
     * tiếp như token mới — nguyeenx lặp không bị cắt giữa
     * segment làm segment sau mất compose. Không có biên an
     * toàn (token Anh dài) thì chốt cả buffer qua
     * [commitOverflow] và phần đuôi giữ nguyên văn
     * ([literalTail] true: append thẳng, 'z' cũng là chữ z) —
     * token dài hơn trần không bị Telex ăn đuôi như trần 12 cũ
     * (accessibilities -> accessibilitiế, audit r3), đồng thời
     * buffer không phình vô hạn làm compose/setComposingText
     * toàn chuỗi mỗi phím chậm dần. [commitOverflow] nhận chuỗi
     * thô cần chốt (tiền tố khi split, cả buffer khi không) và
     * tự xóa buffer của caller; đường split đặt lại buffer
     * thành đuôi sau khi callback chạy.
     */
    private fun appendTelexKey(
        buffer: StringBuilder,
        ch: String,
        literalTail: Boolean,
        literalTailFromBackspace: Boolean,
        session: ToneCancelSession,
        commitOverflow: (String) -> Unit,
    ): Boolean {
        var tail = literalTail
        var fromBackspace = literalTailFromBackspace
        if (buffer.length >= MAX_COMPOSING_RAW) {
            if (!tail && session.isEmpty) {
                val raw = buffer.toString() + ch
                val cut = TelexEngine.overflowSplit(raw)
                if (cut > 0) {
                    commitOverflow(raw.substring(0, cut))
                    buffer.clear()
                    buffer.append(raw.substring(cut))
                    session.clear()
                    refreshToneCancelSession(buffer, session)
                    return false
                }
            }
            commitOverflow(buffer.toString())
            session.clear()
            tail = true
            fromBackspace = false
        }
        if (tail) {
            val boundarySuffix =
                if (session.literalBoundary >= 0 &&
                    session.literalBoundary <= buffer.length
                ) {
                    buffer.substring(session.literalBoundary)
                } else {
                    ""
                }
            val boundarySegmentStarted =
                boundarySuffix.any {
                    it.lowercaseChar() in "aeiouy"
                } || (session.entries.size >= 2 &&
                    session.proven &&
                    session.index == buffer.length - 1)
            if (!boundarySegmentStarted &&
                !(session.literalBoundary >= 0 &&
                    buffer.length <=
                    session.literalBoundary) &&
                ch.length == 1 && buffer.length >= 2 &&
                ch[0].lowercaseChar() in "sfrxj" &&
                buffer[buffer.length - 1].lowercaseChar() ==
                ch[0].lowercaseChar() &&
                buffer[buffer.length - 2].lowercaseChar() in
                "aeiouy"
            ) {
                if (fromBackspace && !session.isEmpty &&
                    !escapeSegmentComplete(buffer, session)
                ) {
                    // Hủy dấu site mới sau khi xóa về tiền tố
                    // literal (asa+f+f, officea+s+s, asaf+f):
                    // phím đúp là phím chức năng, nuốt nó và
                    // nhớ phiên mới, chữ đơn không đổi.
                    // Segment thoát đã khớp (cans/data/canW/
                    // dad) thì phím dấu segment canonical sau
                    // là site độc lập, không nuốt.
                    session.add(
                        ch[0].lowercaseChar(), buffer.length - 1,
                    )
                    return true
                }
                if (!fromBackspace) {
                    // Mảnh đuôi tràn trần: nhớ phiên hủy dấu
                    // trong mảnh để xóa lui/chốt giữ chữ đơn.
                    val cancelIndex =
                        TelexEngine.toneCancelDisplayIndex(
                            buffer.toString(), ch[0],
                        )
                    if (cancelIndex >= 0) {
                        session.add(
                            ch[0].lowercaseChar(), cancelIndex,
                        )
                    }
                }
            }
            buffer.append(ch)
            if (!fromBackspace ||
                session.literalBoundary >= 0
            ) {
                refreshToneCancelSession(buffer, session)
            }
            return true
        }
        // v5.0: phím này hủy dấu đang có hiệu lực thì nhớ
        // phiên hủy dấu của từ hiện tại trước khi append.
        // Chỉ kiểm khi phím dấu lặp đúng phím cuối buffer
        // (đúp kề nhau) để hot path gõ thường không replay.
        if (ch.length == 1 && buffer.isNotEmpty() &&
            ch[0].lowercaseChar() in "sfrxjaeowd" &&
            buffer[buffer.length - 1].lowercaseChar() ==
            ch[0].lowercaseChar()
        ) {
            val cancelIndex = TelexEngine.toneCancelDisplayIndex(
                buffer.toString(), ch[0],
            )
            if (cancelIndex >= 0) {
                session.add(ch[0].lowercaseChar(), cancelIndex)
            }
        }
        if (ch == "z" || ch == "Z") {
            // v5.4: z luôn append raw, không removeTone tại
            // append nữa. Compose đọc z cuối token là gỡ dấu
            // (casz=ca, casf+z=ca không hồi dấu cũ, tieengsz
            // chốt tiêng), còn z giữa token là chữ literal
            // (horizon/freeze/crazy/caszebra identity,
            // tieengs+z+ebra=tiếngzebra). Bản cũ removeTone
            // trên tiền tố dở làm horizon thành hoion.
            buffer.append(ch)
        } else {
            // Gõ thường — kể cả phím dấu (s/f/r/x/j): chỉ append vào
            // buffer, TelexEngine.compose() lo bấm đúp thì hủy dấu,
            // bấm dấu khác thì thay dấu, tự ngừng khi không phải
            // tiếng Việt.
            buffer.append(ch)
        }
        refreshToneCancelSession(buffer, session)
        return false
    }

    /** Chuỗi ô tìm đang compose, đuôi token dài giữ nguyên văn. */
    private fun searchComposedText(): String =
        TelexEngine.tokenDisplayForm(
            searchComposing.toString(),
            tokenState(
                searchLiteralTail,
                searchLiteralTailFromBackspace, searchCancel,
            ),
        )

    /** Chốt buffer Telex ô tìm KLIPY vào query đã commit. */
    private fun commitSearchComposing() {
        if (searchComposing.isEmpty()) {
            searchCancel.clear()
            searchLiteralTail = false
            return
        }
        // commitWord: phiên hủy dấu còn sống không mở khóa
        // literal sau xóa (af/of/cary chốt nguyên chữ đơn),
        // không phiên mới mở khóa về âm tiết Việt (nhắ).
        searchQuery.append(
            commitWord(
                searchComposing, searchLiteralTail,
                searchLiteralTailFromBackspace, searchCancel,
            ),
        )
        searchComposing.clear()
        searchCancel.clear()
        searchLiteralTail = false
    }

    /** Chốt tiền tố tràn trần ô tìm: split tại biên segment
     *  Việt thì query nhận dạng chốt của tiền tố, đuôi segment
     *  sau compose tiếp; bằng cả buffer là đường cũ. */
    private fun commitSearchOverflowPrefix(prefix: String) {
        if (prefix.length >= searchComposing.length) {
            commitSearchComposing()
            return
        }
        searchQuery.append(TelexEngine.tokenCommitForm(prefix))
        searchComposing.clear()
        searchCancel.clear()
        searchLiteralTail = false
    }

    /** Vẽ lại ô tìm KLIPY: query đã chốt + âm tiết đang compose. */
    private fun updateSearchQueryView() {
        if (!::queryView.isInitialized) return
        val display = searchQuery.toString() +
            if (searchComposing.isEmpty()) "" else searchComposedText()
        queryView.text = display.ifEmpty {
            getString(R.string.klipy_search_hint)
        }
    }

    /**
     * Gõ trong ô tìm KLIPY: Telex compose như ô thường (gõ "meof"
     * ra "mèo" khớp hint), dấu câu/số/ký tự chốt âm tiết rồi thêm
     * thẳng. Trả về 0 khi phím vào buffer (hoàn tác nhấn giữ khôi
     * phục buffer), 1 khi commit thẳng vào query.
     */
    private fun onSearchTextKey(key: String): Int {
        if (key.length != 1) return 0
        val c = key[0]
        if (c.isLetter() && !symbolMode) {
            var ch = key
            if (shiftOn) {
                ch = ch.uppercase()
                consumeShiftOnce()
            }
            // Đuôi literal đã xóa hết buffer: chỉ còn literal khi
            // query đã chốt vẫn kết thúc bằng chữ/số của token dài.
            if (searchComposing.isEmpty() && searchLiteralTail &&
                (searchLiteralTailFromBackspace ||
                    searchQuery.isEmpty() ||
                    !searchQuery[searchQuery.length - 1].isLetterOrDigit())
            ) {
                searchLiteralTail = false
            }
            if (searchComposing.isNotEmpty() && searchLiteralTail &&
                searchLiteralTailFromBackspace && ch.length == 1 &&
                shouldResumeAfterBackspace(
                    searchComposing, ch[0], searchCancel,
                )
            ) {
                searchLiteralTail = false
            }
            if (!searchLiteralTail && tryReadoptIntoBuffer(
                    searchQuery, searchComposing, ch, searchCancel,
                )
            ) {
                updateSearchQueryView()
                return 0
            }
            searchLiteralTail = appendTelexKey(
                searchComposing, ch, searchLiteralTail,
                searchLiteralTailFromBackspace, searchCancel,
            ) { prefix ->
                commitSearchOverflowPrefix(prefix)
            }
            updateSearchQueryView()
            return 0
        }
        // Số/ký tự giữa token dài literal: đuôi chữ sau vẫn literal.
        val keyInLongToken = c.isDigit() &&
            ((searchLiteralTail && !searchLiteralTailFromBackspace) ||
                (searchComposing.length > 12 &&
                    searchComposedText() == searchComposing.toString()))
        commitSearchComposing()
        consumeShiftOnce()
        searchQuery.append(key)
        if (keyInLongToken) searchLiteralTail = true
        updateSearchQueryView()
        return 1
    }

    /**
     * Trạng thái hoàn tác nhấn giữ ký tự phụ, dùng chung 1 instance
     * (chỉ 1 popup tại một thời điểm; ngón thứ hai gõ chen làm
     * [seq] lệch nên hoàn tác tự hủy — B7 audit v2.5, bản cũ khôi
     * phục buffer cũ làm mất chữ ngón kia vừa gõ). Chụp trước khi
     * commit lúc chạm xuống; [committedChars]/[seq] điền sau onKey.
     */
    private class DownUndoState {
        var valid = false
        var mode: ImeMode = ImeMode.TEXT
        var composingBefore: String = ""
        var composingLiteralTailBefore: Boolean = false
        var composingLiteralTailFromBackspaceBefore: Boolean = false
        var composingCancelBefore: ToneCancelSession.Snapshot =
            ToneCancelSession().snapshot()
        var searchQueryLenBefore: Int = 0
        var searchComposingBefore: String = ""
        var searchLiteralTailBefore: Boolean = false
        var searchLiteralTailFromBackspaceBefore: Boolean = false
        var searchCancelBefore: ToneCancelSession.Snapshot =
            ToneCancelSession().snapshot()
        var translateQueryLenBefore: Int = 0
        var translateComposingBefore: String = ""
        var translateLiteralTailBefore: Boolean = false
        var translateLiteralTailFromBackspaceBefore: Boolean = false
        var translateCancelBefore: ToneCancelSession.Snapshot =
            ToneCancelSession().snapshot()
        var shiftBefore: ShiftState = ShiftState.OFF
        // Chữ đã chốt được nạp lại vào composing bởi phím chạm
        // xuống này (thêm dấu sau xóa cách): hoàn tác khôi phục
        // chữ gốc thay vì xóa mất chữ.
        var adoptedWordBefore: String = ""
        var committedChars: Int = 0
        var seq: Int = -1
    }

    private val downUndoState = DownUndoState()
    private var lastDownCommittedChars = 0

    private fun captureDownUndo(key: String, alternates: List<String>) {
        val st = downUndoState
        st.valid = alternates.isNotEmpty()
        if (!st.valid) return
        st.mode = imeMode
        st.composingBefore = composing.toString()
        st.composingLiteralTailBefore = composingLiteralTail
        st.composingLiteralTailFromBackspaceBefore =
            composingLiteralTailFromBackspace
        st.composingCancelBefore = composingCancel.snapshot()
        st.searchQueryLenBefore = searchQuery.length
        st.searchComposingBefore = searchComposing.toString()
        st.searchLiteralTailBefore = searchLiteralTail
        st.searchLiteralTailFromBackspaceBefore =
            searchLiteralTailFromBackspace
        st.searchCancelBefore = searchCancel.snapshot()
        st.translateQueryLenBefore = translateQuery.length
        st.translateComposingBefore = translateComposing.toString()
        st.translateLiteralTailBefore = translateLiteralTail
        st.translateLiteralTailFromBackspaceBefore =
            translateLiteralTailFromBackspace
        st.translateCancelBefore = translateCancel.snapshot()
        st.shiftBefore = shiftState
        st.adoptedWordBefore = ""
        st.committedChars = 0
    }

    /**
     * Hoàn tác ký tự đã commit lúc chạm xuống (chỉ gọi khi không có
     * phím chen vào và field không đổi). Khôi phục Shift ở MỌI
     * nhánh — bản cũ chỉ nhánh Telex khôi phục, ô tìm/mật khẩu mất
     * Shift ONCE (B7 audit v2.5).
     */
    private fun undoDownCommit() {
        val st = downUndoState
        when {
            st.mode == ImeMode.SEARCH -> {
                if (st.adoptedWordBefore.isNotEmpty() &&
                    searchQuery.length < st.searchQueryLenBefore
                ) {
                    // Phím đã nạp chữ cuối query vào composing:
                    // trả chữ gốc về query như trước khi chạm.
                    searchQuery.append(st.adoptedWordBefore)
                }
                if (searchQuery.length > st.searchQueryLenBefore) {
                    searchQuery.delete(
                        st.searchQueryLenBefore, searchQuery.length,
                    )
                }
                searchComposing.clear()
                searchComposing.append(st.searchComposingBefore)
                searchLiteralTail = st.searchLiteralTailBefore
                searchLiteralTailFromBackspace =
                    st.searchLiteralTailFromBackspaceBefore
                searchCancel.restore(st.searchCancelBefore)
                updateSearchQueryView()
            }
            st.mode == ImeMode.TRANSLATE -> {
                if (st.adoptedWordBefore.isNotEmpty() &&
                    translateQuery.length <
                    st.translateQueryLenBefore
                ) {
                    translateQuery.append(st.adoptedWordBefore)
                }
                // Panel dịch: phím chạm xuống đi vào ô dịch, hoàn
                // tác tại ô dịch — không xóa/commit vào app đích
                // sau panel (điểm nhỏ re-audit cuối v2.9).
                if (translateQuery.length > st.translateQueryLenBefore) {
                    translateQuery.delete(
                        st.translateQueryLenBefore, translateQuery.length,
                    )
                }
                translateComposing.clear()
                translateComposing.append(st.translateComposingBefore)
                translateLiteralTail = st.translateLiteralTailBefore
                translateLiteralTailFromBackspace =
                    st.translateLiteralTailFromBackspaceBefore
                translateCancel.restore(st.translateCancelBefore)
                invalidateTranslateResult()
                updateTranslateViews()
            }
            st.committedChars > 0 -> {
                // Dấu câu/ký tự/mật khẩu đã commit thẳng: xóa đúng số
                // ký tự đó, phần composing trước đó đã chốt thành chữ
                // thường và giữ nguyên.
                currentInputConnection?.let { undoIc ->
                    deleteBeforeCursorOrKeyEvents(
                        undoIc, st.committedChars,
                    )
                }
                clearAutoSpace()
            }
            else -> {
                // Chữ Telex trong buffer: khôi phục buffer như trước
                // khi chạm, rồi cập nhật vùng composing.
                composing.clear()
                composing.append(st.composingBefore)
                composingLiteralTail = st.composingLiteralTailBefore
                composingLiteralTailFromBackspace =
                    st.composingLiteralTailFromBackspaceBefore
                composingCancel.restore(st.composingCancelBefore)
                val ic = currentInputConnection
                if (ic != null) {
                    if (composing.isEmpty() &&
                        st.adoptedWordBefore.isNotEmpty()
                    ) {
                        // Phím đã nạp chữ đã chốt vào composing để
                        // thêm dấu: xóa vùng composing rồi trả chữ
                        // gốc, không xóa mất chữ của user.
                        deleteComposingFromEditor(ic)
                        commitTextOrKeyEvents(
                            ic, st.adoptedWordBefore,
                        )
                    } else {
                        // Rỗng: xóa vùng composing/chữ viết-lại;
                        // còn buffer: vẽ lại qua đường chung
                        // (kể cả editor từ chối composing).
                        updateComposing()
                    }
                }
            }
        }
        if (shiftState != st.shiftBefore) {
            shiftState = st.shiftBefore
            refreshKeyLabels()
        }
        st.valid = false
    }

    private fun cancelSessionSignature(): Int {
        var sig = composingCancel.entries.size
        for (entry in composingCancel.entries) {
            sig = sig * 31 + entry.key.code
            sig = sig * 31 + entry.index
            sig = sig * 31 + if (entry.proven) 1 else 0
            sig = sig * 31 + if (entry.commitDouble) 1 else 0
        }
        return sig
    }

    /** Chuỗi composing đã compose, cache theo buffer thô hiện tại. */
    private fun composedText(): String {
        // So sánh tại chỗ với snapshot cache, không toString buffer
        // 2 lần/phím như bản cũ (hot path audit v2.5).
        val cachedRaw = composedCacheRaw
        if (cachedRaw != null && cachedRaw.length == composing.length &&
            composedCacheLiteralTail == composingLiteralTail &&
            composedCacheFromBackspace ==
            composingLiteralTailFromBackspace &&
            composedCacheBoundary ==
            composingCancel.literalBoundary &&
            composedCachePrefixCommit ==
            composingCancel.literalPrefixCommit &&
            composedCacheSession == cancelSessionSignature()
        ) {
            var same = true
            for (i in cachedRaw.indices) {
                if (cachedRaw[i] != composing[i]) {
                    same = false
                    break
                }
            }
            if (same) return composedCacheValue
        }
        val raw = composing.toString()
        // Đuôi tràn trần collapse cặp hủy trong mảnh, đuôi
        // sau xóa giữ tiền tố literal nguyên văn.
        // Lưới an toàn IME: compose lỗi bất ngờ không
        // crash bàn phím, hiển thị nguyên văn buffer thô.
        val composed = try {
            TelexEngine.tokenDisplayForm(
                raw,
                tokenState(
                    composingLiteralTail,
                    composingLiteralTailFromBackspace,
                    composingCancel,
                ),
            )
        } catch (e: RuntimeException) {
            raw
        }
        composedCacheRaw = raw
        composedCacheValue = composed
        composedCacheLiteralTail = composingLiteralTail
        composedCacheFromBackspace =
            composingLiteralTailFromBackspace
        composedCacheBoundary = composingCancel.literalBoundary
        composedCachePrefixCommit =
            composingCancel.literalPrefixCommit
        composedCacheSession = cancelSessionSignature()
        return composed
    }

    private fun updateComposing() {
        // v7.0: moi duong cu goi updateComposing (hoan tac nhan
        // giu, nap lai chu) deu dong bo display qua tang xac
        // dinh. Buffer rong thi xoa display da gui.
        syncDisplayToEditor()
    }

    /**
     * Viết lại âm tiết trong editor không nhận composing: xóa
     * chữ âm tiết đã commit ở phím trước rồi commit chữ mới.
     * Phần chữ trước âm tiết (kể cả đuôi autocomplete phía sau
     * con trỏ) không bị đụng.
     */
    private fun tokenTailCap(): Int {
        var longest = maxOf(
            composing.length, composedText().length,
        )
        for (stage in pendingEchoStages) {
            longest = maxOf(
                longest, stage.composed.length,
                stage.raw.length,
            )
        }
        return longest * 3 + 16
    }

    private fun sanitizeCommittedText() {
        val journalPart = (journalBase ?: "") +
            commitJournal.toString()
        if (journalPart.isEmpty()) return
        if (composingCommittedText.length >
            journalPart.length &&
            composingCommittedText.startsWith(
                journalPart, ignoreCase = true,
            )
        ) {
            composingCommittedText =
                composingCommittedText.drop(
                    journalPart.length,
                )
        }
        val sepAt = composingCommittedText.lastIndexOfAny(
            charArrayOf(' ', '\n'),
        )
        if (sepAt > 0 && journalPart.endsWith(
                composingCommittedText.substring(
                    0, sepAt + 1,
                ),
                ignoreCase = true,
            )
        ) {
            composingCommittedText =
                composingCommittedText.substring(sepAt + 1)
        }
        val forms = pendingEchoStages.map {
            it.composed
        }.toSet() + pendingEchoStages.map {
            it.raw
        }.toSet() + setOf(composedText())
        for (i in 1 until composingCommittedText.length) {
            val head =
                composingCommittedText.substring(0, i)
            val tail =
                composingCommittedText.substring(i)
            if (journalPart.endsWith(
                    head, ignoreCase = true,
                ) && tail in forms
            ) {
                composingCommittedText = tail
                break
            }
        }
    }

    private fun rewriteComposingInEditor(
        ic: android.view.inputmethod.InputConnection,
        composed: String,
    ) {
        if (editGuardMismatch()) {
            verifyEditGuard()
            if (editGuardMismatch()) {
                composingCommittedText = composed
                return
            }
        }
        sanitizeCommittedText()
        clearPendingEcho()
        if (appendProbeLagCount >= 1) {
            // Lag ap dung/doc tre: xoa+commit theo duoi cu
            // xep hang sau lenh chua ap dung lam nhan doi
            // token ngan. Span/lenh da xep dung thu tu.
            guardRepairAtMs = System.currentTimeMillis()
            composingCommittedText = composed
            return
        }
        // v6.9: do duoi that theo anchor truoc khi xoa theo
        // stale doan. HONORED nghia la editor da dung
        // composed (judge bao DISCARDED oan do doc tre/echo
        // dao): khong xoa/commit lai gay nhan doi. REPAIR
        // thi stale la duoi do duoc, xoa dung phan do ke ca
        // khi stale cu ngan/dai hon thuc te (coo/ook/coook).
        val measured = measureEditorTail(ic, composed)
        if (measured.verdict ==
            EditorCompat.MeasuredVerdict.HONORED ||
            probeReadLagCount >= 3
        ) {
            composingCommittedText = composed
            return
        }
        if (measured.verdict ==
            EditorCompat.MeasuredVerdict.REPAIR
        ) {
            composingCommittedText = measured.actualTail
        }
        if (composingCommittedText.isNotEmpty()) {
            // Chỉ xóa khi chữ trước con trỏ đúng là âm tiết đã
            // commit; con trỏ đã nhảy chỗ khác mà echo chưa tới
            // thì không xóa nhầm chữ của user. Không đọc được
            // văn bản mà đang ở chế độ viết-lại (editor đã chứng
            // minh không nhận composing): xóa theo độ dài đã
            // nhớ qua đường kiểm chứng — ảnh chụp null nên
            // deleteSurroundingText trả false sẽ không DEL mù
            // (false-nhưng-đã-xóa mà DEL nữa là xóa thừa), chỉ
            // xóa bằng chính deleteSurroundingText. Đọc được
            // thì truyền ảnh chụp cho đường xóa khỏi đọc trùng.
            val stale = composingCommittedText
            val (before, window) = readSnapshot(
                ic,
                stale.length + EditorCompat.FALLBACK_CONTEXT_CHARS,
            )
            if (before == null ||
                before.endsWith(stale, ignoreCase = true)
            ) {
                if (before != null) {
                    recordOwnEcho(
                        maxOf(0, before.length - stale.length),
                    )
                }
                deleteBeforeCursorOrKeyEvents(
                    ic, stale.length,
                    knownBefore = before,
                    knownBeforeProvided = true,
                )
                // v6.0 hau kiem xoa: editor controlled co the
                // tra true nhung nuot deleteSurroundingText
                // lang le, commit ngay la nhan doi "aá". Anh
                // chup khong doi la chua xoa: gui KEYCODE_DEL
                // dung so ky tu stale, hau kiem lai; van khong
                // xoa duoc thi dung commit de khong chong chu,
                // phim sau thu lai tu stale con nguyen.
                if (before != null &&
                    EditorCompat.deleteAppliedVerdict(
                        before, stale,
                        readTextBeforeCursor(ic, window), window,
                    ) == EditorCompat.AppliedVerdict.SWALLOWED
                ) {
                    repeat(if (appendProbeLagCount >= 1 || probeReadLagCount >= 1) 0 else stale.length) {
                        safeSendDownUpKeyEvents(
                            android.view.KeyEvent.KEYCODE_DEL,
                        )
                    }
                    if (EditorCompat.deleteAppliedVerdict(
                            before, stale,
                            readTextBeforeCursor(ic, window),
                            window,
                        ) == EditorCompat.AppliedVerdict.SWALLOWED
                    ) {
                        return
                    }
                }
            } else {
                // v6.9: doc duoc ma duoi editor khong phai
                // stale da nho va anchor khong do duoc duoi
                // that: DUNG commit chong len chu chua biet
                // (ban cu commit composed sau stale thua,
                // thua ky tu vinh vien). Giu stale, phim/echo
                // sau do lai va sua tiep; chu hien tai cham
                // mot phim con hon nhan doi khong go duoc.
                return
            }
        }
        // commitText trả false: đối chiếu ảnh chụp trước/sau
        // commit, chỉ gửi phím cứng khi chứng minh được chữ
        // chưa vào. False-nhưng-đã-áp-dụng gửi nữa là nhân đôi
        // âm tiết; không đọc được (null) cũng không gửi, vì
        // không phân biệt được đã/chưa áp dụng. composing-
        // CommittedText vẫn ghi chữ mới: lần viết-lại sau đọc
        // được mà chữ trước con trỏ không khớp thì không xóa
        // nhầm, đọc null thì xóa theo độ dài đã nhớ như trên.
        val (beforeCommit, commitWindow) = readSnapshot(
            ic,
            composed.length + EditorCompat.FALLBACK_CONTEXT_CHARS,
        )
        if (beforeCommit != null) {
            recordOwnEcho(beforeCommit.length + composed.length)
        }
        if (!ic.commitText(composed, 1)) {
            val verdict = EditorCompat.commitFallbackVerdict(
                composed, beforeCommit,
                readTextBeforeCursor(ic, commitWindow),
                ic.getTextAfterCursor(composed.length, 0)
                    ?.toString(),
            )
            if (verdict ==
                EditorCompat.FallbackVerdict.SEND_FALLBACK
            ) {
                sendTextAsKeyEvents(composed)
            }
        } else if (beforeCommit != null &&
            EditorCompat.commitAppliedVerdict(
                beforeCommit, composed,
                readTextBeforeCursor(ic, commitWindow),
                commitWindow,
            ) == EditorCompat.AppliedVerdict.SWALLOWED
        ) {
            // v6.0 hau kiem commit: tra true nhung nuot lang
            // le thi gui lai bang phim cung; van nuot thi
            // khong ghi composed la da hien trong editor.
            sendTextAsKeyEvents(composed)
            if (EditorCompat.commitAppliedVerdict(
                    beforeCommit, composed,
                    readTextBeforeCursor(ic, commitWindow),
                    commitWindow,
                ) == EditorCompat.AppliedVerdict.SWALLOWED
            ) {
                composingCommittedText = ""
                return
            }
        }
        composingCommittedText = composed
    }

    /**
     * Chốt âm tiết composing thành chữ thường. [learn] = chốt bằng
     * dấu câu/số/Enter/sticker/clipboard cũng học từ như bấm space
     * (audit v2.5: bản cũ chỉ học khi space/chạm gợi ý).
     */
    private fun commitComposing(learn: Boolean = false) {
        // v7.0: chot token thanh dang cuoi commitWord (office,
        // dessign -> design) bang delete+commit neu khac display,
        // roi quen token. Boi den tay thi bo token, khong chot
        // de len vung chon. Khong kiem chung editor, khong guard.
        clearPendingEscape()
        if (detEditor.hasManualSelection) {
            abandonToken()
            return
        }
        if (composing.isEmpty()) {
            composingCancel.clear()
            composingLiteralTail = false
            composingRegionStart = -1
            composingCommittedText = ""
            return
        }
        val wasLiteralTail = composingLiteralTail &&
            !(composingLiteralTailFromBackspace &&
                composingCancel.isEmpty &&
                !TelexEngine.isLiteralToken(
                    composing.toString(),
                ))
        val word = commitWord(
            composing, composingLiteralTail,
            composingLiteralTailFromBackspace, composingCancel,
        )
        executeDetOps(detEditor.finalizeTo(word))
        resetTokenModel()
        if (learn && !wasLiteralTail && word.length >= 2) {
            learnWord(word)
        }
    }

    /**
     * Chốt tiền tố tràn trần buffer: [prefix] ngắn hơn buffer
     * là split tại biên segment Việt ([TelexEngine.overflowSplit],
     * không phiên hủy dấu/đuôi literal nên dạng chốt là
     * tokenCommitForm thuần), commitText thay vùng composing
     * cũ bằng dạng chốt của tiền tố rồi appendTelexKey đặt
     * buffer thành đuôi segment sau compose tiếp. [prefix]
     * bằng cả buffer là đường cũ chốt toàn bộ + đuôi literal.
     * commitText trả false xử lý kiểm chứng như
     * [commitComposing]: đúng dạng chốt thì finish giữ chữ,
     * dạng cũ còn đó thì xóa kiểm chứng rồi gửi phím cứng,
     * null thì finish không gửi mù nhân đôi. Chế độ viết-lại
     * viết lại tiền tố rồi quên chữ đã hiện để đuôi viết-lại
     * không xóa mất tiền tố vừa chốt.
     */
    private fun commitComposingOverflowPrefix(prefix: String) {
        // v7.0: tien to tran tran chot thanh dang cuoi thay toan
        // bo display cu, duoi segment sau append tiep nhu token
        // moi qua syncDisplayToEditor o caller.
        if (prefix.length >= composing.length) {
            commitComposing()
            return
        }
        executeDetOps(
            detEditor.finalizeTo(
                TelexEngine.tokenCommitForm(prefix),
            ),
        )
        composing.clear()
        composingCancel.clear()
        composingLiteralTail = false
        composingRegionStart = -1
        composingCommittedText = ""
    }

    /**
     * Vùng chọn hiện tại có phải đuôi autocomplete thanh địa
     * chỉ trình duyệt bôi đen sau chữ đang compose không.
     * Đuôi đó không phải vùng chọn tay: DEL/vuốt/giữ xóa phải
     * xóa chữ composing phía trước (tiếng -> tiến, buffer còn
     * sống để gõ tiếp/gõ lại), không ăn đuôi gợi ý rồi giết
     * buffer như bản trước (tester v4.7). Nhận diện hình học
     * bằng [ComposingEchoGuard.isAutocompleteSuffixSelection]
     * khi đã biết điểm đầu vùng; chưa biết vùng/vùng chọn, hay
     * vùng chọn theo dõi đã cũ so với editor (echo trễ), thì
     * kiểm chứng trạng thái thật: đang có chữ được chọn và
     * văn bản ngay trước neo chọn đúng là chữ đang compose.
     * Bôi đen tay trong/trọn vùng composing neo chọn nằm trong
     * chữ nên văn bản trước neo không khớp trọn chữ composing,
     * vẫn xóa đúng vùng chọn; bôi đen tay từ trong vùng ra
     * ngoài/ở ngoài vùng đã chốt buffer ở onUpdateSelection
     * nên không vào đây với buffer sống.
     */
    private fun hasAutocompleteSuffixSelection(
        ic: android.view.inputmethod.InputConnection,
    ): Boolean {
        if (composing.isEmpty()) return false
        if (editorSelStart >= 0 && editorSelEnd <= editorSelStart) {
            return false
        }
        val composed = composedText()
        if (ComposingEchoGuard.isAutocompleteSuffixSelection(
                composed.length, composingRegionStart,
                editorSelStart, editorSelEnd,
            )
        ) {
            return true
        }
        val selected = safeSelectedText(ic)
        if (selected != null && selected.isEmpty()) return false
        if (selected == null &&
            !(editorSelStart >= 0 && editorSelEnd > editorSelStart)
        ) {
            return false
        }
        val before = safeTextBeforeCursor(ic, composed.length)
        if (before != composed) return false
        if (composingRegionStart < 0 &&
            editorSelStart >= composed.length
        ) {
            composingRegionStart = editorSelStart - composed.length
        }
        return true
    }

    /**
     * Độ dài vùng chọn tay hiện tại (UTF-16), null khi không có
     * vùng chọn tay. Đuôi autocomplete bôi đen sau chữ đang
     * compose không tính là vùng chọn tay (xem
     * [hasAutocompleteSuffixSelection]): mọi đường xóa
     * DEL/vuốt/giữ và snapshot cử chỉ Delete qua đây đều bỏ
     * qua đuôi gợi ý, xóa chữ composing phía trước và giữ
     * buffer. App báo vùng chọn rỗng qua onUpdateSelection thì
     * tin ngay, không IPC; chưa biết hoặc đang có vùng chọn
     * thì hỏi getSelectedText; app trả null (không hỗ trợ) thì
     * dùng vùng chọn đã theo dõi. App trả chuỗi rỗng là khẳng
     * định không có vùng chọn, không dùng số theo dõi cũ kẻo
     * xóa nhầm.
     */
    private fun selectedTextLength(
        ic: android.view.inputmethod.InputConnection,
    ): Int? {
        // v7.0: chi vung chon tay biet tu echo hinh hoc, khong
        // doc chu duoc chon de doan. Duoi autocomplete khong
        // tinh la vung chon tay.
        return if (detEditor.hasManualSelection) {
            detEditor.selectionEnd - detEditor.selectionStart
        } else {
            null
        }
    }

    /**
     * Xóa đúng vùng chọn (bôi đen) nếu có, trả số UTF-16 đã xóa,
     * null khi không có vùng chọn. Đang composing dở mà user bôi
     * đen (một phần/toàn bộ vùng composing hoặc ngoài vùng) thì
     * chốt giữ chữ trước để commitText("") xóa vùng chọn, không
     * thay nhầm vùng composing; buffer composing bỏ hẳn vì phần
     * chữ còn lại đã thành chữ thường, gõ tiếp là token mới tại
     * điểm xóa. Editor chỉ-nhận-phím (TYPE_NULL) gửi
     * KEYCODE_DEL thẳng như bàn phím cứng, commitText ở đó
     * bị bỏ qua lặng lẽ. commitText("") trả false thì đối
     * chiếu vùng chọn + văn bản quanh con trỏ trước/sau
     * ([EditorCompat.selectionDeleteFallbackVerdict]): chỉ
     * gửi KEYCODE_DEL khi chứng minh được vùng chọn còn
     * nguyên; false-nhưng-đã-xóa mà DEL nữa là xóa thừa ký
     * tự trước con trỏ, không đọc được thì không DEL mù.
     */
    private fun deleteSelectedText(
        ic: android.view.inputmethod.InputConnection,
    ): Int? {
        if (!detEditor.hasManualSelection) return null
        val count =
            detEditor.selectionEnd - detEditor.selectionStart
        resetTokenModel()
        executeDetOps(detEditor.deleteSelection())
        return count
    }

    /**
     * Xóa 1 ký tự hiển thị phía trước con trỏ. Trả về số đơn vị
     * UTF-16 đã xóa thật (để đếm trong cử chỉ giữ/vuốt Delete).
     * Có vùng chọn tay bôi đen thì xóa đúng vùng chọn đó trước
     * mọi nhánh khác (kể cả đang composing dở), như
     * Gboard/Laban; đuôi autocomplete bôi đen sau chữ composing
     * không phải vùng chọn tay nên xóa chữ composing phía
     * trước, buffer còn sống (tiếng -> tiến).
     */
    private fun onBackspace(): Int =
        runKeyAction(0) { onBackspaceNow() }

    private fun onBackspaceNow(): Int {
        lastBackspaceAtMs = System.currentTimeMillis()
        clearAutoSpace()
        if (!flushingPendingDelete) flushPendingSpace(inline = true)
        if (imeMode == ImeMode.TRANSLATE) {
            return onTranslateBackspace()
        }
        if (imeMode == ImeMode.SETTINGS) return 0
        if (imeMode == ImeMode.SEARCH) {
            if (searchComposing.isNotEmpty()) {
                val beforeLen = searchComposedText().length
                val result = backspaceTelexBuffer(
                    searchComposing, searchLiteralTail,
                    searchLiteralTailFromBackspace, searchCancel,
                )
                val next = result.next
                searchLiteralTail = result.literalTail
                searchLiteralTailFromBackspace =
                    result.literalTailFromBackspace
                searchComposing.clear()
                searchComposing.append(next)
                updateSearchQueryView()
                val count = maxOf(
                    0,
                    beforeLen - if (next.isEmpty()) 0 else
                        searchComposedText().length,
                )
                noteGestureDeleted(count)
                return count
            }
            if (searchQuery.isEmpty()) return 0
            val count =
                graphemeLengthBefore(searchQuery.toString())
            searchQuery.delete(
                searchQuery.length - count, searchQuery.length,
            )
            updateSearchQueryView()
            noteGestureDeleted(count)
            return count
        }
        val ic = currentInputConnection ?: return 0
        // Boi den tay (hoac duoi autocomplete khi khong token):
        // xoa dung vung chon.
        if (detEditor.hasManualSelection ||
            (detEditor.autocompleteTail && composing.isEmpty())
        ) {
            val count =
                detEditor.selectionEnd - detEditor.selectionStart
            resetTokenModel()
            executeDetOps(detEditor.deleteSelection())
            noteGestureDeleted(count)
            maybeAutoCapitalize()
            refreshSuggestions()
            return count
        }
        val count: Int
        if (composing.isNotEmpty()) {
            // Xoa 1 ky tu hien thi: raw rut ngan theo
            // backspaceTelexBuffer roi dong bo display moi.
            val beforeText = composedText()
            val beforeLen = beforeText.length
            val pendKey = if (beforeText.isNotEmpty() &&
                !pendingEscapeJustBackspaced &&
                composingCancel.entries.any {
                    it.index == beforeText.length - 1 &&
                        !it.proven &&
                        it.key ==
                        beforeText.last().lowercaseChar()
                }
            ) {
                beforeText.last().lowercaseChar()
            } else {
                '\u0000'
            }
            val pendBuffer = composing.toString()
            val pendLiteral = composingLiteralTail
            val pendFromBs = composingLiteralTailFromBackspace
            val pendSession = composingCancel.snapshot()
            pendingEscapeJustBackspaced = true
            val result = backspaceTelexBuffer(
                composing, composingLiteralTail,
                composingLiteralTailFromBackspace, composingCancel,
            )
            val next = result.next
            composingLiteralTail = result.literalTail
            composingLiteralTailFromBackspace =
                result.literalTailFromBackspace
            composing.clear()
            composing.append(next)
            syncDisplayToEditor()
            val afterLen = if (next.isEmpty()) 0
                else composedText().length
            if (pendKey != '\u0000' &&
                composedText() == beforeText.dropLast(1)
            ) {
                pendingEscapeKey = pendKey
                pendingEscapeDisplay = beforeText
                pendingEscapeBuffer = pendBuffer
                pendingEscapeLiteralTail = pendLiteral
                pendingEscapeFromBackspace = pendFromBs
                pendingEscapeSession = pendSession
            } else {
                clearPendingEscape()
            }
            count = maxOf(0, beforeLen - afterLen)
        } else {
            // Token rong: xoa 1 grapheme truoc con tro, khong
            // hoi token cu. Doc 64 ky tu chi de tinh grapheme
            // (emoji/ZWJ/co), khong quyet dinh sua chu.
            val before =
                safeTextBeforeCursor(ic, 64)
            count = when {
                before == null -> 1
                before.isEmpty() -> 0
                else -> graphemeLengthBefore(before)
            }
            if (count > 0) {
                executeDetOps(
                    detEditor.deleteBefore(
                        count,
                        deletedDisplayLength = if (before != null) {
                            graphemeLengthBefore(
                                detEditor.nfc(before),
                            )
                        } else {
                            count
                        },
                    ),
                )
            }
        }
        noteGestureDeleted(count)
        if (composing.isEmpty()) maybeAutoCapitalize()
        refreshSuggestions()
        return count
    }

    /**
     * Độ dài UTF-16 của grapheme cluster cuối chuỗi (cơ bản): surrogate
     * pair, chuỗi ZWJ, cặp regional indicator (cờ), dấu tổ hợp /
     * variation selector / skin-tone modifier đi kèm ký tự gốc.
     */
    private fun graphemeLengthBefore(text: String): Int {
        if (text.isEmpty()) return 0
        // Danh sách code point + vị trí UTF-16 của từng cái.
        val cps = mutableListOf<Int>()
        val starts = mutableListOf<Int>()
        var i = 0
        while (i < text.length) {
            val cp = Character.codePointAt(text, i)
            cps.add(cp)
            starts.add(i)
            i += Character.charCount(cp)
        }
        fun isRegionalIndicator(cp: Int) = cp in 0x1F1E6..0x1F1FF
        fun isExtend(cp: Int): Boolean {
            val type = Character.getType(cp)
            return type == Character.NON_SPACING_MARK.toInt() ||
                type == Character.ENCLOSING_MARK.toInt() ||
                cp in 0xFE00..0xFE0F || cp in 0xE0100..0xE01EF ||
                cp in 0x1F3FB..0x1F3FF || cp == 0x200D
        }
        var idx = cps.size - 1
        if (isRegionalIndicator(cps[idx]) && idx >= 1 &&
            isRegionalIndicator(cps[idx - 1])
        ) {
            idx -= 1 // cờ = đúng 1 cặp RI
        } else {
            while (true) {
                while (idx > 0 && isExtend(cps[idx])) idx--
                // Chuỗi ZWJ: ký tự trước ZWJ thuộc cùng cluster.
                if (idx >= 2 && cps[idx - 1] == 0x200D) {
                    idx -= 2
                    continue
                }
                break
            }
        }
        return text.length - starts[idx]
    }

    // --- Giữ nút xóa: xóa liên tục như Gboard ---
    // Vuốt trái Delete xóa đúng 1 từ, không xóa thừa: lần xóa đầu tiên
    // được TRÌ HOÃN 100ms. Vuốt thật thì ngón tay dời >12dp trong khoảng
    // đó -> hủy lần xóa đầu + dừng repeat, tới 60dp mới deleteWord()
    // đúng 1 lần. Chạm nhanh thả trước 100ms thì ACTION_UP xóa 1 ký tự.
    // Rollover (B1 v2.6-fix): phím khác xuống trong 100ms chờ thì
    // flushPendingDelete() xóa ngay trước phím đó + tiêu thụ cử chỉ
    // (vuốt/giữ tiếp của lần giữ này không xóa nữa, thả bấm lại).
    // Giữ yên: xóa đầu ở 100ms, repeat tăng tốc từ 350ms như cũ. Nếu
    // ngón tay đứng yên >100ms (đã xóa 1 ký tự) rồi mới vuốt,
    // onDeleteSwipe() chỉ xóa phần còn lại của từ đó.
    // Hai guard chống lố khi vuốt sau khi đã xóa một phần:
    // (1) delInitialWasWholeWord: lần xóa đầu đã trọn từ 1 ký tự.
    // (2) Đếm ký tự đã xóa trong cử chỉ so với độ dài từ/âm tiết lúc
    //     ACTION_DOWN (delUnitCharsAtDown): repeat ăn hết từ ngắn rồi
    //     mới vuốt thì vuốt không xóa thêm sang từ trước.
    // Ngón trôi >12dp rồi đứng yên 500ms = giữ (không phải vuốt):
    // repeat resume với chu kỳ mới (xóa đầu +100ms, repeat +350ms),
    // không bùng xóa dồn. Trôi thêm >12dp nữa mới pause lại.
    private var backspaceRepeatCount = 0
    private var delFirstDeleteFired = false
    private var delInitialWasWholeWord = false
    private var delGestureActive = false
    private var delUnitCharsAtDown = 0
    private var delCharsDeletedInGesture = 0
    private var delDownRawX = 0f
    private var delStationaryRawX = 0f
    private var delResumeAnchorRawX = 0f
    private var delSwiped = false
    private var delDriftPaused = false
    private var delRepeatResumed = false

    private val backspaceFirstDeleteRunnable = Runnable {
        delFirstDeleteFired = true
        onBackspace()
    }

    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            backspaceRepeatCount++
            if (backspaceRepeatCount >= WORD_DELETE_AFTER) {
                // Timer ngoai hang doi: xep FIFO nhu phim DEL.
                runKeyAction(Unit) { deleteWord() }
            } else {
                onBackspace()
            }
            // Nhip xoa: pha ky tu 90->40ms, pha tu san
            // 160ms/tu (v6.2, cu 30ms/tu lo tay xoa hang
            // chuc tu), xem EditorCompat.deleteRepeatDelayMs.
            val delay = EditorCompat.deleteRepeatDelayMs(
                backspaceRepeatCount, WORD_DELETE_AFTER,
            )
            mainHandler.postDelayed(this, delay)
        }
    }

    /** Ngón trôi rồi đứng yên đủ lâu: coi là giữ, chạy lại chu kỳ xóa. */
    private val delResumeRunnable = Runnable {
        if (delGestureActive && delDriftPaused && !delSwiped &&
            !delFlushedByRollover
        ) {
            delDriftPaused = false
            delRepeatResumed = true
            delResumeAnchorRawX = delStationaryRawX
            mainHandler.postDelayed(backspaceFirstDeleteRunnable, 100L)
            mainHandler.postDelayed(backspaceRepeatRunnable, 350L)
        }
    }

    private fun startBackspaceRepeat() {
        stopBackspaceRepeat()
        backspaceRepeatCount = 0
        delFirstDeleteFired = false
        delGestureActive = true
        delCharsDeletedInGesture = 0
        delRepeatResumed = false
        captureDeleteSnapshot()
        // Trì hoãn lần xóa đầu 100ms để nhận diện vuốt (xem trên).
        mainHandler.postDelayed(backspaceFirstDeleteRunnable, 100L)
        // Giữ quá 350ms mới bắt đầu lặp (chạm nhanh không bị xóa lố).
        mainHandler.postDelayed(backspaceRepeatRunnable, 350L)
    }

    private fun stopBackspaceRepeat() {
        mainHandler.removeCallbacks(backspaceFirstDeleteRunnable)
        mainHandler.removeCallbacks(backspaceRepeatRunnable)
        mainHandler.removeCallbacks(delResumeRunnable)
    }

    /** Kết thúc cử chỉ Delete (thả/hủy/đổi field/ẩn bàn phím). */
    private fun resetDeleteGesture() {
        delGestureActive = false
        delSwiped = false
        delDriftPaused = false
        delRepeatResumed = false
        delFlushedByRollover = false
        delOwnerPointerId = NO_POINTER
        delCharsDeletedInGesture = 0
        delUnitCharsAtDown = 0
    }

    /** Ghi nhận số ký tự một lần xóa trong cử chỉ đã xóa thật. */
    private fun noteGestureDeleted(count: Int) {
        if (delGestureActive && count > 0) {
            delCharsDeletedInGesture += count
        }
    }

    /**
     * Số ký tự UTF-16 deleteWord() sẽ xóa trên chuỗi [text] trước con
     * trỏ: bỏ qua khoảng trắng/tab cuối rồi xóa từ tới khoảng trắng/
     * tab/xuống dòng — KHÔNG lố qua xuống dòng sang dòng trước. Con
     * trỏ ngay sau xuống dòng thì chỉ xóa chính xuống dòng đó.
     */
    private fun wordDeleteCount(text: String): Int {
        if (text.isEmpty()) return 0
        if (text.endsWith("\r\n")) return 2
        val last = text[text.length - 1]
        if (last == '\n' || last == '\r') return 1
        var end = text.length
        while (end > 0 && (text[end - 1] == ' ' || text[end - 1] == '\t')) end--
        while (end > 0 && text[end - 1] !in " \t\n\r") end--
        return text.length - end
    }

    /**
     * Chụp trạng thái cử chỉ Delete lúc ACTION_DOWN trong MỘT lần
     * đọc (B1 v2.6-fix: bản cũ deleteUnitCharsAtDown() +
     * initialDeleteIsWholeWord() lồng nhau gọi getTextBeforeCursor
     * tới 3 IPC đồng bộ ngay lúc chạm DEL):
     * - [delUnitCharsAtDown]: độ dài từ/âm tiết đích của cử chỉ.
     * - [delInitialWasWholeWord]: lần xóa đầu có xóa trọn từ/âm
     *   tiết không (từ 1 grapheme, âm tiết 1 ký tự hiển thị,
     *   xuống dòng, hoặc không có gì để xóa) — nếu có mà sau đó
     *   vuốt thì không xóa thêm nữa.
     * Đang composing/ô tìm thì không IPC nào.
     */
    private fun captureDeleteSnapshot() {
        if (imeMode == ImeMode.SEARCH) {
            if (searchComposing.isNotEmpty()) {
                val len = searchComposedText().length
                delUnitCharsAtDown = len
                delInitialWasWholeWord = len == 1
            } else {
                val query = searchQuery.toString()
                delUnitCharsAtDown = wordDeleteCount(query)
                delInitialWasWholeWord = query.isEmpty() ||
                    delUnitCharsAtDown <= graphemeLengthBefore(query)
            }
            return
        }
        // Đang bôi đen tay: đơn vị xóa của cử chỉ là đúng vùng
        // chọn; lần xóa đầu xóa trọn vùng chọn nên vuốt sau đó
        // không xóa thêm từ trước (giữ lặp vẫn xóa tiếp từng ký
        // tự). Đuôi autocomplete bôi đen không vào đây
        // (selectedTextLength trả null) nên đơn vị cử chỉ là
        // âm tiết composing phía trước, vuốt/giữ không ăn đuôi.
        val icAtDown = currentInputConnection
        val selectedLen = icAtDown?.let { selectedTextLength(it) }
        if (selectedLen != null) {
            delUnitCharsAtDown = selectedLen
            delInitialWasWholeWord = true
            return
        }
        if (composing.isNotEmpty()) {
            val len = composedText().length
            delUnitCharsAtDown = len
            delInitialWasWholeWord = len == 1
            return
        }
        val before = currentInputConnection
            ?.let { safeTextBeforeCursor(it, 64) }
        if (before == null) {
            delUnitCharsAtDown = 0
            delInitialWasWholeWord = true
            return
        }
        val count = wordDeleteCount(before)
        // Từ chạm đầu cửa sổ 64 ký tự thì còn dài hơn cửa sổ: coi
        // như chưa xóa hết được, vuốt vẫn được xóa phần còn lại.
        delUnitCharsAtDown = if (count == before.length &&
            before.length == 64 && before[0] !in " \t\n\r"
        ) {
            Int.MAX_VALUE
        } else {
            count
        }
        delInitialWasWholeWord = before.isEmpty() ||
            (delUnitCharsAtDown != Int.MAX_VALUE &&
                count <= graphemeLengthBefore(before))
    }

    /** Vuốt Delete đủ 60dp: tổng xóa đúng 1 từ. */
    private fun onDeleteSwipe() {
        runKeyAction(Unit) { onDeleteSwipeNow() }
    }

    private fun onDeleteSwipeNow() {
        stopBackspaceRepeat()
        if (delFirstDeleteFired && delInitialWasWholeWord) {
            // Lần xóa đầu đã xóa trọn từ rồi — xóa thêm là lố sang từ trước.
            refreshSuggestions()
            return
        }
        if (delUnitCharsAtDown > 0 &&
            delCharsDeletedInGesture >= delUnitCharsAtDown
        ) {
            // Repeat/giữ đã ăn hết từ đích rồi mới vuốt: không lố nữa.
            refreshSuggestions()
            return
        }
        // Chưa xóa gì: deleteWord xóa cả từ. Đã xóa một phần:
        // deleteWord xóa phần còn lại của từ/âm tiết (dừng ở khoảng
        // trắng/xuống dòng), hoặc từ trước + khoảng trắng nếu phần đã
        // xóa là khoảng trắng cuối.
        deleteWord()
    }

    /**
     * Xóa cả từ phía trước con trỏ (khi giữ nút xóa lâu, như Gboard).
     * Trả về số đơn vị UTF-16 đã xóa thật.
     */
    private fun deleteWord(): Int {
        if (imeMode == ImeMode.TRANSLATE) {
            commitTranslateComposing()
            val q = translateQuery.toString().trimEnd()
            val cut = q.lastIndexOf(' ')
            val removed = translateQuery.length -
                if (cut < 0) 0 else cut + 1
            translateQuery.setLength(if (cut < 0) 0 else cut + 1)
            updateTranslateViews()
            scheduleAutoTranslate()
            return removed
        }
        if (imeMode == ImeMode.SETTINGS) return 0
        clearAutoSpace()
        if (!flushingPendingDelete) flushPendingSpace(inline = true)
        if (imeMode == ImeMode.SEARCH) {
            if (searchComposing.isNotEmpty()) {
                val count = searchComposedText().length
                searchComposing.clear()
                searchCancel.clear()
                if (searchLiteralTailFromBackspace) {
                    searchLiteralTail = false
                }
                updateSearchQueryView()
                noteGestureDeleted(count)
                return count
            }
            val count = wordDeleteCount(searchQuery.toString())
            if (count == 0) return 0
            searchQuery.delete(
                searchQuery.length - count, searchQuery.length,
            )
            searchLiteralTail = false
            updateSearchQueryView()
            noteGestureDeleted(count)
            return count
        }
        val ic = currentInputConnection ?: return 0
        if (detEditor.hasManualSelection ||
            (detEditor.autocompleteTail && composing.isEmpty())
        ) {
            // Boi den tay, hoac duoi autocomplete khi token da
            // chot: xoa dung vung chon nhu Backspace, khong xoa
            // tu truoc duoi o duong thuong roi de duoi lai trong
            // khi fallback DEL an ca duoi lan tu.
            val count =
                detEditor.selectionEnd - detEditor.selectionStart
            resetTokenModel()
            executeDetOps(detEditor.deleteSelection())
            noteGestureDeleted(count)
            refreshSuggestions()
            return count
        }
        if (composing.isNotEmpty()) {
            val count = composedText().length
            deleteComposingFromEditor(ic)
            if (composingLiteralTailFromBackspace) {
                composingLiteralTail = false
            }
            noteGestureDeleted(count)
            refreshSuggestions()
            return count
        }
        val before = safeTextBeforeCursor(ic, 64)
        if (before == null) {
            // Editor khong cho doc (chi nhan phim cung):
            // Ctrl+DEL xoa tu nhu ban phim cung.
            val now = android.os.SystemClock.uptimeMillis()
            val meta = android.view.KeyEvent.META_CTRL_ON or
                android.view.KeyEvent.META_CTRL_LEFT_ON
            safeSendKeyEvent(ic, 
                android.view.KeyEvent(
                    now, now, android.view.KeyEvent.ACTION_DOWN,
                    android.view.KeyEvent.KEYCODE_DEL, 0, meta,
                ),
            )
            safeSendKeyEvent(ic, 
                android.view.KeyEvent(
                    now, now, android.view.KeyEvent.ACTION_UP,
                    android.view.KeyEvent.KEYCODE_DEL, 0, meta,
                ),
            )
            detEditor.noteCursorMoved()
            composingLiteralTail = false
            noteGestureDeleted(1)
            refreshSuggestions()
            return 1
        }
        val count = wordDeleteCount(before)
        if (count > 0) {
            executeDetOps(
                detEditor.deleteBefore(
                    count,
                    deletedDisplayLength = detEditor.nfc(
                        before.takeLast(count),
                    ).length,
                ),
            )
        }
        composingLiteralTail = false
        noteGestureDeleted(count)
        refreshSuggestions()
        return count
    }

    private fun onSpace() {
        runKeyAction(Unit) { onSpaceNow() }
    }

    private fun onSpaceNow() {
        if (imeMode == ImeMode.TRANSLATE) {
            clearAutoSpace()
            commitTranslateComposing()
            translateQuery.append(' ')
            updateTranslateViews()
            scheduleAutoTranslate()
            return
        }
        if (imeMode == ImeMode.SETTINGS) return
        if (imeMode == ImeMode.SEARCH) {
            clearAutoSpace()
            commitSearchComposing()
            searchQuery.append(' ')
            updateSearchQueryView()
            return
        }
        currentInputConnection ?: return
        if (detEditor.hasManualSelection) {
            abandonToken()
            executeDetOps(detEditor.commitBoundary(" "))
            lastSpaceMs = System.currentTimeMillis()
            maybeAutoCapitalize()
            refreshSuggestions()
            return
        }
        // Space ngay sau khoang trang tu dong: nuot, chi khi
        // duoi van ban ta commit that su ket thuc dau cau+space.
        if (autoSpacePending && composing.isEmpty()) {
            clearAutoSpace()
            val tail = detEditor.committedTail
            if (tail != null &&
                PunctuationSpacing.endsWithPunctuationSpace(tail)
            ) {
                lastSpaceMs = 0L
                maybeAutoCapitalize()
                refreshSuggestions()
                return
            }
        }
        val now = System.currentTimeMillis()
        val wordEmpty = composing.isEmpty()
        commitComposing(learn = true)
        val tail = detEditor.committedTail
        if (wordEmpty && now - lastSpaceMs < 700 &&
            settings.doubleSpacePeriod && !isStructuredField() &&
            tail != null && tail.length >= 2 &&
            tail.endsWith(" ") &&
            tail[tail.length - 2].isLetterOrDigit()
        ) {
            // Double-space ra dau cham: "tu  " -> "tu. ".
            executeDetOps(detEditor.deleteBefore(1))
            executeDetOps(detEditor.commitBoundary(". "))
            lastSpaceMs = 0L
            markAutoSpace()
        } else {
            executeDetOps(detEditor.commitBoundary(" "))
            lastSpaceMs = now
        }
        maybeAutoCapitalize()
        refreshSuggestions()
    }

    private fun onEnter() {
        // Enter nam trong hang doi FIFO (onKey), moi phim truoc
        // da xu ly xong khi toi luot Enter.
        clearAutoSpace()
        if (imeMode == ImeMode.TRANSLATE) {
            runTranslate(auto = false)
            return
        }
        if (imeMode == ImeMode.SETTINGS) return
        if (imeMode == ImeMode.SEARCH) {
            runKlipySearch()
            return
        }
        val ic = currentInputConnection ?: return
        // Chot display chi khi dang cuoi khac display dang hien
        // (commitComposing -> finalizeTo -> syncTo no-op khi
        // bang nhau): khong rewrite thua ngay truoc action lam
        // editor controlled echo/onChange tre hoi chu cuoi.
        if (detEditor.hasManualSelection) {
            abandonToken()
        } else {
            commitComposing(learn = true)
        }
        val info = currentInputEditorInfo
        val decision = if (info == null)
            EnterAction.Decision(EnterAction.Kind.KEY_ENTER, 0, "⏎")
        else
            EnterAction.resolve(
                info.imeOptions, info.inputType,
                info.actionId, info.actionLabel,
            )
        when (decision.kind) {
            EnterAction.Kind.ACTION -> {
                // Quen token + ghi ky vong clear TRUOC action:
                // app gui+xoa sach, echo/onChange tre sau clear
                // khong con token de hoi chu. performEditorAction
                // tra false/throw KHONG fallback phim Enter mu
                // (false/throw-sau-khi-da-gui se gui trung/hoi
                // chu). Vong 5: huy pending hau kiem TRUOC
                // action (v7.13 commitComposing o tren retry
                // pending ke ca finalize no-op, repair hop le
                // truoc khi gui; pending con lai sau do ma
                // giu qua clear se commit lai chu cu o phim
                // sau: ca thay vi a).
                settlePendingBeforeSend()
                cancelPendingVerifies()
                detEditor.noteEnterKey()
                try {
                    ic.performEditorAction(decision.actionId)
                } catch (e: Exception) {
                    Log.w(
                        "MeowlishKeyboard",
                        "performEditorAction threw, no fallback",
                        e,
                    )
                }
            }
            EnterAction.Kind.NEWLINE -> {
                // executeDetOps retry pending truoc boundary
                // (repair hop le khi chua diverged); app dung
                // newline lam gui+xoa thi echo clear that bat
                // selectionClearDiverged huy pending con lai.
                executeDetOps(detEditor.commitBoundary("\n"))
                // App co the dung newline lam gui+xoa sach:
                // token da chot/quet, danh dau possible clear de
                // finish/restart khong ghi lai va clear ke tiep
                // duoc coi la gui tin.
                detEditor.notePossibleExternalClear()
            }
            EnterAction.Kind.KEY_ENTER -> {
                // Nhu ACTION: settle proof truoc, huy
                // pending mo ho truoc phim Enter.
                settlePendingBeforeSend()
                cancelPendingVerifies()
                detEditor.noteEnterKey()
                safeSendDownUpKeyEvents(
                    android.view.KeyEvent.KEYCODE_ENTER,
                )
            }
        }
        maybeAutoCapitalize()
        refreshSuggestions()
    }

    /** Đổi nhãn phím Enter theo action của ô đang nhập. */
    private fun updateEnterLabels(info: EditorInfo?) {
        val label = if (info == null) "⏎" else
            EnterAction.resolve(
                info.imeOptions, info.inputType,
                info.actionId, info.actionLabel,
            ).label
        if (::keyboardContainer.isInitialized) {
            keyboardContainer.setEnterLabel(label)
        }
    }

    /** Tự viết hoa đầu câu như Gboard; không áp dụng cho mật khẩu/số. */
    private fun maybeAutoCapitalize() {
        if (imeMode != ImeMode.TEXT || shiftState == ShiftState.LOCKED) return
        if (!settings.autoCapitalize) return
        if (isStructuredField()) return
        val info = currentInputEditorInfo ?: return
        val type = info.inputType
        if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return
        val variation = type and InputType.TYPE_MASK_VARIATION
        if (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_URI
        ) return
        if (type and InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS != 0) {
            shiftState = ShiftState.LOCKED
            refreshKeyLabels()
            return
        }
        // Chỉ hoa đầu câu khi ô khai CAP_SENTENCES (ô username/tên
        // người không khai thì không tự hoa); CAP_WORDS hoa đầu mỗi
        // từ. Ô không khai cờ nào hoặc Shift đã bật sẵn thì thoát
        // trước khi đọc văn bản qua IPC; không biên dịch Regex mỗi
        // lần gọi như bản cũ.
        val capSentences = type and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES != 0
        val capWords = type and InputType.TYPE_TEXT_FLAG_CAP_WORDS != 0
        if (!capSentences && !capWords) return
        // Shift user tự bấm (ONCE không phải auto-cap) thì không đụng.
        if (shiftState == ShiftState.ONCE && !autoCapShift) return
        val ic = currentInputConnection ?: return
        val before = safeTextBeforeCursor(ic, 8) ?: ""
        val trimmed = before.trimEnd()
        val sentenceStart = capSentences &&
            (before.isEmpty() || before.endsWith("\n") ||
                (before.length > trimmed.length &&
                    trimmed.isNotEmpty() &&
                    trimmed[trimmed.length - 1] in ".!?"))
        val wordStart = capWords &&
            (before.isEmpty() || before.endsWith(" "))
        if (sentenceStart || wordStart) {
            if (shiftState == ShiftState.OFF) {
                shiftState = ShiftState.ONCE
                autoCapShift = true
                refreshKeyLabels()
            }
        } else if (shiftState == ShiftState.ONCE && autoCapShift) {
            // Con trỏ nhảy/xóa/dán khỏi đầu câu: tắt Shift auto-cap,
            // không hoa chữ giữa câu (audit v2.5).
            shiftState = ShiftState.OFF
            autoCapShift = false
            refreshKeyLabels()
        }
    }

    /** Di chuyển con trỏ 1 ký tự (vuốt spacebar). */
    private fun moveCursor(direction: Int) {
        // Vuot spacebar la entry ngoai duong phim: vao FIFO
        // de khong nhay truoc phim da xep hang (B1).
        runKeyAction(Unit) { moveCursorNow(direction) }
    }

    private fun moveCursorNow(direction: Int) {
        flushPendingDelete(inline = true)
        clearAutoSpace()
        if (imeMode != ImeMode.TEXT) return
        commitComposing()
        // Nhay con tro la diverged: pending repair op cu tai
        // vi tri moi se sua nham cho, huy truoc khi di chuyen.
        cancelPendingVerifies()
        val keyCode = if (direction < 0)
            android.view.KeyEvent.KEYCODE_DPAD_LEFT
        else
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT
        safeSendDownUpKeyEvents(keyCode)
        detEditor.noteCursorMoved()
    }

    /** Ký tự phụ khi nhấn giữ phím (hàng trên ra số như Gboard). */
    private fun longPressAlternates(key: String): List<String> = when (key) {
        "q" -> listOf("1"); "w" -> listOf("2"); "e" -> listOf("3")
        "r" -> listOf("4"); "t" -> listOf("5"); "y" -> listOf("6")
        "u" -> listOf("7"); "i" -> listOf("8"); "o" -> listOf("9")
        "p" -> listOf("0")
        "a" -> listOf("@"); "s" -> listOf("#"); "d" -> listOf("$")
        "f" -> listOf("%"); "g" -> listOf("&"); "h" -> listOf("*")
        "j" -> listOf("-"); "k" -> listOf("+"); "l" -> listOf("=")
        "z" -> listOf("!"); "x" -> listOf("\""); "c" -> listOf("'")
        "v" -> listOf(":"); "b" -> listOf(";"); "n" -> listOf("/")
        "m" -> listOf("?"); "." -> listOf(",", "!", "?", ":", ";", "@", "…")
        "," -> listOf(";", ":")
        // Trang ký tự: nhấn giữ ra ASCII còn thiếu []{}<>\|=~^`_
        "-" -> listOf("_"); "(" -> listOf("[", "{", "<")
        ")" -> listOf("]", "}", ">"); "/" -> listOf("\\", "|")
        "+" -> listOf("="); "'" -> listOf("`"); "\"" -> listOf("~")
        "*" -> listOf("^"); "!" -> listOf("¡"); "?" -> listOf("¿")
        else -> emptyList()
    }

    /**
     * Popup chọn ký tự phụ phía trên phím vừa nhấn giữ.
     *
     * Ô mặc định (phần tử đầu, vd long-press "." -> ",") phải nằm
     * DƯỚI NGÓN khi đứng yên, kể cả phím mép phải: row được đặt sao
     * cho tâm ô mặc định trùng tâm phím rồi kẹp vào màn hình; nếu kẹp
     * làm ô mặc định lệch khỏi ngón (phím "."/"(") thì XOAY thứ tự ô
     * (giữ thứ tự vòng quanh ô mặc định) để ô mặc định rơi đúng ô
     * dưới ngón. Popup rộng hơn màn hình ("." 7 ô) thì thu bước ô
     * cho vừa màn, không để ô cuối tràn ra ngoài.
     */
    private fun showAlternatesPopup(anchor: android.graphics.Rect, alternates: List<String>) {
        longPressPopup?.dismiss()
        val n = alternates.size
        val screenW = resources.displayMetrics.widthPixels
        // Bước ô: chuẩn 56dp (ô 52 + margin 2+2), thu lại nếu row
        // (n ô + padding 4+4) rộng hơn màn hình.
        val cellPx = minOf(dp(56), (screenW - dp(8)) / maxOf(1, n))
            .coerceAtLeast(dp(28))
        alternateCellPx = cellPx.toFloat()
        val rowW = cellPx * n + dp(8)
        val anchorCenterX = anchor.left + anchor.width() / 2f
        // Vị trí row mong muốn: tâm ô mặc định trùng tâm phím, kẹp
        // trong màn hình. Đây cũng là mốc content dự đoán đúng để
        // pick trước khi row.post{} chạy không bị lệch ở mép.
        val desiredStart = (anchorCenterX - dp(4) - cellPx / 2f).toInt()
        val clampedStart = desiredStart.coerceIn(0, maxOf(0, screenW - rowW))
        alternatePopupContentX = clampedStart.toFloat()
        // Ô hình học dưới ngón khi đứng yên -> xoay để ô mặc định ở đó.
        val defaultIdx = kotlin.math.floor(
            (anchorCenterX - (clampedStart + dp(4))) / cellPx.toFloat(),
        ).toInt().coerceIn(0, maxOf(0, n - 1))
        val placed = List(n) { i ->
            alternates[(i - defaultIdx).mod(n)]
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg(settings.palette.keyBg, settings.palette.keyStroke)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        alternateRow = row
        val popup = PopupWindow(
            row, ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT, false,
        )
        alternateButtons.clear()
        lastAlternateIndex = -1
        for (alt in placed) {
            val altBtn = Button(this).apply {
                text = alt
                textSize = settings.keyFontSize.keySp
                backgroundTintList = null
                background = keyBackground(KeyKind.NORMAL)
                setTextColor(settings.palette.keyText)
                layoutParams = LinearLayout.LayoutParams(
                    cellPx - dp(4), dp(52),
                ).apply {
                    setMargins(dp(2), dp(2), dp(2), dp(2))
                }
                setOnClickListener {
                    popup.dismiss()
                    pickAlternateText(
                        alt, alternateDownSeq, alternateDownGeneration,
                    )
                }
            }
            alternateButtons.add(altBtn)
            row.addView(altBtn)
        }
        longPressPopup = popup
        // Neo popup vào canvas: tọa độ popup tính từ đáy canvas,
        // đích là ngay trên phím vừa nhấn giữ (anchor trên màn hình).
        val canvasLoc = IntArray(2)
        keyboardContainer.getLocationOnScreen(canvasLoc)
        popup.showAsDropDown(
            keyboardContainer, clampedStart - canvasLoc[0],
            (anchor.top - dp(64)) -
                (canvasLoc[1] + keyboardContainer.height),
            Gravity.START,
        )
        highlightAlternate(anchorCenterX)
        row.post {
            val rowLoc = IntArray(2)
            row.getLocationOnScreen(rowLoc)
            alternatePopupContentX = rowLoc[0].toFloat()
            // Tô lại theo vị trí ngón tay mới nhất (user có thể đã trượt).
            highlightAlternate(alternateLastRawX)
        }
    }

    private var lastAlternateIndex = -1
    // Seq/generation của lần nhấn giữ đang mở popup: chạm thẳng vào
    // ô popup (ngón thứ hai/accessibility) cũng qua pickAlternateText
    // để hoàn tác/chen ngón/đổi field xử lý như thả ngón.
    private var alternateDownSeq = -1
    private var alternateDownGeneration = -1
    private var alternateNormalBg: StateListDrawable? = null
    private var alternateAccentBg: GradientDrawable? = null
    private var alternateBgTheme: KeyboardSettings.ThemeId? = null

    /** Tô sáng ký tự phụ dưới ngón tay khi trượt chọn. */
    private fun highlightAlternate(rawX: Float) {
        alternateLastRawX = rawX
        if (alternateButtons.isEmpty()) return
        val idx = alternateIndex(rawX)
        // Mỗi MOVE chỉ đổi 2 ô (ô cũ tắt, ô mới sáng) với drawable
        // cache theo theme; bản cũ tạo drawable mới cho mọi ô ở
        // mỗi sự kiện MOVE.
        if (idx == lastAlternateIndex &&
            alternateBgTheme == settings.theme
        ) {
            return
        }
        if (alternateBgTheme != settings.theme) {
            alternateBgTheme = settings.theme
            alternateNormalBg = null
            alternateAccentBg = null
            lastAlternateIndex = -1
        }
        val pal = settings.palette
        val normalBg = alternateNormalBg
            ?: keyBackground(KeyKind.NORMAL).also { alternateNormalBg = it }
        val accentBg = alternateAccentBg
            ?: roundedBg(pal.accent).also { alternateAccentBg = it }
        for ((i, btn) in alternateButtons.withIndex()) {
            if (i != idx && i != lastAlternateIndex &&
                lastAlternateIndex != -1
            ) {
                continue
            }
            btn.backgroundTintList = null
            // Drawable dùng chung cần bản sao trạng thái riêng cho
            // từng nút (constantState.newDrawable), vẫn rẻ hơn dựng
            // GradientDrawable + parse màu lại mỗi MOVE.
            btn.background = (if (i == idx) accentBg else normalBg)
                .constantState?.newDrawable() ?: normalBg
            btn.setTextColor(if (i == idx) pal.onAccent else pal.keyText)
        }
        lastAlternateIndex = idx
    }

    private fun alternateIndex(rawX: Float): Int {
        // Đọc vị trí content THẬT đồng bộ nếu row đã layout (thả ngón
        // trước row.post{} vẫn đúng); chưa layout thì dùng mốc kẹp đã
        // dự đoán lúc show. Bước ô là alternateCellPx thật (có thể đã
        // thu khi popup rộng hơn màn), row padding 4dp.
        alternateRow?.let { row ->
            if (row.width > 0) {
                val rowLoc = IntArray(2)
                row.getLocationOnScreen(rowLoc)
                alternatePopupContentX = rowLoc[0].toFloat()
            }
        }
        val cell = if (alternateCellPx > 0f) alternateCellPx
            else dp(56).toFloat()
        val origin = alternatePopupContentX + dp(4)
        val idx = kotlin.math.floor((rawX - origin) / cell).toInt()
        return idx.coerceIn(0, maxOf(0, alternateButtons.size - 1))
    }

    /**
     * Thả ngón chọn ký tự phụ. Hoàn tác ký tự commit lúc chạm xuống
     * CHỈ khi không có phím nào chen vào trong lúc giữ ([seq] còn
     * khớp) và field không đổi ([generation] còn khớp) — B7 audit
     * v2.5: bản cũ khôi phục buffer cũ làm mất chữ ngón kia vừa gõ
     * (giữ a, bấm s thành á, thả a chọn @ mất á; ô mật khẩu xóa
     * nhầm ký tự chen). Có phím chen: giữ nguyên chữ đã gõ, chèn ký
     * tự phụ tại vị trí hiện tại, không khôi phục Shift.
     */
    private fun pickAlternate(rawX: Float, seq: Int, generation: Int) {
        val idx = alternateIndex(rawX)
        val alt = alternateButtons.getOrNull(idx)?.text?.toString()
        longPressPopup?.dismiss()
        if (alt.isNullOrEmpty()) return
        pickAlternateText(alt, seq, generation)
    }

    private fun pickAlternateText(alt: String, seq: Int, generation: Int) {
        if (generation != inputGeneration) return
        runKeyAction(Unit) {
            pickAlternateTextNow(alt, seq, generation)
        }
    }

    private fun pickAlternateTextNow(
        alt: String, seq: Int, generation: Int,
    ) {
        if (generation != inputGeneration) return
        flushPendingInOrder(inline = true)
        keyDownSeq++
        if (downUndoState.valid && downUndoState.seq == seq &&
            seq == keyDownSeq - 1
        ) {
            undoDownCommit()
        } else {
            downUndoState.valid = false
        }
        onAlternatePicked(alt)
    }

    private fun onAlternatePicked(text: String) {
        clearAutoSpace()
        if (imeMode == ImeMode.SEARCH) {
            commitSearchComposing()
            consumeShiftOnce()
            searchQuery.append(text)
            updateSearchQueryView()
            return
        }
        if (imeMode == ImeMode.TRANSLATE) {
            invalidateTranslateResult()
            commitTranslateComposing()
            consumeShiftOnce()
            translateQuery.append(text)
            updateTranslateViews()
            scheduleAutoTranslate()
            return
        }
        currentInputConnection ?: return
        if (detEditor.hasManualSelection) {
            abandonToken()
        } else {
            commitComposing(learn = true)
        }
        consumeShiftOnce()
        val isPunct = text == "." || text == "," || text == "!" ||
            text == "?" || text == ";" || text == ":" ||
            text == "…"
        if (isPunct) {
            val tail = detEditor.committedTail
            if (tail != null && tail.length >= 2 &&
                tail.endsWith(" ") &&
                tail[tail.length - 2].isLetterOrDigit()
            ) {
                executeDetOps(detEditor.deleteBefore(1))
            }
            if (text == "." || text == "!" || text == "?") {
                lastSpaceMs = 0L
            }
        }
        val addSpaceAlt = settings.spaceAfterPunctuation &&
            PunctuationSpacing.shouldAutoSpace(
                enabled = true,
                structuredField = isStructuredField(),
                punct = text,
                textBeforePunct = detEditor.committedTail ?: "",
            )
        executeDetOps(
            detEditor.commitBoundary(
                if (addSpaceAlt) "$text " else text,
            ),
        )
        if (addSpaceAlt) {
            markAutoSpace()
            maybeAutoCapitalize()
        }
        refreshSuggestions()
    }

    // --- Thanh gợi ý: hoàn thiện tiền tố + từ đã học ---
    /**
     * Từ đã học từ cache bộ nhớ (nguồn sự thật, B1 audit v2.5):
     * refresh gợi ý mỗi phím chỉ đọc cache, KHÔNG đọc prefs — bản
     * cũ đọc prefs cũ revert từ vừa học. Sync với prefs chỉ ở
     * [syncLearnedFromPrefs] khi bàn phím hiện/settings đổi.
     */
    private fun learnedWords(): Map<String, Int> = learnedState.words

    /** Đối chiếu cache từ đã học với prefs (xóa từ trong Settings
     *  thắng persist đang chờ, không ghi ngược lại). */
    private fun syncLearnedFromPrefs() {
        val changed = learnedState.syncFromPrefs(
            prefs.getString(KeyboardSettings.KEY_LEARNED_WORDS, ""),
        )
        if (changed && !learnedState.dirty) {
            mainHandler.removeCallbacks(learnedPersistRunnable)
            learnedPersistPending = false
        }
    }

    /** Ghi từ đã học xuống prefs, gộp nhiều lần học liên tiếp. */
    private val learnedPersistRunnable = Runnable {
        learnedPersistPending = false
        // Bên ngoài vừa xóa từ đã học trong cửa sổ debounce: không
        // ghi ngược bản cache cũ vào prefs.
        val prefsRaw =
            prefs.getString(KeyboardSettings.KEY_LEARNED_WORDS, "") ?: ""
        if (prefsRaw != learnedState.persistedRaw && prefsRaw.isEmpty()) {
            syncLearnedFromPrefs()
            return@Runnable
        }
        val raw = learnedState.pendingPersistRaw() ?: return@Runnable
        prefs.edit()
            .putString(KeyboardSettings.KEY_LEARNED_WORDS, raw)
            .apply()
        learnedState.markPersisted(raw)
    }

    private fun scheduleLearnedPersist() {
        if (learnedPersistPending) return
        learnedPersistPending = true
        mainHandler.postDelayed(learnedPersistRunnable, 800L)
    }

    /** Ghi ngay từ đã học đang chờ (ẩn bàn phím/hủy service). */
    private fun flushLearnedWords() {
        if (!learnedPersistPending) return
        mainHandler.removeCallbacks(learnedPersistRunnable)
        learnedPersistRunnable.run()
    }

    /**
     * Chỉ học từ khi ô cho phép gợi ý (không structured field như
     * email/username/mật khẩu/số, không NO_SUGGESTIONS) VÀ app không
     * gắn IME_FLAG_NO_PERSONALIZED_LEARNING (ô ẩn danh/riêng tư).
     */
    /** Ô ẩn danh/riêng tư: app gắn IME_FLAG_NO_PERSONALIZED_LEARNING. */
    private fun isNoPersonalizedLearning(): Boolean {
        val info = currentInputEditorInfo ?: return false
        return info.imeOptions and
            EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
    }

    private fun canLearnWords(): Boolean {
        // Tắt "Học từ đã gõ" trong Settings: không lưu từ mới nào nữa
        // (từ cũ vẫn gợi ý tới khi user bấm Xóa từ đã học).
        if (!settings.learnWords) return false
        if (!suggestionsAllowed()) return false
        return !isNoPersonalizedLearning()
    }

    private fun learnWord(word: String) {
        if (!canLearnWords()) return
        val w = word.lowercase()
        if (w.length < 2 || !w.all { it.isLetter() }) return
        // Cập nhật cache bộ nhớ ngay (gợi ý dùng liền, nguồn sự
        // thật), serialize + ghi prefs gộp sau 800ms ở runnable —
        // không sort/serialize 200 từ mỗi lần bấm space như bản cũ.
        learnedState.learn(w)
        scheduleLearnedPersist()
    }

    /** Clipboard có chữ không — chỉ xem mô tả, không đọc nội dung. */
    private fun clipboardHasText(): Boolean {
        clipHasTextCache?.let { return it }
        val cm = getSystemService(Context.CLIPBOARD_SERVICE)
            as? ClipboardManager
        val has = if (cm == null || !cm.hasPrimaryClip()) {
            false
        } else {
            val desc = cm.primaryClipDescription
            desc != null &&
                (desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) ||
                    desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML))
        }
        clipHasTextCache = has
        return has
    }

    private fun refreshSuggestions() {
        if (!::keyboardContainer.isInitialized) return
        // Toolbar 5 mục luôn tới được khi rảnh (audit cuối v2.9,
        // kiểu Gboard): chưa gõ gì ở ô chữ thì strip là toolbar
        // kể cả khi tắt gợi ý / ô email-url-số không cho gợi ý —
        // tắt "Hiện thanh gợi ý" trong cài đặt tại bàn phím không
        // còn mất đường quay lại cài đặt. Clipboard có chữ thì
        // chip Dán nằm cạnh icon (TOOLBAR_PASTE), không che
        // toolbar như bản cũ chỉ hiện mỗi nút Dán ở giữa.
        // Đang gõ dở: gợi ý như cũ; tắt gợi ý/không cho gợi ý thì
        // giữ chỗ preview RESERVED hoặc GONE hẳn. Panel đang mở
        // (MEDIA/CLIPBOARD/SETTINGS) bàn phím ẩn; ô tìm KLIPY và
        // panel dịch giữ chỗ preview hàng trên.
        if (imeMode == ImeMode.TEXT && composing.isEmpty()) {
            val personalized = !isNoPersonalizedLearning()
            val showPaste = settings.showSuggestions &&
                suggestionsAllowed() && personalized &&
                clipboardHasText()
            keyboardContainer.setStripMode(
                if (showPaste) {
                    KeyboardCanvasView.StripMode.TOOLBAR_PASTE
                } else {
                    KeyboardCanvasView.StripMode.TOOLBAR
                },
            )
            val words = if (showPaste) listOf("Dán") else emptyList()
            if (words != lastSuggestionWords) {
                lastSuggestionWords = words
                keyboardContainer.setSuggestions(words)
            }
            return
        }
        val show = imeMode == ImeMode.TEXT && settings.showSuggestions &&
            suggestionsAllowed()
        if (!show) {
            lastSuggestionWords = null
            keyboardContainer.setSuggestions(emptyList())
            keyboardContainer.setStripMode(
                if (settings.keyPreview &&
                    (imeMode == ImeMode.TEXT || imeMode == ImeMode.SEARCH ||
                        imeMode == ImeMode.TRANSLATE)
                ) {
                    KeyboardCanvasView.StripMode.RESERVED
                } else {
                    KeyboardCanvasView.StripMode.GONE
                },
            )
            return
        }
        // Ô ẩn danh (NO_PERSONALIZED_LEARNING): không gợi ý cá
        // nhân — chỉ từ điển chung.
        val personalized = !isNoPersonalizedLearning()
        // Seed goi y bang dang CHOT cua token (office),
        // khong phai display trung gian (ofice): hoan
        // thien tien to khop tu da hoc/dang cuoi, cham
        // goi y khong mat chu doi o bien commit.
        val suggestions = SuggestionEngine.suggest(
            if (composing.isEmpty()) {
                composedText()
            } else {
                commitWord(
                    composing, composingLiteralTail,
                    composingLiteralTailFromBackspace,
                    composingCancel,
                )
            },
            if (personalized) learnedWords() else emptyMap(),
        )
        keyboardContainer.setStripMode(
            KeyboardCanvasView.StripMode.SUGGESTIONS,
        )
        // Chỉ vẽ lại strip khi danh sách thật sự đổi; canvas chỉ
        // invalidate rect strip, không measure/layout như Button cũ.
        if (suggestions == lastSuggestionWords) return
        lastSuggestionWords = suggestions
        keyboardContainer.setSuggestions(suggestions)
    }

    private fun acceptSuggestion(word: String) {
        runKeyAction(Unit) { acceptSuggestionNow(word) }
    }

    private fun acceptSuggestionNow(word: String) {
        flushPendingInOrder(inline = true)
        clearAutoSpace()
        keyDownSeq++
        val ic = currentInputConnection ?: return
        if (word == "Dán") {
            val cm = getSystemService(
                Context.CLIPBOARD_SERVICE,
            ) as ClipboardManager
            val text = cm.primaryClip?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)?.coerceToText(this)?.toString()
            if (!text.isNullOrEmpty()) {
                if (composing.isNotEmpty()) {
                    deleteComposingFromEditor(ic)
                    resetTokenModel()
                }
                commitTextOrKeyEvents(ic, text)
            }
            maybeAutoCapitalize()
            refreshSuggestions()
            return
        }
        // Cham goi y trung display trung gian = chap
        // nhan token hien tai: chot dang cuoi commitWord
        // (ofice -> office, case giu case), khong commit
        // nguyen display o bien goi y.
        val effectiveWord = if (composing.isNotEmpty() &&
            word == composedText()
        ) {
            commitWord(
                composing, composingLiteralTail,
                composingLiteralTailFromBackspace,
                composingCancel,
            )
        } else {
            word
        }
        val cased = when (shiftState) {
            ShiftState.LOCKED -> effectiveWord.uppercase()
            ShiftState.ONCE ->
                effectiveWord.replaceFirstChar {
                    it.uppercaseChar()
                }
            ShiftState.OFF -> effectiveWord
        }
        consumeShiftOnce()
        // Xoa display token da gui roi commit goi y + space.
        // Goi y lay tu composedText, khong can composing span.
        if (composing.isNotEmpty() ||
            detEditor.sentDisplay.isNotEmpty()
        ) {
            executeDetOps(detEditor.syncTo(""))
            resetTokenModel()
        }
        executeDetOps(detEditor.commitBoundary(cased + " "))
        learnWord(effectiveWord)
        maybeAutoCapitalize()
        refreshSuggestions()
    }

    // ================= Panel sticker =================

    private fun setupStickerPanel() {
        tabBundled = stickerPanel.findViewById(R.id.tab_bundled)
        tabEmoji = stickerPanel.findViewById(R.id.tab_emoji)
        groupChipsScroll = stickerPanel.findViewById(R.id.group_chips_scroll)
        groupChipsContainer = stickerPanel.findViewById(R.id.group_chips)
        tabMine = stickerPanel.findViewById(R.id.tab_mine)
        tabKlipy = stickerPanel.findViewById(R.id.tab_klipy)
        val backBtn = stickerPanel.findViewById<Button>(R.id.btn_back_keyboard)
        val searchBtn = stickerPanel.findViewById<Button>(R.id.btn_klipy_search)
        val clearBtn = stickerPanel.findViewById<Button>(R.id.btn_klipy_clear)
        searchRow = stickerPanel.findViewById(R.id.klipy_search_row)
        queryView = stickerPanel.findViewById(R.id.klipy_query)
        klipyStatus = stickerPanel.findViewById(R.id.klipy_status)
        panelDivider = stickerPanel.findViewById(R.id.panel_divider)
        stickerArea = stickerPanel.findViewById(R.id.sticker_area)
        for (btn in listOf(
            tabBundled, tabEmoji, tabMine, tabKlipy,
            backBtn, searchBtn, clearBtn,
        )) compactButton(btn)
        stickerGrid = stickerPanel.findViewById(R.id.sticker_grid)
        // Cột theo bề ngang v6.4 (360-411dp -> 5 cột ô
        // ~72-82dp), ô cao chia đều hàng nguyên.
        stickerGrid.layoutManager = GridLayoutManager(
            this,
            PanelGeometry.stickerColumns(
                (resources.displayMetrics.widthPixels /
                    resources.displayMetrics.density).toInt(),
            ),
        )
        stickerGrid.setHasFixedSize(true)
        // Cuộn mượt: không animation đổi item, giữ sẵn vài ô ngoài
        // màn hình để cuộn ngược không bind/decode lại từ đầu.
        stickerGrid.itemAnimator = null
        stickerGrid.setItemViewCacheSize(15)
        // Pool giữ đủ holder cho 3 hàng x 5 cột + dự phòng:
        // chuyển tab/chip không inflate lại ~15 ô (ảnh đã
        // clear khi recycle nên pool lớn không giữ bitmap,
        // chỉ giữ view rỗng).
        stickerGrid.recycledViewPool.setMaxRecycledViews(0, 30)
        // Vuốt nhanh (fling): tạm dừng tải/decode thumbnail mới
        // để cuộn không tranh CPU với ảnh trôi qua màn hình;
        // dừng cuộn/kéo chậm thì tải tiếp ngay. Ảnh GIF đã hiện
        // vẫn chạy, chỉ request mới bị hoãn.
        stickerGrid.addOnScrollListener(
            object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(
                    recyclerView: RecyclerView,
                    newState: Int,
                ) {
                    if (newState == RecyclerView.SCROLL_STATE_SETTLING) {
                        Glide.with(this@StickerKeyboardService)
                            .pauseRequests()
                    } else {
                        Glide.with(this@StickerKeyboardService)
                            .resumeRequests()
                    }
                    if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                        // Cuộn dừng: hâm nóng bản gửi 240px của
                        // cửa sổ GIF vừa dừng lại (v3.9), trước
                        // khi user chạm chọn.
                        val lm = recyclerView.layoutManager
                            as? GridLayoutManager
                        val first = lm?.findFirstVisibleItemPosition()
                            ?: 0
                        scheduleGifPrewarm(
                            lastStickerGridItems,
                            if (first < 0) 0 else first,
                        )
                    }
                }
            },
        )

        stickerAdapter = StickerAdapter(
            items = emptyList(),
            palette = { settings.palette },
            // Thumbnail đúng cỡ ô lưới v6.4 (~68dp ở 390dp,
            // applyPanelGeometry chỉnh lại), không decode thừa.
            thumbPx = dp(68),
            cellHeightPx = dpFloat(
                PanelGeometry.stickerCellHeightDp(
                    panelHeightDp(), "bundled",
                ),
            ),
            onClick = { item ->
                stickerPanel.let {
                    haptic(it, HapticFeedbackConstants.KEYBOARD_TAP)
                }
                if (item is StickerAdapter.Item.FileItem) onStickerFileClicked(item)
                else if (item is StickerAdapter.Item.KlipyItem) onKlipyClicked(item)
            },
            onLongClick = { item ->
                // v6.3: nhan giu xem truoc lon, bam Gui moi
                // gui; Chia se/Xoa nam trong xem truoc.
                showStickerPreview(item)
                true
            },
            onTouchDown = { item ->
                // Chạm xuống là đưa GIF lên đầu hàng đợi chuẩn bị
                // bản gửi, trước click (v3.9).
                if (item is StickerAdapter.Item.FileItem) {
                    prioritizeGifPrewarm(item)
                }
            },
        )
        stickerGrid.adapter = stickerAdapter

        panelBackBtn = backBtn
        panelSearchBtn = searchBtn
        panelClearBtn = clearBtn
        panelCreditView = stickerPanel.findViewById(R.id.klipy_credit)
        mineEmptyRow = stickerPanel.findViewById(R.id.mine_empty_row)
        mineEmptyText = stickerPanel.findViewById(R.id.mine_empty_text)
        panelCreateBtn =
            stickerPanel.findViewById(R.id.btn_create_sticker)
        panelCreateBtn?.let { compactButton(it) }
        panelCreateBtn
            ?.setOnClickListener { v ->
                haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
                try {
                    startActivity(
                        Intent(
                            this,
                            com.meowlish.stickerkeyboard.stickers
                                .StickerMakerActivity::class.java,
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                } catch (e: Exception) {
                    Toast.makeText(
                        this, R.string.klipy_error, Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        setupEmojiPanel()
        tabEmoji.setOnClickListener { v ->
            haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
            showPack("emoji")
        }
        tabBundled.setOnClickListener { v ->
            haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
            showPack("bundled")
        }
        tabMine.setOnClickListener { v ->
            haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
            showPack("mine")
        }
        tabKlipy.setOnClickListener { v ->
            haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
            showPack("klipy")
        }
        backBtn.setOnClickListener { v ->
            haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
            showKeyboard()
        }
        searchBtn.setOnClickListener { v ->
            haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
            runKlipySearch()
        }
        clearBtn.setOnClickListener { v ->
            haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
            searchQuery.clear()
            searchComposing.clear()
            searchLiteralTail = false
            updateSearchQueryView()
            if (currentPack == "klipy") {
                klipyResults = emptyList()
                stickerAdapter?.submitItems(emptyList())
                setKlipyStatus(R.string.klipy_status_hint)
            }
        }
        panelGetKeyBtn = stickerPanel.findViewById(R.id.btn_klipy_get_key)
        panelGetKeyBtn?.setOnClickListener { openKlipyPartner() }
        panelOpenAppBtn = stickerPanel.findViewById(R.id.btn_klipy_open_app)
        panelOpenAppBtn?.setOnClickListener {
            val intent = Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        }
        panelGetKeyBtn?.let { compactButton(it) }
        panelOpenAppBtn?.let { compactButton(it) }
        queryView.setOnClickListener {
            // Bấm vào ô tìm kiếm: hiện bàn phím chữ để gõ từ khóa
            // (trước đây panel che mất bàn phím nên không gõ được).
            imeMode = ImeMode.SEARCH
            enterSearchMode()
        }
        applyPanelGeometry()
        showPack("bundled")
    }

    private fun showStickers() {
        // Hủy cử chỉ phím đang giữ (repeat Delete không chạy
        // tiếp sau panel, owner pointer được nhả).
        keyboardContainer.clearPressed()
        clearAutoSpace()
        commitComposing(learn = true)
        imeMode = ImeMode.MEDIA
        refreshSuggestions()
        keyboardContainer.visibility = View.GONE
        clipboardPanel?.let { it.visibility = View.GONE }
        imeSettingsPanel?.let { it.visibility = View.GONE }
        translatePanel?.let { it.visibility = View.GONE }
        stickerPanel.visibility = View.VISIBLE
        showPack(currentPack)
        scheduleWarmOtherTab()
    }

    /** Hâm nóng tab sticker còn lại sau 350ms: tab hiện tại vẽ
     *  xong trước, luồng nền nạp danh sách + thumbnail từ vị trí
     *  cuộn đã nhớ của tab kia để lần chuyển đầu tiên không chờ
     *  quét đĩa và decode 15 ảnh cùng lúc (v3.7). */
    private fun scheduleWarmOtherTab() {
        mainHandler.removeCallbacks(warmOtherTabRunnable)
        mainHandler.postDelayed(warmOtherTabRunnable, 350L)
    }

    /** Hâm nóng 20 thumbnail của tab đích từ vị trí cuộn đã nhớ
     *  của tab đó (v3.7): user cuộn sâu rồi chuyển qua lại thì
     *  màn hình khôi phục là chỗ giữa danh sách, preload 20 mục
     *  đầu không khớp ô sắp bind. [filteredItems] là danh sách
     *  đã lọc chip như lưới sẽ hiện, cùng hệ tọa độ cuộn. */
    private fun preloadPackThumbs(
        packId: String,
        filteredItems: List<StickerAdapter.Item>,
    ) {
        val start = packScrollPositions[packId]?.first ?: 0
        stickerAdapter?.preloadThumbs(this, filteredItems, 20, start)
        // Tab kia chưa hiện: xếp GIF của nó sau cửa sổ tab hiện
        // tại trong hàng đợi hâm nóng bản gửi (v3.9), chuyển tab
        // là phần lớn đã sẵn cache.
        scheduleGifPrewarm(
            filteredItems, start, count = 15, replace = false,
        )
    }

    /**
     * Submit danh sách lưới sticker + hâm nóng bản gửi GIF của
     * cửa sổ sắp hiện (v3.9). Mọi đường hiện lưới file local
     * (mở panel, chuyển tab, lọc chip, nạp cache Của tôi) đi qua
     * đây để không sót chỗ nào resize lúc bấm mới bắt đầu.
     */
    private fun submitStickerItems(
        items: List<StickerAdapter.Item>,
        startIndex: Int,
    ) {
        lastStickerGridItems = items
        stickerAdapter?.submitItems(items)
        scheduleGifPrewarm(items, startIndex)
    }

    /** Ứng viên hâm nóng: file local nhãn GIF (worker kiểm nội
     *  dung thật bằng gifInfoFile, nhãn lệch thì bỏ qua). */
    private fun gifPrewarmCandidates(
        items: List<StickerAdapter.Item>,
        startIndex: Int,
        count: Int,
    ): List<File> {
        if (items.isEmpty() || count <= 0) return emptyList()
        val start = startIndex.coerceIn(0, items.lastIndex)
        val result = ArrayList<File>()
        for (item in items.drop(start).take(count)) {
            if (item is StickerAdapter.Item.FileItem &&
                (item.mimeType == "image/gif" ||
                    item.file.extension.equals("gif", true))
            ) {
                result.add(item.file)
            }
        }
        return result
    }

    /**
     * Lên lịch hâm nóng bản gửi 240px cho GIF trong cửa sổ
     * [startIndex, startIndex+count) — mặc định 30 mục (15 ô
     * nhìn thấy + 3 hàng kế). [replace] true: hàng đợi chờ được
     * thay bằng cửa sổ mới (cuộn/đổi tab/lọc), mục cũ ngoài cửa
     * sổ bị bỏ để worker không đốt CPU cho GIF đã trôi qua;
     * false: xếp sau hàng đợi hiện tại (tab kia, dải gợi ý).
     * Chỉ xếp hàng trên main thread, resize ở worker nền.
     */
    private fun scheduleGifPrewarm(
        items: List<StickerAdapter.Item>,
        startIndex: Int,
        count: Int = 30,
        replace: Boolean = true,
    ) {
        val candidates = gifPrewarmCandidates(items, startIndex, count)
        synchronized(gifPrewarmLock) {
            if (candidates.isEmpty()) {
                if (replace) {
                    gifPrewarmQueue.clear()
                    gifPrewarmQueued.clear()
                }
                return
            }
            gifPrewarmEnabled = true
            if (replace) {
                val keep = candidates.mapTo(HashSet()) {
                    it.absolutePath
                }
                val iterator = gifPrewarmQueue.iterator()
                while (iterator.hasNext()) {
                    val queued = iterator.next()
                    if (queued.absolutePath !in keep) {
                        iterator.remove()
                        gifPrewarmQueued.remove(queued.absolutePath)
                    }
                }
            }
            for (file in candidates) {
                val path = file.absolutePath
                if (path in gifPrewarmQueued ||
                    path in gifPrewarmDone ||
                    path in gifPrewarmFailed
                ) {
                    continue
                }
                gifPrewarmQueue.addLast(file)
                gifPrewarmQueued.add(path)
            }
            ensureGifPrewarmWorkerLocked()
            gifPrewarmLock.notifyAll()
        }
    }

    /** Chạm xuống một ô GIF: đưa lên đầu hàng đợi hâm nóng. */
    private fun prioritizeGifPrewarm(
        item: StickerAdapter.Item.FileItem,
    ) {
        if (item.mimeType != "image/gif" &&
            !item.file.extension.equals("gif", true)
        ) {
            return
        }
        synchronized(gifPrewarmLock) {
            val path = item.file.absolutePath
            if (path in gifPrewarmDone || path in gifPrewarmFailed) {
                return
            }
            gifPrewarmEnabled = true
            if (path in gifPrewarmQueued) {
                gifPrewarmQueue.remove(item.file)
            } else {
                gifPrewarmQueued.add(path)
            }
            gifPrewarmQueue.addFirst(item.file)
            ensureGifPrewarmWorkerLocked()
            gifPrewarmLock.notifyAll()
        }
    }

    /** Dừng hâm nóng: xóa hàng đợi chờ (việc đang chạy vẫn xong). */
    private fun cancelGifPrewarm() {
        synchronized(gifPrewarmLock) {
            gifPrewarmEnabled = false
            gifPrewarmQueue.clear()
            gifPrewarmQueued.clear()
            gifPrewarmLock.notifyAll()
        }
    }

    /** Tạo worker hâm nóng nếu chưa có (gọi trong gifPrewarmLock). */
    private fun ensureGifPrewarmWorkerLocked() {
        if (gifPrewarmWorker?.isAlive == true) return
        gifPrewarmWorker = try {
            Thread {
                // Ưu tiên nền: thumbnail Glide + chạm/gõ của user
                // luôn thắng resize hâm nóng.
                try {
                    Process.setThreadPriority(
                        Process.THREAD_PRIORITY_BACKGROUND,
                    )
                } catch (ignored: Throwable) {
                    // Không đặt được ưu tiên thì vẫn chạy thường.
                }
                gifPrewarmLoop()
            }.apply {
                name = "meowlish-gif-prewarm"
                isDaemon = true
                start()
            }
        } catch (e: Throwable) {
            // Không tạo được worker: đường gửi lúc bấm vẫn resize
            // như cũ, không kẹt trạng thái.
            Log.w("MeowlishKeyboard", "gif prewarm worker failed", e)
            null
        }
    }

    private fun gifPrewarmLoop() {
        while (true) {
            val file: File
            synchronized(gifPrewarmLock) {
                while (!gifPrewarmEnabled ||
                    gifPrewarmQueue.isEmpty()
                ) {
                    try {
                        gifPrewarmLock.wait()
                    } catch (e: InterruptedException) {
                        // Tỉnh dậy kiểm tra lại điều kiện.
                    }
                }
                file = gifPrewarmQueue.pollFirst()
                gifPrewarmQueued.remove(file.absolutePath)
            }
            try {
                prewarmCompactGif(file)
            } catch (e: Throwable) {
                // Hâm nóng lỗi không giết worker, không toast (user
                // chưa bấm gửi); bấm thật sẽ báo rõ ở đường gửi.
                Log.w("MeowlishKeyboard", "gif prewarm failed", e)
                synchronized(gifPrewarmLock) {
                    markGifPrewarmFailedLocked(file.absolutePath)
                }
            }
        }
    }

    private fun markGifPrewarmFailedLocked(path: String) {
        if (gifPrewarmFailed.size > 1024) gifPrewarmFailed.clear()
        gifPrewarmFailed.add(path)
    }

    /**
     * Chuẩn bị bản gửi 240px cho một GIF vào cache gif-compact.
     * Bỏ qua file không phải GIF động thật (nhãn lệch/GIF tĩnh:
     * đường gửi tĩnh không cần bản compact) và file đã xong/lỗi
     * trong phiên. Thất bại chỉ ghi nhớ để không thử lại khi
     * cuộn; không toast, không chặn luồng chính.
     */
    private fun prewarmCompactGif(file: File) {
        val path = file.absolutePath
        synchronized(gifPrewarmLock) {
            if (path in gifPrewarmDone || path in gifPrewarmFailed) {
                return
            }
        }
        val info = AnimatedImage.gifInfoFile(file)
        if (info == null || !info.animated) {
            synchronized(gifPrewarmLock) {
                markGifPrewarmFailedLocked(path)
            }
            return
        }
        val prepared = toCompactGifFile(file)
        synchronized(gifPrewarmLock) {
            if (prepared != null) {
                if (gifPrewarmDone.size > 1024) {
                    gifPrewarmDone.clear()
                }
                gifPrewarmDone.add(path)
            } else {
                markGifPrewarmFailedLocked(path)
            }
        }
    }

    private fun warmOtherStickerTab() {
        if (!::stickerPanel.isInitialized ||
            stickerPanel.visibility != View.VISIBLE
        ) {
            return
        }
        when (currentPack) {
            "bundled" -> refreshMineCacheAsync(preloadAfter = true)
            "mine" -> {
                val cached = bundledItemsCache
                if (cached != null) {
                    preloadPackThumbs(
                        "bundled", filterBundledByGroup(cached),
                    )
                } else if (!bundledLoadInFlight) {
                    bundledLoadInFlight = true
                    Thread {
                        try {
                            val items = loadStickerTabItems()
                            bundledItemsCache = items
                            mainHandler.post {
                                preloadPackThumbs(
                                    "bundled",
                                    filterBundledByGroup(items),
                                )
                            }
                        } finally {
                            bundledLoadInFlight = false
                        }
                    }.apply {
                        try {
                            start()
                        } catch (e: Throwable) {
                            bundledLoadInFlight = false
                        }
                    }
                }
            }
        }
    }

    /**
     * Nạp/làm mới cache tab Của tôi ở luồng nền (v3.7): dấu hiệu
     * thư mục không đổi thì giữ nguyên danh sách + item cũ (không
     * quét đĩa/stat lại vài trăm file mỗi lần mở bàn phím như bản
     * cũ xóa cache ở onWindowShown), đổi mới nạp lại. Đang ở tab
     * Của tôi thì cập nhật lưới khi nạp xong; đang ở tab khác thì
     * hâm nóng thumbnail từ vị trí cuộn đã nhớ nếu [preloadAfter].
     *
     * Chống race dữ liệu đổi trong lúc nạp: giữ dấu hiệu TRƯỚC
     * nạp và đối chiếu dấu hiệu sau nạp; lệch (nhập/xóa trong
     * lúc nạp, hoặc lần đầu thư mục mine/imported vừa được tạo)
     * thì nạp lại, tối đa 3 vòng. Không bao giờ lưu dấu hiệu
     * tính sau nạp cho danh sách nạp trước đó — mục vừa xóa
     * sống lại/mục mới mất mà dấu hiệu lại khớp nên không bao
     * giờ tự sửa. Hết 3 vòng vẫn lệch thì lưu dấu hiệu trước
     * nạp của vòng cuối: lần refresh tới thấy lệch và nạp lại.
     */
    private fun refreshMineCacheAsync(preloadAfter: Boolean) {
        if (mineLoadInFlight) return
        mineLoadInFlight = true
        Thread {
            try {
                val signature =
                    StickerStore.myStickersSignature(this)
                val changed = signature != mineCacheSignature ||
                    mineItemsCache == null
                if (changed) {
                    var signatureBefore = signature
                    var items: List<StickerAdapter.Item> =
                        emptyList()
                    var attempt = 0
                    while (true) {
                        attempt++
                        mineGroupLabels = StickerStore
                            .getImportedGroups(this)
                            .associate { it.id to it.name }
                        items = StickerStore.getMyStickers(this)
                            .map {
                                StickerAdapter.Item.FileItem(
                                    it.file, it.mimeType,
                                )
                            }
                        val signatureAfter =
                            StickerStore.myStickersSignature(this)
                        if (signatureAfter == signatureBefore ||
                            attempt >= 3
                        ) {
                            break
                        }
                        signatureBefore = signatureAfter
                    }
                    mineItemsCache = items
                    mineCacheSignature = signatureBefore
                    mainHandler.post {
                        if ((currentPack == "mine" ||
                                currentPack == "bundled") &&
                            ::stickerPanel.isInitialized &&
                            stickerPanel.visibility == View.VISIBLE
                        ) {
                            // Catalog hợp nhất v4.4: import mới
                            // về thì dựng lại cả khi đang ở tab
                            // Sticker (Bubu/Mochi/AI gộp đủ).
                            val firstShow =
                                displayedStickerPack != currentPack
                            buildStickerChips()
                            submitSelectionPreservingScroll(
                                currentPack,
                            )
                            displayedStickerPack = currentPack
                            if (firstShow) {
                                restorePackScroll(currentPack)
                            }
                            updateMineEmptyRow(items)
                        } else if (preloadAfter) {
                            preloadPackThumbs(
                                "mine", filterMineByGroup(items),
                            )
                        }
                    }
                } else if (preloadAfter) {
                    val items = mineItemsCache ?: return@Thread
                    mainHandler.post {
                        preloadPackThumbs(
                            "mine", filterMineByGroup(items),
                        )
                    }
                }
            } finally {
                mineLoadInFlight = false
            }
        }.apply {
            try {
                start()
            } catch (e: Throwable) {
                mineLoadInFlight = false
            }
        }
    }

    /** Lưu vị trí cuộn tab hiện tại để quay lại đúng chỗ. */
    private fun savePackScroll(packId: String) {
        if (!::stickerGrid.isInitialized) return
        if ((stickerAdapter?.itemCount ?: 0) == 0) return
        val lm = stickerGrid.layoutManager as? GridLayoutManager
            ?: return
        val pos = lm.findFirstVisibleItemPosition()
        if (pos < 0) return
        val top = lm.findViewByPosition(pos)?.top ?: 0
        packScrollPositions[packId] = pos to top
    }

    /** Khôi phục vị trí cuộn đã nhớ của tab (mặc định đầu lưới). */
    private fun restorePackScroll(packId: String) {
        if (!::stickerGrid.isInitialized) return
        val lm = stickerGrid.layoutManager as? GridLayoutManager
            ?: return
        val (pos, top) = packScrollPositions[packId] ?: (0 to 0)
        lm.scrollToPositionWithOffset(pos, top)
    }

    private fun showKeyboard() {
        resetInputViewToText()
        refreshSuggestions()
    }

    // ================= Panel clipboard (v2.5, kiểu Gboard) =================

    /**
     * Lịch sử clipboard hiện tại, đã đối chiếu prefs: Settings
     * tắt/xóa/reset đổi prefs từ bên ngoài thì bản bộ nhớ cũ bị bỏ
     * hẳn, đoạn đã xóa không hiện lại/ghi ngược (B2 audit v2.5).
     */
    private fun clipboardHistory(): ClipboardHistory {
        syncClipboardFromPrefs()
        return clipboardSync.history
    }

    private fun syncClipboardFromPrefs() {
        clipboardSync.syncFromPrefs(
            prefs.getString(KeyboardSettings.KEY_CLIPBOARD_HISTORY, null),
            System.currentTimeMillis(),
        )
    }

    /** Lưu lịch sử xuống prefs + ghi nhận chuỗi đã lưu để sync
     *  không coi chính lần ghi này là đổi từ bên ngoài. */
    private fun saveClipboardHistory() {
        val raw = clipboardSync.history.serialize()
        prefs.edit()
            .putString(KeyboardSettings.KEY_CLIPBOARD_HISTORY, raw)
            .apply()
        clipboardSync.markSaved(raw)
    }

    private fun clipKey(kind: String, value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest("$kind:$value".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /** Ứng viên clip đã trích xuất + xếp hạng (audit B3). */
    private sealed class ClipCandidate {
        abstract val key: String

        data class Text(
            val text: String,
            override val key: String,
        ) : ClipCandidate()

        data class Image(
            // Mọi URI ứng viên theo thứ tự item: URI đầu đọc ra
            // không phải ảnh/lỗi thì thử URI kế (B3b), không để
            // item hỏng che ảnh ở item sau.
            val uris: List<Uri>,
            override val key: String,
            // Vòng 5 T4: caption chữ đi kèm clip ảnh (nếu có).
            // Ảnh thắng nhất quán bất kể getType confirmed hay
            // fallback; mọi URI hỏng cố định thì chữ này được
            // cứu vào lịch sử chữ, không mất cả hai.
            val fallbackText: String?,
        ) : ClipCandidate()

        data class Unsupported(
            override val key: String,
        ) : ClipCandidate()
    }

    /**
     * Trích xuất/xếp hạng mọi item của clip (audit B3 + vòng 5 T4):
     * - Một quy tắc duy nhất cho clip ảnh+caption, không phụ thuộc
     *   getType: có URI ứng viên ảnh (confirmed type ảnh thật
     *   trước + fallback type-null sau, giữ mọi URI để thử lần
     *   lượt B3b/S2) thì ảnh thắng, caption chữ đi kèm giữ làm
     *   fallbackText. Mọi URI hỏng cố định (sai magic/quá trần)
     *   thì caption được cứu vào lịch sử chữ; lỗi thoáng qua/cụt
     *   thì vé thử lại đọc ảnh tiếp, chưa cứu chữ vội. Trước vòng
     *   5 confirmed thắng ngay mất caption, fallback lại để chữ
     *   thắng mất ảnh, confirmed hỏng + caption mất cả hai.
     * - URI type rõ không phải ảnh không che ảnh item sau.
     * - Không có ứng viên ảnh: chữ thật (uri-list, item.text,
     *   htmlText) thắng URI/khoảng trắng; chữ vượt trần bị bỏ
     *   qua khi còn item chữ khác vừa trần (B3c).
     */
    private fun extractClipCandidate(
        clip: ClipData,
        desc: ClipDescription,
    ): ClipCandidate {
        val items = (0 until clip.itemCount).map { clip.getItemAt(it) }
        val mimeTypes = (0 until desc.mimeTypeCount).map {
            desc.getMimeType(it)
        }
        val hasImageMime = mimeTypes.any {
            it == "image/*" || it.startsWith("image/")
        }
        val hasUriListMime = mimeTypes.any {
            it == "text/uri-list"
        }
        val hasTextMime = mimeTypes.any {
            it == ClipDescription.MIMETYPE_TEXT_PLAIN ||
                it == ClipDescription.MIMETYPE_TEXT_HTML ||
                it == "text/uri-list" || it.startsWith("text/")
        }
        val confirmedImageUris = mutableListOf<Uri>()
        val fallbackImageUris = mutableListOf<Uri>()
        for (item in items) {
            val uri = item.uri ?: continue
            if (uri.authority == "$packageName.fileprovider") {
                continue
            }
            val type = try {
                contentResolver.getType(uri)
            } catch (e: Exception) {
                null
            }
            when {
                type?.startsWith("image/") == true ->
                    confirmedImageUris.add(uri)
                type == null && hasImageMime ->
                    fallbackImageUris.add(uri)
            }
        }
        // Chữ vừa trần lịch sử mới là ứng viên (B3c): chữ quá
        // dài item trước không che chữ ngắn item sau.
        fun usableText(text: String?): String? =
            text?.takeIf {
                it.isNotBlank() &&
                    it.length <= ClipboardHistory.MAX_TEXT_CHARS
            }
        // Xếp hạng chữ dùng chung cho caption fallback lẫn clip
        // chỉ chữ: uri-list, chữ trực tiếp, HTML, coerce cuối.
        fun extractText(): String? {
            // Payload text/uri-list nằm trong item.text (có thể
            // kèm dòng comment #): parse trước chữ trực tiếp kẻo
            // lưu cả comment. Chỉ nhận khi mọi dòng không
            // comment đều là URI.
            if (hasUriListMime) {
                for (item in items) {
                    val lines = item.text?.toString()
                        ?.lineSequence()
                        ?.map { it.trim() }
                        ?.filter {
                            it.isNotEmpty() && !it.startsWith("#")
                        }
                        ?.toList()
                        ?: continue
                    if (lines.isNotEmpty() && lines.all {
                            it.contains("://") ||
                                it.startsWith("content:") ||
                                it.startsWith("file:")
                        }
                    ) {
                        lines.firstNotNullOfOrNull {
                            usableText(it)
                        }?.let { return it }
                    }
                }
            }
            for (item in items) {
                usableText(item.text?.toString())?.let { return it }
            }
            for (item in items) {
                if (!item.htmlText.isNullOrBlank()) {
                    usableText(
                        item.coerceToText(this)?.toString(),
                    )?.let { return it }
                }
            }
            if (hasUriListMime) {
                for (item in items) {
                    val raw = item.text?.toString()
                    val fromList = raw?.lineSequence()
                        ?.map { it.trim() }
                        ?.firstOrNull {
                            it.isNotEmpty() &&
                                !it.startsWith("#") &&
                                usableText(it) != null
                        }
                    usableText(
                        fromList ?: item.uri?.toString(),
                    )?.let { return it }
                }
            }
            // Coerce cuối: chỉ item không URI hoặc clip khai
            // text mime. URI-only không khai text/uri-list
            // không lưu chuỗi URI.
            if (hasTextMime) {
                for (item in items) {
                    if (item.uri != null && !hasUriListMime) {
                        continue
                    }
                    usableText(
                        item.coerceToText(this)?.toString(),
                    )?.let { return it }
                }
            }
            return null
        }
        val imageUris = (confirmedImageUris + fallbackImageUris)
            .distinct()
        if (imageUris.isNotEmpty()) {
            val caption = extractText()
            // Key ổn định theo tập URI (sắp xếp) + caption: cùng
            // clip mà getType lật confirmed/fallback không đổi
            // key; clip một URI không caption giữ nguyên key cũ.
            val keyMaterial = imageUris.map { it.toString() }
                .sorted().joinToString("|") +
                if (caption != null) "|text:$caption" else ""
            return ClipCandidate.Image(
                imageUris,
                clipKey("image", keyMaterial),
                caption,
            )
        }
        extractText()?.let { text ->
            return ClipCandidate.Text(
                text,
                clipKey("text", text),
            )
        }
        return ClipCandidate.Unsupported(
            clipKey(
                "unsupported",
                mimeTypes.joinToString(",") + "|" +
                    items.joinToString(",") {
                        it.uri?.toString() ?: ""
                    },
            ),
        )
    }

    /**
     * Nạp clip hệ thống hiện tại vào lịch sử nếu được phép
     * (v3.3, sửa audit B1–B3).
     *
     * - LISTENER: copy thật vừa xảy ra, ghi/làm mới hạn cả khi
     *   cùng nội dung clip trước. Đọc rỗng thoáng qua thì đánh
     *   dấu pendingRefresh (+pendingBlocked nếu field chặn) để
     *   retry passive bắt đúng clip đó, không khóa clip khác.
     * - PASSIVE: đồng bộ khi cửa sổ hiện/bắt đầu nhập/mở panel/
     *   timer/retry. Cùng hash đã thấy thì bỏ qua (không hồi
     *   sinh mục đã xóa/hết hạn, kể cả sau restart vì hash lưu
     *   prefs); hash bị chặn riêng tư thì không nạp; clip mới
     *   khác hash luôn được xét, không bị suppression cũ chặn.
     * - Cổng riêng tư: clip nhạy cảm, copy thật trong field mật
     *   khẩu/riêng tư (kể cả lúc lịch sử đang tắt) ghi suppressed
     *   hash của đúng clip đó vào prefs; bật lại/chuyển field/
     *   restart đều không nạp lén clip đó. Copy thật tiếp theo
     *   ngoài field chặn, kể cả cùng nội dung, mở lại bình thường,
     *   kể cả listener đọc rỗng thoáng qua: pendingRefresh trong
     *   cửa sổ TTL + không pendingBlocked + clip không nhạy cảm
     *   là copy thật ngoài field chặn nên thắng suppression (R1).
     * - Pending hết hạn sau CLIPBOARD_PENDING_TTL_MS (R2):
     *   pendingBlocked cũ không khóa clip thường copy lúc đổi
     *   bàn phím, pendingRefresh cũ không hồi sinh mục đã xóa.
     */
    private fun captureCurrentClip(source: ClipboardCaptureSource) {
        loadClipboardSyncState()
        expireStaleClipboardPending()
        if (settingsDirty) {
            settings = KeyboardSettings.load(prefs)
        }
        val fieldContextActive = imeWindowShown || inputViewActive
        val fieldBlocked = fieldContextActive &&
            (isPasswordField() || isNoPersonalizedLearning())
        if (source == ClipboardCaptureSource.LISTENER) {
            // Sự kiện copy mới thay pending của sự kiện trước:
            // pendingBlocked/pendingRefresh cũ không được áp lên
            // clip mới này. Vé thử lại transient của clip cũ
            // cũng hết hiệu lực: copy thật này tự nó là đường
            // ghi (kể cả copy lại đúng ảnh vừa xóa).
            clearClipboardPending()
            clearPendingImageRetry()
        }
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE)
                as? ClipboardManager ?: return
            val clip = cm.primaryClip
            if (clip == null || clip.itemCount == 0) {
                if (source == ClipboardCaptureSource.LISTENER) {
                    markClipboardPending(fieldBlocked)
                }
                return
            }
            val desc = clip.description
            val sensitive = Build.VERSION.SDK_INT >=
                Build.VERSION_CODES.TIRAMISU &&
                desc.extras?.getBoolean(
                    ClipDescription.EXTRA_IS_SENSITIVE, false,
                ) == true
            val candidate = extractClipCandidate(clip, desc)
            val key = candidate.key
            val blockedCopy = sensitive ||
                (source == ClipboardCaptureSource.LISTENER &&
                    fieldBlocked) ||
                (source == ClipboardCaptureSource.PASSIVE &&
                    clipboardPendingBlocked)
            if (blockedCopy) {
                suppressedClipKey = key
                lastSeenClipKey = key
                clearClipboardPending()
                // Clip bị chặn riêng tư không được giữ vé thử
                // lại transient để nạp lén sau đó (S1).
                clearPendingImageRetry()
                persistClipboardSyncState()
                return
            }
            if (source == ClipboardCaptureSource.PASSIVE &&
                fieldBlocked
            ) {
                // Đang ở field mật khẩu/riêng tư: passive không
                // nạp clip chưa rõ nguồn tại đây. Không ghi
                // suppression cho clip này (có thể copy hợp lệ từ
                // trước); clip copy thật trong field đã có
                // suppressed hash riêng ở trên.
                return
            }
            if (!settings.clipboardEnabled) {
                if (source == ClipboardCaptureSource.LISTENER) {
                    // Copy thường lúc tắt: quên dấu đã thấy để bật
                    // lại nạp được clip hiện tại. Clip bị chặn ở
                    // trên đã ghi suppressed hash nên không nạp.
                    // Vé chốt thế hệ: Xóa tất cả sau copy này
                    // thì bật lại không hồi sinh (S3).
                    lastSeenClipKey = null
                    clearClipboardPending()
                    armPendingImageRetry(
                        key,
                        clipboardCaptureSeq,
                        clipboardGeneration(),
                        refreshExisting = false,
                    )
                    persistClipboardSyncState()
                }
                return
            }
            if (source == ClipboardCaptureSource.PASSIVE &&
                key == suppressedClipKey &&
                // R1: pendingRefresh còn hạn, không pendingBlocked
                // và clip hiện tại không nhạy cảm (đã qua cổng
                // blockedCopy ở trên) nghĩa là user vừa copy thật
                // đúng nội dung này ngoài field chặn mà listener
                // đọc rỗng thoáng qua: retry được ghi/refresh,
                // suppression chỉ chặn passive không có sự kiện
                // copy thật đi kèm.
                !(clipboardPendingRefresh &&
                    !clipboardPendingBlocked)
            ) {
                clearClipboardPending()
                persistClipboardSyncState()
                return
            }
            // Vé thử lại ảnh (S1/S3): chỉ passive, đúng
            // clipKey, thế hệ Xóa tất cả chưa đổi, và không có
            // pendingRefresh (pending là copy thật mới, mốc seq
            // phải tính lại từ copy đó). Vé cho phép qua cổng
            // lastSeen đúng một lần; post vẫn kiểm hash thật
            // với mốc seq trước lần xóa nên ảnh đã xóa đúng
            // không hồi sinh, xóa ảnh khác thì vẫn ghi. Thế hệ
            // đã đổi (Xóa tất cả sau khi gắn vé) mà clip vẫn là
            // clip của vé và không có copy thật mới: chặn hẳn,
            // khôi phục lastSeen (S3 đã xóa lastSeen lúc drop
            // do tắt) để passive sau cũng không hồi sinh.
            var pendingRetryBaselineSeq: Long? = null
            var pendingRetryRefresh = false
            if (source == ClipboardCaptureSource.PASSIVE &&
                pendingImageRetryClipKey != null
            ) {
                when {
                    key != pendingImageRetryClipKey ->
                        // Clip hiện tại đã khác: vé của clip cũ
                        // bị thay thế, không giữ để hồi sinh sau.
                        clearPendingImageRetry()
                    pendingImageRetryGeneration !=
                        clipboardGeneration() -> {
                        clearPendingImageRetry()
                        if (!clipboardPendingRefresh) {
                            lastSeenClipKey = key
                            clearClipboardPending()
                            persistClipboardSyncState()
                            return
                        }
                    }
                    !clipboardPendingRefresh -> {
                        pendingRetryBaselineSeq =
                            pendingImageRetryBaselineSeq
                        pendingRetryRefresh =
                            pendingImageRetryRefresh
                    }
                }
            }
            if (source == ClipboardCaptureSource.PASSIVE &&
                key == lastSeenClipKey &&
                !clipboardPendingRefresh &&
                pendingRetryBaselineSeq == null
            ) {
                return
            }
            val refreshExisting =
                source == ClipboardCaptureSource.LISTENER ||
                    clipboardPendingRefresh ||
                    pendingRetryRefresh
            lastSeenClipKey = key
            // Clip mới khác clip bị chặn, hoặc copy thật lại cùng
            // nội dung ngoài field chặn: suppression cũ hết hiệu lực.
            suppressedClipKey = null
            clearClipboardPending()
            // Vé đã dùng (hoặc bị copy thật/pending thay thế):
            // lần đọc này transient tiếp thì finally gắn vé mới
            // với cùng mốc seq cũ.
            clearPendingImageRetry()
            persistClipboardSyncState()
            when (candidate) {
                is ClipCandidate.Image -> captureImageClip(
                    candidate.uris,
                    refreshExisting = refreshExisting,
                    clipKey = key,
                    generation = clipboardGeneration(),
                    disableGeneration =
                        clipboardDisableGeneration(),
                    deletedAfterSeq =
                        pendingRetryBaselineSeq,
                    fallbackText = candidate.fallbackText,
                )
                is ClipCandidate.Text -> {
                    val history = clipboardHistory()
                    val changed = history.add(
                        candidate.text,
                        System.currentTimeMillis(),
                        refreshExisting = refreshExisting,
                    )
                    if (changed) saveClipboardHistory()
                    clipHasTextCache = null
                    if (imeMode == ImeMode.CLIPBOARD) {
                        refreshClipboardPanel()
                    } else if (imeMode == ImeMode.TEXT) {
                        refreshSuggestions()
                    }
                }
                is ClipCandidate.Unsupported -> Unit
            }
        } catch (e: Exception) {
            // Android 10+ chặn đọc khi IME chưa focus: listener
            // đánh dấu pending để retry passive bắt lại; passive
            // lỗi giữ nguyên pending/suppressed/lastSeen.
            if (source == ClipboardCaptureSource.LISTENER) {
                markClipboardPending(fieldBlocked)
            }
        }
    }

    /** Mở panel clipboard từ phím 📋 (dựng view lười ở lần đầu). */
    private fun showClipboard() {
        // Hủy cử chỉ phím đang giữ (repeat Delete không chạy
        // tiếp sau panel, owner pointer được nhả).
        keyboardContainer.clearPressed()
        clearAutoSpace()
        commitComposing(learn = true)
        imeMode = ImeMode.CLIPBOARD
        startClipboardExpiryTimer()
        // User tự mở panel: đồng bộ clip hệ thống ngay + retry
        // ngắn nếu lần đọc đầu trúng race focus.
        captureCurrentClip(ClipboardCaptureSource.PASSIVE)
        scheduleClipboardSyncRetries()
        val panel = clipboardPanel ?: buildClipboardPanel()
        refreshSuggestions()
        keyboardContainer.visibility = View.GONE
        if (::stickerPanel.isInitialized) {
            stickerPanel.visibility = View.GONE
        }
        imeSettingsPanel?.let { it.visibility = View.GONE }
        translatePanel?.let { it.visibility = View.GONE }
        panel.visibility = View.VISIBLE
        refreshClipboardPanel()
    }

    private fun buildClipboardPanel(): LinearLayout {
        val pal = settings.palette
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(panelHeightDp()),
            )
            setPadding(0, 0, 0, dp(4))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadii = floatArrayOf(
                    dp(16).toFloat(), dp(16).toFloat(),
                    dp(16).toFloat(), dp(16).toFloat(),
                    0f, 0f, 0f, 0f,
                )
                setColor(pal.panelBg)
            }
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(6), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(PanelGeometry.CLIPBOARD_HEADER_DP),
            )
        }
        clipboardTitleView = TextView(this).apply {
            text = getString(R.string.clipboard_title)
            textSize = 16f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(pal.keyText)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
        }
        clipboardClearAllBtn = Button(this).apply {
            text = getString(R.string.clipboard_clear_all)
            textSize = 14f
            setPadding(dp(16), 0, dp(16), 0)
            compactButton(this)
            background = pillBackground(pal.funcBg, pal.funcPressed, 0, 5, 19)
            setTextColor(pal.funcText)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(48),
            )
            setOnClickListener { v ->
                haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
                val history = clipboardHistory()
                history.clear()
                saveClipboardHistory()
                val images = clipboardImageHistory()
                deleteClipboardImageFiles(images.clear())
                saveClipboardImageHistory()
                bumpClipboardGeneration()
                refreshClipboardPanel()
            }
        }
        clipboardBackBtn = Button(this).apply {
            text = "ABC"
            textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            compactButton(this)
            background = pillBackground(pal.funcBg, pal.funcPressed, 2, 5, 19)
            setTextColor(pal.keyText)
            contentDescription = getString(R.string.clipboard_back)
            layoutParams = LinearLayout.LayoutParams(
                dp(PanelGeometry.BACK_TAB_WIDTH_DP),
                dp(PanelGeometry.TAB_BAR_DP),
            ).apply { leftMargin = dp(4) }
            setOnClickListener { v ->
                haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
                showKeyboard()
            }
        }
        header.addView(clipboardTitleView)
        header.addView(clipboardClearAllBtn)
        header.addView(clipboardBackBtn)
        panel.addView(header)
        panel.addView(View(this).apply {
            setBackgroundColor(pal.divider)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1),
            )
            tag = "clipboard_divider"
        })

        clipboardEmptyView = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 14f
            setLineSpacing(0f, 1.2f)
            setTextColor(pal.mutedText)
            setPadding(dp(28), dp(24), dp(28), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        panel.addView(clipboardEmptyView)

        clipboardAdapter = ClipboardAdapter(
            palette = { settings.palette },
            pinLabel = getString(R.string.clipboard_pin),
            unpinLabel = getString(R.string.clipboard_unpin),
            deleteLabel = getString(R.string.clipboard_delete),
            imageLabel = getString(R.string.clipboard_image_label),
            imageFile = { entry -> clipboardImageFile(entry) },
            onPasteText = { entry -> pasteClipboardEntry(entry) },
            onPasteImage = { entry -> pasteClipboardImage(entry) },
            onTogglePinText = { entry ->
                clipboardPanel?.let {
                    haptic(it, HapticFeedbackConstants.KEYBOARD_TAP)
                }
                val history = clipboardHistory()
                when (history.setPinned(
                    entry.text, !entry.pinned,
                    System.currentTimeMillis(),
                )) {
                    ClipboardHistory.PinResult.PINNED_FULL -> {
                        Toast.makeText(
                            this,
                            R.string.clipboard_pin_full,
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                    ClipboardHistory.PinResult.CHANGED,
                    ClipboardHistory.PinResult.EXPIRED_REMOVED -> {
                        saveClipboardHistory()
                        refreshClipboardPanel()
                    }
                    ClipboardHistory.PinResult.UNCHANGED -> Unit
                }
            },
            onTogglePinImage = { entry ->
                clipboardPanel?.let {
                    haptic(it, HapticFeedbackConstants.KEYBOARD_TAP)
                }
                val history = clipboardImageHistory()
                val (result, removed) = history.setPinned(
                    entry.hash, !entry.pinned,
                    System.currentTimeMillis(),
                )
                when (result) {
                    ClipboardImageHistory.PinResult.PINNED_FULL -> {
                        Toast.makeText(
                            this,
                            R.string.clipboard_image_pin_full,
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                    ClipboardImageHistory.PinResult.CHANGED,
                    ClipboardImageHistory.PinResult.EXPIRED_REMOVED -> {
                        deleteClipboardImageFiles(removed)
                        saveClipboardImageHistory()
                        refreshClipboardPanel()
                    }
                    ClipboardImageHistory.PinResult.UNCHANGED -> Unit
                }
            },
            onDeleteText = { entry ->
                clipboardPanel?.let {
                    haptic(it, HapticFeedbackConstants.KEYBOARD_TAP)
                }
                val history = clipboardHistory()
                if (history.remove(entry.text)) {
                    saveClipboardHistory()
                    refreshClipboardPanel()
                }
            },
            onDeleteImage = { entry ->
                clipboardPanel?.let {
                    haptic(it, HapticFeedbackConstants.KEYBOARD_TAP)
                }
                val history = clipboardImageHistory()
                history.remove(entry.hash)?.let { removed ->
                    deleteClipboardImageFiles(listOf(removed))
                    saveClipboardImageHistory()
                    // R3: chỉ hủy ghi async của đúng ảnh vừa xóa
                    // (theo hash + seq), không bump thế hệ toàn
                    // cục giết ảnh khác đang đọc.
                    deletedImageSeqByHash[entry.hash] =
                        ++clipboardCaptureSeq
                    refreshClipboardPanel()
                }
            },
        )
        clipboardList = RecyclerView(this).apply {
            layoutManager =
                androidx.recyclerview.widget.LinearLayoutManager(
                    this@StickerKeyboardService,
                )
            setHasFixedSize(true)
            itemAnimator = null
            overScrollMode = View.OVER_SCROLL_NEVER
            setItemViewCacheSize(8)
            adapter = clipboardAdapter
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            )
        }
        panel.addView(clipboardList)

        // Chèn panel vào cột chính ngay trên thanh gợi ý/bàn phím,
        // cùng vị trí panel sticker.
        val column = stickerPanel.parent as? LinearLayout
        if (column != null) {
            column.addView(panel, 0)
        }
        clipboardPanel = panel
        return panel
    }

    private fun refreshClipboardPanel() {
        val history = clipboardHistory()
        val now = System.currentTimeMillis()
        // Đoạn hết hạn bị prune thì ghi lại prefs ngay: bản cũ chỉ
        // prune trong bộ nhớ, đoạn quá 1 giờ nằm mãi trong prefs.
        if (history.prune(now)) saveClipboardHistory()
        val imageHistory = clipboardImageHistory()
        val expiredImages = imageHistory.prune(now)
        if (expiredImages.isNotEmpty()) {
            deleteClipboardImageFiles(expiredImages)
            saveClipboardImageHistory()
        }
        val entries: List<ClipboardAdapter.Item> =
            if (settings.clipboardEnabled) {
                // Chữ + ảnh một danh sách: ghim trước, rồi mới nhất
                // trước (cùng quy tắc sắp xếp hai lịch sử).
                (history.entries(now).map {
                    ClipboardAdapter.Item.TextItem(it)
                } + imageHistory.entries(now).map {
                    ClipboardAdapter.Item.ImageItem(it)
                }).sortedWith(
                    compareByDescending<ClipboardAdapter.Item> { it.pinned }
                        .thenByDescending { it.sortKey },
                )
            } else {
                emptyList()
            }
        clipboardAdapter?.submitItems(entries)
        val empty = entries.isEmpty()
        clipboardEmptyView?.let {
            it.visibility = if (empty) View.VISIBLE else View.GONE
        }
        clipboardList?.let {
            it.visibility = if (empty) View.GONE else View.VISIBLE
        }
        clipboardEmptyView?.let { view -> view.text = getString(
            if (settings.clipboardEnabled) {
                R.string.clipboard_empty
            } else {
                R.string.clipboard_disabled
            },
        ) }
        clipboardClearAllBtn?.let { it.isEnabled = !empty }
    }

    /** Chạm đoạn clipboard: dán vào ô đang nhập rồi về bàn phím. */
    private fun pasteClipboardEntry(entry: ClipboardHistory.Entry) {
        runKeyAction(Unit) { pasteClipboardEntryNow(entry) }
    }

    private fun pasteClipboardEntryNow(
        entry: ClipboardHistory.Entry,
    ) {
        flushPendingInOrder(inline = true)
        // Panel mở lâu, đoạn chưa ghim có thể vừa quá 1 giờ: không
        // dán đoạn đã hết hạn, vẽ lại panel cho đúng.
        if (!entry.pinned &&
            System.currentTimeMillis() - entry.copiedAtMs >=
            ClipboardHistory.EXPIRY_MS
        ) {
            refreshClipboardPanel()
            return
        }
        clipboardPanel?.let {
            haptic(it, HapticFeedbackConstants.KEYBOARD_TAP)
        }
        val ic = currentInputConnection ?: return
        commitComposing(learn = true)
        commitTextOrKeyEvents(ic, entry.text)
        showKeyboard()
        maybeAutoCapitalize()
    }

    /** Màu panel clipboard theo theme (gọi từ applySettings). */
    private fun applyClipboardTheme() {
        val panel = clipboardPanel ?: return
        val pal = settings.palette
        panel.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = floatArrayOf(
                dp(16).toFloat(), dp(16).toFloat(),
                dp(16).toFloat(), dp(16).toFloat(),
                0f, 0f, 0f, 0f,
            )
            setColor(pal.panelBg)
        }
        panel.findViewWithTag<View>("clipboard_divider")
            ?.setBackgroundColor(pal.divider)
        clipboardTitleView?.setTextColor(pal.keyText)
        clipboardEmptyView?.setTextColor(pal.mutedText)
        clipboardClearAllBtn?.let {
            compactButton(it)
            it.background = pillBackground(
                pal.funcBg, pal.funcPressed, 0, 5, 19,
            )
            it.setTextColor(pal.funcText)
        }
        clipboardBackBtn?.let {
            compactButton(it)
            it.background = pillBackground(
                pal.funcBg, pal.funcPressed, 2, 5, 19,
            )
            it.setTextColor(pal.keyText)
        }
        // Hàng clipboard đọc palette lúc bind: theme đổi thì bind lại.
        clipboardAdapter?.notifyDataSetChanged()
    }

    /** Vào chế độ gõ tìm KLIPY: hiện bàn phím chữ, thu panel lại chỉ còn ô tìm kiếm. */
    private fun enterSearchMode() {
        imeMode = ImeMode.SEARCH
        refreshSuggestions()
        keyboardContainer.visibility = View.VISIBLE
        stickerArea?.visibility = View.GONE
        klipyStatus.visibility = View.GONE
        setPanelExpanded(false)
    }

    /** Rời chế độ tìm: ẩn bàn phím chữ, hiện lại lưới sticker, panel về cỡ đầy đủ. */
    private fun exitSearchMode() {
        // Hủy cử chỉ phím đang giữ (repeat Delete không chạy
        // tiếp sau panel, owner pointer được nhả).
        keyboardContainer.clearPressed()
        imeMode = ImeMode.MEDIA
        refreshSuggestions()
        keyboardContainer.visibility = View.GONE
        stickerArea?.visibility = View.VISIBLE
        setPanelExpanded(true)
        applyPanelGeometry()
    }

    /** Panel thu (chỉ tab + ô tìm) hay mở đầy đủ theo chiều
     *  cao panel v4.8 (mặc định 328dp, hơn bàn phím 1 hàng). */
    private fun setPanelExpanded(expanded: Boolean) {
        if (!::stickerPanel.isInitialized) return
        val params = stickerPanel.layoutParams ?: return
        params.height = if (expanded) {
            dp(panelHeightDp())
        } else {
            ViewGroup.LayoutParams.WRAP_CONTENT
        }
        stickerPanel.layoutParams = params
    }

    private fun updateTabs(packId: String) {
        val tabs = listOf(
            tabEmoji to "emoji",
            tabBundled to "bundled",
            tabMine to "mine",
            tabKlipy to "klipy",
        )
        val pal = settings.palette
        for ((btn, id) in tabs) {
            val selected = id == packId
            btn.isSelected = selected
            // Tab không đổi trạng thái/palette thì giữ drawable cũ
            // (v3.7), chỉ 2 tab đổi trạng thái dựng lại pill.
            val styleKey = selected to pal
            if (btn.tag == styleKey) continue
            btn.tag = styleKey
            compactButton(btn)
            // Tab chạm 48dp, pill vẽ 38dp; chưa chọn trong suốt
            // kiểu Gboard, chọn accent rõ trạng thái.
            btn.background = if (selected) {
                pillBackground(pal.accent, pal.accentPressed, 2, 5, 19)
            } else {
                pillBackground(
                    Color.TRANSPARENT, pal.funcPressed, 2, 5, 19,
                )
            }
            btn.setTextColor(if (selected) pal.onAccent else pal.mutedText)
        }
    }

    /** Hiện/ẩn dòng trạng thái KLIPY trong panel (hướng dẫn/lỗi), thay cho toast thoáng qua. */
    private fun setKlipyStatus(textRes: Int?) {
        if (textRes == null) {
            klipyStatus.visibility = View.GONE
        } else {
            klipyStatus.setText(textRes)
            klipyStatus.visibility = View.VISIBLE
        }
        val needKey = textRes == R.string.klipy_status_no_key ||
            textRes == R.string.klipy_status_invalid
        stickerPanel.findViewById<View>(R.id.klipy_key_row).visibility =
            if (needKey) View.VISIBLE else View.GONE
    }

    /** Hàng hướng dẫn "Của tôi" trống (v4.5): hiện khi tab
     *  Của tôi không có bộ import/tự tạo nào, kể cả khi tab
     *  Sticker đầy bộ có sẵn (v4.4 đòi catalog rỗng hẳn nên
     *  hàng này gần như không bao giờ hiện). */
    private fun updateMineEmptyRow(items: List<StickerAdapter.Item>?) {
        buildCatalogIfNeeded()
        val show = currentPack == "mine" && items != null &&
            childrenOf(StickerGroups.MINE_PARENT_ID).isEmpty()
        mineEmptyRow?.visibility = if (show) View.VISIBLE else View.GONE
        if (show) {
            stickerArea?.visibility = View.GONE
        } else if (imeMode != ImeMode.SEARCH && currentPack != "emoji") {
            stickerArea?.visibility = View.VISIBLE
        }
    }

    /**
     * Toàn bộ sticker tab Sticker: bộ đóng gói + mọi bộ tải thêm
     * đã cài (v3.0 bổ sung), cập nhật nhãn chip từng bộ. Chạy ở
     * luồng nền (đọc đĩa).
     */
    private fun loadStickerTabItems(): List<StickerAdapter.Item> {
        val packs = StickerStore.getDownloadedPacks(this)
        downloadedPackLabels = packs.associate { it.id to it.name }
        lastPacksSignature =
            StickerStore.downloadedPacksSignature(this)
        val stickers = StickerStore.getBundledStickers(this) +
            packs.flatMap { it.stickers }
        return stickers.map {
            StickerAdapter.Item.FileItem(it.file, it.mimeType)
        }
    }

    /** Danh sách ghim của một tab ("bundled"/"mine"), nạp từ
     *  prefs lần đầu rồi giữ trong bộ nhớ (v4.1). */
    /** Danh sách ghim cũ của một tab ("bundled"/"mine"), nạp
     *  từ prefs lần đầu rồi giữ trong bộ nhớ (v4.1). */
    private fun pinnedGroups(kind: String): List<String> {
        val cached = if (kind == "mine") {
            pinnedMineGroups
        } else {
            pinnedBundledGroups
        }
        if (cached != null) return cached
        val key = if (kind == "mine") {
            KeyboardSettings.KEY_PINNED_MINE_GROUPS
        } else {
            KeyboardSettings.KEY_PINNED_STICKER_GROUPS
        }
        val loaded = PinnedStickerGroups.decode(
            prefs.getString(key, null),
        )
        if (kind == "mine") {
            pinnedMineGroups = loaded
        } else {
            pinnedBundledGroups = loaded
        }
        return loaded
    }

    /**
     * Ghim hợp nhất v4.4: gộp hai danh sách ghim cũ (tab
     * Sticker + tab Của tôi), chuyển ghim Bubu/Mochi/AI cũ
     * thành ghim bộ gộp duy nhất, giữ thứ tự ghim mới nhất
     * trước trong từng danh sách. Luôn remap qua sourceIds
     * của catalog kể cả khi hai khóa đã bằng nhau: ghim slug
     * mờ kiểu "bubududu" ở cả hai khóa vẫn phải thành
     * "merged:bubu-dudu" mới hiện trong nhóm Ghim (vòng 2).
     * Ghi cùng danh sách hợp nhất vào cả hai khóa prefs cũ;
     * lưu ý rollback bản cũ: id bộ gộp "merged:..." và bộ AI
     * mới "ai-..." không có ở bản cũ nên ghim đó không hiện
     * ở bản cũ (id lạ được bỏ qua khi sắp xếp, vẫn nằm trong
     * danh sách trừ khi bản cũ ghi đè danh sách ghim), các
     * ghim bộ thường vẫn hiện như cũ.
     */
    private fun unifiedPinned(): List<String> {
        val bundled = pinnedGroups("bundled")
        val mine = pinnedGroups("mine")
        val bySourceId = HashMap<String, String>()
        for (pack in catalogPacks) {
            bySourceId[pack.id] = pack.id
            for (sourceId in pack.sourceIds) {
                bySourceId[sourceId] = pack.id
            }
        }
        fun canonical(oldId: String): String =
            bySourceId[oldId]
                ?: StickerGroups.canonicalPinId(oldId)
        val merged = (bundled + mine).map { canonical(it) }
            .distinct().take(PinnedStickerGroups.MAX_PINNED)
        if (merged == bundled && merged == mine) return merged
        pinnedBundledGroups = merged
        pinnedMineGroups = merged
        persistPinned(merged)
        return merged
    }

    private fun persistPinned(pinned: List<String>) {
        val encoded = PinnedStickerGroups.encode(pinned)
        prefs.edit()
            .putString(
                KeyboardSettings.KEY_PINNED_STICKER_GROUPS, encoded,
            )
            .putString(
                KeyboardSettings.KEY_PINNED_MINE_GROUPS, encoded,
            )
            .apply()
    }

    /**
     * Nhấn giữ chip bộ: ghim/bỏ ghim bộ lên nhóm 📌 Ghim
     * đầu tiên (v4.1 + v4.4), hàng chip dựng lại với dấu 📌
     * và thứ tự mới. Lưới submit lại ngay (vòng 2 v6.4):
     * đang xem lưới Ghim mà bỏ ghim thì bộ đó rời lưới, bỏ
     * ghim bộ cuối thì ở lại chip Ghim đầu hàng với trạng
     * thái rỗng rõ ràng (v6.5 chip Ghim luôn hiện) — lưới
     * cũ không được treo dưới chip mới. Selection không
     * đổi thì giữ vị trí cuộn lưới, selection đổi thì về
     * đầu lưới như chọn chip mới.
     */
    private fun togglePinnedPack(pack: LocalPack) {
        val next = PinnedStickerGroups.toggle(
            unifiedPinned(), pack.id,
        )
        if (next == unifiedPinned()) return
        val parentBefore = selectedParentId
        val packBefore = selectedPackId
        savePackScroll(currentPack)
        pinnedBundledGroups = next
        pinnedMineGroups = next
        persistPinned(next)
        Toast.makeText(
            this,
            getString(
                if (PinnedStickerGroups.isPinned(next, pack.id)) {
                    R.string.sticker_group_pinned
                } else {
                    R.string.sticker_group_unpinned
                },
                pack.label,
            ),
            Toast.LENGTH_SHORT,
        ).show()
        // Thứ tự chip đổi theo ghim: cuộn chip đang chọn vào
        // tầm nhìn như đường chọn chip. buildStickerChips
        // chạy ensureSelection nên selection đã hợp lệ tại
        // đây (Ghim rỗng vẫn ở lại Ghim, v6.5).
        buildStickerChips(scrollSelectedIntoView = true)
        if (selectedParentId == parentBefore &&
            selectedPackId == packBefore
        ) {
            submitSelectionPreservingScroll(currentPack)
            restorePackScroll(currentPack)
        } else {
            persistSelection()
            submitSelectedPack()
        }
    }

    /** Nhóm của 1 sticker Của tôi: "mine" (tự tạo) hoặc id nhóm nhập. */
    private fun mineGroupOf(file: File): String {
        val parent = file.parentFile ?: return "mine"
        return if (parent.name == "mine") "mine" else parent.name
    }

    private fun mineChipLabel(group: String): String =
        if (group == "mine") {
            getString(R.string.mine_created)
        } else {
            mineGroupLabels[group] ?: group
        }

    /**
     * Dựng catalog hợp nhất từ cache đóng gói/tải thêm + Của
     * tôi hiện có (một phía chưa nạp xong thì dựng phần đã có
     * trước, phía còn lại về sẽ dựng lại). Gộp Bubu/Mochi/AI
     * mọi nguồn thành một bộ logic, phân loại nhóm cha theo
     * StickerGroups. Chỉ nhóm theo tên bộ, không đọc đĩa/hash
     * ở luồng chính; dedupe chạy nền sau (scheduleDedupe).
     */
    private fun buildCatalogIfNeeded() {
        val bundled = bundledItemsCache
        val mine = mineItemsCache
        if (catalogPacks.isNotEmpty() &&
            catalogBundledRef === bundled &&
            catalogMineRef === mine
        ) {
            return
        }
        catalogBundledRef = bundled
        catalogMineRef = mine
        catalogDeduped = false
        data class Builder(
            val id: String,
            val label: String,
            val sources: MutableSet<StickerGroups.Source>,
            val sourceIds: MutableSet<String>,
            val items: MutableList<StickerAdapter.Item.FileItem>,
            var order: Int,
        )
        val builders = linkedMapOf<String, Builder>()
        fun addPack(
            sourceId: String,
            label: String,
            source: StickerGroups.Source,
            items: List<StickerAdapter.Item.FileItem>,
            order: Int,
        ) {
            if (items.isEmpty()) return
            val (id, canonicalLabel) =
                StickerGroups.canonicalPack(sourceId, label)
            val builder = builders.getOrPut(id) {
                Builder(
                    id, canonicalLabel, mutableSetOf(),
                    mutableSetOf(), mutableListOf(), order,
                )
            }
            builder.sources.add(source)
            builder.sourceIds.add(sourceId)
            builder.items.addAll(items)
            if (order < builder.order) builder.order = order
        }
        if (bundled != null) {
            val fileItems = bundled.filterIsInstance<
                StickerAdapter.Item.FileItem>()
            val bundledOrder = StickerStore.BUNDLED_PACK_LABELS
                .keys.toList()
            fileItems.groupBy {
                StickerStore.bundledPackOf(it.file.name)
            }.forEach { (packId, items) ->
                if (packId.isNotEmpty()) {
                    addPack(
                        packId,
                        StickerStore.bundledPackLabel(packId),
                        StickerGroups.Source.BUNDLED, items,
                        bundledOrder.indexOf(packId)
                            .let { if (it < 0) 500 else it },
                    )
                }
            }
            val downloaded = fileItems.filter {
                it.file.name.startsWith("packdl_")
            }.groupBy { it.file.parentFile?.name ?: "" }
            downloaded.keys.sortedBy {
                downloadedPackLabels[it] ?: it
            }.forEachIndexed { index, packId ->
                if (packId.isNotEmpty()) {
                    addPack(
                        "pack:$packId",
                        downloadedPackLabels[packId] ?: packId,
                        StickerGroups.Source.DOWNLOADED,
                        downloaded[packId] ?: emptyList(),
                        1000 + index,
                    )
                }
            }
        }
        if (mine != null) {
            val fileItems = mine.filterIsInstance<
                StickerAdapter.Item.FileItem>()
            val groups = fileItems.groupBy { mineGroupOf(it.file) }
            groups.keys.sortedWith(
                compareBy<String> { if (it == "mine") 0 else 1 }
                    .thenBy { mineChipLabel(it).lowercase() },
            ).forEachIndexed { index, group ->
                addPack(
                    group, mineChipLabel(group),
                    if (group == "mine") {
                        StickerGroups.Source.CREATED
                    } else {
                        StickerGroups.Source.IMPORTED
                    },
                    groups[group] ?: emptyList(),
                    2000 + index,
                )
            }
        }
        catalogPacks = builders.values.map { builder ->
            LocalPack(
                id = builder.id,
                label = builder.label,
                // Bộ có sẵn không mồ côi nhóm mine: tên lạ/
                // "Khác" fallback Cute ở tab Sticker.
                parentId = StickerGroups.topicParentOf(
                    builder.label, builder.id,
                    builder.sources.toSet(),
                ),
                sources = builder.sources.toSet(),
                sourceIds = builder.sourceIds.toSet(),
                items = builder.items.toList(),
                order = builder.order,
            )
        }.sortedWith(
            compareBy<LocalPack> { it.order }
                .thenBy { it.label.lowercase() },
        )
        ensureSelection()
        scheduleDedupe()
    }

    /** Bộ con của một nhóm cha (v4.5 tách nguồn): Ghim/chủ
     *  đề chỉ bộ có sẵn, Của tôi chỉ bộ import/tự tạo, Gần
     *  đây không có bộ con (lưới sticker vừa gửi). Ghim trước
     *  theo thứ tự ghim, còn lại theo thứ tự bộ/tên. */
    private fun childrenOf(parentId: String): List<LocalPack> {
        val pinned = unifiedPinned()
        val children = catalogPacks.filter { pack ->
            StickerGroups.inParent(
                parentId, pack.id, pack.label, pack.sources,
                pinned,
            )
        }
        return children.sortedWith(
            compareBy<LocalPack> {
                val index = pinned.indexOf(it.id)
                if (index < 0) Int.MAX_VALUE else index
            }.thenBy { it.order }
                .thenBy { it.label.lowercase() },
        )
    }

    /** Hàng cha tab Sticker: Ghim ĐẦU TIÊN và luôn hiện kể
     *  cả chưa ghim bộ nào (v6.5, user: "ghim k còn ở đầu"),
     *  Gần đây luôn hiện kể cả rỗng, chủ đề chỉ khi có bộ
     *  có sẵn trong nhóm. Thứ tự lấy thẳng từ
     *  StickerGroups.PARENTS (Ghim, Gần đây, Mèo, Chó...). */
    private fun parentsPresent(): List<StickerGroups.Parent> =
        StickerGroups.PARENTS.filter {
            it.id == StickerGroups.PINNED_PARENT_ID ||
                it.id == StickerGroups.RECENT_PARENT_ID ||
                childrenOf(it.id).isNotEmpty()
        }

    private fun selectedPack(): LocalPack? =
        catalogPacks.firstOrNull { it.id == selectedPackId }

    private fun isRecentSelected(): Boolean =
        currentPack == "bundled" &&
            selectedParentId == StickerGroups.RECENT_PARENT_ID

    private fun isPinnedSelected(): Boolean =
        currentPack == "bundled" &&
            selectedPackId == null &&
            selectedParentId == StickerGroups.PINNED_PARENT_ID

    // ---- Sticker dùng gần đây (v4.5) ----

    private fun recentPaths(): List<String> {
        recentStickerPaths?.let { return it }
        val loaded = RecentStickers.decode(
            prefs.getString(
                KeyboardSettings.KEY_STICKER_RECENT, null,
            ),
        )
        recentStickerPaths = loaded
        return loaded
    }

    /** Đường dẫn bản giữ lại cuối chuỗi dedupe: bản import
     *  trùng bị loại -> bản đóng gói giữ lại (có thể qua
     *  nhiều bước trùng hệt rồi gần trùng). */
    private fun resolveDedupeKept(path: String): String {
        var current = path
        val seen = HashSet<String>()
        while (true) {
            val next = dedupeMergedInto[current] ?: return current
            if (!seen.add(current)) return current
            current = next
        }
    }

    /** Quên mục Gần đây file đã bị xóa/dọn cache và khử
     *  trùng canonical, lưu lại nếu đổi. Gọi trước khi dựng
     *  chip Gần đây để số lượng/icon chip đúng khi danh
     *  sách vừa prune thành rỗng. */
    private fun pruneRecentPaths(): List<String> {
        val existing = RecentStickers.prune(recentPaths()) {
            File(it).isFile
        }
        if (existing != recentPaths()) {
            recentStickerPaths = existing
            prefs.edit().putString(
                KeyboardSettings.KEY_STICKER_RECENT,
                RecentStickers.encode(existing),
            ).apply()
        }
        return existing
    }

    /** Ghi sticker vừa gửi thành công lên đầu Gần đây, lưu
     *  prefs ngay (nhớ qua khởi động lại). Bản trùng đã bị
     *  dedupe loại ghi theo bản giữ lại, KLIPY khác format
     *  cùng id chỉ một mục. Đang xem Gần đây thì lưới tự cập
     *  nhật thứ tự mới. */
    private fun recordRecentSticker(file: File) {
        val next = RecentStickers.add(
            recentPaths(),
            resolveDedupeKept(file.absolutePath),
        )
        if (next == recentPaths()) return
        recentStickerPaths = next
        prefs.edit().putString(
            KeyboardSettings.KEY_STICKER_RECENT,
            RecentStickers.encode(next),
        ).apply()
        if (isRecentSelected() &&
            ::stickerPanel.isInitialized &&
            stickerPanel.visibility == View.VISIBLE
        ) {
            buildStickerChips()
            submitSelectedPack()
        }
    }

    /**
     * Lưới Gần đây: file còn tồn tại, mới nhất trước, một ô
     * cho một sticker — bản import trùng bị dedupe loại map
     * sang bản giữ lại, KLIPY WebP/GIF cùng id khử trùng
     * canonical (vòng tester v4.5). Sticker thuộc catalog
     * lấy đúng bản catalog đã dedupe; file KLIPY/cache
     * ngoài catalog hiện thẳng nếu còn file.
     */
    private fun recentItems(): List<StickerAdapter.Item> {
        buildCatalogIfNeeded()
        val catalogByPath = HashMap<String, StickerAdapter.Item>()
        for (pack in catalogPacks) {
            for (item in pack.items) {
                catalogByPath.putIfAbsent(
                    item.file.absolutePath, item,
                )
            }
        }
        val paths = RecentStickers.canonicalize(
            pruneRecentPaths(),
        ) { resolveDedupeKept(it) }
            .filter { File(it).isFile }
        return paths.map { path ->
            catalogByPath[path] ?: StickerAdapter.Item.FileItem(
                File(path),
                AnimatedImage.mimeOfFile(File(path))
                    ?: "image/png",
            )
        }
    }

    /**
     * Nạp lựa chọn riêng từng tab từ prefs (vòng tester
     * v4.5). Chưa có khóa riêng thì migrate khóa chung v44:
     * khóa cũ đang ở Của tôi thì đó là lựa chọn Của tôi, tab
     * Sticker để mặc định — restart mở Sticker không nuốt mất
     * lựa chọn Của tôi và ngược lại.
     */
    private fun loadTabSelections() {
        if (tabSelectionsLoaded) return
        tabSelectionsLoaded = true
        bundledTabParentId = prefs.getString(
            KeyboardSettings.KEY_STICKER_PARENT_BUNDLED, null,
        )
        bundledTabPackId = prefs.getString(
            KeyboardSettings.KEY_STICKER_PACK_BUNDLED, null,
        )?.let { StickerGroups.canonicalPinId(it) }
        mineTabPackId = prefs.getString(
            KeyboardSettings.KEY_STICKER_PACK_MINE, null,
        )?.let { StickerGroups.canonicalPinId(it) }
        if (bundledTabParentId == null &&
            bundledTabPackId == null && mineTabPackId == null
        ) {
            val legacyParent = prefs.getString(
                KeyboardSettings.KEY_STICKER_PARENT, null,
            )
            val legacyPack = prefs.getString(
                KeyboardSettings.KEY_STICKER_PACK, null,
            )?.let { StickerGroups.canonicalPinId(it) }
            if (legacyParent == StickerGroups.MINE_PARENT_ID) {
                mineTabPackId = legacyPack
            } else {
                bundledTabParentId = legacyParent
                bundledTabPackId = legacyPack
            }
        }
    }

    /** Lưu lựa chọn hiện tại vào ô nhớ của tab đang mở. */
    private fun rememberTabSelection() {
        loadTabSelections()
        when (currentPack) {
            "bundled" -> {
                if (selectedParentId !=
                    StickerGroups.MINE_PARENT_ID
                ) {
                    bundledTabParentId = selectedParentId
                    bundledTabPackId = selectedPackId
                }
            }
            "mine" -> mineTabPackId = selectedPackId
        }
    }

    /** Khôi phục lựa chọn của tab sắp mở vào biến hiện tại. */
    private fun restoreTabSelection(packId: String) {
        loadTabSelections()
        when (packId) {
            "bundled" -> {
                selectedParentId = bundledTabParentId
                selectedPackId = bundledTabPackId
            }
            "mine" -> {
                selectedParentId = StickerGroups.MINE_PARENT_ID
                selectedPackId = mineTabPackId
            }
        }
    }

    /**
     * Bảo đảm lựa chọn chip phẳng hợp lệ theo tab (v6.4):
     * tab Sticker chọn MỘT mục phẳng — Gần đây/nhóm chủ đề/
     * Ghim (selectedPackId = null, lưới gộp của nhóm) hoặc
     * một bộ cụ thể (selectedPackId != null); tab Của tôi
     * chọn một bộ import/tự tạo. Lựa chọn nhớ riêng từng
     * tab qua chuyển tab/restart (pack null + parent nhóm
     * khôi phục đúng lưới gộp), bộ vừa xóa/gộp hết thì về
     * lưới gộp nhóm của nó, không rơi về drill-down. Tab
     * Sticker không bao giờ chọn bộ chỉ import, tab Của tôi
     * không chọn bộ có sẵn.
     */
    private fun ensureSelection() {
        loadTabSelections()
        if (currentPack != "bundled" && currentPack != "mine") {
            return
        }
        if (selectedPackId == null &&
            selectedParentId == null
        ) {
            restoreTabSelection(currentPack)
        }
        if (currentPack == "mine") {
            selectedParentId = StickerGroups.MINE_PARENT_ID
            val mine = childrenOf(StickerGroups.MINE_PARENT_ID)
            if (mine.none { it.id == selectedPackId }) {
                selectedPackId = mine.firstOrNull()?.id
                    ?: selectedPackId
            }
            rememberTabSelection()
            return
        }
        if (selectedParentId == StickerGroups.MINE_PARENT_ID) {
            // Lựa chọn Của tôi lọt sang Sticker (dữ liệu cũ):
            // giữ nguyên ô nhớ Của tôi, Sticker về lựa chọn
            // riêng của nó thay vì rơi Gần đây/mất bộ.
            if (mineTabPackId == null) {
                mineTabPackId = selectedPackId
            }
            restoreTabSelection("bundled")
            if (selectedParentId ==
                StickerGroups.MINE_PARENT_ID
            ) {
                selectedParentId = null
                selectedPackId = null
            }
        }
        if (selectedParentId ==
            StickerGroups.RECENT_PARENT_ID
        ) {
            selectedPackId = null
            rememberTabSelection()
            return
        }
        if (selectedParentId ==
            StickerGroups.PINNED_PARENT_ID &&
            selectedPackId == null
        ) {
            // Ghim luôn hiện đầu hàng kể cả rỗng (v6.5): user
            // chủ ý ấn chip Ghim (hoặc vừa bỏ ghim bộ cuối
            // khi đang xem Ghim) thì ở lại Ghim với trạng
            // thái rỗng, không bị fallback đá sang nhóm khác.
            rememberTabSelection()
            return
        }
        val pack = selectedPack()
        if (pack != null &&
            StickerGroups.isAvailable(pack.sources)
        ) {
            // Đang xem một bộ cụ thể: parent chỉ để nhớ nhóm
            // của bộ, chip sáng là chip bộ (không sáng nhóm).
            selectedParentId = pack.parentId
            rememberTabSelection()
            return
        }
        // Không có bộ cụ thể hợp lệ: lưới gộp của nhóm đang
        // nhớ nếu nhóm còn bộ, không thì mục đầu tiên CÓ bộ
        // (Ghim có ghim thì Ghim, chưa ghim thì nhóm chủ đề
        // đầu tiên — mở panel lần đầu không rơi vào lưới
        // Ghim/Gần đây rỗng). Catalog chưa nạp xong (rỗng)
        // thì giữ nguyên lựa chọn nhớ, nạp xong ensure lại.
        selectedPackId = null
        val parent = selectedParentId
        if (parent != null &&
            childrenOf(parent).isNotEmpty()
        ) {
            rememberTabSelection()
            return
        }
        val fallback = parentsPresent().firstOrNull {
            it.id != StickerGroups.RECENT_PARENT_ID &&
                childrenOf(it.id).isNotEmpty()
        }
        if (fallback != null) {
            selectedParentId = fallback.id
        }
        rememberTabSelection()
    }

    /** Ghi lựa chọn cả hai tab xuống prefs + khóa chung cũ
     *  cho rollback (khóa cũ = lựa chọn tab đang mở). */
    private fun persistSelection() {
        rememberTabSelection()
        prefs.edit()
            .putString(
                KeyboardSettings.KEY_STICKER_PARENT_BUNDLED,
                bundledTabParentId,
            )
            .putString(
                KeyboardSettings.KEY_STICKER_PACK_BUNDLED,
                bundledTabPackId,
            )
            .putString(
                KeyboardSettings.KEY_STICKER_PACK_MINE,
                mineTabPackId,
            )
            .putString(
                KeyboardSettings.KEY_STICKER_PARENT,
                selectedParentId,
            )
            .putString(
                KeyboardSettings.KEY_STICKER_PACK, selectedPackId,
            )
            .apply()
    }

    /** Chọn chip nhóm phẳng (Ghim/Gần đây/Chó/Mèo/...):
     *  lưới gộp của nhóm hiện ngay, không hiện hàng bộ con. */
    private fun selectParent(parentId: String) {
        selectedParentId = parentId
        selectedPackId = null
        persistSelection()
        // Ấn chip bị cắt nửa ở mép: cuộn chip vừa chọn vào
        // trọn tầm nhìn (cache-hit cũng cuộn, vòng 2 v6.4).
        buildStickerChips(scrollSelectedIntoView = true)
        submitSelectedPack()
    }

    /** Chọn chip một bộ cụ thể trong cùng hàng phẳng. */
    private fun selectPack(pack: LocalPack, parentId: String) {
        selectedParentId = parentId
        selectedPackId = pack.id
        persistSelection()
        buildStickerChips(scrollSelectedIntoView = true)
        submitSelectedPack()
    }

    /**
     * Lưới của lựa chọn phẳng hiện tại (v6.4): Gần đây,
     * lưới gộp mọi bộ của nhóm/Ghim (khử trùng theo đường
     * dẫn, giữ thứ tự bộ ghim trước rồi thứ tự bộ), hoặc
     * một bộ cụ thể. Gom sticker giống nhau ở catalog/
     * dedupe giữ nguyên, import thủ công chỉ ở Của tôi vì
     * childrenOf nhóm chủ đề/Ghim chỉ lấy bộ có sẵn.
     */
    private fun itemsForSelection(
    ): List<StickerAdapter.Item> {
        buildCatalogIfNeeded()
        if (isRecentSelected()) return recentItems()
        val pack = selectedPack()
        if (pack != null) return pack.items
        val parentId = selectedParentId ?: return emptyList()
        val seen = HashSet<String>()
        val result = ArrayList<StickerAdapter.Item>()
        for (child in childrenOf(parentId)) {
            for (item in child.items) {
                if (seen.add(item.file.absolutePath)) {
                    result.add(item)
                }
            }
        }
        return result
    }

    /** Chuỗi trạng thái rỗng của lựa chọn hiện tại (Ghim
     *  chưa ghim bộ nào / Gần đây chưa gửi sticker nào),
     *  null khi lưới có sticker hoặc đang xem mục khác. */
    private fun selectionEmptyMessage(
        items: List<StickerAdapter.Item>,
    ): Int? = when {
        items.isNotEmpty() -> null
        isPinnedSelected() -> R.string.sticker_pinned_empty
        isRecentSelected() -> R.string.sticker_recent_empty
        else -> null
    }

    /** Lưới hiện tại theo chip phẳng; Ghim/Gần đây rỗng
     *  hiện trạng thái rõ thay vì lưới trống im lặng. */
    private fun submitSelectedPack() {
        val items = itemsForSelection()
        submitStickerItems(items, 0)
        val emptyMessage = selectionEmptyMessage(items)
        if (emptyMessage != null) {
            klipyStatus.text = getString(emptyMessage)
            klipyStatus.visibility = View.VISIBLE
        } else {
            setKlipyStatus(null)
        }
        packScrollPositions[currentPack] = 0 to 0
        if (::stickerGrid.isInitialized) {
            stickerGrid.scrollToPosition(0)
        }
    }

    /** Submit lưới lựa chọn phẳng giữ vị trí cuộn đã nhớ
     *  của tab (chuyển tab/nạp nền/dedupe xong), Ghim/Gần
     *  đây rỗng vẫn hiện trạng thái rõ. */
    private fun submitSelectionPreservingScroll(packId: String) {
        val items = itemsForSelection()
        submitStickerItems(
            items, packScrollPositions[packId]?.first ?: 0,
        )
        val emptyMessage = selectionEmptyMessage(items)
        if (emptyMessage != null) {
            klipyStatus.text = getString(emptyMessage)
            klipyStatus.visibility = View.VISIBLE
        } else if (currentPack == "bundled" ||
            currentPack == "mine"
        ) {
            setKlipyStatus(null)
        }
    }

    /** Lưới tab Sticker cho hâm nóng khi đang ở tab Của tôi:
     *  theo lựa chọn nhớ riêng của tab Sticker, không lấy
     *  bộ Của tôi đang chọn (v6.4 sửa cả chỗ hâm nóng cũ). */
    private fun filterBundledByGroup(
        items: List<StickerAdapter.Item>,
    ): List<StickerAdapter.Item> {
        buildCatalogIfNeeded()
        loadTabSelections()
        if (bundledTabParentId ==
            StickerGroups.RECENT_PARENT_ID
        ) {
            return recentItems()
        }
        val pack = catalogPacks.firstOrNull {
            it.id == bundledTabPackId &&
                StickerGroups.isAvailable(it.sources)
        }
        if (pack != null) return pack.items
        val parentId = bundledTabParentId ?: return emptyList()
        val seen = HashSet<String>()
        val result = ArrayList<StickerAdapter.Item>()
        for (child in childrenOf(parentId)) {
            for (item in child.items) {
                if (seen.add(item.file.absolutePath)) {
                    result.add(item)
                }
            }
        }
        return result
    }

    /** Lưới tab Của tôi cho hâm nóng: bộ nhớ riêng của tab
     *  Của tôi, chưa có thì bộ đầu tiên. */
    private fun filterMineByGroup(
        items: List<StickerAdapter.Item>,
    ): List<StickerAdapter.Item> {
        buildCatalogIfNeeded()
        loadTabSelections()
        val mine = childrenOf(StickerGroups.MINE_PARENT_ID)
        return (mine.firstOrNull { it.id == mineTabPackId }
            ?: mine.firstOrNull())?.items ?: emptyList()
    }

    /** Tập nhóm hiện diện cache cũ (v3.7) không còn dùng ở
     *  catalog hợp nhất; giữ hàm cho tương thích nội bộ. */
    private fun chipPresentGroups(
        kind: String,
        items: List<StickerAdapter.Item>,
        groupOfItem: (StickerAdapter.Item.FileItem) -> String?,
    ): Set<String> {
        chipPresentCacheByKind[kind]?.let { (cachedItems, present) ->
            if (cachedItems === items) return present
        }
        val present = items.mapNotNull { item ->
            (item as? StickerAdapter.Item.FileItem)
                ?.let(groupOfItem)?.ifEmpty { null }
        }.toSet()
        chipPresentCacheByKind[kind] = items to present
        return present
    }

    /**
     * Gắn lại hàng chip đã dựng cho [signature] nếu có (v3.7):
     * chuyển tab/nhóm chỉ reparent Button sẵn có thay vì tạo
     * mới. Cache giữ tối đa một hàng cho mỗi cấp chip.
     */
    private fun attachCachedChipRow(
        container: LinearLayout,
        signature: String,
    ): Boolean {
        val row = chipRowCache[signature] ?: return false
        container.removeAllViews()
        groupChipButtons.clear()
        groupChipButtons.addAll(row)
        for ((chip, _) in row) {
            (chip.parent as? ViewGroup)?.removeView(chip)
            container.addView(chip)
        }
        builtGroupSignature = signature
        return true
    }

    /** Lưu hàng chip vừa dựng, bỏ hàng cũ cùng tab (giữ
     *  hàng của tab kia để chuyển qua lại không dựng lại). */
    private fun rememberChipRow(signature: String) {
        val prefix = signature.substringBefore('|') + "|"
        chipRowCache.keys
            .filter { it.startsWith(prefix) && it != signature }
            .forEach { chipRowCache.remove(it) }
        chipRowCache[signature] = groupChipButtons.toList()
    }

    private fun makeChip(
        text: String,
        description: String,
        key: String,
        onClick: () -> Unit,
        onLongClick: (() -> Unit)? = null,
        iconFile: File? = null,
    ): Button {
        return Button(this).apply {
            this.text = text
            contentDescription = description
            // Chip phẳng v6.4 gọn hơn v6.3 nhưng chạm vẫn
            // cao 48dp: chữ 14sp, đệm ngang 10dp, lề 3+3dp
            // cách chip kề 6dp, rộng tối thiểu 56dp, icon
            // đại diện 24dp. Hàng một cấp cuộn ngang; Ghim
            // đầu tiên rồi Gần đây/nhóm, chip đang chọn cuộn vào
            // tầm nhìn sau khi dựng hàng.
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(PanelGeometry.CHIP_ROW_DP),
            ).apply { setMargins(dp(3), 0, dp(3), 0) }
            setPadding(dp(10), 0, dp(10), 0)
            compactButton(this)
            // Đặt SAU compactButton (tester v4.8): hàm đó
            // đặt minimumWidth = 0 nên đặt trước bị xóa,
            // chip ngắn "AI" chỉ còn ~44dp rộng < 48dp.
            minimumWidth = dp(PanelGeometry.CHIP_MIN_WIDTH_DP)
            // v6.3: icon sticker dai dien 30dp + ten ngan de
            // nhan bo bang hinh truoc khi doc chu. Thumbnail
            // dung co icon, khong decode full-size; GIF dong
            // van dong tren chip. Vong 2: chừa cho co dinh
            // bang placeholder trong suot cung bounds 30dp
            // ngay tu dau va icon ve fitCenter trong hop do
            // (FitCenterDrawable), chip khong nhay rong khi
            // icon tai xong va anh khong vuong khong meo.
            // Loi tai icon giu placeholder, chip chi con ten
            // nhung be rong khong doi.
            if (iconFile != null) {
                setPadding(dp(8), 0, dp(10), 0)
                compoundDrawablePadding = dp(5)
                val chip = this
                val iconPx = dp(PanelGeometry.CHIP_ICON_DP)
                fun chipPlaceholder(): Drawable =
                    ColorDrawable(Color.TRANSPARENT).apply {
                        setBounds(0, 0, iconPx, iconPx)
                    }
                chip.setCompoundDrawables(
                    chipPlaceholder(), null, null, null,
                )
                val target = object : CustomTarget<Drawable>(
                    iconPx, iconPx,
                ) {
                    override fun onResourceReady(
                        resource: Drawable,
                        transition: Transition<in Drawable>?,
                    ) {
                        val icon = FitCenterDrawable(
                            resource, iconPx,
                        ).apply {
                            setBounds(0, 0, iconPx, iconPx)
                        }
                        chip.setCompoundDrawables(
                            icon, null, null, null,
                        )
                    }

                    override fun onLoadFailed(
                        errorDrawable: Drawable?,
                    ) {
                        chip.setCompoundDrawables(
                            chipPlaceholder(), null, null, null,
                        )
                    }

                    override fun onLoadCleared(
                        placeholder: Drawable?,
                    ) {
                        chip.setCompoundDrawables(
                            chipPlaceholder(), null, null, null,
                        )
                    }
                }
                chipIconTargets.add(target)
                if (chipIconTargets.size > 240) {
                    chipIconTargets.subList(
                        0, chipIconTargets.size - 240,
                    ).clear()
                }
                Glide.with(chip)
                    .load(iconFile)
                    .fitCenter()
                    .override(iconPx, iconPx)
                    .transition(
                        DrawableTransitionOptions()
                            .dontTransition(),
                    )
                    .into(target)
            }
            setOnClickListener { v ->
                haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            }
            if (onLongClick != null) {
                setOnLongClickListener { v ->
                    haptic(v, HapticFeedbackConstants.LONG_PRESS)
                    onLongClick()
                    true
                }
            }
            tag = key
        }
    }

    private fun openMainActivity(extra: String) {
        try {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(extra, true),
            )
        } catch (e: Exception) {
            Toast.makeText(
                this, R.string.klipy_error, Toast.LENGTH_SHORT,
            ).show()
        }
    }

    /**
     * Hàng chip MỘT cấp phẳng v6.4 (user: "ấn vào chó,
     * hiện ra các loại sticker chó. phiền quá. bố cục lại
     * cho gọn gàng, dễ thao tác và nhanh gọn hơn"; bỏ nút
     * tìm kiếm vô dụng): tab Sticker một hàng cuộn ngang
     * Ghim (ĐẦU TIÊN, luôn hiện kể cả chưa ghim — v6.5
     * user: "ghim k còn ở đầu, rồi lòi ra nút xoá hết? chi
     * vậy ní", nên cũng bỏ hẳn chip Xóa hết khỏi hàng),
     * Gần đây, Mèo/Chó/Meme/Cute/Thú/AI, rồi từng bộ có
     * sẵn (ghim trước), cuối hàng + Tải thêm. Chọn chip
     * nhóm là lưới gộp sticker của
     * nhóm hiện ngay, chọn chip bộ là lưới bộ đó, không
     * còn cấp con/chip quay lại/chip tìm kiếm. Tab Của tôi
     * phẳng như cũ: bộ import/tự tạo (ghim trước) +
     * + Nhập sticker ở cuối, không chip tìm kiếm. Nhấn giữ
     * chip bộ vẫn ghim/bỏ ghim. Lưới luôn khớp chip đang
     * sáng nên mở panel gửi ngay, panel không nhảy cao.
     *
     * [scrollSelectedIntoView] chỉ bật ở đường user chủ ý
     * chọn/mở (selectParent/selectPack/showPack — mở lại
     * panel qua showStickers cũng vào showPack — và ghim/
     * bỏ ghim làm đổi thứ tự chip): chip đang chọn, kể cả
     * khi ấn chip bị cắt nửa ở mép hay mở lại panel với
     * hàng chip cache-hit, được cuộn vào trọn tầm nhìn.
     * Build nền (nạp cache/dedupe/gần đây/theme) để mặc
     * định false, không giật hàng chip khi user tự lướt.
     */
    private fun buildStickerChips(
        scrollSelectedIntoView: Boolean = false,
    ) {
        val container = groupChipsContainer ?: return
        buildCatalogIfNeeded()
        ensureSelection()
        if (isRecentSelected()) {
            // Prune trước khi tính dấu hiệu hàng chip để
            // số lượng/icon chip Gần đây đúng ngay.
            pruneRecentPaths()
        }
        val pinned = unifiedPinned()
        val parents = if (currentPack == "mine") {
            emptyList()
        } else {
            parentsPresent()
        }
        val packs = if (currentPack == "mine") {
            childrenOf(StickerGroups.MINE_PARENT_ID)
        } else {
            // Mọi bộ có sẵn trong cùng hàng phẳng, ghim
            // trước rồi thứ tự bộ/tên như childrenOf.
            catalogPacks.filter {
                StickerGroups.isAvailable(it.sources)
            }.sortedWith(
                compareBy<LocalPack> {
                    val index = pinned.indexOf(it.id)
                    if (index < 0) Int.MAX_VALUE else index
                }.thenBy { it.order }
                    .thenBy { it.label.lowercase() },
            )
        }
        // Signature cache hàng chip gồm pinned + recent +
        // tập nhóm/bộ: ghim đổi thứ tự/nhãn/icon, recent
        // đổi icon chip Gần đây.
        // KHÔNG gồm lựa chọn đang sáng: chọn chip khác chỉ
        // đổi style, dựng lại ~35 chip + tải lại icon mỗi
        // lần chạm là lag/nháy hàng chip (v6.4).
        val signature = "flat:" + currentPack + "|" +
            parents.joinToString(",") { it.id } + "|" +
            packs.joinToString(",") { "${it.id}:${it.items.size}" } +
            "|pin:" + pinned.joinToString(",") +
            "|recent:" + recentPaths().size + ":" +
            (recentPaths().firstOrNull() ?: "")
        if (signature == builtGroupSignature &&
            container.childCount > 0
        ) {
            // Cache-hit vẫn phải cuộn khi đường chọn/mở panel
            // yêu cầu: ấn chip cắt nửa/mở lại panel mà chỉ
            // đổi style thì chip sáng vẫn nằm ngoài tầm nhìn
            // (tester vòng 2 v6.4).
            styleStickerChips()
            if (scrollSelectedIntoView) {
                scrollSelectedChipIntoView()
            }
            return
        }
        if (attachCachedChipRow(container, signature)) {
            styleStickerChips()
            if (scrollSelectedIntoView) {
                scrollSelectedChipIntoView()
            }
            return
        }
        builtGroupSignature = signature
        container.removeAllViews()
        groupChipButtons.clear()
        fun addChip(chip: Button, key: String) {
            groupChipButtons.add(chip to key)
            container.addView(chip)
        }
        fun addPackChip(pack: LocalPack, parentId: String) {
            val isPinned = pack.id in pinned
            addChip(
                makeChip(
                    text = StickerGroups.chipLabel(
                        pack.id, pack.label, isPinned,
                        inPinnedParent = false,
                    ),
                    description = getString(
                        if (isPinned) {
                            R.string.sticker_group_chip_desc_pinned
                        } else {
                            R.string.sticker_group_chip_desc
                        },
                        pack.label, pack.items.size,
                    ),
                    key = "pack:${pack.id}",
                    onClick = { selectPack(pack, parentId) },
                    onLongClick = { togglePinnedPack(pack) },
                    iconFile = pack.items.firstOrNull()?.file,
                ),
                "pack:${pack.id}",
            )
        }
        if (currentPack == "mine") {
            for (pack in packs) {
                addPackChip(pack, StickerGroups.MINE_PARENT_ID)
            }
            addChip(
                makeChip(
                    getString(R.string.mine_import),
                    getString(R.string.mine_import),
                    "__import__",
                    onClick = {
                        openMainActivity("open_import")
                    },
                ),
                "__import__",
            )
        } else {
            for (parent in parents) {
                val children = childrenOf(parent.id)
                val count = if (parent.id ==
                    StickerGroups.RECENT_PARENT_ID
                ) {
                    recentPaths().size
                } else {
                    children.sumOf { it.items.size }
                }
                val repFile = if (parent.id ==
                    StickerGroups.RECENT_PARENT_ID
                ) {
                    recentPaths().firstOrNull()
                        ?.let { File(it) }
                        ?.takeIf { it.isFile }
                } else {
                    children.firstOrNull()?.items
                        ?.firstOrNull()?.file
                }
                addChip(
                    makeChip(
                        text = parent.chipLabel,
                        description = if (parent.id ==
                            StickerGroups.RECENT_PARENT_ID
                        ) {
                            getString(
                                R.string
                                    .sticker_recent_chip_desc,
                                count,
                            )
                        } else {
                            getString(
                                R.string
                                    .sticker_parent_chip_desc,
                                parent.fullLabel, count,
                            )
                        },
                        key = "parent:${parent.id}",
                        onClick = {
                            selectParent(parent.id)
                        },
                        iconFile = repFile,
                    ),
                    "parent:${parent.id}",
                )
            }
            for (pack in packs) {
                addPackChip(pack, pack.parentId)
            }
            addChip(
                makeChip(
                    getString(R.string.packs_chip),
                    getString(R.string.packs_chip),
                    "__packs__",
                    onClick = {
                        openMainActivity("open_packs")
                    },
                ),
                "__packs__",
            )
        }
        rememberChipRow(signature)
        styleStickerChips()
        if (scrollSelectedIntoView) {
            scrollSelectedChipIntoView()
        }
    }

    /** Chip đang chọn: chip bộ khi xem một bộ, chip nhóm
     *  khi xem lưới gộp/Gần đây (selectedPackId null). */
    private fun isChipSelected(key: String): Boolean = when {
        key.startsWith("pack:") ->
            key.removePrefix("pack:") == selectedPackId
        key.startsWith("parent:") ->
            selectedPackId == null &&
                key.removePrefix("parent:") == selectedParentId
        else -> false
    }

    /**
     * Hàng chip phẳng cuộn ngang: cuộn chip đang chọn vào
     * trọn tầm nhìn để user không phải tự lướt tìm mục
     * đang mở. Chỉ gọi qua buildStickerChips với cờ
     * scrollSelectedIntoView ở đường chọn chip/mở panel/
     * chuyển tab/ghim, không gọi ở build nền hay khi user
     * đang tự lướt (style/theme không cuộn). Chip đã trọn
     * trong tầm nhìn thì requestRectangleOnScreen không
     * cuộn thêm.
     */
    private fun scrollSelectedChipIntoView() {
        val selected = groupChipButtons.firstOrNull { (_, key) ->
            isChipSelected(key)
        }?.first ?: return
        selected.post {
            selected.requestRectangleOnScreen(
                Rect(0, 0, selected.width, selected.height),
                false,
            )
        }
    }

    private fun styleStickerChips() {
        val pal = settings.palette
        for ((chip, key) in groupChipButtons) {
            val selected = isChipSelected(key)
            chip.isSelected = selected
            val styleKey = selected to pal
            if (chip.tag == styleKey) continue
            chip.tag = styleKey
            chip.background = if (selected) {
                pillBackground(pal.accent, pal.accentPressed, 0, 5, 19)
            } else {
                pillBackground(pal.funcBg, pal.funcPressed, 0, 5, 19)
            }
            chip.setTextColor(
                if (selected) pal.onAccent else pal.funcText,
            )
        }
    }

    /** Tương thích các đường nạp cũ: cả hai tab dùng chung
     *  catalog hợp nhất v4.4. */
    private fun buildGroupChips(items: List<StickerAdapter.Item>) {
        buildStickerChips()
    }

    private fun buildMineChips(items: List<StickerAdapter.Item>) {
        buildStickerChips()
    }

    private fun styleGroupChips() = styleStickerChips()

    private fun styleMineChips() = styleStickerChips()

    // ---- Dedupe toàn bộ nguồn ở luồng nền (v4.4) ----

    private data class FingerprintEntry(
        val sha256: String,
        val width: Int,
        val height: Int,
        val animated: Boolean,
        val frameCount: Int,
        val delaySignature: String,
        val fingerprint: ByteArray?,
    )

    private fun dedupeCacheFile(): File =
        File(filesDir, "stickers/dedupe-cache-v44.bin")

    private fun fingerprintKey(file: File): ByteArray =
        MessageDigest.getInstance("MD5").digest(
            ("${file.absolutePath}|${file.length()}|" +
                "${file.lastModified()}").toByteArray(
                Charsets.UTF_8,
            ),
        )

    /** Đọc cache fingerprint/SHA đã tính lần trước: mở panel
     *  sau không hash/decode lại toàn bộ sticker. */
    private fun loadFingerprintCache(
    ): MutableMap<String, FingerprintEntry> {
        val result = mutableMapOf<String, FingerprintEntry>()
        val cacheFile = dedupeCacheFile()
        if (!cacheFile.isFile) return result
        try {
            java.io.DataInputStream(
                java.io.BufferedInputStream(cacheFile.inputStream()),
            ).use { input ->
                // Magic MLD6 (v4.5): fingerprint cắt hộp
                // alpha + xóa nền viền, cache MLD5 cũ bỏ,
                // tính lại một lần ở nền.
                if (input.readInt() != 0x4D4C4436) return result
                val count = input.readInt()
                if (count < 0 || count > 50000) return result
                repeat(count) {
                    val key = ByteArray(16)
                    input.readFully(key)
                    val sha = ByteArray(32)
                    input.readFully(sha)
                    val width = input.readInt()
                    val height = input.readInt()
                    val animated = input.readBoolean()
                    val frameCount = input.readInt()
                    val delaySignature = input.readUTF()
                    val fingerprint = ByteArray(
                        StickerDedupe.FINGERPRINT_BYTES,
                    )
                    input.readFully(fingerprint)
                    result[key.joinToString("") {
                        "%02x".format(it)
                    }] = FingerprintEntry(
                        sha.joinToString("") { "%02x".format(it) },
                        width, height, animated, frameCount,
                        delaySignature, fingerprint,
                    )
                }
            }
        } catch (e: Exception) {
            Log.w("MeowlishKeyboard", "dedupe cache read failed", e)
            result.clear()
        }
        return result
    }

    private fun saveFingerprintCache(
        cache: Map<String, FingerprintEntry>,
    ) {
        try {
            val cacheFile = dedupeCacheFile()
            cacheFile.parentFile?.mkdirs()
            val tmp = File(cacheFile.parentFile, "dedupe-cache.tmp")
            java.io.DataOutputStream(
                java.io.BufferedOutputStream(tmp.outputStream()),
            ).use { output ->
                output.writeInt(0x4D4C4436)
                val entries = cache.entries
                    .filter { it.value.fingerprint != null }
                    .take(30000)
                output.writeInt(entries.size)
                for ((key, entry) in entries) {
                    output.write(
                        key.chunked(2).map {
                            it.toInt(16).toByte()
                        }.toByteArray(),
                    )
                    output.write(
                        entry.sha256.chunked(2).map {
                            it.toInt(16).toByte()
                        }.toByteArray(),
                    )
                    output.writeInt(entry.width)
                    output.writeInt(entry.height)
                    output.writeBoolean(entry.animated)
                    output.writeInt(entry.frameCount)
                    output.writeUTF(entry.delaySignature)
                    output.write(entry.fingerprint!!)
                }
            }
            if (cacheFile.exists()) cacheFile.delete()
            if (!tmp.renameTo(cacheFile)) {
                tmp.copyTo(cacheFile, overwrite = true)
                tmp.delete()
            }
        } catch (e: Exception) {
            Log.w("MeowlishKeyboard", "dedupe cache save failed", e)
        }
    }

    /** SHA-256 + fingerprint 16x16 + kích thước một file,
     *  chạy ở luồng nền. Cờ động/số frame thật/chữ ký delay
     *  từ AnimatedImage.animationInfoFile theo nội dung file
     *  (GIF + WebP động + APNG, không đoán theo đuôi/MIME):
     *  bản động không bị dedupe coi là tĩnh, hai bản động
     *  gần trùng chỉ gộp khi cùng frame + delay. */
    /**
     * Chuẩn hóa bitmap cho fingerprint: flood nền đồng nhất
     * nối từ viền thành trong suốt (chỉ khi màu viền gần
     * đồng nhất, sticker nền cảnh thật giữ nguyên), rồi cắt
     * hộp alpha > 16. Trả bitmap mới hoặc chính [decoded]
     * khi không cần cắt.
     */
    private fun prepareFingerprintBitmap(decoded: Bitmap): Bitmap {
        val w = decoded.width
        val h = decoded.height
        if (w < 4 || h < 4) return decoded
        val pixels = IntArray(w * h)
        decoded.getPixels(pixels, 0, w, 0, 0, w, h)
        fun channel(argb: Int, shift: Int) =
            (argb shr shift) and 0xFF
        val corners = intArrayOf(
            pixels[0], pixels[w - 1],
            pixels[(h - 1) * w], pixels[h * w - 1],
        )
        val opaqueCorners = corners.filter {
            channel(it, 24) > 200
        }
        if (opaqueCorners.size >= 3) {
            val avg = IntArray(3) { c ->
                opaqueCorners.sumOf {
                    channel(it, 16 - c * 8)
                } / opaqueCorners.size
            }
            val uniform = opaqueCorners.all { argb ->
                (0..2).all { c ->
                    kotlin.math.abs(
                        channel(argb, 16 - c * 8) - avg[c],
                    ) <= 24
                }
            }
            if (uniform) {
                val seen = BooleanArray(w * h)
                val queue = ArrayDeque<Int>()
                fun offer(index: Int) {
                    if (seen[index]) return
                    val argb = pixels[index]
                    if (channel(argb, 24) <= 200) return
                    val near = (0..2).all { c ->
                        kotlin.math.abs(
                            channel(argb, 16 - c * 8) - avg[c],
                        ) <= 24
                    }
                    if (!near) return
                    seen[index] = true
                    queue.addLast(index)
                }
                for (x in 0 until w) {
                    offer(x)
                    offer((h - 1) * w + x)
                }
                for (y in 0 until h) {
                    offer(y * w)
                    offer(y * w + w - 1)
                }
                while (queue.isNotEmpty()) {
                    val index = queue.removeFirst()
                    pixels[index] = pixels[index] and 0x00FFFFFF
                    val x = index % w
                    val y = index / w
                    if (x > 0) offer(index - 1)
                    if (x < w - 1) offer(index + 1)
                    if (y > 0) offer(index - w)
                    if (y < h - 1) offer(index + w)
                }
            }
        }
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        for (y in 0 until h) {
            for (x in 0 until w) {
                if (channel(pixels[y * w + x], 24) > 16) {
                    if (x < minX) minX = x
                    if (y < minY) minY = y
                    if (x > maxX) maxX = x
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < 0) return decoded
        val work = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        work.setPixels(pixels, 0, w, 0, 0, w, h)
        if (minX == 0 && minY == 0 && maxX == w - 1 &&
            maxY == h - 1
        ) {
            return work
        }
        val cropped = Bitmap.createBitmap(
            work, minX, minY, maxX - minX + 1, maxY - minY + 1,
        )
        if (cropped !== work) work.recycle()
        return cropped
    }

    private fun computeFingerprint(file: File): FingerprintEntry {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        val sha = digest.digest()
            .joinToString("") { "%02x".format(it) }
        val bounds = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        val animation = AnimatedImage.animationInfoFile(file)
        var sample = 1
        while (width / (sample * 2) >= 32 &&
            height / (sample * 2) >= 32
        ) {
            sample *= 2
        }
        val decoded = try {
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                },
            )
        } catch (e: Exception) {
            null
        } ?: return FingerprintEntry(
            sha, width, height, animation.animated,
            animation.frameCount, animation.delaySignature,
            null,
        )
        // Fingerprint v4.5: xóa nền đồng nhất nối từ viền
        // (pose trùng nền trắng vs trong suốt vẫn gần), cắt
        // theo hộp alpha (khác cỡ/viền/cắt khung vẫn gần),
        // rồi mới thu 16x16 cho điểm masked.
        val prepared = prepareFingerprintBitmap(decoded)
        val scaled = Bitmap.createScaledBitmap(
            prepared, StickerDedupe.FINGERPRINT_SIZE,
            StickerDedupe.FINGERPRINT_SIZE, true,
        )
        val pixels = IntArray(
            StickerDedupe.FINGERPRINT_SIZE *
                StickerDedupe.FINGERPRINT_SIZE,
        )
        scaled.getPixels(
            pixels, 0, StickerDedupe.FINGERPRINT_SIZE, 0, 0,
            StickerDedupe.FINGERPRINT_SIZE,
            StickerDedupe.FINGERPRINT_SIZE,
        )
        if (scaled !== prepared) scaled.recycle()
        if (prepared !== decoded) prepared.recycle()
        decoded.recycle()
        return FingerprintEntry(
            sha, width, height, animation.animated,
            animation.frameCount, animation.delaySignature,
            StickerDedupe.fingerprintFromArgb(pixels),
        )
    }

    /**
     * Lên lịch dedupe nền cho catalog hiện tại: hash +
     * fingerprint mọi sticker đóng gói/tải thêm/import (tự
     * tạo giữ nguyên, không gộp mất sáng tạo của user), cache
     * theo đường dẫn+cỡ+mtime nên lần mở sau không quét lại.
     * Xong thì áp kết quả vào catalog và vẽ lại chip/lưới nếu
     * panel đang mở; file gốc không bị xóa.
     */
    private fun scheduleDedupe() {
        if (catalogDeduped || dedupeInFlight ||
            catalogPacks.isEmpty()
        ) {
            return
        }
        dedupeInFlight = true
        val packsSnapshot = catalogPacks
        val bundledRef = catalogBundledRef
        val mineRef = catalogMineRef
        Thread {
            try {
                val cache = loadFingerprintCache()
                var cacheDirty = false
                val candidates = mutableListOf<
                    StickerDedupe.Candidate>()
                for (pack in packsSnapshot) {
                    for (item in pack.items) {
                        val path = item.file.absolutePath
                        val source = when {
                            "/stickers/mine/" in path -> null
                            "/stickers/imported/" in path ->
                                "import" to 2
                            "/stickers/packs/" in path ->
                                "tai-them" to 1
                            else -> "dong-goi" to 0
                        } ?: continue
                        val key = fingerprintKey(item.file)
                            .joinToString("") { "%02x".format(it) }
                        var entry = cache[key]
                        if (entry == null) {
                            entry = computeFingerprint(item.file)
                            if (entry.fingerprint != null) {
                                cache[key] = entry
                                cacheDirty = true
                            }
                        }
                        candidates.add(
                            StickerDedupe.Candidate(
                                key = path,
                                packId = pack.id,
                                source = source.first,
                                sourceRank = source.second,
                                animated = entry.animated,
                                frameCount = entry.frameCount,
                                delaySignature =
                                    entry.delaySignature,
                                width = entry.width,
                                height = entry.height,
                                fileSize = item.file.length(),
                                sha256 = entry.sha256,
                                fingerprint = entry.fingerprint,
                            ),
                        )
                    }
                }
                if (cacheDirty) saveFingerprintCache(cache)
                val result = StickerDedupe.dedupe(candidates)
                Log.i(
                    "MeowlishKeyboard",
                    "dedupe v44 total=${candidates.size} " +
                        "exact=${result.exactMerged} " +
                        "near=${result.nearMerged} " +
                        "bySource=${result.mergedBySource}",
                )
                mainHandler.post {
                    dedupeInFlight = false
                    if (catalogBundledRef !== bundledRef ||
                        catalogMineRef !== mineRef
                    ) {
                        scheduleDedupe()
                        return@post
                    }
                    catalogPacks = packsSnapshot.mapNotNull { pack ->
                        val items = pack.items.filter { item ->
                            "/stickers/mine/" in
                                item.file.absolutePath ||
                                item.file.absolutePath in
                                result.keptKeys
                        }
                        if (items.isEmpty()) {
                            null
                        } else {
                            pack.copy(items = items)
                        }
                    }
                    dedupeMergedInto = result.mergedInto
                    catalogDeduped = true
                    ensureSelection()
                    if (::stickerPanel.isInitialized &&
                        stickerPanel.visibility == View.VISIBLE &&
                        (currentPack == "bundled" ||
                            currentPack == "mine")
                    ) {
                        buildStickerChips()
                        submitSelectionPreservingScroll(
                            currentPack,
                        )
                    }
                }
            } catch (e: Exception) {
                Log.w("MeowlishKeyboard", "dedupe v44 failed", e)
                dedupeInFlight = false
            }
        }.apply {
            name = "meowlish-dedupe-v44"
            isDaemon = true
            try {
                start()
            } catch (e: Throwable) {
                dedupeInFlight = false
            }
        }
    }

    // ================= Panel biểu cảm (v2.8, kiểu Gboard) =================

    private fun setupEmojiPanel() {
        emojiContainer = stickerPanel.findViewById(R.id.emoji_container)
        emojiCategoryRow = stickerPanel.findViewById(R.id.emoji_category_row)
        // Nút xóa emoji ghim cố định cuối hàng danh mục
        // (tester v4.8): nằm ngoài vùng cuộn ngang nên luôn
        // thấy/bấm được ngay, không phải cuộn hết 10 danh
        // mục mới tới nút xóa như bản đầu v4.8.
        emojiCategoryDeleteBtn =
            stickerPanel.findViewById(R.id.emoji_category_delete)
        emojiCategoryDeleteBtn?.let { btn ->
            compactButton(btn)
            btn.setOnClickListener { v ->
                haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
                deleteBeforeCursorGrapheme()
            }
        }
        emojiSectionTitle = stickerPanel.findViewById(R.id.emoji_section_title)
        emojiSuggestStatus =
            stickerPanel.findViewById(R.id.emoji_suggest_status)
        emojiSuggestContainer =
            stickerPanel.findViewById(R.id.emoji_suggest_container)
        emojiSuggestDivider =
            stickerPanel.findViewById(R.id.emoji_suggest_divider)
        emojiSuggestClose =
            stickerPanel.findViewById(R.id.emoji_suggest_close)
        emojiSuggestClose?.let { btn ->
            compactButton(btn)
            btn.setOnClickListener { v ->
                haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
                // Đóng dải gợi ý: hủy kết quả KLIPY đang bay để
                // không tự mở lại sau khi user đã đóng.
                emojiSuggestSeq++
                hideEmojiSuggestions()
            }
        }
        emojiGrid = stickerPanel.findViewById<RecyclerView>(R.id.emoji_grid)
            .apply {
                layoutManager = GridLayoutManager(
                    this@StickerKeyboardService,
                    PanelGeometry.EMOJI_COLUMNS,
                )
                setHasFixedSize(true)
                itemAnimator = null
                setItemViewCacheSize(24)
            }
        emojiAdapter = EmojiAdapter(
            emptyList(),
            palette = { settings.palette },
            cellHeightPx = dpFloat(
                PanelGeometry.emojiCellHeightDp(panelHeightDp()),
            ),
        ) { emoji ->
            onEmojiClicked(emoji)
        }
        emojiGrid?.adapter = emojiAdapter
        emojiSuggestGrid =
            stickerPanel.findViewById<RecyclerView>(R.id.emoji_suggest_grid)
                .apply {
                    layoutManager = LinearLayoutManager(
                        this@StickerKeyboardService,
                        LinearLayoutManager.HORIZONTAL, false,
                    )
                    setHasFixedSize(true)
                    itemAnimator = null
                    setItemViewCacheSize(8)
                }
        emojiSuggestAdapter = StickerAdapter(
            items = emptyList(),
            palette = { settings.palette },
            // Thumbnail dải gợi ý 58dp trong ô 64x64dp.
            thumbPx = dp(PanelGeometry.SUGGEST_THUMB_DP - 6),
            cellHeightPx = dp(PanelGeometry.SUGGEST_THUMB_DP),
            itemWidthPx = dp(PanelGeometry.SUGGEST_THUMB_DP),
            onClick = { item ->
                // Chỉ sticker chọn từ dải gợi ý emoji mới xóa
                // emoji kích hoạt sau khi gửi thành công; sticker
                // ở tab Sticker/Của tôi/KLIPY và chia sẻ nhấn giữ
                // không đụng chữ trong ô nhập.
                if (item is StickerAdapter.Item.FileItem) {
                    onStickerFileClicked(
                        item, fromEmojiSuggestion = true,
                    )
                } else if (item is StickerAdapter.Item.KlipyItem) {
                    onKlipyClicked(
                        item, fromEmojiSuggestion = true,
                    )
                }
            },
            onLongClick = { item ->
                showStickerPreview(
                    item, fromEmojiSuggestion = true,
                )
                true
            },
            onTouchDown = { item ->
                if (item is StickerAdapter.Item.FileItem) {
                    prioritizeGifPrewarm(item)
                }
            },
        )
        emojiSuggestGrid?.adapter = emojiSuggestAdapter
        buildEmojiCategories()
    }

    /**
     * Hàng danh mục biểu cảm (gần đây/mặt cười/người/...)
     * cuộn ngang; nút xóa ghim cố định cuối hàng ngoài vùng
     * cuộn (layout XML), chỉ đăng ký vào danh sách style
     * chung để pill/icon theo theme như danh mục.
     */
    private fun buildEmojiCategories() {
        val row = emojiCategoryRow ?: return
        row.removeAllViews()
        emojiCategoryButtons.clear()
        for (cat in EmojiCatalog.CATEGORIES) {
            val btn = Button(this).apply {
                text = cat.icon
                textSize = 20f
                contentDescription = cat.label
                // Mỗi mục 52x48dp dễ ấn v4.8, pill vẽ 38dp;
                // 10 danh mục cuộn ngang ở màn hẹp, nút xóa
                // ghim cố định cuối hàng không cuộn theo.
                layoutParams = LinearLayout.LayoutParams(
                    dp(PanelGeometry.CATEGORY_ITEM_WIDTH_DP),
                    dp(PanelGeometry.CATEGORY_ROW_DP),
                )
                setPadding(0, 0, 0, 0)
                compactButton(this)
                setOnClickListener { v ->
                    haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
                    showEmojiCategory(cat.id)
                }
            }
            emojiCategoryButtons.add(btn to cat.id)
            row.addView(btn)
        }
        emojiCategoryDeleteBtn?.let { delBtn ->
            emojiCategoryButtons.add(delBtn to "__del__")
        }
        styleEmojiCategories()
    }

    private fun styleEmojiCategories() {
        val pal = settings.palette
        for ((btn, id) in emojiCategoryButtons) {
            val selected = id == currentEmojiCategory
            btn.isSelected = selected
            // Danh mục chọn: pill funcBg gọn kiểu Gboard; chưa
            // chọn trong suốt, không hàng tròn to rời rạc.
            btn.background = if (selected) {
                pillBackground(pal.funcBg, pal.funcPressed, 3, 5, 19)
            } else {
                pillBackground(
                    Color.TRANSPARENT, pal.funcPressed, 3, 5, 19,
                )
            }
            btn.setTextColor(
                if (selected) pal.keyText else pal.mutedText,
            )
        }
    }

    /**
     * Dải gợi ý phủ đáy lưới emoji (overlay 80dp): lưới không bị
     * đẩy/co, đệm đáy lưới bằng chiều cao dải để hàng cuối vẫn
     * cuộn lên xem/chạm được. showGrid=false chỉ hiện dòng trạng
     * thái (vd gần đây trống) cao 49dp (hàng tiêu đề 48dp
     * chứa nút đóng 48x48dp).
     */
    private fun showEmojiSuggestStrip(status: String, showGrid: Boolean) {
        val container = emojiSuggestContainer ?: return
        emojiSuggestStatus?.text = status
        emojiSuggestStatus?.visibility = View.VISIBLE
        emojiSuggestGrid?.visibility =
            if (showGrid) View.VISIBLE else View.GONE
        val lp = container.layoutParams
        lp.height = if (showGrid) {
            dp(PanelGeometry.SUGGEST_STRIP_DP)
        } else {
            ViewGroup.LayoutParams.WRAP_CONTENT
        }
        container.layoutParams = lp
        container.visibility = View.VISIBLE
        emojiGrid?.setPadding(
            dp(6), 0, dp(6),
            if (showGrid) dp(PanelGeometry.SUGGEST_STRIP_DP)
            else dp(PanelGeometry.SUGGEST_STATUS_DP),
        )
    }

    private fun hideEmojiSuggestions() {
        // Đóng dải gợi ý/đổi danh mục: emoji đã chèn thành chữ
        // thường user muốn giữ, không còn là kích hoạt chờ xóa.
        pendingEmojiTrigger = null
        emojiSuggestContainer?.visibility = View.GONE
        emojiGrid?.setPadding(dp(6), 0, dp(6), 0)
    }

    private fun showEmojiCategory(categoryId: String) {
        currentEmojiCategory = categoryId
        val cat = EmojiCatalog.category(categoryId)
        emojiSectionTitle?.text = cat.label
        val items = if (categoryId == "recent") {
            EmojiCatalog.parseRecent(
                prefs.getString(KeyboardSettings.KEY_EMOJI_RECENT, null),
            )
        } else {
            cat.emojis
        }
        emojiAdapter?.submitItems(items)
        hideEmojiSuggestions()
        if (categoryId == "recent" && items.isEmpty()) {
            showEmojiSuggestStrip(
                "Chưa có biểu cảm gần đây — ấn một biểu cảm để dùng.",
                showGrid = false,
            )
        }
        emojiGrid?.scrollToPosition(0)
        styleEmojiCategories()
    }

    /** Ấn biểu cảm: chèn thật vào ô nhập, lưu gần đây, gợi ý sticker/GIF. */
    private fun onEmojiClicked(emoji: String) {
        // Emoji la entry ngoai duong phim: vao FIFO nhu phim,
        // flush pending inline trong than action, giu dung
        // thu tu phim -> emoji.
        runKeyAction(Unit) { onEmojiClickedNow(emoji) }
    }

    private fun onEmojiClickedNow(emoji: String) {
        flushPendingInOrder(inline = true)
        val ic = currentInputConnection ?: return
        val generation = inputGeneration
        // Vị trí con trỏ ngay sau emoji sắp chèn, tính trước khi
        // commit: không composing thì commit thay vùng chọn nên
        // con trỏ = đầu vùng chọn + độ dài emoji; đang composing
        // thì chốt âm tiết trước, con trỏ = đầu vùng composing +
        // chữ đã compose + emoji. Không biết chắc thì -1.
        commitComposing(learn = true)
        var cursorAfter = if (detEditor.expectedCursor >= 0) {
            detEditor.expectedCursor + emoji.length
        } else if (editorSelStart >= 0 &&
            editorSelStart == editorSelEnd
        ) {
            editorSelStart + emoji.length
        } else {
            -1
        }
        // Qua duong chung (TYPE_NULL phim cung/ACTION_MULTIPLE,
        // hau kiem nuot lang le); trigger xoa emoji chi ghi
        // khi chung minh emoji that su nam truoc con tro.
        commitTextOrKeyEvents(ic, emoji)
        val committed =
            safeTextBeforeCursor(ic, emoji.length) ==
                emoji
        if (committed) {
            // App báo vị trí thật qua ExtractedText và chữ ngay
            // trước con trỏ đúng emoji: tin vị trí thật hơn số
            // tính từ vùng chọn theo dõi (có thể trễ echo).
            val extracted = try {
                ic.getExtractedText(ExtractedTextRequest(), 0)
            } catch (e: Throwable) {
                null
            }
            // selectionStart tính trong đoạn trích, cộng
            // startOffset mới là vị trí tuyệt đối trong ô nhập
            // (app có thể trả đoạn trích một phần).
            val extractedCursor = extracted?.let {
                it.startOffset + it.selectionStart
            } ?: -1
            if (extracted != null &&
                extractedCursor >= emoji.length &&
                extracted.selectionStart == extracted.selectionEnd &&
                safeTextBeforeCursor(ic, emoji.length) == emoji
            ) {
                cursorAfter = extractedCursor
            }
            pendingEmojiTrigger = EmojiTrigger(
                emoji, generation, cursorAfter,
            )
        } else {
            pendingEmojiTrigger = null
        }
        val recent = EmojiCatalog.addRecent(
            EmojiCatalog.parseRecent(
                prefs.getString(KeyboardSettings.KEY_EMOJI_RECENT, null),
            ),
            emoji,
        )
        prefs.edit()
            .putString(
                KeyboardSettings.KEY_EMOJI_RECENT,
                EmojiCatalog.serializeRecent(recent),
            )
            .apply()
        if (currentEmojiCategory == "recent") {
            emojiAdapter?.submitItems(recent)
        }
        showEmojiSuggestions(emoji)
    }

    /**
     * Gửi sticker từ dải gợi ý emoji thành công: xóa đúng emoji
     * kích hoạt đã ghi, không xóa chữ khác (v3.9, ảnh user
     * 23:09 18/12). Chỉ gọi khi commitContent SENT; gửi lỗi/
     * rơi clipboard/chia sẻ không gọi nên emoji được giữ.
     * Kiểm trước khi xóa: cùng thế hệ ô nhập, biết chắc vị trí,
     * và nội dung đúng khoảng [cursorAfter-len, cursorAfter)
     * vẫn là đúng chuỗi emoji (kể cả emoji ZWJ/biến thể nhiều
     * đơn vị UTF-16). User đã sửa/xóa/dời chữ làm khoảng đó
     * không còn đúng emoji thì không xóa gì. Gõ thêm chữ sau
     * emoji vẫn xóa đúng khoảng emoji và giữ nguyên chữ sau,
     * con trỏ/vùng chọn được khôi phục lệch đúng độ dài emoji.
     */
    private fun deleteEmojiTrigger(trigger: EmojiTrigger?) {
        if (trigger == null) return
        if (trigger.generation != inputGeneration) return
        val len = trigger.emoji.length
        if (len == 0 || trigger.cursorAfter < len) return
        val ic = currentInputConnection ?: return
        if (composing.isNotEmpty()) return
        val start = trigger.cursorAfter - len
        safeBeginBatchEdit(ic)
        try {
            // Ca thường (ảnh user): con trỏ ngay sau emoji.
            if (editorSelStart == trigger.cursorAfter &&
                editorSelEnd == trigger.cursorAfter &&
                safeTextBeforeCursor(ic, len) ==
                trigger.emoji &&
                ic.deleteSurroundingText(len, 0)
            ) {
                editorSelStart = start
                editorSelEnd = start
                // Dong bo tang editor xac dinh: con tro/duoi
                // theo doi truot lui dung do dai emoji, echo
                // xoa khop chuyen doi da ghi.
                if (detEditor.expectedCursor ==
                    trigger.cursorAfter
                ) {
                    detEditor.noteExternalDelete(len)
                } else {
                    detEditor.noteCursorMoved()
                }
                if (pendingEmojiTrigger == trigger) {
                    pendingEmojiTrigger = null
                }
                return
            }
            // Con trỏ đã dời/gõ thêm chữ sau emoji: cần biết
            // vùng chọn hiện tại để khôi phục sau khi xóa.
            var selStart = editorSelStart
            var selEnd = editorSelEnd
            if (selStart < 0 || selEnd < selStart) {
                val extracted = try {
                    ic.getExtractedText(
                        ExtractedTextRequest(), 0,
                    )
                } catch (e: Throwable) {
                    null
                } ?: return
                selStart = extracted.startOffset +
                    extracted.selectionStart
                selEnd = extracted.startOffset +
                    extracted.selectionEnd
                if (selStart < 0 || selEnd < selStart) return
            }
            if (!ic.setSelection(start, trigger.cursorAfter)) {
                return
            }
            if (safeSelectedText(ic) !=
                trigger.emoji
            ) {
                // Khoảng đã ghi không còn là emoji kích hoạt:
                // khôi phục vùng chọn, không xóa chữ khác.
                ic.setSelection(selStart, selEnd)
                return
            }
            if (!ic.commitText("", 1)) {
                ic.setSelection(selStart, selEnd)
                return
            }
            val adjStart = when {
                selStart >= trigger.cursorAfter -> selStart - len
                selStart > start -> start
                else -> selStart
            }
            val adjEnd = when {
                selEnd >= trigger.cursorAfter -> selEnd - len
                selEnd > start -> start
                else -> selEnd
            }
            ic.setSelection(adjStart, adjEnd)
            editorSelStart = adjStart
            editorSelEnd = adjEnd
            // Chuoi setSelection/commit/setSelection ngoai duong
            // go: trang thai xac dinh ve chua biet, echo tiep
            // theo hoc lai vi tri da khoi phuc.
            detEditor.noteCursorMoved()
            if (pendingEmojiTrigger == trigger) {
                pendingEmojiTrigger = null
            }
        } finally {
            safeEndBatchEdit(ic)
        }
    }

    private fun deleteBeforeCursorGrapheme() {
        val ic = currentInputConnection ?: return
        if (composing.isNotEmpty()) {
            commitComposing()
            return
        }
        val before = safeTextBeforeCursor(ic, 16)
            ?: return
        if (before.isEmpty()) return
        val count = graphemeLengthBefore(before)
        if (count > 0) {
            executeDetOps(
                detEditor.deleteBefore(
                    count,
                    deletedDisplayLength = graphemeLengthBefore(
                        detEditor.nfc(before),
                    ),
                ),
            )
        }
    }

    /**
     * Gợi ý theo biểu cảm vừa ấn: sticker đóng gói lọc theo từ khóa
     * biểu cảm hiện ngay; có key KLIPY thì tìm thêm GIF/sticker
     * KLIPY theo truy vấn biểu cảm, không có key thì báo rõ trạng
     * thái thay vì im lặng.
     */
    private fun showEmojiSuggestions(emoji: String) {
        val seq = ++emojiSuggestSeq
        emojiSuggestItems = emptyList()
        val key = prefs.getString(KeyboardSettings.KEY_KLIPY_API_KEY, "")
            ?: ""
        showEmojiSuggestStrip(
            if (key.isBlank()) {
                "Sticker với $emoji • Thêm key KLIPY để có GIF"
            } else {
                "Sticker & GIF liên quan với $emoji"
            },
            showGrid = true,
        )
        val cached = bundledItemsCache
        if (cached != null) {
            submitEmojiStickerSuggestions(cached, emoji)
        } else {
            Thread {
                val items = loadStickerTabItems()
                bundledItemsCache = items
                mainHandler.post {
                    if (seq == emojiSuggestSeq) {
                        submitEmojiStickerSuggestions(items, emoji)
                    }
                }
            }.start()
        }
        if (key.isNotBlank()) {
            val query = EmojiCatalog.klipyQuery(emoji)
            Thread {
                val outcome = KlipyClient.searchWithStatus(key, query, 12)
                mainHandler.post {
                    if (seq != emojiSuggestSeq) return@post
                    if (outcome.results.isNotEmpty()) {
                        val current = emojiSuggestItems
                        emojiSuggestItems = current + outcome.results.map {
                            StickerAdapter.Item.KlipyItem(it)
                        }
                        emojiSuggestAdapter?.submitItems(emojiSuggestItems)
                        scheduleGifPrewarm(
                            emojiSuggestItems, 0,
                            count = 12, replace = false,
                        )
                    } else if (outcome.error == "invalid_key") {
                        emojiSuggestStatus?.text =
                            "Sticker liên quan với $emoji • Key KLIPY sai " +
                                "hoặc hết hạn, kiểm tra trong Cài đặt"
                    }
                }
            }.start()
        }
    }

    private var emojiSuggestItems: List<StickerAdapter.Item> = emptyList()

    private fun submitEmojiStickerSuggestions(
        items: List<StickerAdapter.Item>,
        emoji: String,
    ) {
        // Xen kẽ bộ tải thêm (packdl_) với đóng gói trước khi cắt
        // 24 ô (F1): items xếp đóng gói trước nên take(24) thẳng
        // thì bộ đã tải không bao giờ lọt gợi ý.
        // Xếp biểu cảm chính trước phụ (v3.9: 😋 anuong trước,
        // không để dethuong/cuoi lấn ô), ổn định trong từng hạng.
        // Gợi ý lấy từ catalog hợp nhất đã dedupe (v4.4) khi
        // đã dựng: Bubu/Mochi/AI import cũng gợi ý được và
        // không hiện trùng hai bản; chưa có catalog thì dùng
        // danh sách đóng gói/tải thêm như cũ.
        buildCatalogIfNeeded()
        val pool = if (catalogPacks.isNotEmpty()) {
            catalogPacks.flatMap { it.items }
        } else {
            items
        }
        val matched = pool.distinctBy {
            (it as? StickerAdapter.Item.FileItem)
                ?.file?.absolutePath
        }.filter { item ->
            item is StickerAdapter.Item.FileItem &&
                EmojiCatalog.matchesSticker(item.file.name, emoji)
        }.sortedBy { item ->
            EmojiCatalog.suggestionRank(
                (item as StickerAdapter.Item.FileItem).file.name,
                emoji,
            )
        }
        val related = EmojiCatalog.interleaveSuggestions(
            matched, 24,
        ) { item ->
            item is StickerAdapter.Item.FileItem &&
                item.file.name.startsWith("packdl_")
        }
        // KLIPY có thể đã về trước sticker đóng gói: giữ phần KLIPY.
        val klipyPart = emojiSuggestItems.filter {
            it is StickerAdapter.Item.KlipyItem
        }
        emojiSuggestItems = related + klipyPart
        emojiSuggestAdapter?.submitItems(emojiSuggestItems)
        // Dải gợi ý là đích chạm gần: hâm nóng GIF gợi ý ngay khi
        // hiện, xếp sau cửa sổ lưới nếu panel đang mở (v3.9).
        scheduleGifPrewarm(
            emojiSuggestItems, 0, count = 12, replace = false,
        )
        if (related.isEmpty()) {
            emojiSuggestStatus?.text =
                "Chưa có sticker khớp $emoji, thử tab Sticker " +
                    "hoặc KLIPY"
        }
    }

    private fun showPack(packId: String) {
        // Chuyển tab: nhớ vị trí cuộn tab cũ, tab mới khôi phục
        // vị trí của nó thay vì giữ nguyên offset của tab cũ rồi
        // bind/decode một màn hình giữa danh sách lạ (v3.7).
        val switching = packId != currentPack
        if (switching && currentPack != "emoji") {
            savePackScroll(currentPack)
        }
        if (switching &&
            (currentPack == "bundled" || currentPack == "mine")
        ) {
            // Lưu lựa chọn tab cũ vào ô riêng của nó trước khi
            // đổi tab, để quay lại khôi phục đúng bộ/nhóm.
            rememberTabSelection()
        }
        currentPack = packId
        // Chuyển tab là thao tác chủ ý: bỏ pause fling của tab cũ.
        try {
            Glide.with(this).resumeRequests()
        } catch (e: Exception) {
            // Glide chưa khởi tạo thì thôi.
        }
        updateTabs(packId)
        // Đổi tab thì rời chế độ gõ tìm (nếu đang gõ).
        if (imeMode == ImeMode.SEARCH) exitSearchMode()
        // v6.4: ô tìm kiếm chỉ còn ở tab KLIPY; tab Sticker/
        // Của tôi không nút tìm kiếm, chip phẳng một cấp.
        searchRow.visibility = if (packId == "klipy") {
            View.VISIBLE
        } else {
            View.GONE
        }
        groupChipsScroll?.visibility =
            if (packId == "bundled" || packId == "mine") {
                View.VISIBLE
            } else {
                View.GONE
            }
        emojiContainer?.visibility =
            if (packId == "emoji") View.VISIBLE else View.GONE
        // Credit KLIPY chỉ ở tab KLIPY, phủ góc lưới không tốn hàng.
        panelCreditView?.visibility =
            if (packId == "klipy") View.VISIBLE else View.GONE
        applyPanelGeometry()
        if (packId == "emoji") {
            stickerArea?.visibility = View.GONE
            setKlipyStatus(null)
            updateMineEmptyRow(null)
            showEmojiCategory(currentEmojiCategory)
            return
        }
        if (imeMode != ImeMode.SEARCH) {
            stickerArea?.visibility = View.VISIBLE
        }
        if (packId != "mine") updateMineEmptyRow(null)
        when (packId) {
            "klipy" -> {
                // KLIPY là file mạng, không hâm nóng local; bỏ hàng
                // đợi GIF lưới cũ để worker không chạy thừa.
                cancelGifPrewarm()
                stickerAdapter?.submitItems(
                    klipyResults.map { StickerAdapter.Item.KlipyItem(it) }
                )
                displayedStickerPack = "klipy"
                if (switching) restorePackScroll("klipy")
                val hasKey = !prefs.getString(KeyboardSettings.KEY_KLIPY_API_KEY, "").isNullOrBlank()
                when {
                    !hasKey -> setKlipyStatus(R.string.klipy_status_no_key)
                    klipyResults.isEmpty() -> setKlipyStatus(R.string.klipy_status_hint)
                    else -> setKlipyStatus(null)
                }
            }
            else -> {
                setKlipyStatus(null)
                // Tách nguồn v4.5: tab Sticker chỉ bộ có sẵn
                // (Ghim/Gần đây/chủ đề), tab Của tôi chỉ bộ
                // import/tự tạo — một bộ chỉ ở một tab. Cả hai
                // cache nạp nền, phần nào về trước hiện trước,
                // phần còn lại về dựng lại catalog (bộ gộp đủ
                // mọi nguồn, dedupe nền).
                if (switching) {
                    // Khôi phục lựa chọn riêng của tab mới:
                    // Sticker Mochi -> Của tôi Trứng -> về
                    // Sticker vẫn Mochi, không rơi Gần đây.
                    restoreTabSelection(packId)
                }
                buildCatalogIfNeeded()
                ensureSelection()
                // Mở panel (showStickers -> showPack) và chuyển
                // tab: cuộn chip đang chọn vào tầm nhìn kể cả
                // hàng chip cache-hit.
                buildStickerChips(scrollSelectedIntoView = true)
                submitSelectionPreservingScroll(packId)
                displayedStickerPack = packId
                if (switching) restorePackScroll(packId)
                updateMineEmptyRow(mineItemsCache)
                if (bundledItemsCache == null &&
                    !bundledLoadInFlight
                ) {
                    bundledLoadInFlight = true
                    val seq = ++packLoadSeq
                    Thread {
                        try {
                            val items = loadStickerTabItems()
                            bundledItemsCache = items
                            mainHandler.post {
                                if (seq == packLoadSeq &&
                                    (currentPack == "bundled" ||
                                        currentPack == "mine")
                                ) {
                                    buildStickerChips()
                                    submitSelectionPreservingScroll(
                                        currentPack,
                                    )
                                    displayedStickerPack =
                                        currentPack
                                }
                            }
                        } finally {
                            bundledLoadInFlight = false
                        }
                    }.start()
                }
                // Hiện cache Của tôi ngay, kiểm tra tươi ở nền
                // (nhập/xóa trong app hiện ở lần mở panel tới).
                refreshMineCacheAsync(preloadAfter = false)
            }
        }
        if (packId == "bundled" || packId == "mine") {
            scheduleWarmOtherTab()
        }
    }

    /**
     * Nhấn giữ sticker tự tạo: Chia sẻ hoặc Xóa (audit v2.5: bản cũ
     * không có cách xóa sticker tự tạo). Dialog gắn vào cửa sổ IME
     * bằng TYPE_APPLICATION_ATTACHED_DIALOG.
     */
    private fun showMineStickerOptions(item: StickerAdapter.Item.FileItem) {
        try {
            val dialog = AlertDialog.Builder(this)
                .setItems(
                    arrayOf(
                        getString(R.string.sticker_share_option),
                        getString(R.string.sticker_delete_option),
                    ),
                ) { _, which ->
                    if (which == 0) {
                        shareStickerFile(item)
                    } else {
                        deleteMineSticker(item)
                    }
                }
                .create()
            dialog.window?.setType(
                WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG,
            )
            // Gắn token cửa sổ IME để dialog hiện được từ service.
            window?.window?.attributes?.token?.let { token ->
                dialog.window?.attributes?.token = token
            }
            dialog.show()
        } catch (e: Exception) {
            Log.w("MeowlishKeyboard", "mine options dialog failed", e)
            shareStickerFile(item)
        }
    }


    /** Xoa sticker tu tao/import (dung chung dialog tuy
     *  chon cu va xem truoc lon v6.3). */
    private fun deleteMineSticker(item: StickerAdapter.Item.FileItem) {
        Thread {
            val deleted =
                StickerStore.deleteMySticker(this, item.file)
            mainHandler.post {
                if (deleted) {
                    mineItemsCache = null
                    mineCacheSignature = null
                    filteredMineCacheItems = null
                    filteredMineCache.clear()
                    Toast.makeText(
                        this,
                        R.string.sticker_deleted,
                        Toast.LENGTH_SHORT,
                    ).show()
                    if (currentPack == "mine") {
                        showPack("mine")
                    }
                } else {
                    Toast.makeText(
                        this,
                        R.string.klipy_error,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }.start()
    }

    /**
     * Xem truoc lon khi nhan giu sticker (v6.3, user: kho
     * nhin va chon): anh 220dp fitCenter khong cat cut,
     * GIF dong van dong, nut Gui gui ngay qua dung duong
     * cham gui (file/KLIPY, goi y emoji xoa trigger nhu
     * cu), Chia se/Xoa giu nguyen cho sticker file (xoa
     * chi bo tu tao/import nhu truoc), Dong/bam ngoai de
     * quay lai luoi khong gui. Cham thuong van gui ngay.
     */
    private fun showStickerPreview(
        item: StickerAdapter.Item,
        fromEmojiSuggestion: Boolean = false,
    ) {
        try {
            val pal = settings.palette
            val image = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    dp(PanelGeometry.PREVIEW_IMAGE_DP),
                    dp(PanelGeometry.PREVIEW_IMAGE_DP),
                ).apply { gravity = Gravity.CENTER_HORIZONTAL }
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = when (item) {
                    is StickerAdapter.Item.FileItem ->
                        item.displayName
                    is StickerAdapter.Item.KlipyItem -> "KLIPY"
                }
            }
            val request = when (item) {
                is StickerAdapter.Item.FileItem ->
                    Glide.with(image).load(item.file)
                        .signature(item.glideSignature)
                is StickerAdapter.Item.KlipyItem ->
                    Glide.with(image).load(item.result.thumbUrl)
            }
            request
                .override(
                    dp(PanelGeometry.PREVIEW_IMAGE_DP),
                    dp(PanelGeometry.PREVIEW_IMAGE_DP),
                )
                .transition(
                    DrawableTransitionOptions().dontTransition(),
                )
                .into(image)
            val name = TextView(this).apply {
                text = when (item) {
                    is StickerAdapter.Item.FileItem ->
                        item.displayName
                    is StickerAdapter.Item.KlipyItem -> "KLIPY"
                }
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(pal.mutedText)
                maxLines = 1
                ellipsize = android.text.TextUtils
                    .TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(8) }
            }
            // Nut preview gon (v6.3 vong 2): nhan ngan
            // Gui/Chia se/Xoa/Dong (mo ta day du o
            // contentDescription), 4 nut xep 2x2 thay vi
            // chen 4 nut nhan dai trong be ngang anh 220dp;
            // 2-3 nut mot hang. Moi nut van cham cao 48dp.
            val deletable = item is
                StickerAdapter.Item.FileItem &&
                ("/stickers/mine/" in item.file.absolutePath ||
                    "/stickers/imported/" in
                    item.file.absolutePath)
            val buttonCount = 2 +
                (if (item is StickerAdapter.Item.FileItem) {
                    1
                } else {
                    0
                }) + (if (deletable) 1 else 0)
            val buttonsPerRow = if (buttonCount > 3) 2 else 3
            val rows = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(12) }
            }
            val root = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(16), dp(16), dp(16))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(20).toFloat()
                    setColor(pal.panelBg)
                }
                addView(image)
                addView(name)
                addView(rows)
            }
            val dialog = AlertDialog.Builder(this)
                .setView(root)
                .create()
            var buttonIndex = 0
            var currentRow: LinearLayout? = null
            fun addButton(
                label: String,
                description: String,
                primary: Boolean,
                action: () -> Unit,
            ) {
                if (buttonIndex % buttonsPerRow == 0) {
                    currentRow = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams =
                            LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams
                                    .MATCH_PARENT,
                                dp(48),
                            ).apply {
                                if (buttonIndex > 0) {
                                    topMargin = dp(8)
                                }
                            }
                    }
                    rows.addView(currentRow)
                }
                buttonIndex++
                val btn = Button(this).apply {
                    text = label
                    contentDescription = description
                    textSize = 14f
                    setPadding(dp(8), 0, dp(8), 0)
                    layoutParams = LinearLayout.LayoutParams(
                        0, dp(48), 1f,
                    ).apply {
                        marginStart = dp(3)
                        marginEnd = dp(3)
                    }
                    compactButton(this)
                    background = pillBackground(
                        if (primary) pal.accent else pal.funcBg,
                        if (primary) {
                            pal.accentPressed
                        } else {
                            pal.funcPressed
                        },
                        0, 4, 20,
                    )
                    setTextColor(
                        if (primary) pal.onAccent else pal.funcText,
                    )
                    setOnClickListener { v ->
                        haptic(
                            v,
                            HapticFeedbackConstants.KEYBOARD_TAP,
                        )
                        dialog.dismiss()
                        action()
                    }
                }
                currentRow?.addView(btn)
            }
            addButton(
                getString(
                    R.string.sticker_preview_send_short,
                ),
                getString(R.string.sticker_preview_send),
                primary = true,
            ) {
                when (item) {
                    is StickerAdapter.Item.FileItem ->
                        onStickerFileClicked(
                            item, fromEmojiSuggestion,
                        )
                    is StickerAdapter.Item.KlipyItem ->
                        onKlipyClicked(
                            item, fromEmojiSuggestion,
                        )
                }
            }
            if (item is StickerAdapter.Item.FileItem) {
                addButton(
                    getString(
                        R.string.sticker_preview_share_short,
                    ),
                    getString(R.string.sticker_share_option),
                    primary = false,
                ) { shareStickerFile(item) }
                if (deletable) {
                    addButton(
                        getString(
                            R.string
                                .sticker_preview_delete_short,
                        ),
                        getString(
                            R.string.sticker_delete_option,
                        ),
                        primary = false,
                    ) { deleteMineSticker(item) }
                }
            }
            addButton(
                getString(R.string.sticker_preview_close),
                getString(R.string.sticker_preview_close),
                primary = false,
            ) { }
            dialog.window?.setType(
                WindowManager.LayoutParams
                    .TYPE_APPLICATION_ATTACHED_DIALOG,
            )
            window?.window?.attributes?.token?.let { token ->
                dialog.window?.attributes?.token = token
            }
            dialog.show()
        } catch (e: Exception) {
            Log.w("MeowlishKeyboard", "sticker preview failed", e)
            if (item is StickerAdapter.Item.FileItem) {
                shareStickerFile(item)
            }
        }
    }

    /** Mở thẳng trang lấy key KLIPY, khỏi phải tự Google. */
    private fun openKlipyPartner() {
        try {
            startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://partner.klipy.com"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            Toast.makeText(this, R.string.klipy_open_failed, Toast.LENGTH_LONG).show()
        }
    }

    private fun runKlipySearch() {
        panelSearchBtn?.text = getString(R.string.klipy_search)
        commitSearchComposing()
        val key = prefs.getString(KeyboardSettings.KEY_KLIPY_API_KEY, "") ?: ""
        if (key.isBlank()) {
            // Chưa có key: thoát chế độ gõ, hiện hướng dẫn ngay trong panel.
            // Toast thoáng qua dễ bị bỏ lỡ, user tưởng tìm không ra gì.
            if (imeMode == ImeMode.SEARCH) exitSearchMode()
            setKlipyStatus(R.string.klipy_status_no_key)
            return
        }
        val query = searchQuery.toString().trim()
        if (query.isEmpty()) {
            // Bấm Tìm khi query rỗng: phản hồi rõ + vào ô gõ tìm,
            // không im lặng như bản cũ (audit v2.5).
            setKlipyStatus(R.string.klipy_status_hint)
            if (imeMode != ImeMode.SEARCH) enterSearchMode()
            return
        }
        exitSearchMode()
        // Xóa kết quả cũ dưới dòng "Đang tìm…" và chống tìm chồng:
        // chỉ kết quả của lần tìm mới nhất được áp dụng.
        klipyResults = emptyList()
        stickerAdapter?.submitItems(emptyList())
        setKlipyStatus(R.string.klipy_status_searching)
        val seq = ++klipySearchSeq
        Thread {
            val outcome = KlipyClient.searchWithStatus(key, query)
            mainHandler.post {
                if (seq != klipySearchSeq) return@post
                klipyResults = outcome.results
                showPack("klipy")
                // Ghi đè trạng thái theo lý do thật (showPack không biết
                // vì sao kết quả rỗng).
                when (outcome.error) {
                    "invalid_key" -> setKlipyStatus(R.string.klipy_status_invalid)
                    "network" -> setKlipyStatus(R.string.klipy_status_network)
                    "empty" -> setKlipyStatus(R.string.klipy_status_empty)
                }
            }
        }.start()
    }

    // ================= Gửi sticker =================

    private fun onStickerFileClicked(
        item: StickerAdapter.Item.FileItem,
        fromEmojiSuggestion: Boolean = false,
    ) {
        runKeyAction(Unit) {
            onStickerFileClickedNow(item, fromEmojiSuggestion)
        }
    }

    private fun onStickerFileClickedNow(
        item: StickerAdapter.Item.FileItem,
        fromEmojiSuggestion: Boolean = false,
    ) {
        flushPendingInOrder(inline = true)
        val emojiTrigger = if (fromEmojiSuggestion) {
            pendingEmojiTrigger
        } else {
            null
        }
        val nowMs = SystemClock.elapsedRealtime()
        if (fileSendInFlight) return
        if (item.file.absolutePath == lastFileSendPath &&
            nowMs - lastFileSendAtMs < 600L
        ) return
        lastFileSendPath = item.file.absolutePath
        lastFileSendAtMs = nowMs
        val info = currentInputEditorInfo ?: run {
            Toast.makeText(
                this, R.string.sticker_send_failed, Toast.LENGTH_LONG,
            ).show()
            return
        }
        val targetPkg = info.packageName ?: ""
        val supported = EditorInfoCompat.getContentMimeTypes(info)
        val generation = inputGeneration
        fileSendInFlight = true
        // Chuẩn bị gửi (đọc file nhận diện động, decode/transcode
        // tĩnh) ở luồng nền: bản cũ chạy trên main thread làm khựng
        // panel (audit v2.5). Commit vẫn trên main thread.
        // Thread.start() trong try (tester v3.5): start lỗi
        // (OOM tạo thread) mà cờ đã bật thì mọi lần bấm sau im
        // lặng; bắt Throwable, reset cờ + toast rõ.
        try {
            Thread {
            val plan = try {
                prepareSendPlan(item.file, item.mimeType, targetPkg, supported)
            } catch (e: Throwable) {
                // Throwable chứ không chỉ Exception: OOM khi re-encode
                // GIF (Error) từng giết thread, cờ fileSendInFlight kẹt
                // true và mọi lần bấm sau im lặng (v3.5).
                Log.w("MeowlishKeyboard", "prepare sticker failed", e)
                null
            }
            mainHandler.post {
                fileSendInFlight = false
                if (plan == null) {
                    Toast.makeText(
                        this, R.string.sticker_send_failed,
                        Toast.LENGTH_LONG,
                    ).show()
                } else if (generation == inputGeneration) {
                    commitSendPlan(plan, item.file) {
                        deleteEmojiTrigger(emojiTrigger)
                    }
                } else {
                    // Đổi ô nhập lúc đang chuẩn bị: báo rõ thay vì
                    // nuốt lần bấm trong im lặng.
                    Toast.makeText(
                        this, R.string.sticker_send_failed,
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
            }.start()
        } catch (e: Throwable) {
            fileSendInFlight = false
            Log.w("MeowlishKeyboard", "start sticker thread failed", e)
            Toast.makeText(
                this, R.string.sticker_send_failed, Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun onKlipyClicked(
        item: StickerAdapter.Item.KlipyItem,
        fromEmojiSuggestion: Boolean = false,
    ) {
        val emojiTrigger = if (fromEmojiSuggestion) {
            pendingEmojiTrigger
        } else {
            null
        }
        // Bấm đúp trong lúc đang tải/gửi: bỏ qua, không gửi trùng 2 lần.
        if (klipySendInFlight) return
        klipySendInFlight = true
        // Toast/Thread.start nằm trong try: lỗi ở đây (trước khi thread
        // chạy) phải reset cờ, không kẹt mọi lần bấm KLIPY sau tới khi
        // service tạo lại (vòng sửa 3). Thread đã chạy thì finally ở
        // mainHandler.post reset như cũ — không reset ngay sau start().
        try {
            Toast.makeText(this, R.string.sticker_downloading, Toast.LENGTH_SHORT).show()
            val info = currentInputEditorInfo
            val targetPkg = info?.packageName ?: ""
            val supportedMimes = if (info == null) {
                null
            } else {
                EditorInfoCompat.getContentMimeTypes(info)
            }
            val generation = inputGeneration
            Thread {
                // Tải + chọn format + chuẩn bị transcode đều ở luồng
                // nền; main thread chỉ commit + toast.
                val prepared = try {
                    KlipyClient.prepareForSend(
                        this, item.result, targetPkg, supportedMimes,
                    )
                } catch (e: Throwable) {
                    Log.w("MeowlishKeyboard", "prepare klipy failed", e)
                    null
                }
                val plan = prepared?.let {
                    try {
                        prepareSendPlan(
                            it.file, it.mimeType, targetPkg, supportedMimes,
                        )
                    } catch (e: Throwable) {
                        Log.w("MeowlishKeyboard", "prepare klipy failed", e)
                        null
                    }
                }
                mainHandler.post {
                    try {
                        if (prepared == null || plan == null) {
                            Toast.makeText(this, R.string.klipy_error, Toast.LENGTH_SHORT).show()
                        } else if (generation == inputGeneration) {
                            if (prepared.staticFallback) {
                                // Chỉ còn bản tiny tĩnh dự phòng
                                // (bản động không sẵn sàng/app không
                                // nhận): báo rõ, không gửi tĩnh
                                // trong im lặng.
                                Toast.makeText(
                                    this,
                                    R.string.klipy_static_fallback,
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                            commitSendPlan(plan, prepared.file) {
                                deleteEmojiTrigger(emojiTrigger)
                            }
                        } else {
                            // Lệch generation lúc tải/chuẩn bị
                            // KLIPY (đổi ô nhập): báo rõ như đường
                            // sticker file, không nuốt lần bấm
                            // trong im lặng (tester v3.5).
                            Toast.makeText(
                                this, R.string.sticker_send_failed,
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                    } catch (e: Throwable) {
                        Log.w("MeowlishKeyboard", "klipy send failed", e)
                        Toast.makeText(this, R.string.klipy_error, Toast.LENGTH_SHORT).show()
                    } finally {
                        klipySendInFlight = false
                    }
                }
            }.start()
        } catch (e: Throwable) {
            // Kể cả Error lúc Toast/Thread.start: reset cờ,
            // không kẹt mọi lần bấm KLIPY sau (tester v3.5).
            klipySendInFlight = false
            Log.w("MeowlishKeyboard", "start klipy thread failed", e)
            try {
                Toast.makeText(this, R.string.klipy_error, Toast.LENGTH_SHORT).show()
            } catch (ignored: Throwable) {
                // Toast lỗi thì thôi, cờ đã reset là đủ.
            }
        }
    }

    private fun isMimeSupported(supported: Array<String>?, mimeType: String): Boolean {
        if (supported == null) return false
        val type = mimeType.substringBefore("/")
        // "*/*" = app nhận mọi loại (thiếu nó sticker động rơi clipboard).
        return supported.any {
            it == mimeType || it == "*/*" || it == "$type/*" || it == "image/*"
        }
    }

    /** Kế hoạch gửi đã chuẩn bị ở luồng nền: file/MIME chính +
     *  ứng viên commit theo thứ tự (đã transcode sẵn). */
    private data class SendPlan(
        val file: File,
        val mimeType: String,
        val animated: Boolean,
        val candidates: List<Pair<File, String>>,
        /** true khi bản động phải hạ tĩnh PNG vì app chỉ nhận
         *  tĩnh: commit xong báo toast rõ, không im lặng. */
        val staticFallback: Boolean = false,
        /** true khi hạ tĩnh vì bản động quá khổ >512 không
         *  re-encode được: toast riêng, không gửi nguyên. */
        val oversizeStaticFallback: Boolean = false,
    )

    /**
     * Chuẩn bị gửi sticker (CHẠY Ở LUỒNG NỀN — đọc file, decode,
     * transcode): nhận diện động/tĩnh bằng nội dung thật.
     * - Tĩnh: dáng <=512 trong suốt (Messenger vuông 512, GIF
     *   tĩnh sang PNG, bản >512 thu nhỏ); transcode thất bại mà
     *   bản gốc >512/không rõ cỡ thì trả null báo lỗi, không gửi
     *   nguyên bản to.
     * - GIF động (v3.4, lỗi user Telegram PC/điện thoại): thu
     *   cạnh dài về <=240 giữ frame/delay/loop/alpha thật
     *   (AnimatedGifResizer + cache), tách nền đục đồng nhất
     *   thành trong suốt; đã <=240 + trong suốt thì giữ nguyên
     *   byte gốc. App chat xếp GIF vào animation nên GIF 512
     *   phóng hết chiều ngang + bệt alpha trắng/đen, còn 240 cho
     *   bong bóng tương đương sticker tĩnh/sticker gốc. v4.2:
     *   resize 240 lỗi thì thử 160, vẫn lỗi thì gửi GIF GỐC
     *   động (to hơn nhưng còn chuyển động) — tuyệt đối không
     *   hạ tĩnh PNG đơ nền trắng như cũ.
     * - WebP động/APNG (v4.2): WhatsApp + WebP <=512 giữ gốc
     *   (sticker thật); mọi app khác chuyển thành GIF <=240
     *   trong suốt lặp vô hạn (AnimatedToGif tách frame +
     *   AnimatedGifResizer.encodeFrames) vì Telegram/
     *   Messenger/Zalo hiện WebP động/APNG thành 1 khung tĩnh
     *   to nền trắng/đen. Chuyển đổi lỗi thì gửi file động gốc,
     *   không hạ tĩnh.
     * - Thân sáng bị ăn thành lỗ trong suốt kín (v3.5, thỏ 7
     *   màu đen thân trên Telegram nền tối): sticker tĩnh/
     *   GIF tĩnh/WebP khung đầu qua StickerAlphaRepair trước
     *   mọi transcode, bản đã lấp là nguồn cho vuông hóa/
     *   WebP/PNG/Zalo/Messenger/clipboard/share; WebP động
     *   thân bị ăn được sửa mọi frame khi chuyển GIF (v4.2,
     *   không hạ tĩnh nữa; riêng WhatsApp giữ WebP sticker thì
     *   hạ tĩnh bản đã lấp + toast như cũ). GIF động sửa mọi
     *   frame trong AnimatedGifResizer. Sticker tĩnh nền đục
     *   đồng nhất (trắng/đen) cũng tách nền trong suốt (v4.2).
     *   Không lỗ/nền không đồng nhất thì giữ nguyên file gốc.
     * Ứng viên MIME theo MediaMime, file từng ứng viên chuẩn bị sẵn.
     */
    private fun prepareSendPlan(
        file: File,
        mimeType: String,
        targetPkg: String,
        supported: Array<String>?,
    ): SendPlan? {
        // GIF: một lần quét header/block nhẹ lấy động/tĩnh + kích
        // thước (v3.9 tốc độ). Đường cũ đọc toàn file 2 lần +
        // giải mã LZW kiểm cấu trúc mọi frame (mimeOfFile) trước
        // cả khi resize. File không phải GIF hoặc GIF >16MB rơi
        // về nhận diện cũ nguyên vẹn. MIME gửi theo nội dung thật,
        // không theo nhãn đuôi file/tham số (FileItem lệch nhãn
        // thì candidate từng sai, vòng sửa 2).
        val gifInfo = AnimatedImage.gifInfoFile(file)
        var animated: Boolean
        val contentMime: String
        val dims: Pair<Int, Int>?
        if (gifInfo != null) {
            animated = gifInfo.animated
            contentMime = "image/gif"
            dims = gifInfo.width to gifInfo.height
        } else {
            animated = AnimatedImage.isAnimatedFile(file)
            contentMime = AnimatedImage.mimeOfFile(file) ?: mimeType
            dims = AnimatedImage.dimensionsOfFile(file)
        }
        val isGif = contentMime == "image/gif"
        val maxDim = maxOf(dims?.first ?: 0, dims?.second ?: 0)
        val side = StickerSendPlanner.targetSidePx(targetPkg)

        var staticFallback = false
        var oversizeStaticFallback = false
        // Sửa thân sáng bị ăn (v3.5) trước mọi đường tĩnh:
        // bản PNG đã lấp thay nguồn cho vuông hóa/WebP/PNG/
        // resize bên dưới nên cache transcode tính theo file
        // đã sửa, không dính cache bản đen thân cũ. GIF động
        // sửa trong AnimatedGifResizer (mọi frame), không qua
        // khung đầu ở đây. WebP động thân bị ăn: hạ tĩnh bản
        // đã lấp + toast staticFallback, không gửi động đen
        // thân im lặng.
        var sourceFile = file
        var sourceMime = contentMime
        // v4.2: WebP/APNG động không qua khung đầu nữa (chuyển
        // GIF sửa mọi frame); chỉ tĩnh + WhatsApp WebP sticker
        // (giữ nguyên định dạng) mới sửa khung đầu ở đây.
        val repairFirstFrame = !animated ||
            (MediaMime.isWhatsApp(targetPkg) &&
                contentMime == "image/webp" &&
                maxDim in 1..StickerSendPlanner.STICKER_MAX_PX)
        if (repairFirstFrame) {
            repairedStaticSourceFile(file, contentMime)?.let {
                sourceFile = it
                sourceMime = "image/png"
                if (animated) {
                    animated = false
                    staticFallback = true
                }
            }
        }
        var sendFile = sourceFile
        var sendMime = sourceMime
        // v4.2: bản động gốc được phép vượt trần ứng viên khi
        // mọi đường thu nhỏ/chuyển đổi đều lỗi — động to còn
        // hơn tĩnh đơ nền trắng chiếm tin nhắn.
        var allowOversizeAnimated = false
        if (animated && isGif) {
            // GIF động mọi nguồn (import/bộ tải thêm/KLIPY/
            // clipboard/share): thu về <=240 giữ động + alpha +
            // loop vô hạn, cache hâm nóng theo nguồn.
            val compact = toCompactGifFile(file)
                ?: toCompactGifFile(file, 160)
            if (compact != null) {
                sendFile = compact
                sendMime = "image/gif"
            } else {
                // Resize lỗi (canvas quá khổ/OOM/file lạ): gửi
                // GIF gốc động, không hạ tĩnh PNG như cũ (đúng
                // lỗi user báo: ảnh tĩnh to nền trắng).
                sendFile = file
                sendMime = "image/gif"
                allowOversizeAnimated =
                    maxDim > StickerSendPlanner.GIF_MAX_PX ||
                        maxDim == 0
            }
        } else if (animated) {
            val keepWhatsAppWebP =
                MediaMime.isWhatsApp(targetPkg) &&
                    contentMime == "image/webp" &&
                    maxDim in 1..StickerSendPlanner.STICKER_MAX_PX &&
                    sourceFile == file
            if (!keepWhatsAppWebP) {
                // WebP động/APNG -> GIF <=240 (v4.2): Telegram/
                // Messenger/Zalo hiện WebP động thành 1 khung
                // tĩnh; GIF giữ chuyển động + trong suốt.
                val gif = toCompactGifFromAnimatedFile(
                    file, contentMime,
                )
                if (gif != null) {
                    sendFile = gif
                    sendMime = "image/gif"
                } else {
                    // Chuyển đổi lỗi: giữ file động gốc (app nào
                    // phát được vẫn động), không hạ tĩnh.
                    sendFile = file
                    sendMime = contentMime
                    allowOversizeAnimated = maxDim !in
                        1..StickerSendPlanner.animatedMaxPx(
                            contentMime,
                        )
                }
            }
        }
        if (!animated && !oversizeStaticFallback) {
            when {
                MediaMime.isMessenger(targetPkg) -> {
                    // Vuông 512; app không nhận WebP thì vuông thẳng
                    // PNG, không vuông WebP rồi transcode vòng.
                    val squareMime = if (
                        isMimeSupported(supported, "image/webp")
                    ) {
                        "image/webp"
                    } else {
                        "image/png"
                    }
                    val square = toSquareWebPFile(sourceFile, squareMime)
                    if (square != null) {
                        sendFile = square
                        sendMime = squareMime
                    } else if (maxDim !in
                        1..StickerSendPlanner.STICKER_MAX_PX
                    ) {
                        return null
                    }
                }
                isGif -> {
                    // GIF tĩnh ở MỌI app sang PNG trong suốt <=512
                    // (bản cũ chỉ Zalo/>512, app khác còn bệt đen).
                    val png = toResizedTransparentFile(
                        sourceFile, "image/png",
                    )
                    if (png != null) {
                        sendFile = png
                        sendMime = "image/png"
                    } else if (maxDim !in
                        1..StickerSendPlanner.STICKER_MAX_PX
                    ) {
                        return null
                    }
                }
                maxDim > StickerSendPlanner.STICKER_MAX_PX ||
                    maxDim == 0 -> {
                    // Zalo ưu tiên PNG (alpha chắc chắn), app khác WebP.
                    val targetMime = if (MediaMime.isZalo(targetPkg)) {
                        "image/png"
                    } else {
                        "image/webp"
                    }
                    val resized = toResizedTransparentFile(
                        sourceFile, targetMime,
                    )
                    if (resized != null) {
                        sendFile = resized
                        sendMime = targetMime
                    } else {
                        return null
                    }
                }
                sourceMime == "image/png" &&
                    isMimeSupported(supported, "image/webp") -> {
                    toWebPFile(sourceFile)?.let {
                        sendFile = it
                        sendMime = "image/webp"
                    }
                }
                contentMime == "image/jpeg" -> {
                    // JPG nhập (v3.0): đổi WebP dáng sticker khi app
                    // nhận, không thì PNG; app chỉ nhận JPG thì giữ
                    // nguyên file gốc.
                    val targetMime = when {
                        isMimeSupported(supported, "image/webp") ->
                            "image/webp"
                        isMimeSupported(supported, "image/png") ->
                            "image/png"
                        else -> null
                    }
                    if (targetMime == "image/webp") {
                        toWebPFile(sourceFile)?.let {
                            sendFile = it
                            sendMime = "image/webp"
                        }
                    } else if (targetMime == "image/png") {
                        toPngFile(sourceFile)?.let {
                            sendFile = it
                            sendMime = "image/png"
                        }
                    }
                }
            }
        }

        val candidateMimes = if (animated) {
            MediaMime.candidatesForAnimated(sendMime, targetPkg)
        } else {
            MediaMime.candidatesFor(sendMime, targetPkg)
        }
        val candidates = mutableListOf<Pair<File, String>>()
        // Cạnh dài đã biết khỏi đọc lại file ứng viên (v3.9): file
        // nguồn đã đo ở đầu hàm; bản compact GIF chắc chắn <=240
        // (toCompactGifFile đã kiểm chứng). File transcode khác
        // vẫn đo thật như cũ.
        val knownMaxDim = HashMap<String, Int>()
        if (maxDim > 0) knownMaxDim[file.absolutePath] = maxDim
        if (animated && sendMime == "image/gif" && sendFile != file) {
            knownMaxDim[sendFile.absolutePath] =
                StickerSendPlanner.GIF_MAX_PX
        }
        for (mime in candidateMimes) {
            if (!isMimeSupported(supported, mime)) continue
            val tryFile = fileForMime(sendFile, sendMime, mime) ?: continue
            // Ứng viên cũng phải trong trần theo MIME: GIF động
            // <=240 (bong bóng nhỏ), còn lại <=512.
            val tryMax = knownMaxDim[tryFile.absolutePath] ?: run {
                val tryDims = AnimatedImage.dimensionsOfFile(tryFile)
                maxOf(tryDims?.first ?: 0, tryDims?.second ?: 0)
            }
            val tryCap = if (animated) {
                StickerSendPlanner.animatedMaxPx(mime)
            } else {
                StickerSendPlanner.STICKER_MAX_PX
            }
            if (tryMax !in 1..tryCap &&
                !(allowOversizeAnimated && tryFile == sendFile)
            ) {
                continue
            }
            candidates.add(tryFile to mime)
        }
        // GIF tĩnh đã sang PNG mà app chỉ nhận GIF: thử file GIF gốc
        // cuối cùng thay vì rơi thẳng clipboard — chỉ khi gốc
        // <=240, không gửi GIF to nguyên bản thành bong bóng lớn,
        // và thân không bị ăn (sourceFile còn là gốc, v3.5: bản
        // đã sửa là PNG, không lọt lại GIF gốc đen thân).
        if (!animated && !oversizeStaticFallback && isGif &&
            sourceFile == file &&
            sendMime != "image/gif" &&
            maxDim in 1..StickerSendPlanner.GIF_MAX_PX &&
            isMimeSupported(supported, "image/gif")
        ) {
            candidates.add(file to "image/gif")
        }
        // v4.2: app đích không nhận MIME động nào thì KHÔNG
        // commit PNG tĩnh 512 đơ nền trắng nữa; candidates rỗng
        // để commitSendPlan copy chính file ĐỘNG (GIF <=240)
        // vào clipboard + toast dán vào khung chat — dán GIF
        // vào Telegram/Zalo vẫn động, nhỏ, trong suốt.
        return SendPlan(
            sendFile, sendMime, animated, candidates, staticFallback,
            oversizeStaticFallback,
        )
    }

    /**
     * Commit kế hoạch gửi trên main thread: thử ứng viên theo thứ
     * tự, tất cả thất bại thì copy chính file đã chọn vào clipboard
     * (sticker động vẫn là file động) + toast báo rõ.
     * Lưu ý trung thực: app nhận (Messenger/Zalo) quyết định hiện
     * dạng sticker hay ảnh — bàn phím gửi đúng file dáng sticker.
     */
    /**
     * Commit kế hoạch gửi. [recentSourceFile] là file sticker
     * gốc user vừa chọn (đóng gói/tải thêm/import/tự tạo/
     * KLIPY/gợi ý): gửi thật vào app đích hoặc copy clipboard
     * thành công thì ghi lên đầu Gần đây (v4.5); gửi lỗi hẳn
     * thì không ghi. Ảnh clipboard truyền null — không phải
     * sticker trong panel nên không vào Gần đây.
     */
    private fun commitSendPlan(
        plan: SendPlan,
        recentSourceFile: File? = null,
        onSent: (() -> Unit)? = null,
    ) {
        val ic = currentInputConnection
        val info = currentInputEditorInfo
        if (ic == null || info == null) {
            Toast.makeText(
                this, R.string.sticker_send_failed, Toast.LENGTH_LONG,
            ).show()
            return
        }
        var internalError = false
        for ((tryFile, mime) in plan.candidates) {
            val result = commitContentFile(ic, info, tryFile, mime)
            if (result == CommitResult.INTERNAL_ERROR) {
                internalError = true
            }
            if (result == CommitResult.SENT) {
                recentSourceFile?.let { recordRecentSticker(it) }
                // Chỉ gửi thật vào app đích mới chạy onSent
                // (xóa emoji kích hoạt gợi ý); rơi clipboard ở
                // dưới không chạy, emoji được giữ nguyên.
                onSent?.invoke()
                if (plan.staticFallback) {
                    Toast.makeText(
                        this,
                        if (plan.oversizeStaticFallback) {
                            R.string.sticker_animated_oversize_static
                        } else {
                            R.string.sticker_animated_static_fallback
                        },
                        Toast.LENGTH_LONG,
                    ).show()
                }
                return
            }
        }
        if (copyStickerToClipboard(plan.file, plan.mimeType)) {
            // Rơi clipboard vẫn là user vừa dùng sticker này:
            // ghi Gần đây để lần sau gửi lại nhanh.
            recentSourceFile?.let { recordRecentSticker(it) }
            Toast.makeText(
                this,
                if (plan.animated) {
                    R.string.sticker_animated_clipboard_fallback
                } else {
                    R.string.sticker_clipboard_fallback
                },
                Toast.LENGTH_LONG,
            ).show()
        } else {
            // Lỗi nội bộ (vd FileProvider thiếu root như gif-compact
            // v3.4) báo đúng là lỗi gửi, không đổ cho app đích
            // "không nhận sticker" làm user/maintainer lạc hướng.
            Toast.makeText(
                this,
                if (internalError) {
                    R.string.sticker_send_failed
                } else {
                    R.string.sticker_unsupported
                },
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    /** Kết quả commitContent: phân biệt app từ chối với lỗi nội bộ. */
    private enum class CommitResult { SENT, REJECTED, INTERNAL_ERROR }

    /**
     * Gửi 1 file bằng commitContent. INTERNAL_ERROR khi không tạo
     * được URI FileProvider (thiếu root trong file_paths.xml —
     * nguyên nhân gốc sticker động v3.4 gửi không được) hoặc
     * exception khác; REJECTED khi app đích trả false.
     */
    private fun commitContentFile(
        ic: android.view.inputmethod.InputConnection,
        info: EditorInfo,
        file: File,
        mimeType: String,
    ): CommitResult {
        return try {
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
            val contentInfo = InputContentInfoCompat(
                uri,
                ClipDescription("sticker", arrayOf(mimeType)),
                null,
            )
            if (InputConnectionCompat.commitContent(
                    ic, info, contentInfo,
                    InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION,
                    null,
                )
            ) {
                CommitResult.SENT
            } else {
                CommitResult.REJECTED
            }
        } catch (e: Throwable) {
            // Không nuốt exception im lặng (B3 audit v2.5 + v3.5:
            // thiếu FileProvider path từng bị nuốt thành
            // "app không nhận", sticker động chết không rõ lý do).
            Log.w("MeowlishKeyboard", "commitContent failed: $mimeType", e)
            CommitResult.INTERNAL_ERROR
        }
    }

    /**
     * Lấy file đúng định dạng cho MIME cần gửi:
     * - wasticker dùng chung file WebP (chỉ khác nhãn MIME).
     * - png từ webp: transcode sang PNG (khi app từ chối WebP).
     * - webp từ png: đổi sang WebP.
     * Trả về null khi không đổi được.
     */
    private fun fileForMime(file: File, fileMime: String, targetMime: String): File? {
        if (targetMime == fileMime) return file
        if (targetMime == MediaMime.WHATSAPP_STICKER && fileMime == "image/webp") return file
        if (targetMime == "image/png" && fileMime == "image/webp") return toPngFile(file)
        if (targetMime == "image/webp" && fileMime == "image/png") return toWebPFile(file)
        return null
    }

    /**
     * File cache transcode: tên gồm hash đường dẫn + độ dài + mốc
     * sửa của file nguồn — trùng basename khác pack/format không
     * lấy nhầm bản cũ, nguồn đổi thì tên đổi (audit v2.5).
     */
    private fun transcodeCacheFile(
        dirName: String,
        src: File,
        suffix: String,
        ext: String,
    ): File {
        val dir = File(cacheDir, dirName).apply { mkdirs() }
        val hash = (src.absolutePath.hashCode().toLong() and 0xFFFFFFFFL)
            .toString(16)
        return File(
            dir,
            src.nameWithoutExtension + "_" + hash + "_" +
                src.length() + "_" + src.lastModified() + suffix + "." + ext,
        )
    }

    /** Đổi PNG sang WebP (Telegram nhận dạng sticker), cache lại để khỏi đổi nhiều lần. */
    private fun toWebPFile(pngFile: File): File? {
        return try {
            val out = transcodeCacheFile("webp", pngFile, "", "webp")
            if (out.exists() && out.length() > 0) return out
            val bitmap = BitmapFactory.decodeFile(pngFile.absolutePath) ?: return null
            // WebP lossy cho nhẹ (dưới giới hạn sticker của app chat) thay vì
            // lossless (file to, app chat có thể hạ thành ảnh).
            FileOutputStream(out).use { stream ->
                bitmap.compress(Bitmap.CompressFormat.WEBP, 85, stream)
            }
            bitmap.recycle()
            out
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Vuông hóa sticker về [side]×[side], nền trong suốt
     * (Messenger bắt sticker vuông 512; hạ tĩnh bản động quá khổ
     * dùng 384 Zalo/512 app khác). Ảnh không vuông đặt giữa khung,
     * không cắt/méo; [upscale] false thì không phóng to file nhỏ
     * (chỉ đệm trong suốt). WebP ép ≤100KB quality 85→40, cache lại.
     */
    private fun toSquareWebPFile(
        srcFile: File,
        targetMime: String = "image/webp",
        side: Int = StickerSendPlanner.STICKER_MAX_PX,
        upscale: Boolean = true,
    ): File? {
        return try {
            val ext = if (targetMime == "image/png") "png" else "webp"
            val out = transcodeCacheFile(
                "square", srcFile, "_${side}_${if (upscale) 1 else 0}", ext,
            )
            if (out.exists() && out.length() > 0) return out
            val src = BitmapFactory.decodeFile(srcFile.absolutePath) ?: return null
            val square = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(square)
            var scale = side.toFloat() / maxOf(src.width, src.height)
            if (!upscale && scale > 1f) scale = 1f
            val w = maxOf(1, (src.width * scale).toInt())
            val h = maxOf(1, (src.height * scale).toInt())
            val dst = android.graphics.Rect((side - w) / 2, (side - h) / 2, (side + w) / 2, (side + h) / 2)
            canvas.drawBitmap(src, null, dst, null)
            var bytes = ByteArray(0)
            if (targetMime == "image/png") {
                val stream = java.io.ByteArrayOutputStream()
                square.compress(Bitmap.CompressFormat.PNG, 100, stream)
                bytes = stream.toByteArray()
            } else {
                var quality = 85
                while (quality >= 40) {
                    val stream = java.io.ByteArrayOutputStream()
                    square.compress(Bitmap.CompressFormat.WEBP, quality, stream)
                    bytes = stream.toByteArray()
                    if (bytes.size <= 100 * 1024) break
                    quality -= 15
                }
            }
            FileOutputStream(out).use { it.write(bytes) }
            src.recycle()
            square.recycle()
            out
        } catch (e: Exception) {
            null
        }
    }

    /** Đổi WebP sang PNG (khi app nhận từ chối WebP nhưng nhận PNG). */
    private fun toPngFile(webpFile: File): File? {
        return try {
            val out = transcodeCacheFile("png", webpFile, "", "png")
            if (out.exists() && out.length() > 0) return out
            val bitmap = BitmapFactory.decodeFile(webpFile.absolutePath) ?: return null
            FileOutputStream(out).use { stream ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            }
            bitmap.recycle()
            out
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Thu sticker tĩnh về cạnh dài <=512, giữ nền trong suốt, xuất
     * PNG (Zalo) hoặc WebP lossy (app khác). Decode có lấy mẫu
     * (inSampleSize) để ảnh gốc to không tốn bộ nhớ; cache theo tên
     * + mốc sửa file. Chỉ dùng cho ảnh tĩnh — ảnh động không đi qua
     * đây (Android không encode lại được WebP/GIF động).
     */
    private fun toResizedTransparentFile(
        srcFile: File,
        targetMime: String,
    ): File? {
        return try {
            val ext = if (targetMime == "image/png") "png" else "webp"
            val out = transcodeCacheFile("resized", srcFile, "_512", ext)
            if (out.exists() && out.length() > 0) {
                return out
            }
            val bounds = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(srcFile.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null
            }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) /
                (sample * 2) >= StickerSendPlanner.STICKER_MAX_PX
            ) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
            }
            val decoded = BitmapFactory.decodeFile(
                srcFile.absolutePath, options,
            ) ?: return null
            val scale = StickerSendPlanner.STICKER_MAX_PX.toFloat() /
                maxOf(decoded.width, decoded.height)
            val bitmap = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    decoded,
                    maxOf(1, (decoded.width * scale).toInt()),
                    maxOf(1, (decoded.height * scale).toInt()),
                    true,
                )
            } else {
                decoded
            }
            FileOutputStream(out).use { stream ->
                if (targetMime == "image/png") {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                } else {
                    bitmap.compress(Bitmap.CompressFormat.WEBP, 90, stream)
                }
            }
            if (bitmap !== decoded) bitmap.recycle()
            decoded.recycle()
            out
        } catch (e: Exception) {
            null
        }
    }

    /** File cache bản GIF gửi 240px của [srcFile]. */
    private fun compactGifCacheFile(
        srcFile: File,
        targetPx: Int = StickerSendPlanner.GIF_MAX_PX,
    ): File =
        transcodeCacheFile(
            "gif-compact", srcFile,
            // v42: đổi khóa cache để bỏ bản compact cũ có thể
            // loop hữu hạn/frame đầu trống/delay 0 (đơ/poster
            // trắng) — re-encode bản đã sửa loop vô hạn + xoay
            // frame đầu + sàn delay 20ms.
            "_${targetPx}_v42loop", "gif",
        )

    /** Cache compact dùng được: GIF động thật, cạnh dài <= đích.
     *  Một lần quét gifInfoFile (v3.9) thay dimensions+isAnimated
     *  đọc file hai lần như cũ. */
    private fun usableCompactGif(
        file: File,
        targetPx: Int = StickerSendPlanner.GIF_MAX_PX,
    ): Boolean {
        val info = AnimatedImage.gifInfoFile(file) ?: return false
        return info.animated &&
            maxOf(info.width, info.height) in 1..targetPx
    }

    /**
     * GIF động bản gửi nhỏ gọn <=240 (v3.4), cache theo hash đường
     * dẫn + độ dài + mốc sửa của nguồn (transcodeCacheFile) nên
     * mỗi sticker chỉ re-encode một lần ở luồng nền. Cache hỏng/
     * sai cỡ bị loại và tạo lại; ghi file tạm rồi đổi tên để cache
     * dở không bị dùng mãi. Trả null khi decode/encode lỗi hoặc
     * đầu ra không đạt kiểm chứng động + <=240.
     *
     * v3.9: hâm nóng nền và bấm gửi cùng một GIF thì chỉ một
     * luồng resize, luồng còn lại chờ chung kết quả (kể cả ca
     * unchanged trả file gốc) thay vì encode trùng tranh CPU làm
     * cả hai cùng chậm. Lỗi vẫn trả null để caller thử đích
     * 160 rồi gửi GIF gốc động (v4.2, không hạ tĩnh).
     */
    private fun toCompactGifFile(
        srcFile: File,
        targetPx: Int = StickerSendPlanner.GIF_MAX_PX,
    ): File? {
        val out = compactGifCacheFile(srcFile, targetPx)
        if (usableCompactGif(out, targetPx)) return out
        val key = out.absolutePath
        val myTask = CompactGifTask()
        val existing = gifCompactInFlight.putIfAbsent(key, myTask)
        if (existing != null) {
            try {
                existing.latch.await()
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return null
            }
            return existing.result
        }
        try {
            val result = computeCompactGifFile(srcFile, out, targetPx)
            myTask.result = result
            return result
        } finally {
            gifCompactInFlight.remove(key, myTask)
            myTask.latch.countDown()
        }
    }

    /** Resize + ghi cache compact; chỉ gọi khi đã giữ khóa dedupe. */
    private fun computeCompactGifFile(
        srcFile: File,
        out: File,
        targetPx: Int = StickerSendPlanner.GIF_MAX_PX,
    ): File? {
        return try {
            if (usableCompactGif(out, targetPx)) return out
            if (srcFile.length() > 16L * 1024 * 1024) return null
            val result = AnimatedGifResizer.resize(
                srcFile.readBytes(),
                targetPx,
            ) ?: return null
            if (result.unchanged) return srcFile
            val tmp = File(out.parentFile, out.name + ".tmp")
            FileOutputStream(tmp).use { it.write(result.bytes) }
            if (!usableCompactGif(tmp, targetPx)) {
                tmp.delete()
                return null
            }
            if (out.exists()) out.delete()
            if (tmp.renameTo(out)) {
                // tmp đã kiểm chứng, rename không đổi nội dung:
                // khỏi quét lại file đích như bản cũ (v3.9).
                out
            } else {
                tmp.copyTo(out, overwrite = true)
                val copiedLength = tmp.length()
                tmp.delete()
                if (out.length() == copiedLength &&
                    usableCompactGif(out, targetPx)
                ) {
                    out
                } else {
                    null
                }
            }
        } catch (e: Throwable) {
            // Kể cả OOM (Error) khi decode GIF nhiều frame: trả
            // null để prepareSendPlan thử 160/gửi gốc động,
            // không giết thread gửi làm kẹt cờ/im lặng (v3.5).
            Log.w("MeowlishKeyboard", "compact gif failed", e)
            null
        }
    }

    /**
     * WebP động/APNG -> GIF compact <=240 (v4.2): AnimatedToGif
     * tách frame thành ảnh tĩnh độc lập, BitmapFactory decode
     * từng frame, composite lên canvas đúng offset/disposal/
     * blend, AnimatedGifResizer.encodeFrames tách nền đục +
     * sửa thân + scale + loop vô hạn. Cache gif-compact cùng
     * khóa v42, hâm nóng/gửi lại không decode lại. Trả null khi
     * parse/decode/encode lỗi để caller giữ file động gốc.
     */
    private fun toCompactGifFromAnimatedFile(
        srcFile: File,
        contentMime: String,
    ): File? {
        val out = compactGifCacheFile(srcFile)
        if (usableCompactGif(out)) return out
        return try {
            if (srcFile.length() > 16L * 1024 * 1024) return null
            val animation = AnimatedToGif.extract(
                srcFile.readBytes(), contentMime,
            ) ?: return null
            val canvas = Bitmap.createBitmap(
                animation.width, animation.height,
                Bitmap.Config.ARGB_8888,
            )
            val canvas2d = android.graphics.Canvas(canvas)
            val paint = android.graphics.Paint().apply {
                isFilterBitmap = true
            }
            var previousSnapshot: Bitmap? = null
            var previousFrame: AnimatedToGif.Frame? = null
            val frames = ArrayList<AnimatedGifResizer.FrameInput>()
            for (frame in animation.frames) {
                // Disposal của frame TRƯỚC áp trước khi vẽ frame này.
                val prev = previousFrame
                if (prev != null) {
                    when (prev.disposeOp) {
                        1 -> {
                            val clearPaint =
                                android.graphics.Paint().apply {
                                    xfermode = android.graphics
                                        .PorterDuffXfermode(
                                            android.graphics
                                                .PorterDuff.Mode.CLEAR,
                                        )
                                }
                            canvas2d.drawRect(
                                prev.x.toFloat(), prev.y.toFloat(),
                                (prev.x + prev.width).toFloat(),
                                (prev.y + prev.height).toFloat(),
                                clearPaint,
                            )
                        }
                        2 -> {
                            previousSnapshot?.let { snapshot ->
                                canvas2d.drawBitmap(
                                    snapshot, 0f, 0f,
                                    android.graphics.Paint().apply {
                                        xfermode = android.graphics
                                            .PorterDuffXfermode(
                                                android.graphics
                                                    .PorterDuff.Mode.SRC,
                                            )
                                    },
                                )
                            }
                        }
                    }
                }
                if (frame.disposeOp == 2) {
                    previousSnapshot?.recycle()
                    previousSnapshot = canvas.copy(
                        Bitmap.Config.ARGB_8888, false,
                    )
                }
                val bitmap = BitmapFactory.decodeByteArray(
                    frame.imageBytes, 0, frame.imageBytes.size,
                ) ?: run {
                    canvas.recycle()
                    previousSnapshot?.recycle()
                    return null
                }
                if (frame.blendOp == 0) {
                    // Ghi đè: xóa vùng frame rồi vẽ (alpha frame
                    // thay thế alpha canvas, không trộn).
                    val clearPaint = android.graphics.Paint().apply {
                        xfermode = android.graphics
                            .PorterDuffXfermode(
                                android.graphics.PorterDuff.Mode.CLEAR,
                            )
                    }
                    canvas2d.drawRect(
                        frame.x.toFloat(), frame.y.toFloat(),
                        (frame.x + frame.width).toFloat(),
                        (frame.y + frame.height).toFloat(),
                        clearPaint,
                    )
                }
                canvas2d.drawBitmap(
                    bitmap, frame.x.toFloat(), frame.y.toFloat(),
                    paint,
                )
                bitmap.recycle()
                val pixels = IntArray(
                    animation.width * animation.height,
                )
                canvas.getPixels(
                    pixels, 0, animation.width, 0, 0,
                    animation.width, animation.height,
                )
                frames.add(
                    AnimatedGifResizer.FrameInput(
                        pixels, frame.delayMs,
                    ),
                )
                previousFrame = frame
            }
            canvas.recycle()
            previousSnapshot?.recycle()
            val result = AnimatedGifResizer.encodeFrames(
                frames, animation.width, animation.height,
                StickerSendPlanner.GIF_MAX_PX,
            ) ?: return null
            val tmp = File(out.parentFile, out.name + ".tmp")
            FileOutputStream(tmp).use { it.write(result.bytes) }
            if (!usableCompactGif(tmp)) {
                tmp.delete()
                return null
            }
            if (out.exists()) out.delete()
            if (tmp.renameTo(out)) {
                out
            } else {
                tmp.copyTo(out, overwrite = true)
                tmp.delete()
                if (usableCompactGif(out)) out else null
            }
        } catch (e: Throwable) {
            Log.w("MeowlishKeyboard", "animated to gif failed", e)
            null
        }
    }

    /**
     * Bản PNG đã lấp thân sáng bị ăn (v3.5) cho sticker tĩnh/
     * GIF tĩnh/WebP khung đầu, cache ở thư mục "png" đã khai
     * file_paths (không thêm cache dir mới — bài học
     * gif-compact v3.5). Trả null khi không có lỗ thân bị ăn
     * (caller giữ nguyên file gốc, không transcode thừa) hoặc
     * decode lỗi (gửi gốc còn hơn chặn gửi). Decode hạ mẫu
     * cạnh dài <=1024: đủ nét cho dáng sticker <=512 mà
     * không OOM với ảnh nhập lớn; bản đã sửa là nguồn cho
     * mọi transcode sau nên cache WebP/vuông/resize tính
     * theo file đã sửa, không dính bản đen thân cũ.
     */
    private fun repairedStaticSourceFile(
        srcFile: File,
        contentMime: String,
    ): File? {
        if (contentMime != "image/png" &&
            contentMime != "image/webp" &&
            contentMime != "image/gif" &&
            contentMime != "image/jpeg"
        ) {
            return null
        }
        return try {
            val out = transcodeCacheFile(
                // v42: thêm tách nền đục tĩnh, đổi khóa cache.
                "png", srcFile, "_repair_v42bg", "png",
            )
            if (out.exists() && out.length() > 0) return out
            val bounds = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(srcFile.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null
            }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) /
                (sample * 2) >= 1024
            ) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
            }
            val bitmap = BitmapFactory.decodeFile(
                srcFile.absolutePath, options,
            ) ?: return null
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(
                pixels, 0, bitmap.width, 0, 0,
                bitmap.width, bitmap.height,
            )
            val filled = StickerAlphaRepair.repair(
                pixels, bitmap.width, bitmap.height,
            )
            // v4.2 nền đục đồng nhất tĩnh (trắng/đen nguyên
            // khối): tách thành trong suốt như GIF động, không
            // gửi ảnh vuông nền trắng/đen to chiếm tin nhắn.
            val bgRemoved = if (filled <= 0) {
                StickerAlphaRepair.removeUniformBackground(
                    pixels, bitmap.width, bitmap.height,
                )
            } else {
                0
            }
            if (filled <= 0 && bgRemoved <= 0) {
                bitmap.recycle()
                return null
            }
            val repaired = Bitmap.createBitmap(
                pixels, bitmap.width, bitmap.height,
                Bitmap.Config.ARGB_8888,
            )
            bitmap.recycle()
            val tmp = File(out.parentFile, out.name + ".tmp")
            FileOutputStream(tmp).use { stream ->
                repaired.compress(Bitmap.CompressFormat.PNG, 100, stream)
            }
            repaired.recycle()
            if (out.exists()) out.delete()
            if (!tmp.renameTo(out)) {
                tmp.copyTo(out, overwrite = true)
                tmp.delete()
            }
            if (out.exists() && out.length() > 0) out else null
        } catch (e: Throwable) {
            Log.w("MeowlishKeyboard", "alpha repair failed", e)
            null
        }
    }

    /** Copy sticker vào clipboard để dán vào app không nhận commitContent. */
    private fun copyStickerToClipboard(file: File, mimeType: String): Boolean {
        return try {
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
            // Khai MIME thật trong ClipDescription thay vì để suy từ đuôi
            // file qua FileProvider (đuôi và nội dung có thể lệch nhau).
            val clip = ClipData(
                ClipDescription("sticker", arrayOf(mimeType)),
                ClipData.Item(uri),
            )
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(clip)
            true
        } catch (e: Throwable) {
            // Throwable: FileProvider/clipboard lỗi Error cũng
            // phải trả false để caller toast rõ, không giết
            // luồng gửi im lặng (tester v3.5).
            Log.w("MeowlishKeyboard", "copy sticker clipboard failed", e)
            false
        }
    }

    /**
     * Bấm giữ sticker: chia sẻ qua share sheet (dự phòng khi app
     * không nhận commitContent). Đi qua cùng prepareSendPlan ở
     * luồng nền nên GIF động chia sẻ cũng <=240 trong suốt, không
     * lọt bản gốc to qua đường share.
     */
    private fun shareStickerFile(item: StickerAdapter.Item.FileItem) {
        // Thread.start() trong try như đường gửi (tester
        // v3.5): start lỗi thì toast rõ, không im lặng.
        try {
            Thread {
            val plan = try {
                prepareSendPlan(
                    item.file, item.mimeType, "",
                    arrayOf("image/gif", "image/webp", "image/png"),
                )
            } catch (e: Throwable) {
                Log.w("MeowlishKeyboard", "prepare share failed", e)
                null
            }
            mainHandler.post {
                try {
                    // Chuẩn bị lỗi thì báo rõ, không chia sẻ lọt
                    // bản gốc to/đục nền qua đường dự phòng.
                    if (plan == null) {
                        Toast.makeText(
                            this, R.string.klipy_error,
                            Toast.LENGTH_SHORT,
                        ).show()
                        return@post
                    }
                    if (plan.staticFallback) {
                        // Hạ tĩnh qua share cũng báo rõ như gửi
                        // thẳng, không im lặng mất chuyển động.
                        Toast.makeText(
                            this,
                            if (plan.oversizeStaticFallback) {
                                R.string.sticker_animated_oversize_static
                            } else {
                                R.string.sticker_animated_static_fallback
                            },
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                    val shareFile = plan.file
                    val shareMime = plan.mimeType
                    val uri = FileProvider.getUriForFile(
                        this, "${packageName}.fileprovider", shareFile,
                    )
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = shareMime
                        putExtra(Intent.EXTRA_STREAM, uri)
                        // ClipData kèm URI (v4.2): một số app đích
                        // chỉ nhận quyền đọc qua ClipData của
                        // intent, thiếu nó share GIF thành lỗi/
                        // ảnh tĩnh không đọc được file.
                        clipData = ClipData(
                            ClipDescription(
                                "sticker", arrayOf(shareMime),
                            ),
                            ClipData.Item(uri),
                        )
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(
                        Intent.createChooser(
                            intent, getString(R.string.sticker_share),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } catch (e: Throwable) {
                    Log.w("MeowlishKeyboard", "share sticker failed", e)
                    Toast.makeText(
                        this, R.string.klipy_error, Toast.LENGTH_SHORT,
                    ).show()
                }
            }
            }.start()
        } catch (e: Throwable) {
            Log.w("MeowlishKeyboard", "start share thread failed", e)
            Toast.makeText(
                this, R.string.klipy_error, Toast.LENGTH_SHORT,
            ).show()
        }
    }
    // ================= Clipboard ảnh (v2.9 hoàn thiện) =================

    private fun clipboardImageDir(): File =
        File(filesDir, "clipboard-images").apply { mkdirs() }

    private fun clipboardImageFile(
        entry: ClipboardImageHistory.Entry,
    ): File = File(clipboardImageDir(), entry.fileName)

    /** Nạp siêu dữ liệu ảnh từ prefs (đồng bộ xóa/tắt từ app). */
    private fun clipboardImageHistory(): ClipboardImageHistory {
        val raw = prefs.getString(
            KeyboardSettings.KEY_CLIPBOARD_IMAGE_HISTORY, null,
        )
        val current = clipboardImageHistory
        if (current == null ||
            raw != current.serialize()
        ) {
            // Prefs khác bản bộ nhớ (app xóa/tắt, hoặc nạp đầu):
            // tin prefs, bỏ bản cũ — như ClipboardSyncState cho chữ.
            val loaded = ClipboardImageHistory.deserialize(raw)
            clipboardImageHistory = loaded
            return loaded
        }
        return current
    }

    private fun saveClipboardImageHistory() {
        val history = clipboardImageHistory ?: return
        prefs.edit().putString(
            KeyboardSettings.KEY_CLIPBOARD_IMAGE_HISTORY,
            history.serialize(),
        ).apply()
    }

    private fun deleteClipboardImageFiles(
        entries: List<ClipboardImageHistory.Entry>,
    ) {
        for (entry in entries) {
            try {
                clipboardImageFile(entry).delete()
            } catch (e: Exception) {
                // File đã mất thì thôi, siêu dữ liệu mới là nguồn thật.
            }
        }
    }

    /**
     * Lưu ảnh vừa copy vào lịch sử (luồng nền: đọc URI, hash,
     * ghi file). Trần 10 MB/ảnh; mime/kích thước theo nội dung
     * thật; trùng hash thì chỉ làm mới hạn, không ghi file mới.
     * captureCurrentClip đã cổng nhạy cảm/mật khẩu trước khi gọi.
     * Thử lần lượt mọi URI ứng viên (B3b/S2: confirmed trước +
     * fallback sau): URI đầu không phải ảnh/quá trần thì thử
     * URI kế, không che ảnh item sau. Mime chỉ theo cấu trúc
     * nội dung hoàn chỉnh (vòng 5 T5: header-only/cụt không
     * thành entry hỏng; cụt nhận diện được là lỗi thoáng qua để
     * passive đọc lại khi provider ghi xong, bytes rác sai cấu
     * trúc là lỗi cố định). Mọi URI hỏng cố định mà clip có
     * caption thì caption được cứu vào lịch sử chữ (T4).
     *
     * Hủy ghi theo từng mục (R3): Xóa tất cả (thế hệ xóa đổi)
     * hoặc xóa đúng ảnh này sau mốc deletedAfterSeq (vé thử lại
     * transient giữ mốc lần đọc đầu) thì không ghi và giữ dấu
     * đã-thấy. Xóa ảnh KHÁC không ảnh hưởng. Lịch sử đang tắt ở
     * post thì không ghi nhưng xóa dấu đã-thấy để bật lại
     * passive nạp clip hiện tại (S3).
     *
     * Vòng 5 T2/T3: copiedAtMs theo mốc capture (không phải mốc
     * post) nên ảnh đọc chậm không nhảy lên đầu trên ảnh copy
     * sau đọc nhanh; thế hệ tắt đã đổi kể từ capture mà clip
     * không còn là clip hiện tại thì post cũ bị hủy, ảnh trước
     * khi tắt không hồi sinh sau khi clip khác đã thay thế
     * (clip vẫn hiện tại thì tắt/bật vẫn ghi như S3). Capture
     * trùng lúc đang đọc không bị guard nuốt: copy lại thật
     * nâng refresh/mốc xóa/mốc thời gian của bản đang đọc.
     */
    private fun captureImageClip(
        uris: List<Uri>,
        refreshExisting: Boolean,
        clipKey: String,
        generation: Long,
        disableGeneration: Long,
        deletedAfterSeq: Long? = null,
        fallbackText: String? = null,
    ) {
        val capturedAtMs = System.currentTimeMillis()
        // Guard theo clip + hai thế hệ + mốc xóa ảnh mới nhất:
        // xóa tất cả/tắt/xóa một ảnh rồi copy lại cùng ảnh
        // trong lúc bản đọc cũ còn chạy vẫn được đọc bản mới;
        // bản cũ bị thế hệ/seq xóa chặn ở post (audit B4/R3).
        val deletedSnapshot =
            deletedImageSeqByHash.values.maxOrNull() ?: 0L
        val captureKey = clipKey + "|" + generation + "|" +
            disableGeneration + "|" + deletedSnapshot
        val state = ImageCaptureState(
            refreshExisting = refreshExisting,
            deletedAfterSeq = deletedAfterSeq ?: Long.MAX_VALUE,
            capturedAtMs = capturedAtMs,
        )
        synchronized(capturingImageKeys) {
            val inFlight = capturingImageKeys[captureKey]
            if (inFlight != null) {
                // T3: bản đọc đang chạy nhận nâng cấp của lần
                // capture trùng này thay vì nuốt mất. Copy thật
                // mới (deletedAfterSeq == null, không phải vé
                // thử lại) tính lại mốc xóa/thời gian từ lần
                // copy này; vé/passive chỉ nâng refresh.
                if (refreshExisting) {
                    inFlight.refreshExisting = true
                }
                if (deletedAfterSeq == null) {
                    inFlight.deletedAfterSeq = maxOf(
                        inFlight.deletedAfterSeq,
                        clipboardCaptureSeq,
                    )
                    inFlight.capturedAtMs = maxOf(
                        inFlight.capturedAtMs,
                        capturedAtMs,
                    )
                }
                return
            }
            capturingImageKeys[captureKey] = state
        }
        val captureSeq = ++clipboardCaptureSeq
        if (deletedAfterSeq == null) {
            state.deletedAfterSeq = captureSeq
        }
        latestImageCaptureClipKey = clipKey
        latestImageCaptureSeq = captureSeq
        Thread {
            var transientFailure = false
            var fixedFailure = false
            try {
                for (uri in uris) {
                    var oversize = false
                    val bytes = try {
                        contentResolver.openInputStream(uri)?.use {
                            val out =
                                java.io.ByteArrayOutputStream()
                            val buffer = ByteArray(8192)
                            var total = 0L
                            while (true) {
                                val n = it.read(buffer)
                                if (n < 0) break
                                total += n
                                if (total >
                                    ClipboardImageHistory
                                        .MAX_IMAGE_BYTES
                                ) {
                                    oversize = true
                                    break
                                }
                                out.write(buffer, 0, n)
                            }
                            if (oversize) null
                            else out.toByteArray()
                        }
                    } catch (e: Exception) {
                        transientFailure = true
                        continue
                    }
                    if (bytes == null) {
                        if (oversize) {
                            fixedFailure = true
                        } else {
                            transientFailure = true
                        }
                        continue
                    }
                    if (bytes.isEmpty()) {
                        transientFailure = true
                        continue
                    }
                    // Chỉ cấu trúc nội dung hoàn chỉnh quyết
                    // định (T5): header-only/cụt nhận diện được
                    // là transient để passive đọc lại khi file
                    // hoàn chỉnh; bytes rác sai cấu trúc là lỗi
                    // cố định của URI này, thử ứng viên kế.
                    val mime = AnimatedImage.mimeOf(bytes)
                    if (mime == null) {
                        if (AnimatedImage.isTruncatedImage(bytes)) {
                            transientFailure = true
                        } else {
                            fixedFailure = true
                        }
                        continue
                    }
                    val hash = MessageDigest
                        .getInstance("SHA-256")
                        .digest(bytes)
                        .joinToString("") { "%02x".format(it) }
                    val dims = AnimatedImage.dimensions(bytes)
                    mainHandler.post {
                        postCapturedImage(
                            bytes = bytes,
                            mime = mime,
                            hash = hash,
                            dims = dims,
                            clipKey = clipKey,
                            generation = generation,
                            disableGeneration =
                                disableGeneration,
                            captureSeq = captureSeq,
                            state = state,
                        )
                    }
                    // Đã có ứng viên đọc thành công: không thử
                    // URI còn lại, không coi là lỗi thoáng qua.
                    transientFailure = false
                    fixedFailure = false
                    return@Thread
                }
            } catch (e: Exception) {
                // Lỗi bất ngờ ngoài vòng đọc từng URI cũng là
                // transient: finally xử lý như đọc hỏng, không
                // mất ảnh im lặng/giữ lastSeen khóa passive.
                transientFailure = true
            } finally {
                synchronized(capturingImageKeys) {
                    if (capturingImageKeys[captureKey] === state) {
                        capturingImageKeys.remove(captureKey)
                    }
                }
                if (transientFailure) {
                    // Quyết định trên main thread (deletedImage
                    // SeqByHash/lastSeen/vé đều do main sửa):
                    // - Đã Xóa tất cả (thế hệ đổi): giữ dấu,
                    //   không gắn vé, không hồi sinh.
                    // - Có lần xóa ảnh sau mốc seq (S1): giữ
                    //   dấu + gắn vé thử lại với mốc cũ; passive
                    //   đọc lại, post kiểm hash thật nên xóa
                    //   đúng ảnh vẫn hủy, xóa ảnh khác vẫn ghi.
                    // - Không lần xóa nào: xóa dấu để passive
                    //   đọc lại + gắn vé chốt thế hệ (Xóa tất
                    //   cả sau đó vẫn chặn).
                    // Bản đọc đã bị capture mới cùng clip thay
                    // thế (copy lại) thì không đụng dấu/vé của
                    // bản mới.
                    mainHandler.post {
                        if (generation !=
                            clipboardGeneration() ||
                            lastSeenClipKey != clipKey ||
                            latestImageCaptureClipKey != clipKey ||
                            latestImageCaptureSeq != captureSeq
                        ) {
                            return@post
                        }
                        val deletedAfterCapture =
                            deletedImageSeqByHash.values
                                .any {
                                    it > state.deletedAfterSeq
                                }
                        if (!deletedAfterCapture) {
                            lastSeenClipKey = null
                            persistClipboardSyncState()
                        }
                        armPendingImageRetry(
                            clipKey,
                            state.deletedAfterSeq,
                            generation,
                            state.refreshExisting,
                        )
                    }
                } else if (fixedFailure && fallbackText != null) {
                    // T4: mọi URI hỏng cố định, cứu caption.
                    mainHandler.post {
                        rescueClipboardCaption(
                            fallbackText = fallbackText,
                            clipKey = clipKey,
                            generation = generation,
                            disableGeneration =
                                disableGeneration,
                            captureSeq = captureSeq,
                            state = state,
                        )
                    }
                }
            }
        }.start()
    }

    /**
     * Post ảnh đọc xong trên main thread. Thứ tự kiểm:
     * 1) Xóa tất cả/xóa đúng ảnh sau mốc seq: không ghi, giữ
     *    dấu đã-thấy để passive/tắt-bật không hồi sinh.
     * 2) Thế hệ tắt đã đổi mà clip không còn hiện tại (T2):
     *    không ghi, không đụng dấu/vé của clip hiện tại.
     * 3) Đang tắt và clip vẫn hiện tại: không ghi nhưng xóa
     *    dấu + vé chốt thế hệ để bật lại nạp (S3).
     * copiedAtMs = mốc capture (kẹp không vượt hiện tại khi
     * đồng hồ lùi), không lùi hạn entry đã refresh mới hơn.
     */
    private fun postCapturedImage(
        bytes: ByteArray,
        mime: String,
        hash: String,
        dims: Pair<Int, Int>?,
        clipKey: String,
        generation: Long,
        disableGeneration: Long,
        captureSeq: Long,
        state: ImageCaptureState,
    ) {
        val enabledNow = prefs.getBoolean(
            KeyboardSettings.KEY_CLIPBOARD_ENABLED,
            true,
        )
        val deletedSeq = deletedImageSeqByHash[hash]
        if (generation != clipboardGeneration() ||
            (deletedSeq != null &&
                deletedSeq > state.deletedAfterSeq)
        ) {
            return
        }
        if (disableGeneration != clipboardDisableGeneration() &&
            lastSeenClipKey != clipKey
        ) {
            return
        }
        if (!enabledNow) {
            if (lastSeenClipKey == clipKey &&
                latestImageCaptureSeq == captureSeq
            ) {
                lastSeenClipKey = null
                persistClipboardSyncState()
                armPendingImageRetry(
                    clipKey,
                    state.deletedAfterSeq,
                    generation,
                    state.refreshExisting,
                )
            }
            return
        }
        val history = clipboardImageHistory()
        val now = System.currentTimeMillis()
        val copiedAtMs = minOf(state.capturedAtMs, now)
        // Prune hết hạn theo hiện tại trước, xóa file của mọi
        // entry bị loại (kể cả đường existing, lỗi nhỏ vòng 5:
        // trước đây removed ở existing bị bỏ, file mồ côi).
        val removed = history.prune(now).toMutableList()
        val existing = history.findByHash(hash)
        if (existing != null) {
            if (state.refreshExisting &&
                existing.copiedAtMs < copiedAtMs
            ) {
                val addRemoved = history.add(
                    ClipboardImageHistory.Entry(
                        fileName = existing.fileName,
                        mimeType = mime,
                        sizeBytes = bytes.size.toLong(),
                        width = dims?.first ?: 0,
                        height = dims?.second ?: 0,
                        hash = hash,
                        pinned = false,
                        copiedAtMs = copiedAtMs,
                    ),
                    copiedAtMs,
                    refreshExisting = true,
                )
                if (addRemoved != null) removed += addRemoved
            }
            deleteClipboardImageFiles(
                removed.filter { it.fileName != existing.fileName },
            )
            saveClipboardImageHistory()
            if (pendingImageRetryClipKey == clipKey) {
                clearPendingImageRetry()
            }
            if (imeMode == ImeMode.CLIPBOARD) {
                refreshClipboardPanel()
            }
            return
        }
        val ext = when (mime) {
            "image/png" -> "png"
            "image/jpeg" -> "jpg"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            "image/bmp" -> "bmp"
            "image/heic" -> "heic"
            "image/heif" -> "heif"
            "image/avif" -> "avif"
            "image/tiff" -> "tiff"
            "image/x-icon" -> "ico"
            "image/jxl" -> "jxl"
            "image/svg+xml" -> "svg"
            else -> "img"
        }
        val fileName = "clip_${hash.take(24)}.$ext"
        val file = File(clipboardImageDir(), fileName)
        try {
            FileOutputStream(file).use {
                it.write(bytes)
            }
        } catch (e: Exception) {
            // Ghi file lỗi là transient (S1): chỉ xóa dấu
            // đã-thấy + gắn vé khi chưa Xóa tất cả/chưa xóa
            // đúng ảnh và bản đọc này vẫn là capture mới nhất.
            deleteClipboardImageFiles(removed)
            saveClipboardImageHistory()
            val deletedSeqNow = deletedImageSeqByHash[hash]
            if (lastSeenClipKey == clipKey &&
                latestImageCaptureSeq == captureSeq &&
                generation == clipboardGeneration() &&
                (deletedSeqNow == null ||
                    deletedSeqNow <= state.deletedAfterSeq)
            ) {
                lastSeenClipKey = null
                armPendingImageRetry(
                    clipKey,
                    state.deletedAfterSeq,
                    generation,
                    state.refreshExisting,
                )
                persistClipboardSyncState()
            }
            return
        }
        val addRemoved = history.add(
            ClipboardImageHistory.Entry(
                fileName = fileName,
                mimeType = mime,
                sizeBytes = bytes.size.toLong(),
                width = dims?.first ?: 0,
                height = dims?.second ?: 0,
                hash = hash,
                pinned = false,
                copiedAtMs = copiedAtMs,
            ),
            copiedAtMs,
            refreshExisting = state.refreshExisting,
        )
        if (addRemoved == null) {
            file.delete()
            deleteClipboardImageFiles(removed)
            saveClipboardImageHistory()
            return
        }
        removed += addRemoved
        deleteClipboardImageFiles(
            removed.filter { it.fileName != fileName },
        )
        saveClipboardImageHistory()
        if (pendingImageRetryClipKey == clipKey) {
            clearPendingImageRetry()
        }
        if (imeMode == ImeMode.CLIPBOARD) {
            refreshClipboardPanel()
        }
    }

    /**
     * Cứu caption khi mọi URI ảnh hỏng cố định (T4). Cùng cổng
     * thế hệ Xóa tất cả/tắt như post ảnh; mốc thời gian theo
     * capture, không lùi hạn đoạn chữ đã refresh mới hơn.
     * Đang tắt thì gắn vé để bật lại đọc lại clip (ảnh vẫn hỏng
     * cố định thì caption cứu lúc đó), không lưu khi còn tắt.
     */
    private fun rescueClipboardCaption(
        fallbackText: String,
        clipKey: String,
        generation: Long,
        disableGeneration: Long,
        captureSeq: Long,
        state: ImageCaptureState,
    ) {
        if (generation != clipboardGeneration()) return
        if (disableGeneration != clipboardDisableGeneration() &&
            lastSeenClipKey != clipKey
        ) {
            return
        }
        val enabledNow = prefs.getBoolean(
            KeyboardSettings.KEY_CLIPBOARD_ENABLED,
            true,
        )
        if (!enabledNow) {
            if (lastSeenClipKey == clipKey &&
                latestImageCaptureSeq == captureSeq
            ) {
                lastSeenClipKey = null
                persistClipboardSyncState()
                armPendingImageRetry(
                    clipKey,
                    state.deletedAfterSeq,
                    generation,
                    state.refreshExisting,
                )
            }
            return
        }
        val now = System.currentTimeMillis()
        val copiedAtMs = minOf(state.capturedAtMs, now)
        val history = clipboardHistory()
        val existing = history.entries(now)
            .firstOrNull { it.text == fallbackText }
        val changed = if (existing != null &&
            existing.copiedAtMs >= copiedAtMs
        ) {
            false
        } else {
            history.add(
                fallbackText,
                copiedAtMs,
                refreshExisting = state.refreshExisting,
            )
        }
        if (changed) saveClipboardHistory()
        if (pendingImageRetryClipKey == clipKey) {
            clearPendingImageRetry()
        }
        clipHasTextCache = null
        if (imeMode == ImeMode.CLIPBOARD) {
            refreshClipboardPanel()
        } else if (imeMode == ImeMode.TEXT) {
            refreshSuggestions()
        }
    }

    /**
     * Chạm ảnh clipboard: gửi vào app đích theo contentMimeTypes
     * (commitContent như sticker). App không nhận mime ảnh đó thì
     * thử PNG tĩnh (nếu app nhận PNG), cuối cùng copy ảnh vào
     * clipboard hệ thống + toast rõ — không im lặng. Giới hạn:
     * app đích quyết định hiện ảnh/sticker; ô chỉ nhận chữ thì
     * không dán được ảnh (đường clipboard là dự phòng thật).
     */
    private fun pasteClipboardImage(
        entry: ClipboardImageHistory.Entry,
    ) {
        if (!entry.pinned &&
            System.currentTimeMillis() - entry.copiedAtMs >=
            ClipboardImageHistory.EXPIRY_MS
        ) {
            Toast.makeText(
                this, R.string.clipboard_image_expired,
                Toast.LENGTH_SHORT,
            ).show()
            refreshClipboardPanel()
            return
        }
        clipboardPanel?.let {
            haptic(it, HapticFeedbackConstants.KEYBOARD_TAP)
        }
        val ic = currentInputConnection
        val info = currentInputEditorInfo
        val file = clipboardImageFile(entry)
        if (ic == null || info == null || !file.exists()) {
            Toast.makeText(
                this, R.string.sticker_send_failed, Toast.LENGTH_LONG,
            ).show()
            refreshClipboardPanel()
            return
        }
        val supported = EditorInfoCompat.getContentMimeTypes(info)
        commitComposing(learn = true)
        // v4.2: ảnh clipboard ĐỘNG (GIF/WebP/APNG copy từ app
        // khác) đi cùng đường sticker: GIF thu 240 trong suốt
        // loop vô hạn, WebP/APNG chuyển GIF — không commit
        // nguyên bản to/đục/1 khung như cũ.
        if (AnimatedImage.isAnimatedFile(file)) {
            val targetPkg = info.packageName ?: ""
            val generation = inputGeneration
            try {
                Thread {
                    val plan = try {
                        prepareSendPlan(
                            file, entry.mimeType, targetPkg,
                            supported,
                        )
                    } catch (e: Throwable) {
                        Log.w(
                            "MeowlishKeyboard",
                            "prepare clipboard animated failed", e,
                        )
                        null
                    }
                    mainHandler.post {
                        if (plan != null &&
                            generation == inputGeneration
                        ) {
                            commitSendPlan(plan)
                            showKeyboard()
                        } else if (copyStickerToClipboard(
                                file, entry.mimeType,
                            )
                        ) {
                            Toast.makeText(
                                this,
                                R.string
                                    .clipboard_image_unsupported,
                                Toast.LENGTH_LONG,
                            ).show()
                        } else {
                            Toast.makeText(
                                this,
                                R.string.sticker_send_failed,
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                    }
                }.start()
            } catch (e: Throwable) {
                Log.w(
                    "MeowlishKeyboard",
                    "start clipboard animated thread failed", e,
                )
                Toast.makeText(
                    this, R.string.sticker_send_failed,
                    Toast.LENGTH_LONG,
                ).show()
            }
            return
        }
        if (isMimeSupported(supported, entry.mimeType) &&
            commitContentFile(ic, info, file, entry.mimeType) ==
            CommitResult.SENT
        ) {
            showKeyboard()
            return
        }
        // App chỉ nhận PNG mà ảnh là jpeg/webp tĩnh: transcode nền.
        if (entry.mimeType != "image/png" &&
            isMimeSupported(supported, "image/png") &&
            !AnimatedImage.isAnimatedFile(file)
        ) {
            Thread {
                val png = toPngFile(file)
                mainHandler.post {
                    val ic2 = currentInputConnection
                    val info2 = currentInputEditorInfo
                    if (png != null && ic2 != null && info2 != null &&
                        commitContentFile(ic2, info2, png, "image/png") ==
                        CommitResult.SENT
                    ) {
                        showKeyboard()
                    } else if (copyStickerToClipboard(
                            file, entry.mimeType,
                        )
                    ) {
                        Toast.makeText(
                            this,
                            R.string.clipboard_image_unsupported,
                            Toast.LENGTH_LONG,
                        ).show()
                    } else {
                        Toast.makeText(
                            this,
                            R.string.sticker_send_failed,
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
            }.start()
            return
        }
        if (copyStickerToClipboard(file, entry.mimeType)) {
            Toast.makeText(
                this, R.string.clipboard_image_unsupported,
                Toast.LENGTH_LONG,
            ).show()
        } else {
            Toast.makeText(
                this, R.string.sticker_unsupported, Toast.LENGTH_LONG,
            ).show()
        }
    }

    // ================= Cài đặt tại bàn phím =================

    private fun showImeSettings() {
        keyboardContainer.clearPressed()
        clearAutoSpace()
        commitComposing(learn = true)
        imeMode = ImeMode.SETTINGS
        val panel = imeSettingsPanel ?: buildImeSettingsPanel()
        refreshSuggestions()
        keyboardContainer.visibility = View.GONE
        if (::stickerPanel.isInitialized) {
            stickerPanel.visibility = View.GONE
        }
        clipboardPanel?.let { it.visibility = View.GONE }
        translatePanel?.let { it.visibility = View.GONE }
        panel.visibility = View.VISIBLE
        refreshImeSettingsBody()
    }

    private fun panelHeader(
        titleRes: Int,
        extraLabel: String?,
        onExtra: (() -> Unit)?,
    ): LinearLayout {
        val pal = settings.palette
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(6), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44),
            )
        }
        header.addView(TextView(this).apply {
            text = getString(titleRes)
            textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(pal.keyText)
            tag = "panel_title"
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
        })
        if (extraLabel != null && onExtra != null) {
            header.addView(Button(this).apply {
                text = extraLabel
                textSize = 13f
                setPadding(dp(12), 0, dp(12), 0)
                compactButton(this)
                background = pillBackground(
                    pal.funcBg, pal.funcPressed, 0, 6, 14,
                )
                setTextColor(pal.funcText)
                tag = "panel_extra"
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(40),
                )
                setOnClickListener { v ->
                    haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
                    onExtra()
                }
            })
        }
        header.addView(Button(this).apply {
            text = "ABC"
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            compactButton(this)
            background = pillBackground(
                pal.funcBg, pal.funcPressed, 2, 5, 17,
            )
            setTextColor(pal.keyText)
            contentDescription = getString(R.string.clipboard_back)
            tag = "panel_back"
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(44))
                .apply { leftMargin = dp(4) }
            setOnClickListener { v ->
                haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
                showKeyboard()
            }
        })
        return header
    }

    private fun panelShell(): LinearLayout {
        val pal = settings.palette
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(panelHeightDp()),
            )
            setPadding(0, 0, 0, dp(4))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadii = floatArrayOf(
                    dp(16).toFloat(), dp(16).toFloat(),
                    dp(16).toFloat(), dp(16).toFloat(),
                    0f, 0f, 0f, 0f,
                )
                setColor(pal.panelBg)
            }
        }
    }

    private fun insertPanelAboveKeyboard(panel: LinearLayout) {
        val column = stickerPanel.parent as? LinearLayout ?: return
        column.addView(panel, 0)
    }

    private fun buildImeSettingsPanel(): LinearLayout {
        val panel = panelShell()
        panel.addView(
            panelHeader(
                R.string.ime_settings_title,
                getString(R.string.ime_settings_open_app),
            ) {
                try {
                    startActivity(
                        Intent(this, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                } catch (e: Exception) {
                    // Không mở được app: panel tại chỗ vẫn dùng đủ.
                }
            },
        )
        panel.addView(View(this).apply {
            setBackgroundColor(settings.palette.divider)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1),
            )
            tag = "panel_divider"
        })
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(6), dp(14), dp(10))
        }
        imeSettingsBody = body
        panel.addView(ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            )
            addView(body)
        })
        insertPanelAboveKeyboard(panel)
        imeSettingsPanel = panel
        return panel
    }

    /** Ghi 1 cài đặt + áp dụng ngay + vẽ lại panel (đồng bộ app
     *  qua cùng SharedPreferences; MainActivity đọc lại khi mở). */
    private fun updateSetting(write: (SharedPreferences.Editor) -> Unit) {
        val editor = prefs.edit()
        write(editor)
        editor.apply()
        settingsDirty = true
        applySettings()
        if (imeMode == ImeMode.SETTINGS) refreshImeSettingsBody()
    }

    private fun themeLabelRes(
        theme: KeyboardSettings.ThemeId,
    ): Int = when (theme) {
        KeyboardSettings.ThemeId.CREAM -> R.string.settings_theme_cream
        KeyboardSettings.ThemeId.TEAL -> R.string.settings_theme_teal
        KeyboardSettings.ThemeId.PINK -> R.string.settings_theme_pink
        KeyboardSettings.ThemeId.OCEAN -> R.string.settings_theme_ocean
        KeyboardSettings.ThemeId.SKY -> R.string.settings_theme_sky
        KeyboardSettings.ThemeId.LAVENDER ->
            R.string.settings_theme_lavender
        KeyboardSettings.ThemeId.MINT -> R.string.settings_theme_mint
        KeyboardSettings.ThemeId.MATCHA -> R.string.settings_theme_matcha
        KeyboardSettings.ThemeId.PEACH -> R.string.settings_theme_peach
        KeyboardSettings.ThemeId.LEMON -> R.string.settings_theme_lemon
        KeyboardSettings.ThemeId.SUNSET -> R.string.settings_theme_sunset
        KeyboardSettings.ThemeId.DARK -> R.string.settings_theme_dark
        KeyboardSettings.ThemeId.MIDNIGHT ->
            R.string.settings_theme_midnight
        KeyboardSettings.ThemeId.FOREST -> R.string.settings_theme_forest
        KeyboardSettings.ThemeId.PLUM -> R.string.settings_theme_plum
        KeyboardSettings.ThemeId.AMOLED -> R.string.settings_theme_amoled
    }

    private fun refreshImeSettingsBody() {
        val body = imeSettingsBody ?: return
        val pal = settings.palette
        body.removeAllViews()
        body.addView(TextView(this).apply {
            text = getString(R.string.ime_settings_hint)
            textSize = 12f
            setTextColor(pal.mutedText)
            setPadding(0, dp(2), 0, dp(8))
        })

        // Hàng tab từng phần (v3.9): chạm tab nào chỉ hiện
        // phần đó; đổi cài đặt trong phần vẫn giữ nguyên tab.
        val sectionTabs = listOf(
            "appearance" to R.string.settings_group_appearance,
            "vietnamese" to R.string.settings_group_vietnamese,
            "suggestions" to R.string.settings_group_suggestions,
            "keyboard" to R.string.settings_group_keyboard,
            "update" to R.string.update_title,
        )
        if (sectionTabs.none { it.first == imeSettingsSection }) {
            imeSettingsSection = "appearance"
        }
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(2), 0, dp(6))
        }
        for ((sectionId, labelRes) in sectionTabs) {
            val selected = sectionId == imeSettingsSection
            tabRow.addView(Button(this).apply {
                text = getString(labelRes)
                textSize = 13f
                compactButton(this)
                isSelected = selected
                background = if (selected) {
                    pillBackground(
                        pal.accent, pal.accentPressed, 2, 5, 17,
                    )
                } else {
                    pillBackground(
                        pal.funcBg, pal.funcPressed, 2, 5, 17,
                    )
                }
                setTextColor(
                    if (selected) pal.onAccent else pal.funcText,
                )
                contentDescription = getString(labelRes)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(40),
                ).apply { rightMargin = dp(6) }
                setOnClickListener { v ->
                    haptic(
                        v,
                        HapticFeedbackConstants.KEYBOARD_TAP,
                    )
                    imeSettingsSection = sectionId
                    refreshImeSettingsBody()
                    (imeSettingsBody?.parent as? ScrollView)
                        ?.post {
                            (imeSettingsBody?.parent as? ScrollView)
                                ?.scrollTo(0, 0)
                        }
                }
            })
        }
        body.addView(
            android.widget.HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
                addView(tabRow)
            },
        )

        fun chips(
            options: List<Pair<String, Boolean>>,
            onPick: (Int) -> Unit,
        ) {
            // v3.0: nhiều lựa chọn (16 theme) tự xuống hàng, tối
            // đa 4 chip/hàng, hàng cuối thiếu ô thì đệm trống để
            // chip giữ cùng bề ngang.
            var row: LinearLayout? = null
            for ((index, option) in options.withIndex()) {
                if (index % 4 == 0) {
                    row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).apply { if (index > 0) topMargin = dp(6) }
                    }
                    body.addView(row)
                }
                row?.addView(Button(this).apply {
                    text = option.first
                    textSize = 13f
                    compactButton(this)
                    isSelected = option.second
                    background = if (option.second) {
                        pillBackground(
                            pal.accent, pal.accentPressed, 2, 5, 17,
                        )
                    } else {
                        pillBackground(
                            pal.funcBg, pal.funcPressed, 2, 5, 17,
                        )
                    }
                    setTextColor(
                        if (option.second) pal.onAccent else pal.funcText,
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        0, dp(40), 1f,
                    ).apply {
                        if (index % 4 > 0) leftMargin = dp(6)
                    }
                    setOnClickListener { v ->
                        haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
                        onPick(index)
                    }
                })
            }
            val remainder = options.size % 4
            if (remainder != 0 && options.size > 4) {
                repeat(4 - remainder) {
                    row?.addView(View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            0, dp(40), 1f,
                        ).apply { leftMargin = dp(6) }
                    })
                }
            }
        }

        fun toggle(
            labelRes: Int,
            key: String,
            default: Boolean,
            onChanged: ((Boolean) -> Unit)? = null,
        ) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(44),
                )
            }
            row.addView(TextView(this).apply {
                text = getString(labelRes)
                textSize = 14f
                setTextColor(pal.keyText)
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                )
            })
            row.addView(Switch(this).apply {
                isChecked = prefs.getBoolean(key, default)
                contentDescription = getString(labelRes)
                setOnCheckedChangeListener { v, checked ->
                    haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
                    updateSetting { it.putBoolean(key, checked) }
                    onChanged?.invoke(checked)
                }
            })
            body.addView(row)
        }

        if (imeSettingsSection == "appearance") {
        // v3.0: 16 chủ đề, chạm là panel + bàn phím đổi màu ngay
        // (updateSetting -> applySettings + vẽ lại panel).
        chips(
            KeyboardSettings.ThemeId.entries.map { theme ->
                getString(themeLabelRes(theme)) to
                    (settings.theme == theme)
            },
        ) { index ->
            val theme = KeyboardSettings.ThemeId.entries[index]
            updateSetting {
                it.putString(KeyboardSettings.KEY_THEME, theme.storage)
            }
        }
        chips(
            listOf(
                getString(R.string.settings_key_style_rounded) to
                    (settings.keyStyle ==
                        KeyboardSettings.KeyStyle.ROUNDED),
                getString(R.string.settings_key_style_square) to
                    (settings.keyStyle ==
                        KeyboardSettings.KeyStyle.SQUARE),
                getString(R.string.settings_key_style_pill) to
                    (settings.keyStyle ==
                        KeyboardSettings.KeyStyle.PILL),
                getString(R.string.settings_key_style_flat) to
                    (settings.keyStyle ==
                        KeyboardSettings.KeyStyle.FLAT),
            ),
        ) { index ->
            val style = KeyboardSettings.KeyStyle.entries[index]
            updateSetting {
                it.putString(
                    KeyboardSettings.KEY_KEY_STYLE, style.storage,
                )
            }
        }
        chips(
            KeyboardSettings.AccentColor.entries.map { accent ->
                (when (accent) {
                    KeyboardSettings.AccentColor.THEME ->
                        getString(R.string.settings_accent_theme)
                    KeyboardSettings.AccentColor.TEAL -> "Ngọc"
                    KeyboardSettings.AccentColor.BLUE -> "Dương"
                    KeyboardSettings.AccentColor.PURPLE -> "Tím"
                    KeyboardSettings.AccentColor.PINK -> "Hồng"
                    KeyboardSettings.AccentColor.RED -> "Đỏ"
                    KeyboardSettings.AccentColor.ORANGE -> "Cam"
                    KeyboardSettings.AccentColor.GREEN -> "Lá"
                    KeyboardSettings.AccentColor.BROWN -> "Nâu"
                    KeyboardSettings.AccentColor.BLACK -> "Đen"
                }) to (settings.accentColor == accent)
            },
        ) { index ->
            val accent = KeyboardSettings.AccentColor.entries[index]
            updateSetting {
                it.putString(
                    KeyboardSettings.KEY_ACCENT_COLOR, accent.storage,
                )
            }
        }
        chips(
            listOf(
                getString(R.string.settings_height_low) to
                    (settings.keyboardHeight ==
                        KeyboardSettings.KeyboardHeight.LOW),
                getString(R.string.settings_height_medium) to
                    (settings.keyboardHeight ==
                        KeyboardSettings.KeyboardHeight.MEDIUM),
                getString(R.string.settings_height_high) to
                    (settings.keyboardHeight ==
                        KeyboardSettings.KeyboardHeight.HIGH),
                getString(R.string.settings_height_extra_high) to
                    (settings.keyboardHeight ==
                        KeyboardSettings.KeyboardHeight.EXTRA_HIGH),
            ),
        ) { index ->
            val height = KeyboardSettings.KeyboardHeight.entries[index]
            updateSetting {
                it.putString(
                    KeyboardSettings.KEY_KEYBOARD_HEIGHT, height.storage,
                )
            }
        }
        chips(
            listOf(
                getString(R.string.settings_font_small) to
                    (settings.keyFontSize ==
                        KeyboardSettings.KeyFontSize.SMALL),
                getString(R.string.settings_font_medium) to
                    (settings.keyFontSize ==
                        KeyboardSettings.KeyFontSize.MEDIUM),
                getString(R.string.settings_font_large) to
                    (settings.keyFontSize ==
                        KeyboardSettings.KeyFontSize.LARGE),
            ),
        ) { index ->
            val font = KeyboardSettings.KeyFontSize.entries[index]
            updateSetting {
                it.putString(
                    KeyboardSettings.KEY_KEY_FONT_SIZE, font.storage,
                )
            }
        }

        }
        if (imeSettingsSection == "vietnamese") {
        body.addView(TextView(this).apply {
            text = getString(R.string.settings_input_method) +
                " — " + getString(R.string.settings_input_method_desc)
            textSize = 12f
            setTextColor(pal.mutedText)
            setPadding(0, 0, 0, dp(4))
        })
        toggle(
            R.string.settings_autocap,
            KeyboardSettings.KEY_AUTO_CAPITALIZE, true,
        )
        toggle(
            R.string.settings_double_space,
            KeyboardSettings.KEY_DOUBLE_SPACE_PERIOD, true,
        )
        toggle(
            R.string.settings_space_after_punct,
            KeyboardSettings.KEY_SPACE_AFTER_PUNCTUATION, false,
        )

        }
        if (imeSettingsSection == "suggestions") {
        toggle(
            R.string.settings_show_suggestions,
            KeyboardSettings.KEY_SHOW_SUGGESTIONS, true,
        )
        toggle(
            R.string.settings_learn_words,
            KeyboardSettings.KEY_LEARN_WORDS, true,
        )
        toggle(
            R.string.settings_clipboard,
            KeyboardSettings.KEY_CLIPBOARD_ENABLED, true,
        ) { checked ->
            if (!checked) {
                // Tắt bảng tạm tại bàn phím cũng xóa lịch sử chữ+ảnh
                // như trong app, không giữ dữ liệu copy cũ.
                val history = clipboardHistory()
                history.clear()
                saveClipboardHistory()
                val images = clipboardImageHistory()
                deleteClipboardImageFiles(images.clear())
                saveClipboardImageHistory()
                // Tắt lịch sử dùng thế hệ riêng (R3): còn tắt thì
                // ảnh async không ghi; bật lại nhanh thì clip
                // hiện tại vẫn nạp. Xóa tất cả mới dùng thế hệ
                // xóa không hồi sinh.
                bumpClipboardDisableGeneration()
                // Giữ lastSeen/suppressed hash: bật lại không hồi
                // sinh clip đã xóa/bị chặn riêng tư (audit B2).
            } else {
                // Bật lại: nạp clip hệ thống hiện tại ngay.
                captureCurrentClip(ClipboardCaptureSource.PASSIVE)
                scheduleClipboardSyncRetries()
            }
        }

        }
        if (imeSettingsSection == "keyboard") {
        toggle(
            R.string.settings_number_row,
            KeyboardSettings.KEY_NUMBER_ROW, false,
        )
        toggle(
            R.string.settings_haptic,
            KeyboardSettings.KEY_HAPTIC, true,
        )
        toggle(
            R.string.settings_key_sound,
            KeyboardSettings.KEY_KEY_SOUND, false,
        )
        toggle(
            R.string.settings_key_preview,
            KeyboardSettings.KEY_KEY_PREVIEW, true,
        )
        toggle(
            R.string.settings_long_press,
            KeyboardSettings.KEY_LONG_PRESS_ALTERNATES, true,
        )
        toggle(
            R.string.settings_space_swipe,
            KeyboardSettings.KEY_SPACE_SWIPE_CURSOR, true,
        )
        toggle(
            R.string.settings_delete_swipe,
            KeyboardSettings.KEY_DELETE_SWIPE_WORD, true,
        )
        toggle(
            R.string.settings_sticker_key,
            KeyboardSettings.KEY_SHOW_STICKER_KEY, true,
        )

        }
        if (imeSettingsSection == "update") {
        body.addView(Button(this).apply {
            text = getString(R.string.update_ime_open_app)
            textSize = 14f
            compactButton(this)
            background = pillBackground(
                pal.accent, pal.accentPressed, 2, 5, 17,
            )
            setTextColor(pal.onAccent)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44),
            )
            setOnClickListener { v ->
                haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
                try {
                    startActivity(
                        Intent(
                            this@StickerKeyboardService,
                            MainActivity::class.java,
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            .putExtra("open_update", true),
                    )
                } catch (e: Exception) {
                    Toast.makeText(
                        this@StickerKeyboardService,
                        R.string.klipy_error,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        })
        }
    }

    private fun applyImeSettingsTheme() {
        val panel = imeSettingsPanel ?: return
        panel.background = panelShell().background
        panel.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(panelHeightDp()),
        )
        panel.findViewWithTag<View>("panel_divider")
            ?.setBackgroundColor(settings.palette.divider)
        panel.findViewWithTag<TextView>("panel_title")
            ?.setTextColor(settings.palette.keyText)
        if (imeMode == ImeMode.SETTINGS) refreshImeSettingsBody()
    }

    // ================= Dịch tại bàn phím (ML Kit on-device) =================
    // Gõ tiếng Việt trong panel, dịch trên máy bằng ML Kit
    // Translate (dependency com.google.mlkit:translate, không key,
    // không gửi chữ lên server sau khi tải gói ngôn ngữ ~30 MB lần
    // đầu). Chèn bản dịch vào ô nhập của app đích. Không chạy trên
    // hot path gõ thường: chỉ panel dịch mới chạm ML Kit, dịch
    // debounce 700ms sau khi ngừng gõ.

    private val translateLanguages = listOf(
        "en" to "English",
        "zh" to "中文",
        "ja" to "日本語",
        "ko" to "한국어",
        "fr" to "Français",
        "es" to "Español",
        "de" to "Deutsch",
        "th" to "ไทย",
    )

    private fun showTranslate() {
        if (isPasswordField()) {
            Toast.makeText(
                this, R.string.translate_password_field,
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        keyboardContainer.clearPressed()
        clearAutoSpace()
        commitComposing(learn = true)
        imeMode = ImeMode.TRANSLATE
        translateTarget = prefs.getString(
            KeyboardSettings.KEY_TRANSLATE_TARGET, "en",
        ) ?: "en"
        if (translateLanguages.none { it.first == translateTarget }) {
            translateTarget = "en"
        }
        val panel = translatePanel ?: buildTranslatePanel()
        refreshSuggestions()
        if (::stickerPanel.isInitialized) {
            stickerPanel.visibility = View.GONE
        }
        clipboardPanel?.let { it.visibility = View.GONE }
        imeSettingsPanel?.let { it.visibility = View.GONE }
        panel.visibility = View.VISIBLE
        keyboardContainer.visibility = View.VISIBLE
        refreshTranslateChips()
        updateTranslateViews()
    }

    private fun buildTranslatePanel(): LinearLayout {
        val pal = settings.palette
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setPadding(0, 0, 0, dp(6))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadii = floatArrayOf(
                    dp(16).toFloat(), dp(16).toFloat(),
                    dp(16).toFloat(), dp(16).toFloat(),
                    0f, 0f, 0f, 0f,
                )
                setColor(pal.panelBg)
            }
        }
        panel.addView(
            panelHeader(
                R.string.translate_title,
                getString(R.string.translate_clear),
            ) {
                translateQuery.setLength(0)
                translateComposing.setLength(0)
                translateLiteralTail = false
                invalidateTranslateResult()
                updateTranslateViews()
            },
        )
        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(10), dp(2), dp(10), dp(2))
        }
        translateChipsRow = chips
        panel.addView(
            android.widget.HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(44),
                )
                addView(chips)
            },
        )
        translateInputView = TextView(this).apply {
            textSize = 15f
            minHeight = dp(42)
            // Trần chiều cao (audit cuối v2.9): đoạn dài không
            // làm panel phình vô hạn trên bàn phím (~524dp).
            maxHeight = dp(56)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(6))
            tag = "translate_input"
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                leftMargin = dp(10)
                rightMargin = dp(10)
            }
        }
        panel.addView(translateInputView)
        translateResultView = TextView(this).apply {
            textSize = 15f
            minHeight = dp(42)
            maxHeight = dp(56)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(6))
            tag = "translate_result"
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                leftMargin = dp(10)
                rightMargin = dp(10)
                topMargin = dp(6)
            }
        }
        panel.addView(translateResultView)
        translateStatusView = TextView(this).apply {
            textSize = 12f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(12), dp(4), dp(12), 0)
            tag = "translate_status"
        }
        panel.addView(translateStatusView)
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(10), dp(6), dp(10), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48),
            )
        }
        buttons.addView(Button(this).apply {
            text = getString(R.string.translate_action)
            textSize = 14f
            compactButton(this)
            tag = "translate_btn"
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
            setOnClickListener { v ->
                haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
                runTranslate(auto = false)
            }
        })
        buttons.addView(Button(this).apply {
            text = getString(R.string.translate_insert)
            textSize = 14f
            compactButton(this)
            tag = "translate_insert_btn"
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1.4f)
                .apply { leftMargin = dp(8) }
            setOnClickListener { v ->
                haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
                insertTranslation()
            }
        })
        panel.addView(buttons)
        insertPanelAboveKeyboard(panel)
        translatePanel = panel
        applyTranslateTheme()
        return panel
    }

    private fun refreshTranslateChips() {
        val row = translateChipsRow ?: return
        val pal = settings.palette
        row.removeAllViews()
        // Nhãn nguồn cố định tiếng Việt + chip ngôn ngữ đích.
        row.addView(TextView(this).apply {
            text = getString(R.string.translate_from_vi) + " →"
            textSize = 13f
            gravity = Gravity.CENTER_VERTICAL
            setTextColor(pal.mutedText)
            setPadding(dp(2), 0, dp(6), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40),
            )
        })
        for ((code, label) in translateLanguages) {
            val selected = code == translateTarget
            row.addView(Button(this).apply {
                text = label
                textSize = 13f
                compactButton(this)
                isSelected = selected
                background = if (selected) {
                    pillBackground(
                        pal.accent, pal.accentPressed, 2, 5, 17,
                    )
                } else {
                    pillBackground(pal.funcBg, pal.funcPressed, 2, 5, 17)
                }
                setTextColor(if (selected) pal.onAccent else pal.funcText)
                setPadding(dp(12), 0, dp(12), 0)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(40),
                ).apply { leftMargin = dp(6) }
                setOnClickListener { v ->
                    haptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
                    translateTarget = code
                    prefs.edit().putString(
                        KeyboardSettings.KEY_TRANSLATE_TARGET, code,
                    ).apply()
                    invalidateTranslateResult()
                    refreshTranslateChips()
                    updateTranslateViews()
                    if (translateInputText().isNotBlank()) {
                        runTranslate(auto = false)
                    }
                }
            })
        }
    }

    private fun applyTranslateTheme() {
        val panel = translatePanel ?: return
        val pal = settings.palette
        panel.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = floatArrayOf(
                dp(16).toFloat(), dp(16).toFloat(),
                dp(16).toFloat(), dp(16).toFloat(),
                0f, 0f, 0f, 0f,
            )
            setColor(pal.panelBg)
        }
        panel.findViewWithTag<TextView>("panel_title")
            ?.setTextColor(pal.keyText)
        translateInputView?.let {
            it.background = roundedBg(pal.keyBg, pal.divider, 12)
            it.setTextColor(pal.keyText)
        }
        translateResultView?.let {
            it.background = roundedBg(pal.funcBg, null, 12)
            it.setTextColor(pal.keyText)
        }
        translateStatusView?.setTextColor(pal.mutedText)
        panel.findViewWithTag<Button>("translate_btn")?.let {
            it.background = pillBackground(
                pal.funcBg, pal.funcPressed, 0, 4, 18,
            )
            it.setTextColor(pal.funcText)
        }
        panel.findViewWithTag<Button>("translate_insert_btn")?.let {
            it.background = pillBackground(
                pal.accent, pal.accentPressed, 0, 4, 18,
            )
            it.setTextColor(pal.onAccent)
        }
        if (imeMode == ImeMode.TRANSLATE) refreshTranslateChips()
    }

    private fun translateComposedText(): String =
        TelexEngine.tokenDisplayForm(
            translateComposing.toString(),
            tokenState(
                translateLiteralTail,
                translateLiteralTailFromBackspace,
                translateCancel,
            ),
        )

    private fun translateInputText(): String =
        translateQuery.toString() +
            if (translateComposing.isEmpty()) {
                ""
            } else {
                translateComposedText()
            }

    private fun commitTranslateComposing() {
        if (translateComposing.isEmpty()) {
            translateCancel.clear()
            translateLiteralTail = false
            return
        }
        translateQuery.append(
            commitWord(
                translateComposing, translateLiteralTail,
                translateLiteralTailFromBackspace, translateCancel,
            ),
        )
        translateComposing.clear()
        translateCancel.clear()
        translateLiteralTail = false
    }

    /** Chốt tiền tố tràn trần ô dịch, như ô tìm. */
    private fun commitTranslateOverflowPrefix(prefix: String) {
        if (prefix.length >= translateComposing.length) {
            commitTranslateComposing()
            return
        }
        translateQuery.append(
            TelexEngine.tokenCommitForm(prefix),
        )
        translateComposing.clear()
        translateCancel.clear()
        translateLiteralTail = false
    }

    private fun updateTranslateViews() {
        val input = translateInputText()
        translateInputView?.let {
            it.text = input.ifEmpty {
                getString(R.string.translate_input_hint)
            }
            it.setTextColor(
                if (input.isEmpty()) {
                    settings.palette.mutedText
                } else {
                    settings.palette.keyText
                },
            )
        }
        val shownResult = currentTranslation()
        translateResultView?.let {
            it.text = shownResult.ifEmpty {
                getString(R.string.translate_result_hint)
            }
            it.setTextColor(
                if (shownResult.isEmpty()) {
                    settings.palette.mutedText
                } else {
                    settings.palette.keyText
                },
            )
        }
    }

    private fun setTranslateStatus(resId: Int?) {
        translateStatusView?.text =
            if (resId == null) "" else getString(resId)
    }

    /** Bản dịch còn khớp input + ngôn ngữ hiện tại không. */
    private fun currentTranslation(): String =
        if (translateResultForInput == translateInputText().trim() &&
            translateResultForTarget == translateTarget
        ) {
            translateResult
        } else {
            ""
        }

    /**
     * Mọi thay đổi input/ngôn ngữ đích gọi hàm này TRƯỚC khi vẽ
     * lại: xóa kết quả cũ, tăng seq hủy kết quả đang bay, hủy
     * debounce chờ — xóa hết chữ nguồn cũng không còn bản cũ
     * để Chèn nhầm (audit cuối v2.9).
     */
    private fun invalidateTranslateResult() {
        translateResult = ""
        translateResultForInput = null
        translateResultForTarget = null
        translateSeq++
        mainHandler.removeCallbacks(translateDebounce)
        setTranslateStatus(null)
    }

    private fun scheduleAutoTranslate() {
        mainHandler.removeCallbacks(translateDebounce)
        if (translateInputText().isNotBlank()) {
            mainHandler.postDelayed(translateDebounce, 700L)
        }
    }

    private fun onTranslateTextKey(key: String): Int {
        if (key.length != 1) return 0
        invalidateTranslateResult()
        val c = key[0]
        if (c.isLetter() && !symbolMode) {
            var ch = key
            if (shiftOn) {
                ch = ch.uppercase()
                consumeShiftOnce()
            }
            if (translateComposing.isEmpty() && translateLiteralTail &&
                (translateLiteralTailFromBackspace ||
                    translateQuery.isEmpty() ||
                    !translateQuery[translateQuery.length - 1]
                        .isLetterOrDigit())
            ) {
                translateLiteralTail = false
            }
            if (translateComposing.isNotEmpty() &&
                translateLiteralTail &&
                translateLiteralTailFromBackspace && ch.length == 1 &&
                shouldResumeAfterBackspace(
                    translateComposing, ch[0], translateCancel,
                )
            ) {
                translateLiteralTail = false
            }
            if (!translateLiteralTail && tryReadoptIntoBuffer(
                    translateQuery, translateComposing, ch,
                    translateCancel,
                )
            ) {
                updateTranslateViews()
                scheduleAutoTranslate()
                return 0
            }
            translateLiteralTail = appendTelexKey(
                translateComposing, ch, translateLiteralTail,
                translateLiteralTailFromBackspace, translateCancel,
            ) { prefix ->
                commitTranslateOverflowPrefix(prefix)
            }
            updateTranslateViews()
            scheduleAutoTranslate()
            return 0
        }
        commitTranslateComposing()
        consumeShiftOnce()
        translateQuery.append(key)
        updateTranslateViews()
        scheduleAutoTranslate()
        return 1
    }

    private fun onTranslateBackspace(): Int {
        if (translateComposing.isNotEmpty()) {
            invalidateTranslateResult()
            val beforeLen = translateComposedText().length
            val result = backspaceTelexBuffer(
                translateComposing, translateLiteralTail,
                translateLiteralTailFromBackspace, translateCancel,
            )
            val next = result.next
            translateLiteralTail = result.literalTail
            translateLiteralTailFromBackspace =
                result.literalTailFromBackspace
            translateComposing.clear()
            translateComposing.append(next)
            updateTranslateViews()
            scheduleAutoTranslate()
            val count = maxOf(
                0,
                beforeLen - if (next.isEmpty()) {
                    0
                } else {
                    translateComposedText().length
                },
            )
            noteGestureDeleted(count)
            return count
        }
        if (translateQuery.isEmpty()) return 0
        invalidateTranslateResult()
        val count = graphemeLengthBefore(translateQuery.toString())
        translateQuery.delete(
            translateQuery.length - count, translateQuery.length,
        )
        updateTranslateViews()
        scheduleAutoTranslate()
        noteGestureDeleted(count)
        return count
    }

    private fun translatorFor(target: String): Translator =
        translators.getOrPut(target) {
            Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage("vi")
                    .setTargetLanguage(target)
                    .build(),
            )
        }

    /**
     * Dịch thật bằng ML Kit: tải gói ngôn ngữ nếu chưa có (trạng
     * thái rõ trên panel), rồi dịch trên máy. [auto] từ debounce
     * gõ: lỗi tải model không toast, chỉ ghi trạng thái; bấm Dịch
     * tay thì báo rõ. Kết quả cũ (seq lệch) bị bỏ.
     */
    private fun runTranslate(auto: Boolean) {
        commitTranslateComposing()
        updateTranslateViews()
        val input = translateQuery.toString().trim()
        if (input.isEmpty()) {
            if (!auto) setTranslateStatus(R.string.translate_empty)
            return
        }
        val seq = ++translateSeq
        val target = translateTarget
        val translator = try {
            translatorFor(target)
        } catch (e: Exception) {
            setTranslateStatus(R.string.translate_failed)
            return
        }
        setTranslateStatus(R.string.translate_downloading)
        translator.downloadModelIfNeeded(
            DownloadConditions.Builder().build(),
        ).addOnSuccessListener {
            if (seq != translateSeq || imeMode != ImeMode.TRANSLATE) {
                return@addOnSuccessListener
            }
            translator.translate(input)
                .addOnSuccessListener { result ->
                    if (seq == translateSeq &&
                        imeMode == ImeMode.TRANSLATE &&
                        translateInputText().trim() == input &&
                        translateTarget == target
                    ) {
                        translateResult = result
                        translateResultForInput = input
                        translateResultForTarget = target
                        setTranslateStatus(R.string.translate_ready)
                        updateTranslateViews()
                    }
                }
                .addOnFailureListener {
                    if (seq == translateSeq) {
                        setTranslateStatus(R.string.translate_failed)
                    }
                }
        }.addOnFailureListener {
            if (seq == translateSeq) {
                setTranslateStatus(R.string.translate_failed)
            }
        }
    }

    private fun insertTranslation() {
        // Chỉ chèn bản dịch khớp input hiện tại; bản cũ (input đã
        // sửa/xóa) bị coi như chưa dịch, dịch lại thay vì chèn cũ.
        val result = currentTranslation()
        if (result.isBlank()) {
            runTranslate(auto = false)
            return
        }
        val ic = currentInputConnection ?: return
        commitComposing(learn = true)
        commitTextOrKeyEvents(ic, result)
        showKeyboard()
        maybeAutoCapitalize()
    }

}
