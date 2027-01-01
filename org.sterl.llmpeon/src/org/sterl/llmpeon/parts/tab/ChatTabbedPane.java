package org.sterl.llmpeon.parts.tab;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.dialogs.InputDialog;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.MenuItem;
import org.sterl.llmpeon.context.UserContext;
import org.sterl.llmpeon.parts.PeonConstants;
import org.sterl.llmpeon.parts.ai.ChatWindowServices;
import org.sterl.llmpeon.parts.shared.EclipseUiUtil;
import org.sterl.llmpeon.parts.widget.WidgetCss;
import org.sterl.llmpeon.shared.FileUtils;

import jakarta.annotation.Nullable;

/**
 * The chat-tab pane (issue #190): a CTabFolder where every tab is one {@link ChatSessionPanel}
 * with its own {@code PeonAiService}, numbered per R-LANE-5 (spec: core docs {@code lanes.md},
 * #193 branch — plugin-side stopgap until the core LaneRegistry lands).
 *
 * <p>Numbering: every tab gets the smallest free lane number; the tab shows {@code #<n>} and the
 * number is the key of its history dir {@code state/lanes/<n>} (lane 1 keeps the legacy state
 * root, so existing histories survive). Renaming changes the display label only (persisted in
 * the lane dir), never the number. Closing a tab deletes its lane dir; closing the VIEW keeps
 * every dir — the next view creation restores all existing lanes with their history.</p>
 *
 * <p>All tabs share the window's objects through {@link ChatWindowServices} — one workspace
 * {@link UserContext} (project/selection stay in sync), one guideline store (ADR-0087) and one
 * codegraph connection (R-SC-1, org.sterl.llmpeon/docs/tabs/shared-connections.md) — while the
 * conversations stay isolated. Shortcuts: Ctrl+Tab / Ctrl+Shift+Tab / Ctrl+PageDown /
 * Ctrl+PageUp cycle; close = middle-click or context menu (Ctrl+T/Ctrl+W need E4 command
 * contributions — the workbench bindings intercept them).</p>
 */
public class ChatTabbedPane {

    private static final ILog LOG = Platform.getLog(ChatTabbedPane.class);

    /**
     * The window's objects, handed in by the view host and given to every tab — shared, never copied
     * (ADR-0087 for the guideline store, R-SC-1 for the codegraph connection, and one workspace
     * {@link UserContext} so project/selection stay in sync across tabs). Required on purpose: a tab
     * container without it is the bug this carrier fixes, and a nullable default would hide the
     * wiring fault again.
     */
    private final ChatWindowServices windowServices;

    private final List<ChatTab> tabs = new ArrayList<>();
    private final Composite parent;
    /** The per-workbench registry (GR-4 replacement for the static service handle) — owned by the view host. */
    private final ChatTabs chatTabs;

    private CTabFolder folder;
    private MenuItem closeMenuItem;
    private MenuItem renameMenuItem;

    public ChatTabbedPane(Composite parent, ChatTabs chatTabs, ChatWindowServices windowServices) {
        this.parent = parent;
        this.chatTabs = chatTabs;
        this.windowServices = Objects.requireNonNull(windowServices,
                "the window's objects — every tab shares them (ADR-0087, R-SC-1)");
        build();
        var legacy = addLegacyTab();    // #1 — the workspace state root, existing history survives
        restoreExistingLanes(legacy);   // every persisted state/lanes/<n> reopens with its history
    }

    private void build() {
        GridLayout layout = new GridLayout(1, false);
        layout.marginWidth = 0;
        layout.marginHeight = 0;
        layout.verticalSpacing = 0;
        parent.setLayout(layout);

        // R-TABS-10 (org.sterl.llmpeon/docs/tabs/chat-tabs.md): the folder IS the first row of the
        // view's client area. Opening a tab is a view-toolbar entry (AIChatView), never a tool row
        // of its own — the row cost a line of the smallest area in the IDE.
        folder = new CTabFolder(parent, SWT.TOP);
        folder.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        folder.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
            var tab = tabOf(e.item);
            if (tab != null) activate(tab);
        }));
        // Middle-click closes a tab; the context menu offers new/close/rename.
        folder.addListener(SWT.MouseDown, e -> {
            if (e.button == 2) closeTab(tabOf(e.item));
        });
        folder.setMenu(buildContextMenu());

        // Shortcuts — the listener sits on the view composite so events bubbling up from any
        // child (chat input, tab folder) reach it; consumed events stop the workbench binding.
        parent.addListener(SWT.KeyDown, e -> onKeyDown((Event) e));
    }

    private Menu buildContextMenu() {
        var menu = new Menu(folder);
        var newItem = new MenuItem(menu, SWT.PUSH);
        newItem.setText("New chat tab");
        newItem.addListener(SWT.Selection, e -> openNewTab());
        new MenuItem(menu, SWT.SEPARATOR);
        closeMenuItem = new MenuItem(menu, SWT.PUSH);
        closeMenuItem.setText("Close tab");
        closeMenuItem.addListener(SWT.Selection, e -> closeTab(selectedTab()));
        renameMenuItem = new MenuItem(menu, SWT.PUSH);
        renameMenuItem.setText("Rename\u2026");
        renameMenuItem.addListener(SWT.Selection, e -> renameTab(selectedTab()));
        folder.addMenuDetectListener(e -> {
            var tab = selectedTab();
            closeMenuItem.setEnabled(tab != null && tabs.size() > 1);
            renameMenuItem.setEnabled(tab != null);
        });
        return menu;
    }

    // -------------------------------------------------------------------------
    // Tab lifecycle
    // -------------------------------------------------------------------------

    /** A new tab (view toolbar, context menu): the smallest free lane number, empty history, title "#n". */
    ChatTab addTab() { // package-private: test seam; the host route is openNewTab()
        var open = tabs.stream().map(t -> t.laneNumber).toList();
        var number = LaneStore.smallestFreeNumber(lanesDir(), open);
        return createTab(number, lanesDir().resolve(String.valueOf(number)), null);
    }

    /** The legacy first tab: number 1, history dir = the workspace state root (never deleted). */
    private ChatTab addLegacyTab() {
        return createTab(1, null, LaneStore.readLabel(legacyStateDir()));
    }

    /** Restores every persisted lane (ascending) with its label; #1 stays selected (the anchor). */
    private void restoreExistingLanes(ChatTab legacy) {
        for (var number : LaneStore.existingLanes(lanesDir())) {
            var dir = lanesDir().resolve(String.valueOf(number));
            createTab(number, dir, LaneStore.readLabel(dir));
        }
        select(legacy);
    }

    /** Creates one tab: panel (its own PeonAiService), registry registration, CTabItem. */
    private ChatTab createTab(int number, @Nullable Path stateDir, @Nullable String label) {
        var composite = new Composite(folder, SWT.NONE);
        // The container needs the header's CSS class of its own: the E4 engine matches a class on
        // the widget itself and never inherits it from an ancestor, so without this line the tab
        // paints the SWT default (#ececec light, #48484c dark) as a frame around head and chat.
        WidgetCss.applyCssClass(composite, EclipseUiUtil.CSS_CLASS_HEADER_BAR_WIDGET);
        var panel = new ChatSessionPanel(composite, windowServices.context(), stateDir, windowServices);
        chatTabs.register(panel.getService()); // before select() — activation resolves the service through the registry
        var tab = new ChatTab(number, composite, panel, stateDir);
        var item = new CTabItem(folder, SWT.NONE);
        item.setControl(composite);
        item.setData(tab);
        item.setText(titleFor(number, label));
        tab.item = item;
        tabs.add(tab);
        select(tab);
        return tab;
    }

    /**
     * The activated tab becomes the service the config UI resolves through the registry.
     * The title (titleFor) is written at creation/restore/rename ONLY, never dynamically: the
     * agent name must not overwrite the user's label (R-LANE-5).
     */
    private void activate(ChatTab tab) {
        chatTabs.setActive(tab.panel.getService());
    }

    /**
     * Programmatic selection — CTabFolder.setSelection() does NOT fire SWT.Selection
     * (SWT 3.136 bytecode: the Selection dispatch lives only in the package-private
     * setSelection(int, boolean notify), used by user interaction), so the registry
     * activation must be explicit here. User clicks still activate through the folder's
     * selection listener.
     */
    private void select(ChatTab tab) {
        folder.setSelection(tab.item);
        activate(tab);
    }

    /** Test seam: the open tabs in creation order (lane 1 first). */
    List<ChatTab> openTabs() {
        return List.copyOf(tabs);
    }

    void closeTab(ChatTab tab) { // package-private: test seam
        if (tab == null || tabs.size() <= 1) return; // the last tab stays — an empty view has no chat
        if (tab.panel.getService().getActiveAgent().isWorking()) {
            var ok = MessageDialog.openConfirm(folder.getShell(), "Close chat tab",
                    "The agent is still working — closing the tab cancels the running turn. Close anyway?");
            if (!ok) return;
        }
        tabs.remove(tab);
        chatTabs.unregister(tab.panel.getService());
        tab.panel.dispose(); // cancels the turn monitor, releases MCP/voice/pref listener
        tab.composite.dispose(); // CTabItem.dispose() does NOT dispose its control — free the widget tree explicitly
        // the lane dir is tab-private and never restored; null (legacy lane 1) is a no-op. One warning for
        // the whole run, never one per entry, and the capability itself never throws - so nothing here can
        // keep the item disposal below from running, which is what holds folder and registry together
        // (R-SH-2, org.sterl.llmpeon.core/docs/shared-capabilities.md).
        var cleanup = FileUtils.deleteRecursively(tab.stateDir);
        if (!cleanup.enumerated()) {
            LOG.warn("chat lane cleanup could not enumerate " + tab.stateDir + " — " + cleanup.reasonLabel());
        } else if (!cleanup.fullyDeleted()) {
            LOG.warn("chat lane cleanup blocked in " + tab.stateDir + " — deleted " + cleanup.deleted()
                    + " of " + cleanup.found() + " entries, first undeletable " + cleanup.blocked());
        }
        tab.item.setControl(null);
        tab.item.dispose();
        // the folder auto-selects a neighbour — keep the registry on what stays visible
        var sel = tabOf(folder.getSelection());
        if (sel != null) activate(sel);
    }

    private void renameTab(ChatTab tab) {
        if (tab == null) return;
        var dialog = new InputDialog(folder.getShell(), "Rename chat tab", "Tab name:",
                renameInitialText(tab), null);
        if (dialog.open() == InputDialog.OK) {
            applyRename(tab, dialog.getValue());
        }
    }

    /**
     * R-TABS-13 (org.sterl.llmpeon/docs/tabs/chat-tabs.md): the dialog opens with the stored LABEL,
     * never with the composed title — that would stack another number into the label every round.
     */
    String renameInitialText(ChatTab tab) { // package-private: test seam
        var label = LaneStore.readLabel(labelDir(tab));
        return label == null ? "" : label;
    }

    /**
     * Stores the typed name as this lane's label and repaints its title. A leading "#<n>" of THIS
     * lane goes first (R-TABS-13) — the user may have copied the displayed title. What is left
     * empty changes nothing: the current label and title stay.
     */
    void applyRename(ChatTab tab, String typed) { // package-private: test seam
        var label = withoutOwnNumber(tab.laneNumber, typed == null ? "" : typed.trim());
        if (label.isEmpty()) return;
        tab.item.setText(titleFor(tab.laneNumber, label));
        // the label persists with the lane; the NUMBER (its address) never changes
        LaneStore.writeLabel(labelDir(tab), label);
    }

    /**
     * R-TABS-9 (org.sterl.llmpeon/docs/tabs/chat-tabs.md): the ONE title rule — "#<n>" plus the label
     * when one exists. The number is the lane's address (its history dir, its lane messages), so no
     * state — fresh tab, restore, rename — may show a title without it. Persisted stays the bare
     * label; the composition is a display rule, nothing is migrated.
     */
    private static String titleFor(int laneNumber, @Nullable String label) {
        return label == null || label.isBlank() ? "#" + laneNumber : "#" + laneNumber + " " + label;
    }

    /** This lane's prefix only, and only when what follows starts apart from it — "#22" is not "#2". */
    private static String withoutOwnNumber(int laneNumber, String text) {
        var prefix = "#" + laneNumber;
        if (!text.startsWith(prefix)) return text;
        var rest = text.substring(prefix.length());
        return rest.isEmpty() || Character.isWhitespace(rest.charAt(0)) ? rest.trim() : text;
    }

    /**
     * View teardown: every tab goes — cancel + release. The lane dirs PERSIST so the next view
     * creation restores them with their history (R-LANE-5: only closing a TAB deletes its dir).
     *
     * <p>R-TABS-4 (org.sterl.llmpeon/docs/tabs/chat-tabs.md): the workbench disposes the CTabFolder — and
     * with it every CTabItem — BEFORE it destroys the view, so this teardown normally arrives at
     * items that are already gone; touching them is what wrote {@code Widget is disposed} into the
     * error log. An item is unbound and closed only while it is alive. Deliberately no try/catch:
     * a swallowed exception silences the log without releasing anything, and would stay silent if
     * the order ever changed back.</p>
     */
    public void dispose() {
        for (var tab : new ArrayList<>(tabs)) {
            tabs.remove(tab);
            tab.panel.dispose();
            if (tab.item.isDisposed()) continue; // the workbench got here first — nothing left to unbind
            tab.item.setControl(null);
            tab.item.dispose();
        }
    }

    // -------------------------------------------------------------------------
    // Host API
    // -------------------------------------------------------------------------

    /**
     * Every tab's panel — the host fans workspace events (Eclipse selection) out to ALL of them:
     * the UserContext is shared (one update reaches every tab) but each tab's service wires the
     * project into its OWN tools, so every service must see the event.
     */
    public List<ChatSessionPanel> panels() {
        return tabs.stream().map(tab -> tab.panel).toList();
    }

    /**
     * R-TABS-10 (org.sterl.llmpeon/docs/tabs/chat-tabs.md): both new-tab entries — the view toolbar
     * and the tab context menu — open a tab through here, so the focus rule holds for either. The
     * pane stays the owner of tab creation — lane number, registration, title — the caller only
     * routes to it.
     *
     * <p>The new tab's input takes the focus. That lives here and NOT in {@code createTab}: a restore
     * creates every tab and then selects the anchor, so focusing on creation would leave the caret in
     * a tab the user is not looking at.</p>
     */
    public void openNewTab() {
        addTab().panel.setFocus();
    }

    public void setFocus() {
        var tab = selectedTab();
        if (tab != null) tab.panel.setFocus();
    }

    // -------------------------------------------------------------------------
    // Keyboard / lookup
    // -------------------------------------------------------------------------

    private void onKeyDown(Event e) {
        if ((e.stateMask & SWT.CTRL) == 0) return;
        if (e.keyCode == SWT.PAGE_DOWN || e.keyCode == SWT.TAB || e.character == '\t') {
            // Ctrl+Tab arrives as a TAB key code or a '\t' character depending on the platform
            consume(e);
            selectRelative((e.stateMask & SWT.SHIFT) != 0 ? -1 : 1);
        } else if (e.keyCode == SWT.PAGE_UP) {
            consume(e);
            selectRelative(-1);
        }
    }

    /** Consumed events stop here — the workbench binding must not run. */
    private static void consume(Event e) {
        e.type = SWT.None;
    }

    private void selectRelative(int delta) {
        if (tabs.size() <= 1) return;
        var next = Math.floorMod(folder.getSelectionIndex() + delta, tabs.size());
        var tab = tabs.get(next);
        select(tab);
        tab.panel.setFocus(); // keyboard path: the new tab's input takes the focus
    }

    private ChatTab selectedTab() {
        return tabOf(folder.getSelection());
    }

    private static ChatTab tabOf(Object item) {
        return item instanceof CTabItem cti ? (ChatTab) cti.getData() : null;
    }

    // -------------------------------------------------------------------------
    // State dirs
    // -------------------------------------------------------------------------

    /** The workspace-metadata state dir (ADR-0041 R2) — the dir the legacy single view uses. */
    private static Path legacyStateDir() {
        return Platform.getStateLocation(Platform.getBundle(PeonConstants.PLUGIN_ID))
                .append("state").toFile().toPath();
    }

    private static Path lanesDir() {
        return LaneStore.lanesDir(legacyStateDir());
    }

    /** Lane 1 keeps its label in the state root — its dir is the legacy root, not state/lanes/1. */
    private static Path labelDir(ChatTab tab) {
        return tab.stateDir != null ? tab.stateDir : legacyStateDir();
    }
}