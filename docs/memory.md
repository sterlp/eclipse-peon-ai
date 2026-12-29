# Open Ends / Memory — Session-Zwischenstand

> Aktueller Stand, kein Protokoll. Merge, Squash, Tag und Release sind Pauls Schritte — Jon rührt
> main nicht an (memory-Regel vom 28.12.).

## Stand 2026-12-29 — Release 2.20.7 neu gesetzt und grün, #196 gemerged, #195 läuft in der CI

- `origin/main = 1498b176` — PR #196 (Agent Memory) ist gemerged; Docs-Nacharbeit `fe9ea8ed` folgt.
  Pauls Tag `2.20.7` sitzt jetzt auf `ead7c002` (Flake-Fix), Release-Lauf grün — die
  p2-Site enthält den Fix, aber noch nicht Agent Memory.
- Ursache der Flakes (bleibt relevant, der Fix ist drin): die Tests zählten den globalen
  Platform-Log-Strom roh — eigene Setup-Einträge im Zeitfenster plus fremde Einträge (langchain4j
  `RetryUtils`, `sev=2`, über unsere eigene slf4j→ILog-Bridge `EclipseSlf4jLogger.java:70`).
- History des Fixes: `a93de999` (zugewiesene Zählung severity ERROR + unsere Meldungsfamilie,
  10 Zählstellen, `report()` mit Thread-Name und Emittierer-Frames) und `ffd3c7f3` (Skip-Liste
  scharf, Frame-Cap 16). Gate: Baseline 611, drei Vollsuite-Läufe grün, zwei Mutationen rot,
  Review ACCEPTED nach MEDIUM.
- Offen nach dem Merge: R-PI7 in `docs/pipeline.md` steht auf ❌; der Branch `ci/artifact-retention`
  (`3aa3e745`, gegen `d131bde1`, konfliktfrei gegen aktuellen main) braucht einen PR-Lauf mit
  "Retention days: 2" im Upload-Step.

## Brennend nach Pauls Smoke-Test (29.12., Details in open-points.md)

1. NPE beim Schließen des Agent-Memory-Dialogs — unser `hideCaret` in `AgentMemoryDialog.java:227`
   gibt das Caret-Image frei, während der Caret es noch hält. Nicht behoben, Fix klein, Auftrag steht.
2. Fokus-Test `dialogArea_opensWithFocusOnTheTableNotTheFilter` rot im Vollauf auf cocoa.
   Gemessen: der `asyncExec` der Initial-Fokussierung wird von cocoa im Event-Dauerlauf nie
   ausgeführt (520 Pässe, `runAsyncMessages` nur im eventlosen Pass); `forceActive()` hilft nicht.
   Entscheidung offen: Produktionspfad (asyncExec) oder Test. Nichts abgeschwächt.
3. Pauls zwei Ideen zum Dialog: Delete-Knopf und Detail editierbar + Save. Beide Datenpfade
   existieren schon (`memoryRemove(index)`, `memoryReplace(index, text)` — Letzteres behält Slot und
   Datum). Der JSON-Editor-Einfall ist verworfen: kein File, ein Preference-Wert.

## Nächste Schritte

1. Release: erledigt — `2.20.7` neu auf `ead7c002` gesetzt, release-Lauf grün, Pages deployed.
   Agent Memory (`1498b176`) ist damit NICHT ausgeliefert — die p2-Site baut aus dem Tag-Commit.
   Kein Versionsthema: release.yml setzt die Nummer aus dem Tag (tycho-versions-plugin), die
   gehaltene `Bundle-Version: 2.8.1.qualifier` ist nur Arbeitsstand. Nächstes Release = neuer Tag.
2. Plans Inkrement 2 (Messung: welcher Test lässt einen retriable AI-Call über die Testgrenze
   laufen) — nach dem Release, noch nicht freigegeben.
3. PR #196 ist gemerged (`1498b176`, main = lokal synchron). Meine Nacharbeit sitzt: Doc-Status auf
   🚧 (✅ erst nach deinem Smoke-Test), Glossar-Zeile "Agent Memory", `Require-Bundle` und das
   entfernte `ImageUtil.THINK` als ungefahrlich gepruft. Smoke-Test-Punkte: Button in einem
   bestehenden Workspace ohne View-Reset, Icon hell/dunkel, Sortierung vor dem ersten Klick.
4. PR #195 danach in eigenem Zyklus (Multi chat tabs): Fork-CI läuft seit 10:10 auf `da90961f`
   (Ergebnis abwarten). Seit #196 in main ist der Konflikt real: `AIChatView.java` — der Autor muss
   die Agent-Memory-Toolbar in `ChatSessionPanel` portieren. Fachlich offen bleibt der Streit mit
   `lanes.md` (R-LANE-5 ❌ specified, Paul-Anweisung 24.12. "erst gebaut, wenn ein Produkt sie
   braucht"), R-LANE-4 (geteilte MCP-Verbindungen) fehlt, dazu `_sh-`-Marker und ein zweites
   R-LANE-5-Doc. Notizen + Kommentar-Entwurf:
   [peon-plan/pr-195-multi-chat-tabs.md](../peon-plan/pr-195-multi-chat-tabs.md).
5. feature-after-main: Closure-Gate statt Jar-Ausschluss und langchain4j-Bump. Entscheidung gefallen
   (Paul 28.12.), Reihenfolge nach dem grünen Release. Zielversion noch offen — Pins 1.23.0 /
   1.23.0-beta33, lokaler Checkout 1.26.0-beta36-SNAPSHOT. Messung:
   `peon-plan/dependency-gate-analysis.md` (untracked).
6. Offene Entscheidungspunkte: [open-points.md](open-points.md).

## Fallstricke

- Platform-Log in Tests: `Platform.addLogListener` kennt keine Testgrenze. Zählen heißt immer
  severity ERROR **und** unsere Meldungsfamilie (`MCP server '<name>' failed to …`), nie eine
  Rohanzahl und nie ein Bundle-Filter — legitime Einträge laufen unter `org.eclipse.core.runtime`.
  `report()` muss jeden Eintrag mit Thread-Name und Frames ausweisen.
- slf4j gebündelter Bibliotheken landet über `org.sterl.llmpeon.parts.log.EclipseSlf4jLogger` im
  Platform-Log — Warns von langchain4j treffen damit unsere Tests.
- Job-Framework: der Error-Status eines fehlgeschlagenen Jobs wird unter `org.eclipse.core.runtime`
  geloggt, wenn der Job-Rumpf schon zurückgekehrt ist — nur der Thread-Name (`Worker-N: <Jobname>`)
  identifiziert den Eintrag, die Frames zeigen dann nur Log-Plumbing.
- `0 tests ran` hat drei Ursachen: Trust-Dialog, `version.ini`-Dialog, korrupter `peon-test-ws`
  (`DeltaDataTree.reroot` StackOverflow nach unsaved-changes-Exit) — Workspace-Kopie umbenennen,
  der nächste Launch legt ihn frisch an (~46 s). Die drei defekten Kopien sind gelöscht (28.12.).
- Fork-PRs markieren ihre Docs selbst auf ✅ (beide, 27.12.). Statusmarker setzt der PO erst nach
  CI und Pauls Smoke-Test; Contributor-Docs kommen auf 🚧.
- `lanes.md` (core, idPrefix `LANE`) ist der Besitzer der Lane-Regeln; ein Plugin-Doc, das
  R-LANE-5 nacherzählt, ist ein zweites SOLL — Regel im Core, UI-Naht im Plugin-Doc.
- Jeder PDE-Lauf schreibt `test_project/.classpath` um — zurücksetzen, nie committen.
- MCP: leere Config NIEMALS als `""` an `DefaultMcpClient` — leer → null nur in `McpService`
  (ADR-0084); `McpServerConfig` behält `""` als Speicherform. Threading nach ADR-0083.
- `mcp.md` hat kein `idPrefix`: keine UC-/R-Marker an Tests, keine nextIds-Nummern für MCP.
- Pauls Test-Werkzeug (`EclipseRunTestTool`, `TestObserver*`) nur lesen, nicht ändern.
- `eclipse*`-Tools verlangen Workspace-Pfade — ein `/Users/…` erzeugt einen Phantomordner `Users/` im
  Repo und meldet Erfolg.
- `diskReplaceLines` ersetzt hier Zeilen nicht, sondern fügt vor der Zielzeile ein — die alte Zeile
  bleibt stehen, gemeldet wird Erfolg. Für Zeilenarbeit `diskEditFile` mit exaktem oldString nutzen
  und danach die Zeilenzahl prüfen (2× am 29.12. selbst passiert, beide Male mit Restfragmenten).
- Build- und Testlauf-Regeln (Surefire als Ground Truth, `eclipseBuildProject` vor jedem Testlauf,
  Workspace-Dialoge) stehen im Skill `peon-build-test`.
- Plan-Datei, Status und Abnahme ausschließlich Jon.

## Ablagen

- [open-points.md](open-points.md) · [resolved-points.md](resolved-points.md) · [open-to-discuss.md](open-to-discuss.md)
- Modul-Indexen: [Core](../org.sterl.llmpeon.core/docs/index.md), [Plugin](../org.sterl.llmpeon/docs/index.md)
- Arbeitsdateien (untracked): `peon-plan/pr-196-agent-memory.md`, `peon-plan/pr-195-multi-chat-tabs.md`,
  `peon-plan/dependency-gate-analysis.md`, `peon-plan/mcp-review.md`, `peon-plan/archive/`
