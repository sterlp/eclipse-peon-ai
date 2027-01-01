# Eclipse Workspace Write Tool

## Goal

Provide file write/edit operations within the Eclipse virtual file system, bounded to open Eclipse projects. Always available — no config toggle. Serves as the safe sandbox for AI agents.

## Package & Class

- **Package**: `org.sterl.llmpeon.parts.tools`
- **Class**: `EclipseWorkspaceWriteFileTool extends AbstractEclipseTool`
- **isEditTool()**: `true`
- **currentProject**: optional fallback project for path resolution when the target project cannot be determined

## Tools

### `eclipseWriteFile(filePath, content)`

Schreibt oder überschreibt eine Datei und legt fehlende Elternordner an. Das Zielprojekt kommt aus dem
Pfad, sonst aus `currentProject`.

Ergebnis-Meldung für die ganze Familie: ein schreibendes Werkzeug, dessen Meldung sonst nichts sagt, nennt
den aufgelösten Eclipse-Pfad nur, wenn die Auflösung von der Eingabe abweicht (R-WN-6), sonst das kurze
Erfolgswort — eine Konstante, denn eine `void`-Methode antwortet dem Modell genau mit diesem Wort. Wem die
Meldung eine Änderung nennt — `eclipseEditFile` mit seinem Zähler, `eclipseCopyFile` und
`eclipseRenameResource` mit `src -> dst` — behält sie; der Pfad kommt dort nur hinzu, wenn die Auflösung
abwich (Paul 01.01., nach dem Review beschlossen). Nachzuziehen ❌: `eclipseWriteFile`, `eclipseReplaceLines` und
`eclipseInsertLines` geben heute nichts zurück, das Modell liest das wörtliche `Success` ohne jeden
Hinweis, und `eclipseRefreshProject` tippt das Wort handgeschrieben. Eine Absage wirft jedes
Schreib-Werkzeug der Familie — auch `eclipseDeleteResource`, das einen Text zurückgibt.

### `eclipseDeleteResource(filePath)`

Löscht rekursiv im Workspace über `IResource.delete()` mit `KEEP_HISTORY`, bei Fehlschlag erneut mit
`FORCE`. Das ist nicht die Disk-Fähigkeit — andere API, eigener Besitz
(R-SH-2 in [shared-capabilities.md](../../org.sterl.llmpeon.core/docs/shared-capabilities.md)).

Ihr Ergebnis nennt die Änderung: den aufgelösten Eclipse-Pfad mit `resolved via`, wenn die Auflösung von
der Eingabe abweicht (R-WN-6 in
[workspace-nesting.md](workspace-nesting.md)), sonst das kurze Erfolgswort. Nachzuziehen ❌: bisher
antwortet sie dem Modell nur `Deleted`, der Pfad steht allein im Chat-Protokoll — ein über `src/` in
einem anderen Projekt gelandeter Aufruf bleibt dem Modell unsichtbar.

Die Untergrenze der Disk-Familie (R-SH-4) gilt hier nicht: dieser Familie gehört kein einzelner
Arbeitsordner, ihre Wurzel ist das Projekt selbst. `eclipseDeleteResource("/projekt")` löscht ein offenes
Projekt samt seinem Inhalt; bewusst nicht entschieden, Punkt in
[open-points.md](../../docs/open-points.md).

### `eclipseReplaceLines(filePath, line, newContent)`
Replace lines by 1-based line number. Reads via `IFile.readString()`, replaces, writes back.

**Out-of-Range → ehrlicher Fehler ❌ specified (2026-09-30, Paul):** identisch zu
`diskReplaceLines` ([disk-file-write-tool.md](../../org.sterl.llmpeon.core/docs/disk-file-write-tool.md)) — eine Zeilennummer
jenseits des Dateiendes wirft einen Fehler mit den Ist-Fakten („file has N lines, requested S-E"),
**kein stiller Clamp**, Datei bei Fehler unverändert; `line ≤ 0` = Sentinel Ganzdatei-Replace.
Ein Verhalten, eine Implementierung (`FileLines.replaceLines`).

**BDD:**
```
GIVEN Workspace-Datei mit 5 Zeilen
WHEN eclipseReplaceLines(fileName, 99, "x")
THEN Fehler „file has 5 lines, requested 99-99" und Read-back der Datei = Original (unverändert)
```

### `eclipseEditFile(filePath, oldString, newString)`
Replace **all** occurrences of the exact string — Replace-All + Count-Disclosure, identisch zu
`diskEditFile` (der bisherige Doc-Text „Errors if 0 or >1 matches" war Drift und ist korrigiert).
`newString = null` löscht die Treffer. **Edit-Guard:** `oldString` ist Pflicht-Anker (non-blank,
`trim().length() >= 3`) — siehe [disk-file-write-tool.md](../../org.sterl.llmpeon.core/docs/disk-file-write-tool.md), ein Verhalten,
eine Implementierung (`FileUtils.applyEdit`). Das frühere `oldString == null → ""` entfällt — es
war der Root Cause der Insert-Korruption (2026-09-16).

### `eclipseUpdateOpenFile(oldString, newString)` *(neu dokumentiert — Lücke C2, Review 2026-09-17)*
Edit im **aktuell offenen Editor** über `IDocument` + Save — der einzige Weg in Edge-Cases wie
ABAB (Checkout/Lock). Läuft auf dem UI-Thread, Timeout 2 min, meldet `monitor.onFileUpdate`.
Derselbe **Edit-Guard** wie `eclipseEditFile` — auch hier entfällt das `oldString == null → ""`.
Erfolgsmeldung nennt Pfad + `replaced/deleted N occurrence(s)`; bei Save-Fehler:
`Save failed! Ask user to save editor.`

**Fehler-Transport (✅ done, 2026-10-21, `fix/write-denied-wrapped`):** Das Ergebnis des UI-Thread-Aufrufs wird über den
geteilten Helfer `EclipseUtil.await(...)` entpackt — `ExecutionException`/`CompletionException` werden
auf die echte Ursache zurückgeführt und diese weitergeworfen. „Timeout" nennt nur ein echtes Timeout
(2 min). Eine Validator-Ablehnung (z. B. `Write denied: …`) erreicht das Modell dadurch wörtlich; kein
`java.util.concurrent.ExecutionException` im Tool-Ergebnis. Gleiches gilt in der Read-Familie für
`eclipseReadOpenFile` — Regeln + BDD: [write-path-validator.md](../../org.sterl.llmpeon.core/docs/write-path-validator.md) R5.

### `eclipseRenameResource(sourcePath, targetPath)`
Rename or move within the workspace. Creates target parent folders. Errors if target exists. Uses `IResource.move()` with `KEEP_HISTORY`.

### `eclipseInsertLines(filePath, afterLine, newContent)`
Insert text at a position. `afterLine = null` appends, `0` prepends, `1..n` inserts after that line.
Anhängen am Dateiende behält den abschließenden Zeilenumbruch — Regel + BDD identisch zu
`diskInsertLines` ([disk-file-write-tool.md](../../org.sterl.llmpeon.core/docs/disk-file-write-tool.md)).

## Key Technical Decisions

| Concern | Decision |
|---------|----------|
| **Path resolution** | `EclipseUtil.resolveInEclipse` in der Ordnung von R-WN-6 ([workspace-nesting.md](workspace-nesting.md)); neue Dateien landen im Projekt aus dem Pfad, sonst in `currentProject` |
| **File I/O** | Eclipse `IResource` API — `IFile.readString()`, `IoUtils.writeFile()`, `IResource.delete()`, `IResource.move()` |
| **Delete** | Recursive via `IResource.delete(IResource.KEEP_HISTORY)`, retry with `FORCE` on failure |
| **Progress monitoring** | `IProgressMonitor` from `EclipseAiMonitor` — reports work on each tool call |
| **Derived resources** | `DERIVED_SOURCES` filter (`/target/`, `/bin/`, `.class`, `.git`) — excluded from search results |
| **Monitoring** | `monitor.onFileUpdate(AiFileUpdate)` with old/new content tracking |

## See Also

- [ADR-0015](../../docs/adr/0015-eclipse-sandbox-boundary.md) — Eclipse VFS as sandbox boundary
- [Disk File Write Tool](../../org.sterl.llmpeon.core/docs/disk-file-write-tool.md) — parallel disk-scoped tool set

