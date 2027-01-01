package org.sterl.llmpeon.parts.tab;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.Platform;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.sterl.llmpeon.context.UserContext;
import org.sterl.llmpeon.parts.PeonConstants;
import org.sterl.llmpeon.parts.ai.ChatWindowServices;
import org.sterl.llmpeon.parts.ai.CodegraphConnectionService;
import org.sterl.llmpeon.parts.ai.CodegraphConnectionService.Kind;
import org.sterl.llmpeon.parts.tools.memory.WorkspaceMemoryTool;
import org.sterl.llmpeon.shared.FileUtils;
import org.sterl.llmpeon.test.AbstractSwtUiTest;
import org.sterl.llmpeon.test.CodegraphTestDoubles.FakeProbe;
import org.sterl.llmpeon.test.CodegraphTestDoubles.RecordingService;
import org.sterl.llmpeon.test.PlatformLogWatch;
import org.sterl.llmpeon.test.SwtUi;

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
 *
 * <p>And the window ownership of the codegraph connection (R-SC-1,
 * org.sterl.llmpeon/docs/tabs/shared-connections.md): two tabs of one window share one connection,
 * and rebinding the project leaves no second one behind.</p>
 */
public class ChatTabbedPaneTest extends AbstractSwtUiTest {

    private ChatTabbedPane pane;
    /** A lane dir a test created — gone after the test, so the next lane scan starts clean. */
    private Path createdLaneDir;

    /**
     * Each test builds a tab and every tab's panel builds its {@code ChatMarkdownWidget}; without a
     * browser engine on the machine nothing here can run, so the class skips instead of erroring.
     */
    @Before
    public void requireBrowserEngine() {
        SwtUi.assumeBrowserEngineAvailable();
    }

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
        pane = ui(() -> new ChatTabbedPane(shell, chatTabs, testWindow()));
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
            pane = ui(() -> new ChatTabbedPane(shell, chatTabs, testWindow()));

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
        pane = ui(() -> new ChatTabbedPane(shell, new ChatTabs(), testWindow()));
        var extra = ui(() -> pane.addTab());
        assertFalse("the tab composite must be alive before close", extra.composite.isDisposed());

        ui(() -> { pane.closeTab(extra); return null; });

        assertTrue("closeTab must dispose the widget tree — CTabItem.dispose() does not",
                extra.composite.isDisposed());
        assertEquals("one tab must remain", 1, pane.openTabs().size());
    }

    /**
     * UC-SH-1 (org.sterl.llmpeon.core/docs/shared-capabilities.md R-SH-2): closing a tab whose lane holds
     * an entry that cannot be deleted reports the blocked run ONCE, naming the lane, how far the run got
     * and which entry stayed. The old own walk logged one warning per entry — what a UI teardown must not
     * do. Both directions are asserted: the blocked lane logs exactly one line, the lane that deletes
     * fully logs nothing at all.
     */
    // UC-SH-1
    @Test
    public void closingATabWithUndeletableLaneContentLogsOneCleanupLine() throws Exception {
        Assume.assumeTrue("the fixture needs POSIX permissions to block a delete",
                FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
        // GIVEN lane 2 persisted BEFORE the pane is built, in the UC-SH-1 shape: two subfolders, one file each
        var lanes = LaneStore.lanesDir(stateRoot());
        var lane = lanes.resolve("2");
        var blocked = lane.resolve("a");
        var cleanLane = lanes.resolve("3"); // the counterpart: deletable in full, so it must stay silent
        Files.createDirectories(blocked);
        Files.writeString(blocked.resolve("f.txt"), "history that goes");
        Files.createDirectories(lane.resolve("b"));
        Files.writeString(lane.resolve("b/f.txt"), "history that goes");
        Files.createDirectories(cleanLane);
        pane = ui(() -> new ChatTabbedPane(shell, new ChatTabs(), testWindow()));
        var tabs = pane.openTabs();
        assertEquals("legacy plus the two fixture lanes", 3, tabs.size());
        var laneTab = tabs.get(1); // creation order: lane 1 first, restored lanes ascending
        assertEquals("the fixture lane must be the tab this test closes", 2, laneTab.laneNumber);
        var cleanTab = tabs.get(2);
        assertEquals("the empty lane must be the second tab closed here", 3, cleanTab.laneNumber);
        // the block: the lane dir itself refuses to lose an entry, so its own child is the first blocker
        Files.setPosixFilePermissions(lane, PosixFilePermissions.fromString("r-xr-xr-x"));
        try {
            assertChildDeleteIsBlocked(lanes);
            var log = PlatformLogWatch.start();
            try {
                // WHEN the tab closes
                ui(() -> {
                    pane.closeTab(laneTab);
                    return null;
                });

                // THEN one line for the whole run ...
                var entries = log.entries(IStatus.WARNING, "chat lane cleanup");
                assertEquals("one cleanup line per closed tab, never one per entry — " + log.report(), 1,
                        entries.size());
                // ... naming the lane, how far the run got and which entry stayed
                var message = entries.get(0).getMessage();
                assertTrue("the line must carry the lane dir, got: " + message,
                        message.contains(lane.toString()));
                assertTrue("the line must name the entry that blocked the run, got: " + message,
                        message.contains(blocked.toString()));
                assertTrue("the line must carry how far the run got, got: " + message,
                        message.contains("deleted 2 of 5"));
                // both leaves went before the abort, the folders that stand because of it stay
                assertFalse("the leaf under the blocked folder is gone", Files.exists(blocked.resolve("f.txt")));
                assertFalse("the leaf of the other folder is gone too", Files.exists(lane.resolve("b/f.txt")));
                assertTrue("the blocked folder must still stand — the run really was blocked",
                        Files.exists(blocked));

                // AND the counterpart under the same log watch: a lane that deletes fully stays silent
                ui(() -> {
                    pane.closeTab(cleanTab);
                    return null;
                });
                assertFalse("nothing blocked this lane, so its dir must be gone", Files.exists(cleanLane));
                assertEquals("a full delete must add no cleanup line — " + log.report(), 1,
                        log.entries(IStatus.WARNING, "chat lane cleanup").size());
            } finally {
                log.close();
            }
        } finally {
            Files.setPosixFilePermissions(lane, PosixFilePermissions.fromString("rwxr-xr-x"));
            // the dirs belong to this test; what the cleanup answers is not its subject (R-SH-2)
            FileUtils.deleteRecursively(lane);
            FileUtils.deleteRecursively(cleanLane); // may already be gone — a no-op then
        }
    }

    /**
     * Given check, not decoration: where the permissions enforce nothing, every blocked-run assertion
     * below holds under every mutation. Proven on a throwaway dir, so the lane stays the UC-SH-1 tree.
     */
    private static void assertChildDeleteIsBlocked(Path parent) throws IOException {
        Path probe = Files.createDirectories(parent.resolve("enforce-check"));
        Path child = probe.resolve("child.txt");
        Files.writeString(child, "x");
        Files.setPosixFilePermissions(probe, PosixFilePermissions.fromString("r-xr-xr-x"));
        IOException blocked = null;
        try {
            Files.delete(child);
        } catch (IOException expected) {
            blocked = expected;
        } finally {
            Files.setPosixFilePermissions(probe, PosixFilePermissions.fromString("rwxr-xr-x"));
        }
        Assume.assumeTrue("deleting inside " + probe + " is not blocked here — permissions enforce nothing",
                blocked != null);
    }


    /**
     * UC-SH-1 (org.sterl.llmpeon.core/docs/shared-capabilities.md R-SH-2): a lane dir the walk cannot read
     * is a cause in the result and never an exception — and a UI teardown must not die either way: by then
     * the tab is out of {@code tabs} and out of the registry, so a throw would leave the CTabItem standing
     * for a tab the pane forgot (zombie tab). SOLL: one warning of the same family naming the dir and the
     * cause, nothing deleted, and the disposal runs.
     */
    // UC-SH-1
    @Test
    public void closingATabWithUnreadableLaneContentStillFinishesTheTeardownAndLogsOnce() throws Exception {
        Assume.assumeTrue("the fixture needs POSIX permissions to block a read",
                FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
        // GIVEN lane 2 persisted BEFORE the pane is built, holding a subdirectory nothing can read. The
        // lane dir itself stays writable, so only the walk fails — not the panel's own work.
        var lanes = LaneStore.lanesDir(stateRoot());
        var lane = lanes.resolve("2");
        var closed = lane.resolve("closed");
        Files.createDirectories(closed);
        Files.writeString(closed.resolve("history.jsonl"), "content nobody can list");
        var free = lane.resolve("free.txt");
        Files.writeString(free, "content that goes");
        pane = ui(() -> new ChatTabbedPane(shell, new ChatTabs(), testWindow()));
        var tabs = pane.openTabs();
        assertEquals("legacy plus the fixture lane", 2, tabs.size());
        var laneTab = tabs.get(1); // creation order: lane 1 first, restored lanes ascending
        assertEquals("the fixture lane must be the tab this test closes", 2, laneTab.laneNumber);
        var folder = ui(() -> tabFolderOf(shell));
        assertNotNull("the pane must own a CTabFolder to assert the item count against", folder);
        Files.setPosixFilePermissions(closed, PosixFilePermissions.fromString("---------"));
        try {
            // GIVEN check, not decoration: a process that ignores the bits (root) can prove nothing here
            try (var listing = Files.newDirectoryStream(closed)) {
                listing.iterator().hasNext();
                fail("fixture does not block reading " + closed + " — permissions are not enforced");
            } catch (IOException expected) {
                // unreadable, so the delete cannot enumerate and has to answer with its cause
            }

            var log = PlatformLogWatch.start();
            try {
                // WHEN the tab closes on a lane the walk cannot read
                ui(() -> {
                    pane.closeTab(laneTab);
                    return null;
                });

                // THEN one line for the failed cleanup, naming the lane dir ...
                var entries = log.entries(IStatus.WARNING, "chat lane cleanup");
                assertEquals("exactly one cleanup line for the failed run — " + log.report(), 1,
                        entries.size());
                var message = entries.get(0).getMessage();
                assertTrue("the line must carry the lane dir, got: " + message,
                        message.contains(lane.toString()));
                // the unreadable dir is what the cause names — proof the cause reached the log (R-SH-2)
                assertTrue("the line must carry the reason, got: " + message,
                        message.contains(closed.toString()));
                assertTrue("a failed enumeration deletes nothing, so the readable entry stays",
                        Files.exists(free));
                // ... and the teardown finished: no item for a tab the pane already forgot
                assertEquals("the folder must hold only the remaining tab", 1,
                        ui(() -> folder.getItems()).length);
                assertTrue("the closed tab's item must be disposed", laneTab.item.isDisposed());
            } finally {
                log.close();
            }
        } finally {
            Files.setPosixFilePermissions(closed, PosixFilePermissions.fromString("rwxr-xr-x"));
            FileUtils.deleteRecursively(lane); // result ignored: the cleanup is not this test's subject
        }
    }

    /** The pane's CTabFolder, found by type under the shell — no production seam, no child index. */
    private static CTabFolder tabFolderOf(Composite parent) {
        for (var child : parent.getChildren()) {
            if (child instanceof CTabFolder folder) return folder;
            if (child instanceof Composite composite) {
                var found = tabFolderOf(composite);
                if (found != null) return found;
            }
        }
        return null;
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
            // The store reaches the pane inside the window's carrier — the carrier is the only way
            // window objects get to a tab, so the identity proof covers the whole chain.
            var window = windowWith(store);
            pane = ui(() -> new ChatTabbedPane(shell, new ChatTabs(), window));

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
     * UC-TABS-12 (org.sterl.llmpeon/docs/tabs/chat-tabs.md R-TABS-4): the workbench disposes the
     * CTabFolder — and with it every CTabItem — BEFORE {@code AIChatView.dispose()} reaches the pane
     * (PartRenderingEngine.safeRemoveGui). Paul's stack: ChatTabbedPane.dispose →
     * CTabItem.setControl(null) → "Widget is disposed". The fixture reproduces that order by
     * disposing the folder itself, then runs the pane teardown.
     */
    // UC-TABS-12
    @Test
    public void closingTheViewWithADisposedFolderLogsNothing() {
        pane = ui(() -> new ChatTabbedPane(shell, new ChatTabs(), testWindow()));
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
     * R-TABS-4 (org.sterl.llmpeon/docs/tabs/chat-tabs.md): "a swallowed exception is no fix". The test
     * above cannot tell the guard apart from a {@code catch (RuntimeException ignored)} around the
     * unbind — both leave the error log empty. This is the other half of that line: a LIVE item whose
     * teardown throws.
     *
     * <p>Measured route (SWT 3.135 source + this workbench, 2026-12-31): {@code CTabItem.dispose()} →
     * {@code Widget.release(true)} → {@code sendEvent(SWT.Dispose)} → {@code EventTable.sendEvent}
     * stashes the listener's exception and offers it to {@code Display.getRuntimeExceptionHandler()}.
     * SWT's own default re-throws ({@code DefaultExceptionHandler}), but the e4 workbench replaces it —
     * the running handler was a {@code PartRenderingEngine} lambda that LOGS "Unhandled event loop
     * exception" and returns. So no exception ever leaves {@code pane.dispose()} and a test on an
     * escaping exception is not buildable here; what the pane must still never do is decide about the
     * exception itself. Measured, both directions: a {@code catch} around the unbind stays GREEN — it
     * never fires on this route — while an absorbing handler or a teardown that stops touching live
     * items makes the log entry disappear and turns this test red. So the test guards the visibility
     * of the failure, not the absence of a catch.</p>
     */
    @Test
    public void aThrowingLiveItemIsNotSwallowed() {
        pane = ui(() -> new ChatTabbedPane(shell, new ChatTabs(), testWindow()));
        var added = ui(() -> {
            var tab = pane.addTab();
            tab.item.addDisposeListener(e -> {
                throw new IllegalStateException("teardown-probe");
            });
            return tab;
        });
        assertFalse("the probe needs a live tab item — the already-disposed one is the test above",
                ui(() -> added.item.isDisposed()));

        var log = PlatformLogWatch.start();
        try {
            // WHEN the pane tears both tabs down; the probe throws on the added one. Nothing escapes
            // ui(...) — measured: the workbench's handler absorbs the throw (javadoc above).
            ui(() -> {
                pane.dispose();
                return null;
            });
            ui(() -> {
                SwtUi.drainUiEvents();
                return null;
            });

            // THEN the pane still forgot both tabs — the pane is not the one deciding about the
            // exception …
            assertEquals("the pane must still forget both tabs", 0, pane.openTabs().size());
            // … and the failure stayed visible rather than being swallowed by us (R-TABS-4). The
            // family is found on the exception chain, so a logged-and-dropped failure still counts.
            assertEquals("a live tab's teardown exception must reach the error log — a teardown that "
                    + "avoids the throw or absorbs it silences it — " + log.report(), 1,
                    log.count(IStatus.ERROR, "teardown-probe"));
        } finally {
            log.close();
        }
    }

    /**
     * R-TABS-9 (org.sterl.llmpeon/docs/tabs/chat-tabs.md): no state shows a title without its lane number —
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
            pane = ui(() -> new ChatTabbedPane(shell, new ChatTabs(), testWindow()));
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
     * UC-TABS-13 (org.sterl.llmpeon/docs/tabs/chat-tabs.md): renaming stays clean — the dialog opens with
     * the stored label, a leading "#<n>" of THIS lane is dropped before storing, so the title never
     * stacks a number. Includes UC-TABS-9's reopen step: after a restart the title still reads
     * number plus label.
     */
    // UC-TABS-9, UC-TABS-13
    @Test
    public void renameNeverStacksTheNumber() throws Exception {
        pane = ui(() -> new ChatTabbedPane(shell, new ChatTabs(), testWindow()));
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
        pane = ui(() -> new ChatTabbedPane(shell, new ChatTabs(), testWindow()));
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

    /**
     * UC-SC-1 (org.sterl.llmpeon/docs/tabs/shared-connections.md R-SC-1): two tabs of one window on
     * one project. The window holds ONE connection — proven by the single generation ever created
     * and the single connect() ever called — every tab's agents reach the tool of that connection,
     * and both headers read the same window state. No server is started: the window's connection is
     * built with the recording doubles (no transport, see CodegraphTestDoubles).
     */
    // UC-SC-1
    @Test
    public void twoTabsOnOneProjectShareOneConnection() throws Exception {
        var demo = createFixtureProject("sc_demo");
        try {
            var context = new UserContext();
            var codegraph = new RecordingService(context::getCurrentProject, List.of(),
                    new FakeProbe(Optional.empty(), Path.of(demo.getLocation().toOSString())));
            var window = new ChatWindowServices(context, new WorkspaceMemoryTool(), codegraph);
            pane = ui(() -> new ChatTabbedPane(shell, new ChatTabs(), window));
            ui(() -> pane.addTab());
            var tabs = pane.openTabs();
            assertEquals("the fixture needs two tabs", 2, tabs.size());

            // WHEN both tabs bind the same project (the second bind is the one that used to be lost)
            ui(() -> {
                tabs.forEach(tab -> tab.panel.getService().setProject(demo));
                return null;
            });
            assertTrue("the window must reach the connected state — got " + codegraph.state().tooltip(),
                    waitUntil(() -> codegraph.state().kind() == Kind.CONNECTED));

            // THEN: one connection for the window …
            assertSame("the tab's service must show the window's connection", codegraph,
                    tabs.get(0).panel.getService().getCodegraphConnectionService());
            assertSame("both tabs must read the same connection instance",
                    tabs.get(0).panel.getService().getCodegraphConnectionService(),
                    tabs.get(1).panel.getService().getCodegraphConnectionService());
            assertEquals("two tabs must not build a second connection", 1, codegraph.createdFakes.size());
            assertEquals("two tabs must not connect twice", 1, codegraph.createdFakes.get(0).connectCalls);
            // … every tab's agents work on it …
            for (var tab : tabs) {
                assertTrue("lane " + tab.laneNumber + " must serve the window's codegraph tool",
                        tab.panel.getService().getSharedToolService().mcpToolNames()
                                .contains("codegraph_explore"));
            }
            // … and both headers show the window's one state (R-SC-1: a tab reports the window,
            // never its own). The update reaches a header from the apply job via asyncExec, so
            // waitUntil has to hand the event loop the turn — see waitUntil.
            var expectedTip = codegraph.state().tooltip();
            assertTrue("the fixture must reach the connected tooltip, got: " + expectedTip,
                    expectedTip.startsWith("Codegraph: "));
            assertTrue("both headers must show the window's one state — last read " + headerTips(tabs)
                            + ", connection reports " + expectedTip,
                    waitUntil(() -> headerTips(tabs).equals(List.of(expectedTip, expectedTip))));
        } finally {
            deleteFixtureProject(demo);
        }
    }

    /**
     * UC-SC-2 (org.sterl.llmpeon/docs/tabs/shared-connections.md R-SC-1): the window moves from one
     * project to another. The new directory holds the one live connection, the old one is closed
     * exactly once, and nothing else stays open — the tabs never get a connection of their own.
     */
    // UC-SC-2
    @Test
    public void rebindingTheProjectLeavesNoSecondConnection() throws Exception {
        var demo = createFixtureProject("sc_demo");
        var other = createFixtureProject("sc_other");
        try {
            var context = new UserContext();
            var codegraph = new RecordingService(context::getCurrentProject, List.of(),
                    new FakeProbe(Optional.empty(), Path.of(demo.getLocation().toOSString()),
                            Path.of(other.getLocation().toOSString())));
            var window = new ChatWindowServices(context, new WorkspaceMemoryTool(), codegraph);
            pane = ui(() -> new ChatTabbedPane(shell, new ChatTabs(), window));
            ui(() -> pane.addTab());
            var tabs = pane.openTabs();
            assertEquals("the fixture needs two tabs", 2, tabs.size());
            ui(() -> {
                tabs.get(0).panel.getService().setProject(demo);
                return null;
            });
            assertTrue("the window must start connected on demo — got " + codegraph.state().tooltip(),
                    waitUntil(() -> codegraph.state().kind() == Kind.CONNECTED));
            var firstGeneration = codegraph.createdFakes.get(0);

            // WHEN the window binds another project (from the other tab — same window, same context)
            ui(() -> {
                tabs.get(1).panel.getService().setProject(other);
                return null;
            });
            assertTrue("the window must rebind — got " + codegraph.state().tooltip(),
                    waitUntil(() -> "sc_other".equals(String.valueOf(
                            codegraph.state().project() == null ? null : codegraph.state().project().getName()))));

            // THEN: one connection, and it is the new directory's
            assertEquals("the rebind is the second and last generation", 2, codegraph.createdFakes.size());
            assertEquals("the old connection on demo must be closed exactly once", 1,
                    firstGeneration.disconnectCalls);
            assertEquals("the new connection is the only live one", 1,
                    codegraph.createdFakes.get(1).connectCalls);
            for (var tab : tabs) {
                assertSame("lane " + tab.laneNumber + " must stay on the window's connection", codegraph,
                        tab.panel.getService().getCodegraphConnectionService());
            }
        } finally {
            deleteFixtureProject(other);
            deleteFixtureProject(demo);
        }
    }

    // === helpers for the window-ownership tests ===

    /**
     * The pane fixture's window objects: real context and store, plus a codegraph connection that
     * can never connect (probe finds no index) — a title/teardown test must not spawn a server.
     */
    private static ChatWindowServices testWindow() {
        var context = new UserContext();
        return new ChatWindowServices(context, new WorkspaceMemoryTool(),
                new CodegraphConnectionService(context::getCurrentProject, List.of(),
                        new FakeProbe(Optional.empty())));
    }

    /** The same carrier with a given store — for the ADR-0087 identity proof. */
    private static ChatWindowServices windowWith(WorkspaceMemoryTool store) {
        var context = new UserContext();
        return new ChatWindowServices(context, store, new CodegraphConnectionService(
                context::getCurrentProject, List.of(), new FakeProbe(Optional.empty())));
    }

    /**
     * A real workspace project: {@code PeonAiService.setProject} rejects a handle that does not
     * exist (R-SEL-5), so the pane fixture cannot use the proxy project of the pure connection test.
     */
    private static IProject createFixtureProject(String name) throws CoreException {
        var project = ResourcesPlugin.getWorkspace().getRoot().getProject(name);
        if (project.exists()) project.delete(true, true, new NullProgressMonitor());
        project.create(new NullProgressMonitor());
        project.open(new NullProgressMonitor());
        return project;
    }

    private static void deleteFixtureProject(IProject project) throws CoreException {
        if (project.exists()) project.delete(true, true, new NullProgressMonitor());
    }

    /**
     * Waits for the window's connection to settle. The apply runs on the connection's own job —
     * {@code projectChanged()} only schedules — so a test must never call apply() next to it: two
     * applies at once is not a state production can reach.
     *
     * <p>The display is drained every round: a header update leaves the job thread as an asyncExec,
     * and this suite runs its bodies ON the UI thread, so such an update only happens when the test
     * hands the event loop the turn (same idiom as ChatModelComboWidgetTest).</p>
     */
    private boolean waitUntil(BooleanSupplier condition) {
        for (int i = 0; i < 200; i++) {
            if (condition.getAsBoolean()) return true;
            ui(() -> {
                while (display.readAndDispatch()) {
                    // drain the header updates the apply job posts
                }
                return null;
            });
            SwtUi.sleep(50);
        }
        return false;
    }

    /** The codegraph tooltip of every tab header, in tab order — one UI read, so no torn sample. */
    private List<String> headerTips(List<ChatTab> tabs) {
        return ui(() -> tabs.stream().map(tab -> codegraphIndicator(tab.composite).getToolTipText()).toList());
    }

    /** The tab header's codegraph indicator — it carries no text, so the only honest lookup is its
     *  tooltip prefix ({@code State.tooltip()}); found by walking the tab's own widget tree. The
     *  widget TYPE is deliberately not part of the lookup: R-TABS-13 (org.sterl.llmpeon/docs/tabs/
     *  chat-tabs.md) turned the label into a self-painting button, and a type predicate would fall
     *  over silently at the next surface change. */
    private static Control codegraphIndicator(Composite root) {
        var found = findCodegraphIndicator(root);
        if (found == null) throw new AssertionError("no codegraph indicator found under " + root);
        return found;
    }

    private static Control findCodegraphIndicator(Composite root) {
        for (var child : root.getChildren()) {
            var tip = child.getToolTipText();
            if (tip != null && tip.startsWith("Codegraph")) {
                return child;
            }
            if (child instanceof Composite composite) {
                var nested = findCodegraphIndicator(composite);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    private static Path stateRoot() {
        return Platform.getStateLocation(Platform.getBundle(PeonConstants.PLUGIN_ID))
                .append("state").toFile().toPath();
    }
}
