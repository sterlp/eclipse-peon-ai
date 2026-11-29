# Open Ends / Memory — Session-Zwischenstand

> Zwischenstand, kein Protokoll: Erledigtes fliegt raus.
> Arbeit auf **`story/2026-11-29-agent-contract-and-shell`**, alles gepusht (`HEAD` = letzter
> Docs-Commit der Runde). Lokale `main` =
> `798ff56d`, unangetastet; Merge, Release-Schnitt 2.18.0 und Tag macht Paul.

## Stand 2026-11-29 — Zyklus abgenommen

- **Prompt-Umbau „each thing once" (Paul: P1–P5 freigegeben, `3b696d85` gepusht):** Doc-Arten
  (Architektur-Doc, ADR) von `po.md` nach `doc-method.md` — **gilt damit auch für Paco**; Marker-Regel
  jetzt nur `// UC-…` (Grund: `DocsLinter:250-252`/`:283-291` kennen keine R-Definitionen, ein
  `// R-…`-Marker ist toter Ballast); Compaction-Dopplung und Slicing-Dopplung je auf einen Ort.
  Bilanz ehrlich: **413 → 413 Zeilen** (`po.md` 126→95, `doc-method.md` 115→146, `po-delegation.md` 172)
  — Umzug spart die Dublette, nicht den Text. Gates: Parity 3 · `AiPoAgentTest` 15 · Scaffold 7 ·
  `PromptLoaderTest` 3 · `WriteValidatorPathScopePromptTest` 4 · Core-Suite 1646/0/19 · Surefire 1627/0/0
  · `lintDocsAndTests` **33** = Basis.
- **P6 + P7 nachgezogen (Paul 17:33 approved):** Review-Kriterium in `po-delegation.md` jetzt „ein Test
  **je UC**, Regeln ohne UC nach dem Nachweis, den sie selbst verlangen" (GLEICHKLINGEND auch
  „Regel-zu-Test-Abdeckung" → „UC-zu-Test-Abdeckung" im reviewPlanAgent-Punkt — von Jon mitgezogen, Paul
  nur gemeldet) und Autonomie-Skip „von ❌ auf 🚧" statt „zurück auf 🚧".
- **Werkzeugvertrag portiert (Paul 17:55 freigegeben, gebaut):** die Werkzeugliste aus
  `po-delegation.md` (alt :23-51) ist raus; `planWithPlanAgent`, `reviewPlanAgent`, `askDev` und
  `buildWithDev` tragen den Vertrag jetzt in ihren `@Tool`-Descriptions — **Vertrag ans Werkzeug,
  Rolle im Prompt**, weil ein Tool-Text jeden Empfänger trifft (Tokens spart der Tausch nicht).
  Im Playbook bleiben vier eigene Punkte: Rückfragen aus den Docs · Zweitmeinung Architektur ·
  Docs zuerst dann Dev · hasPlan liefert den Pfad → planRead. Nebenbei behoben: `compactPlan`/
  `compactDev` warben für die Phantom-Werkzeuge `resetPlan`/`resetDev` (ADR-0021 nachgezogen).
  Bilanz der Prompt-Runde: **413 → 393 Zeilen** (po-delegation 172→153, doc-method 146→145, po.md 95).
  `doc-method.md` gilt weiter auch für **Paco**. Vorschläge: `proposals/po-prompt-2026-11-29.md`.
- **langchain4j-Bump, gemessen, nicht gebaut:** IST `1.23.0` / `1.23.0-beta33`, Anker = **nur**
  `pom.xml:14-15`. Central-live `<release>1.24.1</release>`, MCP-Ast `1.24.1-beta34` — **eine 2.x-Linie
  gibt es nicht**. Target-Platform enthält langchain4j nicht, MANIFEST keine Range,
  `includeAllDependencies=false` → kein p2-Wachstum. Diff 1.23.0→1.24.1 berührt 6 unserer Klassen, keine
  Signatur bricht. Falle: neue/umbenannte JARs in `org.sterl.llmpeon/lib/` müssen in `Bundle-ClassPath`
  (heute 56 Einträge) + `build.properties` nachgezogen werden. Offen: eigener Branch von `main` nach
  Pauls 2.18.0-Squash (Jon-Empfehlung) und Probe-Build-Erlaubnis.
- **Nebenbefund vom Dev:** `org.sterl.llmpeon/lib/llmpeon-core.jar` ist nicht getrackt und wird von
  `eclipseBuildProject` **nicht** erneuert → ein Live-PDE-Lauf nutzt die alten Prompts. Für Prompt-Sehtests
  erst `mvn package` + Refresh.

- **✅ im Branch:** Agent-Vertrag (R-ACT-2) · **R-TD-6 + UC-TD-5** Shell: ein Ausgang, ein Suffix, Uhr
  über Seam · **R-TF-5 + UC-TF-5** Jon hält die geteilte `ShellTool` · **R8 + UC-WPV-3/4** Jons
  Schreib-Scope (8 Muster, Drift-Test, **wurzellose Pfade**) · **R6** in `shell-tool.md`: Shell arbeitet
  (`grep`, `sed`, `wc`, `tee`, `git`), aber umgeht keine Datei-Grenze · Regel 14b geschlossen.
- **Keine Prompt-Tests mehr (Paul 2026-11-29, zweimal bestätigt: „wir testen kein PROMPT" / „wir testen
  nur das was zusammengesetzt wird - inhalt dürfen wir nicht prüfen").** Regel steht in
  [`system-prompts.md`](../org.sterl.llmpeon.core/docs/system-prompts.md) „Was ein Prompt-Test prüfen
  darf" + memory-Tool. Raus sind `AiPoAgentTest.systemPrompt_carriesTheMethodology`,
  `…​.systemPrompt_carriesTheDelegationPlaybook` und
  `AiScaffoldAgentTest.systemPromptRecommendsAgentsUserRoot` (pinnte Fettköpfe aus `scaffold-agent.md`,
  samt Helper `bullet()`). Übrig bleibt genau dein Schnitt:
  `AiPoAgentPromptParityTest.pluginPromptIsByteIdentical` prüft **eingesetzt** (byte-exakt gegen die
  geladenen Ressourcen → bei jeder Umformung grün), `systemPrompt_resolvesPathPlaceholders` prüft
  **kein `${…}`** mehr. Inventar über alle Test-Quellen: **keine Wortlaut-Pins mehr** — was bleibt, ist
  Code gegen Code (`WriteValidatorPathScopePromptTest` Validator-Text gegen `globs()`,
  `PromptLoaderTest`, Fixture-Texte in `CustomAgentServiceTest`/`AgentServiceTest`/`BenchmarkTest`).
  Scaffold-Schreibgrenze bleibt gemessen: `AiScaffoldAgentTest.writeValidatorAllowsUserAgentsRoot:148`,
  `…AllowsConfigAndProjectSkillsOnly:71`, `scaffoldWriteIntoUserAgentsRootWinsOverPeonOriginal:181`,
  `SkillServiceTest.threeRoots_precedenceProjectOverAgentsOverPeon:527`, Plugin
  `PeonAiServiceTest.scaffoldWriteValidator_acceptsHomeUserAgentsRoot:2378`.
- **Nach der Review-Runde (Paul + externes PR-Review) gebaut:** `AllowlistWriteValidator` setzt die
  Wurzel vor den normalisierten Pfad — vorher liefen `.peon/…`, `.agents/…`, `docs/modell.yml` gegen die
  Wand, weil `*/docs/*` ein literals `/` verlangt (`9c3b3f78`) · `async-tool-contract.md`:
  fehlender ` ```mermaid `-Fence und zwei klebende `sequenceDiagram`-Blöcke → eines, `wait()` statt
  `awaitResult()`.
- **Doku-Hausarbeit:** alte `@Tool`-Zitate ersetzt (`shell-command-allowlist.md`,
  `output-trim-service.md` → Verweis auf R6) · **tote Querverweise auf das ausgestiegene
  `aifactory/`-Verzeichnis** in fünf Core-Docs zu Text-Verweisen `aifactory-parent: …` gemacht (Ordner
  existiert im Repo nicht mehr) · UC-TF-5 hält fest, dass der `ALWAYS`-Fall durch **Composition**
  gedeckt ist (`jonSharesTheConfirmedShellInstance` + `ShellApprovalServiceTest.always_alwaysPrompts`).
- **Gates:** Core **1646/0/19** (Surefire **1627**) · Plugin-Suite 501/0/67 skipped · Build 0 Errors ·
  Eclipse-Warnungen **4** (alle Absprache) · `lintDocsAndTests` UC-only (`UC-[A-Z]+-\d+[a-z]?`)
  **33 = Basis**, kein `VERWAIST`, kein `UNBELEGT_ERLEDIGT`. Lint braucht **alle drei** `docRoots`,
  sonst Schein-`VERWAIST`.
- **Pauls vier Ansagen 17:55 — alle vier gesetzt:** Werkzeugvertrag in die `@Tool`-Descriptions
  gebaut, Rollentext bewusst im Prompt geblieben · Root-`AGENTS.md` gehört uns, `eclipse*`-Zeile
  committet, Richtung bleibt „Punkte wandern in Skills, Auslöser bleibt in `AGENTS.md`" ·
  langchain4j ins nächste Release · Maßstab „jeder Prompt-Vorschlag muss KÜRZER machen" gilt, diese
  Runde endet **413 → 393**. Wortzahl-Budget in `tool-descriptions-inventory.md` hat jetzt eine
  benannte Ausnahme für die `PoDelegateTool`-Familie — **von Paul bestätigt**.
  Review über alle vier Seiten: CONCERNS, keine BUGs/HIGH, Befunde mit committet.
- **Gepusht in dieser Runde:** `dce4be8a` (Vertrag → `@Tool`, Prompts 413→393, Doku nachgezogen) ·
  `f4a75039` (`AGENTS.md`) · `60ff307a` (Skill `peon-build-test` + Ledger + memory-Stand).

## Offen — nächste Schritte

1. ❓ **Paul: PDE-Umgebung.** `/Users/sterlp/junit-workspace/test_project` ist weg, die `.location`
   zeigt noch darauf → Live-PDE-Launch startet **0 Tests**, SWT-Tests laufen nur im Headless-Skip.
   Runtime-Workspace neu anlegen oder löschen lassen?
2. **Paul: Release 2.18.0 — läuft.** `[Unreleased]` im Changelog auf Version schneiden, Branch
   squash-mergen, danach Sicherungs-Ref `backup/pre-rebase-main-2026-11-29` löschen. Nächster Zyklus
   startet von der gemergten `main` (Branch-Hygiene), nicht von diesem Branch.
3. ⏳ **Command-Allowlist** (welches Kommando ein Agent absetzen darf) = eigener Zyklus →
   `shell-command-allowlist.md` 🚧. Harte Grenze gegen „Shell schreibt überall" gibt es erst damit.
4. **Release-Smoke-Test 2026-11-29 20:42 (Jon, HEAD `5a0da446`, Branch clean):** Gates neu gemessen —
   Surefire Core **1627 / 0 / 0**, `BUILD SUCCESS` (seit `60ff307a` änderten nur Docs, kein Code);
   `lintDocsAndTests` UC-only **33 = Basis**, kein `VERWAIST`/`UNBELEGT_ERLEDIGT`; Jon-Prompt kommt
   dreiteilig an (`po.md` + `doc-method.md` + `po-delegation.md`, `${docs}`/`${plan}` aufgelöst,
   `AiPoAgentPromptParityTest` 3 grün); `lib/llmpeon-core.jar` 20:32 gebaut, **keine** Quelle jünger →
   Live-PDE-Lauf zeigt die neuen Prompts. Verloren über `2.17.7`→HEAD: **nichts Fachliches** (siehe ❓ unten).
   Pauls gemerkter WIP (`AgentsTool`/`AsyncMonitor`/`ShellTool`-`@Tool`/`@SuppressWarnings`) ist
   **nicht mehr offen** — Tree clean; committet oder verworfen, nicht ermittelt.

### Offen aus der Prompt-Runde (Core, Paul entscheidet)

1. ❓ **Drei Schreiber auf der Plan-Datei**: Plan (Eigentümer), Dev (Increments-Status), Review
   (`## Review findings`). Geregelt nur per Sektionskonvention. Jon-Empfehlung: ADR im Core, keine
   weitere Prompt-Zeile.
2. ❓ **Core-Nebenbefund H4**: externes `compact()` läuft bei fehlgeschlagenem CAS weiter und macht
   `memory.clear()` mitten im Tool-Loop (`AbstractAgent.java:498-513` vs. `:566`) — möglicher
   Message-Verlust im laufenden Turn. Gehört in die Core-Docs, noch nirgends erfasst. Dazu H1
   (Interface ~45 Methoden), H5 (`takeAllMessages` wirft undokumentiert), M1 (`drainQueue()` verliert
   Anhänge).
3. ❓ Nicht angefasst, bewusst: `po-delegation.md` Schritt 4 (37 Z. Fließtext) und `po.md` ADR-Absatz —
   Bestand, separat und gemessen angehen.
4. ❓ `review-agent.md` (161 Z.) nach einigen Zyklen auf tote Checklistenpunkte messen.
5. ❓ **Prompt-Vertauscher**: `review-agent.md` wurde in `b2b38974` mit dem Inhalt von `developer.md`
   überschrieben (gleicher Dateikopf, kein Build-Signal), geheilt in `a5de911d`. **Kein Test** (Paul);
   Schutz bleibt der gemeinsame Blick auf die Diff — offene Frage, ob `docs/system-prompts.md` je Datei
   ihre Rolle festschreibt, damit ein Reviewer den Kopf vergleichen kann.
6. ✅ **Merge-Stil zurück (Paul 2026-11-29: „immer Squash, außer der User definiert anders"):**
   `po-delegation.md` (Jon) und R15 in `po-agent-jon.md` nachgezogen — Jons eigene Cherry-Pick-Ausnahme
   ist weg, braucht er Commits einzeln, **fragt** er. Auto-Commit bleibt wie R15 :832-836 entschieden:
   im `buildWithDev`-Zyklus automatisch, nach `askDev` nur auf Ansage, im Direktbetrieb nie — das ist
   bereits Jon-Steuerung, kein neuer Mechanismus nötig. **Rest ❓:** welche Agenten man kompaktiert
   („groß oder heiß") + kurze Meldung an den User — beim nächsten Prompt-Zyklus entscheiden.
7. ✅ **Dev sah zwei Commit-Regeln zugleich:** `developer.md` jetzt „… a released build order is that
   ask (the build loop spells out scope, message and push)" — Basisregel gilt für Direktbetrieb/`askDev`,
   der Loop für den freigegebenen Build. Kein neues Verhalten, nur der Text-Widerspruch ist weg.

## Offen für Paul (je eine Frage / Bestätigung)

1. ❓ Altbestand Reparatur-Zyklus: Edit-Tool-Falle (upstream melden?), manuelle Nachweise.
2. ❓ Status-Bug „waiting for AI... verschwindet bei File-Read" → open-points.md, erst messen.
3. ❓ `!`-Marker: in meinem Harness-Block steht Pauls Text **ohne** `!` — Regel 14b sagt „kommt an",
   die Markierung selbst sehe ich nicht. Beobachtung, kein Befund.

## Beobachtete Tool-Probleme

- **`editFile` ersetzt ALLE Treffer.** Anker `### Fixed` im CHANGELOG → Text 12× eingefügt; als
  `newString` das Wort `null` geschickt → literal 12× eingefügt. Restlos zurückgebaut, aber Regel:
  Anker vor dem Edit per Grep auf Eindeutigkeit prüfen, nach dem Edit Zähl-Check.
- Ungeklärt (nicht gefixt): Insert-Meldung „newContent required" am Dateiende und ReplaceLines
  „fügt ein" — erst messen.
- Einzelner `eclipseRunJavaTests`-Aufruf auf eine Klasse lief einmal in den 5-min-Timeout ohne
  JUnit-Prozess; derselbe Aufruf danach grün. PDE-Messgrößen stehen im Skill `peon-build-test`
  (History-**mtime** schlägt Dateiname; `started` ≠ `tests`; Einzelklassen-Launch meldet „No tests found").

## Bekannte Lint-Altlasten (Bestand)

- Voll-Lint: ~260 `VERWAIST` R-*-Marker (Linter kennt R-Definitionen nicht), `DOPPELT_DEFINIERT`/
  `PRAEFIX_*` in tool-confirmation, default-inheritance/model-config-widget, compact-architektur;
  `UNBELEGT` UC-BAP-1…5, UC-CT-3/5; `UC_OHNE_REGEL` UC-WPV-1…4 (Doc nummeriert `R1…R8`). Kandidat für
  einen Lint-Aufräumzyklus.
- `ZU_LANG`: `docs-linter.md` 1129 Z. · `po-agent-jon.md` 1004 Z. — Split bei Gelegenheit fragen.

## Backlog (nicht gestartet)

- **Search-Agent als vollwertiger interner Agent** (R-LSR-7 🚧) · **Rename-Sicherheit über stabile
  `id()`** (agenten-namen-im-chat.md 🚧).
- **P3:** SSE-Client-Kopien (5×) in Fabrik-Tests extrahieren.
- **P1-Variante:** Cancel-/Fehler-Pfad-Release ohne atomaren Queue-Blick — test-first (⏳).
- Async-Shell-Tool (Paul-Prio) → async Agents; Merge-Check „geteilte disk-Tool-Instanzen" vorher. Die
  geteilte `ShellTool`-Instanz ist mutabel (`setClock`) — mit mehreren gleichzeitigen Agenten gilt das
  für jeden Setter.
- Bug-Triage-Reste: totes MCP-Tool in Spec-Liste, `PoDelegateTool.dispatch`-Catch, ApiRetry-
  Fehlerklassen, Header-State-Leak, Auto-Compact bei Context-Overflow, „Kein `throw` ohne Message".
- Klein: `MutableClock` 8× → Fixture · `AbstractAgent.asyncCall` ohne Aufrufer · Lint-Baseline ·
  `StringUtil.oneLine`-Konsolidierung · `effectiveUrl`-Schnitt.
- Read-Tools: Refresh-Fehler in `refreshScope` wird nur geloggt (Bestand, bewusst nicht in R-RT-1).

## Notizen

- **Kürzungs-Ökonomie:** Doppelungen ÜBER Prompts hinweg kosten keine Tokens (nie zusammen geladen),
  nur Pflege. Kürzen lohnt nur INNERHALB eines Prompt-Texts.
- **Prompt = Absprache, nicht Automat** (Paul): kein Test auf Prompt-Wortlaut — siehe
  `system-prompts.md` „Was ein Prompt-Test prüfen darf".
- **AI Factory** lebt im eigenen Projekt `/aifactory-parent`; das Verzeichnis ist aus diesem Repo
  entfernt, Verweise stehen dort als Text.
- Commit: EXPLIZITE Pfadliste, **kein `Co-Authored-By` und kein KI-Autor**; Pauls WIP nie
  (`AGENTS*.md` Root, `README.md`, `ai-e2e-test/**`, `bugs/**`, `homepage/**` nur auf Ansage);
  `peon-plan/**` ist ungepinnt und wird nach dem Zyklus leer gehalten.
- Lint-Konvention: `docRoots` braucht **alle drei** (core, plugin, root) sonst Schein-`VERWAIST`;
  echte `findings:`-Zeile melden; `idPattern` UC-only **mit** `[a-z]?`; Überschriften in Notiz-Docs nie
  mit einer Regel-ID.
- Agentennamen Jon (PO) · Plan · Dev · Review — Ork-Namen nur Synonym im Glossar; Übersicht der
  System-Prompts `core/docs/system-prompts.md`, Prompt-Edits macht Jon nur zusammen mit Paul.
- Build/Test- und SWT-Fallen stehen in den Skills (`peon-build-test`, `eclipse-dpe`,
  `eclipse-preferences`), nicht hier.
