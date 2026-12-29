---
idPrefix: TABS
---
# Chat Tabs — several conversations in one window

Technical home: `org.sterl.llmpeon` — `parts/AIChatView.java` (thin E4 host), `parts/tab/`
(`ChatTabbedPane`, `ChatSessionPanel`, `ChatTab`, `ChatTabs`, `LaneStore`, `TurnClaim`). The lane
*rules* are owned by core: [lanes.md](../../org.sterl.llmpeon.core/docs/lanes.md).

Status: 🚧 in design/verification. Merged into `main` with PR #195 (issue #190) on 2026-12-29, and
the Agent-Memory seam was re-attached to the active tab the same day
([agent-memory-dialog.md](agent-memory-dialog.md) R-AMD-3). ✅ needs CI plus Paul's smoke test of the
running workbench — the fork verified its own UI in its own workspace, which is not our evidence.

## Goal

One chat view could hold exactly one conversation, so a second task meant either polluting the
current context or closing and losing it. The user runs several conversations side by side in one
Eclipse window — a debugging thread next to the feature work — while the workspace they point at
stays the one they have selected.

## Behavior

- **Tab bar with "+"** above the conversation; a tab is created, renamed, closed and cycled from the
  tab bar or its context menu.
- **Tab title** shows the lane number `#n`; a rename changes only the label. The agent speaking in
  that tab never overwrites the title.
- **Closing a tab** asks when its agent is still working and then cancels that turn.
- **Reopening the view** (or restarting Eclipse) restores every open conversation with its history.
- **Cycle keys** Ctrl+Tab / Ctrl+Shift+Tab / Ctrl+PageDown / Ctrl+PageUp while the chat view has
  focus. Ctrl+T and Ctrl+W are deliberately not bound (open point below).

## Rules

### R-TABS-1 — A tab is its own conversation ✅

Every tab owns its own AI service: its own agents, its own history files, its own running turn, its
own busy state. A message typed in one tab never continues another tab's history.

#### UC-TABS-1: Two tabs keep separate histories

```gherkin
Given two chat services with a shared workspace context and separate history directories
When each of them stores a message
Then the first history holds only the first message
  And the second history holds only the second message
  And the shared workspace context is one object, not a copy
```

### R-TABS-2 — The workspace context is shared, not copied ✅

Project, selection and open editor belong to the window, so every tab sees the same `UserContext`;
the host fans selection events out to all tabs because each tab wires the project into its own tools
(`interaction-design.md` for what a tab's input area shows).

### R-TABS-3 — The number is the address, the label is free ✅ (plugin side)

Numbering, the reserved lane 1 and the persistence location are specified once, in
[lanes.md](../../org.sterl.llmpeon.core/docs/lanes.md) R-LANE-5; nothing is re-decided here. What this
feature adds is where the number is visible (the tab title), that a rename touches only the label,
and that the smallest free number is taken at creation. Status of the core rule itself is decided
there, not here.

#### UC-TABS-2: The first lane takes number 2

```gherkin
Given no lane exists yet
When the next lane number is requested
Then it is 2
  And 1 stays reserved for the legacy history root
```

#### UC-TABS-7: A closed lane frees its number

```gherkin
Given the lanes 2 and 4 exist and 3 was closed
When the next lane number is requested
Then it is 3
```

#### UC-TABS-3: A label round-trips without touching the number

```gherkin
Given lane 5 has the label "debug startup"
When the lanes are read back
Then lane 5 still carries "debug startup"
  And a blank label means the default title, not a stored empty string
```

### R-TABS-4 — Closing a tab frees it, closing the view keeps them ✅

Closing a tab deletes its conversation and frees its number; closing the view keeps every
conversation. The widgets of a closed tab are released, not only its model entry — a closed tab must
not keep its whole widget tree (including the browser) alive.

Exception, and the user meets it: **lane 1 is the legacy history root**, its directory is never
deleted, so closing the first tab while others exist keeps conversation #1 intact and recreates that
tab at the next view creation. Surprising but intentional — deleting it would delete the history of
every workspace that had a single chat before tabs
([lanes.md](../../org.sterl.llmpeon.core/docs/lanes.md) R-LANE-5).

#### UC-TABS-4: A closed tab releases its widgets

```gherkin
Given two open chat tabs
When the second tab is closed
Then the controls of that tab are disposed
  And the remaining tab is unaffected
```

### R-TABS-5 — One busy state per tab, never two ✅

A tab is either running a turn or running an action (clear, compact) — never both. This replaces the
window-wide counter of the single-view days; the reason and the commit rule stay in
[chat-job-lifecycle.md](chat-job-lifecycle.md) (R-ST1), see the open point about the two models.

#### UC-TABS-5: A running turn refuses the action

```gherkin
Given a tab holds a turn
When an action claims the same tab
Then the action is refused
```

#### UC-TABS-8: A running action refuses the turn, and both re-claim after release

```gherkin
Given a tab holds an action
When a turn claims the same tab
Then the turn is refused
  And after the action is released a turn can be claimed again
```

### R-TABS-6 — The registry says which tab is active, no static handle ✅

One per-window registry owns the question "which conversation is the active one"; anything outside
the view (the JFace preference pages, the Agent-Memory button) resolves through it
(ADR-0086: the UI reaches for the store, never for a tool). A static "last constructed service"
handle must not come back — with several tabs it silently serves a different conversation.
`Bundle-ActivationPolicy: lazy` in the manifest is a hard requirement of that lookup, not
decoration: without it the bundle context is null on first class load and the pages lose the service
without an error.

#### UC-TABS-6: The registry follows activation and falls back sensibly

```gherkin
Given two services are registered and the second was activated
Then the active service is the second
When the active service is unregistered
Then the fallback is a remaining one, not null
  And with nothing registered the registry reports no active service
```

### R-TABS-7 — Keys and mouse reach every tab action 🚧

Cycle keys work while the chat view has focus; create/rename/close work from the context menu and
the "+" button; middle-click closes. No harness exists for key bindings on a real `CTabFolder`, so
this rule is accepted only by Paul's smoke test.

### R-TABS-8 — Restoring does not rebuild the world more than once 🚧

Every restored lane builds its service when the view is created. The cost is known and accepted
(N lanes = N services, N MCP connection sets, N skill loads); a shared connection pool is
[lanes.md](../../org.sterl.llmpeon.core/docs/lanes.md) R-LANE-4 and not built — see open points.

## Open

- ❓ **Ctrl+T / Ctrl+W stay dark.** The workbench key bindings win before the view sees them; E4
  command contributions would be needed. Bind them properly, or leave the mouse paths and say so in
  the user docs (owner: Paul, 2026-12-29).
- ❓ **One MCP connection set per tab** breaks R-LANE-4 ("all lanes share the MCP connections").
  Accept per-tab connections as the plugin-side state, or schedule the shared pool before the tab
  count grows (owner: Paul).
- ❓ **`VoiceInputService` per tab** — two tabs can hold a microphone recording at once. Decide:
  window-wide service with the active tab as receiver, or record only in the focused tab.
- ❓ **TurnClaim versus R-ST1** — `chat-job-lifecycle.md` R-ST1 names an `AtomicInteger inFlight` and
  the "last finisher commits" rule; the tabs model refuses the second claim instead of counting it.
  Either restate R-ST1 as the claim model, or bring the counter back. One of the two, not both.

## Tests

`LaneStoreTest` (numbering, scan, labels), `ChatTabsTest` (registry semantics), `TurnClaimTest`
(exclusion both ways, release, re-claim), `ChatTabbedPaneTest` (programmatic creation activates,
restore selects the legacy lane, close disposes), `PeonAiServiceTest` (per-tab history isolation with
a shared context).

Honest gaps: `TurnClaimTest` proves the claim primitive, not that every callsite in the panel claims
before clearing or compacting — those four callsites are read by review, not by a test. Keys and the
visible tab bar are not among them either (R-TABS-7). Two Eclipse **windows** (not tabs) still build
one AI service each with their own MCP set and their own history root; that is unchanged from before
tabs and not covered here.
