package org.sterl.llmpeon.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.lang.reflect.Proxy;

import org.eclipse.core.resources.IProject;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Event;
import org.junit.Test;
import org.sterl.llmpeon.agent.AiAgent;
import org.sterl.llmpeon.parts.ai.CodegraphConnectionService.Kind;
import org.sterl.llmpeon.parts.ai.CodegraphConnectionService.State;
import org.sterl.llmpeon.parts.ai.PeonAiService.ToolStatus;
import org.sterl.llmpeon.parts.widget.AiAgentStatusWidget;
import org.sterl.llmpeon.parts.widget.HeaderBarWidget;
import org.sterl.llmpeon.parts.widget.TokenHeaderWidget;
import org.sterl.llmpeon.parts.widget.SurfaceLabel;

/**
 * Workbench-display test for the codegraph indicator in the {@link HeaderBarWidget} (R-CG-8,
 * Q2=(a)): the indicator sits between roster and hammer, mirrors the service state — tooltip verbatim
 * from {@link State#tooltip()}, dimmed color variant when OFF (setEnabled(false) does not dim
 * images), platform STOP icon on ERROR.
 * Display/Shell lifecycle and UI-thread access come from {@link AbstractSwtUiTest}.
 */
public class HeaderBarWidgetTest extends AbstractSwtUiTest {

    // R-CG-8
    @Test
    public void headerBarHasCodegraphLabelBetweenRosterAndHammer() {
        // GIVEN a header bar in the test shell
        var bar = ui(this::newBar);

        // THEN it renders exactly six children: tokens · divider · roster · scrollLock · codegraph · hammer
        var children = ui(() -> bar.getChildren());
        assertEquals(6, children.length);
        assertTrue("tokens readout expected first", children[0] instanceof TokenHeaderWidget);
        assertTrue("divider expected second, painting its own surface", children[1] instanceof SurfaceLabel);
        assertTrue("roster expected third", children[2] instanceof AiAgentStatusWidget);
        assertTrue("scroll lock toggle expected fourth", children[3] instanceof Button b && b.getSelection() == false
                && b.getImage() != null);
        assertTrue("codegraph indicator expected fifth", children[4] instanceof Button);
        assertTrue("hammer expected last", children[5] instanceof Button);
    }

    // R-CG-8
    @Test
    public void codegraphStateOff_keepsTheCodegraphIconWithOffTooltip() {
        // GIVEN a header bar, WHEN the state is OFF (no project)
        var bar = ui(this::newBar);
        var state = new State(Kind.OFF, null, "no active project");
        ui(() -> {
            bar.setCodegraphState(state);
            return null;
        });

        // THEN the indicator stays enabled (the dimming is the OFF color variant, not
        // setEnabled(false)), carries the service tooltip verbatim and keeps the codegraph
        // icon (24x24 — not the 16x16 STOP icon)
        var indicator = codegraphIndicator(bar);
        assertTrue("OFF keeps the indicator enabled — the off image carries the dimming", indicator.isEnabled());
        assertEquals("Codegraph OFF: no active project", indicator.getToolTipText());
        assertCodegraphImage(indicator);
    }

    // R-CG-8
    @Test
    public void codegraphStateConnected_enablesTheCodegraphIconWithTooltip() {
        // GIVEN a header bar, WHEN the state is CONNECTED for a project
        var bar = ui(this::newBar);
        var state = new State(Kind.CONNECTED, project("cgproj"), "connected");
        ui(() -> {
            bar.setCodegraphState(state);
            return null;
        });

        // THEN the indicator is enabled, carries the service tooltip verbatim and shows the
        // codegraph icon
        var indicator = codegraphIndicator(bar);
        assertTrue("CONNECTED must enable the indicator", indicator.isEnabled());
        assertEquals("Codegraph: cgproj — codegraph_explore available", indicator.getToolTipText());
        assertCodegraphImage(indicator);
    }

    // R-CG-8
    @Test
    public void codegraphStateError_showsTheStopIconEnabledWithTooltip() {
        // GIVEN a header bar, WHEN the state is ERROR for a project
        var bar = ui(this::newBar);
        var state = new State(Kind.ERROR, project("cgproj"), "spawn failed");
        ui(() -> {
            bar.setCodegraphState(state);
            return null;
        });

        // THEN the indicator is enabled, carries the service tooltip verbatim and shows the
        // platform STOP icon (16x16 — not the 24x24 codegraph icon)
        var indicator = codegraphIndicator(bar);
        assertTrue("ERROR must enable the indicator", indicator.isEnabled());
        assertEquals("Codegraph error (cgproj): spawn failed", indicator.getToolTipText());
        assertStopImage(indicator);
    }

    @Test
    public void scrollLockToggle_keepsColoredIconAndPaintsFrameWhenLocked() {
        // GIVEN a header bar, initially unlocked
        var bar = ui(this::newBar);
        var button = ui(() -> (Button) bar.getChildren()[3]);
        var icon = ui(button::getImage);
        assertEquals("Scroll Lock: off", ui(button::getToolTipText));

        // WHEN the user locks
        ui(() -> {
            button.setSelection(true);
            button.notifyListeners(SWT.Selection, new Event());
            return null;
        });

        // THEN the icon stays full-color (console style) and the tooltip says "on"
        assertSame("the icon must stay full-color in both states", icon, ui(button::getImage));
        assertEquals("Scroll Lock: on", ui(button::getToolTipText));

        // THEN a frame is painted around the button while locked
        assertTrue("locked state must paint the active frame", ui(() -> paintHasFrame(button)));

        // WHEN the user unlocks again
        ui(() -> {
            button.setSelection(false);
            button.notifyListeners(SWT.Selection, new Event());
            return null;
        });

        // THEN the tooltip says "off" and no frame is painted
        assertEquals("Scroll Lock: off", ui(button::getToolTipText));
        assertTrue("unlocked state must not paint a frame", ui(() -> !paintHasFrame(button)));
    }

    /**
     * Fires the button's PaintListeners onto an offscreen image pre-filled black and reports
     * whether a non-black pixel landed one pixel inside the top-left corner — the painted
     * active frame (drawn inset by 1px so the hover background stays visible around it).
     */
    private static boolean paintHasFrame(Button button) {
        if (button.getBounds().width < 4 || button.getBounds().height < 4) {
            button.setSize(40, 40);
        }
        var bounds = button.getBounds();
        var image = new Image(button.getDisplay(), bounds.width, bounds.height);
        try {
            var gc = new GC(image);
            try {
                gc.setBackground(button.getDisplay().getSystemColor(SWT.COLOR_BLACK));
                gc.fillRectangle(0, 0, bounds.width, bounds.height);
                var paint = new Event();
                paint.gc = gc;
                button.notifyListeners(SWT.Paint, paint);
                int rgb = image.getImageData().getPixel(1, 1);
                return ((rgb >> 16) & 0xFF) > 32 || ((rgb >> 8) & 0xFF) > 32 || (rgb & 0xFF) > 32;
            } finally {
                gc.dispose();
            }
        } finally {
            image.dispose();
        }
    }

    private HeaderBarWidget newBar() {
        return new HeaderBarWidget(shell, SWT.NONE,
                () -> "Peon-PO",
                () -> List.<ToolStatus>of(),
                () -> List.<AiAgent>of(),
                agent -> {},
                () -> false,
                locked -> {});
    }

    private static Button codegraphIndicator(HeaderBarWidget bar) {
        // children: tokens, divider, roster, scrollLock, codegraph, hammer
        return (Button) bar.getChildren()[4];
    }

    /** codegraph.svg renders 24x24 (32x32 viewBox) — the STOP elcl16 icon renders 16x16. */
    private static void assertCodegraphImage(Button indicator) {
        assertNotNull("indicator must carry an image", indicator.getImage());
        var bounds = indicator.getImage().getBounds();
        assertEquals(24, bounds.width);
        assertEquals(24, bounds.height);
    }

    private static void assertStopImage(Button indicator) {
        assertNotNull("indicator must carry an image", indicator.getImage());
        var bounds = indicator.getImage().getBounds();
        assertEquals(16, bounds.width);
        assertEquals(16, bounds.height);
    }

    /** Minimal IProject stub — only {@code getName} is exercised by {@link State#tooltip()}. */
    private static IProject project(String name) {
        return (IProject) Proxy.newProxyInstance(
                IProject.class.getClassLoader(),
                new Class<?>[] { IProject.class },
                (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> name;
                    case "toString" -> "IProject:" + name;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> null;
                });
    }
}
