package org.sterl.llmpeon.mcp.oauth;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;
import com.fasterxml.jackson.databind.json.JsonMapper;

public final class FakeMcpServer implements AutoCloseable {
    private volatile String authenticate;
    private volatile boolean unauthorized;
    private volatile boolean hanging;
    private volatile boolean holdingSubscriptions;
    private final java.util.concurrent.CountDownLatch subscriptionAccepted = new java.util.concurrent.CountDownLatch(1);
    private final java.util.concurrent.ExecutorService requests = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor();
    private final java.util.concurrent.CountDownLatch accepted = new java.util.concurrent.CountDownLatch(1);
    private final java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
    private final HttpServer server;
    private final JsonMapper mapper = new JsonMapper();
    private final Map<String, AtomicInteger> counts = new ConcurrentHashMap<>();
    private final Map<String, String> headers = new ConcurrentHashMap<>();

    public FakeMcpServer(String... tools) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/mcp", exchange -> {
            try (exchange) {
                if (hanging) {
                    accepted.countDown();
                    try { release.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                    return;
                }
                if (unauthorized) {
                    counts.computeIfAbsent("unauthorized", key -> new AtomicInteger()).incrementAndGet();
                    exchange.getRequestHeaders().forEach((name, values) -> headers.put(name.toLowerCase(), values.getFirst()));
                    if (authenticate != null) exchange.getResponseHeaders().set("WWW-Authenticate", authenticate);
                    exchange.sendResponseHeaders(401, -1);
                    return;
                }
                if (!exchange.getRequestMethod().equals("POST")) {
                    exchange.sendResponseHeaders(405, -1);
                    return;
                }
                exchange.getRequestHeaders().forEach((name, values) -> headers.put(name.toLowerCase(), values.getFirst()));
                var request = mapper.readTree(exchange.getRequestBody());
                String method = request.path("method").asText();
                if (holdingSubscriptions && method.equals("subscriptions/listen")) {
                    subscriptionAccepted.countDown();
                    try { release.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                    return;
                }
                if (method.equals("server/discover")) method = "initialize";
                counts.computeIfAbsent(method, key -> new AtomicInteger()).incrementAndGet();
                if (!request.has("id")) {
                    exchange.sendResponseHeaders(202, -1);
                    return;
                }
                Object result = switch (method) {
                    case "initialize" -> Map.of("protocolVersion", "2024-11-05", "capabilities", Map.of("tools", Map.of()),
                            "serverInfo", Map.of("name", "fixture", "version", "1"));
                    case "tools/list" -> Map.of("tools", List.of(tools).stream().map(name -> Map.of("name", name,
                            "description", name, "inputSchema", Map.of("type", "object"))).toList());
                    case "tools/call" -> Map.of("content", List.of(Map.of("type", "text", "text", "found")));
                    default -> Map.of();
                };
                byte[] body = mapper.writeValueAsString(Map.of("jsonrpc", "2.0", "id", request.get("id"), "result", result))
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.setExecutor(requests);
        server.start();
    }

    public void authorized() { unauthorized = false; }
    public void unauthorized(String metadataUrl) {
        unauthorized = true;
        authenticate = metadataUrl == null ? null : "Bearer resource_metadata=\"" + metadataUrl + "\"";
    }
    public String metadata(int status, String body) {
        server.createContext("/metadata", exchange -> {
            try (exchange) {
                counts.computeIfAbsent("metadata", key -> new AtomicInteger()).incrementAndGet();
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.getResponseHeaders().set("Location", url().replace("/mcp", "/login"));
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        return url().replace("/mcp", "/metadata");
    }
    public String url() { return "http://127.0.0.1:" + server.getAddress().getPort() + "/mcp"; }
    public int count(String method) { return counts.getOrDefault(method, new AtomicInteger()).get(); }
    public int requestCount() { return counts.values().stream().mapToInt(AtomicInteger::get).sum(); }
    public String lastHeader(String name) { return headers.get(name.toLowerCase()); }
    public void resetRequests() { counts.clear(); headers.clear(); }
    public void hang() { hanging = true; }
    public void holdSubscriptions() { holdingSubscriptions = true; }
    public boolean awaitSubscription() throws InterruptedException { return subscriptionAccepted.await(10, java.util.concurrent.TimeUnit.SECONDS); }
    public boolean awaitRequest() throws InterruptedException { return accepted.await(10, java.util.concurrent.TimeUnit.SECONDS); }
    @Override public void close() { release.countDown(); server.stop(0); requests.shutdownNow(); }
}
