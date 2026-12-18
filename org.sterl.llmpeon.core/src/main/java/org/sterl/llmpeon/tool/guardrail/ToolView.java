package org.sterl.llmpeon.tool.guardrail;

public record ToolView(Source source, String name, String serverName, boolean untrusted, String head) {
    public enum Source { BUILT_IN, MCP }
}
