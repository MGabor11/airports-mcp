package io.github.mgabor11.airportsmcp.transport

import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.api.TEST_USER_AGENT
import io.github.mgabor11.airportsmcp.api.engineAnswering
import io.github.mgabor11.airportsmcp.createServer
import io.ktor.client.HttpClient
import io.ktor.client.engine.java.Java
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.accept
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.modelcontextprotocol.kotlin.sdk.server.Server
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.ArgumentsProvider
import org.junit.jupiter.params.provider.ArgumentsSource
import org.junit.jupiter.params.support.ParameterDeclarations
import java.util.stream.Stream

private const val LIST_TOOLS = """{"jsonrpc":"2.0","id":1,"method":"tools/list"}"""

/** The answers that a normal MCP client never sees. The client tests call the tools over HTTP. */
@Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class HttpTransportTest {

    @Test
    fun `when health is requested then answer ok without calling the API`() {
        // Given
        val engine = engineAnswering(body = "")

        // When
        val (actualStatus, actualBody) = AirportsApi(engine, TEST_USER_AGENT).use { api ->
            request(createServer(api)) { baseUrl -> get("$baseUrl/health").let { it.status to it.bodyAsText() } }
        }

        // Then
        assertEquals(HttpStatusCode.OK, actualStatus)
        assertEquals("ok", actualBody)
        assertTrue(engine.requestHistory.isEmpty())
    }

    @Test
    fun `when client opens a stream with GET then refuse it because the server is stateless`() {
        // When
        val actualStatus = requestStatus { baseUrl -> get("$baseUrl/mcp").status }

        // Then
        assertEquals(HttpStatusCode.MethodNotAllowed, actualStatus)
    }

    @Test
    fun `when host is allowed then answer`() {
        // When
        val actualStatus = requestStatus(allowedHosts = listOf("example.com", "127.0.0.1")) { baseUrl ->
            post("$baseUrl/mcp") { listTools() }.status
        }

        // Then
        assertEquals(HttpStatusCode.OK, actualStatus)
    }

    @Test
    fun `when host is not allowed then refuse the request`() {
        // When
        val actualStatus = requestStatus(allowedHosts = listOf("example.com")) { baseUrl ->
            post("$baseUrl/mcp") { listTools() }.status
        }

        // Then
        assertEquals(HttpStatusCode.Forbidden, actualStatus)
    }

    @Test
    fun `when web page of another site calls the local server then refuse the request`() {
        // When
        val actualStatus = requestStatus { baseUrl ->
            post("$baseUrl/mcp") {
                listTools()
                header(HttpHeaders.Origin, "https://evil.example")
            }.status
        }

        // Then
        assertEquals(HttpStatusCode.Forbidden, actualStatus)
    }

    @ParameterizedTest(name = "{0} gives {1}")
    @ArgumentsSource(HttpSettingsArgumentsProvider::class)
    fun `when environment is valid then read the settings`(
        environment: Map<String, String>,
        expectedSettings: Any,
    ) {
        // When
        val actualSettings = readHttpSettings(environment)

        // Then
        assertEquals(expectedSettings, actualSettings)
    }

    @ParameterizedTest(name = "{0}={1} is refused")
    @ArgumentsSource(InvalidHttpSettingsArgumentsProvider::class)
    fun `when setting is invalid then throw IllegalArgumentException that explains it`(
        name: String,
        value: String,
        expectedMessage: String,
    ) {
        // When
        val actualException = assertThrows(IllegalArgumentException::class.java) {
            readHttpSettings(mapOf(name to value))
        }

        // Then
        assertEquals(expectedMessage, actualException.message)
    }

    private fun requestStatus(
        allowedHosts: List<String>? = null,
        send: suspend HttpClient.(String) -> HttpStatusCode,
    ): HttpStatusCode = AirportsApi(engineAnswering(body = ""), TEST_USER_AGENT).use { api ->
        request(createServer(api), allowedHosts, send)
    }

    private fun <T> request(
        server: Server,
        allowedHosts: List<String>? = null,
        send: suspend HttpClient.(String) -> T,
    ): T = runBlocking {
        withHttpServer(server, allowedHosts) { baseUrl -> HttpClient(Java).use { it.send(baseUrl) } }
    }

    private fun HttpRequestBuilder.listTools() {
        contentType(ContentType.Application.Json)
        accept(ContentType.Application.Json)
        accept(ContentType.Text.EventStream)
        setBody(LIST_TOOLS)
    }
}

/** Starts our web server on a free port, runs [block] with its address, and stops it. */
internal suspend fun <T> withHttpServer(
    server: Server,
    allowedHosts: List<String>? = null,
    block: suspend (baseUrl: String) -> T,
): T {
    val webServer = createHttpServer(server, HttpSettings(port = 0, allowedHosts = allowedHosts))
    webServer.startSuspend(wait = false)
    return try {
        block("http://127.0.0.1:${webServer.engine.resolvedConnectors().single().port}")
    } finally {
        webServer.stopSuspend(gracePeriodMillis = 0, timeoutMillis = 1_000)
    }
}

class HttpSettingsArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(emptyMap<String, String>(), HttpSettings("127.0.0.1", 8080, null)),
        // An empty list of hosts must not turn the check off.
        Arguments.of(mapOf("HOST" to "", "PORT" to " ", "ALLOWED_HOSTS" to ""), HttpSettings("127.0.0.1", 8080, null)),
        Arguments.of(mapOf("HOST" to "0.0.0.0", "PORT" to "1"), HttpSettings("0.0.0.0", 1, null)),
        Arguments.of(mapOf("PORT" to "65535"), HttpSettings("127.0.0.1", 65_535, null)),
        Arguments.of(
            mapOf("ALLOWED_HOSTS" to "airports.example.com, localhost ,[::1]"),
            HttpSettings("127.0.0.1", 8080, listOf("airports.example.com", "localhost", "[::1]")),
        ),
    )
}

class InvalidHttpSettingsArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        invalidPort("abc"),
        invalidPort("0"),
        invalidPort("-1"),
        invalidPort("65536"),
        invalidHost(value = "https://example.com", refused = "https://example.com"),
        invalidHost(value = "example.com:443", refused = "example.com:443"),
        invalidHost(value = "*", refused = "*"),
        invalidHost(value = "example.com,", refused = ""),
    )

    private fun invalidPort(value: String) =
        Arguments.of("PORT", value, "PORT must be a number from 1 to 65535, but it is '$value'")

    private fun invalidHost(value: String, refused: String) = Arguments.of(
        "ALLOWED_HOSTS",
        value,
        "ALLOWED_HOSTS must be host names separated by commas, such as example.com, but it has '$refused'",
    )
}
