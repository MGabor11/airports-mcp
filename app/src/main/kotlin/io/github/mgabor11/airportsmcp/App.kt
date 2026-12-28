package io.github.mgabor11.airportsmcp

import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.transport.serveStdio
import io.ktor.client.engine.java.Java
import kotlinx.coroutines.runBlocking

fun main() {
    // kotlin-logging, which the SDK uses, prints a startup message to stdout. It reads this setting once, so it has
    // to be set before the first SDK class loads.
    System.setProperty("kotlin-logging.logStartupMessage", "false")

    // Closing the API client when the client disconnects also stops its threads, so the program can end.
    AirportsApi(Java.create(), userAgent = "$SERVER_NAME/$SERVER_VERSION").use { api ->
        runBlocking { serveStdio(createServer(api)) }
    }
}
