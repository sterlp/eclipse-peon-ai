package org.sterl.llmpeon.test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Group;
import org.eclipse.swt.widgets.Label;
import org.eclipse.ui.PlatformUI;
import org.junit.Assume;
import org.sterl.llmpeon.parts.shared.EclipseUtil;

/**
 * One UI-thread call and sleep mechanism for the test fragment, shared by SWT widget tests
 * ({@link AbstractSwtUiTest}) and integration tests that deliberately do not extend it.
 *
 * <p>Plus the field lookup the config-page tests share: a config grid is addressed by its field
 * captions, never by a child index — the caption is what the user sees, so a lookup that names it
 * says which field broke when the grid changes.</p>
 */
public final class SwtUi {

    /**
     * The caption of the extra-body cache hint ({@code ExtraBodyWidget}). It is a real Label child
     * of every grid carrying the extra-body block, so the config field lists have to name it like
     * any other field caption.
     */
    public static final String EXTRA_BODY_CACHE_HINT = "Empty = Claude prompt cache on. A custom body replaces the default — then add cache_control yourself.";

    /** Field captions listed in a failure message before it is truncated. */
    private static final int MAX_LISTED_FIELDS = 12;
    private static final int MAX_LISTED_FIELD_LENGTH = 40;

    /**
     * Skips the calling test (JUnit Assume) when no workbench display is reachable. Headless CI
     * runs the test bundle with <code>useUIHarness=false</code>, where {@code PlatformUI} has no
     * workbench and {@link #ui} can only fail — the assumption turns that into a skip. In a PDE-UI
     * launch it holds and the test stays fully effective.
     */
    public static void assumeUiAvailable() {
        try {
            var workbench = PlatformUI.getWorkbench();
            if (workbench == null || workbench.getDisplay() == null) {
                throw new IllegalStateException("no workbench instance or display");
            }
        } catch (RuntimeException noWorkbench) {
            Assume.assumeNoException("no workbench display available — SWT test skipped", noWorkbench);
        }
    }

    /** Runs the given code on the workbench UI thread and returns its result (or throws). */
    public static <T> T ui(Supplier<T> fn) {
        try {
            return EclipseUtil.runInUiThread(fn).get(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted waiting for UI thread", e);
        } catch (Exception e) {
            throw new AssertionError("UI thread call failed: " + e.getMessage(), e);
        }
    }

    public static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted", e);
        }
    }

    /**
     * The texts of all direct Label children in child order — the grid's field list. Nothing is
     * filtered: an empty Label (e.g. the extra-body status line) is an entry too, so every added,
     * removed or moved Label shows up in the comparison.
     */
    public static List<String> labelTexts(Composite parent) {
        return labelsOf(parent.getChildren());
    }

    /**
     * The same field list for the controls GridLayout actually renders. Provider-dependent controls
     * are never disposed — they are created once and toggled via {@code GridData.exclude}, so they
     * stay in {@code getChildren()} and are only absent here. A caption present in
     * {@link #labelTexts(Composite)} but missing here is therefore a created-and-hidden field.
     */
    public static List<String> renderedLabelTexts(Composite parent) {
        return labelsOf(rendered(parent));
    }

    /**
     * The control of the given type that belongs to the field labeled exactly {@code labelText}:
     * the first child of that type between that Label and the next one. The scan stops at the next
     * Label on purpose — an unbounded scan would answer with the NEXT field's control when this
     * field's control is gone, i.e. a green test for a field that no longer exists.
     */
    public static <T extends Control> T controlAfter(Composite parent, String labelText, Class<T> type) {
        var children = parent.getChildren();
        for (var i = 0; i < children.length; i++) {
            if (!(children[i] instanceof Label label) || !labelText.equals(label.getText())) {
                continue;
            }
            for (var j = i + 1; j < children.length && !(children[j] instanceof Label); j++) {
                if (type.isInstance(children[j])) {
                    return type.cast(children[j]);
                }
            }
            throw new AssertionError(problem(parent, labelText, "no " + type.getSimpleName()
                    + " sits between the label and the next Label — the cells after it hold "
                    + classNames(children, i)));
        }
        throw new AssertionError(problem(parent, labelText, "no Label carries exactly that text"));
    }

    /** Whether GridLayout excludes the control — hidden, never disposed. */
    public static boolean isExcluded(Control control) {
        return control.getLayoutData() instanceof GridData data && data.exclude;
    }

    private static List<String> labelsOf(Control[] children) {
        var texts = new ArrayList<String>();
        for (var child : children) {
            if (child instanceof Label label) {
                texts.add(label.getText());
            }
        }
        return texts;
    }

    /** The controls GridLayout renders — it honors {@code GridData.exclude}, nothing else. */
    private static Control[] rendered(Composite parent) {
        var visible = new ArrayList<Control>();
        for (var child : parent.getChildren()) {
            if (!isExcluded(child)) {
                visible.add(child);
            }
        }
        return visible.toArray(new Control[0]);
    }

    private static List<String> classNames(Control[] children, int labelIndex) {
        var names = new ArrayList<String>();
        for (var j = labelIndex + 1; j < children.length && !(children[j] instanceof Label); j++) {
            names.add(children[j].getClass().getSimpleName());
        }
        return names;
    }

    /** Names the searched field, what went wrong and the grid's own captions — truncated to stay readable. */
    private static String problem(Composite parent, String labelText, String cause) {
        var texts = labelTexts(parent);
        var listed = texts.stream().map(SwtUi::shorten).limit(MAX_LISTED_FIELDS).toList();
        var hidden = texts.size() > listed.size() ? " +" + (texts.size() - listed.size()) + " more" : "";
        return "field '" + labelText + "' in " + parentName(parent) + ": " + cause
                + " — fields here: " + listed + hidden;
    }

    private static String shorten(String text) {
        return text.length() <= MAX_LISTED_FIELD_LENGTH ? text : text.substring(0, MAX_LISTED_FIELD_LENGTH) + "…";
    }

    /** The titled group a grid lives in, so a failure says which section it came from. */
    private static String parentName(Composite parent) {
        for (Control control = parent; control != null; control = control.getParent()) {
            if (control instanceof Group group && !group.getText().isBlank()) {
                return "'" + group.getText() + "'";
            }
        }
        return parent.getClass().getSimpleName();
    }

    /**
     * Runs the events posted so far, until the queue is empty. For the steps whose honest outcome is
     * that NOTHING arrives: waiting for a condition would burn a timeout on a case that is correct
     * precisely because it stays quiet. Two rounds, because a dispatched runnable can post once more.
     */
    public static void drainUiEvents() {
        var display = PlatformUI.getWorkbench().getDisplay();
        for (var round = 0; round < 2; round++) {
            ui(() -> {
                while (display.readAndDispatch()) {
                    // the asyncExecs a job or a widget posted land here, one at a time
                }
                return null;
            });
        }
    }

    private SwtUi() {
    }
}
