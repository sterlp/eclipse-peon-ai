# Skill-Evolution-Loop

**Ziel:** Skills müssen ihren Token-Wert beweisen — minimaler Extra-Token-Aufwand, CRUD über den
Lebenszyklus (Create/Read/Update/Delete), und der Loop selbst kann reifen. Jedes Projekt
entwickelt seine eigenen Skills unter `.agents/skills` (siehe [project-skills.md](project-skills.md));
generische Passagen aus AGENTS*.md wandern schrittweise dorthin.

**Basis:** Grund-Loop im Built-in-Prompt `po-delegation.md` (R6). Optional der globale Skill
`skill-evolution` (`~/.agents/skills`) und das Wiki `.agents/skills/wiki/` (Patterns + accepted/rejected History in `skill-impact.md`);
projekt-lokale Zusätze in `AGENTS-JON.md`/`AGENTS-DEV.md`.

## Business Rules

### Read — Nutzung sichtbar machen

- **R1 ✅** `skillRead`/`skillReadFile` liefern einen kurzen Usefulness-Footer (max
  ~2 Zeilen, Token-Disziplin): *Reporte in deiner Antwort — hilfreich? falsch/veraltet/
  unvollständig? obsolet?* Kein neues Tool, reiner Text-Hook am Read-Ergebnis.
  - GIVEN ein Agent liest einen Skill WHEN das Ergebnis gerendert wird THEN endet es mit dem
    Usefulness-Report-Aufruf
- **R2 ✅** Read-only-Agenten (Plan, Review) reporten den Outcome **im Reply**;
  Schreibende (Dev, `ALLOW_ALL`) können zusätzlich in-place fixen — liest Dev via
  `skillRead`, fixt er im selben Turn. *(AGENTS-JON.md/AGENTS-DEV.md 2026-09-09)*
- **R3 ❌** Was hilft, wird gelernt — ein Zähler je Skill: Frontmatter `score` in der SKILL.md,
  ein neuer Skill startet mit `1`. In der Retro bucht Jon je Zyklus und benutztem Skill
  höchstens ±1 nach den Footer-Meldungen der Agenten (R1): geholfen +1, hinderlich −1.
  `0` → umschreiben (bleibt `0`), `−1` → löschen. Korrekturen sind jederzeit erlaubt und ändern
  den Zähler nicht. Neu angelegt wird höchstens ein Skill je Zyklus und nur für eine gelöste,
  wiederkehrende Aufgabe, nie für einen Fehlschlag ohne Lösung; kurz halten (Prozedur, keine
  Traces), lieber straffen als anhängen. Den Inhalt schreibt Dev, den `score` bucht Jon (Paul
  2026-11-30; der Zähler steuert Umschreiben/Löschen, die Obergrenze verhindert das Verstopfen).
  - GIVEN zwei Agenten schlagen im selben Zyklus je einen neuen Skill vor WHEN Jon die Retro macht
    THEN entsteht höchstens einer, der andere wird verworfen oder bleibt für einen späteren Zyklus
  - GIVEN ein Skill mit `score: 1` WHEN ihn ein Agent im Zyklus zweimal als hilfreich meldet
    THEN steht nach der Retro `score: 2`
  - GIVEN ein Skill mit `score: 1` WHEN ihn ein Agent als hinderlich meldet THEN steht nach der
    Retro `score: 0` und Jon lässt ihn umschreiben
  - GIVEN ein umgeschriebener Skill mit `score: 0` WHEN er wieder als hinderlich gemeldet wird
    THEN wird er gelöscht
- **R4 ✅** Review meldet im Review je benutztem Skill den Outcome (R1) + Evidence — ein
  Checklist-Punkt, kein eigener Loop. *(AGENTS-JON.md)*
- **R5 ✅** Änderungen an Skills (Create/Update/Delete inkl. Begründung in einer Zeile)
  nimmt Jon in das **Iteration-End-Summary** auf — kurzer Abschnitt „Skill-Evolution" als
  Management-Summary für den User nach jedem Zyklus.
  - GIVEN ein Zyklus endet WHEN Jon das Summary schreibt THEN enthält es bei Skill-Änderungen
    den kurzen Abschnitt; ohne Änderungen entfällt er
- **R6 ❌** Der Grund-Loop (R3; Quellen: Skill-Meldungen der Agenten sowie generische
  AGENTS*.md-Passagen, die schrittweise in Projekt-Skills unter `.agents/skills` wandern) steht im
  Built-in-Prompt `po-delegation.md` (Retro). Er läuft damit in jedem Projekt, auch ohne den
  optionalen Skill `skill-evolution` und ohne Wiki (Paul, 2026-11-09); gibt es den Skill, folgt Jon
  ihm — er setzt denselben Loop um und ergänzt Wiki, Ledger und Evidenz-Gate. Projekt-lokal in `AGENTS-JON.md`/`AGENTS-DEV.md` bleibt nur, was darüber
  hinausgeht.
  - GIVEN ein Projekt ohne `.agents/skills/wiki` WHEN Jon die Retro eines Zyklus macht THEN bucht
    er den `score` jedes benutzten Skills und lässt neue oder umzuschreibende Skills von Dev in
    `.agents/skills` schreiben
- **R7 ✅** Retro-Relation („memory vs. Skill"): cross-projekt-dauerhafte
  Verhaltensregeln → memory*-Tools; projekt-lokale, wiederverwendbare Prozeduren → Skill. Keine
  Doppelhaltung desselben Inhalts. *(AGENTS-JON.md)*

## Umsetzungshinweise

- R1 ✅ = `SkillTool`-Footer (inc-1).
- R2–R5, R7 ✅ = AGENTS-JON.md (neu, 2026-09-09) + AGENTS-DEV.md-Ergänzung — kein Java.
- R3, R6 = Prompt-Text in `po-delegation.md` (Retro), kein Java; `score` wertet kein Code aus.
- Ledger-Pfad konventionsgetreu: `<repo>/.agents/skills/wiki/skill-impact.md` (seit Story B
  tatsächlich dort; `wiki/` hat kein SKILL.md → wird vom Scan ignoriert, bleibt als Ledger-Dir).
- Token-Budget: Footer ~2 Zeilen; Loop-Anwendung kostet nur im Review-Schritt — kein per-Turn
  Overhead.

## BDD-Test-Mapping (Plan-Nachweis je Regel)

| Regel | Test (vorgeschlagen) |
|---|---|
| R1 | `SkillToolTest.skillReadAppendsUsefulnessFooter` (+ not-found footer-frei AND-step) |
| R2–R7 | Prompt/Verhalten — manuelle Verifikation (AGENTS-*-Konvention, wie Prompts-Konvention) |
