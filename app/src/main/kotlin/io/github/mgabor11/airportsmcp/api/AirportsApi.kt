package io.github.mgabor11.airportsmcp.api

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.UserAgent
import io.ktor.client.request.accept
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.appendPathSegments
import io.ktor.http.isSuccess
import kotlinx.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private const val BASE_URL = "https://airportsapi.com/api"

/** Without this Accept header, the API answers an unknown code with an HTML page. */
private val jsonApi = ContentType("application", "vnd.api+json")

/** Calls airportsapi.com. It takes over [engine] and closes it, so use one instance for the whole program. */
internal class AirportsApi(
    private val engine: HttpClientEngine,
    userAgent: String,
    timeout: Duration = 10.seconds,
) : AutoCloseable {

    private val json = Json { ignoreUnknownKeys = true }

    private val client = HttpClient(engine) {
        install(UserAgent) { agent = userAgent }
        install(HttpTimeout) { requestTimeoutMillis = timeout.inWholeMilliseconds }
    }

    /**
     * Finds an airport by its IATA code or its main code, in upper case. The main code is usually the ICAO code, but
     * the API doesn't find an airport by an ICAO, GPS or local code that differs from it.
     */
    suspend fun findAirport(code: String): AirportLookup =
        // Only the expected failures are caught, so a CancellationException passes through. The timeouts come first,
        // because they are IOExceptions too.
        try {
            requestAirport(code).toLookup()
        } catch (_: HttpRequestTimeoutException) {
            AirportLookup.TimedOut
        } catch (_: ConnectTimeoutException) {
            AirportLookup.TimedOut
        } catch (_: SocketTimeoutException) {
            AirportLookup.TimedOut
        } catch (_: IOException) {
            AirportLookup.Unavailable
        } catch (_: SerializationException) {
            AirportLookup.Unavailable
        }

    private suspend fun requestAirport(code: String): HttpResponse = client.get(BASE_URL) {
        // Ktor leaves a slash as it is unless told otherwise, and then the code could lead to another endpoint.
        url { appendPathSegments("airports", code, encodeSlash = true) }
        // Brings the names of the country and region along, which saves two more requests.
        parameter("include", "country,region")
        accept(jsonApi)
    }

    private suspend fun HttpResponse.toLookup(): AirportLookup = when {
        status == HttpStatusCode.NotFound -> AirportLookup.NotFound
        status == HttpStatusCode.TooManyRequests -> AirportLookup.RateLimited
        status.isSuccess() -> AirportLookup.Found(json.decodeFromString<AirportResponse>(bodyAsText()).toAirport())
        else -> AirportLookup.Unavailable
    }

    override fun close() {
        client.close()
        // Ktor leaves an engine that was passed in open.
        engine.close()
    }
}
