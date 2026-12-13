package com.meowlish.stickerkeyboard.stickers

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.meowlish.stickerkeyboard.R
import java.io.File

/** Adapter lưới sticker: file local (bundled / của tôi) hoặc kết quả Tenor (URL). */
class StickerAdapter(
    private val items: List<Item>,
    private val onClick: (Item) -> Unit,
    private val onLongClick: (Item) -> Unit,
) : RecyclerView.Adapter<StickerAdapter.Holder>() {

    sealed class Item {
        data class FileItem(val file: File, val mimeType: String) : Item()
        data class TenorItem(val result: TenorClient.TenorResult) : Item()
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

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        when (item) {
            is Item.FileItem -> Glide.with(holder.image).load(item.file).into(holder.image)
            is Item.TenorItem -> Glide.with(holder.image).load(item.result.thumbUrl).into(holder.image)
        }
        holder.image.setOnClickListener { onClick(item) }
        holder.image.setOnLongClickListener {
            onLongClick(item)
            true
        }
    }
}
