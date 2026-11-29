# Open Ends / Memory — Session-Zwischenstand

> Zwischenstand, kein Protokoll: Erledigtes fliegt raus.
> Arbeit auf **`story/2026-11-29-agent-contract-and-shell`** (gepusht bis `3477b2da`). Lokale `main` =
> `798ff56d`, unangetastet; Merge, Release-Schnitt und Tag macht Paul.

## Stand 2026-11-29 — Zyklus abgenommen

- **✅ im Branch:** Agent-Vertrag (R-ACT-2) · **R-TD-6 + UC-TD-5** Shell: ein Ausgang, ein Suffix, Uhr
  über Seam · **R-TF-5 + UC-TF-5** Jon hält die geteilte `ShellTool` · **R8 + UC-WPV-3/4** Jons
  Schreib-Scope (8 Muster, Drift-Test, **wurzellose Pfade**) · **R6** in `shell-tool.md`: Shell arbeitet
  (`grep`, `sed`, `wc`, `tee`, `git`), aber umgeht keine Datei-Grenze · Regel 14b geschlossen.
- **Nach der Review-Runde (Paul + externes PR-Review) gebaut:** `AllowlistWriteValidator` setzt die
  Wurzel vor den normalisierten Pfad — vorher liefen `.peon/…`, `.agents/…`, `docs/modell.yml` gegen die
  Wand, weil `*/docs/*` ein literals `/` verlangt (`9c3b3f78`, Test `jonWritesRootRelativeSettingsToo`).
  Prompt `po-delegation.md`: pauschales „suchen" aus der Delegation genommen, ein Shell-Satz dafür,
  „Rutscht der Chat voll …" gestrichen; `AiPoAgentTest:66-69` pinnt die Grenzlinie des Satzes
  (Mutation bewiesen) · `async-tool-contract.md`: fehlender ` ```mermaid `-Fence und zwei klebende
  `sequenceDiagram`-Blöcke → eines, `wait()` statt `awaitResult()`.
- **Doku-Hausarbeit:** alte `@Tool`-Zitate ersetzt (`shell-command-allowlist.md`,
  `output-trim-service.md` → Verweis auf R6), `po-agent-jon.md` R3 auf UC-WPV-4 + R6 nachgezogen,
  UC-TF-5 hält fest, dass der `ALWAYS`-Fall durch **Composition** gedeckt ist
  (`jonSharesTheConfirmedShellInstance` + `ShellApprovalServiceTest.always_alwaysPrompts`) — kein
  dritter Test.
- **Gates:** Core **1649/0** (Surefire **1630**) · Plugin-Suite 501/0/67 skipped · Build 0 Errors ·
  Eclipse-Warnungen **4** (alle Absprache) · `lintDocsAndTests` UC-only (`UC-[A-Z]+-\d+[a-z]?`)
  **33 = neue Basis** (UC-WPV-4 bringt `UC_OHNE_REGEL` wie UC-WPV-1…3), kein `VERWAIST`, kein
  `UNBELEGT_ERLEDIGT`. Lint braucht **alle drei** `docRoots`, sonst Schein-`VERWAIST`.
- **Uncommitted mit Absicht:** `docs/memory.md` (diese Datei), Root-`AGENTS.md` (Pauls Date i.S. Zeile
  zu `eclipse*`-Pfaden), `shell-tool.md` R6-Marker auf ✅ (Folgcommit).

## Offen — nächste Schritte

1. ❓ **Paul: PDE-Umgebung.** `/Users/sterlp/junit-workspace/test_project` ist weg, die `.location`
   zeigt noch darauf → Live-PDE-Launch startet **0 Tests**, SWT-Tests laufen nur im Headless-Skip.
   Runtime-Workspace neu anlegen oder löschen lassen?
2. ❓ **Paul: Release.** `[Unreleased]` im Changelog auf Version schneiden, Branch squash-mergen,
   danach Sicherungs-Ref `backup/pre-rebase-main-2026-11-29` löschen.
3. ⏳ **Command-Allowlist** (welches Kommando ein Agent absetzen darf) = eigener Zyklus →
   `shell-command-allowlist.md` 🚧. Harte Grenze gegen „Shell schreibt überall" gibt es erst damit.
4. **Pauls WIP, nie committen:** `AgentsTool.java` (+ veralteter Kommentar `:33` „don't touch, don't
   commit" — Datei ist committet), `AsyncMonitor.java`, `ShellTool.java` (seine `@Tool`-Fassung), fünf
   Core-Dateien mit je `-@SuppressWarnings("null")`.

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
5. ❓ **Prompt-Vertauscher fällt nicht auf**: `review-agent.md` wurde in `b2b38974` mit dem Inhalt von
   `developer.md` überschrieben (kein Build-Signal), geheilt in `a5de911d`. Vorschlag: Test, der je
   Prompt-Datei ihre Rollen-Kennzeile prüft (der `po-delegation`-Pin aus C16 ist der erste Baustein).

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
- PDE-Messgrößen stehen im Skill `peon-build-test` (History-**mtime** schlägt Dateiname;
  `started` ≠ `tests`; Einzelklassen-Launch meldet „No tests found").

## Bekannte Lint-Altlasten (Bestand)

- Voll-Lint: ~260 `VERWAIST` R-*-Marker (Linter kennt R-Definitionen nicht), `DOPPELT_DEFINIERT`/
  `PRAEFIX_*` in tool-confirmation, default-inheritance/model-config-widget, compact-architektur;
  `UNBELEGT` UC-BAP-1…5, UC-CT-3/5; `UC_OHNE_REGEL` UC-WPV-1…3 (Doc nummeriert `R1…R8`). Kandidat für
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
  nur Pflege. Kürzen lohnt nur INNERHALB eines Prompts.
- **Prompt-Pins über Zeilengrenzen hinweg schlagen fehl** — `contains` pinnt eine Zeile, nicht einen
  Satz, der im Markdown umbricht (C16-Nebenbefund).
- **AI Factory** lebt im eigenen Projekt `/aifactory-parent` — `llmpeon-parent/aifactory/` = Reste.
- Commit: EXPLIZITE Pfadliste, **kein `Co-Authored-By` und kein KI-Autor**; Pauls WIP nie
  (`AGENTS*.md` Root, `README.md`, `ai-e2e-test/**`, `bugs/**`, `homepage/**` nur auf Ansage);
  `peon-plan/**` ist ungepinnt und wird nach dem Zyklus leer gehalten.
- Lint-Konvention: `docRoots` braucht **alle drei** (core, plugin, root) sonst Schein-`VERWAIST`;
  echte `findings:`-Zeile melden; `idPattern` UC-only **mit** `[a-z]?`; Überschriften in Notiz-Docs nie
  mit einer Regel-ID.
- Agentennamen Jon (PO) · Plan · Dev · Review — Ork-Namen nur Synonym im Glossar; Übersicht der
  System-Prompts `core/docs/system-prompts.md`, Prompt-Edits macht Jon selbst.
- Build/Test- und SWT-Fallen stehen in den Skills (`peon-build-test`, `eclipse-dpe`,
  `eclipse-preferences`), nicht hier.
