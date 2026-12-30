package org.sterl.llmpeon.parts;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

import java.nio.file.Path;
import java.util.List;

import org.junit.Test;
import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.context.UserContext;
import org.sterl.llmpeon.mcp.DefaultCodegraphProbe;
import org.sterl.llmpeon.parts.ai.ChatWindowServices;
import org.sterl.llmpeon.parts.ai.CodegraphConnectionService;
import org.sterl.llmpeon.parts.ai.PeonAiService;
import org.sterl.llmpeon.parts.tools.memory.WorkspaceMemoryTool;
import org.sterl.llmpeon.shared.WorkspaceGuideline;

/**
 * The window's single guideline store (R-AMD-3, ADR-0087): every tab's service gets the store the
 * window created, so what one tab forgets is gone in every other tab and no tab can write its
 * stale copy back. org.sterl.llmpeon/docs/agent-memory-dialog.md
 *
 * <p>Honesty about what is NOT proven here: opening the modal dialog (a blocking loop, ADR-0080
 * measure) — the proof ends at the store object and its two operations, read and forget (ADR-0086).
 * The dialog's content is pinned by {@code AgentMemoryDialogTest}, the command wiring by
 * {@code FragmentModelTest}, and the button's visibility in the running workbench stays Paul's
 * smoke test. Also not proven here: that the host creates the store exactly once — that is visible
 * in {@code AIChatView.createPartControl} and covered by
 * {@code ChatTabbedPaneTest#everyTabSharesTheOneWindowStore}.</p>
 */
public class AgentMemoryRoutingTest {

    // UC-AMD-3
    @Test
    public void theWindowStoreIsHandedToEveryTabService() {
        // GIVEN the window's one store
        var store = new WorkspaceMemoryTool();

        // WHEN two tab services are built with it, and one service without
        var first = newService(store);
        var second = newService(store);
        var single = newService(null);

        // THEN both tabs serve the given store, and a service without one keeps its own instance
        assertSame("the first tab must serve the window's store", store, first.getWorkspaceMemoryTool());
        assertSame("the second tab must serve the SAME instance, not a copy", store,
                second.getWorkspaceMemoryTool());
        assertNotSame("a service without a window carrier falls back to a private store (single-view default)",
                store, single.getWorkspaceMemoryTool());
    }

    // UC-AMD-3
    @Test
    public void forgettingInOneTabIsGoneInEveryTabAndCannotBeWrittenBack() {
        // GIVEN "alpha" and "bravo" stored BEFORE any service is built — the fixture has to be on
        // disk first, otherwise a service could load whatever an earlier run left behind
        var seed = new WorkspaceMemoryTool();
        seed.memoryReset();
        seed.memoryAdd("alpha");
        seed.memoryAdd("bravo");
        try {
            var store = new WorkspaceMemoryTool();
            var first = newService(store);
            var second = newService(store);

            // WHEN the dialog forgets slot 2 ("bravo") through the first tab
            first.getWorkspaceMemoryTool().forgetSlot(2);

            // THEN both tabs report one guideline — no tab still holds a private list
            assertEquals("the tab that forgot shows only alpha", List.of("alpha"),
                    texts(first.getWorkspaceMemoryTool().guidelines()));
            assertEquals("the other tab must show the same", List.of("alpha"),
                    texts(second.getWorkspaceMemoryTool().guidelines()));

            // WHEN the second tab stores a new guideline afterwards
            second.getWorkspaceMemoryTool().memoryAdd("charlie");

            // THEN the STORED value carries alpha + charlie: a fresh instance re-reads the preference,
            // so a stale copy writing its whole list back would show bravo again
            assertEquals("a stale copy writing back would resurrect bravo", List.of("alpha", "charlie"),
                    texts(new WorkspaceMemoryTool().guidelines()));
        } finally {
            new WorkspaceMemoryTool().memoryReset();
        }
    }

    private static List<String> texts(List<WorkspaceGuideline> guidelines) {
        return guidelines.stream().map(WorkspaceGuideline::text).toList();
    }

    /**
     * A tab service as the window builds it: the store reaches it inside the window's carrier
     * (ChatWindowServices) — the only way window objects get to a tab (R-SC-1 decided the shape,
     * ADR-0087 the store). The carrier's connection is built here, not shared, because this test is
     * about the store; it never connects (no project bound).
     *
     * @param sharedMemoryTool null = no window at all: the single-view shape, which builds its own
     *                         store and its own connection through the build seam
     */
    private static PeonAiService newService(WorkspaceMemoryTool sharedMemoryTool) {
        var ccm = new ConfiguredChatModel(LlmConfig.builder()
                .model("test").url("http://localhost:0")
                .configDir(Path.of(System.getProperty("java.io.tmpdir"), ".peon-test"))
                .build());
        if (sharedMemoryTool == null) {
            return new PeonAiService(() -> {}, null, null, null, ccm, null, null, null, null);
        }
        var context = new UserContext();
        var codegraph = new CodegraphConnectionService(context::getCurrentProject, List.of(),
                new DefaultCodegraphProbe());
        var window = new ChatWindowServices(context, sharedMemoryTool, codegraph);
        return new PeonAiService(() -> {}, null, null, null, ccm, null, context, null, window);
    }
}
