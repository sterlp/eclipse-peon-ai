<div>
<a href="/marketplace-client-intro?mpc_install=7370342" class="drag" title="Drag to your running Eclipse* workspace. *Requires Eclipse Marketplace Client">
<img style="width:80px;" typeof="foaf:Image" class="img-responsive" src="https://marketplace.eclipse.org/modules/custom/eclipsefdn/eclipsefdn_marketplace/images/btn-install.svg" alt="Drag to your running Eclipse* workspace. *Requires Eclipse Marketplace Client" />
</a>
&nbsp;&nbsp;
<img typeof="foaf:Image" class="img-responsive" src="https://github.com/sterlp/eclipse-peon-ai/actions/workflows/maven.yml/badge.svg" />
</div>

# Eclipse Peon AI

A lightweight, context-aware LLM assistant that integrates directly into your Eclipse workbench to support developers in their daily workflow.

![Example](./homepage/src/assets/example.png)

[Install](#update-site) · [Configuration](https://peon-ai-4e.sterl.org/setup/configuration) · [Documentation](https://peon-ai-4e.sterl.org)

## Jon mode — one PO and his team

Jon is the product-owner agent. He keeps the design docs, asks the questions that are still open, and has
Plan, Dev and Review build the feature — you talk to Jon, the team works the details. He can run a whole
cycle on his own and reports back at the end. Single threaded for now, for best local performance.

[Jon & Team](https://peon-ai-4e.sterl.org/setup/peon-po)

## Features

- **Chat interface** — interactive AI chat with syntax-highlighted code blocks and markdown rendering
- **Multiple chat tabs (beta)** — several conversations side by side in one window, each with its own
  history and model, restored after a restart ([known limitations](#chat-tabs-are-beta))
- **Voice chat** — talk to your peon instead of typing ([setup](https://peon-ai-4e.sterl.org/setup/voice-config))
- **Workspace tools** — read, write, search, edit, build and test from the chat
- **Context awareness** — knows the active workspace, editor and selection ([selections](https://peon-ai-4e.sterl.org/usage/selections))
- **Conversation compaction** — automatic and manual context compression, with its own threshold and compact model ([details](https://peon-ai-4e.sterl.org/usage/compact))
- **Codegraph** — auto-connects the [codegraph](https://github.com/colbymchenry/codegraph) knowledge graph when the project is indexed: one `codegraph_explore` call instead of search loops ([setup](https://peon-ai-4e.sterl.org/setup/codegraph))
- **MCP servers** — HTTP and STDIO, and a server that asks for OAuth2 logs in from Eclipse right in the chat; tokens stay in memory ([MCP guide](https://peon-ai-4e.sterl.org/setup/mcp-configuration))
- **Web search you can point anywhere** — DuckDuckGo out of the box, or one preference field to your own [SearXNG](https://docs.searxng.org) instance ([guide](https://peon-ai-4e.sterl.org/setup/mcp-configuration#web-search-with-your-own-searxng))
- **Peon memory** — "remember this", "always do", "never do" keeps workspace rules across sessions ([guide](https://peon-ai-4e.sterl.org/peon-memory))
- **Custom agents, commands, skills** — your own agents with their own prompt and tool allowlist ([agents](https://peon-ai-4e.sterl.org/setup/custom-agents), [commands](https://peon-ai-4e.sterl.org/setup/commands), [skills](https://peon-ai-4e.sterl.org/setup/agents-and-skills))
- **Any provider, local or hosted** — Ollama, LM Studio, OpenAI and OpenAI-compatible, Azure Foundry, GitHub Copilot, Google Gemini, Mistral, Anthropic Claude, GitHub Models ([configuration](https://peon-ai-4e.sterl.org/setup/configuration))

### Chat tabs are beta

Multiple conversations in one window work: a tab keeps its own conversation, model and running turn,
its title carries the lane number (`#2 debug startup`), and open conversations come back after a
restart. Closing a tab deletes that conversation and frees its number.

Known limitations in the 2.21.x line, all of them tracked:

- One workspace context per window instead of per tab — selecting or pinning a project in one tab
  changes it for the others, and an inactive tab still follows the workbench selection.
  [#205](https://github.com/sterlp/eclipse-peon-ai/issues/205)
- A pinned project is not stored with the tab, so no pin survives a restart.
  [#204](https://github.com/sterlp/eclipse-peon-ai/issues/204)
- The codegraph connection follows the window's project, not the tab's.
  [#202](https://github.com/sterlp/eclipse-peon-ai/issues/202)
- Every tab opens its own MCP client set; a failing server is reported once per window as a
  workaround, not once per tab. [#203](https://github.com/sterlp/eclipse-peon-ai/issues/203)
- `Ctrl+T` and `Ctrl+W` are not bound (the workbench claims them). Cycling works with
  `Ctrl+Tab` / `Ctrl+Shift+Tab` / `Ctrl+PageUp` / `Ctrl+PageDown` while the chat view has focus,
  create, rename and close work from the tab bar and its context menu.
- A tab you never typed into is not restored, and a label typed into such a tab is lost with it —
  a conversation starts when its first message does.

Tabs become part of the feature set with `3.0.0`; until then expect changes here.
Feature discussion: [#190](https://github.com/sterlp/eclipse-peon-ai/issues/190).

## Installation

### Eclipse version

Peon AI is built and tested against the Eclipse 2026-09 target platform.

Eclipse 2025-12 should work as well — every bundle range resolves there, and the only failure
measured on 2025-12 was a Java reference search aborting with an internal JDT error. That error is
an upstream bug ([eclipse-jdt/eclipse.jdt.core#5188](https://github.com/eclipse-jdt/eclipse.jdt.core/issues/5188)),
fixed 2026-07-22 and contained in the `jdt.core` shipped with Eclipse 2026-09; no Peon AI change can
work around it. Symptom, cause and remedy:
[Troubleshooting](https://peon-ai-4e.sterl.org/setup/troubleshooting#reference-search-fails-on-eclipse-older-than-2026-09).

### Update site

1. Go to **Help > Install New Software**
2. Add the update site: [https://sterlp.github.io/eclipse-peon-ai/](https://sterlp.github.io/eclipse-peon-ai/)
3. Select "Eclipse Peon AI" and follow the installation wizard
4. Restart Eclipse
5. Open the view: **Window > Show View > Other...** > search "Peon AI"

![Install](./homepage/src/assets/install.png)

### Eclipse marketplace

- [Peon AI on eclipse marketplace](https://marketplace.eclipse.org/content/peon-ai)

### Also useful

- [Previewer](https://marketplace.eclipse.org/content/previewer) for markdown and Mermaid in the editor
- [models.dev](https://models.dev/) to find a free hosted model

## Configuration

Configure via **Window > Preferences > AI Peon**:

Example — OpenAI, here against an OpenAI-compatible server; any other one works the same way with its own URL:

![OpenAI setup](./homepage/src/assets/open-ai-setup.png)

Providers in the order of the dropdown, with the label you see there:

| Provider | Dropdown label | Model | Base URL | API Key |
|----------|----------------|-------|----------|---------|
| `OPEN_AI` | OpenAI (llama.cpp, unsloth, OmniRoute) | `gpt-4o`, `gpt-4o-mini`, or any model of your server | required — example `https://api.openai.com/v1`; OpenAI-compatible servers use their own URL | required |
| `LM_STUDIO` | LM Studio (OpenAI-compatible) | `qwen/qwen3.8-27b` | `http://localhost:1234/v1` — built in, may stay empty | — |
| `OLLAMA` | Ollama | `llama3.2`, `codellama`, `qwen3.8-27b` | `http://localhost:11434` — built in, may stay empty | — |
| `OPEN_AI_OFFICIAL` | OpenAI-Official Azure Foundry | whatever the endpoint serves — use Refresh | required — your Azure Foundry / OpenAI Responses API endpoint | required |
| `GITHUB_COPILOT` | OpenAI-GitHub Copilot (subscription) | Claude Sonnet/Opus, GPT-5, etc. | `https://api.githubcopilot.com` — built in, may stay empty | OAuth login |
| `GOOGLE_GEMINI` | Google Gemini | `gemini-3.8-flash` | *(leave empty)* | Google AI Studio key |
| `MISTRAL` | Mistral | `mistral-large-latest`, `devstral-latest` | *(leave empty)* | required |
| `ANTHROPIC` | Anthropic Claude | `claude-sonnet-4-6`, `claude-opus-4-8` | *(leave empty)* for `api.anthropic.com`, or your gateway URL | required |
| `GITHUB_MODELS` | GitHub Models (PAT) | the GitHub catalog — use Refresh | `https://models.github.ai/inference` — built in, may stay empty | GitHub PAT |

> **OpenAI-compatible APIs** (LM Studio, OpenRouter, vLLM, GitHub Models, …): use appropriate provider or `OPEN_AI` with custom base URL.
> 
> **GitHub Copilot Subscription:** Click "Login with GitHub Copilot..." in preferences to authenticate and access Claude Sonnet/Opus, GPT-5, and other Copilot models.

## Tools

Workspace: read, write and delete files, targeted find-and-replace line edits, find files by name
(`*`, `?`, camelCase), full-text grep, list projects with their type, build a project and report
errors, run JUnit tests with failures and stack traces, and a read-only diagnostic shell (git, mvn,
npm …) with tool-side output control instead of shell pipes.

Code: find types, references and implementations through Eclipse JDT, plus `codegraph_explore` when
the project is indexed.

Web: fetch a URL as markdown, web search against DuckDuckGo or your own SearXNG.

Interaction: `askUser` — a question with predefined answers you click, or open in the field and extend.

Agents: custom agents, slash-commands, skills, workspace memory, and the docs linter with
use-case IDs for the design docs.

Still open: a dedicated git tool (status, diff, commit, log) and Eclipse refactorings.

## .peon Config Directory (`~/.peon`)

Customize Peon AI with agents, commands, and skills — change the base directory via
**Window > Preferences > AI Peon**:

```text
~/.peon/
├── agents/               # Custom agents (each a folder with AGENT.md)
│   ├── agent-order.txt   # Controls agent presentation order in UI
│   ├── planner/          →  AGENT.md    (name, model, tools, handover: …)
│   └── reviewer/         →  AGENT.md
├── commands/             # Slash-commands (/review, /plan, …)
│   ├── review.md
│   └── plan.md
└── skills/               # Reusable skill definitions (sub-folder per skill)
    ├── spring-boot-patterns/   →  SKILL.md
    └── eclipse-rcp-tips/       →  SKILL.md
```

- **Agents** — full system prompt + tool allowlist, shown in the agent dropdown. See [Custom Agents](https://peon-ai-4e.sterl.org/setup/custom-agents).
- **Commands** — quick one-shot standing orders triggered with `/`. See [Commands](https://peon-ai-4e.sterl.org/setup/commands).
- **Skills** — reusable cross-project instruction sets, loaded on-demand by the LLM. Follows the [agentskills.io](https://agentskills.io/specification) spec. Browse ready-made skills at [ai-skill-codex](https://github.com/sterlp/ai-skill-codex).

> Quickstart by cloning https://github.com/sterlp/ai-skill-codex

## Requirements

- Java 21
- Eclipse 2026-09 or newer — why, and the 2025-12 situation: [Eclipse version](#eclipse-version)

## Building from Source

```bash
mvn clean verify
```

For development, launch with: `-clean -clearPersistedState`

## Documentation

User documentation: [peon-ai-4e.sterl.org](https://peon-ai-4e.sterl.org)

- [Installation Guide](https://peon-ai-4e.sterl.org/setup/installation)
- [Configuration](https://peon-ai-4e.sterl.org/setup/configuration)
- [MCP and web search](https://peon-ai-4e.sterl.org/setup/mcp-configuration)
- [AGENTS.md & Skills](https://peon-ai-4e.sterl.org/setup/agents-and-skills)
- [Keyboard shortcuts](https://peon-ai-4e.sterl.org/usage/keyboard-shortcuts)
- [Building](https://peon-ai-4e.sterl.org/development/building)
- [Architecture](https://peon-ai-4e.sterl.org/development/architecture)

Design specs — what the feature is supposed to do, per rule and use case:
[docs/index.md](docs/index.md), core in [org.sterl.llmpeon.core/docs/index.md](org.sterl.llmpeon.core/docs/index.md),
plugin in [org.sterl.llmpeon/docs/index.md](org.sterl.llmpeon/docs/index.md). Changes:
[CHANGELOG.md](CHANGELOG.md).

## Maintainer notes

### Update version

`mvn org.eclipse.tycho:tycho-versions-plugin:set-version -DnewVersion=1.1.0-SNAPSHOT`

### Exclude gh-pages from pull

`git config --add remote.origin.fetch '^refs/heads/gh-pages`

### Publish your own docs with blume

`memory.md` stays git-versioned but is kept out of the published site via `content.exclude`, and the
doc-method's `idPrefix` is registered as a custom frontmatter key. Example `blume.config.ts`:

```ts
import { defineConfig } from "blume";
import { z } from "zod";

export default defineConfig({
  title: "My Docs",
  content: {
    root: "../docs",
    exclude: ["memory.md"],
  },
  frontmatter: {
    extend: {
      idPrefix: z.string().optional(),
    },
  },
});
```

Title, navigation tabs, and Mermaid/component setup are project-specific — add them in your own
`blume.config.ts` (and `components.ts`); the two lines above are the only doc-method conventions.

### Icons in use

🪄 📦 🔧 ✅ ❌ 🧩 🛠 🎯 ⚡ 🗜 🐞 📜
🔍 search · 🧑‍💻 developer · 📄 source file · ⚙️ configuration · 📝 text file · 🛠 LLM tools · 🧩 skill · 🗜 compact · 🐞 bug

### Reading

- [Eclipse PDE image browser](https://help.eclipse.org/latest/index.jsp?topic=%2Forg.eclipse.pde.doc.user%2Fguide%2Ftools%2Fviews%2Fimage_browser_view.htm)
- [Eclipse Platform ISV reference](https://help.eclipse.org/latest/index.jsp?topic=/org.eclipse.platform.doc.isv/reference/api/overview-summary.html)
- [Eclipse Wiki e4 Tutorials](https://wiki.eclipse.org/Eclipse4/Tutorials)
- [Vogella Eclipse RCP Tutorial](https://www.vogella.com/tutorials/EclipseRCP/article.html)
- [Vogella e4 services](https://www.vogella.com/tutorials/Eclipse4Services/article.html) · [e4 CSS](https://www.vogella.com/tutorials/Eclipse4CSS/article.html) · [e4 event system](https://www.vogella.com/tutorials/Eclipse4EventSystem/article.html)
- [text symbols for button labels](https://utilitytools.net/text/symbols-copy-paste)

Sample MCP servers worth trying: [duckduckgo-mcp-server](https://github.com/nickclyde/duckduckgo-mcp-server),
[arc-1](https://marianfoo.github.io/arc-1/), [sap-ai-mcp-servers](https://github.com/marianfoo/sap-ai-mcp-servers).

## Dependencies

- [LangChain4j](https://github.com/langchain4j/langchain4j) - Java LLM framework
- [markdown-it](https://github.com/markdown-it/markdown-it) - Markdown parsing
- [Highlight.js](https://highlightjs.org) - Syntax highlighting
- [Diff2Html](https://diff2html.xyz) - Diff visualization
- [flexmark](https://github.com/vsch/flexmark-java)
