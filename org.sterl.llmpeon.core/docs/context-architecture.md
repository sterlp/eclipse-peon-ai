# Context Architecture — Static vs Dynamic

**Status:** ✅ done (2026-08-21) · **Datum:** 2026-08-15 · offen: UI-Reporting (❌ specified)

## Purpose

Klare Abgrenzung wie Context in die Agenten geladen wird. Zwei Kategorien, zwei Ziele,
ein einheitlicher Mechanismus: `ContextItem.render()`.

## Two Categories

| | **Static Context** | **Dynamic Context** |
|---|---|---|
| **Wo** | System-Prompt | Chat History (UserMessage) |
| **Wann** | Lazy — beim 1. Turn nach clear/first-call | Lazy — wenn nicht bereits vorhanden (contains-Check) |
| **Ändert sich?** | Nein (nur Env; Rebuild bei clear/compact/config-change, ADR-0031) | Ja (Memory-Snapshot pro Änderung, Command, Skill, Selektion pro Turn) |
| **KV-Cache** | Prefix stabil → Cache-freundlich | Breakt Cache wenn neu |
| **Überlebt Compact?** | Ja (System-Prompt wird rebuild) | Ja — Items per Supplier; One-Time-Orders (kein Item) per Turn-Schnappschuss, nur im laufenden Turn |

## Static Context — System-Prompt

Geladen als `persistentContext: List<ContextItem>` → gerendert in `buildSystemPrompt()`.

| Item | Wer | Quelle |
|------|-----|--------|
| OS/Date-Regeln (Datum + Training-Cutoff-Hinweis, OS, File-Access, User-Language-Fallback) | Alle | `PeonAiService.initStaticContext()` |

**File-Access-Hinweis (2026-11-07, Paul):** der Static Context trägt die Tool-Familien-Schärfe —
Workspace-Dateien **ausschließlich** über `eclipse*`, außerhalb des Workspace **nur** `disk*`
(kein „prefer"-Vorrang mehr, sondern ausschließliche Zuständigkeit); nach einem `disk*`-Write
folgen `eclipseRefreshProject`/`eclipseBuildProject` zum Eclipse-Sync; File-I/O nie über
shell/terminal. Dazu der Training-Cutoff-Hinweis: APIs können sich geändert haben — für
Java-Projekte statt API-Annahmen `readTypeSource` (`EclipseCodeNavigationTool.GET_TYPE_SOURCE`)
nutzen. Implementierung: `StaticContextItem` (Plugin).

**User-Language-Fallback (2026-09-23, Paul):** der Static Context trägt
`user language: <user.language> — respond in the user's language; if unsure or not otherwise
declared, use this one.` Vorrang-Kette: explizite Deklaration (AGENTS.md / AGENTS-\<agent\>.md)
> Sprache der Nutzernachricht > System-Locale. Die Locale ist bewusst **letzte Stufe** (Fallback
für Agenten ohne Userkontakt — Sklaven, Search-Agent — und den ersten Turn), kein Override —
sonst gewinnt die statische Env gegen die eigentliche Chat-Sprache.

**Memory ist NICHT mehr hier** (Revision 2026-08-23, ADR-0032): der statische Snapshot wurde
entfernt — seit dem dynamischen Turn-Item war er reine Duplikation. Static Context = nur noch Env.

**Lazy-Verhalten:** `systemMessage = null` → nächster `call()` baut System-Prompt neu.
Rebuild-Trigger: `clear()`, `compressContext()`, `setStaticContext()`, `updateConfig()` (nach
Agent-Refresh) und der `ReloadConfigTool`-Pfad (ADR-0031).
**Dateien gehören NICHT hierher** (SOLL 2026-08-16, ✅ 2026-08-16): alles Datei-basierte wandert in die
Chat History (Dynamic) — veraltet bei Projektwechsel nicht. Das **Workspace-Memory gehört auch nicht
mehr hierher**: ursprünglich als Snapshot gebacken (SOLL 2026-08-21, ADR-0031), mit ADR-0032 erst
zusätzlich dynamisch, seit der Revision 2026-08-23 **nur noch dynamisch** — siehe Abschnitt unten.
Siehe [ADR-0029](../../docs/adr/0029-file-context-in-history.md), [ADR-0031](../../docs/adr/0031-static-context-env-plus-memory.md),
[ADR-0032](../../docs/adr/0032-workspace-memory-dynamic-turn-context.md).

## Workspace-Memory dynamisch im Turn-Context (Revision 2026-08-23, [ADR-0032](../../docs/adr/0032-workspace-memory-dynamic-turn-context.md))

Das Memory lebt **ausschließlich** dynamisch — zuerst als zusätzliches Item neben dem statischen
Snapshot (✅ gebaut 2026-08-23), dann per User-Revision **ohne** den Snapshot (nur noch dynamisch;
Code-Umsetzung durch den User). Ein einmal gesendeter Block bleibt bis zum Compact in der History; ob
ein weiterer folgt, entscheidet allein der dedupKey (R1).

- **R1 (Revision 2027-01-02, Issue #199):** `WorkspaceMemoryTool` ist ein `ContextItem` und rendert den
  aktuellen Memory-Stand. Der dedupKey ist eine mitgeführte **Revision**, nicht der Inhalt:
  `"workspace-memory#" + Revisionszahl`. Die Zahl liegt in derselben Ablage wie die Einträge und steigt
  nur, wenn eine Nummer wandern kann — `memoryAdd`, `memoryRemove`, `memoryReset`; `memoryReplace` lässt
  sie stehen. Der Head des gerenderten Blocks trägt dieselbe Zeichenkette, sonst vergleichen Key und
  Block verschiedene Dinge. Geprüft wird allein gegen den Key
  (`UserMessageBuilder.contextInputs()` → `memory.containsUserMessage(key)`).
  - WEIL: der Agent einen Eintrag nur über seine Nummer adressiert (`memoryRemove`, `memoryReplace`)
    und verschoben wird eine Nummer allein durch strukturelle Änderungen. Eine Pflege ohne
    Nummernwirkung — ein ersetzter Text am gleichen Platz — kostet damit keinen vollen Block mehr;
    bisher stand bei jeder Änderung der komplette Block neu in der History.
  - Die Revision wird gezählt und niemals aus den Einträgen abgeleitet: `memoryRemove` auf Nummer 2 und
    danach `memoryAdd` von etwas anderem ergeben wieder dieselbe Anzahl und denselben ersten Eintrag wie
    vorher, Nummer 2 zeigt aber auf einen anderen Text. Ein abgeleiteter Key fiele in diesem Fall auf den
    alten Block in der History zurück — `containsUserMessage` sucht als Teilzeichenkette — und der Agent
    arbeitete mit einer falschen Nummer weiter. Am Cap (`MAX_ENTRIES`) entfernt `memoryAdd` obendrein
    den ältesten Eintrag: gleiche Anzahl, alle Nummern verrutscht.
  - Bezahlt damit: ein ersetzter Text erreicht einen laufenden Agenten erst mit der nächsten
    Mengenänderung oder einem frischen Start. Verworfen waren der Content-Hash (jede Pflege =
    Vollblock) und ein pro-Agent-Merker, der an einer identischen Agent-Identität auf Injektions- und
    Werkzeugseite gehangen hätte ([ADR-0090](../../docs/adr/0090-memory-block-traegt-gezaehlte-revision.md)).
  - Gilt nur für dieses Plugin-Werkzeug: dem Core-Gedächtnis gehört
    [memory-tool.md](memory-tool.md) R-MEM-4, und das sendet bei jeder Abweichung neu (UC-MEM-3).
- **R2:** Der `turnContextSupplier` (`PeonAiService.get()`) hängt das Item an jeden Turn des
  aktiven Agenten.
- **R3:** Die Sklaven (Plan/Dev) bekommen ihn über den Orders-Supplier des Delegate-Tools
  (`PoDelegateTool`, früher `JonDelegateTool`) als drittes Item (nach Plan + AGENTS.md,
  `BuildPoAgentComponent`) — lazy pro Delegation, das Tool selbst bleibt ihnen entzogen (nur Jon
  schreibt).
- **R4 (Revision 2026-08-23):** ~~`initStaticContext()` bäckt weiterhin Env + initialen Snapshot~~ →
  der statische Snapshot wird **komplett entfernt** (nur noch Env); die Frische kommt ausschließlich
  aus dem Turn-Context. Damit ist der Bug PeonAiService.java:170 adressiert: der Callback-Hack bleibt
  als Re-Bake für neue Custom Agents (Env), verliert aber seine Kritikalität.
- **Nachteil bewusst akzeptiert:** mehr Context (Snapshots sammeln sich bis zum Compact); Vorteil:
  neue Einträge erreichen aktive Agenten UND Sub-Agenten ohne Re-Bake/Config-Change. Seit der
  Revision kein Doppel-Anteil mehr: Memory nur 1× im Kontext (Turn-Message), System-Prompt schlanker.
  Seit R1 (2027-01-02) ein zweiter, bewusst akzeptierter Nachteil: ein nur im Text geänderter Eintrag
  erreicht einen laufenden Agenten nicht mehr.

**BDD:**
```
GIVEN das Workspace-Memory enthält Eintrag E1
WHEN ein Turn beginnt
THEN der aktuelle Memory-Snapshot (inkl. E1) ist als ContextItem in dieser Nachricht

GIVEN ein früherer Turn hat einen Memory-Snapshot injiziert
AND Jon hat seitdem Eintrag E2 hinzugefügt
WHEN der nächste Turn beginnt
THEN ein neuer Snapshot inkl. E2 wird injiziert (die Revision ist gestiegen)
AND der alte Snapshot bleibt in der History bis zum Compact

GIVEN ein früherer Turn hat einen Memory-Snapshot mit 12 Einträgen injiziert
AND Jon hat den Text von Eintrag 5 ersetzt, die Anzahl bleibt 12
WHEN der nächste Turn beginnt
THEN wird kein neuer Snapshot injiziert
AND die Nummern des alten Snapshots zeigen weiter auf dieselben Einträge

GIVEN ein früherer Turn hat einen Memory-Snapshot mit den Einträgen A und B injiziert
AND Jon entfernt Nummer 2 und fügt danach Eintrag C hinzu, die Anzahl ist wieder 2
WHEN der nächste Turn beginnt
THEN wird ein neuer Snapshot injiziert, obwohl Anzahl und erster Eintrag gleich sind

GIVEN das Memory ist am Cap und ein Snapshot wurde injiziert
AND memoryAdd entfernt den ältesten Eintrag und hängt einen neuen an, die Anzahl bleibt gleich
WHEN der nächste Turn beginnt
THEN wird ein neuer Snapshot injiziert, obwohl die Anzahl gleich geblieben ist

GIVEN Jon delegiert an Plan (buildWithDev/talkPlan)
WHEN die Orders-Erstnachricht des Slaven gebaut wird
THEN sie enthält Plan-Referenz + AGENTS.md + den aktuellen Memory-Snapshot

GIVEN das Memory ist leer
WHEN ein Turn beginnt
THEN wird kein leeres Memory-Item injiziert
```

## Dynamic Context — Chat History

Geladen als `turnContextSupplier: Supplier<List<ContextItem>>` → injiziert via `restoreTurnContext()`
mit contains-Check (`memory.containsUserMessage(rendered)`).

| Item | Wer | Quelle |
|------|-----|--------|
| Project-Info (Name, Pfad, Natures) | Alle | `turnContextSupplier` |
| Selektierte Datei | Aktiver Agent | `turnContextSupplier` |
| Active Command (`/command`) | Aktiver Agent | One-time via `addOneTimeOrder()` (Core) |
| Active Skill | Aktiver Agent | One-time via `addOneTimeOrder()` (Core) |
| AGENTS.md | Alle | `AgentsMdContextItem.itemsFor(agentName, project)` |
| AGENTS-\<agent\>.md | Alle (falls existiert) | `AgentsMdContextItem.itemsFor(agentName, project)` |
| Workspace-Memory (live, dedupKey = `workspace-memory#` + Anzahl + Fingerabdruck des ersten Eintrags) | Alle inkl. Jons Slaven | `PeonAiService.get()` / `PoDelegateTool`-Orders |
| docs/memory.md | Jon | `EclipseFileContextItem("docs/memory.md")` |
| docs/index.md | Jon | `EclipseFileContextItem("docs/index.md")` |
| Plan-Path (sticky) | Dev Slave | `PoDelegateTool` |
| Handoff-Line (einmalig) | Dev Agent | `PeonAiService.get()` |

**Lazy-Verhalten:** `restoreTurnContext()` läuft bei jedem `doCall()` — Dedup-Check verhindert
Duplikate. File-Items werden **einmal pro vollem Pfad** injiziert: nie bei Datei-Änderung
(Änderungen stehen ohnehin als Tool-Messages in der History), nur bei **anderem Pfad**
(Projektwechsel) oder **nach Compact** (Memory geleert). Fehlende Datei → `null` → übersprungen,
keine Exception, kein Status-Eintrag.
### Turn-Schnappschuss (Paul 2026-12-06) ✅

Eine One-Time-Order (`/command`, Skill) ist **kein Context-Item** (Paul 2026-12-06): kein Dedup,
keine „📋 Loading"-Zeile; Context-Items kommen nach einem Compact ohnehin über den Supplier zurück.
Beim Turn-Start nimmt der Agent die wartenden One-Time-Orders **einmal** als Schnappschuss des Turns
und verbraucht sie dabei. Jedes Compact **innerhalb** dieses Turns (In-Loop- oder Budget-Compact)
fügt den Schnappschuss nach dem Leeren der Memory wieder ein, **vor** dem Compact-Ergebnis — so
regiert ein `/command` oder Skill die ganze Aufgabe, auch über ein Compact hinweg. Neuaufbau nach
einem `compactSession` im Turn:

```
UserMessage    { <One-Time-Order(s) des Turns> · <Context-Items> · <Compact-Ergebnis bzw. handover> }
```

Der `compactSession`-Aufruf und sein Ergebnis stehen nicht in der History ([compact.md](compact.md) R-CC-22).

Danach ist das Modell am Zug. Am Turn-Ende verfällt der Schnappschuss: ein späteres Compact darf die
Order wegfassen, sie kommt nicht wieder. `addOneTimeOrder()` gehört dem Core; Plugin und Fabrik rufen
dieselbe API. Treffen zwei Orders vor dem nächsten Turn-Start ein (z. B. zwei `/`-Befehle während der
Agent arbeitet), gehen beide in denselben Turn (sie verschmelzen). `clear()` verwirft wartende
One-Time-Orders. Wiederhergestellt wird damit das Verhalten bis 2026-08-16 (`standingOrders`-Schnappschuss,
Test `testStandingOrdersSurviveCompaction`), das mit dem Umbau auf den Supplier verloren ging.

```gherkin
Given eine One-Time-Order "review" wartet
When ein Turn startet
  And der Turn im Tool-Loop compactet
Then steht die Order nach dem Compact wieder im Kontext dieses Turns
```

```gherkin
Given ein Turn hat die One-Time-Order "review" verbraucht und ist beendet
When der nächste Turn startet und compactet
Then steht die Order nicht wieder im Kontext
```

```gherkin
Given der Agent arbeitet
  And zwei One-Time-Orders "review" und "plan" kommen an
When der nächste Turn startet
Then stehen beide Orders im Kontext dieses Turns
```

```gherkin
Given eine One-Time-Order "review" wartet
When der Nutzer den Chat leert
Then startet der nächste Turn ohne die Order
```

**Format (2026-08-21, ADR-0031):** Render mit Linenumbers (`FileLines.format`); Dedup-Key =
exakter Header `<pfad>:` + LineSeparator + ` content with line numbers:` — Präfix der injizierten
Message (Dedup-Prinzip von ADR-0029 unverändert).

## Bugfix: "Loading 📋"-Zeilen (2026-08-16, ✅ done)

**Status 2026-08-16:** Alle Items gebaut + Review OK + alle Tests grün + Smoke Test (Paul) ✅:
Header-Vertrag (dedupKey = exakter Header `<pfad>:\n---\n`) in allen File-Items
(Core: DiskFileContextItem; Plugin: EclipseFileContextItem, AgentsMdContextItem),
AGENTS.md + AGENTS-DEV.md beide im Kontext mit je eigener "Loading 📋"-Zeile,
Live-Status nach Compact sauber ausgeblendet.

**Befund:**
- **Sticky Status nach Compact:** der Compress-Pfad hat das Live-Status nie
  ausgeblendet → das letzte `onTool` ("Loading 📋 …") blieb im Live-Status kleben.
  Fix in R2(a). Die "Loading 📋"-Zeile ist bereits eine TOOL-Message im Chat
  (live-Append via `onChatResponse`) — das ist der eine, persistente Kanal.
- **Keine AGENTS-\<agent\>.md-Zeile:** `AgentsMdContextItem` = **ein** Item (Base +
  Agent-Datei joined) mit **Base-Pfad** als Dedup-Key und Label → die Agent-Datei
  hat nie eigene "Loading 📋"-Zeile; ist die Base schon deduppt, wird das ganze
  Item inkl. Agent-Datei übersprungen.

**SOLL:**
- **R1 ✅:** `AgentsMdContextItem` → **zwei** Items (Base `AGENTS.md` +
  `AGENTS-<agent>.md`), je voller Pfad als Dedup-Key + je eigene "Loading 📋"-Zeile.
  Dedup bleibt Memory-Pflicht, greift je Item (ADR-0029: Dedup nach vollem Pfad).
- **R2 ✅:** Regression: (a) nach Compact ist das Live-Status ausgeblendet und die
  "Loading 📋"-Zeilen im Chat sichtbar — `doCompressContext`: `hideLiveStatus()` steht
  **nach** dem Replay-`forEach` (letztes Command des Compact-Pfads, `AIChatView`);
  das TOOL→Live-Mapping in `onChatResponse` bleibt bewusst erhalten (Feature: hebt das
  letzte Tool hervor, während die AI arbeitet); Rest-Race (spät gelieferter
  Monitor-Callback) nur theoretisch — beobachten. (b) je Item (Base + Agent-Datei)
  eine eigene "Loading 📋"-Zeile.

**Gestrichen (YAGNI):** ToSimpleMessage-Voll-Render + onTool-Entfernung — nicht
nötig, die TOOL-Message ist schon der Kanal.

**BDD:**
```
GIVEN ein neuer Chat mit AGENTS.md + AGENTS-DEV.md
WHEN der erste Turn beginnt
THEN je Datei eine "Loading 📋 <voller Pfad>"-Zeile im Chat (Base und Agent-Datei je eine)

GIVEN ein Compact (clear + Re-Injektion + Summary) ist abgeschlossen
WHEN die Compress-Operation fertig ist
THEN das Live-Status ist ausgeblendet
AND die "Loading 📋"-Zeilen sind im Chat sichtbar

GIVEN die Base AGENTS.md ist bereits in der History (Dedup-Treffer)
AND AGENTS-DEV.md noch nicht
WHEN der nächste Turn beginnt
THEN AGENTS-DEV.md wird injiziert (eigener Dedup-Key)
AND ihre "Loading 📋"-Zeile ist sichtbar
```

## UI Reporting (SOLL)

Der Status-Line/Token-Header zeigt, was geladen ist:

```
📋 AGENTS.md ✅ · memory.md ✅ · index.md ✅ · Project: llmpeon-parent
```

Gestrichen/fehlt wenn nicht vorhanden. Token-Zahl neben dem Item für Transparenz.

## Data Flow

```
call()
  → doCall()
      → if (systemMessage == null) buildSystemPrompt()     // Static: lazy rebuild
      → restoreTurnContext()                                // Dynamic: contains-check
      → toolService.executeLoop(...)

compressContext()
  → memory.clear()
  → systemMessage = null                                    // Force static rebuild
  → restoreTurnContext()                                    // Dynamic re-injection
  → memory.add(summary)

updateConfig() / ReloadConfigTool
  → agentService.refresh(dir) / reloadAgents()
  → initStaticContext()                                     // Re-Bake Env+Memory (Cache-Invalidation)
```

## BDD

```
GIVEN ein Agent mit persistentContext [Env, Memory-Snapshot]
AND systemMessage ist null (first call oder nach compact)
WHEN call() aufgerufen
THEN buildSystemPrompt() rendert alle persistentContext Items in den System-Prompt
AND systemMessage wird gecacht (kein erneuter Build im selben Turn)

GIVEN turnContextSupplier liefert [Project-Info]
AND Memory ist leer (first call)
WHEN restoreTurnContext() aufgerufen
THEN Project-Info wird als UserMessage in Memory injiziert

GIVEN turnContextSupplier liefert [Project-Info]
AND Memory enthält bereits Project-Info (contains-Check true)
WHEN restoreTurnContext() aufgerufen
THEN Project-Info wird NICHT erneut injiziert

GIVEN AGENTS.md ist bereits im Chat (Pfad-Dedup)
WHEN die Datei geändert wird (z. B. von Jon)
THEN AGENTS.md wird NICHT erneut injiziert

GIVEN das ausgewählte Projekt wechselt (AGENTS.md hat dann einen anderen vollen Pfad)
WHEN der nächste Turn beginnt
THEN die AGENTS.md des neuen Projekts wird injiziert (anderer Pfad → kein Dup)

GIVEN ein File-ContextItem zeigt auf eine nicht existierende Datei
WHEN restoreTurnContext() aufgerufen
THEN nichts wird injiziert und keine Exception / kein Status-Eintrag
```

## Relationship to Other Docs

- [context-message-concept.md](context-message-concept.md) — technische Implementierung (ContextItem, AbstractAgent)
- [agents-md-support.md](agents-md-support.md) — AGENTS.md File-Resolution (Welcher Name, Fallback)
- [standing-orders-design.md](standing-orders-design.md) — historischer Design (→ wird hier abgelöst für Dynamic Context)

## Offene Punkte

> **Slaves & AGENTS-\<agent\>.md (Namens-Bug) — 🔒 erledigt (2026-10-31):** Der
> `NamedAgent`-Wrapper ist entfernt (Clean Break), Team-Mitglieder sind die Agenten selbst und ihr
> `getName()` ist der Anrede-Name. `AgentsMdContextItem.itemsFor(target.getName(), …)` sucht damit
> direkt `AGENTS-Plan.md` / `AGENTS-Dev.md` / `AGENTS-Review.md` (Case-Varianten inbegriffen,
> gepinnt in `AgentsMdContextItemTest`). `AGENTS-plan.md` / `AGENTS-dev.md` sind Altbestand
> vor ADR-0079.

## Potenzial zum Aufräumen

> **Notiz 2026-08-15:** Die aktuelle Implementierung hat Redundanzen:
> - `PeonAiService`-Konstruktor (~200 Zeilen) verdrahtet alles in einem Rutsch
> - `PeonAiService.get()` (ContextItemProvider) mischt Scaffold-Spezialfall + Default
> - `standing-orders-design.md` beschreibt noch den alten ToolLoopRequest-Flow
> - `setStaticContext()` + `turnContextSupplier` + `PoDelegateTool` supplier überschneiden sich
>
> **Nicht jetzt aufräumen** — nur wenn wir drin sind (siehe [architecture.md](../../docs/architecture.md),
> Extrahieren-Regel >10 lines + testbar).
