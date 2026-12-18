package android.content

import java.io.File

/**
 * Stub tối thiểu android.content.Context cho harness JVM thật
 * (KlipyAnimatedR2Harness): KlipyClient chỉ dùng cacheDir.
 * Biên dịch harness KHÔNG kèm android.jar để tránh trùng lớp;
 * trên Android thật Context của hệ thống được dùng.
 */
open class Context {
    open val cacheDir: File = File(System.getProperty("java.io.tmpdir"))
}
