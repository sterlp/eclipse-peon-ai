package org.sterl.llmpeon.poagent.tools;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sterl.llmpeon.StreamMock;
import org.sterl.llmpeon.agent.AiAgent;
import org.sterl.llmpeon.agent.AiDevAgent;
import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.model.CompactResult;
import org.sterl.llmpeon.plan.PlanFiles;
import org.sterl.llmpeon.plan.PlanListener;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.shared.TokenStats;
import org.sterl.llmpeon.tool.ToolLoopRequest;
import org.sterl.llmpeon.tool.ToolService;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.TokenUsage;

class PoDelegateToolStatsLineTest {
    @TempDir Path root;

    private PoDelegateTool tool(ConfiguredChatModel model, AiMonitor monitor, int budget, AiAgent agent) {
        var tool = new PoDelegateTool(agent, agent, agent,
                new PlanFiles(() -> root, Clock.systemUTC(), PlanListener.NONE), a -> List.of(), () -> budget);
        tool.withToolRequest(ToolLoopRequest.builder().memory(new ThreadSafeMemory())
                .chatModel(model).monitor(monitor).build());
        return tool;
    }

    private ConfiguredChatModel model(String locale, TokenUsage... usages) {
        return model(LlmConfig.newOllama("foo").toBuilder().locale(locale).build(), usages);
    }

    private ConfiguredChatModel model(LlmConfig config, TokenUsage... usages) {
        var index = new AtomicInteger();
        var stream = new StreamMock();
        return new ConfiguredChatModel(config,
                stream.buildMock(req -> ChatResponse.builder().aiMessage(AiMessage.from("ANSWER"))
                        .tokenUsage(usages[index.getAndIncrement()]).build()));
    }

    @Test
    void assignmentLineFollowsTheConfiguredLocale() {
        assertLocale("de-DE", "1,2M");
        assertLocale("en-US", "1.2M");
    }

    private void assertLocale(String locale, String sent) {
        var usage = mock(dev.langchain4j.model.openai.OpenAiTokenUsage.class);
        when(usage.inputTokenCount()).thenReturn(1200000);
        when(usage.outputTokenCount()).thenReturn(30000);
        var details = mock(dev.langchain4j.model.openai.OpenAiTokenUsage.InputTokensDetails.class);
        when(details.cachedTokens()).thenReturn(900000);
        when(usage.inputTokensDetails()).thenReturn(details);
        var model = model(locale, usage);
        var result = tool(model, AiMonitor.NULL_MONITOR, 0, new AiDevAgent(model, new ToolService())).askDev("go");
        assertThat(result).startsWith("Dev done ").contains(" · ↑ " + sent + " (cached 900k) · ↓ 30k")
                .endsWith("\nANSWER");
    }

    @Test
    void secondAssignmentCountsFromScratch() {

        var totals = new TokenStats();
        var monitor = new AiMonitor() {
            @Override public void onChatResponse(org.sterl.llmpeon.tool.model.SimpleMessage message) {}
            @Override public void onTokenUsage(TokenUsage usage) { totals.add(usage); }
        };
        var model = model("en-US", new TokenUsage(500000, 10000), new TokenUsage(80000, 20000));
        var tool = tool(model, monitor, 0, new AiDevAgent(model, new ToolService()));
        assertThat(tool.askDev("first")).contains(" · ↑ 500k · ↓ 10k");
        assertThat(tool.askDev("second")).contains(" · ↑ 80k · ↓ 20k").doesNotContain("%");
        assertThat(totals.getSent()).isEqualTo(580000);
        assertThat(totals.getReceived()).isEqualTo(30000);
    }

    @Test
    void preDelegationCompactIsPartOfTheAssignmentLine() {
        var model = model("en-US", new TokenUsage(1000, 5000), new TokenUsage(2000, 10000));
        var agent = new AiDevAgent(model, new ToolService());
        for (int i = 0; i < 2; i++) {
            agent.getMemory().add(UserMessage.from("seed " + "x".repeat(3000)));
            agent.getMemory().add(AiMessage.from("old reply"));
        }
        var result = tool(model, AiMonitor.NULL_MONITOR, 500, agent).askDev("go");
        assertThat(result).contains(" · ↑ 3k · ↓ 15k · 1 compacts");
    }

    @Test
    void preTurnCompactIsPartOfTheAssignmentLine() {
        var model = model(LlmConfig.newOllama("foo").toBuilder().locale("en-US").autoCompactAfter(500).build(),
                new TokenUsage(1000, 5000), new TokenUsage(2000, 10000));
        var agent = new AiDevAgent(model, new ToolService());
        for (int i = 0; i < 2; i++) {
            agent.getMemory().add(UserMessage.from("seed " + "x".repeat(3000)));
            agent.getMemory().add(AiMessage.from("old reply"));
        }
        var result = tool(model, AiMonitor.NULL_MONITOR, 0, agent).askDev("go");
        assertThat(result).contains(" · ↑ 3k · ↓ 15k · 1 compacts");
    }

    @Test
    void nestedSearchTokensCountExactlyOnceInTheAssignment() {
        var calls = new AtomicInteger();
        var config = LlmConfig.newOllama("foo").toBuilder().locale("en-US").autoCompactAfter(0).build();
        var model = new ConfiguredChatModel(config, new StreamMock().buildMock(req -> {
            int call = calls.incrementAndGet();
            var answer = call == 1
                    ? AiMessage.from(dev.langchain4j.agent.tool.ToolExecutionRequest.builder()
                            .id("search").name("searchAgent").arguments("{\"prompt\":\"find it\"}").build())
                    : AiMessage.from("ANSWER");
            return ChatResponse.builder().aiMessage(answer).tokenUsage(new TokenUsage(call * 1000, call * 2000)).build();
        }));
        var result = tool(model, AiMonitor.NULL_MONITOR, 0, new AiDevAgent(model, new ToolService())).askDev("go");
        assertThat(calls.get()).isEqualTo(3);
        assertThat(result).contains(" · ↑ 6k · ↓ 12k").endsWith("\nANSWER");
    }

    @Test
    void failedAssignmentStartsWithFailedStatsLine() {
        var model = model("en-US", new TokenUsage(1, 1));
        var agent = mock(AiAgent.class);
        when(agent.getName()).thenReturn("Dev");
        when(agent.getMemory()).thenReturn(new ThreadSafeMemory());
        when(agent.call((String) any(), any())).thenThrow(new IllegalStateException("broken"));
        var problems = new ArrayList<String>();
        var monitor = new AiMonitor() {
            @Override public void onChatResponse(org.sterl.llmpeon.tool.model.SimpleMessage message) {}
            @Override public void onProblem(String message) { problems.add(message); }
        };
        var result = tool(model, monitor, 0, agent).askDev("go");
        assertThat(result).startsWith("Dev failed ").endsWith("\nFailed: Dev broken");
        assertThat(problems).containsExactly(result.lines().findFirst().orElseThrow() + " broken");
    }
}
