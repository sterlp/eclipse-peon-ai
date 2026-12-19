# Ask User Tool — Design

## Business Requirements

- The LLM can pause mid-task and ask the user a clarifying question with optional predefined answer choices.
- The user can always override predefined choices with free text.
- One question per tool call; displayed inline in the chat view (no dialog).
- Cancelling (the stop icon or a job interruption) ends the current run: the tool throws, the model
  never receives an answer and cannot continue on it. There is no `[canceled]` result for the model to
  react to (Paul 2026-12-19). The stop icon therefore means the same thing here as in the chat input.
- **Queue-Safety:** The `AskUserTool` blocks the agent thread via `CountDownLatch`, guaranteeing the next user input is treated as the direct answer — preventing queued messages from interrupting the LLM's line of thought or misaligning with the question.

## Interaction Design

While a question is pending the normal input area is replaced by the question widget:

```
┌─────────────────────────────────────────────┐
│ [Question text label]                       │
│                                             │
│ [ Predefined answer A            ]   [✎]    │
│ [ Predefined answer B            ]   [✎]    │
│                                             │
│ [Text input, auto-grow]        [■][▶]      │
└─────────────────────────────────────────────┘
```

Each predefined answer is a native **push button** (no `SWT.FLAT`) — a click submits that answer immediately (R-UI2).
Beside it a small **edit button** (edit icon `icons/edit.svg`, Tooltip "Edit answer") copies the answer text into the
text field and sets focus, so the user can refine it. The text field stays the free-text path;
the **Answer** button (and `Ctrl/Cmd+Enter`) always submits whatever is in the text field.
On submit the normal input reappears and the LLM receives the answer string.

The free-text field is deliberately borderless and takes the height of the button column beside it
(Cancel + Answer) — the same look as the chat input. No border and no separator around it: this is
the agreed look (Paul 2026-12-18), not a defect, and it is not to be "fixed".

## UI Rules

### R-UI1: Frage vollständig sichtbar ✅ (User 2026-09-06, E2E-Regression — gebaut inc-3)
Wenn das Question-Widget erscheint, ist die Frage-Nachricht im Chat **vollständig sichtbar** —
nichts davon wird vom (potenziell höheren) Widget verdeckt.

- **GIVEN** das Question-Widget wird angezeigt **WHEN** die frage tragende Chat-Nachricht
  gerendert ist **THEN** das Widget (mit Optionen) wird **nach** der Nachricht aufgebaut und
  der Chat scrollt ans Ende — die letzte Zeile der Frage ist lesbar
- **GIVEN** das Widget inkl. Optionen ist höher als der freie Bereich unter der Frage
  **WHEN** gerendert **THEN** endet der View auf der Frage, nicht auf dem Widget — kein
  verdeckter Teil der Frage
- **Umsetzung (gebaut):** finaler Scroll-to-bottom **nach** Widget-Completion über das
  Chat-Widget (`ScrollToBottomCommand` → chat.html `scrollToBottom()`, aufgerufen in
  `AIChatView.showQuestion` nach den Layout-Calls). Kein automatisierter Test möglich
  (SWT-Browser, kein Harness) — manuelle Verifikation: Frage mit Widget > Input-Höhe
  erzeugen, letzte Zeile der Frage muss lesbar sein.

**Regression-Historie:** Beim Question-Widget-Erscheinen wurde die Nachricht erneut in
chat.html eingefügt und die Optionen danach gebaut — ragten die Optionen über die
Input-Höhe hinaus, verdeckten sie einen Teil der Frage.

### R-UI2: Direct Answer Buttons ✅ done (2026-12-15, User-Smoke)
Each predefined answer is rendered as a native **push button** (`SWT.PUSH | SWT.LEFT`, measured
2026-12-18 — no `SWT.FLAT`, and no CSS of its own: the style class sits on the row composites, never
on the buttons). A click submits the answer **immediately** — without selecting and a separate
Answer click.

- **GIVEN** predefined answers **WHEN** the user clicks an answer button
  **THEN** exactly that answer text is returned to the tool (like a submit)
  **And** a second click on a (still visible) button has no effect
- **GIVEN** a click on the **Edit button** (edit icon, tooltip "Edit answer") next to an
  answer button **WHEN** clicked **THEN** the **full** answer text moves into the text field,
  gets focus and the **caret sits at the end of the text** — nothing is submitted
- **GIVEN** each answer button **fills the width of its row** so every row ends at the same right
  edge (R-UI4) and stays **at most 3 lines** high (R-UI3) — the text budget is the row width
  minus the edit column, and only beyond that is truncated with `…`. The limit adapts to the
  window size (resizing shortens/extends the buttons accordingly). No fixed pixel limit
  (e.g. 300 px). Each answer button's tooltip shows the full answer **only while its text is
  truncated** (no tooltip when the button shows the full text); the edit button tooltip is
  exclusively "Edit answer".
- The radio list and the "Enter own answer" option are gone — free text still comes from the
  text field (+ Answer/Ctrl+Enter). Cancel button and R-UI1 scroll behavior unchanged.

### R-UI3: Multi-line Answers, Height-Capped Scrollable Area ✅ done (2026-12-16, User-Smoke; specified 2026-12-15)
 Long answers (with line breaks) must not inflate the widget area to the screen height:
 otherwise the text field, Cancel/Answer and the question itself slide out of the view, and on
 smaller screens there is no way to continue working.

- **GIVEN** an answer with more than 3 lines of text **WHEN** the answer button is rendered
  **THEN** the button shows **at most 3 lines** (line breaks preserved, text
  **left-aligned**) and is truncated beyond that with `…`; the **full** text stays available
  via the edit button, and via tooltip while truncated
- **GIVEN** the sum of the answer buttons **WHEN** it is higher than the cap — cap = **40 % of
  the view height as the upper bound, fit-based (view height minus header, input row, action
  bar, status line and chat reserve), when less space is free** **THEN** the answer area becomes
  vertically scrollable (scrollbar only when needed); text field +
  Answer/Cancel stay visible at all times. On a very small window the answer area may collapse
  completely (0 px) — the answers are then not visible until the window is enlarged, but free
  text via the text field still works
- **GIVEN** the window gets bigger or smaller (also purely vertical) **WHEN** resized **THEN**
  cap and button truncation adapt accordingly

### R-UI4: Ruhige, bündige Antwortliste ❌ specified (2026-12-18, Paul)
Die Antwortzeilen lesen sich als eine Liste und nicht als Stapel einzelner Kästen: alle
Antwortknöpfe sind gleich breit, die Bearbeitungsköpfe bilden eine Kante am selben Abstand zum
rechten Rand, und der weiße Abstand zwischen zwei Antwortknöpfen ist deutlich kleiner als eine
Zeilenhöhe. Grund: bei unterschiedlich breiten Knöpfen blieb die Bearbeitungs-Spalte unruhig.

Ein Antwortknopf und sein Bearbeitungskopf sind gleich hoch und liegen direkt nebeneinander ohne
Abstand (0 Pixel) — der Antwortknopf gibt die Zeilenhöhe vor, der Kopf füllt sie aus. Der Abstand
zwischen zwei Antwortzeilen bleibt davon unberührt.

```gherkin
Given das Question-Widget zeigt vier Antworten, davon eine deutlich kürzer als die anderen
When das Layout abgeschlossen ist
Then haben alle Antwortknöpfe dieselbe Breite
  And jeder Bearbeitungskopf endet am selben Abstand zum rechten Rand des Antwortbereichs
  And der Abstand zwischen zwei Antwortknöpfen beträgt höchstens 8 Pixel
  And der Text einer kurzen Antwort steht links und wird nicht gestreckt
  And jeder Antwortknopf und sein Bearbeitungskopf sind gleich hoch
  And zwischen Antwortknopf und Bearbeitungskopf liegt kein Abstand (0 Pixel)
```

### R-UI5: Gleiche Basis wie die Chat-Eingabe ❌ specified (2026-12-19, Paul)
Das Question-Widget und die Chat-Eingabe bauen auf denselben generischen Bausteinen auf: der
auto-wachsenden Textfläche und der rechten Aktions-Spalte mit den flachen Icon-Buttons. Das
Question-Widget bleibt in seiner Fachlogik eigenständig (Antwortliste, Höhenkappung,
Bearbeitungsköpfe, Antwort an das Tool) — geteilt wird die Basis, nicht das Verhalten. Grund: zwei
Eingabefelder, die unterschiedlich aussehen, wirken wie zwei Produkte.

```gherkin
Given das Question-Widget zeigt eine Frage mit Antworten
When das Widget gerendert ist
Then rechts sitzt dieselbe Aktionspalte wie in der Chat-Eingabe
  And die Köpfe sind dieselben flachen Icon-Buttons mit demselben Hover-Verhalten
  And der Antwortkopf ist derselbe grüne Go-Kopf wie in der Chat-Eingabe
  And der Abbruchkopf ist derselbe Stop-Kopf wie in der Chat-Eingabe
  And die Köpfe liegen ohne Abstand untereinander
  And jeder Kopf trägt einen Tooltip, der seine Wirkung in der Frage nennt
  And ein Mikrofonkopf ist im Question-Widget nicht vorhanden
```

Der Abbruchkopf beantwortet die offene Frage mit `[canceled]`; was das mit dem laufenden Auftrag
macht, entscheidet der Tooltip-Wortlaut — das Icon darf nichts versprechen, was der Knopf nicht tut
(siehe `docs/open-points.md`).

Ein Mikrofon wäre in der Frage eine zweite Bedeutung (Auftragstext statt Antwort) und bleibt deshalb
weg. Der rote Aufnahme-Zustand, die Slash-Popup-Tastatur und der Sende-Pfad der Chat-Eingabe gehören
nicht in das Question-Widget.

## Key Technical Decisions

| Concern | Decision |
|---------|----------|
| **Package — tool** | `org.sterl.llmpeon.parts.tools` — `AskUserTool` |
| **Package — widgets** | `org.sterl.llmpeon.parts.widget` — `UserQuestionResponseWidget`, `TextInputWidget` |
| **Package — orchestration** | `AIChatView` — `showQuestion()`/`hideQuestion()` (ein geplanter `QuestionOrchestrator` wurde nicht gebaut; die View besitzt den Widget-Swap) |
| **Thread sync** | `CountDownLatch(1)` blocks the LangChain4j background thread; the UI `onAnswer` callback releases it |
| **Widget swap** | `AIChatView.showQuestion()/hideQuestion()` kapseln die exclude/visible/layout-Logik |
| **Cancel path** | `lockWhileWorking(false)` → `UserQuestionResponseWidget.cancel()` (via `AIChatView`) → fires `"[canceled]"` → releases latch |
| **Shell-Approval** | `ShellApprovalService` (`org.sterl.llmpeon.parts.shell`) — stateless, leses Preferences, konfiguriert `ShellTool` ConfirmationProvider; keine SWT-Dependency. Ersetzt ~35 Zeilen aus `AIChatView`. |
| **Answer/Cancel buttons** | flache Icon-Buttons aus derselben Basis wie die Chat-Eingabe (`SwtUtil.createIconButton`): Go-Kopf = Antwort senden, Stop-Kopf = Frage abbrechen, Tooltip nennt die Wirkung (R-UI5); kein Mikrofonkopf. Die CSS-Klasse liegt nur an den Compositen, nicht an den Buttons |
| **Shared basis** | `TextInputWidget` (auto-wachsende Textfläche, Undo/Redo, Datei-Drop) und die rechte Aktions-Spalte mit `SwtUtil.createIconButton`-Knöpfen; Fachlogik bleibt in `UserQuestionResponseWidget` |
| **Tool registration** | `AIChatView.createPartControl` via `aiService.getToolService().addTool(new AskUserTool(...))` |
