---
name: peon-build-test
description: llmpeon repo build & test procedure — core→plugin jar trap (reactor vs ~/.m2 store model, when install is required), plugin/OSGi test runs (persistent agents only via getAgents(), not get(name)), headless Tycho, stale artifacts (bin/, m2e, Lombok), dependency whitelist ritual, Surefire number summing, accepted warning list in known-benign-warnings.md.
score: 2
---

# Build & test — llmpeon repo (migrated from AGENTS-DEV.md, 2026-10-20)

## Build basics

- Full build at the repo root (`llmpeon-parent`): `mvn clean verify`; `install` only when `~/.m2` must
  hold the modules (route B below). Maven is for code/artefact changes — afterwards refresh +
  clean-build the Eclipse projects.
- **Eclipse project name for core is `llmpeon-core`, not `org.sterl.llmpeon.core`** —
  `eclipseBuildProject`/`eclipseRenameResource` need `/llmpeon-core/...`. The neighbouring modules *do*
  carry their artifact name (`org.sterl.llmpeon`, `org.sterl.llmpeon.test`), so the pattern is not
  guessable; Maven still uses `-pl org.sterl.llmpeon.core`.

## Core → Plugin jar trap (the big one)

- **Mechanism:** core changes are INVISIBLE to the Eclipse plugin build — neither the plugin nor the
  test fragment compiles against the workspace core project; core's classes ride inside the bundle as
  `lib/llmpeon-core.jar` (MANIFEST `Bundle-ClassPath`), and the target platform is NOT involved
  (`llmpeon.target` = Eclipse RCP only). That jar is refreshed *only* by a Maven build of the **plugin
  module** (`maven-dependency-plugin:copy-deps`, phase `process-resources`, `org.sterl.llmpeon/pom.xml`).
  `eclipseBuildProject` never copies → alone it builds against the STALE jar and yields phantom
  "constructor/method undefined" / "cannot be resolved" errors for brand-new core symbols
  (hit 2026-08-29: a plan claimed "`eclipseBuildProject` is enough" and failed exactly there; a plan
  touching core MUST carry a Maven step).
- **Two stores — this is where it keeps failing.** The plugin build resolves `llmpeon-core` from
  whichever store it can see:
  - **reactor** — exists only inside the same Maven run (`verify`/`package`, or `-am`); jar in
    `org.sterl.llmpeon.core/target/`, **`~/.m2` stays untouched**.
  - **`~/.m2`** — the persistent store, written **only by `mvn install`** (a `-SNAPSHOT` overwrites
    the previous copy there); this is what every plugin-only build resolves.
  Both breaks: root `clean verify` followed by a plugin-only build copies the **old** snapshot;
  `install` without a following plugin build leaves `lib/` unchanged.
- **After any core change, pick ONE route and finish it:**
  - **A — single reactor run (preferred):** `mvn clean verify -DskipTests` at the repo root;
    scoped/offline: `mvn -o clean verify -DskipTests -pl org.sterl.llmpeon,releng/llmpeon-target -am`
    (`releng/llmpeon-target` must stay in `-pl` — offline the target-platform artifact is not in
    `~/.m2`). Core resolves from the reactor, **no `install` needed**. `-DskipTests` = fast jar only,
    **not** a test gate — the core test gate stays the `-pl org.sterl.llmpeon.core` run below.
  - **B — plugin only:** `mvn -pl org.sterl.llmpeon.core install` **then**
    `mvn clean verify -pl org.sterl.llmpeon,releng/llmpeon-target` — the second command *is* the copy
    step; both halves are mandatory.
  Afterwards refresh + build `org.sterl.llmpeon` AND `org.sterl.llmpeon.test` in Eclipse so they pick
  up the changed jar.
- **`clean` belongs in both routes.** `maven-clean-plugin` (`org.sterl.llmpeon/pom.xml`) deletes `lib/`
  and `sources/`, so `copy-dependencies` repopulates from scratch. Core itself is `-SNAPSHOT` with
  `overWriteSnapshots=true` and refreshes either way — what `clean` really prevents are **orphans**:
  jars of groups that dropped off the `includeGroupIds` whitelist survive in `lib/`, stay on
  `Bundle-ClassPath`/`bin.includes` and keep shipping.
- **Core single-class gate runs offline WITHOUT `-am` (hit 2026-10-23):** core is plain Maven —
  `mvn -o -B clean test -pl org.sterl.llmpeon.core -Dtest='ClassA,ClassB'` runs exactly those classes;
  no reactor needed. KEEP `clean` — without it the m2e auto-build/Lombok trap below yields phantom
  testCompile failures.
- **Der ganze Reactor ist der Gate, aber nicht billig (korrigiert 2026-12-29, gemessen 1:37–1:40):**
   `mvn -o -B clean verify` offline, Target-Platform gecacht. Der Wert „~50 s" von 2026-10-25 gilt nicht
   mehr; pro Iteration ist die Scoped-Variante klar schneller (gemessen ~26 s für
   `-pl releng/llmpeon-target,org.sterl.llmpeon,org.sterl.llmpeon.test -am -Dtest='<Klasse>'`). Wer scoped
   fährt, muss für Core `-Dsurefire.failIfNoSpecifiedTests=false` mitgeben — sonst bricht Core mit
   „No tests matching pattern". Der volle Reactor bleibt der Abnahme-Lauf, nicht der Iterations-Gate.

## aifactory gate (separate reactor, hit 2026-10-31)

- `aifactory/` is its OWN Maven reactor — `cd aifactory && mvn -o -pl factory-backend test` resolves
  `llmpeon-core` from `~/.m2`, NOT from the workspace target dirs. After ANY core API change the gate
  needs **`mvn -o install -pl org.sterl.llmpeon.core` first** (repo root), otherwise it breaks with
  phantom signature errors on brand-new core symbols.
- **`clean` is mandatory there (measured 2026-10-31):** without it the factory gate runs GREEN on
  STALE classes — `factory-backend/target/classes` keeps the old `ProjectRuntime.class` (old mtime)
  while core's signature changed; the compile step skips "up to date" sources. `mvn -o clean -pl
  factory-backend test` (or `-pl factory-backend clean test`) is the honest form.
- Symptom pattern: aifactory gate fails or "passes" with signature/reference errors that the core
  gate just disproved — suspect the `~/.m2` snapshot first, not the code.

## Plugin tests (OSGi, JUnit 4)

- Default is the WHOLE test project (`usePluginTest=true`, no `testClassName`). A NEW test class needs
  Paul's one-time workspace approval and stalls if he is not watching, so picking classes is the slow
  route — and never a counting run anyway (Paul 2026-12-05: immer alle Tests laufen lassen).
- **`usePluginTest` is a real boolean (hit 2026-10-25):** `eclipseRunJavaTests` rejects the string
  `"True"` with "is not convertable to java.lang.Boolean" — pass `true`.
- **`eclipseRunJavaTests` alone is NOT evidence (corrects the 2026-10-25 "trust-free single-class"
  claim):** it counts `started`, never `tests`, prints `Tests: 0` for a class it did run
  (`ShellToolTest`) and ran **one method instead of the class** with `testClassName` (2×
  `PoDelegateToolTest` → 1 of 21, 2026-11-29). So no class or package count comes from the
  tool: run the **full suite**, then read the JUnit history XML
  `<workspace>/.metadata/.plugins/org.eclipse.jdt.junit.core/history/*.xml` by **mtime** (match the
  launch, never the file name — the names are UUIDs).
- **A full run's history arrives at the NEXT launch, not right after the run (corrects the 2026-12-29
  "the `swap-<uuid>.xml` of the running session carries the final counts immediately" claim, measured
  again 2026-12-30):** the 13:49 full suite left only an 868-byte header file naming another test
  class; the complete `tests="684" started="684"` file appeared once a small follow-up launch ran.
  Procedure: full suite → mini launch → read by mtime. `history-<uuid>.xml` flushes in one batch at
  session end, so a missing file right after a run is no proof of "did not run". Require `started>0`,
  `failures=0`, `errors=0`, no `incomplete`; unmatched to the launch time counts as NOT RUN → report.
- `started` must equal `tests` (hit 2026-12-05): the tool prints the number of STARTED tests plus
  `Failures: 0` — a run where 254 of 493 never started reads as fully green (`Tests: 239` while the
  history said `tests="493" started="239"`, cause: the stale link in the next bullet). There is no
  timeout knob (`MAX_TEST_DURATION` is 5 min, `EclipseRunTestTool.java:55`), so a short elapsed time
  is no tool cut either. Treat `started != tests` as NOT RUN and name the delta; do not assert a
  cause the console does not show. Healthy run after repair: `493` from the tool == `started="493"`.
- Stale runtime-workspace link = 0 started tests (hit 2026-12-05): when workspace-dependent suites
  start nothing and the console repeats `The project description file (.project) for 'test_project'
  is missing`, the PDE runtime workspace `<ws>/.metadata/peon-test-ws` still registers
  `test_project` on an old path (after a repo move, `.location` there ≠ repo fixture). Repair is
  reversible and needs no code: move `peon-test-ws` aside, the next launch recreates it and imports
  the fixture via `PeonTestFixture` (repo `test_project/`, property `peon.test.project` overrides).
  Measured after repair: 493/493 in 28 s, no trust/clear dialog — `PdeTestLaunchConfig
  .applyUnattended` sets `clearws=false`, `askclear=false`. A leftover `.bak` is disposable
  (regenerable snapshots + JDT index only).
- Third first-blocker for a PDE launch (measured 2026-12-18): after a target-platform bump the runtime
  workspace `<ws>/.metadata/peon-test-ws` can still carry an older `version.ini` (4.38) while the launch
  resolves a newer platform (4.41). `IDEApplication.checkValidWorkspace` then opens a MODAL
  version-mismatch dialog before the first test: `eclipseRunJavaTests` times out with `Tests: 0` and the
  console shows only `WARNING: Using incubator modules`. Diagnose, do not guess — the one-time
  workspace-trust dialog is a different blocker and was blamed here from memory before anything was
  measured. `jstack <pid>` filtered on `MessageDialog|checkValidWorkspace`, then compare the launch's
  platform version with `peon-test-ws/.metadata/version.ini`. Repair is the same reversible move as the
  stale link above: rename `peon-test-ws`, the next launch recreates it (measured: full suite, 526 tests,
  40 s). Never click-script the dialog and never switch the version warning off.
- A browser-stubbed test client has to answer asynchronously (measured 2026-12-18, `McpLoginJobTest`):
  `McpLoginJob.receive` calls `browser.accept(...)` on the login thread and only afterwards
  `receiver.receive(...)` (`org.sterl.llmpeon/src/org/sterl/llmpeon/parts/config/McpLoginJob.java:55-56`),
  so a stub that reads its HTTP response inline blocks both sides and the launch hangs inside
  `readAllBytes` until the receiver's timeout. Run the stub on its own thread
  (`CompletableFuture.runAsync`) and join it with a bounded `get(5, TimeUnit.SECONDS)` after `login()`.
- **Never two PDE runs in parallel** — no re-launch while one hangs: both results are worthless, and the second launch gets misread („kein key window") instead of the first being checked.
- **A `readAndDispatch` pump needs a measured cap:** cocoa serves an `asyncExec` only after ~1,900 passes in a full suite — a 500-pass pump is a false red test.
- **A UI wait must DRAIN, sleep alone can never observe a posted update (measured 2026-12-30/31):** the PDE
  UI harness runs the test body ON the UI thread (`NonUIThreadTestApplication` → `PlatformUITestHarness` →
  `asyncExec`). Production code that leaves a Job and posts its UI effect via `asyncExec` (view/header
  refresh from a background job) therefore runs NEVER while the test only polls with `Thread.sleep` — the
  event loop never gets the turn. Symptom: the awaited value stays null/old, the test times out red, and
  the production path is innocent (this cost a false "listeners are gone / dispose bug" diagnosis in Ink
  3b). Fix = drain every poll round inside the harness: `ui(() -> { while (display.readAndDispatch()) {}
  return null; })` then `sleep(50)` — the repo idiom, see `ChatModelComboWidgetTest.drainDisplay():444`,
  `AiConfigPreferenceViewTest.waitUntil():542`, `ChatTabbedPaneTest.waitUntil():462`. A missing update is a
  measurement artefact until a drain has been tried.


- **A single-class PDE run of an ALREADY-approved class is fast (~6 s), nothing more — and never a
  counting run (see above)**; the manual workspace approval applies only to a NEW test class.
- **Every PDE test launch rewrites `test_project/.classpath` (measured 2026-12-30):** the plain JRE
  container comes back as `MacOSXType/JRE [21]` — fixture state, never a change. Run
  `git checkout -- test_project/.classpath` before every `git add` and never commit it. The jar-only
  Tycho run (`-pl releng/llmpeon-target,org.sterl.llmpeon`) leaves the file alone; the launch does not.
- Before EVERY test run: `eclipseBuildProject` on all changed projects — stale bundle classes in `bin/`
  cause `ClassNotFoundException` / unresolved-compilation failures, and stale Surefire reports under
  `target/` mislead result reading.
- **Mutation gate = scoped Tycho run, not the reactor (measured 2026-12-29: ~26 s):** `mvn -o -B clean
  verify -pl releng/llmpeon-target,org.sterl.llmpeon,org.sterl.llmpeon.test -am -Dtest='<Class>'
  -Dsurefire.failIfNoSpecifiedTests=false` — one class, headless, no dialog. `eclipseBuildProject`
  between edit and run AND between two mutation runs (see "`eclipseRunJavaTests` never builds"). Quote
  the report's failure message, not the red count: a mutation that leaves the suite green found a
  non-test — and check that a second production path isn't doing the work you meant to prove.
- **A mutation is an edit-tool change, never `sed` (hit 2026-12-30):** a `sed -i` inside a project never
  reaches the workspace, so the following run executes the PRE-mutation class and reads green for a line
  you already changed. Mutate with `diskEditFile`/`eclipseEditFile`; before a measurement run refresh +
  build (see "Stale artifacts"); prove a revert by comparing `shasum` against a copy taken before the
  mutation — "the diff looks right" is not the revert proof.
- **Between a mutation edit and the error look-up: `eclipseReadProjectProblems` with `severity=ERROR`
  and the changed `files` filter (measured 2026-12-30).** `eclipseBuildProject` answers the same yes/no
  with a dump of ~824 standing markers (~15k tokens); the full build belongs before running tests, not
  after every mutation edit.
- **A plan-named test helper must be FOUND before it is restored (hit 2026-12-29):** a plan cited
  `PlatformLogWatch.withThreshold(LogLevel…)` — neither the class nor that method existed anywhere (the
  class had been deleted in `836e9098`). `eclipseFindJavaType` (or grep over `*/src`) first, then build
  against the real path and the real method names; "the plan says it exists" is not evidence.
- **Headless plugin suite — name the host explicitly (hit 2026-09-19):** `-pl org.sterl.llmpeon.test
  -am` does **not** pull the host plugin into the reactor (the fragment requires it as an OSGi bundle,
  not a Maven dependency) → stale local-p2 host → phantom `NoSuchMethodError` on green code
  (2026-09-17 R-SEL-4, `UserContext.setTextSelection`). Correct: `-pl
  releng/llmpeon-target,org.sterl.llmpeon,org.sterl.llmpeon.test -am verify` (the target module must
  stay in `-pl` for the TEST gate too — offline, the target-platform artifact is not in `~/.m2`, hit
  2026-10-30: `-pl` without it dies with `ProvisionException … releases/2026-09` before any compile).
- **SWT tests run wherever a workbench exists (corrects the 2026-10-23 "skipped headless" claim):**
  `org.sterl.llmpeon.test` runs Tycho with `useUIHarness=true` + `useUIThread=true` (pom:35-36), so its SWT
  classes run in Maven/CI (xvfb) as well; the `Assume`-skip in `AbstractSwtUiTest` applies only WITHOUT a
  workbench. Prove a widget mutation locally via `eclipseRunJavaTests` (cocoa) — GTK behaviour is only
  proven by the CI run.
- **A test that builds a real `ChatSessionPanel` or `ChatMarkdownWidget` calls
  `SwtUi.assumeBrowserEngineAvailable()` first** (`org.sterl.llmpeon.test/src/org/sterl/llmpeon/test/SwtUi.java`):
  a machine without an SWT browser engine — the GitHub Runner has no WebKitGTK — answers
  `new Browser(...)` with `No more handles … no underlying browser available`, and without that call the
  test stands there in ERROR instead of a named skip; locally the call skips nothing (reason:
  `docs/open-points.md`, 2026-12-30 „Was testen wir eigentlich mit dem Browser?").
- **Persistent agents are invisible to `getAgent(name)` (hit 2026-10-24, Story 3):** `AgentService.get(name)`
  reads only the `agents` map of *loaded custom* agents (`AgentService.java:227-230`), never `persistentAgents`
  — the built-ins (Scaffold, PO, Dev/Plan/Review) come back `Optional.empty()`, which reads like "not wired"
  and invites a false STOP-AND-ASK. Reach them through the public list, which unions both maps
  (`AgentService.java:119-121`) — `getAgents().stream().filter(AiScaffoldAgent.class::isInstance)
  .findFirst().orElseThrow()`. Evidence: `PeonAiServiceTest.scaffoldWriteValidator_acceptsHomeUserAgentsRoot`
  (`d9c703cd`) — the first attempt via `get(name)` was a non-finding, the `getAgents()` filter is what proves
  the wiring.
- **Ground truth per harness (corrects the 2026-10-20 "Maven Surefire is the ground truth" claim,
  measured 2026-12-30):** an Eclipse run is proven only by the full-suite JUnit history XML read by
  mtime — its console counts `started`, and a Surefire report describes the Maven reactor, which after
  a core change is a different build state than the PDE fragment the Eclipse run executes, so neither
  number substitutes for the other; always quote the harness and the file it was measured in.

## Merge verification

- Verify merge content via tree-diff (`git merge-tree` / `git diff --cached HEAD`), never by commit
  counts — squash PRs make counts meaningless (2026-09-19: 25 + 7 commits, zero content delta).
- **`git rebase --continue` fails on a dirty working tree** with the misleading "You must edit all merge
  conflicts and then mark them as resolved using git add" — check the index first (`git status
  --porcelain`: any unmerged `UU`?), and if the tree is merely dirty, finish manually (commit →
  `update-ref` → `rebase --quit` → `symbolic-ref`) instead of stashing someone's WIP.

## Stale artifacts

- **Rename einer Core-`static final`-Konstante erfordert `clean` im Plugin-Bau (hit 2026-10-30):**
  `static final String` wird **inline** kompiliert — ein Tycho-Lauf ohne `clean` hält das alte Literal
  in `target/classes`/`bin/` gegen den frischen Core im Bundle (`javap`: `ldc "Peon-Scaffold"` nach dem
  Rename) und meldet Phantom-Fehlschläge in Tests, die das Literal erwarten.
- **Headless Tycho ships stale `bin/` (hit 2026-10-19):** Tycho packages from the PDE output folder
  `bin/`, which `mvn clean` never touches; a disk-tool source write without a following
  `eclipseRefreshProject` leaves class-mtime > source-mtime, so JDT skips the recompile and the
  headless build silently ships an intermediate-state class. Fix: delete `bin/` or refresh + rebuild
  first; verify with `javap` on the `bin/` class.
- **m2e stale model after `build.properties` edits (hit 2026-09-10):** m2e caches the Tycho project
  model at pom import time; editing `build.properties` alone does not re-parse it. Symptom: IDE build
  fails in the tycho package-plugin with stale `bin.includes` ("[lib/old.jar] do not match any files")
  although the file on disk is correct and headless `mvn ... package` succeeds. Fix: delete
  `<project>/.settings/org.eclipse.m2e.core.prefs` +
  `<workspace>/.metadata/.plugins/org.eclipse.m2e.core/<project>.lifecyclemapping`, then
  `eclipseRefreshProject` + rebuild.
- **m2e auto-build breaks Lombok (hit 2026-09-01):** the `llmpeon-core` project's `.classpath` output
  folder is `target/classes` — the SAME folder Maven uses. An Eclipse/m2e auto-build after `eclipse*`
  file edits recompiles all main classes WITHOUT Lombok annotation processing. Symptom: `mvn compile`
  says "Nothing to compile - all classes are up to date", then `testCompile` fails in ~17 test files
  with phantom "constructor not applicable" errors (e.g. `SimpleContextItem` 2-arg from
  `@RequiredArgsConstructor`). Fix: `mvn -pl org.sterl.llmpeon.core clean compile` (or `clean test`)
  before the gate run.
- **`eclipseRunJavaTests` never builds (hit 2026-12-28):** an edit followed directly by a test run
  executes the OLD bytecode. Symptom that gives it away: two different mutations of the same line
  fail with the identical message. `eclipseBuildProject` between edit and run — every time, also
  between two mutation runs.
- **Any disk write needs refresh + build before the next run (rule, 2026-12-30):** after EVERY `disk*`
  edit of a workspace file — mutation, revert, temporary probe — `eclipseRefreshProject` then
  `eclipseBuildProject` on that project. Without it the run answers for the state BEFORE the edit: a red
  mutation reads green, a reverted mutation reads red, and either way the measurement is a lie.
- **`zip file is empty` on the first reactor run (hit 2026-12-28):** `tycho-surefire … Exception
  creating test eclipse runtime: zip file is empty` can abort a full `mvn clean verify`; the
  byte-identical second run was green. Rerun once before diagnosing code or target files.

## Dependencies

- **Missing `lib/` = 100+ phantom markers in the plugin module:** `The file "lib/<x>.jar" does not exist
  in the workspace` for every jar, plus `bin.includes value(s) […] do not match any files` and
  `'source.lib/x.jar' build entry is missing`, means `lib/` is simply gone (`mvn clean` deletes it; only
  a Maven build of the plugin module repopulates it). Diagnose with `ls org.sterl.llmpeon/lib` — do NOT
  read code or blame the change under test.
- External JARs land in `lib/` via `maven-dependency-plugin`; `MANIFEST.MF` `Bundle-ClassPath`,
  `build.properties` `bin.includes` and `.classpath` must list the **same** JARs.
- Whitelist only the needed groupIds via `includeGroupIds`. Platform-provided JARs (jakarta, osgi,
  jna, asm, jetty, felix, …) must **not** be in `lib/` — they come from the target platform.
- **Ritual after EVERY lib bump (hit 2026-09-10):** diff `mvn dependency:tree` groups against the
  `includeGroupIds` whitelist — a missing group means the jar silently never lands in `lib/` → runtime
  `ClassNotFoundException` on an untested path (transitive `io.smallrye.reactive:mutiny-zero` arrived
  unwhitelisted once). Decide each new group explicitly: needed → whitelist; provably unreferenced in
  this bundle → leave out and say so in the report.

## Test numbers (macOS)

- On macOS, sum Surefire reports with Perl rather than GNU-only `awk match(..., array)`:
  `perl -ne 'if (/Tests run: (\d+), Failures: (\d+), Errors: (\d+), Skipped: (\d+)/) {$t+=$1;$f+=$2;$e+=$3;$s+=$4} END {print "Tests=$t Failures=$f Errors=$e Skipped=$s\n"}' target/surefire-reports/*.txt`
- Skip numbers come from the per-testcase nodes, never from matching the word `ignored`:
  `grep -c 'ignored'` also matches `ignored="0"` and reads as "1 skipped" (hit 2026-12-28). The header
  attribute itself is no proof either — a PDE run with 19 JUnit `Assume` skips kept `ignored="0"`
  (measured 2026-12-30), so count the `<skipped>` nodes of the testcases; `tests`, `started` and
  `failures` in that header DO reflect the run. Maven answers with its own `Skipped: N` (e.g. the
  headless CSS case), so always quote the harness you measured.

## Docs-linter gate (lintDocsAndTests, hit 2026-12-05)

- Roots are disk-relative to the repo root, NOT workspace paths. `docRoots: ["/llmpeon-core/docs"]`
  resolves to nothing and reports ~800 findings instead of the baseline — a run with wrong roots is
  no gate. Working set: `docRoots` = `org.sterl.llmpeon.core/docs`, `org.sterl.llmpeon/docs`, `docs`
  (all three, otherwise cross-module refs show as false `VERWAIST`); `testRoots` =
  `org.sterl.llmpeon.core/src/test`, `org.sterl.llmpeon.test/src`;
  `idPattern` = `UC-[A-Z]+-\d+[a-z]?` (UC only — `R-*` has no linter definition, see memory 56).
- Baseline 2026-12-05: 42 findings. Judge the DELTA against the baseline, never "findings == 0";
  `UNBELEGT`/`VERWAIST` for the UC-IDs of the current cycle block the ✅-flip.
- `nextIds` needs the same disk root; it reads stored docs only (no counter, restart-safe).

## Known-benign warnings — do NOT re-triage every cycle

Accepted exceptions live in [known-benign-warnings.md](known-benign-warnings.md) — read it BEFORE
triaging, then fix real NEW warnings only: plugin null-type-safety on method refs, the `resources/`
class-folder (must stay), `MockLlmServer` try-with-resources variable, ~150 pre-existing core
IDE-scope JDT warnings, `-Xlint`-only diagnostics. Newly accepted exceptions go into that file.
