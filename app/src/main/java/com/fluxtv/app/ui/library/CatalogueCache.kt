package com.fluxtv.app.ui.library

import com.fluxtv.app.data.xtream.Saved
import com.fluxtv.app.data.xtream.SeriesDetails

/**
 * What Movies and Series read from the provider, kept for [maxAgeMs] so that going back and forth
 * does not ask again: the categories, what each category holds, searches, and films' and series'
 * pages. The one used longest ago goes first.
 *
 * It is held while a film plays, on the same Java heap as the film's buffer. Counted by entries
 * alone (40 of them), a large account's categories of a few thousand films each could hold well over
 * a hundred thousand films, tens of megabytes, beside a buffer capped at 48 MB on a box whose apps
 * get 192 MB. So it is counted by the films, series and episodes it holds too, at most [maxItems],
 * and [trim] lets go of all but the categories ([put]'s `keep`) when a film starts on such a box.
 */
class CatalogueCache(
    private val maxEntries: Int,
    private val maxItems: Int,
    private val maxAgeMs: Long
) {
    private class Entry(val value: Any, val atMs: Long, val items: Int, val keep: Boolean)

    // In the order of use, the one used longest ago first.
    private val entries = LinkedHashMap<String, Entry>(32, 0.75f, true)

    /** How many films, series and episodes it holds now. */
    var items: Int = 0
        private set

    val size: Int @Synchronized get() = entries.size

    /** What [key] holds, if it was put less than [maxAgeMs] before [nowMs]. */
    @Synchronized
    fun get(key: String, nowMs: Long): Any? {
        val entry = entries[key] ?: return null
        if (nowMs - entry.atMs < maxAgeMs) return entry.value
        remove(key)
        return null
    }

    /**
     * Keeps [value] under [key], letting go of the ones used longest ago while there are more than
     * [maxEntries], or more than [maxItems] films, series and episodes, in all. [keep]: small, and
     * kept by [trim] (the list of categories).
     */
    @Synchronized
    fun put(key: String, value: Any, nowMs: Long, keep: Boolean = false) {
        remove(key)
        val entry = Entry(value, nowMs, itemsIn(value), keep)
        entries[key] = entry
        items += entry.items
        val iterator = entries.entries.iterator()
        while ((entries.size > maxEntries || items > maxItems) && entries.size > 1 && iterator.hasNext()) {
            val eldest = iterator.next()
            // What was just put stays, however large: it is what is on screen.
            if (eldest.key == key) continue
            items -= eldest.value.items
            iterator.remove()
        }
    }

    /** Lets go of everything but what [put] was told to keep. */
    @Synchronized
    fun trim() {
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next().value
            if (entry.keep) continue
            items -= entry.items
            iterator.remove()
        }
    }

    @Synchronized
    fun clear() {
        entries.clear()
        items = 0
    }

    private fun remove(key: String) {
        entries.remove(key)?.let { items -= it.items }
    }

    companion object {
        /** A list counts its films or series; a series' page its episodes; anything else one. */
        fun itemsIn(value: Any): Int = when (value) {
            is Collection<*> -> maxOf(1, value.size)
            is SeriesDetails -> maxOf(1, value.seasons.sumOf { it.episodes.size })
            is Saved<*> -> value.value?.let(::itemsIn) ?: 1
            else -> 1
        }
    }
}
