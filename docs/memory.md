# Open Ends / Memory — Session-Zwischenstand

> Zwischenstand, kein Protokoll: Erledigtes fliegt raus.
> Arbeit auf **`story/2026-11-29-agent-contract-and-shell`** (gepusht). Lokale `main` = `798ff56d`,
> unangetastet; Merge, Release-Schnitt und Tag macht Paul.

## Stand 2026-11-29 — Zyklus abgenommen

- **✅ im Branch:** Agent-Vertrag (R-ACT-2) · **R-TD-6 + UC-TD-5** Shell: ein Ausgang, genau ein
  Suffix, Uhr über Seam statt `mockStatic` · **R-TF-5 + UC-TF-5** Jon hält die geteilte `ShellTool`
  (Nachweis über den echten Agent-Filter) · **R8 + UC-WPV-3** Jons Schreib-Scope = Doku überall +
  Einstellungen an ihrem Ort, Prompt und Musterliste halten sich gegenseitig (R6-Drift-Test) ·
  Prompt „Jon hat `compactSession`" · **Regel 14b geschlossen** (`!` und normale Nachricht kommen an der
  Turn-Grenze an, Rundenlimits sind ausdrücklich kein SOLL).
- **Eclipse-Warnungen 41 → 4.** Behalten, weil Absprache: `feature.xml`-id `llmpeon-feature`,
  `build.properties` `resources/`, zwei ungenutzte Imports in Pauls WIP `AgentsTool.java`.
- **Gates:** Core 1649/0 (Surefire 1630) · Plugin-Suite 501/0/67 skipped · Build 0 Errors ·
  `lintDocsAndTests` UC-only (`UC-[A-Z]+-\d+[a-z]?`) **32 = Basis**, kein `VERWAIST`,
  kein `UNBELEGT_ERLEDIGT`.
- **Doc-Hausarbeit:** Scope steht nur noch in R8 (`core/docs/index.md`, `po-agent-jon.md` R2/R3,
  ADR-0022, ADR-0067 nachgezogen; ADR-0022 sagt jetzt **normalisierter** Pfad statt raw) ·
  Changelog + `homepage/src/setup/peon-po.md` · ADR-0080 zurückgeholt.

## Offen — nächste Schritte

1. ❓ **Paul: PDE-Umgebung.** `/Users/sterlp/junit-workspace/test_project` ist weg, die `.location`
   aus 11/2026 zeigt noch darauf → Live-PDE-Launch startet **0 Tests**. Runtime-Workspace neu
   anlegen oder löschen lassen? Bis dahin laufen SWT-Tests nur im Headless-Skip.
2. ❓ **Paul: Release.** `[Unreleased]` im Changelog auf Version schneiden, Branch squash-mergen,
   danach Sicherungs-Ref `backup/pre-rebase-main-2026-11-29` löschen.
3. ⏳ **Command-Allowlist** (welches Kommando ein Agent absetzen darf) = eigener Zyklus →
   `shell-command-allowlist.md` 🚧.
4. **Pauls WIP, nie committen:** `AgentsTool.java` + `AsyncMonitor.java` (sein „don't commit"-Kommentar)
   und fünf Core-Dateien mit je einem `-@SuppressWarnings("null")` — Core hat keine JDT-Null-Analyse,
   die Annotationen waren wirkungslos.

### Offen aus der Prompt-Runde (Core, Paul entscheidet)

1. ❓ **Drei Schreiber auf der Plan-Datei**: Plan (Eigentümer), Dev (Increments-Status), Review
   (`## Review findings`). Geregelt nur per Sektionskonvention, funktioniert weil nie gleichzeitig.
   Jon-Empfehlung: als ADR im Core festhalten, nicht als weitere Prompt-Zeile.
2. ❓ **Core-Nebenbefund H4** (aus Review, nicht selbst nachgemessen): externes `compact()` läuft
   bei fehlgeschlagenem CAS weiter und macht `memory.clear()` mitten im Tool-Loop
   (`AbstractAgent.java:498-513` vs. `:566`) — möglicher Message-Verlust im laufenden Turn.
   Gehört in die Core-Docs, noch nirgends erfasst. Dazu H1 (Interface ~45 Methoden), H5
   (`takeAllMessages` wirft undokumentiert), M1 (`drainQueue()` verliert Anhänge).
3. ❓ Nicht angefasst, bewusst: `po-delegation.md` Schritt 4 (37 Z. Fließtext) und `po.md` ADR-
   Absatz — Bestand, separat und gemessen angehen.
4. ❓ `review-agent.md` (161 Z.) nach einigen Zyklen auf tote Checklistenpunkte messen.
5. ❓ **Prompt-Vertauscher fällt nicht auf**: `review-agent.md` wurde in `b2b38974` mit dem Inhalt
   von `developer.md` überschrieben (gleicher Dateikopf, kein Build-Signal), geheilt in `a5de911d`.
   Jon-Vorschlag: Test, der je Prompt-Datei ihre Rollen-Kennzeile prüft.

## Offen für Paul (je eine Frage / Bestätigung)

1. ❓ Altbestand Reparatur-Zyklus: Edit-Tool-Falle (upstream melden?), manuelle Nachweise.
2. ❓ Status-Bug „waiting for AI... verschwindet bei File-Read" → open-points.md, erst messen.

## Beobachtete Tool-Probleme

- Ungeklärt (nicht gefixt): Insert-Meldung „newContent required" am Dateiende und ReplaceLines
  „fügt ein" — erst messen.
- PDE-Messgrößen stehen im Skill `peon-build-test` (History-**mtime** schlägt Dateiname;
  `started` ≠ `tests`; Einzelklassen-Launch meldet „No tests found").

## Bekannte Lint-Altlasten (Bestand)

- Voll-Lint: ~260 `VERWAIST` R-*-Marker (Linter kennt R-Definitionen nicht → open-points ❓
  „R-*-Regeln haben kein Linter-Gate"), `DOPPELT_DEFINIERT`/`PRAEFIX_*` in tool-confirmation,
  default-inheritance/model-config-widget, compact-architektur; `UNBELEGT` UC-BAP-1…5, UC-CT-3/5;
  `UC_OHNE_REGEL` UC-WPV-1/2/3 (das Doc nummeriert `R1…R8`, nicht `R-WPV-n`).
  Kandidat für einen Lint-Aufräumzyklus.
- `ZU_LANG`: `docs-linter.md` 1129 Z. · `po-agent-jon.md` 1002 Z. — Split bei Gelegenheit fragen.

## Backlog (nicht gestartet)

- **Search-Agent als vollwertiger interner Agent** (R-LSR-7 🚧) · **Rename-Sicherheit über
  stabile `id()`** (agenten-namen-im-chat.md 🚧).
- **P3:** SSE-Client-Kopien (5×) in Fabrik-Tests extrahieren.
- **P1-Variante:** Cancel-/Fehler-Pfad-Release ohne atomaren Queue-Blick — test-first (⏳).
- Async-Shell-Tool (Paul-Prio) → async Agents; Merge-Check „geteilte disk-Tool-Instanzen" vorher.
  Dabei mitnehmen: die geteilte `ShellTool`-Instanz ist mutabel (`setClock`) — mit mehreren
  gleichzeitigen Agenten gilt das für jeden Setter.
- Bug-Triage-Reste: totes MCP-Tool in Spec-Liste, `PoDelegateTool.dispatch`-Catch, ApiRetry-
  Fehlerklassen, Header-State-Leak, Auto-Compact bei Context-Overflow,
  „Kein `throw` ohne Message".
- Klein: `MutableClock` 8× → Fixture · `AbstractAgent.asyncCall` ohne Aufrufer · Lint-Baseline ·
  `StringUtil.oneLine`-Konsolidierung · `effectiveUrl`-Schnitt.
- Read-Tools: Refresh-Fehler in `refreshScope` wird nur geloggt (Bestand, bewusst nicht in R-RT-1).

## Notizen

- **Kürzungs-Ökonomie:** Doppelungen ÜBER Prompts hinweg kosten keine Tokens (nie zusammen geladen),
  nur Pflege. Kürzen lohnt nur INNERHALB eines Prompts.
- **AI Factory** lebt im eigenen Projekt `/aifactory-parent` — `llmpeon-parent/aifactory/` = Reste.
- Commit: EXPLIZITE Pfadliste, **kein `Co-Authored-By` und kein KI-Autor**; Pauls WIP nie
  (`AGENTS*.md` Root, `README.md`, `ai-e2e-test/**`, `bugs/**`, `homepage/**` nur auf Ansage);
  `peon-plan/**` ist ungepinnt und wird nach dem Zyklus leer gehalten.
- Lint-Konvention: `docRoots` braucht **alle drei** (core, plugin, root) sonst meldet der Lint
  Schein-`VERWAIST` für die Plugin-UCs; echte `findings:`-Zeile melden; `idPattern` UC-only **mit**
  `[a-z]?`; Überschriften in Notiz-Docs nie mit einer Regel-ID.
- Agentennamen Jon (PO) · Plan · Dev · Review — Ork-Namen nur Synonym im Glossar; Übersicht der
  System-Prompts `core/docs/system-prompts.md`, Prompt-Edits macht Jon selbst.
- Build/Test- und SWT-Fallen stehen in den Skills (`peon-build-test`, `eclipse-dpe`,
  `eclipse-preferences`), nicht hier.
