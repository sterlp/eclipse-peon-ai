package org.sterl.llmpeon.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.sun.net.httpserver.HttpServer;
import com.fasterxml.jackson.databind.json.JsonMapper;

class McpServiceHeadersTest {
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void headersAndApiKeyAreMerged(boolean explicitAuthorization) throws Exception {
        var received = new CopyOnWriteArrayList<Map<String, String>>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var mapper = new JsonMapper();
        server.createContext("/mcp", exchange -> {
            if (!exchange.getRequestMethod().equals("POST")) {
                exchange.sendResponseHeaders(405, -1);
                exchange.close();
                return;
            }
            received.add(Map.of("custom", String.valueOf(exchange.getRequestHeaders().getFirst("X-Custom")),
                    "authorization", String.valueOf(exchange.getRequestHeaders().getFirst("Authorization"))));
            var request = mapper.readTree(exchange.getRequestBody());
            if (!request.has("id")) {
                exchange.sendResponseHeaders(202, -1);
            } else {
                var result = request.path("method").asText().equals("initialize")
                        ? Map.of("protocolVersion", "2024-11-05", "capabilities", Map.of("tools", Map.of()),
                                "serverInfo", Map.of("name", "test", "version", "1"))
                        : Map.of("tools", java.util.List.of());
                var body = mapper.writeValueAsString(Map.of("jsonrpc", "2.0", "id", request.get("id"), "result", result))
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
            exchange.close();
        });
        server.start();
        try {
            var headers = explicitAuthorization ? Map.of("X-Custom", "custom-value", "authorization", "Explicit token")
                    : Map.of("X-Custom", "custom-value");
            var config = new McpServerConfig("test", McpServerConfig.McpTransportType.HTTP,
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/mcp", "api-token", "2024-11-05",
                    "", "", "", "", headers);
            assertThat(McpService.testConnect(config)).isEmpty();
            assertThat(received).isNotEmpty().allSatisfy(h -> {
                assertThat(h.get("custom")).isEqualTo("custom-value");
                assertThat(h.get("authorization")).isEqualTo(explicitAuthorization ? "Explicit token" : "Bearer api-token");
            });
        } finally {
            server.stop(0);
        }
    }
}
