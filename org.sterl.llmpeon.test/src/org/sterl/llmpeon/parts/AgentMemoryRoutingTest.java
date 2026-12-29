package org.sterl.llmpeon.parts;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import java.nio.file.Path;

import org.eclipse.core.runtime.IStatus;
import org.junit.Test;
import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.parts.ai.PeonAiService;
import org.sterl.llmpeon.parts.tab.ChatTabs;
import org.sterl.llmpeon.test.PlatformLogWatch;

/**
 * The Agent Memory route of the chat view host: the button reaches the guideline store through the
 * tab registry — the active tab's store — and nothing at all while no tab is registered. Plain
 * Java, no SWT: the route IS the claim, the dialog itself is never opened (a modal loop would
 * block the suite). org.sterl.llmpeon/docs/agent-memory-dialog.md
 */
public class AgentMemoryRoutingTest {

    /** Message family of the refused click (ADR-0085) — asserted as a literal, it is the contract. */
    private static final String NO_ACTIVE_TAB_FAMILY = "Agent Memory: no active chat tab";

    // UC-AMD-3
    @Test
    public void agentMemoryFollowsTheActiveTab() {
        // GIVEN two chat tabs, the second one active
        var tabs = new ChatTabs();
        var first = newService();
        var second = newService();
        tabs.register(first);
        tabs.register(second);
        tabs.setActive(second);

        // WHEN the button resolves the guideline store
        var resolved = AIChatView.memoryToolOfActiveTab(tabs);

        // THEN the active tab's store answers, and the other tab's store is not what we got
        assertSame("the click must follow the active tab",
                second.getWorkspaceMemoryTool(), resolved);
        assertNotSame("a tab picked by registration order instead of the active one must fail",
                first.getWorkspaceMemoryTool(), resolved);

        // AND WHEN the user switches to the other tab, the very next click follows — no rebuilt view
        tabs.setActive(first);
        assertSame("the route must follow a tab switch",
                first.getWorkspaceMemoryTool(), AIChatView.memoryToolOfActiveTab(tabs));
    }

    // UC-AMD-3
    @Test
    public void agentMemoryWithoutAnyTabOpensNothing() {
        // GIVEN a registry without any tab
        var tabs = new ChatTabs();
        var watch = PlatformLogWatch.start();
        try {
            // WHEN
            var resolved = AIChatView.memoryToolOfActiveTab(tabs);

            // THEN the click is refused and one warning of our family is logged
            assertNull("an empty registry must refuse the click", resolved);
            assertEquals(watch.report(), 1, watch.count(IStatus.WARNING, NO_ACTIVE_TAB_FAMILY));
        } finally {
            watch.close();
        }
    }

    // UC-AMD-3
    @Test
    public void agentMemoryBeforeTheViewIsBuiltOpensNothing() {
        // GIVEN no registry at all — the click before @PostConstruct ran
        var watch = PlatformLogWatch.start();
        try {
            // WHEN
            var resolved = AIChatView.memoryToolOfActiveTab(null);

            // THEN refused, no NPE, exactly one warning of our family
            assertNull("a view that is not built yet must refuse the click", resolved);
            assertEquals(watch.report(), 1, watch.count(IStatus.WARNING, NO_ACTIVE_TAB_FAMILY));
        } finally {
            watch.close();
        }
    }

    private static PeonAiService newService() {
        var ccm = new ConfiguredChatModel(LlmConfig.builder()
                .model("test").url("http://localhost:0")
                .configDir(Path.of(System.getProperty("java.io.tmpdir"), ".peon-test"))
                .build());
        return new PeonAiService(() -> {}, null, null, null, ccm);
    }
}
