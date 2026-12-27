package org.sterl.llmpeon.parts;

import java.util.function.Consumer;

import org.eclipse.e4.ui.di.Focus;
import org.eclipse.e4.ui.services.IServiceConstants;
import org.eclipse.jface.text.ITextSelection;
import org.eclipse.jface.viewers.ISelection;
import org.eclipse.swt.widgets.Composite;
import org.osgi.framework.FrameworkUtil;
import org.osgi.framework.ServiceRegistration;
import org.sterl.llmpeon.parts.tab.ChatSessionPanel;
import org.sterl.llmpeon.parts.tab.ChatTabbedPane;
import org.sterl.llmpeon.parts.tab.ChatTabs;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.inject.Inject;
import jakarta.inject.Named;

/**
 * The single E4 chat view (issue #190): a thin host — E4 lifecycle, focus and the Eclipse
 * selection injection — on top of the {@link ChatTabbedPane}. Every tab is one
 * {@link ChatSessionPanel} with its own {@code PeonAiService}; selection events fan out to ALL
 * panels because the workspace context is shared while each tab's tools wire the project
 * themselves.
 *
 * <p>The host also owns the per-workbench {@link ChatTabs} registry (GR-4: the instance-based
 * replacement of the static service handle) and publishes it as an OSGi service so the JFace
 * preference pages — which have no injection point — can reach the active tab's service.</p>
 */
public class AIChatView {

    private ChatTabbedPane tabbedPane;
    private ChatTabs chatTabs;
    private ServiceRegistration<ChatTabs> registration;

    @PostConstruct
    public void createPartControl(Composite parent) {
        chatTabs = new ChatTabs();
        var context = FrameworkUtil.getBundle(AIChatView.class).getBundleContext();
        if (context != null) {
            registration = context.registerService(ChatTabs.class, chatTabs, null);
        }
        tabbedPane = new ChatTabbedPane(parent, chatTabs);
    }

    @PreDestroy
    public void dispose() {
        if (tabbedPane != null) tabbedPane.dispose();
        if (registration != null) registration.unregister();
        if (chatTabs != null) chatTabs.dispose();
    }

    @Focus
    public void setFocus() {
        if (tabbedPane != null) tabbedPane.setFocus();
    }

    // -------------------------------------------------------------------------
    // Eclipse selection injection — fanned out to every tab panel
    // -------------------------------------------------------------------------

    @Inject
    @org.eclipse.e4.core.di.annotations.Optional
    public void onSelection(@Named(IServiceConstants.ACTIVE_SELECTION) ISelection s) {
        forEachPanel(p -> p.handleSelection(s));
    }

    @Inject
    @org.eclipse.e4.core.di.annotations.Optional
    public void onTextSelection(@Named(IServiceConstants.ACTIVE_SELECTION) ITextSelection ts) {
        forEachPanel(p -> p.handleTextSelection(ts));
    }

    @Inject
    @org.eclipse.e4.core.di.annotations.Optional
    public void onSelection(@Named(IServiceConstants.ACTIVE_SELECTION) Object o) {
        forEachPanel(p -> p.handleSelectionObject(o));
    }

    @Inject
    @org.eclipse.e4.core.di.annotations.Optional
    public void onSelection(@Named(IServiceConstants.ACTIVE_SELECTION) Object[] selectedObjects) {
        forEachPanel(p -> p.handleSelectionArray(selectedObjects));
    }

    private void forEachPanel(Consumer<ChatSessionPanel> action) {
        if (tabbedPane == null) return;
        tabbedPane.panels().forEach(action);
    }
}