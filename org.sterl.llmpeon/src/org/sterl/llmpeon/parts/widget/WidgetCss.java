package org.sterl.llmpeon.parts.widget;

import org.eclipse.swt.widgets.Control;

/**
 * The one way to put a control on a CSS class of our sheets ({@code css/default-styles.css},
 * {@code css/dark-styles.css}).
 * <p>
 * The SWT data key mirrors the value of the (restricted)
 * {@code org.eclipse.e4.ui.css.swt.CSSSWTConstants.CSS_CLASS_NAME_KEY} (verified via
 * {@code javap -constants} against the target's {@code org.eclipse.e4.ui.css.swt_0.17.100}) without
 * touching the internal API. The E4 engine reads exactly this key on the widget itself
 * ({@code WidgetElement.getCSSClass()} — it never falls back to an ancestor), so a control that must
 * share a surface carries the class on its own; see {@code ChatTabbedPane.createTab}.
 */
public final class WidgetCss {

    static final String CSS_CLASS_NAME_KEY = "org.eclipse.e4.ui.css.CssClassName";

    private WidgetCss() {
    }

    /** Styles {@code control} with {@code className} (one of {@link org.sterl.llmpeon.parts.shared.EclipseUiUtil}'s class names). */
    public static void applyCssClass(Control control, String className) {
        control.setData(CSS_CLASS_NAME_KEY, className);
    }
}
