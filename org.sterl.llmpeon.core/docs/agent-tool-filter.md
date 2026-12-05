---
idPrefix: TF
---

# Agent-Tool-Filter — Tool-Sichtbarkeit je Agent

> **Status:** ✅ done (2026-09-26, Branch `story/agent-tool-filter`, Review nach CONCERNS-Bearbeitung) ·
> **ADRs:** [ADR-0048](../../docs/adr/0048-docs-linter-read-only-and-tool-split.md) (Korrektur 2026-09-25) ·
> **verwandt:** [review-agent.md](review-agent.md) · [custom-agents-design.md](custom-agents-design.md) · [search-agent-tool.md](search-agent-tool.md)

**Ziel:** Agenten bekommen ihre Tools über den bestehenden Filter-Mechanismus (`getToolFilter()` /
`getToolNameFilter()`), **nicht** durch Klassen-Splitting oder zusätzliche Fassaden.
`isEditTool()` bleibt die grobe interne Split-Regel (edit- vs. read-Agenten); Abweichungen je Agent
sind explizite Whitelist-Exceptions. Tool-Namen, die Filter oder Tests referenzieren, werden als
**statische String-Konstanten** an der Tool-Klasse gefasst — damit entfällt das „stille
Umbenennen"-Risiko (eine Quelle für Konstante und `@Tool(name=…)`).

**2026-10-13 — Feature erweitert (🚧 → ❌):** Der bestehende Mechanismus bekommt eine User-Config:
**Tool Allowlist** als CSV pro Agent (UI + AGENT.md-Frontmatter, eine Semantik für alle Agententypen)
samt Negation `!` und Preview. Neuer Teil-Feature: [agent-tool-config.md](agent-tool-config.md) —
dort leben die neuen Regeln R-ATC-1…, dieser Doc bleibt Owner des Mechanismus (R-TF-*).

## Business Rules

### R-TF-1 ✅ — Review erhält das ShellTool (Whitelist-Exception)

- `AiReviewAgent.getToolFilter()` wird erweitert: `!isEditTool || t.getTool() instanceof ShellTool`
  — **beide** Shell-Methoden (`readOperationSystemInformation`, `shellRunCommand`) sind für Review
  sichtbar (RAM-Sklave und Standalone-Review teilen dieselbe Agent-Klasse → beide). Typprüfung
  statt String-Vergleich (Präzedenz `noPrivilegedTools`, Compiler-Bindung); die Namen sind zusätzlich
  als Konstanten gefasst (R-TF-3), damit Tests ohne Literale asserten.
- **WEIL:** Review-Use-Case belegt (Release-Scan: Commits nicht isolierbar — kein Git; `git
  log/diff/show`, Build-/Test-Diagnose sind Reviews Arbeit). [review-agent.md](review-agent.md) R5
  wird präzisiert: Shell erlaubt für Diagnose/git — **Code-Änderungen via Shell bleiben Regelbruch**
  (soft rule, wie bei Dev).
- GIVEN Review WHEN toolSpecifications THEN `readOperationSystemInformation` + `shellRunCommand`
  sichtbar
- GIVEN Review **als RAM-Sklave** (noPrivilegedTools, Delegation-Loop) WHEN Filter THEN Write-Tools,
  JavaDebugTool, AskUserTool, WorkspaceMemoryTool unsichtbar (nur Shell ist die Ausnahme)
- GIVEN Review **als Standalone-Review** WHEN Filter THEN memory*/askUser bleiben sichtbar —
  wie bei allen Standalone-Agenten (IST, 2026-09-25 präzisiert; ⏳ Rückversicherung Paul)
- GIVEN Review WHEN WriteValidator THEN `DENY_ALL` unverändert (Shell-Whitelist ≠ Schreibrecht der
  Write-Tools)

#### UC-TF-1 — dokSeesShellHidesOtherEditTools ✅
- GIVEN Review (Standalone **und** RAM-Sklave) WHEN `toolSpecifications` THEN
  `readOperationSystemInformation` + `shellRunCommand` sichtbar; Write-Tools, JavaDebugTool,
  AskUserTool (Sklave), WorkspaceMemoryTool (Sklave) und `nextIds` unsichtbar.
  *(Tests: `AiReviewAgentTest.reviewAgentSeesBothShellMethods` /
  `reviewAgentStillHidesOtherEditTools`, `PeonAiServiceTest.daDokMatrixKeepsShellAndWorkTools` /
  `daDokMatrixNeverPrivileged`.)*

### R-TF-2 ✅ — Search sieht keine Plan-Tools

- Der `SearchAgentTool`-Filter schließt `ProjectPlanTool` aus ([plan-tool.md](plan-tool.md) R-PLN-5). **Befund 2026-09-25:** Plan-Tools sind
  `isEditTool()==false` ("READ" markiert), schreiben aber real (`planSave`/`planUpdate` →
  `peon-plan/active-plan.md`) — der SearchAgent sah bisher alle vier plan*-Methoden.
- **Klarstellung (Paul, 2026-09-25, absichtlich):** `isEditTool=false` auf den Plan-Tools ist
  **Design, kein Label-Bug** — so fließen Plan und Review automatisch durch den
  `!isEditTool`-Filter, ohne einen Plan-Sonderfall. Die Alternative (PlanTools als Edit-Tools +
  Namensfilter auf den Plan-Pfad) wäre der umgekehrte Sonderfall. Der **klassen-basierte Ausschluss
  für Search bleibt deshalb richtig**: READ-Markierung heißt nicht "für jeden Recherche-Agenten",
  nur "nicht-grob-edit".
- GIVEN SearchAgent WHEN toolSpecifications THEN keine plan*-Tools (planRead/planSave/planUpdate/
  planImplemented)
- GIVEN SearchAgent WHEN sonstige READ-Tools THEN unverändert sichtbar (read/grep/search…)
- GIVEN Review / Plan / Dev WHEN Filter THEN deren plan*-Sichtbarkeit bleibt unverändert

#### UC-TF-2 — sniffaSeesNoPlanTools ✅
- GIVEN Search (`SearchAgentTool`) WHEN `toolSpecifications` THEN keine `plan*`-Tools — auch nicht
  bei Allowlist `*`; sonstige READ-Tools bleiben sichtbar.
  *(Tests: `PeonAiServiceTest.searchAgentFilterHidesPlanTools` / `sniffaAllowlistWildcardStillPlanFree`.)*

### R-TF-3 ✅ — Tool-Namen für Filter/Tests als statische Konstanten

- Jede Filter-/Whitelist-Stelle, die einen Tool-Namen als String prüft, nutzt eine
  `public static final String`-Konstante an der Tool-Klasse (`@Tool(name = KONSTANTE)`), kein
  doppeltes Literal. Scoping: nur dort, wo Namen referenziert werden — nicht pauschal alle
  Tool-Klassen umbauen.
- GIVEN ShellTool WHEN Review-Whitelist THEN Referenz = ShellTool-Konstante, kein Literal
- GIVEN Umbenennung der Shell-Methode WHEN Konstante mitgezogen THEN Filter bleibt konsistent
  (eine Quelle)
- GIVEN Methode wird umbenannt ohne die Konstante zu berühren THEN Compile-Fehler an der Filterstelle
  (Compiler-Bindung über die Konstante)

### R-TF-4 ✅ — Tool-Matrix je Agent als Test (Erweiterung)

- Ergänzt die bestehende Matrix (UC-DL-48…51): **Review** hält `shellRunCommand`,
  `readOperationSystemInformation`, `eclipseRunJavaTests`, `eclipseReadProjectProblems`,
  `eclipseBuildProject`, `lintDocs`, `lintDocsAndTests`, plan* (alle 4 inkl. `planUpdate`); **nie**:
  Write-Tools, JavaDebugTool, AskUserTool, WorkspaceMemoryTool, `nextIds`. **SearchAgent** hält
  keine plan*-Tools.
- GIVEN PeonAiService WHEN Review-Toolnamen THEN obige Menge (Shell gegen die Konstanten aus
  R-TF-3; Namen ohne Konstante als Literal zulässig — Scoping R-TF-3)
- GIVEN PeonAiService WHEN SearchAgent-Toolnamen THEN plan*-frei

#### UC-TF-4 — reviewAndSearchToolMatrix ✅
- GIVEN PeonAiService (beide Registries) WHEN die aktive Tool-Menge von Review und Search
  aufgelistet wird THEN hält Review die Work-Tools (`eclipseRunJavaTests`,
  `eclipseReadProjectProblems`, `eclipseBuildProject`, `lintDocs`, `lintDocsAndTests`) + alle 4
  `plan*`-Methoden; Search bleibt `plan*`-frei; Plan/Dev behalten alle 4 `plan*`-Methoden.
  *(Tests: `PeonAiServiceTest.daDokMatrixKeepsShellAndWorkTools` (marker UC-TF-1 + UC-TF-4).)*

### R-TF-5 ✅ — Jon erhält das ShellTool, aus der geteilten Instanz

- Jons kuratierter `ToolService` bekommt `ShellTool` — **nicht** als eigenes `new ShellTool()`,
  sondern als dieselbe Instanz aus dem geteilten `ToolService` (Präzedenz: `SearchAgentTool` in
  `BuildPoAgentComponent`). **WEIL** der Bestätigungs-Dialog genau an dieser einen Instanz hängt
  (`ShellApprovalService.applyConfiguration()` holt sie über `getTool(ShellTool.class)`): eine
  zweite Instanz liefe an jeder Bestätigung vorbei, auch bei Modus „Always Required".
- **WARUM Jon es überhaupt bekommt (Paul 2026-11-28):** Jon misst dauernd — `git show --stat`,
  `git log`, `grep -c`, Testzahlen. Jede dieser Messungen über Dev zu delegieren schiebt eine
  Interpretationsschicht zwischen ihn und die Tatsache; gemessen wurden Fertigmeldungen, deren
  Zahlen gegen eine nie committete Fassung gemessen waren. Dazu kommen Vorgänge, die sich nicht
  sinnvoll delegieren lassen (`az login`). Jons Shell-Verzicht war **Context-Ökonomie, kein
  Schutz** — als Schutz taugte er ohnehin nie, weil Jon an Dev delegieren kann, der eine Shell hat.
- Die Ökonomie bleibt als Regel im Prompt, nicht im Werkzeug: *was über eine Delegation billiger
  ist, wird delegiert; was ein einzelner Shell-Aufruf sofort beantwortet, macht Jon selbst.*
- Der Bestätigungsmodus bleibt unverändert: `UNSET` (Default) heißt AUTO_APPROVE **für alle**,
  Jon eingeschlossen. `NOT_AUTONOMOUS` fragt bei allen außer Jon (`isAutonomous` =
  `agent instanceof AiPoAgent`). Siehe [tool-confirmation.md](tool-confirmation.md).
- **Die Schreibgrenze gilt für die Shell nicht — bewusst.** Jons Schreib-Werkzeuge laufen durch den
  Write-Path-Allowlist-Decorator ([po-agent-jon.md](po-agent-jon.md) R3), das `ShellTool` ruft
  `validateWrite` nie. Ein Kommando kann also überall schreiben. Das ist mit der Entscheidung
  eingekauft und wird hier benannt statt versteckt: der Decorator war nie eine Sicherheitsgrenze
  (Jon delegiert an Dev, der eine ungefilterte Shell hat), sondern eine **Rollenführung** — er hält
  Jon beim normalen Arbeiten in `docs/`. Die Antwort auf die Grenze ist die Kommando-Allowlist
  ([shell-command-allowlist.md](shell-command-allowlist.md)), nicht der Werkzeug-Filter. Was die Shell **fachlich** darf, steht in
   [shell-tool.md](shell-tool.md) R6: arbeiten ja, an der Datei-Grenze vorbei nein.
- GIVEN Jon WHEN `toolSpecifications` THEN `shellRunCommand` und
  `readOperationSystemInformation` sichtbar
- GIVEN Jon und ein Sklave WHEN beide ihr ShellTool holen THEN ist es **dasselbe Objekt**
- GIVEN Modus `ALWAYS` WHEN Jon ein Kommando absetzt THEN wird bestätigt (die Instanz trägt den
  Provider)
- GIVEN Modus `UNSET` WHEN irgendwer ein Kommando absetzt THEN keine Rückfrage

#### UC-TF-5 — jonSharesTheConfirmedShellInstance ✅
- GIVEN der PO-ToolService und der geteilte ToolService WHEN beide `getTool(ShellTool.class)`
  liefern THEN ist es dieselbe Instanz, und Jons Tool-Namen enthalten `shellRunCommand`.
  *(Test: `PeonAiServiceTest.jonSharesTheConfirmedShellInstance` — Instanz-Identität, Sichtbarkeit und
  dass der Agent-Filter `shellRunCommand` wirklich durchlässt.)*
- Der Fall „Modus `ALWAYS` fragt auch Jon" ist durch die beiden Together gedeckt, nicht durch einen
  dritten Test: `PeonAiServiceTest.jonSharesTheConfirmedShellInstance` (Jons Dienst hält die geteilte
  Instanz) + `ShellApprovalServiceTest.always_alwaysPrompts` (Modus `always` fragt bei einem aktiven
  `AiPoAgent` und verweigert bei „No"). Eine zweite Variante wäre dieselbe Aussage mit mehr Setup.

## BDD-Test-Mapping

| Regel | Test |
|---|---|
| R-TF-1 | `PeonAiServiceTest` — Review-Matrix: Shell sichtbar, Write-Tools unsichtbar |
| R-TF-2 | `PeonAiServiceTest` — SearchAgent plan*-frei |
| R-TF-3 | Compile-Bindung + Konstanten-Referenz (implizit über R-TF-1/2) |
| R-TF-4 | dieselben Tests wie R-TF-1/2 |
| R-TF-5 | UC-TF-5 — Jon hält dieselbe ShellTool-Instanz wie die Sklaven; Bestätigung im Modus `ALWAYS` gegen Jon: `ShellApprovalServiceTest.always_alwaysPrompts` (Composition aus beiden, siehe UC-TF-5) |

## Out of Scope

- Jons kuratierter ToolService bleibt (PoDelegateTool, DocsIdTool; Plan-Werkzeuge per Namensfilter, [plan-tool.md](plan-tool.md) R-PLN-5).
- **Kommando-Allowlist für die Shell** → eigenes Feature
  [shell-command-allowlist.md](shell-command-allowlist.md), bewusst **nach** dem Release der
  AI-Fabrik. R-TF-* regelt, **welcher Agent welches Werkzeug sieht** — nicht, welches Kommando ein
  Werkzeug ausführen darf.
- MCP-Name-Filter unverändert.
- Naming-Uniformität (`planUpdate`→`planEdit` …) bleibt geparkt (open-points ⏳).
- Fassaden bleiben bestehen; neue Fälle entscheiden sich im Einzelfall: erst Filter
  (Standard-Mechanik), Fassade nur bei echtem Ownership-Split (ADR-0048 Korrektur 2026-09-25).
- **User-Config der Tool-Sichtbarkeit** → eigenes Teil-Feature [agent-tool-config.md](agent-tool-config.md)
  (2026-10-13 ausgegliedert).
