# airports-mcp

[![CI](https://github.com/MGabor11/airports-mcp/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/MGabor11/airports-mcp/actions/workflows/ci.yml)
[![Licence: Apache 2.0](https://img.shields.io/badge/licence-Apache_2.0-blue)](LICENSE)
[![Kotlin 2.4](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)

**An MCP server in Kotlin that lets AI assistants answer questions about airports with real data instead of from memory.**

The [Model Context Protocol](https://modelcontextprotocol.io) (MCP) is the open standard that connects AI assistants to
external tools and data. This server gives assistants such as Claude seven read-only tools to look up and search
airports, countries and regions, and to calculate the distance between airports. The data comes from
[airportsapi.com](https://airportsapi.com). The server runs on your own computer, or as a service that you host yourself.

## Example

> **You:** Which large airports are in Hungary, and how far is each from Heathrow?

The assistant calls `search_airports` once, `get_airport` once and `airport_distance` three times, and answers:

> Hungary has three airports classed as large in the airportsapi.com data. Straight-line (great-circle) distances from
> London Heathrow (LHR):
>
> | Airport | IATA | Distance from LHR |
> |---|---|---|
> | Budapest Liszt Ferenc International Airport | BUD | 1,489.5 km (804.3 nmi) |
> | Pécs-Pogány International Airport | PEV | 1,495.5 km (807.5 nmi) |
> | Debrecen International Airport | DEB | 1,648.1 km (889.9 nmi) |
>
> […]

*A real answer of Claude Haiku 5.5 from December 2026, shortened at the end.*

> [!IMPORTANT]
> **Not for navigation or flight planning.** This is an unofficial project, not affiliated with airportsapi.com. The data
> can be incomplete, out of date or wrong, and an AI model can misread it. The author takes no responsibility for the
> answers, so check anything that matters with an official source.

## Tools

| Tool | What it does | Example question |
|---|---|---|
| `get_airport` | Looks up one airport by its code: name, type, coordinates, elevation, country and region | What is the elevation of LHBP? |
| `search_airports` | Finds airports by name, code, type, country or region | Which large airports are in Hungary? |
| `get_country` | Looks up one country by its ISO code | Which country has the code HU? |
| `list_countries` | Lists all countries, or finds them by name or continent | Which countries are in South America? |
| `get_region` | Looks up one region, such as a state or county, by its ISO code | Which region is HU-BU? |
| `list_regions` | Lists the regions of a country, or finds regions by name | Which regions does Hungary have? |
| `airport_distance` | Calculates the straight-line distance between two airports, in kilometres and nautical miles | How far is Budapest airport from Heathrow? |

There is no need to name a tool in a question. The assistant chooses the tools it needs.

## Getting started

### 1. Build the server

You need Git and JDK 21 or newer. Any [OpenJDK](https://openjdk.org) distribution works. Both the build and the server
use the JDK in `JAVA_HOME`, so set it first and check the version:

```bash
export JAVA_HOME=/path/to/your/jdk
"$JAVA_HOME/bin/java" -version
```

With an older version, the server stops at the start with an `UnsupportedClassVersionError`.

Then build the server. The first build takes longer, because Gradle downloads its dependencies.

```bash
git clone https://github.com/MGabor11/airports-mcp.git
cd airports-mcp
./gradlew installDist
```

This creates the start script `app/build/install/app/bin/app`. On Windows, run `gradlew.bat installDist` and use
`app.bat` in the same folder.

### 2. Connect your assistant

Your assistant starts the server automatically. It only needs to know where the start script is.

**Claude Code**: run this command in the `airports-mcp` folder. `--scope user` makes the server available in all your
projects.

```bash
claude mcp add airports --scope user -e JAVA_HOME="$JAVA_HOME" -- "$PWD/app/build/install/app/bin/app"
```

Then start `claude` and enter `/mcp` to check the connection.

**Claude Desktop**: open *Settings → Desktop app*, choose *Manage* next to *Extensions*, and click *Edit config* under
*Local MCP servers*. In older versions, this is under *Settings → Developer*. Add the server to
`claude_desktop_config.json`, with the full paths on your computer. If the file already has content, keep it and add only
the `airports` entry under `mcpServers`. Then quit Claude Desktop completely and open it again.

```json
{
  "mcpServers": {
    "airports": {
      "command": "/path/to/airports-mcp/app/build/install/app/bin/app",
      "env": {
        "JAVA_HOME": "/path/to/your/jdk"
      }
    }
  }
}
```

On a Mac, both paths should be on the internal disk. macOS can stop a server on an external drive with `Operation not
permitted`, even if Claude Desktop itself may read that drive. In that case, copy the folder `app/build/install/app` to
the internal disk and use the copy.

Other MCP clients that can start a local server need the same command and the same variable.

### 3. Try it

Ask *How far is Budapest airport from Heathrow?* The assistant should call `airport_distance` and answer with about
1,490 km.

## Running over HTTP

The server can also run on its own and serve several clients over Streamable HTTP. By default, it only accepts
connections from the same computer.

```bash
app/build/install/app/bin/app --http
```

In a second terminal, check that it is running, and connect Claude Code to it:

```bash
curl http://127.0.0.1:8080/health
claude mcp add airports-http --transport http http://127.0.0.1:8080/mcp
```

> [!WARNING]
> The server has no authentication and no request limits per client. Do not expose it to the internet without a reverse
> proxy that adds both.

[Hosting the server yourself](docs/self-hosting.md) describes the settings and shows an example with Caddy, HTTPS and an
access token.

## Design

```mermaid
flowchart LR
    A[AI assistant] -->|stdio or HTTP| B[MCP server]
    B --> C["Tools<br>check the input,<br>word the result"]
    C --> D["API client<br>cache, rate limits"]
    D -->|HTTPS| E[airportsapi.com]
```

- **Written for the model.** Tool descriptions say when to use a tool and when to use another one. Results are short and
  structured, and an error explains what went wrong in words that the model can pass on.
- **Careful with untrusted data.** Input is checked before it becomes part of a URL. Text from the API loses its line
  breaks and hidden control characters, and is limited in length, before it reaches the model.
- **Considerate towards the API.** Answers are cached for 24 hours, and the server keeps to the published rate limits, per
  route and in total.
- **Stateless over HTTP.** Every request stands on its own. Requests for a foreign host or from a foreign web page are
  refused, which protects against DNS rebinding.
- **Tested at every level.** More than 400 unit tests, end-to-end tests of the built server against a fake API, and
  two weekly runs: one against the real API, and one that checks whether a Claude model chooses the right tools.

It is built with the official [MCP Kotlin SDK](https://github.com/modelcontextprotocol/kotlin-sdk),
[Ktor](https://ktor.io), coroutines and [Koin](https://insert-koin.io).

## Development

| Command | What it does |
|---|---|
| `./gradlew build` | Compiles the code, runs the unit and end-to-end tests, and analyses the code with detekt |
| `./gradlew realApiTest` | Tests the built server against the real airportsapi.com |
| `./gradlew toolChoiceTest` | Checks that a Claude model chooses the right tools. It needs Claude Code, and counts towards the limits of your Claude plan. |

[CLAUDE.md](CLAUDE.md) describes the structure of the code and its conventions.

## Development workflow

This project is developed with [Claude Code](https://claude.com/claude-code), and a person makes every merge decision.
Each change starts as a GitHub issue and goes through a pull request and CI before the maintainer merges it. The shared
configuration in [`.claude/`](.claude) includes specialised review agents for architecture, security and tests, and a
hook that blocks merges, direct pushes to `main` and access to secret files.

## Contributing

Please report problems and suggest improvements as [GitHub issues](https://github.com/MGabor11/airports-mcp/issues).
For a larger change, open an issue before you start. Run `./gradlew build` before you open a pull request, and follow
the conventions in [CLAUDE.md](CLAUDE.md).

## Data source and licence

All airport, country and region data comes from [airportsapi.com](https://airportsapi.com), a free API by
[Ryan Chandler](https://ryangjchandler.co.uk). Thank you for making it available! Please respect its rate limits.

The code is licensed under the [Apache License 2.0](LICENSE). The licence covers only the code in this repository, not
the data from airportsapi.com.

Copyright 2026 Gabor Marosfalvi
