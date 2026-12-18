package org.sterl.llmpeon.mcp.oauth;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;

public record OAuthCallback(String state, String code) {
    public static OAuthCallback parse(String url) {
        try {
            var params = new LinkedHashMap<String, String>();
            for (String part : URI.create(url).getRawQuery().split("&")) {
                String[] pair = part.split("=", 2);
                String key = URLDecoder.decode(pair[0], StandardCharsets.UTF_8);
                if (pair.length != 2 || params.containsKey(key)) throw new IllegalArgumentException();
                params.put(key, URLDecoder.decode(pair[1], StandardCharsets.UTF_8));
            }
            String state = params.get("state"), code = params.get("code");
            if (state == null || state.isBlank() || code == null || code.isBlank()) throw new IllegalArgumentException();
            return new OAuthCallback(state, code);
        } catch (Exception failure) { throw new McpOAuthClient.Failure("Invalid OAuth2 callback"); }
    }
    public static String extract(String value, String state) {
        if (value == null || value.isBlank()) throw new McpOAuthClient.Failure("OAuth2 code required");
        if (!value.contains("://")) return value;
        var callback = parse(value);
        if (!state.equals(callback.state())) throw new McpOAuthLogins.MissingState();
        return callback.code();
    }
    @Override public String toString() { return "OAuthCallback[REDACTED]"; }
}
