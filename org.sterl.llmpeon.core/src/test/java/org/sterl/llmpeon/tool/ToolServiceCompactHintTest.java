package org.sterl.llmpeon.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.sterl.llmpeon.StreamMock;
import org.sterl.llmpeon.ai.AgentModelConfig;
import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.agent.AiAgent;
import org.sterl.llmpeon.agent.AiDevAgent;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.shared.ChatMessageUtil;
import org.sterl.llmpeon.tool.model.SimpleMessage;
import org.sterl.llmpeon.tool.tools.CompactSessionTool;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.TokenUsage;

class ToolServiceCompactHintTest {

    @Test
    void preTurnBandStaysAt95Percent() {
        assertThat(org.sterl.llmpeon.compact.HandleToolLoopCompactComponent.overHintBand(95000, 100000, 5)).isFalse();
        assertThat(org.sterl.llmpeon.compact.HandleToolLoopCompactComponent.overHintBand(95001, 100000, 5)).isTrue();
    }

    @Test
    void fallbackHintUsesSameBand() {
        for (int used : new int[] {92000, 92001}) {
            var memory = seedMemory(new ThreadSafeMemory(), 5);
            var response = AiMessage.from("usage");
            var input = used - ChatMessageUtil.estimateTokens(List.of(response));
            memory.addResult(ChatResponse.builder().aiMessage(response)
                    .tokenUsage(new TokenUsage(input, 0, input)).build(), List.of());
            var req = ToolLoopRequest.builder().memory(memory)
                    .chatModel(new ConfiguredChatModel(LlmConfig.builder().model("mock").autoCompactAfter(100000).build(),
                            new StreamMock().buildMock(r -> ChatResponse.builder().aiMessage(AiMessage.from("done")).build())))
                    .build();
            new org.sterl.llmpeon.compact.HandleToolLoopCompactComponent().handle(req, false);
            assertThat(fallbackMessages(memory)).hasSize(used == 92000 ? 0 : 1);
        }
    }

    // UC-CC-7
    @Test
    void compactHintAt92Percent() {
        var memory = seedMemory(new ThreadSafeMemory(), 5);
        var agent = hintAgent();
        var rounds = new AtomicInteger();
        var cm = new StreamMock().buildMock(r -> rounds.incrementAndGet() == 1
                ? toolResponseWithUsage("probe", 93000)
                : ChatResponse.builder().aiMessage(AiMessage.from("done")).build());
        var req = ToolLoopRequest.builder().memory(memory)
                .chatModel(new ConfiguredChatModel(LlmConfig.builder().model("mock").autoCompactAfter(100000).build(), cm))
                .owner(LoopOwner.of(agent, LlmConfig::devAgentConfig)).build();

        new ToolService().executeLoop(req);

        assertThat(hintMessages(memory)).hasSize(1);
        assertThat(ChatMessageUtil.toString(hintMessages(memory).getFirst()))
                .contains("CONTEXT LIMIT WARNING:", "of 100000 tokens used.",
                        "Save durable facts to docs, memory or skills first, then call 'compactSession'.",
                        "Its 'handover' replaces this whole conversation — it is all you keep.");
        org.mockito.Mockito.verify(agent, org.mockito.Mockito.never())
                .compact(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    // R-CC-4
    @Test
    @Timeout(10)
    void hintIsAddedOnce() {
        // GIVEN — 10 memory messages, an owning agent (the COMPACT_HINT branch requires one —
        // R-CC-15 hotfix: agent == null takes the fallback branch) and two consecutive tool
        // rounds, each reporting real usage (153000) above the 0.92 hint threshold of
        // autoCompactAfter (160000 * 0.92 = 147200)
        var memory = seedMemory(new ThreadSafeMemory(), 10);
        var rounds = new AtomicInteger();
        var cm = new StreamMock().buildMock(r -> rounds.incrementAndGet() <= 2
                ? toolResponse("probe")
                : ChatResponse.builder().aiMessage(AiMessage.from("done")).build());
        var hints = new ArrayList<String>();
        var monitor = hintCapturingMonitor(hints);
        var req = ToolLoopRequest.builder()
                .memory(memory)
                .chatModel(new ConfiguredChatModel(hintConfig(), cm))
                .monitor(monitor)
                .owner(LoopOwner.of(hintAgent(), LlmConfig::devAgentConfig))
                .build();

        // WHEN — two tool rounds each crossing the hint threshold
        new ToolService().executeLoop(req);

        // THEN — the hint is added exactly once (memory and monitor), not once per round
        assertThat(hintMessages(memory)).hasSize(1);
        assertThat(hints).hasSize(1);
    }

    // R-CC-4
    @Test
    @Timeout(10)
    void hintReappearsAfterSuccessfulCompact() {
        // GIVEN — a compact-capable agent; after a successful compact (memory reseeded with the
        // "Session compacted" marker) the context grows back over the hint threshold
        var config = LlmConfig.builder()
                .model("main-model")
                .autoCompactAfter(160000)
                .modelConfigs(Map.of(AgentModelConfig.COMPACT,
                        new AgentModelConfig(null, null, "compact-model", null, null, null)))
                .build();
        // The round-2 growth targets the agent's memory — resolved after the agent exists (set below).
        var memoryRef = new AtomicReference<ThreadSafeMemory>();
        var mainRounds = new AtomicInteger();
        var cm = new StreamMock().buildMock(r -> {
            if ("compact-model".equals(r.modelName())) {
                return ChatResponse.builder().aiMessage(AiMessage.aiMessage("summary")).build();
            }
            return switch (mainRounds.incrementAndGet()) {
                case 1 -> toolResponse(CompactSessionTool.NAME);
                case 2 -> {
                    growMemory(memoryRef.get()); // context fills up again after the compact
                    yield toolResponse("probe");
                }
                default -> ChatResponse.builder().aiMessage(AiMessage.from("done")).build();
            };
        });
        var toolService = new ToolService();
        var agent = new AiDevAgent(new ConfiguredChatModel(config, cm), toolService);
        // The request must share the agent's memory — compact() clears the agent's own memory.
        var memory = seedMemory(agent.getMemory(), 10);
        memoryRef.set(memory);
        var hints = new ArrayList<String>();
        var monitor = hintCapturingMonitor(hints);
        var req = ToolLoopRequest.builder()
                .memory(memory)
                .chatModel(new ConfiguredChatModel(config, cm))
                .monitor(monitor)
                .owner(LoopOwner.of(agent, LlmConfig::devAgentConfig))
                .build();

        // WHEN — round 1 compacts successfully, round 2 crosses the threshold in the NEW memory
        toolService.executeLoop(req);

        // THEN — the compact happened (marker in the new memory) and the hint re-armed exactly once
        assertThat(memory.containsUserMessage("Session compacted")).isTrue();
        assertThat(hintMessages(memory)).hasSize(1);
        assertThat(hints).hasSize(1);
    }

    // R-CC-8
    @Test
    @Timeout(10)
    void hintBoundarySharpAtMinCompactMessages() {
        // GIVEN — sharp boundary at MIN_COMPACT_MESSAGES: 1 seeded message → the history is
        // exactly 3 (the minimum) at the hint check; 2 seeded messages → 4, one above
        var below = runHintRounds(1);
        var above = runHintRounds(2);

        // THEN — no hint at the boundary (a compact would skip anyway), sharp above it
        assertThat(hintMessages(below.memory())).isEmpty();
        assertThat(below.hintLines()).isEmpty();
        assertThat(hintMessages(above.memory())).hasSize(1);
        assertThat(above.hintLines()).hasSize(1);
    }

    // R-CC-10
    @Test
    @Timeout(10)
    void hintLineCarriesTokenDiagnosis() {
        // GIVEN — 10 memory messages, an owning agent; the tool round reports real usage
        // (153000) above the hint threshold
        var memory = seedMemory(new ThreadSafeMemory(), 10);
        var rounds = new AtomicInteger();
        var cm = new StreamMock().buildMock(r -> rounds.incrementAndGet() <= 2
                ? toolResponse("probe")
                : ChatResponse.builder().aiMessage(AiMessage.from("done")).build());
        var hints = new ArrayList<String>();
        var monitor = hintCapturingMonitor(hints);
        var req = ToolLoopRequest.builder()
                .memory(memory)
                .chatModel(new ConfiguredChatModel(hintConfig(), cm))
                .monitor(monitor)
                .owner(LoopOwner.of(hintAgent(), LlmConfig::devAgentConfig))
                .build();

        // WHEN — a tool round crossing the hint threshold
        new ToolService().executeLoop(req);

        // THEN — the hint LOG line carries the diagnosis: memory = provider input (153000) + appended
        // estimate (R-CC-19 → estimate=true), model = same provider input
        assertThat(hints).hasSize(1);
        var matcher = java.util.regex.Pattern.compile("memory=(\\d+)").matcher(hints.getFirst());
        assertThat(matcher.find()).isTrue();
        assertThat(Integer.parseInt(matcher.group(1))).isGreaterThan(153000);
        assertThat(hints.getFirst())
                .contains("model=153000")
                .contains("(estimate=true)")
                .contains(" estimate=");
    }

    // R-CC-10
    @Test
    @Timeout(10)
    void hintLineShowsMemoryDivergingFromModel() {
        // GIVEN — round 1 reports input 80211; round 2 grows the context with big messages and reports NO
        // usage, so the counter becomes an estimate that drifts far above the (unchanged) model value.
        // Per-test budget 210000 (R-CC-18): round 2's estimate (≈200k) must land in the HINT band
        // (199500 < est ≤ 210000), not over budget — over budget the gate compacts directly.
        var memory = seedMemory(new ThreadSafeMemory(), 10);
        var rounds = new AtomicInteger();
        var cm = new StreamMock().buildMock(r -> switch (rounds.incrementAndGet()) {
            case 1 -> toolResponseWithUsage("probe", 80211);
            case 2 -> {
                for (int i = 0; i < 3; i++) memory.add(AiMessage.from("G".repeat(200000)));
                yield toolResponseNoUsage("probe");
            }
            default -> ChatResponse.builder().aiMessage(AiMessage.from("done")).build();
        });
        var hints = new ArrayList<String>();
        var monitor = hintCapturingMonitor(hints);
        var req = ToolLoopRequest.builder()
                .memory(memory)
                .chatModel(new ConfiguredChatModel(
                        LlmConfig.builder().model("mock").autoCompactAfter(210000).build(), cm))
                .monitor(monitor)
                .owner(LoopOwner.of(hintAgent(), LlmConfig::devAgentConfig))
                .build();

        // WHEN — round 2 crosses the threshold on an estimated (no-usage) counter
        new ToolService().executeLoop(req);

        // THEN — the hint LOG line shows the divergence: memory is an estimate above the model, model exact
        assertThat(hints).hasSize(1);
        var matcher = java.util.regex.Pattern.compile("memory=(\\d+)").matcher(hints.getFirst());
        assertThat(matcher.find()).isTrue();
        assertThat(Integer.parseInt(matcher.group(1))).isGreaterThan(80211);
        assertThat(hints.getFirst()).contains("model=80211").contains("(estimate=true)");
    }

    // R-CC-10
    @Test
    @Timeout(10)
    void hintUserMessageCarriesNoTokenDiagnosis() {
        // GIVEN — a tool round that fires the hint (real usage above the threshold, owning agent present)
        var memory = seedMemory(new ThreadSafeMemory(), 10);
        var rounds = new AtomicInteger();
        var cm = new StreamMock().buildMock(r -> rounds.incrementAndGet() <= 2
                ? toolResponse("probe")
                : ChatResponse.builder().aiMessage(AiMessage.from("done")).build());
        var monitor = hintCapturingMonitor(new ArrayList<>());
        var req = ToolLoopRequest.builder()
                .memory(memory)
                .chatModel(new ConfiguredChatModel(hintConfig(), cm))
                .monitor(monitor)
                .owner(LoopOwner.of(hintAgent(), LlmConfig::devAgentConfig))
                .build();

        // WHEN
        new ToolService().executeLoop(req);

        // THEN — the diagnosis stays on the LOG line only; the COMPACT_HINT UserMessage (LLM context) is clean
        var hintMsgs = hintMessages(memory);
        assertThat(hintMsgs).hasSize(1);
        var text = ChatMessageUtil.toString(hintMsgs.getFirst());
        assertThat(text).doesNotContain("memory=").doesNotContain("model=").doesNotContain(" estimate=");
    }

    // R-CC-15 hotfix (Bug A, docs/open-points.md): the fallback hint (no owning agent / no
    // compact tool) is added once per memory — never once per iteration above the limit
    @Test
    @Timeout(10)
    void fallbackHintIsAddedOnce() {
        // GIVEN — no owning agent (agent == null → fallback branch) and two consecutive tool
        // rounds, each reporting usage above the hint threshold
        var memory = seedMemory(new ThreadSafeMemory(), 10);
        var rounds = new AtomicInteger();
        var cm = new StreamMock().buildMock(r -> rounds.incrementAndGet() <= 2
                ? toolResponse("probe")
                : ChatResponse.builder().aiMessage(AiMessage.from("done")).build());
        var req = ToolLoopRequest.builder()
                .memory(memory)
                .chatModel(new ConfiguredChatModel(hintConfig(), cm))
                .monitor(new AiMonitor() {
                    @Override public void onChatResponse(SimpleMessage m) {}
                })
                .build();

        // WHEN — two tool rounds each crossing the hint threshold
        new ToolService().executeLoop(req);

        // THEN — the fallback message is there exactly once, not once per round
        assertThat(fallbackMessages(memory)).hasSize(1);
    }

    private static LlmConfig hintConfig() {
        return LlmConfig.builder().model("mock").autoCompactAfter(160000).build();
    }

    /** A minimal owning agent: the COMPACT_HINT branch requires one (R-CC-15 hotfix: agent == null → fallback). */
    private static AiAgent hintAgent() {
        var agent = mock(AiAgent.class);
        when(agent.getName()).thenReturn("Peon-Dev");
        return agent;
    }


    private static ThreadSafeMemory seedMemory(ThreadSafeMemory memory, int messages) {
        for (int i = 0; i < messages; i++) {
            memory.add(i % 2 == 0 ? UserMessage.from("seed " + i) : AiMessage.from("seed " + i));
        }
        return memory;
    }

    /** One tool round above the hint threshold; returns the memory and the hint LOG lines. */
    private record HintRun(ThreadSafeMemory memory, List<String> hintLines) {}

    private HintRun runHintRounds(int seeded) {
        var memory = seedMemory(new ThreadSafeMemory(), seeded);
        var rounds = new AtomicInteger();
        var cm = new StreamMock().buildMock(r -> rounds.incrementAndGet() == 1
                ? toolResponse("probe")
                : ChatResponse.builder().aiMessage(AiMessage.from("done")).build());
        var hints = new ArrayList<String>();
        var req = ToolLoopRequest.builder()
                .memory(memory)
                .chatModel(new ConfiguredChatModel(hintConfig(), cm))
                .monitor(hintCapturingMonitor(hints))
                .owner(LoopOwner.of(hintAgent(), LlmConfig::devAgentConfig))
                .build();
        new ToolService().executeLoop(req);
        return new HintRun(memory, hints);
    }

    /** Adds 10 small messages and a real usage above the hint threshold (153000 > 147200). */
    private static void growMemory(ThreadSafeMemory memory) {
        for (int i = 0; i < 10; i++) {
            memory.add(i % 2 == 0 ? UserMessage.from("grow " + i) : AiMessage.from("grow " + i));
        }
        memory.addResult(ChatResponse.builder()
                .aiMessage(AiMessage.from("context refilled"))
                .tokenUsage(new TokenUsage(153000, 0, 153000))
                .build(), List.of());
    }

    private static ChatResponse toolResponse(String toolName) {
        return ChatResponse.builder()
                .aiMessage(AiMessage.builder()
                        .toolExecutionRequests(List.of(ToolExecutionRequest.builder()
                                .id("1").name(toolName).arguments("{}").build()))
                        .build())
                .tokenUsage(new TokenUsage(153000, 0, 153000))
                .build();
    }

    private static ChatResponse toolResponseWithUsage(String toolName, int input) {
        return ChatResponse.builder()
                .aiMessage(AiMessage.builder()
                        .toolExecutionRequests(List.of(ToolExecutionRequest.builder()
                                .id("1").name(toolName).arguments("{}").build()))
                        .build())
                .tokenUsage(new TokenUsage(input, 0, input))
                .build();
    }

    private static ChatResponse toolResponseNoUsage(String toolName) {
        return ChatResponse.builder()
                .aiMessage(AiMessage.builder()
                        .toolExecutionRequests(List.of(ToolExecutionRequest.builder()
                                .id("1").name(toolName).arguments("{}").build()))
                        .build())
                .build();
    }

    private static AiMonitor hintCapturingMonitor(List<String> hints) {
        return new AiMonitor() {
            // a monitor below an agent entry receives the loop's tool lines as TOOL chat messages
            // — an OwnerMonitor builds them there (ADR-0078)
            @Override public void onChatResponse(SimpleMessage m) {
                if (m.role() == SimpleMessage.Type.TOOL) onTool(m.message());
            }
            @Override public void onTool(String message) {
                if (message.contains("🗜 Compact hint")) hints.add(message);
            }
        };
    }

    private static List<UserMessage> hintMessages(ThreadSafeMemory memory) {
        return memory.getCopy().stream()
                .filter(m -> m instanceof UserMessage um && ChatMessageUtil.toString(um).contains("CONTEXT LIMIT WARNING"))
                .map(m -> (UserMessage) m)
                .toList();
    }

    private static List<UserMessage> fallbackMessages(ThreadSafeMemory memory) {
        return memory.getCopy().stream()
                .filter(m -> m instanceof UserMessage um && ChatMessageUtil.toString(um).contains("cannot be compacted"))
                .map(m -> (UserMessage) m)
                .toList();
    }
}
