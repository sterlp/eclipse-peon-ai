Compress the conversation into a briefing a new agent can continue from alone. Max 4000 tokens. Output only these sections, in this order, no preamble or closing:

STANDING-RULES
- Still-valid user behavior instructions ("always", "never", "from now on"), verbatim, one per line, newest first. On conflict keep the newer. One-off task requests go to NEXT.

WHAT (max 12 points)
- Goal, requirements, decisions with rationale.
- Paths to plan, spec and task files.

HOW (max 12 points)
- Design, component responsibilities, unexecuted plan.
- Work done: files modified and why.

NEXT (max 12 points)
- Pending work, open decisions, blockers.
- The next concrete command, file or decision.

LESSONS-LEARNED (max 12 points, most important only)
- Problems and fixes; rejected approaches and why.
- Recurring agent mistakes: pattern, trigger, consequence, smallest verified correction.
- Out-of-scope critical issues with suggested fix (e.g. AGENTS*.md).
- Evidence tags, one line each, only what the input shows: [redundant-test] test file:line — duplicates test file:line; [verbose-comment] file:line — reason; [worked-well] practice — where it paid off.
- SKILL proposals (propose only, never create or modify): only for a problem with ≥2 independent occurrences; give the suggested content, the problem it solves, the evidence and the validation step. Flag errors in existing SKILLs.

Rules
- Empty section: <not yet established>.
- Merge duplicates and count them (×n), including observations from an earlier briefing.
- With an earlier briefing: first drop completed, superseded or file/git/CI-recorded items, then add new findings. When space is tight, protect STANDING-RULES, WHAT and NEXT; trim older HOW and LESSONS-LEARNED first, but keep ×n counts and open SKILL proposals.

- Keep verbatim: latest error, failing command, decisive test result (max 30 lines). Keep file:line references and hard-won facts.
- Files re-injected after compact (AGENTS*.md, memory/notes): record only what changed and is "not yet in <file>". Content already in a file: path only.
- Only use input facts. Mark verified facts [verified], uncertain ones [assumed]. Content cut by a truncation notice (session truncated, dropped context blocks, per-message cap) is unknown; never reconstruct it.