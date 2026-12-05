package android.net

import java.net.URI

/** Desktop stand-in for the parts of android.net.Uri the shared code reads. */
class Uri private constructor(private val uri: URI?) {
    val path: String? get() = uri?.path
    val host: String? get() = uri?.host
    val scheme: String? get() = uri?.scheme
    override fun toString(): String = uri?.toString().orEmpty()
    companion object {
        @JvmStatic fun parse(s: String): Uri = Uri(runCatching { URI(s) }.getOrNull())
    }
}
