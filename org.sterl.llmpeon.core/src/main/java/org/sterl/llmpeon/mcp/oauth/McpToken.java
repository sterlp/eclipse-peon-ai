package org.sterl.llmpeon.mcp.oauth;

import java.time.Instant;

public record McpToken(String accessToken, String refreshToken, Instant expiresAt,
        String clientId, String clientSecret) {
    @Override public String toString() { return "McpToken[REDACTED]"; }
}
