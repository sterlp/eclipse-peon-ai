# Open Ends / Memory — Session-Zwischenstand

> Aktueller Stand, kein Protokoll. Merge, Squash, Tag und Release sind Pauls Schritte — Jon rührt
> main nicht an (memory-Regel vom 28.12.).

## Stand 2026-12-29 — Agent Memory: Vergessen + Caret-Fix gebaut, wartet auf Pauls Smoke

- Branch `feature/agent-memory-forget` (Base `71ec6048`): `c1a06bee` Caret gibt sein Bild ab
  (UC-AMD-2), `e2d16744` Vergessen über die Ablage (UC-AMD-1), `8b6ef717` Review-Nacharbeit, dazu
  Docs-Commits `06c1bc9b` und der Docs-Nacharbeit-Zug. Gate: 642 Tests / 0 Failures (PDE cocoa),
  `lintDocsAndTests` meldet für UC-AMD-1/UC-AMD-2 weder VERWAIST noch UNBELEGT.
- Review einmal, REJECTED, eine Nacharbeit: `writeRows` durfte bei fehlender Auswahl nicht vor dem
  Leeren des Detail-Bereichs zurückkehren (Vergessen mit Filter ließ den Text der gelöschten
  Richtlinie stehen), Knopf-Enablement war unbelegt, fehlgeschlagener Write jetzt gefangen und
  geloggt. Architektur-Check passt: Dialog kennt weder `WorkspaceMemoryTool` noch `AiMonitor` noch
  eine `@Tool`-Methode, eine Remove-Stelle in der Ablage.
- Docs: R-AMD-1 + R-AMD-2 in `org.sterl.llmpeon/docs/agent-memory-dialog.md`, neues
  Architektur-Doc `agent-memory-dialog-architektur.md`, ADR-0086 (UI greift den Store, nie das
  Werkzeug). Status bleibt 🚧 — ✅ setzt Jon erst nach Pauls Smoke.

## Nächste Schritte

1. Pauls Smoke auf diesem Branch: Papierkorb (ein Klick, Liste neu, Slots rücken zusammen),
   Filter + Vergessen (nichts sichtbar → Detail leer), Dialog schließen (kein NPE im Workbench-Log),
   Icon hell/dunkel, Fokus beim Öffnen.
2. Nach dem Smoke: ❌/🚧 → ✅ in `agent-memory-dialog.md` plus index.md-Zeile, dann Pauls squash auf
   main; Auslieferung braucht einen neuen Tag (`2.20.7` enthält Agent Memory nicht).
3. PR #195 (Multi chat tabs, `oualisalaheddine1`, head `da90961f`): Konflikt in `AIChatView.java` ist
   jetzt real — die Agent-Memory-Toolbar muss in `ChatSessionPanel` portiert werden, falls #195 die
   View spaltet; fachlich offen bleibt der Streit mit `lanes.md` (R-LANE-5 ❌, Paul-Anweisung 24.12.
   „erst gebaut, wenn ein Produkt sie braucht"), R-LANE-4 (geteilte MCP-Verbindungen) fehlt, dazu
   `_sh-`-Marker und ein zweites R-LANE-5-Doc. Notizen: `peon-plan/pr-195-multi-chat-tabs.md`.
4. feature-after-main: Closure-Gate statt Jar-Ausschluss und langchain4j-Bump (Pins 1.23.0 /
   1.23.0-beta33, lokaler Checkout 1.26.0-beta36-SNAPSHOT). Messung:
   `peon-plan/dependency-gate-analysis.md` (untracked).
5. R-PI7 in `docs/pipeline.md` steht weiter auf ❌: Beweislage braucht den PR-Lauf aus
   `ci/artifact-retention` mit „Retention days: 2" im Upload-Step.
6. O-MEM-1 (`org.sterl.llmpeon.core/docs/memory-tool.md`, ❓): Plugin-Werkzeug → core `MemoryStore`.
   Die Dialog-Naht (`read`/`forget`) muss dabei unverändert bleiben — Messlatte im Architektur-Doc.
7. ⏳-Punkte zur Bestätigung: `docs/open-points.md` (kein Chat-Eintrag beim Vergessen,
   Fokus-Assertion entfällt, Nutzerdoku 200 + Überlauf-Satz, Speicherfehler nur geloggt).
8. `test-honesty` liegt im globalen Raum `~/.peon/skills` und hat dort zwei neue Punkte bekommen —
   die müssen nach `ai-skill-codex` zurück, sonst überschreibt Pauls Sync sie.
9. `main = 2114523c` — der Textknopf-Fix ist gesquasht (Branch gelöscht, Regel 29.12.). Offen: Pauls
   Smoke-Test von main, danach Tag `2.20.8` (Paul) und erst dann mein ✅-Flip für
   R-AMD-1/R-AMD-2 plus Plan-Archivierung. CI auf main abwarten, bevor der Tag sitzt.
10. Kleine Code-Hygiene aus demselben Fund: `FORGET_LABEL` lebt auf der Testseite — gehört als
    `public static final` in `AgentMemoryDialog`, der Test prüft dann „nicht leer" und „nicht der
    OK-Knopf" (Fall 3 im Skill `test-honesty`).

## Fallstricke

- Ein geteiltes Werkzeug-Objekt ist kein UI-Dienst: `onTool` schreibt in den Monitor des letzten
  Tool-Rounds (`AbstractTool.java:19,60-64`); UI greift den Store. ADR-0086.
- Caret-Bild: SWT gibt das Caret erst nach dem DisposeListener des `StyledText` frei —
  `setImage(null)` vor `image.dispose()`; `setCaret(null)` löst das Bild nicht ab (R-AMD-2).
- `writeRows`: frühes `return` vor dem Leeren des Detail-Bereichs ist ein Wahrheitsfehler — genau
  dort saß der Review-Befund.
- PDE/Fokus: `display.getFocusControl()` ist kein Beweis (ADR-0080, Skill `eclipse-preferences`);
  cocoa bedient einen `asyncExec` im Vollauf erst nach ~1.900 `readAndDispatch`-Pässen. Nie zwei
  PDE-Läufe parallel — beide Ergebnisse wertlos.
- Neue Naht ⇒ „rot vor Fix" unmöglich (Compile-Rot): Mutationsbeweis mit gemeldetem Rot-Set
  verlangen, Rückbau per `grep -rn MUTATION` belegen lassen.
- Platform-Log in Tests: severity ERROR **und** unsere Meldungsfamilie, nie Rohzahl oder
  Bundle-Filter (ADR-0085); slf4j gebündelter Bibliotheken läuft über `EclipseSlf4jLogger` hinein.
- `0 tests ran`: Trust-Dialog, `version.ini`-Dialog, korrupter `peon-test-ws` (Kopie umbenennen).
- Fork-PRs markieren ihre Docs selbst auf ✅; der Statusmarker kommt erst nach CI und Pauls Smoke.
- `lanes.md` (core, `LANE`) besitzt die Lane-Regeln — ein Plugin-Doc, das R-LANE-5 nacherzählt, ist
  ein zweites SOLL.
- Jeder PDE-Lauf schreibt `test_project/.classpath` um — zurücksetzen, nie committen.
- MCP: leere Config NIEMALS als `""` an `DefaultMcpClient` (ADR-0084); `mcp.md` hat kein `idPrefix`.
- `eclipse*`-Tools verlangen Workspace-Pfade; `diskReplaceLines` ersetzt hier nicht, sondern fügt
  ein — Zeilenarbeit mit `diskEditFile` und exaktem Anker, danach zurücklesen.
- Build- und Testlaufregeln stehen im Skill `peon-build-test`. Plan-Datei, Status und Abnahme
  ausschließlich Jon.

## Ablagen

- [open-points.md](open-points.md) · [resolved-points.md](resolved-points.md) · [open-to-discuss.md](open-to-discuss.md)
- Modul-Indexen: [Core](../org.sterl.llmpeon.core/docs/index.md), [Plugin](../org.sterl.llmpeon/docs/index.md)
- Arbeitsdateien (untracked): `peon-plan/active-plan.md` (dieser Zyklus, nach dem ✅-Flip archivieren),
  `peon-plan/pr-195-multi-chat-tabs.md`, `peon-plan/dependency-gate-analysis.md`, `peon-plan/mcp-review.md`,
  `peon-plan/archive/`
