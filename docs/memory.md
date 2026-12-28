# Open Ends / Memory — Session-Zwischenstand

> Aktueller Stand, kein Protokoll. Paul merged/releases; Jon committet und pusht jedes abgenommene Increment.

## Stand 2026-12-28 (Ende) — bug/192 ist in main, Squash `90704118`, gepusht

- Paul hat den Merge beauftragt: Squash `bug/192` → main, `origin/main = 90704118`. Branch `bug/192`
  (lokal und remote) bewusst behalten — PR #194 ist offen, und ein lokaler Squash lässt GitHub den PR
  nicht als „Merged" erkennen; Schließen und Löschen macht Paul.
- Inhalt des Zyklus: MCP-Störungen als genau eine PROBLEM-Zeile im Chat (R-MCP6), leere
  Protokollversion bleibt der Bibliothek gegenüber ungesetzt (R-MCP2, ADR-0084), Toggle und
  Präferenzen-Save trennen Absicht und Verbindung (R-MCP1, R-MCP6), Toggle-off verwirft einen
  laufenden Connect, OAuth-401 hält der Probe stand, Model-Combo behält den Text auf macOS.
  Release Notes: `CHANGELOG.md` unter `[Unreleased]`.
- Docs: `mcp.md` R-MCP2 mit Invariant und BDD R-MCP2b, R-MCP1/R-MCP6 ✅; ADR-0083 und ADR-0084 neu;
  Homepage `mcp-configuration.md` mitgezogen.
- Arbeitsverzeichnis enthält Jons Phantomordner `Users/…` (eclipseWriteFile mit absolutem Disk-Pfad,
  memory #63) — untracked, nie committet; `rm -rf Users` erledigt das.

## Nächste Schritte

1. Paul: Release und Version bump auf main; PR #194 schließen, Branch `bug/192` löschen.
2. Entscheidungspunkte in [open-points.md](open-points.md): zwei ⏳-Nachweise (R-MCP6), `TestObserver`
   „Test run: null" (Pauls Test-Werkzeug, von Jon nicht angefasst), ❓ Closure-Gate statt
   Jar-Ausschluss plus langchain4j-Bump (Messung `peon-plan/dependency-gate-analysis.md`),
   ❓ `ZU_LANG` für `docs-linter.md` / `po-agent-jon.md`.
3. Ein neuer Zyklus startet von main — nie auf `bug/192` weiterbauen.

## Fallstricke

- MCP-Auto-Detect: leere Config NIEMALS als `""` an `DefaultMcpClient` — `applyMeta` schreibt sie in `_meta`, der Header nennt die moderne Revision, strikte Server antworten 400/-32020 („headers and body disagree"). Übersetzung leer → null nur in `McpService` (ADR-0084); `McpServerConfig` behält `""` als Speicherform.
- MCP-Threading: Preference-I/O nur unter `preferenceWriteLock`, nie unter `transitionLock`; Netz/HTTP/Close außerhalb. UI-Callback direkt `asyncExec` (nicht `EclipseUtil.runInUiThread`), Installation im `AIChatView`-Konstruktor (ADR-0083), `dispose()` meldet zuerst ab; Seam = Ein-Slot (`volatile Consumer`).
- `mcp.md` ist nicht lint-beteiligt (kein `idPrefix`): keine UC-/R-Marker an Tests, keine `nextIds`-Nummern für MCP erfinden.
- Pauls Test-Werkzeug (`EclipseRunTestTool`, `TestObserver*`) nur lesen, nicht ändern.
- `eclipseRunJavaTests` baut nicht — erst `eclipseBuildProject`, auch zwischen zwei Mutationsläufen. Erster voller Reactor-Lauf kann transient mit „zip file is empty" abbrechen: einmal wiederholen.
- Plan-Datei, Status und Abnahme ausschließlich Jon; Dev erzeugt keine Handover-Artefakte.
- `replaceLines` am Datei-EOF fügt mit abschließendem `\n` Leerzeilen ein (2× in `docs/adr/index.md`, über HEAD restauriert).
- Bekannter Build-Blocker: `scripts/gate-core-factory.sh` stoppt mit fehlendem `aifactory/pom.xml` — nicht Teil dieses Zyklus.

## Ältere, weiterhin unbestätigte Punkte

Nicht Teil dieses Zyklus; nicht löschen ohne Bestätigung:
- Plan-Datei: Schreibrollen/Sektionskonvention.
- Core: externer Compact bei fehlgeschlagenem CAS, `takeAllMessages`, `drainQueue`.
- Prompts: Kürzung nur mit Messung; Rollen/Vertauscher in `system-prompts.md`.
- Built-in-Agent-Bodies/AGENT.md-Override.
- Repo-Tags `push` und `dev-challenge-MockLlmServer`.

## Ablagen

- [open-points.md](open-points.md) · [resolved-points.md](resolved-points.md) · [open-to-discuss.md](open-to-discuss.md)
- Modul-Indexen: [Core](../org.sterl.llmpeon.core/docs/index.md), [Plugin](../org.sterl.llmpeon/docs/index.md).
- AI-Review zu PR #194: `peon-plan/mcp-review.md` (untracked; beide Punkte abgearbeitet).
