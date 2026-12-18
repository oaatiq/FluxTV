package com.fluxtv.app.data.cache

import android.util.AtomicFile
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * [AtomicFile.finishWrite]'s work, done so that it succeeds where a plain rename would not: the
 * stream is closed first, and the new file replaces the old one even where [File.renameTo] refuses
 * to (Windows, a base file that is already there; on Android rename(2) replaces it, atomically as
 * before — a write cut short by the power leaves the previous file).
 */
internal fun commitAtomic(stream: FileOutputStream, base: File) {
    stream.close()
    val newFile = File(base.path + ".new")
    if (!newFile.renameTo(base)) {
        Files.move(
            newFile.toPath(), base.toPath(),
            StandardCopyOption.REPLACE_EXISTING
        )
    }
}
