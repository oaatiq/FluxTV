package com.fluxtv.app.ui.library

import com.fluxtv.app.data.xtream.LanguageTags
import com.fluxtv.app.data.xtream.LibraryItem
import com.fluxtv.app.data.xtream.XtreamLibrary

/**
 * The order a category's posters are in. A category of 769 series in the provider's order left
 * nothing to do but press ▼ through it; these put what is looked for first. Kept in the settings.
 */
enum class GridOrder(val label: String) {
    PROVIDER("Provider's order"),
    NEWEST("Newest first"),
    NAME("A–Z"),
    YEAR("By year"),
    RATING("Top rated");

    /** The order after this one, for the one button that goes through them. */
    val next: GridOrder get() = entries[(ordinal + 1) % entries.size]

    /** [items] in this order; those it cannot tell apart stay in the provider's order. */
    fun sort(items: List<LibraryItem>): List<LibraryItem> = when (this) {
        PROVIDER -> items
        // Without its language label, so that "|FR| Lupin" goes under L.
        NAME -> items.map { XtreamLibrary.fold(LanguageTags.split(it.name).rest) to it }.sortedBy { it.first }.map { it.second }
        // Nothing known goes last, rather than first as 0 would.
        NEWEST -> items.sortedByDescending { it.addedSec.takeIf { s -> s > 0 } ?: Long.MIN_VALUE }
        YEAR -> items.sortedByDescending { it.year ?: Int.MIN_VALUE }
        RATING -> items.sortedByDescending { it.rating ?: Double.NEGATIVE_INFINITY }
    }

    companion object {
        fun named(name: String?): GridOrder = entries.firstOrNull { it.name == name } ?: PROVIDER
    }
}

/**
 * Where a page jump (CH+ / CH−, Page up / Page down) puts the focus in a grid of [count] cards in
 * [columns] columns of which [rows] rows show: that many rows up or down in the same column, or as far
 * as there is. [index]: the card the focus is on.
 */
fun pageJumpTarget(index: Int, count: Int, columns: Int, rows: Int, down: Boolean): Int {
    if (count <= 0) return 0
    val step = columns.coerceAtLeast(1) * rows.coerceAtLeast(1)
    val from = index.coerceIn(0, count - 1)
    return if (down) {
        (from + step).coerceAtMost(count - 1)
    } else {
        val to = from - step
        if (to >= 0) to else from % columns.coerceAtLeast(1)
    }
}
