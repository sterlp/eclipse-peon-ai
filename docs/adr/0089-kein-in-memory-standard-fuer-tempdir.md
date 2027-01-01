# 0089 — Kein In-Memory-Standard für `@TempDir`: gemessen 0 Gewinn

Status: Accepted (2027-01-01, Paul + Jon nach Messung)

Context: Paul wollte die Test-Fixtures von der echten Platte weg („Windows mag es gar nicht, wenn man
viele kleine Dateien anlegt und gleich wieder löscht", dazu die Suite-Zeit). Jimfs 1.3.2 war bereits
test-scope im Core, 15 Klassen liefen schon darüber, und JUnit 5.14.4 kennt
`@TempDir(factory = …)` mit der globalen Voreinstellung `junit.jupiter.tempdir.factory.default` — der
Wechsel war eine Fabrik plus eine Property.

Decision: Kein globaler Standard. Gemessen auf derselben Maschine, je zweimal direkt hintereinander:
Core-Suite mit echten Verzeichnissen 26 s, mit Jimfs als Standard 26 s — 0 Gewinn. Dagegen 14 Klassen mit
117 roten Tests (7 Tests: echtes Dateisystem ist Prüfobjekt; 31 Tests: Kindprozess; 79 Tests: der Pfad wird
als Text übergeben und intern neu geparst). Behalten ist nur der Nachweis der Naht selbst
(`MemoryPathSeamTest`: `ProviderMismatchException` beim `resolve` über Provider hinweg).

**WEIL** ein Ersatz sich bezahlt machen muss (SEAI Kap. 13: „if the speedup from a fake doesn't outweigh the
work it would take to create and maintain the fake, it would be better to stick with using the real
implementation") — und hier war der Speedup null.

Consequences: Die sechs Stellen, an denen ein Pfad als Text übergeben und intern geparst wird, sind die
Werkzeug-Verträge selbst (`FileUtils.resolve`, `DiskFileWriteTool.setWorkingDir`, `DocsLinterTool.resolveRoot`,
`DefaultCodegraphProbe`, `ShellTool`, `WebGetTool`); sie bleiben, ein Ersatz-Dateisystem deckt die
Werkzeug-Familie damit grundsätzlich nicht ab. Der gefährlichste Ausfall war nicht das rote Urteil, sondern
der lautlose Skip: eine Given-Schranke auf die `posix`-View übersprang zwei Rechte-Tests, die Suite blieb
grün und die Abdeckung war weg — jeder Ersatz-Default braucht einen Zählvergleich der Skips. Regel und
Messwert stehen in skill `test-seams-and-timeouts`. Wiederaufnehmen nur mit einem gemessenen Gewinn.
