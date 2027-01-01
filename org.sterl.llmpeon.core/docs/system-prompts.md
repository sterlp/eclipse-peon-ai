# System Prompts — Übersicht

> Produkt-Code: gilt für alle Projekte (ABAB, C++, Java, …). Nichts Repo-Spezifisches.
> Editing rights: nur Jon editiert die System-Prompts. Bei größeren Änderungen 4-Augen mit
> Plan / Review; der User ist an jeder Änderung beteiligt. Kein Diktat an andere Agenten.
> Quelle: `org.sterl.llmpeon.core/src/main/resources/org/sterl/llmpeon/prompts/` — 15 Dateien,
> Stand 2026-12-11 gegen die Call-Stellen geprüft.

Das ist die einzige Karte der Prompt-Dateien: welche Datei, wer lädt sie, wann, warum. Der Wortlaut
lebt allein in der Datei (Repo = SOT); die Docs spiegeln keinen Prompt-Text und führen keine BDD gegen
Prompt-Sätze — prompt-getriebene Verhaltensregeln in Feature-Docs verweisen auf die Datei.

## Kern-Agenten

| Prompt | Agent | Wann / Warum | lädt |
|---|---|---|---|
| `po.md` | Jon | immer — Jons System-Prompt, `${docs}`/`${plan}` aufgelöst | `AiPoAgent.java:49` (`loadWithDefault`) |
| `po-delegation.md` | Jon (Ergänzung) | immer, angehängt nach der Pfad-Whitelist-Zeile; `${plan}`/`${docs}` werden aufgelöst. Operative Delegation an Plan/Dev/Review. Der Werkzeugvertrag steht seit 2026-11-29 in den `@Tool`-Descriptions von `PoDelegateTool` — bewusst getrennt, weil ein Tool-Text jeden Empfänger trifft, der das Tool bekommt; im Playbook bleibt nur Jons Rolle. | `AiPoAgent.java:54` |
| `doc-method.md` ❌ | Jon + Paco | die gemeinsame Doc-Methode: IST/SOLL/WEIL, GIVEN/WHEN/THEN, Symbole/Status-Marker, Konfliktcheck — ein Pflegeort, kein Drift (aifactory-parent: R-PC-7, `docs/paco.md`). Seit 2026-11-29 auch die drei Doc-Arten (Feature-, Architektur-Doc, ADR) und die Marker-Regel `// UC-…`; gilt damit auch für Paco. | `AiPoAgent.java:50` (`loadWithDefault`) |
| `paco.md` ❌ | Paco | Rolle & Identität des fachlichen PO je Nutzer: Grill me, Projektfragen, Stories/Proposals. Wird von Peon AI nicht geladen — die Web Factory (aifactory-parent) tut es. | extern |
| `planner.md` | Plan | immer — Plan-Mode, read-only: Ziel → Architektur → Plan | `AiPlanAgent.java:19` (`loadWithDefault`) |
| `developer.md` | Dev | immer — Dev-Mode, macht Änderungen: Implementierung nach Plan, Build+Tests, Test-Honesty, Skill-Footer | `AiDevAgent.java:15` (`loadWithDefault`) |
| `review-agent.md` | Review | immer — Review-Mode, read-only: Review jedes Inkrements gegen den Plan, meldet Skill-Evolution-Outcome + Evidence, repariert nichts | `AiReviewAgent.java:24` (`loadWithDefault`) |

## Lifecycle- & System-Prompts

| Prompt | Agent | Wann / Warum | lädt |
|---|---|---|---|
| `default.md` | alle | Basis, die `loadWithDefault` jeder Identität voranstellt | `PromptLoader.java:13` |
| `compressor.md` | Compact-Sub-Loop | jeder Compact-Lauf. Erwartet das Briefing in den Blöcken STANDING-RULES · WHAT · HOW · NEXT · LESSONS-LEARNED. Wortlaut und Grenzen stehen nur in der Prompt-Datei — hier ist allein der Grund: das Briefing muss klein bleiben, damit der Compact nicht selbst zum größten Teil des Contexts wird, und jede Zahl darin ist ein Auftrag an das Modell, kein Guard im Code. Paul 30.12. | `CompactService.java:33` |
| `dev-build-loop.md` | Dev | One-Shot-Standing-Order je Build-Auftrag (`buildWithDev`): Inkrement-Handling, grünes Gate, Commits — nie bei `askDev` | `PoDelegateTool.java:53` |
| `plan-write-loop.md` | Plan | One-Shot-Standing-Order je Plan-Auftrag (`planWithPlanAgent`) an der aktiven Datei `peon-plan/active-plan.md` ([plan-tool.md](plan-tool.md) R-PLN-1) — nie bei `talkPlan` | `PoDelegateTool.java:59` |
| `search-agent.md` | Search | je `searchAgent`-Call, zustandslos: wegwerfende, rein lesende Recherche | `SearchAgentTool.java:43` |

## Tutorial-Prompts

| Prompt | Agent | Wann / Warum | lädt |
|---|---|---|---|
| `po-tutorial.md` | Jon | erste Aktivierung im Chat, geführt durch die PO-Methode (onboarding/onion) | `PeonAiService.java:710` (Plugin) |
| `scaffold-agent.md` | Scaffold | immer — Identität des Scaffold-Agenten (Config-Artefakte: agents/skills/commands) | `AiScaffoldAgent.java:36` (`loadWithDefault`) |
| `scaffold-tutorial.md` | Scaffold | erste Aktivierung des Scaffold-Agenten (Struktur-Anleitung) | `PeonAiService.java:690` (Plugin) |

## Loader-Mechanik

- `PromptLoader.load(name)` liest `/org/sterl/llmpeon/prompts/<name>` (UTF-8); fehlende Datei →
  `IllegalStateException`.
- `loadWithDefault(name)` bzw. `withDefault(body)` stellt `default.md` voran. Custom-Agent-Bodies
  bekommen die Basis nur, wenn ihr Frontmatter `include-default: true` sagt
  (`CustomAgent.java:145-148`).
- `PeonPaths.resolve(text)` löst `${docs}` / `${plan}` — die Pfade leben in einer Konstanten, nicht
  im Prompt-Text.
- Jeder built-in Prompt wird beim Klassen-Load einmal pro JVM gelesen; eine Änderung wirkt erst nach
  Neustart, die Live-PDE-Instanz braucht dafür zusätzlich `mvn package`
  (`org.sterl.llmpeon/lib/llmpeon-core.jar`).

## Warum der Split

1. Identität (`po.md`, `planner.md`, `developer.md`, `review-agent.md`, `scaffold-agent.md`) —
   statisch, klein, je Agent; bleibt sauber, weil das Operative woanders steht.
2. Playbook (`po-delegation.md`) — operativ, ändert sich öfter als die Identität; angehängt statt
   zusammengeführt, damit beide unabhängig weiterentwickeln.
3. Loop-Disziplin (`plan-write-loop.md`, `dev-build-loop.md`) — Standing Orders, gebunden an die
   Arbeitsverben: nur dann injiziert, wenn der Sklave wirklich schreibt oder baut; talk/ask-Turns
   bleiben leicht und die Orders überleben die Compact des Sklaven.
4. Tutorial (`po-tutorial.md`, `scaffold-tutorial.md`) — UI-Onboarding, verdrahtet im Plugin, nicht
   im Core.
5. Geteilte Basis (`default.md`) — das gemeinsame Verhalten, vom Loader einmal vorangestellt.
6. Methode (`doc-method.md`) — bewusst ausgelagert aus `po.md`, damit Jon und Paco dieselbe
   Doc-Methode lesen.

Jons eigene Zusammenbau-Reihenfolge im Detail: [po-agent-jon.md](po-agent-jon.md); der
Zusammenbau-Test:
[`AiPoAgentPromptParityTest`](../src/test/java/org/sterl/llmpeon/poagent/AiPoAgentPromptParityTest.java).

## Was ein Prompt-Test prüfen darf (Paul 2026-11-29)

Kein Test prüft den Wortlaut eines Prompts. Der Prompt entsteht gemeinsam mit dem User und wird
fortlaufend umformuliert; ein Satz-Pin beweist nur, dass ein Satz dasteht, und macht jede Umformung
rot — ohne jedes Verhalten. Geprüft wird allein die Nahtstelle:

1. Eingesetzt — der Prompt steht tatsächlich im System-Prompt des Agenten, verglichen mit der
   Ressource selbst, nicht mit einem abgeschriebenen Satz.
2. Kein offener Platzhalter — im ausgelieferten Prompt steht kein `${…}` mehr.

Assembly und Byte-Parität hält
[`AiPoAgentPromptParityTest`](../src/test/java/org/sterl/llmpeon/poagent/AiPoAgentPromptParityTest.java);
er vergleicht gegen die geladenen Ressourcen und bleibt bei jeder Umformung grün.
