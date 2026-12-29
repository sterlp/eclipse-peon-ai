package org.sterl.llmpeon.tool;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;
import org.sterl.llmpeon.agent.AiAgent;
import org.sterl.llmpeon.ai.AgentConfig;
import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.ai.EffectiveConnection;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.exception.ExceptionUtil;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.shared.StringUtil;
import org.sterl.llmpeon.streaming.ApiRetry;
import org.sterl.llmpeon.streaming.StreamingBridge;
import org.sterl.llmpeon.tool.component.SmartToolExecutor;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import lombok.Builder;
import lombok.Builder.Default;
import lombok.Getter;
import lombok.NonNull;

/**
 * Command object for {@link ToolService#executeLoop(ToolLoopRequest)}.
 * Required fields: {@code memory} and {@code model}. The {@code bridge} is an optional test override;
 * production creates a fresh {@link StreamingBridge} per call and retry.
 * All other fields have sensible defaults.
 *
 * <p><b>WARNING (R-CC-15):</b> {@code toBuilder()} inherits <b>every</b> field of the source request —
 * including {@code owner} and {@code memory}. A nested request (e.g. a sub-agent loop) MUST override
 * both explicitly: inheriting the parent's {@code owner} hands a sub-loop {@code compactSession} the
 * PARENT agent (so it would clear/re-seed the parent memory) and stamps the parent's name on its lines,
 * and inheriting {@code memory} would corrupt the parent history.
 *
 * Keep in mind any change to the message history may kill the kv cache!!
 * https://github.com/sterlp/eclipse-peon-ai/issues/60
 * 
 * See also:
 * https://github.com/ggml-org/llama.cpp/issues/22746
 * https://github.com/ggml-org/llama.cpp/pull/13194#issuecomment-4586088278
 */
// TODO move to model
@Builder(toBuilder = true)
public class ToolLoopRequest {

    @Getter
    @NonNull
    private final ThreadSafeMemory memory;
    @Getter
    @NonNull
    private final ConfiguredChatModel chatModel;

    @Default
    @Nullable
    private final StreamingBridge bridge = null;

    /** R20: the agent-owned turn start time. Default keeps stand-alone calls (tests, voice) working. */
    @Default
    private final Instant turnStart = Instant.now();
    
    /** Earned-patience retry around the AI call; fresh per turn (this object is rebuilt per message). */
    @Getter
    @Default
    private final ApiRetry retry = new ApiRetry();

    /** static messages which do not change */
    @Default
    public List<ChatMessage> staticMessages = List.of();
    @Default
    @Getter
    public AiMonitor monitor = AiMonitor.NULL_MONITOR;
    @Default
    public Predicate<SmartToolExecutor> toolFilter = t -> true;
    /**
     * Filters tools by name — applied to MCP tool specs (which are not covered by
     * {@link #toolFilter}). Lets a custom agent's allowlist govern MCP tools too. Default: allow all.
     */
    @Default
    public Predicate<String> toolNameFilter = n -> true;
    /**
     * Per-agent write-path validator. Set by every agent via {@code AiAgent.getWriteValidator()}.
     * Default: allow all — only Jon restricts it.
     */
    @Default
    @Getter
    public WriteValidator writeValidator = WriteValidator.ALLOW_ALL;
    /**
     * Who owns this loop — stamped name, back-delegation agent and model config ({@link LoopOwner}).
     * {@link LoopOwner#NONE} keeps the bare-builder behaviour: dev-slot config, no {@code origin} stamp.
     */
    @NonNull
    @Default
    public LoopOwner owner = LoopOwner.NONE;

    /** The fluent accessor of {@link #owner} — a loop asks its owner, never a {@code getX} of two former fields. */
    public LoopOwner owner() {
        return owner;
    }

    public void addMessage(ChatMessage message) {
        memory.add(message);
    }

    /**
     * User messages tools queue for the memory right after this round's tool results (R-RP-1, picture
     * follow-ups). Deliberately no {@code @Default}: Lombok skips an initialized {@code final} field, so a
     * {@code toBuilder()} sub-request gets its OWN list — a sub-agent loop never feeds the parent's round.
     */
    private final List<UserMessage> afterResults = Collections.synchronizedList(new ArrayList<>());
    private final PendingCompact pendingCompact = new PendingCompact();

    private static class PendingCompact {
        volatile boolean scheduled;
        volatile @Nullable String handover;
    }

    public boolean requestCompact(@Nullable String handover) {
        if (pendingCompact.scheduled) return false;
        pendingCompact.scheduled = true;
        pendingCompact.handover = handover;
        return true;
    }

    public boolean hasPendingCompact() { return pendingCompact.scheduled; }
    public @Nullable String compactHandover() { return pendingCompact.handover; }
    public void clearPendingCompact() {
        pendingCompact.scheduled = false;
        pendingCompact.handover = null;
    }

    public void appendAfterResults(UserMessage message) {
        afterResults.add(message);
    }

    /** Empties the queue and returns what it held, in order. */
    // TODO Paul 07.11.2026: This should return 1 UserMessage not a list
    public List<UserMessage> drainAfterResults() {
        synchronized (afterResults) {
            var copy = List.copyOf(afterResults);
            afterResults.clear();
            return copy;
        }
    }

    /**
     * Round completion states keyed by {@link ToolRoundKey}. Created lazily per round;
     * never inherited by {@code toBuilder()}.
     */
    private final Map<ToolRoundKey<?>, ToolRoundCompletion> roundStates = new LinkedHashMap<>();

    /**
     * Returns the round-scoped completion state for the given key, creating it once
     * via the factory on first access in this round.
     */
    @SuppressWarnings("unchecked")
    public synchronized <S extends ToolRoundCompletion> S roundState(ToolRoundKey<S> key, Supplier<S> factory) {
        return (S) roundStates.computeIfAbsent(key, k -> factory.get());
    }

    /** Package-private: drains the registered states for the owning {@link ToolService}. */
    Map<ToolRoundKey<?>, ToolRoundCompletion> drainRoundStates() {
        synchronized (roundStates) {
            var copy = new LinkedHashMap<>(roundStates);
            roundStates.clear();
            return copy;
        }
    }


    public LlmConfig getConfig() {
        return chatModel.getConfig();
    }

    /** Per-agent config for this loop, read live from {@link #owner()}. */
    public AgentConfig getAgentConfig() {
        return owner.config(getConfig());
    }

    /** The agent tools may delegate back to (e.g. {@code compactSession}); {@code null} for an agent-less loop. */
    public @Nullable AiAgent getAgent() {
        return owner.agent();
    }
    
    public ChatResponse call(ChatRequest chatRequest) {
        try {
            return retry.call(monitor, () -> {
                var b = bridge != null ? bridge : new StreamingBridge(getConfig().getTimeout());
                return b.call(chatModel.modelFor(getAgentConfig()), chatRequest, monitor, turnStart);
            });
        } catch (RuntimeException e) {
            // R-AEM-3: a cancel is never an error, and a useful message is never enriched twice.
            if (ExceptionUtil.isCanceled(e) || !hasUselessMessage(e)) throw e;
            throw new RuntimeException(messageLessFailure(e), e);
        }
    }

    /**
     * R-AEM-3: useless means blank, or nothing but the cause's class name — the JDK
     * {@code CompletableFuture} envelope, whose {@code getMessage()} is {@code cause.toString()}
     * and reduces to exactly that when the cause itself carries no message
     * (e.g. {@code CompletionException} over a message-less {@code ConnectException}).
     */
    private static boolean hasUselessMessage(RuntimeException e) {
        var message = StringUtil.stripToNull(e.getMessage());
        if (message == null) return true;
        var cause = e.getCause();
        return cause != null && message.equals(cause.getClass().getName());
    }

    /**
     * R-AEM-3 (org.sterl.llmpeon.core/docs/agent-error-memory.md): the diagnosis a useless provider
     * error lacks — blank or envelope-shaped (see {@link #hasUselessMessage}). Effective endpoint,
     * exception class and cause on one line, so a model-API connect error is distinguishable from
     * an MCP one.
     */
    private String messageLessFailure(RuntimeException e) {
        var url = EffectiveConnection.of(getConfig(), getAgentConfig()).identity().url();
        var cause = causeSummary(e.getCause());
        return "AI call to " + StringUtil.getOrDefault(url, "(no url configured)") + " failed: "
                + e.getClass().getSimpleName() + (cause == null ? "" : " — " + cause);
    }

    /** {@code Klasse} or {@code Klasse: <erste Zeile>}; {@code null} without a cause — then the suffix drops. */
    private static String causeSummary(Throwable cause) {
        if (cause == null) return null;
        var name = cause.getClass().getSimpleName();
        var message = StringUtil.stripToNull(cause.getMessage());
        return message == null ? name : name + ": " + message.lines().findFirst().orElse("").strip();
    }

    /**
     * Pure static messages which never change
     * Keep in mind any change to the message history may kill the kv cache!! 
     */
    public ToolLoopRequest staticMessages(List<ChatMessage> staticMessages) {
        this.staticMessages = staticMessages;
        return this;
    }

    public ToolLoopRequest monitor(AiMonitor monitor) {
        this.monitor = AiMonitor.nullSafety(monitor);
        return this;
    }

    public ToolLoopRequest toolFilter(Predicate<SmartToolExecutor> toolFilter) {
        this.toolFilter = toolFilter;
        return this;
    }

    public ToolLoopRequest owner(LoopOwner owner) {
        this.owner = owner;
        return this;
    }
}
