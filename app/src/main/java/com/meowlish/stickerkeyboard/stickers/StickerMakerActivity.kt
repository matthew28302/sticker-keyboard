package com.meowlish.stickerkeyboard.stickers

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import com.bumptech.glide.Glide
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import com.meowlish.stickerkeyboard.R
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Tạo sticker kiểu iMessage: chọn ảnh → tách nền chủ thể
 * (ML Kit confidence mask + làm sạch mép ở [StickerMakerCore],
 * ML Kit lỗi thì flood nền đặc/gradient) → lưu WebP nền trong
 * suốt vuông 512 vào pack "Của tôi".
 *
 * Sửa v3.9 (user báo luôn "Không đọc được ảnh"): nguyên nhân
 * gốc là `openInputStream()?.use { decodeStream(bounds) } ?:
 * return null` — decode chỉ-lấy-kích-thước theo hợp đồng
 * Android LUÔN trả null nên Elvis kích hoạt mọi lần, mọi ảnh
 * đều bị báo không đọc được bất kể định dạng. Bản này đọc
 * byte một lần qua nhiều đường (stream / asset fd / file fd /
 * file://), nhận diện định dạng theo magic bytes, decode theo
 * chuỗi BitmapFactory (hạ mẫu) → ImageDecoder (HEIF/AVIF/
 * WebP động khung đầu) → Glide, xoay/lật EXIF đủ 8 hướng,
 * hai nguồn chọn: thư viện ảnh + file (Drive/Tải xuống/SD).
 *
 * Tách nền: ưu tiên confidence mask ML Kit đưa qua
 * [StickerMakerCore.fromConfidenceMask] (matting mép, bỏ mảnh
 * dư, lấp lỗ thân trắng, khử quầng màu nền, cắt sát chủ thể);
 * ảnh đã trong suốt sẵn dùng alpha gốc; ML Kit không chạy
 * được (thiếu Play Services/model chưa tải) thì
 * [StickerMakerCore.fromBackgroundFlood] cho nền đặc/gradient.
 * Cả hai không được thì báo thật, KHÔNG lưu ảnh gốc/cắt vuông
 * làm sticker (ảnh vuông gửi đi thành ảnh thường).
 */
class StickerMakerActivity : AppCompatActivity() {

    private lateinit var preview: ImageView
    private lateinit var status: TextView

    private var pickedBitmap: Bitmap? = null
    private var pickedHasTransparency = false
    private var segmentedBitmap: Bitmap? = null
    private var segmentOk = false
    private var pickGeneration = 0
    private var segmentGeneration = 0

    private val pickFromGallery = registerForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        if (uri != null) handlePicked(uri, persistable = false)
    }

    private val pickFromFiles = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) handlePicked(uri, persistable = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_maker)

        preview = findViewById(R.id.maker_preview)
        status = findViewById(R.id.maker_status)

        findViewById<Button>(R.id.btn_pick).setOnClickListener {
            pickFromGallery.launch("image/*")
        }
        findViewById<Button>(R.id.btn_pick_file).setOnClickListener {
            // Khai rõ HEIC/HEIF/AVIF/WebP bên cạnh image/*: một
            // số trình quản lý file gắn MIME lạ cho các định
            // dạng này nên chỉ image/* thì file bị mờ không chọn
            // được dù máy decode được.
            pickFromFiles.launch(
                arrayOf(
                    "image/*",
                    "image/heic",
                    "image/heif",
                    "image/avif",
                    "image/webp",
                    "image/gif",
                    "image/png",
                    "image/jpeg",
                    "image/bmp",
                    "image/x-ms-bmp",
                ),
            )
        }
        findViewById<Button>(R.id.btn_segment).setOnClickListener {
            segmentForeground()
        }
        findViewById<Button>(R.id.btn_save).setOnClickListener {
            saveSticker()
        }
    }

    // ---------------- Đọc + decode ảnh ----------------

    private fun handlePicked(uri: Uri, persistable: Boolean) {
        if (persistable) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            } catch (e: Exception) {
                // Provider không cấp quyền bền: quyền tạm của
                // lần chọn này vẫn đủ đọc ngay bên dưới.
            }
        }
        val generation = ++pickGeneration
        segmentGeneration++
        status.text = getString(R.string.maker_loading)
        Thread {
            val result = try {
                decodePicked(uri)
            } catch (e: Throwable) {
                null
            }
            runOnUiThread {
                if (generation != pickGeneration ||
                    isFinishing || isDestroyed
                ) {
                    return@runOnUiThread
                }
                if (result == null) {
                    Toast.makeText(
                        this, R.string.maker_read_failed,
                        Toast.LENGTH_SHORT,
                    ).show()
                    status.text =
                        getString(R.string.maker_pick_first)
                } else {
                    pickedBitmap = result.bitmap
                    pickedHasTransparency = result.hasTransparency
                    segmentedBitmap = null
                    segmentOk = false
                    preview.setImageBitmap(result.bitmap)
                    status.text = getString(R.string.maker_picked)
                }
            }
        }.start()
    }

    private class Decoded(
        val bitmap: Bitmap,
        val hasTransparency: Boolean,
    )

    /**
     * Đọc byte một lần rồi decode theo chuỗi dự phòng. Mọi
     * đường đều hạ về cạnh dài <= [MAX_PICKED_SIDE] để tách
     * nền nhanh và không OOM với ảnh 48MP.
     */
    private fun decodePicked(uri: Uri): Decoded? {
        val bytes = readAllBytes(uri) ?: return null
        if (bytes.isEmpty()) return null
        val format = StickerMakerCore.sniff(bytes)
        // TIFF/SVG/JPEG XL: decoder hệ thống không hỗ trợ, Glide
        // cũng không; báo không đọc được thay vì treo/lỗi lạ.
        // Vẫn thử chuỗi decode cho UNKNOWN vì magic lạ có thể là
        // biến thể decoder vẫn hiểu.
        if (format == StickerMakerCore.ImageFormat.TIFF) return null

        var bitmap = decodeWithBitmapFactory(bytes)
        var exifApplied = false
        if (bitmap == null && Build.VERSION.SDK_INT >= 28) {
            bitmap = decodeWithImageDecoder(bytes)
        }
        if (bitmap == null) {
            bitmap = decodeWithGlide(bytes)
            // Glide tự áp EXIF orientation khi decode JPEG.
            exifApplied = bitmap != null
        }
        bitmap ?: return null
        var oriented: Bitmap = bitmap
        if (!exifApplied) {
            exifMatrix(bytes)?.let { matrix ->
                oriented = try {
                    Bitmap.createBitmap(
                        bitmap, 0, 0, bitmap.width, bitmap.height,
                        matrix, true,
                    )
                } catch (e: Throwable) {
                    bitmap
                }
            }
        }
        val scaled = downscale(oriented, MAX_PICKED_SIDE)
        return Decoded(scaled, hasTransparency(scaled))
    }

    /**
     * Đọc toàn bộ byte từ URI qua nhiều đường: stream thường,
     * asset file descriptor (Google Photos/Drive hay cần),
     * file descriptor, và file:// trực tiếp. Trần
     * [MAX_IMAGE_BYTES] chống file khổng lồ làm OOM; ảnh chụp
     * HEIC/JPEG/PNG màn hình đều dưới trần này rất xa.
     */
    private fun readAllBytes(uri: Uri): ByteArray? {
        val streams: List<() -> InputStream?> = listOf(
            { contentResolver.openInputStream(uri) },
            {
                contentResolver.openAssetFileDescriptor(uri, "r")
                    ?.createInputStream()
            },
            {
                contentResolver.openFileDescriptor(uri, "r")?.let {
                    FileInputStream(it.fileDescriptor)
                }
            },
            {
                if (uri.scheme == "file" && uri.path != null) {
                    FileInputStream(File(uri.path!!))
                } else {
                    null
                }
            },
        )
        for (open in streams) {
            try {
                val input = open() ?: continue
                input.use {
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = it.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_IMAGE_BYTES) return null
                        out.write(buffer, 0, read)
                    }
                    val bytes = out.toByteArray()
                    if (bytes.isNotEmpty()) return bytes
                }
            } catch (e: Throwable) {
                // Đường này lỗi thì thử đường tiếp theo.
            }
        }
        return null
    }

    /**
     * BitmapFactory hạ mẫu theo bounds. LƯU Ý lỗi gốc v3.8:
     * decode inJustDecodeBounds luôn trả null — phải gọi thành
     * câu lệnh riêng rồi đọc bounds, tuyệt đối không nối Elvis
     * vào kết quả decode bounds.
     */
    private fun decodeWithBitmapFactory(bytes: ByteArray): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null
            }
            if (bounds.outWidth > MAX_DIMENSION ||
                bounds.outHeight > MAX_DIMENSION
            ) {
                return null
            }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) /
                (sample * 2) >= MAX_PICKED_SIDE
            ) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        } catch (e: Throwable) {
            null
        }
    }

    /**
     * ImageDecoder (API 28+): HEIF, AVIF (API 31+), WebP/GIF
     * động lấy khung đầu, BMP/ICO tùy máy. Allocator software
     * để lấy pixel đưa vào thuật toán cắt.
     */
    @RequiresApi(28)
    private fun decodeWithImageDecoder(bytes: ByteArray): Bitmap? {
        return try {
            val source = ImageDecoder.createSource(
                ByteBuffer.wrap(bytes),
            )
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width
                val h = info.size.height
                if (w > 0 && h > 0 &&
                    maxOf(w, h) > MAX_PICKED_SIDE
                ) {
                    val scale = MAX_PICKED_SIDE.toFloat() /
                        maxOf(w, h)
                    decoder.setTargetSize(
                        maxOf(1, (w * scale).toInt()),
                        maxOf(1, (h * scale).toInt()),
                    )
                }
            }
        } catch (e: Throwable) {
            null
        }
    }

    /** Glide dự phòng cuối: GIF/WebP/JPEG lạ, tự áp EXIF. */
    private fun decodeWithGlide(bytes: ByteArray): Bitmap? {
        return try {
            Glide.with(applicationContext)
                .asBitmap()
                .load(bytes)
                .submit(MAX_PICKED_SIDE, MAX_PICKED_SIDE)
                .get(20, TimeUnit.SECONDS)
        } catch (e: Throwable) {
            null
        }
    }

    /**
     * Ma trận EXIF đủ 8 orientation từ byte đã đọc: xoay
     * 0/90/180/270 và lật gương (ảnh selfie thường gắn
     * FLIP_HORIZONTAL). Null khi NORMAL/không có EXIF.
     */
    private fun exifMatrix(bytes: ByteArray): Matrix? {
        return try {
            val orientation = ByteArrayInputStream(bytes).use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }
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
        } catch (e: Throwable) {
            null
        }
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

    /** Biên trong suốt phần lớn + có vùng trong suốt đáng kể. */
    private fun hasTransparency(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        if (w == 0 || h == 0) return false
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        var borderTotal = 0
        var borderTransparent = 0
        var transparent = 0
        for (y in 0 until h) {
            for (x in 0 until w) {
                val alpha = pixels[y * w + x] ushr 24
                if (alpha < 128) transparent++
                if (x == 0 || y == 0 || x == w - 1 || y == h - 1) {
                    borderTotal++
                    if (alpha < 128) borderTransparent++
                }
            }
        }
        return borderTotal > 0 &&
            borderTransparent > borderTotal * 0.6 &&
            transparent > pixels.size * 0.05
    }

    // ---------------- Tách nền ----------------

    private fun segmentForeground() {
        val bitmap = pickedBitmap
        if (bitmap == null) {
            Toast.makeText(
                this, R.string.maker_pick_first, Toast.LENGTH_SHORT,
            ).show()
            return
        }
        val generation = ++segmentGeneration
        status.text = getString(R.string.maker_segmenting)
        if (pickedHasTransparency) {
            // Ảnh đã tách nền sẵn: giữ alpha gốc, chỉ dọn mảnh
            // dư/lỗ thân/cắt sát qua core.
            Thread {
                val cutout = try {
                    val pixels = bitmapPixels(bitmap)
                    StickerMakerCore.fromForegroundAlpha(
                        pixels, bitmap.width, bitmap.height,
                    )
                } catch (e: Throwable) {
                    null
                }
                applyCutout(cutout, generation)
            }.start()
            return
        }
        try {
            val options = SubjectSegmenterOptions.Builder()
                .enableForegroundConfidenceMask()
                .enableForegroundBitmap()
                .build()
            val segmenter = SubjectSegmentation.getClient(options)
            segmenter.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { result ->
                    segmenter.close()
                    Thread {
                        val cutout = try {
                            val pixels = bitmapPixels(bitmap)
                            val mask = result
                                .foregroundConfidenceMask
                            val fromMask = if (mask != null &&
                                mask.capacity() >=
                                bitmap.width * bitmap.height
                            ) {
                                val confidence = FloatArray(
                                    bitmap.width * bitmap.height,
                                )
                                val duplicate = mask.duplicate()
                                duplicate.rewind()
                                duplicate.get(confidence)
                                StickerMakerCore.fromConfidenceMask(
                                    pixels, bitmap.width,
                                    bitmap.height, confidence,
                                )
                            } else {
                                null
                            }
                            fromMask ?: result.foregroundBitmap
                                ?.let { fg ->
                                    val fgPixels = bitmapPixels(
                                        downscaleTo(fg, bitmap),
                                    )
                                    val confidence = FloatArray(
                                        fgPixels.size,
                                    ) {
                                        (fgPixels[it] ushr 24) /
                                            255f
                                    }
                                    StickerMakerCore
                                        .fromConfidenceMask(
                                            pixels, bitmap.width,
                                            bitmap.height,
                                            confidence,
                                        )
                                } ?: StickerMakerCore
                                .fromBackgroundFlood(
                                    pixels, bitmap.width,
                                    bitmap.height,
                                )
                        } catch (e: Throwable) {
                            floodCutout(bitmap)
                        }
                        applyCutout(cutout, generation)
                    }.start()
                }
                .addOnFailureListener {
                    segmenter.close()
                    Thread {
                        applyCutout(floodCutout(bitmap), generation)
                    }.start()
                }
        } catch (e: Throwable) {
            Thread {
                applyCutout(floodCutout(bitmap), generation)
            }.start()
        }
    }

    private fun floodCutout(
        bitmap: Bitmap,
    ): StickerMakerCore.Cutout? = try {
        StickerMakerCore.fromBackgroundFlood(
            bitmapPixels(bitmap), bitmap.width, bitmap.height,
        )
    } catch (e: Throwable) {
        null
    }

    private fun bitmapPixels(bitmap: Bitmap): IntArray {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(
            pixels, 0, bitmap.width, 0, 0,
            bitmap.width, bitmap.height,
        )
        return pixels
    }

    /** Kéo bitmap về đúng kích thước bitmap đích nếu lệch. */
    private fun downscaleTo(src: Bitmap, target: Bitmap): Bitmap =
        if (src.width == target.width &&
            src.height == target.height
        ) {
            src
        } else {
            Bitmap.createScaledBitmap(
                src, target.width, target.height, true,
            )
        }

    /**
     * Áp kết quả cắt: cắt sát hộp bao chủ thể (chừa đệm 4%)
     * để sticker dáng đầy khung thay vì chủ thể nhỏ giữa ảnh
     * gốc. Null = báo thật chưa tách được, không cho lưu.
     */
    private fun applyCutout(
        cutout: StickerMakerCore.Cutout?,
        generation: Int,
    ) {
        val trimmedBitmap = try {
            cutout?.let {
                val trimmed = StickerMakerCore.trim(
                    it.pixels, it.width, it.height,
                ) ?: return@let null
                Bitmap.createBitmap(
                    trimmed.pixels, trimmed.width, trimmed.height,
                    Bitmap.Config.ARGB_8888,
                )
            }
        } catch (e: Throwable) {
            null
        }
        runOnUiThread {
            if (generation != segmentGeneration ||
                isFinishing || isDestroyed
            ) {
                return@runOnUiThread
            }
            if (trimmedBitmap != null) {
                segmentedBitmap = trimmedBitmap
                segmentOk = true
                preview.setImageBitmap(trimmedBitmap)
                status.text = getString(R.string.maker_segmented)
            } else {
                segmentOk = false
                segmentedBitmap = null
                pickedBitmap?.let { preview.setImageBitmap(it) }
                status.text = getString(R.string.maker_no_subject)
            }
        }
    }

    // ---------------- Lưu ----------------

    /** Chủ thể vào khung vuông 512 trong suốt, đệm 14px. */
    private fun toSquare512(src: Bitmap): Bitmap {
        val square = Bitmap.createBitmap(
            512, 512, Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(square)
        val inner = 512 - 2 * SQUARE_MARGIN
        val scale = inner.toFloat() / maxOf(src.width, src.height)
        val w = maxOf(1, (src.width * scale).roundToInt())
        val h = maxOf(1, (src.height * scale).roundToInt())
        val dst = Rect(
            (512 - w) / 2, (512 - h) / 2,
            (512 + w) / 2, (512 + h) / 2,
        )
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(src, null, dst, paint)
        return square
    }

    private fun saveSticker() {
        // Chỉ lưu khi đã tách nền xong; không lưu ảnh gốc làm
        // sticker (ảnh gốc gửi đi thành ảnh thường).
        val bitmap = segmentedBitmap
        if (bitmap == null || !segmentOk) {
            Toast.makeText(
                this, R.string.maker_segment_first,
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        Thread {
            val ok = try {
                val square = toSquare512(bitmap)
                val out = ByteArrayOutputStream()
                // WebP lossless (API 30+) giữ mép alpha sạch;
                // máy cũ q95 thay vì q90 cũ cho đỡ quầng nén.
                val format = if (Build.VERSION.SDK_INT >= 30) {
                    Bitmap.CompressFormat.WEBP_LOSSLESS
                } else {
                    Bitmap.CompressFormat.WEBP
                }
                val compressed = square.compress(format, 95, out)
                val bytes = out.toByteArray()
                if (!compressed || bytes.isEmpty()) {
                    false
                } else {
                    StickerStore.addMySticker(this, bytes, "webp")
                    true
                }
            } catch (e: Throwable) {
                false
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) {
                    return@runOnUiThread
                }
                if (ok) {
                    Toast.makeText(
                        this, R.string.maker_saved,
                        Toast.LENGTH_SHORT,
                    ).show()
                    finish()
                } else {
                    Toast.makeText(
                        this, R.string.maker_save_failed,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }.start()
    }

    companion object {
        /** Cạnh dài tối đa ảnh chọn vào tách nền (đủ nét 512). */
        private const val MAX_PICKED_SIDE = 1024

        /** Trần byte file ảnh đọc vào (chống OOM). */
        private const val MAX_IMAGE_BYTES = 64L * 1024 * 1024

        /** Trần cạnh khai trong header ảnh (chống ảnh giả). */
        private const val MAX_DIMENSION = 32768

        /** Đệm quanh chủ thể trong khung vuông 512. */
        private const val SQUARE_MARGIN = 14
    }
}
