package com.meowlish.stickerkeyboard.stickers

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
 * → lưu PNG nền trong suốt vào pack "Của tôi".
 *
 * Tách nền cần Google Play Services (model tải lần đầu). Lỗi thì tự lưu
 * ảnh cắt vuông thay thế, không crash.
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
        try {
            val bitmap = contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it)
            } ?: return@registerForActivityResult
            pickedBitmap = downscale(bitmap, 1024)
            segmentedBitmap = null
            segmentOk = false
            preview.setImageBitmap(pickedBitmap)
            status.text = "Đã chọn ảnh. Bấm “Tách nền” để lấy chủ thể như iMessage."
        } catch (e: Exception) {
            Toast.makeText(this, "Không đọc được ảnh", Toast.LENGTH_SHORT).show()
        }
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
            (w * scale).toInt(),
            (h * scale).toInt(),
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
                        status.text = "Đã tách nền xong. Bấm “Lưu thành sticker” nhé."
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
            Toast.makeText(this, "Chưa tách nền xong — bấm “Tách nền” trước đã nhé", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val out = ByteArrayOutputStream()
            val format = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSLESS
            } else {
                Bitmap.CompressFormat.WEBP
            }
            bitmap.compress(format, 90, out)
            StickerStore.addMySticker(this, out.toByteArray(), "webp")
            Toast.makeText(this, R.string.maker_saved, Toast.LENGTH_SHORT).show()
            finish()
        } catch (e: Exception) {
            Toast.makeText(this, "Lưu lỗi, thử lại sau.", Toast.LENGTH_SHORT).show()
        }
    }
}
