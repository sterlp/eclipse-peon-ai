package org.sterl.llmpeon.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.nio.file.Path;

import org.junit.Test;
import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.parts.ai.PeonAiService;
import org.sterl.llmpeon.parts.tab.ChatTabs;

/**
 * The chat-tabs registry (issue #190, Jon's point 4 / GR-4): the instance-based replacement of
 * the static {@code PeonAiService.current} handle. Pure Java — no SWT, no workbench; the
 * services are real instances built with the same fixture pattern as the rest of this module.
 */
public class ChatTabsTest {

    // UC-TABS-6
    @Test
    public void emptyRegistryHasNoActiveService() {
        var tabs = new ChatTabs();
        assertTrue("an empty registry has no active service", tabs.activeService().isEmpty());
        assertNull("the supplier yields null while no chat view is open", tabs.serviceSupplier().get());
        assertEquals(0, tabs.size());
    }

    // UC-TABS-6
    @Test
    public void withoutActivationTheLastRegisteredTabStandsIn() {
        var tabs = new ChatTabs();
        var first = newService();
        var second = newService();
        tabs.register(first);
        tabs.register(second);
        assertEquals(2, tabs.size());
        assertSame("before any activation the most recent tab is the target",
                second, tabs.activeService().orElseThrow());
    }

    // UC-TABS-6
    @Test
    public void setActivePinsTheActiveTab() {
        var tabs = new ChatTabs();
        var first = newService();
        var second = newService();
        tabs.register(first);
        tabs.register(second);
        tabs.setActive(first);
        assertSame(first, tabs.activeService().orElseThrow());
    }

    // UC-TABS-6
    @Test
    public void unregisteringTheActiveTabFallsBackToTheRemaining() {
        var tabs = new ChatTabs();
        var first = newService();
        var second = newService();
        tabs.register(first);
        tabs.register(second);
        tabs.setActive(first);
        tabs.unregister(first);
        assertEquals(1, tabs.size());
        assertSame("closing the active tab targets the remaining one",
                second, tabs.activeService().orElseThrow());
    }

    @Test
    public void unregisteringEverythingEmptiesTheRegistry() {
        var tabs = new ChatTabs();
        var only = newService();
        tabs.register(only);
        tabs.unregister(only);
        assertTrue(tabs.activeService().isEmpty());
        assertNull(tabs.serviceSupplier().get());
    }

    @Test
    public void nullAndDuplicateRegistrationsAreIgnored() {
        var tabs = new ChatTabs();
        var service = newService();
        tabs.register(null);
        tabs.register(service);
        tabs.register(service);
        assertEquals("duplicates are ignored", 1, tabs.size());
        tabs.setActive(null); // no throw, no effect
        assertSame(service, tabs.activeService().orElseThrow());
        tabs.setActive(newService()); // an unregistered service cannot become active
        assertSame("an unregistered service cannot become active",
                service, tabs.activeService().orElseThrow());
    }

    @Test
    public void disposeForgetsEverything() {
        var tabs = new ChatTabs();
        tabs.register(newService());
        tabs.register(newService());
        tabs.dispose();
        assertEquals(0, tabs.size());
        assertTrue(tabs.activeService().isEmpty());
    }

    private static PeonAiService newService() {
        var ccm = new ConfiguredChatModel(LlmConfig.builder()
                .model("test").url("http://localhost:0")
                .configDir(Path.of(System.getProperty("java.io.tmpdir"), ".peon-test"))
                .build());
        return new PeonAiService(() -> {}, null, null, null, ccm);
    }
}