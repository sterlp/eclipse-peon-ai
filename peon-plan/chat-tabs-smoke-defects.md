# Chat-Tabs — Fehlerliste aus Pauls Smoke-Test 2026-12-29

Stand: Branch `fix/chat-tabs-agent-memory-restore`, Base `a561e06c` (= main nach PR #195).
Kein Code, nur Liste und Zuordnung. Fachliche Konsequenzen stehen in
`org.sterl.llmpeon/docs/chat-tabs.md` (neue Regeln 🚧) und in `docs/open-points.md`.

## 0. Der Blocker vor allen anderen: main baut nicht

`AIChatView.java` auf main (`a561e06c`) benutzt in `openAgentMemoryDialog()` die Felder `parent`
und `aiService` — beide existieren dort nicht (Haupt-Felder nur `tabbedPane`, `chatTabs`,
`registration`). main ist compile-rot, der Merge des Fremd-PRs hat das hinterlassen. Der Branch
repariert das (Commit `02e4d5f7`). Folge: CI auf main läuft ins Leere, von main kommt kein
Update-Site-Artefakt. Getaggt ist `2.21.0` auf `8b307b1f` = **ohne** Tabs, Nutzer sind nicht
betroffen.

## 1. Hintergrund bei den Tokens falsche Farbe

Beobachtung: Die Token-Anzeige (`↑ … ⇄ … ↓ …`) hat einen Hintergrund, der nicht zum Header passt.

Naht: `parts/widget/TokenHeaderWidget.java:34` (`setBackgroundMode(SWT.INHERIT_DEFAULT)`) und
`:38` (CSS-Class am Label), eingesetzt in `HeaderBarWidget.java:65-68`. Der Weg dorthin führt jetzt
durch einen Tab-Composite (`ChatTabbedPane.createTab` → `new Composite(folder, SWT.NONE)`).

Vermutung: Der Tab-Composite bringt eine eigene Hintergrundfarbe mit; `INHERIT_DEFAULT` malt das
Composite-Default (weiß) statt der per CSS gefärbten Header-Leiste — im Dark Theme fällt es erst
auf. Vor dem Fix messen (welche Farbe hat der Tab-Composite, welche die Header-Leiste), nicht
raten. Kein fachliches SOLL betroffen → reine Optik, keine neue Regel.

## 2. Abstand oben zu den Tabs muss weg

Beobachtung: über den Tabs liegt eine freie Zeile.

Naht: `ChatTabbedPane.build():90-95` — eigene `ToolBar` mit dem "+" als **erste** Zeile über dem
`CTabFolder`.

SOLL: diese Zeile verschwindet ganz, zusammen mit Punkt 4 (der "+" zieht um). Zusammen lösen,
nicht einzeln.

## 3. Codegraph verbindet im neuen Tab nicht

Beobachtung: im zweiten Tab wird Codegraph als inaktiv angezeigt, obwohl am selben Projekt
gearbeitet wird.

Ursache (im Code belegt, keine Vermutung): `PeonAiService.setProject():393-394`
```java
var changed = this.userContext.setCurrentProject(project);
if (changed) codegraph.projectChanged();
```
Der `UserContext` ist pro Fenster **geteilt** (`ChatTabbedPane:54`). Der erste Tab setzt ihn →
`changed = true`, jeder weitere Tab sieht `changed = false` und sein Codegraph wird nie gefragt.
Die Nebenwirkung pro Dienst hängt an einem Flag des geteilten Kontextes.

SOLL: neue Regel R-TABS-11 (jede Bindung wirkt in jedem Tab). Fix-Richtung: `projectChanged()`
unabhängig von `changed` pro Service auslösen (idempotent), nicht den Kontext kopieren.

## 4. Der "+" ist zu klein und falsch platziert

Beobachtung: "+" soll hoch zum Brain-Icon (Agent Memory) und ein Tab-Plus-Icon sein.

Naht: `ChatTabbedPane.build():90-95` (eigene ToolBar, `setText("+")`) — der Brain-Knopf ist
dagegen ein `MHandledToolItem` im E4-Part-Toolbar (`AIChatView.ensureChatToolbar():114-152`).

SOLL: neue Regel R-TABS-10 — neuer Tab als zweiter Eintrag im Part-Toolbar direkt neben dem
Brain-Icon, mit Icon statt Text; damit entfällt Zeile 2. Punkt 2 und 4 sind dieselbe Änderung.

## 5. Rename wirft die Nummer aus dem Titel

Beobachtung: nach dem Umbenennen ist `#1` weg. Genau die Nummer soll erhalten bleiben.

Beweis aus Pauls Workspace (`~/runtime-EclipseApplication/.metadata/.plugins/org.sterl.llmpeon/state`):
`lane.properties` im State-Root enthält `title=asdasd` — die Nummer ist nirgends mehr sichtbar.

Naht: `ChatTabbedPane.renameTab():229` `tab.item.setText(name)` — der Titel wird **ersetzt**, das
`#n` verschwindet. Beim Restore (`addLegacyTab():148`, `restoreExistingLanes():156`) wird nur die
gelabelte Titelform gelesen, dasselbe Bild.

SOLL: neue Regel R-TABS-9 — Titel ist immer `#<n> <label>`, ohne Label nur `#<n>`. Das gespeicherte
Label bleibt unverändert die Nummer-freie Zeichenkette (kein Datenmigrieren), die Anzeige setzt sich
zusammen. Format-Vorschlag von Jon, noch nicht von Paul bestätigt.

## 6. MCP-Fehler kommen doppelt

Frage von Paul: teilen sich die Tabs nicht einen MCP-Server-Stack? — **Nein.**

Belegt: jeder Tab besitzt seinen eigenen `PeonAiService`, und der besitzt ein eigenes
`McpConnectionService` (`parts/ai/PeonAiService.java:92`, erzeugt im Konstruktor);
`ChatSessionPanel` baut pro Tab einen Service. N Tabs = N Verbindungsätze = N Anlaufversuche =
N Fehlermeldungen derselben Server. Dasselbe gilt für `CodegraphConnectionService`
(`PeonAiService.java:95`): pro Tab ein eigener `codegraph serve`-Prozess auf demselben Projekt.

Das ist der already open Punkt „geteilte MCP-Verbindungen" (R-LANE-4 core, nicht gebaut), jetzt mit
dem sichtbaren Symptom: **doppelte Fehlermeldungen**. Zwei Wege:
1. Verbindungen und Codegraph pro Fenster teilen (R-LANE-4 bauen) — teuer, aber der geplante Weg.
2. Erst die Meldungsentkopplung: ein Fehler pro Server und Fenster, nicht pro Tab — billig,
   Symptom weg, Architektur bleibt offen.
Entscheidung bei Paul (siehe open-points).

## 7. Project Skills werden in der Bar nicht angezeigt

Frage von Paul, ob der zweite Tab gar nicht „projecten" kann — **Vermutung falsifiziert**, der Tab
kann das. Er zeigt es nur nicht.

Belegt: `PeonAiService.setProject():388-392` setzt das Projekt-Skill-Verzeichnis **vor** dem
`changed`-Check, der Skill-Load passiert also in jedem Tab. Was fehlt, ist die Anzeige:
`ChatSessionPanel.applyTextSelection():303-311` ruft `refreshStatusLine()` nur `if (changed)` —
und `changed` ist wegen des geteilten Kontextes nur beim ersten Tab true. Der Skill-Button bleibt
auf `0 skills` stehen, obwohl geladen ist.

SOLL: Teil von R-TABS-11 — Anzeige und Bindung pro Tab, der geteilte Kontext darf die Wirkung
eines Tabs nicht löschen. identische Wurzel wie Punkt 3.

## 8. `Widget is disposed` beim Beenden der Workbench

Stack: `ChatTabbedPane.dispose(ChatTabbedPane.java:244)` → `CTabItem.setControl(null)` auf einem
bereits disposeden Item; Auslöser `PartRenderingEngine.safeRemoveGui` beim Schließen des Fensters
(`AIChatView.dispose():95`). Vollständiger Trace in
`peon-plan/old-design-multiple-tabs-paul-and-jon.md:2-127`.

Ursache: das Fenster entsorgt den `CTabFolder` (und damit seine Items) **vor** `@PreDestroy`. Beim
aktiven Schließen eines einzelnen Tabs funktioniert dieselbe Reihenfolge (`closeTab():215-216`),
nur der View-teardown-Pfad trifft ein Already-disposed-Item.

SOLL: R-TABS-4 bekommt dazu einen Failure-Fall (UC-TABS-12): View schließen mit offenen Tabs darf
keinen Eintrag im Error-Log hinterlassen. Fix-Richtung: `isDisposed`-Guards im Teardown, nicht
wegschlucken — der Fehler zeigt eine echte Reihenfolge-Frage, kein Logging-Pflaster.

## Was noch auffiel (nicht gemeldet, aber real)

- **Ein leerer Tab überlebt keinen Neustart.** Restore (`LaneStore.existingLanes`) findet nur
  nummerierte Verzeichnisse, und ein Verzeichnis entsteht erst mit der ersten persistierten
  Nachricht. Ein frisch geöffneteter Tab ohne Conversation ist nach View-Schließen weg. Entscheiden
  in open-points: Verzeichnis bei Anlage anlegen, oder „leere Tabs werden nicht wiederhergestellt"
  als SOLL festhalten.
- **Punkt 3 und 7 sind eine Architektur-Frage, nicht zwei Bugs**: ein geteilter `UserContext` und
  N Dienste, deren Nebenwirkungen an `changed` hängen. Derselbe Fehlertyp wie der doppelte
  Memory-Store (ADR-0087) — Zustand geteilt, Wirkung pro Kopie. Wer die Projektbindung besitzt,
  gehört ins Architektur-Doc, bevor Fixes geplant werden.

## Reihenfolge-Vorschlag für die Abarbeitung

1. Grünfärbung main (der Branch tut das schon) — sonst ist jede Aussage über CI wertlos.
2. R-TABS-11 als ein Inkrement (3 + 7): eine Wurzel, ein Test, ein Nachweis.
3. Teardown-Fehler (8), weil er bei jedem Beenden im Log steht.
4. R-TABS-9 (5) — Anzeige, kleiner Schnitt, sofort sichtbarer Nutzen.
5. Toolbar-Umbau (2 + 4) zusammen; Token-Hintergrund (1) am selben Tag, weil derselbe Header-Block.
6. MCP-Fragen (6) erst nach Pauls Entscheidung — nicht im Vorbeigehen entscheiden.
