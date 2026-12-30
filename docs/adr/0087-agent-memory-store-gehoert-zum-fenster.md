# ADR-0087 — Der Agent-Memory-Store gehört zum Fenster, nicht zum Chat-Tab

Status: Accepted (2026-12-29, Jon) · Fachdoc:
[agent-memory-dialog.md](../../org.sterl.llmpeon/docs/agent-memory-dialog.md) R-AMD-3 · verwandt:
[ADR-0086](0086-ui-schreibt-ueber-die-ablage-nie-ueber-ein-agenten-werkzeug.md),
[ADR-0032](0032-workspace-memory-snapshot-dedup-ueber-content-hash.md)

## Context

PR #195 hat mehrere Chat-Tabs gebracht, und jeder Tab baut seinen eigenen `PeonAiService`.
`SharedToolsComponent` erzeugt darin `new WorkspaceMemoryTool()` — das lädt die gespeicherten
Richtlinien einmal im Konstruktor in eine RAM-Liste und schreibt beim Speichern die **ganze** Liste
unter einen Preference-Key. N Tabs sind also N Kopien desselb Werts.

Folge (Review 29.12., vor dieser Regel): Vergessen in Tab A ließ Tab B die alte Liste zeigen, und der
nächste `memoryAdd` in Tab B schrieb seine veraltete Kopie zurück — das Vergessene war wieder da.
Dasselbe gilt für den Memory-Block, den die Agenten injiziert bekommen.

Jon hatte am selben Morgen die Gegenrichtung empfohlen: der Knopf löse den Store über die
Tab-Registry (`ChatTabs.activeService()`) auf. Die Empfehlung war auf die Frage „welcher Tab?"
gemacht und hat übersehen, dass die Antwort auf die Frage „wem gehört der Store?" nicht „dem Tab"
lauten darf.

## Decision

Das Fenster besitzt genau ein `WorkspaceMemoryTool`. Der View-Host erzeugt es und gibt es an jede
`PeonAiService` seiner Tabs weiter (seam wie `sharedUserContext`, null = eigene Instanz =
Einzel-View-Verhalten). Der Dialog liest und schreibt ausschließlich dieses eine Objekt.

Verworfen:

- Store pro Tab + Route über die Registry — der gebaute Zustand, mit Datenverlust.
- Statischer Handle auf „die eine" Instanz — verstößt gegen GR-4 und wäre bei zwei Fenstern
  derselbe Fehler in einer anderen Form.
- Read-through bei jedem Zugriff (jede Anfrage liest die Preferences neu) — kleiner Eingriff, aber
  zwei Kopien lesen und schreiben weiter ungeordnet; der Besitzer bleibt unklar.

## Consequences

- Richtlinien sind Fenster-wissens, nicht Gesprächs-wissens: was ein Tab vergisst, ist für alle weg;
  was einer speichert, steht allen ab deren nächstem Turn zur Verfügung.
- Zwei Eclipse-**Fenster** bleiben zwei RAM-Kopien auf demselben Preference-Wert: letzter Schreibender
  gewinnt. Das ist der Zustand vor den Tabs und wird hier nicht verbessert; ein Fenster ist die
  gestützte Form. Eine echte Reparatur läge in der Ablage selbst (O-MEM-1, Core `MemoryStore`) und
  müsste Lese-Schreib-Zugriff pro Vorgang haben.
- Die Naht des Dialogs (`read` + `forget(slot)`, ADR-0086) bleibt unverändert — der Store wechselt
  nur seinen Besitzer.
- Fallstrick für jede spätere Teilung von Werkzeugen über Tabs hinweg: ein Werkzeug-Objekt ist kein
  zustandsloser Dienst. `WorkspaceMemoryTool` hält Zustand (Liste) und schreibt ihn vollständig zurück.
  Werkzeug-Klassen mit Eigenzustand gehören dem Fenster, nicht dem Tab — oder sie müssen
  zustandslos gemacht werden.
