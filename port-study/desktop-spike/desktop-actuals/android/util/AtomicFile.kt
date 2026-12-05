package android.util

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Desktop stand-in for android.util.AtomicFile: write a sibling file, then move it into place. */
class AtomicFile(val baseFile: File) {
    private val newFile = File(baseFile.path + ".new")
    fun startWrite(): FileOutputStream { baseFile.parentFile?.mkdirs(); return FileOutputStream(newFile) }
    fun finishWrite(out: FileOutputStream?) {
        out ?: return
        out.fd.sync(); out.close()
        Files.move(newFile.toPath(), baseFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
    fun failWrite(out: FileOutputStream?) { runCatching { out?.close() }; newFile.delete() }
    fun openRead(): FileInputStream { if (newFile.exists() && !baseFile.exists()) newFile.renameTo(baseFile); return FileInputStream(baseFile) }
    fun readFully(): ByteArray = openRead().use { it.readBytes() }
    fun delete() { baseFile.delete(); newFile.delete() }
}
