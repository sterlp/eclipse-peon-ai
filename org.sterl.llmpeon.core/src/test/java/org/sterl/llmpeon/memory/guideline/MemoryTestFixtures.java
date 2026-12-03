package org.sterl.llmpeon.memory.guideline;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.shared.WorkspaceGuideline;
import org.sterl.llmpeon.tool.ToolLoopRequest;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

/**
 * Shared fixtures for memory tests: an in-memory store adapter and helpers.
 */
final class MemoryTestFixtures {

    private MemoryTestFixtures() {}

    static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneOffset.UTC);

    /**
     * Atomically counts reads and applies; stores the result of the last apply.
     * Supports configurable status text on apply, apply failure, and read failure.
     */
    static class InMemoryStore implements MemoryStore {
        final AtomicInteger readCount = new AtomicInteger();
        final AtomicInteger applyCount = new AtomicInteger();
        volatile List<WorkspaceGuideline> entries = new ArrayList<>();
        volatile MemoryChange lastChange;
        volatile Result lastResult;
        volatile boolean failApply;
        volatile boolean failRead;
        volatile String statusText;

        @Override
        public synchronized List<WorkspaceGuideline> read() {
            if (failRead) throw new RuntimeException("store read failure");
            readCount.incrementAndGet();
            return List.copyOf(entries);
        }

        @Override
        public synchronized Result apply(MemoryChange change) {
            if (failApply) throw new RuntimeException("store failure");
            applyCount.incrementAndGet();
            lastChange = change;
            var result = change.applyTo(entries);
            entries = new ArrayList<>(result.entries());
            var status = (statusText != null && !statusText.isBlank())
                    ? Optional.of(statusText) : Optional.<String>empty();
            lastResult = new Result(result, status);
            return lastResult;
        }
    }

    static ToolLoopRequest newToolLoopRequest(
            ThreadSafeMemory memory,
            Function<ChatRequest, ChatResponse> handler) {
        return ToolLoopRequest.builder()
                .memory(memory)
                .chatModel(new ConfiguredChatModel(LlmConfig.newOpenAi("mock"), asModel(handler)))
                .build();
    }

    static StreamingChatModel asModel(Function<ChatRequest, ChatResponse> handler) {
        var model = mock(StreamingChatModel.class);
        doAnswer(inv -> {
            ChatRequest request = inv.getArgument(0, ChatRequest.class);
            inv.getArgument(1, StreamingChatResponseHandler.class).onCompleteResponse(handler.apply(request));
            return null;
        }).when(model).chat(any(ChatRequest.class), any(StreamingChatResponseHandler.class));
        return model;
    }
}
