---
title: Installation
description: How to install Eclipse Peon AI
---

# Installation

::: info Eclipse 2026-09
Peon AI is built and tested against the Eclipse 2026-09 target platform. Eclipse 2025-12 should
work too; the one limitation measured there — a Java reference search failing with an upstream JDT
bug — is described in
[Troubleshooting](/setup/troubleshooting#reference-search-fails-on-eclipse-older-than-2026-09).
:::

## Eclipse marketplace  (Recommended)

- [Peon AI on eclipse marketplace](https://marketplace.eclipse.org/content/peon-ai)

## OpenAI

![OpenAI setup](../assets/open-ai-setup.png)

- Models: https://platform.openai.com/docs/models
- Keys: https://platform.openai.com/api-keys

## Update Site

Install directly from Eclipse:

1. Go to **Help > Install New Software**
2. Click **Add...** to add a new repository
3. Enter the update site URL: `https://sterlp.github.io/eclipse-peon-ai/`
4. Select "Eclipse Peon AI" from the list
5. Click **Next** and follow the installation wizard
6. Restart Eclipse when prompted

![Install](../assets/install.png)

## Requirements

- Eclipse 2026-09 or newer
- Java 21
- An LLM provider (Ollama recommended for local use)

## After Installation

1. Go to **Window > Show View > Other...**
2. Search for **"AI Peon"** (or expand the **AI** category)
3. The chat view will appear in your workbench