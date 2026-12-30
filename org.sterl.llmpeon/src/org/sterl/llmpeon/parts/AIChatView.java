package org.sterl.llmpeon.parts;

import java.util.List;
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
import org.osgi.framework.FrameworkUtil;
import org.osgi.framework.ServiceRegistration;
import org.sterl.llmpeon.context.UserContext;
import org.sterl.llmpeon.mcp.DefaultCodegraphProbe;
import org.sterl.llmpeon.parts.ai.ChatWindowServices;
import org.sterl.llmpeon.parts.ai.CodegraphConnectionService;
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
 *
 * <p>And it owns the window-scoped objects, carried as one {@link ChatWindowServices}: the single
 * guideline store — guidelines are workspace knowledge, so the host creates one store, hands it to
 * every tab and is the only thing the Agent Memory button reads and writes (R-AMD-3, ADR-0087,
 * org.sterl.llmpeon/docs/agent-memory-dialog.md) — and the single codegraph connection (R-SC-1,
 * org.sterl.llmpeon/docs/tabs/shared-connections.md). The registry answers "which tab is active" for
 * the config pages, never "who owns the window's objects".</p>
 */
public class AIChatView {

    private static final ILog LOG = Platform.getLog(AIChatView.class);

    /** One button of the view toolbar: its model ids, its tooltip and its theme icon pair. */
    private record ToolButton(String itemId, String commandId, String tooltip, String lightIcon, String darkIcon) {
    }

    /** Strip order is the SOLL (R-TABS-10): Agent Memory first, the new-tab action at its end. */
    private static final ToolButton AGENT_MEMORY_BUTTON = new ToolButton(
            "org.sterl.llmpeon.toolbar.chat.agentMemory",
            "org.sterl.llmpeon.command.showAgentMemory",
            "Show what the agent remembers (Agent Memory)",
            ImageUtil.BRAIN, ImageUtil.BRAIN_DARK);
    private static final ToolButton NEW_CHAT_TAB_BUTTON = new ToolButton(
            "org.sterl.llmpeon.toolbar.chat.newTab",
            "org.sterl.llmpeon.command.newChatTab",
            "New chat tab",
            ImageUtil.ADD_NEW_TAB, ImageUtil.ADD_NEW_TAB_DARK);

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

    /**
     * The window-scoped objects, created in {@code createPartControl} and shared by identity with
     * every tab: one guideline store (R-AMD-3) and one codegraph connection (R-SC-1). Never a copy —
     * a second store over the same stored value would write its stale list back and resurrect what
     * another tab forgot (ADR-0087), and a second connection would open a second server for the
     * same workDir (R-CG-4). This host is the only reader and the only one allowed to close it.
     */
    private ChatWindowServices windowServices;

    @PostConstruct
    public void createPartControl(Composite parent) {
        this.parent = parent;
        ensureChatToolbar();
        chatTabs = new ChatTabs();
        var context = FrameworkUtil.getBundle(AIChatView.class).getBundleContext();
        if (context != null) {
            registration = context.registerService(ChatTabs.class, chatTabs, null);
        }
        // The window's objects, built once here and handed to every tab through the carrier. The
        // connection starts with an EMPTY registry list on purpose — each tab attaches its own
        // agent-facing registries (R-SC-1), so nothing here has to know how many tabs exist.
        var workspaceContext = new UserContext();
        var codegraph = new CodegraphConnectionService(workspaceContext::getCurrentProject,
                List.of(), new DefaultCodegraphProbe());
        windowServices = new ChatWindowServices(workspaceContext, new WorkspaceMemoryTool(), codegraph);
        tabbedPane = new ChatTabbedPane(parent, chatTabs, windowServices);
    }

    /**
     * Teardown order is the ownership order: every tab lets go of its registries first
     * ({@code tabbedPane.dispose()}), then the registry and the service publication go away, and the
     * window closes its own connection LAST (ADR-0069 — only the owner closes, and only when nobody
     * is left to adopt from it).
     */
    @PreDestroy
    public void dispose() {
        if (tabbedPane != null) tabbedPane.dispose();
        if (registration != null) registration.unregister();
        if (chatTabs != null) chatTabs.dispose();
        if (windowServices != null) windowServices.close();
    }

    @Focus
    public void setFocus() {
        if (tabbedPane != null) tabbedPane.setFocus();
    }

    /**
     * R-AMD-3: one button per window, and it opens that window's single store — read through the
     * carrier, never through a second field, so the button and the tabs cannot diverge. Null before
     * {@code createPartControl} is a lifecycle remainder, not a fault worth logging — nothing opens.
     */
    public void openAgentMemoryDialog() {
        if (parent == null || parent.isDisposed() || windowServices == null) return;
        var memoryTool = windowServices.memoryTool();
        AgentMemoryDialog.open(parent.getShell(), memoryTool::guidelines, memoryTool::forgetSlot);
    }

    /**
     * R-TABS-10 (org.sterl.llmpeon/docs/tabs/chat-tabs.md): the view toolbar's new-tab entry routes
     * here. The pane owns tab creation — lane number, registration, title — this host only hands the
     * request on; no pane before {@code createPartControl}, so nothing happens there.
     */
    public void addNewChatTab() {
        if (tabbedPane == null) return;
        tabbedPane.openNewTab();
    }

    /**
     * The part toolbar, built at runtime — a persisted MPart never receives a descriptor toolbar via
     * model merge. Idempotent PER BUTTON: a view saved by an older version knows only that version's
     * buttons, so a missing one is appended in strip order and an existing one only gets its theme
     * icon re-resolved.
     */
    private void ensureChatToolbar() {
        if (part == null) return;
        boolean dark = EclipseUiUtil.DARK_THEME_NAME.equals(EclipseUiUtil.resolveTheme());
        MToolBar toolbar = part.getToolbar();
        boolean created = toolbar == null;
        if (created) {
            toolbar = MMenuFactory.INSTANCE.createToolBar();
            toolbar.setElementId("org.sterl.llmpeon.toolbar.chat");
        }
        ensureToolItem(toolbar, AGENT_MEMORY_BUTTON, dark);
        ensureToolItem(toolbar, NEW_CHAT_TAB_BUTTON, dark);
        // an empty toolbar is never installed — with a missing command, the error log is the report
        if (created && !toolbar.getChildren().isEmpty()) part.setToolbar(toolbar);
    }

    /** Appends the button when the model does not carry it yet, else only re-resolves its theme icon. */
    private void ensureToolItem(MToolBar toolbar, ToolButton button, boolean dark) {
        for (var child : toolbar.getChildren()) {
            if (child instanceof MToolItem item && button.itemId().equals(item.getElementId())) {
                item.setIconURI(dark ? button.darkIcon() : button.lightIcon());
                return;
            }
        }
        MCommand command = application == null ? null : application.getCommand(button.commandId());
        if (command == null) {
            LOG.error("Command " + button.commandId()
                    + " not found in the application model — the toolbar button '" + button.tooltip() + "' is skipped");
            return;
        }
        MHandledToolItem item = MMenuFactory.INSTANCE.createHandledToolItem();
        item.setElementId(button.itemId());
        item.setLabel("");
        item.setIconURI(dark ? button.darkIcon() : button.lightIcon());
        item.setTooltip(button.tooltip());
        item.setCommand(command);
        toolbar.getChildren().add(item);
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
