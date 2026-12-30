package org.sterl.llmpeon.parts.config;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.MultiStatus;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.swt.program.Program;
import org.sterl.llmpeon.mcp.CodegraphServerFactory;
import org.sterl.llmpeon.mcp.McpServerConfig;
import org.sterl.llmpeon.mcp.McpService;
import org.sterl.llmpeon.mcp.oauth.InMemoryMcpTokenStore;
import org.sterl.llmpeon.mcp.oauth.McpOAuthLogins;
import org.sterl.llmpeon.mcp.oauth.McpToken;
import org.sterl.llmpeon.mcp.oauth.McpTokenStore;
import org.sterl.llmpeon.mcp.oauth.OAuthProbe;
import org.sterl.llmpeon.parts.PeonConstants;
import org.sterl.llmpeon.tool.ToolService;

public class McpConnectionService {
    private final List<ToolService> toolServices;
    private final Consumer<Boolean> onStateChange;
    private final ReentrantLock preferenceWriteLock = new ReentrantLock();
    private final ReentrantLock transitionLock = new ReentrantLock();
    private final Map<String, ServerState> servers = new HashMap<>();
    private final Set<String> asked = new HashSet<>();
    private McpApplied lastApplied;
    private long generation;
    private long refreshGeneration = -1;
    private final ThreadLocal<Long> connectGeneration = new ThreadLocal<>();
    private final ThreadLocal<Long> transitionDisconnect = new ThreadLocal<>();
    private final ThreadLocal<Cleanup> transitionCleanup = new ThreadLocal<>();
    private final ThreadLocal<Long> transitionConnect = new ThreadLocal<>();
    private final ThreadLocal<LoginContext> loginState = new ThreadLocal<>();
    private final ThreadLocal<RefreshContext> refreshState = new ThreadLocal<>();
    private final ThreadLocal<Boolean> ownSave = new ThreadLocal<>();
    private final ThreadLocal<CleanupOwner> cleanupOwner = new ThreadLocal<>();
    private volatile LoginPrompter prompter = (name, answer) -> answer.accept(false);
    private volatile Consumer<String> problemHandler = message -> {};
    private final Job refresh = Job.create("Refreshing MCP logins", monitor -> {
        long expectedGeneration = locked(() -> refreshGeneration);
        if (expectedGeneration < 0) return skipped();
        IStatus status = refreshTokens(expectedGeneration);
        if (!monitor.isCanceled()) scheduleRefresh(expectedGeneration);
        return status;
    });

    private <T> T locked(Supplier<T> body) {
        transitionLock.lock();
        try {
            return body.get();
        } finally {
            transitionLock.unlock();
        }
    }

    private void locked(Runnable body) {
        transitionLock.lock();
        try {
            body.run();
        } finally {
            transitionLock.unlock();
        }
    }

    private List<LoginCleanup> invalidateLocked() {
        generation++;
        List<LoginCleanup> cleanup = new ArrayList<>();
        for (var state : servers.values()) {
            var context = state.loginContext;
            if (context != null) {
                state.loginContext = null;
                var job = state.loginJob != null ? state.loginJob : context.job;
                state.loginJob = null;
                cleanup.add(new LoginCleanup(job, context));
            }
            state.connectAttempt = null;
            state.refreshAttempt = null;
        }
        return cleanup;
    }

    private boolean isCurrentLocked(McpApplied applied, long expectedGeneration) {
        return generation == expectedGeneration && applied != null && applied.enabled() && applied.equals(lastApplied);
    }

    private boolean isCurrentLocked(ServerState state, long expectedGeneration, McpApplied applied) {
        return isCurrentLocked(applied, expectedGeneration)
                && servers.get(state.config.name()) == state
                && containsConfig(applied, state.config);
    }

    private boolean isCurrentLocked(LoginContext context) {
        return isCurrentLocked(context.state, context.generation, context.applied);
    }

    private boolean isLoginOwnerLocked(LoginContext context) {
        return context.state.loginContext == context && isCurrentLocked(context);
    }

    private boolean isConnectOwnerLocked(ConnectAttempt attempt) {
        return attempt.state.connectAttempt == attempt
                && isCurrentLocked(attempt.state, attempt.generation, attempt.applied)
                && (attempt.loginOwner == null || attempt.state.loginContext == attempt.loginOwner);
    }

    private boolean isRefreshOwnerLocked(RefreshAttempt attempt) {
        return attempt.state.refreshAttempt == attempt
                && isCurrentLocked(attempt.state, attempt.generation, attempt.applied)
                && attempt.state.loginContext == null
                && attempt.state.connectAttempt == null
                && attempt.state.service != null;
    }

    private static boolean containsConfig(McpApplied applied, McpServerConfig config) {
        return applied != null && applied.servers().stream()
                .anyMatch(candidate -> candidate.name().equals(config.name()) && candidate.equals(config));
    }

    private boolean connectedLocked() {
        return servers.values().stream().anyMatch(state -> state.service != null);
    }

    private Boolean notifyConnectionStateLocked(long expectedGeneration) {
        if (generation != expectedGeneration) return null;
        boolean connected = connectedLocked();
        onStateChange.accept(connected);
        return connected;
    }

    private Boolean notifyConnectionState(long expectedGeneration) {
        return locked(() -> notifyConnectionStateLocked(expectedGeneration));
    }

    private void emitFalseLocked() {
        onStateChange.accept(false);
    }

    public void setLoginPrompter(LoginPrompter prompter) {
        locked(() -> this.prompter = prompter);
    }

    public void setProblemHandler(Consumer<String> problemHandler) {
        this.problemHandler = problemHandler == null ? message -> {} : problemHandler;
    }

    public boolean loginRequired(String name) {
        return locked(() -> {
            var state = servers.get(name);
            return state != null && state.loginRequired;
        });
    }

    protected McpOAuthLogins createOAuthLogins(McpServerConfig config, McpTokenStore tokens) {
        return new McpOAuthLogins(name -> config, tokens, Clock.systemUTC());
    }

    protected Consumer<String> loginBrowser() {
        return url -> {
            if (!Program.launch(url)) throw new IllegalStateException("Cannot open login browser");
        };
    }

    protected McpLoginJob createLoginJob(McpOAuthLogins logins, Consumer<String> browser) {
        return new McpLoginJob(logins, browser);
    }

    protected void beforeConnectServer(String name) {}

    protected void beforeOutcomeConsumed(String name) {}

    protected void beforeRefreshReconnect(String name) {}

    protected void beforeLoginJobClose(McpLoginJob job) {}

    protected void performLogin(String name) throws Exception {
        var context = loginState.get();
        if (context == null) return;
        final McpLoginJob job = createLoginJob(context.logins, loginBrowser());
        boolean current = locked(() -> {
            if (!isLoginOwnerLocked(context)) return false;
            context.job = job;
            context.state.loginJob = job;
            return true;
        });
        if (!current) {
            job.close();
            return;
        }
        try (job) {
            job.login(name);
        }
    }

    protected void saveToken(String name, McpToken token) {
        var context = loginState.get();
        if (context != null) context.tokenStore.save(name, token, "saved");
    }

    protected void scheduleLogin(Supplier<IStatus> task) {
        Job.create("MCP browser login", monitor -> {
            return task.get();
        }).schedule();
    }

    private void scheduleRefreshLocked(long expectedGeneration) {
        if (generation != expectedGeneration) return;
        refreshGeneration = expectedGeneration;
        refresh.schedule(30000);
    }

    private void scheduleRefresh(long expectedGeneration) {
        locked(() -> scheduleRefreshLocked(expectedGeneration));
    }

    public McpConnectionService(List<ToolService> toolServices, Consumer<Boolean> onStateChange) {
        this.toolServices = List.copyOf(toolServices);
        this.onStateChange = onStateChange;
        prompter = new SwtLoginPrompter();
        McpPreferenceView.setConnectionService(this);
    }

    private McpApplied desiredState() {
        return desiredState(McpPreferenceInitializer.isMcpEnabled());
    }

    private McpApplied desiredState(boolean enabled) {
        return new McpApplied(McpPreferenceInitializer.loadServers(), enabled);
    }

    private record McpApplied(List<McpServerConfig> servers, boolean rawEnabled) {
        boolean enabled() {
            return !servers.isEmpty() && rawEnabled;
        }

        boolean emptyIntentOn() {
            return servers.isEmpty() && rawEnabled;
        }

        McpApplied normalized() {
            return emptyIntentOn() ? new McpApplied(servers, false) : this;
        }
    }

    private record ConnectSnapshot(long generation, McpApplied applied,
            Map<String, ConnectBaseline> baselines) {}

    private record ConnectBaseline(ServerState state, McpService service, ServerError error) {}

    private record ServerError(String message, Throwable failure) {}

    private static class ServerState {
        final McpServerConfig config;
        McpService service;
        McpLoginJob loginJob;
        ServerError error;
        boolean loginRequired;
        long waitingGeneration = -1;
        LoginContext loginContext;
        ConnectAttempt connectAttempt;
        ConnectAttempt terminalAttempt;
        RefreshAttempt refreshAttempt;
        final InMemoryMcpTokenStore tokens = new InMemoryMcpTokenStore();

        ServerState(McpServerConfig config) {
            this.config = config;
        }
    }

    private static final class ConnectAttempt {
        final ServerState state;
        final long generation;
        final McpApplied applied;
        final LoginContext loginOwner;

        ConnectAttempt(ServerState state, long generation, McpApplied applied, LoginContext loginOwner) {
            this.state = state;
            this.generation = generation;
            this.applied = applied;
            this.loginOwner = loginOwner;
        }
    }

    private sealed interface ConnectOutcome
            permits ConnectResult, RetainedOutcome, StaleOutcome, IgnoredOutcome, CallStaleOutcome {}

    private record ConnectResult(ConnectAttempt attempt, ServerState state, ServerError errorToken,
            McpService serviceToken, String message, boolean connected) implements ConnectOutcome {}

    private record ConnectConsumption(IStatus error, boolean connected, boolean skipped) {}

    private record RetainedOutcome(ServerState state, ServerError retainedError,
            McpService retainedService) implements ConnectOutcome {}

    private record StaleOutcome(ConnectAttempt attempt) implements ConnectOutcome {}

    private record IgnoredOutcome() implements ConnectOutcome {}

    private record CallStaleOutcome() implements ConnectOutcome {}

    private record ConnectFailure(String error, boolean loginRequired, Throwable failure) {}

    private static final class RefreshAttempt {
        final ServerState state;
        final long generation;
        final McpApplied applied;

        RefreshAttempt(ServerState state, long generation, McpApplied applied) {
            this.state = state;
            this.generation = generation;
            this.applied = applied;
        }
    }

    private record RefreshContext(List<RefreshAttempt> attempts) {}

    private final class LoginContext {
        final ServerState state;
        final long generation;
        final McpApplied applied;
        final LoginTokenStore tokenStore;
        final McpOAuthLogins logins;
        final AtomicBoolean loginsClosed = new AtomicBoolean();
        McpLoginJob job;

        LoginContext(ServerState state, long generation, McpApplied applied) {
            this.state = state;
            this.generation = generation;
            this.applied = applied;
            this.tokenStore = new LoginTokenStore(this, state.tokens);
            this.logins = createOAuthLogins(state.config, tokenStore);
        }

        void closeLogins() {
            if (loginsClosed.compareAndSet(false, true)) logins.close();
        }
    }

    private final class LoginTokenStore implements McpTokenStore {
        private final LoginContext context;
        private final McpTokenStore delegate;

        LoginTokenStore(LoginContext context, McpTokenStore delegate) {
            this.context = context;
            this.delegate = delegate;
        }

        @Override public Optional<McpToken> find(String name) {
            return delegate.find(name);
        }

        @Override public Map<String, McpToken> all() {
            return delegate.all();
        }

        @Override public void save(String name, McpToken token, String action) {
            locked(() -> {
                if (isLoginOwnerLocked(context)) delegate.save(name, token, action);
            });
        }

        @Override public void delete(String name) {
            locked(() -> {
                if (isLoginOwnerLocked(context)) delegate.delete(name);
            });
        }
    }

    private final class RefreshTokenStore implements McpTokenStore {
        private final RefreshAttempt attempt;
        private final McpTokenStore delegate;

        RefreshTokenStore(RefreshAttempt attempt, McpTokenStore delegate) {
            this.attempt = attempt;
            this.delegate = delegate;
        }

        @Override public Optional<McpToken> find(String name) {
            return delegate.find(name);
        }

        @Override public Map<String, McpToken> all() {
            return delegate.all();
        }

        @Override public void save(String name, McpToken token, String action) {
            locked(() -> {
                if (isRefreshOwnerLocked(attempt)) delegate.save(name, token, action);
            });
        }

        @Override public void delete(String name) {
            locked(() -> {
                if (isRefreshOwnerLocked(attempt)) delegate.delete(name);
            });
        }
    }

    private record LoginCleanup(McpLoginJob loginJob, LoginContext context) {}

    private record Detached(McpLoginJob loginJob, LoginContext context, McpService service) {}

    private static final class Cleanup {
        final List<LoginCleanup> loginCleanup = new ArrayList<>();
        final List<Detached> detached = new ArrayList<>();
        boolean closed;
    }

    private static final class CleanupOwner {
        final Cleanup cleanup;
        int depth = 1;

        CleanupOwner(Cleanup cleanup) { this.cleanup = cleanup; }
    }

    private Cleanup beginCleanup() {
        var owner = cleanupOwner.get();
        if (owner != null) {
            owner.depth++;
            return owner.cleanup;
        }
        var cleanup = new Cleanup();
        cleanupOwner.set(new CleanupOwner(cleanup));
        return cleanup;
    }

    private void endCleanup(Cleanup cleanup) {
        var owner = cleanupOwner.get();
        if (owner == null || owner.cleanup != cleanup) {
            throw new IllegalStateException("cleanup owner mismatch");
        }
        if (--owner.depth > 0) return;
        cleanupOwner.remove();
        closeCleanup(cleanup);
    }

    private void closeCleanup(Cleanup cleanup) {
        if (cleanup == null || cleanup.closed) return;
        cleanup.closed = true;
        Set<McpLoginJob> jobs = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        Set<LoginContext> contexts = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        Set<McpService> services = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (var item : cleanup.loginCleanup) {
            if (item.loginJob != null) jobs.add(item.loginJob);
            if (item.context != null) {
                contexts.add(item.context);
                if (item.loginJob == null && item.context.job != null) jobs.add(item.context.job);
            }
        }
        for (var item : cleanup.detached) {
            if (item.loginJob != null) jobs.add(item.loginJob);
            if (item.context != null) {
                contexts.add(item.context);
                if (item.loginJob == null && item.context.job != null) jobs.add(item.context.job);
            }
            if (item.service != null) services.add(item.service);
        }
        for (var job : jobs) {
            try {
                beforeLoginJobClose(job);
                job.close();
            } catch (RuntimeException ignored) {}
        }
        for (var context : contexts) context.closeLogins();
        for (var service : services) closeService(service);
    }

    private void persistRawIntent(boolean enabled) {
        if (McpPreferenceInitializer.isMcpEnabled() != enabled) setMcpEnabledPreference(enabled);
    }

    protected void setMcpEnabledPreference(boolean enabled) {
        McpPreferenceInitializer.setMcpEnabled(enabled);
    }

    public void saveMcpPreferences(Runnable saveAction) {
        preferenceWriteLock.lock();
        var cleanup = beginCleanup();
        try {
            ownSave.set(Boolean.TRUE);
            try {
                saveAction.run();
            } finally {
                ownSave.remove();
            }
            mcpPreferencesSavedLocked(cleanup);
        } finally {
            preferenceWriteLock.unlock();
            endCleanup(cleanup);
        }
    }

    public void applyConfig() {
        if (Boolean.TRUE.equals(ownSave.get())) return;
        preferenceWriteLock.lock();
        var cleanup = beginCleanup();
        try {
            var stored = desiredState();
            boolean persistOff = stored.emptyIntentOn();
            var desired = stored.normalized();
            long appliedGeneration;
            transitionLock.lock();
            try {
                if (desired.equals(lastApplied) && !persistOff) return;
                cleanup.loginCleanup.addAll(invalidateLocked());
                resetChangedServers(lastApplied, desired);
                lastApplied = desired;
                appliedGeneration = generation;
            } finally {
                transitionLock.unlock();
            }
            applyAfterPreferenceWrite(desired, appliedGeneration, cleanup,
                    () -> { if (persistOff) persistRawIntent(false); });
        } finally {
            preferenceWriteLock.unlock();
            endCleanup(cleanup);
        }
    }

    private void resetChangedServers(McpApplied previous, McpApplied desired) {
        Set<String> changed = new HashSet<>();
        if (previous != null) {
            for (var old : previous.servers()) {
                if (!containsConfig(desired, old)) changed.add(old.name());
            }
        }
        for (var state : new ArrayList<>(servers.values())) {
            if (!containsConfig(desired, state.config)) changed.add(state.config.name());
        }
        for (var name : changed) {
            asked.remove(name);
            var state = servers.get(name);
            if (state != null) resetServerState(state);
        }
    }

    private void resetServerState(ServerState state) {
        asked.remove(state.config.name());
        state.error = null;
        state.loginRequired = false;
        state.waitingGeneration = -1;
        state.tokens.delete(state.config.name());
    }

    public void toggle(boolean enabled) {
        preferenceWriteLock.lock();
        var cleanup = beginCleanup();
        try {
            var stored = desiredState(enabled);
            boolean persistOff = stored.emptyIntentOn();
            var desired = stored.normalized();
            long toggleGeneration = -1;
            boolean unchanged = false;
            transitionLock.lock();
            try {
                unchanged = desired.equals(lastApplied) && !persistOff;
                if (!unchanged) {
                    cleanup.loginCleanup.addAll(invalidateLocked());
                    resetChangedServers(lastApplied, desired);
                    lastApplied = desired;
                    toggleGeneration = generation;
                }
            } finally {
                transitionLock.unlock();
            }
            if (unchanged) {
                persistRawIntent(desired.rawEnabled());
            } else {
                applyAfterPreferenceWrite(desired, toggleGeneration, cleanup,
                        () -> persistRawIntent(desired.rawEnabled()));
            }
        } finally {
            preferenceWriteLock.unlock();
            endCleanup(cleanup);
        }
    }

    public void mcpPreferencesSaved() {
        preferenceWriteLock.lock();
        var cleanup = beginCleanup();
        try {
            mcpPreferencesSavedLocked(cleanup);
        } finally {
            preferenceWriteLock.unlock();
            endCleanup(cleanup);
        }
    }

    private void mcpPreferencesSavedLocked(Cleanup cleanup) {
        var stored = desiredState();
        boolean persistOff = stored.emptyIntentOn();
        var desired = stored.normalized();
        long savedGeneration;
        transitionLock.lock();
        try {
            cleanup.loginCleanup.addAll(invalidateLocked());
            resetChangedServers(lastApplied, desired);
            lastApplied = desired;
            savedGeneration = generation;
            for (var state : servers.values()) {
                if (state.service == null && containsConfig(desired, state.config)) {
                    asked.remove(state.config.name());
                    state.error = null;
                    state.loginRequired = false;
                    state.waitingGeneration = -1;
                }
            }
        } finally {
            transitionLock.unlock();
        }
        applyAfterPreferenceWrite(desired, savedGeneration, cleanup,
                () -> { if (persistOff) persistRawIntent(false); });
    }

    private void applyAfterPreferenceWrite(McpApplied desired, long expectedGeneration, Cleanup cleanup,
            Runnable preferenceWrite) {
        try {
            preferenceWrite.run();
        } finally {
            applyState(desired, expectedGeneration, cleanup);
        }
    }

    private void applyState(McpApplied desired, long expectedGeneration, Cleanup cleanup) {
        if (!desired.enabled()) {
            disconnectForTransition(expectedGeneration, cleanup);
            return;
        }
        transitionLock.lock();
        try {
            if (generation != expectedGeneration || !desired.equals(lastApplied)) return;
            for (var entry : new ArrayList<>(servers.entrySet())) {
                var state = entry.getValue();
                if (!containsConfig(desired, state.config)) {
                    var detached = detachLocked(entry.getKey(), state);
                    if (detached != null) cleanup.detached.add(detached);
                }
            }
            if (connectedLocked()) {
                scheduleRefreshLocked(expectedGeneration);
            } else {
                refreshGeneration = -1;
                refresh.cancel();
            }
        } finally {
            transitionLock.unlock();
        }
        connectForTransition(expectedGeneration);
    }

    private void connectForTransition(long expectedGeneration) {
        transitionConnect.set(expectedGeneration);
        try {
            connect();
        } finally {
            transitionConnect.remove();
        }
    }

    public void connect() {
        ConnectSnapshot snapshot = connectSnapshot(transitionConnect.get());
        if (snapshot == null) return;
        Job.create("Connecting MCP servers", monitor -> {
            connectGeneration.set(snapshot.generation());
            try {
                return connectServers();
            } finally {
                connectGeneration.remove();
            }
        }).schedule();
    }

    public IStatus connectServers() {
        Long expectedGeneration = connectGeneration.get();
        if (expectedGeneration == null) expectedGeneration = transitionConnect.get();
        return connectServers(expectedGeneration);
    }

    private IStatus connectServers(Long expectedGeneration) {
        ConnectSnapshot snapshot = connectSnapshot(expectedGeneration);
        if (snapshot == null) return skipped();
        return connectServers(snapshot);
    }

    private ConnectSnapshot connectSnapshot(Long expectedGeneration) {
        preferenceWriteLock.lock();
        try {
            var stored = desiredState().normalized();
            transitionLock.lock();
            try {
                if (expectedGeneration != null && generation != expectedGeneration) return null;
                McpApplied applied = lastApplied;
                if (applied == null) {
                    if (!stored.enabled()) return null;
                    generation++;
                    lastApplied = stored;
                    applied = stored;
                }
                if (!stored.enabled() || !applied.enabled() || !stored.equals(applied)) return null;
                Map<String, ConnectBaseline> baselines = new LinkedHashMap<>();
                for (var config : applied.servers()) {
                    if (CodegraphServerFactory.NAME.equals(config.name())) continue;
                    var state = servers.get(config.name());
                    baselines.put(config.name(), new ConnectBaseline(state,
                            state == null ? null : state.service, state == null ? null : state.error));
                }
                return new ConnectSnapshot(generation, applied, baselines);
            } finally {
                transitionLock.unlock();
            }
        } finally {
            preferenceWriteLock.unlock();
        }
    }

    private IStatus connectServers(ConnectSnapshot snapshot) {
        long expectedGeneration = snapshot.generation();
        McpApplied applied = snapshot.applied();
        var configured = applied.servers().stream()
                .filter(server -> !CodegraphServerFactory.NAME.equals(server.name())).toList();
        var problems = new ArrayList<IStatus>();
        int connectedCount = 0;
        boolean skippedServer = false;
        for (var config : configured) {
            ConnectOutcome outcome = connectServer(config, expectedGeneration, applied, null,
                    snapshot.baselines().get(config.name()));
            beforeOutcomeConsumed(config.name());
            if (outcome instanceof CallStaleOutcome) return skipped();
            transitionLock.lock();
            try {
                if (!isCurrentLocked(applied, expectedGeneration)) return skipped();
                var consumption = consumeConnectOutcomeLocked(config.name(), outcome, null);
                if (consumption.error() != null) problems.add(consumption.error());
                if (consumption.connected()) connectedCount++;
                if (consumption.skipped()) skippedServer = true;
            } finally {
                transitionLock.unlock();
            }
        }

        List<ServerState> states = locked(() -> List.copyOf(servers.values()));
        for (var state : states) {
            transitionLock.lock();
            try {
                if (!isCurrentLocked(state, expectedGeneration, applied)) return skipped();
                boolean prompt = state.loginRequired && asked.add(state.config.name());
                if (!prompt) continue;
                state.waitingGeneration = expectedGeneration;
                var currentPrompter = prompter;
                notifyConnectionStateLocked(expectedGeneration);
                currentPrompter.ask(state.config.name(),
                        accepted -> loginAnswer(state, expectedGeneration, applied, accepted));
            } finally {
                transitionLock.unlock();
            }
        }
        transitionLock.lock();
        try {
            if (!isCurrentLocked(applied, expectedGeneration)) return skipped();
            if (!problems.isEmpty()) {
                return multiStatus(problems);
            }
            if (connectedCount > 0) {
                return PeonConstants.okStatus("MCP connected to " + connectedCount + " server(s)");
            }
            if (skippedServer) return skipped();
            return PeonConstants.okStatus("MCP disconnected (no servers configured)");
        } finally {
            transitionLock.unlock();
        }
    }

    private IStatus multiStatus(List<IStatus> problems) {
        return new MultiStatus(PeonConstants.PLUGIN_ID, 0, problems.toArray(IStatus[]::new),
                String.join("; ", problems.stream().map(IStatus::getMessage).toList()), null);
    }

    private IStatus connectErrorStatus(ConnectResult result) {
        problemHandler.accept(result.message());
        return new Status(IStatus.ERROR, PeonConstants.PLUGIN_ID, result.message(), result.errorToken().failure());
    }

    private ConnectConsumption consumeConnectOutcomeLocked(String name, ConnectOutcome outcome, LoginContext owner) {
        if (outcome instanceof ConnectResult result) {
            if (!isTerminalResultCurrentLocked(name, result, owner)) {
                return new ConnectConsumption(null, false, true);
            }
            if (result.message() != null) {
                return new ConnectConsumption(connectErrorStatus(result), false, false);
            }
            return new ConnectConsumption(null, result.connected(), false);
        }
        if (outcome instanceof RetainedOutcome retained) {
            if (!isRetainedOutcomeCurrentLocked(name, retained)) {
                return new ConnectConsumption(null, false, true);
            }
            if (retained.retainedService() != null) {
                return new ConnectConsumption(null, true, false);
            }
            return new ConnectConsumption(null, false, true);
        }
        return new ConnectConsumption(null, false, true);
    }

    private boolean isTerminalResultCurrentLocked(String name, ConnectResult result, LoginContext owner) {
        var state = result.state();
        if (servers.get(name) != state || state.connectAttempt != null
                || state.terminalAttempt != result.attempt()) return false;
        if (owner == null) {
            if (state.loginContext != null) return false;
        } else if (state.loginContext != owner || result.attempt().loginOwner != owner) {
            return false;
        }
        if (result.message() != null) return state.error == result.errorToken();
        if (result.connected()) return state.service == result.serviceToken();
        return true;
    }

    private boolean isRetainedOutcomeCurrentLocked(String name, RetainedOutcome outcome) {
        var state = outcome.state();
        if (servers.get(name) != state || state.connectAttempt != null || state.loginContext != null) return false;
        if (outcome.retainedError() != null) return state.error == outcome.retainedError();
        if (outcome.retainedService() != null) return state.service == outcome.retainedService();
        return false;
    }

    private IStatus skipped() {
        return PeonConstants.okStatus("connect skipped");
    }

    protected String diagnose(McpServerConfig config) {
        return new OAuthProbe().diagnose(config);
    }


    private ConnectOutcome connectServer(McpServerConfig config, long expectedGeneration, McpApplied applied,
            LoginContext owner, ConnectBaseline baseline) {
        beforeConnectServer(config.name());
        ConnectAttempt attempt = null;
        transitionLock.lock();
        try {
            if (!isCurrentLocked(applied, expectedGeneration)) return new CallStaleOutcome();
            ServerState state = servers.get(config.name());
            if (state != null && !state.config.equals(config)) return new CallStaleOutcome();
            if (state == null) {
                state = new ServerState(config);
                servers.put(config.name(), state);
            } else {
                if (owner == null ? state.loginContext != null : state.loginContext != owner) {
                    return new IgnoredOutcome();
                }
                if (baseline.state != state) return new IgnoredOutcome();
                if (state.error != null && state.error == baseline.error) {
                    return new RetainedOutcome(state, state.error, null);
                }
                if (state.service != null && state.service == baseline.service) {
                    return new RetainedOutcome(state, null, state.service);
                }
                if (state.error != baseline.error || state.service != baseline.service) {
                    return new IgnoredOutcome();
                }
            }
            attempt = new ConnectAttempt(state, expectedGeneration, applied, owner);
            state.connectAttempt = attempt;
            state.refreshAttempt = null;
        } finally {
            transitionLock.unlock();
        }
        return executeConnectAttempt(attempt);
    }

    private ConnectOutcome executeConnectAttempt(ConnectAttempt attempt) {
        McpService service = null;
        boolean keepService = false;
        String error = null;
        boolean loginRequired = false;
        ConnectFailure failureResult = null;
        try {
            try {
                if (!locked(() -> isConnectOwnerLocked(attempt))) {
                    return new StaleOutcome(attempt);
                }
                var config = attempt.state.config;
                var token = attempt.state.tokens.find(config.name()).orElse(null);
                if (token != null && token.accessToken() != null) {
                    var headers = new LinkedHashMap<>(config.headers());
                    headers.put("Authorization", "Bearer " + token.accessToken());
                    config = new McpServerConfig(config.name(), config.type(), config.url(), "", config.protocolVersion(),
                            config.command(), config.args(), config.envVars(), config.workingDirectory(), headers);
                }
                if (!locked(() -> isConnectOwnerLocked(attempt))) {
                    return new StaleOutcome(attempt);
                }
                service = createMcpService(List.of(config));
                if (!locked(() -> isConnectOwnerLocked(attempt))) {
                    return new StaleOutcome(attempt);
                }
                service.connect();
            } catch (Exception failure) {
                if (!locked(() -> isConnectOwnerLocked(attempt))) {
                    return new StaleOutcome(attempt);
                }
                failureResult = connectFailure(attempt.state, failure, true);
                error = failureResult.error();
                loginRequired = failureResult.loginRequired();
            }
            ConnectOutcome outcome = finishConnectAttempt(attempt, service, error, loginRequired,
                    failureResult == null ? null : failureResult.failure());
            keepService = outcome instanceof ConnectResult result && result.message() == null && result.connected();
            return outcome;
        } finally {
            if (service != null && !keepService) closeService(service);
        }
    }

    private ConnectOutcome finishConnectAttempt(ConnectAttempt attempt, McpService service,
            String error, boolean loginRequired, Throwable failure) {
        RuntimeException adoptionError = null;
        if (error == null) {
            transitionLock.lock();
            try {
                if (!isConnectOwnerLocked(attempt)) return new StaleOutcome(attempt);
                try {
                    commitAdoptedServiceLocked(attempt.state, service, attempt);
                } catch (RuntimeException exception) {
                    adoptionError = exception;
                }
            } finally {
                transitionLock.unlock();
            }
        }
        ConnectFailure adoptionFailure = adoptionError == null ? null : connectFailure(attempt.state, adoptionError, false);
        transitionLock.lock();
        boolean owner = false;
        try {
            owner = isConnectOwnerLocked(attempt);
            if (!owner) return new StaleOutcome(attempt);
            String terminalError = error;
            boolean terminalLoginRequired = loginRequired;
            Throwable terminalFailure = failure;
            if (adoptionFailure != null) {
                terminalError = adoptionFailure.error();
                terminalLoginRequired = adoptionFailure.loginRequired();
                terminalFailure = adoptionFailure.failure();
            }
            if (terminalError == null) {
                if (!isConnectOwnerLocked(attempt) || attempt.state.service != service) {
                    return new StaleOutcome(attempt);
                }
                boolean connected = attempt.state.service != null;
                attempt.state.terminalAttempt = attempt;
                if (attempt.loginOwner == null) notifyConnectionStateLocked(attempt.generation);
                return new ConnectResult(attempt, attempt.state, null, attempt.state.service, null, connected);
            }
            attempt.state.loginRequired = terminalLoginRequired;
            attempt.state.error = new ServerError(terminalError, terminalFailure);
            attempt.state.terminalAttempt = attempt;
            if (attempt.loginOwner == null) notifyConnectionStateLocked(attempt.generation);
            return new ConnectResult(attempt, attempt.state, attempt.state.error, null, terminalError, false);
        } finally {
            if (owner && attempt.state.connectAttempt == attempt && isConnectOwnerLocked(attempt)) {
                attempt.state.connectAttempt = null;
            }
            transitionLock.unlock();
        }
    }

    /**
     * The one shape of both problem texts ({@link #connectFailure}, {@link #loginFailure}). The
     * window's reader {@code McpProblemReporter} keys on the quoted server name inside it, so a
     * second wording here would leave that gate reading nothing (R-TABS-12,
     * org.sterl.llmpeon/docs/tabs/chat-tabs.md).
     */
    public static String problemMessage(String serverName, String action, String reason) {
        return "MCP server '" + serverName + "' failed to " + action + ": " + reason;
    }

    private ConnectFailure connectFailure(ServerState state, Exception failure, boolean diagnose) {
        String reason;
        try {
            reason = diagnose && OAuthProbe.unauthorized(failure)
                    ? diagnose(state.config) : failure.getMessage();
        } catch (Exception diagnosisFailure) {
            reason = failure.getMessage();
        }
        if (reason == null) reason = failure.getClass().getSimpleName();
        var token = state.tokens.find(state.config.name()).orElse(null);
        var secrets = secretSnapshot(state.config, token);
        reason = redact(reason, secrets);
        String error = problemMessage(state.config.name(), "connect", reason);
        return new ConnectFailure(error, reason.startsWith("OAuth2 login required"),
                sanitizeThrowable(failure, secrets));
    }

    private static List<String> secretSnapshot(McpServerConfig config, McpToken token) {
        var secrets = new ArrayList<String>();
        if (token != null) {
            addSecret(secrets, token.accessToken());
            addSecret(secrets, token.refreshToken());
            addSecret(secrets, token.clientSecret());
        }
        addSecret(secrets, config.apiKey());
        for (String header : config.headers().values()) {
            addSecret(secrets, header);
            if (header != null && header.length() >= 7 && header.regionMatches(true, 0, "Bearer ", 0, 7)) {
                addSecret(secrets, header.substring(7).trim());
            }
        }
        for (String line : config.envVars().split("\\R")) {
            int separator = line.indexOf('=');
            if (separator >= 0) addSecret(secrets, line.substring(separator + 1));
        }
        secrets.sort((left, right) -> Integer.compare(right.length(), left.length()));
        return secrets;
    }

    private static void addSecret(List<String> secrets, String secret) {
        if (secret != null && !secret.isEmpty()) secrets.add(secret);
    }

    private static String redact(String text, List<String> secrets) {
        if (text == null) return null;
        for (String secret : secrets) text = text.replace(secret, "[REDACTED]");
        return text;
    }

    private static Throwable sanitizeThrowable(Throwable failure, List<String> secrets) {
        return sanitizeThrowable(failure, secrets, new IdentityHashMap<>());
    }

    private static Throwable sanitizeThrowable(Throwable failure, List<String> secrets,
            IdentityHashMap<Throwable, Throwable> copies) {
        if (failure == null) return null;
        var existing = copies.get(failure);
        if (existing != null) return existing;
        String message = failure.getMessage();
        if (message == null) message = failure.getClass().getSimpleName();
        var copy = new RuntimeException(redact(message, secrets));
        copy.setStackTrace(new StackTraceElement[0]);
        copies.put(failure, copy);
        Throwable cause = sanitizeThrowable(failure.getCause(), secrets, copies);
        if (cause != null && cause != copy) copy.initCause(cause);
        for (Throwable suppressed : failure.getSuppressed()) {
            Throwable sanitized = sanitizeThrowable(suppressed, secrets, copies);
            if (sanitized != null && sanitized != copy) copy.addSuppressed(sanitized);
        }
        return copy;
    }

    private ServerError loginFailure(LoginContext context, Exception failure) {
        String reason = failure.getMessage();
        if (reason == null) reason = failure.getClass().getSimpleName();
        var token = context.state.tokens.find(context.state.config.name()).orElse(null);
        var secrets = secretSnapshot(context.state.config, token);
        reason = redact(reason, secrets);
        String error = problemMessage(context.state.config.name(), "login", reason);
        return new ServerError(error, sanitizeThrowable(failure, secrets));
    }

    private void commitAdoptedServiceLocked(ServerState state, McpService service, ConnectAttempt attempt) {
        if (!isConnectOwnerLocked(attempt) || state.service != null) return;
        String group = "mcp-" + state.config.name();
        List<ToolService> attempted = new ArrayList<>();
        try {
            for (var registry : toolServices) {
                attempted.add(registry);
                registry.adoptMcpGroup(group, service);
            }
            if (!isConnectOwnerLocked(attempt)) {
                rollbackAdoptionLocked(attempted, group);
                return;
            }
            state.service = service;
        } catch (RuntimeException failure) {
            rollbackAdoptionLocked(attempted, group);
            throw failure;
        }
    }

    private void rollbackAdoptionLocked(List<ToolService> registries, String group) {
        for (var registry : registries) {
            try {
                registry.disconnectMcp(group);
            } catch (RuntimeException ignored) {
            }
        }
    }

    private Detached detachLocked(String name, ServerState state) {
        if (servers.get(name) != state) return null;
        servers.remove(name, state);
        var loginJob = state.loginJob;
        var service = state.service;
        var context = state.loginContext;
        state.loginJob = null;
        state.service = null;
        state.loginContext = null;
        state.connectAttempt = null;
        state.refreshAttempt = null;
        state.waitingGeneration = -1;
        if (service != null) {
            String group = "mcp-" + name;
            for (var registry : toolServices) {
                try {
                    registry.disconnectMcp(group);
                } catch (RuntimeException ignored) {
                }
            }
        }
        return new Detached(loginJob, context, service);
    }

    private List<Detached> detachAllLocked() {
        List<Detached> detached = new ArrayList<>();
        for (var entry : new ArrayList<>(servers.entrySet())) {
            var item = detachLocked(entry.getKey(), entry.getValue());
            if (item != null) detached.add(item);
        }
        return detached;
    }

    private void closeDetached(Detached detached) {
        if (detached.loginJob != null) detached.loginJob.close();
        if (detached.context != null) detached.context.closeLogins();
        if (detached.service != null) closeService(detached.service);
    }

    private void closeService(McpService service) {
        try {
            service.disconnect();
        } catch (Exception ignored) {
        }
    }


    private void loginAnswer(ServerState state, long expectedGeneration, McpApplied applied, boolean accepted) {
        transitionLock.lock();
        try {
            if (!isCurrentLocked(state, expectedGeneration, applied)
                    || state.waitingGeneration != expectedGeneration || state.loginContext != null) return;
            state.waitingGeneration = -1;
            if (!accepted) notifyConnectionStateLocked(expectedGeneration);
        } finally {
            transitionLock.unlock();
        }
        if (accepted) login(state, expectedGeneration, applied);
    }

    public void login(String name) {
        ServerState state;
        long expectedGeneration;
        McpApplied applied;
        transitionLock.lock();
        try {
            expectedGeneration = generation;
            applied = lastApplied;
            if (!isCurrentLocked(applied, expectedGeneration)) return;
            state = servers.get(name);
        } finally {
            transitionLock.unlock();
        }
        if (state != null) login(state, expectedGeneration, applied);
    }

    private void login(ServerState state, long expectedGeneration, McpApplied applied) {
        var context = new LoginContext(state, expectedGeneration, applied);
        boolean installed = false;
        transitionLock.lock();
        try {
            if (isCurrentLocked(state, expectedGeneration, applied)
                    && state.loginContext == null && state.waitingGeneration != expectedGeneration) {
                state.waitingGeneration = expectedGeneration;
                state.loginContext = context;
                state.loginJob = context.job;
                state.connectAttempt = null;
                state.refreshAttempt = null;
                state.tokens.delete(state.config.name());
                installed = true;
                notifyConnectionStateLocked(expectedGeneration);
                scheduleLogin(() -> runLogin(context));
            }
        } finally {
            transitionLock.unlock();
        }
        if (!installed) {
            context.closeLogins();
        }
    }

    private IStatus runLogin(LoginContext context) {
        loginState.set(context);
        boolean connectPhase = false;
        try {
            if (!locked(() -> isLoginOwnerLocked(context))) {
                discardLogin(context);
                return skipped();
            }
            try {
                performLogin(context.state.config.name());
            } catch (Exception failure) {
                if (!locked(() -> isLoginOwnerLocked(context))) {
                    discardLogin(context);
                    return skipped();
                }
                var error = loginFailure(context, failure);
                transitionLock.lock();
                try {
                    emitRunLoginFailureLocked(context, error, true);
                } finally {
                    transitionLock.unlock();
                }
                return PeonConstants.okStatus("MCP browser login completed");
            }
            if (!locked(() -> isLoginOwnerLocked(context))) {
                discardLogin(context);
                return skipped();
            }
            ConnectBaseline baseline;
            transitionLock.lock();
            try {
                if (isLoginOwnerLocked(context)) {
                    context.state.error = null;
                    context.state.loginRequired = false;
                }
                baseline = new ConnectBaseline(context.state, context.state.service, context.state.error);
            } finally {
                transitionLock.unlock();
            }
            connectPhase = true;
            ConnectOutcome outcome = connectServer(context.state.config, context.generation, context.applied, context, baseline);
            connectPhase = false;
            ConnectConsumption consumption;
            transitionLock.lock();
            try {
                consumption = consumeConnectOutcomeLocked(context.state.config.name(), outcome, context);
                if (consumption.error() == null && consumption.connected()
                        && isLoginOwnerLocked(context) && context.state.service != null) {
                    scheduleRefreshLocked(context.generation);
                }
            } finally {
                transitionLock.unlock();
            }
            if (consumption.error() != null) return consumption.error();
            if (consumption.connected()) return PeonConstants.okStatus("MCP browser login completed");
            return skipped();
        } catch (Exception failure) {
            if (!locked(() -> isLoginOwnerLocked(context))) {
                discardLogin(context);
                return skipped();
            }
            ServerError error;
            if (connectPhase) {
                var failureResult = connectFailure(context.state, failure, false);
                error = new ServerError(failureResult.error(), failureResult.failure());
            } else {
                error = loginFailure(context, failure);
            }
            boolean current = false;
            transitionLock.lock();
            try {
                current = emitRunLoginFailureLocked(context, error, !connectPhase);
            } finally {
                transitionLock.unlock();
            }
            if (!current) return skipped();
            if (connectPhase) {
                return new Status(IStatus.ERROR, PeonConstants.PLUGIN_ID, error.message(), error.failure());
            }
            return PeonConstants.okStatus("MCP browser login completed");
        } finally {
            loginState.remove();
            transitionLock.lock();
            try {
                boolean owner = isLoginOwnerLocked(context);
                if (context.state.loginContext == context
                        && context.state.waitingGeneration == context.generation) {
                    context.state.waitingGeneration = -1;
                }
                if (context.state.loginContext == context) {
                    context.state.loginContext = null;
                    context.state.loginJob = null;
                }
                if (owner) notifyConnectionStateLocked(context.generation);
            } finally {
                transitionLock.unlock();
            }
            context.closeLogins();
        }
    }

    private boolean emitRunLoginFailureLocked(LoginContext context, ServerError error, boolean loginPhase) {
        if (!isLoginOwnerLocked(context)) return false;
        context.state.error = error;
        problemHandler.accept(error.message());
        if (loginPhase) {
            Platform.getLog(McpConnectionService.class).log(
                    new Status(IStatus.ERROR, PeonConstants.PLUGIN_ID, error.message(), error.failure()));
        }
        return true;
    }

    private void discardLogin(LoginContext context) {
        McpLoginJob job;
        transitionLock.lock();
        try {
            job = context.job;
            if (context.state.loginContext == context) {
                if (job == null) job = context.state.loginJob;
                if (isLoginOwnerLocked(context)) {
                    context.state.tokens.delete(context.state.config.name());
                    if (context.state.waitingGeneration == context.generation) {
                        context.state.waitingGeneration = -1;
                    }
                }
                context.state.loginContext = null;
                context.state.loginJob = null;
            }
        } finally {
            transitionLock.unlock();
        }
        if (job != null) job.close();
        context.closeLogins();
    }

    protected List<String> refreshDue() {
        var context = refreshState.get();
        if (context == null) return List.of();
        List<String> changed = new ArrayList<>();
        for (var attempt : context.attempts()) {
            if (!locked(() -> isRefreshOwnerLocked(attempt))) continue;
            var store = new RefreshTokenStore(attempt, attempt.state.tokens);
            var logins = createOAuthLogins(attempt.state.config, store);
            try {
                changed.addAll(logins.refreshDue());
            } finally {
                logins.close();
            }
        }
        return List.copyOf(changed);
    }

    public void refreshTokens() {
        long expectedGeneration = locked(() -> generation);
        refreshTokens(expectedGeneration);
    }

    private IStatus refreshTokens(long expectedGeneration) {
        McpApplied applied;
        List<RefreshAttempt> attempts = new ArrayList<>();
        transitionLock.lock();
        try {
            applied = lastApplied;
            if (!isCurrentLocked(applied, expectedGeneration)) return skipped();
            for (var state : servers.values()) {
                if (state.service == null || state.loginContext != null || state.connectAttempt != null) continue;
                var attempt = new RefreshAttempt(state, expectedGeneration, applied);
                state.refreshAttempt = attempt;
                attempts.add(attempt);
            }
        } finally {
            transitionLock.unlock();
        }
        if (attempts.isEmpty()) return skipped();
        var problems = new ArrayList<IStatus>();
        refreshState.set(new RefreshContext(List.copyOf(attempts)));
        try {
            List<String> names = refreshDue();
            for (var name : names) {
                RefreshAttempt attempt = null;
                for (var candidate : attempts) {
                    if (candidate.state.config.name().equals(name)) {
                        attempt = candidate;
                        break;
                    }
                }
                if (attempt == null) continue;
                var state = attempt.state;
                Detached detached = null;
                transitionLock.lock();
                try {
                    if (!isRefreshOwnerLocked(attempt)) continue;
                    state.error = null;
                    detached = detachLocked(name, state);
                } finally {
                    transitionLock.unlock();
                }
                if (detached == null) continue;
                closeDetached(detached);
                ConnectAttempt reconnect = null;
                transitionLock.lock();
                try {
                    if (isCurrentLocked(applied, expectedGeneration)
                            && servers.get(name) == null && state.loginContext == null
                            && state.service == null && state.error == null
                            && state.connectAttempt == null && state.refreshAttempt == null) {
                        reconnect = new ConnectAttempt(state, expectedGeneration, applied, null);
                        servers.put(name, state);
                        state.connectAttempt = reconnect;
                    }
                } finally {
                    transitionLock.unlock();
                }
                if (reconnect == null) continue;
                beforeRefreshReconnect(state.config.name());
                ConnectOutcome outcome = executeConnectAttempt(reconnect);
                transitionLock.lock();
                try {
                    if (!isCurrentLocked(applied, expectedGeneration)) return skipped();
                    var consumption = consumeConnectOutcomeLocked(name, outcome, null);
                    if (consumption.error() != null) problems.add(consumption.error());
                } finally {
                    transitionLock.unlock();
                }
            }
        } finally {
            refreshState.remove();
            for (var attempt : attempts) {
                transitionLock.lock();
                try {
                    if (attempt.state.refreshAttempt == attempt) attempt.state.refreshAttempt = null;
                } finally {
                    transitionLock.unlock();
                }
            }
        }
        if (!problems.isEmpty()) {
            return multiStatus(problems);
        }
        return PeonConstants.okStatus("MCP refresh completed");
    }

    private void disconnectForTransition(long expectedGeneration, Cleanup cleanup) {
        transitionDisconnect.set(expectedGeneration);
        transitionCleanup.set(cleanup);
        try {
            disconnect();
        } finally {
            transitionDisconnect.remove();
            transitionCleanup.remove();
        }
    }

    public void disconnect() {
        Long expectedGeneration = transitionDisconnect.get();
        Cleanup transition = transitionCleanup.get();
        if (expectedGeneration != null && transition != null) {
            disconnectTransition(expectedGeneration, transition);
            return;
        }
        preferenceWriteLock.lock();
        var cleanup = beginCleanup();
        try {
            long currentGeneration;
            transitionLock.lock();
            try {
                cleanup.loginCleanup.addAll(invalidateLocked());
                currentGeneration = generation;
            } finally {
                transitionLock.unlock();
            }
            disconnectTransition(currentGeneration, cleanup);
        } finally {
            preferenceWriteLock.unlock();
            endCleanup(cleanup);
        }
    }

    private void disconnectTransition(long expectedGeneration, Cleanup cleanup) {
        transitionLock.lock();
        try {
            if (generation != expectedGeneration) return;
            refreshGeneration = -1;
            refresh.cancel();
            cleanup.detached.addAll(detachAllLocked());
            emitFalseLocked();
        } finally {
            transitionLock.unlock();
        }
    }

    public static boolean hasConfiguredServers() {
        return !McpPreferenceInitializer.loadServers().isEmpty();
    }

    public static boolean isEnabled() {
        return hasConfiguredServers() && McpPreferenceInitializer.isMcpEnabled();
    }

    public McpService createMcpService(List<McpServerConfig> configured) {
        return new McpService(configured);
    }
}
