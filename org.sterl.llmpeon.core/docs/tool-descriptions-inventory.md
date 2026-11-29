# Tool Descriptions — Inventory & Optimization Plan

**Status:** ✅ **done** — alle `@Tool`-Descriptions der Runde optimiert (Runde 2: kurze Version 10-17 Wörter), `buildWithAgent` → `buildWithDev` rename, static tool-name constants in PoDelegateTool, Test auf structural checks umgestellt. Build grün, verifiziert. **Sync 2026-09-30:** #7/#28 auf den Paul-verbatim-Text aktualisiert (beide Familien identisch), #6/#27 verifiziert (Runde-2-Text ist IST; Out-of-Range-Fehler ändert nur Verhalten, Description bleibt wahr).

## IST

- **43 `@Tool` methods** across 21 tool classes (core + Eclipse plugin)
- Descriptions vary wildly: some 5 words (`"Read file - not eclipse."`), some 3 lines of multi-paragraph text
- No consistency in style (imperative vs descriptive, with/without context hints)
- AskUserTool already optimized — excluded from plan
- Keine zentrale Doku für die LLM-Perspektive (was der Agent "sieht")
- Homepage dokumentiert keine Tools für End-User

## SOLL

Alle `@Tool`-Beschreibungen folgen einem einheitlichen Muster:
- **1 Zeile, imperativ**, 10-25 Wörter
- **Ausnahme Delegation (Paul 2026-11-29 bestätigt):** die `PoDelegateTool`-Familie trägt den
  Delegationsvertrag — was jeder der vier Empfänger schreiben darf, was sticky ist, welcher Verdict
  herauskommt. Das sind 30-50 Wörter pro Tool, bewusst: der Vertrag soll an **einem** Ort stehen,
  nicht im Playbook nachgezählt. Die Wortzahl ist hier nachrangig, die Klarheit zählt. Heute hängt
  `PoDelegateTool` allein an Jon (`BuildPoAgentComponent.java:109`); der verteilte Nutzen greift mit
  Custom Agents (R-LSR-7).
- **Name + Zweck + Schlüssel-Constraint** (was es NICHT ist, wann man es nutzt)
- Tool-Namen: **camelCase mit Familien-/Klassen-Prefix** (`eclipseReadFile`, `diskGrepFiles`,
  `webGet`, `debugJavaSetBreakpoint` …) — [ADR-0054](../../docs/adr/0054-tool-naming-camelcase-family-prefix.md)
- Parameter-Descriptions (`@P`) erhalten kurze kontextreiche Hints

**WEIL:** Konsistente, token-effiziente Descriptions verbessern die Tool-Auswahl des LLM, reduzieren Halluzinationen und sparen ~50-150 Tokens/Tool-Call.

---

## Tool-Inventar mit Bewertung & Empfehlung

### DiskFileReadTool (`org.sterl.llmpeon.tool.tools`)

| # | Method | Current Description | Rating | New Description | Why |
|---|--------|---------------------|--------|-----------------|-----|
| 1 | `diskReadFile` | `"Read file - not eclipse."` | ❌ zu kurz, negativ | `"Read a file from the filesystem. Use filePath relative to working directory or absolute. Pass startLine/endLine (1-based, 0=all) to read partial files."` | Positiv formulieren, Parameter-Kontext hinzufügen |
| 2 | `diskSearchFiles` | `"Search files by name. Use '*' to list all files recursively."` | ⚠️ okay aber unvollständig | `"Find files by name pattern (*, ? wildcards). Searches working directory recursively. Pass limit to cap results (default 50, 0=unlimited)."` | Limit-Parameter erwähnt, Wildcard-Syntax klar |
| 3 | `diskListDirectory` | `"List directory (non-recursive)."` | ⚠️ zu kurz | `"List contents of a directory (non-recursive). Pass empty or '/' for working directory root. Returns [DIR]/[FILE] prefixed paths."` | Output-Format genannt, Default-Verhalten klar |

### DiskFileWriteTool (`org.sterl.llmpeon.tool.tools`)

| # | Method | Current Description | Rating | New Description | Why |
|---|--------|---------------------|--------|-----------------|-----|
| 4 | `diskWriteFile` | `"Write file. Creates parent dirs and overwrites if exists."` | ✅ gut | *(kein Change)* | - |
| 5 | `diskDeleteFile` | `"Delete file or directory recursively."` | ✅ gut | *(kein Change)* | - |
| 6 | `diskReplaceLines` | `"Replace a single line in a file by 1-based line number. newContent may span multiple lines."` | ✅ (aktuell) | *(kein Change)* | Runde 2 ist IST; **Out-of-Range → ehrlicher Fehler** seit 2026-09-30 — nur Verhalten, Description bleibt wahr ([disk-file-write-tool.md](disk-file-write-tool.md)) |
| 7 | `diskEditFile` | ✅ **umgesetzt (Inc 2, 2026-09-30, Paul verbatim):** `"Replace exact, whitespace-sensitive occurrences in a file. oldString must uniquely identify the target in its line context; if it matches multiple locations, all are replaced. Min 3 non-whitespace chars; reports count. newString=null deletes."` | ✅ done | — | Paul-Text 1:1; altes „first occurrence" war Drift (Replace-All seit 2026-09-04); gestrichenes „Error if not found or identical." = bewusste Textentscheidung, Verhalten unverändert (applyEdit-IAEs bestehen) |
| 8 | `diskRenameResource` | `"Rename or move a file or directory. Creates target parent folders."` | ✅ gut | *(kein Change)* | - |
| 9 | `diskInsertLines` | `"Insert text into a file at a specific position. Omit afterLine to append at end. 0 inserts before the first line (prepend). 1..n inserts after that line."` | ✅ gut | *(kein Change)* | - |

### DiskGrepTool (`org.sterl.llmpeon.tool.tools`)

| # | Method | Current Description | Rating | New Description | Why |
|---|--------|---------------------|--------|-----------------|-----|
| 10 | `diskGrepFiles` | `"Search file contents for text (not eclipse)."` | ❌ negativ, zu kurz | `"Search file contents for text or regex pattern. Optionally scope to a subdirectory and file extension (e.g. .java). Returns matching files with occurrence count."` | Regex-Erwähnung, Output-Format, positive Formulierung |

### ShellTool (`org.sterl.llmpeon.tool.tools`)

| # | Method | Current Description | Rating | New Description | Why |
|---|--------|---------------------|--------|-----------------|-----|
| 11 | `readOperationSystemInformation` | `"OS/user info (os.name, user.name, path info etc.)."` | ⚠️ zu unpräzise | `"Read environment information: OS name, Java version, user home, PATH, temp directory. No parameters needed."` | Konkrete Felder genannt, "no parameters" spart Guessing |
| 12 | `shellRunCommand` | `"Run shell command. (mvn, npm etc.) Not for file I/O."` | ⚠️ negativ, Constraint unklar | `"Execute a shell command (mvn, npm, git etc.). Use workingDirectory for disk path, timeout in seconds, maxChars to cap output (default 10000, trimmed head+tail). Not for file operations — use read/write tools instead."` | Parameter-Kontext, Alternative genannt; **2026-10-17:** `tailLines` → `maxChars` ([output-trim-service.md](output-trim-service.md)) |

### WebFetchTool (`org.sterl.llmpeon.tool.web`)

| # | Method | Current Description | Rating | New Description | Why |
|---|--------|---------------------|--------|-----------------|-----|
| 13 | `webFetchAsMarkdown` | `"Fetch a URL as cached text, paginated. HTML is converted to Markdown; any other content type (text/plain, JSON, …) is returned as raw text — the footer names which. startLine/endLine (1-based, 0 = default) page the result; max 500 lines per call, disclosed. HTTP 4xx/5xx: status plus snippet."` | ✅ (aktuell, 2026-10-24, Bug-Triage T-2; zuvor 2026-09-20 Story A inc 3) | *(kein Change)* | Media-Type-Gate + Pfad-Label im Footer (R-WEB-13); sonst Paginierung/Disclosure wie zuvor (R-WEB-1…3) |
| 13a | `webGet` (WebGetTool, neu 2026-09-20, Story A) | *(neu — kein Bestand)* | ✅ | `"Download a URL to a file on disk. Absolute path required; overwrites existing. Returns status, size and path — never the content."` | Inhalt geht auf Disk, nie in den Kontext; Guards wie `diskWriteFile` (QualifiedPath + WriteValidator) |

### WebSearchTool (`org.sterl.llmpeon.tool.web`)

| # | Method | Current Description | Rating | New Description | Why |
|---|--------|---------------------|--------|-----------------|-----|
| 13b | `webSearch` (neu 2026-10-23, Nachtzyklus) | `"Search the web via DuckDuckGo. Returns a numbered hit list (title, URL, snippet) — max 8 results (maxResults overrides, hard max 10), disclosed when capped. Page content is not included: read a hit with webFetchAsMarkdown. Rate-limited: the failure says why; do not retry in the same turn."` | ✅ (aktuell, 2026-10-25: 385→212 Zeichen, Paul — Guidance-Kurzform, Details trägt die Failure-Line R-WEB-14; zuvor 2026-10-24 Bug-Triage T-3) | *(kein Change)* | Caps/Disclosure (R-WEB-10), Rate-Limit-Warnung mit Staffelungsempfehlung (R-WEB-14) |

### CompactSessionTool (`org.sterl.llmpeon.tool.tools`)

| # | Method | Current Description | Rating | New Description | Why |
|---|--------|---------------------|--------|-----------------|-----|
| 14 | `compactSession` | *(3 lines)* | ✅ gut | *(kein Change)* | Multi-line ist hier gerechtfertigt — komplexes Tool mit Batch-Hint |

### SearchAgentTool (`org.sterl.llmpeon.tool.tools`)

| # | Method | Current Description | Rating | New Description | Why |
|---|--------|---------------------|--------|-----------------|-----|
| 15 | `searchAgent` | `"Sub-agent for complex multi-step search/research - to save tokens."` | ✅ gut | *(kein Change)* | - |

### PoDelegateTool (`org.sterl.llmpeon.poagent.tools`)

| # | Method | Current Description | Rating | New Description | Why |
|---|--------|---------------------|--------|-----------------|-----|
| 16 | `talkPlan` | *(1 line, ausführlich)* | ✅ gut | *(kein Change)* | - |
| 17 | `planWithPlanAgent` | *(1 line, ausführlich)* | ✅ gut | *(kein Change)* | - |
| 18 | `askDev` | *(1 line, ausführlich)* | ✅ gut | *(kein Change)* | - |
| 19 | `buildWithDev` | *(1 line, ausführlich)* | ✅ gut | *(kein Change)* | - |

### SkillTool (`org.sterl.llmpeon.tool.tools`)

| # | Method | Current Description | Rating | New Description | Why |
|---|--------|---------------------|--------|-----------------|-----|
| 20 | `skillRead` | `"Load/read an SKILL using its name."` | ⚠️ zu kurz | `"Read a skill's prompt content by name. Returns the skill body or lists available skills if not found. Use skillList first to discover names."` | Fehlerfall + Entdeckungs-Pattern genannt |
| 21 | `skillList` | `"List all active SKILL - use it before complex tasks, to verify if a skill is available."` | ⚠️ "SKILL" großgeschrieben, redundant | `"List all available skills with short descriptions. Call this before complex tasks to discover relevant skills."` | Kleingeschrieben, klarer |
| 22 | `skillReadFile` | `"Read a file from a SKILL directory using its relative path."` | ⚠️ zu kurz | `"Read a specific file from a skill's directory by relative path. Use this for skill assets (templates, configs) beyond the main prompt."` | Use-Case genannt |

### EclipseWorkspaceReadFileTool (`org.sterl.llmpeon.parts.tools`)

| # | Method | Current Description | Rating | New Description | Why |
|---|--------|---------------------|--------|-----------------|-----|
| 23 | `eclipseOpenFileInEditor` | `"Open a workspace file, not directory, in the Eclipse editor to show it to the user e.g. a plan or summary."` | ✅ okay | *(kein Change)* | - |
| 24 | `eclipseReadFile` | `"Read workspace file (e.g. '/Project/src/Foo.java')."` | ⚠️ zu kurz | `"Read a file from the Eclipse workspace. Pass workspace-relative path (e.g. /Project/src/Foo.java). Use startLine/endLine (1-based, 0=all) for partial reads."` | Partial-Read Parameter erwähnt |
| 25 | `eclipseSearchFiles` | `"Find any files workspace-wide by name (*, ? wildcard supported). Default file-path finder."` | ✅ gut | *(kein Change)* | - |
| 26 | `eclipseList` | `"List workspace directory/projects (non-recursive). Empty path lists all projects."` | ✅ gut | *(kein Change)* | - |

### EclipseWorkspaceWriteFileTool (`org.sterl.llmpeon.parts.tools`)

| # | Method | Current Description | Rating | New Description | Why |
|---|--------|---------------------|--------|-----------------|-----|
| 27 | `eclipseReplaceLines` | `"Replace a single line in a workspace file by 1-based line number. newContent may span multiple lines."` | ✅ (aktuell) | *(kein Change)* | Runde 2 ist IST; **Out-of-Range → ehrlicher Fehler** seit 2026-09-30 — nur Verhalten, Description bleibt wahr |
| 28 | `eclipseEditFile` | ✅ **umgesetzt (Inc 2, 2026-09-30, Paul verbatim):** `"Replace exact, whitespace-sensitive occurrences in a file. oldString must uniquely identify the target in its line context; if it matches multiple locations, all are replaced. Min 3 non-whitespace chars; reports count. newString=null deletes."` | ✅ done | — | **identisch zu #7** — „one behaviour, one implementation" auch im Text |
| 29 | `eclipseWriteFile` | `"Write file to workspace. Creates parent dirs and overwrites if exists."` | ✅ gut | *(kein Change)* | - |
| 30 | `eclipseInsertLines` | *(1 line, ausführlich)* | ✅ gut | *(kein Change)* | - |
| 31 | `eclipseRenameResource` | `"Rename or move a workspace file or directory. Creates target parent folders."` | ✅ gut | *(kein Change)* | - |
| 32 | `eclipseDeleteResource` | `"Delete workspace file or directory recursively."` | ✅ gut | *(kein Change)* | - |

### EclipseGrepTool (`org.sterl.llmpeon.parts.tools`)

| # | Method | Current Description | Rating | New Description | Why |
|---|--------|---------------------|--------|-----------------|-----|
| 33 | `eclipseGrepFiles` | `"Search workspace file contents for text."` | ⚠️ zu kurz | `"Search workspace files for text content. Optionally scope to a project/folder path and file extension. Returns matching files with occurrence counts (max 100)."` | Scope, Extension, Limit genannt |

### EclipseCodeNavigationTool (`org.sterl.llmpeon.parts.tools`)

| # | Method | Current Description | Rating | New Description | Why |
|---|--------|---------------------|--------|-----------------|-----|
| 34 | `eclipseFindJavaType` | `"Java: Find Java types by name/wildcard. Searches in workspace, JDK and used JARs. Java type metadata only."` | ✅ gut | *(kein Change)* | - |
| 35 | `eclipseReadTypeSource` | `"Java: Read source or JavaDoc of the type. Covers JDK and used JARs — prefer over decompiling JARs. java.io.File etc."` | ✅ gut | *(kein Change)* | - |
| 36 | `eclipseFindReferences` | `"Java: Find usages of a type, or a method when methodName is set. Best way to find all java class usages."` | ✅ gut | *(kein Change)* | - |
| 37 | `eclipseFindResource` | `"JDT: Find files by name/glob (*, ?), optionally scoped to one project. Workspace-wide or with limit: use searchWorkspaceFiles; for content: grepWorkspaceFiles."` | ⚠️ verwirrend (verweist auf andere Tools mit falschen Namen) | `"Find workspace resources by name pattern (*, ? wildcards), optionally scoped to a project. Returns full paths. For workspace-wide search with limit: use eclipseSearchFiles; for content: eclipseGrepFiles."` | Tool-Namen korrigieren (eclipseSearchFiles/eclipseGrepFiles) |

### EclipseBuildTool (`org.sterl.llmpeon.parts.tools`)

| # | Method | Current Description | Rating | New Description | Why |
|---|--------|---------------------|--------|-----------------|-----|
| 38 | `eclipseListAllOpenProjects` | `"List open workspace projects with their eclipse paths, disk paths, and natures."` | ✅ gut | *(kein Change)* | - |
| 39 | `eclipseReadProjectProblems` | `"List compile errors and warnings for a project. Optional: files (comma-separated) and severity (ERROR, WARNING) filter the result scope."` | ✅ (aktuell, 2026-09-20, Story B) | *(kein Change)* | File- + Severity-Filter nennen die optionale Scope-Einschränkung (R-PP-1…3, org.sterl.llmpeon/docs/project-problems-tool.md) |
| 40 | `eclipseBuildProject` | `"Refresh and clean build the project. Returns errors/warnings. Preferred way to verify code changes or full refresh."` | ✅ gut | *(kein Change)* | - |
| 41 | `eclipseRefreshProject` | `"Refresh/sync a project with the disk status - if changes have been made outside eclipse e.g. with disk tools."` | ✅ gut | *(kein Change)* | - |

### EclipseRunTestTool (`org.sterl.llmpeon.parts.tools`)

| # | Method | Current Description | Rating | New Description | Why |
|---|--------|---------------------|--------|-----------------|-----|
| 42 | `eclipseRunTests` | `"Run JUnit tests (auto-detects JUnit 3/4/5/6). For Eclipse plugin projects, usePluginTest=true starts the OSGi framework."` | ✅ gut | *(kein Change)* | - |

### EclipseConsoleLogTool (`org.sterl.llmpeon.parts.tools`)

| # | Method | Current Description | Rating | New Description | Why |
|---|--------|---------------------|--------|-----------------|-----|
| 43 | `eclipseReadConsoleLog` | ✅ **umgesetzt (2b-3, 2026-09-03):** `"Read Eclipse console output. consoleName targets a console; grep filters lines (regex, literal fallback); lines tails the filtered result."` | ✅ done | — | Neuer Parameter `grep` (R3a–R3d, [eclipse-read-tools.md](../../org.sterl.llmpeon/docs/eclipse-read-tools.md)); `lines` limitiert jetzt die **gefilterten** Zeilen |
| 44 | `eclipseListAvailableConsoles` | `"List all available consoles - e.g. for eclipse logs console etc."` | ⚠️ zu locker | `"List all open Eclipse consoles by name. Use this to discover console names for eclipseReadConsoleLog."` | Zweck + Referenz zum anderen Tool |

### PlanReadTool (`org.sterl.llmpeon.parts.tools`)

| # | Method | Current Description | Rating | New Description | Why |
|---|--------|---------------------|--------|-----------------|-----|
| 45 | `planRead` | `"Reads the current saved plan (peon-plan/overview.md), if one exists."` | ✅ gut | *(kein Change)* | - |
| 46 | `hasPlan` | `"Checks whether a saved plan exists; returns its path (peon-plan/overview.md) to hand to buildWithDev, or states that none exists yet."` | ✅ gut | *(kein Change)* | - |

### PlanTool (`org.sterl.llmpeon.parts.tools`)

| # | Method | Current Description | Rating | New Description | Why |
|---|--------|---------------------|--------|-----------------|-----|
| 47 | `planRead` | `"Reads the current saved plan, if one exists."` | ✅ okay | *(kein Change)* | - |
| 48 | `planSave` | `"Save/overwirte the final implementation plan to peon-plan/overview.md. Call only after all design decisions are resolved."` | ⚠️ Typo "overwirte" | `"Save or overwrite the implementation plan to peon-plan/overview.md. Call only after all design decisions are resolved."` | Typo fixen |
| 49 | `planUpdate` | `"Update the current plan."` | ❌ zu kurz | `"Update the plan by replacing an exact text string with new text. Use this for incremental plan refinements without rewriting the whole file."` | Zweck + Use-Case |
| 50 | `planImplemented` | `"Archives the current plan with a timestamp once fully implemented. Call as the final tool call, or before starting a new plan to preserve the old one."` | ✅ gut | *(kein Change)* | - |

### WorkspaceMemoryTool (`org.sterl.llmpeon.parts.tools.memory`)

| # | Method | Current Description | Rating | New Description | Why |
|---|--------|---------------------|--------|-----------------|-----|
| 51 | `memoryAdd` | *(2 lines)* | ✅ gut | *(kein Change)* | Multi-line gerechtfertigt — wichtige Cross-Project-Funktion |
| 52 | `memoryRemove` | `"Remove a guideline by its number as shown in the Memory block."` | ✅ gut | *(kein Change)* | - |
| 53 | `memoryReplace` | `"Replace the text of an existing guideline."` | ⚠️ zu kurz | `"Replace the text of an existing guideline by its 1-based index. Use this to refine or correct stored facts without losing the slot."` | Index-Erwähnung + Use-Case |
| 54 | `memoryReset` | `"Clear all workspace guidelines. Use only if the user explicitly asks to reset memory."` | ✅ gut | *(kein Change)* | - |

### ReloadConfigTool (`org.sterl.llmpeon.scaffold`)

| # | Method | Current Description | Rating | New Description | Why |
|---|--------|---------------------|--------|-----------------|-----|
| 55 | `reloadConfig` | `"Reload all configuration (agents, skills, commands) — call after creating/editing artifacts so they become immediately available."` | ✅ gut | *(kein Change)* | - |

### JavaDebugTool (`org.sterl.llmpeon.parts.tools.debug`)

isEditTool=✔ (R-JD-5: Plan/Review/SearchAgent/read-only-Custom filtern es automatisch raus). Story C (2026-09-20), SOLL: [java-debugger-tool.md](../../org.sterl.llmpeon/docs/java-debugger-tool.md).

| # | Method | Current Description | Rating | New Description | Why |
|---|--------|---------------------|--------|-----------------|-----|
| 56 | `debugJavaGetState` | *(neu — kein Bestand)* | ✅ | `"Show the active Java debug session: VM state, all threads with state, system flag and top frame."` | Read-only Session-Überblick (UC-JD-3) |
| 57 | `debugJavaGetStackTrace` | *(neu — kein Bestand)* | ✅ | `"List the stack frames of a debug thread (index, method, type, line, method entry). Optional thread name."` | Stack-Liste, optionaler Thread-Filter |
| 58 | `debugJavaGetVariables` | *(neu — kein Bestand)* | ✅ | `"Show the local variables of a stack frame as JSON — frame locals plus the static fields of the frame's declaring type in a separate statics block (empty when none). Optional name path (a.b.c) and depth (default 1, max 5)."` | Depth-Limit im Namen (Tool lügt nicht); 2026-09-21 (F2, R-JD-9): statics-Block statt „statics not included" |
| 59 | `debugJavaEvaluateExpression` | *(neu — kein Bestand)* | ✅ | `"Evaluate a Java expression in a suspended stack frame and return the result as JSON. Object results render their fields to depth 2; primitives, String and null come back as values."` | Ergebnis als JSON, kein Render; 2026-09-21 (F2, R-JD-9): Objekt-Felder bis Tiefe 2 statt Referenz-ID (id=N) |
| 60 | `debugJavaSetVariable` | *(neu — kein Bestand)* | ✅ | `"Set a local variable or argument to a primitive, String or null value. No confirmation."` | Scope-Limit (Primitiven/String/null) + R-JD-2 (keine Confirmations) |
| 61 | `debugJavaSetBreakpoint` | *(neu — kein Bestand)* | ✅ | `"Set a line breakpoint with optional condition, hit count and suspend policy (THREAD or VM)."` | Optionale Parameter im Namen |
| 62 | `debugJavaSetExceptionBreakpoint` | *(neu — kein Bestand)* | ✅ | `"Set an exception breakpoint for a type with suspend policy and caught/uncaught/subtype options."` | Exception-BP-Optionen |
| 63 | `debugJavaRemoveBreakpoint` | *(neu — kein Bestand)* | ✅ | `"Remove a breakpoint previously created by debugJavaSetBreakpoint or debugJavaSetExceptionBreakpoint, given its marker id."` | Hygiene: Agent-Breakpoints entfernen (Zusatz über SOLL, gedeckt) |
| 64 | `debugJavaStepOver` | *(neu — kein Bestand)* | ✅ | `"Step over in a debug thread and wait for the next suspend; returns the new top frame."` | Synchrones Warten auf Suspend (D9) |
| 65 | `debugJavaStepIn` | *(neu — kein Bestand)* | ✅ | `"Step into a debug thread and wait for the next suspend; returns the new top frame."` | Synchrones Warten auf Suspend (D9) |
| 66 | `debugJavaStepOut` | *(neu — kein Bestand)* | ✅ | `"Step out of the current frame and wait for the next suspend; returns the new top frame."` | Synchrones Warten auf Suspend (D9) |
| 67 | `debugJavaGetException` | *(neu — kein Bestand)* | ✅ | `"Find the exception at the current suspend: scans the top frame's local variables (incl. catch parameter) for a java.lang.Throwable or subtype and returns its type, message and variable name. Limit: an uncaught throw new X(...) at the throw site has no named variable and is not found there."` | 2026-09-21 (R-JD-10, 14. Action); Recognition name-based (Throwable exakt / *Exception / *Error) in der Code-Description (G1) |
| 68 | `debugJavaContinue` | *(neu — kein Bestand)* | ✅ | `"Resume a suspended debug thread and wait for the next suspend; returns the new top frame."` | Synchrones Warten auf Suspend (D9) |
| 69 | `debugJavaSuspend` | *(neu — kein Bestand)* | ✅ | `"Suspend a running debug session; returns the suspended threads with their top frames."` | Sofort suspended, Threads im JSON |

---

## Zusammenfassung der Änderungen

| Kategorie | Anzahl | Actions |
|-----------|--------|---------|
| **✅ Keine Änderung** | 28 | Already good |
| **⚠️ Verbesserung empfohlen** | 18 | Description optimieren |
| **❌ Korrektur nötig** | 3 | Typo, falsche Tool-Referenzen, zu negativ |
| **🎯 AskUserTool excluded** | 1 | Already optimized |

**Netto-Änderungen: 21 Tools** (von 55 `@Tool`-Methoden)

---

## Side-Quest: Javadoc → Docs Verlinkung

**Empfehlung: Ja, Javadoc sollte auf die docs zeigen.**

**WEIL:**
- Entwickler navigieren heute über "Go to Type/Method" → Javadoc ist die erste Anlaufstelle
- Ein `@see` oder `@link` auf `docs/<feature>.md` spart Suchzeit
- Beispiel: `@see <a href="docs/disk-file-write-tool.md">Disk File Write Tool Design</a>`
- Bei Eclipse: `@see ../../../../../../../docs/disk-file-write-tool.md` (relativ zum .java)

**Aber:** Relative Pfade in Javadoc sind spröde bei Refactoring. Alternative: `@see` mit URL-Template oder `@link` auf eine zentrale `docs/TOOLS.md` Index-Seite.

**Empfohlenes Pattern:**
```java
/**
 * Write or overwrite a file. Creates parent directories.
 *
 * @see <a href="docs/disk-file-write-tool.md">Disk File Write Tool</a>
 */
@Tool("Write file. Creates parent dirs and overwrites if exists.")
public void diskWriteFile(...) { ... }
```

---

## Next Steps

1. **Freigabe des Plans** — sollen die 21 Verbesserungen gebaut werden?
2. **Priorisierung:** Batch 1 (Disk-Tools + Grep), Batch 2 (Eclipse-Tools), Batch 3 (Skill/Console/Memory)
3. **Javadoc-Links** — separat oder mitschleifen?
