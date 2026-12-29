package io.github.mgabor11.airportsmcp.tools

import io.github.mgabor11.airportsmcp.api.ApiResult
import io.github.mgabor11.airportsmcp.api.Page
import io.github.mgabor11.airportsmcp.api.PageRequest
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.error
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.math.ceil
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

internal const val SOURCE = "airportsapi.com"

/** How exactly a message says how long to wait. */
private val WAIT_STEP = 10.seconds

/** A result with the text in [lines]. CallToolResult.success() has no parameter for structured content. */
internal fun successResult(lines: List<String>, structuredContent: JsonObject) = CallToolResult(
    content = listOf(TextContent(lines.joinToString("\n"))),
    isError = false,
    structuredContent = structuredContent,
)

/**
 * Explains a failure to the model. [notFound] is the whole message for an unknown code. [notProven] is what the model
 * must not conclude when the API gave no usable answer.
 */
internal fun ApiResult.Failure.toToolResult(notFound: String, notProven: String): CallToolResult =
    CallToolResult.error(explain(notFound, notProven))

/** The text of [toToolResult], for a tool that may have to explain more than one failure. */
private fun ApiResult.Failure.explain(notFound: String, notProven: String): String = when (this) {
    ApiResult.NotFound -> notFound
    ApiResult.TimedOut -> "$SOURCE took too long to answer. Try again later."
    is ApiResult.RateLimited -> {
        val wait = retryAfter?.let { "about ${it.roundUpToTenSeconds()} seconds" } ?: "a minute"
        "$SOURCE received too many requests. Wait $wait before trying again."
    }
    ApiResult.InvalidCursor ->
        "$SOURCE did not accept the cursor. Pass on the nextCursor of the previous page unchanged, or leave out " +
            "the cursor to start again from the first page."
    ApiResult.Unavailable ->
        "$SOURCE could not be reached or did not give a usable answer. $notProven Try again later."
}

/** Rounded, so that two requests at the same time don't end in two messages that are almost the same. */
private fun Duration.roundUpToTenSeconds(): Long = (WAIT_STEP * ceil(this / WAIT_STEP)).inWholeSeconds

/** Explains why there is no airport for the [code]. */
internal fun ApiResult.Failure.explainAirport(code: String): String = explain(
    notFound = "$SOURCE has no airport under the code $code. It finds airports by IATA code or by its own " +
        "main code, which is usually the ICAO code, so the airport may still exist under another code. City " +
        "codes such as LON do not work.",
    notProven = "This says nothing about whether the code $code exists.",
)

internal fun countryNotFound(code: String): String =
    "$SOURCE has no country under the code $code. It uses ISO 3166-1 codes of two letters, for example HU, or GB " +
        "for the United Kingdom."

internal fun regionNotFound(code: String): String =
    "$SOURCE has no region under the code $code. It uses ISO 3166-2 codes, for example HU-BU."

/** A word that starts with an accented letter, which the official name most likely has as a capital. */
private val accentedStart = Regex("""(?<!\p{L})[\p{L}&&[^\p{ASCII}]]""")

/** How to search around a bug of the API, or null if the [name] isn't affected. */
internal fun accentHint(name: String?): String? = name?.takeIf { accentedStart.containsMatchIn(it) }?.let {
    "$SOURCE can't find a capital letter with an accent, so search for the part after it: rebro for Örebro."
}

/** How a tool writes the items of its lists. */
internal class ListFormat<T>(
    private val singular: String,
    /** Also the name of the list in the structured content. */
    val plural: String,
    /** One item as one line of text. */
    val toLine: (T) -> String,
    /** One item as structured content. */
    val putFields: JsonObjectBuilder.(T) -> Unit,
) {
    fun count(number: Int): String = if (number == 1) "1 $singular" else "$number $plural"
}

/** [noMatches] is the text for an empty page. That is an answer, not an error. */
internal fun <T> Page<T>.toToolResult(
    format: ListFormat<T>,
    request: PageRequest,
    noMatches: String,
): CallToolResult {
    val heading = when {
        items.isEmpty() -> noMatches
        // The API gives no total, so say how far the list goes. Otherwise the model may take a page for all of it.
        nextCursor != null -> "${format.count(items.size)} on this page, and there are more:"
        request.cursor != null -> "${format.count(items.size)} on this page, which is the last one:"
        else -> "${format.count(items.size)} in total:"
    }
    val lines = listOf(heading) + items.map(format.toLine) + listOfNotNull(
        nextCursor?.let { "For the next page, repeat the call with the same filters and this cursor: $it" },
        "Source: $SOURCE",
    )
    val structuredContent = buildJsonObject {
        putJsonArray(format.plural) {
            items.forEach { item -> addJsonObject { format.putFields(this, item) } }
        }
        nextCursor?.let { put("nextCursor", it) }
        // Some clients show the model only this part. Without the note, it could take an empty list for a proof.
        if (items.isEmpty()) put("note", noMatches)
        put("source", SOURCE)
    }
    return successResult(lines, structuredContent)
}

/** For a list without a code in its path, so it can only be missing if the API changed. */
internal fun listNotFound(format: ListFormat<*>): String =
    "$SOURCE did not find its list of ${format.plural}. This does not mean that there are no such ${format.plural}."

/** The `notProven` text for a list. */
internal fun ListFormat<*>.notProven(request: PageRequest): String {
    val text = "This does not mean that there are no such $plural."
    // The API answers a cursor that belongs to another list with a server error.
    return if (request.cursor == null) text else "$text If it keeps failing, start again without the cursor."
}
