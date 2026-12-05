---
idPrefix: PT
---

# Plan im Eclipse-Workspace

> **Status:** ✅ done (Umbau auf das Core-Werkzeug 2026-12-05; die Plugin-OSGi-Tests sind am selben
> Tag gefahren, `UC-PT-2a/3/4/5/6/8` belegt) · **Technische Heimat:** `org.sterl.llmpeon`, `parts/tools/PlanFileView`,
> `parts/ai/component/PlanWorkspaceListener` · Werkzeug, Ablage und Archiv:
> [Plan-Werkzeug im Core](../../org.sterl.llmpeon.core/docs/plan-tool.md) (R-PLN-1..8)

## Ziel

Das Plugin nutzt das harness-neutrale Plan-Werkzeug des Core und hält nur, was Eclipse braucht:
den Workspace-Baum nach jedem Schreiben/Archivieren aktuell, die Plan-Sicht im Turn-Kontext und die
Plan-Referenz des Plan-Agenten. Die frühere Eclipse-Klasse `PlanTool`/`PlanReadTool` und ihre Regeln
R-PT-1, R-PT-2 und R-PT-7 sind entfallen (Archiv, Lesen und Projekt-Öffnen gehören jetzt dem Core,
[O-PLN-5](../../org.sterl.llmpeon.core/docs/plan-tool.md)).

## Regeln

### R-PT-2a — Die Plan-Query scheitert ehrlich ✅

Die Plan-Query (`visiblePlan`, Hörer „gespeichert") refresht **nur die Plan-Datei mit DEPTH_ZERO**.
Ein Refresh-Fehler ist **kein Turn-Fehler**: die Query antwortet „kein Plan" und meldet `onProblem`
mit Pfad und Ursache an den Nutzer (über den Monitor des Werkzeugaufrufs, außerhalb eines Aufrufs
ins Eclipse-Log) — kein Throw, kein abgebrochener Agent-Wechsel.

#### UC-PT-2a — queryPathsFailHonestOnRefreshError ✅
- GIVEN `refreshLocal` wirft `CoreException` WHEN `visiblePlan()` THEN `null` + `onProblem` mit Pfad +
  Ursache — kein Throw, kein abgebrochener Agent-Wechsel.

### R-PT-3 — Per-Turn-Plan-Sicht nutzt denselben refreshten Stand ✅

Der Turn-Kontext nennt einen vorhandenen Plan in der Projekt-Info (Zeile `Plan: …`,
[user-context.md](user-context.md) R-SEL-6) — mit demselben refreshten Stand wie die Query
(R-PT-2a): ein vorhandener Plan ist sichtbar, unabhängig davon, wer ihn auf Disk geschrieben hat.
Ein eigenes „Plan reference"-ContextItem gibt es nicht.

#### UC-PT-3 — diskWrittenPlanVisibleInTurnContext ✅
- GIVEN `peon-plan/active-plan.md` existiert nur auf Disk WHEN ein Turn startet THEN die Projekt-Info
  nennt den Plan (kein stilles Fehlen).

### R-PT-4 — Archivierung gibt die Plan-Referenz frei ✅

Nach jedem Archivieren (`planImplemented`, `planPark`) gibt der Hörer die in-memory Plan-Referenz
frei — **immer**, auch wenn das Projekt inzwischen geschlossen ist (dann entfällt nur der Refresh).
Ein Handoff auf eine nicht mehr existierende oder leere Plan-Datei läuft wie „kein Plan": die
Dev-Memory bleibt, kein Erfolg. Die Handoff-**Entscheidung** liest den rohen Dateiinhalt, nicht die
`readPlan()`-Ausgabe (die trägt je einen Header und wäre nie leer); auch der Chat-Fallback-Zweig
(leere letzte AiMessage) folgt „leer = kein Plan".

#### UC-PT-4 — archivedPlanReleasesReferenceNoGhostHandoff ✅
- GIVEN ein Plan wurde archiviert WHEN der nächste Handoff läuft THEN die Dev-Memory wird NICHT
  gelöscht und der Handoff meldet keinen Erfolg auf Grundlage eines leeren Plans.
- GIVEN die Plan-Referenz lebt, die Datei wurde gelöscht oder ist leer WHEN `onHandoff` THEN die
  Dev-Memory bleibt, der Handoff meldet keinen Erfolg.

### R-PT-5 — Die Projektbindung stellt die Plan-Referenz für den aktiven Plan-Agenten her ✅

`setProject` leert die Plan-Referenz. Endet es mit bekanntem Projekt und dem Plan-Agenten als aktivem
Agenten (auch nach dem Restaurieren beim Start, [active-agent-persistence.md](active-agent-persistence.md)
R2), wird die Referenz aus dem sichtbaren Plan neu aufgebaut. Invariante: **aktiver Plan-Agent +
Plan im Workspace ⇒ Referenz gesetzt.** Zuerst wird der Agent geprüft, dann der Plan (kein Plan-I/O
für Dev/Jon).

#### UC-PT-5 — restoredPlanAgentGetsItsPlanReferenceOnProjectBinding ✅
- GIVEN der gemerkte Agent ist Plan und `peon-plan/active-plan.md` existiert WHEN der Service startet
  und das Projekt gebunden wird THEN ein `onHandoff` übergibt den Plan-Datei-Inhalt (nicht die letzte
  AiMessage aus der History).
- GIVEN ein anderer Agent als Plan ist aktiv WHEN das Projekt gebunden wird THEN bleibt die
  Plan-Referenz leer (kein Plan-I/O).

### R-PT-6 — Die Plan-Query öffnet nie ein Projekt ✅

Die Query reicht das gebundene Projekt (null-geprüft, ohne `open()`) an `PlanFileView` durch. Ein
Phantom- oder geschlossenes Projekt endet im ehrlichen „kein Plan", nie in einer Exception im
UI-Event-Loop.

#### UC-PT-6 — planQueryNeverOpensTheProject ✅
- GIVEN das Projekt-Handle ist ein Phantom (`exists() == false`) WHEN `visiblePlan()` THEN keine
  Exception, Antwort `null`, kein `onProblem` (nur ein **fehlgeschlagener** Refresh meldet, R-PT-2a).

### R-PT-8 — Die Query nennt ein geschlossenes Projekt statt still zu leugnen ✅

Erkennt die Query ein gebundenes Projekt mit `isOpen() == false`, meldet sie `onProblem`
(„Project '<Name>' is closed") und antwortet `null` — ehrlich statt still. Ein Phantom bleibt ohne
`onProblem`.

#### UC-PT-8 — closedProjectIsNamedByTheQuery ✅
- GIVEN ein geschlossenes, existierendes Projekt mit `peon-plan/active-plan.md` WHEN `visiblePlan()`
  THEN `null` **plus** `onProblem` mit Projektnamen und dem Hinweis „closed".
- GIVEN ein Phantom-Handle WHEN `visiblePlan()` THEN `null` **ohne** `onProblem`.
