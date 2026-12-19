package com.fluxtv.app.playback

/**
 * A set of at most [max] keys: the most recently used ones. A lookup counts as a use, so the
 * addresses in play — the stream being tuned to, and the ones returned to — keep their places
 * while records no longer asked about make room for new ones (MTV-030: an auxiliary history that
 * would otherwise grow with every address a long session happens upon is bounded by recency,
 * after the manner of [RememberedPlaylists]' copies and [StreamTypeStore]'s stream types).
 *
 * Thread discipline stays with the owner, as with the plain collections these stand in for.
 */
internal class RecencyCappedSet(private val max: Int) {

    private val members = object : LinkedHashMap<String, Unit>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Unit>) = size > max
    }

    /** Whether [key] is one of the set, counted as a use of it. */
    operator fun contains(key: String): Boolean = members[key] != null

    /** Puts [key] in the set, the least recently used one out when it is full. True when newly added. */
    fun add(key: String): Boolean = members.put(key, Unit) == null

    /** Takes [key] out, if it was one of the set. */
    fun remove(key: String) {
        members.remove(key)
    }

    /** Takes each of [keys] out, if it was one of the set. */
    fun removeAll(keys: Iterable<String>) {
        for (key in keys) members.remove(key)
    }

    /** How many keys the set holds at the moment. */
    val size: Int get() = members.size
}

/**
 * A map of at most [max] keys, the most recently used ones: written on a fault, read when a copy
 * is served or its age asked for. A read counts as a use, so the limits of addresses still being
 * opened stay while the rest make room (MTV-030). Thread discipline stays with the owner.
 */
internal class RecencyCappedMap(private val max: Int) {

    private val values = object : LinkedHashMap<String, Long>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>) = size > max
    }

    /** The value of [key], counted as a use of it. */
    operator fun get(key: String): Long? = values[key]

    /** Puts [value] at [key], the least recently used one out when the map is full. */
    operator fun set(key: String, value: Long) {
        values[key] = value
    }
}
