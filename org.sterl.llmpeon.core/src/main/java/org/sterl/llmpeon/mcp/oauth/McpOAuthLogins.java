package org.sterl.llmpeon.mcp.oauth;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.List;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.security.SecureRandom;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import com.fasterxml.jackson.databind.JsonNode;
import org.sterl.llmpeon.mcp.McpServerConfig;

public final class McpOAuthLogins implements AutoCloseable {
    public static final int FALLBACK_PORT = 33418;
    public static final String FALLBACK_REDIRECT = "http://127.0.0.1:" + FALLBACK_PORT + "/";
    public record Start(String state, String authorizeUrl, String redirectUri) {}
    public static class MissingState extends RuntimeException {}
    private record Pending(String server, String verifier, String redirect, String clientId,
            String secret, JsonNode metadata, Instant expires) {}
    private final Function<String, McpServerConfig> servers;
    private final McpTokenStore tokens;
    private final Clock clock;
    private final McpOAuthClient client = new McpOAuthClient();
    private final Map<String, Pending> pending = new ConcurrentHashMap<>();

    public McpOAuthLogins(Function<String, McpServerConfig> servers, McpTokenStore tokens, Clock clock) {
        this.servers = servers; this.tokens = tokens; this.clock = clock;
    }

    public synchronized Start start(String server, String redirect) {
        McpOAuthClient.allowed(redirect);
        var metadata = client.metadata(servers.apply(server));
        var stored = tokens.find(server).orElse(null);
        String id;
        String secret;
        if (stored != null) { id = stored.clientId(); secret = stored.clientSecret(); }
        else {
            JsonNode registration;
            try { registration = client.register(metadata.path("registration_endpoint").asText(), redirect); }
            catch (McpOAuthClient.RedirectRejected failure) {
                redirect = FALLBACK_REDIRECT;
                registration = client.register(metadata.path("registration_endpoint").asText(), redirect);
            }
            id = registration.path("client_id").asText();
            secret = nullable(registration, "client_secret");
        }
        String state = random();
        String verifier = random();
        pending.entrySet().removeIf(e -> !e.getValue().expires().isAfter(clock.instant()));
        pending.put(state, new Pending(server, verifier, redirect, id, secret, metadata, clock.instant().plusSeconds(600)));
        var params = new LinkedHashMap<String, String>();
        params.put("response_type", "code"); params.put("client_id", id); params.put("redirect_uri", redirect);
        params.put("state", state); params.put("code_challenge_method", "S256"); params.put("code_challenge", challenge(verifier));
        var scopes = metadata.path("scopes_supported");
        if (scopes.isArray() && !scopes.isEmpty()) {
            var values = new ArrayList<String>(); scopes.forEach(s -> values.add(s.asText()));
            params.put("scope", String.join(" ", values));
        }
        String url = metadata.path("authorization_endpoint").asText();
        McpOAuthClient.allowed(url);
        return new Start(state, url + (url.contains("?") ? "&" : "?") + McpOAuthClient.query(params), redirect);
    }

    public synchronized void complete(String server, String state, String code) {
        var login = pending.get(state);
        if (login == null || !login.server().equals(server) || !login.expires().isAfter(clock.instant())) throw new MissingState();
        code = OAuthCallback.extract(code, state);
        pending.remove(state);
        var fields = credentials(login.clientId(), login.secret());
        fields.put("grant_type", "authorization_code"); fields.put("code", code);
        fields.put("redirect_uri", login.redirect()); fields.put("code_verifier", login.verifier());
        JsonNode response;
        try { response = client.token(login.metadata().path("token_endpoint").asText(), fields); }
        catch (McpOAuthClient.InvalidClient failure) {
            var registration = client.register(login.metadata().path("registration_endpoint").asText(), login.redirect());
            tokens.save(server, new McpToken(null, null, Instant.EPOCH, registration.path("client_id").asText(),
                    nullable(registration, "client_secret")), "saved");
            throw new McpOAuthClient.Failure("MCP OAuth2 client renewed; start login again");
        }
        tokens.save(server, token(response, login.clientId(), login.secret(), null), "saved");
    }

    public synchronized List<String> refreshDue() {
        var changed = new ArrayList<String>();
        try {
            for (var entry : tokens.all().entrySet()) {
                var token = entry.getValue();
                if (token.accessToken() == null || token.expiresAt().isAfter(clock.instant().plusSeconds(60))) continue;
                try {
                    if (token.refreshToken() == null) throw new McpOAuthClient.InvalidGrant();
                    var metadata = client.metadata(servers.apply(entry.getKey()));
                    var fields = credentials(token.clientId(), token.clientSecret());
                    fields.put("grant_type", "refresh_token"); fields.put("refresh_token", token.refreshToken());
                    var response = client.token(metadata.path("token_endpoint").asText(), fields);
                    tokens.save(entry.getKey(), token(response, token.clientId(), token.clientSecret(), token.refreshToken()), "refreshed");
                } catch (McpOAuthClient.InvalidClient failure) {
                    var metadata = client.metadata(servers.apply(entry.getKey()));
                    var registered = client.register(metadata.path("registration_endpoint").asText(), FALLBACK_REDIRECT);
                    tokens.save(entry.getKey(), new McpToken(null, null, Instant.EPOCH, registered.path("client_id").asText(),
                            nullable(registered, "client_secret")), "refreshed");
                } catch (McpOAuthClient.InvalidGrant failure) {
                    tokens.save(entry.getKey(), new McpToken(null, null, Instant.EPOCH,
                            token.clientId(), token.clientSecret()), "refreshed");
                } catch (RuntimeException failure) { continue; }
                changed.add(entry.getKey());
            }
        } catch (RuntimeException ignored) {
            // Retry on the next tick without exposing provider or store contents.
        }
        return List.copyOf(changed);
    }

    private McpToken token(JsonNode response, String id, String secret, String oldRefresh) {
        String access = nullable(response, "access_token");
        if (access == null) throw new McpOAuthClient.Failure("MCP OAuth2 token unavailable");
        String refresh = nullable(response, "refresh_token");
        return new McpToken(access, refresh == null ? oldRefresh : refresh,
                clock.instant().plusSeconds(response.path("expires_in").asLong(3600)), id, secret);
    }
    private static LinkedHashMap<String, String> credentials(String id, String secret) {
        var fields = new LinkedHashMap<String, String>(); fields.put("client_id", id);
        if (secret != null) fields.put("client_secret", secret);
        return fields;
    }
    private static String nullable(JsonNode node, String key) {
        String value = node.path(key).asText(""); return value.isEmpty() ? null : value;
    }
    private static String random() {
        byte[] bytes = new byte[32]; new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
    private static String challenge(String verifier) {
        try { return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256")
                .digest(verifier.getBytes(StandardCharsets.US_ASCII))); }
        catch (Exception failure) { throw new IllegalStateException("PKCE unavailable"); }
    }
    @Override public void close() { client.close(); pending.clear(); }
}
