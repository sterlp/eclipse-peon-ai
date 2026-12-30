package org.sterl.llmpeon.parts.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.core.runtime.Platform;
import org.junit.Test;
import org.osgi.framework.Bundle;
import org.sterl.llmpeon.parts.shared.ImageUtil;
import org.sterl.llmpeon.test.AbstractSwtUiTest;

/**
 * Watches the icon theme pairs of the plugin: every own icon {@link ImageUtil} references ships its
 * {@code _dark} sibling in the bundle — a missing file shows a light stroke on the dark strip, and it
 * fails silently at runtime because {@code ImageDescriptor} reports nothing. Platform icons
 * ({@code platform:/plugin/org.eclipse.…}) are the explicit allowlist: their theme comes from the
 * platform, never from us.
 * <p>
 * Runs in the test fragment of {@code org.sterl.llmpeon}, so the bundle under watch resolves.
 */
public class IconThemePairTest extends AbstractSwtUiTest {

    /** The bundle that ships {@code icons/} — every other origin but this and the platform is unexpected. */
    private static final String OWN_ICON_PREFIX = "platform:/plugin/org.sterl.llmpeon/";
    private static final String PLATFORM_ICON_PREFIX = "platform:/plugin/org.eclipse.";

    // icon theme rule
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
}
