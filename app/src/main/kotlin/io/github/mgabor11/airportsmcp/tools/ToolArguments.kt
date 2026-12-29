package io.github.mgabor11.airportsmcp.tools

import io.github.mgabor11.airportsmcp.api.PageRequest
import io.github.mgabor11.airportsmcp.api.cursorPattern
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.error
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

internal const val CODE_ARGUMENT = "code"
internal const val NAME_ARGUMENT = "name"
internal const val COUNTRY_ARGUMENT = "country"
internal const val LIMIT_ARGUMENT = "limit"
internal const val CURSOR_ARGUMENT = "cursor"
internal const val DEFAULT_LIMIT = 30
internal const val MAX_LIMIT = 100

/** Wide enough for every kind of code (BUD, LHBP, 00AK, HU-0001), and free of characters with a meaning in a URL. */
private val airportPattern = Regex("[A-Za-z0-9-]{2,10}")
private const val AIRPORT_RULE = "an airport code of 2 to 10 letters, digits or hyphens, for example BUD or LHBP"

/** Also part of the input schemas, so that the model knows the limits before it calls a tool. */
internal val nameLength = 2..100
private val namePattern = Regex("[^,\\p{Cntrl}]{${nameLength.first},${nameLength.last}}")
private val countryPattern = Regex("[A-Za-z]{2}")
private const val COUNTRY_RULE = "an ISO code of two letters, for example HU"

/** Mostly like HU-BU, but the API also has codes such as GB-U-A for airports without a known region. */
private val regionPattern = Regex("[A-Za-z]{2}-[A-Za-z0-9-]{1,10}")
private const val REGION_RULE = "an ISO 3166-2 code, for example HU-BU"

/**
 * Reads and checks the arguments of one tool call. It remembers every problem instead of stopping at the first, so the
 * model can correct them all at once. Read everything, then check [error] before using the values.
 */
internal class ToolArguments(private val arguments: JsonObject?) {

    private val problems = mutableListOf<String>()

    /** [rule] completes the sentence "The argument must be ...". */
    fun requiredText(name: String, pattern: Regex, rule: String): String? {
        val text = find(name)?.toText()?.takeIf { pattern.matches(it) }
        if (text == null) problems += "The \"$name\" argument is required and must be $rule."
        return text
    }

    /** Returns null if the argument was left out, and also if it is wrong, but then there is an [error] too. */
    fun optionalText(name: String, pattern: Regex, rule: String): String? =
        optional(name, rule) { element -> element.toText()?.takeIf { pattern.matches(it) } }

    fun optionalChoice(name: String, choices: List<String>): String? =
        optional(name, "one of ${choices.joinToString()}") { element -> element.toText()?.takeIf { it in choices } }

    fun page() = PageRequest(
        limit = optional(LIMIT_ARGUMENT, "a whole number from 1 to $MAX_LIMIT") { element ->
            (element as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull?.takeIf { it in 1..MAX_LIMIT }
        } ?: DEFAULT_LIMIT,
        cursor = optionalText(CURSOR_ARGUMENT, cursorPattern, "the nextCursor of the previous page, unchanged"),
    )

    /** For a rule about several arguments. It is only checked if each of them is fine by itself. */
    fun check(isFine: Boolean, problem: () -> String) {
        if (problems.isEmpty() && !isFine) problems += problem()
    }

    /** What to tell the model, or null if all arguments are fine. */
    fun error(): CallToolResult? =
        problems.takeIf { it.isNotEmpty() }?.let { CallToolResult.error(it.joinToString("\n")) }

    private fun <T : Any> optional(name: String, rule: String, read: (JsonElement) -> T?): T? {
        val element = find(name) ?: return null
        val value = read(element)
        if (value == null) problems += "The \"$name\" argument must be $rule."
        return value
    }

    /** Some clients send null for an argument they leave out. */
    private fun find(name: String): JsonElement? = arguments?.get(name)?.takeIf { it != JsonNull }

    private fun JsonElement.toText(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
}

/** A part of the name of an airport, country or region. */
internal fun ToolArguments.name(): String? = optionalText(
    NAME_ARGUMENT,
    namePattern,
    "2 to 100 characters without a comma, because $SOURCE reads a comma as \"or\"",
)

/** In upper case, the only form the API knows. */
internal fun ToolArguments.requiredAirport(name: String): String? =
    requiredText(name, airportPattern, AIRPORT_RULE)?.uppercase()

/** In upper case, the only form the API knows. */
internal fun ToolArguments.requiredCountry(name: String): String? =
    requiredText(name, countryPattern, COUNTRY_RULE)?.uppercase()

/** In upper case, the only form the API knows. */
internal fun ToolArguments.optionalCountry(name: String): String? =
    optionalText(name, countryPattern, COUNTRY_RULE)?.uppercase()

/** In upper case, the only form the API knows. */
internal fun ToolArguments.requiredRegion(name: String): String? =
    requiredText(name, regionPattern, REGION_RULE)?.uppercase()

/** In upper case, the only form the API knows. */
internal fun ToolArguments.optionalRegion(name: String): String? =
    optionalText(name, regionPattern, REGION_RULE)?.uppercase()
