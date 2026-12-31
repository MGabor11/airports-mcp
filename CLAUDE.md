# CLAUDE.md

Guidance for Claude Code when working in this repository.

## Purpose

An MCP server in Kotlin/JVM that lets an AI assistant look up airports, countries and regions through
[airportsapi.com](https://airportsapi.com). It is also a learning project: the user writes much of the code by
hand, so explain the why, and don't implement more than was asked.

**Current state**: an MCP server for stdio and HTTP (`app/`, package `io.github.mgabor11.airportsmcp`) with seven tools:
`get_airport`, `search_airports`, `get_country`, `list_countries`, `get_region`, `list_regions` and
`airport_distance`. People run it themselves, as `README.md` explains; a hosted server is not planned. More tools may
arrive ticket by ticket; the GitHub issues are the roadmap. Check the code before assuming something exists.

## Commands

```bash
./gradlew build                                   # compile, test and run detekt; run before every PR
./gradlew test --tests "*.GetAirportToolTest"     # one test class
./gradlew e2eTest                                 # test the built server against a fake API; part of build
./gradlew detektMain                              # only detekt on the main code, all rules included
./gradlew realApiTest                             # test the built server against the real API; not part of build
./gradlew toolChoiceTest                          # ask a Claude model questions that need the tools; not part of build
./gradlew installDist                             # build the server; start it with app/build/install/app/bin/app
```

Started without arguments, the program serves one local client over stdio. `app/build/install/app/bin/app --http` serves
remote clients at `/mcp`, with a health check at `/health`. Three environment variables change the settings
for HTTP, and one works for both:

| Variable | Default | Meaning |
|---|---|---|
| `PORT` | `8080` | The port to listen on |
| `HOST` | `127.0.0.1` | The address to listen on; for other computers, use `0.0.0.0` and also set `ALLOWED_HOSTS` |
| `ALLOWED_HOSTS` | only localhost | Allowed names, separated by commas; any other `Host` or `Origin` gets a 403 |
| `AIRPORTS_API_URL` | `https://airportsapi.com/api` | The address of the API, for stdio too; meant for tests with a fake API. Plain `http` only for this computer |

`ALLOWED_HOSTS` only protects against web pages that use someone's browser (DNS rebinding). It is no login: any other
client can send the host name it likes. There are no limits per client either, so don't put the server on a public
address without a proxy that adds both. The example with Caddy in `docs/self-hosting.md` adds a token, but no limits.

Gradle itself runs on JDK 25 (`gradle/gradle-daemon-jvm.properties`); the code is compiled with the JDK 21
toolchain (`app/build.gradle.kts`). Gradle downloads either one if it is missing.

CI (`.github/workflows/ci.yml`) runs `./gradlew build --continue` on every pull request and on `main`. A failed run
has the test and detekt reports as a download. detekt uses its default rules plus `config/detekt/detekt.yml`. Fix a
finding instead of adding a baseline; use `@Suppress` only with a reason. detekt is a pre-release that has to match
the Kotlin version, so update the two together.

`./gradlew e2eTest` starts the program that `installDist` creates and uses it from the outside, with WireMock in place of
the API. In `build`, only these tests run `main()`. The logs of the servers are in
`app/build/reports/e2e-server.log`.

`.github/workflows/real-api.yml` runs `./gradlew realApiTest` every Monday, or by hand. If it fails, first check whether
airportsapi.com is down or has changed.

`./gradlew toolChoiceTest` checks that a model picks the right tool. Run it after changing the name, description or
result of a tool, but not more often than needed: it uses the limits of the user's Claude plan. It starts Claude Code
with Haiku 5.5, or with another model through `-PclaudeModel=<id>`. A run asks 36 to 54 short questions, worth about
$0.02 at API prices, or $0.38 with Sonnet 5.6 (measured in December 2026). **Never let it cost money**: it only accepts
the login of a Claude plan, and no API key or cloud account.

`.github/workflows/tool-choice.yml` runs it with Haiku 5.5 every Monday, an hour after `real-api.yml`, or by hand with
any model. If it fails, check first whether `real-api.yml` failed too, because then the API is the most likely cause.
Otherwise, read the bad answers in the log and start it once more, before looking for a bug: a model doesn't always
answer alike.

The workflow uses the token from `claude setup-token` as `CLAUDE_CODE_OAUTH_TOKEN`. That is a secret of the GitHub
environment `claude`, which is limited to `main`. Never store it as a secret of the repository. It is valid for one
year, so renew it before the end of December 2027.

All workflows pin their actions to a commit, with the version as a comment, because a version can be moved to other
code. Dependabot suggests updates once a month (`.github/dependabot.yml`).

## Structure

Packages under `io.github.mgabor11.airportsmcp`, in the `app` module:

| File | Responsibility | Status |
|---|---|---|
| `App.kt` | Choose the transport and start the program | exists |
| `server/AirportsMcpServer.kt` | Server info, capabilities, list of tools | exists |
| `di/ServerModule.kt` | Tell Koin how to create and connect the objects of the server | exists |
| `transport/StdioTransport.kt` | Serve one local client | exists |
| `transport/HttpTransport.kt` | Serve remote clients, and read the settings for that | exists |
| `tools/<Name>Tool.kt` | One tool: schema, input checks, wording of the result | seven exist |
| `tools/ToolArguments.kt`, `ToolSchemas.kt`, `ToolResults.kt` | Shared: input checks, schemas, lists, errors | exists |
| `tools/CountryFormat.kt`, `RegionFormat.kt` | How a country or region looks in a result | exists |
| `tools/GreatCircleDistance.kt` | Distance between two coordinates, pure functions | exists |
| `api/AirportsApi.kt` and its models | HTTP and airportsapi.com, no MCP types | exists |
| `api/ApiSettings.kt` | The address of the API: read the setting and check it | exists |
| `api/ExpiringCache.kt` | Remember answers in memory, with an expiry and a size limit | exists |
| `api/RateLimiter.kt` | Count the requests, and say when there is room for another one | exists |

The packages depend on each other in one direction only: `App.kt` uses `di`, `transport` and `api`; `di` uses `server`
and `api`; `server` uses `tools` and `api`; `tools` uses `api`. `api` and `transport` use none of the others, and `api`
never uses the MCP SDK. Create a package only when it gets its first file.

## Tool conventions

- One file per tool, with an `add<Name>Tool` function that registers it. The logic is a separate function that a test
  can call without a server.
- Every airport tool has a `title`, `readOnlyHint = true` and `openWorldHint = true`.
- A successful result has short text for the model, and `structuredContent` that matches the tool's `outputSchema`.
- Some clients, such as Claude Code, show the model only `structuredContent`. So everything the model needs to know must
  be in there too, for example a hint or a warning in `note`.
- An error has only text and `isError = true`.
- The `instructions` in `AirportsMcpServer.kt` credit the data source, and clients can pass them on to the model. So run
  `toolChoiceTest` after changing them, as for a tool description.
- `README.md` lists every tool. Update its table when a tool is added, renamed or removed.
- A list tool takes `limit` (1 to 100, default 30) and `cursor`, and returns `nextCursor` if there is more. No matches
  is a success with an empty list and a hint in `note`, not an error.

## Quirks of airportsapi.com

Its documentation doesn't mention these. They were found by trying in December 2026.

- `filter[country_id]` and `filter[region_id]` find nothing when given an ISO code. Use the path instead, such as
  `/countries/HU/airports`. Codes in a path must be in upper case.
- A cursor it can't read gives the first page with status 200, so `AirportsApi` checks for `prev_cursor`.
- `filter[code]` matches a part of the main code, never the IATA code.
- A comma in a filter means "or".
- The published limits are 150 requests per minute per endpoint and 300 in total. An endpoint is a route, not a URL:
  `airports/BUD` and `airports/LHR` count together, `countries/HU/airports` separately. A 404 counts too.
- The name filter respects accents, and never finds a capital letter with an accent (`rebro` finds Örebro).

## Conventions

- **HTTP is stateless**: every request stands on its own, and all of them share one `Server` and one `AirportsApi`. So
  a tool can't remember anything about a client.
- **The health check is `/health`**, not `/healthz`: Cloud Run reserves some paths that end in `z`.
- **Test a tool call over both transports**: a test in `AirportsMcpServerClientTest` runs over stdio and over HTTP.
- **Never print to stdout in stdio mode.** Stdout carries the MCP messages, and one stray line breaks the
  connection. No `print` or `println` (detekt fails the build on them); logs go to stderr. detekt can't see
  `System.out` or what a library writes, so check that a new library doesn't use stdout.
- **Koin only runs at the start**: only `App.kt` and the `di` package use it. Everything else gets its dependencies as
  parameters, so no `inject()`, `get()` or `KoinComponent`. detekt fails the build on a Koin import anywhere else, and
  on `printLogger()`, which can write to stdout. `ServerModuleTest` finds a missing definition. A
  dependency gets no default value, so that a forgotten `get()` doesn't compile. Tests create the API client with
  `testApi()`, which fills in what they don't care about.
- **Check tool input before using it**, above all before it becomes part of a URL.
- **Don't trust text from the API**: every string that leaves the `api` package goes through `toSafeText()`, which
  removes line breaks and limits the length. Nothing enforces this, so remember it for a new field. The one exception
  is a cursor: it is checked against `cursorPattern`, because a shortened cursor no longer works.
- **Expected failures are results**: a missing argument, an unknown code, a timeout or an API error returns
  `isError = true` with a message the model can explain. Never return a stack trace.
- **Cache only what stays true**: a usable answer (24 hours) or a 404 (10 minutes), never another failure. Every request
  goes through `fetch` in `AirportsApi`, which takes care of the cache and the limits.
- **Rethrow `CancellationException`** before any broad `catch` in suspending code.
- **Write for the model**: a tool description says when to use the tool; a result is short, not raw JSON.
- **Dependencies** go through `gradle/libs.versions.toml` with a pinned version. Ask before adding one.
- **Tests** follow the `unit-test-generator` skill and never call the real API in `./gradlew build`. Only tests tagged
  `real-api` or `tool-choice` may, in the `realapi` and `toolchoice` test packages. Keep those few, and check only
  facts that stay true. Tests tagged `e2e`, in the `e2e` package, start the installed server. Keep those few too: use
  them for what only the whole program can show.
- The repository is public: no secrets, personal data or local paths in any commit.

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
