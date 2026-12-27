# Chat tabs — multiple chat sessions (issue #190) — _sh

> Addition (`_sh` prefix): this document describes an ADD-ON feature built on top of the
> untouched Peon AI codebase. All existing docs remain authoritative; nothing here changes them.
> Lane numbering/restoration follow the core spec `lanes.md` R-LANE-5 (#193 branch) —
> **plugin-side stopgap**: the core `LaneRegistry` (R-LANE-1/2/4/5) does not exist yet; when it
> lands, the container moves underneath without changing this UI.

## What it does

The AI Peon chat view supports **multiple tabs in one Eclipse window**. Every tab is an
independent conversation — its own history, its own agents state, its own running turn — while
the workspace context (project, selection, open file) stays **shared** across all tabs.

Use cases (from the issue): parallel tasks, trying approaches without polluting context,
separating debug from feature work.

## User-facing behaviour

| Action | How |
|---|---|
| New tab | «+» button above the tabs, or right-click → *New chat tab* — gets the **smallest free lane number** |
| Tab title | **`#<lane number>`** by default (R-LANE-5: the number is the lane's address, never the label); the title is the **persisted label**, set at creation/restore/rename only — the agent name never overwrites it |
| Rename a tab | right-click → *Rename…* — changes the **label only** (persisted in the lane dir), never the number |
| Close a tab | middle-click on the tab, or right-click → *Close tab* (confirmation when the agent is still working — the running turn is cancelled). **Deletes the lane dir**; the number becomes free again and is reused by the next «+» |
| Cycle tabs | Ctrl+Tab / Ctrl+Shift+Tab / Ctrl+PageDown / Ctrl+PageUp (while the chat view has focus) |
| The last tab | cannot be closed — the view always keeps one conversation |
| Lane #1 (legacy) | the first tab keeps the workspace-metadata state root as its history dir — **never deleted** (so number 1 stays reserved); closable when other tabs exist; **always recreated** at view creation |

**Persistence (R-LANE-5):** lane *n* history lives in `state/lanes/<n>` (lane 1 = the legacy
state root). **Closing the view KEEPS every lane dir — the next view creation reopens all
existing lanes with their history** (Eclipse restart *and* plain view close/reopen). Closing a
single tab deletes its dir (conversation discarded).

**Not yet wired (known):** Ctrl+T (new tab) and Ctrl+W (close tab) do nothing — the workbench
key-binding service intercepts them; they need E4 command contributions (measured: native
multi-instance parts would NOT solve it either — Ctrl+W/Ctrl+F4 are editor commands). Mouse
paths cover both.

## Architecture

```
AIChatView (thin E4 host: lifecycle + selection fan-out + ChatTabs OSGi registration)
└── ChatTabbedPane (CTabFolder, "+", context menu, keys, tab lifecycle, lane numbering)
    ├── LaneStore (pure file logic: numbering, lane scan, labels — GR-4 stateless statics)
    └── ChatTab × N (laneNumber, CTabItem, stateDir)
        └── ChatSessionPanel (the whole chat UI + EclipseAiMonitor impl)
            └── PeonAiService (per tab — agents, tools, MCP, config)
```

Design decisions:

- **One `PeonAiService` per tab.** Full isolation for free: memories, history files, agents,
  jobs, MCP connections, question widget. No core change was needed — `AgentService` keeps a
  single active agent and one history file per agent name, so sharing one service across tabs
  would have required a deep core refactor and raced on `<agent>-history.jsonl`.
- **One shared `UserContext`** (shared, not copied): selection/project events update it once;
  the view fans every selection event out to ALL panels because each tab's service wires the
  project into its OWN tools (`PeonAiService.setProject`).
- **Lane numbering (R-LANE-5):** smallest free number at open time; the number is the address
  for future lane messages and the key of `state/lanes/<n>`. Number 1 is permanently reserved
  (the legacy dir can never be deleted). Labels persist in `lane.properties` inside the lane dir.
- **`ChatTabs` registry** (issue #190, Jon's point 4 / GR-4): one instance owned by the view host,
  published as an **OSGi service** — `Bundle-ActivationPolicy: lazy` in the MANIFEST is required for
  `getBundleContext()` to be non-null on first class load. The JFace preference pages (no injection
  point) resolve the active tab's service through `ChatTabs.activeServiceOrNull(...)`; the static
  `PeonAiService.current`/`markActive()` handle is gone.
- **`TurnClaim` — one busy state per tab** (issue #190, Jon's point 6): an exclusive per-tab
  claim — one turn OR one action (clear/compact), never both. `doCompactAgent`/`onClear` claim
  via `tryClaimAction()` (before: UI-only protection — a compact could run over a turn); the
  R-ST1 commit (monitor reset + unlock + R-CT-3 follow-up) IS the `release()`. The
  `inFlightTurns` counter is gone; core `AbstractAgent.working` is only read (`isWorking()`),
  never modified.
- **Preference listeners are per panel** — every tab applies config/MCP changes independently.

## Files

| File | Change |
|---|---|
| `org.sterl.llmpeon/src/org/sterl/llmpeon/parts/tab/ChatSessionPanel.java` | NEW — the chat UI extracted from `AIChatView` (behaviour-identical move) + `cancelWork` on dispose |
| `org.sterl.llmpeon/src/org/sterl/llmpeon/parts/tab/ChatTabbedPane.java` | NEW — the tab pane: lane numbering, restore-on-open, labels, close-deletes/view-keeps semantics |
| `org.sterl.llmpeon/src/org/sterl/llmpeon/parts/tab/ChatTab.java` | NEW — one tab (lane number, item, panel, stateDir) |
| `org.sterl.llmpeon/src/org/sterl/llmpeon/parts/tab/LaneStore.java` | NEW — pure file logic (R-LANE-5): smallest-free-number, lane scan, label read/write; GR-4 stateless statics |
| `org.sterl.llmpeon/src/org/sterl/llmpeon/parts/tab/ChatTabs.java` | NEW — per-workbench registry (active tab's service), replaces the static `PeonAiService.current` handle (GR-4); OSGi lookup for the preference pages |
| `org.sterl.llmpeon/src/org/sterl/llmpeon/parts/tab/TurnClaim.java` | NEW — exclusive per-tab busy claim: `tryClaimTurn`/`tryClaimAction`/`release` (idempotent)/`isBusy`/`kind`; replaces the `inFlightTurns` counter |
| `org.sterl.llmpeon/src/org/sterl/llmpeon/parts/AIChatView.java` | REWRITTEN — thin host: lifecycle, selection fan-out, owns the `ChatTabs` registry and publishes it as an OSGi service |
| `org.sterl.llmpeon/src/org/sterl/llmpeon/parts/ai/PeonAiService.java` | MODIFIED — constructor seam (`sharedUserContext`, `historyStateDir`, both nullable = legacy defaults); static handle dropped (GR-4) |
| `org.sterl.llmpeon/META-INF/MANIFEST.MF` | MODIFIED — `Bundle-ActivationPolicy: lazy` (required for the OSGi service lookup) |
| `org.sterl.llmpeon.test/.../PeonAiServiceTest.java` | MODIFIED — `test_tabScope_isolatesHistoryFiles_andSharesUserContext` |
| `org.sterl.llmpeon.test/.../ChatTabsTest.java` | NEW — registry semantics (7 tests) |
| `org.sterl.llmpeon.test/.../parts/tab/LaneStoreTest.java` | NEW — numbering/scan/labels (7 tests, mirrored package) |
| `org.sterl.llmpeon.test/.../parts/tab/TurnClaimTest.java` | NEW — claim exclusivity both ways, release/re-claim, idempotence (5 tests, mirrored package) |
| `llmpeon-core` | **UNTOUCHED** |

## Verification status

- Core Surefire 1898/1898 green; plugin suite **550 tests, 0 failures** (2 SWT skips headless)
  — includes ChatTabsTest (7), LaneStoreTest (7) and TurnClaimTest (5).
- Runtime workbench verified: multiple tabs with independent conversations, close/rename/new via
  context menu, Ctrl+Tab/PageUp/PageDown navigation, Prompt speed >35 t/s on the local Unsloth
  model, Preview buttons through the OSGi registry (after the MANIFEST activation fix).
- Lane numbering + restoration: headless-green, **runtime verified (2026-12-26, user checklist)**
  — together with TurnClaim: compact/clear during a turn refused (+ PROBLEM message), normal
  turn, normal compact, R-CT-3 follow-up, cancel → unlock.

## Known costs / limits (honest list)

- **MCP per tab**: every tab connects its own MCP/codegraph set (isolation by design; the shared
  MCP pool is the planned follow-up — R-LANE-4, waiting for the core port). N tabs = N connection
  sets; restoring N lanes at startup = N services built at once.
- **Skills/commands/agents are loaded per tab** (disk I/O at tab creation — lazy on «+», but all
  restored lanes are built at view creation).
- **`llm.activeAgent` is workspace-global**: every tab restores it and the last agent switch
  wins for the next start.
- **An interrupted turn is not resumed** — a lane closed (or the view closed) mid-turn keeps its
  history up to the last persisted message; the running turn is cancelled. (Factory-style
  `LaneState` resume is a core concern, R-LANE-1 — not built.)
- **Lane #1 is always recreated** at view creation — closing it while other lanes exist brings it
  back at the next view creation (legacy history intact). Surprising but spec-conform.
- Orphan `state/tabs/<uuid>` dirs from the prototype phase are ignored (never released upstream —
  no migration needed).