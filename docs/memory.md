# Open Ends / Memory — Session-Zwischenstand

> Zwischenstand, kein Protokoll: Erledigtes fliegt raus. Commit, Merge und Release macht Paul.

## Stand 2026-12-05

- Review zu `42befb95` (Plan-Werkzeug im Core) abgenommen. Im Working Tree, **uncommitted**:
  Doku-Sweep `overview.md` → `peon-plan/active-plan.md` (`po-agent-jon.md`, `user-context.md`,
  `system-prompts.md`, `plan-dev-agent-design.md`, `agent-tool-filter.md`, `adr/0024`,
  `agent-contract-proposals.md`, `open-points.md`), CHANGELOG-Einträge für den ganzen Commit,
  Arch-Doc-Status ✅, R-PLN-5 um Custom Agents ergänzt, R-PLN-6 = **Inhalt mit dem Auftrag, Pfad als
  standing order** (Paul-Entscheidung; Code: `PoDelegateTool.PLAN_LOCATION` in `dispatch()`,
  `hasPlan` mit `lineSeparator()`), Shell-Hooks als Web-Fabrik-Seam dokumentiert (Plugin verdrahtet
  sie bewusst nicht).
- R-PLN-8 gebaut (Paul-Punkt 1 + „kein Plan?" — Fehler erreichen Jon, nie den Agenten):
  `ProjectPlanTool.answer(Supplier)` beantwortet jeden Port-Fehler einzeilig
  (`StringUtil.exceptionChain`) an Agent **und** `onProblem`, Cancel wird durchgereicht;
  `planImplemented`/`planPark` ohne Plan ebenso; `buildWithDev`/`reviewPlanAgent` laufen bei
  Lesefehler ohne Inhalt weiter. Core-Suite 1758 Tests / 0 Failures, drei Mutationen rot belegt,
  Lint 42 findings = Baseline; Plugin-Seite siehe Punkt 3 (493/493).
- Mein Diff-Befund zu `planUpdate` war **falsch und zurückgenommen**: jedes Update-Werkzeug
  (`diskEditFile:149`, `eclipseEditFile:137`, `diskReplaceLines:127`) gibt Voll-Inhalt, `SimpleDiff`
  trimmt — in `plan-tool.md` R-PLN-1 festgehalten, damit niemand „zurückrepariert".
- Skill-Buchung: `peon-build-test` um die `lintDocsAndTests`-Root-Falle ergänzt (falsche Roots =
  ~800 Schein-Findings statt Baseline 42), Ledger-Zeilen in `.agents/skills/wiki/skill-impact.md`.
- Nachlese mit Paul zu klären: `docs/open-points.md` „2026-12-05 — Nachlese Plan-Werkzeug".

## Nächste Schritte

1. Commits auf `main` (Paul-Anweisung „alles in einem", **nicht gepusht**): `cebb01ba` (25 Dateien,
   R-PLN-8 + Doku-Sweep + CHANGELOG) und `0b1b1190` (nur meine Rücknahme nach Pauls Gegenprobe).
   Offen für Paul: ⏳ O-PLN-1 (Jon löscht die geparkte Datei nach der Wiederaufnahme), O-PLN-3 (Team
   ohne `planImplemented`), O-PLN-5 (kein Plan-Werkzeug öffnet geschlossenes Projekt); dazu die zwei
   ❓ in `docs/open-points.md` (verlorene Recursive-Refresh-Assertion, Pfadformat im Werkzeug-Text).
2. ✅ steht: Core 1758/0, Plugin-Suite zweimal 493/493 (11:59 und 12:29), Werkzeugzahl == `started`.
3. PDE-Umgebung repariert (2026-12-05, Dev gemessen, ich verifiziert): meine frühere Vermutung
   `junit-workspace` war falsch (Altbestand 16.11.). Runtime-Workspace war
   `/Users/sterlp/eclipse-workspace/.metadata/peon-test-ws`, dort hing `test_project` per `.location`
   am toten Pfad `/Users/sterlp/dev/workset/peon-ai/test_project` → 19 Suites mit 0 gestarteten
   Tests. Der Workspace ist umgezogen und frisch neu angelegt (Backup danach gelöscht), seither
   `PlanFileViewTest` 7/7, `AgentContextComponentTest` 13/13, `PeonAiServiceTest` 86/86, ganze Suite
   **493/493, 0 Failures** in 28 s. Prozedur im Skill `peon-build-test`.
   Nebenbefund als ❓ in `docs/open-points.md`: `eclipseRunJavaTests` druckt die Zahl der GESTARTETEN
   Tests plus `Failures: 0` — im kaputten Lauf `Tests: 239 / Failures: 0`, während die History
   `tests=493 started=239` sagte. Meine Deutung „Launch gestorben" ist zurückgenommen (Paul: die JVM
   am Laufende zu beenden ist normal); bleibt die Frage, ob ein Teillauf als solcher genannt werden
   muss — Kandidat R-TD-7.
4. Erster Zyklus mit Skill-`score`: [`skill-evolution-loop.md`](../org.sterl.llmpeon.core/docs/skill-evolution-loop.md)
   R3/R6 ❌ → ✅ erst danach. Vorher messen: unbekannter Frontmatter-Schlüssel `score` bricht weder
   Parser noch `skillList`.
5. langchain4j 1.24.1 + MCP 1.24.1-beta34: IST `1.23.0` / `1.23.0-beta33`, Anker nur `pom.xml:14-15`;
   Target-Platform enthält langchain4j nicht. Erst Probe-Build: neue/umbenannte JARs in
   `org.sterl.llmpeon/lib/` müssen in `Bundle-ClassPath` + `build.properties`.
6. ⏳ Command-Allowlist = eigener Zyklus →
   [`shell-command-allowlist.md`](../org.sterl.llmpeon.core/docs/shell-command-allowlist.md) 🚧.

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

## Beobachtete Tool-Probleme

- `editFile` ersetzt ALLE Treffer → Anker vorher per Grep auf Eindeutigkeit prüfen, danach Zähl-Check.
  Neu (2026-12-05, selbst ausgelöst): `editFile` verschluckt den **alten** Text, wenn die neue
  Zeichenkette mit dem Anker endet und der folgende Block neu beginnt — hier verschwand der
  Fetteinleiter `**2026-10-17 …**` in `shell-tool.md`, gemeldet als „replaced 1 occurrence".
  Regel bleibt: Bereich zurücklesen, nicht nur die Meldung glauben.
- Ungeklärt: Insert-Meldung „newContent required" am Dateiende, ReplaceLines „fügt ein" — erst messen.
- PDE-Messgrößen stehen im Skill `peon-build-test`.

## Bekannte Lint-Altlasten (Bestand)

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
