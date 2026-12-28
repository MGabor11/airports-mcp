package io.github.mgabor11.airportsmcp

import io.github.mgabor11.airportsmcp.transport.serveStdio
import kotlinx.coroutines.runBlocking

fun main() {
    // kotlin-logging, which the SDK uses, prints a startup message to stdout. It reads this setting once, so it has
    // to be set before the first SDK class loads.
    System.setProperty("kotlin-logging.logStartupMessage", "false")

    runBlocking { serveStdio(createServer()) }
}
