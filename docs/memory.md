# Open Ends / Memory — Session-Zwischenstand

> Aktueller Stand, kein Protokoll. Merge, Squash, Tag und Release sind Pauls Schritte — Jon rührt
> main nicht an (memory-Regel vom 28.12.).

## Stand 2026-12-29 abends — Chat-Tabs gemerged, Agent-Memory-Store repariert, wartet auf Pauls Smoke

- main = `a561e06c` (PR #195 Multi chat tabs, von Paul im GitHub-UI gemerged) + Tag `2.21.0` auf
  `8b307b1f` (Agent Memory Dialog inkl. Forget).
- Branch `fix/chat-tabs-agent-memory-restore` (Base `a561e06c`, gepusht, kein Merge):
  `16aed29b` CHANGELOG englisch/2.21.0 · `02e4d5f7` Host-Naht · `53030222` UC-TABS-Marker ·
  `30fc57a7` Docs · `836e9098` ein Store pro Fenster. Gate: core 1970 / plugin 667 Tests,
  0 Failures, 1 Skipped; `lintDocsAndTests` (UC-(AMD|TABS)) 0 Befunde.
- Der UI-Merge hatte `AIChatView` Compile-rot hinterlassen (drei Methoden ohne Felder, kein Aufrufer).
  Erste Reparatur führte die Klick-Route über die Registry — mein Review hat darunter den echten
  Fehler gefunden: **ein `WorkspaceMemoryTool` pro Tab**, jede Kopie schreibt die ganze Liste zurück
  → Vergessen in Tab A war nach dem nächsten `memoryAdd` in Tab B wieder da. Jetzt: das Fenster
  erzeugt den Store und reicht ihn durch (Host → Pane non-null → Panel → `PeonAiService` 9-Arg →
  `SharedToolsComponent`), Registry ist raus, `PlatformLogWatch` wieder gelöscht.
- Docs: neues Feature-Doc `chat-tabs.md` (R-TABS-1…8, UC-TABS-1…8) + `chat-tabs-architektur.md`,
  `_sh-`-Präfix und `// sh:`-Marker raus, `agent-memory-dialog.md` R-AMD-3 neu gefasst,
  ADR-0087, lanes.md-Hinweis (Regel-Status unverändert), CHANGELOG `2.21.1`.

## Nächste Schritte

1. Paul: Smoke auf dem Branch — Knopf öffnet den Dialog, Tab anlegen/schließen/umbenennen, Ctrl+Tab,
   Restore nach Neustart, und der neue Fall: Richtlinie in Tab A vergessen → Tab B zeigt sie nicht
   mehr und speichert sie nicht zurück. Danach CI abwarten, squashen, Tag.
2. Jon nach dem Smoke: R-AMD-3 und die Chat-Tabs-Regeln auf ✅, `chat-tabs.md`-Statuszeile,
   Plan-Archivierung (`peon-plan/active-plan.md`).
3. VIER Entscheidungen von Paul stecken in `org.sterl.llmpeon/docs/chat-tabs.md` „Open": Ctrl+T/Ctrl+W,
   MCP pro Tab gegen R-LANE-4, Mikrofon pro Tab, TurnClaim gegen R-ST1. Dazu lanes.md: gilt „ein
   Produkt braucht sie" jetzt für R-LANE-2/4/5?
4. `feature-after-main`: Closure-Gate statt Jar-Ausschluss und langchain4j-Bump
   (`peon-plan/dependency-gate-analysis.md`, untracked).
5. R-PI7 in `docs/pipeline.md` bleibt ❌: Beweis braucht den PR-Lauf aus `ci/artifact-retention`.
6. O-MEM-1 (core `MemoryStore`): Dialog-Naht `read`/`forget(slot)` muss unverändert bleiben; dort
   gehört auch der geteilte `AbstractTool.monitor`-Fall hin (open-points ❓).

## Fallstricke

- Ein Werkzeug-Objekt ist kein zustandsloser Dienst: `WorkspaceMemoryTool` lädt im Konstruktor und
  schreibt die ganze Liste → Besitzer ist das Fenster. ADR-0087. Vorher: ADR-0086.
- GitHub-UI-Merge: „Accept incoming" war für `AIChatView` richtig, aber der Merge blieb rot — bei
  einer Umstrukturierung (View → Host + Panels) muss danach portiert werden, das löst kein Klick.
- Merge-Konfliktfläche dieses Merges: nur 4 Dateien; `MANIFEST.MF` (lazy + `e4.ui.workbench`) und
  `PeonAiService` (`getWorkspaceMemoryTool()`) waren die stillen Stellen.
- `eclipseReadProjectProblems` ignoriert `severity=ERROR` (liefert Warnen mit) und meldet nach Edits
  lange STALE Blöcke aus Zwischenständen — immer erst `eclipseBuildProject`, dann lesen.
- `grep -rn MUTATION <Modulordner>` trifft immer `resources/chat/diff2html-ui.min.js`
  (MutationObserver) — Mutations-Gate immer auf `*/src`.
- Neues Feature-Doc mit `idPrefix` weckt den Linter: erst IDs ziehen (`nextIds`), dann markersetzen,
  sonst `UNBELEGT_ERLEDIGT`. Präfix `CT` war schon belegt (compact-lock) → `TABS`.
- Jeder PDE-/Maven-Lauf schreibt `test_project/.classpath` um — zurücksetzen, nie committen.
- Docs committen, bevor der CHANGELOG auf sie zeigt: `chat-tabs.md` musste mit in den Docs-Commit,
  sonst hing der Link aus dem Code-Commit.

## Ablagen

- [open-points.md](open-points.md) · [resolved-points.md](resolved-points.md) · [open-to-discuss.md](open-to-discuss.md)
- Modul-Indexen: [Core](../org.sterl.llmpeon.core/docs/index.md), [Plugin](../org.sterl.llmpeon/docs/index.md)
- Arbeitsdateien (untracked): `peon-plan/active-plan.md` (nach dem ✅-Flip archivieren),
  `peon-plan/pr-195-multi-chat-tabs.md`, `peon-plan/dependency-gate-analysis.md`, `peon-plan/mcp-review.md`,
  `peon-plan/archive/`
