package io.github.mgabor11.airportsmcp.realapi

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.ArgumentsProvider
import org.junit.jupiter.params.provider.ArgumentsSource
import org.junit.jupiter.params.support.ParameterDeclarations
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.stream.Stream

private const val API_CHANGED =
    "airportsapi.com has changed. Update its quirks in CLAUDE.md, and check if our workaround is still right"

/**
 * Checks that the API still has the quirks that CLAUDE.md lists. It calls the API directly, because our tools work
 * around most of them. A failure here is no bug of ours, but news about the API.
 */
@Tag(REAL_API)
@Timeout(60)
class ApiQuirksRealApiTest {

    @ParameterizedTest(name = "{0}={1} finds nothing")
    @ArgumentsSource(FruitlessFilterArgumentsProvider::class)
    fun `when filter hits a quirk then the API finds nothing`(filter: String, value: String) {
        // When
        val actualAnswer = request("/airports", filter to value)

        // Then
        assertEquals(200, actualAnswer.status, API_CHANGED)
        assertEquals(emptyList<String>(), actualAnswer.codes(), API_CHANGED)
    }

    @ParameterizedTest(name = "name {0} finds {1}")
    @ArgumentsSource(FruitfulNameArgumentsProvider::class)
    fun `when name avoids the quirk then the API finds the airports`(name: String, expectedCodes: List<String>) {
        // When
        val actualCodes = request("/airports", "filter[name]" to name).codes()

        // Then
        assertTrue(actualCodes.containsAll(expectedCodes), "$API_CHANGED: $actualCodes")
    }

    @Test
    fun `when code in the path is in lower case then the API does not find it`() {
        // When
        val actualUpperCase = request("/countries/HU/airports")
        val actualLowerCase = request("/countries/hu/airports")

        // Then
        assertEquals(200, actualUpperCase.status, API_CHANGED)
        assertEquals(404, actualLowerCase.status, API_CHANGED)
    }

    @Test
    fun `when cursor is unreadable then the API returns the first page`() {
        // When
        val actualAnswer = request("/countries/HU/regions", "page[cursor]" to "AAAA")

        // Then
        assertEquals(200, actualAnswer.status, API_CHANGED)
        assertEquals(JsonNull, actualAnswer.body().getValue("meta").jsonObject["prev_cursor"], API_CHANGED)
    }

    @Test
    fun `when airports are filtered by code then the API looks at the main code and not at the IATA code`() {
        // When
        val actualByMainCode = request("/airports", "filter[code]" to "HBP")
        val actualByIataCode = request("/airports", "filter[code]" to "BUD")

        // Then
        assertEquals(200, actualByMainCode.status, API_CHANGED)
        assertEquals(200, actualByIataCode.status, API_CHANGED)
        // Without this, a filter that finds nothing at all would pass too.
        assertTrue("LHBP" in actualByMainCode.codes(), "$API_CHANGED: ${actualByMainCode.codes()}")
        assertFalse("LHBP" in actualByIataCode.codes(), "$API_CHANGED: ${actualByIataCode.codes()}")
    }
}

private class Answer(val status: Int, private val text: String) {
    fun body(): JsonObject = Json.parseToJsonElement(text).jsonObject

    /** The main codes of the airports in the answer. */
    fun codes(): List<String> = body().getValue("data").jsonArray.map {
        it.jsonObject.getValue("attributes").jsonObject.getValue("code").jsonPrimitive.content
    }
}

private val client: HttpClient = HttpClient.newHttpClient()

private fun request(path: String, vararg query: Pair<String, String>): Answer {
    val queryText = query.joinToString("&") { (name, value) -> "${name.encoded()}=${value.encoded()}" }
    val request = HttpRequest.newBuilder(URI("https://airportsapi.com/api$path?$queryText"))
        .header("Accept", "application/vnd.api+json")
        .header("User-Agent", "airports-mcp-tests")
        .timeout(Duration.ofSeconds(15))
        .build()
    val response = client.send(request, HttpResponse.BodyHandlers.ofString())
    return Answer(response.statusCode(), response.body())
}

private fun String.encoded(): String = URLEncoder.encode(this, Charsets.UTF_8)

class FruitlessFilterArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of("filter[country_id]", "HU"),
        Arguments.of("filter[region_id]", "HU-BU"),
        Arguments.of("filter[name]", "Örebro"),
        Arguments.of("filter[name]", "Malaga-Costa"),
    )
}

class FruitfulNameArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of("rebro", listOf("ESOE")),
        Arguments.of("Málaga-Costa", listOf("LEMG")),
        // The comma means "or".
        Arguments.of("Heathrow,Gatwick", listOf("EGLL", "EGKK")),
    )
}
