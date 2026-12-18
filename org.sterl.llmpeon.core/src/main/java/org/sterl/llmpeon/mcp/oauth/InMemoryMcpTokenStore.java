package org.sterl.llmpeon.mcp.oauth;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class InMemoryMcpTokenStore implements McpTokenStore {
    private final Map<String, McpToken> tokens = new ConcurrentHashMap<>();
    @Override public Optional<McpToken> find(String name) { return Optional.ofNullable(tokens.get(name)); }
    @Override public Map<String, McpToken> all() { return Map.copyOf(tokens); }
    @Override public void save(String name, McpToken token, String action) { tokens.put(name, token); }
    @Override public void delete(String name) { tokens.remove(name); }
}
