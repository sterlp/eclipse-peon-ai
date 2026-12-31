package org.sterl.llmpeon.parts.shared;

import java.util.function.Consumer;

import org.eclipse.swt.SWT;
import org.eclipse.swt.events.MouseEvent;
import org.eclipse.swt.events.MouseTrackAdapter;
import org.eclipse.swt.events.PaintEvent;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;

/**
 * SWT helpers. Techniques ported from Copilot's {@code UiUtils.createIconButton}
 * so buttons render flat (icon only) on both macOS and Windows without fighting
 * the native StyledText background.
 */
public class SwtUtil {

    /**
     * Creates an icon-only push button whose native OS frame is suppressed by a
     * custom PaintListener. The button fills its rectangle with its own
     * background color (inherited from the parent composite), then draws the
     * icon centered. A MouseTrackListener provides a subtle hover highlight.
     *
     * <p>Callers can still use {@link Button#setBackground(Color)} to indicate
     * state (e.g. red while recording) — the PaintListener picks up the new
     * background automatically.
     */
    public static Button createIconButton(Composite parent, Image icon, String tooltip) {
        final Button btn = new Button(parent, SWT.PUSH | SWT.NATIVE);
        if (icon != null) btn.setImage(icon);
        if (tooltip != null) btn.setToolTipText(tooltip);

        btn.addPaintListener(e -> paintIconSurface(btn, e));

        addHoverBackground(btn);

        return btn;
    }

    /**
     * Creates a non-interactive icon indicator that still owns a surface. On cocoa a {@code Label}
     * never paints its CSS background — it holds the colour and paints the platform widget grey over
     * it — so an indicator that must sit on a coloured bar is a flat button painting its own
     * rectangle, exactly like its clickable neighbours. No hover highlight, no selection listener.
     */
    public static Button createIndicatorButton(Composite parent, Image icon, String tooltip) {
        final Button btn = new Button(parent, SWT.PUSH | SWT.NATIVE);
        if (icon != null) btn.setImage(icon);
        if (tooltip != null) btn.setToolTipText(tooltip);

        btn.addPaintListener(e -> paintIconSurface(btn, e));

        return btn;
    }

    /**
     * The chrome-less paint of an icon button: fill the button's own rectangle with its background —
     * that fill is what makes the control carry the parent's surface — then draw the image centered,
     * at half alpha while disabled.
     */
    private static void paintIconSurface(Button btn, PaintEvent e) {
        Rectangle b = btn.getBounds();
        e.gc.fillRectangle(0, 0, b.width, b.height);
        Image img = btn.getImage();
        if (img != null) {
            Rectangle ib = img.getBounds();
            int x = (b.width  - ib.width)  / 2;
            int y = (b.height - ib.height) / 2;
            int oldAlpha = e.gc.getAlpha();
            if (!btn.isEnabled()) e.gc.setAlpha(oldAlpha / 2);
            e.gc.drawImage(img, x, y);
            e.gc.setAlpha(oldAlpha);
        }
    }

    /**
     * Creates a toggle button whose native OS frame is suppressed by a
     * custom PaintListener (including the platform's blue focus frame). The
     * button fills its rectangle with its own background color (inherited
     * from the parent composite), then draws the icon centered. A
     * MouseTrackListener provides a subtle hover highlight.
     *
     * <p>While the button is selected, a light frame around the icon is painted
     * as the active-state indicator; the frame color adapts to the dark theme
     * and inverts while hovered (the hover background is light), so the active
     * state stays visible. It is disposed with the button. Layout data, CSS
     * class and tooltip stay with the caller.
     */
    public static Button createToggleButton(Composite parent, Image icon,
            Consumer<Boolean> onToggle) {
        final Button btn = new Button(parent, SWT.TOGGLE);
        if (icon != null) btn.setImage(icon);

        int frameRgb = EclipseUiUtil.isDarkTheme() ? 220 : 170;
        final Color activeFrame = new Color(parent.getDisplay(), frameRgb, frameRgb, frameRgb);
        // Inverted for the light hover background, so the frame stays visible while hovered.
        final Color hoverFrame = new Color(parent.getDisplay(),
                255 - frameRgb, 255 - frameRgb, 255 - frameRgb);
        btn.addDisposeListener(e -> { activeFrame.dispose(); hoverFrame.dispose(); });

        Color hoverBackground = addHoverBackground(btn);

        btn.addPaintListener(e -> {
            Rectangle b = btn.getBounds();
            e.gc.fillRectangle(0, 0, b.width, b.height);
            Image img = btn.getImage();
            if (img != null) {
                Rectangle ib = img.getBounds();
                int x = (b.width  - ib.width)  / 2;
                int y = (b.height - ib.height) / 2;
                e.gc.drawImage(img, x, y);
            }
            if (btn.getSelection()) {
                // The hover background marks the hovered state — invert the frame on it.
                boolean hovered = btn.getBackground() == hoverBackground;
                e.gc.setForeground(hovered ? hoverFrame : activeFrame);
                e.gc.drawRectangle(1, 1, b.width - 3, b.height - 3);
            }
        });

        btn.addListener(SWT.Selection, e -> {
            onToggle.accept(btn.getSelection());
            btn.redraw(); // the custom-painted frame must refresh on selection change
        });

        return btn;
    }

    /**
     * Hover highlight for a chrome-less icon button: light gray while hovered, restored on exit.
     * The paint listeners pick up the background automatically. Returns the hover color so a
     * custom paint listener can detect the hovered state (e.g. to invert an active frame).
     */
    public static Color addHoverBackground(Button btn) {
        final Color hoverBg = new Color(btn.getDisplay(), 232, 232, 232);
        btn.addDisposeListener(e -> hoverBg.dispose());
        btn.addMouseTrackListener(new MouseTrackAdapter() {
            private Color original;
            @Override public void mouseEnter(MouseEvent e) {
                original = btn.getBackground();
                btn.setBackground(hoverBg);
            }
            @Override public void mouseExit(MouseEvent e) {
                btn.setBackground(original);
            }
        });
        return hoverBg;
    }

    /**
     * Shows or hides a control inside a GridLayout.
     *
     * <p><b>GridData contract:</b> the control's layout data MUST already be a
     * {@link GridData} — GridLayout honors only {@code exclude}; {@code setVisible} alone
     * leaves the cell's space. The SWT visibility flag is kept in sync so accessibility and
     * state stay consistent.
     */
    public static void setVisible(Control control, boolean visible) {
        ((GridData) control.getLayoutData()).exclude = !visible;
        control.setVisible(visible);
    }
}
