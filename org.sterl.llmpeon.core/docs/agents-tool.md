---
idPrefix: AT
---

# Agents Tool (synchron)

> **Status:** ❌ specified für die synchrone Stufe (Paul 2026-11-26; Design seit 2026-11-13) ·
> Technische Heimat: `llmpeon-core`, `org.sterl.llmpeon.agent.tools.AgentsTool` · Asynchrone Stufe:
> [async-agents.md](async-agents.md) · Agent-Vertrag: [agent-contract.md](agent-contract.md) ·
> Agent-Datei/`isTool`: [builtin-agent-prompt-tracked.md](builtin-agent-prompt-tracked.md) ·
> Search als Agent: [search-agent-tool.md](search-agent-tool.md) R-LSR-7

## Ziel

Ein **generisches** Delegations-Werkzeug: ein Agent ruft einen anderen Agenten aus einer **Liste**
auf, statt für jeden Agenten ein eigenes Tool zu haben. Der aufrufende Agent kennt die Liste aus
seinem System-Prompt (Name + Beschreibung). Erste Stufe ist **nur synchron** — der Aufruf blockiert,
bis der gerufene Agent antwortet. `PoDelegateTool` (Jons feste Delegate-Tools) ist die ältere Form
desselben Ziels; das neue Tool erreicht zuerst **Feature-Parität**, erst danach wird abgelöst.

## Business Rules

### R-AT-1 — Eine Liste, ein Aufruf ❌

Das Tool hält eine Liste registrierter Agenten, eindeutig nach Name. Der aufrufende Agent nennt
Agent-Name und Prompt; das Tool ruft den Agenten synchron auf und liefert dessen Antworttext plus
Stats-Zeile (Kontext-Nutzung, Laufzeit). Ein unbekannter Name liefert einen Fehlertext, der die
bekannten Namen nennt — das Tool tut nie so, als hätte es delegiert.

#### UC-AT-1: Ein Aufruf liefert Antwort und Stats

```gherkin
Given das Tool kennt den Agenten "Dev"
When ein Agent "Dev" mit einem Prompt aufruft
Then enthält das Tool-Ergebnis den Antworttext des Agenten
  And eine Stats-Zeile mit Kontext-Nutzung und Laufzeit
```

#### UC-AT-2: Unbekannter Name nennt die bekannten Namen

```gherkin
Given das Tool kennt die Agenten "Dev" und "Plan"
When ein Agent den Namen "Doktor" aufruft
Then nennt das Ergebnis den unbekannten Namen und die bekannten Namen
  And kein Agent wurde aufgerufen
```

### R-AT-2 — Nur synchron ❌

Kein Async-Zweig, keine Task-IDs, keine Poll-Tools (`getTaskStatus`, `waitForTask`). Asynchrone
Delegation bleibt Gegenstand von [async-agents.md](async-agents.md). Die spätere Default-Parallelität
ist **1** — also exakt das heutige Verhalten: die Antwort kommt direkt als Tool-Antwort (Paul
2026-11-26).

### R-AT-3 — Liste im System-Prompt ❌

Ein Agent, der das Tool hat, bekommt im System-Prompt je erreichbarem Agenten **Name +
Beschreibung** sowie den **Namen des Tools**, mit dem er sie erreicht. Ein Agent steht nie in seiner
eigenen Liste.

#### UC-AT-3: Der Aufrufer sieht Liste und Werkzeugnamen

```gherkin
Given der Agent "Jon" erreicht die Agenten "Plan" und "Dev"
When Jons System-Prompt gebaut wird
Then enthält er je einmal "Plan" und "Dev" mit ihrer Beschreibung
  And den Namen des Delegations-Werkzeugs
  And nicht den Agenten "Jon" selbst
```

### R-AT-4 — Wer auf die Liste kommt ❌

Aufrufbar ist ein Agent nur, wenn er als Werkzeug markiert ist (`isTool`, siehe Agent-Datei in
[builtin-agent-prompt-tracked.md](builtin-agent-prompt-tracked.md)); Custom Agents setzen das im
Kopf ihrer `AGENT.md`. Ohne Markierung erscheint er weder in der Liste noch ist er aufrufbar.
**Custom Agents, die Bots o. ä. sind, erreichen andere Agenten ausschließlich über dieses Tool**
(Paul 2026-11-26) — es gibt keinen zweiten Weg.

### R-AT-5 — Default: jeder Agent erreicht den Search-Agenten 🚧

Per Default erreicht **jeder** Agent — Jon eingeschlossen — den Search-Agenten über das Tool. Der
Search-Agent selbst bekommt das Tool nicht (keine Rekursion, [search-agent-tool.md](search-agent-tool.md) R1).
Search ist dafür ein **echter Agent**; der Hot-Block der letzten Suchen lebt im Search-Agenten
selbst, nicht am Tool ([search-agent-tool.md](search-agent-tool.md) R-LSR-7, Paul 2026-11-13).

Bleibt 🚧, solange R-LSR-7 offen ist (Lebenszyklus des Search-Agenten, Präzisierung von R3
„stateless", Compact-Exklusion). Zielbild (Paul 2026-11-26): Jon hat sein volles Team, **alle
anderen Agenten haben das Tool ebenfalls, darin zunächst nur den Search-Agenten.**

### R-AT-6 — Kein Rest-Kontext nach dem Aufruf ❌

Was ein Aufruf dem gerufenen Agenten als Turn-Kontext mitgibt, gilt nur für diesen Aufruf; ein
späterer Aufruf (auch über einen anderen Weg) sieht ihn nicht mehr.

#### UC-AT-4: Turn-Kontext überlebt den Aufruf nicht

```gherkin
Given ein Aufruf hat dem Agenten "Dev" einen Turn-Kontext mitgegeben
When derselbe Agent danach ohne Turn-Kontext aufgerufen wird
Then sieht er den Kontext des ersten Aufrufs nicht mehr
```

### R-AT-7 — Jeder Agent trägt Namen und Beschreibung ❌

Ein Agent hat **immer** einen Namen und eine Beschreibung (Paul 2026-11-26). Die Beschreibung sagt,
wofür man ihn ruft — sie ist nicht sein System-Prompt. Für die eingebauten Agenten wird der Text der
**bestehenden `@Tool`-Beschreibungen des `PoDelegateTool`** übernommen, damit kein zweiter,
driftender Text entsteht. Ein Agent ohne Beschreibung ist ein Konfigurationsfehler und wird
abgelehnt, nicht stillschweigend mit erfundenem Text geführt.

Verankerung im Vertrag: [agent-contract.md](agent-contract.md) R-ACT-1.

#### UC-AT-5: Eingebaute Beschreibung stammt aus der Tool-Beschreibung

```gherkin
Given der eingebaute Agent "Dev" ist registriert
When seine Beschreibung gelesen wird
Then ist sie der Text der bestehenden Delegations-Tool-Beschreibung für Dev
```

#### UC-AT-6: Agent ohne Beschreibung wird abgelehnt

```gherkin
Given ein Custom Agent hat keine Beschreibung in seiner "AGENT.md"
When die Agenten geladen werden
Then wird der Agent mit einer Meldung abgelehnt, die seine Datei nennt
  And er erscheint in keiner Agenten-Liste
```

### R-AT-8 — Feature-Parität zum `PoDelegateTool`, bevor abgelöst wird ❌

Bevor das Tool den alten Pfad ablöst, kann es alles, was das `PoDelegateTool` heute kann. Verbindlich
ist diese Matrix:

| Fähigkeit heute (`PoDelegateTool`) | im `AgentsTool` |
|---|---|
| Aufruf je Teammitglied (`talkPlan`, `askDev`, …) | ein Aufruf mit Agent-Name (R-AT-1) |
| Zurücksetzen je Agent (`clearPlan`/`clearDev`/`clearReview`) | ein Aufruf mit Agent-Name |
| Compact je Agent (`compactPlan`/`compactDev`/`compactReview`) | ein Aufruf mit Agent-Name |
| Ehrliches Compact-Ergebnis (compacted / nichts zu tun / fehlgeschlagen) | unverändert, gleicher Wortlaut |
| Compact des Ziel-Agenten **vor** der Delegation bei über 70 % des geteilten Budgets (Budget 0 = aus) | unverändert |
| Start-/Ende-Meldung und Stats-Zeile je Delegation | unverändert |
| Zusatz-Anweisungen je Auftragsart (Plan-Schreibschleife, Dev-Bauschleife) | siehe offene Punkte — **Handover-Konzept** |
| Klebender Planpfad, geteilt von Dev und Review | siehe offene Punkte — **Handover-Konzept** |

Was die Matrix nicht abdeckt, wird nicht abgelöst: Solange das Handover-Konzept offen ist, bleibt
der alte Pfad für das Plugin bestehen (R-AT-9).

#### UC-AT-7: Compact vor der Delegation greift unverändert

```gherkin
Given das geteilte Budget ist gesetzt
  And der Ziel-Agent liegt über 70 Prozent des Budgets
When ein Aufruf an ihn delegiert wird
Then wird er vorher compactet
  And danach erst mit dem Prompt aufgerufen
```

#### UC-AT-8: Budget 0 schaltet den Vorab-Compact ab

```gherkin
Given das geteilte Budget ist "0"
  And der Ziel-Agent hat eine grosse Historie
When ein Aufruf an ihn delegiert wird
Then wird er nicht compactet
```

### R-AT-9 — Fabrik zuerst, Plugin bleibt ❌

Die **Web-Fabrik nutzt das neue Tool**; das **Plugin bleibt vorerst beim `PoDelegateTool`** (Paul
2026-11-26). Beide Wege existieren nebeneinander, bis die Parität aus R-AT-8 vollständig belegt ist
und Paul die Umstellung des Plugins freigibt. Die Fabrik-UI liest die Agenten aus dem neuen Tool.

### R-AT-10 — Der Scaffold-Agent ist erreichbar ❌

Der Scaffold-Agent ist Mitglied der Agenten-Liste (Paul 2026-11-26) — in der Fabrik ist er damit der
Weg, an den Skill-Änderungen delegiert werden. Er behält seine eigenen Schreibgrenzen
([scaffold-agent.md](scaffold-agent.md)).

## Offene Punkte

| Punkt | Status |
|---|---|
| **Handover-Konzept:** wie reisen auftragsgebundene Zusatz-Anweisungen (Plan-Schreibschleife, Dev-Bauschleife) und der klebende Planpfad durch einen generischen Aufruf? Pauls Vorschlag: `Map<agent, pfad>`-Handover. Ohne diese Entscheidung keine Ablösung des alten Pfads | ❓ |
| Löst das Tool `PoDelegateTool` ab, und wann? Empfehlung: erst nach belegter Parität **und** gelöstem Handover, dann in einem Zug samt allen Aufrufern | ❓ |
| Reihenfolge: R-LSR-7 (Search als Agent) vor oder mit R-AT-5? Empfehlung: vorher, eigenes Inkrement | ❓ |
| Flag-Name: bestehendes `isTool` (Doc + `AiAgent.isTool()`) wiederverwenden statt `isBot`/`isAgent`? Empfehlung: ja | ❓ |
| `clear` über das Tool setzt heute nur das Gedächtnis zurück, `clear()` am Agenten zusätzlich Queue und Prompt-Cache — ein Verhalten wählen. Empfehlung: der vollständige Reset, als eigenes Inkrement mit Rotbeleg | ❓ |
