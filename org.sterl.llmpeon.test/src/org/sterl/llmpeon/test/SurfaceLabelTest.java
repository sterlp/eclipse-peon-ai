package org.sterl.llmpeon.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.eclipse.swt.SWT;
import org.junit.Test;
import org.sterl.llmpeon.parts.widget.SurfaceLabel;

/**
 * Contract of {@link SurfaceLabel} (R-TABS-13, org.sterl.llmpeon/docs/tabs/chat-tabs.md): the owner
 * sets the text and reads it back, and the size the layout asks for follows that text.
 * <p>
 * Deliberately no colour, paint or pixel assertion: what a widget holds says nothing about what is
 * painted, which is exactly why the head's former colour assertions were deleted — appearance stays
 * the PO's smoke test. The accessible name is wired in the component but not asserted here, because
 * SWT answers it through an {@code AccessibleEvent} with no getter in this harness.
 */
public class SurfaceLabelTest extends AbstractSwtUiTest {

    @Test
    public void textIsHeldAndComputeSizeFollowsTheText() {
        // GIVEN a surface label on the shell holding a short readout
        var label = ui(() -> {
            var created = new SurfaceLabel(shell, SWT.NONE);
            created.setText("↑ 1k");
            return created;
        });

        // THEN it answers exactly the owner's text
        assertEquals("↑ 1k", ui(label::getText));

        // AND its natural size is one line as wide as that text
        var shortWidth = ui(() -> {
            label.pack();
            return label.getSize().x;
        });
        var lineHeight = ui(() -> label.getSize().y);
        assertTrue("the text must be measured, not ignored — width was " + shortWidth, shortWidth > 0);

        // WHEN the readout grows
        ui(() -> {
            label.setText("↑ 12.4k in · 8.1k out · ctx 41%");
            return null;
        });

        // THEN the width grows with it and the height stays a single line
        var longWidth = ui(() -> {
            label.pack();
            return label.getSize().x;
        });
        assertTrue("longer text must measure wider: " + shortWidth + " -> " + longWidth,
                longWidth > shortWidth);
        assertEquals("the readout never wraps", lineHeight, ui(() -> label.getSize().y));
    }

    @Test
    public void tooltipIsHeldThroughTheInheritedSetter() {
        // GIVEN a surface label, WHEN the owner sets a tooltip through the inherited Control setter
        var tooltip = ui(() -> {
            var created = new SurfaceLabel(shell, SWT.NONE);
            created.setToolTipText("Codegraph: cgproj — codegraph_explore available");
            return created.getToolTipText();
        });

        // THEN it reads back verbatim — the owner drives it like any other head control
        assertEquals("Codegraph: cgproj — codegraph_explore available", tooltip);
    }
}
