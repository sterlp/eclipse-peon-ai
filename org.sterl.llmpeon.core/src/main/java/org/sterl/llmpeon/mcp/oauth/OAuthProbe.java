package org.sterl.llmpeon.mcp.oauth;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.IdentityHashMap;
import java.util.regex.Pattern;

import org.sterl.llmpeon.mcp.McpServerConfig;
import dev.langchain4j.exception.HttpException;
import com.fasterxml.jackson.databind.json.JsonMapper;

public final class OAuthProbe {
    static final String PLAIN_401 = "Unexpected status code: 401";
    private static final Pattern METADATA = Pattern.compile("resource_metadata\\s*=\\s*\"([^\"]+)\"", Pattern.CASE_INSENSITIVE);
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    public static boolean unauthorized(Throwable failure) {
        var seen = new IdentityHashMap<Throwable, Boolean>();
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (seen.putIfAbsent(cause, Boolean.TRUE) != null) return false;
            if (cause instanceof HttpException http && http.statusCode() == 401) return true;
        }
        return false;
    }

    public String diagnose(McpServerConfig config) {
        try (var client = HttpClient.newBuilder().connectTimeout(TIMEOUT).followRedirects(HttpClient.Redirect.NEVER).build()) {
            var probe = HttpRequest.newBuilder(URI.create(config.url())).timeout(TIMEOUT).GET();
            config.headers().forEach(probe::header);
            var response = client.send(probe.build(), HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() != 401) return PLAIN_401;
            var matcher = METADATA.matcher(response.headers().firstValue("WWW-Authenticate").orElse(""));
            if (!matcher.find()) return PLAIN_401;
            URI metadata = URI.create(matcher.group(1));
            if (!allowed(metadata)) return PLAIN_401;
            var body = new java.io.ByteArrayOutputStream();
            var document = client.send(HttpRequest.newBuilder(metadata).timeout(TIMEOUT).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArrayConsumer(new java.util.function.Consumer<java.util.Optional<byte[]>>() {
                        private int size;
                        @Override public void accept(java.util.Optional<byte[]> bytes) {
                            bytes.ifPresent(chunk -> {
                                size += chunk.length;
                                if (size > 65536) throw new IllegalArgumentException("MCP metadata too large");
                                body.writeBytes(chunk);
                            });
                        }
                    }));
            if (document.statusCode() != 200) return PLAIN_401;
            var servers = new JsonMapper().readTree(body.toByteArray()).path("authorization_servers");
            if (!servers.isArray() || servers.isEmpty() || !servers.get(0).isTextual()) return PLAIN_401;
            URI login = URI.create(servers.get(0).asText());
            if (login.getHost() == null || login.getUserInfo() != null
                    || !("http".equalsIgnoreCase(login.getScheme()) || "https".equalsIgnoreCase(login.getScheme()))) return PLAIN_401;
            return "OAuth2 login required — login server " + login;
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            return PLAIN_401;
        } catch (Exception failure) {
            return PLAIN_401;
        }
    }

    private boolean allowed(URI uri) {
        if (uri.getHost() == null || uri.getUserInfo() != null) return false;
        return "https".equalsIgnoreCase(uri.getScheme()) || ("http".equalsIgnoreCase(uri.getScheme())
                && java.util.Set.of("127.0.0.1", "localhost", "::1", "[::1]").contains(uri.getHost()));
    }
}
