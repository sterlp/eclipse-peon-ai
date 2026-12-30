---
idPrefix: TABS
---
# Chat Tabs — several conversations in one window

Technical home: `org.sterl.llmpeon` — `parts/AIChatView.java` (thin E4 host), `parts/tab/`
(`ChatTabbedPane`, `ChatSessionPanel`, `ChatTab`, `ChatTabs`, `LaneStore`, `TurnClaim`). The lane
*rules* are owned by core: [lanes.md](../../../org.sterl.llmpeon.core/docs/lanes.md).

Status: 🚧 in design/verification. Merged into `main` with PR #195 (issue #190) on 2026-12-29, and
the Agent-Memory seam was re-attached to the active tab the same day
([agent-memory-dialog.md](../agent-memory-dialog.md) R-AMD-3). Paul's smoke test of the running
workbench on 2026-12-29 did NOT accept it: eight findings, one of them a wrong
architecture consequence shared by two of them (R-TABS-11). The work list with seams and evidence is
`peon-plan/chat-tabs-smoke-defects.md`; the SOLL consequences of his findings are the rules below
marked 🚧.

## Goal

One chat view could hold exactly one conversation, so a second task meant either polluting the
current context or closing and losing it. The user runs several conversations side by side in one
Eclipse window — a debugging thread next to the feature work — while the workspace they point at
stays the one they have selected.

## Behavior

- **New tab** from the view toolbar next to the Agent Memory icon, or from the tab context menu;
  rename and close from the context menu. No separate row above the tab bar (R-TABS-10).
- **Tab title** is always the lane number `#n`, followed by the label once one is set
  (`#2 debug startup`); a rename changes only the label (R-TABS-9). The agent speaking in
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
[lanes.md](../../../org.sterl.llmpeon.core/docs/lanes.md) R-LANE-5; nothing is re-decided here. What this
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

### R-TABS-4 — Closing a tab frees it, closing the view keeps them 🚧

Closing a tab deletes its conversation and frees its number; closing the view keeps every
conversation. The widgets of a closed tab are released, not only its model entry — a closed tab must
not keep its whole widget tree (including the browser) alive.

The same release duty applies on view teardown, and that is where the smoke test failed: the
workbench disposes the tab folder and its items before the view is destroyed, so our own teardown
walks over widgets that are already gone. One of the two paths has to notice, and the error log has
to stay empty — a swallowed exception is not a fix, the ordering is the fix (UC-TABS-12).

Exception, and the user meets it: **lane 1 is the legacy history root**, its directory is never
deleted, so closing the first tab while others exist keeps conversation #1 intact and recreates that
tab at the next view creation. Surprising but intentional — deleting it would delete the history of
every workspace that had a single chat before tabs
([lanes.md](../../../org.sterl.llmpeon.core/docs/lanes.md) R-LANE-5).

#### UC-TABS-4: A closed tab releases its widgets

```gherkin
Given two open chat tabs
When the second tab is closed
Then the controls of that tab are disposed
  And the remaining tab is unaffected
```

#### UC-TABS-12: Closing the view with open tabs leaves the error log empty

```gherkin
Given two open chat tabs whose tab folder the workbench already disposed
When the view teardown releases the tab pane
Then no "Widget is disposed" error reaches the error log
  And the pane drops both tabs from its own list
```

### R-TABS-5 — One busy state per tab, never two ✅

A tab is either running a turn or running an action (clear, compact) — never both. This replaces the
window-wide counter of the single-view days; the reason and the commit rule stay in
[chat-job-lifecycle.md](../chat-job-lifecycle.md) (R-ST1), see the open point about the two models.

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

Cycle keys work while the chat view has focus; create works from the view toolbar and the context
menu, rename and close from the context menu; middle-click closes. No harness exists for key
bindings on a real `CTabFolder`, so
this rule is accepted only by Paul's smoke test.

### R-TABS-8 — Restoring does not rebuild the world more than once 🚧

Every restored lane builds its service when the view is created. The cost is known and accepted
(N lanes = N services, N MCP connection sets, N skill loads); the shared stack is
[shared-connections.md](shared-connections.md) and not built — see open points. The codegraph
connection is the decided exception: it belongs to the window and its directory, not to the lane
(R-SC-1), so restoring N lanes still opens exactly one of them.

### R-TABS-9 — The title carries the number, always 🚧

The title is `#<n>` followed by the stored label when one exists (`#2 debug startup`), and plain
`#<n>` when none does. A rename stores and replaces the label only — the number stays visible in
every state, including after a restart. Reason: the number is the lane's address (its history dir,
its messages) and the user's only handle to name a conversation; the smoke test lost `#1` from the
title after a rename, and nothing on screen identified that lane again. The stored value remains the
bare label — nothing is migrated, the composition is a display rule. Format accepted by Paul on
2026-12-29, with one condition: renaming stays clean (UC-TABS-13).

#### UC-TABS-9: A renamed tab keeps its number visible

```gherkin
Given lane 2 is open with the title "#2"
When the user renames it to "debug startup"
Then the title reads "#2 debug startup"
  And the stored label is "debug startup"
When the view is closed and reopened
Then the title still reads "#2 debug startup"
```

Lane 1 behaves the same, its label living in the state root: renaming it gives `#1 <label>`.

Renaming must be clean — the condition Paul attached to accepting the format: the dialog is prefilled
with the stored **label**, never with the composed title, and a leading `#<n>` matching this lane's
number is dropped before storing. Otherwise every rename stacks another number into the label.

#### UC-TABS-13: Renaming never stacks the number

```gherkin
Given lane 2 is open with the label "debug startup"
When the rename dialog opens
Then the field is prefilled with "debug startup"
When the user submits "#2 debug startup two"
Then the stored label is "debug startup two"
  And the title reads "#2 debug startup two"
```

### R-TABS-10 — One row above the chat, and the new-tab action sits with the view's other actions 🚧

The tab folder is the first row of the chat view's client area. Opening a new tab is an entry in the
view toolbar, **to the right of the Agent Memory icon** (Paul 2026-12-29: the memory button stays the
first item, "new" belongs at the end of the strip), with an icon instead of the text `+` —
`icons/add-new-tab.svg` plus its gray `icons/add-new-tab_dark.svg`, because a toolbar icon that only
carries `currentColor` renders as black on a dark theme. A separate tool
row above the tabs costs a line of the smallest area in the IDE and puts the action where nobody
looks for it. Opening a new tab puts the cursor in that tab's input field (Paul 2026-12-30), on the
toolbar entry as on the context-menu entry — both are the same action, and starting a conversation is
what the button is for. Placement and appearance are checked in Paul's smoke test, not by a harness.

### R-TABS-11 — Every tab binds the project, not only the first one to notice 🚧

The workspace context is shared (R-TABS-2) while the effects of a project change have different
scopes: the project skill directory and the skill count in a tab's status line are per tab, the
codegraph connection belongs to the window and its directory (R-SC-1). What no shape justifies is
skipping an effect for a later tab — an effect must never depend on whether the shared context
reported a change, because with N tabs only the first one ever does and every later tab silently keeps
an unbound service. The smoke test showed both symptoms: a second tab reporting codegraph inactive
while the first was connected, and a second tab showing `0 skills` although its skills were loaded. A
tab must not display a state that does not hold for it.

#### UC-TABS-11: Two tabs on one project both bind it

```gherkin
Given two chat services share one workspace context and one codegraph connection
When the project "demo" is bound in both services
Then both have the project skill directory set
  And the shared connection is told about the project change exactly once
  And the shared context reports "demo" as its one current project
```

Restated 2026-12-30 with the window scope of R-SC-1: the notification used to run once per service,
which is what built the extra connection. A test that only proves "each service was notified" no
longer proves this rule.

### R-TABS-12 — One server failure reads as one message, not one per tab 🚧

The user decides about a server, not about a tab: a failing MCP server produces one message per
window, however many tabs are open. Connection counts stay per tab for now — the shared stack is
[shared-connections.md](shared-connections.md) R-SC-2 and not built — so this rule sits on top of a
duplication we knowingly accept. The code has to say so: the class or method that dedupes names the
shared stack as the real fix, so nobody mistakes the dedupe for the design (Paul 2026-12-29: stabilize
first, build the small thing, show that it is a workaround).

Counted is the **server**, not the message: inside one window a server that has already spoken stays
quiet, even when it fails again for a different reason, and a text that names no server is delivered
unchanged — a gate that cannot tell which server a problem belongs to must not decide about it.
**WEIL** the reason string is the least stable part of such a message (port, transport, transient
detail), so a gate keyed on it would let the same server speak once per tab again — the flood this rule
exists to stop. Decided by Jon 2026-12-30 after the implementation, listed for Paul.

#### UC-TABS-14: Two tabs, one failure, one message

```gherkin
Given two chat tabs of one window both report the MCP server "github" as failing
When the failures arrive
Then the user reads one message about "github"
  And the message names the server and the reason
  And a second failing server "jira" of the same window gets its own message
```

## Open

- ❓ **Ctrl+T / Ctrl+W stay dark.** The workbench key bindings win before the view sees them; E4
  command contributions would be needed. Bind them properly, or leave the mouse paths and say so in
  the user docs (owner: Paul, 2026-12-29).
- 🔒 **Connections and the codegraph process per tab — decided 2026-12-29 (Paul): stabilize first.**
  What we fix now is the reporting (R-TABS-12) and the codegraph scope (R-SC-1: no extra connection per
  tab, state shown window-wide). The shared stack itself is the parked feature
  [shared-connections.md](shared-connections.md); revisit when the tab count grows or when the RAM of a
  multi-tab session becomes a topic.
- ❓ **`VoiceInputService` per tab** — two tabs can hold a microphone recording at once. Decide:
  window-wide service with the active tab as receiver, or record only in the focused tab.
- ❓ **TurnClaim versus R-ST1** — `chat-job-lifecycle.md` R-ST1 names an `AtomicInteger inFlight` and
  the "last finisher commits" rule; the tabs model refuses the second claim instead of counting it.
  Either restate R-ST1 as the claim model, or bring the counter back. One of the two, not both.
- 🔒 **An empty tab is not a lane yet — decided 2026-12-30 (Paul).** A tab that never got a message has
  no lane directory, so it is gone after a restart, and a label typed into its rename has nowhere to
  live (`LaneStore.writeLabel` opens the stream without creating the directory). Paul: "wenn man ein
  Tab anlegt, nichts drin tut und dieser dann nach einem Neustart weg ist, wäre es richtig". So the
  behaviour stands and the lost label is its consequence, not a separate defect: an untouched tab is
  discarded, not restored, and we do not create empty lane directories.
- ❓ **Does a tab own its project? — R-TABS-2 says no, Paul's smoke says yes (2026-12-30).** Paul's
  second smoke: selecting a project in one tab and switching shows the project of the other tab, and a
  project pinned in one tab cannot be left in another. Both are not implementation slips — they are
  R-TABS-2 (✅ "Project, selection and open editor belong to the window") executed as written: one
  `UserContext` per window holds one `currentProject` and one `projectPinned`
  (`UserContext.java:23-24`), so the second tab reads the first tab's value and its pin flag.
  IST: one project per window; every tab displays and works on it; the pin is shared, so a pinned
  window cannot be re-bound from another tab.
  SOLL (offen, Pauls Entscheidung): either keep the window as the project owner and say so to the
  user — one window, one project, tabs are conversations not workspaces — or give every tab its own
  project and let the window own only what stays shared (selection follows the focused editor, memory
  store, connections). The second reading changes R-TABS-2 (✅ → restated), and with it the premise of
  R-SC-1: a window holding three projects then holds three codegraph connections, one per directory —
  core R-CG-4 ("one `serve --mcp` per workDir") keeps holding either way, the attach/detach mechanism
  is what makes the per-project case cheap rather than expensive.
  WEIL the answer decides four things at once (status line, pin scope, connection ownership, MCP set),
  designing it twice would be expensive. owner: Paul.

## Tests

`LaneStoreTest` (numbering, scan, labels), `ChatTabsTest` (registry semantics), `TurnClaimTest`
(exclusion both ways, release, re-claim), `ChatTabbedPaneTest` (programmatic creation activates,
restore selects the legacy lane, close disposes), `PeonAiServiceTest` (per-tab history isolation with
a shared context).

Still unwritten, because their rules are 🚧: UC-TABS-9 (title composition, `ChatTabbedPaneTest`),
UC-TABS-11 (both services on one shared context bind the project, `PeonAiServiceTest`), UC-TABS-12
(view teardown, nothing in the error log, `ChatTabbedPaneTest`).

Honest gaps: `TurnClaimTest` proves the claim primitive, not that every callsite in the panel claims
before clearing or compacting — those four callsites are read by review, not by a test. Keys and the
visible tab bar are not among them either (R-TABS-7). Two Eclipse **windows** (not tabs) still build
one AI service each with their own MCP set and their own history root; that is unchanged from before
tabs and not covered here.
