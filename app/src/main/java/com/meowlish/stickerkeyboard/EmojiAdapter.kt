package com.meowlish.stickerkeyboard

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/**
 * Lưới emoji hệ thống (v4.8): ô TextView tái sử dụng, 7 cột
 * ở 390dp (ô ~54x58dp >= 48dp), chiều cao ô chia đều số hàng
 * nguyên (PanelGeometry) nên không cắt nửa hàng, chữ emoji
 * 28sp, nền trong suốt + pill nhấn theo
 * theme (không hộp trắng từng ô). Ấn ô chèn emoji thật.
 */
class EmojiAdapter(
    private var items: List<String>,
    private val palette: () -> KeyboardSettings.Palette,
    /** Chiều cao ô px, service chỉnh theo chiều cao panel. */
    var cellHeightPx: Int,
    private val onClick: (String) -> Unit,
) : RecyclerView.Adapter<EmojiAdapter.Holder>() {

    private var themeVersion = 0

    fun submitItems(newItems: List<String>) {
        if (newItems === items) return
        items = newItems
        notifyDataSetChanged()
    }

    /** Theme đổi: bind lại để nền nhấn theo palette mới. */
    fun refreshTheme() {
        themeVersion++
        notifyDataSetChanged()
    }

    class Holder(val text: TextView) : RecyclerView.ViewHolder(text) {
        var boundTheme = -1
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val tv = TextView(parent.context).apply {
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                cellHeightPx,
            )
            gravity = Gravity.CENTER
            textSize = 28f
            includeFontPadding = false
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
        val lp = holder.text.layoutParams
        if (lp.height != cellHeightPx) {
            lp.height = cellHeightPx
            holder.text.layoutParams = lp
        }
        if (holder.boundTheme != themeVersion) {
            holder.boundTheme = themeVersion
            holder.text.background = pressedPill(holder.text)
        }
        holder.text.setOnClickListener { onClick(emoji) }
    }

    /** Pill nhấn gọn trong ô: inset ngang 6dp, dọc 4dp, bo tròn. */
    private fun pressedPill(view: TextView): StateListDrawable {
        val density = view.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()
        val pal = palette()
        fun pill(color: Int): InsetDrawable {
            val shape = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(20).toFloat()
                setColor(color)
            }
            return InsetDrawable(shape, dp(6), dp(4), dp(6), dp(4))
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
