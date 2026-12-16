package com.meowlish.stickerkeyboard.clipboard

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.meowlish.stickerkeyboard.KeyboardSettings

/**
 * Danh sách clipboard (v2.5): RecyclerView tái sử dụng view +
 * DiffUtil như lưới sticker. Mỗi hàng: nội dung đoạn copy (chạm để
 * dán), nút ghim/bỏ ghim, nút xóa từng đoạn. Màu lấy từ Palette
 * hiện tại qua lambda để đổi theme không cần tạo adapter mới.
 */
class ClipboardAdapter(
    private val palette: () -> KeyboardSettings.Palette,
    private val pinLabel: String,
    private val unpinLabel: String,
    private val deleteLabel: String,
    private val onPaste: (ClipboardHistory.Entry) -> Unit,
    private val onTogglePin: (ClipboardHistory.Entry) -> Unit,
    private val onDelete: (ClipboardHistory.Entry) -> Unit,
) : RecyclerView.Adapter<ClipboardAdapter.Holder>() {

    private var items: List<ClipboardHistory.Entry> = emptyList()

    init {
        setHasStableIds(true)
    }

    fun submitItems(newItems: List<ClipboardHistory.Entry>) {
        if (newItems == items) return
        val oldItems = items
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldItems.size
            override fun getNewListSize(): Int = newItems.size
            override fun areItemsTheSame(
                oldPos: Int, newPos: Int,
            ): Boolean = oldItems[oldPos].text == newItems[newPos].text

            override fun areContentsTheSame(
                oldPos: Int, newPos: Int,
            ): Boolean = oldItems[oldPos] == newItems[newPos]
        })
        items = newItems
        diff.dispatchUpdatesTo(this)
    }

    class Holder(
        view: View,
        val text: TextView,
        val pin: Button,
        val delete: Button,
    ) : RecyclerView.ViewHolder(view)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val density = parent.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()
        val textView = TextView(parent.context).apply {
            textSize = 15f
            maxLines = 3
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(8), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
        }
        val pin = Button(parent.context).apply {
            textSize = 16f
            backgroundTintList = null
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(48))
        }
        val delete = Button(parent.context).apply {
            text = "✕"
            textSize = 16f
            backgroundTintList = null
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(48))
        }
        val row = LinearLayout(parent.context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(dp(8), dp(4), dp(8), dp(4)) }
            addView(textView)
            addView(pin)
            addView(delete)
        }
        return Holder(row, textView, pin, delete)
    }

    override fun getItemCount(): Int = items.size

    override fun getItemId(position: Int): Long {
        // FNV-1a 64-bit: hashCode 32-bit của text dễ va chạm làm
        // RecyclerView lẫn hàng (audit v2.5).
        var hash = -3750763034362895579L // FNV offset basis
        for (c in items[position].text) {
            hash = hash xor c.code.toLong()
            hash *= 1099511628211L // FNV prime
        }
        return hash
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val entry = items[position]
        val pal = palette()
        holder.text.text = entry.text
        holder.text.setTextColor(pal.keyText)
        holder.itemView.setBackgroundColor(pal.keyBg)
        holder.pin.text = if (entry.pinned) "📌" else "📍"
        holder.pin.contentDescription =
            if (entry.pinned) unpinLabel else pinLabel
        holder.pin.setTextColor(
            if (entry.pinned) pal.accent else pal.mutedText,
        )
        holder.pin.setBackgroundColor(pal.keyBg)
        holder.delete.contentDescription = deleteLabel
        holder.delete.setTextColor(pal.mutedText)
        holder.delete.setBackgroundColor(pal.keyBg)
        holder.text.setOnClickListener { onPaste(entry) }
        holder.itemView.setOnClickListener { onPaste(entry) }
        holder.pin.setOnClickListener { onTogglePin(entry) }
        holder.delete.setOnClickListener { onDelete(entry) }
    }
}
