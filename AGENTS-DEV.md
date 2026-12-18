# AGENTS-DEV.md — implementing (the HOW)

Base: `AGENTS.md`. System prompt: `developer.md`.

## Skills by trigger

- Core change / plugin tests / Tycho build / dependency bump / test numbers → skill `peon-build-test`
- Gate after a core change (core test → jar sync → factory test + context cache → plugin javac) →
  `scripts/gate-core-factory.sh`; parts: `scripts/core-jar-sync.sh`, `scripts/plugin-compile.sh`.
  Reuse them, extend them instead of ad-hoc shell; report their output lines.
- Writing a test / reporting an increment green / mutation check → skill `test-honesty`
- langchain4j / CompletableFuture / JSON extra body → skill `repo-api-traps`
- PDE / JDT / SWT / Preferences → skills `eclipse-dpe` / `eclipse-preferences`
- SWT-Geometrie: Höhenvergleich, Abstände in den Leisten, CSS-Wirkung auf Controls → skill
  `peon-swt-measure-probe`
- Release / Update-Site / gh-pages / deploy / Version bump → skill `peon-release`
- System-Prompts / Agent-Wiring / Docs-Übersicht → [docs/system-prompts.md](org.sterl.llmpeon.core/docs/system-prompts.md)


## Always-on rules (fail silently when violated — never trigger-gated)

- **Core changes are INVISIBLE to the plugin build.** After EVERY core change, BEFORE the Eclipse
  build/test run: `mvn -o -pl org.sterl.llmpeon,releng/llmpeon-target -am package -DskipTests`,
  then refresh + build `org.sterl.llmpeon` AND `org.sterl.llmpeon.test`. Full procedure +
  stale-artifact diagnostics: skill `peon-build-test`.
- **Sobald ein Plan ID-Marker vorsieht, gehört `lintDocsAndTests` in das Inkrement-Gate** —
  VERWAIST/UNBELEGT_ERLEDIGT blockieren das Inkrement, nicht erst den Review-Lauf (hit 2026-10-17:
  12 `// UC-CG-*`-Marker ohne die IDs im Doc liefen durch sechs grüne Gates). `R-*` sind keine
  UC-IDs → `idPattern` **UC-only** (`UC-[A-Z]+-\d+[a-z]?`); ein Pattern, das auch `R-*` matcht,
  liefert eine Masse Schein-VERWAIST statt der kleinen Baseline aus UNBELEGT- und MANUELL-Findings
  (`org.sterl.llmpeon.core/docs/docs-linter.md` R-DL-14). `docRoots` und `testRoots` **gar nicht**
  übergeben (Auto-Discovery findet alle `docs`- und Test-Bäume, R-DL-26) oder alle — eine teilweise
  explizite Liste gewinnt und blendet den Rest still aus (hit 2026-10-23: 84 Schein-VERWAIST zu
  enger Scope). Dieselbe Falle an der Test-Seite: eine teilweise `testRoots`-Liste verengt nur die
  Testseite, nicht die Doc-Seite, und meldet für die IDs der ausgeschlossenen Module
  Massen-UNBELEGT_ERLEDIGT (hit 2026-11-05: 253 Findings gegenüber der Auto-Discovery-Baseline 38,
  weil `org.sterl.llmpeon.core` fehlte) — `findings: N` ist deshalb nur innerhalb vollständiger
  Auto-Discovery über Inkremente hinweg vergleichbar.
  Melden: die echte `findings: N`-Zeile, nie `Scanned: N doc file(s)` (hit 2026-10-24, R-OD-8 F3).
- **Never widen scope silently.** Fixes outside the released plan — even correct ones, even
  one-liners — get reported to the PO first. TABU lists in a plan are binding.
- **Doc-Input, der als erledigt zitiert wird, gegen den COMMITTED Stand prüfen** (hit 2026-10-23,
  Story-2-Review G1: ein Plan las „compact.md ist bereits revidiert" aus dem Working Tree — die
  Revision war uncommitted, HEAD widersprach dem gebauten Code). Vor Abnahme/Bau: `git status`/
  `git log` gegen die zitierte Doc-Stelle; sonst wird der Doc-Input selbst zum Inkrement.
- **Docs und ADR-Renames ride mit dem Zyklus-Commit** (hit 2026-10-24, 2× R-OD-8/Plan-Tool-Review
  F1: Code committed, zugehörige Spec nur im Working Tree — frischer Checkout hat tote Javadoc-Pfade
  bzw. HEAD ohne Regel). Vor JEDEM Commit-Report: `git status --porcelain` auf modifizierte/neue
  `docs/**`, `AGENTS*.md` und ADR-Renames prüfen — fehlen sie in der Pfadliste, PO melden statt
  schweigend drüber zu committen.
- **Root-/Allowlist-Mengen an der Composition Root testen, nicht nur den Mechanismus am Seam** (hit
  2026-10-23, Story-3-Review F1: Core-Tests injizierten den User-Root per Setter — `roots.add(agentsSkillsDir)`
  in `PeonAiService` konnte ersatzlos verschwinden, ohne dass ein Test rot wurde). Ein PDE-Test auf den
  tatsächlichen Validator-Roots des realen Wirings (validate-only, keine I/O) ist die Mutations-Beweispflicht;
  `AgentService.get(name)` sieht dabei NUR geladene Custom-Agents, nicht `persistentAgents` — Scaffold/Jon/PO
  sind über `getAgents()` + Filter erreichbar.
- **Doc-Referenzen in Code/Javadoc tragen den Modul-Pfad** (`org.sterl.llmpeon.core/docs/x.md`,
  `org.sterl.llmpeon/docs/x.md`) — Root-`docs/`-Pfade sind nach der Restrukturierung (2026-10-22)
  tot für Feature-Docs; nur ADRs/Root-Docs bleiben dort. Referenzen gehören in Kommentare,
  nie in String-Literale von Tests (C2-Gate des Docs-Restrukturierungs-Zyklus).
- **Commit-Message trägt das Gate-Ergebnis** (Paul 2026-10-22): je Inkrement 1–2 Zeilen mit
  dem Ergebnis der **tatsächlich gefahrenen** Gates (z. B. `Core Surefire 1252/0/0/0 · Lint
  <n> Findings = Baseline`) — kein Surefire gefahren → Surefire-Zeile weglassen, nie angerechnet.
  Docs und ADRs tragen KEINE Test-/Mess-Zahlen — historische Werte sind stale und irreführen;
  Evidenz lebt im Commit und ggf. in den memory-Tools, nie in `docs/**`.
- **Commit = freigegebene Pfadliste** (Paul 2026-11-29, dieses Repo). Enthält ein
  Commit Dateien außerhalb der freigegebenen Pfadliste, wird das **im selben Lauf** gemeldet — nicht
  auf Nachfrage nach einem HEAD, den der PO nicht kennt; History-Rewrite statt Folgte-Commit nur auf
  Ansage. Trailer: siehe `AGENTS.md`.
- Elegant, expressive modern Java (records, pattern matching, switch expressions, Lombok).
- Skill-Footer beantworten; falschen Skill im selben Turn fixen.
