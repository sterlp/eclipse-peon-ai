package org.sterl.llmpeon.tool.web;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;

import org.sterl.llmpeon.shared.ArgsUtil;
import org.sterl.llmpeon.shared.StringUtil;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import dev.langchain4j.web.search.WebSearchEngine;
import dev.langchain4j.web.search.WebSearchInformationResult;
import dev.langchain4j.web.search.WebSearchOrganicResult;
import dev.langchain4j.web.search.WebSearchRequest;
import dev.langchain4j.web.search.WebSearchResults;

public class SearxngWebSearchEngine implements WebSearchEngine {
    private final String baseUrl;
    private static final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10)).build();
    private static final ObjectMapper mapper = new ObjectMapper();

    public SearxngWebSearchEngine(String baseUrl) {
        ArgsUtil.requireNonBlank(baseUrl, "baseUrl");
        this.baseUrl = baseUrl.replaceAll("/+$", "");
    }

    private String safeUrl() {
        try {
            var uri = URI.create(baseUrl);
            if (uri.getHost() == null || !("http".equalsIgnoreCase(uri.getScheme())
                    || "https".equalsIgnoreCase(uri.getScheme()))) return "invalid URL";
            return new URI(uri.getScheme(), null, uri.getHost(), uri.getPort(), uri.getPath(), null, null).toString();
        } catch (IllegalArgumentException | java.net.URISyntaxException invalid) {
            return "invalid URL";
        }
    }

    @Override
    public WebSearchResults search(WebSearchRequest request) {
        ArgsUtil.requireNonNull(request, "request");
        ArgsUtil.requireNonBlank(request.searchTerms(), "searchTerms");
        HttpResponse<String> response;
        try {
            var httpRequest = HttpRequest.newBuilder(URI.create(baseUrl + "/search?q="
                    + URLEncoder.encode(request.searchTerms(), StandardCharsets.UTF_8) + "&format=json"))
                    .timeout(Duration.ofSeconds(30)).GET().build();
            response = client.send(httpRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException network) {
            throw new WebSearchException("SearXNG not reachable: " + safeUrl(), network);
        } catch (IllegalArgumentException invalid) {
            throw new WebSearchException("SearXNG URL invalid: " + safeUrl());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new WebSearchException("interrupted", interrupted);
        }
        int status = response.statusCode();
        if (status == 403) throw new WebSearchException(
                "HTTP 403 — enable json in search.formats of the SearXNG settings.yml");
        if (status < 200 || status >= 300) throw new WebSearchException("HTTP " + status);
        JsonNode root;
        try {
            root = mapper.readTree(response.body());
            if (root == null || !root.isObject() || !root.path("results").isArray()) {
                throw new IOException("missing results array");
            }
        } catch (IOException invalid) {
            throw new WebSearchException("SearXNG returned no valid JSON (HTTP " + status + ")", invalid);
        }
        var hits = new ArrayList<WebSearchOrganicResult>();
        for (var hit : root.path("results")) {
            String title = hit.path("title").asText();
            if (!StringUtil.hasValue(title)) continue;
            try {
                hits.add(WebSearchOrganicResult.from(title, URI.create(hit.path("url").asText()),
                        hit.path("content").asText(null), null));
            } catch (IllegalArgumentException invalidUrl) {
                // A malformed hit must not hide the other results.
            }
        }
        long total = root.path("number_of_results").asLong();
        if (total <= 0) total = hits.size();
        Integer limit = request.maxResults();
        return WebSearchResults.from(WebSearchInformationResult.from(total),
                limit != null && limit > 0 && hits.size() > limit ? hits.subList(0, limit) : hits);
    }
}
