# Issue #190 — Multiple chats in one Eclipse window: our answer

> **Status:** draft answer to the prototype (2026-12-24, updated 2026-12-25), not yet sent. Externally:
> github.com/sterlp/eclipse-peon-ai/issues/190.

Thanks for the prototype — the idea is good and we want it. Before a PR we'd like to align on the
shape, because we already run the same problem in production: the **AI Factory** (web version) runs
one Jon + team per project in parallel. We call that unit a **lane**. Below: what we learned there,
where we'd change your design, and what we plan to move into `llmpeon-core` so the plugin gets it
for free.

## 1. What the AI Factory does (measured, not planned)

| Concern | Factory today | Your prototype |
|---|---|---|
| Unit of parallel work | **lane** = one project: own checkout, own Jon + team, own chat, own history dir | tab = one conversation, all tabs on the **same** project |
| One turn at a time | per lane: one turn **or** one action (clear/compact), never both (`TurnClaim`) | per tab (own `AgentService`) |
| Input while busy | per-lane queue, every user's input lands in the one Jon of that lane | per tab |
| MCP | **one** shared connection set, synced live into every lane | duplicated per tab |
| Restart | lane state (branch, tokens, interrupted turn) persisted and resumed | not restored (MVP) |
| Lanes talking to each other | messages only, never shared files (`list` / `sendMessage` tool) | — |
| Concurrent lanes | unbounded (virtual threads), no global cap — RAM is dominated by tool processes, not agents | — |

All of this lives in the factory today, **not** in core — every consumer (plugin `PeonAiService`,
factory `ProjectRuntime`) wires agent service + context + history + queue itself. That is the gap.

## 2. Our view on your design

1. **Tabs as conversations — yes. But: same project + parallel Devs = conflicting writes.** Two Jons
   on one checkout edit the same files and run `mvn` on the same `target/`. That is the real issue
   behind "test serialization", and a semaphore on tests only hides one symptom. Our rule in the
   factory is *one Jon per checkout*. For the plugin: parallel tabs are fine — no lock and no warning;
   two tabs on one project are the user's call, they know what they started.
   Pinning a tab to a project is the natural next step (= a lane) — please keep the constructor seam
   (per-tab `UserContext`) open for it.
2. **RAM: share the tool/MCP layer, no cap, no idle-close.** Agent memory is small; what multiplies
   is MCP processes (and `codegraph serve` per tab for the same project). The factory keeps one
   connection set and pushes the live tools into every lane. Do the same: one MCP/codegraph service
   per workbench, tabs only reference it.
3. **Native parts instead of an inner `CTabFolder` — to be verified.** An E4 `PartDescriptor` can
   allow multiple instances (`allowMultiple`, created via `EPartService.createPart`). Each chat would
   then be a real workbench part: drag to another stack, detach, Ctrl+W / Ctrl+F6 / close / rename
   come from the workbench — which would also solve your Ctrl+T/Ctrl+W key problem. Your
   `ChatSessionPanel` extraction is valuable either way; it becomes the part's content. Could you
   measure whether multi-instance parts work in 2025-12 (our minimum platform) before choosing?
4. **Static state must go first — this is a project rule, not a preference.** Static is only allowed for
   stateless functions that get everything as parameters (core ground rule GR-4). `PeonAiService.current`
   (static), `ActiveAgentPreference.instance()`, the shared history dir and any static helper that touches
   files/clock/preferences block a second instance and cannot be mocked or tested with an in-memory file
   system. Instead of `markActive()` on a static: one `ChatTabs`/lane registry **instance** that knows the
   active tab, injected where the preference pages need it.
5. **History keyed by a lane number instead of a UUID.** Each tab gets the smallest free number (1, 2, 3 …),
   shown as `#1`; renaming changes only the label. History lives in `state/lanes/<number>` (lane 1 keeps the
   legacy dir). Closing a tab deletes its dir; on restart every existing `state/lanes/<number>` is reopened
   with its history — restoration almost for free. The number is also the address for lane messages.

6. **Turn/action serialization in the view is ad hoc today (measured 2026-12-24) — please clean it up
   while extracting `ChatSessionPanel`.** One view tracks "busy" in three places: `AIChatView.inFlightTurns`
   (an `AtomicInteger`, last finisher unlocks), `ActionsBarWidget.working` (UI only) and
   `AbstractAgent.working` (core). `doCompactAgent` starts without checking a running turn (only the
   disabled button prevents it); `doCompressAgent` has its own double check. Per tab this should become
   one owner: "one turn **or** one action (clear/compact), never both". The factory has exactly that object
   (`TurnClaim`); we move it into core only once a second product actually uses it.
7. **Token stats are per tab.** Today the header's `TokenStats` belongs to `TokenHeaderWidget` inside the one
   `AIChatView` (core `token-usage.md` R3: one session = one chat view). With tabs, each tab is its own session:
   the header bar with its stats moves into `ChatSessionPanel`.
   **Open point for your PR:** a total across all tabs would be nice (the factory shows the sum of all lanes in
   its header), but the plugin has no obvious place for it. If you see a good spot, propose it in the PR —
   otherwise per tab only.

## 3. Short plan — what we would port into core

**Decided (2026-12-24):** we port only what the factory already has and uses — first the **lane messages**
(`lanesList`/`lanesSend`, items 5 below). Items 1–4 are the target picture for your tabs; they get built
when a product needs them, not ahead. Plugin issues we found (point 6) are for your PR.

Shape: the core owns
the behaviour, each product plugs in through small interfaces (open/closed — a new host is a new
implementation, never a new `if` in core).

```mermaid
flowchart LR
  subgraph core[llmpeon-core]
    Lane --> AgentService
    Lane --> TurnClaim
    Lane --> Inbox[Input queue]
    Lane -.-> HistoryStore
    Lane -.-> ToolSource
    LaneRegistry --> Lane
    McpPool -. implements .-> ToolSource
    McpPool -.-> McpServerSource
  end
  Tab[Plugin: chat tab / part] --> Lane
  Proj[Factory: ProjectRuntime] --> Lane
  PrefSrc[Plugin: MCP from preferences] -. implements .-> McpServerSource
  RepoSrc[Factory: MCP JSON in config repo] -. implements .-> McpServerSource
```

1. **`Lane` in core** — owns `AgentService` + context + turn claim (one turn **or** one action) + input
   queue. Ports: `HistoryStore` (where history lives), `ToolSource` (live shared tools), the existing
   `AiMonitor` for events. Plugin tab and factory `ProjectRuntime` become thin hosts. Source: factory
   `TurnClaim`, `ProjectTurnInbox` (pure Java, two small factory dependencies to cut).
2. **`LaneRegistry` instance** — knows all lanes and the active one; replaces every static `current`.
   The factory's `LaneDirectory` interface is already this contract.
3. **Shared MCP pool in core** — one connection set behind `ToolSource`; where the server list comes
   from is the port `McpServerSource` (plugin: preferences, factory: JSON files in the config repo).
4. **Lane state persistence** — branch/tokens/interrupted, restored on start (factory `LaneState`),
   behind a `LaneStateStore` port.
5. **Lane messages** — the factory's `list`/`send` tool moves into core: a Jon in one tab can message
   another tab; the message reaches the **active agent** of the target tab (queued while a turn runs,
   otherwise it starts one; the sender only gets `ok`). This makes tabs more than isolated chats.

Our spec for this lives in the core docs: `org.sterl.llmpeon.core/docs/lanes.md`. Item 5 (lane messages,
`lanesList`/`lanesSend`) is already in core and ships with the next release; the rest is specified, not built.

Your PR can land **before** 1–3: keep the constructor seam, share MCP (2.), drop the static. We then
move the container into core underneath without changing your UI.

## 4. PR

A **Draft PR** is welcome now, so we can review against the points above. Conventions: module doc,
homepage page, CHANGELOG entry, full reactor green.
