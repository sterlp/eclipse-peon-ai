# ADR-0080 — Chat-Modell-Combo: kein Flush in `refreshModelSelector()` (die Preferences-Box ist modal)

**Status:** Accepted (2026-11-21, Paul — Messlauf 2026-11-20)

**Context.** R-ML5 (`org.sterl.llmpeon/docs/model-loading.md`) verlangt den Flush offener
Combo-Eingabe vor dem Agentenwechsel. Offen war, ob **jede** der fünf
`refreshModelSelector()`-Aufrufstellen (`AIChatView.java:442/483/505/538/545`) vorher flushen muss,
weil `show()` → `setModel()` → `setText()` (`ChatModelComboWidget.java:61-69`,
`ModelComboWidget.java:85`) einen unbestätigten Feldeingabetext bedingungslos ersetzt.
Eine Messung im PDE-Harness hatte gezeigt: Wert ins Feld geschrieben, Preference-Node geflusht, Text
wurde `""` und nichts wurde gespeichert — daraus wurde „echter Datenverlust" abgeleitet.

**Decision.** Nicht gehärtet. `commitPending()` bleibt beim einen Aufrufer
`AIChatView.onAgentChange` (`:502`) — genau dort, wo die Plattform-Reihenfolge von
`FocusOut`/`Selection` tatsächlich unzuverlässig ist (Grund für den #173-Revert, R-ML5). Kein
Flush im Refresh-Einstiegspunkt, keine Tests je Refresh-Pfad.

**WEIL — die Eclipse-Bedingung, die die Messung ungültig macht:** Die Preferences-Box ist **modal
für den Workbench**. Wer sie öffnet, muss den Klick aus dem Chat-Combo heraus machen → `FocusOut`
flusht vorher; solange sie offen ist, ist die Chat-View nicht bedienbar. Der Zustand
„unbestätigte Chat-Eingabe **und** ein Settings-Schreiben" ist durch **keine** Nutzer-Geste
herstellbar — die Messung hat ihn programmatisch erzwungen (`prefs.flush()` aus einem Test) und
damit einen Zustand geprüft, den es nicht gibt. Verifiziert gegen Pauls Live-Nutzung: Reload-Button
= `fetchModels()` (hält den Text per `ModelComboWidget.java:154/158`), Wegklicken = `FocusOut` →
Commit → der Refresh zeigt den gerade gespeicherten Wert.

**Consequences.**
- Der überschießende `setText` in `refreshModelSelector()` bleibt. Erreichbar wäre er nur durch
  einen Config-Schreiben **von hinten** (Agent/Tool schreibt Config, während jemand ins Feld tippt)
  — bewusst hingenommen, kein Defekt, kein Test.
- **Messungen an UI-Zuständen müssen über eine echte Geste entstehen.** Ein künstlich hergestellter
  Widget-Zustand ist kein Beleg — dritte Spielart der ehrlichen Tests (siehe Skill `test-honesty`).
  Diese Messung hat einen Plan und eine Empfehlung von Jon ausgelöst, bevor sie widerlegt war.
- Der PDE-Harness kann Fokus **nicht** beobachten: `Display.getFocusControl()` ist `null` (auch nach
  `forceFocus()`, gemessen 2026-11-20). Fragen der Event-**Reihenfolge** bleiben Manual-Smoke, nie
  Testbeweis.
- Skill `eclipse-preferences` §6 (Deferred-commit widgets) bleibt als allgemeiner Fallstrick
  bestehen, ist aber nicht als Behauptung zu lesen, unser Chat-Combo verliere Eingaben bei
  Nutzer-Gesten.
