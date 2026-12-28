# Open Ends / Memory — Session-Zwischenstand

> Aktueller Stand, kein Protokoll. Paul merged/releases; Jon committet und pusht jedes abgenommene Increment.

## Stand 2026-12-28 (spät) — bug/192: MCP-Zyklus und Protokollversions-Fix, alles gepusht

- Paul unterwegs, keine Rückfragen; autonome Fertigstellung. Anweisung bleibt wörtlich: `Jon immer commit und push von fertigen incrementen`.
- Branch `bug/192`. Der MCP-Kernzyklus (Increments 1–6) war zuvor schon abgenommen und gepusht (`ed361aba`, `24c3e1af`, `6d786d1c`+`e783cac5`+`e10a22fe`, `89d2cda6`, `5c505c9b`, `d37b28a1`, `da9d20bc`, Docs-Flip `1f815365`, `d515a97e`, `464c7149`, ADR-0083 `d6a81cea`, Skill `9d0e36be`). Danach auf Pauls Feldbericht drei weitere Commits:
  - `e6fb890f` — leere MCP-Protokollversion bleibt der Bibliothek gegenüber ungesetzt; neue `McpServiceProtocolVersionWireTest` (3 Tests, Cross-Check Header gegen `_meta`); Wegwerf-Messklassen gelöscht.
  - `dd6c3323` — PDE-Test: Toggle-off während des Verbindens verwirft den Lauf, zweiter Server entsteht nie (Lücke aus dem AI-Review PR #194).
  - `3fbad311` — CHANGELOG `[Unreleased]`, ADR-0084, Open Points, Hinweise in `peon-build-test`.
- Gates: `mvn -o -B clean verify` BUILD SUCCESS — Core 1970 / 0 / 0 / 0, Plugin 610 / 0 / 0 / 1 (bekannter Headless-Skip). Volle PDE-Suite 611/611, ignored 0 (History `swap-4cc70c35…`).
- Docs: `mcp.md` R-MCP2 mit Invariant und BDD R-MCP2b (Test-Verweis), R-MCP1/R-MCP6 ✅; ADR-0083 und ADR-0084 neu; Root-`index.md` und Core-Index konsistent.
- Arbeitsverzeichnis enthält Jons Phantomordner `Users/…` (eclipseWriteFile mit absolutem Disk-Pfad, memory #63) — Paul entfernt ihn per `rm -rf Users`, er ist untracked und enthält nur eine Kopie dieser Datei.

## Nächste Schritte

1. Paul: Squash-Merge `bug/192` → main, Release, Version bump. Nicht Jon.
2. Entscheidungspunkte in [open-points.md](open-points.md): zwei ⏳-Nachweise (R-MCP6), `TestObserver` „Test run: null" (Pauls Test-Werkzeug, von Jon nicht angefasst), ❓ Dependency-Gate plus langchain4j 1.25, ❓ `ZU_LANG` für `docs-linter.md` / `po-agent-jon.md`.
3. Kein offener Build-, Test- oder Scope-Rest auf dem Branch.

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
