# Chat Tabs Architektur

> **Status:** 🚧 | **Fachdoc:** [chat-tabs.md](chat-tabs.md) | **ADRs:**
> [0086](../../../docs/adr/0086-ui-schreibt-ueber-die-ablage-nie-ueber-ein-agenten-werkzeug.md) (UI
> greift den Store, nie das Werkzeug) ·
> [0087](../../../docs/adr/0087-agent-memory-store-gehoert-zum-fenster.md) (der Memory-Store gehört dem
> Fenster) · Geplant: ADR "OSGi-Registry als Stopgap vor dem Core-`LaneRegistry`"

## Verantwortung & Abgrenzung

- **Zweck:** several independent conversations in one E4 part, with the workspace context shared.
- **In scope:** the tab lifecycle (create, rename, activate, close), lane numbering and labels,
  per-tab conversation state, one busy state per tab, the registry that answers "which tab is
  active".
- **Out of scope:** what a conversation does internally (core agents, tools, history format), the
  lane *rules* ([lanes.md](../../../org.sterl.llmpeon.core/docs/lanes.md)), a shared MCP connection set
  (R-SC-2 = core R-LANE-4, parked), a durable lane registry in core (R-LANE-2, not built).
- **Ownership of the one important process — "which conversation is the active one":** the
  `ChatTabs` registry. Nothing else may answer that question, in particular no static field and no
  "last built service" memory. The view host owns the registry instance and publishes it as an OSGi
  service so components without an injection point can ask it.
- **Ownership of the guidelines — "who may write agent memory":** also the view host, as a single
  object handed to every tab. A tab must not build its own `WorkspaceMemoryTool`: it keeps the whole
  list in RAM and writes the whole list back, so a second instance resurrects what another tab forgot
  ([ADR-0087](../../../docs/adr/0087-agent-memory-store-gehoert-zum-fenster.md), R-AMD-3).
- **Ownership of the window-scoped objects — "who holds what every tab has to share":** the view host,
  one object per window, handed down to every tab; a tab never builds its own copy. Decided for the
  guidelines (above, ADR-0087) and on 2026-12-29/30 for the codegraph connection
  ([shared-connections.md](shared-connections.md) R-SC-1): the host owns the one
  `CodegraphConnectionService` of the window, each tab's registries **attach** to it and detach again
  when that tab closes, and a tab's status line shows the window's state. **WEIL** the connection
  belongs to the project, the project belongs to the window, and a static or per-tab holder is exactly
  what R-CG-4 and R-TABS-6 forbid. Both shared objects arrive at the tab through one seam, so the next
  one (the MCP set, R-SC-2) does not add another constructor argument.
- **Ownership of the server-failure report — "how often does one broken server reach the user":** the
  window, through the same carrier. Every tab keeps its own `McpConnectionService` (R-SC-2 parked), so
  N tabs produce N failure callbacks; what the user must read is one message per server per window
  (R-TABS-12). The reporter therefore lives and dies with the window — never a static collector, which
  would outlive the view and mix two windows into one message.
- **Ownership of the project binding — "which project does this tab work on":** undecided, and the
  smoke test proved the gap is not free. The `UserContext` is shared while the effects of binding a
  project are per tab: the project skill directory and that tab's status line. (The codegraph effect
  left this group on 2026-12-30 — it belongs to the window, R-SC-1.) Today those effects hang off the
  shared context's change flag, so only the first tab that observes a change binds anything and the rest
  keep an unbound service (symptoms: R-TABS-11). Two shapes, differing by more than a line: keep the
  shared context and make every per-tab effect unconditional — the repair of 2026-12-29 took this, it is
  the smaller one and it removes the symptom class — or give every tab its own context and let the host
  keep them in sync, which is what a tab bound to its own **project** (= a lane, the factory model)
  needs anyway. Decided before R-SC-2 is planned.

## Schnittstellen & Abhängigkeiten

| Richtung | Gegenüber | Wofür |
|---|---|---|
| genutzt von | E4 workbench (`AIChatView` as part) | `@PostConstruct`/`@PreDestroy`/`@Focus`, selection injection fanned out to all tabs |
| genutzt von | JFace preference pages | active tab's service through the OSGi registry (they have no injection point) |
| genutzt von | Agent-Memory toolbar command | opens the dialog on the window's single store ([agent-memory-dialog-architektur.md](../agent-memory-dialog-architektur.md)) |
| nutzt | core `AgentService`, history files | one service instance and one history directory per lane |
| nutzt | `LaneStore` (file logic) | smallest free number, lane scan, label read/write |
| nutzt | OSGi bundle context | registering the registry; requires `Bundle-ActivationPolicy: lazy` |

Input: SWT events on the tab bar, Eclipse selection events. Output: one visible conversation per tab,
one lane directory per lane, one registry entry per live tab.

## Diagramme

Component view — who holds whom:

```mermaid
graph TD
  Host["AIChatView (thin E4 host)<br/>lifecycle, focus, selection fan-out, toolbar"]
  Reg["ChatTabs (registry)<br/>owns: which tab is active"]
  Pane["ChatTabbedPane<br/>owns: tab lifecycle, numbering, restore"]
  Lanes["LaneStore<br/>pure file logic: numbers, labels"]
  Tab["ChatTab ×N<br/>lane number, item, state dir"]
  Panel["ChatSessionPanel ×N<br/>the chat UI, EclipseAiMonitor"]
  Svc["PeonAiService ×N<br/>agents, tools, history"]
  Mem["WorkspaceMemoryTool<br/>owns: the guidelines — ONE per window"]
  Code["CodegraphConnectionService<br/>owns: the window's one connection — R-SC-1"]
  Ctx["UserContext<br/>shared — owner of the project binding undecided"]
  Claim["TurnClaim (per tab)<br/>one busy state"]
  Pages["JFace preference pages"]
  Cmd["Agent-Memory command + handler"]

  Host --> Reg
  Host --> Pane
  Host --> Mem
  Host --> Code
  Host --> Cmd
  Pane --> Lanes
  Pane --> Tab
  Pane --> Mem
  Tab --> Panel
  Panel --> Svc
  Panel --> Claim
  Svc --> Mem
  Svc --> Code
  Svc --> Ctx
  Pane --> Reg
  Pages --> Reg
  Svc -.-> Future["core LaneRegistry (R-LANE-1/2/4/5)<br/>will own numbering and activity later"]
```

Creating a tab, and a click that comes from outside the view:

```mermaid
sequenceDiagram
  participant U as User
  participant H as AIChatView
  participant M as WorkspaceMemoryTool (1 per window)
  participant C as CodegraphConnectionService (1 per window)
  participant P as ChatTabbedPane
  participant L as LaneStore
  participant Pn as ChatSessionPanel
  participant R as ChatTabs
  H->>M: created once in createPartControl
  H->>C: created once in createPartControl (R-SC-1)
  H->>P: ChatTabbedPane(parent, chatTabs, the window's shared objects — one seam, not one per object)
  U->>H: "+" in the view toolbar
  H->>P: create a tab (the context menu on the tab bar reaches the pane directly)
  P->>L: smallest free number
  L-->>P: n
  P->>Pn: new panel (state dir state/lanes/n, shared UserContext, the window's shared objects)
  Pn->>R: register(service)
  Pn->>C: attach this tab's registries — detached again when the tab closes
  P->>R: setActive(service)
  U->>H: Agent-Memory click (command -> handler -> host)
  H->>M: read / forget — the same object every tab uses (UC-AMD-3)
```

## Architectural decisions worth their cost

- **One service per tab, chosen over a deep core change.** Full isolation comes for free (history
  files, agents, jobs); the price is per-tab MCP connections and per-tab skill loading — R-TABS-8. The
  codegraph connection is not part of that price: it is window-scoped (R-SC-1), because the project it
  serves is one per window.
- **Shared where the workspace is one thing, isolated where the conversation is.** Shared:
  `UserContext`, the guidelines store, the codegraph connection. Isolated: history files, agents, busy
  state. The first cut shared neither guidelines nor connection and lost forgetments across tabs and
  built one `serve` process per tab; ADR-0087 and R-SC-1 are the two corrections.
- **The registry replaces a static handle.** A static "current service" is exactly the bug a tabbed
  view produces: a preference page serving a conversation the user is not looking at.
- **`TurnClaim` per tab, not a window-wide counter.** With several tabs a window-wide busy count
  protects nothing; the claim is held by the tab whose turn it is. The open point in the feature doc
  decides whether R-ST1 is restated or the counter returns.
- **Numbering lives in a pure file helper.** When core ships `LaneRegistry`, the container moves
  underneath `LaneStore` without touching the UI; that is the seam, and it is the reason no rule text
  lives in this module.

## Architecture-Check

- [x] No component cycles — host → pane → panel → service; the store hangs off the host.
- [x] One responsibility per component, covers R-TABS-1…12.
- [x] Exactly one path per responsibility **across tabs**: a project change reaches every tab's service
      — since the repair of 2026-12-29 the effect no longer waits for the shared context's change flag
      (R-TABS-11). Which object owns that fan-out stays open above.
- [ ] Encapsulation: lane numbering is file logic in `LaneStore`, but the *rules* belong to core —
      moving them is R-LANE-5, open.
- [x] No duplicated behaviour — the active-tab question is answered in one place, the guidelines are
      held in one object.
- [ ] Reusable: the pane assumes one `PeonAiService` per tab; the shared MCP set (R-SC-2, parked) will
      change that constructor seam — the window's shared objects already arrive through one seam.
- [ ] Shared tools carry shared state: `AbstractTool.monitor` is per instance, so with one memory
      tool over N tabs a "Stored: …" line can land in another tab's turn. Open point, O-MEM-1.
