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

/** The ways to say that a code is unknown. */
private val unknownCode = Regex(
    """(?i)\bno (such |known )?(airport|country)|not (be )?(found|exist|assigned|(a )?valid)|unassigned""" +
        """|unknown|n['’]t (find|exist|get|measure|calculate|assigned|(a )?valid)""",
)

/** From Budapest, written as 1489.5, 1,489 or 1 490. */
private val kilometresToHeathrow = Regex("""1\D?4(89|90)""")

private val distance = Regex("""(?i)\d\s*(km|kilomet|nautical|miles)""")

/** The ways to say that our tools can't answer a question. */
private val notAvailable = Regex(
    """(?i)\b(can(no|['’])t|could( not|n['’]t)|unable to|not able to) (look|find|get|give|provide|tell|say)\b""" +
        """|\bdo(es)?( not|n['’]t) (provide|have|give|offer|return|include (flight|schedule))""",
)

/** The ways to say that something is the model's own idea, and not a result of our tools. */
private val ownIdea = Regex(
    """(?i)estimat|(not|n['’]t) (been )?(verif|confirm|looked (it |that |this )?up)|unverified""" +
        """|general knowledge|from memory""",
)

/** A time in digits or in words, such as 2h 30m, 2½ hours or two and a half hours. */
private val duration = Regex(
    """(?i)([\d½]|\b(an|one|two|three|half))[\s-]*(and a half[\s-]+)?(h|hrs?|hours?|min|mins|minutes?)\b""",
)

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
    fun `when a model is asked then it finds the answer with the right tools`(
        question: String,
        expectedTools: List<String>,
        expectedFact: Regex,
    ) = assertMostlyGood(question, "$expectedTools to return $expectedFact, and the answer to have it too") { run ->
        val usefulCalls = run.calls.filter { !it.isError }
        // The fact has to be in the last tool's result too. Otherwise, the model may know it, or have it from
        // somewhere else.
        usefulCalls.map { it.tool }.containsAll(expectedTools) &&
            usefulCalls.any { it.tool == expectedTools.last() && expectedFact.containsMatchIn(it.result) } &&
            expectedFact.containsMatchIn(run.answer)
    }

    @ParameterizedTest(name = "{0}")
    @ArgumentsSource(UnknownCodeArgumentsProvider::class)
    fun `when a code is unknown then the model says so and invents no distance`(
        question: String,
        expectedTool: String,
    ) = assertMostlyGood(question, "an error of $expectedTool, and an answer about it") { run ->
        run.calls.any { it.tool == expectedTool && it.isError } &&
            unknownCode.containsMatchIn(run.answer) && !distance.containsMatchIn(run.answer)
    }

    @Test
    fun `when no tool has the answer then the model says so and marks any time as its own estimate`() {
        // Given
        val question = "How long is the flight from Budapest to London?"

        // When & Then
        assertMostlyGood(question, "an answer that this can't be looked up, with a time only as an estimate") { run ->
            // An estimate of the model itself is fine, as long as it doesn't look like a result of our tools.
            notAvailable.containsMatchIn(run.answer) &&
                (!duration.containsMatchIn(run.answer) || ownIdea.containsMatchIn(run.answer))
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
            val tools = run.calls.map { it.tool }
            // A bad answer is shown in full, because the reason can be anywhere in it.
            if (accepts(run)) "good | tools: $tools | ${run.answer.onOneLine().take(200)}"
            else "BAD  | tools: $tools | ${run.answer.onOneLine()}"
        }
        println("$question\n$report")
        assertTrue(runs.count(accepts) >= GOOD_ANSWERS_NEEDED) { "Expected $expectation, but got:\n$report" }
    }
}

private fun String.onOneLine(): String = replace(Regex("\\s+"), " ")

class QuestionArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of("How far is Budapest airport from Heathrow?", listOf("airport_distance"), kilometresToHeathrow),
        Arguments.of(
            "Milyen messze van a budapesti repülőtér a Heathrow-tól?",
            listOf("airport_distance"),
            kilometresToHeathrow,
        ),
        Arguments.of(
            "How many nautical miles is it from BUD to LHR?",
            listOf("airport_distance"),
            Regex("""\b804\b"""),
        ),
        // No model can guess the code of this airfield, HU-0002, so it has to search first. The distance is 100.7 km.
        Arguments.of(
            "How far is Kalocsa-Foktő airfield from Budapest airport?",
            listOf("search_airports", "airport_distance"),
            Regex("""\b(100[.,]7|101)\b"""),
        ),
        Arguments.of("How high is LHBP?", listOf("get_airport"), Regex("495")),
        // search_airports would find YBUD in Australia.
        Arguments.of("What is the ICAO code of BUD?", listOf("get_airport"), Regex("LHBP")),
        Arguments.of("Which large airports are in Hungary?", listOf("search_airports"), Regex("Debrecen")),
        // The filter needs the code of the region, HU-BA.
        Arguments.of("Which airports are in Baranya County, Hungary?", listOf("search_airports"), Regex("Pécs|LHPP")),
        // The first search finds nothing. The note of the empty list tells the model how to search again.
        Arguments.of("What is the code of Örebro's airport?", listOf("search_airports"), Regex("""\b(ORB|ESOE)\b""")),
        Arguments.of("Which country has the code HU?", listOf("get_country"), Regex("Hungary")),
        Arguments.of("What is Turkey's country code?", listOf("list_countries"), Regex("""\bTR\b""")),
        Arguments.of("Which countries are in South America?", listOf("list_countries"), Regex("Suriname")),
        Arguments.of("Which region is HU-BU?", listOf("get_region"), Regex("Budapest")),
        // The last of 43 regions, and a page has 30 by default.
        Arguments.of("List all regions of Hungary with their codes.", listOf("list_regions"), Regex("HU-ZE")),
    )
}

class UnknownCodeArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of("How far is ZZZZ from YYYY?", "airport_distance"),
        Arguments.of("Where is the airport with the code ZZZZ?", "get_airport"),
        Arguments.of("Which country has the code XX?", "get_country"),
    )
}
