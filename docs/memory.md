# Open Ends / Memory — Session-Zwischenstand

> Aktueller Stand, kein Protokoll. Merge, Squash, Tag und Release sind Pauls Schritte — Jon rührt
> main nicht an (memory-Regel vom 28.12.).

## Stand 2026-12-30 vormittags — Docs thematisch, Codegraph gehört dem Fenster, Pauls Smoke-Punkte offen

- Branch `fix/chat-tabs-agent-memory-restore`, gepusht. main ist weiterhin compile-rot (fix forward,
  Pauls Entscheidung 29.12.), Tag `2.21.0` = `8b307b1f` ohne Tabs.
- **Docs-Struktur**: Themenordner `org.sterl.llmpeon/docs/tabs/` mit eigener Karte `tabs/index.md`;
  `chat-tabs.md` und `chat-tabs-architektur.md` sind dorthin umgezogen, alle Verweise nachgezogen
  (Plugin-Index, Root-Punkte, `lanes.md`, `agent-memory-dialog*`, `CHANGELOG.md`), auch in den
  Java-Kommentaren (Ink 3b). `tabs/shared-connections.md` neu (idPrefix `SC`): R-SC-1 gebaut,
  R-SC-2 (geteilte MCP-Sets, = core R-LANE-4) geparkt.
- **Gebaut in diesem Zyklus** (je Inkrement grün, Dev, Commit auf dem Branch):
  Ink 1/2/3 aus dem Vortag (`561fd14f`, `30a600eb`, `aac1029e`, `037ad806`) ·
  **Ink 3b** `b60b8451` R-SC-1: Host besitzt über `ChatWindowServices` (UserContext +
  `WorkspaceMemoryTool` + `CodegraphConnectionService`) genau eine Verbindung pro Fenster, Tabs
  `attach`/`detach` ihre Registries, `addStateListener` statt `setOnStateChange`, Close-Reihenfolge
  Host zuletzt; UC-SC-1, UC-SC-2, UC-TABS-11 neu gefasst. Suite 678 / F0 / E0 / S0, der
  echte Codegraph-Fall meldet wieder CONNECTED. · **Ink 4** `e2358c4a` R-TABS-10: ToolBar-Zeile raus,
  Command `org.sterl.llmpeon.command.newChatTab` + `parts/toolbar/NewChatTabHandler` in
  `fragment.e4xmi`, Icon-Paar `add-new-tab.svg`/`_dark.svg`, `create-tab.svg` gelöscht.
  Skill-Lehre `peon-build-test` (`6d3b021a`): UI-Wait braucht `readAndDispatch`-Drain, `sleep`-Poll
  hungert den Job aus.
- **Statusmarker**: nichts auf ✅ gezogen — Flip erst nach Review und Pauls Smoke.
- **Nach Ink 4 offen (Jons Liste, noch nicht gebaut)**: `NewChatTabHandler` und `AgentMemoryHandler`
  duplizieren die Route zum Chat-View (`ChatViewRoute` als Vorschlag von Dev) — Jon will das kleine
  Folgeinkrement, weil beide Dateien gerade heiß waren. Fokus ins Eingabefeld und
  Token-Hintergrund stehen als ❓ in open-points (Paul).
- Rest des Plans: Ink 5 (Token-Hintergrund, erst messen), Ink 6 (R-TABS-12/UC-TABS-14,
  MCP-Meldung pro Fenster, Workaround-Kommentar → R-SC-2), dann Plan-Gate + Review.

## Nächste Schritte

1. Pauls Antworten: (a) `lanes.md` in `tabs/` umziehen oder in core lassen (Jons Empfehlung: lassen —
   core besitzt die Lane-Regeln, die Fabrik nutzt sie), (b) Fokus ins Input beim neuen Tab,
   (c) Ink 5 jetzt messen oder parken.
2. Ink 4b (Handler-Route, klein) und je nach Antwort Ink 5/6; dann Plan-Gate: Volle PDE-Suite plus
   `mvn clean verify` (Surefire-Zahlen), `lintDocsAndTests` `UC-(TABS|AMD|SC)-\d+` → vor Ink 6 ein
   Befund `UNBELEGT UC-TABS-14`, danach null.
3. Review (reviewPlanAgent, genau einmal), Architektur-Check durch Jon, erst dann ❌/🚧 → ✅,
   `CHANGELOG.md` für `2.21.1` prüfen, `planImplemented`, gemergte Branches löschen (Paul squashet).
4. `feature-after-main`: Closure-Gate statt Jar-Ausschluss und langchain4j-Bump
   (`peon-plan/dependency-gate-analysis.md`, untracked).
5. R-PI7 in `docs/pipeline.md` bleibt ❌: Beweis braucht den PR-Lauf aus `ci/artifact-retention`.
6. O-MEM-1 (core `MemoryStore`): Dialog-Naht `read`/`forget(slot)` muss unverändert bleiben; dort gehört
   auch der geteilte `AbstractTool.monitor`-Fall hin (open-points ❓).

## Fallstricke

- Geteilter Zustand plus N Kopien ist derselbe Fehler in zwei Kleidern: Memory-Store (ADR-0087),
  Projektbindung, Codegraph-Verbindung. Vor jeder neuen geteilten Instanz fragen: wem gehört der
  Zustand, und wer löst ihn beim Schließen wieder?
- `ADR-0069` gilt jetzt erst recht: nur der Owner schließt eine MCP-Verbindung, und zwar zuletzt.
  Ein Tab, der `disconnect()` statt `detach()` ruft, killt die Verbindung der anderen Tabs.
- Ein UI-Wait im PDE-Test muss `display.readAndDispatch()` drainieren — `Thread.sleep`-Poll sieht
  Job-Updates nie (Skill `peon-build-test`).
- Restore arbeitet auf Verzeichnissen, nicht auf einer Tab-Liste: ein Tab ohne Nachricht hat kein
  Verzeichnis und ist beim nächsten Start weg (`LaneStore.writeLabel` ohne `createDirectories`).
- Nach einem Doc-Umzug zeigen die Pfade auch in Java-Kommentaren und im Plan — grep über das ganze
  Repo, nicht nur über `docs/**`.
- `nextIds` reserviert nichts; IDs ziehen → sofort in EINEM Schreibvorgang schreiben. Präfix `SC` ist
  jetzt belegt bis R-SC-2 / UC-SC-2.
- overlapping `docRoots` beim Linter (`tabs` plus Parent) melden jede ID als `DOPPELT_DEFINIERT` —
  das ist der Aufruf, nicht die Docs.
- Docs-Root für `nextIds`/Lint ist die Repo-Wurzel; `docRoots` relativ dazu, sonst
  „Doc root not found".
- `eclipse*`-Tools brauchen `/llmpeon-parent/...`; Disk-Pfade → `disk*`-Tools. Jon schreibt keine
  Nicht-Doc-Dateien (Icons/Code immer über Dev).
- Jeder PDE-/Maven-Lauf schreibt `test_project/.classpath` um — zurücksetzen, nie committen.
  Pauls Icon-Löschungen (`hammer_old.svg`, `think_old.svg`) und `peon-plan/**` nie committen.

## Ablagen

- [open-points.md](open-points.md) · [resolved-points.md](resolved-points.md) · [open-to-discuss.md](open-to-discuss.md)
- Modul-Indexen: [Core](../org.sterl.llmpeon.core/docs/index.md), [Plugin](../org.sterl.llmpeon/docs/index.md),
  Theme [tabs/index.md](../org.sterl.llmpeon/docs/tabs/index.md)
- Arbeitsdateien: `peon-plan/active-plan.md` (Ink 1-6 + Ink 3b, noch nicht archiviert),
  `peon-plan/chat-tabs-smoke-defects.md`, `peon-plan/old-design-multiple-tabs-paul-and-jon.md`,
  `peon-plan/pr-195-multi-chat-tabs.md`, `peon-plan/pr-196-agent-memory.md`,
  `peon-plan/dependency-gate-analysis.md`, `peon-plan/mcp-review.md`, `peon-plan/archive/`
