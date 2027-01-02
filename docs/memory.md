# Open Ends / Memory — Session-Zwischenstand

> Aktueller Stand, kein Protokoll. Merge, Squash, Tag und Release sind Pauls Schritte — Jon rührt
> main nicht an (memory-Regel vom 28.12.); eine ausdrückliche Einzel-Freigabe davon gilt wörtlich und
> nur für diesen einen Zyklus. Fachliches steht in den Docs, nicht hier.

## Stand 2027-01-02 (Nummer 2) — #198 von Paul gestrichen, #199 in Arbeit

- Paul 02.01.: „aus dem issue 198 bist du raus → du machst weiter an 199". Den Compact-Umbau macht er
  selbst nicht („zu komplex", Kommentar `ToolLoopRequest.requestCompact`). Meine #198-Analyse war an
  zwei Stellen falsch und ist zurückgezogen: bei `FAILED_EMPTY` wird das Memory **nicht** geleert
  (`AgentCompaction.java:126-130` returnt vor `clear()`), es geht also nichts verloren — und ein
  Handover unter 100 Zeichen ist nach R-CC-22 ausdrücklich kein Handover. `CompactHandoverLossTest`
  damit hinfällig (Test 3 assertioniert gegen R-CC-18.5 ✅).
- Am 02.01. um 13:38 ändert Paul im Arbeitsbaum am Compact-Code (`CompactConstants`,
  `HandleToolLoopCompactComponent`, `ToolLoopRequest`, `ToolService`, `CompactSessionTool`).
  `ToolService.COMPACT_HINT` ist dabei entfernt, wird aber in `HandleToolLoopCompactComponent.java:177`
  und `:183` noch benutzt → core compiliert gerade nicht. Heißt für jeden Build von mir: rote
  Kern-Tests aus Pauls Bereich, nicht aus #199. Diese Dateien rühre ich nicht an und commite sie nicht.
- #199 ist gebaut und nachgearbeitet, wartet auf Pauls Review: der dedupKey des Plugin-Memory-Blocks ist
  eine mitgeführte gezählte Revision statt eines Content-Hashs — R1 in `context-architecture.md`
  (vier BDD-Szenarien) und [ADR-0090](adr/0090-memory-block-traegt-gezaehlte-revision.md). Pauls erste
  Formel „Anzahl der Einträge" ist nach dem Review verworfen (remove + add = gleiche Anzahl, falsche
  Nummer 2) und steht als verworfene Variante im ADR.
  Commits auf `fix/198-199-compact-and-memory-context`: `d7d918ad` (erster Slice), `97bbe80e` +
  `e4a1f581` (Docs), `7622f983` (Nacharbeit: `REVISION_KEY` in den Preferences, `saveStructure()` als
  einziger Zählpunkt — `memoryAdd`, `removeAt`, `memoryReset`; `memoryReplace` zählt nicht).
  Stand: Plugin-Suite 701/701, Lint 49 = Baseline, keine UC-Marker (R1-Doc hat kein `idPrefix`).
  Nicht gepusht, nicht gemerged — mergen ist Pauls Schritt.
- Rauchtest für Paul: einen Eintrag umformulieren → nächster Turn ohne neuen Memory-Block; danach einen
  hinzufügen → Block kommt wieder. Kern-Beweis im Test `dedupKey_changesWhenARemovedNumberIsRefilled`
  (auf `d7d918ad` rot).
  ⏳-Annahme von Jon: der Fingerabdruck im Key (siehe open-points.md) — Paul kann mit einem Wort
  zurück auf „nur Anzahl". Kein Konflikt mit `memory-tool.md` R-MEM-4 ✅: die Regel gehört dem
  Core-Gedächtnis und bleibt unverändert; UC-MEM-3 (change back wird gesendet) wäre mit der
  Mengenregel nicht erfüllbar, deshalb gilt #199 nur für das Plugin-Werkzeug.
- Gebaut auf dem bestehenden Zweig (Paul 02.01.: „meine änderungen gerne auf dem branch mit committen,
  sonst ignorieren"): seine Compact-Dateien sind unberührt und uncommittet geblieben, ebenso
  `test_project/.classpath` (nie committen) und die ungetrackte `CompactHandoverLossTest` (#198,
  Schicksal offen). Core-Suite in diesem Zyklus nicht gelaufen — Beweispfad war das Plugin-Modul, und
  Pauls Umbau stellt den Core-Test-Compile laufend an und aus.

## Stand 2027-01-02 (später) — Loopback-Port-Naht gebaut, beide Zweige auf main

- Pauls Auftrag „wenn alles fertig und von dir abgenommen ist: squash merge mit cycle-close-206 auf
  main und push" ist ausgeführt: der Port-Zyklus und der Docs-Cycle-Close als zwei saubere Commits,
  beide Zweige danach lokal und remote weg.
- Ursache des CI-Rots war nie das Produkt: der feste Fallback-Port `33418` bleibt Produktentscheidung,
  nur der Test hat ihn gebunden. Die Naht ist `McpLoginJob.Receivers.open(int, Duration)` (Produktion
  `LoopbackReceiver::new`); der Test bindet Port 0 und beweist die erbetene Nummer `[0, 33418]`. Ein
  Satz dazu steht bei den Entscheidungen in `org.sterl.llmpeon.core/docs/mcp-architektur.md`;
  `mcp.md` nennt den Port nicht und brauchte kein Edit.
- Plugin-Suite 696 / 0 / 0 — Baseline und Endlauf je als eigener JUnit-History-Lauf belegt; Lint mit
  Test-Wurzeln unverändert 49 Altfindings, keine neuen Marker.
- Offen bleibt der ❓-Punkt im Loopback-Punkt von [open-points.md](open-points.md): zwei gleichzeitige
  Fallback-Logins oder eine Entwickler-Instanz auf dem Port. Die Naht ändert daran nichts.

## Stand 2027-01-02 — Lösch-Slice ist auf main, Docs nachgezogen

- `14537c6c` (#206) trägt beide Slices: Löschfähigkeit mit Blocker-Meldung, Link-Ehrlichkeit,
  Lösch-Untergrenze, Auflösungs-Hinweis und Scope-Diagnose. Marker sind geflippt: R-SH-2, UC-SH-1,
  R-SH-3, UC-SH-2, R-SH-4, UC-SH-3, E5 und `diskDeleteFile`, R-WN-6, UC-WN-6, R-WN-7, UC-WN-7 ✅.
  R-SH-1 bleibt ❌ — die Capabilitätsliste wird Fähigkeit für Fähigkeit gezogen, nicht per Großputz.
- CHANGELOG: `## [2.22.0] - 02.01.2027` (englisch, 3 Added + 5 Fixed, nur was der Nutzer merkt). Eine
  leere `[Unreleased]`-Sektion wird nicht geführt — sie kommt mit dem nächsten offenen Punkt.
- Zahlen des Zyklus: core 2016 / 0 / 19, plugin 696 / 0 / 0. Lint mit Test-Wurzeln 49 Altfindings,
  docs-only 4 (`UC-WPV-1..4`).

## Nächste Schritte

1. Paul: Version und Tag für den Release-Zug; `timeout-minutes` am CI-Job setzt er selbst.
2. Story „UserContext pro Tab" (#205): drei offene Kanten vor der Planung — Startprojekt eines neuen
   Tabs, Kontext eines Tabs mit laufendem Turn, Bedeutung des Pins pro Tab. Das Arch-Doc
   `chat-tabs-architektur.md` ist noch auf der Fenster-Version und muss mit.
3. `feature-after-main`: Closure-Gate statt Jar-Ausschluss und langchain4j-Bump.
4. R-SC-2 / core R-LANE-4 (geteilter MCP-Satz pro Fenster) als eigener Zyklus.
5. R-PI7 in `docs/pipeline.md` bleibt ❌: Beweis braucht den PR-Lauf aus `ci/artifact-retention`.
6. O-MEM-1 (core `MemoryStore`): Dialog-Naht `read`/`forget(slot)` bleibt unverändert; dorthin gehört
   auch der geteilte `AbstractTool.monitor`-Fall.
7. Paul offen: ❓ `eclipseDeleteResource("/projekt")` (ganze Basis löschen?), #198-Fix-Optionen,
   `docs/pull_request_template.md` (ob sie ins Repo kommt).
8. Aufräumen, jeweils eigener kleiner Zyklus: `docs-linter.md` (1129 Zeilen) und `po-agent-jon.md`
   (1007) teilen; open-points.md (850) zurück in die Feature-Docs; die Projekt-Skills enthalten noch
   deutsche Passagen (Sprache: Skills und Code englisch).

## Fallstricke

- Ein Test, der einen festen Netzwerk-Port bindet, hängt an der Hafenbelegung des Läufers: Linux teilt
  Ephemeral-Ports ab 32768 ein, macOS erst ab 49152 — derselbe Test ist lokal immer grün. Gegenmittel
  ist eine Naht für die Portvergabe, nie ein Skip (Skip = verlorener Test).
- Der GitHub-Runner hat kein WebKitGTK: jeder Test, der einen echten `ChatSessionPanel` baut, braucht
  `SwtUi.assumeBrowserEngineAvailable()`. Ein neuer UI-Test außerhalb der bekannten Klassen läuft dort
  sonst in ERROR.
- Zwei Text-Quellen, die dasselbe versprechen (Produzent-Wortmeldung plus Matcher/Regex/Prompt-Text)
  brauchen einen Drift-Test gegeneinander; abgeschriebener Test-Text bleibt grün, während die
  Produktion driftet.
- Geteilter Zustand plus N Kopien ist derselbe Fehler in zwei Kleidern (Memory-Store ADR-0087,
  Projektbindung, Codegraph-Verbindung). Vor jeder neuen geteilten Instanz: wem gehört der Zustand,
  wer löst ihn beim Schließen? `ADR-0069` gilt weiter — nur der Owner schließt eine MCP-Verbindung,
  und zwar zuletzt.
- Restore arbeitet auf Verzeichnissen, nicht auf einer Tab-Liste: ein Tab ohne Nachricht hat kein
  Verzeichnis und ist beim nächsten Start weg (absichtlich, 🔒 30.12.).
- Ein UI-Wait im PDE-Test muss `display.readAndDispatch()` drainieren; `Thread.sleep`-Poll sieht
  Job-Updates nie. Die JUnit-History des Volllaufs erscheint erst beim nächsten Launch, und der
  Header `ignored="0"` bleibt auch bei `Assume`-Skips stehen — gezählt wird in `<skipped>`-Nodes.
- Überlappende `docRoots` (ein Thema plus sein Parent) melden jede ID falsch als `DOPPELT_DEFINIERT` —
  das ist der Aufruf, nicht die Docs. Docs-Root für `nextIds`/Lint ist die Repo-Wurzel.
- Jeder PDE-/Maven-Lauf schreibt `test_project/.classpath` um — zurücksetzen, nie committen.
  `peon-plan/**` nie committen. Fremd veränderte Dateien ungeklärt lassen und melden
  (`.agents/skills/competitor-tool-audit/SKILL.md`).

## Ablagen

- [open-points.md](open-points.md) · [resolved-points.md](resolved-points.md) · [open-to-discuss.md](open-to-discuss.md)
- Modul-Indexen: [Core](../org.sterl.llmpeon.core/docs/index.md), [Plugin](../org.sterl.llmpeon/docs/index.md),
  Theme [tabs/index.md](../org.sterl.llmpeon/docs/tabs/index.md)
- Arbeitsdateien (untracked): `peon-plan/shared-functions-sweep.md` (Doppeltaten-Jagd, R-SH-1 ist offen)
  und `peon-plan/archive/` — erledigte Pläne, Notizen und Research.
