package org.sterl.llmpeon.test;

import static org.junit.Assert.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.junit.Before;
import org.junit.After;
import org.junit.Test;
import org.sterl.llmpeon.mcp.McpServerConfig;
import org.sterl.llmpeon.mcp.McpService;
import org.sterl.llmpeon.mcp.oauth.McpToken;
import org.sterl.llmpeon.parts.PeonConstants;
import org.sterl.llmpeon.parts.config.McpConnectionService;
import org.sterl.llmpeon.parts.config.McpPreferenceInitializer;
import org.sterl.llmpeon.parts.config.McpPreferenceView;
import org.sterl.llmpeon.tool.ToolService;

public class McpOAuthLoginTest {
    private String originalServers;
    private String originalEnabled;
    private final Registry registry = new Registry();
    private final List<String> questions = new ArrayList<>();
    private final List<Boolean> states = new ArrayList<>();
    private final Service service = new Service(registry, states::add);
    private Consumer<Boolean> answer;

    @Before public void setup() {
        var node = InstanceScope.INSTANCE.getNode(PeonConstants.PLUGIN_ID);
        originalServers = node.get(PeonConstants.PREF_MCP_SERVERS, null);
        originalEnabled = node.get(PeonConstants.PREF_MCP_ENABLED, null);
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("docs", null, "https://docs.example/mcp"),
                new McpServerConfig("arc1", null, "https://arc1.example/mcp")));
        McpPreferenceInitializer.setMcpEnabled(true);
        service.setLoginPrompter((name, response) -> { questions.add(name); answer = response; });
    }
    @After public void cleanup() {
        service.disconnect();
        var node = InstanceScope.INSTANCE.getNode(PeonConstants.PLUGIN_ID);
        if (originalServers == null) node.remove(PeonConstants.PREF_MCP_SERVERS);
        else node.put(PeonConstants.PREF_MCP_SERVERS, originalServers);
        if (originalEnabled == null) node.remove(PeonConstants.PREF_MCP_ENABLED);
        else node.put(PeonConstants.PREF_MCP_ENABLED, originalEnabled);
    }
    @Test public void otherServerConnectsAndLoginAsksOnce() {
        service.connectServers();
        service.connectServers();
        assertEquals(List.of("arc1"), questions);
        assertSame(service.created.get(0), registry.groups.get("mcp-docs"));
        assertTrue(service.loginRequired("arc1"));
    }
    @Test public void cancelledServerIsNotAskedAgain() {
        service.connectServers();
        answer.accept(false);
        service.refreshTokens();
        service.connectServers();
        assertEquals(List.of("arc1"), questions);
        assertEquals(2, service.created.size());
        assertNull(registry.groups.get("mcp-arc1"));
    }
    @Test public void otherServerChangeKeepsCancelledLoginPromptAndError() {
        service.connectServers();
        answer.accept(false);
        int created = service.created.size();

        McpPreferenceInitializer.saveServers(List.of(
                new McpServerConfig("docs", null, "https://docs2.example/mcp"),
                new McpServerConfig("arc1", null, "https://arc1.example/mcp")));
        service.applyConfig();
        service.connectServers();

        assertEquals(List.of("arc1"), questions);
        assertTrue(service.loginRequired("arc1"));
        assertEquals(created + 1, service.created.size());
        assertEquals(1, service.created.stream().filter(f -> f.config.name().equals("arc1")).count());
    }
    @Test public void savingPrefsAsksAgain() throws Exception {
        service.connectServers();
        var docs = registry.groups.get("mcp-docs");
        answer.accept(false);

        savePreferences();

        assertEquals(List.of("arc1", "arc1"), questions);
        assertEquals(3, service.created.size());
        assertSame(docs, registry.groups.get("mcp-docs"));
        assertEquals(0, docs.closed);
    }

    @Test public void changedConnectedOAuthServer_whenSaved_thenFollowUpConnectPromptsAgain() throws Exception {
        service.connectServers();
        answer.accept(true);
        var docs = registry.groups.get("mcp-docs");
        assertNotNull(registry.groups.get("mcp-arc1"));
        assertEquals(List.of("arc1"), questions);

        var changedArc = new McpServerConfig("arc1", null, "https://arc1-new.example/mcp");
        service.deferConnect = true;
        savePreferences(List.of(
                new McpServerConfig("docs", null, "https://docs.example/mcp"), changedArc));
        service.deferConnect = false;
        service.connectServers();

        assertEquals(List.of("arc1", "arc1"), questions);
        assertSame(docs, registry.groups.get("mcp-docs"));
        assertEquals(0, docs.closed);
        assertTrue(service.created.stream().anyMatch(f -> f.config.equals(changedArc)
                && !f.config.headers().containsKey("Authorization")));
    }

    @Test public void nonSaveServerKeyWriteDoesNotResetLoginPrompt() throws Exception {
        service.connectServers();
        answer.accept(false);
        int created = service.created.size();
        int asked = questions.size();

        McpPreferenceInitializer.saveServers(McpPreferenceInitializer.loadServers());
        service.applyConfig();
        service.connectServers();

        assertEquals(asked, questions.size());
        assertEquals(created, service.created.size());
        assertTrue(service.loginRequired("arc1"));
    }
    @Test public void loginConnectsOnlyThatServer() {
        service.connectServers();
        var docs = registry.groups.get("mcp-docs");
        answer.accept(true);
        assertEquals(List.of("arc1"), service.logins);
        assertEquals(3, service.created.size());
        assertSame(docs, registry.groups.get("mcp-docs"));
        assertEquals(0, docs.closed);
        assertEquals("Bearer private-token", registry.groups.get("mcp-arc1").config.headers().get("Authorization"));
    }
    @Test public void loggedInUnchangedServerStaysConnected() {
        service.connectServers();
        answer.accept(true);
        var arc = registry.groups.get("mcp-arc1");
        service.applyConfig();
        assertSame(arc, registry.groups.get("mcp-arc1"));
        assertEquals(3, service.created.size());
        assertEquals(0, arc.closed);
    }
    @Test public void restartLosesTokenAndAsksAgain() {
        service.connectServers();
        answer.accept(true);
        var prefs = InstanceScope.INSTANCE.getNode(PeonConstants.PLUGIN_ID);
        assertFalse(prefs.get(PeonConstants.PREF_MCP_SERVERS, "").contains("private-token"));
        service.disconnect();
        var restarted = new Service(new Registry(), enabled -> {});
        try {
            restarted.setLoginPrompter((name, response) -> questions.add(name));
            restarted.connectServers();
            assertEquals(List.of("arc1", "arc1"), questions);
            assertFalse(restarted.created.get(1).config.headers().containsKey("Authorization"));
        } finally { restarted.disconnect(); }
    }
    @Test public void refreshReconnectsOnlyThatServer() {
        service.connectServers();
        answer.accept(true);
        var docs = registry.groups.get("mcp-docs");
        var arc = registry.groups.get("mcp-arc1");
        service.changed = List.of("arc1");
        service.refreshTokens();
        assertSame(docs, registry.groups.get("mcp-docs"));
        assertEquals(0, docs.closed);
        assertEquals(1, arc.closed);
        assertNotSame(arc, registry.groups.get("mcp-arc1"));
        assertEquals(4, service.created.size());
    }
    @Test public void toggleStaysOnWhileWaitingOrConnected() {
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("arc1", null, "https://arc1.example/mcp")));
        service.deferred = true;
        service.connectServers();
        assertTrue(McpConnectionService.isEnabled());
        answer.accept(true);
        assertTrue(McpConnectionService.isEnabled());
        service.pending.run();
        assertTrue(McpConnectionService.isEnabled());
    }

    @Test public void givenOAuth401WhenToggledOnAndLoginDeclinedThenIntentStaysOn() {
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("arc1", null, "https://arc1.example/mcp")));
        McpPreferenceInitializer.setMcpEnabled(false);
        service.deferred = true;

        service.toggle(true);
        assertNotNull(answer);
        answer.accept(false);

        assertTrue(McpPreferenceInitializer.isMcpEnabled());
        assertEquals(List.of(false, false, false), states);
    }

    @Test public void changedServerDiscardsOpenLoginToken() {
        service.deferred = true;
        service.connectServers();
        answer.accept(true);
        var oldLogin = service.pending;
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("arc1", null, "https://new.example/mcp")));
        service.applyConfig();
        oldLogin.run();
        service.applyConfig();
        assertTrue(service.created.stream().filter(f -> f.config.url().equals("https://new.example/mcp"))
                .allMatch(f -> !f.config.headers().containsKey("Authorization")));
        assertNull(registry.groups.get("mcp-arc1"));
    }

    @Test public void disconnectDoesNotWaitForNetworkConnect() throws Exception {
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("docs", null, "https://docs.example/mcp")));
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        service.connectAction = () -> {
            entered.countDown();
            try { release.await(); } catch (InterruptedException e) { throw new AssertionError(e); }
        };
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var connecting = executor.submit(service::connectServers);
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            executor.submit(service::disconnect).get(5, java.util.concurrent.TimeUnit.SECONDS);
            release.countDown();
            connecting.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertNull(registry.groups.get("mcp-docs"));
            assertEquals(1, service.created.get(0).closed);
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    private void savePreferences() throws Exception {
        savePreferences(McpPreferenceInitializer.loadServers());
    }

    private void savePreferences(List<McpServerConfig> servers) throws Exception {
        var view = new McpPreferenceView();
        var field = McpPreferenceView.class.getDeclaredField("servers");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        var viewServers = (List<McpServerConfig>) field.get(view);
        viewServers.addAll(servers);
        assertTrue(view.performOk());
    }

    private static class Service extends McpConnectionService {
        final List<Fake> created = new ArrayList<>();
        final List<String> logins = new ArrayList<>();
        List<String> changed = List.of();
        boolean deferred;
        boolean deferConnect;
        Runnable pending;
        Runnable connectAction = () -> {};
        Service(Registry registry, Consumer<Boolean> states) { super(List.of(registry), states); }
        @Override public McpService createMcpService(List<McpServerConfig> configs) {
            var fake = new Fake(configs.get(0)); fake.connectAction = connectAction; created.add(fake); return fake;
        }
        @Override protected String diagnose(McpServerConfig config) {
            return "OAuth2 login required — login server https://login.example";
        }
        @Override protected void performLogin(String name) {
            logins.add(name);
            saveToken(name, new McpToken("private-token", "private-refresh", Instant.now().plusSeconds(3600), "client", "secret"));
        }
        @Override protected void scheduleLogin(Runnable task) { if (deferred) pending = task; else task.run(); }
        @Override public void connect() { if (!deferConnect) connectServers(); }
        @Override protected List<String> refreshDue() { var result = changed; changed = List.of(); return result; }
    }
    private static class Fake extends McpService {
        final McpServerConfig config;
        int closed;
        Runnable connectAction = () -> {};
        Fake(McpServerConfig config) { super(List.of(config)); this.config = config; }
        @Override public void connect() {
            connectAction.run();
            if (config.name().equals("arc1") && !config.headers().containsKey("Authorization"))
                throw new dev.langchain4j.exception.HttpException(401, "Unauthorized");
        }
        @Override public void disconnect() { closed++; }
    }
    private static class Registry extends ToolService {
        final Map<String, Fake> groups = new HashMap<>();
        Registry() { super(false); }
        @Override public void adoptMcpGroup(String group, McpService service) { groups.put(group, (Fake) service); }
        @Override public void disconnectMcp(String group) { groups.remove(group); }
    }
}
