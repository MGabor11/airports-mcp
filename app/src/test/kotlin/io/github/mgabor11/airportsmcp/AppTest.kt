package io.github.mgabor11.airportsmcp

import io.github.mgabor11.airportsmcp.api.DEFAULT_API_URL
import io.github.mgabor11.airportsmcp.transport.HttpSettings
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.ArgumentsProvider
import org.junit.jupiter.params.provider.ArgumentsSource
import org.junit.jupiter.params.support.ParameterDeclarations
import java.util.stream.Stream

class AppTest {

    @Test
    fun `when there are no arguments then choose stdio even if PORT is set`() {
        // When
        val actualSettings = chooseTransport(emptyList(), mapOf("PORT" to "9000"))

        // Then
        assertNull(actualSettings)
    }

    @Test
    fun `when argument is http then choose HTTP with the settings of the environment`() {
        // When
        val actualSettings = chooseTransport(listOf("--http"), mapOf("PORT" to "9000"))

        // Then
        assertEquals(HttpSettings(port = 9000), actualSettings)
    }

    @ParameterizedTest(name = "arguments {0} are refused")
    @ArgumentsSource(UnknownArgumentsProvider::class)
    fun `when arguments are unknown then throw IllegalArgumentException that names them`(
        arguments: List<String>,
        expectedText: String,
    ) {
        // When
        val actualException = assertThrows(IllegalArgumentException::class.java) {
            chooseTransport(arguments, emptyMap())
        }

        // Then
        assertEquals(
            "Unknown arguments: $expectedText. Use no argument for stdio, or --http for HTTP.",
            actualException.message,
        )
    }

    @ParameterizedTest(name = "AIRPORTS_API_URL ''{0}'' gives {1}")
    @ArgumentsSource(ApiUrlArgumentsProvider::class)
    fun `when address of the API is usable or not set then return it or the real one`(
        text: String?,
        expectedUrl: String,
    ) {
        // Given
        val environment = if (text == null) emptyMap() else mapOf("AIRPORTS_API_URL" to text)

        // When
        val actualUrl = readApiUrl(environment)

        // Then
        assertEquals(expectedUrl, actualUrl)
    }

    @ParameterizedTest(name = "AIRPORTS_API_URL ''{0}'' is refused")
    @ArgumentsSource(UselessApiUrlArgumentsProvider::class)
    fun `when address of the API is of no use then throw IllegalArgumentException that shows it`(text: String) {
        // When
        val actualException = assertThrows(IllegalArgumentException::class.java) {
            readApiUrl(mapOf("AIRPORTS_API_URL" to text))
        }

        // Then
        assertEquals(
            "AIRPORTS_API_URL must be an http or https address, such as https://airportsapi.com/api, but it is '$text'",
            actualException.message,
        )
    }
}

class ApiUrlArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(null, DEFAULT_API_URL),
        Arguments.of("", DEFAULT_API_URL),
        Arguments.of("  ", DEFAULT_API_URL),
        Arguments.of("http://127.0.0.1:9000/api", "http://127.0.0.1:9000/api"),
        Arguments.of(" https://example.com ", "https://example.com"),
        Arguments.of("https://example.com/api/", "https://example.com/api"),
        Arguments.of("http://[::1]:65535", "http://[::1]:65535"),
    )
}

class UselessApiUrlArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of("example.com/api"),
        Arguments.of("localhost:9000"),
        Arguments.of("ftp://example.com"),
        Arguments.of("http://"),
        Arguments.of("http:///api"),
        Arguments.of("http://example.com:65536"),
        Arguments.of("http://example.com/my api"),
        Arguments.of("http://example.com/api?key=1"),
        Arguments.of("http://example.com/api#top"),
    )
}

class UnknownArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(listOf("--htp"), "--htp"),
        Arguments.of(listOf("--HTTP"), "--HTTP"),
        Arguments.of(listOf("--http", "9000"), "--http 9000"),
    )
}
