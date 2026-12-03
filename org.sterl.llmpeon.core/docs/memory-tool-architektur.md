# Memory-Werkzeug — Architektur

> Technische Heimat: `org.sterl.llmpeon.memory.guideline` (neu) · Runden-Abschluss in
> `org.sterl.llmpeon.tool.ToolService` / `ToolLoopRequest` · Feature: [memory-tool.md](memory-tool.md)

## Verantwortung und Abgrenzung

| Teil | besitzt | besitzt nicht |
|---|---|---|
| `MemoryTool` (Core) | die vier `@Tool`-Methoden, 200er-Grenze, Ablehnung veralteter Ziele, Vormerken je Runde, Antworttexte | Ablage, Lock, Sicherung, wer das Werkzeug bekommt |
| `MemoryContextItem` (Core) | Darstellung `{index}. [{createdAt}] {text}`, „neu senden, wenn anders als zuletzt gesendet" | wem es angehängt wird (Harness: Turn-Supplier, Delegations-Orders) |
| `MemoryStore` (Port, Core) | Vertrag: `read()` · `apply(Änderung)` ⇒ neuer Stand + optionaler Status-Satz, frisch lesen und atomar ablegen | — |
| Store-Adapter (Harness) | Format, Ort, Lock, Sicherung (Fabrik: `factory-memory.json` + Config-Repo-Auftrag) | Werkzeuglogik |
| Runden-Abschluss (Core, `ToolService`) | einmal je Schlüssel angemeldete Abschlüsse nach allen Werkzeugen der Runde, auch bei Abbruch; Satz an das letzte Resultat des anmeldenden Werkzeugs | was ein Abschluss tut |

```mermaid
sequenceDiagram
  participant LOOP as ToolService (eine Runde)
  participant TOOL as MemoryTool
  participant STORE as MemoryStore (Harness)
  LOOP->>TOOL: memoryAdd("A")
  TOOL->>STORE: read() (nur beim ersten Aufruf der Runde)
  TOOL->>LOOP: Abschluss anmelden (Schlüssel = dieses Werkzeug)
  TOOL-->>LOOP: Resultat "vorgemerkt" (+ Stand)
  LOOP->>TOOL: memoryAdd("B")
  TOOL-->>LOOP: Resultat "vorgemerkt"
  Note over LOOP: alle Werkzeuge der Runde fertig (oder Abbruch)
  LOOP->>TOOL: Abschluss
  TOOL->>STORE: apply(alle vorgemerkten Änderungen, gesehene Revision)
  STORE-->>TOOL: neuer Stand + Status-Satz
  TOOL-->>LOOP: Satz
  LOOP->>LOOP: Satz an das letzte memory*-Resultat der Runde hängen
```

## Invarianten

* **Ein Stand, eine Quelle:** das Werkzeug hält keinen eigenen Dauerstand; zwischen Runden gilt nur
  der Store. Vorgemerktes lebt am Request der Runde (eigene Liste je Unter-Request, wie
  `afterResults` — ein `toBuilder()` erbt sie nicht).
* **Revision aus dem Inhalt:** Hash über die Einträge; das Ablageformat bleibt `text` + `createdAt`
  (`shared/WorkspaceGuideline`, plugin-kompatibel).
* **Eine Kernlogik:** der Adapter wendet die Änderung mit `MemoryChange.applyTo(frischer Stand)`
  innerhalb seines Locks an und legt nur dieses Ergebnis ab — Grenze, Zielprüfung und Ablehnungen
  baut er nie nach. Ein Store gilt für alle Agenten; Werkzeug und Kontext-Eintrag gibt es je Agent.
* **Additiv:** bestehende Werkzeuge und Harnesses ändern nichts; ohne angemeldeten Abschluss läuft
  die Runde wie heute.
