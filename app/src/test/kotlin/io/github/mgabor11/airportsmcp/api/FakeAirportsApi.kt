package io.github.mgabor11.airportsmcp.api

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

internal const val TEST_USER_AGENT = "test-agent/1.0"

/**
 * The API client with the dependencies that a test doesn't care about. In the server, Koin provides them, and
 * [AirportsApi] has no default values for them: a forgotten one would go unnoticed.
 */
internal fun testApi(
    engine: HttpClientEngine,
    baseUrl: String = DEFAULT_API_URL,
    cache: ExpiringCache<String, CachedAnswer> = ExpiringCache(clock = Clock.System),
    limiter: RateLimiter = RateLimiter(TimeSource.Monotonic),
    timeout: Duration = 10.seconds,
) = AirportsApi(engine, TEST_USER_AGENT, baseUrl, cache, limiter, timeout)

/** Reads a saved answer of the real API from the test resources. */
internal fun savedResponse(fileName: String): String =
    checkNotNull(AirportsApi::class.java.getResource("/$fileName")) { "No test resource $fileName" }.readText()

/** Answers a request for an airport with the body under its code, and any other request with 404. */
internal fun engineAnsweringAirports(bodies: Map<String, String>) =
    engineAnsweringPaths(bodies.mapKeys { (code, _) -> "/api/airports/$code" })

/** Answers a request with the body under its path, such as /api/countries/HU, and any other request with 404. */
internal fun engineAnsweringPaths(bodies: Map<String, String>) = MockEngine { request ->
    val body = bodies[request.url.encodedPath]
    respond(
        content = body.orEmpty(),
        status = if (body == null) HttpStatusCode.NotFound else HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, "application/vnd.api+json"),
    )
}

/** Answers every request the same way, and remembers the requests. */
internal fun engineAnswering(body: String, status: HttpStatusCode = HttpStatusCode.OK) = MockEngine {
    respond(body, status, headersOf(HttpHeaders.ContentType, "application/vnd.api+json"))
}
