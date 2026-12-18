package org.sterl.llmpeon.shared;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import org.jspecify.annotations.Nullable;
import org.sterl.llmpeon.model.CompactResult;
import org.sterl.llmpeon.tool.model.SimpleMessage;

import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.TokenUsage;

/**
 * Assignment-local accounting at the existing token callback choke-point (docs/token-usage.md R6).
 * Forwards every callback unchanged; only completed compacts count.
 */
public final class AssignmentMonitor implements AiMonitor {
    private final AiMonitor delegate;
    private final TokenStats tokens = new TokenStats();
    private final AtomicInteger compacts = new AtomicInteger();

    public AssignmentMonitor(@Nullable AiMonitor delegate) {
        this.delegate = AiMonitor.nullSafety(delegate);
    }

    public TokenStats tokens() { return tokens; }
    public int compacts() { return compacts.get(); }

    @Override public void onTokenUsage(TokenUsage usage) {
        tokens.add(usage);
        delegate.onTokenUsage(usage);
    }
    @Override public void onCompactCompleted(String agentName, CompactResult result) {
        if (result.status() == CompactResult.Status.COMPACTED) compacts.incrementAndGet();
        delegate.onCompactCompleted(agentName, result);
    }
    @Override public void onChatResponse(SimpleMessage message) { delegate.onChatResponse(message); }
    @Override public void onStreamingChunk(OnPartialAiResponse response) { delegate.onStreamingChunk(response); }
    @Override public void onTool(String message) { delegate.onTool(message); }
    @Override public void onProblem(String message) { delegate.onProblem(message); }
    @Override public void onFileUpdate(AiFileUpdate update) { delegate.onFileUpdate(update); }
    @Override public void onCallStart(String message) { delegate.onCallStart(message); }
    @Override public void onChatMessage(int iteration, ChatRequest.Builder request) {
        delegate.onChatMessage(iteration, request);
    }
    @Override public void onCallCompleted(ChatResponse response, Duration duration) {
        delegate.onCallCompleted(response, duration);
    }
    @Override public <T> @Nullable T unwrap(Class<T> type) {
        return type.isInstance(this) ? type.cast(this) : delegate.unwrap(type);
    }
    @Override public boolean isCanceled() { return delegate.isCanceled(); }
}
