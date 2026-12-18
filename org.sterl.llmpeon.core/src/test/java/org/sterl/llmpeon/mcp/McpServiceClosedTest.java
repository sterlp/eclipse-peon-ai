package org.sterl.llmpeon.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.sun.net.httpserver.HttpServer;

import dev.langchain4j.agent.tool.ToolExecutionRequest;

class McpServiceClosedTest {
    // UC-MCS-2
    @Test
    void closedServiceReturnsToolErrorWithoutThrowing() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var mapper = new JsonMapper();
        server.createContext("/mcp", exchange -> {
            try (exchange) {
                if (!exchange.getRequestMethod().equals("POST")) {
                    exchange.sendResponseHeaders(405, -1);
                    return;
                }
                var request = mapper.readTree(exchange.getRequestBody());
                if (!request.has("id")) {
                    exchange.sendResponseHeaders(202, -1);
                    return;
                }
                Object result = switch (request.path("method").asText()) {
                    case "initialize" -> Map.of("protocolVersion", "2024-11-05",
                            "capabilities", Map.of("tools", Map.of()),
                            "serverInfo", Map.of("name", "test", "version", "1"));
                    case "tools/list" -> Map.of("tools", List.of(Map.of("name", "search",
                            "description", "Search", "inputSchema", Map.of("type", "object"))));
                    default -> Map.of("content", List.of(Map.of("type", "text", "text", "found")));
                };
                var body = mapper.writeValueAsBytes(Map.of("jsonrpc", "2.0", "id", request.get("id"),
                        "result", result));
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        var config = new McpServerConfig("test", McpServerConfig.McpTransportType.HTTP,
                "http://127.0.0.1:" + server.getAddress().getPort() + "/mcp", "", "2024-11-05",
                "", "", "", "");
        try (var service = new McpService(List.of(config))) {
            service.connect();
            assertThat(service.serverOf("search")).contains("test");
            assertThat(service.serverOf("missing")).isEmpty();
            var request = ToolExecutionRequest.builder().name("search").arguments("{}").build();
            assertThat(service.executeTool(request)).isEqualTo("found");
            service.close();
            assertThat(service.executeTool(request)).isEqualTo("Error: MCP tool 'search' not found");
        } finally {
            server.stop(0);
        }
    }
}
