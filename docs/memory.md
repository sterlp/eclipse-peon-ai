# Open Ends / Memory — Session-Zwischenstand

> Zwischenstand, kein Protokoll: Erledigtes fliegt raus.
> Arbeit auf `main` == `origin/main` = `86b0803c` — PR #181 squash-merged, Tag `2.18.0` (lokal und auf
> origin). Paul merged, taggt und released selbst; Sicherungs-Refs räumt er auf.

## Stand 2026-11-29 — Zyklus gemergt (2.18.0)

- Prompt-Runde abgeschlossen: `po.md` 95 + `doc-method.md` 145 + `po-delegation.md` 155 = 395 Zeilen
  (Ausgang 413; +2 durch Pauls R15 „immer Squash"). Der Delegationsvertrag sitzt jetzt in den
  `@Tool`-Descriptions von `planWithPlanAgent`/`askDev`/`buildWithDev`/`reviewPlanAgent`, die
  Rollentexte bleiben im Prompt. Nebenbefund behoben: `compactPlan`/`compactDev` warben für die
  Phantom-Werkzeuge `resetPlan`/`resetDev`.
- Prompt-Tests prüfen nur Einsatz (Assembly gegen die geladene Ressource) und kein offenes `${…}` —
  kein Wortlaut-Pin. Regel in
  [`system-prompts.md`](../org.sterl.llmpeon.core/docs/system-prompts.md) „Was ein Prompt-Test prüfen
  darf". Vorschläge stehen in `proposals/`, nie in `docs/`.
- Letzte Gates vor dem Merge: Core 1646 / 0 / 19 (Surefire 1627 / 0 / 0) · Plugin-Suite 501 / 0 / 67
  skipped · Build 0 Errors · Eclipse-Warnungen 4 · `lintDocsAndTests` UC-only 33 = Basis, kein
  `VERWAIST` / `UNBELEGT_ERLEDIGT`.
- Paul 21:47: Formatierung in Agenten-Texten ist Ballast — kein fetter Markup in Prompts, Docs und
  Vorschlägen; Backticks nur, wo sie ein Werkzeug oder eine Datei bezeichnen. Auf diesem Branch
  umgesetzt für die sieben Agenten-Prompts (`po`, `doc-method`, `po-delegation`, `planner`, `paco`,
  `review-agent`, `scaffold-agent`): Zeilenzahl unverändert, Text bis auf die Sternchen identisch
  (Invarianz über `tr -d '*'` gegen HEAD gemessen), Pfad-Globs unangetastet. `po-tutorial.md` und
  `scaffold-tutorial.md` bewusst verschont — die sieht der Nutzer im Chat.

## Nächste Schritte

1. Prompt-Runde 2 auf `story/2026-11-29-prompt-round-2-proposals` — Stand `po.md` 96,
   `doc-method.md` 145, `po-delegation.md` 150. Delegation sind jetzt zwei Sätze: in der
   Rollen-Grenze bei Dev „Delegiere auch mechanische oder mehrstufige Shell-Aufgaben an ihn." und als
   Default „Delegieren ist der Default: selbst machst du nur, was dir Tokens spart." „dir" ist Jon
   selbst — das Playbook geht nur in `AiPoAgent`. Vergleichsgröße bleibt sein Context, nicht der des
   Agenten, sonst wäre die Ausnahme fast immer erfüllt, weil der Agent seinen eigenen bezahlt. Warum in `po.md` „Rolle": „Docs sind deine Arbeit,
   dein Context trägt Gespräch und Design — alles andere delegierst du." Offen: P2–P6
   (`proposals/po-prompt-round-2-2026-11-29.md`).
2. langchain4j 1.24.1 + MCP 1.24.1-beta34 ins nächste Release (Paul 17:55, nicht 2.18.0).
   IST `1.23.0` / `1.23.0-beta33`, Anker = nur `pom.xml:14-15`; Target-Platform enthält langchain4j
   nicht, `includeAllDependencies=false`. Eigener Branch von `main`, erst Probe-Build: neue/umbenannte
   JARs in `org.sterl.llmpeon/lib/` müssen in `Bundle-ClassPath` (56 Einträge) + `build.properties`.
   Eine 2.x-Linie gibt es nicht.
3. ❓ CHANGELOG schneidet sich noch nicht: Tag `2.18.0` sitzt auf `86b0803c`, die Einträge stehen aber
   weiter unter `## [Unreleased]` (Konvention der Vorgänger: `## [2.17.3] - 16.11.2026`). Nachziehen
   oder Pauls Release-Schritt?
4. ❓ Ast-Aufräumen: `story/2026-11-29-agent-contract-and-shell` (lokal + remote, Inhalt == `main`,
   nichts Einziges) und `backup/pre-rebase-main-2026-11-29` (`79c2b18b`, nicht in `main` enthalten).
5. ❓ Paul: PDE-Umgebung. `/Users/sterlp/junit-workspace/test_project` ist weg, die `.location` zeigt
   noch darauf → Live-PDE-Launch startet 0 Tests, SWT-Tests laufen nur im Headless-Skip.
6. ⏳ Command-Allowlist (welches Kommando ein Agent absetzen darf) = eigener Zyklus →
   [`shell-command-allowlist.md`](../org.sterl.llmpeon.core/docs/shell-command-allowlist.md) 🚧. Eine
   harte Grenze gegen „Shell schreibt überall" gibt es erst damit.

### Offen aus der Prompt-Runde (Core, Paul entscheidet)

1. ❓ Drei Schreiber auf der Plan-Datei: Plan (Eigentümer), Dev (Increments-Status), Review
   (`## Review findings`). Geregelt nur per Sektionskonvention. Jon-Empfehlung: ADR im Core, keine
   weitere Prompt-Zeile.
2. ❓ Core-Nebenbefund H4: externes `compact()` läuft bei fehlgeschlagenem CAS weiter und macht
   `memory.clear()` mitten im Tool-Loop (`AbstractAgent.java:498-513` vs. `:566`) — möglicher
   Message-Verlust im laufenden Turn. Gehört in die Core-Docs, noch nirgends erfasst. Dazu H1
   (Interface ~45 Methoden), H5 (`takeAllMessages` wirft undokumentiert), M1 (`drainQueue()` verliert
   Anhänge).
3. ❓ Nicht angefasst, bewusst: `po-delegation.md` Schritt 4 (37 Z. Fließtext) und der ADR-Absatz in
   `po.md` — Bestand, separat und gemessen angehen.
4. ❓ `review-agent.md` (161 Z.) nach einigen Zyklen auf tote Checklistenpunkte messen.
5. ❓ Prompt-Vertauscher: `review-agent.md` wurde in `b2b38974` mit dem Inhalt von `developer.md`
   überschrieben (gleicher Dateikopf, kein Build-Signal), geheilt in `a5de911d`. Kein Test (Paul);
   Schutz bleibt der gemeinsame Blick auf die Diff — offene Frage, ob `docs/system-prompts.md` je Datei
   ihre Rolle festschreibt, damit ein Reviewer den Kopf vergleichen kann.
6. ❓ Rest aus R15: welche Agenten man kompaktiert („groß oder heiß") + kurze Meldung an den User —
   beim nächsten Prompt-Zyklus entscheiden.

## Offen für Paul (je eine Frage / Bestätigung)

1. ❓ Altbestand Reparatur-Zyklus: Edit-Tool-Falle (upstream melden?), manuelle Nachweise.
2. ❓ Status-Bug „waiting for AI... verschwindet bei File-Read" → open-points.md, erst messen.
3. ❓ `!`-Marker: in meinem Harness-Block steht Pauls Text ohne `!` — Regel 14b sagt „kommt an", die
   Markierung selbst sehe ich nicht. Beobachtung, kein Befund.

## Beobachtete Tool-Probleme

- `editFile` ersetzt ALLE Treffer. Anker `### Fixed` im CHANGELOG → Text 12× eingefügt; als `newString`
  das Wort `null` geschickt → literal 12× eingefügt. Restlos zurückgebaut, aber Regel: Anker vor dem
  Edit per Grep auf Eindeutigkeit prüfen, nach dem Edit Zähl-Check.
- Ungeklärt (nicht gefixt): Insert-Meldung „newContent required" am Dateiende und ReplaceLines
  „fügt ein" — erst messen.
- Einzelner `eclipseRunJavaTests`-Aufruf auf eine Klasse lief einmal in den 5-min-Timeout ohne
  JUnit-Prozess; derselbe Aufruf danach grün. PDE-Messgrößen stehen im Skill `peon-build-test`
  (History-mtime schlägt Dateiname; `started` ≠ `tests`; Einzelklassen-Launch meldet „No tests found").

## Bekannte Lint-Altlasten (Bestand)

- Voll-Lint: ~260 `VERWAIST` R-*-Marker (Linter kennt R-Definitionen nicht), `DOPPELT_DEFINIERT`/
  `PRAEFIX_*` in tool-confirmation, default-inheritance/model-config-widget, compact-architektur;
  `UNBELEGT` UC-BAP-1…5, UC-CT-3/5; `UC_OHNE_REGEL` UC-WPV-1…4 (Doc nummeriert `R1…R8`). Kandidat für
  einen Lint-Aufräumzyklus.
- `ZU_LANG`: `docs-linter.md` 1129 Z. · `po-agent-jon.md` 1004 Z. — Split bei Gelegenheit fragen.

## Backlog (nicht gestartet)

- Search-Agent als vollwertiger interner Agent (R-LSR-7 🚧) · Rename-Sicherheit über stabile `id()`
  (agenten-namen-im-chat.md 🚧).
- P3: SSE-Client-Kopien (5×) in Fabrik-Tests extrahieren.
- P1-Variante: Cancel-/Fehler-Pfad-Release ohne atomaren Queue-Blick — test-first (⏳).
- Async-Shell-Tool (Paul-Prio) → async Agents; Merge-Check „geteilte disk-Tool-Instanzen" vorher. Die
  geteilte `ShellTool`-Instanz ist mutabel (`setClock`) — mit mehreren gleichzeitigen Agenten gilt das
  für jeden Setter.
- Bug-Triage-Reste: totes MCP-Tool in Spec-Liste, `PoDelegateTool.dispatch`-Catch, ApiRetry-
  Fehlerklassen, Header-State-Leak, Auto-Compact bei Context-Overflow, „Kein `throw` ohne Message".
- Klein: `MutableClock` 8× → Fixture · `AbstractAgent.asyncCall` ohne Aufrufer · Lint-Baseline ·
  `StringUtil.oneLine`-Konsolidierung · `effectiveUrl`-Schnitt.
- Read-Tools: Refresh-Fehler in `refreshScope` wird nur geloggt (Bestand, bewusst nicht in R-RT-1).

## Notizen

- Kürzungs-Ökonomie: Doppelungen ÜBER Prompts hinweg kosten keine Tokens (nie zusammen geladen), nur
  Pflege. Kürzen lohnt INNERHALB eines Prompt-Texts — und in Zeichen, nicht nur in Zeilen: fetter
  Markup ist reine Dekoration für ein LLM. Bilanz immer als Netto über die zusammen geladenen Dateien.
- Prompts laden einmal pro JVM-Start (`AiPoAgent.java:45-50`, `static final`) → Prompt-Änderungen
  wirken erst nach Neustart; die Live-PDE-Instanz braucht zusätzlich `mvn package`, weil
  `org.sterl.llmpeon/lib/llmpeon-core.jar` nicht getrackt und von `eclipseBuildProject` nicht erneuert
  wird.
- Prompt = Absprache, nicht Automat (Paul): kein Test auf Prompt-Wortlaut — siehe `system-prompts.md`
  „Was ein Prompt-Test prüfen darf".
- AI Factory lebt im eigenen Projekt `/aifactory-parent`; das Verzeichnis ist aus diesem Repo
  entfernt, Verweise stehen dort als Text.
- Commit: EXPLIZITE Pfadliste, kein `Co-Authored-By` und kein KI-Autor; Pauls WIP nie (`AGENTS*.md`
  Root, `README.md`, `ai-e2e-test/**`, `bugs/**`, `homepage/**` nur auf Ansage); `peon-plan/**` ist
  ungepinnt und wird nach dem Zyklus leer gehalten.
- Lint-Konvention: `docRoots` braucht alle drei (core, plugin, root) sonst Schein-`VERWAIST`; echte
  `findings:`-Zeile melden; `idPattern` UC-only mit `[a-z]?`; Überschriften in Notiz-Docs nie mit einer
  Regel-ID.
- Agentennamen Jon (PO) · Plan · Dev · Review — Ork-Namen nur Synonym im Glossar; Übersicht der
  System-Prompts `core/docs/system-prompts.md`, Prompt-Edits macht Jon nur zusammen mit Paul.
- Build/Test- und SWT-Fallen stehen in den Skills (`peon-build-test`, `eclipse-dpe`,
  `eclipse-preferences`), nicht hier.
