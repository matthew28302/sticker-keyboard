package com.meowlish.stickerkeyboard.stickers

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.meowlish.stickerkeyboard.R
import java.io.File

/**
 * Adapter lưới sticker: file local (bundled / của tôi) hoặc kết quả
 * KLIPY (URL).
 *
 * Mượt cuộn (v2.5): RecyclerView tái sử dụng view + DiffUtil (chỉ
 * bind lại ô thật sự đổi, không notifyDataSetChanged toàn lưới),
 * thumbnail Glide đúng cỡ ô hiển thị + cache đĩa/bộ nhớ, hủy request
 * khi view bị recycle để cuộn nhanh không decode ảnh của ô đã trôi
 * qua. Không decode ảnh gốc trên main thread (Glide lo luồng nền).
 */
class StickerAdapter(
    private var items: List<Item>,
    private val thumbPx: Int = 192,
    private val onClick: (Item) -> Unit,
    /** Trả về true nếu đã xử lý nhấn giữ; false = không nuốt thao tác. */
    private val onLongClick: (Item) -> Boolean,
) : RecyclerView.Adapter<StickerAdapter.Holder>() {

    init {
        setHasStableIds(true)
    }

    /** Đổi dữ liệu bằng DiffUtil, giữ nguyên view đã recycle. */
    fun submitItems(newItems: List<Item>) {
        if (newItems == items) return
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
        // Ảnh thumb đúng cỡ ô lưới, không load nguyên file 512px;
        // cache cả bản gốc lẫn bản đã resize để mở lại panel/cuộn
        // ngược không decode lại.
        val request = when (item) {
            is Item.FileItem -> Glide.with(holder.image).load(item.file)
            is Item.KlipyItem -> Glide.with(holder.image)
                .load(item.result.thumbUrl)
        }
        request
            .override(thumbPx, thumbPx)
            .placeholder(R.drawable.sticker_thumb_bg)
            .diskCacheStrategy(DiskCacheStrategy.ALL)
            .into(holder.image)
        holder.image.setOnClickListener { onClick(item) }
        holder.image.setOnLongClickListener { onLongClick(item) }
    }

    override fun onViewRecycled(holder: Holder) {
        // Hủy request của ô đã trôi khỏi màn hình: cuộn nhanh không
        // tốn decode cho ảnh không còn ai xem, không nhấp nháy ảnh cũ.
        Glide.with(holder.image).clear(holder.image)
        super.onViewRecycled(holder)
    }
}
