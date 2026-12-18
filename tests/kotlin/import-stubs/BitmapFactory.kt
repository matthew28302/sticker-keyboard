package android.graphics

/**
 * Stub BitmapFactory cho harness JVM import v3.9: giả lập decode
 * khung đầu thành công (kiểm chứng cấu trúc PNG/GIF/WebP/JPEG
 * trong StickerImporter vẫn là code thật; decode pixel thật chỉ
 * có trên máy Android).
 */
class Bitmap(val width: Int, val height: Int) {
    fun recycle() {}
}

object BitmapFactory {
    class Options {
        var inJustDecodeBounds: Boolean = false
        var inSampleSize: Int = 1
        var outWidth: Int = -1
        var outHeight: Int = -1
    }

    fun decodeByteArray(
        data: ByteArray,
        offset: Int,
        length: Int,
        opts: Options?,
    ): Bitmap? {
        if (opts != null) {
            opts.outWidth = 64
            opts.outHeight = 64
        }
        return if (opts?.inJustDecodeBounds == true) {
            null
        } else {
            Bitmap(64, 64)
        }
    }
}
