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
import io.ktor.client.request.url
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.appendPathSegments
import io.ktor.http.isSuccess
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readBuffer
import kotlinx.coroutines.delay
import kotlinx.io.IOException
import kotlinx.io.readString
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

internal const val DEFAULT_API_URL = "https://airportsapi.com/api"

/** A page of 100 airports, the longest answer we ask for, has about 60 KB (measured in December 2026). */
internal const val MAX_BODY_BYTES = 256 * 1024

/** The site updates its data once a day. */
private val SUCCESS_LIFETIME = 24.hours

/** Short, because a new airport can appear, but a model that repeats a wrong code doesn't cost a request each time. */
private val NOT_FOUND_LIFETIME = 10.minutes

/** How long one call may wait for the limits, on top of the time the API takes to answer. */
private val MAX_WAIT = 10.seconds

/** Without this Accept header, the API answers an unknown code with an HTML page. */
private val jsonApi = ContentType("application", "vnd.api+json")

/** An answer of the API that is worth remembering. Every other failure has to be tried again. */
internal sealed interface CachedAnswer {
    /** The text and not the object read from it, because the cache can't know the type of each object. */
    data class Body(val text: String) : CachedAnswer

    data object NotFound : CachedAnswer
}

/** Calls airportsapi.com. It takes over [engine] and closes it, so use one instance for the whole program. */
internal class AirportsApi(
    private val engine: HttpClientEngine,
    userAgent: String,
    /** Only the start-up code may choose another address, never the input of a tool. */
    private val baseUrl: String = DEFAULT_API_URL,
    timeout: Duration = 10.seconds,
    private val cache: ExpiringCache<String, CachedAnswer> = ExpiringCache(),
    private val limiter: RateLimiter = RateLimiter(),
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

    /** Answers from the cache if possible, and otherwise asks the API. [read] gets the body of a good answer. */
    private suspend fun <T> fetch(
        path: List<String>,
        query: HttpRequestBuilder.() -> Unit = {},
        read: (String) -> ApiResult<T>,
    ): ApiResult<T> {
        val request = HttpRequestBuilder().apply {
            url(baseUrl)
            // Ktor leaves a slash as it is unless told otherwise, and then a code could lead to another endpoint.
            url { appendPathSegments(path, encodeSlash = true) }
            accept(jsonApi)
            query()
        }
        // The URL holds everything that makes one request different from another.
        return when (val cached = cache.get(request.url.buildString())) {
            is CachedAnswer.Body -> read(cached.text)
            CachedAnswer.NotFound -> ApiResult.NotFound
            null -> sendWithinLimits(path.toRoute()) { send(request, read) }
        }
    }

    /**
     * Calls [send] when the limits allow it. If the API still finds it too much, it waits as long as the API says and
     * tries once more. All waits together take at most [maxWait]: if that isn't enough, it gives up at once.
     */
    private tailrec suspend fun <T> sendWithinLimits(
        route: String,
        maxWait: Duration = MAX_WAIT,
        isRetry: Boolean = false,
        send: suspend () -> ApiResult<T>,
    ): ApiResult<T> {
        val wait = limiter.tryAcquire(route)
        return when {
            wait > maxWait -> ApiResult.RateLimited(wait)
            wait > Duration.ZERO -> {
                delay(wait)
                sendWithinLimits(route, maxWait - wait, isRetry, send)
            }
            else -> {
                val result = send()
                val pause = (result as? ApiResult.RateLimited)?.retryAfter?.let(limiter::pause)
                when {
                    pause == null -> result
                    isRetry -> ApiResult.RateLimited(pause)
                    else -> sendWithinLimits(route, maxWait, isRetry = true, send)
                }
            }
        }
    }

    /** Sends one request, turns every expected failure into a result, and remembers the answers that stay true. */
    private suspend fun <T> send(request: HttpRequestBuilder, read: (String) -> ApiResult<T>): ApiResult<T> =
        // Only the expected failures are caught, so a CancellationException passes through. The timeouts come first,
        // because they are IOExceptions too.
        try {
            // Unlike get(), this doesn't load the whole body into memory first, so readText can stop at the limit.
            client.prepareGet(request).execute { response ->
                val url = request.url.buildString()
                when {
                    response.status == HttpStatusCode.NotFound -> {
                        cache.put(url, CachedAnswer.NotFound, NOT_FOUND_LIFETIME)
                        ApiResult.NotFound
                    }
                    response.status == HttpStatusCode.TooManyRequests ->
                        ApiResult.RateLimited(response.headers.retryAfter())
                    response.status.isSuccess() -> {
                        val body = response.bodyAsChannel().readText(MAX_BODY_BYTES)
                        val result = body?.let(read) ?: ApiResult.Unavailable
                        // A body that we can't use may be fine the next time.
                        if (body != null && result is ApiResult.Success) {
                            cache.put(url, CachedAnswer.Body(body), SUCCESS_LIFETIME)
                        }
                        result
                    }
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

/**
 * What the API counts together for its limits: `airports/BUD` and `airports/LHR` are one route, but
 * `countries/HU/airports` is another. The second part of a path is always a code.
 */
private fun List<String>.toRoute(): String =
    mapIndexed { index, part -> if (index == 1) "*" else part }.joinToString("/")

/**
 * How long the API wants us to wait. If it doesn't say so, or says it as a date, which is allowed but unusual, that is
 * [MAX_PAUSE]: its limits are per minute, so by then there is room again.
 */
private fun Headers.retryAfter(): Duration =
    get(HttpHeaders.RetryAfter)?.trim()?.toLongOrNull()?.takeIf { it >= 0 }?.seconds ?: MAX_PAUSE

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
