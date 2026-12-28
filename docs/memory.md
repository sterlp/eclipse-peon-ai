# Open Ends / Memory — Session-Zwischenstand

> Aktueller Stand, kein Protokoll. Merge, Squash, Tag und Release sind Pauls Schritte — Jon rührt
> main nicht an (memory-Regel vom 28.12.).

## Stand 2026-12-28 (Nachmittag)

- `origin/main = 4d2f63ef` enthält den MCP-Squash `90704118` und zwei Docs-Commits. Der Build ist in
  CI rot, und Pauls Tag `2.20.7` auf diesem Commit ist fehlgeschlagen — es gibt kein Release dafür.
- Der rote Test ist nicht neu gebaut, sondern überstreng: `McpOAuthLoginTest` zählt mit einem
  globalen `Platform.addLogListener` JEDEN Log-Eintrag im Zeitfenster. Der legitime Error-Log kommt
  vom Eclipse-Job-Framework unter `org.eclipse.core.runtime`, nicht unter unserem Bundle — ein
  Framework-Filter auf `PeonConstants.PLUGIN_ID` würde den einzigen richtigen Eintrag selbst
  wegfiltern.
- Zeitlinie gemessen: `da9d20bc` grün, `e6fb890f` bis `90704118` rot, bei unverändertem
  `McpConnectionService.java` und unverändertem Test. Also Flaky, nicht umschießen.
- Ursache lokal gemessen: der Refresh-Job plant sich nach jedem Lauf neu (30 s) und überlebt
  Testgrenzen, wenn niemand `disconnect()` aufruft; in der vollen Suite wurde genau eine Grenze mit
  einem schlafenden Fremd-Timer erwischt. Lokal wurde nie ein zweiter Eintrag gezählt (5 Läufe).
- Fix auf `fix/ci-mcp-refresh-log`, zwei Commits, nur Testdateien: (1) jeder Zähl-Assert nennt im
  Fehlerfall alle eingefangenen Einträge mit Bundle, Severity, Throwable und erste Zeile plus die
  Job-Identitäten; (2) `@Before`/`@After` canceln offene Refresh-Timer bounded, und
  `runJob` wartet auf das konkrete Job-Objekt statt auf irgendeinen Job desselben Namens.
- Lokal: `McpOAuthLoginTest` 45/0, `McpConnectionServiceTest` 52/0, volle Suite zweimal 611/611.
  Der Workflow läuft nur bei Push auf main oder bei PR — ein Branch-Push erzeugt keinen Lauf, der
  Beweis fehlt also noch.

## Nächste Schritte

1. Paul: PR für `fix/ci-mcp-refresh-log` öffnen (oder den Branch selbst pushen lassen), damit CI den
   Zeugen liefert. Danach Squash auf main, Tag neu setzen — `2.20.7` ist verbrannt.
2. Pauls eigener Zweig `agent-memory-button` hat denselben roten Lauf; er zieht den Fix mit dem
   Squash ein.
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
