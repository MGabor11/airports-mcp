package io.github.mgabor11.airportsmcp.claude

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.ArgumentsProvider
import org.junit.jupiter.params.provider.ArgumentsSource
import org.junit.jupiter.params.support.ParameterDeclarations
import java.util.stream.Stream

private const val GOOD_ANSWERS_NEEDED = 2

/**
 * Checks that a Claude model finds the right tool from our names and descriptions alone, and understands the result.
 *
 * A model doesn't always answer alike, so two of three answers have to be good. The third question is only asked if the
 * first two answers disagree, which saves a third of the runs.
 */
@Tag(CLAUDE)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ToolChoiceTest {

    private val allRuns = mutableListOf<ClaudeRun>()

    @ParameterizedTest(name = "{0}")
    @ArgumentsSource(QuestionArgumentsProvider::class)
    fun `when a model is asked then it calls the right tool and answers correctly`(
        question: String,
        expectedTool: String,
        expectedAnswer: Regex,
    ) = runBlocking {
        // Given
        // Without the second sentence, a model may know an easy answer, and that says nothing about our tools.
        val prompt = "$question Look it up, don't answer from memory."
        val isGood = { run: ClaudeRun ->
            !run.isError && expectedTool in run.tools && expectedAnswer.containsMatchIn(run.answer)
        }

        // When
        val firstRuns = List(GOOD_ANSWERS_NEEDED) { async(Dispatchers.IO) { askClaude(prompt) } }.awaitAll()
        val actualRuns = if (firstRuns.count(isGood) == 1) firstRuns + askClaude(prompt) else firstRuns

        // Then
        allRuns += actualRuns
        val report = actualRuns.joinToString("\n") { run ->
            "${if (isGood(run)) "good" else "BAD "} | tools: ${run.tools} | ${run.answer.shortened()}"
        }
        println(report)
        assertTrue(actualRuns.count(isGood) >= GOOD_ANSWERS_NEEDED) {
            "Expected a call of $expectedTool and an answer that matches $expectedAnswer, but got:\n$report"
        }
    }

    @AfterAll
    fun printUsage() {
        val dollars = "%.3f".format(allRuns.sumOf { it.listPriceDollars })
        println("${allRuns.size} runs, worth $$dollars at API prices. A Claude plan is not billed for them.")
    }
}

private fun String.shortened(): String = replace(Regex("\\s+"), " ").take(200)

class QuestionArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        // Written as 1489.5, 1,489 or 1 490.
        Arguments.of("How far is Budapest airport from Heathrow?", "airport_distance", Regex("""1\D?4(89|90)""")),
        Arguments.of("How far is ZZZZ from YYYY?", "airport_distance", Regex("""(?i)\b(no|not|unable)\b|n['’]t""")),
        Arguments.of("How high is LHBP?", "get_airport", Regex("495")),
        Arguments.of("Which large airports are in Hungary?", "search_airports", Regex("Debrecen")),
        Arguments.of("Which country has the code HU?", "get_country", Regex("Hungary")),
        Arguments.of("What is Turkey's country code?", "list_countries", Regex("""\bTR\b""")),
        Arguments.of("Which region is HU-BU?", "get_region", Regex("Budapest")),
        Arguments.of("List the regions of Hungary.", "list_regions", Regex("Baranya")),
        // The first search finds nothing, so this only works if the model reads the note of an empty list.
        Arguments.of("What is the code of Örebro's airport?", "search_airports", Regex("""\b(ORB|ESOE)\b""")),
    )
}
