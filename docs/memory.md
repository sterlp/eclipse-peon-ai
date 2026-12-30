# Open Ends / Memory — Session-Zwischenstand

> Aktueller Stand, kein Protokoll. Merge, Squash, Tag und Release sind Pauls Schritte — Jon rührt
> main nicht an (memory-Regel vom 28.12.).

## Stand 2026-12-30 mittags — Tab-Zyklus gebaut und Review abgearbeitet, wartet auf Pauls Smoke

- Branch `fix/chat-tabs-agent-memory-restore`, HEAD `eb159758`, gepusht. main bleibt compile-rot
  (Paul: fix forward), Tag `2.21.0` = `8b307b1f` ohne Tabs. **Pauls Icon-Commit `1d6e3e32` sitzt jetzt
  auf dem Branch** und wird beim Squash mitgenommen — Rebase auf `c9e3ffef` wäre seine Entscheidung.
- Gebaut (je Inkrement grün, Dev, Commits auf dem Branch): Ink 1/2/3 (`561fd14f`, `30a600eb`,
  `aac1029e`, `037ad806`) · Ink 3b `b60b8451` (R-SC-1 Fenster-Besitz über `ChatWindowServices`) ·
  Ink 4 `e2358c4a` (R-TABS-10 Toolbar) · Ink 4b `773bcb3d` (`ChatViewRoute`, Fokus) · Ink 6 `f1024933`
  (`McpProblemReporter`) · **N1 `d6a5ee2a`** (Nacharbeit Review: dritter Repaint-Zweig getestet,
  falscher `// UC-SC-2`-Marker entfernt, MCP-Meldung auf einer Produzenten-Vorlage mit Drift-Test,
  Kein-Server-Klausel direkt getestet, Teardown-Sichtbarkeit im Error-Log).
- Review genau einmal (CONCERNS, 5 Befunde) — alle in N1, danach Vollsuite **684/684 F0 E0 S0**,
  `lintDocsAndTests UC-(TABS|AMD|SC)-\d+` = 0 Befunde. Plan archiviert
  (`peon-plan/archive/2026-12-30-11-59-done.md`).
- **Statusmarker**: R-SC-1 ✅ (Docs-Commit `eb159758`). Alles andere bleibt 🚧, bis Pauls Smoke die
  Funde selbst bestätigt (R-TABS-4, -7, -9, -10, -11, -12); R-SC-2 bleibt ❌ geparkt (= core R-LANE-4).
- Docs-Thema `tabs/` ist komplett: Karte `tabs/index.md`, `chat-tabs.md`, `chat-tabs-architektur.md`,
  `shared-connections.md`; alle Verweise nachgezogen.

## Nächste Schritte

1. **Blocker für die Freigabe der Tabs (Paul, 30.12. zweiter Smoke):** gehört das Projekt zum Fenster
   oder zum Tab? Gemessen und belegt in
   [open-points.md](open-points.md) (2026-12-30, „Pauls zweiter Smoke") und in
   [chat-tabs.md](../org.sterl.llmpeon/docs/tabs/chat-tabs.md) Open: R-TABS-2 sagt Fenster, Pauls
   Erwartung sagt Tab. Beide Projekt-Funde sind dieselbe Wurzel, kein Einzelfehler. Jons Rat:
   2.21.1 mit den Crash- und Meldereparaturen freigeben, „Projekt pro Tab" als eigene Story direkt
   danach — die Änderung betrifft Kontext-Besitz, Pin, Codegraph-Halter und MCP-Satz zugleich.
   Ebenfalls aufgenommen und nicht gebaut: graue Label (Agenten im Jon-Mode, Codegraph-Icon) und grauer
   Grund hinter dem Token-Text — beides erst messen.
2. Nach dem Smoke: gefundene Regeln auf ✅ ziehen, `CHANGELOG.md` für `2.21.1` gegenlesen,
   Branch löschen (Paul squashet, memory #80/#82).
3. Nach dem Release, als Nächstes gebaut (Paul 30.12., Docs schon geschrieben):
   [shared-capabilities.md](../org.sterl.llmpeon.core/docs/shared-capabilities.md) R-SH-1/R-SH-2 — eine
   Löschfähigkeit im `shared`-Package, die ihre Reste nennt; Verbraucher: `ChatTabbedPane:373`,
   `diskDeleteFile`, drei Test-Helfer. Zwei echte Fehler stecken darin: `DiskFileWriteTool:97` schließt
   den `Files.walk`-Handle nie, und das Werkzeug meldet „Deleted" obwohl Einträge geblieben sind.
   Capabilitätsliste ist jetzt in `AGENTS.md` verlinkt. Eigener Branch von main.
4. `feature-after-main`: Closure-Gate statt Jar-Ausschluss und langchain4j-Bump
   (`peon-plan/dependency-gate-analysis.md`, untracked).
5. R-SC-2 / core R-LANE-4 (geteilter MCP-Satz pro Fenster) als eigener Zyklus — Arch-Doc beantwortet
   vorher die Projektbindungs-Frage.
6. R-PI7 in `docs/pipeline.md` bleibt ❌: Beweis braucht den PR-Lauf aus `ci/artifact-retention`.
7. O-MEM-1 (core `MemoryStore`): Dialog-Naht `read`/`forget(slot)` muss unverändert bleiben; dort gehört
   auch der geteilte `AbstractTool.monitor`-Fall hin (open-points ❓).

## Fallstricke

- Eine Exception aus einem SWT-`DisposeListener` läuft in den Display-Handler des WindowBuilders und
  berührt unseren Frame nie: ein `catch` an der Teardown-Stelle firet nicht, die Mutation ist ein
  äquivalenter Mutant. Guard-vs-catch ist im PDE-Harness nicht entscheidbar (gemessen 30.12., ⏳ in
  open-points) — die Regel hält dort die Codestelle.
- Zwei Text-Quellen, die dasselbe versprechen (Produzent-Wortmeldung + Matcher/Regex/Prompt-Text)
  brauchen einen Drift-Test gegeneinander; abgeschrieben Test-Text ist grün, während die Produktion
  driften kann. Restfall: `McpConnectionServiceTest:1787-1800` (⏳).
- Geteilter Zustand plus N Kopien ist derselbe Fehler in zwei Kleidern: Memory-Store (ADR-0087),
  Projektbindung, Codegraph-Verbindung. Vor jeder neuen geteilten Instanz fragen: wem gehört der
  Zustand, und wer löst ihn beim Schließen wieder?
- `ADR-0069` gilt weiter: nur der Owner schließt eine MCP-Verbindung, und zwar zuletzt. Ein Tab, der
  `disconnect()` statt `detach()` ruft, killt die Verbindung der anderen Tabs.
- Ein UI-Wait im PDE-Test muss `display.readAndDispatch()` drainieren — `Thread.sleep`-Poll sieht
  Job-Updates nie (Skill `peon-build-test`). Die JUnit-History des Volllaufs erscheint erst beim
  nächsten Launch.
- Restore arbeitet auf Verzeichnissen, nicht auf einer Tab-Liste: ein Tab ohne Nachricht hat kein
  Verzeichnis und ist beim nächsten Start weg (`LaneStore.writeLabel` ohne `createDirectories`).
- `nextIds` reserviert nichts; IDs ziehen → sofort in EINEM Schreibvorgang schreiben. Präfix `SC` belegt
  bis R-SC-2/UC-SC-2, `TABS` bis R-TABS-12/UC-TABS-14. Überlappende `docRoots` (`tabs` plus Parent)
  melden jede ID falsch als `DOPPELT_DEFINIERT` — das ist der Aufruf, nicht die Docs. Docs-Root für
  `nextIds`/Lint ist die Repo-Wurzel, `docRoots` relativ dazu.
- `eclipse*`-Tools brauchen `/llmpeon-parent/...`; Disk-Pfade → `disk*`-Tools. Jon schreibt keine
  Nicht-Doc-Dateien (Icons/Code immer über Dev, Plan-Datei über Plan-Agent).
- Jeder PDE-/Maven-Lauf schreibt `test_project/.classpath` um — zurücksetzen, nie committen.
  `peon-plan/**` nie committen. Fremd veränderte Dateien ungeklärt lassen und melden:
  `.agents/skills/competitor-tool-audit/SKILL.md`, `docs/pull_request_template.md`.

## Ablagen

- [open-points.md](open-points.md) · [resolved-points.md](resolved-points.md) · [open-to-discuss.md](open-to-discuss.md)
- Modul-Indexen: [Core](../org.sterl.llmpeon.core/docs/index.md), [Plugin](../org.sterl.llmpeon/docs/index.md),
  Theme [tabs/index.md](../org.sterl.llmpeon/docs/tabs/index.md)
- Arbeitsdateien (untracked): `peon-plan/archive/2026-12-30-11-59-done.md`,
  `peon-plan/chat-tabs-smoke-defects.md`, `peon-plan/token-header-background.md`,
  `peon-plan/dependency-gate-analysis.md`, `peon-plan/old-design-multiple-tabs-paul-and-jon.md`,
  `peon-plan/pr-195-multi-chat-tabs.md`, `peon-plan/pr-196-agent-memory.md`, `peon-plan/mcp-review.md`
