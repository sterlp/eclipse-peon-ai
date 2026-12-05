---
title: Context Selection
---

# Automatic Context Inclusion

When you work with Peon AI, information about your current workspace is automatically included in every chat message. You don't need to attach files or specify paths manually.

## What Gets Sent

| Element | Source | How It Appears |
|---------|--------|---------------|
| **Project** | Active Eclipse project | Project name, paths, natures, entry files, nesting, and plan (if present) |
| **Selected File** | File shown in your editor (or nothing if no file is open) | Full file path |
| **Text Selection** | Highlighted code/text | Code snippet with line numbers |

## How It Works

1. Select or open a file in the Eclipse editor
2. The status bar shows which project and file are active
3. Every message you send includes this context automatically
4. The AI can reference "the selected file" without you naming it

![Context selection](../assets/context-selection.png)

> *The status bar displays your current project and selected file — both are included in chat context.*

## Example Workflow

1. Open a Java class in the editor
2. Ask: _"What does this code do?"_
3. The AI knows which file you're referring to and responds about that specific code

No need to say "in UserContext.java" — it's already included.

## Verification

Hover over the file name in the status bar to see a tooltip confirming automatic inclusion. You can also check that the AI sees your context by asking about "the selected file" — if it responds with information about your current file, the context is being sent correctly.

## Name Your Project Like Its Folder

**Recommendation: give the Eclipse project the same name as its folder on disk.**

Peon AI has two tool families, and they speak different path dialects:

| Family | Expects | Example |
|---|---|---|
| `eclipse*` | workspace path | `/my-project/src/Main.java` |
| `disk*` | absolute filesystem path | `/Users/me/dev/my-project/src/Main.java` |

Every message tells the AI both, so it can pick the right one:

```
User selected project: my-project
Eclipse path: /my-project → eclipse* tools (all workspace files)
Disk path: /Users/me/dev/my-project → only disk* and shell workDir; /my-project/… is NOT a disk path
Natures:      java, maven
Files: /my-project/pom.xml, /my-project/AGENTS.md
Plan: /my-project/peon-plan/active-plan.md
```

If the two names **differ** — say the project is called `my-project` but lives in
`/Users/me/dev/some-other-folder` — a model may hand the workspace path to a `disk*` tool. That
path does not exist on disk, and the tool answers with an honest error rather than guessing:

```
File not found: /my-project/README.md also not in /Users/me/dev/some-other-folder
```

Nothing is broken and nothing is silently read from the wrong place — but the model has to notice
its mistake and retry, which costs a round trip. To shorten that, `diskReadFile` and
`eclipseReadFile` append up to three `Did you mean:` paths when a file with the same name exists
elsewhere in their own search scope — they suggest, they never read the other file. The tools
deliberately do **not** translate workspace paths into disk paths: a project named `docs` or `tmp` would make `/docs/file.md` a valid
path in *both* dialects, and a guess there could silently open the wrong file.

Matching the two names removes the ambiguity entirely.

## Nested Projects (Monorepos)

If Eclipse projects are nested inside each other, the same file is visible under several
projects. Your project context then names the nesting — one line per direction — and the
tools (`eclipseSearchFiles`, `eclipseGrepFiles`) return the file exactly once, under the
most specific project. An explicitly selected project scope stays authoritative: results
keep the paths of the project you searched.

## Pinning Your Project

If you navigate between files in different projects, the active project may change. Use the **pin button** (📌) in the status bar to lock your current project:

- Click 📌 to pin — navigation won't change the active project
- Click again to unpin — project follows your file selection

This is useful when you want to keep working on one project while browsing files elsewhere.

## Drag-and-Drop Files

You can also drag and drop files from Eclipse Explorer or your file system directly into the chat input to include additional context as `@path` references.
