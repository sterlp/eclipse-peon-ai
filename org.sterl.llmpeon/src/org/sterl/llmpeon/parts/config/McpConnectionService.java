package org.sterl.llmpeon.parts.config;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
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
import org.sterl.llmpeon.mcp.oauth.OAuthProbe;
import org.sterl.llmpeon.parts.PeonConstants;
import org.sterl.llmpeon.tool.ToolService;

public class McpConnectionService {
    private final List<ToolService> toolServices;
    private final Consumer<Boolean> onStateChange;
    private final Map<String, ServerState> servers = new ConcurrentHashMap<>();
    private volatile McpApplied lastApplied;
    private volatile long generation;
    private volatile long refreshGeneration;
    private final ThreadLocal<Long> connectGeneration = new ThreadLocal<>();
    private final ThreadLocal<Long> transitionDisconnect = new ThreadLocal<>();
    private final ThreadLocal<LoginContext> loginState = new ThreadLocal<>();
    private final ThreadLocal<Boolean> ownSave = new ThreadLocal<>();
    private final ReentrantLock registryLock = new ReentrantLock();
    private final Map<ToolService, Map<String, McpService>> registryAdoptions = new IdentityHashMap<>();
    private final Set<String> asked = new HashSet<>();
    private LoginPrompter prompter = (name, answer) -> answer.accept(false);
    private final Job refresh = Job.create("Refreshing MCP logins", monitor -> {
        long expectedGeneration = refreshGeneration;
        refreshTokens(expectedGeneration);
        if (!monitor.isCanceled() && isGenerationCurrent(expectedGeneration)) scheduleRefresh(expectedGeneration);
    });

    public synchronized void setLoginPrompter(LoginPrompter prompter) { this.prompter = prompter; }

    public synchronized boolean loginRequired(String name) {
        var state = servers.get(name);
        return state != null && state.loginRequired;
    }

    protected void performLogin(String name) throws Exception {
        var context = loginState.get();
        if (context == null) return;
        var job = new McpLoginJob(context.state.logins, url -> {
            if (!Program.launch(url)) throw new IllegalStateException("Cannot open login browser");
        });
        boolean current;
        synchronized (this) {
            current = isCurrentLocked(context);
            if (current) {
                context.job = job;
                context.state.loginJob = job;
            }
        }
        if (!current) {
            job.close();
            return;
        }
        try (job) { job.login(name); }
    }

    protected List<String> refreshDue() {
        List<ServerState> snapshot;
        synchronized (this) { snapshot = List.copyOf(servers.values()); }
        return snapshot.stream().flatMap(s -> s.logins.refreshDue().stream()).toList();
    }

    protected void saveToken(String name, McpToken token) {
        var context = loginState.get();
        if (context == null) return;
        synchronized (this) {
            if (context.state.loginContext == context && isCurrentLocked(context)) {
                context.state.tokens.save(name, token, "saved");
            }
        }
    }

    protected void scheduleLogin(Runnable task) { Job.create("MCP browser login", monitor -> { task.run(); }).schedule(); }

    private void scheduleRefresh(long expectedGeneration) {
        synchronized (this) {
            if (generation != expectedGeneration) return;
            refreshGeneration = expectedGeneration;
        }
        refresh.schedule(30000);
    }

    public void refreshTokens() {
        long expectedGeneration;
        synchronized (this) { expectedGeneration = generation; }
        refreshTokens(expectedGeneration);
    }

    private void refreshTokens(long expectedGeneration) {
        if (!isGenerationCurrent(expectedGeneration)) return;
        List<String> names = refreshDue();
        if (!isGenerationCurrent(expectedGeneration)) return;
        for (String name : names) {
            ServerState state;
            McpApplied applied;
            synchronized (this) {
                if (generation != expectedGeneration) return;
                applied = lastApplied;
                if (!isCurrentLocked(applied, expectedGeneration)) return;
                state = servers.get(name);
                if (state == null || !applied.servers().contains(state.config)) continue;
                state.error = null;
            }
            if (!isCurrent(state, expectedGeneration, applied)) continue;
            detach(name, state);
            if (!isCurrent(state, expectedGeneration, applied)) continue;
            connectServer(state, expectedGeneration, applied);
            if (isCurrent(state, expectedGeneration, applied)) notifyConnectionState();
        }
    }

    public void login(String name) {
        ServerState state;
        long expectedGeneration;
        McpApplied applied;
        synchronized (this) {
            expectedGeneration = generation;
            applied = lastApplied;
            if (!isCurrentLocked(applied, expectedGeneration)) return;
            state = servers.get(name);
            if (state == null) return;
        }
        login(state, expectedGeneration, applied);
    }

    private void login(ServerState state, long expectedGeneration, McpApplied applied) {
        var context = new LoginContext(state, expectedGeneration, applied);
        synchronized (this) {
            if (!isCurrentLocked(state, expectedGeneration, applied) || state.waitingGeneration == expectedGeneration) return;
            state.waitingGeneration = expectedGeneration;
            state.loginContext = context;
            state.tokens.delete(state.config.name());
        }
        if (!isCurrent(state, expectedGeneration, applied)) return;
        notifyConnectionState();
        if (!isCurrent(state, expectedGeneration, applied)) return;
        scheduleLogin(() -> runLogin(context));
    }

    private void runLogin(LoginContext context) {
        loginState.set(context);
        try {
            if (!isCurrent(context)) {
                discardLogin(context);
                return;
            }
            performLogin(context.state.config.name());
            if (!isCurrent(context)) {
                discardLogin(context);
                return;
            }
            synchronized (this) {
                if (isCurrentLocked(context)) {
                    context.state.error = null;
                    context.state.loginRequired = false;
                }
            }
            if (!isCurrent(context)) {
                discardLogin(context);
                return;
            }
            connectServer(context.state, context.generation, context.applied);
            if (isCurrent(context)) scheduleRefresh(context.generation);
        } catch (Exception failure) {
            if (!isCurrent(context)) {
                discardLogin(context);
                return;
            }
            String error = "MCP server '" + context.state.config.name()
                    + "' failed to login: OAuth2 login did not complete";
            synchronized (this) {
                if (isCurrentLocked(context)) context.state.error = error;
            }
            if (isCurrent(context)) {
                Platform.getLog(McpConnectionService.class).log(
                        new Status(IStatus.ERROR, PeonConstants.PLUGIN_ID, error));
            }
        } finally {
            loginState.remove();
            synchronized (this) {
                if (context.state.waitingGeneration == context.generation) context.state.waitingGeneration = -1;
            }
            if (isCurrent(context)) notifyConnectionState();
        }
    }

    private void discardLogin(LoginContext context) {
        synchronized (this) {
            if (context.state.loginContext == context) context.state.tokens.delete(context.state.config.name());
        }
        if (context.job != null) context.job.close();
    }

    private boolean notifyConnectionState() {
        boolean connected;
        synchronized (this) {
            connected = servers.values().stream().anyMatch(s -> s.service != null);
        }
        onStateChange.accept(connected);
        return connected;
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

    private static class ServerState {
        final McpServerConfig config;
        volatile McpService service;
        volatile McpLoginJob loginJob;
        volatile String error;
        volatile boolean loginRequired;
        volatile long connectingGeneration = -1;
        volatile long waitingGeneration = -1;
        volatile LoginContext loginContext;
        final InMemoryMcpTokenStore tokens = new InMemoryMcpTokenStore();
        final McpOAuthLogins logins;

        ServerState(McpServerConfig config) {
            this.config = config;
            logins = new McpOAuthLogins(name -> config, tokens, Clock.systemUTC());
        }
    }

    private static final class LoginContext {
        final ServerState state;
        final long generation;
        final McpApplied applied;
        volatile McpLoginJob job;

        LoginContext(ServerState state, long generation, McpApplied applied) {
            this.state = state;
            this.generation = generation;
            this.applied = applied;
        }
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
        var configured = McpPreferenceInitializer.loadServers();
        return new McpApplied(configured, enabled);
    }

    private void persistRawIntent(boolean enabled) {
        if (McpPreferenceInitializer.isMcpEnabled() != enabled) setMcpEnabledPreference(enabled);
    }

    protected void setMcpEnabledPreference(boolean enabled) {
        McpPreferenceInitializer.setMcpEnabled(enabled);
    }

    public void saveMcpPreferences(Runnable saveAction) {
        ownSave.set(Boolean.TRUE);
        try {
            saveAction.run();
        } finally {
            ownSave.remove();
        }
        mcpPreferencesSaved();
    }

    public void applyConfig() {
        if (Boolean.TRUE.equals(ownSave.get())) return;
        var stored = desiredState();
        boolean persistOff = stored.emptyIntentOn();
        var desired = stored.normalized();
        long appliedGeneration;
        synchronized (this) {
            if (desired.equals(lastApplied) && !persistOff) return;
            resetChangedServers(lastApplied, desired);
            lastApplied = desired;
            appliedGeneration = ++generation;
        }
        if (persistOff) persistRawIntent(false);
        synchronized (this) {
            if (generation != appliedGeneration) return;
        }
        applyState(desired, appliedGeneration);
    }

    private void resetChangedServers(McpApplied previous, McpApplied desired) {
        for (var state : new ArrayList<>(servers.values())) {
            var configured = desired.servers().stream()
                    .filter(c -> c.name().equals(state.config.name()))
                    .findFirst().orElse(null);
            if (configured == null || !configured.equals(state.config)) resetServerState(state);
        }
        if (previous == null) return;
        for (var old : previous.servers()) {
            var unchanged = desired.servers().stream()
                    .anyMatch(c -> c.name().equals(old.name()) && c.equals(old));
            if (!unchanged) {
                asked.remove(old.name());
                var state = servers.get(old.name());
                if (state != null) resetServerState(state);
            }
        }
    }

    private void resetServerState(ServerState state) {
        asked.remove(state.config.name());
        state.error = null;
        state.loginRequired = false;
    }

    public void toggle(boolean enabled) {
        var desired = desiredState(enabled).normalized();
        long toggleGeneration;
        synchronized (this) {
            lastApplied = desired;
            toggleGeneration = ++generation;
        }
        persistRawIntent(desired.rawEnabled());
        synchronized (this) {
            if (generation != toggleGeneration) return;
        }
        applyState(desired, toggleGeneration);
    }

    public void mcpPreferencesSaved() {
        var stored = desiredState();
        boolean persistOff = stored.emptyIntentOn();
        var desired = stored.normalized();
        long savedGeneration;
        synchronized (this) {
            resetChangedServers(lastApplied, desired);
            lastApplied = desired;
            savedGeneration = ++generation;
            servers.values().forEach(state -> {
                if (state.service == null) {
                    asked.remove(state.config.name());
                    state.error = null;
                    state.loginRequired = false;
                    state.waitingGeneration = -1;
                }
            });
        }
        if (persistOff) persistRawIntent(false);
        synchronized (this) {
            if (generation != savedGeneration) return;
        }
        applyState(desired, savedGeneration);
    }

    private void applyState(McpApplied desired, long expectedGeneration) {
        if (!desired.enabled()) {
            disconnectForTransition(expectedGeneration);
            return;
        }
        List<ServerState> removed;
        synchronized (this) {
            if (generation != expectedGeneration || !desired.equals(lastApplied)) return;
            removed = new ArrayList<>();
            for (var entry : new ArrayList<>(servers.entrySet())) {
                var state = entry.getValue();
                boolean configured = desired.servers().stream()
                        .anyMatch(c -> c.name().equals(state.config.name()) && c.equals(state.config));
                if (!configured && servers.remove(entry.getKey(), state)) removed.add(state);
            }
        }
        for (var state : removed) detach(state.config.name(), state);
        synchronized (this) {
            if (generation != expectedGeneration || !desired.equals(lastApplied)) return;
        }
        connect();
    }

    public IStatus connectServers() {
        Long expectedGeneration = connectGeneration.get();
        if (expectedGeneration == null) {
            synchronized (this) { expectedGeneration = generation; }
        }
        return connectServers(expectedGeneration);
    }

    private IStatus connectServers(long expectedGeneration) {
        var stored = desiredState();
        McpApplied applied;
        synchronized (this) {
            if (generation != expectedGeneration) return skipped();
            applied = lastApplied;
            if (applied == null && stored.enabled()) {
                lastApplied = stored;
                applied = stored;
            }
            if (!stored.enabled() || applied == null || !applied.enabled() || !stored.equals(applied)) return skipped();
        }
        return connectServers(expectedGeneration, applied);
    }

    private IStatus connectServers(long expectedGeneration, McpApplied applied) {
        var configured = applied.servers().stream()
                .filter(s -> !CodegraphServerFactory.NAME.equals(s.name())).toList();
        var problems = new ArrayList<IStatus>();
        for (var config : configured) {
            ServerState state;
            synchronized (this) {
                if (!isCurrentLocked(applied, expectedGeneration)) return skipped();
                state = servers.get(config.name());
                if (state == null) {
                    state = new ServerState(config);
                    servers.put(config.name(), state);
                } else if (!state.config.equals(config)) {
                    return skipped();
                }
            }
            if (state.service != null) continue;
            if (state.error == null) connectServer(state, expectedGeneration, applied);
            if (!isCurrent(state, expectedGeneration, applied)) return skipped();
            if (state.error != null) {
                problems.add(new Status(IStatus.ERROR, PeonConstants.PLUGIN_ID, state.error));
            }
        }
        if (!isCurrent(applied, expectedGeneration)) return skipped();
        notifyConnectionState();
        if (!isCurrent(applied, expectedGeneration)) return skipped();

        List<ServerState> states;
        synchronized (this) { states = List.copyOf(servers.values()); }
        for (var state : states) {
            boolean prompt;
            LoginPrompter currentPrompter;
            synchronized (this) {
                if (!isCurrentLocked(state, expectedGeneration, applied)) return skipped();
                prompt = state.loginRequired && asked.add(state.config.name());
                if (prompt) state.waitingGeneration = expectedGeneration;
                currentPrompter = prompter;
            }
            if (!prompt) continue;
            if (!isCurrent(state, expectedGeneration, applied)) return skipped();
            notifyConnectionState();
            if (!isCurrent(state, expectedGeneration, applied)) return skipped();
            currentPrompter.ask(state.config.name(), accepted -> {
                if (!isCurrent(state, expectedGeneration, applied)) return;
                synchronized (this) {
                    if (!isCurrentLocked(state, expectedGeneration, applied)) return;
                    if (state.waitingGeneration == expectedGeneration) state.waitingGeneration = -1;
                }
                if (!accepted) {
                    if (isCurrent(state, expectedGeneration, applied)) notifyConnectionState();
                } else {
                    login(state, expectedGeneration, applied);
                }
            });
        }
        if (!isCurrent(applied, expectedGeneration)) return skipped();
        if (!problems.isEmpty()) return new MultiStatus(
                PeonConstants.PLUGIN_ID, 0, problems.toArray(IStatus[]::new),
                String.join("; ", problems.stream().map(IStatus::getMessage).toList()), null);
        int connectedCount;
        synchronized (this) {
            connectedCount = (int) servers.values().stream().filter(s -> s.service != null).count();
        }
        return PeonConstants.okStatus(connectedCount > 0
                ? "MCP connected to " + connectedCount + " server(s)"
                : "MCP disconnected (no servers configured)");
    }

    private IStatus skipped() {
        return PeonConstants.okStatus("connect skipped");
    }

    protected String diagnose(McpServerConfig config) { return new OAuthProbe().diagnose(config); }

    private void connectServer(ServerState state, long expectedGeneration, McpApplied applied) {
        synchronized (this) {
            if (!isCurrentLocked(state, expectedGeneration, applied)
                    || state.connectingGeneration == expectedGeneration || state.service != null) return;
            state.connectingGeneration = expectedGeneration;
        }
        McpService service = null;
        boolean adoptedToState = false;
        try {
            if (!isCurrent(state, expectedGeneration, applied)) return;
            var config = state.config;
            var token = state.tokens.find(config.name()).orElse(null);
            if (token != null && token.accessToken() != null) {
                var headers = new LinkedHashMap<>(config.headers());
                headers.put("Authorization", "Bearer " + token.accessToken());
                config = new McpServerConfig(config.name(), config.type(), config.url(), "", config.protocolVersion(),
                        config.command(), config.args(), config.envVars(), config.workingDirectory(), headers);
            }
            if (!isCurrent(state, expectedGeneration, applied)) return;
            service = createMcpService(List.of(config));
            if (!isCurrent(state, expectedGeneration, applied)) {
                closeService(service);
                return;
            }
            service.connect();
            if (!isCurrent(state, expectedGeneration, applied)) {
                closeService(service);
                return;
            }
            synchronized (this) {
                if (isCurrentLocked(state, expectedGeneration, applied)) {
                    state.service = service;
                    adoptedToState = true;
                }
            }
            if (!adoptedToState) {
                closeService(service);
                return;
            }
            if (!adoptService(state, service, expectedGeneration, applied)) {
                boolean close;
                synchronized (this) {
                    close = state.service == service;
                    if (close) state.service = null;
                }
                if (close) closeService(service);
                return;
            }
        } catch (Exception failure) {
            if (service != null) {
                boolean close;
                synchronized (this) {
                    if (state.service == service) {
                        state.service = null;
                        close = true;
                    } else {
                        close = !adoptedToState;
                    }
                }
                if (adoptedToState) rollbackAdoption(state, service, toolServices);
                if (close) closeService(service);
            }
            if (!isCurrent(state, expectedGeneration, applied)) return;
            String reason = OAuthProbe.unauthorized(failure) ? diagnose(state.config) : failure.getMessage();
            if (!isCurrent(state, expectedGeneration, applied)) return;
            boolean loginRequired = reason != null && reason.startsWith("OAuth2 login required");
            var token = state.tokens.find(state.config.name()).orElse(null);
            if (token != null) {
                for (String secret : new String[] {token.accessToken(), token.refreshToken(), token.clientSecret()}) {
                    if (secret != null && !secret.isEmpty() && reason != null) reason = reason.replace(secret, "[REDACTED]");
                }
            }
            String error = "MCP server '" + state.config.name() + "' failed to connect: " + reason;
            synchronized (this) {
                if (isCurrentLocked(state, expectedGeneration, applied)) {
                    state.loginRequired = loginRequired;
                    state.error = error;
                }
            }
        } finally {
            synchronized (this) {
                if (state.connectingGeneration == expectedGeneration) state.connectingGeneration = -1;
            }
        }
    }

    private boolean adoptService(ServerState state, McpService service, long expectedGeneration, McpApplied applied) {
        List<ToolService> attempted = new ArrayList<>();
        String group = "mcp-" + state.config.name();
        for (var registry : toolServices) {
            if (!isCurrent(state, expectedGeneration, applied)) {
                rollbackAdoption(state, service, attempted);
                return false;
            }
            attempted.add(registry);
            registryLock.lock();
            try {
                if (!isCurrent(state, expectedGeneration, applied)) {
                    rollbackAdoption(state, service, attempted);
                    return false;
                }
                registryAdoptions.computeIfAbsent(registry, ignored -> new java.util.HashMap<>()).put(group, service);
            } finally {
                registryLock.unlock();
            }
            registry.adoptMcpGroup(group, service);
            registryLock.lock();
            try {
                if (!isCurrent(state, expectedGeneration, applied) || adoptedService(registry, group) != service) {
                    rollbackAdoption(state, service, attempted);
                    return false;
                }
            } finally {
                registryLock.unlock();
            }
        }
        return true;
    }

    private void rollbackAdoption(ServerState state, McpService service, List<ToolService> registries) {
        registryLock.lock();
        try {
            String group = "mcp-" + state.config.name();
            for (var registry : registries) {
                var owners = registryAdoptions.get(registry);
                if (owners != null && owners.get(group) == service) {
                    registry.disconnectMcp(group);
                    owners.remove(group);
                }
            }
        } finally {
            registryLock.unlock();
        }
    }

    private McpService adoptedService(ToolService registry, String group) {
        var owners = registryAdoptions.get(registry);
        return owners == null ? null : owners.get(group);
    }

    private void disconnectAdopted(ToolService registry, String name, McpService service) {
        if (service == null) return;
        String group = "mcp-" + name;
        var owners = registryAdoptions.get(registry);
        if (owners != null && owners.get(group) == service) {
            registry.disconnectMcp(group);
            owners.remove(group);
        }
    }

    private void closeService(McpService service) {
        try { service.disconnect(); } catch (Exception ignored) {}
    }

    public void connect() {
        long expectedGeneration;
        synchronized (this) { expectedGeneration = generation; }
        Job.create("Connecting MCP servers", monitor -> {
            connectGeneration.set(expectedGeneration);
            try { return connectServers(); } finally { connectGeneration.remove(); }
        }).schedule();
    }

    private void disconnectForTransition(long expectedGeneration) {
        transitionDisconnect.set(expectedGeneration);
        try { disconnect(); } finally { transitionDisconnect.remove(); }
    }

    public void disconnect() {
        Long expectedGeneration = transitionDisconnect.get();
        if (expectedGeneration != null) disconnect(expectedGeneration, false);
        else disconnect(0, true);
    }

    private void disconnect(long expectedGeneration, boolean advanceGeneration) {
        refresh.cancel();
        List<ServerState> removed;
        synchronized (this) {
            if (advanceGeneration) generation++;
            else if (generation != expectedGeneration) return;
            removed = List.copyOf(servers.values());
            servers.clear();
        }
        for (var state : removed) detach(state.config.name(), state);
        notifyConnectionState();
    }

    private void detach(String name, ServerState state) {
        McpLoginJob loginJob;
        McpService service;
        registryLock.lock();
        try {
            synchronized (this) {
                loginJob = state.loginJob;
                if (loginJob != null) state.loginJob = null;
                service = state.service;
                if (service != null) state.service = null;
            }
            for (var registry : toolServices) disconnectAdopted(registry, name, service);
        } finally {
            registryLock.unlock();
        }
        if (loginJob != null) loginJob.close();
        if (service != null) closeService(service);
    }

    private boolean isGenerationCurrent(long expectedGeneration) {
        synchronized (this) { return generation == expectedGeneration; }
    }

    private boolean isCurrent(McpApplied applied, long expectedGeneration) {
        synchronized (this) { return isCurrentLocked(applied, expectedGeneration); }
    }

    private boolean isCurrentLocked(McpApplied applied, long expectedGeneration) {
        return generation == expectedGeneration && applied != null && applied.enabled() && applied.equals(lastApplied);
    }

    private boolean isCurrent(ServerState state, long expectedGeneration, McpApplied applied) {
        synchronized (this) { return isCurrentLocked(state, expectedGeneration, applied); }
    }

    private boolean isCurrentLocked(ServerState state, long expectedGeneration, McpApplied applied) {
        return isCurrentLocked(applied, expectedGeneration)
                && servers.get(state.config.name()) == state
                && applied.servers().contains(state.config);
    }

    private boolean isCurrent(LoginContext context) {
        synchronized (this) { return isCurrentLocked(context); }
    }

    private boolean isCurrentLocked(LoginContext context) {
        return isCurrentLocked(context.state, context.generation, context.applied);
    }

    public static boolean hasConfiguredServers() { return !McpPreferenceInitializer.loadServers().isEmpty(); }
    public static boolean isEnabled() { return hasConfiguredServers() && McpPreferenceInitializer.isMcpEnabled(); }
    public McpService createMcpService(List<McpServerConfig> configured) { return new McpService(configured); }
}
