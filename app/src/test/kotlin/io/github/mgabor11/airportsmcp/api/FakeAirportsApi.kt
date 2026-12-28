package io.github.mgabor11.airportsmcp.api

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf

internal const val TEST_USER_AGENT = "test-agent/1.0"

/** Reads a saved answer of the real API from the test resources. */
internal fun savedResponse(fileName: String): String =
    checkNotNull(AirportsApi::class.java.getResource("/$fileName")) { "No test resource $fileName" }.readText()

/** Answers every request the same way, and remembers the requests. */
internal fun engineAnswering(body: String, status: HttpStatusCode = HttpStatusCode.OK) = MockEngine {
    respond(body, status, headersOf(HttpHeaders.ContentType, "application/vnd.api+json"))
}
