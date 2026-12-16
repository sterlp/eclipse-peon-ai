package org.sterl.llmpeon.provider;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.sterl.llmpeon.ai.AgentConfig;
import org.sterl.llmpeon.ai.AiProvider;

import dev.langchain4j.model.anthropic.AnthropicChatRequestParameters;
import dev.langchain4j.model.openai.OpenAiChatRequestParameters;

class ClaudeCacheDefaultTest {
    static Stream<Arguments> defaults() {
        return Stream.of(
                Arguments.of("CLAUDE-Sonnet", null, true),
                Arguments.of("claude", "  ", true),
                Arguments.of("claude", "{}", false),
                Arguments.of("claude", "{invalid", false),
                Arguments.of("llama-3", null, false),
                Arguments.of(null, null, false),
                Arguments.of(" ", null, false));
    }

    @ParameterizedTest
    @MethodSource("defaults")
    void claudeDefault_usesRawBodyAndCaseInsensitiveModel(String model, String body, boolean expected) {
        var agent = AgentConfig.builder().provider(AiProvider.OPEN_AI).model(model).extraBody(body).build();
        var openAi = (OpenAiChatRequestParameters) new OpenAiProvider().newRequestParameters(agent, List.of());
        assertThat(openAi.customParameters().get("cache_control"))
                .isEqualTo(expected ? Map.of("type", "ephemeral") : null);
        var anthropic = (AnthropicChatRequestParameters) new AnthropicProvider().newRequestParameters(agent, List.of());
        assertThat(Boolean.TRUE.equals(anthropic.cacheAutomatically())).isEqualTo(expected);
    }
}
