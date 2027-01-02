# Changelog

All notable changes to Peon AI are documented here. Format loosely follows
[Keep a Changelog](https://keepachangelog.com/); versions follow the p2 update-site tags.

Releases before `2.12.4` are documented via [GitHub Releases](https://github.com/sterlp/eclipse-peon-ai/releases).

## [Unreleased]

### Fixed

- **One surface in a chat tab** — the header no longer sits on a grey frame: the area a tab fills takes
  the header's own surface in the light and the dark theme, so the token readout and the agent roster
  read as one strip. ([docs](org.sterl.llmpeon/docs/tabs/chat-tabs.md))
- **Chat input keeps its background in the light theme** — the light stylesheet styled a class name no
  widget carries, so only the dark theme ever applied our colour to the input field.
- **Clear and microphone icons in the dark theme** — both shipped a light variant only and painted
  black on a dark strip, which reads as a missing or greyed-out button.
- **A missing style or icon pair is named by a test** — a guard now fails when a control in the header
  lacks the header's style class or one of our icons has no dark sibling, instead of waiting for a
  smoke test in the other theme.
  ([docs](org.sterl.llmpeon/docs/icons.md))
- **`diskDeleteFile` stops at its blocker and says why** — a recursive delete no longer answers
  `Deleted:` while entries stand there: it stops at the first entry it cannot remove and names how many
  entries it deleted, how many it found, which path blocked it and the reason. Fixing that path and
  calling again is the intended way forward.
  ([docs](org.sterl.llmpeon.core/docs/shared-capabilities.md))
- **A closing chat tab reports its cleanup once** — a lane directory that resists deletion leaves a
  single warning in the error log naming what was deleted and which entry blocked the run, instead of one
  log entry per remaining file.
  ([docs](org.sterl.llmpeon/docs/tabs/chat-tabs.md))
- **A link is an entry of the tree it stands in** — deleting a symbolic link whose target is gone no
  longer answers `not found`; the link is removed and its target stays untouched. An agent that was told
  the link did not exist would have stopped looking for it.
  ([docs](org.sterl.llmpeon.core/docs/shared-capabilities.md))
- **The delete tool refuses its own base** — a request that resolves to the working folder itself, to one
  of its parents or to a filesystem root is refused before the first entry is removed, so nothing is ever
  half-deleted. Anything outside that base stays allowed on purpose.
  ([docs](org.sterl.llmpeon.core/docs/shared-capabilities.md))
- **A write says where it landed** — a relative request answers with the resolved path, a request that
  already used the exact path answers with one short word, and a tool that reports a change keeps that
  report. A write through another project's view of the same folder is named instead of left to guess.
  ([docs](org.sterl.llmpeon/docs/workspace-nesting.md))
- **A workspace path that is not there says so properly** — a missing entry now fails like every other
  refusal instead of returning a text the model can mistake for a result, and a project-relative miss
  names the project it searched in.
  ([docs](org.sterl.llmpeon/docs/eclipse-workspace-write-file-tool.md))

## [2.21.1] - 29.12.2026

### Added

- **Multi chat tabs (beta)** — every tab is its own conversation with its own model and its own
  history. The workspace context is still held per window, and the open limitations are listed in
  [README — Chat tabs are beta](README.md#chat-tabs-are-beta).
  ([docs](org.sterl.llmpeon/docs/tabs/chat-tabs.md))
- **New tab from the view toolbar** — the action sits next to the Agent Memory button, so the tab bar
  is the first row of the chat again; a new tab opens with the cursor in its input field, from the
  toolbar and from the tab context menu.
  ([docs](org.sterl.llmpeon/docs/tabs/chat-tabs.md))

### Fixed

- **A tab title keeps its number** — the title reads `#2 debug startup` instead of losing `#2` on a
  rename, and renaming starts from the stored label so numbers no longer stack up.
  ([docs](org.sterl.llmpeon/docs/tabs/chat-tabs.md))
- **One codegraph connection per window** — opening a fifth tab no longer starts a fifth
  `codegraph serve` on the same directory; the connection belongs to the window, a closing tab lets go
  of its share and nothing else loses its connection.
  ([docs](org.sterl.llmpeon/docs/tabs/shared-connections.md))
- **One message per failing MCP server** — however many tabs are open, a server that cannot connect is
  reported once per window, naming the server and the reason.
  ([docs](org.sterl.llmpeon/docs/tabs/chat-tabs.md))
- **Closing the chat view leaves the error log empty** — the workbench disposes the tab folder before
  our own teardown runs, which used to surface as `Widget is disposed`.
  ([docs](org.sterl.llmpeon/docs/tabs/chat-tabs.md))
- **Agent memory is shared by all chat tabs of a window** — forgetting a guideline now forgets it
  everywhere. Before this every tab kept its own copy of the list, so the next thing a tab stored
  wrote its stale copy back and brought the forgotten guideline to life again.
  ([docs](org.sterl.llmpeon/docs/agent-memory-dialog.md))


## [2.21.0] - 29.12.2026

### Added

- **Agent Memory in the chat** — a button in the tab bar shows every stored guideline: slot, creation
  date and text, a filter across all columns, sortable columns, the detail below — the same slot
  numbers as in the chat, without a chat turn and without tokens.
  ([docs](org.sterl.llmpeon/docs/agent-memory-dialog.md),
  [user docs](homepage/src/peon-memory.md))

- **Forgetting in the dialog** — the Forget button removes the selected guideline in one click, no
  confirmation and no undo; slots, filter and sorting close the gap.

### Fixed

- Closing the Agent Memory dialog no longer throws a null pointer.


## [2.20.7] - 28.12.2026

### Fixed

- **MCP connect and login errors now show up in the chat** (R-MCP6): exactly one problem line per
  failure naming the server and a sanitized reason — tokens, client secrets, header and environment
  values never reach chat, status or log text, and no raw stack trace is logged. One broken server no
  longer drags the others down; it stays inactive until restart or until the MCP preferences are saved.
  ([docs](org.sterl.llmpeon.core/docs/mcp.md))
- **An empty `Protocol Version` connects again** (R-MCP2): the empty value was handed to the library as
  an empty revision, so every request after the version probe disagreed with the `MCP-Protocol-Version`
  header and strict servers (docs-mcp-server, among others) answered `400 — the request headers and body
  disagree`. Empty now means unset against the library; a set value still passes through unchanged.
  ([docs](org.sterl.llmpeon.core/docs/mcp.md))
- **The MCP toggle keeps your intent** (R-MCP1): a failed connect or a declined login no longer switches
  MCP off. With no servers configured the stored intent is Off, the button is disabled and nothing
  connects; adding servers later starts Off until you enable MCP again.
- **Saving the MCP preferences is an explicit signal** (R-MCP6): it clears dismissed login prompts and
  inactive servers and retries them, while already connected unchanged servers stay connected. An
  ordinary config apply neither reconnects nor resets prompts.
- **Switching MCP off while servers are still connecting discards that run**: the second server is never
  created, the first one is closed, and nothing is reported as connected.


## [2.20.6] - 26.12.2026

### Fixed

- **Compact keeps every block that does not come back on its own** (R-TR-3, R-TR-9): only context blocks
  (`context: …` — AGENTS.md, memory, environment, codegraph, open file) are dropped before the compact; a queued
  message that arrived during the handover round, web/MCP results and other harness blocks stay and are summarised.
  Note: a chat history from an older version is summarised once in full on its first compact, and environment,
  memory and codegraph context may stand in it twice until then. ([docs](org.sterl.llmpeon.core/docs/tagged-results.md))
- **A short handover retries a transient API error** like every other model call of the turn, instead of ending
  the turn and losing the tool round. ([docs](org.sterl.llmpeon.core/docs/compact.md))
- **The compressor always sees your latest message in full** (R-CIB-7), also when it came from the queue — a course
  correction no longer gets lost in the summary. ([docs](org.sterl.llmpeon.core/docs/compact-input-budget.md))
- **The compressor input leaves room for the answer** (R-CIB-8): it is trimmed to the budget minus 6,000 tokens
  (half the budget below 12,000). ([docs](org.sterl.llmpeon.core/docs/compact-input-budget.md))

### Changed

- **Lane messages live in the core** (`lanesList` / `lanesSend`, R-LANE-3) — used by the AI Factory today, ready
  for multiple chats in the plugin. ([docs](org.sterl.llmpeon.core/docs/lanes.md))

## [2.20.5] - 23.12.2026

### Changed

- **The model hands over itself when the context fills up** (R-CC-22): the compact hint comes at 92 % instead of
  95 %; `compactSession` takes a `handover` (was `preserve`) that replaces the whole conversation without a compressor
  call. Afterwards the history is exactly one message — the `compactSession` call itself is gone; a missing or very
  short handover falls back to the compressor. ([docs](org.sterl.llmpeon.core/docs/compact.md))
- **Jon pushes back and has a discuss mode**: he disagrees openly with a reason and an alternative, changes his
  position only on a new argument, and on "discuss" / "let's talk" writes nothing and waits for your decision.

## [2.20.4] - 20.12.2026

### Changed

- **Plan plans the architecture as its own increment** before the feature increments.

## [2.20.3] - 19.12.2026

### Changed

- **The question widget answers the way the chat asks** (R-UI4, R-UI5): a flat icon column on the right — stop and
  send, the same heads as the chat input — answer rows fill their width, and the answer and its edit head sit at one
  height with no gap between them. ([docs](org.sterl.llmpeon/docs/user-question-tool-design.md))
- Stopping a question **ends the run** instead of handing a `[canceled]` result back to the model — stop means stop,
  as it does in the chat.

## [2.20.2] - 18.12.2026

### Added

- **MCP servers that ask for OAuth2 log in from Eclipse** (R-MCP6): a prompt opens the browser, the server connects
  right away without a restart, tokens stay in memory only, a **Login** button sits in the MCP preferences and one
  broken server no longer takes the others down. ([docs](org.sterl.llmpeon.core/docs/mcp.md))
- **An answer to `askUser` is one click away**: predefined answers are push buttons, the edit button beside them
  copies the full answer into the text field with the caret at its end. Long answers truncate with `…` and keep the
  text in their tooltip; the answer area is capped at 40 % of the view and scrolls.
  ([docs](org.sterl.llmpeon/docs/user-question-tool-design.md))
- **Web search can use your own SearXNG** (R-WEB-15): preference `SearXNG URL`, empty keeps DuckDuckGo, every answer
  names its engine, no silent fallback. ([docs](org.sterl.llmpeon.core/docs/web-tools.md),
  [setup guide](homepage/src/setup/mcp-configuration.md))
- **One limit for every tool result** (R-TG-1, R-TG-2 — new preference "Max tool result chars", `0` = derived from
  the compact budget, never below 25 000). Per-tool character caps are gone; line, hit and window limits stay.
  ([docs](org.sterl.llmpeon.core/docs/tool-guardrails.md))
- **Foreign MCP and web content is wrapped as untrusted** by one shared guardrail, so an agent reads it as data and
  not as an instruction (R-TG-3, R-MCP5, R-WEB-16).
  ([docs](org.sterl.llmpeon.core/docs/tool-guardrails-architektur.md))
- **Pictures above 3 MB reach the model** as JPEG (85 % quality, longest edge at most 4000 px, never upscaled); the
  file on disk stays untouched (R-RP-9). ([docs](org.sterl.llmpeon.core/docs/read-picture-tool.md))

### Fixed

- An MCP login no longer fails when the browser closes early — the received callback decides, not the
  "Login complete" page (R-MCP6).
- On a very small window the answer area collapses instead of pushing the text field and **Answer**/**Cancel** out of
  sight, and the edit button stays inside the answer area (R-UI2, R-UI3).
- `webSearch` and `webFetchAsMarkdown` send desktop browser headers — fixes DuckDuckGo answering HTTP 202 with a
  bot-check page — and `webSearch` no longer truncates snippets to 200 characters (R-WEB-10).
- `webFetchAsMarkdown` states URL, size, line window and content type in a header line, so the paging information
  survives a trimmed result.
- Claude models get prompt caching (`cache_control: ephemeral`) whenever the "Extra body" field is empty — lower
  input cost on long conversations.
- SWT UI tests run in the Maven and CI build instead of being skipped.

## [2.20.0] - 14.12.2026

### Added

- **Scroll Lock button in the chat header.** The chat no longer follows the answer to its end while you read
  upwards; the button turns auto-scroll on and off and keeps its state for the session.

## [2.19.2] - 13.12.2026

### Fixed

- The model dropdown in the chat action bar keeps showing the selected model. On macOS the list rebuild cleared the
  text, so the combo appeared empty after every model list update.
- The model and agent combos in the action bar are wide enough to show their names.

## [2.19.1] - 11.12.2026

### Changed

- Peon AI is now built against the Eclipse 2026-09 target platform, and 2026-09 is the supported Eclipse version. Older releases still install and run — the bundle ranges reach 2025-12 — but there a Java reference search can abort with an upstream JDT error ([eclipse-jdt/eclipse.jdt.core#5188](https://github.com/eclipse-jdt/eclipse.jdt.core/issues/5188)). The fix is in the `jdt.core` that ships with 2026-09, so no Peon AI release can work around it.
- Java reference searches now accept an optional limit (default 50, maximum 500), disclose total and clamped limits, and explicitly count references without source or line information (R-OD-10).
- Tool failures now return the cause chain and at most five root-cause stack frames, with an explicit truncation notice instead of the full stack (R-OD-9).
- File size returned to AI

### Fixed

- Eclipse grep's query parameter now explicitly describes text or regex matching, consistent with disk grep.

## [2.19.0] - 05.12.2026

> Covers everything since `2.17.3`: the tags `2.17.4`–`2.18.1` were cut without their own section, so
> their changes are listed here too.

### Added

- **One plan, one place, owned by the core.** The plan tools — `planRead`, `planSave`, `planUpdate`,
  `hasPlan`, `planImplemented`, `planPark` — are one harness-neutral tool in `llmpeon-core` now, so the
  Eclipse UI and any other harness hand work over the same file: the *active plan*
  `peon-plan/active-plan.md`, finished and parked plans in `peon-plan/archive/<stamp>-done.md` and
  `-parked.md`. No plan tool takes a path or a name any more, so a plan can no longer be filed where
  nothing finds it again. `planPark` belongs to Jon alone: an interrupted plan leaves no second active
  plan behind, and `hasPlan` names the active one plus every parked one, oldest first. The Eclipse
  `PlanTool`/`PlanReadTool` are gone. A `peon-plan/overview.md` from before this change is read by no
  tool — its content belongs in the active plan.
  (`llmpeon-core`, [org.sterl.llmpeon.core/docs/plan-tool.md](org.sterl.llmpeon.core/docs/plan-tool.md)
  R-PLN-1…5, [org.sterl.llmpeon/docs/plan-tool.md](org.sterl.llmpeon/docs/plan-tool.md))
- **Memory tool and guideline for the Core.** `MemoryTool`, `MemoryContextItem`, `MemoryStore` port, and
  `MemoryChange` operations — a shared memory model for agent guidelines, with capacity control,
  stale-target safety (revision-based), and round-scoped batching. The `ToolLoopRequest` now supports
  per-round completion hooks (`ToolRoundCompletion`, `ToolRoundKey`), called by `ToolService` once at
  the end of every tool round via finally (success, cancel, or error). No harness wiring yet — the
  adapter and factory integration follow in the next increment.
  (`llmpeon-core`, `org.sterl.llmpeon.memory.guideline`)
  (R-MEM-1…5, UC-MEM-1…4)

### Changed

- **A build or review order carries the plan itself.** `buildWithDev` and `reviewPlanAgent` hand over
  the active plan's *content* at the moment of the order instead of a path the team member then opens;
  the `planPath` parameter is gone. What was approved is what gets built — the file cannot change
  between the order and the read, and a team member's compaction cannot lose the thread.
  (`llmpeon-core`, [org.sterl.llmpeon.core/docs/plan-tool.md](org.sterl.llmpeon.core/docs/plan-tool.md)
  R-PLN-6)
- **A parked plan stays until it is picked up again.** Jon parks the active plan, his Plan agent reads
  the parked file with the harness's file reader and re-activates its content; the end-of-cycle cleanup
  deletes completed plans (`*-done*.md`) and evidence only, never a parked one — that deletion is Jon's
  after the resumption. (`llmpeon-core` prompts `po-delegation.md`, `planner.md`,
  [org.sterl.llmpeon.core/docs/plan-tool.md](org.sterl.llmpeon.core/docs/plan-tool.md) R-PLN-3)
- **The doc method says what counts as agreed.** Questions and lists are numbered, so an answer is a
  number and nothing gets lost in "the second one". A line of a rule or a BDD is *in sync* when it is
  the user's own wording or he confirmed it; anything the PO contributes himself — a condition, a
  value, an edge case, a look — goes straight back for a one-line "meant this way?". Pure form
  (formatting, wording, splitting) stays free. And an existing file is changed with an edit tool: never
  the shell, never a full rewrite — otherwise the change cannot be followed while it happens.
  (`llmpeon-core` prompt `doc-method.md`)
- **The delegation contract moved to the tools.** What `planWithPlanAgent`, `askDev`, `buildWithDev`
  and `reviewPlanAgent` are allowed to write, and what a review verdict means, now reads out of the
  tool descriptions themselves — the rule sits with the tool, so whoever is handed that tool holds
  it, not only the PO prompt. Jon's playbook keeps what is his alone: releasing a plan or a build,
  answering questions from the docs, and reading a plan before approving it. 20 lines fewer across
  his three prompt files, one place less to keep in step.
  (`llmpeon-core`, [org.sterl.llmpeon.core/docs/system-prompts.md](org.sterl.llmpeon.core/docs/system-prompts.md))
- **One way to call an agent.** `AiAgent.call(UserInput, …)` and `queueMessage(UserInput)` are the
  contract; the `String` variants delegate to them via `UserInput.of(…)`. The two defaults that threw
  `UnsupportedOperationException` are gone — an implementation can no longer compile and then fail at
  runtime, and nobody has to guess which of the two entry points is the real one. Anyone implementing
  `AiAgent` outside the core now implements the two `UserInput` methods. (`llmpeon-core`,
  [org.sterl.llmpeon.core/docs/agent-contract.md](org.sterl.llmpeon.core/docs/agent-contract.md) R-ACT-2)
- **Jon runs his own shell now.** Measuring is his own job: `git show --stat`, `git log`, a `grep -c`,
  one test count. A command that answers the question in one call needs no detour through the team —
  the detour would add an interpretation layer and cost the context his conversation with you lives
  in. Everything broad (many files, a build, a project-wide search) still goes to Dev, Review and the
  search agent. Jon holds the *shared* `ShellTool` instance, so the confirmation setting counts for
  him the same way as for everyone: `Not Required` and `Except in Jon / autonomous mode` let him run
  without asking, `Always Required` asks him too.
  (`llmpeon`, [org.sterl.llmpeon.core/docs/agent-tool-filter.md](org.sterl.llmpeon.core/docs/agent-tool-filter.md)
  R-TF-5, [homepage/src/setup/peon-po.md](homepage/src/setup/peon-po.md))
- **Jon writes his docs *and* his settings.** His write scope was a `docs/` folder plus `*.md`; now every
  `*.md`, `*.mdx` and `*.txt` is prose he owns, and so are the places settings live — `.peon/`,
  `.agents/` and the GitHub workflows (`.yml` / `.yaml`). A one-line change in a config file no longer
  needs a trip through the team. Build and bundle files stay off-limits (`build.properties`,
  `OSGI-INF/l10n/*.properties`, `releng/`): a silently rewritten build file is the expensive mistake, and
  Jon was never the one writing it. His system prompt names exactly this scope — same source as the list
  that enforces it, and a test goes red if the two ever part.
  (`llmpeon-core`, [org.sterl.llmpeon.core/docs/write-path-validator.md](org.sterl.llmpeon.core/docs/write-path-validator.md)
  R8)
- **Jon's delegation rule is now context arithmetic.** A single call he can answer himself is his
  own; anything that reads, searches, builds or rewrites across many files is delegated — the team
  carries its own context, and his stays free for the goal and the conversation.
  (`llmpeon-core`, [org.sterl.llmpeon.core/docs/po-agent-jon.md](org.sterl.llmpeon.core/docs/po-agent-jon.md))
- **Jon's prompt says each thing once.** The three doc types (feature doc, architecture doc, ADR) were
  described twice — once in his role prompt, once in the shared doc method — and had already started to
  drift apart. They now live in the doc method alone, which the second product's PO loads as well; his role
  prompt keeps what is his: who decides, who flips a status, which ID he draws next. The same pass merged a
  duplicated increment-sizing rule and a duplicated compaction ritual, and dropped the demand to mark tests
  with a rule ID — the linter checks use-case IDs only, so `// R-…` was weight without proof. The review
  criterion now asks for a test per **use case**; a rule without one is checked against whatever proof it
  itself demands (a test, a measurement, or the PO's own sign-off), which is what the doc method already
  allowed for prompts, wording and looks.
  (`llmpeon-core` prompts `po.md`, `doc-method.md`, `po-delegation.md`,
  [org.sterl.llmpeon.core/docs/system-prompts.md](org.sterl.llmpeon.core/docs/system-prompts.md),
  [org.sterl.llmpeon.core/docs/po-agent-jon.md](org.sterl.llmpeon.core/docs/po-agent-jon.md))
- **The shell may work, it may not smuggle.** `grep`, `sed`, `wc`, `tee` and `git` are ordinary shell
  work — no agent needs a special tool for every measurement. Reading and writing files stays with the
  file tools, and the shell is no way around their limits: what an agent may not write, it also may not
  redirect into place. A behavioural rule, not a filter — the hard version would be the command
  allowlist, still its own deferred feature. (`llmpeon-core`,
  [org.sterl.llmpeon.core/docs/shell-tool.md](org.sterl.llmpeon.core/docs/shell-tool.md) R6)

### Fixed

- **A file that is not a picture no longer poisons the conversation.** The read-picture tools check the
  content's signature — PNG, JPEG, GIF or WEBP — against its extension before attaching anything: an
  empty file, a text result or a wrong extension is refused with the path named, and no image enters the
  agent's memory. A one-byte `.png` used to fail *every* following request with a 400 until the next
  compaction; declining honestly is far cheaper than a poisoned memory. (`llmpeon-core`,
  [org.sterl.llmpeon.core/docs/read-picture-tool.md](org.sterl.llmpeon.core/docs/read-picture-tool.md)
  R-RP-8, UC-RP-9)
- **A rejected request is not retried.** HTTP 400, 401, 403, 404 or 422 — directly or as the cause
  inside the exception chain — now fails at once: no retry credit spent, no waiting message, because
  the same request will be rejected again. 408, 429, every 5xx, network errors and anything without a
  recognisable status keep retrying as before. `Could not process image` used to sit in the wait loop
  with a backoff that grew on a mistake no retry can fix. (`llmpeon-core`,
  [org.sterl.llmpeon.core/docs/agents-retry.md](org.sterl.llmpeon.core/docs/agents-retry.md) 1c)
- **The shell tells you how long it ran — on every exit.** A denied confirmation, an I/O error and an
  interrupted command now carry the `(duration, time)` suffix just like success and timeout did; on
  the interrupt the duration used to reach the log line only, not the answer the model reads. The
  suffix is appended at a single exit, so a new return path cannot silently drop it again. The
  measurement starts before the confirmation prompt, while `Command timed out after Ns` keeps
  counting from the start of the execution — waiting for a confirmation never inflates the stated
  timeout. (`llmpeon-core`,
  [org.sterl.llmpeon.core/docs/tool-time-disclosure.md](org.sterl.llmpeon.core/docs/tool-time-disclosure.md) R-TD-6)
- **A path without a root is the same path.** `docs/modell.yml` and `llmpeon-parent/docs/modell.yml`
  describe one file, but only the second matched Jon's write patterns — those are anchored at a root, so
  a rootless input reached none of them and an allowed file was refused. Settings under `.peon/`,
  `.agents/` and `.github/` were hit the same way. Traversal stays denied: putting a root in front
  resolves no `..`. (`llmpeon-core`,
  [org.sterl.llmpeon.core/docs/write-path-validator.md](org.sterl.llmpeon.core/docs/write-path-validator.md)
  R8, UC-WPV-4)


## [2.17.3] - 16.11.2026

### Changed

- **The project info is the one place that orients you over paths, entry files and the plan.** It
  names the Eclipse path (for the `eclipse*` tools), the disk path (for the `disk*` tools and the
  shell's working directory), the entry files that exist in the project (`pom.xml`, `package.json`,
  `AGENTS.md`, `docs/index.md`) and the plan path when there is a plan. The separate "Plan reference"
  context block and the "FILE ACCESS" line are gone — the agent reaches for the right tool family
  instead of guessing. (`org.sterl.llmpeon`,
  [org.sterl.llmpeon/docs/user-context.md](org.sterl.llmpeon/docs/user-context.md) R-SEL-6)
- **The write boundary follows the real location, not the path text.** A write under a dynamic root is
  allowed only when its resolved location (symlinks followed) lies inside a root — a cloned repo can no
  longer bring a link like `x -> ~/.ssh` that lets an agent write outside project and temp folder;
  links inside a root still work. (`llmpeon-core`,
  [org.sterl.llmpeon.core/docs/write-path-validator.md](org.sterl.llmpeon.core/docs/write-path-validator.md) R7)
- **Reading a file now shows 📄 instead of 📜** — 📜 is free for scripts and source files again.
  (`org.sterl.llmpeon`)
- **Better system prompts**: Compact keeps the user's standing behavioral instructions and stops
  copying content of files that are re-injected after the compact anyway; Plan needs a measurable
  proof with a named tool for every acceptance criterion; Review honors an explicitly narrowed order
  and names in one line what it did not check. (`llmpeon-core` prompts `compressor.md`, `planner.md`,
  `review-agent.md`)

### Added

- **"Did you mean" when a file is not found.** `eclipseReadFile` and `diskReadFile` append up to three
  matches for the last path segment, found with the search of their own family, say so when there are
  more matches, and never read a suggested file by themselves. (`llmpeon-core` / `org.sterl.llmpeon`,
  [org.sterl.llmpeon.core/docs/read-tools.md](org.sterl.llmpeon.core/docs/read-tools.md) R-RT-1)
- **Attachments travel with the message queue.** A file or picture sent while the agent is working is
  no longer lost — the follow-up turn, the turn start and an aborted turn all carry text and
  attachment. An input with an attachment never merges into the previous one, and an urgent (`!`)
  input never carries an attachment. (`llmpeon-core`,
  [org.sterl.llmpeon.core/docs/queued-user-messages.md](org.sterl.llmpeon.core/docs/queued-user-messages.md) Regel 13)
- **Every lint run shows start, resolved root and duration**, so a long run is visible in the status
  bar again instead of looking like a hang. (`llmpeon-core`,
  [org.sterl.llmpeon.core/docs/docs-linter.md](org.sterl.llmpeon.core/docs/docs-linter.md) R-DL-29)

### Fixed

- **A silent AI stream now ends by itself.** The provider deadline (default 3 minutes) applies during
  streaming too: if no answer, thinking or tool call arrives within it, the call breaks with
  `AI stream idle for 180 s (timeout)` and is retried like any other timeout, instead of holding the
  turn and the compact hostage until Stop and a restart. Stop still works within a second even when
  nothing arrives. (`llmpeon-core`,
  [org.sterl.llmpeon.core/docs/agent-error-memory.md](org.sterl.llmpeon.core/docs/agent-error-memory.md) R-AEM-4)
- **Queued messages survive an abort.** A queued input counts as delivered only once it is in the
  agent's working memory — aborting between take and write keeps it (with its attachments), while a
  failing history file alone no longer causes a second delivery. (`llmpeon-core`,
  [org.sterl.llmpeon.core/docs/queued-user-messages.md](org.sterl.llmpeon.core/docs/queued-user-messages.md) Regel 13)
- **Compact no longer wastes tokens on filler.** AI answers that say exactly "ok" and carry no tool
  call and no thinking are dropped from the compact input; the conversation itself keeps them, as the
  provider requires that role sequence. (`llmpeon-core`,
  [org.sterl.llmpeon.core/docs/compact.md](org.sterl.llmpeon.core/docs/compact.md) R-CC-21)
- **The docs linter no longer walks foreign trees.** Under every test root it skips `node_modules`,
  `target`, `bin`, `build`, `out`, `.git`, `.settings` and `.gradle`: a run on the repository root
  dropped from about three minutes to a fraction of a second. (`llmpeon-core`,
  [org.sterl.llmpeon.core/docs/docs-linter.md](org.sterl.llmpeon.core/docs/docs-linter.md) R-DL-28)

## [2.17.2] - 16.11.2026

### Added

- **The model selector in the chat follows the active agent.** The action bar shows the model that
  agent really uses; a typed model is saved for that agent only and only when it truly differs from
  the shown one. The list is cached per connection (provider, URL, key), so switching agents never
  refetches it — the refresh button re-lists on demand and keeps the old list if that fails.
  (`org.sterl.llmpeon`, [org.sterl.llmpeon/docs/model-loading.md](org.sterl.llmpeon/docs/model-loading.md)
  R-ML4/R-ML5, PR #179 fixing #177)

### Removed

- **The experimental web AI factory (`aifactory/`) is gone.** The Eclipse plugin is the only user
  interface again; no plugin code depended on it.

### Fixed

- Saving UI state (the remembered active agent) no longer logs a misleading "Set new config", and the
  model refresh button uses the shared refresh icon instead of a text glyph. (`org.sterl.llmpeon`)

## [2.17.1] - 12.11.2026

### Fixed

- **The chat model selector of 2.17.0 is reverted** — it showed one model for every agent, so a change
  landed at the wrong agent. The configuration pages were never affected; the selector came back in
  2.17.2, bound to the active agent (#179). (`org.sterl.llmpeon`)

## [2.17.0] - 10.11.2026

### Added

- **Model dropdown in the chat dialog.** Next to the agent combo: the model list of the current
  connection, fetched once and cached, with a refresh button; text you type stays in the field and is
  never switched automatically. Reverted in 2.17.1 and replaced by the per-agent selector in 2.17.2.
  (`org.sterl.llmpeon`, `ChatModelComboWidget`)

## [2.16.6] - 10.11.2026

### Changed

- **Feature docs follow one BDD shape.** The doc method now prescribes the scenario format — one
  `gherkin` block per use case, state under `Given` and only the action under `When`, one statement per
  `And` line, values in quotes, no markup inside the block — so rules and scenarios read and render the
  same everywhere. Prompt only, no plugin change. (`llmpeon-core` prompt `doc-method.md`)

## [2.16.5] - 10.11.2026

### Changed

- **Skills reload when one cannot be found.** `skillList` reloads from disk, and `skillRead` /
  `skillReadFile` retry once after a reload (within a ten-minute quiet period) instead of answering
  "no skill with that name" — a skill you just created works without a restart, and a failing reload is
  named in the output instead of silently returning an old list. (`llmpeon-core`,
  [org.sterl.llmpeon.core/docs/project-skills.md](org.sterl.llmpeon.core/docs/project-skills.md))
- **A canceled agent task reads as canceled, not failed** — the caller gets `Agent canceled by user`
  plus what the agent produced so far instead of a failure, and a canceled AI call is recognized as a
  cancellation of its own — the basis for the retry fix below. (`llmpeon-core`)

### Fixed

- **A canceled AI call is no longer retried.** The retry loop stops on a cancellation, which ends the
  recurring "AI call canceled while waiting to retry" that swallowed whole agent runs.
  (`llmpeon-core`, `ApiRetry`)
- **Inserting at the end of a file lands on the last content line.** An `insertLines` call without
  `afterLine`, or with a line number past the end, no longer inserts behind the file's trailing empty
  line. (`llmpeon-core`, `FileLines`)

### Notes

- Removed the unused second streaming bridge; Dev, Review, Compact and delegation prompts improved.
  Most of this cycle went into the experimental web factory, which was removed again in 2.17.2.

## [2.16.4] - 08.11.2026

### Changed

- **Plan mode works from an explicit protocol.** The planner now runs a stated sequence — intake,
  exploration before any design, an interview protocol that resolves open questions with you first,
  architecture and design lenses, a plan contract and a quality gate before the plan is handed over —
  and keeps the saved plan current while the work proceeds. Plans look the same from agent to agent and
  the questions come before the design, not after it. (`llmpeon-core` prompt `planner.md`)

### Notes

- Repository-internal: the development skills were consolidated (two new Eclipse skills for `IFile`
  paths and embedded jars, several retired); nothing that ships to users changed.

## [2.16.3] - 08.11.2026

### Changed

- improved system prompts
- allow self improvement in Agents / Jon mode

## [2.16.2] - 07.11.2026

### Changed

- fixed compact
- rescue tool calls v1
- better info for LLM concerning eclipse vs. disk tools

## [2.16.0] - 01.11.2026

### Changed

- **Queued messages while the AI works are delivered mid-turn.** Messages sent while an agent is
  working — and messages prefixed with `!` in particular — ride along with the next tool result as
  a visible `queued_user_message` block (including the time each message was queued), instead of
  being injected into the running context. The answer you type for a question (`askUser`) carries
  all queued messages along with it. If nothing consumes them in the current turn, they are asked
  as follow-up turns as before.
- **Built-in agents are named Jon, Plan, Dev, Review** (sub-loops `Search`/`Compact`) — display
  name = agent id everywhere (header, roster, history files, prompts); the Ork names are gone.
  Config keys (`llm.agent.*`, model slots) are unchanged ([ADR-0079](docs/adr/0079-display-names-without-ork-names.md))
- **Agent histories start fresh** — history files follow the display name (`Dev-history.jsonl`
  instead of `Peon-Dev-history.jsonl`); old `Peon-*-history.jsonl` files are not read, rename them
  manually to keep a conversation. `agent-order.txt` default is now `^Jon$`; an existing file with
  `^Peon-PO$` no longer matches — such a file falls back to the default order (**Jon** first, rest
  alphabetical), so the dropdown stays usable until the file is updated.
  Same clean break for the agent-specific standing orders: Jon now loads `AGENTS-JON.md` — an
  existing `AGENTS-PO.md` is no longer read, rename it.
- **Scaffold is now `Scaffold`** — the config-artifact agent (agents, skills, commands) drops its
  `Peon-` prefix like the other roles: dropdown, chat header and the sender stamp on its chat lines
  all use that name. Clean break, no alias — an `agent-order.txt` pattern on
  `^Peon-Scaffold$` or `Peon-.*` no longer matches.

### Added

- **Every AI chat line names its speaker.** The core stamps each line with the speaking agent's
  id (`origin`, ADR-0078): the Eclipse plugin header shows who is talking instead of a generic
  "Peon" (lines without an agent carry no header; groups merge only when role and sender match),
  and the web factory attributes final team answers by the stamped sender instead of the tool name.


### New Features

- **Your agent choice survives a restart.** The agent you picked in the chat dropdown is remembered for this Eclipse workspace and restored on start — after a restart or a workspace switch you continue with that agent instead of **Dev**. Only a real change of agent is remembered (a handoff counts, re-picking the active one does not), and an agent that has since been removed or renamed leaves the default in place, quietly. (`org.sterl.llmpeon`, [org.sterl.llmpeon/docs/active-agent-persistence.md](org.sterl.llmpeon/docs/active-agent-persistence.md))

### Fixed

- **The live status bar no longer vanishes on chat events.** Sending a message while the AI works
  (e.g. a `!`-message) or answering a question used to hide the "waiting for AI…" bar until the
  next response chunk arrived. Appended messages no longer hide it — the bar closes only when
  streaming ends or the turn finishes.

- **Jon files docs by topic, not by code.** Topic folders (`docs/<topic>/` with their own index.md) are opt-in — Jon proposes one when a domain owner reaches about three feature docs and asks first; each feature/architecture doc names its technical home (module, package) in its header. (`org.sterl.llmpeon.core` prompts `doc-method.md`, `po.md`)
- **Doc moves keep the links.** When Jon moves or renames a doc, all references — docs, code comments, tests — are updated in the same cycle. (`org.sterl.llmpeon.core` prompt `po.md`)

### Bug Fixes

- **An `agent-order.txt` that matches no agent no longer scrambles the dropdown.** Valid patterns that
  fit nobody — a renamed agent, a copied config — sent every agent to the alphabetical tail, so Jon lost
  first place; now such a file falls back to the default order (`^Jon$`, Jon first) with a warning in the
  log. A partial match behaves as before, and `.*` still gives a deliberately alphabetical list. (R5, `org.sterl.llmpeon.core`, [org.sterl.llmpeon.core/docs/agent-ordering.md](org.sterl.llmpeon.core/docs/agent-ordering.md))
- **A failed AI call now names the endpoint it tried.** Errors that said nothing — a blank message, or the JDK wrapper that only repeats its cause's class name — are reported as `AI call to <url> failed: <Exception> — <cause>`, so a dead model URL is tellable from an MCP one; cancelling a call and errors that already explain themselves stay untouched (R-AEM-3, `org.sterl.llmpeon.core`, [org.sterl.llmpeon.core/docs/agent-error-memory.md](org.sterl.llmpeon.core/docs/agent-error-memory.md), PR #168)

## [2.15.2]

### New Features

- **Jon files docs by topic, not by code.** Topic folders (`docs/<topic>/` with their own index.md) are opt-in — Jon proposes one when a domain owner reaches about three feature docs and asks first; each feature/architecture doc names its technical home (module, package) in its header. (`org.sterl.llmpeon.core` prompts `doc-method.md`, `po.md`)
- **Doc moves keep the links.** When Jon moves or renames a doc, all references — docs, code comments, tests — are updated in the same cycle. (`org.sterl.llmpeon.core` prompt `po.md`)

### Bug Fixes

- **A failed AI call now names the endpoint it tried.** Errors that said nothing — a blank message, or the JDK wrapper that only repeats its cause's class name — are reported as `AI call to <url> failed: <Exception> — <cause>`, so a dead model URL is tellable from an MCP one; cancelling a call and errors that already explain themselves stay untouched (R-AEM-3, `org.sterl.llmpeon.core`, [org.sterl.llmpeon.core/docs/agent-error-memory.md](org.sterl.llmpeon.core/docs/agent-error-memory.md), PR #168)


## [2.15.1]

### Added

- **Docs linter flags oversized docs.** Docs above 1000 lines are reported as a `ZU_LANG` hint
  (file + line count) — a hint, not a finding, so an outgrown doc gets split instead of growing
  silently.

### Changed

- **Search agent starts local, not Eclipse-first.** Tool priority is now "whatever this session
  offers for files and code" (workspace *or* disk), then MCP, then web — the search sub-agent
  behaves the same outside an Eclipse workspace.
- **Jon applies the docs method from its own prompt.** Doc structure, splitting and the
  one-product-vision rule live in a dedicated prompt module (`doc-method.md`); Jon asks before
  splitting a doc the linter reports as `ZU_LANG`.
- **The prompt's path scope comes from the write validator.** Where an agent is told it may write
  is derived from the validator actually in force, so the prompt can no longer promise a scope the
  validator denies.
- **Commits follow the build cycle — and only Jon's.** In a Jon build cycle the dev agent commits
  and pushes after every green increment (message = functional effect + rule/UC IDs, rework as its
  own commit). Merging stays your call (default squash); Peon-Dev used directly never commits,
  pushes or merges unless you ask.

### Fixed

- **Chat no longer clears when a team member starts working.** After a compact, the chat view is
  rebuilt only when the agent shown in the chat finished compacting — never when a delegated
  member (or the search agent) starts its own turn. The fresh question stays visible after a
  pre-turn compact.
- **"Started HH:MM" stays put.** The status bar shows the turn start of the agent that is working;
  a compact or cancel inside the turn no longer resets it. A delegated member shows its own start
  time, and the delegating agent gets its original time back afterwards.
- **A second context overflow in the same turn is compacted again.** A successful in-loop compact
  no longer blocks a later one in the same turn. A failed one ends the turn with the error instead
  of sending calls over budget, and compressor API errors are retried with the turn's normal retry
  logic.
- **A queued message no longer unlocks the running turn.** Input sent while an agent is busy used
  to clear its busy flag, letting a second turn run in parallel on the same conversation memory;
  the queued message now reliably waits its turn.
- **A dead endpoint now names itself.** An AI-call error whose message says nothing — blank, or a
  `CompletionException` envelope carrying nothing but its cause's class name (the JDK form over a
  message-less `ConnectException`) — is rethrown as `AI call to <url> failed: <class> — <cause>`,
  carrying the agent's effective endpoint: a model-API connect error is now tellable from an MCP
  one. Cancellations and errors that carry real information are left untouched. (R-AEM-3)

## [2.15.0] — 2026-10-25

### Added

- **`webSearch` tool (DuckDuckGo).** All agents can search the web: a numbered hit list
  (title, URL, snippet, max 10) with honest sizes (`showing N of M`), capped snippets and a
  disclosure when a snippet was truncated. Built on a thin dedicated DuckDuckGo client.
- **Search agent remembers its research.** The search sub-agent now carries a rolling
  `last-search-rolling` context block — the prompts and final answers of recent searches in the
  same chat view, trimmed to the last 10,000 characters with a disclosure when trimmed.
  Follow-up searches start informed instead of blind; failed or cancelled searches never
  corrupt the block.
- **Skill roots.** Skills load from three roots with precedence project > `~/.agents` > `~/.peon`.

### Changed

- **Compact is visible again.** Compressing a session streams into the chat and ends with one
  clear "… compacted" line (message/token counts); stopping the agent also cancels the running
  compression.
- **`webFetchAsMarkdown` converts pages by content type.** HTML (and `*+xml`) responses are
  converted to Markdown and labelled `(converted from HTML)`; anything else is delivered as raw
  text `(raw text)`. The label is stable across cache hits.
- **Rate-limited searches are reported honestly.** A DuckDuckGo rate limit / bot check is named
  with guidance (don't retry immediately, use `webFetchAsMarkdown` on known URLs instead) —
  no automatic retry that would extend the block.
- **Tool failures are named.** The problem line now carries tool name, time (HH:mm), exception
  class and the cause chain instead of an anonymous message.
- **Plan tool survives disk-written plans.** Plans saved outside the workspace are refreshed and
  seen (`planRead`/`hasPlan` no longer report a false "No plan exists"); archiving clears the
  plan reference, so a following agent handoff can no longer wipe the dev memory on a stale plan.

### Fixed

- **Nested projects (monorepos) resolve by disk location.** A file that is not reachable through
  the workspace tree is resolved via its disk location and disclosed as such (`resolved via …`)
  instead of a bare "not found"; open-project lookups match exactly, not by substring.

## [2.14.1] — 2026-10-21

### Changed

- **Nested projects (monorepos).** A file visible under several projects is now delivered
  exactly once, under the most specific (deepest) project — before, the scan order decided.
  An explicitly selected project scope stays authoritative. The project context now names
  the nesting — one line per direction.
- **Compaction uses the configured window again.** Dev, Plan and Review no longer compact at
  70 % of the budget — the percent shown and the threshold applied are the same number now
  (direct compact above it, hint above 95 % of it). The PO's 70 % early-compact for its team
  members still exists, but as a delegation rule: the slave is compacted right before a new
  task lands.
- **A turn without tool calls is checked again.** Before a new message is accepted, an over-budget
  context is compacted — before the message lands, so a fresh prompt is never compacted away.
  Compaction still happens only *after* a tool round inside the loop (a huge tool result is seen,
  then compacted).
- **Codegraph context is one line.** The injected block no longer carries the MCP server's own
  instruction text (~6,6k characters of generic tutorial prose) — only the disk→workspace path
  mapping stays. The MCP tool description already teaches the tool.

### Removed

- **The one-shot state migration.** Chat histories are no longer copied from `~/.peon/state` into
  the workspace state; old files are ignored (clean break, no migration). Only affects
  installations that skipped 2.x entirely.

### Fixed

- **`eclipseGrepFiles` on nested projects.** A doubly visible file was counted twice (hits
  doubled, file cap consumed twice) — the disk file now counts once.

## [2.14.0] — 2026-10-19

### Added

- **Codegraph built-in.** When the active project has a `.codegraph` index, Peon connects the
  local knowledge graph automatically — independent of the MCP toggle, isolated from your configured
  MCP servers. All agents get `codegraph_explore` (one call instead of a search loop). The header
  icon shows ON / OFF / ERROR, the name `codegraph` is reserved.
- **Tagged tool results.** Tool results and harness information are rendered as clearly marked
  blocks (`//-- Start/End …`), so the sender is visible in the text. The compact uses the same tags
  as its only classification key — pure context blocks are dropped with a disclosure
  (`context blocks dropped: K`) instead of eating the budget.
- **`!` override for queued messages.** A message starting with `!` skips the input queue and goes
  directly into the agent's memory while it is working (a `/command` in the rest is still resolved).
  When the agent is idle, the text is sent exactly as typed.
- **MCP tool results report their size**, like the built-in tools: `MCP <name> done. (N chars)`.
- The web-fetch snapshot cache holds 16 pages (paging through large documents stays cheap).

### Changed

- **Compact decides after every tool round.** Above the agent budget it compacts directly (one
  attempt per turn), in the 95 % band it hints — instead of waiting for an explicit compact event.
- **Forward-looking context counter.** After a tool round the counter is the last provider input
  **plus** an estimate of the messages appended since that request, shown with `~`. One counter for
  header, hint and compact gate — so the compact decision sees the tool results that will be in the
  next request instead of running a request that is too large.
- **One trim component for shell and grep.** Shell output is capped by characters (`maxChars`,
  default 10 000, no hidden hard cap) instead of a line count, and grep lines are capped at 500
  chars — every cut is disclosed (`truncated: N chars total`, `showing N of M`).
- **Codegraph: the index gates the start.** The `.codegraph` index is searched upwards to the Git
  root (monorepos work). The binary is only a hint — if it is not found by path, plain `codegraph`
  from your `PATH` is used (Windows: `cmd /c`). A start that fails is reported as an error with the
  reason instead of staying silently off.
- Token figures no longer use thousands separators (`154321`, not `154.321`).

### Fixed

- **Honest shell timeouts.** A timeout kills the whole process tree (children were reparented and
  survived, holding the pipe open), names the time until the timeout actually fired instead of the
  inflated cleanup time, and keeps the partial output — including a final line without a newline.
- Codegraph did not start at all when the binary was not found by the probe, even though the index
  existed.
- Windows: off-by-one line break in the compact's thinking cap.
- `eclipseGrepFiles` on a single file no longer discloses an extension filter that was not applied.
- Only one SLF4J provider on the classpath.

## [2.13.1] — 2026-10-17

- Prompt fixes (Issue #159): PO delegation, developer, plan-write loop.

## [2.13.0] — 2026-10-16

### Added

- **Per-agent tool allowlists.** Every agent (built-in and custom) can be restricted to a set of
  tools — via the preference UI for built-in agents (`llm.agent.<id>.tools`, Basic page for Dev)
  and via a `tools:` frontmatter key for custom `AGENT.md` agents. Supports `!` negation
  (allow-then-deny; a deny-only list is rejected in the UI), suffix wildcards (`package*` matches
  `packageSearch`), and a preview button showing the effective tool set per agent.
- **Dedicated REVIEW slot.** The review agent gets its own model slot instead of sharing the
  Plan slot.
- **Tool output symbols.** Tool progress lines now start with a role symbol — 🔍 search/grep,
  📜 read, 🗜 compact — so a chat log can be scanned at a glance.
- **Smarter path resolution.** The Eclipse file tools resolve paths against the selected project
  first, then the workspace root, then all open projects (with a `src/` fallback) — fewer
  "file not found" misses for guessed paths.

### Fixed

- `diskGrepFiles` on a single file target: honest error message and correct extension handling.
- Header status widget no longer breaks when no theme is active (falls back to "light").


## [2.12.4] — 2026-09-30

### Added

- **Per-agent think support.** Each agent (built-in slots and custom agents) has its own Think
  setting — a dropdown instead of a checkbox. An empty value sends *nothing* (unset), explicit
  off-tokens (`off`, `none`, `false`, `no`) turn thinking off. Custom agents configure it via
  `think` in the `AGENT.md` frontmatter (legacy `think_supported` still reads, but only `think`
  is written).
- **Verbatim think values.** OpenAI-family providers and LM Studio now send the selected think
  value exactly as chosen (`none` → `reasoning_effort: "none"`, `xhigh` verbatim, LM Studio
  `"true"` → `"true"`). Previously `none` never reached the request and the model kept thinking.
  Only toggle-style providers (Ollama) still translate to booleans — including `ja`/`nein`.
- **Model inheritance.** Agents with an empty model slot (Plan, Compact, Search, custom agents)
  inherit the Base model instead of failing with `baseUrl cannot be null`; a wrong Base URL now
  falls back to the provider default with an honest error message (#125 regression).
- **"Default for all agents" on the Basic page.** The Basic preference page is now the single
  owner of the default model config — full slot including extra-body JSON and temperature. The
  Advanced page shows per-agent overrides only and no longer writes Base keys (fixes lost edits
  when both pages were visited in one session). Extra body and Think follow the provider live;
  a hidden field keeps its value instead of being deleted.
- **Model config widget.** Provider, URL, API key, Think and model combo with Ping and Reload
  on the Basic page. Ping/Reload always read the live widget values (never stale store state);
  the Think field's available values switch live when the provider changes.
- **Think default inheritance.** An agent's empty Think setting inherits the Base think value;
  an explicit `off` wins.

### Fixed

- GitHub Copilot reasoning content transport parity with other providers.
- Connection config caches no longer serve stale values after provider changes on the Basic page.