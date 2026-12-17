package com.meowlish.stickerkeyboard

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/**
 * Bộ icon vector duy nhất của bàn phím (v2.9 hoàn thiện): vẽ bằng
 * Canvas path trên lưới 24x24, nét đều 1,8 đơn vị, đầu nét bo tròn,
 * cùng kích thước quang học — thay emoji/icon chắp vá (🐱📋⚙️📌)
 * và tuyệt đối không dùng ảnh AI-gen cho icon phím/panel.
 *
 * Cùng hình học với vector drawable res/drawable/ic_*.xml dùng cho
 * nút panel (tab biểu cảm, đóng, ghim, xóa): sửa hình ở một nơi thì
 * sửa cả hai. Màu do caller truyền theo theme (sáng/tối/accent) nên
 * icon tự đúng tương phản ở cả 4 theme.
 *
 * Vẽ không cấp phát trên đường nóng: 1 Path + 1 RectF scratch dùng
 * lại; chỉ phím chức năng/toolbar mới vẽ icon, phím chữ vẫn là chữ.
 */
object KeyboardIcons {

    enum class Icon {
        STICKER, EMOJI, CLIPBOARD, SETTINGS, TRANSLATE,
        DELETE, ENTER, SEARCH, SEND, DONE, NEXT, PREVIOUS,
        SHIFT, CAPS, PIN, CLOSE, CHECK, GLOBE,
    }

    private val path = Path()
    private val rect = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    /**
     * Vẽ [icon] căn giữa (cx, cy), cạnh [sizePx] (hộp 24 đơn vị co
     * giãn theo sizePx), màu [color]. [filled] chỉ dùng cho PIN đã
     * ghim (tô đặc để phân biệt trạng thái, vẫn cùng hình).
     */
    fun draw(
        canvas: Canvas,
        icon: Icon,
        cx: Float,
        cy: Float,
        sizePx: Float,
        color: Int,
        filled: Boolean = false,
    ) {
        val s = sizePx / 24f
        fun x(v: Float) = cx + (v - 12f) * s
        fun y(v: Float) = cy + (v - 12f) * s
        paint.color = color
        paint.strokeWidth = 1.8f * s
        fillPaint.color = color
        path.reset()
        when (icon) {
            Icon.STICKER -> {
                // Tờ sticker bo góc, góc dưới phải gấp lên + mặt cười.
                path.moveTo(x(7f), y(4f))
                path.lineTo(x(17f), y(4f))
                path.arcTo(
                    rect.apply { set(x(14f), y(4f), x(20f), y(10f)) },
                    -90f, 90f,
                )
                path.lineTo(x(20f), y(14f))
                path.lineTo(x(14f), y(20f))
                path.lineTo(x(7f), y(20f))
                path.arcTo(
                    rect.apply { set(x(4f), y(14f), x(10f), y(20f)) },
                    90f, 90f,
                )
                path.lineTo(x(4f), y(7f))
                path.arcTo(
                    rect.apply { set(x(4f), y(4f), x(10f), y(10f)) },
                    180f, 90f,
                )
                path.close()
                canvas.drawPath(path, paint)
                path.reset()
                path.moveTo(x(20f), y(14f))
                path.lineTo(x(16f), y(14f))
                path.arcTo(
                    rect.apply { set(x(14f), y(14f), x(18f), y(18f)) },
                    -90f, -90f,
                )
                path.lineTo(x(14f), y(20f))
                canvas.drawPath(path, paint)
                canvas.drawCircle(x(9f), y(10f), 0.9f * s, fillPaint)
                canvas.drawCircle(x(14f), y(10f), 0.9f * s, fillPaint)
                path.reset()
                path.arcTo(
                    rect.apply { set(x(8.5f), y(10f), x(14.5f), y(15f)) },
                    25f, 130f,
                )
                canvas.drawPath(path, paint)
            }
            Icon.EMOJI -> {
                canvas.drawCircle(cx, cy, 8.5f * s, paint)
                canvas.drawCircle(x(9f), y(10f), 0.9f * s, fillPaint)
                canvas.drawCircle(x(15f), y(10f), 0.9f * s, fillPaint)
                path.arcTo(
                    rect.apply { set(x(7.5f), y(10.5f), x(16.5f), y(18f)) },
                    25f, 130f,
                )
                canvas.drawPath(path, paint)
            }
            Icon.CLIPBOARD -> {
                rect.set(x(6f), y(4.5f), x(18f), y(20.5f))
                canvas.drawRoundRect(rect, 2f * s, 2f * s, paint)
                rect.set(x(9f), y(2.8f), x(15f), y(6.8f))
                canvas.drawRoundRect(rect, 1.2f * s, 1.2f * s, paint)
                path.moveTo(x(9.5f), y(11f)); path.lineTo(x(14.5f), y(11f))
                path.moveTo(x(9.5f), y(14.5f)); path.lineTo(x(14.5f), y(14.5f))
                path.moveTo(x(9.5f), y(18f)); path.lineTo(x(12.5f), y(18f))
                canvas.drawPath(path, paint)
            }
            Icon.SETTINGS -> {
                // Bánh răng silhouette răng dày liền vòng + lỗ trục
                // (audit cuối v2.9: bản cũ 8 tia rời vòng trông
                // giống mặt trời/độ sáng ở 24dp). Tô đặc như icon
                // settings Material, vẫn cùng lưới 24/tint theme.
                path.fillType = Path.FillType.EVEN_ODD
                val gear = arrayOf(9.32f to 5.53f, 10.66f to 5.13f, 10.23f to 2.87f, 13.77f to 2.87f, 13.34f to 5.13f, 14.68f to 5.53f, 15.91f to 6.20f, 17.20f to 4.29f, 19.71f to 6.80f, 17.80f to 8.09f, 18.47f to 9.32f, 18.87f to 10.66f, 21.13f to 10.23f, 21.13f to 13.77f, 18.87f to 13.34f, 18.47f to 14.68f, 17.80f to 15.91f, 19.71f to 17.20f, 17.20f to 19.71f, 15.91f to 17.80f, 14.68f to 18.47f, 13.34f to 18.87f, 13.77f to 21.13f, 10.23f to 21.13f, 10.66f to 18.87f, 9.32f to 18.47f, 8.09f to 17.80f, 6.80f to 19.71f, 4.29f to 17.20f, 6.20f to 15.91f, 5.53f to 14.68f, 5.13f to 13.34f, 2.87f to 13.77f, 2.87f to 10.23f, 5.13f to 10.66f, 5.53f to 9.32f, 6.20f to 8.09f, 4.29f to 6.80f, 6.80f to 4.29f, 8.09f to 6.20f)
                path.moveTo(x(gear[0].first), y(gear[0].second))
                for (i in 1 until gear.size) {
                    path.lineTo(x(gear[i].first), y(gear[i].second))
                }
                path.close()
                path.addCircle(cx, cy, 2.7f * s, Path.Direction.CW)
                canvas.drawPath(path, fillPaint)
                path.fillType = Path.FillType.WINDING
            }
            Icon.TRANSLATE, Icon.GLOBE -> {
                canvas.drawCircle(cx, cy, 8.5f * s, paint)
                path.moveTo(x(3.5f), y(12f)); path.lineTo(x(20.5f), y(12f))
                canvas.drawPath(path, paint)
                path.reset()
                rect.set(x(8f), y(3.5f), x(16f), y(20.5f))
                path.addOval(rect, Path.Direction.CW)
                canvas.drawPath(path, paint)
            }
            Icon.DELETE -> {
                path.moveTo(x(9f), y(5.5f))
                path.lineTo(x(18f), y(5.5f))
                path.arcTo(
                    rect.apply { set(x(16f), y(5.5f), x(20f), y(9.5f)) },
                    -90f, 90f,
                )
                path.lineTo(x(20f), y(16.5f))
                path.arcTo(
                    rect.apply { set(x(16f), y(14.5f), x(20f), y(18.5f)) },
                    0f, 90f,
                )
                path.lineTo(x(9f), y(18.5f))
                path.lineTo(x(3.5f), y(12f))
                path.close()
                canvas.drawPath(path, paint)
                path.reset()
                path.moveTo(x(11.5f), y(9.5f)); path.lineTo(x(16.5f), y(14.5f))
                path.moveTo(x(16.5f), y(9.5f)); path.lineTo(x(11.5f), y(14.5f))
                canvas.drawPath(path, paint)
            }
            Icon.ENTER -> {
                path.moveTo(x(9.5f), y(5.5f))
                path.lineTo(x(4.5f), y(10.5f))
                path.lineTo(x(9.5f), y(15.5f))
                path.moveTo(x(4.5f), y(10.5f))
                path.lineTo(x(14f), y(10.5f))
                path.arcTo(
                    rect.apply { set(x(9f), y(10.5f), x(19f), y(20.5f)) },
                    -90f, 90f,
                )
                canvas.drawPath(path, paint)
            }
            Icon.SEARCH -> {
                canvas.drawCircle(x(10.5f), y(10.5f), 6f * s, paint)
                path.moveTo(x(15f), y(15f)); path.lineTo(x(20.5f), y(20.5f))
                canvas.drawPath(path, paint)
            }
            Icon.SEND -> {
                path.moveTo(x(4f), y(11.5f))
                path.lineTo(x(20f), y(4f))
                path.lineTo(x(15.8f), y(20f))
                path.lineTo(x(12.3f), y(13.8f))
                path.close()
                path.moveTo(x(12.3f), y(13.8f))
                path.lineTo(x(20f), y(4f))
                canvas.drawPath(path, paint)
            }
            Icon.DONE, Icon.CHECK -> {
                path.moveTo(x(4.5f), y(12.5f))
                path.lineTo(x(9.5f), y(17.5f))
                path.lineTo(x(19.5f), y(6.5f))
                canvas.drawPath(path, paint)
            }
            Icon.NEXT -> {
                path.moveTo(x(7f), y(5f))
                path.lineTo(x(13.5f), y(12f))
                path.lineTo(x(7f), y(19f))
                path.moveTo(x(17.5f), y(5f)); path.lineTo(x(17.5f), y(19f))
                canvas.drawPath(path, paint)
            }
            Icon.PREVIOUS -> {
                path.moveTo(x(17f), y(5f))
                path.lineTo(x(10.5f), y(12f))
                path.lineTo(x(17f), y(19f))
                path.moveTo(x(6.5f), y(5f)); path.lineTo(x(6.5f), y(19f))
                canvas.drawPath(path, paint)
            }
            Icon.SHIFT, Icon.CAPS -> {
                path.moveTo(x(12f), y(4.5f))
                path.lineTo(x(19.5f), y(12f))
                path.lineTo(x(15.5f), y(12f))
                path.lineTo(x(15.5f), y(18.5f))
                path.lineTo(x(8.5f), y(18.5f))
                path.lineTo(x(8.5f), y(12f))
                path.lineTo(x(4.5f), y(12f))
                path.close()
                canvas.drawPath(path, paint)
                if (icon == Icon.CAPS) {
                    path.reset()
                    path.moveTo(x(8.5f), y(21.2f))
                    path.lineTo(x(15.5f), y(21.2f))
                    canvas.drawPath(path, paint)
                }
            }
            Icon.PIN -> {
                path.moveTo(x(9f), y(4f))
                path.lineTo(x(15f), y(4f))
                path.lineTo(x(15f), y(10f))
                path.lineTo(x(18f), y(13.5f))
                path.lineTo(x(13.2f), y(13.5f))
                path.lineTo(x(13.2f), y(19.5f))
                path.lineTo(x(12f), y(21f))
                path.lineTo(x(10.8f), y(19.5f))
                path.lineTo(x(10.8f), y(13.5f))
                path.lineTo(x(6f), y(13.5f))
                path.lineTo(x(9f), y(10f))
                path.close()
                canvas.drawPath(path, if (filled) fillPaint else paint)
            }
            Icon.CLOSE -> {
                path.moveTo(x(6f), y(6f)); path.lineTo(x(18f), y(18f))
                path.moveTo(x(18f), y(6f)); path.lineTo(x(6f), y(18f))
                canvas.drawPath(path, paint)
            }
        }
    }
}
