package org.sterl.llmpeon.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.sterl.llmpeon.StreamMock;
import org.sterl.llmpeon.agent.model.ContextInput;
import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.compact.CompactConstants;
import org.sterl.llmpeon.model.CompactResult;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.tool.ToolService;
import org.sterl.llmpeon.tool.model.SimpleMessage;
import org.sterl.llmpeon.tool.tools.CompactSessionTool;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.response.ChatResponse;

class OneTimeOrderSnapshotTest {
    private static final ContextInput ORDER = new ContextInput("context: Using 🧩: review", "Review task");

    private AiDevAgent simpleAgent() {
        var cm = new StreamMock().buildMock(request -> ChatResponse.builder().aiMessage(AiMessage.from("done")).build());
        return new AiDevAgent(new ConfiguredChatModel(LlmConfig.builder().model("mock").build(), cm), new ToolService());
    }

    private List<dev.langchain4j.data.message.Content> latestUser(AiDevAgent agent) {
        return agent.getMemory().getCopy().stream().filter(UserMessage.class::isInstance)
                .map(UserMessage.class::cast).reduce((a, b) -> b).orElseThrow().contents();
    }

    // context-architecture Turn-Schnappschuss
    @Test
    void clearDropsAWaitingOrder() {
        var agent = simpleAgent();
        agent.addOneTimeOrder(ORDER);
        agent.call("first", AiMonitor.NULL_MONITOR);
        assertThat(latestUser(agent)).contains(TextContent.from(ORDER.toString()));
        agent.addOneTimeOrder(ORDER);
        agent.clear();
        agent.call("second", AiMonitor.NULL_MONITOR);
        assertThat(latestUser(agent)).doesNotContain(TextContent.from(ORDER.toString()));
    }

    // context-architecture Turn-Schnappschuss
    @Test
    void orderExpiresAtTurnEnd() {
        var compactNext = new java.util.concurrent.atomic.AtomicBoolean();
        var cm = new StreamMock().buildMock(request -> {
            if (compactNext.getAndSet(false)) {
                return ChatResponse.builder().aiMessage(AiMessage.builder().toolExecutionRequests(List.of(
                        ToolExecutionRequest.builder().id("next").name(CompactSessionTool.NAME).arguments("{}").build()))
                        .build()).build();
            }
            return ChatResponse.builder().aiMessage(AiMessage.from("done")).build();
        });
        var agent = new AiDevAgent(new ConfiguredChatModel(LlmConfig.builder().model("mock").build(), cm), new ToolService());
        agent.addOneTimeOrder(ORDER);
        agent.call("first", AiMonitor.NULL_MONITOR);
        assertThat(latestUser(agent)).contains(TextContent.from(ORDER.toString()));
        agent.addMessage(UserMessage.from("more history"));
        assertThat(agent.compact(AiMonitor.NULL_MONITOR).status()).isEqualTo(CompactResult.Status.COMPACTED);
        assertThat(latestUser(agent)).doesNotContain(TextContent.from(ORDER.toString()));
        agent.addMessage(AiMessage.from("reply after compact"));
        agent.addMessage(UserMessage.from("more work"));
        compactNext.set(true);
        var reseeded = new AtomicReference<List<ChatMessage>>();
        agent.call("next", new AiMonitor() {
            @Override public void onChatResponse(SimpleMessage message) {}
            @Override public void onCompactCompleted(String name, CompactResult result) {
                if (result.status() == CompactResult.Status.COMPACTED) reseeded.set(agent.getMemory().getCopy());
            }
        });
        assertThat(reseeded.get()).hasSize(1);
        assertThat(((UserMessage) reseeded.get().getFirst()).contents()).doesNotContain(TextContent.from(ORDER.toString()));
    }

    // context-architecture Turn-Schnappschuss
    @Test
    void compactOutsideATurnLeavesTheWaitingOrder() {
        var agent = simpleAgent();
        agent.addMessage(UserMessage.from("first"));
        agent.addMessage(AiMessage.from("reply"));
        agent.addMessage(UserMessage.from("second"));
        agent.addOneTimeOrder(ORDER);
        assertThat(agent.compact(AiMonitor.NULL_MONITOR).status()).isEqualTo(CompactResult.Status.COMPACTED);
        var reseeded = latestUser(agent);
        agent.call("next", AiMonitor.NULL_MONITOR);
        assertThat(latestUser(agent)).containsOnlyOnce(TextContent.from(ORDER.toString()));
        assertThat(reseeded).doesNotContain(TextContent.from(ORDER.toString()));
    }

    // context-architecture Turn-Schnappschuss
    @Test
    void orderIsNeverDeduped() {
        var agent = simpleAgent();
        agent.addMessage(UserMessage.from(ORDER.toString()));
        agent.addMessage(AiMessage.from("reply"));
        agent.addOneTimeOrder(ORDER);
        agent.addOneTimeOrder(ORDER);
        agent.call("next", AiMonitor.NULL_MONITOR);
        assertThat(latestUser(agent)).containsExactly(TextContent.from(ORDER.toString()),
                TextContent.from(ORDER.toString()), TextContent.from("next"));
    }

    // context-architecture Turn-Schnappschuss
    @Test
    void twoOrdersMergeIntoTheNextTurn() {
        var ref = new AtomicReference<AiDevAgent>();
        var rounds = new AtomicInteger();
        var second = new ContextInput("context: release", "Release task");
        var cm = new StreamMock().buildMock(request -> {
            if (rounds.incrementAndGet() == 1) {
                ref.get().addOneTimeOrder(ORDER);
                ref.get().addOneTimeOrder(second);
                ref.get().queueMessage("follow-up");
            }
            return ChatResponse.builder().aiMessage(AiMessage.from("done")).build();
        });
        var agent = new AiDevAgent(new ConfiguredChatModel(LlmConfig.builder().model("mock").build(), cm), new ToolService());
        ref.set(agent);
        agent.call("first", AiMonitor.NULL_MONITOR);
        assertThat(rounds.get()).isEqualTo(2);
        assertThat(latestUser(agent).subList(0, 2)).containsExactly(TextContent.from(ORDER.toString()), TextContent.from(second.toString()));
        assertThat(latestUser(agent)).containsOnlyOnce(TextContent.from(ORDER.toString()), TextContent.from(second.toString()));
    }

    // context-architecture Turn-Schnappschuss
    @Test
    void budgetCompactInsideTheTurnReseedsTheOrder() {
        var rounds = new AtomicInteger();
        var compressorInput = new AtomicReference<List<dev.langchain4j.data.message.Content>>();
        var cm = new StreamMock().buildMock(request -> {
            if ("compact-model".equals(request.modelName())) {
                compressorInput.set(request.messages().stream().filter(UserMessage.class::isInstance)
                        .map(UserMessage.class::cast).flatMap(m -> m.contents().stream()).toList());
                return ChatResponse.builder().aiMessage(AiMessage.from("summary")).build();
            }
            boolean first = rounds.incrementAndGet() == 1;
            var message = first ? AiMessage.builder().toolExecutionRequests(List.of(
                    ToolExecutionRequest.builder().id("budget").name("unknownTool").arguments("{}").build())).build()
                    : AiMessage.from("done");
            return ChatResponse.builder().aiMessage(message)
                    .tokenUsage(new dev.langchain4j.model.output.TokenUsage(first ? 85000 : 10, 0)).build();
        });
        var config = LlmConfig.builder().model("mock").autoCompactAfter(80000)
                .modelConfigs(java.util.Map.of(org.sterl.llmpeon.ai.AgentModelConfig.COMPACT,
                        new org.sterl.llmpeon.ai.AgentModelConfig(null, null, "compact-model", null, null, null))).build();
        var agent = new AiDevAgent(new ConfiguredChatModel(config, cm), new ToolService());
        agent.addMessage(UserMessage.from("history"));
        agent.addMessage(AiMessage.from("reply"));
        agent.addOneTimeOrder(ORDER);
        var reseeded = new AtomicReference<List<ChatMessage>>();
        agent.call("first", new AiMonitor() {
            @Override public void onChatResponse(SimpleMessage message) {}
            @Override public void onCompactCompleted(String name, CompactResult result) {
                if (result.status() == CompactResult.Status.COMPACTED) reseeded.set(agent.getMemory().getCopy());
            }
        });
        assertThat(compressorInput.get()).isNotNull().doesNotContain(TextContent.from(ORDER.toString()));
        assertThat(reseeded.get()).hasSize(1);
        assertThat(((UserMessage) reseeded.get().getFirst()).contents()).containsExactly(TextContent.from(ORDER.toString()),
                TextContent.from(CompactConstants.REINSERT_MARKER + System.lineSeparator() + System.lineSeparator() + "summary"));
    }

    // context-architecture Turn-Schnappschuss
    @Test
    void orderEmitsNoLoadingLine() {
        var rounds = new AtomicInteger();
        var cm = new StreamMock().buildMock(request -> rounds.incrementAndGet() == 1
                ? ChatResponse.builder().aiMessage(AiMessage.builder().toolExecutionRequests(List.of(
                        ToolExecutionRequest.builder().id("1").name(CompactSessionTool.NAME).arguments("{}").build())).build()).build()
                : ChatResponse.builder().aiMessage(AiMessage.from("done")).build());
        var agent = new AiDevAgent(new ConfiguredChatModel(LlmConfig.builder().model("mock").build(), cm), new ToolService());
        agent.addMessage(UserMessage.from("history"));
        agent.addMessage(AiMessage.from("reply"));
        var lines = new java.util.ArrayList<String>();
        agent.addOneTimeOrder(ORDER);
        agent.call("first", new AiMonitor() {
            @Override public void onChatResponse(SimpleMessage message) {
                if (message.role() == SimpleMessage.Type.TOOL) lines.add(message.message());
            }
            @Override public void onTool(String message) { lines.add(message); }
        });
        assertThat(latestUser(agent)).contains(TextContent.from(ORDER.toString()));
        assertThat(lines).noneMatch(line -> line.contains("Using 🧩: review"));
    }

    // context-architecture Turn-Schnappschuss
    @Test
    void orderArrivingMidTurnWaitsForTheNextTurn() {
        var ref = new AtomicReference<AiDevAgent>();
        var rounds = new AtomicInteger();
        var cm = new StreamMock().buildMock(request -> {
            if (rounds.incrementAndGet() == 1) {
                ref.get().addOneTimeOrder(ORDER);
                return ChatResponse.builder().aiMessage(AiMessage.builder().toolExecutionRequests(List.of(
                        ToolExecutionRequest.builder().id("1").name(CompactSessionTool.NAME).arguments("{}").build())).build()).build();
            }
            return ChatResponse.builder().aiMessage(AiMessage.from("done")).build();
        });
        var agent = new AiDevAgent(new ConfiguredChatModel(LlmConfig.builder().model("mock").build(), cm), new ToolService());
        ref.set(agent);
        agent.addMessage(UserMessage.from("history"));
        agent.addMessage(AiMessage.from("reply"));
        var reseeded = new AtomicReference<List<ChatMessage>>();
        agent.call("first", new AiMonitor() {
            @Override public void onChatResponse(SimpleMessage message) {}
            @Override public void onCompactCompleted(String name, CompactResult result) {
                if (result.status() == CompactResult.Status.COMPACTED) reseeded.set(agent.getMemory().getCopy());
            }
        });
        assertThat(reseeded.get()).hasSize(1);
        assertThat(((UserMessage) reseeded.get().getFirst()).contents()).doesNotContain(TextContent.from(ORDER.toString()));
        agent.call("next", AiMonitor.NULL_MONITOR);
        assertThat(latestUser(agent)).containsOnlyOnce(TextContent.from(ORDER.toString()));
    }

    // context-architecture Turn-Schnappschuss
    @Test
    void orderIsDroppedWhenTheTurnThrows() {
        var fail = new java.util.concurrent.atomic.AtomicBoolean(true);
        var cm = new StreamMock().buildMock(request -> {
            if (fail.get()) throw new IllegalStateException("model failed");
            return ChatResponse.builder().aiMessage(AiMessage.from("summary")).build();
        });
        var agent = new AiDevAgent(new ConfiguredChatModel(LlmConfig.builder().model("mock").build(), cm), new ToolService());
        agent.addOneTimeOrder(ORDER);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> agent.call("first", AiMonitor.NULL_MONITOR))
                .isInstanceOf(RuntimeException.class);
        assertThat(latestUser(agent)).contains(TextContent.from(ORDER.toString()));
        agent.addMessage(AiMessage.from("reply"));
        agent.addMessage(UserMessage.from("more history"));
        fail.set(false);
        assertThat(agent.compact(AiMonitor.NULL_MONITOR).status()).isEqualTo(CompactResult.Status.COMPACTED);
        assertThat(latestUser(agent)).doesNotContain(TextContent.from(ORDER.toString()));
    }

    // context-architecture Turn-Schnappschuss
    @Test
    void toolCompactReseedsOrderBeforeSummaryThenToolPair() {
        var order = new ContextInput("context: Using 🧩: review", "Review the task");
        var item = new org.sterl.llmpeon.context.SimpleContextItem("project", "Project context");
        var initial = new AtomicReference<List<dev.langchain4j.data.message.Content>>();
        var rounds = new AtomicInteger();
        var compressorInput = new AtomicReference<List<dev.langchain4j.data.message.Content>>();
        var cm = new StreamMock().buildMock(request -> {
            if ("compact-model".equals(request.modelName())) {
                compressorInput.set(request.messages().stream().filter(UserMessage.class::isInstance)
                        .map(UserMessage.class::cast).flatMap(m -> m.contents().stream()).toList());
                return ChatResponse.builder().aiMessage(AiMessage.from("summary")).build();
            }
            if (rounds.get() == 0) initial.set(((UserMessage) request.messages().getLast()).contents());
            return switch (rounds.incrementAndGet()) {
            case 1 -> ChatResponse.builder().aiMessage(AiMessage.builder()
                    .toolExecutionRequests(List.of(ToolExecutionRequest.builder()
                            .id("1").name(CompactSessionTool.NAME).arguments("{}").build()))
                    .build()).build();
            default -> ChatResponse.builder().aiMessage(AiMessage.from("done")).build();
            };
        });
        var config = LlmConfig.builder().model("mock")
                .modelConfigs(java.util.Map.of(org.sterl.llmpeon.ai.AgentModelConfig.COMPACT,
                        new org.sterl.llmpeon.ai.AgentModelConfig(null, null, "compact-model", null, null, null))).build();
        var agent = new AiDevAgent(new ConfiguredChatModel(config, cm), new ToolService());
        agent.addMessage(UserMessage.from("earlier work"));
        agent.addMessage(AiMessage.from("earlier reply"));
        agent.addOneTimeOrder(order);
        agent.setTurnContextSupplier(() -> List.of(item));
        var reseeded = new AtomicReference<List<ChatMessage>>();
        var monitor = new AiMonitor() {
            @Override public void onChatResponse(SimpleMessage message) {}
            @Override public void onCompactCompleted(String name, CompactResult result) {
                if (result.status() == CompactResult.Status.COMPACTED) reseeded.set(agent.getMemory().getCopy());
            }
        };

        agent.call("run compact", monitor);

        assertThat(initial.get()).containsExactly(TextContent.from(order.toString()),
                TextContent.from(item.render().toString()), TextContent.from("run compact"));
        assertThat(reseeded.get()).hasSize(1);
        assertThat(((UserMessage) reseeded.get().getFirst()).contents()).containsExactly(
                TextContent.from(order.toString()), TextContent.from(item.render().toString()), TextContent.from(CompactConstants.REINSERT_MARKER
                        + System.lineSeparator() + System.lineSeparator() + "summary"));
        assertThat(compressorInput.get()).isNotNull().doesNotContain(TextContent.from(order.toString()));
        var messages = agent.getMemory().getCopy();
        assertThat(messages).hasSize(4);
        assertThat(((AiMessage) messages.get(1)).toolExecutionRequests()).containsExactly(
                ToolExecutionRequest.builder().id("1").name(CompactSessionTool.NAME).arguments("{}").build());
        assertThat(messages.get(2)).isEqualTo(dev.langchain4j.data.message.ToolExecutionResultMessage.from(
                "1", CompactSessionTool.NAME, CompactSessionTool.EMPTY_PRESERVE));
    }
}
