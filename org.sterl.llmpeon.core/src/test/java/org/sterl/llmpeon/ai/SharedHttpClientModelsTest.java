package org.sterl.llmpeon.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.sun.net.httpserver.HttpServer;

import org.sterl.llmpeon.ai.model.AiModel;

class SharedHttpClientModelsTest {

    private HttpServer server;
    private final PrintStream originalOut = System.out;
    private final PrintStream originalErr = System.err;
    private ByteArrayOutputStream capturedOut;
    private ByteArrayOutputStream capturedErr;

    @BeforeEach
    void setUp() throws Exception {
        server = com.sun.net.httpserver.HttpServer.create(
                new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(null);
        capturedOut = new ByteArrayOutputStream();
        capturedErr = new ByteArrayOutputStream();
        System.setOut(new PrintStream(capturedOut));
        System.setErr(new PrintStream(capturedErr));
    }

    @AfterEach
    void tearDown() {
        if (server != null) server.stop(0);
        System.setOut(originalOut);
        System.setErr(originalErr);
    }

    // UC-WP-154
    @ParameterizedTest
    @ValueSource(ints = {401, 404, 500})
    void non2xxFailsBeforeTheParser(int status) {
        var parserCalled = new AtomicBoolean();
        server.createContext("/models", exchange -> {
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();

        var uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/models");
        Function<String, List<AiModel>> parser = body -> {
            parserCalled.set(true);
            return List.of();
        };
        var request = HttpRequest.newBuilder().uri(uri);

        assertThatThrownBy(() -> SharedHttpClient.getModels(request, parser))
                .isInstanceOf(ModelLoadFailedException.class)
                .satisfies(e -> {
                    var ex = (ModelLoadFailedException) e;
                    assertThat(ex.getKind()).isEqualTo(ModelLoadFailedException.FailureKind.HTTP_ERROR);
                    assertThat(ex.getHttpStatus()).isEqualTo(status);
                    assertThat(ex.getMessage()).contains("HTTP " + status);
                });
        assertThat(parserCalled).isFalse();
    }

    // UC-WP-154
    @ParameterizedTest
    @ValueSource(ints = {401, 404, 500})
    void responseSecretsNeverReachModelFailure(int status) {
        var sentinel = "sk-TOP-SECRET-SENTINEL-12345";
        server.createContext("/models", exchange -> {
            var body = ("{\"error\":\"unauthorized\",\"key\":\"" + sentinel + "\"}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("X-Sentinel", sentinel);
            exchange.sendResponseHeaders(status, body.length);
            try (var os = exchange.getResponseBody()) {
                os.write(body);
            }
            exchange.close();
        });
        server.start();

        var uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/models");
        var request = HttpRequest.newBuilder().uri(uri);
        Function<String, List<AiModel>> parser = body -> List.of();

        Throwable caught = null;
        try {
            SharedHttpClient.getModels(request, parser);
        } catch (ModelLoadFailedException e) {
            caught = e;
        }

        assertThat(caught).isNotNull();
        var msg = caught.getMessage();
        var causeMsg = caught.getCause() != null ? caught.getCause().getMessage() : "";
        assertThat(msg).doesNotContain(sentinel);
        assertThat(causeMsg).doesNotContain(sentinel);

        var console = capturedOut.toString() + capturedErr.toString();
        assertThat(console).doesNotContain(sentinel);
    }
}
