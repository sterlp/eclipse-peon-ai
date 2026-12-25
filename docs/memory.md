# Open Ends / Memory — Session-Zwischenstand

> Aktueller Stand, kein Protokoll. Commit, Merge und Release macht Paul.

## Stand 2026-12-25

- Branch: `compact-fix-and-lane-port` (Tracking `origin/compact-fix-and-lane-port`).
- Uncommitted: `AGENTS.md`, `AGENTS-DEV.md`, `docs/memory.md` geändert; `dev-build-loop.md` enthält eine bereits vorhandene `commit and push`-Änderung; alte Issue-Dateien gelöscht; `issues/issue-190-multi-chat-tabs.md` nach `proposals/` verschoben; `test_project/src/.DS_Store` untracked.
- Diese Runde: Trailer-/Base-Verweise entfernt; `memory.md` gekürzt; meine zusätzliche `dev-build-loop.md`-Änderung zurückgenommen. Keine Commits.

## Nächste Schritte / offene Entscheidungen

1. Offene ⏳/❓-Punkte aus [open-points.md](open-points.md) mit Paul bestätigen; Details nicht duplizieren.
2. Commit- und Prompt-Regeln mit Paul kanonisch klären, bevor weitere AGENT*-Regeln entfernt werden.
3. Diese offenen Punkte stehen sonst nur hier und müssen vor dem Löschen als offene Punkte bestätigt werden:
   - Plan-Datei: Schreibrollen/Sektionskonvention.
   - Core: externer Compact bei fehlgeschlagenem CAS, `takeAllMessages`, `drainQueue`.
   - Prompts: Kürzung nur mit Messung; Rollen/Vertauscher in `system-prompts.md`.
   - Built-in-Agent-Bodies/AGENT.md-Override.
   - Repo-Tags `push` und `dev-challenge-MockLlmServer`.
   - langchain4j/MCP-Upgrade als Probe-Build.

## Fallstricke

- `AGENTS.md` wird automatisch geladen; agent-spezifische `AGENTS-<agent>.md` nur als Zusatz. Keine Base-Verweise in diesen Dateien wieder einführen.
- Nach jedem Edit Bereich zurücklesen; `eclipseEditFile`/`diskEditFile` ersetzen alle Treffer. Anker vorher prüfen.
- Prompts laden einmal pro JVM; Live-PDE braucht zusätzlich `mvn package` für `org.sterl.llmpeon/lib/llmpeon-core.jar`.
- PDE-Testläufe verändern `test_project/.classpath`; Commits mit expliziter Pfadliste, `test_project/src/.DS_Store` nicht committen.
- Skill-Katalog: Projektordner plus `~/.peon/skills`; vor „Skill fehlt“ `skillList` verwenden.
- Workspace-Pfade: Core `/llmpeon-core/docs`, Plugin `/org.sterl.llmpeon/docs`, Parent `/llmpeon-parent/...`.
- Maven Surefire ist Ground Truth für Testzahlen; Details in `peon-build-test`.

## Ablagen

- [open-points.md](open-points.md) · [resolved-points.md](resolved-points.md) · [open-to-discuss.md](open-to-discuss.md)
- Backlog/Lint-Details: Modul-Indexen ([Core](../org.sterl.llmpeon.core/docs/index.md), [Plugin](../org.sterl.llmpeon/docs/index.md)); keine veralteten Zahlen hier duplizieren.
