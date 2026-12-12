# ADR-0081: Target-Platform 2026-09 (JDT #5188)

**Status:** Accepted (2026-12-11, Paul) · hebt die Target-Wahl aus
[ADR-0044](0044-target-2026-09-dependency-update.md) Addendum 2026-10-06 auf · **ADR-0072**
(p2-Pfad) und die abgesenkten MANIFEST-Floors bleiben gültig.

## Context

`EclipseCodeNavigationToolTest.findReferencesWithoutSourceLine` (UC-OD-14) war rot: eine
Referenzsuche in einem Projekt ohne Source-Zeile wirft in JDT eine NPE
`FieldBinding.getAnnotations() because "field" is null` in `ProblemReporter.previewAPIUsed`.
Ursache ist kein Peon-Bug, sondern upstream
[eclipse-jdt/eclipse.jdt.core#5188](https://github.com/eclipse-jdt/eclipse.jdt.core/issues/5188);
der Fix (PR #5212, merged 2026-07-22) steckt in `jdt.core` 3.47 = Eclipse 2026-09 und wurde nicht
auf ältere Streams zurückgepflegt.

Verworfen: ein eigener Null-Check (die Zeile liegt in einer fremden p2-Binary, die wir nicht
besitzen), ein `Fragment-Host: org.eclipse.jdt.core`-Fork (brächte einen JDT-Interna-Fork in unser
Update-Site) und JDT-Prefs/Compliance im Fixture (die Feature-Extraktion läuft vor der
Severity-Filterung, die Prefs greifen nicht).

Das widerspricht der bisherigen Regel: ADR-0044 hatte das Target 2026-09 → 2025-12 gesenkt, mit dem
Prinzip „gegen die *älteste* unterstützte Platform bauen".

## Entscheidung

* Target-Platform wieder **2026-09** — eine Zeile: `releng/llmpeon-target/llmpeon.target` ist die
  einzige Stelle im Build, die einen Train nennt.
* Die **MANIFEST-Floors bleiben auf 2025-12** (`org.sterl.llmpeon/META-INF/MANIFEST.MF`), ebenso
  `jakarta.annotation` auf `[2.0.0,4.0.0)`. Wir bauen gegen 2026-09, laufen aber weiterhin auf
  2025-12, solange dasresolve trägt.
* User-Doku: **2026-09 ist die unterstützte Version**; ältere Eclipse werden nicht mehr
  gegengeprüft, als einziger gemessener Ausfall bleibt die Referenzsuche (README-Abschnitt
  `Eclipse version`, Homepage `Installation` + `Troubleshooting`).
* Das Update-Site-Verhalten aus #142 bleibt: die Site liefert **keine** Platform-Closure, nur
  Feature + Plugin. Darum brickt ein neues Target die ältere IDE des Nutzers nicht — der alte
  Anlass für das niedrige Target ist weg.

## Consequences

* Das Prinzip „Target = älteste unterstützte Platform" gilt nicht mehr; es gilt nur noch für die
  MANIFEST-Floors. Wer das Target wieder senkt, senkt die Referenzsuche wieder unter einen
  Upstream-Bug.
* Jeder Build (lokal wie CI, `xvfb-run -a mvn -B clean verify`) braucht die 2026-09-Target-Platform;
  in PDE muss sie nach einem IDE-Update neu geladen werden.
* Ein weiterer Target-Sprung prüft erneut: `jakarta.annotation`-Range gegen die simrel,
  JDT-Debug-API-Drift ([ADR-0049](0049-jdt-debug-2026-09-api-drift.md)) und
  `Bundle-ClassPath` ↔ `lib/`-Sync.
* Was auf älteren Eclipse passiert, ist nicht getestet, sondern nur belegt: die Bundles resolve'n.
