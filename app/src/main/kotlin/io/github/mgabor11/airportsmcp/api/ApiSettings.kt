package io.github.mgabor11.airportsmcp.api

import java.net.URI
import java.net.URISyntaxException

internal const val DEFAULT_API_URL = "https://airportsapi.com/api"

private const val MAX_PORT = 65_535

/** The names of this computer, as [URI.getHost] returns them. */
private val loopbackHosts = listOf("127.0.0.1", "[::1]", "localhost")

/**
 * Returns the address of the API. Another one than the real API is meant for tests, which put a fake in its place.
 * Throws an [IllegalArgumentException] with a message for the user if the address is of no use.
 */
internal fun readApiUrl(environment: Map<String, String>): String {
    val text = environment["AIRPORTS_API_URL"]?.trim()?.ifEmpty { null } ?: return DEFAULT_API_URL
    val url = try {
        URI(text)
    } catch (_: URISyntaxException) {
        null
    }
    // The message doesn't repeat the address: it could hold a password, and the message ends up in logs.
    require(url != null && url.isSafe() && url.canStartApiUrls()) {
        "AIRPORTS_API_URL must be an https address without a login, query or fragment, such as $DEFAULT_API_URL. " +
            "Plain http is only allowed for this computer, such as http://127.0.0.1:9000/api."
    }
    return text.removeSuffix("/")
}

/** Over plain http, anyone on the way could read the questions and change the answers. */
private fun URI.isSafe(): Boolean = when (scheme?.lowercase()) {
    "https" -> true
    "http" -> host?.lowercase() in loopbackHosts
    else -> false
}

/** Each request adds its own path and query to the address, so it can't have a query or a fragment yet. */
private fun URI.canStartApiUrls(): Boolean =
    host != null && port <= MAX_PORT && listOfNotNull(rawUserInfo, rawQuery, rawFragment).isEmpty()
