package org.sterl.llmpeon.tool.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import java.net.ServerSocket;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import com.sun.net.httpserver.HttpServer;
import dev.langchain4j.web.search.WebSearchRequest;

class SearxngWebSearchEngineTest {
    // UC-WEB-20
    @Test
    void unreachableUrlDoesNotExposeCredentials() throws Exception {
        var socket = new ServerSocket(0);
        int port = socket.getLocalPort();
        socket.close();
        assertThatThrownBy(() -> new SearxngWebSearchEngine(
                "http://user:secret@127.0.0.1:" + port + "/?token=x")
                .search(WebSearchRequest.builder().searchTerms("java").build()))
                .isInstanceOf(WebSearchException.class)
                .hasMessage("SearXNG not reachable: http://127.0.0.1:" + port + "/");
    }

    // UC-WEB-20
    @Test
    void invalidUrlIsAnHonestError() {
        assertThatThrownBy(() -> new SearxngWebSearchEngine("searx.local:8888")
                .search(WebSearchRequest.builder().searchTerms("java").build()))
                .isInstanceOf(WebSearchException.class).hasMessage("SearXNG URL invalid: invalid URL");
    }

    // UC-WEB-19
    @Test
    void reportedTotalDiffersFromHitCount() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/search", exchange -> {
            byte[] bytes = ("{\"number_of_results\":500,\"results\":["
                    + "{\"title\":\"First\",\"url\":\"https://example.org/1\"},"
                    + "{\"title\":\"Second\",\"url\":\"https://example.org/2\"},"
                    + "{\"title\":\"Third\",\"url\":\"https://example.org/3\"}]}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (var out = exchange.getResponseBody()) { out.write(bytes); }
        });
        server.start();
        try {
            var results = new SearxngWebSearchEngine("http://127.0.0.1:" + server.getAddress().getPort())
                    .search(WebSearchRequest.builder().searchTerms("java").build());
            assertThat(results.searchInformation().totalResults()).isEqualTo(500);
            assertThat(results.results()).hasSize(3);
        } finally { server.stop(0); }
    }

    // UC-WEB-19
    @Test
    void missingTotalCountsValidHitsBeforeTruncation() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/search", exchange -> {
            byte[] bytes = ("{\"number_of_results\":0,\"results\":["
                    + "{\"url\":\"https://example.org/no-title\"},"
                    + "{\"title\":\"Invalid\",\"url\":\"http://[broken\"},"
                    + "{\"title\":\"First\",\"url\":\"https://example.org/1\",\"content\":\"Snippet\"},"
                    + "{\"title\":\"Second\",\"url\":\"https://example.org/2\"}]}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (var out = exchange.getResponseBody()) { out.write(bytes); }
        });
        server.start();
        try {
            var results = new SearxngWebSearchEngine("http://127.0.0.1:" + server.getAddress().getPort())
                    .search(WebSearchRequest.builder().searchTerms("java").maxResults(1).build());
            assertThat(results.searchInformation().totalResults()).isEqualTo(2);
            assertThat(results.results()).hasSize(1);
            assertThat(results.results().getFirst().title()).isEqualTo("First");
            assertThat(results.results().getFirst().snippet()).isEqualTo("Snippet");
        } finally { server.stop(0); }
    }
}
