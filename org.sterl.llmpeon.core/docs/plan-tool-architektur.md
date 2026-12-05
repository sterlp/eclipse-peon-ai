# Plan-Werkzeug — Architektur

> **Status:** ✅ done (gebaut + reviewed 2026-12-05) · **Fachdoc:** [plan-tool.md](plan-tool.md) · Technische Heimat:
> `org.sterl.llmpeon.plan` (neu) · Delegation: `org.sterl.llmpeon.poagent.tools.PoDelegateTool` ·
> Pfade: `org.sterl.llmpeon.prompt.PeonPaths`

## Verantwortung und Abgrenzung

| Teil | besitzt | besitzt nicht |
|---|---|---|
| `PlanFiles` (Core) | Projektwurzel-Supplier, Pfade `peon-plan/active-plan.md` und `peon-plan/archive/`, Lesen/Schreiben/Verschieben über `java.nio`, Archivname (`ArchiveName.firstFreeName`, Uhr injiziert), Liste der zurückgestellten Pläne | Werkzeug-Texte, wer was darf |
| `ProjectPlanTool` (Core) | die sechs Werkzeuge `planRead`, `planSave`, `planUpdate`, `hasPlan`, `planImplemented`, `planPark` (R-PLN-1..4) | Ablage-Details |
| Werkzeug-Filter der Agenten (Core) | Verteilung je Agent nach Werkzeugname (R-PLN-5): Jon-Agent nur die Jon-Namen, Plan/Dev/Review nur die Team-Namen, Search keinen | — |
| `PoDelegateTool` (Core) | legt beim Bau-/Prüf-Auftrag den **Inhalt** des aktiven Plans aus `PlanFiles` in die Aufträge (R-PLN-6) | Pfad-Parameter (entfällt) |
| Harness (Plugin, Fabrik) | liefert die Projektwurzel; optional ein Hörer „gespeichert/archiviert" (Plugin: Workspace-Refresh, nie ein Öffnen des Projekts); registriert das eine Werkzeug | Dateinamen, Archiv-Logik, Verteilung |

**Eine** Werkzeug-Klasse, weil `planRead` Jon und dem Team gehört und ein `ToolService` je
Werkzeugname nur einen Ausführer kennt; die Verteilung macht der Filter der Agenten im Core, damit
Plugin und Fabrik sie nicht je selbst nachbauen. Die Klasse meldet `isEditTool() == false`: sie nimmt
keinen Pfad, kann also nur den Plan-Ordner beschreiben (Paul 2026-09-25,
[agent-tool-filter.md](agent-tool-filter.md) R-TF-2).

Den Plan-Inhalt bekommt ein Mitglied nur mit Bau-/Prüf-Auftrag (R-PLN-6); Plan liest ihn selbst per
`planRead`. Ein Plan-Kontext in jedem Mitglieds-Auftrag (Plugin bisher) entfällt.

```mermaid
sequenceDiagram
  participant J as Jon
  participant JT as ProjectPlanTool (Jon-Namen)
  participant D as PoDelegateTool
  participant F as PlanFiles
  participant P as Plan
  participant TT as ProjectPlanTool (Team-Namen)
  participant V as Dev
  J->>D: planWithPlanAgent(prompt)
  D->>P: Auftrag
  P->>TT: planSave(content)
  TT->>F: write active-plan.md
  J->>JT: planRead()
  JT->>F: read active-plan.md
  J->>D: buildWithDev(prompt)
  D->>F: read active-plan.md
  D->>V: Auftrag + Plan-Inhalt
  J->>JT: planImplemented()
  JT->>F: move → archive/<stamp>-done.md
```

## Invarianten

* **Ein Ort:** außerhalb von `PlanFiles` kennt kein Code die Plan-Dateinamen; `PeonPaths.PLAN_FILE`
  (für Prompt-Texte) zeigt auf denselben Wert.
* **Kein Pfadparameter** an irgendeinem Plan- oder Delegations-Werkzeug.
* **Ohne Projekt keine Ablage:** liefert der Harness keine Projektwurzel, antwortet jedes Werkzeug mit
  dem Grund; keine Datei entsteht relativ zum Arbeitsverzeichnis des Prozesses.

## Abbildung im Harness

* **Fabrik:** `JonToolSet.forProject` registriert das Werkzeug auf den Checkout; die Verteilung
  kommt aus dem Core-Filter (Fabrik-Repo `docs/factory-context.md` R-FC-13).
* **Plugin:** das Eclipse-`PlanTool`/`PlanReadTool` entfällt; ein Hörer aktualisiert nach Schreiben
  oder Verschieben die Workspace-Datei (Refresh, `onPlanSaved`/`onPlanArchived`). Ist kein Projekt
  gewählt oder das Projekt geschlossen, überspringt er den Refresh und wirft nie; geöffnet wird ein
  Projekt von keinem Plan-Werkzeug mehr (Plugin R-PT-7 entfällt).
