---
idPrefix: WPV
---
# Write-Path Validator

**2026-09-04 (✅ done):** Pfad-Normalisierung vor Glob-Match (Bug-Hunt #9) — Traversal-Bypass
geschlossen, BDD R1 um Traversal-Fall erweitert.
**2026-09-04 (follow-up #9):** Normalisierung = `\`→`/` **und** `.`/`..`-Auflösung — unbedingt auf
allen Plattformen (Validator vergleicht nur `/`-Glob mit `/`-Pfad), gemischte Separator-Traversals
geschlossen, BDD R1 um Backslash-Fall.

## Purpose

Constrain **where an agent may write** without giving it bespoke, agent-specific file tools. The write
tools (disk + Eclipse workspace) stay shared; each agent contributes a **`WriteValidator`** — the same
way it contributes a tool filter — that vets the raw path the model passes before any write happens.

This is what keeps **Jon** on his own ground — documentation and settings (R8) — while reusing the
normal write tools. It supersedes the "decorator" framing of
[ADR-0022](../../docs/adr/0022-write-path-allowlist-decorator.md): the effect is
identical, but a validator injected at the write tool's path choke-point fits the `@Tool`-reflection
model better than a wrapping decorator.

## How it works

- `WriteValidator` is a tiny interface: `void validate(String path)` — it throws
  `IllegalArgumentException` when the path is not allowed (so the normal `SmartToolExecutor` path turns
  it into an AI-visible tool error **and** an `onProblem` for the user). `WriteValidator.ALLOW_ALL` is
  the no-op default.
- `AllowlistWriteValidator` holds a set of glob patterns, matched against the **normalized path** —
  the model-supplied path with `\` converted to `/` and `.`/`..` segments resolved, unconditionally on
  every platform (the globs are always `/`-based, so only like-with-like matching is meaningful; raw
  matching would allow path traversal, e.g. `docs/../../Foo.java` or `a/docs/..\..\Foo.java`). Globs are translated to regex (`*` → `.*`), compiled **once** and cached in the
  shared `RegexUtils`; `*` spans separators, so `*/docs/*` also covers a file deep below a docs folder.
  The constant `WriteValidator.DOCS` and its **pattern set are R8** — not repeated here.
- `AiAgent.getWriteValidator()` returns `ALLOW_ALL` by default (a `default` method on the `AiAgent`
  interface). Only `AiPoAgent` (Jon) overrides it to `DOCS`. The validator rides on `ToolLoopRequest`,
  set in `AbstractAgent.doCall` alongside the tool filter, so the **shared** write-tool instances stay
  shared (KV-cache safe) and the check is per-agent-per-request.
- The write tools call the validator through the shared helper `AbstractTool.validateWrite(path)`
  (a no-op when there is no request, e.g. direct unit-test calls). `DiskFileWriteTool` calls it once at
  its single choke-point `resolve(String)`; the Eclipse workspace write tool has no single resolve, so
  it calls `validateWrite(path)` at the top of each write method (write/edit/replace/insert/delete, and
  both paths of rename). Read tools are never gated.
- Allowed patterns are also stated in Jon's system prompt so he self-restricts — **der Text kommt aus
  dem Validator** (R6): Wortlaut und Muster liegen in derselben Klasse, und ein **Drift-Test** hält jedes
  Muster der Liste im Text fest — ein Muster, das der Prompt nicht nennt, macht rot. Die Muster selbst
  werden später benutzer-editierbar.
- **Fehler-Transport (R5):** Das Ergebnis eines UI-Thread-Aufrufs wird über den geteilten Helfer
  `EclipseUtil.await(future, timeout, what)` entpackt — `ExecutionException`/`CompletionException`
  werden auf die echte Ursache zurückgeführt und diese wird weitergeworfen. Nur ein echtes
  `TimeoutException` erzeugt den „Timeout"-Text; `InterruptedException` setzt das Interrupt-Flag.
  Zweite Verteidigungslinie: `SmartToolExecutor` behandelt ein `IllegalArgumentException` **an
  beliebiger Stelle** der Cause-Kette als Tool-Error.

**Dynamische Roots (✅ 2026-09-08, erweitert 2026-10-23 — [project-skills.md](project-skills.md) R10/R17 +
[ADR-0043](../../docs/adr/0043-scaffold-write-validator.md)):** der Scaffold-Agent bekommt als zweiter
Validator-Nutzer **dynamische Roots** (Supplier auf `configDir` + `~/.agents/skills` + `.agents/skills` der
offenen Projekte — zur Call-Zeit aufgelöst), kein statisches Glob-Set. `AllowlistWriteValidator` wird dafür
erweitert (statische Globs von Jon bleiben davon unberührt). Wiring-Nachweis an der Composition Root:
`PeonAiServiceTest.scaffoldWriteValidator_acceptsHomeUserAgentsRoot` (User-Root + Projekt-Root akzeptiert,
fremde Home-Pfade abgelehnt — Mutations-Nachweis `roots.add(agentsSkillsDir)`).

## Use Case: an agent may only write where its validator allows

### R1 — Write tools consult the request's validator before every write

* GIVEN an agent whose `getWriteValidator()` returns `DOCS` (scope: R8)
  WHEN the model calls a write tool with path `docs/feature-x.md`
  THEN the write succeeds.
* GIVEN the same agent
  WHEN the model calls a write tool with path `src/main/java/Foo.java`
  THEN `validate` throws, no file is written, the model receives the rejection as a tool error, and the
  user sees it via `onProblem`.
* GIVEN the same agent
  WHEN the model calls a write tool with path `a/docs/../../Foo.java`
  THEN `validate` throws — the path is normalized before glob matching
  (`a/docs/../../Foo.java` → `Foo.java`), so traversal cannot bypass the allowlist
  (Bug-Hunt #9, 2026-09-04).
* GIVEN the same agent
  WHEN the model calls a write tool with path `a/docs/..\..\Foo.java` (mixed separators)
  THEN `validate` throws — backslashes are normalized to `/` before segment resolution
  (`a/docs/..\..\Foo.java` → `Foo.java`), so mixed-separator traversal cannot bypass the allowlist
  (follow-up to Bug-Hunt #9, 2026-09-04).

**Zu den Fixture-Namen:** ein Traversal-Fall muss ein Ziel nennen, das der Scope ablehnt. Seit R8
wären `secret.txt` oder `.md`-Namen auch nach der Normalisierung erlaubt und der Test wäre grün, ohne
die Normalisierung zu prüfen.

### R2 — Default is allow-all

* GIVEN an agent that does not override `getWriteValidator()` (e.g. Dev)
  WHEN it calls any write tool
  THEN the write proceeds unchanged.

### R3 — Reads are never gated

* GIVEN the `DOCS` validator
  WHEN a read tool reads `src/main/java/Foo.java`
  THEN it succeeds — only tools reporting `isEditTool() == true` are validated.

### R4 — Patterns are compiled once and cached

* GIVEN the `DOCS` validator used across many writes
  WHEN it validates repeatedly
  THEN each glob is compiled to a regex exactly once (cached in `RegexUtils`).

### R5 — Eine Ablehnung erreicht das Modell unverfälscht (✅ done, 2026-10-21, `fix/write-denied-wrapped`)

Ein abgelehnter Write ist eine **erwartete Antwort** an das Modell — kein Fehlerfall und erst recht kein
Timeout. Die Begründung des Validators erreicht den LLM als Tool-Ergebnis **wörtlich**, also auch dann,
wenn sie über Wrapper gelaufen ist (Future/UI-Thread, `ToolExecutionException`, `ExecutionException`).

* GIVEN ein Agent mit `DOCS` (scope: R8)
  WHEN der Editor-Write (`eclipseUpdateOpenFile`) auf `/ui-automate/config.toml` läuft
  THEN lautet das Tool-Ergebnis `Write denied: '/ui-automate/config.toml' is outside this agent's
  allowed paths …`, die Datei ist unverändert, und weder „Timeout" noch
  `java.util.concurrent.ExecutionException` kommen darin vor.
* GIVEN dieselbe Ablehnung, verpackt als `IllegalStateException` → `ExecutionException` →
  `IllegalArgumentException`
  WHEN der Tool-Loop sie ausführt
  THEN erkennt er das `IllegalArgumentException` **irgendwo** in der Cause-Kette als Tool-Error und
  gibt dessen Message zurück — kein generisches `Tool failed - check why`.
* GIVEN der UI-Thread antwortet wirklich nicht innerhalb des Timeouts (2 min)
  WHEN der Tool-Aufruf darauf wartet
  THEN nennt der Fehler das Timeout — „Timeout" wird nur bei einem echten Timeout behauptet.

### R6 — Der Pfad-Scope im Prompt stammt aus dem Validator ✅

Wer den Scope erzwingt, formuliert ihn auch. Sonst sagen Prompt und Prüfung zwei verschiedene Dinge:
die Factory erlaubt den Projekt-Root, der Prompt behauptet „nur `docs/`" — der Agent schränkt sich
selbst dort ein, wo er schreiben dürfte.

`WriteValidator` trägt dafür `String pathScopePrompt()` (Default: leer). `DOCS` liefert den Scope-Text
(`JON_PATH_SCOPE_PROMPT`, Wortlaut zu R8) — **Text und Musterliste liegen in derselben Klasse**, damit
beides zusammen gepflegt wird. `DENY_ALL` sagt „nur lesen", `DynamicRootsWriteValidator`
nennt seine Roots zur Prompt-Zeit aus derselben Quelle wie `validate`. `AiPoAgent.getSystemPrompt()` fügt
**nur noch** `getWriteValidator().pathScopePrompt()` ein.

* GIVEN ein Agent mit `DOCS` WHEN sein System-Prompt gebaut wird THEN enthält er den docs-Text und
  keinen anderen Scope.
* GIVEN ein Muster in `DOCS`, das der Scope-Text nicht nennt WHEN der Drift-Test die Musterliste durchläuft
  THEN wird er rot — die Liste darf nicht wachsen, ohne dass Jon es im Prompt erfährt.
* GIVEN ein Agent mit `DynamicRootsWriteValidator` auf zwei Roots WHEN sein System-Prompt gebaut wird
  THEN nennt er genau diese zwei Roots — Prompt und Prüfung sind derselbe Stand.
* GIVEN ein Agent, dessen Validator keinen Scope formuliert (Default `ALLOW_ALL`) WHEN sein Prompt
  gebaut wird THEN kommt kein Scope-Absatz hinzu — Plugin-Agenten bleiben unverändert.

### R7 — Die Schreibgrenze gilt für den realen Ort, nicht für den Pfadtext ✅ (Paul 2026-11-15)

Ein Schreibziel unter dynamischen Roots ist nur erlaubt, wenn sein **realer** Ort (Symlinks aufgelöst)
unter dem **realen** Ort einer Root liegt. Existiert das Ziel noch nicht, zählt der reale Ort des nächsten
existierenden Vorfahren plus der Rest des Pfads — dasselbe gilt für eine Root, die noch nicht existiert
(z. B. Skills-Ordner vor der ersten Anlage). Ein Link innerhalb einer Root auf ein Ziel innerhalb
bleibt erlaubt. **WEIL** ein geklontes Repo einen Link wie `x -> ~/.ssh` mitbringen kann; die rein
textuelle Prüfung ließ Agenten dann außerhalb von Projekt und TMP schreiben (Plugin und Fabrik).
Bewusst außerhalb: ein Link, der zwischen Prüfung und Schreiben getauscht wird (TOCTOU).

#### UC-WPV-1 — writeThroughSymlinkOutsideRootRejected ✅

```gherkin
Given eine Root "projekt" und ein Ordner "draußen" mit der Datei "secret.txt" und dem Inhalt "alt"
  And "projekt/link" ist ein Verzeichnis-Link auf "draußen"
  And "projekt/datei-link" ist ein Datei-Link auf "draußen/secret.txt"
When der Agent nach "projekt/link/secret.txt", "projekt/link/neu.txt" und "projekt/datei-link" schreibt
Then wird jeder Write als Tool-Fehler abgelehnt
  And "draußen/secret.txt" enthält weiter "alt"
  And in "draußen" entsteht keine neue Datei
```

#### UC-WPV-2 — writeThroughSymlinkInsideRootAllowed ✅

```gherkin
Given eine Root "projekt" mit dem Ordner "projekt/src"
  And "projekt/kurz" ist ein Verzeichnis-Link auf "projekt/src"
When der Agent nach "projekt/kurz/a.txt" schreibt
Then gelingt der Write
  And "projekt/src/a.txt" existiert
```

### R8 — Scope von `DOCS`: Dokumentation überall, Einstellungen an ihrem Ort ✅ (Paul 2026-11-29)

Jon hält Dokumentation und Einstellungen — beides soll er ohne Delegation ändern können, eine
config-Datei per Hand um eine Zeile zu verbessern ist PO-Arbeit, kein Feature-Auftrag. Die Grenze bleibt
**statisch in Java** (ein konfigurierbares Muster-Set ist der bekannte, nächste Ausbauschritt).

| Bereich | Muster | Was |
|---|---|---|
| Doku-Ordner | `*/docs/*` | jede Datei in einem docs-Ordner, jede Endung |
| Prosa | `*.md`, `*.mdx`, `*.txt` | überall im Repo — auch `homepage/**/*.mdx` |
| Agent-Konfiguration | `*/.peon/*`, `*/.agents/*` | Jons eigene Settings, Agenten-Definitionen, Skills, Commands |
| CI | `*/.github/*.yml`, `*/.github/*.yaml` | Workflows |

**Bewusst nicht dabei:** `.properties` und `.yml` außerhalb dieser Ordner. `build.properties`,
`OSGI-INF/l10n/*.properties` und die Dateien unter `releng/` sind Build- und Bundle-Dateien: eine still
überschriebene Build-Datei ist teurer als eine Ablehnung, die Jon aufhalten lässt. **WEIL** Jon diese
Dateien ohnehin nicht schreibt, kostet die Grenze ihn nichts und sichert nur den teuren Fall.

**Wurzellose Pfade zählen wie qualifizierte.** `docs/modell.yml` ist derselbe Bereich wie
`llmpeon-parent/docs/modell.yml` — die Muster müssen beide treffen, weil das Modell beides liefert.
Der Vergleich zieht deshalb vor den normalisierten Pfad eine Wurzel, wenn keine gesetzt ist.
**WEIL** die Alternative ein zusätzlicher Satz Muster wäre, der dasselbe erklärt, und ein still
abgelehnter erlaubter Pfad Jon auf Arbeit schickt, die er erledigen dürfte. Traversal bleibt dabei
ehrlich: `a/docs/../../Foo.java` wird zu `/Foo.java` und bleibt abgelehnt.

Der Prompt-Text (`JON_PATH_SCOPE_PROMPT`) nennt dieselben Bereiche in einem Satz und kommt weiterhin aus
dem Validator selbst (R6).

#### UC-WPV-3 — jonWritesDocsAndSettingsNotBuildFiles ✅

```gherkin
Given der Validator "DOCS"
When er die Pfade "llmpeon-parent/docs/modell.yml", "homepage/src/setup/intro.mdx", "notizen.txt", "/home/x/.peon/commands/build.yml", "llmpeon-parent/.agents/skills/build/SKILL.md" und "llmpeon-parent/.github/workflows/release.yml" prüft
Then werden alle sechs Pfade zugelassen

Given derselbe Validator
When er die Pfade "llmpeon-parent/build.properties", "llmpeon-parent/OSGI-INF/l10n/bundle.properties" und "llmpeon-parent/.github/deploy.sh" prüft
Then wird jeder dieser Pfade abgelehnt
  And die Ablehnung nennt die erlaubten Bereiche
```

#### UC-WPV-4 — jonWritesRootRelativeSettingsToo ❌

```gherkin
Given der Validator "DOCS"
When er die Pfade "docs/modell.yml", ".peon/commands/build.yml", ".agents/skills/build/SKILL.md" und ".github/workflows/ci.yml" prüft
Then werden alle vier Pfade zugelassen

Given derselbe Validator
When er die Pfade "build.properties", ".github/deploy.sh" und "src/main/java/Foo.java" prüft
Then wird jeder dieser Pfade abgelehnt
```

## Notes

- Same mechanism for disk and Eclipse: both validate the **normalized** model-supplied path string, so the
  check is project-agnostic (no `IProject` needed to decide "allowed or not"). Root-based validators
  additionally check the **real** location (R7).
- Glob base nuance (from ADR-0022): matched against the normalized path **with a root ensured** (R8),
  so `*/docs/*` covers `docs` at depth *and* at the repo root; `*` spans separators. Further base
  refinement when the pattern set becomes configurable.
