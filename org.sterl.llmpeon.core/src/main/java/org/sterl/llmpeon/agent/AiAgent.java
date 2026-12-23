package org.sterl.llmpeon.agent;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;
import org.sterl.llmpeon.agent.model.ContextInput;
import org.sterl.llmpeon.agent.model.UserInput;
import org.sterl.llmpeon.ai.AgentModelConfig;
import org.sterl.llmpeon.context.ContextItem;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.model.CompactResult;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.tool.ToolService;
import org.sterl.llmpeon.tool.WriteValidator;
import org.sterl.llmpeon.tool.component.SmartToolExecutor;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.model.chat.response.ChatResponse;

public interface AiAgent {
    String getName();
    String getSystemPrompt();

    /**
     * The typed entrance: text and attachments as ONE turn input (R-TR-11).
     * Every agent must implement this; the String adapter delegates to it
     * via {@link UserInput#of(String)}.
     */
    @Nullable
    ChatResponse call(UserInput input, AiMonitor monitor);

    /** String-only convenience — delegates to {@link #call(UserInput, AiMonitor)}. */
    @Nullable
    default ChatResponse call(String message, AiMonitor monitor) {
        return call(UserInput.of(message), monitor);
    }
    
    /** Queues an order for the next turn, reinserted after each compact of that turn.
     * Orders are never deduplicated and emit no loading line. */
    void addOneTimeOrder(ContextInput order);
    
    /** Replaces memory with a handover, or compresses it when the handover is short or absent.
     * @return {@link CompactResult.Status#COMPACTED} — the memory is already reset and re-seeded
     *         with the summary; {@link CompactResult.Status#SKIPPED_SMALL} — the memory is too
     *         small (< 3 messages), a legitimate no-op; {@link CompactResult.Status#FAILED_EMPTY}
     *         — the compressor returned no usable summary, an error (the caller reports it via
     *         onProblem). */
    CompactResult compact(AiMonitor monitor, @Nullable String handover);

    /** Rebuild the static (system) messages. Non-default: an empty default would silently
     *  produce a blank system prompt — a false-negative bomb. */
    List<ChatMessage> buildStaticMessages(AiMonitor monitor);

    ThreadSafeMemory getMemory();
    
    int tokenContextUsedInPercent();

    /**
     * Clear the current state
     */
    void clear();
    
    /** Set static context items rendered into the system prompt on every rebuild. */
    default void setStaticContext(List<ContextItem> context) {
    }

    /** @return static context items, or empty list if none set. */
    default List<ContextItem> getStaticContext() {
        return List.of();
    }

    /** Set turn-scoped context supplier — items injected after compact or on first call. */
    default void setTurnContextSupplier(Supplier<List<ContextItem>> supplier) {
    }

    /**
     * If a handover is available show the button
     * 
     * @return <code>null</code> no handover, name of the handover agent
     */
    default String handoverTo() {
        return null;
    }

    /**
     * The write-path validator this agent applies to every write tool call. Default: no restriction.
     * Jon overrides this to scope writes to docs. Provided per request, like the tool filter.
     */
    default WriteValidator getWriteValidator() {
        return WriteValidator.ALLOW_ALL;
    }

    /**
     * get a custom model for this agent
     */
    default String getAgentModelName() {
        return null;
    }
    /**
     * set a custom model, save it is supported
     */
    default boolean setAgentModelName(String modelName) {
        return false;
    }

    /**
     * The config slot ({@link AgentModelConfig#DEV}, {@link AgentModelConfig#PO},
     * {@link AgentModelConfig#PLAN}, {@link AgentModelConfig#REVIEW}) whose stored values apply to
     * this agent: its model ({@code llm.model} for dev, {@code llm.agent.<id>.model} otherwise)
     * and its tool allowlist. {@code null} = no slot — custom agents carry their own config
     * ({@link #ownModelConfig()}), other agents use the base config.
     */
    default @Nullable String modelSlot() {
        return null;
    }

    /**
     * The model config this agent carries itself (custom agents: the {@code AGENT.md}
     * frontmatter). Empty = the agent has no own config file.
     */
    default Optional<AgentModelConfig> ownModelConfig() {
        return Optional.empty();
    }
    
    default boolean isReadOnly() {
        return false;
    }

    /** @return whether this agent's model supports thinking (drives the chat brain toggle state). */
    default boolean isThinkSupported() {
        return false;
    }

    /** @deprecated use {@link #isThinkSupported()} */
    @Deprecated
    default boolean isThinkEnabled() {
        return isThinkSupported();
    }

    /** @return true if the agent is currently processing a call (including internal queue chaining). */
    default boolean isWorking() {
        return false;
    }

    /**
     * @return true while a compact of this agent is actually running (never for a skip) — the
     *         roster's own Compact-Status 🟡 (R-CT-4, org.sterl.llmpeon.core/docs/compact-lock.md).
     *         Display state only: {@link #isWorking()} stays the lock. Default false.
     */
    default boolean isCompacting() {
        return false;
    }

    /**
     * Queue a message for follow-up while the agent is working.
     * @param msg the message to queue
     * @return true if a new queue entry was created, false if silently merged into existing batch
     */
    default boolean queueMessage(String msg) {
        return queueMessage(UserInput.of(msg));
    }

    /** Typed twin of {@link #queueMessage(String)}; attachments are never dropped silently.
     *  Every agent must implement this. */
    boolean queueMessage(UserInput input);

    /**
     * Queue a {@code !}-override message while the agent is working (queued-user-messages rule 8):
     * an urgent entry in the agent's queue — own lane, never batched with normal entries, no memory
     * write and no new turn. Delivery is rule 11 (tool result) or, if nothing consumes it, the
     * follow-up turn. Default no-op for agents without a queue.
     */
    default void queueUrgentMessage(String msg) {
    }

    /**
     * Take ALL urgent queue entries for the running turn (queued-user-messages rule 11): drained
     * under the queue's monitor, disclosed per message on {@code monitor}, and returned as
     * already-rendered block lines — the tool layer never learns about lanes, labels or the queue
     * itself. Empty when the lane is empty; entries consumed here never return as a follow-up turn.
     */
    default List<String> takeUrgentMessages(AiMonitor monitor) {
        return List.of();
    }

    /**
     * Take ALL queue entries of both lanes for the running turn (queued-user-messages rule 12 — the
     * {@code askUser} answer carries them): ordered by insertion time across lanes, drained under
     * the queue's monitor and disclosed per message on {@code monitor}. Like
     * {@link #takeUrgentMessages(AiMonitor)} the consumption is final — no follow-up turn starts
     * from them. Default empty for agents without a queue.
     */
    default List<String> takeAllMessages(AiMonitor monitor) {
        return List.of();
    }

    /**
     * Like {@link #takeAllMessages(AiMonitor)} but lossless (queued-user-messages rule 13): per entry
     * one input whose text is already disclosure-formatted ({@code (queued HH:mm): <text>}) and whose
     * attachments are the original ones. Default empty for agents without a queue.
     */
    default List<UserInput> takeAllInputs(AiMonitor monitor) {
        return List.of();
    }

    /**
     * Taken is not delivered (queued-user-messages rule 13): the tool layer calls this once the
     * round's results are in the memory; until then what the round's tools took stays preserved on
     * an abort. Default no-op for agents without a queue.
     */
    default void queuedInputsCommitted() {
    }


    /** @return the number of queued messages waiting to be processed. Default 0 for agents without queues. */
    default int getQueuedMessageCount() {
        return 0;
    }

    /** Drain remaining queue on abort, returning null if empty. Default no-op. */
    default String drainQueue() {
        return null;
    }
    
    /**
     * If it is an agent just to be used as tool
     */
    default boolean isTool() {
        return false;
    }
    /**
     * @return list of enabled tool names `*` for all tools
     */
    default List<String> getTools() {
        return List.of("*");
    }

    /**
     * Whether the given built-in tool is offered to the LLM for this agent. Reflects the agent's
     * full tool filter (allowlist <em>and</em> the read-only "no edit tools" rule), so it matches
     * exactly what the agent sends at runtime. For UI introspection (e.g. the tool activity popup).
     */
    boolean isToolActive(SmartToolExecutor exec);

    /**
     * Whether the given MCP tool name is offered to the LLM for this agent (name allowlist).
     * For UI introspection.
     */
    boolean isMcpToolActive(String toolName);

    /**
     * Returns the tool service used by this agent.
     * @return the tool service, or null if not set
     */
    default ToolService getToolService() {
        return null;
    }
}
