package org.sterl.llmpeon.parts.config;

import java.time.Duration;
import java.util.function.Consumer;
import org.sterl.llmpeon.mcp.oauth.LoopbackReceiver;
import org.sterl.llmpeon.mcp.oauth.McpOAuthLogins;

public final class McpLoginJob implements AutoCloseable {
    private volatile LoopbackReceiver active;
    private volatile boolean cancelled;
    @Override public void close() {
        cancelled = true;
        var receiver = active;
        if (receiver != null) try { receiver.close(); } catch (Exception ignored) {}
    }
    private void activate(LoopbackReceiver receiver) throws Exception {
        active = receiver;
        if (cancelled) { receiver.close(); throw new IllegalStateException("Login cancelled"); }
    }
    public interface LoginFlow {
        McpOAuthLogins.Start start(String server, String redirect);
        void complete(String server, String state, String callback);
    }
    private final LoginFlow logins;
    private final Consumer<String> browser;

    public McpLoginJob(McpOAuthLogins logins, Consumer<String> browser) {
        this(new LoginFlow() {
            public McpOAuthLogins.Start start(String server, String redirect) { return logins.start(server, redirect); }
            public void complete(String server, String state, String callback) { logins.complete(server, state, callback); }
        }, browser);
    }
    public McpLoginJob(LoginFlow logins, Consumer<String> browser) {
        this.logins = logins;
        this.browser = browser;
    }

    public void login(String server) throws Exception {
        try (var receiver = new LoopbackReceiver(0, Duration.ofMinutes(10))) {
            activate(receiver);
            var start = logins.start(server, receiver.redirectUri());
            if (start.redirectUri().equals(receiver.redirectUri())) {
                receive(server, start, receiver);
            } else {
                receiver.close();
                try (var fallback = new LoopbackReceiver(McpOAuthLogins.FALLBACK_PORT, Duration.ofMinutes(10))) {
                    activate(fallback);
                    receive(server, start, fallback);
                }
            }
        }
    }

    private void receive(String server, McpOAuthLogins.Start start, LoopbackReceiver receiver) throws Exception {
        browser.accept(start.authorizeUrl());
        var callback = receiver.receive(start.state());
        logins.complete(server, start.state(), receiver.redirectUri() + "?state="
                + java.net.URLEncoder.encode(callback.state(), java.nio.charset.StandardCharsets.UTF_8)
                + "&code=" + java.net.URLEncoder.encode(callback.code(), java.nio.charset.StandardCharsets.UTF_8));
    }
}
