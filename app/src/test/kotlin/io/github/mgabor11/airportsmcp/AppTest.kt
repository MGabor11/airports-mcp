package io.github.mgabor11.airportsmcp

import io.github.mgabor11.airportsmcp.transport.HttpSettings
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.ArgumentsProvider
import org.junit.jupiter.params.provider.ArgumentsSource
import org.junit.jupiter.params.support.ParameterDeclarations
import java.util.stream.Stream

class AppTest {

    @Test
    fun `when there are no arguments then choose stdio even if PORT is set`() {
        // When
        val actualSettings = chooseTransport(emptyList(), mapOf("PORT" to "9000"))

        // Then
        assertNull(actualSettings)
    }

    @Test
    fun `when argument is http then choose HTTP with the settings of the environment`() {
        // When
        val actualSettings = chooseTransport(listOf("--http"), mapOf("PORT" to "9000"))

        // Then
        assertEquals(HttpSettings(port = 9000), actualSettings)
    }

    @ParameterizedTest(name = "arguments {0} are refused")
    @ArgumentsSource(UnknownArgumentsProvider::class)
    fun `when arguments are unknown then throw IllegalArgumentException that names them`(
        arguments: List<String>,
        expectedText: String,
    ) {
        // When
        val actualException = assertThrows(IllegalArgumentException::class.java) {
            chooseTransport(arguments, emptyMap())
        }

        // Then
        assertEquals(
            "Unknown arguments: $expectedText. Use no argument for stdio, or --http for HTTP.",
            actualException.message,
        )
    }
}

class UnknownArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(listOf("--htp"), "--htp"),
        Arguments.of(listOf("--HTTP"), "--HTTP"),
        Arguments.of(listOf("--http", "9000"), "--http 9000"),
    )
}
