package org.sterl.llmpeon.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;
import org.sterl.llmpeon.TerminationProbe;
import org.sterl.llmpeon.mcp.McpServerConfig.McpTransportType;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * R-MCP2 (org.sterl.llmpeon.core/docs/mcp.md): a request names the same MCP revision in the
 * {@code MCP-Protocol-Version} header and in its {@code params._meta} envelope, and an empty
 * configuration value never reaches the wire as an empty revision.
 *
 * <p>The fixture cross-checks both claims on every request and answers 400 / -32020 when they
 * disagree — the behaviour measured against a server that rejected the field connection after the
 * probe. The tests assert the recorded wire and not merely a successful connect, so a header that
 * drifts away from the envelope fails here instead of reconnecting broken.
 */
class McpServiceProtocolVersionWireTest {

    private static final String MODERN = "2026-07-28";
    private static final String LEGACY = "2025-11-25";
    private static final String PROTOCOL_VERSION_HEADER = "MCP-Protocol-Version";
    private static final String PROTOCOL_VERSION_META = "io.modelcontextprotocol/protocolVersion";

    /** One recorded request: the JSON-RPC method plus the two places a revision may be named. */
    private record WireRequest(String method, String header, String meta) {

        boolean claimsBlankRevision() {
            return (header != null && header.isBlank()) || (meta != null && meta.isBlank());
        }

        /** Disagreeing claims, or a claim that names no revision while the other one does. */
        boolean disagrees() {
            if (header == null && meta == null) return false;
            if (header == null || meta == null) return true;
            return claimsBlankRevision() || !header.equals(meta);
        }
    }

    /**
     * Strict MCP server on a loopback port: answers the modern handshake ({@code server/discover}
     * with only the modern revision supported) and the legacy one ({@code initialize} over SSE),
     * always offering exactly the tool {@code search_docs}. The JSON-RPC id is mirrored — an answer
     * the client cannot correlate would time out instead of proving anything.
     */
    private static final class Fixture implements AutoCloseable {

        private static final int DISAGREE_CODE = -32020;
        private static final String TOOL = "search_docs";

        private final List<WireRequest> requests = new CopyOnWriteArrayList<>();
        private final List<WireRequest> rejected = new CopyOnWriteArrayList<>();
        private final JsonMapper mapper = new JsonMapper();
        private final HttpServer server;

        Fixture() throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/mcp", this::handle);
            server.start();
        }

        McpServerConfig config(String protocolVersion) {
            return new McpServerConfig("fixture", McpTransportType.HTTP, url(), "", protocolVersion,
                    "", "", "", "");
        }

        String url() {
            return "http://127.0.0.1:" + server.getAddress().getPort() + "/mcp";
        }

        List<WireRequest> requests() {
            return List.copyOf(requests);
        }

        List<WireRequest> rejected() {
            return List.copyOf(rejected);
        }

        List<String> methods() {
            return requests.stream().map(WireRequest::method).toList();
        }

        String rejectionReport() {
            return rejected.stream()
                    .map(r -> "rejected: " + r.method() + " header='" + r.header()
                            + "' meta='" + r.meta() + "' code=" + DISAGREE_CODE)
                    .toList().toString();
        }

        private void handle(HttpExchange exchange) throws IOException {
            try {
                if (!"POST".equals(exchange.getRequestMethod())) {
                    exchange.sendResponseHeaders(405, -1);
                    return;
                }
                var body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                JsonNode json = body.isBlank() ? mapper.createObjectNode() : mapper.readTree(body);
                var method = json.path("method").asText("");
                var header = exchange.getRequestHeaders().getFirst(PROTOCOL_VERSION_HEADER);
                var metaNode = json.path("params").path("_meta").path(PROTOCOL_VERSION_META);
                var request = new WireRequest(method, header,
                        metaNode.isMissingNode() || metaNode.isNull() ? null : metaNode.asText());
                requests.add(request);
                if (request.disagrees()) {
                    rejected.add(request);
                    respond(exchange, 400, "application/json", error(id(json),
                            "{\"code\":" + DISAGREE_CODE
                                    + ",\"message\":\"Bad Request: the request headers and body disagree\"}"));
                    return;
                }
                serve(exchange, json, method);
            } finally {
                exchange.close();
            }
        }

        private void serve(HttpExchange exchange, JsonNode json, String method) throws IOException {
            switch (method) {
                case "server/discover" -> respond(exchange, 200, "application/json", result(id(json),
                        "{\"supportedVersions\":[\"" + MODERN + "\"],"
                                + "\"capabilities\":{\"tools\":{}},"
                                + "\"_meta\":{\"io.modelcontextprotocol/serverInfo\":{\"name\":\"fixture\","
                                + "\"version\":\"1\"}}}"));
                case "initialize" -> respond(exchange, 200, "text/event-stream", "event: message\ndata: "
                        + result(id(json), "{\"protocolVersion\":\"" + LEGACY + "\","
                                + "\"capabilities\":{\"tools\":{}},"
                                + "\"serverInfo\":{\"name\":\"fixture\",\"version\":\"1\"}}") + "\n\n");
                case "notifications/initialized" -> respond(exchange, 202, "application/json", null);
                case "subscriptions/listen" -> respond(exchange, 200, "application/json", result(id(json), "{}"));
                case "tools/list" -> respond(exchange, 200, "application/json", result(id(json),
                        "{\"tools\":[{\"name\":\"" + TOOL + "\",\"description\":\"Searches documentation.\","
                                + "\"inputSchema\":{\"type\":\"object\",\"properties\":{}}}]}"));
                default -> respond(exchange, 400, "application/json",
                        error(id(json), "{\"code\":-32601,\"message\":\"Method not found: " + method + "\"}"));
            }
        }

        private static void respond(HttpExchange exchange, int status, String contentType, String body)
                throws IOException {
            if (body == null) {
                exchange.sendResponseHeaders(status, -1);
                return;
            }
            var bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        }

        /**
         * The id is mirrored, never hard-coded: a client that cannot match the answer to its request
         * waits for the timeout instead of answering the question under test.
         */
        private static String id(JsonNode request) {
            var id = request.get("id");
            if (id == null || id.isNull()) return "null";
            return id.isTextual() ? "\"" + id.asText() + "\"" : id.asText();
        }

        private static String result(String id, String resultJson) {
            return envelope(id, "result", resultJson);
        }

        private static String error(String id, String errorJson) {
            return envelope(id, "error", errorJson);
        }

        private static String envelope(String id, String member, String memberJson) {
            return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"" + member + "\":" + memberJson + "}";
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    /**
     * R-MCP2 with the field left empty: the client auto-detects, and header and envelope name the
     * same (modern) revision on every single request — never an empty one.
     */
    @Test
    void givenEmptyProtocolVersion_whenAutoDetectConnects_thenHeaderAndMetaAgreeOnOneRevision() throws Exception {
        // GIVEN the cross-checking fixture, protocolVersion left empty
        var fixture = new Fixture();
        try {
            // WHEN auto-detecting over it
            var outcome = TerminationProbe.run("mcp-empty-protocol-version", 30_000,
                    () -> McpService.testConnect(fixture.config("")));

            // THEN
            assertThat(outcome.terminated()).isTrue();
            assertThat(outcome.thrown())
                    .as("connect failed; the cross-check said %s", fixture.rejectionReport())
                    .isNull();
            assertThat(outcome.result()).containsExactly(Fixture.TOOL);
            assertThat(fixture.rejected()).as("cross-checked wire: %s", fixture.rejectionReport()).isEmpty();
            assertThat(fixture.methods()).as("auto-detect probes the modern handshake").contains("server/discover");
            assertThat(fixture.requests()).allSatisfy(request -> {
                assertThat(request.claimsBlankRevision())
                        .as("request %s names a blank revision", request).isFalse();
                assertThat(request.meta())
                        .as("request %s carries no revision envelope", request).isEqualTo(MODERN);
                assertThat(request.header())
                        .as("request %s: header '%s' vs envelope '%s'", request, request.header(), request.meta())
                        .isEqualTo(MODERN);
            });
        } finally {
            fixture.close();
        }
    }

    /**
     * A set legacy revision is honoured as-is: no probe, and the legacy form of the wire — neither
     * the revision header nor the {@code _meta} envelope. This is what proves a configured value
     * penetrates to the connection instead of being normalised away.
     */
    @Test
    void givenLegacyProtocolVersion_whenConnects_thenNoHeaderAndNoMetaEnvelope() throws Exception {
        // GIVEN the cross-checking fixture, protocolVersion set to the legacy revision
        var fixture = new Fixture();
        try {
            // WHEN connecting over it
            var outcome = TerminationProbe.run("mcp-legacy-protocol-version", 30_000,
                    () -> McpService.testConnect(fixture.config(LEGACY)));

            // THEN
            assertThat(outcome.terminated()).isTrue();
            assertThat(outcome.thrown())
                    .as("connect failed; the cross-check said %s", fixture.rejectionReport())
                    .isNull();
            assertThat(outcome.result()).containsExactly(Fixture.TOOL);
            assertThat(fixture.rejected()).as("cross-checked wire: %s", fixture.rejectionReport()).isEmpty();
            assertThat(fixture.methods()).contains("initialize", "tools/list").doesNotContain("server/discover");
            assertThat(fixture.requests()).allSatisfy(request -> {
                assertThat(request.header())
                        .as("request %s carries the revision header", request).isNull();
                assertThat(request.meta())
                        .as("request %s carries the revision envelope", request).isNull();
            });
        } finally {
            fixture.close();
        }
    }

    /**
     * A set modern revision stays coherent on the wire: header and envelope name exactly it.
     *
     * <p>Limits of this proof: {@code null} and {@code 2026-07-28} look identical on the wire, so no
     * production change makes this test fail on its own — the pass-through of a set value is proven by
     * {@link #givenLegacyProtocolVersion_whenConnects_thenNoHeaderAndNoMetaEnvelope()}.
     */
    @Test
    void givenModernProtocolVersion_whenConnects_thenHeaderAndMetaCarryTheSameRevision() throws Exception {
        // GIVEN the cross-checking fixture, protocolVersion set to the modern revision
        var fixture = new Fixture();
        try {
            // WHEN connecting over it
            var outcome = TerminationProbe.run("mcp-modern-protocol-version", 30_000,
                    () -> McpService.testConnect(fixture.config(MODERN)));

            // THEN
            assertThat(outcome.terminated()).isTrue();
            assertThat(outcome.thrown())
                    .as("connect failed; the cross-check said %s", fixture.rejectionReport())
                    .isNull();
            assertThat(outcome.result()).containsExactly(Fixture.TOOL);
            assertThat(fixture.rejected()).as("cross-checked wire: %s", fixture.rejectionReport()).isEmpty();
            assertThat(fixture.requests()).allSatisfy(request -> {
                assertThat(request.meta())
                        .as("request %s carries no revision envelope", request).isEqualTo(MODERN);
                assertThat(request.header())
                        .as("request %s: header '%s' vs envelope '%s'", request, request.header(), request.meta())
                        .isEqualTo(MODERN);
            });
        } finally {
            fixture.close();
        }
    }
}
