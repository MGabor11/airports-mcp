package io.github.mgabor11.airportsmcp

import io.github.mgabor11.airportsmcp.api.readApiUrl
import io.github.mgabor11.airportsmcp.di.serverModule
import io.github.mgabor11.airportsmcp.transport.HttpSettings
import io.github.mgabor11.airportsmcp.transport.readHttpSettings
import io.github.mgabor11.airportsmcp.transport.requireUsableAddress
import io.github.mgabor11.airportsmcp.transport.serveHttp
import io.github.mgabor11.airportsmcp.transport.serveStdio
import io.modelcontextprotocol.kotlin.sdk.server.Server
import kotlinx.coroutines.runBlocking
import org.koin.dsl.koinApplication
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

    // Unlike startKoin, this makes no global Koin that any class could ask for its dependencies.
    val koin = koinApplication { modules(serverModule(apiUrl)) }.koin
    try {
        val server = koin.get<Server>()
        runBlocking {
            if (httpSettings == null) serveStdio(server) else serveHttp(server, httpSettings)
        }
    } finally {
        // Runs the onClose of each definition, which closes the API client. Koin closes nothing by itself.
        koin.close()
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
