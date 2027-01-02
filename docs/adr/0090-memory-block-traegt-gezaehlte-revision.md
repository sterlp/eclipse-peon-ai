# ADR-0090 — Der Memory-Block trägt eine gezählte Revision

Status: Accepted (2027-01-02, Paul + Jon) · betrifft das Plugin-Werkzeug `WorkspaceMemoryTool`
(`parts/tools/memory`) und seinen Turn-Kontext-Block · Regel:
[R1 in context-architecture.md](../../org.sterl.llmpeon.core/docs/context-architecture.md)

## Context

Das Plugin injiziert das gespeicherte Gedächtnis als kompletten Block in jeden Turn. Der dedupKey war
seit ADR-0032 ein Hash über alle Einträge, also eine Inhaltsprüfung: jede Pflege — auch das Ersetzen
eines einzelnen Satzes, der keine Nummer verschiebt — hat den ganzen Block neu in die History
gesetzt. Paul: „Index-Drift ist der Grund, Re-Injektion bei Mengenänderung muss bleiben."

Der Agent adressiert einen Eintrag ausschließlich über seine Nummer (`memoryRemove`, `memoryReplace`).
Ein Ersatztext am gleichen Platz lässt alle Nummern stehen — der Block, den der Agent schon hat, ist in
der einzigen Information, die er zum Arbeiten braucht, weiter korrekt.

## Decision

Der Key ist eine mitgeführte Zahl: `workspace-memory#` + Revision. Die Revision liegt in derselben
Ablage wie die Einträge und steigt bei `memoryAdd`, `memoryRemove` und `memoryReset`, bei
`memoryReplace` nicht. Der Head des Blocks trägt dieselbe Zeichenkette wie der Key.

## Consequences

- Bewusst verworfen, obwohl es einen Takt günstiger war: die Anzahl der Einträge als Key,
  zusätzlich der Hash des ersten Eintrags. `memoryRemove(2)` und danach ein `memoryAdd` ergeben wieder
  dieselbe Anzahl und denselben ersten Eintrag — der Key fällt auf den alten Block in der History
  zurück (`ThreadSafeMemory.containsUserMessage` sucht als Teilzeichenkette), die Injektion wird
  übersprungen und der Agent arbeitet mit einer verrutschten Nummer weiter. Ein Key, der die
  Nummernsicherheit nur im einfachen Fall hält, ist wertlos: er ist genau dann stumm, wenn er
  gebraucht wird.
- Bewusst verworfen: der Content-Hash — Korrektheit um den Preis, dass jede Pflege den Vollblock
  kostet. Bewusst verworfen: ein pro-Agent-Merker („nur der Ändernde bekommt es nicht") — der hängt an
  einer identischen Agent-Identität auf Injektions- und Werkzeugseite und kippt bei einer falschen
  Zuordnung in dieselbe verbotene Klasse, nur ohne dass jemand die Regel dafür geschrieben hat.
- Die Richtung, in der die Revision sich verschreiben kann, ist die billige: ein zu hoher Stand kostet
  einen zusätzlich gesendeten Block, ein zu niedriger würde einen vorenthalten. Zählen statt Ableiten
  hält sich an diese Richtung, Ableiten kann in die teure kippen.
- Bewusster Preis: ein ersetzter Text wird einem laufenden Agenten vorenthalten, bis sich strukturell
  etwas ändert oder die Instanz frisch startet. Das ist die einzige Klasse veralteter Information, die
  hier zugelassen wird, und sie ist begrenzt: die Nummern bleiben richtig, und der Stand heilt bei der
  nächsten strukturellen Änderung von selbst.
- Key und Head entstehen aus zwei Lektüren desselben Zustands (erst der Dedup-Check, dann das Rendern).
  Rutscht dazwischen eine Strukturänderung hinein, hinkt der Block eine Turn-Runde nach und wird im
  nächsten Turn vollständig nachgeliefert — die Zählung fällt nie zurück, die Richtung ist also immer
  die billige.
- Kein Widerspruch zu [memory-tool.md](../../org.sterl.llmpeon.core/docs/memory-tool.md) R-MEM-4: die
  Regel gehört dem Core-Gedächtnis und sendet bei jeder Abweichung neu — UC-MEM-3 beweist genau das.
  Sie gilt für das Plugin erst mit O-MEM-1 (Umstieg auf den Core-`MemoryStore`); wer sie früher
  überträgt, macht diesen ADR rückgängig und braucht eine andere Antwort auf die Blockgröße.
- Das Cap-Verhalten des Plugins (still den Ältesten entfernen) ist ungeschriebenes SOLL und weicht von
  R-MEM-1 ab (ablehnen). Mit einer gezählten Revision ist es dem Key gleichgültig — wer das Cap ändert,
  muss nichts am Key mitnehmen.
