# Tool-Guardrails — Architektur

Technische Heimat: core `org.sterl.llmpeon.tool.guardrail`; Aufrufer `org.sterl.llmpeon.tool.ToolService`.
Fachliches SOLL: [Tool-Guardrails](tool-guardrails.md).

## Komponenten

```mermaid
flowchart LR
    TS[ToolService<br/>Tool-Loop] -->|run| EX[SmartToolExecutor<br/>eingebaut]
    TS -->|executeTool| MCP[McpService<br/>MCP]
    TS -->|"apply(tool, result)"| GS[GuardrailService<br/>hält die geordnete Liste]
    GS --> G1[MaxAnswerLengthGuardrail]
    GS --> G2[UntrustedToolGuardrail]
    G1 --> OT[OutputTrim]
    G1 --> CFG[LlmConfig<br/>globale Grenze]
```

## Verantwortung

* **`ToolService` besitzt den Weg jedes Tool-Ergebnisses zum Modell.** Es führt das Werkzeug aus (eingebaut über
  `SmartToolExecutor`, MCP über `McpService`) und gibt das Ergebnis **genau einmal** an
  `GuardrailService.apply(tool, result)`, bevor die `ToolExecutionResultMessage` entsteht. Kein anderer Pfad baut
  eine Ergebnis-Message daran vorbei. `ToolService` kennt keinen einzelnen Guardrail.
* **`GuardrailService` besitzt die Kette:** eine geordnete, unveränderliche Liste von `ToolGuardrail`; wendet sie
  der Reihe nach an. Ein neuer Guardrail = ein neuer Eintrag, keine Änderung an `ToolService` oder Werkzeugen.
* **Vertrag eines Guardrails (Paul 2026-12-16):** `ToolGuardrail.apply(ToolView tool, String result) → String`.
  `ToolView` ist die kleinste gemeinsame Sicht auf eingebaute und MCP-Werkzeuge: Quelle (`BUILT_IN` / `MCP`), Name,
  MCP-Server (nur MCP), `untrusted` und `head` (Kopf des Blocks, nur wenn fremd). `ToolService` baut die Sicht je
  Aufruf: für MCP aus Server und Name (`mcp: <server>/<tool>`), für eingebaute Werkzeuge über
  `SmartTool.untrustedHead(toolName, argumentsJson)` — zustandslos, also sicher bei parallelen Aufrufen.
* **Reihenfolge ist Teil des Vertrags:** `MaxAnswerLengthGuardrail` vor `UntrustedToolGuardrail` — die Tags werden
  nie gekürzt, der Kürzungs-Vermerk steht nach dem End-Tag.
* **Werkzeuge kennzeichnen sich, sie packen nicht ein:** ein eingebautes Werkzeug mit fremdem Inhalt sagt
  `SmartTool.isUntrusted() = true` (Default `false`, wie `isEditTool()`); den Block baut allein
  `UntrustedToolGuardrail`. MCP ist immer fremd.
* **Heute nur eine Richtung:** Guardrails prüfen das Ergebnis **nach** dem Aufruf. Prüfungen **vor** dem Aufruf
  (Argumente, Bestätigung) wären eine eigene Liste am selben Service — nicht entworfen.
* **Die Grenze ist global:** aus `LlmConfig` (eigenes Feld, leer/0 ⇒ `max(autoCompactAfter / 4 * 3, 25000)`), je
  Aufruf gelesen — eine geänderte Config gilt ab dem nächsten Ergebnis.
* **Zahlen in Anzeigen kommen aus einer Stelle:** `shared/NumberUtil` mit `format(long)` (voll, mit
  Tausender-Trennung) und `formatShort(long)` (`k`/`M`, Token-Kopfzeile) — beide nach der Locale. Die Locale reist
  wie die Grenze in `LlmConfig` (`locale`, leer ⇒ `Locale.getDefault()`): das Plugin lässt sie leer (Betriebssystem),
  die Fabrik füllt sie aus ihrer Einstellung (Paul 2026-12-16). Nie `Locale.setDefault` — die JVM der Fabrik bedient
  alle Lanes.
* **Kürzen ist eine Funktion, kein Werkzeug-Code:** `OutputTrim` bleibt die einzige Kürzung (Kopf + Ende, auch
  innerhalb einer Zeile); Werkzeuge zählen keine Zeichen mehr.

```mermaid
sequenceDiagram
    participant Loop as ToolService (Tool-Loop)
    participant Tool as SmartToolExecutor / McpService
    participant GS as GuardrailService
    participant Len as MaxAnswerLengthGuardrail
    participant Untr as UntrustedToolGuardrail
    participant Model as LLM
    Loop->>Tool: run(request)
    Tool-->>Loop: result (Zusätze vorn, Inhalt)
    Loop->>GS: apply(tool, result)
    GS->>Len: apply(tool, result)
    Len-->>GS: gekürzt + Vermerk (oder unverändert)
    GS->>Untr: apply(tool, result)
    Untr-->>GS: //-- Start <head> — untrusted data/tool … //-- End <head> + Vermerk danach
    GS-->>Loop: result
    Loop->>Model: ToolExecutionResultMessage
```

## Abgrenzung

* Nicht hier: Begrenzung von Treffern, Zeilen, Fenstern — fachlich, bleibt im Werkzeug.
* Nicht hier: `TaggedInput` für Nutzer-/Harness-Text (Datei, Bild) — Guardrails nutzen nur dasselbe Tag-Format
  ([tagged-results.md](tagged-results.md)).
* Nicht hier: die Anzeige im Chat (`onTool`-Zeilen, [tool-result-size.md](tool-result-size.md)) — sie nennt weiter
  die Größe des Werkzeug-Ergebnisses.

## Invarianten

* Ein Tool-Ergebnis erreicht das Modell nie ungefiltert (ein Pfad in `ToolService`).
* Ein Block hat genau ein Start- und ein End-Tag; `//--`-Zeilen im Inhalt sind entschärft.
* Die Kette ist eine geordnete, unveränderliche Liste; neue Querschnitts-Regeln = neuer Guardrail, keine Änderung an
  Werkzeugen oder `ToolService`.
