package android.net

/** Stub Uri tối thiểu cho harness JVM import v3.9. */
class Uri private constructor(private val value: String) {
    override fun toString(): String = value

    companion object {
        fun fromFile(file: java.io.File): Uri =
            Uri("file://" + file.absolutePath)
    }
}
