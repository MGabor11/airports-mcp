package io.github.mgabor11.airportsmcp.api

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.ArgumentsProvider
import org.junit.jupiter.params.provider.ArgumentsSource
import org.junit.jupiter.params.support.ParameterDeclarations
import java.util.stream.Stream

private const val PLANE = "\uD83D\uDEEB"
private const val DIRTY = "A\\nb"
private const val CLEAN = "A b"

class ApiTextTest {

    @ParameterizedTest(name = "{0}")
    @ArgumentsSource(ApiTextArgumentsProvider::class)
    fun `when text comes from the API then make it one line of limited length`(
        @Suppress("UNUSED_PARAMETER") case: String,
        text: String,
        expectedText: String,
    ) {
        // When
        val actualText = text.toSafeText()

        // Then
        assertEquals(expectedText, actualText)
    }

    @Test
    fun `when airport has line breaks in every code then clean each of them`() = runTest {
        // Given
        val body = """
            {"data":{"attributes":{
                "name":"$DIRTY","code":"$DIRTY","type":"$DIRTY","latitude":null,"longitude":null,
                "iata_code":"$DIRTY","icao_code":"$DIRTY","gps_code":"$DIRTY","local_code":"$DIRTY"
            }}}
        """.trimIndent()
        val expectedAirport = Airport(
            code = CLEAN,
            name = CLEAN,
            type = CLEAN,
            coordinates = null,
            elevationFeet = null,
            iataCode = CLEAN,
            icaoCode = CLEAN,
            gpsCode = CLEAN,
            localCode = CLEAN,
            country = null,
            region = null,
        )

        // When
        val actualResult = AirportsApi(engineAnswering(body), TEST_USER_AGENT).use { it.findAirport("BUD") }

        // Then
        assertEquals(ApiResult.Success(expectedAirport), actualResult)
    }

    @Test
    fun `when country has line breaks in every text then clean each of them`() = runTest {
        // Given
        val body = """{"data":{"attributes":{"name":"$DIRTY","code":"$DIRTY","continent":"$DIRTY"}}}"""
        val expectedCountry = Country(code = CLEAN, name = CLEAN, continent = CLEAN)

        // When
        val actualResult = AirportsApi(engineAnswering(body), TEST_USER_AGENT).use { it.findCountry("HU") }

        // Then
        assertEquals(ApiResult.Success(expectedCountry), actualResult)
    }

    @Test
    fun `when region has line breaks in every text then clean each of them`() = runTest {
        // Given
        val body = """{"data":{"attributes":{"name":"$DIRTY","code":"$DIRTY"}}}"""
        val expectedRegion = Region(code = CLEAN, name = CLEAN, country = null)

        // When
        val actualResult = AirportsApi(engineAnswering(body), TEST_USER_AGENT).use { it.findRegion("HU-BU") }

        // Then
        assertEquals(ApiResult.Success(expectedRegion), actualResult)
    }
}

class ApiTextArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of("empty", "", ""),
        Arguments.of("normal", "Málaga-Costa del Sol", "Málaga-Costa del Sol"),
        Arguments.of("line breaks and control characters", "a\r\nb\u2028c\u0085d\u0000e", "a b c d e"),
        Arguments.of("characters that change the direction", "a\u202Eb\u2066c\u200Fd\u061Ce", "abcde"),
        Arguments.of("hidden tags", "a\uDB40\uDC01\uDB40\uDC41\uDB40\uDC7Fb", "ab"),
        Arguments.of("invisible joiner that a script needs", "\u0DC1\u0DCA\u200D\u0DBB", "\u0DC1\u0DCA\u200D\u0DBB"),
        Arguments.of("hidden characters do not count for the limit", "a".repeat(200) + "\u202E", "a".repeat(200)),
        Arguments.of("exactly the limit", "a".repeat(200), "a".repeat(200)),
        Arguments.of("one over the limit", "a".repeat(201), "a".repeat(199) + "…"),
        Arguments.of("emoji before the cut", "a".repeat(197) + PLANE + "bb", "a".repeat(197) + PLANE + "…"),
        Arguments.of("emoji on the cut", "a".repeat(198) + PLANE + "b", "a".repeat(198) + "…"),
    )
}
