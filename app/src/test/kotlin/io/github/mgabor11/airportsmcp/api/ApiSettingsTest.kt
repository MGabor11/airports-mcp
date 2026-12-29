package io.github.mgabor11.airportsmcp.api

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.ArgumentsProvider
import org.junit.jupiter.params.provider.ArgumentsSource
import org.junit.jupiter.params.support.ParameterDeclarations
import java.util.stream.Stream

class ApiSettingsTest {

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
    fun `when address of the API is of no use then throw IllegalArgumentException that does not repeat it`(
        text: String,
    ) {
        // When
        val actualException = assertThrows(IllegalArgumentException::class.java) {
            readApiUrl(mapOf("AIRPORTS_API_URL" to text))
        }

        // Then
        assertEquals(
            "AIRPORTS_API_URL must be an https address without a login, query or fragment, such as " +
                "https://airportsapi.com/api. Plain http is only allowed for this computer, such as " +
                "http://127.0.0.1:9000/api.",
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
        Arguments.of(" https://example.com ", "https://example.com"),
        Arguments.of("https://example.com/api/", "https://example.com/api"),
        Arguments.of("HTTPS://example.com/api", "HTTPS://example.com/api"),
        Arguments.of("http://127.0.0.1:9000/api", "http://127.0.0.1:9000/api"),
        Arguments.of("http://[::1]:65535", "http://[::1]:65535"),
        Arguments.of("http://Localhost/api", "http://Localhost/api"),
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
        Arguments.of("https://"),
        Arguments.of("https:///api"),
        Arguments.of("https://example.com:65536"),
        Arguments.of("https://example.com/my api"),
        Arguments.of("https://example.com/api?key=1"),
        Arguments.of("https://example.com/api#top"),
        Arguments.of("https://user:password@example.com/api"),
        // Plain http to another computer, also when its name only looks like this one.
        Arguments.of("http://example.com/api"),
        Arguments.of("http://localhost.example.com/api"),
        Arguments.of("http://127.0.0.1@example.com/api"),
    )
}
