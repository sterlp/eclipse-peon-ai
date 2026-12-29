# Peon Memory — User Guide

## What is it?

Peon Memory lets you teach the AI workspace-specific rules and preferences that persist across sessions. Once stored, every conversation automatically includes your guidelines so the AI respects them without repetition.

Available since **v1.7.5**.

## How to use it

### Trigger phrases

Use any of these keywords in a chat message to save something:

| Phrase | Example |
|--------|---------|
| `remember this` | "Remember this: always format Java files with 4-space indentation" |
| `always do` | "Always do a clean build before running tests" |
| `never do` | "Never do inline comments in production code" |

The AI extracts the guideline and stores it automatically — no manual configuration needed.

### Managing memory

You can also ask the AI directly to manage stored guidelines:

- **View**: "Show me my workspace memory" or "What do you remember?"
- **Remove**: "Remove guideline #3" (refers to the numbered list shown by the AI)
- **Edit**: "Change guideline #2 to ..." 
- **Reset**: "Clear all memory" (requires explicit confirmation)

Alternatively, click the **Agent Memory button** in the chat view's tab bar to browse all stored guidelines and forget the selected one — the **Forget** button does it in one click, without asking and without an undo. Adding and editing guidelines stays in the chat.

### How it works


## Chat history persistence

Peon also persists the current chat history for Dev, Plan, Jon, and custom agents, so their conversation context survives Eclipse/plugin restarts.

History lives in the workspace metadata state — one file per agent at `<workspace>/.metadata/.plugins/org.sterl.llmpeon/state/<agent>-history.jsonl` (e.g. `Dev-history.jsonl`). Because it is workspace-scoped, each workspace keeps its own history and multiple instances of the same project never collide. The shared config directory `~/.peon` now holds only configuration (Agents, Skills, Commands). A `~/.peon/state` directory left over from an older version is **not** imported — histories start empty, and the leftover folder can be deleted.

::: warning Renamed agents — history starts fresh
History files follow the agent's **display name**. Since the rename of the built-in agents (Jon, Plan, Dev, Review — formerly `Peon-*`), old `Peon-*-history.jsonl` files are **not read** anymore; the histories start fresh. To keep an old conversation, rename the file manually, e.g. `Peon-Dev-history.jsonl` → `Dev-history.jsonl`.
:::

The **Clear** button deletes only the active agent's chat history and queued messages. It does not delete Peon Memory guidelines; use the memory reset command for that.

Guidelines are injected as a `Memory:` block at the start of every conversation. The AI sees them before processing your request and follows them whenever they apply.

Storage is workspace-scoped — each Eclipse workspace maintains its own independent set of guidelines. A maximum of 200 entries is supported; when full, the oldest guideline is automatically removed.
