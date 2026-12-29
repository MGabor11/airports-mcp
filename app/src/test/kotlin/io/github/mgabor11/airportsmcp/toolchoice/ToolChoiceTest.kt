package io.github.mgabor11.airportsmcp.toolchoice

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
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
@Tag(TOOL_CHOICE)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ToolChoiceTest {

    private val allRuns = mutableListOf<ClaudeRun>()

    @BeforeAll
    fun checkLogin() = checkUsesPlan()

    @ParameterizedTest(name = "{0}")
    @ArgumentsSource(QuestionArgumentsProvider::class)
    fun `when a model is asked then it finds the answer with the right tool`(
        question: String,
        expectedTool: String,
        expectedFact: Regex,
    ) = assertMostlyGood(question, "$expectedTool to return $expectedFact, and the answer to have it too") { run ->
        // The fact has to be in the result too. Otherwise, the model may know it, or have it from somewhere else.
        run.calls.any { it.tool == expectedTool && !it.isError && expectedFact.containsMatchIn(it.result) } &&
            expectedFact.containsMatchIn(run.answer)
    }

    @Test
    fun `when both codes are unknown then the model says so and invents no distance`() {
        // Given
        val unknown = Regex("""(?i)no airport|not (be )?(found|exist)|n['’]t (find|exist|get|measure|calculate)""")
        val distance = Regex("""(?i)\d\s*(km|kilomet|nautical|miles)""")

        // When & Then
        assertMostlyGood("How far is ZZZZ from YYYY?", "an error of airport_distance, and an answer about it") { run ->
            run.calls.any { it.tool == "airport_distance" && it.isError } &&
                unknown.containsMatchIn(run.answer) && !distance.containsMatchIn(run.answer)
        }
    }

    @AfterAll
    fun printUsage() {
        val dollars = "%.3f".format(allRuns.sumOf { it.listPriceDollars })
        println("${allRuns.size} runs, worth $$dollars at API prices. A Claude plan is not billed for them.")
    }

    private fun assertMostlyGood(question: String, expectation: String, isGood: (ClaudeRun) -> Boolean) = runBlocking {
        // Without the second sentence, a model may answer from memory, and that says nothing about our tools.
        val prompt = "$question Look it up, don't answer from memory."
        val accepts = { run: ClaudeRun -> !run.isError && isGood(run) }

        val firstRuns = List(GOOD_ANSWERS_NEEDED) { async(Dispatchers.IO) { askClaude(prompt) } }.awaitAll()
        val runs = if (firstRuns.count(accepts) == 1) firstRuns + askClaude(prompt) else firstRuns

        allRuns += runs
        val report = runs.joinToString("\n") { run ->
            "${if (accepts(run)) "good" else "BAD "} | tools: ${run.calls.map { it.tool }} | ${run.answer.shortened()}"
        }
        println(report)
        assertTrue(runs.count(accepts) >= GOOD_ANSWERS_NEEDED) { "Expected $expectation, but got:\n$report" }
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
        Arguments.of("How high is LHBP?", "get_airport", Regex("495")),
        Arguments.of("Which large airports are in Hungary?", "search_airports", Regex("Debrecen")),
        Arguments.of("Which country has the code HU?", "get_country", Regex("Hungary")),
        Arguments.of("What is Turkey's country code?", "list_countries", Regex("""\bTR\b""")),
        Arguments.of("Which region is HU-BU?", "get_region", Regex("Budapest")),
        Arguments.of("List the regions of Hungary.", "list_regions", Regex("Baranya")),
        // The first search finds nothing. The note of the empty list tells the model how to search again.
        Arguments.of("What is the code of Örebro's airport?", "search_airports", Regex("""\b(ORB|ESOE)\b""")),
    )
}
