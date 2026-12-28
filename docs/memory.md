# Open Ends / Memory — Session-Zwischenstand

> Aktueller Stand, kein Protokoll. Merge, Squash, Tag und Release sind Pauls Schritte — Jon rührt
> main nicht an (memory-Regel vom 28.12.).

## Stand 2026-12-28 (Nacht) — Flake-Fix fertig, wartet auf Pauls Merge und Tag

- `origin/main = d131bde1` (grün): enthält den MCP-Zyklus (`90704118`) und den ersten Test-Fix
  (`9bda7ae7`). Pauls Tag `2.20.7` steht auf `4d2f63ef` und ist verbrannt — kein Artefakt.
- Pauls Release bleibt blockiert: drei Zähler-Flakes in `McpOAuthLoginTest` (:215, :396, :997).
  Ursache gemessen: die Tests zählten den globalen Platform-Log-Strom roh — eigene Setup-Einträge im
  Zeitfenster plus fremde Einträge (langchain4j `RetryUtils`, `sev=2`, über unsere eigene
  slf4j→ILog-Bridge `EclipseSlf4jLogger.java:70`).
- Fix auf Branch `fix/mcp-platform-log-attribution`: `a93de999` (zugewiesene Zählung severity ERROR +
  unsere Meldungsfamilie, 10 Zählstellen umgestellt, `report()` mit Thread-Name und Emittierer-Frames,
  tote Helper entfernt) und `ffd3c7f3` (Skip-Liste scharf, Frame-Cap 16). Gate: Baseline 611, drei
  Vollsuite-Läufe grün, zwei Mutationen rot (Phasen-Marker vertauscht; `McpConnectionService.java:1265`).
  Review: ACCEPTED nach einer MEDIUM-Nacharbeit. Kein Produktionscode im Diff.
- Pauls Schritte: PR gegen main öffnen, CI-Lauf abwarten, squash-mergen, Smoke-Test, neuer Tag.
  Compare-Link: https://github.com/sterlp/eclipse-peon-ai/compare/main...fix/mcp-platform-log-attribution

## Nächste Schritte

1. Paul: PR öffnen → CI grün → squash → Smoke-Test → neuer Tag auf dem neuen main.
2. Plans Inkrement 2 (Messung: welcher Test lässt einen retriable AI-Call über die Testgrenze laufen)
   — nach dem Release, noch nicht freigegeben.
3. feature-after-main: Closure-Gate statt Jar-Ausschluss und langchain4j-Bump. Entscheidung gefallen
   (Paul 28.12.), Reihenfolge nach dem grünen Release. Zielversion noch offen — Pins 1.23.0 /
   1.23.0-beta33, lokaler Checkout 1.26.0-beta36-SNAPSHOT. Messung:
   `peon-plan/dependency-gate-analysis.md` (untracked).
4. PR #196 (`agent-memory-button`) und PR #195 (`multi-chat-tabs`, echte Konflikte): Pauls Entscheidung
   über den Lift-Pfad. Jons Empfehlung: main in den Fork-Zweig mergen (kein Force), dann CI-Lauf.
5. Offene Entscheidungspunkte: [open-points.md](open-points.md).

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
- `0 tests ran` hat jetzt drei Ursachen: Trust-Dialog, `version.ini`-Dialog, und ein korrupter
  `peon-test-ws` (`DeltaDataTree.reroot` StackOverflow nach unsaved-changes-Exit) — Workspace-Kopie
  umbenennen, der nächste Launch legt ihn frisch an (~46 s). Drei defekte Kopien
  `~/eclipse-workspace/.metadata/peon-test-ws*` (~500 MB) liegen herum — Löschen ist Pauls Entscheidung.
- Jeder PDE-Lauf schreibt `test_project/.classpath` um — zurücksetzen, nie committen.
- MCP: leere Config NIEMALS als `""` an `DefaultMcpClient` — leer → null nur in `McpService`
  (ADR-0084); `McpServerConfig` behält `""` als Speicherform. Threading nach ADR-0083.
- `mcp.md` hat kein `idPrefix`: keine UC-/R-Marker an Tests, keine nextIds-Nummern für MCP.
- Pauls Test-Werkzeug (`EclipseRunTestTool`, `TestObserver*`) nur lesen, nicht ändern.
- `eclipse*`-Tools verlangen Workspace-Pfade — ein `/Users/…` erzeugt einen Phantomordner `Users/` im
  Repo und meldet Erfolg.
- Build- und Testlauf-Regeln (Surefire als Ground Truth, `eclipseBuildProject` vor jedem Testlauf,
  Workspace-Dialoge) stehen im Skill `peon-build-test`.
- Plan-Datei, Status und Abnahme ausschließlich Jon.

## Ablagen

- [open-points.md](open-points.md) · [resolved-points.md](resolved-points.md) · [open-to-discuss.md](open-to-discuss.md)
- Modul-Indexen: [Core](../org.sterl.llmpeon.core/docs/index.md), [Plugin](../org.sterl.llmpeon/docs/index.md)
- Arbeitsdateien (untracked): `peon-plan/active-plan.md` (dieser Zyklus), `peon-plan/dependency-gate-analysis.md`,
  `peon-plan/mcp-review.md`, `peon-plan/archive/`
