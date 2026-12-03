---
idPrefix: MEM
---

# Memory-Werkzeug (harness-neutral)

> **Status:** ✅ done (Jon 2026-12-02, autonom aus dem Fabrik-Auftrag R-FC-9, gebaut + reviewed; Bestätigung durch Paul offen, O-MEM-2) ·
> Technische Heimat: `llmpeon-core`, neue Komponente `org.sterl.llmpeon.memory.guideline` plus der
> Runden-Abschluss in `org.sterl.llmpeon.tool.ToolService` · Erster Nutzer: AI Factory
> (`aifactory/docs/factory-context.md` R-FC-9) · Später: Plugin ersetzt damit `WorkspaceMemoryTool`
> (eigener Zyklus, Kontext: [context-architecture.md](context-architecture.md), ADR-0032)

## Ziel

Ein Gedächtnis aus kurzen Sätzen, das ein Harness über **mehrere Agenten und Spuren** teilt: der
Core besitzt Werkzeug, Grenzen und Darstellung, der Harness nur Ablage und Sicherung. So bekommen
Plugin (Eclipse-Prefs) und Fabrik (eine Datei im Config-Repo) dasselbe Verhalten, ohne es zweimal
zu bauen ([ground-rules.md](ground-rules.md) GR-3: generisch, zwei Nutzer).

## Regeln

### R-MEM-1 — Vier Werkzeuge, höchstens 200 Einträge, nichts geht still verloren ✅

`memoryAdd(text)`, `memoryReplace(index, text)`, `memoryRemove(index)`, `memoryReset()`. Ein Eintrag
ist ein getrimmter, nicht leerer Satz mit dem Tagesdatum (`createdAt`, ISO-Datum der Uhr des
Werkzeugs). Ist das Gedächtnis mit 200 Einträgen voll, wird `memoryAdd` abgelehnt — die Antwort
sagt, dass ein bestehender Eintrag zusammengeführt oder ersetzt werden soll; kein Eintrag wird
still entfernt. Index ist 1-basiert wie in der Darstellung (R-MEM-4); ein Index außerhalb ist ein
Fehler mit Antwort, keine stille Nicht-Aktion.

#### UC-MEM-1: aFullMemoryRejectsAddInsteadOfDroppingTheOldest

```gherkin
Given das Gedächtnis enthält 200 Einträge
When der Agent "memoryAdd" mit "neue Regel" aufruft
Then enthält das Gedächtnis weiter genau dieselben 200 Einträge
  And die Antwort verlangt, einen Eintrag zusammenzuführen oder zu ersetzen
```

### R-MEM-2 — Der Harness besitzt die Ablage über einen Port ✅

Das Werkzeug liest und ändert nur über den Port `MemoryStore`: **lesen** (aktueller Stand) und
**eine Änderung anwenden** (der Port liest frisch, wendet die Änderung an und legt das Ergebnis
atomar ab — nie „lesen, später überschreiben"). Der Port darf zum Ergebnis einen Satz liefern
(z. B. den Sicherungsstatus), den das Werkzeug an seine Antwort hängt. Format, Ort, Lock und
Sicherung entscheidet der Harness; der Core kennt weder Datei noch git noch Eclipse.

### R-MEM-3 — Ein veraltetes Ziel wird abgelehnt ✅

`memoryReplace`, `memoryRemove` und `memoryReset` beziehen sich auf den Stand, den der Agent zuletzt
gezeigt bekam. Hat ihn seitdem ein anderer geändert, ändert der Aufruf **nichts**; die Antwort sagt
das und zeigt den aktuellen Stand mit Nummern. `memoryAdd` gilt immer. Erkannt wird die Änderung am
Inhalt, nicht an einer Uhrzeit.

#### UC-MEM-2: aStaleIndexNeverHitsTheWrongEntry

```gherkin
Given das Gedächtnis enthält "A", "B", "C" und der Agent hat diesen Stand gesehen
  And ein anderer Agent entfernt danach "A"
When der Agent "memoryRemove" mit Index 2 aufruft
Then enthält das Gedächtnis weiter "B" und "C"
  And die Antwort zeigt den aktuellen Stand "1. B" und "2. C"
```

### R-MEM-4 — Jeder Agent sieht den aktuellen Stand in seinem Turn-Kontext ✅

Das Gedächtnis ist ein Turn-Kontext-Eintrag, je Zeile `{index}. [{createdAt}] {text}`, leer als
eigener Hinweis „keine Einträge". Er wird zu Beginn eines Turns gesendet, sobald der Stand von dem
**zuletzt gesendeten** abweicht — auch zurück zu einem früheren Stand oder auf leer. Unverändert
wird er nicht erneut gesendet. Welcher Agent ihn bekommt und wer das Werkzeug hat, entscheidet der
Harness.

#### UC-MEM-3: aChangeBackIsSentAgain

```gherkin
Given ein Agent hat in einem Turn das Gedächtnis "A" gesehen
  And im folgenden Turn hat er das Gedächtnis "B" gesehen
  And danach wurde es wieder zu "A" geändert
When der Agent seinen nächsten Turn beginnt
Then enthält sein Turn-Kontext das Gedächtnis "A"
```

### R-MEM-5 — Eine Ablage je Werkzeug-Runde ✅

Das Werkzeug merkt Änderungen einer Werkzeug-Runde vor und legt sie am **Ende der Runde** in
**einer** Änderung am Port ab (R-MEM-2). Dafür hat die Werkzeug-Runde des Core einen Abschluss, den
ein Werkzeug einmal je Schlüssel anmeldet; er läuft nach allen Werkzeugen der Runde — auch wenn die
Runde abgebrochen wird — und sein Satz hängt am **letzten** Resultat dieses Werkzeugs in der Runde,
nie als eigene Nachricht. Eine Unter-Runde (Delegation, Search) hat ihre eigenen Abschlüsse.
Wer nichts anmeldet, merkt nichts davon. Bis zum Abschluss antwortet jedes Memory-Werkzeug mit
dem vorgemerkten Stand.

#### UC-MEM-4: twoAddsInOneRoundAreStoredOnce

```gherkin
Given ein Agent ruft in einer Werkzeug-Runde zweimal "memoryAdd" und dazwischen "diskReadFile" auf
When die Runde endet
Then wendet der Port genau eine Änderung mit beiden Einträgen an
  And der Satz des Ports steht nur am Resultat des zweiten "memoryAdd"
```

```gherkin
Given ein Agent ruft in einer Werkzeug-Runde "memoryAdd" und danach ein weiteres Werkzeug auf
  And die Runde wird während des zweiten Werkzeugs abgebrochen
When die Runde endet
Then hat der Port die Änderung mit dem Eintrag angewendet
```

## Offene Punkte

| Nr | Punkt | Status |
|---|---|---|
| O-MEM-1 | Plugin-Umstieg: `WorkspaceMemoryTool` durch dieses Werkzeug + Prefs-Store ersetzen; das Plugin löscht heute bei 200 still den ältesten Eintrag (R-MEM-1 weicht bewusst ab) | ❓ offen, eigener Zyklus, Paul |
| O-MEM-2 | R-MEM-1/3/5 sind autonom abgeleitet (Fabrik-Nachtzyklus 2026-12-02), Paul bestätigt | ⏳ selbst entschieden |
