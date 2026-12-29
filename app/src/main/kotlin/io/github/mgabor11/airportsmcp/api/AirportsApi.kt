package io.github.mgabor11.airportsmcp.api

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.UserAgent
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.accept
import io.ktor.client.request.parameter
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.appendPathSegments
import io.ktor.http.isSuccess
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readBuffer
import kotlinx.io.IOException
import kotlinx.io.readString
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private const val BASE_URL = "https://airportsapi.com/api"

/** A page of 100 airports, the longest answer we ask for, has about 60 KB (measured in December 2026). */
internal const val MAX_BODY_BYTES = 256 * 1024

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
    suspend fun findAirport(code: String): ApiResult<Airport> =
        fetch(listOf("airports", code), { includePlaces("country,region") }) { body ->
            val response = json.decodeFromString<ItemResponse<AirportData>>(body)
            ApiResult.Success(response.data.toAirport(response.included))
        }

    /** [ApiResult.NotFound] means that the country or region of the [filter] doesn't exist. */
    suspend fun searchAirports(filter: AirportFilter, page: PageRequest): ApiResult<Page<Airport>> {
        // The API also has filters for the country and region, but they find nothing when given a code.
        val path = when {
            filter.region != null -> listOf("regions", filter.region, "airports")
            filter.country != null -> listOf("countries", filter.country, "airports")
            else -> listOf("airports")
        }
        val query: HttpRequestBuilder.() -> Unit = {
            includePlaces("country,region")
            // Ktor leaves out a parameter that is null.
            parameter("filter[name]", filter.name)
            parameter("filter[code]", filter.mainCode)
            parameter("filter[type]", filter.type)
            select(page)
        }
        return fetch(path, query) { body ->
            json.decodeFromString<PageResponse<AirportData>>(body).toResult(page) { data, included ->
                data.toAirport(included)
            }
        }
    }

    /** Finds a country by its ISO code, in upper case. */
    suspend fun findCountry(code: String): ApiResult<Country> =
        fetch(listOf("countries", code)) { body ->
            ApiResult.Success(json.decodeFromString<ItemResponse<CountryData>>(body).data.toCountry())
        }

    /** Lists the countries with [name] as a part of their name, on the [continent] with that code. */
    suspend fun listCountries(name: String?, continent: String?, page: PageRequest): ApiResult<Page<Country>> {
        val query: HttpRequestBuilder.() -> Unit = {
            parameter("filter[name]", name)
            parameter("filter[continent]", continent)
            select(page)
        }
        return fetch(listOf("countries"), query) { body ->
            json.decodeFromString<PageResponse<CountryData>>(body).toResult(page) { data, _ -> data.toCountry() }
        }
    }

    /** Finds a region by its ISO code, in upper case. */
    suspend fun findRegion(code: String): ApiResult<Region> =
        fetch(listOf("regions", code), { includePlaces("country") }) { body ->
            val response = json.decodeFromString<ItemResponse<RegionData>>(body)
            ApiResult.Success(response.data.toRegion(response.included))
        }

    /**
     * Lists the regions with [name] as a part of their name, in the [country] with that code in upper case.
     * [ApiResult.NotFound] means that the country doesn't exist.
     */
    suspend fun listRegions(country: String?, name: String?, page: PageRequest): ApiResult<Page<Region>> {
        val path = if (country == null) listOf("regions") else listOf("countries", country, "regions")
        val query: HttpRequestBuilder.() -> Unit = {
            includePlaces("country")
            parameter("filter[name]", name)
            select(page)
        }
        return fetch(path, query) { body ->
            json.decodeFromString<PageResponse<RegionData>>(body).toResult(page) { data, included ->
                data.toRegion(included)
            }
        }
    }

    /** Sends one request, and turns every expected failure into a result. [read] gets the body of a good answer. */
    private suspend fun <T> fetch(
        path: List<String>,
        query: HttpRequestBuilder.() -> Unit = {},
        read: (String) -> ApiResult<T>,
    ): ApiResult<T> =
        // Only the expected failures are caught, so a CancellationException passes through. The timeouts come first,
        // because they are IOExceptions too.
        try {
            // Unlike get(), this doesn't load the whole body into memory first, so readText can stop at the limit.
            val statement = client.prepareGet(BASE_URL) {
                // Ktor leaves a slash as it is unless told otherwise, and then a code could lead to another endpoint.
                url { appendPathSegments(path, encodeSlash = true) }
                accept(jsonApi)
                query()
            }
            statement.execute { response ->
                when {
                    response.status == HttpStatusCode.NotFound -> ApiResult.NotFound
                    response.status == HttpStatusCode.TooManyRequests -> ApiResult.RateLimited
                    response.status.isSuccess() ->
                        response.bodyAsChannel().readText(MAX_BODY_BYTES)?.let(read) ?: ApiResult.Unavailable
                    else -> ApiResult.Unavailable
                }
            }
        } catch (_: HttpRequestTimeoutException) {
            ApiResult.TimedOut
        } catch (_: ConnectTimeoutException) {
            ApiResult.TimedOut
        } catch (_: SocketTimeoutException) {
            ApiResult.TimedOut
        } catch (_: IOException) {
            ApiResult.Unavailable
        } catch (_: SerializationException) {
            ApiResult.Unavailable
        }

    override fun close() {
        client.close()
        // Ktor leaves an engine that was passed in open.
        engine.close()
    }
}

/**
 * Returns everything in the channel as text, or null if that is more than [maxBytes]. It counts the bytes that arrive,
 * because the Content-Length header can be missing.
 */
internal suspend fun ByteReadChannel.readText(maxBytes: Int): String? {
    // One byte more than allowed is enough to know that there is too much.
    val bytes = readBuffer(maxBytes + 1L)
    // If the connection breaks between two reads, readBuffer returns the part it has, as if that were everything.
    closedCause?.let { throw it }
    return if (bytes.size > maxBytes) null else bytes.readString()
}

/** Brings the names of the [places] along, which saves a request for each of them. */
private fun HttpRequestBuilder.includePlaces(places: String) = parameter("include", places)

private fun HttpRequestBuilder.select(page: PageRequest) {
    parameter("page[size]", page.limit)
    parameter("page[cursor]", page.cursor)
}

private fun <D, T> PageResponse<D>.toResult(
    request: PageRequest,
    convert: (D, List<IncludedPlace>) -> T,
): ApiResult<Page<T>> = when {
    // The API answers a cursor it can't read with the first page. Every later page has a previous one, so that tells
    // the two apart.
    request.cursor != null && meta.previousCursor == null -> ApiResult.InvalidCursor
    // The model is told to send this back, so it must not be able to carry any other text. Without it, the list would
    // look complete, so the whole answer is of no use.
    meta.nextCursor?.matches(cursorPattern) == false -> ApiResult.Unavailable
    // Thousands of tiny items would fit in the size limit, but flood the model.
    data.size > request.limit -> ApiResult.Unavailable
    else -> ApiResult.Success(Page(items = data.map { convert(it, included) }, nextCursor = meta.nextCursor))
}
