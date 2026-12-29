package org.sterl.llmpeon.parts.tab;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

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

    @After
    public void disposePane() {
        if (pane == null) return;
        var p = pane;
        pane = null;
        try {
            ui(() -> { p.dispose(); return null; });
        } catch (RuntimeException ignored) {
            // display already gone — nothing to dispose
        }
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

    private static Path stateRoot() {
        return Platform.getStateLocation(Platform.getBundle(PeonConstants.PLUGIN_ID))
                .append("state").toFile().toPath();
    }
}
