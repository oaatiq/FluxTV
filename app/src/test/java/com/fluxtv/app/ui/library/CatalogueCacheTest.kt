package com.fluxtv.app.ui.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CatalogueCacheTest {

    private val hour = 3_600_000L

    private fun films(n: Int) = List(n) { "film $it" }

    @Test
    fun keepsWhatWasReadForAWhile() {
        val cache = CatalogueCache(maxEntries = 40, maxItems = 1_000, maxAgeMs = 3 * hour)
        cache.put("items|1", films(10), nowMs = 0)
        assertNotNull(cache.get("items|1", nowMs = 2 * hour))
        assertNull(cache.get("items|1", nowMs = 3 * hour))
        assertEquals(0, cache.items)
    }

    @Test
    fun aFewLargeCategoriesDoNotFillTheMemory() {
        // Counted by films: four categories of 400 do not all fit in 1 000.
        val cache = CatalogueCache(maxEntries = 40, maxItems = 1_000, maxAgeMs = 3 * hour)
        for (i in 1..4) cache.put("items|$i", films(400), nowMs = 0)
        assertEquals(2, cache.size)
        assertEquals(800, cache.items)
        // The ones read longest ago went first.
        assertNull(cache.get("items|1", nowMs = 0))
        assertNull(cache.get("items|2", nowMs = 0))
        assertNotNull(cache.get("items|4", nowMs = 0))
    }

    @Test
    fun theOneUsedLongestAgoGoesFirst() {
        val cache = CatalogueCache(maxEntries = 2, maxItems = 1_000, maxAgeMs = 3 * hour)
        cache.put("a", films(1), nowMs = 0)
        cache.put("b", films(1), nowMs = 0)
        cache.get("a", nowMs = 0)
        cache.put("c", films(1), nowMs = 0)
        assertNotNull(cache.get("a", nowMs = 0))
        assertNull(cache.get("b", nowMs = 0))
    }

    @Test
    fun aCategoryLargerThanTheWholeCacheIsStillKeptWhileShown() {
        val cache = CatalogueCache(maxEntries = 40, maxItems = 1_000, maxAgeMs = 3 * hour)
        cache.put("items|1", films(10), nowMs = 0)
        cache.put("items|huge", films(5_000), nowMs = 0)
        assertNull(cache.get("items|1", nowMs = 0))
        assertNotNull(cache.get("items|huge", nowMs = 0))
    }

    @Test
    fun trimKeepsOnlyTheCategories() {
        val cache = CatalogueCache(maxEntries = 40, maxItems = 10_000, maxAgeMs = 3 * hour)
        cache.put("cat|MOVIES", films(30), nowMs = 0, keep = true)
        cache.put("items|1", films(500), nowMs = 0)
        cache.put("search|star", films(20), nowMs = 0)
        cache.trim()
        assertNotNull(cache.get("cat|MOVIES", nowMs = 0))
        assertNull(cache.get("items|1", nowMs = 0))
        assertNull(cache.get("search|star", nowMs = 0))
        assertEquals(30, cache.items)
    }

    @Test
    fun puttingTheSameKeyAgainCountsItOnce() {
        val cache = CatalogueCache(maxEntries = 40, maxItems = 10_000, maxAgeMs = 3 * hour)
        cache.put("items|1", films(100), nowMs = 0)
        cache.put("items|1", films(50), nowMs = 0)
        assertEquals(50, cache.items)
        cache.clear()
        assertEquals(0, cache.items)
    }
}
