# Open Ends / Memory — Session-Zwischenstand

> Zwischenstand, kein Protokoll: Erledigtes fliegt raus. Commit, Merge und Release macht Paul.

## Stand 2026-11-30

- Prompt-Runde 3 abgeschlossen (Jon-Prompts 379 Zeilen: `po.md` 90 · `doc-method.md` 143 ·
  `po-delegation.md` 147). Neu: Skill-`score` je Skill + höchstens ein neuer Skill je Zyklus (auch
  im globalen Skill `~/.agents/skills/skill-evolution`, optional), ein Plan je Feature/Bereich mit
  Freigabe je Inkrement, Rolle-Kopf = Golden Record + Verantwortung gegenüber dem User.
- Prompt-Tests prüfen nur Einsatz und kein offenes `${…}`, kein Wortlaut-Pin — Regel in
  [`system-prompts.md`](../org.sterl.llmpeon.core/docs/system-prompts.md). Vorschläge stehen in
  `proposals/`, nie in `docs/`.

## Nächste Schritte

1. Erster Zyklus mit Skill-`score`: [`skill-evolution-loop.md`](../org.sterl.llmpeon.core/docs/skill-evolution-loop.md)
   R3/R6 ❌ → ✅ erst danach. Vorher messen: unbekannter Frontmatter-Schlüssel `score` bricht weder
   Parser noch `skillList` (`buildShortInfo` zeigt nur name/description/source).
2. langchain4j 1.24.1 + MCP 1.24.1-beta34: IST `1.23.0` / `1.23.0-beta33`, Anker nur `pom.xml:14-15`;
   Target-Platform enthält langchain4j nicht. Erst Probe-Build: neue/umbenannte JARs in
   `org.sterl.llmpeon/lib/` müssen in `Bundle-ClassPath` + `build.properties`.
3. ❓ Paul: PDE-Umgebung — `/Users/sterlp/junit-workspace/test_project` fehlt, `.location` zeigt
   noch darauf → Live-PDE-Launch startet 0 Tests.
4. ⏳ Command-Allowlist = eigener Zyklus →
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
- Ungeklärt: Insert-Meldung „newContent required" am Dateiende, ReplaceLines „fügt ein" — erst messen.
- PDE-Messgrößen stehen im Skill `peon-build-test`.

## Bekannte Lint-Altlasten (Bestand)

- Voll-Lint: ~260 `VERWAIST` R-*-Marker (Linter kennt R-Definitionen nicht), `DOPPELT_DEFINIERT`/
  `PRAEFIX_*` in tool-confirmation, default-inheritance/model-config-widget, compact-architektur;
  `UNBELEGT` UC-BAP-1…5, UC-CT-3/5; `UC_OHNE_REGEL` UC-WPV-1…4. Kandidat für einen Lint-Aufräumzyklus.
- `ZU_LANG`: `docs-linter.md` 1129 Z. · `po-agent-jon.md` 1004 Z. — Split bei Gelegenheit fragen.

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
- AI Factory lebt im eigenen Projekt `/aifactory-parent`; Verweise stehen hier nur als Text.
- Commit: explizite Pfadliste, kein `Co-Authored-By`/KI-Autor; Pauls WIP nie (`AGENTS*.md` Root,
  `README.md`, `ai-e2e-test/**`, `bugs/**`, `homepage/**` nur auf Ansage); `peon-plan/**` nach dem
  Zyklus leer.
- Lint-Konvention: `docRoots` braucht core, plugin und root, sonst Schein-`VERWAIST`; `idPattern`
  UC-only mit `[a-z]?`; Überschriften in Notiz-Docs nie mit einer Regel-ID.
- Agentennamen Jon (PO) · Plan · Dev · Review; Übersicht der System-Prompts
  `core/docs/system-prompts.md`, Prompt-Edits macht Jon nur zusammen mit Paul.
- Build/Test- und SWT-Fallen stehen in den Skills (`peon-build-test`, `eclipse-dpe`,
  `eclipse-preferences`).
