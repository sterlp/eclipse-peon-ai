---
idPrefix: CC
---

# Compact (core) — ehrlicher Compact: Zähler, Result, Logging

> **Status:** R-CC-1…6 **✅ done** (2026-09-23, Hotfix Paul, Mutations-Nachweis)
> · R-CC-8/9 **✅ done** (2026-09-25, Inc 3/3.1, Review-Agent ACCEPTED)
> · R-CC-10 **✅ done** (2026-09-26) · R-CC-11…14 **✅ done** (2026-09-26, Nachbau-Review)
> · R-CC-7 **🚧 in design** (Retry/Fehlerklassen, zusammen mit ApiRetry-Tabelle)
> · R-CC-18 **✅ done** (Revision 2026-10-28: zustandslos, Fehlschlag → Retry → User; gebaut, Review CONCERNS ohne Blocker)
> · R-CC-22 **✅ done** (2026-12-22: Hinweis ab 92 %, handover ersetzt die History, genau eine Nachricht)
> Grundregel ✅ seit 2026-10-19).
> **Input-Budget-Regeln (Präfix CIB):** eigenes Doc
> [compact-input-budget.md](compact-input-budget.md) — ✅ done (2026-09-25, Review ACCEPTED).
> **Komponente:** eigens core-Package `compact` ([ADR-0056](../../docs/adr/0056-compact-component-and-render-modes.md)) —
> der Compact ist kein Konversations-Agent. **UI-Teil** (Compact-Button, Compact-Lock/Queue,
> working-Flag) liegt getrennt in [compact-lock.md](compact-lock.md) → künftig Plugin-Docs.
> Verwandt: [token-usage.md](token-usage.md) (Header ↑↓ = Kosten, ADR-0004, unverändert),
> [context-message-concept.md](context-message-concept.md), [header-state-leak.md](../../org.sterl.llmpeon/docs/header-state-leak.md),
> Architektur: [compact-architektur.md](compact-architektur.md).

## Problem

Der Compact ist der Recovery-Pfad für übergroße History und muss in jedem Fall liefern, ehrlich
und nachvollziehbar:

1. **Zähler-Lügen (✅ gefixt 2026-09-23):** `totalTokenUsed` trug zwei Metriken (Provider-
   Kosten vs. Estimate), Compact-Skip fiel aufs Auto-Gate blind, Hint feuerte je Tool-Runde neu.
2. **Input-Budget:** der Compact-Input war nur per-Message begrenzt — kein Gesamt-Budget; das
   Thema lebt im [Input-Budget-Doc](compact-input-budget.md) (✅ behoben 2026-09-25).
3. **Keine Beobachtbarkeit:** kein Logger im Compact-Pfad, keine Größe/Stufen/Dropped-Mengen —
   ebenfalls im [Input-Budget-Doc](compact-input-budget.md) behoben.

---

## Zähler & Result (R-CC)

### R-CC-8 — Compact/Hint nur ab einer echten History ✅ done (Paul 2026-09-24)

Der **Compact-Hint macht nur Sinn, wenn mehr als 3 Messages** in der Memory stehen — Tokens
allein reichen nicht (3 riesige Messages → der Compact hätte nichts zu retten). Konstante
`MIN_COMPACT_MESSAGES` (Wert: > 3) wird **an einer Stelle definiert und überall referenziert**:
Hint-Gate (`ToolService`), Auto-Compact-Gate (`AbstractAgent`) und der bestehende
SKIPPED_SMALL-Guard nutzen dieselbe Konstante — keine verstreuten Literale. Bestehender
SKIPPED_SMALL-Guard (`size() < 3` → Skip) bleibt unverändert im Verhalten, referenziert künftig
die Konstante.

- GIVEN Memory mit ≤ 3 Messages, Token-Schwelle überschritten WHEN das Hint-Gate prüft THEN
  kein Hint (Compact würde ohnehin skippen/scheitern).
- GIVEN Memory mit > 3 Messages, Token-Schwelle überschritten WHEN das Gate prüft THEN Hint
  scharf (R-CC-4-Dedup unverändert).

### R-CC-9 — Compact-Reinsert: keine Rekursion ✅ done (Paul 2026-09-24)

Nach dem Compact legt die Compact-Komponente **genau eine** Message wieder ins Memory
(`ThreadSafeMemory`-Add, Compact-Restore in `AbstractAgent.doCompact`): eine **UserMessage**, die
zuerst die **Turn-Context-Blöcke** trägt und deren **letzter TextContent** der Marker
`Session compacted:` ist, gefolgt von einer **Leerzeile** (`lineSeparator` ×2) und der Summary
(`marker ⏎⏎ summary`). Damit bleibt es bei **einer**
Marker-Stelle (kein Resume-Text im Tool-Result) — und der Reseed endet auf einem offenen
User-Turn: eine History, die mit einer AiMessage endet, wäre im Folge-Request ein Prefill-Stub
statt einer Antwort, denn der Tool-Loop baut den nächsten Request ohne neue User-Message
([ADR-0076](../../docs/adr/0076-compact-reseed-marker-in-user-message.md)). Diese **vom Compact
wiedereingefügte Message** (a) wird über **Konstanten** erkennbar gemacht (wie `COMPACT_HINT`),
(b) darf **keinen erneuten Compact triggern** — mit `size()` 1 liegt sie unter
`MIN_COMPACT_MESSAGES`, weder Auto-Gate noch Hint feuern also, und (c) gilt beim nächsten Compact
wie jede frühere UserMessage: unter dem Budget geht sie voll ein, sobald gekürzt werden muss
(Stufe 1+) rendert sie **state-only** — der Marker-Block mit der alten Summary fällt dann heraus.
**Bewusst so (Paul 2026-10-25):** der Vor-Compact-Zustand IST die Summary; eine Summary ihrer
selbst trägt nichts bei, was der neue Compressor-Lauf nicht ohnehin aus dem Zustand zieht. Keine
Ausnahme für den Reseed, keine Kappungs-Sonderregel — die Stufe-1+-Regel gilt für jede Message
gleich.
Diese Reseed-Message ist eine UserMessage wie jede andere: die **nächste User-Nachricht joint
sich daran** (`ThreadSafeMemory.add` joint aufeinanderfolgende UserMessages), der Reseed lebt
danach als State-Block **in** dieser Message weiter (Block-Granularität, nicht Message-Granularität
— wer „steht der alte Snapshot noch drin?" prüft, zählt **Blöcke**, nicht Messages).

- GIVEN Compact erfolgreich WHEN die neue Memory aufgebaut ist THEN hat sie genau **1** Message:
  eine UserMessage, deren **letzter** TextContent mit `Session compacted:` beginnt und die Summary
  enthält (Marker exakt einmal, über alle Message-Typen).
- GIVEN die wiedereingefügte Message WHEN ein Compact läuft THEN wird sie als State behandelt
  (nie als „echter User-Text", erkennbar über die Konstante) und trägt nur ihren Turn-Context bei.

### R-CC-1 — Context-Counter misst Input, nie Kosten ✅

`totalTokenUsed` trägt ausschließlich Kontextgröße (Prompt-Input). Provider
`TokenUsage.inputTokenCount()` wird verwendet (Fallback: Estimate chars/3); `totalTokenCount()`
(Kosten) fließt **nie** in den Kontext-Zähler — Header ↑↓ bleibt Kosten (ADR-0004).

- GIVEN Response `TokenUsage(input=1000, output=5000, total=6000)` WHEN `addResult` THEN
  Zähler = **1000** + Schätzung der angehängten Messages (R-CC-19) — die 5000 Ausgabe-Tokens
  fließen **nie** ein. *(Test: `ThreadSafeMemoryInputTokenCountTest#countsInputPlusAppended`)*
- GIVEN Response ohne TokenUsage WHEN `addResult` THEN Estimate (chars/3). *(Test:
  `ThreadSafeMemoryInputTokenCountTest#fallsBackToEstimate`)*

### R-CC-2 — Reevaluate nur nach erfolgreichem Compact ✅

`reevaluateTokens()` + Static-Rebuild nach `compactSession` nur bei **COMPACTED**; bei Skip/
Failure bleibt der echte Zählerwert (Auto-Gate scharf, kein Death Spiral).

- GIVEN Zähler auf 260000 WHEN `compactSession` scheitert (leere Compressor-Response) THEN
  Zähler bleibt 260000. *(Test: `ToolServiceCompactResultTest#keepsRealCounterOnFailedCompact`)*

### R-CC-3 — Ehrliches Compact-Ergebnis ✅

`compact()` liefert `CompactResult` (**COMPACTED / SKIPPED_SMALL / FAILED_EMPTY**), kein Boolean.
`SKIPPED_SMALL` = zu klein (legitim, „not needed"-Zeile bleibt ehrlich); `FAILED_EMPTY` =
Compressor lieferte nichts → **Fehler**: `monitor.onProblem` beim Tool-Call, UI-Button und
stillen Auto-Compact — nie stiller Abbruch.

- GIVEN Memory mit 2 Messages WHEN `compact()` THEN `SKIPPED_SMALL`, kein onProblem. *(Test:
  `AbstractAgentCompactResultTest#skipsSmallContextHonestly`)*
- GIVEN Memory ≥ 3, Compressor liefert leer WHEN `compact()` THEN `FAILED_EMPTY` + `onProblem`
  mit Agentennamen. *(Test: `AbstractAgentCompactResultTest#emptyCompressorIsFailedNotEmptyNeeded`)*
- GIVEN Compact scheitert WHEN nächster Turn THEN Auto-Gate versucht erneut. *(Test:
  `AbstractAgentCompactResultTest#autoCompactRetriesAfterFailure`)*

### R-CC-4 — Compact-Hint nur einmal ✅

`HandleToolLoopCompactComponent` (seit R-CC-18, vorher `ToolService.addCompactHintIfNeeded`) fügt
den `COMPACT_HINT` nur hinzu, wenn er nicht bereits in der Memory steht (`containsMessage`); nach
erfolgreichem Compact (Memory geleert) wieder scharf; forced Hint (Stuck-Pfad) unterliegt demselben
Dedup.

- GIVEN Hint bereits in Memory WHEN erneut feuert THEN genau einmal. *(Test:
  `ToolServiceCompactHintTest#hintIsAddedOnce`)*
- GIVEN Compact erfolgreich, Schwelle wieder überschritten THEN Hint erscheint erneut. *(Test:
  `ToolServiceCompactHintTest#hintReappearsAfterSuccessfulCompact`)*

### R-CC-6 — Estimate als Estimate gekennzeichnet ✅

Wird der Zähler als Estimate (chars/3) bestimmt, zeigt die Anzeige `~N (estimate)` (PoDelegateTool-
Kontext, Roster). Provider-Werte ohne Tilde. *(Test: `ContextCounterDisplayTest#estimateIsDisclosed`)*

**Abgrenzung zu R-CC-19 (2026-10-19):** „Provider-Wert ohne Tilde" gilt für den **unveränderten**
Provider-Wert. Sobald `addResult` Messages anhängt, trägt der Zähler einen geschätzten Anteil
(Provider-Input + estimate der angehängten Messages) — dann ist die Tilde die ehrliche Anzeige, auch
wenn ein Provider-Wert die Basis bildet. Die Provider-Zahl selbst bleibt unverändert der Beobachtungs-
wert in der Diagnose (R-CC-10). *(Tests: `ContextCounterDisplayTest#estimateIsDisclosed`,
`ToolServiceCompactResultTest#keepsRealCounterOnFailedCompact`)*

### R-CC-7 — Compact-Fehler sichtbar + begrenzter Retry 🚧 in design (Paul 2026-09-24)

Compact-Call kann fehlschlagen (Evidenz: 400 `exceed_context_size_error` am Compressor-Call —
Input übersteigt das Fenster des Compact-Modells). IST: Exception stirbt still oder als roher
Stack; LLM erfährt nichts, Header hängt ([header-state-leak.md](../../org.sterl.llmpeon/docs/header-state-leak.md)).

- **Fehler ans LLM:** ehrliches Tool-Result „compact failed + Ursache" — nie still; bubbelt
  zum User. **`monitor.onProblem`** zusätzlich.
- **Retry 1× nach 20s — nur transient** (Rate-Limit, 5xx, Netzwerk); deterministisch tot
  (`exceed_context_size_error`, Invalid-Request) → sofort ehrlich fehlgeschlagen, kein Retry.
  Gleiche Fehlerklassen-Tabelle wie ApiRetry (ein Bestand, zwei Verbraucher).
- BDD (hart erst bei ❌): transient → 1 Retry nach 20s, dann onProblem + ehrliches Result;
  `exceed_context_size_error` → KEIN Retry, sofort onProblem + Ursache; Retry erfolgreich →
  normaler COMPACTED-Fluss.
- ❓ offen (nur Paul): Auto-Compact-Pfad darf bei deterministischem Fehler nicht je Turn
  endlos wiederversuchen (Max-1-Retry-pro-Fehlerklasse? Empfehlung: ja, sonst Compact-Spirale).

---

> **Input-Budget & Logging:** die Regeln R-CIB (budgetierter Compact-Input, Stufenkürzung,
> Entry-Log, Disclosure, Result-Zeile in Log + Tool-Result + Status) leben in
> [compact-input-budget.md](compact-input-budget.md).

## Umsetzung & Slicing (kleine vertikale Inkremente)

1. **Docs ✅ (dieses Doc):** Konsolidierung von compact-input-budget.md + compact-context-counter.md,
   F1–F8-Entscheidungen eingebacken; alte Docs aufgelöst. (2026-09-26: das Input-Budget als
   eigenes Doc wieder ausgegliedert — ein ID-Präfix je Feature-Doc, Linter `PRAEFIX_FREMD`.)
2. **Core extrahieren:** core-Package `compact` — `CompactStager` (pure: Dedup + Stufen 1/2/
   Endstufe + Disclosure), `CompactEngine` (Stager + LLM-Call + Logging), `CompactResult`-Record.
   Grüne Unit-Tests ohne Agent-Mock; Mutation-Kandidaten: Endstufen-Terminierung + Dedup-Regression.
3. **Wiring:** `AbstractAgent.compact()` auf Engine umstellen, Hint/Trigger unverändert,
   `autoCompactAfter ≤ 0`-Guard, Entry-Debug-Log, Render-Modi in `ChatMessageUtil`
   (Options-Record) inkl. Fix des SystemMessage-Drops (ADR-0030-Landmine).
4. **R6 + UI:** Stats bis `CompactSessionTool`/Statuszeile, compressor.md-Prompt, Homepage-Update
   (user-visible → im selben Inkrement), Plugin-Tests.

## Offen

- **WARUM liefert der Compressor leeren Text?** (Think-only-Response? Cancel?) — R-CC-3-Log +
  Compact-Model-Config. Paul.
- **R-CC-7 Retry-Zählschutz** (s. o.) — nur Paul.
- **Workspace-Memory-Snapshot Vollkopien je `memoryAdd`** (ADR-0032-Hash-Key) — ❓
  [open-points.md](../../docs/open-points.md).
- **AGENTS-`<agent>.md`-Kopien** im Slave-Memory: Code-Pfad liefert keine Mehrfach-Erzeugung;
  Evidenz fehlt.

## Abgrenzung

- **Live-Context:** bewusst nicht Teil dieser Story — kein Live-Think-Stripping; nur der
  Compact-Input wird gestuft gekürzt.
- **R-CC-7** (Fehlerklassen + Retry) bleibt eigenständig 🚧 und teilt sich die Fehlerklassen-
  Tabelle mit der ApiRetry-Triage — die Zahlen/Disclosure-Infrastruktur liefert das
  [Input-Budget-Doc](compact-input-budget.md).
- **Auto-Compact-Trigger-Logik:** `autoCompactAfter` wird nur als Budget gelesen, das
  Trigger-Verhalten ändert sich nicht.
- **UI** (Compact-Button, Lock/Queue, working-Flag): [compact-lock.md](compact-lock.md) —
  künftig Plugin-Docs.
- **Context-Pollution-Quellen** (Read-Tools ohne Cap, index.md pro Turn, Workspace-Memory ohne
  Cap): ❓ [open-points.md](../../docs/open-points.md) — hier nicht behoben; der Compact symptom-behandelt
  nur seinen eigenen Input.

## Compact-Nachbau-Review (Paul, 2026-09-26 — 6 Punkte, einzeln entschieden; ✅ gebaut & reviewed 2026-09-26)

### R-CC-11 ✅ — Benennung & Architektur des `compact`-Packages

- `CompactEngine` → **`CompactService`** (Einstiegs-Component, Name = Aufgabe).
- `CompactStager` → **`ContextTrimComponent`** (budgetierte Stufenkürzung; bleibt im
  `compact`-Package, intern/deep module — nur der Service zeigt nach außen).
- `CompactResult` (Record inkl. nested Status/Stage/Stats) → **`model`-Package** — wird von
  Agent-Layer und Plugin konsumiert, ist Model/Value.
- `CompactLog`: **bleibt wie ist** (Test-Naht für „genau EIN debug-Log" + Result-Level-BDDs;
  capturing-Implementierung statt Log-Capture-Lib) + kurze Info-Zeile an der Klasse, die den Zweck
  dokumentiert.
- `CompactConstants`: **bleibt final class mit privatem Konstruktor** (Konstanten-Interfaces sind
  Anti-Pattern; Paul 2026-09-26 bestätigt).

### R-CC-12 ✅ — `CompactResult` trägt den letzten Modell-Wert

- `Stats` + `resultLine()` zeigen **beide** Zahlen: unser Estimate **und** den letzten
  provider-gemeldeten `inputTokenCount()` als `requestTokens` + `requestIsEstimate`.
- **Nur echte Provider-Werte** (`lastProviderInputTokens` ist per Konstruktion nur gesetzt, wenn
  die API gemeldet hat — `n/a` sonst).
- Capture **vor** `memory.clear()` (async-state-safety; nach clear ist der Wert weg).
- GIVEN Memory hat letzten Modell-Input 80k WHEN Compact läuft THEN `resultLine()` zeigt Estimate
  und `requestTokens=80k` nebeneinander.

### R-CC-13 ✅ — Token-Mathe zentral in `ChatMessageUtil`, Trim in `ContextTrimComponent`

- Die Formel (`chars/3`) wird **zentral** in `ChatMessageUtil` abgelegt/verwendet; die
  Trim-Logik (Stufenkürzung, Caps, letzte User-Message voll) lebt vollständig in
  `ContextTrimComponent`. Keine Doppelhaltung der Mathe, keine Compact-Logik außerhalb der
  Component.
- Die größere Konsolidierung (Memory-Zähler vs. Estimate — R-CC-10-Messwerte als Grundlage) folgt
  nach den Messwerten als eigener Punkt.

### R-CC-14 ✅ — Monitor-freier `CompactService`, Emission gehört den Tools/Callern (Feedback-Teil 2026-10-23 revidiert → R-CT-5…7)

- `CompactService.compact(...)` wird **monitor-frei** — pure Service-Call, Return = `CompactResult`.
  Der Service ist entsprechend „offen", dass die Tools sauber reporten können (auch fürs Testing).
- Die Engine feuert kein `onTool` mehr; **Start- und Ergebnis-Emission macht der jeweilige Caller**
  über die bestehende Tool-/Monitor-Mechanik (Button, `compactSession`, PoDelegateTool,
  Auto-Compact — alle funneln durch `AbstractAgent.compact`) — **mit Agent-Namen**
  ([R-CT-6](compact-lock.md)).
- Streaming-Chunks und Response-Text des Compressor-Calls werden **nicht geloggt** — sie streamen
  live in die Chat-View des Callers ([R-CT-8](compact-lock.md)). **Aber:** das Request-Start-Event
  (`onChatMessage`) erreicht den Caller-Monitor — die UI sieht, dass der Compressor arbeitet
  ([R-CT-5](compact-lock.md)).
  > **Korrektur 2026-10-23 (Paul):** „die UI braucht das nicht" galt nur für den Streaming-Text,
  > nicht für die Sichtbarkeit der Compact-Arbeit — ohne Feedback wirkt der Compact wie ein Hänger
  > (Feedback-Loch, ex open-points „Compact-Button ohne Monitor").
  > **Revision 2026-10-24 (Paul-Smoke, compact-agents-issue.md):** die 2026-10-23-Klausel
  > „nur ins Log" ist gestrichen — Tokens streamen ins UI und gehen nie ins Log; der Compact
  > meldet Start/Ende wie ein langlaufendes Tool (R-CT-8).

### R-CC-10 ✅ — Diagnose-Dreiklang im Compact-Log: Memory vs. Modell vs. Schätzung (Review: Code-Seite sauber)

**Anlass (2026-09-25, Paul, Main-Log):** `Compact hint … 289493 tokens of 240000 used` bei einem
Agenten mit **256k-Modell-Limit**, danach `Compact called but skipped because of small context` —
die Memory-Summe kann so nicht stimmen (289k–307k > Modell-Limit, der Agent läuft weiter). Verdacht:
die Summe in `ThreadSafeMemory` ist falsch (z. B. gecachte Prefix-Tokens zählen in **jedem**
Response-`inputTokenCount()` → Summe läuft davon). Vor jedem Fix wird gemessen:

- **Bei jedem Compact-Ereignis** (Hint-Add, Compact-Call, Skip-Gründe) nennt die Log-Zeile **drei
  Größen** nebeneinander, jeweils mit Quelle/Flag:
  1. `memory` — `ThreadSafeMemory.getTotalTokenUsed()` + `isTokenEstimate()` (unser Zähler),
  2. `model` — der letzte provider-gemeldete `inputTokenCount()` (was das Modell beim letzten
     Call **tatsächlich** sah; ohne Modell-Meldung: `n/a`),
  3. `estimate` — unsere `chars/3`-Schätzung über den aktuellen Context.
- GIVEN Memory meldet 289493 WHEN Modell-Input 80k und Estimate 82k THEN die Skip-/Hint-Zeile
  zeigt alle drei Werte mit Flags (so kann Paul die Quelle der falschen Zahl bestimmen).
- **Der Fix der Memory-Summe (falls bestätigt) ist ein EIGENER Punkt** — dieser Regel geht nur die
  Messung voraus; keine Heuristik-Änderung, kein Display-Change (R-TF-tangiert nicht).
- Verwandt: R-CC-1 (Zähler = `inputTokenCount()`), Punkt 4 des
  Compact-Nachbau-Reviews (beide Zahlen im `CompactResult` sichtbar machen).

### R-CC-15 ✅ — Nested-Agent-Usage darf nicht ins Parent-Memory (2026-09-27, Paul-Smoke ✅ 2026-09-30)

**Fix:** Nested-Request in `SearchAgentTool` mit `.agent(null)` (alle 3 `getAgent()`-Reader
null-safe: `CompactSessionTool:23-26` ehrlicher Fehler, `ToolService:166-169`/`:221` guarded) +
`compactSession` aus dem Search-Filter + **per-request** Hint-Check (`toolSpecifications(req)`
statt Registry — Custom Agents ohne Allowlist bekommen denselben ehrlichen Fallback) +
`ToolLoopRequest`-Klassenkopf-Warnung (toBuilder erbt `agent`/`memory`). Tests:
`shouldNotExposeParentAgentToNestedLoop` ·
`subCompactMustNotClearParentMemory` · `subLoopHintAttributesToSubAgent` (3 Tests auf
UC-CC-1).

**Hotfix Paul (2026-09-27, ToolService:216):** `agent == null || !hasCompactTool` → Fallback-Hint
(„cannot be compacted") — **Compact geht nur mit Agent**; `agent == null` ist damit die
ausdrückliche Semantik „dieser Loop kann nicht kompaktieren" (statt nur der Search-Sonderfall).
Damit hat sich der ehrliche Fallback von „ohne Compact-Tool" auf „ohne Compact-Tool **oder** ohne
Agent" erweitert. **Spam-Guard (Bug A):** der Fallback-Hint kommt **genau einmal pro
Memory** (`!memory.containsMessage(msg)`, ToolService:220 — Pauls Ersteinbau war invertiert, Dev
hat die Negation gefixt). Test: `fallbackHintIsAddedOnce`. Nebenbefund: der agent==null-Zweig
lenkte bestehende Hint-Tests in den Fallback — diese fahren jetzt mit minimalen Mock-Agenten
(`hintAgent()`) und testen wie beabsichtigt den COMPACT_HINT-Zweig (R-CC-4/R-CC-10);
Doppeltester gestrichen/merged.

**toBuilder-Entscheid (Dev-Analyse, ADR-0058):** nur **1** Prod-Call-Site (`SearchAgentTool:47`);
Sklaven bauen fresh (`PoDelegateTool:239` → `AbstractAgent:286-297` mit `.agent(this)` = Sklave) —
keine weitere Lücke. toBuilder bleibt (implizite Vererbung von 7 Feldern ist der Vorteil; eine
Factory verschiebt das Risiko nur in den Factory-Body). Nebenbefund (eigener Punkt, s.
open-points): stateful `ApiRetry` wird via toBuilder geteilt — parallele Nested-Calls würden sich
bewerfen (sequenziell harmlos). Die `StreamingBridge` entsteht je Aufruf frisch
([agent-error-memory.md](agent-error-memory.md) R-AEM-4).

**Root Cause (verifiziert, Paul markiert die Stelle):** `SearchAgentTool.java:47-51` baut den
Nested-Request per `this.request.toBuilder()` und überschreibt `staticMessages`, `toolFilter`,
`memory`, `agentConfig` — **aber nicht `.agent()`**. Der Sub-Loop trägt daher den **Parent-Agenten**
(Jon). `CompactSessionTool.java:23` löst im Search-Loop Jons Agent auf → der
Context-Warning-Lese-Compact von Search hat **Jons Memory gecleart und mit dessen Summary re-geseed**
(`AbstractAgent.java:337`). Kein Usage-Summen-Bug — `addResult` setzt (addiert nicht,
`ThreadSafeMemory.java:233/251`); der Smoke-Sprung `memory=31002 / estimate=1902` war
post-Compact-Re-Seed neben Pre-Compact-Call-Input. Selbe Wurzel erklärt: Hint-Fehlzuschreibung
(`ToolService.java:221` — Sub-Loop-Hints landen auf dem Parent) und den Static-Swap
(`ToolService.java:166-169` — Search bekam Jons System-Prompt). Search **hat** `compactSession`
(Filter schließt es nicht aus) — entgegen der bisherigen Annahme „kein Compact-Tool".

**SOLL:**
1. Der Nested-Request überschreibt `.agent()` — **nie** erbt er den Parent-Agenten. Damit fallen
   Compact-auf-Parent, Hint-Fehlzuschreibung und Static-Swap mit derselben Wurzel weg.
2. `compactSession` fliegt aus dem Search-Tool-Filter — ohne Compact-Tool antwortet der Sub-Loop
   ehrlich („cannot be compacted"-Fallback, `ToolService.java:213-215`).
3. `ToolLoopRequest` bekommt am Klassenkopf eine **Warnung**: `toBuilder()` erbt `agent` (und
   `memory`) — Nested-Requests müssen beide explizit setzen.
4. `toBuilder` bleibt **grundsätzlich** erhalten (implizite Vererbung der unveränderten Felder ist
   der Vorteil) — Kosten/Nutzen-Abgleich durch Dev mit Evidenz; bricht die Analyse die
   Annahme (Entfernung klar billiger/sicherer), STOP-AND-ASK an Jon statt still umdrehen.

#### UC-CC-1 — Usage-/Agent-Trennung Parent/Sub-Agent

- GIVEN der Parent-Agent ruft `searchAgent` WHEN der Nested-Loop Tools auflöst THEN
  `request.getAgent()` ist **nicht** der Parent-Agent.
- GIVEN der Sub-Loop ruft `compactSession` (oder would-be) WHEN done THEN das Parent-Memory ist
  **unverändert** (kein clear/re-seed).
- GIVEN der Sub-Loop feuert einen Compact-Hint WHEN die Zeile emittiert wird THEN die
  Zuschreibung nennt den Sub-Agenten, nicht den Parent.

**Tests (Dev, Estimates statt echter Usage):** `shouldNotExposeParentAgentToNestedLoop` (heute
rot) · `subCompactMustNotClearParentMemory` (heute rot) · `subLoopHintAttributesToSubAgent`.
Roboter-Smoke danach durch Paul (Branch bleibt `story/compact-input-budget`).

### R-CC-16 ❌ — Compressor schreibt die neue Context-Größe in die Compact-End-Zeile (2026-09-27, Paul; Ziel-Zeile 2026-10-24 auf R-CT-8 nachgezogen)

Der Compact (`compactSession`) ergänzt in der uniformen Compact-End-Zeile
([R-CT-8](compact-lock.md)) die **vom Compressor-LLM gemeldete Input-Größe** (was der Compact-Call
selbst an Context sah — ohne die Static-Inhalte). Die bisherige Estimate-Anzeige bleibt unverändert
(nebeneinander): die Schätzung zählt ContextItems mit und liegt dadurch bewusst über der nackten
LLM-Größe.

- GIVEN der Compact-LLM meldet `usage.inputTokenCount = N` WHEN die End-Zeile emittiert wird THEN
  enthält sie die LLM-Context-Größe (ohne Static) **und** die bisherige Estimate.
- GIVEN der Compact-LLM meldet keine Usage WHEN die End-Zeile emittiert wird THEN fällt sie auf die
  Estimate allein zurück (kein `n/a`-Rauschen nötig — ehrliche Abwesenheit).

### R-CC-17 ✅ done — „Log biggest overflow": größte Message beim Compact loggen (2026-09-30, Paul; U1–U4)

Anlass: Plan-Overflow `974105 tokens` vs `n_ctx 170240` — der Status zeigte 23k; die Ursache
(eine Riesen-Message in der History, vermutlich ein Tool-Result) ist im Log unsichtbar. **Das
Logging kommt VOR dem Auto-Compact-Feature** (offen) — Diagnose zuerst.

- GIVEN der Context übersteigt das Modell-Limit um mehr als 30 % WHEN Compact aufgerufen wird THEN
  loggt der Compact die **größte Message der History komplett** als `WARN` — mit Größe (chars +
  geschätzte Tokens) und Role; der Inhalt selbst zeigt, ob es ein Tool-Result war („wir sehen in
  der Nachricht selbst, ob es ein Tool call war oder was"). Nur die EINE größte Message landet
  komplett im Log — daneben die üblichen Compact-Stats (R-CC-10-Dreiklang), keine weiteren Dumps.
- GIVEN Context unter dem Limit WHEN Compact läuft THEN kein Biggest-Message-Dump (normales
  Compact-Logging unverändert).
- Tie-Break bei Gleichstand (zwei gleich große Messages): klärt der Plan, nicht still.

🔒 **Entscheidung Paul (2026-09-30):** Nein — der 400-`exceed_context_size_error`-Pfad **ohne**
Compact wird nicht zusätzlich instrumentiert (kein Eingriff in den Fehlerpfad). R-CC-17 bleibt
Compact-only. Sichtbarkeit für den 400-Fall kommt stattdessen über ein neues Feature (🚧 in design,
[open-points.md](../../docs/open-points.md)): **API-Fehler werden ins Agent-Memory eingefügt**, damit der
Agent den Abbruch kennt und nachfolgend reagieren kann.


### R-CC-18 — Voller Context: Compact direkt statt auf den Hint warten ✅ done (2026-10-28, Revision „zustandslos, Fehlschlag → Retry → User"; Review CONCERNS ohne Blocker; zuvor ✅ 2026-10-18/27)

**Anlass:** Der Compact-Hint (R-CC-4) ist eine *Bitte* ans Modell. Ist der Context bereits über dem
Budget, kommt sie zu spät — der nächste Provider-Call geht unverändert raus und stirbt am
Modell-Limit. Innerhalb der Tool-Schleife gab es **keinen harten Auslöser**; der Pre-Turn-Gate in
`AbstractAgent.doCall` griff nur einmal pro Turn, **vor** dem ersten Call. Dieser Gate wurde am
2026-10-19 zuerst ersatzlos entfernt — und am selben Tag als **R-CC-20** wieder eingeführt, weil
ohne ihn Turns ohne Tool-Runde ungeprüft blieben (externes Review, 2026-10-19; Faktor und Gate sind
getrennte Entscheidungen, [ADR-0071](../../docs/adr/0071-compact-policy-owned-by-delegation.md)).

**Entscheidung ist zustandsbasiert, nicht ereignisbasiert:** geprüft wird nach jeder Tool-Runde,
unabhängig davon, ob gerade `compactSession` gerufen wurde (im Stuck-Pfad — nur-think-Runden — bleibt
es beim erzwungenen Hint). Das ersetzt das bisherige
Ereignis-Gate (`ranTool(compactSession)` + Turn-Merker) ersatzlos.

- **R-CC-18.1 — Direkt:** `used > autoCompactAfter` (die **rohe** Config; kein Agent-Faktor mehr) **und**
  Memory > `MIN_COMPACT_MESSAGES` ⇒ `agent.compact(monitor, null)` **direkt** ausführen (R-CC-8 bleibt scharf);
  danach Zähler re-derived (R-CC-2) und Static neu gebaut. Der Compact meldet sich über die uniforme
  Start-/End-Zeile ([R-CT-8](compact-lock.md), Revision 2026-10-24 — keine eigene „Direct compact for
  …"-Zeile mehr; der Anlass ist aus den Zahlen ablesbar). Das frühe Compacten von Jons Sklaven ist
  **nicht** hier verankert, sondern in der Delegation ([po-agent-jon.md](po-agent-jon.md) R18,
  [ADR-0071](../../docs/adr/0071-compact-policy-owned-by-delegation.md)).
- **R-CC-18.2 — Hint im Band:** `used > 92 %` (seit R-CC-22, vorher 95 %) **und** ≤ Budget ⇒ Hint wie bisher — R-CC-4-Dedup
  unverändert (einer pro Memory; nach erfolgreichem Compact wieder scharf, weil das Memory geleert
  wird).
- **R-CC-18.3 — Sonst nichts:** kein Text, keine Message, kein Log.
- **R-CC-18.4 — Kein zusätzlicher Text ins LLM-Memory:** die Reinsert-UserMessage endet bereits
  mit dem Marker-Block `Session compacted:` + Summary (R-CC-9), der `onTool`-Report trägt die Zahlen. Ein zweiter Hinweis wäre
  Rauschen und ein neuer Sonderfall für die Stufenkürzung.
- **R-CC-18.5 — Zustandslos, ein Fehlschlag geht an den User** (✅ Revision 2026-10-28, Paul:
  „zwei einfache if-Blöcke"): die Entscheidung kennt keinen Turn-Merker. Nach jeder Tool-Runde gilt
  allein der Zustand: über Budget → compact; im 95-%-Band → Hint; sonst nichts. Ein erfolgreicher
  Compact sperrt nichts — wächst das Memory im selben Turn erneut über das Budget, wird erneut
  compactiert. Ein **API-Fehler** des Compressor-Calls wird wiederholt — mit derselben Retry-Logik
  wie jeder Modell-Call ([agents-retry.md](agents-retry.md), `ApiRetry`), kein eigener Compact-Retry.
  Sind die Wiederholungen erschöpft **oder** liefert der Compact ein anderes Ergebnis als
  `COMPACTED` (leere Summary, nichts zu kompaktieren), **endet der Turn mit dem Fehler beim User** —
  es geht kein Call über Budget raus. Ein Retry nach erfolgreichem Re-Seed läuft in
  `SKIPPED_SMALL` (R-CC-8: das re-geseedete Memory liegt unter `MIN_COMPACT_MESSAGES`) — es wird
  nie doppelt kompaktiert. Wirft der Compact erst **nach** dem `clear()` (z. B. `renderTurnContext`),
  bleibt das Memory im geleerten Zustand und der Turn endet — Vorbestand, nicht vom Retry verursacht.

  ```mermaid
  flowchart TD
    R[Tool-Runde fertig] --> B{used > Budget?}
    B -- ja --> C[compact]
    C -- COMPACTED --> N[nächster Call, kleines Memory]
    C -- Fehler --> RT{Wiederholung übrig?}
    RT -- ja --> C
    RT -- nein --> U[Turn endet, Fehler an User]
    B -- nein --> H{used > 95 %?}
    H -- ja --> HI[Compact-Hint] --> N2[nächster Call]
    H -- nein --> N2
  ```

- GIVEN der Direkt-Compact im Turn war erfolgreich WHEN das Memory im selben Turn erneut über das
  Budget wächst THEN wird vor dem nächsten Call erneut direkt compactiert. *(UC-CC-2)*
- GIVEN über Budget WHEN der Compact scheitert und keine Wiederholung mehr übrig ist THEN endet der
  Turn, der User sieht den Fehler und es geht **kein** weiterer Provider-Call raus. *(UC-CC-2)*

- GIVEN `used` 170001 und Budget 160000 WHEN der nächste Call ansteht THEN ist compactiert, **bevor**
  der Call rausgeht — der Call trägt die neue, kleine History. *(Test: `directCompactBeforeCall`)*
- GIVEN `used` 155000 (96,9 % von 160000, über dem 92-%-Band) WHEN die Runde endet THEN Hint, kein Direkt-Compact.
  *(Test: `hintOnlyInTheBandBelowBudget`)*
- GIVEN `compactSession` lief in dieser Runde erfolgreich WHEN danach geprüft wird THEN greift keine
  weitere Regel — der Speicher ist klein (kein Sonder-Gate mehr nötig). *(Test:
  `afterSuccessfulToolCompactNoRuleFires`)*
- GIVEN `autoCompactAfter <= 0` (Feature aus) WHEN über Budget THEN kein Direkt-Compact
  (R-CIB-1-Semantik: 0 = off). *(Test: `directCompactRespectsOffSwitch`)*
- GIVEN Memory ≤ `MIN_COMPACT_MESSAGES` WHEN über Budget THEN kein Direkt-Compact (R-CC-8) — der
  Provider-Fehler bleibt der ehrliche Ausgang. *(Test: `directCompactRespectsMinMessages`)*

#### UC-CC-2 — directCompactIsStateless ✅ done (2026-10-28)
- GIVEN ein Turn, dessen Direkt-Compact erfolgreich war (`COMPACTED`) WHEN das Memory im selben Turn
  erneut über `autoCompactAfter` wächst THEN wird vor dem nächsten Call erneut direkt compactiert.
- GIVEN über Budget WHEN der Direkt-Compact scheitert und keine Wiederholung mehr übrig ist THEN
  endet der Turn mit dem Fehler beim User — kein Provider-Call über Budget.

**Kein Pre-Turn-Gate für den Faktor:** `AbstractAgent` compactet nie nach einer Agent-Eigenschaft —
die 0.7-Regel lebt allein in der Delegation ([ADR-0071](../../docs/adr/0071-compact-policy-owned-by-delegation.md)).
Der Check vor dem Turn selbst ist zurück und rechnet roh: **R-CC-20**.

### R-CC-20 — Vor dem Turn prüfen, bevor die frische Meldung angenommen wird ✅ done (2026-10-20, Schwelle 95 %)

**Anlass:** R-CC-18 prüft nur **nach** einer Tool-Runde (`ToolService.executeLoop`,
`isToolrequest`-Zweig). Ein Turn, der ohne Tools antwortet — der erste Call, ein reiner Chat-Turn,
jeder gequeute Follow-up — lief damit **gar nicht** durch eine Prüfung: ein Context über Budget ging
ungeprüft in den nächsten Provider-Call. Der In-Loop-Hint fängt nur, wer wieder Tools ruft.

- **R-CC-20.1 — Zeitpunkt:** Der Check läuft am Anfang von `AbstractAgent.doCall`, **vor**
  `renderTurnContext` und **bevor** die frische User-Message ins Memory geht. Eine frische Meldung
  darf nie durch einen Compact verschwinden — dieselbe Garantie wie für Standing Orders
  ([ADR-0010](../../docs/adr/0010-standing-orders-setactiveagent-hook.md)). `call()` schickt jede gequeute
  Message als eigenen `doCall`-Turn durch, also greift der Check auch dort.
- **R-CC-20.2 — Entscheidung:** Ab 2026-10-20 (Paul): der Pre-Turn-Compact feuert bei **`used > 95 %`**
  des rohen Budgets (Integer-Mathe `budget * 95 / 100` — exakte, deterministische Schwelle ohne
  Floating-Point), strikt
  größer — exakt 95 % feuert nicht. Der In-Loop-Hint liegt seit R-CC-22 bei 92 %, davor
  kompaktiert der Agent selbst: im Tool-Loop weiß das System nicht, was wichtig ist
  (Hint → der Agent compactet selbst), vor dem Turn wissen wir es (die frische Message) — deshalb wird
  da direkt compactiert, kein Hint am Turn-Anfang, für niemanden. Der Zähler ist vorausschauend
  (R-CC-19), eine höhere Schwelle (z. B. 98 %) läge unterhalb der Schätz-Drift — ein 97-%-Turn kann am
  Provider trotzdem sterben. **Bis 2026-10-20 lautete die Schwelle `> 100 %`** (rohe Budget). Memory >
  `MIN_COMPACT_MESSAGES` (R-CC-8), Budget > 0 (R-CIB-1). Danach Zähler re-derived (R-CC-2) und Static
  neu gebaut — wie beim Direkt-Compact der Schleife (R-CC-18.1). **Kein Hint-Band am Turn-Anfang, für
  niemanden:** ein reiner Chat-Turn springt von < 95 % direkt in den Pre-Turn-Compact — bewusst, denn
  der Compact läuft **vor** der frischen Message (R-CC-20.1) und der Compressor preserved die History
  als Summary; die dauerhafte Kuratierung läuft über `memoryAdd` (persistiert, nach dem Compact wieder
  injiziert). Verlust-Rest = Chat-History-Details, die noch nicht persistiert sind.
- **R-CC-20.3 — Tool-Results werden bewusst nicht vorgezogen:** geprüft wird nie *vor* dem Einfügen
  eines Tool-Results, sondern nur nach der Runde (R-CC-18.1, mit dem vorausschauenden Zähler aus
  R-CC-19). Begründung (Paul 2026-10-19): ein stark überschießendes Tool-Result (z. B. 200k) sieht man
  **nach** dem Einfügen — compacten davor gewinnt nichts, weil das Result danach trotzdem hineinläuft.
  Ein Tool-Result darf also ins Compact laufen; sein Inhalt ist nicht verloren.
- **R-CC-20.4 — Queued Messages:** keine Sonderbehandlung. Eine während des Laufs injizierte
  `!`-Message ist nicht geschützt — dieser Fall wird bewusst ignoriert.
- **R-CC-20.5 — Ein Compact-Fehler killt den Turn nicht (externes Review 2026-10-20):** Der Compressor
  kann werfen — Netz-/API-Fehler aus `chatModel.callBlocking` propagieren, eine `null`-Response wirft
  `IllegalStateException` (`CompactService.compact`). Nur eine leere Summary ist ein `FAILED_EMPTY`-Status.
  Fängt `preTurnCompact` nichts, bricht `doCall` ab, **bevor** die frische Message ins Memory geht, und
  `call()` rettet nur die Queue — die Meldung ist weg. SOLL: der Pre-Turn-Compact läuft in try/catch; bei
  einem Fehler `onProblem` melden und **ohne Compact weitermachen** (der Kontext ist nur über Budget, das
  Modellfenster ist noch nicht voll — der Provider-Call ist der ehrliche Ausgang, wie beim FAILED_EMPTY).
  Im In-Loop-Direkt-Compact gilt bewusst das Gegenteil: dort ist die frische Message schon im Memory,
  ein Fehlschlag beendet den Turn (R-CC-18.5).

- GIVEN `used` 90 000 und Budget 80 000 WHEN ein neuer Turn startet THEN ist compactiert, **bevor**
  der Provider-Call rausgeht, und die frische User-Message steht danach im Memory.
  *(Test: `preTurnCompactKeepsFreshMessage`)*
- GIVEN `used` über Budget WHEN ein gequeuter Follow-up als eigener Turn läuft THEN greift derselbe
  Check. *(Test: `preTurnCompactAppliesToQueuedFollowUp`)*
- GIVEN `autoCompactAfter <= 0` WHEN über Budget THEN kein Compact (R-CIB-1).
  *(Test: `preTurnCompactRespectsOffSwitch`)*
- GIVEN Memory ≤ `MIN_COMPACT_MESSAGES` WHEN über Budget THEN kein Compact (R-CC-8).
  *(Test: `preTurnCompactRespectsMinMessages`)*
- GIVEN `used == budget * 95 / 100` WHEN ein Turn startet THEN kein Compact (strikt >).
  *(Test: `preTurnCompact_atExact95Percent_noFire`)*
- GIVEN `used` zwischen 95 % und 100 % WHEN ein Turn startet THEN Compact (Schwelle seit
  2026-10-20 = 95 %, nicht 100 %). *(Test: `preTurnCompact_compactsBetween95And100`)*
- GIVEN der Compressor wirft (z. B. `null`-Response) WHEN der Pre-Turn-Check feuert THEN `onProblem`,
  der Turn läuft **ohne** Compact weiter und die frische Message steht im Memory.
  *(Test: `preTurnCompactFailureDoesNotKillTurn`)*

**Ein Ort, zwei Zeitpunkte:** die Entscheidung selbst bleibt in `HandleToolLoopCompactComponent`
(ADR-0070) — der Pre-Turn-Fall ruft dieselbe Schwelle wie der In-Loop-Hint (95 % des rohen Budgets),
nur mit frischer, nicht kompaktierbarer Meldung im Anflug; im Loop ist der 95-%-Fall der Hint, am
Turn-Anfang der direkte Compact.

**Struktur:** Die Entscheidung liegt in *einer* Komponente (`HandleToolLoopCompactComponent`), und
die Folgen eines Compacts erledigt, wer ihn ausführt (Tool bzw. Komponente) — der Tool-Loop weiß
nichts mehr über Compact. Siehe [compact-architektur.md](compact-architektur.md) und
[ADR-0070](../../docs/adr/0070-compact-decision-in-one-component.md).


### R-CC-19 — Der Zähler ist vorausschauend: Provider-Input **plus** angehängte Messages ✅ done (2026-10-19)

`totalTokenUsed` beschreibt die Kontextgröße **so wie sie jetzt aussieht**, nicht nur den letzten
Provider-Call: Provider-`inputTokenCount()` des letzten Requests **plus** die chars/3-Schätzung aller
seither angehängten Messages (AI-Message mit den Tool-Calls — sie geht beim nächsten Request wieder
mit — und die Tool-Results dieser Runde). `addResult` setzt den Wert nach dem Append,
`tokenIsEstimate` ist danach `true`; `lastProviderInputTokens`/die Diagnose bleiben unverändert
(reiner Beobachtungswert, R-CC-10).

**Warum:** der Provider-Wert ist per Definition der **vorige** Request — die Ergebnisse der gerade
beendeten Tool-Runde fehlen darin. Ein einzelnes großes Tool-Result (200k-`readFile`, breiter
`grep`) hebt den **nächsten** Request über das Limit, während der Zähler noch unter dem Budget
steht: der Direkt-Compact (R-CC-18.1) feuert nicht und der Call stirbt am Modell-Limit
(`exceed_context_size_error`). Dieselbe Fehlerklasse, gegen die R-CC-18 gebaut wurde — R-CC-18
allein heilt sie nicht, weil es den veralteten Wert liest.

- GIVEN Provider meldet `input=100000` und die Runde hängt 100.000 Zeichen an
  WHEN danach ein Gate prüft THEN ist `used` ≈ 100.000 + 33.333 (chars/3), nicht 100.000.
  *(Test: `ThreadSafeMemoryInputTokenCountTest#countsInputPlusAppended`)*
- GIVEN `used` noch unter Budget, aber `used + angehängte Schätzung` darüber
  WHEN die Tool-Runde endet THEN kompaktiert R-CC-18.1 direkt.
  *(Test: `HandleToolLoopCompactComponentTest#countsAppendedMessagesOfTheFinishedRound`)*
- GIVEN mehrere Runden ohne Provider-Usage (lokales Modell)
  WHEN `addResult` läuft THEN bleibt der Fallback Estimate über die **ganze** Memory (kein
  Doppelzählen der bereits geschätzten Messages).
  *(Test: `ThreadSafeMemoryInputTokenCountTest#estimateFallbackDoesNotDoubleCount`)*

### R-CC-21 — Leere „ok"-Antworten gehen nicht in den Compact ✅ done (Paul 2026-11-13)

Beim Aufbereiten des Compact-Inputs entfällt jede KI-Antwort, deren Text genau „ok" ist und die
weder Tool-Aufrufe noch Thinking trägt. Das Memory selbst bleibt unverändert — die Antwort hält dort
die vom Provider verlangte Rollenfolge. **WEIL:** das Memory fügt solche Antworten als Füller ein
(vor Nachreichungen einer Tool-Runde, nach einem Tool-Result ohne KI-Antwort); für die
Zusammenfassung tragen sie nichts, auch ein echtes „ok" des Modells nicht — eine Markierung wäre
für alte Histories wirkungslos.

#### UC-CC-3 — compactInputSkipsBareOk ✅

```gherkin
Given das Memory enthält "USER: lies a.txt", eine KI-Antwort mit Tool-Aufruf, das Tool-Result, eine KI-Antwort "ok" und "USER: weiter"
When der Compact seinen Input aufbereitet
Then enthält der Input die Blöcke für "lies a.txt", den Tool-Aufruf, das Tool-Result und "weiter"
  And der Input enthält keinen Block "AI:" mit dem Text "ok"
  And das Memory enthält die KI-Antwort "ok" weiterhin
```

#### UC-CC-4 — compactInputKeepsOkWithContent ✅

```gherkin
Given das Memory enthält eine KI-Antwort "ok" mit Thinking "prüfe Pfad"
  And eine KI-Antwort "ok, erledigt"
When der Compact seinen Input aufbereitet
Then enthält der Input beide KI-Antworten
```

### R-CC-22 — Der Agent übergibt selbst: handover ersetzt die History ✅ done (Paul 2026-12-22, gebaut + reviewed 2026-12-22)

Ab **> 92 %** des rohen Budgets (`autoCompactAfter`, Integer-Mathe `budget * 92 / 100`, strikt
größer) bekommt der Agent nach einer Tool-Runde den Compact-Hinweis: Dauerhaftes zuerst ins Doc,
Memory oder einen Skill schreiben, dann selbst `compactSession` rufen. Der Parameter heißt
`handover` (bisher `preserve`). Ein `handover` ab 100 Zeichen (nach trim) **ersetzt** die History —
kein Compressor-Aufruf. Ist er leer oder kürzer, gilt der Aufruf als defekt: der Compressor fasst
zusammen wie bisher, der `handover`-Text steht dahinter.

**Neuaufbau — genau eine Nachricht, wie jeder Compact:** die gesamte History wird gelöscht, auch die
KI-Antwort mit dem `compactSession`-Aufruf (samt Text und Thinking) und sein Ergebnis. Danach steht
im Memory genau eine Nutzernachricht — die Reinsert-Nachricht mit dem Präfix von heute
(`Session compacted:`, R-CC-9), den One-Time-Orders des Turns, den Context-Items und dem `handover`.
Der einzige Unterschied zum Compact ohne `handover`: dort erzeugt der Compressor den Text, hier
kommt er vom Modell selbst. Der Turn endet nicht, das Modell ist sofort wieder am Zug.

Ruft das Modell in derselben Antwort weitere Werkzeuge, laufen sie in der Reihenfolge der Antwort;
kompaktiert wird erst am Ende der Runde. Hinter der Reinsert-Nachricht folgen dann eine KI-Nachricht
**ohne Thinking** nur mit diesen Aufrufen und deren Ergebnisse — egal ob vor oder nach
`compactSession` gerufen (das Modell kannte keines dieser Ergebnisse, als es den `handover` schrieb).
Die letzte Nutzernachricht wird nicht mitgeführt — Nutzer-Anweisungen gehören wörtlich in den
`handover`.

**Ein eigener `handover` wird immer genommen:** die Sperren gelten nur für den Weg zum Compressor
(Mindestzahl R-CC-8 `MIN_COMPACT_MESSAGES`). Schreibt das Modell einen `handover` ab 100 Zeichen,
wird immer kompaktiert, auch bei wenigen Messages.

Die Tool-Beschreibung nennt kurz, was in `handover` gehört (Kern aus dem Compressor-Prompt):
Nutzer-Anweisungen wörtlich (die neueste gilt), Ziel und Entscheidungen samt WARUM, Pfade (Plan,
Spec, Dateien), was erledigt ist, offene Frage an den Nutzer, nächster konkreter Schritt, teuer
erarbeitete Fakten (`file:line`, letzte Fehlermeldung wörtlich); was in Dateien steht, nur als Pfad.
Der Hinweis sagt, dass `handover` das Einzige ist, was bleibt.

Was auf dem `compactSession`-Ergebnis mitfährt (dringende Queue-Nachricht, Runden-Abschluss), geht
nie verloren: es steht nach dem Compact hinter der Reinsert-Nachricht bzw. hinter dem Fehlertext.

Unverändert: vor dem Turn kompaktiert bei > 95 % der Compressor (R-CC-20) — der Agent kann dort
kein `handover` schreiben; Jons Teammitglieder kompaktiert vor jedem Auftrag der Compressor bei
0.7 ([ADR-0071](../../docs/adr/0071-compact-policy-owned-by-delegation.md)), im Loop bekommen sie den
Hinweis wie jeder Agent; ein Sub-Loop ohne eigenen Agenten (Search) bekommt ab 92 % den
Fallback „antworte jetzt mit dem, was du hast" (R-CC-15). Ignoriert der Agent den Hinweis, bleibt der
Direkt-Compact über dem Budget (R-CC-18.1) das Netz — diese Logik ändert sich nicht (Paul 2026-12-22).

**WEIL:** der Agent kennt Absicht, offene Frage und Wortlaut des Nutzers, der Compressor nicht;
Compressor-Zusammenfassung **und** `preserve` doppeln den Stand und erzeugen Widersprüche
(gemessen 2026-12-22: eine Paul-Regel stand in beiden Fassungen verschieden). Eine mitgeführte
Nutzernachricht wüchse von Compact zu Compact oder ginge beim zweiten verloren — der gemessene
Fehler war eine umformulierte Regel, keine verlorene Nachricht. Für die README und
die Homepage: unter 64k Kontext ist ein Agent fürs Coding nicht sinnvoll — zwischen Hinweis und
Budget bleibt sonst zu wenig Platz für die Übergabe.

#### UC-CC-5 — handoverReplacesHistory ✅

```gherkin
Given das Memory enthält 40 Messages
When der Agent "compactSession" mit einem handover von 600 Zeichen ruft
Then läuft kein Compressor-Aufruf
  And das Memory enthält genau eine Nutzernachricht
  And diese Nachricht beginnt mit "Session compacted:" und enthält den handover-Text genau einmal
  And das Memory enthält keinen Aufruf von "compactSession"
  And der Turn läuft mit dem nächsten Modell-Aufruf weiter
```

#### UC-CC-6 — shortHandoverFallsBackToCompressor ✅

```gherkin
Given das Memory enthält 40 Messages
When der Agent "compactSession" mit dem handover "weiter" ruft
Then fasst der Compressor die History zusammen
  And das Memory enthält genau eine Nachricht mit der Zusammenfassung und dem handover-Text "weiter"
```

#### UC-CC-7 — compactHintAt92Percent ✅

```gherkin
Given das Budget ist "100000" Tokens
  And das Memory enthält mehr als 3 Messages
  And "93000" Tokens sind belegt
When eine Tool-Runde endet
Then bekommt der Agent den Compact-Hinweis
  And es läuft kein Compact
```

#### UC-CC-8 — chainedToolCallsFollowTheHandover ✅

```gherkin
Given das Memory enthält 40 Messages
When das Modell in einer Antwort mit Thinking "diskReadFile", "compactSession" mit einem handover von 600 Zeichen und "diskGrepFiles" ruft
Then beginnt das Memory mit der Nutzernachricht, die den handover-Text enthält
  And danach folgt eine KI-Nachricht ohne Thinking nur mit den Aufrufen "diskReadFile" und "diskGrepFiles"
  And danach folgen deren Ergebnisse in dieser Reihenfolge
  And das Memory enthält keinen Aufruf von "compactSession"
```

#### UC-CC-9 — handoverIgnoresMinMessages ✅

```gherkin
Given das Memory enthält 3 Messages
When der Agent "compactSession" mit einem handover von 600 Zeichen ruft
Then läuft kein Compressor-Aufruf
  And das Memory enthält genau eine Nutzernachricht mit dem handover-Text
```



## Info (2026-09-25, Paul — „China API leak", nur notiert, kein Bau)

GIVEN API-Modell-Limit ≈ 26.3k WHEN im Compact-Log 300k Context-Größe erschien THEN Compact-Hint
+ Modell ruft Compact-Tool. Beim zweiten Aufruf zeigte das Log 600k (Verdopplung), während der
Header korrekt **80k** anzeigte und auch der Compact-Aufruf selbst nur 80k Context sah.
**Befund:** Die **Größenbestimmung im Compact-Log** war falsch (Header und tatsächlicher
Compact-Input waren richtig). Revisit nur bei Reproduktion — verwandt mit
[header-state-leak.md](../../org.sterl.llmpeon/docs/header-state-leak.md) und R-CC-1 (Zähler = `inputTokenCount()`).
