package org.sterl.llmpeon.test;

import static org.junit.Assert.*;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.junit.Before;
import org.junit.After;
import org.junit.Test;
import org.sterl.llmpeon.mcp.McpServerConfig;
import org.sterl.llmpeon.mcp.McpService;
import org.sterl.llmpeon.mcp.oauth.McpOAuthLogins;
import org.sterl.llmpeon.mcp.oauth.McpToken;
import org.sterl.llmpeon.mcp.oauth.McpTokenStore;
import org.sterl.llmpeon.parts.PeonConstants;
import org.sterl.llmpeon.parts.config.McpConnectionService;
import org.sterl.llmpeon.parts.config.McpLoginJob;
import org.sterl.llmpeon.parts.config.McpPreferenceInitializer;
import org.sterl.llmpeon.parts.config.McpPreferenceView;
import org.sterl.llmpeon.tool.ToolService;

public class McpOAuthLoginTest {
    private String originalServers;
    private String originalEnabled;
    private final Registry registry = new Registry();
    private final List<String> questions = new CopyOnWriteArrayList<>();
    private final List<Boolean> states = new CopyOnWriteArrayList<>();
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
        service.pending.run();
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
        service.pending.run();
        assertEquals(List.of("arc1"), service.logins);
        assertEquals(3, service.created.size());
        assertSame(docs, registry.groups.get("mcp-docs"));
        assertEquals(0, docs.closed);
        assertEquals("Bearer private-token", registry.groups.get("mcp-arc1").config.headers().get("Authorization"));
    }
    @Test public void givenLoginScheduling_thenLockIsHeldAndTaskIsDeferred() {
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("arc1", null, "https://arc1.example/mcp")));
        service.connectServers();
        answer.accept(true);

        assertTrue(service.loginScheduleLockHeld);
        assertEquals(List.of(), service.logins);
        assertNotNull(service.pending);

        service.pending.run();
        assertEquals(List.of("arc1"), service.logins);
    }

    @Test public void givenLoginSucceeds_whenRunLoginCompletes_thenLoginOwnershipReleasedRefreshAllowedAndNotifyKept() throws Exception {
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("arc1", null, "https://arc1.example/mcp")));
        service.connectServers();
        answer.accept(true);
        service.pending.run();

        assertNull(openLoginContext(service));
        var connected = registry.groups.get("mcp-arc1");
        assertNotNull(connected);

        service.changed = List.of("arc1");
        service.refreshTokens();

        assertEquals(3, service.created.size());
        assertEquals(1, connected.closed);
        assertNotSame(connected, registry.groups.get("mcp-arc1"));
        assertEquals(Boolean.TRUE, states.get(states.size() - 1));
    }

    @Test public void givenLoginFails_whenRunLoginCompletes_thenLoginOwnershipReleasedAndRetryAccepted() throws Exception {
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("arc1", null, "https://arc1.example/mcp")));
        service.connectServers();
        answer.accept(true);
        var failedLogin = service.pending;
        service.loginAction = () -> { throw new RuntimeException("boom"); };

        failedLogin.run();

        assertNull(openLoginContext(service));
        service.loginAction = () -> {};
        service.login("arc1");
        assertNotNull(service.pending);
        assertNotSame(failedLogin, service.pending);
        service.pending.run();
        assertNotNull(registry.groups.get("mcp-arc1"));
    }

    @Test public void givenLoginFails_whenLoginTaskRuns_thenOnePlatformErrorLogAndOneProblem() throws Exception {
        McpPreferenceInitializer.saveServers(List.of(McpConnectionServiceTest.oauthSecretServer("arc1")));
        service.saveTokenBeforeFailure = true;
        var problems = new CopyOnWriteArrayList<String>();
        McpConnectionServiceTest.installProblemHandler(service, problems::add);
        var logs = new CopyOnWriteArrayList<org.eclipse.core.runtime.IStatus>();
        var listener = (org.eclipse.core.runtime.ILogListener) (status, plugin) -> logs.add(status);
        org.eclipse.core.runtime.Platform.addLogListener(listener);
        try {
            service.connectServers();
            problems.clear();
            answer.accept(true);
            var failedLogin = service.pending;
            service.loginAction = () -> { throw loginFailure(); };

            failedLogin.run();

            assertEquals(1, problems.size());
            assertEquals(1, logs.size());
            assertEquals(org.eclipse.core.runtime.IStatus.ERROR, logs.get(0).getSeverity());
            assertTrue(problems.get(0).contains("'arc1'"));
            assertTrue(logs.get(0).getMessage().contains("'arc1'"));
            McpConnectionServiceTest.assertStatusRedacted(logs.get(0), loginSecrets());
            assertTrue(McpConnectionServiceTest.hasThrowable(logs.get(0)));
            assertNull(openLoginContext(service));
            var error = stateField(service, "arc1", "error");
            McpConnectionServiceTest.assertRedacted(
                    (String) McpConnectionServiceTest.recordComponent(error, "message"), loginSecrets());
            McpConnectionServiceTest.assertThrowableRedacted(
                    (Throwable) McpConnectionServiceTest.recordComponent(error, "failure"), loginSecrets());
        } finally {
            org.eclipse.core.runtime.Platform.removeLogListener(listener);
            service.loginAction = () -> {};
        }
    }

    @Test public void givenLoginFails_whenLoginJobRuns_thenOkStatus() throws Exception {
        McpPreferenceInitializer.saveServers(List.of(McpConnectionServiceTest.oauthSecretServer("arc1")));
        service.realLoginJob = true;
        service.saveTokenBeforeFailure = true;
        var problems = new CopyOnWriteArrayList<String>();
        McpConnectionServiceTest.installProblemHandler(service, problems::add);
        var logs = new CopyOnWriteArrayList<org.eclipse.core.runtime.IStatus>();
        var listener = (org.eclipse.core.runtime.ILogListener) (status, plugin) -> logs.add(status);
        org.eclipse.core.runtime.Platform.addLogListener(listener);
        try {
            service.connectServers();
            problems.clear();
            service.loginAction = () -> { throw loginFailure(); };

            var job = McpConnectionServiceTest.runJob(() -> answer.accept(true), "MCP browser login");
            var status = job.getResult();

            assertTrue(status != null && status.isOK());
            assertEquals(1, problems.size());
            assertEquals(1, logs.size());
            assertEquals(org.eclipse.core.runtime.IStatus.ERROR, logs.get(0).getSeverity());
            assertTrue(problems.get(0).contains("'arc1'"));
            assertTrue(logs.get(0).getMessage().contains("'arc1'"));
            McpConnectionServiceTest.assertStatusRedacted(logs.get(0), loginSecrets());
            assertTrue(McpConnectionServiceTest.hasThrowable(logs.get(0)));
            assertNull(openLoginContext(service));
        } finally {
            org.eclipse.core.runtime.Platform.removeLogListener(listener);
            service.loginAction = () -> {};
        }
    }

    @Test public void givenPostLoginReconnectFails_whenLoginJobRuns_thenOnePlatformErrorLog() throws Exception {
        McpPreferenceInitializer.saveServers(List.of(McpConnectionServiceTest.oauthSecretServer("arc1")));
        service.realLoginJob = true;
        var problems = new CopyOnWriteArrayList<String>();
        McpConnectionServiceTest.installProblemHandler(service, problems::add);
        var logs = new CopyOnWriteArrayList<org.eclipse.core.runtime.IStatus>();
        var listener = (org.eclipse.core.runtime.ILogListener) (status, plugin) -> logs.add(status);
        org.eclipse.core.runtime.Platform.addLogListener(listener);
        try {
            service.connectServers();
            problems.clear();
            service.connectAction = () -> { throw loginFailure(); };

            var job = McpConnectionServiceTest.runJob(() -> answer.accept(true), "MCP browser login");
            var status = job.getResult();

            assertFalse(status.isOK());
            McpConnectionServiceTest.assertStatusRedacted(status, loginSecrets());
            assertTrue(McpConnectionServiceTest.hasThrowable(status));
            assertEquals(1, problems.size());
            assertTrue(problems.get(0).contains("'arc1'"));
            McpConnectionServiceTest.assertRedacted(problems.get(0), loginSecrets());
            McpConnectionServiceTest.awaitLogSize(logs, 1);
            assertEquals(1, logs.size());
            assertEquals(org.eclipse.core.runtime.IStatus.ERROR, logs.get(0).getSeverity());
            assertTrue(logs.get(0).getMessage().contains("'arc1'"));
            McpConnectionServiceTest.assertStatusRedacted(logs.get(0), loginSecrets());
            assertTrue(McpConnectionServiceTest.hasThrowable(logs.get(0)));
            assertNull(openLoginContext(service));
        } finally {
            org.eclipse.core.runtime.Platform.removeLogListener(listener);
            service.connectAction = () -> {};
            service.realLoginJob = false;
        }
    }

    @Test public void givenUnexpectedPostLoginConnectFailure_whenLoginTaskRuns_thenSanitizedProblemWithoutDoubleLog() throws Exception {
        McpPreferenceInitializer.saveServers(List.of(McpConnectionServiceTest.oauthSecretServer("arc1")));
        var failConnect = new java.util.concurrent.atomic.AtomicBoolean();
        var localService = new Service(registry, states::add) {
            @Override protected void beforeConnectServer(String name) {
                if (failConnect.get() && name.equals("arc1")) throw connectFailure();
            }
        };
        localService.setLoginPrompter((name, response) -> { questions.add(name); answer = response; });
        var problems = new CopyOnWriteArrayList<String>();
        McpConnectionServiceTest.installProblemHandler(localService, problems::add);
        var logs = new CopyOnWriteArrayList<org.eclipse.core.runtime.IStatus>();
        var listener = (org.eclipse.core.runtime.ILogListener) (status, plugin) -> logs.add(status);
        org.eclipse.core.runtime.Platform.addLogListener(listener);
        try {
            localService.connectServers();
            assertNotNull(answer);
            answer.accept(true);
            var context = openLoginContext(localService);
            assertNotNull(context);
            problems.clear();
            logs.clear();
            failConnect.set(true);
            var runLogin = McpConnectionService.class.getDeclaredMethod("runLogin", context.getClass());
            runLogin.setAccessible(true);

            Object result = runLogin.invoke(localService, context);

            assertTrue("runLogin must return IStatus", result instanceof org.eclipse.core.runtime.IStatus);
            var status = (org.eclipse.core.runtime.IStatus) result;
            assertFalse(status.isOK());
            McpConnectionServiceTest.assertStatusRedacted(status, loginSecrets());
            assertTrue(McpConnectionServiceTest.hasThrowable(status));
            assertEquals(1, problems.size());
            assertTrue(problems.get(0).contains("'arc1'"));
            McpConnectionServiceTest.assertRedacted(problems.get(0), loginSecrets());
            assertEquals(0, logs.size());
            assertNull(openLoginContext(localService));
        } finally {
            org.eclipse.core.runtime.Platform.removeLogListener(listener);
            localService.disconnect();
        }
    }

    @Test public void givenPostLoginOutcomeSupersededBeforeConsumption_thenNoProblemOrErrorStatus() throws Exception {
        McpPreferenceInitializer.saveServers(List.of(McpConnectionServiceTest.oauthSecretServer("arc1")));
        var disconnectEntered = new java.util.concurrent.CountDownLatch(1);
        var disconnectRelease = new java.util.concurrent.CountDownLatch(1);
        var armDisconnect = new java.util.concurrent.atomic.AtomicBoolean();
        var localService = new Service(registry, states::add) {
            @Override public McpService createMcpService(List<McpServerConfig> configs) {
                var fake = (Fake) super.createMcpService(configs);
                fake.disconnectObserver = () -> {
                    if (armDisconnect.get()) {
                        disconnectEntered.countDown();
                        awaitLatch(disconnectRelease);
                    }
                };
                return fake;
            }
        };
        localService.deferConnect = true;
        localService.setLoginPrompter((name, response) -> { questions.add(name); answer = response; });
        var problems = new CopyOnWriteArrayList<String>();
        McpConnectionServiceTest.installProblemHandler(localService, problems::add);
        var logs = new CopyOnWriteArrayList<org.eclipse.core.runtime.IStatus>();
        var listener = (org.eclipse.core.runtime.ILogListener) (status, plugin) -> logs.add(status);
        org.eclipse.core.runtime.Platform.addLogListener(listener);
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            localService.connectServers();
            assertNotNull(answer);
            answer.accept(true);
            var staleContext = openLoginContext(localService);
            assertNotNull(staleContext);
            problems.clear();
            logs.clear();
            localService.connectAction = () -> { throw connectFailure(); };
            armDisconnect.set(true);
            var runLogin = McpConnectionService.class.getDeclaredMethod("runLogin", staleContext.getClass());
            runLogin.setAccessible(true);
            var stale = executor.submit(() -> runLogin.invoke(localService, staleContext));
            assertTrue("post-login failure did not reach disconnect", disconnectEntered.await(5, java.util.concurrent.TimeUnit.SECONDS));

            localService.mcpPreferencesSaved();
            localService.login("arc1");
            var freshContext = openLoginContext(localService);
            assertNotNull(freshContext);
            assertNotSame(staleContext, freshContext);
            disconnectRelease.countDown();
            Object result = stale.get(5, java.util.concurrent.TimeUnit.SECONDS);

            assertTrue("runLogin must return IStatus", result instanceof org.eclipse.core.runtime.IStatus);
            assertTrue(((org.eclipse.core.runtime.IStatus) result).isOK());
            assertEquals(0, problems.size());
            assertEquals(0, logs.size());
            assertSame(freshContext, openLoginContext(localService));
        } finally {
            armDisconnect.set(false);
            disconnectRelease.countDown();
            executor.shutdownNow();
            org.eclipse.core.runtime.Platform.removeLogListener(listener);
            localService.disconnect();
        }
    }

    @Test public void givenStaleRunLogin_whenNewLoginContextInstalled_thenFinallyDoesNotClearNewOwner() throws Exception {
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("arc1", null, "https://arc1.example/mcp")));
        service.deferConnect = true;
        service.connectServers();
        answer.accept(true);
        var staleLogin = service.pending;
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        service.loginAction = () -> {
            entered.countDown();
            awaitLatch(release);
        };
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var stale = executor.submit(staleLogin);
            assertTrue("stale login did not start", entered.await(5, java.util.concurrent.TimeUnit.SECONDS));

            service.mcpPreferencesSaved();
            service.connectServers();
            answer.accept(true);
            var freshContext = openLoginContext(service);
            assertNotNull(freshContext);

            release.countDown();
            stale.get(5, java.util.concurrent.TimeUnit.SECONDS);

            assertSame(freshContext, openLoginContext(service));
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test public void givenSameGenerationRefreshAttempt_whenLoginStarts_thenRefreshDoesNotOverwriteTokenOrDetachLogin() throws Exception {
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("docs", null, "https://docs.example/mcp")));
        var factory = new FactoryService(registry, states::add);
        factory.realRefreshDue = true;
        var refreshEntered = new java.util.concurrent.CountDownLatch(1);
        var releaseRefresh = new java.util.concurrent.CountDownLatch(1);
        factory.refreshRelease = releaseRefresh;
        factory.refreshEntered = refreshEntered;
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            factory.connectServers();
            var refreshing = executor.submit(factory::refreshTokens);
            assertTrue("refresh did not start", refreshEntered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(1, factory.tokenStores.size());
            var refreshStore = factory.tokenStores.get(0);
            assertEquals("RefreshTokenStore", refreshStore.getClass().getSimpleName());

            factory.login("docs");
            assertEquals(2, factory.tokenStores.size());
            var loginStore = factory.tokenStores.get(1);
            loginStore.save("docs", token("fresh"), "saved");
            refreshStore.save("docs", token("stale"), "saved");
            var loginContext = openLoginContext(factory);
            assertNotNull(loginContext);
            assertEquals("fresh", refreshStore.find("docs").orElseThrow().accessToken());

            releaseRefresh.countDown();
            refreshing.get(5, java.util.concurrent.TimeUnit.SECONDS);

            assertEquals("fresh", refreshStore.find("docs").orElseThrow().accessToken());
            assertSame(loginContext, openLoginContext(factory));
            assertSame(factory.created.get(0), registry.groups.get("mcp-docs"));
        } finally {
            releaseRefresh.countDown();
            executor.shutdownNow();
            factory.disconnect();
        }
    }

    @Test public void givenConnectInFlight_whenRefreshStartsSameGeneration_thenRefreshDoesNotDetachOrWrite() throws Exception {
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("docs", null, "https://docs.example/mcp")));
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var connectCalls = new java.util.concurrent.atomic.AtomicInteger();
        service.connectAction = () -> {
            if (connectCalls.getAndIncrement() == 0) {
                entered.countDown();
                awaitLatch(release);
            }
        };
        service.changed = List.of("docs");
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var connecting = executor.submit(service::connectServers);
            assertTrue("connect did not start", entered.await(5, java.util.concurrent.TimeUnit.SECONDS));

            service.refreshTokens();

            assertEquals("refresh must skip a connect attempt", 1, service.created.size());
            release.countDown();
            connecting.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertSame(service.created.get(0), registry.groups.get("mcp-docs"));
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test public void loggedInUnchangedServerStaysConnected() {
        service.connectServers();
        answer.accept(true);
        service.pending.run();
        var arc = registry.groups.get("mcp-arc1");
        service.applyConfig();
        assertSame(arc, registry.groups.get("mcp-arc1"));
        assertEquals(3, service.created.size());
        assertEquals(0, arc.closed);
    }
    @Test public void restartLosesTokenAndAsksAgain() {
        service.connectServers();
        answer.accept(true);
        service.pending.run();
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
        service.pending.run();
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
        service.toggle(true);
        assertNotNull(answer);
        answer.accept(false);

        assertTrue(McpPreferenceInitializer.isMcpEnabled());
        assertEquals(List.of(false, false, false), states);
    }

    @Test public void changedServerDiscardsOpenLoginToken() {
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
            awaitLatch(release);
        };
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var connecting = executor.submit(service::connectServers);
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            executor.submit(service::disconnect).get(5, java.util.concurrent.TimeUnit.SECONDS);
            release.countDown();
            var status = connecting.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertTrue(status.isOK());
            assertEquals("connect skipped", status.getMessage());
            assertEquals(List.of(false), states);
            assertNull(registry.groups.get("mcp-docs"));
            assertEquals(1, service.created.get(0).closed);
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test public void givenConnectFailsAfterToggleOff_thenLateFailureNotReported() throws Exception {
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("docs", null, "https://docs.example/mcp")));
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        service.connectAction = () -> {
            entered.countDown();
            awaitLatch(release);
            throw new RuntimeException("late boom");
        };
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var connecting = executor.submit(service::connectServers);
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            executor.submit(service::disconnect).get(5, java.util.concurrent.TimeUnit.SECONDS);
            release.countDown();
            var status = connecting.get(5, java.util.concurrent.TimeUnit.SECONDS);

            assertTrue(status.isOK());
            assertEquals("connect skipped", status.getMessage());
            assertEquals(List.of(false), states);
            assertEquals(1, service.created.get(0).closed);
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test public void givenPromptCallbackAfterConfigChange_thenStaleCallbackDoesNotLogin() {
        service.connectServers();
        var staleAnswer = answer;
        service.deferConnect = true;
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("arc1", null, "https://new.example/mcp")));
        service.applyConfig();
        int created = service.created.size();

        staleAnswer.accept(true);

        assertEquals(List.of(), service.logins);
        assertEquals(created, service.created.size());
    }

    @Test public void givenDuplicatePromptCallback_thenSecondCallbackDoesNotReplaceLogin() {
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("arc1", null, "https://arc1.example/mcp")));
        service.connectServers();
        var callback = answer;
        callback.accept(true);
        var pending = service.pending;
        assertNotNull(pending);

        callback.accept(true);

        assertSame(pending, service.pending);
    }

    @Test public void givenLoginInFlight_whenToggleOff_thenLateLoginDiscardedBeforePerformLogin() {
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("arc1", null, "https://arc1.example/mcp")));
        service.connectServers();
        answer.accept(true);
        var pending = service.pending;
        service.toggle(false);
        int created = service.created.size();
        states.clear();

        pending.run();

        assertEquals(List.of(), service.logins);
        assertEquals(created, service.created.size());
        assertEquals(List.of(), states);
    }

    @Test public void givenLoginInFlight_whenConfigChanges_thenLateLoginDiscardedAfterPerformLogin() throws Exception {
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("arc1", null, "https://arc1.example/mcp")));
        service.connectServers();
        answer.accept(true);
        var pending = service.pending;
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        service.loginAction = () -> {
            entered.countDown();
            awaitLatch(release);
        };
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var login = executor.submit(pending);
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("arc1", null, "https://new.example/mcp")));
            service.deferConnect = true;
            service.applyConfig();
            states.clear();
            release.countDown();
            login.get(5, java.util.concurrent.TimeUnit.SECONDS);

            assertEquals(1, service.created.size());
            assertEquals(List.of(), states);
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test public void givenStaleLoginFinishesAfterNewerLogin_thenNewerTokenSurvives() throws Exception {
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("arc1", null, "https://arc1.example/mcp")));
        service.deferConnect = true;
        service.connectServers();
        answer.accept(true);
        var staleLogin = service.pending;
        service.tokenValue = "stale-token";
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        service.loginAction = () -> {
            entered.countDown();
            awaitLatch(release);
        };
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var stale = executor.submit(staleLogin);
            assertTrue("stale login did not start", entered.await(5, java.util.concurrent.TimeUnit.SECONDS));

            service.mcpPreferencesSaved();
            service.connectServers();
            answer.accept(true);
            var freshLogin = service.pending;
            assertNotNull(freshLogin);
            service.tokenValue = "fresh-token";
            service.loginAction = () -> {};
            freshLogin.run();

            release.countDown();
            stale.get(5, java.util.concurrent.TimeUnit.SECONDS);

            service.changed = List.of("arc1");
            service.refreshTokens();
            var latest = service.created.get(service.created.size() - 1);
            assertEquals("Bearer fresh-token", latest.config.headers().get("Authorization"));
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test public void givenRefreshInFlight_whenDisconnect_thenLateRefreshDiscarded() throws Exception {
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("docs", null, "https://docs.example/mcp")));
        service.connectServers();
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        service.connectAction = () -> {
            entered.countDown();
            awaitLatch(release);
        };
        service.changed = List.of("docs");
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var refreshing = executor.submit(service::refreshTokens);
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            states.clear();
            service.disconnect();
            release.countDown();
            refreshing.get(5, java.util.concurrent.TimeUnit.SECONDS);

            assertEquals(List.of(false), states);
            assertEquals(2, service.created.size());
            assertEquals(1, service.created.get(1).closed);
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test public void givenLoginTokenStore_whenStaleOrForeign_thenSaveDeleteSuppressed() {
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("arc1", null, "https://arc1.example/mcp")));
        var factory = new FactoryService(registry, states::add);
        factory.deferConnect = true;
        factory.setLoginPrompter((name, response) -> {
            questions.add(name);
            answer = response;
        });
        factory.connectServers();
        answer.accept(true);

        assertEquals(1, factory.tokenStores.size());
        var stale = factory.tokenStores.get(0);
        assertEquals("LoginTokenStore", stale.getClass().getSimpleName());
        stale.save("arc1", token("first"), "saved");
        assertEquals("first", stale.find("arc1").orElseThrow().accessToken());

        factory.mcpPreferencesSaved();
        stale.save("arc1", token("stale"), "saved");
        assertEquals("first", stale.find("arc1").orElseThrow().accessToken());
        stale.delete("arc1");
        assertEquals("first", stale.find("arc1").orElseThrow().accessToken());

        McpPreferenceInitializer.saveServers(List.of(
                new McpServerConfig("arc1", null, "https://arc1-new.example/mcp")));
        factory.applyConfig();
        factory.connectServers();
        answer.accept(true);
        assertEquals(2, factory.tokenStores.size());
        var fresh = factory.tokenStores.get(1);
        fresh.save("arc1", token("fresh"), "saved");
        stale.delete("arc1");
        assertEquals("fresh", fresh.find("arc1").orElseThrow().accessToken());
        fresh.delete("arc1");
        assertTrue(fresh.find("arc1").isEmpty());
    }

    @Test public void givenStaleLoginDiscardedWithoutNewerLogin_thenTokenSurvives() {
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("arc1", null, "https://arc1.example/mcp")));
        var factory = new FactoryService(registry, states::add);
        factory.deferConnect = true;
        factory.setLoginPrompter((name, response) -> answer = response);
        factory.connectServers();
        answer.accept(true);
        var stale = factory.tokenStores.get(0);
        stale.save("arc1", token("first"), "saved");

        factory.mcpPreferencesSaved();
        factory.pending.run();

        assertEquals("first", stale.find("arc1").orElseThrow().accessToken());
    }

    @Test public void givenRefreshTokenStore_whenStaleOrSupersededAttempt_thenSaveDeleteSuppressed() throws Exception {
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("docs", null, "https://docs.example/mcp")));
        var factory = new FactoryService(registry, states::add);
        factory.realRefreshDue = true;
        factory.connectServers();
        factory.deferConnect = true;
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        var firstEntered = new java.util.concurrent.CountDownLatch(1);
        var firstRelease = new java.util.concurrent.CountDownLatch(1);
        var secondEntered = new java.util.concurrent.CountDownLatch(1);
        var secondRelease = new java.util.concurrent.CountDownLatch(1);
        try {
            factory.refreshRelease = firstRelease;
            factory.refreshEntered = firstEntered;
            var firstRefresh = executor.submit(factory::refreshTokens);
            assertTrue("first refresh did not start", firstEntered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(1, factory.tokenStores.size());
            var stale = factory.tokenStores.get(0);
            assertEquals("RefreshTokenStore", stale.getClass().getSimpleName());
            stale.save("docs", token("current"), "saved");
            assertEquals("current", stale.find("docs").orElseThrow().accessToken());

            factory.mcpPreferencesSaved();
            stale.save("docs", token("stale"), "saved");
            stale.delete("docs");
            assertEquals("current", stale.find("docs").orElseThrow().accessToken());
            firstRelease.countDown();
            firstRefresh.get(5, java.util.concurrent.TimeUnit.SECONDS);

            factory.refreshRelease = secondRelease;
            factory.refreshEntered = secondEntered;
            var secondRefresh = executor.submit(factory::refreshTokens);
            assertTrue("second refresh did not start", secondEntered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(2, factory.tokenStores.size());
            var current = factory.tokenStores.get(1);
            current.delete("docs");
            assertTrue(current.find("docs").isEmpty());
            secondRelease.countDown();
            secondRefresh.get(5, java.util.concurrent.TimeUnit.SECONDS);
        } finally {
            firstRelease.countDown();
            secondRelease.countDown();
            factory.refreshEntered = null;
            factory.refreshRelease = null;
            executor.shutdownNow();
            factory.disconnect();
        }
    }

    @Test public void givenOpenLogin_whenUnchangedSave_thenOldLoginCleanupRuns() throws Exception {
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("arc1", null, "https://arc1.example/mcp")));
        service.deferConnect = true;
        service.connectServers();
        answer.accept(true);
        var context = openLoginContext(service);
        assertNotNull(context);
        assertFalse(loginsClosed(context));

        service.mcpPreferencesSaved();

        assertNull(openLoginContext(service));
        assertTrue(loginsClosed(context));
    }

    @Test
    public void givenUnchangedSave_whenConnected_thenRefreshContinuesOnNewGeneration() throws Exception {
        McpPreferenceInitializer.saveServers(List.of(
                new McpServerConfig("docs", null, "https://docs.example/mcp"),
                new McpServerConfig("arc1", null, "https://arc1.example/mcp")));
        var refreshDueCalls = new java.util.concurrent.atomic.AtomicInteger();
        var refreshDueCalled = new java.util.concurrent.CountDownLatch(1);
        var service = new Service(registry, states::add) {
            @Override protected List<String> refreshDue() {
                refreshDueCalls.incrementAndGet();
                refreshDueCalled.countDown();
                return super.refreshDue();
            }
        };
        org.eclipse.core.runtime.jobs.Job refreshJob = null;
        try {
            service.setLoginPrompter((name, response) -> { questions.add(name); answer = response; });
            service.connectServers();
            answer.accept(true);
            service.pending.run();
            var arc = registry.groups.get("mcp-arc1");
            assertNotNull(arc);

            var refreshField = McpConnectionService.class.getDeclaredField("refresh");
            refreshField.setAccessible(true);
            refreshJob = (org.eclipse.core.runtime.jobs.Job) refreshField.get(service);
            var generationField = McpConnectionService.class.getDeclaredField("generation");
            generationField.setAccessible(true);
            var refreshGenerationField = McpConnectionService.class.getDeclaredField("refreshGeneration");
            refreshGenerationField.setAccessible(true);
            long oldGeneration = generationField.getLong(service);
            assertEquals(oldGeneration, refreshGenerationField.getLong(service));

            savePreferences();

            long newGeneration = generationField.getLong(service);
            assertEquals(oldGeneration + 1, newGeneration);
            assertSame(arc, registry.groups.get("mcp-arc1"));
            assertEquals(newGeneration, refreshGenerationField.getLong(service));
            assertTrue("refresh job is not scheduled", refreshJob.getState() != org.eclipse.core.runtime.jobs.Job.NONE);

            refreshJob.wakeUp();
            assertTrue("refresh did not run for the new generation",
                    refreshDueCalled.await(5, java.util.concurrent.TimeUnit.SECONDS));
            refreshJob.join(5000, null);
            assertEquals(1, refreshDueCalls.get());
            assertEquals(newGeneration, refreshGenerationField.getLong(service));
            assertSame(arc, registry.groups.get("mcp-arc1"));

            var refreshTokens = McpConnectionService.class.getDeclaredMethod("refreshTokens", long.class);
            refreshTokens.setAccessible(true);
            refreshTokens.invoke(service, oldGeneration);
            assertEquals("stale refresh must not run", 1, refreshDueCalls.get());
            assertEquals(newGeneration, refreshGenerationField.getLong(service));
            assertSame(arc, registry.groups.get("mcp-arc1"));
        } finally {
            if (refreshJob != null) refreshJob.cancel();
            service.disconnect();
        }
    }

    @Test public void givenRefreshReconnectFailsDirectly_thenProblemWithoutPlatformLog() throws Exception {
        McpPreferenceInitializer.saveServers(List.of(McpConnectionServiceTest.oauthSecretServer("docs")));
        McpPreferenceInitializer.setMcpEnabled(true);
        var problems = new CopyOnWriteArrayList<String>();
        McpConnectionServiceTest.installProblemHandler(service, problems::add);
        var logs = new CopyOnWriteArrayList<org.eclipse.core.runtime.IStatus>();
        var listener = (org.eclipse.core.runtime.ILogListener) (status, plugin) -> logs.add(status);
        org.eclipse.core.runtime.Platform.addLogListener(listener);
        try {
            service.connectServers();
            assertEquals(1, service.created.size());
            service.changed = List.of("docs");
            service.connectAction = () -> { throw connectFailure(); };

            service.refreshTokens();

            assertEquals(1, problems.size());
            assertTrue(problems.get(0).contains("'docs'"));
            McpConnectionServiceTest.assertRedacted(problems.get(0), connectSecrets());
            assertEquals(0, logs.size());
        } finally {
            org.eclipse.core.runtime.Platform.removeLogListener(listener);
            service.connectAction = () -> {};
        }
    }

    @Test public void givenRefreshReconnectFails_whenRefreshJobRuns_thenOnePlatformErrorLog() throws Exception {
        McpPreferenceInitializer.saveServers(List.of(McpConnectionServiceTest.oauthSecretServer("docs")));
        McpPreferenceInitializer.setMcpEnabled(true);
        var problems = new CopyOnWriteArrayList<String>();
        McpConnectionServiceTest.installProblemHandler(service, problems::add);
        var logs = new CopyOnWriteArrayList<org.eclipse.core.runtime.IStatus>();
        var listener = (org.eclipse.core.runtime.ILogListener) (status, plugin) -> logs.add(status);
        org.eclipse.core.runtime.Platform.addLogListener(listener);
        try {
            service.connectServers();
            assertEquals(1, service.created.size());
            service.changed = List.of("docs");
            service.connectAction = () -> { throw connectFailure(); };

            var status = runRefreshJob(service);

            assertTrue("refresh job must return an error status", status != null && !status.isOK());
            McpConnectionServiceTest.assertStatusRedacted(status, connectSecrets());
            assertTrue(McpConnectionServiceTest.hasThrowable(status));
            assertEquals(1, problems.size());
            assertTrue(problems.get(0).contains("'docs'"));
            McpConnectionServiceTest.assertRedacted(problems.get(0), connectSecrets());
            McpConnectionServiceTest.awaitLogSize(logs, 1);
            assertEquals(1, logs.size());
            assertEquals(org.eclipse.core.runtime.IStatus.ERROR, logs.get(0).getSeverity());
            assertTrue(logs.get(0).getMessage().contains("'docs'"));
            McpConnectionServiceTest.assertStatusRedacted(logs.get(0), connectSecrets());
            assertTrue(McpConnectionServiceTest.hasThrowable(logs.get(0)));
        } finally {
            org.eclipse.core.runtime.Platform.removeLogListener(listener);
            service.connectAction = () -> {};
        }
    }

    @Test public void givenRefreshReconnectFailsForTwoServers_whenRefreshJobRuns_thenTwoProblemsAndTwoChildrenOnePlatformError() throws Exception {
        McpPreferenceInitializer.saveServers(List.of(McpConnectionServiceTest.oauthSecretServer("docs"),
                McpConnectionServiceTest.oauthSecretServer("other")));
        McpPreferenceInitializer.setMcpEnabled(true);
        var problems = new CopyOnWriteArrayList<String>();
        McpConnectionServiceTest.installProblemHandler(service, problems::add);
        var logs = new CopyOnWriteArrayList<org.eclipse.core.runtime.IStatus>();
        var listener = (org.eclipse.core.runtime.ILogListener) (status, plugin) -> logs.add(status);
        org.eclipse.core.runtime.Platform.addLogListener(listener);
        try {
            service.connectServers();
            assertEquals(2, service.created.size());
            assertNotNull(registry.groups.get("mcp-docs"));
            assertNotNull(registry.groups.get("mcp-other"));
            var initial = List.copyOf(service.created);
            problems.clear();
            logs.clear();
            service.changed = List.of("docs", "other");
            service.connectAction = () -> { throw connectFailure(); };

            var status = runRefreshJob(service);

            assertEquals(4, service.created.size());
            assertEquals(1, service.created.stream()
                    .filter(f -> !initial.contains(f) && f.config.name().equals("docs")).count());
            assertEquals(1, service.created.stream()
                    .filter(f -> !initial.contains(f) && f.config.name().equals("other")).count());
            assertEquals(2, problems.size());
            assertEquals(1, problems.stream().filter(p -> p.contains("'docs'")).count());
            assertEquals(1, problems.stream().filter(p -> p.contains("'other'")).count());
            for (var problem : problems) McpConnectionServiceTest.assertRedacted(problem, connectSecrets());
            assertTrue("refresh job must return an error status", status != null && !status.isOK());
            assertEquals(org.eclipse.core.runtime.IStatus.ERROR, status.getSeverity());
            assertTrue(status instanceof org.eclipse.core.runtime.MultiStatus);
            assertEquals(2, status.getChildren().length);
            McpConnectionServiceTest.assertStatusRedacted(status, connectSecrets());
            assertTrue(McpConnectionServiceTest.hasThrowable(status));
            for (var child : status.getChildren()) {
                assertTrue(McpConnectionServiceTest.hasThrowable(child));
                McpConnectionServiceTest.assertStatusRedacted(child, connectSecrets());
            }
            McpConnectionServiceTest.awaitLogSize(logs, 1);
            assertEquals(1, logs.size());
            assertEquals(org.eclipse.core.runtime.IStatus.ERROR, logs.get(0).getSeverity());
            McpConnectionServiceTest.assertStatusRedacted(logs.get(0), connectSecrets());
            assertTrue(McpConnectionServiceTest.hasThrowable(logs.get(0)));
        } finally {
            org.eclipse.core.runtime.Platform.removeLogListener(listener);
            service.connectAction = () -> {};
        }
    }

    @Test public void givenRefreshRestore_whenParallelConnectInstallsNewerAttempt_thenRefreshReconnectDoesNotOverwriteMarkerOrNotify() throws Exception {
        verifyRefreshReconnectRace(false);
    }

    @Test public void givenRefreshReconnect_whenSuperseded_thenAttemptNotifySuppressed() throws Exception {
        verifyRefreshReconnectRace(true);
    }

    private void verifyRefreshReconnectRace(boolean connectFirst) throws Exception {
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("docs", null, "https://docs.example/mcp")));
        McpPreferenceInitializer.setMcpEnabled(true);
        var localStates = new CopyOnWriteArrayList<Boolean>();
        var refreshEntered = new java.util.concurrent.CountDownLatch(1);
        var refreshRelease = new java.util.concurrent.CountDownLatch(1);
        var parallelEntered = new java.util.concurrent.CountDownLatch(1);
        var parallelRelease = new java.util.concurrent.CountDownLatch(1);
        var connectCalls = new java.util.concurrent.atomic.AtomicInteger();
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        FactoryService factory = null;
        try {
            factory = new FactoryService(registry, localStates::add);
            factory.connectServers();
            assertEquals(1, factory.created.size());
            factory.changed = List.of("docs");
            factory.connectAction = () -> {
                int call = connectCalls.getAndIncrement();
                if (call == 0) {
                    refreshEntered.countDown();
                    awaitLatch(refreshRelease);
                } else if (call == 1) {
                    parallelEntered.countDown();
                    awaitLatch(parallelRelease);
                }
            };

            var refreshing = executor.submit(factory::refreshTokens);
            assertTrue("refresh reconnect did not start", refreshEntered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(2, factory.created.size());
            var refreshFake = factory.created.get(1);
            var refreshReconnectAttempt = stateField(factory, "docs", "connectAttempt");
            assertNotNull(refreshReconnectAttempt);

            var parallel = executor.submit(factory::connectServers);
            assertTrue("parallel connect did not start", parallelEntered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(3, factory.created.size());
            var parallelFake = factory.created.get(2);
            var parallelAttempt = stateField(factory, "docs", "connectAttempt");
            assertNotNull(parallelAttempt);
            assertNotSame(refreshReconnectAttempt, parallelAttempt);
            assertSame(parallelAttempt, stateField(factory, "docs", "connectAttempt"));

            if (connectFirst) {
                parallelRelease.countDown();
                parallel.get(5, java.util.concurrent.TimeUnit.SECONDS);
                assertFalse("refresh reconnect must still be blocked", refreshing.isDone());
                assertSame(parallelFake, stateField(factory, "docs", "service"));
                assertSame(parallelFake, registry.groups.get("mcp-docs"));
                assertSame(parallelAttempt, stateField(factory, "docs", "terminalAttempt"));
                localStates.clear();
                refreshRelease.countDown();
                refreshing.get(5, java.util.concurrent.TimeUnit.SECONDS);
                assertTrue("stale refresh reconnect notified: " + localStates, localStates.isEmpty());
            } else {
                localStates.clear();
                refreshRelease.countDown();
                refreshing.get(5, java.util.concurrent.TimeUnit.SECONDS);
                assertTrue("stale refresh reconnect notified: " + localStates, localStates.isEmpty());
                assertSame(parallelAttempt, stateField(factory, "docs", "connectAttempt"));
                assertNotSame(refreshReconnectAttempt, stateField(factory, "docs", "terminalAttempt"));
                assertClosedOutsideLocks(factory, refreshFake);
                parallelRelease.countDown();
                parallel.get(5, java.util.concurrent.TimeUnit.SECONDS);
            }

            assertSame(parallelFake, stateField(factory, "docs", "service"));
            assertSame(parallelFake, registry.groups.get("mcp-docs"));
            assertSame(parallelAttempt, stateField(factory, "docs", "terminalAttempt"));
            assertEquals(0, parallelFake.closed);
            assertClosedOutsideLocks(factory, refreshFake);
        } finally {
            refreshRelease.countDown();
            parallelRelease.countDown();
            executor.shutdownNow();
            if (factory != null) factory.disconnect();
        }
    }

    @Test public void givenSameGenerationRefreshInFlight_whenConnectStarts_thenRefreshDoesNotDetachOrWrite() throws Exception {
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("docs", null, "https://docs.example/mcp")));
        McpPreferenceInitializer.setMcpEnabled(true);
        var localStates = new CopyOnWriteArrayList<Boolean>();
        var firstRefreshEntered = new java.util.concurrent.CountDownLatch(1);
        var firstRefreshRelease = new java.util.concurrent.CountDownLatch(1);
        var secondRefreshEntered = new java.util.concurrent.CountDownLatch(1);
        var secondRefreshRelease = new java.util.concurrent.CountDownLatch(1);
        var refreshConnectEntered = new java.util.concurrent.CountDownLatch(1);
        var refreshConnectRelease = new java.util.concurrent.CountDownLatch(1);
        var parallelConnectEntered = new java.util.concurrent.CountDownLatch(1);
        var parallelConnectRelease = new java.util.concurrent.CountDownLatch(1);
        var connectCalls = new java.util.concurrent.atomic.AtomicInteger();
        var executor = java.util.concurrent.Executors.newFixedThreadPool(3);
        FactoryService factory = null;
        try {
            factory = new FactoryService(registry, localStates::add);
            factory.realRefreshDue = true;
            factory.connectServers();
            assertEquals(1, factory.created.size());
            var initialFake = factory.created.get(0);
            factory.connectAction = () -> {
                int call = connectCalls.getAndIncrement();
                if (call == 0) {
                    refreshConnectEntered.countDown();
                    awaitLatch(refreshConnectRelease);
                } else if (call == 1) {
                    parallelConnectEntered.countDown();
                    awaitLatch(parallelConnectRelease);
                }
            };
            factory.refreshEntered = firstRefreshEntered;
            factory.refreshRelease = firstRefreshRelease;

            var refreshing = executor.submit(factory::refreshTokens);
            assertTrue("first refresh did not reach token store", firstRefreshEntered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(1, factory.tokenStores.size());
            var staleStore = factory.tokenStores.get(0);
            assertEquals("RefreshTokenStore", staleStore.getClass().getSimpleName());
            staleStore.save("docs", new McpToken("expired", null, Instant.EPOCH, "client", "secret"), "saved");
            firstRefreshRelease.countDown();
            assertTrue("refresh reconnect did not start", refreshConnectEntered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(2, factory.created.size());
            var refreshFake = factory.created.get(1);
            var refreshReconnectAttempt = stateField(factory, "docs", "connectAttempt");
            assertNotNull(refreshReconnectAttempt);
            assertEquals(1, initialFake.closed);

            var parallel = executor.submit(factory::connectServers);
            assertTrue("parallel connect did not start", parallelConnectEntered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(3, factory.created.size());
            var parallelFake = factory.created.get(2);
            var parallelAttempt = stateField(factory, "docs", "connectAttempt");
            assertNotNull(parallelAttempt);
            assertNotSame(refreshReconnectAttempt, parallelAttempt);
            parallelConnectRelease.countDown();
            parallel.get(5, java.util.concurrent.TimeUnit.SECONDS);

            assertFalse("refresh reconnect must still be blocked", refreshing.isDone());
            assertSame(parallelFake, stateField(factory, "docs", "service"));
            assertSame(parallelFake, registry.groups.get("mcp-docs"));
            assertNull(stateField(factory, "docs", "connectAttempt"));
            assertSame(parallelAttempt, stateField(factory, "docs", "terminalAttempt"));
            assertEquals(0, parallelFake.closed);
            localStates.clear();

            factory.refreshEntered = secondRefreshEntered;
            factory.refreshRelease = secondRefreshRelease;
            var secondRefresh = executor.submit(factory::refreshTokens);
            assertTrue("second refresh did not reach token store", secondRefreshEntered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(2, factory.tokenStores.size());
            var currentStore = factory.tokenStores.get(1);
            assertEquals("RefreshTokenStore", currentStore.getClass().getSimpleName());
            assertSame(parallelFake, stateField(factory, "docs", "service"));
            assertNull(stateField(factory, "docs", "connectAttempt"));
            assertNull(stateField(factory, "docs", "loginContext"));

            var neighbor = token("neighbor");
            currentStore.save("docs", neighbor, "saved");
            assertEquals("neighbor", currentStore.find("docs").orElseThrow().accessToken());
            staleStore.save("docs", token("stale"), "saved");
            assertEquals("neighbor", currentStore.find("docs").orElseThrow().accessToken());
            staleStore.delete("docs");
            assertEquals("neighbor", currentStore.find("docs").orElseThrow().accessToken());
            currentStore.delete("docs");
            assertTrue(currentStore.find("docs").isEmpty());
            secondRefreshRelease.countDown();
            secondRefresh.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(3, factory.created.size());
            assertSame(parallelFake, stateField(factory, "docs", "service"));
            assertEquals(0, parallelFake.closed);

            refreshConnectRelease.countDown();
            refreshing.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(3, factory.created.size());
            assertSame(parallelFake, stateField(factory, "docs", "service"));
            assertSame(parallelFake, registry.groups.get("mcp-docs"));
            assertNull(stateField(factory, "docs", "connectAttempt"));
            assertSame(parallelAttempt, stateField(factory, "docs", "terminalAttempt"));
            assertEquals(0, parallelFake.closed);
            assertClosedOutsideLocks(factory, refreshFake);
            assertTrue("stale refresh reconnect notified: " + localStates, localStates.isEmpty());
        } finally {
            firstRefreshRelease.countDown();
            secondRefreshRelease.countDown();
            refreshConnectRelease.countDown();
            parallelConnectRelease.countDown();
            executor.shutdownNow();
            if (factory != null) {
                factory.refreshEntered = null;
                factory.refreshRelease = null;
                factory.disconnect();
            }
        }
    }

    @Test public void givenLoginJobInFlight_whenTransition_thenOldJobClosedOutsideLocksAndOwnerTokenPreserved() throws Exception {
        McpPreferenceInitializer.saveServers(List.of(new McpServerConfig("arc1", null, "https://arc1.example/mcp")));
        McpPreferenceInitializer.setMcpEnabled(true);
        var service = new LoginJobService(registry, states::add);
        service.blockFirstComplete = true;
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            service.setLoginPrompter((name, response) -> { questions.add(name); answer = response; });
            service.connectServers();
            answer.accept(true);
            var oldLogin = service.nextLogin();
            var oldFuture = executor.submit(oldLogin);
            assertTrue("old login did not reach complete", service.firstCompleteEntered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(1, service.tokenStores.size());
            var oldStore = service.tokenStores.get(0);
            assertEquals("LoginTokenStore", oldStore.getClass().getSimpleName());
            assertEquals(1, service.jobs.size());

            service.mcpPreferencesSaved();

            assertTrue("transition did not close old job", service.jobCloseEntered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(1, service.jobCloseObservations.size());
            var close = service.jobCloseObservations.get(0);
            assertSame(service.jobs.get(0), close.job());
            assertFalse("old job closed while preferenceWriteLock held", close.preferenceWriteLockHeld());
            assertFalse("old job closed while transitionLock held", close.transitionLockHeld());

            service.login("arc1");
            var newLogin = service.nextLogin();
            var newFuture = executor.submit(newLogin);
            newFuture.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(2, service.tokenStores.size());
            var newStore = service.tokenStores.get(1);
            assertEquals("fresh", newStore.find("arc1").orElseThrow().accessToken());
            assertEquals(2, service.created.size());
            var newFake = service.created.get(1);
            assertSame(newFake, stateField(service, "arc1", "service"));
            assertSame(newFake, registry.groups.get("mcp-arc1"));
            assertNull(openLoginContext(service));

            service.firstCompleteRelease.countDown();
            assertTrue("old save did not finish", service.firstSaveDone.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(1, service.oldSaveAttempts.get());
            assertEquals("fresh", newStore.find("arc1").orElseThrow().accessToken());
            assertSame(newFake, stateField(service, "arc1", "service"));
            assertSame(newFake, registry.groups.get("mcp-arc1"));
            assertNull(stateField(service, "arc1", "loginContext"));
            oldFuture.get(5, java.util.concurrent.TimeUnit.SECONDS);
            service.awaitBrowserWrites();
            try (var receiver = new org.sterl.llmpeon.mcp.oauth.LoopbackReceiver(
                    java.net.URI.create(service.flows.get(0).redirect).getPort(), java.time.Duration.ofSeconds(1))) {
                assertEquals(service.flows.get(0).redirect, receiver.redirectUri());
            }
        } finally {
            service.firstCompleteRelease.countDown();
            executor.shutdownNow();
            service.disconnect();
        }
    }

    @Test public void givenReentrantSaveWithLoginCleanup_thenClosedAfterOutermostUnlock() throws Exception {
        var arc = new McpServerConfig("arc1", null, "https://arc1.example/mcp");
        McpPreferenceInitializer.saveServers(List.of(arc));
        McpPreferenceInitializer.setMcpEnabled(true);
        var service = new LoginJobService(registry, states::add);
        service.sendFirstCallback = false;
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        var node = InstanceScope.INSTANCE.getNode(PeonConstants.PLUGIN_ID);
        org.eclipse.core.runtime.preferences.IEclipsePreferences.IPreferenceChangeListener listener = null;
        try {
            service.setLoginPrompter((name, response) -> { questions.add(name); answer = response; });
            service.connectServers();
            answer.accept(true);
            var oldLogin = service.nextLogin();
            var oldFuture = executor.submit(oldLogin);
            assertTrue("old login did not reach browser", service.firstBrowserEntered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(1, service.tokenStores.size());
            var oldStore = service.tokenStores.get(0);
            oldStore.save("arc1", token("owner"), "saved");
            assertEquals("owner", oldStore.find("arc1").orElseThrow().accessToken());

            var changed = List.of(arc, new McpServerConfig("other", null, "https://other.example/mcp"));
            var fired = new java.util.concurrent.atomic.AtomicBoolean();
            listener = event -> {
                if (PeonConstants.PREF_MCP_SERVERS.equals(event.getKey()) && fired.compareAndSet(false, true)) {
                    service.mcpPreferencesSaved();
                }
            };
            node.addPreferenceChangeListener(listener);
            service.saveMcpPreferences(() -> McpPreferenceInitializer.saveServers(changed));

            assertTrue("preference listener did not fire", fired.get());
            assertTrue("transition did not close old job", service.jobCloseEntered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            oldFuture.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(1, service.jobCloseObservations.size());
            var close = service.jobCloseObservations.get(0);
            assertSame(service.jobs.get(0), close.job());
            assertFalse("old job closed while preferenceWriteLock held", close.preferenceWriteLockHeld());
            assertFalse("old job closed while transitionLock held", close.transitionLockHeld());
            assertEquals("owner", oldStore.find("arc1").orElseThrow().accessToken());
            assertNull(openLoginContext(service));
        } finally {
            if (listener != null) node.removePreferenceChangeListener(listener);
            executor.shutdownNow();
            service.disconnect();
        }
    }

    private static Object openLoginContext(McpConnectionService service) throws Exception {
        var serversField = McpConnectionService.class.getDeclaredField("servers");
        serversField.setAccessible(true);
        for (var state : ((Map<?, ?>) serversField.get(service)).values()) {
            var contextField = state.getClass().getDeclaredField("loginContext");
            contextField.setAccessible(true);
            var context = contextField.get(state);
            if (context != null) return context;
        }
        return null;
    }

    private static boolean loginsClosed(Object context) throws Exception {
        var field = context.getClass().getDeclaredField("loginsClosed");
        field.setAccessible(true);
        return ((java.util.concurrent.atomic.AtomicBoolean) field.get(context)).get();
    }

    private static McpToken token(String value) {
        return new McpToken(value, value + "-refresh", Instant.now().plusSeconds(3600), "client", "secret");
    }

    private static org.eclipse.core.runtime.IStatus runRefreshJob(McpConnectionService service) throws Exception {
        var refreshField = McpConnectionService.class.getDeclaredField("refresh");
        refreshField.setAccessible(true);
        var refreshJob = (org.eclipse.core.runtime.jobs.Job) refreshField.get(service);
        try {
            var generationField = McpConnectionService.class.getDeclaredField("generation");
            generationField.setAccessible(true);
            var refreshGenerationField = McpConnectionService.class.getDeclaredField("refreshGeneration");
            refreshGenerationField.setAccessible(true);
            refreshGenerationField.setLong(service, generationField.getLong(service));
            return McpConnectionServiceTest.runJob(() -> refreshJob.schedule(0), "Refreshing MCP logins").getResult();
        } finally {
            refreshJob.cancel();
        }
    }

    private static RuntimeException connectFailure() {
        var failure = new RuntimeException("connect api-canary env-canary header-value header-canary",
                new RuntimeException("cause env-canary"));
        failure.addSuppressed(new RuntimeException("suppressed header-value"));
        return failure;
    }

    private static String[] connectSecrets() {
        return new String[] { "api-canary", "env-canary", "header-value", "header-canary" };
    }

    private static RuntimeException loginFailure() {
        var failure = new RuntimeException("login private-token api-canary secret Bearer header-canary",
                new RuntimeException("cause private-token-refresh env-canary"));
        failure.addSuppressed(new RuntimeException("suppressed header-value"));
        return failure;
    }

    private static String[] loginSecrets() {
        return new String[] { "private-token", "private-token-refresh", "secret", "api-canary", "env-canary",
                "header-canary", "header-value" };
    }

    private static void awaitLatch(java.util.concurrent.CountDownLatch latch) {
        try {
            if (!latch.await(5, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("latch timeout");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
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

    private static boolean lockHeld(McpConnectionService service, String name) {
        try {
            var field = McpConnectionService.class.getDeclaredField(name);
            field.setAccessible(true);
            return ((java.util.concurrent.locks.ReentrantLock) field.get(service)).isHeldByCurrentThread();
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static Object stateField(McpConnectionService service, String server, String name) throws Exception {
        var serversField = McpConnectionService.class.getDeclaredField("servers");
        serversField.setAccessible(true);
        var state = ((Map<?, ?>) serversField.get(service)).get(server);
        assertNotNull(state);
        var field = state.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(state);
    }

    private static void assertClosedOutsideLocks(Service service, Fake fake) {
        var observations = service.closeObservations.stream().filter(observation -> observation.fake() == fake).toList();
        assertEquals(1, observations.size());
        assertEquals(1, fake.closed);
        assertFalse("closed while preferenceWriteLock held", observations.get(0).preferenceWriteLockHeld());
        assertFalse("closed while transitionLock held", observations.get(0).transitionLockHeld());
    }

    private record CloseObservation(Fake fake, boolean preferenceWriteLockHeld, boolean transitionLockHeld) {}

    private static class LoginJobService extends McpConnectionService {
        final List<Fake> created = new CopyOnWriteArrayList<>();
        final List<McpTokenStore> tokenStores = new CopyOnWriteArrayList<>();
        final List<McpLoginJob> jobs = new CopyOnWriteArrayList<>();
        final List<FakeLoginFlow> flows = new CopyOnWriteArrayList<>();
        final List<JobCloseObservation> jobCloseObservations = new CopyOnWriteArrayList<>();
        final List<java.util.concurrent.CompletableFuture<Void>> browserWrites = new CopyOnWriteArrayList<>();
        final java.util.concurrent.BlockingQueue<Runnable> loginTasks = new java.util.concurrent.LinkedBlockingQueue<>();
        final java.util.concurrent.atomic.AtomicInteger oldSaveAttempts = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger browserCalls = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.CountDownLatch firstCompleteEntered = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch firstCompleteRelease = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch firstSaveDone = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch firstBrowserEntered = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch jobCloseEntered = new java.util.concurrent.CountDownLatch(1);
        volatile boolean blockFirstComplete;
        volatile boolean sendFirstCallback = true;
        volatile String firstToken = "stale";
        volatile String secondToken = "fresh";

        LoginJobService(Registry registry, Consumer<Boolean> states) { super(List.of(registry), states); }

        @Override public void connect() {}

        @Override public McpService createMcpService(List<McpServerConfig> configs) {
            var fake = new Fake(configs.get(0));
            created.add(fake);
            return fake;
        }

        @Override protected String diagnose(McpServerConfig config) {
            return "OAuth2 login required — login server https://login.example";
        }

        @Override protected Consumer<String> loginBrowser() {
            return url -> {
                int call = browserCalls.getAndIncrement();
                if (call == 0) firstBrowserEntered.countDown();
                if (call == 0 && !sendFirstCallback) return;
                var write = java.util.concurrent.CompletableFuture.runAsync(() -> writeCallback(url));
                browserWrites.add(write);
            };
        }

        @Override protected McpOAuthLogins createOAuthLogins(McpServerConfig config, McpTokenStore tokens) {
            tokenStores.add(tokens);
            return super.createOAuthLogins(config, tokens);
        }

        @Override protected McpLoginJob createLoginJob(McpOAuthLogins logins, Consumer<String> browser) {
            var flow = new FakeLoginFlow(flows.size());
            flows.add(flow);
            var job = new McpLoginJob(flow, browser);
            jobs.add(job);
            return job;
        }

        @Override protected void scheduleLogin(Supplier<org.eclipse.core.runtime.IStatus> task) {
            loginTasks.add(() -> task.get());
        }

        Runnable nextLogin() throws InterruptedException {
            var task = loginTasks.poll(5, java.util.concurrent.TimeUnit.SECONDS);
            assertTrue("login task was not scheduled", task != null);
            return task;
        }

        void awaitBrowserWrites() throws Exception {
            for (var write : List.copyOf(browserWrites)) write.get(5, java.util.concurrent.TimeUnit.SECONDS);
        }

        @Override protected void beforeLoginJobClose(McpLoginJob job) {
            jobCloseObservations.add(new JobCloseObservation(job,
                    lockHeld(this, "preferenceWriteLock"), lockHeld(this, "transitionLock")));
            jobCloseEntered.countDown();
        }

        @Override protected List<String> refreshDue() { return List.of(); }

        private static void writeCallback(String url) {
            try (var socket = new java.net.Socket("127.0.0.1", java.net.URI.create(url).getPort())) {
                var request = "GET /?state=state&code=code HTTP/1.1\r\nHost: localhost\r\n\r\n";
                socket.getOutputStream().write(request.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                socket.getOutputStream().flush();
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
        }

        private final class FakeLoginFlow implements McpLoginJob.LoginFlow {
            private final int index;
            volatile String redirect;

            FakeLoginFlow(int index) { this.index = index; }

            @Override public McpOAuthLogins.Start start(String server, String uri) {
                redirect = uri;
                return new McpOAuthLogins.Start("state", uri, uri);
            }

            @Override public void complete(String server, String state, String callback) {
                if (index == 0 && blockFirstComplete) {
                    firstCompleteEntered.countDown();
                    awaitLatch(firstCompleteRelease);
                    oldSaveAttempts.incrementAndGet();
                    try {
                        saveToken(server, token(firstToken));
                    } finally {
                        firstSaveDone.countDown();
                    }
                } else {
                    saveToken(server, token(index == 0 ? firstToken : secondToken));
                }
            }
        }

        private record JobCloseObservation(McpLoginJob job, boolean preferenceWriteLockHeld,
                boolean transitionLockHeld) {}
    }

    private static class Service extends McpConnectionService {
        final List<Fake> created = new CopyOnWriteArrayList<>();
        final List<CloseObservation> closeObservations = new CopyOnWriteArrayList<>();
        final List<String> logins = new CopyOnWriteArrayList<>();
        List<String> changed = List.of();
        boolean deferConnect;
        boolean realRefreshDue;
        boolean realLoginJob;
        boolean saveTokenBeforeFailure;
        Runnable pending;
        boolean loginScheduleLockHeld;
        Runnable connectAction = () -> {};
        Runnable loginAction = () -> {};
        volatile String tokenValue = "private-token";
        Service(Registry registry, Consumer<Boolean> states) { super(List.of(registry), states); }
        @Override public McpService createMcpService(List<McpServerConfig> configs) {
            var fake = new Fake(configs.get(0));
            fake.connectAction = connectAction;
            fake.disconnectObserver = () -> closeObservations.add(new CloseObservation(fake,
                    lockHeld(this, "preferenceWriteLock"), lockHeld(this, "transitionLock")));
            created.add(fake);
            return fake;
        }
        @Override protected String diagnose(McpServerConfig config) {
            return "OAuth2 login required — login server https://login.example";
        }
        @Override protected void performLogin(String name) {
            var token = new McpToken(tokenValue, tokenValue + "-refresh", Instant.now().plusSeconds(3600), "client", "secret");
            logins.add(name);
            if (saveTokenBeforeFailure) saveToken(name, token);
            loginAction.run();
            if (!saveTokenBeforeFailure) saveToken(name, token);
        }
        private static boolean transitionLockHeld(McpConnectionService service) {
            return lockHeld(service, "transitionLock");
        }
        @Override protected void scheduleLogin(Supplier<org.eclipse.core.runtime.IStatus> task) {
            if (realLoginJob) {
                super.scheduleLogin(task);
                return;
            }
            loginScheduleLockHeld = transitionLockHeld(this);
            pending = () -> task.get();
        }
        @Override public void connect() { if (!deferConnect) connectServers(); }
        @Override protected List<String> refreshDue() {
            if (realRefreshDue) return super.refreshDue();
            var result = changed;
            changed = List.of();
            return result;
        }
    }
    private static class FactoryService extends Service {
        final List<McpTokenStore> tokenStores = new CopyOnWriteArrayList<>();
        volatile java.util.concurrent.CountDownLatch refreshEntered;
        volatile java.util.concurrent.CountDownLatch refreshRelease;

        FactoryService(Registry registry, Consumer<Boolean> states) {
            super(registry, states);
        }

        @Override protected McpOAuthLogins createOAuthLogins(McpServerConfig config, McpTokenStore tokens) {
            tokenStores.add(tokens);
            var entered = refreshEntered;
            var release = refreshRelease;
            if (entered != null && release != null && "RefreshTokenStore".equals(tokens.getClass().getSimpleName())) {
                entered.countDown();
                awaitLatch(release);
            }
            return super.createOAuthLogins(config, tokens);
        }
    }

    private static class Fake extends McpService {
        final McpServerConfig config;
        int closed;
        Runnable connectAction = () -> {};
        volatile Runnable disconnectObserver = () -> {};
        Fake(McpServerConfig config) { super(List.of(config)); this.config = config; }
        @Override public void connect() {
            connectAction.run();
            if (config.name().equals("arc1") && !config.headers().containsKey("Authorization"))
                throw new dev.langchain4j.exception.HttpException(401, "Unauthorized");
        }
        @Override public void disconnect() {
            disconnectObserver.run();
            closed++;
        }
    }
    private static class Registry extends ToolService {
        final Map<String, Fake> groups = new ConcurrentHashMap<>();
        Registry() { super(false); }
        @Override public void adoptMcpGroup(String group, McpService service) { groups.put(group, (Fake) service); }
        @Override public void disconnectMcp(String group) { groups.remove(group); }
    }
}
