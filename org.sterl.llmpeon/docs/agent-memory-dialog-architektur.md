# Agent Memory Dialog — Architektur

> **Status:** 🚧 · **Fachdoc:** [agent-memory-dialog.md](agent-memory-dialog.md) (R-AMD-1, R-AMD-2,
> R-AMD-3) · **ADR:** [0086](../../docs/adr/0086-ui-schreibt-ueber-die-ablage-nie-ueber-ein-agenten-werkzeug.md),
> [0087](../../docs/adr/0087-agent-memory-store-gehoert-zum-fenster.md) ·
> Technische Heimat: `org.sterl.llmpeon` — `parts/widget/AgentMemoryDialog.java`,
> `parts/AIChatView.java` (Öffnen), Ablage in `parts/tools/memory/WorkspaceMemoryTool.java`

## Verantwortung & Abgrenzung

- **Zweck:** dem Nutzer die gespeicherten Richtlinien zeigen und genau eine Änderung erlauben — ein
  Slot vergessen — ohne einen Chat-Turn zu öffnen.
- **In-Scope (Dialog):** Zeilenmodell (Slot · Created At · Text), Filter über alle drei Spalten,
  Sortierung, Detail-Pane am Sash, Zustand der Auswahl, Breiten-Fit, Vergessen-Knopf.
- **Out-of-Scope (Dialog):** Ablage, Format, Persistierung, Chat-Zeilen, Kontext-Injektion — das
  alles liegt bei der Ablage und beim Agenten-Werkzeug.

Der Dialog besitzt keine Kopie der Richtlinien und keine `@Tool`-Methode. Er bekommt beim Öffnen
genau zwei Vorgänge: die Liste lesen und einen 1-basierten Slot vergessen. Wer dahintersteht, ist
dem Dialog unbekannt — heute `WorkspaceMemoryTool`, nach O-MEM-1 der Core-Store
([memory-tool.md](../org.sterl.llmpeon.core/docs/memory-tool.md)). Genau darin liegt der Grund für
die two Vorgänge statt des Werkzeug-Objekts: `memoryRemove` schreibt eine Zeile in den Monitor des
Tool-Rounds, der ihn zuletzt gesetzt hat, und ein Dialog hat keinen Round — über das Werkzeug
löschte der Dialog in einen fremden oder längst beendeten Turn.

## Schnittstellen & Abhängigkeiten

| Richtung | Gegenüber | Wofür |
|---|---|---|
| genutzt von | `AIChatView.openAgentMemoryDialog()` (Laufzeit-Toolbar) | öffnet den Dialog und übergibt die Ablage des Fensters |
| nutzt | Ablage: `read()` · `forget(slot)` | Liste anzeigen, ein Slot dauerhaft entfernen |
| nicht genutzt | `WorkspaceMemoryTool`-Werkzeugmethoden, `AiMonitor`, `ChatTabs` | bewusste Grenze — der Dialog emittiert nicht in den Chat und fragt nicht, welcher Tab aktiv ist |

**Besitz der Ablage:** das Fenster. `AIChatView` erzeugt das eine `WorkspaceMemoryTool` in
`createPartControl` und reicht es an jeden Chat-Tab weiter
([chat-tabs-architektur.md](tabs/chat-tabs-architektur.md)); der Dialog bekommt dasselbe Objekt. Ein Tab
darf keine eigene Instanz bauen — die würde die vollständige Richtlinienliste zurückgeschrieben und
näme anderen Tabs etwas weg ([ADR-0087](../../docs/adr/0087-agent-memory-store-gehoert-zum-fenster.md)).

Input: die beiden Vorgänge beim Öffnen. Output: geänderte Ablage; sonst nichts (kein Chat, kein Log).

## Diagramm

```mermaid
sequenceDiagram
  actor U as Nutzer
  participant V as AIChatView
  participant D as AgentMemoryDialog
  participant S as Ablage (Store)
  U->>V: Agent-Memory-Knopf
  V->>D: open(read, forget)
  D->>S: read()
  S-->>D: Guidelines in Slot-Reihenfolge
  Note over D: Zeilenmodell, Filter und Sortierung<br/>leben nur hier
  U->>D: Forget bei Zeile "bravo" (Slot 2)
  D->>S: forget(2)
  S-->>S: entfernen und persistieren
  D->>S: read()
  S-->>D: alpha (1), charlie (2)
  Note over D: Filter und Sortierung bleiben,<br/>Auswahl folgt der Guideline
```

Dispose: das Detail-Pane hält ein transparentes Caret-Bild (R-AMD-2). Beim Dispose gibt zuerst das
Caret sein Bild ab, danach darf das Bild freigegeben werden — die Reihenfolge ist die einzige
Invariante, die der Dialog hier besitzt.

## Architektur-Check

- [x] Keine Komponenten-Zyklen — der Dialog hängt an der Übergabe, nicht an `PeonAiService`.
- [x] Eine Verantwortung: Darstellung plus genau ein Schreibvorgang über die vorgegebene Naht.
- [x] Ablage liegt in der besitzenden Komponente, der Dialog kopiert sie nicht.
- [x] Kein zweiter Schreibpfad: Vergessen läuft über die Ablage, das Chat-Werkzeug bleibt deren
  einziger Emittierer in den Chat.
- [ ] O-MEM-1 tauscht die Ablage, ohne diesen Dialog anzufassen — Messlatte für die Naht.
