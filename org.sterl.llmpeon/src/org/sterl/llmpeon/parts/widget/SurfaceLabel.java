package org.sterl.llmpeon.parts.widget;

import org.eclipse.swt.accessibility.ACC;
import org.eclipse.swt.accessibility.AccessibleListener;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Composite;

/**
 * Text on a surface the control paints itself (R-TABS-13, org.sterl.llmpeon/docs/tabs/chat-tabs.md):
 * on cocoa a {@code Label} never paints a background — neither a CSS one nor a widget colour — so it
 * keeps the platform grey wherever it sits on a coloured bar. This composite fills its own rectangle
 * and draws its text on it, the way the head's flat icon buttons already do.
 * <p>
 * Colours and font are read INSIDE the paint call and never cached: the style sheets
 * {@code css/default-styles.css} and {@code css/dark-styles.css} stay the only place a value is
 * written, and a theme switch repaints correctly because the value is read while painting. With no
 * sheet applied the widget answers its own platform colours, so this class holds no colour value of
 * its own — not even as a fallback. The font is the widget font (no own emoji font, no scaling) and it
 * is the same font in measurement and in paint, so the layout sees exactly what gets drawn.
 * <p>
 * Non-interactive by design: no focus, no mouse, no tab stop — a readout is not an action. The
 * accessible name is the current text; it is wired here and not tested, because SWT hands no name back
 * through the PDE harness, so any assertion on it would be a tautology. Owners set the text and run
 * their own layout pass; this class only repaints. UI-thread only.
 */
public class SurfaceLabel extends Composite {

    private String text = "";

    public SurfaceLabel(Composite parent, int style) {
        super(parent, style);
        addPaintListener(e -> {
            var gc = e.gc;
            gc.setBackground(getBackground());
            var size = getSize();
            gc.fillRectangle(0, 0, size.x, size.y);
            if (text.isEmpty()) return;
            gc.setForeground(getForeground());
            gc.setFont(getFont());
            gc.drawText(text, 0, (size.y - gc.textExtent(text).y) / 2, true);
        });
        getAccessible().addAccessibleListener(AccessibleListener.getNameAdapter(e -> {
            if (e.childID == ACC.CHILDID_SELF) e.result = text;
        }));
    }

    /** The text on the surface; never null — empty means "surface only, no glyph". */
    public String getText() {
        return text;
    }

    /**
     * Replaces the text and repaints. A width change needs the owner's layout pass (its
     * {@code requestReflow} or equivalent) — deliberately no {@code pack()} here, the owner owns
     * the geometry.
     */
    public void setText(String text) {
        this.text = text == null ? "" : text;
        redraw();
    }

    /**
     * One line, as wide as the text: a hint of {@code SWT.DEFAULT} means "compute", any other hint is
     * honoured as given. The two extra pixels of width are the text's own bearings — a glyph touching
     * the neighbour's glyph is the failure this margin prevents. (Public like the inherited
     * {@code Composite.computeSize} — SWT widened it, an override cannot narrow it again.)
     */
    @Override
    public Point computeSize(int wHint, int hHint, boolean changed) {
        var ext = measure();
        return new Point(wHint >= 0 ? wHint : ext.x + 2, hHint >= 0 ? hHint : ext.y);
    }

    /**
     * Measurement on a throwaway GC with exactly the font the paint call uses, so the metric the
     * layout sees is the metric the text is drawn with. SWT of this target platform has no
     * {@code AutoCloseable} GC, hence the explicit dispose. An empty text still measures one line
     * tall (SWT measures it as a space), so the control never collapses to zero height.
     */
    private Point measure() {
        var gc = new GC(getDisplay());
        try {
            gc.setFont(getFont());
            return gc.textExtent(text);
        } finally {
            gc.dispose();
        }
    }

    /**
     * SWT only lets a widget be subclassed outside {@code org.eclipse.swt.widgets} when the subclass
     * says so; {@code Composite} is the class SWT names for exactly this (see its
     * {@code checkSubclass()} javadoc — "most notably, Composite and Canvas when implementing new
     * widgets"). Without this override construction would fail with ERROR_INVALID_SUBCLASS.
     */
    @Override
    protected void checkSubclass() {
    }
}
