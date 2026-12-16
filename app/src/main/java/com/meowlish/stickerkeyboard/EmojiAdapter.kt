package com.meowlish.stickerkeyboard

import android.view.Gravity
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/**
 * Lưới emoji hệ thống (v2.8): ô TextView tái sử dụng, chữ emoji
 * đúng cỡ ô, cuộn mượt không decode ảnh. Ấn ô chèn emoji thật.
 */
class EmojiAdapter(
    private var items: List<String>,
    private val onClick: (String) -> Unit,
) : RecyclerView.Adapter<EmojiAdapter.Holder>() {

    fun submitItems(newItems: List<String>) {
        items = newItems
        notifyDataSetChanged()
    }

    class Holder(val text: TextView) : RecyclerView.ViewHolder(text)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val density = parent.resources.displayMetrics.density
        val tv = TextView(parent.context).apply {
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (44 * density).toInt(),
            )
            gravity = Gravity.CENTER
            textSize = 26f
            isClickable = true
            isFocusable = true
        }
        return Holder(tv)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val emoji = items[position]
        holder.text.text = emoji
        holder.text.contentDescription = emoji
        holder.text.setOnClickListener { onClick(emoji) }
    }
}
