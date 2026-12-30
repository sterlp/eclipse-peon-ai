package org.sterl.llmpeon.parts.tab;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.jdt.core.IType;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jface.text.Document;
import org.eclipse.jface.text.TextSelection;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.ui.PlatformUI;
import org.junit.Before;
import org.junit.Test;
import org.sterl.llmpeon.context.UserContext;
import org.sterl.llmpeon.parts.widget.StatusLineWidget;
import org.sterl.llmpeon.test.AbstractIntegrationTest;
import org.sterl.llmpeon.test.SwtUi;

/**
 * R-TABS-11 (org.sterl.llmpeon/docs/tabs/chat-tabs.md), the display half: the host fans ONE workspace
 * selection event out to every tab's panel, while the shared {@link UserContext} reports the change
 * for the first panel only. The repaint of a status line is that panel's own effect, so it must
 * never wait for the shared flag — before the fix a second tab kept showing no selected file.
 *
 * <p>Observed through a recording {@link StatusLineWidget} handed to each panel: the production
 * widget is built inside the panel's constructor, and the value pushed into it is exactly what the
 * user reads. Not proven here: the NUMBER of repaints — one repaint per event is the intended,
 * unconditional behaviour of R-TABS-11, so counting them would pin nothing the rule asks for.</p>
 */
public class ChatSessionPanelSelectionTest extends AbstractIntegrationTest {

    /**
     * Fixture before SUT (memory #12): UserContext.getSelectedFile() names the OPEN EDITOR's file
     * whenever nothing is selected, and earlier tests leave one behind — EclipseWorkspaceReadFileTool
     * opens every file it reads via asyncExec (EclipseWorkspaceReadFileTool.java:83); in the full suite
     * it was `pom.xml`. Both tests describe the state "no editor open", so the leftovers go first.
     */
    @Before
    public void closeRestoredEditors() {
        SwtUi.ui(() -> {
            var window = PlatformUI.getWorkbench().getActiveWorkbenchWindow();
            var page = window == null ? null : window.getActivePage();
            if (page != null) {
                page.closeAllEditors(false);
            }
            return null;
        });
    }

    // UC-TABS-11
    @Test
    public void everyPanelRepaintsItsStatusLineForTheSameFileSelection() throws Exception {
        eclipseWriteFile("selection-probe.txt", "probe");
        IFile file = project.getFile("selection-probe.txt");
        assertTrue("the fixture file must exist as a workspace resource", file.exists());

        // GIVEN two tabs of one window — one shared context, one panel each
        var tabs = SwtUi.ui(ChatSessionPanelSelectionTest::twoPanelsOn);
        try {
            // WHEN the host hands the same selection event to both panels, in order
            SwtUi.ui(() -> {
                tabs.first().panel().handleSelectionObject(file);
                return null;
            });
            SwtUi.ui(() -> {
                tabs.second().panel().handleSelectionObject(file);
                return null;
            });

            // THEN both pushed the file into their OWN status line
            assertEquals("the first tab shows the selected file", "selection-probe.txt",
                    tabs.first().statusLine().lastSelectedFile);
            assertEquals("a second tab on the same event must show it too — its repaint does not "
                    + "wait for the shared context's one-time change flag", "selection-probe.txt",
                    tabs.second().statusLine().lastSelectedFile);
            assertSame("both panels work on the window's one context", tabs.shared(),
                    tabs.second().panel().getService().getUserContext());
            assertEquals("the shared context names the file once", "selection-probe.txt",
                    tabs.shared().getSelectedFile());

            // WHEN the selection goes empty in both tabs (an empty navigator selection reaches a
            // panel as null), THEN neither shows a file that is no longer selected. THIS step is the
            // one that isolates the resource branch: for a file the project path repaints every panel
            // anyway (updateSelectedProject), for a cleared selection nothing else does.
            SwtUi.ui(() -> {
                tabs.first().panel().handleSelectionObject((Object) null);
                return null;
            });
            SwtUi.ui(() -> {
                tabs.second().panel().handleSelectionObject((Object) null);
                return null;
            });
            assertNull("the first tab clears its own status line",
                    tabs.first().statusLine().lastSelectedFile);
            assertNull("a stale file name left in the second tab is what R-TABS-11 forbids",
                    tabs.second().statusLine().lastSelectedFile);
        } finally {
            SwtUi.ui(() -> {
                tabs.close();
                return null;
            });
        }
    }

    // UC-TABS-11
    @Test
    public void everyPanelRepaintsItsStatusLineForTheSameTypeSelection() throws Exception {
        // GIVEN a type of the fixture project (R-SEL-4: a type event stays a type, not its file)
        IType type = JavaCore.create(project).findType("org.sterl.fixture.Alpha");
        assertNotNull("the fixture project needs the type org.sterl.fixture.Alpha", type);

        var tabs = SwtUi.ui(ChatSessionPanelSelectionTest::twoPanelsOn);
        try {
            // WHEN the same type selection reaches both panels
            SwtUi.ui(() -> {
                tabs.first().panel().handleSelectionObject(type);
                return null;
            });
            SwtUi.ui(() -> {
                tabs.second().panel().handleSelectionObject(type);
                return null;
            });

            // THEN both status lines carry the qualified type name
            assertEquals("the first tab shows the selected type", "org.sterl.fixture.Alpha",
                    tabs.first().statusLine().lastSelectedFile);
            assertEquals("the second tab must show the type as well", "org.sterl.fixture.Alpha",
                    tabs.second().statusLine().lastSelectedFile);
        } finally {
            SwtUi.ui(() -> {
                tabs.close();
                return null;
            });
        }
    }

    // UC-TABS-11
    @Test
    public void everyPanelRepaintsItsStatusLineForTheSameTextSelection() {
        // GIVEN one text selection over both panels. The instance is shared on purpose:
        // UserContext.setTextSelection returns false for `old == newText`, so for the second panel
        // the shared context reports NO change — exactly the flag R-TABS-11 forbids as a condition.
        var selection = new TextSelection(new Document("alpha\nbeta\n"), 0, 5);
        var tabs = SwtUi.ui(ChatSessionPanelSelectionTest::twoPanelsOn);
        try {
            assertNull("the second tab starts with nothing selected in its own status line",
                    tabs.second().statusLine().lastSelectedFile);

            // WHEN the host fans the same text event out to both panels, in order
            SwtUi.ui(() -> {
                tabs.first().panel().handleTextSelection(selection);
                return null;
            });
            SwtUi.ui(() -> {
                tabs.second().panel().handleTextSelection(selection);
                return null;
            });

            // THEN both name the selected lines. The text is UserContext.getSelectedFile()'s
            // composition "<name>:<lines>" with the name "Text lines " when no java type is selected,
            // colon included — measured, not copied from the plan. "no editor open" (see @Before) is
            // what keeps it that text instead of an editor's file name.
            assertEquals("the first tab shows the selected lines", "Text lines :1-1",
                    tabs.first().statusLine().lastSelectedFile);
            assertEquals("a second tab on the same text event must show them too — its repaint does "
                    + "not wait for the shared context's one-time change flag", "Text lines :1-1",
                    tabs.second().statusLine().lastSelectedFile);
            assertSame("the event went through the window's one shared context", selection,
                    tabs.shared().getTextSelection());
        } finally {
            SwtUi.ui(() -> {
                tabs.close();
                return null;
            });
        }
    }

    // --- helpers ---

    private static Tabs twoPanelsOn() {
        var window = ChatPanelFixtures.oneWindow();
        return new Tabs(recordingPanel(window.openTab()), recordingPanel(window.openTab()), window);
    }

    /**
     * One tab's panel plus the status line that records what the panel pushed into it. The panel
     * creates its own status line in its constructor, so the recording one replaces it there —
     * every later repaint of this panel goes through {@link RecordingStatusLine#update}.
     */
    private static Panel recordingPanel(ChatPanelFixtures.Tab tab) {
        var statusLine = new RecordingStatusLine(tab.parent());
        setField(tab.panel(), "statusLine", statusLine);
        return new Panel(tab.panel(), statusLine);
    }

    private record Panel(ChatSessionPanel panel, RecordingStatusLine statusLine) {
    }

    private record Tabs(Panel first, Panel second, ChatPanelFixtures.Window window) {
        UserContext shared() {
            return window.services().context();
        }

        void close() {
            window.close(first.panel(), second.panel());
        }
    }

    /** The production widget, remembering the last file name the panel handed to it. */
    private static class RecordingStatusLine extends StatusLineWidget {

        String lastSelectedFile;

        RecordingStatusLine(Composite parent) {
            super(parent, SWT.NONE, pinned -> {
            }, enabled -> {
            }, enabled -> {
            });
        }

        @Override
        public void update(int skillCount, int projectSkillCount, IProject project, String selected) {
            super.update(skillCount, projectSkillCount, project, selected);
            lastSelectedFile = selected;
        }
    }
}
