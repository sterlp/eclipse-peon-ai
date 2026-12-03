package org.sterl.llmpeon.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.agent.AgentQueueSeam;
import org.sterl.llmpeon.agent.AiDevAgent;
import org.sterl.llmpeon.agent.model.TaggedInput;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.queuedmessages.UserMessageQueue;

import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;

class ToolRoundCompletionTest {

    private static final ToolRoundKey<CountingCompletion> KEY =
            new ToolRoundKey<>(Set.of("echo"));

    @Test
    // UC-MEM-4
    void keysAreIsolatedAcrossRequestsAndSuccessiveRounds() {
        // GIVEN — parent and child ToolLoopRequest via toBuilder
        var parent = ToolLoopRequest.builder()
                .memory(new ThreadSafeMemory())
                .chatModel(new ConfiguredChatModel(LlmConfig.newOpenAi("test"), mock(StreamingChatModel.class)))
                .build();

        var child = parent.toBuilder().build();

        // WHEN — each request creates its own state via roundState
        var s1 = parent.roundState(KEY, CountingCompletion::new);
        var s2 = child.roundState(KEY, CountingCompletion::new);

        // THEN — different instances, child did not inherit parent state
        assertThat(s1).isNotNull().isNotSameAs(s2);

        // AND — drain clears only the drained request's states
        var drained = parent.drainRoundStates();
        assertThat(drained).hasSize(1).containsKey(KEY);
        assertThat(parent.drainRoundStates()).isEmpty();
        // child still has its own
        assertThat(child.drainRoundStates()).hasSize(1).containsKey(KEY);
    }

    @Test
    // UC-MEM-4
    void secondRoundCreatesFreshState() {
        var parent = ToolLoopRequest.builder()
                .memory(new ThreadSafeMemory())
                .chatModel(new ConfiguredChatModel(LlmConfig.newOpenAi("test"), mock(StreamingChatModel.class)))
                .build();

        var s1 = parent.roundState(KEY, CountingCompletion::new);
        parent.drainRoundStates();

        // second access after drain creates a new state
        var s2 = parent.roundState(KEY, CountingCompletion::new);
        assertThat(s1).isNotSameAs(s2);
    }

    @Test
    // UC-MEM-4
    @Timeout(60)
    void aFailedCompletionDoesNotSkipOthersOrReplaceCancellation() {
        // GIVEN — two completions (one fails, one counts) registered before the cancel round
        var service = new ToolService(false);
        service.addTool(new EchoTool(() -> {}));

        var failKey = new ToolRoundKey<FailingCompletion>(Set.of("cancel"));
        var countKey = new ToolRoundKey<CountingCompletion>(Set.of("cancel-count"));

        var failRef = new AtomicReference<FailingCompletion>();
        var countRef = new AtomicReference<CountingCompletion>();

        // model: single round → cancel, so completions drain in the cancel path
        var handler = modelAnswering(req -> cancelCall());

        var memory = new ThreadSafeMemory();
        memory.add(UserMessage.from("go"));

        var req = ToolLoopRequest.builder()
                .memory(memory)
                .chatModel(new ConfiguredChatModel(LlmConfig.newOpenAi("mock"), handler))
                .build();

        req.roundState(failKey, () -> {
            var fc = new FailingCompletion();
            failRef.set(fc);
            return fc;
        });
        req.roundState(countKey, () -> {
            var cc = new CountingCompletion();
            countRef.set(cc);
            return cc;
        });

        var cancelEntered = new AtomicInteger();
        service.replaceTool(new CancelTool(() -> cancelEntered.incrementAndGet()));

        // WHEN
        var caughtCancel = new AtomicReference<Throwable>();
        try {
            service.executeLoop(req);
        } catch (Exception e) {
            caughtCancel.set(e);
        }

        // THEN — cancel tool was entered
        assertThat(cancelEntered.get()).isEqualTo(1);

        // AND — both completions ran (failing didn't skip the other)
        assertThat(failRef.get()).isNotNull();
        assertThat(failRef.get().ran).isTrue();
        assertThat(countRef.get()).isNotNull();
        assertThat(countRef.get().ran).isTrue();

        // AND — primary cancellation propagates
        assertThat(caughtCancel.get()).isNotNull();
        Throwable cancelEx = caughtCancel.get();
        while (cancelEx != null && !(cancelEx instanceof CancellationException)) {
            cancelEx = cancelEx.getCause();
        }
        assertThat(cancelEx).isInstanceOf(CancellationException.class);

        // AND — failing completion error is suppressed on the primary cancel
        assertThat(cancelEx.getSuppressed()).hasSize(1);
        assertThat(cancelEx.getSuppressed()[0]).hasMessageContaining("completion boom");

        // AND — no tool result for cancel was added (cancel throws before producing output)
    }

    @Test
    // UC-MEM-4
    @Timeout(60)
    void completionTextIsAppendedToTheLastMatchingToolResult() {
        var service = new ToolService(false);
        service.addTool(new EchoTool(() -> {}));

        var round = new AtomicInteger();
        var handler = modelAnswering(req -> {
            if (round.incrementAndGet() == 1) return echoCall();
            return ChatResponse.builder().aiMessage(AiMessage.from("done")).build();
        });

        var memory = new ThreadSafeMemory();
        memory.add(UserMessage.from("go"));

        var req = ToolLoopRequest.builder()
                .memory(memory)
                .chatModel(new ConfiguredChatModel(LlmConfig.newOpenAi("mock"), handler))
                .build();
        req.roundState(KEY, CountingCompletion::new);

        // WHEN
        service.executeLoop(req);

        // THEN — the echo result got the completion suffix
        var results = toolResults(memory.getCopy());
        assertThat(results).isNotEmpty();
        assertThat(results.get(results.size() - 1).text()).isEqualTo("echo-output\n[completion]");
    }

    @Test
    // UC-MEM-4
    @Timeout(60)
    void emptyCompletionAddsNoSuffix() {
        var service = new ToolService(false);
        service.addTool(new EchoTool(() -> {}));

        var round = new AtomicInteger();
        var handler = modelAnswering(req -> {
            if (round.incrementAndGet() == 1) return echoCall();
            return ChatResponse.builder().aiMessage(AiMessage.from("done")).build();
        });

        var memory = new ThreadSafeMemory();
        memory.add(UserMessage.from("go"));

        var req = ToolLoopRequest.builder()
                .memory(memory)
                .chatModel(new ConfiguredChatModel(LlmConfig.newOpenAi("mock"), handler))
                .build();

        var emptyKey = new ToolRoundKey<EmptyCompletion>(Set.of("echo"));
        req.roundState(emptyKey, EmptyCompletion::new);

        // WHEN
        service.executeLoop(req);

        // THEN — no suffix, result is exactly the original output
        var results = toolResults(memory.getCopy());
        assertThat(results).isNotEmpty();
        assertThat(results.get(results.size() - 1).text()).isEqualTo("echo-output");
    }

    @Test
    // UC-MEM-4
    @Timeout(60)
    void urgentMessagesAreNotDrainedDuringCancelAndStayQueued() {
        // GIVEN — echo + cancel tools in one round, queued urgent message
        var service = new ToolService(false);
        service.addTool(new EchoTool(() -> {}));

        var cancelEntered = new AtomicInteger();
        service.addTool(new CancelTool(() -> cancelEntered.incrementAndGet()));

        var handler = modelAnswering(req -> echoAndCancelCall());
        var agent = agent(service, handler);
        agent.queueUrgentMessage("urgent-cancel-test");

        agent.getMemory().add(UserMessage.from("go"));

        var req = ToolLoopRequest.builder()
                .memory(agent.getMemory())
                .chatModel(new ConfiguredChatModel(LlmConfig.newOpenAi("mock"), handler))
                .owner(LoopOwner.of(agent, base -> agent.getConfig()))
                .build();

        // WHEN — cancel round throws
        try {
            service.executeLoop(req);
        } catch (Exception e) {
            // expected
        }

        // THEN — cancel tool was entered
        assertThat(cancelEntered.get()).isEqualTo(1);

        // AND — urgent message was NOT consumed (stays queued)
        // If attachUrgentMessages ran, it would have been drained on the echo result
        assertThat(agent.getQueuedMessageCount()).isEqualTo(1);
    }

    @Test
    // UC-MEM-4
    @Timeout(60)
    void completionSuffixBeforeUrgentBlockOnSameResult() {
        // GIVEN — completion registered, one urgent message waiting, model: echo then done
        var service = new ToolService(false);
        service.addTool(new EchoTool(() -> {}));

        var round = new AtomicInteger();
        var config = LlmConfig.builder()
                .providerType(org.sterl.llmpeon.ai.AiProvider.OPEN_AI)
                .model("mock").url("http://localhost:1/v1")
                .autoCompactAfter(Integer.MAX_VALUE).build();
        var handler = modelAnswering(req -> {
            if (round.incrementAndGet() == 1) return echoCall();
            return ChatResponse.builder().aiMessage(AiMessage.from("done")).build();
        });
        var chatModel = new ConfiguredChatModel(config, handler);
        var agent = new AiDevAgent(chatModel, service);
        AgentQueueSeam.setMessageQueue(agent,
                new UserMessageQueue(10_000, Clock.fixed(Instant.ofEpochMilli(AT_1432), ZoneOffset.UTC)));
        agent.queueUrgentMessage("u1");

        agent.getMemory().add(UserMessage.from("go"));

        var req = ToolLoopRequest.builder()
                .memory(agent.getMemory())
                .chatModel(chatModel)
                .owner(LoopOwner.of(agent, base -> agent.getConfig()))
                .build();
        req.roundState(KEY, CountingCompletion::new);

        // WHEN
        service.executeLoop(req);

        // THEN — the echo result text has completion suffix BEFORE the urgent block
        var results = toolResults(agent.getMemory().getCopy());
        assertThat(results).hasSize(1);
        var text = results.get(0).text();
        int completionPos = text.indexOf("[completion]");
        int urgentPos = text.indexOf("queued_user_message");
        assertThat(completionPos).isGreaterThan(0);
        assertThat(urgentPos).isGreaterThan(completionPos);
    }

    // ========== test fixtures ==========

    static class EchoTool implements SmartTool {
        private final Runnable beforeAnswer;

        EchoTool(Runnable beforeAnswer) { this.beforeAnswer = beforeAnswer; }

        @Tool("echo tool")
        public String echo() {
            beforeAnswer.run();
            return "echo-output";
        }

        @Override public void withToolRequest(ToolLoopRequest request) {}
    }

    static class CancelTool implements SmartTool {
        private final Runnable beforeCancel;

        CancelTool(Runnable beforeCancel) { this.beforeCancel = beforeCancel; }

        @Tool("cancels")
        public String cancel() {
            beforeCancel.run();
            throw new CancellationException("user canceled");
        }

        @Override public void withToolRequest(ToolLoopRequest request) {}
    }

    static class CountingCompletion implements ToolRoundCompletion {
        volatile boolean ran;

        @Override
        public Optional<String> complete() {
            ran = true;
            return Optional.of("[completion]");
        }
    }

    static class FailingCompletion implements ToolRoundCompletion {
        volatile boolean ran;

        @Override
        public Optional<String> complete() {
            ran = true;
            throw new RuntimeException("completion boom");
        }
    }

    static class EmptyCompletion implements ToolRoundCompletion {
        @Override
        public Optional<String> complete() {
            return Optional.empty();
        }
    }

    private static ChatResponse echoCall() {
        return ChatResponse.builder().aiMessage(AiMessage.builder()
                .toolExecutionRequests(List.of(ToolExecutionRequest.builder()
                        .id("1").name("echo").arguments("{}").build()))
                .build()).build();
    }

    private static ChatResponse cancelCall() {
        return ChatResponse.builder().aiMessage(AiMessage.builder()
                .toolExecutionRequests(List.of(ToolExecutionRequest.builder()
                        .id("2").name("cancel").arguments("{}").build()))
                .build()).build();
    }

    private static ChatResponse echoAndCancelCall() {
        return ChatResponse.builder().aiMessage(AiMessage.builder()
                .toolExecutionRequests(List.of(
                        ToolExecutionRequest.builder().id("1").name("echo").arguments("{}").build(),
                        ToolExecutionRequest.builder().id("2").name("cancel").arguments("{}").build()))
                .build()).build();
    }

    private static StreamingChatModel modelAnswering(Function<ChatRequest, ChatResponse> handler) {
        var model = mock(StreamingChatModel.class);
        doAnswer(inv -> {
            ChatRequest request = inv.getArgument(0, ChatRequest.class);
            inv.getArgument(1, StreamingChatResponseHandler.class).onCompleteResponse(handler.apply(request));
            return null;
        }).when(model).chat(any(ChatRequest.class), any(StreamingChatResponseHandler.class));
        return model;
    }

    private static final long AT_1432 = Instant.parse("2026-09-23T14:32:00Z").toEpochMilli();

    private static AiDevAgent agent(ToolService service, StreamingChatModel model) {
        var agent = new AiDevAgent(
                new ConfiguredChatModel(LlmConfig.newOpenAi("mock"), model), service);
        AgentQueueSeam.setMessageQueue(agent,
                new UserMessageQueue(10_000, Clock.fixed(Instant.ofEpochMilli(AT_1432), ZoneOffset.UTC)));
        return agent;
    }

    private static List<ToolExecutionResultMessage> toolResults(List<ChatMessage> messages) {
        return messages.stream().filter(ToolExecutionResultMessage.class::isInstance)
                .map(ToolExecutionResultMessage.class::cast).toList();
    }
}
