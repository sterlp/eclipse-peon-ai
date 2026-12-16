---
idPrefix: ASY
---

# Async-Tool-Vertrag — ein vergessener Job hält den Turn fest

**Technische Heimat:** core `org.sterl.llmpeon.tool` (Marker-Interface + `ToolService.executeLoop`),
je Tool die eigene Implementierung (`ShellTool`, `AgentsTool`, …).

> **Status:** ❌ specified (Paul 2026-11-26, überarbeitet 2026-12-11: kein Warte-Werkzeug für das
> Modell, Ergebnis kommt automatisch) — das SOLL steht, gebaut ist nichts.
> Verwandt: [Tool-Loop](tool-loop.md) (dieselbe Recovery-Mechanik) ·
> [Shell-Tool](shell-tool.md) (R4 Timeout = Tree-Kill + Partial Output) ·
> [Agents-Tool](agents-tool.md) · [Async Agents](async-agents.md) (🚧, kommt zuletzt).

## Ziel

Ein Tool, das **asynchron** startet, antwortet sofort — der eigentliche Job läuft weiter. Das Modell
kann dann in seiner nächsten Runde schlicht vergessen, das Ergebnis abzuholen, und eine finale
Antwort geben. Heute wäre der Job damit verwaist und seine Ausgabe verloren; der Nutzer bekäme eine
Antwort, die ohne das Ergebnis entstanden ist.

**Der Vertrag dreht das um:** solange ein async Tool arbeitet, ist der Turn nicht zu Ende. Der
Agent bekommt das Ergebnis und den Hinweis, dass seine Antwort **nicht zugestellt** wurde, und
antwortet erneut — diesmal auf Basis des Ergebnisses.

## Regeln

### R-ASY-1 — Async ist ein Marker, kein Zwang ❌

Ein Tool ist genau dann async, wenn es das Marker-Interface implementiert. Nur dann gelten die
Regeln dieses Docs; alle anderen Tools bleiben unverändert. Das Interface dient **nur dem Loop**:
er fragt darüber, ob ein Job des Tools noch arbeitet, und wartet darauf.

**Das Modell bekommt kein Warte-, Status- oder Abbruch-Werkzeug** (Paul 2026-12-11). Es startet
einen Job, arbeitet weiter, und das Ergebnis kommt von selbst (R-ASY-7); endet sein Turn vorher,
wartet der Loop (R-ASY-3). Was das Modell während des Laufs nachlesen will, liest es über den Weg,
den das Tool dafür vorsieht — beim Shell-Tool die Ausgabe-Datei ([R7](shell-tool.md)). **WEIL**
jedes Werkzeug Beschreibung und Tokens in jedem Aufruf kostet und ein Modell, das warten kann,
pollt statt zu arbeiten.

**Cancel gehört nicht in den Marker.** Ob und wie ein laufender Job endet, entscheidet das Tool und
beschreibt es in seinem eigenen Doc. Ein Marker-Interface, das Fähigkeiten erzwingt, die nicht jedes
Tool hat, erzeugt genau die werfenden Defaults, die wir gerade entfernt haben
([R-ACT-2](agent-contract.md)).

Der Marker ist **tool-weit**, nicht job-adressiert: keine Job-ID als Parameter. Die ID ist ein
Korrelationswert im Text (R-ASY-6), kein Schlüssel einer API.

### R-ASY-3 — Eine finale Antwort mit laufendem Job wird nicht zugestellt ❌

Antwortet das Modell mit Text **ohne** Tool-Calls — also final — prüft der Tool-Loop **vor** dem
Beenden zwei Dinge: arbeitet noch ein async Tool, **oder** liegt ein fertiges, noch nicht
zugestelltes Ergebnis bereit? Trifft eines davon zu:

1. Der Loop wartet auf das, was noch arbeitet.
2. Alle Ergebnisse gehen in die Memory, zusammen mit dem Hinweis: *seine Antwort wurde **nicht**
   zugestellt, weil er den Tool-Call vergessen hat; er muss sie wiederholen und am Ergebnis
   anpassen.*
3. Das Modell wird erneut gefragt. Seine nächste finale Antwort wird zugestellt, wenn dann weder
   etwas arbeitet noch ein Ergebnis offen liegt.

Arbeiten mehrere, wird **seriell** auf alle gewartet; alle Ergebnisse kommen gemeinsam.

**Gilt für jeden Agenten gleich** (Paul 2026-12-11) — Jon wie jedes Mitglied, im Plugin wie in der
Fabrik. Ein synchron delegiertes Mitglied gibt seine Antwort damit erst an den Auftraggeber zurück,
wenn alle seine Jobs fertig und ihm nachgereicht sind; seine verworfene Antwort erreicht den
Auftraggeber nie.

**Fertig ist nicht zugestellt.** Wird ein Job fertig, während das Modell antwortet, meldet
das Tool keinen laufenden Job mehr — gesehen hat das Modell sein Ergebnis trotzdem nicht. Deshalb hält auch ein
bereitliegendes Ergebnis allein die Antwort zurück. Ohne diese Regel verlöre man genau das Ergebnis,
für das der Vertrag da ist.

Das Ergebnis reist als **Nachricht** (`AI_INFO`-UserMessage), nicht als Tool-Result-Message: der
vergessene Tool-Call ist längst zurückgekehrt, es gibt keine offene Call-ID mehr, an die ein
Tool-Result gebunden werden könnte. Dieselbe Mechanik tragen bereits
[R-TL-1 und R-TL-2](tool-loop.md).

**Kein eigenes Limit.** Startet das Modell im Nachlauf erneut einen Job, wiederholt sich der Vorgang
— genauso, wie es heute beliebig viele Tool-Calls hintereinander stellen darf. Die Begrenzung
kommt aus dem Tool (R-ASY-4), nicht aus einem Zähler im Loop. Bewusst entschieden: ein Zähler würde
genau den Fall abschneiden, für den dieser Vertrag da ist.

**Der Entwurf wird nicht versteckt.** Was das Modell bereits in den Chat gestreamt hat, bleibt dort
stehen; der Nutzer sieht die verworfene Antwort und danach die angepasste. Nur die **Memory** führt
den Entwurf nicht als zugestellte Antwort. Ein Puffer im Antwort-Strom wäre teurer als der seltene
Fall und baut Komplexität in den heikelsten Pfad (Paul 2026-11-26).

#### UC-ASY-2: Der vergessene Shell-Job wird nachgereicht

```gherkin
Given das Modell hat einen async Shell-Job gestartet
  And der Job läuft noch
When das Modell mit einer finalen Antwort ohne Tool-Calls antwortet
Then wird diese Antwort nicht zugestellt
  And der Tool-Loop wartet auf den Job
  And das Ergebnis steht mit dem Hinweis auf die nicht zugestellte Antwort in der Memory
  And das Modell wird erneut gefragt
```

#### UC-ASY-3: Ohne laufenden Job ändert sich nichts

```gherkin
Given kein async Tool arbeitet
  And es liegt kein fertiges Ergebnis bereit
When das Modell mit einer finalen Antwort ohne Tool-Calls antwortet
Then endet der Turn unverändert
  And es wird keine zusätzliche Nachricht erzeugt
```

#### UC-ASY-5: Ein währenddessen fertig gewordener Job hält die Antwort ebenfalls zurück

```gherkin
Given ein async Job ist fertig geworden, während das Modell antwortete
  And das Modell hat sein Ergebnis nie gesehen
When das Modell mit einer finalen Antwort ohne Tool-Calls antwortet
Then wird diese Antwort nicht zugestellt
  And das Ergebnis steht mit dem Hinweis auf die nicht zugestellte Antwort in der Memory
  And das Modell wird erneut gefragt
```

### R-ASY-4 — Was beim Ablauf des Wartens passiert, entscheidet das Tool ❌

Das Warten des Loops hat ein Ende; was dann geschieht, ist **Sache des Tools** und steht in dessen
Doc. Zwei Festlegungen gelten schon jetzt:

* **Shell-Tool:** Ablauf des Wartens ist der **Timeout-Fall, den es heute schon gibt** — Tree-Kill
  des Prozessbaums, ehrliche Dauer, Partial Output ([R4](shell-tool.md)); den Timeout eines async
  Jobs regelt [R5](shell-tool.md). Keine neue Logik, kein zweiter Pfad. Danach arbeitet das Tool
  nicht mehr, der Loop läuft weiter.
* **Agent (async):** es wird **auf die Antwort gewartet**, so wie es der synchrone Tool-Call heute
  tut. Fachlich ändert sich nichts — nur der technische Weg dorthin ist ein anderer.

```gherkin
Given ein async Shell-Job läuft länger als das Shell-Timeout
When der Tool-Loop auf ihn wartet
Then wird der Prozessbaum beendet
  And die bis dahin erzeugte Ausgabe steht als Partial Output im Ergebnis
  And das Tool meldet danach keinen laufenden Job mehr
```

### R-ASY-5 — Compact bleibt Compact ❌

Das nachgereichte Ergebnis ist gewöhnlicher Kontext. Wird Zustand plus Tool-Result größer als das
Fenster, läuft der Compact wie immer ([compact.md](compact.md)) — keine Sonderbehandlung, keine
eigene Trimm-Regel für async Ergebnisse.

### R-ASY-6 — Ein geteilter Tool-Kontext vergibt IDs und nimmt Ergebnisse entgegen ❌

Jedes Tool bekommt denselben Kontext gereicht. Er kann genau zwei Dinge für die Tools und ein
drittes für den Loop:

| Operation | Wer ruft | Bedeutung |
|---|---|---|
| ID ziehen | Tool | Neue, im Kontext eindeutige Job-ID mit dem Präfix der Tool-Familie. |
| Ergebnis parken | Tool | Ein **fertiges** Ergebnis unter seiner ID ablegen — genau einmal. |
| Alles abholen | Loop | Alle bereitliegenden Ergebnisse in einem Zug entnehmen. |

Was der Kontext **nicht** ist: keine Jobverwaltung, kein Prozess, kein Agent, keine Future, kein
Cancel, kein Memory-Zugang. Den laufenden Job besitzt weiterhin das Tool; der Kontext besitzt nur
das fertige Ergebnis auf dem Weg zum Loop.

* **Die ID ist sichtbar und sprechend:** `shell-7`, `agent-8` — Präfix der Tool-Familie plus
  laufende Nummer aus **einer** gemeinsamen Folge. Das Modell liest sie im Ergebnis wieder und kann
  Jobs zuordnen; eine nackte Zahl verriete nicht, wem sie gehört.
* **Das Shell-Tool zieht seine ID noch nicht** — sie wird mit dieser Regel eingeführt. Ziel ist die
  Kopfzeile des Ergebnisses neben dem `cwd`; Body, Kürzung (R1) und das Stats-Suffix
  ([R-TD-2](tool-time-disclosure.md)) bleiben unverändert — die ID ist Metadatum, kein Teil des
  Zeichenbudgets und steht nie hinter dem Stats-Suffix.
* **Lebensdauer:** der Kontext gehört dem `ToolService` und überlebt den einzelnen Tool-Call. Das
  ist der Kern: `ToolLoopRequest` wird nach jedem Call auf `null` gesetzt
  (`SmartToolExecutor`), ein Job, der den Call überlebt, hätte dort nichts, woran er sein Ergebnis
  hängen könnte. Er merkt sich beim Start Kontext und ID und parkt später dorthin.
* **Reihenfolge am Ende eines Jobs:** erst den vollständigen Ergebnistext bauen, dann parken, dann
  aufhören „busy" zu sein. Sonst gäbe es ein Fenster, in dem weder der Marker noch der Parkplatz
  etwas meldet und das Ergebnis unsichtbar bliebe.
* **Ein Abholer.** Nur der äußerste Loop eines Tool-Service holt ab. Der Such-Agent fährt heute
  einen eigenen Unterloop auf demselben Service — holte der mit ab, nähme er dem Aufrufer sein
  Ergebnis weg. Sein Ergebnis geht wie bisher an seinen Tool-Call zurück.

#### UC-ASY-6: Ein Job überlebt seinen Tool-Call

```gherkin
Given ein async Job wurde gestartet und sein Tool-Call ist längst zurückgekehrt
When der Job fertig wird
Then parkt er sein Ergebnis unter seiner Job-ID
  And der Loop holt es beim nächsten Abholpunkt ab
```

### R-ASY-7 — Ein Ergebnis hat genau einen Weg zum Modell ❌

Der Parkplatz wird **automatisch** an die Tool-Results der nächsten Runde angehängt — läuft der
Turn noch, erfährt das Modell vom Ende eines Jobs mit seiner nächsten Tool-Antwort, ohne danach zu
fragen. Endet der Turn vorher, holt R-ASY-3 das Ergebnis ab. Der **Parkplatz ist der einzige
Besitzer des Ergebnistextes**: jedes Ergebnis erreicht das Modell genau einmal, nie doppelt.

Was darüber hinaus nachlesbar sein soll (die volle Ausgabe statt des gekürzten Ergebnisses), legt
das Tool selbst ab — beim Shell-Tool als Datei ([R7](shell-tool.md)). Das Nachlesen dort ist keine
zweite Zustellung, sondern eine Abfrage des Modells mit seinen Datei-Werkzeugen.

#### UC-ASY-7: Ein fertiger Job meldet sich mit der nächsten Tool-Antwort

```gherkin
Given ein async Job ist fertig geworden, während der Turn weiterläuft
When das Modell seinen nächsten Tool-Call stellt
Then steht das Ergebnis des Jobs bei dessen Tool-Antwort
  And dasselbe Ergebnis kommt im weiteren Turn kein zweites Mal
```

## Ablauf

```mermaid
sequenceDiagram
    participant M as Modell
    participant L as ToolService.executeLoop
    participant T as Async-Tool
    participant K as Tool-Kontext
    M->>L: startet async Job
    L->>T: start
    T->>K: ID ziehen
    K-->>T: shell-7
    T-->>L: "async gestartet, id=shell-7, Datei .tmp/…"
    L-->>M: Tool-Result
    M->>L: finale Antwort (ohne Tool-Calls)
    L->>T: arbeitet noch etwas?
    T-->>L: shell-7 läuft
    L->>T: warten
    Note over T: Ablauf des Wartens:<br/>Shell killt und liefert Partial,<br/>Agent wartet auf seine Antwort
    T->>K: Ergebnis parken (shell-7)
    L->>K: alles abholen
    K-->>L: [shell-7]
    L->>L: Ergebnis + "Antwort nicht zugestellt" in die Memory
    L->>M: erneut fragen
    M-->>L: angepasste finale Antwort
```

## Abgrenzung

* **Wer besitzt das Warten?** Der `ToolService` besitzt die Frage *„ist noch etwas offen?"* und die
  Entscheidung, die Antwort zurückzuhalten. Das **Tool** besitzt den Job, seinen Zustand und sein
  Ende. Der Loop kennt kein Shell-Timeout und keinen Agenten — er kennt nur den Marker.
* Persistente/Hintergrund-Shells mit Session-Zustand sind ein eigenes, geparktes Thema
  ([terminal-session-tool.md](terminal-session-tool.md)).
* Nebenläufigkeit mehrerer Agenten, Zustellung ans idle Mitglied und Cancel eines Agenten gehören zu
  [async-agents.md](async-agents.md) — bewusst **nach** diesem Vertrag.
* **Warum async Agenten später kommen (Paul 2026-11-26):** Sobald Agenten nebenläufig laufen, hat
  jeder seine **eigenen Tool-Instanzen** — das Shell-Tool des Plan-Agenten ist nicht das des
  Dev-Agenten, und jeder hat seinen eigenen Such-Agenten. Damit ist „ein Kontext je Tool-Service"
  nicht mehr dasselbe wie „ein Kontext je Agent", und die Empfängerfrage wird echt. Solange die
  Agenten synchron sind, trägt dieser Vertrag.
  **Der Such-Agent ist davon die mögliche Ausnahme:** wer ihn ruft, blockiert selbst, also kann je
  Agent höchstens eine Suche laufen — er ließe sich async machen, ohne die Empfängerfrage zu
  öffnen. Nicht entschieden, nur vorgemerkt.

## Offene Punkte

| # | Frage | Stand |
|---|---|---|
| O1 | Job-IDs für mehrere gleichzeitige Jobs desselben Tools. | 🔒 entschieden Paul 2026-11-26 — geteilter Tool-Kontext als ID-Quelle, R-ASY-6 |
| O2 | Bekommt das Shell-Tool den Async-Modus als **Flag** am bestehenden `shellRunCommand` oder als eigenes Tool? | 🔒 entschieden Paul 2026-11-27 — **Flag** am bestehenden Tool, siehe [R5](shell-tool.md) |
| O3 | Was ein ausdrückliches `awaitResult()` des Modells direkt zurückgibt. | 🔒 gegenstandslos Paul 2026-12-11 — das Modell hat kein Warte-Werkzeug mehr (R-ASY-1) |
| O5 | Ein Ergebnis, das nach dem Ende des Turns fertig wird, weckt den untätigen Agenten als Nachricht des Werkzeugs (opencode-Muster). | ❓ später — heute verhindert R-ASY-3 den Fall; braucht die Event-Architektur und einen schlankeren Agent-Vertrag (Paul 2026-12-11) |
| O4 | Fehler-/Interrupt-Rückgaben des Shell-Tools ohne Stats-Suffix. | 🔒 entschieden Paul 2026-11-26 — eigenes Cleanup **vor** diesem Vertrag, als [R-TD-6](tool-time-disclosure.md) spezifiziert |

## Was dieser Vertrag nicht löst

Ehrlich benannt, damit es niemand im Doc sucht: der Kontext ist **RAM** — kein Überleben eines
Neustarts, keine Zustellbestätigung, keine Hintergrund-Zustellung an einen gerade untätigen Agenten.
Ein Job, der einen abgebrochenen Turn überlebt, bleibt geparkt, bis wieder ein Loop läuft. Mehrere
voneinander unabhängige Empfänger auf **einem** Tool-Service gibt es nicht; wird das gebraucht
(etwa wenn der Such-Agent selbst async Jobs starten darf), braucht der Kontext eine Adressierung je
Empfänger — das ist dann eine neue Entscheidung, keine stille Erweiterung.

Der WIP im `AgentsTool` (eigener `AtomicLong`, eigene Task-Map, toter `AsyncMonitor`) wird von
R-ASY-6 **abgelöst**, nicht ergänzt: eine ID-Quelle, ein Parkplatz. Was dort bleibt, ist der aktive
Job-Handle (Future, Agent-Referenz) — den besitzt weiterhin das Tool. Das ist ein eigenes Cleanup
und kein Teil dieses Vertrags.
