package android.content

import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream

/**
 * Stub tối thiểu cho harness JVM import v3.9
 * (ImportZipNameV39Harness): StickerStore/StickerImporter chỉ
 * dùng filesDir, assets, packageName. Biên dịch harness KHÔNG
 * kèm android.jar; trên Android thật Context hệ thống được dùng.
 */
open class Context {
    open val filesDir: File =
        File(System.getProperty("java.io.tmpdir"))
    open val cacheDir: File = filesDir
    open val packageName: String = "com.meowlish.stickerkeyboard"
    open val assets: AssetManager = AssetManager()
}

class AssetManager {
    fun list(path: String): Array<String> = emptyArray()
    fun open(name: String): InputStream =
        ByteArrayInputStream(ByteArray(0))
}
