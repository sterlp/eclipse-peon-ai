# Known-benign warnings — llmpeon (accepted exceptions)

Read this BEFORE triaging build/IDE warnings: everything listed here is accepted — fix real NEW
warnings only. Keep this list current when a new exception is accepted.

**Measured 2026-11-29 (`eclipseBuildProject` core + plugin + test fragment + feature): 4 warnings, 0
errors.** The text that stood here before claimed ~150 pre-existing core IDE-scope JDT warnings and
11 plugin null-type-safety warnings — both are **false** at current HEAD (core 2, plugin 1, test
fragment 0). Re-measure with `eclipseBuildProject`; never trust a count in this file.

Accepted exceptions:

- core ×2 unused imports (`CompactResult.Stats`, `java.time.Instant`) in `AgentsTool.java` — Paul's
  WIP; clears with his commit, do not "fix" it.
- plugin ×1 `build.properties`: "The class folder 'resources/' is not associated to any output
  library entry" — **must stay**: `ChatMarkdownWidget` loads `chat.html` via classloader AND OSGi
  `FileLocator`; dropping the entry risks breaking the chat view at IDE runtime.
- feature ×1 `feature.xml` id `llmpeon-feature` — PDE wants dot-separated tokens; the released id is
  deliberate, do not rename.

Not counted above (a `-Xlint` build shows them, the default build/IDE view never does): this-escape,
upstream manifest `Class-Path` quirks — not re-checked since 2026-09-10.
