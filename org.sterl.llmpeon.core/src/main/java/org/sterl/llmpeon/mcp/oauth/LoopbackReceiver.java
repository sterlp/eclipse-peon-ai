package org.sterl.llmpeon.mcp.oauth;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

public final class LoopbackReceiver implements AutoCloseable {
    private final ServerSocket server;
    private final int timeoutMillis;

    public LoopbackReceiver(int port, Duration timeout) throws IOException {
        timeoutMillis = Math.toIntExact(timeout.toMillis());
        if (timeoutMillis <= 0) throw new IllegalArgumentException("Positive timeout required");
        server = new ServerSocket();
        try {
            server.bind(new InetSocketAddress("127.0.0.1", port));
            server.setSoTimeout(timeoutMillis);
        } catch (IOException failure) { server.close(); throw failure; }
    }
    public String redirectUri() { return "http://127.0.0.1:" + server.getLocalPort() + "/"; }
    public InetSocketAddress localAddress() { return (InetSocketAddress) server.getLocalSocketAddress(); }
    public OAuthCallback receive() throws IOException { return receive(null); }
    public OAuthCallback receive(String expectedState) throws IOException {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        try (server) {
            while (true) {
                long remainingAccept = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                if (remainingAccept <= 0) throw new java.net.SocketTimeoutException("OAuth2 callback timed out");
                server.setSoTimeout((int) Math.max(1, remainingAccept));
                try (var socket = server.accept()) {
            var input = socket.getInputStream();
            var line = new StringBuilder();
            while (line.length() < 8192) {
                long remaining = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                if (remaining <= 0) throw new java.net.SocketTimeoutException("OAuth2 callback timed out");
                socket.setSoTimeout((int) Math.min(Integer.MAX_VALUE, Math.max(1, remaining)));
                int value = input.read();
                if (value == -1) throw new IOException("Invalid OAuth2 callback request");
                if (value == '\n') break;
                line.append((char) value);
            }
            var parts = line.toString().trim().split(" ");
            if (parts.length != 3 || !"GET".equals(parts[0]) || !parts[1].startsWith("/?")
                    || !parts[2].startsWith("HTTP/")) throw new IOException("Invalid OAuth2 callback request");
            int headerBytes = 0;
            int matched = 0;
            while (matched < 2) {
                long remaining = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                if (remaining <= 0) throw new java.net.SocketTimeoutException("OAuth2 callback timed out");
                socket.setSoTimeout((int) Math.min(Integer.MAX_VALUE, Math.max(1, remaining)));
                int value = input.read();
                if (value < 0 || ++headerBytes > 65536) throw new IOException("Invalid OAuth2 callback request");
                if (value == '\n') matched++; else if (value != '\r') matched = 0;
            }
            OAuthCallback callback = OAuthCallback.parse(redirectUri() + parts[1].substring(1));
            if (expectedState != null && !expectedState.equals(callback.state())) continue;
            respondLoginComplete(socket);
            return callback;
                }
            }
        }
    }
    /**
     * R-MCP6 (org.sterl.llmpeon.core/docs/mcp.md): state and code are complete at this point, so whether the
     * confirmation page still reaches the browser is irrelevant. Does not close the socket — the caller's
     * try-with-resources owns it.
     */
    private static void respondLoginComplete(Socket socket) {
        try {
            byte[] body = "<html><body>Login complete. You may close this window.</body></html>".getBytes(StandardCharsets.UTF_8);
            var out = socket.getOutputStream();
            out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n"
                    + "Cache-Control: no-store\r\nConnection: close\r\nContent-Length: " + body.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.write(body);
            out.flush();
        } catch (IOException ignored) {
            // The peer may already be gone; only the received callback decides the login, never this write.
        }
    }
    @Override public void close() throws IOException { server.close(); }
}
