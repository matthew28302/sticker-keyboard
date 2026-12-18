package androidx.core.content

import android.content.Context
import android.net.Uri
import java.io.File

/** Stub FileProvider tối thiểu cho harness JVM import v3.9. */
object FileProvider {
    fun getUriForFile(
        context: Context,
        authority: String,
        file: File,
    ): Uri = Uri.fromFile(file)
}
