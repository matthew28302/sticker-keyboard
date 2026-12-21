package com.meowlish.stickerkeyboard.clipboard

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.meowlish.stickerkeyboard.KeyboardSettings
import com.meowlish.stickerkeyboard.PanelGeometry
import com.meowlish.stickerkeyboard.R
import java.io.File

/**
 * Danh sách clipboard (v2.9): hàng gọn cố định 50dp + lề dọc
 * 2+2dp (4 hàng trọn trong panel 272dp), thẻ bo 12dp theo theme,
 * đoạn/ảnh ghim viền accent. Chạm nội dung/hàng để dán; nút
 * ghim/xóa vùng chạm 40x44dp, icon vector (ic_pin/ic_close) tint
 * theo theme — không emoji chắp vá nữa.
 *
 * Hàng ẢNH (v2.9 hoàn thiện): thumbnail 44dp bo góc bên trái +
 * nhãn "Ảnh" kèm kích thước/dung lượng; chạm dán/gửi ảnh vào app
 * đích (Service quyết định commitContent theo contentMimeTypes).
 */
class ClipboardAdapter(
    private val palette: () -> KeyboardSettings.Palette,
    private val pinLabel: String,
    private val unpinLabel: String,
    private val deleteLabel: String,
    private val imageLabel: String,
    private val imageFile: (ClipboardImageHistory.Entry) -> File,
    private val onPasteText: (ClipboardHistory.Entry) -> Unit,
    private val onPasteImage: (ClipboardImageHistory.Entry) -> Unit,
    private val onTogglePinText: (ClipboardHistory.Entry) -> Unit,
    private val onTogglePinImage: (ClipboardImageHistory.Entry) -> Unit,
    private val onDeleteText: (ClipboardHistory.Entry) -> Unit,
    private val onDeleteImage: (ClipboardImageHistory.Entry) -> Unit,
) : RecyclerView.Adapter<ClipboardAdapter.Holder>() {

    sealed class Item {
        abstract val pinned: Boolean
        abstract val sortKey: Long
        abstract val stableKey: String

        data class TextItem(val entry: ClipboardHistory.Entry) : Item() {
            override val pinned: Boolean get() = entry.pinned
            override val sortKey: Long
                get() = if (entry.pinned) entry.pinnedAtMs
                else entry.copiedAtMs
            override val stableKey: String get() = "t:" + entry.text
        }

        data class ImageItem(
            val entry: ClipboardImageHistory.Entry,
        ) : Item() {
            override val pinned: Boolean get() = entry.pinned
            override val sortKey: Long
                get() = if (entry.pinned) entry.pinnedAtMs
                else entry.copiedAtMs
            override val stableKey: String get() = "i:" + entry.hash
        }
    }

    private var items: List<Item> = emptyList()

    init {
        setHasStableIds(true)
    }

    fun submitItems(newItems: List<Item>) {
        if (newItems === items || newItems == items) return
        val oldItems = items
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldItems.size
            override fun getNewListSize(): Int = newItems.size
            override fun areItemsTheSame(
                oldPos: Int, newPos: Int,
            ): Boolean =
                oldItems[oldPos].stableKey == newItems[newPos].stableKey

            override fun areContentsTheSame(
                oldPos: Int, newPos: Int,
            ): Boolean = oldItems[oldPos] == newItems[newPos]
        })
        items = newItems
        diff.dispatchUpdatesTo(this)
    }

    class Holder(
        view: View,
        val thumb: ImageView,
        val text: TextView,
        val pin: Button,
        val delete: Button,
    ) : RecyclerView.ViewHolder(view)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val density = parent.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()
        val thumb = ImageView(parent.context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
                .apply { leftMargin = dp(4) }
        }
        val textView = TextView(parent.context).apply {
            textSize = 14f
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            includeFontPadding = false
            setPadding(dp(12), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f,
            )
        }
        fun actionButton(iconRes: Int): Button =
            Button(parent.context).apply {
                text = ""
                isAllCaps = false
                backgroundTintList = null
                minimumWidth = 0
                minimumHeight = 0
                setPadding(0, 0, 0, 0)
                stateListAnimator = null
                gravity = Gravity.CENTER
                compoundDrawablePadding = 0
                val icon = ContextCompat.getDrawable(
                    parent.context, iconRes,
                )?.mutate()
                icon?.setBounds(0, 0, dp(20), dp(20))
                setCompoundDrawables(icon, null, null, null)
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            }
        val pin = actionButton(R.drawable.ic_pin)
        val delete = actionButton(R.drawable.ic_close)
        val row = LinearLayout(parent.context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(PanelGeometry.CLIPBOARD_ROW_DP - 4),
            ).apply { setMargins(dp(8), dp(2), dp(8), dp(2)) }
            addView(thumb)
            addView(textView)
            addView(pin)
            addView(delete)
        }
        return Holder(row, thumb, textView, pin, delete)
    }

    override fun getItemCount(): Int = items.size

    override fun getItemId(position: Int): Long {
        // FNV-1a 64-bit trên khóa ổn định (chữ/ảnh phân biệt tiền tố).
        var hash = -3750763034362895579L
        for (c in items[position].stableKey) {
            hash = hash xor c.code.toLong()
            hash *= 1099511628211L
        }
        return hash
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val pal = palette()
        val density = holder.itemView.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()
        holder.text.setTextColor(pal.keyText)
        holder.itemView.background = StateListDrawable().apply {
            fun card(color: Int): GradientDrawable =
                GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12).toFloat()
                    setColor(color)
                    setStroke(
                        dp(if (item.pinned) 2 else 1),
                        if (item.pinned) pal.accent else pal.divider,
                    )
                }
            addState(
                intArrayOf(android.R.attr.state_pressed),
                card(pal.keyPressed),
            )
            addState(intArrayOf(), card(pal.keyBg))
        }
        // Icon ghim: đã ghim tô đặc + màu accent, chưa ghim nét
        // muted — cùng một hình vector, phân biệt bằng trạng thái.
        val pinIcon = ContextCompat.getDrawable(
            holder.itemView.context,
            if (item.pinned) R.drawable.ic_pin_filled
            else R.drawable.ic_pin,
        )?.mutate()
        pinIcon?.setBounds(0, 0, dp(20), dp(20))
        pinIcon?.setTint(if (item.pinned) pal.accent else pal.mutedText)
        holder.pin.setCompoundDrawables(pinIcon, null, null, null)
        holder.pin.contentDescription =
            if (item.pinned) unpinLabel else pinLabel
        holder.pin.background = actionPill(holder.pin, pal)
        val closeIcon = ContextCompat.getDrawable(
            holder.itemView.context, R.drawable.ic_close,
        )?.mutate()
        closeIcon?.setBounds(0, 0, dp(20), dp(20))
        closeIcon?.setTint(pal.mutedText)
        holder.delete.setCompoundDrawables(closeIcon, null, null, null)
        holder.delete.contentDescription = deleteLabel
        holder.delete.background = actionPill(holder.delete, pal)

        when (item) {
            is Item.TextItem -> {
                holder.thumb.visibility = View.GONE
                Glide.with(holder.thumb).clear(holder.thumb)
                holder.text.text = item.entry.text
                val paste = View.OnClickListener { onPasteText(item.entry) }
                holder.text.setOnClickListener(paste)
                holder.itemView.setOnClickListener(paste)
                holder.pin.setOnClickListener {
                    onTogglePinText(item.entry)
                }
                holder.delete.setOnClickListener {
                    onDeleteText(item.entry)
                }
            }
            is Item.ImageItem -> {
                val e = item.entry
                holder.thumb.visibility = View.VISIBLE
                holder.thumb.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(8).toFloat()
                    setColor(pal.funcBg)
                }
                holder.thumb.clipToOutline = true
                Glide.with(holder.thumb)
                    .load(imageFile(e))
                    .override(dp(88), dp(88))
                    .centerCrop()
                    .into(holder.thumb)
                val dims = if (e.width > 0 && e.height > 0) {
                    "${e.width}×${e.height} • "
                } else {
                    ""
                }
                val kb = (e.sizeBytes + 1023) / 1024
                holder.text.text = "$imageLabel\n$dims${kb} KB"
                holder.text.textSize = 13f
                val paste = View.OnClickListener { onPasteImage(e) }
                holder.text.setOnClickListener(paste)
                holder.thumb.setOnClickListener(paste)
                holder.itemView.setOnClickListener(paste)
                holder.pin.setOnClickListener { onTogglePinImage(e) }
                holder.delete.setOnClickListener { onDeleteImage(e) }
            }
        }
        if (item is Item.TextItem) holder.text.textSize = 14f
    }

    override fun onViewRecycled(holder: Holder) {
        Glide.with(holder.thumb).clear(holder.thumb)
        super.onViewRecycled(holder)
    }

    /** Nút hành động: trong suốt, pill nhấn inset dọc 6dp. */
    private fun actionPill(
        view: View,
        pal: KeyboardSettings.Palette,
    ): StateListDrawable {
        val density = view.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()
        fun pill(color: Int): InsetDrawable {
            val shape = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(color)
            }
            return InsetDrawable(shape, dp(2), dp(6), dp(2), dp(6))
        }
        return StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_pressed),
                pill(pal.funcPressed),
            )
            addState(intArrayOf(), pill(Color.TRANSPARENT))
        }
    }
}
