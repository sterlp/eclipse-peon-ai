---
idPrefix: LANE
---
# Lanes — mehrere Gespräche nebeneinander, die sich Nachrichten schreiben

> **Status:** ◐ — Lane-Nachrichten im Core ✅ (2026-12-24, Fabrik nutzt sie), Rest ❌ specified (Paul 2026-12-24). Anlass: Issue #190 (mehrere Chats in einem Eclipse-Fenster,
> [Antwort-Entwurf](../../issues/issue-190-multi-chat-tabs.md)). Vorlage ist die AI Factory, die Lanes
> heute selbst baut (AI Factory „Factory Messages", eigenes Repo `aifactory-parent`).
> **Technische Heimat:** `org.sterl.llmpeon.core`, Paket `lane` (neu) — [Architektur](lanes-architektur.md).
> **Gebaut wird nur, was ein Produkt heute braucht** (Paul 2026-12-24): zuerst R-LANE-3 (Port der
> Fabrik-Nachrichten). R-LANE-1/2/4/5 bleiben Zielbild für die Plugin-Tabs (Issue #190) und werden erst
> gebaut, wenn ein Produkt sie braucht oder sie das Plugin heute schon aufräumen.
> **Seit 2026-12-29** baut das Plugin mehrere Chat-Tabs mit eigener Nummerierung, eigener Label-Datei
> und eigener Wiederherstellung — plugin-seitig, ohne Core-`LaneRegistry`
> ([chat-tabs.md](../../org.sterl.llmpeon/docs/tabs/chat-tabs.md)). Ob damit „ein Produkt braucht sie"
> erfüllt ist und R-LANE-2/4/5 hier auf ❌ bleiben oder auf ✅ ziehen, ist eine offene Entscheidung
> (Paul) — die Regeln unten sind davon nicht geändert.

## Ziel

Ein Produkt kann mehrere Gespräche gleichzeitig führen — im Plugin je Chat-Tab, in der Fabrik je
Projekt —, ohne die Gesprächslogik selbst zu bauen. Die Gespräche erreichen einander nur über
Nachrichten, nie über fremde Dateien oder fremden Verlauf.

**WEIL:** Heute baut jedes Produkt das Bündel aus Agenten, Kontext, Verlauf, Queue und „ein Turn zur
Zeit" selbst (Plugin `PeonAiService`, Fabrik `ProjectRuntime`). Ein zweiter Chat im Plugin müsste die
Fabrik-Lösung ein zweites Mal erfinden; die Nachrichten zwischen Lanes gäbe es dort gar nicht.

## Abgrenzung

* Der Core besitzt das Verhalten; ein Produkt steckt sich nur über kleine Interfaces an (Open/Closed:
  ein neuer Host ist eine neue Implementierung, nie ein neues `if` im Core) — [GR-1/GR-3](ground-rules.md).
* Darstellung und Zustellung an Menschen (SWT-Tab, SSE, Kachel) bleiben im Produkt ([GR-2](ground-rules.md)).
* Nichts davon ist statisch ([GR-4](ground-rules.md)).
* Mehrere Lanes dürfen dasselbe Projekt bearbeiten; der Core sperrt nicht. **WEIL** (Paul 2026-12-24) eine
  Sperre ungefährliche Lese- und Plan-Arbeit verhindern würde. Ein Hinweis „#2 arbeitet auch an <Projekt>"
  ist ein eigenes, späteres Feature — nicht Teil dieser Lanes.

```mermaid
flowchart LR
  subgraph core[llmpeon-core]
    LaneRegistry --> Lane
    Lane --> Agents[Agenten des Gesprächs]
    Lane --> TurnClaim[ein Turn oder eine Aktion]
    Lane --> Queue[Eingabe-Queue]
    Lane -.-> HistoryStore
    Lane -.-> ToolSource
    LanesTool[lanesList / lanesSend] --> LaneRegistry
    McpPool -. implementiert .-> ToolSource
  end
  Tab[Plugin: Chat-Tab] --> Lane
  Proj[Fabrik: Projekt] --> Lane
```

## Regeln

### R-LANE-1 — Eine Lane bündelt ein Gespräch ❌

Eine **Lane** besitzt genau ein Gespräch: seine Agenten, seinen Kontext, seine Eingabe-Queue und die
Sperre „ein Turn **oder** eine Aktion (Clear/Compact), nie beides". Wo der Verlauf liegt
(`HistoryStore`) und welche Werkzeuge sie sieht (`ToolSource`), reicht das Produkt als Interface hinein.
Plugin-Tab und Fabrik-Projekt sind dünne Hosts um eine Lane.

Die Lane meldet ihrem Host zwei Zeitpunkte ihres Lebens: **beim Start** und **nach jedem Turn**. Dort
hängt ein Produkt eigenen Zustand ein (Fabrik: Branch, Tokens, unterbrochener Turn — `LaneState`); der
Core kennt diesen Zustand nicht. **WEIL** (Paul 2026-12-24) Branch-Verwaltung und das Fortsetzen nach
einem Neustart heute nur die Fabrik braucht ([GR-3](ground-rules.md)); das Plugin stellt nur den Verlauf
her (R-LANE-5).

### R-LANE-2 — Eine Registry kennt alle Lanes und die aktive ❌

Eine `LaneRegistry`-**Instanz** kennt alle Lanes eines Produkts und welche gerade aktiv ist (im Plugin:
der sichtbare Tab). Sie ersetzt jeden statischen Zugriff auf „die aktuelle" Instanz.

### R-LANE-3 — Lanes schreiben sich Nachrichten über `lanesList`/`lanesSend` ✅ (2026-12-24)

Das Nachrichten-Werkzeug der Fabrik (`list` + `send`) wandert in den Core und gilt für jedes Produkt.
Die Regeln R-FM-1…6 der Fabrik (eigenes Repo `aifactory-parent`) gelten unverändert: nur Nachrichten,
nie Dateien; läuft ein Turn, wartet die Nachricht, sonst löst sie einen aus; Absender-Lane und Rückweg
stehen in der Nachricht; der Absender bekommt nur `ok`; unbekannte und eigene Lane werden abgelehnt.

Die Werkzeuge heißen im Core `lanesList` und `lanesSend` (Familie + Aktion, ADR-0054) und lösen die
Fabrik-Namen `factoryMessagesList`/`factoryMessagesSend` ab; jeder Prompt und jede Werkzeug-Beschreibung,
die die alten Namen nennt, wird im selben Zug angepasst. Alte Verlaufseinträge bleiben lesbar.
**WEIL** (Paul 2026-12-24) „factory" im Plugin falsch ist und ein Name in beiden Produkten keine zwei
Wahrheiten erzeugt.

#### UC-LANE-6: Ein alter Verlauf mit den Fabrik-Namen bleibt lesbar

```gherkin
Given im Verlauf der Lane "alpha" steht eine Nachricht von "beta" mit dem Rückweg über "factoryMessagesSend"
  And eine neuere Nachricht von "beta" mit dem Rückweg über "lanesSend"
When der Verlauf wiederhergestellt wird
Then stehen beide Nachrichten als Zeile mit "beta" als Absender
```

### R-LANE-6 — Empfangen tut der aktive Agent; nur er hat das Werkzeug ❌

Neu ist der Empfänger: die Nachricht erreicht den **aktiven Agenten** der Ziel-Lane. In der Fabrik ist das
immer Jon; im Plugin der Agent, den der Nutzer im Tab gewählt hat. **WEIL** (Paul 2026-12-24) im Plugin
nicht jeder Tab einen Jon fährt — die Nachricht soll dort ankommen, womit der Nutzer gerade arbeitet.

Das Werkzeug hat genau der **aktive Agent** jeder Lane (in der Fabrik also Jon); Team-Mitglieder (Plan,
Dev, Review, Search) bekommen es nie, auch nicht in der Werkzeug-Vorschau. **WEIL** (Paul 2026-12-24) eine
Nachricht eines Mitglieds an seinem Jon vorbeiliefe.

#### UC-LANE-1: Die Nachricht erreicht den aktiven Agenten der Ziel-Lane

```gherkin
Given im Plugin sind die Lanes 1 und 2 offen
  And in der Lane 2 ist der Agent "Dev" aktiv
  And in der Lane 2 läuft kein Turn
When Jon der Lane 1 eine Nachricht an "2" sendet
Then startet in der Lane 2 ein Turn des Agenten "Dev" mit dieser Nachricht als Eingabe
  And Jon der Lane 1 bekommt "ok"
```

#### UC-LANE-2: Nur der aktive Agent hat das Nachrichten-Werkzeug

```gherkin
Given in der Plugin-Lane 1 ist der Agent "Dev" aktiv
When die Werkzeuge der Agenten der Lane 1 aufgelistet werden
Then hat "Dev" die Werkzeuge "lanesList" und "lanesSend"
  And kein Team-Mitglied hat sie
```

```gherkin
Given in der Plugin-Lane 1 ist Jon aktiv
When Jon seinem Team einen Auftrag gibt
Then haben Plan, Dev, Review und Search die Werkzeuge "lanesList" und "lanesSend" nicht
```

### R-LANE-4 — MCP-Verbindungen teilen sich alle Lanes ❌

Ein Produkt hält **einen** Satz MCP-Verbindungen; jede Lane sieht dessen live Werkzeuge über
`ToolSource`. Woher die Serverliste kommt, ist ein eigener Port (Plugin: Preferences, Fabrik: JSON im
Config-Repo). **WEIL** nicht die Agenten den Speicher füllen, sondern die Werkzeug-Prozesse — je Tab
eigene MCP- und Codegraph-Prozesse vervielfachen ihn.

### R-LANE-5 — Eine Plugin-Lane heißt nach ihrer Nummer; Schließen löscht, Neustart stellt her ❌

Jede Plugin-Lane bekommt beim Öffnen die **kleinste freie Nummer** (1, 2, 3 …). Die Nummer ist ihre
Adresse für Nachrichten (R-LANE-3) und der Schlüssel ihres Verlaufs `state/lanes/<nummer>`. Der Tab zeigt
`#<nummer>`; Umbenennen ändert nur die Anzeige, nie die Adresse. Lane 1 übernimmt das bisherige
Verlaufsverzeichnis, damit bestehende Verläufe das Update überleben.

* **Schließen** löscht `state/lanes/<nummer>` samt wartender Nachrichten; wer danach an die Nummer
  sendet, bekommt „unbekannte Lane" (R-FM-6), bis die Nummer neu vergeben ist — dann beginnt sie leer.
* **Neustart:** jede Lane mit vorhandenem `state/lanes/<nummer>` wird mit ihrem Verlauf wieder geöffnet.

**WEIL** (Paul 2026-12-24): eine feste Nummer ist eindeutig und überlebt das Umbenennen; der Verlauf hängt
an ihr, also ist das Wiederherstellen fast geschenkt. Das `#` gehört nur zur Anzeige — Lane-Namen erlauben
nur `[A-Za-z0-9._-]` (Fabrik-Format).

#### UC-LANE-3: Ein neuer Tab bekommt die kleinste freie Nummer

```gherkin
Given im Plugin sind die Lanes 1 und 3 offen
When der Nutzer einen neuen Tab öffnet
Then bekommt er die Nummer 2
  And der Tab zeigt "#2"
```

#### UC-LANE-4: Umbenennen ändert nur die Anzeige

```gherkin
Given die Lane 2 ist offen
When der Nutzer ihren Tab in "core-refactor" umbenennt
  And Jon der Lane 1 eine Nachricht an "2" sendet
Then erreicht die Nachricht die Lane 2
```

#### UC-LANE-5: Schließen löscht die Lane, Neustart stellt die offenen her

```gherkin
Given die Lanes 1 und 2 haben je einen Verlauf
When der Nutzer den Tab der Lane 2 schließt
  And Eclipse neu startet
Then ist die Lane 1 mit ihrem Verlauf wieder offen
  And "state/lanes/2" existiert nicht mehr
  And eine Nachricht an "2" wird als unbekannte Lane abgelehnt
```
