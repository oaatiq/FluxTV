package com.fluxtv.app.ui.easymode

/**
 * The categories before and after [current] in [keys], the order of the whole category list, for the
 * phone's Previous and Next category arrows. Null at either end: the arrows stop there rather than
 * go round. Both null when [current] is not in the list.
 */
internal fun neighborKeys(keys: List<String>, current: String): Pair<String?, String?> {
    val index = keys.indexOf(current)
    if (index < 0) return null to null
    return keys.getOrNull(index - 1) to keys.getOrNull(index + 1)
}
