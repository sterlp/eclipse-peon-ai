# Open Ends / Memory — Session-Zwischenstand

> Zwischenstand, kein Protokoll: Erledigtes fliegt raus. Commit, Merge und Release macht Paul.


## Stand 2026-12-22 — R-CC-22 Agent-Handover gebaut (Branch `aifactory`, nicht gepusht)

- ✅ R-CC-22 (UC-CC-5..9): Hint 92 %, `compactSession(handover)` ersetzt die History, genau eine Nachricht.
  Code `bd23a653` `c7d7a780` `1f83ac98` `d2873eaf` `6e3805b5`, Docs/Homepage/CHANGELOG `5b07e9ed`.
  Gates Core 1909/0, Tycho 531/0/2. Review REJECTED (B1 Urgent-Block verloren) → Nacharbeit, Diff geprüft.
- NICHT committet: Prompts `doc-method.md`, `po.md`, `dev-build-loop.md` (preserve→handover) — Paul fragen, wer committet.
- 2026-12-23 CHANGELOG nach Tags geschnitten: `[2.20.5] - unreleased` (R-CC-22, Jon Widerspruch/Diskussionsmodus),
  `[2.20.4]` (Plan-Architektur-Inkrement), `[2.20.3]` (#189) — nicht committet, zusammen mit den Prompts.
- Offen: 2–3 echte Compacts mitschneiden (handover vs. Compressor-Zusammenfassung vergleichen), Plugin-Build für Paul.
- Review-LOW übersprungen: L4 (Komponenten-Tests in `CompactSessionToolTest`), L6 (AC6-Testname).


## Stand 2026-12-19 (vormittag) — Frage-Widget auf Chat-Basis, PoC gebaut, Sichtprüfung offen

- Pauls Richtung: das Frage-Widget soll auf **derselben Basis** stehen wie die Chat-Eingabe — gleiche flache
  Icon-Säule rechts (Go = Antwort, Stop-Icon = Abbruch, kein Mikro), Antwortknopf und Stift **gleich hoch**
  und **ohne Abstand** nebeneinander. Erst Plan, dann Plan-vs-Dev-Gegengutachten, dann PoC ohne neue Tests.
- Gebaut: `589493cd` auf `feature/askuser-button-look-and-feel` (Widget + Test-Suche über Tooltip), Suite
  531/0/0/0. Docs nicht angefasst, R-UI4/R-UI5 bleiben ❌ bis Paul sieht.
- HOTFIX danach (Paul: „erst hotfix, dann fix"): `a8fe1b2c`, `GridData.heightHint = 33` am Antwortknopf —
  Bounds waren gleich (32/32), gemalt 23 pt gegen 28 pt, weil Cocoa zwei Bezel-Arten malt. Nach dem Hint:
  29/29 pt, Weißabstand 8 → 4 pt, Pitch 37 → 38 px, Suite weiter 531/0.
- Wissen gesichert: Skill `peon-swt-measure-probe` um Bezel-Regel + Mess technique (`cacheDisplayInRect`
  auf `control.view`) erweitert und die alte „Bezel steht beim Anlegen fest"-Aussage berichtigt;
  [ADR-0082](adr/0082-answer-row-33px-hotfix-before-flat-heads.md) für Hotfix vs. saubere Lösung;
  Follow-up als 🚧 [flat-action-buttons.md](../org.sterl.llmpeon/docs/flat-action-buttons.md) (einheitlicher
  flacher Kopf, auch für `btnMcp` und die Leisten) mit Q-FAB-1…5.
- Nächster Schritt nach Pauls Release: Q-FAB-1 (warum live grau statt weiß), dann der flache Kopf —
  Recherche-Urteil: nativer Button + eigener PaintListener, KEIN SWT.FLAT, KEIN CSS, kein nackter Canvas.
- Nach dem Hotfix: „sieht gut aus" von Paul, aber **kein ✅-Flip** — er kündigt einen Nachschlag zum
  Hotfix an. R-UI4/R-UI5 bleiben ❌ bis der Nachschlag drin und die Sichtprüfung abgeschlossen ist.
- Aufraeumen am Zyklusende: `peon-plan/` mit `active-plan.md`, `askuser-geometry-2026-12-18.txt`,
  `buttons-2026-12-18.png`, `flat-button-research-2026-12-19.md` (Quellen stehen dort, nicht in docs)
  plus zwei `Bildschirmfoto*` im Repo-Stamm loeschen bzw. ignorieren; `test_project/.classpath` nie committen.
- Gemessen alt → neu: Stift 27 → 32 px (Höhendifferenz 5 → 0), Abstand Antwort↔Stift 3 → 0, rechte Säule
  85 → 38 px breit, Eingabereihe 84 → 58 px, Widget 249 → 223 px. Zeilen-Pitch bleibt 37.
- Plan-Wegwerf-Artefakte in `peon-plan/` (active-plan.md, askuser-geometry-2026-12-18.txt,
  buttons-2026-12-18.png, review-findings- und swt-geometry-Dateien vom 18.12.) nach dem Zyklus löschen.
- Konflikt gelöst (Paul 2026-12-19, Option 1): ein Abbruch **beendet den Lauf**. Business Requirement
  Z. 8 im Feature-Doc entsprechend umgeschrieben — kein `[canceled]`-Ergebnis, auf das das Modell
  reagieren könnte; das Stop-Icon bedeutet hier dasselbe wie im Chat.
- Pauls Idee „Antwort + Stift als eigenes Widget": Fachlich sinnvoll wegen **Kapselung** (Breitenbudget,
  Truncation, Höhe, 0-Abstand an einem Typ), nicht wegen Wiederverwendung — zweiten Nutzer gibt es nicht.
  Nach der Sichtprüfung als eigener Schritt, nicht nachträglich in den PoC.
- Meine Doku-Korrekturen heute: `interaction-design.md` (File-Chips-Bar und `+`-Picker existieren nicht,
  Drop setzt `@pfad`-Zeilen; Zeilen der Chat-Eingabe 3/10 statt dokumentiert 2/7) — committet.
- Fall askUser `MismatchedInputException` (Paul 2026-12-19): das Modell schickte die Optionsliste als
  JSON-String statt als Array — intermittierend, kein Limit an der Elementzahl. Meine erste Diagnose
  "ab 4 Optionen, unsere Marshalling" war falsch und ist zurückgenommen. Nichts gebaut: der Fehler
  erreicht die KI nach R-OD-9, der Folgecall war korrekt. Präzisierung in
  `org.sterl.llmpeon.core/docs/tool-output-disclosure.md` (R-OD-9), abgelehnte Argument-Koerzierung mit
  Messung in `docs/resolved-points.md`. R-OD-10 ist die `eclipseFindReferences`-Regel — dort nichts zu
  ergänzen; die Chat-Zeile kam schon richtig aus R-OD-8.

## Stand 2026-12-18 (spät) — 2.20.2 draußen, danach das Frage-Widget ruhiger

- 2.20.2 ist released: main `9b475086` (Squash PR #188), Tag `2.20.2` auf origin ebenda, lokales Tag von Dev
  nachgezogen (war `14a376fd`). CHANGELOG auf einen Schnitt `## [2.20.2]` gebracht, README auf main `d4f31afc`
  (Features mit Links, Jon-Modus, MCP + OAuth2, SearXNG; Versionsliste weg, Maintainer-Notizen gebündelt).
- Neue Branch `feature/askuser-button-look-and-feel` (ab main): R-UI4 gebaut — alle Antwortknöpfe füllen die
  Zeile, Stiftköpfe an einer Kante, Pitch 45 → 37 px, Abstand von Knopf zu Knopf 13 → 5 px
  (`fillAnswerWidth`, `marginHeight` 5→2, `hSpacing` 5→3, `RowLayout` spacing 3→1). Code `40ff79e1`,
  Doc `8c13fd31`. Gate: Suite 531/0 Failures/0 Skipped, Mutation der Breite wieder rot bewiesen.
- Paul entschieden (2026-12-18): die randlose Freitext-Zone im Frage-Widget bleibt genau so — Breite und
  Höhe von der Buttonsäule Cancel+Answer sind gewollt. Steht als Satz im Feature-Doc, Code nicht anfassen.
  Nebenbefund bleibt: `default-styles.css` wirkt auf diese Buttons gar nicht — die Klasse sitzt nur an den
  Compositen (gemessen: mit Klasse weiß, ohne `#ececec`), Selektor-Drift `…-styled-text` bestätigt.
- Weiter offen aus dem Review: R-UI2/R-UI3 versprechen "at most 3 lines", gebaut ist eine Zeile mit `…`
  (BUG-1) — Entscheidung steht bei Paul, Empfehlung bleibt Doc auf eine Zeile.

## Stand 2026-12-18 (früher) — Smoke-Test + CHANGELOG-Catch-up (Branch `mcp-web-guardrails`)

- Alle vier Agenten gepingt (Plan/Dev/Review/searchAgent) — alle antworten, keiner hat geschrieben.
  Websuche funktioniert wieder ohne 202: 2 Suchen über searchAgent, belegt langchain4j **1.25.0** /
  `langchain4j-mcp` **1.25.0-beta35** (10.12., Central-Metadaten) — wir weiter auf `1.23.0`/`1.23.0-beta33`.
- CHANGELOG lief der Realität hinterher: Tags `2.19.2` (13.12.) und `2.20.0` (14.12., Scroll Lock) hatten nie
  eine Sektion, `55287726` + `6358dd6e` ebenfalls nicht. Nachgeschnitten auf Pauls Wunsch: `2.20.1`
  (MCP-OAuth2-Login, SearXNG-Feld, Tool-Guardrails, untrusted-Block, Bild > 3 MB, Browser-Header,
  Claude-Cache) · `2.20.0` · `2.19.2`. Commit `3aad5a23` (nur CHANGELOG.md, 56 +/0−), **nicht gepusht**.
- `test_project/.classpath` (macOS-spezifischer JRE-Container) bleibt bewusst ungecommitted — Paul hat nicht
  geantwortet; er ist laut seiner Ansage "keine Code-Änderungen" nicht Teil des Zyklus.
- Befunde aus Pauls Doku-Sicht (seine Commits, inhaltlich ✅ verlinkt in `core/docs/index.md`):
  1. `mcp.md` hat kein `idPrefix` → R-MCP6 (OAuth, 6 Szenarien) ist für den Linter unsichtbar, UNBELEGT/✅
     nicht prüfbar. Vor einer Teilnahme erst den Altbestand (R-MCP1…5) durchzählen.
  2. `VERWAIST UC-TG-4b` — Testmarker existiert, im Doc gibt es nur UC-TG-4: Plugin-Parität (Grep, lange Zeile)
     fehlt als Szenario. Ein Szenario in `tool-guardrails.md` oder Marker auf UC-TG-4 — Marker-Drogen sind
     Regel-Lücken.
  3. `McpConnectionServiceTest` trägt neue OAuth-Tests ohne UC-IDs (`McpOAuthLoginTest` hat nur UC-RP-*).
- Lint-Lage: **44 findings** (Baseline war 42) — Zuwachs = UC-TG-4b + die OAuth-Test-IDs; Rest bekannter Altbestand.
- Meine eigene Falle, erneut und teuer: `diskReplaceLines` hat statt zu replacen **eingefügt**, `diskEditFile`
  mit `### Changed` (13 Treffer!) ersetzt — CHANGELOG musste ich per `git checkout` zurückholen. Regel: vor
  jedem Replace die Trefferzahl des Ankers greppen; bei Sektions-Einfügung Komplettschreiben durch Dev
  (so geschehen: ein Hunk, 56 +/0−) oder Block in eine Datei unter `peon-plan/` legen und einfügen lassen.

## Stand 2026-12-11 — Target 2026-09 + Doku-Sweep (Branch `story/target-2026-09`)

- Build-Seite: `releng/llmpeon-target/llmpeon.target` → releases/2026-09, dazu README- und
  Homepage-Provider-Doku — in `e40294b3`, gepusht, aber nicht in `main` (main = `e49fa210`).
  Pauls compressor-Prompt mit den härteren Kurzregeln: `29dd7876`. Grund und Reichweite des
  Target-Sprungs: [adr/0081-target-2026-09-jdt-reference-search.md](adr/0081-target-2026-09-jdt-reference-search.md).
- Doc-Sweep dazu: CHANGELOG `[2.19.1]` trägt die Eclipse-2026-09-Zeile · ADR-0044-Addendum
  2026-10-06 auf die Floors verkürzt (Target-Passage ersetzt, nicht angehängt) · ADR-0072 und
  `resolved-points.md` auf den geprüften p2-Pfad `sterlp.github.io/eclipse-peon-ai/` ·
  `org.sterl.llmpeon.core/docs/prompts.md` gelöscht, `system-prompts.md` ist die einzige
  Prompt-Karte (15 Dateien, jede Lade-Stelle mit `file:line` gemessen) · Präferenzen-Pfad in
  13 Doku-Stellen auf `AI Peon` + `Peon configuration`/`Peon expert configuration` gebracht.
- Pauls `compressor.md` (Kurzregeln 1–5): SOLL-Zeile in `system-prompts.md` — Briefing ~4000 Token,
  je Block höchstens 12 Punkte, Duplikate ×n, bei Überlauf alte LESSONS/HOW zuerst.
- Offen aus diesem Sweep → `open-points.md` (Code-Strings des Präferenzen-Pfads,
  `EclipseCodeNavigationTool` False Negative + JDT-Interna-Leak, Floors 2025-12, 30-s-Timeouts).

## Stand 2026-12-05 — Release 2.19.0

- Plan-Werkzeug im Core (`42befb95`) abgenommen, R-PLN-8 nachgebaut, Doku-Sweep
  `overview.md` → `peon-plan/active-plan.md`, CHANGELOG-Schnitt `## [2.19.0] - 05.12.2026`,
  Homepage auf den neuen Stand gebracht (Werkzeug-Tabelle mit „Wer", `planPark`, Archivpfad).
  Paul hat Commits, Push und Tag freigegeben.
- Gates bei Abnahme: Core 1758/1758 gestartet, 0 Failures · Plugin-Suite 493/493 ·
  `lintDocsAndTests` 42 findings = Baseline · Root-Reaktor baut (`-DskipTests`).
  Maßgeblich für den Release ist der CI-Lauf auf dem Tag (`xvfb-run -a mvn -B clean verify`).
- PDE-Umgebung repariert: der Runtime-Workspace `…/.metadata/peon-test-ws` hielt `test_project` am
  toten Pfad `/Users/sterlp/dev/workset/peon-ai/test_project` → 19 Suites mit 0 Tests. Wegschieben,
  neu anlegen lassen, seither grün. Prozedur im Skill `peon-build-test`. Zwei meiner früheren
  Vermutungen waren falsch und zurückgenommen (`junit-workspace`, „Launch gestorben").

## Stand 2026-12-10 — Smoke-Test-Nachlese (Branch `aifactory`, nicht gepusht)

- R-OD-9/10 ✅ + Grep-Beschreibung: `8fe9499` · `b090fd2` · `0b85145` · Review-Nacharbeit `775332e`
  (SearchAgent loggt vollen Stack). Gates Surefire 1782/0, Tycho 500/0/68.
- Skill `test-honesty` (und `component-architecture`) leben seit `df24845` „moved SKILLs" im
  Config-Raum `~/.peon/skills` — im Repo-Ordner fehlen sie, im Katalog sind sie da.
- Offen aus dem Smoke-Test → `open-points.md` (AgentsTool-Stack, `eclipseFindResource`-Cap, Redundanz,
  Flake StreamingBridge).

## Nächste Schritte

1. Frage-Widget-Optik läuft auf `feature/askuser-button-look-and-feel` (R-UI4 gebaut, see oben). Offen auf
   dem Zweig: die randlose Freitext-Zone (nur mit Paul), die Zeilenhöhen-Entscheidung R-UI2/R-UI3, und der
   CI-Lauf auf main — er ist der einzige GTK-Beweis für die scharf geschalteten UI-Harness-Tests (R-PI5).
2. Offen aus `docs/open-points.md`: ⏳ O-PLN-1 (Jon löscht die geparkte Datei nach der Wiederaufnahme),
   O-PLN-3 (Team ohne `planImplemented`), O-PLN-5 (kein Plan-Werkzeug öffnet geschlossenes Projekt);
   ❓ verlorene Plugin-Assertion „Archivieren refresht den Plan-Ordner rekursiv", ❓ Pfadformat im
   Werkzeug-Text, ❓ Teillauf-Disclosure `eclipseRunJavaTests` (Kandidat R-TD-7).
3. Erster Zyklus mit Skill-`score`: [`skill-evolution-loop.md`](../org.sterl.llmpeon.core/docs/skill-evolution-loop.md)
   R3/R6 ❌ → ✅ erst danach. Vorher messen: unbekannter Frontmatter-Schlüssel `score` bricht weder
   Parser noch `skillList`.
4. langchain4j 1.24.1 + MCP 1.24.1-beta34: IST `1.23.0` / `1.23.0-beta33`, Anker nur `pom.xml:14-15`;
   Target-Platform enthält langchain4j nicht. Erst Probe-Build: neue/umbenannte JARs in
   `org.sterl.llmpeon/lib/` müssen in `Bundle-ClassPath` + `build.properties`.
5. ⏳ Command-Allowlist = eigener Zyklus →
   [`shell-command-allowlist.md`](../org.sterl.llmpeon.core/docs/shell-command-allowlist.md) 🚧.
6. Aufgeräumt ist freigeschaltet, aber nicht beauftragt: `PeonAiService.java` 767 Z. und
   `PeonAiServiceTest.java` 2851 Z.
7. Fallstrick, von mir selbst reingefallen: der Skill-Katalog ist Projekt-ORDNER **und** Config-Raum
   (`~/.peon/skills`, gepflegt aus `ai-skill-codex`). `test-honesty` und `component-architecture` sind
   dort, nicht in `.agents/skills` — vor jeder „Skill fehlt"-Aussage `skillList`, nicht `ls`.
8. Nacharbeit NACH dem 2.20.2-Release (Paul: klein, aber erst nach dem Release; Review-Funde und
   Messwerte liegen in `peon-plan/review-findings-2026-12-18.md` und
   `peon-plan/swt-geometry-2026-12-18.md` (zur Sicherung committet, nach der Nacharbeit weg):
   Frage-Widget — Doc R-UI2 auf eine Zeile statt `SWT.WRAP` (Entscheidung steht aus), Breitenbudget
   auf `computeSize` statt drei Pixel-Konstanten, Orakel Icon gegen Scrollbar, zwei Tests zusammen,
   Javadoc-Duplikate → Doc-Verweis, Zeilen-`marginHeight` 5 → 2 und spacing 3 → 1.
   Leisten — `btnMcp` ein Bild (Status 36 → 31), Header `marginHeight` 0 → 2; Combo-Höhen sind
   noch nicht gemessen. Shutdown — `AskUserTool.java:61` wartet unbegrenzt, Vorschlag
   `await(200 ms)`-Schleife, solange die Workbench läuft. Nebenbei — `eclipseRunJavaTests`
   Schema `userPluginTest` gegen Beschreibung `usePluginTest` (Launch scheitert am String-Boolean);
   CSS-Selector-Drift `default-styles.css` gegen `TextInputWidget`; Wiki in die Skills migrieren.

### Offen aus den Prompt-Runden (Paul entscheidet)

1. ❓ Drei Schreiber auf der Plan-Datei (Plan, Dev-Increments-Status, Review-Findings) nur per
   Sektionskonvention. Empfehlung: ADR im Core, keine Prompt-Zeile.
2. ❓ Core H4: externes `compact()` läuft bei fehlgeschlagenem CAS weiter und macht `memory.clear()`
   mitten im Tool-Loop (`AbstractAgent.java:498-513` vs. `:566`) — möglicher Message-Verlust. Dazu
   H1 (Interface ~45 Methoden), H5 (`takeAllMessages` wirft undokumentiert), M1 (`drainQueue()`
   verliert Anhänge). Noch in keinem Core-Doc.
3. ❓ Nicht angefasst: `po-delegation.md` Schritt 4 (Review, ~35 Z.) und ADR-Absatz in
   `doc-method.md` — nur mit eigener Messung kürzen. Ebenso `review-agent.md` (161 Z.) auf tote
   Checklistenpunkte.
4. ❓ Prompt-Vertauscher (`review-agent.md` trug einmal `developer.md`-Inhalt): soll
   `system-prompts.md` je Datei die Rolle festschreiben, damit ein Reviewer den Kopf vergleicht?

## Offen für Paul

1. ❓ Altbestand Reparatur-Zyklus: Edit-Tool-Falle (upstream melden?), manuelle Nachweise.
2. ❓ Status-Bug „waiting for AI... verschwindet bei File-Read" → erst messen.
3. ❓ Body der built-in Agenten (Jon/Dev/Plan/Review) ist nicht überschreibbar — nur
   `AGENTS-<agent>.md` als Zusatz. Eigene `AGENT.md` mit einem dieser Namen läuft ins Leere
   (`AgentService.java:186-190` ersetzt den Prompt nur bei `CustomAgent`). Eigener Wunsch? → neues
   Feature, nicht dieser Release.
4. ❓ Repo-Hygiene: ein Tag namens `push` und `dev-challenge-MockLlmServer` laufen im Repo mit
   herum; löschen wäre History-Pflege, nicht meine Entscheidung.

## Beobachtete Tool-Probleme

- Jeder PDE-Testlauf schreibt das getrackte `test_project/.classpath` um (JRE-Container
  `StandardVMType/test-jdk` → `MacOSXType/JRE [21]`). Es bleibt modifiziert im Working Tree und läuft bei
  `git add -A` mit — Commits immer mit expliziter Pfadliste.

- Workspace-Pfade der Doku: core = `/llmpeon-core/docs`, Plugin = `/org.sterl.llmpeon/docs`,
  `homepage/**` und `README.md` hängen dagegen am Parent — `/llmpeon-parent/homepage/…`. Ein
  `/llmpeon-homepage/…` gibt es nicht.

- `editFile` ersetzt ALLE Treffer → Anker vorher per Grep auf Eindeutigkeit prüfen, danach Zähl-Check.
  Neu (2026-12-05, selbst ausgelöst): `editFile` verschluckt den **alten** Text, wenn die neue
  Zeichenkette mit dem Anker endet und der folgende Block neu beginnt — hier verschwand der
  Fetteinleiter `**2026-10-17 …**` in `shell-tool.md`, gemeldet als „replaced 1 occurrence".
  Regel bleibt: Bereich zurücklesen, nicht nur die Meldung glauben.
- Ungeklärt: Insert-Meldung „newContent required" am Dateiende, ReplaceLines „fügt ein" — erst messen.
- PDE-Messgrößen stehen im Skill `peon-build-test`.

## Bekannte Lint-Altlasten (Bestand)

- Stand 2026-12-18: 44 findings. Zuwachs der letzten Zyklen: `mcp.md` ohne `idPrefix` (R-MCP6 für den
  Linter unsichtbar), `VERWAIST UC-TG-4b`, `McpConnectionServiceTest` ohne UC-IDs.
- Voll-Lint: ~260 `VERWAIST` R-*-Marker (Linter kennt R-Definitionen nicht), `DOPPELT_DEFINIERT`/
  `PRAEFIX_*` in tool-confirmation, default-inheritance/model-config-widget, compact-architektur;
  `UNBELEGT` UC-BAP-1…5, UC-CT-3/5; `UC_OHNE_REGEL` UC-WPV-1…4. Kandidat für einen Lint-Aufräumzyklus.
- `ZU_LANG`: `docs-linter.md` 1129 Z. · `po-agent-jon.md` ~1008 Z. — Split bei Gelegenheit fragen.

## Backlog (nicht gestartet)

- Search-Agent als vollwertiger interner Agent (R-LSR-7 🚧) · Rename-Sicherheit über stabile `id()`
  (agenten-namen-im-chat.md 🚧).
- P3: SSE-Client-Kopien (5×) in Fabrik-Tests extrahieren.
- P1-Variante: Cancel-/Fehler-Pfad-Release ohne atomaren Queue-Blick — test-first (⏳).
- Async-Shell-Tool (Paul-Prio) → async Agents; geteilte `ShellTool`-Instanz ist mutabel (`setClock`)
  — mit mehreren gleichzeitigen Agenten gilt das für jeden Setter.
- Bug-Triage-Reste: totes MCP-Tool in Spec-Liste, `PoDelegateTool.dispatch`-Catch, ApiRetry-
  Fehlerklassen, Header-State-Leak, Auto-Compact bei Context-Overflow, „Kein `throw` ohne Message".
- Klein: `MutableClock` 8× → Fixture · `AbstractAgent.asyncCall` ohne Aufrufer · Lint-Baseline ·
  `StringUtil.oneLine`-Konsolidierung · `effectiveUrl`-Schnitt.
- Read-Tools: Refresh-Fehler in `refreshScope` wird nur geloggt (Bestand, bewusst nicht in R-RT-1).

## Notizen

- Prompt-Kürzung: Doppelungen ÜBER Prompts kosten keine Tokens, nur Pflege — kürzen lohnt INNERHALB
  der zusammen geladenen Dateien (Netto-Bilanz). Kein fetter Markup in Prompts/Docs; Backticks nur
  für Werkzeug- oder Dateinamen (Paul). Prompts nennen nie Dateinamen wie „po.md" — das Modell
  sieht nur die Abschnittsüberschriften.
- Prompts laden einmal pro JVM-Start (`AiPoAgent.java:45-50`) → wirken erst nach Neustart; die
  Live-PDE-Instanz braucht zusätzlich `mvn package` (`org.sterl.llmpeon/lib/llmpeon-core.jar`).
- AI Factory lebt im eigenen Projekt `/aifactory-parent`; Verweise stehen hier nur als Text (Refekte
  `aifactory/…` sind seit 2026-12-05 berichtigt).
- Commit: explizite Pfadliste, Trailer `Assisted-by: Peon AI` ohne Modellname, kein `Co-Authored-By`
  (Paul 2026-12-05, steht jetzt in `AGENTS.md`); Pauls WIP nie (`AGENTS*.md` Root,
  `README.md`, `ai-e2e-test/**`, `bugs/**`, `homepage/**` nur auf Ansage); `peon-plan/**` nach dem
  Zyklus leer.
- Lint-Konvention: `docRoots` braucht core, plugin und root, sonst Schein-`VERWAIST`; `idPattern`
  UC-only mit `[a-z]?`; Überschriften in Notiz-Docs nie mit einer Regel-ID.
- Agentennamen Jon (PO) · Plan · Dev · Review; Übersicht der System-Prompts
  `core/docs/system-prompts.md`, Prompt-Edits macht Jon nur zusammen mit Paul.
- Build/Test- und SWT-Fallen stehen in den Skills (`peon-build-test`, `eclipse-dpe`,
  `eclipse-preferences`).
