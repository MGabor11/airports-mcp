package io.github.mgabor11.airportsmcp.e2e

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import io.github.mgabor11.airportsmcp.savedSamples

/** The JUnit tag that makes `./gradlew e2eTest` run these tests. The same as in app/build.gradle.kts. */
internal const val E2E = "e2e"

private const val LOCALHOST = "127.0.0.1"

/**
 * Takes the place of airportsapi.com, on a free port of this computer. It answers from the saved samples, and anything
 * else with 404.
 */
internal class FakeApi : AutoCloseable {

    val wireMock = WireMockServer(options().bindAddress(LOCALHOST).dynamicPort())

    init {
        wireMock.start()
        savedSamples.forEach { (path, body) ->
            wireMock.stubFor(
                get(urlPathEqualTo(path))
                    .willReturn(aResponse().withHeader("Content-Type", "application/vnd.api+json").withBody(body)),
            )
        }
    }

    /** The settings that make the installed server ask this API. */
    val environment = mapOf("AIRPORTS_API_URL" to "http://$LOCALHOST:${wireMock.port()}/api")

    override fun close() = wireMock.stop()
}
