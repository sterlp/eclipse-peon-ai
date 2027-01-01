---
idPrefix: SH
---
# Shared Capabilities — eine Fähigkeit, eine Implementierung

Technical home: `org.sterl.llmpeon.core` — Package `org.sterl.llmpeon.shared` (die Klassen), dieses Doc
(die Liste der Fähigkeiten).

> Status: teilweise gebaut (01.01.). R-SH-2 ❌ — die Fähigkeit steht im Code, ihr Vertrag ist aber
> überholt: best effort über den gesamten Walk mit Restliste war die erste Fassung, beschlossen ist
> jetzt Abbruch beim ersten Blocker mit Grund. R-SH-1 ❌ — die Liste existiert, wird aber weiter
> umgangen; sie wird nicht per Großputz ✅, sondern Fähigkeit für Fähigkeit. R-SH-3 ❌ und R-SH-4 ❌
> kamen am 01.01. aus Pauls Smoke an den Lösch-Werkzeugen: ein Link ins Leere war unlöschbar, die eigene
> Basis war lösbar.
> Anlass: `ChatTabbedPane.deleteRecursively()` fiel beim Review der Tabs auf — dieselbe Fähigkeit
> existierte bereits im Core-Werkzeug, mit anderer Semantik.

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

### R-SH-2 — Rekursives Löschen bricht beim ersten Blocker ab und nennt ihn ❌

Eine Implementierung im Shared-Package. Sie liefert ein Ergebnis statt zu werfen: die Zahl der
gelöschten Einträge, die Zahl der gefundenen, den Pfad des blockierenden Eintrags und die Cause des
Fehlers. Der Lauf endet an dem ersten Eintrag, der nicht zu löschen ist. Der Walk-Handle wird immer
geschlossen. `null` und ein fehlender Pfad sind ein No-op, kein Fehler — der Aufrufer weiß oft nicht, ob
es das Verzeichnis je gab.

**WEIL** (Paul 01.01.): „warum sollten wir beim Löschen nicht abbrechen nach der ersten Exception? Das
LLM kann ein Retry machen, wenn das Problem behoben ist." Ein benannter Pfad ist eine Behebung, eine
Liste von Blockern ist keine.

Die Gesamtzahl ist ehrlich, weil der Walk vor dem ersten Löschen läuft und deshalb vor dem Abbruch
schon vollständig ist. Ist der Walk selbst nicht möglich, ist nichts gefunden: dann gibt es die Cause,
aber keine behauptete Gesamtzahl — was nicht aufgezählt wurde, wird nicht beziffert.

Ein Eintrag, der beim Löschen schon verschwunden ist, zählt als gelöscht und bricht den Lauf nicht ab.
Der Aufrufer will den Baum los, und ein zweiter Prozess, der ihm zuvorkommt, ist kein Fehler.

Vor dem Abbruch wird bei einer Datei ihr eigenes Read-only-Bit gesenkt und einmal versucht — nur wo es
dieses Bit gibt und nur an der Datei selbst. Ein Verzeichnis, das nur wegen etwas unter ihm stehen
bleibt, und die Rechte eines Eltern-Verzeichnisses werden nie angefasst. Ohne diese Wiederholung würde
auf Windows eine einzige schreibgeschützte Datei den ganzen Baum umwerfen, obwohl wir sie selbst löschen
könnten. Ein Symlink wird als Link gelöscht, seinem Ziel folgt der Lauf nie, sonst löscht die Fähigkeit
Dateien außerhalb des genannten Baums und ein Link zurück in den Baum macht den Lauf zur Schleife.

Der Verbraucher entscheidet über die Meldung, nicht die Fähigkeit:

- Das Lösch-Werkzeug nennt Zahl, Pfad und Grund in seiner Ausgabe. Nie das Wort „Deleted", während
  Einträge stehen — das Modell handelt nach diesem Wort. Der Grund steht dabei, weil der erneute Aufruf
  nach einer Behebung der vorgesehene Weg ist.
- Ein View-Teardown ignoriert das Ergebnis und meldet einmal Zahl und Pfad ins Log. Ein Schließen
  schlägt nie fehl, weil ein Verzeichnis blockiert.
- Test-Aufräumen ignoriert das Ergebnis. Bei einem `@TempDir` meldet JUnit seinen eigenen
  Aufräumfehler; eine handgebautes Verzeichnis wird nicht stumm hingenommen, sondern bleibt im Log.

Nicht als Fähigkeit gemeinsam, und das ist Absicht: Einzeldatei-Löschungen (`FileAgentHistoryStore`,
`PlanFiles`, `FileLlmConfigStore`, `LaneStore`) sind kein Walk — für sie gilt nur die No-op-Klausel, eine
zweite Implementierung brauchen sie nicht. `eclipseDeleteResource` löscht über `IResource` (Workspace,
Local History, Fortschritts-Monitor — andere API, anderer Besitz).

Referenz für die Semantik, nicht als Abhängigkeit: `org.apache.commons.io.FileUtils.deleteDirectory`
(Fehlerliste, Abbruch, Rechte) — commons-io kommt wegen der Ursache selbst nicht ins Bundle: es
verschluckt die erste Exception und eine Fremd-Bundle im p2-Repo ist genau der Issue-#142-Pfad.

#### UC-SH-1: Ein Löschlauf nennt seinen Blocker mit Grund ❌

```gherkin
Given ein Verzeichnis "root" mit zwei Unterordnern "a" und "b" je einer Datei
  And "root" ist gegen Löschen seiner Kinder gesperrt
When die Löschfähigkeit auf "root" aufgerufen wird
Then bricht der Lauf beim ersten Kind ab, das nicht gelöscht werden kann
  And die Dateien in "a" und "b" sind vor dem Abbruch gelöscht
  And das Ergebnis nennt den blockierenden Pfad und die Cause
  And das Ergebnis nennt die Zahl der gelöschten und der gefundenen Einträge
When das Lösch-Werkzeug denselben Fall abarbeitet
Then nennt seine Ausgabe den blockierenden Pfad und den Grund statt "Deleted"
```

Der Fixture-Fall muss legal herstellbar sein: auf POSIX entscheidet das Eltern-Verzeichnis über das
Löschen eines Eintrags, deshalb wird die Sperre an der Wurzel gesetzt — dadurch sind die Blätter weg und
der erste Kind-Ordner ist der Blocker. Auf einem Dateisystem ohne dieses Recht wird der Fall über einen
andern legalen Fehlschlag gebaut oder der Bau meldet die Grenze; eine Klausel, die im Harness nicht
herstellbar ist, wird nicht in einen Test verkleidet, der unter jeder Mutation grün bleibt.

### R-SH-3 — Existenz fragt den Eintrag, nicht das Ziel seines Links ❌

Die Frage „gibt es hier etwas" beantworten Vorprüfung und Fähigkeit mit demselben Link-Verhalten: ohne
dem Link zu folgen. Ein symbolischer Link ist ein Eintrag des Baums, in dem er steht — ein Link ins Leere
ist deshalb kein fehlender Eintrag, sondern ein löschbarer. Folgt die Vorprüfung dem Ziel, meldet das
Werkzeug „not found" für etwas, das dort steht, und das Modell handelt in dem Glauben, es sei schon weg.

Das Löschen selbst bleibt, was R-SH-2 beschreibt: der Link geht, sein Ziel bleibt unangetastet.

WEIL (Paul 01.01., Smoke): die Frage war, ob das so gewollt war — sie war nie entschieden. Entscheiden
heißt hier, die beiden Antworten auf eine zu machen, denn der Fall ist im Normalbetrieb unsichtbar:
ein Link auf ein Ziel, das noch da ist, funktioniert in beiden Fassungen.

#### UC-SH-2: Ein Link ins Leere ist ein Eintrag ❌

```gherkin
Given ein Link "broken-link" zeigt auf einen Pfad, den es nicht gibt
When das Lösch-Werkzeug "broken-link" aufruft
Then meldet es den Erfolg
  And der Link ist nicht mehr da

Given ein Link "auf-eine-datei" zeigt auf eine bestehende Datei
When das Lösch-Werkzeug "auf-eine-datei" aufruft
Then ist der Link nicht mehr da
  And die Datei steht unverändert an ihrem Ort
```

### R-SH-4 — Was die Basis enthält, wird nicht gelöscht ❌

Ein Lösch-Aufruf wird abgelehnt, wenn sein aufgelöster Pfad die Basis des Werkzeugs ist oder ein
Vorfahr davon — damit auch jeder Dateisystem-Root. `.` und `..` werden vor der Prüfung aufgelöst, nie
weitergereicht. Alles außerhalb der Basis ist erlaubt und ist Absicht: die Disk-Werkzeuge erreichen von
Haus aus mehr, als der Workspace gehört, und ein Aufruf auf einen Nachbarn ist eine Entscheidung, kein
Unfall.

Basis ist der Arbeitsordner des Werkzeugs — im Plugin der Workspace-Root, beim Scaffold-Agenten der
eingestellte Konfigurationsordner. Root-Erkennung vergleicht den Wurzel-Teil des Pfads und nicht seinen
Text: `c:` ohne Schrägstrich ist auf Windows kein Root, `c:\` und `d:\` sind es.

Die Ablehnung kommt vor dem ersten Löschschritt, nennt den aufgelösten Pfad und den Grund, und löscht
nichts. Wer die Basis wirklich meint, tut es über die Shell oder von Hand — dieser Weg bleibt offen und
ist der bewusste Ausstieg.

WEIL (Paul 01.01., Variante B): „also wenn die basis drin ist erlauben wir die auch nicht … wichtig ist
nur das wir alles andere erlauben". Der Einwand, der zur Variante führte: `.` ablehnen und den Parent
zulassen schützt die Basis nicht — ein Segment mehr löscht sie samt allem darunter.

Gilt für die Disk-Familie. Die Workspace-Familie hat keine einzelne Basis, ihr gehören die Projekte
selbst; ihre Kante ist eine eigene Entscheidung und steht als offener Punkt.

#### UC-SH-3: Die Basis und alles, was sie enthält, bleiben stehen ❌

```gherkin
Given die Arbeitsbasis "/ws/projekt"
When diskDeleteFile("/ws/projekt")
Then wird die Anfrage mit dem Grund "cannot delete base" abgelehnt
  And es wurde nichts gelöscht

Given die Arbeitsbasis "/ws/projekt"
When diskDeleteFile(".")
Then wird dieselbe Anfrage abgelehnt
  And es wurde nichts gelöscht

Given die Arbeitsbasis "/ws/projekt"
When diskDeleteFile("/ws/projekt/..")
Then wird die Anfrage abgelehnt, weil der aufgelöste Pfad "/ws" die Basis enthält
  And es wurde nichts gelöscht

Given ein Löschpfad, der nach der Auflösung ein Dateisystem-Root ist
When diskDeleteFile("/")
Then wird die Anfrage mit dem Grund "delete root not allowed" abgelehnt
  And es wurde nichts gelöscht

Given die Arbeitsbasis "/ws/projekt" und ein Nachbar-Ordner "/ws/bar"
When diskDeleteFile("/ws/bar")
Then wird "bar" gelöscht
```

## Die Liste (Anfang, wächst beim Bedarf)

| Fähigkeit | Klasse | Stand |
|---|---|---|
| Rekursiv löschen, Abbruch beim Blocker mit Grund | `shared.FileUtils.deleteRecursively` | ❌ gebaut ist die Vorläuferin (best effort, Restliste) — Verbraucher: Lösch-Werkzeug, Tab-Teardown, Test-Aufräumen |
| Relativen Pfad auflösen (mit Bezug auf eine Basis) | `shared.FileUtils.resolve` | ✅ gebaut; der wirkungslose Existenztest in ihr ist weg — er konnte nie anders antworten (bewiesen durch `FileUtilsTest.resolveHandlesAbsoluteAndRelative`) |
| Pfad vergleichbar machen (absolut und normalisiert, ohne I/O) | `shared.FileUtils.deviatesFromRequest` | ❌ gebaut auf `feature/shared-delete-capability`, wartet auf Merge — vergleicht Pfade, nie ihren Text; relativ ist immer eine Abweichung (E5) |
| Ein Löschen vor seiner Basis bewachen (ohne I/O) | `shared.FileUtils.deleteRefusal` | ❌ gebaut auf demselben Branch — erst Wurzel, dann Basis; Verbraucher ist allein `diskDeleteFile` (R-SH-4) |
| Datei kopieren | `shared.FileUtils` | ✅ gebaut |
| Ganzen Datei-Text lesen oder schreiben | `shared.FileUtils.readString` / `writeString` | ✅ gebaut, wird umgangen: mehrere Stellen entscheiden selbst über Encoding und fehlende Datei |
| Datei-Text über die Workspace-API (Ressource, Monitor, Team-Provider) | Plugin `parts/shared/IoUtils` | ✅ gebaut — eigene Fähigkeit, nicht mit der Disk-Fähigkeit verwechseln |
| Inhalt atomar ersetzen (temp + Move) | `shared.FileUtils` (geplant) | ❌ — drei Kopien mit drei Fallback-Semantiken; Dateirechte bleiben beim Aufrufer |
| Zeilen lesen und formatieren | `shared.FileLines` | ✅ gebaut |
| Zeilentrenner einer Datei bestimmen und halten | `shared.LineSeparatorUtil` | ✅ gebaut, wird daneben als `lineSeparator()` wiederholt |
| Suche (regex wörtlich, Cap Disclosure) | `shared.SearchQuery` | ✅ gebaut |
| Namen-Matching (Wildcard) — eine Regel für Suchen und Erlauben | `shared.StringMatcher` und `shared.RegexMatcher` | ❌ zwei Regeln im selben Package: `?` wirkt nur in der Suche, `*` über `/` nur in der Allowlist |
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
  Entscheidung (Jon, 2026-12-30): Produktion und Test nutzen dieselbe Fähigkeit. Eine zweite
  Löschimplementierung im Test-Support wäre genau der Fehler, den dieses Doc abschafft. Präzisiert
  (Paul, 01.01.): der Test ignoriert das Ergebnis, er verlangt nicht mehr „leer".
- ❓ Welche Wildcard-Regel gilt am Ende für Suchen und Erlauben gemeinsam? Die Suche darf mehr
  finden (`?`, Muster ohne Wildcard als „enthält"), die Allowlist darf nie weiter greifen als heute —
  eine gemeinsame Regel braucht deshalb zwei klar benannte Modi, keinen Durchschnitt. owner: Jon.
