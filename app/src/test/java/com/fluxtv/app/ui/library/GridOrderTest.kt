package com.fluxtv.app.ui.library

import com.fluxtv.app.data.xtream.LibraryItem
import com.fluxtv.app.data.xtream.LibraryKind
import org.junit.Assert.assertEquals
import org.junit.Test

class GridOrderTest {
    private fun item(id: String, name: String, year: Int? = null, rating: Double? = null, added: Long = 0) =
        LibraryItem(LibraryKind.SERIES, id, name, null, null, rating, year, null, added)

    private val items = listOf(
        item("1", "|MULTI| Win the Wilderness: Alaska", year = 2019, rating = 6.0, added = 300),
        item("2", "|MULTI| Girls Incarcerated", year = 2018, rating = 7.0, added = 0),
        item("3", "|FR| Élite", year = null, rating = 7.5, added = 500),
        item("4", "|MULTI| The Lying Life of Adults", year = 2023, rating = null, added = 100)
    )

    private fun ids(order: GridOrder) = order.sort(items).map { it.id }

    @Test fun providersOrderIsKept() = assertEquals(listOf("1", "2", "3", "4"), ids(GridOrder.PROVIDER))

    @Test fun byNameIgnoresLabelsCaseAndAccents() = assertEquals(listOf("3", "2", "4", "1"), ids(GridOrder.NAME))

    @Test fun newestFirstWithUnknownLast() = assertEquals(listOf("3", "1", "4", "2"), ids(GridOrder.NEWEST))

    @Test fun byYearNewestFirstUnknownLast() = assertEquals(listOf("4", "1", "2", "3"), ids(GridOrder.YEAR))

    @Test fun topRatedFirstUnknownLast() = assertEquals(listOf("3", "2", "1", "4"), ids(GridOrder.RATING))

    @Test fun theButtonGoesRoundAllOrders() {
        var order = GridOrder.PROVIDER
        val seen = mutableListOf<GridOrder>()
        repeat(GridOrder.entries.size) { order = order.next; seen.add(order) }
        assertEquals(GridOrder.entries.toSet(), seen.toSet())
        assertEquals(GridOrder.PROVIDER, order)
    }

    @Test fun savedNamesComeBack() {
        assertEquals(GridOrder.NAME, GridOrder.named("NAME"))
        assertEquals(GridOrder.PROVIDER, GridOrder.named(null))
        assertEquals(GridOrder.PROVIDER, GridOrder.named("gone"))
    }

    @Test fun pageJumpsKeepTheColumn() {
        // 769 series in 5 columns, 2 rows showing: 10 a page.
        assertEquals(12, pageJumpTarget(2, 769, 5, 2, down = true))
        assertEquals(2, pageJumpTarget(12, 769, 5, 2, down = false))
        // Near the top: the first row, same column.
        assertEquals(3, pageJumpTarget(8, 769, 5, 2, down = false))
        // Near the end: the last card.
        assertEquals(768, pageJumpTarget(762, 769, 5, 2, down = true))
        assertEquals(0, pageJumpTarget(0, 0, 5, 2, down = true))
    }
}
