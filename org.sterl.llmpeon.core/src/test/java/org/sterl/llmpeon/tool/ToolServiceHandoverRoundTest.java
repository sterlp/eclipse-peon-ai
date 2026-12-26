package org.sterl.llmpeon.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.sterl.llmpeon.StreamMock;
import org.sterl.llmpeon.agent.AiDevAgent;
import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.shared.ChatMessageUtil;
import org.sterl.llmpeon.tool.tools.CompactSessionTool;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.TokenUsage;

class ToolServiceHandoverRoundTest {
    private static final String HANDOVER = "Durable handover: ".repeat(10);

    // UC-CC-8
    @Test
    void restOfRoundFollowsReseed() {
        for (int position = 0; position < 4; position++) {
            var calls = new ArrayList<ToolExecutionRequest>();
            if (position < 3) {
                calls.add(call("a", "missingA", "{}"));
                calls.add(call("b", "missingB", "{}"));
            }
            calls.add(Math.min(position, calls.size()), call("compact", CompactSessionTool.NAME,
                    "{\"handover\":\"" + HANDOVER + "\"}"));
            var fixture = new Fixture(calls, true);
            fixture.run();
            var messages = fixture.next;
            assertThat(messages.getFirst()).isInstanceOf(UserMessage.class);
            assertThat(ChatMessageUtil.toString(messages.getFirst())).contains("Session compacted:", HANDOVER.strip());
            if (position == 3) {
                assertThat(messages).hasSize(1);
                assertThat(ChatMessageUtil.toString(messages.getFirst())).contains("follow-up");
            } else {
                assertThat(messages).hasSize(6);
                var ai = (AiMessage) messages.get(1);
                assertThat(ai.text()).isNull();
                assertThat(ai.thinking()).isNull();
                assertThat(ai.toolExecutionRequests()).extracting(ToolExecutionRequest::id).containsExactly("a", "b");
                assertThat(messages.stream().filter(ToolExecutionResultMessage.class::isInstance)
                        .map(ToolExecutionResultMessage.class::cast).map(ToolExecutionResultMessage::id)).containsExactly("a", "b");
                assertThat(ChatMessageUtil.toString(messages.getLast())).contains("follow-up");
                assertThat(fixture.tokensBeforeFresh).isLessThan(260000);
                assertThat(fixture.providerBeforeFresh).isNull();
            }
            assertThat(fixture.committed.get()).isEqualTo(1);
        }
    }

    @Test
    void onlyCompactUsesNextFreshProviderValue() {
        var fixture = new Fixture(List.of(call("compact", CompactSessionTool.NAME,
                "{\"handover\":\"" + HANDOVER + "\"}")), false);
        fixture.run();
        assertThat(fixture.agent.getMemory().getLastProviderInputTokens()).isEqualTo(12345);
        assertThat(fixture.agent.getMemory().getTotalTokenUsed()).isGreaterThanOrEqualTo(12345);
    }

    @Test
    void cancelBeforeAppendRoundDoesNotCompact() {
        var fixture = new Fixture(List.of(call("compact", CompactSessionTool.NAME,
                "{\"handover\":\"" + HANDOVER + "\"}"), call("cancel", "cancel", "{}")), false);
        var before = fixture.agent.getMemory().getCopy();
        fixture.service.cancelTool = true;
        org.assertj.core.api.Assertions.assertThatThrownBy(fixture::run)
                .isInstanceOf(java.util.concurrent.CancellationException.class);
        assertThat(fixture.agent.getMemory().getCopy()).containsExactlyElementsOf(before);
        assertThat(fixture.committed.get()).isZero();
    }

    @Test
    void urgentAndCompletionRidersSurviveCompactResults() {
        for (boolean failure : List.of(false, true)) {
            for (boolean otherCalls : List.of(false, true)) {
                var calls = new ArrayList<ToolExecutionRequest>();
                calls.add(call(null, CompactSessionTool.NAME, "{\"handover\":\"" + HANDOVER + "\"}"));
                if (failure) calls.add(call(null, CompactSessionTool.NAME, "{}"));
                if (otherCalls) calls.add(call("a", "missingA", "{}"));
                var fixture = new Fixture(calls, false, failure);
                fixture.service.rider = "completion-rider";
                fixture.agent.queueUrgentMessage("urgent-rider");
                fixture.run();
                var rendered = ChatMessageUtil.readChatMessage(fixture.next);
                assertThat(rendered.split("urgent-rider", -1)).hasSize(2);
                assertThat(rendered.split("completion-rider", -1)).hasSize(2);
                assertThat(fixture.committed.get()).isEqualTo(1);
                if (failure) {
                    assertThat(fixture.next.stream().filter(ToolExecutionResultMessage.class::isInstance)
                            .map(ToolExecutionResultMessage.class::cast)
                            .filter(r -> CompactSessionTool.NAME.equals(r.toolName())))
                            .allSatisfy(r -> assertThat(r.text()).startsWith("🗜 Compact failed:"));
                }
            }
        }
    }

    @Test
    void shortHandoverCompressorRetriesTransientApiError() {
        var fixture = new Fixture(List.of(
                call("compact", CompactSessionTool.NAME, "{\"handover\":\"Next step\"}"),
                call("a", "missingA", "{}")), false);
        fixture.retryCompressor = true;
        fixture.agent.addMessage(UserMessage.from("Original follow-up"));
        org.assertj.core.api.Assertions.assertThatCode(fixture::run).doesNotThrowAnyException();
        assertThat(fixture.compactStatus).isEqualTo(org.sterl.llmpeon.model.CompactResult.Status.COMPACTED);
        assertThat(fixture.compressorCalls.get()).isEqualTo(2);
        assertThat(fixture.agent.getMemory().getCopy().stream()
                .filter(ToolExecutionResultMessage.class::isInstance)
                .map(ToolExecutionResultMessage.class::cast)
                .map(ToolExecutionResultMessage::id)).containsExactly("a");
    }

    private static ToolExecutionRequest call(String id, String name, String arguments) {
        return ToolExecutionRequest.builder().id(id).name(name).arguments(arguments).build();
    }

    private static class CancelService extends ToolService {
        boolean cancelTool;
        String rider;
        @Override public ToolExecutionResultMessage execute(ToolExecutionRequest tr, ToolLoopRequest req) {
            if (cancelTool && "cancel".equals(tr.name())) throw new java.util.concurrent.CancellationException("stop");
            var result = super.execute(tr, req);
            if (rider != null && CompactSessionTool.NAME.equals(tr.name())) {
                result = ToolExecutionResultMessage.from(result.id(), result.toolName(), result.text() + "\n\n" + rider);
                rider = null;
            }
            return result;
        }
    }

    private static class Fixture {
        final AtomicInteger committed = new AtomicInteger();
        final ToolLoopRequest request;
        final CancelService service = new CancelService();
        AiDevAgent agent;
        List<ChatMessage> next;
        int tokensBeforeFresh;
        Integer providerBeforeFresh;
        boolean retryCompressor;
        boolean compressing;
        final AtomicInteger compressorCalls = new AtomicInteger();
        org.sterl.llmpeon.model.CompactResult.Status compactStatus;

        Fixture(List<ToolExecutionRequest> calls, boolean followUp) {
            this(calls, followUp, false);
        }

        Fixture(List<ToolExecutionRequest> calls, boolean followUp, boolean failure) {
            var rounds = new AtomicInteger();
            var model = new ConfiguredChatModel(LlmConfig.builder().model("main").autoCompactAfter(0).build(),
                    new StreamMock().buildMock(r -> {
                        if (compressing && retryCompressor) {
                            if (compressorCalls.incrementAndGet() == 1) {
                                throw new dev.langchain4j.exception.HttpException(503, "temporarily unavailable");
                            }
                            return ChatResponse.builder().aiMessage(AiMessage.from("Compressed history")).build();
                        }
                        if (rounds.incrementAndGet() == 1) {
                            return ChatResponse.builder().aiMessage(AiMessage.builder().text("discard text")
                                    .thinking("discard thinking").toolExecutionRequests(calls).build())
                                    .tokenUsage(new TokenUsage(260000, 0, 260000)).build();
                        }
                        next = r.messages().stream().filter(m -> !(m instanceof dev.langchain4j.data.message.SystemMessage)).toList();
                        tokensBeforeFresh = agent.getMemory().getTotalTokenUsed();
                        providerBeforeFresh = agent.getMemory().getLastProviderInputTokens();
                        return ChatResponse.builder().aiMessage(AiMessage.from("done"))
                                .tokenUsage(new TokenUsage(12345, 0, 12345)).build();
                    }));
            agent = new AiDevAgent(model, service) {
                @Override public void queuedInputsCommitted() { committed.incrementAndGet(); super.queuedInputsCommitted(); }
                @Override public org.sterl.llmpeon.model.CompactResult compact(AiMonitor monitor, String handover) {
                    if (failure) return org.sterl.llmpeon.model.CompactResult.failedEmpty(null, "empty");
                    compressing = true;
                    try {
                        var result = super.compact(monitor, handover);
                        compactStatus = result.status();
                        return result;
                    } finally {
                        compressing = false;
                    }
                }
            };
            agent.getMemory().add(UserMessage.from("old history"));
            agent.getMemory().add(AiMessage.from("old answer"));
            request = ToolLoopRequest.builder().chatModel(model).memory(agent.getMemory())
                    .owner(LoopOwner.of(agent, LlmConfig::devAgentConfig)).monitor(AiMonitor.NULL_MONITOR)
                    .retry(new org.sterl.llmpeon.streaming.ApiRetry(10)).build();
            if (followUp) request.appendAfterResults(UserMessage.from("follow-up"));
        }

        void run() { service.executeLoop(request); }
    }
}
