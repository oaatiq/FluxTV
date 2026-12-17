package com.fluxtv.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * What a backup or a move to a new device brings back: the settings, where films were stopped and the
 * stream types learned, not the caches fetched again on the first start nor this device's logs.
 */
class BackupRulesTest {

    private fun module(path: String): File = listOf(File(path), File("app", path)).first { it.exists() }

    private fun excluded(file: String, section: String): Set<String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(module("src/main/res/xml/$file"))
        val parent = doc.getElementsByTagName(section).item(0) as Element
        val excludes = parent.getElementsByTagName("exclude")
        return (0 until excludes.length).map { excludes.item(it) as Element }.map {
            assertEquals("file", it.getAttribute("domain"))
            it.getAttribute("path")
        }.toSet()
    }

    private val legacy by lazy { excluded("backup_rules.xml", "full-backup-content") }

    @Test
    fun theCachesAndLogsStayOnTheDeviceUnderEveryAndroid() {
        assertEquals("Android 12 backup", legacy, excluded("data_extraction_rules.xml", "cloud-backup"))
        assertEquals("Android 12 move to a new device", legacy, excluded("data_extraction_rules.xml", "device-transfer"))
        for (name in listOf("playlist_cache.json", "playlist_held_back.json", "guide_cache.json", "diagnostics.jsonl")) {
            assertTrue(name, name in legacy)
            assertTrue("$name as AtomicFile writes it", "$name.new" in legacy && "$name.bak" in legacy)
        }
        assertTrue("diagnostics.json" in legacy)
        assertTrue("last-crash.txt" in legacy)
        for (kept in listOf("watch_progress.json", "stream_types.txt", "datastore")) {
            assertTrue("$kept is backed up", legacy.none { it == kept || it.startsWith("$kept.") || it.startsWith("$kept/") })
        }

        val manifest = module("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:fullBackupContent=\"@xml/backup_rules\""))
        assertTrue(manifest.contains("android:dataExtractionRules=\"@xml/data_extraction_rules\""))
    }

    /** A file added in the app's own folder is backed up unless the rules say otherwise: decide which. */
    @Test
    fun everyFileInTheAppsFolderIsDecidedOn() {
        // A name in quotes, or a constant of the same file's.
        val named = Regex("""File\(\s*(?:context|appContext)\.filesDir\s*,\s*(?:"([^"]+)"|([A-Z_]+))\s*\)""")
        val sources = module("src/main/java").walk().filter { it.isFile && it.extension == "kt" }
        val files = sources.flatMap { source ->
            val text = source.readText()
            named.findAll(text).map { found ->
                found.groupValues[1].ifEmpty {
                    val constant = found.groupValues[2]
                    Regex("""const val $constant\s*=\s*"([^"]+)"""").find(text)!!.groupValues[1]
                }
            }
        }.toSet()
        val kept = setOf("watch_progress.json", "stream_types.txt")
        assertTrue("found the files", "playlist_cache.json" in files && "last-crash.txt" in files)
        for (name in files) assertTrue("$name: backed up or not?", name in kept || name in legacy)
    }
}
