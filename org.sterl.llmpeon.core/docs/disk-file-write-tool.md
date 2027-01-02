# Disk File Write Tool

## Goal

Provide file write/edit operations on the real filesystem, scoped to a configurable working directory. Disabled by default in the global config — only enabled for agents that need real filesystem access (e.g. scaffold agent for `.peon` config).

## Package & Class

- **Package**: `org.sterl.llmpeon.tool.tools`
- **Class**: `DiskFileWriteTool extends AbstractTool`
- **Constructor**: `DiskFileWriteTool(Path workingDir)` — resolves and normalizes the working directory
- **isEditTool()**: `true`

## Tools

### `diskWriteFile(filePath, content)`
Write or overwrite a file. Creates parent directories. Returns "Created" or "Updated" — **with the absolute path** (workingDir resolved).

### Erfolgsmeldung: der Pfad nur, wo er abweicht ✅ done (02.01., E5 neu gefasst 01.01.)

Ein schreibendes disk*-Werkzeug, dessen Meldung sonst nichts sagt, nennt den aufgelösten absoluten Pfad
genau dann, wenn die Auflösung von der Eingabe des Modells abweicht; sonst bleibt es beim kurzen
Erfolgswort. Wem die Meldung eine Änderung nennt — `diskEditFile` mit seinem Zähler, `diskCopyFile` und
`diskRenameResource` mit `src -> dst` — behält sie; der Pfad kommt dort nur hinzu, wenn die Auflösung
abwich. (Vorher: jede Erfolgsmeldung mit absolutem Pfad, E5 ✅ 2026-09-06 — ersetzt, nicht ergänzt.)

WEIL (Paul 01.01.): „ja aber nur wenn diese != der eingabe vom model ist". Der Pfad ist ein Signal, kein
Protokoll: wer ohnehin absolut aufruft, lernt aus seiner eigenen Zeile nichts; wer relativ aufruft, sieht
in einem Wort, wo er gelandet ist. Die Änderungsmeldung ist kein Pfad-Protokoll, sondern die Antwort auf
die Frage, was die Änderung getan hat — sie zu streichen wäre ein Verlust, den der Satz nie wollte
(Paul 01.01., nach dem Review beschlossen).

Das kurze Erfolgswort ist eine Konstante. Ein Werkzeug ohne eigenen Rückgabewert antwortet dem Modell
genau mit diesem einen Wort (langchain4j `DefaultToolExecutor` bei einer `void`-Methode; ein `null` in der
Rückgabe wird ebenfalls zu Text). Deshalb wird das Wort nicht mehr handgeschrieben, und niemand stellt
eine Methode achtlos auf `void` um.

**BDD:**

```gherkin
Given die Arbeitsbasis "/ws/projekt"
When diskWriteFile mit dem bereits absoluten Pfad "/ws/projekt/a.txt" gelingt
Then bleibt die Antwort beim kurzen Erfolgswort

Given dieselbe Arbeitsbasis
When diskWriteFile mit dem relativen Pfad "sub/b.txt" gelingt
Then nennt die Antwort "/ws/projekt/sub/b.txt"
```

### `diskDeleteFile(filePath)`
Delete a file or directory **recursively**. Works on both files and non-empty directories.

Die Löschung nutzt die eine Fähigkeit `shared.FileUtils.deleteRecursively`
([shared-capabilities.md](shared-capabilities.md) R-SH-2) und bricht beim ersten Eintrag ab, der nicht zu
löschen ist. Ihre Ausgabe nennt die Zahl der gelöschten und der gefundenen Einträge, den blockierenden
Pfad und den Grund — nie das Wort `Deleted`, während Einträge stehen, denn das Modell handelt nach diesem
Wort. Ist der Grund behoben, ist der erneute Aufruf der vorgesehene Weg. War der Baum nicht lesbar, nennt
sie den Grund ohne Zahl: was nicht aufgezählt wurde, wird nicht beziffert.

Vor dem ersten Löschschritt steht die Untergrenze: Was die Arbeitsbasis enthält oder selbst ist, wird
abgelehnt, `.` und `..` zählt das Werkzeug vorher auf (R-SH-4). Ein Link ist ein Eintrag seines eigenen
Baums — er wird gelöscht, sein Ziel bleibt, und ein Link ins Leere ist kein fehlender Eintrag (R-SH-3).

Eine Absage nennt den aufgelösten Pfad und die Basis, in der gesucht wurde —
„`<aufgelöst>` not found in `<Basis>`, already deleted or wrong path?" — und sagt, dass nichts gelöscht
wurde. Der Erfolgsmeldung-Absatz oben gilt auch hier: der Pfad erscheint, wo er abweicht.

```gherkin
Given die Arbeitsbasis "/ws/projekt"
When diskDeleteFile "ordner/feHLT.txt" aufruft
Then nennt die Absage "/ws/projekt/ordner/feHLT.txt" als nicht gefunden
  And sie nennt "/ws/projekt" als die Basis
  And es wurde nichts gelöscht
```

### `diskReplaceLines(filePath, line, newContent)`
Replace lines by 1-based line number. Reads entire file, replaces, writes back.

**Out-of-Range → ehrlicher Fehler ❌ specified (2026-09-30, Paul):** eine Zeilennummer jenseits
des Dateiendes wirft einen Fehler mit den Ist-Fakten („file has N lines, requested S-E") — **kein
stiller Clamp auf die letzte Zeile mehr** (eine stale Line-Number ersetzte still die falsche
Zeile); bei Fehler bleibt die Datei **unverändert** (Write erst nach dem Replace).
`line ≤ 0` bleibt dokumentiertes Sentinel = Ganzdatei-Replace (Muster wie `extract`/`insertLines`).
Bewusste Asymmetrie: **Read** (`extract`) clampt by design ([eclipse-read-tools.md](../../org.sterl.llmpeon/docs/eclipse-read-tools.md) R1),
**Write** (`replaceLines`) fehlerhaftet.

**BDD:**
```
GIVEN Datei mit 3 Zeilen
WHEN diskReplaceLines(filePath, 99, "x")
THEN Fehler „file has 3 lines, requested 99-99" (LLM-sichtbares Tool-Result) und Read-back der
     Datei = Original (unverändert)
```

### `diskEditFile(filePath, oldString, newString)`
Replace **all** occurrences of the exact string — Replace-All is deliberate (saves tool rounds).
The tool output reports the number of replacements: `replaced N occurrence(s)`.
`newString = null` deletes the match (`deleted N occurrence(s)`).
Errors if 0 matches. Errors if oldString equals newString.

**✅ fixed (Bug-Hunt #1, 2026-09-04):** Javadoc und Tool-Beschreibung (disk **und** Eclipse) sagten
„first occurrence" — das Tool log über seine eigene Semantik. SOLL (User): Replace-All + Count-Disclosure;
identisch in beiden Tool-Familien (ein Verhalten, eine Implementierung).

### Edit-Guard: `oldString` ist Pflicht-Anker ✅ done (2026-09-19)

`oldString` ist in **allen** Edit-Tools beider Familien (`diskEditFile`, `eclipseEditFile`,
`eclipseUpdateOpenFile`) ein verpflichtender Anker mit Mindestlänge. Der Check läuft **explizit und
up-front** im geteilten `FileUtils.applyEdit` — nicht als Nebeneffekt des Countings:

- `null`, leer oder blank → `IllegalArgumentException`, die die Anforderung nennt
- `trim().length() < 3` → dieselbe `IllegalArgumentException` — **mindestens 3
  nicht-Whitespace-Zeichen**

**WEIL:** Die Korruption vom 2026-09-16 (7,3 Mio. Zeilen) entstand, weil ein leerer `oldString`
still als `""` behandelt wurde — `String.replace("", x)` fügt an jeder Position ein, und der
Marker `replaced 0 occurrence(s)` log über das echte Verhalten (AGENTS.md: ein Tool lügt nie). Ein
Anker unter 3 Zeichen ist fast immer ein Agentenfehler; Mikro-Edits haben Auswege
(`replaceLines`, `insertLines`, `writeFile`). Zwischen „1 Zeichen nach Trim" und „3 Zeichen"
entschied der User bewusst für **eine einfache Schwelle ohne Trim-Sonderfälle** („schwierig" —
Einfachheit schlägt Randfall-Intelligenz).

> **Umsetzung (2026-09-19):** Guard ist jetzt die **erste** Prüflinie in
> `applyEdit` mit der exakten BDD-Message; der Count-Schutz bleibt als zweite Schranke.
> Der vorherige IST-Zustand (Schutz nur zufällig via `countOccurrences`) ist damit abgelöst.

**BDD:**
```
GIVEN diskEditFile mit oldString=null oder blank
WHEN der Edit läuft
THEN IllegalArgumentException mit benannter Anforderung („oldString is required, min 3
     non-whitespace chars") — kein stiller ""-Replace

GIVEN diskEditFile mit oldString="}}" (2 Zeichen)
WHEN der Edit läuft
THEN dieselbe IllegalArgumentException — Ausweg: replaceLines/insertLines/writeFile

GIVEN diskEditFile mit gültigem oldString (>= 3 nicht-Whitespace-Zeichen)
WHEN der Edit läuft
THEN Replace-All + Count-Disclosure wie gehabt
```

> **Bewusst KEIN Self-Reference-Guard (2026-09-19, Paul):** Ein `newString`, der den `oldString`
> enthält (`foo()` → `foo(); // erledigt`), ist ein legitimer Edit — ein Guard darauf blockiert den
> Normalfall. Selbstwachstum über Ketten-Edits (`abc` → `abcd` → …, jeder Call wächst um
> `Treffer × Anhang`) ist damit möglich, aber explizite Agenten-Absicht, kein stilles Tool-Versagen;
> der SimpleDiff-Guard fängt die Anzeige-Kippe. Ein fertiger Guard liegt auf
> `bugfix/edit-tool-insert` (`FileUtils.applyEdit`) — nur mergen, falls er doch
> wieder gebraucht wird.

### `diskRenameResource(sourcePath, targetPath)`
Rename or move. Creates target parent directories. Errors if target exists.

### `diskInsertLines(filePath, afterLine, newContent)`
Insert text at a position. `afterLine = null` appends, `0` prepends, `1..n` inserts after that line.

**Anhängen am Dateiende (2026-11-10, Paul):** `afterLine` leer oder hinter der letzten Zeile fügt
hinter der **letzten Inhaltszeile** ein; ein abschließender Zeilenumbruch der Datei bleibt erhalten
(keine Leerzeile dazwischen). Gilt identisch für `eclipseInsertLines` — eine Implementierung
(`FileLines.insertLines`).

```
GIVEN Datei "a\nb\n" (endet mit Zeilenumbruch)
WHEN diskInsertLines(file, null, "x")  — ebenso afterLine = 2 oder 3
THEN Datei = "a\nb\nx\n"
```

## Key Technical Decisions

| Concern | Decision |
|---------|----------|
| **Path resolution** | `FileUtils.resolve(workingDir, path)` — relativ zur Basis des Werkzeugs. Basis ist im Plugin der Workspace-Root, beim Scaffold-Agenten der eingestellte Konfigurationsordner; ein Projekt ist sie nie (dafür gibt es die `eclipse*`-Familie, Auflösungsordnung: R-WN-6 in [workspace-nesting.md](../../org.sterl.llmpeon/docs/workspace-nesting.md)) |
| **File I/O** | Java NIO `Files.*` API — no Eclipse dependencies |
| **Delete** | Shared capability `FileUtils.deleteRecursively` — enumerate first, then delete deepest-first and by path, stop at the first blocker and report path, cause and both counts (R-SH-2) |
| **Monitoring** | `monitor.onFileUpdate(AiFileUpdate)` for tracking changes |
| **WorkingDir** | Set via constructor or `setWorkingDir()` — can change at runtime (scaffold agent reads from config on each call) |

## See Also

- [ADR-0015](../../docs/adr/0015-eclipse-sandbox-boundary.md) — Eclipse VFS as sandbox boundary
- [Eclipse Workspace Write Tool](../../org.sterl.llmpeon/docs/eclipse-workspace-write-file-tool.md) — parallel Eclipse-scoped tool set

