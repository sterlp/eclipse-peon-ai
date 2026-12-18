# Gemessen 2026-12-18 — Höhen, Abstände, CSS (cocoa, Theme e4_default, fontHeight 13)

Beweis-Ablage (kein Doc). Quellen: Dev-Messläufe PDE, Temp-Klasse gelöscht; `/var/folders/.../T/peon-geometry*.txt`.

## Buttonhöhen cocoa (PUSH = TOGGLE)

| Fall | Höhe | Breite (Beispiele) |
|---|---|---|
| nur Text | 32 | `A` 49 · `MCP off` 90 · `📌 Projekt` 106 |
| mit Bild (Text egal) | 27 | `12k/200k` 110 · leer 48 · PIN-only 44 |
| FLAT, nur Text | 22 | leer 7×7 |
| FLAT, mit Bild | 24 | `12k/200k` 92 |

Bild: +14 px Breite, −5 px Höhe. `setImage(null)` hinterher ändert die 27 px nicht (cocoa `Button.java:154/258`:
fester Bezel nur PUSH|TOGGLE ohne FLAT|WRAP). Emoji im Text = normaler Text (32 px).

Widerspruch zur Nutzerwahrnehmung: Icon-Buttons sind KURZER (27), text-only ist der Höchste (32).

## Leisten

- Header 27 (`HeaderBarWidget.java:58-61` GridLayout 6, marginHeight 0)
- Actions 31 = 2 + 27 + 2 (`ActionsBarWidget.java:64-72`)
- Status 36 = 2 + 32 + 2 — nur wegen `btnMcp` text-only (`StatusLineWidget.java:98-99`); `btnSkills` 158×27 (`:81-85`)
- MCP und Skills sitzen in der STATUSZEILE, nicht im Header (Prämisse korrigiert)
- `Start Impl.` sichtbar machen → Actions 31→36; bei 600 px Umbruch auf 67 px (zwei Zeilen)
- jedem Button ein Bild geben → Actions 36→31, Status 36→31 (+14 px Breite je Button)
- NICHT gemessen: Combo-Höhen in der Actions-Leiste

## Frage-Widget (Breite 600, View 500, Cap 40 % = 188)

- Gerüst: 4 + Scroller + 4 + Eingabezeile 84 + 4 · 3 Antworten: Scroller 138, Widget 234, kein Balken
  · 6 Antworten: Content 273 > Cap → Scroller 188, Widget 284, Balken 16 px
- Zeile 42 px, Pitch 45 (row marginHeight 5+5 um den 32-px-Button), RowLayout spacing 3, Edit-Button 48×27
- Content = 3 + n·Zeile + (n−1)·spacing + 3
- Varianten bei 6 Antworten (Zeile/Pitch/Content): Basis 42/45/273 · spacing 1 → 263 · marginHeight 2 → 237 ·
  marginHeight 2 + spacing 1 → 227 · marginHeight 3 + spacing 2 → 244 · Button mit Bild → 243 ·
  Bild + marginHeight 2 → 207 · Bild + marginHeight 0 + spacing 0 → 168
- bei 3 Antworten: 138 → 120 (marginHeight 2) → 105 (Bild + marginHeight 2)
- Hebel Nr. 1 ist die Zeilen-marginHeight (10 px pro Zeile), nicht der spacing (2 px pro Fuge)
- ab 6 Antworten greift der Cap → jede Änderung unsichtbar (Widget bleibt 284)

## WRAP-Frage (Review BUG-1)

Antwort-Button `SWT.PUSH | SWT.LEFT` ohne `SWT.WRAP` (`UserQuestionResponseWidget.java:215`) → immer 32 px;
ein 3-Zeilen-Text behält Umbrüche, bekommt aber keinen Platz. Mit WRAP: 1 Zeile 27, 3 Zeilen 57,
langer Text bei widthHint 200 → 201 px (SWT begrenzt die Höhe nicht). `MAX_ANSWER_LINES = 3` (:46)
verspricht damit mehr, als das Layout zeigt.

## CSS (e4, cocoa gemessen)

- Push-Button MIT CSS-Klasse: `background-color: #ffffff` wirkt (ohne Klasse #ec-ec-ec). Label: bg + fg wirken.
- Selector-Drift (befunden, nicht repariert): `css/default-styles.css` nennt `…-text-input-widget-styled-text`,
  Code setzt `…-text-input-widget` (`EclipseUiUtil.java:26`, `TextInputWidget.java:62`); `dark-styles.css` ohne
  Suffix → Light-Regel matcht nie, farblich folgenlos.
- Recherche (Quellen `eclipse.platform.ui` master + `eclipse.platform.swt` master):
  - `padding` ist für Controls ein No-op (nur CTabFolder), `border-radius` gibt es nicht, `border-*` malt auf dem PARENT.
  - `:hover` existiert für Controls (`ControlElement.isPseudoInstanceOf`), aber alles Dynamische hängt an
    `WidgetElement.DYNAMIC_ENABLED = Boolean.getBoolean("org.eclipse.e4.ui.css.dynamic")` → Default false.
  - cocoa: gesetzter Background zwingt den PUSH-Button in SWT-Eigenzeichnung (`drawBezelWithFrame_inView`) —
    native Optik und nativer Hover weg.
  - `SWT.FLAT`: cocoa echter flacher Bezel (`NSBezelStyleSmallSquare`) und immun gegen die
    Höhen→Bezel-Umschaltautomatik; GTK: FLAT kommt in `Button.java` gar nicht vor → No-op.
  - Combo-Höhe: cocoa-Combo (editable) ignoriert einen größeren `heightHint` (SWT-Doku im Code,
    `cocoa/Combo.java:406-474`); `SWT.READ_ONLY` (NSPopUpButton) nimmt ihn an.
  - Referenz-Plugins (Mylyn, Conductor, Ollama-Plugins) NICHT verifiziert (Rate-Limit, Repo-404) → keine Aussage.

## Nebenbefunde

- `eclipseRunJavaTests`: Schema-Parameter heißt `userPluginTest`, die Beschreibung `usePluginTest` —
  mit der Beschreibungsversion scheitert der Launch am String-Boolean.
- Dev-Skill-Vorschlag `peon-swt-measure-probe` (Geometrie-Messung in einem Lauf) — Entscheidung offen.
