---
idPrefix: SH
---
# Shared Capabilities — eine Fähigkeit, eine Implementierung

Technical home: `org.sterl.llmpeon.core` — Package `org.sterl.llmpeon.shared` (die Klassen), dieses Doc
(die Liste der Fähigkeiten).

> Status: ❌ specified (Paul 2026-12-30). Umsetzung nach dem Release des Chat-Tab-Features, auf einem
> eigenen Branch von main. Anlass: `ChatTabbedPane.deleteRecursively()` fiel beim Review der Tabs auf —
> dieselbe Fähigkeit existierte bereits im Core-Werkzeug, mit anderer Semantik.

## Ziel

Bevor ein Helfer für eine Basiscapability geschrieben wird, steht sie hier und hat genau eine
Implementierung im Shared-Package des Core. Zwei Kopien derselben Fähigkeit sind kein Stilproblem,
sondern der gleiche Fehler, den wir in den Tabs zweimal repariert haben: die eine Kopie wird gepflegt,
die andere behält das alte Verhalten — und weil beide grün sind, fällt es niemandem auf.

**WEIL** (Paul 2026-12-30): „ein Eintrag ›schau ins shared Verzeichnis‹ reicht offenbar nicht" — die
Capabilität muss beim Namen genannt sein, sonst sucht niemand.

## Regeln

### R-SH-1 — Die Liste ist die Anlaufstelle, bevor ein Helfer entsteht ❌

Wer eine Basiscapability braucht (Datei-Inhalt, Suche, Pfad-Auflösung, Formatierung, Löschen, Cache),
sucht zuerst in der Liste unten. Fehlt die Fähigkeit, wird sie angelegt: eine Zeile hier, eine
Implementierung im Shared-Package, ein Verbraucher mehr pro Aufrufstelle. Ein zweiter Helfer für eine
bereits gelistete Fähigkeit ist kein Cleanup-Kandidat, sondern ein Befund, der sofort mitgenommen wird.

Gelistet wird die Fähigkeit (fachlich), nicht die Signatur — die Signatur steht im Code und würde
driften. Eine Zeile ist maximal: Fähigkeit · Klasse · Stand.

### R-SH-2 — Rekursives Löschen ist eine Fähigkeit mit einer Semantik ❌

Eine Implementierung im Shared-Package, best effort über den gesamten Walk, und sie nennt, was übrig
geblieben ist: der Rückgabewert sind die Einträge, die nicht gelöscht werden konnten (leer = alles
weg). Der Walk-Handle wird immer geschlossen. `null` und ein fehlender Pfad sind ein No-op, kein
Fehler — der Aufrufer weiß oft nicht, ob es das Verzeichnis je gab.

Drei heutige Kopien, drei verschiedene Bedeutungen, und das ist der eigentliche Schaden:
* `ChatTabbedPane.deleteRecursively()` (Plugin) — meldet jeden Rest einzeln ins Platform-Log.
* `diskDeleteFile` (Core-Werkzeug) — verschluckt den Einzelfehler kommentarlos und meldet danach
  trotzdem „Deleted: <pfad>".
* Test-Helfer (`CodegraphTestDoubles`, `LaneStoreTest`, `AiScaffoldAgentTest`) — werfen.

Der Verbraucher entscheidet über die Meldung, nicht die Fähigkeit: das Werkzeug nennt die Reste in
seiner Ausgabe, ein View-Teardown meldet einmal Zahl und Pfad ins Log, ein Test verlangt „leer".

#### UC-SH-1: Ein teilweiser Löschlauf verschweigt seine Reste nicht

```gherkin
Given ein Verzeichnis mit zwei Dateien, davon eine nicht löschbar
When die Löschfähigkeit aufgerufen wird
Then meldet sie genau diese eine Datei als übrig geblieben
  And die andere Datei ist gelöscht
When das Lösch-Werkzeug denselben Fall abarbeitet
Then nennt seine Ausgabe die übrige Datei statt "Deleted"
```

Der Fixture-Fall muss legal herstellbar sein (nicht löschbar durch Schreibrecht des Eltern-
Verzeichnisses). Ist er im Harness nicht herstellbar, wird die Klausel nicht in einen Test verkleidet,
der unter jeder Mutation grün bleibt — dann meldet der Bau die Grenze.

Nicht gemeinsam, und das ist Absicht: `eclipseDeleteResource` löscht über `IResource` (Workspace,
Local History, Fortschritts-Monitor — andere API, anderer Besitz) und
`FileAgentHistoryStore.deleteIfExists` löscht eine Einzeldatei, ohne Walk.

## Die Liste (Anfang, wächst beim Bedarf)

| Fähigkeit | Klasse | Stand |
|---|---|---|
| Rekursiv löschen mit Restmeldung | `shared.FileUtils` (geplant, R-SH-2) | ❌ — heute drei Kopien, siehe R-SH-2 |
| Pfad auflösen, normalisieren, kopieren | `shared.FileUtils` | ✅ gebaut, neu: als Verbraucher |
| Zeilen lesen und formatieren | `shared.FileLines` | ✅ gebaut |
| Suche (regex wörtlich, Cap Disclosure) | `shared.SearchQuery` | ✅ gebaut |
| Dateitypen-Whitelist | `shared.TextFileTypes` | ✅ gebaut |
| Log-Auszug | `shared.LogExcerpt` | ✅ gebaut |
| Größenangabe | `shared.FileUtils.sizeLabel` | ✅ gebaut |
| RAM-Cache mit Cap | `shared.BoundedLruCache` | ✅ gebaut, [bounded-caches.md](bounded-caches.md) R-BC-1 |
| Dauer-/Zeit-Suffix am Tool-Output | `shared.CallStats` | ✅ gebaut, [tool-time-disclosure.md](tool-time-disclosure.md) R-TD-6 |

Die letzten sechs Zeilen sind der Beleg, dass das Muster trägt — es fehlt nicht das Verfahren, es fehlt
der Eintrag.

## Offene Punkte

- ❓ Ziehen wir die Test-Cleanup-Helfer in dasselbe `FileUtils` oder in einen Test-Support? Jons
  Empfehlung: Produktion und Test nutzen dieselbe Fähigkeit, der Test behält nur seine
  `assertTrue(remaining.isEmpty())`-Form. owner: Jon.
