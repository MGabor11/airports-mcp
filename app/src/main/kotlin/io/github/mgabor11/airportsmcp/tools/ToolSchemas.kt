package io.github.mgabor11.airportsmcp.tools

import io.github.mgabor11.airportsmcp.api.Place
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

internal fun JsonObjectBuilder.putProperty(name: String, type: String, description: String) {
    putJsonObject(name) {
        put("type", type)
        put("description", description)
    }
}

/** A text argument with a limited [length]. */
internal fun JsonObjectBuilder.putText(name: String, length: IntRange, description: String) {
    putJsonObject(name) {
        put("type", "string")
        put("minLength", length.first)
        put("maxLength", length.last)
        put("description", description)
    }
}

/** A text that has to be one of [choices]. The model sees them all, so it doesn't have to guess. */
internal fun JsonObjectBuilder.putChoice(name: String, choices: List<String>, description: String) {
    putJsonObject(name) {
        put("type", "string")
        putJsonArray("enum") { choices.forEach { add(JsonPrimitive(it)) } }
        put("description", description)
    }
}

/** The arguments that [ToolArguments.page] reads. */
internal fun JsonObjectBuilder.putPageArguments() {
    putJsonObject(LIMIT_ARGUMENT) {
        put("type", "integer")
        put("minimum", 1)
        put("maximum", MAX_LIMIT)
        put("default", DEFAULT_LIMIT)
        put("description", "The most results to return in one page.")
    }
    putProperty(
        CURSOR_ARGUMENT,
        "string",
        "Leave it out for the first page. For the next page, pass on the nextCursor of the previous result " +
            "unchanged, together with the same filters.",
    )
}

/** Describes what [toToolResult] builds for a page: the list called [name], and what comes with every list. */
internal fun JsonObjectBuilder.putPageSchema(
    name: String,
    requiredFields: List<String>,
    fields: JsonObjectBuilder.() -> Unit,
) {
    putJsonObject(name) {
        put("type", "array")
        put("description", "The $name on this page. Empty if nothing matches.")
        putJsonObject("items") {
            put("type", "object")
            putJsonObject("properties", fields)
            putJsonArray("required") { requiredFields.forEach { add(JsonPrimitive(it)) } }
        }
    }
    putProperty("nextCursor", "string", "Fetches the next page. Left out on the last page.")
    putProperty("note", "string", "Why nothing matches, and what to try next. Left out if there are results.")
    putProperty("source", "string", "Where the data comes from.")
}

/** Describes what [putPlace] builds. */
internal fun JsonObjectBuilder.putPlaceSchema(name: String) {
    putJsonObject(name) {
        put("type", "object")
        put("description", "The $name's code and name. Left out if unknown.")
        putJsonObject("properties") {
            putProperty("code", "string", "The ISO code.")
            putProperty("name", "string", "The name.")
        }
    }
}

internal fun JsonObjectBuilder.putPlace(key: String, place: Place) {
    putJsonObject(key) {
        put("code", place.code)
        put("name", place.name)
    }
}
