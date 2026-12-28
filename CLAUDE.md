# CLAUDE.md

Guidance for Claude Code when working in this repository.

## Purpose

An MCP server in Kotlin/JVM that lets an AI assistant look up airports, countries and regions through
[airportsapi.com](https://airportsapi.com). It is also a learning project: the user writes much of the code by
hand, so explain the why, and don't implement more than was asked.

**Current state**: a stdio MCP server with one `hello` tool (`app/`, package `io.github.mgabor11.airportsmcp`). The
airport tools and hosting arrive ticket by ticket; the GitHub issues are the roadmap. Check the code before assuming
something exists.

## Commands

```bash
./gradlew build                                   # compile, test and run detekt; run before every PR
./gradlew test --tests "*.HelloToolTest"          # one test class
./gradlew detektMain                              # only detekt on the main code, all rules included
./gradlew installDist                             # build the server; start it with app/build/install/app/bin/app
```

Gradle itself runs on JDK 25 (`gradle/gradle-daemon-jvm.properties`); the code is compiled with the JDK 21
toolchain (`app/build.gradle.kts`). Gradle downloads either one if it is missing.

CI (`.github/workflows/ci.yml`) runs `./gradlew build --continue` on every pull request and on `main`. A failed run
has the test and detekt reports as a download. detekt uses its default rules plus `config/detekt/detekt.yml`. Fix a
finding instead of adding a baseline; use `@Suppress` only with a reason. detekt is a pre-release that has to match
the Kotlin version, so update the two together.

## Structure

Packages under `io.github.mgabor11.airportsmcp`, in the `app` module:

| File | Responsibility | Status |
|---|---|---|
| `App.kt` | Start the program | exists |
| `AirportsMcpServer.kt` | Server info, capabilities, list of tools | exists |
| `transport/StdioTransport.kt` | Serve one local client | exists |
| `transport/HttpTransport.kt` | Serve remote clients | AIR-011 |
| `tools/<Name>Tool.kt` | One tool: schema, input checks, wording of the result | `hello` exists |
| `api/AirportsApi.kt` and its models | HTTP and airportsapi.com, no MCP types | AIR-005 |

`tools` may use `api`, but `api` never uses `tools` or the MCP SDK. Create a package only when it gets its first file.

## Tool conventions

- One file per tool, with an `add<Name>Tool` function that registers it. The logic is a separate function that a test
  can call without a server.
- Every airport tool has a `title`, `readOnlyHint = true` and `openWorldHint = true`.
- A successful result has short text for the model, and `structuredContent` that matches the tool's `outputSchema`.
  `hello` is older than this rule and returns only text.
- An error has only text and `isError = true`.

## Conventions

- **Never print to stdout in stdio mode.** Stdout carries the MCP messages, and one stray line breaks the
  connection. No `print` or `println` (detekt fails the build on them); logs go to stderr. detekt can't see
  `System.out` or what a library writes, so check that a new library doesn't use stdout.
- **Check tool input before using it**, above all before it becomes part of a URL.
- **Expected failures are results**: a missing argument, an unknown code, a timeout or an API error returns
  `isError = true` with a message the model can explain. Never return a stack trace.
- **Rethrow `CancellationException`** before any broad `catch` in suspending code.
- **Write for the model**: a tool description says when to use the tool; a result is short, not raw JSON.
- **Dependencies** go through `gradle/libs.versions.toml` with a pinned version. Ask before adding one.
- **Tests** follow the `unit-test-generator` skill and never call the real API.
- The repository will become public: no secrets, personal data or local paths in any commit.

## Tickets, branches and commits

Ticket `AIR-NNN` is GitHub issue `#N`, zero-padded to three digits (`AIR-005` is issue #5).

- Branch: `<type>/AIR-NNN-<slug>`, with type `feature`, `fix`, `chore` or `docs`, e.g. `feature/AIR-005-add-get-airport`.
- Commit subject and PR title: `AIR-NNN Imperative subject`, at most 72 characters, no full stop at the end.
- PRs target `main`. Never push to `main` directly. Merging is always done by the user.

## Claude Code setup (`.claude/`)

| What | Use |
|---|---|
| `/start-ticket-implementation AIR-NNN` | Read the ticket, settle open questions, create the branch, then stop |
| `unit-test-generator` | How unit tests are written here |
| `commit-message` | Propose a message for the staged changes; commit after approval |
| `/review-squad` | Three parallel reviewers and one merged report on the current branch |
| `code-reviewer` agent | One quick review against the ticket; also defines the severities |
| `scripts/pr-gate.sh <PR>` | Says whether a PR is ready to merge |
| `hooks/guard.sh` | Runs before tool calls; blocks merges, pushes to `main` and access to secret files |

If the guard blocks something, tell the user instead of working around it.
