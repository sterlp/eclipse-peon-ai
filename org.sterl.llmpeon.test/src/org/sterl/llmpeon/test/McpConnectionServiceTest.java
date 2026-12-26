package org.sterl.llmpeon.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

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
import org.sterl.llmpeon.parts.PeonConstants;
import org.sterl.llmpeon.parts.config.McpConnectionService;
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
    public void setUp() {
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
        service.connectServers();
        assertEquals(2, service.createdFakes.size());
        assertEquals(1, broken.connectCalls);
        assertEquals(1, broken.disconnectCalls);
        assertEquals(0, docs.disconnectCalls);
        assertEquals(List.of(true, true), states);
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
        var status = service.connectServers();
        assertFalse(status.isOK());
        assertTrue(status.getMessage().contains("boom"));
        assertEquals(1, service.createdFakes.size());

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
        var status = service.connectServers();

        // THEN no new fake is created and the original failure remains visible
        assertEquals(1, service.createdFakes.size());
        assertFalse(status.isOK());
        assertTrue(status.getMessage().contains("boom"));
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
        var registry = new RemovingRegistry();
        var service = new SeamRecordingService(List.of(registry), state -> {}) {
            @Override public void connect() { connectServers(); }
        };
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var connecting = executor.submit(service::connectServers);
            assertTrue("registry adoption did not start", registry.entered.await(5, TimeUnit.SECONDS));

            var changed = new McpServerConfig("ctx", McpServerConfig.McpTransportType.HTTP,
                    "https://ctx-new.example.com/mcp", "", "", "", "", "", "");
            givenMcpConfig(List.of(changed), true);
            service.applyConfig();
            var newer = service.createdFakes.get(1);
            assertSame(newer, registry.adopted.get("mcp-ctx"));

            registry.release.countDown();
            connecting.get(5, TimeUnit.SECONDS);

            assertSame(newer, registry.adopted.get("mcp-ctx"));
        } finally {
            registry.release.countDown();
            executor.shutdownNow();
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

    private McpServerConfig server(String name) {
        return new McpServerConfig(name, McpServerConfig.McpTransportType.HTTP,
                "https://" + name + ".example.com/mcp", "", "", "", "", "", "");
    }

    private static class RemovingRegistry extends ToolService {
        final Map<String, McpService> adopted = new java.util.concurrent.ConcurrentHashMap<>();
        final java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        final AtomicInteger adoptions = new AtomicInteger();

        RemovingRegistry() { super(false); }

        @Override public void adoptMcpGroup(String group, McpService service) {
            adopted.put(group, service);
            if (adoptions.getAndIncrement() == 0) {
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("registry release timeout");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
            }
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
        Runnable connectAction = () -> {};
        final Map<String, RuntimeException> failures = new HashMap<>();

        SeamRecordingService(List<ToolService> toolServices, java.util.function.Consumer<Boolean> onStateChange) {
            super(toolServices, onStateChange);
        }

        @Override
        public McpService createMcpService(List<McpServerConfig> servers) {
            var fake = new FakeMcpService(servers);
            fake.failure = failures.getOrDefault(servers.get(0).name(), nextConnectFailure);
            fake.connectAction = connectAction;
            createdFakes.add(fake);
            return fake;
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
            disconnected = true;
        }
    }
}
