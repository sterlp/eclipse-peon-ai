package org.sterl.llmpeon.mcp.oauth;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.ArrayList;
import java.util.List;
import com.fasterxml.jackson.databind.json.JsonMapper;

final class FakeOAuthServer implements AutoCloseable {
    private final HttpServer server;
    private final JsonMapper mapper = new JsonMapper();
    final List<String> redirects = new ArrayList<>();
    volatile boolean loopbackOnly;
    volatile boolean failToken;
    volatile int refreshes;
    volatile Map<String, String> lastToken = Map.of();
    final FakeMcpServer mcp;
    private volatile Map<String, String> authorization = Map.of();

    void authorize(String url) throws Exception {
        try (var client = java.net.http.HttpClient.newHttpClient()) {
            var response = client.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(url)).GET().build(),
                    java.net.http.HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) throw new IllegalStateException("Authorization rejected");
        }
    }

    private static Map<String, String> params(String text) {
        var values = new LinkedHashMap<String, String>();
        for (String part : text.split("&")) {
            var pair = part.split("=", 2);
            values.put(URLDecoder.decode(pair[0], StandardCharsets.UTF_8), URLDecoder.decode(pair[1], StandardCharsets.UTF_8));
        }
        return values;
    }

    private boolean validCode(Map<String, String> values) {
        try {
            var challenge = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                    java.security.MessageDigest.getInstance("SHA-256").digest(values.get("code_verifier").getBytes(StandardCharsets.US_ASCII)));
            return "S256".equals(authorization.get("code_challenge_method"))
                    && challenge.equals(authorization.get("code_challenge"))
                    && values.get("redirect_uri").equals(authorization.get("redirect_uri"));
        } catch (Exception failure) { return false; }
    }

    FakeOAuthServer(FakeMcpServer mcp) throws Exception {
        this.mcp = mcp;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/.well-known/oauth-authorization-server", e -> {
            try (e) { respond(e, 200, mapper.writeValueAsString(Map.of("authorization_endpoint", url() + "/authorize",
                    "token_endpoint", url() + "/token", "registration_endpoint", url() + "/register",
                    "scopes_supported", List.of("read", "write")))); }
        });
        server.createContext("/register", e -> {
            try (e) {
                String redirect = mapper.readTree(e.getRequestBody()).path("redirect_uris").get(0).asText();
                redirects.add(redirect);
                boolean rejected = loopbackOnly && !redirect.startsWith("http://127.0.0.1:33418/");
                respond(e, rejected ? 400 : 200, rejected ? "{\"error\":\"invalid_redirect_uri\"}"
                        : "{\"client_id\":\"client\",\"client_secret\":\"client-private\"}");
            }
        });
        server.createContext("/authorize", e -> {
            try (e) {
                authorization = params(e.getRequestURI().getRawQuery());
                respond(e, redirects.contains(authorization.get("redirect_uri")) ? 200 : 400, "{}");
            }
        });
        server.createContext("/token", e -> {
            try (e) {
                var values = new LinkedHashMap<String, String>();
                for (String part : new String(e.getRequestBody().readAllBytes(), StandardCharsets.UTF_8).split("&")) {
                    var pair = part.split("=", 2);
                    values.put(URLDecoder.decode(pair[0], StandardCharsets.UTF_8), URLDecoder.decode(pair[1], StandardCharsets.UTF_8));
                }
                lastToken = values;
                if (failToken) { respond(e, 400, "{\"error_description\":\"access-private refresh-private client-private\"}"); return; }
                boolean refresh = "refresh_token".equals(values.get("grant_type"));
                if (!refresh && !validCode(values)) { respond(e, 400, "{\"error\":\"invalid_grant\"}"); return; }
                if (refresh) refreshes++;
                mcp.authorized();
                respond(e, 200, "{\"access_token\":\"" + (refresh ? "new-private" : "access-private")
                        + "\",\"refresh_token\":\"refresh-private\",\"expires_in\":120}");
            }
        });
        server.start();
        mcp.unauthorized(mcp.metadata(200, "{\"authorization_servers\":[\"" + url() + "\"]}"));
    }
    String url() { return "http://127.0.0.1:" + server.getAddress().getPort(); }
    private void respond(com.sun.net.httpserver.HttpExchange e, int status, String text) throws java.io.IOException {
        byte[] body = text.getBytes(StandardCharsets.UTF_8);
        e.getResponseHeaders().set("Content-Type", "application/json");
        e.sendResponseHeaders(status, body.length); e.getResponseBody().write(body);
    }
    @Override public void close() { server.stop(0); }
}
