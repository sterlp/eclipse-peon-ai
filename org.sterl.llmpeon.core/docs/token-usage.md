# Session Token Usage

## Goal

Show the **cumulative token spend of the whole session** in the top header, left of the tools
(hammer) icon, as `↑ sent  ↓ received`. It counts real LLM usage from *every* model call — the main
tool loop, the search sub-agent and every compaction — so the number reflects true API spend. It is
cross-agent and **never resets** while the chat view is open. Mirrors the `ai-schulung` project's
`↑/↓` readout.

Cross-component extension of [Interaction Design](../../org.sterl.llmpeon/docs/interaction-design.md) (the header lives in that
view). Reuses `StringUtil.toK` for the `k` formatting used by the Compact button.

## Business rules

### R1 — Accumulate real usage per response ✅
Every LLM response adds its usage to the session totals: `sent += inputTokenCount`,
`received += outputTokenCount`. Only real provider usage counts in the header.

**Fallback-Schätzung:** Falls ein Provider keine TokenUsage zurückgibt (z.B. bestimmte Ollama-Modelle),
schätzt `ChatMessageUtil` via `chars / 3` (konservativ für Deutsch; `/4` wäre englischer Richtwert).
Diese Schätzung fließt NICHT in die Header-Totals — sie dient nur der Kontext-Größen-Anzeige am Compact-Button.

- **GIVEN** a turn with several tool-loop iterations **WHEN** each response returns usage
  **THEN** the totals grow by the summed input/output across iterations
  → `tokenStatsAccumulatesAcrossIterations`.
- **GIVEN** a provider returns no token usage **WHEN** the response completes
  **THEN** the totals are unchanged → `tokenStatsIgnoresMissingUsage`.

### R2 — Include sub-agent and compaction usage ✅
Because accumulation happens at the single `StreamingBridge` choke point (see
[ADR 0004](../../docs/adr/0004-session-token-accounting.md)), sub-agent and compaction calls are counted too.

- **GIVEN** the search sub-agent runs **WHEN** it calls the model **THEN** the session totals grow.
- **GIVEN** compaction runs (auto / `compactSession` tool / Compact button) **WHEN** the compressor
  calls the model **THEN** the session totals grow.

### R3 — Never reset within a session ✅
The totals persist for the life of the chat view.

- **GIVEN** totals > 0 **WHEN** the user clicks Clear, runs Compact, or switches the agent
  **THEN** the totals are unchanged.
- A fresh chat view (close/reopen) starts at zero.

### R4 — Header display ✅
The readout is **always visible** (kept simple — no show/hide logic).

- **GIVEN** a fresh session **WHEN** the header renders **THEN** it shows `↑ 0k  ↓ 0k` left of the
  hammer icon.
- **GIVEN** a response arrives with usage **WHEN** the totals change **THEN** the header updates live
  to `↑ <sent>  ↓ <received>` and reflows so the wider text is visible. `received` =
  output/generated tokens.
- **Format (R5a, 2026-10-16, Issue #154; SOLL Paul/Jon):** `StringUtil.toK` formatiert **mit dem
  System-Locale** (`Locale.getDefault()`, nicht mehr hardcoded GERMANY) — jeder User liest seine eigene
  Konvention richtig. Ab **1 Mio** M-Schritt mit **2 Nachkommastellen** (`1,84M`, `33,02M`, Dezimaltrenner
  aus dem Locale) — unter 1 Mio k ohne Dezimalstellen (`131k`, max `999k`; Gruppierung ab k-Werten
  > 999 nie sichtbar). Edge: 999.999.999 → `1.000M` (Round-up über die M-Grenze, gepinnt so).

### R5 — Per-agent stats ❌
Each `AiAgent` owns its own `TokenStats` (its own `sent`/`received`), so a future UI can break spend
down per agent. Foundation for [detached agents](#r7--detached-agents-).

### R6 — Jeder Auftrag an ein Teammitglied endet mit seiner Stats-Zeile ✅ (Paul 2026-12-17)

Gibt ein Teammitglied (Plan, Dev, Review, Search) einen Auftrag zurück, steht am Anfang seines Ergebnisses
**eine** Stats-Zeile. Dieselbe Zeile erscheint im Chat (Plugin und Fabrik), Jon liest sie im Ergebnis:

`<Agent> done <HH:mm> · <Dauer> · context <belegt> (<n>%) · ↑ <gesendet> (cached <gecacht>) · ↓ <empfangen> · <k> compacts`

**WEIL** wir damit die Modelle der Teammitglieder je Aufgabe vergleichen; die Uhrzeit zeigt, wann der Auftrag
fertig war.

* Die Zahlen gelten **nur für diesen einen Auftrag**: alle Modell-Aufrufe des Mitglieds von der Übergabe bis zur
  Rückgabe, inklusive seiner Compacts — auch des Compacts direkt vor dem Auftrag. Nie kumuliert über die Session
  (die Summe bleibt im Header, R1–R4). Ruft das Mitglied selbst Search auf, zählen dessen Token in seiner Zeile mit
  (genau einmal); sein `context` bleibt der eigene.
* `context` = belegter Kontext des Mitglieds bei der Rückgabe, mit Anteil am Fenster. Ist er nur geschätzt
  (Provider ohne Usage), steht `~` davor (`context ~45k (22%)`); ist kein Fenster bekannt (Budget 0), entfällt
  `(<n>%)`.
* Die Dauer misst die Arbeit am Auftrag selbst; ein Compact direkt vor dem Auftrag zählt in Token und Compacts,
  nicht in die Dauer.
* `cached` = vom Provider gemeldete Cache-Treffer (`cachedRead`); meldet er keine, entfällt `(cached …)`.
* `<k> compacts` entfällt bei 0.
* Zahlen im Format von R4 (`toK`, `M` ab 1 Mio), Dauer wie `CallStats` (`3m 28s`), Uhrzeit = Ende des Auftrags.
* Scheitert der Auftrag, trägt die Zeile `failed` statt `done`, Zahlen gleich.

#### Dev meldet seinen Auftrag

```gherkin
Given Dev bekommt um 15:31 einen Auftrag
  And er schickt dafür 1.200.000 Token, davon 900.000 aus dem Cache, und empfängt 30.000
  And er compactet dabei zweimal
  And bei der Rückgabe um 15:34 ist sein Kontext mit 45.000 Token zu 22 % belegt
When Dev nach 3 Minuten 28 Sekunden an Jon zurückgibt
Then beginnt das Ergebnis mit "Dev done 15:34 · 3m 28s · context 45k (22%) · ↑ 1,2M (cached 900k) · ↓ 30k · 2 compacts"
  And der Chat zeigt dieselbe Zeile
```

#### Zweiter Auftrag zählt von vorn

```gherkin
Given Plan hat im ersten Auftrag 500.000 Token gesendet
When Plan einen zweiten Auftrag mit 80.000 gesendeten Token zurückgibt
Then nennt seine Stats-Zeile "↑ 80k"
```

#### Provider ohne Cache, ohne Compact

```gherkin
Given der Provider von Search meldet keine Cache-Treffer
  And Search compactet nicht
When Search nach 12 Sekunden zurückgibt
Then nennt die Stats-Zeile weder "cached" noch "compacts"
```

### R7 — Detached agents ❌
The session totals keep updating while the user switches to a plan/review agent during a running dev
agent (agent dropdown no longer locked). Out of scope now; the design stays compatible.

## Test coverage

R1 (accumulation, real-usage-only) and R2 (via the shared choke point) are covered by
`TokenStatsTest` and `TokenUsageAccumulationTest` (core). R3 (never reset) and R4 (header display)
are SWT/UI behaviours — this repo unit-tests core only, so they are verified by the build + live use,
not an automated test.

## Non-goals

- **Current context size is not duplicated in the header.** It stays on the **Compact button**
  (`used/max`, colored at 70 %/88 %). Context size is per-agent and resets on Clear/Compact, so it is
  deliberately kept separate from the never-reset session `↑/↓`.
