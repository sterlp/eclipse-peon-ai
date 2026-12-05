---
idPrefix: SEL
---

# User-Context Selection

> **Status:** ✅ done (R-SEL-6 Projekt-Info 2026-11-16) · **Code:** `UserContext`, `EclipseUtil.projectInfo` · **Architektur:** kein eigenes
> Architektur-Doc — Bestandskomponenten `UserContext` + `AIChatView`, Regeln siehe [architecture.md](../../docs/architecture.md)

## Ziel

Der User markiert Text im aktiven Editor — der markierte Inhalt geht automatisch als Kontext mit
jeder Chat-Nachricht (Snippet mit Zeilennummern + Pfad der Datei). Die Statuszeile zeigt die Selektion.

## Symptom (Paul, 2026-09-16)

Selektierter Text fehlt im gesendeten Kontext **und** in der Statuszeile (README.md, Zeilen 9-10
selektiert) — Regression gegenüber dem vorletzten Release. Diagnose (Dev): Verdächtiger ist
Jedes Nicht-Text-Selektions-Event
(`AIChatView.onSelection(Object)`, `AIChatView.java:255`: erst `setTextSelection(null)`, dann
`setSelectedResource(...)`) räumt die Editor-Selektion weg, bevor sie gesendet werden kann.
**Live-Beweis (2026-09-16):** Selektion in README.md kommt als Snippet an, aber mit „selected
content not in a file." — die Ressource wurde weggeräumt, der Text überlebte halb.

## Regeln

### R-SEL-1 — Text-Selektion überlebt Nicht-Text-Selektions-Events ✅

**Regel:** Ein Selektions-Event ohne Text-Selektion (null, leer, strukturierte Auswahl, Klick in
Views ohne Texteditor) darf eine bestehende Editor-Text-Selektion **nicht** löschen. Geräumt wird sie
nur durch ein **neues** Text-Selektions-Event (inkl. leerem/Caret-Event des Editors) oder eine
Ressource-Änderung auf eine **andere** Datei. Eine Text-Selektion räumt zudem die Class-File-
Assoziation (`clazz`). Die Clear-Entscheidung lebt als Choke-Point in
`UserContext` (headless testbar), nicht in `AIChatView`.

**Begründung:** Zwischen „Text markieren" und „Nachricht senden" feuern Eclipse-Events
(Outline-Klick, Part-Aktivierung, Explorer-Auswahl) — die Selektion muss diese überleben.

#### UC-SEL-1 — Selektion überlebt Nicht-Text-Events ✅

- GIVEN Text-Selektion in `A.java` WHEN Selektions-Event mit `null`/leer/strukturierter Auswahl (gleiche oder keine Ressource) THEN `UserContext` hält die Text-Selektion → `get()` enthält den Selektions-Kontext.
- GIVEN Text-Selektion in `A.java` WHEN Selektions-Event mit anderer Ressource `B.java` THEN Text-Selektion wird geräumt (Dateiwechsel = Neuanfang).

**Test:** `UserContextTest` (Event-Sequenz headless nachgestellt: `setTextSelection` → Nicht-Text-Event → `get()`).

### R-SEL-2 — Selektion ohne Ressource geht trotzdem an den Agenten ✅

**Regel:** Eine Text-Selektion ohne aufgelöste Ressource/Projekt geht trotzdem als Kontext an den
Agenten (Snippet mit Zeilennummern; offene Datei, wenn bekannt, mitschicken) — kein stiller Drop.
Heute wirft `UserContext.get()` (Early-Return, `UserContext.java:37`) diese Konstellation still weg.
Offene-Datei-Assoziation: beim Text-Selektions-Event (UI-Thread) wird die aktuell offene Datei als
`selectedResource` gesetzt (löst den Statuszeilen-Side-Effect `getSelectedFile()` zur Render-Zeit ab).

**Begründung:** Beim Senden wird diese Regel ausdrücklich nicht vorausgesetzt — der Agent soll die
Selektion trotzdem bekommen; wenn die offene Datei bekannt ist, wird sie mitgeschickt.

#### UC-SEL-2 — Selektion ohne Ressource wird gesendet ✅

- GIVEN reine Text-Selektion, `currentProject == null && selectedResource == null` WHEN `get()` THEN Kontext-Item mit Selektionstext (Zeilennummern), kein stiller Drop.

**Test:** `UserContextTest.test_rSel2_selectionWithoutResourceIsStillSent`

### R-SEL-3 — Selektions-Rendering: Snippet + Dateipfad (Paul 2026-09-16) ✅

**Regel:** Selektierter Text geht als Snippet mit Zeilennummern (`FileLines.format`); ist die
selektierte Datei bekannt (IFile), wird zusätzlich ihr **Pfad** mitgeschickt — **nicht** der gesamte
Dateiinhalt. Ziel: gleiche Semantik wie Homepage `usage/selections.md` („Code snippet with line
numbers") — der IFile-Branch in `addUserSelection` (`UserContext.java:62-70`) schickt heute den ganzen
File-Inhalt (Doc/Code-Drift). Der Homepage-Text stimmt bereits und wird **nicht** geändert.

#### UC-SEL-3 — Snippet plus Dateipfad, kein Volltext ✅ (BDD 2 manuell im User-Smoke — headless nicht testbar)

- GIVEN Selektion in bekannter IFile WHEN `get()` THEN Item = Pfad + „Selected lines X-Y" + Snippet mit Zeilennummern, **kein** gesamter Dateiinhalt.
- GIVEN Selektion ohne IFile WHEN `get()` THEN Item = Snippet mit Zeilennummern (+ offene Datei, wenn bekannt).

**Test:** `UserContextTest.test_rSel3_snippetPlusFilePath_notFullContent`

### R-SEL-4 — JavaType-Selektion ersetzt File/Text-Selektion (Paul 2026-09-16) ✅

**Regel:** Wird ein Java-Typ selektiert, gewinnt dieses Event: die bestehende File-Selektion
(`selectedResource`) **und** die Text-Selektion werden geräumt, der Typ wird als `javaType`
gespeichert (Rename von `clazz`/`setClassFile` — `IType` ist kein `IClassFile`, der technische
Name folgt der Rolle).
Java-Typ = `IClassFile` (.class-Datei) **oder** `IType` in einer Quell-Datei (Outline-Klick in
`.java`) — Paul 2026-09-16: „beides". **Jeder** `setTextSelection`-Aufruf (auch leer/Caret) räumt
den Typ — strikte Text/Typ-Alternation (Jon, ⏳-Rückversicherung in open-points.md). Der Zustand
bleibt, bis etwas Neues selektiert wird (neuer
Typ, neue Ressource oder neues Text-Selektions-Event ersetzt ihn nach den Regeln R-SEL-1/2/3 —
ein Typ-Selektions-Event ist kein „Neben-Event" im Sinne von R-SEL-1).
Kontext-Rendering: „Java type selected: <Name>" statt File/Snippet (`UserContext.addUserSelection`,
Zweig `javaType != null`). Umsetzung: die Typ-Erkennung muss **vor** `resolveResource` greifen
(AIChatView-Object-Pfad), sonst wird der Quell-Typ zur `.java`-Ressource aufgelöst und die Regel
ist tot.

**Begründung:** „Neuestes Event gewinnt" — R-SEL-1 schützt die Text-Selektion nur vor *irrelevanten*
Neben-Events, nicht vor einer bewussten Typ-Auswahl. Ein Typ-Klick ist eine klare Intent-Änderung.

#### UC-SEL-4 — Typ-Selektion ersetzt File und Text ✅

- GIVEN Text-Selektion + File-Selektion aktiv WHEN Typ-Selektions-Event (`IType` oder `IClassFile`) THEN `javaType` gesetzt, `selectedResource` null, Text-Selektion geräumt; `get()` liefert „Java type selected: <Name>".
- GIVEN Typ-Selektion aktiv WHEN neue Text-Selektion (auch leer/Caret) THEN Text-Selektion gewinnt, `javaType` geräumt (R-SEL-1/2/3-Semantik).
- GIVEN Typ-Selektion aktiv WHEN Ressource-Selektion ANDERSER Datei THEN Typ geräumt, Datei gewinnt.

**Test:** `UserContextTest` (headless über die UserContext-Setter); die UI-Erkennung (IType vor
resolveResource im View-Pfad) ist manuell im User-Smoke verifiziert — headless nicht testbar.

### R-SEL-5 — Phantom-Projekt-Handles werden nicht übernommen ✅ done (2026-11-05)

Eine Selektion kann zu einem Projekt-Handle für ein nicht existierendes Projekt auflösen — z. B.
eine extern geöffnete Datei: Eclipse mappt ihren Pfad auf `/home/…`, Segment 1 wird zum
Projektnamen, `selection.getProject()` liefert ein Handle mit `exists() == false`. **SOLL:** die
einzige Projektbindung (`PeonAiService.setProject`, Choke-Point) verwirft ein solches Handle
sofort (Rückgabe `false`): das bisherige Projekt bleibt aktiv, kein Tool-Wiring, kein
Skills-dir-Wechsel, kein Plan-I/O. `resolveProject` bleibt dumb accessor — die Prüfung lebt
genau dort, wo der Zustand gesetzt wird. Ein früherer UI-Crash (Unhandled event loop exception,
„Failed to open project with plan file home", 2026-11-03) entfällt damit an der Quelle.

#### UC-SEL-5 — phantomProjectHandleIsRejected ✅

- GIVEN aktives Projekt A WHEN `setProject` mit einem Handle aufgerufen wird, dessen `exists() == false`
  THEN Rückgabe `false`, `getCurrentProject()` bleibt A, kein Tool-Wiring, kein Plan-Refresh
  (`preloadPlanIfNeeded` läuft nicht).
- GIVEN aktives Projekt A WHEN `setProject` mit einem geschlossenen, aber existierenden Projekt THEN
  es wird wie bisher übernommen (nur `exists()` zählt, nicht `isOpen()`).

### R-SEL-6 — Projekt-Info ist die eine Orientierung über Pfade, Einstiegsdateien und Plan ✅

Die Projekt-Info des gewählten Projekts (Turn-Kontext, alle Agenten außer Scaffold) enthält, in
dieser Reihenfolge:

- `User selected project: <Name>`
- `Eclipse path: /<Name>` mit der Anweisung, dass dieser Pfad für die `eclipse*`-Tools gilt (alle
  Workspace-Dateien)
- `Disk path: <absoluter Plattenpfad>` mit der Anweisung, dass er nur für `disk*`-Tools und das
  `workDir` der Shell gilt — ein Pfad `/<Name>/…` ist **kein** Plattenpfad
- `Natures: …` (wie bisher)
- `Files:` die Workspace-Pfade der vorhandenen Einstiegsdateien `pom.xml`, `package.json`,
  `AGENTS.md`, `docs/index.md` (je im Projekt-Root); eine fehlende Datei wird nicht genannt, fehlen
  alle, entfällt die Zeile
- `Plan: /<Name>/peon-plan/active-plan.md`, nur wenn der Plan existiert — gleicher refreshter Stand wie
  die Plan-Query ([plan-tool.md](plan-tool.md) R-PT-3), also auch für einen nur auf der Platte
  geschriebenen Plan
- die Verschachtelungs-Zeilen aus [workspace-nesting.md](workspace-nesting.md) R-WN-3 (unverändert)

Damit entfallen das eigene ContextItem „Plan reference" und die Zeile „FILE ACCESS" in der
Static-Env. Die Tools selbst lösen Pfade weiterhin nicht über die Familiengrenze auf (Paul
2026-11-16).

**Begründung:** Agenten nutzten `/<Projekt>/…` in `disk*`-Tools und der Shell, und griffen zu
`disk*` statt zu `eclipse*`. Die Projekt-Info nennt beide Pfade bereits — dort, direkt am Pfad, wirkt
die Anweisung, und Plan sowie Einstiegsdateien stehen an derselben Stelle statt in eigenen
Kontext-Blöcken.

#### UC-SEL-6 — Projekt-Info nennt Pfad-Anweisung, Einstiegsdateien und Plan ✅

```gherkin
Given das Projekt "test_project" ist gewählt
  And im Projekt-Root existieren "pom.xml" und "AGENTS.md", aber nicht "docs/index.md"
  And "peon-plan/active-plan.md" existiert nur auf der Platte
When ein Turn startet
Then enthält die Projekt-Info die Zeile "Eclipse path: /test_project" mit dem Hinweis auf die eclipse*-Tools
  And die Zeile "Disk path:" mit dem Hinweis, dass "/test_project/…" kein Plattenpfad ist
  And die Zeile "Files:" mit "/test_project/pom.xml" und "/test_project/AGENTS.md", ohne "docs/index.md"
  And die Zeile "Plan: /test_project/peon-plan/active-plan.md"
  And es gibt kein eigenes ContextItem "Plan reference"
```

```gherkin
Given das Projekt "test_project" ist gewählt
  And "peon-plan/active-plan.md" existiert nicht
When ein Turn startet
Then enthält die Projekt-Info keine Zeile "Plan:"
```

```gherkin
Given ein beliebiger Agent außer Scaffold
When sein Static-Kontext gebaut wird
Then enthält er keine Zeile "FILE ACCESS"
```

## Nebenfunde

- 🐞 **`SimpleDiff.lcsDiff` OOM (Crash 2026-09-16):** `eclipseEditFile` → `AIChatView.onFileUpdate:329` → `SimpleDiff.unifiedDiff:21` → `OutOfMemoryError: Java heap space` — **behoben:** Size-Guard in `SimpleDiff.unifiedDiff` (`MAX_LCS_CELLS = 5_000_000`), darüber summarische Meldung statt LCS). Details: `open-points.md`. **Nachfassung (2026-09-23):** Prefix/Suffix-Trim vor dem Guard (1-Zeilen-Änderung in großem File gibt jetzt einen echten Diff), Limit **5 MB = 1_250_000 Zellen** auf der Trim-Region, zweiter Guard `MAX_DIFF_LINES = 100_000` gegen den Output (Trim begrenzt die Matrix, nicht das Diff-Ergebnis), Skip-Summary nennt den Dateinamen.
