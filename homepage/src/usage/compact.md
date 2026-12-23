---
title: Conversation Compaction
description: How Peon AI Harness keeps context within budget — automatic and manual compaction
---

# Conversation Compaction

Every chat with an LLM grows the conversation history, and every model has a practical limit. Peon manages this with **compaction**: the model summarizes the conversation so far into a compact form, freeing context for new work without losing what matters.

## When compaction happens

Peon AI checks the context against your configured budget (**Auto compact after:** on the [Configuration](../setup/configuration.md#token-window) page, default 80 000 tokens) at two points:

| Context vs. budget | Before a turn | After a tool round |
|---|---|---|
| **Below 92 %** | Nothing | Nothing |
| **92 % – 95 %** | Nothing | The model gets a hint to hand over and compact itself |
| **95 % – 100 %** | Direct compact — your new message is *not yet* in the history, so nothing is lost | The model gets a hint to hand over and compact itself |
| **Above 100 %** | Direct compact (same as above) | Direct compact — the conversation is compacted immediately |

A failing compressor is reported and the turn continues without compacting.

### The model hands over itself

When the model calls `compactSession` with a **handover** — its own summary of goal, decisions, your instructions and the next step — that text **replaces the whole conversation**. No compressor model runs, and the model continues right after it. A missing or very short handover falls back to the compressor model. Either way the history afterwards is exactly one message: the compacted state.

::: tip
For coding, use a context of at least **64k tokens** — below that there is too little room between the hint and the budget for a good handover.
:::

::: tip
As the compact result also needs some space -- ensure you set the compact limit 5k tokens lower than your max context windows.
:::

![Compact](../assets/compact_settings.png)

## Configuration

- **Budget (threshold):** the **Auto compact after:** field on the [Configuration](../setup/configuration.md#token-window) page. This is the compact threshold, not the model's context window and not a send limit.
- **Compact model:** the **Compact** slot on the [Advanced Configuration](../setup/advanced-configuration.md#per-agent-model-selection) page — model, URL/Key, temperature, and think. Leave a field empty to inherit from the base model. Fast, smaller models (e.g. Haiku) work well here.
