package io.github.mgabor11.airportsmcp.e2e

import io.github.mgabor11.airportsmcp.endsByItself
import io.github.mgabor11.airportsmcp.startInstalledServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** Starts the installed server with a setting that is of no use. */
@Tag(E2E)
class StartupE2eTest {

    @Test
    fun `when address of the API is of no use then the server ends with one line for the user`(@TempDir folder: File) {
        // Given
        val log = File(folder, "server.log")

        // When
        val process = startInstalledServer(environment = mapOf("AIRPORTS_API_URL" to "nonsense"), log = log)
        val actuallyEnded = process.endsByItself()

        // Then
        assertTrue(actuallyEnded, "the server kept running")
        assertEquals(1, process.exitValue())
        assertEquals("", process.inputReader().readText())
        assertEquals(
            listOf(
                "AIRPORTS_API_URL must be an https address without a login, query or fragment, such as " +
                    "https://airportsapi.com/api. Plain http is only allowed for this computer, such as " +
                    "http://127.0.0.1:9000/api.",
            ),
            log.readLines(),
        )
    }
}
