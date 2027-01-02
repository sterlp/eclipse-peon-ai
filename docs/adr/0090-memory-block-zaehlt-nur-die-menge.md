# ADR-0090 — Der Memory-Block zählt nur die Menge

Status: Accepted (2027-01-02, Paul + Jon) · betrifft das Plugin-Werkzeug `WorkspaceMemoryTool`
(`parts/tools/memory`) und seinen Turn-Kontext-Block · Regel:
[R1 in context-architecture.md](../../org.sterl.llmpeon.core/docs/context-architecture.md)

## Context

Das Plugin injiziert das gespeicherte Gedächtnis als kompletten Block in jeden Turn. Der dedupKey war
seit ADR-0032 ein Hash über alle Einträge, also eine Inhaltsprüfung: jede Pflege — auch das Ersetzen
eines einzelnen Satzes, der keine Nummer verschiebt — hat den ganzen Block neu in die History
gesetzt. Paul: „Index-Drift ist der Grund, Re-Injektion bei Mengenänderung muss bleiben."

Der Agent adressiert einen Eintrag ausschließlich über seine Nummer (`memoryRemove`, `memoryReplace`).
Verschoben wird eine Nummer nur durch die Menge. Ein Ersatztext am gleichen Platz lässt alle Nummern
stehen — der Block, den der Agent schon hat, ist also in der einzigen Information, die er zum
Arbeiten braucht, weiter korrekt.

## Decision

`dedupKey` = `workspace-memory#` + Anzahl der Einträge + `~` + Hash des ersten Eintrags; der Head des
gerenderten Blocks trägt dasselbe, sonst vergleichen Key und Block verschiedene Dinge.

Der erste Eintrag sitzt als Fingerabdruck im Key, weil `memoryAdd` am Cap (`MAX_ENTRIES`) den
ältesten Eintrag entfernt und einen neuen anhängt: gleiche Anzahl, trotzdem alle Nummern um eins
gerutscht. Ohne den Fingerabdruck wäre genau der Cap-Fall — die einzige Situation, in der die Menge
lügt — stumm.

## Consequences

- Bewusster Preis: ein ersetzter Text wird einem laufenden Agenten vorenthalten, bis sich eine Menge
  ändert oder die Instanz frisch startet. Das ist die einzige Klasse von veralteter Information, die
  hier zugelassen wird, und sie ist doppelt begrenzt: die Nummern bleiben richtig, und der Stand heilt
  bei der nächsten Mengenänderung von selbst.
- Bewusst verworfen: der Content-Hash — Korrektheit um den Preis, dass jede Pflege den Vollblock
  kostet. Bewusst verworfen: ein pro-Agent-Merker („nur der Ändernde bekommt es nicht") — der hängt an
  einer identischen Agent-Identität auf Injektions- und Werkzeugseite und kippt bei einer falschen
  Zuordnung in dieselbe verbotene Klasse, nur ohne dass jemand die Regel dafür geschrieben hat.
- Kein Widerspruch zu [memory-tool.md](../../org.sterl.llmpeon.core/docs/memory-tool.md) R-MEM-4: die
  Regel gehört dem Core-Gedächtnis und sendet bei jeder Abweichung neu — UC-MEM-3 beweist genau das.
  Sie gilt für das Plugin erst mit O-MEM-1 (Umstieg auf den Core-`MemoryStore`); wer sie früher
  überträgt, macht diesen ADR rückgängig und braucht eine andere Antwort auf die Blockgröße.
- Das Cap-Verhalten des Plugins (still den Ältesten entfernen) ist ungeschriebenes SOLL und weicht von
  R-MEM-1 ab (ablehnen). Wer das Cap oder diese Regel ändert, muss den Key mitnehmen: ein Cap ohne
  Nummernrutschen braucht den Fingerabdruck nicht, eines mit sehr wohl.
