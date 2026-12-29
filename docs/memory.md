# Open Ends / Memory — Session-Zwischenstand

> Aktueller Stand, kein Protokoll. Merge, Squash, Tag und Release sind Pauls Schritte — Jon rührt
> main nicht an (memory-Regel vom 28.12.).

## Stand 2026-12-29 abends — Smoke-Test der Chat-Tabs durchgefallen, Docs nachgezogen, Code still

- main = `a561e06c` (PR #195) und **compile-rot**: `AIChatView.openAgentMemoryDialog()` liest
  `parent` und `aiService` — beide Felder existieren auf main nicht. Tag `2.21.0` sitzt auf
  `8b307b1f` = ohne Tabs, also kein Nutzer betroffen, aber von main kommt kein Artefakt.
- Pauls Smoke auf `fix/chat-tabs-agent-memory-restore`: acht Funde. Arbeitsliste mit Nahtstellen und
  Vermutungen: `peon-plan/chat-tabs-smoke-defects.md` (committet). **Nur Docs geändert, kein Code.**
- Eine Wurzel, zwei Funde (3 + 7): der geteilte `UserContext` meldet `changed` nur einmal, die
  Nebenwirkungen hängen pro Dienst daran — `PeonAiService.java:393-394`
  (`if (changed) codegraph.projectChanged()`). Tab 2 wird von codegraph nie gefragt; der
  Skill-Button bleibt auf `0 skills`, obwohl das Skill-Verzeichnis gesetzt ist (Zeile 389 läuft vor
  dem Check). Regel R-TABS-11, Besitzerfrage im Architektur-Doc offen.
- MCP-Fehler doppelt = kein Rückfall: pro Tab ein eigener `McpConnectionService` und ein eigener
  codegraph-Prozess; der geteilte Pool (core R-LANE-4) ist nie gebaut. Entscheidung Paul.
- `Widget is disposed` beim Fenster-Schließen: `ChatTabbedPane.dispose():244` auf einem bereits
  disposeden `CTabItem` (Workbench räumt den Ordner vor `@PreDestroy`). R-TABS-4 deshalb zurück auf
  🚧, UC-TABS-12 beschrieben, nicht gebaut.
- **Speicherort des Tab-Zustands** (Pauls Frage): es gibt keine Tab-Liste, die Verzeichnisstruktur
  IST der Zustand. Root `<workspace>/.metadata/.plugins/org.sterl.llmpeon/state`; Lane 1 = der Root
  selbst, Lane 2..N in `state/lanes/<n>/`; Label je Lane in `lane.properties` (Schlüssel `title`).
  Pauls Smoke-Workspace ist `~/runtime-EclipseApplication`: dort `state/lane.properties` =
  `title=asdasd` (daher das verlorene `#1`) und `state/lanes/2/Dev-history.jsonl`.
- Neue IDs alle 🚧, noch keine Tests: R-TABS-9 (Titel behält die Nummer, Format `#<n> <label>` als
  Jons Vorschlag), R-TABS-10 (keine Extra-Zeile, "+" im View-Toolbar beim Brain-Icon), R-TABS-11
  (jede Projektbindung wirkt in jedem Tab), UC-TABS-9, UC-TABS-11, UC-TABS-12.

## Nächste Schritte

1. Paul: **fix forward** auf dem bestehenden Branch (Jons Empfehlung — ein Fremd-Merge-Revert und
   späteres Wiedereinpflegen kostet mehr als die acht Funde) oder Revert des Merges von main auf
   einen Wip-Branch. Bis dahin bleibt main rot. Punkt steht in open-points 29.12.
2. Nach seiner Wahl neuer Plan, Reihenfolge im Defekt-Doc: Grün → R-TABS-11 → Teardown → R-TABS-9 →
   Toolbar und Token-Hintergrund zusammen → MCP je nach Entscheidung. Vor dem Plan die
   Besitzerfrage der Projektbindung im Architektur-Doc entscheiden.
3. Entscheidungen von Paul im Feature-Doc „Open": Ctrl+T/W, MCP pro Tab gegen R-LANE-4, Mikrofon pro
   Tab, TurnClaim gegen R-ST1, dazu „leerer Tab überlebt keinen Neustart". lanes.md-Regelstatus
   („ein Produkt braucht sie") weiter offen.
4. `feature-after-main`: Closure-Gate statt Jar-Ausschluss und langchain4j-Bump
   (`peon-plan/dependency-gate-analysis.md`, untracked).
5. R-PI7 in `docs/pipeline.md` bleibt ❌: Beweis braucht den PR-Lauf aus `ci/artifact-retention`.
6. O-MEM-1 (core `MemoryStore`): Dialog-Naht `read`/`forget(slot)` muss unverändert bleiben; dort
   gehört auch der geteilte `AbstractTool.monitor`-Fall hin (open-points ❓).
7. ✅-Flip von R-AMD-3 und der Chat-Tabs-Regeln erst nach einem erfolgreichem Smoke; der alte
   Memory-Store-Plan wird mit dem neuen Plan ersetzt bzw. geparkt.

## Fallstricke

- Geteilter Zustand plus N Kopien ist derselbe Fehler in zwei Kleidern: erst der Memory-Store
  (ADR-0087), jetzt die Projektbindung. Vor jeder neuen geteilten Instanz fragen: wem gehört der
  Zustand, und wer schreibt was zurück?
- Ein `changed`-Flag eines geteilten Objekts darf keine Nebenwirkung eines einzelnen Dienstes
  steuern — mit N Tabs sieht es nur einer.
- Ein Titel, der eine Nummer **ersetzt**, nimmt dem Nutzer das einzige Identifikationsmerkmal.
  Anzeige zusammensetzen, Label getrennt speichern, nichts migrieren.
- Restore arbeitet auf Verzeichnissen, nicht auf einer Tab-Liste: ein Tab ohne Nachricht hat kein
  Verzeichnis und ist beim nächsten Start weg.
- GitHub-UI-Merge eines Fremd-PRs: zum zweiten Mal compile-rot gelandet (Fund 0 in der Defektliste).
  Nach einem Merge immer lokal bauen, bevor ein Tag darauf gesetzt wird.
- `eclipseReadProjectProblems` ignoriert `severity=ERROR` und liefert stale Blöcke — erst
  `eclipseBuildProject`, dann lesen.
- `grep -rn MUTATION <Modulordner>` trifft immer `resources/chat/diff2html-ui.min.js`
  (MutationObserver) — Mutations-Gate immer auf `*/src`.
- Neues Feature-Doc mit `idPrefix` weckt den Linter: erst IDs ziehen (`nextIds`), dann Marker
  setzen. Präfix `CT` war belegt → `TABS`.
- Jeder PDE-/Maven-Lauf schreibt `test_project/.classpath` um — zurücksetzen, nie committen.

## Ablagen

- [open-points.md](open-points.md) · [resolved-points.md](resolved-points.md) · [open-to-discuss.md](open-to-discuss.md)
- Modul-Indexen: [Core](../org.sterl.llmpeon.core/docs/index.md), [Plugin](../org.sterl.llmpeon/docs/index.md)
- Arbeitsdateien: `peon-plan/chat-tabs-smoke-defects.md` (committet), `peon-plan/active-plan.md`
  ( Memory-Store-Zyklus, noch nicht archiviert), `peon-plan/old-design-multiple-tabs-paul-and-jon.md`
  (unser Original-Design zu #190, enthält den `Widget is disposed`-Trace, untracked),
  `peon-plan/pr-195-multi-chat-tabs.md`, `peon-plan/dependency-gate-analysis.md`, `peon-plan/mcp-review.md`,
  `peon-plan/archive/`
