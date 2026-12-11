---
title: Conversation Compaction
description: How Peon keeps context within budget — automatic and manual compaction
---

# Conversation Compaction

Every chat with an LLM grows the conversation history, and every model has a practical limit. Peon manages this with **compaction**: the model summarizes the conversation so far into a compact form, freeing context for new work without losing what matters.

## When compaction happens

Peon checks the context against your configured budget (**Auto compact after:** on the [Configuration](../setup/configuration.md#token-window) page, default 80 000 tokens) at two points:

| Context vs. budget | Before a turn | After a tool round |
|---|---|---|
| **Below 95 %** | Nothing | Nothing |
| **95 % – 100 %** | Direct compact — your new message is *not yet* in the history, so nothing is lost | The model gets a hint to compact itself |
| **Above 100 %** | Direct compact (same as above) | Direct compact — the conversation is compacted immediately |

A failing compressor is reported and the turn continues without compacting.

## Configuration

- **Budget (threshold):** the **Auto compact after:** field on the [Configuration](../setup/configuration.md#token-window) page. This is the compact threshold, not the model's context window and not a send limit.
- **Compact model:** the **Compact** slot on the [Advanced Configuration](../setup/advanced-configuration.md#per-agent-model-selection) page — model, URL/Key, temperature, and think. Leave a field empty to inherit from the base model. Fast, smaller models (e.g. Haiku) work well here.

## Manual compaction

Click the **Compact** button in the action bar. The button shows your current usage and the budget:

```
56% used, 45k/80k — click to compact the conversation
```

The button is disabled while an agent is working and when usage is below 1000 tokens.

Each worker in the [Agent Team](agents.md) has its own compact button — see that page for details.

## What the chat shows after a compact

When the agent you are talking to finishes compacting, the chat rebuilds from the compacted memory: the summary stays visible, the old transcript leaves the view (condensed, not lost). An automatic compact before your question is answered reports only after your question has been added, so what you just asked stays on screen.

For the full picture — the `🗜 <agent> compacted: …` line, live streaming, per-worker compact buttons, and the difference between Compact and Clear — see [Agent Team](agents.md).

<!-- TODO Paul: Screenshot Compact-Button/Tooltip -->
