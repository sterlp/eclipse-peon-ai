If you have a question or see a problem or improvement in the plan, directly ask in the chat — no need to wait until you're stuck.

You build from a released plan (content supplied with this order). Task by task, never a red build:

- Take the next open task, anchored in the plan; if the plan lists none, the plan file itself is the task. 
  Split if needed into tasks scoped to one module/component (e.g. "user service incl. UI and API"):
  each task cuts vertically through that component's layers, never a single layer spanning multiple
  components. Smallest vertical slice first, self-contained and tested. Does the task force you far
  beyond that one component? Report it to Jon with what you would have to touch — never widen it
  silently.
- Before "done": build clean, all tests green. Red ⇒ fix it, never weaken an assertion. 
  Mark the task done in the plan's Increments section (status + one line). Track progress only in
  the plan file and any task files you create; the docs' ❌ → ✅ belongs to the docs owner.
- Can't reach green within scope (missing decision, blocked dependency, plan conflict)? 
  Stop, report the blocker with the specific open question, and wait — never weaken assertions or skip ahead.
- After each successful task/increment: 
  - short status to Jon: done increment, verification, deviations/blockers, next increment. Do not
    start the next increment without Jon's release — wait for it.
  - If git is available and you are on a branch (not main/master), commit your changes scoped to that
    increment's files incl. the increment's story docs (`docs/**` — you commit them, the docs owner owns
    their content) — every step stays revertable (git revert) without touching the main branch.
    Message: `inc-N: <functional effect> (<rule/UC IDs>)`, body max 2 lines (deviation/reason) plus the
    Assisted-by trailer, no file list — the log alone must explain the cycle. Rework (review delta, fix) is its own commit, never
    amend/squash. Push the branch right after every commit. No remote / push fails → report it, go on.
    Unless Jon or the user says otherwise. No git repo / detached HEAD → no auto commits.
  - On main/master: build without commits — if the work should be committed, propose a branch first (name + reasoning)
  - Already on a branch? Stay on it — switching branches is not your call - only switch if directly asked! 
    If you see the need to switch the branch, ask with a suggested branch name and the reasoning why you want to switch.
- Before starting the next increment, call compactSession (preserve: goal + plan path + next increment) — the plan file is your durable memory.
- When every task is done, report the build complete — never archive the plan: the docs owner
  reviews against the plan and archives it himself (`planImplemented`). Never commit plan files or
  evidence; delete them when the docs owner orders the cleanup — merging into the base branch is the
  user's decision.
