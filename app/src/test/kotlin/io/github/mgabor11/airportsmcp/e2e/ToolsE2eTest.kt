package io.github.mgabor11.airportsmcp.e2e

import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.anyUrl
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import io.github.mgabor11.airportsmcp.ClientToolCallArgumentsProvider
import io.github.mgabor11.airportsmcp.InstalledServer
import io.github.mgabor11.airportsmcp.server.SERVER_NAME
import io.github.mgabor11.airportsmcp.server.SERVER_VERSION
import io.github.mgabor11.airportsmcp.tools.allToolNames
import io.github.mgabor11.airportsmcp.tools.arguments
import io.github.mgabor11.airportsmcp.tools.assertError
import io.github.mgabor11.airportsmcp.tools.text
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.ArgumentsProvider
import org.junit.jupiter.params.provider.ArgumentsSource
import org.junit.jupiter.params.support.ParameterDeclarations
import java.util.stream.Stream

/**
 * Calls the tools of the installed server over stdio, as Claude would.
 *
 * Each test has a server of its own. A shared one would remember earlier answers, and after a 429 it would pause all
 * its requests, so the order of the tests would matter.
 */
@Tag(E2E)
@Timeout(60)
class ToolsE2eTest {

    private lateinit var api: FakeApi
    private lateinit var server: InstalledServer

    @BeforeEach
    fun start() {
        api = FakeApi()
        server = InstalledServer.connect(api.environment)
    }

    @AfterEach
    fun stop() {
        // If the server didn't start, there is still an API to stop.
        api.use { if (::server.isInitialized) server.close() }
    }

    @Test
    fun `when client lists tools then it gets every tool`() = runBlocking {
        // When
        val actualTools = server.client.listTools().tools

        // Then
        assertEquals(allToolNames, actualTools.map { it.name }.toSet())
    }

    @ParameterizedTest(name = "{0} answers with {2}")
    @ArgumentsSource(ClientToolCallArgumentsProvider::class)
    fun `when client calls tool then it gets a success from the fake API`(
        toolName: String,
        toolArguments: JsonObject,
        expectedText: String,
    ) = runBlocking {
        // When
        val actualResult = server.callTool(toolName, toolArguments)

        // Then
        assertEquals(false, actualResult.isError, actualResult.text())
        assertTrue(actualResult.text().contains(expectedText), actualResult.text())
        // Without this, a server that ignores its setting and asks the real API could pass.
        assertTrue(api.wireMock.allServeEvents.isNotEmpty(), "the server did not ask the fake API")
    }

    @Test
    fun `when client calls tool then the server tells the API who it is`() = runBlocking {
        // When
        server.callTool("get_airport", arguments("code" to "BUD"))

        // Then
        api.wireMock.verify(
            1,
            getRequestedFor(urlPathEqualTo("/api/airports/BUD"))
                .withHeader("User-Agent", equalTo("$SERVER_NAME/$SERVER_VERSION")),
        )
    }

    @ParameterizedTest(name = "status {0} gives: {2}")
    @ArgumentsSource(ApiFailureArgumentsProvider::class)
    fun `when API fails then client gets an error result`(
        status: Int,
        headers: Map<String, String>,
        expectedText: String,
    ) = runBlocking {
        // Given
        val answer = aResponse().withStatus(status)
        headers.forEach { (name, value) -> answer.withHeader(name, value) }
        api.wireMock.stubFor(get(anyUrl()).willReturn(answer))

        // When
        val actualResult = server.callTool("get_airport", arguments("code" to "BUD"))

        // Then
        assertError(expectedText, actualResult)
    }
}

class ApiFailureArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(
            429,
            // Longer than the server is willing to wait, so it answers at once.
            mapOf("Retry-After" to "60"),
            "airportsapi.com received too many requests. Wait about 60 seconds before trying again.",
        ),
        Arguments.of(
            503,
            emptyMap<String, String>(),
            "airportsapi.com could not be reached or did not give a usable answer. This says nothing about whether " +
                "the code BUD exists. Try again later.",
        ),
    )
}
