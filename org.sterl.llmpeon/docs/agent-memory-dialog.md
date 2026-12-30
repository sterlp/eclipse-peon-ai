---
idPrefix: AMD
---
# Agent Memory Dialog

Technical home: `org.sterl.llmpeon` — `parts/widget/AgentMemoryDialog.java`, `parts/AIChatView.java` (toolbar), `parts/toolbar/AgentMemoryHandler.java`; data from `org.sterl.llmpeon.core` (`memory/guideline`). The UI term "Agent Memory" refers to the workspace-stored guidelines managed by `WorkspaceMemoryTool` (`parts/tools/memory`) — "workspace" names the storage scope, "agent memory" the user-facing view.

Status: ◐ partly done. The read-only view (PR #196), the forget button (R-AMD-1) and the clean
disposal (R-AMD-2) are built and shipped with `2.21.0`. R-AMD-3 — one shared store per window — is
🚧: it came out of the review of the merged tab view (PR #195) and is not built yet.

## Goal

Before this feature the stored guidelines could only be viewed through chat phrases ("Show me my workspace memory"). This feature adds a persistent, always-available view so the user can inspect what the AI remembers about the workspace at any time — faster and token-free, the dialog reads the stored guidelines locally, no chat turn required. Adding stays in the chat; the dialog offers exactly one write action, forget (R-AMD-1).

## Behavior

- **Entry point:** an "Agent Memory" button in the chat view's tab bar (view toolbar, right side; console-view style). It is built at runtime into the part's toolbar (`AIChatView.ensureChatToolbar`) — the plugin descriptor carries no toolbar, because persisted MParts from older versions never receive one via model merge; the runtime path is the single mechanism. The button appears immediately in existing workspaces (no view close/reopen, no workbench.xmi reset). If the command is missing from the application model, no button is rendered and the miss is logged — never a dead button.
- **Icon:** Lucide "brain" glyph (ISC license), light/dark variants picked once at creation; a theme switch updates the icon after the view is reopened.
- **Dialog:** opens with table focus (the filter field does not steal it, so its prompt stays visible). Table of all stored guidelines, three columns:
  - **Slot** — the guideline number, identical to the numbering the AI sees in its context (`MemoryFormat` `N. [date] text`); it is the stable reference for "Remove guideline #n". Right-aligned.
  - **Created At** — the guideline's creation date (`yyyy-MM-dd`); a guideline keeps its original date, there is no modification date.
  - **Text** — the guideline text, clipped by the column width (never truncated in data).
- **Filter field** above the table, full width, platform style (magnifier icon inside the field, grey "type filter text" prompt): case-insensitive substring match over slot, date and text; clearing shows all entries.
- **Selection** follows the guideline, not the row position: the first row is preselected on open; after sorting the same guideline stays selected; if filtered away, the detail pane clears and the guideline is reselected when it becomes visible again.
- **Sorting:** click a column header to sort ascending, click again to reverse; default is slot ascending, so the first click on `#` reverses it. Sorting reorders rows only — slot numbers stay bound to their guideline. The sorted column shows the platform sort-direction marker.
- **Detail pane** below a draggable horizontal divider (sash, table takes ~two thirds of the height): plain text of the selected guideline — no number, no date — wrapped and scrollable; the caret is hidden but text stays selectable and copyable.
- **Empty memory:** the dialog shows "no memory stored".
- **Fit:** columns always fit the visible client area including the vertical scrollbar (the text column is derived from the table's client area).
- **Focus on open** is accepted by user smoke (Paul 2026-12-29), not by a harness assertion: SWT focus is not observable in the PDE harness (ADR-0080), and on cocoa the queued focus request is not served while the suite keeps the event loop busy. Nothing here may be "proven" by asserting the OS focus control.

## Rules

### R-AMD-1 — Forget is the dialog's only write action ✅

A text button in the dialog's button bar forgets the selected guideline — one click, no
confirmation, no undo. The dialog is handed exactly two operations when it opens — read the list,
forget a 1-based slot — and owns no copy of the guidelines and no `@Tool` method, so the mutation
lives in one place while the dialog stays a view
([architecture](agent-memory-dialog-architektur.md)). It writes no chat line: a tool's monitor
belongs to the round that last set it, and a dialog has no round — emitting there would drop a
"Forgot: …" line into an unrelated or already finished turn. It is a text button labelled "Forget" in the dialog's button bar, left of OK, tooltip
"Forget this guideline"; it is disabled while nothing is selected. The flat trash glyph the chat uses
for clearing is deliberately not reused here: a dialog button bar is native and its buttons carry
labels, so a bare icon among bezeled buttons reads as a misaligned text field — one flat look across
chat and dialogs is `flat-action-buttons.md`, still in design.

#### UC-AMD-1: The user forgets the selected guideline

```gherkin
Given the dialog is open with the guidelines "alpha", "bravo" and "charlie"
  And the row "bravo" is selected
When the user presses the Forget button
Then the stored guidelines are "alpha" and "charlie"
  And the table shows two rows with the slots 1 and 2
  And the detail shows the text of the guideline that now sits at the deleted position
  And no line is written into the chat
```

The rule covers as well:

- No selection means a disabled button — nothing can be forgotten without the user pointing at it.
- Forgetting the last row of the list selects the new last row; forgetting the only guideline leaves
  the "no memory stored" state and a disabled button.
- An active filter and the current sort order survive the action; the list is re-read from the store,
  so slot numbers are never recomputed in the dialog's own copy.
- Slots are positional: every guideline after the forgotten one shifts up by one, and that is the
  numbering the agents see in their Memory block from the next turn.
- The dialog reads through the store it was given, never through a snapshot it keeps: two open
  dialogs or a chat-side change must not resurrect a forgotten guideline.
- Swapping the storage behind the dialog — O-MEM-1 moving the plugin onto the core memory store
  ([memory-tool.md](../org.sterl.llmpeon.core/docs/memory-tool.md)) — changes neither this rule nor
  the slot numbering; the dialog is not touched by it.
- A storage write that fails forgets nothing: the list keeps showing what it showed, the dialog stays
  open, and the failure is logged once — it never leaves the UI as an unhandled event-loop exception.

### R-AMD-2 — Closing the dialog logs no unhandled loop exception ✅

The detail pane hides its caret with a transparent 1×1 image. That image must never outlive the
caret's hold on it: on dispose the caret gives up its image first, and only then is the image
disposed. Detaching the caret from the field does not do it — the crash is the image the caret widget
still points at, and SWT detaches the caret itself. Reversing the order makes cocoa paint into a
freed image and the workbench reports "Unhandled event loop exception — `NSImage.size()` because
`this.image.handle` is null" (found in Paul's workspace log 2026-12-29, `Caret.drawCaret` from
`StyledText.handleDispose`).

#### UC-AMD-2: Disposing the detail area while the caret holds the image

```gherkin
Given the dialog content is open and shows one guideline
When the detail area is disposed
Then no "Unhandled event loop exception" is logged
  And the transparent caret image is disposed exactly once
```

### R-AMD-3 — One store per window, the button opens it 🚧

The chat view holds several chat tabs since
[chat-tabs.md](tabs/chat-tabs.md). Guidelines are workspace knowledge, not conversation knowledge, so the
window owns exactly one store: the view host creates it and hands it to every tab it opens. The
button belongs to the window too — one button, not one per tab — and opens that single store.

Consequences the user can feel, and must be able to trust:

- A guideline forgotten through the dialog is gone for every tab, and the slot numbers every tab
  injects shift the same way.
- A guideline one tab's agent stores is in every other tab's Memory block from its next turn.
- Two Eclipse **windows** are two stores in RAM over the same stored value; the last writer wins.
  That is the pre-tab behaviour and is not improved here — one window is the supported shape.

**WEIL** (found in review 2026-12-29, before this rule existed): with one tab per conversation, a
store per tab means a RAM copy per tab and a save of the whole list per tab — forgetting in one tab
left the other tabs showing the old list, and the next `memoryAdd` there wrote their stale copy back
and resurrected what was forgotten. The number of stored guidelines is capped at 200 and the list is
saved whole, so a stale copy does not merely miss an update, it overwrites.

#### UC-AMD-3: All tabs of a window share one store

```gherkin
Given a window with two chat tabs and the guidelines "alpha" and "bravo"
When the dialog forgets "bravo"
Then both tabs report the stored guidelines as "alpha"
  And no tab still holds a private copy that could write "bravo" back
```


## Open

- ❓ Editable detail plus a save button (Paul 2026-12-29, parked): the write path exists
  (`memoryReplace(index, text)` keeps both the slot and the creation date), but the detail pane is
  read-only and the goal above keeps adding guidelines in the chat. Decide with R-AMD-1 built, if
  the need is still there.

## Tests

The plugin tests cover: column layout, fixed slot numbers under sorting, the filter over all three
columns, sort toggle with its direction marker, sash structure and weights, empty state, the
width-fit invariant and the selection behaviour (preselected on open, follows the guideline under
sorting, cleared when filtered away). One further test pins that the part descriptor carries no
toolbar — the runtime path is the only mechanism. Focus on open is deliberately not among them, see
the Behavior note above. `AgentMemoryRoutingTest` covers the route from the button to the active
tab's store (UC-AMD-3), including the refused click; opening the modal dialog itself is not tested
anywhere, it is a blocking loop in the harness.
