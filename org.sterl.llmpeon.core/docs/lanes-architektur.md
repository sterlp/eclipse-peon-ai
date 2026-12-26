# Lanes — Architektur (Port der Lane-Nachrichten aus der Fabrik)

> **Status:** ✅ gebaut + reviewed (2026-12-24). Feature: [lanes.md](lanes.md) R-LANE-3.
> **Technische Heimat:** `org.sterl.llmpeon.core`, Paket `org.sterl.llmpeon.lane` (neu).

## Schnitt (Paul 2026-12-24: nur Vorhandenes portieren, kein neues Feature)

Aus der Fabrik wandert in den Core, was heute schon generisch ist und die Fabrik nutzt — die
**Lane-Nachrichten**. Die Fabrik ist der einzige Nutzer in diesem Zyklus ([GR-3](ground-rules.md)); das
Plugin bekommt die Werkzeuge erst mit den Tabs (Issue #190).

| Fabrik heute (`factory-backend/…/chat`) | Core neu (`lane`) | Bemerkung |
|---|---|---|
| `LaneDirectory` (Interface) + `Lane`-Record | `LaneDirectory` (public) | der Port: Liste + Zulassung; die Fabrik-Registry implementiert ihn |
| `LaneMessageDelivery` | `LaneMessages` | Instanz, kennt nur den Port |
| `LaneMessageCodec` | `LaneMessageCodec` | reine Funktionen (GR-4 erlaubt): Format bauen und lesen |
| `FactoryMessagesTool` (`factoryMessagesList/Send`) | `LanesTool` (`lanesList`/`lanesSend`) | Werkzeug-Beschreibung trägt die Regeln (kein Ack, nur Text) |

**Bleibt in der Fabrik:** `ProjectRuntimeRegistry` (implementiert `LaneDirectory`), `UserName`,
`ConversationRestore` (rufen den Core-Codec), `ProjectToolPreview`, `JonToolSet`, `LaneState`.

**Nicht portiert, mit Grund:**

* `TurnClaim` / `ProjectTurnInbox` — gemessen: das Plugin hat ein anderes Modell (Zähler + Agenten-Flag
  je View), `ProjectTurnInbox` passt nicht, `TurnClaim` würde es nur teilweise ersetzen. Ohne zweiten
  Nutzer wäre es Umzug ohne Nutzen. Die Befunde im Plugin gehen in die Issue-Antwort.
* MCP-Pool — hängt an Config-Repo und OAuth der Fabrik; Plugin-Thema → Issue-Antwort.

```mermaid
classDiagram
  direction LR
  class LaneDirectory {
    <<interface>>
    +lanes() List~Lane~
    +admit(senderId, targetName, UserInput)
  }
  class LaneMessages {
    +send(senderId, senderLane, lane, text) String
    +list() String
  }
  class LaneMessageCodec {
    <<pure functions>>
    +input(senderLane, text) UserInput
    +parsePart(text) Optional~Parsed~
  }
  class LanesTool {
    +lanesList()
    +lanesSend(lane, text)
  }
  LanesTool --> LaneMessages
  LaneMessages --> LaneDirectory
  LaneMessages ..> LaneMessageCodec
  ProjectRuntimeRegistry ..|> LaneDirectory : Fabrik
  ConversationRestore ..> LaneMessageCodec : Fabrik
```

## Wer besitzt was

* **Zustellung und Ziel** (welcher Agent empfängt, warten oder Turn auslösen, R-FM-3) besitzt der **Host**
  hinter `LaneDirectory.admit` — in der Fabrik die Registry, die an Jon zustellt. Der Core prüft nur
  Parameter und baut das Format; er kennt keine Turns anderer Lanes.
* **Format** (R-FM-4) besitzt allein `LaneMessageCodec` — Bauen und Lesen an einer Stelle.
* **Wer das Werkzeug bekommt** (nur der aktive Agent, nie das Team) entscheidet der Host beim
  Zusammenstellen der Werkzeuge; der Core liefert nur das Werkzeug.

## Invarianten

* **Alte Verläufe bleiben lesbar.** Der Codec erkennt die Rückweg-Zeile mit dem neuen Namen `lanesSend`,
  mit `factoryMessagesSend` und in der Fassung vor R-FM-4-Neufassung (heute `LEGACY_REPLY_INSTRUCTION`).
* Werkzeugnamen stehen genau einmal als Konstante (`LanesTool`); Prompts der Fabrik
  (`prompts/jon-factory-hints.md`) nennen die neuen Namen.
* Kein Spring, kein Fabrik-Typ im Paket `lane` ([GR-1](ground-rules.md)); nichts Statisches mit Zustand
  ([GR-4](ground-rules.md)).
