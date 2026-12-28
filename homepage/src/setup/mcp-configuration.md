# MCP Configuration

MCP (Model Context Protocol) lets Peon AI connect to external tool servers — for example a documentation lookup server, a web search server, or any custom MCP-compatible service. The connected tools become available to the developer agent during implementation.

## Setup

Open **Window → Preferences → AI Peon → Peon MCP configuration**.

![Peon AI MCP Config](../assets/mcp-config.png)

Each server entry has a **Type** — **HTTP (Streamable)**, **HTTP (legacy SSE)**, or **STDIO (local process)** — plus common fields shared by all types.

### Common fields

| Field | Description |
|---|---|
| **Name** | Display name shown in the UI and used in log output. |
| **Protocol Version** | Dropdown with `Auto`, `2025-11-25`, `2026-07-28`, plus free text (e.g. `2024-11-05`). `Auto` (empty) is the default and lets the client detect the version the server supports. `2025-11-25`/`2024-11-05` = Legacy, `2026-07-28` = modern. Any other value triggers version detection, which can fail with `-32022` on dual-era servers. |

### HTTP fields

Two HTTP transports are supported:

- **HTTP (Streamable)** — the current MCP transport. Single endpoint (typically `/mcp`) that accepts JSON-RPC over `POST` and may upgrade to SSE for streaming responses. Use this for new servers.
- **HTTP (legacy SSE)** — the older transport from the `2024-11-05` spec. The client opens an SSE channel at `/sse` and posts messages back to a URL the server returns. Use this for servers that only expose `/sse` (e.g. `docs-mcp-server`).

If you get `Unexpected status code: 405`, you are most likely pointing the wrong transport at the server — switch between Streamable and legacy SSE.

| Field | Description |
|---|---|
| **URL** | Endpoint of the MCP server. For Streamable, e.g. `https://mcp.context7.com/mcp`. For legacy SSE, e.g. `http://127.0.0.1:6280/sse`. |
| **API Key** | Optional Bearer token. Leave empty if the server requires no authentication. |

### STDIO (local process) fields

STDIO servers run as a local subprocess. Peon AI starts the process and communicates over its stdin/stdout. This is useful for MCP servers that need access to personal credentials or local system resources.

| Field | Description |
|---|---|
| **Command** | Executable to launch, e.g. `uvx` or `npx`. |
| **Arguments** | Space-separated arguments passed to the command, e.g. `-y mcp-searxng`. |
| **Environment Variables** | Optional environment variables in `KEY=VALUE` format, one per line. Use this to pass tokens or configuration without exposing them in a URL. |

**Example — web search through your own SearXNG via `npx`:**

```
Type:      STDIO (local process)
Name:      searxng
Protocol Version: 2025-11-25
Command:   /path/to/node22/bin/npx
Arguments: -y mcp-searxng
Env:       PATH=/path/to/node22/bin:/usr/bin:/bin
           SEARXNG_URL=http://127.0.0.1:8888
```

::: info
Prerequisite: Replace /path/to/node22/bin with the absolute bin directory of your Node.js 22 installation. Use the absolute npx path and put each KEY=VALUE on a separate line.
:::

![SearXNG as MCP](../assets/searXNG-mcp-settings.png)

::: tip
Eclipse Peon AI also supports SearXNG as a drop in replacement for the build in search using DuckDuckGo
![SearXNG as default search](../assets/use-searXNG-as-default-search.png)
:::

## Enabling MCP

Enable the **MCP** toggle in the chat toolbar to activate the configured servers. Peon AI connects to all servers on toggle-on and disconnects on toggle-off. If a server fails to connect, that server is reported in the chat with its name and reason and remains inactive until restart or saving MCP preferences; other configured servers remain connected.

**Changes apply live:** saving the MCP preference page applies the new configuration immediately — no restart needed. An ordinary `applyConfig()` with unchanged configuration does not reconnect. An explicit save from the MCP preference page resets inactive servers and login prompts and retries them, even when the configuration is unchanged; already connected unchanged servers stay connected. With no configured servers, the toggle is disabled and Off. Removing the last server sets the intent Off; adding servers later starts Off until you enable MCP again.

## Notes

- MCP tools are exposed to every agent on the shared registry — **developer, planner and custom agents** — and to **Jon** via his own registry, and to the search sub-agent (which does include them). Exposed does **not** mean unrestricted: the per-agent **tool allowlist** (see [Custom agents](/setup/custom-agents) / agent config) filters MCP tools exactly like built-in tools.
- The search sub-agent (used during planning and implementation) also has access to MCP tools, so read-only MCP servers (e.g. documentation lookup, web search) are useful there too.
- If a configured server fails to connect, only that server remains inactive with an error naming the server and reason; the other configured servers stay connected.
- Tool names are taken directly from the server. If two servers expose a tool with the same name, the last one registered wins.

## Codegraph (built-in)

Codegraph is a **built-in** feature — do not add a `codegraph` entry here. It activates automatically when the active project is indexed (`.codegraph/`); see [Codegraph](/setup/codegraph). The server name `codegraph` is reserved: if an old manual entry still exists, it is skipped (with a log line) and the built-in wins.

## Suggested MCP Servers

| Server | Type | Hosting | Best for |
|---|---|---|---|
| [Context7](https://context7.com) | HTTP | Cloud (free) | Up-to-date docs for React, Spring, Vite and many other frameworks. No setup required. |
| [SearXNG MCP](https://www.npmjs.com/package/mcp-searxng) | STDIO (`npx -y mcp-searxng`, Env `SEARXNG_URL=http://127.0.0.1:8888`) | Self-hosted | Web search through your own [SearXNG](https://docs.searxng.org) instance (queries Google, DuckDuckGo and more, no API key). See below. |
| [Playwright MCP](https://github.com/microsoft/playwright-mcp) | STDIO (`npx -y @playwright/mcp@latest --headless`) | Local | A browser for the agents: navigate, snapshot, click, screenshot. See below. |
| [docs-mcp-server](https://github.com/arabold/docs-mcp-server) | HTTP (Streamable or legacy SSE) | Self-hosted | Any documentation site you can crawl. Fully private — nothing leaves your machine. |
| [openapi-mcp](https://github.com/janwilmake/openapi-mcp-server) | HTTP | Self-hosted | REST APIs with an OpenAPI 3.x spec. Exposes each endpoint as a callable tool. |
### Web search with your own SearXNG

The built-in `webSearch` asks DuckDuckGo like a desktop browser (Chrome, Edge or Safari) — you do not need a
DuckDuckGo MCP server. If your network still blocks DuckDuckGo (no results or a bot check), or if you want results
from several engines including Google, run a local [SearXNG](https://docs.searxng.org) and point the built-in
search at it.

1. Create `settings.yml` — SearXNG only answers JSON after you enable it:

   ```yaml
   use_default_settings: true
   server:
     secret_key: "<random, e.g. openssl rand -hex 32>"
     limiter: false
   search:
     formats:
       - html
       - json
   ```

2. Start it (Docker), reachable only from your machine:

   ```bash
   docker run -d --name searxng --restart unless-stopped \
     -p 127.0.0.1:8888:8080 -v "$PWD":/etc/searxng searxng/searxng:latest
   curl -s 'http://127.0.0.1:8888/search?q=test&format=json' | head -c 200
   ```

3. Enter `http://127.0.0.1:8888` in **Window > Preferences > AI Peon > Peon configuration > SearXNG URL**. Every `webSearch` of every agent now
   goes to your SearXNG; leave the field empty to go back to DuckDuckGo. If SearXNG is down or answers HTTP 403
   (JSON not enabled), the search says so — it never falls back to DuckDuckGo.

   Alternative without the field — the MCP server:

   ```
   Type:      STDIO (local process)
   Name:      searxng
   Protocol Version: 2025-11-25
   Command:   /path/to/node22/bin/npx
   Arguments: -y mcp-searxng
   Env:       PATH=/path/to/node22/bin:/usr/bin:/bin
              SEARXNG_URL=http://127.0.0.1:8888
   ```

   Use the absolute npx path and set PATH to the same Node.js bin directory. Put each KEY=VALUE on a separate line.
   The agents then get searxng_web_search and web_url_read. The variable name must be exactly SEARXNG_URL —
   with any other name the server connects but every search answers "SEARXNG_URL not set".

### Browser for the agents: Playwright MCP

[Playwright MCP](https://github.com/microsoft/playwright-mcp) gives the agents a real browser: open a URL, read
the page as an accessibility snapshot, click, fill forms, take screenshots. It runs as a plain STDIO process —
no server to start. Useful for checking a web UI you are building.

```
Type:      STDIO (local process)
Name:      playwright
Command:   npx
Arguments: -y @playwright/mcp@latest --headless --output-dir /tmp/playwright-mcp
```

Uses an installed Chrome; otherwise run `npx playwright install chromium` once. Without `--output-dir` it writes
its snapshot files to `.playwright-mcp/` in the working directory of Eclipse.

