# ADR-0024: Jon slaves are RAM-only; Jon is durable; the durable handoff is the plan file

**Status:** Accepted

## Context

Jon drives his **own** Plan and Dev instances (see
[po-agent-jon.md](../../org.sterl.llmpeon.core/docs/po-agent-jon.md), Increment 2). Every persisted agent in Peon writes a
`FileAgentHistoryStore` (one JSONL per agent `NAME`, [ADR-0019](0019-jsonl-agent-history-store.md)).
Naively giving Plan and Dev the same treatment raises two problems:

- **Clobber.** Plan and Dev reuse the standalone `AiPlanAgent` / `AiDevAgent` `NAME`s, so a shared history
  file would collide with the user-selectable Plan/Dev agents' own history.
- **Persistence semantics.** An agent's chat is *transient reasoning in service of Jon* — it is not a
  user-facing conversation worth restoring across restarts. Persisting it as JSON blurs that boundary
  and leaks Jon's internal delegation into the on-disk state.

## Decision

**Jon persists; Plan and Dev do not.**

- **Jon** keeps his durable `FileAgentHistoryStore` (3-arg constructor) — his state survives restarts.
- **Slaves** are built with the **2-arg** `AiPlanAgent` / `AiDevAgent` constructor: a plain in-memory
  `ThreadSafeMemory`, **no** `FileAgentHistoryStore`, **no JSONL / no JSON of any kind**. They are lazy
  persistent singletons **in RAM** for the duration of a Jon session and reset on app restart.
- The **durable handoff artefact is the active plan** `peon-plan/active-plan.md` (written by Plan's
  `ProjectPlanTool`). Jon reviews it; its **content** rides with the build order, its **path** stays in
  the team's standing orders. Because the durable state lives in the file
  plus Jon's own persisted memory, losing their RAM context on restart is recoverable: Jon
  re-dispatches from the plan file.

## Consequences

- The shared-`NAME` clobber concern disappears **by construction** — there is no agent history file at
  all (supersedes the earlier "distinct history files" idea in R9).
- App restart drops in-flight agent context; acceptable because the plan file + Jon's state are the
  durable record. A persistent-agent variant is explicitly a **later** option ("first step").
- Agent wiring stays layer-injected via the agent factory: core tests inject disk-tool RAM agents, the
  plugin injects Eclipse-workspace-tool RAM agents — Jon-in-core remains testable headless.