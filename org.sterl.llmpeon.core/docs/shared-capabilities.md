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

Drei Präzisierungen des Vertrags (30.12., Randfälle aus `peon-plan/shared-functions-sweep.md` §10):
Vorfahren eines gemeldeten Eintrags werden nicht zusätzlich gemeldet, sie bleiben nur wegen ihm
stehen — nur deshalb bedeutet „leer" wirklich „alles weg". Ein Symlink wird als Link gelöscht, seinem
Ziel folgt der Lauf nie, sonst löscht die Fähigkeit Dateien außerhalb des genannten Baums und ein
Link zurück in den Baum macht den Lauf zur Schleife. Auf Dateisystemen mit Read-only-Bit wird es an
dem einen Eintrag gesenkt und der Versuch einmal wiederholt; Rechte eines Eltern-Verzeichnisses werden
nie angefasst. Ist der Walk selbst nicht möglich (Wurzel nicht lesbar), war die Reihenfolge
„sammeln, dann löschen" noch gar nicht begonnen: es wurde nichts gelöscht, also wirft die Fähigkeit,
statt eine Teilmeldung zu erfinden — das Werkzeug zeigt diesen Fall als Fehler, nie als „Deleted".

Kopien gibt es mehrere, Bedeutungen drei — und das ist der eigentliche Schaden:
* `ChatTabbedPane.deleteRecursively()` (Plugin) — meldet jeden Rest einzeln ins Platform-Log.
* `diskDeleteFile` (Core-Werkzeug) — verschluckt den Einzelfehler kommentarlos und meldet danach
  trotzdem „Deleted: <pfad>".
* Test-Helfer — mehrere Kopien desselben Reverse-Order-Walks (`CodegraphTestDoubles`,
  `NestedProjectFixture`, `LaneStoreTest`, `SkillServiceTest`), die werfen.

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
Local History, Fortschritts-Monitor — andere API, anderer Besitz). Kein Walk, aber derselbe
schluckende Aufsatz: er wiederholt sich an mehreren Einzeldatei-Löschungen
(`FileAgentHistoryStore`, `PlanFiles`, `FileLlmConfigStore`, `LaneStore`) — für sie gilt die
No-op-Klausel oben, eine zweite Implementierung brauchen sie nicht.

## Die Liste (Anfang, wächst beim Bedarf)

| Fähigkeit | Klasse | Stand |
|---|---|---|
| Rekursiv löschen mit Restmeldung | `shared.FileUtils` (geplant, R-SH-2) | ❌ — siehe R-SH-2 |
| Relativen Pfad auflösen (mit Bezug auf eine Basis) | `shared.FileUtils.resolve` | ✅ gebaut, enthält heute einen Existenztest — Vergleichbarkeit ist eine eigene Fähigkeit |
| Pfad vergleichbar machen (absolut und normalisiert, ohne I/O) | `shared.FileUtils` (geplant) | ❌ — löst je Aufrufer unterschiedlich auf |
| Datei kopieren | `shared.FileUtils` | ✅ gebaut |
| Ganzen Datei-Text lesen oder schreiben | `shared.FileUtils.readString` / `writeString` | ✅ gebaut, wird umgangen: mehrere Stellen entscheiden selbst über Encoding und fehlende Datei |
| Datei-Text über die Workspace-API (Ressource, Monitor, Team-Provider) | Plugin `parts/shared/IoUtils` | ✅ gebaut — eigene Fähigkeit, nicht mit der Disk-Fähigkeit verwechseln |
| Inhalt atomar ersetzen (temp + Move) | `shared.FileUtils` (geplant) | ❌ — drei Kopien mit drei Fallback-Semantiken; Dateirechte bleiben beim Aufrufer |
| Zeilen lesen und formatieren | `shared.FileLines` | ✅ gebaut |
| Zeilentrenner einer Datei bestimmen und halten | `shared.LineSeparatorUtil` | ✅ gebaut, wird daneben als `lineSeparator()` wiederholt |
| Suche (regex wörtlich, Cap Disclosure) | `shared.SearchQuery` | ✅ gebaut |
| Namen-Matching (Wildcard) — eine Regel für Suchen und Erlauben | `shared.StringMatcher` und `shared.RegexUtils` | ❌ zwei Regeln im selben Package: `?` wirkt nur in der Suche, `*` über `/` nur in der Allowlist |
| Dateitypen-Whitelist | `shared.TextFileTypes` | ✅ gebaut |
| Log-Auszug | `shared.LogExcerpt` | ✅ gebaut |
| Größenangabe | `shared.FileUtils.sizeLabel` | ✅ gebaut, MB-Zweig fehlt — `PictureFile` baut ihn daneben |
| RAM-Cache mit Cap | `shared.BoundedLruCache` | ✅ gebaut, [bounded-caches.md](bounded-caches.md) R-BC-1 |
| Dauer lesbar formatieren (mit Stunden) | `shared.StringUtil.humanElapsed` | ❌ — drei Formate; ohne Stunden-Zweig existiert die Kopie in `LiveStatus` |
| Dauer-/Zeit-Suffix am Tool-Output | `shared.CallStats` | ✅ gebaut, [tool-time-disclosure.md](tool-time-disclosure.md) R-TD-6 |

Die ✅-Zeilen sind der Beleg, dass das Muster trägt — es fehlt nicht das Verfahren, es fehlt
der Eintrag.

Nachweis bei „RAM-Cache mit Cap": Ausnahme ist nur, was nachweislich einen endlichen Schlüsselraum
hat und das in der Javadoc sagt. Vier Maps arbeiten als Cache; eine erfüllt die Ausnahme und sagt es,
drei wachsen ungecappt. Beim nächsten Kontakt an einer dieser Klassen wird gecapt.

## Offene Punkte

- 🔒 Ziehen wir die Test-Cleanup-Helfer in dasselbe `FileUtils` oder in einen Test-Support?
  Entscheidung (Jon, 2026-12-30): Produktion und Test nutzen dieselbe Fähigkeit — der Test behält nur
  seine `assertTrue(remaining.isEmpty())`-Form. Eine zweite Löschimplementierung im Test-Support wäre
  genau der Fehler, den dieses Doc abschafft.
- ❓ Welche Wildcard-Regel gilt am Ende für Suchen und Erlauben gemeinsam? Die Suche darf mehr
  finden (`?`, Muster ohne Wildcard als „enthält"), die Allowlist darf nie weiter greifen als heute —
  eine gemeinsame Regel braucht deshalb zwei klar benannte Modi, keinen Durchschnitt. owner: Jon.
