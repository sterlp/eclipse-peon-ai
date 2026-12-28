package org.sterl.llmpeon.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.core.runtime.preferences.IEclipsePreferences.IPreferenceChangeListener;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.sterl.llmpeon.mcp.CodegraphServerFactory;
import org.sterl.llmpeon.mcp.McpServerConfig;
import org.sterl.llmpeon.mcp.McpService;
import org.sterl.llmpeon.mcp.oauth.McpOAuthLogins;
import org.sterl.llmpeon.mcp.oauth.McpToken;
import org.sterl.llmpeon.parts.PeonConstants;
import org.sterl.llmpeon.parts.config.McpConnectionService;
import org.sterl.llmpeon.parts.config.McpLoginJob;
import org.sterl.llmpeon.parts.config.McpPreferenceInitializer;
import org.sterl.llmpeon.parts.config.McpPreferenceView;
import org.sterl.llmpeon.tool.ToolService;

/**
 * R-MCP1 + ADR-0069: MCP config changes are applied live, unchanged config does not reconnect,
 * and the service is the OWNER of the user-group McpService (create + connect once, only
 * closer; registries adopt/detach only). Two seams: {@link RecordingService} (connect()/
 * disconnect() counted, no registries) and {@link SeamRecordingService} (createMcpService
 * swapped for canned fakes, real connectServers()/disconnect()/applyConfig() flow).
 */
public class McpConnectionServiceTest {

    private IEclipsePreferences node;
    private String originalServers;
    private String originalEnabled;
    private final List<Boolean> preferenceStates = new CopyOnWriteArrayList<>();
    private final List<McpConnectionService> preferenceServices = new ArrayList<>();
    private IPreferenceChangeListener preferenceListener;

    @Before
    public void setUp() throws InterruptedException {
        cancelPendingRefreshJobs();
        node = InstanceScope.INSTANCE.getNode(PeonConstants.PLUGIN_ID);
        originalServers = node.get(PeonConstants.PREF_MCP_SERVERS, null);
        originalEnabled = node.get(PeonConstants.PREF_MCP_ENABLED, null);
    }

    @After
    public void tearDown() throws Exception {
        if (preferenceListener != null) {
            node.removePreferenceChangeListener(preferenceListener);
            preferenceListener = null;
        }
        for (var service : preferenceServices) service.disconnect();
        cancelPendingRefreshJobs();
        awaitMcpJobs();
        if (originalServers == null) node.remove(PeonConstants.PREF_MCP_SERVERS);
        else node.put(PeonConstants.PREF_MCP_SERVERS, originalServers);
        if (originalEnabled == null) node.remove(PeonConstants.PREF_MCP_ENABLED);
        else node.put(PeonConstants.PREF_MCP_ENABLED, originalEnabled);
        try { node.flush(); } catch (Exception ignored) {}
    }

    private void givenMcpConfig(List<McpServerConfig> servers, boolean enabled) {
        McpPreferenceInitializer.saveServers(servers);
        McpPreferenceInitializer.setMcpEnabled(enabled);
    }

    private PreferenceService newPreferenceService() {
        var service = new PreferenceService(preferenceStates::add);
        preferenceServices.add(service);
        return service;
    }

    private void recordPreferenceChanges(McpConnectionService service, boolean applyConfig) {
        preferenceListener = event -> {
            if (applyConfig && (PeonConstants.PREF_MCP_ENABLED.equals(event.getKey())
                    || PeonConstants.PREF_MCP_SERVERS.equals(event.getKey()))) {
                service.applyConfig();
            }
        };
        node.addPreferenceChangeListener(preferenceListener);
    }

    private static void awaitMcpJobs() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            boolean connecting = false;
            for (Job job : Job.getJobManager().find(null)) {
                if ("Connecting MCP servers".equals(job.getName())) {
                    connecting = true;
                    break;
                }
            }
            if (!connecting) return;
            Thread.sleep(10);
        }
        fail("MCP connect jobs did not finish within 5 s");
    }

    @Test
    public void givenChangedMcpConfig_whenApplied_thenReconnects() {
        // GIVEN MCP connected with config C1
        var c1 = List.of(server("ctx"));
        givenMcpConfig(c1, true);
        var service = new RecordingService();
        service.applyConfig();
        assertEquals(1, service.connectCount);
        assertEquals(c1, service.lastConnectedServers);

        // WHEN the stored MCP config changes to C2 (LlmConfig unchanged — not modelled here)
        var c2 = List.of(server("context7"));
        givenMcpConfig(c2, true);

        // THEN the clients are reconnected with C2
        service.applyConfig();
        assertEquals(2, service.connectCount);
        assertEquals(c2, service.lastConnectedServers);
    }

    @Test
    public void givenUnchangedMcpConfig_whenApplied_thenNoReconnect() {
        // GIVEN MCP connected with config C1
        var c1 = List.of(server("ctx"));
        givenMcpConfig(c1, true);
        var service = new RecordingService();
        service.applyConfig();
        assertEquals(1, service.connectCount);

        // WHEN applyConfig runs again with an unchanged MCP config
        service.applyConfig();

        // THEN no reconnect and no disconnect (no spawn per preference event)
        assertEquals(1, service.connectCount);
        assertEquals(0, service.disconnectCount);
    }

    @Test
    public void givenToggledState_whenApplied_thenNoReconnect() {
        // GIVEN servers are configured but MCP is disabled; applyConfig has applied that state S
        var c1 = List.of(server("ctx"));
        givenMcpConfig(c1, false);
        var service = new RecordingService();
        service.applyConfig();
        assertEquals(0, service.connectCount);
        assertEquals(1, service.disconnectCount);

        // WHEN the user toggles MCP on — its own connect fires, and the preference
        // change it persists immediately fires an applyConfig() event
        service.toggle(true);
        assertEquals(1, service.connectCount);

        // THEN the preference event's applyConfig() does NOT reconnect again,
        // because toggle() already advanced lastApplied to the new state
        service.applyConfig();
        assertEquals(1, service.connectCount);
        assertEquals(1, service.disconnectCount);
    }

    /** ADR-0067/0069 (Paul-(a)): GIVEN two registries wired into the service WHEN
     *  connectServers() THEN both adopt the SAME service, connected once, with exactly C1. */
    @Test
    public void givenTwoRegistries_whenConnected_thenBothReceiveSameServerList() {
        // GIVEN: MCP config C1 and two registries (shared + po) wired into the service
        var c1 = List.of(server("ctx"));
        givenMcpConfig(c1, true);
        var shared = new RecordingToolService();
        var po = new RecordingToolService();
        var service = new SeamRecordingService(List.of(shared, po), state -> {});

        // WHEN: the synchronous connect seam runs
        service.connectServers();

        // THEN: both registries adopted the same service, connected once, with exactly C1
        assertEquals(1, service.createdFakes.size());
        var fake = service.createdFakes.get(0);
        assertEquals(1, fake.connectCalls);
        assertEquals(c1, fake.configured);
        assertSame(fake, shared.adopted.get("mcp-ctx"));
        assertSame(fake, po.adopted.get("mcp-ctx"));
    }

    /** ADR-0067/0069: GIVEN a connected user group WHEN disconnect() THEN both registries
     *  are detached AND the owner closed the service exactly once. */
    @Test
    public void givenTwoRegistries_whenDisconnected_thenBothCleared() {
        // GIVEN: connected via the real flow
        var c1 = List.of(server("ctx"));
        givenMcpConfig(c1, true);
        var shared = new RecordingToolService();
        var po = new RecordingToolService();
        var service = new SeamRecordingService(List.of(shared, po), state -> {});
        service.connectServers();
        var fake = service.createdFakes.get(0);

        // WHEN
        service.disconnect();

        // THEN: both registries recorded the detach and the owner closed the service once
        assertTrue("shared registry must be disconnected", shared.disconnected);
        assertTrue("po registry must be disconnected", po.disconnected);
        assertEquals(1, fake.disconnectCalls);
    }

    /** R-CG-11: GIVEN a manual entry with the reserved built-in name WHEN connectServers()
     *  THEN the entry is skipped (built-in wins) and only the other servers connect. */
    @Test
    public void givenManualCodegraphEntry_whenConnectServers_thenSkippedNoDuplicate() {
        // GIVEN: config with the reserved built-in name plus a regular server
        var codegraph = new McpServerConfig(CodegraphServerFactory.NAME, McpServerConfig.McpTransportType.STDIO,
                "", "", "", "/usr/bin/true", "serve --mcp", "", "");
        var docs = server("docs");
        givenMcpConfig(List.of(codegraph, docs), true);
        var shared = new RecordingToolService();
        var po = new RecordingToolService();
        var service = new SeamRecordingService(List.of(shared, po), state -> {});

        // WHEN: the synchronous connect seam runs
        service.connectServers();

        // THEN: only the non-reserved server was adopted into both registries (no codegraph duplicate)
        assertEquals(1, service.createdFakes.size());
        assertEquals(List.of(docs), service.createdFakes.get(0).configured);
        assertSame(service.createdFakes.get(0), shared.adopted.get("mcp-docs"));
        assertSame(service.createdFakes.get(0), po.adopted.get("mcp-docs"));
    }

    /** ADR-0069: GIVEN connected C1 WHEN the config changes to C2 and applyConfig() runs
     *  THEN all-or-nothing replace — old closed once, new connected once and adopted. */
    @Test
    public void givenConnected_whenConfigChangesThenApplyConfig_thenOldServiceClosedNewAdoptedOnce() throws Exception {
        // GIVEN: connected with C1
        var c1 = List.of(server("ctx"));
        givenMcpConfig(c1, true);
        var shared = new RecordingToolService();
        var po = new RecordingToolService();
        var service = new SeamRecordingService(List.of(shared, po), state -> {});
        service.connectServers();
        var fake1 = service.createdFakes.get(0);

        // WHEN the config changes to C2 and the transition path applies it
        var c2 = List.of(server("context7"));
        givenMcpConfig(c2, true);
        service.applyConfig();
        awaitMcpJobs();

        // THEN: the old service was closed by the owner, the new one connected once + adopted
        assertEquals(2, service.createdFakes.size());
        assertEquals(1, fake1.disconnectCalls);
        var fake2 = service.createdFakes.get(1);
        assertEquals(1, fake2.connectCalls);
        assertEquals(c2, fake2.configured);
        assertSame(fake2, shared.adopted.get("mcp-context7"));
        assertSame(fake2, po.adopted.get("mcp-context7"));
    }

    /** ADR-0069 (real reachable empty path): GIVEN connected WHEN the server list becomes
     *  empty and applyConfig() runs THEN desiredState() = ([], false) → real disconnect() →
     *  both registries detached and the service closed once (no leak). */
    @Test
    public void givenConnected_whenServerListBecomesEmpty_thenServiceClosedAndRegistriesDetached() {
        // GIVEN: connected with one server
        var c1 = List.of(server("ctx"));
        givenMcpConfig(c1, true);
        var shared = new RecordingToolService();
        var po = new RecordingToolService();
        var service = new SeamRecordingService(List.of(shared, po), state -> {});
        service.connectServers();
        var fake1 = service.createdFakes.get(0);
        assertEquals(1, fake1.connectCalls);

        // WHEN the server list becomes empty and applyConfig() runs
        givenMcpConfig(List.of(), true);
        service.applyConfig();

        // THEN: both registries detached and the owner closed the service exactly once
        assertTrue("shared registry must be disconnected", shared.disconnected);
        assertTrue("po registry must be disconnected", po.disconnected);
        assertEquals(1, fake1.disconnectCalls);
    }

    /** R-CG-14: a worker must not detach on a disabled/empty entry; only the transition path may do that. */
    @Test
    public void givenConnected_whenConnectServersWithEmptyList_thenSkippedWithoutDetach() {
        // GIVEN: connected with one server
        var c1 = List.of(server("ctx"));
        givenMcpConfig(c1, true);
        var states = new ArrayList<Boolean>();
        var shared = new RecordingToolService();
        var po = new RecordingToolService();
        var service = new SeamRecordingService(List.of(shared, po), states::add);
        service.connectServers();
        var fake1 = service.createdFakes.get(0);

        // WHEN the server list becomes empty and connectServers() runs directly
        givenMcpConfig(List.of(), true);
        var status = service.connectServers();

        // THEN: the entry is a no-op; detach/close belongs to applyConfig()
        assertEquals(0, fake1.disconnectCalls);
        assertFalse("shared registry must stay attached", shared.disconnected);
        assertFalse("po registry must stay attached", po.disconnected);
        assertEquals(List.of(true), states);
        assertTrue("status: " + status.getMessage(), status.isOK());
        assertEquals("connect skipped", status.getMessage());
    }

    /** ADR-0069 (CONCERNS-1): GIVEN a user server whose connect() throws WHEN connectServers()
     *  THEN nothing is adopted on either registry, the state is false, the status is an error,
     *  and the owner never took ownership (a second disconnect() finds nothing to close — the
     *  failed service was never assigned to liveService). */
    @Test
    public void givenConnectFails_whenConnectServers_thenNothingAdoptedStateFalseAndNoLiveService() {
        // GIVEN: one server whose connect() throws, wired into two registries
        var failing = server("ctx");
        givenMcpConfig(List.of(failing), true);
        var states = new ArrayList<Boolean>();
        var shared = new RecordingToolService();
        var po = new RecordingToolService();
        var service = new SeamRecordingService(List.of(shared, po), states::add);
        service.nextConnectFailure = new RuntimeException("boom");

        // WHEN the synchronous connect seam runs
        var status = service.connectServers();

        // THEN: nothing was adopted on either registry
        assertNull("shared registry must not adopt a failed service", shared.adopted.get("mcp-ctx"));
        assertNull("po registry must not adopt a failed service", po.adopted.get("mcp-ctx"));
        // AND: the state was reported false and the status is an error
        assertEquals(List.of(false), states);
        assertFalse("expected an error status, got: " + status.getMessage(), status.isOK());
        // AND: the owner never took ownership of the failed service — a second disconnect()
        // finds nothing to close (if liveService held it, this would bump disconnectCalls to 1)
        var fake = service.createdFakes.get(0);
        service.disconnect();
        assertEquals("failed service must be closed exactly once", 1, fake.disconnectCalls);
    }

    @Test
    public void givenDirectConnectServersFails_thenErrorStatusWithSanitizedThrowableNoPlatformLog() {
        var config = secretServer("ctx");
        givenMcpConfig(List.of(config), true);
        var service = new SeamRecordingService(List.of(), state -> {});
        var problems = new CopyOnWriteArrayList<String>();
        installProblemHandler(service, problems::add);
        var failure = new RuntimeException("api-canary header-canary env-canary",
                new RuntimeException("cause header-value"));
        failure.addSuppressed(new RuntimeException("suppressed env-canary"));
        service.nextConnectFailure = failure;
        var logs = capturePlatformLogs(service);
        try {
            var status = service.connectServers();

            assertEquals(1, status.getChildren().length);
            assertFalse(status.isOK());
            assertEquals(1, problems.size());
            assertRedacted(problems.get(0), "api-canary", "header-canary", "env-canary", "header-value");
            assertRedacted(status.getMessage(), "api-canary", "header-canary", "env-canary", "header-value");
            var child = status.getChildren()[0];
            assertRedacted(child.getMessage(), "api-canary", "header-canary", "env-canary", "header-value");
            assertTrue(child.getException() != null);
            assertRedacted(child.getException().getMessage(), "api-canary", "header-canary", "env-canary", "header-value");
            assertEquals(0, child.getException().getStackTrace().length);
            assertEquals(logs.report(), 0, logs.errorCount(mcpAnyError("ctx")));
        } finally {
            logs.remove();
            service.disconnect();
        }
    }

    @Test
    public void givenConnectFails_whenToggledOn_thenIntentStaysAndOneProblem() throws Exception {
        givenMcpConfig(List.of(secretServer("ctx")), false);
        var service = newPreferenceService();
        var problems = new CopyOnWriteArrayList<String>();
        installProblemHandler(service, problems::add);
        service.nextFactoryFailure = new RuntimeException("factory api-canary");

        service.toggle(true);
        awaitMcpJobs();

        assertTrue(McpPreferenceInitializer.isMcpEnabled());
        assertNull(stateField(service, "ctx", "service"));
        assertEquals(1, problems.size());
        assertRedacted(problems.get(0), "api-canary");
    }

    @Test
    public void givenConnectFails_whenConnectJobRuns_thenOnePlatformErrorLogWithSanitizedThrowable() throws Exception {
        givenMcpConfig(List.of(secretServer("ctx")), true);
        var service = new SeamRecordingService(List.of(), state -> {});
        var problems = new CopyOnWriteArrayList<String>();
        installProblemHandler(service, problems::add);
        service.nextConnectFailure = new RuntimeException("job api-canary",
                new RuntimeException("cause env-canary"));
        var logs = capturePlatformLogs(service);
        try {
            var job = runJob(service::connect, "Connecting MCP servers");
            var status = job.getResult();

            assertTrue(status != null);
            assertFalse(status.isOK());
            assertEquals(1, problems.size());
            assertStatusRedacted(status, "api-canary", "env-canary");
            assertTrue(hasThrowable(status));
            logs.awaitErrors(mcpConnectError("ctx"), 1);
            var logged = logs.error(mcpConnectError("ctx"));
            assertEquals(IStatus.ERROR, logged.getSeverity());
            assertStatusRedacted(logged, "api-canary", "env-canary");
            assertTrue(hasThrowable(logged));
        } finally {
            logs.remove();
            service.disconnect();
        }
    }

    @Test
    public void givenAdoptionFails_whenConnectConsumed_thenSanitizedErrorStatusAndOneProblem() throws Exception {
        givenMcpConfig(List.of(secretServer("docs")), true);
        var registry = new ThrowingRegistry();
        registry.failure = new RuntimeException("adoption api-canary",
                new RuntimeException("cause env-canary"));
        var service = new SeamRecordingService(List.of(registry), state -> {});
        var problems = new CopyOnWriteArrayList<String>();
        installProblemHandler(service, problems::add);

        var status = service.connectServers();

        assertEquals(1, status.getChildren().length);
        assertEquals(1, problems.size());
        assertStatusRedacted(status, "api-canary", "env-canary");
        assertTrue(hasThrowable(status));
        var error = stateField(service, "docs", "error");
        assertRedacted((String) recordComponent(error, "message"), "api-canary", "env-canary");
        assertThrowableRedacted((Throwable) recordComponent(error, "failure"), "api-canary", "env-canary");
        service.disconnect();
    }

    @Test
    public void givenFailureWithSecretsInThrowableGraph_thenAllSurfacesRedacted() throws Exception {
        givenMcpConfig(List.of(secretServer("ctx")), true);
        var service = new SeamRecordingService(List.of(), state -> {});
        var problems = new CopyOnWriteArrayList<String>();
        installProblemHandler(service, problems::add);
        var failure = new RuntimeException("root api-canary Bearer header-canary",
                new RuntimeException("cause header-value"));
        failure.addSuppressed(new RuntimeException("suppressed env-canary"));
        service.nextConnectFailure = failure;
        var secrets = new String[] { "api-canary", "header-canary", "header-value", "env-canary" };

        var status = service.connectServers();

        assertEquals(1, problems.size());
        assertRedacted(problems.get(0), secrets);
        assertStatusRedacted(status, secrets);
        assertThrowableRedacted(status.getChildren()[0].getException(), secrets);
        var error = stateField(service, "ctx", "error");
        assertRedacted((String) recordComponent(error, "message"), secrets);
        assertThrowableRedacted((Throwable) recordComponent(error, "failure"), secrets);
        service.disconnect();
    }

    @Test
    public void givenMultiStatus_thenChildrenSanitized() {
        givenMcpConfig(List.of(secretServer("a"), secretServer("b")), true);
        var service = new SeamRecordingService(List.of(), state -> {});
        var problems = new CopyOnWriteArrayList<String>();
        installProblemHandler(service, problems::add);
        service.failures.put("a", new RuntimeException("a api-canary"));
        service.failures.put("b", new RuntimeException("b env-canary"));
        var secrets = new String[] { "api-canary", "env-canary" };

        var status = service.connectServers();

        assertEquals(2, status.getChildren().length);
        assertEquals(2, problems.size());
        assertStatusRedacted(status, secrets);
        for (IStatus child : status.getChildren()) {
            assertTrue(child.getException() != null);
            assertThrowableRedacted(child.getException(), secrets);
        }
        service.disconnect();
    }

    @Test
    public void givenCyclicFailure_whenReported_thenSanitizationTerminates() throws Exception {
        givenMcpConfig(List.of(secretServer("ctx")), true);
        var service = new SeamRecordingService(List.of(), state -> {});
        var problems = new CopyOnWriteArrayList<String>();
        installProblemHandler(service, problems::add);
        var first = new RuntimeException("first api-canary");
        var second = new RuntimeException("second env-canary");
        first.initCause(second);
        second.initCause(first);
        first.addSuppressed(second);
        second.addSuppressed(first);
        service.nextConnectFailure = first;
        var statusRef = new java.util.concurrent.atomic.AtomicReference<IStatus>();
        var errorRef = new java.util.concurrent.atomic.AtomicReference<Throwable>();
        var thread = new Thread(() -> {
            try {
                statusRef.set(service.connectServers());
            } catch (Throwable failure) {
                errorRef.set(failure);
            }
        });
        thread.setDaemon(true);
        thread.start();
        try {
            thread.join(5000);

            assertFalse("sanitization did not terminate", thread.isAlive());
            assertNull(errorRef.get());
            assertTrue(statusRef.get() != null);
            assertEquals(1, problems.size());
            assertStatusRedacted(statusRef.get(), "api-canary", "env-canary");
            assertThrowableRedacted(statusRef.get().getChildren()[0].getException(), "api-canary", "env-canary");
        } finally {
            if (!thread.isAlive()) service.disconnect();
        }
    }

    @Test
    public void brokenServerIsIsolated() {
        givenMcpConfig(List.of(server("broken"), server("docs")), true);
        var states = new ArrayList<Boolean>();
        var registry = new RecordingToolService();
        var service = new SeamRecordingService(List.of(registry), states::add);
        service.failures.put("broken", new RuntimeException("boom"));

        var status = service.connectServers();
        var broken = service.createdFakes.get(0);
        var docs = service.createdFakes.get(1);
        assertEquals("MCP server 'broken' failed to connect: boom", status.getMessage());
        assertSame(docs, registry.adopted.get("mcp-docs"));
        assertNull(registry.adopted.get("mcp-broken"));
        assertTrue(McpConnectionService.isEnabled());
        var retainedStatus = service.connectServers();
        assertTrue(retainedStatus.isOK());
        assertEquals("MCP connected to 1 server(s)", retainedStatus.getMessage());
        assertEquals(2, service.createdFakes.size());
        assertEquals(1, broken.connectCalls);
        assertEquals(1, broken.disconnectCalls);
        assertEquals(0, docs.disconnectCalls);
        // Terminal notifications are attempt-bound; retained state does not emit another one.
        assertEquals(List.of(false, true), states);
        service.disconnect();
    }

    @Test
    public void givenExternalEnabledPreference_whenSet_thenLiveApplied() throws Exception {
        givenMcpConfig(List.of(server("ctx")), false);
        var service = newPreferenceService();
        service.applyConfig();
        recordPreferenceChanges(service, true);

        McpPreferenceInitializer.setMcpEnabled(true);
        awaitMcpJobs();

        assertTrue(McpPreferenceInitializer.isMcpEnabled());
        assertEquals(1, service.connectServersCalls.get());
        assertEquals(1, service.createdFakes.size());

        McpPreferenceInitializer.setMcpEnabled(false);
        awaitMcpJobs();

        assertFalse(McpPreferenceInitializer.isMcpEnabled());
        assertEquals(1, service.connectServersCalls.get());
        assertEquals(List.of(false, true, false), preferenceStates);
    }

    @Test
    public void givenToggleWithInlineListener_thenSingleConnectAndSinglePrefWrite() throws Exception {
        givenMcpConfig(List.of(server("ctx")), false);
        var service = newPreferenceService();
        service.applyConfig();
        recordPreferenceChanges(service, true);

        service.toggle(true);
        awaitMcpJobs();

        assertTrue(McpPreferenceInitializer.isMcpEnabled());
        assertEquals(1, service.connectServersCalls.get());
        assertEquals(1, service.enabledWrites.get());
    }

    @Test
    public void givenConnectionStateChange_thenNoPreferenceWrite() {
        givenMcpConfig(List.of(server("ctx")), true);
        var service = newPreferenceService();
        service.nextConnectFailure = new RuntimeException("boom");
        recordPreferenceChanges(service, false);

        var status = service.connectServers();

        assertFalse(status.isOK());
        assertTrue(McpPreferenceInitializer.isMcpEnabled());
        assertEquals(0, service.enabledWrites.get());
        assertEquals(List.of(false), preferenceStates);
    }

    @Test
    public void givenToggleOffAfterFailure_thenStaysOffAndUnchangedApplyNoReconnect() throws Exception {
        givenMcpConfig(List.of(server("ctx")), true);
        var service = newPreferenceService();
        service.failures.put("ctx", new RuntimeException("boom"));
        service.connectServers();
        assertEquals(1, service.createdFakes.size());
        McpPreferenceInitializer.setMcpEnabled(true);
        recordPreferenceChanges(service, true);
        service.connectServersCalls.set(0);

        service.toggle(false);
        awaitMcpJobs();
        service.applyConfig();
        awaitMcpJobs();

        assertFalse(McpPreferenceInitializer.isMcpEnabled());
        assertEquals(0, service.connectServersCalls.get());
        assertEquals(1, service.createdFakes.size());
    }

    @Test
    public void givenEmptyServersWithLegacyIntentOn_whenApplied_thenOffPersistedOnceWithoutConnect() throws Exception {
        // GIVEN an empty server list with a legacy persisted On intent
        givenMcpConfig(List.of(), true);
        var service = newPreferenceService();
        recordPreferenceChanges(service, true);

        // WHEN the initial config is applied
        service.applyConfig();
        awaitMcpJobs();

        // THEN the intent is normalized to Off exactly once and nothing connects
        assertFalse(McpPreferenceInitializer.isMcpEnabled());
        assertFalse(McpConnectionService.isEnabled());
        assertEquals(1, service.enabledWrites.get());
        assertEquals(0, service.connectServersCalls.get());
    }

    @Test
    public void givenLastServerExternallyRemovedAndReadded_thenIntentStaysOffWithoutReconnect() throws Exception {
        // GIVEN a connected server whose raw intent is On
        var ctx = server("ctx");
        givenMcpConfig(List.of(ctx), true);
        var service = newPreferenceService();
        service.applyConfig();
        awaitMcpJobs();
        assertEquals(1, service.createdFakes.size());
        recordPreferenceChanges(service, true);
        preferenceStates.clear();
        int connects = service.connectServersCalls.get();

        // WHEN the last server is removed externally
        McpPreferenceInitializer.saveServers(List.of());
        awaitMcpJobs();

        // THEN the service disconnects and persists Off once
        assertFalse(McpPreferenceInitializer.isMcpEnabled());
        assertEquals(1, service.enabledWrites.get());
        assertEquals(connects, service.connectServersCalls.get());
        assertEquals(List.of(false), preferenceStates);

        // WHEN the server is added again externally
        McpPreferenceInitializer.saveServers(List.of(ctx));
        awaitMcpJobs();

        // THEN the old On intent is not restored and no new connection is started
        assertFalse(McpPreferenceInitializer.isMcpEnabled());
        assertEquals(1, service.enabledWrites.get());
        assertEquals(connects, service.connectServersCalls.get());
        assertEquals(1, service.createdFakes.size());
        assertFalse(preferenceStates.contains(true));
    }

    @Test
    public void givenSaveWithEmptyServers_thenIntentOffOnce() throws Exception {
        // GIVEN an empty preference page and a legacy persisted On intent
        givenMcpConfig(List.of(), true);
        var service = newPreferenceService();
        recordPreferenceChanges(service, true);
        var view = new McpPreferenceView();

        // WHEN the real save path runs twice
        assertTrue(view.performOk());
        awaitMcpJobs();
        assertTrue(view.performOk());
        awaitMcpJobs();

        // THEN only the first save persists Off and no connect is started
        assertFalse(McpPreferenceInitializer.isMcpEnabled());
        assertEquals(1, service.enabledWrites.get());
        assertEquals(0, service.connectServersCalls.get());
    }

    @Test
    public void givenAlreadyOff_whenRepeatedApplySaveAndToggleOff_thenNoWriterCalls() throws Exception {
        // GIVEN an already disabled empty configuration
        givenMcpConfig(List.of(), false);
        var service = newPreferenceService();
        service.applyConfig();
        var view = new McpPreferenceView();

        // WHEN apply, save and toggle-off are repeated
        assertTrue(view.performOk());
        assertTrue(view.performOk());
        service.toggle(false);
        service.applyConfig();
        awaitMcpJobs();

        // THEN no preference writer is invoked at all
        assertEquals(0, service.enabledWrites.get());
    }

    @Test
    public void givenSaveThrows_thenGuardClearedNoSignalOrReset() throws Exception {
        // GIVEN an inactive server with a retained connection error
        givenMcpConfig(List.of(server("ctx")), true);
        var service = newPreferenceService();
        service.failures.put("ctx", new RuntimeException("boom"));
        service.connectServers();
        assertEquals(1, service.createdFakes.size());
        var failure = new RuntimeException("save failed");

        // WHEN the save action throws
        try {
            service.saveMcpPreferences(() -> { throw failure; });
            fail("save exception must propagate");
        } catch (RuntimeException e) {
            assertSame(failure, e);
        }
        awaitMcpJobs();

        // THEN no save signal/reset/apply happens and the error survives a follow-up connect
        assertEquals(1, service.createdFakes.size());
        var statesBeforeFollowUp = List.copyOf(preferenceStates);
        var status = service.connectServers();
        assertTrue(status.isOK());
        assertEquals("connect skipped", status.getMessage());
        assertFalse(status.getMessage().contains("boom"));
        assertEquals(1, service.createdFakes.size());
        assertEquals(statesBeforeFollowUp, preferenceStates);

        // WHEN a real config change is applied afterwards, the cleared guard must not block it
        givenMcpConfig(List.of(server("context7")), true);
        service.applyConfig();
        awaitMcpJobs();

        // THEN exactly the changed server is connected
        assertEquals(2, service.createdFakes.size());
        assertEquals("context7", service.createdFakes.get(1).configured.get(0).name());
    }

    @Test
    public void givenChangedSaveWithInlineListener_thenSingleSaveApply() throws Exception {
        // GIVEN an applied config and a synchronous preference listener
        givenMcpConfig(List.of(server("ctx")), true);
        var service = newPreferenceService();
        service.applyConfig();
        awaitMcpJobs();
        int connects = service.connectServersCalls.get();
        recordPreferenceChanges(service, true);
        var view = new McpPreferenceView();

        // WHEN a changed server list is saved through the real preference page
        savePreferences(view, List.of(server("context7")));
        awaitMcpJobs();

        // THEN the inline event and the save signal produce only one apply/connect
        assertEquals(connects + 1, service.connectServersCalls.get());
        assertEquals(List.of(server("context7")), McpPreferenceInitializer.loadServers());
    }

    @Test
    public void givenPerformOkRemovingConnectedServerWithInlineListener_thenSingleDisconnectFalseNotifyAndOffWrite() throws Exception {
        // GIVEN a connected server and a synchronous preference listener
        givenMcpConfig(List.of(server("ctx")), true);
        var service = newPreferenceService();
        service.applyConfig();
        awaitMcpJobs();
        assertEquals(1, service.createdFakes.size());
        var connected = service.createdFakes.get(0);
        assertEquals(1, connected.connectCalls);
        recordPreferenceChanges(service, true);
        preferenceStates.clear();
        int connects = service.connectServersCalls.get();
        int writes = service.enabledWrites.get();
        var view = new McpPreferenceView();

        // WHEN the real save path removes the last server
        savePreferences(view, List.of());
        awaitMcpJobs();

        // THEN one apply disconnects once, reports false once and persists Off once
        assertEquals(1, service.disconnects.get());
        assertEquals(1, connected.disconnectCalls);
        assertEquals(List.of(false), preferenceStates);
        assertEquals(writes + 1, service.enabledWrites.get());
        assertEquals(connects, service.connectServersCalls.get());
    }

    @Test
    public void givenUnchangedConfigAfterFailure_whenApplyConfig_thenNoReconnectOrReset() throws Exception {
        // GIVEN an applied config whose server connection failed
        givenMcpConfig(List.of(server("ctx")), true);
        var service = newPreferenceService();
        service.failures.put("ctx", new RuntimeException("boom"));
        service.connectServers();
        awaitMcpJobs();
        assertEquals(1, service.createdFakes.size());
        int connects = service.connectServersCalls.get();

        // WHEN the unchanged config is applied again
        service.applyConfig();
        awaitMcpJobs();

        // THEN neither a reconnect nor another service creation happens
        assertEquals(connects, service.connectServersCalls.get());
        assertEquals(1, service.createdFakes.size());
        assertTrue(McpPreferenceInitializer.isMcpEnabled());

        // WHEN a follow-up connect runs, the retained error must prevent another attempt
        var statesBeforeFollowUp = List.copyOf(preferenceStates);
        var status = service.connectServers();

        // THEN no new fake is created and the retained failure is not emitted again
        assertEquals(1, service.createdFakes.size());
        assertTrue(status.isOK());
        assertEquals("connect skipped", status.getMessage());
        assertFalse(status.getMessage().contains("boom"));
        assertEquals(statesBeforeFollowUp, preferenceStates);
    }

    @Test
    public void givenMismatchedEntryBeforeFirstApply_thenNoInitialCommit() throws Exception {
        givenMcpConfig(List.of(server("ctx")), true);
        var service = new SeamRecordingService(List.of(), state -> {});
        preferenceServices.add(service);
        var connect = McpConnectionService.class.getDeclaredMethod("connectServers", Long.class);
        connect.setAccessible(true);

        var status = (IStatus) connect.invoke(service, 2L);

        assertEquals("connect skipped", status.getMessage());
        var generation = McpConnectionService.class.getDeclaredField("generation");
        generation.setAccessible(true);
        var lastApplied = McpConnectionService.class.getDeclaredField("lastApplied");
        lastApplied.setAccessible(true);
        assertEquals(0, generation.getLong(service));
        assertNull(lastApplied.get(service));
        assertEquals(0, service.createdFakes.size());
    }

    @Test
    public void givenStaleGenerationWhenConfigStillEnabled_thenOldJobDoesNotAdopt() throws Exception {
        givenMcpConfig(List.of(server("ctx")), true);
        var registry = new RecordingToolService();
        var states = new CopyOnWriteArrayList<Boolean>();
        var defer = new java.util.concurrent.atomic.AtomicBoolean();
        var service = new SeamRecordingService(List.of(registry), states::add) {
            @Override public void connect() {
                if (!defer.get()) super.connect();
            }
        };
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        service.connectAction = () -> {
            entered.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("connect release timeout");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }
        };
        try {
            service.connect();
            assertTrue("connect did not start", entered.await(5, TimeUnit.SECONDS));
            defer.set(true);
            service.mcpPreferencesSaved();
            release.countDown();
            awaitMcpJobs();

            assertEquals(1, service.createdFakes.size());
            assertEquals(1, service.createdFakes.get(0).disconnectCalls);
            assertNull(registry.adopted.get("mcp-ctx"));
            assertTrue("stale worker published a state: " + states, states.isEmpty());
        } finally {
            release.countDown();
        }
    }

    @Test
    public void givenStaleFailureWhenConfigStillEnabled_thenErrorIsNotRetained() throws Exception {
        givenMcpConfig(List.of(server("ctx")), true);
        var registry = new RecordingToolService();
        var defer = new java.util.concurrent.atomic.AtomicBoolean();
        var service = new SeamRecordingService(List.of(registry), state -> {}) {
            @Override public void connect() {
                if (!defer.get()) super.connect();
            }
        };
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        service.connectAction = () -> {
            entered.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("connect release timeout");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }
            throw new RuntimeException("late boom");
        };
        try {
            service.connect();
            assertTrue("connect did not start", entered.await(5, TimeUnit.SECONDS));
            defer.set(true);
            service.mcpPreferencesSaved();
            release.countDown();
            awaitMcpJobs();
            service.connectAction = () -> {};

            var status = service.connectServers();
            assertTrue("follow-up connect failed: " + status.getMessage(), status.isOK());
            assertEquals(2, service.createdFakes.size());
            assertSame(service.createdFakes.get(1), registry.adopted.get("mcp-ctx"));
        } finally {
            release.countDown();
        }
    }

    @Test
    public void givenRegistryAdoptionFails_thenRollbackAndClose() {
        givenMcpConfig(List.of(server("docs")), true);
        var registry = new ThrowingRegistry();
        var service = new SeamRecordingService(List.of(registry), state -> {});

        var status = service.connectServers();

        assertFalse(status.isOK());
        assertNull(registry.adopted.get("mcp-docs"));
        assertEquals(1, service.createdFakes.get(0).disconnectCalls);
    }

    @Test
    public void givenDisabledConfig_whenConnectServers_thenSkippedWithoutSpawn() {
        givenMcpConfig(List.of(server("ctx")), false);
        var states = new ArrayList<Boolean>();
        var service = new SeamRecordingService(List.of(), states::add);

        var status = service.connectServers();

        assertTrue(status.isOK());
        assertEquals("connect skipped", status.getMessage());
        assertEquals(0, service.createdFakes.size());
        assertEquals(List.of(), states);
    }

    @Test
    public void givenOverlappingConnectJobs_whenNewerConfigArrives_thenOlderIsIgnored() throws Exception {
        givenMcpConfig(List.of(server("ctx")), true);
        var states = new CopyOnWriteArrayList<Boolean>();
        var registry = new RecordingToolService();
        var service = new SeamRecordingService(List.of(registry), states::add);
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        service.connectAction = () -> {
            if (entered.getCount() > 0) {
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new RuntimeException("connect release timeout");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException(e);
                }
            }
        };
        try {
            service.connect();
            assertTrue("first connect did not start", entered.await(5, TimeUnit.SECONDS));
            givenMcpConfig(List.of(server("context7")), true);
            service.applyConfig();
        } finally {
            release.countDown();
        }
        awaitMcpJobs();

        assertEquals(2, service.createdFakes.size());
        var older = service.createdFakes.get(0);
        var newer = service.createdFakes.get(1);
        assertEquals(1, older.disconnectCalls);
        assertSame(newer, registry.adopted.get("mcp-context7"));
        assertNull(registry.adopted.get("mcp-ctx"));
        assertFalse("stale worker must not publish a disconnected state", states.contains(false));
    }

    @Test
    public void givenConfigChangesDuringRegistryAdoption_thenNewerServiceStaysAdopted() throws Exception {
        givenMcpConfig(List.of(server("ctx")), true);
        var registry = new RecordingToolService();
        var service = new SeamRecordingService(List.of(registry), state -> {}) {
            @Override public void connect() { connectServers(); }
        };
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var connectCalls = new AtomicInteger();
        service.connectAction = () -> {
            if (connectCalls.getAndIncrement() == 0) {
                entered.countDown();
                awaitLatch(release);
            }
        };
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var connecting = executor.submit(service::connectServers);
            assertTrue("connect did not start", entered.await(5, TimeUnit.SECONDS));

            var changed = new McpServerConfig("ctx", McpServerConfig.McpTransportType.HTTP,
                    "https://ctx-new.example.com/mcp", "", "", "", "", "", "");
            givenMcpConfig(List.of(changed), true);
            var transition = executor.submit(service::applyConfig);
            transition.get(5, TimeUnit.SECONDS);
            release.countDown();
            connecting.get(5, TimeUnit.SECONDS);

            assertEquals(2, service.createdFakes.size());
            var older = service.createdFakes.get(0);
            var newer = service.createdFakes.get(1);
            assertSame(newer, registry.adopted.get("mcp-ctx"));
            assertEquals(1, older.disconnectCalls);
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    public void givenDisconnectDuringStateNotification_thenNoLateTrue() throws Exception {
        givenMcpConfig(List.of(server("ctx")), true);
        var states = new CopyOnWriteArrayList<Boolean>();
        var service = new SeamRecordingService(List.of(new RecordingToolService()), states::add) {
            @Override public void connect() {}
        };
        service.connectServers();
        assertEquals(List.of(true), states);
        var generationField = McpConnectionService.class.getDeclaredField("generation");
        generationField.setAccessible(true);
        long oldGeneration = generationField.getLong(service);
        states.clear();

        service.mcpPreferencesSaved();
        assertTrue(states.isEmpty());

        var notify = McpConnectionService.class.getDeclaredMethod("notifyConnectionState", long.class);
        notify.setAccessible(true);
        assertNull(notify.invoke(service, oldGeneration));
        assertTrue("stale generation published a state: " + states, states.isEmpty());
    }

    @Test
    public void givenInvalidationBeforeRegistryAdoption_thenStaleServiceIsNotResurrected() throws Exception {
        givenMcpConfig(List.of(server("ctx")), true);
        var registry = new RecordingToolService();
        var service = new SeamRecordingService(List.of(registry), state -> {}) {
            @Override public void connect() {}
        };
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        service.connectAction = () -> {
            entered.countDown();
            awaitLatch(release);
        };
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var oldConnect = executor.submit(service::connectServers);
            assertTrue("connect did not start", entered.await(5, TimeUnit.SECONDS));

            service.mcpPreferencesSaved();
            release.countDown();
            oldConnect.get(5, TimeUnit.SECONDS);

            assertEquals(1, service.createdFakes.size());
            assertNull("stale service must not remain registered", registry.adopted.get("mcp-ctx"));
            assertEquals(1, service.createdFakes.get(0).disconnectCalls);
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    public void givenRefreshScheduleRace_whenDisconnectInvalidates_thenNoStaleSchedule() throws Exception {
        givenMcpConfig(List.of(server("ctx")), true);
        var service = newPreferenceService();
        service.applyConfig();
        awaitMcpJobs();
        var generationField = McpConnectionService.class.getDeclaredField("generation");
        generationField.setAccessible(true);
        long oldGeneration = generationField.getLong(service);

        service.disconnect();
        var refreshField = McpConnectionService.class.getDeclaredField("refresh");
        refreshField.setAccessible(true);
        var refreshJob = (Job) refreshField.get(service);
        var scheduleRefresh = McpConnectionService.class.getDeclaredMethod("scheduleRefresh", long.class);
        scheduleRefresh.setAccessible(true);
        scheduleRefresh.invoke(service, oldGeneration);

        assertEquals(Job.NONE, refreshJob.getState());
        var refreshGenerationField = McpConnectionService.class.getDeclaredField("refreshGeneration");
        refreshGenerationField.setAccessible(true);
        assertEquals(-1, refreshGenerationField.getLong(service));
    }

    @Test
    public void givenOldConnectAttempt_whenNewConnectAttemptStarts_thenOldDoesNotAdoptOrClearNewMarker() throws Exception {
        givenMcpConfig(List.of(server("ctx")), true);
        var registry = new RecordingToolService();
        var service = new SeamRecordingService(List.of(registry), state -> {});
        var firstEntered = new java.util.concurrent.CountDownLatch(1);
        var secondEntered = new java.util.concurrent.CountDownLatch(1);
        var firstRelease = new java.util.concurrent.CountDownLatch(1);
        var secondRelease = new java.util.concurrent.CountDownLatch(1);
        var connectCalls = new AtomicInteger();
        service.connectAction = () -> {
            int call = connectCalls.getAndIncrement();
            if (call == 0) {
                firstEntered.countDown();
                awaitLatch(firstRelease);
            } else if (call == 1) {
                secondEntered.countDown();
                awaitLatch(secondRelease);
            }
        };
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(service::connectServers);
            assertTrue("first connect did not start", firstEntered.await(5, TimeUnit.SECONDS));
            var second = executor.submit(service::connectServers);
            assertTrue("second connect did not start", secondEntered.await(5, TimeUnit.SECONDS));

            firstRelease.countDown();
            first.get(5, TimeUnit.SECONDS);
            secondRelease.countDown();
            second.get(5, TimeUnit.SECONDS);

            assertEquals(2, service.createdFakes.size());
            assertSame(service.createdFakes.get(1), registry.adopted.get("mcp-ctx"));
            assertEquals(1, service.createdFakes.get(0).disconnectCalls);
            assertEquals(0, service.createdFakes.get(1).disconnectCalls);
        } finally {
            firstRelease.countDown();
            secondRelease.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    public void givenPreferenceWriterBlocked_whenSecondTransitionStarts_thenSecondWaitsForOuterLock() throws Exception {
        givenMcpConfig(List.of(server("ctx")), false);
        var writerEntered = new java.util.concurrent.CountDownLatch(1);
        var releaseWriter = new java.util.concurrent.CountDownLatch(1);
        var writerCalls = new AtomicInteger();
        var service = new PreferenceService(state -> {}) {
            @Override public void connect() {}
            @Override protected void setMcpEnabledPreference(boolean enabled) {
                if (writerCalls.incrementAndGet() == 1) {
                    writerEntered.countDown();
                    try {
                        if (!releaseWriter.await(5, TimeUnit.SECONDS)) throw new AssertionError("writer release timeout");
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(e);
                    }
                }
                super.setMcpEnabledPreference(enabled);
            }
        };
        preferenceServices.add(service);
        var lockField = McpConnectionService.class.getDeclaredField("preferenceWriteLock");
        lockField.setAccessible(true);
        var lock = (java.util.concurrent.locks.ReentrantLock) lockField.get(service);
        var secondThread = new java.util.concurrent.atomic.AtomicReference<Thread>();
        var secondStarted = new java.util.concurrent.CountDownLatch(1);
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> service.toggle(true));
            assertTrue("first writer did not start", writerEntered.await(5, TimeUnit.SECONDS));
            var second = executor.submit(() -> {
                secondThread.set(Thread.currentThread());
                secondStarted.countDown();
                service.toggle(false);
            });
            assertTrue("second transition did not start", secondStarted.await(5, TimeUnit.SECONDS));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!lock.hasQueuedThread(secondThread.get()) && System.nanoTime() < deadline) {
                Thread.sleep(10);
            }
            assertTrue("second transition is not queued on preferenceWriteLock",
                    lock.hasQueuedThread(secondThread.get()));
            releaseWriter.countDown();
            first.get(5, TimeUnit.SECONDS);
            second.get(5, TimeUnit.SECONDS);
            assertFalse(McpPreferenceInitializer.isMcpEnabled());
            assertEquals(2, writerCalls.get());
        } finally {
            releaseWriter.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    public void givenPreferenceWriteFails_whenToggleOff_thenTransitionStillDisconnectsAndCloses() throws Exception {
        givenMcpConfig(List.of(server("ctx")), true);
        var adopted = new HashMap<String, McpService>();
        var registry = new ToolService(false) {
            @Override public void adoptMcpGroup(String group, McpService service) { adopted.put(group, service); }
            @Override public void disconnectMcp(String group) { adopted.remove(group); }
        };
        var states = new CopyOnWriteArrayList<Boolean>();
        var failWriter = new AtomicBoolean();
        var service = new SeamRecordingService(List.of(registry), states::add) {
            @Override protected void setMcpEnabledPreference(boolean enabled) {
                if (failWriter.get()) throw new RuntimeException("writer failed");
                super.setMcpEnabledPreference(enabled);
            }
        };
        preferenceServices.add(service);
        service.applyConfig();
        awaitMcpJobs();
        assertSame(service.createdFakes.get(0), adopted.get("mcp-ctx"));

        failWriter.set(true);
        try {
            service.toggle(false);
            fail("preference write must fail");
        } catch (RuntimeException expected) {
            assertEquals("writer failed", expected.getMessage());
        }

        assertNull(adopted.get("mcp-ctx"));
        assertEquals(1, service.createdFakes.get(0).disconnectCalls);
        assertFalse(states.isEmpty());
        assertEquals(Boolean.FALSE, states.get(states.size() - 1));

        failWriter.set(false);
        service.toggle(false);
        assertFalse(McpPreferenceInitializer.isMcpEnabled());
    }

    @Test
    public void givenStaleConnectAttempt_whenNewerAttemptSetsError_thenOldOutcomeDoesNotReportNewerErrorOrNotify() throws Exception {
        givenMcpConfig(List.of(server("ctx")), true);
        var registry = new RecordingToolService();
        var states = new CopyOnWriteArrayList<Boolean>();
        var service = new SeamRecordingService(List.of(registry), states::add);
        preferenceServices.add(service);
        var firstEntered = new java.util.concurrent.CountDownLatch(1);
        var releaseFirst = new java.util.concurrent.CountDownLatch(1);
        var connectCalls = new AtomicInteger();
        service.connectAction = () -> {
            if (connectCalls.getAndIncrement() == 0) {
                firstEntered.countDown();
                awaitLatch(releaseFirst);
            }
        };
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(service::connectServers);
            assertTrue("first connect did not start", firstEntered.await(5, TimeUnit.SECONDS));
            service.nextConnectFailure = new RuntimeException("newer boom");
            var second = executor.submit(service::connectServers);
            var secondStatus = second.get(5, TimeUnit.SECONDS);
            assertFalse(secondStatus.isOK());
            assertTrue(secondStatus.getMessage().contains("newer boom"));

            states.clear();
            releaseFirst.countDown();
            var firstStatus = first.get(5, TimeUnit.SECONDS);

            assertTrue("stale outcome must not report an error: " + firstStatus.getMessage(), firstStatus.isOK());
            assertFalse(firstStatus.getMessage().contains("newer boom"));
            assertTrue("stale worker notified: " + states, states.isEmpty());
            assertEquals(2, service.createdFakes.size());

            var retained = service.connectServers();
            assertTrue(retained.isOK());
            assertEquals("connect skipped", retained.getMessage());
            assertFalse(retained.getMessage().contains("newer boom"));
            assertEquals(2, service.createdFakes.size());
            assertTrue(states.isEmpty());
        } finally {
            releaseFirst.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    public void givenOwnedConnectFailure_whenAttemptTerminates_thenOutcomeErrorAndAttemptNotifyBeforeMarkerClear() throws Exception {
        givenMcpConfig(List.of(server("ctx")), true);
        var registry = new RecordingToolService();
        var markerAtNotify = new java.util.concurrent.atomic.AtomicReference<Object>();
        var notifications = new AtomicInteger();
        var serviceRef = new java.util.concurrent.atomic.AtomicReference<SeamRecordingService>();
        var service = new SeamRecordingService(List.of(registry), ignored -> {
            notifications.incrementAndGet();
            try {
                markerAtNotify.set(connectAttempt(serviceRef.get(), "ctx"));
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
        });
        serviceRef.set(service);
        preferenceServices.add(service);
        service.nextConnectFailure = new RuntimeException("boom");

        var status = service.connectServers();

        assertFalse(status.isOK());
        assertTrue(status.getMessage().contains("boom"));
        assertEquals(1, notifications.get());
        assertTrue("attempt marker was already cleared at notify", markerAtNotify.get() != null);
    }

    @Test
    public void givenOverlappingConnectAttempts_whenNewerAttemptAdopts_thenStaleOutcomeIgnoredNoDisconnectedCountOrNotify()
            throws Exception {
        givenMcpConfig(List.of(server("ctx")), true);
        var states = new CopyOnWriteArrayList<Boolean>();
        var registry = new RecordingToolService();
        var service = new SeamRecordingService(List.of(registry), states::add);
        var firstEntered = new java.util.concurrent.CountDownLatch(1);
        var releaseFirst = new java.util.concurrent.CountDownLatch(1);
        var calls = new AtomicInteger();
        service.connectAction = () -> {
            if (calls.getAndIncrement() == 0) {
                firstEntered.countDown();
                awaitLatch(releaseFirst);
            }
        };
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(service::connectServers);
            assertTrue("first connect did not start", firstEntered.await(5, TimeUnit.SECONDS));
            var second = executor.submit(service::connectServers);
            var secondStatus = second.get(5, TimeUnit.SECONDS);
            assertTrue(secondStatus.isOK());
            assertEquals("MCP connected to 1 server(s)", secondStatus.getMessage());

            states.clear();
            releaseFirst.countDown();
            var firstStatus = first.get(5, TimeUnit.SECONDS);
            assertTrue(firstStatus.isOK());
            assertEquals("connect skipped", firstStatus.getMessage());
            assertTrue("stale worker notified: " + states, states.isEmpty());
            assertEquals(2, service.createdFakes.size());
            assertEquals(1, service.createdFakes.get(0).disconnectCalls);
            assertSame(service.createdFakes.get(1), registry.adopted.get("mcp-ctx"));
        } finally {
            releaseFirst.countDown();
            executor.shutdownNow();
            service.disconnect();
        }
    }

    @Test
    public void givenConnectStartsWhenNewerAttemptFailsBeforeAtomicSection_thenOldCallIgnoredSkipsWithoutConnect()
            throws Exception {
        givenMcpConfig(List.of(server("ctx")), true);
        var states = new CopyOnWriteArrayList<Boolean>();
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var calls = new AtomicInteger();
        var service = new SeamRecordingService(List.of(), states::add) {
            @Override protected void beforeConnectServer(String name) {
                if (calls.getAndIncrement() == 0) {
                    entered.countDown();
                    awaitLatch(release);
                }
            }
        };
        service.failures.put("ctx", new RuntimeException("newer boom"));
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var first = executor.submit(service::connectServers);
            assertTrue("first connect did not reach the hook", entered.await(5, TimeUnit.SECONDS));
            var secondStatus = service.connectServers();
            assertFalse(secondStatus.isOK());
            assertTrue(secondStatus.getMessage().contains("newer boom"));

            release.countDown();
            var firstStatus = first.get(5, TimeUnit.SECONDS);
            assertTrue(firstStatus.isOK());
            assertEquals("connect skipped", firstStatus.getMessage());
            assertFalse(firstStatus.getMessage().contains("newer boom"));
            assertEquals(1, service.createdFakes.size());
            assertEquals(List.of(false), states);

            var retained = service.connectServers();
            assertTrue(retained.isOK());
            assertEquals("connect skipped", retained.getMessage());
            assertFalse(retained.getMessage().contains("newer boom"));
            assertEquals(1, service.createdFakes.size());
            assertEquals(List.of(false), states);
        } finally {
            release.countDown();
            executor.shutdownNow();
            service.disconnect();
        }
    }

    @Test
    public void givenTerminalOutcome_whenNewerAttemptStartsBeforeConsumption_thenOldResultDiscarded()
            throws Exception {
        givenMcpConfig(List.of(server("ctx")), true);
        var states = new CopyOnWriteArrayList<Boolean>();
        var registry = new RecordingToolService();
        var service = new LoginService(List.of(registry), states::add);
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        service.outcomeConsumedHook = () -> {
            entered.countDown();
            awaitLatch(release);
        };
        service.nextConnectFailure = new RuntimeException("boom");
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        var bEntered = new java.util.concurrent.CountDownLatch(1);
        var bRelease = new java.util.concurrent.CountDownLatch(1);
        try {
            var first = executor.submit(service::connectServers);
            assertTrue("terminal outcome did not reach consumption hook", entered.await(5, TimeUnit.SECONDS));

            service.login("ctx");
            service.nextConnectFailure = null;
            service.connectAction = () -> {
                bEntered.countDown();
                awaitLatch(bRelease);
            };
            var login = executor.submit(service.nextLogin());
            assertTrue("newer login connect did not start", bEntered.await(5, TimeUnit.SECONDS));
            states.clear();

            release.countDown();
            var firstStatus = first.get(5, TimeUnit.SECONDS);
            assertTrue(firstStatus.isOK());
            assertEquals("connect skipped", firstStatus.getMessage());
            assertFalse(firstStatus.getMessage().contains("boom"));
            assertTrue("stale terminal result notified: " + states, states.isEmpty());

            bRelease.countDown();
            login.get(5, TimeUnit.SECONDS);
            service.awaitBrowserWrites();
            assertEquals(2, service.createdFakes.size());
            assertSame(service.createdFakes.get(1), registry.adopted.get("mcp-ctx"));
            assertFalse(states.isEmpty());
            assertEquals(Boolean.TRUE, states.get(states.size() - 1));
        } finally {
            release.countDown();
            bRelease.countDown();
            executor.shutdownNow();
            service.disconnect();
        }
    }

    @Test
    public void givenTerminalOutcome_whenNewerAttemptCompletesBeforeConsumption_thenOldResultDiscarded()
            throws Exception {
        givenMcpConfig(List.of(server("ctx")), true);
        var states = new CopyOnWriteArrayList<Boolean>();
        var registry = new RecordingToolService();
        var service = new LoginService(List.of(registry), states::add);
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        service.outcomeConsumedHook = () -> {
            entered.countDown();
            awaitLatch(release);
        };
        service.nextConnectFailure = new RuntimeException("old boom");
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(service::connectServers);
            assertTrue("terminal outcome did not reach consumption hook", entered.await(5, TimeUnit.SECONDS));

            service.login("ctx");
            service.nextConnectFailure = null;
            service.connectAction = () -> {};
            var login = executor.submit(service.nextLogin());
            login.get(5, TimeUnit.SECONDS);
            service.awaitBrowserWrites();
            states.clear();

            release.countDown();
            var firstStatus = first.get(5, TimeUnit.SECONDS);
            assertTrue(firstStatus.isOK());
            assertEquals("connect skipped", firstStatus.getMessage());
            assertFalse(firstStatus.getMessage().contains("old boom"));
            assertFalse(firstStatus.getMessage().contains("newer boom"));
            assertTrue("stale terminal result notified: " + states, states.isEmpty());
            assertEquals(2, service.createdFakes.size());
            assertSame(service.createdFakes.get(1), registry.adopted.get("mcp-ctx"));
        } finally {
            release.countDown();
            executor.shutdownNow();
            service.disconnect();
        }
    }

    @Test
    public void givenSupersededFirstServerAttempt_whenSecondServerConnects_thenStaleIgnoredAndSecondAdopted()
            throws Exception {
        givenMcpConfig(List.of(server("a"), server("b")), true);
        var states = new CopyOnWriteArrayList<Boolean>();
        var registry = new RecordingToolService();
        var service = new LoginService(List.of(registry), states::add);
        var firstEntered = new java.util.concurrent.CountDownLatch(1);
        var releaseFirst = new java.util.concurrent.CountDownLatch(1);
        service.connectAction = () -> {
            firstEntered.countDown();
            awaitLatch(releaseFirst);
            throw new RuntimeException("late boom");
        };
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var connecting = executor.submit(service::connectServers);
            assertTrue("first server connect did not start", firstEntered.await(5, TimeUnit.SECONDS));

            service.login("a");
            service.connectAction = () -> {};
            var login = executor.submit(service.nextLogin());
            login.get(5, TimeUnit.SECONDS);
            service.awaitBrowserWrites();
            assertEquals(List.of(false, true), states);
            assertEquals(2, service.createdFakes.size());
            var firstFake = service.createdFakes.get(0);
            var loginFake = service.createdFakes.get(1);
            assertSame(loginFake, registry.adopted.get("mcp-a"));
            var statesSnapshot = List.copyOf(states);

            releaseFirst.countDown();
            var status = connecting.get(5, TimeUnit.SECONDS);
            assertTrue(status.isOK());
            assertEquals("MCP connected to 1 server(s)", status.getMessage());
            assertFalse(status.getMessage().contains("late boom"));
            assertEquals(statesSnapshot.size() + 1, states.size());
            assertEquals(List.of(true), states.subList(statesSnapshot.size(), states.size()));
            assertEquals(3, service.createdFakes.size());
            assertSame(loginFake, registry.adopted.get("mcp-a"));
            assertEquals(1, firstFake.disconnectCalls);
            assertSame(service.createdFakes.get(2), registry.adopted.get("mcp-b"));
        } finally {
            releaseFirst.countDown();
            executor.shutdownNow();
            service.disconnect();
        }
    }

    @Test
    public void givenToggleOffInsideFirstServerConnect_whenConnectRuns_thenSecondServerNeverCreatedAndFirstClosed()
            throws Exception {
        // GIVEN two enabled servers, and the user's toggle-off fires while the FIRST server is
        // still connecting (field repro "toggle off while servers are still connecting")
        givenMcpConfig(List.of(server("a"), server("b")), true);
        var service = newPreferenceService();
        var problems = new CopyOnWriteArrayList<String>();
        installProblemHandler(service, problems::add);
        var toggled = new AtomicBoolean();
        var fakesSeenAtToggle = new CopyOnWriteArrayList<Integer>();
        service.connectAction = () -> {
            fakesSeenAtToggle.add(service.createdFakes.size());
            if (toggled.compareAndSet(false, true)) service.toggle(false);
        };

        // WHEN the connect run starts and the toggle-off lands inside the first server's connect()
        var status = runJob(service::connect, "Connecting MCP servers").getResult();

        // THEN the run is discarded as stale: no error, no problem, nothing reported as connected
        assertTrue(status != null);
        assertTrue(status.getMessage(), status.isOK());
        assertEquals("connect skipped", status.getMessage());
        assertTrue("stale run reported a problem: " + problems, problems.isEmpty());
        assertEquals(List.of(false), preferenceStates);
        // THEN the first server's service is closed and the second one is never created
        assertTrue("toggle never fired from the connect callback", toggled.get());
        assertEquals("toggle must fire while only the first server is being connected", List.of(1), fakesSeenAtToggle);
        assertEquals(List.of("a"), service.createdFakes.stream().map(f -> f.configured.get(0).name()).toList());
        var first = service.createdFakes.get(0);
        assertEquals(1, first.connectCalls);
        assertEquals(1, first.disconnectCalls);
        // THEN exactly one connect round ran and only the toggle's own Off intent is persisted
        assertEquals(1, service.connectServersCalls.get());
        assertFalse(McpPreferenceInitializer.isMcpEnabled());
        assertEquals(1, service.enabledWrites.get());
    }

    @Test
    public void givenRetainedOutcome_whenNewerLoginReplacesStateBeforeConsumption_thenNoForeignErrorReported()
            throws Exception {
        givenMcpConfig(List.of(server("ctx"), server("docs")), true);
        var states = new CopyOnWriteArrayList<Boolean>();
        var registry = new RecordingToolService();
        var service = new LoginService(List.of(registry), states::add);
        service.failures.put("ctx", new RuntimeException("boom"));
        assertFalse(service.connectServers().isOK());
        assertEquals(2, service.createdFakes.size());

        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var calls = new AtomicInteger();
        service.outcomeConsumedHook = () -> {
            if (calls.getAndIncrement() == 1) {
                entered.countDown();
                awaitLatch(release);
            }
        };
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var connecting = executor.submit(service::connectServers);
            assertTrue("retained outcome did not reach consumption hook", entered.await(5, TimeUnit.SECONDS));
            service.login("ctx");
            service.login("docs");
            assertTrue(loginContext(service, "ctx") != null);
            assertTrue(loginContext(service, "docs") != null);
            assertEquals(2, service.loginTasks.size());
            states.clear();

            release.countDown();
            var status = connecting.get(5, TimeUnit.SECONDS);
            assertTrue(status.isOK());
            assertEquals("connect skipped", status.getMessage());
            assertFalse(status.getMessage().contains("boom"));
            assertFalse(status.getMessage().contains("MCP connected"));
            assertTrue("retained outcome notified: " + states, states.isEmpty());
            assertTrue(loginContext(service, "ctx") != null);
            assertTrue(loginContext(service, "docs") != null);
            assertEquals(2, service.createdFakes.size());
        } finally {
            release.countDown();
            executor.shutdownNow();
            service.disconnect();
        }
    }

    private static void awaitLatch(java.util.concurrent.CountDownLatch latch) {
        try {
            assertTrue("latch timeout", latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    private void savePreferences(McpPreferenceView view, List<McpServerConfig> servers) throws Exception {
        var field = McpPreferenceView.class.getDeclaredField("servers");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        var viewServers = (List<McpServerConfig>) field.get(view);
        viewServers.clear();
        viewServers.addAll(servers);
        assertTrue(view.performOk());
    }

    private static Object connectAttempt(McpConnectionService service, String name) throws Exception {
        var serversField = McpConnectionService.class.getDeclaredField("servers");
        serversField.setAccessible(true);
        var state = ((Map<?, ?>) serversField.get(service)).get(name);
        if (state == null) return null;
        var attemptField = state.getClass().getDeclaredField("connectAttempt");
        attemptField.setAccessible(true);
        return attemptField.get(state);
    }

    private static Object loginContext(McpConnectionService service, String name) throws Exception {
        var serversField = McpConnectionService.class.getDeclaredField("servers");
        serversField.setAccessible(true);
        var state = ((Map<?, ?>) serversField.get(service)).get(name);
        if (state == null) return null;
        var contextField = state.getClass().getDeclaredField("loginContext");
        contextField.setAccessible(true);
        return contextField.get(state);
    }

    private McpServerConfig server(String name) {
        return new McpServerConfig(name, McpServerConfig.McpTransportType.HTTP,
                "https://" + name + ".example.com/mcp", "", "", "", "", "", "");
    }

    static McpServerConfig secretServer(String name) {
        return new McpServerConfig(name, McpServerConfig.McpTransportType.HTTP,
                "https://" + name + ".example.com/mcp", "api-canary", "", "", "",
                "ENV=env-canary", "", Map.of("Authorization", "Bearer header-canary", "X-Key", "header-value"));
    }

    static McpServerConfig oauthSecretServer(String name) {
        return new McpServerConfig(name, McpServerConfig.McpTransportType.HTTP,
                "https://" + name + ".example.com/mcp", "api-canary", "", "", "",
                "ENV=env-canary", "", Map.of("X-Key", "header-value", "X-Bearer", "Bearer header-canary"));
    }

    static void installProblemHandler(McpConnectionService service, Consumer<String> handler) {
        try {
            var method = McpConnectionService.class.getMethod("setProblemHandler", Consumer.class);
            method.invoke(service, handler);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    static void assertRedacted(String text, String... secrets) {
        assertTrue(text != null && text.contains("[REDACTED]"));
        for (String secret : secrets) assertFalse(text.contains(secret));
    }

    static void assertThrowableRedacted(Throwable failure, String... secrets) {
        assertThrowableRedacted(failure, new java.util.IdentityHashMap<>(), secrets);
    }

    private static void assertThrowableRedacted(Throwable failure, java.util.IdentityHashMap<Throwable, Boolean> seen,
            String... secrets) {
        if (failure == null || seen.put(failure, Boolean.TRUE) != null) return;
        assertRedacted(failure.getMessage(), secrets);
        assertEquals(0, failure.getStackTrace().length);
        assertThrowableRedacted(failure.getCause(), seen, secrets);
        for (Throwable suppressed : failure.getSuppressed()) assertThrowableRedacted(suppressed, seen, secrets);
    }

    static Object stateField(McpConnectionService service, String server, String name) throws Exception {
        var serversField = McpConnectionService.class.getDeclaredField("servers");
        serversField.setAccessible(true);
        var state = ((Map<?, ?>) serversField.get(service)).get(server);
        assertTrue(state != null);
        var field = state.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(state);
    }

    static Object recordComponent(Object record, String name) throws Exception {
        var component = record.getClass().getDeclaredMethod(name);
        component.setAccessible(true);
        return component.invoke(record);
    }

    static void assertStatusRedacted(IStatus status, String... secrets) {
        assertRedacted(status.getMessage(), secrets);
        if (status.getException() != null) assertThrowableRedacted(status.getException(), secrets);
        for (IStatus child : status.getChildren()) assertStatusRedacted(child, secrets);
    }

    static boolean hasThrowable(IStatus status) {
        if (status.getException() != null) return true;
        for (IStatus child : status.getChildren()) if (hasThrowable(child)) return true;
        return false;
    }

    /**
     * Markerfamilien der Platform-Error-Logs. Das Platform-Log ist workspace-global und kennt keine
     * Testgrenze — fremde Eintraege liegen im selben Fenster, gezaehlt wird deshalb nur pro
     * Marker zulaessig, nie als Rohanzahl.
     * Marker sind die einzigen Produktionsmeldungen: McpConnectionService#connectFailure
     * ("failed to connect") und #loginFailure ("failed to login").
     * Regel: org.sterl.llmpeon.core/docs/mcp.md — genau ein Error-Log je Connect-/Login-Fehler.
     */
    static final String MCP_CONNECT_ERROR = "' failed to connect:";

    static String mcpConnectError(String server) {
        return "MCP server '" + server + MCP_CONNECT_ERROR;
    }

    static String mcpLoginError(String server) {
        return "MCP server '" + server + "' failed to login:";
    }

    /** Beide Phasen zusammen — fuer Fenster, in die unser Service gar kein Error-Log schreiben darf. */
    static String mcpAnyError(String server) {
        return "MCP server '" + server + "' failed to";
    }

    static final String REFRESH_JOB_NAME = "Refreshing MCP logins";

    /**
     * Alle Refresh-Timer, die der Job-Manager noch kennt (waiting/sleeping/running laut
     * IJobManager#find(null)). Der Timer eines Services laeuft nach dem naechsten Lauf 30 s
     * weiter, wenn niemand disconnect() aufruft, und feuert dann im Fenster eines anderen Tests.
     */
    static List<Job> pendingRefreshJobs() {
        var jobs = new ArrayList<Job>();
        for (var job : Job.getJobManager().find(null)) {
            if (REFRESH_JOB_NAME.equals(job.getName())) jobs.add(job);
        }
        return jobs;
    }

    static Job refreshJobOf(McpConnectionService service) {
        try {
            var field = McpConnectionService.class.getDeclaredField("refresh");
            field.setAccessible(true);
            return (Job) field.get(service);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static PlatformLogCapture capturePlatformLogs(McpConnectionService service) {
        return new PlatformLogCapture(service);
    }

    /**
     * Faengt Platform-Log-Eintraege samt plugin-Argument, Emittierer-Stack und Thread-Namen: der
     * fehlgeschlagene Connect/Refresh wird vom Job-Framework unter org.eclipse.core.runtime geloggt,
     * nie unter PeonConstants.PLUGIN_ID, und andere Tests schreiben in dasselbe Fenster. Gezaehlt
     * wird deshalb pro Marker (mcpConnectError/mcpLoginError/mcpAnyError), nie als Rohanzahl.
     * report() ist der Zeuge fuer einen roten Lauf — eine Zeile pro Eintrag, bis zu 16 Frames.
     */
    static final class PlatformLogCapture {
        /**
         * thread traegt den Job-Namen (Worker.run benennt den Thread erst nach pool.endJob zurueck),
         * frames den Emittierer — der Job-Rumpf ist beim Loggen des Job-Ergebnisses bereits
         * zurueckgekehrt, ein Job-Result-Log zeigt deshalb nur Job-Framework-Frames.
         */
        private record Entry(String plugin, IStatus status, String thread, List<String> frames) {}

        private static final int REPORT_ENTRY_CAP = 40;
        private static final int REPORT_FRAME_CAP = 16;

        /**
         * Frames, die den Emittierer nicht nennen: Log-API samt ihrer Implementierung
         * (org.eclipse.core.internal.runtime, Equinox-Logger), Job-Framework, JUL- und slf4j-Bridge
         * (org.sterl.llmpeon.parts.log.EclipseSlf4jLogger), Reflektion, Thread-Betrieb und unsere
         * eigene Capture-Lambda. Praefixe mit Punkt, damit java.lang.reflect.Method.invoke als Signal
         * "reflektiert aufgerufen" erhalten bleibt; java.lang.Thread steht ohne Punkt darin, weil ein
         * Klassen-Frame keinen Punkt traegt und sein getStackTrace-Frame sonst ueberlebt.
         */
        private static final List<String> PLUMBING_PREFIXES = List.of(
                "org.eclipse.core.runtime.",
                "org.eclipse.core.internal.runtime.",
                "org.eclipse.core.internal.jobs.",
                "org.eclipse.osgi.internal.log.",
                "org.eclipse.equinox.log.",
                "java.util.logging.",
                "org.slf4j.",
                "java.lang.Thread",
                "org.sterl.llmpeon.parts.log.",
                "jdk.internal.reflect.",
                "sun.reflect.",
                PlatformLogCapture.class.getName());

        private final McpConnectionService service;
        private final List<Entry> entries = new CopyOnWriteArrayList<>();
        private final org.eclipse.core.runtime.ILogListener listener = (status, plugin) -> entries
                .add(new Entry(plugin, status, Thread.currentThread().getName(), emitterFrames()));

        private PlatformLogCapture(McpConnectionService service) {
            this.service = service;
            org.eclipse.core.runtime.Platform.addLogListener(listener);
        }

        void remove() {
            org.eclipse.core.runtime.Platform.removeLogListener(listener);
        }

        void clear() {
            entries.clear();
        }

        List<IStatus> errors(String marker) {
            var found = new ArrayList<IStatus>();
            for (var entry : entries) if (matches(entry.status(), marker)) found.add(entry.status());
            return found;
        }

        int errorCount(String marker) {
            return errors(marker).size();
        }

        /** Genau der Error-Log-Eintrag des Markers — keiner und mehrere sind ein Fehler. */
        IStatus error(String marker) {
            var found = errors(marker);
            if (found.size() != 1) fail("expected exactly one platform error log for marker=" + marker
                    + System.lineSeparator() + report());
            return found.get(0);
        }

        /** Wartet bounded auf den Marker und zaehlt dann exakt — fremde Eintraege zaehlen nicht. */
        void awaitErrors(String marker, int expected) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (errorCount(marker) < expected && System.nanoTime() < deadline) Thread.sleep(10);
            assertEquals(report(), expected, errorCount(marker));
        }

        String report() {
            var pending = pendingRefreshJobs();
            var sb = new StringBuilder("platform-logs=").append(entries.size())
                    .append(" service=").append(id(service))
                    .append(" ownRefreshJob=").append(id(refreshJobOf(service)))
                    .append(" pendingRefreshJobs=").append(pending.size());
            for (var job : pending) sb.append(' ').append(id(job));
            for (var entry : entries.stream().limit(REPORT_ENTRY_CAP).toList()) {
                sb.append(System.lineSeparator()).append("plugin=").append(entry.plugin())
                        .append(" sev=").append(entry.status().getSeverity())
                        .append(" exception=").append(entry.status().getException() != null)
                        .append(" thread=").append(entry.thread())
                        .append(" | ").append(firstLine(entry.status().getMessage()));
                for (var frame : entry.frames()) sb.append(System.lineSeparator()).append("    ")
                        .append(frame);
            }
            if (entries.size() > REPORT_ENTRY_CAP) {
                sb.append(System.lineSeparator()).append("... +").append(entries.size() - REPORT_ENTRY_CAP)
                        .append(" weitere von ").append(entries.size());
            }
            return sb.toString();
        }

        private static boolean matches(IStatus status, String marker) {
            var message = status.getMessage();
            return status.getSeverity() == IStatus.ERROR && message != null && message.contains(marker);
        }

        private static List<String> emitterFrames() {
            var frames = new ArrayList<String>(REPORT_FRAME_CAP);
            for (var frame : Thread.currentThread().getStackTrace()) {
                var declaring = frame.getClassName();
                if (isPlumbing(declaring)) continue;
                frames.add(declaring + "." + frame.getMethodName() + ":" + frame.getLineNumber());
                if (frames.size() == REPORT_FRAME_CAP) break;
            }
            return List.copyOf(frames);
        }

        private static boolean isPlumbing(String className) {
            for (var prefix : PLUMBING_PREFIXES) if (className.startsWith(prefix)) return true;
            return false;
        }
    }

    private static String firstLine(String message) {
        if (message == null) return "<null>";
        var end = message.indexOf('\n');
        var line = end < 0 ? message : message.substring(0, end);
        return line.length() <= 160 ? line : line.substring(0, 160) + "...";
    }

    private static String id(Object value) {
        return value == null ? "none" : Integer.toHexString(System.identityHashCode(value));
    }

    /**
     * Cancelle alle noch geplanten oder laufenden Refresh-Timer und warte bounded auf ihren
     * Abschluss. Ein Timer, der den Test ueberlebt, feuert 30 s spaeter im Fenster eines anderen
     * Tests und schreibt dort ein zweites Platform-Error-Log. Lebt einer nach dem Cancel weiter,
     * bricht die Meldung mit der Job-Identitaet.
     */
    static void cancelPendingRefreshJobs() throws InterruptedException {
        var pending = pendingRefreshJobs();
        for (var job : pending) job.cancel();
        var survivors = new ArrayList<String>();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        for (var job : pending) {
            long remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
            // join(0, null) waitet unbegrenzt — niemals ein verbrauchtes Budget uebergeben
            boolean finished = remaining <= 0 ? job.getState() == Job.NONE : job.join(remaining, null);
            if (!finished) survivors.add(id(job) + "(state=" + job.getState() + ")");
        }
        assertTrue("refresh job survives cancel: " + survivors, survivors.isEmpty());
    }

    /**
     * Wartet auf done des konkreten Job-Objekts, nicht auf "irgendeinen Job mit diesem Namen": ein
     * Timer eines anderen Service erfuellt die Namensbedingung auch im Fenster dieses Tests. Das
     * Objekt kommt aus dem scheduled-Ereignis, das der Trigger ausloest.
     */
    static Job runJob(Runnable trigger, String name) throws Exception {
        var expected = new CompletableFuture<Job>();
        var done = new CompletableFuture<Job>();
        var listener = new org.eclipse.core.runtime.jobs.JobChangeAdapter() {
            @Override public void scheduled(org.eclipse.core.runtime.jobs.IJobChangeEvent event) {
                if (name.equals(event.getJob().getName())) expected.complete(event.getJob());
            }

            @Override public void done(org.eclipse.core.runtime.jobs.IJobChangeEvent event) {
                if (event.getJob() == expected.getNow(null)) done.complete(event.getJob());
            }
        };
        Job.getJobManager().addJobChangeListener(listener);
        try {
            trigger.run();
            return done.get(5, TimeUnit.SECONDS);
        } finally {
            Job.getJobManager().removeJobChangeListener(listener);
        }
    }

    private static class ThrowingRegistry extends ToolService {
        final Map<String, McpService> adopted = new HashMap<>();
        RuntimeException failure = new RuntimeException("adoption failed");

        ThrowingRegistry() { super(false); }

        @Override public void adoptMcpGroup(String group, McpService service) {
            adopted.put(group, service);
            throw failure;
        }

        @Override public void disconnectMcp(String group) { adopted.remove(group); }
    }

    /**
     * Recorder seam (tests 1–3): overrides connect()/disconnect() so no real connection is
     * opened. The registry list is empty — the recorder never references it.
     */
    private static class RecordingService extends McpConnectionService {
        int connectCount;
        int disconnectCount;
        List<McpServerConfig> lastConnectedServers;

        RecordingService() {
            super(List.of(), enabled -> {});
        }

        @Override
        public void connect() {
            connectCount++;
            lastConnectedServers = McpPreferenceInitializer.loadServers();
        }

        @Override
        public void disconnect() {
            disconnectCount++;
        }
    }

    /**
     * ADR-0069 seam (tests 4–10): only the createMcpService factory is swapped for canned
     * fakes — connectServers()/disconnect()/applyConfig() run the REAL flow.
     */
    private static class SeamRecordingService extends McpConnectionService {
        final List<FakeMcpService> createdFakes = new CopyOnWriteArrayList<>();
        RuntimeException nextConnectFailure;
        RuntimeException nextFactoryFailure;
        Runnable connectAction = () -> {};
        final Map<String, RuntimeException> failures = new HashMap<>();

        SeamRecordingService(List<ToolService> toolServices, java.util.function.Consumer<Boolean> onStateChange) {
            super(toolServices, onStateChange);
        }

        @Override
        public McpService createMcpService(List<McpServerConfig> servers) {
            if (nextFactoryFailure != null) throw nextFactoryFailure;
            var fake = new FakeMcpService(servers);
            fake.failure = failures.getOrDefault(servers.get(0).name(), nextConnectFailure);
            fake.connectAction = connectAction;
            createdFakes.add(fake);
            return fake;
        }
    }

    private static class LoginService extends SeamRecordingService {
        final BlockingQueue<Runnable> loginTasks = new LinkedBlockingQueue<>();
        final List<CompletableFuture<Void>> browserWrites = new CopyOnWriteArrayList<>();
        volatile String tokenValue = "login-token";
        volatile Runnable connectServerHook = () -> {};
        volatile Runnable outcomeConsumedHook = () -> {};

        LoginService(List<ToolService> toolServices, Consumer<Boolean> states) {
            super(toolServices, states);
        }

        @Override protected void beforeConnectServer(String name) {
            connectServerHook.run();
        }

        @Override protected void beforeOutcomeConsumed(String name) {
            outcomeConsumedHook.run();
        }

        @Override protected Consumer<String> loginBrowser() {
            return url -> browserWrites.add(CompletableFuture.runAsync(() -> {
                try (var socket = new Socket("127.0.0.1", URI.create(url).getPort())) {
                    var request = "GET /?state=state&code=code HTTP/1.1\r\nHost: localhost\r\n\r\n";
                    socket.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
                    socket.getOutputStream().flush();
                } catch (Exception failure) {
                    throw new RuntimeException(failure);
                }
            }));
        }

        @Override protected McpLoginJob createLoginJob(McpOAuthLogins logins, Consumer<String> browser) {
            return new McpLoginJob(new McpLoginJob.LoginFlow() {
                @Override public McpOAuthLogins.Start start(String server, String redirect) {
                    return new McpOAuthLogins.Start("state", redirect, redirect);
                }

                @Override public void complete(String server, String state, String callback) {
                    LoginService.this.saveToken(server, new McpToken(tokenValue, tokenValue + "-refresh",
                            Instant.now().plusSeconds(3600), "client", "secret"));
                }
            }, browser);
        }

        @Override protected void scheduleLogin(Supplier<IStatus> task) {
            loginTasks.add(() -> task.get());
        }

        Runnable nextLogin() throws InterruptedException {
            var task = loginTasks.poll(5, TimeUnit.SECONDS);
            assertTrue("login task was not scheduled", task != null);
            return task;
        }

        void awaitBrowserWrites() throws Exception {
            for (var write : List.copyOf(browserWrites)) write.get(5, TimeUnit.SECONDS);
        }
    }

    private static class PreferenceService extends SeamRecordingService {
        final AtomicInteger connectServersCalls = new AtomicInteger();
        final AtomicInteger enabledWrites = new AtomicInteger();
        final AtomicInteger disconnects = new AtomicInteger();

        PreferenceService(java.util.function.Consumer<Boolean> states) {
            super(List.of(), states);
        }

        @Override
        public void disconnect() {
            disconnects.incrementAndGet();
            super.disconnect();
        }

        @Override
        protected void setMcpEnabledPreference(boolean enabled) {
            enabledWrites.incrementAndGet();
            super.setMcpEnabledPreference(enabled);
        }

        @Override
        public IStatus connectServers() {
            connectServersCalls.incrementAndGet();
            return super.connectServers();
        }
    }

    /** Canned McpService: no real transport, counts connect/disconnect, keeps the config. */
    private static class FakeMcpService extends McpService {
        final List<McpServerConfig> configured;
        RuntimeException failure;
        Runnable connectAction = () -> {};
        int connectCalls;
        int disconnectCalls;

        FakeMcpService(List<McpServerConfig> configured) {
            super(configured);
            this.configured = configured;
        }

        @Override
        public void connect() {
            connectCalls++;
            connectAction.run();
            if (failure != null) throw failure;
        }

        @Override
        public void disconnect() {
            disconnectCalls++;
        }
    }

    /**
     * Recorder registry: captures the adopted service per group and the no-arg disconnect
     * (the user MCP path), so no real MCP connection is opened.
     */
    private static class RecordingToolService extends ToolService {
        final Map<String, McpService> adopted = new HashMap<>();
        boolean disconnected;

        RecordingToolService() {
            super(false);
        }

        @Override
        public void adoptMcpGroup(String group, McpService service) {
            adopted.put(group, service);
        }

        @Override
        public void disconnectMcp(String group) {
            adopted.remove(group);
            disconnected = true;
        }
    }
}
