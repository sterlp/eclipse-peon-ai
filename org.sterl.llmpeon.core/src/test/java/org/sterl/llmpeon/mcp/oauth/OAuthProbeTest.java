package org.sterl.llmpeon.mcp.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.sterl.llmpeon.TerminationProbe;
import org.sterl.llmpeon.mcp.McpServerConfig;

class OAuthProbeTest {
    @org.junit.jupiter.api.Test void detectsOAuthAndUnauthorizedCause() throws Exception {
        try (var server = new FakeMcpServer(); var oauth = new FakeOAuthServer(server)) {
            assertThat(new OAuthProbe().diagnose(new McpServerConfig("arc1", null, server.url())))
                    .isEqualTo("OAuth2 login required — login server " + oauth.url());
            assertThat(OAuthProbe.unauthorized(new RuntimeException(new dev.langchain4j.exception.HttpException(401, "Unauthorized"))))
                    .isTrue();
            assertThat(OAuthProbe.unauthorized(new RuntimeException("401"))).isFalse();
        }
    }
    @ParameterizedTest
    @ValueSource(strings = {"no-header", "broken-json", "redirect", "external-http", "oversized", "invalid-login"})
    void fallsBackToPlain401(String mode) throws Exception {
        try (var server = new FakeMcpServer()) {
            String metadata = switch (mode) {
                case "no-header" -> null;
                case "oversized" -> server.metadata(200, "{\"padding\":\"" + "x".repeat(65536) + "\",\"authorization_servers\":[\"https://login.example.com\"]}");
                case "invalid-login" -> server.metadata(200, "{\"authorization_servers\":[\"javascript:alert(1)\"]}");
                case "broken-json" -> server.metadata(200, "{");
                case "redirect" -> server.metadata(302, "{\"authorization_servers\":[\"https://login.example.com\"]}");
                default -> "http://example.com/metadata";
            };
            server.unauthorized(metadata);
            var config = new McpServerConfig("docs", null, server.url(), null, null, null, null, null, null, Map.of("Authorization", "Bearer abc"));
            assertThat(new OAuthProbe().diagnose(config)).isEqualTo(OAuthProbe.PLAIN_401);
            assertThat(server.count("unauthorized")).isEqualTo(1);
            assertThat(server.lastHeader("Authorization")).isEqualTo("Bearer abc");
            assertThat(server.count("metadata")).isEqualTo(java.util.Set.of("broken-json", "redirect", "oversized", "invalid-login").contains(mode) ? 1 : 0);
        }
    }

    @org.junit.jupiter.api.Test
    void unauthorizedHandlesCyclicCauseBounded() {
        // GIVEN a cause cycle without a 401 and a cause cycle containing one
        var without401 = cyclicPair(new RuntimeException("a"), new RuntimeException("b"));
        var with401 = cyclicPair(new dev.langchain4j.exception.HttpException(401, "Unauthorized"),
                new RuntimeException("b"));

        // WHEN the cycle without a match is probed with a bounded join
        var noMatch = TerminationProbe.run("oauth-unauthorized-no-match-cycle", 2_000,
                () -> OAuthProbe.unauthorized(without401));

        // THEN it terminates and reports false
        assertThat(noMatch.terminated()).as("unauthorized must terminate on a cyclic cause chain").isTrue();
        assertThat(noMatch.result()).isFalse();

        // WHEN the cycle containing a 401 is probed
        var match = TerminationProbe.run("oauth-unauthorized-match-cycle", 2_000,
                () -> OAuthProbe.unauthorized(with401));

        // THEN it terminates and reports true
        assertThat(match.terminated()).isTrue();
        assertThat(match.result()).isTrue();
    }

    private static Throwable cyclicPair(Throwable first, Throwable second) {
        first.initCause(second);
        second.initCause(first);
        return first;
    }
}
