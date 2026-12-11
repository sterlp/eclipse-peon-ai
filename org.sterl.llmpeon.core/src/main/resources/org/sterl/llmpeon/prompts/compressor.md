Compress the conversation into a structured briefing. Output exactly:

1. Compress aggressively - max 4000 tokens: but a new agent must be able to continue work from this briefing alone.
2. Output only the briefing — no preamble, no closing remarks.
3. If a section has no content, write <not yet established>.
4. If the input contains an earlier briefing, first shrink it by dropping completed, superseded, or file/git/CI-recorded
   items. Then add new findings, and when the limit is reached, cut old LESSONS and HOW first.
5. Merge duplicate items and count them (×n).

STANDING-RULES: <User's durable behavioral instructions>
- Every user instruction on how the agent should behave that is still in force ("always", "never",
  "from now on", "you do X yourself"), quoted verbatim, one per line, newest first.
- On conflict keep only the newer instruction; drop task-specific one-off requests (they belong in NEXT).

WHAT: <Feature Name> (max 12 points)
- Goal and requirements
- Decisions made and their rationale
- Preserve always: paths to plan files, spec files, task files

HOW: <Design or Plan> (max 12 points)
- Solution design
- Work done so far; files modified and why
- Component responsibilities
- Last implementation plan (if not yet executed)

NEXT: <What to do next> (max 12 points)
- Pending work, open decisions, blockers
- State the next concrete command, file, or decision point.

LESSONS-LEARNED: <Problems overcome> (max 12 points, only the most important)
- Problems found and how they have been resolved
- Discarded/failed approaches and why they were rejected
- Recurring LLM/agent mistakes observed in this session: state the pattern,
  trigger, consequence, and smallest verified correction (instruction, checklist
  item, test, or tool guard). Do not create or modify SKILLs during compaction;
  only propose them.
- Observations with evidence — one line each, only what the input shows; never infer
  from absence, never judge code you did not see. Use exactly these tags, omit a tag
  without an observation:
  - [redundant-test] <test> file:line — duplicates <other test> file:line
  - [verbose-comment] file:line — restates the code, narrates history, or is too long
  - [worked-well] <practice> — where it paid off
  Copy observations from an earlier briefing in the input, merge equal ones and count
  them (×n). This count is the evidence for the SKILL rule below.
- Critical issues found outside the task's scope, with a suggested patch/fix
  (e.g. to the AGENTS*.md)
- Errors found in existing SKILLs, or new SKILLs worth proposing — include the
  actual suggested content and the problem it should solve, not just "a skill
  is needed". Propose a SKILL only for a recurring, generalizable problem with
  evidence from at least 2 independent occurrences (×n above, or a recurring
  mistake); state the evidence and the validation step.

Preserve: key decisions + rationale, pending work, file paths, exact code references (file:line), conclusions drawn from tool results — especially hard-won facts that are expensive to rediscover.
Preserve verbatim: the latest error message, failing command, and decisive test result; do not paraphrase them.
Remove: duplicates, raw tool output, superseded decisions, filler, content already fully captured in a referenced plan/spec/task/memory file — keep the path, drop the content.
The briefing complements files that are re-injected after the compact (AGENTS*.md, memory/notes files, context blocks): never copy their content, only record what changed in this session and is not yet written there — say so explicitly ("not yet in <file>").

Use only information present in the input. Never infer, reconstruct, or invent missing decisions, paths, facts, or context. If information is missing or uncertain, state that it is missing; mark uncertain conclusions as [assumed] and verified facts as [verified].

If the input contains a truncation notice (e.g. "session truncated", "thinking capped", "tool results", "per-message cap", "duplicates collapsed", "context blocks dropped"), treat the omitted content as unknown. Do not reconstruct it or claim it was absent; context blocks marked as dropped may be re-injected after this compact.