# Open Ends / Memory — Session-Zwischenstand

> Aktueller Stand, kein Protokoll. Release, Version bump und jeder Merge auf main sind Pauls
> Schritte — auch wenn er einen Merge anstößt, fragt Jon vorher, ob er squashen soll.

## Stand 2026-12-28 (Ende)

- `origin/main = 78f884f9`: `90704118` ist ein von Jon ausgeführter Squash-Merge aus `bug/192`
  (MCP-Fehler im Chat, leere Protokollversion, Toggle/Save-Trennung, OAuth-401, Model-Combo macOS),
  plus Jons memory.md-Commit. Paul wollte vorher smoke testen — die squash-Freigabe hatte er Jon
  mündlich gegeben, Jon hatte nicht nachgeschaltet, ob er oder Paul squashen soll. main ist NICHT
  freigegeben; Rücknahme steht zur Entscheidung (Paul).
- `bug/192` existiert lokal und remote weiter (15 Commits, damit恢复 der Squash-Inhalt lesbar bleibt).
  PR #194 ist offen; ein lokaler Squash zeigt GitHub kein „Merged".
- Gates beim Merge: `mvn clean verify` grün (Core 1970, Plugin 610 / 1 Maven-Skip),
  volle PDE-Suite 611/611 ignored 0.
- Release Notes: `CHANGELOG.md` Abschnitt `[Unreleased]`; Homepage `mcp-configuration.md` mitgezogen.
- Untracked im Arbeitsverzeichnis: Jons Phantomordner `Users/…` (`rm -rf Users`) und `peon-plan/*`
  (Arbeitsdateien, u. a. `dependency-gate-analysis.md`).

## Nächste Schritte

1. Paul: main — behalten und smoke testen, oder zurück auf `eb1cc321`; danach PR #194 und Branch.
2. Smoke-Pfad für den MCP-Fix: Preferences → AI Peon → Peon MCP configuration, Server mit leerer
   `Protocol Version` (Auto), Button Test — braucht im laufenden Eclipse das gebaute Core-Jar in
   `org.sterl.llmpeon/lib/llmpeon-core.jar`.
3. Entscheidungspunkte in [open-points.md](open-points.md): Closure-Gate statt Jar-Ausschluss und
   langchain4j-Ziellinie, zwei ⏳-Nachweise (R-MCP6), `Test run: null` (Pauls Test-Werkzeug),
   ❓ `ZU_LANG` für `docs-linter.md` / `po-agent-jon.md`.
4. Neuer Zyklus startet von main.

## Fallstricke

- MCP: leere Config NIEMALS als `""` an `DefaultMcpClient` — Übersetzung leer → null nur in
  `McpService` (ADR-0084); `McpServerConfig` behält `""` als Speicherform.
- MCP-Threading: Preference-I/O nur unter `preferenceWriteLock`, nie unter `transitionLock`;
  Netz/HTTP/Close außerhalb; UI-Callback direktes `asyncExec`, Installation im
  `AIChatView`-Konstruktor, `dispose()` meldet zuerst ab (ADR-0083).
- `mcp.md` hat kein `idPrefix`: keine UC-/R-Marker an Tests, keine nextIds-Nummern für MCP.
- Pauls Test-Werkzeug (`EclipseRunTestTool`, `TestObserver*`) nur lesen, nicht ändern.
- Build- und Testlauf-Regeln (Surefire als Ground Truth, `eclipseBuildProject` vor jedem Testlauf,
  Workspace-Version-Dialog) stehen im Skill `peon-build-test`.
- Plan-Datei, Status und Abnahme ausschließlich Jon.

## Ablagen

- [open-points.md](open-points.md) · [resolved-points.md](resolved-points.md) · [open-to-discuss.md](open-to-discuss.md)
- Modul-Indexen: [Core](../org.sterl.llmpeon.core/docs/index.md), [Plugin](../org.sterl.llmpeon/docs/index.md)
- AI-Review PR #194: `peon-plan/mcp-review.md` (untracked, beide Punkte abgearbeitet)
