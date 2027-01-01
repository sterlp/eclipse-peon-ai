---
name: swt-surface-components
description: Read before styling an SWT control against a CSS class, before setting a background colour, and before trying SWT.INHERIT_FORCE — on cocoa a Label never paints its background, so anything that must own its appearance (coloured text, chrome-less icon, dark mode) is a component that paints its own rectangle. Own-painted recipes, the dead ends with their upstream tickets, and the upstream pattern we copy from.
---

# Components that own their surface (SWT on cocoa)

Learned 2026-12-30/31 in three failed cycles on one grey header. Every claim below is either read in
the SWT source, seen in an open upstream ticket, or measured in our own workbench.

## The trap

`Control.setBackground` Javadoc says it plainly: *"This operation is a hint and may be overridden by
the platform."* On cocoa a `Label` runs its surface through the native path (`Label.createHandle()`
sets `THEME_BACKGROUND`), so the platform paints over whatever the widget holds. Consequences that
cost us a cycle each:

* CSS `background-color` reaches a `Label` — the widget **holds** the colour, `getBackground()`
  answers it, a test on it is green — and the pixels stay platform grey. `color:` does reach labels.
* `SWT.INHERIT_DEFAULT` / `INHERIT_FORCE` cannot fix it: inheritance hands down the widget colour,
  which lands in the same native path the child refuses to paint. Open upstream:
  [eclipse.platform.swt#618](https://github.com/eclipse-platform/eclipse.platform.swt/issues/618)
  (same symptom, Windows and macOS),
  [eclipse.platform.ui#2829](https://github.com/eclipse-platform/eclipse.platform.ui/issues/2829)
  (Label CSS background wrong on macOS, `SWT.TRANSPARENT` and `NO_BACKGROUND` do not help),
  [eclipse.platform.ui#306](https://github.com/eclipse-platform/eclipse.platform.ui/issues/306)
  (CSS engine overrides set colours). No official recommendation exists.
* A CSS class on a `Composite` and on a `Button` does paint. That is why in one header row two icons
  were white and the icon between them was grey for a whole cycle.

## The rule

**Whoever owns the surface paints it.** No native control will do it for us. Build the small
component, do not style the native widget and do not inherit your way out.

## Recipe (both shapes we use)

Icon-only, non-interactive or not: `new Button(parent, SWT.PUSH | SWT.NATIVE)`, one PaintListener that
`fillRectangle`s its own bounds and draws the image centred (half alpha when disabled).
`org.sterl.llmpeon/src/org/sterl/llmpeon/parts/shared/SwtUtil.java`.

Text on a coloured bar: a `Composite` subclass with one PaintListener —
`gc.setBackground(bg)` → `fillRectangle(0,0,size)` → `gc.setForeground(fg)` → `gc.setFont(getFont())`
→ `drawText(text, 0, (size.y - ext.y) / 2)`, plus `computeSize` from `GC.textExtent` with the same font.
`org.sterl.llmpeon/src/org/sterl/llmpeon/parts/widget/SurfaceLabel.java`.

Non-negotiables, all of them earned:

1. **Read the colours inside the paint call** (`getBackground()`, `getForeground()`), never in the
   constructor, never in a field. At construction the sheets have not been applied yet — the upstream
   plugin hits the same thing and re-reads CSS on `mouseEnter` for exactly that reason. Reading while
   painting also makes a runtime theme switch correct for free.
2. **No colour literal in Java, none in a Javadoc.** If the widget must work without a sheet applied
   (plain PDE shell, headless), fall back to whatever the unstyled widget answers. That keeps the CSS
   sheets the only place a value lives — two sources promising the same colour is a drift bug waiting.
3. Non-interactive means no focus, no mouse listener, no tab stop; set the Accessible name from the
   text by hand (a Composite gets no automatic name) and remember the PDE harness cannot read it back,
   so wiring is provable, an assertion on it would be a tautology.
4. Dispose what you create. Widget colours belong to the widget — do not dispose those.
5. `Composite` is the extension point SWT offers (`Widget.checkSubclass`); subclassing a native
   control is not — the upstream comment says it outright: "Button is NOT intended to be subclassed".
   Without an empty `checkSubclass()` override a widget outside `org.eclipse.swt.widgets` fails to
   construct at all (`ERROR_INVALID_SUBCLASS`).
6. **Own paint changes metrics.** A native label cell measures and draws on its own terms; our own
   measurement is `GC.textExtent` in `getFont()`, which is the workbench font. After a
   Label → own-paint swap the text reads one size larger than it did in the cell — verified
   2026-12-31 on the chat head, where the readouts had been drawing smaller than the rest of the
   window for as long as anyone remembers. Let the user judge the size; do not compensate with
   pixel tuning afterwards.

## Dead ends — do not re-invent these

| tried | why it fails |
|---|---|
| `Label.<class> { background-color }` | cannot paint on cocoa; delete the rule instead of trusting it |
| `label.setBackground(x)` | the value is held, not painted (hint semantics) |
| `setBackgroundMode(SWT.INHERIT_FORCE)` | swt#618: native children ignore it on Windows and macOS |
| `CLabel` (official, `extends Canvas`) | plausible but its cocoa surface is unverified; costs the `org.eclipse.swt.custom` bundle plus its own border/ellipsis behaviour we would have to reason about |
| read-only `Text` | caret, selection, tab order — reads as an input field |

## Upstream we copy from

[microsoft/copilot-for-eclipse](https://github.com/microsoft/copilot-for-eclipse) — same problem, same
platform, no framework help:

* `UiUtils.java` — factory methods plus PaintListener on native controls (icon buttons, own focus
  border, disabled alpha), CSS used only to set the class (data key
  `org.eclipse.e4.ui.css.CssClassName`).
* [`swt/DropdownButton.java`](https://github.com/microsoft/copilot-for-eclipse/blob/main/com.microsoft.copilot.eclipse.ui/src/com/microsoft/copilot/eclipse/ui/swt/DropdownButton.java)
  — `extends Composite`, `paintControl` fills then draws text, own `computeSize`, accessibility by
  hand. This is the shape of our `SurfaceLabel`.
* `swt/CssConstants.java` — a colour table with light/dark branches. **We did not copy this**: our
  values already live in `css/default-styles.css` and `css/dark-styles.css`, and a table would put
  every number in two places.

## Testing and history

A test on `getBackground()` proves what a widget holds, never what it paints — such a test stayed
green over a grey header. Appearance is verified by the user's eye (and by the PO's); say so in the
feature doc instead of writing the assertion.

Before naming a mechanism, read the history: `git log -S setBackground -- <path>`. Our grey header was
blamed on the tab feature that revealed it, while the line that removed the real colour had been
deleted two features earlier.
