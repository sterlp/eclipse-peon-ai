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

## Autonomous mode is back

Jon and team are in the house. Single threaded for now - for best local performance.

[Produkt PO Jon](https://peon-ai-4e.sterl.org/setup/peon-po)

Use blume to publish your docs. `memory.md` stays git-versioned but is kept out of the published site
via `content.exclude`, and the doc-method's `idPrefix` is registered as a custom frontmatter key.
Example `blume.config.ts`:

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

## Features

- **Chat Interface** - Interactive AI chat with syntax-highlighted code blocks and markdown rendering
- **Voice Chat**: Talk to your AI peon and tell him what todo - no more typing
- **File Operations** - Read, write, search, and modify files directly from the chat
- **Context Awareness** - Understands your current workspace and selected files
- **Conversation Compaction** - Automatic and manual context compression to stay within budget; configurable threshold and per-agent compact model. [Learn more](https://peon-ai-4e.sterl.org/usage/compact)
- **Codegraph** - Auto-connects the [codegraph](https://github.com/colbymchenry/codegraph) knowledge graph when the active project is indexed — one `codegraph_explore` call instead of search loops
- **Local LLM Support** - Works with Ollama for privacy-focused local inference
- **Multi-Provider** - Supports Ollama, OpenAI (and compatible), Google Gemini, Mistral AI, Anthropic Claude, and GitHub Copilot

## Installation

### Eclipse version

Peon AI is built and tested against the Eclipse 2026-09 target platform.

Eclipse 2025-12 should work as well — every bundle range resolves there, and the only failure
measured on 2025-12 was a Java reference search aborting with an internal JDT error. That error is
an upstream bug ([eclipse-jdt/eclipse.jdt.core#5188](https://github.com/eclipse-jdt/eclipse.jdt.core/issues/5188)),
fixed 2026-07-22 and contained in the `jdt.core` shipped with Eclipse 2026-09; no Peon AI change can
work around it. Symptom, cause and remedy:
[Troubleshooting](https://peon-ai-4e.sterl.org/setup/troubleshooting#reference-search-fails-on-eclipse-older-than-2026-09).

### Eclipse marketplace

- [Peon AI on eclipse marketplace](https://marketplace.eclipse.org/content/peon-ai)

### Empfohlene Plugins

- https://marketplace.eclipse.org/content/previewer für MD und mermaid

### Update Site

1. Go to **Help > Install New Software**
2. Add the update site: [https://sterlp.github.io/eclipse-peon-ai/](https://sterlp.github.io/eclipse-peon-ai/)
3. Select "Eclipse Peon AI" and follow the installation wizard
4. Restart Eclipse
5. Open the view: **Window > Show View > Other...** > search "Peon AI"

![Install](./homepage/src/assets/install.png)

### Or find a free LLM

- https://models.dev/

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

## Usage

Example workflows:
- Select a file and ask "What does this code do?"
- Ask "Write unit tests for the selected class"
- Paste error messages and ask "What's causing this?"

## Tools

- [x] **Edit File** - Targeted find-and-replace edits without rewriting the whole file
- [x] **Read/Write/Create/Delete File** - Full file operations in workspace and on disk
- [x] **Search Files** - Find files by name across the workspace
- [x] **Grep** - Full-text content search across all open projects
- [x] **Build Project** - Trigger Eclipse builds and report errors/warnings
- [x] **Run Tests** - Run JUnit 5 tests of a Java project and report failures with stack traces (CI numbers come from Maven Surefire)
- [x] **Shell Command** - Read-only diagnostic shell (git, mvn, npm …) with tool-side output control (char cap, regex filter) instead of shell pipes
- [x] **Web Fetch** - Fetch URLs and convert to markdown for reading docs
- [x] **List Projects** - Discover open projects with their type (java, maven, gradle)
- [ ] **Git Tool** - Dedicated git operations (status, diff, commit, log) with structured output
- [x] **Code Navigation** - Find types (supports `*`, `?` wildcards and camelCase e.g. `NPE`), find references, find implementations via Eclipse JDT
- [ ] **Refactor** - Rename symbols, extract methods, and move classes using Eclipse refactoring
- [x] `v1.1.x` **Agent Mode** Preview of the agent mode
- [x] `v1.2.x` **MCP** Support MCP servers using langchain4j MCP integration
- [x] `v1.3.x` **Github Copilot** Support
- [x] `v1.4.x` **MCP stdio** support added using langchain4j
- [x] `v1.7.5` **Peon Memory** added workspace memory to the LLM with keywords "remember this", "always do", "never do"
- [x] `v2.0.0` **Custom Agents** https://peon-ai-4e.sterl.org/setup/custom-agents
- [x] `v2.14.0` **Codegraph** support https://github.com/colbymchenry/codegraph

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

## Exclude gh-pages from pull

`git config --add remote.origin.fetch '^refs/heads/gh-pages`

## Building from Source

```bash
mvn clean verify
```

For development, launch with: `-clean -clearPersistedState`

## Documentation

Detailed documentation is available at [peon-ai-4e.sterl.org](https://peon-ai-4e.sterl.org):

- [Installation Guide](https://peon-ai-4e.sterl.org/setup/installation)
- [Configuration](https://peon-ai-4e.sterl.org/setup/configuration)
- [AGENTS.md & Skills](https://peon-ai-4e.sterl.org/setup/agents-and-skills)
- [Building](https://peon-ai-4e.sterl.org/development/building)
- [Architecture](https://peon-ai-4e.sterl.org/development/architecture)


## Dependencies

- [LangChain4j](https://github.com/langchain4j/langchain4j) - Java LLM framework
- [markdown-it](https://github.com/markdown-it/markdown-it) - Markdown parsing
- [Highlight.js](https://highlightjs.org) - Syntax highlighting
- [Diff2Html](https://diff2html.xyz) - Diff visualization
- [flexmark](https://github.com/vsch/flexmark-java)

## Links

### MCP

- https://github.com/nickclyde/duckduckgo-mcp-server
- https://marianfoo.github.io/arc-1/
- https://github.com/marianfoo/sap-ai-mcp-servers

## Usefull commands

### Update version

`mvn org.eclipse.tycho:tycho-versions-plugin:set-version -DnewVersion=1.1.0-SNAPSHOT`

## Links
- https://utilitytools.net/text/symbols-copy-paste

🪄 📦 🔧
✅ ❌ 🧩 or 🛠 🎯 or ⚡ 🗜 🐞 📜
🔍 = Search
🧑‍💻 = Entwickler
📄 = Script / Source File
⚙️ = Konfiguration / Setup
📝 = Quelltext-Datei
🛠 = LLM Tools
🧩 = SKILL
🗜 = Compact
🐞 = Bug

## Eclipse RCP Resources

- https://help.eclipse.org/latest/index.jsp?topic=%2Forg.eclipse.pde.doc.user%2Fguide%2Ftools%2Fviews%2Fimage_browser_view.htm
- https://help.eclipse.org/latest/index.jsp?topic=/org.eclipse.platform.doc.isv/reference/api/overview-summary.html
- [Eclipse Wiki e4 Tutorials](https://wiki.eclipse.org/Eclipse4/Tutorials)

- [Vogella Eclipse RCP Tutorial](https://www.vogella.com/tutorials/EclipseRCP/article.html)

- https://www.vogella.com/tutorials/Eclipse4Services/article.html
- https://www.vogella.com/tutorials/Eclipse4CSS/article.html
- https://www.vogella.com/tutorials/Eclipse4EventSystem/article.html