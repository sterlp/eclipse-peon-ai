---
idPrefix: CIB
---

# Compressor-Input-Budget (R-CIB) — budgetierter Compact-Input

> **Status:** R-CIB-1…6 **✅ done** (2026-09-25, Review ACCEPTED) · R-CIB-7/8 **✅ done** (Paul 2026-12-25, reviewed).
> **Einstiegs-Doc:** [compact.md](compact.md) (Zähler & Result, Präfix CC) ·
> **ADR:** [ADR-0056](../../docs/adr/0056-compact-component-and-render-modes.md) ·
> **Architektur:** [compact-architektur.md](compact-architektur.md).
> **Komponente:** core-Package `compact` — Staging in `ContextTrimComponent` (pure), Token-Mathe
> zentral in `ChatMessageUtil`, LLM-Call + Logging in `CompactService`.

> **Warum ein eigenes Doc:** die Input-Budget-Regeln tragen den eigenen ID-Präfix `CIB` — der
> Docs-Linter verlangt ein Präfix je Feature-Doc ([docs-linter.md](docs-linter.md), R-DL-17);
> Fremd-Präfixe in einem teilnehmenden Doc sind `PRAEFIX_FREMD`. `compact.md` bleibt der
> Einstieg für alles Compact-core.

## Problem

Der Compact-Input war nur per-Message begrenzt (statischer 4000er Head-Cap,
`AiCompressorAgent.java:70`) — kein Gesamt-Budget. Genau dann, wenn er gebraucht wird, kann sein
Input das Context-Fenster des Compact-Modells sprengen (Evidenz 2026-09-24: 400
`exceed_context_size_error`). Umgekehrt kappt der Blanko-Cap die Substanz weg: bei einem
200k-Zeichen-Tool-Result bleibt ~1k Token für die Summary — der Compact komprimiert das weg, was
er retten soll (Evidenz: 337461 Provider-Tokens vs. 114512 Compact-Schätzung, 61 Messages).
Dazu: keine Beobachtbarkeit — kein Logger im Compact-Pfad, keine Größe/Stufen/Dropped-Mengen;
History-JSONL wird nach dem Compact gelöscht — ein Compact-Problem ist nachträglich nicht
rekonstruierbar.

## Regeln

### R-CIB-1 — Budget & Schätzung an einer Stelle ✅ done

Budget = `autoCompactAfter` (Config, Tokens), Vergleichsbasis **ohne** Toleranz; die
**+5%-Toleranz gilt nur für den Auto-Compact-Hint** (Spielraum, damit das LLM noch Tools
aufrufen kann). **Schätzung an EINER Stelle:** `ChatMessageUtil.estimateTokens` (chars/3,
bewusst über-schätzend) ist der einzige Estimator — auch für den Compact-Input. Der alte
`join/4`-Ansatz ist verworfen (schätzte niedriger → Kürzung greift später als gedacht; zwei
Konventionen im selben Modul, F2). Werte als Estimate tragen die `~N (estimate)`-Markierung
(Zähler-Muster, [compact.md](compact.md)).

- GIVEN `autoCompactAfter ≤ 0`/unset WHEN der Compact-Input gebaut wird THEN **nie** kürzen
  (Budget „off", wie der Hint), nur Entry-Log. *(Test: `CompactStagerTest#zeroBudgetMeansNoCap`)*
- **Gate-Seite (Q2-Verifikation 2026-09-24):** das Auto-Compact-Gate behandelt `≤ 0` ebenfalls
  als **off** (`getAutoCompactAfter() > 0`-Bedingung) — sonst feuert es bei ≤ 0 jeden Turn,
  während der Stager nie kürzt. IST-Mangel, bestehend, wurde mit dieser Story geschlossen
  (Hint-Gate macht ≤ 0 bereits sauber). *(Test: `compactWithZeroBudget_gateOff`)*

### R-CIB-2 — Loop-Filter: exakt statt Substring ✅ done

Exakte Duplikate via `Set` statt `indexOf`-Substring, O(n) (`LinkedHashSet`, keep-first) —
Zweck: LLM-Hänger (50× dasselbe File) kollabieren, ohne False-Positives. Duplikat-Hygiene wurde
an der Quelle gefixt („Compact-Result genau einmal" + R-ST4). Dedup läuft **vor** den Caps
(ungecappte Strings = exakter Vergleich; nach Caps würden verschiedene Messages kollabieren).

- GIVEN 50× identische Tool-Message WHEN der Filter läuft THEN genau einmal im Input.
- GIVEN zwei Messages mit identischem Kopf (bis Truncation), differierendem Inhalt THEN beide
  bleiben (kein Substring-False-Positive — Regressions-Gegenstück zum IST; Mutation: Set-Dedup
  zurück zu Substring → Test muss rot).

### R-CIB-3 — Entry-Debug-Log: Anfangswerte ✅ done

**Sobald der Compact-Auftrag durch das Compact-Tool geht, genau EIN debug-Log** — vor jeder
Kürzung, mit den Anfangswerten: `agent, messageCount, estimatedInputTokens, budget,
thinkingEnabled` — damit Paul die Werte mit der UI (Token-Header) abgleichen kann. Bei
Budget „off" (≤ 0) ist das Entry-Log der einzige *Compact*-Log. **Klarstellung (Nachbau-Review
2026-09-26, [compact.md](compact.md); Revision 2026-10-24, R-CT-8):** der log-only Monitor für die
internen Compressor-Chat-Events ist entfallen — die Tokens streamen an den Caller-Monitor (UI) und
werden **nicht** geloggt; der Entry-Log bleibt die EINE *Compact-Ereignis*-Zeile (Level DEBUG).
**Ergänzung 2026-10-24 (externes Review, Punkt 9):** `CompactService.compact` hat **keinen**
monitorlosen Pfad mehr — der Caller-Monitor ist Pflichtparameter (R-CT-5/R-CT-8); auch Service-Tests
übergeben einen Monitor.

### R-CIB-4 — Stufen-Kürzung über Budget ✅ done

Trigger: `estimate > Ziel` (Ziel = Budget − Reserve, R-CIB-8). Re-Estimate (`ChatMessageUtil.estimateTokens`) nach
jeder Stufe. Gilt **nur im Compacter** — der Live-Context an das LLM wird nicht verändert
(kein Live-Think-Stripping, bewusst verworfen). Logic = pure Funktion
`(Memory-Snapshot, Budget) → (Input-String, Disclosure, Stats)` im `compact`-Package
([ADR-0056](../../docs/adr/0056-compact-component-and-render-modes.md)) — testbar ohne Agent-Mock.

1. **Stufe 1 — Think-Cap front + letzte echte User-Message:** Thinking wird mit **Cap 9000
   (Zeichen)** aufgenommen, Front-Cap mit `$`-Anker — **das Ende bleibt** (Konklusion steht am
   Ende, Kopf ist Prozessgeraste). Render-Modus in `ChatMessageUtil` (Options-Record,
   nicht wachsende Parameterliste). **Format seit 2026-10-18 (I1, Tagged Results):** Thinking ist
   ein eigener Block `THINK:` + Zeilenumbruch + Text (vorher inline `Think: `) — die Stufen
   klassifizieren über dieses Präfix, nicht über den Message-Typ
   ([tagged-results.md](tagged-results.md) R-TR-7). Gleichzeitig: vom Textcontent der
   User-Messages nur die **letzte mit echtem User-Text** — frühere User-Messages sind nur
   „State" (gleiche Semantik wie die Chat-Darstellung). **Echter User-Text = der ungetaggte
   TextContent** der UserMessage, erkannt am Tag, nie an der Position
   ([context-message-concept.md](context-message-concept.md), [tagged-results.md](tagged-results.md)
   R-TR-11). **`file:`-Blöcke** (R-TR-12) bleiben in **jeder** User-Message erhalten, auch in
   früheren — ein Anhang kommt nie wieder; Bilder werden Platzhalter. Der Cap der Endstufe gilt für
   sie wie für alles andere — außer in der letzten echten User-Message (R-CIB-7).
   **Ausgeschlossen von „letzte":** `COMPACT_HINT`, Reinsert-Marker, System-Nachrichten — eine
   Queue-Nachricht zählt als echter User-Text (R-CIB-7). Hint/Marker werden als **Konstanten** referenziert (nie verstreute String-Literale), damit
   der Ausschluss robust bleibt (Review F1: der Hint liegt real als UserMessage in der Memory).
   AI-Text voll.
2. **Re-Estimate** nach dem Join (`System.lineSeparator`) — estimate ≤ Ziel → fertig.
3. **Stufe 2 — Tool-Results, Tool-Arguments, Thinking auf 6000:** immer noch drüber → Cap 6000
   (Zeichen) auf alle drei (Arguments gehören dazu, F3 — sonst wandern 200k-Write-Args ungecappt
   bis zur Endstufe). **Log warn.**
   **Body-Marker (❌ specified 2026-10-19):** gekappt wird ab dem **ersten** `result:`-Marker eines
   TOOL-RESULT-Blocks — genau wie `arguments:` beim TOOL-REQUEST. Der Marker enthält einen
   Zeilenumbruch und der Tool-Name keinen, das erste Vorkommen ist damit **immer** das strukturelle.
   Enthält der Body selbst `result:` (verschachtelte Agent-Transkripte, Testlogs, JSON), darf das
   den Cap nicht aushebeln: `lastIndexOf` misst dann im Body, die Länge fällt unter den Cap und der
   Block bleibt **ungekappt** — der Compressor bekommt mehr abgeschnittenen Kontext als nötig.
   GIVEN ein Tool-Result mit 20k-Body, der `result:` enthält WHEN Stufe 2 läuft THEN ist der Block
   bei 6000 gekappt (nicht ungekappt). *(Test:
   `ContextTrimComponentTest#toolResultBodyContainingMarkerIsStillCapped`)*
4. **Endstufe — dynamisches Per-Message-Cap:** immer noch drüber → die letzte echte User-Message
   bleibt voll (R-CIB-7), ihre Schätzung geht vom Ziel ab; jede andere Message bekommt
   `capChars = restTokens × 3 / (n − 1)` (Token→Zeichen mit dem ×3-Estimator, F5; ohne echte
   User-Message `/ n`), Teiler ≥ 1 geclampt. Garantie `estimate ≤ Ziel`, solange die letzte
   User-Message samt Disclosure ins Ziel passt. Ersetzt fixe 3000-Stufe und „Text-only"-Stufe.
   **Log error.**

Konsequenz: unter dem Ziel wird **gar nicht** gekürzt — auch ein einzelnes großes Tool-Result
nicht (es passt ja). Der statische 4000er-Blanko-Cap fällt weg.

### R-CIB-5 — Disclosure: einmal am Ende ✅ done

Wurde gekürzt: der Compact-Input endet mit **`session truncated`** plus **einer Zeile** mit den
angewandten Caps („thinking capped 9000 (front), tool results 6000, per-message cap N,
duplicates collapsed M") — einmal am Input-Ende, **nicht** in jeder gekappten Message (User-
korrektur des heutigen IST). Ohne Kürzung **und** ohne gefilterte Blöcke → kein Hinweis.
`compressor.md`-Prompt erklärt die Zeile.

**Eigene Zeile, budgetunabhängig (2026-10-18, R-TR-9):** `context blocks dropped: K` steht als
**eigene Zeile nach** der Cap-Zeile, sobald K > 0 — auch bei `budget <= 0` und unter Budget. Ein
Drop ist ein **Filter**, keine Kürzung: was nicht im Input steht, muss genannt werden, sonst ist es
ein hidden filter. Die Zeile geht in die `perMessageCap`-Mathe ein (sie ist Teil der Disclosure,
gegen die der Endstufen-Cap gerechnet wird).

### R-CIB-6 — Compact-Logging: Log + Agent ✅ done

**Eine Result-Zeile pro Compact-Versuch** — dieselben Zahlen an zwei Empfänger:

- **Log:** Stufe (info Stufe 1 / warn Stufe 2 / error Endstufe), estimate vor/nach,
  Dropped-Menge (Zeichen), Result-Größe, Modell, Dauer; bei Failure Ursache + Zahlen
  (Fehlerklassen kommen mit der Compact-Retry-Story — [compact.md](compact.md)). „Log OR
  throw"-Regel unberührt (Result-Zeile ist kein Exception-Ersatz).
- **Zum Agenten:** die `CompactResult`-Zeile (Tool-Ergebnis an das LLM) trägt dieselben Zahlen
  („compressed 61 messages ~114k → input ~40k, result 2.3k, stage: tool results 6000") — das
  LLM versteht im nächsten Turn, was passiert ist. `CompactResult` wurde dafür vom Enum zum
  **Record** mit den Zahlen erweitert (Review F9; alle `compact()`-Caller per Grep verifiziert).

### R-CIB-7 — Der Compressor bekommt die letzte Nutzernachricht immer voll ✅ done

Die letzte Nutzernachricht mit echtem Text geht in **jeder** Stufe ungekürzt an den Compressor, auch
in der Endstufe — ohne Notbremse; deren Per-Message-Cap verteilt nur das Rest-Budget nach Abzug dieser
Nachricht auf die übrigen. Eine Queue-Nachricht ist eine Nutzernachricht wie jede andere: ihr Marker
`[Queued Message] (HH:mm):` schließt sie **nicht** aus. Frühere Nutzernachrichten, direkt oder aus der
Queue, bleiben wie in R-CIB-4 Stufe 1 nur State. **WEIL** die letzte Nutzernachricht der aktuelle
Auftrag ist, oft eine Kurskorrektur aus der Queue; ohne sie fasst der Compressor den alten Kurs
zusammen, und der Agent arbeitet nach dem Compact am falschen Ziel weiter. Die Schätzung (Zeichen / 3)
liegt über den echten Tokens; die Reserve aus R-CIB-8 trägt deshalb auch eine lange letzte Nachricht.
Restrisiko, bewusst hingenommen (Paul 2026-12-25): eine riesige eingefügte Nachricht geht voll an den
Compressor.

#### UC-CIB-1: Die Kurskorrektur aus der Queue überlebt den Compact

```gherkin
Given der Nutzer hat "Baue Feature A" gesendet
  And danach startet die Queue-Nachricht "Nimm B statt A" einen eigenen Turn
  And der Verlauf liegt über dem Budget des Compressors
When der Compact läuft
Then enthält der Compressor-Input "Nimm B statt A" vollständig
  And von "Baue Feature A" bleiben nur Dateien und Bild-Platzhalter
```

### R-CIB-8 — Der Compressor-Input lässt Platz für die Antwort ✅ done

Ziel der Kürzung (R-CIB-4) ist **Budget − 6000 Tokens**, nicht das volle Budget; bei einem Budget unter
12000 ist die Reserve das halbe Budget. Liegt der Input schon unter dem Ziel, wird nichts gekürzt. Ein
Compact bei 95 % kürzt deshalb bei Budgets unter 120k ein wenig — gewollt. **WEIL** der Compressor Platz
für Compress-Prompt und Antwort braucht, sonst scheitert er genau dann, wenn er gebraucht wird. Für
Coding empfehlen wir ohnehin mindestens 64k Budget (Homepage „Compact").

#### UC-CIB-2: Die Kürzung zielt auf Budget minus Reserve

```gherkin
Given das Budget ist "64000" Tokens
  And der geschätzte Compressor-Input ist "60000" Tokens
When der Compressor-Input gebaut wird
Then ist der geschätzte Input höchstens "58000" Tokens
  And die Disclosure "session truncated" steht am Ende
```

## BDD

```
GIVEN History unter dem Ziel (estimate ≤ Budget − Reserve, R-CIB-8)
WHEN der Compressor baut seinen Input
THEN keine Message wird gekürzt
AND reine Context-Blöcke (TaggedInput, [tagged-results.md](tagged-results.md) R-TR-9) sind entfernt
AND die Zahl der entfernten Blöcke steht als eigene Zeile `context blocks dropped: K` am Ende
AND der Input enthält alle übrigen Messages vollständig inkl. Thinking
AND kein "session truncated"-Hinweis (ohne Kürzung; ohne Blöcke auch keine K-Zeile)
AND genau ein debug-Log mit Anfangswerten (agent, messageCount, estimate, budget)

GIVEN autoCompactAfter ≤ 0 oder unset
WHEN der Compact-Input gebaut wird
THEN wird nie gekürzt, egal wie groß der Estimate ist
AND reine Context-Blöcke sind trotzdem entfernt (Filter ≠ Kürzung) und als K genannt
AND es gibt nur das Entry-Log

GIVEN estimate > Ziel, Stufe 1 reicht (Re-Estimate ≤ Ziel)
WHEN Stufe 1 läuft
THEN Thinking ist auf 9000 Zeichen gecappt, Front-Cap mit $-Anker — das Ende (Konklusion) bleibt
AND die letzte User-Message mit echtem User-Text (ungetaggter TextContent, samt file:-Blöcken) ist voll, frühere nur State
    (State = alles außer dem echten Text; ihre Context-Blöcke sind zu diesem Zeitpunkt bereits als K
    gedroppt, [tagged-results.md](tagged-results.md) R-TR-9)
AND die letzte User-Message ist NICHT der COMPACT_HINT / Reinsert-Marker (Konstanten-Ausschluss)
AND AI-Text ist unverändert
AND der Input endet mit "session truncated" + Cap-Zeile (einmal, am Ende)
AND Log-Level = info

GIVEN estimate bleibt nach Stufe 1 über dem Ziel
WHEN Stufe 2 läuft (Cap 6000 auf Tool-Results + Tool-Arguments + Thinking)
THEN estimate ist danach ≤ Ziel oder die Endstufe greift
AND es gibt ein warn-Log mit Stufe + Zahlen

GIVEN estimate bleibt auch nach Stufe 2 über dem Ziel
WHEN die Endstufe läuft
THEN bleibt die letzte echte User-Message voll (R-CIB-7), jede andere ist auf restTokens × 3 / (n − 1) Zeichen gecappt
AND estimate ist danach ≤ Ziel, solange die letzte User-Message samt Disclosure ins Ziel passt (Mutation: Divisor/Konvertierung mutieren → rot)
AND es gibt ein error-Log mit Stufe + Zahlen

GIVEN Context-Blöcke wurden gedroppt (K > 0) UND die Endstufe läuft
WHEN der Per-Message-Cap gerechnet wird
THEN geht die `context blocks dropped: K`-Zeile in die Disclosure ein, gegen die der Cap
     gerechnet wird (Fixed Point; sonst sprengt die Zeile das Budget um ihre eigene Länge)
AND der fertige Input nennt K

GIVEN eine einzige Message ist größer als das gesamte Budget und ist nicht die letzte echte User-Message
WHEN die Endstufe läuft
THEN diese Message wird auf das Per-Message-Cap gekappt und der Compact liefert

GIVEN Dedup allein bringt den Estimate unter das Ziel
WHEN der Input gebaut ist
THEN die Disclosure-Zeile nennt "duplicates collapsed: N" (kein stilles Entfernen)

GIVEN keine UserMessage mit echtem User-Text in der History
WHEN Stufe 1 läuft
THEN keine User-Message-Reduktion (Regel greift ins Leere, kein Fehler)

GIVEN ein Compact-Auftrag geht durch das Compact-Tool
WHEN der Compact startet
THEN genau EIN debug-Log mit den Anfangswerten wird geschrieben (vor jeder Kürzung)

GIVEN ein Compact-Versuch ist abgeschlossen (erfolgreich oder nicht)
WHEN das Ergebnis gebaut ist
THEN existiert genau eine Result-Zeile in Log UND im Tool-Ergebnis an den Agenten
```
