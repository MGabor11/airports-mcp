package io.github.mgabor11.airportsmcp.transport

import io.ktor.server.application.Application
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.mcpStatelessStreamableHttp
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket

private const val DEFAULT_PORT = 8080
internal const val MAX_PORT = 65_535

/** A name or an IPv4 address, or an IPv6 address in brackets. So no scheme, port or wildcard. */
private val hostPattern = Regex("""[A-Za-z0-9.-]+|\[[0-9A-Fa-f:.]+]""")

/** Where the HTTP server listens, and for whom. The defaults keep it private to this computer. */
internal data class HttpSettings(
    /** The address to listen on. */
    val host: String = "127.0.0.1",
    val port: Int = DEFAULT_PORT,
    /** The host names that a client may use for this server. Null means only localhost. */
    val allowedHosts: List<String>? = null,
)

/**
 * Reads the settings from environment variables. An empty one counts as not set. Throws an [IllegalArgumentException]
 * with a message for the user if a value is of no use.
 */
internal fun readHttpSettings(environment: Map<String, String>): HttpSettings {
    fun read(name: String) = environment[name]?.trim()?.ifEmpty { null }

    val defaults = HttpSettings()
    return HttpSettings(
        host = read("HOST") ?: defaults.host,
        port = read("PORT")?.let(::parsePort) ?: defaults.port,
        allowedHosts = read("ALLOWED_HOSTS")?.let(::parseHosts),
    )
}

private fun parsePort(text: String): Int {
    val port = text.toIntOrNull()
    require(port != null && port in 1..MAX_PORT) { "PORT must be a number from 1 to $MAX_PORT, but it is '$text'" }
    return port
}

private fun parseHosts(text: String): List<String> =
    text.split(',').map { it.trim() }.onEach { host ->
        require(host.matches(hostPattern)) {
            "ALLOWED_HOSTS must be host names separated by commas, such as example.com, but it has '$host'"
        }
    }

/**
 * Throws an [IllegalArgumentException] with a message for the user if the server can't listen on this address, for
 * example because another program uses the port. Ktor's CIO engine also reports that from a thread of its own, where
 * we can't catch it, so without this check the user would get two stack traces.
 */
internal fun HttpSettings.requireUsableAddress() {
    try {
        ServerSocket().use { it.bind(InetSocketAddress(host, port)) }
    } catch (e: IOException) {
        throw IllegalArgumentException("Can't listen on HOST '$host' and PORT $port: ${e.message}", e)
    }
}

/** Serves any number of clients over HTTP, until the program is stopped. */
internal suspend fun serveHttp(server: Server, settings: HttpSettings) {
    createHttpServer(server, settings).startSuspend(wait = true)
}

/** A web server that isn't started yet, so a test can start and stop it. */
internal fun createHttpServer(
    server: Server,
    settings: HttpSettings,
): EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration> =
    embeddedServer(CIO, port = settings.port, host = settings.host) {
        airportsMcp(server, settings.allowedHosts)
    }

private fun Application.airportsMcp(server: Server, allowedHosts: List<String>?) {
    // Stateless: every request stands on its own, so any copy of this program can answer it. The SDK opens a session
    // for each request and closes it afterwards, so all of them can share one server.
    //
    // The SDK refuses a request for any other host with 403. Without that, a web page could point its own domain at
    // 127.0.0.1, and use the browser to talk to a server that only listens on this computer (DNS rebinding).
    //
    // A browser also sends the site of the page as the Origin. The SDK stops checking that once it gets allowedHosts,
    // so pass the origins too. It compares only the host names, so the scheme doesn't matter.
    mcpStatelessStreamableHttp(
        path = "/mcp",
        allowedHosts = allowedHosts,
        allowedOrigins = allowedHosts?.map { "https://$it" },
    ) { server }

    routing {
        // Only says that this program runs. It doesn't ask airportsapi.com, because restarting us wouldn't repair that.
        get("/health") { call.respondText("ok") }
    }
}
