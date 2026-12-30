package org.sterl.llmpeon.parts.tab;

import java.util.List;

import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.RowLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.sterl.llmpeon.context.UserContext;
import org.sterl.llmpeon.mcp.DefaultCodegraphProbe;
import org.sterl.llmpeon.parts.ai.ChatWindowServices;
import org.sterl.llmpeon.parts.ai.CodegraphConnectionService;
import org.sterl.llmpeon.parts.tools.memory.WorkspaceMemoryTool;
import org.sterl.llmpeon.test.SwtUi;

/**
 * Panels of ONE window for the tab tests: the carrier plus the shell its tabs live in, built the way
 * {@code ChatTabbedPane} builds a tab. Both panel tests of this package need exactly this, and the
 * pinning reason belongs in one place:
 *
 * <p>The context pins its project on purpose. An unpinned selection binds that project into the
 * window's codegraph connection, and this repo IS an indexed codegraph directory, so the fixture
 * would open a real server for it (R-LANE-4 not built) and collide with the real-server case of
 * {@code CodegraphConnectionServiceTest}, which then lands in ERROR. Neither rule under test depends
 * on the project binding.</p>
 */
final class ChatPanelFixtures {

    /** The window's services and the shell holding its tabs. UI thread only. */
    record Window(ChatWindowServices services, Shell shell) {

        /** One tab's panel — same construction as a real tab, minus the tab item. */
        Tab openTab() {
            var parent = new Composite(shell(), SWT.NONE);
            parent.setLayout(new RowLayout());
            return new Tab(new ChatSessionPanel(parent, services().context(), null, services()), parent);
        }

        void close(ChatSessionPanel... panels) {
            for (var panel : panels) {
                panel.dispose();
            }
            if (!shell().isDisposed()) {
                shell().dispose();
            }
        }
    }

    /**
     * A tab's panel plus the composite it fills. {@code ChatSessionPanel} is not a Control, so a test
     * that swaps a widget built inside its constructor needs the composite the panel was given.
     */
    record Tab(ChatSessionPanel panel, Composite parent) {
    }

    static Window oneWindow() {
        SwtUi.assumeBrowserEngineAvailable(); // every tab's panel builds a ChatMarkdownWidget
        var context = new UserContext();
        context.setProjectPinned(true);
        var services = new ChatWindowServices(context, new WorkspaceMemoryTool(),
                new CodegraphConnectionService(context::getCurrentProject, List.of(),
                        new DefaultCodegraphProbe()));
        return new Window(services, new Shell(Display.getDefault()));
    }

    private ChatPanelFixtures() {
    }
}
