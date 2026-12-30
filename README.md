# airports-mcp

**airports-mcp** is a server for the [Model Context Protocol](https://modelcontextprotocol.io) (MCP), the open standard
that connects AI assistants to external tools and data. Written in Kotlin, it lets assistants such as Claude answer
questions about airports with data from [airportsapi.com](https://airportsapi.com) instead of from memory.

Its seven read-only tools look up and search airports, countries and regions, and calculate the distance between two
airports. The server runs locally over stdio, or as a self-hosted service over Streamable HTTP. It validates its input,
caches answers and respects the rate limits of the API. Unit tests, end-to-end tests and tests with a real Claude model
cover its behaviour.

> [!IMPORTANT]
> **Not for navigation or flight planning.** This is an unofficial project, not affiliated with airportsapi.com. The data
> can be incomplete, out of date or wrong, and an AI model can misread it. The author takes no responsibility for the
> answers, so check anything that matters with an official source.

## Contents

- [Tools](#tools)
- [Run it locally](#run-it-locally)
- [Host it yourself](#host-it-yourself)
- [How it is built](#how-it-is-built)
- [Data source and licence](#data-source-and-licence)

## Tools

| Tool | What it does | Example question |
|---|---|---|
| `get_airport` | Looks up one airport by its code: name, type, coordinates, elevation, country and region | How high is LHBP? |
| `search_airports` | Finds airports by name, code, type, country or region | Which large airports are in Hungary? |
| `get_country` | Looks up one country by its ISO code | Which country has the code HU? |
| `list_countries` | Lists countries, all of them or by name or continent | Which countries are in South America? |
| `get_region` | Looks up one region, such as a state or county, by its ISO code | Which region is HU-BU? |
| `list_regions` | Lists the regions of a country, or finds regions by name | Which regions does Hungary have? |
| `airport_distance` | Calculates the straight-line distance between two airports, in kilometres and nautical miles | How far is Budapest airport from Heathrow? |

You don't have to name a tool. Ask your question, and the assistant picks the tools it needs.

## Run it locally

### 1. Build the server

You need Git and a JDK, version 21 or newer, such as [Eclipse Temurin](https://adoptium.net). Set `JAVA_HOME` to the
folder of that JDK, because both the build and the server use it, and check the version:

```bash
export JAVA_HOME=/path/to/your/jdk
"$JAVA_HOME/bin/java" -version
```

Then build the server. The first build takes longer, because Gradle downloads what it needs.

```bash
git clone https://github.com/MGabor11/airports-mcp.git
cd airports-mcp
./gradlew installDist
```

This creates the start script `app/build/install/app/bin/app`. On Windows, use `gradlew.bat installDist` and the script
`app.bat` in the same folder.

You don't start the server yourself: the assistant does, each time it needs it.

### 2. Connect your assistant

**Claude Code**: run this in the `airports-mcp` folder. With `--scope user`, the server is available in all your projects.

```bash
claude mcp add airports --scope user -e JAVA_HOME="$JAVA_HOME" -- "$PWD/app/build/install/app/bin/app"
```

Then start `claude` and type `/mcp` to see whether it is connected.

**Claude Desktop**: open *Settings → Developer → Edit Config*, and add the server to `claude_desktop_config.json`.
Replace both paths with your own; they have to be complete. Then restart Claude Desktop.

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

Any other MCP client that can start a local server works in the same way.

### 3. Try it

Ask: *How far is Budapest airport from Heathrow?* The answer should be about 1,490 km, and come from `airport_distance`.

### Over HTTP

The server can also run on its own and serve several clients over HTTP. By default, only your own computer can reach it.

```bash
app/build/install/app/bin/app --http
```

In a second terminal, check that it runs, and connect Claude Code to it:

```bash
curl http://127.0.0.1:8080/health
claude mcp add airports-http --transport http http://127.0.0.1:8080/mcp
```

## Host it yourself

> [!WARNING]
> The server has no login and no limits per client. Never put it on a public address as it is. Whoever can reach it can
> use it, and all requests count towards the API's limits for your server. Put a reverse proxy in front of it that adds
> both.

These environment variables change the settings for `--http`:

| Variable | Default | Meaning |
|---|---|---|
| `HOST` | `127.0.0.1` | The address to listen on. Keep the default if the proxy runs on the same computer. |
| `PORT` | `8080` | The port to listen on |
| `ALLOWED_HOSTS` | only localhost | The host names that clients may use, separated by commas. Requests to `/mcp` for any other name get a 403. This is no login. |

`/mcp` is the address for MCP clients. `/health` answers `ok` while the server runs, for example for a monitoring tool.

### Example with Caddy

[Caddy](https://caddyserver.com) is a web server that gets HTTPS certificates by itself. In this example it runs on the
same computer as airports-mcp, and only lets requests with your secret token through. You need a domain name that points
to that computer, with ports 80 and 443 open. Replace `airports.example.com` with your own name everywhere.

1. Start airports-mcp for that name:

   ```bash
   ALLOWED_HOSTS=airports.example.com app/build/install/app/bin/app --http
   ```

2. Save this as `Caddyfile`:

   ```
   airports.example.com {
   	@authorized header Authorization "Bearer {$MCP_TOKEN}"
   	handle @authorized {
   		reverse_proxy 127.0.0.1:8080
   	}
   	handle {
   		respond 401
   	}
   }
   ```

3. Create a token, keep it secret, and start Caddy in the folder of the `Caddyfile`. The last line only starts Caddy if
   there is a token, so use it every time:

   ```bash
   export MCP_TOKEN=$(openssl rand -hex 32)
   echo "$MCP_TOKEN"
   test -n "$MCP_TOKEN" && caddy run
   ```

4. Connect a client that can send a header, such as Claude Code, with that token:

   ```bash
   claude mcp add airports --transport http https://airports.example.com/mcp --header "Authorization: Bearer <token>"
   ```

The example does not limit the requests per client: everyone with the token can send as many as they like. Add a limit
before you share the token. Clients that can't send a header of their own can't use this example.

## How it is built

- [Kotlin](https://kotlinlang.org) on the JVM, with coroutines
- The official [MCP Kotlin SDK](https://github.com/modelcontextprotocol/kotlin-sdk)
- [Ktor](https://ktor.io) for the HTTP client and server, and [Koin](https://insert-koin.io) for dependency injection
- JUnit and WireMock for the tests, detekt for static analysis, and GitHub Actions for CI

| Command | What it does |
|---|---|
| `./gradlew build` | Compiles, runs the unit and end-to-end tests with a fake API, and runs detekt |
| `./gradlew realApiTest` | Tests the built server against the real airportsapi.com |
| `./gradlew toolChoiceTest` | Checks that a Claude model picks the right tools. It needs Claude Code, and uses the limits of your Claude plan. |

[CLAUDE.md](CLAUDE.md) describes the structure of the code and its conventions.

## Data source and licence

All airport, country and region data comes from [airportsapi.com](https://airportsapi.com), a free API by
[Ryan Chandler](https://ryangjchandler.co.uk). Thank you for making it available! Please respect its rate limits.

The code is licensed under the [Apache License 2.0](LICENSE). The licence covers only the code in this repository, not
the data from airportsapi.com.

Copyright 2026 Gabor Marosfalvi
