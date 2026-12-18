---
name: peon-swt-measure-probe
description: Read when an SWT question must be answered with numbers instead of an impression - is X taller than Y, what spacing/height a bar really has, whether CSS reaches a control - one-pass PDE measurement probe on cocoa, with layout defaults derived instead of guessed, and a teardown proof.
---

# SWT-Geometrie in einem Lauf messen

Gelernt im Geometrie-Durchlauf 2026-12-18: vier Messläufe für eine Höhenfrage. Dieses Skill soll einen Lauf daraus machen.

## Vorgehen

1. Temp-Messklasse ins Test-Fragment `org.sterl.llmpeon.test`, `extends AbstractSwtUiTest`, EINE `@Test`-Methode — ein Klassen-Launch fährt gern nur eine Methode.
2. Controls nur auf dem UI-Thread anlegen und lesen: `SwtUi.ui(() -> { …; return null; })` (`org.sterl.llmpeon.test/SwtUi.java:56`).
3. Vor dem Ablesen `layout(true, true)` auf dem echten Eltern-Composite und die Eventqueue leer lesen (`for (int i = 0; i < 500 && display.readAndDispatch(); i++) {}`); bounds vor dem Layout sind 0.
4. Nichts elternlos messen: ein Control ohne ausgepackte Elternkette hat keine brauchbare Größe. Beim Frage-Widget liest `capHeight()` die Großeltern-Composite (`UserQuestionResponseWidget.java:372-385`) — ohne vermessene Großeltern ist die Obergrenze 0 und die Messung wertlos.
5. Zahlen in eine Datei unter `peon-plan/` schreiben, nie nach `docs/`, nie über die Console (sie wird gekürzt). Pro Block anhängen (`FileChannel`, `CREATE`+`APPEND`) und `PROBE BLOCK FLUSHED <name>` in die Console melden. `java.io.tmpdir` der PDE-JVM ist NICHT `/tmp` — echten Pfad aus dem Console-Log lesen.
6. Erst verorten, dann messen: benannte Bedienelemente per grep nach dem Anzeigetext suchen und die Fundstelle melden. Fall 2026-12-18: „die Header-Buttons MCP/Skills" liegen in `StatusLineWidget.java:81-101`, nicht im Header.
7. Klasse danach löschen, `eclipseBuildProject org.sterl.llmpeon.test` (nur vorbestehende Warnungen erwartet) und `git status --porcelain` als Rückbau-Nachweis mitliefern.
8. Melde Zahlen oder „nicht gemessen" — nie einen optischen Eindruck. Melde zu jeder Höhe ihren Cap mit (Content/minHeight und heightHint), sonst ist die Hebelwirkung falsch.

## Launch

Der PDE-Lauf braucht das Workbench-Display. Der Parameter des Launch-Werkzeugs heißt im Schema `userPluginTest`, die Tool-Beschreibung sagt `usePluginTest` — mit der Beschreibung scheitert der Aufruf am String-Boolean (gemessen 2026-12-18).

## Buttonhöhen cocoa (gemessen 2026-12-18, Theme e4_default, fontHeight 13)

| Button | Höhe |
|---|---|
| nur Text (auch Emoji-Text) | 32 |
| mit Bild, Text gleichgültig | 27 |
| `SWT.FLAT`, nur Text / mit Bild | 22 / 24 |

- Das Bild kostet +14 px Breite und bringt −5 px Höhe; ein Emoji im Text ist normaler Text (32 px).
- `setImage(null)` stellt 32 px NICHT wieder her — der Bezel steht beim Anlegen fest (cocoa `Button.java:154` und `:258`: fester Bezel nur bei PUSH|TOGGLE ohne FLAT|WRAP).
- Höhe ist damit nicht frei wählbar: ein Push-Button ist 27 oder 32 (FLAT 22/24), ein darüber liegt in einem anderen Bezel-Stil.
- Eine Leiste folgt dem höchsten Kind: `ActionsBarWidget.java:64-72` (RowLayout margins 2/2/4/4, spacing 4) ergibt 31 px bei 27-er Buttons und 36 px, sobald ein text-only Button sichtbar ist; reicht die Breite nicht, kippt die Leiste in zwei Zeilen (gemessen bei 600 px: 31 → 67).
- Zum Ändern der Leistenhöhe also: Buttons auf Bild umstellen (−5) oder text-only entfernen — nicht an Margins drehen.

## Layout-Defaults herleiten, nicht raten

RowLayout: spacing 3, margins 3. GridLayout: marginWidth 5, marginHeight 5, horizontalSpacing 5, verticalSpacing 5. Werte stehen in der SWT-Quelle und stehen im Layout-Dump jeder Messung — den Dump ablesen statt tippen.
Fall 2026-12-18: `UserQuestionResponseWidget.java:47-49` setzt die Konstante 24, der eigene Kommentar summiert auf 18, die gemessene Belegung (5+5+5+3+3) ergibt 21.

## Combos

Eine editable cocoa-Combo ignoriert einen größeren `heightHint` (`cocoa/Combo.java:406-474`: `hHint` gilt nur bei `SWT.READ_ONLY` oder wenn er kleiner ist; NSComboBox über 27 px meldet Warnungen und zeichnet falsch), `SWT.READ_ONLY` nimmt ihn an. Zwei Combos höhenmäßig angleichen läuft über Native-Sizing (Breite per `RowData`, Höhe nicht anfassen), nicht über hints.

## CSS-Wirkung messbar machen

`widget.setData("org.eclipse.e4.ui.css.CssClassName", …)` (Schlüssel: `parts/widget/WidgetCss.java:11`), Stylesheet mit der `CSSEngine` parsen, `applyStyles(widget)`, dann `getBackground().getRGB()` ablesen. Engine-Zugriff: `PlatformUI.getWorkbench().getService(IEclipseContext.class)` → `IThemeEngine` (`EclipseUiUtil.java:59-68`).

- Gemessen 2026-12-18: `background-color` wirkt auf cocoa-Push-Buttons (#ffffff mit Klasse `…-header-bar-widget`, #ec-ec-ec ohne); `color` wirkt auf Labels (#1a-1a-1a gegen Default #000000).
- `StyledText` bleibt in allen Varianten #ffffff — eine gezielte Regel ist an dieser Farbe nicht unterscheidbar. Selector-Drift deshalb gegen die Klassennamen in `EclipseUiUtil.java:24-26` prüfen, nicht gegen gemessene Farben.
- `padding` und `border-radius` wirken auf Controls nicht, `border-*` malt auf dem Parent; `:hover` braucht `-Dorg.eclipse.e4.ui.css.dynamic=true` (Default false) — Projektbefund, in diesem Lauf nicht wiederholt.

## SWT-API vor dem Schreiben verifizieren

Aus dem Source-Jar der Target-Platform entfalten und grep statt Erinnerung:
`unzip -o -q /Applications/Eclipse.app/Contents/Eclipse/plugins/org.eclipse.swt.cocoa.macosx.aarch64.source_*.jar 'org/eclipse/swt/widgets/Button.java' -d /tmp/swtsrc`
Beispiele: `Button` hat kein `setWraps` (WRAP ist ein Stil, `Button.java:154`/`:214`), `StyledText` hat `getLineHeight()`/`getLineSpacing()` aber kein `getCharHeight()`/`getTextSize()` (drei Compile-Fehler am 2026-12-18).
