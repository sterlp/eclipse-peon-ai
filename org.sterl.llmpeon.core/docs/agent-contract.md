---
idPrefix: ACT
---

# Agent-Vertrag (`AiAgent`)

> **Status:** R-ACT-1 ❌ specified · R-ACT-2 ✅ done (2026-11-26) · R-ACT-3/4 🚧 in design (Paul 2026-11-26) ·
> Technische Heimat: `llmpeon-core`, `org.sterl.llmpeon.agent.AiAgent` ·
> Nutzer des Vertrags: [agents-tool.md](agents-tool.md) · Agent-Datei:
> [builtin-agent-prompt-tracked.md](builtin-agent-prompt-tracked.md)

## Ziel

`AiAgent` beschreibt einen **Gesprächspartner**, den ein anderer Agent oder die Oberfläche anrufen
kann. Das Interface ist der Vertrag, den jeder Agent einhält — nicht die Sammelstelle für alles, was
die heutige Implementierung zufällig kann.

**IST (gemessen 2026-11-26):** 45 Methoden, davon rund 30 `default`. Die zwei **werfenden** Defaults
(`call(UserInput, …)`, `queueMessage(UserInput)`) sind mit R-ACT-2 gefallen. Rund sechzehn weitere
sind **stille** Defaults (leerer Rumpf, `List.of()`, `false`, `null`) — ein neuer Implementierer
verliert damit unbemerkt Queue-Einträge, Turn-Kontext oder seine Schreibgrenze. Das ist der
verbleibende Defekt und Gegenstand von R-ACT-3.

## Business Rules

### R-ACT-1 — Jeder Agent hat Namen und Beschreibung ❌

Ein Agent trägt **immer** einen nicht leeren Namen und eine nicht leere Beschreibung. Der Name ist
über die Lebensdauer der Instanz stabil und innerhalb einer Agenten-Liste eindeutig. Die Beschreibung
sagt, **wofür** man den Agenten ruft; sie ist nicht sein System-Prompt und wird nie aus ihm
abgeleitet. Fehlt sie, wird der Agent abgelehnt — es wird keine erfunden
([agents-tool.md](agents-tool.md) R-AT-7).

#### UC-ACT-1: Zwei Agenten mit gleichem Namen sind ein Fehler

```gherkin
Given eine Agenten-Liste enthält den Agenten "Dev"
When ein zweiter Agent mit dem Namen "Dev" registriert wird
Then wird die Registrierung mit einer Meldung abgelehnt, die den Namen nennt
```

### R-ACT-2 — Kein werfender Default im Vertrag ✅

Eine Methode des Vertrags wirft nie `UnsupportedOperationException`, nur weil ein Implementierer sie
nicht kennt. Entweder sie gehört zum Vertrag — dann ist sie Pflicht — oder sie gehört nicht hinein.
Konkret: `call(UserInput, AiMonitor)` und `queueMessage(UserInput)` sind **Pflichtmethoden**. Die
Text-Varianten `call(String, …)` und `queueMessage(String)` bleiben als bequemer Einstieg bestehen
und delegieren verlustfrei über `UserInput.of(…)`; sie sind nie der einzige Weg, und Anhänge gehen
auf keinem Pfad still verloren.

**WEIL:** Ein werfender Default ist eine Lüge im Typsystem — er verschiebt einen Compile-Fehler in
die Laufzeit und macht aus „der Agent kann kein typisiertes Input" ein Produktionsproblem. Genau
dieser Defekt war Pauls Anlass (2026-11-23: „zwei `call`-Einstiege, man weiß nicht welchen man
nehmen soll").

#### UC-ACT-2: Typisierter Aufruf ist für jeden Agenten verfügbar ✅

```gherkin
Given ein beliebiger Agent des Vertrags
When er mit Text und Anhängen als einem Eingabe-Objekt aufgerufen wird
Then verarbeitet er den Aufruf
  And wirft keine Meldung über nicht unterstützte Eingaben
```

#### UC-ACT-3: Der Text-Einstieg verliert nichts ✅

```gherkin
Given ein Agent wird über den Text-Einstieg aufgerufen
When der Aufruf verarbeitet wird
Then entspricht das Ergebnis dem typisierten Aufruf mit demselben Text ohne Anhänge
```

### R-ACT-3 — Kein stiller Default für etwas, das Daten verliert 🚧

Ein Default im Vertrag ist nur erlaubt, wo sein Wert für **jeden** Implementierer fachlich richtig
ist. Alles, dessen Default Daten still verschluckt, gehört nicht als Default in den Vertrag.
Betroffen sind nach der Messung von 2026-11-26 insbesondere: Turn-/Static-Kontext, die gesamte
Warteschlangen-Familie (einreihen, dringend einreihen, entnehmen, bestätigen, Anzahl, leeren) sowie
die Schreibgrenze (`getWriteValidator` mit Default „darf überallhin schreiben").

Offen ist die Form — eigene Interfaces je Fähigkeit, oder nur auf der Basisklasse. Vor dem Bau zu
entscheiden, siehe Offene Punkte.

### R-ACT-4 — Vertrag ersetzen heißt ersetzen 🚧

Wird der Vertrag geschnitten, entsteht nie eine Brücke aus werfenden oder stillen Defaults: Der neue
Pfad wird samt **allen** Aufrufern in einem Zug umgestellt, jedes Inkrement baut grün. Das ist ein
bewusster Bruch für externe Implementierer und darf nicht als verträgliches Wartungs-Release
erscheinen.

## Gemessener Bestand (2026-11-26, Dev)

Belege für die Entscheidungen oben — keine Regel, sondern der Befund, auf dem sie fußen:

* Genau **eine** Klasse implementiert `AiAgent` direkt: `AbstractAgent`. Alle Produktionsagenten
  (Dev, Plan, Po, Review, Custom) erben von ihr; `AiScaffoldAgent` überschreibt den typisierten
  Aufruf bereits selbst.
* **Sechs anonyme Implementierungen** leben ausschließlich in Tests
  (`CompactSessionToolTest` ×4, `CompactRosterStatusTest`, `HeaderRosterStructureTest`) — keine
  davon implementiert heute die zwei werfenden Defaults, alle verlassen sich auf sie.
* Eine `getDescription()` existiert heute **nirgends** — weder im Interface, noch an `AbstractAgent`,
  noch an `CustomAgent`. R-ACT-1 ist also durchgehend neu zu bauen, auch für Custom Agents aus der
  `AGENT.md`.

## Offene Punkte

| Punkt | Status |
|---|---|
| Form des Schnitts: eigene Interfaces je Fähigkeit (Queue, Sitzung, Werkzeug-Einsicht, Modell-Bindung) gegen „bleibt auf der Basisklasse". Empfehlung: Fähigkeiten explizit beim Verdrahten übergeben, keine Suche per `instanceof` | ❓ |
| Beschreibung für Custom Agents: Pflichtfeld im Kopf der `AGENT.md`. Bestandsdateien ohne Feld werden abgelehnt — das ist ein bewusster Bruch | ❓ |
| `isTool()` hat heute **keinen** Aufrufer (gemessen) — vor der Nutzung in R-AT-4 bewusst aktivieren statt stillschweigend voraussetzen | ❓ |
| `takeAllMessages()` hat heute keinen Aufrufer und wirft in einer Spielart undokumentiert; entfernen oder dokumentieren | ❓ |
