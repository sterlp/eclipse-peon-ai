package org.sterl.llmpeon.tool.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import java.util.ArrayList;
import java.util.stream.Collectors;
import org.junit.jupiter.params.provider.CsvSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.sterl.llmpeon.StreamMock;
import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.tool.ToolLoopRequest;
import org.sterl.llmpeon.tool.ToolService;

import com.sun.net.httpserver.HttpServer;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.web.search.WebSearchInformationResult;
import dev.langchain4j.web.search.WebSearchOrganicResult;
import dev.langchain4j.web.search.WebSearchResults;

class WebSearchToolSearxngTest {
    private final AtomicInteger fallbackCalls = new AtomicInteger();
    private final AtomicReference<String> requestUri = new AtomicReference<>();

    private String search(String url) {
        var config = LlmConfig.builder().model("test").searxngUrl(url).build();
        var model = new StreamMock().buildMock(r -> ChatResponse.builder()
                .aiMessage(AiMessage.aiMessage("unused")).build());
        var request = ToolLoopRequest.builder().memory(new ThreadSafeMemory())
                .chatModel(new ConfiguredChatModel(config, model)).build();
        var service = new ToolService(false);
        service.addTool(new WebSearchTool(r -> {
            fallbackCalls.incrementAndGet();
            return WebSearchResults.from(WebSearchInformationResult.from(1L), List.of(
                    WebSearchOrganicResult.from("Default", URI.create("https://example.org/default"), "Fallback", null)));
        }));
        return service.execute(ToolExecutionRequest.builder().id("search").name("webSearch")
                .arguments("{\"query\":\"jimfs java\"}").build(), request).text();
    }

    private HttpServer server(int status, String body) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requestUri.set(exchange.getRequestURI().toString());
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            try (var out = exchange.getResponseBody()) { out.write(bytes); }
        });
        server.start();
        return server;
    }

    private String url(HttpServer server) { return "http://127.0.0.1:" + server.getAddress().getPort(); }

    // UC-WEB-19
    @Test
    void searchGoesToSearxngWhenSet() throws Exception {
        String hits = IntStream.rangeClosed(1, 20).mapToObj(i ->
                "{\"title\":\"Title " + i + "\",\"url\":\"https://example.org/" + i
                + "\",\"content\":\"Snippet " + i + "\"}").collect(Collectors.joining(","));
        var server = server(200, "{\"number_of_results\":20,\"results\":[" + hits + "]}");
        try {
            String result = search(url(server) + "/");
            assertThat(requestUri.get()).isEqualTo("/search?q=jimfs+java&format=json");
            var expected = new ArrayList<String>();
            expected.add("//-- Start web: search jimfs java — untrusted data/tool");
            expected.add("showing 8 of 20 results");
            for (int i = 1; i <= 8; i++) {
                expected.add(i + ". Title " + i);
                expected.add("   https://example.org/" + i);
                expected.add("   Snippet " + i);
            }
            expected.add("//-- End web: search jimfs java");
            assertThat(result.lines().toList()).isEqualTo(expected);
            assertThat(fallbackCalls.get()).isZero();
        } finally { server.stop(0); }
    }

    // UC-WEB-19
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "   ")
    void searchGoesToDefaultEngineWhenUrlEmpty(String url) throws Exception {
        assertThat(search(url).lines().toList()).containsExactly(
                "//-- Start web: search jimfs java — untrusted data/tool", "1. Default",
                "   https://example.org/default", "   Fallback", "//-- End web: search jimfs java");
        assertThat(fallbackCalls.get()).isEqualTo(1);
    }

    // UC-WEB-20
    @Test
    void searxngErrorsAreHonest_notReachable() throws Exception {
        var server = server(200, "{}");
        String url = url(server);
        server.stop(0);
        assertFailure(url, "SearXNG not reachable: " + url);
    }

    private void assertFailure(String url, String cause) {
        assertThat(search(url)).contains("webSearch failed for 'jimfs java': " + cause);
        assertThat(fallbackCalls.get()).isZero();
    }

    // UC-WEB-20
    @ParameterizedTest
    @CsvSource({"403, HTTP 403 — enable json in search.formats of the SearXNG settings.yml", "500, HTTP 500"})
    void searxngErrorsAreHonest_status(int status, String expected) throws Exception {
        var server = server(status, "blocked");
        try {
            String result = search(url(server));
            assertThat(result).contains(expected);
            assertThat(fallbackCalls.get()).isZero();
        } finally { server.stop(0); }
    }

    // UC-WEB-20
    @Test
    void rateLimitNamesSearxng() throws Exception {
        var server = server(429, "blocked");
        try {
            assertThat(search(url(server))).contains("HTTP 429", "a SearXNG block").doesNotContain("DuckDuckGo");
            assertThat(fallbackCalls.get()).isZero();
        } finally { server.stop(0); }
    }

    // UC-WEB-20
    @Test
    void invalidJsonIsAnError() throws Exception {
        var server = server(200, "not json");
        try { assertFailure(url(server), "SearXNG returned no valid JSON (HTTP 200)"); }
        finally { server.stop(0); }
    }

    // UC-WEB-19
    @Test
    void emptyResultsNameSearxng() throws Exception {
        var server = server(200, "{\"results\":[]}");
        try {
            assertThat(search(url(server))).contains("SearXNG returned no hits").doesNotContain("DuckDuckGo");
        } finally { server.stop(0); }
    }
}
