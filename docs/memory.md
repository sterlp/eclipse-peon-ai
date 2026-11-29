# Open Ends / Memory — Session-Zwischenstand

> Zwischenstand, kein Protokoll: Erledigtes fliegt raus.
> Arbeit läuft auf **main** (== `origin/main` + lokaler `clean commit`); Paul committet und released selbst.

## Laufend 2026-11-29 — WIP-Sichtung, wartet auf Paul

- `git pull --rebase` war abgestürzt (Konflikt `docs/memory.md` + dirty tree) → von Jon gelöst und
  manuell fertiggestellt: **HEAD `798ff56d`** auf main, ahead 1; Sicherung `backup/pre-rebase-main-2026-11-29`.
- Gates grün: Core 1647/0 (Surefire 1628), Plugin 501/0/67 skipped, Lint ohne neue Finding.
  Achtung: `eclipseRunJavaTests` meldete beim Plugin „239/0" bei `tests=501` — History-XML gegenprüfen.
- Sichtung + Freigabeliste: **`peon-plan/change-list-2026-11-29.md`** (Review-Fulltext: `peon-plan/overview.md`,
  Verdict CONCERNS, kein BUG). Nichts am WIP geändert, kein Commit, kein Push.
- Offen (Paul): Jon-Shell freigeben inkl. `homepage/`? · H4-Widerspruch `!`-Bug ·
  Nachzieh-Runde (H3/L1/L2/M2/M4/M5) in einem Auftrag · Backup-Ref löschen?

Befund zur Kürzungs-Ökonomie: Doppelungen ÜBER Prompts hinweg kosten keine Tokens (nie zusammen
geladen), nur Pflege. Kürzen lohnt nur INNERHALB eines Prompts.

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

## Stand 2026-11-20

- Kein laufender Zyklus. R-SEL-6, R-PT-3, R-RT-1 ✅ — Release durch Paul.
- **AI Factory lebt im eigenen Projekt `/aifactory-parent`** — `llmpeon-parent/aifactory/` = Reste.

## Offen für Paul (je eine Frage / Bestätigung)

1. ❓ **ADR-0080 (Modell-Combo) ist weg, die Entscheidung gilt weiter:** Code flusht die offene
   Combo-Eingabe nur vor dem Agentenwechsel (`AIChatView.java:502` = einziger Aufrufer von
   `commitPendingModel()`, `refreshModelSelector()` flusht bewusst nicht). Jon-Frage: ADR-0080
   wiederherstellen (wurde gegen Jon-Empfehlung entschieden) oder verloren lassen?
2. ❓ Altbestand Reparatur-Zyklus: Edit-Tool-Falle (upstream melden?), manuelle Nachweise.
3. ❓ Status-Bug „waiting for AI... verschwindet bei File-Read" → open-points.md, erst messen.

## Beobachtete Tool-Probleme

- Ungeklärt (nicht gefixt): Insert-Meldung „newContent required" am Dateiende und ReplaceLines
  „fügt ein" — erst messen.
- PDE-Einzellauf `EclipseWorkspaceWriteFileToolTest` lief einmal in 5-min-Timeout (nach mehreren
  PDE-Läufen), danach grün — erst bei Wiederholung untersuchen.

## Bekannte Lint-Altlasten (Bestand)

- Voll-Lint: ~260 `VERWAIST` R-*-Marker (Linter kennt R-Definitionen nicht → open-points ❓
  „R-*-Regeln haben kein Linter-Gate"), `DOPPELT_DEFINIERT`/`PRAEFIX_*` in tool-confirmation,
  default-inheritance/model-config-widget, compact-architektur; `UNBELEGT` UC-BAP-1…5, UC-CT-3/5;
  `UC_OHNE_REGEL` UC-WPV-1/2. Kandidat für einen Lint-Aufräumzyklus.

## Backlog (nicht gestartet)

- **Search-Agent als vollwertiger interner Agent** (R-LSR-7 🚧) · **Rename-Sicherheit über
  stabile `id()`** (agenten-namen-im-chat.md 🚧).
- **P3:** SSE-Client-Kopien (5×) in Fabrik-Tests extrahieren.
- **P1-Variante:** Cancel-/Fehler-Pfad-Release ohne atomaren Queue-Blick — test-first (⏳).
- Async-Shell-Tool (Paul-Prio) → async Agents; Merge-Check „geteilte disk-Tool-Instanzen" vorher.
- Bug-Triage-Reste: totes MCP-Tool in Spec-Liste, `PoDelegateTool.dispatch`-Catch, ApiRetry-
  Fehlerklassen, Header-State-Leak, Auto-Compact bei Context-Overflow, Warnungs-Aufräum-Zyklus,
  „Kein `throw` ohne Message".
- Klein: `MutableClock` 8× → Fixture · `AbstractAgent.asyncCall` ohne Aufrufer · Lint-Baseline ·
  `StringUtil.oneLine`-Konsolidierung · `effectiveUrl`-Schnitt.
- Read-Tools: Refresh-Fehler in `refreshScope` wird nur geloggt (Bestand, bewusst nicht in R-RT-1).

## Notizen

- Commit: EXPLIZITE Pfadliste; Pauls WIP nie (`AGENTS*.md` Root, `README.md`, `ai-e2e-test/**`,
  `bugs/**`, `homepage/**` nur auf Ansage); `peon-plan/**` ist ungepinnt und wird bewusst leer
  gehalten.
- Lint-Konvention: `docRoots`/`testRoots` weglassen = Auto-Discovery; echte `findings:`-Zeile
  melden; `idPattern` UC-only **mit** `[a-z]?`; Überschriften in Notiz-Docs nie mit einer Regel-ID.
- Agentennamen Jon (PO) · Plan · Dev · Review — Ork-Namen nur Synonym im Glossar; Übersicht der
  System-Prompts `core/docs/system-prompts.md`, Prompt-Edits macht Jon selbst.
- Build/Test- und SWT-Fallen stehen in den Skills (`peon-build-test`, `eclipse-dpe`,
  `eclipse-preferences`), nicht hier.
