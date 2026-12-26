package org.sterl.llmpeon.parts.config;

import java.time.Clock;
import java.util.Set;
import java.util.HashSet;
import java.util.concurrent.ConcurrentHashMap;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.MultiStatus;
import org.eclipse.swt.program.Program;
import org.sterl.llmpeon.mcp.oauth.InMemoryMcpTokenStore;
import org.sterl.llmpeon.mcp.oauth.McpOAuthLogins;
import org.sterl.llmpeon.mcp.oauth.McpToken;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.jobs.Job;
import org.sterl.llmpeon.mcp.CodegraphServerFactory;
import org.sterl.llmpeon.mcp.McpServerConfig;
import org.sterl.llmpeon.mcp.McpService;
import org.sterl.llmpeon.mcp.oauth.OAuthProbe;
import org.sterl.llmpeon.parts.PeonConstants;
import org.sterl.llmpeon.tool.ToolService;

public class McpConnectionService {
    private final List<ToolService> toolServices;
    private final Consumer<Boolean> onStateChange;
    private final Map<String, ServerState> servers = new ConcurrentHashMap<>();
    private volatile McpApplied lastApplied;
    private long generation;
    private final ThreadLocal<ServerState> loginState = new ThreadLocal<>();
    private final ThreadLocal<Boolean> ownSave = new ThreadLocal<>();
    private final Set<String> asked = new HashSet<>();
    private LoginPrompter prompter = (name, answer) -> answer.accept(false);
    private final Job refresh = Job.create("Refreshing MCP logins", monitor -> {
        refreshTokens();
        if (!monitor.isCanceled()) scheduleRefresh();
    });

    public synchronized void setLoginPrompter(LoginPrompter prompter) { this.prompter = prompter; }
    public synchronized boolean loginRequired(String name) {
        var state = servers.get(name);
        return state != null && state.loginRequired;
    }
    protected void performLogin(String name) throws Exception {
        var owner = loginState.get();
        var job = new McpLoginJob(owner.logins, url -> {
            if (!Program.launch(url)) throw new IllegalStateException("Cannot open login browser");
        });
        synchronized (this) {
            if (servers.get(name) != owner) { job.close(); return; }
            owner.loginJob = job;
        }
        try (job) { job.login(name); }
    }
    protected java.util.List<String> refreshDue() {
        return servers.values().stream().flatMap(s -> s.logins.refreshDue().stream()).toList();
    }
    protected void saveToken(String name, McpToken token) {
        loginState.get().tokens.save(name, token, "saved");
    }
    protected void scheduleLogin(Runnable task) { Job.create("MCP browser login", monitor -> { task.run(); }).schedule(); }
    private void scheduleRefresh() { refresh.schedule(30000); }
    public void refreshTokens() {
        for (String name : refreshDue()) {
            ServerState state;
            synchronized (this) {
                state = servers.get(name);
                if (state == null) continue;
                state.error = null;
            }
            detach(name, state);
            connectServer(state);
            notifyConnectionState();
        }
    }
    public void login(String name) {
        ServerState state;
        synchronized (this) {
            state = servers.get(name);
            if (state == null || state.waiting) return;
            state.waiting = true;
        }
        notifyConnectionState();
        scheduleLogin(() -> {
            try {
                loginState.set(state);
                performLogin(name);
                synchronized (this) {
                    if (servers.get(name) != state) { state.tokens.delete(name); return; }
                    state.error = null;
                    state.loginRequired = false;
                }
                connectServer(state);
                scheduleRefresh();
            } catch (Exception failure) {
                String error;
                synchronized (this) {
                    state.error = "MCP server '" + name + "' failed to login: OAuth2 login did not complete";
                    error = state.error;
                }
                Platform.getLog(McpConnectionService.class).log(
                        new Status(IStatus.ERROR, PeonConstants.PLUGIN_ID, error));
            } finally {
                loginState.remove();
                synchronized (this) { state.waiting = false; }
                notifyConnectionState();
            }
        });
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
        volatile boolean waiting;
        boolean connecting;
        final InMemoryMcpTokenStore tokens = new InMemoryMcpTokenStore();
        final McpOAuthLogins logins;
        ServerState(McpServerConfig config) {
            this.config = config;
            logins = new McpOAuthLogins(name -> config, tokens, Clock.systemUTC());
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
        if (McpPreferenceInitializer.isMcpEnabled() != enabled) {
            setMcpEnabledPreference(enabled);
        }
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
        synchronized (this) {
            if (desired.equals(lastApplied) && !persistOff) return;
            resetChangedServers(lastApplied, desired);
            lastApplied = desired;
            generation++;
        }
        if (persistOff) persistRawIntent(false);
        applyState(desired);
    }

    private void resetChangedServers(McpApplied previous, McpApplied desired) {
        for (var state : new ArrayList<>(servers.values())) {
            var configured = desired.servers().stream()
                    .filter(c -> c.name().equals(state.config.name()))
                    .findFirst().orElse(null);
            if (configured == null || !configured.equals(state.config)) {
                resetServerState(state);
            }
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
        McpApplied desired;
        long toggleGeneration;
        synchronized (this) {
            desired = desiredState(enabled).normalized();
            lastApplied = desired;
            toggleGeneration = ++generation;
        }
        persistRawIntent(desired.rawEnabled());
        synchronized (this) {
            if (generation != toggleGeneration) return;
        }
        applyState(desired);
    }

    public void mcpPreferencesSaved() {
        var stored = desiredState();
        boolean persistOff = stored.emptyIntentOn();
        var desired = stored.normalized();
        synchronized (this) {
            resetChangedServers(lastApplied, desired);
            lastApplied = desired;
            generation++;
            servers.values().forEach(state -> {
                if (state.service == null) {
                    asked.remove(state.config.name());
                    state.error = null;
                    state.loginRequired = false;
                    state.waiting = false;
                }
            });
        }
        if (persistOff) persistRawIntent(false);
        applyState(desired);
    }

    private void applyState(McpApplied desired) {
        if (desired.enabled()) connect();
        else disconnect();
    }

    public IStatus connectServers() {
        var stored = desiredState();
        if (stored.enabled()) {
            synchronized (this) { lastApplied = stored; }
        }
        var configured = stored.servers().stream()
                .filter(s -> !CodegraphServerFactory.NAME.equals(s.name())).toList();
        var removed = new ArrayList<ServerState>();
        synchronized (this) {
            for (String name : new ArrayList<>(servers.keySet())) {
                var current = servers.get(name);
                if (configured.stream().noneMatch(current.config::equals)) {
                    servers.remove(name);
                    removed.add(current);
                }
            }
        }
        for (var current : removed) detach(current.config.name(), current);
        var problems = new ArrayList<IStatus>();
        for (var config : configured) {
            ServerState state;
            synchronized (this) {
                if (!McpPreferenceInitializer.loadServers().contains(config)) continue;
                state = servers.computeIfAbsent(config.name(), ignored -> new ServerState(config));
            }
            if (state.service != null) continue;
            if (state.error == null) connectServer(state);
            if (state.error != null) problems.add(new Status(IStatus.ERROR, PeonConstants.PLUGIN_ID, state.error));
        }
        boolean connected = notifyConnectionState();
        for (var state : servers.values()) {
            boolean prompt;
            synchronized (this) {
                prompt = servers.get(state.config.name()) == state && state.loginRequired && asked.add(state.config.name());
                if (prompt) state.waiting = true;
            }
            if (prompt) {
                notifyConnectionState();
                prompter.ask(state.config.name(), accepted -> {
                    synchronized (this) {
                        if (servers.get(state.config.name()) != state) return;
                        state.waiting = false;
                    }
                    if (!accepted) notifyConnectionState();
                    if (accepted) login(state.config.name());
                });
            }
        }
        if (!problems.isEmpty()) return new MultiStatus(
                PeonConstants.PLUGIN_ID, 0, problems.toArray(IStatus[]::new),
                String.join("; ", problems.stream().map(IStatus::getMessage).toList()), null);
        return PeonConstants.okStatus(connected ? "MCP connected to "
                + servers.values().stream().filter(s -> s.service != null).count() + " server(s)"
                : "MCP disconnected (no servers configured)");
    }

    protected String diagnose(McpServerConfig config) { return new OAuthProbe().diagnose(config); }

    private void connectServer(ServerState state) {
        synchronized (this) {
            if (servers.get(state.config.name()) != state || state.connecting || state.service != null) return;
            state.connecting = true;
        }
        McpService service = null;
        try {
            var config = state.config;
            var token = state.tokens.find(config.name()).orElse(null);
            if (token != null && token.accessToken() != null) {
                var headers = new LinkedHashMap<>(config.headers());
                headers.put("Authorization", "Bearer " + token.accessToken());
                config = new McpServerConfig(config.name(), config.type(), config.url(), "", config.protocolVersion(),
                        config.command(), config.args(), config.envVars(), config.workingDirectory(), headers);
            }
            service = createMcpService(List.of(config));
            service.connect();
            boolean current;
            synchronized (this) {
                current = servers.get(state.config.name()) == state
                        && McpPreferenceInitializer.loadServers().contains(state.config);
                if (current) {
                    for (var registry : toolServices) registry.adoptMcpGroup("mcp-" + state.config.name(), service);
                    state.service = service;
                }
            }
            if (!current) service.disconnect();
        } catch (Exception failure) {
            if (service != null) {
                try { service.disconnect(); } catch (Exception ignored) {}
            }
            String reason = OAuthProbe.unauthorized(failure) ? diagnose(state.config) : failure.getMessage();
            state.loginRequired = reason != null && reason.startsWith("OAuth2 login required");
            var token = state.tokens.find(state.config.name()).orElse(null);
            if (token != null) {
                for (String secret : new String[] {token.accessToken(), token.refreshToken(), token.clientSecret()}) {
                    if (secret != null && !secret.isEmpty() && reason != null) reason = reason.replace(secret, "[REDACTED]");
                }
            }
            state.error = "MCP server '" + state.config.name() + "' failed to connect: " + reason;
        } finally {
            synchronized (this) { state.connecting = false; }
        }
    }

    public void connect() {
        Job.create("Connecting MCP servers", monitor -> { return connectServers(); }).schedule();
    }

    public void disconnect() {
        refresh.cancel();
        List<ServerState> removed;
        synchronized (this) {
            generation++;
            removed = List.copyOf(servers.values());
            servers.clear();
        }
        for (var state : removed) detach(state.config.name(), state);
        notifyConnectionState();
    }

    private void detach(String name, ServerState state) {
        if (state.loginJob != null) state.loginJob.close();
        McpService service;
        synchronized (this) {
            var current = servers.get(name);
            if (current == null || current == state) {
                for (var registry : toolServices) registry.disconnectMcp("mcp-" + name);
            }
            service = state.service;
            state.service = null;
        }
        if (service != null) service.disconnect();
    }

    public static boolean hasConfiguredServers() { return !McpPreferenceInitializer.loadServers().isEmpty(); }
    public static boolean isEnabled() { return hasConfiguredServers() && McpPreferenceInitializer.isMcpEnabled(); }
    public McpService createMcpService(List<McpServerConfig> configured) { return new McpService(configured); }
}
