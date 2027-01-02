package org.sterl.llmpeon.test;

import static org.junit.Assert.*;
import java.io.IOException;
import java.net.URI;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.*;
import org.junit.Test;
import org.sterl.llmpeon.mcp.oauth.LoopbackReceiver;
import org.sterl.llmpeon.mcp.oauth.McpOAuthLogins;
import org.sterl.llmpeon.parts.config.McpLoginJob;

public class McpLoginJobTest {
    private static final String REQUEST = "GET /?state=state&code=code HTTP/1.1\r\nHost: localhost\r\n\r\n";
    /**
     * The seam of {@link McpLoginJob}: every port the product asks for is recorded, every receiver binds the
     * next free one. The fixed fallback port therefore never has to be free on the runner — what is proven
     * about it is the number the product requested, never a socket on it. The uri is captured while the socket
     * is bound, because a closed receiver no longer knows its own port.
     */
    private static final class Receivers implements McpLoginJob.Receivers {
        final List<Integer> requested = new CopyOnWriteArrayList<>();
        private final List<String> uris = new CopyOnWriteArrayList<>();
        public LoopbackReceiver open(int port, Duration timeout) throws IOException {
            requested.add(port);
            var receiver = new LoopbackReceiver(0, timeout);
            uris.add(receiver.redirectUri());
            return receiver;
        }
        String lastUri() { return uris.get(uris.size() - 1); }
    }
    private static class Flow implements McpLoginJob.LoginFlow {
        String redirect;
        String completed;
        boolean fallback;
        public McpOAuthLogins.Start start(String server, String uri) {
            redirect = fallback ? McpOAuthLogins.FALLBACK_REDIRECT : uri;
            return new McpOAuthLogins.Start("state", "https://login.example", redirect);
        }
        public void complete(String server, String state, String callback) {
            assertEquals("arc1", server);
            assertEquals("state", state);
            completed = callback;
        }
    }
    @Test public void fallbackReceivesCallbackOnFixedPort() throws Exception {
        var flow = new Flow();
        flow.fallback = true;
        var receivers = new Receivers();
        var tab = new CompletableFuture[1];
        try (var job = new McpLoginJob(flow, url -> tab[0] = readAnswer(receivers.lastUri()), receivers)) {
            job.login("arc1");
            tab[0].get(5, TimeUnit.SECONDS);
            assertEquals(McpOAuthLogins.FALLBACK_REDIRECT, flow.redirect);
            assertEquals(List.of(0, McpOAuthLogins.FALLBACK_PORT), receivers.requested);
            assertEquals(receivers.lastUri() + "?state=state&code=code", flow.completed);
        }
    }
    // R-MCP6: the tab closes before the confirmation page is written — only the received callback decides the login.
    @Test public void abortedBrowserStillCompletesLogin() throws Exception {
        var flow = new Flow();
        flow.fallback = true;
        var receivers = new Receivers();
        var tab = new CompletableFuture[1];
        try (var job = new McpLoginJob(flow, url -> tab[0] = closeWithoutReading(receivers.lastUri()), receivers)) {
            job.login("arc1");
            tab[0].get(5, TimeUnit.SECONDS);
            assertEquals(receivers.lastUri() + "?state=state&code=code", flow.completed);
        }
    }
    @Test public void cancellationReleasesReceiverAndEndsLogin() throws Exception {
        var flow = new Flow();
        var opened = new CountDownLatch(1);
        var executor = Executors.newSingleThreadExecutor();
        try (var job = new McpLoginJob(flow, url -> opened.countDown())) {
            var running = executor.submit(() -> { job.login("arc1"); return null; });
            assertTrue(opened.await(5, TimeUnit.SECONDS));
            job.close();
            var failure = assertThrows(ExecutionException.class, () -> running.get(5, TimeUnit.SECONDS));
            assertTrue(failure.getCause() instanceof java.io.IOException);
            assertNull(flow.completed);
            try (var receiver = new org.sterl.llmpeon.mcp.oauth.LoopbackReceiver(
                    URI.create(flow.redirect).getPort(), java.time.Duration.ofSeconds(1))) {
                assertEquals(flow.redirect, receiver.redirectUri());
            }
        } finally { executor.shutdownNow(); }
    }
    /**
     * A browser tab has to run asynchronously: the login opens the browser on the very thread that later reads
     * the callback, so a tab reading its answer inline would wait for a response that cannot be sent yet.
     */
    private static CompletableFuture<Void> readAnswer(String redirect) {
        return CompletableFuture.runAsync(() -> {
            try (var socket = new Socket("127.0.0.1", URI.create(redirect).getPort())) {
                socket.getOutputStream().write(REQUEST.getBytes(StandardCharsets.US_ASCII));
                socket.getOutputStream().flush();
                var response = new String(socket.getInputStream().readAllBytes(), StandardCharsets.US_ASCII);
                assertTrue(response.startsWith("HTTP/1.1 200 OK"));
            } catch (Exception e) { throw new RuntimeException(e); }
        });
    }
    /**
     * Closes with FIN right after the request, the way a tab that jumps away or is closed behaves; the answer page
     * is then written to a socket that is already gone. The RST variant is proven deterministically in core
     * (LoopbackReceiverTest.respondsBestEffortWhenClientVanishes) — an RST may also drop the connection before
     * the receiver accepts it, which this end-to-end test must not depend on.
     */
    private static CompletableFuture<Void> closeWithoutReading(String redirect) {
        return CompletableFuture.runAsync(() -> {
            try (var socket = new Socket("127.0.0.1", URI.create(redirect).getPort())) {
                socket.getOutputStream().write(REQUEST.getBytes(StandardCharsets.US_ASCII));
                socket.getOutputStream().flush();
            } catch (Exception e) { throw new RuntimeException(e); }
        });
    }
}
