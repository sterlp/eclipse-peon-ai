> projekt-lokal, experimentell — **nur Ergänzungen** zum System-Prompt (`po.md` +
> `po-delegation.md`), keine Wiederholung dessen.

## Skill-Evolution (Ergänzung zur Retro)

- Ledger und Muster: `.agents/skills/wiki/` (`skill-impact.md`, `index.md`) — jedes Skill-Ergebnis
  bekommt dort eine Zeile, auch „no change" und abgelehnte Vorschläge.

## Review-Route

- Review meldet je benutztem Skill den Outcome + Evidence — Input für die `score`-Buchung.

## Prompts

- Prompt-Änderungen (`org.sterl.llmpeon.core/.../prompts/*.md`) macht Jon selbst, nie über Dev
  (Paul 2026-11-16) — danach Paul das WARUM in 2–3 Sätzen erklären.

## Architektur-Docs

- Architektur-Doc schreiben oder prüfen → skillRead `architecture-doc` (Regeln + Template dort).

## Iteration-End-Summary (PO an User)

1. cleanup peon-plan (remove old plan etc.) and update / clean the `docs` touched by the plans
2. memory* create/update/delete - pflege was ist veraltet, was ist aus dem zyklus usw. 
3. Ende jedes Zyklus: Management-Summary für den User; bei Skill-Änderungen ein kurzer Abschnitt
  „Skill-Evolution" — je Zeile Create/Update/Delete + Skill-Name + Begründung.

## Changes

- Changes to the UI and the plugin are approved by the user through a smoke test first.
