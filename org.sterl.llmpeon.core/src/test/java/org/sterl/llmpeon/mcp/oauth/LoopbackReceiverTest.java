package org.sterl.llmpeon.mcp.oauth;

import static org.assertj.core.api.Assertions.*;
import java.net.Socket;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class LoopbackReceiverTest {
    @Test void receivesCodeOnce() throws Exception {
        try (var receiver = new LoopbackReceiver(0, Duration.ofSeconds(5));
                var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var result = executor.submit(() -> { return receiver.receive(); });
            int port = receiver.localAddress().getPort();
            try (var socket = new Socket("127.0.0.1", port)) {
                socket.getOutputStream().write("GET /?state=s&code=c HTTP/1.1\r\nHost: localhost\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                assertThat(new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8))
                        .contains("HTTP/1.1 200 OK", "Login complete.");
            }
            assertThat(result.get()).isEqualTo(new OAuthCallback("s", "c"));
            assertThatThrownBy(() -> new Socket("127.0.0.1", port)).isInstanceOf(java.net.ConnectException.class);
        }
    }
    @Test void rejectsMissingCode() throws Exception {
        try (var receiver = new LoopbackReceiver(0, Duration.ofSeconds(5));
                var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var result = executor.submit(() -> { return receiver.receive(); });
            try (var socket = new Socket("127.0.0.1", receiver.localAddress().getPort())) {
                socket.getOutputStream().write("GET /?state=s HTTP/1.1\r\nHost: localhost\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                assertThatThrownBy(result::get).hasCauseInstanceOf(McpOAuthClient.Failure.class);
            }
        }
    }
    @Test void foreignStateDoesNotEndLogin() throws Exception {
        try (var receiver = new LoopbackReceiver(0, Duration.ofSeconds(5));
                var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var result = executor.submit(() -> receiver.receive("expected"));
            for (String state : new String[] {"foreign", "expected"}) {
                try (var socket = new Socket("127.0.0.1", receiver.localAddress().getPort())) {
                    socket.getOutputStream().write(("GET /?state=" + state + "&code=c HTTP/1.1\r\nHost: localhost\r\n\r\n")
                            .getBytes(StandardCharsets.US_ASCII));
                    socket.getInputStream().readAllBytes();
                }
            }
            assertThat(result.get()).isEqualTo(new OAuthCallback("expected", "c"));
        }
    }
    // R-MCP6: state+code are complete; a peer that vanishes before the answer page is written must not fail the login.
    @Test void respondsBestEffortWhenClientVanishes() throws Exception {
        try (var receiver = new LoopbackReceiver(0, Duration.ofSeconds(5));
                var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var result = executor.submit(() -> receiver.receive("s"));
            try (var socket = new Socket()) {
                socket.setSoLinger(true, 0); // RST instead of FIN: gone while the answer is written
                socket.connect(receiver.localAddress());
                socket.getOutputStream().write("GET /?state=s&code=c HTTP/1.1\r\nHost: localhost\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                socket.getOutputStream().flush();
            }
            assertThat(result.get()).isEqualTo(new OAuthCallback("s", "c"));
        }
    }
    @Test void timesOut() throws Exception {
        try (var receiver = new LoopbackReceiver(0, Duration.ofMillis(100))) {
            assertThatThrownBy(receiver::receive).isInstanceOf(java.net.SocketTimeoutException.class);
        }
    }
    @Test void bindsLoopbackOnly() throws Exception {
        try (var receiver = new LoopbackReceiver(0, Duration.ofSeconds(5))) {
            assertThat(receiver.localAddress().getAddress().getHostAddress()).isEqualTo("127.0.0.1");
        }
    }
}
