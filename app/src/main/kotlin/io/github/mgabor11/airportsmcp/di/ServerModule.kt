package io.github.mgabor11.airportsmcp.di

import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.api.CachedAnswer
import io.github.mgabor11.airportsmcp.api.ExpiringCache
import io.github.mgabor11.airportsmcp.api.RateLimiter
import io.github.mgabor11.airportsmcp.server.SERVER_NAME
import io.github.mgabor11.airportsmcp.server.SERVER_VERSION
import io.github.mgabor11.airportsmcp.server.createServer
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.java.Java
import org.koin.core.module.Module
import org.koin.dsl.module
import org.koin.dsl.onClose
import kotlin.time.Clock
import kotlin.time.TimeSource

/**
 * Tells Koin how to create the objects of the server. It creates each of them once, when something first asks for it.
 *
 * [apiUrl] is a parameter and not a definition, because it has to be checked before Koin starts.
 */
internal fun serverModule(apiUrl: String): Module = module {
    // Two kinds of time on purpose: ExpiringCache explains why it needs the clock on the wall. The limiter only
    // measures short times, so it uses a stopwatch, which nobody can set back.
    single<Clock> { Clock.System }
    single<TimeSource.WithComparableMarks> { TimeSource.Monotonic }

    // Koin ignores the types between the angle brackets, so a second ExpiringCache would need a name.
    single { ExpiringCache<String, CachedAnswer>(clock = get()) }
    single { RateLimiter(timeSource = get()) }

    // Sends the requests to airportsapi.com. AirportsApi takes it over and closes it.
    single<HttpClientEngine> { Java.create() }

    // Closing the API client also stops its threads, so the program can end.
    single {
        AirportsApi(
            engine = get(),
            userAgent = "$SERVER_NAME/$SERVER_VERSION",
            baseUrl = apiUrl,
            cache = get(),
            limiter = get(),
        )
    } onClose { it?.close() }

    single { createServer(get()) }
}
