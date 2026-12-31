package org.sterl.llmpeon.parts.widget;

import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.sterl.llmpeon.parts.shared.EclipseUiUtil;
import org.sterl.llmpeon.shared.NumberUtil;
import org.sterl.llmpeon.shared.TokenStats;

import dev.langchain4j.model.output.TokenUsage;

/**
 * Self-contained readout of cumulative session token spend ({@code ↑ sent  ↓ received  ⇄ cache-read}).
 * <p>
 * Owns its own {@link TokenStats} — the widget's lifecycle equals the chat view's, so the totals are
 * cross-agent and never reset while the view is open (see {@code org.sterl.llmpeon.core/docs/token-usage.md} R3). Always
 * visible (shows {@code ↑ 0k  ↓ 0k} before any usage). The readout is a {@link SurfaceLabel}: it owns
 * its rectangle and paints the header's colours on it, which a {@code Label} never does on cocoa
 * (R-TABS-13, org.sterl.llmpeon/docs/tabs/chat-tabs.md). Both colours stay in the style sheets —
 * {@code css/default-styles.css} and {@code css/dark-styles.css} carry them on the
 * {@code header-bar-widget} class — so no colour value is repeated here.
 * All methods assume the SWT UI thread.
 */
public class TokenHeaderWidget extends Composite {

    private final TokenStats stats = new TokenStats();
    private final SurfaceLabel label;

    public TokenHeaderWidget(Composite parent, int style) {
        super(parent, style);
        GridLayout layout = new GridLayout(1, false);
        layout.marginHeight = 0;
        layout.marginWidth = 0;
        setLayout(layout);
        setBackgroundMode(SWT.INHERIT_FORCE);

        label = new SurfaceLabel(this, SWT.NONE);
        label.setLayoutData(new GridData(SWT.END, SWT.CENTER, true, true));
        WidgetCss.applyCssClass(label, EclipseUiUtil.CSS_CLASS_HEADER_BAR_WIDGET);
        refresh();
    }

    /** Accumulates one LLM response's real usage and refreshes the readout. */
    public void addUsage(TokenUsage usage) {
        stats.add(usage);
        refresh();
    }

    private void refresh() {
        if (isDisposed()) return;
        long sent = stats.getSent();
        long received = stats.getReceived();
        long cacheRead = stats.getCachedRead();
        long cacheWrite = stats.getCachedWrite();
        label.setText(
                "↑ " + NumberUtil.formatShort(sent)
                + "  ⇄ " + NumberUtil.formatShort(cacheRead)
                + "  ↓ " + NumberUtil.formatShort(received)
        );
        label.setToolTipText("Session tokens — sent (input): " + sent
                + ", received (output): " + received
                + ", cache read: " + cacheRead
                + ", cache write: " + cacheWrite);
        requestReflow();
    }

    /**
     * Re-layout self and ask the header (and its parent) to recompute — a growing count changes the
     * readout's preferred width, which only shows once the enclosing GridLayout re-runs.
     */
    private void requestReflow() {
        layout(true, true);
        Composite p = getParent();
        if (p == null || p.isDisposed()) return;
        p.layout(true, true);
        Composite pp = p.getParent();
        if (pp != null && !pp.isDisposed()) pp.layout(new Control[] { p });
    }
}
