# Hosting the server yourself

This page is for running airports-mcp as a service that other computers can reach. To use it only on your own computer,
follow the [README](../README.md#getting-started) instead.

> [!WARNING]
> The server has no authentication and no request limits per client. Do not expose it to the internet as it is: anyone who
> can reach it can use it, and all requests together count towards the limits that airportsapi.com sets for your server.
> Put a reverse proxy in front of it that adds both.

## Settings

Start the server with `app/build/install/app/bin/app --http`. These environment variables change its settings:

| Variable | Default | Meaning |
|---|---|---|
| `HOST` | `127.0.0.1` | The address to listen on. Keep the default if the proxy runs on the same computer. |
| `PORT` | `8080` | The port to listen on |
| `ALLOWED_HOSTS` | only localhost | The host names that clients may use, separated by commas. Requests to `/mcp` for any other name get a 403. This does not replace authentication. |

MCP clients connect to `/mcp`. `/health` answers `ok` while the server is running, for example for a monitoring tool.

## Example with Caddy

[Caddy](https://caddyserver.com) is a web server that obtains HTTPS certificates automatically. In this example, it runs on
the same computer as airports-mcp and only forwards requests that carry a secret token. You need a domain name that
points to that computer, with ports 80 and 443 open. Replace `airports.example.com` with your own name everywhere.

1. Start airports-mcp for that name:

   ```bash
   ALLOWED_HOSTS=airports.example.com app/build/install/app/bin/app --http
   ```

2. In a folder outside the repository, save this as `Caddyfile`:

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

3. In the same folder, create the token once. The command saves it in a file that only you can read:

   ```bash
   (umask 077 && openssl rand -hex 32 > mcp-token)
   ```

4. Start Caddy there with that token, now and after every restart. The last line does nothing if the token is missing:

   ```bash
   export MCP_TOKEN=$(cat mcp-token)
   test -n "$MCP_TOKEN" && caddy run
   ```

5. Connect a client that can send a header, such as Claude Code. Replace `<token>` with the content of `mcp-token`:

   ```bash
   claude mcp add airports --transport http https://airports.example.com/mcp --header "Authorization: Bearer <token>"
   ```

The example does not limit the number of requests per client, so add a limit before you share the token. Clients that
cannot send a header of their own cannot use this setup.
