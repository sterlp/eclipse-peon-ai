package org.sterl.llmpeon.parts.tab;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Platform;
import org.junit.After;
import org.junit.Test;
import org.sterl.llmpeon.parts.PeonConstants;
import org.sterl.llmpeon.parts.tools.memory.WorkspaceMemoryTool;
import org.sterl.llmpeon.test.AbstractSwtUiTest;
import org.sterl.llmpeon.test.PlatformLogWatch;

/**
 * Issue #190 review (PR #195) — regression tests for the two ChatTabbedPane bugs:
 *
 * 1. CTabFolder.setSelection() does NOT fire SWT.Selection (SWT 3.136 bytecode: the
 *    Selection dispatch lives only in the package-private setSelection(int, boolean
 *    notify), used by user interaction) — programmatic selection must activate the tab
 *    in the ChatTabs registry explicitly (restore anchor #1, «+» after a click).
 * 2. CTabItem.dispose() does NOT dispose the control — closeTab must dispose the tab's
 *    widget tree explicitly (SWT leak incl. the markdown browser).
 *
 * <p>And the window store chain of ADR-0087: the store given to the pane must reach every tab's
 * service by identity — this is the only proof of the whole Pane → Panel → Service →
 * SharedToolsComponent chain, so the pane is built for real here.</p>
 */
public class ChatTabbedPaneTest extends AbstractSwtUiTest {

    private ChatTabbedPane pane;
    /** A lane dir a test created — gone after the test, so the next lane scan starts clean. */
    private Path createdLaneDir;

    @After
    public void disposePane() throws IOException {
        if (pane == null) return;
        var p = pane;
        pane = null;
        try {
            ui(() -> { p.dispose(); return null; });
        } catch (RuntimeException ignored) {
            // display already gone — nothing to dispose
        }
        if (createdLaneDir == null) return;
        var dir = createdLaneDir;
        createdLaneDir = null;
        LaneStore.writeLabel(dir, null); // removes lane.properties first — then the dir is empty
        Files.deleteIfExists(dir);
    }

    @Test
    public void programmaticNewTabActivatesInTheRegistry() {
        var chatTabs = new ChatTabs();
        pane = ui(() -> new ChatTabbedPane(shell, chatTabs, new WorkspaceMemoryTool()));
        var legacy = pane.openTabs().get(0);
        // what a user click on tab #1 does to the registry
        chatTabs.setActive(legacy.panel.getService());

        var added = ui(() -> pane.addTab());

        assertEquals("the programmatically added tab must become the active service",
                added.panel.getService(), chatTabs.activeService().orElse(null));
    }

    @Test
    public void restoreSelectsTheLegacyLaneAsActive() throws Exception {
        var lanes = LaneStore.lanesDir(stateRoot());
        Files.createDirectories(lanes.resolve("2"));
        Files.createDirectories(lanes.resolve("3"));
        try {
            var chatTabs = new ChatTabs();
            pane = ui(() -> new ChatTabbedPane(shell, chatTabs, new WorkspaceMemoryTool()));

            var tabs = pane.openTabs();
            assertEquals("legacy + two restored lanes", 3, tabs.size());
            assertEquals("after restore, #1 (legacy) must be the active service",
                    tabs.get(0).panel.getService(), chatTabs.activeService().orElse(null));
        } finally {
            Files.deleteIfExists(lanes.resolve("2"));
            Files.deleteIfExists(lanes.resolve("3"));
        }
    }

    // UC-TABS-4
    @Test
    public void closeTabDisposesTheTabWidgets() {
        pane = ui(() -> new ChatTabbedPane(shell, new ChatTabs(), new WorkspaceMemoryTool()));
        var extra = ui(() -> pane.addTab());
        assertFalse("the tab composite must be alive before close", extra.composite.isDisposed());

        ui(() -> { pane.closeTab(extra); return null; });

        assertTrue("closeTab must dispose the widget tree — CTabItem.dispose() does not",
                extra.composite.isDisposed());
        assertEquals("one tab must remain", 1, pane.openTabs().size());
    }

    // UC-AMD-3
    @Test
    public void everyTabSharesTheOneWindowStore() throws Exception {
        // GIVEN a window with three lanes (legacy #1 + restored 2 and 3) and one store handed to the pane
        var lanes = LaneStore.lanesDir(stateRoot());
        Files.createDirectories(lanes.resolve("2"));
        Files.createDirectories(lanes.resolve("3"));
        var store = new WorkspaceMemoryTool();
        try {
            pane = ui(() -> new ChatTabbedPane(shell, new ChatTabs(), store));

            // WHEN the tabs are built, THEN none of them holds a store of its own
            var tabs = pane.openTabs();
            assertEquals("legacy + two restored lanes", 3, tabs.size());
            for (var tab : tabs) {
                assertSame("lane " + tab.laneNumber + " must use the window's store, not a copy (ADR-0087)",
                        store, tab.panel.getService().getWorkspaceMemoryTool());
            }
        } finally {
            Files.deleteIfExists(lanes.resolve("2"));
            Files.deleteIfExists(lanes.resolve("3"));
        }
    }

    /**
     * UC-TABS-12 (org.sterl.llmpeon/docs/chat-tabs.md R-TABS-4): the workbench disposes the
     * CTabFolder — and with it every CTabItem — BEFORE {@code AIChatView.dispose()} reaches the pane
     * (PartRenderingEngine.safeRemoveGui). Paul's stack: ChatTabbedPane.dispose →
     * CTabItem.setControl(null) → "Widget is disposed". The fixture reproduces that order by
     * disposing the folder itself, then runs the pane teardown.
     */
    // UC-TABS-12
    @Test
    public void closingTheViewWithADisposedFolderLogsNothing() {
        pane = ui(() -> new ChatTabbedPane(shell, new ChatTabs(), new WorkspaceMemoryTool()));
        ui(() -> pane.addTab());
        var tabs = pane.openTabs();
        assertEquals("the fixture needs two open tabs", 2, tabs.size());
        var tabFolder = tabs.get(0).composite.getParent(); // the workbench owns this one

        var log = PlatformLogWatch.start();
        try {
            // GIVEN: view teardown starts on the workbench side — folder first, items with it
            ui(() -> {
                tabFolder.dispose();
                return null;
            });
            assertTrue("fixture must reproduce the workbench order — the tab item is already disposed",
                    ui(() -> tabs.get(0).item.isDisposed()));

            // WHEN: the pane's own teardown follows over both tabs
            ui(() -> {
                pane.dispose();
                return null;
            }); // nothing may escape — ui() turns any exception into a test failure

            // THEN: the pane forgot both tabs ...
            assertEquals("the pane must forget both tabs", 0, pane.openTabs().size());
            // ... and the error log stayed clean for the disposed-widget family
            assertEquals("no disposed-widget entry may reach the error log — " + log.report(), 0,
                    log.count(IStatus.WARNING, "Widget is disposed"));
        } finally {
            log.close();
        }
    }

    /**
     * R-TABS-9 (org.sterl.llmpeon/docs/chat-tabs.md): no state shows a title without its lane number —
     * restored lane with label, lane without label, fresh tab, and lane 1, whose label lives in the
     * state root (Paul's workspace kept `title=asdasd` there: it has to read `#1 asdasd`).
     */
    // UC-TABS-9
    @Test
    public void titleAlwaysCarriesTheLaneNumber() throws Exception {
        // GIVEN persisted BEFORE the pane is built: lane 2 with a label, lane 3 without one,
        // and lane 1's label in the state root
        var lanes = LaneStore.lanesDir(stateRoot());
        Files.createDirectories(lanes.resolve("2"));
        Files.createDirectories(lanes.resolve("3"));
        LaneStore.writeLabel(lanes.resolve("2"), "debug startup");
        LaneStore.writeLabel(stateRoot(), "asdasd");
        try {
            pane = ui(() -> new ChatTabbedPane(shell, new ChatTabs(), new WorkspaceMemoryTool()));
            var tabs = pane.openTabs();

            // THEN every title carries its number, the label behind it, and nothing else
            assertEquals("legacy + two restored lanes", 3, tabs.size());
            assertEquals("lane 1 reads its state-root label as number plus label", "#1 asdasd",
                    ui(() -> tabs.get(0).item.getText()));
            assertEquals("a restored lane keeps number AND label", "#2 debug startup",
                    ui(() -> tabs.get(1).item.getText()));
            assertEquals("a lane without a label shows the number alone", "#3",
                    ui(() -> tabs.get(2).item.getText()));

            // AND WHEN a fresh tab opens, THEN it carries its number from the first paint on
            var added = ui(() -> pane.addTab());
            assertEquals("a new tab shows its number", "#4", ui(added.item::getText));
        } finally {
            LaneStore.writeLabel(stateRoot(), null);
            LaneStore.writeLabel(lanes.resolve("2"), null);
            LaneStore.writeLabel(lanes.resolve("3"), null);
            Files.deleteIfExists(lanes.resolve("2"));
            Files.deleteIfExists(lanes.resolve("3"));
        }
    }

    /**
     * UC-TABS-13 (org.sterl.llmpeon/docs/chat-tabs.md): renaming stays clean — the dialog opens with
     * the stored label, a leading "#<n>" of THIS lane is dropped before storing, so the title never
     * stacks a number. Includes UC-TABS-9's reopen step: after a restart the title still reads
     * number plus label.
     */
    // UC-TABS-9, UC-TABS-13
    @Test
    public void renameNeverStacksTheNumber() throws Exception {
        pane = ui(() -> new ChatTabbedPane(shell, new ChatTabs(), new WorkspaceMemoryTool()));
        var tab = ui(() -> pane.addTab());
        assertEquals("the fixture needs lane 2", 2, tab.laneNumber);
        var laneDir = tab.stateDir; // the pane's own dir for this lane — no hard-coded path
        // A lane dir exists as soon as the tab has history. Renaming a NEVER-USED lane (dir still
        // missing) is the open question reported to Jon — R-TABS-9 covers the lane that persists.
        Files.createDirectories(laneDir);
        createdLaneDir = laneDir; // removed by disposePane(), whatever this test does next
        assertEquals("a fresh tab is the number alone", "#2", ui(tab.item::getText));

        // WHEN the user renames it, THEN the number stays visible and the store keeps the bare label
        ui(() -> {
            pane.applyRename(tab, "debug startup");
            return null;
        });
        assertEquals("the title must keep the number visible", "#2 debug startup", ui(tab.item::getText));
        assertEquals("the stored value stays the bare label — composition is display only",
                "debug startup", LaneStore.readLabel(laneDir));

        // THEN the dialog opens with the label, never with the composed title
        assertEquals("prefill must be the stored label", "debug startup",
                ui(() -> pane.renameInitialText(tab)));

        // WHEN the window closes and reopens, THEN the composed title survives the restart
        var closing = pane;
        pane = null;
        ui(() -> {
            closing.dispose();
            return null;
        });
        pane = ui(() -> new ChatTabbedPane(shell, new ChatTabs(), new WorkspaceMemoryTool()));
        var restored = pane.openTabs().get(1);
        assertEquals("after a reopen the title still reads number plus label", "#2 debug startup",
                ui(restored.item::getText));
        assertEquals("and the dialog still prefills with the label alone", "debug startup",
                ui(() -> pane.renameInitialText(restored)));

        // WHEN the user submits the displayed title plus more text, THEN the number is dropped once
        ui(() -> {
            pane.applyRename(restored, "#2 debug startup two");
            return null;
        });
        assertEquals("a copied title must not stack a second number", "debug startup two",
                LaneStore.readLabel(laneDir));
        assertEquals("#2 debug startup two", ui(restored.item::getText));

        // WHEN the input leaves nothing after the strip, THEN the current label and title stay
        ui(() -> {
            pane.applyRename(restored, "  #2  ");
            return null;
        });
        assertEquals("an input empty after the strip changes nothing", "debug startup two",
                LaneStore.readLabel(laneDir));
        assertEquals("#2 debug startup two", ui(restored.item::getText));

        // WHEN another lane's number leads the input, THEN it belongs to the label
        ui(() -> {
            pane.applyRename(restored, "#22 lane");
            return null;
        });
        assertEquals("only this lane's own prefix is dropped", "#22 lane",
                LaneStore.readLabel(laneDir));
    }


    private static Path stateRoot() {
        return Platform.getStateLocation(Platform.getBundle(PeonConstants.PLUGIN_ID))
                .append("state").toFile().toPath();
    }
}
