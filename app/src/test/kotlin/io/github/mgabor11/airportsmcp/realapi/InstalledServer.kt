package io.github.mgabor11.airportsmcp.realapi

import io.modelcontextprotocol.kotlin.sdk.client.Client
import io.modelcontextprotocol.kotlin.sdk.client.StdioClientTransport
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import kotlinx.coroutines.runBlocking
import kotlinx.io.asSink
import kotlinx.io.asSource
import kotlinx.io.buffered
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.util.concurrent.TimeUnit

/** The JUnit tag that keeps these tests out of `./gradlew build`. The same as in app/build.gradle.kts. */
internal const val REAL_API = "real-api"

private const val STOP_SECONDS = 10L

/** Starts the script that `installDist` creates, which is also what an MCP client such as Claude Code starts. */
internal fun startInstalledServer(): Process {
    return ProcessBuilder(gradleProperty("installedServer"))
        // Otherwise the script would take whatever Java it finds on this machine.
        .apply { environment()["JAVA_HOME"] = System.getProperty("java.home") }
        // Left unread in a pipe, the logs could fill it up and block the server.
        .redirectError(ProcessBuilder.Redirect.appendTo(File(gradleProperty("serverLog"))))
        .start()
}

/** A value that the Gradle task of these tests passes on. */
internal fun gradleProperty(name: String): String =
    checkNotNull(System.getProperty(name)) { "Run these tests with ./gradlew realApiTest or ./gradlew toolChoiceTest" }

/** Waits for the end of the process, and returns false if it had to be killed. */
internal fun Process.endsByItself(): Boolean {
    if (waitFor(STOP_SECONDS, TimeUnit.SECONDS)) return true
    destroyForcibly().waitFor()
    return false
}

/** An MCP client that is connected to a server process of its own. */
internal class InstalledServer private constructor(
    private val process: Process,
    val client: Client,
) : AutoCloseable {

    suspend fun callTool(name: String, arguments: JsonObject): CallToolResult =
        client.callTool(CallToolRequest(CallToolRequestParams(name = name, arguments = arguments)))

    override fun close() {
        try {
            runBlocking { client.close() }
        } finally {
            process.endsByItself()
        }
    }

    companion object {
        fun connect(): InstalledServer {
            val process = startInstalledServer()
            val client = Client(Implementation(name = "real-api-test", version = "1.0.0"))
            val transport = StdioClientTransport(
                input = process.inputStream.asSource().buffered(),
                output = process.outputStream.asSink().buffered(),
            )
            var connected = false
            try {
                runBlocking { client.connect(transport) }
                connected = true
            } finally {
                // Nobody gets to close a server that never connected.
                if (!connected) process.destroyForcibly().waitFor()
            }
            return InstalledServer(process, client)
        }
    }
}
