package io.github.mgabor11.airportsmcp.api

/** The characters the API builds a cursor from. What it means is the API's business. */
internal val cursorPattern = Regex("[A-Za-z0-9_=-]{1,1000}")

/** Which part of a list to fetch. Without a [cursor], that is the first page. */
internal data class PageRequest(
    /** The API allows 1 to 100, and silently replaces anything else. */
    val limit: Int,
    val cursor: String? = null,
)

/** One part of a list. The API never says how long the whole list is. */
internal data class Page<T>(
    val items: List<T>,
    /** Fetches the next page, with the same filters as this one. Null on the last page. */
    val nextCursor: String?,
)
