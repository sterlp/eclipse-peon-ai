---
idPrefix: SC
---
# Shared Connections — one codegraph and one MCP set per window

Technical home: `org.sterl.llmpeon` — `parts/ai/PeonAiService.java` (wiring of both connection sets),
`parts/tab/` (the host that owns the window-scoped objects). The mechanism behind the MCP half is
owned by core: [lanes.md](../../../org.sterl.llmpeon.core/docs/lanes.md) R-LANE-4.

Status: R-SC-1 ✅ done (repair cycle 2026-12-30), R-SC-2 ❌ parked until the tab feature is accepted or
the cost of N processes becomes a topic.

## Goal

A window works on one project, so it needs each external connection exactly once. The codegraph half
holds since the tab repair cycle: one connection per window and directory, tabs only tenant it. The MCP
half is parked — every tab still builds its own client set, and a failing server is folded to one
message per window ([chat-tabs.md](chat-tabs.md) R-TABS-12) instead of one per tab. The user should not
have to care how many tabs are open.

**WEIL** (Paul 2026-12-29): "eine Codegraph-Verbindung pro Fenster und Verzeichnis"; the shared MCP
set is "fast wichtiger als diese Codegraph-Story" — we bring the tab feature to run first and park
everything that can be parked without costing twice.

## Rules

### R-SC-1 — One codegraph connection per window and directory ✅

A window holds exactly one codegraph connection for the project directory it currently works on; a
further tab on that directory opens none, and the state a tab displays is the window's state.
**WEIL** several connections on one directory contend with each other during the handshake, and the
user reads one connection per tab while the window has one project.

This is not a new rule for us, it is an existing one carried to the window: core states "exactly one
live `serve --mcp` per workDir" as an invariant
([codegraph.md](../../../org.sterl.llmpeon.core/docs/codegraph.md) R-CG-4, ✅). N tabs of one project
are still one project, so the tabs of a window broke it by being built.

A closing tab gives up only its share — its agents stop seeing the group, the connection keeps running
for the remaining tabs. The window closes the connection when it is released; no `serve` process may
outlive the window, and that teardown is covered by [chat-tabs.md](chat-tabs.md) UC-TABS-12.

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

- 🔒 **Who owns the window-scoped objects — decided 2026-12-30 (Jon, no new argument against the
  ADR-0087 pattern):** the view host holds one object per window and hands it to every tab; a tab never
  builds its own. Written down in
  [chat-tabs-architektur.md](chat-tabs-architektur.md) ("Ownership of the window-scoped objects"); the
  *project binding* half stays open there and is answered before R-SC-2 is planned.
- ❓ **Restart with a parked connection** — an MCP server that was disabled while no tab was open must
  still not be started by the first tab. Decided together with R-LANE-4.
