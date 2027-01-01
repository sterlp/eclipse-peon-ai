# AGENTS.md — LLM Peon

You run in eclipse - your are building/improving yourself. Do a good job or you suffer!

**Working method:** docs-first PO cycle — the method itself lives in the **Jon skill**
(`https://github.com/sterlp/ai-skill-codex/tree/main/skills/jon`).

## Repo layout

| Module | What |
|---|---|
| `org.sterl.llmpeon.core` (artifactId `llmpeon-core`) | Non-Eclipse business logic + tests — plain Maven, JUnit 5, AssertJ, Lombok. Agent prompts in `src/main/resources/org/sterl/llmpeon/prompts/`. |
| `org.sterl.llmpeon` | Eclipse plugin: SWT/JFace UI + wiring (OSGi). |
| `org.sterl.llmpeon.test` | OSGi plugin tests — JUnit 4, no external assertion libs. |
| `releng/` | Tycho feature, target platform, update site. |
| `homepage/` | **User behavior/visible changes** need the update in the same increment. |

Module guides (read when working in one):
- `org.sterl.llmpeon.core/AGENTS.md` — core conventions
- `org.sterl.llmpeon/AGENTS.md` — plugin UI & logic patterns

## Architecture

- **Log OR throw, never both** (except facades where the exception leaves the context).
- **A tool must never lie about a limit.** Every truncation, filter or scope restriction is named
  in its own output (`showing N of M`, `regex search` / `literal search`, "filtered by file type").
  A false negative — the tool says "not found" for something that exists — is the most expensive
  bug in this codebase: the agent then acts on the belief that the thing does not exist. An error
  is harmless by comparison. See `org.sterl.llmpeon.core/docs/read-tools.md`.
- **One behaviour, one implementation.** The `eclipse*` and `disk*` tool families must not
  diverge; shared logic lives in core (`FileLines`, `SearchQuery`, `TextFileTypes`, `LogExcerpt`,
  `AiReponseBuilder` — capability list: `org.sterl.llmpeon.core/docs/shared-capabilities.md`; before a
  new helper is written, the capability is looked up there, not reinvented). A silently differing
  whitelist is a false negative waiting to happen.
- **Clean break over migration.** Config is rebuilt from stored values + defaults on every load;
  removed keys are ignored, never migrated or aliased. No migration chains, no stale state.
- **Empty means unset.** An empty config value sends *no* parameter — never a default. (Reason:
  GPT-5/o reject any `temperature != 1`; a "harmless default" breaks exactly those models.)
- **Optional at the façade, null inside.** A public query that can find nothing returns
  `Optional<T>`; internal state/fields stay plain `null` (`@Nullable`) — never `Optional` fields
  or params. Incremental only: convert code we touch, no bulk migration.
- **Every RAM cache is bounded.** A RAM cache without self-truncation is a leak — every new cache
  uses `BoundedLruCache` (or has a finite key-space and says so in its Javadoc).
- Use a clean component architecture with proper information hiding / deep modules
  (skill `component-architecture`).
- **Thread safety:** Eclipse plugin — heavy work on a background Thread `Job.create`, UI changes
  on a UI thread `EclipseUtil.runInUiThread` as so plan/build accordingly.
  No single-threaded assumptions.

## Working agreements that cost us the most to learn

- Ground truth per harness: an Eclipse/PDE run is proven by the full suite plus its JUnit history XML
  read by mtime; a Maven run is proven by Surefire. Never carry a number from one harness into the
  other. Build & test recipes: skill `peon-build-test`.
- **Read the API contract in the source, never guess it.** Dead guards survived here for months
  because they *looked* defensive (`PlatformUI.getWorkbench() == null`,
  `IProject instanceof IJavaProject`). A guard that never fires is worse than none.
- **A test that would also be green without the feature is not a test.** Recurring shapes:
  skill `test-honesty`.
- **Report, don't route around.** If a tool gives a surprising result, report query, scope and the
  expected file — never silently switch from `eclipse*` to `disk*`. That switch hides exactly the
  bug worth finding.
- **A style class is not a surface.** On cocoa a `Label` holds a background colour and never paints it,
  and `SWT.INHERIT_FORCE` changes nothing — the colour is not missing there, the painting is. Anything
  that must own its appearance is a component filling its own rectangle (`SwtUtil` for icons,
  `SurfaceLabel` for text): read skill `swt-surface-components` before styling, inheriting or
  colour-asserting. On an appearance report: name the mechanism from the code, change that one thing,
  the user looks — no measurement cycle.
- **Docs that describe uncommitted WIP are still committed** with the docs cycle they belong to —
  only the code stays WIP. Likewise the skill-impact ledger (`.agents/skills/wiki/skill-impact.md`)
  rides with its cycle. (Hit 2026-10-16, symbol-rollout close.)
- **Re-read after every line-based edit.** `eclipseReplaceLines`/`diskReplaceLines` have repeatedly
  behaved as *insert* instead of *replace*, a partial `editFile` deletion leaves an orphan
  fragment, and `editFile` has swallowed the whole `newString` while reporting
  *"deleted 1 occurrence(s)"* (hit 2026-11-29 on `po-delegation.md`) — no error either way. Read the
  changed range back (plus a `grep -c` duplicate check); for larger rewrites prefer writing the
  whole file.
- **A `@Timeout` carries its reason or goes; a real file system is a decision.** A timeout guards a hang
  (interruptible or not — an interrupt often ends nothing), never a speed budget; where the reason is not
  visible next to it, a one-line comment names the hang. `@TempDir` on a real disk belongs to tests whose
  subject *is* the file system (permissions, delete, locks, walk); storage-shaped fixtures get the memory
  file system. Read skill `test-seams-and-timeouts` before adding, keeping or removing a timeout, before a
  static helper opens a file, or before a substitute is chosen.
- Shell is for read-only diagnosis (`xxd`, `file`, `wc`), never for file I/O.
- **`eclipse*` tools take workspace paths (`/project/…`), never a disk path.** An absolute
  `/Users/…` passed to `eclipseWriteFile` reports *success* and creates a phantom `Users/…` folder
  inside the project, leaving the intended file untouched (hit 2026-11-29). Disk paths → `disk*` tools.
