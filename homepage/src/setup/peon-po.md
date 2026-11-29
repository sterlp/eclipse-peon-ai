---
title: Jon & Team
description: Autonomous feature development with the Jon orchestrator
---

# Jon & Team

**Jon** is an autonomous orchestrator that designs features in your project's `docs/`, plans the implementation, and drives the build — all without you babysitting the process.

## How it works

1. **Describe a feature** — tell Jon what you want. He designs it directly in your project's `docs/` folder (business rules, BDD scenarios, ADRs).
2. **Review the design** — Jon acts as a skeptical guardian of the docs, keeping them coherent and always representing the desired state (SOLL) vs current state (IST).
3. **Plan & Build** — once you're happy with the design, Jon orchestrates his team:
   - **Plan** explores your project and writes a structured implementation plan.
   - **Dev** reads the plan and implements the changes.
   - **Review** checks the result independently — plan, code and docs against each other — and reports deviations without fixing them.
4. **Review & Learn** — Jon reviews the built code against the plan and docs, then captures learnings for next time.

```
User: "Add MCP support for web search"
  → Jon designs it in docs/mcp-web-search.md
  → Jon plans the implementation
  → Jon implements via his team
  → Jon reviews and closes the cycle
```

## Key principles

- **Docs-first:** Features are designed in `docs/` before any code is written.
- **Autonomous loop:** Plan → Review → Build → Retro — Jon drives the cycle with his team.
- **Skeptical guardian:** Jon keeps the docs honest, always distinguishing SOLL from IST.
- **Non-blocking:** Chat stays active while Jon works. Messages are queued and processed in order.

::: tip
Jon is opt-in. Dev remains the default agent for quick, ad-hoc tasks.
:::

## Jon runs his own shell

Jon measures before he decides, and a measurement is often one command: `git show --stat`, `git log --oneline`, a `grep -c`, a single test count. He runs those himself — routing them through the team would put an interpretation layer between him and the fact, and the detour costs the context your conversation and the design live in. Anything broad — reading many files, a build, a project-wide search — still goes to Dev, Review or the search agent, who bring their own context.

Whether a command asks you first is the **Shell Command Confirmation** setting in the Peon AI preferences, and it applies to Jon exactly as it does to his team:

| Setting | Jon | Dev · Plan · Review |
|---|---|---|
| **Not Required** (default) | runs, no question | runs, no question |
| **Except in Jon / autonomous mode** | runs, no question | asks you |
| **Always Required** | asks you | asks you |

Every command Jon runs shows up in the chat as a tool line with its duration, so you can follow what he actually did. One honest caveat: the shell is not bound by the docs-only write boundary that keeps Jon's file tools in `docs/` — a command can write anywhere your own user can. If you want to approve each of his commands, choose **Always Required**.


## Status indicators

When Jon is active, the header shows the status of his team members:
- **Jon** — the orchestrator
- **Plan** — the planner
- **Dev** — the implementer
- **Review** — the independent reviewer

Each shows a status indicator (idle / working / done) so you can see who's doing what.
