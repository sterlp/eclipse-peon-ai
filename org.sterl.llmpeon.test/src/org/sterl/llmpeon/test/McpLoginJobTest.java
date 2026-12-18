package org.sterl.llmpeon.test;

import static org.junit.Assert.*;
import java.net.URI;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import org.junit.Test;
import org.sterl.llmpeon.mcp.oauth.McpOAuthLogins;
import org.sterl.llmpeon.parts.config.McpLoginJob;

public class McpLoginJobTest {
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
        try (var job = new McpLoginJob(flow, url -> send(flow.redirect))) {
            job.login("arc1");
            assertEquals(McpOAuthLogins.FALLBACK_REDIRECT, flow.redirect);
            assertEquals(flow.redirect + "?state=state&code=code", flow.completed);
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
    private static void send(String redirect) {
        try (var socket = new Socket("127.0.0.1", URI.create(redirect).getPort())) {
            socket.getOutputStream().write("GET /?state=state&code=code HTTP/1.1\r\nHost: localhost\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
        } catch (Exception e) { throw new AssertionError(e); }
    }
}
