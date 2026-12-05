---
idPrefix: PLN
---
# Plan-Werkzeug (harness-neutral)

> **Status:** ✅ done (gebaut + reviewed 2026-12-05; Plugin-OSGi-Tests stehen aus · Paul 2026-12-04, Nachtzyklus: Entscheidungen in
> `aifactory/docs/open-points.md` „Pauls Entscheidungen für den Nachtzyklus") ·
> **Technische Heimat:** `llmpeon-core`, Package `org.sterl.llmpeon.plan` · Architektur:
> [plan-tool-architektur.md](plan-tool-architektur.md) · Nutzer: AI Factory
> (`aifactory/docs/factory-context.md` R-FC-13) und Plugin (löst das Eclipse-`PlanTool` ab,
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
| Search | keines |

Das gilt im Aufruf und in jeder Werkzeug-Vorschau des Harness. **WEIL** der Plan Plans Werk ist und
nur der, der ihn abnimmt, ihn abschließt oder zurückstellt; Search recherchiert nur.

### R-PLN-6 — Dev und Review bekommen den Plan mit dem Auftrag ✅

Gibt Jon Dev einen Bau-Auftrag (`buildWithDev`) oder Review einen Prüf-Auftrag (`reviewPlanAgent`),
reist der **Inhalt** des aktiven Plans zum Zeitpunkt des Auftrags mit — nicht nur sein Pfad. Ohne
aktiven Plan reist nichts mit; Review legt seine Befunde dann als neuen Plan an. Beide
Delegations-Werkzeuge nehmen keinen Plan-Pfad mehr entgegen.

#### UC-PLN-6 — delegatedOrderCarriesThePlan ✅

```gherkin
Given der aktive Plan "# Plan A — Inkrement 1"
When Jon "buildWithDev" mit "baue Inkrement 1" aufruft
Then enthält Devs Anfrage "# Plan A — Inkrement 1"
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

## Offene Punkte

| Nr | Punkt | Status |
|---|---|---|
| O-PLN-1 | Löschen der zurückgestellten Datei nach der Wiederaufnahme liegt bei Jon (R-PLN-3), nicht bei einem Werkzeug — abgeleitet aus „kein Pfadparameter, kein `listParkedPlans`". *Anders ⇒ `planResume`-Werkzeug.* | ⏳ selbst entschieden |
| O-PLN-2 | `buildWithDev`/`reviewPlanAgent` verlieren den `planPath`-Parameter (R-PLN-6) — abgeleitet aus „ein Plan" + „Inhalt statt Pfad". *Anders ⇒ Parameter bleibt, wird ignoriert.* | ⏳ selbst entschieden |
| O-PLN-4 | Plugin: der Plan steht nicht mehr als Kontext in **jedem** Mitglieds-Auftrag (bisher `EclipseFileContextItem` der Plan-Datei), nur noch im Bau-/Prüf-Auftrag (R-PLN-6); Plan liest selbst per `planRead`. *Anders ⇒ Plan-Inhalt in jedem Auftrag, kostet Kontext.* | ⏳ selbst entschieden |
| O-PLN-5 | Plugin: kein Plan-Werkzeug öffnet mehr ein geschlossenes Projekt (Plugin R-PT-7 entfällt); geschrieben wird auf Disk, der Workspace-Refresh wird bei geschlossenem Projekt übersprungen. *Anders ⇒ Plugin-Hörer öffnet vor dem Schreiben.* | ⏳ selbst entschieden |
| O-PLN-3 | Werkzeug-Verteilung R-PLN-5 übernimmt die des Plugins (Jon nur lesend + abschließen), ohne `planImplemented` für das Team. *Anders ⇒ Team darf archivieren.* | ⏳ selbst entschieden |
