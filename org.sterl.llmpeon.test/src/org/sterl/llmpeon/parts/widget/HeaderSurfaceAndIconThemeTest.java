package org.sterl.llmpeon.parts.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.lang.reflect.Proxy;

import org.eclipse.core.runtime.Platform;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.junit.Test;
import org.osgi.framework.Bundle;
import org.sterl.llmpeon.agent.AiAgent;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.parts.ai.PeonAiService.ToolStatus;
import org.sterl.llmpeon.parts.shared.EclipseUiUtil;
import org.sterl.llmpeon.parts.shared.ImageUtil;
import org.sterl.llmpeon.test.AbstractSwtUiTest;

/**
 * Watches the two surface rules of the chat head.
 * <p>
 * (1) Every control of a built {@link HeaderBarWidget} carries the header CSS class: the E4 engine
 * matches a class on the widget itself and never inherits it from an ancestor
 * ({@code WidgetElement.getCSSClass()}), so one control without it paints the SWT default and
 * breaks the one-surface look of the strip (light: #ececec against the CSS #FFFFFF).
 * <p>
 * (2) Every own icon {@link ImageUtil} references ships its {@code _dark} sibling in the bundle —
 * a missing file shows a light stroke on the dark strip, and it fails silently at runtime because
 * {@code ImageDescriptor} reports nothing. Platform icons ({@code platform:/plugin/org.eclipse.…})
 * are the explicit allowlist: their theme comes from the platform.
 * <p>
 * Runs in the test fragment of {@code org.sterl.llmpeon}, so {@link WidgetCss}'s data key is readable
 * without a copied string literal.
 */
public class HeaderSurfaceAndIconThemeTest extends AbstractSwtUiTest {

    /** The bundle that ships {@code icons/} — every other origin but this and the platform is unexpected. */
    private static final String OWN_ICON_PREFIX = "platform:/plugin/org.sterl.llmpeon/";
    private static final String PLATFORM_ICON_PREFIX = "platform:/plugin/org.eclipse.";

    // surface rule (1)
    @Test
    public void everyControlOfTheBuiltHeaderCarriesTheHeaderCssClass() {
        // GIVEN a header bar with a boss and one slave (the slave's row is built by AiAgentStatusWidget)
        var bar = ui(() -> new HeaderBarWidget(shell, SWT.NONE,
                () -> "Probe Boss",
                () -> List.<ToolStatus>of(),
                () -> List.of(agent("Probe Boss"), agent("Probe Slave")),
                slave -> { },
                () -> false,
                locked -> { }));

        // WHEN the whole control tree is walked
        var visited = ui(() -> {
            var all = new ArrayList<Control>();
            collect(bar, all);
            return all;
        });

        // THEN every single control carries the header class on its own
        var missing = new ArrayList<String>();
        for (var control : visited) {
            var cssClass = control.getData(WidgetCss.CSS_CLASS_NAME_KEY);
            if (!EclipseUiUtil.CSS_CLASS_HEADER_BAR_WIDGET.equals(cssClass)) {
                missing.add(describe(control) + " carries " + cssClass);
            }
        }
        assertEquals("every control of the head must sit on "
                        + EclipseUiUtil.CSS_CLASS_HEADER_BAR_WIDGET + ": " + missing,
                List.of(), missing);

        // AND the walk really covered the strip — presence by caption/type, never by index
        assertContainsSurface(visited, TokenHeaderWidget.class);
        assertContainsSurface(visited, AiAgentStatusWidget.class);
        assertTrue("the hammer button must be part of the walk",
                hasButtonWithTooltipStartingWith(visited, "Show which tools are active"));
        assertTrue("the scroll lock toggle must be part of the walk",
                hasButtonWithTooltipStartingWith(visited, "Scroll Lock"));
        assertTrue("the slave's compact button must be part of the walk — it is built in "
                        + "AiAgentStatusWidget.rebuild, not in the header constructor",
                hasButtonWithTooltipStartingWith(visited, "Compact "));
    }

    // surface rule (2)
    @Test
    public void everyOwnIconOfImageUtilHasADarkSiblingInBundle() {
        // GIVEN the icons ImageUtil can load — public path constants and the Icon enum pairs
        Bundle bundle = Platform.getBundle("org.sterl.llmpeon");
        assertNotNull("the plugin bundle must resolve inside its own test fragment", bundle);

        var problems = new ArrayList<String>();
        for (var path : referencedIconPaths()) {
            if (path.startsWith(PLATFORM_ICON_PREFIX)) {
                continue; // the platform themes own these — no sibling of ours exists or is needed
            }
            if (!path.startsWith(OWN_ICON_PREFIX)) {
                problems.add(path + " is neither an own icon (" + OWN_ICON_PREFIX + "…) nor a platform"
                        + " icon (" + PLATFORM_ICON_PREFIX + "…) — no theme pair is defined for it");
                continue;
            }
            var entry = path.substring(OWN_ICON_PREFIX.length());
            if (bundle.getEntry(entry) == null) {
                problems.add(path + " is referenced but not in the bundle");
            }
            var darkEntry = darkSiblingEntry(entry);
            if (darkEntry != null && bundle.getEntry(darkEntry) == null) {
                problems.add(entry + " has no dark sibling " + darkEntry);
            }
        }

        // THEN nothing is missing and nothing arrived from an unexpected bundle
        assertEquals("every own icon needs its _dark file (and only the platform's own icons are"
                + " allowed to stay unpaired): " + problems, List.of(), problems);
    }

    /**
     * Every icon path {@link ImageUtil} knows: its public {@code String} constants (loaded through
     * {@code loadImage(Widget, String)}) plus both sides of every {@link ImageUtil.Icon} pair.
     * Reflection on purpose: a new constant or enum entry is covered the moment it appears, without a
     * second list that can drift.
     */
    private static List<String> referencedIconPaths() {
        var paths = new ArrayList<String>();
        try {
            for (var field : ImageUtil.class.getFields()) {
                if (field.getType() == String.class && Modifier.isStatic(field.getModifiers())) {
                    paths.add((String) field.get(null));
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("ImageUtil's icon constants must stay readable", e);
        }
        for (var icon : ImageUtil.Icon.values()) {
            paths.add(icon.getLight());
            paths.add(icon.getDark());
        }
        assertTrue("the enumeration found no icon at all — a vacuous green", paths.size() > 5);
        return paths;
    }

    /** {@code icons/clear.svg} → {@code icons/clear_dark.svg}; an already-dark or non-svg path has none. */
    private static String darkSiblingEntry(String entry) {
        if (!entry.endsWith(".svg") || entry.endsWith("_dark.svg")) return null;
        return entry.substring(0, entry.length() - ".svg".length()) + "_dark.svg";
    }

    /** The control tree below and including {@code control} — composites are walked depth-first. */
    private static void collect(Control control, List<Control> into) {
        into.add(control);
        if (control instanceof Composite composite) {
            for (var child : composite.getChildren()) {
                collect(child, into);
            }
        }
    }

    private static <T extends Control> void assertContainsSurface(List<Control> visited, Class<T> type) {
        assertTrue("the walk missed the " + type.getSimpleName(),
                visited.stream().anyMatch(type::isInstance));
    }

    private static boolean hasButtonWithTooltipStartingWith(List<Control> visited, String tooltipPrefix) {
        return visited.stream()
                .filter(Button.class::isInstance).map(Button.class::cast)
                .anyMatch(b -> b.getToolTipText() != null && b.getToolTipText().startsWith(tooltipPrefix));
    }

    /** Type, tooltip/text and CSS class — enough to point at the offender without pinning an index. */
    private static String describe(Control control) {
        var text = control instanceof Button button ? " tooltip='" + button.getToolTipText() + "'"
                : "";
        return control.getClass().getSimpleName() + text;
    }

    /** The roster reads name, working/compacting and its memory's token count — nothing else. */
    private static AiAgent agent(String name) {
        return (AiAgent) Proxy.newProxyInstance(AiAgent.class.getClassLoader(),
                new Class<?>[] { AiAgent.class },
                (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> name;
                    case "getMemory" -> new ThreadSafeMemory();
                    case "isWorking", "isCompacting" -> false;
                    case "tokenContextUsedInPercent" -> 0;
                    case "toString" -> "agent:" + name;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> null;
                });
    }
}
