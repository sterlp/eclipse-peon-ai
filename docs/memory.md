# Open Ends / Memory — Session-Zwischenstand

> Aktueller Stand, kein Protokoll. Merge, Squash, Tag und Release sind Pauls Schritte — Jon rührt
> main nicht an (memory-Regel vom 28.12.).

## Stand 2026-12-30 abends — Shared-Löschfähigkeit gebaut, Warteliste: zwei Smokes

- Branch `feature/shared-delete-capability` (Base main `1c35772a`), Commits `a14b8b25` (Fähigkeit) ·
  Docs-Commits · `2734c422` (Verbraucher) · `66952bdf` (Helfer, CHANGELOG `## [Unreleased]`, Skill) ·
  `2c254e3e` (Nacharbeit nach Review). Gates: Core 1998/0F, PDE 686/0F, Lint 49 Befunde = Baseline.
  R-SH-2 ✅, UC-SH-1 ✅ (beidseitig Marker), R-SH-1 bleibt ❌ — die Liste wird weiter umgangen.
- Review war REJECTED (3 BUG), alle nachgearbeitet: Wurf der Fähigkeit hätte in `closeTab` ein
  `CTabItem` hinterlassen; Walk-Fehler ohne Test und kam als `UncheckedIOException` durch die eigene
  Meldung; Read-only-Erholung hätte auf Windows die Rechte eines blockierten Verzeichnisses gesenkt.
  Lehrensatz für Pläne: ein neuer Wurf einer geteilten Fähigkeit braucht den Consumer-Pfad mit.
- Zwei Zweige schweben, beide mit Docs: `fix/header-surface-and-icon-themes` (graue Kopf-Fläche,
  Icon-Paare, wartet auf Pauls Smoke) und dieser. `CHANGELOG.md` und `shared-capabilities.md` gibt es auf
  beiden in verschiedener Fassung — beim zweiten Squashkonflikt ist die neuere Seite richtig.
- #198 ist analysiert und liegt als `peon-plan/issue-198-compact-truncated-args.md`; Fix-Vorschlag kommt,
  nachdem beide Smokes durch sind. Reproduktion im Core mit Stub ist machbar und soll vor jedem Fix der
  Beweis sein.


## Stand 2026-12-30 nachmittags — CI grün, Statusmarker gesetzt, Tabs warten nur noch auf Pauls Squash

- Branch `fix/chat-tabs-agent-memory-restore`, PR #200 (gegen main). Letzter Stand: `1057ddf0`
  (Browser-Engine-Skip in Tests) auf `cbf8f2be` (Docs) — gepusht. PR-Lauf `52754434674` = success.
  main bleibt compile-rot (Paul: fix forward), Tag `2.21.0` = `8b307b1f` ohne Tabs. Pauls
  Icon-Commit `1d6e3e32` sitzt auf dem Branch und wird beim Squash mitgenommen.
- Gebaut im Zyklus: Ink 1/2/3/3b/4/4b/6 + Review-Nacharbeit N1 `d6a5ee2a` (Review genau einmal,
  CONCERNS, fünf Befunde — alle in N1). Dazu `1057ddf0`: `SwtUi.assumeBrowserEngineAvailable()`
  prüft einmal pro JVM per `new Browser(...)`; ohne Engine (Runner ohne WebKitGTK) überspringen die
  19 Panel-Tests mit benanntem Grund statt ERROR, lokal laufen alle weiter. Skip-Pfad durch
  simulierte Engine-Meldung bewiesen; `SwtUi.ui()` gibt eine JUnit-Assumption aus dem UI-Hop
  unverändert zurück (sonst wäre der Skip als ERROR angekommen).
- Statusmarker nach Pauls zweitem Smoke (bestanden): R-TABS-4, -7, -8, -9, -10, -11, -12 ✅,
  R-SC-1 ✅. R-TABS-2 zurück auf 🚧 — sein Fenster-Besitz ist überholt, siehe nächsten Punkt.
  `lintDocsAndTests UC-(TABS|AMD|SC)-\d+` = 0 Befunde (vor und nach den Flips).
- Fachentscheidung Paul 30.12.: der UserContext gehört dem Tab, nicht dem Fenster — einer pro Tab,
  nur der aktive Tab reagiert auf Workspace-Events, ein inaktiver Tab friert ein. Aufgenommen als
  🔒 in [chat-tabs.md](../org.sterl.llmpeon/docs/tabs/chat-tabs.md) Open, bewusst nicht gebaut;
  R-TABS-11 behält seinen Kern, UC-TABS-1 (letzte Zeile) und R-SC-1 werden bei der Story mitgezogen.
- CI-Frage geklärt und dokumentiert: Weg B gebaut, Weg A („WebKitGTK in den Runner") nach Pauls
  Einwand verworfen — die Tests lesen nichts aus dem Browser, A hätte nur die Umgebung gestellt.
  Nachfolger stehen in [open-points.md](open-points.md): Seam fürs Chat-Widget (elf Methoden) und
  die Produktregel „keine Browser-Engine → lesbare Meldung statt kaputter View".

## Tickets zum Tab-Thema (GitHub, 30.12. — Paul hat sie angelegt, Jon aus den Docs ergänzt)

- Eltern-Feature #190 (In review, vier Sub-Issues): #205 UserContext pro Tab (= die 🔒-Entscheidung
  im Doc, noch nicht gebaut), #204 Pin mit dem Tab speichern, #202 Codegraph pro Tab-Projekt,
  #203 geteilter MCP-Satz (= R-SC-2, geparkt). Bau-Reihenfolge-Vorschlag von Jon: 205 → dann 202 und
  204 darauf, 203 unabhängig.
- README hat einen Abschnitt „Chat tabs are beta" mit den bekannten Grenzen und den Ticket-Links;
  Tabs gelten erst mit `3.0.0` als fertig. Sprache: Skills und Code englisch, docs deutsch
  (Paul 30.12., memory-Regel) — die Projekt-Skills enthalten noch deutsche Passagen, Übersetzung ist
  ein eigener kleiner Auftrag.

## Nächste Schritte

1. Paul: Squash auf main + Tag `2.21.1`, Branch danach lokal und remote löschen (#80/#82).
   `CHANGELOG.md` 2.21.1 ist englisch und gegenlesen; die Zeile „workspace context stays shared" ist
   raus, weil sie das überholte Verhalten bewirbt.
2. Nach dem Release, als Nächstes gebaut (Docs schon geschrieben):
   [shared-capabilities.md](../org.sterl.llmpeon.core/docs/shared-capabilities.md) R-SH-1/R-SH-2 — eine
   Löschfähigkeit im `shared`-Package, die ihre Reste nennt; Verbraucher: `ChatTabbedPane:373`,
   `diskDeleteFile`, drei Test-Helfer. Zwei echte Fehler stecken darin: `DiskFileWriteTool:97` schließt
   den `Files.walk`-Handle nie, und das Werkzeug meldet „Deleted" obwohl Einträge geblieben sind.
   Eigener Branch von main.
3. Story „UserContext pro Tab" (vorher drei offene Kanten klären, stehen im Doc: Startprojekt eines
   neuen Tabs, Kontext eines Tabs mit laufendem Turn, Bedeutung des Pins pro Tab) — Arch-Doc
   `chat-tabs-architektur.md` ist noch auf der Fenster-Version und muss mit.
4. `feature-after-main`: Closure-Gate statt Jar-Ausschluss und langchain4j-Bump
   (`peon-plan/dependency-gate-analysis.md`, untracked).
5. R-SC-2 / core R-LANE-4 (geteilter MCP-Satz pro Fenster) als eigener Zyklus.
6. R-PI7 in `docs/pipeline.md` bleibt ❌: Beweis braucht den PR-Lauf aus `ci/artifact-retention`.
7. O-MEM-1 (core `MemoryStore`): Dialog-Naht `read`/`forget(slot)` muss unverändert bleiben; dort gehört
   auch der geteilte `AbstractTool.monitor`-Fall hin (open-points ❓).
8. Paul will Feedback zu `docs/pull_request_template.md` — vier Punkte sind eingetragen
   (UC-Marker am Test, keine Beweise im Doc, ✅ setzt nur der PO, englisches CHANGELOG + Branch von
   main). Datei ist noch untracked; er entscheidet, ob sie ins Repo kommt.

## Fallstricke

- Der GitHub-Runner hat kein WebKitGTK: jeder Test, der einen echten `ChatSessionPanel` baut, braucht
  den Engine-Skip. Ein neuer UI-Test, der das Panel außerhalb der vier bekannten Klassen baut, läuft
  dort sonst in ERROR — `SwtUi.assumeBrowserEngineAvailable()` ist die einzige Stelle, die das weiß.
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
  nächsten Launch, und der Header `ignored="0"` bleibt stehen, auch wenn `Assume`-Skips da sind —
  gezählt wird in den `<skipped>`-Nodes.
- Restore arbeitet auf Verzeichnissen, nicht auf einer Tab-Liste: ein Tab ohne Nachricht hat kein
  Verzeichnis und ist beim nächsten Start weg (absichtlich, 🔒 30.12.).
- `nextIds` reserviert nichts; IDs ziehen → sofort in EINEM Schreibvorgang schreiben. Präfix `SC` belegt
  bis R-SC-2/UC-SC-2, `TABS` bis R-TABS-12/UC-TABS-14. Überlappende `docRoots` (`tabs` plus Parent)
  melden jede ID falsch als `DOPPELT_DEFINIERT` — das ist der Aufruf, nicht die Docs. Docs-Root für
  `nextIds`/Lint ist die Repo-Wurzel, `docRoots` relativ dazu.
- `eclipse*`-Tools brauchen `/llmpeon-parent/...`; Disk-Pfade → `disk*`-Tools. Jon schreibt keine
  Nicht-Doc-Dateien (Icons/Code immer über Dev, Plan-Datei über Plan-Agent).
- Jeder PDE-/Maven-Lauf schreibt `test_project/.classpath` um — zurücksetzen, nie committen.
  `peon-plan/**` nie committen. Fremd veränderte Dateien ungeklärt lassen und melden:
  `.agents/skills/competitor-tool-audit/SKILL.md`.

## Ablagen

- [open-points.md](open-points.md) · [resolved-points.md](resolved-points.md) · [open-to-discuss.md](open-to-discuss.md)
- Modul-Indexen: [Core](../org.sterl.llmpeon.core/docs/index.md), [Plugin](../org.sterl.llmpeon/docs/index.md),
  Theme [tabs/index.md](../org.sterl.llmpeon/docs/tabs/index.md)
- Arbeitsdateien (untracked): `peon-plan/archive/`, `peon-plan/chat-tabs-smoke-defects.md`,
  `peon-plan/token-header-background.md`, `peon-plan/dependency-gate-analysis.md`,
  `peon-plan/browser-engine-skip-task.md`, `peon-plan/old-design-multiple-tabs-paul-and-jon.md`,
  `peon-plan/pr-195-multi-chat-tabs.md`, `peon-plan/pr-196-agent-memory.md`, `peon-plan/mcp-review.md`
