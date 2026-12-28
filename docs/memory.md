# Open Ends / Memory — Session-Zwischenstand

> Aktueller Stand, kein Protokoll. Merge, Squash, Tag und Release sind Pauls Schritte — Jon rührt
> main nicht an (memory-Regel vom 28.12.).

## Stand 2026-12-28 (Abend) — main ist wieder grün

- `origin/main = 9bda7ae7`: Squash aus `fix/ci-mcp-refresh-log` (nur Testdateien und Docs,
  kein Produktionspfad), CI-Lauf completed/success. Damit enthält main den MCP-Zyklus
  (`90704118`) und den Test-Fix.
- Pauls Tag `2.20.7` steht auf dem roten `4d2f63ef` und der Release-Lauf ist fehlgeschlagen —
  es gibt kein Artefakt dafür. Neuer Tag auf `9bda7ae7` ist Pauls Schritt.
- Was der Fix tut: die drei zahlenden Asserts nennen im Fehlerfall jeden eingefangenen
  Platform-Eintrag (Bundle, Severity, Throwable, erste Zeile) samt Job-Identitäten, die
  @Before/@After canceln offene Refresh-Timer bounded, und `runJob` wartet auf das konkrete
  Job-Objekt. Erwartung unverändert 1 / 0 / 1.
- Beweis-Regel für CI-only-Flakes: `maven.yml` läuft nur bei Push auf main oder bei PR gegen main —
  ein Branch-Push erzeugt keinen Lauf. Ohne PR gibt es also keinen CI-Beweis, nur die lokale Messung.
- Pauls eigener Zweig `agent-memory-button` war zuletzt aus demselben Grund rot; er zieht den Fix mit
  dem nächsten Squash von main ein.

## Nächste Schritte

1. Paul: neuer Tag auf `9bda7ae7` und Release — `2.20.7` ist verbrannt.
2. Pauls Zweig `agent-memory-button` auf main heben, dann läuft auch sein PR wieder grün.
3. feature-after-main: Closure-Gate statt Jar-Ausschluss und langchain4j-Bump. Entscheidung
   gefallen (Paul 28.12.: machen), Reihenfolge nach dem grünen main. Messung und Begründung
   (Arbeitsdatei, untracked): `peon-plan/dependency-gate-analysis.md`.
4. Entscheidungspunkte in [open-points.md](open-points.md): zwei ⏳-Nachweise (R-MCP6),
   `Test run: null` (Pauls Test-Werkzeug), ❓ `ZU_LANG` für `docs-linter.md` / `po-agent-jon.md`.

## Fallstricke

- MCP: leere Config NIEMALS als `""` an `DefaultMcpClient` — leer → null nur in `McpService`
  (ADR-0084); `McpServerConfig` behält `""` als Speicherform.
- MCP-Threading: Preference-I/O nur unter `preferenceWriteLock`, nie unter `transitionLock`;
  Netz/HTTP/Close außerhalb; UI-Callback direktes `asyncExec`, Installation im
  `AIChatView`-Konstruktor, `dispose()` meldet zuerst ab (ADR-0083).
- Test-Log-Zähler: `Platform.addLogListener` ist global und kennt keine Testgrenze. Wer zählt, braucht
  einen Zeugen im Assert und muss offene Jobs der Vortests canceln; der Error-Log eines fehl-
  geschlagenen Jobs erscheint unter `org.eclipse.core.runtime`.
- `mcp.md` hat kein `idPrefix`: keine UC-/R-Marker an Tests, keine nextIds-Nummern für MCP.
- Pauls Test-Werkzeug (`EclipseRunTestTool`, `TestObserver*`) nur lesen, nicht ändern.
- Jeder PDE-Testlauf schreibt `test_project/.classpath` auf die macOS-JRE-Auflösung um — zurücksetzen,
  nie committen.
- Build- und Testlauf-Regeln (Surefire als Ground Truth, `eclipseBuildProject` vor jedem Testlauf,
  Workspace-Version-Dialog) stehen im Skill `peon-build-test`.
- Plan-Datei, Status und Abnahme ausschließlich Jon.

## Ablagen

- [open-points.md](open-points.md) · [resolved-points.md](resolved-points.md) · [open-to-discuss.md](open-to-discuss.md)
- Modul-Indexen: [Core](../org.sterl.llmpeon.core/docs/index.md), [Plugin](../org.sterl.llmpeon/docs/index.md)
- AI-Review PR #194: `peon-plan/mcp-review.md` (untracked, beide Punkte abgearbeitet)
