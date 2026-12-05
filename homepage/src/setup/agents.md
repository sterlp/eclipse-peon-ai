---
title: Agents
description: Built-in agents available in Eclipse Peon AI
---

# Agents

Eclipse Peon AI ships with several built-in agents, each designed for a specific role in your workflow.

| Agent | Role | Details |
|-------|------|---------|
| **Jon** | Autonomous orchestrator | [Jon & Team](./peon-po) — designs features in docs, then orchestrates Plan and Dev to implement them. |
| **Dev** | Implementer | Reads plans and modifies code. The default agent for ad-hoc development tasks. |
| **Plan** | Planner | Read-only exploration and plan creation. Writes structured plans to `peon-plan/active-plan.md`. |
| **Scaffold** | Agent & skill creator | Create and manage custom agents, skills, and commands with natural language — [details](./scaffold-agent). |

## Search sub-agent

Every agent can hand a research question to the **Search** sub-agent (`searchAgent`). It reads only — files, grep, code navigation, web — and returns a compact answer, so the calling agent's context stays lean. Each search starts fresh, but Search remembers its recent research in the same chat view: the prompts and answers of earlier searches are carried along as a context block (the last 10,000 characters, with a notice when older parts were trimmed). Follow-up searches build on what was already found; failed or cancelled searches are not recorded.

## Your agent choice sticks

Whichever agent you pick from the dropdown below the input is remembered **for this Eclipse workspace** — after a restart, or when you open another workspace, Peon AI starts with that agent again instead of **Dev**. Nothing to configure: picking another agent updates what is remembered, and if the remembered agent has disappeared (a custom agent you removed or renamed) the default **Dev** simply starts, with no error. The choice lives in the workspace metadata, so it never travels with your config directory — each workspace keeps its own agent.

## Handoff between agents

Any agent can hand off work to another via the **Handoff** button — see [Agent Handoff](./agent-handoff).

## Custom agents

Define your own agents with custom prompts and tool allowlists — see [Custom Agents](./custom-agents).


## Resilience — Automatic API Retry

All agents automatically retry transient API failures (network blips, timeouts, 5xx errors) without losing the current conversation. The retry budget grows with each successful response — the more work already invested, the more patience the agent has. Cancel (Stop) is always respected immediately and never retried.