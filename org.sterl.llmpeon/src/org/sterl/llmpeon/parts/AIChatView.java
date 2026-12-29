package org.sterl.llmpeon.parts;

import java.util.function.Consumer;

import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.Platform;
import org.eclipse.e4.ui.di.Focus;
import org.eclipse.e4.ui.model.application.MApplication;
import org.eclipse.e4.ui.model.application.commands.MCommand;
import org.eclipse.e4.ui.model.application.ui.basic.MPart;
import org.eclipse.e4.ui.model.application.ui.menu.MHandledToolItem;
import org.eclipse.e4.ui.model.application.ui.menu.MMenuFactory;
import org.eclipse.e4.ui.model.application.ui.menu.MToolItem;
import org.eclipse.e4.ui.model.application.ui.menu.MToolBar;
import org.eclipse.e4.ui.services.IServiceConstants;
import org.eclipse.jface.text.ITextSelection;
import org.eclipse.jface.viewers.ISelection;
import org.eclipse.swt.widgets.Composite;
import org.jspecify.annotations.Nullable;
import org.osgi.framework.FrameworkUtil;
import org.osgi.framework.ServiceRegistration;
import org.sterl.llmpeon.parts.ai.PeonAiService;
import org.sterl.llmpeon.parts.shared.EclipseUiUtil;
import org.sterl.llmpeon.parts.shared.ImageUtil;
import org.sterl.llmpeon.parts.tab.ChatSessionPanel;
import org.sterl.llmpeon.parts.tab.ChatTabbedPane;
import org.sterl.llmpeon.parts.tab.ChatTabs;
import org.sterl.llmpeon.parts.tools.memory.WorkspaceMemoryTool;
import org.sterl.llmpeon.parts.widget.AgentMemoryDialog;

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

    private static final ILog LOG = Platform.getLog(AIChatView.class);

    private static final String AGENT_MEMORY_TOOL_ITEM_ID = "org.sterl.llmpeon.toolbar.chat.agentMemory";
    private static final String AGENT_MEMORY_COMMAND_ID   = "org.sterl.llmpeon.command.showAgentMemory";

    /**
     * Message family of the refused click (UC-AMD-3) — tests count on this exact prefix, so nothing
     * variable may be prepended to it (ADR-0085).
     */
    private static final String NO_ACTIVE_CHAT_TAB_LOG_PREFIX = "Agent Memory: no active chat tab";

    /** Supplies the dialog shell; set by {@code createPartControl}, read on the UI thread. */
    private volatile Composite parent;

    @Inject
    @org.eclipse.e4.core.di.annotations.Optional
    private MPart part;

    @Inject
    @org.eclipse.e4.core.di.annotations.Optional
    private MApplication application;

    private ChatTabbedPane tabbedPane;
    private ChatTabs chatTabs;
    private ServiceRegistration<ChatTabs> registration;

    @PostConstruct
    public void createPartControl(Composite parent) {
        this.parent = parent;
        ensureChatToolbar();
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

    /** R-AMD-3: one button per window, and it opens the tab the user is looking at. */
    public void openAgentMemoryDialog() {
        if (parent == null || parent.isDisposed()) return;
        var memory = memoryToolOfActiveTab(chatTabs);
        if (memory == null) return; // refused and logged — UC-AMD-3
        AgentMemoryDialog.open(parent.getShell(), memory::guidelines, memory::forgetSlot);
    }

    /**
     * The only route from the button to the memory store: registry → active tab → that tab's store.
     * {@code null} means the click is refused — no tab is registered, or the view is not built yet
     * — and is already logged; no dialog opens for it (R-AMD-3, UC-AMD-3,
     * org.sterl.llmpeon/docs/agent-memory-dialog.md). Package-visible for the route test.
     */
    static @Nullable WorkspaceMemoryTool memoryToolOfActiveTab(@Nullable ChatTabs chatTabs) {
        @Nullable PeonAiService service = chatTabs == null ? null : chatTabs.activeService().orElse(null);
        if (service == null) {
            LOG.warn(NO_ACTIVE_CHAT_TAB_LOG_PREFIX + " — the button opens nothing");
            return null;
        }
        return service.getWorkspaceMemoryTool();
    }

    private void ensureChatToolbar() {
        if (part == null) return;
        boolean dark = EclipseUiUtil.DARK_THEME_NAME.equals(EclipseUiUtil.resolveTheme());
        MToolBar toolbar = part.getToolbar();
        if (toolbar == null) {
            toolbar = MMenuFactory.INSTANCE.createToolBar();
            toolbar.setElementId("org.sterl.llmpeon.toolbar.chat");
        }
        var children = toolbar.getChildren();
        if (children.isEmpty()) {
            MHandledToolItem item = createAgentMemoryToolItem(dark);
            if (item == null) return;
            children.add(item);
            part.setToolbar(toolbar);
        } else {
            children.stream()
                    .filter(MToolItem.class::isInstance)
                    .map(MToolItem.class::cast)
                    .filter(item -> AGENT_MEMORY_TOOL_ITEM_ID.equals(item.getElementId()))
                    .findFirst()
                    .ifPresent(item -> item.setIconURI(dark ? ImageUtil.BRAIN_DARK : ImageUtil.BRAIN));
        }
    }

    private MHandledToolItem createAgentMemoryToolItem(boolean dark) {
        MCommand command = application == null ? null : application.getCommand(AGENT_MEMORY_COMMAND_ID);
        if (command == null) {
            LOG.error("Command " + AGENT_MEMORY_COMMAND_ID
                    + " not found in the application model — the agent-memory toolbar button is skipped");
            return null;
        }
        MHandledToolItem item = MMenuFactory.INSTANCE.createHandledToolItem();
        item.setElementId(AGENT_MEMORY_TOOL_ITEM_ID);
        item.setLabel("");
        item.setIconURI(dark ? ImageUtil.BRAIN_DARK : ImageUtil.BRAIN);
        item.setTooltip("Show what the agent remembers (Agent Memory)");
        item.setCommand(command);
        return item;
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
