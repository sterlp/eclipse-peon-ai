package org.sterl.llmpeon.mcp.oauth;

import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;

class OAuthCallbackTest {
    @Test void extractsCodeFromUrlAndChecksState() {
        assertThat(OAuthCallback.extract("http://127.0.0.1:33418/?state=s&code=a%2Bb", "s")).isEqualTo("a+b");
        assertThat(OAuthCallback.extract("plain-code", "s")).isEqualTo("plain-code");
        assertThatThrownBy(() -> OAuthCallback.extract("http://127.0.0.1/?state=other&code=c", "s"))
                .isInstanceOf(McpOAuthLogins.MissingState.class);
        assertThatThrownBy(() -> OAuthCallback.parse("http://127.0.0.1/?state=s&code=c&code=d"))
                .hasMessage("Invalid OAuth2 callback");
    }
}
