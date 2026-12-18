package org.sterl.llmpeon.mcp.oauth;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.stream.Collectors;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.sterl.llmpeon.mcp.McpServerConfig;

public final class McpOAuthClient implements AutoCloseable {
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private final JsonMapper mapper = new JsonMapper();

    JsonNode metadata(McpServerConfig config) {
        try {
            var request = HttpRequest.newBuilder(allowed(config.url())).timeout(Duration.ofSeconds(10)).GET();
            config.headers().forEach(request::header);
            var response = client.send(request.build(), HttpResponse.BodyHandlers.discarding());
            var matcher = java.util.regex.Pattern.compile("resource_metadata\\s*=\\s*\"([^\"]+)\"", java.util.regex.Pattern.CASE_INSENSITIVE)
                    .matcher(response.headers().firstValue("WWW-Authenticate").orElse(""));
            if (!matcher.find()) throw new Failure("MCP OAuth2 metadata unavailable");
            var resource = get(matcher.group(1));
            String issuer = resource.path("authorization_servers").path(0).asText();
            allowed(issuer);
            return get(issuer.replaceAll("/$", "") + "/.well-known/oauth-authorization-server");
        } catch (Failure failure) { throw failure; }
        catch (Exception failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new Failure("MCP OAuth2 metadata unavailable");
        }
    }

    JsonNode get(String url) { return send(HttpRequest.newBuilder(allowed(url)).GET()); }

    JsonNode register(String url, String redirect) {
        allowed(redirect);
        try {
            return send(HttpRequest.newBuilder(allowed(url)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(Map.of(
                            "redirect_uris", java.util.List.of(redirect), "client_name", "AI Factory",
                            "token_endpoint_auth_method", "none", "grant_types", java.util.List.of("authorization_code", "refresh_token"),
                            "response_types", java.util.List.of("code"))))));
        } catch (com.fasterxml.jackson.core.JsonProcessingException failure) {
            throw new Failure("MCP OAuth2 request failed");
        }
    }

    JsonNode token(String url, Map<String, String> fields) {
        return send(HttpRequest.newBuilder(allowed(url)).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(query(fields))));
    }

    private JsonNode send(HttpRequest.Builder request) {
        try {
            var bytes = new java.io.ByteArrayOutputStream();
            var response = client.send(request.timeout(Duration.ofSeconds(10)).build(),
                    HttpResponse.BodyHandlers.ofByteArrayConsumer(chunk -> chunk.ifPresent(value -> {
                        if (bytes.size() + value.length > 65536) throw new Failure("MCP OAuth2 response too large");
                        bytes.writeBytes(value);
                    })));
            var body = mapper.readTree(bytes.toByteArray());
            if (body == null) throw new Failure("MCP OAuth2 request failed");
            if (response.statusCode() / 100 != 2) {
                if ("invalid_client".equals(body.path("error").asText())) throw new InvalidClient();
                if ("invalid_grant".equals(body.path("error").asText())) throw new InvalidGrant();
                if (java.util.Set.of("invalid_redirect_uri", "invalid_client_metadata").contains(body.path("error").asText())) throw new RedirectRejected();
                throw new Failure("MCP OAuth2 request failed");
            }
            return body;
        } catch (Failure failure) { throw failure; }
        catch (Exception failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new Failure("MCP OAuth2 request failed");
        }
    }

    static URI allowed(String url) {
        URI uri;
        try { uri = URI.create(url); } catch (Exception failure) { throw new Failure("Invalid OAuth2 URL"); }
        if (uri.getHost() == null || uri.getUserInfo() != null || !("https".equals(uri.getScheme())
                || "http".equals(uri.getScheme()) && java.util.Set.of("localhost", "127.0.0.1", "[::1]").contains(uri.getHost())))
            throw new Failure("Invalid OAuth2 URL");
        return uri;
    }

    static String query(Map<String, String> fields) {
        return fields.entrySet().stream().map(e -> encode(e.getKey()) + "=" + encode(e.getValue())).collect(Collectors.joining("&"));
    }
    private static String encode(String text) { return URLEncoder.encode(text, StandardCharsets.UTF_8); }
    public static class Failure extends RuntimeException { public Failure(String message) { super(message); } }
    public static final class InvalidClient extends Failure { public InvalidClient() { super("MCP OAuth2 client rejected"); } }
    public static final class InvalidGrant extends Failure { public InvalidGrant() { super("MCP OAuth2 login required"); } }
    public static final class RedirectRejected extends Failure { public RedirectRejected() { super("MCP OAuth2 redirect rejected"); } }
    @Override public void close() { client.close(); }
}
