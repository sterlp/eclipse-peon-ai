package org.sterl.llmpeon.mcp.oauth;

import java.util.Map;
import java.util.Optional;

public interface McpTokenStore {
    Optional<McpToken> find(String name);
    Map<String, McpToken> all();
    void save(String name, McpToken token, String action);
    void delete(String name);
}
