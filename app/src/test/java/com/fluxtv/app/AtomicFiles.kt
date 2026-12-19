package com.fluxtv.app

import android.util.AtomicFile
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** [from] takes the place of [to], as rename(2) does on Android; [File.renameTo] on Windows refuses to. */
private fun rename(from: File, to: File) {
    Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
}

/**
 * Android's own [AtomicFile], except that a second save replaces the first on a Windows PC too. Every
 * test has it (robolectric.properties): the app itself is to leave the files to [AtomicFile]. Saving
 * once went around [AtomicFile.finishWrite] to get these tests through on Windows, and then nothing at
 * all was saved on Android 10 and older (2.1 and 2.2).
 */
@Implements(AtomicFile::class)
class ReplacingAtomicFile {
    companion object {
        @JvmStatic
        @Implementation
        fun rename(source: File, target: File) = com.fluxtv.app.rename(source, target)
    }
}

/**
 * [AtomicFile] as it is up to Android 10 (AOSP's android-10.0.0_r1), which the tests' own Android
 * versions no longer show: the file there is is set aside as ".bak" and the new one is written in its
 * place, where Android 11 and later write a ".new" beside it.
 */
@Implements(AtomicFile::class, isInAndroidSdk = false)
class AtomicFileBeforeAndroid11 {
    private lateinit var base: File
    private lateinit var backup: File

    @Suppress("TestFunctionName")
    @Implementation
    fun __constructor__(baseName: File) {
        base = baseName
        backup = File(baseName.path + ".bak")
    }

    @Implementation
    fun getBaseFile(): File = base

    @Implementation
    fun delete() {
        base.delete()
        backup.delete()
    }

    @Implementation
    fun startWrite(): FileOutputStream {
        if (base.exists()) {
            if (!backup.exists()) rename(base, backup) else base.delete()
        }
        return FileOutputStream(base)
    }

    @Implementation
    fun finishWrite(stream: FileOutputStream?) {
        if (stream == null) return
        sync(stream)
        stream.close()
        backup.delete()
    }

    @Implementation
    fun failWrite(stream: FileOutputStream?) {
        if (stream == null) return
        sync(stream)
        stream.close()
        base.delete()
        if (backup.exists()) rename(backup, base)
    }

    @Implementation
    fun openRead(): FileInputStream {
        if (backup.exists()) {
            base.delete()
            rename(backup, base)
        }
        return FileInputStream(base)
    }

    @Implementation
    fun readFully(): ByteArray = openRead().use { it.readBytes() }

    /** As FileUtils.sync: false, and no error, for a stream that is closed already. */
    private fun sync(stream: FileOutputStream): Boolean = try {
        stream.fd.sync()
        true
    } catch (_: IOException) {
        false
    }
}
