---
name: peon-swt-measure-probe
description: Read when an SWT question must be answered with numbers instead of an impression - is X taller than Y, what spacing/height a bar really has, whether CSS reaches a control, why two controls with equal bounds paint unequal boxes (cocoa Push vs FlexiblePush bezel) - one-pass PDE measurement probe on cocoa, with layout defaults derived instead of guessed, and a teardown proof.
---

# SWT-Geometrie in einem Lauf messen

Gelernt im Geometrie-Durchlauf 2026-12-18: vier Messläufe für eine Höhenfrage. Dieses Skill soll einen Lauf daraus machen.

## Vorgehen

1. Temp-Messklasse ins Test-Fragment `org.sterl.llmpeon.test`, `extends AbstractSwtUiTest`, EINE `@Test`-Methode — ein Klassen-Launch fährt gern nur eine Methode.
2. Controls nur auf dem UI-Thread anlegen und lesen: `SwtUi.ui(() -> { …; return null; })` (`org.sterl.llmpeon.test/SwtUi.java:56`).
3. Vor dem Ablesen `layout(true, true)` auf dem echten Eltern-Composite und die Eventqueue leer lesen (`for (int i = 0; i < 500 && display.readAndDispatch(); i++) {}`); bounds vor dem Layout sind 0. drain ≠ wait — diese Kappe leert die Queue nach `layout(true,true)`; auf einen `asyncExec` zu warten braucht eine gemessene Grenze (cocoa Vollauf ~1.900 Pässe), siehe `peon-build-test`.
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
- `setImage(null)` stellt 32 px NICHT wieder her: der durch `setImage` gesetzte Font bleibt, und der Font entscheidet über den Bezel (siehe unten). Beim Anlegen steht der Bezel nur fest, solange Größe und Font danach unverändert bleiben (`cocoa/Button.java:154`, `:258`: fester Bezel nur bei PUSH|TOGGLE ohne FLAT|WRAP).
- Höhe ist damit nicht frei wählbar: ein Push-Button ist 27 oder 32 (FLAT 22/24), ein darüber liegt in einem anderen Bezel-Stil. Welcher Bezel gemalt wird und wie das nachzumessen ist: Abschnitt „Bezel-Klasse statt Bounds" unten.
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
- **A style class is not a surface (2026-12-30).** The sheet carries `Button.<cls>` and `Label.<cls>` with
  the same `background-color` and only one half is real: a Button paints it, a Label keeps the platform
  grey however many classes it carries (`color` does reach labels, background does not). A label inside a
  coloured bar gets its surface from the owning composite — `setBackgroundMode(SWT.INHERIT_FORCE)` —
  never from its own class. So `getBackground().getRGB()` on a label answers "what does the widget hold",
  not "what is painted": for a label the probe can stay green while the eye sees grey.
- **Do not open a probe for an appearance report (Paul 2026-12-30).** "That looks grey/wrong" is not a
  geometry question. Read the code, name the mechanism in one sentence, change exactly that one thing,
  and let the user look at his workbench — he is the faster oracle, and a probe buys a cycle without
  answering him. Probe for numbers (heights, spacing, bezels, whether a selector reaches a widget at
  all), never to decide whether something looks right. Case: the chat head stayed grey through a whole
  cycle because `WidgetCss.applyCssClass` was trusted for labels and a test pinned the class instead of
  the paint.

## SWT-API vor dem Schreiben verifizieren

Aus dem Source-Jar der Target-Platform entfalten und grep statt Erinnerung:
`unzip -o -q /Applications/Eclipse.app/Contents/Eclipse/plugins/org.eclipse.swt.cocoa.macosx.aarch64.source_*.jar 'org/eclipse/swt/widgets/Button.java' -d /tmp/swtsrc`
Beispiele: `Button` hat kein `setWraps` (WRAP ist ein Stil, `Button.java:154`/`:214`), `StyledText` hat `getLineHeight()`/`getLineSpacing()` aber kein `getCharHeight()`/`getTextSize()` (drei Compile-Fehler am 2026-12-18).

## Bezel-Klasse statt Bounds (gemessen 2026-12-19, cocoa, scale 2,0, SWT 3.135.0.v20260819-1952)

Ein PUSH-Button ohne FLAT|WRAP entscheidet bei jeder `setBounds`-Größenänderung neu, welchen Rand er malt (`cocoa/Button.java:823-840`):

- Höhe ≤ 32 (`REGULAR_BUTTON_HEIGHT` `:66`, bzw. 28 `SMALL_BUTTON_HEIGHT` `:65` wenn `cell.controlSize()==Small`) und keine gesetzte Font ⇒ `NSBezelStylePush`, Rand 6,5/4,5/7,5 pt (`:367`).
- Höhe > 32 ODER eine gesetzte Font ⇒ `NSBezelStyleFlexiblePush`, Rand 2,5/2,5/3,5 pt (`:370`).
- `Button.setImage` ruft bei PUSH ohne FLAT|WRAP selbst `setFont(getFont())` (`:934-945`), und `setFont` setzt den Bezel auf FlexiblePush (`:858`). Jeder Bild-Kopf ist deshalb FlexiblePush, jeder reine Text-Kopf bei 32 px der starre Push.
- Folge: **Bounds-Vergleiche sind wertlos.** Zwei Nachbarn mit `{…,32}` und `{…,32}` malen 23 pt gegen 28 pt (gemessen, Insets 6,0/6,0/4,0/5,0 gegen 2,0/2,0/2,0/2,0 — die Messung bleibt 0,5–1,5 pt unter den Zell-Insets der Quelle, entscheidend ist die Signatur 6/4/7 gegen 2/2/3). Sichtbarer Weißabstand zwischen zwei Köpfen einer Zeile: 8 pt bei gemischtem Bezel, 4 pt bei gleichem.
- Ein Höhen-Hotfix liegt deshalb in einer Zeile über der Konstanten: `GridData.heightHint = 33` am Textknopf macht beide Köpfe flexibel (gemessen heightDiff 5,0 → 0,0 pt, Weißabstand 8,0 → 4,0 pt, Zeilen-Pitch 37 → 38 px). Er hängt an einer privaten SWT-Konstanten — ein SWT-Update zeigt sich dann als zwei Kästchen, nie als Fehler.

Gemaltes Rechteck messen, ohne Screen-Recording-Berechtigung, im normalen PDE-Lauf:

```java
NSView view = control.view;                                   // public Feld auf cocoa Control
NSRect b = view.bounds();
NSBitmapImageRep rep = view.bitmapImageRepForCachingDisplayInRect(b);
view.cacheDisplayInRect(b, rep);
NSColor c = rep.colorAtX(x, y);                               // x,y in Pixels; scale = pixelsWide()/b.width
```

1-px-Querschnitt durch die Mitte (horizontal für links/rechts, vertikal für oben/unten); „gemalt" = Pixel unterscheidet sich von der Ecke `(0,0)` des Reps um > 0,02 in einem Kanal — die Ecke liegt außerhalb des Bezels und ist `rgba(0,0,0,0)`. Diese SWT-Version hat kein `memmove(byte[],…)` und kein `OS.sel(String)`, also nicht an Raw-Pixels versuchen. `bezelStyle` ist nicht per Java-Feld ablesbar (Reflection auf `Button.cell` → `NoSuchFieldException`); Zugang über `new NSControl(control.view.id).cell().bezelStyle()`. Konstanten-Namen mit Werten liefert ein Rundgang über `OS` (`NSBezelStylePush=1 NSBezelStyleFlexiblePush=2 NSBezelStyleSmallSquare=6`).

## SWT.FLAT ist keine Randlosigkeit

- cocoa ⇒ `NSBezelStyleSmallSquare` (`Button.java:256`/`:268`/`:273`) und SWT malt den Rand selbst (`:362` setzt dafür lineWidth 1f statt 0,75f) — ein FLAT-Kopf hat also einen eigenen, kleineren Bezel, keinen fehlenden.
- GTK ⇒ das Bit wird nicht ausgewertet; Win32 ⇒ `BS_FLAT`. (Quelle: die drei SWT-Plattformimplementierungen, lokal nicht gemessen — cocoa ist der einzige bewiesene Fall.)
- CSS-Pseudoklassen wie `:hover` greifen nur beim ersten Laden des Controls, später nicht mehr (`-Dorg.eclipse.e4.ui.css.dynamic=true` ausgenommen, Default false).

