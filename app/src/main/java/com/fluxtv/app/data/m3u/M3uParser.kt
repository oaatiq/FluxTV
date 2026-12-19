package com.fluxtv.app.data.m3u

import java.io.BufferedReader

/** One parsed playlist entry before it is assigned a stable identity and channel number. */
data class M3uEntry(
    val name: String,
    val url: String,
    val logo: String? = null,
    val group: String? = null,
    val tvgId: String? = null,
    val tvgChno: Int? = null,
    val userAgent: String? = null,
    val referer: String? = null,
    /**
     * The name the entry's identity is worked out from, when it differs from [name]. Names used to be
     * cut at their last comma ("Sport 1, HD" came out as "HD"); identities still use the cut form, so
     * the favorites, numbers and last channel stored under them stay where they were.
     */
    val idName: String? = null,
    /** The entry's tvg-name, when it differs from [name]: another name to find it in the guide by. */
    val tvgName: String? = null,
    /** How far the guide's times are off for this entry, in minutes (tvg-shift); null for none. */
    val guideShiftMin: Int? = null
)

/**
 * A parsed playlist: its entries, and the programme guides (XMLTV) its #EXTM3U line names, in the
 * playlist's own order. Players read the guide's address from "url-tvg", "x-tvg-url" or "tvg-url",
 * and one attribute can hold several addresses separated by commas.
 *
 * [notAddresses]: lines that were neither a directive nor a stream's address, and were left out. A
 * server that sends something else in place of its playlist (a web page, "Account expired") gives
 * no entries and only these.
 */
class M3uPlaylist(val entries: List<M3uEntry>, val guideUrls: List<String>, val notAddresses: Int = 0)

/**
 * Tolerant M3U / M3U8 parser.
 *
 * It never throws on bad input: malformed or unparseable entries are skipped so a single bad line
 * cannot make the whole playlist unusable (REQ-PL-006, REQ-PL-007, REQ-REL-002).
 */
object M3uParser {
    private val ATTR = Regex("([A-Za-z0-9_-]+)=\"(.*?)\"")
    private val GUIDE_ATTRIBUTES = setOf("url-tvg", "x-tvg-url", "tvg-url")

    /**
     * A tvg-shift, in hours ("+1", "-2", "1.5"), in minutes; null for none or nonsense. Players move
     * the guide's times by it: a playlist whose guide is in another time zone says so this way.
     */
    private fun shiftMinutes(value: String?): Int? {
        val hours = value?.trim()?.removePrefix("+")?.replace(',', '.')?.toDoubleOrNull() ?: return null
        if (hours.isNaN() || hours < -24 || hours > 24) return null
        return Math.round(hours * 60).toInt().takeIf { it != 0 }
    }

    /**
     * Reads the playlist one line at a time, straight from the download or file. A provider's list
     * can run to tens of megabytes, and holding it as one string, plus the copies that splitting it
     * into lines makes, could run a TV box out of memory. Lines end at \n, \r or \r\n, as before.
     *
     * [onEntry]: each entry as it is read, for a screen to count the channels while they arrive.
     * [keep]: which entries the playlist keeps. The others are dropped as soon as they are read, so a
     * list that holds far more than is wanted of it (a provider's get.php, whose films and episodes
     * can outnumber its channels ten to one) never has to fit in memory whole. [onEntry] still hears
     * of every entry.
     */
    fun parse(
        reader: BufferedReader,
        keep: (M3uEntry) -> Boolean = { true },
        onEntry: (M3uEntry) -> Unit = {}
    ): M3uPlaylist {
        val out = ArrayList<M3uEntry>()
        val guideUrls = ArrayList<String>()
        var notAddresses = 0

        var name: String? = null
        var idName: String? = null
        var logo: String? = null
        var group: String? = null
        var tvgId: String? = null
        var tvgChno: Int? = null
        var userAgent: String? = null
        var referer: String? = null
        var tvgName: String? = null
        var shift: Int? = null
        // A tvg-shift on the #EXTM3U line is for every entry that does not have its own.
        var playlistShift: Int? = null

        fun reset() {
            name = null; idName = null; logo = null; group = null; tvgId = null
            tvgChno = null; userAgent = null; referer = null; tvgName = null; shift = null
        }

        // A group title repeats for every channel of its group, and a logo or tvg-id for every
        // version of a channel (HD, FHD, SD), but each line brought its own copy. Entries share one
        // copy each instead: a refresh holds two playlists at once, the one on screen and the new one.
        val seen = HashMap<String, String>()
        fun shared(s: String?): String? = if (s == null) null else seen.getOrPut(s) { s }

        var first = true
        for (raw in reader.lineSequence()) {
            var line = raw.trim()
            if (first) {
                line = line.removePrefix("﻿").trim()
                first = false
            }
            if (line.isEmpty()) continue
            try {
                when {
                    line.startsWith("#EXTM3U", ignoreCase = true) -> {
                        for (m in ATTR.findAll(line)) {
                            if (m.groupValues[1].lowercase() == "tvg-shift") playlistShift = shiftMinutes(m.groupValues[2])
                            if (m.groupValues[1].lowercase() !in GUIDE_ATTRIBUTES) continue
                            for (url in m.groupValues[2].split(',')) {
                                val clean = url.trim()
                                if (clean.isNotEmpty() && clean !in guideUrls) guideUrls.add(clean)
                            }
                        }
                    }

                    line.startsWith("#EXTINF", ignoreCase = true) -> {
                        // The record boundary: a record that had VLC options but no address must not
                        // pass them to the next one (MTV-020), any more than its other metadata.
                        userAgent = null
                        referer = null
                        val attrs = HashMap<String, String>()
                        for (m in ATTR.findAll(line)) {
                            attrs[m.groupValues[1].lowercase()] = m.groupValues[2]
                        }
                        tvgId = attrs["tvg-id"]?.ifBlank { null }
                        logo = attrs["tvg-logo"]?.ifBlank { null }
                        group = attrs["group-title"]?.ifBlank { null }
                        // A chno of 0 or less is the provider's "none" (MTV-017): not a number to
                        // tune by, so the entry is numbered as if it had none.
                        tvgChno = attrs["tvg-chno"]?.trim()?.toIntOrNull()?.takeIf { it > 0 }
                        tvgName = attrs["tvg-name"]?.trim()?.takeIf { it.isNotBlank() }
                        shift = shiftMinutes(attrs["tvg-shift"])
                        name = titleAt(line, titleComma(line)) ?: tvgName
                        idName = titleAt(line, line.lastIndexOf(',')) ?: tvgName
                    }

                    line.startsWith("#EXTGRP", ignoreCase = true) -> {
                        val v = line.substringAfter(':', "").trim()
                        if (v.isNotEmpty()) group = v
                    }

                    line.startsWith("#EXTVLCOPT", ignoreCase = true) -> {
                        val v = line.substringAfter(':', "")
                        val key = v.substringBefore('=').trim().lowercase()
                        val value = v.substringAfter('=', "").trim()
                        when (key) {
                            "http-user-agent" -> userAgent = value.ifBlank { null }
                            "http-referrer", "http-referer" -> referer = value.ifBlank { null }
                        }
                    }

                    line.startsWith("#") -> { /* #KODIPROP and other directives ignored */ }

                    // Not a channel: a line that is no address cannot be played. Every such line
                    // used to be taken for one, so a web page or a message sent with a 200 in place
                    // of the playlist (a captive portal, a provider's "Account expired") became a
                    // list of "channels" that replaced the real ones. The #EXTINF before it, if any,
                    // is kept for the address that follows.
                    !isStreamAddress(line) -> notAddresses++

                    else -> {
                        val url = line
                        val entryName = name?.takeIf { it.isNotBlank() } ?: url
                        val entryIdName = idName?.takeIf { it.isNotBlank() } ?: url
                        val entry = M3uEntry(
                            entryName, url, logo, group, tvgId, tvgChno, userAgent, referer,
                            idName = entryIdName.takeIf { it != entryName },
                            tvgName = tvgName?.takeIf { it != entryName },
                            guideShiftMin = shift ?: playlistShift
                        )
                        // Only an entry that is kept gets its text shared: the copies of one that is
                        // dropped go with it, rather than staying on in the shared set until the end.
                        if (keep(entry)) {
                            out.add(
                                entry.copy(
                                    logo = shared(entry.logo), group = shared(entry.group), tvgId = shared(entry.tvgId),
                                    userAgent = shared(entry.userAgent), referer = shared(entry.referer),
                                    tvgName = shared(entry.tvgName)
                                )
                            )
                        }
                        reset()
                        onEntry(entry)
                    }
                }
            } catch (_: Exception) {
                reset()
            }
        }
        return M3uPlaylist(out, guideUrls, notAddresses)
    }

    /**
     * Whether [line] is a stream's address: a scheme and "://" (http, https, rtmp, rtsp, udp, rtp…),
     * a file: or content: address, or an absolute path on the device. Text, markup and JSON are not.
     * Checked by hand rather than with a pattern: it runs for every line of lists of tens of
     * thousands of channels.
     */
    internal fun isStreamAddress(line: String): Boolean {
        if (line.startsWith("/")) return true
        val colon = line.indexOf(':')
        if (colon <= 0) return false
        if (!line[0].isAsciiLetter()) return false
        for (i in 1 until colon) {
            val c = line[i]
            if (!c.isAsciiLetter() && c !in '0'..'9' && c != '+' && c != '.' && c != '-') return false
        }
        if (line.startsWith("//", colon + 1)) return colon + 3 < line.length
        return line.regionMatches(0, "file", 0, colon, ignoreCase = true) && colon == 4 ||
            line.regionMatches(0, "content", 0, colon, ignoreCase = true) && colon == 7
    }

    private fun Char.isAsciiLetter() = this in 'a'..'z' || this in 'A'..'Z'

    /**
     * Where an #EXTINF line's title starts: the first comma outside a quoted attribute value. Values
     * and titles can both hold commas of their own (group-title="News, World", "Sport 1, HD"), so
     * neither the first comma nor the last will do. Should attributes follow that comma, it was in
     * an unquoted value or the quotes do not pair up, and the last comma is taken, as it always was.
     */
    private fun titleComma(line: String): Int {
        var quoted = false
        for (i in line.indices) {
            when (line[i]) {
                '"' -> quoted = !quoted
                ',' -> if (!quoted) return if (ATTR.find(line, i + 1) == null) i else line.lastIndexOf(',')
            }
        }
        return line.lastIndexOf(',')
    }

    /** The title that starts after the comma at [comma], or null if there is none. */
    private fun titleAt(line: String, comma: Int): String? =
        if (comma < 0) null else line.substring(comma + 1).trim().takeIf { it.isNotBlank() }
}
