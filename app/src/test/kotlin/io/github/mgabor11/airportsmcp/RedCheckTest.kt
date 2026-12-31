package io.github.mgabor11.airportsmcp

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Fails on purpose, to prove that a pull request with a red check can't be merged. Never merge this. */
class RedCheckTest {

    @Test
    fun `when this test runs then it fails`() {
        // Given
        val expectedNumber = 1

        // When
        val actualNumber = 2

        // Then
        assertEquals(expectedNumber, actualNumber)
    }
}
