package org.sterl.llmpeon.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.sterl.llmpeon.StreamMock;
import org.sterl.llmpeon.agent.AiDevAgent;
import org.sterl.llmpeon.ai.AgentModelConfig;
import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.shared.ChatMessageUtil;
import org.sterl.llmpeon.tool.model.SimpleMessage;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.TokenUsage;

class ToolServiceCompactResultTest {

    // R-CC-2
    @Test
    @Timeout(10)
    void keepsRealCounterOnFailedCompact() {
        // GIVEN — a context whose counter holds the real provider value (260000), and a
        // compressor that answers with an empty summary (FAILED_EMPTY, not the small-context guard).
        // autoCompactAfter(0): the R-CC-18 direct attempt is OFF — this test isolates the R-CC-2
        // tool path (without it the over-budget round would add a second compressor call)
        var config = LlmConfig.builder()
                .model("main-model")
                .autoCompactAfter(0)
                .modelConfigs(Map.of(AgentModelConfig.COMPACT,
                        new AgentModelConfig(null, null, "compact-model", null, null, null)))
                .build();
        var configuredModel = new ConfiguredChatModel(config, new StreamMock().buildMock(r -> {
            if ("compact-model".equals(r.modelName())) {
                compactCalls.incrementAndGet();
                return ChatResponse.builder().aiMessage(AiMessage.aiMessage("")).build(); // empty summary
            }
            if (mainRounds.incrementAndGet() == 1) {
                // the compact request's usage is MANDATORY: without it addResult itself would fall
                // back to the estimate and this test would pin the wrong path
                return ChatResponse.builder()
                        .aiMessage(AiMessage.builder()
                                .toolExecutionRequests(List.of(ToolExecutionRequest.builder()
                                        .id("1").name("compactSession").arguments("{}").build()))
                                .build())
                        .tokenUsage(new TokenUsage(260000, 0, 260000))
                        .build();
            }
            canceled.set(true); // user cancels -> executeLoop breaks before any addResult
            return ChatResponse.builder().aiMessage(AiMessage.from("aborted")).build();
        }));
        var toolService = new ToolService();
        var agent = new AiDevAgent(configuredModel, toolService);
        var memory = agent.getMemory();
        memory.add(UserMessage.from("u1"));
        memory.add(AiMessage.from("a1"));
        memory.add(UserMessage.from("u2"));
        memory.addResult(ChatResponse.builder()
                .aiMessage(AiMessage.from("pre-compact tail"))
                .tokenUsage(new TokenUsage(260000, 0, 260000))
                .build(), List.of());
        var monitor = new AiMonitor() {
            @Override public void onChatResponse(SimpleMessage m) {}
            @Override public boolean isCanceled() { return canceled.get(); }
        };

        // WHEN — the model calls compactSession in round 1; the compressor fails with an empty summary
        toolService.executeLoop(ToolLoopRequest.builder()
                .memory(memory)
                .chatModel(configuredModel)
                .monitor(monitor)
                .owner(LoopOwner.of(agent, LlmConfig::devAgentConfig))
                .build());

        // THEN — the compressor was actually called (FAILED_EMPTY, not the < 3 small-context guard)
        assertThat(compactCalls.get()).isEqualTo(1);
        // AND — no reset on the failed compact: the basis stays the real provider counter
        // (260000) plus the chars/3 estimate of the appended compact round (52) — R-CC-19. The
        // estimate is fixture-driven (it counts the compact round's characters, agent name included).
        assertThat(memory.getTotalTokenUsed()).isEqualTo(260052);
        assertThat(memory.getCopy().stream().filter(dev.langchain4j.data.message.ToolExecutionResultMessage.class::isInstance)
                .map(dev.langchain4j.data.message.ToolExecutionResultMessage.class::cast).map(dev.langchain4j.data.message.ToolExecutionResultMessage::text))
                .containsExactly("🗜 Compact failed: compressor returned no summary for Dev");
    }
    // R-CC-2
    @Test
    @Timeout(10)
    void secondCompactInSameTurnStillDerivesOnce() {
        // GIVEN — two compactSession calls schedule exactly one end-of-round compact.
        var config = LlmConfig.builder()
                .model("main-model")
                .modelConfigs(Map.of(AgentModelConfig.COMPACT,
                        new AgentModelConfig(null, null, "compact-model", null, null, null)))
                .build();
        var configuredModel = new ConfiguredChatModel(config, new StreamMock().buildMock(r -> {
            if ("compact-model".equals(r.modelName())) {
                compactCalls.incrementAndGet();
                return ChatResponse.builder().aiMessage(AiMessage.from("Summary of the session")).build();
            }
            if (mainRounds.incrementAndGet() == 1) {
                return ChatResponse.builder()
                        .aiMessage(AiMessage.builder()
                                .toolExecutionRequests(List.of(
                                        ToolExecutionRequest.builder().id("1").name("compactSession").arguments("{}").build(),
                                        ToolExecutionRequest.builder().id("2").name("compactSession").arguments("{}").build()))
                                .build())
                        .tokenUsage(new TokenUsage(260000, 0, 260000))
                        .build();
            }
            canceled.set(true); // user cancels -> executeLoop breaks before any addResult
            return ChatResponse.builder().aiMessage(AiMessage.from("aborted")).build();
        }));
        var toolService = new ToolService();
        var agent = new AiDevAgent(configuredModel, toolService) {
            @Override
            public List<ChatMessage> buildStaticMessages(AiMonitor monitor) {
                staticRebuilds.incrementAndGet();
                return super.buildStaticMessages(monitor);
            }
        };
        var memory = agent.getMemory();
        memory.add(UserMessage.from("u1"));
        memory.add(AiMessage.from("a1"));
        memory.add(UserMessage.from("u2"));
        memory.addResult(ChatResponse.builder()
                .aiMessage(AiMessage.from("pre-compact tail"))
                .tokenUsage(new TokenUsage(260000, 0, 260000))
                .build(), List.of());
        var monitor = new AiMonitor() {
            @Override public void onChatResponse(SimpleMessage m) {}
            @Override public boolean isCanceled() { return canceled.get(); }
        };

        // WHEN — the loop runs the round carrying both compact calls
        toolService.executeLoop(ToolLoopRequest.builder()
                .memory(memory)
                .chatModel(configuredModel)
                .monitor(monitor)
                .owner(LoopOwner.of(agent, LlmConfig::devAgentConfig))
                .build());

        // THEN — only the scheduled first call reached the compressor; the second was already scheduled
        assertThat(compactCalls.get()).isEqualTo(1);
        // AND — the re-derive ran: the counter is the small post-compact estimate, not the 260000
        // AddResult value a providerUsageStale reset on the skip would leave behind
        assertThat(memory.getTotalTokenUsed()).isEqualTo(ChatMessageUtil.estimateTokens(memory.getCopy()));
        assertThat(memory.getTotalTokenUsed()).isLessThan(260000);
        // AND — the static messages were rebuilt exactly once (both directions of "genau einmal")
        assertThat(staticRebuilds.get()).isEqualTo(1);
    }

    private final AtomicInteger compactCalls = new AtomicInteger();
    private final AtomicInteger mainRounds = new AtomicInteger();
    private final AtomicBoolean canceled = new AtomicBoolean(false);
    private final AtomicInteger staticRebuilds = new AtomicInteger();
}
