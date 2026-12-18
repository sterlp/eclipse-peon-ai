---
idPrefix: TD
---

# Tool-Time-Disclosure

> **Status:** ✅ done (2026-09-22, Paul)
> **Fachdoc:** dieses Doc   **ADRs:** [ADR-0053](../../docs/adr/0053-call-stats-shared-helper.md)

> **Position (Paul 2026-12-15, gebaut 2026-12-16):** Dauer + Uhrzeit stehen am **Anfang** des Ergebnisses —
> [Tool-Guardrails R-TG-2](tool-guardrails.md): eine Kürzung des Endes nimmt sie nie mit.

**Ziel:** Der LLM sieht bei langlaufenden Tool-Aufrufen **Dauer + Uhrzeit** — er kann
Timeout/Retry skalieren, Hangs einordnen und Tageszeit-Kontext ableiten. Vorbild ist das bestehende
Muster in `PoDelegateTool` („done. Context: … (1m 5s, 14:32)"). Scope-Entscheidung Paul (Option B):
Shell + eclipseRunJavaTests + eclipseBuildProject; abgelehnt für den Rest (siehe [open-points.md](../../docs/open-points.md)).

### R-TD-1 — `CallStats`: ein geteilter Stats-Suffix-Helper ✅

Neuer kleiner Helper im core (`org.sterl.llmpeon.shared`), der aus Start-Zeitpunkt und Uhr die
Suffix-Zeile `(3s)` bzw. `(3s, 14:32)` baut (Dauer via `StringUtil.humanElapsed`, Uhrzeit
`HH:mm` lokal). **Clock injizierbar** (Vorbild `shared.Timer`) für deterministische Tests.
`PoDelegateTool.dispatchStats` (Dauer + HH:mm) migriert darauf — **One behaviour, one
implementation** (AGENTS): das Muster lebt im core, nicht privat in einem Tool. Der
PoDelegate-Output ändert sich dabei **nicht** (Pin).

- GIVEN Dauer 65s WHEN Suffix THEN `(1m 5s)` bzw. `(1m 5s, 14:32)`; GIVEN Clock injiziert THEN
  deterministische Uhrzeit im Suffix.
- *(Automatisiert: `CallStatsTest` + Pin-Test `PoDelegateToolTest` unverändert grün.)*

#### UC-TD-1 — callStatsSuffix ✅
- GIVEN `CallStats` mit injizierter Clock, Lauf von 2.4s WHEN `suffix()` THEN `(2s, 14:32)`-Form
  (humanElapsed + HH:mm); GIVEN ohne Uhrzeit-Variante THEN `(2s)` allein; GIVEN PoDelegate-Dispatch
  THEN Output-Format unverändert (Pin). *(Automatisiert: `CallStatsTest` + `PoDelegateToolTest`
  Format-Pin.)*

### R-TD-2 — `shellRunCommand` meldet Dauer + Uhrzeit ✅

Der Output beginnt mit dem Stats-Suffix `(N, HH:mm)`, danach `cwd`, `Exit code` und die Ausgabe. **Auch im
Failure-/Timeout-Pfad** wird die **gemessene** Dauer gemeldet (nie die konfigurierte
Timeout-Sekundenzahl als Dauer) — ein Timeout ohne echte Messdauer wäre eine Lüge über den
tatsächlichen Verlauf. **Zwei Messpunkte, beide echt (2026-10-19):** das Suffix misst den ganzen
Tool-Call bis zum Return (inkl. Cleanup/Drain), die Timeout-Meldung `Command timed out after Ns`
die Zeit bis das Timeout **feuerte** — sie darf die Cleanup-Zeit nicht mitzählen, sonst meldet das
Tool „4s" bei einem 1s-Timeout ([shell-tool.md](shell-tool.md) R4).

- GIVEN Command läuft 2.4s THEN Output beginnt mit `(2s, <HH:mm>)`; GIVEN Timeout THEN
  ehrlicher Fehler **mit** der gemessenen Dauer, nicht der konfigurierten. *(Automatisiert:
  `ShellToolTest`.)*

#### UC-TD-2 — shellReportsDurationAndTime ✅
- GIVEN Shell-Aufruf (echter kurzer Befehl) WHEN Antwort an LLM THEN erste Zeile enthält
  Dauer + Uhrzeit im R-TD-1-Format; GIVEN Timeout THEN Dauer = gemessen.

### R-TD-3 — `eclipseRunJavaTests` meldet Dauer + Uhrzeit ✅

Der Test-Report (`Test run / Tests / Skipped / Failures`) wird um den Stats-Suffix ergänzt. Auch im
Timeout-Fall (`5 min`-Guard) steht die gemessene Dauer, nicht die konfigurierte Grenze.

- GIVEN Suite-Lauf THEN Report beginnt mit `(N, HH:mm)`. *(Automatisiert: Plugin-Test, Suite-Stub.)*

#### UC-TD-3 — runTestsReportIncludesStats ✅
- GIVEN Testlauf-Antwort WHEN Report gerendert THEN Dauer + Uhrzeit am Anfang; GIVEN Timeout THEN
  gemessene Dauer.

### R-TD-4 — `eclipseBuildProject` meldet Dauer + Uhrzeit ✅

Der Build-Report bekommt denselben Stats-Suffix wie R-TD-3 — identisches Muster, identischer
Helper, keine Sonderlogik.

- GIVEN Build-Aufruf THEN Report beginnt mit `(N, HH:mm)`. *(Automatisiert: Plugin-Test.)*

#### UC-TD-4 — buildReportIncludesStats ✅
- GIVEN Build-Aufruf THEN Report beginnt mit Stats-Suffix; Failure-Pfad inklusive.

### R-TD-5 — ShellTool-onTool-Zeilen tragen Dauer + Uhrzeit ✅ done (2026-10-01, Paul; kein Test — Anzeige-Präzisierung)

Die **3 terminalen onTool-Zeilen** von `shellRunCommand` (finished / timed out / stopped) bekommen
denselben `CallStats.suffix()` **vor** dem R-RS-Chars-Suffix: `… (4s, 19:54) (1234 chars)`. Die
Start-Zeile bleibt ohne Suffix (sofortiges Start-Signal). Im IST trug die Stopped-Zeile die Dauer
noch nicht einmal im Return — die onTool-Zeile schließt diese Lücke für Pauls Log-Sicht.

- GIVEN Shell-Aufruf mit Laufzeit WHEN die onTool-Zeile emittiert THEN sie enthält
  `(Ns, HH:mm)` vor `(N chars)`; GIVEN Timeout/Stopped THEN ebenfalls (gemessene Dauer).
- *(Verifikation: keine automatisierten Tests — Anzeige-Präzisierung, Paul 2026-10-01.)*

### R-TD-6 — Ein Ausgang, ein Suffix ✅

R-TD-2 gilt **für jeden Ausgang** von `shellRunCommand`, nicht nur für Erfolg und Timeout. Auch die
abgelehnte Bestätigung, der IO-Fehler und die Unterbrechung tragen das Suffix.

Damit ein neuer Pfad es nicht wieder vergisst, hängt es **nicht** jeder Rückgabepfad einzeln an: das
Tool hat genau einen Ausgang, der das Suffix anhängt; kein Pfad baut seinen Rückgabetext selbst
zusammen.

Die Messung beginnt **vor** der Bestätigungsabfrage, die Timeout-Meldung („timed out after Ns")
rechnet dagegen ab dem Start der Ausführung — Wartezeit auf die Bestätigung sickert nie in die
genannte Timeout-Frist.

* Die **abgelehnte Bestätigung** zählt mit: auch „ich habe nicht ausgeführt" ist eine Antwort mit
  einer Dauer, und das Modell soll sehen, dass hier keine Zeit verbraucht wurde.
* Der Wortlaut der bestehenden Pfade bleibt **unverändert** — es kommt nur das Suffix hinzu.
* Die **Ausnahme** bei ungültigem Arbeitsverzeichnis ist kein Ausgang im Sinn dieser Regel: das Tool gibt
  nichts zurück, der Fehler erscheint als Tool-Fehler — ohne Suffix, ohne Dauer.
* **Genau ein** Suffix pro Antwort: ein zweites `(Ns, HH:mm)` im Body ist ein Verstoß, auch wenn die
  erste Zeile stimmt.

#### UC-TD-5: Jeder Ausgang trägt Dauer und Uhrzeit ✅

```gherkin
Given ein Shell-Aufruf endet mit einem Fehler, einer Unterbrechung oder einer abgelehnten Bestätigung
When die Antwort an das Modell gebaut wird
Then beginnt sie mit dem Stats-Suffix im Format von R-TD-1
  And die Dauer ist die gemessene, nie eine konfigurierte Zahl
```

## Out of Scope (bewusst, Paul 2026-09-22)

- `webFetchAsMarkdown` (Fetch-Zeit), `memoryAdd/Replace` (Datum), `JavaDebugTool.continue`
  (Dauer+Uhrzeit), searchAgent/compactSession/lint (optional) → eigene kleine Stories, falls
  gewollt — open-points.md. Read/Grep/Write-Familie bleibt ohne Zeitinfo (stateless, Rauschen).
- Kein `(finished …)`-Wortlaut — Suffix-Format ist exakt das PoDelegate-Muster `(N, HH:mm)`.