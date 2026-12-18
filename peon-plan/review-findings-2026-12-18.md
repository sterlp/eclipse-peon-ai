MESSREIHE 1–3 (Geometrie Leisten + Frage-Widget) — ERLEDIGT, reines Messen, nichts committen.

STATUS
- Messklasse TempGeometryProbeTest.java ist GELÖSCHT; eclipseBuildProject org.sterl.llmpeon.test = nur 5 vorbestehende Warnungen (AbstractIntegrationTest.java:116 StandardVMType discouraged, ChatModelComboWidgetTest.java:28, UserContextTest.java:3 und :22 ungenutzte Imports).
- git status --porcelain = nur " M test_project/.classpath". Branch fix/2.20.3-mcp-ack-and-askuser-cap, HEAD c2a71313 (Jon: 40dedc6f, 201caaab, c2a71313 nach meinem Stand 887b4333; 887b4333 ist Vorfahr). Nichts von mir committet.
- Messdaten (PDE-JVM-Temp, bleiben liegen): /var/folders/wb/yh_712n13274_t0bctwp60ym0000gn/T/peon-geometry.txt (Runde 1 Basis), -2 (Leisten-Force/Strip, Button-Matrix, CSS), -3 (Frage-Widget Basis + Varianten), -4 (WRAP-Matrix + Varianten), -5 (Leisten mit Bild-Hebel).

KERNZAHLEN (cocoa, Theme e4_default/light, fontHeight 13)
- Buttons: nur Text 32 px hoch (auch Emoji-Text), mit Bild 27 px (Text egal), FLAT nur Text 22, FLAT mit Bild 24. Bild = +14 px Breite, −5 px Höhe. Höhe wird beim Anlegen festgelegt: setImage(null) später ändert 27 nicht (cocoa Button.java:154/258 — fester Bezel nur PUSH|TOGGLE ohne FLAT|WRAP).
- Leisten: Header 27, Actions 31 (=2+27+2), Status 36 (=2+32+2, einzige Ursache: btnMcp 'MCP off' text-only 90x32).
- Hebel gemessen: 'Start Impl.' sichtbar → Actions 31→36 @900 px, @600 px Umbruch auf 67 (zwei Zeilen). Allen Buttons echtes Bild gegeben → Actions 36→31, Status 36→31, Buttons +14 px breiter ('Start Impl.' 103→117, 'MCP off' 90→104); @600 px bleibt der Umbruch (62).
- Frage-Widget @600 px/Breite, View 500, Cap = 40 % Großeltern-Clienthöhe (gemessen gpClient 472 → Cap 188): Widget = 4 + Scroller + 4 + Eingabezeile 84 + 4; 3 Antworten → Scroller 138, Widget 234, kein Scrollbalken; 6 Antworten → Content 273 > Cap → Scroller 188, Widget 284, Scrollbalken 16 px.
- Antwortzeile heute 42 px (row GridLayout marginHeight 5+5 um den 32-px-Button), Pitch 45, Edit-Button 48x27; Content = 3 + n*Zeile + (n−1)*spacing + 3.
- Varianten bei 6 Antworten (Zeile/Pitch/Content): Basis 42/45/273; spacing 1 → 42/43/263; marginHeight 2 → 36/39/237; marginHeight 2+spacing 1 → 36/37/227; marginHeight 3+spacing 2 → 38/40/244; Button mit Bild (27) → 37/40/243; Bild+marginHeight 2 → 31/34/207; Bild+marginHeight 0+spacing 0 → 27/27/168. Bei 3 Antworten: 138 → 120 (margin2) → 105 (Bild+margin2).
- Weil bei 6 Antworten der Cap (188) setzt, ist dort jede Änderung optisch unsichtbar (Widget bleibt 284) — wirksam bei 3–4 Antworten, kleinem Fenster und im Scrollbereich. Größter Hebel = Zeilen-marginHeight (10 px/Zeile), nicht spacing (2 px/Fuge).
- Mehrzeilige Antworten: Antwort-Button ist SWT.PUSH|SWT.LEFT ohne SWT.WRAP → bleibt immer 32 px, Zeile 42 (3-Zeilen-Text gemessen). Mit SWT.PUSH|SWT.LEFT|SWT.WRAP: 3 Zeilen 57 px, 1 Zeile 27 px, langer Text bei widthHint 200 → 201 px (SWT begrenzt nicht).
- CSS: Push-Button MIT Klasse org-sterl-llmpeon-parts-widget-header-bar-widget bg #ffffff gegen #ec-ec-ec ohne Klasse; Label bg #ffffff, fg #1a-1a-1a. background-color wirkt auf cocoa-Push-Buttons. StyledText bg in allen Varianten #ffffff (plain, Code-Klasse, CSS-Datei-Klasse, echtes TextInputWidget) → Selector-Drift hat auf die Hintergrundfarbe keine messbare Wirkung.

PRÄMISSEN-KORREKTUR
- 'MCP' und 'Skills' sitzen nicht im Header, sondern in StatusLineWidget.java:81-85 (btnSkills) und :98-99 (btnMcp).

BEFUNDE (nur gemeldet, nicht repariert)
1. Selector-Drift: default-styles.css nutzt StyledText.org-sterl-llmpeon-parts-widget-text-input-widget-styled-text, Code setzt org-sterl-llmpeon-parts-widget-text-input-widget (EclipseUiUtil.java:26, TextInputWidget.java:62); dark-styles.css nutzt die Namensform ohne Suffix. Regel im Light-Theme läuft damit ins Leere — messbare Farbfolge: keine (beides #ffffff).
2. MAX_ANSWER_LINES=3 (UserQuestionResponseWidget.java:46) verspricht drei Zeilen, der Button ohne SWT.WRAP bekommt nur 32 px (gemessen).
3. eclipseRunJavaTests erwartet den Parameter 'userPluginTest' (Schema), die Tool-Beschreibung sagt 'usePluginTest' — Aufruf mit usePluginTest schlägt als String-Konvertierungsfehler fehl.

HEBEL-QUELLEN (file:line)
- HeaderBarWidget.java:58-61 (GridLayout 6, marginHeight 0, marginWidth 4)
- ActionsBarWidget.java:64-72 (RowLayout margins T/B 2, L/R 4, spacing 4, wrap/pack/center), :78/:93-95 btnCompact, :99-106 btnImplement exclude+setVisible(false)
- StatusLineWidget.java:53-60 (RowLayout, marginRight nie gesetzt → Default 3), :65-70 btnPin exclude, :81-85 btnSkills (+setSkillCount :129), :98-99 btnMcp (+setMcpEnabled :154)
- EclipseUiUtil.java:29-33 Separator RowData(w,16)
- UserQuestionResponseWidget.java:82-86 (widget GridLayout, marginWidth/Height 4, verticalSpacing 4), :96-97+:297-325 (Scroller + heightHint=min(content,cap)), :104 answersContainer RowLayout(VERTICAL) spacing/margins Defaults 3, :209-224 (row GridLayout(2) + Buttons), :46/:49/:53/:55/:56/:59 Konstanten, :372-385 capHeight(), :108-114 inputRow, :132-136 rightColumn, :116 minRows=2/maxRows=7
- TextInputWidget.java:59 heightHint = getLineHeight()*minRows

WERKZEUG-WEG (falls nachgemessen wird)
- temp Messklasse in org.sterl.llmpeon.test, extends AbstractSwtUiTest (JUnit 4, ui(Supplier) muss null zurückgeben, Felder display/shell), EINE @Test-Methode, schreibt pro Block appendend (FileChannel CREATE+APPEND) nach java.io.tmpdir und meldet "PROBE BLOCK FLUSHED <name>"; Pfad per eclipseReadConsoleLog grep PROBE.
- Widgets: HeaderBarWidget(parent,style,Supplier<String>,Supplier<List<PeonAiService.ToolStatus>>,Supplier<List<AiAgent>>,Consumer<AiAgent>,Supplier<Boolean>,Consumer<Boolean>); ActionsBarWidget(parent,style,Runnable onClear,Runnable onImplement,Consumer<AiAgent>,Supplier<FetchSnapshot>,Consumer<String>,Runnable onCompress,Runnable onReload); StatusLineWidget(parent,style,Consumer,Consumer,Consumer); UserQuestionResponseWidget(parent,style,Runnable) + showQuestion(List<String>,Consumer<String>); TextInputWidget(parent,style,minRows,maxRows,Runnable).
- Frage-Widget braucht Großeltern-Composite (capHeight() liest parent.getParent()), sonst Cap 0.
- SWT-API vor dem Schreiben aus /Applications/Eclipse.app/Contents/Eclipse/plugins/org.eclipse.swt.cocoa.macosx.aarch64.source_*.jar verifizieren (Button: kein setWraps, WRAP nur als Stil; StyledText: getLineHeight/getLineSpacing).

OFFEN (nicht beauftragt)
- Entscheidung von Paul/Jon über die Leisten-/Widget-Optik; Umsetzung wäre ein eigenes Inkrement (Tabs/CSS/Zeilenhöhen), mit eigenem Plan.

## Review findings — Wartbarkeit (Frage-Widget + SwtUi-Harness)

Blickwinkel: Wartbarkeit (Pauls Frage „geht es einfacher mit weniger Code, weniger Tests, ohne
Änderung an der Funktionalität"). Gelesen: UserQuestionResponseWidget.java (470 Z.), AIChatView.java
(785-819), UserQuestionResponseWidgetTest.java (517 Z.), SwtUi.java (178), AbstractSwtUiTest.java,
Aufrufer-Grep über org.sterl.llmpeon.test. Kein Build, kein Testlauf (Auftrag: lesen und melden).

Verdikt: REJECTED (1 BUG) + CONCERNS.

### BUG-1 — R-UI2/R-UI3 versprechen 3 sichtbare Zeilen, der Button bekommt ohne SWT.WRAP nur 32 px
- Doc: user-question-tool-design.md:65-66 („stays at most 3 lines high"), :79-82 („shows at most
  3 lines … line breaks preserved"), :90-91.
- Code: UserQuestionResponseWidget.java:215 `new Button(row, SWT.PUSH | SWT.LEFT)` — kein SWT.WRAP;
  `MAX_ANSWER_LINES = 3` (:46) und die Zeilenlogik in fits (:277-284) steuern nur den String, nicht
  die Malweise.
- Evidenz (Messreihe im Plan, Zeile „Mehrzeilige Antworten"): Antwort-Button bleibt immer 32 px hoch,
  auch mit 3-Zeilen-Text; mit `| SWT.WRAP` wären es 57 px (3 Zeilen) / 27 px (1 Zeile).
- Folge: die ganze `MAX_ANSWER_LINES`-Maschinerie ist heute eine Zusage ohne Bildwirkung; welchen
  Teil cocoa ohne WRAP malt, ist nicht gemessen.
- Zwei Wege (Q3):
  (a) `| SWT.WRAP` setzen (1 Token). Doc bleibt. Folgekosten: Zeilenhöhe wird antwortabhängig
      (27..57 px, Zeile 42 → 67), `ROW_ALLOWANCE_PX`/Cap-Rechnung bleibt gleich (computeSize),
      `fits` wird endlich wirksam; Layout-Optik muss geprüft werden (Edit-Icon in 57-px-Zeile
      vertikal? Edit-Button hat kein GridData → Default CENTER). Tests bleiben, Fixture-Höhen
      („needed > 200") halten weiter. Änderung: 1 Zeile Code + Optik-Abnahme.
  (b) Doc auf „eine Zeile, mit … gekürzt" (R-UI2:65-66, R-UI3:79-82). Code: `MAX_ANSWER_LINES` weg
      (:46), `fits` prüft nur noch `!s.contains("\n") && width` (:279-280), Javadoc-Klassenkopf :39
      anpassen; Tests: FOUR_SHORT_LINES :54-59 und die Zeilen-Asserts :184-187 raus. Kleiner Weg,
      null sichtbare Änderung (heute ist der Button ohnehin 32 px). Empfehlung: (b) — verträgt sich
      mit „ohne Änderung an der Funktionalität"; (a) ändert die Optik.

### HIGH-1 — Orakel und Produkt kodieren dieselbe Regel (Q2): nicht grün-unter-Mutation, aber blind für die Regel selbst
- Produkt: UserQuestionResponseWidget.java:335-344 `answerViewportWidth()` (drei Bedingungen,
  Overlay-Heuristik `getBounds().width == clientArea.width`).
- Test: UserQuestionResponseWidgetTest.java:344-351 `visibleAnswerWidth()` — wörtlich dieselbe
  Regel. Die Assertion :336 (editRight <= visible) ist damit gegen eine falsche Plattform-Annahme
  (z. B. Overlay ja/nein) auf beiden Seiten blind; ein Mutieren von Prod gegen die Regel wird zwar
  rot, ein Irrtum in der Regel nie.
- Stärkere EIN-Zeilen-Fassung: das Okklusions-Ende direkt an der Bar ablesen statt die Heuristik
  nachzubauen — `int limit = bar shown ? sc.getVerticalBar().getBounds().x : sc.getClientArea().width;`
  (Bar-Bounds = echte Grenze, egal ob Overlay oder Platzverbrauch). Dann fliegt `visibleAnswerWidth`
  (:340-351, 12 Z.) raus; Prod braucht die Heuristik weiter, der Test sieht sie aber nicht mehr
  nach. [weniger Tests/Code: -12 Zeilen Test]

### MEDIUM-1 — -1/0-Sentinel-Protokoll ist eine tote Verzweigung mit vier Doku-Dubletten (Q1)
- Four places describing one protocol: AIChatView.java:802-807, UserQuestionResponseWidget.java:185-192,
  :361-371, :387-391 (fitLimit).
- Effektiv toter Zweig: capHeight() :378 gibt bereits 0 zurück, wenn `gp.getClientArea().height <= 0`
  — der `-1`-Fall „View nicht vermessen" ist dort unerreichbar. Übrig bleibt `chrome <= 0`
  (AIChatView:815), das im laufenden Betrieb nicht auftritt (View ist gelayoutet, bevor der Nutzer
  eine Frage auslöst).
- Einziger lebender Konsument des Sentinels ist der Test :236 `() -> -1` (testet eine Regel, die in
  Produktion nicht erreichbar ist; Tests-Regel 5).
- Einfachste Form ohne Sentinel: Supplier verpflichtend und nicht-negativ (AIChatView:202 setzt ihn
  immer); AIChatView:809-818 liefert `Math.max(0, available - chrome - CHAT_MIN_RESERVE_PX)`,
  capHeight: `cap = max(0, min((int)(avail * CAP_FRACTION), budget - ownFixed))`. Verhalten identisch
  in jedem erreichbaren Zustand (der einzige Unterschied — View unvermessene Fläche → 0 statt 40 % —
  wird vom `avail <= 0`-Guard in capHeight ohnehin schon auf 0 abgebildet). Wegfallen: fitLimit
  (:387-394, 8 Z.), Sentinel-Absätze (:185-192 → 2-3 Z., :368-370, AIChatView:802-807),
  Test 6 (:229-249, 21 Z.). Die 40 %-Regel bleibt durch Test 7 (:276 `second <= 120`) abgedeckt.
  [weniger Code: -25 Z. Prod; weniger Tests: -21 Z.]

### MEDIUM-2 — Ein „Row passt in den Viewport" in zwei Mechanismen mit vier Pixel-Konstanten (Q1)
- Prod: Textbudget aus `allowance - BUTTON_BEZEL_PX` (:306) UND separater Width-Pin
  `pinAnswerWidth` (:352-359), plus `MIN_TEXT_PX`-Floor (:306) und `ROW_ALLOWANCE_PX` (:49).
- Der Kommentar zu ROW_ALLOWANCE_PX (:47-48) rechnet 5+5 (Row-GridLayout marginWidth) + 5
  (horizontalSpacing) + 3 = 18 — der Wert ist 24. Reale feste Breite (SWT-Quelle GridLayout
  marginWidth=5, horizontalSpacing=5; RowLayout marginLeft=marginRight=3, marginWidth=0): 10+5+6 = 21.
  Kommentar und Zahl passen weder zusammen noch zur Quelle.
- Ein-Mechanismus-Form: truncieren gegen die reale Button-Breite statt gegen `stringExtent` + Bezel-
  Konstante — `truncate` setzt den Kandidaten und prüft `button.computeSize(SWT.DEFAULT, SWT.DEFAULT).x
  <= allowance` (computeSize enthält das native Bezel). Dann entfallen `BUTTON_BEZEL_PX` (:53),
  `prefix`/`fits`/GC-Block (:244-284) und `pinAnswerWidth` (:352-359); übrig bleibt eine Bedingung.
  Kosten: ~log2(n) computeSize-Aufrufe pro Button/Resize statt stringExtent — nicht gemessen.
  [weniger Code: ~-25 Z., gleiches Verhalten: ja bei gleichem Budget]
- Kleiner, sicher: die GC-Erzeugung pro Button pro Pass (:246) bleibt — eine GC pro
  applyAnswerLayout-Pass würde reichen; der Pass läuft bei jedem Resize-Event von Widget und
  Großeltern. [weniger Rechenarbeit]

### MEDIUM-3 — `MAX_ANSWER_LINES`-Rest + Javadoc-Dubletten am Widget (Q6)
- Klassen-Javadoc :39-41 wiederholt R-UI2/R-UI3-Text statt Doc-Verweis; truncate-Javadoc :239-243
  ebenso; capHeight :361-371 ebenso; AIChatView :796-808 ebenso. Regeltext an 5 Orten, das Doc an 1
  (memory 57). Ersetzen durch „R-UI2/R-UI3 — org.sterl.llmpeon.docs/user-question-tool-design.md",
  nur die WARUM-Sätze behalten (z. B. :363 „minSize is a floor, not a max", :329-333 Overlay).

### MEDIUM-4 — Test 3 wiederholt Test 4 (Q4)
- editButtonTooltipIsExactlyEditAnswer (:131-155, 25 Z.) baut ein eigenes Fixture und prüft
  Answer-Tooltips (:141-150) — die stehen wortgleich in longAnswersTruncateToThreeLinesWithTooltip
  (:173-189). Einzigartig sind nur die zwei Edit-Tooltip-Asserts (:145-146). In Test 4 einbauen;
  unverzichtbare Mutation: `editButton.setToolTipText` entfernt/geändert → weiter rot.
  [weniger Tests: -~18 Z., 1 Fixture-Build weniger]

### MEDIUM-5 — Stale Aussagen zur Headless-Skip-Wirklichkeit (Q5/Q6)
- SwtUi.java:38-43 („Headless CI runs the test bundle with useUIHarness=false") und
  UserQuestionResponseWidgetTest.java:47-48 („Headless runs skip these tests … a PDE launch is the
  only way to execute them") — seit R-PI5 (docs/pipeline.md:63-66, useUIHarness=true) falsch; die
  Tests laufen in CI mit. Auf die verbleibende Ausnahme (Lauf ohne Workbench) umformulieren.
- abstractSwtUiTest.java:24-37 dupliziert die Assume-Mechanik von SwtUi.assumeUiAvailable
  (:44-53): `SwtUi.assumeUiAvailable();` + ein `ui(...)`-Block ersetzen die 13 Zeilen Try/Catch.
  [weniger Code: ~-8 Z.]

### LOW (Q1/Q4/Q5/Q6)
- L1: Testhelfer pinnen Kinder-Indizes — `row.getChildren()[0]/[1]` (:435-442) und Kommentar :425
  (memory 76: keine rohen Indizes). Ersatz: Edit-Button = `Button` mit `getImage() != null`,
  Antwort-Button = `Button` mit Bild == null. Gleiche Zeilenzahl, nicht mehr brittle.
- L2: Tests 7/8 rufen nach `setSize(...)` zusätzlich `notifyListeners(SWT.Resize, new Event())`
  (:266-267, :315-317) — setSize feuert SWT.Resize selbst; doppeltes applyAnswerLayout. 2 Zeilen
  streichbar, ungemessen, ob der Listener dann noch zuverlässig feuert (der Test bewiese es).
- L3: Test 8 baut für jede Breite ein neues Fixture (:288-295); ein Fixture + Resize-Schleife
  reicht (pinAnswerWidth/truncate rechnen bei jedem Resize neu). ~-6 Z.
- L4: `Rendered`-Record mit zwei Maps (:359, :400-410) für einen Loop — durch eine Liste von
  Tripel-Records oder direkten Vergleich ersetzen; ~-6 Z.
- L5: AIChatView:791 `!value && questionWidget.isVisible()` — bedingungslos `questionWidget.cancel()`
  ist äquivalent: cancel() ist No-op ohne pendingAnswer, und pendingAnswer != null && !visible
  existiert nicht (submit/hideQuestion setzen pendingAnswer vor visible=false). -1 Bedingung.
- L6: showQuestion:234-235 ruft applyAnswerLayout() und danach requestReflow(); applyAnswerLayout
  ruft requestReflow schon selbst (:322) → doppelter 3-Ebenen-Layout-Pass beim Anzeigen.

### Q4 — Nutzenbilanz der 8 Testmethoden (alle empfohlen: 8 → 6)
- KEEP answerClickSubmitsFullAnswerOnce (:67-94): einziger Nachweis „Klick liefert VOLLEN Text,
  genau einmal; zweiter Klick wirkungslos" (doneCount-Stub disposed nicht → echter Zweitklick).
  Mutation: truncated statt full senden / doppelt zustellen → rot.
- KEEP editButtonMovesFullAnswerToFieldWithCaretAtEnd (:97-129): Edit-Pfad inkl. Caret, kein Submit.
- MERGE editButtonTooltipIsExactlyEditAnswer → in Test 4 (MEDIUM-4).
- KEEP longAnswersTruncateToThreeLinesWithTooltip (:158-195): Truncationsmatrix (Fits/3 Zeilen /
  Tooltip); nach Doc-Entscheidung Q3 Fixture anpassen (bei (b) nur noch Breiten-Cut).
- KEEP answerAreaCollapsesWhenFitIsZero (:198-227): Regression BUG-2 der Vorrunde (fit 0 → hint 0,
  Eingabezeile bleibt). Ohne sie wäre „0 als kein Limit gelesen" ungeprüft.
- DELETE answerAreaCapsAtFortyPercentWhenFitUnknown (:230-249): prüft nur die -1-Sentinel-
  Verzweigung (s. MEDIUM-1); die 40 %-Regel selbst deckt Test 7. Mutation, die danach nicht mehr
  rot wird: „-1 wie 0 behandelt" — fällt mit dem Sentinel weg; kein Verlust.
- KEEP verticalShrinkLowersTheAnswerCap (:252-280): einziger Nachweis des Großeltern-Resize-
  Listeners (:403-417) und der 40 %-Obergrenze (second <= 120 @300 px). Mutation: Listener entfernen
  → rot.
- KEEP editIconStaysInsideTheVisibleAnswerAreaForLongAnswers (:283-306): Regression 5bd30e40/
  80bc6099 (Breitenbudget/Pin/Scrollbalken). Nach Q2-Umbau prüft sie unabhängig gegen die Bar.

### Q5 — SwtUi-Helfer: Aufruferzahlen (Grep über org.sterl.llmpeon.test/src, ohne SwtUi.java)
- assumeUiAvailable: 2 (EclipseWorkspaceWriteFileToolTest:484, EclipsePathRoundTripTest:230) —
  genutzt; zusätzlich von AbstractSwtUiTest logisch dupliziert (s. MEDIUM-5).
- ui: 4 direkt (EclipseWorkspaceWriteFileToolTest) + 10 Klassen über AbstractSwtUiTest:58.
- sleep: 9 über AbstractSwtUiTest:61-62 + 1 direkt (EclipseWorkspaceWriteFileToolTest:501).
- labelTexts: 7 · renderedLabelTexts: 10 · controlAfter: 38 · isExcluded: 5 ·
  EXTRA_BODY_CACHE_HINT: 5 (3 Klassen). Nichts ungenutzt, nichts nur einmal genutzt außer den
  privaten Layout-Helfern (labelsOf/rendered/classNames/shorten/parentName), die je 1-2× intern
  laufen und bleiben können. Zusammenlegen von labelTexts/renderedLabelTexts per Flag wäre
  schlechter lesbar; kein Streichkandidat.

### Q1 — Antwort in einem Satz
- Sentinel weg (MEDIUM-1) und Breitenregel auf einen Mechanismus (MEDIUM-2) sind die zwei Stellen,
  wo ein klarer Ausdruck Code spart; `getParent().getParent()` bleibt die minimale Form, solange
  die 40 %-View-Höhe beim Widget liegt (der View kennt `ownFixed` = Eingabezeile + Chrome nicht;
  ein Supplier-Record (viewHeight, fit) oder ein Umzug des 40 % in die View kostet mehr Code als
  der Grandparent-Hop — Option: View liefert den fertigen Answer-Area-Cap und das Widget bekommt
  `fixedHeight()` als Rückkanal; nicht empfohlen ohne Not).

### Kurzliste nach Nutzen ([weniger Code] / [weniger Tests] / [gleiches Verhalten] / Zeilen)
1. Sentinel-Protokoll entfernen, Supplier nicht-negativ verpflichtend [weniger Code + weniger Tests]
   [Verhalten: ja] [-25 Z. Prod, -21 Z. Test, gezählt]
2. Doc-Entscheidung Q3: 1 Zeile statt 3 (Option b) [weniger Code + weniger Tests] [Verhalten: ja,
   sichtbar heute unverändert] [-~20 Z. Test, -2 Z. Prod, -4 Doc-Zeilen, gezählt]
3. Test-Orakel gegen Bar-Bounds statt Heuristik-Kopie [weniger Code] [Verhalten: ja] [-12 Z. Test]
4. Test 3 in Test 4 aufnehmen [weniger Tests] [Verhalten: ja] [-~18 Z. Test, gezählt]
5. Breitenbudget auf computeSize statt 4 Konstanten + Pin [weniger Code] [Verhalten: ja bei gleichem
   Budget; Perf ungemessen] [-~25 Z. Prod, Änderung: truncate()]
6. AbstractSwtUiTest auf SwtUi.assumeUiAvailable + stale Skip-Javadocs [weniger Code] [Verhalten:
   ja] [-~8 Z. + 4 Kommentarzeilen]
7. Javadoc-Dubletten auf Doc-Verweis [weniger Code] [Verhalten: ja] [-~15 Kommentarzeilen, gezählt]
8. L1–L6 Kleinkram (Indizes, doppelte Resize-Events, Fixture-Loop, Rendered-Record, isVisible-Guard,
   Doppel-Reflow) [weniger Code/Tests] [Verhalten: ja] [je 1–6 Z.]

Most likely reason this stays expensive: the widget carries the answer-area geometry rule in five
places (four constants, two mechanisms, three javadoc copies of the rule needed to make the numbers
agree) and the test mirrors its viewport heuristic — every future resize/optics story will touch
both sides again and the mirror will agree with whatever the production rule says.
Change that most reduces that risk: drop the sentinel and let `truncate` measure with
`button.computeSize` against one budget (MEDIUM-1 + MEDIUM-2); the test then asserts against the
scrollbar's own bounds (HIGH-1).
