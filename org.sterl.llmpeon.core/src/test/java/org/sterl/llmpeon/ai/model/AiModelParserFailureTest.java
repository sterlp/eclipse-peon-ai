package org.sterl.llmpeon.ai.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.function.Function;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.sterl.llmpeon.ai.ModelLoadFailedException;

class AiModelParserFailureTest {

    // UC-WP-154
    static Stream<Arguments> allParsers() {
        return Stream.of(
                Arguments.of((Function<String, ?>) AiModelParser::parseGithubModels, "github", "[]"),
                Arguments.of((Function<String, ?>) AiModelParser::parseCopilotApiModels, "copilot", "{\"data\":[]}"),
                Arguments.of((Function<String, ?>) AiModelParser::parseOpenApiModels, "openai", "{\"data\":[]}"),
                Arguments.of((Function<String, ?>) AiModelParser::parseLmStudioModels, "lmstudio", "{\"models\":[]}"),
                Arguments.of((Function<String, ?>) AiModelParser::parseMistralModels, "mistral", "{\"data\":[]}"),
                Arguments.of((Function<String, ?>) AiModelParser::parseAnthropicModels, "anthropic", "{\"data\":[]}")
        );
    }

    // UC-WP-154
    @ParameterizedTest
    @MethodSource("allParsers")
    void validEmptyCatalogRemainsEmpty(Function<String, ?> parser, String label, String validEmptyJson) {
        var result = parser.apply(validEmptyJson);
        assertThat(result).asList().isEmpty();
    }

    // UC-WP-154
    @ParameterizedTest
    @MethodSource("allParsers")
    void invalidCatalogFailsSafely_invalidJson(Function<String, ?> parser, String label, String unused) {
        assertThatThrownBy(() -> parser.apply("not json {{{"))
                .isInstanceOf(ModelLoadFailedException.class)
                .satisfies(e -> {
                    var ex = (ModelLoadFailedException) e;
                    assertThat(ex.getKind()).isEqualTo(ModelLoadFailedException.FailureKind.INVALID_RESPONSE);
                    assertThat(ex.getHttpStatus()).isNull();
                    assertThat(ex.getMessage()).doesNotContain("not json");
                });
    }

    // UC-WP-154
    @ParameterizedTest
    @MethodSource("allParsers")
    void invalidCatalogFailsSafely_blankBody(Function<String, ?> parser, String label, String unused) {
        assertThatThrownBy(() -> parser.apply("  \n  "))
                .isInstanceOf(ModelLoadFailedException.class)
                .satisfies(e -> {
                    var ex = (ModelLoadFailedException) e;
                    assertThat(ex.getKind()).isEqualTo(ModelLoadFailedException.FailureKind.INVALID_RESPONSE);
                });
    }

    // UC-WP-154
    @ParameterizedTest
    @MethodSource("allParsers")
    void invalidCatalogFailsSafely_nullBody(Function<String, ?> parser, String label, String unused) {
        assertThatThrownBy(() -> parser.apply(null))
                .isInstanceOf(ModelLoadFailedException.class)
                .satisfies(e -> {
                    var ex = (ModelLoadFailedException) e;
                    assertThat(ex.getKind()).isEqualTo(ModelLoadFailedException.FailureKind.INVALID_RESPONSE);
                });
    }

    // UC-WP-154
    @ParameterizedTest
    @MethodSource("allParsers")
    void invalidCatalogFailsSafely_jsonNull(Function<String, ?> parser, String label, String unused) {
        assertThatThrownBy(() -> parser.apply("null"))
                .isInstanceOf(ModelLoadFailedException.class)
                .satisfies(e -> {
                    var ex = (ModelLoadFailedException) e;
                    assertThat(ex.getKind()).isEqualTo(ModelLoadFailedException.FailureKind.INVALID_RESPONSE);
                });
    }

    // UC-WP-154 — wrong container type: key exists but value is not an array
    static Stream<Arguments> allParsersWrongContainer() {
        return Stream.of(
                Arguments.of((Function<String, ?>) AiModelParser::parseGithubModels, "github", "42"),
                Arguments.of((Function<String, ?>) AiModelParser::parseCopilotApiModels, "copilot", "{\"data\":42}"),
                Arguments.of((Function<String, ?>) AiModelParser::parseOpenApiModels, "openai", "{\"data\":42}"),
                Arguments.of((Function<String, ?>) AiModelParser::parseLmStudioModels, "lmstudio", "{\"models\":42}"),
                Arguments.of((Function<String, ?>) AiModelParser::parseMistralModels, "mistral", "{\"data\":42}"),
                Arguments.of((Function<String, ?>) AiModelParser::parseAnthropicModels, "anthropic", "{\"data\":42}")
        );
    }

    // UC-WP-154
    @ParameterizedTest
    @MethodSource("allParsersWrongContainer")
    void invalidCatalogFailsSafely_wrongContainer(Function<String, ?> parser, String label, String wrongContainerJson) {
        assertThatThrownBy(() -> parser.apply(wrongContainerJson))
                .isInstanceOf(ModelLoadFailedException.class)
                .satisfies(e -> {
                    var ex = (ModelLoadFailedException) e;
                    assertThat(ex.getKind()).isEqualTo(ModelLoadFailedException.FailureKind.INVALID_RESPONSE);
                });
    }
}
