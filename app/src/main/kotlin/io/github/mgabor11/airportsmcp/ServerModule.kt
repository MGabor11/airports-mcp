package io.github.mgabor11.airportsmcp

import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.ktor.client.engine.java.Java
import org.koin.core.module.Module
import org.koin.dsl.module
import org.koin.dsl.onClose

/**
 * Tells Koin how to create the objects of the server. It creates each of them once, when something first asks for it.
 *
 * [apiUrl] is a parameter and not a definition, because it has to be checked before Koin starts.
 */
internal fun serverModule(apiUrl: String): Module = module {
    // Closing the API client also stops its threads, so the program can end.
    single {
        AirportsApi(Java.create(), userAgent = "$SERVER_NAME/$SERVER_VERSION", baseUrl = apiUrl)
    } onClose { it?.close() }

    single { createServer(get()) }
}
