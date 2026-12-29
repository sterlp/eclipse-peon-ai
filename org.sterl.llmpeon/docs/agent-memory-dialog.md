# Agent Memory Dialog

Technical home: `org.sterl.llmpeon` — `parts/widget/AgentMemoryDialog.java`, `parts/AIChatView.java` (toolbar), `parts/toolbar/AgentMemoryHandler.java`; data from `org.sterl.llmpeon.core` (`memory/guideline`). The UI term "Agent Memory" refers to the workspace-stored guidelines managed by `WorkspaceMemoryTool` (`parts/tools/memory`) — "workspace" names the storage scope, "agent memory" the user-facing view.

Status: 🚧 in design (gebaut und gemerged, PR #196, CI grün; ✅ nach Pauls Smoke-Test im laufenden
Workspace — dieselbe Regel wie bei den User-Smoke-Abnahmen der Ask-User-Regeln).

## Goal

Before this feature the stored guidelines could only be viewed through chat phrases ("Show me my workspace memory"). This feature adds a persistent, always-available read-only view so the user can inspect what the AI remembers about the workspace at any time — faster and token-free, the dialog reads the stored guidelines locally, no chat turn required. Managing (add/edit/remove) still happens through the chat — the dialog never writes.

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

## Tests

Die Plugin-Tests prüfen: Spaltenbild, feste Slot-Nummern unter Sortierung, Filter über alle drei Spalten, Sortier-Umschalt samt Richtungsmarker, Sash-Struktur und Gewichte, Leerzustand, Breiten-Füll-Invariante, anfänglicher Tabellenfokus und das Auswahlverhalten (beim Öffnen voreingestellt, folgt der Guideline unter Sortierung, weggefiltert leer). Ein weiterer Test pinnt, dass der Part-Descriptor kein Toolbar trägt — der Laufzeit-Pfad ist der einzige Mechanismus.