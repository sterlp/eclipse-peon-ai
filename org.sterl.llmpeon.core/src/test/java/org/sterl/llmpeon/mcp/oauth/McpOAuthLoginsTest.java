package org.sterl.llmpeon.mcp.oauth;

import static org.assertj.core.api.Assertions.*;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.sterl.llmpeon.mcp.McpServerConfig;
import org.sterl.llmpeon.mcp.McpService;
import java.util.Map;

class McpOAuthLoginsTest {
    private final InMemoryMcpTokenStore tokens = new InMemoryMcpTokenStore();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-17T00:00:00Z"), ZoneOffset.UTC);
    private McpOAuthLogins logins(FakeMcpServer server) {
        return new McpOAuthLogins(name -> new McpServerConfig(name, null, server.url()), tokens, clock);
    }
    private void login(McpOAuthLogins logins, FakeOAuthServer oauth) throws Exception {
        var start = logins.start("arc1", "http://127.0.0.1:45678/");
        oauth.authorize(start.authorizeUrl());
        logins.complete("arc1", start.state(), "code");
    }
    private void makeDue(FakeMcpServer server) {
        var token = tokens.find("arc1").orElseThrow();
        tokens.save("arc1", new McpToken(token.accessToken(), token.refreshToken(), clock.instant().plusSeconds(60),
                token.clientId(), token.clientSecret()), "saved");
        server.unauthorized(server.url().replace("/mcp", "/metadata"));
    }
    @Test void rejectsUnsafeUrls() {
        for (String url : java.util.List.of("http://remote.example/mcp", "file:///tmp/mcp")) {
            assertThatThrownBy(() -> McpOAuthClient.allowed(url)).isInstanceOf(McpOAuthClient.Failure.class);
        }
    }
    @Test void loginStoresToken() throws Exception {
        try (var server = new FakeMcpServer("search"); var oauth = new FakeOAuthServer(server); var logins = logins(server)) {
            login(logins, oauth);
            var token = tokens.find("arc1").orElseThrow();
            assertThat(token.accessToken()).isEqualTo("access-private");
            assertThat(token.toString()).isEqualTo("McpToken[REDACTED]");
            var config = new McpServerConfig("arc1", null, server.url(), null, null, null, null, null, null,
                    Map.of("Authorization", "Bearer " + token.accessToken()));
            assertThat(McpService.testConnect(config)).contains("search");
            assertThat(server.lastHeader("Authorization")).isEqualTo("Bearer access-private");
        }
    }
    @Test void refreshDueRenewsToken() throws Exception {
        try (var server = new FakeMcpServer(); var oauth = new FakeOAuthServer(server); var logins = logins(server)) {
            login(logins, oauth);
            makeDue(server);
            assertThat(logins.refreshDue()).containsExactly("arc1");
            assertThat(tokens.find("arc1").orElseThrow().accessToken()).isEqualTo("new-private");
            assertThat(oauth.refreshes).isEqualTo(1);
            assertThat(logins.refreshDue()).isEmpty();
        }
    }
    @Test void invalidGrantDropsToken() throws Exception {
        try (var server = new FakeMcpServer(); var oauth = new FakeOAuthServer(server); var logins = logins(server)) {
            login(logins, oauth);
            makeDue(server);
            var token = tokens.find("arc1").orElseThrow();
            tokens.save("arc1", new McpToken(token.accessToken(), null, token.expiresAt(), token.clientId(), token.clientSecret()), "saved");
            assertThat(logins.refreshDue()).containsExactly("arc1");
            assertThat(tokens.find("arc1")).contains(new McpToken(null, null, Instant.EPOCH, token.clientId(), token.clientSecret()));
        }
    }
    @Test void redirectRejectedFallsBackToFixedPort() throws Exception {
        try (var server = new FakeMcpServer(); var oauth = new FakeOAuthServer(server); var logins = logins(server)) {
            oauth.loopbackOnly = true;
            var start = logins.start("arc1", "http://127.0.0.1:45678/");
            assertThat(oauth.redirects).containsExactly("http://127.0.0.1:45678/", "http://127.0.0.1:33418/");
            assertThat(start.redirectUri()).isEqualTo(McpOAuthLogins.FALLBACK_REDIRECT);
            oauth.authorize(start.authorizeUrl());
            logins.complete("arc1", start.state(), start.redirectUri() + "?state=" + start.state() + "&code=code");
            assertThat(tokens.find("arc1")).isPresent();
            assertThatThrownBy(() -> logins.complete("arc1", start.state(), "code")).isInstanceOf(McpOAuthLogins.MissingState.class);
        }
    }
    @Test void errorsDoNotLeakSecrets() throws Exception {
        try (var server = new FakeMcpServer(); var oauth = new FakeOAuthServer(server); var logins = logins(server)) {
            var start = logins.start("arc1", "https://factory.example/ui/mcp-callback/arc1");
            oauth.failToken = true;
            assertThatThrownBy(() -> logins.complete("arc1", start.state(), "code"))
                    .isInstanceOf(McpOAuthClient.Failure.class).hasMessage("MCP OAuth2 request failed").hasNoCause();
        }
    }
    @Test void transientRefreshFailureKeepsTokenAndRetries() throws Exception {
        try (var server = new FakeMcpServer(); var oauth = new FakeOAuthServer(server); var logins = logins(server)) {
            login(logins, oauth);
            makeDue(server);
            var due = tokens.find("arc1").orElseThrow();
            oauth.failToken = true;
            assertThat(logins.refreshDue()).isEmpty();
            assertThat(tokens.find("arc1")).contains(due);
            oauth.failToken = false;
            assertThat(logins.refreshDue()).containsExactly("arc1");
            assertThat(tokens.find("arc1").orElseThrow().accessToken()).isEqualTo("new-private");
        }
    }
    @Test void invalidVerifierIsRejected() throws Exception {
        try (var server = new FakeMcpServer(); var oauth = new FakeOAuthServer(server); var logins = logins(server); var client = new McpOAuthClient()) {
            var start = logins.start("arc1", "https://factory.example/ui/mcp-callback/arc1");
            oauth.authorize(start.authorizeUrl());
            assertThatThrownBy(() -> client.token(oauth.url() + "/token", Map.of("grant_type", "authorization_code", "code", "code",
                    "client_id", "client", "redirect_uri", start.redirectUri(), "code_verifier", "wrong")))
                    .isInstanceOf(McpOAuthClient.InvalidGrant.class);
            assertThat(tokens.find("arc1")).isEmpty();
        }
    }
}
