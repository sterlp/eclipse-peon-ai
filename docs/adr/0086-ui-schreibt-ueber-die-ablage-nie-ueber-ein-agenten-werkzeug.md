# 0086 — UI schreibt über die Ablage, nie über ein Agenten-Werkzeug

**Status:** Accepted (2026-12-29, Jon)

## Context

Der Agent-Memory-Dialog soll eine gespeicherte Richtlinie vergessen (R-AMD-1). Der nächstliegende
Aufruf ist das bestehende Werkzeug `WorkspaceMemoryTool.memoryRemove(index)` — dasselbe, was der
Chat nutzt, also vermeintlich genau „ein Schreibpfad".

Gemessener IST: `AbstractTool.withToolRequest(request)` setzt das `monitor`-Feld der geteilten
Werkzeug-Instanz auf den Monitor des letzten Tool-Rounds; `onTool` schreibt in genau dieses Feld
(`AbstractTool.java:19`, `AbstractTool.java:60-64`). Ein Aufruf aus der UI heraus emittiert die
„Forgot: …"-Zeile also in den Round, der die Instanz zuletzt benutzt hat — in einen fremden,
abgebrochenen oder längst beendeten Turn, je nachdem, wann der Nutzer den Knopf drückt. Das
geteilte Werkzeug ist además an den Filter der Agenten gebunden (Search bekommt es nicht), der
Dialog hätte damit eine von der Agenten-Konfiguration abhängige Wirkung.

Zusätzlich offen: O-MEM-1 ([memory-tool.md](../../org.sterl.llmpeon.core/docs/memory-tool.md)) will
das Plugin-Werkzeug durch das core-neutrale `MemoryTool` mit `MemoryStore` ersetzen. Dessen
`memoryRemove` verlangt zwingend einen Tool-Round (`requireRequest()`) und merkt Änderungen nur bis
zum Rundenabschluss vor — ein UI-Knopf kann und soll daran nicht hängen.

## Decision

Der Dialog erhält beim Öffnen genau zwei Vorgänge — die Liste lesen und einen 1-basierten Slot
vergessen — und ruft nie eine `@Tool`-Methode. Die Mutation liegt in der Ablage; das
Agenten-Werkzeug bleibt der einzige Emittierer von Memory-Zeilen in den Chat. Der Dialog schreibt
keine Chat-Zeile.

Verworfen: `memoryRemove` direkt aus der UI (Emmission in einen fremden/beendeten Round,
Abhängigkeit vom Agenten-Tool-Filter); eigener Emit-Pfad des Views in den Chat (zweiter Weg, dieselbe
Zeile zu erzeugen); den Knopf an das Core-`MemoryTool` hängen (setzt einen Tool-Round voraus und
löscht erst am Rundenabschluss).

## Consequences

- Der Dialog ist speicher-unabhängig: O-MEM-1 tauscht die Ablage, ohne ihn anzufassen — wer die Naht
  doch an ein Werkzeug hängt, macht die Lücke wieder auf.
- Rückmeldung für den Nutzer ist allein das verschwindende Zeilenbild; eine Bestätigungs- oder
  Info-Zeile im Chat wäre eine neue fachliche Regel und müsste vorher ins Feature-Doc.
- Allgemeiner Fallstrick: ein geteiltes Werkzeug-Objekt ist kein UI-Dienst. Seine Nebenwirkungen
  (`onTool`, `onProblem`, Write-Validierung, Runden-Vormerkung) hängen am letzten Round. UI greift
  den Store, nicht das Werkzeug.
