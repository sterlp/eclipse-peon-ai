package org.sterl.llmpeon.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.sterl.llmpeon.StreamMock;
import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.compact.CompactConstants;
import org.sterl.llmpeon.model.CompactResult;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.tool.ToolService;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.response.ChatResponse;

class AbstractAgentCompactHandoverTest {
    private static final String SUMMARY = "Compressed history";

    // UC-CC-5
    @Test
    void longHandoverReplacesHistoryWithoutCompressor() {
        var calls = new AtomicInteger();
        var agent = agent(calls, true);
        var handover = "Durable handover. ".repeat(10).strip();

        var result = agent.compact(AiMonitor.NULL_MONITOR, handover);

        assertThat(calls.get()).isZero();
        assertSeed(agent, handover);
        assertThat(result.status()).isEqualTo(CompactResult.Status.COMPACTED);
        assertThat(result.summary()).isEqualTo(handover);
        assertThat(result.stats().model()).isNull();
        assertThat(result.stats().requestTokens()).isNull();
        assertThat(result.stats().estimateBefore()).isPositive();
        assertThat(result.stats().estimateAfter()).isPositive();
    }

    // UC-CC-6
    @Test
    void shortHandoverCompressesAndKeepsText() {
        var calls = new AtomicInteger();
        var agent = agent(calls, true);

        agent.compact(AiMonitor.NULL_MONITOR, "Next step");

        assertThat(calls.get()).isOne();
        assertSeed(agent, SUMMARY + System.lineSeparator() + System.lineSeparator() + "Next step");
    }

    @Test
    void handoverLengthIsMeasuredAfterTrim() {
        for (int length : new int[] {99, 100}) {
            var calls = new AtomicInteger();
            var agent = agent(calls, true);
            var text = "x".repeat(length);

            agent.compact(AiMonitor.NULL_MONITOR, "  " + text + "  ");

            assertThat(calls.get()).isEqualTo(length == 99 ? 1 : 0);
            assertSeed(agent, length == 99 ? SUMMARY + System.lineSeparator() + System.lineSeparator() + text : text);
        }
    }

    // UC-CC-9
    @Test
    void handoverCompactsBelowMinMessages() {
        var calls = new AtomicInteger();
        var shortAgent = agent(calls, false);
        var before = shortAgent.getMemory().getCopy();

        var skipped = shortAgent.compact(AiMonitor.NULL_MONITOR, "short");

        assertThat(skipped.status()).isEqualTo(CompactResult.Status.SKIPPED_SMALL);
        assertThat(shortAgent.getMemory().getCopy()).isEqualTo(before);
        var longAgent = agent(calls, false);
        var handover = "x".repeat(100);
        assertThat(longAgent.compact(AiMonitor.NULL_MONITOR, handover).status())
                .isEqualTo(CompactResult.Status.COMPACTED);
        assertSeed(longAgent, handover);
        assertThat(calls.get()).isZero();
    }

    private static AiDevAgent agent(AtomicInteger calls, boolean fullHistory) {
        var model = new StreamMock().buildMock(request -> {
            calls.incrementAndGet();
            return ChatResponse.builder().aiMessage(AiMessage.from(SUMMARY)).build();
        });
        var agent = new AiDevAgent(new ConfiguredChatModel(LlmConfig.newOpenAi("stub"), model), new ToolService());
        agent.addMessage(UserMessage.from("Original user request"));
        if (fullHistory) {
            agent.addMessage(AiMessage.from("Original answer"));
            agent.addMessage(UserMessage.from("Original follow-up"));
        }
        return agent;
    }

    private static void assertSeed(AiDevAgent agent, String text) {
        var memory = agent.getMemory().getCopy();
        assertThat(memory).hasSize(1);
        assertThat(memory.getFirst()).isInstanceOf(UserMessage.class);
        assertThat(UserMessages.lastText((UserMessage) memory.getFirst()))
                .isEqualTo(CompactConstants.REINSERT_MARKER + System.lineSeparator() + System.lineSeparator() + text);
    }
}
