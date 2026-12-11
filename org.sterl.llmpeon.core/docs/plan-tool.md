---
idPrefix: PLN
---
# Plan-Werkzeug (harness-neutral)

> **Status:** ✅ done (gebaut + reviewed 2026-12-05, Plugin-Seite inklusive OSGi-Tests gefahren
> · Paul 2026-12-04, Nachtzyklus: Entscheidungen in
> `/aifactory-parent/docs/open-points.md` „Pauls Entscheidungen für den Nachtzyklus") ·
> **Technische Heimat:** `llmpeon-core`, Package `org.sterl.llmpeon.plan` · Architektur:
> [plan-tool-architektur.md](plan-tool-architektur.md) · Nutzer: AI Factory
> (`/aifactory-parent/docs/factory-context.md` R-FC-13) und Plugin (löst das Eclipse-`PlanTool` ab,
> [Plugin plan-tool.md](../../org.sterl.llmpeon/docs/plan-tool.md))

## Ziel

Jon und sein Team übergeben Arbeit über **genau einen** Plan. Der Core besitzt Werkzeug, Ablage und
Namen; der Harness nennt nur die Projektwurzel. So gibt es keine Pläne mit anderem Namen, die die
Übergabe reißen, und die Fabrik kann Plan → Abnahme → Build überhaupt erst ausführen.

**WEIL** (gemessen 2026-12-04): die Plan-Werkzeuge gab es nur im Plugin (Eclipse-Klasse), die
Core-Prompts verlangen sie aber von jedem Harness; im Plugin entstanden Pläne mit anderem Namen als
`peon-plan/overview.md`, die kein Werkzeug mehr fand.

## Regeln

### R-PLN-1 — Ein aktiver Plan an einem festen Ort ✅

Der aktive Plan liegt immer unter `peon-plan/active-plan.md` im Projekt. Kein Plan-Werkzeug nimmt
einen Pfad oder Namen entgegen. `planSave(content)` legt den Plan an oder überschreibt ihn,
`planUpdate(oldString, newString)` ersetzt exakten Text darin, `planRead()` liefert ihn. Eine alte
`peon-plan/overview.md` liest kein Werkzeug mehr.

Weil kein Werkzeug einen Pfad nimmt, kann es nur den Plan-Ordner beschreiben — die Plan-Werkzeuge
gelten deshalb **nicht** als Schreib-Werkzeuge (Plan und Review dürfen sie trotz Lese-Filter nutzen).

Was ein Plan-Werkzeug ändert, meldet es wie jede andere Datei-Änderung: alten und neuen **Voll-**Inhalt
an `onFileUpdate`. Hunk-Bildung und Kappe gehören zu
[file-update-diff.md](file-update-diff.md) R-SD-2 — darum zeigt ein `planUpdate` im Chat dasselbe kleine
Diff wie `diskEditFile` (Kontext um die Änderung, nicht 400 Zeile Plan) und ein `planSave` den vollen
Plan bis zur Kappe von 500 Changed-Zeilen.

#### UC-PLN-1 — planLivesAtOneFixedPlace ✅

```gherkin
Given ein Projekt ohne Plan
When ein Agent "planSave" mit "# Plan A" aufruft
Then steht "# Plan A" in "peon-plan/active-plan.md"
  And "planRead" liefert "# Plan A"
```

```gherkin
Given im Projekt liegt nur "peon-plan/overview.md"
When ein Agent "planRead" aufruft
Then antwortet das Werkzeug, dass es keinen aktiven Plan gibt
```

```gherkin
Given der aktive Plan enthält "Schritt 1 offen"
When ein Agent "planUpdate" mit "Schritt 1 offen" → "Schritt 1 erledigt" aufruft
Then enthält der Plan "Schritt 1 erledigt"
  And ein "planUpdate" ohne aktiven Plan oder mit unbekanntem Text ändert nichts und nennt den Grund
```

### R-PLN-2 — Abschluss archiviert, nichts häuft sich an ✅

`planImplemented()` verschiebt den aktiven Plan nach `peon-plan/archive/<yyyy-MM-dd-HH-mm>-done.md`
(Zeit der Uhr des Werkzeugs). Ist der Name in derselben Minute schon vergeben, bekommt der neue ein
Zähler-Suffix (`-1`, `-2`, …), nie einen Fehler. Danach gibt es keinen aktiven Plan. Ohne aktiven Plan
antwortet das Werkzeug genau das, ohne Fehler.

#### UC-PLN-2 — implementedPlanMovesToArchive ✅

```gherkin
Given der aktive Plan "# Plan A"
  And die Uhr zeigt "2026-12-04 22:40"
When Jon "planImplemented" aufruft
Then liegt "# Plan A" in "peon-plan/archive/2026-12-04-22-40-done.md"
  And "peon-plan/active-plan.md" existiert nicht mehr
```

```gherkin
Given "peon-plan/archive/2026-12-04-22-40-done.md" existiert
  And der aktive Plan "# Plan B"
  And die Uhr zeigt "2026-12-04 22:40"
When Jon "planImplemented" aufruft
Then liegt "# Plan B" in "peon-plan/archive/2026-12-04-22-40-done-1.md"
```

### R-PLN-3 — Zurückstellen nur durch Jon ✅

`planPark()` verschiebt den aktiven Plan nach `peon-plan/archive/<yyyy-MM-dd-HH-mm>-parked.md` (Suffix
wie R-PLN-2). Nur Jon hat dieses Werkzeug. Wieder aufgenommen wird ein zurückgestellter Plan, indem
Plan ihn aus dem Archiv liest und per `planSave` zum aktiven Plan macht; die zurückgestellte Datei
löscht danach Jon. Ohne aktiven Plan antwortet `planPark` genau das, ohne Fehler.

**WEIL** ein unterbrochener Plan sonst entweder verloren geht (überschrieben) oder als zweiter aktiver
Plan neben dem neuen liegt — genau die Lage, die die Übergabe reißt.

#### UC-PLN-3 — parkedPlanLeavesNoActivePlan ✅

```gherkin
Given der aktive Plan "# Plan A"
  And die Uhr zeigt "2026-12-04 22:40"
When Jon "planPark" aufruft
Then liegt "# Plan A" in "peon-plan/archive/2026-12-04-22-40-parked.md"
  And es gibt keinen aktiven Plan
```

### R-PLN-4 — hasPlan nennt aktiven und zurückgestellte Pläne ✅

`hasPlan()` nennt den Pfad des aktiven Plans und die Pfade aller zurückgestellten Pläne
(`*-parked.md` im Archiv, älteste zuerst); ohne beides sagt es, dass es keinen Plan gibt. Den Inhalt
liefert nur `planRead`. Ein eigenes Werkzeug zum Auflisten gibt es nicht.

#### UC-PLN-4 — hasPlanNamesActiveAndParked ✅

```gherkin
Given der aktive Plan "# Plan B"
  And im Archiv liegen "2026-12-04-22-40-parked.md" und "2026-12-04-21-00-done.md"
When Jon "hasPlan" aufruft
Then nennt die Antwort "peon-plan/active-plan.md"
  And sie nennt "peon-plan/archive/2026-12-04-22-40-parked.md"
  And sie nennt "2026-12-04-21-00-done.md" nicht
```

### R-PLN-5 — Jedes Team-Mitglied hat genau seine Plan-Werkzeuge ✅

| Agent | Plan-Werkzeuge |
|---|---|
| Jon | `planRead`, `hasPlan`, `planImplemented`, `planPark` |
| Plan, Dev, Review | `planRead`, `planSave`, `planUpdate` |
| Custom Agents (vom Nutzer definiert) | `planRead`, `planSave`, `planUpdate` — dasselbe Team-Set, auch im read-only-Modus (Paul 2026-12-05) |
| Search | keines |

Das gilt im Aufruf und in jeder Werkzeug-Vorschau des Harness. **WEIL** der Plan Plans Werk ist und
nur der, der ihn abnimmt, ihn abschließt oder zurückstellt; Search recherchiert nur.

### R-PLN-6 — Inhalt mit dem Auftrag, Pfad in den standing orders ✅

Gibt Jon Dev einen Bau-Auftrag (`buildWithDev`) oder Review einen Prüf-Auftrag (`reviewPlanAgent`),
reist der **Inhalt** des aktiven Plans zum Zeitpunkt des Auftrags mit. Zusätzlich steht der **Pfad**
des aktiven Plans in den standing orders jedes Team-Mitglieds, **solange ein aktiver Plan existiert**:
ein Compact verliert ihn nicht, und kein Mitglied muss ihn erraten (Paul 2026-12-05). Der Pfad ist
Information, kein Parameter — kein Plan-Werkzeug nimmt einen Pfad entgegen (R-PLN-1). Ohne aktiven
Plan reisen weder Inhalt noch Pfad mit — wie im Plugin, das den Plan nur nennt, wenn es ihn gibt
(Paul 2026-12-06: ein genannter, aber fehlender Plan führte Plan und Dev in die Irre). Review darf den aktiven Plan überarbeiten und seine Befunde darin
ergänzen oder ersetzen (`planSave`); abgeschlossen und zurückgestellt wird nur durch Jon
(R-PLN-2, R-PLN-3).

#### UC-PLN-6 — delegatedOrderCarriesThePlan ✅

```gherkin
Given der aktive Plan "# Plan A — Inkrement 1"
When Jon "buildWithDev" mit "baue Inkrement 1" aufruft
Then enthält Devs Anfrage "# Plan A — Inkrement 1"
  And ihre standing orders nennen den Pfad "peon-plan/active-plan.md"
```

```gherkin
Given es gibt keinen aktiven Plan
When Jon "buildWithDev" mit "baue etwas" aufruft
Then erreicht der Auftrag Dev ohne Plan-Inhalt
  And seine standing orders nennen keinen Plan
```

```gherkin
Given Plan hat mit "planSave" den aktiven Plan "# Plan X" angelegt
When Jon danach "buildWithDev" mit "baue X" aufruft
Then nennen Devs standing orders "peon-plan/active-plan.md"
```

```gherkin
Given es gibt keinen aktiven Plan
When Jon "reviewPlanAgent" mit "prüfe den Branch" aufruft
Then erreicht der Auftrag Review ohne Plan-Inhalt
```

### R-PLN-7 — Der Core besitzt Werkzeug und Ablage, der Harness nur die Projektwurzel ✅

Werkzeug, Dateinamen, Archiv-Logik und Antworttexte liegen im Core; ein Harness reicht nur die
Projektwurzel (aktuell gewähltes Projekt bzw. Checkout der Lane) und optional eine Benachrichtigung
„Plan gespeichert/archiviert" (Plugin: Workspace-Aktualisierung, Plan-Übergabe). Plugin und Fabrik
nutzen dasselbe Werkzeug; das Eclipse-`PlanTool` entfällt. Ist kein Projekt gewählt, nennt jedes
Plan-Werkzeug das als Grund.

### R-PLN-8 — Ein Plan-Werkzeug antwortet, es wirft nie ✅ (Paul 2026-12-05)

Kein Plan-Werkzeug wirft. Der Port `PlanFiles` darf werfen; **das Werkzeug fängt** und antwortet in
einer Zeile mit dem Grund — kein Projekt gewählt, Plan-Datei nicht lesbar, Inhalt leer, Anker
unbekannt, Verschiebung fehlgeschlagen (Grund nennt dann Quell- **und** Zielnamen) — und meldet
denselben Grund per `onProblem` an den Nutzer. Ein Stack-Trace erreicht den Agenten nie: „Tool failed —
check why and inform user" plus Trace ist kein Grund, sondern Ballast im Gedächtnis des Agenten und
kein Hinweis für den Nutzer. `planImplemented` und `planPark` ohne aktiven Plan melden die Info an den
Agenten **und** `onProblem`. Ein Delegations-Auftrag (`buildWithDev`, `reviewPlanAgent`) läuft bei einem
Lesefehler ohne Plan-Inhalt weiter und meldet den Fehler — ein Turn bricht nie an der Plan-Datei ab.

**WEIL** der Fehlerfall heute als Stack-Trace im Werkzeug-Ergebnis landet: der Nutzer sieht nur
„Tool failed", die eigentliche Ursache (kein Projekt, nicht lesbare Datei) geht verloren, und der
Agent rät weiter.

#### UC-PLN-8 — planToolAnswersInsteadOfThrowing ✅

```gherkin
Given die aktive Plan-Datei existiert, ist aber nicht lesbar
When ein Agent "planRead" aufruft
Then antwortet das Werkzeug mit dem Grund und dem Pfad "peon-plan/active-plan.md"
  And es meldet denselben Grund per onProblem
  And im Ergebnis steht kein Stack-Trace
```

```gherkin
Given es gibt keinen aktiven Plan
When Jon "planImplemented" aufruft
Then antwortet das Werkzeug, dass es keinen aktiven Plan gibt
  And es meldet onProblem
```

```gherkin
Given kein Projekt ist gewählt
When ein Agent "planSave" mit "# Plan A" aufruft
Then antwortet das Werkzeug „kein Projekt" als Grund
  And es entsteht keine Datei
  And es meldet onProblem
```

```gherkin
Given die aktive Plan-Datei ist nicht lesbar
When Jon "buildWithDev" mit "baue Inkrement 1" aufruft
Then erreicht der Auftrag Dev ohne Plan-Inhalt
  And der Fehler ist per onProblem gemeldet
```

## Offene Punkte

| Nr | Punkt | Status |
|---|---|---|
| O-PLN-1 | Löschen der zurückgestellten Datei nach der Wiederaufnahme liegt bei Jon (R-PLN-3), nicht bei einem Werkzeug — abgeleitet aus „kein Pfadparameter, kein `listParkedPlans`". *Anders ⇒ `planResume`-Werkzeug.* | ⏳ selbst entschieden |
| O-PLN-2 | `buildWithDev`/`reviewPlanAgent` verlieren den `planPath`-Parameter; der Pfad des aktiven Plans bleibt als standing order (R-PLN-6). | 🔒 geklärt (Paul 2026-12-05) |
| O-PLN-4 | Plugin: der Plan-**Inhalt** reist nur im Bau-/Prüf-Auftrag, der **Pfad** dagegen in jedem Auftrag als standing order — ein Compact verliert ihn nie (R-PLN-6). | 🔒 geklärt (Paul 2026-12-05) |
| O-PLN-5 | Plugin: kein Plan-Werkzeug öffnet mehr ein geschlossenes Projekt (Plugin R-PT-7 entfällt); geschrieben wird auf Disk, der Workspace-Refresh wird bei geschlossenem Projekt übersprungen. *Anders ⇒ Plugin-Hörer öffnet vor dem Schreiben.* | ⏳ selbst entschieden |
| O-PLN-3 | Werkzeug-Verteilung R-PLN-5 übernimmt die des Plugins (Jon nur lesend + abschließen), ohne `planImplemented` für das Team. *Anders ⇒ Team darf archivieren.* | ⏳ selbst entschieden |
