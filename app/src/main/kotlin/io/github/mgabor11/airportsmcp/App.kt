package io.github.mgabor11.airportsmcp

import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.api.DEFAULT_API_URL
import io.github.mgabor11.airportsmcp.transport.HttpSettings
import io.github.mgabor11.airportsmcp.transport.MAX_PORT
import io.github.mgabor11.airportsmcp.transport.readHttpSettings
import io.github.mgabor11.airportsmcp.transport.requireUsableAddress
import io.github.mgabor11.airportsmcp.transport.serveHttp
import io.github.mgabor11.airportsmcp.transport.serveStdio
import io.ktor.client.engine.java.Java
import kotlinx.coroutines.runBlocking
import java.net.URI
import java.net.URISyntaxException
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    // kotlin-logging, which the SDK uses, prints a startup message to stdout. It reads this setting once, so it has
    // to be set before the first SDK class loads.
    System.setProperty("kotlin-logging.logStartupMessage", "false")

    val apiUrl: String
    val httpSettings: HttpSettings?
    try {
        apiUrl = readApiUrl(System.getenv())
        httpSettings = chooseTransport(args.toList(), System.getenv())?.also { it.requireUsableAddress() }
    } catch (e: IllegalArgumentException) {
        System.err.println(e.message)
        exitProcess(1)
    }

    // Closing the API client when the transport ends also stops its threads, so the program can end.
    AirportsApi(Java.create(), userAgent = "$SERVER_NAME/$SERVER_VERSION", baseUrl = apiUrl).use { api ->
        val server = createServer(api)
        runBlocking {
            if (httpSettings == null) serveStdio(server) else serveHttp(server, httpSettings)
        }
    }
}

/**
 * Returns the settings for HTTP if the arguments ask for it, or null for stdio, the default. Throws an
 * [IllegalArgumentException] with a message for the user if an argument or a setting is wrong.
 */
internal fun chooseTransport(args: List<String>, environment: Map<String, String>): HttpSettings? = when (args) {
    emptyList<String>() -> null
    listOf("--http") -> readHttpSettings(environment)
    else -> throw IllegalArgumentException(
        "Unknown arguments: ${args.joinToString(" ")}. Use no argument for stdio, or --http for HTTP.",
    )
}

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
    require(url != null && url.canStartApiUrls()) {
        "AIRPORTS_API_URL must be an http or https address, such as $DEFAULT_API_URL, but it is '$text'"
    }
    return text.removeSuffix("/")
}

/** Each request adds its own path and query to the address, so it can't have a query or a fragment yet. */
private fun URI.canStartApiUrls(): Boolean =
    scheme in listOf("http", "https") && host != null && port <= MAX_PORT && rawQuery == null && rawFragment == null
