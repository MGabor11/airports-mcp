package io.github.mgabor11.airportsmcp.toolchoice

import io.github.mgabor11.airportsmcp.gradleProperty
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory

/** The JUnit tag that keeps these tests out of `./gradlew build`. The same as in app/build.gradle.kts. */
internal const val TOOL_CHOICE = "tool-choice"

private const val MAX_SECONDS = 120L

/** How Claude Code names the login of a Claude plan: from /login on this machine, or from `claude setup-token`. */
private val planLogins = setOf("claude.ai", "oauth_token")

/** Variables that make Claude Code use an API key or a cloud account. Then each run would cost money. */
private val paidAccess = listOf("ANTHROPIC_", "CLAUDE_CODE_USE_")

/** One call of our tools, and what the model got back. */
internal class ToolCall(val tool: String, val result: String, val isError: Boolean)

/** What Claude Code did with one question. */
internal class ClaudeRun(
    val calls: List<ToolCall>,
    /** The final answer, or the reason why there is none, such as a reached limit. */
    val answer: String,
    val isError: Boolean,
    /** What the run would cost with an API key. A Claude plan is not billed for it. */
    val listPriceDollars: Double,
)

/** Fails unless Claude Code uses a Claude plan, because anything else costs money. This asks no model. */
internal fun checkUsesPlan() {
    val status = Json.parseToJsonElement(runClaudeCode(listOf("auth", "status")).text).jsonObject
    // The status also has the user's email address, so never print all of it.
    val login = status.text("authMethod")
    val provider = status.text("apiProvider")
    check(login in planLogins && provider == "firstParty") {
        "These tests only run with the login of a Claude plan, but found the login '$login' for '$provider'"
    }
}

/**
 * Asks Claude Code one question in a new session. It has only the tools of the installed server, and none of the
 * settings, instructions or other tools on this machine, so only our names, our descriptions and the instructions of
 * our server can guide the model.
 */
internal fun askClaude(question: String): ClaudeRun {
    val servers = buildJsonObject {
        putJsonObject("mcpServers") {
            putJsonObject("airports") {
                put("type", "stdio")
                put("command", gradleProperty("installedServer"))
                putJsonObject("env") { put("JAVA_HOME", System.getProperty("java.home")) }
            }
        }
    }
    val output = runClaudeCode(
        listOf(
            "--print", question,
            "--model", gradleProperty("claudeModel"),
            "--mcp-config", servers.toString(),
            "--strict-mcp-config",
            "--setting-sources", "",
            "--tools", "",
            "--allowedTools", "mcp__airports",
            // Limits for one question, in case a model goes round in circles.
            "--max-turns", "10",
            "--max-budget-usd", "0.10",
            "--no-session-persistence",
            "--output-format", "stream-json", "--verbose",
        ),
    )
    return readRun(output)
}

private class Output(val text: String, val errors: String)

private fun runClaudeCode(arguments: List<String>): Output {
    // Outside the repository, because its CLAUDE.md would give some answers away.
    val folder = createTempDirectory("claude-test").toFile()
    try {
        val text = File(folder, "output.txt")
        val errors = File(folder, "errors.txt")
        val process = ProcessBuilder(listOf("claude") + arguments)
            .directory(File(folder, "empty").apply { mkdir() })
            .apply {
                environment().keys.removeIf { name -> paidAccess.any { name.startsWith(it) } }
                environment()["CLAUDE_CODE_DISABLE_AUTO_MEMORY"] = "1"
                // Claude Code may pass its variables on to our server, which has to ask the real API.
                environment().remove("AIRPORTS_API_URL")
            }
            .redirectOutput(text)
            .redirectError(errors)
            .start()
        process.outputStream.close()
        val hasEnded = process.waitFor(MAX_SECONDS, TimeUnit.SECONDS)
        if (!hasEnded) process.destroyForcibly().waitFor()
        check(hasEnded) { "Claude Code took longer than $MAX_SECONDS seconds" }
        return Output(text.readText(), errors.readText())
    } finally {
        folder.deleteRecursively()
    }
}

/** Reads the messages that Claude Code prints, one per line. */
private fun readRun(output: Output): ClaudeRun {
    val messages = output.text.lines().filter { it.startsWith("{") }.map { Json.parseToJsonElement(it).jsonObject }
    val start = messages.firstOrNull { it.text("subtype") == "init" }
    val end = messages.lastOrNull { it.text("type") == "result" }
    checkNotNull(start) { "Claude Code did not start: ${output.errors}" }
    check("connected" in start["mcp_servers"].toString()) {
        "Claude Code did not connect to our server: ${start["mcp_servers"]} ${output.errors}"
    }
    checkNotNull(end) { "Claude Code gave no result: ${output.errors}" }

    val results = messages.contents("tool_result").associateBy { it.text("tool_use_id") }
    return ClaudeRun(
        calls = messages.contents("tool_use").map { call ->
            val result = results[call.text("id")]
            ToolCall(
                tool = call.text("name").orEmpty().removePrefix("mcp__airports__"),
                result = result?.get("content").let { (it as? JsonPrimitive)?.content ?: it.toString() },
                // A call without a result is of no use to the model either.
                isError = result == null || result.text("is_error") == "true",
            )
        },
        // Without a final answer, such as after too many turns, there is only the kind of the end.
        answer = end.text("result") ?: "no answer: ${end.text("subtype")}",
        isError = end.getValue("is_error").jsonPrimitive.boolean,
        listPriceDollars = end.getValue("total_cost_usd").jsonPrimitive.double,
    )
}

/** All parts of this [type] in the conversation: what the model asked for, and what it got back. */
private fun List<JsonObject>.contents(type: String): List<JsonObject> =
    mapNotNull { it["message"] as? JsonObject }
        .flatMap { it["content"] as? JsonArray ?: emptyList() }
        .map { it.jsonObject }
        .filter { it.text("type") == type }

private fun JsonObject.text(name: String): String? = (get(name) as? JsonPrimitive)?.content
