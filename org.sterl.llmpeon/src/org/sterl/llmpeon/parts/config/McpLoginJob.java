package org.sterl.llmpeon.parts.config;

import java.io.IOException;
import java.time.Duration;
import java.util.function.Consumer;
import org.sterl.llmpeon.mcp.oauth.LoopbackReceiver;
import org.sterl.llmpeon.mcp.oauth.McpOAuthLogins;

public final class McpLoginJob implements AutoCloseable {
    private static final Duration TIMEOUT = Duration.ofMinutes(10);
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
    /**
     * Builds the callback receiver of a login: the seam that lets a test bind its own socket instead of
     * waiting for a fixed port to be free. Production always passes {@link LoopbackReceiver#new}, so which
     * port the product asks for stays the product's decision — the test only records it.
     */
    @FunctionalInterface
    public interface Receivers {
        LoopbackReceiver open(int port, Duration timeout) throws IOException;
    }
    private final LoginFlow logins;
    private final Consumer<String> browser;
    private final Receivers receivers;

    public McpLoginJob(McpOAuthLogins logins, Consumer<String> browser) {
        this(new LoginFlow() {
            public McpOAuthLogins.Start start(String server, String redirect) { return logins.start(server, redirect); }
            public void complete(String server, String state, String callback) { logins.complete(server, state, callback); }
        }, browser);
    }
    public McpLoginJob(LoginFlow logins, Consumer<String> browser) {
        this(logins, browser, LoopbackReceiver::new);
    }
    public McpLoginJob(LoginFlow logins, Consumer<String> browser, Receivers receivers) {
        this.logins = logins;
        this.browser = browser;
        this.receivers = receivers;
    }

    public void login(String server) throws Exception {
        try (var receiver = receivers.open(0, TIMEOUT)) {
            activate(receiver);
            var start = logins.start(server, receiver.redirectUri());
            if (start.redirectUri().equals(receiver.redirectUri())) {
                receive(server, start, receiver);
            } else {
                receiver.close();
                try (var fallback = receivers.open(McpOAuthLogins.FALLBACK_PORT, TIMEOUT)) {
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
