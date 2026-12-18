# Open Ends / Memory — Session-Zwischenstand

> Zwischenstand, kein Protokoll: Erledigtes fliegt raus. Commit, Merge und Release macht Paul.

## Stand 2026-12-18 — Release 2.20.2 vorbereitet (Branch `fix/2.20.3-mcp-ack-and-askuser-cap`, gepusht; main nie angefasst)

- Pauls Build-Fehler `McpLoginJobTest.fallbackReceivesCallbackOnFixedPort » Socket Broken pipe` war ein
  realer Produktions-Fall: `LoopbackReceiver` schrieb die Seite, nachdem der Browser schon weg war.
  Jon-Entscheidung (⏳ `open-points.md`): Callback mit `state`+`code` = Erfolg, Seite Best-Effort —
  SOLL `core/docs/mcp.md` R-MCP6, gebaut `e052656f`.
- Fremd-PR #186 (`641ce4d1`, askUser-Push-Buttons): REJECTED, Nacharbeit `95cee51d`
  (`UserQuestionResponseWidgetTest`) und `ce723446` (Sentinel `-1` heißt nur „nicht gemessen", die View
  klemmt selbst; Cap-Tests AC1/AC3/AC4).
- Acht rote Display-Tests waren Test-Defekte: sie pinnen Kinder-Indizes, ein neues `cacheHint`-Label
  (`55287726`) warf sie um. Wurzelbehebung `d6f02a86` (`SwtUi.controlAfter` per Caption, benannte
  Feldlisten, Pauls Freigabe). Edit-Icon aus dem Viewport: `5bd30e40` + `80bc6099` — Budget aus der
  Scroller-Viewport-Breite, `widthHint` am Antwort-Button; von Jon abgenommen.
- Gates: Core Surefire 1898/0/0/0 · Plugin-Suite mit Display 530/0/0/0 · Lint 44 findings = Baseline.
  SWT-Tests laufen jetzt auch im Maven-/CI-Lauf mit (pom `useUIHarness` + `useUIThread` = true,
  R-PI5 in `docs/pipeline.md`): cocoa gemessen grün, GTK beweist erst der CI-Lauf — den Lauf vor dem
  Merge auf dem Branch sehen.
- CHANGELOG: `[2.20.3]` und `[2.20.2]` auf Pauls Wunsch zu EINEM `[2.20.2] - 18.12.2026` zusammengezogen,
  englisch, Stichpunkte statt Aufsatz (`6537323a`). Tag-Lage: der lokale Tag `2.20.2` zeigt noch auf
  `14a376fd` und ist NICHT auf origin — vor dem neuen Release lokal löschen (`git tag -d 2.20.2`) und auf
  den Release-Commit setzen. `2.20.1` (`55287726`) ist auf origin getaggt, hat aber keine eigene
  CHANGELOG-Sektion mehr — sein Inhalt läuft mit als 2.20.2. Tag, Merge, Release und die Homepage-Zeile
  macht Paul; seine Hand-Abnahme steht aus: AC2 (minimales Fenster), AC6b (Fokus nach dem Edit-Knopf).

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

1. 2.20.2: `fix/2.20.3-mcp-ack-and-askuser-cap` liegt 17 Commits vor `main` (`641ce4d1`), gepusht; CHANGELOG
   fertig. Erst den CI-Lauf auf dem Branch sehen — er ist der einzige GTK-Beweis für die neuen
   UI-Harness-Tests (R-PI5) — dann den lokalen Tag `2.20.2` löschen und neu setzen, Squash-Merge und
   Release durch Paul. Der Target-Sprung auf releases/2026-09 ist längst in `main`;
   `story/target-2026-09` braucht keinen Merge mehr.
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
