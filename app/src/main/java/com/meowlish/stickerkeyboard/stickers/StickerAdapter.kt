package com.meowlish.stickerkeyboard.stickers

import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.meowlish.stickerkeyboard.KeyboardSettings
import com.meowlish.stickerkeyboard.R
import java.io.File

/**
 * Adapter lưới sticker (v2.9): file local (bundled / của tôi),
 * kết quả KLIPY (URL) và dải gợi ý ngang theo biểu cảm dùng chung.
 *
 * Kích thước ô do PanelGeometry quyết (lưới 5 cột x 3 hàng ở màn
 * 360dp, ô cao ~62dp; dải gợi ý ô 56x56dp), service truyền
 * [cellHeightPx]/[itemWidthPx]/[thumbPx] đúng cỡ hiển thị để
 * Glide không decode thừa. Nền ô trong suốt, chỉ pill nhấn theo
 * theme; chạm toàn ô (không vùng chết ở đệm ảnh).
 *
 * Mượt cuộn: RecyclerView tái sử dụng view + DiffUtil, thumbnail
 * Glide đúng cỡ + cache, hủy request khi view bị recycle.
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
) : RecyclerView.Adapter<StickerAdapter.Holder>() {

    private var themeVersion = 0
    private var placeholderCache: Drawable? = null
    private var placeholderTheme = -1

    init {
        setHasStableIds(true)
    }

    /** Đổi dữ liệu bằng DiffUtil, giữ nguyên view đã recycle. */
    fun submitItems(newItems: List<Item>) {
        if (newItems === items || newItems == items) return
        val oldItems = items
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

    /** Theme đổi: bind lại để pill nhấn/placeholder theo palette mới. */
    fun refreshTheme() {
        themeVersion++
        placeholderCache = null
        notifyDataSetChanged()
    }

    sealed class Item {
        abstract val stableKey: String

        data class FileItem(val file: File, val mimeType: String) : Item() {
            override val stableKey: String get() = "file:" + file.absolutePath
        }

        data class KlipyItem(val result: KlipyClient.KlipyResult) : Item() {
            override val stableKey: String get() = "klipy:" + result.id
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
            is Item.FileItem -> item.file.nameWithoutExtension
            is Item.KlipyItem -> "KLIPY"
        }
        // Ảnh thumb đúng cỡ ô, không load nguyên file 512px; cache
        // cả bản gốc lẫn bản đã resize để mở lại panel/cuộn ngược
        // không decode lại.
        val request = when (item) {
            is Item.FileItem -> Glide.with(holder.image).load(item.file)
            is Item.KlipyItem -> Glide.with(holder.image)
                .load(item.result.thumbUrl)
        }
        request
            .override(thumbPx, thumbPx)
            .placeholder(placeholder(holder.itemView))
            .diskCacheStrategy(DiskCacheStrategy.ALL)
            .into(holder.image)
        holder.itemView.setOnClickListener { onClick(item) }
        holder.itemView.setOnLongClickListener { onLongClick(item) }
    }

    override fun onViewRecycled(holder: Holder) {
        // Hủy request của ô đã trôi khỏi màn hình: cuộn nhanh không
        // tốn decode cho ảnh không còn ai xem, không nhấp nháy ảnh cũ.
        Glide.with(holder.image).clear(holder.image)
        super.onViewRecycled(holder)
    }

    /** Pill nhấn inset 2dp bo 12dp; thường trong suốt. */
    private fun pressedPill(view: View): StateListDrawable {
        val density = view.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()
        val pal = palette()
        fun pill(color: Int): InsetDrawable {
            val shape = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(color)
            }
            return InsetDrawable(shape, dp(2), dp(2), dp(2), dp(2))
        }
        return StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_pressed),
                pill(pal.funcPressed),
            )
            addState(intArrayOf(), pill(Color.TRANSPARENT))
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
