---
idPrefix: SC
---
# Shared Connections — one codegraph and one MCP set per window

Technical home: `org.sterl.llmpeon` — `parts/ai/PeonAiService.java` (wiring of both connection sets),
`parts/tab/` (the host that owns the window-scoped objects). The mechanism behind the MCP half is
owned by core: [lanes.md](../../../org.sterl.llmpeon.core/docs/lanes.md) R-LANE-4.

Status: ❌ specified, parked (Paul 2026-12-29). Only the cheap half is built now — a further tab
opens no extra codegraph connection, and what a tab shows is the window's state. The shared stack
itself stays unpicked-up until the tab feature is accepted or the cost of N processes becomes a topic.

## Goal

A window works on one project, so it needs each external connection exactly once. Today every tab
builds its own: N codegraph `serve` processes on the same directory, N MCP client sets, and the same
server failure reported once per tab. The user should not have to care how many tabs are open.

**WEIL** (Paul 2026-12-29): "eine Codegraph-Verbindung pro Fenster und Verzeichnis"; the shared MCP
set is "fast wichtiger als diese Codegraph-Story" — we bring the tab feature to run first and park
everything that can be parked without costing twice.

## Rules

### R-SC-1 — One codegraph connection per window and directory ❌

A window holds exactly one codegraph connection for the project directory it currently works on; a
further tab on that directory opens none, and the state a tab displays is the window's state.
**WEIL** several connections on one directory contend with each other during the handshake, and the
user reads one connection per tab while the window has one project.

Until the shared access is built, this is met the cheap way: a tab that is not the first in its window
opens no connection of its own and shows what the window reports. The code that does this names this
rule as interim, so nobody mistakes it for the design (Paul 2026-12-29: show that it is a workaround,
stabilize first).

#### UC-SC-1: Two tabs on one project open one connection

```gherkin
Given two chat tabs of one window are both bound to the project "demo"
When both services are built
Then the window holds one codegraph connection for that directory
  And both tabs report the same connection state
```

#### UC-SC-2: Rebinding the project does not leave a second connection behind

```gherkin
Given a window has its codegraph connection on the directory of "demo"
When the window is bound to the project "other"
Then the window holds one connection, for the directory of "other"
  And the connection on "demo" is closed
```

### R-SC-2 — The MCP connections of a window are shared ❌

One window holds one set of MCP connections and every tab sees its live tools. The rule, the port for
the server list and the reason are specified once in core
([lanes.md](../../../org.sterl.llmpeon.core/docs/lanes.md) R-LANE-4); nothing is re-decided here.

What is accepted in between is a knowingly wrong shape: connections stay per tab, and a failing server
is reported once per window instead of once per tab — that dedupe is
[chat-tabs.md](chat-tabs.md) R-TABS-12 and is labelled there as a workaround, not here.

## Open

- ❓ **Who owns the window-scoped objects** — the guideline store, the codegraph connection and (once
  built) the MCP set all want the same answer: one object per window, held by the view host. The
  project-binding half of that question is open in
  [chat-tabs-architektur.md](chat-tabs-architektur.md) and is answered before this is planned
  (owner: Jon).
- ❓ **Restart with a parked connection** — an MCP server that was disabled while no tab was open must
  still not be started by the first tab. Decided together with R-LANE-4.
