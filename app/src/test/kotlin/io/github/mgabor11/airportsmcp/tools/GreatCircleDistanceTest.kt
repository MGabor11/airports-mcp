package io.github.mgabor11.airportsmcp.tools

import io.github.mgabor11.airportsmcp.api.Coordinates
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.ArgumentsProvider
import org.junit.jupiter.params.provider.ArgumentsSource
import org.junit.jupiter.params.support.ParameterDeclarations
import java.util.stream.Stream

private const val TOLERANCE_KILOMETRES = 0.05

class GreatCircleDistanceTest {

    @ParameterizedTest(name = "{0} is {3} km")
    @ArgumentsSource(DistanceArgumentsProvider::class)
    internal fun `when two places are given then return the distance in both directions`(
        description: String,
        from: Coordinates,
        to: Coordinates,
        expectedKilometres: Double,
    ) {
        // When
        val actualThere = greatCircleKilometres(from, to)
        val actualBack = greatCircleKilometres(to, from)

        // Then
        assertEquals(expectedKilometres, actualThere, TOLERANCE_KILOMETRES, description)
        assertEquals(expectedKilometres, actualBack, TOLERANCE_KILOMETRES, "$description, and back")
    }

    @Test
    fun `when both places are the same then return exactly zero`() {
        // Given
        val budapest = Coordinates(latitude = 47.43018, longitude = 19.262393)

        // When
        val actualKilometres = greatCircleKilometres(budapest, budapest)

        // Then
        assertEquals(0.0, actualKilometres)
    }

    @Test
    fun `when places are on opposite sides of the earth then rounding never gives NaN`() {
        // Given
        val expectedKilometres = 20015.1

        (-90..90).forEach { latitude ->
            val from = Coordinates(latitude = latitude.toDouble(), longitude = 19.3)
            val to = Coordinates(latitude = -from.latitude, longitude = -160.7)

            // When
            val actualKilometres = greatCircleKilometres(from, to)

            // Then
            assertEquals(expectedKilometres, actualKilometres, TOLERANCE_KILOMETRES, "from $from")
        }
    }

    @ParameterizedTest(name = "{0} km is {1} nautical miles")
    @ArgumentsSource(NauticalMilesArgumentsProvider::class)
    fun `when kilometres are given then return nautical miles`(kilometres: Double, expectedNauticalMiles: Double) {
        // When
        val actualNauticalMiles = kilometresToNauticalMiles(kilometres)

        // Then
        assertEquals(expectedNauticalMiles, actualNauticalMiles, 1e-9)
    }
}

/** The expected values were calculated apart from this code. */
class DistanceArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(
            "Budapest to Heathrow",
            Coordinates(47.43018, 19.262393),
            Coordinates(51.470748, -0.459909),
            1489.5,
        ),
        Arguments.of("across the date line", Coordinates(0.0, 179.5), Coordinates(0.0, -179.5), 111.2),
        Arguments.of("equator to north pole", Coordinates(0.0, 0.0), Coordinates(90.0, 0.0), 10007.6),
        Arguments.of("pole to pole", Coordinates(90.0, 0.0), Coordinates(-90.0, 120.0), 20015.1),
        Arguments.of("two longitudes at one pole", Coordinates(90.0, 0.0), Coordinates(90.0, 120.0), 0.0),
    )
}

class NauticalMilesArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(0.0, 0.0),
        Arguments.of(1.852, 1.0),
        Arguments.of(1852.0, 1000.0),
    )
}
