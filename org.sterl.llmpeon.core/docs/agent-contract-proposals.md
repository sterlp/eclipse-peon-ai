# Agenten-Kernvertrag — drei Proposals und mein Gegenvorschlag

> **Status:** Entscheidungsvorlage für Paul (Jon, 2026-11-27). Nichts davon ist beschlossen.
> Nach der Entscheidung wandert das Gewählte als Regel nach [agent-contract.md](agent-contract.md)
> und [agents-tool.md](agents-tool.md); dieses Doc wird gelöscht.
> Nimmt am Lint nicht teil (kein `idPrefix`) — es enthält keine Regeln.

## Das Problem in einem Absatz

`AiAgent` hat ~45 Methoden (10 abstrakt, ~30 `default`). Paul will: **Kernvertrag + Capability-
Interfaces**, Prämisse **„jeder Agent hat Namen und Beschreibung"**, keine werfenden Defaults
(die zwei letzten sind gerade gefallen, [R-ACT-2](agent-contract.md)).

Den Ausschlag gibt aber nicht die Methodenzahl, sondern das **Handover**. Ein generisches
`callAgent(name, prompt)` verliert zwei Dinge, die `PoDelegateTool` heute trägt:

* **(a) der klebende `planPath`** (`PoDelegateTool.java:81`), gesetzt in `reviewPlanAgent` (`:124`)
  und `buildWithDev` (`:155`), **geteilt von Dev und Review** — er muss die Compaction des
  gerufenen Agenten überleben.
* **(b) auftragsgebundene Zusatz-Anweisungen** — Plan-Schreibschleife bei `planWithPlanAgent`,
  Dev-Bauschleife bei `buildWithDev`. Sie stehen heute im `@Tool`-Text des Aufrufers.

Pauls einziger Hinweis: *„vielleicht eine `Map<agent, string path>` handovers oder so — keine ahnung"*.

## Die drei Proposals (vom Plan-Agenten, gekürzt)

| | Kern | Handover | Hauptnachteil |
|---|---|---|---|
| **P1 Session-Registry** | `AgentCore`: nur `getName()` + `description()`. Alles andere Capability-Interface. | Ein `DelegationService` hält eine `DelegationSession` mit `planPath` + Revision; `delegate(sessionId, agent, assignmentKind, prompt, planPathUpdate)`. `assignmentKind` wählt ein Profil mit den Schleifen-Anweisungen. | Neuer **zustandsbehafteter Dienst** mit Persistenz, Aufräumregeln, Nebenläufigkeit. Ein Aufruf ist ohne Session nicht mehr lesbar. |
| **P2 Auftragsumschlag** | `AgentCore`: `getName()`, `description()`, **`invoke(AgentInvocation)`**. Aufrufbarkeit ist Pflicht. | **Kein** Zustand im Tool. Der Aufrufer (Fabrik) hält den Auftragsdatensatz und schickt bei **jedem** Aufruf einen vollständigen `HandoverSnapshot` + `assignmentInstructions` mit. | Die Fabrik muss den Umschlag **jedes Mal** korrekt füllen; ein veralteter Snapshot ist stiller Fehlkontext. |
| **P3 Auftragsmaschine** | `TaskAgent`: `descriptor()` + `submit(TaskStep)`. Status/Warten gehören einem `TaskCoordinator`. | Persistenter Auftrag mit `planPath`, Revision, Schritten `PLAN_WRITE`/`BUILD`/`REVIEW`/`TALK`; `runStep` prüft das Ergebnis, bevor der nächste Schritt freigegeben wird. | **Workflow-System statt Delegations-Tool.** Höchster Aufwand, und `callAgent` ist nicht mehr der Hauptweg. |

Alle drei teilen eine richtige Beobachtung des Plan-Agenten: **`AiAgent` gleichzeitig verkleinern
und non-breaking halten geht nicht.** Der neue Vertrag entsteht daneben, `AiAgent` bleibt als
Legacy-Vertrag stehen.

## Mein Gegenvorschlag — P4: Handover ist eine stehende Anweisung beim Empfänger

**Kern in einem Satz:** Was eine Delegation überleben muss, gehört **dem gerufenen Agenten**, nicht
dem Tool und nicht dem Aufrufer — und für genau das hat der Core die Mechanik schon.

### Warum die anderen drei am Besitz vorbeigehen

Alle drei legen das Handover an eine **dritte Stelle** (Session, Umschlag, Auftrag). Prüffrage aus
unserer Doc-Methode: *Wer BESITZT diesen Vorgang?* Ein `planPath`, den Dev befolgen muss, und eine
Bauschleife, die Devs Compaction überleben muss, sind **Devs stehende Anweisung**. Sie an einer
vierten Stelle zu lagern, erzeugt genau die Drift, die P2 selbst als Hauptnachteil benennt
(„veralteter Snapshot").

Dazu kommt: Der Core **hat** bereits Standing Orders — Kontextzeilen, die jeder User-Message
vorangestellt werden und nach einem Compact **wieder eingespielt** werden
([standing-orders-design.md](standing-orders-design.md), heute als Static Context +
Re-Injection). Die Mechanik, die (a) und (b) brauchen, ist gebaut und erprobt.

### Der Vertrag

```java
// neu, klein, Pflicht für jeden Agenten
interface AgentCore {
    String getName();
    String getDescription();   // wofür man ihn ruft — nicht sein System-Prompt
}

// Capabilities, jede optional, keine werfenden Defaults
interface CallableAgent    extends AgentCore { AgentReply call(UserInput input); }
interface ClearableAgent   extends AgentCore { void clear(); }
interface CompactableAgent extends AgentCore { CompactResult compact(); }
interface ContextAware     extends AgentCore { ContextUsage contextUsage(); }

// NEU — das ist das ganze Handover
interface InstructableAgent extends AgentCore {
    /** Setzt/ersetzt eine benannte stehende Anweisung. Überlebt Compaction. null = löschen. */
    void setStandingOrder(String key, String value);
}
```

`isTool()` bleibt, wo es ist (`AiAgent:228`) — es entscheidet die **Sichtbarkeit** in der
Agenten-Liste ([R-AT-4](agents-tool.md)) und ist keine Fähigkeit des Agenten.

### Wie (a) und (b) gelöst sind

* **(a) `planPath`:** **entschieden und gebaut (2026-12-05), anders als hier skizziert** — der Plan ist
  ein fester Ort im Core ([plan-tool.md](plan-tool.md) R-PLN-1/R-PLN-6): der *Inhalt* reist mit dem
  Bau-/Prüf-Auftrag, der *Pfad* steht als standing order bei und überlebt die Compaction. Ein
  `setStandingOrder("planPath", …)`-Aufruf durch Jon ist nicht nötig.
* **(b) Schleifen-Anweisungen:** Dieselbe Mechanik, anderer Key. `setStandingOrder("assignment",
  "<Bauschleife>")`. **Wichtiger Nebeneffekt:** der Text steht dann einmal dort, wo er befolgt wird,
  statt im `@Tool`-Text des Aufrufers — wo er heute jeden Turn im Prompt des *Aufrufers* Tokens
  kostet, obwohl ihn der *Gerufene* braucht.
* Das `AgentsTool` wird dadurch **zustandslos**: `listAgents`, `callAgent(name, prompt)`,
  `clearAgent(name)`, `compactAgent(name)`, `instructAgent(name, key, value)`. Kein sticky Feld,
  keine Session, kein Umschlag.

### Agent ohne Capability — ohne werfenden Default

Das Tool prüft `instanceof` und liefert einen **Text**: *„Agent ‚X' kann ‚compact' nicht — er kann:
call, clear."* Kein Aufruf findet statt, nichts wird vorgetäuscht. Das ist dieselbe Form wie der
unbekannte Agent in [UC-AT-2](agents-tool.md).

### Migration, non-breaking

1. `AgentCore` + Capabilities + `InstructableAgent` **neu daneben**. `AiAgent` erbt sie (es hat
   `getName()` schon; `getDescription()` kommt als Pflicht an `AbstractAgent`, Built-ins beziehen
   ihren Text aus den bestehenden `PoDelegateTool`-`@Tool`-Beschreibungen — [R-AT-7](agents-tool.md),
   kein zweiter driftender Text).
2. `AgentsTool` fertig bauen, gegen die **Capabilities**, nicht gegen `AiAgent`.
3. **Nur die Fabrik** schaltet um (`JonToolSet`/`ProjectRuntime`). `PoDelegateTool` bleibt Zeile für
   Zeile unverändert — das Plugin merkt nichts ([R-AT-9](agents-tool.md)).
4. Die 45 Methoden von `AiAgent` fallen **später** in einem eigenen, dann bewusst breaking Schnitt —
   nicht in diesem Zyklus.

### Die zwei ehrlichen Nachteile

1. **Standing Orders sind ein Core-Mechanismus, den ich hier zweckentfremde.** Heute trägt sie der
   Chat-Einstieg (`/command`, `AGENTS.md`); ein Agent, der einem *anderen* Agenten eine setzt, ist
   neu. Das muss sauber abgegrenzt werden, sonst wird der Slot zum Müllplatz. Vorschlag:
   **Keys sind registriert**, nicht frei (`planPath`, `assignment`), und ein Aufruf überschreibt
   seinen Key, statt anzuhängen.
2. **Keine Historie, keine Revision.** Wer zuletzt setzt, gewinnt — es gibt keinen Schutz gegen
   zwei Jons, die demselben Dev widersprechende Anweisungen geben. In der Fabrik gibt es je Projekt
   genau einen Jon (PR-5 — `aifactory-parent/docs/index.md`), also heute kein Problem; mit async
   Agenten ([async-tool-contract.md](async-tool-contract.md)) muss das neu betrachtet werden.

## Was ich empfehle

**P4.** Begründung in drei Sätzen: Es ist das einzige, das **keinen neuen Zustandshalter** einführt —
P1 baut einen Dienst, P2 schiebt die Pflicht zum Aufrufer (und damit die Fehlerquelle), P3 baut ein
Workflow-System für ein Problem, das zwei Felder groß ist. Es legt den Besitz dorthin, wo die
Anweisung befolgt wird. Und es räumt nebenbei den Aufrufer-Prompt auf, weil die Schleifentexte von
der Aufrufer- auf die Empfängerseite wandern.

**Falls P4 abgelehnt wird:** dann P2, nicht P1 — ein expliziter Umschlag ist wenigstens lesbar und
testbar, während eine versteckte Session genau die Sorte Zustand ist, die uns beim sticky `planPath`
schon einmal eingeholt hat.

## Offene Frage an Paul

Der Text von `talkPlan` gegen `planWithPlanAgent` (beraten vs. Plan schreiben) ist **keine** stehende
Anweisung, sondern eine Absicht je Aufruf. Bei P4 sagt Jon sie schlicht im Prompt. Reicht das, oder
willst du dafür weiterhin zwei unterscheidbare Einstiege?
