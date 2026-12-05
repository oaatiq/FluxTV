package android.content

import android.net.Uri
import java.io.File
import java.io.InputStream

/** Desktop stand-in: the only things the shared data layer asks of a Context are its folders. */
open class Context(val filesDir: File) {
    val cacheDir: File get() = File(filesDir, "cache").apply { mkdirs() }
    val applicationContext: Context get() = this
    val contentResolver = ContentResolver()
}

class ContentResolver {
    fun openInputStream(uri: Uri): InputStream? = uri.path?.let { File(it).inputStream() }
}
