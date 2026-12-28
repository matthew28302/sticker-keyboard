package com.meowlish.stickerkeyboard.stickers

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.bumptech.glide.signature.ObjectKey
import com.meowlish.stickerkeyboard.KeyboardSettings
import com.meowlish.stickerkeyboard.R
import java.io.File

/**
 * Adapter lưới sticker (v2.9): file local (bundled / của tôi),
 * kết quả KLIPY (URL) và dải gợi ý ngang theo biểu cảm dùng chung.
 *
 * Kích thước ô do PanelGeometry quyết (lưới 4 cột x 3 hàng ở màn
 * 360-411dp, ô ~94x77dp ở 390dp; dải gợi ý ô 64x64dp), service
 * truyền
 * [cellHeightPx]/[itemWidthPx]/[thumbPx] đúng cỡ hiển thị để
 * Glide không decode thừa. Nền ô trong suốt, chỉ pill nhấn theo
 * theme; chạm toàn ô (không vùng chết ở đệm ảnh).
 *
 * Mượt cuộn/chuyển tab (v3.7): RecyclerView tái sử dụng view,
 * thumbnail Glide đúng cỡ + cache bản đã resize, hủy request khi
 * view bị recycle. Chuyển tab Sticker <-> Của tôi là hai danh
 * sách rời nhau (1.631 mục đóng gói/tải thêm so với vài trăm mục
 * nhập): DiffUtil Myers trên luồng chính tốn ~568 nghìn phép so
 * areItemsSame (mỗi phép cũ còn cấp phát 2 chuỗi stableKey) nên
 * [submitItems] chỉ dùng DiffUtil khi hai danh sách chồng lấp
 * nhiều và đủ nhỏ; còn lại thay thẳng + notifyDataSetChanged,
 * RecyclerView chỉ bind lại ~15 ô nhìn thấy. Ảnh gốc không đổi:
 * thumbnail chỉ là bản hiển thị, file gửi giữ nguyên chất lượng
 * (GIF động vẫn thu 240px trong suốt ở đường gửi như v3.4/v3.5).
 */
class StickerAdapter(
    private var items: List<Item>,
    private val palette: () -> KeyboardSettings.Palette,
    /** Cỡ thumbnail Glide px, khớp ô hiển thị. */
    var thumbPx: Int = 192,
    /** Chiều cao ô px (lưới chia đều hàng nguyên, gợi ý 56dp). */
    var cellHeightPx: Int = 0,
    /** Bề ngang ô px; 0 = match_parent (lưới), >0 = cố định (dải ngang). */
    var itemWidthPx: Int = 0,
    private val onClick: (Item) -> Unit,
    /** Trả về true nếu đã xử lý nhấn giữ; false = không nuốt thao tác. */
    private val onLongClick: (Item) -> Boolean,
    /**
     * Ngón tay vừa chạm xuống ô (v3.9 hâm nóng GIF): Service đưa
     * GIF đó lên đầu hàng đợi chuẩn bị bản gửi 240px ngay từ lúc
     * chạm, trước click ~100-300ms. Không nuốt sự kiện (trả
     * false) nên click/long-click/cuộn giữ nguyên hành vi.
     */
    private val onTouchDown: (Item) -> Unit = {},
) : RecyclerView.Adapter<StickerAdapter.Holder>() {

    private var themeVersion = 0
    private var placeholderCache: Drawable? = null
    private var placeholderTheme = -1

    init {
        setHasStableIds(true)
    }

    /**
     * Đổi dữ liệu: DiffUtil khi chồng lấp nhiều (lọc chip gần,
     * KLIPY, gợi ý biểu cảm), thay thẳng khi hai danh sách rời
     * nhau/lệch cỡ lớn (chuyển tab, lọc sang bộ khác).
     * Đếm phần chung bằng HashSet khóa đã tính sẵn là O(n+m),
     * rẻ hơn Myers O((n+m)^2) trên luồng chính rất nhiều.
     */
    fun submitItems(newItems: List<Item>) {
        if (newItems === items || newItems == items) return
        val oldItems = items
        if (!shouldUseDiff(oldItems, newItems)) {
            items = newItems
            notifyDataSetChanged()
            return
        }
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldItems.size
            override fun getNewListSize(): Int = newItems.size
            override fun areItemsTheSame(
                oldPos: Int, newPos: Int,
            ): Boolean = oldItems[oldPos].stableKey ==
                newItems[newPos].stableKey

            override fun areContentsTheSame(
                oldPos: Int, newPos: Int,
            ): Boolean = oldItems[oldPos] == newItems[newPos]
        })
        items = newItems
        diff.dispatchUpdatesTo(this)
    }

    companion object {
        /**
         * DiffUtil chỉ đáng khi danh sách không quá lớn và phần
         * chung đủ nhiều để edit distance nhỏ. Ngưỡng: tối đa
         * 512 mục mỗi phía, ít nhất một nửa phía nhỏ là mục
         * chung, và đa số mục chung còn ở gần vị trí cũ (lệch
         * <=16): đảo thứ tự/xáo trộn 512 mục vẫn chung 100%
         * nhưng Myers tốn ~261 nghìn phép so, trong khi lọc/
         * thêm/xóa ít mục chỉ lệch vị trí nhỏ. Ngoài ra thay
         * thẳng rẻ hơn hẳn trên luồng chính. Kiểm tra O(n+m)
         * bằng map khóa -> vị trí cũ tính sẵn.
         */
        fun shouldUseDiff(
            oldItems: List<Item>,
            newItems: List<Item>,
        ): Boolean {
            if (oldItems.isEmpty() || newItems.isEmpty()) return false
            if (oldItems.size > 512 || newItems.size > 512) {
                return false
            }
            val oldIndex = HashMap<String, Int>(oldItems.size * 2)
            for ((index, item) in oldItems.withIndex()) {
                oldIndex[item.stableKey] = index
            }
            var common = 0
            var nearPosition = 0
            for ((index, item) in newItems.withIndex()) {
                val oldPos = oldIndex[item.stableKey] ?: continue
                common++
                if (kotlin.math.abs(oldPos - index) <= 16) {
                    nearPosition++
                }
            }
            return common * 2 >= minOf(oldItems.size, newItems.size) &&
                nearPosition * 2 >= common
        }
    }

    /**
     * Hâm nóng thumbnail màn hình sắp mở của tab còn lại (v3.7):
     * Glide decode ở luồng nền vào cache bộ nhớ/đĩa đúng cỡ ô +
     * signature như lúc bind, nên chuyển tab lần đầu không phải
     * chờ decode 15 ảnh (GIF/PNG 512) cùng lúc. Chỉ nạp [count]
     * mục từ [startIndex] (vị trí cuộn đã nhớ của tab đích,
     * không phải luôn 20 mục đầu danh sách), không nạp cả pack
     * vào bộ nhớ.
     */
    fun preloadThumbs(
        context: Context,
        preloadItems: List<Item>,
        count: Int,
        startIndex: Int = 0,
    ) {
        if (count <= 0 || preloadItems.isEmpty()) return
        val start = startIndex.coerceIn(0, preloadItems.lastIndex)
        val requests = Glide.with(context.applicationContext)
        for (item in preloadItems.drop(start).take(count)) {
            val request = when (item) {
                is Item.FileItem -> requests.load(item.file)
                    .signature(item.glideSignature)
                is Item.KlipyItem -> requests.load(item.result.thumbUrl)
            }
            request
                .override(thumbPx, thumbPx)
                .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
                // Không transition, KHÔNG dontAnimate: Glide
                // 4.16 dontAnimate tắt decoder động làm preview
                // GIF/WebP đứng hình khung đầu. dontTransition
                // là method của TransitionOptions (không phải
                // RequestBuilder, gọi thẳng trên request là
                // Unresolved reference như CI v3.7) nên phải
                // bọc trong transition(DrawableTransitionOptions
                // ().dontTransition()); Glide v4 vốn không
                // crossfade mặc định, preview giữ chuyển động.
                .transition(DrawableTransitionOptions().dontTransition())
                .preload()
        }
    }

    /** Theme đổi: bind lại để pill nhấn/placeholder theo palette mới. */
    fun refreshTheme() {
        themeVersion++
        placeholderCache = null
        notifyDataSetChanged()
    }

    sealed class Item {
        abstract val stableKey: String

        data class FileItem(val file: File, val mimeType: String) : Item() {
            // Khóa tính một lần lúc tạo item (luồng nền nạp pack),
            // không cấp phát chuỗi mỗi phép so DiffUtil/bind (v3.7).
            override val stableKey: String = "file:" + file.absolutePath
            val displayName: String = file.nameWithoutExtension

            /**
             * Dấu phiên bản file cho cache thumbnail Glide: file bị
             * ghi đè cùng đường dẫn (nhập lại, cập nhật bộ tải
             * thêm) thì thumbnail cũ không còn khớp và phải decode
             * lại. Đọc length/lastModified một lần lúc tạo item ở
             * luồng nền, không stat đĩa mỗi lần bind khi cuộn.
             */
            val glideSignature: ObjectKey =
                ObjectKey("${file.length()}:${file.lastModified()}")
        }

        data class KlipyItem(val result: KlipyClient.KlipyResult) : Item() {
            override val stableKey: String = "klipy:" + result.id
        }
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val image: ImageView = view.findViewById(R.id.sticker_image)
        var boundTheme = -1
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_sticker, parent, false)
        return Holder(view)
    }

    override fun getItemCount(): Int = items.size

    override fun getItemId(position: Int): Long =
        items[position].stableKey.hashCode().toLong()

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val lp = holder.itemView.layoutParams
        var changed = false
        if (cellHeightPx > 0 && lp.height != cellHeightPx) {
            lp.height = cellHeightPx
            changed = true
        }
        val wantWidth = if (itemWidthPx > 0) {
            itemWidthPx
        } else {
            ViewGroup.LayoutParams.MATCH_PARENT
        }
        if (lp.width != wantWidth) {
            lp.width = wantWidth
            changed = true
        }
        if (changed) holder.itemView.layoutParams = lp
        if (holder.boundTheme != themeVersion) {
            holder.boundTheme = themeVersion
            holder.itemView.background = pressedPill(holder.itemView)
        }
        holder.itemView.contentDescription = when (item) {
            is Item.FileItem -> item.displayName
            is Item.KlipyItem -> "KLIPY"
        }
        // Ảnh thumb đúng cỡ ô, không load nguyên file 512px. Chỉ
        // cache bản đã resize (RESOURCE): cache cả bản gốc (ALL)
        // sao chép tới ~44MB file nhập (GIF 512/384) vào đĩa cache
        // khi cuộn mà không giúp hiển thị nhanh hơn, vì ô lưới chỉ
        // cần thumbnail; file gốc vẫn nguyên trên đĩa để gửi nét.
        // Không transition (không dontAnimate): Glide 4.16
        // dontAnimate tắt decoder động, preview GIF/WebP trong
        // lưới đứng hình khung đầu; Glide v4 không crossfade mặc
        // định. dontTransition thuộc TransitionOptions, không
        // thuộc RequestBuilder (CI v3.7 Unresolved reference khi
        // gọi thẳng trên request) nên dùng transition(
        // DrawableTransitionOptions().dontTransition()) ở dưới,
        // preview vẫn động.
        val request = when (item) {
            is Item.FileItem -> Glide.with(holder.image)
                .load(item.file)
                .signature(item.glideSignature)
            is Item.KlipyItem -> Glide.with(holder.image)
                .load(item.result.thumbUrl)
        }
        request
            .override(thumbPx, thumbPx)
            .placeholder(placeholder(holder.itemView))
            .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
            .transition(DrawableTransitionOptions().dontTransition())
            .into(holder.image)
        holder.itemView.setOnClickListener { onClick(item) }
        holder.itemView.setOnLongClickListener { onLongClick(item) }
        holder.itemView.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                onTouchDown(item)
            }
            false
        }
    }

    override fun onViewRecycled(holder: Holder) {
        // Hủy request của ô đã trôi khỏi màn hình: cuộn nhanh không
        // tốn decode cho ảnh không còn ai xem, không nhấp nháy ảnh cũ.
        Glide.with(holder.image).clear(holder.image)
        super.onViewRecycled(holder)
    }

    /**
     * Thẻ ô sticker v6.3: nền trắng ấm (keyBg) + viền nhẹ
     * (keyStroke) inset 3dp bo 14dp trên nền panel kem ấm,
     * mỗi sticker một thẻ tách rõ để quét mắt/chọn, nhấn
     * thì funcPressed. Trước đây nền trong suốt nên sticker
     * trong suốt/nền trắng lẫn vào panel, khó phân biệt ô.
     * Chạm vẫn toàn ô (inset chỉ là hình vẽ).
     */
    private fun pressedPill(view: View): StateListDrawable {
        val density = view.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()
        val pal = palette()
        fun pill(color: Int, stroke: Int?): InsetDrawable {
            val shape = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(color)
                if (stroke != null) {
                    setStroke(maxOf(1, dp(1)), stroke)
                }
            }
            return InsetDrawable(shape, dp(3), dp(3), dp(3), dp(3))
        }
        return StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_pressed),
                pill(pal.funcPressed, pal.keyStroke),
            )
            addState(intArrayOf(), pill(pal.keyBg, pal.keyStroke))
        }
    }

    /** Placeholder xám theo theme trong lúc Glide tải thumbnail. */
    private fun placeholder(view: View): Drawable {
        placeholderCache?.let {
            if (placeholderTheme == themeVersion) return it
        }
        val density = view.resources.displayMetrics.density
        val shape = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = (12 * density)
            setColor(palette().funcBg)
        }
        placeholderCache = shape
        placeholderTheme = themeVersion
        return shape
    }
}
