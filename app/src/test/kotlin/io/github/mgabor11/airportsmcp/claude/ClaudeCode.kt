package io.github.mgabor11.airportsmcp.claude

import io.github.mgabor11.airportsmcp.realapi.gradleProperty
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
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
internal const val CLAUDE = "claude"

private const val TOOL_PREFIX = "mcp__airports__"
private const val MAX_SECONDS = 120L

/** What Claude Code did with one question. */
internal class ClaudeRun(
    /** The names of our tools it called, in this order. */
    val tools: List<String>,
    /** The final answer, or the reason why there is none, such as a reached limit. */
    val answer: String,
    val isError: Boolean,
    /** What the run would cost with an API key. A Claude plan is not billed for it. */
    val listPriceDollars: Double,
)

/**
 * Asks Claude Code one question in a new session. It has only the tools of the installed server, and none of the
 * settings, instructions or other tools on this machine, so only our names and descriptions can guide the model.
 */
internal fun askClaude(question: String): ClaudeRun {
    // Outside the repository, because its CLAUDE.md would give some answers away.
    val folder = createTempDirectory("claude-test").toFile()
    try {
        val output = File(folder, "output.jsonl")
        val errors = File(folder, "errors.txt")
        val process = ProcessBuilder(claudeCommand(question))
            .directory(File(folder, "empty").apply { mkdir() })
            .apply {
                // With an API key, Claude Code would no longer use the plan, and each run would cost money.
                environment() -= setOf("ANTHROPIC_API_KEY", "ANTHROPIC_AUTH_TOKEN")
                environment()["CLAUDE_CODE_DISABLE_AUTO_MEMORY"] = "1"
            }
            .redirectOutput(output)
            .redirectError(errors)
            .start()
        process.outputStream.close()
        val hasEnded = process.waitFor(MAX_SECONDS, TimeUnit.SECONDS)
        if (!hasEnded) process.destroyForcibly().waitFor()
        check(hasEnded) { "Claude Code took longer than $MAX_SECONDS seconds" }

        return checkNotNull(readRun(output.readLines())) { "Claude Code gave no result: ${errors.readText()}" }
    } finally {
        folder.deleteRecursively()
    }
}

private fun claudeCommand(question: String): List<String> {
    val servers = buildJsonObject {
        putJsonObject("mcpServers") {
            putJsonObject("airports") {
                put("type", "stdio")
                put("command", gradleProperty("installedServer"))
                putJsonObject("env") { put("JAVA_HOME", System.getProperty("java.home")) }
            }
        }
    }
    return listOf(
        "claude", "--print", question,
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
    )
}

/** Reads the messages that Claude Code prints, one per line. Returns null if it stopped before the result. */
private fun readRun(lines: List<String>): ClaudeRun? {
    val messages = lines.map { Json.parseToJsonElement(it).jsonObject }
    val server = messages.firstOrNull { it.text("subtype") == "init" }?.get("mcp_servers")
    check(server.toString().contains("connected")) { "Claude Code did not connect to our server: $server" }

    val result = messages.lastOrNull { it.text("type") == "result" } ?: return null
    return ClaudeRun(
        tools = messages.filter { it.text("type") == "assistant" }
            .flatMap { it.getValue("message").jsonObject["content"] as? JsonArray ?: emptyList() }
            .map { it.jsonObject }
            .filter { it.text("type") == "tool_use" }
            .mapNotNull { it.text("name")?.removePrefix(TOOL_PREFIX) },
        // Without a final answer, such as after too many turns, there is only the kind of the end.
        answer = result.text("result") ?: "no answer: ${result.text("subtype")}",
        isError = result.getValue("is_error").jsonPrimitive.boolean,
        listPriceDollars = result.getValue("total_cost_usd").jsonPrimitive.double,
    )
}

private fun JsonObject.text(name: String): String? = get(name)?.jsonPrimitive?.content
