package io.github.mgabor11.airportsmcp.e2e

import io.github.mgabor11.airportsmcp.callTool
import io.github.mgabor11.airportsmcp.startInstalledServer
import io.github.mgabor11.airportsmcp.tools.arguments
import io.github.mgabor11.airportsmcp.tools.text
import io.github.mgabor11.airportsmcp.withHttpClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.java.Java
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.io.IOException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.net.ServerSocket
import kotlin.time.Duration.Companion.milliseconds

private val RETRY_PAUSE = 100.milliseconds

/** Starts the installed server with --http. Only the start is new here: HttpClientTest covers the tools over HTTP. */
@Tag(E2E)
@Timeout(60)
class HttpE2eTest {

    private lateinit var api: FakeApi
    private lateinit var process: Process
    private lateinit var baseUrl: String

    @BeforeEach
    fun start() {
        api = FakeApi()
        // The server has to be told its port. Another program could take it in between, but that is very unlikely.
        val port = ServerSocket(0).use { it.localPort }
        baseUrl = "http://127.0.0.1:$port"
        process = startInstalledServer("--http", environment = api.environment + ("PORT" to "$port"))
    }

    @AfterEach
    fun stop() {
        // Unlike over stdio, this server doesn't end when its client disconnects.
        api.use { if (::process.isInitialized) process.destroyForcibly().waitFor() }
    }

    @Test
    fun `when server starts with http then it is healthy and answers a tool call`() = runBlocking {
        // When
        val actualHealth = healthOnceStarted()
        val actualResult = withHttpClient(baseUrl) { it.callTool("get_airport", arguments("code" to "BUD")) }

        // Then
        assertEquals("ok", actualHealth)
        assertEquals(false, actualResult.isError, actualResult.text())
        assertTrue(actualResult.text().startsWith("Budapest Liszt Ferenc International Airport"), actualResult.text())
        assertTrue(api.wireMock.allServeEvents.isNotEmpty(), "the server did not ask the fake API")
    }

    /** Asks for the health until the server listens. The timeout of the test limits how long that may take. */
    private suspend fun healthOnceStarted(): String = HttpClient(Java).use { client ->
        var health: String? = null
        while (health == null) {
            check(process.isAlive) { "The server ended with ${process.exitValue()}, see its log" }
            health = try {
                client.get("$baseUrl/health").bodyAsText()
            } catch (_: IOException) {
                delay(RETRY_PAUSE)
                null
            }
        }
        health
    }
}
