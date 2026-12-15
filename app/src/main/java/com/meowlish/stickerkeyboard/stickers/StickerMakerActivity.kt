package com.meowlish.stickerkeyboard.stickers

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import com.meowlish.stickerkeyboard.R
import java.io.ByteArrayOutputStream

/**
 * Tạo sticker kiểu iMessage: chọn ảnh → tách nền chủ thể (ML Kit)
 * → lưu WebP nền trong suốt vuông 512 vào pack "Của tôi".
 *
 * Sửa audit v2.5: decode có lấy mẫu (inSampleSize) ở luồng nền —
 * bản cũ decode ảnh gốc full-size trên main thread, ảnh 48MP dễ
 * OOM/khựng; xoay theo EXIF; lưu vuông 512 dáng sticker.
 *
 * Tách nền cần Google Play Services (model tải lần đầu). Tách nền lỗi
 * thì báo rõ và KHÔNG lưu ảnh gốc/cắt vuông làm sticker (ảnh vuông gửi
 * đi thành ảnh thường, không phải sticker).
 */
class StickerMakerActivity : AppCompatActivity() {

    private lateinit var preview: ImageView
    private lateinit var status: TextView

    private var pickedBitmap: Bitmap? = null
    private var segmentedBitmap: Bitmap? = null
    private var segmentOk = false

    private val pickImage = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        status.text = getString(R.string.maker_loading)
        Thread {
            val bitmap = try {
                decodeDownsampled(uri, MAX_PICKED_SIDE)
            } catch (e: Exception) {
                null
            }
            runOnUiThread {
                if (bitmap == null) {
                    Toast.makeText(
                        this, R.string.maker_read_failed, Toast.LENGTH_SHORT,
                    ).show()
                    status.text = getString(R.string.maker_pick_first)
                } else {
                    pickedBitmap = bitmap
                    segmentedBitmap = null
                    segmentOk = false
                    preview.setImageBitmap(bitmap)
                    status.text = getString(R.string.maker_picked)
                }
            }
        }.start()
    }

    /**
     * Decode ảnh có lấy mẫu về cạnh dài <= [maxSide] + xoay EXIF,
     * chạy ở luồng nền. Đọc stream nhiều lần (bounds/EXIF/decode)
     * vì ContentResolver stream không tua lại được.
     */
    private fun decodeDownsampled(uri: Uri, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) /
            (sample * 2) >= maxSide
        ) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
        }
        val decoded = contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: return null
        val scaled = downscale(decoded, maxSide)
        val matrix = exifMatrix(uri) ?: return scaled
        return Bitmap.createBitmap(
            scaled, 0, 0, scaled.width, scaled.height, matrix, true,
        )
    }

    /**
     * Ma trận EXIF đủ 8 orientation: xoay 0/90/180/270 và lật
     * gương ngang/dọc + transpose/transverse (ảnh selfie/ảnh quét
     * thường gắn FLIP_HORIZONTAL — bản cũ chỉ xoay nên sticker bị
     * ngược gương, audit r2 vặt nhỏ). Null khi NORMAL/không đọc
     * được. Tổ hợp xoay+lật theo mẫu chuẩn Android:
     * TRANSPOSE = xoay 90 rồi lật ngang, TRANSVERSE = xoay 270
     * rồi lật ngang, FLIP_VERTICAL = xoay 180 rồi lật ngang.
     */
    private fun exifMatrix(uri: Uri): Matrix? {
        return try {
            val orientation = contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: return null
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL ->
                    Matrix().apply { setScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_180 ->
                    Matrix().apply { setRotate(180f) }
                ExifInterface.ORIENTATION_FLIP_VERTICAL ->
                    Matrix().apply {
                        setRotate(180f)
                        postScale(-1f, 1f)
                    }
                ExifInterface.ORIENTATION_TRANSPOSE ->
                    Matrix().apply {
                        setRotate(90f)
                        postScale(-1f, 1f)
                    }
                ExifInterface.ORIENTATION_ROTATE_90 ->
                    Matrix().apply { setRotate(90f) }
                ExifInterface.ORIENTATION_TRANSVERSE ->
                    Matrix().apply {
                        setRotate(270f)
                        postScale(-1f, 1f)
                    }
                ExifInterface.ORIENTATION_ROTATE_270 ->
                    Matrix().apply { setRotate(270f) }
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Đặt bitmap vào khung vuông 512 trong suốt, không cắt/méo. */
    private fun toSquare512(src: Bitmap): Bitmap {
        val square = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(square)
        val scale = 512f / maxOf(src.width, src.height)
        val w = maxOf(1, (src.width * scale).toInt())
        val h = maxOf(1, (src.height * scale).toInt())
        val dst = android.graphics.Rect(
            (512 - w) / 2, (512 - h) / 2, (512 + w) / 2, (512 + h) / 2,
        )
        canvas.drawBitmap(src, null, dst, null)
        return square
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_maker)

        preview = findViewById(R.id.maker_preview)
        status = findViewById(R.id.maker_status)

        findViewById<Button>(R.id.btn_pick).setOnClickListener { pickImage.launch("image/*") }
        findViewById<Button>(R.id.btn_segment).setOnClickListener { segmentForeground() }
        findViewById<Button>(R.id.btn_save).setOnClickListener { saveSticker() }
    }

    private fun downscale(bitmap: Bitmap, maxSide: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxSide && h <= maxSide) return bitmap
        val scale = maxSide.toFloat() / maxOf(w, h)
        return Bitmap.createScaledBitmap(
            bitmap,
            maxOf(1, (w * scale).toInt()),
            maxOf(1, (h * scale).toInt()),
            true,
        )
    }

    private fun segmentForeground() {
        val bitmap = pickedBitmap
        if (bitmap == null) {
            Toast.makeText(this, R.string.maker_pick_first, Toast.LENGTH_SHORT).show()
            return
        }
        status.text = getString(R.string.maker_segmenting)
        try {
            val options = SubjectSegmenterOptions.Builder()
                .enableForegroundBitmap()
                .build()
            val segmenter = SubjectSegmentation.getClient(options)
            segmenter.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { result ->
                    segmenter.close()
                    val fg = result.foregroundBitmap
                    if (fg != null) {
                        segmentedBitmap = fg
                        segmentOk = true
                        preview.setImageBitmap(fg)
                        status.text = getString(R.string.maker_segmented)
                    } else {
                        fallbackCrop()
                    }
                }
                .addOnFailureListener {
                    segmenter.close()
                    fallbackCrop()
                }
        } catch (e: Exception) {
            fallbackCrop()
        }
    }

    /** Tách nền không chạy được: báo rõ, không lưu ảnh vuông làm sticker. */
    private fun fallbackCrop() {
        val bitmap = pickedBitmap ?: return
        segmentOk = false
        segmentedBitmap = null
        preview.setImageBitmap(bitmap)
        status.text = getString(R.string.maker_failed)
    }

    private fun saveSticker() {
        // Chỉ lưu khi đã tách nền xong; không lưu ảnh gốc làm sticker
        // (ảnh gốc gửi đi sẽ thành ảnh thường, không phải sticker).
        val bitmap = segmentedBitmap
        if (bitmap == null || !segmentOk) {
            Toast.makeText(
                this, R.string.maker_segment_first, Toast.LENGTH_SHORT,
            ).show()
            return
        }
        Thread {
            val ok = try {
                val square = toSquare512(bitmap)
                val out = ByteArrayOutputStream()
                // WebP lossy cho nhẹ (dưới giới hạn sticker app chat).
                square.compress(Bitmap.CompressFormat.WEBP, 90, out)
                StickerStore.addMySticker(this, out.toByteArray(), "webp")
                true
            } catch (e: Exception) {
                false
            }
            runOnUiThread {
                if (ok) {
                    Toast.makeText(
                        this, R.string.maker_saved, Toast.LENGTH_SHORT,
                    ).show()
                    finish()
                } else {
                    Toast.makeText(
                        this, R.string.maker_save_failed, Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }.start()
    }

    companion object {
        /** Cạnh dài tối đa ảnh chọn vào tách nền (đủ nét cho 512). */
        private const val MAX_PICKED_SIDE = 1024
    }
}
