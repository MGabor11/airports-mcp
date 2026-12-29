package io.github.mgabor11.airportsmcp

import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.tools.allToolNames
import io.modelcontextprotocol.kotlin.sdk.server.Server
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.koin.dsl.koinApplication

/** Nothing should listen here, so even a broken test can't reach the real API. */
private const val UNUSED_URL = "http://127.0.0.1:9/api"

class ServerModuleTest {

    private val koin = koinApplication { modules(serverModule(UNUSED_URL)) }.koin

    @AfterEach
    fun close() {
        koin.close()
    }

    /** Fails if the module lacks a definition, because Koin only notices that when something asks for the object. */
    @Test
    fun `when Koin creates the server then it offers every tool`() {
        // When
        val actualServer = koin.get<Server>()

        // Then
        assertEquals(allToolNames, actualServer.tools.keys)
    }

    @Test
    fun `when objects are asked for twice then Koin gives the same ones`() {
        // Given
        val expectedApi = koin.get<AirportsApi>()
        val expectedServer = koin.get<Server>()

        // When
        val actualApi = koin.get<AirportsApi>()
        val actualServer = koin.get<Server>()

        // Then
        assertSame(expectedApi, actualApi)
        assertSame(expectedServer, actualServer)
    }

    @Test
    fun `when Koin closes then the API client is closed too`() {
        // Given
        val api = koin.get<AirportsApi>()

        // When
        koin.close()

        // Then
        // An open client would try to connect, and return a result that says it failed.
        assertThrows<CancellationException> { runBlocking { api.findAirport("BUD") } }
    }
}
